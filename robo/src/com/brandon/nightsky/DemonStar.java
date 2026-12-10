package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.VariableStars;
import com.brandon.nightsky.sim.VariableTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Demon Star (3.11) end to end, on the same simulated Pixel 10 Pro XL as the other robots, its family in New York
 * (40.7° N 74.0° W, New York's time), nothing asked of the internet, no camera: the real screens over sessions put in
 * the sessions folder as the phone leaves them once their short frames are measured.
 * <p>
 * Nothing measured yet (the Hunt's Variable stars card opens the screen on no session: its words for a start). Then
 * {@code sim/VariableTest}'s nights, measured as the app measures them: five of Betelgeuse's winter nights, Algol's
 * eclipse of 22 December 2026 through the Tonight plan's two sessions (a cloud over part of it, the truth 7 minutes
 * late and 1.23 magnitudes deep) and the Blaze Star on a quiet April morning, each written with what
 * {@code VariableWatch.measure} then does (its file, the winter diary, the Sky Hunt cards). The eclipse's session on
 * the screen: the light curve, the night's line against the robot's own night from the sessions and the truth, the photos
 * and cloud counted, "Next:" against {@code VariableStars.next} and the robot's own sums for Algol's height, the two
 * stars' drawing, Betelgeuse's diary and its table shared (the diary's rows, no place), the Blaze Star, the cards line,
 * leaving and coming back, Done, Back. The eclipse's other session; the Hunt's cards caught (not NOVA!) and an uncaught
 * one opening the latest session (whose Algol wasn't in the picture); the result screen's card and its button; the
 * session list's buttons; "Plan Algol's eclipse" from the Tonight card on 19 December's evening (the robot's clock,
 * {@code DemonStarActivity.robotAheadMs}); the Blaze Star erupting last. The screens are drawn to PNG.
 * <p>
 * Usage: robo/run.sh DemonStar
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi")
public class DemonStar {
    /** Where the family is; where sim/VariableTest's nights were shot. */
    static final double LAT = 40.7, LON = -74.0, SIM_LAT = 40, SIM_LON = -75;
    static final long MIN = 60_000L;
    /** Betelgeuse's nights: star days before the sim's January evening (19 November to 17 December, after midnight), and what it was set to. */
    static final int[] BETELGEUSE_DAYS = {61, 52, 45, 38, 33};
    static final double[] BETELGEUSE_V = {0.48, 0.55, 0.62, 0.58, 0.66};
    static int failed, checks;
    static File out;
    static Application app;
    final TimeZone ny = TimeZone.getTimeZone("America/New_York");
    File root;
    VariableTest.Robot rb;
    /** The sessions' folders: the eclipse's two (in order), Betelgeuse's nights, the Blaze Star's quiet morning. */
    final List<String> algolDirs = new ArrayList<String>(), betelgeuseDirs = new ArrayList<String>();
    String quietDir;
    /** The eclipse night as the robot puts it together from the sim's own sessions; the robot's own faintest moment and depth. */
    VariableStars.Watch mine;
    long ownMinMs;
    double ownBottom;
    /** Whether the screen last opened said it was working it out at first. */
    boolean working;
    final List<DemonStarActivity> opened = new ArrayList<DemonStarActivity>();

    interface Until {
        boolean done() throws Exception;
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        checks++;
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void demonStar() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "demonstar");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        // the family's own time: the stars' lines, the diary's nights and the Tonight card are worded in it
        TimeZone.setDefault(ny);
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        Shadows.shadowOf(app).declareComponentUnbindable(new ComponentName(app, CaptureService.class));
        FakeMediaStore.install(new File(out, "media"));
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Prefs prefs = new Prefs(app);
        // nothing asked of the internet: no weather forecast, no satellites' orbits
        prefs.setForecast(false);
        prefs.setSatelliteData(false);
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 10;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * MIN;
        place.source = "gps";
        prefs.savePlace(place);
        root = SessionController.sessionsRoot(app);
        ShadowLog.clear();
        say("now " + stamp(System.currentTimeMillis()));

        ActivityInfo ai = app.getPackageManager().getActivityInfo(new ComponentName(app, DemonStarActivity.class), 0);
        check("held upright: the screen doesn't turn (portrait in the manifest)", ai.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "");
        nothing();
        nights();
        eclipse();
        otherSession();
        hunt();
        result();
        sessionsPage();
        tonight();
        nova();
        boolean warned = false;
        for (ShadowLog.LogItem i : ShadowLog.getLogs()) warned |= "NightSky".equals(i.tag) && "demon star".equals(i.msg);
        ShadowLooper.idleMainLooper();
        check("no screen had trouble reading or drawing (nothing logged as \"demon star\")", !warned && opened.size() >= 6, opened.size() + " screens");
        check("the log: no errors from the app", errors().isEmpty(), errors().toString());

        say(String.format(Locale.US, "==== %d problems (%d checks, %.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // nothing measured yet

    void nothing() throws Exception {
        say("== nothing measured yet");
        ActivityController<SkyHuntActivity> hc = hunt("0_hunt_empty");
        SkyHuntActivity hs = hc.get();
        boolean none = true;
        for (String[] c : VariableStars.CARDS) none &= hs.cells.get(c[0]) != null && !Hunt.load(app).has(c[0]);
        check("the Hunt's four Variable stars cards there, none caught", none, "");
        Intent i = tapCard(hs, "var:algol");
        hc.pause().stop().destroy();
        check("an uncaught one (Algol's eclipse measured) opens the Demon Star on no session", ours(i) && !i.hasExtra(DemonStarActivity.EXTRA_FOLDER),
                String.valueOf(i));
        ActivityController<DemonStarActivity> c = open(ours(i) ? i : new Intent(app, DemonStarActivity.class));
        DemonStarActivity a = c.get();
        List<String> t = texts(a);
        check("the title and what it's for", t.contains("THE DEMON STAR") && t.contains("Stars that change, measured in your own photos"), "");
        check("Algol's card: what it does, for a start", card(a, "ALGOL, THE DEMON STAR", 1).equals("Algol, in Perseus, dims from magnitude 2.1 to 3.4 for a "
                + "few hours every 2 days, 20 hours and 49 minutes."), card(a, "ALGOL, THE DEMON STAR", 1));
        nextLine(a);
        List<ImageView> iv = images(a);
        check("no light curve, no diary chart: only the two stars' drawing", iv.size() == 1 && size(bitmap(iv.get(0))).equals("1200 x 260"), iv.size() + " pictures");
        check("Betelgeuse's diary: no nights yet, and how to start one; nothing to share", card(a, "BETELGEUSE'S WINTER DIARY", 1).equals("No nights yet: any "
                + "session with Orion in the picture adds one.") && Moon.button((ViewGroup) content(a), "Share the diary as a table") == null, card(a, "BETELGEUSE'S WINTER DIARY", 1));
        check("the Blaze Star: what it is, and that a session with the Northern Crown checks it", card(a, "THE BLAZE STAR", 1).equals("T Coronae Borealis, "
                + "between Arcturus and Vega, is about magnitude 10, far too faint to see, and is due to flare up to about 2 for a week, as it did in 1866 "
                + "and 1946. Any session with the Northern Crown in the picture checks it."), card(a, "THE BLAZE STAR", 1));
        check("no Sky Hunt line (nothing earned), the way it's measured said", line(a, "Sky Hunt: ").isEmpty() && line(a, "How it's measured: ").startsWith(
                "How it's measured: the phone takes a short photo now and then through the night"), "");
        shot(a, 0, "1_nothing");
        done(c, a);
    }

    // ------------------------------------------------------------------------------------------------
    // the nights

    void nights() throws Exception {
        say("== the nights (sim/VariableTest's), written as the phone leaves them");
        long t0 = System.currentTimeMillis();
        long[] from = new long[BETELGEUSE_DAYS.length];
        for (int k = 0; k < from.length; k++) from[k] = VariableTest.BETELGEUSE_MS - BETELGEUSE_DAYS[k] * VariableTest.STAR_DAY_MS;
        rb = VariableTest.robotNights(from, BETELGEUSE_V);
        say(String.format(Locale.US, "  simulated and measured in %.0f s; predicted minimum %s, the truth %s", (System.currentTimeMillis() - t0) / 1000.0,
                stamp(rb.predictedMs), stamp(rb.trueMinMs)));
        VariableStars.Watch w1 = rb.algol.isEmpty() ? null : rb.algol.get(0).get(VariableStars.ALGOL);
        VariableStars.Watch w2 = rb.algol.size() < 2 ? null : rb.algol.get(1).get(VariableStars.ALGOL);
        check("the plan's two sessions, Algol measured in each", rb.algol.size() == 2 && rb.algolSpans.size() == 2 && w1 != null && w2 != null && w1.used > 0
                && w2.used > 0, rb.algol.size() + " sessions" + (w1 != null && w2 != null ? ", " + w1.used + " + " + w2.used + " frames used" : ""));
        // the night, as the robot puts it together from the sim's sessions as their files keep them: its fit, and the points round its faintest moment
        List<VariableStars.Session> kept = new ArrayList<VariableStars.Session>();
        for (VariableStars.Session s : rb.algol) kept.add(VariableStars.fromJson(VariableStars.toJson(s)));
        mine = VariableStars.algolNight(kept);
        List<VariableStars.Point> pts = new ArrayList<VariableStars.Point>();
        for (VariableStars.Session s : rb.algol) pts.addAll(s.get(VariableStars.ALGOL).points);
        ownMinMs = mine != null && mine.fit != null ? mine.fit.minMs : 0;
        ownBottom = bottom(pts, ownMinMs);
        check("the night put together from the sim's two sessions times the truth's faintest moment (within 5 minutes)", mine != null && mine.fit != null
                && mine.fit.ok && Math.abs(ownMinMs - rb.trueMinMs) <= 5 * MIN, String.format(Locale.US, "%s, %+.1f min from the truth (%s)", clock(ownMinMs),
                (ownMinMs - rb.trueMinMs) / 60_000.0, clock(rb.trueMinMs)));
        check("  the points round it as faint as the truth (within 0.1)", Math.abs(ownBottom - (VariableStars.ALGOL.v + rb.depth)) <= 0.1,
                String.format(Locale.US, "%.2f, the truth %.2f", ownBottom, VariableStars.ALGOL.v + rb.depth));
        // written in the order the phone develops them, each as VariableWatch.measure leaves it
        for (int k = 0; k < rb.betelgeuse.size(); k++) {
            long t = from[k] - 2 * MIN;
            betelgeuseDirs.add(develop(t, t + 30 * MIN, rb.betelgeuse.get(k)));
        }
        for (int k = 0; k < rb.algol.size(); k++) algolDirs.add(develop(rb.algolSpans.get(k)[0], rb.algolSpans.get(k)[1], rb.algol.get(k)));
        long q = rb.tcrbQuiet.get(VariableStars.T_CRB).points.get(0).ms - 2 * MIN;
        quietDir = develop(q, q + 30 * MIN, rb.tcrbQuiet);
        say("  sessions: " + betelgeuseDirs + " " + algolDirs + " " + quietDir);

        // the winter diary: a night for each Betelgeuse session, the Blaze Star's morning
        List<VariableStars.DiaryEntry> diary = VariableWatch.diary(app);
        int bn = 0, tn = 0, right = 0;
        StringBuilder sb = new StringBuilder();
        for (VariableStars.DiaryEntry e : diary) {
            if (e.star.equals(VariableStars.BETELGEUSE.id)) {
                bn++;
                int k = betelgeuseDirs.indexOf(e.session);
                VariableStars.Watch w = k < 0 ? null : rb.betelgeuse.get(k).get(VariableStars.BETELGEUSE);
                boolean ok = w != null && Math.abs(e.v - w.v) < 1e-4 && Math.abs(e.v - BETELGEUSE_V[k]) <= 0.12 && e.night.equals(evening(e.ms)) && e.frames == w.used;
                if (ok) right++;
                sb.append(String.format(Locale.US, "%s %.2f (set %.2f); ", e.night, e.v, k < 0 ? Double.NaN : BETELGEUSE_V[k]));
            } else if (e.star.equals(VariableStars.T_CRB.id)) {
                tn++;
            }
        }
        check("the diary: each Betelgeuse night as measured (within 0.12 of what it was set to), on its evening", bn == 5 && right == 5, sb.toString());
        check("  and the Blaze Star's quiet morning, no eruption", tn == 1 && !diary.get(diary.size() - 1).nova, tn + " T CrB nights");
        String csvFile = read(new File(VariableWatch.diaryDir(app), "diary.csv"));
        check("  kept as a table for a spreadsheet beside it (diary.csv: a row a night)", csvFile.startsWith("star,night,utc,v,err,faintest_seen,nova,frames\n")
                && csvFile.split("\n").length == 1 + diary.size(), csvFile.split("\n").length + " lines");

        // the cards each session caught, as developing them does
        SkyHunt h = Hunt.load(app);
        SkyHunt.Caught ka = h.caught.get("var:algol"), kb = h.caught.get("var:betelgeuse"), kt = h.caught.get("var:tcrb");
        check("the nights' Sky Hunt cards caught: Algol's eclipse measured, Betelgeuse measured, The Blaze Star checked", ka != null && kb != null && kt != null,
                h.caught.keySet().toString());
        check("  and not NOVA! on a quiet morning", !h.has("var:nova"), "");
        check("  Algol's kept with its light curve, Betelgeuse's with its diary (snapshots)", ka != null && kb != null && !ka.snap.isEmpty() && !kb.snap.isEmpty()
                && Hunt.snapFile(app, ka.snap).length() > 2000 && Hunt.snapFile(app, kb.snap).length() > 2000, ka == null || kb == null ? "" : ka.snap + ", " + kb.snap);
        check("  Betelgeuse's caught each of its 5 nights; the Blaze Star's once", kb != null && kt != null && kb.times == 5 && kt.times == 1,
                (kb == null ? "-" : kb.times) + ", " + (kt == null ? "-" : kt.times));
        String l1 = read(new File(new File(root, algolDirs.get(0)), "log.txt")), l2 = read(new File(new File(root, algolDirs.get(1)), "log.txt"));
        boolean any1 = l1.contains("variable stars: Sky Hunt var:algol"), new2 = l2.contains("variable stars: Sky Hunt var:algol, a new card, +150");
        String own1 = w1 == null ? "" : w1.line;
        check("  Algol's caught by the eclipse's second session (a new card, +150): the first's half of the night can't time it by itself (no card in its log, "
                + "its own line says why)", ka != null && ka.times == 1 && new2 && !any1 && own1.endsWith("but its faintest moment couldn't be found: the frames "
                + "don't reach far enough on both sides of the faintest moment."), (ka == null ? "" : ka.times + " times; ") + (any1 ? "first caught it; " : "")
                + (new2 ? "" : "second not new; ") + own1);
    }

    /** A session's folder as the app leaves it once its short frames are measured: its settings, and what VariableWatch.measure does then. */
    String develop(long startMs, long endMs, VariableStars.Session s) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        f.setTimeZone(ny);
        String folder = "session_" + f.format(new Date(startMs));
        File d = new File(root, folder);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        SessionStore st = new SessionStore(d);
        Properties p = new Properties();
        p.setProperty("state", "developed");
        p.setProperty("mode", "deep");
        p.setProperty("capture.startWallMs", Long.toString(startMs));
        p.setProperty("capture.durationSec", Long.toString((endMs - startMs) / 1000));
        p.setProperty("lat", Double.toString(SIM_LAT));
        p.setProperty("lon", Double.toString(SIM_LON));
        st.writeSettings(p);
        // VariableWatch.measure, once VariableStars.measure is done: the session's file, the winter diary, the night's cards
        st.writeText(VariableWatch.FILE, VariableStars.toJson(s));
        Method add = VariableWatch.class.getDeclaredMethod("addToDiary", Context.class, String.class, VariableStars.Session.class);
        add.setAccessible(true);
        add.invoke(null, app, folder, s);
        Method cards = VariableWatch.class.getDeclaredMethod("catchCards", Context.class, SessionStore.class, VariableStars.Session.class);
        cards.setAccessible(true);
        cards.invoke(null, app, st, s);
        // developed a quarter of an hour after it ended
        //noinspection ResultOfMethodCallIgnored
        new File(d, VariableWatch.FILE).setLastModified(endMs + 15 * MIN);
        return folder;
    }

    // ------------------------------------------------------------------------------------------------
    // the eclipse's session on the screen

    void eclipse() throws Exception {
        say("== the eclipse's first session on the screen");
        String f1 = algolDirs.get(0);
        ActivityController<DemonStarActivity> c = open(new Intent(app, DemonStarActivity.class).putExtra(DemonStarActivity.EXTRA_FOLDER, f1));
        DemonStarActivity a = c.get();
        // "Working it out…" shows only until the screen's own thread is done, which can beat the robot's first look: a race, so not a check
        check("it shows the night once it has worked it out", ((TextView) Moon.field(a, "status")).getVisibility() == View.GONE,
                working ? "\"Working it out…\" at first" : "(worked out before the robot's first look)");
        List<ImageView> iv = images(a);
        Bitmap curve = iv.isEmpty() ? null : bitmap(iv.get(0));
        check("the light curve: a chart 1200 x 768 (sharp on the phone)", curve != null && size(curve).equals("1200 x 768") && lit(curve) > 3000,
                curve == null ? "none" : size(curve) + ", " + lit(curve) + " pixels lit");
        Bitmap own = mine != null ? VariableWatch.chart(mine, DemonStarActivity.WIDTH) : null;
        check("  the whole night's: both sessions' points and the fit (as the robot draws the sim's own night)", curve != null && own != null && same(curve, own), "");
        Moon.save(curve, "curve");

        // the night's line, against the robot's numbers
        String night = card(a, "ALGOL, THE DEMON STAR", 1);
        check("the night's line is the night's (both sessions' points fitted)", mine != null && night.equals(mine.line), night);
        Matcher m = Pattern.compile("Algol was faintest at (\\d+:\\d\\d [AP]M), magnitude (\\d\\.\\d) \\(it's 2\\.1 the rest of the time\\): (\\d+) minutes (late|early) "
                + "against the prediction \\((\\d+:\\d\\d [AP]M)\\)\\. (.*)").matcher(night);
        boolean parsed = m.matches();
        check("  in the words a person reads: faintest at, magnitude, minutes late or early against the prediction", parsed, night);
        if (parsed) {
            long faint = at(m.group(1), rb.predictedMs), pred = at(m.group(5), rb.predictedMs);
            check("  its faintest moment the fit's from the sessions' points (the robot's own night), within 5 minutes of the truth", m.group(1).equals(clock(ownMinMs))
                    && Math.abs(faint - rb.trueMinMs) <= 5 * MIN, String.format(Locale.US, "%s: the robot's %s, the truth %s", m.group(1), clock(ownMinMs), clock(rb.trueMinMs)));
            double mag = Double.parseDouble(m.group(2));
            check("  its magnitude within 0.15 of the robot's bottom and 0.1 of the truth's", Math.abs(mag - ownBottom) <= 0.15
                    && Math.abs(mag - (VariableStars.ALGOL.v + rb.depth)) <= 0.1, String.format(Locale.US, "%.1f: the robot's %.2f, the truth %.2f", mag, ownBottom,
                    VariableStars.ALGOL.v + rb.depth));
            check("  the prediction is Algol's minimum nearest (the sim's predicted, by the foils' elements)", m.group(5).equals(clock(rb.predictedMs))
                    && rb.predictedMs == VariableStars.minimumNear(rb.trueMinMs), m.group(5) + " " + stamp(rb.predictedMs));
            long late = Math.round((mine.fit.minMs - rb.predictedMs) / 60_000.0);
            check("  late by the fit's minutes (the two times shown agree), and a third star's swing said for a few minutes off", m.group(4).equals(late >= 0 ? "late" : "early")
                    && Integer.parseInt(m.group(3)) == Math.abs(late) && Math.abs(Math.abs(faint - pred) / MIN - Math.abs(late)) <= 1
                    && (Math.abs(late) <= 2 || Math.abs(late) > 15 || m.group(6).startsWith("Algol has a third star")), m.group(3) + " " + m.group(4) + ", " + late);
        }
        // the photos counted from the sessions' files
        int used = 0, cloud = 0, comps = 0, coveredOut = 0;
        String names = "";
        for (String f : algolDirs) {
            VariableStars.Watch w = VariableWatch.load(new File(root, f)).get(VariableStars.ALGOL);
            if (names.isEmpty()) names = w.compNames;
            for (VariableStars.Point p : w.points) {
                if (p.used) used++;
                else if (p.why.startsWith("cloud") || p.why.startsWith("patchy")) cloud++;
                if (rb.cloudyMs.contains(p.ms) && !p.used) coveredOut++;
            }
            comps = Math.max(comps, w.comps);
        }
        String photos = String.format(Locale.US, "From %d short photos (%d left out under cloud), measured against %d steady stars nearby (%s).", used, cloud, comps, names);
        check("the photos: the sessions' used and cloudy frames, the steady stars", card(a, "ALGOL, THE DEMON STAR", 2).equals(photos), card(a, "ALGOL, THE DEMON STAR", 2));
        check("  the cloud's frames are the ones left out under cloud (all of them)", cloud == rb.cloudyMs.size() && coveredOut == rb.cloudyMs.size(),
                cloud + " left out, " + rb.cloudyMs.size() + " under the sim's cloud");
        nextLine(a);
        // the two stars
        Bitmap pairs = iv.size() > 1 ? bitmap(iv.get(1)) : null;
        int[] px = Moon.pixels(pairs);
        int blue = px == null ? 0 : Spin.count(px, 0xFFBBDEFB) + Spin.count(px, 0xFFE3F2FD), orange = px == null ? 0 : Spin.count(px, 0xFFF57C00);
        check("the two stars at five moments: the small blue-white one and the big orange one", pairs != null && size(pairs).equals("1200 x 260") && blue > 500
                && orange > 500, (pairs == null ? "none" : size(pairs)) + ", " + blue + " blue-white, " + orange + " orange");
        Moon.save(pairs, "pairs");
        check("  why it dims, and Goodricke", line(a, "Why it dims: ").equals("Why it dims: Algol is two stars going round each other. Every 2 days 21 hours "
                + "the big dim orange one passes in front of the small bright blue-white one, and for a few hours Algol fades to about a third of its usual light. Goodricke, "
                + "a deaf 18-year-old, timed it in 1783 and guessed why."), "");
        // Betelgeuse's diary
        List<VariableStars.DiaryEntry> diary = VariableWatch.diary(app);
        Set<String> evenings = new HashSet<String>();
        for (VariableStars.DiaryEntry e : diary) if (e.star.equals(VariableStars.BETELGEUSE.id)) evenings.add(evening(e.ms));
        check("Betelgeuse's diary: its nights counted (no line for this session: Orion wasn't in its picture)", card(a, "BETELGEUSE'S WINTER DIARY", 1).equals(
                evenings.size() + " nights so far. Orion's red shoulder swells and shrinks by itself, over months.") && rb.algol.get(0).get(VariableStars.BETELGEUSE) == null,
                card(a, "BETELGEUSE'S WINTER DIARY", 1));
        Bitmap dc = iv.size() > 2 ? bitmap(iv.get(2)) : null;
        check("  its chart, 1200 x 720: the diary's nights", dc != null && size(dc).equals("1200 x 720") && same(dc, VariableWatch.diaryChart(diary, DemonStarActivity.WIDTH)),
                dc == null ? "none" : size(dc));
        Moon.save(dc, "diary");
        share(a, diary);
        check("the Blaze Star: not in this session's picture, so what it is", card(a, "THE BLAZE STAR", 1).startsWith("T Coronae Borealis, between Arcturus and Vega"), "");
        check("the night's cards: \"Sky Hunt: Algol's eclipse measured\", in gold", line(a, "Sky Hunt: ").equals("Sky Hunt: Algol's eclipse measured")
                && view(a, "Sky Hunt: ").getCurrentTextColor() == DemonStarActivity.GOLD, line(a, "Sky Hunt: "));
        check("how it's measured: short photos against steady stars near it, the dip's two sides", line(a, "How it's measured: ").contains("Algol's faintest "
                + "moment is where its dip looks the same on both sides, the way astronomers have timed eclipses since 1956."), "");
        // the pictures for the release: the top, the curve's card, the diary
        shot(a, 0, "2_eclipse_top");
        shot(a, top(a, "ALGOL, THE DEMON STAR") - dp(a, 8), "3_eclipse_curve");
        shot(a, top(a, "BETELGEUSE'S WINTER DIARY") - dp(a, 12), "4_eclipse_diary");
        whole(a, "5_eclipse_page");
        // leaving and coming back
        String before = texts(a).toString();
        c.pause().stop();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        c.restart().start().resume();
        Day.layout(a);
        check("left and come back to: the same night, nothing worked out again", texts(a).toString().equals(before)
                && ((TextView) Moon.field(a, "status")).getVisibility() == View.GONE && images(a).size() == 3, "");
        back(c, a);
    }

    /** "Share the diary as a table": the diary's rows as the robot reads them from the sessions, and no place. */
    void share(DemonStarActivity a, List<VariableStars.DiaryEntry> diary) throws Exception {
        Button b = Moon.button((ViewGroup) content(a), "Share the diary as a table");
        if (b != null) Monkey.tap(b, 0.5f, 0.5f);
        Intent chooser = Shadows.shadowOf(a).getNextStartedActivity();
        Intent sent = Moon.sent(chooser);
        String csv = sent == null ? "" : String.valueOf(sent.getStringExtra(Intent.EXTRA_TEXT));
        check("\"Share the diary as a table\": a text sent through Android's chooser, \"Variable star diary\"", b != null && chooser != null
                && Intent.ACTION_CHOOSER.equals(chooser.getAction()) && sent != null && Intent.ACTION_SEND.equals(sent.getAction()) && "text/plain".equals(sent.getType())
                && "Variable star diary".equals(sent.getStringExtra(Intent.EXTRA_SUBJECT)), String.valueOf(sent));
        // the rows the robot expects: each night from its session as the sim measured it
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder want = new StringBuilder("star,night,utc,v,err,faintest_seen,nova,frames\n");
        for (VariableStars.DiaryEntry e : diary) {
            int k = betelgeuseDirs.indexOf(e.session);
            VariableStars.Watch w = k >= 0 ? rb.betelgeuse.get(k).get(VariableStars.BETELGEUSE) : e.session.equals(quietDir) ? rb.tcrbQuiet.get(VariableStars.T_CRB) : null;
            if (w == null) {
                want.append("(a night from no session of the robot's: ").append(e.session).append(")\n");
                continue;
            }
            want.append(w.star.id).append(',').append(evening(e.ms)).append(',').append(utc.format(new Date(e.ms))).append(',')
                    .append(Double.isNaN(w.v) ? "" : String.format(Locale.US, "%.2f", w.v)).append(',')
                    .append(Double.isNaN(w.err) ? "" : String.format(Locale.US, "%.2f", w.err)).append(',')
                    .append(Double.isNaN(w.limit) ? "" : String.format(Locale.US, "%.1f", w.limit)).append(',')
                    .append(w.nova ? "yes" : "no").append(',').append(w.used).append('\n');
        }
        check("  the table: a header and the diary's 6 rows, each night's numbers as measured", csv.equals(want.toString()) && diary.size() == 6, csv.replace("\n", " | "));
        boolean place = csv.contains("lat") || csv.contains("lon");
        for (String row : csv.split("\n")) {
            for (String cell : row.split(",", -1)) {
                for (double d : new double[]{LAT, LON, SIM_LAT, SIM_LON}) place |= cell.matches("-?\\d+(\\.\\d+)?") && Math.abs(Double.parseDouble(cell) - d) < 0.051;
            }
        }
        check("  no place in it (no latitude or longitude, the family's or the sessions')", !place && csv.split("\n")[0].split(",").length == 8, "");
        check("  the same table as diary.csv beside the diary", csv.equals(read(new File(VariableWatch.diaryDir(app), "diary.csv"))), "");
    }

    /** "Next:": the next well placed eclipse here, as VariableStars.next has it; Algol's height by the robot's own sums. */
    void nextLine(DemonStarActivity a) {
        long now = System.currentTimeMillis();
        VariableStars.Dimming d = VariableStars.next(LAT, LON, now, ny, 30);
        String shown = line(a, "Next: ");
        check("Next: the next well placed eclipse here (VariableStars.next)", d != null && shown.equals("Next: " + d.line), shown);
        if (d == null) return;
        double alt = algolAlt(d.minMs, LAT, LON);
        check("  Algol " + (alt >= 70 ? "right overhead" : "high") + " then by the robot's own sums, and the window's times in the line",
                (alt >= 70) == d.line.contains("right overhead") && alt >= 40 && d.line.contains("faintest at " + Tonight.clock(d.minMs, ny))
                        && d.line.contains(Tonight.clock(d.toMs, ny) + "."), String.format(Locale.US, "%.0f deg at %s", alt, stamp(d.minMs)));
        if (now < ny(2026, 12, 19, 0, 0) && now > ny(2026, 11, 25, 0, 0)) {
            check("  which is Saturday 19 December's, faintest at 10:49 PM", d.line.startsWith("Algol, the Demon Star, dims on Saturday night: faintest at 10:49 PM"), d.line);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the eclipse's other session

    void otherSession() throws Exception {
        say("== the eclipse's second session");
        ActivityController<DemonStarActivity> c = open(new Intent(app, DemonStarActivity.class).putExtra(DemonStarActivity.EXTRA_FOLDER, algolDirs.get(1)));
        DemonStarActivity a = c.get();
        check("the same night from its other session: the same line, both sessions' photos", mine != null && card(a, "ALGOL, THE DEMON STAR", 1).equals(mine.line)
                && card(a, "ALGOL, THE DEMON STAR", 2).startsWith("From " + mine.used + " short photos (" + mine.cloudy + " left out under cloud)"),
                card(a, "ALGOL, THE DEMON STAR", 2));
        Bitmap curve = images(a).isEmpty() ? null : bitmap(images(a).get(0));
        check("  and the same curve", curve != null && mine != null && same(curve, VariableWatch.chart(mine, DemonStarActivity.WIDTH)), "");
        done(c, a);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky Hunt

    void hunt() throws Exception {
        say("== the Sky Hunt's Variable stars cards");
        ActivityController<SkyHuntActivity> hc = hunt("6_hunt");
        SkyHuntActivity hs = hc.get();
        String today = new SimpleDateFormat("d MMM", Locale.US).format(new Date());
        StringBuilder sb = new StringBuilder();
        boolean ok = true;
        for (String[] c : VariableStars.CARDS) {
            TextView w = hs.cellWords.get(c[0]);
            String t = w == null ? "(none)" : w.getText().toString();
            ok &= w != null && t.startsWith("Caught " + today) == !c[0].equals("var:nova");
            sb.append(c[0]).append(": ").append(t).append("; ");
        }
        check("the cards caught \"Caught " + today + "\", NOVA! still out there", ok, sb.toString());
        LinearLayout algol = hs.cells.get("var:algol");
        if (algol != null) Monkey.tap(algol, 0.5f, 0.3f);
        check("a caught one (Algol's eclipse measured) shows its story there", hs.detail != null && Shadows.shadowOf(hs).getNextStartedActivity() == null, "");
        Window.screenOf(hs, "7_hunt_algol");
        hs.closeDetail();
        Intent i = tapCard(hs, "var:nova");
        hc.pause().stop().destroy();
        check("an uncaught one (NOVA!) opens the Demon Star on no session", ours(i) && !i.hasExtra(DemonStarActivity.EXTRA_FOLDER), String.valueOf(i));
        // the session measured last: the Blaze Star's quiet morning, whose Algol wasn't in the picture
        ActivityController<DemonStarActivity> c = open(ours(i) ? i : new Intent(app, DemonStarActivity.class));
        DemonStarActivity a = c.get();
        VariableStars.Watch q = rb.tcrbQuiet.get(VariableStars.T_CRB);
        check("opened on no session, it shows the one measured last (the Blaze Star's quiet morning)", new File(root, quietDir).equals(VariableWatch.latest(app))
                && card(a, "THE BLAZE STAR", 1).equals(q.line), card(a, "THE BLAZE STAR", 1));
        check("  its Algol wasn't in the picture, and the screen says so", rb.tcrbQuiet.get(VariableStars.ALGOL) == null
                && card(a, "ALGOL, THE DEMON STAR", 1).equals("Algol wasn't in this session's picture."), card(a, "ALGOL, THE DEMON STAR", 1));
        check("  the quiet line: fainter than the frames would show, due to flare up", q.line.startsWith("The Blaze Star: quiet tonight (")
                && q.line.endsWith("It's due to flare up to about magnitude 2, as bright as the North Star, as it did in 1866 and 1946.") && !q.nova, q.line);
        check("  no curve, the diary still there; its cards: \"Sky Hunt: The Blaze Star checked\"", images(a).size() == 2
                && line(a, "Sky Hunt: ").equals("Sky Hunt: The Blaze Star checked"), images(a).size() + " pictures, " + line(a, "Sky Hunt: "));
        shot(a, 0, "8_latest_quiet");
        done(c, a);
        // a folder that has nothing measured
        File empty = new File(root, "session_20261208_203000");
        //noinspection ResultOfMethodCallIgnored
        empty.mkdirs();
        c = open(new Intent(app, DemonStarActivity.class).putExtra(DemonStarActivity.EXTRA_FOLDER, empty.getName()));
        a = c.get();
        check("a session with nothing measured: Algol's words for a start, no curve, no crash", card(a, "ALGOL, THE DEMON STAR", 1).startsWith("Algol, in Perseus, dims")
                && images(a).size() == 2 && line(a, "Sky Hunt: ").isEmpty(), "");
        done(c, a);
    }

    // ------------------------------------------------------------------------------------------------
    // the result screen and the sessions page

    void result() throws Exception {
        say("== the result screen's card");
        String f1 = algolDirs.get(0);
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        waitIdle(1500);
        View card = showResult(main, f1, rb.algolSpans.get(0));
        StringBuilder want = new StringBuilder();
        for (VariableStars.Watch w : rb.algol.get(0).watches) {
            if (w.line.isEmpty()) continue;
            if (want.length() > 0) want.append("\n");
            want.append(w.line);
        }
        List<TextView> tv = new ArrayList<TextView>();
        if (card != null) Rainbow.collect(card, tv);
        Button see = card == null ? null : Moon.button((ViewGroup) card, "See the light curve");
        check("the result has \"The Demon Star\" card: the session's own lines (its half of the night) and \"See the light curve\"", card != null && tv.size() == 2
                && tv.get(1).getText().toString().equals(want.toString()) && see != null, tv.size() > 1 ? tv.get(1).getText().toString() : "no card");
        check("  in the result's night colours (red on dark red)", tv.size() == 2 && tv.get(0).getCurrentTextColor() == (Integer) Moon.field(main, "RED")
                && tv.get(1).getCurrentTextColor() == (Integer) Moon.field(main, "RED_DIM"), "");
        Shadows.shadowOf(main).getNextStartedActivity();
        if (see != null) Monkey.tap(see, 0.5f, 0.5f);
        Intent i = Shadows.shadowOf(main).getNextStartedActivity();
        check("  \"See the light curve\" opens the Demon Star on that session", ours(i) && f1.equals(i.getStringExtra(DemonStarActivity.EXTRA_FOLDER)), String.valueOf(i));
        if (card != null) {
            Bitmap b = Bitmap.createBitmap(Math.max(1, card.getWidth()), Math.max(1, card.getHeight()), Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFF000000);
            card.draw(new Canvas(b));
            Moon.save(b, "9_result_card");
            int grey = 0;
            for (int px : Moon.pixels(b)) {
                int r = (px >> 16) & 255, g = (px >> 8) & 255, bl = px & 255;
                if (Math.abs(r - g) < 24 && Math.abs(g - bl) < 24 && r > 60) grey++;
            }
            check("  its button in the night colours as the result's others (nothing grey or white on the red screen)", see != null
                    && see.getBackground() instanceof android.graphics.drawable.GradientDrawable && grey < 40, grey + " grey or white pixels");
            ScrollView sv = Moon.findScroll(content(main));
            int y = 0;
            for (View v = card; v != null && v != sv && v.getParent() instanceof View; v = (View) v.getParent()) y += v.getTop();
            shot(main, Math.max(0, y - dp(main, 330)), "9_result");
        }
        if (ours(i)) {
            ActivityController<DemonStarActivity> c = open(i);
            check("  which shows the whole night's curve", mine != null && card(c.get(), "ALGOL, THE DEMON STAR", 1).equals(mine.line), "");
            done(c, c.get());
        }
        // a session with nothing measured has no such card
        File plain = new File(root, "session_20261208_203000");
        check("a result with nothing measured has no Demon Star card", showResult(main, plain.getName(), new long[]{ny(2026, 12, 8, 20, 30), ny(2026, 12, 8, 21, 0)}) == null, "");
        mc.pause().stop().destroy();
    }

    /** The result screen for a session just developed; its "The Demon Star" card, or null. */
    View showResult(MainActivity main, String folder, long[] span) throws Exception {
        SessionController.Status st = new SessionController.Status();
        st.phase = SessionController.Phase.DONE;
        st.headline = "Your photo is ready";
        st.detail = "Used all the frames (" + (span[1] - span[0]) / MIN + " min).";
        SessionController.Result r = new SessionController.Result();
        r.summary = st.detail;
        r.session = folder;
        r.startedMs = span[0];
        r.durationSec = (int) ((span[1] - span[0]) / 1000);
        r.endedMs = System.currentTimeMillis();
        r.brightness = 0.5f;
        st.result = r;
        Moon.call(main, "showResult", new Class<?>[]{SessionController.Status.class}, st);
        waitIdle(800);
        Day.layout(main);
        View t = view(main, "The Demon Star");
        return t == null || !(t.getParent() instanceof View) ? null : (View) t.getParent();
    }

    void sessionsPage() throws Exception {
        say("== the sessions page");
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        Moon.setField(main, "page", 6);
        Moon.call(main, "showHome", new Class<?>[0]);
        waitIdle(2500);
        Day.layout(main);
        List<Button> bs = new ArrayList<Button>();
        Shower.buttons((ViewGroup) content(main), "Demon Star", bs);
        Set<String> got = new HashSet<String>(), want = new HashSet<String>(betelgeuseDirs);
        want.addAll(algolDirs);
        want.add(quietDir);
        for (Button b : bs) {
            Monkey.tap(b, 0.5f, 0.5f);
            Intent i = Shadows.shadowOf(main).getNextStartedActivity();
            if (ours(i)) got.add(i.getStringExtra(DemonStarActivity.EXTRA_FOLDER));
        }
        check("each session with stars measured has a \"Demon Star\" button opening the screen on it (not the one with none)", bs.size() == want.size()
                && got.equals(want), bs.size() + " buttons, opening " + got);
        Window.screenOf(main, "10_sessions");
        mc.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Tonight card on the eclipse's evening

    void tonight() throws Exception {
        say("== \"Plan Algol's eclipse\" on Saturday 19 December's evening (the robot's clock)");
        long six = ny(2026, 12, 19, 18, 0);
        DemonStarActivity.robotAheadMs = six - System.currentTimeMillis();
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        waitIdle(1500);
        Day.layout(main);
        long now = DemonStarActivity.now();
        Tonight t = Tonight.compute(LAT, LON, now, ny, null, Double.NaN);
        VariableStars.Dimming d = VariableStars.tonight(t, now);
        TextView line = view(main, "Algol, the Demon Star, dims tonight: ");
        check("the Tonight card: Algol dims tonight, faintest at 10:49 PM, and when to lay the phone down", d != null && line != null
                && line.getText().toString().equals(d.line) && d.line.startsWith("Algol, the Demon Star, dims tonight: faintest at 10:49 PM, right overhead. Lay the phone down from "),
                line == null ? "no line" : line.getText().toString());
        double alt = d == null ? 0 : algolAlt(d.minMs, LAT, LON);
        check("  Algol right overhead then by the robot's own sums", alt >= 70, String.format(Locale.US, "%.1f deg", alt));
        Window.screenOf(main, null);
        shot(main, Math.max(0, top(main, "Algol, the Demon Star, dims tonight: ") - dp(main, 420)), "11_tonight");
        Button pa = Moon.button((ViewGroup) content(main), "Plan Algol's eclipse");
        int t0 = Field.toasts().size();
        if (pa != null) Monkey.tap(pa, 0.5f, 0.5f);
        waitIdle(800);
        String said = Field.toastAfter(t0, "");
        check("\"Plan Algol's eclipse\": it says what it did, and what to do next", "Algol's eclipse planned: 2 sessions. Phone screen-down and plugged in, then arm the plan.".equals(said), String.valueOf(said));
        check("  and the night's plan opens", Integer.valueOf(1).equals(Moon.field(main, "page")), String.valueOf(Moon.field(main, "page")));
        NightPlan p = Plans.load(app);
        List<NightPlan.Item> want = d == null ? new ArrayList<NightPlan.Item>() : VariableStars.plan(d, now);
        boolean same = p != null && p.night.equals("2026-12-19") && !p.armed && p.items.size() == 2 && want.size() == 2;
        StringBuilder sb = new StringBuilder();
        long covered = 0, prevEnd = 0;
        boolean each = true;
        for (int k = 0; p != null && k < p.items.size(); k++) {
            NightPlan.Item it = p.items.get(k);
            sb.append(Tonight.clock(it.clockMs, ny)).append('-').append(Tonight.clock(it.endMs, ny)).append(' ');
            if (k < want.size()) same &= it.clockMs == want.get(k).clockMs && it.endMs == want.get(k).endMs;
            each &= it.rule == NightPlan.Rule.CLOCK && !it.trails && it.onlyIfClear && it.durationSec <= NightPlan.MAX_SESSION_SEC && it.clockMs >= prevEnd
                    && it.state == NightPlan.State.PLANNED;
            prevEnd = it.endMs;
            covered += it.endMs - it.clockMs;
        }
        check("  the eclipse's sessions added to 19 December's plan (not armed), as VariableStars.plan has them", same, sb.toString().trim());
        NightPlan.Item first = p == null || p.items.isEmpty() ? null : p.items.get(0);
        check("  deep sky, only if clear, 2 hours at most, one after the other; the minimum inside the first, 40 minutes or more either side of it", each && d != null
                && first != null && first.clockMs <= d.minMs - 40 * MIN && first.endMs >= d.minMs + 20 * MIN && p.items.get(p.items.size() - 1).endMs >= d.minMs + 40 * MIN
                && covered >= 150 * MIN, sb.toString().trim());
        check("  the plan's note: \"Algol's eclipse planned: 2 sessions, faintest at 10:49 PM\"", p != null && !p.log.isEmpty()
                && p.log.get(p.log.size() - 1).endsWith("Algol's eclipse planned: 2 sessions, faintest at 10:49 PM"), p == null || p.log.isEmpty() ? "" : p.log.get(p.log.size() - 1));
        String page = Day.texts(content(main));
        check("  the plan's page lists them", first != null && page.contains(Tonight.clock(first.clockMs, ny)) && page.contains(Tonight.clock(p.items.get(1).clockMs, ny)), "");
        Window.screenOf(main, "12_plan");
        // the button again (back on the home screen): the plan mustn't have the eclipse twice
        Moon.setField(main, "page", 0);
        Moon.call(main, "showHome", new Class<?>[0]);
        waitIdle(800);
        Day.layout(main);
        pa = Moon.button((ViewGroup) content(main), "Plan Algol's eclipse");
        t0 = Field.toasts().size();
        if (pa != null) Monkey.tap(pa, 0.5f, 0.5f);
        waitIdle(800);
        said = Field.toastAfter(t0, "");
        NightPlan p2 = Plans.load(app);
        check("tapped again: the eclipse's sessions aren't added a second time, and it says they're planned already", p2 != null && p2.items.size() == 2
                && "Algol's eclipse is in tonight's plan already".equals(said), (p2 == null ? "no plan" : p2.items.size() + " sessions") + "; it said: " + said);
        // tapped again once the window has opened (9:20 PM): the sessions it would plan now start later, over the planned ones
        DemonStarActivity.robotAheadMs = ny(2026, 12, 19, 21, 20) - System.currentTimeMillis();
        Moon.setField(main, "page", 0);
        Moon.call(main, "showHome", new Class<?>[0]);
        waitIdle(800);
        Day.layout(main);
        pa = Moon.button((ViewGroup) content(main), "Plan Algol's eclipse");
        t0 = Field.toasts().size();
        if (pa != null) Monkey.tap(pa, 0.5f, 0.5f);
        waitIdle(800);
        said = Field.toastAfter(t0, "");
        NightPlan p3 = Plans.load(app);
        List<NightPlan.Item> later = d == null ? new ArrayList<NightPlan.Item>() : VariableStars.plan(d, DemonStarActivity.now());
        StringBuilder sl = new StringBuilder();
        for (NightPlan.Item it : later) sl.append(Tonight.clock(it.clockMs, ny)).append('-').append(Tonight.clock(it.endMs, ny)).append(' ');
        check("tapped again at 9:20 PM, the window open: its later sessions would run over the planned ones, so none is added", pa != null && p3 != null
                        && p3.items.size() == 2 && !later.isEmpty() && first != null && later.get(0).clockMs > first.clockMs
                        && "Algol's eclipse is in tonight's plan already".equals(said),
                (p3 == null ? "no plan" : p3.items.size() + " sessions") + " (it would plan " + sl.toString().trim() + "); it said: " + said);
        // too late in the evening for it
        DemonStarActivity.robotAheadMs = ny(2026, 12, 19, 22, 35) - System.currentTimeMillis();
        Moon.setField(main, "page", 0);
        Moon.call(main, "showHome", new Class<?>[0]);
        waitIdle(800);
        Day.layout(main);
        pa = Moon.button((ViewGroup) content(main), "Plan Algol's eclipse");
        t0 = Field.toasts().size();
        if (pa != null) Monkey.tap(pa, 0.5f, 0.5f);
        waitIdle(800);
        said = Field.toastAfter(t0, "");
        check("at 10:35 PM, a quarter of an hour before the faintest moment: not enough of it left to plan", pa != null
                && "There's not enough of the eclipse left tonight to plan it".equals(said), pa == null ? "no button" : String.valueOf(said));
        DemonStarActivity.robotAheadMs = 0;
        mc.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Blaze Star erupting

    void nova() throws Exception {
        say("== the Blaze Star erupting");
        long q = rb.tcrbNova.get(VariableStars.T_CRB).points.get(0).ms - MIN;
        String f = develop(q, q + 30 * MIN, rb.tcrbNova);
        SkyHunt h = Hunt.load(app);
        SkyHunt.Caught k = h.caught.get("var:nova");
        String log = read(new File(new File(root, f), "log.txt"));
        check("its session catches NOVA! (a new card, +500)", k != null && k.times == 1 && log.contains("variable stars: Sky Hunt var:nova, a new card, +500"),
                k == null ? "not caught" : log.replace("\n", " | "));
        ActivityController<DemonStarActivity> c = open(new Intent(app, DemonStarActivity.class).putExtra(DemonStarActivity.EXTRA_FOLDER, f));
        DemonStarActivity a = c.get();
        VariableStars.Watch w = rb.tcrbNova.get(VariableStars.T_CRB);
        TextView tv = view(a, "NOVA! ");
        check("the screen: \"NOVA! The Blaze Star is shining at magnitude 2.6...\" in bold gold, measured within 0.3 of 2.5", w.nova && tv != null
                && tv.getText().toString().equals(w.line) && w.line.startsWith(String.format(Locale.US, "NOVA! The Blaze Star is shining at magnitude %.1f", w.v))
                && Math.abs(w.v - 2.5) <= 0.3 && tv.getCurrentTextColor() == DemonStarActivity.GOLD && tv.getTypeface() != null && tv.getTypeface().isBold(),
                tv == null ? "no line" : tv.getText().toString());
        check("  its cards: \"Sky Hunt: The Blaze Star checked · NOVA!\"", line(a, "Sky Hunt: ").equals("Sky Hunt: The Blaze Star checked · NOVA!"), line(a, "Sky Hunt: "));
        shot(a, top(a, "THE BLAZE STAR") - dp(a, 400), "13_nova");
        done(c, a);
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** The Sky Hunt opened and filled. */
    ActivityController<SkyHuntActivity> hunt(String shot) throws Exception {
        ActivityController<SkyHuntActivity> hc = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        final SkyHuntActivity hs = hc.get();
        waitFor(() -> hs.filled, 60_000);
        Day.layout(hs);
        Window.screenOf(hs, shot);
        return hc;
    }

    /** A Sky Hunt card tapped: what it opened (null for nothing). */
    Intent tapCard(SkyHuntActivity hs, String id) throws Exception {
        LinearLayout cell = hs.cells.get(id);
        Shadows.shadowOf(hs).getNextStartedActivity();
        if (cell != null) Monkey.tap(cell, 0.5f, 0.3f);
        return Shadows.shadowOf(hs).getNextStartedActivity();
    }

    static boolean ours(Intent i) {
        return i != null && i.getComponent() != null && DemonStarActivity.class.getName().equals(i.getComponent().getClassName());
    }

    /** The screen opened and waited for (what it showed at first in {@link #working}). */
    ActivityController<DemonStarActivity> open(Intent in) throws Exception {
        ActivityController<DemonStarActivity> c = Robolectric.buildActivity(DemonStarActivity.class, in).setup();
        Shadows.shadowOf(c.get()).setIsTaskRoot(false);
        final DemonStarActivity a = c.get();
        opened.add(a);
        final TextView st = (TextView) Moon.field(a, "status");
        working = st.getVisibility() == View.VISIBLE && st.getText().toString().equals("Working it out…");
        waitFor(() -> st.getVisibility() == View.GONE, 60_000);
        Day.layout(a);
        return c;
    }

    void done(ActivityController<DemonStarActivity> c, DemonStarActivity a) throws Exception {
        Button d = Moon.button((ViewGroup) content(a), "Done");
        if (d != null) Monkey.tap(d, 0.5f, 0.5f);
        check("Done closes it", d != null && a.isFinishing(), "");
        c.pause().stop().destroy();
    }

    /** Back, as Spin's: Android's own callback (the screen adds none), then the system's answer for a screen that isn't its task's first. */
    void back(ActivityController<DemonStarActivity> c, DemonStarActivity a) throws Exception {
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean androids = top != null && top.getClass().getName().startsWith("android.app.Activity$$");
        if (top != null) top.onBackInvoked();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Class<?> rf = Class.forName("android.app.Activity$RequestFinishCallback");
        java.lang.reflect.Constructor<?> k = rf.getDeclaredConstructor(java.lang.ref.WeakReference.class);
        k.setAccessible(true);
        Method finish = rf.getDeclaredMethod("requestFinish");
        finish.setAccessible(true);
        finish.invoke(k.newInstance(new java.lang.ref.WeakReference<Activity>(a)));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("Back: Android's own callback on top, and the system's answer closes the screen", androids && a.isFinishing(), String.valueOf(top));
        c.pause().stop().destroy();
    }

    static View content(Activity a) {
        return a.findViewById(android.R.id.content);
    }

    /** The words on the screen, in order (buttons left out, only what's shown). */
    static List<String> texts(Activity a) {
        List<TextView> l = new ArrayList<TextView>();
        Rainbow.collect(content(a), l);
        List<String> out = new ArrayList<String>();
        for (TextView t : l) if (t.isShown()) out.add(t.getText().toString());
        return out;
    }

    /** The {@code which}th words after the kicker {@code kicker} ("" if none). */
    static String card(Activity a, String kicker, int which) {
        List<String> l = texts(a);
        int i = l.indexOf(kicker);
        return i < 0 || i + which >= l.size() ? "" : l.get(i + which);
    }

    /** The words starting with {@code start} ("" if none). */
    static String line(Activity a, String start) {
        TextView t = view(a, start);
        return t == null ? "" : t.getText().toString();
    }

    static TextView view(Activity a, String start) {
        List<TextView> l = new ArrayList<TextView>();
        Rainbow.collect(content(a), l);
        for (TextView t : l) if (t.isShown() && t.getText().toString().startsWith(start)) return t;
        return null;
    }

    /** Where a TextView starting with {@code start} is down the page (px; 0 if none). */
    static int top(Activity a, String start) {
        View v = view(a, start);
        ScrollView sv = Moon.findScroll(content(a));
        int y = 0;
        for (; v != null && v != sv && v.getParent() instanceof View; v = (View) v.getParent()) y += v.getTop();
        return Math.max(0, y);
    }

    static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    static List<ImageView> images(Activity a) {
        List<ImageView> out = new ArrayList<ImageView>();
        for (ImageView v : Rainbow.finds(content(a), ImageView.class)) if (v.isShown()) out.add(v);
        return out;
    }

    static Bitmap bitmap(ImageView v) {
        Drawable d = v.getDrawable();
        return d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : null;
    }

    static String size(Bitmap b) {
        return b == null ? "none" : b.getWidth() + " x " + b.getHeight();
    }

    static int lit(Bitmap b) {
        int n = 0;
        for (int c : Moon.pixels(b)) if (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) > 180) n++;
        return n;
    }

    static boolean same(Bitmap a, Bitmap b) {
        return a != null && b != null && a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight() && Arrays.equals(Moon.pixels(a), Moon.pixels(b));
    }

    /** The screen as a person sees it, scrolled {@code y} down. */
    static void shot(Activity a, int y, String name) throws Exception {
        Day.layout(a);
        ScrollView sv = Moon.findScroll(content(a));
        if (sv != null) sv.scrollTo(0, y);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        Bitmap b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        content(a).draw(new Canvas(b));
        Moon.save(b, name);
        if (sv != null) sv.scrollTo(0, 0);
    }

    /** The whole scrolling page. */
    static void whole(Activity a, String name) throws Exception {
        ScrollView sv = Moon.findScroll(content(a));
        if (sv == null) return;
        View child = sv.getChildAt(0);
        int w = a.getResources().getDisplayMetrics().widthPixels;
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = Math.max(1, Math.min(12000, child.getMeasuredHeight()));
        child.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        child.draw(new Canvas(b));
        Moon.save(b, name);
        Day.layout(a);
    }

    static void waitFor(Until u, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (u.done()) return;
            Thread.sleep(20);
        }
    }

    static void waitIdle(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(50);
            ShadowLooper.idleMainLooper();
        }
    }

    static String read(File f) throws Exception {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    static List<String> errors() {
        List<String> l = new ArrayList<String>();
        for (ShadowLog.LogItem i : ShadowLog.getLogs()) {
            if (i.type >= android.util.Log.ERROR && "NightSky".equals(i.tag)) l.add(i.msg);
        }
        return l;
    }

    // ------------------------------------------------------------------------------------------------
    // the robot's own sums

    /** The used points' mean within 6 minutes of {@code ms}: how faint Algol got, by the robot. */
    static double bottom(List<VariableStars.Point> pts, long ms) {
        double s = 0;
        int n = 0;
        for (VariableStars.Point p : pts) {
            if (!p.used || Double.isNaN(p.v) || Math.abs(p.ms - ms) > 6 * MIN) continue;
            s += p.v;
            n++;
        }
        return n == 0 ? Double.NaN : s / n;
    }

    /** Algol's height (degrees) by the robot's own sums: Meeus's sidereal time and Algol's J2000 place (it has moved 0.3° since). */
    static double algolAlt(long ms, double latDeg, double lonDeg) {
        double jd = ms / 86_400_000.0 + 2440587.5, T = (jd - 2451545.0) / 36525;
        double gmst = 280.46061837 + 360.98564736629 * (jd - 2451545.0) + 0.000387933 * T * T;
        double h = Math.toRadians(gmst + lonDeg - 47.04221), dec = Math.toRadians(40.95565), lat = Math.toRadians(latDeg);
        return Math.toDegrees(Math.asin(Math.sin(lat) * Math.sin(dec) + Math.cos(lat) * Math.cos(dec) * Math.cos(h)));
    }

    /** The evening a moment belongs to (the date twelve hours earlier, in New York). */
    String evening(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(ny);
        return f.format(new Date(ms - 12 * 3600_000L));
    }

    /** A clock time ("7:43 PM") on the day of {@code near}, as a moment (Unix ms; to the minute). */
    long at(String clock, long near) throws Exception {
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US), f = new SimpleDateFormat("yyyy-MM-dd h:mm a", Locale.US);
        d.setTimeZone(ny);
        f.setTimeZone(ny);
        return f.parse(d.format(new Date(near)) + " " + clock).getTime();
    }

    long ny(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ny, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    String clock(long ms) {
        return Tonight.clock(ms, ny);
    }

    String stamp(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEE yyyy-MM-dd HH:mm zzz", Locale.US);
        f.setTimeZone(ny);
        return f.format(new Date(ms));
    }
}
