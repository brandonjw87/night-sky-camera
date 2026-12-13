package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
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
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The Halo &amp; Rainbow Hunter (3.7). Hold the phone up and the wide camera's picture shows where each of the Sun's
 * ice-crystal halos would be right now ({@link HaloOptics}: the 22° halo, the sundogs, the circumzenithal arc, the 46°
 * halo, the circumhorizontal arc, the parhelic circle) and the rainbows round the shadow of your head, placed by the
 * phone's compass and tilt and put right by the Sun itself when it's in the picture (its burnt-white disk is where the
 * Sun really is: {@link HaloFinder#sunBlob}). Twice a second the picture is checked for each one ({@link HaloFinder}):
 * a halo's ring brighter than the sky inside it, a sundog brighter than the sky beside it, a rainbow's band with its
 * colours in the right order. One seen twice running is caught for Sky Hunt. Snap saves the picture with the lines on it.
 */
public final class HaloActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 38;
    /** Checks in a row a feature must be seen in to be caught. */
    static final int CATCH_RUN = 2;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    HaloCamera camera;
    private TextureView texture;
    Lines lines;
    private FrameLayout liveBox;
    TextView status, sunLine, seenLine;
    Button snap;
    private LinearLayout chips;
    private SensorManager sensors;
    private HandlerThread work;
    private Handler wh;

    /** The phone's pose: the screen's camera into east-north-up (true north), from the rotation sensor; null until it reads. */
    volatile double[] viewToEnu;
    /** The Sun lock's correction (applied after the sensor's pose), and whether the Sun has set it. */
    volatile double[] fix = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    volatile boolean locked;
    volatile long lockedAt;
    /** The Sun now (east-north-up) and its features, worked out once a minute. */
    volatile double[] sun;
    volatile List<HaloOptics.Feature> features = new ArrayList<HaloOptics.Feature>();
    private long sunAt;
    /** The last check, and how many checks in a row each feature has been seen in. */
    volatile HaloFinder.Report report;
    private final Map<String, Integer> runs = new HashMap<String, Integer>();
    private final Map<String, Boolean> caughtNow = new HashMap<String, Boolean>();
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 70;
    private volatile HaloCamera.Frame lastFrame;
    private boolean compassPoor;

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
        work = new HandlerThread("halo-check");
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
        lines = new Lines(this);
        liveBox.addView(lines, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Opening the wide camera…", 15, Color.WHITE, true);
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
        TextView title = ui.text("HALO & RAINBOW HUNTER", 20, DayUi.SKY, true);
        title.setLetterSpacing(0.08f);
        below.addView(title);
        sunLine = ui.text("", 14, DayUi.INK, false);
        below.addView(sunLine, ui.gap(4));
        seenLine = ui.text("", 15, DayUi.INK, true);
        below.addView(seenLine, ui.gap(8));
        chips = ui.column();
        below.addView(chips, ui.gap(6));
        snap = ui.button("Snap", true);
        snap.setTag("halo:snap");
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        below.addView(snap, ui.gap(12));
        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("HOW TO HUNT", DayUi.SKY));
        tips.addView(ui.text("Halos come with thin, high, wispy cloud (cirrus), the kind that turns the sky milky. Hide the Sun behind a pole, "
                + "a roof or your hand and they jump out, for your eyes and for the camera. Never look straight at the Sun.\n\n"
                + "Rainbows are always exactly opposite the Sun, round the shadow of your head: stand with the Sun at your back and rain in "
                + "front of you. A garden hose's spray makes one too!\n\n"
                + "The lines come from the phone's compass. When the Sun is in the picture, the app sees where it really is and puts them "
                + "right (Sun lock).", 14, DayUi.INK, false), ui.gap(6));
        below.addView(tips, ui.gap(14));
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        updateSun(true);
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        else status.setText("This phone has no rotation sensor: the lines can't be placed.");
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
        else status.setText("The Halo Hunter needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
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
        camera = new HaloCamera(this, this);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            status.setText(why);
            return;
        }
        fovLong = camera.fovLongDeg;
    }

    /** The Sun and its features now (every minute, or at once if {@code now}). */
    void updateSun(boolean now) {
        long t = System.currentTimeMillis();
        if (!now && t - sunAt < 60_000L) return;
        sunAt = t;
        if (place == null) {
            sunLine.setText("Where you are isn't known yet: allow the location on the Photos tab, then come back.");
            return;
        }
        double[] s = Astro.sunEnu(t, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        sun = s;
        features = HaloOptics.features(s);
        double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, s[2]))));
        sunLine.setText(HaloOptics.outlook(alt));
        chips();
    }

    /** Each feature possible now, and what the last check made of it. */
    private void chips() {
        chips.removeAllViews();
        HaloFinder.Report r = report;
        boolean dogsDone = false;
        for (HaloOptics.Feature f : features) {
            if (f.id.startsWith("sundog")) {
                if (dogsDone) continue;
                dogsDone = true;
            }
            String name = f.id.startsWith("sundog") ? "sundogs" : f.name;
            String state;
            int colour = DayUi.SUB;
            if (!f.possible) {
                state = f.note;
            } else {
                HaloFinder.Seen s = r != null ? r.get(f.id) : null;
                if (f.id.startsWith("sundog") && r != null) {
                    HaloFinder.Seen o = r.get(f.id.equals("sundog-left") ? "sundog-right" : "sundog-left");
                    if (o != null && (s == null || o.seen || (!s.inFrame && o.inFrame))) s = o;
                }
                if (s != null && s.seen) {
                    state = "seen!";
                    colour = DayUi.GREEN;
                } else if (s != null && s.inFrame) {
                    state = "in the picture, not seen";
                    colour = DayUi.INK;
                } else {
                    state = "not in the picture";
                }
            }
            TextView t = ui.text(cap(name) + ": " + state, 14, colour, f.possible);
            chips.addView(t, ui.gap(3));
        }
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        viewToEnu = SkyWindow.viewToEnu(SkyWindow.deviceToEnu(rm, decl));
        lines.invalidate();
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
    // each frame (the camera's thread hands it to the checker's)

    @Override
    public void onFrame(final HaloCamera.Frame f) {
        lastFrame = f;
        wh.post(new Runnable() {
            @Override
            public void run() {
                check(f);
            }
        });
    }

    /** The Sun lock, then the check, on the checker's thread. */
    void check(HaloCamera.Frame f) {
        double[] s = sun;
        double[] v0 = viewToEnu;
        if (s == null || v0 == null || f == null) return;
        double fp = (f.h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        // the Sun lock: where the burnt-white Sun is against where the compass says it is. Only the compass's turn about
        // the vertical is taken from it (as the Sky tab's Sun lock does): gravity has the tilt right, and the shortest
        // turn from one to the other would tip the sky as well as turn it (a 9° error read as 7° with the Sun 28° up)
        double[] blob = HaloFinder.sunBlob(f.argb, f.w, f.h);
        if (blob != null) {
            SkyWindow.View raw = new SkyWindow.View(f.w, f.h, fp, v0);
            double[] seenDir = raw.enuAt(blob[0], blob[1]);
            com.brandon.nightsky.processing.StarLock.Fix sf = com.brandon.nightsky.processing.SunLock.fix(seenDir, s, System.currentTimeMillis());
            if (sf != null) {
                fix = locked ? blend(fix, sf.C, 0.35) : sf.C;
                locked = true;
                lockedAt = System.currentTimeMillis();
                // for Venus in daylight: the compass's error about the vertical, as the Sun shows it
                CompassFix.set(com.brandon.nightsky.processing.StarLock.headingOf(fix), "the Sun");
            }
        }
        final SkyWindow.View view = new SkyWindow.View(f.w, f.h, fp, Rot.mul(fix, v0));
        HaloFinder.Sky sky = new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return view.enuAt(x, y);
            }
        };
        final HaloFinder.Report r = HaloFinder.check(f.argb, f.w, f.h, sky, s);
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                report = r;
                seen(r);
            }
        });
    }

    /** A rotation between two, part of the way (renormalised): the lock eases rather than jumps. */
    static double[] blend(double[] a, double[] b, double t) {
        double[] m = new double[9];
        for (int i = 0; i < 9; i++) m[i] = a[i] * (1 - t) + b[i] * t;
        // Gram-Schmidt on the rows
        double[] r0 = {m[0], m[1], m[2]}, r1 = {m[3], m[4], m[5]};
        norm(r0);
        double d = r0[0] * r1[0] + r0[1] * r1[1] + r0[2] * r1[2];
        for (int i = 0; i < 3; i++) r1[i] -= d * r0[i];
        norm(r1);
        double[] r2 = {r0[1] * r1[2] - r0[2] * r1[1], r0[2] * r1[0] - r0[0] * r1[2], r0[0] * r1[1] - r0[1] * r1[0]};
        return new double[]{r0[0], r0[1], r0[2], r1[0], r1[1], r1[2], r2[0], r2[1], r2[2]};
    }

    static void norm(double[] v) {
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (n > 0) for (int i = 0; i < 3; i++) v[i] /= n;
    }

    /** What the check found: the words, the chips, and a catch for anything seen twice running. */
    void seen(HaloFinder.Report r) {
        updateSun(false);
        List<String> now = new ArrayList<String>();
        for (HaloFinder.Seen s : r.all) {
            int run = s.seen ? (runs.containsKey(s.id) ? runs.get(s.id) : 0) + 1 : 0;
            runs.put(s.id, run);
            if (s.seen) now.add(s.id.startsWith("sundog") ? "a sundog" : "the " + s.name);
            if (run >= CATCH_RUN && !caughtNow.containsKey(s.id)) {
                caughtNow.put(s.id, true);
                String card = SkyHunt.dayCard(s.id);
                if (card != null) catchCard(card);
            }
        }
        String lock = locked ? "Sun lock: the lines are where the Sun says. " : compassPoor ? "Wave the phone in a figure 8 to wake up the compass. " : "";
        status.setText(lock + (now.isEmpty() ? "Looking…" : "Seen: " + join(now) + "!"));
        seenLine.setText(now.isEmpty() ? "Nothing yet: point the phone at the Sun's part of the sky (or away from it, for a rainbow)."
                : "In the picture now: " + join(now) + ".");
        chips();
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) sb.append(i == l.size() - 1 ? " and " : ", ");
            sb.append(l.get(i));
        }
        return sb.toString();
    }

    /** A daytime card caught: kept with a snapshot of the picture, its sound and its words. */
    private void catchCard(final String id) {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, id, pic);
                BothSaw.afterCatch(HaloActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(HaloActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "halo-hunt").start();
    }

    /** The picture with the lines on it, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        Canvas c = new Canvas(b);
        lines.paint(c, b.getWidth(), b.getHeight(), true);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky Halo & Rainbow Hunter";
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    final Uri u = MediaSaver.saveJpeg(HaloActivity.this, b, "Halo_" + stamp, e);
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
        }, "halo-snap").start();
    }

    @Override
    public void onProblem(String why) {
        status.setText(why);
    }

    // ------------------------------------------------------------------------------------------------
    // the lines on the picture

    /** Where each feature would be, on the camera's picture: its line, its name, and a tick once it's seen. */
    final class Lines extends View {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), dim = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG),
                sunP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2];

        Lines(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.5f * d);
            line.setStrokeCap(Paint.Cap.ROUND);
            dim.set(line);
            dim.setStrokeWidth(1.5f * d);
            dim.setPathEffect(new DashPathEffect(new float[]{6 * d, 6 * d}, 0));
            word.setTextSize(14 * d);
            word.setFakeBoldText(true);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            sunP.setStyle(Paint.Style.STROKE);
            sunP.setStrokeWidth(2 * d);
            sunP.setColor(0xFFFFD54F);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        /** The lines on a canvas {@code w} x {@code h} (the screen's, or a snapped picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean caption) {
            float d = getResources().getDisplayMetrics().density * Math.max(1f, w / (float) Math.max(1, getWidth()));
            SkyWindow.View v = view(w, h);
            double[] s = sun;
            if (v == null || s == null) return;
            HaloFinder.Report r = report;
            for (HaloOptics.Feature f : features) {
                if (!f.possible || f.curve.isEmpty()) continue;
                HaloFinder.Seen seen = r != null ? r.get(f.id) : null;
                boolean got = seen != null && seen.seen;
                int colour = colour(f.id);
                if (f.id.equals("rainbow") || f.id.equals("rainbow2")) {
                    bands(c, v, f, got, d);
                } else {
                    Paint pp = got ? line : dim;
                    pp.setColor(got ? colour : (colour & 0x00FFFFFF) | 0xB0000000);
                    pp.setStrokeWidth((got ? 3f : 1.6f) * d);
                    drawCurve(c, v, f.curve, f.ring, pp);
                    if (f.spot != null && f.id.startsWith("sundog") && v.project(f.spot, p) && v.onScreen(p[0], p[1], 0)) {
                        c.drawCircle((float) p[0], (float) p[1], 10 * d, pp);
                    }
                }
                label(c, v, f, got, colour, d);
            }
            // the Sun: ringed, never looked at
            if (v.project(s, p) && v.onScreen(p[0], p[1], 40 * d)) {
                sunP.setStrokeWidth(2 * d);
                c.drawCircle((float) p[0], (float) p[1], 16 * d, sunP);
                word.setColor(0xFFFFD54F);
                word.setTextSize(13 * d);
                String sun = locked ? "Sun (locked)" : "Sun"; // 3.12 captions fit: before the ring when the Sun is near the right edge
                c.drawText(sun, CanvasPainter.beside(word, sun, (float) p[0], 20 * d, w, 4 * d), (float) p[1] + 5 * d, word);
            }
            if (caption) {
                word.setTextSize(16 * d);
                word.setColor(Color.WHITE);
                String t = "Halo & Rainbow Hunter · " + new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, t, w - 24 * d); // 3.12 captions fit: on a narrow phone it ran off the right
                c.drawText(t, 12 * d, h - 14 * d, word);
            }
        }

        void drawCurve(Canvas c, SkyWindow.View v, List<double[]> curve, boolean closed, Paint pp) {
            Path path = new Path();
            boolean pen = false;
            int n = curve.size();
            for (int k = 0; k <= n; k++) {
                if (k == n && !closed) break;
                double[] e = curve.get(k % n);
                boolean ok = e[2] > -0.02 && v.project(e, p) && v.onScreen(p[0], p[1], v.width);
                if (ok) {
                    if (pen) path.lineTo((float) p[0], (float) p[1]);
                    else path.moveTo((float) p[0], (float) p[1]);
                }
                pen = ok;
            }
            c.drawPath(path, pp);
        }

        /** A rainbow as its colours: red outside the main bow (inside the second), violet the other side. */
        void bands(Canvas c, SkyWindow.View v, HaloOptics.Feature f, boolean got, float d) {
            double[] anti = {-sun[0], -sun[1], -sun[2]};
            int[] cols = {0xFFE53935, 0xFFFFB300, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA};
            boolean main = f.id.equals("rainbow");
            double lo = main ? HaloOptics.rainbow(1, HaloOptics.WATER_VIOLET) : HaloOptics.rainbow(2, HaloOptics.WATER_RED);
            double hi = main ? HaloOptics.rainbow(1, HaloOptics.WATER_RED) : HaloOptics.rainbow(2, HaloOptics.WATER_VIOLET);
            for (int k = 0; k < cols.length; k++) {
                // from the outside in: red first for the main bow
                double t = k / (double) (cols.length - 1);
                double rad = main ? hi - t * (hi - lo) : lo + t * (hi - lo);
                List<double[]> ring = new ArrayList<double[]>();
                HaloOptics.circle(anti, rad, 3, ring);
                Paint pp = got ? line : dim;
                pp.setColor(got ? cols[k] : (cols[k] & 0x00FFFFFF) | 0x90000000);
                pp.setStrokeWidth((got ? 2.5f : 1.3f) * d);
                drawCurve(c, v, ring, true, pp);
            }
        }

        /** A feature's name at the highest point of its line on the screen. */
        void label(Canvas c, SkyWindow.View v, HaloOptics.Feature f, boolean got, int colour, float d) {
            double bx = Double.NaN, by = Double.POSITIVE_INFINITY;
            List<double[]> pts = f.spot != null && !f.ring ? java.util.Collections.singletonList(f.spot) : f.curve;
            for (double[] e : pts) {
                if (e[2] < 0 || !v.project(e, p) || !v.onScreen(p[0], p[1], -20 * d)) continue;
                if (p[1] < by) {
                    by = p[1];
                    bx = p[0];
                }
            }
            if (Double.isNaN(bx)) return;
            word.setTextSize(14 * d);
            word.setColor(got ? colour : 0xE0FFFFFF);
            String s = (got ? "✓ " : "") + (f.id.startsWith("sundog") ? "sundog" : f.name);
            float tw = word.measureText(s);
            float x = (float) Math.max(4 * d, Math.min(v.width - tw - 4 * d, bx - tw / 2));
            float y = (float) Math.max(18 * d, by - 8 * d);
            c.drawText(s, x, y, word);
        }
    }

    static int colour(String id) {
        if (id.equals("halo22")) return 0xFFFFFFFF;
        if (id.startsWith("sundog")) return 0xFFFFCA28;
        if (id.equals("cza") || id.equals("cha")) return 0xFF4DD0E1;
        if (id.equals("halo46")) return 0xFF90CAF9;
        if (id.equals("parhelic")) return 0xFFE0E0E0;
        return 0xFFFFFFFF;
    }

    /** For the robots: the time zone's day words. */
    static String today() {
        SimpleDateFormat f = new SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new Date());
    }
}
