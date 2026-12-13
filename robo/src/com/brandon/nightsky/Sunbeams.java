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
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.GoodNow;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.QuestSky;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.sim.DayTest;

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
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.StreamConfigurationMapBuilder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Sunbeam Finder and "Good right now" (3.12) end to end, on the simulated Pixel 10 Pro XL of {@link Day},
 * {@link Field} and {@link Rainbow}: an evening at 39° N with the Sun 3° below the horizon in the west, the rotation
 * sensor's compass 9° off the truth, nothing asked of the internet. {@link FakeHaloCamera} opens the app's own
 * {@link HaloCamera} (the main camera zoomed out to 0.5x: the 5x stays shut); the phone is held still toward where the
 * Sun set, and the robot's finger swipes through the whole window along lines on the live picture that pass through where
 * the real Sun is (great circles through the Sun are straight lines on a camera's picture).
 * <p>
 * The Day tab's Sunbeams card under the Halo &amp; Rainbow Hunter and its button. The Finder: the widest camera, the live
 * picture three wide and four tall; a tap and a short swipe not taken for rays; two rays ("Trace at least three
 * rays."), the page not scrolling under the finger; the third: "you found it" on the height alone (the compass's caveat),
 * Crepuscular rays and Rays from a set Sun in the album, the meeting point ringed green where the rays meet and the Sun
 * marked where the compass puts it (9° along); Undo and Clear; rays meeting 40° from the Sun and rays that don't meet,
 * refused with why; a Sun lock (the Halo Hunter's at sunset, 2 minutes ago): the whole place judged, found to under 1°;
 * turned round, rays to the point opposite the Sun: Anticrepuscular rays, Both ends and the Parallel Light badge; Snap.
 * Then an afternoon with the Sun 12° up and in the Finder's own picture: its Sun lock puts the compass's 9° right.
 * Then the Day tab's "Good right now" chips through eleven skies and times (the place moved round the world so the Sun is
 * where each needs it, the forecast written as Open-Meteo's): each chip opens its tool.
 * <p>
 * Usage: robo/run.sh Sunbeams
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeHaloCamera.class})
public class Sunbeams {
    /** The Sun's height this evening (degrees); the compass's error is Field's (9° anticlockwise of the truth). */
    static final double SUN_ALT = -3, COMPASS = Field.COMPASS;
    static int failed, checks;
    static File out;
    static Application app;
    final Field fld = new Field();
    Locator.Place place;
    ActivityController<SunbeamActivity> ctrl;
    SunbeamActivity a;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        checks++;
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void sunbeams() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "sunbeams");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Day.clearFix();

        // an evening at 39° N with the Sun 3° below the horizon in the west
        long now = System.currentTimeMillis();
        settle(placeWith(SUN_ALT, now, true));
        double[] s0 = sunNow();
        say(String.format(Locale.US, "place 39.0, %.0f: the Sun %.2f° up at %.1f°", place.lonDeg, altDeg(s0), azDeg(s0)));

        // the phone's main camera, zooming out onto the ultrawide at 0.5x, and its rotation sensor
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        CameraCharacteristics cc = Window.camera((float) Field.FOCAL_MM, 1.68f, (float) Field.SENSOR_W_MM, (float) Field.SENSOR_H_MM, 10f,
                Field.SENSOR_W, Field.SENSOR_H);
        ShadowCameraCharacteristics scc = Shadow.extract(cc);
        scc.set(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE, new Range<Float>(0.5f, 10f));
        scc.set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, StreamConfigurationMapBuilder.newBuilder()
                .addOutputSize(ImageFormat.YUV_420_888, new Size(Field.SENSOR_W, Field.SENSOR_H))
                .addOutputSize(ImageFormat.YUV_420_888, new Size(1600, 1200)).addOutputSize(ImageFormat.YUV_420_888, new Size(640, 480))
                .addOutputSize(new Size(1440, 1080)).build());
        Shadows.shadowOf(cm).addCamera("0", cc);
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        fld.ssm = Shadows.shadowOf(sm);
        fld.rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        fld.ssm.addSensor(fld.rv);

        // nothing asked of the internet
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

        Intent in = dayCard();
        finder(in);
        dayLock();
        chips();

        say(String.format(Locale.US, "==== %d problems (%d checks, %.0f s)", failed, checks, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the Day tab's card

    Intent dayCard() throws Exception {
        say("== the Day tab's Sunbeams card");
        ActivityController<DayActivity> dc = Robolectric.buildActivity(DayActivity.class).setup();
        DayActivity d = dc.get();
        Day.layout(d);
        View content = d.findViewById(android.R.id.content);
        final View open = content.findViewWithTag("day:sunbeams");
        final TextView line = content.findViewWithTag("sunbeams:line");
        fld.waitFor(() -> line != null && line.getText().length() > 0, 10_000);
        String all = Day.texts(content), l = line == null ? "" : line.getText().toString();
        say("  " + l.replace("\n", " / "));
        check("the card: SUNBEAMS, \"Rays in the sky? Trace them and find the Sun\"", all.contains("SUNBEAMS")
                && all.contains("Rays in the sky? Trace them and find the Sun"), "");
        double[] s = sunNow();
        check("its line: where to look with the Sun set in the " + DayGuide.way(azDeg(s)) + ", no sunbeams traced yet",
                l.startsWith("The Sun has set in the " + DayGuide.way(azDeg(s)) + ": look for rays fanning up") && l.endsWith("\nNo sunbeams traced yet."), l);
        View halo = content.findViewWithTag("day:halo");
        ViewGroup haloCard = halo == null ? null : (ViewGroup) halo.getParent(), card = open == null ? null : (ViewGroup) open.getParent();
        ViewGroup col = haloCard == null ? null : (ViewGroup) haloCard.getParent();
        check("under the Halo & Rainbow Hunter's card", col != null && card != null && col.indexOfChild(card) == col.indexOfChild(haloCard) + 1, "");
        View chips = (View) Moon.field(d, "goodNow"), date = (View) Moon.field(d, "dateLine");
        check("and Good right now under the date", col != null && col.indexOfChild(chips) == col.indexOfChild(date) + 1, "");
        check("its button: Open the Sunbeam Finder", open instanceof Button && ((Button) open).getText().toString().equals("Open the Sunbeam Finder"), "");
        if (open != null) Monkey.tap(open, 0.5f, 0.5f);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        Intent i = Shadows.shadowOf(d).getNextStartedActivity();
        check("a tap on it opens the Sunbeam Finder", i != null && i.getComponent() != null && SunbeamActivity.class.getName().equals(i.getComponent().getClassName()),
                i == null ? "nothing" : String.valueOf(i.getComponent()));
        Day.whole(d, "1_day");
        dc.pause().stop().destroy();
        return i != null ? i : new Intent(app, SunbeamActivity.class);
    }

    // ------------------------------------------------------------------------------------------------
    // the Finder

    void finder(Intent in) throws Exception {
        say("== the Sunbeam Finder");
        open(in);
        HaloCamera cam = a.camera;
        double fov = Math.toDegrees(2 * Math.atan(Field.SENSOR_W_MM / (2 * Field.FOCAL_MM * 0.5)));
        check("the widest camera: the main camera zoomed out to 0.5x (the 5x shut), its angle from the lens", cam != null && "0".equals(cam.cameraId)
                && cam.zoom == 0.5f && Math.abs(a.fovLong - fov) < 0.01, cam == null ? "no camera" : String.format(Locale.US, "%.2f° across", a.fovLong));
        int w = a.rays.getWidth(), h = a.rays.getHeight();
        check("the live picture three wide, four tall", w == a.getResources().getDisplayMetrics().widthPixels && Math.abs(h - w * 4 / 3) <= 1, w + " x " + h);
        String all = Day.texts(a.findViewById(android.R.id.content));
        double[] s = sunNow();
        check("SUNBEAM FINDER, where to look (no numbers), how to find the Sun, what's going on, the five cards", all.contains("SUNBEAM FINDER")
                && a.sunLine.getText().toString().startsWith("The Sun has set in the " + DayGuide.way(azDeg(s))) && all.contains("HOW TO FIND THE SUN")
                && all.contains("WHAT'S GOING ON") && all.contains("○ Crepuscular rays") && all.contains("○ Both ends"), a.sunLine.getText().toString());
        check("no rays yet: what to do; no Sun lock: heights", a.verdictLine.getText().toString().equals("Trace three rays and find out where they meet.")
                && a.lockLine.getText().toString().startsWith("No Sun lock in the last 10 minutes") && !a.undoBtn.isEnabled() && !a.clearBtn.isEnabled(),
                a.verdictLine.getText() + " / " + a.lockLine.getText());

        // held still toward where the Sun set, 12° up
        fld.rotation(Window.hold(azDeg(s), 12, 0), 4);
        check("the phone's pose read: swipe along a ray", a.viewToEnu != null && a.status.getText().toString().equals("Swipe along a ray with your finger."),
                a.status.getText().toString());
        Window.screenOf(a, "2_finder");
        double[] p = trueSpot(s);
        say(String.format(Locale.US, "  the real Sun is at (%.0f, %.0f) on the picture", p[0], p[1]));
        ScrollView sv = Moon.findScroll(a.findViewById(android.R.id.content));

        // a tap and a short swipe aren't rays
        Monkey.tap(a.rays, 0.5f, 0.3f);
        swipe(p[0], p[1] - 150, p[0], p[1] - 150 - 30);
        check("a tap, and a swipe of 15 dp: not rays", a.traced.isEmpty(), a.traced.size() + " rays");

        // three swipes along lines through where the real Sun is
        swipeThrough(p, -35, 70, 420);
        check("one ray: \"Trace at least three rays.\", 2 more", a.traced.size() == 1 && "Trace at least three rays.".equals(a.verdictLine.getText().toString())
                && a.status.getText().toString().equals("1 ray: 2 more."), a.verdictLine.getText() + " / " + a.status.getText());
        swipeThrough(p, 0, 60, 460);
        check("two rays: 1 more; the page didn't scroll under the finger", a.traced.size() == 2 && a.status.getText().toString().equals("2 rays: 1 more.")
                && sv != null && sv.getScrollY() == 0, a.status.getText() + (sv == null ? "" : ", scrolled " + sv.getScrollY()));
        swipeThrough(p, 35, 80, 400);
        String v = a.verdictLine.getText().toString();
        say("  " + v);
        double meetH = number(v, "Your rays meet ([0-9.]+)° below the horizon"), sunH = number(v, "The Sun is ([0-9.]+)° below it there right now");
        check("three: \"Your rays meet 3.0° below the horizon. The Sun is 3.0° below it there right now: you found it!\" (on the height alone)",
                a.verdict != null && a.verdict.found && !a.verdict.locked && Math.abs(meetH - sunH) <= 0.3 && Math.abs(sunH + altDeg(s)) <= 0.06
                        && v.contains("you found it!") && v.contains("The compass may be a few degrees out") && a.verdictLine.getCurrentTextColor() == DayUi.GREEN,
                String.format(Locale.US, "the meeting point %.2f° off in height, %.1f° along the horizon", a.verdict == null ? 99 : a.verdict.heightOffDeg,
                        a.verdict == null ? 99 : a.verdict.offDeg));
        fld.waitFor(() -> {
            SkyHunt k = Hunt.load(app);
            return k.has("ray:crep") && k.has("ray:set");
        }, 10_000);
        SkyHunt album = Hunt.load(app);
        check("caught: Crepuscular rays and Rays from a set Sun (not the hidden Sun to 1°: no Sun lock)", album.has("ray:crep") && album.has("ray:set")
                && !album.has("ray:found") && !album.has("ray:anti"), album.caught.keySet().toString());
        String setNote = album.has("ray:set") ? album.caught.get("ray:set").note : null;
        check("the card's back: where the rays met (\"Sun 2.9° down, found 0.0° off in height\")", setNote != null
                && setNote.matches("Sun \\d+\\.\\d° down, found \\d+\\.\\d° off in height"), String.valueOf(setNote));
        fld.waitFor(() -> a.cardsHead.getText().toString().startsWith("2 of"), 5000);
        String toast = Field.toastWith(0, "Rays from a set Sun");
        check("the banner, and the cards list ✓ them", toast != null && toast.startsWith("Sky Hunt: ") && a.cardsHead.getText().toString().equals("2 of the five caught.")
                && Day.texts(a.findViewById(android.R.id.content)).contains("✓ Rays from a set Sun"), String.valueOf(toast));
        // on the picture: the rays' meeting point ringed green where the real Sun is; the Sun marked where the compass puts it
        Bitmap ov = overlay();
        double[] q = compassSpot(s);
        // (the rings: the meeting point's 9 dp, the Sun's 14 dp, at 2 px a dp)
        int green = near(ov, p[0], p[1], 16, 0xFF69F0AE), amber = near(ov, q[0], q[1], 32, 0xFFFFB300);
        check("drawn: the meeting point ringed green on the real Sun; the Sun's ring where the compass puts it, 9° along", green > 30 && amber > 30
                && Math.abs(q[0] - p[0]) > 40, String.format(Locale.US, "%d green px, %d amber px %.0f px away", green, amber, Math.abs(q[0] - p[0])));
        Window.screenOf(a, "3_found");

        // Undo and Clear
        Monkey.tap(a.undoBtn, 0.5f, 0.5f);
        check("Undo: two rays again", a.traced.size() == 2 && "Trace at least three rays.".equals(a.verdictLine.getText().toString()), a.verdictLine.getText().toString());
        Monkey.tap(a.clearBtn, 0.5f, 0.5f);
        check("Clear: none", a.traced.isEmpty() && a.verdict == null && !a.undoBtn.isEnabled(), "");

        // rays meeting far from the Sun, and rays that don't meet
        double[] far = spot(HaloOptics.enu(altDeg(s) + 40, azDeg(s)));
        swipeThrough(far, -40, 60, 300);
        swipeThrough(far, 0, 60, 300);
        swipeThrough(far, 40, 60, 300);
        check("rays meeting 40° above the Sun: \"They meet far from the Sun: not sunbeams.\" (red)", "They meet far from the Sun: not sunbeams."
                .equals(a.verdictLine.getText().toString()) && a.verdictLine.getCurrentTextColor() == DayUi.RED, a.verdictLine.getText().toString());
        Monkey.tap(a.clearBtn, 0.5f, 0.5f);
        swipe(120, 900, 330, 220);
        swipe(700, 900, 490, 220);
        swipe(80, 470, 740, 560);
        check("three lines making a triangle: \"These lines don't meet in one place, and sunbeams always do. Contrails or cloud streets?\"",
                "These lines don't meet in one place, and sunbeams always do. Contrails or cloud streets?".equals(a.verdictLine.getText().toString()),
                a.verdictLine.getText() + String.format(Locale.US, " (give or take %.1f°)", a.verdict == null || a.verdict.meet == null ? 0 : a.verdict.meet.sigmaDeg));
        Window.screenOf(a, "4_refused");
        check("no cards for either", Hunt.load(app).caught.size() == 2, Hunt.load(app).caught.keySet().toString());
        Monkey.tap(a.clearBtn, 0.5f, 0.5f);

        // a Sun lock 2 minutes ago (the Halo Hunter saw the Sun set): the whole place
        CompassFix.set(COMPASS, "the Sun");
        swipeThrough(p, -30, 70, 420);
        swipeThrough(p, 5, 60, 460);
        swipeThrough(p, 40, 80, 400);
        v = a.verdictLine.getText().toString();
        say("  " + v);
        check("with the Sun lock: \"... 0.X° from where the Sun is right now (...): you found it!\", no caveat", a.verdict != null && a.verdict.locked
                && a.verdict.found && a.verdict.offDeg < 1 && v.contains("° from where the Sun is right now") && v.contains("you found it!") && !v.contains("compass"),
                a.verdict == null ? "" : String.format(Locale.US, "%.2f° off", a.verdict.offDeg));
        check("the lock's line: put right by the Sun, 9° off", a.lockLine.getText().toString().startsWith("Sun lock: the compass was put right by the Sun (9° off)"),
                a.lockLine.getText().toString());
        fld.waitFor(() -> Hunt.load(app).has("ray:found"), 10_000);
        check("caught: The hidden Sun found to 1°", Hunt.load(app).has("ray:found"), "");
        String foundNote = Hunt.load(app).has("ray:found") ? Hunt.load(app).caught.get("ray:found").note : null;
        check("its back: \"Sun 2.9° down, found 0.0° off\" (the whole place, not just the height)", foundNote != null
                && foundNote.matches("Sun \\d+\\.\\d° down, found \\d+\\.\\d° off"), String.valueOf(foundNote));
        Bitmap ov2 = overlay();
        check("drawn: the Sun's ring on the meeting point now", near(ov2, p[0], p[1], 32, 0xFFFFB300) > 30, "");
        Window.screenOf(a, "5_locked");

        // turned round: rays to the point opposite the Sun
        Monkey.tap(a.clearBtn, 0.5f, 0.5f);
        fld.rotation(Window.hold(azDeg(s) + 180, 10, 0), 4);
        double[] o = {-s[0], -s[1], -s[2]};
        double[] po = trueSpot(o);
        swipeThrough(po, -40, 60, 380);
        swipeThrough(po, 0, 60, 420);
        swipeThrough(po, 40, 60, 380);
        v = a.verdictLine.getText().toString();
        say("  " + v);
        double oh = number(v, "They meet ([0-9.]+)° above the horizon");
        check("\"They meet 3.0° above the horizon in the " + DayGuide.way(azDeg(o)) + ": exactly opposite the Sun, which is 3.0° down in the "
                + DayGuide.way(azDeg(s)) + ". The beams are parallel; ...\"", a.verdict != null && a.verdict.anti && a.verdict.found
                && Math.abs(oh + altDeg(s)) <= 0.3 && v.contains(" in the " + DayGuide.way(azDeg(o)) + ": exactly opposite the Sun, which is ")
                && v.contains("down in the " + DayGuide.way(azDeg(s)) + ". The beams are parallel; they only look as if they fan out, like a long straight road."), v);
        fld.waitFor(() -> {
            SkyHunt k = Hunt.load(app);
            return k.has("ray:anti") && k.has("ray:both") && k.badges.containsKey("parallel");
        }, 10_000);
        album = Hunt.load(app);
        check("caught: Anticrepuscular rays, Both ends (rays to the Sun minutes ago), and the Parallel Light badge", album.has("ray:anti")
                && album.has("ray:both") && album.badges.containsKey("parallel"), album.caught.keySet() + " " + album.badges.keySet());
        String antiNote = album.has("ray:anti") ? album.caught.get("ray:anti").note : null;
        check("its back: \"Opposite point found 0.0° off\"", antiNote != null && antiNote.matches("Opposite point found \\d+\\.\\d° off"),
                String.valueOf(antiNote));
        fld.waitFor(() -> a.cardsHead.getText().toString().equals("All five caught!"), 5000);
        check("all five caught", a.cardsHead.getText().toString().equals("All five caught!"), a.cardsHead.getText().toString());
        Window.screenOf(a, "6_opposite");

        // Snap
        int rows = FakeMediaStore.rows.size();
        Monkey.tap(a.snapBtn, 0.5f, 0.5f);
        fld.waitFor(() -> Rainbow.newRows(rows).size() == 1, 20_000);
        List<Long> fresh = Rainbow.newRows(rows);
        File jpg = fresh.size() == 1 ? Rainbow.fileOf(fresh.get(0)) : null;
        Bitmap b = jpg != null ? BitmapFactory.decodeFile(jpg.getPath()) : null;
        check("Snap: the picture with the rays, where they meet and the Sun's opposite marked, saved in Pictures/NightSky as Sunbeams_...",
                b != null && b.getWidth() == w && jpg.getName().contains("Sunbeams_") && near(b, po[0], po[1], 18, 0xFF69F0AE) > 20,
                jpg == null ? "nothing saved" : jpg.getName());
        if (b != null) Moon.save(b, "7_snap");
        ctrl.pause().stop().destroy();
    }

    /** The afternoon: the Sun 12° up in the Finder's own picture puts the compass right; rays to it found on the whole place. */
    void dayLock() throws Exception {
        say("== an afternoon: the Sun in the Finder's own picture");
        Day.clearFix();
        settle(placeWith(12, System.currentTimeMillis(), true));
        open(new Intent(app, SunbeamActivity.class));
        final double[] s = sunNow();
        double[] trueDev = Window.hold(azDeg(s) + 4, altDeg(s) + 3, 0);
        fld.rotation(trueDev, 4);
        check("before: no Sun lock", a.lockLine.getText().toString().startsWith("No Sun lock"), a.lockLine.getText().toString());
        int fw = 240, fh = 320;
        double f = (fh / 2.0) / Math.tan(Math.toRadians(a.fovLong / 2));
        final SkyWindow.View truth = new SkyWindow.View(fw, fh, f, SkyWindow.viewToEnu(trueDev));
        HaloFinder.Sky camSky = new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return truth.enuAt(x, y);
            }
        };
        DayTest.Scene sc = new DayTest.Scene();
        sc.sunAlt = altDeg(s);
        sc.sunAz = azDeg(s);
        for (int k = 0; k < 3; k++) {
            HaloCamera.Frame fr = new HaloCamera.Frame();
            fr.argb = DayTest.sky(camSky, fw, fh, sc, 70 + k);
            fr.w = fw;
            fr.h = fh;
            fr.realtimeNs = SystemClock.elapsedRealtimeNanos();
            a.onFrame(fr);
            fld.waitFor(() -> !Double.isNaN(CompassFix.get()), 3000);
            fld.rotation(trueDev, 2);
        }
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("the Sun lock from the Finder's picture: the compass's 9° put right, by the Sun", Math.abs(CompassFix.get() - COMPASS) < 1.5
                && "the Sun".equals(CompassFix.by()) && a.lockLine.getText().toString().startsWith("Sun lock: the compass was put right by the Sun"),
                String.format(Locale.US, "%+.1f° by %s: %s", CompassFix.get(), CompassFix.by(), a.lockLine.getText()));
        double[] p = trueSpot(s);
        swipeThrough(p, -30, 120, 420);
        swipeThrough(p, 10, 120, 460);
        swipeThrough(p, 150, 120, 420);
        String v = a.verdictLine.getText().toString();
        say("  " + v);
        check("rays to the Sun behind a cloud: found on the whole place, the Sun 12° up", a.verdict != null && a.verdict.locked && a.verdict.found
                && !a.verdict.anti && a.verdict.offDeg < 1 && v.contains("° up in the "), a.verdict == null ? v : String.format(Locale.US, "%.2f° off", a.verdict.offDeg));
        Window.screenOf(a, "8_daylock");
        ctrl.pause().stop().destroy();
        Day.clearFix();
    }

    // ------------------------------------------------------------------------------------------------
    // Good right now

    /** A sky for the chips: its forecast, the tool it should offer, and the Sun's height (and side: 1 west, -1 east) it's meant for. */
    static final class Sky {
        final String name;
        final GoodNow.Tool want;
        final double cloud, low, mid, high, precip, snow, sunAlt;
        final int side;

        Sky(String name, GoodNow.Tool want, double sunAlt, int side, double cloud, double low, double mid, double high, double precip, double snow) {
            this.name = name;
            this.want = want;
            this.sunAlt = sunAlt;
            this.side = side;
            this.cloud = cloud;
            this.low = low;
            this.mid = mid;
            this.high = high;
            this.precip = precip;
            this.snow = snow;
        }
    }

    void chips() throws Exception {
        say("== Good right now on the Day tab");
        Sky[] skies = {
                new Sky("a clear midday", GoodNow.Tool.EARTH, 27, 0, 0, 0, 0, 0, 0, 0),
                new Sky("a clear sunset", GoodNow.Tool.SUNSET, 3, 1, 0, 0, 0, 0, 0, 0),
                new Sky("just after a clear sunset", GoodNow.Tool.SHADOW, -3, 1, 0, 0, 0, 0, 0, 0),
                new Sky("a clear dawn", GoodNow.Tool.SHADOW, -3, -1, 0, 0, 0, 0, 0, 0),
                new Sky("thin high cloud", GoodNow.Tool.HALO, 20, 0, 60, 0, 0, 60, 0, 0),
                new Sky("snowing", GoodNow.Tool.SNOW, 15, 0, 100, 90, 80, 50, 0.4, 0.6),
                new Sky("sunny showers", GoodNow.Tool.RAINBOW, 20, 0, 55, 45, 10, 0, 0.6, 0),
                new Sky("broken cloud, the Sun just set", GoodNow.Tool.SUNBEAMS, -2, 1, 50, 40, 10, 0, 0, 0),
                new Sky("broken cloud, the Sun low", GoodNow.Tool.SUNBEAMS, 6, 1, 50, 40, 10, 0, 0, 0),
                new Sky("overcast", GoodNow.Tool.CLOUDS, 20, 0, 95, 90, 40, 0, 0, 0),
                new Sky("a clear morning, the Sun low", GoodNow.Tool.PLANES, 3, -1, 0, 0, 0, 0, 0, 0),
                new Sky("Venus in a clear daytime sky", GoodNow.Tool.VENUS, 20, 0, 0, 0, 0, 0, 0, 0),
                new Sky("the Moon in a clear daytime sky", GoodNow.Tool.MOON, 20, 0, 0, 0, 0, 0, 0, 0),
        };
        int opened = 0, taps = 0;
        boolean shot = false;
        for (Sky sky : skies) {
            long now = System.currentTimeMillis();
            double lon = lonFor(sky, now);
            if (Double.isNaN(lon)) {
                say("  (" + sky.name + ": nowhere at 39° N right now: skipped)");
                continue;
            }
            Locator.Place p = new Locator.Place();
            p.latDeg = 39.0;
            p.lonDeg = lon;
            p.altM = 120;
            p.accuracyM = 8;
            p.timeMs = now - 5 * 60_000L;
            p.source = "gps";
            settle(p);
            writeForecast(sky);
            ActivityController<DayActivity> dc = Robolectric.buildActivity(DayActivity.class).setup();
            final DayActivity d = dc.get();
            Day.layout(d);
            final GoodNowChips g = (GoodNowChips) Moon.field(d, "goodNow");
            fld.waitFor(() -> !g.picks.isEmpty(), 10_000);
            Day.layout(d);
            List<GoodNow.Pick> picks = new ArrayList<GoodNow.Pick>(g.picks);
            boolean has = false;
            for (GoodNow.Pick k : picks) has |= k.tool == sky.want;
            double alt = altDeg(sunNow());
            say(String.format(Locale.US, "  %s (39.0, %.0f; the Sun %.1f° up): %s · %s", sky.name, lon, alt, picks, g.why.getText()));
            boolean each = picks.size() >= 1 && picks.size() <= GoodNow.MAX && g.getVisibility() == View.VISIBLE && g.why.getText().toString().equals(picks.get(0).why);
            int ok = 0;
            StringBuilder bad = new StringBuilder();
            View content = d.findViewById(android.R.id.content);
            for (GoodNow.Pick k : picks) {
                View chip = content.findViewWithTag("day:now:" + k.tool.name().toLowerCase(Locale.US));
                if (!(chip instanceof Button) || !((Button) chip).getText().toString().equals(k.name) || !chip.isShown()) {
                    bad.append(k.name).append(" (no chip) ");
                    continue;
                }
                Monkey.tap(chip, 0.5f, 0.5f);
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
                Intent i = Shadows.shadowOf(d).getNextStartedActivity();
                taps++;
                if (opens(i, k.tool)) {
                    ok++;
                    opened++;
                } else {
                    bad.append(k.name).append(" -> ").append(i == null ? "nothing" : String.valueOf(i.getComponent())).append(' ');
                }
            }
            check(sky.name + ": " + want(sky.want) + " among the chips, each chip opening its tool", has && each && ok == picks.size(), bad.toString());
            if (!shot && sky.want == GoodNow.Tool.SUNBEAMS) {
                Day.whole(d, "9_day_chips");
                shot = true;
            }
            if (sky.want == GoodNow.Tool.EARTH) Day.whole(d, "10_day_midday_chips");
            dc.pause().stop().destroy();
        }
        check("chips tapped through the skies, every one opening its tool", opened == taps && taps >= 15, opened + " of " + taps);
    }

    /**
     * The longitude at 39° N where {@code sky} offers its tool now and for the next few minutes, with the Sun nearest the
     * height (and on the side) the sky is meant for; NaN: nowhere.
     */
    double lonFor(Sky sky, long now) throws Exception {
        QuestSky.Weather w = QuestSky.parse(forecastJson(sky, 39.0, 0));
        double best = Double.NaN, miss = Double.MAX_VALUE;
        for (int lon = -180; lon < 180; lon++) {
            boolean all = true;
            for (int dm = -2; dm <= 6 && all; dm += 2) {
                boolean has = false;
                for (GoodNow.Pick k : GoodNow.picks(39.0, lon, now + dm * 60_000L, w)) has |= k.tool == sky.want;
                all = has;
            }
            if (!all) continue;
            double[] s = Astro.sunEnu(now, 39.0 * Astro.DEG, lon * Astro.DEG);
            double alt = Astro.altitude(s) / Astro.DEG, az = Astro.azimuth(s) / Astro.DEG;
            double m = Math.abs(alt - sky.sunAlt) + (sky.side != 0 && (az > 180 ? 1 : -1) != sky.side ? 90 : 0);
            if (m < miss) {
                miss = m;
                best = lon;
            }
        }
        return best;
    }

    static String want(GoodNow.Tool t) {
        return t.name().charAt(0) + t.name().substring(1).toLowerCase(Locale.US);
    }

    /** Whether a chip's intent opens {@code t}'s screen (the Moon: the Sky tab finding it). */
    static boolean opens(Intent i, GoodNow.Tool t) {
        if (i == null || i.getComponent() == null) return false;
        String c = i.getComponent().getClassName();
        switch (t) {
            case SNOW:
                return c.equals(SnowActivity.class.getName());
            case RAINBOW:
                return c.equals(RainbowActivity.class.getName());
            case HALO:
                return c.equals(HaloActivity.class.getName());
            case SUNSET:
                return c.equals(SunsetActivity.class.getName());
            case SHADOW:
                return c.equals(ShadowActivity.class.getName());
            case EARTH:
                return c.equals(EarthActivity.class.getName());
            case SUNBEAMS:
                return c.equals(SunbeamActivity.class.getName());
            case VENUS:
                return c.equals(VenusActivity.class.getName());
            case MOON:
                return c.equals(Tabs.screen(Tabs.SKY).getName()) && "the Moon".equals(i.getStringExtra(SkyWindowActivity.EXTRA_FIND));
            case CLOUDS:
                return c.equals(CloudActivity.class.getName());
            case PLANES:
                return c.equals(PlaneActivity.class.getName());
            default:
                return false;
        }
    }

    void writeForecast(Sky sky) throws Exception {
        java.nio.file.Files.write(new File(app.getFilesDir(), "forecast.json").toPath(),
                forecastJson(sky, place.latDeg, place.lonDeg).getBytes(StandardCharsets.UTF_8));
    }

    /** Open-Meteo's answer for {@code sky}, every hour from a day ago to two days on (the place to 0.1°, as the app asks). */
    static String forecastJson(Sky sky, double lat, double lon) {
        long hour = (System.currentTimeMillis() / 3600_000L) * 3600L;
        int n = 72;
        StringBuilder t = new StringBuilder();
        for (int k = 0; k < n; k++) t.append(k > 0 ? "," : "").append(hour - 24 * 3600L + k * 3600L);
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "{\"latitude\":%.1f,\"longitude\":%.1f,\"hourly\":{\"time\":[%s]", lat, lon, t));
        boolean snowing = sky.snow > 0;
        Object[][] f = {{"cloud_cover", sky.cloud}, {"cloud_cover_low", sky.low}, {"cloud_cover_mid", sky.mid}, {"cloud_cover_high", sky.high},
                {"relative_humidity_2m", 70.0}, {"dew_point_2m", snowing ? -4.0 : 2.0}, {"temperature_2m", snowing ? -2.0 : 6.0}, {"wind_speed_10m", 3.0},
                {"visibility", snowing ? 3000.0 : 30000.0}, {"precipitation", sky.precip}, {"cape", 0.0}, {"snowfall", sky.snow},
                {"weather_code", snowing ? 73.0 : sky.precip > 0 ? 80.0 : sky.cloud > 85 ? 3.0 : sky.cloud > 20 ? 2.0 : 0.0}, {"surface_pressure", 1013.0},
                {"temperature_300hPa", -45.0}, {"temperature_250hPa", -52.0}};
        for (Object[] kv : f) {
            sb.append(",\"").append(kv[0]).append("\":[");
            for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(String.format(Locale.US, "%.1f", (Double) kv[1]));
            sb.append(']');
        }
        return sb.append("}}").toString();
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** The Finder opened as a person does, its live picture's surface there, the camera opened on it. */
    void open(Intent in) throws Exception {
        ctrl = Robolectric.buildActivity(SunbeamActivity.class, in).setup();
        a = ctrl.get();
        Shadows.shadowOf(a).setIsTaskRoot(false);
        Day.layout(a);
        Day.available((TextureView) Moon.field(a, "texture"));
        ctrl.pause().resume();
        Day.layout(a);
    }

    /** A place at 39° N where the Sun is {@code alt} degrees up now, in the west (afternoon) or the east. */
    static Locator.Place placeWith(double alt, long now, boolean west) {
        double bestLon = 0, best = 1e9;
        for (double lon = -180; lon < 180; lon += 0.25) {
            double[] s = Astro.sunEnu(now, 39 * Astro.DEG, lon * Astro.DEG);
            if ((Astro.azimuth(s) / Astro.DEG > 180) != west) continue;
            double d = Math.abs(Astro.altitude(s) / Astro.DEG - alt);
            if (d < best) {
                best = d;
                bestLon = lon;
            }
        }
        Locator.Place p = new Locator.Place();
        p.latDeg = 39.0;
        p.lonDeg = Math.round(bestLon * 10) / 10.0;
        p.altM = 120;
        p.accuracyM = 8;
        p.timeMs = now - 5 * 60_000L;
        p.source = "gps";
        return p;
    }

    void settle(Locator.Place p) {
        place = p;
        fld.place = p;
        new Prefs(app).savePlace(p);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(p.lonDeg / 15))));
    }

    double[] sunNow() {
        return Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
    }

    static double altDeg(double[] e) {
        return Astro.altitude(e) / Astro.DEG;
    }

    static double azDeg(double[] e) {
        return Astro.azimuth(e) / Astro.DEG;
    }

    /** Where a true direction is on the live picture: the compass's view of the sky, turned by the compass's 9°. */
    double[] trueSpot(double[] e) {
        return spot(Rot.mulVec(SkyWindowActivity.rz(COMPASS), e));
    }

    /** Where the compass alone puts a direction on the live picture. */
    double[] compassSpot(double[] e) {
        return spot(e);
    }

    double[] spot(double[] raw) {
        SkyWindow.View v = a.rawView(a.rays.getWidth(), a.rays.getHeight());
        double[] p = new double[2];
        if (v == null || !v.project(raw, p)) throw new AssertionError("not on the picture");
        return p;
    }

    /** A swipe along the line through {@code p} at {@code deg} from straight up, from {@code from} to {@code to} px out. */
    void swipeThrough(double[] p, double deg, double from, double to) {
        double dx = Math.sin(Math.toRadians(deg)), dy = -Math.cos(Math.toRadians(deg));
        swipe(p[0] + dx * from, p[1] + dy * from, p[0] + dx * to, p[1] + dy * to);
    }

    /** A finger along the live picture from (x0, y0) to (x1, y1) (its own pixels), sent to the page as the screen sends it. */
    void swipe(double x0, double y0, double x1, double y1) {
        View content = a.findViewById(android.R.id.content);
        int[] lr = new int[2], lc = new int[2];
        a.rays.getLocationInWindow(lr);
        content.getLocationInWindow(lc);
        double ox = lr[0] - lc[0], oy = lr[1] - lc[1];
        long down = SystemClock.uptimeMillis();
        send(content, down, down, MotionEvent.ACTION_DOWN, x0 + ox, y0 + oy);
        for (int k = 1; k <= 8; k++) {
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            send(content, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * k / 8.0 + ox, y0 + (y1 - y0) * k / 8.0 + oy);
        }
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
        send(content, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x1 + ox, y1 + oy);
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS);
    }

    static void send(View to, long down, long t, int action, double x, double y) {
        MotionEvent e = MotionEvent.obtain(down, t, action, (float) x, (float) y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        to.dispatchTouchEvent(e);
        e.recycle();
    }

    /** The rays' layer drawn by itself. */
    Bitmap overlay() {
        int w = a.rays.getWidth(), h = a.rays.getHeight();
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        a.rays.paint(new Canvas(b), w, h, false);
        return b;
    }

    /** Pixels within {@code r} of (x, y) close to {@code argb}. */
    static int near(Bitmap b, double x, double y, double r, int argb) {
        int n = 0;
        for (int yy = (int) Math.max(0, y - r); yy <= Math.min(b.getHeight() - 1, y + r); yy++) {
            for (int xx = (int) Math.max(0, x - r); xx <= Math.min(b.getWidth() - 1, x + r); xx++) {
                if (Math.hypot(xx - x, yy - y) > r) continue;
                int c = b.getPixel(xx, yy);
                if (Math.abs(((c >> 16) & 255) - ((argb >> 16) & 255)) < 40 && Math.abs(((c >> 8) & 255) - ((argb >> 8) & 255)) < 40
                        && Math.abs((c & 255) - (argb & 255)) < 40 && ((c >>> 24) > 200)) n++;
            }
        }
        return n;
    }

    /** The number a pattern's group holds in {@code s}, or NaN. */
    static double number(String s, String pattern) {
        Matcher m = Pattern.compile(pattern).matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : Double.NaN;
    }
}
