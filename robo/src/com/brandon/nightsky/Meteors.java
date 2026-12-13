package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.MeteorWatch;
import com.brandon.nightsky.processing.RehearsalSky;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyReading;
import com.brandon.nightsky.processing.SkyWindow;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ShortBuffer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Meteor Watch (3.10) end to end, on the same simulated Pixel 10 Pro XL as the Sky Window's robot: the real window,
 * camera and Meteor Watch code, with the phone's rotation sensors and main camera simulated under them, held up to the
 * sky of 39.95° N 75.17° W (Philadelphia) with the compass 12° off. The robots' clock (the window's
 * {@code robotAheadMs}) puts the window on the Geminids' night, whatever the day the robot runs.
 * <p>
 * A week before (Sunday 6 December, 11 PM): the Meteors chip on the Sky tab, not gold, and "Hardly any yet", naming the
 * best night; Back closes the panel. On the night (13 December, from 10:50 PM): the window locks onto the camera's
 * stars; the chip gold; its panel with tonight's Geminids (the hourly rate against the IMO's formula worked here), the
 * darkness (a sky reading made here 45 minutes before; the stars counted in Orion's box: the box drawn on the window
 * along its corner stars, the stepper and the slider, the darkness against the table's; City, Suburb, Country), the
 * clouds, how it works, Start; a star tapped opens its card. Then a watch from 11:01 PM: red and dim, the tally; and
 * swipes driven through the window as real touches along the screen paths of meteors drawn on the sky (Geminids flying
 * out of the radiant, two swiped backwards, a lone one from no radiant), each checked against what was drawn: the
 * words, the dashed line back to the radiant and its ring (in the window's own pixels), the tally, the Sky Hunt cards;
 * a fireball by its button and one by a press on the line, a press elsewhere and one after the minute that aren't; Oops;
 * a tap that isn't a meteor; My sky; Pause and Go on; the Sky tab left for 2 minutes (not asked about) and for 25 (the
 * time taken out); End's two taps; the night's
 * card (the chart, the count, the ZHR worked here from the quarter hours against the card's, the best 15 minutes, the
 * lone ones, the fireballs) and what it saved (the card's JPEG and the meteors' CSV in MeteorLog's columns, each
 * meteor where it was drawn on the sky, neither with the place); the panel again with the last watch and its card. The
 * window's own Sky Hunt catches what its middle rests on as the phone is held up, as it would on the night. Back goes
 * as on the phone (predictive back, which the app's SDK 37 turns on). The screens are drawn to PNG.
 * <p>
 * Usage: robo/run.sh Meteors
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Meteors {
    static final double LAT = 39.95, LON = -75.17, DEG = Math.PI / 180;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The compass's error and the gyro's own north (degrees), as the Sky Window's robot has them. */
    static final double COMPASS = 12, GYRO_NORTH = 40;
    static int failed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    MeteorWatchUi u;
    ShadowSensorManager ssm;
    Sensor game, rv;
    BrightStars cat;
    /** How the phone was last held (its axes into east-north-up, the truth). */
    double[] held;
    int seed = 1;
    final MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");

    // the truth: what the robot drew and swiped, and when (the window's clock)
    /** The watch's meteors as they should be, in order: "GEM", "SPO", or "ASK" while asked about. */
    final List<String> kinds = new ArrayList<String>();
    /** Each one's moment, where it began and ended on the sky as swiped (J2000), and whether it's a fireball. */
    final List<Long> times = new ArrayList<Long>();
    final List<double[][]> ends = new ArrayList<double[][]>();
    final List<Boolean> fires = new ArrayList<Boolean>();
    /** How long after the finger lifted each was counted here (ms of the window's clock: the app's work on the swipe and the checks). */
    final List<Long> lags = new ArrayList<Long>();
    /** The window's clock as the last finger lifted (a swipe's moment: the app takes its time then). */
    long upT;
    long startT, pauseT, goT, leftT, backT, endT, countryT;
    boolean backSaid;

    interface Until {
        boolean done() throws Exception;
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void meteorWatch() throws Exception {
        long started = System.currentTimeMillis();
        // the phone's clock in the place's own time zone: the watch's night runs from its evening to the next noon
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "meteors");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 20;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        phone();
        FakeMediaStore.install(new File(out, "media"));
        try {
            weekBefore();
            peakNight();
        } finally {
            SkyWindowActivity.robotAheadMs = 0;
        }
        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** The phone: its main camera and 5x as a Pixel 10 Pro XL describes them, its rotation sensors, the GPS on. */
    void phone() throws Exception {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", Window.camera(6.9f, 1.68f, 9.792f, 7.3728f, 10f, 4080, 3072));
        Shadows.shadowOf(cm).addCamera("3", Moon.camera((float) SimTele.FOCAL_MM, (float) SimTele.F_NUMBER, (float) (SimTele.W * SimTele.PITCH_UM / 1000),
                (float) (SimTele.H * SimTele.PITCH_UM / 1000), 3f));
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        ssm = Shadows.shadowOf(sm);
        game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        ssm.addSensor(game);
        ssm.addSensor(rv);
        cat = SkyCatalog.get(app);
        LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        Shadows.shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        // Back as the phone has it: the app targets SDK 37, and Android's own manifest parser turns predictive back on for
        // that unless the manifest says no. Robolectric's parser doesn't, so without this Back would go the old way (a key
        // event to the activity) and never reach Meteor Watch's callback, as it does on the phone.
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
    }

    // ------------------------------------------------------------------------------------------------
    // a week before

    void weekBefore() throws Exception {
        say("== a week before: Sunday 6 December 2026, 11 PM");
        setClock(est(6, 23, 0));
        open();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return u.chip.isShown();
            }
        }, 5_000);
        double zhr = gem.zhr(sunLon(a.now()));
        check("the Meteors chip on the Sky tab (the Geminids began on the 4th)", u.chip.isShown() && "Meteors".equals(u.chip.getText().toString()), "");
        check("not gold yet: a week before their best nights", u.chip.getCurrentTextColor() != SkyWindowActivity.GOLD,
                String.format(Locale.US, "their ZHR now %.1f", zhr));
        screen("0_week_before_chip");
        u.chip.performClick();
        idle(100);
        String all = panelText();
        long peak = peakMs();
        String want = "Hardly any yet: they build up to their best night, " + nightWords(peak) + ".";
        say("  the best night worked here from the IMO's activity: " + nightWords(peak) + String.format(Locale.US, " (ZHR %.0f)", gem.zhr(sunLon(peak))));
        check("its panel: the Geminids tonight, hardly any yet, their best night named", u.panel.isShown() && all.contains("Geminids tonight | " + want),
                cut(all, 160));
        screen("0b_week_before_panel");
        backCloses("Back closes the panel");
        close();
    }

    // ------------------------------------------------------------------------------------------------
    // the Geminids' night

    void peakNight() throws Exception {
        say("== the Geminids' night: Sunday 13 December 2026, 10:50 PM");
        setClock(est(13, 22, 50));
        // a sky reading made here 45 minutes ago, a few metres away (the log's own format)
        SkyReading r = new SkyReading();
        r.timeMs = est(13, 22, 5);
        r.latDeg = LAT + 0.0003;
        r.lonDeg = LON - 0.0004;
        r.nelm = 5.4;
        r.meterMag = 20.1;
        r.valid = true;
        r.why = "";
        SkyReadings.append(app, r);
        open();
        lock();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.deck != null && a.hunt != null;
            }
        }, 30_000);
        check("the Sky Hunt's cards dealt, with the meteor set", a.deck != null && a.deck.get("meteor:GEM") != null
                && a.deck.of(SkyHunt.Set.METEORS).contains(a.deck.get("meteor:GEM")), a.deck == null ? "no deck" : a.deck.of(SkyHunt.Set.METEORS).size() + " meteor cards");
        panelOnTheNight();
        orion();
        darkness();
        say("== a star tapped, no watch on");
        tapStar("with no watch on, a star tapped opens its card (as before Meteor Watch)");
        watch();
        close();
    }

    /** The window opens on the camera's stars: the camera at night, the phone held up, frames until the lock. */
    void lock() throws Exception {
        say("== the window locks onto the stars");
        TextureView.SurfaceTextureListener stl = a.texture.getSurfaceTextureListener();
        if (stl == null) throw new AssertionError("no surface listener");
        stl.onSurfaceTextureAvailable(null, 1080, 1440);
        final SkyCamera cam = a.camera;
        check("the main camera opened", cam != null && "0".equals(cam.cameraId), cam == null ? "none" : cam.cameraId);
        if (cam == null) throw new AssertionError("no camera");
        // the window asks the Sun by the phone's own clock when it opens, and the robot's real day may be day there
        if (cam.reqNs != SkyWindow.MAX_EXPOSURE_NS) cam.startAtNight();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return !Double.isNaN(a.teleW);
            }
        }, 10_000);
        // held up below the Geminids' radiant, where their meteors will be swiped
        long t = a.now();
        double[][] m = geminid(t, 13, 9, 0);
        sensors(Window.hold(90, 45, 0), 6);
        screen(null);
        aim(unit(add(m[0], m[1])), 1150);
        int n = 0;
        while (a.fix == null && n < 16) {
            frame(cam, held);
            n++;
        }
        check("locked onto the camera's stars", a.fix != null, n + " frames, " + cam.lockTries + " tries");
        if (a.fix == null) throw new AssertionError("no lock");
        say("  " + a.fix.describe());
        double err = labelError();
        check("every label on its star (within 0.1°): the window draws the sky as the camera sees it", err < 0.1, String.format(Locale.US, "%.3f° off", err));
        screen("1_locked");
    }

    /** The chip gold on the night, its panel: tonight's Geminids, the sky reading, the darkness and clouds, how it works, Start. */
    void panelOnTheNight() throws Exception {
        say("== the chip and its panel on the night");
        idle(200);
        check("the Meteors chip on the Sky tab", u.chip.isShown(), "");
        double zhr = gem.zhr(sunLon(a.now()));
        check("gold near the Geminids' best night", u.chip.getCurrentTextColor() == SkyWindowActivity.GOLD, String.format(Locale.US, "their ZHR now %.0f", zhr));
        screen("2_chip");
        u.chip.performClick();
        idle(100);
        // the sky reading is read off the main thread: the panel fills again when it comes
        waitFor(new Until() {
            @Override
            public boolean done() {
                return !Double.isNaN(u.readingLm);
            }
        }, 10_000);
        idle(100);
        String all = panelText();
        say("  " + cut(all, 900));
        long now = a.now();
        int got = rate(all);
        double mine = myRate(now, 5.4, 0);
        check("Geminids tonight, about so many an hour from here (the IMO's HR = ZHR sin h / r^(6.5 - LM) worked here)",
                all.contains("Geminids tonight | ") && got > 0 && Math.abs(got - mine) <= Math.max(1, 0.04 * mine),
                String.format(Locale.US, "%d an hour said, %.1f worked here (ZHR %.0f, radiant %.1f° up, stars to 5.4)", got, mine, zhr, myRadiantAlt(now)));
        boolean tonight = nightWords(peakMs()).equals(nightWords(now + 12 * 3600_000L));
        check("tonight is their best night, and it says so", tonight == all.contains("Tonight is their best night of the year!"), nightWords(peakMs()));
        check("how fast they cross: slow Geminids", all.contains("Geminids cross about ") && all.contains("slow ones, easy to follow"), "");
        String rh = "your sky reading at " + clock(est(13, 22, 5));
        check("the darkness from the sky reading made here 45 minutes ago", u.pickLm == 5.4
                && all.contains("Now: stars to magnitude 5.4, a suburban sky (" + rh + ")."), "picked " + u.pickLm);
        Button reading = button(u.panelBody, "My sky reading: 5.4");
        Button orion = button(u.panelBody, "Count the stars in Orion's box");
        check("the darkness choices: the sky reading, Orion's box, City, Suburb, Country", reading != null && orion != null && orion.isEnabled()
                && button(u.panelBody, "City") != null && button(u.panelBody, "Suburb") != null && button(u.panelBody, "Country") != null, "");
        check("the clouds: Clear, A few, A quarter, Half", button(u.panelBody, "Clear") != null && button(u.panelBody, "A few") != null
                && button(u.panelBody, "A quarter") != null && button(u.panelBody, "Half") != null, "");
        check("how it works, and Start watching", all.contains(MeteorWatchUi.HOW) && button(u.panelBody, "Start watching") != null, "");
        screen("2b_panel");
    }

    /** Counting the stars in Orion's box: the box drawn, the stepper and the slider, the darkness it gives against the table. */
    void orion() throws Exception {
        say("== Orion's box");
        double[][] c = orionStars();
        check("Orion's four corner stars in the catalogue", c[0] != null && c[1] != null && c[2] != null && c[3] != null, "");
        if (c[0] == null || c[1] == null || c[2] == null || c[3] == null) return;
        double[] mid = unit(add(add(c[0], c[1]), add(c[2], c[3])));
        aim(mid, 1000);
        Bitmap before = renderWindow();
        Button count = button(u.panelBody, "Count the stars in Orion's box");
        if (count == null) {
            check("Count the stars in Orion's box", false, "no button");
            return;
        }
        count.performClick();
        idle(100);
        check("counting: the panel steps aside for Orion's card", u.counting && u.orion.isShown() && !u.panel.isShown(), "");
        Bitmap during = renderWindow();
        Moon.save(during, "3_orion_box");
        SkyWindow.View v = a.lastView;
        long t = a.now();
        double on = 0, off = 0;
        for (int i = 0; i < 4; i++) {
            float[] p = onWindow(c[i], v, t), q = onWindow(c[(i + 1) % 4], v, t);
            if (p == null || q == null) continue;
            on += along(during, p, q, 30, false) / 4;
            off += along(before, p, q, 30, false) / 4;
        }
        check("the box drawn on the window along its corner stars (dashed, as the eye sees them)", on >= 0.3 && off <= on / 3,
                String.format(Locale.US, "%.0f%% of its sides drawn, %.0f%% before", 100 * on, 100 * off));
        int n0 = num(u.orionNum);
        int want0 = (int) Math.round(tableCount(5.4));
        check("the stepper starts at the stars a sky to 5.4 shows there (the table)", n0 == want0 && u.orionBar.getProgress() == n0, n0 + ", the table " + want0);
        Button plus = button(u.orion, "+"), minus = button(u.orion, "−");
        if (plus != null && minus != null) {
            plus.performClick();
            plus.performClick();
            minus.performClick();
            idle(50);
            check("+ + −: one more, the slider with it", num(u.orionNum) == n0 + 1 && u.orionBar.getProgress() == n0 + 1, num(u.orionNum) + ", slider " + u.orionBar.getProgress());
        } else {
            check("the stepper's buttons", false, "none");
        }
        // the slider dragged by a finger to 40
        screen(null);
        int[] w = loc(a.window), b = loc(u.orionBar);
        int avail = u.orionBar.getWidth() - u.orionBar.getPaddingLeft() - u.orionBar.getPaddingRight();
        float y = b[1] - w[1] + u.orionBar.getHeight() / 2f;
        float x0 = b[0] - w[0] + u.orionBar.getPaddingLeft() + avail * (n0 + 1) / (float) u.orionBar.getMax();
        float x1 = b[0] - w[0] + u.orionBar.getPaddingLeft() + avail * 40 / (float) u.orionBar.getMax();
        finger(new float[][]{{x0, y}, {(x0 + x1) / 2, y}, {x1, y}, {x1, y}}, 0);
        int n = num(u.orionNum);
        check("the slider dragged to 40: the count says 40", n == 40 && u.orionBar.getProgress() == 40, n + ", slider " + u.orionBar.getProgress());
        double alt = Math.toDegrees(Math.asin(mul(toEnu(a.now()), mid)[2]));
        double lm = tableLm(n) + 0.25 * (airmass(alt) - 1);
        Button done = button(u.orion, "Done");
        if (done != null) done.performClick();
        idle(100);
        String all = panelText();
        String line = String.format(Locale.US, "Now: stars to magnitude %.1f, %s (you counted %d stars in Orion's box).", lm, sky(lm), n);
        check("Done: the darkness from the count, as the table and the air above Orion give it", !u.counting && u.panel.isShown()
                && Math.abs(u.pickLm - lm) < 0.01 && all.contains(line),
                String.format(Locale.US, "%.3f picked, %.3f worked here (%d stars: %.2f in the box, Orion %.1f° up)", u.pickLm, lm, n, tableLm(n), alt));
        int got = rate(all);
        double mine = myRate(a.now(), lm, 0);
        check("and tonight's rate from it", Math.abs(got - mine) <= Math.max(1, 0.04 * mine), String.format(Locale.US, "%d an hour, %.1f worked here", got, mine));
    }

    /** City, Country, Suburb and the clouds: the darkness and tonight's rate from each; then Back closes the panel. */
    void darkness() throws Exception {
        say("== how dark, how cloudy");
        String[] words = {"City", "Country", "Suburb"};
        double[] lms = {4.0, 6.2, 5.0};
        String[] how = {"you picked a city sky", "you picked a dark country sky", "you picked a suburban sky"};
        int[] said = new int[3];
        for (int i = 0; i < 3; i++) {
            Button b = button(u.panelBody, words[i]);
            if (b == null) {
                check(words[i], false, "no button");
                continue;
            }
            b.performClick();
            idle(50);
            String all = panelText();
            said[i] = rate(all);
            double mine = myRate(a.now(), lms[i], 0);
            check(words[i] + ": stars to " + lms[i] + ", tonight's rate from it", u.pickLm == lms[i]
                            && all.contains(String.format(Locale.US, "Now: stars to magnitude %.1f, %s (%s).", lms[i], sky(lms[i]), how[i]))
                            && Math.abs(said[i] - mine) <= Math.max(1, 0.04 * mine),
                    String.format(Locale.US, "%d an hour, %.1f worked here", said[i], mine));
        }
        say(String.format(Locale.US, "  a city sky %d an hour, a suburb's %d, a dark country sky's %d", said[0], said[2], said[1]));
        Button q = button(u.panelBody, "A quarter");
        if (q != null) q.performClick();
        idle(50);
        int quarter = rate(panelText());
        double mine = myRate(a.now(), 5.0, 0.25);
        check("A quarter of the sky cloudy: a quarter fewer to see (F = 4/3)", u.pickK == 0.25 && Math.abs(quarter - mine) <= Math.max(1, 0.04 * mine),
                String.format(Locale.US, "%d an hour, %.1f worked here", quarter, mine));
        Button few = button(u.panelBody, "A few");
        if (few != null) few.performClick();
        idle(50);
        check("A few: a tenth", u.pickK == 0.1, "" + u.pickK);
        screen("4_choices");
        backCloses("Back closes the panel (the night's choices kept)");
        check("the choices kept for the watch", u.pickLm == 5.0 && u.pickK == 0.1, u.pickLm + ", " + u.pickK);
    }

    // ------------------------------------------------------------------------------------------------
    // the watch

    void watch() throws Exception {
        say("== Start watching, 11:01 PM");
        setClock(est(13, 23, 1));
        u.chip.performClick();
        idle(100);
        Button go = button(u.panelBody, "Start watching");
        if (go == null) throw new AssertionError("no Start watching");
        startT = a.now();
        go.performClick();
        idle(200);
        final MeteorWatch.Watch w = u.watch;
        check("a watch begun now, with your sky and clouds", w != null && w.on() && Math.abs(w.startMs - startT) < 2000 && w.lm() == 5.0
                && Math.abs(w.clouds() - 0.1) < 1e-9, w == null ? "none" : clock(w.startMs) + ", stars to " + w.lm() + ", clouds " + w.clouds());
        if (w == null) throw new AssertionError("no watch");
        float bright = a.getWindow().getAttributes().screenBrightness;
        check("red on, the screen dimmed", a.red && Math.abs(bright - MeteorWatchUi.DIM) < 1e-6, (a.red ? "red" : "not red") + ", brightness " + bright);
        check("the tally shows: no meteors yet", u.counter.isShown() && "Watching · no meteors yet".equals(text(u.countTitle)), text(u.countTitle) + hidden(u.counter));
        check("and the words: Watching!", "Watching!".equals(text(u.resultTitle)), text(u.resultTitle));
        check("the panel closed, the chip with it", !u.panel.isShown() && !u.chip.isShown(), "");
        screen("5_watching");

        // a tap is the window's: a star's card, not a meteor
        say("== a plain tap while watching");
        setClock(est(13, 23, 2));
        tapStar("watching, a plain tap on a star still opens its card");
        check("and isn't taken for a meteor", w.meteors.isEmpty() && "Watching · no meteors yet".equals(text(u.countTitle)), w.meteors.size() + " meteors");

        // a Geminid
        say("== a Geminid, 11:03 PM");
        setClock(est(13, 23, 3));
        hideWords();
        double[][] g1 = geminidSwipe(13, 9, 0, false);
        String gemLine = "It flew out of Gemini at " + Math.round(gem.speed) + " km/s: a crumb of asteroid 3200 Phaethon.";
        check("Geminid! its words", "Geminid!".equals(text(u.resultTitle)) && gemLine.equals(text(u.resultLine)) && u.result.isShown(),
                text(u.resultTitle) + " " + text(u.resultLine) + hidden(u.result));
        counted("GEM", g1);
        tally("the tally: 1 Geminid");
        SkyHunt h = Hunt.load(app);
        SkyHunt.Caught k = h.caught.get("meteor:GEM");
        check("a Sky Hunt card caught: A Geminid, kept in the collection", k != null && text(u.resultHunt).startsWith("New card: A Geminid")
                && text(u.resultHunt).contains("+" + k.points), (k == null ? "not caught" : k.points + " points") + ": " + text(u.resultHunt).replace('\n', '/'));
        // the dashed line back to the radiant, and its ring, while the words show; gone after
        Bitmap on = renderWindow();
        Moon.save(on, "6_geminid");
        SkyWindow.View v = a.lastView;
        long t = a.now();
        double[] rad = radiant(t);
        float[] pa = onWindow(g1[0], v, t), pb = onWindow(g1[1], v, t), pr = onWindow(rad, v, t);
        say(String.format(Locale.US, "  on the window: began %s, ended %s, the radiant %s (%.1f° from where it began)", xy(pa), xy(pb), xy(pr),
                Astro.sep(rad, g1[0]) / DEG));
        double lineOn = pa != null && pb != null ? along(on, pa, pb, 12, true) : 0;
        double dashOn = pa != null && pr != null ? along(on, pa, pr, 34, true) : 0, ringOn = pr != null ? ring(on, pr, a.dp(14)) : 0;
        // the Fireball button, while the words show
        say("== Brighter than Venus? Fireball!");
        check("the fireball's button and Oops with the words", u.bFire.isShown() && u.bUndo.isShown(), hidden(u.bFire) + hidden(u.bUndo));
        u.bFire.performClick();
        idle(50);
        check("Fireball! its words", "Fireball!".equals(text(u.resultTitle)) && w.fireballs() == 1 && w.meteors.get(0).fireball,
                text(u.resultTitle) + " " + text(u.resultLine));
        fires.set(0, true);
        tally("the tally: a fireball!");
        check("the fireball's card caught", Hunt.load(app).has(MeteorWatch.FIREBALL_CARD) && text(u.resultHunt).startsWith("New card: A fireball"),
                text(u.resultHunt).replace('\n', '/'));
        idle(MeteorWatchUi.RESULT_MS + 500);
        Bitmap off = renderWindow();
        double lineOff = pa != null && pb != null ? along(off, pa, pb, 12, true) : 0;
        double dashOff = pa != null && pr != null ? along(off, pa, pr, 34, true) : 0, ringOff = pr != null ? ring(off, pr, a.dp(14)) : 0;
        check("the meteor drawn on the sky where it was swiped", lineOn >= 0.6 && lineOff >= 0.6,
                String.format(Locale.US, "%.0f%% of its line drawn, %.0f%% later", 100 * lineOn, 100 * lineOff));
        check("the dashed line back to the radiant while its words show, then gone", dashOn >= 0.3 && dashOff <= dashOn / 3,
                String.format(Locale.US, "%.0f%% of the way back dashed, %.0f%% after", 100 * dashOn, 100 * dashOff));
        check("the radiant ringed, then not", ringOn >= 0.6 && ringOff <= ringOn / 3, String.format(Locale.US, "%.0f%% of the ring, %.0f%% after", 100 * ringOn, 100 * ringOff));

        // another, and a press on its line: a fireball; a press elsewhere isn't one
        say("== a Geminid, 11:06 PM; a press away from it, then on its line");
        setClock(est(13, 23, 6));
        hideWords();
        double[][] g2 = geminidSwipe(12, 9, 25, false);
        check("Geminid!", "Geminid!".equals(text(u.resultTitle)), text(u.resultTitle));
        counted("GEM", g2);
        tally("the tally: 2 Geminids");
        v = a.lastView;
        t = a.now();
        float[] m2 = onWindow(unit(add(g2[0], g2[1])), v, t);
        if (m2 != null) {
            float[] away = {m2[0] > v.width / 2f ? m2[0] - a.dp(150) : m2[0] + a.dp(150), m2[1]};
            press(away, 700);
            check("a press and hold 150 dp from the meteor: not a fireball, nothing else", w.fireballs() == 1 && !a.cardBox.isShown(), w.fireballs() + " fireballs");
            press(m2, 700);
            check("a press and hold on its line within the minute: a fireball", w.fireballs() == 2 && w.meteors.get(1).fireball
                    && "Fireball!".equals(text(u.resultTitle)), w.fireballs() + " fireballs, " + text(u.resultTitle));
            check("and not the window's (no card opened)", !a.cardBox.isShown(), "");
            fires.set(1, true);
            tally("the tally: 2 fireballs!");
        } else {
            check("the second meteor on the window", false, "off the window");
        }

        say("== a Geminid, 11:09 PM");
        setClock(est(13, 23, 9));
        hideWords();
        double[][] g3 = geminidSwipe(14, 8, -25, false);
        check("Geminid!", "Geminid!".equals(text(u.resultTitle)), text(u.resultTitle));
        counted("GEM", g3);
        tally("the tally: 3 Geminids");
        // its line pressed and held after the minute is up: too late to call it a fireball
        setClock(times.get(times.size() - 1) + MeteorWatch.FIREBALL_MS + 5_000L);
        hideWords();
        float[] m3 = onWindow(unit(add(g3[0], g3[1])), a.lastView, a.now());
        if (m3 != null) {
            press(m3, 700);
            check("its line pressed and held 65 s after: too late, not a fireball", w.fireballs() == 2 && !w.meteors.get(2).fireball
                    && !"Fireball!".equals(text(u.resultTitle)), w.fireballs() + " fireballs");
            if (a.cardBox.isShown()) a.closeCard();
            idle(50);
        } else {
            check("the third meteor on the window", false, "off the window");
        }

        say("== a lone meteor, 11:12 PM");
        setClock(est(13, 23, 12));
        hideWords();
        double[][] l1 = loneSwipe(new Random(1312));
        check("a lone one: its words", "A lone one: sporadic.".equals(text(u.resultTitle))
                && "It came from no shower, a speck of dust on its own path round the Sun.".equals(text(u.resultLine)), text(u.resultTitle) + " " + text(u.resultLine));
        counted("SPO", l1);
        tally("the tally: 1 lone");
        check("its card: A lone meteor", Hunt.load(app).has("meteor:SPO"), text(u.resultHunt).replace('\n', '/'));
        Moon.save(renderWindow(), "7_lone");

        say("== a Geminid swiped backwards, 11:14 PM: Yes, the other way");
        setClock(est(13, 23, 14));
        hideWords();
        int before = w.count("GEM");
        double[][] g4 = geminidSwipe(13, 9, 10, true);
        String ask = "Swiped this way it came from no shower. Flying the other way, from where it ended to where it began, it would be a Geminid.";
        check("into the radiant: \"Did it fly the other way?\", not counted", MeteorWatch.OTHER_WAY.equals(text(u.resultTitle)) && ask.equals(text(u.resultLine))
                && w.count("GEM") == before && u.bYes.isShown() && "Yes, the other way".equals(text(u.bYes)) && "No, this way".equals(text(u.bNo)),
                text(u.resultTitle) + " " + text(u.resultLine) + " [" + text(u.bYes) + " / " + text(u.bNo) + "], " + w.count("GEM") + " Geminids");
        counted("ASK", g4);
        u.bYes.performClick();
        idle(50);
        check("Yes: a Geminid after all, turned round", "Geminid!".equals(text(u.resultTitle)) && w.count("GEM") == before + 1 && w.meteors.get(4).turned,
                text(u.resultTitle) + ", " + w.count("GEM") + " Geminids");
        kinds.set(4, "GEM");
        ends.set(4, new double[][]{g4[1], g4[0]});
        tally("the tally: 4 Geminids");

        say("== another backwards, 11:16 PM: No, this way");
        setClock(est(13, 23, 16));
        hideWords();
        double[][] g5 = geminidSwipe(12, 8, -10, true);
        check("asked again", MeteorWatch.OTHER_WAY.equals(text(u.resultTitle)), text(u.resultTitle));
        counted("ASK", g5);
        u.bNo.performClick();
        idle(50);
        check("No: a lone one", "A lone one: sporadic.".equals(text(u.resultTitle)) && w.count("") == 2 && w.count("GEM") == 4,
                text(u.resultTitle) + ", " + w.count("") + " lone");
        kinds.set(5, "SPO");
        tally("the tally: 2 lone");

        say("== a Geminid, 11:18 PM, then Oops, not a meteor");
        setClock(est(13, 23, 18));
        hideWords();
        int n0 = w.meteors.size();
        geminidSwipe(13, 9, 5, false);
        check("Geminid!", "Geminid!".equals(text(u.resultTitle)) && w.meteors.size() == n0 + 1, text(u.resultTitle));
        u.bUndo.performClick();
        idle(50);
        check("Oops: taken out of the count", w.meteors.size() == n0 && w.count("GEM") == 4 && !u.result.isShown(), w.meteors.size() + " meteors");
        tally("the tally as before");

        say("== My sky, 11:21 PM: a dark country sky; a meteor swiped with it open");
        setClock(est(13, 23, 21));
        u.bSky.performClick();
        idle(100);
        check("My sky: the darkness and clouds again", u.panel.isShown() && "Your sky".equals(text(u.panelTitle)) && button(u.panelBody, "Country") != null, text(u.panelTitle));
        Button country = button(u.panelBody, "Country");
        countryT = a.now();
        if (country != null) country.performClick();
        idle(100);
        check("Country: the watch's sky from now", w.lm() == 6.2 && "you picked a dark country sky".equals(w.lmHow) && u.panel.isShown(), w.lm() + ", " + w.lmHow);
        screen("8_my_sky");
        setClock(est(13, 23, 22));
        double[][] g6 = geminidSwipe(12, 7, -5, false);
        check("a swipe below My sky: counted, the panel out of the way so its words show", "Geminid!".equals(text(u.resultTitle)) && !u.panel.isShown()
                && u.result.isShown() && w.count("GEM") == 5, text(u.resultTitle) + (u.panel.isShown() ? ", the panel still open" : "") + hidden(u.result));
        counted("GEM", g6);
        tally("the tally: 5 Geminids");

        say("== Pause at 11:24 PM, Go on at 11:30 PM");
        setClock(est(13, 23, 24));
        pauseT = a.now();
        u.bPause.performClick();
        idle(50);
        check("Pause: the clock stopped", w.paused() && text(u.countTitle).startsWith("Paused") && "Go on".equals(text(u.bPause))
                        && ("Paused at " + clock(pauseT) + ": this time doesn't count. Tap Go on when you're looking again.").equals(text(u.countLine)),
                text(u.countTitle) + " / " + text(u.countLine));
        setClock(est(13, 23, 30));
        goT = a.now();
        u.bPause.performClick();
        idle(50);
        long look = (goT - startT) - (goT - pauseT);
        check("Go on: going again, the pause not counted", !w.paused() && "Pause".equals(text(u.bPause))
                        && text(u.countLine).startsWith(duration(look) + " looking. Your sky: stars to 6.2, 10% cloud."),
                text(u.countLine) + " (" + duration(look) + " worked here)");
        int perHour = number(text(u.countLine), "About (\\d+) Geminids an hour expected now");
        double mine = myRate(a.now(), 6.2, 0.1);
        check("and the Geminids to expect now from that sky", Math.abs(perHour - mine) <= Math.max(1, 0.04 * mine), String.format(Locale.US, "%d, %.1f worked here", perHour, mine));
        double[] sofar = myNight(a.now());
        Matcher zm = Pattern.compile("Your Geminid ZHR so far: (\\d+) ± (\\d+) \\(the IMO's (\\d+)\\)").matcher(text(u.countZhr));
        boolean zf = zm.find();
        int zs = zf ? Integer.parseInt(zm.group(1)) : -1, ze = zf ? Integer.parseInt(zm.group(2)) : -1, zi = zf ? Integer.parseInt(zm.group(3)) : -1;
        double sofarErr = sofar[0] / Math.sqrt(sofar[3]);
        check("your ZHR so far on the tally, as the quarter hours so far give it worked here", u.countZhr.isShown() && zf
                        && Math.abs(zs - sofar[0]) <= Math.max(1, 0.03 * sofar[0]) && Math.abs(ze - sofarErr) <= Math.max(1, 0.03 * sofarErr)
                        && Math.abs(zi - sofar[2]) <= Math.max(1, 0.03 * sofar[2]),
                text(u.countZhr) + String.format(Locale.US, "; worked here %.1f ± %.1f (the IMO's %.1f) from %d Geminids", sofar[0], sofarErr, sofar[2], (int) sofar[3])
                        + hidden(u.countZhr));
        screen("9_tally");

        say("== a Geminid, 11:33 PM");
        setClock(est(13, 23, 33));
        hideWords();
        double[][] g7 = geminidSwipe(13, 9, 15, false);
        check("Geminid!", "Geminid!".equals(text(u.resultTitle)), text(u.resultTitle));
        counted("GEM", g7);
        tally("the tally: 6 Geminids");

        say("== the Sky tab left at 11:35 PM for 2 minutes: not asked about");
        setClock(est(13, 23, 35));
        hideWords();
        ctrl.pause().stop();
        setClock(est(13, 23, 37));
        ctrl.restart().start().resume();
        idle(200);
        long lookNow = w.lookingMs(a.now()), lookWorked = (a.now() - startT) - (goT - pauseT);
        check("back after 2 minutes: not asked, still looking all the while", w.on() && !"Welcome back!".equals(text(u.resultTitle)) && u.onYes == null
                && Math.abs(lookNow - lookWorked) < 3000, duration(lookNow) + " looking, " + duration(lookWorked) + " worked here");

        say("== the Sky tab left at 11:38 PM, back at 12:03 AM");
        setClock(est(13, 23, 38));
        hideWords();
        leftT = a.now();
        ctrl.pause().stop();
        check("left: when is kept", Math.abs(u.leftMs - leftT) < 2000, clock(u.leftMs));
        setClock(est(13, 24, 3));
        backT = a.now();
        ctrl.restart().start().resume();
        idle(200);
        String away = "You were away for " + duration(backT - leftT) + ". Were you still watching the sky?";
        check("back after 25 minutes: \"Were you still watching?\"", "Welcome back!".equals(text(u.resultTitle)) && away.equals(text(u.resultLine))
                && "Yes, I was".equals(text(u.bYes)) && "No, don't count it".equals(text(u.bNo)) && u.bNo.isShown(), text(u.resultTitle) + " " + text(u.resultLine));
        screen("10_welcome_back");
        long lookBefore = w.lookingMs(a.now());
        u.bNo.performClick();
        idle(50);
        long lookAfter = w.lookingMs(a.now());
        check("No: that time taken out", w.on() && !w.paused() && Math.abs((lookBefore - lookAfter) - (backT - leftT)) < 3000,
                String.format(Locale.US, "%s looking before, %s after", duration(lookBefore), duration(lookAfter)));

        say("== End, 12:05 AM: two taps");
        setClock(est(13, 24, 5));
        u.bEnd.performClick();
        idle(50);
        check("End once: \"Sure? End\", still watching", w.on() && "Sure? End".equals(text(u.bEnd)), text(u.bEnd));
        idle(4500);
        check("four seconds on: End again, still watching", w.on() && "End".equals(text(u.bEnd)), text(u.bEnd));
        u.bEnd.performClick();
        idle(50);
        endT = a.now();
        u.bEnd.performClick();
        idle(100);
        check("twice: the watch over", !w.on() && Math.abs(w.endMs - endT) < 2000, w.endMs > 0 ? clock(w.endMs) : "still on");
        float br = a.getWindow().getAttributes().screenBrightness;
        check("the screen as it was: red off (it was off before), not dimmed", !a.red && br == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                (a.red ? "red" : "not red") + ", brightness " + br);
        nightCard(w);
    }

    /** The night's card: its chart, its lines against the truth, and what it saved. */
    void nightCard(MeteorWatch.Watch w) throws Exception {
        say("== Your night");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return u.nightChart != null && u.nightSaved.startsWith("Saved");
            }
        }, 60_000);
        idle(100);
        check("\"Your night\" shows", u.panel.isShown() && "Your night".equals(text(u.panelTitle)), text(u.panelTitle));
        View first = u.panelBody.getChildCount() > 0 ? u.panelBody.getChildAt(0) : null;
        Drawable d = first instanceof ImageView ? ((ImageView) first).getDrawable() : null;
        Bitmap chart = d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : null;
        double ring = chart != null ? ring(chart, new float[]{chart.getWidth() / 2f, chart.getHeight() / 2f}, chart.getWidth() / 40f) : 0;
        check("its chart, centred on the Geminids' radiant (ringed)", chart != null && chart.getWidth() == 1000 && ring >= 0.6,
                chart == null ? "no chart" : String.format(Locale.US, "%dx%d, %.0f%% of the ring", chart.getWidth(), chart.getHeight(), 100 * ring));
        if (chart != null) Moon.save(chart, "11b_chart");
        screen("11_your_night");
        List<String> lines = new ArrayList<String>(u.nightLines);
        StringBuilder all = new StringBuilder();
        for (String l : lines) all.append(l).append(" | ");
        say("  " + all);
        int gems = 0, lone = 0, fb = 0;
        for (int i = 0; i < kinds.size(); i++) {
            if ("GEM".equals(kinds.get(i))) gems++;
            else lone++;
            if (fires.get(i)) fb++;
        }
        long look = (endT - startT) - (goT - pauseT) - (backT - leftT);
        String head = "Meteor Watch, " + day(startT) + ", " + clock(startT) + " to " + clock(endT) + " (" + duration(look) + " looking)";
        check("when, and how long you looked (the pause and the time away taken out)", lines.size() > 0 && head.equals(lines.get(0)), lines.isEmpty() ? "" : lines.get(0));
        check("your sky", all.indexOf("Your sky: stars to magnitude 6.2, a dark country sky (you picked a dark country sky), 10% cloud.") >= 0, "");
        double[] mine = myNight(endT);
        Matcher m = Pattern.compile("Geminids: (\\d+) seen\\. Your ZHR (\\d+) ± (\\d+), the IMO's (\\d+)\\.").matcher(all);
        boolean found = m.find();
        int seen = found ? Integer.parseInt(m.group(1)) : -1, zhr = found ? Integer.parseInt(m.group(2)) : -1, err = found ? Integer.parseInt(m.group(3)) : -1,
                imo = found ? Integer.parseInt(m.group(4)) : -1;
        check("the Geminids you saw", seen == gems, seen + " said, " + gems + " swiped");
        check("your ZHR against the IMO's, as the quarter hours give it worked here", found && Math.abs(zhr - mine[0]) <= Math.max(1, 0.03 * mine[0])
                        && Math.abs(err - mine[0] / Math.sqrt(mine[3])) <= Math.max(1, 0.03 * mine[0] / Math.sqrt(mine[3])) && Math.abs(imo - mine[2]) <= Math.max(1, 0.03 * mine[2]),
                String.format(Locale.US, "said %d ± %d (the IMO's %d); worked here %.1f ± %.1f (the IMO's %.1f) from %d Geminids over %.3f perfect hours",
                        zhr, err, imo, mine[0], mine[0] / Math.sqrt(mine[3]), mine[2], (int) mine[3], mine[1]));
        long[] best = bestQuarter();
        String bestLine = String.format(Locale.US, "Best 15 minutes: %s to %s, %d %s.", clock(best[0]), clock(best[0] + MeteorWatch.BLOCK_MS), best[1],
                best[1] == 1 ? "Geminid" : "Geminids");
        check("the best 15 minutes", all.indexOf(bestLine) >= 0, bestLine);
        String loneLine = lone == 1 ? "1 lone meteor (sporadic)." : lone + " lone meteors (sporadics).";
        check("the lone meteors", all.indexOf(loneLine) >= 0, loneLine);
        String fbLine = fb == 1 ? "A fireball!" : fb + " fireballs!";
        check("the fireballs", fb > 0 && all.indexOf(fbLine) >= 0, fbLine);
        check("the card saved, it says", u.nightSaved.startsWith("Saved: this card in Pictures/NightSky, and the list of your meteors in Documents/NightSky"), u.nightSaved);
        files(w, lines);
        // Back closes the card; the chip back for the next watch
        backCloses("Back closes the night's card");
        idle(16_000);
        check("the chip back for another watch", u.chip.isShown(), hidden(u.chip));
        // its panel again: the last watch and its card
        u.chip.performClick();
        idle(100);
        int n = kinds.size();
        String last = "Your last watch, " + day(startT) + ": " + (n == 1 ? "1 meteor" : n + " meteors") + ".";
        Button again = button(u.panelBody, "Its card");
        check("the panel again: your last watch, with its card", u.panel.isShown() && panelText().contains(last) && again != null, last);
        if (again != null) again.performClick();
        idle(100);
        check("Its card: the night's card again, the same lines", u.panel.isShown() && "Your night".equals(text(u.panelTitle)) && u.nightLines.equals(lines),
                text(u.panelTitle));
        backCloses("Back closes it");
    }

    /** The card's JPEG and the meteors' CSV, named for the watch's start; the CSV's rows where the meteors were drawn; no place in either. */
    void files(MeteorWatch.Watch w, List<String> lines) throws Exception {
        say("== what it saved");
        SimpleDateFormat sf = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        sf.setTimeZone(ET);
        String stamp = sf.format(new Date(w.startMs)), jpgName = "MeteorWatch_" + stamp + ".jpg", csvName = "MeteorWatch_" + stamp + "_meteors.csv";
        File jpg = null, csv = null;
        String jpgDir = "", csvDir = "";
        for (Map.Entry<Long, ContentValues> e : FakeMediaStore.rows.entrySet()) {
            String n = e.getValue().getAsString(MediaStore.MediaColumns.DISPLAY_NAME), dir = e.getValue().getAsString(MediaStore.MediaColumns.RELATIVE_PATH);
            Uri uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), e.getKey());
            if (jpgName.equals(n)) {
                jpg = FakeMediaStore.file(uri);
                jpgDir = dir;
            }
            if (csvName.equals(n)) {
                csv = FakeMediaStore.file(uri);
                csvDir = dir;
            }
        }
        Bitmap card = jpg != null ? BitmapFactory.decodeFile(jpg.getPath()) : null;
        check("the card's JPEG in Pictures/NightSky, named for the watch's start", card != null && card.getWidth() == 1080 && card.getHeight() > 1080
                && String.valueOf(jpgDir).startsWith("Pictures/NightSky"), jpgName + " in " + jpgDir + (card == null ? ": none" : ", " + card.getWidth() + "x" + card.getHeight()));
        if (card != null) Moon.save(card, "12_card");
        boolean gps = false;
        if (jpg != null) {
            ExifInterface ex = new ExifInterface(jpg.getPath());
            gps = ex.getLatLong(new float[2]) || ex.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null || ex.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) != null;
        }
        String text = csv != null ? read(csv) : "";
        String[] rows = text.split("\n");
        String header = MeteorLog.csv(new ArrayList<MeteorLog.Meteor>()).trim();
        check("the meteors' CSV in Documents/NightSky, in MeteorLog's columns, a row for each meteor", csv != null && String.valueOf(csvDir).startsWith("Documents/NightSky")
                && rows[0].equals(header) && rows.length == 1 + kinds.size(), csvName + " in " + csvDir + ": " + (rows.length - 1) + " rows, " + kinds.size() + " meteors");
        boolean kindsOk = rows.length == 1 + kinds.size(), timesOk = kindsOk, firesOk = kindsOk;
        double worst = 0;
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.S'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder got = new StringBuilder(), off = new StringBuilder();
        for (int i = 0; kindsOk && i < kinds.size(); i++) {
            String[] c = rows[i + 1].split(",", -1);
            got.append(c[3]).append(fires.get(i) ? "(" + c[15] + ")" : "").append(' ');
            kindsOk &= c[3].equals(kinds.get(i));
            firesOk &= fires.get(i) ? "-4.5".equals(c[15]) : c[15].isEmpty();
            try {
                long d = iso.parse(c[1]).getTime() - times.get(i);
                timesOk &= Math.abs(d) < 3000;
                off.append(String.format(Locale.US, "%+.1f s ", d / 1000.0));
            } catch (ParseException e) {
                timesOk = false;
                off.append(c[1]).append("? ");
            }
            double[] from = Astro.vec(Double.parseDouble(c[5]) * DEG, Double.parseDouble(c[6]) * DEG), to = Astro.vec(Double.parseDouble(c[7]) * DEG, Double.parseDouble(c[8]) * DEG);
            worst = Math.max(worst, Math.max(Astro.sep(from, ends.get(i)[0]), Astro.sep(to, ends.get(i)[1])) / DEG);
        }
        check("each row its shower as drawn (the turned one a Geminid), the fireballs brighter than Venus", kindsOk && firesOk, got.toString().trim());
        StringBuilder lag = new StringBuilder();
        for (long l : lags) lag.append(String.format(Locale.US, "%.1f ", l / 1000.0));
        check("each row's time the swipe's", timesOk, "each row's time less the swipe's: " + off.toString().trim() + "; counted here (s after the finger lifted): "
                + lag.toString().trim());
        check("each meteor where it was drawn on the sky, the way it flew (within 0.3°)", worst < 0.3, String.format(Locale.US, "the worst end %.3f° off", worst));
        String la = String.format(Locale.US, "%.2f", LAT), lo = String.format(Locale.US, "%.2f", Math.abs(LON));
        StringBuilder cardText = new StringBuilder();
        for (String l : lines) cardText.append(l).append('\n');
        check("neither holds the place: no GPS in the JPEG, no latitude or longitude in the CSV or on the card", jpg != null && !gps && csv != null
                && !header.contains("lat") && !header.contains("lon") && !text.contains(la) && !text.contains(lo) && cardText.indexOf(la) < 0 && cardText.indexOf(lo) < 0,
                (gps ? "GPS in the JPEG" : "no GPS") + "; " + header);
    }

    // ------------------------------------------------------------------------------------------------
    // the truth

    /** A meteor swiped: what it should be in the watch, when, and its ends as swiped. */
    void counted(String kind, double[][] e) {
        kinds.add(kind);
        // the moment the finger lifted, not now: the app's work on the swipe (the catch, its card) takes real time here
        times.add(upT);
        lags.add(a.now() - upT);
        ends.add(e);
        fires.add(false);
    }

    /** The tally as the truth has it. */
    void tally(String what) {
        int g = 0, l = 0, fb = 0;
        for (int i = 0; i < kinds.size(); i++) {
            if ("GEM".equals(kinds.get(i))) g++;
            else l++;
            if (fires.get(i)) fb++;
        }
        StringBuilder t = new StringBuilder(u.watch != null && u.watch.paused() ? "Paused" : "Watching");
        if (g > 0) t.append(" · ").append(g).append(' ').append(g == 1 ? "Geminid" : "Geminids");
        if (g + l == 0) t.append(" · no meteors yet");
        else if (l > 0) t.append(" · ").append(l).append(" lone");
        if (fb > 0) t.append(" · ").append(fb == 1 ? "a fireball!" : fb + " fireballs!");
        check(what, t.toString().equals(text(u.countTitle)), text(u.countTitle) + (t.toString().equals(text(u.countTitle)) ? "" : " (the truth: " + t + ")"));
    }

    /**
     * Your Geminid ZHR worked here from the truth, as the IMO counts: each quarter hour of the clock with 5 minutes' looking
     * or more and the radiant 20° up or more; each 10 s of looking worth sin h / (F r^(6.5 - LM)) of a perfect sky's hour,
     * the radiant's height then from its listed place, the darkness as picked then, a tenth of the sky clouded; from the
     * watch's start to {@code endT}. {ZHR, the perfect hours, the IMO's ZHR over the same time, the Geminids counted}.
     */
    double[] myNight(long endT) {
        double ph = 0, pred = 0;
        int counted = 0;
        long q0 = startT / MeteorWatch.BLOCK_MS * MeteorWatch.BLOCK_MS;
        for (long q = q0; q < endT; q += MeteorWatch.BLOCK_MS) {
            long from = Math.max(q, startT), to = Math.min(q + MeteorWatch.BLOCK_MS, endT);
            double bph = 0, bpred = 0;
            long lookMs = 0;
            for (long t = from; t < to; t += 10_000L) {
                long dt = Math.min(10_000L, to - t), mid = t + dt / 2;
                if (mid >= pauseT && mid < goT || mid >= leftT && mid < backT) continue;
                lookMs += dt;
                double lm = mid < countryT ? 5.0 : 6.2;
                double w = dt / 3600_000.0 * Math.sin(myRadiantAlt(mid) * DEG) * 0.9 / Math.pow(gem.r, 6.5 - lm);
                bph += w;
                bpred += w * gem.zhr(sunLon(mid));
            }
            if (lookMs < 5 * 60_000L || myRadiantAlt((from + to) / 2) < 20) continue;
            for (int i = 0; i < kinds.size(); i++) if ("GEM".equals(kinds.get(i)) && times.get(i) >= q && times.get(i) < q + MeteorWatch.BLOCK_MS) counted++;
            ph += bph;
            pred += bpred;
        }
        return new double[]{counted / ph, ph, pred / ph, counted};
    }

    /** The quarter hour with the most Geminids swiped (the first of the best): {its start, how many}. */
    long[] bestQuarter() {
        long best = 0, n = 0;
        for (long q = startT / MeteorWatch.BLOCK_MS * MeteorWatch.BLOCK_MS; q < endT; q += MeteorWatch.BLOCK_MS) {
            int c = 0;
            for (int i = 0; i < kinds.size(); i++) if ("GEM".equals(kinds.get(i)) && times.get(i) >= q && times.get(i) < q + MeteorWatch.BLOCK_MS) c++;
            if (c > n) {
                n = c;
                best = q;
            }
        }
        return new long[]{best, n};
    }

    /** The Geminids an hour from a sky this dark and this cloudy at t, worked here: the IMO's HR = ZHR sin h (1 - k) / r^(6.5 - LM). */
    double myRate(long t, double lm, double k) {
        return gem.zhr(sunLon(t)) * Math.sin(myRadiantAlt(t) * DEG) * (1 - k) / Math.pow(gem.r, 6.5 - lm);
    }

    /** How high the Geminids' radiant is at t (degrees), from its listed place (the IMO's, drifting through the shower). */
    double myRadiantAlt(long t) {
        double[] e = mul(toEnu(t), gem.radiant(sunLon(t)));
        return Math.toDegrees(Math.asin(e[2]));
    }

    /** When the Geminids are at their best this year (the IMO's activity, to ten minutes). */
    long peakMs() {
        long best = 0;
        double bz = -1;
        for (long t = est(10, 0, 0); t < est(18, 0, 0); t += 600_000L) {
            double z = gem.zhr(sunLon(t));
            if (z > bz) {
                bz = z;
                best = t;
            }
        }
        return best;
    }

    /** Orion's corner stars in the catalogue: Betelgeuse, Bellatrix, Rigel, Saiph (J2000; null if missing). */
    double[][] orionStars() {
        String[] names = {"Betelgeuse", "Bellatrix", "Rigel", "Saiph"};
        double[][] c = new double[4][];
        for (int i = 0; i < 4; i++) {
            for (int k = 0; k < cat.n; k++) if (names[i].equals(cat.name[k]) && "Ori".equals(cat.con[k])) c[i] = cat.vec(k);
        }
        return c;
    }

    /** The faintest stars a count in Orion's box gives, by the table (MeteorWatch's, stars.csv counted): between its steps. */
    static double tableLm(int n) {
        double[] mag = MeteorWatch.ORION_MAG;
        int[] cnt = MeteorWatch.ORION_COUNT;
        if (n <= cnt[0]) return n <= 0 ? mag[0] - 0.5 : mag[0];
        for (int i = 1; i < cnt.length; i++) if (n <= cnt[i]) return mag[i - 1] + (mag[i] - mag[i - 1]) * (n - cnt[i - 1]) / (double) (cnt[i] - cnt[i - 1]);
        return mag[mag.length - 1];
    }

    /** The stars in the box a sky to {@code lm} shows, by the same table. */
    static double tableCount(double lm) {
        double[] mag = MeteorWatch.ORION_MAG;
        int[] cnt = MeteorWatch.ORION_COUNT;
        if (lm <= mag[0]) return cnt[0];
        for (int i = 1; i < mag.length; i++) if (lm <= mag[i]) return cnt[i - 1] + (cnt[i] - cnt[i - 1]) * (lm - mag[i - 1]) / (mag[i] - mag[i - 1]);
        return cnt[cnt.length - 1];
    }

    /** The air the light comes through from {@code altDeg} up (Kasten and Young). */
    static double airmass(double altDeg) {
        return 1 / (Math.sin(altDeg * DEG) + 0.50572 * Math.pow(altDeg + 6.07995, -1.6364));
    }

    static String sky(double lm) {
        return lm < 4.5 ? "a city sky" : lm < 5.6 ? "a suburban sky" : "a dark country sky";
    }

    // ------------------------------------------------------------------------------------------------
    // meteors on the sky, and swipes on the screen

    /** The Geminids' radiant as their meteors fly from it at t (J2000; drawn as the sim's Geminids are). */
    double[] radiant(long t) {
        double[] zen = mul(Rot.transpose(toEnu(t)), new double[]{0, 0, 1});
        return MeteorShowers.apparentRadiant(gem.radiant(sunLon(t)), zen, gem.speed);
    }

    /**
     * A Geminid at t: beginning {@code d0}° from the radiant, at {@code paDeg}° round it from straight down toward the
     * horizon, flying straight away from it for {@code len}°: {where it began, where it ended} (J2000).
     */
    double[][] geminid(long t, double d0, double len, double paDeg) {
        double[] r = radiant(t);
        double[] zen = mul(Rot.transpose(toEnu(t)), new double[]{0, 0, 1});
        double[] down = unit(sub(scale(r, dot(r, zen)), zen)), side = cross(r, down);
        double pa = paDeg * DEG;
        double[] dir = add(scale(down, Math.cos(pa)), scale(side, Math.sin(pa)));
        double[] p0 = go(r, dir, d0 * DEG);
        double[] way = unit(sub(scale(p0, dot(r, p0)), r));
        return new double[][]{p0, go(p0, way, len * DEG)};
    }

    /** A Geminid drawn on the sky, the phone held up to it, swiped the way it flew (or backwards): its ends in the order swiped. */
    double[][] geminidSwipe(double d0, double len, double pa, boolean backwards) throws Exception {
        double[][] m = geminid(a.now(), d0, len, pa);
        double[][] s = backwards ? new double[][]{m[1], m[0]} : m;
        swipeOnSky(s);
        return s;
    }

    /**
     * A lone meteor: 10° long, its middle 50° up in the south-west, its line (either way) passing more than 20° from
     * every active shower's radiant: no shower's meteor could fly along it.
     */
    double[][] loneSwipe(Random rnd) throws Exception {
        long t = a.now();
        double lon = sunLon(t);
        double[] mid = mul(Rot.transpose(toEnu(t)), Window.enu(215, 50));
        double[] u0 = unit(cross(mid, new double[]{0, 0, 1})), v0 = cross(mid, u0);
        double[][] best = null;
        double bestClear = 0;
        for (int k = 0; k < 400; k++) {
            double pa = rnd.nextDouble() * 2 * Math.PI;
            double[] dir = add(scale(u0, Math.cos(pa)), scale(v0, Math.sin(pa)));
            double[] p0 = go(mid, dir, -5 * DEG), p1 = go(mid, dir, 5 * DEG);
            double[] n = unit(cross(p0, p1));
            double clear = 180;
            for (MeteorShowers.Shower s : MeteorShowers.ALL) {
                if (!s.active(lon)) continue;
                clear = Math.min(clear, Math.toDegrees(Math.asin(Math.min(1, Math.abs(dot(radiant(s, t), n))))));
            }
            if (clear > bestClear) {
                bestClear = clear;
                best = new double[][]{p0, p1};
            }
            if (clear > 25) break;
        }
        say(String.format(Locale.US, "  its line passes %.1f° from the nearest active radiant", bestClear));
        check("a lone meteor's line far from every active radiant (over 20°)", best != null && bestClear > 20, String.format(Locale.US, "%.1f°", bestClear));
        if (best == null) throw new AssertionError("no lone meteor");
        swipeOnSky(best);
        return best;
    }

    double[] radiant(MeteorShowers.Shower s, long t) {
        double[] zen = mul(Rot.transpose(toEnu(t)), new double[]{0, 0, 1});
        return MeteorShowers.apparentRadiant(s.radiant(sunLon(t)), zen, s.speed);
    }

    /** The phone held up so a meteor's path (J2000, in the order swiped) shows in the free sky, then swiped along it as the eye saw it. */
    void swipeOnSky(double[][] s) throws Exception {
        int[] band = band();
        aim(unit(add(s[0], s[1])), (band[0] + band[1]) / 2.0);
        float[] p = truePoint(s[0]), q = truePoint(s[1]);
        if (p == null || q == null) throw new AssertionError("the meteor isn't in front of the phone");
        band = band();
        boolean in = p[1] > band[0] && q[1] > band[0] && p[1] < band[1] && q[1] < band[1] && Math.min(p[0], q[0]) > 20 && Math.max(p[0], q[0]) < a.window.getWidth() - 20;
        say(String.format(Locale.US, "  swiped %s to %s (%.0f px; the free sky %d to %d px down)%s", xy(p), xy(q), Math.hypot(q[0] - p[0], q[1] - p[1]),
                band[0], band[1], in ? "" : " NOT IN THE FREE SKY"));
        double err = labelError();
        if (err > 0.1) say(String.format(Locale.US, "  (the window's drawing %.2f° off the truth)", err));
        float[][] pts = new float[10][];
        for (int i = 0; i < 10; i++) {
            float f = i / 9f;
            pts[i] = new float[]{p[0] + f * (q[0] - p[0]), p[1] + f * (q[1] - p[1])};
        }
        finger(pts, 0);
    }

    /** The phone held up (screen upright) so the direction c (J2000) shows on the screen's middle line, {@code y} px down. */
    void aim(double[] c, double y) throws Exception {
        for (int it = 0; it < 3; it++) {
            SkyWindow.View v = a.lastView;
            double f = v != null ? v.f : 1300, cy = v != null ? v.cy : 915;
            double[] e = mul(toEnu(a.now()), c);
            double th = Math.atan((y - cy) / f);
            double[] up = unit(new double[]{-e[0] * e[2], -e[1] * e[2], 1 - e[2] * e[2]});
            double[] ax = go(e, up, th);
            double az = (Math.toDegrees(Math.atan2(ax[0], ax[1])) + 360) % 360, alt = Math.toDegrees(Math.asin(ax[2]));
            sensors(Window.hold(az, alt, 0), 6);
            screen(null);
            float[] p = truePoint(c);
            if (p != null && a.lastView != null && Math.abs(p[1] - y) < 4 && Math.abs(p[0] - a.lastView.cx) < 4) return;
        }
    }

    /** Where a direction (J2000) truly shows on the screen now, the phone held as it is (null: behind it). */
    float[] truePoint(double[] j) {
        SkyWindow.View v = a.lastView;
        if (v == null) return null;
        SkyWindow.View truth = new SkyWindow.View(v.width, v.height, v.f, SkyWindow.viewToEnu(held));
        return onWindow(j, truth, a.now());
    }

    /** Where a direction (J2000) lands through a view at t (null: behind it). */
    static float[] onWindow(double[] j, SkyWindow.View v, long t) {
        double[] p = new double[2];
        return v.project(mul(toEnu(t), j), p) ? new float[]{(float) p[0], (float) p[1]} : null;
    }

    /** The window's free sky: under the top bar and the cards hanging from it, over the chips and tabs (window px). */
    int[] band() throws Exception {
        screen(null);
        int[] w = loc(a.window);
        int h = a.window.getHeight(), top = 0, bottom = h;
        for (View v : new View[]{a.topBar, u.column, u.panel, a.cardBox, a.findBox, a.inViewBox, a.banner, a.dock}) {
            if (v == null || !v.isShown() || v.getHeight() == 0) continue;
            int y0 = loc(v)[1] - w[1], y1 = y0 + v.getHeight();
            if (y0 < h / 3) top = Math.max(top, y1);
            else bottom = Math.min(bottom, y0);
        }
        return new int[]{top, bottom};
    }

    /** A star well up, the phone held up so it shows in the free sky, tapped: its card opens (the window's own tap). */
    void tapStar(String what) throws Exception {
        long t = a.now();
        double[] M = toEnu(t);
        int k = -1;
        for (int i = 0; i < cat.n && k < 0; i++) {
            if (cat.label(i).isEmpty() || cat.vmag[i] > 1.6) continue;
            double alt = Math.toDegrees(Math.asin(mul(M, cat.vec(i))[2]));
            if (alt > 25 && alt < 70) k = i;
        }
        if (k < 0) {
            check(what, false, "no bright star up");
            return;
        }
        int[] band = band();
        aim(cat.vec(k), (band[0] + band[1]) / 2.0);
        float[] p = onWindow(cat.vec(k), a.lastView, a.now());
        int n = u.watch != null ? u.watch.meteors.size() : 0;
        if (p != null) tap(new float[]{p[0] + 4, p[1] - 3});
        idle(200);
        String title = text(a.cardTitle);
        check(what, a.cardBox.isShown() && title.contains(cat.label(k)), cat.label(k) + ": " + title);
        check("no meteor from it", (u.watch != null ? u.watch.meteors.size() : 0) == n && !"A little longer".equals(text(u.resultTitle)), "");
        screen(null);
        a.closeCard();
        idle(50);
    }

    /** The meteor's words gone, as they go by themselves after a while (the free sky bigger for the next swipe). */
    void hideWords() throws Exception {
        if (u.resultUp && u.onYes == null) idle(MeteorWatchUi.RESULT_MS + 3500);
    }

    // ------------------------------------------------------------------------------------------------
    // a finger on the screen

    /** A finger on the screen, through the whole window (as Android sends it): down at the first point, through the others, up at the last. */
    void finger(float[][] pts, long holdMs) throws Exception {
        int[] w = loc(a.window);
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, pts[0], w);
        if (holdMs > 0) idle(holdMs);
        for (int i = 1; i < pts.length - 1; i++) {
            idle(16);
            send(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, pts[i], w);
        }
        idle(16);
        upT = a.now();
        send(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, pts[pts.length - 1], w);
        idle(60);
    }

    void tap(float[] p) throws Exception {
        finger(new float[][]{p, p}, 0);
    }

    void press(float[] p, long ms) throws Exception {
        finger(new float[][]{p, p}, ms);
    }

    void send(long down, long t, int action, float[] p, int[] w) {
        MotionEvent e = MotionEvent.obtain(down, t, action, p[0] + w[0], p[1] + w[1], 0);
        a.dispatchTouchEvent(e);
        e.recycle();
    }

    static int[] loc(View v) {
        int[] l = new int[2];
        v.getLocationInWindow(l);
        return l;
    }

    // ------------------------------------------------------------------------------------------------
    // Back, the screen, the panel's words

    /** Back as Android sends it: the window's topmost back callback, when it's Meteor Watch's (else nothing). */
    boolean back() throws Exception {
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        if (top == null || top != u.backCb) {
            say("  the topmost back callback: " + top + ", Meteor Watch's: " + u.backCb);
            return false;
        }
        top.onBackInvoked();
        idle(50);
        return true;
    }

    void backCloses(String what) throws Exception {
        boolean open = u.panel.isShown();
        boolean b = back();
        check(what, open && b && !u.panel.isShown() && u.backCb == null, (open ? "" : "no panel open; ") + (b ? "" : "Back didn't reach it"));
    }

    void open() throws Exception {
        NightRed.afterDark(app, false); // 3.12 Red after dark: this robot's checks are on the white window
        ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null;
            }
        }, 30_000);
        u = (MeteorWatchUi) touchListener(a.window);
        if (u == null) throw new AssertionError("Meteor Watch isn't on the window");
        if (!backSaid) {
            backSaid = true;
            check("Back as on the phone: predictive back on (the app targets SDK " + app.getApplicationInfo().targetSdkVersion + ")",
                    android.window.WindowOnBackInvokedDispatcher.isOnBackInvokedCallbackEnabled(a), "");
        }
        screen(null);
        idle(200);
    }

    void close() {
        ctrl.pause().stop().destroy();
    }

    /** The listener that hears the window's touches first (Meteor Watch's). */
    static Object touchListener(View v) throws Exception {
        java.lang.reflect.Field f = View.class.getDeclaredField("mListenerInfo");
        f.setAccessible(true);
        Object li = f.get(v);
        if (li == null) return null;
        java.lang.reflect.Field g = li.getClass().getDeclaredField("mOnTouchListener");
        g.setAccessible(true);
        return g.get(li);
    }

    /** Why a view isn't on the screen (empty when it is): the first of it and its parents that isn't, and what's over it. */
    String hidden(View v) {
        if (v.isShown()) return "";
        String who = "";
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (p.getVisibility() != View.VISIBLE) {
                who = name(p) + (p.getVisibility() == View.GONE ? " gone" : " invisible");
                break;
            }
        }
        if (MeteorWatchUi.shows(a.banner)) who += "; the window's Sky Hunt banner up: " + text(a.bannerTitle);
        if (MeteorWatchUi.shows(a.findBox)) who += "; Find open";
        if (MeteorWatchUi.shows(a.inViewBox)) who += "; In view open";
        if (u.panelMode != MeteorWatchUi.CLOSED) who += "; the panel open";
        if (u.counting) who += "; counting Orion";
        return " (not shown: " + who + ")";
    }

    String name(View p) {
        if (p == u.column) return "Meteor Watch's column";
        if (p == u.counter) return "the tally";
        if (p == u.result) return "the words";
        if (p == u.countZhr) return "the ZHR line";
        if (p == u.panel) return "the panel";
        if (p == a.overlay) return "the window's overlay";
        if (p instanceof TextView) return "\"" + ((TextView) p).getText() + "\"";
        return p.getClass().getSimpleName();
    }

    String panelText() {
        StringBuilder sb = new StringBuilder();
        texts(u.panelBody, sb);
        return sb.toString();
    }

    static void texts(View v, StringBuilder sb) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) sb.append(((TextView) v).getText()).append(" | ");
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), sb);
        }
    }

    /** The first shown button under {@code root} whose words (trimmed) start so, or null. */
    static Button button(View root, String start) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (root instanceof Button && ((Button) root).getText().toString().trim().startsWith(start)) return (Button) root;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                Button b = button(g.getChildAt(i), start);
                if (b != null) return b;
            }
        }
        return null;
    }

    static String text(TextView t) {
        return t.getText().toString();
    }

    static int num(TextView t) {
        try {
            return Integer.parseInt(text(t).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "About 34 an hour from your sky now": 34 (-1 if not there). */
    static int rate(String s) {
        return number(s, "About (\\d+) an hour from your sky now");
    }

    static int number(String s, String regex) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }

    static String xy(float[] p) {
        return p == null ? "(behind)" : String.format(Locale.US, "(%.0f, %.0f)", p[0], p[1]);
    }

    static String read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            return new String(b, 0, n, "UTF-8");
        } finally {
            in.close();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the window's pixels

    Bitmap renderWindow() throws Exception {
        screen(null);
        Bitmap b = Bitmap.createBitmap(a.window.getWidth(), a.window.getHeight(), Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        a.window.draw(new Canvas(b));
        return b;
    }

    /** Of the points every 2 px along p to q ({@code skip} px left at each end), the share with a gold (or the box's cyan) pixel within 3 px across. */
    static double along(Bitmap b, float[] p, float[] q, int skip, boolean gold) {
        double dx = q[0] - p[0], dy = q[1] - p[1], len = Math.hypot(dx, dy);
        if (len < 2 * skip + 4) return 0;
        double ux = dx / len, uy = dy / len;
        int n = 0, hit = 0;
        for (double s = skip; s <= len - skip; s += 2) {
            double x = p[0] + ux * s, y = p[1] + uy * s;
            if (x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight()) continue;
            n++;
            boolean got = false;
            for (int o = -3; o <= 3 && !got; o++) {
                int px = (int) Math.round(x - uy * o), py = (int) Math.round(y + ux * o);
                if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) continue;
                got = gold ? gold(b.getPixel(px, py)) : cyan(b.getPixel(px, py));
            }
            if (got) hit++;
        }
        return n == 0 ? 0 : hit / (double) n;
    }

    /** The share of 90 points round a circle of radius r about c with a gold pixel within 3 px. */
    static double ring(Bitmap b, float[] c, float r) {
        int n = 0, hit = 0;
        for (int k = 0; k < 90; k++) {
            double t = k * 4 * DEG;
            boolean got = false, any = false;
            for (int dr = -3; dr <= 3 && !got; dr++) {
                int x = (int) Math.round(c[0] + (r + dr) * Math.cos(t)), y = (int) Math.round(c[1] + (r + dr) * Math.sin(t));
                if (x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight()) continue;
                any = true;
                got = gold(b.getPixel(x, y));
            }
            if (!any) continue;
            n++;
            if (got) hit++;
        }
        return n == 0 ? 0 : hit / (double) n;
    }

    /** The app's gold (and a fireball's orange), drawn over the dark sky. */
    static boolean gold(int px) {
        int r = (px >> 16) & 255, g = (px >> 8) & 255, b = px & 255;
        return r >= 150 && g >= 110 && g < r && r - b >= 80;
    }

    /** Orion's box's cyan. */
    static boolean cyan(int px) {
        int r = (px >> 16) & 255, g = (px >> 8) & 255, b = px & 255;
        return r <= 190 && g >= 150 && b >= 170 && b - r >= 40;
    }

    // ------------------------------------------------------------------------------------------------
    // the phone in a hand, and its camera (as the Sky Window's robot has them)

    /** {@code n} readings, 25 ms apart, of a phone held at {@code trueDev}: the gyro's (its own north off) and the compass's (12° off). */
    void sensors(double[] trueDev, int n) throws Exception {
        held = trueDev;
        double decl = Locator.declination(a.place);
        double[] g = Rot.mul(SkyWindowActivity.rz(GYRO_NORTH), trueDev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
        for (int k = 0; k < n; k++) {
            long t = SystemClock.elapsedRealtimeNanos();
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(Window.quat(m)).setTimestamp(t).build());
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(game).setValues(Window.quat(g)).setTimestamp(t).build());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /** One RAW frame of the sky as the camera truly points, at the window's clock, fed in. */
    void frame(final SkyCamera cam, double[] trueDev) throws Exception {
        final int W = cam.raw.getWidth(), H = cam.raw.getHeight();
        long eNs = cam.reqNs;
        int iso = cam.reqIso;
        final long t0 = SystemClock.elapsedRealtimeNanos();
        sensors(trueDev, (int) Math.max(2, eNs / 25_000_000L + 2));
        long utc = a.now() - (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000L;
        short[] raw = new short[W * H];
        Window.dark(raw, W, H, iso, seed++);
        RehearsalSky.Setup su = new RehearsalSky.Setup();
        su.spec = cam.spec;
        su.model = cam.model;
        su.catalog = cat;
        su.latDeg = LAT;
        su.lonDeg = LON;
        su.altM = 20;
        su.camToEnu = SkyWindow.cameraToEnu(trueDev, cam.sensorOrientation);
        su.startUtcMs = utc;
        su.seed = seed++;
        su.hours = 0.05;
        RehearsalSky.Frame f = new RehearsalSky.Frame();
        f.utcStartMs = utc;
        f.exposureS = eNs / 1e9;
        f.iso = iso;
        f.focus = Double.NaN;
        java.util.Arrays.fill(f.black, 64);
        f.electronsPerLevel = 6.0 * 100 / iso;
        f.noiseSeed = seed++;
        RehearsalSky.build(su).draw(raw, f);
        cam.results.put(t0, new long[]{eNs, iso, 0});
        final ShortBuffer sb = ShortBuffer.wrap(raw);
        final boolean[] done = {false};
        cam.h.post(new Runnable() {
            @Override
            public void run() {
                cam.frame(sb, W, W, H, t0);
                synchronized (done) {
                    done[0] = true;
                    done.notifyAll();
                }
            }
        });
        synchronized (done) {
            long end = System.currentTimeMillis() + 10_000;
            while (!done[0] && System.currentTimeMillis() < end) done.wait(100);
        }
        long end = System.currentTimeMillis() + 15_000;
        while ((cam.picBusy || cam.lockBusy) && System.currentTimeMillis() < end) Thread.sleep(10);
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS);
    }

    /** How far the window's drawing is from the truth (degrees). */
    double labelError() throws Exception {
        screen(null);
        SkyWindow.View v = a.lastView;
        if (v == null) return Double.NaN;
        return Math.toDegrees(Rot.angle(Rot.mul(Rot.transpose(SkyWindow.viewToEnu(held)), v.viewToEnu)));
    }

    void screen(String name) throws Exception {
        // red at night is a layer over the whole screen; drawn here in software, its cached picture would stay the first
        // one, so every screen after Start looked the same: drawn afresh each time
        if (a.root != null && a.root.getLayerType() != View.LAYER_TYPE_NONE) a.root.destroyDrawingCache();
        Window.screenOf(a, name);
    }

    void idle(long ms) {
        ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS);
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the clock, and sums

    /** The window's clock set to t (it runs on from there with the real one). */
    static void setClock(long t) {
        SkyWindowActivity.robotAheadMs = t - System.currentTimeMillis();
    }

    /** {@code h}:{@code m} on the evening of December {@code day}, 2026, in Philadelphia (hours past 23 run into the next day). */
    static long est(int day, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2026, Calendar.DECEMBER, day, 0, 0, 0);
        return c.getTimeInMillis() + (h * 60L + m) * 60_000L;
    }

    static String clock(long t) {
        SimpleDateFormat f = new SimpleDateFormat("h:mm a", Locale.US);
        f.setTimeZone(ET);
        return f.format(new Date(t));
    }

    static String day(long t) {
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM", Locale.US);
        f.setTimeZone(ET);
        return f.format(new Date(t));
    }

    /** "Sunday, December 13": the evening a moment's night began. */
    static String nightWords(long t) {
        SimpleDateFormat f = new SimpleDateFormat("EEEE, MMMM d", Locale.US);
        f.setTimeZone(ET);
        return f.format(new Date(t - 12 * 3600_000L));
    }

    /** "2 h 10 min", "45 min". */
    static String duration(long ms) {
        long min = Math.round(ms / 60_000.0);
        return min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : min + " min";
    }

    static double sunLon(long t) {
        return MeteorShowers.solarLongitude(Astro.jdUtc(t));
    }

    static double[] toEnu(long t) {
        return Astro.j2000ToEnu(Astro.jdUtc(t), LAT * DEG, LON * DEG);
    }

    static double[] mul(double[] m, double[] v) {
        double[] o = new double[3];
        Rot.apply(m, v[0], v[1], v[2], o);
        return o;
    }

    /** Along the great circle from p the way t (at right angles to it) for {@code ang} radians. */
    static double[] go(double[] p, double[] t, double ang) {
        return add(scale(p, Math.cos(ang)), scale(t, Math.sin(ang)));
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] scale(double[] a, double k) {
        return new double[]{a[0] * k, a[1] * k, a[2] * k};
    }

    static double[] unit(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }
}
