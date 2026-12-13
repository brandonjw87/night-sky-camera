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
import com.brandon.nightsky.processing.EarthShadow;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Earth's shadow and the Belt of Venus (3.9, from the Sunset Lab): after sunset, the wide camera pointed at the
 * horizon opposite the Sun, with where the two bands should be drawn on its picture ({@link EarthShadow}: the shadow's
 * edge and the Belt's top along half the horizon, from the Sun's depression), and each picture checked for them: darker
 * and bluer below the edge than in the Belt, the Belt pinker than the sky higher up. Seen in two checks running, each is
 * caught. Where the camera points comes from the rotation sensor (the Sun is down, so there's no Sun lock: the bands
 * are half the sky wide, and the height, which matters, comes from gravity).
 */
public final class ShadowActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 44;
    /** Checks in a row a band must be seen in to be caught. */
    static final int CATCH_RUN = 2;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    HaloCamera camera;
    private TextureView texture;
    Bands bands;
    TextView status, sunLine, seenLine;
    private SensorManager sensors;
    private HandlerThread work;
    private Handler wh;

    /** The phone's pose: the screen's camera into east-north-up (true north), from the rotation sensor; null until it reads. */
    volatile double[] viewToEnu;
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 70;
    /** The Sun now (east-north-up) and the bands, worked out every half minute. */
    volatile double[] sun;
    volatile EarthShadow.View shadow;
    private long sunAt;
    /** The last check, and checks in a row each band has been seen in. */
    volatile EarthShadow.Look look;
    int shadowRun, beltRun;
    boolean shadowCaught, beltCaught;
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
        work = new HandlerThread("shadow-check");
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
        final FrameLayout liveBox = new FrameLayout(this);
        liveBox.setBackgroundColor(Color.BLACK);
        texture = new TextureView(this);
        liveBox.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bands = new Bands(this);
        liveBox.addView(bands, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Opening the wide camera…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        liveBox.addView(status, sl);
        col.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        liveBox.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup.LayoutParams p = liveBox.getLayoutParams();
                p.height = liveBox.getWidth() * 4 / 3;
                liveBox.setLayoutParams(p);
            }
        });
        LinearLayout below = ui.column();
        below.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(28));
        col.addView(below);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ui.text("EARTH'S SHADOW", 24, DayUi.SKY, true);
        title.setLetterSpacing(0.12f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = ui.button("Done", false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(close);
        below.addView(top);
        sunLine = ui.text("", 15, DayUi.INK, false);
        below.addView(sunLine, ui.gap(6));
        seenLine = ui.text("", 15, DayUi.INK, true);
        below.addView(seenLine, ui.gap(8));
        Button snap = ui.button("Snap", true);
        snap.setTag("shadow:snap");
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        below.addView(snap, ui.gap(12));
        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("WHAT YOU'RE LOOKING AT", DayUi.SKY));
        tips.addView(ui.text("The dark blue-grey band along the horizon opposite the sunset is night itself arriving: the shadow of the whole "
                + "Earth, cast on the air. It rises as the Sun sinks, about as fast as the Sun goes down, and fades into the night sky once "
                + "the Sun is about 4° down.\n\n"
                + "The pink glow just above it, the Belt of Venus, is air still in sunlight: light that skimmed the Earth through so much air "
                + "that only its red is left, scattered back toward you. (Nothing to do with the planet: it's named after the goddess.)\n\n"
                + "Hold the phone level, the horizon across the bottom third of the picture. The dashed lines show where the bands should "
                + "be; they turn solid when the camera sees them.", 14, DayUi.INK, false), ui.gap(6));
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
        else status.setText("This phone has no rotation sensor: the bands can't be placed.");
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
        else status.setText("The Earth's shadow needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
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
        // the 1x at its usual exposure: the twilight sky's own colours, not darkened for the Sun
        camera = new HaloCamera(this, this, 0f, HaloCamera.LONG, HaloCamera.EVERY_MS, 0f);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            status.setText(why);
            return;
        }
        fovLong = camera.fovLongDeg;
    }

    /** The Sun and the bands now (every half minute, or at once if {@code now}). */
    void updateSun(boolean now) {
        long t = System.currentTimeMillis();
        if (!now && t - sunAt < 30_000L) return;
        sunAt = t;
        if (place == null) {
            sunLine.setText("Where you are isn't known yet: allow the location on the Photos tab, then come back.");
            return;
        }
        sun = Astro.sunEnu(t, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        EarthShadow.View v = EarthShadow.at(place.latDeg, place.lonDeg, t);
        shadow = v;
        sunLine.setText(EarthShadow.words(v, TimeZone.getDefault()));
        bands.invalidate();
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        viewToEnu = SkyWindow.viewToEnu(SkyWindow.deviceToEnu(rm, decl));
        bands.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        compassPoor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
    }

    /** The screen's camera now (null until the sensor reads). */
    SkyWindow.View view(int w, int h) {
        double[] v = viewToEnu;
        if (v == null || w <= 0 || h <= 0) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        return new SkyWindow.View(w, h, f, v);
    }

    // ------------------------------------------------------------------------------------------------
    // each picture (the camera's thread hands it to the checker's)

    @Override
    public void onFrame(final HaloCamera.Frame f) {
        wh.post(new Runnable() {
            @Override
            public void run() {
                check(f);
            }
        });
    }

    @Override
    public void onProblem(String why) {
        status.setText(why);
    }

    void check(HaloCamera.Frame f) {
        double[] s = sun;
        final SkyWindow.View view = view(f.w, f.h);
        if (s == null || view == null) return;
        HaloFinder.Sky sky = new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return view.enuAt(x, y);
            }
        };
        final EarthShadow.Look k = EarthShadow.look(f.argb, f.w, f.h, sky, s, Double.NaN);
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                seen(k);
            }
        });
    }

    /** What the check found: the words, the lines, and a catch for a band seen twice running. */
    void seen(EarthShadow.Look k) {
        updateSun(false);
        look = k;
        shadowRun = k.shadow ? shadowRun + 1 : 0;
        beltRun = k.belt ? beltRun + 1 : 0;
        if (shadowRun >= CATCH_RUN && !shadowCaught) {
            shadowCaught = true;
            catchCard("sunset:shadow");
        }
        if (beltRun >= CATCH_RUN && !beltCaught) {
            beltCaught = true;
            catchCard("sunset:belt");
        }
        status.setText((compassPoor ? "Wave the phone in a figure 8 to wake up the compass. " : "")
                + (k.shadow || k.belt ? "Seen!" : "Looking…"));
        seenLine.setText(EarthShadow.lookWords(k));
        bands.invalidate();
    }

    /** A card caught: kept with a snapshot of the picture, its sound and its words. */
    private void catchCard(final String id) {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, id, pic);
                BothSaw.afterCatch(ShadowActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(ShadowActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "shadow-hunt").start();
    }

    /** The picture with the bands drawn, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        Canvas c = new Canvas(b);
        bands.paint(c, b.getWidth(), b.getHeight(), true);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky: the Earth's shadow and the Belt of Venus";
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    final Uri u = MediaSaver.saveJpeg(ShadowActivity.this, b, "Shadow_" + stamp, e);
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
        }, "shadow-snap").start();
    }

    /** Where the bands should be, on the camera's picture: the shadow's edge (blue) and the Belt's top (pink), solid once seen. */
    final class Bands extends View {
        final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG), belt = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG),
                horizon = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2];

        Bands(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeCap(Paint.Cap.ROUND);
            belt.set(edge);
            horizon.set(edge);
            horizon.setColor(0x80FFFFFF);
            horizon.setStrokeWidth(1.2f * d);
            word.setTextSize(14 * d);
            word.setFakeBoldText(true);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        /** The lines on a canvas {@code w} x {@code h} (the screen's, or a snapped picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean caption) {
            float d = getResources().getDisplayMetrics().density * Math.max(1f, w / (float) Math.max(1, getWidth()));
            SkyWindow.View v = view(w, h);
            EarthShadow.View s = shadow;
            EarthShadow.Look k = look;
            if (v == null) return;
            // the level horizon, for holding the phone
            curve(c, v, s != null ? s.az : 90, 0, horizon, -1);
            if (s != null && !Double.isNaN(s.shadowTop)) {
                boolean gotShadow = k != null && k.shadow, gotBelt = k != null && k.belt;
                edge.setColor(gotShadow ? 0xFF64B5F6 : 0xC064B5F6);
                edge.setStrokeWidth((gotShadow ? 3.5f : 2f) * d);
                edge.setPathEffect(gotShadow ? null : new DashPathEffect(new float[]{8 * d, 6 * d}, 0));
                belt.setColor(gotBelt ? 0xFFF48FB1 : 0xC0F48FB1);
                belt.setStrokeWidth((gotBelt ? 3.5f : 2f) * d);
                belt.setPathEffect(gotBelt ? null : new DashPathEffect(new float[]{8 * d, 6 * d}, 0));
                double[] top = curve(c, v, s.az, 1, edge, 0);
                double[] high = curve(c, v, s.az, 2, belt, 1);
                if (top != null) {
                    word.setColor(edge.getColor() | 0xFF000000);
                    String es = (gotShadow ? "✓ " : "") + "Earth's shadow"; // 3.12 captions fit: kept inside the picture
                    c.drawText(es, CanvasPainter.beside(word, es, (float) top[0], 6 * d, w, 4 * d), (float) top[1] + 18 * d, word);
                }
                if (high != null) {
                    word.setColor(belt.getColor() | 0xFF000000);
                    String bv = (gotBelt ? "✓ " : "") + "Belt of Venus";
                    c.drawText(bv, CanvasPainter.beside(word, bv, (float) high[0], 6 * d, w, 4 * d), (float) high[1] - 8 * d, word);
                }
            }
            if (caption) {
                word.setTextSize(16 * d);
                word.setColor(Color.WHITE);
                String t = "Earth's shadow · " + new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, t, w - 24 * d); // 3.12 captions fit
                c.drawText(t, 12 * d, h - 14 * d, word);
                word.setTextSize(14 * d);
            }
        }

        /**
         * A line along the horizon opposite the Sun: {@code which} 0 the horizon itself, 1 the shadow's edge, 2 the Belt's
         * top; drawn on the screen and the point nearest the screen's middle returned (null if none shows).
         */
        double[] curve(Canvas c, SkyWindow.View v, double az0, int which, Paint pp, int band) {
            EarthShadow.View s = shadow;
            Path path = new Path();
            boolean pen = false;
            double[] best = null;
            double bestD = Double.MAX_VALUE;
            for (int k = -90; k <= 90; k++) {
                double az = az0 + k, alt;
                if (which == 0) alt = 0;
                else {
                    double[] b = s != null ? s.bandAt(az) : null;
                    if (b == null) {
                        pen = false;
                        continue;
                    }
                    alt = b[band];
                }
                double a = Math.toRadians(az), e = Math.toRadians(alt);
                double[] enu = {Math.sin(a) * Math.cos(e), Math.cos(a) * Math.cos(e), Math.sin(e)};
                boolean ok = v.project(enu, p) && v.onScreen(p[0], p[1], v.width);
                if (ok) {
                    if (pen) path.lineTo((float) p[0], (float) p[1]);
                    else path.moveTo((float) p[0], (float) p[1]);
                    double dd = Math.abs(p[0] - v.width / 2.0);
                    if (v.onScreen(p[0], p[1], -20) && dd < bestD) {
                        bestD = dd;
                        best = new double[]{p[0], p[1]};
                    }
                }
                pen = ok;
            }
            c.drawPath(path, pp);
            return best;
        }
    }
}
