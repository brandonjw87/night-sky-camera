package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.SizeF;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CameraModel;
import com.brandon.nightsky.processing.Contrails;
import com.brandon.nightsky.processing.Figures;
import com.brandon.nightsky.processing.GpsClock;
import com.brandon.nightsky.processing.InView;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyPointer;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarFacts;
import com.brandon.nightsky.processing.StarLock;
import com.brandon.nightsky.processing.WorldFacts;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sky Window (3.3): hold the phone up and the screen is a window on the sky. The main camera's picture, with
 * everything in it named and drawn where it is: the stars and the constellations' figures, the planets, the Moon in its
 * phase, the galaxies and clusters, the black holes nobody can see, the spacecraft leaving the Solar System, the radiant
 * of a meteor shower, the space stations as they fly over. Point it at the ground and the sky on the other side of the
 * Earth shows through it. Tap anything for its story, when it rises and sets, how far its light has come.
 * <p>
 * Where the phone points comes from its rotation sensors ({@link SkyWindow}): the gyro, gravity and the compass. The
 * compass is the weak one (a car, a railing, the phone's own magnets pull it off by degrees), so at night, whenever the
 * phone is held still, the camera's own frame is plate-solved ({@link SkyCamera}, {@link StarLock}) and the labels move
 * onto the stars: from then the gyro carries the lock, and the compass no longer moves it. By night the picture is the
 * camera's RAW frame stretched to show the stars an eighth of a second catches, put on the screen where the phone was
 * while it was exposed, so it never lags behind the drawing.
 * <p>
 * Find steers the phone to anything (an arrow, then a ring, then a buzz); the Moon and Jupiter, once in the 5x camera's
 * frame, go straight on to the Moonshot or Jupiter's moons. Time travel slides the sky twelve hours either way; red keeps
 * your eyes used to the dark.
 * <p>
 * Sky Hunt (3.4) plays in the window: hold its middle on something not yet in the collection (or one of tonight's
 * missions) and a ring fills; a second later it's caught as a card ({@link SkyHunt}), with a snapshot of the window, its
 * points (double when the star lock checks the catch), and a banner for what it earned.
 * <p>
 * The Sky tab (3.5) makes it one of the app's three tabs ({@link Tabs}) and sharpens it: the place from the GPS itself
 * (a fix a second while the window shows, within a few metres, which puts a space station where it truly is) and the
 * phone's clock checked against GPS time ({@link GpsClock}); every star the camera caught in the lock's frame circled,
 * and named when it has a name; In view now, everything on the screen sorted into kinds ({@link InView}) with where the
 * window points to a tenth of a degree; and fuller cards: a star's size, brightness and heat next to the Sun's
 * ({@link StarFacts}), a planet's size, moons, day and year, the Moon's distance tonight, a satellite's height and speed
 * and when it will fly into the Earth's shadow ({@link WorldFacts}).
 */
public final class SkyWindowActivity extends Activity implements SkyCamera.Listener, SkyCamera.Pose, SensorEventListener {
    /** What to find when opened ("the Moon", "Jupiter"), and the screen it was opened from ("moon", "jupiter"). */
    static final String EXTRA_FIND = "find", EXTRA_FROM = "from";
    /** A space station alert (3.6) opened the window: the station (NORAD number) and when its pass starts (Unix ms). */
    static final String EXTRA_STATION = "station", EXTRA_STATION_AT = "stationAt";
    static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GREY = 0xFFB0BEC5, DIM = 0xFF78909C, CARD = 0xF0101418, LINE = 0xFF37474F,
            GREEN = 0xFF69F0AE, FIGURE = 0xFF90CAF9, NORTH = 0xFFFF8A65;
    private static final int REQ_PERMS = 33, REQ_PRECISE = 34;
    /** On it: within this of the middle (degrees); for the 5x, well inside its frame. */
    static final double GOT_DEG = 2.5;
    /** How often the guide's ring and arrow pulse when nothing else redraws the window (ms). */
    static final long PULSE_MS = 40;
    static final float MIN_ZOOM = 0.5f, MAX_ZOOM = 8f;
    /** Sky Hunt: a star lock this recent checks a catch (ms); a catch's banner and its burst (ms); a new card's colour. */
    static final long LOCK_TRUST_MS = 10 * 60_000L, BANNER_MS = 5000, BURST_MS = 800;
    static final int HUNT = 0xFF4DD0E1;
    /** The Sky tab (3.5): the rings round the stars the camera sees, and the cards' facts; how long a lock's rings stay (ms). */
    static final int RING = 0xFF80DEEA, FACTS = 0xFFB3E5FC;
    static final long RING_MS = 3 * 60_000L;
    /** A GPS fix this recent is the place now (ms of uptime); the place is saved this often from the GPS (ms). */
    static final long GPS_FRESH_MS = 15_000, GPS_SAVE_MS = 60_000;
    /** The picture's mesh: how finely the lens's distortion is followed. */
    static final int MESH_W = 16, MESH_H = 12;
    private static final double[] I3 = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    private Prefs prefs;
    private SharedPreferences opts;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread work;
    private Handler wh;

    // the sky
    Locator.Place place;
    double decl;
    volatile SkyWindow.Catalogue catalogue;
    volatile SkyWindow.Sky sky;
    volatile List<SkyWindow.Item> sats = new ArrayList<SkyWindow.Item>();
    /** The planes overhead (3.8, the Plane Spotter), placed every second from the open ADS-B networks' last answer. */
    volatile List<SkyWindow.Item> planes = new ArrayList<SkyWindow.Item>();
    /** Today's contrails, from the forecast's levels (null: none), for the planes' cards. */
    volatile Contrails.Outlook contrails;
    long contrailsMs;
    /** The station an alert is about (0: none): its pass's card shown, and Find turned to it as soon as it's up. */
    volatile int waitNorad;
    volatile long waitAtMs;
    volatile long satsMs;
    volatile List<SatCatalog.Sat> brightSats;
    volatile List<SkyWindow.Pass> passes = new ArrayList<SkyWindow.Pass>();
    /** The 5x camera's field (degrees: across the screen and up it), NaN unknown. */
    volatile double teleW = Double.NaN, teleH = Double.NaN;

    // where the phone points
    private SensorManager sm;
    private Sensor gameSensor, rvSensor;
    volatile SkyWindow.Readings readings = new SkyWindow.Readings();
    private final float[] rvM = new float[9], gM = new float[9];
    volatile boolean haveRv, gameMode;
    /** The compass's offset from the gyro's own north (degrees), and whether a lock has fixed it. */
    volatile double yawDeg = Double.NaN;
    volatile boolean yawFrozen;
    /** The lock's correction (east-north-up), the lock, when, and the tries. */
    volatile double[] C = I3;
    StarLock.Fix fix;
    long fixMs;
    /** 3.12 Mars goes backwards: the Paths chip and Mars measured in the window. */
    MarsUi marsUi;
    /** 3.12 Sky Window: whole days on top of the slider's 12 hours, the day steps and Coming up, Line up, Red after dark. */
    long dayMs;
    TimeTravelUi timeTravel;
    LineUpUi lineUp;
    NightRed nightRed;
    /** 3.12 Deep sky: the galaxies, clusters and nebulae at their real size, the Milky Way's band, Where in our galaxy? */
    DeepSkyUi deepSky;
    int lockTries, lockFails;

    // the camera
    SkyCamera camera;
    TextureView texture;
    volatile SkyCamera.Frame picture;
    SkyCamera.Frame lastFrame;
    CameraModel camModel;
    int rawW, rawH;
    volatile int sensorOrientation = 90;
    boolean cameraFailed;
    int cameraRetries;
    String cameraWhy = "";

    // the screen
    FrameLayout root, overlay;
    WindowView window;
    TextView pill, caption, sub, tipView, timeLabel;
    boolean tipGoing;
    /** The bars at the top and the bottom, whose space the sky's labels leave clear. */
    LinearLayout topBar, bottomBar;
    Button bFind, bTime, bCam, bXray, bRed, bShoot;
    LinearLayout timeBox, cardBox, findBox, findList;
    ScrollView findScroll;
    TextView cardTitle, cardLine, cardAbout, cardStory, cardRise;
    Button cardFind, cardShoot;
    SeekBar slider;

    // what's chosen
    float zoom = 1f;
    boolean camOn = true, red, xray;
    volatile long offsetMs;
    SkyWindow.Item target, selected;
    int selectedStar = -1;
    String from = "", findName = "";
    boolean gotTarget, askedPerms;
    long gotAtMs;
    /** What the caption shows, so it changes only when it must. */
    String captionText = "", subText = "";
    long captionMs;
    /** The window as last drawn (for taps and the robots). */
    volatile SkyWindow.View lastView;

    // Sky Hunt (3.4): the collection, every card, the middle held on one, the last catch
    SkyHunt hunt;
    volatile SkyHunt.Deck deck;
    final SkyHunt.Hold hold = new SkyHunt.Hold();
    /** What the middle is on to catch (null: nothing new there), how far along its catch is, and a catch being made. */
    SkyHunt.Aim aiming;
    double aimProgress;
    boolean catching;
    /** The last catch (for the robots), and when its burst began (uptime ms; 0: none). */
    SkyHunt.Outcome lastCatch;
    long burstMs;
    /**
     * (3.11) A finished tour's card's banner stays up its full time: until then (uptime ms) a catch made meanwhile is saved
     * at once but waits, with its snapshot, for its banner after the tour's (the latest one, if more). When the banner up
     * now goes (uptime ms).
     */
    long tourBannerUntil, bannerUntil;
    SkyHunt.Outcome waiting;
    Bitmap waitingSnap;
    /** Drawing the window for a catch's snapshot: no ring, no catching. */
    boolean snapping;
    Button bHunt;
    /** Snap (3.6): saves the window as it is, names and all, to the gallery; for a few seconds after, it shares it. */
    Button bSnap;
    android.net.Uri snapUri;
    long snapUntil;
    LinearLayout banner;
    ImageView bannerArt;
    TextView bannerTitle, bannerLines;
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() {
            if (waiting != null) {
                showWaiting(); // (3.11) a catch that waited for a tour's card's banner: its banner now
                return;
            }
            if (banner != null) banner.setVisibility(View.GONE);
            window.invalidate();
        }
    };

    // the Sky tab (3.5)
    /** The tabs along the bottom, and the bottom's bar with them. */
    LinearLayout tabs, dock;
    /** GPS time against the phone's clock: from fixes stamped when they were taken, and from fixes stamped on arrival. */
    final GpsClock gpsClock = new GpsClock(), roughClock = new GpsClock(true);
    /** The GPS while the window shows (precise location allowed): listening, its satellites (used, seen; -1 unknown). */
    private LocationManager lm;
    private LocationListener gpsListener;
    private GnssStatus.Callback gnssCallback;
    boolean gpsOn;
    int gnssUsed = -1, gnssSeen = -1;
    /** When the last GPS fix came, and when the place was last saved from one (uptime ms; 0: never). */
    long gpsFixUp, gpsSavedUp;
    /** The stars the camera caught in the lock's frame (by catalogue index), and how many. */
    volatile boolean[] seenStars;
    int seenCount;
    /** In view now: its chip, its panel and list, the last list made. */
    Button bInView;
    LinearLayout inViewBox, inViewList;
    ScrollView inViewScroll;
    InView inView;
    TextView cardFacts;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        opts = getSharedPreferences("sky_window", MODE_PRIVATE);
        red = opts.getBoolean("red", false);
        xray = opts.getBoolean("xray", false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        Intent in = getIntent();
        if (in != null) {
            String f = in.getStringExtra(EXTRA_FIND);
            findName = f != null ? f : "";
            String fr = in.getStringExtra(EXTRA_FROM);
            from = fr != null ? fr : "";
            waitNorad = in.getIntExtra(EXTRA_STATION, 0);
            waitAtMs = in.getLongExtra(EXTRA_STATION_AT, 0);
        }
        place = Locator.best(this, prefs);
        decl = Locator.declination(place);
        hunt = Hunt.load(this);
        work = new HandlerThread("sky-window");
        work.start();
        wh = new Handler(work.getLooper());
        build();
        loadSky();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        texture = new TextureView(this);
        root.addView(texture, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        window = new WindowView(this);
        root.addView(window, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        window.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || bt - t != ob - ot) layoutTexture();
            }
        });
        overlay = new FrameLayout(this);
        root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                // the sides and the top kept clear; the tabs reach the bottom edge and keep the gesture bar's room themselves
                v.setPadding(i.left, i.top, i.right, 0);
                if (tabs != null) tabs.setPadding(0, 0, 0, i.bottom);
                for (View box : new View[]{findBox, inViewBox}) {
                    if (box == null) continue;
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
                    lp.bottomMargin = dp(150 + Tabs.HEIGHT_DP) + i.bottom;
                    box.setLayoutParams(lp);
                }
                return WindowInsets.CONSUMED;
            }
        });

        // the top: done, and how sure the labels are
        LinearLayout top = topBar = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(8), dp(10), dp(4));
        Button done = chip("Done", false);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(done, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pill = text("", 13, GREY, false);
        pill.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(0xB0000000);
        pg.setCornerRadius(dp(16));
        pill.setBackground(pg);
        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // where you are, the clock, where the window points, and everything in view
                if (inViewBox.getVisibility() == View.VISIBLE) {
                    closeInView();
                } else {
                    showInView();
                    // the second line said "Rough place: tap for precise GPS": the tap asks for it too
                    if (!precise() && place != null) askPrecise();
                }
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp.leftMargin = dp(8);
        top.addView(pill, plp);
        bSnap = chip("Snap", false);
        bSnap.setContentDescription("Snap: save the view with its names as a photo");
        bSnap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (snapUri != null && SystemClock.uptimeMillis() < snapUntil) shareSnap();
                else snap();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = dp(8);
        top.addView(bSnap, slp);
        bHunt = chip("Hunt", false);
        bHunt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Family Hunt (3.10): with two hunters or more, who's hunting (or the album)
                if (!FamilyBanner.pick(SkyWindowActivity.this)) openHunt();
            }
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(6);
        top.addView(bHunt, hlp);
        overlay.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        // the top wraps to more lines as it says more (the lock, the GPS, the clock): the panels start under it
        top.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (b - t == ob - ot) return;
                v.post(new Runnable() {
                    @Override
                    public void run() {
                        underTop();
                    }
                });
            }
        });

        // Sky Hunt's banner for a catch, under the top: the card, what it earned (a tap opens the collection)
        banner = card();
        LinearLayout brow = new LinearLayout(this);
        brow.setOrientation(LinearLayout.HORIZONTAL);
        brow.setGravity(Gravity.CENTER_VERTICAL);
        bannerArt = new ImageView(this);
        brow.addView(bannerArt, new LinearLayout.LayoutParams(dp(76), dp(76)));
        LinearLayout bcol = new LinearLayout(this);
        bcol.setOrientation(LinearLayout.VERTICAL);
        bannerTitle = text("", 18, GOLD, true);
        bannerLines = text("", 14, WHITE, false);
        bcol.addView(bannerTitle);
        bcol.addView(bannerLines, gap(3));
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bclp.leftMargin = dp(12);
        brow.addView(bcol, bclp);
        banner.addView(brow);
        banner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHunt();
            }
        });
        banner.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        blp.setMargins(dp(12), dp(58), dp(12), 0);
        overlay.addView(banner, blp);

        // the first-time tip, in the middle
        tipView = text("Hold the phone up like a window on the sky.\nTap anything for its story. Pinch to zoom.", 16, WHITE, true);
        tipView.setGravity(Gravity.CENTER);
        tipView.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable tg = new GradientDrawable();
        tg.setColor(0xC0000000);
        tg.setCornerRadius(dp(14));
        tipView.setBackground(tg);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        tlp.topMargin = dp(120);
        overlay.addView(tipView, tlp);
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                hideTip();
            }
        }, 6500);

        // the bottom: what's in the middle, the 5x, the time slider, the card, the chips
        LinearLayout bottom = bottomBar = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), dp(4), dp(12), dp(10));
        caption = text("", 20, WHITE, true);
        caption.setGravity(Gravity.CENTER_HORIZONTAL);
        sub = text("", 14, GREY, false);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.addView(caption, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(sub, gap(2));
        bShoot = button("Shoot it with the 5x", true);
        bShoot.setVisibility(View.GONE);
        bShoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SkyWindow.Item t = target != null ? target : selected;
                if (t != null) shoot(t);
            }
        });
        bottom.addView(bShoot, gap(8));

        timeBox = card();
        timeLabel = text("Now", 15, GOLD, true);
        timeBox.addView(timeLabel);
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        slider = new SeekBar(this);
        slider.setMax(1440);
        slider.setProgress(720);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                setOffset(dayMs + (p - 720) * 60_000L); // 3.12 Time travel: the day steps' days on top
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        trow.addView(slider, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button now = chip("Now", false);
        now.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                slider.setProgress(720);
                setOffset(0);
            }
        });
        trow.addView(now);
        timeBox.addView(trow, gap(4));
        timeBox.setVisibility(View.GONE);
        bottom.addView(timeBox, gap(8));

        cardBox = card();
        cardTitle = text("", 20, GOLD, true);
        cardLine = text("", 14, GREY, false);
        cardAbout = text("", 15, WHITE, false);
        cardFacts = text("", 14, FACTS, false);
        cardStory = text("", 15, WHITE, false);
        cardRise = text("", 14, GREY, false);
        cardBox.addView(cardTitle);
        cardBox.addView(cardLine, gap(2));
        cardBox.addView(cardAbout, gap(8));
        cardBox.addView(cardFacts, gap(6));
        cardBox.addView(cardStory, gap(6));
        cardBox.addView(cardRise, gap(6));
        LinearLayout crow = new LinearLayout(this);
        crow.setOrientation(LinearLayout.HORIZONTAL);
        cardFind = button("Find it", false);
        cardShoot = button("Shoot it with the 5x", true);
        Button cardClose = button("Close", false);
        crow.addView(cardFind, weight());
        crow.addView(cardShoot, weight());
        crow.addView(cardClose, weight());
        cardBox.addView(crow, gap(10));
        cardFind.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selected != null) setTarget(selected);
                closeCard();
            }
        });
        cardShoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selected != null) shoot(selected);
            }
        });
        cardClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeCard();
            }
        });
        cardBox.setVisibility(View.GONE);
        bottom.addView(cardBox, gap(8));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bInView = chip("In view", false);
        bFind = chip("Find", false);
        bTime = chip("Time", false);
        bCam = chip("Camera", true);
        bXray = chip("X-ray", xray);
        bRed = chip("Red", red);
        for (Button b : new Button[]{bInView, bFind, bTime, bCam, bXray, bRed}) {
            b.setPadding(dp(6), dp(8), dp(6), dp(8));
            b.setMaxLines(1);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(2);
            lp.rightMargin = dp(2);
            bar.addView(b, lp);
        }
        bottom.addView(bar, gap(10));
        bInView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (inViewBox.getVisibility() == View.VISIBLE) closeInView();
                else showInView();
            }
        });
        bFind.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (findBox.getVisibility() == View.VISIBLE) findBox.setVisibility(View.GONE);
                else {
                    closeInView();
                    showFind();
                }
            }
        });
        bTime.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = timeBox.getVisibility() != View.VISIBLE;
                timeBox.setVisibility(show ? View.VISIBLE : View.GONE);
                chipStyle(bTime, show || offsetMs != 0);
            }
        });
        bCam.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setCamera(!camOn);
            }
        });
        bXray.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                xray = !xray;
                opts.edit().putBoolean("xray", xray).apply();
                chipStyle(bXray, xray);
                toast(xray ? "X-ray: the pulsars, the exploded stars, the stars with planets and the messages we've sent, all marked"
                        : "X-ray off");
                placeSky();
            }
        });
        bRed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                red = !red;
                opts.edit().putBoolean("red", red).apply();
                chipStyle(bRed, red);
                applyRed();
            }
        });
        // under it, the tabs (3.5): Photos, Sky (this), Hunt
        dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tabs = Tabs.bar(this, Tabs.SKY, GOLD, GREY, 0xE6000000, false);
        dock.addView(tabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        overlay.addView(dock, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Find's list, over the top half
        findBox = card();
        LinearLayout fhead = new LinearLayout(this);
        fhead.setOrientation(LinearLayout.HORIZONTAL);
        fhead.setGravity(Gravity.CENTER_VERTICAL);
        TextView ft = text("Find", 20, GOLD, true);
        fhead.addView(ft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button fclose = chip("Close", false);
        fclose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                findBox.setVisibility(View.GONE);
            }
        });
        fhead.addView(fclose);
        findBox.addView(fhead);
        findScroll = new ScrollView(this);
        findList = new LinearLayout(this);
        findList.setOrientation(LinearLayout.VERTICAL);
        findScroll.addView(findList);
        findBox.addView(findScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        findBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        flp.setMargins(dp(12), dp(64), dp(12), dp(150 + Tabs.HEIGHT_DP));
        overlay.addView(findBox, flp);

        // In view now (3.5): where you are and where the window points, then everything on the screen, by kind
        inViewBox = card();
        LinearLayout ihead = new LinearLayout(this);
        ihead.setOrientation(LinearLayout.HORIZONTAL);
        ihead.setGravity(Gravity.CENTER_VERTICAL);
        ihead.addView(text("In view now", 20, GOLD, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button iclose = chip("Close", false);
        iclose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeInView();
            }
        });
        ihead.addView(iclose);
        inViewBox.addView(ihead);
        inViewScroll = new ScrollView(this);
        inViewList = new LinearLayout(this);
        inViewList.setOrientation(LinearLayout.VERTICAL);
        inViewScroll.addView(inViewList);
        inViewBox.addView(inViewScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        inViewBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ilp.setMargins(dp(12), dp(64), dp(12), dp(150 + Tabs.HEIGHT_DP));
        overlay.addView(inViewBox, ilp);

        // 3.10 Meteor Watch: its chip, panel and tally over the window, and the swipes on it (all in MeteorWatchUi)
        MeteorWatchUi.attach(this);
        // 3.11 star-hop tours: the Tours chip after Find, the tour's card over the caption, its hops on the sky (all in TourUi)
        TourUi.attach(this);
        // 3.12 Mars goes backwards: the Paths chip (its own row over the chips), the loops on the sky, Mars measured in a locked frame (all in MarsUi)
        marsUi = MarsUi.attach(this);
        // 3.12 Sky Window: the day steps and Coming up under Time, Line up on a bright light, Red after dark on the Red chip
        timeTravel = TimeTravelUi.attach(this);
        lineUp = LineUpUi.attach(this);
        nightRed = NightRed.attach(this);
        deepSky = DeepSkyUi.attach(this); // 3.12 Deep sky: the shapes, the band, the card's Where in our galaxy?

        applyRed();
        hideBars();
        updatePill();
        updateHuntChip();
    }

    /** The status and navigation bars out of the way: a window on the sky has no frame. A swipe brings them back. */
    private void hideBars() {
        try {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (RuntimeException ignored) {
            // a window without a controller yet: the bars stay
        }
    }

    /** Red at night: everything on the screen in red, and dimmer, so your eyes stay used to the dark. */
    void applyRed() { // 3.12 Red after dark: NightRed calls it too
        if (red) {
            Paint p = new Paint();
            p.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    0.30f, 0.59f, 0.11f, 0, 0,
                    0, 0, 0, 0, 0,
                    0, 0, 0, 0, 0,
                    0, 0, 0, 1, 0}));
            root.setLayerType(View.LAYER_TYPE_HARDWARE, p);
        } else {
            root.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = red ? NightRed.BRIGHTNESS : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; // 3.12: a tenth (was 0.15)
        getWindow().setAttributes(lp);
    }

    /** The camera's picture sized to fill the screen (cropped at the sides), and zoomed with the drawing. */
    void layoutTexture() {
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0 || rawW <= 0 || rawH <= 0) return;
        double k = scale(w, h);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) Math.round(rawH * k), (int) Math.round(rawW * k), Gravity.CENTER);
        texture.setLayoutParams(lp);
        texture.setScaleX(zoom);
        texture.setScaleY(zoom);
    }

    /** Screen pixels a RAW pixel spans at 1x: the camera's picture (upright, its long side up the screen) covering the screen. */
    private double scale(int w, int h) {
        return Math.max((double) h / rawW, (double) w / rawH);
    }

    /** The window's focal length (screen pixels) at 1x: the camera's, as the picture fills the screen; else a 66° view. */
    double f1() {
        int w = window.getWidth(), h = window.getHeight();
        if (camModel != null && rawW > 0 && rawH > 0) return camModel.fx * scale(w, h);
        return (h / 2.0) / Math.tan(Math.toRadians(33));
    }

    // ------------------------------------------------------------------------------------------------
    // the sky (worker thread)

    /** The stars, the sky now, the satellites and the 5x camera's field, on the worker. */
    private void loadSky() {
        final Context ctx = getApplicationContext();
        wh.post(new Runnable() {
            @Override
            public void run() {
                BrightStars stars = SkyCatalog.get(ctx);
                DeepSkyUi.load(ctx); // 3.12 Deep sky: OpenNGC's list and the Milky Way's band, before the sky is placed
                catalogue = new SkyWindow.Catalogue(stars);
                Hunt.adopt(catalogue);
                Locator.Place p = place;
                SkyCamera cam = camera;
                if (cam != null && p != null) cam.setSky(stars, p.latDeg, p.lonDeg);
                placeSkyNow();
                deck = Hunt.deck(ctx);
                tele(ctx);
                satellitesNow(ctx);
                huntMissions(ctx);
            }
        });
    }

    /** The 5x camera's field of view, for its frame on the window. */
    private void tele(Context ctx) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            MoonCamera.Lens l = cm != null ? MoonCamera.choose(cm) : null;
            if (l == null || l.eqMm < 60) return;
            SizeF phys = l.cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            double f = l.focalMm;
            if (l.zoomed) {
                // the main camera zoomed: its own field, five times narrower
                f = l.focalMm * 5;
            }
            if (phys == null || f <= 0) return;
            double longMm = Math.max(phys.getWidth(), phys.getHeight()), shortMm = Math.min(phys.getWidth(), phys.getHeight());
            teleW = 2 * Math.toDegrees(Math.atan(shortMm / 2 / f));
            teleH = 2 * Math.toDegrees(Math.atan(longMm / 2 / f));
        } catch (Exception | LinkageError e) {
            android.util.Log.w("NightSky", "sky window: no 5x field", e);
        }
    }

    /** The satellites' catalogue (cached; read here), the bright ones to place every second, and the stations' passes. */
    private void satellitesNow(Context ctx) {
        Locator.Place p = place;
        if (p == null) return;
        try {
            SatCatalog cat = Satellites.catalogNow(ctx);
            if (cat == null) return;
            long now = System.currentTimeMillis();
            brightSats = SkyWindow.brightSats(cat.all(), Astro.jdUtc(now));
            passes = SkyWindow.stationPasses(cat.all(), p.latDeg, p.lonDeg, now, 24);
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (findBox.getVisibility() == View.VISIBLE) showFind();
                    stationWait();
                }
            });
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "sky window satellites", e);
        }
    }

    /**
     * Sky Hunt: tonight's missions, when tonight's aren't made yet (on the worker, once the station passes are known; the
     * collection itself is changed on the main thread).
     */
    private void huntMissions(Context ctx) {
        final String night = com.brandon.nightsky.processing.Quests.dayOf(QuestBook.now(), TimeZone.getDefault()); // 3.12 Sky Quests: today's
        SkyHunt h = hunt;
        if (h == null || QuestBook.current(h, QuestBook.now())) return;
        final List<SkyHunt.Mission> ms = Hunt.missionsFor(ctx, night, place, passes);
        if (ms == null) return;
        main.post(new Runnable() {
            @Override
            public void run() {
                SkyHunt hh = hunt;
                if (hh == null || isFinishing()) return;
                hh.setNight(night, ms);
                Hunt.save(SkyWindowActivity.this, hh);
                updateHuntChip();
            }
        });
    }

    /** Places the sky again, at the window's time (any thread). */
    void placeSky() {
        wh.removeCallbacks(placeTask);
        wh.post(placeTask);
    }

    private final Runnable placeTask = new Runnable() {
        @Override
        public void run() {
            placeSkyNow();
        }
    };

    private void placeSkyNow() {
        Locator.Place p = place;
        SkyWindow.Catalogue c = catalogue;
        if (p == null || c == null) return;
        try {
            final SkyWindow.Sky s = SkyWindow.sky(c, now() + offsetMs, p.latDeg, p.lonDeg, xray);
            if (offsetMs == 0) Foils.watch(s); // foils (3.11): what makes a catch a foil now
            main.post(new Runnable() {
                @Override
                public void run() {
                    adopt(s);
                }
            });
        } catch (RuntimeException e) {
            android.util.Log.w("NightSky", "sky window sky", e);
        }
    }

    /** A new placing of the sky (main thread): the target and the card carried over by name. */
    private void adopt(SkyWindow.Sky s) {
        sky = s;
        if (!findName.isEmpty()) {
            SkyWindow.Item t = findItem(s, findName);
            if (t != null) {
                findName = "";
                setTarget(t);
            }
        }
        if (target != null && !target.moving()) { // 3.12 Time travel: a planet followed to another day (was: no fixed direction only)
            SkyWindow.Item t = s.find(target.name);
            if (t != null) target = t;
        }
        if (selected != null && !selected.moving()) {
            SkyWindow.Item t = s.find(selected.name);
            if (t != null) selected = t;
        }
        updatePill();
        window.invalidate();
    }

    static SkyWindow.Item findItem(SkyWindow.Sky s, String name) {
        if (s == null || name == null) return null;
        for (SkyWindow.Item t : s.items) if (t.name.equalsIgnoreCase(name)) return t;
        String n = name.toLowerCase(Locale.US).replace("the ", "");
        for (SkyWindow.Item t : s.items) if (t.name.toLowerCase(Locale.US).replace("the ", "").equals(n)) return t;
        return null;
    }

    /** Every second: the satellites where they are. Every 20 seconds: the sky placed again. */
    private final Runnable satTick = new Runnable() {
        @Override
        public void run() {
            Locator.Place p = place;
            List<SatCatalog.Sat> b = brightSats;
            if (p != null && b != null && offsetMs == 0) {
                try {
                    long now = now();
                    // from the GPS's height when it has one: a space station's place hangs on where you stand
                    List<SkyWindow.Item> s = SkyWindow.satellites(b, p.latDeg, p.lonDeg, heightKm(p), now);
                    sats = s;
                    Foils.watchStations(b, p.latDeg, p.lonDeg, heightKm(p), now); // foils (3.11): a station about to fade
                    satsMs = now;
                    // an alert's station: Find turns to it the moment it's up
                    if (waitNorad != 0) {
                        for (SkyWindow.Item it : s) {
                            if (it.norad == waitNorad) {
                                main.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        stationWait();
                                    }
                                });
                                break;
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "sky window satellites", e);
                }
            } else if (offsetMs != 0) {
                sats = new ArrayList<SkyWindow.Item>();
            }
            // the planes (3.8): only now, not in time travel
            if (p != null && offsetMs == 0 && PlaneData.allowed(SkyWindowActivity.this)) {
                try {
                    long now = now();
                    PlaneData.refresh(SkyWindowActivity.this, p.latDeg, p.lonDeg, false, null);
                    planes = SkyWindow.planes(PlaneData.planes, PlaneData.routes(), p.latDeg, p.lonDeg, heightKm(p) * 1000, now);
                    // the contrails, from the forecast's high levels (read again every ten minutes)
                    if (now - contrailsMs > 10 * 60_000L) {
                        contrailsMs = now;
                        String j = Forecasts.json(SkyWindowActivity.this, p.latDeg, p.lonDeg);
                        contrails = j == null ? null : Contrails.fromOpenMeteo(j, now);
                    }
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "sky window planes", e);
                }
            } else {
                planes = new ArrayList<SkyWindow.Item>();
            }
            wh.postDelayed(this, 1000);
        }
    };

    private final Runnable skyTick = new Runnable() {
        @Override
        public void run() {
            placeSkyNow();
            wh.postDelayed(this, 20_000);
        }
    };

    // ------------------------------------------------------------------------------------------------
    // the lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        // the gyro's own north may start afresh: a new lock is needed
        readings = new SkyWindow.Readings();
        yawDeg = Double.NaN;
        yawFrozen = false;
        C = I3;
        fix = null;
        lockFails = 0;
        cameraRetries = 0;
        startSensors();
        boolean camOk = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if ((!camOk || !Locator.allowed(this)) && !askedPerms) {
            askedPerms = true;
            List<String> want = new ArrayList<String>();
            if (!camOk) want.add(Manifest.permission.CAMERA);
            if (!Locator.allowed(this)) {
                // precise for the GPS (3.5); Android lets him choose approximate instead
                want.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                want.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
            requestPermissions(want.toArray(new String[0]), REQ_PERMS);
        }
        if (camOk && camOn) startCamera();
        freshPlace();
        startGps();
        wh.removeCallbacks(satTick);
        wh.removeCallbacks(skyTick);
        wh.postDelayed(satTick, 300);
        wh.postDelayed(skyTick, 20_000);
        updatePill();
        // Sky Hunt: the collection as the collection's screen left it, and a new night's missions
        hunt = Hunt.load(this);
        hold.reset();
        aiming = null;
        catching = false;
        updateHuntChip();
        if (deck != null) {
            wh.post(new Runnable() {
                @Override
                public void run() {
                    huntMissions(getApplicationContext());
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == REQ_PRECISE) {
            startGps();
            updatePill();
            if (inViewBox.getVisibility() == View.VISIBLE) showInView();
            return;
        }
        if (code != REQ_PERMS) return;
        startGps();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (camOn) startCamera();
        } else {
            cameraWhy = "No camera: the drawn sky only (allow the camera in Settings > Apps > Night Sky)";
        }
        freshPlace();
        updatePill();
    }

    private boolean askedFix;

    /** A fresh fix: the sky again if the place moved. */
    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing() || gpsFresh()) return;
                Locator.Place old = place;
                place = p;
                decl = Locator.declination(p);
                SkyWindow.Catalogue c = catalogue;
                if (camera != null && c != null) camera.setSky(c.stars, p.latDeg, p.lonDeg);
                double moved = old == null ? 1e9 : 111.2 * Math.hypot(p.latDeg - old.latDeg, (p.lonDeg - old.lonDeg) * Math.cos(Math.toRadians(p.latDeg)));
                if (moved > 1) {
                    placeSky();
                    wh.post(new Runnable() {
                        @Override
                        public void run() {
                            satellitesNow(getApplicationContext());
                            if (deck != null) huntMissions(getApplicationContext());
                        }
                    });
                }
                updatePill();
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (waiting != null) showWaiting(); // (3.11) a catch waiting for its banner: its banner and the family's tally now
        hold.reset();
        aiming = null;
        stopGps();
        stopSensors();
        closeCamera();
        wh.removeCallbacks(satTick);
        wh.removeCallbacks(skyTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (work != null) work.quitSafely();
    }

    /** Brought back by a tab (3.5), maybe with something to find (Sky Hunt's Find). */
    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        if (in == null) return;
        if (timeTravel != null) timeTravel.onIntent(in); // 3.12 Time travel: a Coming up reminder's moment
        String fr = in.getStringExtra(EXTRA_FROM);
        if (fr != null) from = fr;
        int station = in.getIntExtra(EXTRA_STATION, 0);
        if (station != 0) {
            closeInView();
            findBox.setVisibility(View.GONE);
            closeCard();
            waitNorad = station;
            waitAtMs = in.getLongExtra(EXTRA_STATION_AT, 0);
            stationWait();
            return;
        }
        String f = in.getStringExtra(EXTRA_FIND);
        if (f == null || f.isEmpty()) return;
        closeInView();
        findBox.setVisibility(View.GONE);
        closeCard();
        SkyWindow.Item t = findItem(sky, f);
        if (t != null) {
            findName = "";
            setTarget(t);
        } else {
            // the sky isn't placed yet: found once it is
            findName = f;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the sensors

    private void startSensors() {
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;
        gameSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        rvSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        gameMode = gameSensor != null;
        haveRv = false;
        if (rvSensor != null) sm.registerListener(this, rvSensor, SensorManager.SENSOR_DELAY_GAME);
        if (gameSensor != null) sm.registerListener(this, gameSensor, SensorManager.SENSOR_DELAY_GAME);
        if (gameSensor != null && rvSensor == null) yawDeg = 0;
    }

    private void stopSensors() {
        if (sm != null) sm.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rvM, e.values);
            haveRv = true;
            if (!gameMode) {
                yawDeg = 0;
                readings.add(e.timestamp, toD(rvM));
                window.postInvalidateOnAnimation();
            }
        } else if (type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(gM, e.values);
            double[] g = toD(gM);
            if (haveRv && !yawFrozen) {
                // the compass's north against the gyro's own: the twist about the vertical between the two, smoothed
                double[] y = Rot.mul(toD(rvM), Rot.transpose(g));
                double a = Math.toDegrees(Math.atan2(y[3] - y[1], y[0] + y[4]));
                double cur = yawDeg;
                yawDeg = Double.isNaN(cur) ? a : wrap(cur + 0.05 * wrap(a - cur));
            }
            readings.add(e.timestamp, g);
            window.postInvalidateOnAnimation();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {}

    static double[] toD(float[] m) {
        double[] d = new double[9];
        for (int i = 0; i < 9; i++) d[i] = m[i];
        return d;
    }

    static double wrap(double deg) {
        double d = ((deg + 180) % 360 + 360) % 360 - 180;
        return d;
    }

    /** A turn about the vertical, anticlockwise from above (degrees). */
    static double[] rz(double deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
    }

    /** The phone's axes into east-north-up (true north), from a reading and the compass offset. */
    double[] world(double[] g, double yaw) {
        return Rot.mul(SkyWindow.trueNorth(decl), Rot.mul(rz(yaw), g));
    }

    @Override
    public double[] cameraToEnu(long realtimeNs, double[] yawOut) {
        double y = yawDeg;
        if (Double.isNaN(y)) return null;
        double[] g = readings.at(realtimeNs);
        if (g == null) return null;
        if (yawOut != null) yawOut[0] = y;
        return SkyWindow.cameraToEnu(world(g, y), sensorOrientation);
    }

    @Override
    public double turnDeg(long t0Ns, long t1Ns) {
        return readings.turnDeg(t0Ns, t1Ns);
    }

    @Override
    public long utcMs(long realtimeNs) {
        return now() - (SystemClock.elapsedRealtimeNanos() - realtimeNs) / 1_000_000L;
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    private void setCamera(boolean on) {
        camOn = on;
        chipStyle(bCam, on);
        if (on) {
            texture.setVisibility(View.VISIBLE);
            cameraFailed = false;
            cameraRetries = 0;
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        } else {
            closeCamera();
            picture = null;
            texture.setVisibility(View.INVISIBLE);
        }
        updatePill();
        window.invalidate();
    }

    private void startCamera() {
        if (camera != null || cameraFailed) return;
        if (texture.isAvailable()) open(texture.getSurfaceTexture());
        else {
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                    if (camOn && !isFinishing()) open(st);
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
        camera = new SkyCamera(this, this, this);
        Locator.Place p = place;
        if (p != null && Astro.altitude(Astro.sunEnu(System.currentTimeMillis(), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG)) / Astro.DEG < -6) {
            camera.startAtNight();
        }
        SkyWindow.Catalogue c = catalogue;
        if (p != null && c != null) camera.setSky(c.stars, p.latDeg, p.lonDeg);
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            cameraFailed = true;
            cameraWhy = why;
            updatePill();
            return;
        }
        if (camera.model != null && camera.raw != null) {
            camModel = camera.model;
            rawW = camera.raw.getWidth();
            rawH = camera.raw.getHeight();
            sensorOrientation = camera.sensorOrientation;
            layoutTexture();
        }
        cameraWhy = "";
    }

    private void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        picture = null;
    }

    @Override
    public void onFrame(SkyCamera.Frame f) {
        lastFrame = f;
        if (f.picture != null) {
            picture = f;
            if (camera != null) camera.showing(f.picture);
        } else if (f.night < SkyCamera.PICTURE_OFF) {
            picture = null;
        }
        updatePill();
        window.invalidate();
    }

    @Override
    public void onLock(StarLock.Fix got, SkyCamera.Frame f) {
        lockTries++;
        if (got != null) {
            boolean first = fix == null;
            // the correction holds for the compass offset it was found with: from now the gyro carries it, not the compass
            if (gameMode) {
                yawDeg = f.yawDeg;
                yawFrozen = true;
            }
            C = got.C;
            fix = got;
            fixMs = System.currentTimeMillis();
            lockFails = 0;
            keepSeen(got);
            if (marsUi != null) marsUi.onLock(got, f); // 3.12 Mars goes backwards: Mars measured while the lock is fresh
            if (first) {
                hideTip();
                window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                toast(got.sun ? String.format(Locale.US, "Locked onto the Sun: the compass was %.0f° off. Everything's where it truly is now.",
                        Math.abs(got.headingDeg)) : String.format(Locale.US, "Locked onto %d stars: the compass was %.0f° off. The labels are on "
                        + "the stars now.", got.stars, Math.abs(got.headingDeg)));
            }
        } else {
            lockFails++;
        }
        updatePill();
        window.invalidate();
    }

    @Override
    public void onProblem(String why) {
        closeCamera();
        if (cameraRetries < 2 && camOn && !isFinishing()) {
            // another app (the Moonshot, a moment ago) may not have let the camera go yet
            cameraRetries++;
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (camOn && !isFinishing() && camera == null) startCamera();
                }
            }, 800);
            return;
        }
        cameraFailed = true;
        cameraWhy = why + " The drawn sky goes on without it.";
        updatePill();
    }

    /** How sure the labels are, at the top. */
    void updatePill() {
        String s;
        int c = GREY;
        Locator.Place p = place;
        boolean night = lastFrame != null && lastFrame.night >= SkyCamera.LOCK_NIGHT;
        if (p == null) {
            s = "Where are you? Allow location so the sky can be drawn for here.";
            c = GOLD;
        } else if (readings.size() == 0) {
            s = "Finding which way the phone points…";
        } else if (fix != null && fix.sun) {
            // 3.7: by day, the Sun
            long age = (System.currentTimeMillis() - fixMs) / 60000L;
            s = String.format(Locale.US, "☀ Sun lock · the compass was %.0f° off%s", Math.abs(fix.headingDeg), age >= 2 ? " · " + age + " min ago" : "");
            c = GREEN;
        } else if (fix != null) {
            long age = (System.currentTimeMillis() - fixMs) / 60000L;
            int circled = window != null ? window.rings : 0;
            s = String.format(Locale.US, "★ Star lock: %d stars%s · the compass was %.0f° off%s", fix.stars,
                    ringsOn() && circled > 0 ? " (" + circled + " circled here)" : "", Math.abs(fix.headingDeg), age >= 2 ? " · " + age + " min ago" : "");
            c = GREEN;
        } else if (lineUp != null && lineUp.held()) { // 3.12 Line up on a bright light
            s = lineUp.pill();
            c = GREEN;
        } else if (!cameraWhy.isEmpty()) {
            s = cameraWhy;
            c = GOLD;
        } else if (!camOn) {
            s = "By the compass: labels may be a few degrees off (the camera is off)";
        } else if (night && lockFails >= 4) {
            s = "No star lock yet: too few stars (cloud, city glow?). By the compass for now.";
        } else if (night) {
            s = "Hold still a moment to lock onto the stars…";
        } else if (sky != null && sky.sunAltDeg > 2) {
            s = "By the compass: labels may be a few degrees off. Sweep the Sun into the picture (don't look at it!) to lock on.";
        } else {
            s = "By the compass: labels may be a few degrees off. After dark the stars fix that.";
        }
        // under it (3.5): where you are, by GPS or not, and the clock
        String where = placeLine();
        if (!where.isEmpty() && p != null) {
            SpannableStringBuilder b = new SpannableStringBuilder(s).append('\n');
            int at = b.length();
            b.append(where);
            b.setSpan(new ForegroundColorSpan(gpsFresh() ? FACTS : GREY), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new RelativeSizeSpan(0.9f), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (!b.toString().equals(pill.getText().toString())) pill.setText(b);
        } else if (!s.equals(pill.getText().toString())) {
            pill.setText(s);
        }
        pill.setTextColor(c);
    }

    // ------------------------------------------------------------------------------------------------
    // choosing

    /**
     * A space station alert's station (main thread): Find turned to it if it's up, else its pass's card, waiting for it to
     * rise (for up to 20 minutes after the pass was due).
     */
    void stationWait() {
        int n = waitNorad;
        if (n == 0) return;
        long now = System.currentTimeMillis();
        if (waitAtMs > 0 && now > waitAtMs + 20 * 60_000L) {
            waitNorad = 0;
            return;
        }
        for (SkyWindow.Item it : sats) {
            if (it.norad == n) {
                waitNorad = 0;
                closeCard();
                setTarget(it);
                return;
            }
        }
        if (cardBox.getVisibility() == View.VISIBLE) return;
        for (SkyWindow.Pass p : passes) {
            if (p.norad == n && (waitAtMs <= 0 || Math.abs(p.startMs - waitAtMs) < 15 * 60_000L)) {
                showPass(p);
                return;
            }
        }
    }

    void setTarget(SkyWindow.Item t) {
        hideTip();
        target = t;
        gotTarget = false;
        if (t != null) toast("Follow the arrow to " + t.name);
        window.invalidate();
    }

    void setOffset(long ms) {
        if (ms == 0) dayMs = 0; // 3.12 Time travel: Now forgets the days too
        offsetMs = ms;
        timeLabel.setText(timeWords(ms));
        chipStyle(bTime, ms != 0 || timeBox.getVisibility() == View.VISIBLE);
        placeSky();
        window.invalidate();
    }

    /** "Tonight 11:40 PM · in 3 h 10 min". */
    static String timeWords(long offsetMs) {
        if (offsetMs == 0) return "Now";
        if (Math.abs(offsetMs) > 12 * 3600_000L) return TimeTravelUi.dateWords(offsetMs); // 3.12 Time travel: another day's date
        long now = System.currentTimeMillis(), t = now + offsetMs;
        TimeZone tz = TimeZone.getDefault();
        Calendar a = Calendar.getInstance(tz), b = Calendar.getInstance(tz);
        a.setTimeInMillis(now);
        b.setTimeInMillis(t);
        int days = (b.get(Calendar.YEAR) - a.get(Calendar.YEAR)) * 366 + b.get(Calendar.DAY_OF_YEAR) - a.get(Calendar.DAY_OF_YEAR);
        int hour = b.get(Calendar.HOUR_OF_DAY);
        boolean evening = hour >= 18 || hour < 5;
        String day;
        if (days == 0) day = evening ? "Tonight" : "Today";
        else if (days == 1) day = hour < 5 ? "Tonight" : "Tomorrow";
        else if (days == -1) day = hour >= 18 ? "Last night" : "Yesterday";
        else day = b.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.US);
        return day + " " + SkyWindow.clock(t, tz) + " · " + SkyWindow.fromNow(offsetMs);
    }

    /** Off to the 5x: the Moonshot or Jupiter's moons (back to it, when that's where the window was opened from), Venus, a plane. */
    void shoot(SkyWindow.Item t) {
        if ("moon".equals(t.shoot)) {
            if ("moon".equals(from)) finish();
            else startActivity(new Intent(this, MoonActivity.class));
        } else if ("jupiter".equals(t.shoot)) {
            if ("jupiter".equals(from)) finish();
            else startActivity(new Intent(this, JupiterActivity.class));
        } else if ("venus".equals(t.shoot)) {
            // 3.7: the 5x points by the rotation sensor alone, so the lock's correction goes with it
            double h = compassError();
            if (!Double.isNaN(h)) CompassFix.set(h, fix != null && fix.sun ? "the Sun" : "the stars");
            startActivity(new Intent(this, VenusActivity.class));
        } else if ("plane".equals(t.shoot)) {
            // 3.8: the plane finder on the 5x, pointed by the rotation sensor, so the lock's correction goes with it too
            double h = compassError();
            if (!Double.isNaN(h)) CompassFix.set(h, fix != null && fix.sun ? "the Sun" : "the stars");
            startActivity(new Intent(this, PlaneActivity.class).putExtra(PlaneActivity.EXTRA_HEX, t.hex));
        } else if ("comet".equals(t.shoot)) {
            CometShot.open(this, t.name); // 3.12 Comet: the Photos tab, its Comet preset chosen
        }
    }

    /**
     * How far the rotation sensor's own compass is off now (degrees added to its azimuths), when a lock says: the window's
     * corrected pose against the rotation sensor's, turned about the vertical. NaN with no lock or no reading.
     */
    double compassError() {
        if (!locked() || !haveRv) return Double.NaN;
        double[] g = readings.latest();
        double y = yawDeg;
        if (g == null || Double.isNaN(y)) return Double.NaN;
        double[] truth = Rot.mul(C, world(g, y));
        double[] rv = Rot.mul(SkyWindow.trueNorth(decl), toD(rvM));
        return StarLock.headingOf(StarLock.orthonormal(Rot.mul(truth, Rot.transpose(rv))));
    }

    /** Find's list: the stations up now and their passes, the nearest planes, then the sky's best. */
    void showFind() {
        hideTip();
        findList.removeAllViews();
        SkyWindow.Sky s = sky;
        TimeZone tz = TimeZone.getDefault();
        for (final SkyWindow.Item it : sats) {
            if (it.norad != 25544 && it.norad != 48274 && it.norad != 20580) continue;
            findRow(it.name + ": up now!", it.where() + ", moving across the sky", it, GREEN);
        }
        int np = 0;
        for (SkyWindow.Item it : planes) {
            if (np++ >= 4) break;
            findRow(cap(it.name) + ": flying over", it.where() + (it.about.isEmpty() ? "" : " · " + it.about), it, SkyWindow.PLANE_COLOUR);
        }
        List<SkyWindow.Pass> ps = passes;
        int shown = 0;
        for (SkyWindow.Pass p : ps) {
            if (p.endMs < System.currentTimeMillis() || shown >= 4) continue;
            shown++;
            final SkyWindow.Pass pass = p;
            TextView t = findRow(p.name + ": next pass " + SkyWindow.fromNow(p.startMs - System.currentTimeMillis()), p.words(tz), null, WHITE);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    findBox.setVisibility(View.GONE);
                    showPass(pass);
                }
            });
        }
        if (s == null) {
            findList.addView(text("Working out the sky…", 15, GREY, false));
        } else {
            for (SkyWindow.Item it : SkyWindow.targets(s)) {
                String w = it.up() ? it.where() : "below the horizon now (" + it.where() + ")";
                findRow(cap(it.name), w + (it.about.isEmpty() ? "" : " · " + it.about), it, it.up() ? WHITE : DIM);
            }
        }
        underTop();
        findBox.setVisibility(View.VISIBLE);
        closeCard();
    }

    private TextView findRow(String title, String line, final SkyWindow.Item it, int colour) {
        TextView t = text(title + "\n" + line, 15, colour, false);
        t.setPadding(dp(4), dp(10), dp(4), dp(10));
        if (it != null) {
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    findBox.setVisibility(View.GONE);
                    setTarget(it);
                }
            });
        }
        findList.addView(t);
        View rule = new View(this);
        rule.setBackgroundColor(LINE);
        findList.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return t;
    }

    void showPass(SkyWindow.Pass p) {
        selected = null;
        selectedStar = -1;
        TimeZone tz = TimeZone.getDefault();
        closeInView();
        cardFacts.setVisibility(View.GONE);
        cardTitle.setText(p.name);
        cardLine.setText("Next pass " + SkyWindow.fromNow(p.startMs - System.currentTimeMillis()));
        cardAbout.setText(p.words(tz) + String.format(Locale.US, ", as bright as magnitude %.1f.", p.mag));
        cardStory.setText(p.norad == 25544 ? "Be out a few minutes early, face the " + Probes0.compass(p.startAzDeg)
                + " and look for a bright star that moves, without blinking. Open the window then and it's labelled as it flies."
                : "Look for a steady light gliding across the stars. Open the window then and it's labelled as it flies.");
        cardRise.setText("");
        cardFind.setVisibility(View.GONE);
        cardShoot.setVisibility(View.GONE);
        cardBox.setVisibility(View.VISIBLE);
    }

    /** The first-time tip fades: after a few seconds, or as soon as the window is used. */
    void hideTip() {
        if (tipView == null || tipView.getVisibility() != View.VISIBLE || tipGoing) return;
        tipGoing = true;
        tipView.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
            @Override
            public void run() {
                tipView.setVisibility(View.GONE);
            }
        }).start();
    }

    /** The card for something tapped: its story, when it rises and sets, Find it and, for the Moon and Jupiter, the 5x. */
    void showCard(final SkyWindow.Item it, double[] enu) {
        hideTip();
        selected = it;
        selectedStar = -1;
        findBox.setVisibility(View.GONE);
        closeInView();
        double alt = enu != null ? Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, enu[2])))) : it.altDeg;
        double az = enu != null ? (Math.toDegrees(Math.atan2(enu[0], enu[1])) + 360) % 360 : it.azDeg;
        cardTitle.setText(cap(it.name));
        String kind = it.kind == SkyWindow.Kind.MOON || it.kind == SkyWindow.Kind.SUN ? "" : cap(it.kind.word) + " · ";
        String where = (it.kind == SkyWindow.Kind.COMET ? com.brandon.nightsky.processing.Comets.where(alt, az) : SkyPointer.where(alt, az)) // 3.12 Comet: 16 points
                + (alt < -2 ? ": you're looking through the Earth" : "");
        cardLine.setText(kind + where);
        cardAbout.setText(it.about.isEmpty() ? "" : cap(it.about) + ".");
        cardAbout.setVisibility(it.about.isEmpty() ? View.GONE : View.VISIBLE);
        String facts = factsOf(it);
        cardFacts.setText(facts);
        cardFacts.setVisibility(facts.isEmpty() ? View.GONE : View.VISIBLE);
        if (it.kind == SkyWindow.Kind.SAT) shadowWords(it);
        cardStory.setText(it.story);
        cardStory.setVisibility(it.story.isEmpty() ? View.GONE : View.VISIBLE);
        cardRise.setText(it.kind == SkyWindow.Kind.SAT ? satRise(it) : it.kind == SkyWindow.Kind.PLANE ? planeNearest(it)
                : "Working out when it rises and sets…");
        cardFind.setVisibility(View.VISIBLE);
        cardShoot.setVisibility(!it.shoot.isEmpty() && alt > 0 ? View.VISIBLE : View.GONE);
        cardShoot.setText("venus".equals(it.shoot) || "plane".equals(it.shoot) ? "Spot it with the 5x" : "Shoot it with the 5x");
        if ("comet".equals(it.shoot)) cardShoot.setText(CometShot.BUTTON); // 3.12 Comet
        if (deepSky != null) deepSky.onCard(it); // 3.12 Deep sky: how big it looks, and Where in our galaxy?
        cardBox.setVisibility(View.VISIBLE);
        window.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (!it.moving()) {
            final Locator.Place p = place;
            if (p == null) return;
            final long from = now() + offsetMs;
            wh.post(new Runnable() {
                @Override
                public void run() {
                    final String w = SkyWindow.riseSetWords(SkyWindow.riseSet(it, from, p.latDeg, p.lonDeg), TimeZone.getDefault());
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (selected == it) cardRise.setText(w);
                        }
                    });
                }
            });
        }
    }

    /** A plane's card: when it comes nearest, if it flies on straight for the next five minutes. */
    private String planeNearest(SkyWindow.Item it) {
        Planes.Plane pl = PlaneData.byHex(it.hex);
        Locator.Place p = place;
        if (pl == null || p == null) return "";
        long now = now();
        double[] n = Planes.nearest(pl, p.latDeg, p.lonDeg, heightKm(p) * 1000, now, 300);
        if (n == null) return "";
        long s = Math.round((n[0] - now) / 1000);
        double miles = n[1] / 1609.344;
        if (s < 20) return String.format(Locale.US, "As near as it comes, about now: %.0f miles away.", miles);
        if (s >= 295) return "Still coming nearer in five minutes, flying on as it is.";
        return String.format(Locale.US, "Nearest in %s, if it flies straight on: %.0f miles away, %.0f° up.",
                s < 90 ? s + " seconds" : Math.round(s / 60.0) + " minutes", miles, n[2]);
    }

    private String satRise(SkyWindow.Item it) {
        for (SkyWindow.Pass p : passes) {
            if (p.norad == it.norad && p.startMs > System.currentTimeMillis()) return "Its next pass: " + p.words(TimeZone.getDefault());
        }
        return "";
    }

    /** A star with no story of its own: what it is, how far, how old its light. */
    void showStar(int i, double[] enu) {
        SkyWindow.Catalogue c = catalogue;
        if (c == null) return;
        BrightStars st = c.stars;
        String label = st.label(i);
        String abbr = SkyWindow.constellationOf(st, i), con = BrightStars.constellation(abbr);
        SkyWindow.Item it = new SkyWindow.Item(label.isEmpty() ? "A star in " + con : label, SkyWindow.Kind.STAR);
        it.dir = st.vec(i);
        it.mag = st.vmag[i];
        it.lightYears = st.ly[i] > 0 ? st.ly[i] : Double.NaN;
        it.constellation = abbr;
        StarFacts sf = StarFacts.of(st, i);
        String colour = sf.kind.isEmpty() ? colourWords(st.kelvin[i]) : cap(sf.kindShort());
        it.about = String.format(Locale.US, "%s in %s, magnitude %.1f%s", colour, con, st.vmag[i],
                Double.isNaN(it.lightYears) ? "" : ", " + lightYears(it.lightYears) + " away");
        it.story = Double.isNaN(it.lightYears) ? "" : SkyWindow.lightLeft(it.lightYears);
        showCard(it, enu);
        selectedStar = i;
    }

    static String colourWords(int kelvin) {
        if (kelvin <= 0) return "A star";
        if (kelvin < 4000) return "A cool orange-red star";
        if (kelvin < 5300) return "An orange star";
        if (kelvin < 6200) return "A yellow star like the Sun";
        if (kelvin < 7800) return "A white star";
        return "A hot blue-white star";
    }

    static String lightYears(double ly) {
        if (ly < 10) return String.format(Locale.US, "%.1f light years", ly);
        if (ly < 10_000) return String.format(Locale.US, "%,d light years", Math.round(ly));
        return String.format(Locale.US, "%,d light years", Math.round(ly / 1000) * 1000);
    }

    void closeCard() {
        cardBox.setVisibility(View.GONE);
        selected = null;
        selectedStar = -1;
        window.invalidate();
    }

    static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt: the catch

    /** The labels on the stars, from a lock recent enough to check a catch. */
    boolean locked() {
        return fix != null && System.currentTimeMillis() - fixMs < LOCK_TRUST_MS;
    }

    /** The collection's screen (back to it, when that's where the window was opened from). */
    void openHunt() {
        // the tab: the collection open under the window brought back, else opened (3.5)
        Tabs.open(this, Tabs.HUNT);
    }

    /** The top's Hunt chip: the points so far, lit while the middle is on something to catch. */
    void updateHuntChip() {
        SkyHunt h = hunt;
        if (bHunt == null || h == null) return;
        if (FamilyBanner.chip(this, bHunt, h, aiming != null)) return; // Family Hunt (3.10): "Sam · 120", in Sam's colour
        String t = h.points > 0 ? "Hunt · " + h.points : "Hunt";
        if (!t.contentEquals(bHunt.getText())) bHunt.setText(t);
        chipStyle(bHunt, aiming != null);
    }

    /**
     * The middle held on a card long enough: caught. The window's snapshot kept with it (a new card's, or a better catch's:
     * the stars checking it now), the points, the buzz, a burst and the banner.
     */
    void catchIt(SkyHunt.Aim a, boolean locked) {
        catching = false;
        SkyHunt h = hunt;
        SkyHunt.Deck d = deck;
        if (h == null || d == null || a == null || isFinishing()) return;
        Bitmap snap = snapshot();
        // (3.11 robot seam) the phone's clock, as the family's weeks have it
        SkyHunt.Outcome o = h.caught(d, a.card, Hunters.now(), locked, TimeZone.getDefault(), a.phase);
        if (snap != null) {
            SkyHunt.Caught k = h.caught.get(a.card.id);
            if (k != null && (o.fresh || o.lockUpgrade || k.snap.isEmpty())) {
                String name = Hunt.keepSnap(this, k.id, snap);
                if (!name.isEmpty()) k.snap = name;
            }
            SkyHunt.Caught kp = o.phase != null ? h.caught.get(o.phase.id) : null;
            if (kp != null && (o.phaseFresh || kp.snap.isEmpty())) {
                String name = Hunt.keepSnap(this, kp.id, snap);
                if (!name.isEmpty()) kp.snap = name;
            }
        }
        Hunt.save(this, h);
        lastCatch = o;
        burstMs = SystemClock.uptimeMillis();
        hideTip();
        window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        // its sound (3.6): the biggest thing it earned, a chime to a fanfare
        HuntSounds.play(this, com.brandon.nightsky.processing.Chimes.forCatch(o));
        boolean tour = a.card.id.startsWith("tour:");
        if (!tour && SystemClock.uptimeMillis() < tourBannerUntil) {
            // (3.11) a finished tour's card's banner stays up its full time: this catch, saved above, has its banner after it
            if (waitingSnap != null) waitingSnap.recycle();
            waiting = o;
            waitingSnap = snap;
        } else {
            announce(o, snap);
            if (tour) tourBannerUntil = bannerUntil; // (3.11)
            if (snap != null) snap.recycle();
        }
        updateHuntChip();
        window.invalidate();
    }

    /** A catch's banner; Family Hunt (3.10): whose catch it is, "Both saw it?" for 8 s (the banner stays up for it), the family's goal. */
    void announce(SkyHunt.Outcome o, Bitmap snap) {
        showBanner(o, snap);
        long family = FamilyBanner.caught(this, o, snap);
        if (family > 0) {
            main.removeCallbacks(hideBanner);
            main.postDelayed(hideBanner, family);
            bannerUntil = SystemClock.uptimeMillis() + family;
        }
    }

    /** (3.11) The catch that waited for a tour's card's banner: its banner now (as the tour's goes, or the window does). */
    void showWaiting() {
        SkyHunt.Outcome o = waiting;
        Bitmap s = waitingSnap;
        waiting = null;
        waitingSnap = null;
        tourBannerUntil = 0;
        if (o != null) announce(o, s);
        if (s != null) s.recycle();
    }

    /** What a catch earned, under the top, for a few seconds (longer for more news). */
    void showBanner(SkyHunt.Outcome o, Bitmap snap) {
        SkyHunt.Card shown = o.phase != null && o.phaseFresh && !o.fresh ? o.phase : o.card;
        SkyHunt.Caught k = hunt != null ? hunt.caught.get(shown.id) : null;
        Bitmap face = HuntArt.card(shown, true, k != null ? k.locked : o.locked, snap, dp(76));
        bannerArt.setImageBitmap(face);
        FoilArt.sheen(bannerArt, k); // foils (3.11)
        List<String> l = o.lines();
        bannerTitle.setText(l.get(0) + (o.points > 0 ? "  +" + o.points : ""));
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < l.size(); i++) b.append(i > 1 ? "\n" : "").append(l.get(i));
        bannerLines.setText(b);
        bannerLines.setVisibility(b.length() == 0 ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) banner.getLayoutParams();
        int top = topMargin(4, 58);
        if (lp.topMargin != top) {
            lp.topMargin = top;
            banner.setLayoutParams(lp);
        }
        banner.setVisibility(View.VISIBLE);
        banner.setAlpha(0f);
        banner.setTranslationY(-dp(16));
        banner.animate().alpha(1f).translationY(0).setDuration(250).start();
        long ms = BANNER_MS + 1200L * Math.max(0, l.size() - 2);
        main.removeCallbacks(hideBanner);
        main.postDelayed(hideBanner, ms);
        bannerUntil = SystemClock.uptimeMillis() + ms; // (3.11)
    }

    /**
     * The window around its middle as it is now (the camera's picture under the sky's drawing), {@link Hunt#SNAP} pixels
     * square; null if it can't be made.
     */
    Bitmap snapshot() {
        int w = window.getWidth(), h = window.getHeight();
        if (w <= 0 || h <= 0) return null;
        int side = Hunt.SNAP;
        float crop = Math.min(w, h) * 0.62f, k = side / crop;
        Bitmap out = null, cam = null;
        try {
            out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Color.BLACK);
            c.scale(k, k);
            c.translate(-(w - crop) / 2f, -(h - crop) / 2f);
            // by day the camera's own preview shows under the drawing (by night the window draws its picture itself)
            if (camOn && texture.isAvailable() && texture.getWidth() > 0 && texture.getHeight() > 0) {
                int tw = texture.getWidth(), th = texture.getHeight();
                cam = texture.getBitmap(Math.max(1, Math.round(tw * k)), Math.max(1, Math.round(th * k)));
                if (cam != null) {
                    float px = texture.getLeft() + tw / 2f, py = texture.getTop() + th / 2f, sx = texture.getScaleX(), sy = texture.getScaleY();
                    RectF dst = new RectF(px - tw * sx / 2f, py - th * sy / 2f, px + tw * sx / 2f, py + th * sy / 2f);
                    c.drawBitmap(cam, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
                }
            }
            snapping = true;
            window.draw(c);
            return out;
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "sky hunt snapshot", e);
            if (out != null) out.recycle();
            return null;
        } finally {
            snapping = false;
            if (cam != null) cam.recycle();
        }
    }

    /**
     * Snap (3.6): the window as it is on the screen, the camera's picture (or the drawn sky) with every name on it, and a
     * line along its foot saying what's in the middle and when, saved in the gallery off the main thread. The chip says
     * "Share" for a few seconds after.
     */
    void snap() {
        int w = window.getWidth(), h = window.getHeight();
        if (w <= 0 || h <= 0) return;
        Bitmap out = null, cam = null;
        try {
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Color.BLACK);
            if (camOn && texture.isAvailable() && texture.getWidth() > 0 && texture.getHeight() > 0) {
                int tw = texture.getWidth(), th = texture.getHeight();
                cam = texture.getBitmap(tw, th);
                if (cam != null) {
                    float px = texture.getLeft() + tw / 2f, py = texture.getTop() + th / 2f, sx = texture.getScaleX(), sy = texture.getScaleY();
                    RectF dst = new RectF(px - tw * sx / 2f, py - th * sy / 2f, px + tw * sx / 2f, py + th * sy / 2f);
                    c.drawBitmap(cam, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
                }
            }
            snapping = true;
            try {
                window.draw(c);
            } finally {
                snapping = false;
            }
            long now = now();
            String head = !captionText.isEmpty() ? captionText : !subText.isEmpty() ? subText : "The night sky";
            String when = new java.text.SimpleDateFormat("EEEE, MMMM d, yyyy, h:mm a", Locale.US).format(new java.util.Date(now))
                    + (offsetMs != 0 ? " (time travel)" : "");
            snapCaption(c, w, h, head, when);
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "snap", e);
            if (out != null) out.recycle();
            toast("The snap couldn't be made: " + e.getMessage());
            return;
        } finally {
            if (cam != null) cam.recycle();
        }
        window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        final Bitmap pic = out;
        final Context app = getApplicationContext();
        final String name = "NightSky_sky_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new java.util.Date());
        bSnap.setEnabled(false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                android.net.Uri u = null;
                String err = "";
                try {
                    MediaSaver.Exif ex = new MediaSaver.Exif();
                    ex.make = android.os.Build.MANUFACTURER;
                    ex.model = android.os.Build.MODEL;
                    ex.description = "Night Sky's Sky tab";
                    ex.width = pic.getWidth();
                    ex.height = pic.getHeight();
                    u = MediaSaver.saveJpeg(app, pic, name, ex);
                } catch (java.io.IOException | RuntimeException e) {
                    err = e.getMessage() != null ? e.getMessage() : e.toString();
                } finally {
                    pic.recycle();
                }
                final android.net.Uri done = u;
                final String why = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        bSnap.setEnabled(true);
                        if (done == null) {
                            toast("The snap couldn't be saved: " + why);
                            return;
                        }
                        snapUri = done;
                        snapUntil = SystemClock.uptimeMillis() + 8000;
                        bSnap.setText("Share");
                        chipStyle(bSnap, true);
                        toast("Snapped! It's in your gallery, in Night Sky's album. Tap Share to send it");
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (SystemClock.uptimeMillis() < snapUntil) return;
                                bSnap.setText("Snap");
                                chipStyle(bSnap, false);
                            }
                        }, 8200);
                    }
                });
            }
        }, "sky-snap").start();
    }

    /** The snap's words along its foot: what's in the middle, when, and the app's name. */
    void snapCaption(Canvas c, int w, int h, String head, String when) {
        float band = dp(78);
        Paint g = new Paint();
        g.setShader(new android.graphics.LinearGradient(0, h - band * 1.5f, 0, h, 0x00000000, 0xD0000000, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, h - band * 1.5f, w, h, g);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(WHITE);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float big = dp(19);
        p.setTextSize(big);
        String brand = "Night Sky";
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setColor(GOLD);
        bp.setTypeface(Typeface.DEFAULT_BOLD);
        bp.setTextSize(dp(14));
        float bw = bp.measureText(brand), room = w - dp(16) * 3 - bw;
        CanvasPainter.fit(p, head, room); // 3.12 captions fit: the longest name fits (it stopped at 12 dp and could run on)
        c.drawText(head, dp(16), h - dp(40), p);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xFFCFD8DC);
        p.setTextSize(dp(13));
        CanvasPainter.fit(p, when, room); // 3.12 captions fit: kept clear of "Night Sky" on its right
        c.drawText(when, dp(16), h - dp(16), p);
        c.drawText(brand, w - dp(16) - bw, h - dp(16), bp);
    }

    /** Shares the last snap. */
    void shareSnap() {
        if (snapUri == null) return;
        Intent i = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, snapUri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Share the sky"));
        } catch (RuntimeException e) {
            toast("Nothing on the phone can share it");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the caption: what's in the middle, or the way to what's being found

    void caption(String c, String s) {
        long now = SystemClock.uptimeMillis();
        if (c.equals(captionText) && s.equals(subText)) return;
        if (now - captionMs < 120 && !captionText.isEmpty()) return;
        captionMs = now;
        captionText = c;
        subText = s;
        caption.setText(c);
        sub.setText(s);
        sub.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab (3.5): the GPS and its clock, the stars the camera sees, what's in view, the cards' facts

    /**
     * 3.10 Meteor Watch's robot: how far the robots' clock runs ahead of the phone's (ms), so they can hold the window up
     * to a Geminid night whatever the day they run. Always 0 on a phone.
     */
    static volatile long robotAheadMs;

    /** The time now: the phone's clock, put right by GPS time once the GPS has checked it (Unix ms). */
    long now() {
        return System.currentTimeMillis() + robotAheadMs + (gpsClock.known() ? gpsClock.offsetMs() : roughClock.offsetMs());
    }

    /** The clock that has checked the phone's (null until one has). */
    GpsClock clock() {
        return gpsClock.known() ? gpsClock : roughClock.known() ? roughClock : null;
    }

    /** Whether the place is a GPS fix from the last few seconds. */
    boolean gpsFresh() {
        Locator.Place p = place;
        return p != null && "GPS".equals(p.source) && gpsFixUp > 0 && SystemClock.uptimeMillis() - gpsFixUp < GPS_FRESH_MS;
    }

    /** Whether precise location is allowed (so the GPS may be used). */
    boolean precise() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Asks for precise location: Android offers the upgrade from approximate. */
    void askPrecise() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION}, REQ_PRECISE);
    }

    /** The place's height for the satellites (km): the GPS's, else a typical 100 m. */
    static double heightKm(Locator.Place p) {
        return p == null || Double.isNaN(p.altM) ? 0.1 : Math.max(-0.5, Math.min(9, p.altM / 1000.0));
    }

    /** The GPS, a fix a second, while the window shows (precise location allowed and the GPS on). */
    void startGps() {
        if (gpsOn || !precise()) return;
        try {
            if (lm == null) lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null || !lm.getAllProviders().contains(LocationManager.GPS_PROVIDER) || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                return;
            }
            if (gpsListener == null) {
                gpsListener = new LocationListener() {
                    @Override
                    public void onLocationChanged(Location l) {
                        onGps(l);
                    }
                };
            }
            if (gnssCallback == null) {
                gnssCallback = new GnssStatus.Callback() {
                    @Override
                    public void onSatelliteStatusChanged(GnssStatus st) {
                        int used = 0;
                        for (int i = 0; i < st.getSatelliteCount(); i++) if (st.usedInFix(i)) used++;
                        gnssUsed = used;
                        gnssSeen = st.getSatelliteCount();
                    }
                };
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper());
            gpsOn = true;
            try {
                lm.registerGnssStatusCallback(getMainExecutor(), gnssCallback);
            } catch (RuntimeException e) {
                // the satellites' count is a nicety
            }
            updatePill();
        } catch (SecurityException | IllegalArgumentException e) {
            android.util.Log.w("NightSky", "sky window gps", e);
        }
    }

    void stopGps() {
        if (lm == null || !gpsOn) return;
        gpsOn = false;
        try {
            lm.removeUpdates(gpsListener);
            lm.unregisterGnssStatusCallback(gnssCallback);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    /** A GPS fix: the clock checked by it, the place from it (saved now and then), the sky placed again if it moved. */
    void onGps(Location l) {
        if (l == null || isFinishing()) return;
        long wall = System.currentTimeMillis(), el = SystemClock.elapsedRealtimeNanos();
        // a fix stamped when it was taken checks the clock to a few thousandths of a second; one stamped on arrival, roughly
        boolean exact = l.hasElapsedRealtimeUncertaintyNanos() && l.getElapsedRealtimeUncertaintyNanos() <= 100e6;
        (exact ? gpsClock : roughClock).add(l.getTime(), l.getElapsedRealtimeNanos(), wall, el);
        Locator.Place p = Locator.of(l, "GPS");
        Locator.Place old = place;
        place = p;
        long up = SystemClock.uptimeMillis();
        gpsFixUp = up;
        if (gpsSavedUp == 0 || up - gpsSavedUp > GPS_SAVE_MS) {
            gpsSavedUp = up;
            prefs.savePlace(p);
        }
        double moved = old == null ? 1e9 : 111.2 * Math.hypot(p.latDeg - old.latDeg, (p.lonDeg - old.lonDeg) * Math.cos(Math.toRadians(p.latDeg)));
        SkyWindow.Catalogue c = catalogue;
        // the lock's place (a kilometre is a hundredth of a degree to the stars)
        if (moved > 0.02 && camera != null && c != null) camera.setSky(c.stars, p.latDeg, p.lonDeg);
        if (moved > 1) {
            decl = Locator.declination(p);
            placeSky();
            wh.post(new Runnable() {
                @Override
                public void run() {
                    satellitesNow(getApplicationContext());
                    if (deck != null) huntMissions(getApplicationContext());
                }
            });
        }
        updatePill();
    }

    /** The top's second line: "📍 GPS ±4 m · 14 satellites · clock right to 0.05 s", or how rough the place is. */
    String placeLine() {
        Locator.Place p = place;
        if (p == null) return "";
        GpsClock ck = clock();
        String clock = ck != null ? " · " + ck.shortWords() : "";
        if (gpsFresh()) return "📍 GPS ±" + metres(p.accuracyM) + (gnssUsed > 0 ? " · " + gnssUsed + " satellites" : "") + clock;
        String acc = Double.isNaN(p.accuracyM) ? "" : "±" + metres(p.accuracyM);
        if (!precise()) return "📍 Rough place" + (acc.isEmpty() ? "" : " (" + acc + ")") + ": tap for precise GPS";
        if (gpsOn) return "📍 Finding the GPS satellites…" + (acc.isEmpty() ? "" : " (" + acc + " till then)") + clock;
        return "📍 " + (acc.isEmpty() ? "" : acc + " · ") + "the GPS is off (Location, in the quick settings)";
    }

    /** "4 m", "120 m", "1.2 km". */
    static String metres(double m) {
        if (Double.isNaN(m)) return "?";
        if (m < 1000) return Math.max(1, Math.round(m)) + " m";
        return String.format(Locale.US, "%.1f km", m / 1000);
    }

    /** "38.89510° N, 77.03640° W", to as many places as the fix is good for. */
    static String latLon(double lat, double lon, double accM) {
        int dp = Double.isNaN(accM) || accM > 500 ? 2 : accM > 50 ? 4 : 5;
        String f = "%." + dp + "f° %s, %." + dp + "f° %s";
        return String.format(Locale.US, f, Math.abs(lat), lat >= 0 ? "N" : "S", Math.abs(lon), lon >= 0 ? "E" : "W");
    }

    /** "RA 5h 55m 10s, Dec +7° 24′" of a J2000 direction. */
    static String raDec(double[] j) {
        double ra = Math.toDegrees(Math.atan2(j[1], j[0]));
        if (ra < 0) ra += 360;
        double dec = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, j[2]))));
        long raS = Math.round(ra / 15 * 3600) % 86400, decM = Math.round(Math.abs(dec) * 60);
        return String.format(Locale.US, "RA %dh %02dm %02ds, Dec %s%d° %02d′", raS / 3600, raS / 60 % 60, raS % 60, dec < 0 ? "−" : "+", decM / 60,
                decM % 60);
    }

    /** The stars the camera caught in a lock's frame, for their rings. */
    void keepSeen(StarLock.Fix f) {
        SkyWindow.Catalogue c = catalogue;
        if (f == null || f.solution == null || f.solution.cat == null || c == null) return;
        boolean[] s = new boolean[c.stars.n];
        int k = 0;
        for (int i : f.solution.cat) {
            if (i < 0 || i >= s.length || s[i]) continue;
            s[i] = true;
            k++;
        }
        seenStars = s;
        seenCount = k;
    }

    /** Whether the stars the camera caught are circled now: a lock in the last few minutes, and the sky as it is now. */
    boolean ringsOn() {
        return seenStars != null && fix != null && System.currentTimeMillis() - fixMs < RING_MS && offsetMs == 0;
    }

    /** Whether the camera caught star {@code i} in the lock's frame (and its ring shows). */
    boolean sees(int i) {
        boolean[] s = seenStars;
        return ringsOn() && s != null && i >= 0 && i < s.length && s[i];
    }

    /**
     * A top margin in the overlay that clears the top bar by {@code gapDp} ({@code fallbackDp} before it's laid out). The
     * overlay's padding already keeps the status bar clear, so it's the bar's height, not its bottom.
     */
    int topMargin(int gapDp, int fallbackDp) {
        return topBar != null && topBar.getHeight() > 0 ? topBar.getHeight() + dp(gapDp) : dp(fallbackDp);
    }

    /** The Find and In view panels moved to just under the top bar (its height changes with its lines). */
    void underTop() {
        if (topBar == null || topBar.getHeight() <= 0) return;
        int want = topMargin(6, 64);
        for (View box : new View[]{findBox, inViewBox}) {
            if (box == null) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
            if (lp.topMargin == want) continue;
            lp.topMargin = want;
            box.setLayoutParams(lp);
        }
    }

    /** In view now: where you are and where the window points, then everything on the screen by kind (a tap for its card). */
    void showInView() {
        hideTip();
        findBox.setVisibility(View.GONE);
        closeCard();
        inViewList.removeAllViews();
        chipStyle(bInView, true);
        underTop();
        inViewBox.setVisibility(View.VISIBLE);
        Locator.Place p = place;
        SkyWindow.View v = lastView;
        SkyWindow.Sky s = sky;
        SkyWindow.Catalogue cat = catalogue;
        // where you are, and how well that's known
        if (p != null) {
            String you = "You: " + latLon(p.latDeg, p.lonDeg, p.accuracyM) + (Double.isNaN(p.altM) ? "" : String.format(Locale.US, ", %d m up",
                    Math.round(p.altM)));
            String how;
            if (gpsFresh()) {
                how = "By GPS, within " + metres(p.accuracyM) + (gnssUsed > 0 ? String.format(Locale.US, ", from %d satellites%s", gnssUsed,
                        gnssSeen > gnssUsed ? " (" + gnssSeen + " in view)" : "") : "");
            } else {
                how = "By the " + ("last fix".equals(p.source) || "saved".equals(p.source) ? p.source : p.source + " fix")
                        + (Double.isNaN(p.accuracyM) ? "" : ", within " + metres(p.accuracyM))
                        + (!precise() ? "" : gpsOn ? " · finding the GPS satellites…" : " · the GPS is off");
            }
            infoRow(you + "\n" + how);
        } else {
            infoRow("Where are you? Allow location so the sky is drawn for here.");
        }
        if (!precise()) {
            Button b = button("Use precise GPS", false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    askPrecise();
                }
            });
            inViewList.addView(b, gap(6));
        }
        GpsClock ck = clock();
        infoRow(ck != null ? cap(ck.words()) + "." : gpsOn ? "The phone's clock: waiting for GPS time…" : "The phone's clock: not checked (no GPS).");
        if (v == null || p == null || s == null) {
            infoRow("Hold the phone up to the sky: everything in view is listed here.");
            return;
        }
        long nowMs = now(), utc = nowMs + offsetMs;
        final double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(utc), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG);
        // the list: what the window would name (the galaxies and clusters as faint as it draws them at this zoom)
        List<SkyWindow.Item> items = new ArrayList<SkyWindow.Item>();
        double deepLim = 5.0 + 2.0 * Math.log(Math.max(0.5, zoom)) / Math.log(2);
        for (SkyWindow.Item it : s.items) if (it.kind != SkyWindow.Kind.DEEP || Double.isNaN(it.mag) || it.mag <= deepLim) items.add(it);
        if (offsetMs == 0) {
            items.addAll(sats);
            items.addAll(planes);
        }
        InView iv = InView.of(v, items, cat, window.starLimit(), toEnu, utc, satsMs, nowMs, p.latDeg, p.lonDeg, xray);
        inView = iv;
        // where the middle points, how much the screen spans, how sure the names are
        double[] axis = v.axis(), j = new double[3];
        Rot.apply(Rot.transpose(toEnu), axis[0], axis[1], axis[2], j);
        double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, axis[2])))), az = (Math.toDegrees(Math.atan2(axis[0], axis[1])) + 360) % 360;
        infoRow(String.format(Locale.US, "The middle: %.1f° %s, bearing %.1f° (%s) · %s%s", Math.abs(alt), alt >= 0 ? "up" : "below the horizon", az,
                Probes0.compass(az), raDec(j), iv.middle.isEmpty() ? "" : " · in " + BrightStars.constellation(iv.middle)));
        infoRow(String.format(Locale.US, "The screen: %.0f° across, %.0f° high%s", 2 * Math.toDegrees(Math.atan(v.width / 2.0 / v.f)),
                2 * Math.toDegrees(Math.atan(v.height / 2.0 / v.f)), Math.abs(zoom - 1) > 0.05 ? String.format(Locale.US, " (zoomed %.1fx)", zoom) : ""));
        StarLock.Fix fx = fix;
        if (fx != null && fx.sun && locked()) {
            infoRow(String.format(Locale.US, "The names: set by the Sun, where the camera saw it (the compass was %.1f° off)", Math.abs(fx.headingDeg)));
        } else if (fx != null && locked()) {
            String within = "";
            if (fx.solution != null && fx.solution.model != null && fx.solution.model.fx > 0) {
                within = String.format(Locale.US, ", each within about %.2f° of its star", Math.max(0.01, Math.toDegrees(fx.rmsPx / fx.solution.model.fx)));
            }
            infoRow(String.format(Locale.US, "The names: locked onto %d stars the camera sees%s", fx.stars, within));
        } else {
            infoRow(camOn ? "The names: by the compass for now, maybe a few degrees off (after dark, the stars put that right)"
                    : "The names: by the compass, maybe a few degrees off (the camera is off)");
        }
        if (offsetMs != 0) infoRow("Time travel: the sky " + timeWords(offsetMs) + ".");
        // what's there
        TextView sum = text(iv.summary(), 16, WHITE, true);
        inViewList.addView(sum, gap(12));
        if (iv.belowShare >= 0.5) infoRow("Most of the screen is below the horizon: what's there is on the other side of the Earth.");
        if (!iv.worlds.isEmpty()) {
            heading(iv.comets() > 0 ? "The Moon, the planets and comets" : "The Moon and the planets"); // 3.12 Comet
            for (SkyWindow.Item it : iv.worlds) itemRow(it, iv);
        }
        if (!iv.sats.isEmpty()) {
            heading("Satellites, flying over");
            for (SkyWindow.Item it : iv.sats) itemRow(it, iv);
        }
        if (!iv.planes.isEmpty()) {
            heading("Planes, flying over");
            for (SkyWindow.Item it : iv.planes) itemRow(it, iv);
        }
        if (!iv.constellations.isEmpty()) {
            heading("Constellations");
            for (int k = 0; k < iv.constellations.size(); k++) conRow(iv.constellations.get(k), iv.conStars.get(k));
        }
        if (iv.stars.length > 0 && cat != null) {
            heading(ringsOn() ? "Stars, brightest first (◎: the camera sees it)" : "Stars, brightest first");
            int shown = Math.min(iv.stars.length, 40);
            for (int k = 0; k < shown; k++) starRow(cat.stars, iv.stars[k], toEnu);
            if (iv.stars.length > shown) infoRow(String.format(Locale.US, "…and %d fainter ones.", iv.stars.length - shown));
        }
        if (!iv.deep.isEmpty()) {
            heading("Galaxies, clusters and nebulae");
            for (SkyWindow.Item it : iv.deep) itemRow(it, iv);
        }
        if (!iv.hidden.isEmpty()) {
            heading("Hidden things: black holes, spacecraft, meteor showers");
            for (SkyWindow.Item it : iv.hidden) itemRow(it, iv);
        }
        inViewScroll.scrollTo(0, 0);
    }

    void closeInView() {
        if (inViewBox == null || inViewBox.getVisibility() != View.VISIBLE) return;
        inViewBox.setVisibility(View.GONE);
        chipStyle(bInView, false);
    }

    private void infoRow(String s) {
        inViewList.addView(text(s, 13, GREY, false), gap(5));
    }

    private void heading(String s) {
        inViewList.addView(text(s, 16, GOLD, true), gap(14));
    }

    /** A row of In view's list: its name, a line under it, a tap for its card. */
    private TextView listRow(String title, String line, int colour, View.OnClickListener tap) {
        SpannableStringBuilder b = new SpannableStringBuilder(title);
        if (!line.isEmpty()) {
            b.append('\n');
            int at = b.length();
            b.append(line);
            b.setSpan(new ForegroundColorSpan(GREY), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new RelativeSizeSpan(0.87f), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView t = text("", 15, colour, false);
        t.setText(b);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        t.setOnClickListener(tap);
        inViewList.addView(t);
        View rule = new View(this);
        rule.setBackgroundColor(LINE);
        inViewList.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return t;
    }

    /** "45° up in the south-east", "through the Earth: 30° below the horizon, north". */
    static String whereWords(double[] e) {
        double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, e[2])))), az = (Math.toDegrees(Math.atan2(e[0], e[1])) + 360) % 360;
        return (alt < -2 ? "through the Earth: " : "") + SkyPointer.where(alt, az);
    }

    private void itemRow(final SkyWindow.Item it, InView iv) {
        final double[] e = iv.enu.get(it);
        String where = e != null ? (it.kind == SkyWindow.Kind.COMET ? CometMark.whereWords(e) : whereWords(e)) : it.where(); // 3.12 Comet
        String line;
        if (it.kind == SkyWindow.Kind.SAT && !Double.isNaN(it.heightKm)) {
            line = WorldFacts.km(it.heightKm) + " up, " + WorldFacts.km(it.km) + " from you · " + where;
        } else if (it.kind == SkyWindow.Kind.PLANE) {
            line = (it.about.isEmpty() ? "" : cap(it.about) + " · ") + where;
        } else {
            String kind = it.kind == SkyWindow.Kind.MOON || it.kind == SkyWindow.Kind.SUN ? "" : cap(it.kind.word) + " · ";
            line = kind + where + (Double.isNaN(it.mag) || it.kind == SkyWindow.Kind.DEEP ? "" : String.format(Locale.US, " · magnitude %.1f", it.mag));
        }
        listRow(cap(it.name), line, e != null && e[2] < 0 ? DIM : WHITE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeInView();
                showCard(it, e);
            }
        });
    }

    private void conRow(final String abbr, final int n) {
        SkyHunt.Card hc = deck != null ? deck.get("con:" + abbr) : null;
        String means = hc != null && !hc.about.isEmpty() ? cap(hc.about) + " · " : "";
        listRow(BrightStars.constellation(abbr), means + n + (n == 1 ? " bright star" : " bright stars") + " of it on the screen", WHITE,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeInView();
                        showConstellation(abbr, n);
                    }
                });
    }

    private void starRow(BrightStars st, final int i, double[] toEnu) {
        String l = st.label(i), con = BrightStars.constellation(SkyWindow.constellationOf(st, i));
        boolean sees = sees(i);
        final double[] e = new double[3];
        Rot.apply(toEnu, st.dir[3 * i], st.dir[3 * i + 1], st.dir[3 * i + 2], e);
        String line = String.format(Locale.US, "Magnitude %.1f%s%s%s", st.vmag[i], st.ly[i] > 0 ? " · " + lightYears(st.ly[i]) + " away" : "",
                l.isEmpty() ? "" : " · in " + con, sees ? " · the camera sees it" : "");
        listRow((l.isEmpty() ? "A star in " + con : l) + (sees ? "  ◎" : ""), line, sees ? RING : e[2] < 0 ? DIM : WHITE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeInView();
                showStar(i, e);
            }
        });
    }

    /** A constellation's card: what it shows, its brightest stars on the screen, whether Sky Hunt has it. */
    void showConstellation(String abbr, int n) {
        hideTip();
        closeInView();
        findBox.setVisibility(View.GONE);
        selected = null;
        selectedStar = -1;
        SkyHunt.Card hc = deck != null ? deck.get("con:" + abbr) : null;
        cardTitle.setText(BrightStars.constellation(abbr));
        cardLine.setText(String.format(Locale.US, "Constellation · %d bright star%s of it on the screen", n, n == 1 ? "" : "s"));
        String means = hc != null ? hc.about : "";
        cardAbout.setText(means.isEmpty() ? "" : "It shows " + means + ".");
        cardAbout.setVisibility(means.isEmpty() ? View.GONE : View.VISIBLE);
        List<String> names = new ArrayList<String>();
        InView iv = inView;
        SkyWindow.Catalogue cat = catalogue;
        if (iv != null && cat != null) {
            for (int i : iv.stars) {
                if (names.size() >= 4) break;
                String l = cat.stars.label(i);
                if (!l.isEmpty() && abbr.equals(SkyWindow.constellationOf(cat.stars, i))) names.add(l + (sees(i) ? " ◎" : ""));
            }
        }
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < names.size(); k++) b.append(k == 0 ? "" : k == names.size() - 1 ? " and " : ", ").append(names.get(k));
        cardFacts.setText(names.isEmpty() ? "" : "Its brightest here: " + b + ".");
        cardFacts.setVisibility(names.isEmpty() ? View.GONE : View.VISIBLE);
        String story = hc == null || hunt == null ? "" : hunt.has(hc.id) ? "It's in your Sky Hunt collection." : "Not in your Sky Hunt collection yet.";
        cardStory.setText(story);
        cardStory.setVisibility(story.isEmpty() ? View.GONE : View.VISIBLE);
        cardRise.setText("");
        cardFind.setVisibility(View.GONE);
        cardShoot.setVisibility(View.GONE);
        cardBox.setVisibility(View.VISIBLE);
        window.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        window.invalidate();
    }

    /** A card's facts: a star next to the Sun, a planet's size, moons, day and year, the Moon tonight, a satellite's flight. */
    String factsOf(SkyWindow.Item it) {
        switch (it.kind) {
            case STAR: {
                int i = starIndex(it);
                return i >= 0 ? starFacts(i, it.about) : "";
            }
            case PLANET:
                return WorldFacts.planet(it.planet);
            case MOON: {
                Locator.Place p = place;
                // 3.12 Time travel: in the Earth's shadow, and what's near it (Events)
                return p == null ? "" : (WorldFacts.moon(MoonGeo.view(now() + offsetMs, p.latDeg, p.lonDeg).distKm) + " "
                        + com.brandon.nightsky.processing.Events.moonNow(now() + offsetMs, p.latDeg, p.lonDeg)).trim();
            }
            case SAT:
                return WorldFacts.satellite(it.heightKm, it.speedKmS);
            case PLANE: {
                Contrails.Outlook o = contrails;
                return o == null || Double.isNaN(it.heightKm) ? "" : Contrails.forPlane(o, it.heightKm * 1000 / Planes.FT);
            }
            default:
                return "";
        }
    }

    /** A star's facts (what kind of star it is, unless its card's {@code about} says so first), and whether the camera sees it. */
    String starFacts(int i, String about) {
        SkyWindow.Catalogue c = catalogue;
        if (c == null) return "";
        StarFacts sf = StarFacts.of(c.stars, i);
        String k = sf.kindShort();
        boolean said = !k.isEmpty() && about != null && about.toLowerCase(Locale.US).startsWith(k.toLowerCase(Locale.US));
        String f = said ? sf.details() : sf.line();
        if (sees(i)) f += (f.isEmpty() ? "" : "\n") + "◎ The camera sees it: one of the " + seenCount + " stars it caught just now.";
        return f;
    }

    /** The catalogue's star an item is (within a tenth of a degree), or -1. */
    int starIndex(SkyWindow.Item it) {
        SkyWindow.Catalogue c = catalogue;
        if (c == null || it.dir == null) return -1;
        BrightStars st = c.stars;
        double best = Math.cos(Math.toRadians(0.1));
        int k = -1;
        double[] d = it.dir;
        for (int i = 0; i < st.n; i++) {
            double dot = st.dir[3 * i] * d[0] + st.dir[3 * i + 1] * d[1] + st.dir[3 * i + 2] * d[2];
            if (dot > best) {
                best = dot;
                k = i;
            }
        }
        return k;
    }

    /** A satellite's card: when it will fly into the Earth's shadow and fade (a second at a time, on the worker). */
    void shadowWords(final SkyWindow.Item it) {
        final Locator.Place p = place;
        List<SatCatalog.Sat> b = brightSats;
        if (p == null || b == null || offsetMs != 0) return;
        SatCatalog.Sat found = null;
        for (SatCatalog.Sat s : b) {
            if (s.norad == it.norad) {
                found = s;
                break;
            }
        }
        if (found == null) return;
        final SatCatalog.Sat sat = found;
        final long t = now();
        wh.post(new Runnable() {
            @Override
            public void run() {
                int k = SkyWindow.shadowIn(sat, p.latDeg, p.lonDeg, heightKm(p), t, 900);
                final String w = k > 0 ? "It flies into the Earth's shadow in " + GpsClock.seconds(k * 1000L) + ": watch it fade out."
                        : k == 0 ? "It's in the Earth's shadow now." : "It stays in the sunlight for at least the next 15 minutes.";
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (selected != it || cardBox.getVisibility() != View.VISIBLE) return;
                        String f = cardFacts.getText().toString();
                        cardFacts.setText(f.isEmpty() ? w : f + "\n" + w);
                        cardFacts.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    /** A view's top in the window's own coordinates (the bars sit in the overlay, over the window). */
    float yIn(View v) {
        float y = 0;
        View x = v;
        while (x != null && x != overlay && x != root) {
            y += x.getTop();
            Object parent = x.getParent();
            x = parent instanceof View ? (View) parent : null;
        }
        return y;
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(dp(3), 0, dp(1), 0xFF000000);
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(dp(1), LINE);
        g.setCornerRadius(dp(14));
        l.setBackground(g);
        return l;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.BLACK : GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(GOLD);
        } else {
            g.setColor(0xFF101418);
            g.setStroke(dp(1), LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        return b;
    }

    private Button chip(String s, boolean on) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        chipStyle(b, on);
        return b;
    }

    void chipStyle(Button b, boolean on) { // 3.12 Red after dark: NightRed lights the Red chip
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(on ? 0xE03E2F00 : 0xB0000000);
        g.setStroke(dp(on ? 2 : 1), on ? GOLD : LINE);
        b.setBackground(g);
        b.setTextColor(on ? GOLD : GREY);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }

    /** Compass words (a small stand-in, so the pass card needn't reach into the processing package's own). */
    static final class Probes0 {
        static String compass(double az) {
            return com.brandon.nightsky.processing.Probes.compass(az);
        }
    }

    // ================================================================================================
    // the window itself: the camera's picture and the sky drawn over it

    final class WindowView extends View {
        final Paint picPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), textP = new Paint(Paint.ANTI_ALIAS_FLAG),
                small = new Paint(Paint.ANTI_ALIAS_FLAG), figP = new Paint(Paint.ANTI_ALIAS_FLAG), figDim = new Paint(Paint.ANTI_ALIAS_FLAG),
                figName = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), ringP = new Paint(Paint.ANTI_ALIAS_FLAG),
                ringName = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** The stars circled in the last drawing (3.5: the ones the camera sees), and the band they're drawn in (not under the bars). */
        int rings;
        float ringTop, ringBottom;
        final ScaleGestureDetector pinch;
        final GestureDetector taps;
        final float[] pt = new float[2];
        final double[] p2 = new double[2];
        private float[] verts, figLines, figLinesDim;
        private double[] bearings;
        private CameraModel bearingsFor;
        // what was drawn where (for taps and the caption): its place, its kind's rank, the item or the star
        int nHits;
        float[] hx = new float[4096], hy = new float[4096];
        int[] hRank = new int[4096], hStar = new int[4096];
        SkyWindow.Item[] hItem = new SkyWindow.Item[4096];
        double[][] hEnu = new double[4096][];
        // the labels to place: their text, where their thing is, its size, rank, colour
        final List<Label> labels = new ArrayList<Label>();
        final List<RectF> placed = new ArrayList<RectF>();
        double[] targetEnu;

        WindowView(Context c) {
            super(c);
            textP.setColor(WHITE);
            textP.setTextSize(dp(13));
            textP.setShadowLayer(dp(2), 0, dp(1), 0xFF000000);
            small.setColor(GREY);
            small.setTextSize(dp(11));
            small.setShadowLayer(dp(2), 0, dp(1), 0xFF000000);
            figP.setColor(0x7090CAF9);
            figP.setStrokeWidth(dp(1.2f));
            figDim.setColor(0x3890CAF9);
            figDim.setStrokeWidth(dp(1));
            figName.setColor(0xA090CAF9);
            figName.setTextSize(dp(12));
            figName.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
            figName.setShadowLayer(dp(2), 0, dp(1), 0xFF000000);
            stroke.setStyle(Paint.Style.STROKE);
            dash.setStyle(Paint.Style.STROKE);
            ringP.setStyle(Paint.Style.STROKE);
            ringP.setColor((RING & 0x00FFFFFF) | 0xC8000000);
            ringP.setStrokeWidth(dp(1.4f));
            ringName.setColor(RING);
            ringName.setTextSize(dp(12));
            ringName.setShadowLayer(dp(2), 0, dp(1), 0xFF000000);
            dash.setPathEffect(new DashPathEffect(new float[]{dp(8), dp(6)}, 0));
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector d) {
                    zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * d.getScaleFactor()));
                    texture.setScaleX(zoom);
                    texture.setScaleY(zoom);
                    invalidate();
                    return true;
                }
            });
            taps = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent e) {
                    return true;
                }

                @Override
                public boolean onSingleTapUp(MotionEvent e) {
                    tap(e.getX(), e.getY());
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    zoom = 1f;
                    texture.setScaleX(1f);
                    texture.setScaleY(1f);
                    invalidate();
                    return true;
                }
            });
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) hideTip();
            pinch.onTouchEvent(e);
            if (!pinch.isInProgress()) taps.onTouchEvent(e);
            return true;
        }

        /** What's under a tap: the nearest thing drawn there, things before plain stars. */
        void tap(float x, float y) {
            int best = -1;
            double bestScore = Double.MAX_VALUE;
            for (int k = 0; k < nHits; k++) {
                double dx = hx[k] - x, dy = hy[k] - y, d2 = dx * dx + dy * dy;
                boolean star = hItem[k] == null;
                double r = star ? dp(22) : dp(36);
                if (d2 > r * r) continue;
                double score = d2 * (star ? 2.5 : 1) + hRank[k] * dp(4) * dp(4);
                if (score < bestScore) {
                    bestScore = score;
                    best = k;
                }
            }
            if (best < 0) {
                if (cardBox.getVisibility() == View.VISIBLE) closeCard();
                else if (findBox.getVisibility() == View.VISIBLE) findBox.setVisibility(View.GONE);
                else if (inViewBox.getVisibility() == View.VISIBLE) closeInView();
                return;
            }
            if (hItem[best] != null) showCard(hItem[best], hEnu[best]);
            else showStar(hStar[best], hEnu[best]);
            invalidate();
        }

        private void hit(float x, float y, int rank, SkyWindow.Item it, int star, double[] enu) {
            if (nHits >= hx.length) return;
            hx[nHits] = x;
            hy[nHits] = y;
            hRank[nHits] = rank;
            hItem[nHits] = it;
            hStar[nHits] = star;
            hEnu[nHits] = enu;
            nHits++;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            nHits = 0;
            rings = 0;
            labels.clear();
            placed.clear();
            targetEnu = null;
            SkyWindow.Sky s = sky;
            SkyWindow.Catalogue cat = catalogue;
            Locator.Place p = place;
            double[] g = readings.latest();
            double y = yawDeg;
            long nowMs = now(), utc = nowMs + offsetMs;
            boolean cam = camOn && camera != null && !cameraFailed;
            if (!cam) c.drawColor(skyColour(s));
            if (g == null || Double.isNaN(y) || p == null) {
                lastView = null;
                caption(p == null ? "Where are you?" : "Hold the phone up to the sky", p == null ? "Night Sky needs your rough location to draw the sky for here." : "");
                return;
            }
            double[] sensorView = SkyWindow.viewToEnu(world(g, y));
            double[] viewToEnu = StarLock.orthonormal(Rot.mul(C, sensorView));
            double f = f1() * zoom;
            SkyWindow.View v = new SkyWindow.View(w, h, f, viewToEnu);
            lastView = v;
            SkyCamera.Frame pic = picture;
            boolean picShown = cam && pic != null && pic.picture != null && pic.camToEnu != null;
            if (picShown) picShown = drawPicture(c, v, sensorView, pic);
            if (cam && offsetMs != 0) c.drawColor(0xA0000000);
            double lat = p.latDeg * Astro.DEG, lon = p.lonDeg * Astro.DEG;
            double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(utc), lat, lon);
            double[] M = v.fromJ2000(toEnu);
            ringTop = topBar != null && topBar.getHeight() > 0 ? topBar.getBottom() : 0;
            ringBottom = barTop(h) - dp(6);
            if (deepSky != null) deepSky.band(c, v, M, p, utc); // 3.12 Deep sky: the Milky Way, under everything else
            ground(c, v, cam);
            figures(c, v, M, toEnu);
            if (cat != null) stars(c, v, M, toEnu, cat, picShown);
            if (s != null) items(c, v, M, toEnu, s, utc, nowMs, lat, lon);
            placeLabels(c, w, h);
            if (s != null) sunPath(c, v, s, p, utc);
            horizon(c, v);
            frame5x(c, v);
            guide(c, v, nowMs);
            reticle(c, w, h);
            huntStep(c, v, w, h, s, toEnu, nowMs);
            middle(v, w, h);
        }

        /** The sky's own colour, for the drawing without the camera: blue by day, through twilight to black. */
        int skyColour(SkyWindow.Sky s) {
            double sun = s != null ? s.sunAltDeg : -20;
            if (sun > 0) return 0xFF2E5C8A;
            if (sun > -6) return 0xFF1A2B4C;
            if (sun > -12) return 0xFF0B1426;
            return 0xFF03050B;
        }

        /** The night picture, put where the phone was while it was exposed (its lens's distortion followed): false if it can't be. */
        boolean drawPicture(Canvas c, SkyWindow.View v, double[] sensorView, SkyCamera.Frame pic) {
            CameraModel m = pic.model;
            int n = (MESH_W + 1) * (MESH_H + 1);
            if (bearings == null || bearingsFor != m) {
                bearings = new double[3 * n];
                double[] d = new double[3];
                int k = 0;
                double rw = SkyCamera.SCALE * pic.pw, rh = SkyCamera.SCALE * pic.ph;
                for (int j = 0; j <= MESH_H; j++) {
                    for (int i = 0; i <= MESH_W; i++) {
                        m.unproject(rw * i / MESH_W, rh * j / MESH_H, d);
                        bearings[k++] = d[0];
                        bearings[k++] = d[1];
                        bearings[k++] = d[2];
                    }
                }
                bearingsFor = m;
            }
            if (verts == null || verts.length != 2 * n) verts = new float[2 * n];
            // the camera's bearings into the screen's, both by the sensors (a lock corrects them alike)
            double[] A = Rot.mul(Rot.transpose(sensorView), pic.camToEnu);
            for (int k = 0; k < n; k++) {
                double bx = bearings[3 * k], by = bearings[3 * k + 1], bz = bearings[3 * k + 2];
                double x = A[0] * bx + A[1] * by + A[2] * bz, yy = A[3] * bx + A[4] * by + A[5] * bz, z = A[6] * bx + A[7] * by + A[8] * bz;
                if (!v.projectView(x, yy, z, p2)) return false;
                verts[2 * k] = (float) p2[0];
                verts[2 * k + 1] = (float) p2[1];
            }
            picPaint.setAlpha(offsetMs != 0 ? 110 : 255);
            c.drawBitmapMesh(pic.picture, MESH_W, MESH_H, verts, 0, null, 0, picPaint);
            return true;
        }

        /** Below the horizon: the ground, tinted, with the sky on the other side of the Earth showing through it. */
        void ground(Canvas c, SkyWindow.View v, boolean cam) {
            double[] R = v.viewToEnu;
            float w = v.width, h = v.height;
            float[][] corners = {{0, 0}, {w, 0}, {w, h}, {0, h}};
            Path path = new Path();
            int n = 0;
            for (int k = 0; k < 4; k++) {
                float[] a = corners[k], b = corners[(k + 1) % 4];
                double ua = up(R, v, a[0], a[1]), ub = up(R, v, b[0], b[1]);
                if (ua < 0) {
                    if (n++ == 0) path.moveTo(a[0], a[1]);
                    else path.lineTo(a[0], a[1]);
                }
                if ((ua < 0) != (ub < 0)) {
                    double t = ua / (ua - ub);
                    float x = (float) (a[0] + t * (b[0] - a[0])), yy = (float) (a[1] + t * (b[1] - a[1]));
                    if (n++ == 0) path.moveTo(x, yy);
                    else path.lineTo(x, yy);
                }
            }
            if (n < 3) return;
            path.close();
            fill.setColor(cam ? 0x8C0E1A10 : 0xE0101A12);
            c.drawPath(path, fill);
        }

        /** How far up a point of the screen looks (the sine of its height). */
        double up(double[] R, SkyWindow.View v, double sx, double sy) {
            double x = (sx - v.cx) / v.f, yy = (sy - v.cy) / v.f;
            return R[6] * x + R[7] * yy + R[8];
        }

        /** The horizon's line and its compass points. */
        /** Today's path of the Sun (3.7), worked out every ten minutes of the shown time: sunrise to sunset, the hours, the golden hours. */
        private com.brandon.nightsky.processing.DayGuide.Day pathDay;
        private List<double[]> pathPts, pathHours;
        private long pathFor = Long.MIN_VALUE;
        private double pathLat = Double.NaN, pathLon = Double.NaN;

        /** The Sun's path across today's sky, drawn by day and in twilight: dotted gold, its hours marked, sunrise and sunset named. */
        void sunPath(Canvas c, SkyWindow.View v, SkyWindow.Sky s, Locator.Place p, long utc) {
            if (s.sunAltDeg < -8) return;
            TimeZone tz = TimeZone.getDefault();
            if (pathPts == null || Math.abs(utc - pathFor) > 10 * 60_000L || pathLat != p.latDeg || pathLon != p.lonDeg) {
                pathDay = com.brandon.nightsky.processing.DayGuide.day(p.latDeg, p.lonDeg, utc, tz);
                pathPts = com.brandon.nightsky.processing.DayGuide.sunPath(pathDay, p.latDeg, p.lonDeg, 8);
                pathHours = com.brandon.nightsky.processing.DayGuide.hourMarks(pathDay, p.latDeg, p.lonDeg, tz);
                pathFor = utc;
                pathLat = p.latDeg;
                pathLon = p.lonDeg;
            }
            com.brandon.nightsky.processing.DayGuide.Day d = pathDay;
            if (d == null || d.sunrise == 0 || d.sunset == 0) return;
            stroke.setStrokeWidth(dp(2f));
            float px = Float.NaN, py = Float.NaN;
            double[] e = new double[3];
            for (double[] q : pathPts) {
                e[0] = q[1];
                e[1] = q[2];
                e[2] = q[3];
                long t = (long) q[0];
                boolean golden = t <= d.goldenAmEnd || t >= d.goldenPm;
                if (v.project(e, p2)) {
                    float x = (float) p2[0], yy = (float) p2[1];
                    if (!Float.isNaN(px) && Math.abs(x - px) + Math.abs(yy - py) < 2 * (v.width + v.height)) {
                        stroke.setColor(golden ? 0xD0FF8F00 : 0xB0FFD54F);
                        // dotted: every other piece
                        float mx = (px + x) / 2, my = (py + yy) / 2;
                        c.drawLine(px, py, mx, my, stroke);
                    }
                    px = x;
                    py = yy;
                } else {
                    px = Float.NaN;
                }
            }
            textP.setTextSize(dp(12));
            for (double[] q : pathHours) {
                e[0] = q[1];
                e[1] = q[2];
                e[2] = q[3];
                if (!v.project(e, p2) || !v.onScreen(p2[0], p2[1], -dp(6))) continue;
                float x = (float) p2[0], yy = (float) p2[1];
                fill.setColor(0xE0FFD54F);
                c.drawCircle(x, yy, dp(3), fill);
                textP.setColor(0xE0FFE082);
                String hr = SkyWindow.clock((long) q[0], tz).replace(":00", "");
                c.drawText(hr, x + dp(5), yy - dp(5), textP);
            }
            // sunrise and sunset where they meet the horizon
            String[] words = {"Sunrise " + SkyWindow.clock(d.sunrise, tz), "Sunset " + SkyWindow.clock(d.sunset, tz)};
            double[] azs = {d.sunriseAz, d.sunsetAz};
            for (int k = 0; k < 2; k++) {
                double a = Math.toRadians(azs[k]);
                if (!v.project(new double[]{Math.sin(a), Math.cos(a), 0}, p2) || !v.onScreen(p2[0], p2[1], -dp(6))) continue;
                float x = (float) p2[0], yy = (float) p2[1];
                fill.setColor(0xFFFF8F00);
                c.drawCircle(x, yy, dp(5), fill);
                textP.setColor(0xFFFFCC80);
                float tw = textP.measureText(words[k]);
                c.drawText(words[k], x - tw / 2, yy + dp(18), textP);
            }
            textP.setColor(WHITE);
            textP.setTextSize(dp(13));
        }

        void horizon(Canvas c, SkyWindow.View v) {
            String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
            stroke.setStrokeWidth(dp(1.5f));
            stroke.setColor(0xB08FBF8F);
            // the line: a great circle, so a straight line on the screen; drawn from points along it
            float px = Float.NaN, py = Float.NaN;
            for (int a = 0; a <= 360; a += 3) {
                double r = Math.toRadians(a);
                if (v.project(new double[]{Math.sin(r), Math.cos(r), 0}, p2)) {
                    float x = (float) p2[0], yy = (float) p2[1];
                    if (!Float.isNaN(px) && Math.abs(x - px) + Math.abs(yy - py) < 4 * (v.width + v.height)) c.drawLine(px, py, x, yy, stroke);
                    px = x;
                    py = yy;
                } else {
                    px = Float.NaN;
                }
            }
            for (int k = 0; k < 8; k++) {
                double r = Math.toRadians(45 * k);
                if (!v.project(new double[]{Math.sin(r), Math.cos(r), 0}, p2) || !v.onScreen(p2[0], p2[1], -dp(8))) continue;
                float x = (float) p2[0], yy = (float) p2[1];
                textP.setColor(k == 0 ? NORTH : 0xFFCFE8CF);
                textP.setTextSize(dp(k % 2 == 0 ? 16 : 13));
                float tw = textP.measureText(names[k]);
                c.drawLine(x, yy - dp(6), x, yy + dp(6), stroke);
                c.drawText(names[k], x - tw / 2, yy - dp(10), textP);
            }
            textP.setColor(WHITE);
            textP.setTextSize(dp(13));
        }

        /** The constellations' figures, and their names. */
        void figures(Canvas c, SkyWindow.View v, double[] M, double[] toEnu) {
            List<Figures.Figure> all = Figures.all();
            int nl = 0, nd = 0;
            if (figLines == null) {
                figLines = new float[4 * 1400];
                figLinesDim = new float[4 * 1400];
            }
            double f = v.f, cx = v.cx, cy = v.cy;
            float margin = Math.max(v.width, v.height);
            for (Figures.Figure fg : all) {
                for (double[][] run : fg.runs) {
                    for (int k = 0; k + 1 < run.length; k++) {
                        double[] a = run[k], b = run[k + 1];
                        double za = M[6] * a[0] + M[7] * a[1] + M[8] * a[2], zb = M[6] * b[0] + M[7] * b[1] + M[8] * b[2];
                        if (za < 0.05 || zb < 0.05) continue;
                        float xa = (float) (cx + f * (M[0] * a[0] + M[1] * a[1] + M[2] * a[2]) / za);
                        float ya = (float) (cy + f * (M[3] * a[0] + M[4] * a[1] + M[5] * a[2]) / za);
                        float xb = (float) (cx + f * (M[0] * b[0] + M[1] * b[1] + M[2] * b[2]) / zb);
                        float yb = (float) (cy + f * (M[3] * b[0] + M[4] * b[1] + M[5] * b[2]) / zb);
                        if (Math.max(xa, xb) < -margin || Math.min(xa, xb) > v.width + margin || Math.max(ya, yb) < -margin
                                || Math.min(ya, yb) > v.height + margin) continue;
                        double upA = toEnu[6] * a[0] + toEnu[7] * a[1] + toEnu[8] * a[2], upB = toEnu[6] * b[0] + toEnu[7] * b[1] + toEnu[8] * b[2];
                        boolean below = upA + upB < 0;
                        float[] arr = below ? figLinesDim : figLines;
                        int o = below ? nd : nl;
                        if (o + 4 > arr.length) continue;
                        arr[o] = xa;
                        arr[o + 1] = ya;
                        arr[o + 2] = xb;
                        arr[o + 3] = yb;
                        if (below) nd += 4;
                        else nl += 4;
                    }
                }
                if (zoom <= 3.5f) {
                    double[] l = fg.label;
                    double z = M[6] * l[0] + M[7] * l[1] + M[8] * l[2];
                    if (z > 0.3) {
                        float x = (float) (cx + f * (M[0] * l[0] + M[1] * l[1] + M[2] * l[2]) / z);
                        float yy = (float) (cy + f * (M[3] * l[0] + M[4] * l[1] + M[5] * l[2]) / z);
                        if (v.onScreen(x, yy, -dp(10))) {
                            boolean below = toEnu[6] * l[0] + toEnu[7] * l[1] + toEnu[8] * l[2] < 0;
                            labels.add(new Label(BrightStars.constellation(fg.abbr), x, yy, 0, 90, figName, below, true));
                        }
                    }
                }
            }
            if (nl > 0) c.drawLines(figLines, 0, nl, figP);
            if (nd > 0) c.drawLines(figLinesDim, 0, nd, figDim);
        }

        /** The faintest star drawn at this zoom. */
        float starLimit() {
            return (float) Math.min(SkyWindow.DOT_MAG + 0.5, 5.0 + 2.5 * Math.log10(Math.max(0.5, zoom)));
        }

        /** The stars, as dots of their colour and brightness (fainter over the camera's own stars at night). */
        void stars(Canvas c, SkyWindow.View v, double[] M, double[] toEnu, SkyWindow.Catalogue cat, boolean picShown) {
            BrightStars st = cat.stars;
            if (st == null) return;
            float lim = starLimit();
            double f = v.f, cx = v.cx, cy = v.cy;
            double[] d = st.dir;
            float base = dp(1);
            // the stars the camera caught in the lock's frame: each circled, and named when it has a name (3.5)
            boolean[] seen = ringsOn() ? seenStars : null;
            for (int k = 0; k < cat.dots.length; k++) {
                int i = cat.dots[k];
                float mag = st.vmag[i];
                if (mag > lim) break;
                double dx = d[3 * i], dy = d[3 * i + 1], dz = d[3 * i + 2];
                double z = M[6] * dx + M[7] * dy + M[8] * dz;
                if (z < 0.05) continue;
                float x = (float) (cx + f * (M[0] * dx + M[1] * dy + M[2] * dz) / z);
                float yy = (float) (cy + f * (M[3] * dx + M[4] * dy + M[5] * dz) / z);
                if (x < -10 || yy < -10 || x > v.width + 10 || yy > v.height + 10) continue;
                boolean below = toEnu[6] * dx + toEnu[7] * dy + toEnu[8] * dz < 0;
                float r = base * Math.max(0.7f, (lim + 1.2f - mag) * 0.55f);
                int col = cat.colours[i];
                int alpha = picShown ? 120 : 255;
                if (below) alpha = alpha * 45 / 100;
                fill.setColor((col & 0x00FFFFFF) | (alpha << 24));
                c.drawCircle(x, yy, r, fill);
                if (i == selectedStar) {
                    stroke.setColor(GOLD);
                    stroke.setStrokeWidth(dp(2));
                    c.drawCircle(x, yy, r + dp(9), stroke);
                }
                if (seen != null && i < seen.length && seen[i] && !below && yy > ringTop && yy < ringBottom) {
                    c.drawCircle(x, yy, r + dp(6), ringP);
                    rings++;
                    if (!st.name[i].isEmpty()) {
                        labels.add(new Label(st.name[i], x, yy, r + dp(6), 4 + (int) Math.max(0, Math.min(4, mag)), ringName, false, false));
                    }
                }
                hit(x, yy, 9, null, i, new double[]{toEnu[0] * dx + toEnu[1] * dy + toEnu[2] * dz, toEnu[3] * dx + toEnu[4] * dy + toEnu[5] * dz,
                        toEnu[6] * dx + toEnu[7] * dy + toEnu[8] * dz});
            }
        }

        /** Where an item is at the window's moment (east-north-up). */
        double[] enuOf(SkyWindow.Item it, long utc, long nowMs, double[] toEnu, double lat, double lon) {
            switch (it.kind) {
                case MOON:
                    return Astro.moonEnu(utc, lat, lon);
                case SUN:
                    return Astro.sunEnu(utc, lat, lon);
                case SAT:
                case PLANE:
                    return SkyWindow.satAt(it, it.placedMs > 0 ? it.placedMs : satsMs, nowMs);
                default:
                    if (it.dir != null) {
                        double[] e = new double[3];
                        Rot.apply(toEnu, it.dir[0], it.dir[1], it.dir[2], e);
                        return e;
                    }
                    return it.enu;
            }
        }

        /** The Moon, the Sun, the planets, the deep sky, the unseen, the spacecraft, the showers' radiants, the satellites and the planes. */
        void items(Canvas c, SkyWindow.View v, double[] M, double[] toEnu, SkyWindow.Sky s, long utc, long nowMs, double lat, double lon) {
            double starLab = 2.0 + 1.6 * Math.log(Math.max(0.5, zoom)) / Math.log(2);
            double deepLim = 5.0 + 2.0 * Math.log(Math.max(0.5, zoom)) / Math.log(2);
            List<SkyWindow.Item> all = new ArrayList<SkyWindow.Item>(s.items);
            if (offsetMs == 0) {
                all.addAll(sats);
                all.addAll(planes);
            }
            double[] sunEnu = Astro.sunEnu(utc, lat, lon);
            for (SkyWindow.Item it : all) {
                // a satellite or plane is placed afresh every second: the card's one is followed to its new placing
                if (selected != null && it != selected && it.moving() && it.same(selected)) selected = it;
                boolean chosen = it == selected || it == target || (target != null && it.same(target));
                if (it.kind == SkyWindow.Kind.XRAY && !xray && !chosen) continue;
                if (it.kind == SkyWindow.Kind.DEEP && !chosen && !Double.isNaN(it.mag) && it.mag > deepLim) continue;
                double[] e = enuOf(it, utc, nowMs, toEnu, lat, lon);
                if (e == null) continue;
                if (target != null && it.same(target)) {
                    targetEnu = e;
                    if (it != target) target = it;
                }
                if (!v.project(e, p2)) continue;
                float x = (float) p2[0], yy = (float) p2[1];
                if (!v.onScreen(x, yy, dp(30))) continue;
                boolean below = e[2] < 0;
                int a = below ? 130 : 255;
                float r = marker(c, it, x, yy, v, e, sunEnu, a);
                if (chosen) {
                    stroke.setColor(it == target ? GREEN : GOLD);
                    stroke.setStrokeWidth(dp(2));
                    c.drawCircle(x, yy, r + dp(10), stroke);
                }
                int rank = rank(it);
                hit(x, yy, rank, it, -1, e);
                boolean label = it.kind != SkyWindow.Kind.STAR || chosen || it.mag <= starLab;
                if (label) labels.add(new Label(it.name.startsWith("the ") ? cap(it.name.substring(4)) : it.name, x, yy, r, rank, textP, below, false));
            }
            // the target, if it's out of the sky's list (a star tapped, or the window's time moved on)
            if (target != null && targetEnu == null) targetEnu = enuOf(target, utc, nowMs, toEnu, lat, lon);
        }

        int rank(SkyWindow.Item it) {
            switch (it.kind) {
                case SUN:
                case MOON:
                    return 0;
                case PLANET:
                case SAT:
                case PLANE:
                case COMET: // 3.12 Comet
                    return 1;
                case PROBE:
                case POINT:
                case SHOWER:
                    return 2;
                case BLACK_HOLE:
                    return 3;
                case STAR:
                    return 4 + (int) Math.max(0, Math.min(4, it.mag));
                case DEEP:
                    return 6;
                default:
                    return 7;
            }
        }

        /** Draws an item's mark; its radius. */
        float marker(Canvas c, SkyWindow.Item it, float x, float y, SkyWindow.View v, double[] e, double[] sunEnu, int alpha) {
            if (it.deep != null && deepSky != null) { // 3.12 Deep sky: its real size and shape (0: too small, today's oval)
                float r = deepSky.glyph(c, it, x, y, alpha);
                if (r > 0) return r;
            }
            int col = (it.colour & 0x00FFFFFF) | (alpha << 24);
            fill.setColor(col);
            stroke.setColor(col);
            stroke.setStrokeWidth(dp(1.5f));
            switch (it.kind) {
                case MOON: {
                    float r = (float) Math.max(dp(7), v.f * Math.tan(Math.toRadians(0.26)));
                    moon(c, x, y, r, v, e, sunEnu, alpha);
                    return r;
                }
                case SUN: {
                    float r = (float) Math.max(dp(9), v.f * Math.tan(Math.toRadians(0.27)));
                    c.drawCircle(x, y, r, fill);
                    for (int k = 0; k < 8; k++) {
                        double a = Math.PI * k / 4;
                        c.drawLine(x + (float) Math.cos(a) * (r + dp(3)), y + (float) Math.sin(a) * (r + dp(3)), x + (float) Math.cos(a) * (r + dp(9)),
                                y + (float) Math.sin(a) * (r + dp(9)), stroke);
                    }
                    return r + dp(9);
                }
                case PLANET: {
                    float r = dp(Math.max(3f, Math.min(7f, (float) (4.5 - 0.8 * (Double.isNaN(it.mag) ? 1 : it.mag)))));
                    c.drawCircle(x, y, r, fill);
                    if (it.planet == 4) {
                        // Saturn's rings
                        RectF ring = new RectF(x - 2.3f * r, y - 0.8f * r, x + 2.3f * r, y + 0.8f * r);
                        c.drawOval(ring, stroke);
                    }
                    return r;
                }
                case DWARF:
                    c.drawCircle(x, y, dp(2.5f), fill);
                    return dp(2.5f);
                case COMET: // 3.12 Comet: a head and a tail away from the Sun
                    return CometMark.draw(c, it, x, y, v, e, sunEnu, col, dp(100) / 100f);
                case STAR:
                    return dp(3);
                case DEEP: {
                    RectF o = new RectF(x - dp(7), y - dp(4.5f), x + dp(7), y + dp(4.5f));
                    c.drawOval(o, stroke);
                    return dp(7);
                }
                case BLACK_HOLE: {
                    fill.setColor(alpha << 24);
                    c.drawCircle(x, y, dp(5), fill);
                    stroke.setStrokeWidth(dp(2));
                    c.drawCircle(x, y, dp(8), stroke);
                    dash.setColor(col);
                    dash.setStrokeWidth(dp(1));
                    c.drawCircle(x, y, dp(13), dash);
                    return dp(13);
                }
                case XRAY: {
                    c.drawCircle(x, y, dp(6), stroke);
                    c.drawLine(x - dp(9), y, x - dp(3), y, stroke);
                    c.drawLine(x + dp(3), y, x + dp(9), y, stroke);
                    return dp(9);
                }
                case PROBE: {
                    Path d = new Path();
                    d.moveTo(x, y - dp(7));
                    d.lineTo(x + dp(6), y);
                    d.lineTo(x, y + dp(7));
                    d.lineTo(x - dp(6), y);
                    d.close();
                    c.drawPath(d, stroke);
                    return dp(7);
                }
                case POINT:
                    c.drawLine(x - dp(7), y, x + dp(7), y, stroke);
                    c.drawLine(x, y - dp(7), x, y + dp(7), stroke);
                    return dp(7);
                case SHOWER:
                    for (int k = 0; k < 8; k++) {
                        double a = Math.PI * k / 4 + 0.2;
                        c.drawLine(x + (float) Math.cos(a) * dp(5), y + (float) Math.sin(a) * dp(5), x + (float) Math.cos(a) * dp(15),
                                y + (float) Math.sin(a) * dp(15), stroke);
                    }
                    return dp(15);
                case SAT: {
                    c.drawCircle(x, y, dp(3.5f), fill);
                    // which way it's going: a short tail behind it
                    if (it.enuNext != null && v.project(SkyWindow.satAt(it, it.placedMs > 0 ? it.placedMs : satsMs, now() - 4000), p2)) {
                        stroke.setColor((alpha / 2) << 24 | 0xFFFFFF);
                        c.drawLine((float) p2[0], (float) p2[1], x, y, stroke);
                    }
                    return dp(4);
                }
                case PLANE: {
                    // a plane's shape, its nose the way it flies across the screen
                    float ang = 0;
                    if (it.enuNext != null && v.project(SkyWindow.satAt(it, it.placedMs, now() + 2000), p2)) {
                        double dx = p2[0] - x, dy = p2[1] - y;
                        if (dx * dx + dy * dy > 0.25) ang = (float) Math.toDegrees(Math.atan2(dy, dx)) + 90;
                    }
                    float r = dp(9);
                    c.save();
                    c.rotate(ang, x, y);
                    fill.setColor((alpha << 24) | 0x101010);
                    c.drawPath(HuntArt.plane(x, y, r + dp(1.5f)), fill);
                    fill.setColor(col);
                    c.drawPath(HuntArt.plane(x, y, r), fill);
                    c.restore();
                    return r;
                }
                default:
                    c.drawCircle(x, y, dp(3), fill);
                    return dp(3);
            }
        }

        /** The Moon in its phase: the side toward the Sun lit, the terminator an ellipse. */
        void moon(Canvas c, float x, float y, float r, SkyWindow.View v, double[] e, double[] sunEnu, int alpha) {
            double cosE = e[0] * sunEnu[0] + e[1] * sunEnu[1] + e[2] * sunEnu[2];
            double k = (1 - cosE) / 2;
            fill.setColor((alpha * 70 / 100) << 24 | 0x2E3338);
            c.drawCircle(x, y, r, fill);
            // the Sun's way on the screen, from the Moon
            double[] t = {sunEnu[0] - cosE * e[0], sunEnu[1] - cosE * e[1], sunEnu[2] - cosE * e[2]};
            double tn = Math.sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]);
            double ang = 0;
            if (tn > 1e-9) {
                double[] q = {e[0] + 0.01 * t[0] / tn, e[1] + 0.01 * t[1] / tn, e[2] + 0.01 * t[2] / tn};
                if (v.project(q, p2)) ang = Math.toDegrees(Math.atan2(p2[1] - y, p2[0] - x));
            }
            Path half = new Path();
            half.addArc(new RectF(-r, -r, r, r), -90, 180);
            half.close();
            float b = (float) (r * Math.abs(1 - 2 * k));
            Path ell = new Path();
            ell.addOval(new RectF(-b, -r, b, r), Path.Direction.CW);
            Path lit = new Path();
            lit.op(half, ell, k < 0.5 ? Path.Op.DIFFERENCE : Path.Op.UNION);
            c.save();
            c.translate(x, y);
            c.rotate((float) ang);
            fill.setColor((alpha << 24) | 0xFFF8E1);
            c.drawPath(lit, fill);
            c.restore();
        }

        /** The labels, most important first, each where it doesn't cover another; figures' names last. */
        void placeLabels(Canvas c, int w, int h) {
            Collections.sort(labels, new Comparator<Label>() {
                @Override
                public int compare(Label a, Label b) {
                    return Integer.compare(a.rank, b.rank);
                }
            });
            // the middle, the bars at the top and bottom (with the caption) and the tip are kept clear
            float mr = aiming != null ? dp(54) : dp(22);
            RectF mid = new RectF(w / 2f - mr, h / 2f - mr, w / 2f + mr, h / 2f + mr);
            placed.add(mid);
            if (topBar != null && topBar.getHeight() > 0) placed.add(new RectF(0, 0, w, topBar.getBottom()));
            if (banner != null && banner.getVisibility() == View.VISIBLE && banner.getHeight() > 0) {
                placed.add(new RectF(0, 0, w, banner.getBottom()));
            }
            if (bottomBar != null && bottomBar.getHeight() > 0) placed.add(new RectF(0, barTop(h) - dp(4), w, h));
            if (tipView != null && tipView.getVisibility() == View.VISIBLE && tipView.getAlpha() > 0.3f) {
                placed.add(new RectF(tipView.getLeft(), tipView.getTop(), tipView.getRight(), tipView.getBottom()));
            }
            HashSet<String> said = new HashSet<String>();
            for (Label l : labels) {
                // a star named by its ring and by its own label: once
                if (!l.centred && said.contains(l.text)) continue;
                Paint pp = l.paint;
                float tw = pp.measureText(l.text), th = pp.getTextSize();
                float gapPx = dp(4);
                RectF r;
                if (l.centred) {
                    r = new RectF(l.x - tw / 2, l.y - th / 2, l.x + tw / 2, l.y + th / 2);
                    if (overlaps(r)) continue;
                } else {
                    r = new RectF(l.x + l.r + gapPx, l.y - th * 0.7f, l.x + l.r + gapPx + tw, l.y + th * 0.35f);
                    if (overlaps(r) || r.right > w) {
                        r = new RectF(l.x - l.r - gapPx - tw, l.y - th * 0.7f, l.x - l.r - gapPx, l.y + th * 0.35f);
                        if (overlaps(r) || r.left < 0) continue;
                    }
                }
                placed.add(r);
                if (!l.centred) said.add(l.text);
                int old = pp.getAlpha();
                if (l.below) pp.setAlpha(old * 55 / 100);
                c.drawText(l.text, r.left, l.centred ? r.bottom - th * 0.2f : l.y + th * 0.35f, pp);
                pp.setAlpha(old);
            }
        }

        /** The top of what the bottom's bar shows (the caption, the card, the chips; the tabs under them), or the bottom. */
        float barTop(int h) {
            if (bottomBar == null || bottomBar.getHeight() <= 0) return h;
            float base = yIn(bottomBar), top = base + bottomBar.getHeight();
            for (int k = 0; k < bottomBar.getChildCount(); k++) {
                View ch = bottomBar.getChildAt(k);
                boolean shows = ch.getVisibility() == View.VISIBLE && !(ch instanceof TextView && !(ch instanceof Button)
                        && ((TextView) ch).getText().length() == 0);
                if (shows) top = Math.min(top, base + ch.getTop());
            }
            return top;
        }

        boolean overlaps(RectF r) {
            for (RectF o : placed) if (RectF.intersects(o, r)) return true;
            return false;
        }

        /** The 5x camera's frame, when the Moon or Jupiter is being found or looked at. */
        void frame5x(Canvas c, SkyWindow.View v) {
            SkyWindow.Item t = target != null ? target : selected;
            boolean show = t != null && !t.shoot.isEmpty() && !Double.isNaN(teleW);
            boolean inFrame = false;
            if (show) {
                float fw = (float) (v.f * Math.tan(Math.toRadians(teleW / 2))), fh = (float) (v.f * Math.tan(Math.toRadians(teleH / 2)));
                RectF r = new RectF(v.width / 2f - fw, v.height / 2f - fh, v.width / 2f + fw, v.height / 2f + fh);
                double[] e = t == target ? targetEnu : null;
                if (e == null) {
                    for (int k = 0; k < nHits; k++) if (hItem[k] == t) e = hEnu[k];
                }
                if (e != null && v.project(e, p2)) inFrame = r.contains((float) p2[0], (float) p2[1]) && e[2] > 0;
                dash.setColor(inFrame ? GREEN : GOLD);
                dash.setStrokeWidth(dp(2));
                c.drawRect(r, dash);
                small.setColor(inFrame ? GREEN : GOLD);
                c.drawText(inFrame ? "In the 5x camera's frame" : "The 5x camera's frame", r.left + dp(4), r.top - dp(5), small);
                small.setColor(GREY);
            }
            boolean want = show && inFrame && offsetMs == 0;
            if (want != (bShoot.getVisibility() == View.VISIBLE)) {
                bShoot.setVisibility(want ? View.VISIBLE : View.GONE);
                if (want) bShoot.setText("moon".equals(t.shoot) ? "Shoot the Moon with the 5x" : "venus".equals(t.shoot) ? "Spot Venus with the 5x"
                        : "plane".equals(t.shoot) ? "Spot the plane with the 5x" : "comet".equals(t.shoot) ? CometShot.BUTTON // 3.12 Comet
                        : "Shoot Jupiter's moons with the 5x");
            }
        }

        /** The way to what's being found: an arrow at the edge, then a ring on it, then a buzz. */
        void guide(Canvas c, SkyWindow.View v, long nowMs) {
            SkyWindow.Item t = target;
            if (t == null || targetEnu == null) return;
            double got = t.shoot.isEmpty() || Double.isNaN(teleW) ? GOT_DEG : Math.max(1.0, 0.35 * Math.min(teleW, teleH));
            SkyWindow.Guide g = SkyWindow.guide(v, t, targetEnu, got);
            float pulse = (float) (0.5 + 0.5 * Math.sin(nowMs / 180.0));
            if (g.onScreen) {
                stroke.setColor(GREEN);
                stroke.setStrokeWidth(dp(3));
                c.drawCircle((float) g.x, (float) g.y, dp(20) + dp(8) * pulse, stroke);
            } else {
                double a = Math.toRadians(g.arrowDeg);
                float cx = v.width / 2f, cy = v.height / 2f, R = Math.min(v.width, v.height) * 0.36f;
                float ax = cx + (float) Math.sin(a) * R, ay = cy - (float) Math.cos(a) * R;
                // a slim head on a short stem, nudging outward and back
                float sa = (float) Math.sin(a), ca = (float) Math.cos(a), push = dp(6) * pulse;
                float bx = ax + sa * push, by = ay - ca * push;
                float L = dp(30), W2 = dp(12), stem = dp(22);
                Path arrow = new Path();
                arrow.moveTo(bx + sa * L, by - ca * L);
                arrow.lineTo(bx + ca * W2, by + sa * W2);
                arrow.lineTo(bx - ca * W2, by - sa * W2);
                arrow.close();
                fill.setColor(GREEN);
                c.drawPath(arrow, fill);
                stroke.setColor(GREEN);
                stroke.setStrokeWidth(dp(7));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(bx + sa * dp(2), by - ca * dp(2), bx - sa * stem, by + ca * stem, stroke);
                stroke.setStrokeCap(Paint.Cap.BUTT);
            }
            if (g.got && !gotTarget) {
                gotTarget = true;
                gotAtMs = nowMs;
                performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            } else if (!g.got && g.offDeg > 2.5 * got) {
                gotTarget = false;
            }
            String name = cap(t.name);
            String words = g.got ? "Got it! " + name + (t.shoot.isEmpty() ? "" : " is in the 5x camera's frame")
                    : name + ": " + g.words + String.format(Locale.US, " · %.0f° away", g.offDeg);
            caption(words, g.got ? t.where() + (t.about.isEmpty() ? "" : " · " + t.about) : "Tap Find to choose something else");
            // the pulse, about 25 times a second (the sensors redraw the window more often than that while it's held)
            postInvalidateDelayed(PULSE_MS);
        }

        /**
         * Sky Hunt: what the middle is on to catch (only now, not in time travel), the ring filling while it's held there
         * and what it's worth, then the catch; and the burst after one.
         */
        void huntStep(Canvas c, SkyWindow.View v, int w, int h, SkyWindow.Sky s, double[] toEnu, long nowMs) {
            if (snapping) return;
            long up = SystemClock.uptimeMillis();
            SkyHunt hu = hunt;
            SkyHunt.Deck d = deck;
            boolean locked = locked();
            SkyHunt.Aim a = null;
            if (hu != null && d != null && s != null && offsetMs == 0 && !catching) {
                double[] axis = v.axis(), aj = new double[3];
                Rot.apply(Rot.transpose(toEnu), axis[0], axis[1], axis[2], aj);
                a = hu.aim(d, s, liveSats(nowMs), axis, aj, locked);
            }
            boolean was = aiming != null;
            aimProgress = hold.update(a != null ? a.card.id : null, up);
            aiming = a;
            if (was != (a != null)) updateHuntChip();
            float cx = w / 2f, cy = h / 2f, r = dp(27);
            if (a != null) {
                int col = a.mission ? GOLD : a.foil != null ? FoilArt.ring(nowMs) : a.fresh ? HUNT : GREEN; // foils (3.11): a rainbow ring
                stroke.setStrokeWidth(dp(5));
                stroke.setColor(0x50FFFFFF);
                c.drawCircle(cx, cy, r, stroke);
                stroke.setColor(col);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, (float) (360 * aimProgress), false, stroke);
                stroke.setStrokeCap(Paint.Cap.BUTT);
                // what it's worth, over the ring
                String worth = FoilArt.ringWords(a, hu.worth(d, a, locked)); // foils (3.11): "✦ Foil! +40"
                textP.setColor(col);
                textP.setTextSize(dp(16));
                textP.setTypeface(Typeface.DEFAULT_BOLD);
                c.drawText(worth, cx - textP.measureText(worth) / 2, cy - r - dp(9), textP);
                textP.setTypeface(Typeface.DEFAULT);
                textP.setTextSize(dp(13));
                textP.setColor(WHITE);
                if (aimProgress >= 1) {
                    catching = true;
                    hold.reset();
                    final SkyHunt.Aim got = a;
                    final boolean lk = locked;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            catchIt(got, lk);
                        }
                    });
                }
                postInvalidateDelayed(PULSE_MS);
            }
            if (burstMs > 0) {
                float t = (up - burstMs) / (float) BURST_MS;
                if (t >= 1 || t < 0) {
                    burstMs = 0;
                } else {
                    int alpha = (int) (255 * (1 - t));
                    stroke.setStrokeWidth(dp(1) + dp(4) * (1 - t));
                    stroke.setColor((alpha << 24) | (GOLD & 0xFFFFFF));
                    c.drawCircle(cx, cy, r + dp(90) * t, stroke);
                    stroke.setColor((alpha << 24) | (HUNT & 0xFFFFFF));
                    c.drawCircle(cx, cy, r + dp(50) * t, stroke);
                    for (int k = 0; k < 12; k++) {
                        double ang = Math.PI * k / 6 + 0.26;
                        float r0 = r + dp(20) + dp(70) * t, r1 = r0 + dp(14) * (1 - t);
                        c.drawLine(cx + (float) Math.cos(ang) * r0, cy + (float) Math.sin(ang) * r0, cx + (float) Math.cos(ang) * r1,
                                cy + (float) Math.sin(ang) * r1, stroke);
                    }
                    postInvalidateDelayed(PULSE_MS);
                }
            }
        }

        /** The satellites and the planes where they're drawn now (copies: the lists are the worker's). */
        List<SkyWindow.Item> liveSats(long nowMs) {
            List<SkyWindow.Item> ss = new ArrayList<SkyWindow.Item>(sats), out = new ArrayList<SkyWindow.Item>();
            ss.addAll(planes);
            long at = satsMs;
            for (SkyWindow.Item it : ss) {
                double[] e = SkyWindow.satAt(it, it.placedMs > 0 ? it.placedMs : at, nowMs);
                if (e == null) continue;
                SkyWindow.Item q = new SkyWindow.Item(it.name, it.kind);
                q.norad = it.norad;
                q.hex = it.hex;
                q.cards = it.cards;
                q.km = it.km;
                q.enu = e;
                q.altDeg = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, e[2]))));
                out.add(q);
            }
            return out;
        }

        /** The middle of the window. */
        void reticle(Canvas c, int w, int h) {
            float cx = w / 2f, cy = h / 2f, r = dp(16);
            stroke.setColor(0x90FFFFFF);
            stroke.setStrokeWidth(dp(1.5f));
            c.drawCircle(cx, cy, r, stroke);
            c.drawLine(cx - r - dp(6), cy, cx - r + dp(4), cy, stroke);
            c.drawLine(cx + r - dp(4), cy, cx + r + dp(6), cy, stroke);
            c.drawLine(cx, cy - r - dp(6), cx, cy - r + dp(4), stroke);
            c.drawLine(cx, cy + r - dp(4), cx, cy + r + dp(6), stroke);
        }

        /** The caption, when nothing's being found: what's in the middle, and where the window looks. */
        void middle(SkyWindow.View v, int w, int h) {
            if (target != null && targetEnu != null) return;
            SkyHunt.Aim a = aiming;
            SkyHunt hu = hunt;
            SkyHunt.Deck d = deck;
            if (a != null && hu != null && d != null) {
                String what = a.mission ? "Today's quest! " : a.phase != null && !hu.has(a.phase) && hu.has(a.card.id) ? "New phase! "
                        : a.fresh ? "New! " : "";
                caption(what + cap(a.card.title()), String.format(Locale.US, "Hold it in the middle to catch it · +%d points%s", hu.worth(d, a, locked()),
                        a.upgrade ? " now the stars check it" : ""));
                return;
            }
            double[] axis = v.axis();
            double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, axis[2])))), az = (Math.toDegrees(Math.atan2(axis[0], axis[1])) + 360) % 360;
            int best = -1;
            double bestScore = Double.MAX_VALUE, reach = Math.min(w, h) * 0.09;
            for (int k = 0; k < nHits; k++) {
                double dx = hx[k] - w / 2.0, dy = hy[k] - h / 2.0, d2 = dx * dx + dy * dy;
                boolean star = hItem[k] == null;
                if (d2 > reach * reach * (star ? 0.4 : 1)) continue;
                double score = d2 * (star ? 3 : 1) + hRank[k] * reach * reach * 0.05;
                if (score < bestScore) {
                    bestScore = score;
                    best = k;
                }
            }
            String where = (alt < -2 ? "Through the Earth: " : "Looking ") + SkyPointer.where(alt, az);
            if (best < 0) {
                String mw = deepSky != null ? deepSky.middleWords(v) : null; // 3.12 Deep sky: on the Milky Way
                if (mw != null) caption("The Milky Way", mw + " · " + where);
                else caption("", where + (alt < -2 ? ". This is the sky on the other side of the planet." : ""));
                return;
            }
            String name, about;
            if (hItem[best] != null) {
                SkyWindow.Item it = hItem[best];
                name = cap(it.name);
                about = it.about;
            } else {
                SkyWindow.Catalogue cat = catalogue;
                int i = hStar[best];
                String l = cat != null ? cat.stars.label(i) : "";
                name = l.isEmpty() ? "A star in " + (cat != null ? BrightStars.constellation(SkyWindow.constellationOf(cat.stars, i)) : "the sky") : l;
                about = cat != null && cat.stars.ly[i] > 0 ? lightYears(cat.stars.ly[i]) + " away" : "";
            }
            caption(name, (about.isEmpty() ? "" : cap(about) + " · ") + where);
        }
    }

    /** A label waiting to be placed. */
    static final class Label {
        final String text;
        final float x, y, r;
        final int rank;
        final Paint paint;
        final boolean below, centred;

        Label(String text, float x, float y, float r, int rank, Paint paint, boolean below, boolean centred) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.r = r;
            this.rank = rank;
            this.paint = paint;
            this.below = below;
            this.centred = centred;
        }
    }
}
