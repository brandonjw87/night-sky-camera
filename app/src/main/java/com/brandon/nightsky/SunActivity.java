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
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SolarRegions;
import com.brandon.nightsky.processing.SunDiary;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunLook;
import com.brandon.nightsky.processing.SunSpots;
import com.brandon.nightsky.processing.TransitFinder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sunshot (3.7): sunspots on the Pixel's 5x telephoto, through a solar filter taped over the camera bar. The rules
 * come first (and the camera stays shut until they're agreed to); the camera starts at its shortest exposure, so a
 * missing or torn filter shows at once and stops it ({@link MoonCamera#TOO_BRIGHT}). Shoot the Sun takes 150 RAW
 * frames in five seconds, hand-held, stacked as the Moonshot's are ({@link MoonStack}); the spots are found on the
 * stack ({@link SunSpots}), counted as Wolf counted, matched to NOAA's numbered regions for today
 * ({@link SolarReport}) and labelled on the photo with the Earth drawn to scale ({@link SunLook}); the day goes in the
 * sunspot diary ({@link SunDiary}). The space stations' crossings of the Sun near here are listed, and Catch it shoots
 * one by itself.
 */
public final class SunActivity extends Activity implements MoonCamera.Listener {
    private static final int REQ_CAMERA = 37;
    /** Frames for a crossing: nine seconds, from four before it. */
    static final int TRANSIT_FRAMES = 270;
    static final long TRANSIT_LEAD_MS = 4000;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    MoonCamera camera;
    private TextureView texture;
    private Overlay overlay;
    private ImageView closeUp;
    private TextView status, details, sunLine, storyText, diaryText, transitBody;
    Button shutter, refocus, agree;
    private ScrollView scroll;
    LinearLayout safetyBox, cameraBox, resultBox, warnBox;
    private LinearLayout transitBox, diaryBox;
    /** The Sun's spin (3.11): its box under the diary, and the last stack's spin frame's file ("" if none). */
    private LinearLayout spinBox;
    private volatile String spinFile = "";
    private ProgressBar bar;
    private TextView barText;
    private ZoomImageView photo;
    private MoonCamera.Live live;
    private volatile Thread job;
    private volatile boolean jobCancelled;
    /** The rules agreed to on this visit: the camera may open. */
    boolean agreed;
    private boolean askedFix;
    private MediaActionSound clicks;

    // the result
    MoonStack.Result result;
    SunGeo.View view;
    SunSpots.Result spots;
    private MoonLook.Picture base;
    private Bitmap shown;
    private boolean labelsOn = true;
    private Uri savedPlain, savedLabelled;
    private String crossingLabel = "";
    long shotMs;

    // the space stations over the Sun
    private List<TransitFinder.Transit> transits;
    private TransitFinder.Transit armed;
    private Button catchIt;
    private boolean firedArmed, transitShot;
    private long beepedAt = -1;
    private String countdownWords;
    private final Runnable tickTransit = new Runnable() {
        @Override
        public void run() {
            tick();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        clicks = new MediaActionSound();
        clicks.load(MediaActionSound.SHUTTER_CLICK);
        clicks.load(MediaActionSound.STOP_VIDEO_RECORDING);
        clicks.load(MediaActionSound.FOCUS_COMPLETE);
        clicks.load(MediaActionSound.START_VIDEO_RECORDING);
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
        scroll = sv;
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
        TextView title = ui.text("SUNSHOT", 28, DayUi.ORANGE, true);
        title.setLetterSpacing(0.15f);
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
        sunLine = ui.text("", 15, DayUi.INK, false);
        col.addView(sunLine, ui.gap(4));

        // a stopped camera: the big warning
        warnBox = ui.card(DayUi.RED);
        warnBox.setVisibility(View.GONE);
        col.addView(warnBox, ui.gap(12));

        // the rules, first
        safetyBox = ui.card(DayUi.RED);
        col.addView(safetyBox, ui.gap(12));
        fillSafety();

        // the 5x's picture, the Sun ringed, its close-up in the corner
        cameraBox = ui.column();
        cameraBox.setVisibility(View.GONE);
        col.addView(cameraBox, ui.gap(12));
        // the picture is 4:3 on its side: three wide, four tall. Measured, not set after a layout: the box starts
        // hidden, so a size read from it then is 0 and the preview (and the camera, which waits for it) never comes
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
        overlay = new Overlay(this);
        liveBox.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        closeUp = new ImageView(this);
        closeUp.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(Color.BLACK);
        cb.setStroke(ui.dp(1), DayUi.ORANGE);
        closeUp.setBackground(cb);
        closeUp.setPadding(ui.dp(1), ui.dp(1), ui.dp(1), ui.dp(1));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ui.dp(150), ui.dp(150), Gravity.TOP | Gravity.END);
        cl.setMargins(0, ui.dp(8), ui.dp(8), 0);
        liveBox.addView(closeUp, cl);
        status = ui.text("Opening the telephoto…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        liveBox.addView(status, sl);
        cameraBox.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        details = ui.text("", 12, DayUi.SUB, false);
        cameraBox.addView(details, ui.gap(6));
        shutter = ui.button("Shoot the Sun", true);
        shutter.setTextSize(22);
        shutter.setMinHeight(ui.dp(64));
        shutter.setEnabled(false);
        shutter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera != null) {
                    clicks.play(MediaActionSound.SHUTTER_CLICK);
                    transitShot = false;
                    camera.glowWant = 0;
                    camera.shoot(MoonCamera.BURST);
                }
            }
        });
        cameraBox.addView(shutter, ui.gap(12));
        cameraBox.addView(ui.text("Aim by the phone's shadow: it's smallest when the phone points straight at the Sun. Hold steady with both "
                + "hands: it takes 150 pictures in five seconds and keeps the sharpest.", 13, DayUi.SUB, false), ui.gap(6));
        refocus = ui.button("Focus again", false);
        refocus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera != null) camera.refocus();
            }
        });
        cameraBox.addView(refocus, ui.gap(8));

        // the stacking, then the photo
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(DayUi.ORANGE));
        bar.setVisibility(View.GONE);
        col.addView(bar, ui.gap(14));
        barText = ui.text("", 14, DayUi.INK, false);
        barText.setVisibility(View.GONE);
        col.addView(barText, ui.gap(4));
        resultBox = ui.column();
        resultBox.setVisibility(View.GONE);
        col.addView(resultBox, ui.gap(14));

        // the diary
        diaryBox = ui.card();
        col.addView(diaryBox, ui.gap(16));
        fillDiary(null);

        // the Sun's spin (3.11): how fast the diary says the Sun turns, and the way in to its screen
        spinBox = ui.card();
        col.addView(spinBox, ui.gap(16));
        SunSpinActivity.box(this, ui, spinBox, prefs.sunDiary());

        // the space stations crossing the Sun
        transitBox = ui.card();
        col.addView(transitBox, ui.gap(16));

        // what sunspots are
        LinearLayout about = ui.card();
        about.addView(ui.kicker("WHAT YOU'RE LOOKING AT", DayUi.ORANGE));
        about.addView(ui.text("Sunspots are places where the Sun's magnetism is so strong it holds back the heat rising from inside, so they're "
                + "about 1,500 °C cooler than the 5,500 °C around them. They're still brighter than a welding arc: they only look dark next to the "
                + "rest. Big ones are wider than the Earth and last for weeks, carried across the disk as the Sun turns, once in about 27 days.\n\n"
                + "Their number rises and falls every 11 years. The last peak, the solar maximum, came in late 2024, so there are still plenty: "
                + "fewer each year now, until the minimum around 2030. Galileo drew them in 1612, and astronomers have counted them every day "
                + "since 1848, the way this screen does: ten for each group, one for each spot.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(about, ui.gap(16));
        updateSunLine();
    }

    /** The rules: the long version the first three times, then the short one; the camera opens only after the button. */
    private void fillSafety() {
        safetyBox.removeAllViews();
        safetyBox.addView(ui.kicker("SAFETY FIRST", DayUi.RED));
        boolean full = prefs.sunSafetyAgreed() < 3;
        if (full) {
            safetyBox.addView(ui.text("The Sun can blind you in seconds, and the 5x camera concentrates its light like a magnifying glass.", 16,
                    DayUi.INK, true), ui.gap(6));
            String[] rules = {
                    "Never look at the Sun, not even for a moment, and not through sunglasses. Look only at the phone's screen.",
                    "Cover the WHOLE camera bar with solar filter film: real eclipse-glasses film (ISO 12312-2) or Baader AstroSolar, taped on "
                            + "all round so no gap shows and the wind can't lift it. All the lenses: the phone can switch lenses by itself.",
                    "Kids: only with a grown-up, every time.",
                    "If the Sun ever comes through too bright, the app stops the camera by itself. Then check the filter for holes and gaps.",
            };
            for (int i = 0; i < rules.length; i++) safetyBox.addView(ui.text((i + 1) + ". " + rules[i], 15, DayUi.INK, false), ui.gap(6));
        } else {
            safetyBox.addView(ui.text("Solar filter taped over the whole camera bar? Never look at the Sun itself, and kids only with a grown-up.", 15,
                    DayUi.INK, false), ui.gap(6));
        }
        agree = ui.button("My solar filter is on", true);
        agree.setTag("sun:agree");
        agree.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                agreed = true;
                prefs.agreeSunSafety();
                safetyBox.setVisibility(View.GONE);
                warnBox.setVisibility(View.GONE);
                cameraBox.setVisibility(View.VISIBLE);
                startWithPermission();
            }
        });
        safetyBox.addView(agree, ui.gap(12));
    }

    private void updateSunLine() {
        if (place == null) {
            sunLine.setText("Where you are isn't known yet: the photo is still made, with north at the top and no NOAA labels.");
            return;
        }
        SunGeo.View v = SunGeo.view(System.currentTimeMillis(), place.latDeg, place.lonDeg);
        if (v.alt < 0) sunLine.setText("The Sun is down. Come back when it's up!");
        else sunLine.setText(String.format(Locale.US, "The Sun is %.0f° up in the %s, %.1f arcminutes across: almost exactly the Moon's size, which is why the Moon can just cover it in an eclipse.", v.alt,
                com.brandon.nightsky.processing.DayGuide.way(v.az), v.radius * 120));
    }

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        updateSunLine();
        showTransits();
        if (agreed && !(camera != null && camera.tooBright)) startWithPermission();
        freshPlace();
    }

    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    private void startWithPermission() {
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (!cam) {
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
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else say("The Sunshot needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing()) return;
                place = p;
                updateSunLine();
                if (camera != null) camera.setSun(SunGeo.view(System.currentTimeMillis(), p.latDeg, p.lonDeg));
            }
        });
    }

    private void startCamera() {
        if (camera != null || !agreed) return;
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
        if (camera != null || isFinishing() || !agreed) return;
        camera = new MoonCamera(this, this, MoonCamera.SUN);
        if (place != null) camera.setSun(SunGeo.view(System.currentTimeMillis(), place.latDeg, place.lonDeg));
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            say(why);
        }
    }

    private void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        shutter.setEnabled(false);
    }

    private void say(String w) {
        status.setText(w);
    }

    @Override
    protected void onPause() {
        super.onPause();
        closeCamera();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        jobCancelled = true;
        main.removeCallbacks(tickTransit);
        clicks.release();
    }

    @Override
    public void onLive(MoonCamera.Live l) {
        live = l;
        String w = l.stage == MoonCamera.Stage.SHOOTING ? String.format(Locale.US, "Shooting: %d of %d, hold steady", l.got, l.want) : l.words;
        if (armed != null && !firedArmed && countdownWords != null) w = countdownWords + (l.stage == MoonCamera.Stage.READY ? "" : "\n" + l.words);
        say(w);
        details.setText(l.lens + (l.exposure.isEmpty() ? "" : " · " + l.exposure) + (l.focus.isEmpty() ? "" : " · " + l.focus)
                + (l.fps > 0 ? String.format(Locale.US, " · %.0f frames a second", l.fps) : ""));
        shutter.setEnabled(l.stage == MoonCamera.Stage.READY && job == null);
        shutter.setText(l.stage == MoonCamera.Stage.SHOOTING ? String.format(Locale.US, "Shooting %d of %d", l.got, l.want) : "Shoot the Sun");
        refocus.setEnabled(l.stage == MoonCamera.Stage.READY);
        Bitmap b = MoonCamera.bitmap(l);
        if (b != null) closeUp.setImageBitmap(b);
        overlay.invalidate();
    }

    @Override
    public void onProblem(String why) {
        if (why.startsWith(MoonCamera.TOO_BRIGHT)) {
            // the bare Sun: the camera shut, the rules again before it opens
            closeCamera();
            agreed = false;
            cameraBox.setVisibility(View.GONE);
            warnBox.removeAllViews();
            warnBox.addView(ui.kicker("CAMERA STOPPED", DayUi.RED));
            warnBox.addView(ui.text(why.substring(MoonCamera.TOO_BRIGHT.length()), 17, DayUi.INK, true), ui.gap(6));
            warnBox.addView(ui.text("Check the filter against a bright lamp: any pinhole of light means a new one.", 14, DayUi.SUB, false), ui.gap(6));
            warnBox.setVisibility(View.VISIBLE);
            fillSafety();
            safetyBox.setVisibility(View.VISIBLE);
            warnBox.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT);
            if (scroll != null) scroll.smoothScrollTo(0, 0);
            return;
        }
        say(why);
        shutter.setEnabled(false);
    }

    @Override
    public void onBurst(final MoonCamera.Burst b) {
        clicks.play(MediaActionSound.STOP_VIDEO_RECORDING);
        TransitFinder.Transit shotFor = null;
        if (transitShot && armed != null) {
            if (catchIt != null) catchIt.setText("Caught " + armed.name + "'s crossing: stacking");
            shotFor = armed;
            armed = null;
        }
        if (b.frames.size() < 12) {
            say("The Sun slipped out of the picture: only " + b.frames.size() + " frames. Try again, braced against something.");
            return;
        }
        stack(b, shotFor);
    }

    /** The Sun ringed on the telephoto's picture (the frame turned as the screen shows it). */
    private final class Overlay extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

        Overlay(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(DayUi.ORANGE);
            ring.setStrokeWidth(ui.dp(2));
        }

        @Override
        protected void onDraw(Canvas c) {
            MoonCamera.Live l = live;
            if (l == null || l.spot == null || !l.spot.ok || l.frameW <= 0 || l.stage == MoonCamera.Stage.SEARCHING) return;
            int so = camera != null && camera.spec != null ? camera.spec.sensorOrientation : 90;
            double nx = l.spot.x / l.frameW, ny = l.spot.y / l.frameH, vx, vy;
            switch (((so % 360) + 360) % 360) {
                case 90: vx = 1 - ny; vy = nx; break;
                case 180: vx = 1 - nx; vy = 1 - ny; break;
                case 270: vx = ny; vy = 1 - nx; break;
                default: vx = nx; vy = ny; break;
            }
            float r = (float) Math.max(ui.dp(14), l.spot.r / Math.max(l.frameW, l.frameH) * getHeight() * 1.3);
            c.drawCircle((float) (vx * getWidth()), (float) (vy * getHeight()), r, ring);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the stack and the spots

    private void stack(final MoonCamera.Burst b, final TransitFinder.Transit due) {
        if (job != null) return;
        shutter.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        barText.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        barText.setText("Stacking " + b.frames.size() + " frames…");
        jobCancelled = false;
        final long t = b.startMs;
        final Locator.Place pl = place;
        final Context app = getApplicationContext();
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                MoonStack.Result r = null;
                SunGeo.View v = null;
                SunSpots.Result sp = null;
                MoonLook.Picture p = null;
                try {
                    v = SunGeo.view(t, pl != null ? pl.latDeg : 0, pl != null ? pl.lonDeg : 0);
                    MoonStack.Options o = new MoonStack.Options();
                    o.expectedRadius = b.rExp;
                    o.transit = true;
                    if (due != null) {
                        o.crossDueS = (Transits.when(due) - t) / 1000.0;
                        if (due.durationS > 0) o.crossSpeed = 2 / due.durationS;
                    }
                    // the sky's up at the top where it is known; else north up, as astronomers have it
                    o.outUpPa = pl != null ? v.q : 0;
                    if (pl == null) for (MoonStack.Frame f : b.frames) f.upPa = Double.NaN;
                    r = MoonStack.stack(b.frames, b.spec, o, progress(0, 0.85f));
                    android.util.Log.i("NightSky", r != null ? r.log : "sun stack: nothing");
                    if (r == null || r.r == null) fail = "No Sun in the frames: point the phone at it and try again.";
                    else {
                        post(0.88f, "Finding the sunspots");
                        SolarRegions.Report rep = pl != null ? SolarReport.get(app) : null;
                        float[] L = new float[r.w * r.h];
                        for (int k = 0; k < L.length; k++) L[k] = 0.2126f * r.r[k] + 0.7152f * r.g[k] + 0.0722f * r.b[k];
                        sp = SunSpots.find(L, r.w, r.h, r.cx, r.cy, r.radius, pl != null ? v : null, r.upPa, rep, t);
                        android.util.Log.i("NightSky", "sunspots: " + sp.words() + String.format(Locale.US, " (turn %.1f, %d matched, noise %.3f)",
                                sp.turnDeg, sp.matched, sp.noise));
                        // the Sun's spin (3.11): the day's spin frame (north up, the same size every day) for its movie
                        spinFile = pl != null ? SunSpinActivity.saveFrame(app, L, r.w, r.h, sp, v, t) : "";
                        post(0.95f, "Finishing the photo");
                        p = SunLook.enlarge(r);
                    }
                } catch (CancelledException e) {
                    fail = "";
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "sun stack", e);
                    fail = "The stack went wrong: " + e;
                }
                final String f = fail;
                final MoonStack.Result rr = r;
                final SunGeo.View vv = v;
                final SunSpots.Result ss = sp;
                final MoonLook.Picture pp = p;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        job = null;
                        bar.setVisibility(View.GONE);
                        barText.setVisibility(View.GONE);
                        if (isFinishing()) return;
                        if (f != null) {
                            if (!f.isEmpty()) say(f);
                            return;
                        }
                        shown(rr, vv, ss, pp, b, due);
                    }
                });
            }
        }, "sunshot-stack");
        job = th;
        th.start();
    }

    private void post(final float at, final String words) {
        main.post(new Runnable() {
            @Override
            public void run() {
                bar.setProgress(Math.round(at * 1000));
                barText.setText(words + "…");
            }
        });
    }

    private Progress progress(final float from, final float to) {
        return new Progress() {
            @Override
            public void update(final String stage, final float fraction) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        bar.setProgress(Math.round((from + (to - from) * fraction) * 1000));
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

    /** The photo is made: shown, saved twice (plain and labelled), put in the diary, and its Sky Hunt cards caught. */
    void shown(MoonStack.Result r, SunGeo.View v, SunSpots.Result sp, MoonLook.Picture p, MoonCamera.Burst b, TransitFinder.Transit due) {
        result = r;
        view = v;
        spots = sp;
        base = p;
        shotMs = b.startMs;
        crossingLabel = r.crossing == null ? "" : due != null ? (due.norad == TransitFinder.ISS ? "ISS" : "Tiangong") : "Mystery flyer";
        resultBox.removeAllViews();
        resultBox.setVisibility(View.VISIBLE);
        bringIntoView(resultBox);
        if (transitShot) showTransits();
        resultBox.addView(ui.text(r.crossing != null ? "Your Sun, with " + crossingLabel + " crossing it" : "Your Sun", 22, DayUi.INK, true));
        resultBox.addView(ui.text(SunLook.headline(sp), 30, DayUi.ORANGE, true), ui.gap(2));
        resultBox.addView(ui.text(String.format(Locale.US, "The %d sharpest of %d frames, lined up and stacked.", r.used, r.total), 13, DayUi.SUB, false), ui.gap(2));
        photo = new ZoomImageView(this);
        photo.setBackgroundColor(Color.BLACK);
        resultBox.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, getResources().getDisplayMetrics().widthPixels - ui.dp(32)));
        LinearLayout row = new LinearLayout(this);
        final Button on = ui.chip("Labels", true), off = ui.chip("No labels", false);
        row.addView(on, ui.weight());
        row.addView(off, ui.weight());
        resultBox.addView(row, ui.gap(8));
        View.OnClickListener pick = new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                labelsOn = x == on;
                ui.chipStyle(on, labelsOn);
                ui.chipStyle(off, !labelsOn);
                redraw();
            }
        };
        on.setOnClickListener(pick);
        off.setOnClickListener(pick);
        LinearLayout story = ui.card();
        story.addView(ui.kicker("WHAT'S ON IT", DayUi.ORANGE));
        StringBuilder sb = new StringBuilder();
        for (String s : SunLook.story(sp, b.startMs, TimeZone.getDefault())) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(s);
        }
        if (r.crossing != null) {
            sb.append("\n\n").append(String.format(Locale.US, "%s crossed the Sun in %.2f seconds and was caught %d times: every silhouette is on "
                    + "the photo.", crossingLabel.equals("Mystery flyer") ? "Something" : crossingLabel, r.crossing.lastS - r.crossing.firstS,
                    r.crossing.frames.length));
        }
        storyText = ui.text(sb.toString(), 14, DayUi.INK, false);
        story.addView(storyText, ui.gap(6));
        resultBox.addView(story, ui.gap(10));
        LinearLayout row3 = new LinearLayout(this);
        Button share = ui.button("Share", true), again = ui.button("Shoot again", false);
        row3.addView(share, ui.weight());
        row3.addView(again, ui.weight());
        resultBox.addView(row3, ui.gap(10));
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Uri u = labelsOn && savedLabelled != null ? savedLabelled : savedPlain;
                if (u == null) return;
                Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Share your Sun"));
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resultBox.setVisibility(View.GONE);
                if (scroll != null) scroll.smoothScrollTo(0, 0);
                if (live != null) onLive(live);
            }
        });
        redraw();
        // the diary: today's line (the latest of the day kept), and what it says about the groups
        TimeZone tz = TimeZone.getDefault();
        List<SunDiary.Entry> diary = SunDiary.fromJson(prefs.sunDiary());
        SunDiary.Entry today = SunDiary.of(sp, place != null ? v : null, b.startMs, tz);
        today.spin = spinFile; // the Sun's spin (3.11)
        SunDiary.add(diary, today);
        prefs.setSunDiary(SunDiary.toJson(diary));
        fillDiary(SunDiary.lines(diary, today, tz));
        SunSpinActivity.box(this, ui, spinBox, prefs.sunDiary()); // the Sun's spin (3.11)
        save(b, today);
        catches(sp, r.crossing != null && due != null);
        if (live != null) onLive(live);
    }

    /** The photo with or without its labels. */
    private void redraw() {
        if (base == null || photo == null) return;
        Bitmap bm = Bitmap.createBitmap(base.w, base.h, Bitmap.Config.ARGB_8888);
        bm.setPixels(base.argb, 0, base.w, 0, 0, base.w, base.h);
        paintOn(bm, labelsOn);
        Bitmap old = shown;
        shown = bm;
        photo.show(bm, true);
        if (old != null && old != bm) old.recycle();
    }

    /** The labels (or not), the crossing's track and the captions on a copy of the photo. */
    private void paintOn(Bitmap bm, boolean labels) {
        CanvasPainter cp = new CanvasPainter(bm);
        float size = 34;
        if (labels) {
            List<SunLook.Label> ls = SunLook.layout(base, result, spots, spots.noaaCount >= 0, cp, size);
            SunLook.paint(cp, base, place != null ? view : null, spots.upPa, ls, SunLook.headline(spots), SunLook.lines(spots), size);
        }
        if (result.crossing != null) MoonLook.track(cp, base, result, crossingLabel, 30);
        MoonLook.captions(cp, base, SunLook.title(shotMs, TimeZone.getDefault()), caption(), 30);
    }

    private String caption() {
        String when = new SimpleDateFormat("h:mm a", Locale.US).format(new Date(shotMs));
        String where = place != null ? String.format(Locale.US, "%.1f°%s, %.1f°%s", Math.abs(place.latDeg), place.latDeg >= 0 ? "N" : "S",
                Math.abs(place.lonDeg), place.lonDeg >= 0 ? "E" : "W") : "";
        return SunLook.caption(result, when, where);
    }

    /** Saves the photo twice in Pictures/NightSky: as it is, and labelled; the labelled one goes in the diary. */
    private void save(final MoonCamera.Burst b, final SunDiary.Entry entry) {
        savedPlain = savedLabelled = null;
        final MoonLook.Picture p = base;
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(b.startMs));
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Bitmap plain = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
                    plain.setPixels(p.argb, 0, p.w, 0, 0, p.w, p.h);
                    paintOn(plain, false);
                    final Uri u1 = MediaSaver.saveJpeg(SunActivity.this, plain, "Sunshot_" + stamp, exif(b, p));
                    plain.recycle();
                    Bitmap lab = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
                    lab.setPixels(p.argb, 0, p.w, 0, 0, p.w, p.h);
                    paintOn(lab, true);
                    final Uri u2 = MediaSaver.saveJpeg(SunActivity.this, lab, "Sunshot_" + stamp + "_spots", exif(b, p));
                    lab.recycle();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            savedPlain = u1;
                            savedLabelled = u2;
                            if (u1 != null) prefs.setLastResultUri(u1.toString());
                            if (u2 != null) {
                                List<SunDiary.Entry> d = SunDiary.fromJson(prefs.sunDiary());
                                for (SunDiary.Entry e : d) if (e.day.equals(entry.day) && e.ms == entry.ms) e.photo = u2.toString();
                                prefs.setSunDiary(SunDiary.toJson(d));
                            }
                            if (!isFinishing()) ui.toast("Saved in Pictures/NightSky: plain, and with the spots labelled");
                        }
                    });
                } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "sunshot save", e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) ui.toast("Couldn't save the photo: " + e.getMessage());
                        }
                    });
                }
            }
        }, "sunshot-save").start();
    }

    private MediaSaver.Exif exif(MoonCamera.Burst b, MoonLook.Picture p) {
        MediaSaver.Exif e = new MediaSaver.Exif();
        e.make = android.os.Build.MANUFACTURER;
        e.model = android.os.Build.MODEL;
        e.description = "Night Sky Sunshot: " + result.used + " of " + result.total + " frames stacked through a solar filter, " + b.lens
                + (spots != null ? ". " + spots.words() : "");
        e.exposureSeconds = b.exposureNs * 1e-9;
        e.iso = b.iso;
        e.fNumber = b.spec.fNumber;
        e.focalLengthMm = b.spec.focalLengthMm;
        e.time = new Date(b.startMs);
        e.width = p.w;
        e.height = p.h;
        return e;
    }

    /** The Sky Hunt cards the photo earns: the Sun, its spots, a giant group, a station across it. Off the main thread. */
    private void catches(final SunSpots.Result sp, final boolean station) {
        final Context app = getApplicationContext();
        final Bitmap snap = shown == null ? null : Bitmap.createScaledBitmap(shown, Hunt.SNAP, Hunt.SNAP, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> ids = new ArrayList<String>();
                ids.add("day:sun");
                if (!sp.groups.isEmpty()) ids.add("day:sunspots");
                SunSpots.Group big = sp.biggest();
                if (big != null && big.earths() >= 10) ids.add("day:giant");
                if (station) ids.add("day:transit");
                ids.addAll(SunSpinActivity.cards(prefs.sunDiary())); // the Sun's spin (3.11): what the diary's turn earns
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap);
                    BothSaw.afterCatch(SunActivity.this, o, snap); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                    if (o == null || !(o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty())) continue;
                    lines.addAll(o.lines());
                    if (best == null || o.points > best.points) best = o;
                }
                if (snap != null) snap.recycle();
                final SkyHunt.Outcome play = best;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || lines.isEmpty()) return;
                        if (play != null) HuntSounds.play(SunActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "sunshot-hunt").start();
    }

    /** The diary's card: the last days' counts as bars, and what today's photo shows about them. */
    private void fillDiary(List<String> lines) {
        diaryBox.removeAllViews();
        diaryBox.addView(ui.kicker("YOUR SUNSPOT DIARY", DayUi.ORANGE));
        List<SunDiary.Entry> d = SunDiary.fromJson(prefs.sunDiary());
        if (d.isEmpty()) {
            diaryBox.addView(ui.text("Each Sunshot goes in here. Shoot the Sun a few days running and watch the spots ride across the disk as the Sun "
                    + "turns; come back in 27 days and the big ones may be back round.", 14, DayUi.INK, false), ui.gap(6));
            return;
        }
        diaryBox.addView(new DiaryChart(this, d), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(110)));
        StringBuilder sb = new StringBuilder();
        if (lines != null) {
            for (String s : lines) {
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(s);
            }
        }
        SimpleDateFormat f = new SimpleDateFormat("EEE MMM d", Locale.US);
        for (int i = 0; i < Math.min(5, d.size()); i++) {
            SunDiary.Entry e = d.get(i);
            if (sb.length() > 0) sb.append(i == 0 ? "\n\n" : "\n");
            sb.append(String.format(Locale.US, "%s: %d (%d %s, %d %s)%s", f.format(new Date(e.ms)), e.count, e.groups, e.groups == 1 ? "group" : "groups",
                    e.spots, e.spots == 1 ? "spot" : "spots", e.noaa >= 0 ? " · NOAA " + e.noaa : ""));
        }
        diaryText = ui.text(sb.toString(), 14, DayUi.INK, false);
        diaryBox.addView(diaryText, ui.gap(6));
    }

    /** The diary's counts over the last 60 days, as bars (today's at the right). */
    static final class DiaryChart extends View {
        private final List<SunDiary.Entry> d;
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), axis = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);

        DiaryChart(Context c, List<SunDiary.Entry> d) {
            super(c);
            this.d = d;
            float dn = c.getResources().getDisplayMetrics().density;
            bar.setColor(DayUi.ORANGE);
            axis.setColor(DayUi.LINE);
            axis.setStrokeWidth(dn);
            text.setColor(DayUi.SUB);
            text.setTextSize(10 * dn);
            setContentDescription("Your sunspot numbers over the last 60 days");
        }

        @Override
        protected void onDraw(Canvas c) {
            float dn = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), base = h - 14 * dn, top = 10 * dn;
            long now = System.currentTimeMillis();
            int max = 50;
            for (SunDiary.Entry e : d) max = Math.max(max, e.count);
            c.drawLine(0, base, w, base, axis);
            float day = w / 61f;
            for (SunDiary.Entry e : d) {
                double ago = (now - e.ms) / 86_400_000.0;
                if (ago > 60 || ago < -1) continue;
                float x = (float) (w - (ago + 0.5) * day);
                float y = base - (base - top) * e.count / (float) max;
                c.drawRect(x - Math.max(1.5f * dn, day * 0.35f), y, x + Math.max(1.5f * dn, day * 0.35f), base, bar);
            }
            c.drawText("60 days ago", 0, h - 2 * dn, text);
            String t = "today";
            c.drawText(t, w - text.measureText(t), h - 2 * dn, text);
            String m = "up to " + max;
            c.drawText(m, 0, top, text);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the space stations over the Sun

    private void showTransits() {
        transitBox.removeAllViews();
        transitBox.addView(ui.kicker("SPACE STATIONS ACROSS THE SUN", DayUi.SKY));
        transitBox.addView(ui.text("The International Space Station takes about a second to cross the Sun, seen from a strip of ground a few km "
                + "wide. Through the filter it's a black dot with solar panels.", 13, DayUi.SUB, false), ui.gap(4));
        transitBody = ui.text("Working out the space stations' paths…", 14, DayUi.INK, false);
        transitBox.addView(transitBody, ui.gap(8));
        catchIt = ui.button("", true);
        catchIt.setVisibility(View.GONE);
        transitBox.addView(catchIt, ui.gap(10));
        // the Plane Transit Hunter (3.11): airliners across the Sun, through the same filter
        Button planes = ui.button("Planes across the Sun", false);
        planes.setTag("sun:planetransit");
        planes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SunActivity.this, PlaneTransitActivity.class).putExtra(PlaneTransitActivity.EXTRA_BODY, "sun"));
            }
        });
        transitBox.addView(planes, ui.gap(8));
        final Locator.Place pl = place;
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder why = new StringBuilder();
                List<TransitFinder.Transit> l = null;
                try {
                    l = Transits.find(SunActivity.this, pl, why, TransitFinder.SUN);
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "sun transits", e);
                    why.append("The crossings couldn't be worked out: ").append(e.getMessage());
                }
                final List<TransitFinder.Transit> ll = l;
                final String w = l != null ? Transits.words(l, TransitFinder.SUN) : why.toString();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        transits = ll;
                        transitBody.setText(w);
                        offerTransit();
                    }
                });
            }
        }, "sunshot-transits").start();
    }

    /** "Catch it" for the next crossing of the Sun seen from here within six hours. */
    private void offerTransit() {
        if (transits == null || transits.isEmpty()) return;
        final TransitFinder.Transit h = Transits.nextHere(transits);
        if (h == null || Transits.when(h) - System.currentTimeMillis() > 6 * 3600_000L) return;
        catchIt.setVisibility(View.VISIBLE);
        final String label = "Catch " + h.name + " at " + new SimpleDateFormat("h:mm:ss a", Locale.US).format(new Date(Transits.when(h)));
        catchIt.setText(label);
        catchIt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (armed == h) {
                    armed = null;
                    catchIt.setText(label);
                    if (live != null) onLive(live);
                    return;
                }
                armed = h;
                firedArmed = false;
                beepedAt = -1;
                catchIt.setText("Waiting for " + h.name + " (tap to stop)");
                tick();
            }
        });
    }

    /** The countdown to the armed crossing: the burst starts {@link #TRANSIT_LEAD_MS} before it. */
    private void tick() {
        main.removeCallbacks(tickTransit);
        TransitFinder.Transit a = armed;
        if (a == null || isFinishing()) return;
        long left = Transits.when(a) - System.currentTimeMillis();
        if (left < -10_000) {
            armed = null;
            catchIt.setVisibility(View.GONE);
            return;
        }
        if (!firedArmed && left <= TRANSIT_LEAD_MS) {
            if (camera != null && camera.stage == MoonCamera.Stage.READY && job == null) {
                firedArmed = true;
                transitShot = true;
                camera.glowWant = 0;
                camera.shoot(TRANSIT_FRAMES);
                clicks.play(MediaActionSound.START_VIDEO_RECORDING);
                catchIt.setText("Shooting " + a.name + "'s crossing…");
            } else if (left < -2000) {
                armed = null;
                catchIt.setText("Missed it: the camera wasn't on the Sun");
                return;
            }
        }
        if (!firedArmed) {
            countdownWords = Transits.capital(a.name) + " crosses the Sun " + Transits.countdown(left) + ". Keep the Sun in the picture: the phone shoots by itself.";
            if (live != null) onLive(live);
            else say(countdownWords);
            long sec = (left + 999) / 1000;
            if (sec <= 10 && sec > 4 && sec != beepedAt) {
                beepedAt = sec;
                clicks.play(MediaActionSound.FOCUS_COMPLETE);
            }
        }
        main.postDelayed(tickTransit, left > 120_000 ? 1000 : 250);
    }

    private void bringIntoView(final View v) {
        v.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                v.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if (scroll != null && v.getVisibility() == View.VISIBLE) scroll.smoothScrollTo(0, Math.max(0, v.getTop() - ui.dp(8)));
            }
        });
    }
}
