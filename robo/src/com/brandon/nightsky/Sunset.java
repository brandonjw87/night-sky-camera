package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.EarthShadow;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunsetForecast;
import com.brandon.nightsky.processing.SunsetLook;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.sim.CloudTest;
import com.brandon.nightsky.sim.DayTest;
import com.brandon.nightsky.sim.MoonSim;
import com.brandon.nightsky.sim.SunSim;

import org.json.JSONArray;
import org.json.JSONObject;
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
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Sunset Lab and the Earth's shadow end to end (3.9), on the same simulated Pixel 10 Pro XL as the Day robot: the
 * real screens and camera code, with the 5x's RAW frames, the rotation sensor (its compass 9° off) and the twilight sky
 * simulated under them. The phone is moved round the world so the Sun is where each part needs it, now.
 * <p>
 * The Day tab's Sunset Lab card: today's sunset, when the Lab opens, the colour forecast, where its buttons go. The Lab
 * with the Sun high: the camera shut, the rules, Got it off and saying when it opens, the colour forecast from a saved
 * answer. The Sun 5° up: the bare Sun stops the 5x (the filter stays on till 3°). The Sun under 3°: burnt white at the
 * shortest exposure (said, not stopped), then dimmed by the air, metered, focused and ready; its shape measured twice,
 * a round Sun ({@link SunSim}: rounder than the textbook, no rim, no card) and the textbook's squashed one, each colour
 * drawn from {@link Refraction#outline} (a normal evening, the flattened Sun's card), each saved, in the diary; then the
 * green-flash watch: the Sun gone behind a bank on the skyline, the last light found, the slow-motion GIF saved and
 * shared, the skyline's height, the card. After sunset: the Lab says so and its THEN TURN ROUND button opens the Earth's
 * shadow, where a plain twilight sky catches nothing and one with the dark band and the pink Belt where
 * {@link EarthShadow} puts them catches both; Snap saves it. The screens are drawn to PNG.
 * <p>
 * Usage: robo/run.sh Sunset
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeMoonCamera.class, FakeSkyCamera.class})
public class Sunset {
    /** The latitude (degrees north) the phone stays at; the compass's error (degrees anticlockwise of the truth). */
    static final double LAT = 39, COMPASS = 9;
    /**
     * The Sun's light on the 5x against the filtered Sun's ({@link SimTele}'s sensitivity: 4 through a filter): bare and
     * clear, burnt white even at the shortest exposure; low and dimmed by the air, a quarter of the range there.
     */
    static final double BARE = 2e4, HAZY = 150;
    static int failed;
    static File out;
    static Application app;
    ShadowSensorManager ssm;
    Sensor rv, game, grav;
    Locator.Place place;
    int step;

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
    public void sunset() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "sunset");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));

        // the phone: main camera and the 5x; the rotation sensors and gravity
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", Window.camera(6.9f, 1.68f, 9.792f, 7.3728f, 10f, 4080, 3072));
        Shadows.shadowOf(cm).addCamera("3", Moon.camera((float) SimTele.FOCAL_MM, (float) SimTele.F_NUMBER, (float) (SimTele.W * SimTele.PITCH_UM / 1000),
                (float) (SimTele.H * SimTele.PITCH_UM / 1000), 3f));
        ssm = Shadows.shadowOf((SensorManager) app.getSystemService(Context.SENSOR_SERVICE));
        rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        grav = ShadowSensor.newInstance(Sensor.TYPE_GRAVITY);
        ssm.addSensor(rv);
        ssm.addSensor(game);
        ssm.addSensor(grav);

        // today's NOAA report as if fetched a minute ago, and no planes heard: nothing asks the network
        long now = System.currentTimeMillis();
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        app.getSharedPreferences(SolarReport.PREFS, Context.MODE_PRIVATE).edit().putString("text", DayTest.srsFor(now, c.getTimeInMillis()))
                .putLong("at", now - 60_000L).commit();
        PlaneData.fakePlanes = "{\"ac\":[],\"msg\":\"No error\",\"now\":" + now + ",\"total\":0}";
        PlaneData.fakeRoutes = "[]";

        moveTo(lonForHigh(), "the Sun high, early afternoon");
        hub();
        labHigh();
        moveTo(lonFor(5.0, true), "the Sun 5° up and setting");
        labTooHigh();
        moveTo(lonFor(2.5, true), "the Sun 2.5° up and setting");
        labLow();
        moveTo(lonFor(-2.3, false), "the Sun 2.3° below the horizon, set a few minutes ago");
        shadow();

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // where the Sun is

    /** The Sun's middle's height now at longitude {@code lon} (degrees): as seen (the textbook's bending added) or true. */
    static double sunAlt(long ms, double lon, boolean apparent) {
        double a = Astro.altitude(Astro.sunEnu(ms, LAT * Astro.DEG, lon * Astro.DEG)) / Astro.DEG;
        return apparent ? Refraction.trueToApparent(a, 1) : a;
    }

    static double sunAz(long ms, double lon) {
        return Astro.azimuth(Astro.sunEnu(ms, LAT * Astro.DEG, lon * Astro.DEG)) / Astro.DEG;
    }

    /** The longitude where the setting Sun's middle is {@code deg} up now (as seen, or true). */
    static double lonFor(double deg, boolean apparent) {
        long now = System.currentTimeMillis();
        for (double lon = -180; lon < 180; lon += 0.5) {
            if (sunAz(now, lon) < 180 || sunAz(now, lon + 0.5) < 180) continue;
            if (sunAlt(now, lon, apparent) < deg || sunAlt(now, lon + 0.5, apparent) >= deg) continue;
            double lo = lon, hi = lon + 0.5;
            for (int i = 0; i < 40; i++) {
                double m = (lo + hi) / 2;
                if (sunAlt(now, m, apparent) >= deg) lo = m;
                else hi = m;
            }
            return (lo + hi) / 2;
        }
        throw new AssertionError("no place with the setting Sun " + deg + "° up");
    }

    /** The longitude where the Sun is highest (up to 30°) in the early afternoon. */
    static double lonForHigh() {
        long now = System.currentTimeMillis();
        double best = -1e9, bestLon = 0;
        for (double lon = -180; lon < 180; lon += 1) {
            double az = sunAz(now, lon), alt = sunAlt(now, lon, false);
            if (az < 180 || az > 240) continue;
            double score = -Math.abs(alt - 30);
            if (score > best) {
                best = score;
                bestLon = lon;
            }
        }
        return bestLon;
    }

    /** The first moment after {@code from} the Sun's middle sinks through {@code deg} (as seen, or true), to the second; 0 if none in 30 hours. */
    static long sinks(double lon, long from, double deg, boolean apparent) {
        double prev = sunAlt(from, lon, apparent);
        for (long t = from + 60_000L; t < from + 30 * 3600_000L; t += 60_000L) {
            double a = sunAlt(t, lon, apparent);
            if (prev > deg && a <= deg) {
                long lo = t - 60_000L, hi = t;
                while (hi - lo > 1000) {
                    long m = (lo + hi) / 2;
                    if (sunAlt(m, lon, apparent) > deg) lo = m;
                    else hi = m;
                }
                return hi;
            }
            prev = a;
        }
        return 0;
    }

    /** Whether {@code text} has {@code prefix} and the clock at {@code ms} (to the minute either way: the app counts in whole minutes). */
    static boolean says(String text, String prefix, long ms) {
        TimeZone tz = TimeZone.getDefault();
        for (long d = -60_000L; d <= 60_000L; d += 60_000L) if (text.contains(prefix + Tonight.clock(ms + d, tz))) return true;
        return false;
    }

    /** Whether a clock to the second ("4:38:12 PM") is {@code ms}, give or take {@code tolS} seconds. */
    static boolean near(String shown, long ms, int tolS) {
        SimpleDateFormat f = new SimpleDateFormat("h:mm:ss a", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        for (int d = -tolS; d <= tolS; d++) if (f.format(new Date(ms + d * 1000L)).equals(shown)) return true;
        return false;
    }

    /** The phone moved to {@code lon} (latitude 39°N), its time zone with it, and the sunset colour forecast saved for there. */
    void moveTo(double lon, String what) throws Exception {
        long now = System.currentTimeMillis();
        place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = lon;
        place.altM = 120;
        place.accuracyM = 8;
        place.timeMs = now - 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(lon / 15))));
        colourForecast(now);
        SunGeo.View v = SunGeo.view(now, LAT, lon);
        say(String.format(Locale.US, "== at 39.0, %.3f: %s (the Sun's middle %.2f° up, %.2f° as seen, in the %s)", lon, what, v.alt,
                Refraction.trueToApparent(v.alt, 1), DayGuide.way(v.az)));
    }

    /**
     * Open-Meteo's and CAMS's answers for here and the lines toward the next sunset and sunrise, as if fetched a minute
     * ago: high cloud and some middle cloud overhead to catch the light, clear toward the Sun, a little haze.
     */
    void colourForecast(long now) throws Exception {
        SunsetForecasts.Events e = SunsetForecasts.events(LAT, place.lonDeg, now, TimeZone.getDefault());
        double[][] p = SunsetForecast.points(LAT, place.lonDeg, e.sunsetAz, e.sunriseAz);
        long h0 = (now / 3600_000L) * 3600L - 24 * 3600L;
        StringBuilder times = new StringBuilder();
        for (int k = 0; k < 72; k++) times.append(k > 0 ? "," : "").append(h0 + k * 3600L);
        String[][] wv = {{"cloud_cover", "52"}, {"cloud_cover_low", "0"}, {"cloud_cover_mid", "20"}, {"cloud_cover_high", "40"},
                {"visibility", "40000"}, {"relative_humidity_2m", "60"}, {"precipitation", "0"}};
        StringBuilder w = new StringBuilder("["), a = new StringBuilder("[");
        for (int i = 0; i < p.length; i++) {
            String id = i == 0 ? "" : "\"location_id\":" + i + ",";
            w.append(i > 0 ? "," : "").append(String.format(Locale.US, "{%s\"latitude\":%.2f,\"longitude\":%.2f,\"hourly\":{\"time\":[%s]", id, p[i][0],
                    p[i][1], times));
            for (String[] f : wv) w.append(",\"").append(f[0]).append("\":[").append(repeat(f[1], 72)).append(']');
            w.append("}}");
            a.append(i > 0 ? "," : "").append(String.format(Locale.US, "{%s\"latitude\":%.2f,\"longitude\":%.2f,\"hourly\":{\"time\":[%s],"
                    + "\"aerosol_optical_depth\":[%s]}}", id, p[i][0], p[i][1], times, repeat("0.15", 72)));
        }
        w.append(']');
        a.append(']');
        write("sunset_weather.json", w.toString());
        write("sunset_aod.json", a.toString());
        write("sunset_key.txt", SunsetForecasts.key(LAT, place.lonDeg, e));
    }

    static String repeat(String v, int n) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(v);
        return sb.toString();
    }

    static void write(String name, String text) throws Exception {
        java.nio.file.Files.write(new File(app.getFilesDir(), name).toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab's card

    void hub() throws Exception {
        say("== the Day tab's Sunset Lab card");
        ActivityController<DayActivity> ctrl = Robolectric.buildActivity(DayActivity.class).setup();
        final DayActivity d = ctrl.get();
        final TextView colour = (TextView) Moon.field(d, "sunsetColourLine");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return colour.getText().length() > 0;
            }
        }, 10_000);
        String line = text(d, "sunsetLine"), cl = colour.getText().toString();
        say("  " + line + "\n  " + cl);
        long now = System.currentTimeMillis();
        long set = sinks(place.lonDeg, now, DayGuide.RISE_DEG, false), opens = sinks(place.lonDeg, now, SunsetActivity.OPEN_DEG, true);
        check("today's sunset on the card, and which way", says(line, "Today's sunset is at ", set) && line.contains(" in the " + DayGuide.way(sunAz(set, place.lonDeg)) + "."),
                line);
        check("when the Lab opens: when the Sun is under 8° up", says(line, "The Lab opens at ", opens) && line.contains("when the Sun is under 8° up"), line);
        check("tonight's sunset colours from the saved forecast", cl.contains("sunset at ") && cl.contains("a great chance of colour"), cl);
        Window.screenOf(d, "1_day_tab");
        Day.whole(d, "1_day_tab_whole");
        String[][] goes = {{"day:sunset", SunsetActivity.class.getName()}, {"day:shadow", ShadowActivity.class.getName()}};
        for (String[] g : goes) {
            View b = d.findViewById(android.R.id.content).findViewWithTag(g[0]);
            if (b == null) {
                check(g[0] + " is there", false, "");
                continue;
            }
            b.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            Intent i = Shadows.shadowOf(d).getNextStartedActivity();
            check(g[0] + " opens " + g[1].substring(g[1].lastIndexOf('.') + 1), i != null && i.getComponent() != null && g[1].equals(i.getComponent().getClassName()),
                    i == null ? "nothing" : String.valueOf(i.getComponent()));
        }
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Sunset Lab

    /** The Sun high: the camera shut, the rules, Got it off and saying when the Lab opens; the colour forecast. */
    void labHigh() throws Exception {
        say("== the Sunset Lab with the Sun high");
        ActivityController<SunsetActivity> ctrl = Robolectric.buildActivity(SunsetActivity.class).setup();
        final SunsetActivity a = ctrl.get();
        final TextView fc = (TextView) Moon.field(a, "forecastText");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return fc.getText().toString().contains("Open-Meteo");
            }
        }, 10_000);
        Button agree = (Button) Moon.field(a, "agree");
        String sun = text(a, "sunLine"), rules = Day.texts((View) Moon.field(a, "safetyBox")), f = fc.getText().toString();
        long now = System.currentTimeMillis();
        long opens = sinks(place.lonDeg, now, SunsetActivity.OPEN_DEG, true), set = sinks(place.lonDeg, now, DayGuide.RISE_DEG, false);
        say("  " + sun + "\n  " + agree.getText() + "\n  " + f.replace("\n\n", "\n  "));
        check("the Sun's height as the robot has it", Math.abs(a.appAlt - sunAlt(now, place.lonDeg, true)) < 0.05 && a.appAlt > SunsetActivity.OPEN_DEG,
                String.format(Locale.US, "%.2f°", a.appAlt));
        check("the camera shut, its picture hidden, the rules showing", Moon.field(a, "camera") == null && !a.agreed
                && ((View) Moon.field(a, "cameraBox")).getVisibility() == View.GONE && ((View) Moon.field(a, "safetyBox")).getVisibility() == View.VISIBLE, "");
        check("the rules: never through the zoom, open under 8°, the filter till 3°, kids with a grown-up", rules.contains("Never look at the Sun")
                && rules.contains("under 8° up") && rules.contains("Until it's under 3°") && rules.contains("grown-up"), "");
        check("Got it is off, and says when the Lab opens", !agree.isEnabled() && says(agree.getText().toString(), "The Lab opens at ", opens),
                agree.getText().toString());
        check("the Sun's line: how high, when the Lab opens, when it sets", sun.startsWith("The Sun is ") && says(sun, "The Lab opens at ", opens)
                && says(sun, "it sets at ", set), sun);
        check("SUNSET COLOURS: the saved forecast's sunset and sunrise, credited", f.contains("sunset at ") && f.contains("a great chance of colour")
                && f.contains("sunrise at ") && f.contains("Open-Meteo") && f.contains("CAMS"), "");
        Window.screenOf(a, "2_lab_sun_high");
        Day.whole(a, "2_lab_sun_high_whole");
        // tapped anyway: nothing opens
        agree.performClick();
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        TextureView tv = (TextureView) Moon.field(a, "texture");
        check("Got it tapped anyway: still shut", !a.agreed && Moon.field(a, "camera") == null && tv.getSurfaceTextureListener() == null
                && ((View) Moon.field(a, "cameraBox")).getVisibility() == View.GONE, "");
        ctrl.pause().stop().destroy();
    }

    /** The Sun 5° up: the camera may open, but the bare Sun stops it (the filter stays on till 3°). */
    void labTooHigh() throws Exception {
        say("== the Sunset Lab, the Sun 5° up: no filter");
        ActivityController<SunsetActivity> ctrl = Robolectric.buildActivity(SunsetActivity.class).setup();
        final SunsetActivity a = ctrl.get();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        Button agree = (Button) Moon.field(a, "agree");
        String sun = text(a, "sunLine");
        long bareAt = sinks(place.lonDeg, System.currentTimeMillis(), SunsetActivity.BARE_DEG, true);
        say("  " + sun);
        check("Got it is on: the Sun is under 8°", agree.isEnabled() && agree.getText().toString().startsWith("Got it"), agree.getText().toString());
        check("the filter stays on till it's under 3°, and when that is", sun.contains("Keep the solar filter on till it's under 3°") && says(sun, "(at ", bareAt), sun);
        agree.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        MoonCamera cam = open(a);
        check("agreed: the 5x opened in its sunset mode, from its shortest exposure, not allowed to see the Sun bare", cam != null
                && cam.target == MoonCamera.SUNSET && cam.lens != null && "3".equals(cam.lens.openId) && !cam.bareOk && cam.atShortest(), "");
        if (cam == null) throw new AssertionError("no camera");
        tilt();
        SunGeo.View v = SunGeo.view(System.currentTimeMillis(), LAT, place.lonDeg);
        SimTele tele = new SimTele(cam, SunSim.make(v, cam.upPa(), cam.arcsecPerPx, 4, null), BARE);
        int n = 0;
        for (; n < 30 && !cam.tooBright; n++) {
            if (!tele.frame()) break;
            ShadowLooper.idleMainLooper(33, TimeUnit.MILLISECONDS);
            tele.barrier();
        }
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        String warn = Day.texts((View) Moon.field(a, "warnBox"));
        say("  " + warn.replace("\n", " / "));
        check("the bare Sun stopped the 5x within a few frames", cam.tooBright && n <= MoonCamera.BARE_FRAMES + 4, n + " frames");
        check("the camera closed, its picture hidden, the warning and the rules again", Moon.field(a, "camera") == null && cam.closed && !a.agreed
                && ((View) Moon.field(a, "cameraBox")).getVisibility() == View.GONE && ((View) Moon.field(a, "warnBox")).getVisibility() == View.VISIBLE
                && ((View) Moon.field(a, "safetyBox")).getVisibility() == View.VISIBLE, "");
        check("it says why, and to wait till 3° or put the filter back", warn.contains("CAMERA STOPPED") && warn.contains("too high to point the 5x at it bare")
                && warn.contains("Put the solar filter back on, or wait till the Sun is under 3°"), "");
        Window.screenOf(a, "3_lab_5deg_bare_stopped");
        ctrl.pause().stop().destroy();
    }

    /** The Sun under 3°: bare, burnt white then dimmed by the air; ready; its shape twice; the green-flash watch. */
    void labLow() throws Exception {
        say("== the Sunset Lab, the Sun under 3°: bare");
        ActivityController<SunsetActivity> ctrl = Robolectric.buildActivity(SunsetActivity.class).setup();
        final SunsetActivity a = ctrl.get();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        Button agree = (Button) Moon.field(a, "agree");
        final TextView status = (TextView) Moon.field(a, "status");
        String sun = text(a, "sunLine");
        say("  " + sun);
        check("open, and the 5x may look at it bare", agree.isEnabled() && sun.contains("It's under 3°: the 5x can look at it bare now"), sun);
        agree.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        final MoonCamera cam = open(a);
        check("agreed: the 5x opened in its sunset mode, allowed to see the low Sun bare", cam != null && cam.target == MoonCamera.SUNSET && cam.bareOk, "");
        if (cam == null) throw new AssertionError("no camera");
        tilt();
        final Button shapeBtn = (Button) Moon.field(a, "shapeBtn"), watchBtn = (Button) Moon.field(a, "watchBtn");

        // a clear evening: still burnt white at the shortest exposure; said, not stopped
        SunGeo.View v = SunGeo.view(System.currentTimeMillis(), LAT, place.lonDeg);
        MoonSim round = SunSim.make(v, cam.upPa(), cam.arcsecPerPx, 4, null);
        round.smoothBlur = true;
        SimTele tele = new SimTele(cam, round, BARE);
        int n = frames(tele, 60, new Until() {
            @Override
            public boolean done() {
                return cam.burnt && status.getText().toString().startsWith("Too bright to measure yet");
            }
        });
        say("  " + n + " frames: " + status.getText());
        check("burnt white at the shortest exposure: too bright to measure yet, and says so", n > 0 && cam.burnt, status.getText().toString());
        check("  not stopped: the camera still open, its buttons off", !cam.tooBright && Moon.field(a, "camera") == cam && !shapeBtn.isEnabled()
                && !watchBtn.isEnabled(), "");
        Window.screenOf(a, "4_lab_too_bright");

        // the air dims it: metered up from the shortest, focused, ready
        tele = next(tele, round, HAZY);
        n = frames(tele, 900, new Until() {
            @Override
            public boolean done() {
                return cam.stage == MoonCamera.Stage.READY && status.getText().toString().startsWith("Ready");
            }
        });
        frames(tele, 6, null);
        say(String.format(Locale.US, "  %d frames to ready: %s, %s", n, cam.exposure, status.getText()));
        check("the dimmed Sun found, metered and focused: ready", n > 0 && cam.stage == MoonCamera.Stage.READY && !cam.burnt && !cam.atShortest(),
                n + " frames, " + cam.exposure);
        check("  its buttons on: measure its shape, watch for the green flash", shapeBtn.isEnabled() && watchBtn.isEnabled() && watchBtn.getVisibility() == View.VISIBLE,
                status.getText().toString());
        Window.screenOf(a, "5_lab_ready");

        // its shape: a round Sun, no air drawn into it
        say("== its shape: a round Sun");
        Shape r = shape(a, cam, tele, "6_lab_round_result");
        check("the round Sun measured round, against the textbook's squash", r.ratio > 0.985 && r.textbook < SunsetActivity.FLAT,
                String.format(Locale.US, "%.4f against %.4f", r.ratio, r.textbook));
        check("  and no green rim", Math.abs(r.gr) < 1.5, String.format(Locale.US, "%.2f\"", r.gr));
        check("  the headline: how squashed", r.head.equals(Math.round(Math.max(0, 100 * (1 - r.ratio))) + "% squashed"), r.head);
        check("  its words: rounder than the textbook (warm air bending it less)", r.story.contains("the textbook says") && r.story.contains("less than the textbook"),
                r.squash);
        check("  no green rim claimed for it", !r.story.contains("a green rim on top"), r.rim);
        check("  in the diary, as the headline says", r.diary.startsWith(r.head + " at "), r.diary);
        check("  not the flattened Sun's card", !Hunt.load(app).caught.containsKey("sunset:flat"), "");

        // the textbook's Sun: each colour bent as the air bends it
        say("== its shape: the textbook's Sun");
        v = SunGeo.view(System.currentTimeMillis(), LAT, place.lonDeg);
        tele = next(tele, textbookSun(v, cam.upPa(), cam.arcsecPerPx), HAZY);
        frames(tele, 30, null);
        check("still ready", cam.stage == MoonCamera.Stage.READY && shapeBtn.isEnabled(), status.getText().toString());
        Shape b = shape(a, cam, tele, "7_lab_textbook_result");
        check("the textbook's Sun measured as squashed as the textbook says", Math.abs(b.ratio - b.textbook) <= SunsetLook.SQUASH_OK && b.ratio <= SunsetActivity.FLAT,
                String.format(Locale.US, "%.4f against %.4f", b.ratio, b.textbook));
        check("  its words: a normal evening", b.story.contains("a normal evening"), b.squash);
        check("  the green image above the red by about the textbook's", Math.abs(b.gr - b.grText) <= Math.max(1.5, 0.25 * b.grText),
                String.format(Locale.US, "%.2f\" against %.2f\"", b.gr, b.grText));
        check("  in the diary, as the headline says", b.diary.startsWith(b.head + " at "), b.diary);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("sunset:flat");
            }
        }, 10_000);
        SkyHunt h = Hunt.load(app);
        check("  caught for Sky Hunt: the flattened Sun", h.caught.containsKey("sunset:flat"), h.caught.keySet().toString());
        say("  (the green rim's card " + (h.caught.containsKey("sunset:greenrim") ? "caught too" : "not caught") + ")");

        watch(a, cam, tele);
        ctrl.pause().stop().destroy();
    }

    /** What a shape measurement showed: the app's logged numbers, the headline, the words, the diary's line. */
    static final class Shape {
        double ratio = Double.NaN, textbook = Double.NaN, gr = Double.NaN, grText = Double.NaN;
        String head = "", story = "", squash = "", rim = "", diary = "";
    }

    Shape shape(final SunsetActivity a, final MoonCamera cam, SimTele tele, String shot) throws Exception {
        Shape s = new Shape();
        ShadowLog.clear();
        ((Button) Moon.field(a, "shapeBtn")).performClick();
        int n = frames(tele, 200, new Until() {
            @Override
            public boolean done() {
                return cam.burst == null && Moon.field(a, "job") != null;
            }
        });
        check("two seconds of frames taken", n >= SunsetActivity.SHAPE_FRAMES && n < SunsetActivity.SHAPE_FRAMES + 15, n + " frames");
        long t0 = System.currentTimeMillis();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "job") == null;
            }
        }, 300_000);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "saved") != null;
            }
        }, 20_000);
        say(String.format(Locale.US, "  stacked and measured in %.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        for (ShadowLog.LogItem li : ShadowLog.getLogsForTag("NightSky")) {
            if (li.msg == null || !li.msg.startsWith("sunset: ")) continue;
            say("  " + li.msg);
            Matcher m = Pattern.compile("ratio (\\S+) \\(textbook (\\S+)\\), G-R (\\S+)\" \\((\\S+)\"\\)").matcher(li.msg);
            if (m.find()) {
                s.ratio = Double.parseDouble(m.group(1));
                s.textbook = Double.parseDouble(m.group(2));
                s.gr = Double.parseDouble(m.group(3));
                s.grText = Double.parseDouble(m.group(4));
            }
        }
        View box = (View) Moon.field(a, "resultBox");
        s.story = Day.texts(box);
        Matcher hm = Pattern.compile("(?m)^(\\d+% squashed)$").matcher(s.story);
        if (hm.find()) s.head = hm.group(1);
        Matcher sm = Pattern.compile("The air has squashed[^\n]*").matcher(s.story);
        if (sm.find()) s.squash = sm.group();
        Matcher rm = Pattern.compile("Air bends green light[^\n]*").matcher(s.story);
        if (rm.find()) s.rim = rm.group();
        say("  " + s.head + " · " + s.squash + "\n  " + s.rim);
        check("  the result shown: the headline, the photo and its outline, the textbook's line", box.getVisibility() == View.VISIBLE && !s.head.isEmpty()
                && s.story.contains("Dashed: a round Sun as wide as yours") && s.story.contains("the textbook says"), "");
        Uri u = (Uri) Moon.field(a, "saved");
        String name = u == null ? null : FakeMediaStore.name(u);
        File f = u == null ? null : FakeMediaStore.file(u);
        Bitmap jpg = f == null ? null : BitmapFactory.decodeFile(f.getPath());
        check("  saved: a Sunset_ photo in Pictures", name != null && name.startsWith("Sunset_") && name.endsWith(".jpg") && jpg != null && jpg.getWidth() > 200,
                name + (jpg == null ? "" : " " + jpg.getWidth() + "x" + jpg.getHeight()));
        JSONArray d = diary();
        JSONObject e = d.length() > 0 ? d.getJSONObject(0) : new JSONObject();
        s.diary = e.optString("what");
        check("  in the diary: a sunset", "sunset".equals(e.optString("kind")) && Day.texts((View) Moon.field(a, "diaryText")).contains(s.diary), s.diary);
        Window.screenOf(a, shot);
        Day.whole(a, shot + "_whole");
        return s;
    }

    /** The green-flash watch: the Sun in view, then gone behind a bank on the skyline; the last light, the GIF, the card. */
    void watch(final SunsetActivity a, final MoonCamera cam, SimTele tele) throws Exception {
        say("== the green-flash watch");
        final Button w = (Button) Moon.field(a, "watchBtn");
        final TextView status = (TextView) Moon.field(a, "status");
        Map<Long, android.content.ContentValues> rows = FakeMediaStore.rows;
        int rows0 = rows.size();
        ShadowLog.clear();
        w.performClick();
        frames(tele, 100, null);
        check("watching: every frame kept, the screen says hold still", cam.burst != null && cam.burst.watch && "Stop watching".equals(w.getText().toString())
                && status.getText().toString().startsWith("Watching the last of the Sun"), status.getText().toString());
        Window.screenOf(a, "8_lab_watching");
        // a screenshot runs the queued tasks and moves the clock on: more of the Sun, so the frames the watch reads are all after it
        frames(tele, 100, null);
        // it sets: gone behind a bank of cloud on the skyline, all at once
        long gone = System.currentTimeMillis();
        SunGeo.View vg = SunGeo.view(gone, LAT, place.lonDeg);
        double top = Refraction.trueToApparent(vg.alt + vg.radius, 1);
        tele.X = -1e5;
        int n = frames(tele, 200, new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "job") != null;
            }
        });
        check("the watch ends by itself a second and a half after the Sun has gone", n > MoonCamera.WATCH_LOST && n < MoonCamera.WATCH_LOST + 20, n + " frames");
        long t0 = System.currentTimeMillis();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "job") == null;
            }
        }, 300_000);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        say(String.format(Locale.US, "  read and the GIF made in %.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        for (ShadowLog.LogItem li : ShadowLog.getLogsForTag("NightSky")) {
            if (li.msg != null && (li.msg.startsWith("green flash") || li.msg.startsWith("the GIF"))) say("  " + li.msg + (li.throwable != null ? " (" + li.throwable + ")" : ""));
        }
        ViewGroup box = (ViewGroup) Moon.field(a, "resultBox");
        String story = Day.texts(box);
        say("  " + story.replace("\n", "\n  "));
        check("the result: the last of the Sun, gone, slowed down and saved", box.getVisibility() == View.VISIBLE && story.contains("The last of the Sun")
                && story.contains("Gone!") && story.contains("Four times slower than life: saved in Pictures/NightSky."), "");
        check("  no green this time: the last light stayed red", story.contains("No green this time: the last light stayed red") && !story.contains("GREEN FLASH"), "");
        Matcher m1 = Pattern.compile("The last of it went at (\\d{1,2}:\\d\\d:\\d\\d [AP]M)\\.").matcher(story);
        boolean f1 = m1.find();
        check("  when the last of it went: when it went behind the bank", f1 && near(m1.group(1), gone, 3), f1 ? m1.group(1) : "not said");
        Matcher m2 = Pattern.compile("The almanac's sunset was (\\d{1,2}:\\d\\d:\\d\\d [AP]M): yours came (.+?) earlier\\.").matcher(story);
        long set = sinks(place.lonDeg, gone, DayGuide.RISE_DEG, false);
        boolean f2 = m2.find();
        check("  against the almanac's sunset: earlier", f2 && near(m2.group(1), set, 60), f2 ? m2.group(1) + ", " + m2.group(2) + " earlier" : "not said");
        Matcher m3 = Pattern.compile("So your skyline stands ([0-9.]+)° up").matcher(story);
        boolean sk = m3.find();
        check("  the skyline's height: where the Sun's top edge was when it went", sk && Math.abs(Double.parseDouble(m3.group(1)) - top) < 0.03,
                (sk ? m3.group(1) : "not said") + String.format(Locale.US, " against %.3f°", top));
        // the GIF
        Uri gif = null;
        for (Map.Entry<Long, android.content.ContentValues> e : rows.entrySet()) {
            String nm = e.getValue().getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            if (nm != null && nm.startsWith("Sunset_") && nm.endsWith("_last.gif")) {
                gif = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), e.getKey());
            }
        }
        File gf = gif == null ? null : FakeMediaStore.file(gif);
        int[] g = gf == null ? null : gif(java.nio.file.Files.readAllBytes(gf.toPath()));
        check("  the GIF saved: Sunset_..._last.gif, 360 px square, the last 3.5 seconds at a quarter speed", rows.size() > rows0 && g != null && g[0] == 360
                && g[1] == 360 && g[2] == SunsetActivity.GIF_FRAMES && g[3] == SunsetActivity.GIF_CS && g[4] == SunsetActivity.GIF_CS,
                g == null ? "none" : String.format(Locale.US, "%dx%d, %d frames, %d to %d hundredths", g[0], g[1], g[2], g[3], g[4]));
        ImageView iv = null;
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof ImageView) iv = (ImageView) box.getChildAt(i);
        say("  the GIF on the screen: " + (iv == null ? "no view" : iv.getDrawable() == null ? "a view with nothing in it (Robolectric can't decode it; the app said so and went on)"
                : "playing (" + iv.getDrawable().getClass().getSimpleName() + ")"));
        JSONArray d = diary();
        JSONObject e0 = d.length() > 0 ? d.getJSONObject(0) : new JSONObject();
        check("  in the diary: the watch, the last light and the skyline", "watch".equals(e0.optString("kind")) && e0.optString("what").startsWith("the last light, skyline "),
                e0.optString("what"));
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("sunset:last");
            }
        }, 10_000);
        SkyHunt h = Hunt.load(app);
        check("  caught for Sky Hunt: the last of the Sun (and no green flash)", h.caught.containsKey("sunset:last") && !h.caught.containsKey("sunset:greenflash"),
                h.caught.keySet().toString());
        Window.screenOf(a, "9_lab_last_light");
        Day.whole(a, "9_lab_last_light_whole");
        Button share = Moon.button(box, "Share the GIF");
        if (share != null) share.performClick();
        Intent sent = Moon.sent(Shadows.shadowOf(a).getNextStartedActivity());
        Uri stream = sent == null ? null : (Uri) sent.getParcelableExtra(Intent.EXTRA_STREAM);
        String streamName = stream == null ? null : FakeMediaStore.name(stream);
        check("  Share the GIF sends it", share != null && share.isEnabled() && "image/gif".equals(sent == null ? null : sent.getType()) && streamName != null
                && streamName.endsWith("_last.gif"), sent == null ? "nothing sent" : sent.getType() + " " + streamName);
    }

    /** The Lab's diary, newest first (empty when nothing's been written). */
    static JSONArray diary() throws Exception {
        String s = new Prefs(app).sunsetLog();
        return new JSONArray(s.isEmpty() ? "[]" : s);
    }

    /** A GIF's {width, height, frames, shortest and longest delay (hundredths)}, read block by block; null if it isn't one. */
    static int[] gif(byte[] g) {
        if (g.length < 13 || g[0] != 'G' || g[1] != 'I' || g[2] != 'F') return null;
        int w = (g[6] & 255) | (g[7] & 255) << 8, h = (g[8] & 255) | (g[9] & 255) << 8, p = 13, frames = 0, lo = Integer.MAX_VALUE, hi = 0;
        if ((g[10] & 0x80) != 0) p += 3 << ((g[10] & 7) + 1);
        while (p < g.length) {
            int b = g[p] & 255;
            if (b == 0x3B) break;
            if (b == 0x21) {
                if ((g[p + 1] & 255) == 0xF9) {
                    int delay = (g[p + 4] & 255) | (g[p + 5] & 255) << 8;
                    lo = Math.min(lo, delay);
                    hi = Math.max(hi, delay);
                }
                p += 2;
            } else if (b == 0x2C) {
                frames++;
                int flags = g[p + 9] & 255;
                p += 10;
                if ((flags & 0x80) != 0) p += 3 << ((flags & 7) + 1);
                p++;
            } else {
                return null;
            }
            while (p < g.length && g[p] != 0) p += (g[p] & 255) + 1;
            p++;
        }
        return new int[]{w, h, frames, frames > 0 ? lo : 0, hi};
    }

    /** The camera's picture handed over (the robot phone has no preview), and the camera it opened. */
    MoonCamera open(SunsetActivity a) throws Exception {
        TextureView tv = (TextureView) Moon.field(a, "texture");
        TextureView.SurfaceTextureListener l = tv.getSurfaceTextureListener();
        if (l == null) return null;
        l.onSurfaceTextureAvailable(null, 1080, 1440);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        return (MoonCamera) Moon.field(a, "camera");
    }

    /** The phone held up, tilted a little (the gravity sensor). */
    void tilt() {
        float[] g = {(float) (9.8 * Math.sin(Math.toRadians(8))), (float) (9.8 * Math.cos(Math.toRadians(8))), 0f};
        ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(grav).setValues(g).setTimestamp(SystemClock.elapsedRealtimeNanos()).build());
    }

    /** Another Sun in the 5x, where the hand has it now. */
    static SimTele next(SimTele old, MoonSim sim, double sensitivity) {
        SimTele t = new SimTele(old.cam, sim, sensitivity);
        t.X = old.X;
        t.Y = old.Y;
        t.rot = old.rot;
        return t;
    }

    /**
     * The low Sun as the textbook's air bends it, as the 5x sees it (a {@link MoonSim} face): each colour's outline from
     * {@link Refraction#outline} at the Sun's true height, lifted by its own bending (the green a few arcseconds above
     * the red), darker toward its edge and toward its bottom (the longer path through the air), the zenith where the
     * picture's up and the Sun's parallactic angle put it. As sim/SunsetTest draws its pictures, on the camera's sensor.
     */
    static MoonSim textbookSun(final SunGeo.View v, double upPa, double arcsecPerPx) {
        final double rr = v.radius * 3600, eye = Refraction.trueToApparent(v.alt, 1), app = Math.max(0, eye);
        final double[] nms = {Refraction.RED_NM, Refraction.GREEN_NM, Refraction.BLUE_NM};
        final double[] level = {1.0, 0.6, 0.25}, limb = {0.45, 0.55, 0.65};
        final double[] dim = {1.1 * Math.exp(-app / 1.2), 1.5 * Math.exp(-app / 1.2), 2.0 * Math.exp(-app / 1.2)};
        double t = Math.toRadians(v.q - upPa);
        final double zs = Math.sin(t), zc = Math.cos(t);
        return new MoonSim(rr / arcsecPerPx, upPa, 4, arcsecPerPx, new MoonSim.Face() {
            @Override
            public float[][] draw(int T, double scale) {
                float[][] o = new float[3][T * T];
                double half = T / 2.0, sc = rr / scale;
                for (int c = 0; c < 3; c++) {
                    Outline d = new Outline(Refraction.outline(v.alt, v.radius, 1, nms[c], 720), (Refraction.trueToApparent(v.alt, 1, nms[c]) - eye) * 3600);
                    for (int j = 0; j < T; j++) {
                        for (int i = 0; i < T; i++) {
                            double u = (i - half + 0.5) * sc, w = -(j - half + 0.5) * sc;
                            // to the sky's frame (arcseconds): along the horizon, and up toward the zenith
                            double x = u * zc + w * zs, y = -u * zs + w * zc;
                            double[] in = d.at(x, y, sc, limb[c]);
                            if (in[0] <= 0) continue;
                            double fall = Math.pow(10, -0.4 * dim[c] * (d.top + d.lift - y) / Math.max(1, d.top - d.bottom));
                            o[c][j * T + i] = (float) (in[0] * level[c] * in[1] * fall);
                        }
                    }
                }
                return o;
            }
        });
    }

    /** One colour's Sun: an outline (arcseconds round its own middle, y up), lifted by {@code lift} (sim/SunsetTest's Disk). */
    static final class Outline {
        final double ox, oy, top, bottom, lift;
        final double[] r = new double[3600];

        Outline(double[] line, double lift) {
            this.lift = lift;
            int n = line.length / 2;
            double sx = 0, sy = 0, t = -1e9, b = 1e9;
            for (int i = 0; i < n; i++) {
                sx += line[2 * i];
                sy += line[2 * i + 1];
                t = Math.max(t, line[2 * i + 1]);
                b = Math.min(b, line[2 * i + 1]);
            }
            ox = sx / n;
            oy = sy / n;
            top = t;
            bottom = b;
            for (int k = 0; k < 3600; k++) {
                double a = 2 * Math.PI * k / 3600, dx = Math.cos(a), dy = Math.sin(a), best = -1;
                // where the ray from the middle leaves the outline
                for (int i = 0, j = n - 1; i < n; j = i++) {
                    double ax = line[2 * j] - ox, ay = line[2 * j + 1] - oy, bx = line[2 * i] - ox, by = line[2 * i + 1] - oy;
                    double ex = bx - ax, ey = by - ay, den = dx * ey - dy * ex;
                    if (Math.abs(den) < 1e-12) continue;
                    double tt = (ax * ey - ay * ex) / den, uu = (ax * dy - ay * dx) / den;
                    if (uu < 0 || uu > 1 || tt <= 0) continue;
                    best = Math.max(best, tt);
                }
                r[k] = best;
            }
        }

        /** How much of a sample (its middle at x, y, {@code sc} wide) is inside, and the limb's darkening there. */
        double[] at(double x, double y, double sc, double limb) {
            double dx = x - ox, dy = y - lift - oy, rho = Math.hypot(dx, dy), a = Math.atan2(dy, dx);
            double edge = r[(int) Math.round((a < 0 ? a + 2 * Math.PI : a) / (2 * Math.PI) * 3600) % 3600];
            double cover = Math.max(0, Math.min(1, 0.5 + (edge - rho) / sc)), q = Math.min(1, rho / edge);
            return new double[]{cover, 1 - limb * (1 - Math.sqrt(1 - q * q))};
        }
    }

    // ------------------------------------------------------------------------------------------------
    // after sunset: the Earth's shadow

    void shadow() throws Exception {
        say("== after sunset: the Lab");
        ActivityController<SunsetActivity> lc = Robolectric.buildActivity(SunsetActivity.class).setup();
        SunsetActivity lab = lc.get();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        long now = System.currentTimeMillis();
        String sun = text(lab, "sunLine");
        Button agree = (Button) Moon.field(lab, "agree");
        say("  " + sun + "\n  " + agree.getText());
        check("the Lab after sunset: when it set, and turn round", says(sun, "The Sun set at ", sinks(place.lonDeg, now - 2 * 3600_000L, DayGuide.RISE_DEG, false))
                && sun.contains("Turn round: the Earth's shadow is rising"), sun);
        check("  the camera stays shut: Got it off", !agree.isEnabled() && Moon.field(lab, "camera") == null, agree.getText().toString());
        Window.screenOf(lab, "10_lab_after_sunset");
        View turn = lab.findViewById(android.R.id.content).findViewWithTag("sunset:shadow");
        if (turn != null) turn.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Intent i = Shadows.shadowOf(lab).getNextStartedActivity();
        check("THEN TURN ROUND's button opens the Earth's shadow", i != null && i.getComponent() != null
                && ShadowActivity.class.getName().equals(i.getComponent().getClassName()), i == null ? "nothing" : String.valueOf(i.getComponent()));
        lc.pause().stop().destroy();

        say("== the Earth's shadow and the Belt of Venus");
        ActivityController<ShadowActivity> sc = Robolectric.buildActivity(ShadowActivity.class).setup();
        final ShadowActivity a = sc.get();
        Day.layout(a);
        // the main camera as the simulated skies' (68° tall), held up 8° opposite the Sun
        final int w = CloudTest.W, h = CloudTest.H;
        a.fovLong = 2 * Math.toDegrees(Math.atan(h / 2.0 / CloudTest.F));
        double[] s0 = Astro.sunEnu(System.currentTimeMillis(), LAT * Astro.DEG, place.lonDeg * Astro.DEG);
        double[] trueDev = Window.hold(Astro.azimuth(s0) / Astro.DEG + 180, 8, 0);
        rotation(trueDev, 6);
        EarthShadow.View ev = EarthShadow.at(LAT, place.lonDeg, System.currentTimeMillis());
        String sl = a.sunLine.getText().toString();
        say("  " + sl);
        check("the phone's pose read", a.viewToEnu != null, "");
        check("its line: turn round, which way, how high the dark band is", sl.startsWith("Turn round and face " + DayGuide.way(ev.az))
                && sl.contains(Math.max(1, Math.round(ev.shadowTop)) + "° high"), sl);
        SkyWindow.View truth = new SkyWindow.View(w, h, CloudTest.F, SkyWindow.viewToEnu(trueDev));
        // a plain twilight sky: nothing
        for (int k = 0; k < 2; k++) shadowFrame(a, twilight(truth, false, 80 + k), trueDev);
        EarthShadow.Look k0 = a.look;
        say("  plain: " + show(k0) + " · " + a.seenLine.getText());
        check("a plain twilight sky: neither band, nothing caught", k0 != null && !k0.shadow && !k0.belt && !a.shadowCaught && !a.beltCaught
                && a.status.getText().toString().startsWith("Looking"), a.seenLine.getText().toString());
        Window.screenOf(a, "11_shadow_plain_sky");
        // the dark band up to where the app says its edge is, and the pink Belt above it
        int[] px = null;
        for (int k = 0; k < 3; k++) shadowFrame(a, px = twilight(truth, true, 90 + k), trueDev);
        EarthShadow.Look k1 = a.look;
        say("  bands: " + show(k1) + " · " + a.seenLine.getText());
        check("the Earth's shadow and the Belt of Venus seen", k1 != null && k1.shadow && k1.belt, show(k1));
        check("  both caught after two checks running, and it says so", a.shadowCaught && a.beltCaught && a.status.getText().toString().startsWith("Seen!")
                && a.seenLine.getText().toString().startsWith("Caught: the Earth's shadow"), a.seenLine.getText().toString());
        waitFor(new Until() {
            @Override
            public boolean done() {
                SkyHunt hh = Hunt.load(app);
                return hh.caught.containsKey("sunset:shadow") && hh.caught.containsKey("sunset:belt");
            }
        }, 10_000);
        SkyHunt hh = Hunt.load(app);
        check("  in Sky Hunt: the Earth's shadow and the Belt of Venus", hh.caught.containsKey("sunset:shadow") && hh.caught.containsKey("sunset:belt"),
                hh.caught.keySet().toString());
        Window.screenOf(a, "12_shadow_caught");
        // the sky as the camera saw it, the app's lines drawn on it as Snap draws them
        Bitmap sky = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        sky.setPixels(px, 0, w, 0, 0, w, h);
        a.bands.paint(new Canvas(sky), w, h, true);
        Moon.save(sky, "13_shadow_sky_with_bands");
        // Snap (the camera's own picture stood in for by a blank one: the robot phone has no preview)
        int saved0 = FakeMediaStore.rows.size();
        final TextureView tv = (TextureView) Moon.field(a, "texture");
        Object st = Day.available(tv);
        try {
            a.snap();
            waitFor(new Until() {
                @Override
                public boolean done() {
                    for (android.content.ContentValues v : FakeMediaStore.rows.values()) {
                        String nm = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
                        if (nm != null && nm.startsWith("Shadow_")) return true;
                    }
                    return false;
                }
            }, 10_000);
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        } finally {
            Day.unavailable(tv, st);
        }
        String last = null;
        for (android.content.ContentValues v : FakeMediaStore.rows.values()) {
            String nm = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            if (nm != null && nm.startsWith("Shadow_")) last = nm;
        }
        check("Snap saves it: a Shadow_ photo", FakeMediaStore.rows.size() > saved0 && last != null && last.endsWith(".jpg"), String.valueOf(last));
        sc.pause().stop().destroy();
    }

    /** A picture for the Earth's shadow, the phone held at {@code trueDev}; back when it's checked. */
    void shadowFrame(final ShadowActivity a, int[] px, double[] trueDev) throws Exception {
        rotation(trueDev, 2);
        HaloCamera.Frame fr = new HaloCamera.Frame();
        fr.argb = px;
        fr.w = CloudTest.W;
        fr.h = CloudTest.H;
        fr.realtimeNs = SystemClock.elapsedRealtimeNanos();
        final EarthShadow.Look before = a.look;
        a.onFrame(fr);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.look != before;
            }
        }, 10_000);
    }

    /**
     * A clear twilight sky through {@code v} with the Sun where it is now: blue, paler low down, the ground dark; with
     * {@code bands}, the dark blue-grey shadow up to {@link EarthShadow}'s edge and the pink Belt above it, soft-edged
     * (as sim/SkyColourTest draws them).
     */
    int[] twilight(SkyWindow.View v, boolean bands, long seed) {
        double[] sun = Astro.sunEnu(System.currentTimeMillis(), LAT * Astro.DEG, place.lonDeg * Astro.DEG);
        int w = v.width, h = v.height;
        double dep = -Math.toDegrees(Math.asin(sun[2]));
        double top = EarthShadow.edgeDeg(dep), beltTop = top + EarthShadow.beltDeg(dep);
        double az0 = Math.toDegrees(Math.atan2(-sun[0], -sun[1]));
        Random rnd = new Random(seed);
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double[] e = v.enuAt(x + 0.5, y + 0.5);
                double alt = Math.toDegrees(Math.asin(e[2])), r, g, b;
                if (alt < 0) {
                    r = 0.010;
                    g = 0.010;
                    b = 0.012;
                } else {
                    double hz = Math.exp(-alt / 12);
                    r = 0.035 + 0.045 * hz;
                    g = 0.060 + 0.045 * hz;
                    b = 0.140 + 0.030 * hz;
                    if (bands) {
                        double off = MoonGeo.norm180(Math.toDegrees(Math.atan2(e[0], e[1])) - az0);
                        double ea = EarthShadow.archDeg(top, off), ba = EarthShadow.archDeg(beltTop, off);
                        double in = smooth(ea + 0.4, ea - 0.4, alt), pink = (1 - in) * smooth(ba + 0.8, ba - 0.8, alt);
                        r = (r + pink * 0.10) * (1 - 0.55 * in);
                        g = (g + pink * 0.035) * (1 - 0.45 * in);
                        b = (b + pink * 0.02) * (1 - 0.25 * in);
                    }
                }
                px[y * w + x] = 0xFF000000 | srgb(r, rnd) << 16 | srgb(g, rnd) << 8 | srgb(b, rnd);
            }
        }
        return px;
    }

    static double smooth(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** A linear level as an sRGB byte, with the phone's own noise left after its noise reduction. */
    static int srgb(double lin, Random rnd) {
        lin = Math.max(0, lin);
        double c = lin <= 0.0031308 ? 12.92 * lin : 1.055 * Math.pow(lin, 1 / 2.4) - 0.055;
        long v = Math.round(c * 255) + Math.round(rnd.nextGaussian() * 0.8);
        return (int) Math.max(0, Math.min(255, v));
    }

    static String show(EarthShadow.Look k) {
        if (k == null) return "no check";
        return String.format(Locale.US, "darker %.2f, bluer %.2f, pinker %.2f; %d/%d/%d px; edge %.1f°, Belt to %.1f°%s", k.darker, k.bluer, k.pinker, k.nShadow,
                k.nBelt, k.nAbove, k.edgeDeg, k.beltDeg, k.why.isEmpty() ? "" : " · " + k.why);
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    static String text(Object a, String field) {
        return ((TextView) Moon.field(a, field)).getText().toString();
    }

    /** {@code n} rotation-vector readings of a phone held at {@code trueDev}, its compass {@link #COMPASS} degrees anticlockwise of the truth. */
    void rotation(double[] trueDev, int n) {
        double decl = Locator.declination(place);
        double[] m = com.brandon.nightsky.processing.Rot.mul(com.brandon.nightsky.processing.Rot.transpose(SkyWindow.trueNorth(decl)),
                com.brandon.nightsky.processing.Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
        for (int k = 0; k < n; k++) {
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(Window.quat(m))
                    .setTimestamp(SystemClock.elapsedRealtimeNanos()).build());
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS);
        }
    }

    /** The 5x's frames: {@code max} at most, until {@code until}. */
    int frames(SimTele tele, int max, Until until) throws Exception {
        for (int k = 1; k <= max; k++) {
            if (!tele.frame()) return until == null ? k - 1 : -1;
            if (tele.failure != null) throw new AssertionError("the camera's frame code threw: " + tele.failure, tele.failure);
            ShadowLooper.idleMainLooper(step++ % 3 == 2 ? 34 : 33, TimeUnit.MILLISECONDS);
            tele.barrier();
            if (until != null && until.done()) return k;
        }
        return until == null ? max : -1;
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
