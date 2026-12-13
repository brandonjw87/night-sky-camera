package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.media.ExifInterface;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.DayStack;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.sim.DayStackTest;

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
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Planets and stars by day (3.11) end to end, on the same simulated Pixel 10 Pro XL as {@link Day}: the real Day tab and
 * {@link DayTargetActivity} with its real camera code ({@link MoonCamera}'s DAYPOINT mode, {@link DayPointer},
 * {@link DayStack}), at 40° N where Jupiter is up in a morning blue sky now, the compass 9.1° off (the Sky tab's Sun lock
 * said 9.0° a few minutes ago).
 * <p>
 * The Day tab's lines for today's targets against the robot's own sky (the Sun from the Almanac's short formulas, the
 * planets from JPL's Keplerian elements, the stars from their J2000 places, none of it the app's code), and its button
 * opening Jupiter's screen. On it: the words, the chips, the arrow toward Jupiter (its words and where it's drawn) and the
 * dashed circle where the robot works out Jupiter is; then the 5x's frames from {@code sim/DayStackTest}'s simulated 5x
 * (the stack's whole crop: a blue sky with its gradient and grain, the hand's shake, a gyro that's a little out and drifts,
 * hot pixels), each frame's turn and bearing given to the screen through the phone's turn sensor and compass as a hand
 * would move them: an empty sky with a plane and its contrail and a bird crossing (no find, and the "try either side"
 * words); Jupiter there but the phone held perfectly still on a wall (no find: "move the phone a tiny bit"); then held in
 * the hand, Jupiter found where it was drawn in about the time promised, the compass's error it shows, the words, the ring,
 * the close-up, WHAT YOU FOUND (its distance against the robot's), Snap (a JPEG in Pictures/NightSky with no place in
 * it), the Sky Hunt card and the Daylight Planets badge (Venus and Mars caught on earlier days), "I saw it with my own
 * eyes", Jupiter tonight. The Sun: the camera shut within 20° of it with its words, still shut at 23°, open again past
 * 26°. Leaving releases the camera; back again; Back. The Day tab after: the cards counted.
 * <p>
 * Usage: robo/run.sh Daylight
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeMoonCamera.class, FakeSkyCamera.class})
public class Daylight {
    static final double LAT = 40;
    /** The compass's error (degrees: it says the phone points this far anticlockwise of the truth), and the Sun lock's reading of it. */
    static final double COMPASS = 9.1, SUN_FIX = 9.0;
    /** Where the turn sensor's own north is (degrees off the true one: a gyro's is anywhere). */
    static final double GYRO_NORTH = 40;
    /** The 5x's RAW frame, and the middle of it the stack works on (where sim/DayStackTest's sky goes). */
    static final int FW = SimTele.W, FH = SimTele.H, CW = DayPointer.CROP_W, CH = DayPointer.CROP_H;
    static final int CX0 = ((FW - CW) / 2) & ~1, CY0 = ((FH - CH) / 2) & ~1;
    /** The 5x's focal length in RAW pixels. */
    static final double F_PX = SimTele.FOCAL_MM / (SimTele.PITCH_UM / 1000);
    static int failed, checks;
    static File out;
    static Application app;
    ShadowSensorManager ssm;
    Sensor rv, game, grav;
    Locator.Place place;
    double lon;
    int step;
    final short[] full = new short[FW * FH];
    DayStackTest.Sky5x sky;
    Intent toJupiter;
    /** The Day tab's hold words for Jupiter ("about 3 seconds"). */
    String dayHold = "";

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
    public void daylight() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "daylight");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Day.clearFix();
        where();
        phone();
        earlier();
        dayTab(true);
        jupiter();
        dayTab(false);
        ShadowLooper.idleMainLooper();
        say(String.format(Locale.US, "==== %d problems, %d checks (%.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the place and the phone

    /** 40° N where it's a clear morning with the Sun about 13° up, Jupiter findable in the west with a second's chunks, and the Moon down. */
    void where() {
        long t = System.currentTimeMillis() + 3 * 60_000L;
        DayGuide.Target jup = DayGuide.target("jupiter");
        double best = -1e9;
        lon = Double.NaN;
        for (double l = -180; l < 180; l += 0.5) {
            DayGuide.Sight s = DayGuide.sight(jup, LAT, l, t);
            double sunAz = Astro.azimuth(s.sun) / Astro.DEG;
            double moonAlt = Astro.altitude(Astro.moonEnu(t, LAT * Astro.DEG, l * Astro.DEG)) / Astro.DEG;
            if (!s.findable || sunAz > 180 || s.frames > 10 || moonAlt > -3) continue;
            double score = -Math.abs(s.sunAlt - 13) - 0.1 * Math.abs(s.alt - 30);
            if (score > best) {
                best = score;
                lon = l;
            }
        }
        if (Double.isNaN(lon)) throw new AssertionError("Jupiter is findable by day nowhere at 40° N now");
        place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = lon;
        place.altM = 60;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(lon / 15))));
        long now = System.currentTimeMillis();
        double[] j = own("jupiter", now), sun = ownSun(now);
        say(String.format(Locale.US, "place %.1f, %.1f (%s): the Sun %.1f° up in the %s; Jupiter %.1f° up in the %s, %.1f° from the Sun, %.3f AU (the robot's own sky)",
                LAT, lon, TimeZone.getDefault().getID(), sun[0], way(sun[1]), j[0], way(j[1]), j[2], j[3]));
    }

    void phone() {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", Window.camera(6.9f, 1.68f, 9.792f, 7.3728f, 10f, 4080, 3072));
        Shadows.shadowOf(cm).addCamera("3", Moon.camera((float) SimTele.FOCAL_MM, (float) SimTele.F_NUMBER, (float) (SimTele.W * SimTele.PITCH_UM / 1000),
                (float) (SimTele.H * SimTele.PITCH_UM / 1000), 3f));
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        ssm = Shadows.shadowOf(sm);
        rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        grav = ShadowSensor.newInstance(Sensor.TYPE_GRAVITY);
        ssm.addSensor(rv);
        ssm.addSensor(game);
        ssm.addSensor(grav);
    }

    /** Venus by day (3.7) and Mars by day caught on earlier days: the Daylight Planets badge waits for Jupiter. */
    void earlier() {
        say("== earlier days: Venus and Mars caught by day");
        Hunt.catchDay(app, "day:venus", null);
        Hunt.catchDay(app, "day:mars", null);
        SkyHunt h = Hunt.load(app);
        check("Venus and Mars by day caught; no Daylight Planets badge yet (it wants Jupiter too)", h.has("day:venus") && h.has("day:mars")
                && !h.badges.containsKey("daylight"), h.badges.keySet().toString());
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab

    static final Pattern NOW = Pattern.compile("^(\\w+): now, (\\d+)° up in the ([a-z-]+), (\\d+)° from the Sun\\. Hold the phone still (about [^.]+)\\.$");
    static final Pattern TODAY = Pattern.compile("^(\\w+): today from ([0-9:]+ [AP]M) to ([0-9:]+ [AP]M)(?:, best around ([0-9:]+ [AP]M) \\((\\d+)° up in the ([a-z-]+)\\))?\\.$");

    void dayTab(boolean first) throws Exception {
        say(first ? "== the Day tab: planets and stars by day" : "== the Day tab again");
        ActivityController<DayActivity> ctrl = Robolectric.buildActivity(DayActivity.class).setup();
        final DayActivity d = ctrl.get();
        final DayTargetActivity.DayLines dl = (DayTargetActivity.DayLines) Moon.field(d, "dayStars");
        waitFor(() -> dl.line.getText().length() > 0, 30_000);
        long now = System.currentTimeMillis();
        String text = dl.line.getText().toString();
        say("  " + text.replace("\n", "\n  "));
        String[] lines = text.split("\n");
        SkyHunt h = Hunt.load(app);
        int got = 0;
        for (String[] k : SkyHunt.DAYSTAR_CARDS) if (h.has(k[0])) got++;
        String cards = lines[lines.length - 1];
        check("the cards' line: " + got + " of the 11 caught, as the album has them", cards.equals(String.format(Locale.US, "%d of its 11 Sky Hunt cards caught.", got))
                && got == (first ? 1 : 3), cards);
        if (!first) {
            ctrl.pause().stop().destroy();
            return;
        }
        String all = Day.texts(d.findViewById(android.R.id.content));
        check("the card's heading, under Venus in daylight, and its button", all.contains("PLANETS AND STARS BY DAY") && all.contains("VENUS IN DAYLIGHT")
                && all.contains("Planets and stars on the 5x"), "");
        check("Jupiter first: findable now", lines[0].startsWith("Jupiter: now, "), lines[0]);
        boolean venus = false, experts = false, nearSun = false, low = false;
        int nows = 0;
        for (int i = 0; i < lines.length - 1; i++) {
            String ln = lines[i];
            venus |= ln.startsWith("Venus");
            experts |= ln.startsWith("Vega") || ln.startsWith("Arcturus") || ln.startsWith("Capella");
            Matcher m = NOW.matcher(ln);
            if (m.matches()) {
                nows++;
                String id = m.group(1).toLowerCase(Locale.US);
                double[] o = own(id, now);
                int alt = Integer.parseInt(m.group(2)), el = Integer.parseInt(m.group(4));
                boolean wayOk = m.group(3).equals(way(o[1])) || m.group(3).equals(way(o[1] + 1)) || m.group(3).equals(way(o[1] - 1));
                check("  " + m.group(1) + " now: its height, direction and distance from the Sun as the robot's own sky has them (to a degree)",
                        Math.abs(alt - o[0]) <= 1.0 && Math.abs(el - o[2]) <= 1.0 && wayOk,
                        String.format(Locale.US, "screen %d° up in the %s, %d° from the Sun; robot %.1f° up (azimuth %.1f°: the %s), %.1f°", alt, m.group(3), el,
                                o[0], o[1], way(o[1]), o[2]));
                nearSun |= o[2] < DayGuide.TARGET_ELONG;
                low |= o[0] < DayGuide.TARGET_ALT - 0.5;
                if ("jupiter".equals(id)) dayHold = m.group(5);
                continue;
            }
            Matcher w = TODAY.matcher(ln);
            if (w.matches() && w.group(4) != null) {
                // a stretch later today: its best moment's height and direction against the robot's sky then, and the Sun up all along
                String id = w.group(1).toLowerCase(Locale.US);
                long from = clockMs(w.group(2), now), to = clockMs(w.group(3), now), at = clockMs(w.group(4), now);
                double[] o = own(id, at);
                double sunFrom = ownSun(from)[0], sunTo = ownSun(to)[0];
                check("  " + w.group(1) + " later today: its best moment's height and direction against the robot's sky, the Sun up from start to end, and "
                                + "30° or more from it", Math.abs(Integer.parseInt(w.group(5)) - o[0]) <= 1.0 && (w.group(6).equals(way(o[1]))
                                || w.group(6).equals(way(o[1] + 1)) || w.group(6).equals(way(o[1] - 1))) && sunFrom > -0.6 && sunTo > -0.6
                                && o[2] >= DayGuide.TARGET_ELONG && from < to,
                        String.format(Locale.US, "robot at %s: %.1f° up (the %s), %.1f° from the Sun; the Sun %.1f° up at %s and %.1f° at %s", w.group(4), o[0],
                                way(o[1]), o[2], sunFrom, w.group(2), sunTo, w.group(3)));
                nearSun |= o[2] < DayGuide.TARGET_ELONG;
            }
        }
        check("nothing nearer the Sun than 30° offered, and each one now 15° up or more (the robot's own sums)", !nearSun && !low && nows >= 1, nows + " now");
        check("no Venus line (Venus has its own above) and none of the experts' stars", !venus && !experts, "");
        check("Jupiter's hold: about 3 seconds (a second's chunks, three of them)", "about 3 seconds".equals(dayHold), dayHold);
        // the screenshot: the card on the screen
        Day.layout(d);
        ScrollView sv = Moon.findScroll(d.findViewById(android.R.id.content));
        View card = (View) dl.line.getParent();
        if (sv != null) sv.scrollTo(0, Math.max(0, card.getTop() - 24));
        Window.screenOf(d, "1_day_tab_targets");
        // its button: a real tap
        View go = d.findViewById(android.R.id.content).findViewWithTag("day:daystars5x");
        if (sv != null && go != null) sv.scrollTo(0, Math.max(0, card.getTop()));
        Monkey.tap(go, 0.5f, 0.5f);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Intent i = Shadows.shadowOf(d).getNextStartedActivity();
        check("its button opens Jupiter's screen (the first findable now)", i != null && i.getComponent() != null
                && DayTargetActivity.class.getName().equals(i.getComponent().getClassName()) && "jupiter".equals(i.getStringExtra(DayTargetActivity.EXTRA_TARGET)),
                i == null ? "nothing" : i.getComponent() + " " + i.getStringExtra(DayTargetActivity.EXTRA_TARGET));
        toJupiter = i;
        ctrl.pause().stop().destroy();
    }

    /** "8:41 AM" today (the default time zone) as Unix ms. */
    static long clockMs(String hm, long now) throws Exception {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd h:mm a", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        day.setTimeZone(TimeZone.getDefault());
        return f.parse(day.format(new java.util.Date(now)) + " " + hm).getTime();
    }

    // ------------------------------------------------------------------------------------------------
    // Jupiter's screen

    void jupiter() throws Exception {
        say("== Jupiter by day on the 5x");
        if (toJupiter == null) toJupiter = new Intent(app, DayTargetActivity.class).putExtra(DayTargetActivity.EXTRA_TARGET, "jupiter");
        // the Sky tab's Sun lock a few minutes ago said the compass is 9.0° off (it's truly 9.1°)
        CompassFix.set(SUN_FIX, "the Sun");
        ActivityController<DayTargetActivity> ctrl = Robolectric.buildActivity(DayTargetActivity.class, toJupiter).setup();
        final DayTargetActivity a = ctrl.get();
        ShadowLooper.idleMainLooper();
        Day.layout(a);
        long tTick = SystemClock.elapsedRealtimeNanos();
        DayGuide.Sight s0 = a.sight;
        final double[] enuTick = s0.enu.clone();
        long now = System.currentTimeMillis();
        double[] mine = own("jupiter", now);
        String all = Day.texts(a.findViewById(android.R.id.content));
        check("JUPITER BY DAY, with Done, HOW THE 5X SEES IT and THEN WITH YOUR OWN EYES?", all.contains("JUPITER BY DAY") && all.contains("Done")
                && all.contains("HOW THE 5X SEES IT") && all.contains("THEN WITH YOUR OWN EYES?"), "");
        Matcher wm = NOW.matcher(a.whereLine.getText().toString());
        check("where it is now, against the robot's own sky (to a degree)", wm.matches() && Math.abs(Integer.parseInt(wm.group(2)) - mine[0]) <= 1
                        && Math.abs(Integer.parseInt(wm.group(4)) - mine[2]) <= 1 && wm.group(5).equals(dayHold),
                a.whereLine.getText() + String.format(Locale.US, " (robot %.1f° up, %.1f° from the Sun)", mine[0], mine[2]));
        check("\"Hold the phone still about 3 seconds with Jupiter in the dashed circle.\"",
                a.holdLine.getText().toString().equals("Hold the phone still " + dayHold + " with Jupiter in the dashed circle."), a.holdLine.getText().toString());
        check("the arrow set by the Sun's lock: the compass was 9° off", a.lockLine.getText().toString().equals("The arrow is set by the Sun: the compass was 9° off."),
                a.lockLine.getText().toString());
        View content = a.findViewById(android.R.id.content);
        TextView chipJ = (TextView) content.findViewWithTag("daystar:pick:jupiter");
        TextView chipV = (TextView) content.findViewWithTag("daystar:pick:venus");
        check("the chips: Jupiter (now) picked, Venus beside it", chipJ != null && chipJ.getText().toString().equals("Jupiter (now)")
                && chipV != null && chipV.getText().toString().startsWith("Venus"),
                chipJ == null ? "no Jupiter chip" : chipJ.getText() + " · " + (chipV == null ? "no Venus chip" : chipV.getText()));
        LinearLayout facts = (LinearLayout) Moon.field(a, "facts");
        check("before a find: WHAT YOU FOUND hidden, Snap off, no \"I saw it\"", facts.getVisibility() == View.GONE && !a.snap.isEnabled()
                && a.eyes.getVisibility() == View.GONE, "");

        // the camera: the picture's surface comes, the 5x opens in its planets-and-stars mode
        int opens0 = FakeMoonCamera.opens;
        Object st = Day.available(a.texture);
        a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("the 5x opened, adding frames up (DAYPOINT), the stack the screen's", a.camera != null && a.camera.target == MoonCamera.DAYPOINT
                && a.camera.day == a.pointer && FakeMoonCamera.opens == opens0 + 1, "");
        if (a.camera == null) throw new AssertionError("no camera");

        // the sky the 5x sees (sim/DayStackTest), and round its middle a plain sky of the same blue
        sky = new DayStackTest.Sky5x(17, DayGuide.NE_REF, CW, CH);
        // a clear sky far from the Sun: brighter toward one side by about 1.7% a degree (sim/DayStackTest's 0.25 across
        // half its crop is its hard case; across this crop and the frame round it that's half again as bright one side)
        sky.grad = 0.08;
        plainRound();

        // ---- pointed 25° left of Jupiter: the arrow
        double[] jupEnu = s0.enu;
        double jAz = Astro.azimuth(jupEnu) / Astro.DEG, jAlt = Astro.altitude(jupEnu) / Astro.DEG;
        double[] away = Window.hold(jAz + (COMPASS - SUN_FIX) - 25, jAlt - 6, 3);
        holdAt(away, 6);
        String aw = a.arrowWords();
        double[] ra = rightUp(Rot.mul(SkyWindowActivity.rz(COMPASS - SUN_FIX), away), enu(mine[1], mine[0]));
        check("pointed away: the words say where (against the robot's own sky, to a degree)", aw != null
                        && aw.equals(String.format(Locale.US, "Jupiter: %.0f° to the %s and %.0f° %s", Math.abs(ra[0]), ra[0] > 0 ? "right" : "left", Math.abs(ra[1]),
                        ra[1] > 0 ? "higher" : "lower")) || aw != null && near(aw, ra),
                aw + String.format(Locale.US, " (robot: %.1f° right, %.1f° up)", ra[0], ra[1]));
        for (int k = 0; k < 9; k++) frame(a, away);
        check("the status says it too", a.status.getText().toString().equals(aw), a.status.getText().toString());
        double[] arrowAt = colour(guide(a), 0xFFFFD54F, 40);
        double want = Math.toDegrees(Math.atan2(-Math.sin(Math.toRadians(ra[1])), Math.sin(Math.toRadians(ra[0]))));
        double got = arrowAt == null ? Double.NaN : Math.toDegrees(Math.atan2(arrowAt[1] - a.guide.getHeight() / 2.0, arrowAt[0] - a.guide.getWidth() / 2.0));
        check("the yellow arrow at the picture's edge, pointing Jupiter's way (to 12°)", arrowAt != null && Math.abs(norm180(got - want)) < 12
                        && Math.hypot(arrowAt[0] - a.guide.getWidth() / 2.0, arrowAt[1] - a.guide.getHeight() / 2.0) > a.guide.getWidth() * 0.3,
                String.format(Locale.US, "drawn %.0f°, Jupiter %.0f° (screen angles)", got, want));
        shot(a, "2_jupiter_arrow", true);

        // ---- turned to the dashed circle (a little off its middle: a hand's aim)
        final double[] aim = Window.hold(jAz + (COMPASS - SUN_FIX) + 0.12, jAlt - 0.08, 3);
        holdAt(aim, 4);
        double[] pose = Rot.mul(SkyWindowActivity.rz(COMPASS - SUN_FIX), aim);
        double[] dc = screenAt(a, pose, enu(mine[1], mine[0]));
        float dp = a.getResources().getDisplayMetrics().density;
        Bitmap g = guide(a);
        double cover = ringCover(g, dc[0], dc[1], 34 * dp, 0xFFFFFFFF, 0.25), off = ringCover(g, dc[0] + 14, dc[1] - 10, 34 * dp, 0xFFFFFFFF, 0.25);
        check("the dashed circle where the robot's own sky has Jupiter in the picture", a.arrowWords() == null && cover > 0.35 && off < cover * 0.7,
                String.format(Locale.US, "%.0f%% of a dashed circle round %.0f,%.0f (%.0f%% 17 px off)", 100 * cover, dc[0], dc[1], 100 * off));

        // ---- an empty sky: hot pixels on the sensor, a plane and its contrail, a bird; no find
        double[] jp = pixel(aim, turnSky(enuTick, (SystemClock.elapsedRealtimeNanos() - tTick) * 1e-9));
        Random r = new Random(7);
        for (int k = 0; k < 40; k++) {
            int x = k < 10 ? (int) (jp[0] + 12 + r.nextInt(80) - 40) : 20 + r.nextInt(CW - 40);
            int y = k < 10 ? (int) (jp[1] - 10 + r.nextInt(80) - 40) : 20 + r.nextInt(CH - 40);
            sky.hot.add(new int[]{x, y, k % 4 == 0 ? 3 : k % 4 == 1 ? 30 : k % 4 == 2 ? 100 : 300});
        }
        int nA = sky.n + 1;
        DayStackTest.Thing plane = DayStackTest.Thing.point(0, 0, 5, 1.2);
        plane.du = 10;
        plane.dv = 3.6;
        plane.u = jp[0] - 330 - plane.du * (nA + 20);
        plane.v = jp[1] - 120 - plane.dv * (nA + 20);
        plane.from = nA + 20;
        plane.to = nA + 85;
        DayStackTest.Thing trail = new DayStackTest.Thing();
        trail.line = true;
        trail.u = jp[0] - 330;
        trail.v = jp[1] - 120;
        trail.du = 1e-9 * plane.du;
        trail.dv = 1e-9 * plane.dv;
        trail.c = 0.03;
        trail.sigma = 1.5;
        trail.from = nA + 40;
        DayStackTest.Thing bird = DayStackTest.Thing.point(0, 0, 3, 3.4);
        bird.du = 100 / 30.0;
        bird.dv = -1;
        bird.u = jp[0] - 200 - bird.du * (nA + 100);
        bird.v = jp[1] + 60 - bird.dv * (nA + 100);
        bird.from = nA + 100;
        bird.to = nA + 180;
        sky.things.add(plane);
        sky.things.add(trail);
        sky.things.add(bird);
        Set<String> said = new LinkedHashSet<String>();
        boolean foundA = run(a, aim, 210, said, "an empty sky");
        String looked = String.format(Locale.US, "Jupiter should be in the dashed circle: hold still… (look ");
        boolean holdSaid = false, sweepSaid = false;
        for (String w : said) {
            holdSaid |= w.startsWith(looked);
            sweepSaid |= w.startsWith("Not yet. The compass may be a few degrees out: try a little to the left, then a little to the right");
        }
        check("an empty sky with hot pixels, a plane and its contrail, and a bird: no find in 7 seconds", !foundA && !a.found, why(a));
        check("meanwhile \"Jupiter should be in the dashed circle: hold still… (look N, P%)\", then after four looks \"try a little to the left, then a little "
                + "to the right\"", holdSaid && sweepSaid, said.toString());

        // ---- Jupiter there, but the phone held perfectly still (on a wall): no find, and it says why
        sky.things.clear();
        int nB = sky.n + 1;
        double secs = (SystemClock.elapsedRealtimeNanos() - tTick) * 1e-9;
        double[] p0 = pixel(aim, turnSky(enuTick, secs)), p1 = pixel(aim, turnSky(enuTick, secs + 1));
        DayGuide.Sight sj = a.sight;
        double arcsec = 206264.8 / F_PX, radius = sj.sizeArcsec / 2 / arcsec;
        double c = DayGuide.contrast(sj.mag, 90 - sj.alt, sj.mu, sj.k, arcsec);
        DayStackTest.Thing jupiter = DayStackTest.Thing.point(0, 0, c, Math.sqrt(DayGuide.PSF_SIGMA * DayGuide.PSF_SIGMA + radius * radius / 4));
        jupiter.du = (p1[0] - p0[0]) / 30;
        jupiter.dv = (p1[1] - p0[1]) / 30;
        jupiter.u = p0[0] - jupiter.du * nB;
        jupiter.v = p0[1] - jupiter.dv * nB;
        sky.things.add(jupiter);
        say(String.format(Locale.US, "  Jupiter drawn at %.1f,%.1f of the crop (c %.2f against a pixel of sky, %.2f px blur), creeping %.3f px a frame with the sky", p0[0], p0[1],
                c, jupiter.sigma, Math.hypot(jupiter.du, jupiter.dv)));
        // laid on a wall just where the hand had it (Sky5x.still() alone would let the hand's offset settle back to the
        // middle, and that settling is a move)
        sky.still();
        sky.keep = 1;
        said.clear();
        boolean foundB = run(a, aim, 120, said, "held still");
        String still = "Move the phone a tiny bit now and then: held perfectly still, the camera can't tell a planet from a speck on its sensor.";
        check("Jupiter in the picture but the phone perfectly still: no find (a speck on the sensor would look the same)", !foundB && !a.found
                && a.live != null && a.live.day != null && a.live.day.still, why(a));
        check("and it says: \"" + still + "\"", a.status.getText().toString().equals(still), a.status.getText().toString());

        // ---- in the hand again: found where it was drawn, in about the time promised
        sky.keep = 0.95;
        sky.shake = 15;
        sky.turn = 0.0003;
        said.clear();
        DayPointer.Look l0 = a.live != null ? a.live.day : null;
        // the look under way when the hand takes the phone again is mostly still frames: the time counts from the next
        final int lead = l0 == null ? 0 : l0.lookLen - l0.inLook, chunk = l0 == null ? 30 : l0.lookLen;
        final boolean[] shot = {false};
        int n = 0;
        for (; n < 300 && !a.found; n++) {
            if (!frame(a, aim)) break;
            DayPointer.Look l = a.live != null ? a.live.day : null;
            if (!shot[0] && !a.found && n > lead + chunk && l != null && l.inLook >= l.lookLen / 2
                    && a.status.getText().toString().startsWith("Jupiter should be in the dashed circle")
                    && ((View) Moon.field(a, "closeUp")).getVisibility() == View.VISIBLE) {
                shot[0] = true;
                say("  stacking: " + a.status.getText() + " · " + a.details.getText());
                shot(a, "3_jupiter_stacking", true);
            }
            if (n % 30 == 29) log(a, "in the hand");
        }
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS);
        DayPointer.Look l = a.live != null ? a.live.day : null;
        String status = a.status.getText().toString();
        say(String.format(Locale.US, "  found after %d frames in the hand: %s · %s", n, status, why(a)));
        check("found, held in the hand", a.found && l != null && l.found, why(a));
        // sim/DayStackTest's own measure: the promised frames (three looks) and a look more, here counted from the first
        // look wholly in the hand, and a frame or three for the screen to hear of it
        int promised = 3 * chunk;
        check("within the promised hold (" + dayHold + ") and a look to spare, from the first look wholly in the hand", n <= lead + promised + chunk + 3,
                String.format(Locale.US, "%d frames: %d to finish the still look, then %d (promised %d, a look %d)", n, lead, n - lead, promised, chunk));
        check("\"There it is: Jupiter, in the daytime sky! Snap it.\"", status.equals("There it is: Jupiter, in the daytime sky! Snap it."), status);
        if (l != null && l.dir != null) {
            double[] truth = turnSky(enuTick, (SystemClock.elapsedRealtimeNanos() - tTick) * 1e-9);
            // the screen knows the phone's pose by the Sun's lock (9.0°, the compass 9.1° out): Jupiter's place 0.1° round from
            // where it was drawn. And the turn sensor drifts (sim/DayStackTest: a pixel a second), so over the stack its idea
            // of where the start's picture is creeps; the find carries that creep, which no screen can know.
            double[] drawn = Rot.mulVec(SkyWindowActivity.rz(COMPASS - SUN_FIX), truth);
            double cos = dot(l.dir, drawn) / Math.sqrt(dot(l.dir, l.dir) * dot(drawn, drawn));
            double sep = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
            double driftDeg = Math.hypot(sky.driftX, sky.driftY) * l.frames * (206264.8 / F_PX) / 3600;
            double dAlt = (Astro.altitude(l.dir) - Astro.altitude(truth)) / Astro.DEG, dAz = norm180((Astro.azimuth(truth) - Astro.azimuth(l.dir)) / Astro.DEG);
            check(String.format(Locale.US, "found where Jupiter was drawn, 0.1° round as the Sun's lock left the compass: to the turn sensor's drift over the "
                            + "stack (%.3f°) and 0.03°", driftDeg), sep <= driftDeg + 0.03,
                    String.format(Locale.US, "%.3f° off (against the truth %+.3f° in height, %+.3f° in direction)", sep, dAlt, dAz));
        } else {
            check("found where Jupiter was drawn", false, "no direction");
        }
        check("the compass's error Jupiter shows kept for the next look: 9.1° (to 0.1°), by Jupiter", Math.abs(CompassFix.get() - COMPASS) < 0.1
                && "Jupiter".equals(CompassFix.by()), String.format(Locale.US, "%+.2f° by %s", CompassFix.get(), CompassFix.by()));
        check("and says so", a.lockLine.getText().toString().equals("The arrow is set by Jupiter: the compass was 9° off."), a.lockLine.getText().toString());
        check("the hold line cleared; Snap on", a.holdLine.getText().length() == 0 && a.snap.isEnabled(), a.holdLine.getText().toString());
        String det = a.details.getText().toString();
        check("its details: 30 frames a second and the frames added up", l != null && det.contains(" · 30 frames a second · " + l.frames + " added up"), det);
        // the ring round the find, where the phone (as the hand last held it, the compass now put right by Jupiter) sees it
        double[] poseNow = Rot.mul(SkyWindowActivity.rz(COMPASS - CompassFix.get()), dev(aim, sky.tx, sky.ty, sky.th));
        double[] rc = l != null && l.dir != null ? screenAt(a, poseNow, l.dir) : new double[]{-1e3, -1e3};
        double rcov = ringCover(guide(a), rc[0], rc[1], 22 * dp, 0xFF81D4FA, 0.2);
        check("the blue ring round the find, labelled", rcov > 0.7, String.format(Locale.US, "%.0f%% of a ring round %.0f,%.0f", 100 * rcov, rc[0], rc[1]));
        ImageView close = (ImageView) Moon.field(a, "closeUp");
        double[] cu = closeUpContrast(close);
        check("its close-up: the stack's patch, a bright point in its middle", close.getVisibility() == View.VISIBLE && cu[0] > cu[1] + 60,
                String.format(Locale.US, "middle %.0f, round it %.0f", cu[0], cu[1]));
        // WHAT YOU FOUND: how far, against the robot's own
        String ft = a.factsText.getText().toString();
        double[] jd = own("jupiter", System.currentTimeMillis());
        Matcher fm = Pattern.compile("It's ([0-9,]+) million km away: the light you caught left Jupiter (\\d+) minutes ago").matcher(ft);
        double km = fm.find() ? Double.parseDouble(fm.group(1).replace(",", "")) : Double.NaN;
        int min = fm.groupCount() >= 2 && !Double.isNaN(km) ? Integer.parseInt(fm.group(2)) : -1;
        check("WHAT YOU FOUND: Jupiter's distance and the light's time, as the robot works them out (to 2 million km and a minute)", facts.getVisibility() == View.VISIBLE
                        && Math.abs(km - jd[3] * 149.5978707) <= 2 && Math.abs(min - jd[3] * 149597870.7 / 299792.458 / 60) <= 1,
                String.format(Locale.US, "%s million km, %d min; robot %.1f million km, %.1f min", fm.groupCount() >= 1 && !Double.isNaN(km) ? fm.group(1) : "?", min,
                        jd[3] * 149.5978707, jd[3] * 149597870.7 / 299792.458 / 60));
        check("and \"Jupiter tonight: its moons\" and \"I saw it with my own eyes\" (the Sun up)", a.tonight.getVisibility() == View.VISIBLE
                && a.eyes.getVisibility() == View.VISIBLE && a.eyes.isEnabled(), "");
        // the cards
        final int t0 = 0;
        waitFor(() -> Hunt.load(app).has("day:jupiter") && Field.toastWith(t0, "Jupiter in daylight") != null, 20_000);
        SkyHunt h = Hunt.load(app);
        double sunNow = ownSun(System.currentTimeMillis())[0];
        check("caught: Jupiter in daylight", h.has("day:jupiter"), "");
        check(String.format(Locale.US, "not Jupiter in full daylight (the Sun %.1f° up, under 20°), nor beside the Moon (down), nor two planets", sunNow),
                !h.has("day:jupiter-high") && !h.has("day:jupiter-moon") && !h.has("day:two-planets") && !h.has("day:trio") && sunNow < 20, "");
        check("the Daylight Planets badge: Venus, Jupiter and Mars by day", h.badges.containsKey("daylight"), h.badges.keySet().toString());
        String banner = Field.toastWith(t0, "Jupiter in daylight");
        check("the banner: the new card and the badge", banner != null && banner.contains("New card: Jupiter in daylight") && banner.contains("Daylight Planets"),
                String.valueOf(banner));
        File snapF = Hunt.snapFile(app, Hunt.snapName("day:jupiter"));
        Bitmap sb = snapF.exists() ? BitmapFactory.decodeFile(snapF.getPath()) : null;
        check("the card's snapshot kept, " + Hunt.SNAP + " px wide", sb != null && sb.getWidth() == Hunt.SNAP, snapF.getName());
        shot(a, "4_jupiter_found", true);
        wholeShot(a, "4_jupiter_found_whole");

        // ---- Snap: a JPEG in Pictures/NightSky, its words, no place in it
        int rows0 = FakeMediaStore.rows.size(), toasts0 = Field.toasts().size();
        List<Long> before = new ArrayList<Long>(FakeMediaStore.rows.keySet());
        Monkey.tap(a.snap, 0.5f, 0.5f);
        waitFor(() -> FakeMediaStore.rows.size() > rows0 && Field.toastAfter(toasts0, "Saved in Pictures/NightSky") != null, 20_000);
        List<Long> fresh = new ArrayList<Long>(FakeMediaStore.rows.keySet());
        fresh.removeAll(before);
        String name = fresh.size() == 1 ? FakeMediaStore.rows.get(fresh.get(0)).getAsString(MediaStore.MediaColumns.DISPLAY_NAME) : "";
        File jpg = fresh.size() == 1 ? FakeMediaStore.file(android.net.Uri.parse("content://media/external/images/media/" + fresh.get(0))) : null;
        check("Snap: one picture saved as JupiterDay_ and the time, \"Saved in Pictures/NightSky\"", fresh.size() == 1 && name.matches("JupiterDay_\\d{8}_\\d{6}\\.jpg")
                && Field.toastAfter(toasts0, "Saved in Pictures/NightSky") != null, name);
        if (jpg != null) {
            ExifInterface ex = new ExifInterface(jpg.getPath());
            boolean gps = ex.getLatLong(new float[2]) || ex.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null || ex.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) != null;
            Bitmap pic = BitmapFactory.decodeFile(jpg.getPath());
            check("its words in the picture, and no place in it", "Night Sky: Jupiter by day".equals(ex.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)) && !gps
                    && pic != null, ex.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION) + (gps ? ", GPS!" : ""));
            if (pic != null) {
                int side = pic.getWidth() / 3;
                float m = side / 12f;
                double[] in = patchContrast(pic, (int) (pic.getWidth() - side - m), (int) m, side);
                check("the picture's close-up (top right): the point bright in its middle", in[0] > in[1] + 60, String.format(Locale.US, "middle %.0f, round it %.0f", in[0], in[1]));
                // the caption along its foot (what, when, how far from the Sun, how bright, the frames): white words, the
                // picture under them black on the robot phone; all of them inside the picture
                int pw = pic.getWidth(), ph = pic.getHeight(), baseY = Math.round(ph - pw / 30f), left = pw, right = -1;
                int[] row = new int[pw];
                for (int y = Math.max(0, Math.round(baseY - pw / 34f * 1.2f)); y < Math.min(ph, Math.round(baseY + pw / 34f * 0.4f)); y++) {
                    pic.getPixels(row, 0, pw, 0, y, pw, 1);
                    for (int x = 0; x < pw; x++) {
                        int col = row[x];
                        if (((col >> 16) & 255) > 170 && ((col >> 8) & 255) > 170 && (col & 255) > 170) {
                            left = Math.min(left, x);
                            right = Math.max(right, x);
                        }
                    }
                }
                check("its caption whole: the words end inside the picture's right edge", right > pw / 4 && right < pw - pw / 80,
                        String.format(Locale.US, "white words from x %d to %d of %d", left, right, pw));
                Moon.save(pic, "5_jupiter_snapped");
            }
        } else {
            check("the picture saved", false, "");
        }
        check("the picture is the last result (the Photos tab's)", new Prefs(app).lastResultUri() != null && new Prefs(app).lastResultUri().endsWith("/" + (fresh.isEmpty() ? "?" : fresh.get(0))),
                String.valueOf(new Prefs(app).lastResultUri()));

        // ---- I saw it with my own eyes; Jupiter tonight
        Monkey.tap(a.eyes, 0.5f, 0.5f);
        waitFor(() -> Hunt.load(app).has("day:jupiter-eye"), 10_000);
        check("\"I saw it with my own eyes\": its card, and the button used up", Hunt.load(app).has("day:jupiter-eye") && !a.eyes.isEnabled(), "");
        Monkey.tap(a.tonight, 0.5f, 0.5f);
        Intent ji = Shadows.shadowOf(a).getNextStartedActivity();
        check("\"Jupiter tonight: its moons\" opens Jupiter's own screen", ji != null && ji.getComponent() != null
                && JupiterActivity.class.getName().equals(ji.getComponent().getClassName()), String.valueOf(ji));

        // ---- the Sun
        long ms = System.currentTimeMillis();
        double[] sun = ownSun(ms);
        MoonCamera before5x = a.camera;
        double[] toSun = Window.hold(sun[1] + 15.5, sun[0] + 2, 0);
        double sepNow = Math.toDegrees(Math.acos(dot(axis(toSun), enu(sun[1], sun[0]))));
        holdAt(toSun, 3);
        check(String.format(Locale.US, "pointed %.0f° from the Sun: the camera shut, released, and the words", sepNow), a.sunShut && a.camera == null && before5x != null
                && before5x.closed && a.status.getText().toString().equals("That's toward the Sun! The camera is off until you turn away. Never look at the Sun."),
                a.status.getText().toString());
        Bitmap gs = guide(a);
        check("the picture red, \"Too near the Sun!\"", redShare(gs) > 0.8, String.format(Locale.US, "%.0f%% red", 100 * redShare(gs)));
        shot(a, "6_jupiter_sun_near", false);
        double[] at23 = Window.hold(sun[1] + 23.5, sun[0] + 2, 0);
        double sep23 = Math.toDegrees(Math.acos(dot(axis(at23), enu(sun[1], sun[0]))));
        holdAt(at23, 3);
        check(String.format(Locale.US, "turned to %.0f° from it: still shut (it opens past 26°)", sep23), a.sunShut && a.camera == null, "");
        ShadowLooper.idleMainLooper(1600, TimeUnit.MILLISECONDS);
        int opens1 = FakeMoonCamera.opens;
        holdAt(aim, 3);
        check("back to Jupiter: the telephoto opens again", !a.sunShut && a.camera != null && FakeMoonCamera.opens == opens1 + 1 && !a.camera.closed,
                a.status.getText().toString());

        // ---- left and come back; Back
        MoonCamera open5x = a.camera;
        SensorEventListener gyro = (SensorEventListener) Moon.field(a, "gyro");
        ctrl.pause();
        check("left: the camera released, the compass and the turn sensor let go", a.camera == null && open5x != null && open5x.closed
                && !ssm.getListeners().contains(a) && !ssm.getListeners().contains(gyro), "");
        int opens2 = FakeMoonCamera.opens;
        ctrl.resume();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("back: the 5x open again, the find and its card still on the screen", a.camera != null && FakeMoonCamera.opens == opens2 + 1 && a.found
                && facts.getVisibility() == View.VISIBLE && ssm.getListeners().contains(a), "");
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean androids = top != null && top.getClass().getName().startsWith("android.app.Activity$$");
        if (top != null) top.onBackInvoked();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        // (as Spin's Back: the system's answer for a screen that isn't its task's first, which Robolectric doesn't give)
        Class<?> rf = Class.forName("android.app.Activity$RequestFinishCallback");
        java.lang.reflect.Constructor<?> k = rf.getDeclaredConstructor(java.lang.ref.WeakReference.class);
        k.setAccessible(true);
        java.lang.reflect.Method finish = rf.getDeclaredMethod("requestFinish");
        finish.setAccessible(true);
        finish.invoke(k.newInstance(new java.lang.ref.WeakReference<Activity>(a)));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        MoonCamera last = a.camera;
        ctrl.pause().stop();
        check("Back closes the screen, and the camera with it", androids && a.isFinishing() && a.camera == null && last != null && last.closed, String.valueOf(top));
        Day.unavailable(a.texture, st);
        ctrl.destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the 5x's frames and the phone's sensors

    /** Frames while the phone is held at {@code base} (the hand moves it round there); true if a find came. */
    boolean run(DayTargetActivity a, double[] base, int frames, Set<String> said, String what) throws Exception {
        for (int k = 0; k < frames; k++) {
            if (!frame(a, base)) return a.found;
            said.add(a.status.getText().toString().replaceAll("\\d+%\\)$", "P%)"));
            if (k % 30 == 29) log(a, what);
            if (a.found) return true;
        }
        return a.found;
    }

    void log(DayTargetActivity a, String what) {
        DayPointer.Look l = a.live != null ? a.live.day : null;
        say(String.format(Locale.US, "  %s, %d frames in all (the stack's crop %s): %s · %s", what, l != null ? l.frames : -1, Moon.field(a.pointer, "cropW"),
                a.status.getText(), l != null ? l.why : ""));
    }

    static String why(DayTargetActivity a) {
        DayPointer.Look l = a.live != null ? a.live.day : null;
        return l == null ? "no look" : String.format(Locale.US, "%d frames, look %d: %s", l.frames, l.looks, l.why);
    }

    /**
     * One frame of the 5x: sim/DayStackTest's sky moved by the hand (its next frame), the turn sensor's reading (the gyro's
     * own idea of the hand, a little out and drifting) and the compass's (the truth, 9.1° out) at the frame's moment, then
     * the RAW frame to the camera's own code on its thread; then a 30th of a second passes.
     */
    boolean frame(DayTargetActivity a, double[] base) throws Exception {
        final MoonCamera cam = a.camera;
        if (cam == null || cam.closed || cam.h == null) return false;
        sky.next();
        short[] p = sky.frame;
        for (int y = 0; y < CH; y++) System.arraycopy(p, y * CW, full, (CY0 + y) * FW + CX0, CW);
        final long t = SystemClock.elapsedRealtimeNanos();
        sensors(dev(base, sky.gtx, sky.gty, sky.gth), dev(base, sky.tx, sky.ty, sky.th), t);
        cam.results.put(t, new long[]{cam.exposure.ns, cam.exposure.iso, Float.floatToIntBits(cam.focus), CaptureResult.LENS_STATE_STATIONARY});
        final CountDownLatch done = new CountDownLatch(1);
        final Throwable[] err = {null};
        boolean posted = cam.h.post(() -> {
            try {
                cam.frame(ShortBuffer.wrap(full), FW, FW, FH, t);
            } catch (Throwable e) {
                err[0] = e;
            } finally {
                done.countDown();
            }
        });
        if (!posted) return false;
        if (!done.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("the camera took two minutes over a frame");
        if (err[0] != null) throw new AssertionError("the camera's frame code threw", err[0]);
        ShadowLooper.idleMainLooper(step++ % 3 == 2 ? 34 : 33, TimeUnit.MILLISECONDS);
        return true;
    }

    /** {@code n} readings of the phone held still at {@code dev}, 25 ms apart. */
    void holdAt(double[] dev, int n) {
        for (int k = 0; k < n; k++) {
            sensors(dev, dev, SystemClock.elapsedRealtimeNanos());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * The turn sensor's reading (its own north {@link #GYRO_NORTH} off) and the compass's ({@link #COMPASS} off) at one
     * moment. The turn sensor's first: Robolectric hands every listener every sensor's events, and the screen's turn
     * listener keeps the first reading of a moment.
     */
    void sensors(double[] gyroDev, double[] trueDev, long t) {
        double decl = Locator.declination(place);
        double[] g = Rot.mul(SkyWindowActivity.rz(GYRO_NORTH), gyroDev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
        ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(game).setValues(Window.quat(g)).setTimestamp(t).build());
        ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(Window.quat(m)).setTimestamp(t).build());
    }

    /**
     * The phone's axes into east-north-up when the hand has moved its picture ({@code tx}, {@code ty}) RAW px and turned
     * it {@code th} radians from where it's held ({@code base}), as sim/DayStackTest's Sky5x moves its picture.
     */
    static double[] dev(double[] base, double tx, double ty, double th) {
        double[] s = Rot.mul(ry(tx / F_PX), Rot.mul(rx(-ty / F_PX), rz(th)));
        double[] mdc = Rot.transpose(SkyWindow.cameraToEnu(Rot.identity(), 90));
        return Rot.mul(base, Rot.mul(Rot.transpose(mdc), Rot.mul(Rot.transpose(s), mdc)));
    }

    static double[] rx(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{1, 0, 0, 0, c, -s, 0, s, c};
    }

    static double[] ry(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, 0, s, 0, 1, 0, -s, 0, c};
    }

    static double[] rz(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
    }

    /** Where a direction (east-north-up) falls in the stack's crop (RAW px) with the phone held at {@code base}. */
    static double[] pixel(double[] base, double[] enu) {
        double[] cam = Rot.mulVec(Rot.transpose(SkyWindow.cameraToEnu(base, 90)), enu);
        double[] px = DayStack.pixel(cam, F_PX, (FW - 1) / 2.0, (FH - 1) / 2.0);
        return new double[]{px[0] - CX0, px[1] - CY0};
    }

    /** The sky's turn: {@code enu} after {@code seconds}, about the celestial pole, westward. */
    static double[] turnSky(double[] enu, double seconds) {
        double w = -7.2921159e-5 * seconds, p = Math.toRadians(LAT);
        double[] k = {0, Math.cos(p), Math.sin(p)};
        double[] kx = {k[1] * enu[2] - k[2] * enu[1], k[2] * enu[0] - k[0] * enu[2], k[0] * enu[1] - k[1] * enu[0]};
        double kd = dot(k, enu), c = Math.cos(w), s = Math.sin(w);
        return new double[]{enu[0] * c + kx[0] * s + k[0] * kd * (1 - c), enu[1] * c + kx[1] * s + k[1] * kd * (1 - c), enu[2] * c + kx[2] * s + k[2] * kd * (1 - c)};
    }

    /** Round the stack's crop: a plain sky of the same blue, the sensor's colours, its grain (the camera meters on the whole frame). */
    void plainRound() {
        Random r = new Random(3);
        double lv = sky.level * 0.85;
        for (int y = 0; y < FH; y++) {
            for (int x = 0; x < FW; x++) {
                double ch = ((x & 1) == 0 && (y & 1) == 0) ? 0.55 : ((x & 1) == 1 && (y & 1) == 1) ? 1.25 : 1;
                full[y * FW + x] = (short) Math.max(0, Math.min(1023, Math.round(64 + lv * ch + 0.04 * lv * r.nextGaussian())));
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the screenshots as the phone shows them

    /**
     * A screenshot as the phone shows its screen: in the picture's box the 5x's live picture (on the robot phone the
     * picture's surface draws a hole), the screen over it. {@code live} false: the camera off, black under the screen.
     */
    void shot(DayTargetActivity a, String name, boolean live) throws Exception {
        Window.screenOf(a, null);
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        View v = a.findViewById(android.R.id.content);
        Bitmap screen = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888);
        screen.eraseColor(0xFF000000);
        v.draw(new Canvas(screen));
        Moon.save(under(screen, a, v, live), name);
    }

    /** The whole scrolling screen in one tall picture (as Day.whole draws it), the live picture in its box. */
    void wholeShot(DayTargetActivity a, String name) throws Exception {
        android.widget.ScrollView sv = Moon.findScroll(a.findViewById(android.R.id.content));
        if (sv == null) return;
        View child = sv.getChildAt(0);
        int w = a.getResources().getDisplayMetrics().widthPixels;
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = Math.max(1, Math.min(12000, child.getMeasuredHeight()));
        child.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFFF6E8);
        child.draw(new Canvas(b));
        Moon.save(under(b, a, child, true), name);
        Day.layout(a);
    }

    /** {@code screen} (drawn from {@code root}) over the live picture in the picture's box. */
    Bitmap under(Bitmap screen, DayTargetActivity a, View root, boolean live) {
        View box = (View) a.texture.getParent();
        int x = 0, y = 0;
        for (View p = box; p != root; ) {
            View q = (View) p.getParent();
            x += p.getLeft() - q.getScrollX();
            y += p.getTop() - q.getScrollY();
            p = q;
        }
        Bitmap out = Bitmap.createBitmap(screen.getWidth(), screen.getHeight(), Bitmap.Config.ARGB_8888);
        out.eraseColor(0xFF000000);
        Canvas c = new Canvas(out);
        if (live) c.drawBitmap(livePicture(a, box.getWidth(), box.getHeight()), x, y, null);
        c.drawBitmap(screen, 0, 0, null);
        return out;
    }

    /**
     * The 5x's live picture in a box {@code bw} x {@code bh} as the screen shows it (the frame's long side its height,
     * as the screen's arrow and circle take it): in the stack's crop sim/DayStackTest's latest frame, round it the same
     * sky (its gradient and grain) that the robot made up for the camera to meter on; the lens's shading and the hot
     * pixels taken out as a phone's camera does; 4 x 4 pixels a dot, the sensor's colours balanced a little toward
     * daylight's (its green less).
     */
    Bitmap livePicture(DayTargetActivity a, int bw, int bh) {
        double fs = (bh / 2.0) / Math.tan(Math.toRadians(a.fovLong() / 2));
        // the screen's plane to the sensor's, both square to the lens: straight lines, from three points
        double[] o = toCrop(fs, bw, bh, 0, 0), ox = toCrop(fs, bw, bh, 1, 0), oy = toCrop(fs, bw, bh, 0, 1);
        double ax = ox[0] - o[0], ay = ox[1] - o[1], bx = oy[0] - o[0], by = oy[1] - o[1];
        double cs = Math.cos(sky.th), sn = Math.sin(sky.th);
        double ex = Math.cos(sky.gradDir) * cs - Math.sin(sky.gradDir) * sn, ey = Math.cos(sky.gradDir) * sn + Math.sin(sky.gradDir) * cs;
        double gk = sky.grad / (CW / 2.0), r2c = sky.cx * sky.cx + sky.cy * sky.cy, norm = 0.55 / sky.level;
        double grain = Math.sqrt(sky.level / sky.gain + sky.read * sky.read);
        java.util.Map<Integer, Integer> hot = new java.util.HashMap<Integer, Integer>();
        for (int[] hp : sky.hot) hot.put(hp[1] * CW + hp[0], hp[2]);
        Random r = new Random(5);
        int[] px = new int[bw * bh];
        double[] s = new double[3];
        int[] n = new int[3];
        for (int sy = 0; sy < bh; sy++) {
            for (int sx = 0; sx < bw; sx++) {
                double fx = o[0] + (sx + 0.5) * ax + (sy + 0.5) * bx, fy = o[1] + (sx + 0.5) * ay + (sy + 0.5) * by;
                int x0 = ((int) Math.floor(fx) - 2) & ~1, y0 = ((int) Math.floor(fy) - 2) & ~1;
                s[0] = s[1] = s[2] = 0;
                n[0] = n[1] = n[2] = 0;
                for (int y = y0; y < y0 + 4; y++) {
                    for (int x = x0; x < x0 + 4; x++) {
                        int ch = ((x & 1) == 0 && (y & 1) == 0) ? 0 : ((x & 1) == 1 && (y & 1) == 1) ? 2 : 1;
                        double v;
                        if (x >= 0 && x < CW && y >= 0 && y < CH) {
                            int at = y * CW + x;
                            Integer hp = hot.get(at);
                            double r2 = (x - sky.cx) * (x - sky.cx) + (y - sky.cy) * (y - sky.cy);
                            v = (sky.frame[at] - (hp == null ? 0 : hp) - 64) / (1 - 0.35 * r2 / r2c);
                        } else {
                            double f = ch == 0 ? 0.55 : ch == 2 ? 1.25 : 1;
                            v = f * sky.level * (1 + gk * ((x - sky.cx - sky.tx) * ex + (y - sky.cy - sky.ty) * ey)) + grain * r.nextGaussian();
                        }
                        s[ch] += v;
                        n[ch]++;
                    }
                }
                px[sy * bw + sx] = 0xFF000000 | (to255(s[0] / n[0] * norm) << 16) | (to255(0.85 * s[1] / n[1] * norm) << 8) | to255(s[2] / n[2] * norm);
            }
        }
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, bw, 0, 0, bw, bh);
        return b;
    }

    static int to255(double v) {
        return (int) Math.min(255, Math.round(255 * Math.pow(Math.max(0, v), 0.9)));
    }

    /** A point of the picture's box on the screen (px from its top left) to the stack's crop (RAW px), by the phone's own axes. */
    static double[] toCrop(double fs, int bw, int bh, double sx, double sy) {
        double[] d = {sx - bw / 2.0, -(sy - bh / 2.0), -fs};
        double l = Math.sqrt(dot(d, d));
        return pixel(Rot.identity(), new double[]{d[0] / l, d[1] / l, d[2] / l});
    }

    // ------------------------------------------------------------------------------------------------
    // what's drawn

    /** The screen's overlay (arrow, circle, ring, the Sun's warning) drawn alone. */
    static Bitmap guide(DayTargetActivity a) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, a.guide.getWidth()), Math.max(1, a.guide.getHeight()), Bitmap.Config.ARGB_8888);
        a.guide.draw(new Canvas(b));
        return b;
    }

    /** The middle of the pixels near {@code colour} (opaque, within {@code tol} each way), or null. */
    static double[] colour(Bitmap b, int colour, int tol) {
        double sx = 0, sy = 0;
        int n = 0, w = b.getWidth();
        int[] px = new int[w * b.getHeight()];
        b.getPixels(px, 0, w, 0, 0, w, b.getHeight());
        for (int y = 0; y < b.getHeight(); y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                if ((c >>> 24) < 200 || !close(c, colour, tol)) continue;
                sx += x;
                sy += y;
                n++;
            }
        }
        return n < 20 ? null : new double[]{sx / n, sy / n};
    }

    static boolean close(int a, int b, int tol) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= tol && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= tol && Math.abs((a & 255) - (b & 255)) <= tol;
    }

    /**
     * The share of a circle round (cx, cy) of radius {@code r} with an opaque pixel near {@code colour} within 3 px (the
     * bottom quarter, where the words go, left out); {@code tolShare}: how far each channel may be off (share of 255).
     */
    static double ringCover(Bitmap b, double cx, double cy, double r, int colour, double tolShare) {
        int hits = 0, n = 0, tol = (int) (255 * tolShare);
        for (int k = 0; k < 360; k += 2) {
            double t = Math.toRadians(k);
            if (k > 45 && k < 135) continue;
            n++;
            int x0 = (int) Math.round(cx + r * Math.cos(t)), y0 = (int) Math.round(cy + r * Math.sin(t));
            boolean hit = false;
            for (int dy = -3; dy <= 3 && !hit; dy++) {
                for (int dx = -3; dx <= 3 && !hit; dx++) {
                    int x = x0 + dx, y = y0 + dy;
                    if (x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight()) continue;
                    int c = b.getPixel(x, y);
                    hit = (c >>> 24) >= 200 && close(c, colour, tol);
                }
            }
            if (hit) hits++;
        }
        return n == 0 ? 0 : hits / (double) n;
    }

    static double redShare(Bitmap b) {
        int red = 0, n = 0;
        for (int y = 0; y < b.getHeight(); y += 7) {
            for (int x = 0; x < b.getWidth(); x += 7) {
                int c = b.getPixel(x, y);
                n++;
                if ((c >>> 24) > 100 && ((c >> 16) & 255) > 2 * ((c >> 8) & 255)) red++;
            }
        }
        return n == 0 ? 0 : red / (double) n;
    }

    /** A close-up's brightness: its middle 6 x 6 against the ring 12 to 20 from the middle (0-255 grey). */
    static double[] closeUpContrast(ImageView v) {
        android.graphics.drawable.Drawable d = v.getDrawable();
        if (!(d instanceof BitmapDrawable)) return new double[]{0, 0};
        Bitmap b = ((BitmapDrawable) d).getBitmap();
        return patchContrast(b, 0, 0, b.getWidth());
    }

    /** A square patch's middle (its 1/8 round the centre, brightest pixel's grey) against its outer part's mean grey. */
    static double[] patchContrast(Bitmap b, int x0, int y0, int side) {
        double mid = 0, outer = 0;
        int no = 0;
        int c = side / 2, inner = Math.max(2, side / 8);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int px = x0 + x, py = y0 + y;
                if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) continue;
                int g = (b.getPixel(px, py) >> 8) & 255;
                double d = Math.max(Math.abs(x - c), Math.abs(y - c));
                if (d <= inner) mid = Math.max(mid, g);
                else if (d >= side / 4 && d < side / 2 - 2) {
                    outer += g;
                    no++;
                }
            }
        }
        return new double[]{mid, no == 0 ? 0 : outer / no};
    }

    /** Where a direction is drawn on the screen's picture for a phone held at {@code pose} (the picture's own camera: the 5x's angle on its long side). */
    static double[] screenAt(DayTargetActivity a, double[] pose, double[] enu) {
        int w = a.guide.getWidth(), h = a.guide.getHeight();
        double f = (h / 2.0) / Math.tan(Math.toRadians(a.fovLong() / 2));
        double[] x = {pose[0], pose[3], pose[6]}, y = {pose[1], pose[4], pose[7]}, back = {-pose[2], -pose[5], -pose[8]};
        double cx = dot(enu, x), cy = -dot(enu, y), cz = dot(enu, back);
        return new double[]{w / 2.0 + f * cx / cz, h / 2.0 + f * cy / cz};
    }

    /** A direction's angles to the right and up from where a phone held at {@code dev} points (degrees). */
    static double[] rightUp(double[] dev, double[] enu) {
        double[] x = {dev[0], dev[3], dev[6]}, y = {dev[1], dev[4], dev[7]}, back = {-dev[2], -dev[5], -dev[8]};
        double z = dot(enu, back);
        return new double[]{Math.toDegrees(Math.atan2(dot(enu, x), z)), Math.toDegrees(Math.atan2(dot(enu, y), z))};
    }

    /** "Jupiter: 25° to the right and 6° higher" within a degree of {@code ra}. */
    static boolean near(String words, double[] ra) {
        Matcher m = Pattern.compile("^Jupiter: (\\d+)° to the (right|left) and (\\d+)° (higher|lower)$").matcher(words);
        if (!m.matches()) return false;
        double r = Integer.parseInt(m.group(1)) * (m.group(2).equals("right") ? 1 : -1), u = Integer.parseInt(m.group(3)) * (m.group(4).equals("higher") ? 1 : -1);
        return Math.abs(r - ra[0]) <= 1 && Math.abs(u - ra[1]) <= 1;
    }

    static double[] axis(double[] dev) {
        return new double[]{-dev[2], -dev[5], -dev[8]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] enu(double azDeg, double altDeg) {
        return Window.enu(azDeg, altDeg);
    }

    static double norm180(double d) {
        d = ((d % 360) + 360) % 360;
        return d > 180 ? d - 360 : d;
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
    // the robot's own sky (none of the app's code)

    /** "south-west" for an azimuth (degrees from north through east), eight ways. */
    static String way(double az) {
        String[] w = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        double a = ((az % 360) + 360) % 360;
        return w[(int) ((a + 22.5) / 45) % 8];
    }

    static double jd(long ms) {
        return ms / 86_400_000.0 + 2440587.5;
    }

    /** The Sun's {height, direction} (degrees) from the place now: the Astronomical Almanac's low-precision formulas. */
    double[] ownSun(long ms) {
        double[] rd = sunRaDec(jd(ms));
        return altAz(rd[0], rd[1], jd(ms), LAT, lon);
    }

    static double[] sunRaDec(double jd) {
        double n = jd - 2451545.0;
        double l = 280.460 + 0.9856474 * n, g = Math.toRadians(357.528 + 0.9856003 * n);
        double lam = Math.toRadians(l + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)), eps = Math.toRadians(23.439 - 0.0000004 * n);
        return new double[]{Math.toDegrees(Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam))), Math.toDegrees(Math.asin(Math.sin(eps) * Math.sin(lam)))};
    }

    /**
     * JPL's approximate Keplerian elements (Standish, 1800-2050), J2000 ecliptic: a (AU), e, I, L, the perihelion's
     * longitude, the node's (degrees), then each one's change a century. The Earth-Moon barycentre first.
     */
    static final String[] PLANETS = {"earth", "venus", "mars", "jupiter", "saturn"};
    static final double[][] ELEMENTS = {
            {1.00000261, 0.01671123, -0.00001531, 100.46457166, 102.93768193, 0.0, 0.00000562, -0.00004392, -0.01294668, 35999.37244981, 0.32327364, 0.0},
            {0.72333566, 0.00677672, 3.39467605, 181.97909950, 131.60246718, 76.67984255, 0.00000390, -0.00004107, -0.00078890, 58517.81538729, 0.00268329,
                    -0.27769418},
            {1.52371034, 0.09339410, 1.84969142, -4.55343205, -23.94362959, 49.55953891, 0.00001847, 0.00007882, -0.00813131, 19140.30268499, 0.44441088,
                    -0.29257343},
            {5.20288700, 0.04838624, 1.30439695, 34.39644051, 14.72847983, 100.47390909, -0.00011607, -0.00013253, -0.00183714, 3034.74612775, 0.21252668,
                    0.20469106},
            {9.53667594, 0.05386179, 2.48599187, 49.95424423, 92.59887831, 113.66242448, -0.00125060, -0.00050991, 0.00193609, 1222.49362201, -0.41897216,
                    -0.28867794}};
    /** The bright stars' J2000 places (degrees): Sirius, Vega, Arcturus, Capella. */
    static final String[] STARS = {"sirius", "vega", "arcturus", "capella"};
    static final double[][] STAR_RA_DEC = {{101.28715, -16.71612}, {279.23473, 38.78369}, {213.91530, 19.18241}, {79.17233, 45.99799}};

    static double[] helio(int k, double t) {
        double[] e = ELEMENTS[k];
        double a = e[0] + e[6] * t, ec = e[1] + e[7] * t, inc = Math.toRadians(e[2] + e[8] * t), l = e[3] + e[9] * t, peri = e[4] + e[10] * t,
                node = e[5] + e[11] * t;
        double w = Math.toRadians(peri - node), o = Math.toRadians(node), m = Math.toRadians(norm180(l - peri));
        double ea = m + ec * Math.sin(m);
        for (int i = 0; i < 30; i++) ea -= (ea - ec * Math.sin(ea) - m) / (1 - ec * Math.cos(ea));
        double xp = a * (Math.cos(ea) - ec), yp = a * Math.sqrt(1 - ec * ec) * Math.sin(ea);
        double cw = Math.cos(w), sw = Math.sin(w), co = Math.cos(o), so = Math.sin(o), ci = Math.cos(inc), si = Math.sin(inc);
        return new double[]{(cw * co - sw * so * ci) * xp + (-sw * co - cw * so * ci) * yp, (cw * so + sw * co * ci) * xp + (-sw * so + cw * co * ci) * yp,
                sw * si * xp + cw * si * yp};
    }

    /** Ecliptic longitude and latitude of J2000 (degrees) to right ascension and declination of date: the equinox's precession, the obliquity of date. */
    static double[] eclToDate(double lamDeg, double betDeg, double t) {
        double eps = Math.toRadians(23.439291 - 0.0130042 * t), l = Math.toRadians(lamDeg + 1.396971 * t), b = Math.toRadians(betDeg);
        return new double[]{Math.toDegrees(Math.atan2(Math.sin(l) * Math.cos(eps) - Math.tan(b) * Math.sin(eps), Math.cos(l))),
                Math.toDegrees(Math.asin(Math.sin(b) * Math.cos(eps) + Math.cos(b) * Math.sin(eps) * Math.sin(l)))};
    }

    static double[] altAz(double raDeg, double decDeg, double jd, double lat, double lon) {
        double gmst = 280.46061837 + 360.98564736629 * (jd - 2451545.0);
        double hh = Math.toRadians(gmst + lon - raDeg), d = Math.toRadians(decDeg), p = Math.toRadians(lat);
        double alt = Math.asin(Math.sin(p) * Math.sin(d) + Math.cos(p) * Math.cos(d) * Math.cos(hh));
        double az = Math.atan2(-Math.cos(d) * Math.sin(hh), Math.sin(d) * Math.cos(p) - Math.cos(d) * Math.cos(hh) * Math.sin(p));
        return new double[]{Math.toDegrees(alt), ((Math.toDegrees(az) % 360) + 360) % 360};
    }

    /** A target's {height, direction, degrees from the Sun, distance (AU; NaN a star)} from the place at {@code ms}: the robot's own sums. */
    double[] own(String id, long ms) {
        double j = jd(ms), t = (j - 2451545.0) / 36525;
        double[] rd;
        double dist = Double.NaN;
        int k = java.util.Arrays.asList(PLANETS).indexOf(id), s = java.util.Arrays.asList(STARS).indexOf(id);
        if (k > 0) {
            double[] e = helio(0, t), p = helio(k, t);
            double x = p[0] - e[0], y = p[1] - e[1], z = p[2] - e[2];
            dist = Math.sqrt(x * x + y * y + z * z);
            // where it was when the light left it
            p = helio(k, t - dist * 0.0057755183 / 36525);
            x = p[0] - e[0];
            y = p[1] - e[1];
            z = p[2] - e[2];
            rd = eclToDate(Math.toDegrees(Math.atan2(y, x)), Math.toDegrees(Math.atan2(z, Math.hypot(x, y))), t);
        } else if (s >= 0) {
            double e0 = Math.toRadians(23.4392911), a = Math.toRadians(STAR_RA_DEC[s][0]), d = Math.toRadians(STAR_RA_DEC[s][1]);
            double lam = Math.atan2(Math.sin(a) * Math.cos(e0) + Math.tan(d) * Math.sin(e0), Math.cos(a));
            double bet = Math.asin(Math.sin(d) * Math.cos(e0) - Math.cos(d) * Math.sin(e0) * Math.sin(a));
            rd = eclToDate(Math.toDegrees(lam), Math.toDegrees(bet), t);
        } else {
            throw new IllegalArgumentException("no " + id + " in the robot's sky");
        }
        double[] sun = sunRaDec(j);
        double[] h = altAz(rd[0], rd[1], j, LAT, lon);
        double ra1 = Math.toRadians(rd[0]), d1 = Math.toRadians(rd[1]), ra2 = Math.toRadians(sun[0]), d2 = Math.toRadians(sun[1]);
        double el = Math.toDegrees(Math.acos(Math.sin(d1) * Math.sin(d2) + Math.cos(d1) * Math.cos(d2) * Math.cos(ra1 - ra2)));
        return new double[]{h[0], h[1], el, dist};
    }

    @SuppressWarnings("unused")
    static ViewGroup unused;
}
