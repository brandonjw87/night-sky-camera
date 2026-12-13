package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.app.NotificationManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.CameraFacts;
import com.brandon.nightsky.processing.DeepSpace;
import com.brandon.nightsky.processing.EdgeMask;
import com.brandon.nightsky.processing.FocusModel;
import com.brandon.nightsky.processing.FramePreview;
import com.brandon.nightsky.processing.FrameStore;
import com.brandon.nightsky.processing.Master;
import com.brandon.nightsky.processing.MergeProcessor;
import com.brandon.nightsky.processing.NightGuide;
import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.Preflight;
import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.Recipe;
import com.brandon.nightsky.processing.Rejection;
import com.brandon.nightsky.processing.RehearsalCheck;
import com.brandon.nightsky.processing.ReportCard;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.SatPlanner;
import com.brandon.nightsky.processing.SatSky;
import com.brandon.nightsky.processing.SessionLibrary;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.SettingsFile;
import com.brandon.nightsky.processing.Site;
import com.brandon.nightsky.processing.SkyReading;
import com.brandon.nightsky.processing.StarSong;
import com.brandon.nightsky.processing.TimeLapse;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.UnitRecord;
import com.brandon.nightsky.processing.XRayVision;
import com.brandon.nightsky.processing.GoldenRecord;
import com.brandon.nightsky.remote.QrCode;

import java.io.File;
import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeSet;

/**
 * The whole app on one screen that changes with the session: set up, place the phone, capturing,
 * developing, result. Red on black so it doesn't ruin night vision.
 */
public final class MainActivity extends Activity {
    static final int BG = 0xFF000000;
    static final int RED = 0xFFE53935;
    static final int RED_DIM = 0xFF9A2A25;
    static final int RED_DARK = 0xFF2A0807;
    static final int RED_SEL = 0xFF6E1512;
    /** Light modules of the QR codes: pale enough for any phone camera to read, still reddish. */
    static final int QR_LIGHT = 0xFFFFCDD2;
    /** The screen is in front (the capture service keeps a scheduled session's result on screen while it is). */
    static volatile boolean visible;
    /**
     * Opened from the tile, the widget or a shortcut (E3): the data is nightsky://launch/what, where what is home,
     * arm (start with the saved settings), stack5, trails30, quick, reading, plan, armplan or summary.
     */
    static final String ACTION_LAUNCH = "com.brandon.nightsky.LAUNCH";
    /** With {@link #ACTION_LAUNCH}: the phone was locked (the tile): show over the lock screen. */
    static final String EXTRA_OVER_LOCK = "overLock";

    static Uri launchUri(String what) {
        return Uri.parse("nightsky://launch/" + what);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private FrameLayout root;
    /** The session report, shown over the result screen; and its back-gesture handler (API 33+). */
    private FrameLayout reportOverlay;
    private Object reportBack;
    private CaptureService service;
    private SessionController.Phase shownPhase;
    private long shownVersion = -1;
    private int shownPreview = -1;
    private boolean pendingStart, askedNotifications, askedLocalNet;
    /** Why the app last stopped (2.1; null if nothing to show), looked up once per screen. */
    private StopRecorder.Stop stopShown;
    private boolean stopChecked;
    /** When the session waiting on a permission should start (Unix ms; 0 for at once). */
    private long pendingStartAt;
    /** The home screen's satellite card; a counter that drops stale results; the last outlook, reused for a while. */
    private LinearLayout satBox;
    private int satToken;
    private static SatPlanner.Outlook lastOutlook;
    private static String lastOutlookKey = "";
    private static long lastOutlookMs;
    private Boolean windowActive;

    // the idle screen's pages: home, tonight's plan, a session being added, last night's summary, the saved sites,
    // the daylight focus calibration, the sessions kept, merging some of them, and the camera check
    private static final int PAGE_HOME = 0, PAGE_PLAN = 1, PAGE_EDIT = 2, PAGE_SUMMARY = 3, PAGE_SITES = 4, PAGE_FOCUS = 5,
            PAGE_SESSIONS = 6, PAGE_MERGE = 7, PAGE_CHECK = 8;
    private static final String STATE_PAGE = "page";
    /** The merge page's session to merge into, and the one ticked alone (folder names; null for all). */
    private String mergeBase, mergePick;
    /** Drops the sessions read for a page Brandon has left. */
    private int libraryToken;
    /** Asking for a settings file to load, for the location on the sites page, and for the camera to calibrate or check. */
    private static final int REQ_IMPORT = 7, REQ_SITES_LOCATION = 8, REQ_FOCUS_CAMERA = 9, REQ_CHECK_CAMERA = 10, REQ_WATCH_BT = 11,
            REQ_LOCAL_NET = 12, REQ_NOTIFY = 13;
    /** The daylight focus calibration's camera while its page shows (null otherwise); the camera sessions use. */
    private FocusCalibrator calibrator;
    /** The camera check while it runs on its page (null otherwise). */
    private CameraCheck cameraCheck;
    /** 3.12 First night: the camera check that runs by itself (on the charger, screen-down, in the dark, on the home page). */
    private FirstNightCheck firstNight;
    private static String focusCamera;
    /** The home screen's scroll view, and its presets card (filled again when a setting changes). */
    private ScrollView homeScroll;
    private LinearLayout presetBox;
    /** The Viewer option on the home screen (unticked if Android 17's local network permission is refused). */
    private CheckBox viewerCheck;
    /** What the home screen said about the saved site whose preset it put in place ("" if nothing). */
    private String sitePicked = "";
    private int page = PAGE_HOME;
    /** The plan being edited (not armed), the session being added, and the night being summarised. */
    private NightPlan editPlan, summaryPlan;
    private NightPlan.Item editItem;
    /** The home screen's card about tonight. */
    private LinearLayout nightBox;
    private int shownPlanVersion = -1, forecastToken;
    private long shownForecastMs, shownPlanErrorMs;
    /** Arm once the permissions asked for are answered; re-arm once the app is on screen. */
    private boolean pendingArm, pendingRearm;
    /** The meteor shower night's notification was tapped (3.6): plan tonight as a meteor night once the screen is up. */
    private boolean pendingMeteorNight;
    /** The Tonight card's space station line (3.6), worked out off the main thread: the last one, and when. */
    private String stationLine;
    private long stationLineMs;
    private int stationToken;
    /** What the tile, widget or shortcut asked for, done once the screen is up (null: nothing). */
    private String pendingLaunch;
    /** The settings the session waiting on a permission starts with (null: the saved ones). */
    private Launch pendingLaunchSettings;
    /** A launch waiting for the capture service to connect (it may be running a session already). */
    private String launchAfterBind;
    /** The pages' back-gesture handler (API 33+). */
    private Object pageBackCb;

    // views of the current screen (whichever exist)
    private TextView headline, detail, stage;
    /** The pre-flight check's findings, and the saved site and preset, on the arming screen. */
    private TextView checks, siteView;
    private Preflight.Report shownChecks;
    private ProgressBar bar;
    private ImageView live;
    private ZoomImageView zoom;
    private SeekBar resultBrightness;
    private Button saveVersion;
    private float shownBrightness = -1f;
    /** Holds the remote viewer's card on the session screens; rebuilt when its content changes. */
    private LinearLayout viewerBox;
    /** The Pixel Watch card (2.5): its line and buttons, kept up to date while the home screen shows. */
    private TextView watchLine;
    private Button watchPair, watchUnpair;
    private String shownWatch = "";
    private long watchCheckedMs;
    private int shownWatchSettings;
    private String shownViewer;
    private boolean viewerCompact;
    /** The result screen: the viewer outlives the session there, so it gets a stop button. */
    private boolean viewerStoppable;
    private long viewerCheckedMs;
    /** The arm screen is temporarily brighter so another phone can read the QR code. */
    private boolean qrBright;
    /** The edit screen (G3) while it's open over the result screen, and its picture. */
    private EditState edit;
    private ZoomImageView editZoom;
    /** The developing screen's note and cancel button, which follow what's running. */
    private TextView devNote;
    private Button devCancel;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder b) {
            service = ((CaptureService.LocalBinder) b).service();
            shownWatchSettings = service.watchSettings;
            shownVersion = -1;
            shownPhase = null;
            refresh();
            if (launchAfterBind != null) {
                String what = launchAfterBind;
                launchAfterBind = null;
                launch(what);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
        }
    };

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refresh();
            refreshViewer(false);
            refreshWatch(false);
            main.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
        });
        setContentView(root);
        Plans.channel(this);
        Intent in = getIntent();
        // the opening film (2.0), when the app is opened from its icon (asked before the intent is dealt with)
        boolean film = IntroView.wanted(prefs, state, in);
        if (state != null || (in != null && (in.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0)) {
            // made again after Android reclaimed the app, or reopened from the recent apps: with the intent it was
            // first opened by, whose request (a session from the widget, re-arming the plan) was done back then
            if (in != null) setShowWhenLocked(state != null && in.getBooleanExtra(EXTRA_OVER_LOCK, false));
            if (state != null) {
                int p = state.getInt(STATE_PAGE, PAGE_HOME);
                page = p >= PAGE_HOME && p <= PAGE_MERGE ? p : PAGE_HOME;
            }
        } else {
            handleIntent(in);
        }
        showHome();
        bindService(new Intent(this, CaptureService.class), conn, Context.BIND_AUTO_CREATE);
        // over the first screen, which is ready underneath it
        if (film) intro = IntroView.play(this, prefs.intro(), IntroView.soundWanted(this, prefs), null);
    }

    /** The opening film while it's on the screen (null once it has gone). */
    private IntroView intro;

    /** The opening film, if it's still playing (for the tests). */
    IntroView intro() {
        return intro != null && !intro.finished() ? intro : null;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        // the page to come back to if the screen is made again (a session being added goes back to the plan, a merge
        // being set up to the sessions)
        out.putInt(STATE_PAGE, page == PAGE_EDIT ? PAGE_PLAN : page == PAGE_MERGE ? PAGE_SESSIONS : page);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        if (shownPhase == null || shownPhase == SessionController.Phase.IDLE) showHome();
    }

    /** From a notification or the alarm: open the plan or last night's summary, or re-arm the plan. */
    private void handleIntent(Intent i) {
        if (i == null) return;
        if (ACTION_LAUNCH.equals(i.getAction()) && i.getData() != null) {
            // the tile, the widget or a shortcut: done once, in onResume
            pendingLaunch = i.getData().getLastPathSegment();
            boolean overLock = i.getBooleanExtra(EXTRA_OVER_LOCK, false);
            setShowWhenLocked(overLock);
            setTurnScreenOn(overLock);
            // done with; the extra stays, so a recreated screen still shows over the lock screen
            i.setAction(Intent.ACTION_MAIN);
            i.setData(null);
        } else {
            // opened any other way: over the lock screen only if this is still the tile's opening
            setShowWhenLocked(i.getBooleanExtra(EXTRA_OVER_LOCK, false));
        }
        String screen = i.getStringExtra(Plans.EXTRA_SCREEN);
        if ("plan".equals(screen)) {
            page = PAGE_PLAN;
            editPlan = null;
        } else if ("summary".equals(screen)) {
            page = PAGE_SUMMARY;
            summaryPlan = null;
        }
        if (i.getBooleanExtra(Plans.EXTRA_REARM, false)) pendingRearm = true;
        if (i.getBooleanExtra(MeteorNights.EXTRA_PLAN, false)) pendingMeteorNight = true;
        i.removeExtra(Plans.EXTRA_SCREEN);
        i.removeExtra(Plans.EXTRA_REARM);
        i.removeExtra(MeteorNights.EXTRA_PLAN);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        firstNight().resume(); // 3.12 First night
        // the next space station alert, from the orbits as they are now (3.6)
        PassAlerts.planSoon(this);
        main.post(poll);
        if (shownPhase == null || shownPhase == SessionController.Phase.IDLE) showHome();
        if (pendingMeteorNight) {
            pendingMeteorNight = false;
            main.post(new Runnable() {
                @Override
                public void run() {
                    planMeteorNight();
                }
            });
        }
        if (pendingRearm) {
            pendingRearm = false;
            // the app is on screen now, so the camera service may start
            main.post(new Runnable() {
                @Override
                public void run() {
                    armPlan();
                }
            });
        }
        if (pendingLaunch != null) {
            final String what = pendingLaunch;
            pendingLaunch = null;
            main.post(new Runnable() {
                @Override
                public void run() {
                    launch(what);
                }
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        stopSong();
        stopCalibrator();
        stopCameraCheck();
        firstNight().pause(); // 3.12 First night
        // the screen was turned on for the tile once; not again
        setTurnScreenOn(false);
        // settings or the plan may have changed: the widget and the shortcuts follow
        Glance.refresh(this);
        main.removeCallbacks(poll);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(poll);
        try {
            unbindService(conn);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------------
    // State -> screen
    // ------------------------------------------------------------------------------------------------

    private void refresh() {
        if (service == null) return;
        SessionController.Status s = service.controller().status();
        String pe = service.planError();
        if (pe != null && service.planErrorMs() != shownPlanErrorMs) {
            shownPlanErrorMs = service.planErrorMs();
            new AlertDialog.Builder(this).setMessage(pe).setPositiveButton("OK", null).show();
        }
        if (screenOf(shownPhase) == 0 && service.plans().version() != shownPlanVersion) {
            // the plan moved on (a start, a result, a retry): show it as it is now
            if (page == PAGE_PLAN) showPlan();
            else if (page == PAGE_HOME) fillNightBox();
            shownPlanVersion = service.plans().version();
        }
        if (s.version == shownVersion) return;
        shownVersion = s.version;
        SessionController.Phase p = s.phase;
        boolean active = p != SessionController.Phase.IDLE && p != SessionController.Phase.DONE && p != SessionController.Phase.FAILED;
        setActiveWindow(active);
        if (screenOf(p) != screenOf(shownPhase)) {
            switch (screenOf(p)) {
                case 0: showHome(); break;
                case 1: showArming(); break;
                case 2: showCapturing(); break;
                case 3: showDeveloping(s); break;
                case 4:
                    if (s.reading != null && s.result == null) showReading(s);
                    else showResult(s);
                    break;
                default: showFailed(s); break;
            }
        }
        shownPhase = p;
        if (headline != null) headline.setText(s.headline);
        if (detail != null) detail.setText(s.detail);
        if (detail != null && screenOf(p) == 4 && s.result != null && s.result.rehearsal != null) {
            // a rehearsal's check is on its own card just below: not said twice
            detail.setVisibility(s.detail.equals(s.result.rehearsal.headline) ? View.GONE : View.VISIBLE);
        }
        if (siteView != null) {
            siteView.setText(s.siteLine);
            siteView.setVisibility(s.siteLine.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (checks != null && s.preflight != shownChecks) {
            shownChecks = s.preflight;
            checks.setText(s.preflight != null ? s.preflight.describe() : "");
            checks.setVisibility(s.preflight != null ? View.VISIBLE : View.GONE);
        }
        if (bar != null) {
            if (s.progress >= 0) {
                bar.setIndeterminate(false);
                bar.setProgress(Math.round(s.progress * 1000));
            } else {
                bar.setIndeterminate(true);
            }
        }
        Bitmap pv = service.controller().preview();
        if (s.previewVersion != shownPreview && pv != null) {
            shownPreview = s.previewVersion;
            if (live != null) live.setImageBitmap(pv);
            if (zoom != null) zoom.show(pv, true);
            if (editZoom != null && (edit == null || !edit.comparing)) editZoom.show(pv, true);
        }
        if (devNote != null) styleDeveloping(s);
        if (saveVersion != null && s.result != null && resultBrightness != null) {
            float cur = resultBrightness.getProgress() / 100f;
            saveVersion.setEnabled(p == SessionController.Phase.DONE && Math.abs(cur - shownBrightness) > 0.005f);
        }
    }

    /** 0 home, 1 placing, 2 capturing, 3 developing, 4 result, 5 failed */
    private static int screenOf(SessionController.Phase p) {
        if (p == null) return -1;
        switch (p) {
            case IDLE: return 0;
            case STARTING:
            case PLACE:
            case STEADY:
            case FOCUS:
            case PREFLIGHT:
            case COUNTDOWN: return 1;
            case CAPTURING:
            case PAUSED: return 2;
            case FINISHING:
            case DEVELOPING: return 3;
            case DONE: return 4;
            default: return 5;
        }
    }

    private void setActiveWindow(boolean active) {
        if (windowActive != null && windowActive == active) return;
        windowActive = active;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (active) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lp.screenBrightness = qrBright ? 0.6f : 0.12f;
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }
        getWindow().setAttributes(lp);
    }

    private void clearRefs() {
        stopSong();
        songShare = null;
        closeReport();
        setPageBack(false);
        HdrScreen.window(this, false);
        nightBox = null;
        headline = detail = stage = null;
        checks = null;
        siteView = null;
        presetBox = null;
        homeScroll = null;
        shownChecks = null;
        bar = null;
        live = null;
        zoom = null;
        editZoom = null;
        devNote = null;
        devCancel = null;
        resultBrightness = null;
        saveVersion = null;
        shownPreview = -1;
        viewerBox = null;
        shownViewer = null;
        satBox = null;
        setQrBright(false);
        stopCalibrator();
        stopCameraCheck();
    }

    // ------------------------------------------------------------------------------------------------
    // Home
    // ------------------------------------------------------------------------------------------------

    /** The idle screen: the home page, or the plan, editor or summary page Brandon is on. */
    private void showHome() {
        switch (page) {
            case PAGE_PLAN:
                showPlan();
                break;
            case PAGE_EDIT:
                showEditor();
                break;
            case PAGE_SUMMARY:
                showSummary();
                break;
            case PAGE_SITES:
                showSites();
                break;
            case PAGE_FOCUS:
                showFocus();
                break;
            case PAGE_SESSIONS:
                showSessions();
                break;
            case PAGE_MERGE:
                showMergePage();
                break;
            case PAGE_CHECK:
                showCheck();
                break;
            default:
                showHomePage();
                break;
        }
    }

    /** The Sky Window card's line (3.3): what it does, and the planets up now. */
    private String skyWindowLine() {
        String what = "The Sky tab: hold the phone up to the sky and every star, planet, constellation, galaxy, black hole and space "
                + "station is named on the camera's picture, placed by GPS. At night it locks onto the stars themselves, circles each one the "
                + "camera sees and names it, and lists everything in view.";
        Locator.Place pl = Locator.best(this, prefs);
        if (pl == null) return what;
        long now = System.currentTimeMillis();
        double tt = com.brandon.nightsky.processing.Astro.jdTt(com.brandon.nightsky.processing.Astro.jdUtc(now));
        double[] toEnu = com.brandon.nightsky.processing.Astro.j2000ToEnu(com.brandon.nightsky.processing.Astro.jdUtc(now),
                Math.toRadians(pl.latDeg), Math.toRadians(pl.lonDeg));
        List<String> up = new ArrayList<String>();
        for (int p = 0; p < com.brandon.nightsky.processing.Planets.NAMES.length; p++) {
            if (p == 5 || p == 6) continue; // Uranus and Neptune need a telescope
            double[] d = com.brandon.nightsky.processing.Planets.seen(p, tt).dir;
            double z = toEnu[6] * d[0] + toEnu[7] * d[1] + toEnu[8] * d[2];
            if (z > Math.sin(Math.toRadians(5))) up.add(com.brandon.nightsky.processing.Planets.NAMES[p]);
        }
        double moonAlt = com.brandon.nightsky.processing.Astro.altitude(com.brandon.nightsky.processing.Astro.moonEnu(now, Math.toRadians(pl.latDeg),
                Math.toRadians(pl.lonDeg)));
        if (moonAlt > Math.toRadians(5)) up.add(0, "the Moon");
        if (up.isEmpty()) return what;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < up.size(); i++) b.append(i == 0 ? "" : i == up.size() - 1 ? " and " : ", ").append(up.get(i));
        return what + "\nUp now: " + b + ".";
    }

    /** The Sky Hunt card's line (3.4): what it is, and the collection so far with tonight's missions. */
    private String skyHuntLine() {
        String what = "A collecting game in the Sky Window: hold its middle on a planet, a star, a constellation or the space station "
                + "to catch it as a card. Points, ranks and badges, and new quests every day, cloudy or clear."; // 3.12 Sky Quests
        com.brandon.nightsky.processing.SkyHunt h = Hunt.load(this);
        if (h.caught.isEmpty()) return what;
        String you = String.format(java.util.Locale.US, "%s · %d points · %d cards", com.brandon.nightsky.processing.SkyHunt.RANKS[
                com.brandon.nightsky.processing.SkyHunt.rank(h.points)], h.points, h.caught.size());
        // 3.12 Sky Quests: today's (5 AM to 5 AM)
        java.util.List<com.brandon.nightsky.processing.SkyHunt.Mission> qs = com.brandon.nightsky.processing.Quests.today(h);
        if (QuestBook.current(h, QuestBook.now()) && !qs.isEmpty()) {
            int done = 0;
            for (com.brandon.nightsky.processing.SkyHunt.Mission m : qs) if (m.done) done++;
            you += String.format(java.util.Locale.US, " · today's quests: %d of %d", done, qs.size());
        }
        return what + "\nYou: " + you + ".";
    }

    /** The Moonshot card's line: what it does, and the Moon tonight. */
    private String moonshotLine() {
        String what = "The Moon from the 5x telephoto, sharper than any single photo, with every landing site labelled, and the "
                + "Space Station caught crossing it.";
        Locator.Place pl = Locator.best(this, prefs);
        MoonGeo.View v = MoonGeo.view(System.currentTimeMillis(), pl != null ? pl.latDeg : 0, pl != null ? pl.lonDeg : 0);
        String now = MoonLook.phaseName(v) + String.format(java.util.Locale.US, ", %.0f%% lit", v.illum * 100);
        if (pl != null) now += v.alt > 0 ? String.format(java.util.Locale.US, ", %.0f° up in the %s", v.alt, MoonActivity.compass(v.az)) : ", below the horizon";
        // tonight's places at their best, where the Sun is low and the shadows long (3.6)
        String best = "";
        try {
            Tonight t = homeTonight(pl);
            if (t != null) best = NightGuide.moon(t).line;
        } catch (RuntimeException e) {
            best = "";
        }
        return what + "\nNow: " + now + "." + (best.isEmpty() ? "" : "\n" + best);
    }

    /** Tonight for the home screen's cards, worked out once a minute at most (3.6). */
    private Tonight homeTonight(Locator.Place pl) {
        long now = System.currentTimeMillis();
        if (pl == null) return null;
        if (homeTonight != null && now - homeTonightMs < 60_000L && homeTonight.latDeg == pl.latDeg && homeTonight.lonDeg == pl.lonDeg) return homeTonight;
        homeTonight = tonight(pl);
        homeTonightMs = now;
        return homeTonight;
    }

    private Tonight homeTonight;
    private long homeTonightMs;

    /** The Jupiter card's line (3.2): what it does, and where Jupiter is now. */
    private String jupiterLine() {
        String what = "Jupiter and its four big moons from the 5x telephoto, each one named, in Galileo's notebook beside his nights of 1610.";
        Locator.Place pl = Locator.best(this, prefs);
        if (pl == null) return what;
        long now = System.currentTimeMillis();
        com.brandon.nightsky.processing.JupiterGeo.View v = com.brandon.nightsky.processing.JupiterGeo.view(now, pl.latDeg, pl.lonDeg);
        // what its moons do tonight while it's up in the dark (3.6)
        String tonightWords = "";
        try {
            List<String> ev = NightGuide.jupiter(homeTonight(pl), 2);
            for (String e : ev) tonightWords += "\nTonight: " + e;
        } catch (RuntimeException e) {
            tonightWords = "";
        }
        if (v.alt > 0) return what + "\nNow: " + com.brandon.nightsky.processing.JupiterGeo.where(v) + "." + tonightWords;
        long rise = com.brandon.nightsky.processing.JupiterGeo.next(now, pl.latDeg, pl.lonDeg, true);
        return what + "\nNow: below the horizon" + (rise > 0 ? ", rising at " + com.brandon.nightsky.processing.JupiterGeo.clock(rise,
                java.util.TimeZone.getDefault()) : "") + "." + tonightWords;
    }

    private void showHomePage() {
        page = PAGE_HOME;
        clearRefs();
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        // the tabs along the bottom (3.5): Photos (this), Sky, Hunt
        FrameLayout.LayoutParams svlp = match();
        svlp.bottomMargin = dp(Tabs.HEIGHT_DP);
        root.addView(sv, svlp);
        homeScroll = sv;
        root.addView(Tabs.bar(this, Tabs.PHOTOS, RED, RED_DIM, BG, false), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        TextView title = text("Night Sky", 30, RED, true);
        col.addView(title);
        col.addView(text("Long exposures of the stars from your Pixel's main camera", 14, RED_DIM, false), gap(4));

        // tonight (3.6: first): the armed plan, a plan to re-arm, last night's summary, or the sky with its planets, the
        // space station's next pass, the next meteor shower, and a way to plan the night
        nightBox = new LinearLayout(this);
        nightBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(nightBox, gap(16));
        fillNightBox();

        // the Sky Window (3.3): hold the phone up, everything on the camera's picture named, locked onto the stars
        LinearLayout win = card();
        win.addView(text("Sky Window", 20, RED, true));
        win.addView(text(skyWindowLine(), 14, RED_DIM, false), gap(2));
        Button look = button("Open the Sky Window", true);
        look.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tabs.open(MainActivity.this, Tabs.SKY);
            }
        });
        win.addView(look, gap(10));
        col.addView(win, gap(12));

        // Sky Hunt (3.4): the collecting game in the Sky Window
        LinearLayout huntCard = card();
        huntCard.addView(text("Sky Hunt", 20, RED, true));
        huntCard.addView(text(skyHuntLine(), 14, RED_DIM, false), gap(2));
        Button play = button("Open Sky Hunt", true);
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tabs.open(MainActivity.this, Tabs.HUNT);
            }
        });
        huntCard.addView(play, gap(10));
        col.addView(huntCard, gap(12));

        // the Moonshot (3.0): the Moon from the telephoto, its landing sites, the space stations crossing it
        LinearLayout moon = card();
        moon.addView(text("Moonshot", 20, RED, true));
        moon.addView(text(moonshotLine(), 14, RED_DIM, false), gap(2));
        Button shoot = button("Shoot the Moon", true);
        shoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, MoonActivity.class));
            }
        });
        moon.addView(shoot, gap(10));
        col.addView(moon, gap(12));

        // Jupiter's moons (3.2): Galileo's four, from the telephoto, named, in his notebook beside his own nights
        LinearLayout jup = card();
        jup.addView(text("Jupiter's moons", 20, RED, true));
        jup.addView(text(jupiterLine(), 14, RED_DIM, false), gap(2));
        Button shootJ = button("Shoot Jupiter's moons", true);
        shootJ.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, JupiterActivity.class));
            }
        });
        jup.addView(shootJ, gap(10));
        col.addView(jup, gap(12));


        // why the app last stopped, when nobody chose to stop it (2.1): shown until put away, with the details to share
        if (!stopChecked) {
            stopChecked = true;
            stopShown = StopRecorder.pending(this);
        }
        final StopRecorder.Stop stop = stopShown;
        if (stop != null) {
            final LinearLayout card = card();
            card.addView(text("Last time, Night Sky stopped unexpectedly", 16, RED, true));
            card.addView(text(stop.line(), 14, RED, false), gap(4));
            if (!stop.hint.isEmpty()) card.addView(text(stop.hint, 13, RED_DIM, false), gap(4));
            LinearLayout row = row();
            Button share = button("Share the details", true);
            share.setTextSize(15);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, stop.details)
                            .putExtra(Intent.EXTRA_SUBJECT, "Why Night Sky stopped");
                    try {
                        startActivity(Intent.createChooser(i, "Share the details"));
                    } catch (RuntimeException e) {
                        toastish("Nothing on the phone can share it");
                    }
                }
            });
            Button ok = button("Dismiss", false);
            ok.setTextSize(15);
            ok.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    StopRecorder.dismiss(MainActivity.this, stop);
                    stopShown = null;
                    ViewGroup parent = (ViewGroup) card.getParent();
                    if (parent != null) parent.removeView(card);
                }
            });
            row.addView(share, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
            row.addView(ok, weight());
            card.addView(row, gap(10));
            col.addView(card, gap(16));
        }

        // unfinished session from a crash or a flat battery
        List<File> unfinished = SessionController.unfinished(this);
        if (!unfinished.isEmpty()) {
            final File dir = unfinished.get(0);
            int n = SessionController.unitCount(dir);
            LinearLayout card = card();
            card.addView(text("A session wasn't finished (" + n + " frames saved).", 16, RED, true));
            LinearLayout row = row();
            Button dev = button("Develop it", true);
            dev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_RECOVER)
                            .putExtra(CaptureService.EXTRA_DIR, dir.getAbsolutePath());
                    startForegroundService(i);
                }
            });
            Button del = button("Delete", false);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirm("Delete the saved frames of that session?", new Runnable() {
                        @Override
                        public void run() {
                            SessionController.delete(dir);
                            showHome();
                        }
                    });
                }
            });
            row.addView(dev, weight());
            row.addView(del, weight());
            card.addView(row, gap(10));
            col.addView(card, gap(16));
        }

        // storage running out: offer to delete old sessions' frames (listing them, asking first)
        long free = freeBytes();
        long need = roughNeedBytes(prefs.durationMin() * 60);
        if (free >= 0 && free < 2 * need) {
            LinearLayout card = card();
            card.addView(text(String.format(Locale.US, "Storage is low: %.1f GB free. A %d-minute session needs about %.1f GB.",
                    free / 1e9, prefs.durationMin(), need / 1e9), 15, RED, true));
            Button clean = button("Free up space", false);
            clean.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    offerCleanup();
                }
            });
            card.addView(clean, gap(8));
            col.addView(card, gap(16));
        }

        // before the first night: the camera check, offered until it's done or put off
        final String checkCam = focusCameraId();
        final boolean offerCheck = checkCam != null && !prefs.checkOffered() && prefs.cameraFacts(checkCam).isEmpty();
        if (offerCheck) {
            final LinearLayout card = card();
            card.addView(text("Before your first night: check the camera", 16, RED, true));
            card.addView(text("Up to three minutes, indoors, with the camera against a table. It finds whether this phone's camera "
                    + "gives the night's long exposures in full and keeps going frame after frame, and sessions plan with what it "
                    + "finds. Or leave Night Sky open this evening and lay the phone screen-down on its charger in a dark room: it "
                    + "checks by itself.", 13, RED_DIM, false), gap(4)); // 3.12 First night: the last sentence
            LinearLayout row = row();
            Button go = button("Check the camera", true);
            go.setTextSize(15);
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPage(PAGE_CHECK);
                }
            });
            Button later = button("Not now", false);
            later.setTextSize(15);
            later.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setCheckOffered();
                    ViewGroup parent = (ViewGroup) card.getParent();
                    if (parent != null) parent.removeView(card);
                    toastish("It's in Advanced settings whenever you want it");
                }
            });
            row.addView(go, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
            row.addView(later, weight());
            card.addView(row, gap(10));
            col.addView(card, gap(16));
        }

        // then (2.1): a whole night rehearsed indoors, offered until one is done or put off
        if (!offerCheck && !prefs.rehearsalOffered()) {
            final LinearLayout card = card();
            card.addView(text("Before your first night: rehearse it", 16, RED, true));
            card.addView(text("About ten minutes, indoors, by day. The phone lies screen-up on a table and a clear night's sky is drawn "
                    + "into its camera's own frames. It focuses, checks the sky, takes the frames and makes the photo just as it will "
                    + "under the stars, then checks every step. Anything that would spoil a night shows up here instead.", 13, RED_DIM,
                    false), gap(4));
            LinearLayout row = row();
            Button go = button("Rehearse", true);
            go.setTextSize(15);
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askRehearsal();
                }
            });
            Button later = button("Not now", false);
            later.setTextSize(15);
            later.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setRehearsalOffered();
                    ViewGroup parent = (ViewGroup) card.getParent();
                    if (parent != null) parent.removeView(card);
                    toastish("It's at the bottom of this screen whenever you want it");
                }
            });
            row.addView(go, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
            row.addView(later, weight());
            card.addView(row, gap(10));
            col.addView(card, gap(16));
        }

        // presets (E6): one tap for the mode, the length, the brightness and the rest; at a saved site, its own
        String picked = autoPickSite();
        if (picked != null) sitePicked = picked;
        col.addView(label("Preset"), gap(22));
        presetBox = new LinearLayout(this);
        presetBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(presetBox, gap(8));
        fillPresets();

        // mode: two rows of two, the time lapse (2.5) with its looks below it
        col.addView(label("Mode"), gap(22));
        final Button deep = chip("Deep sky", !prefs.trails() && !prefs.earth() && !prefs.timelapse());
        final Button trails = chip("Star trails", prefs.trails());
        final Button earth = chip("Earth's turn", prefs.earth());
        final Button lapse = chip("Time lapse", prefs.timelapse());
        final TextView modeHelp = text(modeHelp(prefs.trails(), prefs.earth(), prefs.timelapse()), 13, RED_DIM, false);
        final LinearLayout looks = lapseLooks();
        looks.setVisibility(prefs.timelapse() ? View.VISIBLE : View.GONE);
        final LinearLayout lens = row();
        View.OnClickListener modeClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean t = v == trails, e = v == earth, tl = v == lapse;
                boolean was = prefs.timelapse();
                prefs.setMode(t, e, tl);
                styleChip(deep, !t && !e && !tl);
                styleChip(trails, t);
                styleChip(earth, e);
                styleChip(lapse, tl);
                modeHelp.setText(modeHelp(t, e, tl));
                looks.setVisibility(tl ? View.VISIBLE : View.GONE);
                if (was != tl) {
                    // a time lapse has lengths of its own
                    fitDuration(tl);
                    fillLengths(lens);
                }
                showSatellites();
                handChanged();
            }
        };
        LinearLayout modes = row(), modes2 = row();
        for (Button b : new Button[]{deep, trails, earth, lapse}) {
            b.setOnClickListener(modeClick);
            b.setTextSize(15);
        }
        modes.addView(deep, weight());
        modes.addView(trails, weight());
        modes2.addView(earth, weight());
        modes2.addView(lapse, weight());
        col.addView(modes, gap(8));
        col.addView(modes2, gap(6));
        col.addView(modeHelp, gap(6));
        col.addView(looks, gap(10));

        // satellites in the camera's view: the passes, and the quietest stretch to start in (deep sky only)
        satBox = card();
        col.addView(satBox, gap(14));
        showSatellites();
        Satellites.refresh(this, false, new Satellites.Callback() {
            @Override
            public void done(String log) {
                if (!log.isEmpty()) showSatellites();
            }
        });

        // length
        col.addView(label("How long"), gap(22));
        fillLengths(lens);
        col.addView(lens, gap(8));

        // brightness
        col.addView(label("Brightness"), gap(22));
        final TextView bval = text(brightnessLabel(prefs.brightness()), 13, RED_DIM, false);
        SeekBar sb = seek(Math.round(prefs.brightness() * 100));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!user) return;
                prefs.setBrightness(v / 100f);
                bval.setText(brightnessLabel(v / 100f));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                handChanged();
            }
        });
        col.addView(sb, gap(4));
        col.addView(bval);

        // options
        CheckBox snd = check("Beeps and voice", prefs.sounds());
        snd.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setSounds(on);
            }
        });
        CheckBox dng = check("Also save a RAW (DNG) file", prefs.saveDng());
        dng.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setSaveDng(on);
                handChanged();
            }
        });
        final CheckBox viewer = check("Viewer: watch and stop it from a laptop or another phone on the same Wi-Fi", prefs.remoteViewer());
        viewerCheck = viewer;
        viewer.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setRemoteViewer(on);
                // Android 17: the local network is a permission of its own (granted with Bluetooth's)
                if (on && !LocalNet.allowed(MainActivity.this)) {
                    askedLocalNet = true;
                    requestPermissions(new String[]{LocalNet.PERMISSION}, REQ_LOCAL_NET);
                }
            }
        });
        CheckBox pre = check("Check the sky first: smudged lens, trees, clouds, the Moon (about 15 seconds)", prefs.preflight());
        pre.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setPreflight(on);
            }
        });
        col.addView(snd, gap(18));
        col.addView(pre);
        col.addView(dng);
        col.addView(viewer);
        addWatch(col);
        addAdvanced(col);

        Button start = button("Start", true);
        start.setTextSize(22);
        start.setMinHeight(dp(64));
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSession(0);
            }
        });
        col.addView(start, gap(24));
        col.addView(text(CometShot.ID.equals(prefs.preset()) ? CometShot.START_HINT // 3.12 Comet: propped and aimed instead
                : "Tap Start, then lay the phone screen-down on the ground or a table with the back camera "
                + "facing the sky. Once it's still, it checks the sky and says what it found, then starts by itself. "
                + "It beeps when it's done.", 14, RED_DIM, false), gap(10));

        final String last = prefs.lastResultUri();
        if (last != null) {
            Button open = button("Open the last photo", false);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    view(Uri.parse(last));
                }
            });
            col.addView(open, gap(18));
        }
        Button sessions = button("Sessions: open, merge nights, free space", false);
        sessions.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPage(PAGE_SESSIONS);
            }
        });
        col.addView(sessions, gap(last != null ? 10 : 18));
        Button reading = button("Sky reading: how dark is it here?", false);
        reading.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSession(0, Launch.of("reading"));
            }
        });
        col.addView(reading, gap(10));
        Button rehearse = button("Rehearse a night indoors (about 10 minutes)", false);
        rehearse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askRehearsal();
            }
        });
        col.addView(rehearse, gap(10));
        String lastCheck = lastRehearsalLine();
        if (!lastCheck.isEmpty()) col.addView(text(lastCheck, 12, RED_DIM, false), gap(4));
        col.addView(text("Version " + BuildInfo.VERSION + " · photos are saved in Pictures/NightSky", 12, RED_DIM, false), gap(24));
    }

    /**
     * A rehearsal (2.1): how to lay the phone and what it does, then it starts. It runs the saved settings for five
     * minutes, with a clear night's sky drawn into the camera's frames.
     */
    private void askRehearsal() {
        new AlertDialog.Builder(this).setTitle("Rehearse a night")
                .setMessage("1. Tap Rehearse.\n"
                        + "2. Lay the phone screen-up on a table, its camera flat against the table (wood or cloth, not glass), and "
                        + "leave it alone.\n"
                        + "3. In about ten minutes it says how every step went.\n\n"
                        + "The stars over where you are, as a clear dark night would show them this minute, are drawn into the "
                        + "camera's own frames, so it works by day and indoors; a dim room helps. It uses your settings, for five minutes. Its photo, of the drawn sky, is saved with "
                        + "\"rehearsal\" in its name, and nothing about that sky is kept for real nights.")
                .setPositiveButton("Rehearse", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        prefs.setRehearsalOffered();
                        startSession(0, Launch.of("rehearsal"));
                    }
                }).setNegativeButton("Not now", null).show();
    }

    /** "Last rehearsal, Thu 20 Nov: all 12 passed" ("" if there hasn't been one). */
    private String lastRehearsalLine() {
        String h = prefs.lastRehearsal();
        long at = prefs.lastRehearsalMs();
        if (h.isEmpty() || at <= 0) return "";
        String what = h.startsWith("Rehearsal check: ") ? h.substring("Rehearsal check: ".length()) : h;
        return "Last rehearsal, " + new SimpleDateFormat("EEE d MMM", Locale.US).format(new Date(at)) + ": " + what;
    }

    /**
     * Fills the home screen's satellite card: the passes through the camera's view for a session started now,
     * the quietest stretch in the next hour (with a button to start then), and the bright passes of the night.
     * Worked out off the main thread (thousands of orbits), and kept for two minutes.
     */
    private void showSatellites() {
        final LinearLayout box = satBox;
        if (box == null) return;
        box.removeAllViews();
        boolean on = prefs.satelliteData() && !prefs.trails();
        box.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        box.addView(text("Satellites", 16, RED, true));
        final TextView body = text("Working out the passes\u2026", 14, RED_DIM, false);
        box.addView(body, gap(4));
        final int tk = ++satToken;
        final Context app = getApplicationContext();
        final Locator.Place place = Locator.best(this, prefs);
        final int sec = prefs.durationMin() * 60;
        final boolean keep = prefs.keepSatellites();
        final long stamp = Satellites.data(this).newestFetchMs();
        final String key = sec + "|" + keep + "|" + stamp + "|" + (place != null ? Math.round(place.latDeg * 100) + "," + Math.round(place.lonDeg * 100) : "-");
        synchronized (MainActivity.class) {
            if (lastOutlook != null && key.equals(lastOutlookKey) && System.currentTimeMillis() - lastOutlookMs < 120_000L) {
                fillSatellites(box, body, lastOutlook, true, true, null);
                return;
            }
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                SatPlanner.Outlook o = null;
                String err = null;
                SatCatalog cat = null;
                try {
                    cat = Satellites.catalogNow(app);
                    if (cat != null && place != null) {
                        double hKm = Double.isNaN(place.altM) ? 0 : place.altM / 1000;
                        SatSky.Site site = new SatSky.Site(Math.toRadians(place.latDeg), Math.toRadians(place.lonDeg), hKm);
                        o = SatPlanner.outlook(cat, site, System.currentTimeMillis(), sec, keep, TimeZone.getDefault());
                        synchronized (MainActivity.class) {
                            lastOutlook = o;
                            lastOutlookKey = key;
                            lastOutlookMs = System.currentTimeMillis();
                        }
                    }
                } catch (RuntimeException e) {
                    err = e.toString();
                }
                final SatPlanner.Outlook fo = o;
                final boolean hasData = cat != null;
                final String fe = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tk == satToken && satBox == box) fillSatellites(box, body, fo, hasData, place != null, fe);
                    }
                });
            }
        }, "satellite-outlook").start();
    }

    private void fillSatellites(LinearLayout box, TextView body, SatPlanner.Outlook o, boolean hasData, boolean located, String err) {
        if (err != null) {
            body.setText("The passes couldn't be worked out (" + err + ").");
        } else if (!hasData) {
            body.setText("No satellite data yet. It downloads from CelesTrak when the phone is online (the Starlink lists on Wi-Fi "
                    + "only), then streaks are named and bright passes waited out.");
        } else if (!located || o == null) {
            body.setText("The passes need the phone's place: allow location when you start a session.");
        } else {
            String t = "If you start now: " + o.next.text;
            if (!o.text.isEmpty()) t += "\n\n" + o.text;
            body.setText(t);
            if (o.next.offerQuiet) {
                final long at = o.next.quietStartMs;
                Button b = button("Start at " + SessionController.clockTime(at) + " (quietest)", false);
                b.setTextSize(15);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (at - System.currentTimeMillis() < 60_000L) {
                            toastish("That stretch has started: tap Start");
                            return;
                        }
                        startSession(at);
                    }
                });
                box.addView(b, gap(8));
            }
        }
        box.addView(text(Satellites.data(this).status(System.currentTimeMillis()), 12, RED_DIM, false), gap(6));
    }

    /** What each streaks choice does: 0 take them out, 1 keep meteors, 2 keep them all. */
    private static String keepHelp(int keep) {
        return keep == 2
                ? "Satellites and meteors stay in the picture at full brightness; planes are taken out. A bright pass is "
                + "counted down aloud so you can watch it go over."
                : keep == 1
                ? "Meteors stay in the picture at full brightness; satellites and planes are taken out, and the session "
                + "waits for a bright satellite that's about to cross before starting. A streak counts as a meteor where "
                + "no satellite could have left it; the report lists each with its shower."
                : "Every streak is taken out of the stack, faint edges included, and the session waits for a bright "
                + "satellite that's about to cross (the ISS, Tiangong) before starting. The report and a labelled copy "
                + "name them.";
    }

    /** Settings most nights don't need, folded away under one line. */
    private void addAdvanced(LinearLayout col) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView head = text(advancedHead(prefs.advancedOpen()), 15, RED, true);
        head.setPadding(0, dp(10), 0, dp(10));
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = !prefs.advancedOpen();
                prefs.setAdvancedOpen(open);
                head.setText(advancedHead(open));
                box.setVisibility(open ? View.VISIBLE : View.GONE);
            }
        });
        box.setVisibility(prefs.advancedOpen() ? View.VISIBLE : View.GONE);
        col.addView(head, gap(10));
        col.addView(box);

        box.addView(label("Removing satellites and planes"), gap(4));
        final Rejection.Method[] ms = {Rejection.Method.AUTO, Rejection.Method.PERCENTILE, Rejection.Method.WINSORIZED,
                Rejection.Method.GESD, Rejection.Method.LINEAR_FIT, Rejection.Method.SIGMA};
        final String[] names = {"Automatic", "Percentile", "Winsorized", "GESD", "Linear fit", "Sigma"};
        final Button[] chips = new Button[ms.length];
        final Rejection.Method current = Rejection.Method.parse(prefs.rejection());
        final TextView help = text(rejectionHelp(current), 13, RED_DIM, false);
        LinearLayout r1 = row(), r2 = row();
        for (int k = 0; k < ms.length; k++) {
            final Rejection.Method m = ms[k];
            Button b = chip(names[k], m == current);
            b.setTextSize(14);
            chips[k] = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setRejection(m.name());
                    for (int j = 0; j < ms.length; j++) styleChip(chips[j], ms[j] == m);
                    help.setText(rejectionHelp(m));
                    handChanged();
                }
            });
            (k < 3 ? r1 : r2).addView(b, weight());
        }
        box.addView(r1, gap(8));
        box.addView(r2, gap(6));
        box.addView(help, gap(6));

        // focusing on the stars (A5) and the daylight calibration (F7)
        box.addView(label("Focus"), gap(20));
        CheckBox fa = check("Focus on the stars before each session (about 30 seconds of short frames), and check the focus "
                + "during sessions of half an hour or more", prefs.focusAssist());
        fa.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setFocusAssist(on);
            }
        });
        box.addView(fa, gap(6));
        box.addView(text(focusModelWords(), 13, RED_DIM, false), gap(2));
        Button cal = button("Daylight focus calibration", false);
        cal.setTextSize(15);
        cal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPage(PAGE_FOCUS);
            }
        });
        box.addView(cal, gap(6));

        // the camera check: what the camera really does with long exposures
        box.addView(label("Camera"), gap(20));
        box.addView(text(checkWords(), 13, RED_DIM, false), gap(4));
        Button chk = button("Camera check", false);
        chk.setTextSize(15);
        chk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPage(PAGE_CHECK);
            }
        });
        box.addView(chk, gap(6));

        // satellites: the orbital data, and whether their streaks stay
        box.addView(label("Satellites"), gap(20));
        final TextView status = text(Satellites.data(this).status(System.currentTimeMillis()), 13, RED_DIM, false);
        final Button update = button("Update the satellite data", false);
        update.setTextSize(15);
        update.setEnabled(prefs.satelliteData());
        CheckBox data = check("Use satellite data: download orbits from CelesTrak (public, nothing is sent) to name streaks "
                + "and plan around bright passes", prefs.satelliteData());
        data.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setSatelliteData(on);
                update.setEnabled(on);
                showSatellites();
            }
        });
        update.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                update.setEnabled(false);
                update.setText("Updating\u2026");
                Satellites.refresh(MainActivity.this, true, new Satellites.Callback() {
                    @Override
                    public void done(String log) {
                        update.setEnabled(prefs.satelliteData());
                        update.setText("Update the satellite data");
                        status.setText(Satellites.data(MainActivity.this).status(System.currentTimeMillis()));
                        if (log.isEmpty()) {
                            toastish("Nothing newer yet: CelesTrak updates the orbits every 2 hours"
                                    + (Satellites.metered(MainActivity.this) ? " (Starlink comes over Wi-Fi only)" : ""));
                        } else {
                            toastish(log.contains("failed") || log.contains("refused") ? log : "Satellite data updated");
                        }
                        showSatellites();
                    }
                });
            }
        });
        box.addView(data, gap(6));
        box.addView(status, gap(2));
        box.addView(update, gap(6));
        box.addView(text("Streaks: satellites, planes and meteors", 14, RED, true), gap(14));
        // 0 take them all out, 1 keep the meteors, 2 keep the satellites and the meteors
        final int was = prefs.keepSatellites() ? 2 : prefs.keepMeteors() ? 1 : 0;
        final Button[] keeps = {chip("Take them out", was == 0), chip("Keep meteors", was == 1), chip("Keep them all", was == 2)};
        final TextView keepHelp = text(keepHelp(was), 13, RED_DIM, false);
        View.OnClickListener keepClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int k = v == keeps[2] ? 2 : v == keeps[1] ? 1 : 0;
                prefs.setKeepSatellites(k == 2);
                prefs.setKeepMeteors(k >= 1);
                for (int i = 0; i < keeps.length; i++) styleChip(keeps[i], i == k);
                keepHelp.setText(keepHelp(k));
                showSatellites();
                handChanged();
            }
        };
        LinearLayout kr = row();
        for (Button b : keeps) {
            b.setTextSize(14);
            b.setOnClickListener(keepClick);
            kr.addView(b, weight());
        }
        box.addView(kr, gap(6));
        box.addView(keepHelp, gap(6));

        // the photo's video (1.8)
        box.addView(label("The photo's video"), gap(20));
        CheckBox video = check("Save each photo with a few seconds of video: the frames adding up until the sky's grain melts "
                + "away (or the trails drawing themselves), ending on the photo. It's inside the photo: Google Photos plays it "
                + "(a Motion Photo, named .MP.jpg). Developing takes a little longer.", prefs.photoVideo());
        video.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setPhotoVideo(on);
            }
        });
        box.addView(video, gap(6));

        // bright-star brackets (2.2)
        box.addView(label("Bright stars' colour"), gap(20));
        CheckBox brk = check("Deep sky: after every few long frames, one 16 times shorter, which sees the brightest stars "
                + "without burning them out. Their centres get their real light and colour back (Vega blue-white, Arcturus "
                + "orange) instead of flat white. Costs a second or two a minute of sky.", prefs.brackets());
        brk.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setBrackets(on);
            }
        });
        box.addView(brk, gap(6));

        // the opening film (2.0)
        box.addView(label("The opening film"), gap(20));
        final int look = prefs.intro();
        final Button[] films = {chip("In colour", look == IntroView.COLOUR), chip("Night red", look == IntroView.RED),
                chip("Off", look == IntroView.OFF)};
        View.OnClickListener filmClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int k = v == films[2] ? IntroView.OFF : v == films[1] ? IntroView.RED : IntroView.COLOUR;
                prefs.setIntro(k);
                for (int i = 0; i < films.length; i++) styleChip(films[i], i == k);
            }
        };
        LinearLayout fr = row();
        for (Button b : films) {
            b.setTextSize(14);
            b.setOnClickListener(filmClick);
            fr.addView(b, weight());
        }
        box.addView(fr, gap(6));
        box.addView(text("Two seconds when the app is opened from its icon; a tap skips it. Night red is dimmer, for eyes "
                + "used to the dark.", 13, RED_DIM, false), gap(6));
        Button playFilm = button("Play it now", false);
        playFilm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (intro() != null) return;
                int k = prefs.intro();
                intro = IntroView.play(MainActivity.this, k == IntroView.RED ? IntroView.RED : IntroView.COLOUR,
                        IntroView.soundWanted(MainActivity.this, prefs), null);
            }
        });
        box.addView(playFilm, gap(6));

        // HDR photos (2.0)
        box.addView(label("HDR photos"), gap(20));
        CheckBox hdr = check("Save photos as HDR photos: this phone's screen shows their stars up to four times brighter than "
                + "white, in Google Photos and here on the result screen. Everywhere else they look exactly as before.",
                prefs.hdrPhotos());
        hdr.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setHdrPhotos(on);
            }
        });
        box.addView(hdr, gap(6));

        // what the Partly cloudy and Quick look presets turn on (E6)
        box.addView(label("Clouds and quick looks"), gap(20));
        CheckBox collect = check("Keep going until the chosen minutes of clear sky are in, for up to three times as long (hazy "
                + "frames count in part)", prefs.collectClear());
        collect.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setCollectClear(on);
                handChanged();
            }
        });
        CheckBox blend = check("Also save a cloud-blur version: the plain average, where passing clouds turn into soft streaks "
                + "(the stars trail a little)", prefs.blend());
        blend.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setBlend(on);
                handChanged();
            }
        });
        CheckBox quick = check("Quick developing: one stacking pass, about twice as fast, and a half-size photo", prefs.quick());
        quick.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setQuick(on);
                handChanged();
            }
        });
        box.addView(collect, gap(6));
        box.addView(blend);
        box.addView(quick);

        // the sessions' frames kept for merging and adding minutes, and the volume key (G1)
        box.addView(label("Sessions and storage"), gap(20));
        box.addView(text("After developing, a session's frames stay on the phone so it can be merged with other nights of the "
                + "same sky, or have minutes added. Beyond this much, the oldest sessions' frames go first (their photos stay), "
                + "when the next session starts or is developed:", 13, RED_DIM, false), gap(4));
        LinearLayout kr1 = row(), kr2 = row();
        final Button[] kchips = new Button[Prefs.KEEP_FRAMES_GB.length];
        for (int k = 0; k < Prefs.KEEP_FRAMES_GB.length; k++) {
            final int g = Prefs.KEEP_FRAMES_GB[k];
            Button b = chip(g == 0 ? "Off" : g + " GB", prefs.keepFramesGb() == g);
            b.setTextSize(14);
            kchips[k] = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setKeepFramesGb(g);
                    for (int j = 0; j < kchips.length; j++) styleChip(kchips[j], Prefs.KEEP_FRAMES_GB[j] == g);
                    if (g == 0) toastish("Off: each session's frames are deleted once its photo is saved, as before version 1.2");
                }
            });
            (k < 3 ? kr1 : kr2).addView(b, weight());
        }
        box.addView(kr1, gap(8));
        box.addView(kr2, gap(6));
        final TextView keptNow = text("", 13, RED_DIM, false);
        box.addView(keptNow, gap(6));
        final File sroot = SessionController.sessionsRoot(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                long n = 0;
                int with = 0;
                for (SessionStore st : SessionStore.list(sroot)) {
                    long b = SessionLibrary.frameBytes(st);
                    n += b;
                    if (b > 0) with++;
                }
                final String t = "Kept now: " + SessionLibrary.gb(n) + " of frames in " + with + (with == 1 ? " session." : " sessions.");
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        keptNow.setText(t);
                    }
                });
            }
        }, "kept").start();
        CheckBox key = check("Volume up, or a Bluetooth remote's button, adds 5 minutes while capturing", prefs.remoteKey());
        key.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setRemoteKey(on);
            }
        });
        box.addView(key, gap(8));
        Button ses = button("Sessions\u2026", false);
        ses.setTextSize(15);
        ses.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPage(PAGE_SESSIONS);
            }
        });
        box.addView(ses, gap(6));

        // the settings file (E6)
        box.addView(label("Settings file"), gap(20));
        box.addView(text("All the settings, your presets and your sites in one file in Documents/NightSky: keep a copy, or "
                + "load it after reinstalling or on a new phone. Nothing is sent anywhere.", 13, RED_DIM, false), gap(4));
        LinearLayout io = row();
        Button exp = button("Save to a file", false);
        exp.setTextSize(15);
        exp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportSettings();
            }
        });
        Button imp = button("Load a file…", false);
        imp.setTextSize(15);
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                importSettings();
            }
        });
        io.addView(exp, weight());
        io.addView(imp, weight());
        box.addView(io, gap(6));

        // the Quick Settings tile (E3)
        box.addView(label("Quick Settings tile"), gap(20));
        CheckBox unlock = check("Ask to unlock the phone first (otherwise the tile opens the app over the lock screen, ready to "
                + "start)", prefs.tileUnlocks());
        unlock.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setTileUnlocks(on);
            }
        });
        box.addView(unlock, gap(6));
        box.addView(text("To add the tile: swipe down twice from the top, tap the pencil, and drag \"Night sky\" into your "
                + "tiles. For the widget, touch and hold the home screen, then Widgets > Night Sky.", 13, RED_DIM, false), gap(2));

        // sky readings (H3)
        box.addView(label("Sky readings"), gap(20));
        int n = SkyReadings.count(this);
        double off = prefs.sqmOffset();
        box.addView(text(n + (n == 1 ? " reading" : " readings") + " in the log"
                + (off != 0 ? String.format(Locale.US, ". Matched to a meter: %+.2f added.", off) : "."), 13, RED_DIM, false), gap(4));
        Button export = button("Save the readings (CSV for Excel)", false);
        export.setTextSize(15);
        export.setEnabled(n > 0);
        export.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportReadings();
            }
        });
        box.addView(export, gap(6));
    }

    private static String advancedHead(boolean open) {
        return open ? "Advanced \u25BE" : "Advanced \u25B8";
    }

    private static String rejectionHelp(Rejection.Method m) {
        switch (m) {
            case PERCENTILE:
                return "Drops values far from each pixel's middle value. Best with 6 frames or fewer.";
            case WINSORIZED:
                return "Sigma clipping that first pulls in the extremes, so one bright trail can't hide another. "
                        + "Best from 7 to about 50 frames.";
            case GESD:
                return "A statistical test that removes outliers one at a time. Best with more than 50 frames.";
            case LINEAR_FIT:
                return "Follows a sky that brightens or darkens during the session (twilight, moonrise) before clipping.";
            case SIGMA:
                return "Plain sigma clipping in one pass. Uses the least memory.";
            default:
                return "Picks for you from the number of frames, and switches to linear fit when the sky brightens "
                        + "during the session. The log says which it used and why.";
        }
    }

    private static String modeHelp(boolean trails, boolean earth, boolean timelapse) {
        return trails
                ? "Each star draws its arc across the sky. Longer is better: try 20 or 30 minutes."
                : earth ? "A deep photo, plus a few seconds of video that loops for ever: the whole sky wheeling round the pole while "
                + "the ground stays put, from the frames' own measured turn. It also works out the length of a day by the stars "
                + "and your latitude. Longer turns further: try 15 or 30 minutes."
                : timelapse ? "A deep photo, plus the whole night as a film: every frame is one real moment, so the stars wheel across, "
                + "clouds drift by and satellites zip through. 30 minutes makes about 8 seconds of film, an hour about 15, 90 "
                + "minutes about 20. Pick a look below; you can make the other two afterwards from the same night."
                : "Lines up the stars between frames and stacks them into one deep, clean photo.";
    }

    /** A time lapse look's name on its button (2.5). */
    static String lapseLabel(TimeLapse.Style st) {
        return st == TimeLapse.Style.TRAILS ? "Trails growing" : st == TimeLapse.Style.COMET ? "Comet tails" : "Sky turning";
    }

    private static String lapseLookHelp(TimeLapse.Style st) {
        return st == TimeLapse.Style.TRAILS ? "Every star draws its trail as the night goes on, until the film ends on a star-trails picture."
                : st == TimeLapse.Style.COMET ? "Every star drags a glowing tail of where it was a moment ago, like a sky full of comets."
                : "The night as it was: the stars wheel across, clouds drift by, satellites and planes zip through.";
    }

    /** The time lapse's three looks (2.5), the one set lit, and what it does. */
    private LinearLayout lapseLooks() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text("Time lapse look", 13, RED, true));
        final TimeLapse.Style[] all = TimeLapse.Style.values();
        final TimeLapse.Style cur = TimeLapse.Style.parse(prefs.lapseStyle());
        final TextView help = text(lapseLookHelp(cur), 13, RED_DIM, false);
        final Button[] chips = new Button[all.length];
        LinearLayout r = row();
        for (int k = 0; k < all.length; k++) {
            final TimeLapse.Style st = all[k];
            Button b = chip(lapseLabel(st), st == cur);
            b.setTextSize(14);
            chips[k] = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setLapseStyle(st.id);
                    for (int j = 0; j < chips.length; j++) styleChip(chips[j], all[j] == st);
                    help.setText(lapseLookHelp(st));
                }
            });
            r.addView(b, weight());
        }
        box.addView(r, gap(6));
        box.addView(help, gap(4));
        return box;
    }

    /** The length chips the mode offers (a time lapse has its own, longer ones), the one set lit. */
    private void fillLengths(final LinearLayout lens) {
        lens.removeAllViews();
        final int[] mins = Prefs.durations(prefs.timelapse());
        final Button[] chips = new Button[mins.length];
        for (int k = 0; k < mins.length; k++) {
            final int min = mins[k];
            Button b = chip(min + "m", prefs.durationMin() == min);
            b.setTextSize(15);
            chips[k] = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setDurationMin(min);
                    for (int j = 0; j < chips.length; j++) styleChip(chips[j], mins[j] == min);
                    showSatellites();
                    handChanged();
                }
            });
            lens.addView(b, weight());
        }
    }

    /**
     * Keeps the length one the mode offers: a time lapse newly chosen starts at 30 minutes unless it was set to 20 or more
     * of its own; back from one, the nearest of the usual lengths.
     */
    private void fitDuration(boolean timelapse) {
        int[] mins = Prefs.durations(timelapse);
        int cur = prefs.durationMin();
        boolean offered = false;
        for (int m : mins) if (m == cur) offered = true;
        if (timelapse) {
            if (!offered || cur < 20) prefs.setDurationMin(Prefs.LAPSE_DEFAULT_MIN);
            return;
        }
        if (offered) return;
        int best = mins[0];
        for (int m : mins) if (Math.abs(m - cur) < Math.abs(best - cur)) best = m;
        prefs.setDurationMin(best);
    }

    private static String brightnessLabel(float b) {
        if (b < 0.3f) return Math.round(b * 100) + "% · dark, natural night";
        if (b > 0.7f) return Math.round(b * 100) + "% · bright, pulls out faint stars";
        return Math.round(b * 100) + "%";
    }

    /**
     * A session started from the tile, the widget or a shortcut (E3): what it changes from the saved settings, for
     * this session only (null: as saved).
     */
    static final class Launch {
        /** A preset's settings, for this session (its id; null for none). */
        String preset;
        Boolean trails, saveDng;
        Integer durationMin;
        /** A sky reading: the check only, no photo. */
        boolean reading;
        /** A rehearsal (2.1): the whole session indoors, screen-up, with a clear night drawn into the camera's frames. */
        boolean rehearsal;
        /** For the session's log: "shortcut: Star trails 30 min". */
        String origin = "";
        /** "Add 5 minutes" after a session (G1): the folder of the session they add to (null: a session of its own). */
        String continueFrom;

        /** Five more minutes of the session in {@code folder}, stacked with it when they're developed. */
        static Launch addTo(String folder) {
            Launch l = new Launch();
            l.continueFrom = folder;
            l.durationMin = 5;
            return l;
        }

        static Launch of(String what) {
            Launch l = new Launch();
            switch (what) {
                case "stack5":
                    l.trails = false;
                    l.durationMin = 5;
                    l.origin = "shortcut: Arm 5-minute stack";
                    return l;
                case "trails30":
                    l.trails = true;
                    l.durationMin = 30;
                    l.origin = "shortcut: Star trails 30 min";
                    return l;
                case "quick":
                    // the Quick look preset: two minutes, JPEG only, quick developing
                    l.preset = Preset.QUICK;
                    l.origin = "shortcut: Quick look";
                    return l;
                case "reading":
                    l.reading = true;
                    l.trails = false;
                    l.durationMin = 1;
                    l.saveDng = false;
                    l.origin = "shortcut: Sky reading";
                    return l;
                case "rehearsal":
                    // five minutes of the saved settings: long enough for every step a night takes
                    l.rehearsal = true;
                    l.trails = false;
                    l.durationMin = 5;
                    l.origin = "Rehearsal";
                    return l;
                default:
                    return null;
            }
        }
    }

    /** Does what the tile, the widget or a shortcut asked for (the screen is up). */
    private void launch(String what) {
        if (what == null) return;
        if (service == null) {
            // not connected yet: whether a session is running isn't known
            launchAfterBind = what;
            return;
        }
        Shortcuts.used(this, what);
        SessionController.Status s = service != null ? service.controller().status() : null;
        boolean busy = s != null && screenOf(s.phase) >= 1 && screenOf(s.phase) <= 3;
        switch (what) {
            case "plan":
                if (!busy) openPage(PAGE_PLAN);
                return;
            case "armplan":
                if (busy) break;
                editPlan = null;
                openPage(PAGE_PLAN);
                armPlan();
                return;
            case "summary":
                if (!busy) openPage(PAGE_SUMMARY);
                return;
            case "arm":
            case "stack5":
            case "trails30":
            case "quick":
            case "reading":
                if (busy) break;
                if (screenOf(shownPhase) != 0 && shownPhase != null && service != null) service.controller().clearResult();
                page = PAGE_HOME;
                showHome();
                startSession(0, Launch.of(what));
                return;
            default:
                if (!busy && page != PAGE_HOME) openPage(PAGE_HOME);
                return;
        }
        toastish("A session is running: it's on screen");
    }

    /** Starts a session; {@code startAtMs}: the capture begins no earlier than this (0: once the phone is ready). */
    private void startSession(long startAtMs) {
        startSession(startAtMs, null);
    }

    /** The same, with some settings changed for this session only ({@code l} null: the saved settings). */
    private void startSession(long startAtMs, Launch l) {
        pendingStartAt = startAtMs;
        pendingLaunchSettings = l;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = true;
            askedNotifications = true; // asked together with the camera: don't ask again if it is refused
            prefs.setAskedLocation();
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            return;
        }
        if (!prefs.askedLocation() && !Locator.allowed(this)) {
            // optional: the approximate place, for the Sun, the Moon and the compass (asked once)
            prefs.setAskedLocation();
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, 4);
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !askedNotifications) {
            // optional: only for the progress notification
            askedNotifications = true;
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            return;
        }
        if (prefs.remoteViewer() && !LocalNet.allowed(this) && !askedLocalNet && !(l != null && l.reading)) {
            // Android 17: the viewer needs the local network permission (asked once; without it, the session runs unwatched)
            askedLocalNet = true;
            pendingStart = true;
            requestPermissions(new String[]{LocalNet.PERMISSION}, REQ_LOCAL_NET);
            return;
        }
        pendingLaunchSettings = null;
        boolean reading = l != null && l.reading;
        // the service starts from the saved settings; a shortcut changes some for this session only
        Intent i = new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_START)
                .putExtra(CaptureService.EXTRA_VIEWER, prefs.remoteViewer() && !reading)
                .putExtra(CaptureService.EXTRA_START_AT, startAtMs)
                .putExtra(CaptureService.EXTRA_READING, reading)
                .putExtra(CaptureService.EXTRA_REHEARSAL, l != null && l.rehearsal)
                .putExtra(CaptureService.EXTRA_ORIGIN, l != null ? l.origin : "");
        if (l != null) {
            if (l.preset != null) i.putExtra(CaptureService.EXTRA_PRESET, l.preset);
            if (l.trails != null) i.putExtra(CaptureService.EXTRA_TRAILS, (boolean) l.trails);
            if (l.durationMin != null) i.putExtra(CaptureService.EXTRA_DURATION, l.durationMin * 60);
            if (l.saveDng != null) i.putExtra(CaptureService.EXTRA_DNG, (boolean) l.saveDng);
            if (l.continueFrom != null) i.putExtra(CaptureService.EXTRA_CONTINUE, l.continueFrom);
        }
        startForegroundService(i);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 3) {
            if (service != null && android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED) {
                service.startHotspot();
            } else {
                toastish("The hotspot needs the Nearby devices permission");
            }
            return;
        }
        if (code == REQ_NOTIFY) {
            // the space station alerts or a meteor night's reminder (3.6)
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                // refused at once, with no question shown: Android won't ask again, so the settings page instead
                if (android.os.SystemClock.elapsedRealtime() - notifyAskedAt < 400) openNotificationSettings();
                else toastish("Notifications are off for the app, so the alerts can't show: allow them in Settings > Apps > Night Sky");
            }
            if (page == PAGE_HOME) fillNightBox();
            return;
        }
        if (code == 5) {
            // location for tonight's sky
            if (screenOf(shownPhase) == 0 || shownPhase == null) showHome();
            return;
        }
        if (code == REQ_FOCUS_CAMERA) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                toastish("The calibration needs the camera: allow it in Settings > Apps > Night Sky > Permissions");
            }
            if (page == PAGE_FOCUS && screenOf(shownPhase) <= 0) showFocus();
            return;
        }
        if (code == REQ_CHECK_CAMERA) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                toastish("The check needs the camera: allow it in Settings > Apps > Night Sky > Permissions");
            }
            if (page == PAGE_CHECK && screenOf(shownPhase) <= 0) showCheck();
            return;
        }
        if (code == REQ_WATCH_BT) {
            if (service != null && WatchLink.btAllowed(this)) {
                service.watch().retryBluetooth();
            } else {
                toastish("No Bluetooth for the watch: it pairs and works over the internet instead");
            }
            return;
        }
        if (code == REQ_LOCAL_NET && !pendingStart) {
            if (!LocalNet.allowed(this)) {
                prefs.setRemoteViewer(false);
                if (viewerCheck != null) viewerCheck.setChecked(false);
                toastish(LocalNet.REFUSED);
            }
            return;
        }
        if (code == REQ_LOCAL_NET && !LocalNet.allowed(this)) toastish(LocalNet.REFUSED);
        if (code == REQ_SITES_LOCATION) {
            if (!Locator.allowed(this)) toastish("Location is off for the app: allow it in Settings > Apps > Night Sky > Permissions");
            if (page == PAGE_SITES && screenOf(shownPhase) <= 0) showSites();
            return;
        }
        if (pendingArm) {
            pendingArm = false;
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                armPlan();
            } else {
                new AlertDialog.Builder(this).setMessage("A night plan needs the camera to take its photos. You can allow it in "
                        + "Settings > Apps > Night Sky > Permissions.").setPositiveButton("OK", null).show();
            }
            return;
        }
        if (!pendingStart) return;
        pendingStart = false;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startSession(pendingStartAt, pendingLaunchSettings);
        } else {
            new AlertDialog.Builder(this).setMessage("The app needs the camera to take the photo. You can allow it in "
                    + "Settings > Apps > Night Sky > Permissions.").setPositiveButton("OK", null).show();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Tonight and the night plan (E2)
    // ------------------------------------------------------------------------------------------------

    /**
     * Tonight at a place: darkness, the Moon, meteor showers, the forecast's clouds, and the best window, under the
     * sky as measured at a saved site there (else a typical dark one). Null without a place.
     */
    private Tonight tonight(Locator.Place place) {
        if (place == null) return null;
        Tonight.Forecast fc = Forecasts.cached(this, place.latDeg, place.lonDeg);
        Site site = Sites.at(Sites.load(prefs), place);
        double sky = site != null ? site.skyMedian() : Double.NaN;
        return Tonight.compute(place.latDeg, place.lonDeg, DemonStarActivity.now(), TimeZone.getDefault(), fc, sky); // (3.11 robot seam) the phone's clock
    }

    /** Asks for a new forecast if one is due, and redraws what shows tonight when it comes. */
    private void refreshForecast(Locator.Place place) {
        if (place == null || !prefs.forecast()) return;
        final int tk = ++forecastToken;
        Forecasts.refresh(this, place.latDeg, place.lonDeg, false, new Forecasts.Callback() {
            @Override
            public void done(Tonight.Forecast f, String error) {
                if (tk != forecastToken || f == null || f.fetchedMs == shownForecastMs) return;
                Glance.refresh(MainActivity.this);
                if (screenOf(shownPhase) != 0 && shownPhase != null) return;
                if (page == PAGE_HOME && nightBox != null) fillNightBox();
                else if (page == PAGE_PLAN) showPlan();
            }
        });
    }

    /** Last night's plan if its summary hasn't been looked at (the plan just run, or the newest past one). */
    private NightPlan nightToSummarise(NightPlan saved) {
        NightPlan p = saved != null && !saved.armed && saved.finished() ? saved : Plans.lastArchived(this);
        if (p == null || p.summaryDone || p.armed) return null;
        long ended = 0;
        for (NightPlan.Item it : p.items) ended = Math.max(ended, it.endedMs);
        if (ended == 0 || System.currentTimeMillis() - ended > 36 * 3600_000L) return null;
        return p;
    }

    /** The home screen's card about tonight: the armed plan, a plan to re-arm, last night's summary, the sky. */
    private void fillNightBox() {
        LinearLayout box = nightBox;
        if (box == null) return;
        box.removeAllViews();
        long now = DemonStarActivity.now(); // (3.11 robot seam) the phone's clock
        PlanRunner runner = service != null ? service.plans() : null;
        shownPlanVersion = runner != null ? runner.version() : -1;
        NightPlan saved = Plans.load(this);
        if (runner != null && runner.armed()) {
            LinearLayout c = card();
            c.addView(text("Night plan armed", 17, RED, true));
            c.addView(text("Next: " + runner.nextText() + ".", 14, RED, false), gap(4));
            c.addView(text("Leave the phone screen-down, camera to the sky. It starts by itself.", 13, RED_DIM, false), gap(4));
            Button open = button("Open the plan", false);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPage(PAGE_PLAN);
                }
            });
            c.addView(open, gap(10));
            box.addView(c);
            return;
        }
        if (saved != null && saved.armed && !saved.finished()) {
            LinearLayout c = card();
            c.addView(text("Tonight's plan needs re-arming", 17, RED, true));
            c.addView(text("The phone or the app restarted while it was armed, and Android doesn't let the camera start by itself "
                    + "after that. One tap arms it again; the phone can stay where it is.", 14, RED_DIM, false), gap(4));
            LinearLayout r = row();
            Button re = button("Re-arm", true);
            re.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    armPlan();
                }
            });
            Button open = button("Open the plan", false);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPage(PAGE_PLAN);
                }
            });
            r.addView(re, weight());
            r.addView(open, weight());
            c.addView(r, gap(10));
            box.addView(c);
            return;
        }
        final NightPlan last = nightToSummarise(saved);
        if (last != null) {
            LinearLayout c = card();
            c.addView(text(last.summaryTitle(), 17, RED, true));
            LinearLayout pics = row();
            int shown = 0;
            for (NightPlan.Item it : last.items) {
                if (shown >= 4) break;
                Bitmap b = Plans.thumb(this, it.thumb);
                if (b == null) continue;
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(b);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1f);
                lp.rightMargin = dp(4);
                pics.addView(iv, lp);
                shown++;
            }
            if (shown > 0) c.addView(pics, gap(8));
            Button see = button("See last night", true);
            see.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    summaryPlan = last;
                    openPage(PAGE_SUMMARY);
                }
            });
            c.addView(see, gap(10));
            box.addView(c);
        }
        // tonight's sky
        Locator.Place place = Locator.best(this, prefs);
        Tonight t = tonight(place);
        LinearLayout c = card();
        if (t == null) {
            c.addView(text("Tonight", 17, RED, true));
            c.addView(text("Allow location to see tonight's darkness, the Moon and the best window, and to plan the night.",
                    14, RED_DIM, false), gap(4));
            Button loc = button("Allow location", false);
            loc.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setAskedLocation();
                    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, 5);
                }
            });
            c.addView(loc, gap(10));
        } else {
            shownForecastMs = t.hasForecast ? now - t.forecastAgeMs : 0;
            c.addView(text(t.headline, 17, RED, true));
            for (String l : skyLines(t, 0, 3)) c.addView(text(l, 14, RED_DIM, false), gap(3));
            // 3.12 First night: the camera measured (by itself, or the check), for three nights after
            String ready = FirstNightCheck.readyLine(this, prefs, now);
            if (!ready.isEmpty()) c.addView(text(ready, 14, RED_DIM, false), gap(3));
            // the next big meteor shower (3.6), shown below with its plan: tonight's line for it isn't repeated here
            final NightGuide.ShowerAhead ahead = NightGuide.nextShower(now, place.latDeg, place.lonDeg, TimeZone.getDefault(), 21, siteSky(place));
            int others = 0;
            // a meteor shower worth going out for, and the preset for it
            for (Tonight.ShowerNight sn : t.showers) {
                if (ahead != null && ahead.nights == 0 && sn.shower == ahead.shower) continue;
                c.addView(text(sn.line, 14, RED_DIM, false), gap(3));
                others++;
            }
            if (others > 0 && !Preset.METEORS.equals(prefs.preset())) {
                Button mp = button("Use the Meteors preset", false);
                mp.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Preset m = Presets.find(prefs, Preset.METEORS);
                        if (m == null) return;
                        Presets.pick(prefs, m, true);
                        sitePicked = "";
                        rebuildHome();
                    }
                });
                c.addView(mp, gap(8));
            }
            cometSection(c, place, now); // 3.12 Comet
            planetsSection(c, t);
            stationSection(c);
            if (ahead != null) showerSection(c, ahead);
            // 3.11 Demon Star: Algol's eclipse tonight, when it's well placed, and a plan for it
            final com.brandon.nightsky.processing.VariableStars.Dimming algol = com.brandon.nightsky.processing.VariableStars.tonight(t, now);
            if (algol != null) {
                final Locator.Place ap = place;
                final Tonight at = t;
                c.addView(text(algol.line, 14, RED_DIM, false), gap(10));
                Button pa = button("Plan Algol's eclipse", false);
                pa.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toastish(DemonStarActivity.plan(MainActivity.this, ap, at, algol));
                        editPlan = null;
                        openPage(PAGE_PLAN);
                    }
                });
                c.addView(pa, gap(8));
            }
            // 3.12 Mars goes backwards: tonight's point, on a clear night with Mars well up in the dark
            String mars = MarsWatch.tonight(this, t, now);
            if (mars != null) c.addView(text(mars, 14, RED_DIM, false), gap(10));
        }
        String night = Plans.planningNight(now, t, TimeZone.getDefault());
        int planned = 0;
        if (saved != null && !saved.armed && saved.night.equals(night)) {
            for (NightPlan.Item it : saved.items) if (!it.finished()) planned++;
        }
        if (planned > 0) {
            c.addView(text("Tonight's plan: " + planned + (planned == 1 ? " session" : " sessions") + ", not armed yet.", 14, RED, false), gap(8));
        }
        Button plan = button(planned > 0 ? "Open tonight's plan" : "Plan the night", false);
        plan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editPlan = null;
                openPage(PAGE_PLAN);
            }
        });
        c.addView(plan, gap(10));
        box.addView(c, last != null ? gap(12) : gap(0));
        refreshForecast(place);
    }

    /** The sky's brightness measured at a saved site here (V mag per square arcsecond), NaN if none. */
    private double siteSky(Locator.Place place) {
        Site site = place != null ? Sites.at(Sites.load(prefs), place) : null;
        return site != null ? site.skyMedian() : Double.NaN;
    }

    /** 3.12 Comet: a comet worth going out for tonight, where and when, what to see it with; a tap finds it in the Sky tab. */
    private void cometSection(LinearLayout c, Locator.Place place, long now) {
        for (final com.brandon.nightsky.processing.Comets.Night n : com.brandon.nightsky.processing.Comets.tonight(now, place.latDeg,
                place.lonDeg, TimeZone.getDefault())) {
            TextView cl = text(n.line + " \u203a", 14, RED_DIM, false);
            cl.setContentDescription(n.line + " Tap to find it in the Sky tab.");
            cl.setPadding(0, dp(2), 0, dp(2));
            cl.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(Tabs.intent(MainActivity.this, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, n.comet.name)
                            .putExtra(SkyWindowActivity.EXTRA_FROM, "tonight"));
                }
            });
            c.addView(cl, gap(3));
            if (!n.moonHides && CometShot.offer(prefs)) {
                Button cp = button(CometShot.USE, false);
                cp.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        CometShot.pick(prefs);
                        sitePicked = "";
                        rebuildHome();
                    }
                });
                c.addView(cp, gap(8));
            }
        }
    }

    /** The Tonight card's planets (3.6): where each is tonight; a tap finds it in the Sky tab. */
    private void planetsSection(LinearLayout c, Tonight t) {
        List<NightGuide.PlanetNight> planets = NightGuide.planets(t);
        if (planets.isEmpty()) return;
        c.addView(text("Planets tonight", 15, RED, true), gap(12));
        for (final NightGuide.PlanetNight pn : planets) {
            TextView pl = text(pn.line + " \u203a", 14, RED_DIM, false);
            pl.setContentDescription(pn.line + " Tap to find it in the Sky tab.");
            pl.setPadding(0, dp(2), 0, dp(2));
            pl.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(Tabs.intent(MainActivity.this, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, pn.name)
                            .putExtra(SkyWindowActivity.EXTRA_FROM, "tonight"));
                }
            });
            c.addView(pl, gap(2));
        }
    }

    /**
     * The Tonight card's space station (3.6): its next bright pass (worked out off the main thread, kept 10 minutes), and
     * the switch for the alerts on the phone and the watch.
     */
    private void stationSection(LinearLayout c) {
        c.addView(text("Space station", 15, RED, true), gap(12));
        final TextView line = text(stationLine != null ? stationLine : "Working out the space station's next bright pass\u2026", 14, RED_DIM, false);
        c.addView(line, gap(3));
        boolean on = prefs.stationAlerts();
        // on, but Android drops every notification until they're allowed: say so, and one tap asks
        final boolean blocked = on && !notificationsAllowed();
        Button sw = chip(blocked ? "Alerts on, but notifications are off: tap to allow them"
                : on ? "\u2713 Alerts on: phone and watch buzz 5 minutes before" : "Alerts off: tap to turn them on", on && !blocked);
        sw.setTextSize(14);
        sw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (blocked) {
                    askNotifications();
                    return;
                }
                boolean now = !prefs.stationAlerts();
                prefs.setStationAlerts(now);
                PassAlerts.planSoon(MainActivity.this, true);
                if (now) askNotifications();
                else {
                    NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(PassAlerts.NOTIF);
                }
                toastish(now ? "Space station alerts on: a buzz 5 minutes before each bright pass" : "Space station alerts off");
                fillNightBox();
            }
        });
        c.addView(sw, gap(8));
        long nowMs = System.currentTimeMillis();
        if (stationLine != null && nowMs - stationLineMs < 10 * 60_000L) return;
        final int tk = ++stationToken;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String l;
                try {
                    l = PassAlerts.cardLine(app);
                } catch (RuntimeException e) {
                    l = "The space station's passes couldn't be worked out just now.";
                }
                final String done = l;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tk != stationToken) return;
                        stationLine = done;
                        stationLineMs = System.currentTimeMillis();
                        line.setText(done);
                    }
                });
            }
        }, "station-line").start();
    }

    /** Whether the app's notifications can show: allowed, and not turned off in the app's settings. */
    private boolean notificationsAllowed() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nm == null || nm.areNotificationsEnabled();
    }

    /** When the notifications permission was last asked for (3.6): an answer within moments means no question was shown. */
    private long notifyAskedAt;

    /**
     * Asks for the notifications permission, for the alerts (3.6). If Android won't ask again (refused before, or turned
     * off in Settings), opens the app's notification settings instead.
     */
    private void askNotifications() {
        if (notificationsAllowed()) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            openNotificationSettings();
            return;
        }
        notifyAskedAt = android.os.SystemClock.elapsedRealtime();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
    }

    private void openNotificationSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
            toastish("Turn on Allow notifications, then come back");
        } catch (RuntimeException e) {
            toastish("Allow the app's notifications in Settings > Apps > Night Sky > Notifications");
        }
    }

    /**
     * The Tonight card's next big meteor shower (3.6): its best night, the Moon then, how many; on the night itself the
     * whole night planned in one tap, before it a reminder that afternoon.
     */
    private void showerSection(LinearLayout c, final NightGuide.ShowerAhead a) {
        c.addView(text(a.title, 15, RED, true), gap(12));
        c.addView(text(a.line, 14, RED_DIM, false), gap(3));
        if (a.nights == 0) {
            Button plan = button("Plan the meteor night", true);
            plan.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    planMeteorNight();
                }
            });
            c.addView(plan, gap(8));
            return;
        }
        final boolean set = MeteorNights.reminding(prefs, a);
        String day = NightGuide.nightWords(a.night, TimeZone.getDefault());
        day = day.substring(0, day.indexOf(" night"));
        Button rm = button(set ? "\u2713 Reminder set for " + day + " afternoon (tap to cancel)" : "Remind me on " + day + " afternoon", false);
        rm.setTextSize(15);
        rm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (set) {
                    MeteorNights.cancel(MainActivity.this);
                    toastish("Reminder cancelled");
                } else {
                    MeteorNights.remind(MainActivity.this, a);
                    askNotifications();
                    toastish("You'll get a reminder that afternoon, on the phone and the watch");
                }
                fillNightBox();
            }
        });
        c.addView(rm, gap(8));
    }

    /**
     * Tonight as a meteor night (3.6): sessions with the Meteors preset one after another from full darkness (or moonset)
     * until dawn, in place of the sessions planned and not started yet; then the plan, for arming.
     */
    private void planMeteorNight() {
        long now = System.currentTimeMillis();
        Locator.Place place = Locator.best(this, prefs);
        Tonight t = tonight(place);
        if (t == null) {
            toastish("Allow location first: the night's times come from where you are");
            return;
        }
        String night = Plans.planningNight(now, t, TimeZone.getDefault());
        NightPlan p = Plans.forNight(this, night, place, now);
        if (p.armed) {
            toastish("Tonight's plan is armed already");
            editPlan = null;
            openPage(PAGE_PLAN);
            return;
        }
        List<NightPlan.Item> items = NightGuide.meteorNight(t, now);
        if (items.isEmpty()) {
            toastish("There's not enough darkness left tonight for a meteor night");
            return;
        }
        int dropped = 0;
        for (int k = p.items.size() - 1; k >= 0; k--) {
            if (p.items.get(k).state == NightPlan.State.PLANNED) {
                p.items.remove(k);
                dropped++;
            }
        }
        for (NightPlan.Item it : items) p.add(it);
        p.note(now, String.format(Locale.US, "the meteor night planned: %d %s with the Meteors preset until dawn%s", items.size(),
                items.size() == 1 ? "session" : "sessions", dropped > 0 ? ", in place of the " + dropped + " planned before" : ""));
        p.resolve(t, now);
        savePlan(p, t);
        editPlan = null;
        openPage(PAGE_PLAN);
        toastish("Meteor night planned: " + items.size() + (items.size() == 1 ? " session" : " sessions")
                + " until dawn. Phone screen-down and plugged in, then arm it.");
    }

    private void openPage(int p) {
        page = p;
        showHome();
    }

    /** Back from a page: the editor goes back to the plan, merging to the sessions, the rest to the home screen. */
    private boolean pageBack() {
        if (page == PAGE_HOME) return false;
        openPage(page == PAGE_EDIT ? PAGE_PLAN : page == PAGE_MERGE ? PAGE_SESSIONS : PAGE_HOME);
        return true;
    }

    private void setPageBack(boolean on) {
        if (Build.VERSION.SDK_INT < 33) return;
        if (on && pageBackCb == null) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    pageBack();
                }
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            pageBackCb = cb;
        } else if (!on && pageBackCb != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) pageBackCb);
            pageBackCb = null;
        }
    }

    /** The page's frame: a scroll view with a column, and a back line at the top. */
    private LinearLayout pageColumn(String back) {
        clearRefs();
        root.removeAllViews();
        setPageBack(true);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        root.addView(sv, match());
        TextView b = text("‹ " + back, 15, RED_DIM, true);
        b.setPadding(0, dp(4), 0, dp(10));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pageBack();
            }
        });
        col.addView(b);
        return col;
    }

    /** Tonight's lines but its meteor showers' (shown on their own): at most {@code n}, from the {@code from}th. */
    static List<String> skyLines(Tonight t, int from, int n) {
        List<String> out = new ArrayList<String>();
        int i = 0;
        for (String l : t.lines) {
            boolean shower = false;
            for (Tonight.ShowerNight s : t.showers) shower |= s.line.equals(l);
            if (shower) continue;
            if (i++ >= from && out.size() < n) out.add(l);
        }
        return out;
    }

    /** Tonight's plan: its sessions, its options, and Arm (or, armed, what comes next and Cancel). */
    private void showPlan() {
        final long now = DemonStarActivity.now(); // (3.11 robot seam) the phone's clock
        final TimeZone zone = TimeZone.getDefault();
        final Locator.Place place = Locator.best(this, prefs);
        final Tonight t = tonight(place);
        PlanRunner runner = service != null ? service.plans() : null;
        shownPlanVersion = runner != null ? runner.version() : -1;
        final boolean armed = runner != null && runner.armed();
        NightPlan saved = Plans.load(this);
        final boolean needsRearm = !armed && saved != null && saved.armed && !saved.finished();
        final NightPlan p;
        if (armed || needsRearm) {
            p = saved;
            editPlan = null;
        } else {
            if (editPlan == null) {
                editPlan = Plans.forNight(this, Plans.planningNight(now, t, zone), place, now);
                if (editPlan.items.isEmpty()) {
                    editPlan.sounds = prefs.planSounds();
                    editPlan.minBatteryPct = prefs.planMinBattery();
                }
            }
            p = editPlan;
            p.resolve(t, now);
        }
        if (p == null) {
            openPage(PAGE_HOME);
            return;
        }
        LinearLayout col = pageColumn("Home");
        col.addView(text(armed ? "Tonight's plan, armed" : "Tonight's plan", 26, RED, true));
        col.addView(text(nightWords(p.night) + (t != null ? " · " + t.headline : ""), 14, RED_DIM, false), gap(4));
        if (t != null && !armed) {
            for (String l : skyLines(t, 1, 2)) col.addView(text(l, 13, RED_DIM, false), gap(2));
            for (Tonight.ShowerNight sn : t.showers) col.addView(text(sn.line, 13, RED_DIM, false), gap(2));
        }
        // 3.12 First night: a meteor night's one line on being ready (frames, room for its longest session, the battery)
        if (!armed && FirstNightCheck.meteors(p)) {
            col.addView(text(FirstNightCheck.readiness(this, prefs, p.items, place, now).line, 13, RED, false), gap(10));
        }

        if (armed) {
            LinearLayout c = card();
            c.addView(text("Next: " + runner.nextText() + ".", 16, RED, true));
            long wake = runner.nextAtMs();
            c.addView(text((wake > 0 ? "The camera opens at " + Tonight.clock(wake, zone) + ". " : "")
                    + "Lay the phone screen-down, camera to the sky, before then; the screen can go off. On a long night, "
                    + "keep it on a charger or a power bank.", 14, RED_DIM, false), gap(6));
            col.addView(c, gap(14));
        } else if (needsRearm) {
            LinearLayout c = card();
            c.addView(text("This plan needs re-arming", 16, RED, true));
            c.addView(text("The phone or the app restarted while it was armed. Re-arming carries on where it was.", 14, RED_DIM, false), gap(4));
            col.addView(c, gap(14));
        }

        col.addView(label(p.items.isEmpty() ? "No sessions yet" : "Sessions"), gap(20));
        for (final NightPlan.Item it : p.items) {
            LinearLayout c = card();
            c.addView(text(itemTitle(p, it), 16, RED, true));
            String body = it.outcome.isEmpty() ? p.describe(it) : it.outcome;
            c.addView(text(body, 14, it.finished() ? RED_DIM : RED, false), gap(3));
            if (!armed && !needsRearm && !it.finished() && it.state != NightPlan.State.RUNNING) {
                Button rm = button("Remove", false);
                rm.setTextSize(14);
                rm.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        p.remove(it.id);
                        savePlan(p, t);
                        showPlan();
                    }
                });
                c.addView(rm, gap(8));
            }
            col.addView(c, gap(8));
        }

        if (!armed && !needsRearm) {
            Button add = button("+ Add a session", false);
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    editItem = defaultItem(p, t);
                    openPage(PAGE_EDIT);
                }
            });
            col.addView(add, gap(10));

            col.addView(label("During these sessions"), gap(22));
            CheckBox snd = check("Beeps and voice (off: someone may be asleep nearby)", p.sounds);
            snd.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean on) {
                    p.sounds = on;
                    prefs.setPlanSounds(on);
                    if (!p.items.isEmpty()) savePlan(p, t);
                }
            });
            col.addView(snd, gap(4));
            col.addView(text("Stop, and don't start, below this battery level", 14, RED, false), gap(10));
            final int[] levels = {10, 20, 30, 40};
            final Button[] bs = new Button[levels.length];
            LinearLayout br = row();
            for (int k = 0; k < levels.length; k++) {
                final int lv = levels[k];
                Button b = chip(lv + "%", p.minBatteryPct == lv);
                b.setTextSize(15);
                bs[k] = b;
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        p.minBatteryPct = lv;
                        prefs.setPlanMinBattery(lv);
                        for (int j = 0; j < levels.length; j++) styleChip(bs[j], levels[j] == lv);
                        if (!p.items.isEmpty()) savePlan(p, t);
                    }
                });
                br.addView(b, weight());
            }
            col.addView(br, gap(6));
            col.addView(text("Every session also stops at dawn, when storage runs low or if the phone gets too hot, and keeps "
                    + "what it captured.", 13, RED_DIM, false), gap(8));
        }

        if (armed) {
            Button cancel = button("Cancel the plan", false);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirm("Cancel tonight's plan? A session capturing now is developed with what it has.", new Runnable() {
                        @Override
                        public void run() {
                            startService(new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_CANCEL_PLAN));
                        }
                    });
                }
            });
            col.addView(cancel, gap(20));
            viewerBox = new LinearLayout(this);
            viewerBox.setOrientation(LinearLayout.VERTICAL);
            viewerCompact = false;
            viewerStoppable = false;
            col.addView(viewerBox, gap(16));
            refreshViewer(true);
        } else {
            boolean left = false;
            for (NightPlan.Item it : p.items) left |= !it.finished();
            Button arm = button(needsRearm ? "Re-arm the plan" : "Arm the plan", true);
            arm.setTextSize(20);
            arm.setMinHeight(dp(60));
            arm.setEnabled(left);
            arm.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!needsRearm) savePlan(p, t);
                    armPlan();
                }
            });
            col.addView(arm, gap(24));
            if (needsRearm) {
                Button cancel = button("Cancel the plan", false);
                cancel.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startService(new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_CANCEL_PLAN));
                        editPlan = null;
                        openPage(PAGE_HOME);
                    }
                });
                col.addView(cancel, gap(8));
            } else if (!left && !p.items.isEmpty()) {
                col.addView(text("Everything in tonight's plan has run. Add a session to arm it again.", 13, RED_DIM, false), gap(8));
            } else {
                col.addView(text("Arm it while the app is open, then lay the phone screen-down outside, camera to the sky. Each "
                        + "session opens the camera by itself; in between the phone sleeps.", 13, RED_DIM, false), gap(8));
            }
        }

        if (!p.log.isEmpty()) {
            col.addView(label("What happened"), gap(22));
            int from = Math.max(0, p.log.size() - 10);
            for (int i = from; i < p.log.size(); i++) col.addView(text(p.log.get(i), 12, RED_DIM, false), gap(2));
        }
    }

    /** "10:10 PM · 5-minute stack" (or without the time if it isn't known). */
    private static String itemTitle(NightPlan p, NightPlan.Item it) {
        long t = it.startedMs > 0 ? it.startedMs : it.startMs;
        String state = it.state == NightPlan.State.RUNNING ? " (running)" : it.state == NightPlan.State.DONE ? " ✓" : "";
        return (t > 0 ? Tonight.clock(t, p.zone) + " · " : "") + it.what() + state;
    }

    /** "Night of Thursday 22 October". */
    private static String nightWords(String night) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            Date d = in.parse(night);
            return "Night of " + new SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(d);
        } catch (ParseException e) {
            return "Night of " + night;
        }
    }

    private void savePlan(NightPlan p, Tonight t) {
        Plans.save(this, p);
        Plans.remindToArm(this, p, t, System.currentTimeMillis());
    }

    /** A new session for the editor: a 5-minute stack at full darkness, only if clear, or what was last added. */
    private NightPlan.Item defaultItem(NightPlan p, Tonight t) {
        NightPlan.Item it = new NightPlan.Item();
        it.trails = prefs.trails();
        it.durationSec = it.trails ? Math.max(20, prefs.durationMin()) * 60 : prefs.durationMin() * 60;
        it.rule = NightPlan.Rule.DARK;
        if (!p.items.isEmpty()) {
            // after the last session: an hour later by the clock
            NightPlan.Item last = p.items.get(p.items.size() - 1);
            long end = last.endMs > 0 ? last.endMs : last.startMs + last.durationSec * 1000L;
            if (last.startMs > 0) {
                it.rule = NightPlan.Rule.CLOCK;
                it.clockMs = (end + 3600_000L) / 600_000L * 600_000L;
            }
        }
        if (it.clockMs == 0) {
            long dusk = t != null && t.duskMs > 0 ? t.duskMs : p.clockOnNight(22, 0);
            it.clockMs = (dusk + 599_999L) / 600_000L * 600_000L;
        }
        it.endMs = 0;
        if (t != null && t.darkNow) {
            // planned when it's dark already: full darkness (or an hour after the last session) may have gone by, and
            // "Add to the plan" would only say that time has passed. The first ten-minute mark at least five minutes
            // away instead, by the clock, if the session still ends before dawn
            long now = System.currentTimeMillis();
            long soonest = (now + 5 * 60_000L + 599_999L) / 600_000L * 600_000L;
            long start = p.previewStart(it, t);
            if (start > 0 && start < soonest && (t.dawnMs == 0 || soonest + it.durationSec * 1000L <= t.dawnMs)) {
                it.rule = NightPlan.Rule.CLOCK;
                it.clockMs = soonest;
            }
        }
        return it;
    }

    /** One session's settings: what, when it starts, how long, and whether it waits for a clear sky. */
    private void showEditor() {
        final NightPlan p = editPlan;
        final NightPlan.Item it = editItem;
        if (p == null || it == null) {
            openPage(PAGE_PLAN);
            return;
        }
        final Locator.Place place = Locator.best(this, prefs);
        final Tonight t = tonight(place);
        final TimeZone zone = TimeZone.getDefault();
        LinearLayout col = pageColumn("Tonight's plan");
        col.addView(text("Add a session", 26, RED, true));
        final TextView preview = text("", 15, RED, false);

        // what
        col.addView(label("Mode"), gap(18));
        final Button deep = chip("Deep sky", !it.trails);
        final Button trails = chip("Star trails", it.trails);
        LinearLayout mr = row();
        mr.addView(deep, weight());
        mr.addView(trails, weight());
        col.addView(mr, gap(6));

        // when
        col.addView(label("Starts"), gap(18));
        final NightPlan.Rule[] rules = {NightPlan.Rule.DARK, NightPlan.Rule.MOONSET, NightPlan.Rule.BEST, NightPlan.Rule.CLOCK};
        final String[] ruleNames = {"Full darkness", "Moonset", "Best window", "A set time"};
        final Button[] ruleChips = new Button[rules.length];
        LinearLayout r1 = row(), r2 = row();
        for (int k = 0; k < rules.length; k++) {
            Button b = chip(ruleNames[k], it.rule == rules[k]);
            b.setTextSize(15);
            ruleChips[k] = b;
            (k < 2 ? r1 : r2).addView(b, weight());
        }
        col.addView(r1, gap(6));
        col.addView(r2, gap(6));
        final LinearLayout offsetRow = row();
        final int[] offsets = {0, 30, 60, 120};
        final String[] offsetNames = {"On time", "+30 min", "+1 h", "+2 h"};
        final Button[] offsetChips = new Button[offsets.length];
        for (int k = 0; k < offsets.length; k++) {
            Button b = chip(offsetNames[k], it.offsetMin == offsets[k]);
            b.setTextSize(14);
            offsetChips[k] = b;
            offsetRow.addView(b, weight());
        }
        col.addView(offsetRow, gap(6));
        final TextView clockText = text("", 22, RED, true);
        clockText.setGravity(Gravity.CENTER);
        final LinearLayout clockRow = timeStepper(clockText, new long[]{-3600_000L, -600_000L, 600_000L, 3600_000L});
        col.addView(clockRow, gap(6));

        // how long
        col.addView(label("How long"), gap(18));
        final int[] deepMin = {1, 3, 5, 10, 20, 30, 60};
        final int[] trailMin = {10, 20, 30, 60, 120, -1};
        final LinearLayout lenBox = new LinearLayout(this);
        lenBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(lenBox, gap(6));
        final TextView endText = text("", 22, RED, true);
        endText.setGravity(Gravity.CENTER);
        final LinearLayout endRow = timeStepper(endText, new long[]{-3600_000L, -600_000L, 600_000L, 3600_000L});
        col.addView(endRow, gap(6));

        // only if clear
        final CheckBox clear = check("Only if the sky is clear: a test frame counts the stars first, and if there are under a third "
                + "of what a clear sky shows here, it tries again every 10 minutes", it.onlyIfClear);
        col.addView(clear, gap(16));
        final LinearLayout waitRow = row();
        final int[] waits = {60, 120, 180, -1};
        final String[] waitNames = {"1 h", "2 h", "3 h", "Till dawn"};
        final Button[] waitChips = new Button[waits.length];
        for (int k = 0; k < waits.length; k++) {
            Button b = chip(waitNames[k], (it.waitMin == 0 ? 120 : it.waitMin) == waits[k]);
            b.setTextSize(14);
            waitChips[k] = b;
            waitRow.addView(b, weight());
        }
        final TextView waitLabel = text("Keep trying for", 14, RED, false);
        col.addView(waitLabel, gap(4));
        col.addView(waitRow, gap(4));

        col.addView(preview, gap(18));

        // keeps the controls in step with the item
        final Runnable update = new Runnable() {
            @Override
            public void run() {
                styleChip(deep, !it.trails);
                styleChip(trails, it.trails);
                for (int k = 0; k < rules.length; k++) styleChip(ruleChips[k], it.rule == rules[k]);
                for (int k = 0; k < offsets.length; k++) styleChip(offsetChips[k], it.offsetMin == offsets[k]);
                offsetRow.setVisibility(it.rule == NightPlan.Rule.CLOCK ? View.GONE : View.VISIBLE);
                clockRow.setVisibility(it.rule == NightPlan.Rule.CLOCK ? View.VISIBLE : View.GONE);
                clockText.setText(Tonight.clock(it.clockMs, zone));
                endRow.setVisibility(it.trails && it.endMs > 0 ? View.VISIBLE : View.GONE);
                if (it.endMs > 0) endText.setText("until " + Tonight.clock(it.endMs, zone));
                for (int k = 0; k < waits.length; k++) styleChip(waitChips[k], (it.waitMin == 0 ? 120 : it.waitMin) == waits[k]);
                waitRow.setVisibility(it.onlyIfClear ? View.VISIBLE : View.GONE);
                waitLabel.setVisibility(it.onlyIfClear ? View.VISIBLE : View.GONE);
                preview.setText(p.preview(it, t));
            }
        };
        final Runnable[] fillLengths = new Runnable[1];
        fillLengths[0] = new Runnable() {
            @Override
            public void run() {
                lenBox.removeAllViews();
                final int[] mins = it.trails ? trailMin : deepMin;
                final Button[] bs = new Button[mins.length];
                LinearLayout row = row(), row2 = null;
                for (int k = 0; k < mins.length; k++) {
                    final int m = mins[k];
                    boolean on = m < 0 ? it.endMs > 0 : it.endMs == 0 && it.durationSec == m * 60;
                    Button b = chip(m < 0 ? "Until…" : m >= 60 ? (m / 60) + " h" : m + "m", on);
                    b.setTextSize(14);
                    bs[k] = b;
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (m < 0) {
                                if (it.endMs == 0) it.endMs = p.clockOnNight(1, 0);
                            } else {
                                it.endMs = 0;
                                it.durationSec = m * 60;
                            }
                            fillLengths[0].run();
                            update.run();
                        }
                    });
                    if (k >= 4 && row2 == null) {
                        row2 = row();
                    }
                    (row2 != null ? row2 : row).addView(b, weight());
                }
                lenBox.addView(row);
                if (row2 != null) lenBox.addView(row2, gap(6));
            }
        };
        fillLengths[0].run();

        deep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                it.trails = false;
                it.endMs = 0;
                if (it.durationSec > 3600) it.durationSec = 300;
                fillLengths[0].run();
                update.run();
            }
        });
        trails.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                it.trails = true;
                if (it.durationSec < 600) it.durationSec = 1800;
                fillLengths[0].run();
                update.run();
            }
        });
        for (int k = 0; k < rules.length; k++) {
            final NightPlan.Rule rule = rules[k];
            ruleChips[k].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (rule == NightPlan.Rule.CLOCK && it.rule != NightPlan.Rule.CLOCK) {
                        long s = p.previewStart(it, t);
                        if (s > 0) it.clockMs = (s + 599_999L) / 600_000L * 600_000L;
                    }
                    it.rule = rule;
                    update.run();
                }
            });
        }
        for (int k = 0; k < offsets.length; k++) {
            final int o = offsets[k];
            offsetChips[k].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    it.offsetMin = o;
                    update.run();
                }
            });
        }
        clockText.setTag(new TimeTarget() {
            @Override
            public void shift(long ms) {
                it.clockMs = clampToNight(p, it.clockMs + ms);
                update.run();
            }
        });
        endText.setTag(new TimeTarget() {
            @Override
            public void shift(long ms) {
                it.endMs = clampToNight(p, it.endMs + ms);
                update.run();
            }
        });
        clear.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                it.onlyIfClear = on;
                update.run();
            }
        });
        for (int k = 0; k < waits.length; k++) {
            final int w = waits[k];
            waitChips[k].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    it.waitMin = w;
                    update.run();
                }
            });
        }
        update.run();

        LinearLayout br = row();
        Button add = button("Add to the plan", true);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                long start = p.previewStart(it, t);
                if (start == 0) {
                    toastish(p.preview(it, t));
                    return;
                }
                if (start < now - 5 * 60_000L && !(it.endMs > now)) {
                    toastish("That time has passed tonight: choose A set time to start later");
                    return;
                }
                p.add(it);
                p.resolve(t, now);
                savePlan(p, t);
                editItem = null;
                openPage(PAGE_PLAN);
            }
        });
        Button cancel = button("Cancel", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editItem = null;
                openPage(PAGE_PLAN);
            }
        });
        br.addView(add, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        br.addView(cancel, weight());
        col.addView(br, gap(18));
    }

    /** Moves a clock time by a step; the buttons find what to move through the label's tag. */
    private interface TimeTarget {
        void shift(long ms);
    }

    /** [-1 h] [-10] time [+10] [+1 h]: steps a time shown in {@code label} (its tag says what to change). */
    private LinearLayout timeStepper(final TextView label, long[] steps) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        String[] names = {"−1 h", "−10", "+10", "+1 h"};
        for (int k = 0; k < steps.length; k++) {
            final long st = steps[k];
            Button b = chip(names[k], false);
            b.setTextSize(14);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Object tg = label.getTag();
                    if (tg instanceof TimeTarget) ((TimeTarget) tg).shift(st);
                }
            });
            if (k == 2) r.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.2f));
            r.addView(b, weight());
        }
        return r;
    }

    /** Keeps a time within the plan's night (noon to noon). */
    private static long clampToNight(NightPlan p, long ms) {
        long from = p.clockOnNight(12, 0), to = p.clockOnNight(11, 50);
        return Math.max(from, Math.min(to, ms));
    }

    /** Arms the saved plan: the camera service starts now, while the app is on screen, and waits for the alarms. */
    private void armPlan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingArm = true;
            askedNotifications = true;
            prefs.setAskedLocation();
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 6);
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !askedNotifications) {
            // the plan's notification, the re-arm reminder and the morning summary
            askedNotifications = true;
            pendingArm = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 6);
            return;
        }
        long now = System.currentTimeMillis();
        NightPlan p = Plans.load(this);
        if (p == null || p.items.isEmpty()) {
            toastish("Add a session first");
            return;
        }
        // what would happen: refuse a plan where nothing can start
        Tonight t = tonight(Locator.best(this, prefs));
        NightPlan test = NightPlan.fromJson(p.toJson());
        test.armed = false;
        for (NightPlan.Item it : test.items) if (it.state == NightPlan.State.RUNNING) it.state = NightPlan.State.FAILED;
        test.resolve(t, now);
        if (test.next(now) == null) {
            StringBuilder why = new StringBuilder("Nothing in the plan can start tonight:\n");
            for (NightPlan.Item it : test.items) if (!it.outcome.isEmpty()) why.append("\n• ").append(it.what()).append(": ").append(it.outcome);
            new AlertDialog.Builder(this).setMessage(why.toString()).setPositiveButton("OK", null).show();
            return;
        }
        startForegroundService(new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_ARM_PLAN));
        editPlan = null;
        page = PAGE_PLAN;
        showHome();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (!prefs.askedBatteryExemption() && pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
            prefs.setAskedBatteryExemption();
            new AlertDialog.Builder(this).setTitle("Let the plan run at night")
                    .setMessage("The plan is armed. It opens the camera by itself, hours from now, while the phone sleeps, and "
                            + "Android may hold that back to save battery. Let Night Sky run in the background? It uses the "
                            + "battery only during the sessions. (You can change this later in Settings > Apps > Night Sky > "
                            + "Battery.)")
                    .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            try {
                                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                        .setData(Uri.parse("package:" + getPackageName())));
                            } catch (RuntimeException e) {
                                toastish("Open Settings > Apps > Night Sky > Battery and choose Unrestricted");
                            }
                        }
                    }).setNegativeButton("Not now", null).show();
        }
    }

    /** Last night's summary: every session's picture, how it went, its report, and Repeat tomorrow. */
    private void showSummary() {
        final NightPlan p = summaryPlan != null ? summaryPlan : nightToSummarise(Plans.load(this));
        if (p == null) {
            openPage(PAGE_HOME);
            return;
        }
        summaryPlan = p;
        Plans.cancelNotification(this, Plans.NOTIF_MORNING);
        LinearLayout col = pageColumn("Home");
        col.addView(text(p.summaryTitle(), 24, RED, true));
        col.addView(text(nightWords(p.night), 14, RED_DIM, false), gap(4));
        for (final NightPlan.Item it : p.items) {
            if (it.state == NightPlan.State.CANCELLED && it.tries == 0) continue;
            LinearLayout c = card();
            Bitmap b = Plans.thumb(this, it.thumb);
            if (b != null) {
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(b);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                c.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(170)));
            }
            c.addView(text(itemTitle(p, it), 16, RED, true), gap(b != null ? 8 : 0));
            c.addView(text(it.outcome.isEmpty() ? it.state.name().toLowerCase(Locale.US) : it.outcome, 14, RED_DIM, false), gap(3));
            LinearLayout r = row();
            final ReportCard rc = it.session.isEmpty() ? null : savedReport(it.session);
            if (rc != null) {
                Button rb = button("Report", false);
                rb.setTextSize(14);
                rb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showReport(rc, null, null, it.session);
                    }
                });
                r.addView(rb, weight());
            }
            if (!it.photo.isEmpty()) {
                Button ob = button("Photo", false);
                ob.setTextSize(14);
                ob.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        view(Uri.parse(it.photo));
                    }
                });
                r.addView(ob, weight());
            }
            if (it.state == NightPlan.State.DONE) {
                final Button rep = button("Repeat tomorrow", false);
                rep.setTextSize(14);
                rep.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (addRepeat(it, p.night)) {
                            rep.setEnabled(false);
                            rep.setText("Added ✓");
                        }
                    }
                });
                r.addView(rep, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f));
            }
            if (r.getChildCount() > 0) c.addView(r, gap(8));
            col.addView(c, gap(10));
        }
        if (!p.log.isEmpty()) {
            col.addView(label("What happened, step by step"), gap(22));
            for (String l : p.log) col.addView(text(l, 12, RED_DIM, false), gap(2));
        }
        Button done = button("Done", true);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                markSummaryDone(p);
                summaryPlan = null;
                openPage(PAGE_HOME);
            }
        });
        col.addView(done, gap(20));
    }

    /** A session's saved report (null if it has none). */
    private ReportCard savedReport(String session) {
        try {
            String json = new com.brandon.nightsky.processing.SessionStore(new File(SessionController.sessionsRoot(this), session))
                    .readText("report.json");
            return json == null || json.isEmpty() ? null : ReportCard.fromJson(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void markSummaryDone(NightPlan p) {
        NightPlan cur = Plans.load(this);
        if (cur != null && cur.night.equals(p.night) && cur.createdMs == p.createdMs) {
            cur.summaryDone = true;
            Plans.save(this, cur);
        } else {
            Plans.archivedSummaryDone(this);
        }
        p.summaryDone = true;
        Plans.cancelNotification(this, Plans.NOTIF_MORNING);
    }

    /**
     * Puts the same session on the next night's plan, a sidereal day later per night (the same stars overhead).
     * Returns false if it couldn't (that night's plan is armed).
     */
    private boolean addRepeat(NightPlan.Item done, String doneNight) {
        long now = System.currentTimeMillis();
        Locator.Place place = Locator.best(this, prefs);
        Tonight t = tonight(place);
        String target = NightPlan.nightAfter(doneNight);
        String planning = Plans.planningNight(now, t, TimeZone.getDefault());
        if (target.compareTo(planning) < 0) target = planning;
        NightPlan cur = Plans.load(this);
        if (cur != null && cur.armed && !cur.finished()) {
            toastish("A plan is armed: cancel it before changing the plans");
            return false;
        }
        NightPlan.Item r = NightPlan.repeatAfter(done, NightPlan.nightsBetween(doneNight, target));
        NightPlan p = Plans.forNight(this, target, place, now);
        if (p.items.isEmpty()) {
            p.sounds = prefs.planSounds();
            p.minBatteryPct = prefs.planMinBattery();
        }
        p.add(r);
        p.resolve(target.equals(planning) ? t : null, now);
        savePlan(p, target.equals(planning) ? t : null);
        editPlan = null;
        toastish("On " + (target.equals(planning) ? "tonight's" : "tomorrow night's") + " plan: " + r.what() + " at "
                + Tonight.clock(r.clockMs, TimeZone.getDefault()) + ". Arm it in the evening.");
        return true;
    }

    // ------------------------------------------------------------------------------------------------
    // Session screens
    // ------------------------------------------------------------------------------------------------

    private void showArming() {
        clearRefs();
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        sv.addView(col);
        root.addView(sv, match());
        headline = text("", 30, RED, true);
        headline.setGravity(Gravity.CENTER);
        detail = text("", 16, RED_DIM, false);
        detail.setGravity(Gravity.CENTER);
        checks = text("", 15, RED, false);
        checks.setVisibility(View.GONE);
        checks.setLineSpacing(dp(3), 1f);
        siteView = text("", 15, RED_DIM, true);
        siteView.setGravity(Gravity.CENTER);
        siteView.setVisibility(View.GONE);
        col.addView(spacer(), new LinearLayout.LayoutParams(1, 0, 1f));
        col.addView(siteView);
        col.addView(headline, gap(6));
        col.addView(detail, gap(14));
        col.addView(checks, gap(16));
        col.addView(spacer(), new LinearLayout.LayoutParams(1, 0, 1f));
        viewerBox = new LinearLayout(this);
        viewerBox.setOrientation(LinearLayout.VERTICAL);
        viewerCompact = false;
        viewerStoppable = false;
        col.addView(viewerBox, gap(12));
        refreshViewer(true);
        boolean scheduled = service != null && service.controller().status().scheduled;
        Button cancel = button(scheduled ? "Skip this session (the plan goes on)" : "Cancel", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) service.controller().cancel();
            }
        });
        col.addView(cancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showCapturing() {
        clearRefs();
        root.removeAllViews();
        LinearLayout col = column();
        root.addView(col, match());
        headline = text("", 24, RED, true);
        detail = text("", 15, RED_DIM, false);
        bar = progress();
        live = new ImageView(this);
        live.setScaleType(ImageView.ScaleType.FIT_CENTER);
        live.setBackgroundColor(BG);
        col.addView(headline);
        col.addView(detail, gap(6));
        col.addView(bar, gap(10));
        col.addView(live, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        boolean rehearsal = service != null && service.controller().status().rehearsal;
        col.addView(text(rehearsal ? "Live view of the stack so far: the night drawn into the camera's frames. Leave the phone lying "
                + "screen-up; lifting it pauses the capture, as it would on a night." : "Live view of the stack so far. Leave the phone "
                + "face-down; lifting it pauses the capture.", 13, RED_DIM, false), gap(8));
        viewerBox = new LinearLayout(this);
        viewerBox.setOrientation(LinearLayout.VERTICAL);
        viewerCompact = true;
        viewerStoppable = false;
        col.addView(viewerBox, gap(4));
        refreshViewer(true);
        LinearLayout row = row();
        Button stop = button("Hold to stop and develop", true);
        stop.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (service != null) service.controller().finishNow();
                return true;
            }
        });
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toastish("Hold the button to stop");
            }
        });
        Button discard = button("Discard", false);
        discard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirm("Throw this session away?", new Runnable() {
                    @Override
                    public void run() {
                        if (service != null) service.controller().cancel();
                    }
                });
            }
        });
        row.addView(stop, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        row.addView(discard, weight());
        col.addView(row, gap(10));
    }

    private void showDeveloping(SessionController.Status s) {
        clearRefs();
        root.removeAllViews();
        LinearLayout col = column();
        root.addView(col, match());
        headline = text("Developing", 24, RED, true);
        detail = text("", 15, RED_DIM, false);
        bar = progress();
        live = new ImageView(this);
        live.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(headline);
        col.addView(detail, gap(6));
        col.addView(bar, gap(10));
        col.addView(live, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        devNote = text("", 13, RED_DIM, false);
        col.addView(devNote, gap(8));
        devCancel = button("Cancel", false);
        devCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) service.controller().cancel();
            }
        });
        col.addView(devCancel, gap(10));
        styleDeveloping(s);
    }

    /** The developing screen's note and cancel button for what's running: developing, merging, an edit, a save. */
    private void styleDeveloping(SessionController.Status s) {
        String hl = s != null ? s.headline : "";
        boolean edit = hl.startsWith("Stacking the edit"), merge = hl.startsWith("Merging"), again = hl.startsWith("Making it again");
        boolean quick = hl.equals("Saving") || hl.equals("Opening");
        // the photo's video (1.8) takes a while: it can be left out, and the photo is saved without it
        boolean video = quick && s != null && s.detail.startsWith("Making the photo's video");
        String note = edit ? "The photo you edited stays as it was: the edit is saved as a new render. This takes a minute or two."
                : again ? "Its stacked picture was deleted to make room, so it's stacked again from the frames as its recipe says. This "
                + "takes a minute or two."
                : merge ? "This takes a few minutes. The sessions stay as they were." : quick ? ""
                : "You can pick the phone up now. This takes a minute or two.";
        devNote.setText(note);
        devNote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
        devCancel.setText(video ? "Skip the video (the photo is saved without it)" : edit ? "Cancel (the photo stays as it was)"
                : merge || again ? "Cancel" : "Cancel (keeps the frames)");
        devCancel.setVisibility(quick && !video ? View.GONE : View.VISIBLE);
    }

    private void showResult(final SessionController.Status s) {
        clearRefs();
        root.removeAllViews();
        LinearLayout col = column();
        col.setPadding(dp(8), dp(8), dp(8), dp(12));
        root.addView(col, match());
        zoom = new ZoomImageView(this);
        zoom.setBackgroundColor(BG);
        col.addView(zoom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // the photo as its HDR file shows it (2.0): its stars brighter than white, where the screen can
        HdrScreen.window(this, prefs.hdrPhotos());
        headline = text("", 18, RED, true);
        detail = text("", 13, RED_DIM, false);
        col.addView(headline, gap(8));
        col.addView(detail, gap(2));
        final SessionController.Result r = s.result;
        if (r != null && r.rehearsal != null) {
            // a rehearsal (2.1): its check stands for the report card, which opens from it
            final RehearsalCheck rc = r.rehearsal;
            RehearsalCheck.Item first = null;
            for (RehearsalCheck.Item it : rc.items) {
                if (it.level == RehearsalCheck.Level.FAIL) {
                    first = it;
                    break;
                }
                if (first == null && it.level == RehearsalCheck.Level.NOTE) first = it;
            }
            int more = rc.failed + rc.notes - 1;
            LinearLayout link = card();
            link.setPadding(dp(12), dp(8), dp(12), dp(8));
            link.addView(text(rc.headline, 14, RED, false));
            link.addView(text(first == null ? "Every step went as it would on a clear night \u203a"
                    : (first.level == RehearsalCheck.Level.FAIL ? "Failed: " : "To look at: ") + first.title.toLowerCase(Locale.US)
                    + (more > 0 ? " and more" : "") + " \u203a", 13, RED_DIM, true));
            link.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showRehearsalCheck(rc, r);
                }
            });
            col.addView(link, gap(6));
        } else if (r != null && r.report != null) {
            final ReportCard rc = r.report;
            LinearLayout link = card();
            link.setPadding(dp(12), dp(8), dp(12), dp(8));
            link.addView(text(rc.headline, 14, RED, false));
            link.addView(text(rc.problems.isEmpty() ? "Session report \u203a" : "Session report: " + rc.problems.get(0).title.toLowerCase(Locale.US)
                    + (rc.problems.size() > 1 ? " and more" : "") + " \u203a", 13, RED_DIM, true));
            link.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showReport(rc, r.merge, r.log, r.session);
                }
            });
            col.addView(link, gap(6));
        } else if (r != null && r.merge != null) {
            // nights merged (G1): their total and coverage map stand for the report card
            final MergeProcessor.Result mr = r.merge;
            LinearLayout link = card();
            link.setPadding(dp(12), dp(8), dp(12), dp(8));
            link.addView(text(mr.total, 14, RED, false));
            link.addView(text("The nights and where they overlap \u203a", 13, RED_DIM, true));
            link.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showMergeInfo(mr);
                }
            });
            col.addView(link, gap(6));
        }
        if (r != null && (!r.tracks.isEmpty() || r.canLabel)) {
            // satellites' tracks and the sky's names over the picture, and a full-size copy with them
            LinearLayout tg = row();
            if (!r.tracks.isEmpty()) {
                final Button tb = chip("Satellites", prefs.showTracks());
                tb.setTextSize(14);
                tb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean on = !prefs.showTracks();
                        prefs.setShowTracks(on);
                        styleChip(tb, on);
                        if (service != null) service.controller().redraw();
                    }
                });
                tg.addView(tb, weight());
            }
            if (r.canLabel) {
                final Button lb = chip("Names", prefs.showLabels());
                lb.setTextSize(14);
                lb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean on = !prefs.showLabels();
                        prefs.setShowLabels(on);
                        styleChip(lb, on);
                        if (service != null) service.controller().redraw();
                    }
                });
                tg.addView(lb, weight());
            }
            Button copy = button(r.labelled != null ? "Saved \u2713" : "Save this copy", false);
            copy.setTextSize(14);
            copy.setPadding(dp(6), dp(8), dp(6), dp(8));
            copy.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (service == null) return;
                    if (!(prefs.showTracks() && !r.tracks.isEmpty()) && !(prefs.showLabels() && r.canLabel)) {
                        toastish("Turn on Satellites or Names first");
                        return;
                    }
                    service.controller().saveLabelled();
                }
            });
            tg.addView(copy, weight());
            col.addView(tg, gap(6));
        }
        shownBrightness = r != null ? r.brightness : prefs.brightness();
        final TextView bl = text("Brightness " + Math.round(shownBrightness * 100) + "%  ·  pinch to zoom", 13, RED_DIM, false);
        resultBrightness = seek(Math.round(shownBrightness * 100));
        resultBrightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int v, boolean user) {
                if (!user || service == null) return;
                bl.setText("Brightness " + v + "%  ·  pinch to zoom");
                service.controller().adjust(v / 100f);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                prefs.setBrightness(sb.getProgress() / 100f);
            }
        });
        col.addView(resultBrightness, gap(6));
        col.addView(bl);
        LinearLayout row1 = row();
        saveVersion = button("Save this brightness", true);
        saveVersion.setEnabled(false);
        saveVersion.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service == null || resultBrightness == null) return;
                float b = resultBrightness.getProgress() / 100f;
                shownBrightness = b;
                saveVersion.setEnabled(false);
                service.controller().saveVersion(b);
            }
        });
        Button share = button("Share", false);
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SessionController.Result rr = service != null ? service.controller().status().result : r;
                if (rr == null || rr.jpeg == null) return;
                Intent i = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, rr.jpeg)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Share photo"));
            }
        });
        row1.addView(saveVersion, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        row1.addView(share, weight());
        col.addView(row1, gap(8));
        LinearLayout row2 = row();
        Button open = button("Open in Photos", false);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SessionController.Result rr = service != null ? service.controller().status().result : r;
                if (rr != null && rr.jpeg != null) view(rr.jpeg);
            }
        });
        // a photo opened or merged on the sessions page goes back there; a new one goes to the start screen
        final boolean fromLibrary = r != null && (r.endedMs <= 0 || (r.merge != null && !r.merge.added));
        Button again = button(fromLibrary ? "Sessions" : "New photo", false);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (fromLibrary) page = PAGE_SESSIONS;
                else if (page == PAGE_SESSIONS || page == PAGE_MERGE) page = PAGE_HOME;
                if (service != null) service.controller().clearResult();
            }
        });
        row2.addView(open, weight());
        row2.addView(again, weight());
        col.addView(row2, gap(6));
        if (r != null && r.meteors != null) addMeteors(col, r);
        if (r != null && DemonStarActivity.offered(this, r.session)) col.addView(DemonStarActivity.resultCard(this, r.session, RED, RED_DIM), gap(12)); // 3.11 Demon Star
        if (r != null && CometWatch.offered(this, r.session)) col.addView(CometWatch.resultCard(this, r.session, RED, RED_DIM), gap(12)); // 3.12 Comet
        if (r != null && r.replay != null) addReplay(col, r);
        if (r != null && (!r.zooms.isEmpty() || !r.zoomWords.isEmpty())) addDeepZoom(col, r);
        if (r != null && r.songFrom != null && !r.trails) addXRay(col, r);
        if (r != null && r.cosmicHits >= 0) addCosmic(col, r);
        if (r != null && r.address != null) addAddress(col, r);
        if (r != null && r.postcard != null) addPostcard(col, r);
        if (r != null && r.songFrom != null && !r.trails) addNetwork(col, r);
        if (r != null && r.earth != null) addEarthTurn(col, r);
        final boolean canLapse = r != null && service != null && service.controller().canTimeLapse();
        if (r != null && r.lapse != null) addTimeLapse(col, r, canLapse);
        if (r != null && r.song != null && !r.trails) addSong(col, r);
        // the rest, smaller: the video, editing, minutes added, tomorrow night, other nights, the cloud blur, the sessions
        List<Button> more = new ArrayList<Button>();
        if (r != null && r.lapse == null && canLapse) {
            // any night whose frames are kept can be made into a time lapse (2.5), in the look last chosen
            Button lb = smallButton("Make a time lapse", false);
            lb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    makeTimeLapse(TimeLapse.Style.parse(prefs.lapseStyle()));
                }
            });
            more.add(lb);
        }
        if (r != null && r.video != null) {
            // the photo's video (1.8), played where the photo is
            final File vf = r.video;
            Button pb = smallButton("Play its video", false);
            pb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playVideo(vf);
                }
            });
            more.add(pb);
        }
        if (r != null && r.recipe != null) {
            final Button eb = smallButton("Edit", false);
            eb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openEdit(eb);
                }
            });
            more.add(eb);
            if (r.recipe.renderOutdated() || (r.recipe.stackOutdated() && r.merge == null
                    && SessionController.framesKept(new SessionStore(new File(SessionController.sessionsRoot(this), r.session))))) {
                // made by an older version: offered again with this one's processing (G3); where its stack can't be made
                // again (sessions stacked together, its frames deleted), a newer rendering only needs the stack
                Button nb = smallButton("New processing", false);
                nb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirm("Make this photo again with this version's processing? It's saved as a new render; this one stays.",
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        if (service == null || r.recipe == null) return;
                                        Recipe e = r.recipe.edit();
                                        e.renew();
                                        service.controller().saveEdit(e, null);
                                    }
                                });
                    }
                });
                more.add(nb);
            }
        }
        if (r != null && r.startedMs > 0 && r.endedMs > 0 && !s.scheduled && !fromLibrary && !r.fromRehearsal) {
            // the same stars at the same height tomorrow night: 3 min 56 s earlier by the clock
            final Button rep = smallButton("Repeat tomorrow", false);
            rep.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    NightPlan.Item done = NightPlan.ofSession(r.trails, r.startedMs, r.durationSec, r.session);
                    if (addRepeat(done, NightPlan.nightOf(r.startedMs, TimeZone.getDefault()))) {
                        rep.setEnabled(false);
                        rep.setText("On tomorrow's plan ✓");
                    }
                }
            });
            more.add(rep);
        }
        if (r != null && r.blend != null) {
            // the cloud-blur version (C7), saved beside the photo
            Button bl2 = smallButton("Cloud-blur version", false);
            bl2.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    view(r.blend);
                }
            });
            more.add(bl2);
        }
        addMoreRow(col, r, fromLibrary, more);
        String where = "Saved in Pictures/NightSky (" + (r != null && r.motion ? "JPEG with its video inside" : "JPEG")
                + (r != null && r.dng != null ? " and DNG" : "")
                + (r != null && r.jpegFactor > 1 ? ", half size" : "")
                + (r != null && r.blend != null ? ", the cloud-blur version" : "")
                + (r != null && r.labelled != null ? ", and a copy with names)" : ")");
        col.addView(text(where, 12, RED_DIM, false), gap(4));
        viewerBox = new LinearLayout(this);
        viewerBox.setOrientation(LinearLayout.VERTICAL);
        viewerCompact = true;
        viewerStoppable = true;
        col.addView(viewerBox, gap(2));
        refreshViewer(true);
    }

    // ------------------------------------------------------------------------------------------------
    // Edit screen (G3): how it's rendered, cropped and turned, which frames go in, the reference frame, frames
    // lined up by hand and the foreground; saved as a new render, nothing written over
    // ------------------------------------------------------------------------------------------------

    private static final String TAB_LOOK = "Look", TAB_CROP = "Crop", TAB_FRAMES = "Frames", TAB_GROUND = "Ground", TAB_RENDERS = "Renders";

    /** The edit screen's state while it's open. */
    private static final class EditState {
        SessionController.EditInfo info;
        /** The edit as it stands (its frames come from the trim and {@link #leftOut}). */
        Recipe r;
        /** The time trim (positions in the frames) and the frames (units) left out by hand. */
        int from, to;
        final TreeSet<Integer> leftOut = new TreeSet<Integer>();
        /** The frame touched in the strip (a position; -1 for none). */
        int picked = -1;
        /** The foreground painting (null when the stack can't change), and its cells over the picture (a pixel each). */
        EdgeMask painting;
        Bitmap cells;
        /** The painting before each stroke or clearing, newest last, for Undo; and the stroke's own, until it paints. */
        final ArrayList<EdgeMask> undo = new ArrayList<EdgeMask>();
        EdgeMask strokeBefore;
        boolean strokeKept;
        /** What one finger does on the Ground tab: paints ground, sky, rubs out ({@link EdgeMask} values), or -1 moves. */
        int brush = -1;
        int brushDp = 36;
        /** The photo as it was, for Compare, and whether it's shown now. */
        Bitmap before;
        boolean comparing;
        /** Saved: the photo isn't put back as it was when the screen closes. */
        boolean saved;
        String tab = TAB_LOOK;
        FrameLayout ov;
        LinearLayout tabBox;
        TextView hint;
        /** Lining a frame up by hand, over the edit screen (null when not shown). */
        View tapView;
        /** The Ground tab's Undo (null when another tab is shown). */
        Button undoButton;
    }

    /** Reads what editing the photo needs (the session's frames and foreground), then opens the edit screen. */
    private void openEdit(final Button b) {
        if (service == null || reportOverlay != null) return;
        final Bitmap before = service.controller().preview();
        b.setEnabled(false);
        b.setText("Reading…");
        service.controller().editInfo(new SessionController.EditCallback() {
            @Override
            public void ready(SessionController.EditInfo in, String why) {
                b.setEnabled(true);
                b.setText("Edit");
                if (zoom == null || reportOverlay != null) return; // the result screen has gone
                if (in == null) {
                    toastish(why);
                    return;
                }
                showEdit(in, before);
            }
        });
    }

    private void showEdit(SessionController.EditInfo in, Bitmap before) {
        final EditState es = new EditState();
        es.info = in;
        es.r = in.recipe;
        es.before = before;
        int n = in.frames.length;
        es.from = 0;
        es.to = Math.max(0, n - 1);
        Recipe.Part b = es.r.base();
        if (n > 0 && b != null && b.include != null) {
            int first = -1, last = -1;
            for (int i = 0; i < n; i++) {
                if (!b.include.contains(in.frames[i].index)) continue;
                if (first < 0) first = i;
                last = i;
            }
            if (first >= 0) {
                es.from = first;
                es.to = last;
                for (int i = first; i <= last; i++) if (!b.include.contains(in.frames[i].index)) es.leftOut.add(in.frames[i].index);
            }
        }
        es.painting = in.painting != null ? in.painting.copy() : null;
        edit = es;

        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(BG);
        ov.setClickable(true);
        es.ov = ov;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(8), dp(8), dp(10));
        ov.addView(col, match());
        editZoom = new ZoomImageView(this);
        editZoom.setBackgroundColor(BG);
        col.addView(editZoom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.1f));
        Bitmap pv = service != null ? service.controller().preview() : null;
        if (pv != null) editZoom.show(pv, false);
        es.hint = text("", 13, RED_DIM, false);
        col.addView(es.hint, gap(4));
        LinearLayout tabs = row();
        final List<String> names = new ArrayList<String>();
        names.add(TAB_LOOK);
        names.add(TAB_CROP);
        if (in.noRestack.isEmpty() && n > 0) names.add(TAB_FRAMES);
        if (in.noRestack.isEmpty() && es.painting != null) names.add(TAB_GROUND);
        names.add(TAB_RENDERS);
        final List<Button> tabButtons = new ArrayList<Button>();
        for (final String t : names) {
            Button tb = chip(t, t.equals(es.tab));
            tb.setTextSize(13);
            tb.setMaxLines(1);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (t.equals(es.tab)) return;
                    es.tab = t;
                    for (int k = 0; k < names.size(); k++) styleChip(tabButtons.get(k), names.get(k).equals(t));
                    fillEditTab(es);
                }
            });
            tabButtons.add(tb);
            LinearLayout.LayoutParams lp = weight();
            lp.leftMargin = lp.rightMargin = dp(2);
            tabs.addView(tb, lp);
        }
        col.addView(tabs, gap(6));
        ScrollView sv = new ScrollView(this);
        es.tabBox = new LinearLayout(this);
        es.tabBox.setOrientation(LinearLayout.VERTICAL);
        es.tabBox.setPadding(dp(4), dp(4), dp(4), dp(8));
        sv.addView(es.tabBox);
        col.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout bar = row();
        Button cmp = button("Compare", false);
        cmp.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    // held down: the photo as it was
                    v.setPressed(true);
                    es.comparing = true;
                    if (es.before != null && editZoom != null) editZoom.show(es.before, true);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    es.comparing = false;
                    Bitmap now = service != null ? service.controller().preview() : null;
                    if (now != null && editZoom != null) editZoom.show(now, true);
                }
                return true;
            }
        });
        Button cancel = button("Cancel", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeReport();
            }
        });
        Button save = button("Save", true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveEditNow(es);
            }
        });
        bar.addView(cmp, weight());
        bar.addView(cancel, weight());
        bar.addView(save, weight());
        col.addView(bar, gap(6));
        openOverlay(ov);
        fillEditTab(es);
    }

    /** The tab's controls; the Ground tab shows the whole picture (neither cut nor turned) with the foreground over it. */
    private void fillEditTab(EditState es) {
        LinearLayout box = es.tabBox;
        box.removeAllViews();
        es.undoButton = null;
        boolean ground = TAB_GROUND.equals(es.tab);
        if (editZoom != null) {
            editZoom.setOverlay(ground ? groundOverlay(es) : null);
            editZoom.setPainter(ground && es.brush >= 0 ? painter(es) : null, dp(es.brushDp));
        }
        if (TAB_LOOK.equals(es.tab)) lookTab(es, box);
        else if (TAB_CROP.equals(es.tab)) cropTab(es, box);
        else if (TAB_FRAMES.equals(es.tab)) framesTab(es, box);
        else if (ground) groundTab(es, box);
        else rendersTab(es, box);
        editPreview(es);
    }

    /** The picture as the edit renders it (quick, from the small copy), and the hint under it. */
    private void editPreview(EditState es) {
        if (service != null) service.controller().previewEdit(editRecipe(es), TAB_GROUND.equals(es.tab));
        editHint(es);
    }

    private void editHint(EditState es) {
        if (es.hint == null) return;
        Recipe e = editRecipe(es);
        StringBuilder sb = new StringBuilder();
        if (TAB_FRAMES.equals(es.tab)) sb.append(framesIn(es)).append(" of ").append(es.info.frames.length).append(" frames go in. ");
        if (!e.sameStack(es.info.was)) {
            sb.append("Frame and ground changes are stacked when you save (a minute or two). ");
        }
        if (TAB_GROUND.equals(es.tab)) sb.append(es.brush >= 0 ? "One finger paints; two fingers zoom and move." : "Pick Ground or Sky to paint.");
        else sb.append("Hold Compare to see it as it was.");
        es.hint.setText(sb.toString());
    }

    /** The edit as it stands, as a recipe: the frames from the trim and those left out by hand, the painting's name. */
    private Recipe editRecipe(EditState es) {
        Recipe r = es.r.edit();
        ReportCard.Frame[] fr = es.info.frames;
        Recipe.Part b = r.base();
        if (fr.length > 0 && b != null) {
            if (es.from == 0 && es.to == fr.length - 1 && es.leftOut.isEmpty()) {
                b.include = null;
                b.includeNote = "";
            } else {
                TreeSet<Integer> inc = new TreeSet<Integer>();
                for (int i = es.from; i <= es.to; i++) if (!es.leftOut.contains(fr[i].index)) inc.add(fr[i].index);
                b.include = inc;
                b.includeNote = includeWords(es);
            }
        }
        if (es.painting != null) r.mask = es.painting.isBlank() ? "" : es.painting.name();
        return r;
    }

    /** "between 11:02 PM and 11:31 PM, 2 left out by hand" ("" for all the frames). */
    private static String includeWords(EditState es) {
        ReportCard.Frame[] fr = es.info.frames;
        StringBuilder sb = new StringBuilder();
        if (es.from > 0 || es.to < fr.length - 1) sb.append("between ").append(fr[es.from].time).append(" and ").append(fr[es.to].time);
        int hand = 0;
        for (int i = es.from; i <= es.to; i++) if (es.leftOut.contains(fr[i].index)) hand++;
        if (hand > 0) sb.append(sb.length() > 0 ? ", " : "").append(hand).append(" left out by hand");
        return sb.toString();
    }

    private static int framesIn(EditState es) {
        int n = 0;
        for (int i = es.from; i <= es.to && i < es.info.frames.length; i++) if (!es.leftOut.contains(es.info.frames[i].index)) n++;
        return n;
    }

    /**
     * The reference frame (unit) the edit lines up on: chosen by hand, else the one developing chose while the edit
     * keeps it (-1 if unknown, or left out: the stack then chooses another).
     */
    private static int refUnit(EditState es) {
        if (es.r.reference >= 0) return es.r.reference;
        int ru = es.info.referenceUnit;
        return ru >= 0 && keeps(es, ru) ? ru : -1;
    }

    /** Whether the edit keeps frame (unit) {@code unit}: inside the trim and not left out by hand. */
    private static boolean keeps(EditState es, int unit) {
        if (es.leftOut.contains(unit)) return false;
        ReportCard.Frame[] fr = es.info.frames;
        for (int i = es.from; i <= es.to && i < fr.length; i++) if (fr[i].index == unit) return true;
        return fr.length == 0;
    }

    private void saveEditNow(EditState es) {
        if (service == null) return;
        Recipe e = editRecipe(es);
        if (e.changes(es.info.was).isEmpty()) {
            toastish("Nothing has changed");
            return;
        }
        if (es.info.frames.length > 0 && framesIn(es) == 0) {
            toastish("Keep at least one frame");
            return;
        }
        es.saved = true;
        service.controller().saveEdit(e, es.painting);
        closeReport();
    }

    private interface Slider {
        String label(int v);

        void set(int v);
    }

    /** A setting's label and slider, 0 to {@code max}; moving it renders the picture again. */
    private void addSlider(final EditState es, LinearLayout box, int max, int value, final Slider s) {
        final TextView l = text(s.label(value), 14, RED, false);
        SeekBar sb = seek(0);
        sb.setMax(max);
        sb.setProgress(Math.max(0, Math.min(max, value)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                l.setText(s.label(v));
                s.set(v);
                editPreview(es);
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
            }
        });
        box.addView(l, gap(8));
        box.addView(sb);
    }

    /** "7", "6.5", "-0.3". */
    private static String num(float v) {
        float r = Math.round(v * 10) / 10f;
        return r == Math.round(r) ? Integer.toString(Math.round(r)) : String.format(Locale.US, "%.1f", r);
    }

    private void lookTab(final EditState es, LinearLayout box) {
        final Recipe r = es.r;
        addSlider(es, box, 18, Math.round((r.stretch - 1) * 2), new Slider() {
            @Override
            public String label(int v) {
                float st = 1 + v / 2f;
                return "Stretch " + num(st) + (st == 5f ? " (as developed)" : st < 5f ? " (gentler)" : " (stronger: more faint light)");
            }

            @Override
            public void set(int v) {
                r.stretch = 1 + v / 2f;
            }
        });
        addSlider(es, box, 40, Math.round(r.ev * 10) + 20, new Slider() {
            @Override
            public String label(int v) {
                float ev = (v - 20) / 10f;
                return "Exposure " + (ev > 0 ? "+" : "") + num(ev) + " EV" + (v == 20 ? " (as developed)" : "");
            }

            @Override
            public void set(int v) {
                r.ev = (v - 20) / 10f;
            }
        });
        addSlider(es, box, 20, Math.round(r.black * 20), new Slider() {
            @Override
            public String label(int v) {
                return "Black point " + 5 * v + "%" + (v == 0 ? " (as developed)" : ": the sky darker");
            }

            @Override
            public void set(int v) {
                r.black = v / 20f;
            }
        });
        addSlider(es, box, 40, Math.round(r.saturation * 20), new Slider() {
            @Override
            public String label(int v) {
                return "Colour " + 5 * v + "%" + (v == 20 ? " (as developed)" : "");
            }

            @Override
            public void set(int v) {
                r.saturation = v / 20f;
            }
        });
        addSlider(es, box, 40, Math.round(r.detail * 20), new Slider() {
            @Override
            public String label(int v) {
                return "Sky detail " + 5 * v + "%" + (v == 20 ? " (as developed)" : v == 0 ? ": none brought out" : "");
            }

            @Override
            public void set(int v) {
                r.detail = v / 20f;
            }
        });
        box.addView(text("Sky detail brings out the Milky Way's dark lanes and star clouds. The plain sky, the stars and the ground are "
                + "left as they are.", 12, RED_DIM, false), gap(2));
        if (!r.trails) {
            addSlider(es, box, 28, Math.round(r.sharp * 20), new Slider() {
                @Override
                public String label(int v) {
                    return "Star sharpness " + 5 * v + "%" + (v == 20 ? " (as developed)" : v == 0 ? ": as the lens drew them" : "");
                }

                @Override
                public void set(int v) {
                    r.sharp = v / 20f;
                }
            });
            box.addView(text("Star sharpness draws each star's light back in towards its middle, which undoes part of the blur of the "
                    + "lens and the air. The sky, the faintest stars and the ground are left as they are.", 12, RED_DIM, false), gap(2));
            addSlider(es, box, 40, Math.round(r.glow * 20), new Slider() {
                @Override
                public String label(int v) {
                    return "Star glow " + 5 * v + "%" + (v == 0 ? " (as developed: none)" : "");
                }

                @Override
                public void set(int v) {
                    r.glow = v / 20f;
                }
            });
            box.addView(text("Star glow gives the brightest stars a soft glow in their own colours, a bigger one the brighter the star, "
                    + "so the constellations stand out as your eye sees them.", 12, RED_DIM, false), gap(2));
        }
        addSlider(es, box, 100, Math.round(r.brightness * 100), new Slider() {
            @Override
            public String label(int v) {
                return "Sky brightness " + v + "%";
            }

            @Override
            public void set(int v) {
                r.brightness = v / 100f;
            }
        });
        box.addView(label("Look"), gap(12));
        LinearLayout looks = row();
        final String[][] ls = {{Recipe.LOOK_NATURAL, "Natural"}, {Recipe.LOOK_PUNCHY, "Punchy"}, {Recipe.LOOK_LINEAR, "Linear"}};
        final List<Button> lb = new ArrayList<Button>();
        for (final String[] l : ls) {
            Button c = chip(l[1], l[0].equals(r.look));
            c.setTextSize(14);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    r.look = l[0];
                    for (int k = 0; k < ls.length; k++) styleChip(lb.get(k), ls[k][0].equals(r.look));
                    editPreview(es);
                }
            });
            lb.add(c);
            looks.addView(c, weight());
        }
        box.addView(looks, gap(4));
        box.addView(text("Natural is the develop step's gentle curve. Punchy lifts the faint light with more contrast and colour. Linear is "
                + "the light as it fell, where bright stars clip.", 12, RED_DIM, false), gap(4));
        Button reset = smallButton("As developed", false);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.stretch = 5f;
                r.ev = 0f;
                r.black = 0f;
                r.saturation = 1f;
                r.detail = 1f;
                r.sharp = 1f;
                r.glow = 0f;
                r.look = Recipe.LOOK_NATURAL;
                List<Recipe> all = es.info.renders;
                r.brightness = all.isEmpty() ? 0.5f : all.get(0).brightness;
                fillEditTab(es);
            }
        });
        box.addView(reset, gap(10));
    }

    private void cropTab(final EditState es, LinearLayout box) {
        final Recipe r = es.r;
        box.addView(label("Crop"), gap(4));
        LinearLayout crops = row();
        final List<Button> cb = new ArrayList<Button>();
        for (final String c : Recipe.CROPS) {
            Button b = chip(Recipe.CROP_FULL.equals(c) ? "Full" : c, c.equals(r.crop));
            b.setTextSize(14);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    r.crop = c;
                    for (int k = 0; k < Recipe.CROPS.length; k++) styleChip(cb.get(k), Recipe.CROPS[k].equals(r.crop));
                    editPreview(es);
                }
            });
            cb.add(b);
            crops.addView(b, weight());
        }
        box.addView(crops, gap(4));
        box.addView(text("Cut from the middle of the photo (turned first when north is up), as large as fits.", 12, RED_DIM, false), gap(4));
        box.addView(label("Turn"), gap(14));
        LinearLayout turn = row();
        final Button nb = chip("North up", r.northUp);
        nb.setTextSize(14);
        nb.setEnabled(es.info.noNorth.isEmpty());
        nb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.northUp = !r.northUp;
                styleChip(nb, r.northUp);
                editPreview(es);
            }
        });
        turn.addView(nb, weight());
        turn.addView(spacer(), weight());
        box.addView(turn, gap(4));
        box.addView(text(es.info.noNorth.isEmpty() ? "Turns the photo so north is up, from where its stars say the camera pointed."
                : es.info.noNorth, 12, RED_DIM, false), gap(4));
    }

    private void framesTab(final EditState es, LinearLayout box) {
        final ReportCard.Frame[] fr = es.info.frames;
        final int n = fr.length;
        final TextView cap = text("", 13, RED, false);
        final LinearLayout actions = row();
        final TextView refL = text("", 14, RED, false);
        final Button refAuto = smallButton("Automatic", false);
        final FrameStrip strip = new FrameStrip(this);
        final Runnable update = new Runnable() {
            @Override
            public void run() {
                if (es.r.reference >= 0 && !keeps(es, es.r.reference)) es.r.reference = -1;
                markStrip(es, strip);
                frameActions(es, actions, cap, this);
                int ru = refUnit(es);
                refL.setText(ru < 0 ? (es.info.referenceUnit >= 0 ? "The stack chooses the reference again: the one it had is left out."
                        : "Lined up on the frame the stack chooses.") : es.r.reference >= 0
                        ? "Lined up on frame " + ru + ", chosen by hand." : "Lined up on frame " + ru + ", as developing chose.");
                refAuto.setVisibility(es.r.reference >= 0 ? View.VISIBLE : View.GONE);
                editHint(es);
            }
        };
        strip.setFrames(fr, new FrameStrip.Listener() {
            @Override
            public void onFrame(ReportCard.Frame f) {
                for (int i = 0; i < n; i++) if (fr[i] == f) es.picked = i;
                update.run();
            }
        });
        LinearLayout.LayoutParams slp = gap(4);
        slp.height = dp(72);
        box.addView(strip, slp);
        final TextView fromL = text("From " + frameWords(fr[es.from]), 14, RED, false);
        final TextView toL = text("To " + frameWords(fr[es.to]), 14, RED, false);
        final SeekBar fromS = seek(0), toS = seek(0);
        fromS.setMax(Math.max(1, n - 1));
        fromS.setProgress(es.from);
        toS.setMax(Math.max(1, n - 1));
        toS.setProgress(es.to);
        fromS.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                v = Math.min(v, Math.min(es.to, n - 1));
                if (v != b.getProgress()) b.setProgress(v);
                es.from = v;
                fromL.setText("From " + frameWords(fr[v]));
                update.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
            }
        });
        toS.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                v = Math.min(n - 1, Math.max(v, es.from));
                if (v != b.getProgress()) b.setProgress(v);
                es.to = v;
                toL.setText("To " + frameWords(fr[v]));
                update.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
            }
        });
        box.addView(fromL, gap(8));
        box.addView(fromS);
        box.addView(toL, gap(2));
        box.addView(toS);
        box.addView(cap, gap(8));
        box.addView(actions, gap(4));
        if (!es.r.trails) {
            box.addView(label("Reference frame"), gap(14));
            LinearLayout rr = row();
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.addView(refL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
            refAuto.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    es.r.reference = -1;
                    update.run();
                }
            });
            rr.addView(refAuto, weight());
            box.addView(rr, gap(4));
            box.addView(text("The other frames are lined up on its stars. Pick a sharp frame with plenty of stars.", 12, RED_DIM, false), gap(2));
        }
        if (es.info.was.quick) {
            box.addView(label("Quality"), gap(14));
            LinearLayout qr = row();
            final Button q = chip("Full quality", !es.r.quick);
            q.setTextSize(14);
            q.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    es.r.quick = !es.r.quick;
                    styleChip(q, !es.r.quick);
                    editHint(es);
                }
            });
            qr.addView(q, weight());
            qr.addView(spacer(), weight());
            box.addView(qr, gap(4));
            box.addView(text("It was a Quick look: full quality measures the sensor's pattern, stacks twice and saves the photo full size.",
                    12, RED_DIM, false), gap(2));
        }
        update.run();
    }

    /** "frame 12 (11:14 PM)". */
    private static String frameWords(ReportCard.Frame f) {
        return "frame " + f.index + " (" + f.time + ")";
    }

    private static void markStrip(EditState es, FrameStrip strip) {
        strip.setEdit(es.from, es.to, es.leftOut, refUnit(es), es.r.taps.keySet());
        if (es.picked >= 0) strip.select(es.picked);
    }

    /** What can be done with the frame touched: leave it out or put it back, line the others up on it, line it up by hand. */
    private void frameActions(final EditState es, LinearLayout actions, TextView cap, final Runnable update) {
        actions.removeAllViews();
        if (es.picked < 0 || es.picked >= es.info.frames.length) {
            cap.setText("Touch a frame to leave it out" + (es.r.trails ? "" : ", line the others up on it, or line it up by hand") + ".");
            return;
        }
        final ReportCard.Frame f = es.info.frames[es.picked];
        final boolean out = es.leftOut.contains(f.index), inTrim = es.picked >= es.from && es.picked <= es.to;
        String state = !inTrim ? "outside the trim" : out ? "left out by hand" : !f.used ? "left out when developed: " + f.reason
                : "score " + f.score + (f.reason.isEmpty() ? "" : ": " + f.reason);
        float[] t = es.r.taps.get(f.index);
        if (t != null) state += "; lined up by hand on " + t.length / 4 + " stars";
        cap.setText("Frame " + f.index + " (" + f.time + "), " + state + ".");
        Button lo = smallButton(out ? "Put back" : "Leave out", false);
        lo.setEnabled(inTrim);
        lo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (out) {
                    es.leftOut.remove(f.index);
                } else {
                    if (framesIn(es) <= 1) {
                        toastish("Keep at least one frame");
                        return;
                    }
                    es.leftOut.add(f.index);
                }
                update.run();
            }
        });
        actions.addView(lo, weight());
        if (es.r.trails) return;
        final int ru = refUnit(es);
        Button ref = smallButton(ru == f.index ? "Reference ✓" : "Reference", false);
        ref.setEnabled(ru != f.index);
        ref.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                es.r.reference = f.index;
                es.leftOut.remove(f.index);
                update.run();
            }
        });
        actions.addView(ref, weight());
        Button tap = smallButton("Line up by hand", false);
        tap.setEnabled(ru >= 0 && ru != f.index);
        tap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTaps(es, f.index, update);
            }
        });
        actions.addView(tap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
    }

    private void groundTab(final EditState es, LinearLayout box) {
        final Recipe r = es.r;
        final SessionController.EditInfo in = es.info;
        LinearLayout fr = row();
        final Button fz = chip("Keep the ground still", r.freezeGround);
        fz.setTextSize(14);
        fz.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.freezeGround = !r.freezeGround;
                styleChip(fz, r.freezeGround);
                editHint(es);
            }
        });
        fr.addView(fz, weight());
        box.addView(fr, gap(4));
        box.addView(text("Trees and roof lines at the edges stay sharp: they come from the frames' plain average, not lined up with "
                + "the stars, and the stars beside them only from frames that saw them.", 12, RED_DIM, false), gap(4));
        String where = EdgeMask.where(in.autoGround, es.painting.cw, es.painting.ch);
        box.addView(text(in.autoGround == null || where.isEmpty() ? "Nothing was found at the edges automatically: paint any ground there."
                : String.format(Locale.US, "Found automatically (shaded): %s, %.0f%% of the frame.", where,
                100.0 * EdgeMask.count(in.autoGround) / in.autoGround.length), 13, RED, false), gap(10));
        box.addView(label("One finger"), gap(12));
        LinearLayout bs = row();
        final String[] names = {"Moves", "Ground", "Sky", "Rubs out"};
        final int[] vals = {-1, EdgeMask.GROUND, EdgeMask.SKY, EdgeMask.NONE};
        final List<Button> bb = new ArrayList<Button>();
        for (int k = 0; k < names.length; k++) {
            final int val = vals[k];
            Button c = chip(names[k], es.brush == val);
            c.setTextSize(13);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    es.brush = val;
                    for (int j = 0; j < vals.length; j++) styleChip(bb.get(j), es.brush == vals[j]);
                    if (editZoom != null) editZoom.setPainter(es.brush >= 0 ? painter(es) : null, dp(es.brushDp));
                    editHint(es);
                }
            });
            bb.add(c);
            bs.addView(c, weight());
        }
        box.addView(bs, gap(4));
        final TextView sl = text("Brush " + es.brushDp + " dp", 14, RED, false);
        SeekBar size = seek(0);
        size.setMax(84);
        size.setProgress(es.brushDp - 12);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                es.brushDp = 12 + v;
                sl.setText("Brush " + es.brushDp + " dp");
                if (editZoom != null && es.brush >= 0) editZoom.setPainter(painter(es), dp(es.brushDp));
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
            }
        });
        box.addView(sl, gap(8));
        box.addView(size);
        LinearLayout ur = row();
        final Button undo = smallButton("Undo", false);
        undo.setEnabled(!es.undo.isEmpty());
        es.undoButton = undo;
        undo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                undoPainting(es);
            }
        });
        ur.addView(undo, weight());
        Button clear = smallButton("Clear the painting", false);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (es.painting.isBlank()) return;
                pushUndo(es, es.painting);
                es.painting = new EdgeMask(es.painting.width, es.painting.height);
                es.cells = null;
                if (editZoom != null) editZoom.setOverlay(groundOverlay(es));
                editHint(es);
                undo.setEnabled(true);
            }
        });
        ur.addView(clear, weight());
        box.addView(ur, gap(10));
        box.addView(text("Ground: something in the way that wasn't found. Sky: sky that was taken for ground. Stars on the ground are "
                + "left out of lining up the frames.", 12, RED_DIM, false), gap(6));
    }

    /** The foreground over the whole picture: shaded where it was found, stronger where painted as ground. */
    private ZoomImageView.Overlay groundOverlay(final EditState es) {
        if (es.painting == null) return null;
        if (es.cells == null) groundCells(es, 0, 0, es.painting.cw - 1, es.painting.ch - 1);
        final SessionController.EditInfo in = es.info;
        final Matrix mx = new Matrix();
        float sc = EdgeMask.CELL / (float) in.factor;
        mx.setScale(sc, sc);
        mx.postTranslate(-in.cx0 / (float) in.factor, -in.cy0 / (float) in.factor);
        // no filtering: the cells stay square
        final Paint p = new Paint();
        return new ZoomImageView.Overlay() {
            @Override
            public void draw(Canvas c, float scale) {
                if (es.cells != null) c.drawBitmap(es.cells, mx, p);
            }
        };
    }

    /** Colours the cells x0..x1, y0..y1 of the overlay as the painting over the automatic finding has them. */
    private static void groundCells(EditState es, int x0, int y0, int x1, int y1) {
        EdgeMask m = es.painting;
        boolean[] auto = es.info.autoGround;
        if (es.cells == null) es.cells = Bitmap.createBitmap(m.cw, m.ch, Bitmap.Config.ARGB_8888);
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(m.cw - 1, x1);
        y1 = Math.min(m.ch - 1, y1);
        if (x1 < x0 || y1 < y0) return;
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        int[] px = new int[w * h];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int k = (y0 + j) * m.cw + x0 + i;
                byte v = m.paint[k];
                boolean a = auto != null && k < auto.length && auto[k];
                px[j * w + i] = v == EdgeMask.GROUND ? 0xA0E53935 : v == EdgeMask.SKY ? (a ? 0x30FFCDD2 : 0) : a ? 0x60E53935 : 0;
            }
        }
        es.cells.setPixels(px, 0, w, x0, y0, w, h);
    }

    /** One finger on the Ground tab: paints the brush's value into the painting, in the sensor's cells. */
    private ZoomImageView.PaintListener painter(final EditState es) {
        return new ZoomImageView.PaintListener() {
            @Override
            public void onPaint(float x, float y, float radius, boolean start) {
                SessionController.EditInfo in = es.info;
                if (es.painting == null || es.brush < 0) return;
                if (start) {
                    es.strokeBefore = es.painting.copy();
                    es.strokeKept = false;
                }
                float sx = in.cx0 + x * in.factor, sy = in.cy0 + y * in.factor, sr = radius * in.factor;
                if (!es.painting.paintDisc(sx, sy, sr, (byte) es.brush)) return;
                if (!es.strokeKept && es.strokeBefore != null) {
                    // the first change of the stroke: what it changes can be undone
                    pushUndo(es, es.strokeBefore);
                    es.strokeKept = true;
                    if (es.undoButton != null) es.undoButton.setEnabled(true);
                }
                int c = EdgeMask.CELL;
                groundCells(es, (int) ((sx - sr) / c) - 1, (int) ((sy - sr) / c) - 1, (int) ((sx + sr) / c) + 1, (int) ((sy + sr) / c) + 1);
                if (editZoom != null) editZoom.invalidate();
                if (start) editHint(es);
            }

            @Override
            public void onStrokeCancelled() {
                if (!es.strokeKept || es.undo.isEmpty()) return;
                es.strokeKept = false;
                undoPainting(es);
            }
        };
    }

    /** At most this many steps back on the Ground tab. */
    private static final int UNDO_STEPS = 20;

    private static void pushUndo(EditState es, EdgeMask before) {
        es.undo.add(before);
        while (es.undo.size() > UNDO_STEPS) es.undo.remove(0);
    }

    /** The painting as it was before the last stroke or clearing. */
    private void undoPainting(EditState es) {
        if (es.undo.isEmpty()) return;
        es.painting = es.undo.remove(es.undo.size() - 1);
        es.cells = null;
        if (editZoom != null) editZoom.setOverlay(groundOverlay(es));
        editHint(es);
        if (es.undoButton != null) es.undoButton.setEnabled(!es.undo.isEmpty());
    }

    private void rendersTab(final EditState es, LinearLayout box) {
        List<Recipe> rs = es.info.renders;
        box.addView(text("Every save is a new render with its own recipe; none is written over. Open one to see it again or to edit "
                + "from it.", 12, RED_DIM, false), gap(2));
        SimpleDateFormat df = new SimpleDateFormat("d MMM, HH:mm", Locale.getDefault());
        for (int i = rs.size() - 1; i >= 0; i--) {
            final Recipe x = rs.get(i);
            boolean shown = x.number == es.info.was.number;
            LinearLayout c = card();
            c.addView(text("Render " + x.number + (shown ? " (shown)" : ""), 15, RED, true));
            c.addView(text((x.createdMs > 0 ? df.format(new Date(x.createdMs)) + " · " : "") + (x.note.isEmpty() ? "made" : x.note),
                    13, RED_DIM, false), gap(2));
            if (x.outdated()) c.addView(text("Made by an older version's processing.", 12, RED_DIM, false), gap(2));
            if (!shown) {
                c.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (service == null) return;
                        File dir = es.info.dir;
                        closeReport();
                        service.controller().openRender(dir, x.number);
                    }
                });
            }
            box.addView(c, gap(8));
        }
        if (es.info.was.outdated() && (es.info.noRestack.isEmpty() || es.info.was.renderOutdated())) {
            Button again = smallButton("Make it again with the new processing", false);
            again.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (service == null) return;
                    Recipe e = es.info.was.edit();
                    e.renew();
                    es.saved = true;
                    service.controller().saveEdit(e, null);
                    closeReport();
                }
            });
            box.addView(again, gap(10));
        }
        if (!es.info.noRestack.isEmpty()) box.addView(text(es.info.noRestack, 12, RED_DIM, false), gap(10));
    }

    // ---- lining a frame up by hand (F3's rescue, in G3)

    /**
     * Its own screen over the edit screen: a star tapped in the reference frame, then the same star in frame
     * {@code unit}, two pairs or more, each pulled onto the star under the finger; {@code done} runs when it closes.
     */
    private void openTaps(final EditState es, final int unit, final Runnable done) {
        if (es.tapView != null) return;
        final SessionController.EditInfo in = es.info;
        final int ref = refUnit(es);
        final FrameLayout tv = new FrameLayout(this);
        tv.setBackgroundColor(BG);
        tv.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(8), dp(8), dp(10));
        tv.addView(col, match());
        final TextView title = text("Line up frame " + unit + " by hand", 18, RED, true);
        final TextView say = text("Reading the two frames…", 14, RED_DIM, false);
        final ZoomImageView z = new ZoomImageView(this);
        z.setBackgroundColor(BG);
        col.addView(title);
        col.addView(say, gap(4));
        col.addView(z, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout bar = row();
        final Button undo = smallButton("Undo", false), flip = smallButton("Other frame", false), cancel = smallButton("Cancel", false),
                ok = smallButton("Done", true);
        bar.addView(undo, weight());
        bar.addView(flip, weight());
        bar.addView(cancel, weight());
        bar.addView(ok, weight());
        col.addView(bar, gap(6));
        es.ov.addView(tv, match());
        es.tapView = tv;

        // pairs: a star in the reference (x, y) and in the frame (x, y), sensor pixels
        final List<float[]> pairs = new ArrayList<float[]>();
        float[] old = es.r.taps.get(unit);
        if (old != null) for (int k = 0; k + 3 < old.length; k += 4) pairs.add(new float[]{old[k], old[k + 1], old[k + 2], old[k + 3]});
        final float[] pending = {Float.NaN, Float.NaN};
        final FramePreview[] fp = new FramePreview[2];
        final Bitmap[] bm = new Bitmap[2];
        final int[] showing = {0};
        final Runnable prompt = new Runnable() {
            @Override
            public void run() {
                int np = pairs.size();
                if (fp[0] == null) return;
                if (showing[0] == 1 && !Float.isNaN(pending[0])) {
                    say.setText("Now tap the same star in frame " + unit + ". Use Other frame to look back.");
                } else if (showing[0] == 1) {
                    say.setText("Frame " + unit + ". Use Other frame to go back to the reference and tap a star there first.");
                } else if (np == 0) {
                    say.setText("Tap a star in the reference (frame " + ref + ") that you can find again. Two fingers zoom.");
                } else {
                    say.setText(np + (np == 1 ? " star" : " stars") + " matched. Tap another star in the reference, far from the others"
                            + (np >= 2 ? ", or press Done." : "."));
                }
                title.setText((showing[0] == 0 ? "The reference, frame " + ref : "Frame " + unit) + ": line up by hand");
                ok.setEnabled(np >= 2 || (np == 0 && es.r.taps.containsKey(unit)));
                ok.setText(np == 0 && es.r.taps.containsKey(unit) ? "Remove" : "Done");
                undo.setEnabled(np > 0 || !Float.isNaN(pending[0]));
                z.invalidate();
            }
        };
        z.setOverlay(new ZoomImageView.Overlay() {
            final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas c, float scale) {
                ring.setStyle(Paint.Style.STROKE);
                ring.setColor(RED);
                ring.setStrokeWidth(dp(2) / scale);
                num.setColor(RED);
                num.setTextSize(dp(14) / scale);
                float r = dp(12) / scale;
                int o = showing[0] == 0 ? 0 : 2;
                for (int k = 0; k < pairs.size(); k++) {
                    float x = pairs.get(k)[o] / 2, y = pairs.get(k)[o + 1] / 2;
                    c.drawCircle(x, y, r, ring);
                    c.drawText(Integer.toString(k + 1), x + r, y - r, num);
                }
                if (showing[0] == 0 && !Float.isNaN(pending[0])) {
                    c.drawCircle(pending[0] / 2, pending[1] / 2, r, ring);
                    c.drawCircle(pending[0] / 2, pending[1] / 2, r * 0.3f, ring);
                }
            }
        });
        z.setTapListener(new ZoomImageView.TapListener() {
            @Override
            public void onTap(float x, float y) {
                int sh = showing[0];
                if (fp[sh] == null) return;
                float[] p = fp[sh].snap(x, y, 14);
                if (p == null) {
                    toastish("No star there: tap right on one");
                    return;
                }
                if (sh == 0) {
                    pending[0] = p[0];
                    pending[1] = p[1];
                    showing[0] = 1;
                    z.show(bm[1], true);
                } else if (!Float.isNaN(pending[0])) {
                    pairs.add(new float[]{pending[0], pending[1], p[0], p[1]});
                    pending[0] = pending[1] = Float.NaN;
                    showing[0] = 0;
                    z.show(bm[0], true);
                } else {
                    toastish("First tap the star in the reference");
                }
                prompt.run();
            }
        });
        undo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Float.isNaN(pending[0])) pending[0] = pending[1] = Float.NaN;
                else if (!pairs.isEmpty()) pairs.remove(pairs.size() - 1);
                if (showing[0] != 0 && bm[0] != null) {
                    showing[0] = 0;
                    z.show(bm[0], true);
                }
                prompt.run();
            }
        });
        flip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (bm[0] == null) return;
                showing[0] = 1 - showing[0];
                z.show(bm[showing[0]], true);
                prompt.run();
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeTaps(es);
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pairs.isEmpty()) {
                    es.r.taps.remove(unit);
                } else {
                    float[] t = new float[4 * pairs.size()];
                    for (int k = 0; k < pairs.size(); k++) System.arraycopy(pairs.get(k), 0, t, 4 * k, 4);
                    es.r.taps.put(unit, t);
                    es.leftOut.remove(unit);
                }
                closeTaps(es);
                done.run();
            }
        });
        ok.setEnabled(false);
        undo.setEnabled(false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    SessionStore st = new SessionStore(in.dir);
                    UnitRecord ra = null, rb = null;
                    for (UnitRecord u : st.readUnits()) {
                        if (u.index == ref) ra = u;
                        if (u.index == unit) rb = u;
                    }
                    FrameStore fs = st.frames(in.width, in.height);
                    short[] raw = new short[in.width * in.height];
                    final FramePreview a = framePreview(fs, ra, ref, raw, in.width, in.height);
                    final FramePreview b = framePreview(fs, rb, unit, raw, in.width, in.height);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (es.tapView != tv) return;
                            fp[0] = a;
                            fp[1] = b;
                            bm[0] = Bitmap.createBitmap(a.argb, a.w, a.h, Bitmap.Config.ARGB_8888);
                            bm[1] = Bitmap.createBitmap(b.argb, b.w, b.h, Bitmap.Config.ARGB_8888);
                            z.show(bm[0], false);
                            prompt.run();
                        }
                    });
                } catch (final IOException | RuntimeException | OutOfMemoryError e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (es.tapView == tv) say.setText("The frames couldn't be read: " + e.getMessage());
                        }
                    });
                }
            }
        }, "tap-frames").start();
    }

    private static FramePreview framePreview(FrameStore fs, UnitRecord rec, int unit, short[] raw, int w, int h) throws IOException {
        if (rec == null || !fs.exists(unit)) throw new IOException("frame " + unit + " isn't on the phone");
        fs.read(unit, raw);
        return FramePreview.of(raw, w, h, rec.invScale, rec.black);
    }

    private void closeTaps(EditState es) {
        if (es.tapView == null) return;
        es.ov.removeView(es.tapView);
        es.tapView = null;
    }


    // ------------------------------------------------------------------------------------------------
    // Session report
    // ------------------------------------------------------------------------------------------------

    /**
     * The report card over the result screen, until Close or Back; with the sessions stacked when it's a merge, and a
     * way to share the session's log ({@code log}, its copy in Documents/NightSky, or else made from {@code session}).
     */
    private void showReport(ReportCard rc, MergeProcessor.Result merge, final Uri log, final String session) {
        if (rc == null || reportOverlay != null) return;
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(BG);
        ov.setClickable(true);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        ov.addView(sv, match());
        col.addView(label("Session report"));
        col.addView(text(rc.headline, 18, RED, true), gap(6));
        if (!rc.gain.isEmpty()) col.addView(text(rc.gain, 15, RED, false), gap(6));

        col.addView(label(rc.problems.isEmpty() ? "No problems found" : "What cost light, biggest first"), gap(18));
        if (rc.problems.isEmpty()) col.addView(text("A clear, steady session.", 14, RED_DIM, false), gap(4));
        for (ReportCard.Problem p : rc.problems) {
            LinearLayout c = card();
            c.addView(text(p.title, 16, RED, true));
            c.addView(text(String.format(Locale.US, "Cost about %.0f%% of the light", 100 * p.impact), 12, RED_DIM, false), gap(2));
            c.addView(text(p.evidence, 14, RED, false), gap(6));
            c.addView(text("Fix: " + p.fix, 14, RED_DIM, false), gap(6));
            col.addView(c, gap(8));
        }
        for (String note : rc.notes) col.addView(text(note, 13, RED_DIM, false), gap(6));

        col.addView(label("Frames"), gap(18));
        final TextView fcap = text(rc.goodFrames + " of " + rc.frames.length + " frames scored 50 or more. Touch a bar to see "
                + "a frame's score.", 13, RED_DIM, false);
        FrameStrip strip = new FrameStrip(this);
        strip.setFrames(rc.frames, new FrameStrip.Listener() {
            @Override
            public void onFrame(ReportCard.Frame f) {
                String what = !f.used ? "left out: " + f.reason
                        : "score " + f.score + (f.partly ? ", used partly" : "") + (f.reason.isEmpty() ? "" : ": " + f.reason);
                fcap.setText(String.format(Locale.US, "Frame %d (%s), %s", f.index, f.time, what));
            }
        });
        LinearLayout.LayoutParams slp = gap(8);
        slp.height = dp(64);
        col.addView(strip, slp);
        col.addView(fcap, gap(4));

        if (merge != null) addMergeSection(col, merge);

        if (!rc.registration.isEmpty()) {
            col.addView(label("Lining up"), gap(18));
            col.addView(text(rc.registration + " Confidence: " + rc.confidence + ".", 14, RED, false), gap(4));
        }
        if (rc.sky != null && !rc.sky.lines.isEmpty()) {
            col.addView(label("What you're looking at"), gap(18));
            for (String l : rc.sky.lines) col.addView(text(l, 14, RED, false), gap(4));
        }
        if (!rc.streaks.isEmpty()) {
            col.addView(label("Satellites and streaks"), gap(18));
            col.addView(text(rc.streaks, 14, RED, false), gap(4));
            List<String> named = new java.util.ArrayList<String>();
            for (ReportCard.Streak k : rc.streakList) {
                if (k.norad == 0) continue;
                named.add(String.format(Locale.US, "%s%s, %d frame%s%s", SatPlanner.the(k.name), k.time.isEmpty() ? "" : " at " + k.time,
                        k.frames, k.frames == 1 ? "" : "s", Double.isNaN(k.mag) ? "" : String.format(Locale.US, ", magnitude %.1f", k.mag)));
            }
            if (named.size() > 5) col.addView(text("All of them: " + TextUtils.join("; ", named) + ".", 13, RED_DIM, false), gap(6));
        }
        if (!rc.meteors.isEmpty()) {
            col.addView(label("Meteors"), gap(18));
            col.addView(text(rc.meteors, 14, RED, false), gap(4));
            for (ReportCard.Meteor k : rc.meteorList) col.addView(text(k.line() + ".", 13, RED_DIM, false), gap(4));
        }
        if (!rc.conditions.isEmpty()) col.addView(text(rc.conditions, 13, RED_DIM, false), gap(6));
        col.addView(label("Next time"), gap(18));
        col.addView(text(rc.tip, 14, RED, false), gap(4));
        LinearLayout bottom = row();
        Button close = button("Close", true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeReport();
            }
        });
        bottom.addView(close, weight());
        if (log != null || (session != null && !session.isEmpty())) {
            Button share = button("Share the log", false);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    shareLog(log, session);
                }
            });
            bottom.addView(share, weight());
        }
        col.addView(bottom, gap(20));
        openOverlay(ov);
    }

    /**
     * A rehearsal's check (2.1): every step against the sky it was given, what failed first, then what to look at, then
     * what passed; and what to do next. Shared as text, the check reads the same anywhere it's pasted.
     */
    private void showRehearsalCheck(final RehearsalCheck rc, final SessionController.Result r) {
        if (rc == null || reportOverlay != null) return;
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(BG);
        ov.setClickable(true);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        ov.addView(sv, match());
        col.addView(label("Rehearsal check"));
        col.addView(text(rc.headline.startsWith("Rehearsal check: ") ? capital(rc.headline.substring("Rehearsal check: ".length()))
                : rc.headline, 18, RED, true), gap(6));
        col.addView(text(rc.failed > 0 ? "Something here would spoil a real night too. Fix what failed, then rehearse again."
                : rc.notes > 0 ? "It would work on a night; the points to look at may cost some of the photo."
                : "The phone is ready for a real night: tap Start under a clear sky, lay it screen-down, and it does the rest.",
                15, RED, false), gap(6));
        col.addView(text("A clear night's sky was drawn into the camera's own frames; each step is checked against that sky.", 13,
                RED_DIM, false), gap(4));
        RehearsalCheck.Level[] order = {RehearsalCheck.Level.FAIL, RehearsalCheck.Level.NOTE, RehearsalCheck.Level.PASS};
        String[] heads = {"Failed", "To look at", "Passed"};
        for (int k = 0; k < order.length; k++) {
            boolean any = false;
            for (RehearsalCheck.Item it : rc.items) {
                if (it.level != order[k]) continue;
                if (!any) col.addView(label(heads[k]), gap(18));
                any = true;
                LinearLayout c = card();
                String mark = it.level == RehearsalCheck.Level.PASS ? "\u2713 " : it.level == RehearsalCheck.Level.NOTE ? "\u2022 " : "\u2717 ";
                c.addView(text(mark + it.title, 16, RED, true));
                c.addView(text(capital(it.text) + (it.text.endsWith(".") ? "" : "."), 14, it.level == RehearsalCheck.Level.PASS ? RED_DIM : RED,
                        false), gap(4));
                col.addView(c, gap(8));
            }
        }
        LinearLayout row1 = row();
        Button close = button("Close", true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeReport();
            }
        });
        Button share = button("Share the check", false);
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareRehearsalCheck(rc, r);
            }
        });
        row1.addView(close, weight());
        row1.addView(share, weight());
        col.addView(row1, gap(20));
        LinearLayout row2 = row();
        if (r != null && r.report != null) {
            final ReportCard card = r.report;
            Button rep = button("Session report", false);
            rep.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeReport();
                    showReport(card, r.merge, r.log, r.session);
                }
            });
            row2.addView(rep, weight());
        }
        if (r != null && (r.log != null || !r.session.isEmpty())) {
            Button log = button("Share the log", false);
            log.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    shareLog(r.log, r.session);
                }
            });
            row2.addView(log, weight());
        }
        if (row2.getChildCount() > 0) col.addView(row2, gap(8));
        openOverlay(ov);
    }

    /** The check as text, to paste anywhere: the version, when, and every step. */
    private void shareRehearsalCheck(RehearsalCheck rc, SessionController.Result r) {
        String when = r != null && r.startedMs > 0 ? new SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.US).format(new Date(r.startedMs)) : "";
        String body = "Night Sky " + BuildInfo.VERSION + " rehearsal" + (when.isEmpty() ? "" : ", " + when) + " (" + Build.MODEL + ")\n"
                + rc.describe();
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
                .putExtra(Intent.EXTRA_SUBJECT, "Night Sky rehearsal check");
        try {
            startActivity(Intent.createChooser(i, "Share the rehearsal check"));
        } catch (RuntimeException e) {
            toastish("Nothing on the phone can share it");
        }
    }

    /** The text with a capital first letter. */
    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * Shares a session's log, every step and decision it took, as a text file: its copy in Documents/NightSky, or
     * (a session from before that was kept, or opened from the library) a copy made there now.
     */
    private void shareLog(Uri log, final String session) {
        if (log != null) {
            sendLog(log);
            return;
        }
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Uri u = null;
                String err = null;
                try {
                    String text = new com.brandon.nightsky.processing.SessionStore(new File(SessionController.sessionsRoot(app), session))
                            .readLog();
                    if (text == null || text.isEmpty()) err = "This session's log is empty";
                    else u = MediaSaver.saveText(app, "NightSky_" + session.replace("session_", "") + "_log.txt", text);
                } catch (IOException | RuntimeException e) {
                    err = "The log couldn't be read: " + e.getMessage();
                }
                final Uri fu = u;
                final String fe = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fu != null) sendLog(fu);
                        else toastish(fe);
                    }
                });
            }
        }, "share-log").start();
    }

    private void sendLog(Uri log) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, log)
                .putExtra(Intent.EXTRA_SUBJECT, "Night Sky session log").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Share the session log"));
        } catch (RuntimeException e) {
            toastish("Nothing on the phone can share it: it's in Documents/NightSky");
        }
    }

    /** Shows a page over the result screen until Close or Back (the report card, a merge's details). */
    private void openOverlay(FrameLayout ov) {
        root.addView(ov, match());
        reportOverlay = ov;
        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    overlayBack();
                }
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb);
            reportBack = cb;
        }
    }

    /** Back over the result screen: lining a frame up by hand closes first, then the page over it. */
    private void overlayBack() {
        if (edit != null && edit.tapView != null) {
            closeTaps(edit);
            return;
        }
        closeReport();
    }

    private void closeReport() {
        if (reportOverlay != null) {
            root.removeView(reportOverlay);
            reportOverlay = null;
        }
        if (edit != null) {
            EditState es = edit;
            edit = null;
            editZoom = null;
            // closed without saving: the photo as it was
            if (!es.saved && service != null) service.controller().previewEdit(null, false);
        }
        if (reportBack != null && Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) reportBack);
        }
        reportBack = null;
    }

    /** While capturing, volume up (or a Bluetooth remote's button) adds 5 minutes (G1), unless that's off in the settings. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && service != null && prefs.remoteKey()) {
            SessionController.Phase p = service.controller().status().phase;
            if (p == SessionController.Phase.CAPTURING || p == SessionController.Phase.PAUSED) {
                if (event.getRepeatCount() == 0) service.controller().addTimeFromKey();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && service != null && prefs.remoteKey()) {
            SessionController.Phase p = service.controller().status().phase;
            if (p == SessionController.Phase.CAPTURING || p == SessionController.Phase.PAUSED) return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // before Android 13 (from 13 on, the callbacks take Back)
        if (reportOverlay != null) {
            overlayBack();
            return;
        }
        if ((shownPhase == null || screenOf(shownPhase) == 0) && pageBack()) return;
        super.onBackPressed();
    }

    // ------------------------------------------------------------------------------------------------
    // Remote viewer card
    // ------------------------------------------------------------------------------------------------

    /** Rebuilds the viewer card if what it shows has changed (addresses are re-read every 2 seconds). */
    private void refreshViewer(boolean force) {
        if (viewerBox == null || service == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!force && now - viewerCheckedMs < 2000) return;
        viewerCheckedMs = now;
        RemoteHost r = service.remote();
        List<RemoteHost.Address> as = r != null ? RemoteHost.addresses(this) : null;
        StringBuilder sig = new StringBuilder();
        sig.append(service.viewerVersion()).append('|').append(viewerCompact).append('|').append(viewerStoppable);
        if (r != null) {
            sig.append('|').append(r.port());
            for (RemoteHost.Address a : as) sig.append('|').append(a.ip);
        }
        String key = sig.toString();
        if (key.equals(shownViewer)) return;
        shownViewer = key;
        viewerBox.removeAllViews();
        if (r == null) return;
        if (viewerCompact) buildViewerLine(r, as);
        else buildViewerCard(r, as);
    }

    private static RemoteHost.Address pick(List<RemoteHost.Address> as, boolean hotspotOn) {
        if (as.isEmpty()) return null;
        if (hotspotOn) {
            for (RemoteHost.Address a : as) if (a.hotspot) return a;
        }
        for (RemoteHost.Address a : as) if (a.wifi) return a;
        return as.get(0);
    }

    /** One line on the capture and result screens; on the result screen with a button to stop the viewer. */
    private void buildViewerLine(RemoteHost r, List<RemoteHost.Address> as) {
        RemoteHost.Address a = pick(as, service.hotspotInfo() != null);
        if (a != null) {
            TextView t = text("Mission Control: " + r.typedFor(a.ip) + "/mission · code " + spaced(r.pairCode()), 13, RED_DIM, false);
            t.setTextIsSelectable(true);
            viewerBox.addView(t);
        }
        if (!viewerStoppable) return;
        Button stop = button("Stop the viewer", false);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) service.stopViewer();
                refreshViewer(true);
            }
        });
        viewerBox.addView(stop, gap(6));
    }

    /** The arm screen's card: QR codes, the address to type, the pairing code and the hotspot. */
    private void buildViewerCard(final RemoteHost r, List<RemoteHost.Address> as) {
        LinearLayout card = card();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(text("Watch it from another device", 16, RED, true));
        final String[] hs = service.hotspotInfo();
        RemoteHost.Address a = pick(as, hs != null);
        int qrPx = Math.min(dp(230), getResources().getDisplayMetrics().widthPixels - dp(90));
        if (hs != null) {
            card.addView(text("1. On the other device, join the phone's Wi-Fi: scan this code", 14, RED_DIM, false), gap(8));
            card.addView(qrView(QrCode.wifiPayload(hs[0], hs[1], "sae".equals(hs[2])), qrPx), gapWrap(6));
            TextView creds = text("Network " + hs[0] + "\nPassword " + hs[1], 14, RED, false);
            creds.setTextIsSelectable(true);
            creds.setGravity(Gravity.CENTER);
            card.addView(creds, gap(4));
            if (a != null) card.addView(text("2. Then open the viewer: scan this code", 14, RED_DIM, false), gap(12));
        }
        if (a == null) {
            card.addView(text("The phone is not on a Wi-Fi network. Connect it to Wi-Fi, or start a hotspot for the "
                    + "other device to join.", 14, RED_DIM, false), gap(8));
        } else {
            if (hs == null) card.addView(text("Scan with a phone or tablet camera on the same Wi-Fi:", 14, RED_DIM, false), gap(8));
            card.addView(qrView(r.linkFor(a.ip), qrPx), gapWrap(6));
            TextView typed = text("On a laptop, open " + r.typedFor(a.ip) + "/mission for Mission Control and type the code "
                    + spaced(r.pairCode()), 14, RED, false);
            typed.setTextIsSelectable(true);
            typed.setGravity(Gravity.CENTER);
            card.addView(typed, gap(6));
            if (as.size() > 1) {
                StringBuilder more = new StringBuilder("Other addresses: ");
                boolean first = true;
                for (RemoteHost.Address o : as) {
                    if (o == a) continue;
                    if (!first) more.append(", ");
                    more.append(r.typedFor(o.ip)).append(" (").append(o.label).append(')');
                    first = false;
                }
                TextView m = text(more.toString(), 12, RED_DIM, false);
                m.setTextIsSelectable(true);
                card.addView(m, gap(4));
            }
            String warn = RemoteHost.wifiWarning(this);
            if (warn != null && hs == null) card.addView(text(warn, 13, 0xFFFFCDD2, false), gap(6));
            card.addView(text("Tap a code if the other camera can't read it (the screen gets brighter).", 12, RED_DIM, false), gap(4));
        }
        String err = service.hotspotError();
        if (err != null) card.addView(text(err, 13, 0xFFFFCDD2, false), gap(6));
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            Button hb;
            if (hs != null) {
                hb = button("Turn off the viewer hotspot", false);
                hb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (service != null) service.stopHotspot();
                        refreshViewer(true);
                    }
                });
            } else {
                hb = button(service.hotspotStarting() ? "Starting the hotspot…" : "No Wi-Fi here? Start a hotspot for it", a == null);
                hb.setEnabled(!service.hotspotStarting());
                hb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}, 3);
                        } else if (service != null) {
                            service.startHotspot();
                        }
                        refreshViewer(true);
                    }
                });
            }
            card.addView(hb, gap(10));
        }
        viewerBox.addView(card);
    }

    private static String spaced(String code) {
        return code.length() == 6 ? code.substring(0, 3) + " " + code.substring(3) : code;
    }

    /** A QR code with dark modules on a pale square, pixel-exact so it stays sharp. */
    private ImageView qrView(String text, int targetPx) {
        QrCode q = QrCode.encodeText(text, QrCode.MEDIUM);
        int n = q.size + 8; // four light modules around the code
        int scale = Math.max(2, targetPx / n);
        int dim = n * scale;
        int[] px = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            int my = y / scale - 4;
            for (int x = 0; x < dim; x++) px[y * dim + x] = q.get(x / scale - 4, my) ? 0xFF000000 : QR_LIGHT;
        }
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Bitmap.createBitmap(px, dim, dim, Bitmap.Config.ARGB_8888));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setContentDescription("QR code");
        iv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setQrBright(!qrBright);
            }
        });
        return iv;
    }

    private void setQrBright(boolean on) {
        if (qrBright == on) return;
        qrBright = on;
        if (windowActive != null && windowActive) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = on ? 0.6f : 0.12f;
            getWindow().setAttributes(lp);
        }
    }

    private LinearLayout.LayoutParams gapWrap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    /**
     * A sky reading (H3): the value and what it means, then read again, save the log, match a meter or done.
     * Shown over the lock screen too when the tile opened the app there.
     */
    private void showReading(SessionController.Status s) {
        clearRefs();
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        root.addView(sv, match());
        final SkyReading r = s.reading;
        col.addView(label("Sky reading"));
        col.addView(text(r.headline, 26, RED, true), gap(6));
        if (r.frames > 0) {
            col.addView(text(String.format(Locale.US, "Naked-eye stars to about magnitude %.1f%s", r.nelm, r.valid ? "" : " (doesn't count)"),
                    17, RED, false), gap(4));
        }
        for (String line : r.lines) col.addView(text(line, 14, RED_DIM, false), gap(8));
        int n = SkyReadings.count(this);
        col.addView(text(n + (n == 1 ? " reading" : " readings") + " in the log.", 13, RED_DIM, false), gap(14));

        Button again = button("Read again", true);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSession(0, Launch.of("reading"));
            }
        });
        col.addView(again, gap(18));
        Button save = button("Save the readings (CSV for Excel)", false);
        save.setEnabled(n > 0);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportReadings();
            }
        });
        col.addView(save, gap(10));
        if (r.frames > 0) {
            Button meter = button(prefs.sqmOffset() != 0 ? String.format(Locale.US, "Matched to a meter (%+.2f): change", prefs.sqmOffset())
                    : "Match it to a handheld meter (SQM-L)", false);
            meter.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    matchMeter(r);
                }
            });
            col.addView(meter, gap(10));
        }
        Button done = button("Done", false);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) service.controller().clearResult();
                page = PAGE_HOME;
                showHome();
            }
        });
        col.addView(done, gap(10));
    }

    /** Saves the readings' log as a CSV file in Documents/NightSky (off the main thread). */
    private void exportReadings() {
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    SkyReadings.export(app);
                    msg = "Saved in Documents/NightSky: open it in Excel or Sheets";
                } catch (Exception e) {
                    msg = "Not saved: " + e.getMessage();
                }
                final String m = msg;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        toastish(m);
                    }
                });
            }
        }, "export").start();
    }

    /**
     * A handheld meter read the same sky: the difference is kept and added to later readings (H3). Asks for the
     * meter's value; takes it only within 2 of this reading.
     */
    private void matchMeter(final SkyReading r) {
        final double own = r.meterMag - r.offset;
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        in.setHint(String.format(Locale.US, "%.2f", r.meterMag));
        in.setTextColor(RED);
        in.setHintTextColor(RED_DIM);
        FrameLayout pad = new FrameLayout(this);
        pad.setPadding(dp(20), dp(8), dp(20), 0);
        pad.addView(in);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Match a handheld meter")
                .setMessage("Point your SQM-L straight up at the same sky now and type what it reads. Later readings are shifted "
                        + "by the difference.")
                .setView(pad)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        double v;
                        try {
                            v = Double.parseDouble(in.getText().toString().trim().replace(',', '.'));
                        } catch (NumberFormatException e) {
                            toastish("That isn't a number");
                            return;
                        }
                        double off = v - own;
                        if (!(Math.abs(off) <= 2)) {
                            toastish(String.format(Locale.US, "%.2f is more than 2 away from this reading: check the number", v));
                            return;
                        }
                        prefs.setSqmOffset(off);
                        toastish(String.format(Locale.US, "Saved: readings from now on add %+.2f", off));
                    }
                })
                .setNegativeButton("Cancel", null);
        if (prefs.sqmOffset() != 0) {
            b.setNeutralButton("Remove the offset", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    prefs.setSqmOffset(0);
                    toastish("Offset removed");
                }
            });
        }
        b.show();
    }

    // ------------------------------------------------------------------------------------------------
    // Presets, saved sites and the settings file (E6)
    // ------------------------------------------------------------------------------------------------

    /**
     * At a saved site (by a fix from the last half hour), its preset goes in place before the home screen shows,
     * unless a setting was changed by hand in the last hour. What to say about it, or null if it did nothing.
     */
    private String autoPickSite() {
        Locator.Place pl = Locator.best(this, prefs);
        if (pl == null || pl.ageMinutes() > 30) return null;
        Site here = Sites.at(Sites.load(prefs), pl);
        if (here == null) return null;
        Site.Pick k = Sites.decide(prefs, here, prefs.preset(), true, System.currentTimeMillis());
        if (!k.use) return null;
        Presets.pick(prefs, k.preset, false);
        return "At the " + here.name + " site: its preset, " + k.preset.name + ", is in place.";
    }

    /** The presets card: a chip for each, what the one in place does, and the saved site here. */
    private void fillPresets() {
        final LinearLayout box = presetBox;
        if (box == null) return;
        box.removeAllViews();
        List<Preset> all = Presets.all(prefs);
        String cur = prefs.preset();
        LinearLayout r = null;
        for (int k = 0; k < all.size(); k++) {
            if (k % 2 == 0) {
                r = row();
                box.addView(r, gap(k == 0 ? 0 : 6));
            }
            final Preset p = all.get(k);
            Button b = chip(p.name, p.id.equals(cur));
            b.setTextSize(15);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Presets.pick(prefs, p, true);
                    sitePicked = "";
                    rebuildHome();
                }
            });
            if (!p.builtIn) {
                b.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        ownPreset(p);
                        return true;
                    }
                });
            }
            r.addView(b, weight());
        }
        if (r != null && all.size() % 2 == 1) r.addView(new View(this), weight());
        Preset in = Presets.find(prefs, cur);
        box.addView(text(in != null ? in.describe() + "." : "Your own settings: no preset has them.", 13, RED_DIM, false), gap(6));
        if (in == null) {
            Button save = button("Save them as a preset", false);
            save.setTextSize(15);
            save.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askText("Name this preset", null, "", new TextAnswer() {
                        @Override
                        public void answer(String name) {
                            if (Presets.nameTaken(prefs, name, "")) {
                                toastish("There's a preset called " + name + " already");
                                return;
                            }
                            Presets.saveOwn(prefs, name);
                            fillPresets();
                            toastish("Saved the " + name + " preset");
                        }
                    });
                }
            });
            box.addView(save, gap(6));
        } else if (!in.builtIn) {
            box.addView(text("Touch and hold it to rename or delete it.", 12, RED_DIM, false), gap(2));
        }
        LinearLayout sr = row();
        sr.setGravity(Gravity.CENTER_VERTICAL);
        Button sb = button("Sites", false);
        sb.setTextSize(15);
        sb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPage(PAGE_SITES);
            }
        });
        sr.addView(text(siteWords(), 13, RED_DIM, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        sr.addView(sb, lp);
        box.addView(sr, gap(8));
    }

    /** The presets card's line about the saved sites. */
    private String siteWords() {
        List<Site> sites = Sites.load(prefs);
        if (sites.isEmpty()) return "Save the places you shoot from as sites: a session at one uses its preset by itself.";
        Locator.Place pl = Locator.best(this, prefs);
        if (pl == null) return sites.size() + (sites.size() == 1 ? " saved site" : " saved sites") + ": a session finds the one it's at.";
        Site here = Sites.at(sites, pl);
        if (here == null) return sites.size() == 1 ? "1 saved site, not here." : sites.size() + " saved sites, none here.";
        if (!sitePicked.isEmpty()) return sitePicked;
        String pn = Presets.name(prefs, here.presetId);
        return "At the " + here.name + " site" + (pn.isEmpty() ? "." : " (its preset: " + pn + ").");
    }

    /** The home screen again, scrolled where it was (a preset changes most of it). */
    private void rebuildHome() {
        final int y = homeScroll != null ? homeScroll.getScrollY() : 0;
        showHomePage();
        final ScrollView sv = homeScroll;
        if (sv != null) {
            sv.post(new Runnable() {
                @Override
                public void run() {
                    sv.scrollTo(0, y);
                }
            });
        }
    }

    /** A setting was changed by hand: the presets card shows which preset that makes it, if any. */
    private void handChanged() {
        Presets.handChanged(prefs);
        sitePicked = "";
        fillPresets();
    }

    /** One of Brandon's presets, touched and held: rename or delete it. */
    private void ownPreset(final Preset p) {
        new AlertDialog.Builder(this).setTitle(p.name).setItems(new String[]{"Rename", "Delete"}, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                if (w == 0) {
                    askText("Rename the preset", null, p.name, new TextAnswer() {
                        @Override
                        public void answer(String name) {
                            if (Presets.nameTaken(prefs, name, p.id)) {
                                toastish("There's a preset called " + name + " already");
                                return;
                            }
                            Presets.rename(prefs, p.id, name);
                            fillPresets();
                        }
                    });
                } else {
                    confirm("Delete the " + p.name + " preset? The settings in place stay as they are.", new Runnable() {
                        @Override
                        public void run() {
                            Presets.delete(prefs, p.id);
                            fillPresets();
                        }
                    });
                }
            }
        }).show();
    }

    interface TextAnswer {
        void answer(String text);
    }

    /** Asks for a name (at most 40 characters); an empty answer does nothing. */
    /**
     * The Pixel Watch (2.5): Night Sky on the watch starts, follows and stops the session from the wrist, over
     * Bluetooth when the phone is near and over the internet when it isn't. Paired here with the code the watch shows.
     */
    private void addWatch(LinearLayout col) {
        col.addView(label("Pixel Watch"), gap(22));
        LinearLayout card = card();
        card.addView(text("Start, stop and add minutes from your wrist, and watch the photo build. Over Bluetooth when the phone "
                + "is near, over the internet when it isn't.", 13, RED_DIM, false));
        watchLine = text("", 14, RED, false);
        card.addView(watchLine, gap(8));
        LinearLayout row = row();
        watchPair = button("Pair a watch", true);
        watchPair.setTextSize(15);
        watchPair.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pairWatch();
            }
        });
        watchUnpair = button("Unpair", false);
        watchUnpair.setTextSize(15);
        watchUnpair.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this).setMessage("Unpair the watch? It shows a new code, to pair again whenever you like.")
                        .setPositiveButton("Unpair", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                if (service != null) service.watch().unpair();
                                refreshWatch(true);
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        row.addView(watchPair, weight());
        row.addView(watchUnpair, weight());
        card.addView(row, gap(10));
        col.addView(card, gap(8));
        // what pairing said last time has been read: the usual line from now on
        if (service != null) service.watch().pairingSeen();
        shownWatch = "";
        refreshWatch(true);
    }

    private void refreshWatch(boolean force) {
        if (service != null && service.watchSettings != shownWatchSettings) {
            // a preset picked on the watch: the home screen shows its settings
            shownWatchSettings = service.watchSettings;
            if (page == PAGE_HOME && screenOf(shownPhase) <= 0) {
                showHome();
                return;
            }
        }
        if (watchLine == null || !watchLine.isAttachedToWindow()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!force && now - watchCheckedMs < 1000) return;
        watchCheckedMs = now;
        WatchLink w = service != null ? service.watch() : null;
        boolean paired = w != null && w.paired(), pairing = w != null && w.pairingNow();
        String line = w != null ? w.line() : "";
        if (line.isEmpty() && !paired) {
            line = "No watch paired. Put Night Sky on the watch (the README says how), open it there, then tap Pair a watch "
                    + "and type the code it shows.";
        }
        String key = line + "|" + paired + "|" + pairing;
        if (key.equals(shownWatch)) return;
        shownWatch = key;
        watchLine.setText(line);
        watchPair.setText(pairing ? "Stop pairing" : "Pair a watch");
        watchPair.setVisibility(paired && !pairing ? View.GONE : View.VISIBLE);
        watchUnpair.setVisibility(paired ? View.VISIBLE : View.GONE);
    }

    /** The code the watch shows, typed here; Bluetooth asked for on the way (the internet works without it). */
    private void pairWatch() {
        final WatchLink w = service != null ? service.watch() : null;
        if (w == null) return;
        if (w.pairingNow()) {
            w.cancelPairing();
            refreshWatch(true);
            return;
        }
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setSingleLine(true);
        in.setHint("123 456");
        in.setTextSize(28);
        in.setGravity(Gravity.CENTER);
        in.setTextColor(RED);
        in.setHintTextColor(RED_DIM);
        in.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
        FrameLayout pad = new FrameLayout(this);
        pad.setPadding(dp(20), dp(8), dp(20), 0);
        pad.addView(in);
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("Pair a watch")
                .setMessage("Open Night Sky on the watch: it shows six digits. Type them here.")
                .setView(pad)
                .setPositiveButton("Pair", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dd, int which) {
                        String why = w.pair(in.getText().toString());
                        if (why != null) {
                            toastish(why);
                        } else if (!WatchLink.btAllowed(MainActivity.this)) {
                            // the quick way, and the one that needs no signal; pairing goes on over the internet meanwhile
                            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_WATCH_BT);
                        }
                        refreshWatch(true);
                    }
                })
                .setNegativeButton("Cancel", null).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        in.requestFocus();
    }

    private void askText(String title, String message, String initial, final TextAnswer a) {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        in.setSingleLine(true);
        in.setText(initial);
        in.setSelection(initial.length());
        in.setTextColor(RED);
        FrameLayout pad = new FrameLayout(this);
        pad.setPadding(dp(20), dp(8), dp(20), 0);
        pad.addView(in);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title).setView(pad)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String t = in.getText().toString().trim();
                        if (t.length() > 40) t = t.substring(0, 40).trim();
                        if (!t.isEmpty()) a.answer(t);
                    }
                })
                .setNegativeButton("Cancel", null);
        if (message != null) b.setMessage(message);
        b.show();
    }

    /** The camera sessions use (and the calibration calibrates), looked up once; null if there is none. */
    private String focusCameraId() {
        if (focusCamera == null) focusCamera = FocusCalibrator.cameraOf(this);
        return focusCamera;
    }

    /** What's known about the focus, for the Advanced settings. */
    private String focusModelWords() {
        String id = focusCameraId();
        if (id == null) return "";
        return FocusModel.parse(prefs.focusModel(id)).describe(BatteryInfo.read(this).tempC);
    }

    private void stopCalibrator() {
        if (calibrator == null) return;
        calibrator.stop();
        calibrator = null;
    }

    /**
     * The daylight focus calibration (F7): the camera's picture with a box for the far target, Calibrate, and the
     * calibrations so far (each removable).
     */
    private void showFocus() {
        page = PAGE_FOCUS;
        LinearLayout col = pageColumn("Home");
        col.addView(text("Daylight focus calibration", 26, RED, true));
        col.addView(text("At night the app finds the focus on the stars by itself. A lens's focus moves a little as it warms and "
                + "cools, so a few calibrations in daylight, at different temperatures, let it predict the night's focus and find "
                + "it in fewer frames.", 14, RED_DIM, false), gap(6));
        col.addView(text("1. Leave the phone outside in the shade for ten minutes, so it is at the air's temperature.\n"
                + "2. Prop it so the back camera looks at something at least 500 m away with sharp edges (a far building, a "
                + "tower, a ridge, trees on a distant hill), inside the box.\n"
                + "3. Tap Calibrate and keep the phone still for about 15 seconds.\n"
                + "Three calibrations at temperatures at least 5 \u00B0C apart, such as a cool morning and a warm afternoon, make "
                + "the line that predicts the focus.", 14, RED, false), gap(10));
        final TextView state = text("", 15, RED, true);
        final TextView detail = text("", 13, RED_DIM, false);
        final TextView outcome = text("", 14, RED, false);
        final Button go = button("Calibrate", true);
        final LinearLayout points = new LinearLayout(this);
        points.setOrientation(LinearLayout.VERTICAL);
        go.setEnabled(false);
        boolean busy = service != null && screenOf(service.controller().status().phase) > 0
                && screenOf(service.controller().status().phase) < 4;
        if (busy) {
            state.setText("Not while a session is running");
        } else if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            state.setText("The calibration needs the camera");
            Button allow = button("Allow the camera", false);
            allow.setTextSize(15);
            allow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_FOCUS_CAMERA);
                }
            });
            col.addView(allow, gap(10));
        } else {
            // the picture, 3:4 as the phone holds it, with the middle third (the part scored) boxed
            int w = getResources().getDisplayMetrics().widthPixels - dp(40);
            int hgt = w * 4 / 3, maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55);
            if (hgt > maxH) {
                hgt = maxH;
                w = hgt * 3 / 4;
            }
            FrameLayout frame = new FrameLayout(this);
            TextureView tv = new TextureView(this);
            frame.addView(tv, match());
            final Paint paint = new Paint();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(RED);
            View box = new View(this) {
                @Override
                protected void onDraw(Canvas c) {
                    float bw = getWidth() / 3f, bh = getHeight() / 3f;
                    c.drawRect(bw, bh, 2 * bw, 2 * bh, paint);
                }
            };
            frame.addView(box, match());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, hgt);
            lp.topMargin = dp(12);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            col.addView(frame, lp);
            tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                /** The calibrator showing on this view (a view on its way out mustn't stop the next one's). */
                FocusCalibrator mine;

                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int vw, int vh) {
                    stopCalibrator();
                    mine = calibrator = new FocusCalibrator(MainActivity.this, prefs, main, new FocusCalibrator.Listener() {
                        @Override
                        public void onState(String head, String text) {
                            state.setText(head);
                            detail.setText(text);
                            go.setEnabled(!head.startsWith("Calibrating"));
                        }

                        @Override
                        public void onDone(boolean ok, String text) {
                            state.setText(ok ? "Calibrated" : "Not calibrated");
                            detail.setText("");
                            outcome.setText(text);
                            go.setEnabled(true);
                            go.setText("Calibrate again");
                            if (ok) fillFocusPoints(points);
                        }

                        @Override
                        public void onError(String text) {
                            state.setText("The camera isn't available");
                            detail.setText(text);
                            go.setEnabled(false);
                        }
                    });
                    String err = calibrator.start(st);
                    if (err != null) {
                        stopCalibrator();
                        state.setText("The camera isn't available");
                        detail.setText(err);
                    }
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int vw, int vh) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    if (mine != null && mine == calibrator) stopCalibrator();
                    else if (mine != null) mine.stop();
                    mine = null;
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture st) {
                }
            });
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (calibrator == null) return;
                    go.setEnabled(false);
                    outcome.setText("");
                    calibrator.calibrate();
                }
            });
            col.addView(go, gap(10));
        }
        col.addView(state, gap(10));
        col.addView(detail, gap(2));
        col.addView(outcome, gap(8));
        col.addView(points, gap(16));
        fillFocusPoints(points);
    }

    /** What the calibrations and the nights have found, newest first; a daylight one can be removed. */
    private void fillFocusPoints(final LinearLayout box) {
        box.removeAllViews();
        final String id = focusCameraId();
        if (id == null) return;
        final FocusModel m = FocusModel.parse(prefs.focusModel(id));
        box.addView(text(m.describe(BatteryInfo.read(this).tempC), 13, RED_DIM, false));
        if (!m.day.isEmpty()) {
            box.addView(label("Daylight calibrations"), gap(14));
            for (int i = m.day.size() - 1; i >= 0; i--) {
                final FocusModel.Cal c = m.day.get(i);
                LinearLayout r = row();
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.addView(text(String.format(Locale.US, "%.3f at %s, %s%s", c.focus, Double.isNaN(c.tempC) ? "an unknown temperature"
                                : String.format(Locale.US, "%.0f \u00B0C", c.tempC), FocusModel.ago(c.timeMs),
                        Double.isNaN(c.contrast) ? "" : String.format(Locale.US, " (sharpness x%.1f)", c.contrast)), 14, RED, false),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Button rm = button("Remove", false);
                rm.setTextSize(13);
                rm.setPadding(dp(10), dp(6), dp(10), dp(6));
                rm.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirm("Remove this calibration? Use this for one made with the target too close or the phone moving.",
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        FocusModel now = FocusModel.parse(prefs.focusModel(id));
                                        for (int k = 0; k < now.day.size(); k++) {
                                            FocusModel.Cal x = now.day.get(k);
                                            if (x.timeMs == c.timeMs && Math.abs(x.focus - c.focus) < 1e-6) {
                                                now.day.remove(k);
                                                break;
                                            }
                                        }
                                        prefs.setFocusModel(id, now.encode());
                                        fillFocusPoints(box);
                                    }
                                });
                    }
                });
                r.addView(rm);
                box.addView(r, gap(6));
            }
        }
        if (!m.night.isEmpty()) {
            box.addView(label("Found on the stars"), gap(14));
            for (int i = m.night.size() - 1, k = 0; i >= 0 && k < 6; i--, k++) {
                FocusModel.Cal c = m.night.get(i);
                box.addView(text(String.format(Locale.US, "%.3f at %s, %s%s", c.focus, Double.isNaN(c.tempC) ? "an unknown temperature"
                                : String.format(Locale.US, "%.0f \u00B0C", c.tempC), FocusModel.ago(c.timeMs),
                        Double.isNaN(c.hfr) ? "" : String.format(Locale.US, ", stars %.1f px across", 2 * c.hfr)), 14, RED, false), gap(4));
            }
        }
    }

    /** What the last camera check found, in a line, for the Advanced settings. */
    private String checkWords() {
        String id = focusCameraId();
        CameraFacts f = id == null ? null : CameraFacts.parse(prefs.cameraFacts(id));
        if (f == null) {
            return "Not checked yet: about three minutes indoors finds what this phone's camera really does with long exposures.";
        }
        return "Last checked " + CameraFacts.ago(System.currentTimeMillis() - f.timeMs) + ": " + f.headline() + ".";
    }

    /** 3.12 First night: the camera check that runs by itself, only on the home page with nothing else going. */
    FirstNightCheck firstNight() {
        if (firstNight == null) {
            firstNight = new FirstNightCheck(this, prefs, main, new FirstNightCheck.Host() {
                @Override
                public boolean busy() {
                    PlanRunner runner = service != null ? service.plans() : null;
                    return page != PAGE_HOME || cameraCheck != null || shownPhase != null && shownPhase != SessionController.Phase.IDLE
                            || runner != null && runner.armed();
                }

                @Override
                public void measured(CameraFacts f) {
                    if (page == PAGE_HOME) rebuildHome();
                }

                @Override
                public void keepAwake(boolean on) {
                    getWindow().getDecorView().setKeepScreenOn(on);
                }
            });
        }
        return firstNight;
    }

    private void stopCameraCheck() {
        if (cameraCheck == null) return;
        cameraCheck.stop();
        cameraCheck = null;
    }

    /**
     * The camera check: the night's long exposure, frame after frame, and the sensor in the dark, measured indoors in
     * about three minutes with the camera covered; then what it found, and a way to share the details.
     */
    private void showCheck() {
        page = PAGE_CHECK;
        final LinearLayout col = pageColumn("Home");
        col.addView(text("Camera check", 26, RED, true));
        col.addView(text("See what this phone's camera really does with long exposures, before a night depends on it: whether the "
                + "night's exposure comes out in full, whether it keeps going frame after frame (some Pixels stop after 63 in a "
                + "row), and how its sensor looks in the dark. Sessions plan with what it finds.", 14, RED_DIM, false), gap(6));
        col.addView(text("1. In a dim room, lay the phone screen-up on a table, so the camera is against the table (or put it in a "
                + "drawer).\n2. Tap Start and leave it for up to three minutes, until it says it's done. Keep the app open.", 14, RED, false), gap(10));
        final TextView state = text("", 15, RED, true);
        final TextView detail = text("", 13, RED_DIM, false);
        final ProgressBar pb = progress();
        pb.setVisibility(View.GONE);
        final Button go = button("Start", true);
        final LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        final String id = focusCameraId();
        boolean busy = service != null && screenOf(service.controller().status().phase) > 0
                && screenOf(service.controller().status().phase) < 4;
        if (id == null) {
            state.setText("This phone has no back camera with RAW support");
            go.setEnabled(false);
        } else if (busy) {
            state.setText("Not while a session is running");
            go.setEnabled(false);
        } else if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            state.setText("The check needs the camera");
            go.setText("Allow the camera");
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CHECK_CAMERA);
                }
            });
        } else {
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cameraCheck != null) {
                        stopCameraCheck();
                        col.setKeepScreenOn(false);
                        pb.setVisibility(View.GONE);
                        state.setText("Stopped");
                        detail.setText("");
                        go.setText("Start");
                        return;
                    }
                    result.removeAllViews();
                    final CameraCheck[] mine = new CameraCheck[1];
                    mine[0] = cameraCheck = new CameraCheck(MainActivity.this, prefs, main, new CameraCheck.Listener() {
                        @Override
                        public void onState(String head, String text, int percent) {
                            if (cameraCheck != mine[0]) return;
                            state.setText(head);
                            detail.setText(text);
                            pb.setProgress(10 * percent);
                        }

                        @Override
                        public void onDone(CameraFacts f) {
                            if (cameraCheck != mine[0]) return;
                            cameraCheck = null;
                            col.setKeepScreenOn(false);
                            pb.setVisibility(View.GONE);
                            state.setText(f.complete() ? "Done" : "The check didn't finish");
                            detail.setText("");
                            go.setText("Check again");
                            fillCheckResult(result, f, true);
                            if (f.complete()) saveCheckText(f);
                        }

                        @Override
                        public void onError(String text) {
                            if (cameraCheck != mine[0]) return;
                            cameraCheck = null;
                            col.setKeepScreenOn(false);
                            pb.setVisibility(View.GONE);
                            state.setText("The camera isn't available");
                            detail.setText(text);
                            go.setText("Try again");
                        }
                    });
                    String err = cameraCheck.start();
                    if (err != null) {
                        cameraCheck = null;
                        state.setText("The camera isn't available");
                        detail.setText(err);
                        return;
                    }
                    col.setKeepScreenOn(true);
                    pb.setProgress(0);
                    pb.setVisibility(View.VISIBLE);
                    go.setText("Stop");
                }
            });
        }
        col.addView(go, gap(12));
        col.addView(state, gap(10));
        col.addView(detail, gap(2));
        col.addView(pb, gap(8));
        col.addView(result, gap(16));
        if (id != null) fillCheckResult(result, CameraFacts.parse(prefs.cameraFacts(id)), false);
    }

    /** A camera check's findings: when, the headline, a line for each finding, and a way to share the details. */
    private void fillCheckResult(LinearLayout box, final CameraFacts f, boolean fresh) {
        box.removeAllViews();
        if (f == null) return;
        box.addView(label(fresh ? "What it found" : "Last check, " + CameraFacts.ago(System.currentTimeMillis() - f.timeMs)));
        box.addView(text(f.headline(), 17, RED, true), gap(6));
        for (String l : f.lines()) box.addView(text("\u2022 " + l, 14, RED, false), gap(6));
        Button share = button("Share the details", false);
        share.setTextSize(15);
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "Night Sky camera check").putExtra(Intent.EXTRA_TEXT, f.text());
                startActivity(Intent.createChooser(i, "Share the camera check"));
            }
        });
        box.addView(share, gap(12));
    }

    /** Keeps a finished check's details as a text file in Documents/NightSky (off the main thread). */
    private void saveCheckText(final CameraFacts f) {
        final Context app = getApplicationContext();
        final String name = "camera-check_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date(f.timeMs)) + ".txt";
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    MediaSaver.saveText(app, name, f.text());
                    msg = "The details are saved in Documents/NightSky as " + name;
                } catch (Exception e) {
                    msg = "The details weren't saved: " + e.getMessage();
                }
                final String m = msg;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        toastish(m);
                    }
                });
            }
        }, "check-save").start();
    }

    /** The saved sites: save this place, and each site's preset, name and what it has learned. */
    private void showSites() {
        page = PAGE_SITES;
        LinearLayout col = pageColumn("Home");
        col.addView(text("Saved sites", 26, RED, true));
        col.addView(text("A site is a place you shoot from. A session that starts within about 2 km of one uses the site's preset "
                + "and says so (\"Backyard site, Backyard preset.\"), and the site keeps what the app learns there: how dark its "
                + "sky is, how many stars a clear night shows, and what blocks the view.", 14, RED_DIM, false), gap(6));
        CheckBox auto = check("Use a site's preset by itself when a session starts there", prefs.autoSite());
        auto.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setAutoSite(on);
            }
        });
        col.addView(auto, gap(10));
        final long now = System.currentTimeMillis();
        final Locator.Place pl = Locator.best(this, prefs);
        List<Site> sites = Sites.load(prefs);
        final Site here = Sites.at(sites, pl);
        Button add = button(here == null ? "Save this place as a site" : "Save this place as another site", true);
        add.setEnabled(pl != null);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addSite(pl);
            }
        });
        col.addView(add, gap(14));
        col.addView(text(pl == null ? "Where the phone is isn't known: allow location (approximate is enough), then find it."
                : "Here: " + pl.describe(), 12, RED_DIM, false), gap(4));
        if (!Locator.allowed(this)) {
            Button allow = button("Allow location", false);
            allow.setTextSize(15);
            allow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setAskedLocation();
                    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_SITES_LOCATION);
                }
            });
            col.addView(allow, gap(6));
        } else if (pl == null || pl.ageMinutes() > 30) {
            final Button find = button("Find where the phone is now", false);
            find.setTextSize(15);
            find.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    find.setEnabled(false);
                    find.setText("Finding…");
                    Locator.refresh(MainActivity.this, prefs, main, 30_000L, new Locator.Listener() {
                        @Override
                        public void onPlace(Locator.Place p) {
                            if (p == null) toastish("No fix came: try outside, or check that location is on");
                            if (page == PAGE_SITES && screenOf(shownPhase) <= 0) showSites();
                        }
                    });
                }
            });
            col.addView(find, gap(6));
        }
        if (sites.isEmpty()) {
            col.addView(text("No sites yet.", 15, RED_DIM, false), gap(18));
            return;
        }
        if (pl != null) {
            Collections.sort(sites, new Comparator<Site>() {
                @Override
                public int compare(Site a, Site b) {
                    return Double.compare(a.distanceKm(pl.latDeg, pl.lonDeg), b.distanceKm(pl.latDeg, pl.lonDeg));
                }
            });
        }
        for (final Site s : sites) {
            LinearLayout card = card();
            card.addView(text(s.name + (s == here ? "  · here" : ""), 18, RED, true));
            String pn = s.presetId.isEmpty() ? "none, the settings stay as they are" : Presets.name(prefs, s.presetId);
            if (pn.isEmpty()) pn = "deleted, so none";
            String dist = pl != null ? String.format(Locale.US, " · %.1f km away", s.distanceKm(pl.latDeg, pl.lonDeg)) : "";
            card.addView(text("Preset: " + pn + dist, 14, RED, false), gap(4));
            for (String line : s.describe(now)) card.addView(text(line, 13, RED_DIM, false), gap(4));
            LinearLayout br = row();
            Button pb = button("Preset", false);
            Button rn = button("Rename", false);
            Button del = button("Delete", false);
            for (Button b : new Button[]{pb, rn, del}) {
                b.setTextSize(14);
                b.setPadding(dp(6), dp(8), dp(6), dp(8));
                br.addView(b, weight());
            }
            pb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickSitePreset(s);
                }
            });
            rn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askText("Rename the site", null, s.name, new TextAnswer() {
                        @Override
                        public void answer(final String name) {
                            Sites.changeOne(prefs, s.id, new Sites.Change() {
                                @Override
                                public void apply(List<Site> one) {
                                    one.get(0).name = name;
                                }
                            });
                            showSites();
                        }
                    });
                }
            });
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirm("Delete the " + s.name + " site and what the app learned there?", new Runnable() {
                        @Override
                        public void run() {
                            Sites.delete(prefs, s.id);
                            showSites();
                        }
                    });
                }
            });
            card.addView(br, gap(8));
            col.addView(card, gap(12));
        }
    }

    /** Saves the place as a site, with the preset in place as its own (asks for the name). */
    private void addSite(final Locator.Place pl) {
        if (pl == null) return;
        List<Site> sites = Sites.load(prefs);
        final String presetId = prefs.preset();
        String pn = Presets.name(prefs, presetId);
        String msg = "Its preset: " + (pn.isEmpty() ? "none (your own settings are in place)" : pn + ", the one in place now")
                + ". You can change it on the site's card.";
        if (pl.ageMinutes() > 30) {
            msg += String.format(Locale.US, " The place is from a fix %d minutes old: if the phone has moved since, find where it is first.",
                    Math.round(pl.ageMinutes()));
        }
        askText("Name this site", msg, sites.isEmpty() ? "Backyard" : "Site " + (sites.size() + 1), new TextAnswer() {
            @Override
            public void answer(String name) {
                Sites.add(prefs, name, pl, presetId);
                toastish("Saved the " + name + " site");
                showSites();
            }
        });
    }

    /** Picks a site's preset (or none). */
    private void pickSitePreset(final Site s) {
        final List<Preset> all = Presets.all(prefs);
        String[] names = new String[all.size() + 1];
        names[0] = "None: the settings stay as they are";
        int checked = 0;
        for (int i = 0; i < all.size(); i++) {
            names[i + 1] = all.get(i).name;
            if (all.get(i).id.equals(s.presetId)) checked = i + 1;
        }
        new AlertDialog.Builder(this).setTitle("Preset for " + s.name).setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                final String id = w == 0 ? "" : all.get(w - 1).id;
                Sites.changeOne(prefs, s.id, new Sites.Change() {
                    @Override
                    public void apply(List<Site> one) {
                        one.get(0).presetId = id;
                    }
                });
                d.dismiss();
                showSites();
            }
        }).setNegativeButton("Cancel", null).show();
    }

    /** Saves all the settings, presets and sites as a file in Documents/NightSky (off the main thread). */
    private void exportSettings() {
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    String name = SettingsIO.fileName("settings", System.currentTimeMillis());
                    SettingsIO.export(app, name);
                    msg = "Saved in Documents/NightSky as " + name;
                } catch (Exception e) {
                    msg = "Not saved: " + e.getMessage();
                }
                final String m = msg;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        toastish(m);
                    }
                });
            }
        }, "export").start();
    }

    /** Asks for a settings file to load (the system's file picker). */
    private void importSettings() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (android.content.ActivityNotFoundException e) {
            toastish("This phone has no file picker");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_IMPORT || result != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                SettingsFile.Parsed p = null;
                String err = null;
                try {
                    p = SettingsIO.read(app, uri);
                } catch (IllegalArgumentException e) {
                    err = e.getMessage();
                } catch (Exception e) {
                    err = "The file couldn't be read: " + e.getMessage();
                }
                final SettingsFile.Parsed pp = p;
                final String ee = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ee != null) new AlertDialog.Builder(MainActivity.this).setMessage(ee).setPositiveButton("OK", null).show();
                        else confirmImport(pp);
                    }
                });
            }
        }, "import").start();
    }

    /** Says what a settings file holds and loads it if Brandon says so. */
    private void confirmImport(final SettingsFile.Parsed p) {
        String msg = String.format(Locale.US, "This file%s has %d settings, %d %s of your own and %d %s%s. Load them? The settings as "
                        + "they are now are saved to a file first.",
                p.exported.isEmpty() ? "" : " (saved " + p.exported + (p.appVersion.isEmpty() ? "" : " by version " + p.appVersion) + ")",
                p.settingCount(), p.presets.size(), p.presets.size() == 1 ? "preset" : "presets", p.sites.size(),
                p.sites.size() == 1 ? "site" : "sites",
                p.skipped.isEmpty() ? "" : "; " + p.skipped.size() + " entries this version can't use will be left out");
        new AlertDialog.Builder(this).setTitle("Load settings").setMessage(msg).setPositiveButton("Load", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                final Context app = getApplicationContext();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String m;
                        try {
                            m = SettingsIO.apply(app, p);
                        } catch (Exception e) {
                            m = "Not loaded: " + e.getMessage();
                        }
                        final String mm = m;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                new AlertDialog.Builder(MainActivity.this).setMessage(mm).setPositiveButton("OK", null).show();
                                if (page == PAGE_HOME && screenOf(shownPhase) <= 0) rebuildHome();
                            }
                        });
                    }
                }, "import").start();
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private void showFailed(SessionController.Status s) {
        clearRefs();
        root.removeAllViews();
        LinearLayout col = column();
        root.addView(col, match());
        headline = text("", 24, RED, true);
        detail = text("", 16, RED_DIM, false);
        col.addView(headline);
        col.addView(detail, gap(12));
        if (s.storageShort) {
            Button clean = button("Free up space", false);
            clean.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    offerCleanup();
                }
            });
            col.addView(clean, gap(18));
        }
        LinearLayout row = row();
        Button ok = button("OK", true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) service.controller().clearResult();
                showHome();
            }
        });
        row.addView(ok, weight());
        final Uri log = s.failLog;
        if (log != null) {
            // what happened, step by step, to send on
            Button share = button("Share the log", false);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sendLog(log);
                }
            });
            row.addView(share, weight());
        }
        col.addView(row, gap(24));
    }

    // ------------------------------------------------------------------------------------------------
    // Sessions kept on the phone, and merging them (G1)
    // ------------------------------------------------------------------------------------------------

    /** The sessions as the sessions and merge pages show them, read off the main thread. */
    private static final class Library {
        List<SessionLibrary.Entry> all = new ArrayList<SessionLibrary.Entry>();
        final Map<String, Bitmap> thumbs = new HashMap<String, Bitmap>();
        final Map<String, List<SessionLibrary.Entry>> candidates = new HashMap<String, List<SessionLibrary.Entry>>();
        long frameBytes;

        static Library read(File root) {
            Library l = new Library();
            l.all = SessionLibrary.list(root);
            for (SessionLibrary.Entry e : l.all) {
                l.frameBytes += e.frameBytes;
                File t = new File(e.store.dir, "thumb.jpg");
                if (t.isFile()) {
                    Bitmap b = BitmapFactory.decodeFile(t.getAbsolutePath());
                    if (b != null) l.thumbs.put(e.folder(), b);
                }
                l.candidates.put(e.folder(), SessionLibrary.mergeCandidates(e, l.all));
            }
            return l;
        }

        /** The session in this folder, or null. */
        SessionLibrary.Entry get(String folder) {
            for (SessionLibrary.Entry e : all) if (e.folder().equals(folder)) return e;
            return null;
        }

        /** Sessions that could be merged with this one, less those its latest photo already has. */
        List<SessionLibrary.Entry> mergeable(String folder, Collection<String> already) {
            List<SessionLibrary.Entry> out = new ArrayList<SessionLibrary.Entry>();
            List<SessionLibrary.Entry> c = candidates.get(folder);
            if (c == null) return out;
            for (SessionLibrary.Entry e : c) if (already == null || !already.contains(e.id)) out.add(e);
            return out;
        }
    }

    /** Reads the sessions on a thread, then hands them over on the main thread unless the screen moved on. */
    private void readLibrary(final int pageNow, final LibraryReady ready) {
        final int tk = ++libraryToken;
        final File sroot = SessionController.sessionsRoot(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Library lib = Library.read(sroot);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tk != libraryToken || page != pageNow || screenOf(shownPhase) > 0) return;
                        ready.ready(lib);
                    }
                });
            }
        }, "sessions").start();
    }

    private interface LibraryReady {
        void ready(Library lib);
    }

    /** The sessions page: every session kept, newest first, to open, merge, develop, or free space. */
    private void showSessions() {
        page = PAGE_SESSIONS;
        LinearLayout col = pageColumn("Home");
        col.addView(text("Sessions", 26, RED, true));
        col.addView(text("Every session kept on the phone, newest first. While its frames are kept, a session can be merged "
                + "with other nights of the same sky. Without them, its photo still opens and its brightness can still change.",
                14, RED_DIM, false), gap(6));
        final TextView storage = text("Reading the sessions…", 13, RED_DIM, false);
        col.addView(storage, gap(10));
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list, gap(4));
        readLibrary(PAGE_SESSIONS, new LibraryReady() {
            @Override
            public void ready(Library lib) {
                long budget = prefs.keepFramesBytes();
                long free = freeBytes();
                storage.setText("Frames kept: " + SessionLibrary.gb(lib.frameBytes)
                        + (budget > 0 ? " of the " + SessionLibrary.gb(budget) + " set in Advanced settings" : " (keeping frames is off in Advanced settings)")
                        + (free >= 0 ? ". " + SessionLibrary.gb(free) + " free on the phone." : "."));
                int shown = 0;
                for (SessionLibrary.Entry e : lib.all) {
                    // minutes added show with the session they add to
                    if (!e.continuesFrom.isEmpty() && lib.get(e.continuesFrom) != null) continue;
                    list.addView(sessionCard(e, lib), gap(shown == 0 ? 6 : 10));
                    shown++;
                }
                if (shown == 0) list.addView(text("No sessions kept yet.", 15, RED_DIM, false), gap(12));
            }
        });
    }

    /**
     * "Night of Wed 22 Oct · 01:30": the night a session belongs to (the evening's date, as merging counts nights) and
     * when it started; the folder's id when the time isn't known.
     */
    private static String when(SessionLibrary.Entry e) {
        if (e.startMs <= 0) return e.id;
        if (e.rehearsal) {
            // by day as often as not: its date, not a night's
            return "Rehearsal \u00b7 " + new SimpleDateFormat("EEE d MMM \u00b7 HH:mm", Locale.US).format(new Date(e.startMs));
        }
        return "Night of " + new SimpleDateFormat("EEE d MMM", Locale.US).format(new Date(e.startMs - 12 * 3600_000L)) + " \u00b7 "
                + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(e.startMs));
    }

    /** The text with a full stop at its end ("" stays ""). */
    private static String sentence(String s) {
        s = s.trim();
        return s.isEmpty() || s.endsWith(".") || s.endsWith("!") || s.endsWith("?") ? s : s + ".";
    }

    /** One session on the sessions page. */
    private LinearLayout sessionCard(final SessionLibrary.Entry e, final Library lib) {
        LinearLayout c = card();
        LinearLayout top = row();
        Bitmap thumb = lib.thumbs.get(e.folder());
        if (thumb != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(96), dp(72));
            lp.rightMargin = dp(12);
            top.addView(iv, lp);
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        top.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        List<SessionLibrary.Entry> added = SessionLibrary.continuations(e, lib.all);
        int minutes = Math.round(e.durationSec / 60f);
        for (SessionLibrary.Entry a : added) minutes += Math.round(a.durationSec / 60f);
        words.addView(text(when(e), 16, RED, true));
        words.addView(text((e.trails ? "Star trails" : e.rehearsal ? "A drawn sky" : "Deep sky") + (minutes > 0 ? " · " + minutes + " min" : "")
                + (added.isEmpty() ? "" : " · " + (added.size() == 1 ? "5 minutes added" : added.size() + " times 5 minutes added"))
                + (e.siteName.isEmpty() ? "" : " · " + e.siteName), 13, RED_DIM, false), gap(2));
        c.addView(top);

        Master.Meta newest = e.newestMaster();
        MergeProcessor.Result merged = newest != null ? MergeProcessor.readDescription(newest.merge) : null;
        StringBuilder sb = new StringBuilder();
        if (!e.developed()) {
            sb.append(e.units > 0 ? "Not developed yet: " + e.units + (e.units == 1 ? " frame" : " frames") + " saved."
                    : "Not developed, and no frames were saved.");
        } else {
            if (merged != null && !merged.added) sb.append("Latest photo: ").append(sentence(merged.total)).append(' ');
            else if (!e.summary.isEmpty()) sb.append(sentence(e.summary)).append(' ');
            sb.append(e.hasFrames ? "Frames kept (" + SessionLibrary.gb(e.frameBytes) + ")." : "Photo only: its frames were deleted.");
            if (e.renders.size() > 1) sb.append(" ").append(e.renders.size()).append(" versions saved.");
            if (newest == null) sb.append(" Developed before version 1.2, so it can't be opened here.");
        }
        c.addView(text(sb.toString(), 13, RED_DIM, false), gap(8));

        final List<SessionLibrary.Entry> cands = lib.mergeable(e.folder(), newest != null ? newest.sessions : null);
        LinearLayout r1 = row();
        if (newest != null) {
            Button open = smallButton("Open", true);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    jobOnSession(CaptureService.ACTION_OPEN, e.folder());
                }
            });
            r1.addView(open, weight());
        }
        if (!e.developed() && e.units > 0) {
            Button dev = smallButton("Develop", true);
            dev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_RECOVER)
                            .putExtra(CaptureService.EXTRA_DIR, e.store.dir.getAbsolutePath());
                    startForegroundService(i);
                }
            });
            r1.addView(dev, weight());
        }
        if (!cands.isEmpty()) {
            Button m = smallButton(cands.size() == 1 ? "Merge with " + SessionController.nightLabel(cands.get(0).startMs) : "Merge…", false);
            m.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mergeBase = e.folder();
                    mergePick = null;
                    openPage(PAGE_MERGE);
                }
            });
            r1.addView(m, weight());
        }
        if (ShowerActivity.offered(e.store.dir)) {
            // the shower picture (3.10): this night's meteors, from all its sessions, on one map of the sky
            Button sp = smallButton("Shower picture", false);
            sp.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ShowerActivity.open(MainActivity.this, e.folder());
                }
            });
            r1.addView(sp, weight());
        }
        if (DemonStarActivity.offered(e.store.dir)) {
            // 3.11 Demon Star: the variable stars measured in this session's frames, Algol's light curve
            Button ds = smallButton("Demon Star", false);
            ds.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DemonStarActivity.open(MainActivity.this, e.folder());
                }
            });
            r1.addView(ds, weight());
        }
        if (MarsActivity.offered(e)) {
            // 3.12 Mars goes backwards: Mars in this session's picture, a point on its loop through Leo
            Button mg = smallButton("Mars goes backwards", false);
            mg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    MarsActivity.open(MainActivity.this, e.folder());
                }
            });
            r1.addView(mg, weight());
        }
        if (r1.getChildCount() > 0) c.addView(r1, gap(10));
        LinearLayout r2 = row();
        if (e.developed() && e.hasFrames) {
            Button df = smallButton("Delete frames", false);
            df.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    long b = e.frameBytes;
                    for (SessionLibrary.Entry a : SessionLibrary.continuations(e, lib.all)) b += a.frameBytes;
                    confirm("Delete this session's frames (" + SessionLibrary.gb(b) + ")? Its photos stay and it still opens, but it "
                            + "can't be merged or have minutes added any more.", new Runnable() {
                        @Override
                        public void run() {
                            deleteFrames(e, lib);
                            showSessions();
                        }
                    });
                }
            });
            r2.addView(df, weight());
        }
        Button del = smallButton("Delete", false);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<SessionLibrary.Entry> adds = SessionLibrary.continuations(e, lib.all);
                long b = e.bytes;
                for (SessionLibrary.Entry a : adds) b += a.bytes;
                confirm("Delete this session" + (adds.isEmpty() ? "" : " and the minutes added to it") + " from the phone ("
                        + SessionLibrary.gb(b) + ")? The photos saved in Pictures/NightSky stay.", new Runnable() {
                    @Override
                    public void run() {
                        for (SessionLibrary.Entry a : SessionLibrary.continuations(e, lib.all)) SessionController.delete(a.store.dir);
                        SessionController.delete(e.store.dir);
                        showSessions();
                    }
                });
            }
        });
        r2.addView(del, weight());
        c.addView(r2, gap(6));
        return c;
    }

    /** Deletes a session's frames (and those of the minutes added to it) when Brandon asks; its photos and masters stay. */
    private static void deleteFrames(SessionLibrary.Entry e, Library lib) {
        List<SessionLibrary.Entry> all = new ArrayList<SessionLibrary.Entry>(SessionLibrary.continuations(e, lib.all));
        all.add(0, e);
        for (SessionLibrary.Entry a : all) {
            long b = a.frameBytes;
            a.store.deleteBulk();
            a.store.log("frames deleted by you from the sessions page (" + SessionLibrary.gb(b) + "); the photos and masters stay");
        }
    }

    /** Opens or merges kept sessions in the capture service (the app is on screen, so a plain start is allowed). */
    private void jobOnSession(String action, String folders) {
        if (service != null) {
            SessionController.Phase p = service.controller().status().phase;
            if (screenOf(p) >= 1 && screenOf(p) <= 3) {
                toastish("A session is running: wait until it's finished");
                return;
            }
        }
        startService(new Intent(this, CaptureService.class).setAction(action).putExtra(CaptureService.EXTRA_DIR, folders));
    }

    /** The merge page: a session, the others of the same sky it can be merged with, and Merge. */
    private void showMergePage() {
        page = PAGE_MERGE;
        final LinearLayout col = pageColumn("Sessions");
        col.addView(text("Merge nights", 26, RED, true));
        col.addView(text("Sessions of the same patch of sky from the same place (centres within 5°, sites within 5 km), stacked "
                + "as one photo: more minutes, less noise. Each night is lined up on the stars and keeps its own darks and "
                + "sky; a night under a brighter or hazier sky counts for less. It takes about as long as developing them all.",
                14, RED_DIM, false), gap(6));
        final TextView wait = text("Reading the sessions…", 13, RED_DIM, false);
        col.addView(wait, gap(10));
        final String baseFolder = mergeBase;
        final String pick = mergePick;
        readLibrary(PAGE_MERGE, new LibraryReady() {
            @Override
            public void ready(Library lib) {
                col.removeView(wait);
                final SessionLibrary.Entry base = baseFolder != null ? lib.get(baseFolder) : null;
                if (base == null) {
                    col.addView(text("That session isn't on the phone any more.", 15, RED_DIM, false), gap(12));
                    return;
                }
                Master.Meta newest = base.newestMaster();
                final List<SessionLibrary.Entry> cands = lib.mergeable(base.folder(), newest != null ? newest.sessions : null);
                col.addView(label("Into"), gap(16));
                col.addView(mergeRow(base, lib, null), gap(6));
                if (cands.isEmpty()) {
                    col.addView(text("No other session of this sky is kept with its frames. Tap Repeat tomorrow on the photo's "
                            + "screen: the same stars come back to the same place 3 min 56 s earlier each night, and the app offers "
                            + "to merge the two.", 14, RED_DIM, false), gap(14));
                    return;
                }
                col.addView(label("With"), gap(18));
                final List<CheckBox> boxes = new ArrayList<CheckBox>();
                final Button go = button("", true);
                final Runnable count = new Runnable() {
                    @Override
                    public void run() {
                        int n = 1;
                        for (CheckBox b : boxes) if (b.isChecked()) n++;
                        go.setText(n < 2 ? "Pick a session to merge" : "Merge " + n + " sessions");
                        go.setEnabled(n >= 2);
                    }
                };
                for (SessionLibrary.Entry e : cands) {
                    CheckBox cb = new CheckBox(MainActivity.this);
                    cb.setButtonTintList(ColorStateList.valueOf(RED));
                    cb.setChecked(pick == null || pick.equals(e.folder()));
                    cb.setTag(e.folder());
                    cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton b, boolean on) {
                            count.run();
                        }
                    });
                    boxes.add(cb);
                    col.addView(mergeRow(e, lib, cb), gap(6));
                }
                go.setTextSize(18);
                go.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        List<String> folders = new ArrayList<String>();
                        folders.add(base.folder());
                        for (CheckBox b : boxes) if (b.isChecked()) folders.add((String) b.getTag());
                        if (folders.size() < 2) return;
                        // back on the sessions page once the merged photo is closed
                        page = PAGE_SESSIONS;
                        jobOnSession(CaptureService.ACTION_MERGE, TextUtils.join("|", folders));
                    }
                });
                count.run();
                col.addView(go, gap(18));
                col.addView(text("The merged photo is saved as a new photo; the sessions and their own photos stay as they are. "
                        + "Minutes added to a session come along with it.", 13, RED_DIM, false), gap(8));
            }
        });
    }

    /** A session on the merge page: its picture, when, how long and how far from the base; a tick box to include it. */
    private LinearLayout mergeRow(SessionLibrary.Entry e, Library lib, CheckBox box) {
        LinearLayout c = card();
        c.setPadding(dp(10), dp(8), dp(12), dp(8));
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        if (box != null) r.addView(box);
        Bitmap thumb = lib.thumbs.get(e.folder());
        if (thumb != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(54));
            lp.rightMargin = dp(10);
            r.addView(iv, lp);
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        int minutes = Math.round(e.durationSec / 60f);
        for (SessionLibrary.Entry a : SessionLibrary.continuations(e, lib.all)) minutes += Math.round(a.durationSec / 60f);
        words.addView(text(when(e), 15, RED, true));
        String apart = "";
        SessionLibrary.Entry base = mergeBase != null ? lib.get(mergeBase) : null;
        if (box != null && base != null && base.centre != null && e.centre != null) {
            double d = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, base.centre[0] * e.centre[0] + base.centre[1] * e.centre[1]
                    + base.centre[2] * e.centre[2]))));
            apart = String.format(Locale.US, " · %.1f° from it", d);
        }
        words.addView(text(minutes + " min" + apart + (e.summary.isEmpty() ? "" : " · " + e.summary), 12, RED_DIM, false), gap(2));
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(r);
        if (box != null) {
            final CheckBox b = box;
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    b.setChecked(!b.isChecked());
                }
            });
        }
        return c;
    }

    /** The sessions merged into a photo: their minutes, how each was lined up and matched, and where they overlap. */
    private void addMergeSection(LinearLayout col, MergeProcessor.Result m) {
        col.addView(label(m.added ? "The session and the minutes added" : "Nights merged"), gap(18));
        if (!m.total.isEmpty()) col.addView(text(m.total, 16, RED, true), gap(6));
        Bitmap cover = coverageBitmap(m, getResources().getDisplayMetrics().widthPixels - dp(40));
        if (cover != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(cover);
            iv.setAdjustViewBounds(true);
            iv.setMaxHeight(dp(220));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setContentDescription("Coverage map");
            col.addView(iv, gap(8));
            col.addView(text(coverageWords(m), 13, RED_DIM, false), gap(4));
        }
        int k = 0;
        for (MergeProcessor.Part p : m.parts) {
            LinearLayout c = card();
            String name = p.label.isEmpty() ? "Session " + p.id : Character.toUpperCase(p.label.charAt(0)) + p.label.substring(1);
            c.addView(text(name, 15, RED, true));
            if (p.skipped != null) {
                c.addView(text("Left out: " + p.skipped, 13, RED_DIM, false), gap(2));
            } else {
                c.addView(text(String.format(Locale.US, "%d of %d frames, %s", p.framesUsed, p.framesTotal, minutesWords(p.seconds)),
                        13, RED_DIM, false), gap(2));
                if (k == 0) {
                    c.addView(text("The others are lined up on this one.", 13, RED_DIM, false), gap(2));
                } else {
                    if (p.matched > 0) {
                        c.addView(text(String.format(Locale.US, "Lined up on %d stars both share (%.1f px apart on average)", p.matched,
                                Double.isNaN(p.rms) ? 0 : p.rms), 13, RED_DIM, false), gap(2));
                    }
                    c.addView(text(p.photometryStars > 0
                            ? String.format(Locale.US, "Its starlight: %.0f%% of the first's, from %d stars", 100 * p.signal, p.photometryStars)
                            : "Too few shared stars to compare the starlight: taken as equal", 13, RED_DIM, false), gap(2));
                }
            }
            col.addView(c, gap(8));
            k++;
        }
    }

    private static String minutesWords(double seconds) {
        long m = Math.round(seconds / 60);
        return m >= 1 ? m + " min" : Math.round(seconds) + " s";
    }

    /** "All 3 nights cover 86% of the frame; the edges have fewer." */
    private static String coverageWords(MergeProcessor.Result m) {
        int merged = 0;
        for (MergeProcessor.Part p : m.parts) if (p.skipped == null) merged++;
        int all = 0;
        for (byte b : m.coverage) if ((b & 0xFF) >= Math.min(9, merged)) all++;
        int pct = (int) Math.round(100.0 * all / Math.max(1, m.coverage.length));
        String who = m.added ? "all " + merged + " parts" : m.nights > 1 && m.nights == merged ? "all " + merged + " nights" : "all " + merged + " sessions";
        return "Brighter where more of them overlap: " + who + " cover " + pct + "% of the frame"
                + (pct < 100 ? ", the edges have fewer, so they're a little noisier." : ".");
    }

    /** The coverage map, cells scaled up to about {@code targetW} pixels across: dark red for one session, brighter for more. */
    private static Bitmap coverageBitmap(MergeProcessor.Result m, int targetW) {
        if (m.coverage == null || m.coverW <= 0 || m.coverH <= 0) return null;
        int max = 1;
        for (byte b : m.coverage) max = Math.max(max, b & 0xFF);
        int s = Math.max(1, targetW / m.coverW), w = m.coverW * s, h = m.coverH * s;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            int row = (y / s) * m.coverW;
            for (int x = 0; x < w; x++) {
                int v = m.coverage[row + x / s] & 0xFF;
                int c;
                if (v == 0) {
                    c = 0xFF0C0303;
                } else {
                    // dark red for one session up to a dim red for all: no glare at night
                    float t = max <= 1 ? 1f : (v - 1) / (float) (max - 1);
                    c = 0xFF000000 | Math.round(0x3A + t * (0xB3 - 0x3A)) << 16 | Math.round(0x0B + t * (0x33 - 0x0B)) << 8
                            | Math.round(0x09 + t * (0x2C - 0x09));
                }
                px[y * w + x] = c;
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** A merge's details over the result screen (nights merged have no report card). */
    private void showMergeInfo(MergeProcessor.Result m) {
        if (m == null || reportOverlay != null) return;
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(BG);
        ov.setClickable(true);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        ov.addView(sv, match());
        addMergeSection(col, m);
        Button close = button("Close", true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeReport();
            }
        });
        col.addView(close, gap(20));
        openOverlay(ov);
    }

    /** A smaller button for rows of two or three: one line, its text shrinking to fit if it must. */
    private Button smallButton(String s, boolean primary) {
        Button b = button(s, primary);
        b.setTextSize(14);
        b.setPadding(dp(6), dp(8), dp(6), dp(8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMaxLines(1);
        b.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        return b;
    }

    /** Small buttons in rows: one row for up to three, else rows of two or three. */
    private void layoutButtons(LinearLayout grid, List<Button> buttons) {
        for (Button b : buttons) {
            if (b.getParent() instanceof ViewGroup) ((ViewGroup) b.getParent()).removeView(b);
        }
        grid.removeAllViews();
        int n = buttons.size(), per = n <= 3 ? n : n == 4 ? 2 : 3;
        for (int i = 0; i < n; i += per) {
            LinearLayout row = row();
            for (int k = i; k < Math.min(n, i + per); k++) row.addView(buttons.get(k), weight());
            grid.addView(row, gap(i == 0 ? 0 : 6));
        }
        grid.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }

    /**
     * The result screen's smaller buttons (G1): five more minutes of the session (for half an hour after, while its
     * frames are kept), {@code others} (tomorrow night, the cloud blur), merging it with other nights of the same sky
     * (offered once found, by the night a "Repeat tomorrow" session repeats when that's one), and the sessions page.
     */
    private void addMoreRow(LinearLayout col, final SessionController.Result r, boolean fromLibrary, List<Button> others) {
        final LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        final List<Button> buttons = new ArrayList<Button>();
        if (r != null && service != null && service.controller().canAddAfter()) {
            Button add = smallButton("Add 5 minutes", false);
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (service == null || !service.controller().canAddAfter()) {
                        toastish("Minutes can be added only within half an hour, while the frames are kept");
                        return;
                    }
                    toastish("Put the phone back as it was, screen-down: the 5 minutes are stacked with this photo");
                    startSession(0, Launch.addTo(r.session));
                }
            });
            buttons.add(add);
        }
        buttons.addAll(others);
        if (!fromLibrary) {
            Button lib = smallButton("Sessions", false);
            lib.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    page = PAGE_SESSIONS;
                    if (service != null) service.controller().clearResult();
                }
            });
            buttons.add(lib);
        }
        col.addView(grid, gap(6));
        layoutButtons(grid, buttons);
        if (r == null || r.trails || r.session.isEmpty()) return;
        // other nights of this sky, found off the main thread
        final String folder = r.session;
        final List<String> already = r.master != null ? new ArrayList<String>(r.master.sessions) : null;
        final File sroot = SessionController.sessionsRoot(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<SessionLibrary.Entry> all = SessionLibrary.list(sroot);
                SessionLibrary.Entry base = null;
                for (SessionLibrary.Entry e : all) if (e.folder().equals(folder)) base = e;
                if (base == null) return;
                final List<SessionLibrary.Entry> c = new ArrayList<SessionLibrary.Entry>();
                for (SessionLibrary.Entry e : SessionLibrary.mergeCandidates(base, all)) {
                    if (already == null || !already.contains(e.id)) c.add(e);
                }
                if (c.isEmpty()) return;
                SessionLibrary.Entry p = null;
                for (SessionLibrary.Entry e : c) if (e.folder().equals(r.repeatOf)) p = e;
                final SessionLibrary.Entry pick = p;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!grid.isAttachedToWindow()) return;
                        SessionLibrary.Entry one = pick != null ? pick : c.size() == 1 ? c.get(0) : null;
                        Button mb = smallButton(one != null && one.startMs > 0 ? "Merge with " + SessionController.nightLabel(one.startMs)
                                : "Merge\u2026", false);
                        mb.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                mergeBase = folder;
                                mergePick = pick != null ? pick.folder() : null;
                                page = PAGE_MERGE;
                                if (service != null) service.controller().clearResult();
                            }
                        });
                        // before the sessions button, after the rest
                        int at = buttons.size() > 0 && !buttons.get(buttons.size() - 1).getText().toString().equals("Sessions")
                                ? buttons.size() : Math.max(0, buttons.size() - 1);
                        buttons.add(at, mb);
                        layoutButtons(grid, buttons);
                    }
                });
            }
        }, "mergeable").start();
    }

    // ------------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------------

    /**
     * Lists the sessions whose frames are on the phone, never developed or kept after developing, with their size,
     * and deletes those frames only if Brandon says yes (or opens the sessions page to choose).
     */
    private void offerCleanup() {
        SessionController.Phase ph = service != null ? service.controller().status().phase : null;
        if (ph != null && ph != SessionController.Phase.IDLE && ph != SessionController.Phase.DONE && ph != SessionController.Phase.FAILED) {
            toastish("Wait until the session is finished");
            return;
        }
        final List<File> dirs = SessionController.unfinished(this);
        final List<SessionLibrary.Entry> kept = new ArrayList<SessionLibrary.Entry>();
        for (SessionLibrary.Entry e : SessionLibrary.list(SessionController.sessionsRoot(this))) {
            if (e.developed() && e.hasFrames) kept.add(e);
        }
        if (dirs.isEmpty() && kept.isEmpty()) {
            new AlertDialog.Builder(this).setMessage("No session frames are left on the phone. To free space, "
                    + "delete photos or videos you no longer need, or use Files > Clean.").setPositiveButton("OK", null).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        long total = 0;
        if (!dirs.isEmpty()) {
            sb.append("Never developed, so their frames are still on the phone:\n");
            for (File d : dirs) {
                long b = SessionController.sizeOf(d);
                total += b;
                sb.append("• ").append(sessionName(d)).append(": ").append(SessionController.unitCount(d)).append(" frames, ")
                        .append(SessionLibrary.gb(b)).append('\n');
            }
        }
        if (!kept.isEmpty()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("Developed, with their frames kept for merging and adding minutes:\n");
            for (SessionLibrary.Entry e : kept) {
                total += e.frameBytes;
                sb.append("• ").append(when(e)).append(": ").append(SessionLibrary.gb(e.frameBytes)).append('\n');
            }
        }
        sb.append("\nDelete all these frames to free ").append(SessionLibrary.gb(total)).append('?')
                .append(dirs.isEmpty() ? "" : " Sessions never developed can't be developed afterwards.")
                .append(kept.isEmpty() ? "" : " Developed sessions keep their photos.");
        new AlertDialog.Builder(this).setTitle("Free up space").setMessage(sb.toString())
                .setPositiveButton("Delete the frames", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        for (File d : dirs) SessionController.delete(d);
                        for (SessionLibrary.Entry e : kept) {
                            long b = e.frameBytes;
                            e.store.deleteBulk();
                            e.store.log("frames deleted by you to free space (" + SessionLibrary.gb(b) + "); the photos and masters stay");
                        }
                        toastish(SessionLibrary.gb(Math.max(0, freeBytes())) + " free now");
                        SessionController.Phase p = service != null ? service.controller().status().phase : null;
                        if (p == null || p == SessionController.Phase.IDLE) showHome();
                    }
                })
                .setNeutralButton("Choose…", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        SessionController.Phase p = service != null ? service.controller().status().phase : null;
                        if (p == null || p == SessionController.Phase.IDLE) openPage(PAGE_SESSIONS);
                    }
                })
                .setNegativeButton("Keep them", null).show();
    }

    /** "15 Oct, 21:30" from a session folder's name. */
    private static String sessionName(File dir) {
        String n = dir.getName();
        String id = n.startsWith("session_") ? n.substring(8) : n;
        if (id.length() > 15) id = id.substring(0, 15);
        try {
            Date d = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(id);
            return new SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(d);
        } catch (ParseException e) {
            return n;
        }
    }

    private long freeBytes() {
        try {
            return new android.os.StatFs(SessionController.sessionsRoot(this).getAbsolutePath()).getAvailableBytes();
        } catch (IllegalArgumentException e) {
            return -1;
        }
    }

    /** About what a session of this length needs before the camera is known: 25 MB frames of 6 s, and room to develop. */
    private static long roughNeedBytes(int durationSec) {
        return 25_000_000L * (durationSec / 6 + 2) + (400L << 20);
    }

    /** Plays the photo's video where the photo is, then shows the photo again; a tap stops it. */
    /** The result's Earth's turn (2.2): what it measured, its looping clip played over the photo, and its two shares. */
    private void addEarthTurn(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("The Earth's turn", 17, RED, true));
        if (!r.earthWords.isEmpty()) card.addView(text(r.earthWords, 13, RED_DIM, false), gap(6));
        LinearLayout row = row();
        Button play = smallButton("Play it", true);
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playVideo(r.earth, true);
            }
        });
        row.addView(play, weight());
        if (r.earthVideo != null) {
            Button sv = smallButton("Share video", false);
            sv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(r.earthVideo, "video/mp4", "Share the Earth's turn");
                }
            });
            row.addView(sv, weight());
        }
        if (r.earthWebp != null) {
            // an animated WebP: loops by itself in a message or a browser, as a GIF would, at a third of a GIF's size
            Button sg = smallButton("Share as GIF", false);
            sg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(r.earthWebp, "image/webp", "Share the Earth's turn");
                }
            });
            row.addView(sg, weight());
        }
        card.addView(row, gap(8));
        col.addView(card, gap(12));
        // a new one plays at once, once: the first look at the sky wheeling is the point of the mode
        if (r.endedMs > 0 && !r.name.equals(earthPlayed)) {
            earthPlayed = r.name;
            final File f = r.earth;
            col.post(new Runnable() {
                @Override
                public void run() {
                    playVideo(f, true);
                }
            });
        }
    }

    /** The result whose Earth's turn has played by itself (its name), so it plays once, not every time the screen is drawn. */
    private String earthPlayed = "";

    /**
     * The result's time lapse (2.5): what it is, played where the photo is, shared, and (while the night's frames are kept)
     * made again in another look. A new one plays by itself, once.
     */
    private void addTimeLapse(LinearLayout col, final SessionController.Result r, boolean canMake) {
        LinearLayout card = card();
        card.addView(text("Time lapse", 17, RED, true));
        if (!r.lapseWords.isEmpty()) card.addView(text(r.lapseWords, 13, RED_DIM, false), gap(6));
        LinearLayout row = row();
        Button play = smallButton("Play it", true);
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playVideo(r.lapse, false);
            }
        });
        row.addView(play, weight());
        if (r.lapseVideo != null) {
            Button sv = smallButton("Share video", false);
            sv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(r.lapseVideo, "video/mp4", "Share the time lapse");
                }
            });
            row.addView(sv, weight());
        }
        card.addView(row, gap(8));
        if (canMake) {
            card.addView(text("Make it again in another look (each one is saved in your gallery too):", 13, RED_DIM, false), gap(10));
            LinearLayout looks = row();
            final TimeLapse.Style cur = r.lapseStyle.isEmpty() ? null : TimeLapse.Style.parse(r.lapseStyle);
            for (final TimeLapse.Style st : TimeLapse.Style.values()) {
                Button b = smallButton(lapseLabel(st), st == cur);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (st == cur) playVideo(r.lapse, false);
                        else makeTimeLapse(st);
                    }
                });
                looks.addView(b, weight());
            }
            card.addView(looks, gap(6));
        }
        col.addView(card, gap(12));
        // a new one plays at once, once: the night wheeling past is the point of it
        if (r.lapseFresh) {
            r.lapseFresh = false;
            final File f = r.lapse;
            col.post(new Runnable() {
                @Override
                public void run() {
                    playVideo(f, false);
                }
            });
        }
    }

    /** Makes the result's time lapse in {@code style} (2.5), as a job of the service: it reads every frame of the night again. */
    private void makeTimeLapse(TimeLapse.Style style) {
        prefs.setLapseStyle(style.id);
        startService(new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_LAPSE)
                .putExtra(CaptureService.EXTRA_STYLE, style.id));
    }

    /**
     * The result's Mission Replay (2.4): the GIF playing (as it will in a message), opened full size by a tap, and
     * shared. A phone that can't play GIFs here shows its first picture.
     */
    private void addReplay(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Mission Replay", 17, RED, true));
        card.addView(text("The whole night as a GIF: the frames adding up, the targets locked, a zoom into each close-up. Saved in "
                + "your gallery; it loops in any message.", 13, RED_DIM, false), gap(6));
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setContentDescription("Mission Replay");
        boolean shown = false;
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                android.graphics.drawable.Drawable d = android.graphics.ImageDecoder.decodeDrawable(
                        android.graphics.ImageDecoder.createSource(r.replay));
                iv.setImageDrawable(d);
                if (d instanceof android.graphics.drawable.AnimatedImageDrawable) ((android.graphics.drawable.AnimatedImageDrawable) d).start();
                shown = true;
            } catch (IOException | RuntimeException e) {
                shown = false;
            }
        }
        if (!shown) {
            Bitmap b = BitmapFactory.decodeFile(r.replay.getPath());
            if (b != null) {
                iv.setImageBitmap(b);
                shown = true;
            }
        }
        if (shown) {
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (r.replayGif != null) view(r.replayGif, "image/gif");
                }
            });
            card.addView(iv, gap(8));
        }
        if (r.replayGif != null) {
            Button share = smallButton("Share the GIF", true);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(r.replayGif, "image/gif", "Share the Mission Replay");
                }
            });
            card.addView(share, gap(8));
        }
        col.addView(card, gap(12));
    }

    /**
     * The result's Deep Space Zoom (2.4): its close-ups side by side, each opened full size by a tap, and all of them
     * shared at once; or, with none, why.
     */
    private void addDeepZoom(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Deep Space Zoom", 17, RED, true));
        if (r.zooms.isEmpty()) {
            card.addView(text(r.zoomWords, 13, RED_DIM, false), gap(6));
            col.addView(card, gap(12));
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < r.zooms.size(); i++) {
            if (i > 0) names.append(i == r.zooms.size() - 1 ? " and " : ", ");
            names.append(r.zooms.get(i).title);
        }
        card.addView(text((r.zooms.size() == 1 ? "A close-up of " : "Close-ups of ") + names + ", sharper than the photo: drizzled "
                + "again from your own frames, the stars drawn back crisp. Tap one to see it.", 13, RED_DIM, false), gap(6));
        LinearLayout row = row();
        final ArrayList<Uri> uris = new ArrayList<Uri>();
        for (final SessionController.ZoomShot z : r.zooms) {
            if (z.uri != null) uris.add(z.uri);
            Bitmap b = z.small != null ? BitmapFactory.decodeFile(z.small.getPath()) : null;
            if (b == null) continue;
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(b);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setContentDescription(z.title);
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (z.uri != null) view(z.uri);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(110), 1f);
            lp.rightMargin = dp(6);
            row.addView(iv, lp);
        }
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        if (!uris.isEmpty()) {
            Button share = smallButton(uris.size() == 1 ? "Share the close-up" : "Share the close-ups", false);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (uris.size() == 1) {
                        share(uris.get(0), "image/jpeg", "Share the close-up");
                        return;
                    }
                    try {
                        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg")
                                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(i, "Share the close-ups"));
                    } catch (RuntimeException e) {
                        toastish("No app can share them");
                    }
                }
            });
            card.addView(share, gap(8));
        }
        col.addView(card, gap(12));
    }

    /** Whether the X-Ray Vision card shows all its things (else the first few). */
    private boolean xrayAll;
    /** The pulsars' beats playing (null if not), and whose: X-Ray Vision's ("xray") or Earth's Address's ("map", 2.6). */
    private SongPlayer beats;
    private String beatsOf = "";
    /** Seconds of each pulsar's beat, and of quiet after it. */
    private static final double BEAT_EACH = 4.0, BEAT_GAP = 0.8;

    /**
     * The result's X-Ray Vision (2.5): the photo as an X-ray film with the black holes, neutron stars, exploded stars and
     * stars with planets in it marked (a tap opens it full size), each one's story, the pulsars to hear (a click for every
     * sweep of the beam, as radio telescopes hear them); with nothing on the list in the photo, what was up in the sky.
     */
    private void addXRay(LinearLayout col, final SessionController.Result r) {
        SessionController.SongSource src = r.songFrom;
        final List<XRayVision.Spot> all;
        try {
            all = XRayVision.find(src.sol, src.jdUtc, src.sky, src.crop[0], src.crop[1], src.crop[2], src.crop[3],
                    java.util.TimeZone.getDefault());
        } catch (RuntimeException e) {
            return;
        }
        if (all.isEmpty()) return;
        int in = XRayVision.inPhoto(all);
        LinearLayout card = card();
        card.addView(text("X-Ray Vision", 17, RED, true));
        card.addView(text(in == 0 ? "None of the black holes, dead stars and planet hosts NASA's telescopes watch is in this photo. Up "
                + "in your sky when you took it, to aim at next time:" : "Your photo as NASA's X-ray, radio and planet-hunting "
                + "telescopes see it: " + XRayVision.summary(all) + ". No camera can see them, but they're right there, marked where "
                + "they are." + (r.xray != null && r.xrayUri != null ? " Tap the picture to see it full size." : ""), 13, RED_DIM, false), gap(6));
        Bitmap pic = r.xray != null ? BitmapFactory.decodeFile(r.xray.getPath()) : null;
        if (pic != null) {
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageBitmap(pic);
            iv.setContentDescription("X-Ray Vision: " + r.xrayWords);
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (r.xrayUri != null) view(r.xrayUri);
                }
            });
            card.addView(iv, gap(8));
        }
        final int shown = xrayAll ? all.size() : Math.min(all.size(), Math.max(1, Math.min(3, in == 0 ? 3 : in)));
        for (int i = 0; i < shown; i++) xrayThing(card, all.get(i));
        if (shown < all.size()) {
            final LinearLayout box = card;
            final List<XRayVision.Spot> rest = all.subList(shown, all.size());
            final Button more = smallButton("Show all " + all.size(), false);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    xrayAll = true;
                    int at = box.indexOfChild(v);
                    box.removeView(v);
                    for (XRayVision.Spot s : rest) {
                        xrayThing(box, s, at);
                        at += 2;
                    }
                }
            });
            card.addView(more, gap(8));
        }
        final List<XRayVision.Spot> pulsars = XRayVision.toHear(all);
        LinearLayout row = row();
        if (r.xrayUri != null) {
            Button share = smallButton("Share the X-ray", false);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(r.xrayUri, "image/jpeg", "Share X-Ray Vision");
                }
            });
            row.addView(share, weight());
        }
        if (!pulsars.isEmpty()) {
            final String label = pulsars.size() == 1 ? "Hear the pulsar" : "Hear the pulsars";
            final Button hear = smallButton(beats != null && "xray".equals(beatsOf) ? "Stop" : label, true);
            hear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playBeats(pulsars, hear, label);
                }
            });
            row.addView(hear, weight());
        }
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        if (!pulsars.isEmpty()) {
            card.addView(text("Pulsars are dead stars spinning like lighthouses. Radio telescopes hear each sweep of the beam as a click; "
                    + (in > 0 && pulsars.get(0).inPhoto ? "these are the ones in your photo." : "these were up in your sky."), 12, RED_DIM,
                    false), gap(4));
        }
        col.addView(card, gap(12));
    }

    // ------------------------------------------------------------------------------------------------
    // The 2.6 extras: Cosmic Ray Hunter, Earth's Address, Postcard from Another World

    /** A 2.6 extra's picture in its card ({@code f}: the session's copy), opened full size from the gallery by a tap. */
    private void extraPicture(LinearLayout card, File f, final Uri uri, String description) {
        if (f == null) return;
        Bitmap pic = BitmapFactory.decodeFile(f.getPath());
        if (pic == null) return;
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(pic);
        iv.setContentDescription(description);
        iv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (uri != null) view(uri);
            }
        });
        card.addView(iv, gap(8));
    }

    /** Its Share button (and whatever else goes in the row), when the gallery has the picture. */
    private LinearLayout extraShare(LinearLayout card, final Uri uri, String label, final String title) {
        LinearLayout row = row();
        if (uri != null) {
            Button share = smallButton(label, false);
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    share(uri, "image/jpeg", title);
                }
            });
            row.addView(share, weight());
        }
        return row;
    }

    /**
     * The result's Cosmic Ray Hunter (2.6): the particles from space that went through the camera's chip while it looked
     * at the sky (each lights a few pixels in one frame only, so the photo never shows them), the brightest under the
     * microscope, and what they are.
     */
    private void addCosmic(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Cosmic Ray Hunter", 17, RED, true));
        String lead = r.cosmicHits == 0
                ? "No particles from space this time. They come when they like: the longer the night, the more you catch."
                : (r.cosmicHits == 1 ? "A particle from space" : r.cosmicHits + " particles from space") + " went straight through your "
                + "camera's chip while it looked at the sky. Each lit a few pixels in one frame only, so your photo never shows them: "
                + "here they are, under the microscope." + (r.cosmic != null && r.cosmicUri != null ? " Tap to see it full size." : "");
        card.addView(text(lead, 13, RED_DIM, false), gap(6));
        extraPicture(card, r.cosmic, r.cosmicUri, "Cosmic Ray Hunter: " + r.cosmicWords);
        if (!r.cosmicWords.isEmpty() && r.cosmicHits > 0) card.addView(text(r.cosmicWords + ".", 12, RED_DIM, false), gap(6));
        card.addView(text("Most are muons, made when cosmic rays (atoms flung across the galaxy by exploding stars) smash into the top of "
                + "the air: about one goes through your fingernail every minute. A straight track is one that came in at an angle; a curly "
                + "worm is an electron a gamma ray knocked loose.", 12, RED_DIM, false), gap(6));
        LinearLayout row = extraShare(card, r.cosmicUri, "Share the particles", "Share Cosmic Ray Hunter");
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        col.addView(card, gap(12));
    }

    /**
     * The result's Earth's Address (2.6): the pulsar map to the Sun that the Pioneers and Voyagers carry, redrawn for the
     * night round the photo; its pulsars to hear, ticking as they did that night.
     */
    private void addAddress(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Earth's Address", 17, RED, true));
        card.addView(text("The map to our Sun that Pioneer 10 and 11 and both Voyagers carry out of the Solar System, for whoever finds "
                + "them: 14 pulsars (dead stars that tick like clocks), each line as long as it is far, its marks how fast it ticks, in "
                + "binary. Pulsars slow down, so the map tells the time too: here it is redrawn for your night, round your photo."
                + (r.addressUri != null ? " Tap to see it full size." : ""), 13, RED_DIM, false), gap(6));
        extraPicture(card, r.address, r.addressUri, "Earth's Address: " + r.addressWords);
        if (!r.addressWords.isEmpty()) {
            card.addView(text(r.addressWords.substring(0, 1).toUpperCase(Locale.US) + r.addressWords.substring(1)
                    + ": the blue digits.", 12, RED_DIM, false), gap(6));
        }
        LinearLayout row = extraShare(card, r.addressUri, "Share the map", "Share Earth's Address");
        final List<GoldenRecord.Mark> marks = addressMarks(r);
        if (!marks.isEmpty()) {
            final String label = "Hear its pulsars";
            final Button hear = smallButton(beats != null && "map".equals(beatsOf) ? "Stop" : label, true);
            hear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playMap(marks, hear, label);
                }
            });
            row.addView(hear, weight());
        }
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        col.addView(card, gap(12));
    }

    /** The map's pulsars for the result's photo, those in it first, then those up that night (none: not known). */
    private static List<GoldenRecord.Mark> addressMarks(SessionController.Result r) {
        SessionController.SongSource src = r.songFrom;
        try {
            List<GoldenRecord.Mark> all = src != null
                    ? GoldenRecord.marks(src.sol, src.jdUtc, src.sky, src.crop[0], src.crop[1], src.crop[2], src.crop[3])
                    : GoldenRecord.marks(null, com.brandon.nightsky.processing.Astro.jdUtc(r.startedMs > 0 ? r.startedMs : System.currentTimeMillis()),
                    null, 0, 0, 0, 0);
            return GoldenRecord.toHear(all);
        } catch (RuntimeException e) {
            return new ArrayList<GoldenRecord.Mark>();
        }
    }

    /** Seconds of each of the map's pulsars, and quiet after it: 14 of them, so shorter than X-Ray Vision's few. */
    private static final double MAP_EACH = 2.6, MAP_GAP = 0.5;

    /** The map's pulsars one after another (the button says which is ticking); a second tap stops them. */
    private void playMap(final List<GoldenRecord.Mark> ms, final Button b, final String label) {
        if (beats != null) {
            // its own stop; X-Ray Vision's pulsars playing are stopped for these instead
            boolean mine = "map".equals(beatsOf);
            stopBeats();
            if (mine) {
                b.setText(label);
                return;
            }
        }
        stopSong();
        final SongPlayer pl = new SongPlayer(GoldenRecord.tour(ms, MAP_EACH, MAP_GAP, StarSong.RATE), StarSong.RATE);
        if (!pl.start()) {
            toastish("The phone wouldn't play it");
            return;
        }
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) toastish("Turn the volume up to hear the pulsars!");
        beats = pl;
        beatsOf = "map";
        b.post(new Runnable() {
            @Override
            public void run() {
                if (beats != pl || pl.ended()) {
                    if (beats == pl) beats = null;
                    b.setText(label);
                    return;
                }
                int k = (int) Math.max(0, Math.min(ms.size() - 1, Math.floor(pl.position() / (MAP_EACH + MAP_GAP))));
                GoldenRecord.Mark m = ms.get(k);
                String who = m.p.nick.isEmpty() ? m.p.name : Character.toUpperCase(m.p.nick.charAt(0)) + m.p.nick.substring(1);
                b.setText(who + ": " + XRayVision.spinWords(1 / m.seconds) + " \u00b7 stop");
                b.postDelayed(this, 150);
            }
        });
    }

    /** The result's meteor highlights (3.6): each meteor kept in the photo, cut out and enlarged, with when and what it was. */
    private void addMeteors(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Meteor highlights", 17, RED, true));
        card.addView(text((r.meteorsWords.isEmpty() ? "The meteors caught in your photo" : r.meteorsWords)
                + " Each one cut out of the photo and enlarged, with the moment it flew." + (r.meteorsUri != null ? " Tap to see it full size." : ""),
                13, RED_DIM, false), gap(6));
        extraPicture(card, r.meteors, r.meteorsUri, "Meteor highlights: " + r.meteorsWords);
        LinearLayout row = extraShare(card, r.meteorsUri, "Share the meteors", "Share the meteor highlights");
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        // the shower picture (3.10): the whole night's meteors on one map of the sky, pointing back to where they came from
        if (ShowerActivity.offered(this, r.session)) {
            Button sp = smallButton("Make the shower picture", false);
            sp.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ShowerActivity.open(MainActivity.this, r.session);
                }
            });
            card.addView(sp, gap(8));
        }
        col.addView(card, gap(12));
    }

    /** The result's Postcard from Another World (2.6): the night's sky from a planet round another star, and its message home. */
    private void addPostcard(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Postcard from Another World", 17, RED, true));
        card.addView(text("Your night sky as it looks from " + (r.postcardFrom.isEmpty() ? "a planet round another star" : r.postcardFrom
                + ", a planet round another star") + ": the stars shifted, the constellations pulled out of shape, and our Sun just one "
                + "star among the rest." + (r.postcardUri != null ? " Tap to see it full size." : ""), 13, RED_DIM, false), gap(6));
        extraPicture(card, r.postcard, r.postcardUri, "Postcard from " + r.postcardFrom);
        if (!r.postcardWords.isEmpty()) card.addView(text("\u201c" + r.postcardWords + "\u201d", 13, RED, false), gap(6));
        LinearLayout row = extraShare(card, r.postcardUri, "Send the postcard", "Share the postcard");
        if (row.getChildCount() > 0) card.addView(row, gap(8));
        col.addView(card, gap(12));
    }

    private void xrayThing(LinearLayout card, XRayVision.Spot s) {
        xrayThing(card, s, -1);
    }

    /** One thing's line (where it is) and story, at {@code at} in the card (-1: at its end). */
    private void xrayThing(LinearLayout card, XRayVision.Spot s, int at) {
        TextView head = text(s.head, 14, s.inPhoto ? RED : RED_DIM, true);
        TextView words = text(s.words, 12, RED_DIM, false);
        if (at < 0) {
            card.addView(head, gap(10));
            card.addView(words, gap(2));
        } else {
            card.addView(head, at, gap(10));
            card.addView(words, at + 1, gap(2));
        }
    }

    /** The pulsars' beats one after another (the button says which is playing); a second tap stops them. */
    private void playBeats(final List<XRayVision.Spot> ps, final Button b, final String label) {
        if (beats != null) {
            // its own stop; Earth's Address's pulsars playing are stopped for these instead
            boolean mine = "xray".equals(beatsOf);
            stopBeats();
            if (mine) {
                b.setText(label);
                return;
            }
        }
        stopSong();
        final SongPlayer pl = new SongPlayer(XRayVision.tour(ps, BEAT_EACH, BEAT_GAP, StarSong.RATE), StarSong.RATE);
        if (!pl.start()) {
            toastish("The phone wouldn't play it");
            return;
        }
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) toastish("Turn the volume up to hear the pulsars!");
        beats = pl;
        beatsOf = "xray";
        b.post(new Runnable() {
            @Override
            public void run() {
                if (beats != pl || pl.ended()) {
                    if (beats == pl) beats = null;
                    b.setText(label);
                    return;
                }
                int k = (int) Math.max(0, Math.min(ps.size() - 1, Math.floor(pl.position() / (BEAT_EACH + BEAT_GAP))));
                XRayVision.Thing t = ps.get(k).what;
                b.setText(t.name + ": " + XRayVision.spinWords(t.spinsPerSecond) + " \u00b7 stop");
                b.postDelayed(this, 150);
            }
        });
    }

    private void stopBeats() {
        SongPlayer p = beats;
        beats = null;
        if (p != null) p.stop();
    }

    /** Whether the Deep Space Network card shows all its lines (else the first few). */
    private boolean networkAll;

    /**
     * The result's Deep Space Network (2.4): where the Voyagers, New Horizons, the Pioneers, Webb's L2 and Pluto were when
     * the photo was taken (in it, up in the sky, or below the horizon), how far, and how long a radio message takes;
     * those in the photo first, the rest behind "Show all".
     */
    private void addNetwork(LinearLayout col, final SessionController.Result r) {
        SessionController.SongSource src = r.songFrom;
        List<DeepSpace.Contact> all;
        try {
            all = DeepSpace.network(src.sol, src.jdUtc, src.sky, src.crop[0], src.crop[1], src.crop[2], src.crop[3],
                    java.util.TimeZone.getDefault());
        } catch (RuntimeException e) {
            return;
        }
        if (all.isEmpty()) return;
        LinearLayout card = card();
        card.addView(text("Deep Space Network", 17, RED, true));
        int inPhoto = 0;
        for (DeepSpace.Contact c : all) if (c.inPhoto) inPhoto++;
        card.addView(text(inPhoto == 0 ? "Where the farthest things people have made were when you took this photo. None was in it "
                + "this time; aim where one is up to catch it." : inPhoto == 1 ? "One of the farthest things people have made is in "
                + "this photo. You can't see it, but it's there:" : inPhoto + " of the farthest things people have made are in this "
                + "photo. You can't see them, but they're there:", 13, RED_DIM, false), gap(6));
        final int shown = networkAll ? all.size() : Math.max(2, inPhoto);
        for (int i = 0; i < all.size() && i < shown; i++) contact(card, all.get(i));
        if (shown < all.size()) {
            final LinearLayout box = card;
            final List<DeepSpace.Contact> rest = all.subList(shown, all.size());
            final Button more = smallButton("Show all " + all.size(), false);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    networkAll = true;
                    box.removeView(more);
                    for (DeepSpace.Contact c : rest) contact(box, c);
                }
            });
            card.addView(more, gap(8));
        }
        col.addView(card, gap(12));
    }

    private void contact(LinearLayout card, DeepSpace.Contact c) {
        card.addView(text(c.head, 14, c.inPhoto ? RED : RED_DIM, true), gap(10));
        card.addView(text(c.words, 12, RED_DIM, false), gap(2));
    }

    // ------------------------------------------------------------------------------------------------
    // Hear the Stars (2.3)
    // ------------------------------------------------------------------------------------------------

    /** The song playing where the photo is (null if none), and how to stop it. */
    private Runnable songStop;
    /** The last song's sound, kept for playing it again (made from {@link #songPcmOf}). */
    private volatile short[] songPcm;
    private volatile List<StarSong.Note> songPcmOf;
    /** The song's video being made (null if none), and the button that shows how far it has got. */
    private Thread songJob;
    private Button songShare;
    private String songJobText = "";

    /** The photo played as music: a line sweeps across it, each star rings as it's reached; and the song as a video to share. */
    private void addSong(LinearLayout col, final SessionController.Result r) {
        LinearLayout card = card();
        card.addView(text("Hear the Stars", 17, RED, true));
        card.addView(text(songWords(r.song), 13, RED_DIM, false), gap(6));
        LinearLayout row = row();
        Button play = smallButton("Hear it", true);
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playSong(r);
            }
        });
        row.addView(play, weight());
        final Button sv = smallButton(songJob != null ? songJobText : "Share the song", false);
        sv.setEnabled(songJob == null);
        songShare = sv;
        sv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareSong(r);
            }
        });
        row.addView(sv, weight());
        card.addView(row, gap(8));
        col.addView(card, gap(12));
    }

    /** What the song is made of, in words. */
    static String songWords(List<StarSong.Note> notes) {
        int stars = 0, mine = 0, objects = 0;
        List<String> big = new ArrayList<String>();
        boolean milky = false;
        for (StarSong.Note n : notes) {
            if ("star".equals(n.kind)) stars++;
            else if ("mine".equals(n.kind)) mine++;
            else if ("object".equals(n.kind)) objects++;
            else if ("milky".equals(n.kind)) milky = true;
            else if (("planet".equals(n.kind) || "moon".equals(n.kind)) && !n.name.isEmpty() && big.size() < 3) big.add(n.name);
        }
        List<String> parts = new ArrayList<String>();
        if (stars > 0) parts.add(String.format(Locale.US, "%d star%s", stars, stars == 1 ? "" : "s"));
        parts.addAll(big);
        if (objects > 0) parts.add(objects == 1 ? "a galaxy or nebula" : objects + " galaxies, clusters and nebulae");
        if (milky) parts.add("the Milky Way");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) b.append(i == parts.size() - 1 ? " and " : ", ");
            b.append(parts.get(i));
        }
        String what = b.length() > 0 ? b.toString() : "The sky";
        String out = what + " turned into music. A line sweeps across the photo and each star sings as it's reached: blue stars high, "
                + "red stars low, the brightest loudest.";
        if (mine > 0) out += mine == 1 ? " The star you named sparkles." : " The " + mine + " stars you named sparkle.";
        return out;
    }

    /** The song's sound (made once for its notes; on the calling thread, never the screen's). */
    private short[] songPcm(List<StarSong.Note> notes) {
        if (songPcmOf == notes && songPcm != null) return songPcm;
        short[] pcm = StarSong.render(notes);
        songPcm = pcm;
        songPcmOf = notes;
        return pcm;
    }

    /** Plays the song where the photo is, the photo lighting up as it goes, until it ends or is tapped. */
    private void playSong(final SessionController.Result r) {
        if (service == null || songStop != null) return;
        stopBeats();
        final SessionController ctl = service.controller();
        final Bitmap pic = ctl.songPicture();
        if (pic == null || zoom == null) {
            toastish("The photo isn't there any more");
            return;
        }
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) toastish("Turn the volume up to hear the stars!");
        // a moment to tune up (the sound is made the first time), then the show
        songStop = new Runnable() {
            @Override
            public void run() {
                songStop = null;
            }
        };
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<StarSong.Note> notes = null;
                short[] pcm = null;
                try {
                    notes = ctl.song(r);
                    if (notes != null) pcm = songPcm(notes);
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "the song couldn't be made: " + e);
                }
                final List<StarSong.Note> fn = notes;
                final short[] fp = pcm;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        boolean wanted = songStop != null;
                        songStop = null;
                        // the app was left (or the screen changed) while it tuned up: no show
                        if (!wanted || !visible) return;
                        if (fn == null) {
                            toastish("The song couldn't be made");
                            return;
                        }
                        startSong(pic, fn, fp);
                    }
                });
            }
        }, "nightsky-song-tune").start();
    }

    private void startSong(Bitmap pic, List<StarSong.Note> notes, short[] pcm) {
        if (zoom == null || !(zoom.getParent() instanceof ViewGroup) || songStop != null) return;
        final ViewGroup parent = (ViewGroup) zoom.getParent();
        final View photo = zoom;
        final SongView sv = new SongView(this, pic, notes);
        parent.addView(sv, parent.indexOfChild(photo), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        photo.setVisibility(View.GONE);
        SongPlayer player = pcm != null ? new SongPlayer(pcm, StarSong.RATE) : null;
        if (player != null && !player.start()) {
            player = null;
            toastish("The phone wouldn't play the sound: the stars light up anyway");
        }
        final SongPlayer fp = player;
        final Runnable done = new Runnable() {
            boolean once;

            @Override
            public void run() {
                if (once) return;
                once = true;
                if (fp != null) fp.stop();
                if (songStop == this) songStop = null;
                parent.removeView(sv);
                photo.setVisibility(View.VISIBLE);
            }
        };
        songStop = done;
        sv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                done.run();
            }
        });
        sv.play(fp, done);
    }

    private void stopSong() {
        Runnable s = songStop;
        if (s != null) s.run();
        songStop = null;
        stopBeats();
    }

    /** The song as a video with its sound: made once (a few seconds), saved in the gallery, then shared. */
    private void shareSong(final SessionController.Result r) {
        if (r.songVideo != null) {
            share(r.songVideo, "video/mp4", "Share the song of the stars");
            return;
        }
        if (service == null || songJob != null) return;
        final SessionController ctl = service.controller();
        final Bitmap pic = ctl.songPicture();
        if (pic == null) {
            toastish("The photo isn't there any more");
            return;
        }
        final android.content.Context app = getApplicationContext();
        songProgress("Making the video…");
        songJob = new Thread(new Runnable() {
            @Override
            public void run() {
                File mp4 = new File(app.getCacheDir(), "song.mp4");
                try {
                    List<StarSong.Note> notes = ctl.song(r);
                    if (notes == null) throw new IOException("the photo has no song");
                    short[] pcm = songPcm(notes);
                    long t0 = android.os.SystemClock.elapsedRealtime();
                    String note = SongVideo.make(Mp4Writer.factory, pic, notes, pcm, mp4, new SongVideo.Progress() {
                        @Override
                        public void at(final float share) {
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (songJob != null) songProgress(String.format(Locale.US, "Making the video: %d%%", Math.round(100 * share)));
                                }
                            });
                        }
                    });
                    android.util.Log.i("NightSky", String.format(Locale.US, "the song's video: %s in %.1f s", note,
                            (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0));
                    final Uri u = MediaSaver.saveVideo(app, mp4, (r.name.isEmpty() ? "NightSky" : r.name) + "_song", new Date());
                    r.songVideo = u;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            songJob = null;
                            songProgress(null);
                            share(u, "video/mp4", "Share the song of the stars");
                        }
                    });
                } catch (final IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "the song's video wasn't made: " + e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            songJob = null;
                            songProgress(null);
                            toastish("The video couldn't be made: " + e.getMessage());
                        }
                    });
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    mp4.delete();
                }
            }
        }, "nightsky-song-video");
        songJob.start();
    }

    /** The share button's words while the video is made ({@code text}), or as it was (null). */
    private void songProgress(String text) {
        songJobText = text != null ? text : "";
        Button b = songShare;
        if (b == null) return;
        b.setText(text != null ? text : "Share the song");
        b.setEnabled(text == null);
    }

    private void share(Uri uri, String type, String title) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, title));
        } catch (RuntimeException e) {
            toastish("No app can share it");
        }
    }

    private void playVideo(File f) {
        playVideo(f, false);
    }

    /** Plays {@code f} where the photo is, until it ends ({@code loop}: until it's tapped), an error, or a tap. */
    private void playVideo(File f, final boolean loop) {
        if (zoom == null || !(zoom.getParent() instanceof ViewGroup) || !f.isFile()) {
            toastish("The video isn't there any more");
            return;
        }
        final ViewGroup parent = (ViewGroup) zoom.getParent();
        final View photo = zoom;
        final FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(BG);
        final VideoView vv = new VideoView(this);
        box.addView(vv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        parent.addView(box, parent.indexOfChild(photo), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        photo.setVisibility(View.GONE);
        final Runnable done = new Runnable() {
            boolean once;

            @Override
            public void run() {
                if (once) return;
                once = true;
                vv.stopPlayback();
                parent.removeView(box);
                photo.setVisibility(View.VISIBLE);
            }
        };
        vv.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                done.run();
            }
        });
        vv.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                done.run();
                toastish("The video couldn't be played");
                return true;
            }
        });
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                done.run();
            }
        });
        if (loop) {
            vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    mp.setLooping(true);
                }
            });
        }
        vv.setVideoPath(f.getPath());
        vv.start();
    }

    private void view(Uri uri) {
        view(uri, "image/jpeg");
    }

    private void view(Uri uri, String mime) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (RuntimeException e) {
            toastish("No app can open the photo");
        }
    }

    private void confirm(String msg, final Runnable yes) {
        new AlertDialog.Builder(this).setMessage(msg).setPositiveButton("Yes", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                yes.run();
            }
        }).setNegativeButton("No", null).show();
    }

    private void toastish(String msg) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(16), dp(20), dp(20));
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout l = column();
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(RED_DARK);
        g.setStroke(dp(1), RED_DIM);
        g.setCornerRadius(dp(12));
        l.setBackground(g);
        return l;
    }

    private View spacer() {
        return new View(this);
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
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
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s.toUpperCase(Locale.US), 12, RED_DIM, true);
        t.setLetterSpacing(0.12f);
        return t;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{RED_SEL, primary ? Color.BLACK : RED}));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_pressed}, {}},
                    new int[]{RED_DARK, 0xFFB71C1C, RED}));
        } else {
            g.setColor(RED_DARK);
            g.setStroke(dp(1), RED_DIM);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    private Button chip(String s, boolean selected) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setStateListAnimator(null);
        b.setPadding(dp(4), dp(10), dp(4), dp(10));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        styleChip(b, selected);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(selected ? RED_SEL : BG);
        g.setStroke(dp(selected ? 2 : 1), selected ? RED : RED_DIM);
        b.setBackground(g);
        b.setTextColor(selected ? 0xFFFFCDD2 : RED_DIM);
        b.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private SeekBar seek(int value) {
        SeekBar s = new SeekBar(this);
        s.setMax(100);
        s.setProgress(value);
        s.setProgressTintList(ColorStateList.valueOf(RED));
        s.setThumbTintList(ColorStateList.valueOf(RED));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(RED_DIM));
        s.setPadding(dp(8), dp(12), dp(8), dp(12));
        return s;
    }

    private CheckBox check(String s, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextColor(RED);
        c.setTextSize(15);
        c.setChecked(on);
        c.setButtonTintList(ColorStateList.valueOf(RED));
        return c;
    }

    private ProgressBar progress() {
        ProgressBar p = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(ColorStateList.valueOf(RED));
        p.setIndeterminateTintList(ColorStateList.valueOf(RED));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(RED_DARK));
        return p;
    }

    @SuppressWarnings("unused")
    private static boolean empty(String s) {
        return TextUtils.isEmpty(s);
    }
}
