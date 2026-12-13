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
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.PlanetLoop;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.sim.PlanetLoopTest;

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
import org.robolectric.shadows.ShadowSensor;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12): a session from 11:30 PM on 19 February 2027 holding Mars (sim/PlanetLoopTest's, SkySim's
 * frames developed as the phone develops them) on the Photos tab's sessions page; its "Mars goes backwards" opens the
 * loop: the chart, "Mars measured: point 1 of your loop", the loop kept in the app's files and copied to
 * Documents/NightSky, the Sky Hunt's first card; Share saves the picture and offers it. Then the Sky tab held on Leo at
 * midnight: Paths draws Mars's path (and Jupiter's) through Leo with its month ticks and the family's point; off again.
 * The robots' clock (MarsWatch's and the window's {@code robotAheadMs}) is midnight in New York that night.
 *
 * Usage: robo/run.sh MarsLoop
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi")
public class MarsLoop {
    /** Where the family is. */
    static final double LAT = 40.7, LON = -74.0;
    static final long MIN = 60_000L;
    static int failed, checks;
    static File out;
    static Application app;
    final TimeZone ny = TimeZone.getTimeZone("America/New_York");
    File root;
    String folder;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        checks++;
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void marsLoop() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "marsloop");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        TimeZone.setDefault(ny);
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        Shadows.shadowOf(app).declareComponentUnbindable(new ComponentName(app, CaptureService.class));
        FakeMediaStore.install(new File(out, "media"));
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Prefs prefs = new Prefs(app);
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
        long midnight = ny(2027, 2, 20, 0, 0);
        MarsWatch.robotAheadMs = midnight - System.currentTimeMillis();
        SkyWindowActivity.robotAheadMs = MarsWatch.robotAheadMs;
        try {
            ActivityInfo ai = app.getPackageManager().getActivityInfo(new ComponentName(app, MarsActivity.class), 0);
            check("held upright: the screen doesn't turn (portrait in the manifest)", ai.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "");
            say("== the night's session (sim/PlanetLoopTest's), developed as the phone leaves it");
            long t0 = System.currentTimeMillis();
            folder = PlanetLoopTest.robotSession(root);
            say(String.format(Locale.US, "  %s, simulated and developed in %.0f s", folder, (System.currentTimeMillis() - t0) / 1000.0));
            Intent open = sessionsPage();
            MarsActivity a = loop(open);
            if (a != null) share(a);
            sky();
        } finally {
            MarsWatch.robotAheadMs = 0;
            SkyWindowActivity.robotAheadMs = 0;
        }
        ShadowLooper.idleMainLooper();
        check("the log: no errors from the app", DemonStar.errors().isEmpty(), DemonStar.errors().toString());
        say(String.format(Locale.US, "==== %d problems (%d checks, %.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the Photos tab

    /** The sessions page: the session's "Mars goes backwards"; the intent it starts. */
    Intent sessionsPage() throws Exception {
        say("== the sessions page");
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        Moon.setField(main, "page", 6);
        Moon.call(main, "showHome", new Class<?>[0]);
        DemonStar.waitIdle(2500);
        Day.layout(main);
        List<Button> bs = new ArrayList<Button>();
        Shower.buttons((ViewGroup) DemonStar.content(main), "Mars goes backwards", bs);
        Intent got = null;
        if (bs.size() == 1) {
            Monkey.tap(bs.get(0), 0.5f, 0.5f);
            got = Shadows.shadowOf(main).getNextStartedActivity();
        }
        boolean ours = got != null && got.getComponent() != null && MarsActivity.class.getName().equals(got.getComponent().getClassName());
        check("the session has a \"Mars goes backwards\" button, opening the loop on it", bs.size() == 1 && ours
                && folder.equals(got.getStringExtra(MarsActivity.EXTRA_FOLDER)), bs.size() + " buttons" + (got != null ? ", " + got : ""));
        Window.screenOf(main, "1_sessions");
        mc.pause().stop().destroy();
        return ours ? got : new Intent(app, MarsActivity.class).putExtra(MarsActivity.EXTRA_FOLDER, folder);
    }

    /** The loop: Mars found in the session's photo, point 1, the chart, the files, the card. */
    MarsActivity loop(Intent i) throws Exception {
        say("== Mars goes backwards");
        ActivityController<MarsActivity> c = Robolectric.buildActivity(MarsActivity.class, i).setup();
        final MarsActivity a = c.get();
        boolean working = DemonStar.texts(a).contains("Looking for Mars in your photos…");
        DemonStar.waitFor(new DemonStar.Until() {
            @Override
            public boolean done() {
                return a.chart != null || DemonStar.texts(a).contains("Couldn't draw Mars's loop.");
            }
        }, 240_000);
        DemonStar.waitIdle(300);
        Day.layout(a);
        List<String> t = DemonStar.texts(a);
        check("it says it's looking at first, then shows the loop", working && a.chart != null, t.toString());
        if (a.chart == null) return null;
        check("the title, and \"Mars measured: point 1 of your loop\"", t.contains("MARS GOES BACKWARDS") && t.contains("Mars measured: point 1 of your loop")
                && "Mars measured: point 1 of your loop".equals(a.result), a.result);
        List<ImageView> iv = DemonStar.images(a);
        Bitmap pic = iv.isEmpty() ? null : DemonStar.bitmap(iv.get(0));
        check("the chart: 2000 px wide, the family's one point on it, the path, its ticks and three marks, Jupiter's loop", pic != null
                && pic.getWidth() == MarsActivity.WIDTH && a.chart.dots.size() == 1 && a.chart.marsPath.size() > 100 && a.chart.ticks.size() >= 5
                && a.chart.back != null && a.chart.closest != null && a.chart.forward != null && a.chart.jupiterPath.size() > 50,
                DemonStar.size(pic) + ", " + a.chart.dots.size() + " dots, " + a.chart.marsPath.size() + " path points, " + a.chart.ticks.size() + " ticks");
        String head = DemonStar.line(a, "Your Mars loop");
        check("its line: \"Your Mars loop · point 1 · Mars has backed up ...° since 11 January.\"", head.matches("Your Mars loop · point 1 · Mars has backed up "
                + "\\d+\\.\\d° since 11 January\\."), head);
        String far = DemonStar.line(a, "How far away is Mars?");
        check("how far: three more points within 12 days of 19 February will tell", far.startsWith("How far away is Mars? 3 more points within 12 days of "
                + "19 February (7 February to 3 March)"), far);
        // kept: the app's files, and Documents/NightSky
        PlanetLoop.Diary d = PlanetLoop.Diary.read(MarsWatch.dir(app));
        PlanetLoop.Point p = d.points.isEmpty() ? null : d.points.get(0);
        double[] truth = PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(p != null ? p.utcMs : 0)).dir;
        double off = p == null ? Double.NaN : Astro.sep(p.dir(), truth) / Astro.DEG;
        check("kept: one point, the night of 19 February, from the photo, within 0.02° of Mars", d.points.size() == 1 && p != null && "2027-02-19".equals(p.night)
                && PlanetLoop.PHOTO.equals(p.source) && folder.equals(p.session) && off <= 0.02,
                p == null ? "none" : String.format(Locale.US, "%s %s %.4f° off", p.night, p.source, off));
        String json = docs(PlanetLoop.JSON), csv = docs(PlanetLoop.CSV);
        check("copied to Documents/NightSky: mars_loop.json and mars_loop.csv (its header and the point)", json.contains("\"file\":\"mars_loop\"")
                && csv.startsWith("point,night,utc,local_time,ra_deg,dec_deg,sigma_deg,source,session\n1,2027-02-19,"), csv.replace("\n", " | "));
        boolean card = Hunt.load(app).has("loop:first");
        check("the Sky Hunt's \"Mars measured\" card caught, and said", card && t.contains("Sky Hunt: Mars measured"), String.valueOf(card));
        DemonStar.shot(a, 0, "2_loop");
        DemonStar.whole(a, "3_loop_whole");
        return a;
    }

    /** A file the app put in Documents/NightSky (the newest by that name), as text ("" if none). */
    static String docs(String name) throws Exception {
        long best = -1;
        for (Map.Entry<Long, ContentValues> e : FakeMediaStore.rows.entrySet()) {
            ContentValues v = e.getValue();
            String rel = v.getAsString(MediaStore.MediaColumns.RELATIVE_PATH);
            if (name.equals(v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)) && rel != null && rel.startsWith(MediaSaver.DOCS_DIR) && e.getKey() > best) best = e.getKey();
        }
        if (best < 0) return "";
        File f = FakeMediaStore.file(Uri.parse("content://media/external_primary/file/" + best));
        return f == null ? "" : DemonStar.read(f);
    }

    /** Share: the picture saved in Pictures/NightSky first, then offered. */
    void share(final MarsActivity a) throws Exception {
        say("-- Share");
        Shadows.shadowOf(a).getNextStartedActivity();
        Moon.button((ViewGroup) DemonStar.content(a), "Share").performClick();
        DemonStar.waitFor(new DemonStar.Until() {
            @Override
            public boolean done() {
                return a.saved != null;
            }
        }, 30_000);
        ShadowLooper.idleMainLooper();
        Intent sent = Moon.sent(Shadows.shadowOf(a).getNextStartedActivity());
        Uri u = a.saved;
        String name = u != null ? FakeMediaStore.name(u) : null;
        File f = u != null ? FakeMediaStore.file(u) : null;
        Bitmap back = f != null ? BitmapFactory.decodeFile(f.getPath()) : null;
        check("Share saves the picture (Pictures/NightSky, MarsLoop_20270220.jpg, the chart's size) and offers it", sent != null
                && Intent.ACTION_SEND.equals(sent.getAction()) && "image/jpeg".equals(sent.getType()) && u != null
                && u.equals(sent.getParcelableExtra(Intent.EXTRA_STREAM)) && "MarsLoop_20270220.jpg".equals(name) && back != null
                && back.getWidth() == a.chart.w && back.getHeight() == a.chart.h, name + ", " + DemonStar.size(back) + ", " + sent);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab

    /** The window held on Leo at midnight: Paths on, Mars's loop through Leo; off. */
    void sky() throws Exception {
        say("== the Sky tab, held on Leo at midnight, Paths on");
        final Meteors hand = new Meteors();
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        hand.ssm = Shadows.shadowOf(sm);
        hand.game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        hand.rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        hand.ssm.addSensor(hand.game);
        hand.ssm.addSensor(hand.rv);
        hand.cat = SkyCatalog.get(app);
        NightRed.afterDark(app, false); // 3.12 Red after dark: this robot's checks are on the white window
        ActivityController<SkyWindowActivity> ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        final SkyWindowActivity a = ctrl.get();
        hand.a = a;
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null && a.marsUi != null && a.marsUi.mars != null;
            }
        }, 60_000);
        // Mars on the meridian, 65° up in the south
        hand.sensors(Window.hold(180, 62, 0), 8);
        hand.screen(null);
        MarsUi u = a.marsUi;
        Button chip = null;
        List<Button> bs = new ArrayList<Button>();
        Shower.buttons(a.bottomBar, "Paths", bs);
        if (!bs.isEmpty()) chip = bs.get(0);
        boolean offFirst = u != null && !u.on && u.paths.marsDrawn == 0;
        ViewGroup bar = (ViewGroup) a.bTime.getParent();
        check("the Paths chip, at the right over the row of chips (in Mars's season); off at first, nothing drawn", chip != null && chip.isShown()
                && offFirst && u.row.getParent() == a.bottomBar && a.bottomBar.indexOfChild(u.row) == a.bottomBar.indexOfChild(bar) - 1, "");
        StringBuilder squeezed = new StringBuilder();
        for (int k = 0; k < bar.getChildCount(); k++) {
            if (!(bar.getChildAt(k) instanceof Button) || !bar.getChildAt(k).isShown()) continue;
            Button b = (Button) bar.getChildAt(k);
            String w = b.getText().toString();
            if (b.getPaint().measureText(w) > b.getWidth() - b.getPaddingLeft() - b.getPaddingRight() + 1) squeezed.append(w).append(' ');
        }
        check("  the row of chips keeps every chip's words whole", squeezed.length() == 0, squeezed.toString());
        if (chip == null || u == null) {
            ctrl.pause().stop().destroy();
            return;
        }
        chip.performClick();
        hand.sensors(Window.hold(180, 62, 0), 4);
        hand.screen("4_sky_paths");
        // where Leo's stars and Mars on 19 February are on the screen
        SkyWindow.View v = a.lastView;
        long utc = a.now() + a.offsetMs;
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(utc), LAT * Astro.DEG, LON * Astro.DEG);
        double[] reg = onScreen(v, toEnu, Astro.vec(152.09292 * Astro.DEG, 11.96722 * Astro.DEG));
        double[] mars = onScreen(v, toEnu, PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(utc)).dir);
        boolean leo = reg != null && mars != null;
        check("Paths on: Mars's path drawn through Leo (Regulus and Mars on the screen), its month ticks, Jupiter's, the family's point",
                u.on && u.paths.marsDrawn >= 40 && u.paths.ticksDrawn >= 3 && u.paths.jupiterDrawn > 0 && u.paths.dotsDrawn == 1 && leo,
                String.format(Locale.US, "%d of Mars's segments, %d ticks, %d of Jupiter's, %d points; Regulus %s, Mars %s", u.paths.marsDrawn,
                        u.paths.ticksDrawn, u.paths.jupiterDrawn, u.paths.dotsDrawn, xy(reg), xy(mars)));
        check("  remembered for next time", app.getSharedPreferences(MarsUi.PREFS, Context.MODE_PRIVATE).getBoolean("on", false), "");
        chip.performClick();
        hand.sensors(Window.hold(180, 62, 0), 4);
        hand.screen("5_sky_paths_off");
        check("Paths off: nothing drawn", !u.on && u.paths.marsDrawn == 0, u.paths.marsDrawn + " segments");
        ctrl.pause().stop().destroy();
    }

    static double[] onScreen(SkyWindow.View v, double[] toEnu, double[] j2000) {
        if (v == null) return null;
        double[] e = new double[3], p = new double[2];
        Rot.apply(toEnu, j2000[0], j2000[1], j2000[2], e);
        return v.project(e, p) && v.onScreen(p[0], p[1], 0) ? p : null;
    }

    static String xy(double[] p) {
        return p == null ? "off the screen" : String.format(Locale.US, "(%.0f, %.0f)", p[0], p[1]);
    }

    long ny(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ny, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }
}
