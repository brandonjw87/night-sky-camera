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
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunLock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Venus in daylight (3.7): the 5x telephoto finds the planet in the blue sky. Where Venus is comes from its orbit
 * ({@link DayGuide#venus}); the phone's rotation sensor shows the way there (an arrow, then a dashed circle where it
 * should be), put right by the compass's error when the Sun has just shown it ({@link CompassFix}); then the camera
 * meters the sky so a point can show in it and looks for the brightest small light ({@link MoonCamera#VENUS}). A light
 * held for {@link #FOUND_RUN} frames within {@link #NEAR_DEG} of where Venus should be is Venus: the Sky Hunt card is
 * caught, and the compass's error it shows is kept for the next look.
 * <p>
 * The Sun: the camera shuts whenever the phone points within {@link #SUN_SHUT_DEG} of it, and the 5x's own bare-Sun
 * check stops it too.
 */
public final class VenusActivity extends Activity implements MoonCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 39;
    /** The camera shuts when the phone points this near the Sun, and opens again past the second (degrees). */
    static final double SUN_SHUT_DEG = 20, SUN_OPEN_DEG = 26;
    /** Frames in a row a light must be held in, near where Venus should be, to be Venus. */
    static final int FOUND_RUN = 8;
    /** How far from where it should be the light may be (degrees): the compass's own error. */
    static final double NEAR_DEG = 12;
    /** The 5x's angle across its long side before the camera says (degrees: the Pixel's 5x). */
    static final double FOV_DEFAULT = 17.5;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    MoonCamera camera;
    TextureView texture;
    Guide guide;
    private ImageView closeUp;
    TextView status, details, whereLine, lockLine;
    Button snap, refocus, again;
    private SensorManager sensors;
    private MediaActionSound clicks;
    private boolean compassPoor;

    /** The phone's axes into east-north-up (true north) from the rotation sensor, before any correction; null until it reads. */
    volatile double[] devToEnu;
    /** Venus now, worked out every 20 seconds. */
    volatile DayGuide.Venus venus;
    volatile MoonCamera.Live live;
    /** Shut for pointing at the Sun (opens again when the phone turns away), or stopped by the bare-Sun check. */
    boolean sunShut, stopped;
    private long shutAtMs;
    /** Frames in a row the light has been where Venus should be; whether it's Venus; the card caught on this visit. */
    int foundRun;
    boolean found, caught;
    /** A bright light the camera holds, nowhere near Venus (a plane, a glint). */
    boolean elsewhere;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateVenus();
            main.postDelayed(this, 20_000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        clicks = new MediaActionSound();
        clicks.load(MediaActionSound.SHUTTER_CLICK);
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
        TextView title = ui.text("VENUS BY DAY", 28, DayUi.SKY, true);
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
        whereLine = ui.text("", 15, DayUi.INK, false);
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
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ui.dp(120), ui.dp(120), Gravity.TOP | Gravity.END);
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

        LinearLayout row = new LinearLayout(this);
        snap = ui.button("Snap it", true);
        snap.setTag("venus:snap");
        snap.setEnabled(false);
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        refocus = ui.button("Focus again", false);
        refocus.setEnabled(false);
        refocus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera != null) camera.refocus();
            }
        });
        row.addView(snap, ui.weight());
        row.addView(refocus, ui.weight());
        col.addView(row, ui.gap(12));
        again = ui.button("Open the camera again", false);
        again.setVisibility(View.GONE);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopped = false;
                again.setVisibility(View.GONE);
                startWithPermission();
            }
        });
        col.addView(again, ui.gap(8));

        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("THEN WITH YOUR OWN EYES", DayUi.SKY));
        tips.addView(ui.text("Once the 5x has it, Venus is right where the phone's back points. Stand in the shadow of a wall or a tree so the "
                + "Sun is hidden, hold the phone still, and look past its top edge along the same line. Your eyes, with nothing to focus on, "
                + "relax to a few metres away and miss a point that tiny: look at a distant cloud or a plane first, then back.\n\n"
                + "It's a speck, small and steady, a little whiter than the sky. Once you've seen it, you'll find it again in seconds.",
                14, DayUi.INK, false), ui.gap(6));
        col.addView(tips, ui.gap(16));

        LinearLayout about = ui.card();
        about.addView(ui.kicker("WHY YOU CAN SEE IT", DayUi.SKY));
        about.addView(ui.text("Venus is wrapped in white cloud that throws back three quarters of the sunlight it gets, and it's the planet "
                + "nearest to us, so it outshines everything in the sky except the Sun and the Moon. The blue sky is bright, but spread "
                + "out; Venus's light is packed into a point, so it shows through.\n\n"
                + "Through the 5x it's a few pixels across. Galileo, with a telescope no stronger, saw it go through phases like the Moon in 1610, "
                + "and that was the proof that it goes round the Sun, not the Earth.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(about, ui.gap(16));
        updateVenus();
    }

    /** Where Venus is now, and the words for it. */
    void updateVenus() {
        Locator.Place p = place;
        if (p == null) {
            venus = null;
            whereLine.setText("Where you are isn't known yet, so where Venus is can't be worked out: allow location, or point the 5x at it "
                    + "and it will still find the brightest point in the picture.");
            return;
        }
        TimeZone tz = TimeZone.getDefault();
        DayGuide.Venus v = DayGuide.venus(p.latDeg, p.lonDeg, System.currentTimeMillis(), tz);
        venus = v;
        String s;
        if (v.alt <= 0) s = "Venus is below the horizon now. " + DayGuide.venusWords(v, tz);
        else if (v.sunAlt <= 0) s = String.format(Locale.US, "Venus is %.0f° up in the %s, and the Sun is down: the easiest time of all. "
                + "The 5x will find it at once.", v.alt, DayGuide.way(v.az));
        else s = DayGuide.venusWords(v, tz);
        whereLine.setText(s);
    }

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        main.removeCallbacks(tick);
        main.post(tick);
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        updateLock();
        if (!stopped) startWithPermission();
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
        updateVenus();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else status.setText("Venus by day needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    void startCamera() {
        if (camera != null || sunShut || stopped || isFinishing()) return;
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
        if (camera != null || sunShut || stopped || isFinishing()) return;
        camera = new MoonCamera(this, this, MoonCamera.VENUS);
        DayGuide.Venus v = venus;
        if (v != null) camera.setVenus(v.sizeArcsec);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            status.setText(why);
        }
    }

    void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        live = null;
        foundRun = 0;
        snap.setEnabled(false);
        refocus.setEnabled(false);
        closeUp.setVisibility(View.GONE);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(tick);
        if (sensors != null) sensors.unregisterListener(this);
        closeCamera();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clicks.release();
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

    /** The 5x's angle across its long side (degrees). */
    double fovLong() {
        MoonCamera c = camera;
        if (c != null && c.lens != null && c.lens.eqMm > 0 && !c.lens.zoomed) return 2 * Math.toDegrees(Math.atan(0.8 * 43.27 / 2 / c.lens.eqMm));
        return FOV_DEFAULT;
    }

    /** The screen's 5x picture as a camera, the compass put right (null until the sensor reads). */
    SkyWindow.View view(int w, int h) {
        double[] p = pose();
        if (p == null || w <= 0 || h <= 0) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong() / 2));
        return new SkyWindow.View(w, h, f, SkyWindow.viewToEnu(p));
    }

    /** How far the phone's back is from the Sun (degrees; NaN unknown or the Sun down). */
    double fromSun() {
        DayGuide.Venus v = venus;
        double[] p = pose();
        if (v == null || p == null || v.sunAlt < -1) return Double.NaN;
        double[] axis = {-p[2], -p[5], -p[8]};
        return Astro.sep(axis, v.sun) / Astro.DEG;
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
            lockLine.setText("The arrow is by the compass, so it may be a few degrees out: the 5x's picture is wide enough to make up for it. "
                    + "(The Sky tab or the Halo Hunter, with the Sun in the picture, sets it right.)");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    @Override
    public void onLive(MoonCamera.Live l) {
        live = l;
        DayGuide.Venus v = venus;
        boolean hasLight = l.spot != null && l.spot.ok && l.frameW > 0
                && (l.stage == MoonCamera.Stage.METERING || l.stage == MoonCamera.Stage.FOCUSING || l.stage == MoonCamera.Stage.READY);
        double off = Double.NaN;
        double[] seen = null;
        if (hasLight) {
            seen = spotDir(l, false);
            if (seen != null && v != null) off = Astro.sep(seen, v.enu) / Astro.DEG;
        }
        elsewhere = hasLight && !Double.isNaN(off) && off > NEAR_DEG;
        if (hasLight && (v == null || !elsewhere)) foundRun++;
        else foundRun = 0;
        if (!found && foundRun >= FOUND_RUN && v != null && v.alt > 0) {
            found = true;
            guide.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            // the compass's error, as Venus shows it: kept for the arrow, and for the next look
            double[] raw = spotDir(l, true);
            if (raw != null) {
                CompassFix.set(MoonGeo.norm180((Astro.azimuth(v.enu) - Astro.azimuth(raw)) / Astro.DEG), "Venus");
                updateLock();
            }
            if (!caught && v.sunAlt > 0) {
                caught = true;
                catchCard();
            }
        }
        if (foundRun == 0 && found && !hasLight) found = false;
        String w;
        if (elsewhere) {
            w = String.format(Locale.US, "That bright light is %.0f° from where Venus is: a plane, a bird or a glint? Follow the arrow.", off);
        } else if (found) {
            w = l.stage == MoonCamera.Stage.READY ? "There it is: Venus, in the daytime sky! Snap it, then look along the phone."
                    : "Venus! " + l.words;
        } else if (l.stage == MoonCamera.Stage.SEARCHING) {
            w = arrowWords();
        } else {
            w = l.words;
        }
        status.setText(w);
        details.setText(l.lens + (l.exposure.isEmpty() ? "" : " · " + l.exposure) + (l.focus.isEmpty() ? "" : " · " + l.focus)
                + (l.fps > 0 ? String.format(Locale.US, " · %.0f frames a second", l.fps) : ""));
        snap.setEnabled(true);
        refocus.setEnabled(l.stage == MoonCamera.Stage.READY);
        Bitmap b = hasLight ? MoonCamera.bitmap(l) : null;
        if (b != null) {
            closeUp.setImageBitmap(b);
            closeUp.setVisibility(View.VISIBLE);
        } else {
            closeUp.setVisibility(View.GONE);
        }
        guide.invalidate();
    }

    /** The light's place on the screen (px), from its place in the RAW frame turned as the screen shows it. */
    float[] onScreen(MoonCamera.Live l, int w, int h) {
        if (l == null || l.spot == null || !l.spot.ok || l.frameW <= 0) return null;
        MoonCamera c = camera;
        int so = c != null && c.spec != null ? c.spec.sensorOrientation : 90;
        double nx = l.spot.x / l.frameW, ny = l.spot.y / l.frameH, vx, vy;
        switch (((so % 360) + 360) % 360) {
            case 90: vx = 1 - ny; vy = nx; break;
            case 180: vx = 1 - nx; vy = 1 - ny; break;
            case 270: vx = ny; vy = 1 - nx; break;
            default: vx = nx; vy = ny; break;
        }
        return new float[]{(float) (vx * w), (float) (vy * h)};
    }

    /** Where the light is (east-north-up), by the sensor with the compass put right, or by the sensor alone ({@code raw}). */
    double[] spotDir(MoonCamera.Live l, boolean raw) {
        int w = guide.getWidth(), h = guide.getHeight();
        float[] s = onScreen(l, w, h);
        if (s == null) return null;
        double[] p = raw ? devToEnu : pose();
        if (p == null) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong() / 2));
        return new SkyWindow.View(w, h, f, SkyWindow.viewToEnu(p)).enuAt(s[0], s[1]);
    }

    /** "Venus: 14° to the left and 6° higher". */
    String arrowWords() {
        DayGuide.Venus v = venus;
        SkyWindow.View vw = view(Math.max(1, guide.getWidth()), Math.max(1, guide.getHeight()));
        if (v == null) return "Looking for the brightest point in the picture…";
        if (v.alt <= 0) return "Venus is below the horizon now.";
        if (vw == null) return "Looking for Venus…";
        double[] c = vw.inView(v.enu);
        double right = Math.toDegrees(Math.atan2(c[0], c[2])), up = Math.toDegrees(Math.atan2(-c[1], c[2]));
        double half = fovLong() / 2;
        if (c[2] > 0 && Math.abs(right) < half * 0.75 && Math.abs(up) < half) {
            return "Venus should be in the dashed circle: hold still while the camera looks…";
        }
        StringBuilder sb = new StringBuilder("Venus: ");
        if (Math.abs(right) >= 2) sb.append(String.format(Locale.US, "%.0f° to the %s", Math.abs(right), right > 0 ? "right" : "left"));
        if (Math.abs(up) >= 2) {
            if (sb.length() > 7) sb.append(" and ");
            sb.append(String.format(Locale.US, "%.0f° %s", Math.abs(up), up > 0 ? "higher" : "lower"));
        }
        if (sb.length() == 7) sb.append("follow the arrow");
        return sb.toString();
    }

    @Override
    public void onBurst(MoonCamera.Burst b) {
        // no bursts here: Venus by day is a point
    }

    @Override
    public void onProblem(String why) {
        if (why.startsWith(MoonCamera.TOO_BRIGHT)) {
            closeCamera();
            stopped = true;
            status.setText(why.substring(MoonCamera.TOO_BRIGHT.length()));
            again.setVisibility(View.VISIBLE);
            guide.performHapticFeedback(HapticFeedbackConstants.REJECT);
            return;
        }
        status.setText(why);
    }

    /** The Sky Hunt card, with a snapshot of the picture. */
    private void catchCard() {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, "day:venus", pic);
                BothSaw.afterCatch(VenusActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(VenusActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "venus-hunt").start();
    }

    /** The picture with Venus ringed and a caption, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        clicks.play(MediaActionSound.SHUTTER_CLICK);
        Canvas c = new Canvas(b);
        guide.paint(c, b.getWidth(), b.getHeight(), true);
        MoonCamera.Live l = live;
        Bitmap close = l != null && l.spot != null && l.spot.ok ? MoonCamera.bitmap(l) : null;
        if (close != null) {
            int side = b.getWidth() / 3;
            RectF r = new RectF(b.getWidth() - side - side / 12f, side / 12f, b.getWidth() - side / 12f, side + side / 12f);
            Paint fill = new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(close, null, r, fill);
            Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(2, b.getWidth() / 360f));
            edge.setColor(Color.WHITE);
            c.drawRect(r, edge);
            close.recycle();
        }
        DayGuide.Venus v = venus;
        String when = new SimpleDateFormat("h:mm a, MMMM d, yyyy", Locale.US).format(new Date());
        String cap = v != null ? String.format(Locale.US, "Venus in the daytime sky · %s · %.0f° from the Sun, magnitude %.1f", when, v.elong, v.mag)
                : "Venus in the daytime sky · " + when;
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextSize(b.getWidth() / 30f);
        CanvasPainter.fit(t, cap, b.getWidth() * 0.95f); // (3.11) it ran off the picture, losing the magnitude
        t.setColor(Color.WHITE);
        t.setShadowLayer(b.getWidth() / 200f, 0, 0, Color.BLACK);
        c.drawText(cap, b.getWidth() / 40f, b.getHeight() - b.getWidth() / 30f, t);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                Uri u = null;
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky: Venus by day";
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    u = MediaSaver.saveJpeg(VenusActivity.this, b, "Venus_" + stamp, e);
                } catch (java.io.IOException | RuntimeException x) {
                    fail = x.getMessage();
                } finally {
                    b.recycle();
                }
                final Uri saved = u;
                final String f = fail;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (saved != null) prefs.setLastResultUri(saved.toString());
                        if (!isFinishing()) ui.toast(f == null ? "Saved in Pictures/NightSky" : "Couldn't save it: " + f);
                    }
                });
            }
        }, "venus-snap").start();
    }

    // ------------------------------------------------------------------------------------------------
    // the way to Venus, on the picture

    /** An arrow to Venus from the edge, a dashed circle where it should be, a ring on it once found, and the Sun warning. */
    final class Guide extends View {
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG),
                arrow = new Paint(Paint.ANTI_ALIAS_FLAG), warn = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2];

        Guide(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2.5f * d);
            ring.setColor(0xFF81D4FA);
            dash.set(ring);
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
            }
            MoonCamera.Live l = live;
            float[] s = onScreen(l, w, h);
            boolean light = s != null && l.stage != MoonCamera.Stage.SEARCHING && !elsewhere;
            if (light) {
                float r = 22 * d;
                ring.setStrokeWidth(2.5f * d);
                c.drawCircle(s[0], s[1], r, ring);
                c.drawText(found ? "Venus" : "Is it Venus?", s[0] + r + 6 * d, s[1] + 5 * d, word);
            }
            DayGuide.Venus v = venus;
            SkyWindow.View vw = view(w, h);
            if (v == null || vw == null || v.alt <= 0 || light) return;
            if (vw.project(v.enu, p) && vw.onScreen(p[0], p[1], -16 * d)) {
                dash.setStrokeWidth(2f * d);
                c.drawCircle((float) p[0], (float) p[1], 34 * d, dash);
                c.drawText("Venus should be here", (float) p[0] - 60 * d, (float) p[1] + 52 * d, word);
                return;
            }
            // off the picture: an arrow at the edge, pointing the way
            double[] cv = vw.inView(v.enu);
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
            String lbl = "Venus";
            float tw = word.measureText(lbl);
            float lx = (float) (tx - ax * 40 * d) - tw / 2, ly = (float) (ty - ay * 40 * d) + 5 * d;
            c.drawText(lbl, Math.max(4 * d, Math.min(w - tw - 4 * d, lx)), Math.max(18 * d, Math.min(h - 8 * d, ly)), word);
        }
    }
}
