package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.ExifInterface;
import android.media.MediaActionSound;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Size;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.sim.DayTest;
import com.brandon.nightsky.sim.RainbowSim;

import org.json.JSONArray;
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
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowMediaActionSound;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.StreamConfigurationMapBuilder;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Rainbow Lab (3.10) end to end, on the same simulated Pixel 10 Pro XL as {@link Day} and {@link Field}: a December
 * morning at 39° N with the Sun 20° up in the south-east, the rotation sensor's compass 9° off the truth, and nothing
 * asked of the internet. The Day tab's Rainbow Lab card opens it, as a person does. {@link FakeHaloCamera} opens the
 * app's own {@link HaloCamera} (the main camera zoomed out to 0.5x) without Camera2, and {@link Field}'s robot hands it
 * the sensor's YUV frames of pictures {@code sim/RainbowSim} draws from the physics (the bow's light ray by ray and drop
 * by drop, sky, clouds, ground or a shady garden, noise) where the phone truly points.
 * <p>
 * The Day tab's card (the Sun's height in words, nothing caught) and its button. The Lab: waiting for the compass before
 * the camera opens; the 0.5x and its angle from the lens; the cross on the shadow of your head where the compass puts
 * it, and an arrow toward it when it's off the picture; the dashed rings at Descartes's radii (worked in the robot),
 * red outside blue, and the second bow's. The Sun guard: turned within 60° of the Sun the picture goes red, it buzzes
 * and the camera shuts; at 63° it stays shut, at 70° it waits 1.5 s, then opens again. Measure on a plain sky and on
 * a bow with its colours the wrong way round (refused, with why, nothing saved or caught); on a double bow from a
 * shower (the brightest rings and water's index against the drawn ones, from the main bow and from the gap, the light
 * across both bows, the ring drawn on the picture round where the bow truly is, the photo saved with its words and no
 * place, Share, the diary, the cards and the Descartes badge); a fogbow, with Dad hunting too (Family Hunt's "Both saw
 * it?" over the Lab, his ✓ tapped giving him the catch at his own points in his own album, then Dad removed); a garden
 * hose's bow of small drops all alike with its stripes (the drops' size against the drawn, the cards and Young's
 * Waves). Snap; pause and resume; Back (Android's own callback, and the system's answer to it).
 * Then the Lab opened again (the diary and the cards kept) and the Day tab's card after.
 * <p>
 * Usage: robo/run.sh Rainbow
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeHaloCamera.class})
public class Rainbow {
    /** The Sun's height this morning (degrees); the compass's error is {@link Field}'s (9° anticlockwise of the truth). */
    static final double SUN_ALT = 20, COMPASS = Field.COMPASS;
    /** Water's index in yellow light as the frames are drawn (IAPWS, 20 °C), and in red, green and blue (the notes' table). */
    static final double WATER_D = 1.33299;
    static final double[][] WATER_NM = {{400, 1.34319}, {450, 1.33924}, {500, 1.33643}, {550, 1.33432}, {600, 1.33266}, {650, 1.33131}, {700, 1.33016}};
    static int failed, checks;
    static File out;
    static Application app;
    /** The field trips' robot: its sensor frames, its rotation readings, its saved answers. */
    final Field fld = new Field();
    Locator.Place place;
    ActivityController<RainbowActivity> ctrl;
    RainbowActivity a;
    Object texture0;
    Field.Sensorful sf;
    /** Where the phone truly points (its axes into east-north-up, true north). */
    double[] trueDev;

    interface Px {
        boolean is(int c);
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
    public void rainbow() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "rainbow");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));
        // Back as the phone has it: the app targets SDK 37, where predictive back is on (Robolectric's manifest parser
        // doesn't turn it on by itself)
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        for (int k = 0; k < fld.noise.length; k++) fld.noise[k] = (float) fld.rnd.nextGaussian();

        // a December morning at 39° N with the Sun 20° up in the south-east
        long now = System.currentTimeMillis();
        place = Field.placeWith(SUN_ALT, now);
        fld.place = place;
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(place.lonDeg / 15))));
        double[] s0 = sunNow();
        say(String.format(Locale.US, "place 39.0, %.0f: the Sun %.2f° up (as seen) at %.1f°", place.lonDeg, altDeg(s0), azDeg(s0)));

        // the phone's main camera, zooming out onto the ultrawide at 0.5x (frames 1600 px long: a 1600 x 1200 YUV size), and
        // its rotation sensor
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        CameraCharacteristics cc = Window.camera((float) Field.FOCAL_MM, 1.68f, (float) Field.SENSOR_W_MM, (float) Field.SENSOR_H_MM, 10f,
                Field.SENSOR_W, Field.SENSOR_H);
        ShadowCameraCharacteristics scc = Shadow.extract(cc);
        scc.set(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE, new Range<Float>(0.5f, 10f));
        scc.set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, StreamConfigurationMapBuilder.newBuilder()
                .addOutputSize(ImageFormat.RAW_SENSOR, new Size(Field.SENSOR_W, Field.SENSOR_H))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(Field.SENSOR_W, Field.SENSOR_H))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(1920, 1440)).addOutputSize(ImageFormat.YUV_420_888, new Size(1600, 1200))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(800, 600)).addOutputSize(ImageFormat.YUV_420_888, new Size(640, 480))
                .addOutputSize(new Size(1440, 1080)).build());
        Shadows.shadowOf(cm).addCamera("0", cc);
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        fld.ssm = Shadows.shadowOf(sm);
        fld.rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        fld.ssm.addSensor(fld.rv);

        // nothing asked of the internet: today's NOAA report as if fetched a minute ago, no planes, the sunset colours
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
        fld.sunsetFixture();
        ShadowLog.clear();

        Intent in = dayTab(false);
        lab(in);
        again();
        dayTab(true);

        say(String.format(Locale.US, "==== %d problems (%d checks, %.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab

    /** The Day tab's Rainbow Lab card, and (before) what its button opens. */
    Intent dayTab(boolean after) throws Exception {
        say(after ? "== the Day tab's card after" : "== the Day tab's Rainbow Lab card");
        ActivityController<DayActivity> dc = Robolectric.buildActivity(DayActivity.class).setup();
        DayActivity d = dc.get();
        Day.layout(d);
        final TextView line = (TextView) Moon.field(d, "rainbowLine");
        fld.waitFor(() -> line.getText().length() > 0, 10_000);
        String all = Day.texts(d.findViewById(android.R.id.content)), rl = line.getText().toString();
        say("  " + rl.replace("\n", " / "));
        check("the card: RAINBOW LAB, make a rainbow and measure it", all.contains("RAINBOW LAB") && all.contains("Make a rainbow and measure it"), "");
        sunWords("its line", rl);
        SkyHunt h = Hunt.load(app);
        int got = 0;
        for (String[] k : SkyHunt.RAINBOW_CARDS) if (h.has(k[0])) got++;
        String cards = after ? got + " of the Lab's " + SkyHunt.RAINBOW_CARDS.length + " cards caught." : "No rainbows measured yet.";
        check("and the Lab's cards: \"" + cards + "\"", rl.endsWith("\n" + cards) && (!after || got >= 7), rl);
        Intent i = null;
        View b = d.findViewById(android.R.id.content).findViewWithTag("day:rainbowlab");
        if (!after) {
            check("its button: Open the Rainbow Lab", b instanceof Button && ((Button) b).getText().toString().equals("Open the Rainbow Lab")
                    && b.isShown(), "");
            if (b != null) Monkey.tap(b, 0.5f, 0.5f);
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            i = Shadows.shadowOf(d).getNextStartedActivity();
            check("a tap on it opens the Rainbow Lab", i != null && i.getComponent() != null && RainbowActivity.class.getName().equals(i.getComponent().getClassName()),
                    i == null ? "nothing" : String.valueOf(i.getComponent()));
        }
        Day.whole(d, after ? "14_day_after" : "1_day");
        dc.pause().stop().destroy();
        if (i == null) i = new Intent(app, RainbowActivity.class);
        return i;
    }

    /** "The Sun is 20° up: low enough for a rainbow in a shower, ... its top 22° above the horizon": the robot's Sun. */
    void sunWords(String what, String s) {
        Matcher m = Pattern.compile("^The Sun is (\\d+)° up: low enough for a rainbow in a shower, on the other side of the sky with its top (\\d+)° "
                + "above the horizon\\. A hose makes one whenever the Sun shines\\.").matcher(s);
        double alt = altDeg(sunNow());
        boolean ok = m.find() && Math.abs(Integer.parseInt(m.group(1)) - alt) <= 0.6 && Integer.parseInt(m.group(2)) == 42 - Integer.parseInt(m.group(1));
        check(what + ": the Sun's height (the robot's " + String.format(Locale.US, "%.2f°", alt) + "), low enough, the bow's top 42° less", ok, s.split("\n")[0]);
    }

    // ------------------------------------------------------------------------------------------------
    // the Lab

    void lab(Intent in) throws Exception {
        say("== the Rainbow Lab");
        ActivityInfo ai = app.getPackageManager().getActivityInfo(new ComponentName(app, RainbowActivity.class), 0);
        check("held upright: the screen doesn't turn (portrait in the manifest)", ai.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "");
        int opens0 = FakeHaloCamera.opens;
        ctrl = Robolectric.buildActivity(RainbowActivity.class, in).setup();
        a = ctrl.get();
        Shadows.shadowOf(a).setIsTaskRoot(false);
        Day.layout(a);
        // the live picture's surface is there, as on the phone once the screen shows
        texture0 = Day.available((android.view.TextureView) Moon.field(a, "texture"));
        String all = Day.texts(a.findViewById(android.R.id.content));
        check("before the compass reads: waiting, the camera shut", a.status.getText().toString().equals("Waiting for the phone's compass and tilt…")
                && a.camera == null && FakeHaloCamera.opens == opens0, a.status.getText().toString());
        check("Measure and Snap off", !btn("measureBtn").isEnabled() && !btn("snapBtn").isEnabled(), "");
        sunWords("the Lab's Sun line", a.sunLine.getText().toString());
        check("how to make one, staying safe and dry (six rules), the diary, the cards, what's going on", all.contains("MAKE YOUR OWN RAINBOW")
                && all.contains("STAY SAFE AND DRY") && all.contains("6. On sunny summer afternoons") && all.contains("YOUR RAINBOWS")
                && all.contains("THE RAINBOW LAB'S CARDS") && all.contains("WHAT'S GOING ON"), "");
        check("the safety rule says 60° of the Sun, the Lab's own limit", all.contains("within 60° of the Sun") && RainbowActivity.SUN_SHUT_DEG == 60
                && RainbowActivity.SUN_OPEN_DEG == 66, "");
        check("no rainbows yet: the diary says what goes in it", text("diaryText").startsWith("Each rainbow you measure goes in here."), text("diaryText"));
        LinearLayout cards = (LinearLayout) Moon.field(a, "cardsBox");
        int open = 0;
        for (int k = 0; k < cards.getChildCount(); k++) if (((TextView) cards.getChildAt(k)).getText().toString().startsWith("○ ")) open++;
        check("the fourteen cards, none caught, each with how", text("cardsHead").equals("None caught yet: measure your first rainbow!") && open == 14
                && cards.getChildCount() == 14, text("cardsHead") + ", " + open + " open");
        Window.screenOf(a, "2_lab_waiting");

        // the robot's sums first: where RainbowSim's camera points is where the phone's axes say
        RainbowSim.Scene sc = scene("a double bow from a shower", 12, 0, 11);
        double[] M = RainbowSim.pose(sc.camAlt, (sc.sunAz + 180) % 360, 0), H = SkyWindow.viewToEnu(Window.hold((sc.sunAz + 180) % 360, sc.camAlt, 0));
        double worst = 0;
        for (int k = 0; k < 9; k++) worst = Math.max(worst, Math.abs(M[k] - H[k]));
        if (worst > 1e-9) throw new AssertionError("the robot's poses disagree: " + worst);

        // the phone held up toward the shower: the first reading opens the camera
        trueDev = devOf(sc);
        fld.rotation(trueDev, 4);
        HaloCamera cam = a.camera;
        double fov = Math.toDegrees(2 * Math.atan(Field.SENSOR_W_MM / (2 * Field.FOCAL_MM * 0.5)));
        check("a reading: the camera opens", cam != null && FakeHaloCamera.opens == opens0 + 1, "");
        if (cam == null) throw new AssertionError("no camera");
        check("the widest: the main camera zoomed out to 0.5x, its angle from the lens", "0".equals(cam.cameraId) && cam.zoom == 0.5f
                && Math.abs(a.fovLong - fov) < 0.01, String.format(Locale.US, "%.2f° across (the robot's %.2f°)", a.fovLong, fov));
        check("what to do", a.status.getText().toString().equals("Put the circles on the bow, hold still, then tap Measure."), a.status.getText().toString());
        check("Snap on, Measure waits for a frame", btn("snapBtn").isEnabled() && !btn("measureBtn").isEnabled(), "");
        sf = sensorful();
        say(String.format(Locale.US, "  frames %dx%d", sf.ow, sf.oh));
        RainbowSim.Shot shot = draw(sc);
        frame(shot);
        check("a frame: Measure on", btn("measureBtn").isEnabled(), "");
        circles(shot);
        sunGuard();

        // what isn't a rainbow, then a double bow, a fogbow, a hose's stripes
        refusals();
        doubleBow();
        fogbow();
        stripes();
        snap();
        pauseResume();
        back();
    }

    // ------------------------------------------------------------------------------------------------
    // the circles on the live picture

    void circles(RainbowSim.Shot shot) throws Exception {
        say("== the circles on the live picture");
        Day.layout(a);
        View cv = a.circles;
        int w = cv.getWidth(), h = cv.getHeight();
        check("the live picture three wide, four tall", w == a.getResources().getDisplayMetrics().widthPixels && Math.abs(h - w * 4 / 3) <= 1, w + " x " + h);
        int[] px = pixels(cv);
        // the robot's own: the phone's pose as its compass says (9° off), the shadow of your head opposite the Sun
        double[] Mb = believedView(), anti = neg(sunNow());
        double f = (h / 2.0) / Math.tan(Math.toRadians(a.fovLong / 2));
        double[] p = project(Mb, f, w, h, anti);
        double cross = p == null ? 0 : crossAt(px, w, h, p[0], p[1], 24, 34);
        check("the cross on the shadow of your head, where the compass puts it", p != null && cross > 0.8,
                p == null ? "behind" : String.format(Locale.US, "at %.0f, %.0f: %.0f%% of its arms white", p[0], p[1], 100 * cross));
        double off = p == null ? 0 : crossAt(px, w, h, p[0] + 60, p[1] - 40, 24, 34);
        check("  and not somewhere else", off < 0.2, String.format(Locale.US, "%.0f%%", 100 * off));
        // the rings: Descartes's radii worked here, red outside blue, dashed
        double rR = descartes(1, waterAt(640)), rG = descartes(1, waterAt(540)), rB = descartes(1, waterAt(450)), r2 = descartes(2, WATER_D);
        Px red = c -> r(c) > 140 && g(c) < 115 && b(c) < 115, blue = c -> b(c) > 140 && r(c) < 110 && g(c) < 170 && b(c) > g(c) + 40,
                grey = c -> r(c) > 140 && r(c) < 215 && Math.abs(r(c) - g(c)) < 14 && Math.abs(g(c) - b(c)) < 14;
        double cr = ringCover(px, w, h, Mb, f, anti, rR, red), crIn = ringCover(px, w, h, Mb, f, anti, rB, red);
        double cb = ringCover(px, w, h, Mb, f, anti, rB, blue), cbOut = ringCover(px, w, h, Mb, f, anti, rR, blue);
        double c2 = ringCover(px, w, h, Mb, f, anti, r2, grey), cNone = ringCover(px, w, h, Mb, f, anti, 38.5, red);
        say(String.format(Locale.US, "  rings (Descartes here: red %.2f°, green %.2f°, blue %.2f°, second %.2f°): red %.2f (%.2f at blue's), blue %.2f "
                + "(%.2f at red's), second %.2f, red at 38.5° %.2f", rR, rG, rB, r2, cr, crIn, cb, cbOut, c2, cNone));
        check("the main bow's red ring at Descartes's 42.3° round the shadow, dashed", cr > 0.45 && cr < 0.93, String.format(Locale.US, "%.0f%% drawn", 100 * cr));
        check("  its blue ring at 41.2°: red outside, blue inside", cb > 0.45 && cb < 0.93 && crIn < 0.1 && cbOut < 0.1,
                String.format(Locale.US, "blue %.0f%%; red at blue's %.0f%%, blue at red's %.0f%%", 100 * cb, 100 * crIn, 100 * cbOut));
        check("  the second bow's ring at 50.9°, dashed", c2 > 0.3 && c2 < 0.85, String.format(Locale.US, "%.0f%% drawn", 100 * c2));
        check("  and no ring where there's none (38.5°, inside the blue; the 42° label sits just outside the red)", cNone < 0.05, String.format(Locale.US, "%.0f%%", 100 * cNone));
        int pink = count(px, c -> r(c) > 235 && g(c) > 110 && g(c) < 170 && b(c) > 100 && b(c) < 160);
        check("  the rings named (\"rainbow, 42°\" in pink)", pink > 40, pink + " px");
        live(shot, "3_live_double_bow");

        // held up high: the shadow below the picture, an arrow to it
        double[] keep = trueDev;
        double[] sun = sunNow();
        double[] believed = Window.hold(azDeg(sun) + 180 + 25, 42, 0);
        point(Rot.mul(SkyWindowActivity.rz(-COMPASS), believed));
        px = pixels(cv);
        double[] Mu = SkyWindow.viewToEnu(believed);
        double[] q = {Mu[0] * anti[0] + Mu[3] * anti[1] + Mu[6] * anti[2], Mu[1] * anti[0] + Mu[4] * anti[1] + Mu[7] * anti[2],
                Mu[2] * anti[0] + Mu[5] * anti[1] + Mu[8] * anti[2]};
        double dx = q[2] > 0.05 ? q[0] / q[2] : q[0], dy = q[2] > 0.05 ? q[1] / q[2] : q[1], n = Math.hypot(dx, dy);
        dx /= n;
        dy /= n;
        float d = a.getResources().getDisplayMetrics().density;
        double m = 34 * d, s = Math.min(Math.abs(dx) > 1e-9 ? (w / 2.0 - m) / Math.abs(dx) : 1e9, Math.abs(dy) > 1e-9 ? (h / 2.0 - m) / Math.abs(dy) : 1e9);
        double ax = w / 2.0 + dx * s + dx * 9 * d, ay = h / 2.0 + dy * s + dy * 9 * d;
        int near = 0, top = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!white(px[y * w + x])) continue;
                if (Math.hypot(x - ax, y - ay) < 14 * d) near++;
                if (y < h * 0.4) top++;
            }
        }
        boolean offPic = project(Mu, f, w, h, anti) == null || !inside(project(Mu, f, w, h, anti), w, h, 0);
        check("held up 42° high: the shadow off the picture, an arrow at the edge toward it", offPic && near > 150 && top == 0,
                String.format(Locale.US, "arrow at %.0f, %.0f (down %s): %d white px there, %d in the top", ax, ay, dx < 0 ? "and left" : "and right", near, top));
        Moon.save(bitmap(px, w, h), "4_live_arrow");
        point(keep);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sun guard

    void sunGuard() throws Exception {
        say("== the Sun guard");
        HaloCamera cam = a.camera;
        int opens = FakeHaloCamera.opens;
        check("not buzzed yet", Shadows.shadowOf(a.circles).lastHapticFeedbackPerformed() != HapticFeedbackConstants.REJECT, "");
        double[] keep = trueDev;
        pointFromSun(55);
        check("turned 55° from the Sun (as the compass says): the camera shuts", a.sunShut && a.camera == null && cam.closed,
                String.format(Locale.US, "the Lab's %.1f°", a.fromSun()));
        check("  it says why", a.status.getText().toString().startsWith("That's toward the Sun! The camera is off until you turn away."), a.status.getText().toString());
        check("  and buzzes", Shadows.shadowOf(a.circles).lastHapticFeedbackPerformed() == HapticFeedbackConstants.REJECT, "");
        check("  Measure and Snap off", !btn("measureBtn").isEnabled() && !btn("snapBtn").isEnabled(), "");
        int[] px = pixels(a.circles);
        int redPx = count(px, c -> r(c) > 110 && r(c) < 160 && g(c) < 50 && b(c) < 50);
        check("  the picture red", redPx > 0.85 * px.length, String.format(Locale.US, "%.0f%% red", 100.0 * redPx / px.length));
        Window.screenOf(a, "5_sun_shut");
        pointFromSun(70);
        check("turned 70° away at once: still shut (1.5 s first)", a.sunShut && a.camera == null && FakeHaloCamera.opens == opens,
                String.format(Locale.US, "the Lab's %.1f°", a.fromSun()));
        pointFromSun(63);
        ShadowLooper.idleMainLooper(2000, TimeUnit.MILLISECONDS);
        pointFromSun(63);
        check("63° from it, two seconds on: still shut (it opens at 66°)", a.sunShut && a.camera == null && FakeHaloCamera.opens == opens,
                String.format(Locale.US, "the Lab's %.1f°", a.fromSun()));
        pointFromSun(70);
        check("70° from it: the camera opens again", !a.sunShut && a.camera != null && a.camera != cam && FakeHaloCamera.opens == opens + 1,
                String.format(Locale.US, "the Lab's %.1f°", a.fromSun()));
        check("  what to do again", a.status.getText().toString().equals("Put the circles on the bow, hold still, then tap Measure."), a.status.getText().toString());
        px = pixels(a.circles);
        redPx = count(px, c -> r(c) > 110 && r(c) < 160 && g(c) < 50 && b(c) < 50);
        check("  the red gone", redPx < 0.01 * px.length, redPx + " px");
        point(keep);
        sf = sensorful();
    }

    /** The phone held at the Sun's height so its back points (as its compass says) {@code sep} degrees from the Sun. */
    void pointFromSun(double sep) {
        double[] sun = sunNow();
        double h = Math.asin(sun[2]), cosD = (Math.cos(Math.toRadians(sep)) - Math.sin(h) * Math.sin(h)) / (Math.cos(h) * Math.cos(h));
        double[] believed = Window.hold(azDeg(sun) + Math.toDegrees(Math.acos(cosD)), Math.toDegrees(h), 0);
        point(Rot.mul(SkyWindowActivity.rz(-COMPASS), believed));
    }

    // ------------------------------------------------------------------------------------------------
    // measuring

    /** What the screen showed for a measure: the headline, the line under it, the story, and the picture. */
    static final class Shown {
        String head = "", sub = "", story = "", kicker = "";
        /** The Lab's log line for this measure (its numbers to two places). */
        String log = "";
        Bitmap picture;
        RainbowActivity.Chart chart;
        Button share, again;
        boolean saving;
    }

    /** The phone pointed as the scene's camera, the picture handed over, Measure tapped; what the screen shows. */
    Shown measure(String what, RainbowSim.Scene sc, RainbowSim.Shot shot) throws Exception {
        trueDev = devOf(sc);
        point(trueDev);
        frame(shot);
        point(trueDev);
        final LinearLayout rb = (LinearLayout) Moon.field(a, "resultBox");
        final View before = rb.getChildCount() > 0 ? rb.getChildAt(0) : null;
        int clicks = ShadowMediaActionSound.getPlayCount(MediaActionSound.SHUTTER_CLICK);
        Button mb = btn("measureBtn");
        boolean on = mb.isEnabled();
        Monkey.tap(mb, 0.5f, 0.5f);
        TextView bar = (TextView) Moon.field(a, "barText");
        boolean working = bar.getVisibility() == View.VISIBLE && !mb.isEnabled() && ShadowMediaActionSound.getPlayCount(MediaActionSound.SHUTTER_CLICK) == clicks + 1;
        long t0 = System.currentTimeMillis();
        fld.waitFor(() -> Moon.field(a, "job") == null && rb.getChildCount() > 0 && rb.getChildAt(0) != before, 180_000);
        String log = lastLog();
        say(String.format(Locale.US, "  (%s measured in %.1f s) %s", what, (System.currentTimeMillis() - t0) / 1000.0, log));
        check(what + ": Measure on, tapped: the click, the bar, the button off while it works", on && working, bar.getText().toString());
        Shown s = new Shown();
        s.log = log;
        List<TextView> tv = new ArrayList<TextView>();
        collect(rb, tv);
        if (tv.size() > 0) s.head = tv.get(0).getText().toString();
        if (tv.size() > 1) s.sub = tv.get(1).getText().toString();
        for (int k = 0; k < tv.size(); k++) {
            String t = tv.get(k).getText().toString();
            if ((t.equals("WHAT YOU MEASURED") || t.equals("WHY NOT")) && k + 1 < tv.size()) {
                s.kicker = t;
                s.story = tv.get(k + 1).getText().toString();
            }
        }
        s.picture = (Bitmap) Moon.field(a, "shown");
        s.chart = find(rb, RainbowActivity.Chart.class);
        for (Button b : finds(rb, Button.class)) {
            if (b.getText().toString().equals("Share")) s.share = b;
            if (b.getText().toString().equals("Measure again")) s.again = b;
        }
        say("  " + s.head + (s.sub.isEmpty() ? "" : " · " + s.sub) + "\n    " + s.story.replace("\n\n", "\n    "));
        check(what + ": the result in view, Measure on again", rb.getVisibility() == View.VISIBLE && btn("measureBtn").isEnabled()
                && bar.getVisibility() == View.GONE, "");
        return s;
    }

    void refusals() throws Exception {
        say("== what isn't a rainbow");
        int rows = FakeMediaStore.rows.size();
        RainbowSim.Scene sc = scene("a plain sky", 12, 0, 11);
        sc.noBow = true;
        Shown s = measure("a plain sky", sc, draw(sc));
        check("a plain sky: no rainbow measured, and why", s.head.equals("No rainbow measured") && s.kicker.equals("WHY NOT") && s.story.length() > 40
                && s.sub.startsWith("Dashed:"), s.story);
        check("  the picture with the dashed rings where the compass puts them (no ring of its own)", s.picture != null && dashedOn(s.picture) > 0.3,
                String.format(Locale.US, "%.0f%% of the 42° ring drawn", 100 * dashedOn(s.picture)));
        check("  Share hidden, nothing in the diary, nothing caught", s.share != null && s.share.getVisibility() == View.GONE
                && RainbowActivity.readDiary(app).length() == 0 && !Hunt.load(app).has("bow:own"), "");
        Window.screenOf(a, "6_plain_sky");

        sc = scene("colours the wrong way round", 12, 0, 24);
        sc.aMm = 0.5;
        sc.contrast = 0.25;
        sc.reversed = true;
        sc.second = false;
        s = measure("colours the wrong way round", sc, draw(sc));
        check("colours the wrong way round: refused as such", s.head.equals("No rainbow measured") && s.story.equals("Its colours are the wrong way round "
                + "for a rainbow: a real one always has red on the outside. A painted or printed rainbow?"), s.story);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        check("  nothing saved, nothing in the diary, no card", FakeMediaStore.rows.size() == rows && RainbowActivity.readDiary(app).length() == 0
                && !Hunt.load(app).has("bow:own") && !Hunt.load(app).has("bow:colours"), (FakeMediaStore.rows.size() - rows) + " saved");
    }

    void doubleBow() throws Exception {
        say("== a double rainbow from a shower");
        RainbowSim.Scene sc = scene("a double bow", 12, 0, 11);
        sc.aMm = 0.5;
        sc.contrast = 0.25;
        RainbowSim.Shot shot = draw(sc);
        check("(the robot's Descartes agrees with the simulator's: " + String.format(Locale.US, "%.3f° and %.3f°)", descartes(1, WATER_D),
                descartes(2, WATER_D)), Math.abs(shot.R1 - descartes(1, WATER_D)) < 0.01 && Math.abs(shot.R2 - descartes(2, WATER_D)) < 0.01,
                String.format(Locale.US, "%.3f°, %.3f°", shot.R1, shot.R2));
        int rows = FakeMediaStore.rows.size(), t0 = Field.toasts().size();
        Field.clearSounds();
        Shown s = measure("a double bow", sc, shot);
        check("a double bow: \"A double rainbow, measured!\"", s.head.equals("A double rainbow, measured!") && s.kicker.equals("WHAT YOU MEASURED"), s.head);
        Matcher m = Pattern.compile("^Water's index: (1\\.\\d{4}) ± (0\\.\\d{4}) \\(the textbook's: 1\\.333\\)$").matcher(s.sub);
        double n = m.find() ? Double.parseDouble(m.group(1)) : Double.NaN;
        check("  water's index (from the gap, to four places) within 0.002 of the 1.33299 it was drawn with", Math.abs(n - WATER_D) < 0.002, s.sub);
        double[] peak = nums(s.story, "Its brightest ring is ([0-9.]+)° from the shadow of your head\\. The textbook's rainbow, measured the same way: ([0-9.]+)°\\.");
        check("  its brightest ring within 0.25° of the drawn one's", Math.abs(peak[0] - shot.peak1) < 0.25,
                String.format(Locale.US, "%.1f° against %.3f°", peak[0], shot.peak1));
        double[] main = nums(s.story, "Water's index from your rainbow: ([0-9.]+) ± ([0-9.]+); the textbook: 1\\.333\\.");
        check("  water's index from the main bow alone within 0.005", Math.abs(main[0] - WATER_D) < 0.0055, String.format(Locale.US, "%.3f", main[0]));
        // the gap is Descartes's (between the two bows' fitted rings, not their brightest stripes): the robot's own Descartes
        // at the index the words give, and at the drawn water's
        double[] gap = nums(s.story, "From the ([0-9.]+)° gap between your two bows: ([0-9.]+) ± ([0-9.]+)\\.");
        double gapAtN = descartes(2, gap[1]) - descartes(1, gap[1]), gapDrawn = descartes(2, WATER_D) - descartes(1, WATER_D);
        check("  from the gap: within 0.002; the gap Descartes's for that index, and within 0.15° of the drawn water's", Math.abs(gap[1] - WATER_D) < 0.002
                && Math.abs(gap[0] - gapAtN) < 0.08 && Math.abs(gap[0] - gapDrawn) < 0.15,
                String.format(Locale.US, "%.1f°: %.4f (Descartes's gap there %.3f°, the drawn water's %.3f°)", gap[0], gap[1], gapAtN, gapDrawn));
        // the second bow from the camera's YUV frames: 3.11 found it at 51.40° against 51.67° drawn (the camera's colours
        // cut toward zero, and its top looked for with the sky in it); 3.12: within 0.1°, as the words give it
        double[] second = nums(s.story, "The second bow is ([0-9.]+)° out \\(the textbook's: ([0-9.]+)°\\), with its colours the other way round");
        check("  the second bow within 0.1° of the drawn one's (as the words round it), the textbook's too, its colours turned round",
                Math.abs(second[0] - shot.peak2) < 0.1 + 0.05 && Math.abs(second[1] - shot.peak2) < 0.1 + 0.05 && Math.abs(secondPeak(s) - shot.peak2) < 0.1,
                String.format(Locale.US, "%.1f° (the textbook's %.1f°; %.3f° before rounding) against %.3f°", second[0], second[1], secondPeak(s), shot.peak2));
        double[] spread = nums(s.story, "Red is on the outside and blue inside, ([0-9.]+)° apart; the textbook's are ([0-9.]+)° apart\\.");
        check("  red outside, blue inside, spread half a degree or more", spread[0] >= 0.5 && spread[1] >= 0.5, s.story.contains("Red is on the outside") ? "" : "not said");
        check("  Alexander's dark band", s.story.contains("% darker than inside the main bow: Alexander's dark band"), "");
        double[] arc = nums(s.story, "You measured (\\d+)° of its circle\\.");
        check("  how much of the circle", arc[0] >= 60 && arc[0] < 300, String.format(Locale.US, "%.0f°", arc[0]));
        // the light across both bows
        check("  the light across your bow: the main bow and the second", s.chart != null && s.chart.panels.size() == 2
                && s.chart.panels.get(0).title.equals("The main bow") && s.chart.panels.get(1).title.equals("The second bow")
                && Math.abs(s.chart.panels.get(0).peak - peak[0]) < 0.06 && Math.abs(lumPeak(s.chart.panels.get(0)) - peak[0]) < 0.6,
                s.chart == null ? "no chart" : String.format(Locale.US, "its curve's top at %.2f°", lumPeak(s.chart.panels.get(0))));
        // the picture: the ring round where the bow truly is (the compass's 9° seen through), at the measured radius
        double[] centre = Rot.mulVec(SkyWindowActivity.rz(COMPASS), neg(sunNow()));
        double ring = pictureRing(s.picture, centre, peak[0]), ring2 = pictureRing(s.picture, centre, second[0]);
        double[] pc = project(pictureView(), pictureF(), 1200, 1600, centre);
        double cross = pc == null || s.picture == null ? 0 : crossAt(px(s.picture), 1200, 1600, pc[0], pc[1], 10, 34);
        check("  the picture: the white ring on the bow, round where it truly is, and the second's", ring > 0.7 && ring2 > 0.7,
                String.format(Locale.US, "%.0f%% and %.0f%% of them white", 100 * ring, 100 * ring2));
        check("  the cross on the shadow of your head, as found (9° from where the compass put it)", cross > 0.8, String.format(Locale.US, "%.0f%%", 100 * cross));
        Moon.save(s.picture, "7_double_bow_picture");
        Window.screenOf(a, "7_double_bow");
        Day.whole(a, "7_double_bow_whole");

        // saved, its words, no place; Share
        fld.waitFor(() -> s.share != null && s.share.isEnabled(), 20_000);
        List<Long> fresh = newRows(rows);
        File jpg = fresh.size() == 1 ? fileOf(fresh.get(0)) : null;
        String name = fresh.size() == 1 ? FakeMediaStore.rows.get(fresh.get(0)).getAsString(MediaStore.MediaColumns.DISPLAY_NAME) : "";
        check("  the photo saved once, as Rainbow_ and the time", fresh.size() == 1 && name.matches("Rainbow_\\d{8}_\\d{6}\\.jpg")
                && Math.abs(stampMs(name) - System.currentTimeMillis()) < 5 * 60_000L, name);
        String what = String.format(Locale.US, "a double rainbow, %.1f° (the textbook's %.1f°), water %s", peak[0], peak[1],
                s.sub.indexOf(" (") > 15 ? s.sub.substring(15, s.sub.indexOf(" (")) : "?");
        exif(jpg, what, 1200, 1600);
        check("  \"Saved in Pictures/NightSky\"", Field.toastAfter(t0, "Saved in Pictures/NightSky") != null, "");
        if (s.share != null) Monkey.tap(s.share, 0.5f, 0.5f);
        Intent si = Shadows.shadowOf(a).getNextStartedActivity();
        Intent send = si != null ? (Intent) si.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        check("  Share sends the saved photo", si != null && Intent.ACTION_CHOOSER.equals(si.getAction()) && send != null && Intent.ACTION_SEND.equals(send.getAction())
                && "image/jpeg".equals(send.getType()) && Moon.field(a, "saved") != null
                && String.valueOf(Moon.field(a, "saved")).equals(String.valueOf(send.getParcelableExtra(Intent.EXTRA_STREAM))), "");
        // the diary
        JSONArray diary = RainbowActivity.readDiary(app);
        check("  in the diary: " + what, diary.length() == 1 && diary.getJSONObject(0).getString("what").equals(what)
                && text("diaryText").endsWith(": " + what) && !text("diaryText").contains("\n"), text("diaryText"));
        // the cards and the Descartes badge
        String[] want = {"bow:own", "bow:measured", "bow:colours", "bow:index", "bow:second", "day:rainbow", "day:rainbow2"};
        fld.waitFor(() -> Hunt.load(app).badges.containsKey("descartes") && Field.toastWith(t0, "Badge: Descartes") != null, 30_000);
        SkyHunt h = Hunt.load(app);
        check("  the cards: own, measured, Newton's colours, water, the second bow and the daytime sky's two rainbows", hasAll(h, want), caught(h));
        check("  not the fogbow's, the stripes', salt water's, the whole circle's, the Moon's or a reflection's", !h.has("bow:fog") && !h.has("bow:super")
                && !h.has("bow:salt") && !h.has("bow:circle") && !h.has("bow:moon") && !h.has("bow:reflect") && !h.has("bow:sunset"), "");
        check("  the Descartes badge (water and the second bow), not Young's yet", h.badges.containsKey("descartes") && !h.badges.containsKey("young"),
                h.badges.keySet().toString());
        String toast = Field.toastWith(t0, "Sky Hunt:");
        check("  the banner: the new cards and the badge, with its sound", toast != null && toast.contains("New card: ") && toast.contains("Badge: Descartes")
                && (Field.made()[Chimes.BADGE] != null || Field.made()[Chimes.RANK] != null), String.valueOf(toast));
        File snap = Hunt.snapFile(app, Hunt.snapName("bow:own"));
        Bitmap sb = snap.exists() ? BitmapFactory.decodeFile(snap.getPath()) : null;
        check("  the card's snapshot kept, " + Hunt.SNAP + " px square", sb != null && sb.getWidth() == Hunt.SNAP && sb.getHeight() == Hunt.SNAP, snap.getName());
        cardsShown(h);
        // Measure again: the result put away
        if (s.again != null) Monkey.tap(s.again, 0.5f, 0.5f);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        check("Measure again puts the result away", ((View) Moon.field(a, "resultBox")).getVisibility() == View.GONE, "");
    }

    void fogbow() throws Exception {
        say("== a fogbow");
        RainbowSim.Scene sc = scene("a fogbow", 5, 0, 18);
        sc.aMm = 0.025;
        sc.contrast = 0.25;
        sc.natural = false;
        sc.backdrop = 2;
        sc.second = false;
        RainbowSim.Shot shot = draw(sc);
        int rows = FakeMediaStore.rows.size(), t0 = Field.toasts().size();
        // Family Hunt (3.12): Dad hunts too, so this catch is offered to him
        Family.Hunter dad = Hunters.begin(app, "Sam", "Dad");
        Shown s = measure("a fogbow", sc, shot);
        bothSaw(t0, dad, new String[]{"bow:own", "bow:measured", "bow:fog"});
        double[] sub = nums(s.sub, "^([0-9.]+)° from the shadow of your head, ([0-9.]+)° wide$");
        check("a fogbow: \"A fogbow!\", wide and white", s.head.equals("A fogbow!") && sub[1] >= 3, s.sub);
        check("  its brightest ring within 0.35° of the drawn one's", Math.abs(sub[0] - shot.peak1) < 0.35, String.format(Locale.US, "%.1f° against %.3f°", sub[0], shot.peak1));
        double[] drops = nums(s.story, "^Tiny fog drops, about ([0-9.]+) mm across, make a wide white bow");
        check("  its drops' size from the bow: about 0.05 mm, as drawn", Math.abs(drops[0] - 2 * sc.aMm) <= 0.02, String.format(Locale.US, "%.2f mm", drops[0]));
        check("  why it's white", s.story.contains("the colours overlap into white"), "");
        double ring = pictureRing(s.picture, Rot.mulVec(SkyWindowActivity.rz(COMPASS), neg(sunNow())), sub[0]);
        check("  the picture's ring on the fogbow", ring > 0.7, String.format(Locale.US, "%.0f%% white", 100 * ring));
        Moon.save(s.picture, "8_fogbow_picture");
        fld.waitFor(() -> Hunt.load(app).has("bow:fog") && newRows(rows).size() == 1, 30_000);
        SkyHunt h = Hunt.load(app);
        check("  saved, in the diary, the fogbow's card; not Young's Waves yet (no stripes)", newRows(rows).size() == 1 && h.has("bow:fog")
                && !h.badges.containsKey("young") && RainbowActivity.readDiary(app).getJSONObject(0).getString("what")
                .equals(String.format(Locale.US, "a fogbow, %.1f° from your shadow and %.1f° wide", sub[0], sub[1])), caught(h));
        check("  no rainbow cards a fogbow can't earn (water, colours, the second bow)", s.chart != null && s.chart.panels.size() == 1
                && s.chart.panels.get(0).title.equals("Your fogbow") && Field.toastWith(t0, "Sky Hunt: New card: A fogbow") != null, String.valueOf(Field.toastWith(t0, "Sky Hunt")));
        Window.screenOf(a, "8_fogbow");
    }

    /**
     * Family Hunt's "Both saw it" (3.12) after a Lab catch of {@code ids}: the card over the Lab ("For Sam: ..."), Dad's ✓
     * (tagged both:2) tapped as a finger does, and Dad's own album with the catches at his own points (new to him: the
     * card's, not doubled, the stars didn't check them), Sam's album as it was, Dad's snapshot in his own folder; the card
     * gone once its answer's been read. Then Dad removed: one hunter again, his album gone.
     */
    void bothSaw(int t0, Family.Hunter dad, String[] ids) throws Exception {
        say("  -- Both saw it: Dad hunts too");
        check("  a second hunter: Dad, number 2", dad != null && dad.id == 2 && Hunters.family(app).isFamily(), dad == null ? "none" : dad.id + " " + dad.name);
        if (dad == null) return;
        // the catches all made (the banner comes after them), the main thread's clock held still meanwhile: the offer's 8 s
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end && Field.toastWith(t0, "Sky Hunt:") == null) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(20);
        }
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS); // its fade in
        View content = a.findViewById(android.R.id.content);
        View card = content.findViewWithTag(BothSaw.TAG), tick = content.findViewWithTag("both:2");
        SkyHunt.Deck deck = Hunt.deck(app);
        String want = "● For Sam: " + cap(deck.get(ids[0]).title()) + ", " + cap(deck.get(ids[1]).title())
                + (ids.length > 2 ? " and " + (ids.length - 2) + " more" : "");
        String who = card instanceof BothSaw ? ((BothSaw) card).who.getText().toString() : "";
        check("  the catch offered over the Lab: \"" + want + "\", \"Both saw it?\"", card instanceof BothSaw && card.isShown() && card.getAlpha() > 0.99f
                && who.equals(want) && ((BothSaw) card).ask.getText().toString().equals("Both saw it?"), who);
        check("  a ✓ for Dad (both:2), none for Sam who caught it", tick instanceof Button && ((Button) tick).getText().toString().equals("✓ Dad") && tick.isEnabled()
                && content.findViewWithTag("both:1") == null, tick instanceof Button ? ((Button) tick).getText().toString() : "no ✓");
        if (!(tick instanceof Button)) return;
        SkyHunt sam0 = Hunt.load(app, 1);
        Monkey.tap(tick, 0.5f, 0.5f);
        SkyHunt d2 = Hunt.load(app, 2), sam1 = Hunt.load(app, 1);
        // the robot's sum: each card new to Dad at its own points (the Lab's table), and any of tonight's missions it does for him
        int pts = 0;
        boolean all = true;
        for (String id : ids) {
            int p = cardPoints(id);
            SkyHunt.Caught k = d2.caught.get(id);
            all &= k != null && k.points == p;
            pts += p;
        }
        for (SkyHunt.Mission m : d2.missions) if (m.done) pts += m.points;
        SkyHunt.Caught own = d2.caught.get("bow:own");
        check("  tapped: Dad's album has bow:own at his own points (" + cardPoints("bow:own") + "), and the rest of the catch", own != null
                && own.points == cardPoints("bow:own") && all && d2.caught.size() == ids.length && d2.points == pts, d2.caught.keySet() + ", " + d2.points + " points");
        check("  the ✓ says what he got: \"Dad +" + pts + " ✓\", done (both:2:given)", ((Button) tick).getText().toString().equals("Dad +" + pts + " ✓")
                && !tick.isEnabled() && "both:2:given".equals(tick.getTag()), ((Button) tick).getText() + " " + tick.getTag());
        check("  Sam's album as it was", sam1.points == sam0.points && sam1.caught.keySet().equals(sam0.caught.keySet()), sam0.points + " -> " + sam1.points);
        File ds = own != null ? Hunt.snapFile(app, own.snap) : null;
        Bitmap db = ds != null && ds.exists() ? BitmapFactory.decodeFile(ds.getPath()) : null;
        check("  Dad's snapshot of the moment in his own folder", own != null && own.snap.equals("2/" + Hunt.snapName("bow:own")) && db != null
                && db.getWidth() == Hunt.SNAP && db.getHeight() == Hunt.SNAP, own == null ? "" : own.snap);
        Window.screenOf(a, "8_fogbow_both_saw_it");
        ShadowLooper.idleMainLooper(3000, TimeUnit.MILLISECONDS);
        check("  the card gone once its answer's been read (2.5 s)", content.findViewWithTag(BothSaw.TAG) == null && !(tick.isAttachedToWindow()), "");
        Hunters.remove(app, 2);
        check("  Dad removed: one hunter again, his album gone", !Hunters.family(app).isFamily() && Hunt.load(app, 2).caught.isEmpty()
                && Hunt.load(app).points == sam1.points, "");
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** A Lab card's points, from the Lab's own table of cards. */
    static int cardPoints(String id) {
        for (String[] c : SkyHunt.RAINBOW_CARDS) if (c[0].equals(id)) return Integer.parseInt(c[3]);
        return -1;
    }

    void stripes() throws Exception {
        say("== a hose's bow of small drops all alike: the stripes");
        RainbowSim.Scene sc = scene("the hose's stripes", -5, 30, 13);
        sc.aMm = 0.2;
        sc.sigma = 0.08;
        sc.contrast = 0.6;
        sc.natural = false;
        sc.backdrop = 1;
        sc.second = false;
        RainbowSim.Shot shot = draw(sc);
        int t0 = Field.toasts().size();
        Field.clearSounds();
        Shown s = measure("the stripes", sc, shot);
        check("a rainbow, measured", s.head.equals("A rainbow, measured!"), s.head);
        double[] peak = nums(s.story, "Its brightest ring is ([0-9.]+)° from the shadow of your head\\.");
        check("  its brightest ring within 0.25° of the drawn one's", Math.abs(peak[0] - shot.peak1) < 0.25, String.format(Locale.US, "%.1f° against %.3f°", peak[0], shot.peak1));
        double[] idx = nums(s.story, "Water's index from your rainbow: ([0-9.]+) ± ([0-9.]+);");
        check("  water's index within 0.005", Math.abs(idx[0] - WATER_D) < 0.0055, String.format(Locale.US, "%.3f", idx[0]));
        double[] st = nums(s.story, "Your drops are about ([0-9.]+) mm across: the faint stripe inside the bow is ([0-9.]+)° from it, and drops that size space it "
                + "just so \\((\\d+) stripes?");
        check("  the stripes seen, the drops' size from them: about 0.4 mm across, as drawn", st[2] >= 1 && Math.abs(st[0] - 2 * sc.aMm) <= 0.1,
                String.format(Locale.US, "%.1f mm, %.0f stripe(s) %.1f° in", st[0], st[2], st[1]));
        Moon.save(s.picture, "9_stripes_picture");
        Window.screenOf(a, "9_stripes");
        fld.waitFor(() -> Hunt.load(app).badges.containsKey("young") && Field.toastWith(t0, "Badge: Young's Waves") != null, 30_000);
        SkyHunt h = Hunt.load(app);
        check("  the stripes' card, and Young's Waves (stripes and a fogbow) with its sound", h.has("bow:super") && h.badges.containsKey("young")
                && Field.toastWith(t0, "Badge: Young's Waves") != null && (Field.made()[Chimes.BADGE] != null || Field.made()[Chimes.RANK] != null),
                h.badges.keySet().toString());
        check("  one hunter again: nothing offered (\"Both saw it?\" needs two)", a.findViewById(android.R.id.content).findViewWithTag(BothSaw.TAG) == null, "");
        JSONArray diary = RainbowActivity.readDiary(app);
        check("  the diary: three rainbows, newest first", diary.length() == 3 && diary.getJSONObject(0).getString("what").startsWith("a rainbow, ")
                && diary.getJSONObject(1).getString("what").startsWith("a fogbow, ") && diary.getJSONObject(2).getString("what").startsWith("a double rainbow, ")
                && text("diaryText").split("\n").length == 3, text("diaryText").replace("\n", " / "));
        cardsShown(h);
    }

    /** The Lab's card list against the hunt: each caught one ticked, the head's count and points (the robot's sum of the table). */
    void cardsShown(SkyHunt h) {
        LinearLayout cards = (LinearLayout) Moon.field(a, "cardsBox");
        int got = 0, points = 0;
        boolean ticks = cards.getChildCount() == SkyHunt.RAINBOW_CARDS.length;
        for (int k = 0; k < SkyHunt.RAINBOW_CARDS.length && ticks; k++) {
            String[] c = SkyHunt.RAINBOW_CARDS[k];
            String t = ((TextView) cards.getChildAt(k)).getText().toString();
            if (h.has(c[0])) {
                got++;
                points += Integer.parseInt(c[3]);
                ticks = t.equals("✓ " + c[1] + " (" + c[3] + ")");
            } else {
                ticks = t.startsWith("○ " + c[1] + " (" + c[3] + "): ");
            }
        }
        String head = String.format(Locale.US, "%d of %d caught, %d points.", got, SkyHunt.RAINBOW_CARDS.length, points);
        check("  the Lab's cards: \"" + head + "\", each caught one ticked", ticks && text("cardsHead").equals(head), text("cardsHead"));
    }

    void snap() throws Exception {
        say("== Snap");
        int rows = FakeMediaStore.rows.size();
        int clicks = ShadowMediaActionSound.getPlayCount(MediaActionSound.SHUTTER_CLICK);
        Monkey.tap(btn("snapBtn"), 0.5f, 0.5f);
        fld.waitFor(() -> newRows(rows).size() == 1, 20_000);
        List<Long> fresh = newRows(rows);
        File jpg = fresh.size() == 1 ? fileOf(fresh.get(0)) : null;
        Bitmap b = jpg != null ? BitmapFactory.decodeFile(jpg.getPath()) : null;
        int coloured = b == null ? 0 : count(px(b), c -> Math.max(r(c), Math.max(g(c), b(c))) - Math.min(r(c), Math.min(g(c), b(c))) > 60);
        check("Snap: the live picture with the circles saved (the click)", b != null && b.getWidth() == a.circles.getWidth() && coloured > 1500
                && ShadowMediaActionSound.getPlayCount(MediaActionSound.SHUTTER_CLICK) == clicks + 1, coloured + " coloured px");
        exif(jpg, "the live picture, with where the rainbows should be", a.circles.getWidth(), a.circles.getHeight());
        if (b != null) Moon.save(b, "10_snap");
        check("  not in the diary", RainbowActivity.readDiary(app).length() == 3, "");
    }

    void pauseResume() throws Exception {
        say("== paused and back");
        HaloCamera cam = a.camera;
        ctrl.pause();
        check("paused: the camera let go, the compass forgotten", cam != null && cam.closed && a.camera == null && a.devToEnu == null, "");
        ctrl.resume();
        check("back: waiting for a fresh reading before the camera opens", a.camera == null && a.status.getText().toString().equals("Waiting for the phone's compass and tilt…"),
                a.status.getText().toString());
        point(trueDev);
        check("a reading: the camera opens again", a.camera != null && a.camera != cam && !a.camera.closed, "");
        sf = sensorful();
        check("the diary and the cards still there", text("diaryText").split("\n").length == 3 && text("cardsHead").contains(" caught, "), "");
    }

    void back() throws Exception {
        say("== Back");
        HaloCamera cam = a.camera;
        Day.unavailable((android.view.TextureView) Moon.field(a, "texture"), texture0);
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        // Back as Android sends it (predictive back): the window's topmost callback. The Lab adds none of its own, so it's
        // the Activity's, which asks the system (ActivityClient.onBackPressed); Robolectric has no system to answer, so the
        // robot gives the system's answer for a screen that isn't its task's first (the Lab opens from the Day tab):
        // Activity.RequestFinishCallback.requestFinish(), which finishes the screen
        boolean androids = top != null && top.getClass().getName().startsWith("android.app.Activity$$");
        if (top != null) top.onBackInvoked();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Class<?> rf = Class.forName("android.app.Activity$RequestFinishCallback");
        java.lang.reflect.Constructor<?> k = rf.getDeclaredConstructor(java.lang.ref.WeakReference.class);
        k.setAccessible(true);
        java.lang.reflect.Method finish = rf.getDeclaredMethod("requestFinish");
        finish.setAccessible(true);
        finish.invoke(k.newInstance(new java.lang.ref.WeakReference<android.app.Activity>(a)));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("Back: Android's own callback on top (nothing of the Lab's in the way), and the system's answer closes the Lab", androids && a.isFinishing(),
                String.valueOf(top));
        ctrl.pause().stop().destroy();
        check("  and lets go of the camera", cam != null && cam.closed && a.camera == null, "");
    }

    /** The Lab opened again: what it keeps. */
    void again() throws Exception {
        say("== the Lab opened again");
        ActivityController<RainbowActivity> c2 = Robolectric.buildActivity(RainbowActivity.class).setup();
        RainbowActivity b = c2.get();
        RainbowActivity was = a;
        a = b;
        Day.layout(b);
        String d = text("diaryText");
        check("the diary kept: three rainbows, newest first", d.split("\n").length == 3 && d.split("\n")[0].contains(": a rainbow, ")
                && d.split("\n")[2].contains(": a double rainbow, "), d.replace("\n", " / "));
        cardsShown(Hunt.load(app));
        check("the camera waits for the compass again", b.camera == null && b.status.getText().toString().equals("Waiting for the phone's compass and tilt…"), "");
        Day.whole(b, "13_lab_again_whole");
        c2.pause().stop().destroy();
        a = was;
    }

    // ------------------------------------------------------------------------------------------------
    // the saved photos

    /** A saved JPEG: its size, its EXIF words, and no place in it. */
    void exif(File jpg, String what, int w, int h) throws Exception {
        if (jpg == null) {
            check("  the saved photo is there", false, "");
            return;
        }
        ExifInterface ex = new ExifInterface(jpg.getPath());
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(jpg.getPath(), o);
        String desc = ex.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION);
        boolean gps = ex.getLatLong(new float[2]) || ex.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null || ex.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) != null;
        // EXIF's words are ASCII: degrees and plus-minus spelled out, never a "?"
        String want = ("Night Sky Rainbow Lab: " + what).replace("°", " deg").replace("±", "+/-");
        check("  its words in the photo (in ASCII: \"deg\", \"+/-\"), its size, and no place in it (nothing leaves the phone)", want.equals(desc)
                && o.outWidth == w && o.outHeight == h && !gps, desc + ", " + o.outWidth + " x " + o.outHeight + (gps ? ", GPS!" : ""));
    }

    static List<Long> newRows(int before) {
        List<Long> l = new ArrayList<Long>();
        for (Long id : FakeMediaStore.rows.keySet()) if (id > before) l.add(id);
        return l;
    }

    static File fileOf(long id) {
        return FakeMediaStore.file(Uri.parse("content://media/external/images/media/" + id));
    }

    static long stampMs(String name) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("'Rainbow_'yyyyMMdd_HHmmss'.jpg'", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.parse(name).getTime();
    }

    // ------------------------------------------------------------------------------------------------
    // the scene, the phone and the camera

    /** A scene drawn where the Sun is now (as seen), the camera {@code camAlt} up and {@code camAzOff} round from the shadow. */
    RainbowSim.Scene scene(String name, double camAlt, double camAzOff, long seed) {
        RainbowSim.Scene s = new RainbowSim.Scene();
        double[] sun = sunNow();
        s.name = name;
        s.sunAlt = altDeg(sun);
        s.sunAz = azDeg(sun);
        s.camAlt = camAlt;
        s.camAzOff = camAzOff;
        s.fovLong = a != null ? a.fovLong : 109.66;
        s.seed = seed;
        return s;
    }

    RainbowSim.Shot draw(RainbowSim.Scene sc) {
        long t = System.currentTimeMillis();
        RainbowSim.Shot s = RainbowSim.draw(sc);
        say(String.format(Locale.US, "  (%s drawn in %.1f s)", sc.name, (System.currentTimeMillis() - t) / 1000.0));
        return s;
    }

    /** The phone's axes (east-north-up) for the scene's camera: the screen's camera is the phone's with y and z turned round. */
    static double[] devOf(RainbowSim.Scene sc) {
        double[] M = RainbowSim.pose(sc.camAlt, (sc.sunAz + 180) % 360 + sc.camAzOff, sc.camRoll);
        return new double[]{M[0], -M[1], -M[2], M[3], -M[4], -M[5], M[6], -M[7], -M[8]};
    }

    /** The phone held at {@code dev} (true north): readings through the rotation sensor, its compass 9° off. */
    void point(double[] dev) {
        trueDev = dev;
        fld.rotation(dev, 4);
    }

    /** The screen's camera as the phone believes it points: the compass's error turns it. */
    double[] believedView() {
        return SkyWindow.viewToEnu(Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
    }

    /** A measured picture's camera (1200 x 1600, the frame's pose as the phone believed it) and its focal length in pixels. */
    double[] pictureView() {
        return believedView();
    }

    double pictureF() {
        return 800 / Math.tan(Math.toRadians(a.fovLong / 2));
    }

    Field.Sensorful sensorful() throws Exception {
        Size ys = Field.yuvSize(a.camera);
        return fld.new Sensorful(a.camera, ys.getWidth(), ys.getHeight());
    }

    void frame(RainbowSim.Shot shot) throws Exception {
        if (sf == null || sf.cam != a.camera) sf = sensorful();
        sf.frame(shot.argb, 0);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
    }

    /** The live picture as the screen shows it: the frame under the circles. */
    void live(RainbowSim.Shot shot, String name) throws Exception {
        View cv = a.circles;
        Bitmap f = Bitmap.createBitmap(shot.argb, shot.w, shot.h, Bitmap.Config.ARGB_8888);
        Bitmap b = Bitmap.createBitmap(cv.getWidth(), cv.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawBitmap(f, null, new Rect(0, 0, b.getWidth(), b.getHeight()), null);
        cv.draw(c);
        Moon.save(b, name);
    }

    // ------------------------------------------------------------------------------------------------
    // the robot's own sums

    /** The Sun as it's seen now: the almanac's, lifted by the air (Bennett's formula). */
    double[] sunNow() {
        double[] e = Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double h = Math.toDegrees(Math.asin(e[2])), az = Math.atan2(e[0], e[1]);
        if (h > -1) h += 1 / Math.tan(Math.toRadians(h + 7.31 / (h + 4.4))) / 60;
        double hr = Math.toRadians(h);
        return new double[]{Math.cos(hr) * Math.sin(az), Math.cos(hr) * Math.cos(az), Math.sin(hr)};
    }

    static double altDeg(double[] e) {
        return Math.toDegrees(Math.asin(e[2]));
    }

    static double azDeg(double[] e) {
        double az = Math.toDegrees(Math.atan2(e[0], e[1]));
        return az < 0 ? az + 360 : az;
    }

    /** Water's index at a wavelength, between the notes' table's rows. */
    static double waterAt(double nm) {
        for (int k = 0; k + 1 < WATER_NM.length; k++) {
            if (nm >= WATER_NM[k][0] && nm <= WATER_NM[k + 1][0]) {
                double t = (nm - WATER_NM[k][0]) / (WATER_NM[k + 1][0] - WATER_NM[k][0]);
                return WATER_NM[k][1] + t * (WATER_NM[k + 1][1] - WATER_NM[k][1]);
            }
        }
        return Double.NaN;
    }

    /** Descartes's bow (degrees from the shadow of your head) for light bounced {@code k} times inside a drop of index {@code n}. */
    static double descartes(int k, double n) {
        // the least turn: cos² i = (n² - 1) / (k² + 2k); the turn 2(i - r) + k(180° - 2r), seen from the shadow's side
        double i = Math.acos(Math.sqrt((n * n - 1) / (k * k + 2 * k))), r = Math.asin(Math.sin(i) / n);
        double turn = Math.toDegrees(2 * (i - r) + k * (Math.PI - 2 * r));
        return k == 1 ? 180 - turn : turn - 180;
    }

    static double[] neg(double[] v) {
        return new double[]{-v[0], -v[1], -v[2]};
    }

    /** Where a direction lands on a w x h picture from a camera whose axes (x right, y down, z ahead) are M's columns; null behind. */
    static double[] project(double[] M, double f, int w, int h, double[] e) {
        double cx = M[0] * e[0] + M[3] * e[1] + M[6] * e[2], cy = M[1] * e[0] + M[4] * e[1] + M[7] * e[2], cz = M[2] * e[0] + M[5] * e[1] + M[8] * e[2];
        if (cz < 0.05) return null;
        return new double[]{w / 2.0 + f * cx / cz, h / 2.0 + f * cy / cz};
    }

    static boolean inside(double[] p, int w, int h, double margin) {
        return p != null && p[0] >= margin && p[1] >= margin && p[0] <= w - margin && p[1] <= h - margin;
    }

    /** The point {@code rad} degrees from {@code c}, {@code psi} degrees round from the side toward the zenith. */
    static double[] onCircle(double[] c, double rad, double psi) {
        double d = c[2];
        double[] e1 = {-d * c[0], -d * c[1], 1 - d * c[2]};
        double n = Math.sqrt(e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2]);
        for (int i = 0; i < 3; i++) e1[i] /= n;
        double[] e2 = {c[1] * e1[2] - c[2] * e1[1], c[2] * e1[0] - c[0] * e1[2], c[0] * e1[1] - c[1] * e1[0]};
        double r = Math.toRadians(rad), p = Math.toRadians(psi), out[] = new double[3];
        for (int i = 0; i < 3; i++) out[i] = Math.cos(r) * c[i] + Math.sin(r) * (Math.cos(p) * e1[i] + Math.sin(p) * e2[i]);
        return out;
    }

    /** The share of a ring's half-degree steps (those on the picture) with a pixel of the colour within 0.3° across it. */
    static double ringCover(int[] px, int w, int h, double[] M, double f, double[] centre, double rad, Px colour) {
        int on = 0, n = 0;
        for (double psi = 0; psi < 360; psi += 0.5) {
            double[] p = project(M, f, w, h, onCircle(centre, rad, psi)), pi = project(M, f, w, h, onCircle(centre, rad - 0.3, psi)),
                    po = project(M, f, w, h, onCircle(centre, rad + 0.3, psi));
            if (!inside(p, w, h, 40) || pi == null || po == null) continue;
            n++;
            for (int k = 0; k <= 8; k++) {
                double t = k / 8.0;
                int x = (int) Math.round(pi[0] + t * (po[0] - pi[0])), y = (int) Math.round(pi[1] + t * (po[1] - pi[1]));
                if (x >= 0 && y >= 0 && x < w && y < h && colour.is(px[y * w + x])) {
                    on++;
                    break;
                }
            }
        }
        return n < 20 ? 0 : (double) on / n;
    }

    /** The share of a cross's arm samples ({@code from} to {@code to} px out, four ways) that are white within 2 px across. */
    static double crossAt(int[] px, int w, int h, double x, double y, int from, int to) {
        int on = 0, n = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            for (int s = from; s <= to; s += 2) {
                n++;
                boolean hit = false;
                for (int a = -2; a <= 2 && !hit; a++) {
                    int xx = (int) Math.round(x + d[0] * s + d[1] * a), yy = (int) Math.round(y + d[1] * s + d[0] * a);
                    hit = xx >= 0 && yy >= 0 && xx < w && yy < h && white(px[yy * w + xx]);
                }
                if (hit) on++;
            }
        }
        return (double) on / n;
    }

    /** How much of the dashed 42° ring a refused picture has where the compass says (white, the frame's own pose). */
    double dashedOn(Bitmap b) {
        if (b == null) return 0;
        return ringCover(px(b), b.getWidth(), b.getHeight(), pictureView(), pictureF(), neg(sunNow()), RainbowActivity.MAIN_RADII[0], Rainbow::white);
    }

    /** How much of a ring of {@code rad} round {@code centre} on a measured picture is white. */
    double pictureRing(Bitmap b, double[] centre, double rad) {
        if (b == null) return 0;
        return ringCover(px(b), b.getWidth(), b.getHeight(), pictureView(), pictureF(), centre, rad, Rainbow::white);
    }

    /** Where a chart panel's own curve (the bow's light) is brightest. */
    static double lumPeak(RainbowActivity.Chart.Panel p) {
        int best = -1;
        for (int k = 0; k < p.lum.length; k++) if (!Double.isNaN(p.lum[k]) && (best < 0 || p.lum[k] > p.lum[best])) best = k;
        return best < 0 ? Double.NaN : p.x[best];
    }

    // ------------------------------------------------------------------------------------------------
    // small things

    static boolean white(int c) {
        return r(c) > 235 && g(c) > 235 && b(c) > 235;
    }

    static int r(int c) {
        return (c >> 16) & 255;
    }

    static int g(int c) {
        return (c >> 8) & 255;
    }

    static int b(int c) {
        return c & 255;
    }

    static int count(int[] px, Px t) {
        int n = 0;
        for (int c : px) if (t.is(c)) n++;
        return n;
    }

    /** A view drawn on black at its size. */
    static int[] pixels(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new Canvas(b));
        return px(b);
    }

    static int[] px(Bitmap b) {
        int[] p = new int[b.getWidth() * b.getHeight()];
        b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return p;
    }

    static Bitmap bitmap(int[] px, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    Button btn(String field) {
        return (Button) Moon.field(a, field);
    }

    String text(String field) {
        return ((TextView) Moon.field(a, field)).getText().toString();
    }

    /** The numbers a pattern's groups find in {@code s} (NaN each when it isn't there). */
    static double[] nums(String s, String pattern) {
        Matcher m = Pattern.compile(pattern, Pattern.MULTILINE).matcher(s);
        int n = m.groupCount();
        double[] v = new double[n];
        Arrays.fill(v, Double.NaN);
        if (m.find()) for (int k = 0; k < n; k++) v[k] = Double.parseDouble(m.group(k + 1));
        return v;
    }

    static boolean hasAll(SkyHunt h, String[] ids) {
        for (String id : ids) if (!h.has(id)) return false;
        return true;
    }

    static String caught(SkyHunt h) {
        Set<String> s = new HashSet<String>();
        for (String k : h.caught.keySet()) if (k.startsWith("bow:") || k.startsWith("day:")) s.add(k);
        return s.toString();
    }

    /** The second bow's brightest ring as the Lab logged it (to two places; NaN if none). */
    static double secondPeak(Shown s) {
        Matcher m = Pattern.compile(" second ([0-9.]+) gap-n ").matcher(s.log);
        return m.find() ? Double.parseDouble(m.group(1)) : Double.NaN;
    }

    static String lastLog() {
        String l = "";
        for (ShadowLog.LogItem i : ShadowLog.getLogsForTag("NightSky")) if (i.msg.startsWith("rainbow: ")) l = i.msg;
        return l;
    }

    static void collect(View v, List<TextView> out) {
        if (v instanceof Button) return;
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    static <T> T find(View v, Class<T> c) {
        List<T> l = finds(v, c);
        return l.isEmpty() ? null : l.get(0);
    }

    static <T> List<T> finds(View v, Class<T> c) {
        List<T> l = new ArrayList<T>();
        finds(v, c, l);
        return l;
    }

    static <T> void finds(View v, Class<T> c, List<T> l) {
        if (c.isInstance(v)) l.add(c.cast(v));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) finds(g.getChildAt(i), c, l);
        }
    }

}
