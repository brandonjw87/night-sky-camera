package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.RainbowLook;
import com.brandon.nightsky.processing.RainbowOptics;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.TradingCards;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Rainbow Lab (3.10): a rainbow you find, or one you make with a hose's mist with the Sun at your back, measured on
 * the 0.5x. The live picture shows where the rainbows are for you right now, placed by the phone's compass and tilt:
 * the shadow of your head (the point opposite the Sun) and the circles round it at 42° (the rainbow, red outside) and
 * 51° (the second bow). Measure takes the picture of that moment ({@link #FRAME_LONG} pixels long, the lens's bend
 * taken out) with where the phone pointed as it was taken, and {@link RainbowLook} finds the bow's circle, reads its
 * colours and fits the textbook's rainbow to them ({@link RainbowOptics}): water's index from its size (and from the gap
 * to the second bow when there is one), the colours' spread, the drops' size, the faint stripes, Alexander's dark band,
 * a fogbow's width; each beside the textbook's bow measured by the same code. The result: the picture with the circle
 * found, the light across the bow against the textbook's, the words, saved in Pictures/NightSky, in the diary, and the
 * Sky Hunt's Rainbow Lab cards (with the daytime sky's rainbow cards). After dark a bright Moon is the light (a moonbow).
 * Safety: the camera shuts whenever it points within {@link #SUN_SHUT_DEG}° of the Sun (a rainbow is always on the
 * other side of the sky, so it never needs to), and it stays shut until the Lab knows where the Sun is: where you are,
 * and a reading of the phone's compass and tilt. Nothing leaves the phone.
 */
public final class RainbowActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 47;
    /** The camera shuts when the phone points this near the Sun (degrees), and opens again once it's this far and 1.5 s have passed. */
    static final double SUN_SHUT_DEG = RainbowLook.SUN_KEEP_OFF, SUN_OPEN_DEG = 66;
    /** The frames measured: their long side (about a tenth of a degree a pixel in the middle of the 0.5x's picture) and how often one comes (ms). */
    static final int FRAME_LONG = 1600;
    static final long FRAME_MS = 800;
    /** The exposure against auto (stops): a little darker, so the bright sky round the bow isn't burnt white. */
    static final float EV = -0.7f;
    /** The light is the Moon's when the Sun is this far down (degrees) and the Moon is up and at least this much lit. */
    static final double NIGHT_SUN = -6, MOON_LIT = 0.5;
    /** The diary: its file (in the app's own files) and how many rainbows it keeps. */
    static final String DIARY_FILE = "rainbow_diary.json";
    static final int DIARY = 40;
    /** The main bow's rings drawn on the picture: red, green and blue, and their wavelengths (nm). */
    static final int[] BOW_COLOURS = {0xFFFF5252, 0xFF69F0AE, 0xFF448AFF};
    static final double[] BOW_NM = {640, 540, 450};
    /** Their radii (Descartes's angles for water, degrees), and the second bow's middle. */
    static final double[] MAIN_RADII = new double[3];
    static final double SECOND_DEG = RainbowOptics.radius(2, RainbowOptics.WATER_D);

    static {
        for (int k = 0; k < 3; k++) MAIN_RADII[k] = RainbowOptics.radius(1, RainbowOptics.index(RainbowOptics.WATER_D, BOW_NM[k]));
    }

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    private ScrollView scroll;
    private TextureView texture;
    Circles circles;
    TextView status, sunLine;
    private Button measureBtn, snapBtn;
    private ProgressBar bar;
    private TextView barText, diaryText, cardsHead;
    private LinearLayout resultBox, cardsBox;
    private SensorManager sensors;
    private MediaActionSound clicks;
    volatile HaloCamera camera;

    /** Where the phone pointed over the last few seconds (true north), so a frame is placed where the phone was as it was taken. */
    final SkyWindow.Readings readings = new SkyWindow.Readings();
    /** The phone's axes into east-north-up now (true north); null until the sensor reads after each resume. */
    volatile double[] devToEnu;
    /** The compass's own estimate of its error (degrees; NaN: it doesn't say), and whether it says it needs waking up. */
    volatile double headingSigma = Double.NaN;
    boolean compassPoor;
    /** The Sun and the Moon now as they appear (east-north-up; null while where you are isn't known), every ten seconds, and how lit the Moon is. */
    volatile double[] sun, moon;
    volatile double moonLit;
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 110;
    /** The newest frame, for Measure. */
    volatile HaloCamera.Frame lastFrame;
    /** The camera is shut because the phone pointed near the Sun, since then. */
    boolean sunShut;
    private long shutAtMs;
    /** The camera may open: it's allowed, and the screen is showing. */
    private boolean cameraAllowed, resumed;
    /** Whether the camera was asked for on this visit, and a fresh place. */
    private boolean askedCamera, askedFix;
    private volatile Thread job;
    private volatile boolean jobCancelled;
    private Bitmap shown;
    private Uri saved;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            main.postDelayed(this, 10_000L);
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
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        clicks = new MediaActionSound();
        clicks.load(MediaActionSound.SHUTTER_CLICK);
        build();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        LinearLayout col = ui.column();
        col.setBackgroundColor(DayUi.BG);
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);
        scroll = sv;
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(0, i.top, 0, i.bottom);
                return in;
            }
        });
        // the picture is 4:3 on its side: three wide, four tall. Measured, not set after a layout (a size read before the
        // first layout is 0, and the preview, and the camera that waits for it, would never come)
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
        circles = new Circles(this);
        liveBox.addView(circles, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        col.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout below = ui.column();
        below.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(28));
        col.addView(below);
        TextView title = ui.text("RAINBOW LAB", 24, DayUi.SKY, true);
        title.setLetterSpacing(0.12f);
        below.addView(title);
        sunLine = ui.text("", 15, DayUi.INK, false);
        below.addView(sunLine, ui.gap(6));
        measureBtn = ui.button("Measure the rainbow", true);
        measureBtn.setTextSize(20);
        measureBtn.setMinHeight(ui.dp(60));
        measureBtn.setEnabled(false);
        measureBtn.setTag("rainbow:measure");
        measureBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                measure();
            }
        });
        below.addView(measureBtn, ui.gap(12));
        snapBtn = ui.button("Snap the picture", false);
        snapBtn.setEnabled(false);
        snapBtn.setTag("rainbow:snap");
        snapBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        below.addView(snapBtn, ui.gap(8));
        below.addView(ui.text("Keep the Sun at your back: the camera switches off if it points near the Sun. Never look at the Sun.", 13,
                DayUi.RED, true), ui.gap(8));

        // the work, then the result
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(DayUi.SKY));
        bar.setVisibility(View.GONE);
        below.addView(bar, ui.gap(14));
        barText = ui.text("", 14, DayUi.INK, false);
        barText.setVisibility(View.GONE);
        below.addView(barText, ui.gap(4));
        resultBox = ui.column();
        resultBox.setVisibility(View.GONE);
        below.addView(resultBox, ui.gap(14));

        // how to make one
        LinearLayout how = ui.card();
        how.addView(ui.kicker("MAKE YOUR OWN RAINBOW", DayUi.SKY));
        how.addView(ui.text(HOW, 14, DayUi.INK, false), ui.gap(6));
        below.addView(how, ui.gap(16));

        // staying safe
        LinearLayout safe = ui.card(DayUi.RED);
        safe.addView(ui.kicker("STAY SAFE AND DRY", DayUi.RED));
        for (int i = 0; i < SAFETY.length; i++) safe.addView(ui.text((i + 1) + ". " + SAFETY[i], 14, DayUi.INK, false), ui.gap(6));
        below.addView(safe, ui.gap(16));

        // the diary
        LinearLayout db = ui.card();
        db.addView(ui.kicker("YOUR RAINBOWS", DayUi.SKY));
        diaryText = ui.text("", 14, DayUi.INK, false);
        db.addView(diaryText, ui.gap(6));
        below.addView(db, ui.gap(16));
        fillDiary();

        // the cards
        LinearLayout cb = ui.card();
        cb.addView(ui.kicker("THE RAINBOW LAB'S CARDS", DayUi.SKY));
        cardsHead = ui.text("", 14, DayUi.INK, true);
        cb.addView(cardsHead, ui.gap(6));
        cardsBox = ui.column();
        cb.addView(cardsBox, ui.gap(2));
        below.addView(cb, ui.gap(16));

        // what's going on
        LinearLayout about = ui.card();
        about.addView(ui.kicker("WHAT'S GOING ON", DayUi.SKY));
        about.addView(ui.text(SCIENCE, 14, DayUi.INK, false), ui.gap(6));
        below.addView(about, ui.gap(16));
    }

    static final String HOW = "1. Stand with the Sun at your back. Your shadow points to the middle of the rainbow: the shadow of your head is its centre.\n\n"
            + "2. Set the hose to mist or shower and spray up and out in front of you, so the drops hang in the sunshine. A dark background, like "
            + "shady trees or a fence, makes the bow stand out.\n\n"
            + "3. The bow is 42° from your shadow's head: about two hand-spans at arm's length. The circles on the screen show where. They come "
            + "from the phone's compass, so they can be a few degrees out: the Lab finds the real bow.\n\n"
            + "4. Get as much of the bow in the picture as you can, hold still and tap Measure.\n\n"
            + "5. For the whole circle, spray a wide fan downward from a deck or a balcony (never from a ladder), or have one person spray while "
            + "the other measures.\n\n"
            + "6. Try a spray bottle of salty water: salt water bends light more, so its bow is a little smaller. Keep the salt water well away "
            + "from the phone!\n\n"
            + "Rainbows in the rain need sunshine and a shower at the same time, with the Sun lower than 42°. Late-afternoon showers moving away "
            + "to the east are the best: look east. In the morning, look west.";

    static final String[] SAFETY = {
            "Never look at the Sun. A rainbow is always on the other side of the sky from it, so you never need to: the camera switches off if "
                    + "the phone points within 60° of the Sun.",
            "Your phone is waterproof in fresh water, but keep it out of the spray: stay upwind, wipe it dry with a soft cloth, and never "
                    + "charge it wet. Salt water and soapy water must never touch it.",
            "Ask a grown-up before you get the hose out. Don't spray anyone's face, or a pet's, and keep away from plugs, sockets and anything "
                    + "electric. Short bursts save water.",
            "No hose rainbows when it's colder than 5 °C (41 °F): icy paths, frozen hoses and cold wet hands.",
            "Hear thunder? Go indoors straight away, rainbow or not.",
            "On sunny summer afternoons, wear a hat and sunscreen.",
    };

    static final String SCIENCE = "Each raindrop is a tiny ball of water. Sunlight goes in, bounces once off the back of the drop and comes "
            + "out bent, and drops send the most light back 42° from the shadow of your head. So all the drops at 42° light up together: a "
            + "circle round your shadow. René Descartes worked that out ray by ray, by hand, in 1637.\n\n"
            + "Water bends red light a little less than blue, so red comes out at 42° and violet at about 40°: the colours fan out. Isaac Newton "
            + "showed that white sunlight is all those colours mixed, and named seven of them to match the seven notes of a musical scale.\n\n"
            + "Light that bounces twice inside each drop makes the second bow, at 51°, with its colours turned round. Between the two bows no "
            + "drop sends you any light, so the sky there is darker: Alexander's dark band. Around 1307, Theodoric of Freiberg in Germany, and "
            + "Kamāl al-Dīn al-Fārisī in Persia, used glass globes full of water as giant raindrops to see the one and two bounces.\n\n"
            + "The faint extra stripes just inside a bright bow are light waves adding up and cancelling out. In 1803 Thomas Young showed they "
            + "mean light is a wave, and their spacing tells you how big the drops are.\n\n"
            + "The sky inside a rainbow is brighter than outside it. And your rainbow is yours alone: the person next to you sees light from "
            + "different drops, which is why you can never reach its end.\n\n"
            + "How the Lab measures: it finds the bow's circle as directions from your eye (off the middle of the picture a circle looks "
            + "squashed), reads the red, green and blue across it, and fits the textbook's rainbow to them. The bow's size gives water's "
            + "index, how much it bends light: the textbook's is 1.333, and a bigger index would make a smaller bow.";

    // ------------------------------------------------------------------------------------------------
    // coming and going

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        main.removeCallbacks(ticker);
        // where the Sun is now, not before the pause, and then every ten seconds
        ticker.run();
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        else say("This phone has no rotation sensor, so the Lab can't tell where the Sun is in the picture: the camera stays off.");
        freshPlace();
        fillCards();
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (!cam || (place == null && !Locator.allowed(this))) {
            if (!askedCamera) {
                // once a visit: a camera turned down for good answers at once, and asking again from onResume would loop
                askedCamera = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_CAMERA);
            } else if (!cam) {
                say("The Rainbow Lab needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
            }
            if (!cam) return;
        }
        cameraAllowed = true;
        startCamera();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code != REQ_CAMERA) return;
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        tick();
        freshPlace();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cameraAllowed = true;
            startCamera();
        } else {
            say("The Rainbow Lab needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
        }
    }

    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing()) return;
                place = p;
                decl = Locator.declination(p);
                tick();
                startCamera();
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        main.removeCallbacks(ticker);
        if (sensors != null) sensors.unregisterListener(this);
        closeCamera();
        // the next visit waits for a fresh reading before the camera opens
        devToEnu = null;
        sunShut = false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        jobCancelled = true;
        main.removeCallbacks(ticker);
        clicks.release();
    }

    // ------------------------------------------------------------------------------------------------
    // the Sun and the Moon: every ten seconds

    void tick() {
        long now = System.currentTimeMillis();
        Locator.Place p = place;
        if (p == null) {
            sun = null;
            moon = null;
            sunLine.setText("Where you are isn't known yet, so the Lab can't tell where the Sun is. Allow the location: the camera stays off "
                    + "till then, to keep it away from the Sun.");
            closeCamera();
            say("Allow the location: the Lab needs to know where the Sun is.");
            return;
        }
        double lat = p.latDeg * Astro.DEG, lon = p.lonDeg * Astro.DEG;
        sun = apparent(Astro.sunEnu(now, lat, lon));
        moon = apparent(Astro.moonEnu(now, lat, lon));
        moonLit = MoonGeo.view(now, p.latDeg, p.lonDeg).illum;
        double[] l = light();
        if (l != null && l == moon) {
            sunLine.setText(String.format(Locale.US, "The Sun is down and the Moon is %.0f%% lit, %.0f° up: a moonbow is possible in spray or a "
                    + "shower on the other side of the sky from it. To your eye it looks white; the camera can see its colours.", 100 * moonLit, altDeg(moon)));
        } else {
            sunLine.setText(naturalWords(p.latDeg, p.lonDeg, now, TimeZone.getDefault()));
        }
        updateButtons();
        readyWords();
        circles.invalidate();
    }

    /** The light the rainbows are made by now: the Sun while it's up, else a bright Moon in a dark sky; null: neither (or not known). */
    double[] light() {
        double[] s = sun, m = moon;
        if (s == null) return null;
        if (altDeg(s) > -1) return s;
        if (m != null && altDeg(s) < NIGHT_SUN && altDeg(m) > 0 && moonLit >= MOON_LIT) return m;
        return null;
    }

    static double altDeg(double[] e) {
        return Math.toDegrees(Astro.altitude(e));
    }

    /** A direction as it's seen, lifted by the air's bending (standard air; none for things well below the horizon). */
    static double[] apparent(double[] e) {
        double alt = altDeg(e);
        if (alt < -2) return e.clone();
        double a = Math.toRadians(Refraction.trueToApparent(alt, 1)), az = Astro.azimuth(e);
        return new double[]{Math.cos(a) * Math.sin(az), Math.cos(a) * Math.cos(az), Math.sin(a)};
    }

    /** The Sun's height as it's seen (degrees). */
    static double sunAlt(long ms, double lat, double lon) {
        return altDeg(apparent(Astro.sunEnu(ms, lat * Astro.DEG, lon * Astro.DEG)));
    }

    /** The first moment within a day (five-minute steps) the Sun's seen height is between {@code lo} and {@code hi} (degrees); 0 if none. */
    static long sunBetween(long now, double lat, double lon, double lo, double hi) {
        for (long t = now; t < now + 24 * 3600_000L; t += 300_000L) {
            double a = sunAlt(t, lat, lon);
            if (a > lo && a < hi) return t;
        }
        return 0;
    }

    /** Whether the Sun is low enough now for a rainbow in the rain, and if not, when it will be. */
    static String naturalWords(double lat, double lon, long now, TimeZone tz) {
        double a = sunAlt(now, lat, lon);
        if (a <= -1) {
            long up = sunBetween(now, lat, lon, -1, 90);
            return "The Sun is down: rainbows need sunshine behind you" + (up > 0 ? " (it rises at " + Tonight.clock(up, tz) + ")." : ".");
        }
        if (a < 42) {
            return String.format(Locale.US, "The Sun is %.0f° up: low enough for a rainbow in a shower, on the other side of the sky with its top "
                    + "%.0f° above the horizon. A hose makes one whenever the Sun shines.", a, 42 - a);
        }
        long low = sunBetween(now, lat, lon, -1, 42);
        return String.format(Locale.US, "The Sun is %.0f° up: too high for a rainbow in the rain (it would be under the horizon)%s. A hose makes "
                + "one now: look down, 42° from your shadow's head.", a, low > 0 ? " until " + Tonight.clock(low, tz) : "");
    }

    /** The Day tab's line (3.10): whether a rainbow in the rain can happen now, and the Lab's cards caught. */
    static String dayWords(Context c, Locator.Place p, long now, TimeZone tz) {
        SkyHunt h = Hunt.load(c);
        int got = 0;
        for (String[] k : SkyHunt.RAINBOW_CARDS) if (h.has(k[0])) got++;
        String cards = got == 0 ? "No rainbows measured yet." : String.format(Locale.US, "%d of the Lab's %d cards caught.", got, SkyHunt.RAINBOW_CARDS.length);
        return p == null ? cards : naturalWords(p.latDeg, p.lonDeg, now, tz) + "\n" + cards;
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points, and the Sun guard

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        double[] d = SkyWindow.deviceToEnu(rm, decl);
        boolean first = devToEnu == null;
        devToEnu = d;
        readings.add(e.timestamp, d);
        // the rotation sensor's own estimate of its heading's error (radians; -1: none)
        if (e.values.length > 4 && e.values[4] > 0) headingSigma = Math.toDegrees(e.values[4]);
        sunCheck();
        if (first) startCamera();
        circles.postInvalidateOnAnimation();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        compassPoor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
    }

    /** How far the phone's back points from the Sun (degrees; NaN: the Sun is down, or where either is isn't known). */
    double fromSun() {
        double[] d = devToEnu, s = sun;
        if (d == null || s == null || s[2] < -0.02) return Double.NaN;
        double[] axis = {-d[2], -d[5], -d[8]};
        return Astro.sep(axis, s) / Astro.DEG;
    }

    /** Shut the camera when the phone points near the Sun; open it again once it has turned well away. */
    void sunCheck() {
        double a = fromSun();
        boolean near = !Double.isNaN(a) && a < SUN_SHUT_DEG;
        if (!sunShut && near) {
            sunShut = true;
            shutAtMs = SystemClock.elapsedRealtime();
            closeCamera();
            say("That's toward the Sun! The camera is off until you turn away. A rainbow is always on the other side: put the Sun at your "
                    + "back. Never look at the Sun.");
            circles.performHapticFeedback(HapticFeedbackConstants.REJECT);
        } else if (sunShut && !near && (Double.isNaN(a) || a > SUN_OPEN_DEG) && SystemClock.elapsedRealtime() - shutAtMs > 1500) {
            sunShut = false;
            say("Opening the wide camera…");
            startCamera();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    void startCamera() {
        if (camera != null || !cameraAllowed || !resumed || sunShut || isFinishing()) return;
        if (sun == null) {
            say("Allow the location: the Lab needs to know where the Sun is, to keep the camera away from it.");
            return;
        }
        if (devToEnu == null) {
            say("Waiting for the phone's compass and tilt…");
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

    void open(SurfaceTexture st) {
        if (camera != null || !cameraAllowed || !resumed || sunShut || sun == null || devToEnu == null || isFinishing()) return;
        double a = fromSun();
        // the Sun guard has the last word: never open toward it
        if (!Double.isNaN(a) && a < SUN_SHUT_DEG) return;
        HaloCamera c = new HaloCamera(this, this, 0f, FRAME_LONG, FRAME_MS, EV);
        String why = c.open(st);
        if (why != null) {
            say(why);
            return;
        }
        camera = c;
        fovLong = c.fovLongDeg;
        readyWords();
        updateButtons();
    }

    void closeCamera() {
        HaloCamera c = camera;
        camera = null;
        if (c != null) c.close();
        lastFrame = null;
        updateButtons();
    }

    @Override
    public void onFrame(HaloCamera.Frame f) {
        HaloCamera c = camera;
        if (c == null || c.closed) return;
        boolean first = lastFrame == null;
        lastFrame = f;
        if (first) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) updateButtons();
                }
            });
        }
    }

    @Override
    public void onProblem(String why) {
        // a stopped camera is closed, so the words every ten seconds don't say it's ready (it opens again on the next visit)
        closeCamera();
        say(why);
    }

    void say(String w) {
        status.setText(w);
    }

    /** What to do now, over the picture. */
    void readyWords() {
        if (sunShut || camera == null) return;
        if (light() == null) {
            say(sun != null && altDeg(sun) > NIGHT_SUN ? "The Sun has set: rainbows need sunshine behind you." : "Rainbows need the Sun, or a bright Moon, behind you.");
            return;
        }
        say("Put the circles on the bow, hold still, then tap Measure." + (compassPoor ? " Wave the phone in a figure 8 to wake up the compass." : ""));
    }

    void updateButtons() {
        boolean ready = camera != null && lastFrame != null && job == null && !sunShut && light() != null && place != null;
        measureBtn.setEnabled(ready);
        snapBtn.setEnabled(camera != null && !sunShut);
    }

    // ------------------------------------------------------------------------------------------------
    // measuring

    /** The newest frame, placed where the phone pointed as it was taken, measured on a worker thread. */
    void measure() {
        final HaloCamera.Frame f = lastFrame;
        final Locator.Place p = place;
        double[] l = light();
        if (f == null || p == null || l == null || job != null || sunShut) return;
        // the frame's clock is the sensors' (elapsed realtime) on this phone; if it isn't, the newest reading and now
        long ageNs = SystemClock.elapsedRealtimeNanos() - f.realtimeNs;
        boolean sameClock = Math.abs(ageNs) < 10_000_000_000L;
        double[] dev = sameClock ? readings.at(f.realtimeNs) : null;
        if (dev == null) dev = devToEnu;
        if (dev == null) return;
        long ms = System.currentTimeMillis() - (sameClock ? Math.max(0, ageNs) / 1_000_000L : 0);
        boolean byMoon = l == moon;
        double lat = p.latDeg * Astro.DEG, lon = p.lonDeg * Astro.DEG;
        double[] lightThen = apparent(byMoon ? Astro.moonEnu(ms, lat, lon) : Astro.sunEnu(ms, lat, lon));
        // the frame as a pinhole camera: one pixel's angle in the middle, from the camera (else from its angle of view)
        double fPx = f.pxTan > 0 ? 1 / f.pxTan : (Math.max(f.w, f.h) / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        final RainbowLook.Frame rf = new RainbowLook.Frame(f.argb, f.w, f.h, fPx, SkyWindow.viewToEnu(dev), lightThen);
        rf.moon = byMoon;
        double hs = headingSigma;
        rf.headingSigma = compassPoor ? Math.max(10, Double.isNaN(hs) ? 0 : hs) : hs;
        rf.ms = ms;
        clicks.play(MediaActionSound.SHUTTER_CLICK);
        startJob("Looking for the bow…");
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                RainbowLook.Result r = null;
                String fail = null;
                try {
                    r = RainbowLook.measure(rf, progress());
                    android.util.Log.i("NightSky", "rainbow: " + logLine(r));
                } catch (CancelledException e) {
                    fail = "";
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "rainbow measure", e);
                    fail = "The measurement went wrong: " + e;
                }
                final RainbowLook.Result rr = r;
                final String ff = fail;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        endJob();
                        if (isFinishing()) return;
                        if (ff != null) {
                            if (!ff.isEmpty()) say(ff);
                            return;
                        }
                        show(rf, rr);
                    }
                });
            }
        }, "rainbow-measure");
        job = th;
        th.start();
    }

    static String logLine(RainbowLook.Result r) {
        return String.format(Locale.US, "%s%s peak %.2f (textbook %.2f) n %.4f ± %.4f arc %.0f rms %.2f%s%s%s cards %s", r.found ? "found" : "refused ",
                r.found ? "" : r.refusal, r.peak, r.peakTextbook, r.nBest, r.nBestSigma, r.arc, r.rms, r.second ? String.format(Locale.US,
                        " second %.2f gap-n %.4f", r.peak2, r.nGap) : "", r.fog ? " fog" : "", r.stripes > 0 ? " stripes " + r.stripes : "", r.cards);
    }

    /** The result: the picture with the circle found, the light across the bow, the words; saved, in the diary, and the cards. */
    void show(RainbowLook.Frame fr, RainbowLook.Result r) {
        resultBox.removeAllViews();
        resultBox.setVisibility(View.VISIBLE);
        resultBox.addView(ui.text(RainbowLook.headline(r), 26, r.found ? DayUi.SKY : DayUi.INK, true));
        if (r.found) {
            String sub = r.fog ? String.format(Locale.US, "%.1f° from the shadow of your head, %.1f° wide", r.peak, r.width)
                    : "Water's index: " + index(r) + String.format(Locale.US, " (the textbook's: %.3f)", RainbowOptics.WATER_D);
            resultBox.addView(ui.text(sub, 16, DayUi.INK, true), ui.gap(2));
        }
        Bitmap bm = picture(fr, r);
        ZoomImageView photo = new ZoomImageView(this);
        photo.setBackgroundColor(Color.BLACK);
        int pw = getResources().getDisplayMetrics().widthPixels - ui.dp(32);
        resultBox.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pw * fr.h / Math.max(1, fr.w)));
        photo.show(bm, true);
        Bitmap old = shown;
        shown = bm;
        if (old != null && old != bm) old.recycle();
        resultBox.addView(ui.text(r.found ? "White: the bow's brightest ring, as measured. The cross: the middle of its circle, the shadow of your head."
                : "Dashed: where the rainbows should be, from the phone's compass and tilt.", 13, DayUi.SUB, false), ui.gap(4));
        if (r.found && r.radii != null && r.data != null && r.textbook != null) {
            LinearLayout cc = ui.card();
            cc.addView(ui.kicker("THE LIGHT ACROSS YOUR BOW", DayUi.SKY));
            Chart ch = new Chart(this);
            ch.add(r.fog ? "Your fogbow" : "The main bow", r.radii, r.data, r.textbook, r.peak, r.peakTextbook);
            if (r.second && r.radii2 != null && r.data2 != null && r.textbook2 != null) {
                ch.add("The second bow", r.radii2, r.data2, r.textbook2, r.peak2, r.peak2Textbook);
            }
            cc.addView(ch, ui.gap(6));
            cc.addView(ui.text("Black: your bow's light, from the shadow's side (left) outward, in degrees from the shadow of your head. Orange "
                    + "dashes: the textbook's bow with the same drops, measured the same way. Red and blue: just those colours, each scaled to "
                    + "fit. Red's brightest ring is outside blue's" + (r.second ? " (inside it on the second bow)." : "."), 12, DayUi.SUB, false), ui.gap(4));
            resultBox.addView(cc, ui.gap(10));
        }
        LinearLayout story = ui.card();
        story.addView(ui.kicker(r.found ? "WHAT YOU MEASURED" : "WHY NOT", DayUi.SKY));
        StringBuilder sb = new StringBuilder();
        for (String s : RainbowLook.words(r)) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(s);
        }
        story.addView(ui.text(sb.toString(), 14, DayUi.INK, false), ui.gap(6));
        resultBox.addView(story, ui.gap(10));
        LinearLayout row = new LinearLayout(this);
        final Button share = ui.button("Share", true);
        Button again = ui.button("Measure again", false);
        share.setEnabled(false);
        row.addView(share, ui.weight());
        row.addView(again, ui.weight());
        resultBox.addView(row, ui.gap(10));
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (saved == null) return;
                Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, saved)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Share your rainbow"));
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                resultBox.setVisibility(View.GONE);
                if (scroll != null) scroll.smoothScrollTo(0, 0);
            }
        });
        bringIntoView(resultBox);
        if (!r.found) {
            share.setVisibility(View.GONE);
            return;
        }
        // saved, in the diary, and the cards
        String what = diaryWords(r);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(r.ms));
        saveJpeg(bm, "Rainbow_" + stamp, what, r.ms, share);
        addDiary(r.ms, what);
        catches(new ArrayList<String>(r.cards), square(bm), TradingCards.rainbowNote(index(r), r.fog, r.peak)); // 3.12 trading cards: on its back
    }

    /** Water's index as measured: "1.333 ± 0.003" (to four places from a double bow's gap). */
    static String index(RainbowLook.Result r) {
        boolean fine = r.nBestSigma < 0.001;
        return String.format(Locale.US, fine ? "%.4f ± %.4f" : "%.3f ± %.3f", r.nBest, Math.max(fine ? 0.0001 : 0.001, r.nBestSigma));
    }

    /** The diary's line for a measured bow. */
    static String diaryWords(RainbowLook.Result r) {
        if (r.fog) return String.format(Locale.US, "a fogbow, %.1f° from your shadow and %.1f° wide", r.peak, r.width);
        String what = r.reflection ? "a reflection rainbow" : r.moon ? (r.second ? "a double moonbow" : "a moonbow") : r.second ? "a double rainbow" : "a rainbow";
        return String.format(Locale.US, "%s, %.1f° (the textbook's %.1f°), water %s", what, r.peak, r.peakTextbook, index(r));
    }

    /** The measured picture with the bow's ring (or, with none, where the rainbows should be) and a caption. */
    static Bitmap picture(RainbowLook.Frame fr, RainbowLook.Result r) {
        Bitmap bm = Bitmap.createBitmap(fr.w, fr.h, Bitmap.Config.ARGB_8888);
        bm.setPixels(fr.argb, 0, fr.w, 0, 0, fr.w, fr.h);
        Canvas c = new Canvas(bm);
        // a "dp" on the picture: as if it were shown 360 dp wide
        float d = fr.w / 360f;
        SkyWindow.View v = new SkyWindow.View(fr.w, fr.h, fr.f, fr.viewToEnu);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.6f * d);
        line.setColor(Color.WHITE);
        line.setShadowLayer(1.5f * d, 0, 0, Color.BLACK);
        List<double[]> pts = new ArrayList<double[]>();
        double[] p = new double[2];
        String caption;
        if (r.found && r.centre != null) {
            c.drawPath(ringPath(v, r.centre, r.peak, pts, p), line);
            if (r.second) c.drawPath(ringPath(v, r.centre, r.peak2, pts, p), line);
            if (v.project(r.centre, p) && v.onScreen(p[0], p[1], 0)) {
                float x = (float) p[0], y = (float) p[1];
                c.drawLine(x - 12 * d, y, x + 12 * d, y, line);
                c.drawLine(x, y - 12 * d, x, y + 12 * d, line);
            }
            caption = r.fog ? String.format(Locale.US, "Fogbow: %.1f°, %.1f° wide", r.peak, r.width)
                    : String.format(Locale.US, "%.1f° (the textbook's %.1f°) · water %s", r.peak, r.peakTextbook, index(r));
        } else {
            double[] anti = {-fr.light[0], -fr.light[1], -fr.light[2]};
            line.setPathEffect(new DashPathEffect(new float[]{8 * d, 8 * d}, 0));
            c.drawPath(ringPath(v, anti, MAIN_RADII[0], pts, p), line);
            c.drawPath(ringPath(v, anti, SECOND_DEG, pts, p), line);
            caption = "No rainbow measured";
        }
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Color.WHITE);
        t.setFakeBoldText(true);
        t.setShadowLayer(3 * d, 0, 0, Color.BLACK);
        t.setTextSize(15 * d);
        CanvasPainter.fit(t, caption, fr.w - 20 * d); // (3.11) a long result could run off the picture
        c.drawText(caption, 10 * d, fr.h - 30 * d, t);
        t.setTextSize(11 * d);
        String foot = "Night Sky Rainbow Lab · " + new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date(fr.ms));
        CanvasPainter.fit(t, foot, fr.w - 20 * d);
        c.drawText(foot, 10 * d, fr.h - 12 * d, t);
        return bm;
    }

    /** A circle of {@code radDeg} round {@code centre} (east-north-up) on a picture, broken where it leaves it. */
    static Path ringPath(SkyWindow.View v, double[] centre, double radDeg, List<double[]> pts, double[] p) {
        pts.clear();
        HaloOptics.circle(centre, radDeg, 1.5, pts);
        Path path = new Path();
        boolean pen = false;
        for (double[] e : pts) {
            boolean ok = v.project(e, p) && v.onScreen(p[0], p[1], v.width);
            if (ok) {
                if (pen) path.lineTo((float) p[0], (float) p[1]);
                else path.moveTo((float) p[0], (float) p[1]);
            }
            pen = ok;
        }
        return path;
    }

    /** The middle square of a picture, as a Sky Hunt snapshot. */
    static Bitmap square(Bitmap bm) {
        int s = Math.min(bm.getWidth(), bm.getHeight());
        Bitmap crop = Bitmap.createBitmap(bm, (bm.getWidth() - s) / 2, (bm.getHeight() - s) / 2, s, s);
        Bitmap out = Bitmap.createScaledBitmap(crop, Hunt.SNAP, Hunt.SNAP, true);
        if (crop != out && crop != bm) crop.recycle();
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // saving, the cards, the diary

    /** Saves a picture in Pictures/NightSky (off the main thread); a result's ({@code share} not null) is the one Share sends. */
    private void saveJpeg(Bitmap bm, final String name, final String what, final long ms, final Button share) {
        if (share != null) saved = null;
        final Bitmap copy = bm.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif ex = new MediaSaver.Exif();
                    ex.make = android.os.Build.MANUFACTURER;
                    ex.model = android.os.Build.MODEL;
                    ex.description = "Night Sky Rainbow Lab: " + what;
                    ex.time = new Date(ms);
                    ex.width = copy.getWidth();
                    ex.height = copy.getHeight();
                    final Uri u = MediaSaver.saveJpeg(RainbowActivity.this, copy, name, ex);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (u != null) prefs.setLastResultUri(u.toString());
                            if (isFinishing()) return;
                            if (share != null) {
                                saved = u;
                                share.setEnabled(u != null);
                            }
                            ui.toast("Saved in Pictures/NightSky");
                        }
                    });
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "rainbow save", e);
                } finally {
                    copy.recycle();
                }
            }
        }, "rainbow-save").start();
    }

    /** The live picture with the circles on it, saved in Pictures/NightSky. */
    void snap() {
        if (!texture.isAvailable() || camera == null || sunShut) return;
        Bitmap b = texture.getBitmap();
        if (b == null) return;
        circles.paint(new Canvas(b), b.getWidth(), b.getHeight(), true);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        clicks.play(MediaActionSound.SHUTTER_CLICK);
        saveJpeg(b, "Rainbow_" + stamp, "the live picture, with where the rainbows should be", System.currentTimeMillis(), null);
        b.recycle();
    }

    /** The Sky Hunt cards earned (off the main thread), with {@code snap} (theirs to recycle), a chime and a line for the new ones. */
    private void catches(final List<String> ids, final Bitmap snap, final String note) {
        if (ids.isEmpty()) {
            if (snap != null) snap.recycle();
            return;
        }
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap, note);
                    BothSaw.afterCatch(RainbowActivity.this, o, snap); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                    if (o == null || !(o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty())) continue;
                    lines.addAll(o.lines());
                    if (best == null || o.points > best.points) best = o;
                }
                if (snap != null) snap.recycle();
                final SkyHunt.Outcome play = best;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        fillCards();
                        if (lines.isEmpty()) return;
                        if (play != null) HuntSounds.play(RainbowActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "rainbow-hunt").start();
    }

    /** The Lab's cards: each caught one ticked, the others with how to catch them. */
    void fillCards() {
        SkyHunt h = Hunt.load(this);
        cardsBox.removeAllViews();
        int got = 0, points = 0;
        for (String[] c : SkyHunt.RAINBOW_CARDS) {
            boolean has = h.has(c[0]);
            if (has) {
                got++;
                points += Integer.parseInt(c[3]);
            }
            String s = (has ? "✓ " : "○ ") + c[1] + " (" + c[3] + ")" + (has ? "" : ": " + c[2]);
            cardsBox.addView(ui.text(s, 14, has ? DayUi.GREEN : DayUi.INK, has), ui.gap(5));
        }
        cardsHead.setText(got == 0 ? "None caught yet: measure your first rainbow!"
                : String.format(Locale.US, "%d of %d caught, %d points.", got, SkyHunt.RAINBOW_CARDS.length, points));
    }

    /** Adds a line to the diary, newest first. */
    void addDiary(long ms, String what) {
        JSONArray a = readDiary(this), b = new JSONArray();
        try {
            JSONObject o = new JSONObject();
            o.put("ms", ms);
            o.put("what", what);
            b.put(o);
            for (int i = 0; i < a.length() && b.length() < DIARY; i++) b.put(a.get(i));
        } catch (JSONException e) {
            return;
        }
        writeDiary(this, b);
        fillDiary();
    }

    private void fillDiary() {
        JSONArray a = readDiary(this);
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("EEE MMM d, h:mm a", Locale.US);
        for (int i = 0; i < Math.min(8, a.length()); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(f.format(new Date(o.optLong("ms")))).append(": ").append(o.optString("what"));
        }
        diaryText.setText(sb.length() > 0 ? sb.toString() : "Each rainbow you measure goes in here. Try a hose bow and a rainbow in the rain, a spray "
                + "bottle of salty water, a bow by moonlight: each one tells you something about water and light.");
    }

    static JSONArray readDiary(Context c) {
        File f = new File(c.getFilesDir(), DIARY_FILE);
        if (!f.exists()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] all = new byte[(int) Math.min(f.length(), 1 << 20)];
            int n = 0, k;
            while (n < all.length && (k = in.read(all, n, all.length - n)) > 0) n += k;
            return new JSONArray(new String(all, 0, n, StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return new JSONArray();
        }
    }

    static void writeDiary(Context c, JSONArray a) {
        File f = new File(c.getFilesDir(), DIARY_FILE), tmp = new File(c.getFilesDir(), DIARY_FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            android.util.Log.w("NightSky", "rainbow diary", e);
            return;
        }
        if (!tmp.renameTo(f)) android.util.Log.w("NightSky", "rainbow diary: couldn't keep it");
    }

    // ------------------------------------------------------------------------------------------------
    // the progress bar

    private void startJob(String words) {
        jobCancelled = false;
        measureBtn.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        barText.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        barText.setText(words);
    }

    private void endJob() {
        job = null;
        bar.setVisibility(View.GONE);
        barText.setVisibility(View.GONE);
        updateButtons();
    }

    private Progress progress() {
        return new Progress() {
            @Override
            public void update(final String stage, final float fraction) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        bar.setProgress(Math.round(fraction * 1000));
                        barText.setText(stage + "…");
                    }
                });
            }

            @Override
            public boolean cancelled() {
                return jobCancelled;
            }
        };
    }

    /** Scrolls so {@code v} (anywhere in the page) is at the top. */
    private void bringIntoView(final View v) {
        if (scroll == null) return;
        scroll.post(new Runnable() {
            @Override
            public void run() {
                int y = 0;
                View x = v;
                while (x != null && x.getParent() != scroll) {
                    y += x.getTop();
                    x = x.getParent() instanceof View ? (View) x.getParent() : null;
                }
                scroll.smoothScrollTo(0, Math.max(0, y - ui.dp(12)));
            }
        });
    }

    // ------------------------------------------------------------------------------------------------
    // the circles on the live picture

    /**
     * Where the rainbows are for you now, on the camera's picture: the shadow of your head (or an arrow toward it), the
     * main bow's red, green and blue rings (dashed, so the real bow shows through) and the second bow's. A red screen
     * while the camera is shut near the Sun.
     */
    final class Circles extends View {
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG),
                arrow = new Paint(Paint.ANTI_ALIAS_FLAG), warn = new Paint();
        final double[] p = new double[2];
        final List<double[]> pts = new ArrayList<double[]>();

        Circles(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeCap(Paint.Cap.ROUND);
            word.setFakeBoldText(true);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            mark.setStyle(Paint.Style.STROKE);
            mark.setColor(Color.WHITE);
            mark.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            arrow.setStyle(Paint.Style.FILL);
            arrow.setColor(Color.WHITE);
            arrow.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            warn.setColor(0xB0C62828);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
        }

        /** The circles on a canvas {@code w} x {@code h} (the screen's, or a snapped picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean photo) {
            float d = getResources().getDisplayMetrics().density * (photo && getWidth() > 0 ? (float) w / getWidth() : 1f);
            word.setTextSize(14 * d);
            word.setTextAlign(Paint.Align.LEFT);
            if (sunShut) {
                c.drawRect(0, 0, w, h, warn);
                word.setColor(Color.WHITE);
                word.setTextAlign(Paint.Align.CENTER);
                c.drawText("Too near the Sun!", w / 2f, h / 2f - 10 * d, word);
                c.drawText("Turn round: the camera opens again", w / 2f, h / 2f + 12 * d, word);
                word.setTextAlign(Paint.Align.LEFT);
                return;
            }
            double[] dev = devToEnu, l = light();
            if (dev == null || l == null || w <= 0 || h <= 0) return;
            SkyWindow.View v = new SkyWindow.View(w, h, (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2)), SkyWindow.viewToEnu(dev));
            double[] anti = {-l[0], -l[1], -l[2]};
            // the second bow: one dashed ring
            ring.setPathEffect(new DashPathEffect(new float[]{6 * d, 9 * d}, 0));
            ring.setStrokeWidth(1.6f * d);
            ring.setColor(0xB0FFFFFF);
            c.drawPath(ringPath(v, anti, SECOND_DEG, pts, p), ring);
            label(c, v, "second bow, 51°", 0xE0FFFFFF, d);
            // the main bow: red outside, blue inside, dashed so the real one shows through
            ring.setPathEffect(new DashPathEffect(new float[]{10 * d, 6 * d}, 0));
            ring.setStrokeWidth(2f * d);
            for (int k = 0; k < 3; k++) {
                ring.setColor((BOW_COLOURS[k] & 0x00FFFFFF) | 0xC0000000);
                c.drawPath(ringPath(v, anti, MAIN_RADII[k], pts, p), ring);
                if (k == 0) label(c, v, "rainbow, 42°", 0xFFFF8A80, d);
            }
            shadow(c, v, anti, w, h, d);
            if (photo) {
                word.setTextSize(16 * d);
                word.setColor(Color.WHITE);
                String t = "Rainbow Lab · " + new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, t, w - 24 * d); // 3.12 captions fit
                c.drawText(t, 12 * d, h - 14 * d, word);
            }
        }

        /** A ring's name at its highest point on the screen (the ring last drawn). */
        void label(Canvas c, SkyWindow.View v, String s, int colour, float d) {
            double bx = Double.NaN, by = Double.POSITIVE_INFINITY;
            for (double[] e : pts) {
                if (!v.project(e, p) || !v.onScreen(p[0], p[1], -20 * d)) continue;
                if (p[1] < by) {
                    by = p[1];
                    bx = p[0];
                }
            }
            if (Double.isNaN(bx)) return;
            word.setTextSize(14 * d);
            word.setColor(colour);
            float tw = word.measureText(s);
            float x = (float) Math.max(4 * d, Math.min(v.width - tw - 4 * d, bx - tw / 2));
            float y = (float) Math.max(18 * d, by - 8 * d);
            c.drawText(s, x, y, word);
        }

        /** The shadow of your head, the rings' middle: a cross where it is, or an arrow at the edge toward it. */
        void shadow(Canvas c, SkyWindow.View v, double[] anti, int w, int h, float d) {
            word.setTextSize(13 * d);
            word.setColor(Color.WHITE);
            if (v.project(anti, p) && v.onScreen(p[0], p[1], 0)) {
                float x = (float) p[0], y = (float) p[1];
                mark.setStrokeWidth(2 * d);
                c.drawCircle(x, y, 10 * d, mark);
                c.drawLine(x - 18 * d, y, x + 18 * d, y, mark);
                c.drawLine(x, y - 18 * d, x, y + 18 * d, mark);
                String s = "the shadow of your head";
                float tw = word.measureText(s);
                float ty = y + 36 * d > h - 48 * d ? y - 26 * d : y + 36 * d;
                c.drawText(s, Math.max(4 * d, Math.min(w - tw - 4 * d, x - tw / 2)), ty, word);
                return;
            }
            // off the picture (or behind the phone): which way to turn
            double[] q = v.inView(anti);
            double dx = q[2] > 0.05 ? q[0] / q[2] : q[0], dy = q[2] > 0.05 ? q[1] / q[2] : q[1];
            double n = Math.hypot(dx, dy);
            if (n < 1e-9) {
                dx = 0;
                dy = 1;
                n = 1;
            }
            dx /= n;
            dy /= n;
            float m = 34 * d;
            double sx = Math.abs(dx) > 1e-9 ? (w / 2.0 - m) / Math.abs(dx) : Double.MAX_VALUE;
            double sy = Math.abs(dy) > 1e-9 ? (h / 2.0 - m) / Math.abs(dy) : Double.MAX_VALUE;
            double s = Math.min(sx, sy);
            float ax = (float) (w / 2.0 + dx * s), ay = (float) (h / 2.0 + dy * s);
            float len = 18 * d, half = 10 * d;
            Path tri = new Path();
            tri.moveTo(ax + (float) dx * len, ay + (float) dy * len);
            tri.lineTo(ax - (float) dy * half, ay + (float) dx * half);
            tri.lineTo(ax + (float) dy * half, ay - (float) dx * half);
            tri.close();
            c.drawPath(tri, arrow);
            String t = "your shadow's head";
            float tw = word.measureText(t);
            float tx = (float) (ax - dx * 34 * d) - tw / 2, ty = (float) (ay - dy * 34 * d) + 5 * d;
            c.drawText(t, Math.max(4 * d, Math.min(w - tw - 4 * d, tx)), Math.max(18 * d, Math.min(h - 8 * d, ty)), word);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the light across the bow

    /** The light across a bow, from the shadow's side outward: yours (black), the textbook's measured the same way (orange dashes), your red and blue (thin). */
    static final class Chart extends View {
        static final class Panel {
            String title;
            double[] x, lum, lumT, red, blue;
            double peak, peakT;
        }

        final List<Panel> panels = new ArrayList<Panel>();
        final float d;
        final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), book = new Paint(Paint.ANTI_ALIAS_FLAG), red = new Paint(Paint.ANTI_ALIAS_FLAG),
                blue = new Paint(Paint.ANTI_ALIAS_FLAG), axis = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG),
                tickBook = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG);

        Chart(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            for (Paint p : new Paint[]{ink, book, red, blue, axis, tick, tickBook}) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeCap(Paint.Cap.ROUND);
            }
            ink.setColor(DayUi.INK);
            ink.setStrokeWidth(2.6f * d);
            book.setColor(DayUi.ORANGE);
            book.setStrokeWidth(2.2f * d);
            book.setPathEffect(new DashPathEffect(new float[]{7 * d, 5 * d}, 0));
            red.setColor(0xB0E53935);
            red.setStrokeWidth(1.4f * d);
            blue.setColor(0xB01E88E5);
            blue.setStrokeWidth(1.4f * d);
            axis.setColor(DayUi.LINE);
            axis.setStrokeWidth(1f * d);
            tick.setColor(0x801C1B1A);
            tick.setStrokeWidth(1f * d);
            tickBook.setColor(0xA0E65100);
            tickBook.setStrokeWidth(1f * d);
            tickBook.setPathEffect(new DashPathEffect(new float[]{4 * d, 4 * d}, 0));
            word.setTextSize(11 * d);
            word.setColor(DayUi.SUB);
        }

        void add(String title, double[] x, double[][] data, double[][] textbook, double peak, double peakT) {
            Panel p = new Panel();
            p.title = title;
            p.x = x;
            p.lum = RainbowLook.lum(data);
            p.lumT = RainbowLook.lum(textbook);
            p.red = data[0];
            p.blue = data[2];
            p.peak = peak;
            p.peakT = peakT;
            panels.add(p);
            requestLayout();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec), Math.round(Math.max(1, panels.size()) * 180 * d));
        }

        @Override
        protected void onDraw(Canvas c) {
            float ph = getHeight() / (float) Math.max(1, panels.size());
            for (int i = 0; i < panels.size(); i++) draw(c, panels.get(i), i * ph, ph);
        }

        void draw(Canvas c, Panel p, float top, float ph) {
            int n = p.x.length;
            if (n < 2) return;
            float l = 6 * d, r = getWidth() - 6 * d, t = top + 26 * d, b = top + ph - 24 * d;
            double x0 = p.x[0], x1 = p.x[n - 1];
            word.setTextAlign(Paint.Align.LEFT);
            word.setFakeBoldText(true);
            word.setTextSize(13 * d);
            word.setColor(DayUi.INK);
            c.drawText(p.title, l, top + 15 * d, word);
            word.setFakeBoldText(false);
            word.setTextSize(11 * d);
            word.setTextAlign(Paint.Align.RIGHT);
            c.drawText(String.format(Locale.US, "yours %.1f° · the textbook's %.1f°", p.peak, p.peakT), r, top + 15 * d, word);
            double[] yr = range(p.lum, p.lumT);
            if (yr == null) return;
            c.drawLine(l, b, r, b, axis);
            word.setTextAlign(Paint.Align.CENTER);
            word.setColor(DayUi.SUB);
            for (int k = (int) Math.ceil(x0); k <= x1; k++) {
                if (k % 2 != 0) continue;
                float x = sx(k, x0, x1, l, r);
                c.drawLine(x, b, x, b + 4 * d, axis);
                c.drawText(k + "°", x, b + 16 * d, word);
            }
            mark(c, p.peakT, x0, x1, l, r, t, b, tickBook);
            mark(c, p.peak, x0, x1, l, r, t, b, tick);
            double[] rr = range(p.red, null), br = range(p.blue, null);
            if (rr != null) c.drawPath(path(p.x, p.red, rr, l, r, t, b), red);
            if (br != null) c.drawPath(path(p.x, p.blue, br, l, r, t, b), blue);
            c.drawPath(path(p.x, p.lumT, yr, l, r, t, b), book);
            c.drawPath(path(p.x, p.lum, yr, l, r, t, b), ink);
        }

        void mark(Canvas c, double v, double x0, double x1, float l, float r, float t, float b, Paint pp) {
            if (Double.isNaN(v) || v < x0 || v > x1) return;
            float x = sx(v, x0, x1, l, r);
            c.drawLine(x, t, x, b, pp);
        }

        static float sx(double v, double x0, double x1, float l, float r) {
            return (float) (l + (v - x0) / (x1 - x0) * (r - l));
        }

        /** The lowest and highest of one or two curves (NaNs left out), with a little room; null if flat or empty. */
        static double[] range(double[] a, double[] b) {
            double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
            for (double[] y : new double[][]{a, b}) {
                if (y == null) continue;
                for (double v : y) {
                    if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                    lo = Math.min(lo, v);
                    hi = Math.max(hi, v);
                }
            }
            if (!(hi > lo)) return null;
            double pad = 0.06 * (hi - lo);
            return new double[]{lo - pad, hi + pad};
        }

        static Path path(double[] x, double[] y, double[] yr, float l, float r, float t, float b) {
            Path path = new Path();
            boolean pen = false;
            double x0 = x[0], x1 = x[x.length - 1];
            for (int i = 0; i < Math.min(x.length, y.length); i++) {
                if (Double.isNaN(y[i])) {
                    pen = false;
                    continue;
                }
                float px = sx(x[i], x0, x1, l, r), py = (float) (b - (y[i] - yr[0]) / (yr[1] - yr[0]) * (b - t));
                if (pen) path.lineTo(px, py);
                else path.moveTo(px, py);
                pen = true;
            }
            return path;
        }
    }
}
