package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Clouds;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.PlaneFinder;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarLock;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSpots;
import com.brandon.nightsky.processing.TransitFinder;
import com.brandon.nightsky.sim.CloudTest;
import com.brandon.nightsky.sim.DayTest;
import com.brandon.nightsky.sim.MoonSim;
import com.brandon.nightsky.sim.PlaneTest;
import com.brandon.nightsky.sim.SunSim;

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
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;

import java.io.File;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The Day tab end to end (3.7), on a simulated Pixel 10 Pro XL on a sunny morning: the real screens and camera code,
 * with the phone's cameras, its rotation sensor (its compass a few degrees off, as a real one is) and the sky simulated
 * under them.
 * <p>
 * The hub: its cards, its tab, where its buttons go. The Sunshot: the camera stays shut until the rules are agreed to;
 * then the 5x finds the Sun through a simulated solar filter (spots and all: {@link SunSim}), meters and focuses it,
 * shoots 150 frames, and the stack's spots are counted, numbered as today's NOAA report numbers them, labelled, saved,
 * put in the diary and caught for Sky Hunt. The bare Sun: the same with no filter, and the camera stops by itself. The
 * Halo & Rainbow Hunter: a sky with a 22° halo and sundogs, the Sun lock putting the compass right, the halo caught.
 * Venus by day: a bright blue sky with Venus in it on the 5x; the arrow, the dot found where Venus should be, the card;
 * the camera shut when the phone points near the Sun. The Sky tab by day: the Sun in the main camera's frame locks the
 * compass ("☀ Sun lock"), and Venus's Spot takes the correction to the 5x. The screens are drawn to PNG.
 * <p>
 * 3.8: the Plane Spotter (three planes "heard" as the open ADS-B networks answer, flying on as the robot runs; the 5x
 * finds the airliner's speck on a blue sky with the compass 9° off, the plane puts the compass right, Snap saves it and
 * catches its cards, another plane is picked, the camera shuts toward the Sun), the Cloud Collector (altocumulus named
 * first of three and caught when picked, the overlay, the ten kinds, a deep blue sky caught by the cyanometer), the Day
 * tab's new cards, and the planes in the Sky tab. The forecast is a saved one (the high levels for the contrails too).
 * <p>
 * Usage: robo/run.sh Day
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeMoonCamera.class, FakeSkyCamera.class})
public class Day {
    /** The compass's error (degrees: it says the phone points this far anticlockwise of the truth). */
    static final double COMPASS = 9;
    static int failed;
    static File out;
    static Application app;
    ShadowSensorManager ssm;
    Sensor rv, game, grav;
    Locator.Place place;
    long now;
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
    public void day() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "day");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        ShadowApplication sa = Shadows.shadowOf(app);
        sa.grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));

        // a sunny morning: the Sun 30° up in the south-east, and Venus up in the daylight if it can be
        now = System.currentTimeMillis();
        double bestLon = 0, best = -1e9;
        for (double lon = -180; lon < 180; lon += 1) {
            double[] s = Astro.sunEnu(now, 39 * Astro.DEG, lon * Astro.DEG);
            double alt = Astro.altitude(s) / Astro.DEG, az = Astro.azimuth(s) / Astro.DEG;
            if (az > 180) continue;
            DayGuide.Venus v = DayGuide.venus(39, lon, now, TimeZone.getTimeZone("UTC"));
            double score = -Math.abs(alt - 30) + (v.findable ? 20 : 0) + Math.min(v.alt, 40) * 0.2;
            if (score > best) {
                best = score;
                bestLon = lon;
            }
        }
        place = new Locator.Place();
        place.latDeg = 39.0;
        place.lonDeg = bestLon;
        place.altM = 120;
        place.accuracyM = 8;
        place.timeMs = now - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(bestLon / 15))));
        SunGeo.View sv = SunGeo.view(now, place.latDeg, place.lonDeg);
        DayGuide.Venus v0 = DayGuide.venus(place.latDeg, place.lonDeg, now, TimeZone.getDefault());
        say(String.format(Locale.US, "place 39.0, %.0f: the Sun %.0f° up in the %s; Venus %.0f° up, %.0f° from the Sun, magnitude %.1f (%s)", bestLon,
                sv.alt, DayGuide.way(sv.az), v0.alt, v0.elong, v0.mag, v0.findable ? "findable" : "not findable by eye"));

        // the phone: main camera, ultrawide, the 5x; the rotation sensors and gravity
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

        // today's NOAA report, as if fetched a minute ago; no space station crossings of the Sun near here soon
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long valid = c.getTimeInMillis();
        app.getSharedPreferences(SolarReport.PREFS, Context.MODE_PRIVATE).edit().putString("text", DayTest.srsFor(now, valid))
                .putLong("at", System.currentTimeMillis() - 60_000L).commit();
        sunTransits(new ArrayList<TransitFinder.Transit>());
        // 3.8: a forecast as if fetched a minute ago (the cloud by height, and the airliners' levels for the contrails), and
        // the planes overhead as the open networks would answer
        forecastFixture();
        planeSetup();

        hub();
        sunshot(sv);
        bareSun(sv);
        halo();
        venus();
        planes();
        clouds();
        skyTab();

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the hub

    void hub() throws Exception {
        say("== the Day tab");
        ActivityController<DayActivity> ctrl = Robolectric.buildActivity(DayActivity.class).setup();
        final DayActivity d = ctrl.get();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        String all = texts(d.findViewById(android.R.id.content));
        check("its cards: today's Sun, the Sunshot, the Halo & Rainbow Hunter, Venus in daylight, the daytime Sky Hunt",
                all.contains("TODAY'S SUN") && all.contains("SUNSHOT") && all.contains("HALO & RAINBOW HUNTER") && all.contains("VENUS IN DAYLIGHT")
                        && all.contains("DAYTIME SKY HUNT"), "");
        check("3.8's cards: the Plane Spotter, the Cloud Collector, the Moon by day", all.contains("PLANE SPOTTER") && all.contains("CLOUD COLLECTOR")
                && all.contains("THE MOON BY DAY"), "");
        final TextView planeLine = (TextView) Moon.field(d, "planeLine");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return planeLine.getText().toString().contains("Delta 1234");
            }
        }, 10_000);
        String pl = planeLine.getText().toString(), ct = ((TextView) Moon.field(d, "contrailLine")).getText().toString();
        String cl = ((TextView) Moon.field(d, "cloudLine")).getText().toString(), ml = ((TextView) Moon.field(d, "moonLine")).getText().toString();
        say("  " + pl + "\n  " + ct + "\n  " + cl + "\n  " + ml);
        check("the nearest plane named, with its route, and how many are up", pl.contains("Delta 1234") && pl.contains("ATL to BOS") && pl.contains("3 planes"), pl);
        check("today's contrails from the forecast's high levels", ct.startsWith("Contrails today"), ct);
        check("the cloud card: the forecast's cloud by height, none collected yet", cl.contains("middle 70%") && cl.contains("None of the ten"), cl);
        check("the Moon by day in words", ml.length() > 20, ml);
        check("sunrise, sunset and the golden hours in words", all.contains("Sunrise") || all.contains("sunrise"), "");
        check("the tabs along the bottom, Day lit, four of them", d.tabs != null && Tabs.cell(d.tabs, Tabs.DAY) != null && Tabs.cell(d.tabs, Tabs.HUNT) != null, "");
        View path = d.findViewById(android.R.id.content).findViewWithTag("day:path");
        check("today's Sun's path drawn", path != null && path.getVisibility() == View.VISIBLE, "");
        Window.screenOf(d, "1_hub");
        whole(d, "1_hub_whole");
        String[][] goes = {{"day:sunshot", SunActivity.class.getName()}, {"day:halo", HaloActivity.class.getName()},
                {"day:venus5x", VenusActivity.class.getName()}, {"day:venusfind", SkyWindowActivity.class.getName()},
                {"day:hunt", SkyHuntActivity.class.getName()}, {"day:plane", PlaneActivity.class.getName()},
                {"day:planesky", SkyWindowActivity.class.getName()}, {"day:cloud", CloudActivity.class.getName()},
                {"day:moonfind", SkyWindowActivity.class.getName()},
                // the Rainbow Lab (3.10)
                {"day:rainbowlab", RainbowActivity.class.getName()},
                // the Plane Transit Hunter (3.11)
                {"day:planetransit", PlaneTransitActivity.class.getName()},
                // planets and stars by day (3.11)
                {"day:daystars5x", DayTargetActivity.class.getName()}};
        for (String[] g : goes) {
            View b = d.findViewById(android.R.id.content).findViewWithTag(g[0]);
            if (b == null) {
                check(g[0] + " is there", false, "");
                continue;
            }
            if (g[0].equals("day:moonfind") && b.getVisibility() != View.VISIBLE) {
                say("  (day:moonfind hidden: the Moon is down here now)");
                continue;
            }
            b.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            Intent i = Shadows.shadowOf(d).getNextStartedActivity();
            boolean ok = i != null && i.getComponent() != null && g[1].equals(i.getComponent().getClassName());
            if (ok && g[0].equals("day:venusfind")) ok = "Venus".equals(i.getStringExtra(SkyWindowActivity.EXTRA_FIND)) && "day".equals(i.getStringExtra(SkyWindowActivity.EXTRA_FROM));
            if (ok && g[0].equals("day:moonfind")) ok = "the Moon".equals(i.getStringExtra(SkyWindowActivity.EXTRA_FIND));
            check(g[0] + " opens " + g[1].substring(g[1].lastIndexOf('.') + 1), ok, i == null ? "nothing" : String.valueOf(i.getComponent()));
        }
        Tabs.cell(d.tabs, Tabs.SKY).performClick();
        Intent t = Shadows.shadowOf(d).getNextStartedActivity();
        check("the Sky tab from here", t != null && t.getComponent() != null && t.getComponent().getClassName().equals(SkyWindowActivity.class.getName()), "");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Sunshot

    void sunshot(SunGeo.View sv) throws Exception {
        say("== the Sunshot, through a solar filter");
        ActivityController<SunActivity> ctrl = Robolectric.buildActivity(SunActivity.class).setup();
        final SunActivity a = ctrl.get();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        TextureView tv = (TextureView) Moon.field(a, "texture");
        check("the rules first: the camera shut, its picture hidden", a.camera == null && a.safetyBox.getVisibility() == View.VISIBLE
                && a.cameraBox.getVisibility() == View.GONE && tv.getSurfaceTextureListener() == null, "");
        String rules = texts(a.safetyBox);
        check("the rules: never look at the Sun, the filter over the whole camera bar, kids with a grown-up", rules.contains("Never look at the Sun")
                && rules.contains("WHOLE camera bar") && rules.contains("grown-up"), "");
        Window.screenOf(a, "2_sunshot_rules");
        a.agree.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("agreed: the picture shows, the rules go", a.agreed && a.cameraBox.getVisibility() == View.VISIBLE && a.safetyBox.getVisibility() == View.GONE, "");
        TextureView.SurfaceTextureListener stl = tv.getSurfaceTextureListener();
        if (stl == null) throw new AssertionError("no surface listener");
        stl.onSurfaceTextureAvailable(null, 1080, 1440);
        final MoonCamera cam = a.camera;
        check("the 5x opened for the Sun", cam != null && cam.target == MoonCamera.SUN && cam.lens != null && "3".equals(cam.lens.openId), "");
        if (cam == null) throw new AssertionError("no camera");
        check("it starts at its shortest exposure (a missing filter shows at once)", cam.atShortest(), String.valueOf(cam.exposure));
        check("the Sun's size on it known: about 57 pixels a radius", Math.abs(cam.rExp - sv.radius * 3600 / cam.arcsecPerPx) < 1,
                String.format(Locale.US, "%.1f px", cam.rExp));
        // the phone held up, tilted a little
        float[] g = {(float) (9.8 * Math.sin(Math.toRadians(8))), (float) (9.8 * Math.cos(Math.toRadians(8))), 0f};
        ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(grav).setValues(g).setTimestamp(1).build());
        double upPa = cam.upPa();
        MoonSim sim = SunSim.make(sv, Double.isNaN(upPa) ? sv.q : upPa, cam.arcsecPerPx, 4, DayTest.SPOTS);
        sim.smoothBlur = true;
        final SimTele tele = new SimTele(cam, sim, 4);
        say(String.format(Locale.US, "  the simulated Sun: radius %.1f px; first exposure %s", sim.rPx, cam.exposure));
        final List<MoonCamera.Stage> seen = new ArrayList<MoonCamera.Stage>();
        int toReady = frames(tele, 700, new Until() {
            @Override
            public boolean done() {
                if (seen.isEmpty() || seen.get(seen.size() - 1) != cam.stage) {
                    seen.add(cam.stage);
                    say(String.format(Locale.US, "  frame %4d %-9s %s%s", tele.n, cam.stage, cam.exposure, cam.spot != null && cam.spot.ok
                            ? String.format(Locale.US, " · the Sun at %.0f,%.0f r %.0f level %.2f", cam.spot.x, cam.spot.y, cam.spot.r, cam.spot.level) : ""));
                }
                return cam.stage == MoonCamera.Stage.READY;
            }
        });
        check("found the Sun, metered and focused it: ready", toReady > 0 && cam.stage == MoonCamera.Stage.READY, seen + ", " + toReady + " frames");
        check("not stopped: the filtered Sun is in range at the shortest exposure", !cam.tooBright, "");
        frames(tele, 6, null);
        Window.screenOf(a, "3_sunshot_ready");
        check("Shoot the Sun on", a.shutter.isEnabled(), ((TextView) Moon.field(a, "status")).getText().toString());
        a.shutter.performClick();
        int burst = frames(tele, 400, new Until() {
            @Override
            public boolean done() {
                return cam.burst == null && cam.stage == MoonCamera.Stage.READY && Moon.field(a, "job") != null;
            }
        });
        check("150 frames taken", burst > 140 && burst < 175, burst + " frames");
        long t0 = System.currentTimeMillis();
        frames(tele, 20000, new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "job") == null;
            }
        });
        say(String.format(Locale.US, "  stacked in %.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        frames(tele, 30, null);
        MoonStack.Result r = a.result;
        SunSpots.Result sp = a.spots;
        check("the photo is made", r != null && r.r != null && a.resultBox.getVisibility() == View.VISIBLE, "");
        if (r == null || sp == null) throw new AssertionError("no Sunshot");
        say("  " + r.log);
        say("  " + sp.words());
        for (SunSpots.Group gr : sp.groups) {
            say(String.format(Locale.US, "   group at %.0f,%.0f: %d spots, %.1f Earths%s", gr.x, gr.y, gr.count(), gr.earths(),
                    gr.region == null ? "" : " = " + gr.region.label()));
        }
        check("its spots found and counted: three groups", sp.groups.size() == 3, sp.groups.size() + " groups, R = " + sp.count());
        check("today's NOAA regions put their numbers on them", sp.matched >= 2, sp.matched + " matched");
        String res = texts(a.resultBox);
        check("the headline: the sunspot number", res.contains("Sunspot number"), "");
        check("the groups named with NOAA's numbers in the story", res.contains("AR 4302") || res.contains("AR4302") || res.contains("4302"), "");
        Window.screenOf(a, "4_sunshot_photo");
        whole(a, "4_sunshot_whole");
        int saved = FakeMediaStore.rows.size();
        check("saved twice: plain and labelled", saved >= 2, saved + " saved");
        String diary = new Prefs(app).sunDiary();
        check("in the sunspot diary", diary != null && !diary.isEmpty() && diary.contains("4302"), diary == null ? "" : diary.length() + " chars");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("day:sunspots");
            }
        }, 10_000);
        SkyHunt h = Hunt.load(app);
        check("caught for Sky Hunt: the Sun and sunspots", h.caught.containsKey("day:sun") && h.caught.containsKey("day:sunspots"), h.caught.keySet().toString());
        ctrl.pause().stop().destroy();
        frames(tele, 0, null);
    }

    /** No filter: the camera stops by itself and the rules come back. */
    void bareSun(SunGeo.View sv) throws Exception {
        say("== the bare Sun");
        // the full rules the first three times (the Sunshot above was the first), then the short ones
        Prefs pr = new Prefs(app);
        while (pr.sunSafetyAgreed() < 3) pr.agreeSunSafety();
        ActivityController<SunActivity> ctrl = Robolectric.buildActivity(SunActivity.class).setup();
        final SunActivity a = ctrl.get();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        check("the short rules after the first times", texts(a.safetyBox).contains("Solar filter taped over"), "");
        a.agree.performClick();
        TextureView tv = (TextureView) Moon.field(a, "texture");
        tv.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        final MoonCamera cam = a.camera;
        if (cam == null) throw new AssertionError("no camera");
        MoonSim sim = SunSim.make(sv, sv.q, cam.arcsecPerPx, 4, null);
        // the Sun a hundred thousand times brighter than through the filter
        SimTele tele = new SimTele(cam, sim, 4e5);
        int n = 0;
        for (; n < 30 && !cam.tooBright; n++) {
            if (!tele.frame()) break;
            ShadowLooper.idleMainLooper(33, TimeUnit.MILLISECONDS);
            tele.barrier();
        }
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("stopped within a few frames", cam.tooBright && n <= MoonCamera.BARE_FRAMES + 4, n + " frames");
        check("the camera closed, its picture hidden, the warning and the rules again", a.camera == null && cam.closed && !a.agreed
                && a.cameraBox.getVisibility() == View.GONE && a.warnBox.getVisibility() == View.VISIBLE && a.safetyBox.getVisibility() == View.VISIBLE, "");
        check("it says why", texts(a.warnBox).contains("without a filter"), texts(a.warnBox));
        Window.screenOf(a, "5_bare_sun_stopped");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Halo & Rainbow Hunter

    void halo() throws Exception {
        say("== the Halo & Rainbow Hunter");
        clearFix();
        ActivityController<HaloActivity> ctrl = Robolectric.buildActivity(HaloActivity.class).setup();
        final HaloActivity a = ctrl.get();
        layout(a);
        double[] sun = Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double sunAlt = Astro.altitude(sun) / Astro.DEG, sunAz = Astro.azimuth(sun) / Astro.DEG;
        // the phone held up toward the Sun, a little to its right and above it
        double[] trueDev = Window.hold(sunAz + 6, sunAlt + 6, 0);
        rotation(trueDev, 6);
        check("the phone's pose read", a.viewToEnu != null, "");
        DayTest.Scene sc = new DayTest.Scene();
        sc.halo = sc.dogs = true;
        sc.sunAlt = sunAlt;
        sc.sunAz = sunAz;
        int w = 240, h = 320;
        double f = (h / 2.0) / Math.tan(Math.toRadians(a.fovLong / 2));
        final SkyWindow.View truth = new SkyWindow.View(w, h, f, SkyWindow.viewToEnu(trueDev));
        HaloFinder.Sky cam = new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return truth.enuAt(x, y);
            }
        };
        for (int k = 0; k < 4; k++) {
            HaloCamera.Frame fr = new HaloCamera.Frame();
            fr.argb = DayTest.sky(cam, w, h, sc, 40 + k);
            fr.w = w;
            fr.h = h;
            fr.realtimeNs = SystemClock.elapsedRealtimeNanos();
            a.onFrame(fr);
            waitFor(new Until() {
                @Override
                public boolean done() {
                    return a.report != null;
                }
            }, 5000);
            rotation(trueDev, 4);
            ShadowLooper.idleMainLooper(450, TimeUnit.MILLISECONDS);
        }
        waitFor(new Until() {
            @Override
            public boolean done() {
                // (3.11) both catches: each is kept by its own thread, and the sundog's can come a frame after the halo's
                SkyHunt k = Hunt.load(app);
                return k.caught.containsKey("day:halo22") && k.caught.containsKey("day:sundog");
            }
        }, 10_000);
        double heading = StarLock.headingOf(a.fix);
        check("the Sun lock: the compass's 9° put right", a.locked && Math.abs(heading - COMPASS) < 1.5, String.format(Locale.US, "%+.1f°", heading));
        check("the 22° halo and a sundog seen", a.report != null && a.report.get("halo22").seen && (a.report.get("sundog-left").seen
                || a.report.get("sundog-right").seen), a.report == null ? "" : a.report.seenIds().toString());
        SkyHunt hh = Hunt.load(app);
        check("caught for Sky Hunt: the halo and a sundog", hh.caught.containsKey("day:halo22") && hh.caught.containsKey("day:sundog"), hh.caught.keySet().toString());
        check("the compass's error kept for Venus", Math.abs(CompassFix.get() - COMPASS) < 1.5 && "the Sun".equals(CompassFix.by()),
                String.format(Locale.US, "%+.1f° by %s", CompassFix.get(), CompassFix.by()));
        Window.screenOf(a, "6_halo");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // Venus by day

    void venus() throws Exception {
        say("== Venus by day on the 5x");
        DayGuide.Venus v = DayGuide.venus(place.latDeg, place.lonDeg, System.currentTimeMillis(), TimeZone.getDefault());
        if (v.alt < 10 || v.sunAlt < 0) {
            say(String.format(Locale.US, "  (skipped: Venus %.0f° up, the Sun %.0f° up here now)", v.alt, v.sunAlt));
            return;
        }
        clearFix();
        ActivityController<VenusActivity> ctrl = Robolectric.buildActivity(VenusActivity.class).setup();
        final VenusActivity a = ctrl.get();
        layout(a);
        // the phone held toward Venus, a couple of degrees off; the compass 9° off and nothing has put it right
        double vAz = Astro.azimuth(v.enu) / Astro.DEG, vAlt = Astro.altitude(v.enu) / Astro.DEG;
        double[] trueDev = Window.hold(vAz + 2.5, vAlt - 1.5, 0);
        rotation(trueDev, 6);
        a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        final MoonCamera cam = a.camera;
        check("the 5x opened for Venus", cam != null && cam.target == MoonCamera.VENUS, "");
        if (cam == null) throw new AssertionError("no camera");
        final DaySky sky = new DaySky(cam, trueDev, v.enu, 3.0);
        String words = a.arrowWords();
        say("  " + words + " · " + a.lockLine.getText());
        final boolean[] wasFound = {false};
        int n = daySkyFrames(sky, a, 320, new Until() {
            @Override
            public boolean done() {
                if (a.found) wasFound[0] = true;
                return a.found && a.live != null && a.live.stage == MoonCamera.Stage.READY;
            }
        });
        String status = a.status.getText().toString();
        say(String.format(Locale.US, "  %d frames: %s · %s", n, cam.stage, status));
        check("Venus found in the blue sky, where it should be", wasFound[0] && !a.elsewhere, status);
        check("ready: it says so", status.startsWith("There it is"), status);
        check("the compass's error, as Venus shows it, kept: about 9°", Math.abs(CompassFix.get() - COMPASS) < 2 && "Venus".equals(CompassFix.by()),
                String.format(Locale.US, "%+.1f° by %s", CompassFix.get(), CompassFix.by()));
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("day:venus");
            }
        }, 10_000);
        check("caught for Sky Hunt: Venus in daylight", Hunt.load(app).caught.containsKey("day:venus"), "");
        Window.screenOf(a, "7_venus_found");
        a.snap.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return new Prefs(app).lastResultUri() != null && new Prefs(app).lastResultUri().length() > 0;
            }
        }, 10_000);
        // toward the Sun: the camera shuts
        double[] sun = v.sun;
        rotation(Window.hold(Astro.azimuth(sun) / Astro.DEG + 8, Astro.altitude(sun) / Astro.DEG + 4, 0), 4);
        check("pointed near the Sun: the camera shut", a.sunShut && a.camera == null, a.status.getText().toString());
        Window.screenOf(a, "8_venus_sun_near");
        rotation(trueDev, 4);
        ShadowLooper.idleMainLooper(1600, TimeUnit.MILLISECONDS);
        rotation(trueDev, 4);
        // (on the phone the picture's surface is still there, so it opens at once; here it's handed over again)
        if (!a.sunShut && a.camera == null && a.texture.getSurfaceTextureListener() != null) {
            a.texture.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        }
        check("turned away: it opens again", !a.sunShut && a.camera != null, a.status.getText().toString());
        ctrl.pause().stop().destroy();
    }

    /**
     * The 5x's frames of a bright blue sky (whole 12-megapixel RAW frames), Venus in it where the phone truly points,
     * at the exposure the camera asked for {@link SimTele#DEPTH} frames before.
     */
    static final class DaySky {
        static final int W = SimTele.W, H = SimTele.H, BLACK = 64, NOISE = 1 << 20;
        final MoonCamera cam;
        final double[] camToEnu, venus;
        final double flux;
        final short[] frame = new short[W * H];
        final float[] pattern = new float[W * H];
        /** Unit Gaussian noise, read from a random place for each row. */
        final float[] noise = new float[NOISE + W];
        final List<double[]> asked = new ArrayList<double[]>();
        final Random rnd = new Random(5);
        double vx, vy;
        int n;

        /** {@code flux}: Venus's light in pixels' worth of the sky (2.6: a hazy sky, 4: a deep blue one). */
        DaySky(MoonCamera cam, double[] trueDev, double[] venus, double flux) {
            this.cam = cam;
            this.venus = venus;
            this.flux = flux;
            camToEnu = SkyWindow.cameraToEnu(trueDev, 90);
            double f = SimTele.FOCAL_MM / (SimTele.PITCH_UM / 1000);
            double[] c = new double[3];
            Rot.apply(Rot.transpose(camToEnu), venus[0], venus[1], venus[2], c);
            vx = W / 2.0 + f * c[0] / c[2];
            vy = H / 2.0 + f * c[1] / c[2];
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    double rx = (x - W / 2.0) / (W / 2.0), ry = (y - H / 2.0) / (W / 2.0);
                    pattern[y * W + x] = (float) ((1 - 0.3 * (rx * rx + ry * ry) / 1.56) * (1 + 0.2 * x / W));
                }
            }
            for (int k = 0; k < noise.length; k++) noise[k] = (float) rnd.nextGaussian();
            asked.add(new double[]{cam.exposure.ns, cam.exposure.iso, cam.focus});
        }

        boolean frame() throws InterruptedException {
            if (cam.closed || cam.h == null) return false;
            double[] s = asked.get(Math.max(0, asked.size() - 1 - SimTele.DEPTH));
            final double ns = s[0], iso = s[1];
            // the sky: 0.3 of the range at 1/1000 s and ISO 50
            double sky = 0.3 * 959 * (ns / 1e6) * (iso / 50);
            double sig = 1.1;
            double peak = flux * sky / (2 * Math.PI * sig * sig);
            // shot noise on every pixel, as a sensor's at its lowest gain (3 electrons a count): its spread is sqrt(level / 3),
            // with sqrt(pattern) taken as (1 + pattern) / 2 (within 1.5% over the pattern's 0.7 to 1.2)
            float sd = (float) Math.sqrt(Math.max(1, sky) / 3.0), sk = (float) sky;
            for (int y = 0; y < H; y++) {
                int row = y * W, at = rnd.nextInt(NOISE);
                for (int x = 0; x < W; x++) {
                    float p = pattern[row + x];
                    int v = Math.round(BLACK + sk * p + sd * 0.5f * (1 + p) * noise[at + x]);
                    frame[row + x] = (short) (v < 0 ? 0 : v > 1023 ? 1023 : v);
                }
            }
            int x0 = (int) vx - 40, y0 = (int) vy - 40;
            for (int y = Math.max(0, y0); y < Math.min(H, y0 + 80); y++) {
                for (int x = Math.max(0, x0); x < Math.min(W, x0 + 80); x++) {
                    double d2 = (x - vx) * (x - vx) + (y - vy) * (y - vy);
                    double v = sky * pattern[y * W + x] + peak * Math.exp(-d2 / (2 * sig * sig));
                    v += rnd.nextGaussian() * Math.sqrt(Math.max(1, v) / 3.0);
                    frame[y * W + x] = (short) Math.max(0, Math.min(1023, Math.round(BLACK + v)));
                }
            }
            final long tNs = SystemClock.elapsedRealtimeNanos();
            cam.results.put(tNs, new long[]{(long) ns, (long) iso, Float.floatToIntBits(cam.focus), CaptureResult.LENS_STATE_STATIONARY});
            final CountDownLatch done = new CountDownLatch(1);
            boolean posted = cam.h.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        cam.frame(ShortBuffer.wrap(frame), W, W, H, tNs);
                    } finally {
                        asked.add(new double[]{cam.exposure.ns, cam.exposure.iso, cam.focus});
                        done.countDown();
                    }
                }
            });
            if (!posted) return false;
            if (!done.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("the camera took a minute over a frame");
            n++;
            return true;
        }
    }

    int daySkyFrames(DaySky sky, VenusActivity a, int max, Until until) throws Exception {
        for (int k = 1; k <= max; k++) {
            if (a.camera == null || !sky.frame()) return -1;
            ShadowLooper.idleMainLooper(33, TimeUnit.MILLISECONDS);
            if (k % 30 == 0) say(String.format(Locale.US, "  frame %3d %-9s %s%s", k, sky.cam.stage, sky.cam.exposure, sky.cam.spot != null && sky.cam.spot.ok
                    ? String.format(Locale.US, " · a light at %.0f,%.0f (Venus drawn at %.0f,%.0f)", sky.cam.spot.x, sky.cam.spot.y, sky.vx, sky.vy) : ""));
            if (until != null && until.done()) return k;
        }
        return -1;
    }

    // ------------------------------------------------------------------------------------------------
    // the Plane Spotter (3.8)

    /** The planes flying near here, each as it was at {@link #planesT0}; they fly on, straight and level, as the robot runs. */
    final List<Planes.Plane> fleet = new ArrayList<Planes.Plane>();
    long planesT0;

    /** adsb.lol's routes for two of them, as its route service answers. */
    static final String ROUTES = "[{\"callsign\":\"DAL1234\",\"number\":\"1234\",\"airline_code\":\"DAL\",\"airport_codes\":\"KATL-KBOS\","
            + "\"_airport_codes_iata\":\"ATL-BOS\",\"_airports\":[{\"name\":\"Hartsfield-Jackson Atlanta International Airport\",\"iata\":\"ATL\","
            + "\"icao\":\"KATL\",\"location\":\"Atlanta\",\"lat\":33.6367,\"lon\":-84.4281},{\"name\":\"General Edward Lawrence Logan International "
            + "Airport\",\"iata\":\"BOS\",\"icao\":\"KBOS\",\"location\":\"Boston\",\"lat\":42.3643,\"lon\":-71.0052}],\"plausible\":1},"
            + "{\"callsign\":\"UAL9\",\"_airport_codes_iata\":\"SFO-LHR\",\"_airports\":[{\"iata\":\"SFO\",\"location\":\"San Francisco\","
            + "\"lat\":37.6188,\"lon\":-122.375},{\"iata\":\"LHR\",\"location\":\"London\",\"lat\":51.47,\"lon\":-0.4543}],\"plausible\":1}]";

    /**
     * Three planes round the place, away from the Sun: an airliner 45° up (the nearest), a Dreamliner 22° up further off,
     * and a Cessna low over the horizon.
     */
    void planeSetup() {
        planesT0 = System.currentTimeMillis();
        double[] sun = Astro.sunEnu(planesT0, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double sunAz = Astro.azimuth(sun) / Astro.DEG;
        fleet.clear();
        fleet.add(plane("a1b2c3", "DAL1234", "N123DN", "A321", "A3", 36000, 452, sunAz + 160, 45, sunAz + 250));
        fleet.add(plane("a8f00d", "UAL9", "N29978", "B789", "A5", 38000, 480, sunAz + 120, 22, sunAz + 30));
        fleet.add(plane("a0c172", "N451RX", "N451RX", "C172", "A1", 3500, 105, sunAz + 200, 3, sunAz + 90));
        PlaneData.fakeRoutes = ROUTES;
        PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
    }

    /** A plane {@code altFt} up, seen {@code elDeg} up at azimuth {@code azDeg} from the place at {@link #planesT0}, flying along {@code trackDeg}. */
    Planes.Plane plane(String hex, String callsign, String reg, String type, String cat, double altFt, double gsKt, double azDeg, double elDeg,
                       double trackDeg) {
        Planes.Plane p = new Planes.Plane();
        p.hex = hex;
        p.callsign = callsign;
        p.reg = reg;
        p.type = type;
        p.category = cat;
        p.altBaroFt = altFt;
        p.altGeomFt = altFt + 400;
        p.gsKt = gsKt;
        p.trackDeg = ((trackDeg % 360) + 360) % 360;
        double h = p.altGeomFt * Planes.FT - place.altM, d = h / Math.tan(Math.toRadians(elDeg)), az = Math.toRadians(azDeg);
        p.lat = place.latDeg + Math.toDegrees(d * Math.cos(az) / 6371000);
        p.lon = place.lonDeg + Math.toDegrees(d * Math.sin(az) / (6371000 * Math.cos(Math.toRadians(place.latDeg))));
        p.atMs = planesT0;
        return p;
    }

    /** Where a plane of the fleet is at {@code ms}: flown on along its track from where it was (the app's own sum, uncapped). */
    static Planes.Plane flown(Planes.Plane p0, long ms) {
        Planes.Plane p = new Planes.Plane();
        p.hex = p0.hex;
        p.callsign = p0.callsign;
        p.reg = p0.reg;
        p.type = p0.type;
        p.category = p0.category;
        p.altBaroFt = p0.altBaroFt;
        p.altGeomFt = p0.altGeomFt;
        p.gsKt = p0.gsKt;
        p.trackDeg = p0.trackDeg;
        double d = p0.gsKt * Planes.KT * (ms - p0.atMs) / 1000.0, t = Math.toRadians(p0.trackDeg);
        p.lat = p0.lat + Math.toDegrees(d * Math.cos(t) / 6371000);
        p.lon = p0.lon + Math.toDegrees(d * Math.sin(t) / (6371000 * Math.cos(Math.toRadians(p0.lat))));
        p.atMs = ms;
        return p;
    }

    /** The fleet as adsb.fi would answer at {@code ms} (readsb's JSON), each position just heard. */
    String planesJson(long ms) {
        StringBuilder sb = new StringBuilder("{\"ac\":[");
        for (int k = 0; k < fleet.size(); k++) {
            Planes.Plane p = flown(fleet.get(k), ms);
            if (k > 0) sb.append(',');
            sb.append(String.format(Locale.US, "{\"hex\":\"%s\",\"type\":\"adsb_icao\",\"flight\":\"%-8s\",\"r\":\"%s\",\"t\":\"%s\",\"alt_baro\":%.0f,"
                            + "\"alt_geom\":%.0f,\"gs\":%.1f,\"track\":%.1f,\"baro_rate\":0,\"category\":\"%s\",\"lat\":%.6f,\"lon\":%.6f,\"seen_pos\":0.0,"
                            + "\"seen\":0.0}", p.hex, p.callsign, p.reg, p.type, p.altBaroFt, p.altGeomFt, p.gsKt, p.trackDeg, p.category, p.lat, p.lon));
        }
        return sb.append("],\"msg\":\"No error\",\"now\":").append(ms).append(",\"total\":").append(fleet.size()).append('}').toString();
    }

    void planes() throws Exception {
        say("== the Plane Spotter on the 5x");
        clearFix();
        PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
        ActivityController<PlaneActivity> ctrl = Robolectric.buildActivity(PlaneActivity.class).setup();
        final PlaneActivity a = ctrl.get();
        layout(a);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.target() != null;
            }
        }, 10_000);
        SkyWindow.Item t = a.target();
        check("the planes heard and placed, the nearest well up chosen", t != null && "a1b2c3".equals(t.hex), t == null ? "none" : t.name);
        if (t == null) throw new AssertionError("no plane to look for");
        String where = a.whereLine.getText().toString(), trail = a.contrailLine.getText().toString();
        say("  " + where + "\n  " + trail);
        check("named: who, what, how high, from where to where", where.startsWith("Delta 1234") && where.contains("A321") && where.contains("36,000 ft")
                && where.contains("ATL to BOS"), where);
        check("its contrail, by the forecast's high levels", a.contrailLine.getVisibility() == View.VISIBLE && !trail.isEmpty(), trail);
        // the phone held up the way the arrow says, the plane a little left of the middle, following it as it flies; the
        // compass 9° off and nothing has put it right yet
        final Random rnd = new Random(38);
        final int w = PlaneTest.W, h = PlaneTest.H;
        double fp = (h / 2.0) / Math.tan(Math.toRadians(a.fovLong / 2)), pxPerDeg = fp * Math.tan(Math.toRadians(1));
        double drawnX = Double.NaN, drawnY = Double.NaN, len = 0;
        double[] trueDev = null;
        int n = 0;
        String firstWords = "";
        for (; n < 40 && !a.found; n++) {
            long ms = System.currentTimeMillis();
            double[] look = Planes.look(flown(fleet.get(0), ms), place.latDeg, place.lonDeg, place.altM, ms);
            double[] look2 = Planes.look(flown(fleet.get(0), ms + 1000), place.latDeg, place.lonDeg, place.altM, ms + 1000);
            if (look == null || look2 == null) throw new AssertionError("the airliner is out of sight");
            double[] e = {look[0], look[1], look[2]};
            trueDev = Window.hold(Astro.azimuth(e) / Astro.DEG + 2.5, Astro.altitude(e) / Astro.DEG - 1, 0);
            PlaneData.fakePlanes = planesJson(ms);
            rotation(trueDev, 2);
            if (n == 0) firstWords = a.arrowWords();
            SkyWindow.View truth = new SkyWindow.View(w, h, fp, SkyWindow.viewToEnu(trueDev));
            double[] q = new double[2], q2 = new double[2];
            int[] px = PlaneTest.sky(rnd, false);
            if (truth.project(e, q)) {
                double ang = truth.project(new double[]{look2[0], look2[1], look2[2]}, q2) ? Math.toDegrees(Math.atan2(q2[1] - q[1], q2[0] - q[0])) : 0;
                // an A321 is 44.5 m long
                len = Math.max(3, Math.toDegrees(44.5 / look[3]) * pxPerDeg);
                PlaneTest.plane(px, q[0], q[1], len, ang, 0xFFF0F0F0);
                drawnX = q[0];
                drawnY = q[1];
            }
            HaloCamera.Frame fr = new HaloCamera.Frame();
            fr.argb = px;
            fr.w = w;
            fr.h = h;
            fr.realtimeNs = SystemClock.elapsedRealtimeNanos();
            a.last = null;
            a.onFrame(fr);
            waitFor(new Until() {
                @Override
                public boolean done() {
                    return a.last != null;
                }
            }, 10_000);
            Thread.sleep(10);
            ShadowLooper.idleMainLooper(250, TimeUnit.MILLISECONDS);
            PlaneFinder.Result r = a.last;
            if (n % 3 == 0 || a.found) {
                say(String.format(Locale.US, "  frame %2d: drawn at %.0f,%.0f (%.1f px long); %s · %s", n, drawnX, drawnY, len,
                        r != null && r.ok ? String.format(Locale.US, "a speck at %.0f,%.0f, %d px", r.x, r.y, r.area) : "nothing", a.status.getText()));
            }
        }
        say("  first: " + firstWords + " · " + a.lockLine.getText());
        String status = a.status.getText().toString();
        PlaneFinder.Result r = a.last;
        check("found: the speck held where the plane should be, three checks running", a.found && status.startsWith("There it is: Delta 1234"), n + " frames: " + status);
        check("the speck is the plane drawn", r != null && r.ok && Math.hypot(r.x - drawnX, r.y - drawnY) < 3,
                r == null ? "" : String.format(Locale.US, "%.1f px off", Math.hypot(r.x - drawnX, r.y - drawnY)));
        check("the plane put the compass right: 9°", Math.abs(CompassFix.get() - COMPASS) < 1.5 && CompassFix.by().startsWith("a plane"),
                String.format(Locale.US, "%+.1f° by %s", CompassFix.get(), CompassFix.by()));
        check("and says so", a.lockLine.getText().toString().contains("set by a plane"), a.lockLine.getText().toString());
        check("its close-up shown", a.closeUp.getVisibility() == View.VISIBLE, "");
        Window.screenOf(a, "10_plane_found");
        // Snap (the camera's own picture stood in for by a blank one: the robot phone has no preview)
        int saved0 = FakeMediaStore.rows.size();
        Object st = available(a.texture);
        try {
            a.snap();
            waitFor(new Until() {
                @Override
                public boolean done() {
                    return Hunt.load(app).caught.containsKey("plane:airliner");
                }
            }, 10_000);
        } finally {
            unavailable(a.texture, st);
        }
        SkyHunt hp = Hunt.load(app);
        check("Snap saves it", FakeMediaStore.rows.size() > saved0, (FakeMediaStore.rows.size() - saved0) + " saved");
        check("and catches its card: an airliner", hp.caught.containsKey("plane:airliner"), hp.caught.keySet().toString());
        // another plane: the list, a tap, the arrow to it
        a.another.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        View pick = a.list.findViewWithTag("plane:pick:a8f00d");
        check("Another plane lists them", a.list.getVisibility() == View.VISIBLE && pick != null && a.list.getChildCount() == 3, a.list.getChildCount() + " in the list");
        if (pick != null) {
            pick.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            String aw = a.arrowWords();
            check("a tap: that one looked for, the arrow to it", "a8f00d".equals(a.hex) && !a.found && aw.startsWith("United 9"), aw);
        }
        // toward the Sun: the camera shuts
        double[] sun = Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        rotation(Window.hold(Astro.azimuth(sun) / Astro.DEG + 8, Astro.altitude(sun) / Astro.DEG + 4, 0), 4);
        check("pointed near the Sun: the camera shut", a.sunShut && a.status.getText().toString().startsWith("That's toward the Sun"), a.status.getText().toString());
        if (trueDev != null) {
            rotation(trueDev, 4);
            ShadowLooper.idleMainLooper(1600, TimeUnit.MILLISECONDS);
            rotation(trueDev, 4);
        }
        check("turned away: it opens again", !a.sunShut, a.status.getText().toString());
        ctrl.pause().stop().destroy();
    }

    /** A TextureView made to say its picture is there (a SurfaceTexture never set up: only checked for null); the old one back with {@link #unavailable}. */
    static Object available(TextureView tv) throws Exception {
        java.lang.reflect.Field f = TextureView.class.getDeclaredField("mSurface");
        f.setAccessible(true);
        Object old = f.get(tv);
        java.lang.reflect.Field u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        u.setAccessible(true);
        Object unsafe = u.get(null);
        f.set(tv, unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, android.graphics.SurfaceTexture.class));
        return old;
    }

    static void unavailable(TextureView tv, Object old) throws Exception {
        java.lang.reflect.Field f = TextureView.class.getDeclaredField("mSurface");
        f.setAccessible(true);
        f.set(tv, old);
    }

    // ------------------------------------------------------------------------------------------------
    // the Cloud Collector (3.8)

    void clouds() throws Exception {
        say("== the Cloud Collector");
        clearFix();
        ActivityController<CloudActivity> ctrl = Robolectric.buildActivity(CloudActivity.class).setup();
        final CloudActivity a = ctrl.get();
        layout(a);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.weather != null && a.forecastLine.getText().length() > 0;
            }
        }, 10_000);
        String fc = a.forecastLine.getText().toString();
        check("the forecast's cloud by height for here now", a.weather != null && fc.contains("middle 70%"), fc);
        // the main camera as the simulated skies' (68° tall), held up 60° away from the Sun
        a.fovLong = 2 * Math.toDegrees(Math.atan(CloudTest.H / 2.0 / CloudTest.F));
        double[] sun = Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double[] trueDev = Window.hold(Astro.azimuth(sun) / Astro.DEG + 180, 60, 0);
        rotation(trueDev, 6);
        SkyWindow.View truth = new SkyWindow.View(CloudTest.W, CloudTest.H, CloudTest.F, SkyWindow.viewToEnu(trueDev));
        // altocumulus: rounded masses 4.6° apart (the Atlas's 1° to 5° across)
        for (int k = 0; k < 4; k++) cloudFrame(a, CloudTest.draw(truth, 0.9, CloudTest.elements(4.6, 0.38, 0.78, 0.8, 15), false, 0, 60 + k), trueDev);
        String guesses = texts(a.guessBox);
        say("  " + a.status.getText() + " · " + a.coverLine.getText() + " · offered " + a.offered);
        check("altocumulus named first of three", a.offered.size() == 3 && "ac".equals(a.offered.get(0)) && guesses.contains("1. Altocumulus"),
                a.offered.toString());
        check("with its reasons and the cloud's cover", guesses.contains("•") && a.coverLine.getText().length() > 0, a.coverLine.getText().toString());
        Window.screenOf(a, "11_cloud_altocumulus");
        View pick = a.guessBox.findViewWithTag("cloud:pick:ac");
        check("It's altocumulus! is there", pick != null, "");
        if (pick != null) {
            pick.performClick();
            waitFor(new Until() {
                @Override
                public boolean done() {
                    return Hunt.load(app).caught.containsKey(Clouds.byId("ac").card());
                }
            }, 10_000);
        }
        check("picked: caught for Sky Hunt", Hunt.load(app).caught.containsKey("cloud:ac"), Hunt.load(app).caught.keySet().toString());
        a.maskChip.performClick();
        a.allChip.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        String all = texts(a.allBox).toUpperCase(Locale.US);
        check("the overlay on, and the ten kinds listed", a.showMask && a.allBox.getVisibility() == View.VISIBLE && a.allBox.getChildCount() == 10
                && all.contains("CUMULONIMBUS") && all.contains("CIRROCUMULUS") && all.contains("NIMBOSTRATUS"), a.allBox.getChildCount() + " kinds");
        a.allChip.performClick();
        // a deep blue sky: the cyanometer, and its card after three checks running
        for (int k = 0; k <= CloudActivity.BLUE_RUN; k++) cloudFrame(a, CloudTest.draw(truth, 1.0, null, false, 0, 70 + k), trueDev);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("sky:blue");
            }
        }, 10_000);
        String cyan = a.cyanLine.getText().toString();
        say("  " + cyan + " · " + a.guessHead.getText());
        check("how blue: a deep blue on de Saussure's cyanometer", a.look != null && a.look.cyan >= CloudActivity.BLUE_DEGREE && cyan.contains("cyanometer"), cyan);
        check("caught: a deep blue sky", Hunt.load(app).caught.containsKey("sky:blue"), "");
        check("clear sky: no kinds offered", a.guessBox.getChildCount() == 0 && a.guessHead.getText().toString().startsWith("Not enough cloud"),
                a.guessHead.getText().toString());
        Window.screenOf(a, "12_cloud_blue");
        ctrl.pause().stop().destroy();
    }

    /** A frame of the main camera's picture for the Cloud Collector, the phone held at {@code trueDev}; back when it's measured. */
    void cloudFrame(final CloudActivity a, int[] px, double[] trueDev) throws Exception {
        rotation(trueDev, 2);
        HaloCamera.Frame fr = new HaloCamera.Frame();
        fr.argb = px;
        fr.w = CloudTest.W;
        fr.h = CloudTest.H;
        fr.realtimeNs = SystemClock.elapsedRealtimeNanos();
        final int before = a.checks;
        a.onFrame(fr);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.checks > before;
            }
        }, 30_000);
    }

    /** Open-Meteo's forecast as if fetched a minute ago: mid-level cloud, dry and settled, the airliners' levels cold and damp at 250 hPa. */
    void forecastFixture() throws Exception {
        long hour = (System.currentTimeMillis() / 3600_000L) * 3600L;
        int n = 72;
        StringBuilder t = new StringBuilder();
        for (int k = 0; k < n; k++) t.append(k > 0 ? "," : "").append(hour - 24 * 3600L + k * 3600L);
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "{\"latitude\":%.1f,\"longitude\":%.1f,\"hourly\":{\"time\":[%s]", place.latDeg,
                place.lonDeg, t));
        Object[][] f = {{"cloud_cover", 75.0}, {"cloud_cover_low", 0.0}, {"cloud_cover_mid", 70.0}, {"cloud_cover_high", 10.0},
                {"relative_humidity_2m", 50.0}, {"dew_point_2m", 2.0}, {"temperature_2m", 12.0}, {"wind_speed_10m", 3.0}, {"visibility", 30000.0},
                {"precipitation", 0.0}, {"cape", 0.0}, {"temperature_300hPa", -41.0}, {"relative_humidity_300hPa", 45.0},
                {"geopotential_height_300hPa", 9160.0}, {"temperature_250hPa", -51.0}, {"relative_humidity_250hPa", 95.0},
                {"geopotential_height_250hPa", 10380.0}, {"temperature_200hPa", -56.0}, {"relative_humidity_200hPa", 20.0},
                {"geopotential_height_200hPa", 11810.0}};
        for (Object[] kv : f) {
            sb.append(",\"").append(kv[0]).append("\":[");
            for (int k = 0; k < n; k++) sb.append(k > 0 ? "," : "").append(String.format(Locale.US, "%.1f", (Double) kv[1]));
            sb.append(']');
        }
        sb.append("}}");
        File file = new File(app.getFilesDir(), "forecast.json");
        java.nio.file.Files.write(file.toPath(), sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** No correction of the compass kept (CompassFix.set ignores NaN, so it's cleared by hand). */
    static void clearFix() throws Exception {
        java.lang.reflect.Field f = CompassFix.class.getDeclaredField("atMs");
        f.setAccessible(true);
        f.setLong(null, 0L);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab by day

    void skyTab() throws Exception {
        say("== the Sky tab by day: the Sun lock");
        clearFix();
        ActivityController<SkyWindowActivity> ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        final SkyWindowActivity a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null;
            }
        }, 30_000);
        TextureView tv = (TextureView) Moon.field(a, "texture");
        tv.getSurfaceTextureListener().onSurfaceTextureAvailable(null, 1080, 1440);
        final SkyCamera cam = a.camera;
        check("the main camera opened", cam != null, "");
        if (cam == null) throw new AssertionError("no camera");
        double[] sun = Astro.sunEnu(System.currentTimeMillis(), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double sunAlt = Astro.altitude(sun) / Astro.DEG, sunAz = Astro.azimuth(sun) / Astro.DEG;
        double[] trueDev = Window.hold(sunAz - 10, sunAlt + 8, 5);
        int frames = 0;
        for (; frames < 40 && (a.fix == null || !a.fix.sun); frames++) {
            skySensors(a, trueDev, 4);
            dayFrame(a, cam, trueDev);
        }
        Window.screenOf(a, "9_sky_tab_sun_lock");
        String pill = a.pill.getText().toString();
        say("  " + frames + " frames: " + pill);
        check("locked onto the Sun", a.fix != null && a.fix.sun, pill);
        check("the compass's 9° put right", a.fix != null && Math.abs(a.fix.headingDeg - COMPASS) < 1, a.fix == null ? "" : String.format(Locale.US, "%+.2f°", a.fix.headingDeg));
        check("it says so", pill.startsWith("☀ Sun lock"), pill);
        // Venus's card: Spot it with the 5x, the correction going with it
        SkyWindow.Item venus = null;
        for (SkyWindow.Item it : a.sky.items) if ("Venus".equals(it.name)) venus = it;
        check("Venus can be spotted with the 5x", venus != null && "venus".equals(venus.shoot), "");
        if (venus != null) {
            a.shoot(venus);
            Intent i = Shadows.shadowOf(a).getNextStartedActivity();
            check("Spot it opens Venus by day", i != null && i.getComponent() != null && i.getComponent().getClassName().equals(VenusActivity.class.getName()), "");
            check("with the compass's error, as the Sun showed it", Math.abs(CompassFix.get() - COMPASS) < 1.5 && "the Sun".equals(CompassFix.by()),
                    String.format(Locale.US, "%+.1f° by %s", CompassFix.get(), CompassFix.by()));
        }
        // the planes (3.8): placed every second, named, and Spot it hands one to the Plane Spotter
        PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
        waitFor(new Until() {
            @Override
            public boolean done() {
                for (SkyWindow.Item it : a.planes) if ("a1b2c3".equals(it.hex)) return true;
                return false;
            }
        }, 10_000);
        SkyWindow.Item dal = null;
        for (SkyWindow.Item it : a.planes) if ("a1b2c3".equals(it.hex)) dal = it;
        check("the planes overhead in the Sky tab, named", a.planes.size() == 3 && dal != null && "Delta 1234".equals(dal.name)
                && dal.kind == SkyWindow.Kind.PLANE, a.planes.size() + " planes");
        if (dal != null) {
            a.shoot(dal);
            Intent i = Shadows.shadowOf(a).getNextStartedActivity();
            check("Spot it opens the Plane Spotter on that plane", i != null && i.getComponent() != null
                    && i.getComponent().getClassName().equals(PlaneActivity.class.getName()) && "a1b2c3".equals(i.getStringExtra(PlaneActivity.EXTRA_HEX)), "");
        }
        ctrl.pause().stop().destroy();
    }

    /** Readings of a phone held at {@code trueDev} for the Sky tab: the gyro's (its own north 40° off) and the compass's (9° off). */
    void skySensors(SkyWindowActivity a, double[] trueDev, int n) {
        double decl = Locator.declination(a.place);
        double[] g = Rot.mul(SkyWindowActivity.rz(40), trueDev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(COMPASS), trueDev));
        for (int k = 0; k < n; k++) {
            long t = SystemClock.elapsedRealtimeNanos();
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(Window.quat(m)).setTimestamp(t).build());
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(game).setValues(Window.quat(g)).setTimestamp(t).build());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /** A daylight RAW frame for the Sky tab: the sky at the camera's exposure, the Sun burnt white where it truly is. */
    void dayFrame(SkyWindowActivity a, final SkyCamera cam, double[] trueDev) throws Exception {
        final int W = cam.raw.getWidth(), H = cam.raw.getHeight();
        long eNs = cam.reqNs;
        int iso = cam.reqIso;
        final long t0 = SystemClock.elapsedRealtimeNanos();
        double level = Math.min(959, 0.35 * 959 * (eNs / 1e6) * iso / 50.0);
        short[] raw = new short[W * H];
        java.util.Arrays.fill(raw, (short) (64 + level));
        long utc = System.currentTimeMillis();
        double[] sun = Astro.sunEnu(utc, place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double[] c = new double[3], p = new double[2];
        Rot.apply(Rot.transpose(SkyWindow.cameraToEnu(trueDev, cam.sensorOrientation)), sun[0], sun[1], sun[2], c);
        if (cam.model.project(c[0], c[1], c[2], p)) {
            // the disk and its glare burnt white, a ring of glare fading out round it
            for (int y = (int) p[1] - 140; y <= p[1] + 140; y++) {
                for (int x = (int) p[0] - 140; x <= p[0] + 140; x++) {
                    if (x < 0 || y < 0 || x >= W || y >= H) continue;
                    double r = Math.hypot(x - p[0], y - p[1]);
                    double v = r < 60 ? 2000 : level + 3000 * Math.exp(-(r - 60) / 12);
                    raw[y * W + x] = (short) Math.min(1023, Math.round(64 + Math.max(level, v)));
                }
            }
        }
        cam.results.put(t0, new long[]{eNs, iso, 0});
        final ShortBuffer sb = ShortBuffer.wrap(raw);
        final CountDownLatch done = new CountDownLatch(1);
        cam.h.post(new Runnable() {
            @Override
            public void run() {
                try {
                    cam.frame(sb, W, W, H, t0);
                } finally {
                    done.countDown();
                }
            }
        });
        done.await(20, TimeUnit.SECONDS);
        long end = System.currentTimeMillis() + 15_000;
        while ((cam.picBusy || cam.lockBusy) && System.currentTimeMillis() < end) Thread.sleep(10);
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS);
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

    /** The SUN-filtered 5x's frames: {@code max} at most, until {@code until}. */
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

    /** The screen measured and laid out as the phone would. */
    static void layout(android.app.Activity act) {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        View v = act.findViewById(android.R.id.content);
        for (int k = 0; k < 2; k++) {
            v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, dm.widthPixels, dm.heightPixels);
            ShadowLooper.idleMainLooper();
        }
    }

    /** The whole scrolling page drawn. */
    static void whole(android.app.Activity act, String name) throws Exception {
        View c = act.findViewById(android.R.id.content);
        android.widget.ScrollView sv = Moon.findScroll(c);
        if (sv == null) return;
        View child = sv.getChildAt(0);
        int w = act.getResources().getDisplayMetrics().widthPixels;
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = Math.max(1, Math.min(12000, child.getMeasuredHeight()));
        child.layout(0, 0, w, h);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFFF6E8);
        child.draw(new android.graphics.Canvas(b));
        Moon.save(b, name);
        layout(act);
    }

    /** Every word on a screen. */
    static String texts(View v) {
        StringBuilder sb = new StringBuilder();
        texts(v, sb);
        return sb.toString();
    }

    static void texts(View v, StringBuilder sb) {
        if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), sb);
        }
    }

    /** The crossings of the Sun as if just worked out. */
    void sunTransits(List<TransitFinder.Transit> l) throws Exception {
        java.lang.reflect.Field f = Transits.class.getDeclaredField("SUN_KEPT");
        f.setAccessible(true);
        Object k = f.get(null);
        synchronized (Transits.class) {
            Moon.setField(k, "list", l);
            Moon.setField(k, "at", System.currentTimeMillis());
            Moon.setField(k, "lat", place.latDeg);
            Moon.setField(k, "lon", place.lonDeg);
            Moon.setField(k, "why", "");
        }
    }

    @SuppressWarnings("unused")
    static Button unused;
    @SuppressWarnings("unused")
    static SharedPreferences unusedPrefs;
}
