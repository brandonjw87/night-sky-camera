package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Eratosthenes;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SnowLook;
import com.brandon.nightsky.processing.Snowflakes;
import com.brandon.nightsky.sim.DayTest;
import com.brandon.nightsky.sim.SnowSim;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.StreamConfigurationMapBuilder;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Day tab's field trips (3.9) end to end, on the same simulated Pixel 10 Pro XL as {@link Day}: a snowy winter
 * morning at 39° N, the Sun about 25° up behind the snow clouds' gaps. The real screens and camera code, with the
 * phone's widest camera, its rotation sensor and what the camera sees simulated under them. {@link FakeHaloCamera}
 * opens the app's own {@link HaloCamera} without Camera2, and the robot hands it the sensor's YUV frames, which its own
 * code crops, turns upright and measures the angle of.
 * <p>
 * The Snowflake Catcher: a saved forecast with snow falling and the cloud at -15 °C, so the screen says where the snow
 * grew; then {@code sim/SnowSim}'s crystals on a dark glove 2.5 cm under the 0.5x at its macro focus: a stellar dendrite
 * measured (its size against the drawing's, six arms) and offered among three, picked and caught for Sky Hunt with its
 * chime and words, Snap saving the picture with a millimetre bar of the right length; the bare glove and a blurred flake
 * each with what to do; the thirteen kinds, and a pick refused with nothing to name; a column measured, offered and
 * caught. Measure the Earth: the Sun burnt white in a blue sky where it truly is (the air's bending added), the phone held
 * up through the rotation sensor (its compass 9° off, which the height doesn't care about), out of the ring, moving,
 * still: twelve readings upright, then upside down, the answer within 2% of 40,030 km, the diagram, the cards and the
 * Eratosthenes badge; Measure again; a camera sitting 0.4° tilted in the phone, which the two ways cancel; and a low Sun
 * and one too low. The Day tab's two cards, before and after, and where their buttons go.
 * <p>
 * Usage: robo/run.sh Field
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeHaloCamera.class})
public class Field {
    /** The compass's error (degrees anticlockwise of the truth). */
    static final double COMPASS = 9;
    /** The main camera as the Pixel's logical camera describes it: focal length and sensor (mm), its pixels. */
    static final double FOCAL_MM = 6.9, SENSOR_W_MM = 9.792, SENSOR_H_MM = 7.3728;
    static final int SENSOR_W = 4080, SENSOR_H = 3072;
    /** The macro focus over a flake 2.5 cm away (dioptres), and the ultrawide's own focal length the capture results give (mm). */
    static final float MACRO_DIOPTRES = 40f, ULTRAWIDE_MM = 2.0f;
    /** The Sun's burnt-white disc in the main camera two stops under auto (radius, degrees). */
    static final double SUN_R = 0.7;
    static int failed;
    static File out;
    static Application app;
    ShadowSensorManager ssm;
    Sensor rv;
    Locator.Place place;
    final Random rnd = new Random(39);
    /** Unit Gaussian noise for the sensor's frames, read from a random place for each row. */
    final float[] noise = new float[(1 << 20) + 8192];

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
    public void field() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "field");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        ShadowApplication sa = Shadows.shadowOf(app);
        sa.grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));
        for (int k = 0; k < noise.length; k++) noise[k] = (float) rnd.nextGaussian();

        // a winter morning at 39° N where the Sun is 25° up in the south-east (in December it gets no higher than 28°)
        long now = System.currentTimeMillis();
        place = placeWith(25, now);
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(place.lonDeg / 15))));
        double[] s0 = Astro.sunEnu(now, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        say(String.format(Locale.US, "place 39.0, %.0f: the Sun %.1f° up at %.0f°", place.lonDeg, Astro.altitude(s0) / Astro.DEG, Astro.azimuth(s0) / Astro.DEG));

        // the phone's main camera (zooming out onto the ultrawide at 0.5x, with its macro focus), and its rotation sensor
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        CameraCharacteristics cc = Window.camera((float) FOCAL_MM, 1.68f, (float) SENSOR_W_MM, (float) SENSOR_H_MM, 10f, SENSOR_W, SENSOR_H);
        ShadowCameraCharacteristics scc = Shadow.extract(cc);
        scc.set(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE, new Range<Float>(0.5f, 10f));
        scc.set(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, 50f);
        scc.set(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, new int[]{0, 1, 2, 3, 4});
        scc.set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, StreamConfigurationMapBuilder.newBuilder()
                .addOutputSize(ImageFormat.RAW_SENSOR, new Size(SENSOR_W, SENSOR_H)).addOutputSize(ImageFormat.YUV_420_888, new Size(SENSOR_W, SENSOR_H))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(1920, 1440)).addOutputSize(ImageFormat.YUV_420_888, new Size(800, 600))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(640, 480)).addOutputSize(new Size(1440, 1080)).build());
        Shadows.shadowOf(cm).addCamera("0", cc);
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        ssm = Shadows.shadowOf(sm);
        rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        ssm.addSensor(rv);

        // nothing asked of the internet: today's NOAA report, no planes, the forecast with snow and the sunset colours as if
        // fetched a minute ago
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        app.getSharedPreferences(SolarReport.PREFS, Context.MODE_PRIVATE).edit().putString("text", DayTest.srsFor(now, c.getTimeInMillis()))
                .putLong("at", System.currentTimeMillis() - 60_000L).commit();
        PlaneData.fakeRoutes = "[]";
        PlaneData.fakePlanes = "{\"ac\":[],\"msg\":\"No error\",\"now\":" + now + ",\"total\":0}";
        snowForecast();
        sunsetFixture();

        dayCards(false);
        snow();
        earth();
        lowSun();
        new Prefs(app).savePlace(place);
        dayCards(true);

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** A place at 39° N where the Sun is {@code alt} degrees up this morning (east of south). */
    static Locator.Place placeWith(double alt, long now) {
        double bestLon = 0, best = 1e9;
        for (double lon = -180; lon < 180; lon += 1) {
            double[] s = Astro.sunEnu(now, 39 * Astro.DEG, lon * Astro.DEG);
            if (Astro.azimuth(s) / Astro.DEG > 180) continue;
            double d = Math.abs(Astro.altitude(s) / Astro.DEG - alt);
            if (d < best) {
                best = d;
                bestLon = lon;
            }
        }
        Locator.Place p = new Locator.Place();
        p.latDeg = 39.0;
        p.lonDeg = bestLon;
        p.altM = 120;
        p.accuracyM = 8;
        p.timeMs = now - 5 * 60_000L;
        p.source = "gps";
        return p;
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab's cards

    void dayCards(boolean after) throws Exception {
        say(after ? "== the Day tab's cards after" : "== the Day tab's cards");
        ActivityController<DayActivity> ctrl = Robolectric.buildActivity(DayActivity.class).setup();
        DayActivity d = ctrl.get();
        Day.layout(d);
        final TextView snowLine = (TextView) Moon.field(d, "snowLine"), earthLine = (TextView) Moon.field(d, "earthLine");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return snowLine.getText().length() > 0;
            }
        }, 10_000);
        String all = Day.texts(d.findViewById(android.R.id.content)), sl = snowLine.getText().toString(), el = earthLine.getText().toString();
        say("  " + sl.replace("\n", " / ") + "\n  " + el);
        check("the Snowflake Catcher's and Measure the Earth's cards", all.contains("SNOWFLAKE CATCHER") && all.contains("MEASURE THE EARTH"), "");
        check("the snow card: snow now from the forecast, and where it grows", sl.startsWith("Snow now") && sl.contains("six-armed stars"), sl);
        String caught = after ? "2 of the " + SkyHunt.SNOW_CARDS.length + " kinds caught." : "No snow crystals caught yet.";
        check("and the kinds caught: " + caught, sl.endsWith(caught), sl);
        // each time it gives has the Sun at 15° (or 35°) up then
        Matcher m = Pattern.compile("(\\d{1,2}):(\\d{2}) (AM|PM)").matcher(el);
        int times = 0;
        double worst = 0;
        while (m.find()) {
            Calendar c = Calendar.getInstance(TimeZone.getDefault(), Locale.US);
            c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(m.group(1)) % 12 + (m.group(3).equals("PM") ? 12 : 0));
            c.set(Calendar.MINUTE, Integer.parseInt(m.group(2)));
            c.set(Calendar.SECOND, 30);
            double alt = Astro.altitude(Astro.sunEnu(c.getTimeInMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG)) / Astro.DEG;
            worst = Math.max(worst, Math.min(Math.abs(alt - 15), Math.abs(alt - 35)));
            times++;
        }
        check("the Earth card: today's best times, the Sun 15° (or 35°) up at each", el.startsWith("Best today") && times >= 2 && worst < 0.5,
                String.format(Locale.US, "%d times, the worst %.2f° off", times, worst));
        if (!after) {
            String[][] goes = {{"day:snow", SnowActivity.class.getName()}, {"day:measure", EarthActivity.class.getName()}};
            for (String[] g : goes) {
                View b = d.findViewById(android.R.id.content).findViewWithTag(g[0]);
                if (b == null) {
                    check(g[0] + " is there", false, "");
                    continue;
                }
                b.performClick();
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
                Intent i = Shadows.shadowOf(d).getNextStartedActivity();
                check(g[0] + " opens " + g[1].substring(g[1].lastIndexOf('.') + 1), i != null && i.getComponent() != null
                        && g[1].equals(i.getComponent().getClassName()), i == null ? "nothing" : String.valueOf(i.getComponent()));
            }
        }
        Day.whole(d, after ? "10_day_after_whole" : "0_day_whole");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Snowflake Catcher

    void snow() throws Exception {
        say("== the Snowflake Catcher");
        ActivityController<SnowActivity> ctrl = Robolectric.buildActivity(SnowActivity.class).setup();
        final SnowActivity a = ctrl.get();
        Day.layout(a);
        a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        final HaloCamera cam = a.camera;
        check("the widest camera opened (0.5x), focusing close, measuring the middle of its picture", cam != null && "0".equals(cam.cameraId)
                && cam.zoom == 0.5f && cam.macro && cam.cropFrac == SnowActivity.CROP, cam == null ? "none" : cam.cameraId + " at " + cam.zoom + "x");
        if (cam == null) throw new AssertionError("no camera");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.weatherLine.getText().length() > 0;
            }
        }, 10_000);
        String wl = a.weatherLine.getText().toString();
        say("  " + wl);
        check("where the snow grew, from the saved forecast: snow now, 15 °C below in the cloud, the six-armed stars",
                wl.startsWith("Snow now") && wl.contains("15 °C") && wl.contains("six-armed stars"), wl);
        check("the saved forecast is fresh: not asked for again", !Forecasts.due(app, place.latDeg, place.lonDeg), "");

        // the sensor's frames as the camera gives them: the biggest 4:3 YUV size, the middle 45% of the short side kept
        Size ys = yuvSize(cam);
        final Sensorful sf = new Sensorful(cam, ys.getWidth(), ys.getHeight());
        // the scale: a pixel's angle at 0.5x from the lens and the sensor, and the thin lens's picture of a flake d away
        // (d - f times that across)
        double pxTan = SENSOR_W_MM / (FOCAL_MM * 0.5) * sf.k / Math.max(ys.getWidth(), ys.getHeight());
        final double mm = (1000.0 / MACRO_DIOPTRES - ULTRAWIDE_MM) * pxTan;
        cam.lastFocusDiopters = MACRO_DIOPTRES;
        cam.lastFocalMm = ULTRAWIDE_MM;
        say(String.format(Locale.US, "  frames %dx%d from %s, %.4f mm a pixel", sf.ow, sf.oh, ys, mm));

        // a stellar dendrite 3 mm across on a knitted glove, in focus
        SnowSim.Shot den = SnowSim.shot("dendrite", 3.0, mm, SnowSim.Cloth.KNIT, sf.ow, sf.oh, 301, 0.8, 0);
        save(den.argb, den.w, den.h, "1_snow_dendrite_frame", 2);
        for (int k = 0; k < 3; k++) snowFrame(a, sf, den.argb, 1.5);
        double truth = feret(den.truth, den.w, den.h) * mm;
        SnowLook.Look l = a.look;
        String size = a.sizeLine.getText().toString(), status = a.status.getText().toString(), guesses = Day.texts(a.guessBox);
        say("  " + size + " · " + status + " · offered " + a.offered);
        check("the frames' scale from the lens's focus: known, and right", a.scaleKnown && Math.abs(a.mmPerPx / mm - 1) < 1e-6,
                String.format(Locale.US, "%.5f mm a pixel", a.mmPerPx));
        check("a crystal found, its size tip to tip within 10% of the drawing's", l != null && l.found && Math.abs(l.sizeMm / truth - 1) < 0.1,
                l == null ? "none" : String.format(Locale.US, "%.2f mm measured, %.2f mm drawn", l.sizeMm, truth));
        check("six arms, branched, in the words", l != null && l.arms == 6 && size.contains("mm across") && size.contains("six arms"), size);
        check("the picture's line says so", status.startsWith("A crystal, ") && status.endsWith("mm across"), status);
        check("three kinds offered, with the stellar dendrite among them, each with its reasons", a.offered.size() == 3
                && a.offered.contains("dendrite") && guesses.contains("1. ") && guesses.contains("•"), a.offered.toString());
        Window.screenOf(a, "1_snow_dendrite");
        Day.whole(a, "1_snow_dendrite_whole");

        // picked: caught, with its sound and its words
        catchSnow(a, Snowflakes.DENDRITE);

        // Snap: the picture (a blank one stands in for the preview) with the ring, the outline and a millimetre to scale
        int saved0 = FakeMediaStore.rows.size(), toasts0 = toasts().size();
        new Prefs(app).setLastResultUri("");
        Object st = Day.available(a.texture);
        try {
            a.snap.performClick();
        } finally {
            Day.unavailable(a.texture, st);
        }
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                String u = new Prefs(app).lastResultUri();
                return u != null && u.length() > 0 && toastAfter(toasts0, "Saved in Pictures/NightSky") != null;
            }
        }, 15_000);
        String us = new Prefs(app).lastResultUri();
        Uri u = us == null || us.isEmpty() ? null : Uri.parse(us);
        File jpg = u == null ? null : FakeMediaStore.file(u);
        String name = u == null ? "" : String.valueOf(FakeMediaStore.name(u));
        check("Snap saves it, and says so", FakeMediaStore.rows.size() == saved0 + 1 && jpg != null && toastAfter(toasts0, "Saved in Pictures/NightSky") != null,
                (FakeMediaStore.rows.size() - saved0) + " saved");
        check("named for its kind and when", name.matches("Snowflake_Stellar_dendrite_\\d{8}_\\d{6}(\\.jpg)?"), name);
        if (jpg != null) {
            byte[] bytes = java.nio.file.Files.readAllBytes(jpg.toPath());
            check("its description names it", new String(bytes, StandardCharsets.ISO_8859_1).contains("Night Sky Snowflake Catcher: Stellar dendrite"), "");
            Bitmap b = BitmapFactory.decodeFile(jpg.getAbsolutePath());
            double[] bar = barOf(b, app.getResources().getDisplayMetrics().density);
            // a millimetre on the picture: the measured square (the ring) is that many of the frame's pixels
            double one = Math.min(b.getWidth(), b.getHeight()) * SnowActivity.CROP / sf.ow / mm;
            check("the millimetre bar on it is a millimetre long", bar != null && Math.abs(bar[1] - bar[0] - one) < 1.5,
                    bar == null ? "no bar" : String.format(Locale.US, "%.1f px between its ends, a millimetre is %.1f px", bar[1] - bar[0], one));
            if (b != null) Moon.save(b, "1_snow_snapped");
        }

        // the bare glove: what to do
        SnowSim.Shot glove = SnowSim.shot(null, 0, mm, SnowSim.Cloth.KNIT, sf.ow, sf.oh, 302, 0.8, 0);
        for (int k = 0; k < 2; k++) snowFrame(a, sf, glove.argb, 1.5);
        size = a.sizeLine.getText().toString();
        check("the bare glove: no snowflake, and how to catch one", a.look != null && !a.look.found && size.equals(SnowLook.Status.NOTHING.words), size);
        check("no kinds offered then", a.offered.isEmpty() && a.guessBox.getChildCount() == 0
                && a.guessHead.getText().toString().startsWith("Hold the phone over a snowflake"), a.guessHead.getText().toString());
        a.allChip.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("All the kinds: thirteen", a.allBox.getVisibility() == View.VISIBLE && a.allBox.getChildCount() == Snowflakes.ALL.size(),
                a.allBox.getChildCount() + " kinds");
        int t0 = toasts().size();
        View plate = a.allBox.findViewWithTag("snow:pick:plate");
        if (plate != null) plate.performClick();
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        check("a pick with nothing in the ring: refused, and why", plate != null && toastAfter(t0, "Hold the phone over the snowflake first") != null
                && !Hunt.load(app).caught.containsKey("snow:plate"), String.valueOf(toastAfter(t0, "")));
        Window.screenOf(a, "2_snow_glove");
        a.allChip.performClick();

        // a column 0.7 mm long on felt
        SnowSim.Shot col = SnowSim.shot("column", 0.7, mm, SnowSim.Cloth.FELT, sf.ow, sf.oh, 303, 0.8, 0);
        save(col.argb, col.w, col.h, "3_snow_column_frame", 2);
        for (int k = 0; k < 3; k++) snowFrame(a, sf, col.argb, 1.5);
        l = a.look;
        truth = feret(col.truth, col.w, col.h) * mm;
        size = a.sizeLine.getText().toString();
        say("  " + size + " · offered " + a.offered);
        check("a column found, long and thin, its length within 10% of the drawing's", l != null && l.found && l.aspect > 2
                && Math.abs(l.sizeMm / truth - 1) < 0.1 && (size.contains("times as long as wide") || size.contains("long and thin")),
                l == null ? "none" : String.format(Locale.US, "%.2f mm measured, %.2f mm drawn, %.1f times as long as wide", l.sizeMm, truth, l.aspect));
        check("the column among the three kinds offered", a.offered.size() == 3 && a.offered.contains("column"), a.offered.toString());
        Window.screenOf(a, "3_snow_column");
        catchSnow(a, Snowflakes.COLUMN);

        // out of focus: how far to hold it
        SnowSim.Shot soft = SnowSim.shot("dendrite", 3.0, mm, SnowSim.Cloth.KNIT, sf.ow, sf.oh, 304, 6, 0);
        for (int k = 0; k < 2; k++) snowFrame(a, sf, soft.argb, 1.5);
        size = a.sizeLine.getText().toString();
        check("a blurred flake: nothing measured, and how far to hold the phone", a.look != null && !a.look.found
                && a.look.status == SnowLook.Status.BLURRED && size.equals(SnowLook.Status.BLURRED.words), size);
        Window.screenOf(a, "4_snow_blurred");
        ctrl.pause().stop().destroy();
        check("leaving closes the camera", cam.closed && a.camera == null, "");
    }

    /** The kind {@code k} picked from the three offered: its words, then the catch, its banner and its sound. */
    void catchSnow(SnowActivity a, Snowflakes.Kind k) throws Exception {
        final String card = k.card();
        String title = "";
        for (String[] c : SkyHunt.SNOW_CARDS) if (c[0].equals(card)) title = c[1];
        View pick = a.guessBox.findViewWithTag("snow:pick:" + k.id);
        check("It's " + SnowActivity.article(k.name) + "! is there", pick != null, "");
        if (pick == null) return;
        clearSounds();
        int t0 = toasts().size();
        pick.performClick();
        check("picked: its name and where it grows", toastAfter(t0, k.name + "! " + k.grows) != null, String.valueOf(toastAfter(t0, "")));
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey(card);
            }
        }, 60_000);
        final String banner = "New card: " + title;
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                return toastAfter(0, banner) != null;
            }
        }, 10_000);
        String said = toastAfter(t0, banner);
        check("caught for Sky Hunt: " + title, Hunt.load(app).caught.containsKey(card) && said != null, said == null ? "no banner" : said);
        if (said != null) {
            // 3.12 Sky Quests: a quest done chimes as a mission did, all of today's as a rank
            final int sound = said.contains("New rank: ") || said.contains("All three of to") || said.contains("Both of today's quests")
                    || said.contains("Today's quest done!") ? Chimes.RANK : said.contains("Badge: ") ? Chimes.BADGE
                    : said.contains("Mission done: ") || said.contains("Quest done: ") ? Chimes.MISSION : Chimes.NEW_CARD;
            waitFor(new Until() {
                @Override
                public boolean done() throws Exception {
                    return made()[sound] != null;
                }
            }, 5000);
            check("with its chime", made()[sound] != null, "sound " + sound);
        }
    }

    /** A frame of the flake picture {@code px} through the camera's own code, with a little noise; back when it's measured. */
    void snowFrame(final SnowActivity a, Sensorful sf, int[] px, double sd) throws Exception {
        final int before = a.checks;
        sf.frame(px, sd);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.checks > before;
            }
        }, 30_000);
        if (a.checks == before) throw new AssertionError("the Snowflake Catcher didn't measure a frame");
    }

    /** The two ends of the millimetre bar on a snapped picture (x, px), or null: its end ticks, above the bar. */
    static double[] barOf(Bitmap b, float density) {
        if (b == null) return null;
        // the marks are drawn at the screen's density (the picture is the screen's size): the bar 14 dp in, 44 dp up
        double d = density, x0 = 14 * d;
        int y = (int) Math.round(b.getHeight() - 44 * d - 4 * d);
        List<double[]> runs = new ArrayList<double[]>();
        int start = -1;
        for (int x = 0; x < Math.min(b.getWidth(), (int) (x0 + 40 * d)); x++) {
            int c = b.getPixel(x, y);
            boolean white = ((c >> 16) & 255) > 160 && ((c >> 8) & 255) > 160 && (c & 255) > 160;
            if (white && start < 0) start = x;
            if (!white && start >= 0) {
                runs.add(new double[]{start, x - 1});
                start = -1;
            }
        }
        if (runs.size() < 2) return null;
        return new double[]{(runs.get(0)[0] + runs.get(0)[1]) / 2, (runs.get(1)[0] + runs.get(1)[1]) / 2};
    }

    /** The longest extent of a mask (px): its widest over 180 directions, as sim/SnowTest measures a drawing. */
    static double feret(boolean[] m, int w, int h) {
        int n = 0;
        for (boolean b : m) if (b) n++;
        int[] xs = new int[n], ys = new int[n];
        n = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i]) continue;
            xs[n] = i % w;
            ys[n++] = i / w;
        }
        double best = 0;
        for (int a = 0; a < 180; a++) {
            double c = Math.cos(Math.toRadians(a)), s = Math.sin(Math.toRadians(a)), lo = 1e9, hi = -1e9;
            for (int i = 0; i < n; i++) {
                double p = xs[i] * c + ys[i] * s;
                lo = Math.min(lo, p);
                hi = Math.max(hi, p);
            }
            best = Math.max(best, hi - lo + 1);
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------
    // Measure the Earth

    void earth() throws Exception {
        say("== Measure the Earth");
        ActivityController<EarthActivity> ctrl = Robolectric.buildActivity(EarthActivity.class).setup();
        final EarthActivity a = ctrl.get();
        Day.layout(a);
        a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        final HaloCamera cam = a.camera;
        double fov = Math.toDegrees(2 * Math.atan(SENSOR_W_MM / (2 * FOCAL_MM)));
        check("the main camera opened at 1x, its angle from the lens", cam != null && "0".equals(cam.cameraId) && cam.zoom == 1f
                && Math.abs(a.fovLong - fov) < 0.01, String.format(Locale.US, "%.2f° across", a.fovLong));
        if (cam == null) throw new AssertionError("no camera");
        check("what to do first", a.status.getText().toString().equals("Hold the phone up so the Sun is in the ring, and keep still"),
                a.status.getText().toString());
        check("no readings yet, the Sun high enough", a.progress.getText().toString().equals("Upright: 0 of 12 · Upside down: 0 of 12."),
                a.progress.getText().toString());
        Size ys = yuvSize(cam);
        Sensorful sf = new Sensorful(cam, ys.getWidth(), ys.getHeight());
        say(String.format(Locale.US, "  frames %dx%d from %s", sf.ow, sf.oh, ys));

        // out of the ring, moving, still
        clearSounds();
        double[] q = sunShot(a, sf, 10, 0, 0, 0);
        check("the Sun 10° off: into the ring", a.status.getText().toString().equals("Move the Sun into the ring") && a.samples.isEmpty(),
                a.status.getText().toString());
        sunShot(a, sf, 0, 0, 0, 0);
        check("pointed at it: hold still", a.status.getText().toString().equals("Hold still…") && a.samples.isEmpty(), a.status.getText().toString());
        q = sunShot(a, sf, 0, 0, 0, 0);
        check("still: reading", a.status.getText().toString().equals("Reading…") && a.samples.size() == 1, a.status.getText().toString());
        check("the Sun found where it was drawn", Math.hypot(a.blobX - q[0], a.blobY - q[1]) < 1,
                String.format(Locale.US, "%.2f px off", Math.hypot(a.blobX - q[0], a.blobY - q[1])));
        Window.screenOf(a, "5_earth_reading");
        save(sf.last, sf.ow, sf.oh, "5_earth_frame", 1);
        for (int k = 0; k < 20 && a.stage == EarthActivity.Stage.UPRIGHT; k++) sunShot(a, sf, 0, 0, 0, 0);
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                return made()[Chimes.CATCH] != null;
            }
        }, 3000);
        check("twelve upright, then the sound", a.stage == EarthActivity.Stage.UPSIDE_DOWN && made()[Chimes.CATCH] != null, String.valueOf(a.stage));
        sunShot(a, sf, 0, 0, 0, 0);
        check("now upside down", a.status.getText().toString().equals("Turn the phone upside down")
                && a.progress.getText().toString().equals("Upright: 12 of 12 · Upside down: 0 of 12."), a.status.getText() + " · " + a.progress.getText());
        Window.screenOf(a, "6_earth_turn");
        clearSounds();
        final int t0 = toasts().size();
        for (int k = 0; k < 20 && a.stage == EarthActivity.Stage.UPSIDE_DOWN; k++) sunShot(a, sf, 0, 0, 180, 0);
        Eratosthenes.Result r = a.result;
        String res = a.resultText.getText().toString();
        say("  " + res.replace("\n\n", "\n  "));
        check("measured: 2 × 12", a.stage == EarthActivity.Stage.DONE && a.status.getText().toString().equals("Measured!")
                && a.progress.getText().toString().equals("Done: 2 × 12 readings."), a.progress.getText().toString());
        check("all 24 readings kept", r != null && r.ok && r.nUp == 12 && r.nDown == 12 && r.dropped == 0,
                r == null ? "none" : r.nUp + " + " + r.nDown + ", " + r.dropped + " dropped");
        if (r == null) throw new AssertionError("no result");
        Matcher m = Pattern.compile("So the Earth is ([0-9,]+) km round").matcher(res);
        double km = m.find() ? Double.parseDouble(m.group(1).replace(",", "")) : Double.NaN;
        check("so the Earth is within 2% of 40,030 km round", a.resultBox.getVisibility() == View.VISIBLE && Math.abs(km / Eratosthenes.ROUND_KM - 1) < 0.02,
                String.format(Locale.US, "%,.0f km", km));
        double alm = Astro.altitude(Astro.sunEnu(r.refMs, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG)) / Astro.DEG;
        check("the Sun's height as the almanac's (the air's bending taken off), and the answer close", Math.abs(r.trueAltDeg - alm) < 0.05
                && Math.abs(r.percentOff) < 0.5, String.format(Locale.US, "%.3f° against %.3f°, %+.2f%%", r.trueAltDeg, alm, r.percentOff));
        check("where the Sun is overhead, the check, Eratosthenes' own", res.contains("straight overhead at") && res.contains("Upright and upside down differed")
                && res.contains("Eratosthenes got 250,000 stadia"), "");
        Day.layout(a);
        int[] dc = colours(a.diagram, 0xFF4FC3F7, 0xFFFFB300);
        check("the diagram: the Earth and the Sun's rays", dc[0] > 500 && dc[1] > 50, dc[0] + " and " + dc[1] + " px");
        int[] rc = colours(a.marks, 0xFF69F0AE, 0);
        check("the ring turns green", rc[0] > 50, rc[0] + " px");
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                SkyHunt h = Hunt.load(app);
                return h.caught.containsKey("day:earth2") && h.badges.containsKey("eratosthenes") && toastWith(t0, "Badge: Eratosthenes") != null;
            }
        }, 30_000);
        SkyHunt h = Hunt.load(app);
        check("the cards: the Earth measured, and to 2%", h.caught.containsKey("day:earth") && h.caught.containsKey("day:earth2"), h.caught.keySet().toString());
        check("the Eratosthenes badge, and its banner and sound", h.badges.containsKey("eratosthenes") && toastWith(t0, "Badge: Eratosthenes") != null
                && (made()[Chimes.BADGE] != null || made()[Chimes.RANK] != null), String.valueOf(toastWith(t0, "Badge")));
        Window.screenOf(a, "7_earth_measured");
        Day.whole(a, "7_earth_measured_whole");
        again(a);

        // a camera sitting 0.4° tilted in the phone: the two ways up tell it, and cancel it
        sunShot(a, sf, 3, 0, 0, 0.4);
        for (int k = 0; k < 20 && a.stage == EarthActivity.Stage.UPRIGHT; k++) sunShot(a, sf, 0, 0, 0, 0.4);
        for (int k = 0; k < 20 && a.stage == EarthActivity.Stage.UPSIDE_DOWN; k++) sunShot(a, sf, 0, 0, 180, 0.4);
        r = a.result;
        res = a.resultText.getText().toString();
        if (r == null) throw new AssertionError("no result with the tilted camera");
        List<Eratosthenes.Sample> up = new ArrayList<Eratosthenes.Sample>(), down = new ArrayList<Eratosthenes.Sample>();
        for (Eratosthenes.Sample s : a.samples) (s.upright ? up : down).add(s);
        Eratosthenes.Result ru = Eratosthenes.measure(up, place.latDeg, place.lonDeg), rd = Eratosthenes.measure(down, place.latDeg, place.lonDeg);
        say(String.format(Locale.US, "  tilted 0.4°: %+.2f%% upright only, %+.2f%% upside down only, %+.2f%% both; the tilt read %.2f°", ru.percentOff,
                rd.percentOff, r.percentOff, r.tiltDeg));
        check("the camera's tilt read from the two ways: 0.4°", r.ok && Math.abs(Math.abs(r.tiltDeg) - 0.4) < 0.05 && res.contains("the camera sits 0.4° tilted"),
                String.format(Locale.US, "%.3f°", r.tiltDeg));
        check("each way alone is off, the two averaged aren't", Math.abs(ru.percentOff) > 0.3 && Math.abs(rd.percentOff) > 0.3
                && ru.percentOff * rd.percentOff < 0 && Math.abs(r.percentOff) < 0.5 && Math.abs(r.percentOff) < Math.min(Math.abs(ru.percentOff), Math.abs(rd.percentOff)) / 2,
                String.format(Locale.US, "%+.2f%%", r.percentOff));
        Window.screenOf(a, "8_earth_tilted");
        again(a);
        ctrl.pause().stop().destroy();
        check("leaving closes the camera", cam.closed && a.camera == null, "");
    }

    /** Measure again: everything cleared. */
    void again(EarthActivity a) {
        a.again.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("Measure again clears it", a.samples.isEmpty() && a.result == null && a.stage == EarthActivity.Stage.UPRIGHT
                && a.resultBox.getVisibility() == View.GONE && a.progress.getText().toString().startsWith("Upright: 0 of 12"), a.progress.getText().toString());
    }

    /** A low Sun (10° up): it works but says it's rough; too low (2°): no readings at all. */
    void lowSun() throws Exception {
        double[] alts = {10, 2};
        for (double want : alts) {
            Locator.Place p = placeWith(want, System.currentTimeMillis());
            new Prefs(app).savePlace(p);
            Locator.Place keep = place;
            place = p;
            try {
                double alt = Astro.altitude(Astro.sunEnu(System.currentTimeMillis(), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG)) / Astro.DEG;
                say(String.format(Locale.US, "== Measure the Earth with the Sun %.1f° up (39.0, %.0f)", alt, p.lonDeg));
                ActivityController<EarthActivity> ctrl = Robolectric.buildActivity(EarthActivity.class).setup();
                EarthActivity a = ctrl.get();
                Day.layout(a);
                a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
                if (a.camera == null) throw new AssertionError("no camera");
                Size ys = yuvSize(a.camera);
                Sensorful sf = new Sensorful(a.camera, ys.getWidth(), ys.getHeight());
                for (int k = 0; k < 4; k++) sunShot(a, sf, 0, 0, 0, 0);
                String pr = a.progress.getText().toString(), stx = a.status.getText().toString();
                say("  " + stx + " · " + pr);
                if (want > 5) {
                    Matcher m = Pattern.compile("The Sun is only (\\d+)° up: it works, but 15° to 35° is better\\.").matcher(pr);
                    check("a low Sun: it works, but says 15° to 35° is better", m.find() && Math.abs(Integer.parseInt(m.group(1)) - alt) <= 1
                            && !a.samples.isEmpty(), pr);
                    Window.screenOf(a, "9_earth_low_sun");
                } else {
                    check("too low: why, and no readings", stx.startsWith("The Sun is too low: near the horizon the air bends its light") && a.samples.isEmpty(), stx);
                    Window.screenOf(a, "9_earth_too_low");
                }
                ctrl.pause().stop().destroy();
            } finally {
                place = keep;
            }
        }
    }

    /**
     * The phone held toward the Sun ({@code dAz}, {@code dAlt} degrees off it, turned {@code roll}: 180 upside down) with a
     * hand's slight shake, its camera {@code tilt} degrees tilted in it; the rotation sensor's readings, then the camera's
     * frame of what it truly sees; back when the screen has checked it. The Sun's place in the frame as drawn.
     */
    double[] sunShot(final EarthActivity a, Sensorful sf, double dAz, double dAlt, double roll, double tilt) throws Exception {
        long t = System.currentTimeMillis();
        double[] s = Astro.sunEnu(t, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double az = Astro.azimuth(s) / Astro.DEG, h = Astro.altitude(s) / Astro.DEG;
        // the air lifts it (Saemundsson's refraction, at 10 °C and 1010 hPa: the robot's own air, not the app's sum)
        double app = h + 1.02 / Math.tan(Math.toRadians(h + 10.3 / (h + 5.11))) / 60;
        double[] sun = Window.enu(az, app);
        double[] dev = Window.hold(az + dAz + rnd.nextGaussian() * 0.03, app + dAlt + rnd.nextGaussian() * 0.03, roll);
        rotation(dev, 2);
        int w = sf.ow, hh = sf.oh;
        double fp = (hh / 2.0) / Math.tan(Math.toRadians(a.fovLong / 2));
        SkyWindow.View truth = new SkyWindow.View(w, hh, fp, Rot.mul(SkyWindow.viewToEnu(dev), rx(tilt)));
        int[] px = new int[w * hh];
        double cosR = Math.cos(Math.toRadians(SUN_R));
        for (int y = 0; y < hh; y++) {
            for (int x = 0; x < w; x++) {
                double[] e = truth.enuAt(x, y);
                double cd = e[0] * sun[0] + e[1] * sun[1] + e[2] * sun[2];
                if (cd >= cosR) {
                    px[y * w + x] = 0xFFFFFFFF;
                    continue;
                }
                double r, g, b;
                if (e[2] < 0) {
                    r = 72;
                    g = 84;
                    b = 62;
                } else {
                    double k = Math.min(1, Math.asin(e[2]) / Math.toRadians(50));
                    r = 175 - 105 * k;
                    g = 200 - 70 * k;
                    b = 232 - 22 * k;
                }
                // its glare, short of white
                double glare = 150 * Math.exp(-(Math.toDegrees(Math.acos(Math.min(1, cd))) - SUN_R) / 2.0);
                px[y * w + x] = 0xFF000000 | (int) Math.min(240, r + glare) << 16 | (int) Math.min(240, g + glare) << 8 | (int) Math.min(240, b + glare * 0.6);
            }
        }
        double[] q = new double[2];
        if (!truth.project(sun, q)) q[0] = q[1] = Double.NaN;
        final int before = a.checks;
        sf.frame(px, 1.0);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.checks > before;
            }
        }, 30_000);
        if (a.checks == before) throw new AssertionError("Measure the Earth didn't check a frame");
        return q;
    }

    static double[] rx(double deg) {
        double t = Math.toRadians(deg), c = Math.cos(t), s = Math.sin(t);
        return new double[]{1, 0, 0, 0, c, -s, 0, s, c};
    }

    // ------------------------------------------------------------------------------------------------
    // the camera's frames

    /** The YUV size the camera's own code asks for (as {@link HaloCamera#open} picks it). */
    static Size yuvSize(HaloCamera cam) throws Exception {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        StreamConfigurationMap map = cm.getCameraCharacteristics(cam.cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        return HaloCamera.pick(map.getOutputSizes(ImageFormat.YUV_420_888), cam.cropFrac > 0 ? 4096 : Math.max(800, cam.longSide), new Size(640, 480));
    }

    /**
     * The sensor's YUV frames for a {@link HaloCamera}, as the phone's camera hands them over: W x H, the sensor turned 90°
     * in the phone. An upright picture of what the screen should get is put where {@link HaloCamera#frame} reads (the
     * middle square when it crops), turned the sensor's way, its colour at half the detail as YUV 4:2:0's is; then the
     * camera's own code takes it on its own thread.
     */
    final class Sensorful {
        final HaloCamera cam;
        final int W, H, wx0, wy0, sw, sh, k, ow, oh;
        final byte[] y, u, v;
        int[] last;

        Sensorful(HaloCamera cam, int W, int H) {
            this.cam = cam;
            this.W = W;
            this.H = H;
            int x0 = 0, y0 = 0, ww = W, wh = H;
            if (cam.cropFrac > 0) {
                int side = Math.max(16, Math.round(Math.min(W, H) * Math.min(1f, cam.cropFrac))) & ~1;
                x0 = ((W - side) / 2) & ~1;
                y0 = ((H - side) / 2) & ~1;
                ww = side;
                wh = side;
            }
            wx0 = x0;
            wy0 = y0;
            k = Math.max(1, Math.max(ww, wh) / cam.longSide);
            if (k != 1 || cam.sensorOrientation != 90) throw new IllegalStateException("the robot's frames are for every pixel of a sensor turned 90°");
            sw = ww;
            sh = wh;
            ow = sh;
            oh = sw;
            y = new byte[W * H];
            u = new byte[W * H / 4];
            v = new byte[W * H / 4];
            Arrays.fill(y, (byte) 24);
            Arrays.fill(u, (byte) 128);
            Arrays.fill(v, (byte) 128);
        }

        /** The upright picture {@code px} (ow x oh) as a frame, {@code sd} levels of noise on its brightness; back when the camera's code is done with it. */
        void frame(int[] px, double sd) throws Exception {
            last = px;
            for (int j = 0; j < sh; j += 2) {
                int at = rnd.nextInt(1 << 20);
                for (int i = 0; i < sw; i += 2) {
                    int rs = 0, gs = 0, bs = 0;
                    for (int dj = 0; dj < 2; dj++) {
                        for (int di = 0; di < 2; di++) {
                            int ii = i + di, jj = j + dj;
                            // the sensor's (ii, jj) is the upright picture's (sh - 1 - jj, ii)
                            int c = px[ii * ow + (sh - 1 - jj)];
                            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                            double l = 0.299 * r + 0.587 * g + 0.114 * b + sd * noise[at + i + di + dj * 4096];
                            y[(wy0 + jj) * W + wx0 + ii] = (byte) clamp((int) Math.round(l));
                            rs += r;
                            gs += g;
                            bs += b;
                        }
                    }
                    double r = rs / 4.0, g = gs / 4.0, b = bs / 4.0, l = 0.299 * r + 0.587 * g + 0.114 * b;
                    int ci = ((wy0 + j) / 2) * (W / 2) + (wx0 + i) / 2;
                    u[ci] = (byte) clamp((int) Math.round(128 + (b - l) / 1.772));
                    v[ci] = (byte) clamp((int) Math.round(128 + (r - l) / 1.402));
                }
            }
            final CountDownLatch done = new CountDownLatch(1);
            final long tNs = SystemClock.elapsedRealtimeNanos();
            Handler h = cam.h;
            boolean posted = h != null && h.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        cam.frame(ByteBuffer.wrap(y), W, ByteBuffer.wrap(u), ByteBuffer.wrap(v), W / 2, 1, W, H, tNs);
                    } finally {
                        done.countDown();
                    }
                }
            });
            if (!posted || !done.await(30, TimeUnit.SECONDS)) throw new AssertionError("the camera's thread didn't take the frame");
        }
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    // ------------------------------------------------------------------------------------------------
    // the saved forecasts

    /**
     * Open-Meteo's forecast as if fetched a minute ago: snowing from three hours ago to five hours on (moderate snow, 0.6 cm
     * an hour), the air saturated up to 3 km where it's -15 °C (the dendrites' cloud), the airliners' levels for the rest.
     */
    void snowForecast() throws Exception {
        long hour = (System.currentTimeMillis() / 3600_000L) * 3600L;
        int n = 72, now = 24;
        StringBuilder t = new StringBuilder();
        for (int k = 0; k < n; k++) t.append(k > 0 ? "," : "").append(hour - 24 * 3600L + k * 3600L);
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "{\"latitude\":%.1f,\"longitude\":%.1f,\"elevation\":%.0f,\"hourly\":{\"time\":[%s]",
                place.latDeg, place.lonDeg, place.altM, t));
        Object[][] f = {{"cloud_cover", 100.0}, {"cloud_cover_low", 60.0}, {"cloud_cover_mid", 95.0}, {"cloud_cover_high", 40.0},
                {"relative_humidity_2m", 93.0}, {"dew_point_2m", -6.0}, {"temperature_2m", -5.0}, {"wind_speed_10m", 2.0}, {"visibility", 1500.0},
                {"precipitation", 0.1}, {"cape", 0.0}, {"surface_pressure", 1004.0}, {"freezing_level_height", 0.0},
                {"temperature_1000hPa", -5.0}, {"relative_humidity_1000hPa", 92.0}, {"geopotential_height_1000hPa", 40.0},
                {"temperature_925hPa", -7.0}, {"relative_humidity_925hPa", 97.0}, {"geopotential_height_925hPa", 690.0},
                {"temperature_850hPa", -10.0}, {"relative_humidity_850hPa", 99.0}, {"geopotential_height_850hPa", 1390.0},
                {"temperature_700hPa", -15.0}, {"relative_humidity_700hPa", 100.0}, {"geopotential_height_700hPa", 2900.0},
                {"temperature_600hPa", -21.0}, {"relative_humidity_600hPa", 85.0}, {"geopotential_height_600hPa", 4050.0},
                {"temperature_500hPa", -30.0}, {"relative_humidity_500hPa", 50.0}, {"geopotential_height_500hPa", 5400.0},
                {"temperature_300hPa", -52.0}, {"relative_humidity_300hPa", 40.0}, {"geopotential_height_300hPa", 8900.0},
                {"temperature_250hPa", -58.0}, {"relative_humidity_250hPa", 35.0}, {"geopotential_height_250hPa", 10100.0},
                {"temperature_200hPa", -60.0}, {"relative_humidity_200hPa", 20.0}, {"geopotential_height_200hPa", 11500.0}};
        for (Object[] kv : f) {
            sb.append(",\"").append(kv[0]).append("\":[");
            for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(String.format(Locale.US, "%.1f", (Double) kv[1]));
            sb.append(']');
        }
        // WMO's 73, moderate snow; each hour's snowfall is the hour before it
        sb.append(",\"weather_code\":[");
        for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(k >= now - 3 && k <= now + 5 ? 73 : 3);
        sb.append("],\"snowfall\":[");
        for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(k > now - 3 && k <= now + 6 ? "0.6" : "0.0");
        sb.append("]}}");
        java.nio.file.Files.write(new File(app.getFilesDir(), "forecast.json").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** The sunset colour forecast's answer for here (nine places: here, four toward the sunset, four toward the sunrise) as if just fetched. */
    void sunsetFixture() throws Exception {
        long now = System.currentTimeMillis(), hour = (now / 3600_000L) * 3600L;
        SunsetForecasts.Events e = SunsetForecasts.events(place.latDeg, place.lonDeg, now, TimeZone.getDefault());
        StringBuilder t = new StringBuilder();
        for (int k = 0; k < 72; k++) t.append(k > 0 ? "," : "").append(hour - 24 * 3600L + k * 3600L);
        Object[][] f = {{"cloud_cover", 100.0}, {"cloud_cover_low", 60.0}, {"cloud_cover_mid", 95.0}, {"cloud_cover_high", 40.0},
                {"visibility", 1500.0}, {"relative_humidity_2m", 93.0}, {"precipitation", 0.1}};
        StringBuilder sb = new StringBuilder("[");
        for (int p = 0; p < 9; p++) {
            sb.append(p > 0 ? "," : "").append(String.format(Locale.US, "{%s\"latitude\":%.1f,\"longitude\":%.1f,\"hourly\":{\"time\":[%s]",
                    p > 0 ? "\"location_id\":" + p + "," : "", place.latDeg, place.lonDeg, t));
            for (Object[] kv : f) {
                sb.append(",\"").append(kv[0]).append("\":[");
                for (int k = 0; k < 72; k++) sb.append(k > 0 ? "," : "").append(String.format(Locale.US, "%.1f", (Double) kv[1]));
                sb.append(']');
            }
            sb.append("}}");
        }
        sb.append(']');
        java.nio.file.Files.write(new File(app.getFilesDir(), "sunset_weather.json").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(app.getFilesDir(), "sunset_key.txt").toPath(),
                SunsetForecasts.key(place.latDeg, place.lonDeg, e).getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** {@code n} rotation-vector readings of a phone held at {@code trueDev}, its compass {@link #COMPASS} degrees anticlockwise of the truth. */
    void rotation(double[] trueDev, int n) {
        double decl = Locator.declination(place);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
        for (int k = 0; k < n; k++) {
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(Window.quat(m))
                    .setTimestamp(SystemClock.elapsedRealtimeNanos()).build());
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS);
        }
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    /** Every toast's words so far. */
    static List<String> toasts() throws Exception {
        java.lang.reflect.Field f = ShadowToast.class.getDeclaredField("text");
        f.setAccessible(true);
        List<String> out = new ArrayList<String>();
        for (Toast t : new ArrayList<Toast>(Shadows.shadowOf(app).getShownToasts())) out.add(String.valueOf(f.get(Shadows.shadowOf(t))));
        return out;
    }

    /** The first toast from the {@code from}th on that starts with {@code start}, or null. */
    static String toastAfter(int from, String start) throws Exception {
        List<String> l = toasts();
        for (int i = from; i < l.size(); i++) if (l.get(i).startsWith(start)) return l.get(i);
        return null;
    }

    /** The first toast from the {@code from}th on with {@code part} in it, or null. */
    static String toastWith(int from, String part) throws Exception {
        List<String> l = toasts();
        for (int i = from; i < l.size(); i++) if (l.get(i).contains(part)) return l.get(i);
        return null;
    }

    /** Sky Hunt's sounds as made (each is made the first time it plays). */
    static short[][] made() throws Exception {
        java.lang.reflect.Field f = HuntSounds.class.getDeclaredField("MADE");
        f.setAccessible(true);
        return (short[][]) f.get(null);
    }

    static void clearSounds() throws Exception {
        short[][] m = made();
        synchronized (HuntSounds.class) {
            Arrays.fill(m, null);
        }
    }

    /** How many of a view's pixels are (near) each of two colours, drawn at its size. */
    static int[] colours(View v, int a, int b) {
        int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, 0, 0, w, h);
        int[] n = new int[2];
        for (int c : px) {
            if (near(c, a)) n[0]++;
            if (b != 0 && near(c, b)) n[1]++;
        }
        return n;
    }

    static boolean near(int c, int t) {
        return ((c >>> 24) & 255) > 200 && Math.abs(((c >> 16) & 255) - ((t >> 16) & 255)) < 12 && Math.abs(((c >> 8) & 255) - ((t >> 8) & 255)) < 12
                && Math.abs((c & 255) - (t & 255)) < 12;
    }

    /** A picture the camera saw, as a PNG ({@code shrink} times smaller). */
    static void save(int[] px, int w, int h, String name, int shrink) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, w, 0, 0, w, h);
        Moon.save(shrink > 1 ? Bitmap.createScaledBitmap(b, w / shrink, h / shrink, true) : b, name);
    }
}
