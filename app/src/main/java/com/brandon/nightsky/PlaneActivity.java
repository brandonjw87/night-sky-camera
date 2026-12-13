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
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Contrails;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.PlaneFinder;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunLock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The Plane Spotter's camera (3.8): the 5x telephoto finds a plane the open ADS-B networks say is overhead
 * ({@link PlaneData}). Where it is comes from its own broadcast position, carried on along its track to this moment
 * ({@link Planes#look}); the phone's rotation sensor shows the way there (an arrow, then a dashed circle where it should
 * be), put right by the compass's error when the Sun or a plane has just shown it ({@link CompassFix}). Four times a
 * second the picture is searched near there for a speck that stands out from the sky ({@link PlaneFinder}); a speck held
 * {@link #FOUND_RUN} checks in a row is the plane: it's ringed and named, and the compass's error it shows is kept.
 * Snap saves the picture with the plane boxed and named, a close-up of it and its flight in a caption, and catches its
 * Sky Hunt cards. The camera shuts whenever the phone points within {@link #SUN_SHUT_DEG} of the Sun.
 */
public final class PlaneActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    static final String EXTRA_HEX = "hex";
    private static final int REQ_CAMERA = 41;
    /** The camera shuts when the phone points this near the Sun, and opens again past the second (degrees). */
    static final double SUN_SHUT_DEG = 20, SUN_OPEN_DEG = 26;
    /** Checks in a row a speck must be held in, near where the plane should be, to be the plane. */
    static final int FOUND_RUN = 3;
    /** How far from where it should be the speck may be (degrees): the compass's own error. */
    static final double NEAR_DEG = 9;
    /** The picture's frames for the finder: long side (px), how often (ms); the planes asked for again this often (ms). */
    static final int FRAME_LONG = 800;
    static final long FRAME_MS = 250, ASK_MS = 5000;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread work;
    private Handler wh;
    Locator.Place place;
    private double decl;
    HaloCamera camera;
    TextureView texture;
    Guide guide;
    ImageView closeUp;
    TextView status, details, whereLine, lockLine, contrailLine;
    Button snap, another;
    LinearLayout list;
    private SensorManager sensors;
    private MediaActionSound clicks;
    private boolean compassPoor;

    /** The phone's axes into east-north-up (true north) from the rotation sensor, before any correction; null until it reads. */
    volatile double[] devToEnu;
    /** The plane being looked for (its ICAO address; "" none yet), and the planes up now, nearest first. */
    volatile String hex = "";
    volatile List<SkyWindow.Item> up = new ArrayList<SkyWindow.Item>();
    /** The day's contrail outlook (null: no forecast), for the words. */
    volatile Contrails.Outlook contrails;
    /** The last check: what was found, on a frame of this size, and where the plane should have been on it. */
    volatile PlaneFinder.Result last;
    volatile int lastW, lastH;
    volatile int[] lastArgb;
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 17.5;
    /** Shut for pointing at the Sun. */
    boolean sunShut;
    private long shutAtMs;
    /** Checks in a row the speck has been where the plane should be; whether it's the plane; its cards caught this visit. */
    int foundRun;
    boolean found;
    private final java.util.Set<String> caughtNow = new java.util.HashSet<String>();
    private final Runnable ask = new Runnable() {
        @Override
        public void run() {
            askPlanes();
            main.postDelayed(this, ASK_MS);
        }
    };
    private final Runnable place1s = new Runnable() {
        @Override
        public void run() {
            placePlanes();
            main.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        String h = getIntent() != null ? getIntent().getStringExtra(EXTRA_HEX) : null;
        if (h != null) hex = h;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        clicks = new MediaActionSound();
        clicks.load(MediaActionSound.SHUTTER_CLICK);
        work = new HandlerThread("plane-check");
        work.start();
        wh = new Handler(work.getLooper());
        build();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(DayUi.BG);
        LinearLayout col = ui.column();
        col.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(28));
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

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ui.text("PLANE SPOTTER", 28, DayUi.SKY, true);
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
        col.addView(top);
        whereLine = ui.text("Listening for the planes near you…", 15, DayUi.INK, false);
        col.addView(whereLine, ui.gap(4));

        FrameLayout liveBox = new FrameLayout(this);
        liveBox.setBackgroundColor(Color.BLACK);
        texture = new TextureView(this);
        liveBox.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        guide = new Guide(this);
        liveBox.addView(guide, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        closeUp = new ImageView(this);
        closeUp.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(Color.BLACK);
        cb.setStroke(ui.dp(1), DayUi.SKY);
        closeUp.setBackground(cb);
        closeUp.setPadding(ui.dp(1), ui.dp(1), ui.dp(1), ui.dp(1));
        closeUp.setVisibility(View.GONE);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ui.dp(110), ui.dp(110), Gravity.TOP | Gravity.END);
        cl.setMargins(0, ui.dp(8), ui.dp(8), 0);
        liveBox.addView(closeUp, cl);
        status = ui.text("Opening the telephoto…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        liveBox.addView(status, sl);
        col.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        final FrameLayout lb = liveBox;
        liveBox.post(new Runnable() {
            @Override
            public void run() {
                // the 5x's picture is 4:3 on its side: three wide, four tall
                ViewGroup.LayoutParams p = lb.getLayoutParams();
                p.height = lb.getWidth() * 4 / 3;
                lb.setLayoutParams(p);
            }
        });
        details = ui.text("", 12, DayUi.SUB, false);
        col.addView(details, ui.gap(6));
        lockLine = ui.text("", 13, DayUi.SUB, false);
        col.addView(lockLine, ui.gap(4));
        contrailLine = ui.text("", 14, DayUi.INK, false);
        col.addView(contrailLine, ui.gap(6));

        LinearLayout row = new LinearLayout(this);
        snap = ui.button("Snap it", true);
        snap.setTag("plane:snap");
        snap.setEnabled(false);
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        another = ui.button("Another plane", false);
        another.setTag("plane:another");
        another.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                list.setVisibility(list.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        row.addView(snap, ui.weight());
        row.addView(another, ui.weight());
        col.addView(row, ui.gap(12));
        list = ui.column();
        list.setVisibility(View.GONE);
        col.addView(list, ui.gap(8));

        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("HOW TO SPOT ONE", DayUi.SKY));
        tips.addView(ui.text("Follow the arrow until the plane's dashed circle is on the picture, then hold the phone still: the camera "
                + "looks for a speck that stands out from the sky. A white plane in sunshine is a bright dash; seen from below with the Sun "
                + "behind it, a dark one; at night, its lights.\n\n"
                + "Listen first: you often hear a plane before you see it, and its contrail points straight at it.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(tips, ui.gap(16));

        LinearLayout about = ui.card();
        about.addView(ui.kicker("HOW IT KNOWS", DayUi.SKY));
        about.addView(ui.text("Almost every plane broadcasts a radio message twice a second: who it is, where it is from GPS, how high, how "
                + "fast and which way (it's called ADS-B, and since 2020 nearly every plane in American skies must send it). Thousands of "
                + "people round the world run little receivers on their roofs and share what they hear, openly and for free; the app asks "
                + "that network which planes are near your town (only your town: your exact place stays on the phone) and works out "
                + "where each one is in your sky this second.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(about, ui.gap(16));
    }

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        readContrails();
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        main.removeCallbacks(ask);
        main.post(ask);
        main.removeCallbacks(place1s);
        main.post(place1s);
        updateLock();
        startWithPermission();
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(ask);
        main.removeCallbacks(place1s);
        if (sensors != null) sensors.unregisterListener(this);
        closeCamera();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clicks.release();
        work.quitSafely();
    }

    private void readContrails() {
        Locator.Place p = place;
        if (p == null) return;
        String j = Forecasts.json(this, p.latDeg, p.lonDeg);
        contrails = j == null ? null : Contrails.fromOpenMeteo(j, System.currentTimeMillis());
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    private void startWithPermission() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!askedCamera) {
                // once a visit: a camera turned down for good answers at once, and asking again from onResume would loop
                askedCamera = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_CAMERA);
            }
            return;
        }
        startCamera();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code != REQ_CAMERA) return;
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else status.setText("The Plane Spotter needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    void startCamera() {
        if (camera != null || sunShut || isFinishing()) return;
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

    void open(SurfaceTexture st) {
        if (camera != null || sunShut || isFinishing()) return;
        camera = new HaloCamera(this, this, 5f, FRAME_LONG, FRAME_MS, 0f);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            status.setText(why);
            return;
        }
        fovLong = camera.fovLongDeg;
    }

    void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        foundRun = 0;
        found = false;
        snap.setEnabled(false);
        closeUp.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------------------------------------
    // the planes

    /** The planes asked for again (every few seconds while the screen is open). */
    void askPlanes() {
        Locator.Place p = place;
        if (p == null) {
            whereLine.setText("Where you are isn't known yet: allow the location, and the planes near you are found.");
            return;
        }
        if (!PlaneData.allowed(this)) {
            whereLine.setText("Planes come from the internet, and the forecast switch (in Settings) is off: turn it on to see them.");
            return;
        }
        PlaneData.refresh(this, p.latDeg, p.lonDeg, true, new PlaneData.Callback() {
            @Override
            public void done(List<Planes.Plane> planes, String error) {
                if (isFinishing()) return;
                placePlanes();
                if (!error.isEmpty() && planes.isEmpty()) whereLine.setText("The plane networks didn't answer (" + error + "): trying again in a few seconds.");
            }
        });
    }

    /** The planes placed in the sky now (every second), the one looked for chosen, and the words. */
    void placePlanes() {
        Locator.Place p = place;
        if (p == null) return;
        long now = System.currentTimeMillis();
        List<SkyWindow.Item> items = SkyWindow.planes(PlaneData.planes, PlaneData.routes(), p.latDeg, p.lonDeg, heightM(p), now);
        up = items;
        if (hex.isEmpty() || find(items, hex) == null) {
            // none chosen (or it's gone): the nearest one well up, else the nearest
            SkyWindow.Item best = null;
            for (SkyWindow.Item it : items) if (it.altDeg >= 15) {
                best = it;
                break;
            }
            if (best == null && !items.isEmpty()) best = items.get(0);
            if (best != null && !best.hex.equals(hex)) {
                if (!hex.isEmpty()) ui.toast("That plane has flown out of range: here's the next one.");
                choose(best.hex);
            }
        }
        SkyWindow.Item t = find(items, hex);
        if (t == null) {
            whereLine.setText(PlaneData.fetchedMs == 0 ? "Listening for the planes near you…"
                    : "No planes up over the horizon near you right now: try again in a minute.");
        } else {
            whereLine.setText(cap(t.name) + ": " + t.about + ". " + SkyWindowActivity.cap(t.where()) + ".");
            Planes.Plane pl = PlaneData.byHex(hex);
            String ct = pl != null ? Contrails.forPlane(contrails, pl.feet()) : "";
            contrailLine.setText(ct);
            contrailLine.setVisibility(ct.isEmpty() ? View.GONE : View.VISIBLE);
        }
        listPlanes(items);
        guide.invalidate();
    }

    static double heightM(Locator.Place p) {
        return p != null && !Double.isNaN(p.altM) ? p.altM : 0;
    }

    void choose(String h) {
        hex = h;
        foundRun = 0;
        found = false;
        caughtNow.clear();
        closeUp.setVisibility(View.GONE);
        snap.setEnabled(camera != null);
    }

    static SkyWindow.Item find(List<SkyWindow.Item> items, String h) {
        if (h == null || h.isEmpty()) return null;
        for (SkyWindow.Item it : items) if (it.hex.equals(h)) return it;
        return null;
    }

    /** Another plane's list: the nearest dozen, each a tap to look for it. */
    void listPlanes(List<SkyWindow.Item> items) {
        list.removeAllViews();
        int n = 0;
        for (final SkyWindow.Item it : items) {
            if (n++ >= 12) break;
            Button b = ui.button(cap(it.name) + " · " + it.about.replaceFirst(", [0-9,]+ miles away$", "") + " · " + it.where(), it.hex.equals(hex));
            b.setAllCaps(false);
            b.setTag("plane:pick:" + it.hex);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    choose(it.hex);
                    list.setVisibility(View.GONE);
                    placePlanes();
                }
            });
            list.addView(b, ui.gap(4));
        }
        if (n == 0) list.addView(ui.text("No planes up near you right now.", 14, DayUi.SUB, false));
    }

    /** The plane looked for, placed now (null: none). */
    SkyWindow.Item target() {
        return find(up, hex);
    }

    /** Where the plane looked for is now (east-north-up), and a second on; null if there's none. */
    double[][] targetNow(long ms) {
        SkyWindow.Item t = target();
        if (t == null) return null;
        return new double[][]{SkyWindow.satAt(t, t.placedMs, ms), SkyWindow.satAt(t, t.placedMs, ms + 1000)};
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        devToEnu = SkyWindow.deviceToEnu(rm, decl);
        sunCheck();
        guide.postInvalidateOnAnimation();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        compassPoor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
    }

    /** The phone's axes into east-north-up with the compass put right, if something showed how lately. */
    double[] pose() {
        double[] d = devToEnu;
        if (d == null) return null;
        double fx = CompassFix.get();
        return Double.isNaN(fx) ? d : Rot.mul(SunLock.turn(fx), d);
    }

    /** The screen's 5x picture as a camera, the compass put right (null until the sensor reads). */
    SkyWindow.View view(int w, int h) {
        double[] p = pose();
        if (p == null || w <= 0 || h <= 0) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        return new SkyWindow.View(w, h, f, SkyWindow.viewToEnu(p));
    }

    /** How far the phone's back is from the Sun (degrees; NaN unknown or the Sun down). */
    double fromSun() {
        Locator.Place pl = place;
        double[] p = pose();
        if (pl == null || p == null) return Double.NaN;
        double[] s = Astro.sunEnu(System.currentTimeMillis(), pl.latDeg * Astro.DEG, pl.lonDeg * Astro.DEG);
        if (s[2] < -0.02) return Double.NaN;
        double[] axis = {-p[2], -p[5], -p[8]};
        return Astro.sep(axis, s) / Astro.DEG;
    }

    /** Shut the camera when the phone points near the Sun; open it again once it has turned well away. */
    void sunCheck() {
        double a = fromSun();
        if (Double.isNaN(a)) {
            if (sunShut) {
                sunShut = false;
                startCamera();
            }
            return;
        }
        if (!sunShut && a < SUN_SHUT_DEG) {
            sunShut = true;
            shutAtMs = SystemClock.elapsedRealtime();
            closeCamera();
            status.setText("That's toward the Sun! The camera is off until you turn away. Never look at the Sun.");
            guide.performHapticFeedback(HapticFeedbackConstants.REJECT);
        } else if (sunShut && a > SUN_OPEN_DEG && SystemClock.elapsedRealtime() - shutAtMs > 1500) {
            sunShut = false;
            status.setText("Opening the telephoto…");
            startCamera();
        }
    }

    void updateLock() {
        String by = CompassFix.by();
        if (!by.isEmpty()) {
            lockLine.setText(String.format(Locale.US, "The arrow is set by %s: the compass was %.0f° off.", by, Math.abs(CompassFix.get())));
        } else if (compassPoor) {
            lockLine.setText("The compass needs waking up: wave the phone in a figure 8, then the arrow is right to a few degrees.");
        } else {
            lockLine.setText("The arrow is by the compass, so it may be a few degrees out. Once the camera finds a plane, the plane itself "
                    + "puts the compass right.");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // each frame: the finder, on the checker's thread

    @Override
    public void onFrame(final HaloCamera.Frame f) {
        wh.removeCallbacksAndMessages(null);
        wh.post(new Runnable() {
            @Override
            public void run() {
                check(f);
            }
        });
    }

    /** Where the plane should be on the frame, and the finder there. */
    void check(HaloCamera.Frame f) {
        long now = System.currentTimeMillis();
        double[][] t = targetNow(now);
        double[] p = pose();
        if (f == null || p == null) return;
        double fp = (f.h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        SkyWindow.View v = new SkyWindow.View(f.w, f.h, fp, SkyWindow.viewToEnu(p));
        double pxPerDeg = fp * Math.tan(Math.toRadians(1));
        double ex = Double.NaN, ey = Double.NaN, mx = 0, my = 0, expect = Double.NaN;
        double[] q = new double[2], q2 = new double[2];
        if (t != null && v.project(t[0], q)) {
            ex = q[0];
            ey = q[1];
            if (v.project(t[1], q2)) {
                double n = Math.hypot(q2[0] - q[0], q2[1] - q[1]);
                if (n > 1e-6) {
                    mx = (q2[0] - q[0]) / n;
                    my = (q2[1] - q[1]) / n;
                }
            }
            SkyWindow.Item it = target();
            Planes.Plane pl = PlaneData.byHex(hex);
            Planes.Type k = pl != null ? pl.kind() : null;
            if (it != null && k != null && k.lengthM > 0) expect = PlaneFinder.expectedPx(k.lengthM, it.km * 1000, pxPerDeg);
        }
        // the plane well off the picture: nothing to look for
        boolean onPicture = !Double.isNaN(ex) && ex > -NEAR_DEG * pxPerDeg && ey > -NEAR_DEG * pxPerDeg && ex < f.w + NEAR_DEG * pxPerDeg
                && ey < f.h + NEAR_DEG * pxPerDeg;
        final PlaneFinder.Result r = onPicture ? PlaneFinder.find(f.argb, f.w, f.h, ex, ey, NEAR_DEG * pxPerDeg, mx, my, expect) : new PlaneFinder.Result();
        // how far the speck is from where the plane should be (degrees), and the compass's error it shows
        double off = Double.NaN, heading = Double.NaN;
        if (r.ok && t != null) {
            double[] seen = v.enuAt(r.x, r.y);
            off = Astro.sep(seen, t[0]) / Astro.DEG;
            double[] raw = devToEnu;
            if (raw != null) {
                double[] seenRaw = new SkyWindow.View(f.w, f.h, fp, SkyWindow.viewToEnu(raw)).enuAt(r.x, r.y);
                heading = MoonGeo.norm180((Astro.azimuth(t[0]) - Astro.azimuth(seenRaw)) / Astro.DEG);
            }
        }
        lastArgb = f.argb;
        lastW = f.w;
        lastH = f.h;
        last = r;
        final double fOff = off, fHeading = heading;
        final boolean fOn = onPicture;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) seen(r, fOff, fHeading, fOn);
            }
        });
    }

    /** What the check found (main thread): the run, the plane, the compass, the words and the close-up. */
    void seen(PlaneFinder.Result r, double off, double heading, boolean onPicture) {
        SkyWindow.Item t = target();
        boolean near = r.ok && !Double.isNaN(off) && off <= NEAR_DEG;
        foundRun = near ? foundRun + 1 : 0;
        if (!found && foundRun >= FOUND_RUN && t != null) {
            found = true;
            guide.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            if (!Double.isNaN(heading) && Math.abs(heading) < 25) {
                CompassFix.set(heading, "a plane (" + t.name + ")");
                updateLock();
            }
        }
        if (found && foundRun == 0 && !r.ok) found = false;
        String w;
        if (t == null) {
            w = "No plane to look for yet.";
        } else if (found) {
            w = "There it is: " + t.name + "! Snap it." + (r.trail ? " It's leaving a contrail." : "");
        } else if (!onPicture) {
            w = arrowWords();
        } else if (r.ok && !near) {
            w = "Something's in the picture, but not where " + t.name + " should be: hold on its dashed circle.";
        } else {
            w = t.name + " should be in the dashed circle: hold still while the camera looks…";
        }
        status.setText(w);
        HaloCamera c = camera;
        details.setText(String.format(Locale.US, "The 5x, %.1f° across%s%s", fovLong, r.noise > 0 ? String.format(Locale.US, " · sky noise %.1f", r.noise) : "",
                PlaneData.source.isEmpty() ? "" : " · planes from " + PlaneData.source));
        snap.setEnabled(c != null);
        Bitmap b = found ? crop(lastArgb, lastW, lastH, r) : null;
        if (b != null) {
            closeUp.setImageBitmap(b);
            closeUp.setVisibility(View.VISIBLE);
        } else {
            closeUp.setVisibility(View.GONE);
        }
        guide.invalidate();
    }

    /** A close-up of the plane from an analysis frame: a square round it, four times as big. */
    static Bitmap crop(int[] argb, int w, int h, PlaneFinder.Result r) {
        if (argb == null || r == null || !r.ok) return null;
        int side = (int) Math.max(24, Math.min(120, r.lengthPx * 3 + 16));
        int x0 = (int) Math.round(r.x - side / 2.0), y0 = (int) Math.round(r.y - side / 2.0);
        int[] px = new int[side * side];
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int sx = Math.max(0, Math.min(w - 1, x0 + x)), sy = Math.max(0, Math.min(h - 1, y0 + y));
                px[y * side + x] = argb[sy * w + sx];
            }
        }
        Bitmap small = Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888);
        Bitmap big = Bitmap.createScaledBitmap(small, side * 4, side * 4, false);
        if (big != small) small.recycle();
        return big;
    }

    /** "Delta 1234: 14° to the left and 6° higher". */
    String arrowWords() {
        SkyWindow.Item t = target();
        SkyWindow.View vw = view(Math.max(1, guide.getWidth()), Math.max(1, guide.getHeight()));
        double[][] e = targetNow(System.currentTimeMillis());
        if (t == null || e == null) return "Looking for planes…";
        if (vw == null) return "Hold the phone up to the sky.";
        double[] c = vw.inView(e[0]);
        double right = Math.toDegrees(Math.atan2(c[0], c[2])), upd = Math.toDegrees(Math.atan2(-c[1], c[2]));
        StringBuilder sb = new StringBuilder(t.name + ": ");
        int n0 = sb.length();
        if (Math.abs(right) >= 2) sb.append(String.format(Locale.US, "%.0f° to the %s", Math.abs(right), right > 0 ? "right" : "left"));
        if (Math.abs(upd) >= 2) {
            if (sb.length() > n0) sb.append(" and ");
            sb.append(String.format(Locale.US, "%.0f° %s", Math.abs(upd), upd > 0 ? "higher" : "lower"));
        }
        if (sb.length() == n0) sb.append("follow the arrow");
        return sb.toString();
    }

    @Override
    public void onProblem(String why) {
        status.setText(why);
    }

    // ------------------------------------------------------------------------------------------------
    // the photo and the cards

    /** The picture with the plane boxed and named, its close-up and its flight, saved in Pictures/NightSky; its cards caught. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        clicks.play(MediaActionSound.SHUTTER_CLICK);
        Canvas c = new Canvas(b);
        guide.paint(c, b.getWidth(), b.getHeight(), true);
        PlaneFinder.Result r = last;
        int fw = lastW, fh = lastH;
        if (found && r != null && r.ok && fw > 0) {
            // the close-up from the photo itself (sharper than the finder's frame)
            double sx = b.getWidth() / (double) fw, sy = b.getHeight() / (double) fh;
            double side = Math.max(48, Math.min(b.getWidth() / 3.0, (r.lengthPx * 3 + 16) * sx));
            int cx = (int) Math.round(r.x * sx), cy = (int) Math.round(r.y * sy);
            Rect src = new Rect((int) (cx - side / 2), (int) (cy - side / 2), (int) (cx + side / 2), (int) (cy + side / 2));
            int inset = b.getWidth() / 3;
            RectF dst = new RectF(b.getWidth() - inset - inset / 12f, inset / 12f, b.getWidth() - inset / 12f, inset + inset / 12f);
            Bitmap copy = Bitmap.createBitmap(b, Math.max(0, src.left), Math.max(0, src.top),
                    Math.max(1, Math.min(b.getWidth(), src.right) - Math.max(0, src.left)), Math.max(1, Math.min(b.getHeight(), src.bottom) - Math.max(0, src.top)));
            c.drawBitmap(copy, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
            copy.recycle();
            Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(2, b.getWidth() / 360f));
            edge.setColor(Color.WHITE);
            c.drawRect(dst, edge);
        }
        SkyWindow.Item t = target();
        String when = new SimpleDateFormat("h:mm a, MMMM d, yyyy", Locale.US).format(new Date());
        String cap1 = t != null ? cap(t.name) + " · " + t.about : "A plane";
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(b.getWidth() / 32f);
        String cap2 = "Plane Spotter · " + when;
        // (3.11) a long plane's words ran off the picture: both lines smaller until each fits
        CanvasPainter.fit(tp, cap1, b.getWidth() * 0.95f);
        CanvasPainter.fit(tp, cap2, b.getWidth() * 0.95f);
        tp.setColor(Color.WHITE);
        tp.setShadowLayer(b.getWidth() / 200f, 0, 0, Color.BLACK);
        c.drawText(cap1, b.getWidth() / 40f, b.getHeight() - b.getWidth() / 14f, tp);
        c.drawText(cap2, b.getWidth() / 40f, b.getHeight() - b.getWidth() / 32f, tp);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String name = t != null ? t.name.replaceAll("[^A-Za-z0-9]+", "") : "plane";
        final String[] cards = found && t != null && t.cards != null ? t.cards : new String[0];
        final Bitmap card = Bitmap.createScaledBitmap(b, Hunt.SNAP, Hunt.SNAP * b.getHeight() / Math.max(1, b.getWidth()), true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                Uri u = null;
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky: Plane Spotter";
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    u = MediaSaver.saveJpeg(PlaneActivity.this, b, "Plane_" + name + "_" + stamp, e);
                } catch (java.io.IOException | RuntimeException x) {
                    fail = x.getMessage();
                } finally {
                    b.recycle();
                }
                final List<SkyHunt.Outcome> got = new ArrayList<SkyHunt.Outcome>();
                for (String id : cards) {
                    if (caughtNow.contains(id)) continue;
                    SkyHunt.Outcome o = Hunt.catchDay(getApplicationContext(), id, card);
                    BothSaw.afterCatch(PlaneActivity.this, o, card); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                    if (o != null) got.add(o);
                    caughtNow.add(id);
                }
                card.recycle();
                final Uri saved = u;
                final String f = fail;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (saved != null) prefs.setLastResultUri(saved.toString());
                        if (isFinishing()) return;
                        StringBuilder sb = new StringBuilder(f == null ? "Saved in Pictures/NightSky" : "Couldn't save it: " + f);
                        int pts = 0;
                        boolean fresh = false;
                        SkyHunt.Outcome best = null;
                        for (SkyHunt.Outcome o : got) {
                            pts += o.points;
                            if (o.fresh) {
                                fresh = true;
                                if (best == null) best = o;
                            }
                        }
                        if (best != null) {
                            HuntSounds.play(PlaneActivity.this, Chimes.forCatch(best));
                            for (String s : best.lines()) sb.append(" · ").append(s);
                        }
                        if (pts > 0) sb.append(" · +").append(pts);
                        else if (!found) sb.append(" · the camera hadn't found the plane yet, so no card");
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "plane-snap").start();
    }

    static String cap(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // the way to the plane, on the picture

    /** An arrow to the plane from the edge, a dashed circle where it should be, a box on it once found, and the Sun warning. */
    final class Guide extends View {
        final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG),
                arrow = new Paint(Paint.ANTI_ALIAS_FLAG), warn = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2], p2 = new double[2];

        Guide(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            box.setStyle(Paint.Style.STROKE);
            box.setStrokeWidth(2.5f * d);
            box.setColor(0xFF69F0AE);
            dash.set(box);
            dash.setStrokeWidth(2f * d);
            dash.setColor(Color.WHITE);
            dash.setPathEffect(new DashPathEffect(new float[]{6 * d, 6 * d}, 0));
            word.setTextSize(14 * d);
            word.setColor(Color.WHITE);
            word.setFakeBoldText(true);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            arrow.setColor(0xFFFFD54F);
            arrow.setStyle(Paint.Style.FILL);
            warn.setColor(0xB0C62828);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        void paint(Canvas c, int w, int h, boolean photo) {
            float d = getResources().getDisplayMetrics().density * (photo && getWidth() > 0 ? (float) w / getWidth() : 1f);
            word.setTextSize(14 * d);
            if (sunShut) {
                c.drawRect(0, 0, w, h, warn);
                word.setTextAlign(Paint.Align.CENTER);
                c.drawText("Too near the Sun!", w / 2f, h / 2f - 10 * d, word);
                c.drawText("Turn away: the camera opens again", w / 2f, h / 2f + 12 * d, word);
                word.setTextAlign(Paint.Align.LEFT);
                return;
            }
            SkyWindow.Item t = target();
            PlaneFinder.Result r = last;
            if (found && r != null && r.ok && lastW > 0 && t != null) {
                float sx = w / (float) lastW, sy = h / (float) lastH;
                float x = (float) r.x * sx, y = (float) r.y * sy, half = (float) Math.max(16 * d, r.lengthPx * sx * 1.4);
                box.setStrokeWidth(2.5f * d);
                c.drawRect(x - half, y - half, x + half, y + half, box);
                String l1 = t.name;
                String l2 = t.about.replaceFirst(", [0-9,]+ miles away$", "");
                // 3.12 captions fit: both lines made smaller if need be, and the wider kept on the picture
                CanvasPainter.fit(word, l1, w - 12 * d);
                float f1 = word.getTextSize(), w1 = word.measureText(l1);
                word.setTextSize(12 * d);
                CanvasPainter.fit(word, l2, w - 12 * d);
                float f2 = word.getTextSize(), w2 = word.measureText(l2);
                float lx = Math.max(6 * d, Math.min(w - Math.max(w1, w2) - 6 * d, x - half));
                float ly = y + half + 18 * d;
                if (ly > h - 40 * d) ly = y - half - 26 * d;
                word.setTextSize(f1);
                c.drawText(l1, lx, ly, word);
                word.setTextSize(f2);
                c.drawText(l2, lx, ly + 16 * d, word);
                word.setTextSize(14 * d);
                return;
            }
            SkyWindow.View vw = view(w, h);
            double[][] e = targetNow(System.currentTimeMillis());
            if (t == null || vw == null || e == null) return;
            if (vw.project(e[0], p) && vw.onScreen(p[0], p[1], -16 * d)) {
                float rr = 40 * d;
                dash.setStrokeWidth(2f * d);
                c.drawCircle((float) p[0], (float) p[1], rr, dash);
                // which way it's flying
                if (vw.project(e[1], p2)) {
                    double ax = p2[0] - p[0], ay = p2[1] - p[1], n = Math.hypot(ax, ay);
                    if (n > 1e-3) {
                        ax /= n;
                        ay /= n;
                        float bx = (float) (p[0] + ax * (rr + 6 * d)), by = (float) (p[1] + ay * (rr + 6 * d));
                        Path a = new Path();
                        a.moveTo(bx + (float) (ax * 12 * d), by + (float) (ay * 12 * d));
                        a.lineTo(bx - (float) (ay * 7 * d), by + (float) (ax * 7 * d));
                        a.lineTo(bx + (float) (ay * 7 * d), by - (float) (ax * 7 * d));
                        a.close();
                        c.drawPath(a, arrow);
                    }
                }
                String here = t.name + " should be here"; // 3.12 captions fit: kept on the picture near either edge
                CanvasPainter.fit(word, here, w - 12 * d);
                float hw = word.measureText(here);
                c.drawText(here, Math.max(6 * d, Math.min(w - hw - 6 * d, (float) p[0] - 70 * d)), (float) p[1] + rr + 20 * d, word);
                word.setTextSize(14 * d);
                return;
            }
            // off the picture: an arrow at the edge, pointing the way
            double[] cv = vw.inView(e[0]);
            double ax = cv[0], ay = cv[1];
            if (cv[2] < 0 && Math.hypot(ax, ay) < 1e-6) ax = 1;
            double n = Math.hypot(ax, ay);
            ax /= n;
            ay /= n;
            float cx = w / 2f, cy = h / 2f;
            double k = Math.min((cx - 40 * d) / Math.max(1e-6, Math.abs(ax)), (cy - 40 * d) / Math.max(1e-6, Math.abs(ay)));
            float tx = (float) (cx + ax * k), ty = (float) (cy + ay * k);
            float len = 26 * d, half = 14 * d;
            Path a = new Path();
            a.moveTo(tx + (float) (ax * len * 0.6), ty + (float) (ay * len * 0.6));
            a.lineTo(tx - (float) (ax * len * 0.4 - ay * half), ty - (float) (ay * len * 0.4 + ax * half));
            a.lineTo(tx - (float) (ax * len * 0.4 + ay * half), ty - (float) (ay * len * 0.4 - ax * half));
            a.close();
            c.drawPath(a, arrow);
            String lbl = t.name;
            float tw = word.measureText(lbl);
            float lx = (float) (tx - ax * 40 * d) - tw / 2, ly = (float) (ty - ay * 40 * d) + 5 * d;
            c.drawText(lbl, Math.max(4 * d, Math.min(w - tw - 4 * d, lx)), Math.max(18 * d, Math.min(h - 8 * d, ly)), word);
        }
    }

    /** For the robots: the time zone's day words. */
    static String today() {
        SimpleDateFormat f = new SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new Date());
    }

    /** For the robots: the routes known. */
    static Map<String, Planes.Route> routes() {
        return Collections.unmodifiableMap(PlaneData.routes());
    }
}
