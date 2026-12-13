package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.TransitFinder;
import com.brandon.nightsky.sim.DayTest;
import com.brandon.nightsky.sim.SpinTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowCameraManager;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Sun's spin (3.11) end to end, on the same simulated Pixel 10 Pro XL as {@link Day}: Galileo's sunspot experiment
 * done with the Sunshot's diary, at 40° N 75° W in New York's time, nothing asked of the internet, no camera.
 * <p>
 * An empty diary (the Sunshot's "THE SUN'S SPIN" box, its button, the screen's words for a start); a diary kept before
 * 3.11 (version 1: NOAA's places for AR 4579 across the Sun in November 2026), its turn against the robot's own sums
 * (the research note's 24.86 days against the stars, Howard, Gilman and Gilman's law at its latitude, the Earth's own
 * motion worked from the Sun's longitude and laid onto the Sun's tipped equator), Galileo's proof, when it comes back,
 * its cards and Galileo's Apprentice; the Sky Hunt's spin cards (an uncaught one opens this screen); a fortnight of
 * Sunshots from {@code sim/SpinTest} (five groups drawn on a simulated Sun, the trap whose follower dies, the -12° group
 * back from its last turn, each day's spin frame), every number on the screen against what was drawn; the movie (the
 * flip book's frames and timings, the MP4's through ffprobe, both saved with no place in them, Watch, its card); the
 * screen opened again; Back; and no camera opened or asked for by this screen, ever.
 * <p>
 * Usage: robo/run.sh Spin
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeMoonCamera.class, FakeHaloCamera.class, FakeSkyCamera.class})
public class Spin {
    static final double LAT = 40, LON = -75;
    static final long DAY = 86_400_000L;
    /** NOAA's AR 4579, 15 to 27 November 2026 at 00:00 UTC (the research note): degrees from the middle, latitude, Carrington longitude. */
    static final int[] NOAA_CMD = {-72, -58, -46, -32, -18, -4, 9, 18, 36, 49, 62, 75, 88};
    static final int[] NOAA_LAT = {15, 15, 15, 15, 16, 15, 16, 15, 15, 16, 15, 15, 15};
    static final double[] NOAA_L = {348.9, 349.7, 348.5, 349.4, 350.2, 351.0, 350.8, 346.6, 351.4, 351.3, 351.1, 350.9, 350.7};
    static int failed, checks;
    static File out;
    static Application app;
    final Field fld = new Field();
    final TimeZone ny = TimeZone.getTimeZone("America/New_York");
    long now;
    int[] opens0;
    SpinTest.Robot rb;
    Intent fromHunt;
    /** Every Sun's spin screen opened, for what they asked of Android. */
    final List<SunSpinActivity> opened = new ArrayList<SunSpinActivity>();

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        checks++;
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void spin() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "spin");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        // where you are is known; the camera is never given (this screen never asks for it)
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));
        Mp4Writer.factory = FfmpegVideo.FACTORY;
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        TimeZone.setDefault(ny);
        now = System.currentTimeMillis();
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 40;
        place.accuracyM = 8;
        place.timeMs = now - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        // a camera there to be opened, so that Robolectric would tell if anything opened one
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", Window.camera((float) Field.FOCAL_MM, 1.68f, (float) Field.SENSOR_W_MM, (float) Field.SENSOR_H_MM, 10f,
                Field.SENSOR_W, Field.SENSOR_H));
        // nothing asked of the internet: today's NOAA report as if fetched a minute ago, no planes, the stations' crossings worked out
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        app.getSharedPreferences(SolarReport.PREFS, Context.MODE_PRIVATE).edit().putString("text", DayTest.srsFor(now, c.getTimeInMillis()))
                .putLong("at", now - 60_000L).commit();
        PlaneData.fakeRoutes = "[]";
        PlaneData.fakePlanes = "{\"ac\":[],\"msg\":\"No error\",\"now\":" + now + ",\"total\":0}";
        Day dd = new Day();
        dd.place = place;
        dd.sunTransits(new ArrayList<TransitFinder.Transit>());
        ShadowLog.clear();
        opens0 = opens();
        say(String.format(Locale.US, "now %s", stamp(now)));

        ActivityInfo ai = app.getPackageManager().getActivityInfo(new ComponentName(app, SunSpinActivity.class), 0);
        check("held upright: the screen doesn't turn (portrait in the manifest)", ai.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "");
        empty();
        oldDiary();
        hunt();
        fortnight();
        movie();
        again();
        noCamera();

        say(String.format(Locale.US, "==== %d problems (%d checks, %.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // an empty diary

    void empty() throws Exception {
        say("== an empty diary");
        new Prefs(app).setSunDiary("");
        String[] box = new String[1];
        Intent in = sunshot(box, "0_sunshot_box_empty");
        check("the Sunshot's box: two clear days three or more apart", box[0].equals("Shoot the Sun on two clear days three or more days apart, and your "
                + "diary will time its turn from how far the spots have moved, as Galileo did in 1612."), box[0]);
        int t0 = Field.toasts().size();
        ActivityController<SunSpinActivity> ctrl = open(in);
        SunSpinActivity a = ctrl.get();
        String all = Day.texts(content(a));
        check("THE SUN'S SPIN: Galileo's experiment of 1612 from your own Sunshots", all.contains("THE SUN'S SPIN")
                && all.contains("Galileo's experiment of 1612, from your own Sunshots: follow the spots across the Sun and time its turn."), "");
        check("how fast it turns: no groups yet, and how to start", all.contains("Your diary has no groups on the Sun's map yet. Shoot the Sun on two clear "
                + "days three or more days apart, and the diary will time its turn from how far the spots have moved."), "");
        check("the disk: where the groups will be drawn", all.contains("Your groups will be drawn here, each day's place joined to the next, as Galileo "
                + "drew them in 1612."), "");
        check("Galileo's proof, the race and Carrington's curve say how to earn them", all.contains("Were the spots on the Sun, or little moons circling "
                + "close to it?") && all.contains("The Sun isn't solid. Measure two groups well (each to 1.5%), 12° or more of latitude apart")
                && all.contains("With eight or more groups measured you can draw Carrington's curve"), "");
        check("what to shoot next: two clear days", all.contains("Shoot the Sun on two clear days three or more days apart, and your diary will measure "
                + "how fast it turns, as Galileo did in 1612."), "");
        check("the movie: what a spin frame is, \"Make the movie\" off, nothing playing", movieText(a).equals("Each Sunshot from now on keeps a spin frame: "
                + "the Sun turned north up and made the same size every day. Two or more make a movie of the Sun turning; five or more over a week earn "
                + "its card.") && !make(a).isEnabled() && movieView(a).getVisibility() == View.GONE, movieText(a));
        safety(all);
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        check("no cards for an empty diary, no banner", spinCards(Hunt.load(app)).isEmpty() && Field.toastWith(t0, "Sky Hunt") == null, "");
        Window.screenOf(a, "1_empty");
        done(ctrl, a);
    }

    // ------------------------------------------------------------------------------------------------
    // a diary kept before 3.11

    void oldDiary() throws Exception {
        say("== a diary kept before 3.11 (version 1): AR 4579 across the Sun, 15 to 27 November 2026");
        new Prefs(app).setSunDiary(SpinTest.ar4579Diary());
        // the robot's sums from NOAA's places: the days used (70° out or more left out, the 21 November glitch 4° off its neighbours)
        double[] Ls = NOAA_L.clone();
        Arrays.sort(Ls);
        double mid = Ls[Ls.length / 2], latSum = 0, tSum = 0;
        int used = 0, firstUsed = -1, lastUsed = -1;
        for (int k = 0; k < 13; k++) {
            double mu = Math.cos(Math.toRadians(NOAA_LAT[k])) * Math.cos(Math.toRadians(NOAA_CMD[k]));
            if (mu < 0.34 || Math.abs(NOAA_L[k] - mid) > 3) continue;
            used++;
            latSum += NOAA_LAT[k];
            tSum += noaaMs(k);
            if (firstUsed < 0) firstUsed = k;
            lastUsed = k;
        }
        long midMs = Math.round(tSum / used);
        double lat = latSum / used, earth = earthRate(midMs), textbook = 360 / (law(lat) - earth);
        // the research note: 24.86 ± 0.11 days against the stars
        double noteSyn = 360 / (360 / 24.86 - earth);
        say(String.format(Locale.US, "  the robot: %d days used over %d, latitude %.2f, the Earth %.4f° a day, the textbook %.3f days, the note's %.2f as seen",
                used, lastUsed - firstUsed, lat, earth, textbook, noteSyn));
        String[] box = new String[1];
        Intent in = sunshot(box, "2_sunshot_box_old");
        double[] b = Rainbow.nums(box[0], "^AR 4579 says the Sun turns once in ([0-9.]+) days as we see it \\(the textbook says ([0-9.]+)\\): ([0-9.]+)% off\\. "
                + "Galileo got about a month\\.$");
        check("the Sunshot's box: AR 4579's turn within 0.2 days of the research note's, the textbook's within 0.04 of the robot's, the % between them",
                Math.abs(b[0] - noteSyn) <= 0.2 && Math.abs(b[1] - textbook) <= 0.04 && Math.abs(b[2] - 100 * Math.abs(b[0] / b[1] - 1)) <= 0.3, box[0]);
        int t0 = Field.toasts().size();
        ActivityController<SunSpinActivity> ctrl = open(in);
        SunSpinActivity a = ctrl.get();
        String turn = turnText(a);
        say("  " + turn.replace("\n", " / "));
        Matcher m = Pattern.compile("^AR 4579 crossed (\\d+)° of the Sun in (\\d+) days, so the Sun turns once in about (\\d+) days as we see it\\. Measured day by "
                + "day: ([0-9.]+) days \\(([0-9.]+) days really: the Earth moves on round the Sun meanwhile, so the Sun turns a bit further to face us again\\)\\. "
                + "The textbook says ([0-9.]+)\\. You're ([0-9.]+)% off!? Galileo got about a month\\.").matcher(turn);
        boolean found = m.find();
        check("Galileo's way first: crossed 160° in 12 days (NOAA's E72 to W88), so about 27 days", found && m.group(1).equals("160") && m.group(2).equals("12")
                && m.group(3).equals(String.valueOf(Math.round(360 * 12 / 160.0))), "");
        if (found) {
            double x = Double.parseDouble(m.group(4)), y = Double.parseDouble(m.group(5)), z = Double.parseDouble(m.group(6)), p = Double.parseDouble(m.group(7));
            check("  measured day by day as the box says; against the stars within 0.1 of the robot's sum from it, within 0.15 of the note's 24.86",
                    x == b[0] && Math.abs(y - 360 / (360 / x + earth)) <= 0.1 && Math.abs(y - 24.86) <= 0.15, String.format(Locale.US, "%.1f, %.1f", x, y));
            check("  the textbook's as the box's, the % off between them, \"!\" within 2%", z == b[1] && Math.abs(p - 100 * Math.abs(x / z - 1)) <= 0.3 && p <= 2
                    && turn.contains("% off! Galileo"), "");
        }
        double[] sure = Rainbow.nums(turn, "Give or take ([0-9.]+) of a day: (\\d+) sightings over (\\d+) days\\.$");
        check("how sure: " + used + " sightings over " + (lastUsed - firstUsed) + " days (the robot's count of NOAA's days), give or take under 1%",
                sure[1] == used && sure[2] == lastUsed - firstUsed && sure[0] <= 0.01 * b[0] + 0.05, String.valueOf(sure[1]));
        String gal = galileoText(a);
        double[] h = Rainbow.nums(gal, "Its height above the Sun came out (-?\\d+)% of the radius, give or take (\\d+)%");
        check("Galileo's proof from NOAA's W62 and the days near the middle: its height 0 within the error, so on the Sun", gal.startsWith("Galileo's proof: AR "
                + "4579 slowed and squeezed as it neared the edge") && Math.abs(h[0]) <= 2 * h[1] + 1 && h[0] + 3 * h[1] < 10 && gal.endsWith("So it's on the Sun."),
                gal);
        String next = nextText(a);
        long due = noaaMs(12) + Math.round((360 - 80 - NOAA_CMD[12]) / (360 / b[0]) * DAY);
        String gone = "Your groups have gone round the far side. Shoot today's: new ones come round the left-hand edge every few days.";
        Matcher bm = Pattern.compile(" AR 4579 should come back round the left-hand \\(east\\) edge about (\\w+ \\d+): catch it to show the Sun goes all the way "
                + "round\\.$").matcher(next);
        boolean back = bm.find(), dateOk = back && near(bm.group(1), due, 1);
        boolean nextOk = next.startsWith(gone) && (now < due - DAY ? dateOk : now > due + DAY ? next.equals(gone) : next.equals(gone) || dateOk);
        check("what next: gone round the far side; back round the east edge about " + day(due) + " (the robot's reckoning, ± a day)", nextOk, next);
        check("no movie: the old diary kept no spin frames", movieText(a).startsWith("Each Sunshot from now on keeps a spin frame") && !make(a).isEnabled(), "");
        // the cards: the turn, to 5% and 2%, across the whole Sun, Galileo's proof; Galileo's Apprentice
        String[] want = {"day:spin", "day:spin5", "day:spin2", "day:crossing", "day:galileo"};
        fld.waitFor(() -> Hunt.load(app).has("day:galileo") && Field.toastWith(t0, "Sky Hunt:") != null, 30_000);
        SkyHunt hunt = Hunt.load(app);
        String toast = Field.toastWith(t0, "Sky Hunt:");
        SkyHunt.Deck deck = Hunt.deck(app);
        boolean words = toast != null && toast.contains("Badge: Galileo's Apprentice");
        for (String id : want) words &= toast != null && toast.contains("New card: " + deck.get(id).title());
        check("its cards caught as the screen opens: " + Arrays.toString(want) + ", and Galileo's Apprentice, in the banner", hasAll(hunt, want)
                && spinCards(hunt).size() == want.length && hunt.badges.containsKey("galileo") && words, String.valueOf(toast));
        checkPoints(hunt, "  ");
        boolean noSnap = true;
        for (String id : want) noSnap &= hunt.caught.get(id).snap.isEmpty();
        check("  no snapshots: no spin frame to take one from", noSnap, "");
        Day.whole(a, "3_old_diary");
        done(ctrl, a);
    }

    /** NOAA's day {@code k} (00:00 UTC, 15 November 2026 on). */
    static long noaaMs(int k) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(2026, Calendar.NOVEMBER, 15 + k, 0, 0, 0);
        return c.getTimeInMillis();
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky Hunt

    void hunt() throws Exception {
        say("== the Sky Hunt's spin cards");
        ActivityController<SkyHuntActivity> hc = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        final SkyHuntActivity hs = hc.get();
        fld.waitFor(() -> hs.filled, 60_000);
        Day.layout(hs);
        SkyHunt h = Hunt.load(app);
        String today = new SimpleDateFormat("d MMM", Locale.US).format(new Date());
        boolean cells = true;
        StringBuilder sb = new StringBuilder();
        for (String[] sc : SkyHunt.SPIN_CARDS) {
            TextView w = hs.cellWords.get(sc[0]);
            String t = w == null ? "(none)" : w.getText().toString();
            cells &= w != null && (h.has(sc[0]) == t.startsWith("Caught " + today));
            sb.append(sc[0]).append(": ").append(t).append("; ");
        }
        check("the nine spin cards there: the caught ones \"Caught " + today + "\", the others still out there", cells, sb.toString());
        LinearLayout race = hs.cells.get("day:race");
        if (race != null) Monkey.tap(race, 0.5f, 0.3f);
        Intent i = Shadows.shadowOf(hs).getNextStartedActivity();
        check("an uncaught one (The equator wins) opens the Sun's spin", i != null && i.getComponent() != null
                && SunSpinActivity.class.getName().equals(i.getComponent().getClassName()), i == null ? "nothing" : String.valueOf(i.getComponent()));
        fromHunt = i;
        LinearLayout spin = hs.cells.get("day:spin");
        if (spin != null) Monkey.tap(spin, 0.5f, 0.3f);
        check("a caught one (The Sun's turn) shows its story there instead", hs.detail != null && Shadows.shadowOf(hs).getNextStartedActivity() == null, "");
        Window.screenOf(hs, "4_hunt_card");
        hs.closeDetail();
        hc.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // a fortnight of Sunshots

    void fortnight() throws Exception {
        say("== a fortnight of Sunshots (sim/SpinTest's five groups, day 0 ten days back)");
        rb = SpinTest.robotFortnight(now);
        new Prefs(app).setSunDiary(rb.diary);
        File dir = new File(app.getFilesDir(), SunSpinActivity.DIR);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        for (java.util.Map.Entry<String, int[]> e : rb.frames.entrySet()) {
            Bitmap bm = Bitmap.createBitmap(e.getValue(), SunSpinActivity.SIDE, SunSpinActivity.SIDE, Bitmap.Config.ARGB_8888);
            FileOutputStream os = new FileOutputStream(new File(dir, e.getKey()));
            try {
                bm.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, os);
            } finally {
                os.close();
            }
        }
        List<String> names = rb.names();
        say("  " + rb.spinDays.size() + " days with a spin frame; the groups " + names);
        String best = null;
        for (String n : names) if (rb.wellSeen(n) && (best == null || Math.abs(rb.lat(n)) < Math.abs(rb.lat(best)))) best = n;
        String[] box = new String[1];
        sunshot(box, "5_sunshot_box_fortnight");
        double[] b = Rainbow.nums(box[0], "^(?:AR \\d{4}) says the Sun turns once in ([0-9.]+) days as we see it \\(the textbook says ([0-9.]+)\\): ([0-9.]+)% off\\.");
        String bn = box[0].length() > 7 ? box[0].substring(0, 7) : "";
        check("the Sunshot's box: a well-seen group's turn within 2% of the drawn one's", rb.wellSeen(bn) && Math.abs(b[0] / rb.trueSyn(bn) - 1) <= 0.02,
                box[0] + String.format(Locale.US, " (drawn: %.2f)", rb.trueSyn(bn)));
        int t0 = Field.toasts().size();
        // the second way in: the Sky Hunt's card
        ActivityController<SunSpinActivity> ctrl = open(fromHunt != null ? fromHunt : new Intent(app, SunSpinActivity.class));
        SunSpinActivity a = ctrl.get();
        String turn = turnText(a);
        say("  " + turn.replace("\n", " / "));
        Matcher m = Pattern.compile("^(AR \\d{4}) crossed (\\d+)° of the Sun in ([0-9.]+) days?, so the Sun turns once in about (\\d+) days as we see it\\. Measured "
                + "day by day: ([0-9.]+) days \\(([0-9.]+) days really: the Earth moves on round the Sun meanwhile, so the Sun turns a bit further to face us "
                + "again\\)\\. The textbook says ([0-9.]+)\\. You're ([0-9.]+)% off(!|: close!) Galileo got about a month\\.").matcher(turn);
        boolean found = m.find();
        String n = found ? m.group(1) : "";
        check("how fast it turns: the box's group, measured on " + (rb.wellSeen(n) ? "" : "NOT ") + "4 days or more over 6", found && n.equals(bn) && rb.wellSeen(n), "");
        if (found) {
            long f = rb.first(n), l = rb.last(n);
            double[] wf = rb.where(n, f), wl = rb.where(n, l);
            double days = (l - f) / (double) DAY, crossed = wl[1] - wf[1];
            double d = Double.parseDouble(m.group(2)), dd = Double.parseDouble(m.group(3)), about = Double.parseDouble(m.group(4));
            double x = Double.parseDouble(m.group(5)), y = Double.parseDouble(m.group(6)), z = Double.parseDouble(m.group(7)), p = Double.parseDouble(m.group(8));
            double wantDays = Math.abs(days - Math.rint(days)) < 0.15 ? Math.rint(days) : Math.round(days * 10) / 10.0;
            check(String.format(Locale.US, "  Galileo's way: %s crossed within 3° of where it truly went (%.1f°), in %s days, about %.0f days a turn", n, crossed,
                    fmt(wantDays), 360 * days / crossed), Math.abs(d - crossed) <= 3 && dd == wantDays && Math.abs(about - 360 * days / crossed) <= 1, "");
            double e = earthRate(rb.meanMs(n)), z0 = 360 / (law(rb.meanLat(n)) - e);
            check(String.format(Locale.US, "  measured %.1f days as seen, %.1f against the stars: each within 2%% of the drawn group's (%.2f, %.2f), one from the other "
                    + "by the Earth's %.4f° a day", x, y, rb.trueSyn(n), rb.trueSid(n), e), Math.abs(x / rb.trueSyn(n) - 1) <= 0.02 && Math.abs(y / rb.trueSid(n) - 1) <= 0.02
                    && Math.abs(y - 360 / (360 / x + e)) <= 0.1, "");
            check(String.format(Locale.US, "  the textbook's within 0.06 of the robot's (%.3f at the drawn %.1f°), the %% off between them", z0, rb.meanLat(n)),
                    Math.abs(z - z0) <= 0.06 && Math.abs(p - 100 * Math.abs(x / z - 1)) <= 0.3 && (p <= 2) == m.group(9).equals("!"), "");
        }
        // the other groups, a line each
        String others = othersText(a);
        say("  " + others.replace("\n", " / "));
        boolean lines = true;
        int nl = 0;
        StringBuilder why = new StringBuilder();
        for (String line : others.split("\n")) {
            Matcher o = Pattern.compile("^(AR \\d{4}|Group [A-Z]), (?:(\\d+)° (north|south)|on the equator): a turn in ([0-9.]+) days as we see it, ([0-9.]+)% off the textbook"
                    + "( \\(it changed shape as it went\\))?\\.$").matcher(line);
            // a group seen once (a new one at the edge on the last day): its latitude, and no turn yet
            Matcher once = Pattern.compile("^(AR \\d{4}|Group [A-Z]), (?:(\\d+)° (north|south)|on the equator): seen on (?:one day|\\d+ days); catch it again a few days "
                    + "later to time it\\.$").matcher(line);
            if (!o.find()) {
                if (once.find()) {
                    nl++;
                    String g = once.group(1);
                    double latW = once.group(2) == null ? 0 : Double.parseDouble(once.group(2));
                    boolean ok = Math.abs(latW - Math.abs(rb.meanLat(g))) <= 1.5 && (once.group(3) == null || once.group(3).equals("north") == rb.lat(g) > 0);
                    if (!ok) why.append(String.format(Locale.US, "%s: drawn %s; ", line, rb.groupName(g)));
                    lines &= ok;
                    continue;
                }
                lines = false;
                why.append("unread: ").append(line).append("; ");
                continue;
            }
            nl++;
            String g = o.group(1);
            double latW = o.group(2) == null ? 0 : Double.parseDouble(o.group(2)), t = Double.parseDouble(o.group(4));
            boolean ok = Math.abs(latW - Math.abs(rb.meanLat(g))) <= 1.5 && (o.group(3) == null || o.group(3).equals("north") == rb.lat(g) > 0)
                    && (o.group(6) != null) == rb.groupName(g).contains("trap") && (!rb.wellSeen(g) || Math.abs(t / rb.trueSyn(g) - 1) <= 0.02);
            if (!ok) why.append(String.format(Locale.US, "%s: drawn %s, %.2f days; ", line, rb.groupName(g), rb.trueSyn(g)));
            lines &= ok;
        }
        check("the other groups, a line each: their latitudes as drawn, the well-seen ones' turns within 2% of the drawn, the trap \"changed shape\"",
                lines && nl == names.size() - 1, nl + " lines; " + why);
        // Galileo's proof. 3.12: from January the Sun's north pole tips away from us, and the fortnight's far sightings
        // near 66° out can lose a spot past the 70° the spots are looked for in; the app rightly leaves those out, and on
        // some dates (28 of 200 from 1 November) the height left isn't sure enough to rule out a tenth of the radius. Then
        // the app says so ("not sure enough yet") and that is what's checked; either way the words carry the sums' own
        // numbers (3.11 compared their rounded "give or take 4%" with the 10%, which failed 26 sure proofs).
        String gal = galileoText(a);
        com.brandon.nightsky.processing.SunSpin.Track gt = rb.report.galileo;
        com.brandon.nightsky.processing.SunSpin.Height gh = gt == null ? null : gt.height;
        boolean proof = gh != null && gh.proves();
        Matcher gm = Pattern.compile(proof ? "^Galileo's proof: (AR \\d{4}) slowed and squeezed as it neared the edge.*Its height above the Sun came out (-?\\d+)% "
                + "of the radius, give or take (\\d+)%.*So it's on the Sun\\.$" : "^(AR \\d{4})'s height above the Sun: (-?\\d+)% of the radius, give or take "
                + "(\\d+)%: not sure enough yet to rule out Galileo's twentieth of the width\\. Catch it again near the edge\\.$").matcher(gal);
        boolean gok = gh != null && gm.find() && gm.group(1).equals(gt.name()) && Math.abs(Double.parseDouble(gm.group(2)) - 100 * gh.h) <= 0.5001
                && Math.abs(Double.parseDouble(gm.group(3)) - 100 * gh.sh) <= 0.5001;
        String gn = gt == null ? "" : gt.name();
        double far = gt == null ? 0 : Math.max(Math.abs(rb.where(gn, rb.first(gn))[1]), Math.abs(rb.where(gn, rb.last(gn))[1]));
        if (gh != null) {
            check((proof ? "Galileo's proof" : "Galileo's proof not sure enough yet, and said so") + ": a group truly seen 60° or more out ("
                    + String.format(Locale.US, "%.0f°", far) + "), its height 0 within the error", gok && far >= 60 && Math.abs(gh.h) <= 2 * gh.sh + 0.01, gal);
        } else {
            // none to be had (6 of 200 dates, March and April): no group seen on 4 days or more with 2 of them 35° or less out
            // and 1 still whole (none of its spots past the 70°) 60° or more out
            boolean could = false;
            for (com.brandon.nightsky.processing.SunSpin.Track k : rb.report.tracks) {
                int use = 0, in = 0, out = 0;
                for (com.brandon.nightsky.processing.SunSpin.Sighting x : k.seen) {
                    if (!x.usable || x.young || x.cut || x.clipped) continue;
                    use++;
                    if (Math.abs(x.cmd) <= 35) in++;
                    if (Math.abs(x.cmd) >= 60) out++;
                }
                could |= use >= 4 && in >= 2 && out >= 1;
            }
            check("Galileo's proof not to be had this fortnight (no group seen whole 60° or more out on top of 4 days' sightings), and the card says what "
                    + "it would be", !could && gal.startsWith("Were the spots on the Sun, or little moons circling close to it?"), gal);
        }
        check("  its speeds drawn: on the Sun and floating above it", (Rainbow.find(content(a), SunSpinActivity.SpeedChart.class) != null) == (gh != null), "");
        // the equator's race
        String race = raceText(a);
        Matcher rm = Pattern.compile("^The equator wins! (AR \\d{4}) at (\\d+)° (north|south) turns once in ([0-9.]+) days; (AR \\d{4}) at (\\d+)° (north|south) takes "
                + "([0-9.]+)\\. The Sun isn't solid: near its equator it turns faster, gaining about (\\d+)° on (\\d+)° (north|south) every turn\\.").matcher(race);
        boolean rok = rm.find();
        if (rok) {
            String lo = rm.group(1), hi = rm.group(5);
            double A = Double.parseDouble(rm.group(4)), B = Double.parseDouble(rm.group(8)), gain = Double.parseDouble(rm.group(9));
            check(String.format(Locale.US, "the equator's race: %s (drawn at %.0f°) beats %s (drawn at %.0f°), each turn within 2%% of the drawn (%.2f, %.2f), the gain "
                    + "from them", lo, rb.lat(lo), hi, rb.lat(hi), rb.trueSid(lo), rb.trueSid(hi)), Math.abs(rb.lat(lo)) + 12 <= Math.abs(rb.lat(hi)) && A < B
                    && Math.abs(A / rb.trueSid(lo) - 1) <= 0.02 && Math.abs(B / rb.trueSid(hi) - 1) <= 0.02 && Math.abs(gain - 360 * (1 - A / B)) <= 1.5
                    && Math.abs(Double.parseDouble(rm.group(2)) - Math.abs(rb.meanLat(lo))) <= 1.5 && Math.abs(Double.parseDouble(rm.group(6)) - Math.abs(rb.meanLat(hi))) <= 1.5, race);
        } else if (rb.report.race == null) {
            // 3.12: on 2 of 200 start dates no two groups 12° apart are both measured to 1.5%: the card says how to race them
            check("the equator's race not run yet (no two groups 12° apart both measured to 1.5%), and the card says how", race.startsWith("The Sun isn't "
                    + "solid. Measure two groups well (each to 1.5%), 12° or more of latitude apart, and see which turns faster"), race);
        } else {
            check("the equator's race won", false, race);
        }
        double[] cv = Rainbow.nums(race, "Your (\\d+) groups: ([0-9.]+) ([+-][0-9.]+) sin² latitude degrees a day \\(give or take ([0-9.]+)\\)\\. Mount Wilson's 62 years of "
                + "spots say 14\\.52 - 2\\.84 sin²\\.");
        check("Carrington's curve from fewer than eight groups: near the law, not yet his card", cv[0] < com.brandon.nightsky.processing.SunSpin.CURVE_TRACKS && Math.abs(cv[1] - 14.522) <= 0.5
                && Math.abs(cv[2] + 2.84) <= 2 * cv[3] + 0.5, race.substring(race.indexOf("Your ") < 0 ? 0 : race.indexOf("Your ")));
        // what to shoot next, against when each group truly leaves the Sun's face
        String next = nextText(a);
        String gone = "Your groups have gone round the far side. Shoot today's: new ones come round the left-hand edge every few days.";
        List<String> sure = new ArrayList<String>(), maybe = new ArrayList<String>();
        for (String g : names) {
            if (now - rb.last(g) > 6 * DAY) continue;
            long end = rb.leaves(g, rb.last(g));
            if (end == 0 || end > now + Math.round(0.9 * DAY)) sure.add(g);
            else if (end > now + Math.round(0.3 * DAY)) maybe.add(g);
        }
        Matcher nm = Pattern.compile("(AR \\d{4}) is on the Sun's face until about (\\w+)\\.").matcher(next);
        boolean picked = nm.find(), pickOk = picked && (sure.contains(nm.group(1)) || maybe.contains(nm.group(1)))
                && weekdayNear(nm.group(2), rb.leaves(nm.group(1), rb.last(nm.group(1))));
        boolean nextOk = !sure.isEmpty() ? pickOk : maybe.isEmpty() ? next.equals(gone) : next.equals(gone) || pickOk;
        check("what next, against when the groups truly leave the face (on it tomorrow: " + sure + ", maybe: " + maybe + ")", nextOk, next);
        // the disk: the newest spin frame, the last month's groups each in its colour
        SunSpinActivity.SpinDisk disk = Rainbow.find(content(a), SunSpinActivity.SpinDisk.class);
        int month = 0;
        long newest = 0;
        for (String g : names) newest = Math.max(newest, rb.last(g));
        for (String g : names) if (newest - rb.last(g) <= 30 * DAY) month++;
        int[] px = disk == null ? new int[0] : drawn(disk);
        int gold = 0;
        for (int c : px) if (((c >> 16) & 255) > 150 && ((c >> 16) & 255) - (c & 255) > 80) gold++;
        int colours = 0;
        for (int k = 0; k < Math.min(month, SunSpinActivity.COLOURS.length); k++) if (count(px, SunSpinActivity.COLOURS[k]) >= 15) colours++;
        check("the disk: the newest spin frame, and the last month's " + month + " groups drawn, each in its own colour", disk != null && gold > px.length / 5
                && colours == month, colours + " colours, " + gold + " gold px");
        safety(Day.texts(content(a)));
        // the cards: back from the far side and the equator wins are new; not Carrington's (five groups), not the movie's yet
        boolean raced = rb.report.race != null; // 3.12: not on every date (above)
        fld.waitFor(() -> Hunt.load(app).has(raced ? "day:race" : "day:return") && Field.toastWith(t0, "Sky Hunt:") != null, 30_000);
        SkyHunt hunt = Hunt.load(app);
        String toast = Field.toastWith(t0, "Sky Hunt:");
        check("the fortnight's cards: back from the far side (the -12° group's last turn) and the equator wins (when it's run), new; the others kept",
                hunt.has("day:return") && hunt.has("day:race") == raced && toast != null && toast.contains("New card: Back from the far side")
                        && toast.contains("New card: The equator wins") == raced && !toast.contains("New card: The Sun's turn") && returned(), String.valueOf(toast));
        check("  not Carrington's curve (eight groups needed) nor the movie's (no movie yet)", !hunt.has("day:carrington") && !hunt.has("day:spinmovie"), "");
        checkPoints(hunt, "  ");
        boolean snaps = true;
        for (String id : spinCards(hunt)) {
            SkyHunt.Caught k = hunt.caught.get(id);
            File sf = k.snap.isEmpty() ? null : Hunt.snapFile(app, k.snap);
            Bitmap sb = sf != null && sf.exists() ? BitmapFactory.decodeFile(sf.getPath()) : null;
            snaps &= sb != null && sb.getWidth() == Hunt.SNAP && sb.getHeight() == Hunt.SNAP;
        }
        check("  each spin card's snapshot now the newest spin frame, " + Hunt.SNAP + " px square (the old diary's had none)", snaps, "");
        Day.whole(a, "6_fortnight");
        lastCtrl = ctrl;
        last = a;
    }

    ActivityController<SunSpinActivity> lastCtrl;
    SunSpinActivity last;

    /** Whether the -12° group's track now is back from its track a turn before (the same drawn group). */
    boolean returned() {
        String now1 = null, before = null;
        for (String g : rb.names()) {
            if (!rb.groupName(g).equals("-12°")) continue;
            if (rb.last(g) < rb.t0 - 10 * DAY) before = g;
            else now1 = g;
        }
        return now1 != null && before != null && !now1.equals(before);
    }

    // ------------------------------------------------------------------------------------------------
    // the movie

    void movie() throws Exception {
        say("== the movie");
        SunSpinActivity a = last;
        int n = rb.spinDays.size();
        double span = (rb.spinDays.get(n - 1) - rb.spinDays.get(0)) / (double) DAY;
        String before = movieText(a);
        check(String.format(Locale.US, "before: %d Sunshots with a spin frame over %.0f days, enough for the card (five or more over a week)", n, span),
                before.startsWith(String.format(Locale.US, "%d Sunshots have a spin frame, over %.0f days. The movie plays them as a flip book", n, span))
                        && !before.contains("Five or more over a week earn its card") && make(a).isEnabled(), before);
        int rows = FakeMediaStore.rows.size(), t0 = Field.toasts().size();
        long tapped = System.currentTimeMillis();
        Monkey.tap(make(a), 0.5f, 0.5f);
        check("Make the movie: the bar, the button off while it's made", ((View) Moon.field(a, "movieBar")).getVisibility() == View.VISIBLE && !make(a).isEnabled(), "");
        fld.waitFor(() -> Moon.field(last, "job") == null, 240_000);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        String after = movieText(a);
        check("made: saved, both, in Pictures/NightSky; \"Make it again\"; Watch shown", after.equals("Saved in Pictures/NightSky: the flip book (an animated WebP) and "
                + "the smooth movie (an MP4).") && make(a).getText().toString().equals("Make it again") && make(a).isEnabled()
                && ((View) Moon.field(a, "watch")).getVisibility() == View.VISIBLE, after);
        List<Long> fresh = Rainbow.newRows(rows);
        ContentValues webp = null, mp4 = null;
        long webpId = -1, mp4Id = -1;
        for (Long id : fresh) {
            ContentValues v = FakeMediaStore.rows.get(id);
            String name = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            if (name.endsWith("_flipbook.webp")) {
                webp = v;
                webpId = id;
            } else if (name.endsWith(".mp4")) {
                mp4 = v;
                mp4Id = id;
            }
        }
        boolean named = webp != null && mp4 != null && fresh.size() == 2 && "image/webp".equals(webp.getAsString(MediaStore.MediaColumns.MIME_TYPE))
                && "video/mp4".equals(mp4.getAsString(MediaStore.MediaColumns.MIME_TYPE));
        long stampMs = -1;
        if (named) {
            String s = mp4.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            stampMs = parse("'SunSpin_'yyyyMMdd_HHmmss'.mp4'", s);
            named = webp.getAsString(MediaStore.MediaColumns.DISPLAY_NAME).equals(s.replace(".mp4", "_flipbook.webp"));
        }
        boolean place = webp != null && mp4 != null && !webp.containsKey("latitude") && !mp4.containsKey("latitude") && !webp.containsKey("longitude")
                && !mp4.containsKey("longitude");
        check("two saved: SunSpin_<when>_flipbook.webp (image/webp) and SunSpin_<when>.mp4 (video/mp4), stamped when made, no place in them",
                named && Math.abs(stampMs - tapped) < 300_000 && place, fresh.size() + " rows");
        // the flip book: each day half a second, faded into in three steps
        File wf = webp == null ? null : FakeMediaStore.file(Uri.parse("content://media/external/images/media/" + webpId));
        byte[] wb = wf != null && wf.exists() ? Files.readAllBytes(wf.toPath()) : new byte[0];
        File kept = new File(new File(app.getFilesDir(), SunSpinActivity.DIR), SunSpinActivity.MOVIE);
        int[] an = anim(wb);
        int wantFrames = n + com.brandon.nightsky.processing.SunSpinMovie.FADE_STEPS * (n - 1);
        check(String.format(Locale.US, "the flip book: %d frames (a day each, three fading into each), %d ms in all (half a second a day), %d x %d, kept for the screen",
                wantFrames, 500 * n, SunSpinActivity.SIDE, SunSpinActivity.MOVIE_H), an[0] == wantFrames && an[1] == 500 * n && an[2] == SunSpinActivity.SIDE
                && an[3] == SunSpinActivity.MOVIE_H && kept.isFile() && Arrays.equals(Files.readAllBytes(kept.toPath()), wb), Arrays.toString(an));
        // the smooth movie: six frames a day between the photos, the last held half a second, twelve a second
        int smooth = 0;
        for (int i = 0; i + 1 < n; i++) smooth += Math.max(1, (int) Math.round((rb.spinDays.get(i + 1) - rb.spinDays.get(i)) / (double) DAY * 6));
        smooth += 6;
        File mf = mp4 == null ? null : FakeMediaStore.file(Uri.parse("content://media/external/video/media/" + mp4Id));
        String probe = mf != null && mf.exists() ? ffprobe(mf) : "";
        check(String.format(Locale.US, "the MP4 (ffprobe): %d frames (six a day between the photos, the last held), %d x %d at 12 a second", smooth,
                SunSpinActivity.SIDE, SunSpinActivity.MOVIE_H), probe.equals(SunSpinActivity.SIDE + "," + SunSpinActivity.MOVIE_H + ",12/1," + smooth), probe);
        check("  the cache's MP4 cleared away", !new File(app.getCacheDir(), "sunspin.mp4").exists(), "");
        // the flip book plays on the screen; Watch hands the MP4 to the phone's player
        ImageView mv = movieView(a);
        check("the flip book plays on the screen", mv.getVisibility() == View.VISIBLE && mv.getDrawable() != null, "");
        Monkey.tap((View) Moon.field(a, "watch"), 0.5f, 0.5f);
        Intent w = Shadows.shadowOf(a).getNextStartedActivity();
        check("Watch: the MP4 to the phone's own player", w != null && Intent.ACTION_VIEW.equals(w.getAction()) && "video/mp4".equals(w.getType()) && w.getData() != null
                && w.getData().toString().endsWith("/" + mp4Id) && (w.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0, String.valueOf(w));
        fld.waitFor(() -> Hunt.load(app).has("day:spinmovie") && Field.toastWith(t0, "Sky Hunt:") != null, 20_000);
        check("its card: The Sun spinning (six days over nine: five or more over a week)", n >= 5 && span >= 6.75 && Hunt.load(app).has("day:spinmovie")
                && String.valueOf(Field.toastWith(t0, "Sky Hunt:")).contains("New card: The Sun spinning"), String.valueOf(Field.toastWith(t0, "Sky Hunt:")));
        checkPoints(Hunt.load(app), "  ");
        Window.screenOf(a, "7_movie");
        Bitmap last1 = lastFrame(wb);
        if (last1 != null) Moon.save(last1, "7b_flipbook_last_frame");
        done(lastCtrl, a);
    }

    /** The flip book's frames, their time in all (ms), and its canvas: {frames, ms, width, height}. */
    static int[] anim(byte[] b) {
        int[] r = new int[4];
        if (b.length < 30 || !tag(b, 0, "RIFF") || !tag(b, 8, "WEBP")) return r;
        int at = 12;
        while (at + 8 <= b.length) {
            int size = le(b, at + 4, 4);
            if (tag(b, at, "VP8X")) {
                r[2] = le(b, at + 8 + 4, 3) + 1;
                r[3] = le(b, at + 8 + 7, 3) + 1;
            } else if (tag(b, at, "ANMF")) {
                r[0]++;
                r[1] += le(b, at + 8 + 12, 3);
            }
            at += 8 + size + (size & 1);
        }
        return r;
    }

    /** The flip book's last frame, as a still WebP decodes it. */
    static Bitmap lastFrame(byte[] b) {
        int at = 12, lastAt = -1;
        while (at + 8 <= b.length) {
            int size = le(b, at + 4, 4);
            if (tag(b, at, "ANMF")) lastAt = at;
            at += 8 + size + (size & 1);
        }
        if (lastAt < 0) return null;
        int size = le(b, lastAt + 4, 4);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int body = size - 16;
        o.write('R');
        o.write('I');
        o.write('F');
        o.write('F');
        int riff = 4 + body;
        o.write(riff);
        o.write(riff >>> 8);
        o.write(riff >>> 16);
        o.write(riff >>> 24);
        o.write('W');
        o.write('E');
        o.write('B');
        o.write('P');
        o.write(b, lastAt + 8 + 16, body);
        byte[] still = o.toByteArray();
        return BitmapFactory.decodeByteArray(still, 0, still.length);
    }

    static boolean tag(byte[] b, int at, String t) {
        for (int i = 0; i < 4; i++) if (b[at + i] != (byte) t.charAt(i)) return false;
        return true;
    }

    static int le(byte[] b, int at, int n) {
        int v = 0;
        for (int i = n - 1; i >= 0; i--) v = v << 8 | (b[at + i] & 255);
        return v;
    }

    /** The MP4's "width,height,frame rate,frames" as ffprobe counts them (a local program: nothing leaves the machine). */
    static String ffprobe(File f) throws Exception {
        Process p = new ProcessBuilder("ffprobe", "-v", "error", "-select_streams", "v:0", "-count_frames", "-show_entries",
                "stream=width,height,r_frame_rate,nb_read_frames", "-of", "csv=p=0", f.getAbsolutePath()).redirectErrorStream(true).start();
        InputStream in = p.getInputStream();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int k;
        while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        p.waitFor(60, TimeUnit.SECONDS);
        return o.toString("UTF-8").trim();
    }

    // ------------------------------------------------------------------------------------------------
    // opened again; Back

    void again() throws Exception {
        say("== the screen opened again");
        int t0 = Field.toasts().size();
        ActivityController<SunSpinActivity> ctrl = open(new Intent(app, SunSpinActivity.class));
        SunSpinActivity a = ctrl.get();
        ImageView mv = movieView(a);
        check("the last movie plays straight away; \"Make the movie\" for a new one", mv.getVisibility() == View.VISIBLE && mv.getDrawable() != null
                && make(a).getText().toString().equals("Make the movie") && make(a).isEnabled(), "");
        ShadowLooper.idleMainLooper(2000, TimeUnit.MILLISECONDS);
        Thread.sleep(500);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        check("the cards kept, none caught again (no banner)", Field.toastWith(t0, "Sky Hunt") == null
                && spinCards(Hunt.load(app)).size() == (rb.report.race != null ? 8 : 7), "");
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        // as Rainbow's Back: Android's own callback (the screen adds none), then the system's answer for a screen that isn't
        // its task's first, which finishes it (Robolectric has no system to give it)
        boolean androids = top != null && top.getClass().getName().startsWith("android.app.Activity$$");
        if (top != null) top.onBackInvoked();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Class<?> rf = Class.forName("android.app.Activity$RequestFinishCallback");
        java.lang.reflect.Constructor<?> k = rf.getDeclaredConstructor(java.lang.ref.WeakReference.class);
        k.setAccessible(true);
        java.lang.reflect.Method finish = rf.getDeclaredMethod("requestFinish");
        finish.setAccessible(true);
        finish.invoke(k.newInstance(new java.lang.ref.WeakReference<Activity>(a)));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("Back: Android's own callback on top, and the system's answer closes the screen", androids && a.isFinishing(), String.valueOf(top));
        ctrl.pause().stop().destroy();
    }

    void noCamera() throws Exception {
        say("== no camera");
        int[] o = opens();
        check("no camera opened all along (the 5x, the main camera, the Sky Window's)", Arrays.equals(o, opens0), Arrays.toString(opens0) + " -> " + Arrays.toString(o));
        java.lang.reflect.Field cf = ShadowCameraManager.class.getDeclaredField("createdCameras");
        cf.setAccessible(true);
        java.lang.reflect.Field lf = ShadowCameraManager.class.getDeclaredField("lastDevice");
        lf.setAccessible(true);
        check("  nor through Camera2 itself", ((java.util.Collection<?>) cf.get(null)).isEmpty() && lf.get(null) == null, "");
        boolean asked = false;
        for (SunSpinActivity a : opened) asked |= Shadows.shadowOf(a).getLastRequestedPermission() != null;
        check("  and the Sun's spin never asked for the camera (or anything)", !asked && opened.size() >= 4, opened.size() + " screens");
        check("the log: no errors from the app", errors().isEmpty(), errors().toString());
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** The Sunshot's "THE SUN'S SPIN" box: its words into {@code words[0]}, and what its button opens. The camera stays shut. */
    Intent sunshot(String[] words, String shot) throws Exception {
        ActivityController<SunActivity> sc = Robolectric.buildActivity(SunActivity.class).setup();
        SunActivity s = sc.get();
        Day.layout(s);
        LinearLayout box = (LinearLayout) Moon.field(s, "spinBox");
        List<TextView> tv = new ArrayList<TextView>();
        Rainbow.collect(box, tv);
        words[0] = tv.size() > 1 ? tv.get(1).getText().toString() : "";
        Button open = Rainbow.find(box, Button.class);
        check("the Sunshot's box: THE SUN'S SPIN and \"Open the Sun's spin\"", tv.size() == 2 && tv.get(0).getText().toString().equals("THE SUN'S SPIN") && open != null
                && open.getText().toString().equals("Open the Sun's spin"), "");
        if (open != null) Monkey.tap(open, 0.5f, 0.5f);
        Intent i = Shadows.shadowOf(s).getNextStartedActivity();
        check("  its button opens the Sun's spin; the Sunshot's camera shut (its rules not agreed to)", i != null && i.getComponent() != null
                && SunSpinActivity.class.getName().equals(i.getComponent().getClassName()) && !s.agreed && Moon.field(s, "camera") == null,
                i == null ? "nothing" : String.valueOf(i.getComponent()));
        Window.screenOf(s, shot);
        sc.pause().stop().destroy();
        return i != null ? i : new Intent(app, SunSpinActivity.class);
    }

    ActivityController<SunSpinActivity> open(Intent in) throws Exception {
        ActivityController<SunSpinActivity> c = Robolectric.buildActivity(SunSpinActivity.class, in).setup();
        Shadows.shadowOf(c.get()).setIsTaskRoot(false);
        opened.add(c.get());
        Day.layout(c.get());
        return c;
    }

    void done(ActivityController<SunSpinActivity> c, SunSpinActivity a) throws Exception {
        View d = null;
        for (Button b : Rainbow.finds(content(a), Button.class)) if (b.getText().toString().equals("Done")) d = b;
        if (d != null) Monkey.tap(d, 0.5f, 0.5f);
        check("Done closes it", d != null && a.isFinishing(), "");
        c.pause().stop().destroy();
    }

    void safety(String all) {
        check("the safety card: never opens the camera, check the film every time, never look at the Sun", all.contains("SAFETY FIRST")
                && all.contains("This screen never opens the camera: it works only from the Sunshots you've already taken.")
                && all.contains("check the solar film before every Sunshot: hold it up to a lamp (never to the Sun)")
                && all.contains("Never look at the Sun, kids only with a grown-up, and don't leave the phone pointing at the Sun between shots."), "");
    }

    /** The texts of the card whose kicker is {@code kicker}, after it, joined by "\n" (Buttons left out). */
    static String card(Activity a, String kicker, int which) {
        List<TextView> l = new ArrayList<TextView>();
        Rainbow.collect(content(a), l);
        for (int i = 0; i < l.size(); i++) {
            if (!l.get(i).getText().toString().equals(kicker)) continue;
            return i + which < l.size() ? l.get(i + which).getText().toString() : "";
        }
        return "";
    }

    static String turnText(Activity a) {
        return card(a, "HOW FAST IT TURNS", 1);
    }

    static String othersText(Activity a) {
        String s = card(a, "HOW FAST IT TURNS", 2);
        return s.equals("GALILEO'S PROOF") ? "" : s;
    }

    static String galileoText(Activity a) {
        return card(a, "GALILEO'S PROOF", 1);
    }

    static String raceText(Activity a) {
        return card(a, "THE EQUATOR'S RACE", 1) + "\n" + card(a, "THE EQUATOR'S RACE", 2);
    }

    static String nextText(Activity a) {
        return card(a, "WHAT TO SHOOT NEXT", 1);
    }

    static String movieText(Activity a) {
        return ((TextView) Moon.field(a, "movieText")).getText().toString();
    }

    static Button make(Activity a) {
        return (Button) Moon.field(a, "make");
    }

    static ImageView movieView(Activity a) {
        return (ImageView) Moon.field(a, "movieView");
    }

    static View content(Activity a) {
        return a.findViewById(android.R.id.content);
    }

    /** The view drawn at its size. */
    static int[] drawn(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return px;
    }

    static int count(int[] px, int colour) {
        int n = 0;
        for (int c : px) {
            if (Math.abs(((c >> 16) & 255) - ((colour >> 16) & 255)) <= 24 && Math.abs(((c >> 8) & 255) - ((colour >> 8) & 255)) <= 24
                    && Math.abs((c & 255) - (colour & 255)) <= 24) n++;
        }
        return n;
    }

    static List<String> spinCards(SkyHunt h) {
        List<String> l = new ArrayList<String>();
        for (String[] sc : SkyHunt.SPIN_CARDS) if (h.has(sc[0])) l.add(sc[0]);
        return l;
    }

    static boolean hasAll(SkyHunt h, String[] ids) {
        for (String id : ids) if (!h.has(id)) return false;
        return true;
    }

    /** Each spin card caught at the table's points (not doubled: no stars check a Sunshot), the album's points their sum with the missions done. */
    static void checkPoints(SkyHunt h, String indent) {
        boolean each = true;
        int sum = 0;
        for (String[] sc : SkyHunt.SPIN_CARDS) {
            SkyHunt.Caught k = h.caught.get(sc[0]);
            if (k == null) continue;
            each &= k.points == Integer.parseInt(sc[3]);
        }
        for (SkyHunt.Caught k : h.caught.values()) sum += k.points;
        for (SkyHunt.Mission m : h.missions) if (m.done) sum += m.points;
        check(indent + "each at the table's points; the album's " + h.points + " points their sum (and any missions done)", each && h.points == sum, sum + "");
    }

    /** The Sun's turn as seen and against the stars: Howard, Gilman and Gilman's law (degrees a day, against the stars). */
    static double law(double latDeg) {
        double s = Math.sin(Math.toRadians(latDeg));
        return 14.522 - 2.84 * s * s;
    }

    /**
     * The Earth's own motion as the Sun's turn sees it (degrees a day), worked by the robot: the Sun's longitude's rate (Meeus's
     * low-precision Sun) laid onto the Sun's equator, tipped 7.25° to the ecliptic, its node at 75.76° + 0.01397° a year since 1850.
     */
    static double earthRate(long ms) {
        double jd = ms / 86_400_000.0 + 2440587.5, T = (jd - 2451545.0) / 36525;
        double M = Math.toRadians(357.52911 + 35999.05029 * T - 0.0001537 * T * T);
        double C = (1.914602 - 0.004817 * T) * Math.sin(M) + (0.019993 - 0.000101 * T) * Math.sin(2 * M) + 0.000289 * Math.sin(3 * M);
        double lam = Math.toRadians(280.46646 + 36000.76983 * T + C);
        double rate = 0.98564736 + Math.toRadians(0.98560028) * (1.914602 * Math.cos(M) + 2 * 0.019993 * Math.cos(2 * M) + 3 * 0.000289 * Math.cos(3 * M));
        double node = Math.toRadians(75.76 + 0.01397 * (2000 + 100 * T - 1850)), ci = Math.cos(Math.toRadians(7.25)), u = lam - node;
        return rate * ci / (Math.cos(u) * Math.cos(u) + ci * ci * Math.sin(u) * Math.sin(u));
    }

    static int[] opens() {
        return new int[]{FakeMoonCamera.opens, FakeHaloCamera.opens, FakeSkyCamera.opens};
    }

    static List<String> errors() {
        List<String> l = new ArrayList<String>();
        for (ShadowLog.LogItem i : ShadowLog.getLogs()) {
            if (i.type >= android.util.Log.ERROR && "NightSky".equals(i.tag)) l.add(i.msg);
        }
        return l;
    }

    String stamp(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEE yyyy-MM-dd HH:mm zzz", Locale.US);
        f.setTimeZone(ny);
        return f.format(new Date(ms));
    }

    String day(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("MMMM d", Locale.US);
        f.setTimeZone(ny);
        return f.format(new Date(ms));
    }

    /** Whether "December 11" is within {@code days} of {@code ms}'s day in New York. */
    boolean near(String words, long ms, int days) {
        for (int d = -days; d <= days; d++) if (day(ms + d * DAY).equals(words)) return true;
        return false;
    }

    /** Whether "Thursday" is the weekday of {@code ms} or a day either side, in New York. */
    boolean weekdayNear(String words, long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(ny);
        for (int d = -1; d <= 1; d++) if (f.format(new Date(ms + d * DAY)).equals(words)) return true;
        return false;
    }

    long parse(String pattern, String s) {
        try {
            SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
            f.setTimeZone(ny);
            return f.parse(s).getTime();
        } catch (Exception e) {
            return -1;
        }
    }

    static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
