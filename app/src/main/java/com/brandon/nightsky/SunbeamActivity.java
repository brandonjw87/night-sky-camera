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
import android.view.MotionEvent;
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
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarLock;
import com.brandon.nightsky.processing.SunLock;
import com.brandon.nightsky.processing.Sunbeams;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The Sunbeam Finder (3.12). Sunbeams are parallel, but they look as if they fan out from the Sun, and meet again
 * exactly opposite it. Hold the phone up on the wide camera (the Halo Hunter's: {@link HaloCamera}, the 5x stays shut)
 * and trace three or more rays with a finger; each becomes a line on the sky (dashed on beyond its ends), and where they
 * meet ({@link Sunbeams}) is checked against the Sun: on its whole place when the compass was put right in the last 10
 * minutes (by the Sun in this picture, or the Halo Hunter's, or the Sky tab's: {@link CompassFix}), else on its height
 * alone, which the phone's tilt gives whichever way the compass is wrong. The rays stay where they were traced on the sky
 * as the phone moves. Found, the Sky Hunt cards are caught; Snap saves the picture with the rays, where they meet and
 * the Sun marked.
 */
public final class SunbeamActivity extends Activity implements HaloCamera.Listener, SensorEventListener {
    private static final int REQ_CAMERA = 41;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private double decl;
    HaloCamera camera;
    private TextureView texture;
    Rays rays;
    TextView status, sunLine, verdictLine, lockLine, cardsHead;
    Button undoBtn, clearBtn, snapBtn;
    private LinearLayout cardsBox;
    private SensorManager sensors;
    private HandlerThread work;
    private Handler wh;
    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    /** The phone's pose as its compass and tilt have it (the screen's camera into east-north-up); null until the sensor reads. */
    volatile double[] viewToEnu;
    /** The Sun lock from this screen's own picture, eased frame to frame (guarded by this). */
    private double[] fix = Rot.identity();
    private boolean lockedHere;
    /** The Sun now (true east-north-up), worked out each minute; null when where you are isn't known. */
    volatile double[] sun;
    /** The camera's angle across its long side (degrees). */
    volatile double fovLong = 70;

    /** The rays traced, on the sky as the compass had it when each was traced. */
    final List<Sunbeams.Ray> traced = new ArrayList<Sunbeams.Ray>();
    /** The verdict on them (null with none), and the compass's correction it was judged with (the identity without one). */
    Sunbeams.Verdict verdict;
    private double[] judgedWith = Rot.identity();
    /** The cards caught on this visit. */
    private final Set<String> caughtNow = new HashSet<String>();

    private final Runnable minute = new Runnable() {
        @Override
        public void run() {
            updateSun();
            main.postDelayed(this, 60_000L);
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
        work = new HandlerThread("sunbeam-check");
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
        // the live picture three wide and four tall, from its measured width (a size set after layout came a frame late)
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
        rays = new Rays(this);
        liveBox.addView(rays, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        below.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(24));
        col.addView(below);
        TextView title = ui.text("SUNBEAM FINDER", 20, DayUi.ORANGE, true);
        title.setLetterSpacing(0.08f);
        below.addView(title);
        sunLine = ui.text("", 14, DayUi.INK, false);
        below.addView(sunLine, ui.gap(4));
        verdictLine = ui.text("", 16, DayUi.INK, true);
        below.addView(verdictLine, ui.gap(8));
        lockLine = ui.text("", 13, DayUi.SUB, false);
        below.addView(lockLine, ui.gap(4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        undoBtn = ui.button("Undo", false);
        undoBtn.setTag("sunbeams:undo");
        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (traced.isEmpty()) return;
                traced.remove(traced.size() - 1);
                judge();
            }
        });
        clearBtn = ui.button("Clear", false);
        clearBtn.setTag("sunbeams:clear");
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                traced.clear();
                judge();
            }
        });
        snapBtn = ui.button("Snap", true);
        snapBtn.setTag("sunbeams:snap");
        snapBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap();
            }
        });
        LinearLayout.LayoutParams w1 = ui.weight(), w2 = ui.weight(), w3 = ui.weight();
        w2.leftMargin = ui.dp(8);
        w3.leftMargin = ui.dp(8);
        row.addView(undoBtn, w1);
        row.addView(clearBtn, w2);
        row.addView(snapBtn, w3);
        below.addView(row, ui.gap(12));

        LinearLayout cards = ui.card();
        cards.addView(ui.kicker("THE SUNBEAM FINDER'S CARDS", DayUi.ORANGE));
        cardsHead = ui.text("", 14, DayUi.INK, true);
        cards.addView(cardsHead, ui.gap(6));
        cardsBox = ui.column();
        cards.addView(cardsBox, ui.gap(4));
        below.addView(cards, ui.gap(14));

        LinearLayout tips = ui.card();
        tips.addView(ui.kicker("HOW TO FIND THE SUN", DayUi.ORANGE));
        tips.addView(ui.text("1. Look for beams of light (or of shadow) slanting through gaps in the clouds, often when the Sun is low or "
                + "hidden behind a cloud.\n\n"
                + "2. Hold the phone up so the rays are on the picture, and swipe along one with your finger, from one end of what you can "
                + "see to the other. Do the same for two more rays, or as many as you like.\n\n"
                + "3. The lines go on dashed across the sky, and the app works out where they meet, then shows where the Sun is: did you "
                + "find it?\n\n"
                + "4. After sunset, turn round: faint rays can stretch right across the sky and meet again just above the eastern horizon, "
                + "exactly opposite the Sun.\n\n"
                + "Never look straight at the Sun. If it peeks out for a moment, let it into the picture: the app puts the compass right by "
                + "it (Sun lock) and then checks the whole place where your rays meet, not just its height.", 14, DayUi.INK, false), ui.gap(6));
        below.addView(tips, ui.gap(14));

        LinearLayout why = ui.card();
        why.addView(ui.kicker("WHAT'S GOING ON", DayUi.ORANGE));
        why.addView(ui.text("The Sun is 150 million km away, so its beams are parallel, like the rails of a railway. But parallel lines "
                + "going away from you look as if they meet, like a long straight road at the horizon. That's why sunbeams seem to fan "
                + "out from the Sun (crepuscular rays), and why, across the sky, they seem to come together again at the point exactly "
                + "opposite it (anticrepuscular rays). The beams are sunlit air between the shadows of clouds or hills.\n\n"
                + "The phone's tilt gives heights to about half a degree, so how far below the horizon your rays meet is a real "
                + "measurement of where the set Sun is. Directions are only as good as the compass, unless the Sun has just put it right.",
                14, DayUi.INK, false), ui.gap(6));
        below.addView(why, ui.gap(14));
        showVerdict();
    }

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        updateSun();
        main.removeCallbacks(minute);
        main.postDelayed(minute, 60_000L);
        fillCards();
        Sensor rv = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (rv != null) sensors.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME);
        else status.setText("This phone has no rotation sensor: the rays can't be put on the sky.");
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
        else status.setText("The Sunbeam Finder needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(minute);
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
        showVerdict();
    }

    /** The Sun now, and the words about it; a verdict is judged again (the Sun has moved). */
    void updateSun() {
        long t = System.currentTimeMillis();
        if (place == null) {
            sun = null;
            sunLine.setText("Where you are isn't known yet: allow the location on the Photos tab, then come back.");
            return;
        }
        double[] s = Astro.sunEnu(t, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        sun = s;
        sunLine.setText(sunWords(Astro.altitude(s) / Astro.DEG, Astro.azimuth(s) / Astro.DEG));
        if (!traced.isEmpty()) judge();
    }

    /** Where to look for sunbeams with the Sun this high, in this direction (no numbers: finding it is the game). */
    static String sunWords(double alt, double az) {
        String way = DayGuide.way(az), opp = DayGuide.way(az + 180);
        if (alt < -6) return "The Sun is too far below the horizon for sunbeams now: come back in the daytime, or just after sunset.";
        if (alt < Sunbeams.SET_DEG) {
            return "The Sun has set in the " + way + ": look for rays fanning up from below the horizon there, and for faint ones meeting "
                    + "again in the " + opp + ".";
        }
        if (alt < 25) {
            return "The Sun is low in the " + way + ": rays show best when it's behind a cloud with gaps. Look for them toward the Sun, and "
                    + "right across the sky in the " + opp + ".";
        }
        return "The Sun is high in the " + way + ": look for rays when it slips behind a cloud with gaps.";
    }

    // ------------------------------------------------------------------------------------------------
    // where the phone points, and the Sun lock

    private final float[] rm = new float[9];

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rm, e.values);
        boolean first = viewToEnu == null;
        viewToEnu = SkyWindow.viewToEnu(SkyWindow.deviceToEnu(rm, decl));
        if (first) showVerdict();
        rays.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}

    /** The screen's camera as the compass and tilt have it (no correction), or null until the sensor reads. */
    SkyWindow.View rawView(int w, int h) {
        double[] v = viewToEnu;
        if (v == null || w <= 0 || h <= 0) return null;
        double f = (h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        return new SkyWindow.View(w, h, f, v);
    }

    /** The compass's correction from a Sun lock in the last 10 minutes (a turn about the vertical), or null. */
    static double[] correction() {
        double fx = CompassFix.get();
        return Double.isNaN(fx) ? null : SunLock.turn(fx);
    }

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
    public void onProblem(final String why) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) status.setText(why);
            }
        });
    }

    /** The Sun lock, on the checker's thread: the burnt-white Sun in the picture against where the compass puts it. */
    void check(HaloCamera.Frame f) {
        double[] s = sun, v0 = viewToEnu;
        if (s == null || v0 == null || f == null) return;
        double[] blob = HaloFinder.sunBlob(f.argb, f.w, f.h);
        if (blob == null) return;
        double fp = (f.h / 2.0) / Math.tan(Math.toRadians(fovLong / 2));
        SkyWindow.View raw = new SkyWindow.View(f.w, f.h, fp, v0);
        StarLock.Fix sf = SunLock.fix(raw.enuAt(blob[0], blob[1]), s, System.currentTimeMillis());
        if (sf == null) return;
        double heading;
        synchronized (this) {
            fix = lockedHere ? HaloActivity.blend(fix, sf.C, 0.35) : sf.C;
            lockedHere = true;
            heading = StarLock.headingOf(fix);
        }
        CompassFix.set(heading, "the Sun");
        main.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                if (!traced.isEmpty()) judge();
                else showVerdict();
            }
        });
    }

    // ------------------------------------------------------------------------------------------------
    // the rays and the verdict

    /** A swipe from (x0, y0) to (x1, y1) on the live picture (px), each end on the sky as the phone pointed then. */
    void swiped(float x0, float y0, SkyWindow.View v0, float x1, float y1, SkyWindow.View v1) {
        float d = getResources().getDisplayMetrics().density;
        if (Math.hypot(x1 - x0, y1 - y0) < com.brandon.nightsky.processing.MeteorWatch.MIN_SWIPE_DP * d) return; // a tap, not a ray
        if (v0 == null || v1 == null) {
            status.setText("Waiting for the phone's compass and tilt…");
            return;
        }
        double[] a = v0.enuAt(x0, y0), b = v1.enuAt(x1, y1);
        if (!Sunbeams.longEnough(a, b)) {
            status.setText("That ray is too short on the sky: trace a longer piece of it.");
            return;
        }
        traced.add(new Sunbeams.Ray(a, b));
        judge();
    }

    /** The rays against the Sun now (the compass put right if a Sun lock is recent); the cards when the Sun is found. */
    void judge() {
        double[] s = sun;
        double[] c = correction();
        boolean locked = c != null;
        judgedWith = locked ? c : Rot.identity();
        if (s == null || traced.isEmpty()) {
            verdict = null;
        } else {
            List<Sunbeams.Ray> rs = new ArrayList<Sunbeams.Ray>();
            for (Sunbeams.Ray r : traced) rs.add(new Sunbeams.Ray(Rot.mulVec(judgedWith, r.a), Rot.mulVec(judgedWith, r.b)));
            verdict = Sunbeams.judge(rs, s, locked);
        }
        showVerdict();
        rays.invalidate();
        Sunbeams.Verdict v = verdict;
        if (v != null && v.ok() && v.found) catches(v);
    }

    /** The verdict's words, the buttons, the line on the picture. */
    void showVerdict() {
        int n = traced.size();
        Sunbeams.Verdict v = verdict;
        undoBtn.setEnabled(n > 0);
        clearBtn.setEnabled(n > 0);
        String by = CompassFix.by();
        lockLine.setText(by.isEmpty() ? "No Sun lock in the last 10 minutes: the rays are checked on their height, which the phone's tilt "
                + "gets right." : String.format(Locale.US, "Sun lock: the compass was put right by %s (%.0f° off), so the whole place "
                + "where the rays meet is checked.", by, Math.abs(CompassFix.get())));
        if (camera == null && n == 0) return;
        if (viewToEnu == null) {
            status.setText("Waiting for the phone's compass and tilt…");
        } else if (n == 0) {
            status.setText("Swipe along a ray with your finger.");
        } else if (n < Sunbeams.MIN_RAYS) {
            status.setText(n + (n == 1 ? " ray" : " rays") + ": " + (Sunbeams.MIN_RAYS - n) + " more.");
        } else {
            status.setText(n + " rays. Trace more to make it surer, or Snap.");
        }
        if (sun == null) {
            verdictLine.setText(n == 0 ? "" : "Where you are isn't known, so the Sun can't be worked out.");
            verdictLine.setTextColor(DayUi.INK);
        } else if (n == 0 || v == null) {
            verdictLine.setText("Trace three rays and find out where they meet.");
            verdictLine.setTextColor(DayUi.INK);
        } else if (!v.ok()) {
            verdictLine.setText(v.refusal);
            verdictLine.setTextColor(n < Sunbeams.MIN_RAYS ? DayUi.INK : DayUi.RED);
        } else {
            verdictLine.setText(v.words);
            verdictLine.setTextColor(v.found ? DayUi.GREEN : DayUi.INK);
        }
    }

    /** The cards a found Sun (or its opposite) earns, caught off the main thread with the picture and its rays. */
    private void catches(final Sunbeams.Verdict v) {
        final Context app = getApplicationContext();
        final Bitmap snap = picture(Hunt.SNAP, Hunt.SNAP * 4 / 3, false);
        final String note = Sunbeams.note(v);
        new Thread(new Runnable() {
            @Override
            public void run() {
                SkyHunt h = Hunt.load(app);
                SkyHunt.Caught other = h.caught.get(Sunbeams.otherEnd(v));
                List<String> ids = Sunbeams.cards(v, QuestBook.now(), other == null ? 0 : other.lastMs);
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    synchronized (caughtNow) {
                        if (!caughtNow.add(id)) continue;
                    }
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap, note); // 3.12 Sunbeams: where the rays met ("Sun found 0.4° off"), for the card's back
                    BothSaw.afterCatch(SunbeamActivity.this, o, snap); // Family Hunt: "Both saw it?" for the other hunters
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
                        if (play != null) HuntSounds.play(SunbeamActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "sunbeam-hunt").start();
    }

    /** The five cards, caught or not. */
    void fillCards() {
        SkyHunt h = Hunt.load(this);
        cardsBox.removeAllViews();
        int got = 0;
        for (String[] k : SkyHunt.SUNBEAM_CARDS) {
            boolean has = h.has(k[0]);
            if (has) got++;
            TextView t = ui.text((has ? "✓ " : "○ ") + k[1] + ": " + k[2] + " (" + k[3] + ")", 14, has ? DayUi.GREEN : DayUi.INK, has);
            cardsBox.addView(t, ui.gap(4));
        }
        cardsHead.setText(got == 0 ? "None caught yet: trace your first sunbeams!" : got == SkyHunt.SUNBEAM_CARDS.length
                ? "All five caught!" : got + " of the five caught.");
    }

    // ------------------------------------------------------------------------------------------------
    // the picture

    /** The live picture ({@code w} x {@code h}, or its own size for 0) with the rays on it (and the caption), or null. */
    Bitmap picture(int w, int h, boolean caption) {
        if (!texture.isAvailable()) return null;
        try {
            Bitmap b = w > 0 ? texture.getBitmap(w, h) : texture.getBitmap();
            if (b == null) return null;
            rays.paint(new Canvas(b), b.getWidth(), b.getHeight(), caption);
            return b;
        } catch (RuntimeException e) {
            // the surface going as the screen closes: no picture rather than a crash
            android.util.Log.w("NightSky", "sunbeam picture", e);
            return null;
        }
    }

    /** The picture with the rays, where they meet and the Sun marked, saved in Pictures/NightSky. */
    void snap() {
        final Bitmap b = picture(0, 0, true);
        if (b == null) return;
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String what = verdict != null && verdict.ok() ? verdict.words : "the rays traced";
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky Sunbeam Finder: " + what;
                    e.width = b.getWidth();
                    e.height = b.getHeight();
                    final Uri u = MediaSaver.saveJpeg(SunbeamActivity.this, b, "Sunbeams_" + stamp, e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (u != null) prefs.setLastResultUri(u.toString());
                            if (!isFinishing()) ui.toast("Saved in Pictures/NightSky");
                        }
                    });
                } catch (final java.io.IOException | RuntimeException ex) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) ui.toast("Couldn't save it: " + ex.getMessage());
                        }
                    });
                } finally {
                    b.recycle();
                }
            }
        }, "sunbeam-snap").start();
    }

    /** "Rays meet 3.4° below the horizon · the Sun 3.1° below it · found!", for a saved picture. */
    static String caption(Sunbeams.Verdict v) {
        if (v == null || v.r == null) return "";
        if (!v.ok()) return v.refusal;
        double h = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, v.r[2]))));
        String meet = String.format(Locale.US, "Rays meet %.1f° %s the horizon", Math.abs(h), h < 0 ? "below" : "above");
        String sunAt = String.format(Locale.US, "%s %.1f° %s", v.anti ? "opposite the Sun" : "the Sun", Math.abs(v.targetAltDeg),
                v.targetAltDeg < 0 ? "below" : "up");
        return meet + " · " + sunAt + (v.found ? " · found!" : "");
    }

    /** The rays on the live picture (and on a saved one): traced, dashed on beyond their ends, where they meet, the Sun. */
    final class Rays extends View {
        final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), live = new Paint(Paint.ANTI_ALIAS_FLAG),
                ring = new Paint(Paint.ANTI_ALIAS_FLAG), word = new Paint(Paint.ANTI_ALIAS_FLAG), horizon = new Paint(Paint.ANTI_ALIAS_FLAG);
        final double[] p = new double[2];
        float x0, y0, x1, y1;
        boolean tracing;
        SkyWindow.View downView;

        Rays(Context c) {
            super(c);
            solid.setStyle(Paint.Style.STROKE);
            solid.setStrokeCap(Paint.Cap.ROUND);
            dash.setStyle(Paint.Style.STROKE);
            live.setStyle(Paint.Style.STROKE);
            live.setStrokeCap(Paint.Cap.ROUND);
            ring.setStyle(Paint.Style.STROKE);
            horizon.setStyle(Paint.Style.STROKE);
            word.setFakeBoldText(true);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // the page doesn't scroll while a ray is traced
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    x0 = x1 = e.getX();
                    y0 = y1 = e.getY();
                    downView = rawView(getWidth(), getHeight());
                    tracing = true;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!tracing) return false;
                    x1 = e.getX();
                    y1 = e.getY();
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!tracing) return false;
                    tracing = false;
                    x1 = e.getX();
                    y1 = e.getY();
                    swiped(x0, y0, downView, x1, y1, rawView(getWidth(), getHeight()));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    tracing = false;
                    invalidate();
                    return true;
                default:
                    return tracing;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            paint(c, getWidth(), getHeight(), false);
            if (tracing) {
                float d = getResources().getDisplayMetrics().density;
                live.setColor(0xFFFFFFFF);
                live.setStrokeWidth(3 * d);
                live.setShadowLayer(2 * d, 0, 0, 0x99000000);
                c.drawLine(x0, y0, x1, y1, live);
            }
        }

        /** Everything on a canvas {@code w} x {@code h} (the screen's, or a saved picture's: then with a caption). */
        void paint(Canvas c, int w, int h, boolean caption) {
            float d = getResources().getDisplayMetrics().density * Math.max(1f, w / (float) Math.max(1, getWidth()));
            SkyWindow.View v = rawView(w, h);
            if (v == null) return;
            // the horizon, where the heights are measured from
            List<double[]> hz = new ArrayList<double[]>();
            for (int az = 0; az <= 360; az += 2) hz.add(new double[]{Math.sin(Math.toRadians(az)), Math.cos(Math.toRadians(az)), 0});
            horizon.setColor(0x99FFFFFF);
            horizon.setStrokeWidth(1.5f * d);
            horizon.setPathEffect(new DashPathEffect(new float[]{3 * d, 5 * d}, 0));
            // a soft dark edge on every line, so they show on a white cloud as well as a blue sky
            horizon.setShadowLayer(1.5f * d, 0, 0, 0x80000000);
            solid.setShadowLayer(2 * d, 0, 0, 0x99000000);
            dash.setShadowLayer(1.5f * d, 0, 0, 0x80000000);
            ring.setShadowLayer(2 * d, 0, 0, 0x99000000);
            curve(c, v, hz, horizon);
            // the rays: solid where traced, dashed on beyond their ends
            solid.setColor(0xFFFFE082);
            solid.setStrokeWidth(3.5f * d);
            dash.setColor(0xCCFFE082);
            dash.setStrokeWidth(1.8f * d);
            dash.setPathEffect(new DashPathEffect(new float[]{8 * d, 7 * d}, 0));
            for (Sunbeams.Ray r : new ArrayList<Sunbeams.Ray>(traced)) {
                double len = r.lengthDeg();
                curve(c, v, Sunbeams.along(r, -150, 0, 1), dash);
                curve(c, v, Sunbeams.along(r, len, len + 150, 1), dash);
                curve(c, v, Sunbeams.along(r, 0, len, 0.5), solid);
            }
            Sunbeams.Verdict vd = verdict;
            double[] back = Rot.transpose(judgedWith);
            if (vd != null && vd.r != null && vd.sun != null) {
                // the Sun and the point opposite it, where the corrected compass puts them on this picture
                double[] s = Rot.mulVec(back, vd.sun), o = {-s[0], -s[1], -s[2]};
                mark(c, v, s, 0xFFFFB300, vd.sunAltDeg < 0 ? "Sun (below the horizon)" : "Sun", w, d);
                mark(c, v, o, 0xFF80DEEA, "opposite the Sun", w, d);
                if (vd.target != null) {
                    // where the rays meet: a white cross in a ring
                    if (v.project(Rot.mulVec(back, vd.r), p) && v.onScreen(p[0], p[1], 0)) {
                        float x = (float) p[0], y = (float) p[1];
                        ring.setColor(vd.found ? 0xFF69F0AE : 0xFFFFFFFF);
                        ring.setStrokeWidth(2.5f * d);
                        c.drawCircle(x, y, 9 * d, ring);
                        c.drawLine(x - 15 * d, y, x + 15 * d, y, ring);
                        c.drawLine(x, y - 15 * d, x, y + 15 * d, ring);
                        word.setColor(ring.getColor());
                        word.setTextSize(13 * d);
                        word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
                        String t = vd.found ? "your rays meet: found!" : "your rays meet";
                        c.drawText(t, CanvasPainter.beside(word, t, x, 18 * d, w, 4 * d), y - 12 * d, word);
                    }
                }
            }
            if (caption) {
                word.setColor(Color.WHITE);
                word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
                word.setTextSize(16 * d);
                String t = "Sunbeam Finder · " + new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date());
                CanvasPainter.fit(word, t, w - 24 * d);
                c.drawText(t, 12 * d, h - 14 * d, word);
                String sub = caption(vd);
                if (!sub.isEmpty()) {
                    word.setTextSize(14 * d);
                    CanvasPainter.fit(word, sub, w - 24 * d);
                    c.drawText(sub, 12 * d, h - 38 * d, word);
                }
            }
        }

        /** A ringed point on the sky with its name beside it, when it's on the picture. */
        void mark(Canvas c, SkyWindow.View v, double[] e, int colour, String name, int w, float d) {
            if (!v.project(e, p) || !v.onScreen(p[0], p[1], 0)) return;
            float x = (float) p[0], y = (float) p[1];
            ring.setColor(colour);
            ring.setStrokeWidth(2 * d);
            c.drawCircle(x, y, 14 * d, ring);
            word.setColor(colour);
            word.setTextSize(13 * d);
            word.setShadowLayer(3 * d, 0, 0, Color.BLACK);
            c.drawText(name, CanvasPainter.beside(word, name, x, 18 * d, w, 4 * d), y + 5 * d, word);
        }

        /** Points on the sky joined on the picture, the pen lifted where they leave it or go behind the camera. */
        void curve(Canvas c, SkyWindow.View v, List<double[]> pts, Paint pp) {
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
            c.drawPath(path, pp);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab's card

    /** The Day tab's card (3.12): what it's for, a line ({@link #fillCard}) and the button that opens the Finder. */
    static LinearLayout dayCard(final Activity a, DayUi ui) {
        LinearLayout card = ui.card();
        card.addView(ui.kicker("SUNBEAMS", DayUi.ORANGE));
        card.addView(ui.text("Rays in the sky? Trace them and find the Sun", 21, DayUi.INK, true), ui.gap(4));
        card.addView(ui.text("Sunbeams are parallel, but they look as if they fan out from the Sun. Trace three on the wide camera's "
                + "picture and see where they meet: on the Sun hiding behind a cloud, below the horizon after sunset, or exactly opposite "
                + "it.", 14, DayUi.SUB, false), ui.gap(4));
        TextView line = ui.text("", 15, DayUi.INK, false);
        line.setTag("sunbeams:line");
        card.addView(line, ui.gap(8));
        Button open = ui.button("Open the Sunbeam Finder", true);
        open.setTag("day:sunbeams");
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, SunbeamActivity.class));
            }
        });
        card.addView(open, ui.gap(10));
        return card;
    }

    /** The card's line now: where to look, and the cards caught. */
    static void fillCard(View card, Context c, Locator.Place p, long now) {
        TextView t = card.findViewWithTag("sunbeams:line");
        if (t != null) t.setText(dayWords(c, p, now));
    }

    static String dayWords(Context c, Locator.Place p, long now) {
        SkyHunt h = Hunt.load(c);
        int got = 0;
        for (String[] k : SkyHunt.SUNBEAM_CARDS) if (h.has(k[0])) got++;
        String cards = got == 0 ? "No sunbeams traced yet." : String.format(Locale.US, "%d of the Sunbeam Finder's %d cards caught.", got,
                SkyHunt.SUNBEAM_CARDS.length);
        if (p == null) return cards;
        double[] s = Astro.sunEnu(now, p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG);
        return sunWords(Astro.altitude(s) / Astro.DEG, Astro.azimuth(s) / Astro.DEG) + "\n" + cards;
    }
}
