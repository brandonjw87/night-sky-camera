package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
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
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.DayStack;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunLock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Planets and stars by day (3.11): the 5x finds Jupiter, Mars, Saturn near sunset, Sirius, and for experts Vega,
 * Arcturus or Capella in the blue sky. Venus by day keeps its own screen ({@link VenusActivity}); this one is built the
 * same way (an arrow to where the target is, a dashed circle there, the camera shut near the Sun) but the target is too
 * faint for one frame, so the camera adds frames up ({@link MoonCamera#DAYPOINT}, {@link DayPointer}): hold the phone
 * still a few seconds and the sky's grain averages away while the point stays. Found, it's ringed; its Sky Hunt cards
 * are caught; and the compass's error it shows is kept for the next look ({@link CompassFix}). With the Moon in the
 * picture, the Moon puts the compass right first.
 * <p>
 * The Sun: as for Venus, the camera shuts whenever the phone points within {@link VenusActivity#SUN_SHUT_DEG} of it and
 * opens again past {@link VenusActivity#SUN_OPEN_DEG}; nothing nearer the Sun than {@link DayGuide#TARGET_ELONG} is
 * offered; and the 5x's own bare-Sun check stops it too.
 */
public final class DayTargetActivity extends Activity implements MoonCamera.Listener, SensorEventListener {
    /** The target's id ({@link DayGuide.Target#id}: "jupiter"); Jupiter if none. */
    static final String EXTRA_TARGET = "target";
    private static final int REQ_CAMERA = 43;
    /** Looks (chunks) with nothing found before the screen suggests looking either side: the compass may be out. */
    static final int LOOKS_BEFORE_SWEEP = 4;
    /** The gyro's turns asked for every 5 ms (microseconds): 200 a second, Android's most without a special permission. */
    static final int GYRO_US = 5000;

    /** The target a Sky Hunt card of this set is found with ("day:mars-high": Mars); Jupiter for the rest. */
    static String targetFor(String cardId) {
        if (cardId == null) return "jupiter";
        if (cardId.startsWith("day:mars")) return "mars";
        if (cardId.equals("day:sirius")) return "sirius";
        if (cardId.equals("day:saturn")) return "saturn";
        if (cardId.equals("day:star-noon")) return "vega";
        return "jupiter";
    }

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    DayGuide.Target target;
    MoonCamera camera;
    final DayPointer pointer = new DayPointer();
    TextureView texture;
    Guide guide;
    private ImageView closeUp;
    TextView status, details, whereLine, lockLine, holdLine, factsText;
    Button snap, again, eyes, tonight;
    private LinearLayout facts;
    private SensorManager sensors;
    private HandlerThread gyroThread;
    private MediaActionSound clicks;
    private boolean compassPoor;

    /** The phone's axes into east-north-up (true north) by the compass, not put right; null until it reads. */
    volatile double[] devToEnu;
    /** The target now, worked out every 20 seconds. */
    volatile DayGuide.Sight sight;
    volatile MoonCamera.Live live;
    /** Shut for pointing at the Sun (opens again when the phone turns away), or stopped by the bare-Sun check. */
    boolean sunShut, stopped;
    private long shutAtMs;
    /** Found on this visit; its cards caught; the Moon put the compass right. */
    boolean found, caught, moonLocked;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateSight();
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
        target = DayGuide.target(getIntent().getStringExtra(EXTRA_TARGET));
        if (target == null || target.planet == 1) target = DayGuide.target("jupiter");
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
        TextView title = ui.text(target.name.toUpperCase(Locale.US) + " BY DAY", 28, DayUi.SKY, true);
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
        col.addView(picker(), ui.gap(6));
        whereLine = ui.text("", 15, DayUi.INK, false);
        col.addView(whereLine, ui.gap(6));

        // the picture is 4:3 on its side: three wide, four tall. Measured, not set after a layout (a box in a hidden
        // parent measures 0 then, and the camera, which waits for the picture, never comes)
        FrameLayout liveBox = new FrameLayout(this) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                int w = MeasureSpec.getSize(wSpec);
                super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(w * 4 / 3, MeasureSpec.EXACTLY));
            }
        };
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
        col.addView(liveBox, ui.gap(8));
        holdLine = ui.text("", 14, DayUi.INK, true);
        col.addView(holdLine, ui.gap(6));
        details = ui.text("", 12, DayUi.SUB, false);
        col.addView(details, ui.gap(4));
        lockLine = ui.text("", 13, DayUi.SUB, false);
        col.addView(lockLine, ui.gap(4));

        LinearLayout row = new LinearLayout(this);
        snap = ui.button("Snap it", true);
        snap.setTag("daystar:snap");
        snap.setEnabled(false);
        snap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        row.addView(snap, ui.weight());
        eyes = ui.button("I saw it with my own eyes", false);
        eyes.setTag("daystar:eyes");
        eyes.setVisibility(View.GONE);
        eyes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                eyes.setEnabled(false);
                catchCards(java.util.Collections.singletonList("day:jupiter-eye"));
            }
        });
        row.addView(eyes, ui.weight());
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

        facts = ui.card();
        facts.addView(ui.kicker("WHAT YOU FOUND", DayUi.SKY));
        factsText = ui.text("", 14, DayUi.INK, false);
        facts.addView(factsText, ui.gap(6));
        tonight = ui.button("Jupiter tonight: its moons", false);
        tonight.setVisibility(View.GONE);
        tonight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayTargetActivity.this, JupiterActivity.class));
            }
        });
        facts.addView(tonight, ui.gap(8));
        col.addView(facts, ui.gap(16));

        LinearLayout how = ui.card();
        how.addView(ui.kicker("HOW THE 5X SEES IT", DayUi.SKY));
        how.addView(ui.text("The blue sky is bright, and " + target.name + " is only a little brighter than the patch of sky it sits in: "
                + "too faint to show in one picture. But the sky's brightness flickers from picture to picture, like the fizz on an old TV, "
                + "and " + target.name + "'s light doesn't. So the camera adds up 30 pictures a second, each put back where the sky was "
                + "(the phone's gyro says how your hand moved): the fizz averages away and the point stays. Your hand's little wobbles "
                + "help: a speck stuck on the camera moves with the phone, a planet stays put in the sky.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(how, ui.gap(16));

        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("THEN WITH YOUR OWN EYES?", DayUi.SKY));
        tips.addView(ui.text(eyeWords(), 14, DayUi.INK, false), ui.gap(6));
        col.addView(tips, ui.gap(16));
        updateSight();
    }

    /** Today's targets as chips: findable now in bold; Venus opens its own screen. */
    private View picker() {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        hs.addView(row);
        Locator.Place p = place;
        List<DayGuide.Today> list = p == null ? new ArrayList<DayGuide.Today>()
                : DayGuide.todays(p.latDeg, p.lonDeg, System.currentTimeMillis(), TimeZone.getDefault(), true);
        boolean mine = false;
        for (DayGuide.Today d : list) mine |= d.target.id.equals(target.id);
        if (!mine) {
            DayGuide.Today t = new DayGuide.Today();
            t.target = target;
            list.add(0, t);
        }
        for (final DayGuide.Today d : list) {
            boolean on = d.target.id.equals(target.id);
            boolean now = d.now != null && d.now.findable;
            Button c = ui.chip(d.target.name + (now ? " (now)" : "") + (d.target.expert ? " · expert" : ""), on);
            c.setTag("daystar:pick:" + d.target.id);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (d.target.id.equals(target.id)) return;
                    if (d.target.planet == 1) startActivity(new Intent(DayTargetActivity.this, VenusActivity.class));
                    else startActivity(new Intent(DayTargetActivity.this, DayTargetActivity.class).putExtra(EXTRA_TARGET, d.target.id));
                    finish();
                    overridePendingTransition(0, 0);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, ui.dp(6), 0);
            row.addView(c, lp);
        }
        return hs;
    }

    /** Whether the eye can do it too (Schaefer: by day the eye needs a point of about magnitude -3). */
    private String eyeWords() {
        if ("jupiter".equals(target.id)) {
            return "In full daylight Jupiter is too faint for eyes: they need about magnitude -3 by day, and Jupiter is -2.1 to -2.4. "
                    + "In the half hour round sunrise or sunset the sky darkens enough: then, once the 5x has it, stand in the shadow of "
                    + "a wall or a tree so the Sun is hidden, hold the phone still and look past its top edge along the same line. Look "
                    + "at a distant cloud first so your eyes focus far away. Never look toward the Sun.";
        }
        return "Not by eye in daylight: " + target.name + " is too faint against the blue (eyes need about magnitude -3 by day). The 5x "
                + "goes 3 or 4 magnitudes deeper by adding pictures up. At dusk it shows to the eye again.";
    }

    /** Where the target is now and today, and what the stack is told. */
    void updateSight() {
        Locator.Place p = place;
        if (p == null) {
            sight = null;
            pointer.target = null;
            whereLine.setText("Where you are isn't known yet, so where " + target.name + " is can't be worked out: allow location.");
            return;
        }
        long now = System.currentTimeMillis();
        TimeZone tz = TimeZone.getDefault();
        DayGuide.Sight s = DayGuide.sight(target, p.latDeg, p.lonDeg, now);
        sight = s;
        pointer.latDeg = p.latDeg;
        pointer.target = s.alt > 0 ? s.enu : null;
        pointer.contrast = s.contrast;
        pointer.frames = s.frames;
        double fx = CompassFix.get();
        pointer.compassFix = fx;
        pointer.nearDeg = Double.isNaN(fx) ? VenusActivity.NEAR_DEG : 3;
        // the Moon, for its lock: up, and far enough from the Sun to point the 5x at
        double[] m = Astro.moonEnu(now, p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG);
        pointer.moon = Astro.altitude(m) > 0 && Astro.sep(m, s.sun) / Astro.DEG >= DayGuide.TARGET_ELONG ? m : null;
        whereLine.setText(DayGuide.todayWords(DayGuide.today(target, p.latDeg, p.lonDeg, now, tz), now, tz));
        holdLine.setText(holdWords(s));
        if (!found) factsText.setText(factWords(s));
        facts.setVisibility(found ? View.VISIBLE : View.GONE);
    }

    /** "Hold the phone still about 3 seconds", at the frame rate the camera gives. */
    private String holdWords(DayGuide.Sight s) {
        if (s.alt <= 0 || s.elong < DayGuide.TARGET_ELONG || Double.isInfinite(s.frames)) return "";
        MoonCamera.Live l = live;
        double fps = l != null && l.fps > 5 ? l.fps : MoonCamera.FPS;
        double secs = DayGuide.holdSeconds(s.frames, fps);
        if (!s.findable) {
            return String.format(Locale.US, "Not easy now: %s. It would take holding still %s.", s.sunAlt <= 0 ? "the Sun is down" : s.alt
                    < DayGuide.TARGET_ALT ? "it's low, in the haze" : "the sky round it is too bright for it", DayGuide.holdWords(secs));
        }
        return "Hold the phone still " + DayGuide.holdWords(secs) + " with " + target.name + " in the dashed circle.";
    }

    /** The facts for the card that opens once it's found. */
    private String factWords(DayGuide.Sight s) {
        double km = s.distAu * Astro.AU_KM, lightMin = s.distAu * 8.317;
        String id = target.id;
        if ("jupiter".equals(id)) {
            return String.format(Locale.US, "Jupiter is 11 Earths across (142,984 km) and as heavy as 318 Earths. A day there lasts 9 hours 56 "
                    + "minutes, and its year is 11.9 of ours. It's %,.0f million km away: the light you caught left Jupiter %.0f minutes ago, "
                    + "%s.\n\nIts Great Red Spot is a storm wider than the Earth (about 16,500 km across in 2014, shrinking from about 40,000 km in "
                    + "the 1800s).\n\nWhat the 5x can't show by day, honestly: Jupiter's four big moons (against the blue they'd need about 10 "
                    + "hours of adding up), its cloud belts or the Red Spot (they need a telescope's sharpness). Come back tonight: Jupiter's "
                    + "own screen shows its moons.", km / 1e6, lightMin, lightMin > 30 ? "before you'd have finished breakfast" : "a little while ago");
        }
        if ("mars".equals(id)) {
            return String.format(Locale.US, "Mars is about half the Earth's size (6,779 km across), and red from rusty dust. It's %,.0f million km "
                    + "away now: its light took %.1f minutes to get here. At its closest this season, on February 20, 2027, it's 101 million km "
                    + "away and the light takes 5.6 minutes.", km / 1e6, lightMin);
        }
        if ("saturn".equals(id)) {
            return String.format(Locale.US, "Saturn's rings are 270,000 km across but thinner than a house is tall. It's %,.0f million km away: "
                    + "the light you caught left it %.0f minutes ago. By day the 5x finds it only near sunset, when the sky round it "
                    + "darkens.", km / 1e6, lightMin);
        }
        if ("sirius".equals(id)) {
            return "Sirius is the brightest star of the night: 25 times as much light as the Sun gives out, 8.6 light years away. The light "
                    + "you caught left it " + SkyWindow.lightLeft(8.6) + ", and has been on its way ever since.";
        }
        double ly = "vega".equals(id) ? 25 : "arcturus".equals(id) ? 37 : 43;
        return target.name + " is " + (int) ly + " light years away: the light you caught left it " + SkyWindow.lightLeft(ly) + ". A star at noon "
                + "is one of the hardest catches there is: astronomers in the 1600s were amazed to see bright stars in daylight through "
                + "their first telescopes.";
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
        Sensor gv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) : null;
        if (gv != null) {
            // the gyro's turns on a thread of their own (the stack needs each frame's to a fraction of a pixel), 200 a second:
            // the most an app gets without asking for more, and faster than that, a debug build is refused with an exception
            gyroThread = new HandlerThread("daystar-gyro");
            gyroThread.start();
            sensors.registerListener(gyro, gv, GYRO_US, new Handler(gyroThread.getLooper()));
        }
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
        updateSight();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else status.setText(target.name + " by day needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    /** Whether the target can be looked for now: up, and never nearer the Sun than {@link DayGuide#TARGET_ELONG}. */
    boolean lookable() {
        DayGuide.Sight s = sight;
        return s != null && s.alt > 0 && s.elong >= DayGuide.TARGET_ELONG;
    }

    void startCamera() {
        if (camera != null || sunShut || stopped || isFinishing()) return;
        if (!lookable()) {
            DayGuide.Sight s = sight;
            status.setText(s == null ? "Where you are isn't known yet." : s.alt <= 0 ? target.name + " is below the horizon now."
                    : String.format(Locale.US, "%s is only %.0f° from the Sun now: too close to look for. Never point the 5x near the Sun.", target.name,
                    s.elong));
            return;
        }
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
        if (camera != null || sunShut || stopped || isFinishing() || !lookable()) return;
        camera = new MoonCamera(this, this, MoonCamera.DAYPOINT);
        camera.day = pointer;
        pointer.restart = true;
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
        snap.setEnabled(false);
        closeUp.setVisibility(View.GONE);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(tick);
        if (sensors != null) {
            sensors.unregisterListener(this);
            sensors.unregisterListener(gyro);
        }
        if (gyroThread != null) {
            gyroThread.quitSafely();
            gyroThread = null;
        }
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
        double[] d = SkyWindow.deviceToEnu(rm, decl);
        devToEnu = d;
        pointer.bearings.add(e.timestamp, d);
        sunCheck();
        guide.postInvalidateOnAnimation();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        compassPoor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
    }

    /** The gyro's turns (its own thread). */
    private final SensorEventListener gyro = new SensorEventListener() {
        private final float[] g = new float[9];

        @Override
        public void onSensorChanged(SensorEvent e) {
            SensorManager.getRotationMatrixFromVector(g, e.values);
            pointer.turns.add(e.timestamp, SkyWindow.deviceToEnu(g, 0));
        }

        @Override
        public void onAccuracyChanged(Sensor s, int a) {}
    };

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
        return VenusActivity.FOV_DEFAULT;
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
        DayGuide.Sight s = sight;
        double[] p = pose();
        if (s == null || p == null || s.sunAlt < -1) return Double.NaN;
        double[] axis = {-p[2], -p[5], -p[8]};
        return Astro.sep(axis, s.sun) / Astro.DEG;
    }

    /** Shut the camera when the phone points near the Sun; open it again once it has turned well away (as Venus's screen does). */
    void sunCheck() {
        double a = fromSun();
        if (Double.isNaN(a)) {
            if (sunShut) {
                sunShut = false;
                startCamera();
            }
            return;
        }
        if (!sunShut && a < VenusActivity.SUN_SHUT_DEG) {
            sunShut = true;
            shutAtMs = SystemClock.elapsedRealtime();
            closeCamera();
            status.setText("That's toward the Sun! The camera is off until you turn away. Never look at the Sun.");
            guide.performHapticFeedback(HapticFeedbackConstants.REJECT);
        } else if (sunShut && a > VenusActivity.SUN_OPEN_DEG && SystemClock.elapsedRealtime() - shutAtMs > 1500) {
            sunShut = false;
            status.setText("Opening the telephoto…");
            startCamera();
        }
    }

    void updateLock() {
        String by = CompassFix.by();
        if (!by.isEmpty()) {
            lockLine.setText(String.format(Locale.US, "The arrow is set by %s: the compass was %.0f° off.", by, Math.abs(CompassFix.get())));
        } else if (pointer.moon != null) {
            lockLine.setText("The Moon is up: point the 5x at it first and it sets the arrow right to a fraction of a degree.");
        } else if (compassPoor) {
            lockLine.setText("The compass needs waking up: wave the phone in a figure 8, then the arrow is right to a few degrees.");
        } else {
            lockLine.setText("The arrow is by the compass, so it may be a few degrees out. Venus found on the 5x, or the Sky tab with the Sun in "
                    + "the picture, sets it right.");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    @Override
    public void onLive(MoonCamera.Live l) {
        live = l;
        DayPointer.Look d = l.day;
        if (d == null) {
            status.setText(l.words);
            return;
        }
        if (!Double.isNaN(d.moonErr) && !moonLocked) {
            // the Moon in the picture: the compass put right by it, and the stack starts again from the right place
            moonLocked = true;
            CompassFix.set(d.moonErr, "the Moon");
            pointer.compassFix = d.moonErr;
            pointer.nearDeg = 3;
            pointer.restart = true;
            updateLock();
            ui.toast(String.format(Locale.US, "The Moon set the arrow right: the compass was %.0f° off.", Math.abs(d.moonErr)));
        }
        if (d.found && !found) {
            found = true;
            guide.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            if (!Double.isNaN(d.compassErr)) {
                CompassFix.set(d.compassErr, target.name);
                updateLock();
            }
            DayGuide.Sight s = sight;
            if (s != null) factsText.setText(factWords(s));
            facts.setVisibility(View.VISIBLE);
            tonight.setVisibility("jupiter".equals(target.id) ? View.VISIBLE : View.GONE);
            eyes.setVisibility("jupiter".equals(target.id) && s != null && s.sunAlt > 0 ? View.VISIBLE : View.GONE);
            if (!caught && s != null && s.sunAlt >= 0) {
                caught = true;
                catchCards(SkyHunt.dayStarCards(target.id, s.sunAlt, together(s)));
            }
        }
        status.setText(words(l, d));
        DayGuide.Sight s = sight;
        if (s != null) holdLine.setText(found ? "" : holdWords(s));
        details.setText(l.lens + (l.exposure.isEmpty() ? "" : " · " + l.exposure) + (l.focus.isEmpty() ? "" : " · " + l.focus)
                + (l.fps > 0 ? String.format(Locale.US, " · %.0f frames a second", l.fps) : "")
                + (d.frames > 0 ? String.format(Locale.US, " · %d added up", d.frames) : ""));
        snap.setEnabled(true);
        Bitmap b = d.closeUp != null && d.side > 0 && (d.found || d.bestNear >= DayStack.SIGMA_NEAR) ? Bitmap.createBitmap(d.closeUp, d.side, d.side,
                Bitmap.Config.ARGB_8888) : null;
        if (b != null) {
            closeUp.setImageBitmap(b);
            closeUp.setVisibility(View.VISIBLE);
        } else {
            closeUp.setVisibility(View.GONE);
        }
        guide.invalidate();
    }

    /** What the screen says, from what the stack knows. */
    private String words(MoonCamera.Live l, DayPointer.Look d) {
        String n = target.name;
        if (d.found) return "There it is: " + n + ", in the daytime sky! Snap it.";
        if (d.waiting) return "Waiting for the phone's turn sensor…";
        String arrow = arrowWords();
        if (arrow != null) return arrow;
        if (d.still && d.looks > 0) {
            return "Move the phone a tiny bit now and then: held perfectly still, the camera can't tell a planet from a speck on its sensor.";
        }
        if (d.looks >= LOOKS_BEFORE_SWEEP && d.looks % 6 >= LOOKS_BEFORE_SWEEP) {
            return "Not yet. The compass may be a few degrees out: try a little to the left, then a little to the right, holding still a few "
                    + "seconds at each.";
        }
        int pct = d.lookLen > 0 ? 100 * d.inLook / d.lookLen : 0;
        return String.format(Locale.US, "%s should be in the dashed circle: hold still… (look %d, %d%%)", n, d.looks + 1, pct);
    }

    /** "Jupiter: 14° to the left and 6° higher", or null with it in the picture. */
    String arrowWords() {
        DayGuide.Sight s = sight;
        SkyWindow.View vw = view(Math.max(1, guide.getWidth()), Math.max(1, guide.getHeight()));
        if (s == null || vw == null) return null;
        double[] c = vw.inView(s.enu);
        double right = Math.toDegrees(Math.atan2(c[0], c[2])), up = Math.toDegrees(Math.atan2(-c[1], c[2]));
        double half = fovLong() / 2;
        if (c[2] > 0 && Math.abs(right) < half * 0.5 && Math.abs(up) < half * 0.5) return null;
        StringBuilder sb = new StringBuilder(target.name).append(": ");
        int start = sb.length();
        if (Math.abs(right) >= 1) sb.append(String.format(Locale.US, "%.0f° to the %s", Math.abs(right), right > 0 ? "right" : "left"));
        if (Math.abs(up) >= 1) {
            if (sb.length() > start) sb.append(" and ");
            sb.append(String.format(Locale.US, "%.0f° %s", Math.abs(up), up > 0 ? "higher" : "lower"));
        }
        if (sb.length() == start) sb.append("follow the arrow");
        return sb.toString();
    }

    /** The others sharing the 5x's picture with the target now ("moon", "mars", "jupiter"), for the cards. */
    private List<String> together(DayGuide.Sight s) {
        List<String> out = new ArrayList<String>();
        Locator.Place p = place;
        if (p == null) return out;
        double[] m = Astro.moonEnu(s.ms, p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG);
        if (Astro.altitude(m) > 0 && Astro.sep(m, s.enu) / Astro.DEG <= SkyHunt.SAME_PICTURE_DEG) out.add("moon");
        for (String id : new String[]{"mars", "jupiter"}) {
            if (id.equals(target.id)) continue;
            DayGuide.Sight o = DayGuide.sight(DayGuide.target(id), p.latDeg, p.lonDeg, s.ms);
            if (o.alt > 0 && Astro.sep(o.enu, s.enu) / Astro.DEG <= SkyHunt.SAME_PICTURE_DEG) out.add(id);
        }
        return out;
    }

    @Override
    public void onBurst(MoonCamera.Burst b) {
        // no bursts here: the stack runs all the time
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

    /** The Sky Hunt's cards, each with a snapshot of the picture. */
    private void catchCards(final List<String> ids) {
        if (ids.isEmpty()) return;
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SkyHunt.Outcome> got = new ArrayList<SkyHunt.Outcome>();
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, pic);
                    BothSaw.afterCatch(DayTargetActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                    if (o != null) got.add(o);
                }
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        StringBuilder sb = new StringBuilder();
                        int points = 0;
                        SkyHunt.Outcome loud = null;
                        for (SkyHunt.Outcome o : got) {
                            if (!(o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty())) continue;
                            if (loud == null || !o.badges.isEmpty()) loud = o;
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            points += o.points;
                        }
                        if (loud == null) return;
                        HuntSounds.play(DayTargetActivity.this, Chimes.forCatch(loud));
                        if (points > 0) sb.append(" · +").append(points);
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "daystar-hunt").start();
    }

    /** The picture with the target ringed, the stack's close-up and a caption, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable()) return;
        final Bitmap b = texture.getBitmap();
        if (b == null) return;
        clicks.play(MediaActionSound.SHUTTER_CLICK);
        Canvas c = new Canvas(b);
        guide.paint(c, b.getWidth(), b.getHeight(), true);
        MoonCamera.Live l = live;
        DayPointer.Look d = l != null ? l.day : null;
        if (d != null && d.closeUp != null && d.side > 0) {
            Bitmap close = Bitmap.createBitmap(d.closeUp, d.side, d.side, Bitmap.Config.ARGB_8888);
            int side = b.getWidth() / 3;
            RectF r = new RectF(b.getWidth() - side - side / 12f, side / 12f, b.getWidth() - side / 12f, side + side / 12f);
            c.drawBitmap(close, null, r, new Paint(Paint.FILTER_BITMAP_FLAG));
            Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(2, b.getWidth() / 360f));
            edge.setColor(Color.WHITE);
            c.drawRect(r, edge);
            close.recycle();
        }
        DayGuide.Sight s = sight;
        String when = new SimpleDateFormat("h:mm a, MMMM d, yyyy", Locale.US).format(new Date());
        String cap = s != null ? String.format(Locale.US, "%s in the daytime sky · %s · %.0f° from the Sun, magnitude %.1f%s", target.name, when, s.elong,
                s.mag, d != null && d.frames > 0 ? String.format(Locale.US, " · %d frames added", d.frames) : "") : target.name + " in the daytime sky · " + when;
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextSize(b.getWidth() / 34f);
        // (3.11 robot fix) the caption ran off the picture's right edge (about 1.4 times its width), losing the
        // magnitude and the frames: smaller until it fits between the margins (measured again at each size: the
        // letters' widths don't shrink quite in step)
        float room = b.getWidth() * 0.95f;
        for (int k = 0; k < 8 && t.measureText(cap) > room; k++) t.setTextSize(t.getTextSize() * room / t.measureText(cap) * 0.99f);
        t.setColor(Color.WHITE);
        t.setShadowLayer(b.getWidth() / 200f, 0, 0, Color.BLACK);
        c.drawText(cap, b.getWidth() / 40f, b.getHeight() - b.getWidth() / 30f, t);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String name = target.name;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                Uri u = null;
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky: " + name + " by day";
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    u = MediaSaver.saveJpeg(DayTargetActivity.this, b, name + "Day_" + stamp, e);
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
        }, "daystar-snap").start();
    }

    // ------------------------------------------------------------------------------------------------
    // the way to the target, on the picture

    /** An arrow from the edge, a dashed circle where it should be, a ring on it once found, and the Sun warning. */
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
            DayGuide.Sight s = sight;
            SkyWindow.View vw = view(w, h);
            if (s == null || vw == null || s.alt <= 0) return;
            MoonCamera.Live l = live;
            DayPointer.Look look = l != null ? l.day : null;
            if (look != null && look.found && look.dir != null && vw.project(look.dir, p) && vw.onScreen(p[0], p[1], 0)) {
                float r = 22 * d;
                ring.setStrokeWidth(2.5f * d);
                c.drawCircle((float) p[0], (float) p[1], r, ring);
                c.drawText(target.name, (float) p[0] + r + 6 * d, (float) p[1] + 5 * d, word);
                return;
            }
            if (vw.project(s.enu, p) && vw.onScreen(p[0], p[1], -16 * d)) {
                dash.setStrokeWidth(2f * d);
                c.drawCircle((float) p[0], (float) p[1], 34 * d, dash);
                c.drawText(target.name + " should be here", (float) p[0] - 70 * d, (float) p[1] + 52 * d, word);
                return;
            }
            // off the picture: an arrow at the edge, pointing the way
            double[] cv = vw.inView(s.enu);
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
            String lbl = target.name;
            float tw = word.measureText(lbl);
            float lx = (float) (tx - ax * 40 * d) - tw / 2, ly = (float) (ty - ay * 40 * d) + 5 * d;
            c.drawText(lbl, Math.max(4 * d, Math.min(w - tw - 4 * d, lx)), Math.max(18 * d, Math.min(h - 8 * d, ly)), word);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // on the Day tab

    /**
     * Planets and stars by day on the Day tab, under Venus in daylight's lines in the same card: today's others the 5x
     * can find (worked out off the main thread: a day's sky for each), the cards caught, and a button to this screen with
     * the first one findable now (else the next today, else Jupiter).
     */
    static final class DayLines {
        final TextView line;
        final Button go;
        volatile String first = "jupiter";
        private int asked;

        DayLines(final Activity a, DayUi ui, LinearLayout card) {
            card.addView(ui.kicker("PLANETS AND STARS BY DAY", DayUi.SKY), ui.gap(14));
            line = ui.text("", 15, DayUi.INK, false);
            card.addView(line, ui.gap(6));
            go = ui.button("Planets and stars on the 5x", true);
            go.setTag("day:daystars5x");
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.startActivity(new Intent(a, DayTargetActivity.class).putExtra(EXTRA_TARGET, first));
                }
            });
            card.addView(go, ui.gap(10));
        }

        /** Fills the line for {@code p} (null: where isn't known yet). */
        void fill(final Activity a, final Locator.Place p) {
            final int n = ++asked;
            final long now = System.currentTimeMillis();
            final TimeZone tz = TimeZone.getDefault();
            final Context app = a.getApplicationContext();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String[] w;
                    try {
                        w = dayWords(app, p, now, tz);
                    } catch (RuntimeException e) {
                        return;
                    }
                    final String[] words = w;
                    line.post(new Runnable() {
                        @Override
                        public void run() {
                            if (n != asked || a.isFinishing()) return;
                            if (words[1] != null) first = words[1];
                            line.setText(words[0]);
                        }
                    });
                }
            }, "daystars").start();
        }
    }

    /**
     * The Day tab's words for planets and stars by day: each of today's (Venus has its own lines; the expert stars are on
     * this screen) and the cards caught, and the id to open with ({@code [1]}, null: Jupiter).
     */
    static String[] dayWords(Context c, Locator.Place p, long now, TimeZone tz) {
        SkyHunt h = Hunt.load(c);
        int got = 0;
        for (String[] k : SkyHunt.DAYSTAR_CARDS) if (h.has(k[0])) got++;
        String cards = got == 0 ? "None of its " + SkyHunt.DAYSTAR_CARDS.length + " Sky Hunt cards caught yet."
                : String.format(Locale.US, "%d of its %d Sky Hunt cards caught.", got, SkyHunt.DAYSTAR_CARDS.length);
        if (p == null) {
            return new String[]{"Jupiter, Mars, Saturn and Sirius can be found in the blue sky too: the 5x adds pictures up till they show. "
                    + "Allow location and today's are worked out.\n" + cards, null};
        }
        StringBuilder sb = new StringBuilder();
        String first = null;
        for (DayGuide.Today d : DayGuide.todays(p.latDeg, p.lonDeg, now, tz, false)) {
            if (d.target.planet == 1) continue;
            if (first == null && (d.now.findable || d.next(now) != null)) first = d.target.id;
            sb.append(DayGuide.todayWords(d, now, tz)).append('\n');
        }
        if (sb.length() == 0) sb.append("No other planet or bright star is in today's daylight sky far enough from the Sun.\n");
        return new String[]{sb + cards, first};
    }
}
