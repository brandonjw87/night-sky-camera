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
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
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
import com.brandon.nightsky.processing.Eratosthenes;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.TradingCards;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Measure the Earth (3.9), as Eratosthenes did in about 240 BC. He knew that at noon on midsummer's day the Sun shone
 * straight down a well at Syene, saw it 7.2° from overhead at Alexandria, 5,000 stadia north, and so made the Earth 50
 * times 5,000 stadia round. Here the main camera finds the Sun (its burnt-white blob, in a ring in the middle of the
 * picture where the lens is truest) and the phone's gravity sensor says how high that is; the almanac says where on
 * Earth the Sun is straight overhead at that moment, and the map how far that is from here ({@link Eratosthenes}).
 * The angle is the person's own measurement: the kilometres, as Eratosthenes' were, come from the map.
 * <p>
 * The camera never sits exactly square in the phone, and a tilt of half a degree is a per cent of the Earth: so it's
 * measured twice, the phone upright and then upside down (surveyors call it face left, face right), and the two
 * averaged, which cancels the tilt. A dozen still readings each way. Within 5% catches "the Earth measured", within 2%
 * "the Earth to 2%" and the Eratosthenes badge.
 */
public final class EarthActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 41;
    /** Readings each way, the ring the Sun must be in (share of the picture's short side), and the most the phone may move between frames (degrees). */
    static final int EACH = 12;
    static final double RING = 0.14, STILL_DEG = 0.25;
    /** How high the Sun must be (degrees): under the first the air's bending is too uncertain, under the second it's rougher (trees and houses, and a less sure bending). */
    static final double MIN_ALT = 4, GOOD_ALT = Eratosthenes.MIN_ALT_DEG;
    /**
     * The phone counts as upright (or upside down) with its top this far up (or down): the sine of the angle. Only the
     * sign matters, so a little: aimed at a Sun A° up, the top is only 90 − A° up (0.35 would refuse a Sun over 70°).
     */
    static final double UPRIGHT = 0.1;
    /** Over this (degrees) the Sun is high: it still works, but the answer is rougher. */
    static final double HIGH_ALT = 70;
    /** Within these (per cent): the cards. */
    static final double CARD_PCT = 5, CARD2_PCT = 2;

    enum Stage { UPRIGHT, UPSIDE_DOWN, DONE }

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    HaloCamera camera;
    TextureView texture;
    Marks marks;
    TextView status, progress, resultText, storyText;
    LinearLayout resultBox;
    EarthView diagram;
    Button again;
    private SensorManager sensors;
    private HandlerThread work;
    private Handler wh;

    /** The phone's pose (the screen's camera into east-north-up) and how far its top points up (+1) or down (-1). */
    volatile double[] viewToEnu;
    volatile double topUp;
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 70;
    /** Where the Sun was found in the last frame (frame px, NaN none), and the frame's size. */
    volatile double blobX = Double.NaN, blobY = Double.NaN;
    volatile int frameW, frameH;
    /** The camera's axis at the last check (to tell the phone is still). */
    private double[] lastAxis;
    Stage stage = Stage.UPRIGHT;
    final List<Eratosthenes.Sample> samples = new ArrayList<Eratosthenes.Sample>();
    Eratosthenes.Result result;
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
        work = new HandlerThread("earth-check");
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
        TextView title = ui.text("MEASURE THE EARTH", 20, DayUi.ORANGE, true);
        title.setLetterSpacing(0.08f);
        below.addView(title);
        // the Sun is the target, so the safety comes first (3.9)
        TextView safety = ui.text("Look only at the screen, never at the Sun itself, not even for a moment, and not through sunglasses. "
                + "Kids with a grown-up.", 14, DayUi.RED, true);
        safety.setTag("earth:safety");
        below.addView(safety, ui.gap(4));
        progress = ui.text("", 15, DayUi.INK, true);
        below.addView(progress, ui.gap(4));
        resultBox = ui.card(DayUi.ORANGE);
        resultBox.setVisibility(View.GONE);
        resultBox.addView(ui.kicker("YOUR MEASUREMENT", DayUi.ORANGE));
        resultText = ui.text("", 15, DayUi.INK, false);
        resultBox.addView(resultText, ui.gap(4));
        diagram = new EarthView(this);
        resultBox.addView(diagram, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(240)));
        below.addView(resultBox, ui.gap(10));
        again = ui.button("Measure again", false);
        again.setTag("earth:again");
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restart();
            }
        });
        below.addView(again, ui.gap(10));
        LinearLayout story = ui.card();
        story.addView(ui.kicker("HOW ERATOSTHENES DID IT", DayUi.ORANGE));
        storyText = ui.text("About 240 BC, Eratosthenes ran the great library at Alexandria, in Egypt. He heard that at noon on midsummer's "
                + "day, at Syene far to the south, the Sun shone straight down a deep well: it was right overhead. At Alexandria at the same "
                + "moment a stick's shadow showed the Sun 7.2° from overhead, a fiftieth of a circle. So Syene must be a fiftieth of the "
                + "way round the Earth, and since it was 5,000 stadia away, the Earth was 50 × 5,000 = 250,000 stadia round: somewhere "
                + "between about 39,000 and 46,000 km, depending on how long his stadion was. The real answer: about 40,000 km.\n\n"
                + "You do the same. The almanac knows where on Earth the Sun is straight overhead right now (your Syene), and the map how "
                + "far away that is. Your camera measures how far from overhead the Sun is where you are. Then: the Earth is as many "
                + "times that distance round as your angle goes into 360°.\n\n"
                + "Hold the phone up so the Sun is in the ring, still, until the readings are in; then turn the phone upside down and do it "
                + "again. That cancels the camera sitting a little crooked in the phone, as surveyors do. Look at the screen, never at "
                + "the Sun. Best with the Sun between 15° and 35° up.", 14, DayUi.INK, false);
        story.addView(storyText, ui.gap(4));
        below.addView(story, ui.gap(14));
        showProgress();
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        else status.setText("This phone has no rotation sensor: the Sun's height can't be measured.");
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
        else status.setText("Measuring the Earth needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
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
        // the main camera (1x): the narrowest angle that still finds the Sun easily, its frames 960 px long three times a
        // second, two stops under auto so the Sun's blob is small and round
        camera = new HaloCamera(this, this, 1f, 960, 300, -2f);
        String w = camera.open(st);
        if (w != null) {
            camera = null;
            status.setText(w);
            return;
        }
        fovLong = camera.fovLongDeg;
        status.setText(aimWords());
    }

    /** The Sun's height now (degrees, the almanac's; NaN unknown). */
    double sunAlt() {
        if (place == null) return Double.NaN;
        return Astro.altitude(Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG)) / Astro.DEG;
    }

    String aimWords() {
        if (place == null) return "Where are you? Allow the location on the Photos tab: the map's distance needs it.";
        double a = sunAlt();
        if (a < MIN_ALT) return a < 0 ? "The Sun is down. Come back in daylight (best with it 15° to 35° up)."
                : "The Sun is too low: near the horizon the air bends its light unpredictably. Best 15° to 35° up.";
        String high = a > HIGH_ALT ? String.format(Locale.US, " (it's %.0f° up: that works, but 15° to 35° up is more exact)", a) : "";
        if (stage == Stage.UPSIDE_DOWN) return "Now turn the phone upside down, and put the Sun in the ring again" + high;
        return "Hold the phone up so the Sun is in the ring, and keep still" + high;
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        viewToEnu = SkyWindow.viewToEnu(SkyWindow.deviceToEnu(rm, decl));
        // the phone's top (its y axis) in east-north-up: its height says upright or upside down
        topUp = rm[7];
        marks.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}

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

    /** The Sun found, and a reading taken if it's in the ring, the phone still and the right way up (checker's thread). */
    void check(HaloCamera.Frame f) {
        double[] v = viewToEnu;
        if (v == null || f == null) return;
        double[] blob = HaloFinder.sunBlob(f.argb, f.w, f.h);
        double fp = (f.h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        SkyWindow.View view = new SkyWindow.View(f.w, f.h, fp, v);
        double[] axis = view.enuAt(f.w / 2.0, f.h / 2.0);
        double moved = lastAxis == null ? 99 : Math.toDegrees(Astro.sep(axis, lastAxis));
        lastAxis = axis;
        final double bx = blob != null ? blob[0] : Double.NaN, by = blob != null ? blob[1] : Double.NaN;
        boolean inRing = blob != null && Math.hypot(bx - f.w / 2.0, by - f.h / 2.0) <= RING * Math.min(f.w, f.h);
        boolean still = moved <= STILL_DEG;
        double up = topUp;
        boolean wayOk = stage == Stage.UPRIGHT ? up >= UPRIGHT : stage == Stage.UPSIDE_DOWN && up <= -UPRIGHT;
        double alt = sunAlt();
        Eratosthenes.Sample taken = null;
        if (stage != Stage.DONE && inRing && still && wayOk && alt >= MIN_ALT) {
            double[] seen = view.enuAt(bx, by);
            double seenAlt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, seen[2]))));
            taken = new Eratosthenes.Sample(System.currentTimeMillis(), seenAlt, stage == Stage.UPRIGHT);
        }
        final Eratosthenes.Sample s = taken;
        final boolean ring = inRing, st = still, way = wayOk;
        final int fw = f.w, fh = f.h;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                blobX = bx;
                blobY = by;
                frameW = fw;
                frameH = fh;
                checks++;
                checked(s, ring, st, way);
            }
        });
    }

    /** A check's outcome on the screen; a reading kept; the next stage, or the result. */
    void checked(Eratosthenes.Sample s, boolean ring, boolean still, boolean way) {
        if (s != null && stage != Stage.DONE) {
            samples.add(s);
            if (count(true) >= EACH && stage == Stage.UPRIGHT) {
                stage = Stage.UPSIDE_DOWN;
                HuntSounds.play(this, Chimes.CATCH);
            } else if (count(false) >= EACH && stage == Stage.UPSIDE_DOWN) {
                stage = Stage.DONE;
                finishMeasuring();
            }
        }
        showProgress();
        if (stage == Stage.DONE) {
            status.setText("Measured!");
        } else {
            String a = aimWords();
            if (!a.startsWith("Hold") && !a.startsWith("Now")) status.setText(a);
            else if (Double.isNaN(blobX)) status.setText(a);
            else if (!way) status.setText(stage == Stage.UPRIGHT ? "Hold the phone upright (the right way up)" : "Turn the phone upside down");
            else if (!ring) status.setText("Move the Sun into the ring");
            else if (!still) status.setText("Hold still…");
            else status.setText("Reading…");
        }
        marks.invalidate();
    }

    int count(boolean upright) {
        int n = 0;
        for (Eratosthenes.Sample s : samples) if (s.upright == upright) n++;
        return n;
    }

    void showProgress() {
        double a = sunAlt();
        String low = !Double.isNaN(a) && a >= MIN_ALT && a < GOOD_ALT ? String.format(Locale.US, " The Sun is only %.0f° up: it works, but "
                + "15° to 35° is better.", a) : "";
        if (stage == Stage.DONE) {
            progress.setText("Done: 2 × " + EACH + " readings.");
        } else {
            progress.setText(String.format(Locale.US, "Upright: %d of %d · Upside down: %d of %d.%s", Math.min(EACH, count(true)), EACH,
                    Math.min(EACH, count(false)), EACH, low));
        }
    }

    /** The readings in: the Earth's size worked out, shown, and the cards. */
    void finishMeasuring() {
        if (place == null) return;
        Eratosthenes.Result r = Eratosthenes.measure(samples, place.latDeg, place.lonDeg);
        result = r;
        resultBox.setVisibility(View.VISIBLE);
        String how = Eratosthenes.checkWords(r);
        resultText.setText(Eratosthenes.words(r) + (how.isEmpty() ? "" : "\n\n" + how) + (r.ok ? "\n\n" + Eratosthenes.eratosthenesWords() : ""));
        diagram.set(r);
        if (r.ok) {
            double off = Math.abs(r.percentOff);
            if (off <= CARD_PCT) catchCard("day:earth");
            if (off <= CARD2_PCT) catchCard("day:earth2");
        }
    }

    void restart() {
        samples.clear();
        result = null;
        stage = Stage.UPRIGHT;
        resultBox.setVisibility(View.GONE);
        showProgress();
        status.setText(aimWords());
    }

    /** A card caught, with a snapshot of the picture. */
    private void catchCard(final String id) {
        final Context app = getApplicationContext();
        final Bitmap pic = texture.isAvailable() ? texture.getBitmap(Hunt.SNAP, Hunt.SNAP * 4 / 3) : null;
        final Eratosthenes.Result r = result; // 3.12 trading cards: your Earth's size on the card's back
        final String note = r == null || !r.ok ? null : TradingCards.earthNote(r.circumferenceKm, r.percentOff);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Outcome o = Hunt.catchDay(app, id, pic, note);
                BothSaw.afterCatch(EarthActivity.this, o, pic); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                if (pic != null) pic.recycle();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (o == null || isFinishing()) return;
                        if (o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty()) {
                            HuntSounds.play(EarthActivity.this, Chimes.forCatch(o));
                            StringBuilder sb = new StringBuilder();
                            for (String s : o.lines()) sb.append(sb.length() == 0 ? "" : " · ").append(s);
                            if (o.points > 0) sb.append(" · +").append(o.points);
                            ui.toast(sb.toString());
                        }
                    }
                });
            }
        }, "earth-hunt").start();
    }

    @Override
    public void onProblem(String w) {
        status.setText(w);
    }

    // ------------------------------------------------------------------------------------------------
    // the marks on the picture

    /** The ring the Sun goes in, and the Sun found. */
    final class Marks extends View {
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG);

        Marks(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3 * d);
            ring.setColor(Color.WHITE);
            ring.setShadowLayer(2 * d, 0, 0, Color.BLACK);
            dot.setStyle(Paint.Style.STROKE);
            dot.setStrokeWidth(2 * d);
            dot.setColor(0xFFFFD54F);
            word.setTextSize(13 * d);
            word.setFakeBoldText(true);
            word.setColor(Color.WHITE);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density;
            float r = (float) (RING * Math.min(w, h));
            boolean full = stage == Stage.DONE;
            ring.setColor(full ? 0xFF69F0AE : Color.WHITE);
            c.drawCircle(w / 2f, h / 2f, r, ring);
            c.drawLine(w / 2f - r * 0.25f, h / 2f, w / 2f + r * 0.25f, h / 2f, ring);
            c.drawLine(w / 2f, h / 2f - r * 0.25f, w / 2f, h / 2f + r * 0.25f, ring);
            double bx = blobX, by = blobY;
            int fw = frameW, fh = frameH;
            if (!Double.isNaN(bx) && fw > 0 && fh > 0) {
                float x = (float) (bx / fw * w), y = (float) (by / fh * h);
                c.drawCircle(x, y, 14 * d, dot);
            }
            String s = stage == Stage.UPSIDE_DOWN ? "Upside down" : stage == Stage.UPRIGHT ? "Upright" : "";
            if (!s.isEmpty()) c.drawText(s, 12 * d, 26 * d, word);
        }
    }

    /**
     * The measurement drawn (3.9): the Earth, the Sun's parallel rays from above, the place where it's straight overhead
     * (Syene) at the top and you round the curve, the angle at you between straight up and the Sun, and the same angle at
     * the Earth's middle: which is why it works.
     */
    static final class EarthView extends View {
        private Eratosthenes.Result r;
        private final Paint earth = new Paint(Paint.ANTI_ALIAS_FLAG), ray = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                arc = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);

        EarthView(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            earth.setColor(0xFF4FC3F7);
            ray.setColor(0xFFFFB300);
            ray.setStrokeWidth(2 * d);
            line.setColor(DayUi.INK);
            line.setStrokeWidth(1.5f * d);
            line.setStyle(Paint.Style.STROKE);
            line.setPathEffect(new DashPathEffect(new float[]{6 * d, 4 * d}, 0));
            arc.setColor(DayUi.ORANGE);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(3 * d);
            text.setColor(DayUi.INK);
            text.setTextSize(12 * d);
            dot.setColor(DayUi.RED);
            setContentDescription("How the measurement works: the Sun's rays, the Earth, and the angle");
        }

        void set(Eratosthenes.Result res) {
            r = res;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (r == null || !r.ok) return;
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            float R = Math.min(w * 0.3f, h * 0.36f), cx = w / 2f, cy = h * 0.58f;
            c.drawCircle(cx, cy, R, earth);
            // the Sun's rays come straight down the page: Syene at the top of the Earth
            for (int k = -3; k <= 3; k++) {
                float x = cx + k * R * 0.32f;
                c.drawLine(x, 4 * d, x, cy - (float) Math.sqrt(Math.max(0, R * R - (x - cx) * (x - cx))), ray);
            }
            double psi = Math.toRadians(r.psiDeg);
            float sx = cx, sy = cy - R;
            float ox = cx + (float) (Math.sin(psi) * R), oy = cy - (float) (Math.cos(psi) * R);
            // the arc between them: the distance on the map
            RectF box = new RectF(cx - R, cy - R, cx + R, cy + R);
            c.drawArc(box, -90, (float) r.psiDeg, false, arc);
            // straight up at you, and from the middle to both
            c.drawLine(cx, cy, sx, sy, line);
            c.drawLine(cx, cy, ox + (ox - cx) * 0.35f, oy + (oy - cy) * 0.35f, line);
            c.drawCircle(sx, sy, 4 * d, dot);
            c.drawCircle(ox, oy, 5 * d, dot);
            c.drawText("Sun overhead", sx + 6 * d, sy - 6 * d, text);
            c.drawText("You", ox + 8 * d, oy, text);
            c.drawText(String.format(Locale.US, "%.1f°", r.thetaDeg), cx + 6 * d, cy - R * 0.25f, text);
            c.drawText(String.format(Locale.US, "%,.0f km", r.distanceKm), cx + (float) (Math.sin(psi / 2) * R * 1.08f) + 4 * d,
                    cy - (float) (Math.cos(psi / 2) * R * 1.08f), text);
        }
    }
}
