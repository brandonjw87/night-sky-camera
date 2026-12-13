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
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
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
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.GifWriter;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.PlaneTransits;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSpots;
import com.brandon.nightsky.processing.TransitCatch;
import com.brandon.nightsky.processing.TransitSilhouette;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Plane Transit Hunter (3.11): airliners across the Moon, and across the Sun through the solar filter. The planes
 * near here are asked of the open plane networks ({@link PlaneData}: the place rounded to a tenth of a degree; a plane
 * due soon is then asked for by its own address every two seconds, {@link PlaneWatch}), and each one's crossing is
 * worked out here on the phone ({@link PlaneTransits}): when, how likely right where you stand, and which way to walk
 * to stand on its line, drawn on a little map. Choose one and the phone counts down, beeps, and shoots a burst on the
 * 5x by itself at the right moment ({@link MoonCamera#shootPlane}); the silhouette is found in the frames
 * ({@link TransitSilhouette}), named ({@link TransitCatch}), and shown as a slow-motion GIF and a strobe picture, with
 * how early it came and how far away its size says it was. The Sun only through the filter, with the Sunshot's rules
 * and its bare-Sun stop; the screen says to watch only the phone; a grown-up comes on any walk to a line.
 */
public final class PlaneTransitActivity extends Activity implements MoonCamera.Listener {
    /** The body to start with: "moon" or "sun" (else whichever is up). */
    static final String EXTRA_BODY = "body";
    private static final int REQ = 41;
    /** The GIF: frames at most, each shown 13 hundredths (four times slower than life), its side; the strobe held at its end. */
    static final int GIF_FRAMES = 105, GIF_CS = 13, GIF_SIDE = 360, GIF_HOLD_CS = 200;
    /** The strobe picture's side (px). */
    static final int STROBE_SIDE = 900;
    /** A plane due within this is asked for by itself (ms). */
    static final long WATCH_MS = 180_000L;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sums = Executors.newSingleThreadExecutor();
    private MediaActionSound clicks;

    /** {@link PlaneTransits#MOON} or {@link PlaneTransits#SUN}. */
    int body = PlaneTransits.MOON;
    Locator.Place place;
    /** The place when the plane was chosen (for the walker's card: walked from there to its line). */
    private Locator.Place placeAtChoice;
    private LocationManager lm;
    private LocationListener gps;
    private boolean gpsOn, askedFix;

    // the camera
    MoonCamera camera;
    private TextureView texture;
    private ImageView closeUp;
    private TextView status, details;
    LinearLayout safetyBox, warnBox, cameraBox;
    Button agree, shootNow;
    /** The Sun's rules agreed to on this visit: its camera may open. */
    boolean agreed;
    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;
    private MoonCamera.Live live;

    // the planes
    private TextView bodyLine, planesLine, walkLine, countLine, passLine;
    private LinearLayout passBox, chosenBox;
    private MiniMap map;
    private Button armIt;
    private Button moonChip, sunChip;
    /** The newest fix of each plane (by address): the area's answers and the followed plane's own. */
    private final Map<String, Planes.Plane> fixes = new HashMap<String, Planes.Plane>();
    /** Each plane's fix before (for its turn), and the network each came from. */
    private final Map<String, Planes.Plane> before = new HashMap<String, Planes.Plane>();
    private final Map<String, String> networkOf = new HashMap<String, String>();
    List<PlaneTransits.Pass> passes = new ArrayList<PlaneTransits.Pass>();
    /**
     * Each plane's last pass worked out (by address), kept two minutes after it was due: a pass is only worked out
     * while it's still to come, so by the time a burst's frames are back its plane has left the list, and a burst is
     * named from these.
     */
    private final Map<String, PlaneTransits.Pass> lastPass = new HashMap<String, PlaneTransits.Pass>();
    /** The crossing chosen (its plane's address), and whether the phone is to shoot it by itself. */
    PlaneTransits.Pass chosen;
    private String chosenHex;
    boolean armed, fired;
    private long beepedAt = -1, firedAtMs, stuckSince;
    private boolean summing;
    /** The planes whose rows are shown, in order (by address). */
    private final List<String> rowHexes = new ArrayList<String>();
    private PlaneWatch watch;
    private String planesError = "";

    // the burst and the result
    private ProgressBar bar;
    private TextView barText;
    private LinearLayout resultBox;
    private ScrollView scroll;
    private volatile Thread job;
    private volatile boolean jobCancelled;
    private Uri savedGif, savedStrobe;

    private final Runnable ticker = new Runnable() {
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
        String want = getIntent() != null ? getIntent().getStringExtra(EXTRA_BODY) : null;
        if ("sun".equals(want)) body = PlaneTransits.SUN;
        else if ("moon".equals(want)) body = PlaneTransits.MOON;
        else body = !up(PlaneTransits.MOON) && up(PlaneTransits.SUN) ? PlaneTransits.SUN : PlaneTransits.MOON;
        watch = new PlaneWatch(this, new PlaneWatch.Callback() {
            @Override
            public void fix(Planes.Plane p, String network) {
                take(p, network);
                sum();
            }
        });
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
        TextView title = ui.text("PLANE TRANSITS", 26, DayUi.SKY, true);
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
        col.addView(ui.text("Catch an airliner flying in front of the Moon or the Sun: the phone works out when and where, and shoots it by itself.",
                15, DayUi.INK, false), ui.gap(4));

        // the Moon or the Sun
        LinearLayout chips = new LinearLayout(this);
        moonChip = ui.chip("The Moon", body == PlaneTransits.MOON);
        sunChip = ui.chip("The Sun", body == PlaneTransits.SUN);
        moonChip.setTag("transit:moon");
        sunChip.setTag("transit:sun");
        chips.addView(moonChip, ui.weight());
        chips.addView(sunChip, ui.weight());
        col.addView(chips, ui.gap(10));
        View.OnClickListener pick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choose(v == sunChip ? PlaneTransits.SUN : PlaneTransits.MOON);
            }
        };
        moonChip.setOnClickListener(pick);
        sunChip.setOnClickListener(pick);
        bodyLine = ui.text("", 15, DayUi.INK, false);
        col.addView(bodyLine, ui.gap(6));

        // a stopped camera: the big warning
        warnBox = ui.card(DayUi.RED);
        warnBox.setVisibility(View.GONE);
        col.addView(warnBox, ui.gap(12));
        // the Sun's rules, first
        safetyBox = ui.card(DayUi.RED);
        safetyBox.setVisibility(View.GONE);
        col.addView(safetyBox, ui.gap(12));

        // the 5x's picture. Measured, not set after a layout: the box can start hidden, and a size read from it then
        // is 0, so the preview (and the camera, which waits for it) would never come
        cameraBox = ui.column();
        col.addView(cameraBox, ui.gap(12));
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
        closeUp = new ImageView(this);
        closeUp.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(Color.BLACK);
        cb.setStroke(ui.dp(1), DayUi.SKY);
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
        countLine = ui.text("", 20, DayUi.SKY, true);
        cameraBox.addView(countLine, ui.gap(8));
        shootNow = ui.button("Shoot now (9 seconds)", false);
        shootNow.setTag("transit:shootnow");
        shootNow.setEnabled(false);
        shootNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // a plane seen coming by eye (or by the Sky tab): nine seconds from now, nothing predicted
                if (camera == null || camera.stage != MoonCamera.Stage.READY || job != null) return;
                clicks.play(MediaActionSound.START_VIDEO_RECORDING);
                armed = false;
                fired = true;
                firedAtMs = System.currentTimeMillis();
                manual = true;
                camera.glowWant = 0;
                camera.shootPlane(270, System.currentTimeMillis() + 6000);
            }
        });
        cameraBox.addView(shootNow, ui.gap(8));

        // the planes due
        LinearLayout planes = ui.card();
        planes.addView(ui.kicker("PLANES DUE", DayUi.SKY));
        planesLine = ui.text("Asking the plane networks…", 14, DayUi.INK, false);
        planes.addView(planesLine, ui.gap(6));
        passBox = ui.column();
        planes.addView(passBox, ui.gap(6));
        col.addView(planes, ui.gap(14));

        // the one chosen: its map, where to walk, the countdown
        chosenBox = ui.card();
        chosenBox.setVisibility(View.GONE);
        chosenBox.addView(ui.kicker("WHERE TO STAND", DayUi.ORANGE));
        passLine = ui.text("", 15, DayUi.INK, true);
        chosenBox.addView(passLine, ui.gap(6));
        map = new MiniMap(this);
        chosenBox.addView(map, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(260)));
        walkLine = ui.text("", 15, DayUi.INK, false);
        chosenBox.addView(walkLine, ui.gap(8));
        chosenBox.addView(ui.text("Walking to a line? A grown-up comes too, every time. Pavements and parks only: never roads, railways, airport "
                + "fences or anyone's garden. And never shine a light or a laser at a plane.", 13, DayUi.RED, false), ui.gap(6));
        armIt = ui.button("Get ready: shoot it by itself", true);
        armIt.setTag("transit:arm");
        armIt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (armed) {
                    armed = false;
                    countLine.setText("");
                } else if (chosen != null) {
                    armed = true;
                    fired = false;
                    beepedAt = -1;
                }
                showChosen();
                tick();
            }
        });
        chosenBox.addView(armIt, ui.gap(10));
        col.addView(chosenBox, ui.gap(14));

        // the finding, then the result
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(DayUi.SKY));
        bar.setVisibility(View.GONE);
        col.addView(bar, ui.gap(14));
        barText = ui.text("", 14, DayUi.INK, false);
        barText.setVisibility(View.GONE);
        col.addView(barText, ui.gap(4));
        resultBox = ui.column();
        resultBox.setVisibility(View.GONE);
        col.addView(resultBox, ui.gap(14));

        // what's going on
        LinearLayout about = ui.card();
        about.addView(ui.kicker("HOW IT WORKS", DayUi.SKY));
        about.addView(ui.text("Airliners radio out where they are, how high and how fast, twice a second, and volunteers' receivers share it. "
                + "From that the phone works out the one line on the ground from which each plane passes right in front of the "
                + body() + ". The strip either side of it is only a few hundred metres wide, and the plane crosses in under a second, so "
                + "it's all about being in the right place at the right moment.\n\n"
                + "Planes' positions reach the networks a second or so late, so the phone learns how late from each catch. And a plane "
                + "can turn: the time firms up in the last minute or two.\n\n"
                + "Where you are stays on the phone: the networks are only asked about planes round your town.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(about, ui.gap(16));
        fillSafety();
        showBody();
    }

    private boolean manual;

    /** "Moon" or "Sun". */
    private String body() {
        return body == PlaneTransits.SUN ? "Sun" : "Moon";
    }

    /** The body at least {@link PlaneTransits#MIN_ALT} up now. */
    private boolean up(int which) {
        if (place == null) return which == PlaneTransits.MOON;
        long now = System.currentTimeMillis();
        double alt = which == PlaneTransits.SUN ? SunGeo.view(now, place.latDeg, place.lonDeg).alt : MoonGeo.view(now, place.latDeg, place.lonDeg).alt;
        return alt >= PlaneTransits.MIN_ALT;
    }

    /** The Moon or the Sun chosen: its camera closed, the Sun's rules shown, the crossings worked out again. */
    void choose(int which) {
        if (which == body && camera != null) return;
        if (job != null) return;
        body = which;
        ui.chipStyle(moonChip, body == PlaneTransits.MOON);
        ui.chipStyle(sunChip, body == PlaneTransits.SUN);
        closeCamera();
        chosen = null;
        chosenHex = null;
        armed = false;
        passes = new ArrayList<PlaneTransits.Pass>();
        lastPass.clear();
        showPasses();
        fillSafety();
        showBody();
        startWithPermission();
        sum();
    }

    /** The Sun's rules (the Sunshot's, the long version the first three times): its camera opens only after the button. */
    private void fillSafety() {
        safetyBox.removeAllViews();
        if (body != PlaneTransits.SUN) {
            safetyBox.setVisibility(View.GONE);
            cameraBox.setVisibility(View.VISIBLE);
            return;
        }
        safetyBox.addView(ui.kicker("SAFETY FIRST", DayUi.RED));
        boolean full = prefs.sunSafetyAgreed() < 3;
        if (full) {
            safetyBox.addView(ui.text("The Sun can blind you in seconds, and the 5x camera concentrates its light like a magnifying glass.", 16,
                    DayUi.INK, true), ui.gap(6));
            String[] rules = {
                    "Never look at the Sun, not even for a moment, and not through sunglasses: not even to see the plane. Watch only the phone's screen.",
                    "Cover the WHOLE camera bar with solar filter film: real eclipse-glasses film (ISO 12312-2) or Baader AstroSolar, taped on "
                            + "all round so no gap shows and the wind can't lift it. All the lenses: the phone can switch lenses by itself.",
                    "Kids: only with a grown-up, every time.",
                    "If the Sun ever comes through too bright, the app stops the camera by itself. Then check the filter for holes and gaps.",
            };
            for (int i = 0; i < rules.length; i++) safetyBox.addView(ui.text((i + 1) + ". " + rules[i], 15, DayUi.INK, false), ui.gap(6));
        } else {
            safetyBox.addView(ui.text("Solar filter taped over the whole camera bar? Watch only the phone: never look at the Sun itself, not even "
                    + "for the plane. Kids only with a grown-up.", 15, DayUi.INK, false), ui.gap(6));
        }
        agree = ui.button("My solar filter is on", true);
        agree.setTag("transit:agree");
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
        safetyBox.setVisibility(agreed ? View.GONE : View.VISIBLE);
        cameraBox.setVisibility(agreed ? View.VISIBLE : View.GONE);
    }

    private void showBody() {
        if (place == null) {
            bodyLine.setText("Where you are isn't known yet: allow the location, and stand outside for a fix.");
            return;
        }
        long now = System.currentTimeMillis();
        if (body == PlaneTransits.SUN) {
            SunGeo.View v = SunGeo.view(now, place.latDeg, place.lonDeg);
            bodyLine.setText(v.alt < PlaneTransits.MIN_ALT ? "The Sun is too low just now: planes only cross it when it's higher than 8°."
                    : String.format(Locale.US, "The Sun is %.0f° up in the %s. Watch it only on the phone.", v.alt, DayGuide.way(v.az)));
        } else {
            MoonGeo.View v = MoonGeo.view(now, place.latDeg, place.lonDeg);
            bodyLine.setText(v.alt < PlaneTransits.MIN_ALT ? "The Moon is too low or down just now: planes only cross it when it's higher than 8°."
                    : String.format(Locale.US, "The Moon is %.0f° up in the %s, %.0f%% lit.", v.alt, DayGuide.way(v.az), 100 * v.illum));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // coming and going

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        showBody();
        startWithPermission();
        startGps();
        freshPlace();
        main.removeCallbacks(ticker);
        main.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        closeCamera();
        stopGps();
        watch.stop();
        main.removeCallbacks(ticker);
        armed = false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        jobCancelled = true;
        main.removeCallbacks(ticker);
        sums.shutdownNow();
        clicks.release();
    }

    private void startWithPermission() {
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (!cam) {
            if (!askedCamera) {
                // once a visit: a camera turned down for good answers at once, and asking again from onResume would loop
                askedCamera = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ);
            }
            return;
        }
        startCamera();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code != REQ) return;
        startGps();
        freshPlace();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else say("The Plane Transit Hunter needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    /** A fix now (the network's, quickly), while the GPS warms up. */
    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing()) return;
                if (place == null || !"gps".equals(place.source) || place.ageMinutes() > 1) moved(p);
            }
        });
    }

    /** The GPS every second: the walk to a line is measured in metres. */
    private void startGps() {
        if (gpsOn || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null || !lm.getAllProviders().contains(LocationManager.GPS_PROVIDER) || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return;
            if (gps == null) {
                gps = new LocationListener() {
                    @Override
                    public void onLocationChanged(Location l) {
                        moved(Locator.of(l, "gps"));
                    }
                };
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper());
            gpsOn = true;
        } catch (SecurityException | IllegalArgumentException e) {
            android.util.Log.w("NightSky", "plane transits gps", e);
        }
    }

    private void stopGps() {
        if (lm == null || !gpsOn) return;
        gpsOn = false;
        try {
            lm.removeUpdates(gps);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    void moved(Locator.Place p) {
        if (p == null) return;
        boolean first = place == null;
        place = p;
        if (first) showBody();
        if (camera != null) setBody(camera);
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    private void startCamera() {
        if (camera != null || isFinishing() || job != null) return;
        if (body == PlaneTransits.SUN && !agreed) return;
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
        if (camera != null || isFinishing() || (body == PlaneTransits.SUN && !agreed)) return;
        camera = new MoonCamera(this, this, body == PlaneTransits.SUN ? MoonCamera.SUN : MoonCamera.MOON);
        setBody(camera);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            say(why);
        }
    }

    private void setBody(MoonCamera c) {
        if (place == null) return;
        long now = System.currentTimeMillis();
        if (body == PlaneTransits.SUN) c.setSun(SunGeo.view(now, place.latDeg, place.lonDeg));
        else c.setMoon(MoonGeo.view(now, place.latDeg, place.lonDeg));
    }

    private void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        // a burst under way is lost with the camera: free to choose again
        fired = false;
        manual = false;
        shootNow.setEnabled(false);
    }

    private void say(String w) {
        status.setText(w);
    }

    @Override
    public void onLive(MoonCamera.Live l) {
        live = l;
        String w = l.stage == MoonCamera.Stage.SHOOTING ? String.format(Locale.US, "Shooting: %d of %d, hold steady", l.got, l.want) : l.words;
        say(w);
        details.setText(l.lens + (l.exposure.isEmpty() ? "" : " · " + l.exposure) + (l.focus.isEmpty() ? "" : " · " + l.focus)
                + (l.fps > 0 ? String.format(Locale.US, " · %.0f frames a second", l.fps) : ""));
        shootNow.setEnabled(l.stage == MoonCamera.Stage.READY && job == null);
        Bitmap b = MoonCamera.bitmap(l);
        if (b != null) closeUp.setImageBitmap(b);
    }

    @Override
    public void onProblem(String why) {
        if (why.startsWith(MoonCamera.TOO_BRIGHT)) {
            // the bare Sun: the camera shut, the rules again before it opens (as the Sunshot does)
            closeCamera();
            agreed = false;
            armed = false;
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
        shootNow.setEnabled(false);
    }

    @Override
    public void onBurst(final MoonCamera.Burst b) {
        clicks.play(MediaActionSound.STOP_VIDEO_RECORDING);
        PlaneTransits.Pass due = manual ? null : chosen;
        manual = false;
        armed = false;
        fired = false;
        countLine.setText("");
        if (b.frames.size() < 30) {
            say("The " + body() + " slipped out of the picture: only " + b.frames.size() + " frames. Brace the phone against something and try the next one.");
            return;
        }
        double walked = walked(placeAtChoice, place);
        boolean inside = due != null && due.inside();
        // the planes that were due: their last passes worked out (each has left the list once it crossed)
        List<PlaneTransits.Pass> around = new ArrayList<PlaneTransits.Pass>(lastPass.values());
        if (due != null && !lastPass.containsKey(due.plane.hex.toLowerCase(Locale.US))) around.add(due);
        find(b, due, around, walked, inside);
    }

    /** How far apart two places are (m; 0 if either isn't known). */
    static double walked(Locator.Place a, Locator.Place b) {
        if (a == null || b == null) return 0;
        double dn = (b.latDeg - a.latDeg) * 111_320, de = (b.lonDeg - a.lonDeg) * 111_320 * Math.cos(Math.toRadians(a.latDeg));
        return Math.hypot(dn, de);
    }

    // ------------------------------------------------------------------------------------------------
    // the planes, every second

    private void tick() {
        main.removeCallbacks(ticker);
        if (isFinishing()) return;
        long now = System.currentTimeMillis();
        if (place != null) {
            PlaneData.refresh(this, place.latDeg, place.lonDeg, false, new PlaneData.Callback() {
                @Override
                public void done(List<Planes.Plane> got, String error) {
                    if (isFinishing()) return;
                    planesError = error == null ? "" : error;
                    for (Planes.Plane p : got) take(p, PlaneData.source);
                }
            });
        }
        sum();
        // a burst asked for that never started (the disk was lost just then): free to choose again. Twice running, a
        // second apart, so a burst just finished (its frames on their way here) isn't taken for one
        boolean stuck = fired && job == null && now - firedAtMs > 1500 && (camera == null || camera.stage != MoonCamera.Stage.SHOOTING);
        if (!stuck) stuckSince = 0;
        else if (stuckSince == 0) stuckSince = now;
        else if (now - stuckSince >= 900) {
            stuckSince = 0;
            fired = false;
            armed = false;
            manual = false;
            countLine.setText("The camera lost the " + body() + " just then, so it didn't shoot. Point it back and choose the next one.");
        }
        // the countdown, and the burst at its moment
        PlaneTransits.Pass a = armed ? chosen : null;
        if (a != null) {
            long start = a.burstStartMs(), left = a.t.hereMs - now;
            if (!fired && now >= start) {
                if (camera != null && camera.stage == MoonCamera.Stage.READY && job == null) {
                    fired = true;
                    firedAtMs = now;
                    camera.glowWant = 0;
                    camera.shootPlane(a.burstFrames(), a.t.hereMs + Math.max(2000, Math.round(a.leadS() * 1000)));
                    clicks.play(MediaActionSound.START_VIDEO_RECORDING);
                    countLine.setText("Shooting " + a.t.name + "… hold steady!");
                } else if (now > start + 1500) {
                    armed = false;
                    countLine.setText("Missed it: the camera wasn't on the " + body() + ". Point it there and choose the next one.");
                    showChosen();
                }
            }
            if (!fired && armed) {
                String watchOnly = body == PlaneTransits.SUN ? " Watch only the phone: never look up at the Sun." : "";
                countLine.setText(a.t.name + " crosses the " + body() + " in " + PlaneTransits.seconds(left / 1000.0)
                        + ". Keep the " + body() + " in the picture: the phone shoots by itself." + watchOnly);
                long sec = (left + 999) / 1000;
                if (sec <= 10 && sec > 4 && sec != beepedAt) {
                    beepedAt = sec;
                    clicks.play(MediaActionSound.FOCUS_COMPLETE);
                }
            }
        }
        if (chosen != null) showChosen();
        main.postDelayed(ticker, armed && chosen != null && chosen.t.hereMs - now < 20_000 ? 250 : 1000);
    }

    /** A plane's fix taken in (the newest kept, the one before for its turn). */
    void take(Planes.Plane p, String network) {
        if (p == null || p.hex == null || p.hex.isEmpty()) return;
        String h = p.hex.toLowerCase(Locale.US);
        Planes.Plane was = fixes.get(h);
        if (was != null && was.atMs >= p.atMs) return;
        if (was != null) before.put(h, was);
        fixes.put(h, p);
        networkOf.put(h, network == null ? "" : network);
    }

    /** The crossings worked out again (off the main thread), from the fixes and the place now. */
    void sum() {
        if (summing || place == null || isFinishing()) return;
        summing = true;
        final Locator.Place pl = place;
        final int which = body;
        final List<Planes.Plane> ps = new ArrayList<Planes.Plane>();
        final Map<String, Double> turns = new HashMap<String, Double>();
        final Map<String, Double> lags = new HashMap<String, Double>();
        long now0 = System.currentTimeMillis();
        for (Map.Entry<String, Planes.Plane> e : fixes.entrySet()) {
            Planes.Plane p = e.getValue();
            if ((now0 - p.atMs) / 1000.0 > PlaneTransits.MAX_FIX_S) continue;
            ps.add(p);
            turns.put(p.hex, PlaneTransits.turnRate(before.get(e.getKey()), p));
        }
        for (String n : new java.util.HashSet<String>(networkOf.values())) lags.put(n, PlaneTransits.lag(lagsOf(n)));
        final Map<String, String> nets = new HashMap<String, String>(networkOf);
        try {
            sums.execute(new Runnable() {
                @Override
                public void run() {
                    final List<PlaneTransits.Pass> out = new ArrayList<PlaneTransits.Pass>();
                    try {
                        long now = System.currentTimeMillis();
                        PlaneTransits.Here here = new PlaneTransits.Here(pl.latDeg, pl.lonDeg, pl.altM);
                        PlaneTransits.Sky sky = new PlaneTransits.Sky(which, here, now, PlaneTransits.AHEAD_S + 30);
                        // each plane with its own network's lag
                        for (Planes.Plane p : ps) {
                            String n = nets.get(p.hex.toLowerCase(Locale.US));
                            Double lag = n != null ? lags.get(n) : null;
                            Double turn = turns.get(p.hex);
                            PlaneTransits.Pass s = PlaneTransits.find(p, sky, now, lag != null ? lag : PlaneTransits.LAG_S, turn != null ? turn : 0,
                                    PlaneTransits.NEAR_KM);
                            if (s != null) out.add(s);
                        }
                        java.util.Collections.sort(out, new java.util.Comparator<PlaneTransits.Pass>() {
                            @Override
                            public int compare(PlaneTransits.Pass x, PlaneTransits.Pass y) {
                                return Long.compare(x.t.hereMs, y.t.hereMs);
                            }
                        });
                    } catch (RuntimeException e) {
                        android.util.Log.w("NightSky", "plane transits", e);
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            summing = false;
                            if (isFinishing() || which != body) return;
                            passes = out;
                            long t = System.currentTimeMillis();
                            for (PlaneTransits.Pass s : out) lastPass.put(s.plane.hex.toLowerCase(Locale.US), s);
                            for (java.util.Iterator<PlaneTransits.Pass> it = lastPass.values().iterator(); it.hasNext(); ) {
                                if (it.next().t.hereMs < t - 120_000) it.remove();
                            }
                            showPasses();
                        }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            summing = false;
        }
    }

    /** The lag samples kept for a network (s, oldest first). */
    List<Double> lagsOf(String network) {
        List<Double> l = new ArrayList<Double>();
        for (String s : prefs.transitLags(network == null ? "" : network).split(",")) {
            try {
                if (!s.trim().isEmpty()) l.add(Double.parseDouble(s.trim()));
            } catch (NumberFormatException ignored) {
                // skipped
            }
        }
        return l;
    }

    /** A catch's lag kept (the last few). */
    void learnLag(String network, double earlyS) {
        List<Double> l = lagsOf(network);
        l.add(earlyS);
        while (l.size() > PlaneTransits.LAG_KEEP) l.remove(0);
        StringBuilder sb = new StringBuilder();
        for (Double d : l) sb.append(sb.length() == 0 ? "" : ",").append(String.format(Locale.US, "%.2f", d));
        prefs.setTransitLags(network == null ? "" : network, sb.toString());
    }

    /** The list of crossings, the best chosen (if none is), the chosen kept up to date, its plane followed closely. */
    void showPasses() {
        long now = System.currentTimeMillis();
        // the chosen one, from the newest sums
        if (chosenHex != null) {
            PlaneTransits.Pass again = null;
            for (PlaneTransits.Pass s : passes) if (chosenHex.equalsIgnoreCase(s.plane.hex)) again = s;
            if (again != null) chosen = again;
            else if (chosen != null && chosen.t.hereMs < now - 5000 && !fired) {
                chosen = null;
                chosenHex = null;
                armed = false;
            }
        }
        if (chosen == null && !armed) {
            PlaneTransits.Pass b = PlaneTransits.best(passes, now);
            if (b != null) {
                chosen = b;
                chosenHex = b.plane.hex;
                placeAtChoice = place;
            }
        }
        boolean up = up(body);
        if (!PlaneData.allowed(this)) planesLine.setText("Planes are off: the forecast switch in Settings turns them on (the app asks nothing of the internet then).");
        else if (!up) planesLine.setText("The " + body() + " needs to be higher than 8° for planes to cross it from here.");
        else if (place == null) planesLine.setText("Waiting for where you are…");
        else if (!planesError.isEmpty() && fixes.isEmpty()) planesLine.setText("The plane networks didn't answer: " + planesError);
        else {
            int n = 0;
            for (PlaneTransits.Pass s : passes) if (s.t.hereMs > now - 2000) n++;
            // the networks' data is shared on condition it's credited
            String credit = PlaneData.source.isEmpty() ? "" : " Planes from " + PlaneData.source + ".";
            planesLine.setText((n == 0 ? String.format(Locale.US, "%d planes near you, none crossing the %s within 5 km of here in the next 5 minutes. "
                    + "Keep the screen open: they come and go.", fixes.size(), body())
                    : String.format(Locale.US, "%d %s crossing the %s within 5 km of here in the next 5 minutes. Tap one to choose it.", n,
                    n == 1 ? "plane" : "planes", body())) + credit);
        }
        // the rows: the same planes in the same order are updated where they are (rebuilt every second, a tap could be lost)
        List<PlaneTransits.Pass> show = new ArrayList<PlaneTransits.Pass>();
        List<String> hexes = new ArrayList<String>();
        for (PlaneTransits.Pass s : passes) {
            if (s.t.hereMs < now - 2000 || show.size() >= 6) continue;
            show.add(s);
            hexes.add(s.plane.hex.toLowerCase(Locale.US));
        }
        boolean same = hexes.equals(rowHexes) && passBox.getChildCount() == show.size();
        if (!same) {
            passBox.removeAllViews();
            rowHexes.clear();
            rowHexes.addAll(hexes);
        }
        for (int i = 0; i < show.size(); i++) {
            final PlaneTransits.Pass s = show.get(i);
            LinearLayout row;
            if (same) {
                row = (LinearLayout) passBox.getChildAt(i);
            } else {
                row = ui.column();
                row.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
                row.addView(ui.text("", 15, DayUi.INK, true));
                row.addView(ui.text("", 13, DayUi.SUB, false));
                row.setTag("transit:pass:" + s.plane.hex);
                passBox.addView(row, ui.gap(6));
            }
            boolean mine = chosen != null && s.plane.hex.equalsIgnoreCase(chosen.plane.hex);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(ui.dp(8));
            bg.setColor(mine ? DayUi.CHIP_ON : DayUi.CARD);
            bg.setStroke(ui.dp(1), mine ? DayUi.ORANGE : DayUi.LINE);
            row.setBackground(bg);
            String what = s.plane.what();
            ((TextView) row.getChildAt(0)).setText(s.t.name + ("a plane".equals(what) ? "" : " · " + what));
            double left = (s.t.hereMs - now) / 1000.0;
            ((TextView) row.getChildAt(1)).setText(String.format(Locale.US, "%s · %s · %s", left > 0 ? "in " + PlaneTransits.seconds(left) : "now",
                    s.inside() ? String.format(Locale.US, "%.0f%% chance right here", 100 * s.chance)
                            : "its line is " + PlaneTransits.metres(s.t.distKm * 1000) + " " + DayGuide.way(s.walkDeg),
                    s.sure(now) ? "sure" : "may change"));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (fired) return;
                    if (chosen == null || !s.plane.hex.equalsIgnoreCase(chosen.plane.hex)) {
                        armed = false;
                        placeAtChoice = place;
                    }
                    chosen = s;
                    chosenHex = s.plane.hex;
                    showPasses();
                }
            });
        }
        // the chosen plane asked for by itself once it's due within three minutes
        if (chosen != null && chosen.t.hereMs - now < WATCH_MS && chosen.t.hereMs > now - 5000) watch.follow(chosen.plane.hex);
        else watch.stop();
        showChosen();
    }

    /** The chosen crossing's card: what, when, the map, where to walk, the button. */
    void showChosen() {
        PlaneTransits.Pass s = chosen;
        if (s == null) {
            chosenBox.setVisibility(View.GONE);
            return;
        }
        chosenBox.setVisibility(View.VISIBLE);
        long now = System.currentTimeMillis();
        double left = (s.t.hereMs - now) / 1000.0;
        Planes.Route r = PlaneData.routes().get(s.plane.callsign.toUpperCase(Locale.US));
        String route = r != null && r.ok() ? " from " + r.from + " to " + r.to : "";
        String when = new SimpleDateFormat("h:mm:ss a", Locale.US).format(new Date(s.t.hereMs));
        passLine.setText(String.format(Locale.US, "%s%s, %s up, crosses the %s at %s%s. The strip is %s wide and it takes %.1f s to cross.%s",
                s.t.name, route, PlaneTransits.metres(s.heightM), body(), when, left > 0 ? " (in " + PlaneTransits.seconds(left) + ")" : "",
                PlaneTransits.metres(2 * s.halfWidthM), s.anyS, s.sure(now) ? "" : " Not sure yet: a plane can turn. It firms up "
                        + Math.round(s.trustS) + " s before."));
        walkLine.setText(PlaneTransits.walkWords(s, now) + (s.inside() ? String.format(Locale.US, " The chance it crosses right here: %.0f%%.",
                100 * s.chance) : ""));
        map.show(s);
        armIt.setText(armed ? "Ready: it shoots by itself (tap to stop)" : "Get ready: shoot it by itself");
        armIt.setEnabled(job == null && !fired);
    }

    // ------------------------------------------------------------------------------------------------
    // the burst: the silhouette found, named, made into a GIF and a strobe

    private void find(final MoonCamera.Burst b, final PlaneTransits.Pass due, final List<PlaneTransits.Pass> around, final double walkedM,
                      final boolean inside) {
        if (job != null) return;
        shootNow.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        barText.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        barText.setText("Looking through " + b.frames.size() + " frames…");
        jobCancelled = false;
        final int which = body;
        final Context app = getApplicationContext();
        final String network = due != null ? networkOf.get(due.plane.hex.toLowerCase(Locale.US)) : null;
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                TransitCatch k = null;
                File gifFile = null;
                Bitmap strobe = null;
                boolean spot = false;
                Uri gu = null, su = null;
                try {
                    TransitSilhouette.Source src = TransitSilhouette.source(b.frames, b.spec);
                    // the frames' wall clock: the sensor's own stamps when it says they're the phone's uptime
                    long zero = b.clockKnown ? Math.round((b.frames.get(0).tNs + b.clockNs) / 1e6) : b.startMs;
                    double rPx = Double.isNaN(b.rExp) ? Double.NaN : b.rExp;
                    TransitSilhouette.Hint hint = new TransitSilhouette.Hint();
                    hint.rPx = rPx;
                    if (due != null && !Double.isNaN(rPx)) {
                        double up = b.frames.get(b.frames.size() / 2).upPa;
                        hint.dirDeg = Double.isNaN(up) ? Double.NaN : MoonGeo.norm360(due.paDeg - up);
                        hint.speedPx = due.speedRadii * rPx;
                        hint.dueS = (due.t.hereMs - zero) / 1000.0;
                        hint.sigmaS = due.sigmaT;
                        hint.spanPx = due.spanRad / due.rhoRad * rPx;
                        hint.lengthPx = due.lengthRad / due.rhoRad * rPx;
                    }
                    TransitSilhouette.Result res = TransitSilhouette.find(src, hint, progress(0, 0.7f));
                    android.util.Log.i("NightSky", res.log);
                    if (res.median == null) {
                        fail = "The " + (which == PlaneTransits.SUN ? "Sun" : "Moon") + " wasn't clear in the frames: point the phone at it and try the next one.";
                    } else {
                        double upRef = b.frames.get(res.reference).upPa;
                        k = TransitCatch.of(res, which, upRef, zero, around);
                        TransitCatch.Seen seen = k.plane() != null ? k.plane() : k.mystery();
                        if (seen != null) {
                            TransitSilhouette.Flyer f = seen.flyer;
                            post(0.72f, "Making the strobe picture");
                            double[] tint = which == PlaneTransits.SUN ? new double[]{1.0, 0.62, 0.25} : new double[]{1, 1, 1};
                            double half = 0.5 * (res.view[2] - res.view[0]);
                            float[] L = TransitSilhouette.strobe(src, res, f, new int[1]);
                            int[] px = TransitSilhouette.picture(L, res, STROBE_SIDE, half, res.top, tint);
                            strobe = Bitmap.createBitmap(px, STROBE_SIDE, STROBE_SIDE, Bitmap.Config.ARGB_8888);
                            if (which == PlaneTransits.SUN) {
                                // a sunspot on its way: on the clean disk, where the plane's track passes
                                SunSpots.Result sp = SunSpots.find(res.median, res.w, res.h, res.cx, res.cy, res.r, null, Double.isNaN(upRef) ? 0 : upRef,
                                        null, zero);
                                List<double[]> places = new ArrayList<double[]>();
                                for (SunSpots.Spot s : sp.spots) places.add(new double[]{s.x, s.y});
                                spot = TransitCatch.passes(f, places);
                            }
                            post(0.8f, "Making the slow-motion GIF");
                            gifFile = new File(getCacheDir(), "transit_" + b.startMs + ".gif");
                            writeGif(src, res, f, strobe, half, tint, gifFile);
                            if (jobCancelled) throw new CancelledException();
                            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(b.startMs));
                            gu = MediaSaver.saveGif(PlaneTransitActivity.this, gifFile, "PlaneTransit_" + stamp, new Date(b.startMs));
                            su = MediaSaver.saveJpeg(PlaneTransitActivity.this, strobe, "PlaneTransit_" + stamp + "_strobe", exif(b, k));
                        }
                    }
                } catch (CancelledException e) {
                    fail = "";
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "plane transit", e);
                    if (k == null) fail = "The search went wrong: " + e;
                }
                final String ff = fail;
                final TransitCatch kk = k;
                final File gf = gifFile;
                final Bitmap sb = strobe;
                final boolean spotted = spot;
                final Uri gUri = gu, sUri = su;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        job = null;
                        bar.setVisibility(View.GONE);
                        barText.setVisibility(View.GONE);
                        if (isFinishing()) return;
                        if (live != null) onLive(live);
                        if (ff != null) {
                            if (!ff.isEmpty()) say(ff);
                            return;
                        }
                        savedGif = gUri;
                        savedStrobe = sUri;
                        shown(kk, due, gf, sb, b.clockKnown, network, walkedM, inside, spotted, app);
                    }
                });
            }
        }, "plane-transit");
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

    /**
     * The crossing as a GIF, four times slower than life: from half a second before it touched the disk to half a second
     * after it left, each frame lined up on the first, labelled with its time from the middle ("+0.27 s"), and the
     * strobe at the end, held two seconds. Two passes: the colours, then the frames (one in memory at a time).
     */
    void writeGif(TransitSilhouette.Source src, TransitSilhouette.Result res, TransitSilhouette.Flyer f, Bitmap strobe, double half, double[] tint,
                  File out) throws IOException {
        int[] idx = TransitSilhouette.gifFrames(res, f, GIF_FRAMES);
        Bitmap frame = Bitmap.createBitmap(GIF_SIDE, GIF_SIDE, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(frame);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.WHITE);
        tp.setTextSize(22);
        tp.setShadowLayer(3, 0, 0, Color.BLACK);
        Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG);
        android.graphics.Rect dst = new android.graphics.Rect(0, 0, GIF_SIDE, GIF_SIDE);
        int[] px = new int[GIF_SIDE * GIF_SIDE];
        int[] samples = new int[200_000];
        int ns = 0;
        for (int pass = 0; pass < 2; pass++) {
            GifWriter.Palette pal = null;
            GifWriter gw = null;
            OutputStream os = null;
            byte[] ix = null;
            if (pass == 1) {
                pal = GifWriter.Palette.cut(samples, Math.max(1, ns), 255, new int[]{0x000000, 0xFFFFFF});
                os = new BufferedOutputStream(new FileOutputStream(out));
                gw = new GifWriter(os, GIF_SIDE, GIF_SIDE, pal.rgb, 0);
                ix = new byte[GIF_SIDE * GIF_SIDE];
            }
            try {
                for (int k = 0; k <= idx.length; k++) {
                    if (jobCancelled) throw new CancelledException();
                    if (pass == 0 && k < idx.length && k % 3 != 0) continue;
                    if (k < idx.length) {
                        int i = idx[k];
                        int[] p = TransitSilhouette.picture(TransitSilhouette.aligned(src, res, i), res, GIF_SIDE, half, res.top, tint);
                        frame.setPixels(p, 0, GIF_SIDE, 0, 0, GIF_SIDE, GIF_SIDE);
                        cv.drawText(TransitSilhouette.label(res.t[i] - f.midS), 12, GIF_SIDE - 14, tp);
                        cv.drawText("4x slower", 12, 28, tp);
                    } else {
                        // the strobe, held at the end
                        cv.drawColor(Color.BLACK);
                        cv.drawBitmap(strobe, null, dst, fp);
                        cv.drawText("Every silhouette", 12, 28, tp);
                    }
                    frame.getPixels(px, 0, GIF_SIDE, 0, 0, GIF_SIDE, GIF_SIDE);
                    if (pass == 0) {
                        for (int q = (k * 7) % 11; q < px.length && ns < samples.length; q += 11) samples[ns++] = px[q] & 0xFFFFFF;
                    } else {
                        pal.index(px, GIF_SIDE, GIF_SIDE, ix);
                        gw.frame(ix, k < idx.length ? GIF_CS : GIF_HOLD_CS);
                    }
                }
                if (gw != null) gw.finish();
            } finally {
                if (os != null) os.close();
            }
        }
        frame.recycle();
    }

    private MediaSaver.Exif exif(MoonCamera.Burst b, TransitCatch k) {
        MediaSaver.Exif e = new MediaSaver.Exif();
        e.make = android.os.Build.MANUFACTURER;
        e.model = android.os.Build.MODEL;
        e.description = "Night Sky Plane Transit Hunter: " + (k != null ? k.headline() : "a crossing") + " Every silhouette from " + b.frames.size()
                + " frames, " + b.lens;
        e.exposureSeconds = b.exposureNs * 1e-9;
        e.iso = b.iso;
        e.fNumber = b.spec.fNumber;
        e.focalLengthMm = b.spec.focalLengthMm;
        e.time = new Date(b.startMs);
        e.width = STROBE_SIDE;
        e.height = STROBE_SIDE;
        return e;
    }

    /** The result: the GIF playing, the strobe, what it was, the cards caught; the lag learned. */
    void shown(TransitCatch k, PlaneTransits.Pass due, File gifFile, Bitmap strobe, boolean timed, String network, double walkedM, boolean inside,
               boolean sunspot, Context app) {
        clearResult();
        resultBox.setVisibility(View.VISIBLE);
        bringIntoView(resultBox);
        resultBox.addView(ui.text(k.headline(), 24, k.plane() != null ? DayUi.GREEN : DayUi.INK, true));
        if (gifFile != null && gifFile.exists()) {
            ImageView iv = new ImageView(this);
            iv.setBackgroundColor(Color.BLACK);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            try {
                android.graphics.drawable.Drawable d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(gifFile));
                iv.setImageDrawable(d);
                if (d instanceof android.graphics.drawable.AnimatedImageDrawable) ((android.graphics.drawable.AnimatedImageDrawable) d).start();
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("NightSky", "the GIF won't play here", e);
            }
            int side = getResources().getDisplayMetrics().widthPixels - ui.dp(32);
            resultBox.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side));
            resultBox.addView(ui.text("Four times slower than life, then every silhouette at once" + (savedGif != null ? ": saved in Pictures/NightSky."
                    : "."), 13, DayUi.SUB, false), ui.gap(4));
        }
        if (strobe != null) {
            ZoomImageView zv = new ZoomImageView(this);
            zv.setBackgroundColor(Color.BLACK);
            int side = getResources().getDisplayMetrics().widthPixels - ui.dp(32);
            resultBox.addView(zv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side));
            zv.show(strobe, true);
            resultBox.addView(ui.text("The strobe: the plane at each moment it flew its own length.", 13, DayUi.SUB, false), ui.gap(4));
        }
        LinearLayout story = ui.card();
        story.addView(ui.kicker("WHAT THE CAMERA SAW", DayUi.SKY));
        StringBuilder sb = new StringBuilder();
        String route = "";
        TransitCatch.Seen p = k.plane();
        if (p != null && p.pass.plane != null) {
            Planes.Route r = PlaneData.routes().get(p.pass.plane.callsign.toUpperCase(Locale.US));
            if (r != null && r.ok()) route = "from " + r.from + " to " + r.to;
        }
        for (String s : k.story(route, due)) {
            if (s.isEmpty()) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(s);
        }
        if (p != null && !timed) sb.append("\n\n(This phone's camera doesn't say exactly when each frame was taken, so the timing is rough.)");
        story.addView(ui.text(sb.toString(), 14, DayUi.INK, false), ui.gap(6));
        resultBox.addView(story, ui.gap(10));
        LinearLayout row = new LinearLayout(this);
        Button share = ui.button("Share the GIF", true), again = ui.button("Next plane", false);
        row.addView(share, ui.weight());
        row.addView(again, ui.weight());
        resultBox.addView(row, ui.gap(10));
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Uri u = savedGif != null ? savedGif : savedStrobe;
                if (u == null) return;
                Intent s = new Intent(Intent.ACTION_SEND).setType(u == savedGif ? "image/gif" : "image/jpeg").putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Share your plane transit"));
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearResult();
                resultBox.setVisibility(View.GONE);
                if (scroll != null) scroll.smoothScrollTo(0, 0);
            }
        });
        // the networks' lag, learned from a well-timed catch of the plane chosen
        String net = p != null && p.pass.plane != null ? networkOf.get(p.pass.plane.hex.toLowerCase(Locale.US)) : null;
        if (net == null) net = network;
        if (p != null && timed && !Double.isNaN(p.rawEarlyS) && Math.abs(p.rawEarlyS) < 5 && net != null) learnLag(net, p.rawEarlyS);
        catches(k.cards(walkedM, inside, sunspot), strobe, app);
    }

    /** The Sky Hunt cards caught (off the main thread), with the strobe as their picture. */
    private void catches(final List<String> ids, Bitmap strobe, final Context app) {
        if (ids.isEmpty()) return;
        final Bitmap snap = strobe == null ? null : Bitmap.createScaledBitmap(strobe, Hunt.SNAP, Hunt.SNAP, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap);
                    BothSaw.afterCatch(PlaneTransitActivity.this, o, snap); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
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
                        if (play != null) HuntSounds.play(PlaneTransitActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "transit-hunt").start();
    }

    /** Clears the result, stopping a GIF still playing there. */
    private void clearResult() {
        for (int i = 0; i < resultBox.getChildCount(); i++) {
            View c = resultBox.getChildAt(i);
            if (c instanceof ImageView && ((ImageView) c).getDrawable() instanceof android.graphics.drawable.AnimatedImageDrawable) {
                ((android.graphics.drawable.AnimatedImageDrawable) ((ImageView) c).getDrawable()).stop();
            }
        }
        resultBox.removeAllViews();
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

    // ------------------------------------------------------------------------------------------------
    // the map

    /**
     * Where to stand, north up: you in the middle, the strip shaded with its centre line dashed, the nearest point of the
     * line and the way to it, the plane where it is now with an arrow its way (at the edge, pointing in, if it's off
     * the map), and a scale.
     */
    static final class MiniMap extends View {
        private PlaneTransits.Pass s;
        private final float dn;
        private final Paint strip = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), you = new Paint(Paint.ANTI_ALIAS_FLAG),
                plane = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), walk = new Paint(Paint.ANTI_ALIAS_FLAG),
                grid = new Paint(Paint.ANTI_ALIAS_FLAG);

        MiniMap(Context c) {
            super(c);
            dn = c.getResources().getDisplayMetrics().density;
            strip.setColor(0x55FF9800);
            line.setColor(0xFFE65100);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2 * dn);
            line.setPathEffect(new DashPathEffect(new float[]{8 * dn, 6 * dn}, 0));
            you.setColor(0xFF0277BD);
            plane.setColor(0xFF1C1B1A);
            text.setColor(0xFF6D5A4B);
            text.setTextSize(11 * dn);
            walk.setColor(0xFF2E7D32);
            walk.setStyle(Paint.Style.STROKE);
            walk.setStrokeWidth(2.5f * dn);
            walk.setStrokeCap(Paint.Cap.ROUND);
            grid.setColor(0xFFF3E3CC);
            grid.setStyle(Paint.Style.STROKE);
            grid.setStrokeWidth(dn);
            setContentDescription("A map of where to stand: you, the strip the plane crosses from, and the plane");
        }

        void show(PlaneTransits.Pass p) {
            s = p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
            c.drawColor(0xFFFFFBF3);
            if (s == null) return;
            // the scale: the strip and its nearest point well in, at least 300 m across the shorter side
            double reach = Math.max(150, 1.25 * Math.max(Math.hypot(s.qE, s.qN) + s.halfWidthM, 2 * s.halfWidthM));
            double ppm = Math.min(w, h) / 2 / reach;
            // rings every so many metres
            double step = nice(reach / 2);
            for (int k = 1; k <= 3; k++) c.drawCircle(cx, cy, (float) (k * step * ppm), grid);
            // the strip: a wide band along the line through its nearest point
            float qx = (float) (cx + s.qE * ppm), qy = (float) (cy - s.qN * ppm);
            float lx = (float) s.lineE, ly = (float) -s.lineN;
            float far = (float) (2 * Math.max(w, h));
            Paint band = new Paint(strip);
            band.setStyle(Paint.Style.STROKE);
            band.setStrokeWidth((float) Math.max(3 * dn, 2 * s.halfWidthM * ppm));
            c.drawLine(qx - lx * far, qy - ly * far, qx + lx * far, qy + ly * far, band);
            c.drawLine(qx - lx * far, qy - ly * far, qx + lx * far, qy + ly * far, line);
            // the way to the line
            if (Math.hypot(s.qE, s.qN) > 0.3 * s.halfWidthM) c.drawLine(cx, cy, qx, qy, walk);
            // you
            c.drawCircle(cx, cy, 7 * dn, you);
            c.drawText("you", cx + 9 * dn, cy + 4 * dn, text);
            // the plane, its way
            float px = (float) (cx + s.nowE * ppm), py = (float) (cy - s.nowN * ppm);
            boolean off = px < 12 * dn || py < 12 * dn || px > w - 12 * dn || py > h - 12 * dn;
            if (off) {
                // at the edge, towards it
                double dx = px - cx, dy = py - cy, k = Math.min((w / 2 - 14 * dn) / Math.max(1e-6, Math.abs(dx)), (h / 2 - 14 * dn) / Math.max(1e-6, Math.abs(dy)));
                px = (float) (cx + dx * k);
                py = (float) (cy + dy * k);
            }
            double a = Math.toRadians(s.nowTrackDeg);
            float ux = (float) Math.sin(a), uy = (float) -Math.cos(a), sz = (off ? 8 : 11) * dn;
            Path arrow = new Path();
            arrow.moveTo(px + ux * sz, py + uy * sz);
            arrow.lineTo(px - ux * sz * 0.7f - uy * sz * 0.6f, py - uy * sz * 0.7f + ux * sz * 0.6f);
            arrow.lineTo(px - ux * sz * 0.3f, py - uy * sz * 0.3f);
            arrow.lineTo(px - ux * sz * 0.7f + uy * sz * 0.6f, py - uy * sz * 0.7f - ux * sz * 0.6f);
            arrow.close();
            c.drawPath(arrow, plane);
            String pl = off ? String.format(Locale.US, "plane %.0f km", Math.hypot(s.nowE, s.nowN) / 1000) : "plane";
            c.drawText(pl, Math.max(2, Math.min(w - text.measureText(pl) - 2, px + 10 * dn)), Math.max(12 * dn, Math.min(h - 4, py - 8 * dn)), text);
            // north, and the scale
            c.drawText("N ↑", w - 34 * dn, 16 * dn, text);
            float bar = (float) (step * ppm);
            c.drawLine(10 * dn, h - 12 * dn, 10 * dn + bar, h - 12 * dn, walk);
            c.drawText(PlaneTransits.metres(step), 10 * dn, h - 18 * dn, text);
        }

        /** A round number of metres near {@code m}: 1, 2 or 5 times a power of ten. */
        static double nice(double m) {
            double p = Math.pow(10, Math.floor(Math.log10(Math.max(1, m))));
            double f = m / p;
            return (f < 1.5 ? 1 : f < 3.5 ? 2 : 5) * p;
        }
    }
}
