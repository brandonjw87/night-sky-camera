package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.CloudLook;
import com.brandon.nightsky.processing.Clouds;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.TradingCards;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Cloud Collector (3.8). Point the main camera at a cloud and, once a second, the picture is measured the way the
 * WMO's International Cloud Atlas tells the ten kinds of cloud apart ({@link CloudLook}: how big its grains or lumps
 * look in degrees, against the Atlas's 1° and 5°, fibres, shading, evenness, sharp or soft edges, how the Sun shows
 * through it) and weighed with the weather forecast's cloud at each height for here and now ({@link Clouds}); the three
 * likeliest kinds are offered, each with why. The person says which it is (as a cloud spotter does, with the Atlas's
 * pictures in mind): that's the catch, for Sky Hunt's Cloud Atlas. The 1° and 5° yardsticks are drawn on the picture
 * (a little finger and three fingers at arm's length, the Atlas's own rule), and how blue the clear sky is shows on de
 * Saussure's cyanometer of 1789: 25 or more, three checks running, catches "a deep blue sky". Snap saves the picture
 * with the cloud's name, the yardsticks and the numbers on it.
 */
public final class CloudActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 39;
    /** A cloud card needs this much cloud in the picture, with its middle this high (degrees). */
    static final double MIN_COVER = 0.05, MIN_ALT = 10;
    /** The cyanometer's reading that catches a deep blue sky, three checks running, with this much clear sky. */
    static final double BLUE_DEGREE = 25, BLUE_SKY = 0.3;
    static final int BLUE_RUN = 3;
    /** How much of each check's points a kind's running score takes (the offer doesn't jump about). */
    static final double SMOOTH = 0.4;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    HaloCamera camera;
    TextureView texture;
    Marks marks;
    private FrameLayout liveBox;
    TextView status, coverLine, cyanLine, forecastLine, guessHead;
    LinearLayout guessBox, allBox;
    Button snap, maskChip, allChip;
    private SensorManager sensors;
    private HandlerThread work;
    private Handler wh;

    /** The phone's pose (the screen's camera into east-north-up, true north), the Sun lock's correction, and whether it's set. */
    volatile double[] viewToEnu;
    volatile double[] fix = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    volatile boolean locked;
    /** The Sun now (east-north-up), worked out once a minute. */
    volatile double[] sun;
    private long sunAt;
    /** The last measurement, the forecast for here now, and whether the 22° halo showed in the same picture. */
    volatile CloudLook.Look look;
    volatile Clouds.Weather weather;
    volatile boolean halo;
    /** Each kind's running score and its reasons, and the three offered now (ids, best first). */
    final Map<String, Double> score = new HashMap<String, Double>();
    final Map<String, List<String>> why = new HashMap<String, List<String>>();
    final List<String> offered = new ArrayList<String>();
    /** The cloud the camera sees, for the overlay: a coarse grid, true where cloud (null until measured). */
    volatile boolean[] mask;
    volatile int maskW, maskH;
    boolean showMask;
    int blueRun;
    boolean blueCaught;
    /** The last kind picked (for Snap's caption), "" none. */
    String picked = "";
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 70;
    private boolean compassPoor;
    /** Checks done (for the robots). */
    volatile int checks;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        work = new HandlerThread("cloud-check");
        work.start();
        wh = new Handler(work.getLooper());
        build();
    }

    private void build() {
        LinearLayout col = ui.column();
        col.setBackgroundColor(DayUi.BG);
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(0, i.top, 0, i.bottom);
                return in;
            }
        });
        liveBox = new FrameLayout(this);
        liveBox.setBackgroundColor(Color.BLACK);
        texture = new TextureView(this);
        liveBox.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        marks = new Marks(this);
        liveBox.addView(marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Opening the camera…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        liveBox.addView(status, sl);
        Button done = ui.button("Done", false);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        dl.setMargins(0, ui.dp(8), ui.dp(8), 0);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        liveBox.addView(done, dl);
        col.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        final FrameLayout lb = liveBox;
        liveBox.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup.LayoutParams p = lb.getLayoutParams();
                p.height = lb.getWidth() * 4 / 3;
                lb.setLayoutParams(p);
            }
        });
        LinearLayout below = ui.column();
        below.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(24));
        col.addView(below);
        TextView title = ui.text("CLOUD COLLECTOR", 20, DayUi.SKY, true);
        title.setLetterSpacing(0.08f);
        below.addView(title);
        coverLine = ui.text("", 15, DayUi.INK, true);
        below.addView(coverLine, ui.gap(4));
        guessHead = ui.text("", 14, DayUi.SUB, false);
        below.addView(guessHead, ui.gap(8));
        guessBox = ui.column();
        below.addView(guessBox, ui.gap(4));
        LinearLayout row = new LinearLayout(this);
        allChip = ui.chip("All ten kinds", false);
        allChip.setTag("cloud:all");
        allChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = allBox.getVisibility() != View.VISIBLE;
                allBox.setVisibility(show ? View.VISIBLE : View.GONE);
                ui.chipStyle(allChip, show);
            }
        });
        row.addView(allChip, ui.weight());
        maskChip = ui.chip("Show the cloud it sees", false);
        maskChip.setTag("cloud:mask");
        maskChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMask = !showMask;
                ui.chipStyle(maskChip, showMask);
                marks.invalidate();
            }
        });
        row.addView(maskChip, ui.weight());
        below.addView(row, ui.gap(10));
        allBox = ui.column();
        allBox.setVisibility(View.GONE);
        for (final Clouds.Genus g : Clouds.ALL) {
            LinearLayout c = ui.card();
            c.addView(ui.kicker((g.name + " (" + g.abbr + ") · " + g.level + " cloud").toUpperCase(Locale.US), DayUi.SKY));
            c.addView(ui.text(cap(g.latin) + ". " + g.looks, 14, DayUi.INK, false), ui.gap(4));
            c.addView(ui.text(g.fact, 13, DayUi.SUB, false), ui.gap(4));
            Button it = ui.button("It's " + g.name.toLowerCase(Locale.US) + "!", false);
            it.setTag("cloud:pick:" + g.id);
            it.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(g);
                }
            });
            c.addView(it, ui.gap(8));
            allBox.addView(c, ui.gap(8));
        }
        below.addView(allBox, ui.gap(6));
        cyanLine = ui.text("", 14, DayUi.INK, false);
        below.addView(cyanLine, ui.gap(10));
        forecastLine = ui.text("", 13, DayUi.SUB, false);
        below.addView(forecastLine, ui.gap(6));
        snap = ui.button("Snap", true);
        snap.setTag("cloud:snap");
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        below.addView(snap, ui.gap(12));
        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("HOW TO COLLECT", DayUi.SKY));
        tips.addView(ui.text("Fill the picture with one cloud and hold still. The app measures it the way weather observers do: hold your "
                + "arm out straight; a little finger covers 1° of sky, three fingers 5° (both are drawn on the picture). Grains smaller than "
                + "your little finger are cirrocumulus, lumps of one to three fingers altocumulus, bigger ones stratocumulus. Then it checks "
                + "the forecast for which heights have cloud right now, and offers its three best guesses. You decide: tap the one it is.\n\n"
                + "There are ten kinds, named in Latin by Luke Howard in 1803. Collect them all for the Cloud Atlas badge. Never look "
                + "straight at the Sun.", 14, DayUi.INK, false), ui.gap(6));
        below.addView(tips, ui.gap(14));
        showGuesses();
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        updateSun(true);
        readForecast(true);
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!askedCamera) {
                // once a visit: a camera turned down for good answers at once, and asking again from onResume would loop
                askedCamera = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            }
            return;
        }
        startCamera();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code != REQ_CAMERA) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else status.setText("The Cloud Collector needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensors != null) sensors.unregisterListener(this);
        if (camera != null) {
            camera.close();
            camera = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        work.quitSafely();
    }

    private void startCamera() {
        if (camera != null) return;
        if (texture.isAvailable()) open(texture.getSurfaceTexture());
        else {
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                    open(st);
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });
        }
    }

    private void open(SurfaceTexture st) {
        if (camera != null || isFinishing()) return;
        // the main camera (1x): its 4:3 frames 640 px long once a second, a stop under auto so white cloud tops keep their shading
        camera = new HaloCamera(this, this, 1f, 640, 1000, -1f);
        String w = camera.open(st);
        if (w != null) {
            camera = null;
            status.setText(w);
            return;
        }
        fovLong = camera.fovLongDeg;
        status.setText("Point the camera at a cloud…");
    }

    /** The Sun now (every minute, or at once if {@code now}). */
    void updateSun(boolean now) {
        long t = System.currentTimeMillis();
        if (!now && t - sunAt < 60_000L) return;
        sunAt = t;
        sun = place == null ? null : Astro.sunEnu(t, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
    }

    /** The forecast's cloud by height for here now: the one kept, asked for afresh if it's due (when the forecast is on). */
    void readForecast(boolean ask) {
        final Locator.Place p = place;
        if (p == null) {
            forecastLine.setText("Where you are isn't known yet, so the guesses go by the picture alone.");
            return;
        }
        final Context app = getApplicationContext();
        wh.post(new Runnable() {
            @Override
            public void run() {
                String j = Forecasts.json(app, p.latDeg, p.lonDeg);
                final Clouds.Weather w = Clouds.weatherFromOpenMeteo(j, System.currentTimeMillis());
                weather = w;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        String s = Clouds.weatherWords(w);
                        forecastLine.setText(!s.isEmpty() ? s : prefs.forecast() ? "The forecast's cloud by height shows here once the phone is online."
                                : "The forecast is off in Settings, so the guesses go by the picture alone.");
                    }
                });
            }
        });
        if (ask && prefs.forecast()) {
            Forecasts.refresh(this, p.latDeg, p.lonDeg, false, new Forecasts.Callback() {
                @Override
                public void done(com.brandon.nightsky.processing.Tonight.Forecast f, String error) {
                    if (!isFinishing() && f != null) readForecast(false);
                }
            });
        }
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        viewToEnu = SkyWindow.viewToEnu(SkyWindow.deviceToEnu(rm, decl));
        marks.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        compassPoor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
    }

    /** The screen's camera now, the Sun lock's correction applied (null until the sensor reads). */
    SkyWindow.View view(int w, int h) {
        double[] v = viewToEnu;
        if (v == null || w <= 0 || h <= 0) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        return new SkyWindow.View(w, h, f, Rot.mul(fix, v));
    }

    // ------------------------------------------------------------------------------------------------
    // each frame

    @Override
    public void onFrame(final HaloCamera.Frame f) {
        wh.post(new Runnable() {
            @Override
            public void run() {
                check(f);
            }
        });
    }

    /** The Sun lock, the measuring and the guesses, on the checker's thread. */
    void check(HaloCamera.Frame f) {
        double[] v0 = viewToEnu;
        if (v0 == null || f == null) return;
        double[] s = sun;
        boolean sunUp = s != null && s[2] > 0;
        double fp = (f.h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        // the Sun lock, as the Halo Hunter's: the burnt-white Sun's place turns the compass right
        if (sunUp) {
            double[] blob = HaloFinder.sunBlob(f.argb, f.w, f.h);
            if (blob != null) {
                SkyWindow.View raw = new SkyWindow.View(f.w, f.h, fp, v0);
                com.brandon.nightsky.processing.StarLock.Fix sf = com.brandon.nightsky.processing.SunLock.fix(raw.enuAt(blob[0], blob[1]), s,
                        System.currentTimeMillis());
                if (sf != null) {
                    fix = locked ? HaloActivity.blend(fix, sf.C, 0.35) : sf.C;
                    locked = true;
                    CompassFix.set(com.brandon.nightsky.processing.StarLock.headingOf(fix), "the Sun");
                }
            }
        }
        final SkyWindow.View view = new SkyWindow.View(f.w, f.h, fp, Rot.mul(fix, v0));
        HaloFinder.Sky sky = new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return view.enuAt(x, y);
            }
        };
        double sx = Double.NaN, sy = Double.NaN;
        double[] p = new double[2];
        if (sunUp && view.project(s, p)) {
            sx = p[0];
            sy = p[1];
        }
        double pxPerDeg = fp * Math.tan(Math.toRadians(1));
        final CloudLook.Look l = CloudLook.measure(f.argb, f.w, f.h, sky, sunUp ? s : null, sx, sy, pxPerDeg,
                locked ? 3 : CloudLook.SUN_SEARCH_DEG);
        // a 22° halo in the same picture: only ice-crystal veils make them
        boolean h = false;
        if (sunUp) {
            HaloFinder.Seen hs = HaloFinder.check(f.argb, f.w, f.h, sky, s).get("halo22");
            h = hs != null && hs.seen;
        }
        final boolean haloNow = h;
        final List<Clouds.Guess> g = Clouds.guess(l, weather, haloNow);
        // the overlay: which parts the camera calls cloud (a coarse grid)
        int gw = Math.max(1, f.w / 8), gh = Math.max(1, f.h / 8);
        boolean[] m = new boolean[gw * gh];
        for (int j = 0; j < gh; j++) {
            for (int i = 0; i < gw; i++) {
                int x = i * 8 + 4, y = j * 8 + 4;
                if (x >= f.w || y >= f.h) continue;
                double[] d = view.enuAt(x, y);
                if (d[2] < Math.sin(Math.toRadians(CloudLook.LOW_DEG))) continue;
                int c = f.argb[y * f.w + x];
                double r = lin((c >> 16) & 255), b = lin(c & 255);
                m[j * gw + i] = r > CloudLook.CLOUD_RB * Math.max(1e-4, b);
            }
        }
        final boolean[] fm = m;
        final int fgw = gw, fgh = gh;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                mask = fm;
                maskW = fgw;
                maskH = fgh;
                look = l;
                halo = haloNow;
                checks++;
                measured(l, g);
            }
        });
    }

    static double lin(int v) {
        double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** A check's results on the screen: the cover, the offer (smoothed), the cyanometer; a deep blue sky caught. */
    void measured(CloudLook.Look l, List<Clouds.Guess> g) {
        updateSun(false);
        coverLine.setText(Clouds.coverWords(l));
        for (Clouds.Guess q : g) {
            Double old = score.get(q.genus.id);
            score.put(q.genus.id, old == null ? q.points : old * (1 - SMOOTH) + q.points * SMOOTH);
            why.put(q.genus.id, q.why);
        }
        List<String> best = new ArrayList<String>(score.keySet());
        java.util.Collections.sort(best, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return Double.compare(score.get(b), score.get(a));
            }
        });
        List<String> top = best.subList(0, Math.min(3, best.size()));
        boolean same = top.equals(offered);
        if (!same) {
            offered.clear();
            offered.addAll(top);
        }
        showGuesses();
        // the cyanometer
        String cw = Clouds.cyanWords(l.cyan);
        cyanLine.setText(cw.isEmpty() ? "How blue: point the camera at some clear sky, away from the Sun." : cw);
        double clear = Double.isNaN(l.cover) ? 0 : 1 - l.cover;
        if (!Double.isNaN(l.cyan) && l.cyan >= BLUE_DEGREE && clear >= BLUE_SKY) blueRun++;
        else blueRun = 0;
        if (blueRun >= BLUE_RUN && !blueCaught) {
            blueCaught = true;
            catchCard("sky:blue");
        }
        String lock = locked ? "Sun lock. " : compassPoor ? "Wave the phone in a figure 8 to wake up the compass. " : "";
        status.setText(lock + (Double.isNaN(l.cover) ? "Point the camera up at the sky." : cap(shortCover(l))));
        marks.invalidate();
    }

    static String shortCover(CloudLook.Look l) {
        if (l.cover < 0.02) return "clear sky";
        if (l.cover < MIN_COVER) return "a wisp or two";
        return String.format(Locale.US, "%.0f%% cloud", l.cover * 100);
    }

    /** Whether the picture can be a cloud's catch now: enough cloud, the camera up at the sky. */
    boolean cloudy() {
        CloudLook.Look l = look;
        return l != null && !Double.isNaN(l.cover) && l.cover >= MIN_COVER && !(l.centreAltDeg < MIN_ALT);
    }

    /** The three kinds offered, best first, each with why and a button to say it's the one. */
    void showGuesses() {
        guessBox.removeAllViews();
        CloudLook.Look l = look;
        if (l == null) {
            guessHead.setText("Hold the phone up at a cloud: the three likeliest kinds show here.");
            return;
        }
        if (!cloudy()) {
            guessHead.setText(!Double.isNaN(l.centreAltDeg) && l.centreAltDeg < MIN_ALT ? "Point the camera higher: at the sky, not the ground."
                    : "Not enough cloud in the picture to name: point at a cloud.");
            return;
        }
        guessHead.setText("What kind is it? The three likeliest, best first. You decide: tap the one it is.");
        for (int k = 0; k < offered.size(); k++) {
            final Clouds.Genus g = Clouds.byId(offered.get(k));
            if (g == null) continue;
            LinearLayout c = ui.card(k == 0 ? DayUi.SKY : DayUi.LINE);
            c.addView(ui.text(String.format(Locale.US, "%d. %s (%s) · %s cloud", k + 1, g.name, g.abbr, g.level), 17, DayUi.INK, true));
            List<String> w = why.get(g.id);
            StringBuilder sb = new StringBuilder();
            if (w != null) {
                for (int i = 0; i < Math.min(3, w.size()); i++) sb.append(sb.length() > 0 ? "\n" : "").append("• ").append(w.get(i));
            }
            if (sb.length() == 0) sb.append(g.looks);
            c.addView(ui.text(sb.toString(), 13, DayUi.SUB, false), ui.gap(4));
            Button it = ui.button("It's " + g.name.toLowerCase(Locale.US) + "!", k == 0);
            it.setTag("cloud:pick:" + g.id);
            it.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(g);
                }
            });
            c.addView(it, ui.gap(8));
            guessBox.addView(c, ui.gap(6));
        }
    }

    /** The person says which kind it is: caught for Sky Hunt, if there's a cloud in the picture to be it. */
    void pick(Clouds.Genus g) {
        if (!cloudy()) {
            ui.toast("Point the camera at the cloud first: there isn't enough cloud in the picture.");
            return;
        }
        picked = g.name + " (" + g.abbr + ")";
        catchCard(g.card());
        ui.toast(g.name + "! " + cap(g.latin) + ".");
    }

    /** A card caught: kept with a snapshot of the picture, its sound and its words. */
    private void catchCard(final String id) {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        final CloudLook.Look l = look; // 3.12 trading cards: the cyanometer (or the cloud's cover) on the card's back
        final String note = l == null ? null : TradingCards.cloudNote(l.cyan, l.cover);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, id, pic, note);
                BothSaw.afterCatch(CloudActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(CloudActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "cloud-hunt").start();
    }

    /** The picture with the yardsticks, the cloud's name and the numbers on it, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        Canvas c = new Canvas(b);
        marks.paint(c, b.getWidth(), b.getHeight(), true);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String name = picked.isEmpty() ? "Cloud_" + stamp : "Cloud_" + picked.replaceAll("[^A-Za-z]+", "_") + "_" + stamp;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky Cloud Collector" + (picked.isEmpty() ? "" : ": " + picked);
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    final Uri u = MediaSaver.saveJpeg(CloudActivity.this, b, name, e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (u != null) prefs.setLastResultUri(u.toString());
                            if (!isFinishing()) ui.toast("Saved in Pictures/NightSky");
                        }
                    });
                } catch (java.io.IOException | RuntimeException e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) ui.toast("Couldn't save it: " + e.getMessage());
                        }
                    });
                } finally {
                    b.recycle();
                }
            }
        }, "cloud-snap").start();
    }

    @Override
    public void onProblem(String w) {
        status.setText(w);
    }

    // ------------------------------------------------------------------------------------------------
    // the marks on the picture

    /** The yardsticks (1° and 5°), the Sun ringed, and (when asked) the cloud the camera sees, tinted. */
    final class Marks extends View {
        final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG), tint = new Paint(), sunP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2];

        Marks(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            bar.setStyle(Paint.Style.STROKE);
            bar.setStrokeWidth(3 * d);
            bar.setStrokeCap(Paint.Cap.BUTT);
            bar.setColor(Color.WHITE);
            bar.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            word.setTextSize(12 * d);
            word.setFakeBoldText(true);
            word.setColor(Color.WHITE);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            tint.setColor(0x6600E5FF);
            sunP.setStyle(Paint.Style.STROKE);
            sunP.setStrokeWidth(2 * d);
            sunP.setColor(0xFFFFD54F);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        /** The marks on a canvas {@code w} x {@code h} (the screen's, or a snapped picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean caption) {
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density * Math.max(1f, w / (float) Math.max(1, getWidth()));
            // the cloud the camera sees
            boolean[] m = mask;
            int mw = maskW, mh = maskH;
            if (showMask && m != null && mw > 0 && mh > 0) {
                float cw = w / (float) mw, ch = h / (float) mh;
                for (int j = 0; j < mh; j++) {
                    for (int i = 0; i < mw; i++) if (m[j * mw + i]) c.drawRect(i * cw, j * ch, (i + 1) * cw, (j + 1) * ch, tint);
                }
            }
            // the yardsticks: 1° and 5° in the middle of the picture
            double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
            float one = (float) (f * Math.tan(Math.toRadians(1))), five = (float) (f * Math.tan(Math.toRadians(5)));
            float x0 = 14 * d, y5 = h - 44 * d, y1 = y5 - 30 * d;
            bar.setStrokeWidth(3 * d);
            c.drawLine(x0, y1, x0 + one, y1, bar);
            c.drawLine(x0, y1 - 5 * d, x0, y1 + 5 * d, bar);
            c.drawLine(x0 + one, y1 - 5 * d, x0 + one, y1 + 5 * d, bar);
            word.setTextSize(12 * d);
            c.drawText("1°: a little finger", x0 + one + 6 * d, y1 + 4 * d, word);
            c.drawLine(x0, y5, x0 + five, y5, bar);
            c.drawLine(x0, y5 - 5 * d, x0, y5 + 5 * d, bar);
            c.drawLine(x0 + five, y5 - 5 * d, x0 + five, y5 + 5 * d, bar);
            c.drawText("5°: three fingers", x0 + five + 6 * d, y5 + 4 * d, word);
            // the Sun, ringed
            SkyWindow.View v = view(w, h);
            double[] s = sun;
            if (v != null && s != null && s[2] > 0 && v.project(s, p) && v.onScreen(p[0], p[1], 40 * d)) {
                c.drawCircle((float) p[0], (float) p[1], 16 * d, sunP);
                word.setColor(0xFFFFD54F);
                String sun = locked ? "Sun (locked)" : "Sun"; // 3.12 captions fit: before the ring when the Sun is near the right edge
                c.drawText(sun, CanvasPainter.beside(word, sun, (float) p[0], 20 * d, w, 4 * d), (float) p[1] + 5 * d, word);
                word.setColor(Color.WHITE);
            }
            if (caption) {
                CloudLook.Look l = look;
                word.setTextSize(16 * d);
                StringBuilder t = new StringBuilder(picked.isEmpty() ? "Cloud Collector" : picked);
                if (l != null && !Double.isNaN(l.cover)) t.append(String.format(Locale.US, " · %d oktas", Math.round(l.cover * 8)));
                if (l != null && !Double.isNaN(l.cyan)) t.append(String.format(Locale.US, " · cyanometer %.0f", l.cyan));
                CanvasPainter.fit(word, t.toString(), w - 24 * d); // 3.12 captions fit: a long name and both numbers stay on
                c.drawText(t.toString(), 12 * d, 26 * d, word);
                word.setTextSize(13 * d);
                String when = new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, when, w - 24 * d);
                c.drawText(when, 12 * d, 46 * d, word);
            }
        }
    }
}
