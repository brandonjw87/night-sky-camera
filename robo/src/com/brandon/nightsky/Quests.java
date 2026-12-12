package com.brandon.nightsky;

import android.app.Application;
import android.content.Intent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.SkyHunt;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Sky Quests (3.12) on the Hunt tab, the robot's clock at 10 AM on Saturday 16 January 2027 at 40° N 75° W, with a forecast of
 * 60% high cloud all day (and a cloudy evening the day before): today's ☀ quest names a high cloud and its button opens the
 * Cloud Collector; "Right now" offers Venus by day; the ☾ and the ✦ and this week's three; the family goal down for the cloudy
 * evening. The ☀'s cloud caught through the Day tools' way ({@link Hunt#catchDay}): its ✓ and its ta-da, "1 of 7" Sky
 * Stamps, the clear-sky streak; then Sam's turn: the same quests for him, his ☀ still open. The screens are drawn to PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi")
public class Quests {
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static int failed, passed;
    static Application app;
    static File out;

    interface Until {
        boolean done() throws Exception;
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        System.out.flush();
        if (ok) passed++;
        else failed++;
    }

    static void say(String s) {
        System.out.println(s);
        System.out.flush();
    }

    @Test
    public void quests() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "quests");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION);
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Prefs prefs = new Prefs(app);
        // nothing asked of the internet: the robot's own forecast, no satellites
        prefs.setForecast(false);
        prefs.setSatelliteData(false);
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 20;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        prefs.savePlace(place);
        clock(16, 10, 0);
        Hunters.begin(app, "Dad", "Sam");
        writeForecast();
        try {
            dad();
            sam();
        } finally {
            QuestBook.robotAheadMs = 0;
            Hunters.robotAheadMs = 0;
        }
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", failed, passed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** Dad's Hunt tab at 10 AM: the quests, the ☀'s button, Right now; the ☀ caught; its ✓, the stamp, the streak. */
    void dad() throws Exception {
        say("== Dad's Hunt tab, 10 AM on Saturday 16 January 2027, 60% high cloud");
        Field.app = app;
        Field.clearSounds();
        ActivityController<SkyHuntActivity> ctrl = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        final SkyHuntActivity hs = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hs.filled && hs.hunt != null && hs.col.findViewWithTag("quest:0") != null;
            }
        }, 90_000);
        SkyHunt h = Hunt.load(app, 1);
        say("  today's: " + words(h));
        LinearLayout sun = (LinearLayout) hs.col.findViewWithTag("quest:0");
        String sw = rowText(sun);
        check("today's quests: a ☀, a ☾ and a ✦ for 16 January, and this week's three", h.night.equals("2027-01-16")
                && com.brandon.nightsky.processing.Quests.today(h).size() == 3 && com.brandon.nightsky.processing.Quests.week(h).size() == 3
                && hs.col.findViewWithTag("quest:1") != null && hs.col.findViewWithTag("quest:2") != null && hs.col.findViewWithTag("quest:w2") != null, h.night);
        check("the ☀ row names a high cloud", sun != null && (sw.contains("cirrus") || sw.contains("cirrostratus") || sw.contains("cirrocumulus"))
                && sw.contains("+50") && "☀".equals(mark(sun)), sw.replace('\n', '/'));
        Button go = (Button) hs.col.findViewWithTag("quest:0:go");
        check("its button says \"Cloud Collector\"", go != null && "Cloud Collector".equals(go.getText().toString()), go == null ? "none" : go.getText().toString());
        if (go != null) {
            go.performClick();
            Intent in = Shadows.shadowOf(hs).getNextStartedActivity();
            String to = in == null || in.getComponent() == null ? "" : in.getComponent().getClassName();
            check("  and starts the Cloud Collector", to.endsWith(".CloudActivity"), to);
        }
        LinearLayout eve = (LinearLayout) hs.col.findViewWithTag("quest:1");
        check("the ☾ says from when, and has no Find by day (no Find into a daylit Sky tab)", eve != null && rowText(eve).contains(" from ")
                && "☾".equals(mark(eve)) && hs.col.findViewWithTag("quest:1:go") == null, eve == null ? "no row" : rowText(eve).replace('\n', '/'));
        TextView st = (TextView) hs.col.findViewWithTag(QuestViews.STAMPS), sk = (TextView) hs.col.findViewWithTag(QuestViews.STREAK);
        check("Sky Stamps: none yet (\"0 of 7\"); the clear-sky streak 0", st != null && st.getText().toString().equals("Sky Stamps ○○○○○○○ · 0 of 7 to a Breakthrough")
                && sk != null && sk.getText().toString().startsWith("Clear-sky streak: 0 · cloudy days don't count"), st == null ? "none" : st.getText().toString());
        LinearLayout now = (LinearLayout) hs.col.findViewWithTag(QuestViews.NOW);
        String nw = now == null ? "" : rowText(now);
        check("Right now: Venus by day, how far from the Sun and where, with \"Spot it\"", nw.startsWith("Right now: Venus, ") && nw.contains("° from the Sun, in the ")
                && "Spot it".equals(button(now)), nw);
        if (now != null && button(now) != null) {
            buttonView(now).performClick();
            Intent in = Shadows.shadowOf(hs).getNextStartedActivity();
            String to = in == null || in.getComponent() == null ? "" : in.getComponent().getClassName();
            check("  \"Spot it\" opens Venus in daylight", to.endsWith(".VenusActivity"), to);
        }
        TextView goal = (TextView) hs.col.findViewWithTag(FamilyViews.GOAL);
        View why = findText(hs.col, "cloudy evening");
        check("the family goal: 1 cloudy evening (yesterday's) takes a seventh off: \"Family goal: 0 of 9\" and why", goal != null
                && goal.getText().toString().equals("Family goal: 0 of 9 catches together") && why != null
                && ((TextView) why).getText().toString().equals("1 cloudy evening: this week's goal is down to 9"),
                (goal == null ? "no goal" : goal.getText()) + " / " + (why == null ? "no line" : ((TextView) why).getText()));
        Window.screenOf(hs, "1_quests");
        scrollTo(hs, sun);
        Window.screenOf(hs, "1b_quests_card");

        // the ☀'s cloud caught, as the Cloud Collector catches it
        SkyHunt.Mission q = com.brandon.nightsky.processing.Quests.today(h).get(0);
        SkyHunt.Outcome o = Hunt.catchDay(app, q.id, null);
        check("the cloud caught (Hunt.catchDay): the ☀ done, +50, and the day's stamp", o != null && o.lines().contains("Quest done: " + q.words)
                && o.lines().contains("Sky Stamp: 1 of 7 to a Breakthrough"), o == null ? "no catch" : o.lines().toString());
        hs.filled = false;
        hs.load();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hs.filled;
            }
        }, 60_000);
        LinearLayout sun2 = (LinearLayout) hs.col.findViewWithTag("quest:0");
        TextView st2 = (TextView) hs.col.findViewWithTag(QuestViews.STAMPS), sk2 = (TextView) hs.col.findViewWithTag(QuestViews.STREAK);
        check("the Hunt tab again: the ☀ ticked ✓ (+50 ✓), no button", sun2 != null && "✓".equals(mark(sun2)) && rowText(sun2).contains("+50 ✓")
                && hs.col.findViewWithTag("quest:0:go") == null, sun2 == null ? "no row" : mark(sun2) + " " + rowText(sun2).replace('\n', '/'));
        check("\"Sky Stamps ●○○○○○○ · 1 of 7 to a Breakthrough\"; the clear-sky streak 1", st2 != null
                && st2.getText().toString().equals("Sky Stamps ●○○○○○○ · 1 of 7 to a Breakthrough") && sk2 != null
                && sk2.getText().toString().startsWith("Clear-sky streak: 1 ·"), (st2 == null ? "" : st2.getText()) + " / " + (sk2 == null ? "" : sk2.getText()));
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                return Field.made()[Chimes.MISSION] != null;
            }
        }, 5000);
        check("its ta-da (the mission chime) played once it showed", Field.made()[Chimes.MISSION] != null, "");
        TextView goal2 = (TextView) hs.col.findViewWithTag(FamilyViews.GOAL);
        check("the family goal counts it: 1 of 9", goal2 != null && goal2.getText().toString().equals("Family goal: 1 of 9 catches together"),
                goal2 == null ? "" : goal2.getText().toString());
        scrollTo(hs, sun2);
        Window.screenOf(hs, "2_quest_done");
        ctrl.pause().stop().destroy();
    }

    /** Sam's turn: the same quests, his ☀ still open; his album untouched by Dad's catch. */
    void sam() throws Exception {
        say("== Sam's turn");
        String dadQuests = words(Hunt.load(app, 1));
        Hunters.switchTo(app, 2);
        ActivityController<SkyHuntActivity> ctrl = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        final SkyHuntActivity hs = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hs.filled && hs.col.findViewWithTag("quest:0") != null;
            }
        }, 60_000);
        SkyHunt s = Hunt.load(app, 2);
        check("Sam's quests: the same as Dad's", s.hunter == 2 && "2027-01-16".equals(s.night) && words(s).replace(" (done)", "").equals(dadQuests.replace(" (done)", "")),
                words(s));
        LinearLayout sun = (LinearLayout) hs.col.findViewWithTag("quest:0");
        Button go = (Button) hs.col.findViewWithTag("quest:0:go");
        check("Sam's ☀ still open: ☀, its button there", sun != null && "☀".equals(mark(sun)) && go != null && !s.missions.get(0).done
                && s.caught.isEmpty(), sun == null ? "no row" : mark(sun) + " " + rowText(sun).replace('\n', '/'));
        TextView st = (TextView) hs.col.findViewWithTag(QuestViews.STAMPS);
        check("  and his stamps his own: 0 of 7", st != null && st.getText().toString().contains("0 of 7"), st == null ? "" : st.getText().toString());
        scrollTo(hs, sun);
        Window.screenOf(hs, "3_sams_quests");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------

    /** The robot's clock (the quests' and the family's) at {@code h}:{@code m} Eastern on a day of January 2027. */
    static void clock(int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, 0, d, h, m, 0);
        QuestBook.robotAheadMs = c.getTimeInMillis() - System.currentTimeMillis();
        Hunters.robotAheadMs = QuestBook.robotAheadMs;
    }

    /**
     * The forecast the app keeps (Open-Meteo's answer, for the place rounded to 0.1°): 14 to 17 January, 60% high cloud and
     * nothing lower, no rain; on the 15th from 4 PM to 10 PM, 90% low cloud (a cloudy evening). No pressure levels (no halo).
     */
    static void writeForecast() throws Exception {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(2027, 0, 14, 0, 0, 0);
        long t0 = c.getTimeInMillis() / 1000;
        int n = 96;
        StringBuilder time = new StringBuilder(), all = new StringBuilder(), low = new StringBuilder(), mid = new StringBuilder(), high = new StringBuilder(),
                zero = new StringBuilder(), temp = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String sep = i == 0 ? "" : ",";
            long t = t0 + i * 3600L;
            // 4 PM to 10 PM Eastern on the 15th: 21:00 to 03:00 UTC
            boolean eve = i >= 45 && i <= 51;
            time.append(sep).append(t);
            all.append(sep).append(eve ? 90 : 60);
            low.append(sep).append(eve ? 90 : 0);
            mid.append(sep).append(0);
            high.append(sep).append(60);
            zero.append(sep).append("0.0");
            temp.append(sep).append("-4.0");
        }
        String json = "{\"latitude\":40.0,\"longitude\":-75.0,\"timezone\":\"GMT\",\"hourly\":{\"time\":[" + time + "],\"cloud_cover\":[" + all
                + "],\"cloud_cover_low\":[" + low + "],\"cloud_cover_mid\":[" + mid + "],\"cloud_cover_high\":[" + high + "],\"precipitation\":[" + zero
                + "],\"snowfall\":[" + zero + "],\"temperature_2m\":[" + temp + "]}}";
        File f = new File(app.getFilesDir(), "forecast.json");
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String words(SkyHunt h) {
        StringBuilder b = new StringBuilder();
        for (SkyHunt.Mission m : h.missions) b.append(m.words).append(m.done ? " (done)" : "").append("; ");
        return b.toString();
    }

    /** A quest row's mark (its first text) and its words (its second). */
    static String mark(LinearLayout r) {
        return r.getChildCount() > 0 && r.getChildAt(0) instanceof TextView ? ((TextView) r.getChildAt(0)).getText().toString() : "";
    }

    static String rowText(LinearLayout r) {
        for (int i = 0; i < r.getChildCount(); i++) {
            View v = r.getChildAt(i);
            if (v instanceof TextView && !(v instanceof Button) && ((TextView) v).getText().length() > 2) return ((TextView) v).getText().toString();
        }
        return "";
    }

    static Button buttonView(LinearLayout r) {
        for (int i = 0; i < r.getChildCount(); i++) if (r.getChildAt(i) instanceof Button) return (Button) r.getChildAt(i);
        return null;
    }

    static String button(LinearLayout r) {
        Button b = buttonView(r);
        return b == null ? null : b.getText().toString();
    }

    /** The first text in a view's tree holding {@code s}. */
    static View findText(View v, String s) {
        if (v instanceof TextView && !(v instanceof Button) && ((TextView) v).getText().toString().contains(s)) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = findText(g.getChildAt(i), s);
                if (f != null) return f;
            }
        }
        return null;
    }

    /** The page scrolled so a view's near the top. */
    static void scrollTo(SkyHuntActivity hs, View v) throws Exception {
        Window.screenOf(hs, null);
        if (v == null) return;
        int y = 0;
        for (View p = v; p != null && p != hs.col; p = (View) p.getParent()) y += p.getTop();
        hs.scroll.scrollTo(0, Math.max(0, y - hs.dp(120)));
        ShadowLooper.idleMainLooper();
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }
}
