package com.brandon.nightsky;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Constellations;
import com.brandon.nightsky.processing.Figures;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.MeteorWatch;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tonight;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Meteor Watch on the Sky tab (3.10), the screen part. While a big meteor shower is on, a Meteors chip sits under the
 * top bar. It opens the watch's panel: what to expect tonight, how dark your sky is (a sky reading, the stars you count
 * in Orion's box, or a guess), how cloudy, and Start. While you watch, the screen goes red and dim and the tally sits
 * at the top. Each time a meteor flies you swipe the window along it, the way it went: the swipe becomes a meteor on
 * the sky, its shower's name ("Geminid! It flew out of Gemini..."), a chime and a Sky Hunt card. Pressing and holding
 * the sky just after makes it a fireball. At the end comes the night's card: your count, your ZHR against the IMO's,
 * your best quarter hour, and a chart of your meteors, saved with the meteors' list.
 * <p>
 * The sums are {@link MeteorWatch}'s. This hangs on the Sky Window from one line in its build: it puts its own views
 * over the window, hears the window's touches before the window does (only while a watch is on, and only the ones
 * that slide), draws on the window's own overlay (so the meteors move with the sky in the very same frame) and follows
 * the screen's pause and resume through the activity's lifecycle callbacks.
 */
final class MeteorWatchUi implements View.OnTouchListener {
    /** The watch, in the app's own files; the screen's own few settings. */
    static final String FILE = "meteor-watch.json", PREFS = "meteor_watch";
    /** The screen's brightness while watching with red on: dim, so your eyes stay used to the dark. */
    static final float DIM = 0.06f;
    /** Red mode's own brightness (as the Sky Window sets it), for when the watch ends with red still on. */
    static final float RED = NightRed.BRIGHTNESS; // 3.12 Red after dark: a tenth (was 0.15)
    /** A meteor's words stay this long (ms); the tally is looked at again this often (ms). */
    static final long RESULT_MS = 8000, TICK_MS = 15_000L;
    /** A fireball's press is held at least this long (ms), this near the meteor just swiped (dp): a thumb resting on the glass isn't one. */
    static final long HOLD_MS = 600;
    static final float HOLD_DP = 64;
    /** Away from the Sky tab longer than this in a watch: asked whether you were still watching (ms). */
    static final long AWAY_MS = 20 * 60_000L;
    /** A watch left on this long is over (ms). */
    static final long LONGEST_MS = 14 * 3600_000L;
    /** The cloud choices: the share of the sky hidden. */
    static final double[] CLOUDS = {0, 0.1, 0.25, 0.5};
    static final String[] CLOUD_WORDS = {"Clear", "A few", "A quarter", "Half"};
    /** The guesses' words, kept with the darkness. */
    static final String CITY_HOW = "you picked a city sky", SUBURB_HOW = "you picked a suburban sky",
            COUNTRY_HOW = "you picked a dark country sky", GUESS_HOW = "a guess: a suburb";
    static final int GOLD = SkyWindowActivity.GOLD, WHITE = SkyWindowActivity.WHITE, GREY = SkyWindowActivity.GREY,
            DIMMED = SkyWindowActivity.DIM, GREEN = SkyWindowActivity.GREEN, LINE = SkyWindowActivity.LINE, CARD = SkyWindowActivity.CARD;
    /** A fireball's colour, a lone meteor's, and one asked about (and Orion's box). */
    static final int FIRE = 0xFFFFAB40, LONE = 0xFFCFD8DC, ASK = 0xFF80DEEA;
    static final String HOW = "Lie back and look up. When a meteor flies, hold the phone up to where it was and swipe along "
            + "it the way it went, from where it began to where it ended. Brighter than Venus? Press and hold its line just "
            + "after: a fireball!";

    final SkyWindowActivity a;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();
    final SharedPreferences prefs;
    final float slop;

    /** The watch: going, or the last one (null: none yet). */
    MeteorWatch.Watch watch;
    /** When the Sky tab was left in a watch (0: it wasn't), and when the watch was last written down. */
    long leftMs, savedAt;
    /** Red was on before the watch turned it on (so it stays on after). */
    boolean redBefore;
    /** The showers worth a watch now. */
    List<MeteorShowers.Shower> showers = new ArrayList<MeteorShowers.Shower>();
    boolean chipLit;

    /** Before a watch: the darkness picked (NaN: none yet) and how, the clouds and whether you picked them. */
    double pickLm = Double.NaN, pickK = 0;
    String pickHow = "";
    boolean pickedK;
    /** A sky reading made here in the last three hours (NaN: none) and when; the forecast's cloud now (NaN: none). */
    double readingLm = Double.NaN, forecastK = Double.NaN;
    long readingMs;
    boolean extrasRead;

    /** The latest meteor told about, its radiant (drawn while its words show) and until when (uptime ms). */
    MeteorWatch.Meteor shown;
    double[] shownRadiant, askRadiant;
    long shownUntil;
    boolean resultUp;
    Runnable onYes, onNo;
    long endArmed;

    /** Counting Orion's stars: for the watch going on, how many so far, and the star the arrow points to ("" none). */
    boolean counting, countingDuring;
    int orionN;
    String orionTarget = "";

    /** The panel: closed, or what it shows. */
    static final int CLOSED = 0, START = 1, SKY = 2, NIGHT = 3;
    int panelMode = CLOSED;
    /** The night's card: its lines, a note, where it was saved, its chart (being drawn). */
    List<String> nightLines;
    String nightNote = "", nightSaved = "";
    Bitmap nightChart;
    boolean charting;
    OnBackInvokedCallback backCb;

    /** The touch: following a finger, sliding (a swipe), or taken by a press and hold. */
    boolean tracking, swiping, held;
    int finger;
    float downX, downY;
    long downTime;
    SkyWindow.View downView;
    final float[] trail = new float[512];
    int trailN;

    LinearLayout column, chipRow, counter, result, orion, panel, panelBody, answers, extras;
    Button chip, bPause, bSky, bEnd, bFire, bUndo, bYes, bNo;
    TextView countTitle, countLine, countZhr, resultTitle, resultLine, resultHunt, orionNum, panelTitle;
    SeekBar orionBar;
    ScrollView panelScroll;

    final Streaks streaks = new Streaks();
    final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG), pDash = new Paint(Paint.ANTI_ALIAS_FLAG), pBox = new Paint(Paint.ANTI_ALIAS_FLAG),
            pRing = new Paint(Paint.ANTI_ALIAS_FLAG), pTrail = new Paint(Paint.ANTI_ALIAS_FLAG), pName = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final double[] q = new double[2];

    private MeteorWatchUi(SkyWindowActivity a) {
        this.a = a;
        prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        slop = ViewConfiguration.get(a).getScaledTouchSlop();
        for (Paint p : new Paint[]{pLine, pDash, pBox, pRing, pTrail}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }
        pTrail.setStrokeJoin(Paint.Join.ROUND);
        pTrail.setColor(0xC8FFFFFF);
        pTrail.setStrokeWidth(a.dp(3));
        pDash.setColor((GOLD & 0x00FFFFFF) | 0xC0000000);
        pDash.setStrokeWidth(a.dp(1.5f));
        pDash.setPathEffect(new DashPathEffect(new float[]{a.dp(6), a.dp(5)}, 0));
        pBox.setColor(ASK);
        pBox.setStrokeWidth(a.dp(2));
        pBox.setPathEffect(new DashPathEffect(new float[]{a.dp(10), a.dp(6)}, 0));
        pRing.setColor(GOLD);
        pRing.setStrokeWidth(a.dp(2));
        pName.setColor(ASK);
        pName.setTextSize(a.dp(13));
        pName.setShadowLayer(a.dp(2), 0, a.dp(1), 0xFF000000);
    }

    /** Puts Meteor Watch on the Sky Window (from its build, once its views are made). */
    static MeteorWatchUi attach(SkyWindowActivity a) {
        MeteorWatchUi u = new MeteorWatchUi(a);
        u.build();
        u.restore();
        a.registerActivityLifecycleCallbacks(u.life);
        a.window.setOnTouchListener(u);
        a.window.getOverlay().add(u.streaks);
        return u;
    }

    // ------------------------------------------------------------------------------------------------
    // the views

    private void build() {
        column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);

        // the chip, under the top bar's Hunt chip
        chipRow = new LinearLayout(a);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.END);
        chip = chip("Meteors", false);
        chip.setContentDescription("Meteor Watch: count tonight's shooting stars");
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPanel(START);
            }
        });
        chipRow.addView(chip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(chipRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // the tally while you watch
        counter = card();
        countTitle = text("", 16, GOLD, true);
        countLine = text("", 13, GREY, false);
        countZhr = text("", 13, GREEN, false);
        counter.addView(countTitle);
        counter.addView(countLine, gap(2));
        counter.addView(countZhr, gap(2));
        LinearLayout crow = row();
        bPause = chip("Pause", false);
        bSky = chip("My sky", false);
        bEnd = chip("End", false);
        crow.addView(bPause, weight());
        crow.addView(bSky, weight());
        crow.addView(bEnd, weight());
        counter.addView(crow, gap(8));
        bPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pauseOrGo();
            }
        });
        bSky.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPanel(SKY);
            }
        });
        bEnd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // two taps, so a stray one doesn't end the night
                long up = SystemClock.uptimeMillis();
                if (endArmed > 0 && up - endArmed < 4000) {
                    disarm.run();
                    endWatch(a.now(), "");
                } else {
                    endArmed = up;
                    bEnd.setText("Sure? End");
                    chipStyle(bEnd, true);
                    main.removeCallbacks(disarm);
                    main.postDelayed(disarm, 4000);
                }
            }
        });
        column.addView(counter, gap(6));

        // what a swipe was
        result = card();
        resultTitle = text("", 20, GOLD, true);
        resultLine = text("", 15, WHITE, false);
        resultHunt = text("", 14, GREEN, true);
        bFire = chip("Brighter than Venus? Fireball!", false);
        bFire.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MeteorWatch.Meteor m = watch != null && watch.on() ? watch.fireball(a.now()) : null;
                if (m != null) fireballed(m);
                else bFire.setVisibility(View.GONE);
            }
        });
        answers = row();
        bYes = button("", true);
        bNo = button("", false);
        answers.addView(bYes, weight());
        answers.addView(bNo, weight());
        bYes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Runnable r = onYes;
                hideResult();
                if (r != null) r.run();
            }
        });
        bNo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Runnable r = onNo;
                hideResult();
                if (r != null) r.run();
            }
        });
        // a swipe that wasn't a meteor (a thumb sliding on the glass) taken back
        bUndo = chip("Oops, not a meteor", false);
        bUndo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                undo();
            }
        });
        extras = row();
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xlp.rightMargin = a.dp(6);
        extras.addView(bFire, xlp);
        extras.addView(bUndo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        result.addView(resultTitle);
        result.addView(resultLine, gap(3));
        result.addView(resultHunt, gap(4));
        result.addView(extras, gap(8));
        result.addView(answers, gap(8));
        column.addView(result, gap(6));

        // counting the stars in Orion's box
        orion = card();
        orion.addView(text("Orion's box", 18, GOLD, true));
        orion.addView(text("Look up at Orion. With your own eyes, count the stars you can see inside the box its four corner "
                + "stars make: Betelgeuse, Bellatrix, Rigel and Saiph (those four don't count). The screen draws the box, but it "
                + "shows every star there is, so count the sky's stars, not the phone's!", 14, WHITE, false), gap(4));
        LinearLayout nrow = row();
        nrow.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = chip("  −  ", false), plus = chip("  +  ", false);
        orionNum = text("", 26, GOLD, true);
        orionNum.setGravity(Gravity.CENTER);
        nrow.addView(minus);
        nrow.addView(orionNum, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nrow.addView(plus);
        orion.addView(nrow, gap(8));
        orionBar = new SeekBar(a);
        orionBar.setMax(MeteorWatch.ORION_COUNT[MeteorWatch.ORION_COUNT.length - 1]);
        orion.addView(orionBar, gap(4));
        LinearLayout orow = row();
        Button done = button("Done", true), cancel = button("Cancel", false);
        orow.addView(done, weight());
        orow.addView(cancel, weight());
        orion.addView(orow, gap(8));
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setOrion(orionN - 1);
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setOrion(orionN + 1);
            }
        });
        orionBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) setOrion(p);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                countDone();
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                countCancel();
            }
        });
        column.addView(orion, gap(6));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        clp.setMargins(a.dp(12), a.dp(58), a.dp(12), 0);
        a.overlay.addView(column, clp);

        // the panel, over the top of the window like In view: start, your sky, your night
        panel = card();
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        panelTitle = text("Meteor Watch", 20, GOLD, true);
        head.addView(panelTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = chip("Close", false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        head.addView(close);
        panel.addView(head);
        panelScroll = new ScrollView(a);
        panelBody = new LinearLayout(a);
        panelBody.setOrientation(LinearLayout.VERTICAL);
        panelScroll.addView(panelBody);
        panel.addView(panelScroll, gap(6));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        plp.setMargins(a.dp(12), a.dp(64), a.dp(12), a.dp(150 + Tabs.HEIGHT_DP));
        a.overlay.addView(panel, plp);

        for (View x : new View[]{chipRow, counter, result, orion, panel}) x.setVisibility(View.GONE);

        // the Sky Window's own panels come first: these step aside for them, keep under its top bar and under its banner
        a.overlay.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                layoutMine();
            }
        });
        a.window.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                streaks.setBounds(0, 0, r - l, b - t);
            }
        });
    }

    /**
     * Which of these views show, and where: under the top bar (and the window's Sky Hunt banner while it shows), above the
     * bottom's chips and tabs.
     */
    void layoutMine() {
        boolean other = shows(a.findBox) || shows(a.inViewBox);
        if (other && panelMode != CLOSED) {
            panelMode = CLOSED;
            backOn(counting);
        }
        if (other && counting) endCounting();
        boolean on = watch != null && watch.on(), open = panelMode != CLOSED;
        // not hidden by the window's banner: it catches a card whenever the middle rests on a new one for a moment, as it
        // does while you hold the phone up to swipe a meteor or count Orion, and the meteor's words, Fireball! and Oops,
        // the tally or Orion's card went with it for its five seconds and more; they go under it instead
        show(column, !other);
        show(chipRow, !open && !on && !counting && !showers.isEmpty() && a.place != null);
        show(counter, on && !open && !counting);
        show(result, resultUp && !open && !counting);
        show(orion, counting);
        show(panel, open && !other);
        int top = a.topMargin(4, 58), bottom = (a.dock != null && a.dock.getHeight() > 0 ? a.dock.getHeight() : a.dp(150 + Tabs.HEIGHT_DP)) + a.dp(8);
        int under = shows(a.banner) && a.banner.getHeight() > 0 ? Math.max(top, a.banner.getBottom() + a.dp(6)) : top;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) column.getLayoutParams();
        if (lp.topMargin != under) {
            lp.topMargin = under;
            column.setLayoutParams(lp);
        }
        lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        if (lp.topMargin != top || lp.bottomMargin != bottom) {
            lp.topMargin = top;
            lp.bottomMargin = bottom;
            panel.setLayoutParams(lp);
        }
    }

    static boolean shows(View v) {
        return v != null && v.getVisibility() == View.VISIBLE;
    }

    static void show(View v, boolean on) {
        int want = on ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != want) v.setVisibility(want);
    }

    // ------------------------------------------------------------------------------------------------
    // the screen's life: the watch goes on while you look away (your eyes are on the sky, not the phone)

    final Application.ActivityLifecycleCallbacks life = new Application.ActivityLifecycleCallbacks() {
        @Override
        public void onActivityCreated(Activity x, Bundle b) {}

        @Override
        public void onActivityStarted(Activity x) {}

        @Override
        public void onActivityResumed(Activity x) {
            back();
        }

        @Override
        public void onActivityPaused(Activity x) {
            left();
        }

        @Override
        public void onActivityStopped(Activity x) {}

        @Override
        public void onActivitySaveInstanceState(Activity x, Bundle b) {}

        @Override
        public void onActivityDestroyed(Activity x) {
            main.removeCallbacksAndMessages(null);
            io.shutdown();
        }
    };

    /** The watch as it was left (the app's files), and the screen's few settings. */
    private void restore() {
        File f = new File(a.getFilesDir(), FILE);
        if (f.exists()) {
            savedAt = f.lastModified();
            try {
                watch = MeteorWatch.Watch.fromJson(Plans.readText(f));
            } catch (IOException | RuntimeException e) {
                watch = null;
            }
        }
        leftMs = prefs.getLong("left", 0);
        redBefore = prefs.getBoolean("redBefore", false);
    }

    /** The Sky tab left (another tab, the home screen, the screen off): the watch goes on; when it was left is kept. */
    void left() {
        main.removeCallbacks(tick);
        reset();
        if (watch != null && watch.on()) {
            leftMs = a.now();
            save();
        }
    }

    /** Back on the Sky tab: a long time away asks whether you were still watching; a new day ends the watch. */
    void back() {
        long now = a.now();
        if (watch != null && watch.on()) {
            if (over(now)) {
                autoEnd();
            } else {
                if (leftMs > 0 && !watch.paused() && now - leftMs > AWAY_MS) askAway(leftMs, now);
                leftMs = 0;
                keep();
            }
        }
        extrasRead = false;
        readExtras();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    /** A watch is over once it's a new day (noon to noon) or it's been going all night and more. */
    boolean over(long now) {
        TimeZone tz = TimeZone.getDefault();
        return now - watch.startMs > LONGEST_MS || !MeteorWatch.nightOf(now, tz).equals(MeteorWatch.nightOf(watch.startMs, tz));
    }

    final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            main.postDelayed(this, TICK_MS);
        }
    };

    /** The showers worth a watch now, the tally, the screen kept dim. */
    void refresh() {
        if (a.isFinishing() || a.isDestroyed()) return;
        long now = a.now();
        Locator.Place p = a.place;
        showers = p != null ? MeteorWatch.watchable(now, p.latDeg) : new ArrayList<MeteorShowers.Shower>();
        if (watch != null && watch.on() && over(now)) {
            autoEnd();
            return;
        }
        if (watch != null && watch.on()) {
            updateCounter(now);
            if (a.red) dim();
        }
        // the chip lights up for a shower's best nights
        boolean lit = !showers.isEmpty() && showers.get(0).zhr(MeteorShowers.solarLongitude(Astro.jdUtc(now))) >= 20;
        if (lit != chipLit) {
            chipLit = lit;
            chipStyle(chip, lit);
        }
        layoutMine();
    }

    /** A sky reading made here in the last three hours, and the forecast's clouds now (off the main thread). */
    void readExtras() {
        final Locator.Place p = a.place;
        if (p == null) return;
        extrasRead = true;
        final Context app = a.getApplicationContext();
        final long now = a.now();
        bg(new Runnable() {
            @Override
            public void run() {
                double[] r = null;
                try {
                    File f = SkyReadings.file(app);
                    if (f.exists()) r = MeteorWatch.lmFromReadings(Plans.readText(f), now, p.latDeg, p.lonDeg, TimeZone.getDefault());
                } catch (IOException | RuntimeException e) {
                    r = null;
                }
                double k = Double.NaN;
                try {
                    k = cloudNow(Forecasts.cached(app, p.latDeg, p.lonDeg), now);
                } catch (RuntimeException e) {
                    k = Double.NaN;
                }
                final double[] rr = r;
                final double kk = k;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (a.isDestroyed()) return;
                        readingLm = rr != null ? rr[0] : Double.NaN;
                        readingMs = rr != null ? (long) rr[1] : 0;
                        forecastK = kk;
                        if (!pickedK && !Double.isNaN(kk)) pickK = CLOUDS[nearestCloud(kk)];
                        if (Double.isNaN(pickLm) && !Double.isNaN(readingLm)) {
                            pickLm = readingLm;
                            pickHow = readingHow();
                        }
                        if (panelMode == START || panelMode == SKY) openPanel(panelMode);
                    }
                });
            }
        });
    }

    /** The forecast's cloud cover at the hour nearest now (0 to 1; NaN: none within two hours). */
    static double cloudNow(Tonight.Forecast f, long now) {
        if (f == null || f.ms == null || f.cloud == null) return Double.NaN;
        int best = -1;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < Math.min(f.ms.length, f.cloud.length); i++) {
            long d = Math.abs(f.ms[i] - now);
            if (d < bestD && !Double.isNaN(f.cloud[i])) {
                bestD = d;
                best = i;
            }
        }
        if (best < 0 || bestD > 2 * 3600_000L) return Double.NaN;
        return Math.max(0, Math.min(1, f.cloud[best] / 100.0));
    }

    static int nearestCloud(double k) {
        int best = 0;
        for (int i = 1; i < CLOUDS.length; i++) if (Math.abs(CLOUDS[i] - k) < Math.abs(CLOUDS[best] - k)) best = i;
        return best;
    }

    String readingHow() {
        return "your sky reading at " + SkyWindow.clock(readingMs, TimeZone.getDefault());
    }

    // ------------------------------------------------------------------------------------------------
    // the panel

    void openPanel(int mode) {
        if (mode != panelMode) {
            a.findBox.setVisibility(View.GONE);
            a.closeInView();
            panelScroll.scrollTo(0, 0);
        }
        panelMode = mode;
        panelBody.removeAllViews();
        // the place came after the screen did: the sky reading and the forecast read now (once)
        if (!extrasRead && mode != NIGHT) readExtras();
        if (mode == START) {
            panelTitle.setText("Meteor Watch");
            fillStart();
        } else if (mode == SKY) {
            panelTitle.setText("Your sky");
            fillSky();
        } else {
            panelTitle.setText("Your night");
            fillNight();
        }
        backOn(true);
        layoutMine();
    }

    void closePanel() {
        panelMode = CLOSED;
        backOn(counting);
        layoutMine();
    }

    /** Back (the gesture) closes the panel or the count first, while one shows. */
    void backOn(boolean on) {
        if (on && backCb == null) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    if (counting) countCancel();
                    else closePanel();
                }
            };
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCb = cb;
        } else if (!on && backCb != null) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCb);
            backCb = null;
        }
    }

    /** Before a watch: what to expect, how dark, how cloudy, how it works, Start. */
    private void fillStart() {
        Locator.Place p = a.place;
        long now = a.now();
        if (p == null) {
            add(text("Night Sky needs to know where you are for a Meteor Watch.", 15, WHITE, false), 0);
            return;
        }
        double lm = Double.isNaN(pickLm) ? MeteorWatch.DEFAULT_LM : pickLm;
        List<MeteorWatch.Expect> ex = MeteorWatch.expect(now, p.latDeg, p.lonDeg, lm, pickK);
        boolean first = true;
        for (MeteorWatch.Expect e : ex) {
            add(text(e.shower.name + " tonight", 17, GOLD, true), first ? 0 : 12);
            add(text(expectWords(e, now, p), 15, WHITE, false), 3);
            add(text(MeteorWatch.speedWords(e.shower), 14, GREY, false), 3);
            first = false;
        }
        if (ex.isEmpty()) {
            add(text("No big meteor shower is on from here tonight. Lone meteors fly every night, though: about ten an hour "
                    + "under a perfect sky.", 15, WHITE, false), 0);
        }
        heading("How dark is your sky?");
        darkness(false);
        heading("How much of the sky is cloudy?");
        clouds(false);
        add(text(HOW, 14, GREY, false), 14);
        add(text("At the end you get your ZHR: how many you'd have seen in an hour under a perfect sky with the radiant "
                + "straight up. It's how astronomers put everyone's counts side by side.", 13, DIMMED, false), 6);
        Button go = button("Start watching", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startWatch();
            }
        });
        add(go, 12);
        if (watch != null && !watch.on() && watch.endMs > 0) {
            int n = watch.meteors.size();
            add(text("Your last watch, " + day(watch.startMs) + ": " + (n == 1 ? "1 meteor" : n + " meteors") + ".", 14, GREY, false), 14);
            Button card = button("Its card", false);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPanel(NIGHT);
                }
            });
            add(card, 6);
        }
    }

    /** "About 34 an hour from your sky now. Gemini is low, so most come after 10:00 PM." */
    String expectWords(MeteorWatch.Expect e, long now, Locator.Place p) {
        MeteorShowers.Shower s = e.shower;
        TimeZone tz = TimeZone.getDefault();
        long peak = peakMs(s, now);
        boolean tonight = peak > 0 && MeteorWatch.nightOf(peak, tz).equals(MeteorWatch.nightOf(now, tz));
        if (e.zhr < 5 && !tonight) {
            return peak > 0 ? "Hardly any yet: they build up to their best night, " + nightWords(peak) + "."
                    : "Only a few now: their best night is over for this year.";
        }
        StringBuilder b = new StringBuilder();
        if (e.perHour >= 1) b.append("About ").append(Math.round(e.perHour)).append(" an hour from your sky now");
        else b.append("Hardly any just now");
        if (e.radiantAltDeg < 30) {
            String con = BrightStars.constellation(Constellations.at(MeteorWatch.radiant(s, now, p.latDeg, p.lonDeg)));
            long t = MeteorWatch.climbs(s, now, p.latDeg, p.lonDeg, 30);
            if (t > 0) b.append(". ").append(con).append(" is low, so most come after ").append(SkyWindow.clock(halfHourUp(t), tz));
            else b.append(". ").append(con).append(" stays low tonight");
        }
        b.append('.');
        if (tonight) b.append(" Tonight is their best night of the year!");
        else if (peak > 0 && peak - now < 4 * 86400_000L) b.append(" Their best night: ").append(nightWords(peak)).append('.');
        return b.toString();
    }

    /** When a shower peaks next, from now (0: it's past its peak). The Sun moves a degree in about 1.0146 days. */
    static long peakMs(MeteorShowers.Shower s, long now) {
        double d = s.fromPeak(MeteorShowers.solarLongitude(Astro.jdUtc(now)));
        if (d >= 0) return 0;
        long t = now;
        for (int k = 0; k < 4; k++) {
            t -= (long) (d * 1.0146 * 86400_000L);
            d = s.fromPeak(MeteorShowers.solarLongitude(Astro.jdUtc(t)));
        }
        return t;
    }

    /** "Sunday, December 13": the evening a moment's night began. */
    static String nightWords(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEEE, MMMM d", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new Date(ms - 12 * 3600_000L));
    }

    static long halfHourUp(long t) {
        long h = 30 * 60_000L;
        return (t + h - 1) / h * h;
    }

    static String day(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new Date(ms));
    }

    /** How dark: the darkness now and how it was found, then the ways to find it. */
    private void darkness(final boolean during) {
        double cur = during ? watch.lm() : pickLm;
        String how = during ? watch.lmHow : pickHow;
        add(text(Double.isNaN(cur) ? "Not picked yet, so a suburb's sky is taken."
                : String.format(Locale.US, "Now: stars to magnitude %.1f, %s (%s).", cur, MeteorWatch.skyWords(cur), how), 14, GREY, false), 4);
        if (!Double.isNaN(readingLm)) {
            final String rh = readingHow();
            Button r = chip(String.format(Locale.US, "My sky reading: %.1f", readingLm), how.equals(rh));
            r.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickDark(readingLm, rh, during);
                }
            });
            addWrap(r, 8);
        }
        Locator.Place p = a.place;
        boolean up = p != null && MeteorWatch.orionAltDeg(a.now(), p.latDeg, p.lonDeg) >= MeteorWatch.ORION_MIN_ALT;
        Button o = chip(up ? "Count the stars in Orion's box" : "Orion's box (too low to count yet)", how.contains("Orion"));
        o.setEnabled(up);
        o.setAlpha(up ? 1f : 0.5f);
        o.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startCounting(during);
            }
        });
        addWrap(o, 8);
        LinearLayout r3 = row();
        String[] words = {"City", "Suburb", "Country"};
        final double[] lms = {MeteorWatch.CITY, MeteorWatch.SUBURB, MeteorWatch.COUNTRY};
        final String[] hows = {CITY_HOW, SUBURB_HOW, COUNTRY_HOW};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            Button b = chip(words[i], how.equals(hows[i]));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickDark(lms[k], hows[k], during);
                }
            });
            r3.addView(b, weight());
        }
        add(r3, 8);
        add(text("The darker your sky, the more you'll see: a dark country sky shows about three times a suburb's.", 13, DIMMED, false), 6);
    }

    /** How cloudy: four choices, and the forecast's guess. */
    private void clouds(final boolean during) {
        double cur = during ? watch.clouds() : pickK;
        int on = nearestCloud(cur);
        LinearLayout r = row();
        for (int i = 0; i < CLOUDS.length; i++) {
            final int k = i;
            Button b = chip(CLOUD_WORDS[i], i == on);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickClouds(CLOUDS[k], during);
                }
            });
            r.addView(b, weight());
        }
        add(r, 6);
        if (!Double.isNaN(forecastK)) {
            add(text("The forecast says about " + Math.round(100 * forecastK) + "% cloud now. Look up and pick what you see.", 13, DIMMED, false), 6);
        }
    }

    void pickDark(double lm, String how, boolean during) {
        if (during && watch != null && watch.on()) {
            watch.setLm(a.now(), lm, how);
            save();
            refresh();
            openPanel(SKY);
        } else {
            pickLm = lm;
            pickHow = how;
            openPanel(START);
        }
    }

    void pickClouds(double k, boolean during) {
        if (during && watch != null && watch.on()) {
            watch.setClouds(a.now(), k);
            save();
            refresh();
            openPanel(SKY);
        } else {
            pickK = k;
            pickedK = true;
            openPanel(START);
        }
    }

    /** In a watch: the darkness and the clouds again (they change through a night). */
    private void fillSky() {
        if (watch == null || !watch.on()) {
            closePanel();
            return;
        }
        add(text("How dark is your sky?", 16, WHITE, true), 0);
        darkness(true);
        heading("How much of the sky is cloudy?");
        clouds(true);
        Button done = button("Done", true);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        add(done, 14);
    }

    /** The night's card: the chart of your meteors, then its lines. */
    private void fillNight() {
        if (watch == null) {
            closePanel();
            return;
        }
        if (nightLines == null) nightLines = MeteorWatch.card(watch, watch.endMs > 0 ? watch.endMs : a.now(), TimeZone.getDefault());
        if (nightChart == null && !charting) renderNight(false);
        if (nightChart != null) {
            ImageView iv = new ImageView(a);
            iv.setAdjustViewBounds(true);
            iv.setImageBitmap(nightChart);
            iv.setContentDescription("Your meteors on a star chart, flying out of their radiant");
            add(iv, 0);
        } else {
            add(text("Drawing your meteors...", 13, DIMMED, false), 0);
        }
        if (!nightNote.isEmpty()) add(text(nightNote, 14, GREY, false), 8);
        for (int i = 0; i < nightLines.size(); i++) {
            add(text(nightLines.get(i), i == 0 ? 14 : 16, i == 0 ? GREY : WHITE, false), i == 0 ? 8 : 6);
        }
        if (!nightSaved.isEmpty()) add(text(nightSaved, 13, DIMMED, false), 10);
        LinearLayout r = row();
        Button close = button("Close", false), again = button("New watch", true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPanel(START);
            }
        });
        r.addView(close, weight());
        r.addView(again, weight());
        add(r, 12);
    }

    // ------------------------------------------------------------------------------------------------
    // Orion's box

    void startCounting(boolean during) {
        counting = true;
        countingDuring = during;
        double lm = during && watch != null ? watch.lm() : Double.isNaN(pickLm) ? MeteorWatch.DEFAULT_LM : pickLm;
        setOrion((int) Math.round(MeteorWatch.orionCount(lm)));
        panelMode = CLOSED;
        backOn(true);
        // the arrow to Orion's belt when the box isn't on the screen
        if (!onScreen(MeteorWatch.orionMiddle())) {
            SkyWindow.Item it = SkyWindowActivity.findItem(a.sky, "Alnilam");
            if (it == null) it = SkyWindowActivity.findItem(a.sky, "Betelgeuse");
            if (it != null) {
                a.setTarget(it);
                orionTarget = it.name;
            }
        }
        layoutMine();
        a.window.invalidate();
    }

    void setOrion(int n) {
        orionN = Math.max(0, Math.min(orionBar.getMax(), n));
        orionNum.setText(String.valueOf(orionN));
        if (orionBar.getProgress() != orionN) orionBar.setProgress(orionN);
    }

    /** The count turned into the faintest stars you can see (straight up: the box's stars come through more air). */
    void countDone() {
        Locator.Place p = a.place;
        double alt = p != null ? MeteorWatch.orionAltDeg(a.now(), p.latDeg, p.lonDeg) : 45;
        double lm = MeteorWatch.lmOverhead(MeteorWatch.lmFromOrion(orionN), alt);
        boolean during = countingDuring;
        endCounting();
        pickDark(lm, "you counted " + orionN + " stars in Orion's box", during);
    }

    void countCancel() {
        boolean during = countingDuring;
        endCounting();
        openPanel(during && watch != null && watch.on() ? SKY : START);
    }

    void endCounting() {
        counting = false;
        if (!orionTarget.isEmpty() && a.target != null && orionTarget.equals(a.target.name)) a.setTarget(null);
        orionTarget = "";
        backOn(panelMode != CLOSED);
        layoutMine();
        a.window.invalidate();
    }

    /** Whether a direction (J2000) is on the window now. */
    boolean onScreen(double[] j) {
        SkyWindow.View v = a.lastView;
        Locator.Place p = a.place;
        if (v == null || p == null) return false;
        double[] m = v.fromJ2000(Astro.j2000ToEnu(Astro.jdUtc(a.now() + a.offsetMs), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG));
        return project(v, m, j, q) && v.onScreen(q[0], q[1], 0);
    }

    // ------------------------------------------------------------------------------------------------
    // the watch

    void startWatch() {
        Locator.Place p = a.place;
        if (p == null) {
            toast("Night Sky needs to know where you are first.");
            return;
        }
        long now = a.now();
        boolean picked = !Double.isNaN(pickLm);
        watch = MeteorWatch.Watch.begin(now, p.latDeg, p.lonDeg, picked ? pickLm : MeteorWatch.DEFAULT_LM, picked ? pickHow : GUESS_HOW, pickK);
        leftMs = 0;
        shown = null;
        nightLines = null;
        nightChart = null;
        nightNote = "";
        nightSaved = "";
        // red and dim, and the sky as it is now (time travel off)
        redBefore = a.red;
        if (!a.red) a.bRed.performClick();
        if (a.offsetMs != 0) {
            a.slider.setProgress(720);
            a.setOffset(0);
        }
        dim();
        closePanel();
        save();
        showResult("Watching!", GOLD, "Lie back and look up. When a meteor flies, swipe along it the way it went.", "", false, null, null, null, null);
        refresh();
    }

    void pauseOrGo() {
        MeteorWatch.Watch w = watch;
        if (w == null || !w.on()) return;
        long now = a.now();
        if (w.paused()) w.resume(now);
        else w.pause(now);
        save();
        refresh();
    }

    final Runnable disarm = new Runnable() {
        @Override
        public void run() {
            endArmed = 0;
            bEnd.setText("End");
            chipStyle(bEnd, false);
        }
    };

    /** The watch ended at {@code atMs}: the screen as it was, the night's card shown, and saved. */
    void endWatch(long atMs, String note) {
        MeteorWatch.Watch w = watch;
        if (w == null || !w.on()) return;
        w.end(atMs);
        leftMs = 0;
        save();
        hideResult();
        if (counting) endCounting();
        if (!redBefore && a.red) a.bRed.performClick();
        undim();
        nightNote = note;
        nightLines = MeteorWatch.card(w, w.endMs, TimeZone.getDefault());
        nightChart = null;
        boolean worth = !w.meteors.isEmpty() || w.lookingMs(w.endMs) >= MeteorWatch.MIN_LOOK_MS;
        nightSaved = worth ? "Saving your card..." : "";
        renderNight(worth);
        openPanel(NIGHT);
        refresh();
    }

    /** A watch found still going on a new day: ended when the Sky tab was last left (or the last meteor). */
    void autoEnd() {
        MeteorWatch.Watch w = watch;
        long at = Math.max(Math.max(leftMs, savedAt), w.startMs);
        MeteorWatch.Meteor last = w.last();
        if (last != null) at = Math.max(at, last.utcMs);
        at = Math.min(at, w.startMs + LONGEST_MS);
        endWatch(at, "Your watch ended when you left the Sky tab. Here's its card.");
    }

    /** Away a long time: still watching? (No: that time is taken out, as a pause.) */
    void askAway(final long from, final long to) {
        showResult("Welcome back!", GOLD, "You were away for " + MeteorWatch.duration(to - from) + ". Were you still watching the sky?", "", false,
                "Yes, I was", "No, don't count it", null, new Runnable() {
                    @Override
                    public void run() {
                        MeteorWatch.Watch w = watch;
                        if (w == null || !w.on() || w.paused()) return;
                        w.pause(from);
                        w.resume(to);
                        save();
                        refresh();
                    }
                });
    }

    void dim() {
        WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        if (lp.screenBrightness == DIM) return;
        lp.screenBrightness = DIM;
        a.getWindow().setAttributes(lp);
    }

    void undim() {
        WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        lp.screenBrightness = a.red ? RED : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        a.getWindow().setAttributes(lp);
    }

    /** The tally: the meteors so far, the time spent looking, your sky, what to expect, your ZHR so far. */
    void updateCounter(long now) {
        MeteorWatch.Watch w = watch;
        StringBuilder t = new StringBuilder(w.paused() ? "Paused" : "Watching");
        int total = 0;
        for (MeteorShowers.Shower s : w.showers()) {
            int n = w.count(s.code);
            if (n == 0) continue;
            total += n;
            t.append(" · ").append(n).append(' ').append(n == 1 ? s.member : s.name);
        }
        int lone = w.count("");
        total += lone;
        if (total == 0) t.append(" · no meteors yet");
        else if (lone > 0) t.append(" · ").append(lone).append(" lone");
        int fb = w.fireballs();
        if (fb > 0) t.append(" · ").append(fb == 1 ? "a fireball!" : fb + " fireballs!");
        countTitle.setText(t);
        TimeZone tz = TimeZone.getDefault();
        String line;
        if (w.paused()) {
            line = "Paused at " + SkyWindow.clock(w.pausedAt(), tz) + ": this time doesn't count. Tap Go on when you're looking again.";
        } else {
            line = MeteorWatch.duration(w.lookingMs(now)) + " looking. Your sky: stars to " + String.format(Locale.US, "%.1f", w.lm())
                    + (w.clouds() > 0.02 ? ", " + Math.round(100 * w.clouds()) + "% cloud" : "") + ".";
            List<MeteorWatch.Expect> ex = MeteorWatch.expect(now, w.latDeg, w.lonDeg, w.lm(), w.clouds());
            if (!ex.isEmpty()) {
                MeteorWatch.Expect e = ex.get(0);
                line += " About " + Math.round(e.perHour) + " " + e.shower.name + " an hour expected now.";
            }
        }
        countLine.setText(line);
        String z = "";
        MeteorShowers.Shower top = mostSeen(w);
        if (top != null) {
            MeteorWatch.Night nt = MeteorWatch.night(w, top, now);
            if (!Double.isNaN(nt.zhr) && nt.counted > 0) {
                z = String.format(Locale.US, "Your %s ZHR so far: %d ± %d (the IMO's %d)", top.member, Math.round(nt.zhr), Math.round(nt.err),
                        Math.round(nt.predicted));
            }
        }
        countZhr.setText(z);
        show(countZhr, !z.isEmpty());
        bPause.setText(w.paused() ? "Go on" : "Pause");
        chipStyle(bPause, w.paused());
    }

    /** The shower with the most meteors in a watch (null: none of any). */
    static MeteorShowers.Shower mostSeen(MeteorWatch.Watch w) {
        MeteorShowers.Shower best = null;
        int bestN = 0;
        for (MeteorShowers.Shower s : w.showers()) {
            int n = w.count(s.code);
            if (n > bestN) {
                bestN = n;
                best = s;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------
    // the swipes: the window's touches, heard first while a watch is on

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        MeteorWatch.Watch w = watch;
        if (w == null || !w.on() || counting) {
            if (tracking || swiping || held) reset();
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tracking = true;
                swiping = false;
                held = false;
                finger = e.getPointerId(0);
                downX = e.getX();
                downY = e.getY();
                downTime = e.getDownTime();
                downView = a.lastView;
                trailN = 0;
                addTrail(downX, downY);
                main.removeCallbacks(longPress);
                main.postDelayed(longPress, Math.max(ViewConfiguration.getLongPressTimeout(), HOLD_MS));
                // a tap stays the window's: a card for what's there
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (swiping || held) return true;
                // two fingers: a pinch, the window's
                tracking = false;
                main.removeCallbacks(longPress);
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (held) return true;
                if (!tracking) return swiping;
                int i = e.findPointerIndex(finger);
                if (i < 0) return swiping;
                float x = e.getX(i), y = e.getY(i);
                if (!swiping) {
                    if (Math.hypot(x - downX, y - downY) <= slop) return false;
                    // sliding: a swipe, so the window lets go of it
                    swiping = true;
                    main.removeCallbacks(longPress);
                    cancelWindow();
                }
                for (int k = 0; k < e.getHistorySize(); k++) addTrail(e.getHistoricalX(i, k), e.getHistoricalY(i, k));
                addTrail(x, y);
                a.window.invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (held) return true;
                if (!swiping) return false;
                int i = e.getActionIndex();
                if (e.getPointerId(i) != finger) return true;
                // the swiping finger lifted with another still down: the swipe ends there
                tracking = false;
                swiping = false;
                held = true;
                finishSwipe(e.getX(i), e.getY(i));
                return true;
            }
            case MotionEvent.ACTION_UP: {
                main.removeCallbacks(longPress);
                boolean was = swiping, ate = held;
                tracking = false;
                swiping = false;
                held = false;
                if (was) {
                    int i = e.findPointerIndex(finger);
                    finishSwipe(i >= 0 ? e.getX(i) : e.getX(), i >= 0 ? e.getY(i) : e.getY());
                    return true;
                }
                return ate;
            }
            case MotionEvent.ACTION_CANCEL: {
                boolean was = swiping || held;
                reset();
                return was;
            }
            default:
                return swiping || held;
        }
    }

    void reset() {
        main.removeCallbacks(longPress);
        tracking = false;
        swiping = false;
        held = false;
        if (trailN > 0) {
            trailN = 0;
            a.window.invalidate();
        }
    }

    void addTrail(float x, float y) {
        if (trailN + 2 > trail.length) {
            // a long, wiggly swipe: every other point kept
            int n = 0;
            for (int k = 0; k < trailN; k += 4) {
                trail[n++] = trail[k];
                trail[n++] = trail[k + 1];
            }
            trailN = n;
        }
        trail[trailN++] = x;
        trail[trailN++] = y;
    }

    /** The window's own taps and pinches told the touch is gone (it's a swipe, or a press and hold). */
    void cancelWindow() {
        MotionEvent c = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, downX, downY, 0);
        a.window.onTouchEvent(c);
        c.recycle();
    }

    /**
     * Pressed and held still on the meteor swiped in the last minute: it was a fireball. Anywhere else, or later, the
     * press is the window's.
     */
    final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            MeteorWatch.Watch w = watch;
            if (!tracking || swiping || w == null || !w.on()) return;
            MeteorWatch.Meteor last = w.last();
            if (last == null || !near(last, downX, downY, a.dp(HOLD_DP))) return;
            MeteorWatch.Meteor m = w.fireball(a.now());
            if (m == null) return;
            held = true;
            tracking = false;
            cancelWindow();
            fireballed(m);
        }
    };

    /** Whether a point of the window is within {@code px} of a meteor as the window draws it now. */
    boolean near(MeteorWatch.Meteor m, float x, float y, float px) {
        SkyWindow.View v = a.lastView;
        Locator.Place p = a.place;
        if (v == null || p == null) return false;
        double[] mm = v.fromJ2000(Astro.j2000ToEnu(Astro.jdUtc(a.now() + a.offsetMs), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG));
        float[] s = new float[4];
        if (!ends(v, mm, m.a, m.b, s)) return false;
        double dx = s[2] - s[0], dy = s[3] - s[1], l2 = dx * dx + dy * dy;
        double t = l2 > 0 ? Math.max(0, Math.min(1, ((x - s[0]) * dx + (y - s[1]) * dy) / l2)) : 0;
        return Math.hypot(x - (s[0] + t * dx), y - (s[1] + t * dy)) <= px;
    }

    /** Taken back: the latest swipe wasn't a meteor. */
    void undo() {
        MeteorWatch.Watch w = watch;
        MeteorWatch.Meteor m = shown;
        if (w == null || m == null || !w.meteors.remove(m)) {
            hideResult();
            return;
        }
        shown = null;
        shownRadiant = null;
        save();
        hideResult();
        refresh();
        a.window.invalidate();
    }

    void finishSwipe(float x1, float y1) {
        trailN = 0;
        a.window.invalidate();
        if (Math.hypot(x1 - downX, y1 - downY) < a.dp(MeteorWatch.MIN_SWIPE_DP)) {
            showResult("A little longer", WHITE, "Swipe the whole way it flew, from where it began to where it ended.", "", false, null, null, null, null);
            return;
        }
        // where it began, as the window showed it when your finger went down (the phone may have moved since)
        float x0 = downX, y0 = downY;
        SkyWindow.View now = a.lastView;
        if (downView != null && now != null && downView != now) {
            double[] at = new double[2];
            if (now.project(downView.enuAt(downX, downY), at)) {
                x0 = (float) at[0];
                y0 = (float) at[1];
            }
        }
        swiped(x0, y0, x1, y1);
    }

    /** A swipe: a meteor on the sky, its shower (or none), and what it earned. */
    void swiped(float x0, float y0, float x1, float y1) {
        MeteorWatch.Watch w = watch;
        SkyWindow.View v = a.lastView;
        Locator.Place p = a.place;
        if (w == null || !w.on()) return;
        if (v == null || p == null) {
            showResult("Hold the phone up to the sky", WHITE, "The window needs to know where it points to find where the meteor flew.", "", false, null, null, null, null);
            return;
        }
        if (a.offsetMs != 0) {
            a.slider.setProgress(720);
            a.setOffset(0);
            showResult("Back to now", WHITE, "Time travel was on, so that swipe was on another time's sky. Swipe it again now.", "", false, null, null, null, null);
            return;
        }
        long now = a.now();
        if (w.paused()) w.resume(now);
        // a question not answered: it stays a lone one
        if (shown != null && shown.asking()) w.answer(shown, false);
        MeteorWatch.Swipe s = MeteorWatch.swipe(v, x0, y0, x1, y1, now, p.latDeg, p.lonDeg);
        MeteorWatch.Verdict vd = MeteorWatch.attribute(s, w.lm());
        MeteorWatch.Meteor m = w.add(s, vd);
        askRadiant = vd.otherRadiant;
        save();
        // "My sky" open beside the swipe: out of the way, so its words show
        if (panelMode == SKY) closePanel();
        told(m, vd.radiant);
        refresh();
    }

    /** What a meteor was, said, chimed, and caught for Sky Hunt; or, fitting only the other way, the question. */
    void told(final MeteorWatch.Meteor m, double[] radiant) {
        shown = m;
        shownRadiant = radiant;
        shownUntil = SystemClock.uptimeMillis() + RESULT_MS;
        if (m.asking()) {
            MeteorShowers.Shower o = MeteorShowers.byCode(m.other);
            shownRadiant = null;
            showResult(MeteorWatch.OTHER_WAY, ASK, "Swiped this way it came from no shower. Flying the other way, from where it ended to "
                            + "where it began, it would be " + (o != null ? article(o.member) : "a shower's meteor") + ".", "", false,
                    "Yes, the other way", "No, this way", new Runnable() {
                        @Override
                        public void run() {
                            answer(m, true);
                        }
                    }, new Runnable() {
                        @Override
                        public void run() {
                            answer(m, false);
                        }
                    });
            a.window.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            return;
        }
        MeteorShowers.Shower s = m.lone() ? null : MeteorShowers.byCode(m.shower);
        String words = s == null ? MeteorWatch.LONE : MeteorWatch.words(s, radiant);
        int cut = cutAt(words);
        float[] at = screenAt(m);
        SkyHunt.Outcome o = catchCard(MeteorWatch.cardId(m), at[0], at[1]);
        showResult(words.substring(0, cut), s == null ? LONE : GOLD, words.substring(cut).trim(), huntWords(o), true, null, null, null, null);
        a.window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    /** "Did it fly the other way?" answered. */
    void answer(MeteorWatch.Meteor m, boolean otherWay) {
        MeteorWatch.Watch w = watch;
        if (w == null || !m.asking()) return;
        w.answer(m, otherWay);
        save();
        told(m, otherWay ? askRadiant : null);
        refresh();
    }

    void fireballed(MeteorWatch.Meteor m) {
        save();
        float[] at = screenAt(m);
        SkyHunt.Outcome o = catchCard(MeteorWatch.FIREBALL_CARD, at[0], at[1]);
        int cut = cutAt(MeteorWatch.FIREBALL);
        showResult(MeteorWatch.FIREBALL.substring(0, cut), FIRE, MeteorWatch.FIREBALL.substring(cut).trim(), huntWords(o), false, null, null, null, null);
        a.window.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        refresh();
    }

    /** Where the words split into a title and the rest: after "Geminid!" or "A lone one: sporadic.". */
    static int cutAt(String w) {
        int i = w.indexOf("! "), j = w.indexOf(". ");
        int k = i < 0 ? j : j < 0 ? i : Math.min(i, j);
        return k < 0 ? w.length() : k + 1;
    }

    static String article(String word) {
        return ("aeiouAEIOU".indexOf(word.charAt(0)) >= 0 ? "an " : "a ") + word;
    }

    /** The middle of a meteor on the window now (its middle as swiped if it's off the window). */
    float[] screenAt(MeteorWatch.Meteor m) {
        float[] out = {(m.x0 + m.x1) / 2, (m.y0 + m.y1) / 2};
        SkyWindow.View v = a.lastView;
        Locator.Place p = a.place;
        if (v == null || p == null) return out;
        double[] mid = {m.a[0] + m.b[0], m.a[1] + m.b[1], m.a[2] + m.b[2]};
        double[] mm = v.fromJ2000(Astro.j2000ToEnu(Astro.jdUtc(a.now() + a.offsetMs), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG));
        if (project(v, mm, mid, q) && v.onScreen(q[0], q[1], 0)) {
            out[0] = (float) q[0];
            out[1] = (float) q[1];
        }
        return out;
    }

    /**
     * A meteor's Sky Hunt card caught (as a catch in the window is: its snapshot, around the meteor, kept when it's new),
     * and its sound. Null when the cards aren't ready yet (the chime plays anyway).
     */
    SkyHunt.Outcome catchCard(String id, float x, float y) {
        SkyHunt h = a.hunt;
        SkyHunt.Deck d = a.deck;
        SkyHunt.Card card = d != null ? d.get(id) : null;
        if (h == null || card == null) {
            HuntSounds.play(a, Chimes.CATCH);
            return null;
        }
        boolean locked = a.locked();
        SkyHunt.Caught before = h.caught.get(card.id);
        Bitmap snap = before == null || before.snap.isEmpty() || locked && !before.locked ? snapAround(x, y) : null;
        SkyHunt.Outcome o = h.caught(d, card, System.currentTimeMillis(), locked, TimeZone.getDefault(), null);
        if (snap != null) {
            SkyHunt.Caught k = h.caught.get(card.id);
            if (k != null && (o.fresh || o.lockUpgrade || k.snap.isEmpty())) {
                String name = Hunt.keepSnap(a, k.id, snap);
                if (!name.isEmpty()) k.snap = name;
            }
        }
        Hunt.save(a, h);
        HuntSounds.play(a, Chimes.forCatch(o));
        a.updateHuntChip();
        // (3.11) Family Hunt: "Both saw it?" for a meteor too, as for the Day tab's catches (a shower is watched
        // together); it copies the snapshot before this one is let go
        BothSaw.afterCatch(a, o, snap, true);
        if (snap != null) snap.recycle();
        return o;
    }

    /** What a catch earned ("" when it earned nothing new: one more of a card you have). */
    static String huntWords(SkyHunt.Outcome o) {
        if (o == null || o.points <= 0 && o.missions.isEmpty() && o.badges.isEmpty() && o.rankUp.isEmpty()) return "";
        List<String> l = o.lines();
        StringBuilder b = new StringBuilder(l.get(0));
        if (o.points > 0) b.append("  +").append(o.points);
        for (int i = 1; i < l.size(); i++) b.append('\n').append(l.get(i));
        return b.toString();
    }

    /** The window around a point as it is now (the camera's picture under the drawing, the meteors on it), square. */
    Bitmap snapAround(float x, float y) {
        View win = a.window;
        int w = win.getWidth(), h = win.getHeight();
        if (w <= 0 || h <= 0) return null;
        int side = Hunt.SNAP;
        float crop = Math.min(w, h) * 0.62f, k = side / crop;
        float left = Math.max(0, Math.min(w - crop, x - crop / 2)), top = Math.max(0, Math.min(h - crop, y - crop / 2));
        Bitmap out = null, cam = null;
        try {
            out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Color.BLACK);
            c.scale(k, k);
            c.translate(-left, -top);
            if (a.camOn && a.texture.isAvailable() && a.texture.getWidth() > 0 && a.texture.getHeight() > 0) {
                int tw = a.texture.getWidth(), th = a.texture.getHeight();
                cam = a.texture.getBitmap(Math.max(1, Math.round(tw * k)), Math.max(1, Math.round(th * k)));
                if (cam != null) {
                    float px = a.texture.getLeft() + tw / 2f, py = a.texture.getTop() + th / 2f, sx = a.texture.getScaleX(), sy = a.texture.getScaleY();
                    RectF dst = new RectF(px - tw * sx / 2f, py - th * sy / 2f, px + tw * sx / 2f, py + th * sy / 2f);
                    c.drawBitmap(cam, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
                }
            }
            a.snapping = true;
            win.draw(c);
            return out;
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "meteor watch snapshot", e);
            if (out != null) out.recycle();
            return null;
        } finally {
            a.snapping = false;
            if (cam != null) cam.recycle();
        }
    }

    /** The words under the tally: a title, a line, what it earned; a fireball button, or a question with two answers. */
    void showResult(String title, int colour, String line, String hunt, boolean fire, String yes, String no, Runnable onYes, Runnable onNo) {
        resultTitle.setText(title);
        resultTitle.setTextColor(colour);
        resultLine.setText(line);
        show(resultLine, !line.isEmpty());
        resultHunt.setText(hunt);
        show(resultHunt, !hunt.isEmpty());
        // a meteor's words: it can be a fireball, or taken back
        show(extras, fire);
        show(bFire, fire);
        show(bUndo, fire);
        boolean ask = yes != null;
        this.onYes = onYes;
        this.onNo = onNo;
        if (ask) {
            bYes.setText(yes);
            bNo.setText(no);
        }
        show(answers, ask);
        resultUp = true;
        main.removeCallbacks(hideResultTask);
        if (!ask) main.postDelayed(hideResultTask, RESULT_MS + (hunt.isEmpty() ? 0 : 3000));
        layoutMine();
    }

    final Runnable hideResultTask = new Runnable() {
        @Override
        public void run() {
            hideResult();
        }
    };

    void hideResult() {
        resultUp = false;
        onYes = null;
        onNo = null;
        main.removeCallbacks(hideResultTask);
        layoutMine();
    }

    // ------------------------------------------------------------------------------------------------
    // keeping the watch

    /** The watch written to the app's files (off the main thread), and when the Sky tab was left. */
    void save() {
        keep();
        MeteorWatch.Watch w = watch;
        if (w == null) return;
        final String json = w.toJson();
        final File f = new File(a.getFilesDir(), FILE);
        savedAt = a.now();
        bg(new Runnable() {
            @Override
            public void run() {
                write(f, json);
            }
        });
    }

    void keep() {
        prefs.edit().putLong("left", leftMs).putBoolean("redBefore", redBefore).apply();
    }

    static void write(File f, String text) {
        File tmp = new File(f.getPath() + ".tmp");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(text.getBytes("UTF-8"));
            } finally {
                out.close();
            }
            if (!tmp.renameTo(f)) throw new IOException("Could not rename " + tmp);
        } catch (IOException e) {
            android.util.Log.w("NightSky", "meteor watch not kept", e);
        }
    }

    void bg(Runnable r) {
        try {
            io.execute(r);
        } catch (RejectedExecutionException e) {
            // the screen is closing: nothing more to do
        }
    }

    /** The night's chart drawn (off the main thread), and with the card's lines saved when {@code saveToo}. */
    void renderNight(final boolean saveToo) {
        MeteorWatch.Watch w = watch;
        final MeteorWatch.Watch copy = w != null ? MeteorWatch.Watch.fromJson(w.toJson()) : null;
        if (copy == null || nightLines == null) return;
        final List<String> lines = new ArrayList<String>(nightLines);
        final long now = a.now();
        final Context app = a.getApplicationContext();
        charting = true;
        bg(new Runnable() {
            @Override
            public void run() {
                Bitmap chart = null;
                String saved = "";
                try {
                    chart = chart(copy, now, 1000);
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "meteor watch chart", e);
                }
                if (saveToo) saved = saveNight(app, copy, lines, chart);
                final Bitmap ch = chart;
                final String sv = saved;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        charting = false;
                        if (a.isDestroyed()) return;
                        nightChart = ch;
                        if (saveToo) nightSaved = sv;
                        if (panelMode == NIGHT) openPanel(NIGHT);
                    }
                });
            }
        });
    }

    /** The night's card (its chart and lines) in Pictures/NightSky, and its meteors' list in Documents/NightSky. */
    static String saveNight(Context app, MeteorWatch.Watch w, List<String> lines, Bitmap chart) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(w.startMs));
        boolean card = false, list = false;
        Bitmap pic = null;
        try {
            pic = cardPicture(chart, lines);
            MediaSaver.Exif e = new MediaSaver.Exif();
            e.make = Build.MANUFACTURER;
            e.model = Build.MODEL;
            e.description = "Night Sky Meteor Watch";
            e.time = new Date(w.startMs);
            e.width = pic.getWidth();
            e.height = pic.getHeight();
            MediaSaver.saveJpeg(app, pic, "MeteorWatch_" + stamp, e);
            card = true;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "meteor watch card not saved", e);
        } finally {
            if (pic != null) pic.recycle();
        }
        if (!w.meteors.isEmpty()) {
            try {
                final byte[] csv = MeteorWatch.csv(w).getBytes("UTF-8");
                MediaSaver.saveDocument(app, "MeteorWatch_" + stamp + "_meteors.csv", "text/csv", new MediaSaver.Writer() {
                    @Override
                    public void write(OutputStream os) throws IOException {
                        os.write(csv);
                    }
                });
                list = true;
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("NightSky", "meteor watch list not saved", e);
            }
        }
        if (card && list) return "Saved: this card in Pictures/NightSky, and the list of your meteors in Documents/NightSky (it opens in a spreadsheet).";
        if (card) return "Saved: this card in Pictures/NightSky.";
        if (list) return "Saved: the list of your meteors in Documents/NightSky.";
        return "Your card couldn't be saved this time.";
    }

    // ------------------------------------------------------------------------------------------------
    // drawing on the window

    /** Drawn by the window itself, just after its sky (its overlay): the meteors stay on the stars as the phone moves. */
    final class Streaks extends Drawable {
        @Override
        public void draw(Canvas c) {
            try {
                drawOn(c);
            } catch (RuntimeException e) {
                android.util.Log.w("NightSky", "meteor watch drawing", e);
            }
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter cf) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    void drawOn(Canvas c) {
        SkyWindow.View v = a.lastView;
        Locator.Place p = a.place;
        MeteorWatch.Watch w = watch;
        if (v == null || p == null) return;
        long now = a.now();
        boolean meteors = w != null && !w.meteors.isEmpty() && (w.on() || now - w.endMs < 3600_000L);
        if (meteors || counting) {
            double[] m = v.fromJ2000(Astro.j2000ToEnu(Astro.jdUtc(now + a.offsetMs), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG));
            if (counting) orionBox(c, v, m);
            if (meteors) {
                int n = w.meteors.size();
                for (int i = 0; i < n; i++) {
                    MeteorWatch.Meteor mt = w.meteors.get(i);
                    boolean latest = i == n - 1;
                    pLine.setColor(mt.fireball ? FIRE : mt.asking() ? ASK : mt.lone() ? LONE : GOLD);
                    pLine.setAlpha(latest ? 255 : 150);
                    pLine.setStrokeWidth(a.dp(mt.fireball ? 4 : latest ? 3 : 2));
                    segment(c, v, m, mt.a, mt.b, pLine, true);
                }
                // the latest one's line run back to its radiant: where it flew out of
                MeteorWatch.Meteor s = shown;
                double[] rad = shownRadiant;
                if (s != null && rad != null && SystemClock.uptimeMillis() < shownUntil && !s.lone()) {
                    double[] near = nearest(s.a, s.b, rad);
                    if (near != null) segment(c, v, m, s.a, near, pDash, false);
                    if (project(v, m, rad, q)) c.drawCircle((float) q[0], (float) q[1], a.dp(14), pRing);
                }
            }
        }
        // the finger's own path while it swipes
        if (trailN >= 4) {
            path.reset();
            path.moveTo(trail[0], trail[1]);
            for (int k = 2; k + 1 < trailN; k += 2) path.lineTo(trail[k], trail[k + 1]);
            c.drawPath(path, pTrail);
        }
    }

    /** Orion's box: its four sides, and its corner stars' names. */
    void orionBox(Canvas c, SkyWindow.View v, double[] m) {
        double[][] k = MeteorWatch.orionCorners();
        for (int i = 0; i < 4; i++) segment(c, v, m, k[i], k[(i + 1) % 4], pBox, false);
        for (int i = 0; i < 4; i++) {
            if (project(v, m, k[i], q)) c.drawText(MeteorWatch.ORION_NAMES[i], (float) q[0] + a.dp(8), (float) q[1] - a.dp(8), pName);
        }
    }

    /** Where a J2000 direction lands on the window ({@code m}: J2000 into the window's camera axes). */
    static boolean project(SkyWindow.View v, double[] m, double[] j, double[] out) {
        double x = m[0] * j[0] + m[1] * j[1] + m[2] * j[2], y = m[3] * j[0] + m[4] * j[1] + m[5] * j[2], z = m[6] * j[0] + m[7] * j[1] + m[8] * j[2];
        double n = Math.sqrt(x * x + y * y + z * z);
        return n > 0 && v.projectView(x / n, y / n, z / n, out);
    }

    /**
     * The great circle from {@code from} to {@code to} (J2000) as the window shows it: a straight line, since the window
     * draws the sky as a pinhole camera sees it; cut where it goes behind the phone. An arrowhead at {@code to}.
     */
    void segment(Canvas c, SkyWindow.View v, double[] m, double[] from, double[] to, Paint p, boolean head) {
        float[] s = seg;
        if (!ends(v, m, from, to, s)) return;
        c.drawLine(s[0], s[1], s[2], s[3], p);
        if (head && s[4] > 0) head(c, s[0], s[1], s[2], s[3], a.dp(11), p);
    }

    final float[] seg = new float[5];

    /**
     * The ends on the window of the great circle from {@code from} to {@code to} (J2000), cut where it goes behind the
     * phone: {x0, y0, x1, y1} and, with room for it, whether its far end is the real one (1) or a cut (0). False if
     * none of it is in front.
     */
    static boolean ends(SkyWindow.View v, double[] m, double[] from, double[] to, float[] out) {
        double ax = m[0] * from[0] + m[1] * from[1] + m[2] * from[2], ay = m[3] * from[0] + m[4] * from[1] + m[5] * from[2],
                az = m[6] * from[0] + m[7] * from[1] + m[8] * from[2];
        double bx = m[0] * to[0] + m[1] * to[1] + m[2] * to[2], by = m[3] * to[0] + m[4] * to[1] + m[5] * to[2],
                bz = m[6] * to[0] + m[7] * to[1] + m[8] * to[2];
        final double near = 0.05;
        boolean whole = true;
        if (az < near && bz < near) return false;
        if (az < near) {
            double t = (near - az) / (bz - az);
            ax += t * (bx - ax);
            ay += t * (by - ay);
            az = near;
        } else if (bz < near) {
            double t = (near - bz) / (az - bz);
            bx += t * (ax - bx);
            by += t * (ay - by);
            bz = near;
            whole = false;
        }
        out[0] = (float) (v.cx + v.f * ax / az);
        out[1] = (float) (v.cy + v.f * ay / az);
        out[2] = (float) (v.cx + v.f * bx / bz);
        out[3] = (float) (v.cy + v.f * by / bz);
        if (out.length > 4) out[4] = whole ? 1 : 0;
        return true;
    }

    /** An arrowhead at (x1, y1), pointing the way from (x0, y0). */
    static void head(Canvas c, float x0, float y0, float x1, float y1, float h, Paint p) {
        double dx = x1 - x0, dy = y1 - y0, l = Math.hypot(dx, dy);
        if (l < 1) return;
        dx /= l;
        dy /= l;
        double cs = Math.cos(Math.toRadians(28)), sn = Math.sin(Math.toRadians(28));
        c.drawLine(x1, y1, (float) (x1 - h * (dx * cs - dy * sn)), (float) (y1 - h * (dy * cs + dx * sn)), p);
        c.drawLine(x1, y1, (float) (x1 - h * (dx * cs + dy * sn)), (float) (y1 - h * (dy * cs - dx * sn)), p);
    }

    /** Where the great circle through a and b passes nearest a direction (null: they're the same line). */
    static double[] nearest(double[] a, double[] b, double[] r) {
        double[] n = cross(a, b);
        if (!normalize(n)) return null;
        double k = dot(r, n);
        double[] p = {r[0] - k * n[0], r[1] - k * n[1], r[2] - k * n[2]};
        return normalize(p) ? p : null;
    }

    // ------------------------------------------------------------------------------------------------
    // the night's chart and card (pictures, made off the main thread)

    /**
     * Your meteors on a star chart, {@code side} px square: the constellations' figures, north up and east to the left
     * as you see the sky looking up, centred on the radiant of the shower you saw most of (or on your meteors), each
     * meteor an arrow the way it flew.
     */
    static Bitmap chart(MeteorWatch.Watch w, long nowMs, int side) {
        long end = w.endMs > 0 ? w.endMs : nowMs, mid = w.startMs / 2 + end / 2;
        MeteorShowers.Shower seen = mostSeen(w);
        List<MeteorShowers.Shower> ss = w.showers();
        MeteorShowers.Shower ringed = seen != null ? seen : w.meteors.isEmpty() && !ss.isEmpty() ? ss.get(0) : null;
        double[] c = null;
        if (ringed != null) {
            c = MeteorWatch.radiant(ringed, mid, w.latDeg, w.lonDeg);
        } else if (!w.meteors.isEmpty()) {
            c = new double[3];
            for (MeteorWatch.Meteor m : w.meteors) for (int k = 0; k < 3; k++) c[k] += m.a[k] + m.b[k];
            if (!normalize(c)) c = null;
        }
        if (c == null) c = MeteorWatch.zenith(mid, w.latDeg, w.lonDeg);
        double[] e = cross(new double[]{0, 0, 1}, c);
        if (!normalize(e)) e = new double[]{0, 1, 0};
        double[] n = cross(c, e);
        float half = side / 2f;
        double f = half / Math.tan(Math.toRadians(55));
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFF070B12);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        float[] p0 = new float[2], p1 = new float[2];
        // the constellations
        p.setColor(0x6690CAF9);
        p.setStrokeWidth(side / 450f);
        for (Figures.Figure fg : Figures.all()) {
            for (double[][] run : fg.runs) {
                for (int i = 1; i < run.length; i++) {
                    if (chartPt(run[i - 1], c, e, n, f, half, p0) && chartPt(run[i], c, e, n, f, half, p1)) cv.drawLine(p0[0], p0[1], p1[0], p1[1], p);
                }
            }
        }
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0xA090CAF9);
        t.setTextSize(side / 34f);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
        t.setTextAlign(Paint.Align.CENTER);
        for (Figures.Figure fg : Figures.all()) {
            if (dot(fg.label, c) > Math.cos(Math.toRadians(50)) && chartPt(fg.label, c, e, n, f, half, p0)) {
                String cn = BrightStars.constellation(fg.abbr);
                float hw = t.measureText(cn) / 2; // 3.12 captions fit: a name near the chart's edge stays on it
                cv.drawText(cn, Math.max(hw + 4, Math.min(side - hw - 4, p0[0])), p0[1], t);
            }
        }
        // the radiant
        if (ringed != null) {
            p.setColor(GOLD);
            p.setStrokeWidth(side / 300f);
            cv.drawCircle(half, half, side / 40f, p);
            Paint rt = new Paint(Paint.ANTI_ALIAS_FLAG);
            rt.setColor(GOLD);
            rt.setTextSize(side / 30f);
            rt.setTextAlign(Paint.Align.CENTER);
            String rw = "the " + ringed.name + "' radiant";
            CanvasPainter.fit(rt, rw, side - 16); // 3.12 captions fit
            cv.drawText(rw, half, half + side / 40f + side / 24f, rt);
        }
        // your meteors, each the way it flew
        for (MeteorWatch.Meteor m : w.meteors) {
            if (!chartPt(m.a, c, e, n, f, half, p0) || !chartPt(m.b, c, e, n, f, half, p1)) continue;
            p.setColor(m.fireball ? FIRE : m.lone() ? LONE : GOLD);
            p.setStrokeWidth(side / (m.fireball ? 160f : 250f));
            cv.drawLine(p0[0], p0[1], p1[0], p1[1], p);
            head(cv, p0[0], p0[1], p1[0], p1[1], side / 45f, p);
        }
        p.setColor(LINE);
        p.setStrokeWidth(2);
        cv.drawRect(1, 1, side - 1, side - 1, p);
        return b;
    }

    /** Where a direction lands on the chart (false: more than 80° from its middle). */
    static boolean chartPt(double[] v, double[] c, double[] e, double[] n, double f, float mid, float[] out) {
        double z = dot(v, c);
        if (z < 0.17) return false;
        out[0] = (float) (mid - f * dot(v, e) / z);
        out[1] = (float) (mid - f * dot(v, n) / z);
        return true;
    }

    /** The card as a picture: the title, when, the chart, then the night's lines. */
    static Bitmap cardPicture(Bitmap chart, List<String> lines) {
        int w = 1080, pad = 48, inner = w - 2 * pad;
        TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), small = new TextPaint(Paint.ANTI_ALIAS_FLAG), body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        title.setColor(GOLD);
        title.setTextSize(60);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        small.setColor(GREY);
        small.setTextSize(32);
        body.setColor(WHITE);
        body.setTextSize(38);
        List<StaticLayout> ls = new ArrayList<StaticLayout>();
        for (int i = 0; i < lines.size(); i++) ls.add(layout(lines.get(i), i == 0 ? small : body, inner));
        int h = pad + 70 + 16;
        for (int i = 0; i < ls.size(); i++) h += ls.get(i).getHeight() + (i == 0 ? 28 : 16);
        if (chart != null) h += inner + 28;
        h += 50 + pad;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF05070B);
        float y = pad + 60;
        c.drawText("Meteor Watch", pad, y, title);
        y += 26;
        for (int i = 0; i < ls.size(); i++) {
            c.save();
            c.translate(pad, y);
            ls.get(i).draw(c);
            c.restore();
            y += ls.get(i).getHeight() + (i == 0 ? 28 : 16);
            // the chart under the first line (when and how long)
            if (i == 0 && chart != null) {
                c.drawBitmap(chart, null, new RectF(pad, y, pad + inner, y + inner), new Paint(Paint.FILTER_BITMAP_FLAG));
                y += inner + 28;
            }
        }
        TextPaint foot = new TextPaint(small);
        foot.setColor(DIMMED);
        foot.setTextSize(28);
        c.drawText("Night Sky", pad, h - pad, foot);
        return b;
    }

    static StaticLayout layout(String s, TextPaint p, int width) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0, 1.1f).build();
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static boolean normalize(double[] v) {
        double l = Math.sqrt(dot(v, v));
        if (!(l > 1e-12)) return false;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
        return true;
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers, in the Sky Window's own style

    void add(View v, int topDp) {
        panelBody.addView(v, gap(topDp));
    }

    void addWrap(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(topDp);
        panelBody.addView(v, lp);
    }

    void heading(String s) {
        add(text(s, 16, WHITE, true), 16);
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(topDp);
        return lp;
    }

    LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = a.dp(3);
        lp.rightMargin = a.dp(3);
        return lp;
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(a.dp(3), 0, a.dp(1), 0xFF000000);
        return t;
    }

    LinearLayout card() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(a.dp(1), LINE);
        g.setCornerRadius(a.dp(14));
        l.setBackground(g);
        return l;
    }

    Button button(String s, boolean primary) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.BLACK : GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        if (primary) {
            g.setColor(GOLD);
        } else {
            g.setColor(0xFF101418);
            g.setStroke(a.dp(1), LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10));
        return b;
    }

    Button chip(String s, boolean on) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(10), a.dp(8), a.dp(10), a.dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        chipStyle(b, on);
        return b;
    }

    void chipStyle(Button b, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(on ? 0xE03E2F00 : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), on ? GOLD : LINE);
        b.setBackground(g);
        b.setTextColor(on ? GOLD : GREY);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    void toast(String s) {
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show();
    }
}
