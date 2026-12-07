package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.PlaneTransits;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.TransitFinder;
import com.brandon.nightsky.sim.MoonshotTest;
import com.brandon.nightsky.sim.PlaneTransitTest;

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
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * The Plane Transit Hunter (3.11) on the same simulated Pixel 10 Pro XL: the real screen, with two airliners "heard" as
 * the open networks would answer (saved answers, nothing asked of the internet) and flown on as the robot runs: an
 * A321 whose line runs right over the robot, due across the Moon in a little over a minute, and a Dreamliner whose
 * line is just outside its strip, due in under five. It checks the screen: the Moon chosen, both planes listed with when, the
 * chance here or the way to the line, the sooner chosen by itself, its card (who, from where to where, how high, when,
 * the strip's width, the map, the walk); a tap choosing the other, its walk said with the way; Get ready and its
 * countdown, and stopping it. Then a burst as the 5x brings one back (hand-held frames of a simulated Moon with the
 * plane's silhouette crossing at the moment it truly passes, which is a little after the screen said, as the networks'
 * fixes are taken to be late): the plane found and named, how late it came, the GIF (360 px, four times slower than
 * life, the strobe held at its end) and the strobe saved, Share, the Sky Hunt cards and their toast, the lag learned;
 * Next plane. Then the Sun: its rules first and the camera box shut until they're agreed to. Pause and resume, and
 * the Sunshot's button to this screen. The camera itself isn't run here (the Moon robot runs the 5x on its frames).
 * <p>
 * Usage: robo/run.sh Transit
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi")
public class Transit {
    static int failed;
    static Application app;
    Locator.Place place;
    /** The planes' truth: each one's fix at its moment, flown on from there as the robot runs. */
    final List<Planes.Plane> fleet = new ArrayList<Planes.Plane>();
    /** When the A321 truly crosses the Moon's middle seen from the robot (Unix ms). */
    long due1;
    /** How far the Dreamliner's line is put from here (m). */
    double off2;
    /** The planes' answer kept fresh while this is on. */
    volatile boolean flying = true;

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
    public void transit() throws Exception {
        long started = System.currentTimeMillis();
        File out = new File(System.getProperty("shots.out", "build/robo"), "transit");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION);
        FakeMediaStore.install(new File(out, "media"));

        // a place where the Moon is about 40° up now (or as high as it gets)
        long now = System.currentTimeMillis();
        double bestLon = 0, best = 1e9;
        for (double lon = -180; lon < 180; lon += 1) {
            double d = Math.abs(MoonGeo.view(now, 39, lon).alt - 40);
            if (d < best) {
                best = d;
                bestLon = lon;
            }
        }
        place = new Locator.Place();
        place.latDeg = 39.0;
        place.lonDeg = bestLon;
        place.altM = 120;
        place.accuracyM = 5;
        place.timeMs = now;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(bestLon / 15))));
        MoonGeo.View mv = MoonGeo.view(now, place.latDeg, place.lonDeg);
        say(String.format(Locale.US, "place 39.0, %.0f: the Moon %.0f° up in the %s, %.0f%% lit", bestLon, mv.alt,
                com.brandon.nightsky.processing.DayGuide.way(mv.az), 100 * mv.illum));

        // the planes: the A321's line right here, due in 75 s; the Dreamliner's 60 m outside its strip (whose width goes with
        // how high the Moon is), due in 290 s: a walk of a few hundred metres at 1.2 m/s with half a minute to spare, while
        // the robot takes a minute or so to get to it
        due1 = now + 75_000;
        Planes.Plane p1 = PlaneTransitTest.robotPlane(place.latDeg, place.lonDeg, place.altM, PlaneTransits.MOON, due1, 0, 0, 10_500, 230, 90,
                (due1 - now) / 1000.0);
        p1.hex = "a1b2c3";
        p1.callsign = "DAL1234";
        p1.reg = "N123DN";
        long due2 = now + 290_000;
        double track2 = MoonGeo.view(due2, place.latDeg, place.lonDeg).az - 70, th = Math.toRadians(track2);
        Planes.Plane probe = PlaneTransitTest.robotPlane(place.latDeg, place.lonDeg, place.altM, PlaneTransits.MOON, due2, 0, 0, 11_000, 245, -70,
                (due2 - now) / 1000.0);
        PlaneTransits.Here here = new PlaneTransits.Here(place.latDeg, place.lonDeg, place.altM);
        PlaneTransits.Pass ps = PlaneTransits.find(probe, new PlaneTransits.Sky(PlaneTransits.MOON, here, now, PlaneTransits.AHEAD_S + 30), now, 0, 0,
                PlaneTransits.NEAR_KM);
        off2 = (ps != null ? ps.halfWidthM : 270) + 60;
        Planes.Plane p2 = PlaneTransitTest.robotPlane(place.latDeg, place.lonDeg, place.altM, PlaneTransits.MOON, due2, off2 * Math.cos(th),
                -off2 * Math.sin(th), 11_000, 245, -70, (due2 - now) / 1000.0);
        p2.hex = "a8f00d";
        p2.callsign = "UAL9";
        p2.reg = "N29978";
        p2.type = "B789";
        fleet.add(p1);
        fleet.add(p2);
        PlaneData.fakeRoutes = Day.ROUTES;
        // the answer kept fresh all the time (a network's answer is as old as its seen_pos says when it comes): made once
        // and read later, the planes would look seconds behind where they are, as when the first screen takes its time
        Thread fresh = new Thread(new Runnable() {
            @Override
            public void run() {
                while (flying) {
                    PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "robot-planes");
        fresh.setDaemon(true);
        PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
        fresh.start();
        // the Sunshot's station crossings as if just worked out (none): nothing asked of the internet
        sunTransits(new ArrayList<TransitFinder.Transit>());

        try {
            screen();
            sunshotButton();
        } finally {
            flying = false;
        }

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    void screen() throws Exception {
        say("== the Plane Transit Hunter");
        Intent in = new Intent(app, PlaneTransitActivity.class).putExtra(PlaneTransitActivity.EXTRA_BODY, "moon");
        ActivityController<PlaneTransitActivity> ctrl = Robolectric.buildActivity(PlaneTransitActivity.class, in).setup();
        final PlaneTransitActivity a = ctrl.get();
        Day.layout(a);
        check("the Moon chosen", a.body == PlaneTransits.MOON, "");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return pass(a, "a1b2c3") != null && pass(a, "a8f00d") != null && a.chosen != null;
            }
        }, 40_000);
        PlaneTransits.Pass s1 = pass(a, "a1b2c3"), s2 = pass(a, "a8f00d");
        check("both planes listed", s1 != null && s2 != null, a.passes.size() + " passes");
        if (s1 == null || s2 == null) {
            Day.whole(a, "1_none");
            ctrl.pause().stop().destroy();
            return;
        }
        say("  " + s1 + "\n  " + s2);
        // the screen takes the networks' fixes to be LAG_S late, so it says a little earlier than the plane truly comes
        check("the A321: its line right here, due when it is", s1.t.distKm * 1000 < 25 && s1.inside()
                        && Math.abs(s1.t.hereMs - (due1 - Math.round(PlaneTransits.LAG_S * 1000))) < 400,
                String.format(Locale.US, "%.0f m, %+d ms", s1.t.distKm * 1000, s1.t.hereMs - due1));
        check("the Dreamliner: its line just outside its strip", Math.abs(s2.t.distKm * 1000 - off2) < 30 && !s2.inside(),
                String.format(Locale.US, "%.0f m (put %.0f m off, the strip %.0f m either side)", s2.t.distKm * 1000, off2, s2.halfWidthM));
        check("the sooner, right here, chosen by itself", "a1b2c3".equalsIgnoreCase(a.chosen.plane.hex), a.chosen.plane.hex);
        // the route comes after the planes
        waitFor(new Until() {
            @Override
            public boolean done() {
                return text(a, "passLine").contains("from Atlanta");
            }
        }, 15_000);
        String all = Day.texts(a.findViewById(android.R.id.content));
        View row1 = a.findViewById(android.R.id.content).findViewWithTag("transit:pass:a1b2c3"),
                row2 = a.findViewById(android.R.id.content).findViewWithTag("transit:pass:a8f00d");
        String r1 = row1 == null ? "" : Day.texts(row1), r2 = row2 == null ? "" : Day.texts(row2);
        say("  " + text(a, "planesLine") + "\n  " + r1.replace('\n', ' ') + "\n  " + r2.replace('\n', ' '));
        check("a row each: who, when, the chance here or the way to its line", r1.contains("1234") && r1.contains("chance right here")
                && r2.contains("its line is") && r2.contains("in "), "");
        check("the planes' line says two are coming and credits the network", text(a, "planesLine").startsWith("2 planes crossing the Moon")
                && text(a, "planesLine").contains("Planes from test"), text(a, "planesLine"));
        String pl = text(a, "passLine"), wl = text(a, "walkLine");
        say("  " + pl + "\n  " + wl);
        check("the chosen card: who, from where to where, how high, when, the strip and the crossing's length", pl.contains("1234")
                && pl.contains("from Atlanta") && pl.contains("to Boston") && pl.contains("km up") && pl.contains("crosses the Moon at")
                && pl.contains("wide") && pl.contains(" s to cross"), pl);
        check("... standing on its line: stay put, and the chance", wl.startsWith("You're in the middle of the strip") && wl.contains("chance"), wl);
        check("the grown-up rule on the card", all.contains("A grown-up comes too"), "");
        PlaneTransitActivity.MiniMap map = (PlaneTransitActivity.MiniMap) Moon.field(a, "map");
        check("the map has its crossing", map != null && Moon.field(map, "s") != null && map.getWidth() > 0 && map.getHeight() > 0,
                map == null ? "none" : map.getWidth() + "x" + map.getHeight());
        com.brandon.nightsky.Window.screenOf(a, "1_planes");
        Day.whole(a, "1_planes_whole");

        // the other: the walk said with its way
        row2.performClick();
        idle(300);
        String wl2 = text(a, "walkLine");
        say("  " + wl2);
        check("a tap chooses the Dreamliner: walk to its strip, the way said", "a8f00d".equalsIgnoreCase(a.chosen.plane.hex) && wl2.startsWith("Walk ")
                && wl2.contains("to get into the strip"), wl2);
        Day.whole(a, "2_walk_whole");
        a.findViewById(android.R.id.content).findViewWithTag("transit:pass:a1b2c3").performClick();
        idle(300);
        check("... and back to the A321", "a1b2c3".equalsIgnoreCase(a.chosen.plane.hex), a.chosen.plane.hex);

        // Get ready: the countdown, then stopped
        Button arm = (Button) a.findViewById(android.R.id.content).findViewWithTag("transit:arm");
        arm.performClick();
        idle(1200);
        String cl = text(a, "countLine");
        say("  " + cl);
        check("Get ready: armed, the countdown, the phone to shoot by itself", a.armed && arm.getText().toString().startsWith("Ready")
                && cl.contains("crosses the Moon in") && cl.contains("shoots by itself"), arm.getText() + " / " + cl);
        arm.performClick();
        idle(300);
        check("... tapped again, stopped", !a.armed && arm.getText().toString().startsWith("Get ready"), arm.getText().toString());

        // a burst as the 5x brings it back, the plane crossing when it truly does
        burst(a);

        // the Sun: its rules first, the camera box shut until they're agreed to
        a.findViewById(android.R.id.content).findViewWithTag("transit:sun").performClick();
        idle(500);
        LinearLayout safety = (LinearLayout) Moon.field(a, "safetyBox"), camBox = (LinearLayout) Moon.field(a, "cameraBox");
        String rules = Day.texts(safety);
        check("the Sun: its rules first, the camera box shut", a.body == PlaneTransits.SUN && safety.getVisibility() == View.VISIBLE
                && camBox.getVisibility() == View.GONE && rules.contains("Never look at the Sun") && rules.contains("solar filter"), "");
        check("... no camera before they're agreed to", a.camera == null && !a.agreed, "");
        com.brandon.nightsky.Window.screenOf(a, "5_sun_rules");
        int agreed0 = new Prefs(app).sunSafetyAgreed();
        a.findViewById(android.R.id.content).findViewWithTag("transit:agree").performClick();
        idle(300);
        check("... agreed: the rules put away, the camera box open, the agreement counted", a.agreed && safety.getVisibility() == View.GONE
                && camBox.getVisibility() == View.VISIBLE && new Prefs(app).sunSafetyAgreed() == agreed0 + 1, "");
        a.findViewById(android.R.id.content).findViewWithTag("transit:moon").performClick();
        idle(300);
        check("the Moon again", a.body == PlaneTransits.MOON && safety.getVisibility() == View.GONE, "");

        // away and back
        ctrl.pause();
        idle(200);
        ctrl.resume();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.chosen != null;
            }
        }, 20_000);
        check("away and back: the planes still worked out", a.chosen != null && !a.passes.isEmpty(), a.passes.size() + " passes");
        Moon.button((ViewGroup) a.findViewById(android.R.id.content), "Done").performClick();
        check("Done closes the screen", a.isFinishing(), "");
        ctrl.pause().stop().destroy();
    }

    /** A burst of the A321's crossing handed to the screen as the camera would; what it makes of it. */
    void burst(final PlaneTransitActivity a) throws Exception {
        say("== the burst");
        final PlaneTransits.Pass s = a.chosen;
        double upPa = 30;
        long startMs = due1 - 4000;
        long t0 = System.currentTimeMillis();
        PlaneTransitTest.Shot shot = PlaneTransitTest.robotShot(upPa, 240, s.spanRad / s.rhoRad, s.lengthRad / s.rhoRad, s.speedRadii,
                MoonGeo.norm360(s.paDeg - upPa), (due1 - startMs) / 1000.0, 31);
        say(String.format(Locale.US, "  240 frames drawn, the Moon %.0f px across, in %.1f s", 2 * shot.rPx, (System.currentTimeMillis() - t0) / 1000.0));
        MoonCamera.Burst b = new MoonCamera.Burst();
        b.spec = MoonshotTest.spec();
        b.rExp = shot.rPx;
        b.startMs = startMs;
        b.plane = true;
        b.clockKnown = true;
        b.clockNs = startMs * 1_000_000L - shot.frames.get(0).tNs;
        b.lens = "5x telephoto";
        b.exposure = "1/1000 s, ISO 50";
        b.exposureNs = 1_000_000;
        b.iso = 50;
        b.frames.addAll(shot.frames);
        int rows0 = FakeMediaStore.rows.size(), toasts0 = toasts().size();
        a.onBurst(b);
        t0 = System.currentTimeMillis();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(a, "job") == null && ((View) Moon.field(a, "resultBox")).getVisibility() == View.VISIBLE;
            }
        }, 240_000);
        LinearLayout box = (LinearLayout) Moon.field(a, "resultBox");
        say(String.format(Locale.US, "  found, named and saved in %.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        String res = Day.texts(box);
        say("  " + res.replace("\n\n", "\n  ").replace("\n", "\n  "));
        String head = box.getChildCount() > 0 && box.getChildAt(0) instanceof TextView ? ((TextView) box.getChildAt(0)).getText().toString() : "";
        check("the plane found and named", box.getVisibility() == View.VISIBLE && head.contains("1234"), head);
        check("... how late it came, against what the screen said", res.contains("late") || res.contains("early"), "");
        check("... from where to where", res.contains("Atlanta") && res.contains("Boston"), "");
        // what was saved
        Uri gif = null, strobe = null;
        for (Map.Entry<Long, android.content.ContentValues> e : FakeMediaStore.rows.entrySet()) {
            String nm = e.getValue().getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            Uri u = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), e.getKey());
            if (nm != null && nm.startsWith("PlaneTransit_") && nm.endsWith(".gif")) gif = u;
            if (nm != null && nm.startsWith("PlaneTransit_") && nm.contains("_strobe")) strobe = u;
        }
        File gf = gif == null ? null : FakeMediaStore.file(gif);
        int[] g = gf == null ? null : Sunset.gif(java.nio.file.Files.readAllBytes(gf.toPath()));
        check("the GIF saved: 360 px square, four times slower than life, the strobe held two seconds at its end", FakeMediaStore.rows.size() >= rows0 + 2
                        && g != null && g[0] == PlaneTransitActivity.GIF_SIDE && g[1] == PlaneTransitActivity.GIF_SIDE && g[2] > 20
                        && g[2] <= PlaneTransitActivity.GIF_FRAMES + 1 && g[3] == PlaneTransitActivity.GIF_CS && g[4] == PlaneTransitActivity.GIF_HOLD_CS,
                g == null ? "none" : String.format(Locale.US, "%dx%d, %d frames, %d to %d hundredths", g[0], g[1], g[2], g[3], g[4]));
        File sf = strobe == null ? null : FakeMediaStore.file(strobe);
        android.graphics.Bitmap sb = sf == null ? null : android.graphics.BitmapFactory.decodeFile(sf.getPath());
        check("the strobe saved, 900 px", sb != null && sb.getWidth() == PlaneTransitActivity.STROBE_SIDE, sb == null ? "none" : sb.getWidth() + " px");
        if (sb != null) Moon.save(sb, "3_strobe");
        ImageView iv = null;
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof ImageView && !(box.getChildAt(i) instanceof ZoomImageView)) iv = (ImageView) box.getChildAt(i);
        say("  the GIF on the screen: " + (iv == null ? "no view" : iv.getDrawable() == null ? "a view with nothing in it (Robolectric can't decode it; the app said so and went on)"
                : "playing (" + iv.getDrawable().getClass().getSimpleName() + ")"));
        // the cards, their toast; the lag learned from a catch whose frames' moments are known
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Hunt.load(app).caught.containsKey("transit:moonplane");
            }
        }, 30_000);
        SkyHunt h = Hunt.load(app);
        check("caught for Sky Hunt: a plane across the Moon", h.caught.containsKey("transit:moonplane"), h.caught.keySet().toString());
        waitFor(new Until() {
            @Override
            public boolean done() throws Exception {
                return toastWith(toasts0, "Sky Hunt") != null;
            }
        }, 10_000);
        check("... and said so", toastWith(toasts0, "Sky Hunt") != null, String.valueOf(toastWith(toasts0, "Sky Hunt")));
        String lags = new Prefs(app).transitLags("test");
        check("the network's lag learned from it (its fixes weren't late: about nothing)", !lags.isEmpty() && Math.abs(Double.parseDouble(lags.split(",")[0])) < 0.3,
                lags);
        com.brandon.nightsky.Window.screenOf(a, "3_result");
        Day.whole(a, "3_result_whole");
        // Share, then Next plane
        Button share = Moon.button(box, "Share the GIF");
        if (share != null) share.performClick();
        Intent sent = Moon.sent(Shadows.shadowOf(a).getNextStartedActivity());
        check("Share sends the GIF", sent != null && "image/gif".equals(sent.getType()), sent == null ? "nothing sent" : sent.getType());
        Button next = Moon.button(box, "Next plane");
        if (next != null) next.performClick();
        idle(200);
        check("Next plane puts the result away", box.getVisibility() == View.GONE && box.getChildCount() == 0, "");
    }

    // ------------------------------------------------------------------------------------------------
    // the Sunshot's way in

    void sunshotButton() throws Exception {
        say("== the Sunshot's button");
        ActivityController<SunActivity> ctrl = Robolectric.buildActivity(SunActivity.class).setup();
        SunActivity s = ctrl.get();
        idle(500);
        View b = s.findViewById(android.R.id.content).findViewWithTag("sun:planetransit");
        if (b != null) b.performClick();
        idle(100);
        Intent i = Shadows.shadowOf(s).getNextStartedActivity();
        check("the Sunshot's crossings card opens the Plane Transit Hunter on the Sun", b != null && i != null && i.getComponent() != null
                && PlaneTransitActivity.class.getName().equals(i.getComponent().getClassName()) && "sun".equals(i.getStringExtra(PlaneTransitActivity.EXTRA_BODY)),
                i == null ? "nothing" : String.valueOf(i.getComponent()));
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** The screen's pass for a plane (null: none listed). */
    static PlaneTransits.Pass pass(PlaneTransitActivity a, String hex) {
        for (PlaneTransits.Pass s : a.passes) if (hex.equalsIgnoreCase(s.plane.hex)) return s;
        return null;
    }

    static String text(Object a, String field) {
        Object v = Moon.field(a, field);
        return v instanceof TextView ? ((TextView) v).getText().toString() : "";
    }

    /** The planes as the networks would answer at {@code ms}: each flown on from its fix. */
    String planesJson(long ms) {
        StringBuilder sb = new StringBuilder("{\"ac\":[");
        for (int k = 0; k < fleet.size(); k++) {
            Planes.Plane p = fleet.get(k);
            double[] at = PlaneTransits.carry(p, (ms - p.atMs) / 1000.0, 0);
            double ft = at[2] / Planes.FT;
            if (k > 0) sb.append(',');
            sb.append(String.format(Locale.US, "{\"hex\":\"%s\",\"type\":\"adsb_icao\",\"flight\":\"%-8s\",\"r\":\"%s\",\"t\":\"%s\",\"alt_baro\":%.1f,"
                            + "\"alt_geom\":%.1f,\"gs\":%.3f,\"track\":%.4f,\"baro_rate\":0,\"category\":\"A3\",\"lat\":%.7f,\"lon\":%.7f,\"nac_p\":9,"
                            + "\"nac_v\":2,\"seen_pos\":0.0,\"seen\":0.0}", p.hex, p.callsign, p.reg, p.type, ft, ft, p.gsKt, p.trackDeg, at[0], at[1]));
        }
        return sb.append("],\"msg\":\"No error\",\"now\":").append(ms).append(",\"total\":").append(fleet.size()).append('}').toString();
    }

    /** The main looper run for {@code ms}, the planes kept flying. */
    void idle(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        do {
            PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            Thread.sleep(20);
        } while (System.currentTimeMillis() < end);
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            PlaneData.fakePlanes = planesJson(System.currentTimeMillis());
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    /** The Sun's station crossings as if just worked out. */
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

    /** Every toast's words so far. */
    static List<String> toasts() throws Exception {
        java.lang.reflect.Field f = ShadowToast.class.getDeclaredField("text");
        f.setAccessible(true);
        List<String> out = new ArrayList<String>();
        for (Toast t : new ArrayList<Toast>(Shadows.shadowOf(app).getShownToasts())) out.add(String.valueOf(f.get(Shadows.shadowOf(t))));
        return out;
    }

    /** The first toast from the {@code from}th on with {@code part} in it, or null. */
    static String toastWith(int from, String part) throws Exception {
        List<String> l = toasts();
        for (int i = from; i < l.size(); i++) if (l.get(i).contains(part)) return l.get(i);
        return null;
    }
}
