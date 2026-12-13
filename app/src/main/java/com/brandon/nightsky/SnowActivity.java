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

import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SnowLook;
import com.brandon.nightsky.processing.Snowflakes;
import com.brandon.nightsky.processing.TradingCards;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Snowflake Catcher (3.9). Catch falling snow on a dark glove or sleeve and hold the phone a few centimetres over
 * it: the widest camera focuses as close as it goes (its macro focus), and the middle of its picture, at the camera's
 * full detail, is measured a little more than once a second ({@link SnowLook}: the crystal found, its size in
 * millimetres from how near the lens focused, how six-fold it is, its arms and their branches, how solid, how long and
 * thin, frosted with rime or clumped). That is weighed with where it grew: the forecast's temperature and humidity in
 * the clouds overhead, read on Nakaya's diagram ({@link Snowflakes}: plates near 0 °C and at -10 to -22 °C, needles and
 * columns at -4 to -10 °C, the big branched stars at -12 to -17 °C in humid cloud). The three likeliest kinds are
 * offered, each with why; the person says which it is, as with the clouds, and that's the catch. Snap saves the
 * picture with a millimetre scale on it.
 */
public final class SnowActivity extends Activity implements HaloCamera.Listener {
    private static final int REQ_CAMERA = 43;
    /** The middle of the picture measured (share of its short side), the frames' most pixels, and how often (ms). */
    static final float CROP = 0.45f;
    static final int LONG = 1024;
    static final long EVERY_MS = 700;
    /** When the lens's focus isn't known: a typical close-focus distance (mm), said as "about". */
    static final double DEFAULT_MM = 30;
    /** How much of each check's points a kind's running score takes. */
    static final double SMOOTH = 0.45;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    HaloCamera camera;
    TextureView texture;
    Marks marks;
    TextView status, sizeLine, guessHead, weatherLine;
    LinearLayout guessBox, allBox;
    Button snap, allChip;
    private HandlerThread work;
    private Handler wh;
    /** Whether a frame is being measured. */
    private final java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean();

    /** The last measurement, its scale (mm per pixel of the measured square; NaN unknown) and whether that scale is the lens's own. */
    volatile SnowLook.Look look;
    volatile double mmPerPx = Double.NaN;
    volatile boolean scaleKnown;
    /** The measured square's size (px), for the overlay. */
    volatile int cropW, cropH;
    /** The forecast's air where the snow grew. */
    volatile Snowflakes.Weather weather;
    final Map<String, Double> score = new HashMap<String, Double>();
    final Map<String, List<String>> why = new HashMap<String, List<String>>();
    final List<String> offered = new ArrayList<String>();
    /** The last kind picked (for Snap), "" none. */
    String picked = "";
    /** Checks done (for the robots). */
    volatile int checks;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        work = new HandlerThread("snow-check");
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
        final FrameLayout live = new FrameLayout(this);
        live.setBackgroundColor(Color.BLACK);
        texture = new TextureView(this);
        live.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        marks = new Marks(this);
        live.addView(marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Opening the camera…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        live.addView(status, sl);
        Button done = ui.button("Done", false);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        dl.setMargins(0, ui.dp(8), ui.dp(8), 0);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        live.addView(done, dl);
        col.addView(live, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        live.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup.LayoutParams p = live.getLayoutParams();
                p.height = live.getWidth() * 4 / 3;
                live.setLayoutParams(p);
            }
        });
        LinearLayout below = ui.column();
        below.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(24));
        col.addView(below);
        TextView title = ui.text("SNOWFLAKE CATCHER", 20, DayUi.SKY, true);
        title.setLetterSpacing(0.08f);
        below.addView(title);
        sizeLine = ui.text("", 15, DayUi.INK, true);
        below.addView(sizeLine, ui.gap(4));
        guessHead = ui.text("", 14, DayUi.SUB, false);
        below.addView(guessHead, ui.gap(8));
        guessBox = ui.column();
        below.addView(guessBox, ui.gap(4));
        allChip = ui.chip("All the kinds", false);
        allChip.setTag("snow:all");
        allChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = allBox.getVisibility() != View.VISIBLE;
                allBox.setVisibility(show ? View.VISIBLE : View.GONE);
                ui.chipStyle(allChip, show);
            }
        });
        below.addView(allChip, ui.gap(10));
        allBox = ui.column();
        allBox.setVisibility(View.GONE);
        for (final Snowflakes.Kind k : Snowflakes.ALL) {
            LinearLayout c = ui.card();
            c.addView(ui.kicker(k.name.toUpperCase(Locale.US), DayUi.SKY));
            c.addView(ui.text(k.looks, 14, DayUi.INK, false), ui.gap(4));
            c.addView(ui.text(k.grows, 13, DayUi.SUB, false), ui.gap(4));
            Button it = ui.button("It's this one!", false);
            it.setTag("snow:pick:" + k.id);
            it.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(k);
                }
            });
            c.addView(it, ui.gap(8));
            allBox.addView(c, ui.gap(8));
        }
        below.addView(allBox, ui.gap(6));
        weatherLine = ui.text("", 13, DayUi.SUB, false);
        below.addView(weatherLine, ui.gap(10));
        snap = ui.button("Snap", true);
        snap.setTag("snow:snap");
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        below.addView(snap, ui.gap(12));
        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("HOW TO CATCH ONE", DayUi.SKY));
        tips.addView(ui.text("Put on a dark glove, or use a dark sleeve or a black card, and leave it outside for a few minutes so it's as "
                + "cold as the air (snow melts on anything warm). Let a few flakes land on it and hold the phone flat over one, about three "
                + "centimetres above, with the flake in the ring. Breathe away from it! The camera focuses as close as it goes and measures "
                + "the crystal: its size in millimetres, its six arms and their branches.\n\n"
                + "Then it checks where your snow grew: the forecast's temperature in the clouds above. Every snow crystal is a record of the "
                + "air it fell through: stars grow at about -15 °C in damp cloud, needles near -5 °C, flat plates near 0 °C and at -10 to "
                + "-20 °C. Ukichiro Nakaya worked that out in the 1930s by growing snow crystals in his lab in Japan. Wilson Bentley, a "
                + "farmer in Vermont, photographed over 5,000 of them, from 1885. Collect five kinds for the Snowflake Bentley badge.",
                14, DayUi.INK, false), ui.gap(6));
        below.addView(tips, ui.gap(14));
        showGuesses();
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        readForecast(true);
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
        else status.setText("The Snowflake Catcher needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    @Override
    protected void onPause() {
        super.onPause();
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
        // the widest camera (0.5x: on the Pixel the one with the macro focus), the middle of its picture at full detail,
        // a stop and a half under auto so a white crystal on a dark glove keeps its shading
        camera = new HaloCamera(this, this, 0f, LONG, EVERY_MS, -1.5f);
        camera.macro = true;
        camera.cropFrac = CROP;
        String w = camera.open(st);
        if (w != null) {
            camera = null;
            status.setText(w);
            return;
        }
        status.setText("Hold the phone about 3 cm over a snowflake, the flake in the ring…");
    }

    /** The forecast's air above (when the forecast is on): the one kept, asked for afresh if it's due. */
    void readForecast(boolean ask) {
        final Locator.Place p = place;
        if (p == null) {
            weatherLine.setText("Where you are isn't known yet, so the guesses go by the picture alone.");
            return;
        }
        final Context app = getApplicationContext();
        wh.post(new Runnable() {
            @Override
            public void run() {
                final Snowflakes.Weather w = Snowflakes.fromOpenMeteo(Forecasts.json(app, p.latDeg, p.lonDeg), System.currentTimeMillis());
                weather = w;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        String s = Snowflakes.weatherWords(w);
                        weatherLine.setText(!s.isEmpty() ? s : prefs.forecast() ? "Where your snow grew shows here once the phone is online."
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

    /** Millimetres per pixel of the measured square from the lens's focus (NaN unknown), and whether the focus was known. */
    static double scale(HaloCamera.Frame f, boolean[] known) {
        if (Double.isNaN(f.pxTan) || f.pxTan <= 0) {
            known[0] = false;
            return Double.NaN;
        }
        double fl = Float.isNaN(f.focalMm) || f.focalMm <= 0 ? 2.0 : f.focalMm;
        double d;
        if (!Float.isNaN(f.focusDiopters) && f.focusDiopters > 2) {
            d = 1000.0 / f.focusDiopters;
            known[0] = true;
        } else {
            d = DEFAULT_MM;
            known[0] = false;
        }
        // a thin lens: at d in front of it, the picture is (d - f) / f times the sensor's size
        return Math.max(1, d - fl) * f.pxTan;
    }

    // ------------------------------------------------------------------------------------------------
    // each frame

    @Override
    public void onFrame(final HaloCamera.Frame f) {
        // one at a time: a frame that comes while the last is still being measured is dropped, not queued (each is megabytes)
        if (!busy.compareAndSet(false, true)) return;
        boolean posted = wh.post(new Runnable() {
            @Override
            public void run() {
                try {
                    check(f);
                } finally {
                    busy.set(false);
                }
            }
        });
        if (!posted) busy.set(false);
    }

    /** The measuring and the guesses (checker's thread). */
    void check(HaloCamera.Frame f) {
        if (f == null || f.argb == null) return;
        boolean[] known = new boolean[1];
        final double mm = scale(f, known);
        final boolean k = known[0];
        final SnowLook.Look l = SnowLook.measure(f.argb, f.w, f.h, Double.isNaN(mm) ? 0.02 : mm);
        final List<Snowflakes.Guess> g = Snowflakes.guess(l, weather);
        final int fw = f.w, fh = f.h;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                look = l;
                mmPerPx = mm;
                scaleKnown = k;
                cropW = fw;
                cropH = fh;
                checks++;
                measured(l, g);
            }
        });
    }

    /** A check's results on the screen: the size line and the offer (smoothed). */
    void measured(SnowLook.Look l, List<Snowflakes.Guess> g) {
        if (l == null || !l.found) {
            // what the measuring says to do: nothing there, out of focus, cut off, too small, on something too bright
            sizeLine.setText(l == null ? "No crystal in the ring yet." : Snowflakes.lookWords(l, scaleKnown));
            status.setText("Hold the phone about 3 cm over a snowflake, the flake in the ring…");
            offered.clear();
            score.clear();
            showGuesses();
            marks.invalidate();
            return;
        }
        sizeLine.setText(Snowflakes.lookWords(l, scaleKnown));
        for (Snowflakes.Guess q : g) {
            Double old = score.get(q.kind.id);
            score.put(q.kind.id, old == null ? q.points : old * (1 - SMOOTH) + q.points * SMOOTH);
            why.put(q.kind.id, q.why);
        }
        List<String> best = new ArrayList<String>(score.keySet());
        java.util.Collections.sort(best, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return Double.compare(score.get(b), score.get(a));
            }
        });
        List<String> top = best.subList(0, Math.min(3, best.size()));
        if (!top.equals(offered)) {
            offered.clear();
            offered.addAll(top);
        }
        showGuesses();
        status.setText(String.format(Locale.US, "A crystal, %s%.1f mm across", scaleKnown ? "" : "about ", l.sizeMm));
        marks.invalidate();
    }

    /** Whether a crystal is in the picture now, to be named. */
    boolean found() {
        SnowLook.Look l = look;
        return l != null && l.found;
    }

    /** The three kinds offered, best first, each with why and a button to say it's the one. */
    void showGuesses() {
        guessBox.removeAllViews();
        if (!found()) {
            guessHead.setText("Hold the phone over a snowflake: the three likeliest kinds show here.");
            return;
        }
        guessHead.setText("What kind is it? The three likeliest, best first. You decide: tap the one it is.");
        for (int i = 0; i < offered.size(); i++) {
            final Snowflakes.Kind k = Snowflakes.byId(offered.get(i));
            if (k == null) continue;
            LinearLayout c = ui.card(i == 0 ? DayUi.SKY : DayUi.LINE);
            c.addView(ui.text(String.format(Locale.US, "%d. %s", i + 1, k.name), 17, DayUi.INK, true));
            List<String> w = why.get(k.id);
            StringBuilder sb = new StringBuilder();
            if (w != null) for (int j = 0; j < Math.min(3, w.size()); j++) sb.append(sb.length() > 0 ? "\n" : "").append("• ").append(w.get(j));
            if (sb.length() == 0) sb.append(k.looks);
            c.addView(ui.text(sb.toString(), 13, DayUi.SUB, false), ui.gap(4));
            Button it = ui.button("It's " + article(k.name) + "!", i == 0);
            it.setTag("snow:pick:" + k.id);
            it.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(k);
                }
            });
            c.addView(it, ui.gap(8));
            guessBox.addView(c, ui.gap(6));
        }
    }

    /** "a stellar dendrite", "needles", "graupel": a kind's name for "It's ...!". */
    static String article(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith("s") || n.equals("graupel")) return n;
        return ("aeiou".indexOf(n.charAt(0)) >= 0 ? "an " : "a ") + n;
    }

    /** The person says which kind it is: caught for Sky Hunt, if there's a crystal in the picture to be it. */
    void pick(Snowflakes.Kind k) {
        if (!found()) {
            ui.toast("Hold the phone over the snowflake first: there's no crystal in the ring.");
            return;
        }
        picked = k.name;
        catchCard(k.card());
        ui.toast(k.name + "! " + k.grows);
    }

    /** A card caught: kept with a snapshot of the picture, its sound and its words. */
    private void catchCard(final String id) {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        final SnowLook.Look l = look; // 3.12 trading cards: the crystal's size on the card's back
        final String note = l == null || !l.found ? null : TradingCards.snowNote(l.sizeMm, scaleKnown);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, id, pic, note);
                BothSaw.afterCatch(SnowActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(SnowActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "snow-hunt").start();
    }

    /** The picture with the ring, a millimetre scale and the crystal's name on it, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        Canvas c = new Canvas(b);
        marks.paint(c, b.getWidth(), b.getHeight(), true);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String name = picked.isEmpty() ? "Snowflake_" + stamp : "Snowflake_" + picked.replaceAll("[^A-Za-z]+", "_") + "_" + stamp;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky Snowflake Catcher" + (picked.isEmpty() ? "" : ": " + picked);
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    final Uri u = MediaSaver.saveJpeg(SnowActivity.this, b, name, e);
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
        }, "snow-snap").start();
    }

    @Override
    public void onProblem(String w) {
        status.setText(w);
    }

    // ------------------------------------------------------------------------------------------------
    // the marks on the picture

    /** The ring the flake goes in (the part measured), the crystal's outline as found, and a millimetre scale. */
    final class Marks extends View {
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG),
                arm = new Paint(Paint.ANTI_ALIAS_FLAG);

        Marks(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2 * d);
            ring.setColor(0xCCFFFFFF);
            ring.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            bar.setStyle(Paint.Style.STROKE);
            bar.setStrokeWidth(3 * d);
            bar.setColor(Color.WHITE);
            bar.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            word.setTextSize(12 * d);
            word.setFakeBoldText(true);
            word.setColor(Color.WHITE);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            arm.setStyle(Paint.Style.STROKE);
            arm.setStrokeWidth(2 * d);
            arm.setColor(0xFF4FC3F7);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        /** The marks on a canvas {@code w} x {@code h} (the screen's, or a snapped picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean caption) {
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density * Math.max(1f, w / (float) Math.max(1, getWidth()));
            // the measured square is the middle CROP of the short side: as a ring on the picture
            float side = Math.min(w, h) * CROP, cx = w / 2f, cy = h / 2f;
            c.drawCircle(cx, cy, side / 2, ring);
            SnowLook.Look l = look;
            int cw = cropW;
            float k = cw > 0 ? side / cw : 1;
            if (l != null && l.found) {
                // the crystal's middle and its arms, as found
                float x = cx - side / 2 + (float) l.cx * k, y = cy - side / 2 + (float) l.cy * k;
                float r = (float) (l.radiusPx * k);
                c.drawCircle(x, y, r, arm);
                if (l.arms >= 3) {
                    for (int a = 0; a < l.arms; a++) {
                        double t = Math.toRadians(l.armAngleDeg + 360.0 * a / l.arms);
                        c.drawLine(x, y, x + (float) Math.cos(t) * r, y + (float) Math.sin(t) * r, arm);
                    }
                }
            }
            // a millimetre, to scale
            double mm = mmPerPx;
            if (!Double.isNaN(mm) && mm > 0) {
                float one = (float) (k / mm);
                float x0 = 14 * d, y0 = h - 44 * d;
                c.drawLine(x0, y0, x0 + one, y0, bar);
                c.drawLine(x0, y0 - 5 * d, x0, y0 + 5 * d, bar);
                c.drawLine(x0 + one, y0 - 5 * d, x0 + one, y0 + 5 * d, bar);
                c.drawText(scaleKnown ? "1 mm" : "about 1 mm", x0 + one + 6 * d, y0 + 4 * d, word);
            }
            if (caption) {
                word.setTextSize(16 * d);
                StringBuilder t = new StringBuilder(picked.isEmpty() ? "Snowflake Catcher" : picked);
                if (l != null && l.found) t.append(String.format(Locale.US, " · %.1f mm", l.sizeMm));
                CanvasPainter.fit(word, t.toString(), w - 24 * d); // 3.12 captions fit: a long name and its size stay on
                c.drawText(t.toString(), 12 * d, 26 * d, word);
                word.setTextSize(13 * d);
                String when = new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, when, w - 24 * d);
                c.drawText(when, 12 * d, 46 * d, word);
                word.setTextSize(12 * d);
            }
        }
    }
}
