package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.CameraFacts;
import com.brandon.nightsky.processing.EyeCount;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.PostProcessor;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.watch.CountProbe;
import com.brandon.nightsky.watch.WatchProbe;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadow.api.Shadow;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Random;
import java.util.TimeZone;

/**
 * The meteor count on the Pixel Watch while the phone photographs, and the first night right (3.12), on Night's simulated
 * phone and the real watch app beside it (paired over the relay's stand-in, Bluetooth off).
 * <p>
 * First night: no camera check yet, a camera that cuts long exposures to 4 s, the phone in the hand on its charger at
 * night (nothing runs), then put down screen-down in the dark: the check runs by itself with the screen kept on, stores
 * the camera's limit, and the Tonight card says "Ready: frames up to 4 s (the camera's limit) measured tonight"; the
 * meteor night's plan has its one line on being ready, and a session after it plans 4 s frames from the start.
 * <p>
 * Count: a rehearsal capturing on the phone; on the watch a hold in the middle opens the count (dark, Geminids); 14
 * meteors by real touches (one a fireball held, one turned lone by the crown, one by a swipe down, one quick tap on the
 * Done button, which counts too); the phone's tally rises to all 14 and the watch hears so; the session goes on, frame
 * after frame, nothing said on the watch, and its rehearsal check passes; a hold on Done ends the count.
 * <p>
 * Picture: the camera's meteors put in the rehearsal's frames, 8 of them round 8 taps (give or take 1.5 s) and 2 the eye
 * didn't tap; the shower picture rings the 8, and its card says 14 tapped, 8 in the photos too, 6 only the eyes, 2 only
 * the camera, and the fireball. The screens (phone and watch) are drawn to PNG.
 * <p>
 * Usage: robo/run.sh WatchCount
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeRig.class},
        instrumentedPackages = {"com.brandon.nightsky.CameraRig"})
public class WatchCount {
    /** The rehearsal's session and the count's taps, for the picture. */
    static String session = "";
    static List<long[]> taps = new ArrayList<long[]>();
    static final List<String> summary = new ArrayList<String>();

    @Test
    public void watchCount() throws Exception {
        Night.speed = Double.parseDouble(System.getProperty("night.speed", "2"));
        Night.setup();
        // its own folder and log
        Monkey.log.close();
        Monkey.out = new File(System.getProperty("shots.out", "build/robo"), "watchcount");
        //noinspection ResultOfMethodCallIgnored
        Monkey.out.mkdirs();
        Moon.out = Monkey.out;
        Monkey.log = new PrintStream(new FileOutputStream(new File(Monkey.out, "watchcount.log")), true, "UTF-8");
        String only = System.getProperty("shots.only", "");
        for (String sc : (only.isEmpty() ? "firstNight,count,picture" : only).split(",")) {
            Night.scenario = sc.trim();
            long t0 = System.currentTimeMillis();
            try {
                WatchCount.class.getDeclaredMethod(Night.scenario).invoke(null);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Monkey.problem(Night.scenario + " stopped: " + Monkey.trace(e.getCause()));
            }
            Monkey.checkUncaught(Night.scenario);
            summary.add(String.format(Locale.US, "%-10s %s (%.0f s real)", Night.scenario, Night.outcome(), (System.currentTimeMillis() - t0) / 1000.0));
        }
        Monkey.say("");
        Monkey.say("==== scenarios");
        for (String s : summary) Monkey.say("  " + s);
        Monkey.say("==== " + Monkey.problems.size() + " problems");
        for (String p : Monkey.problems) Monkey.say("PROBLEM " + p);
        Monkey.say(Monkey.problems.isEmpty() ? "ALL PASS" : "FAILED");
        Monkey.log.close();
    }

    static void check(String what, boolean ok, String detail) {
        Monkey.say("  " + (ok ? "ok   " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        if (!ok) Monkey.problem(Night.scenario + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    /** The battery as the phone reads it: on its charger or not. */
    static void battery(int pct, boolean charging) {
        Intent b = new Intent(Intent.ACTION_BATTERY_CHANGED);
        b.putExtra(android.os.BatteryManager.EXTRA_LEVEL, pct);
        b.putExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        b.putExtra(android.os.BatteryManager.EXTRA_STATUS, charging ? android.os.BatteryManager.BATTERY_STATUS_CHARGING
                : android.os.BatteryManager.BATTERY_STATUS_DISCHARGING);
        b.putExtra(android.os.BatteryManager.EXTRA_PLUGGED, charging ? android.os.BatteryManager.BATTERY_PLUGGED_AC : 0);
        b.putExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 250);
        org.robolectric.RuntimeEnvironment.getApplication().sendStickyBroadcast(b);
        Monkey.say("    battery at " + pct + "%" + (charging ? ", on its charger" : ""));
    }

    // ------------------------------------------------------------------------------------------------
    // the first night right

    static void firstNight() throws Exception {
        Night.begin("the first night right: no camera check yet; on its charger, screen-down, still, at night, it checks by itself");
        Night.forgetCamera();
        SimCamera cam = SimCamera.get();
        // the room's dark (the camera looks up at a dark ceiling), and this camera cuts long exposures to 4 s
        cam.covered = true;
        cam.maxExposureNs = 4_000_000_000L;
        battery(70, true);
        Night.backHome();
        // this evening, Night Sky comes back to the screen (its look-out starts looking at once)
        Monkey.ctrl.pause().stop();
        Night.run(500);
        Monkey.ctrl.restart().start().resume();
        Shots.call(Monkey.a, "showHome", new Class<?>[0]);
        Night.run(500);
        final MainActivity main = (MainActivity) Monkey.a;
        // in the hand, on its charger: nothing runs
        Night.hold(30_000);
        check("held in the hand for 30 s: the check doesn't start", !main.firstNight().running() && cam.opens == 0,
                cam.opens + " camera opens; it waits: " + main.firstNight().why);
        // put down screen-down
        Night.putDown();
        long putAt = SystemClock.elapsedRealtime();
        boolean started = false, awake = false;
        String said = "";
        while (SystemClock.elapsedRealtime() < putAt + 90_000) {
            Night.step();
            if (!main.firstNight().why.equals(said)) {
                said = main.firstNight().why;
                Monkey.say(String.format(Locale.US, "    %.1f s after it was put down: %s", (SystemClock.elapsedRealtime() - putAt) / 1000.0, said));
            }
            if (main.firstNight().running()) {
                started = true;
                awake = main.getWindow().getDecorView().getKeepScreenOn();
                break;
            }
        }
        long after = (SystemClock.elapsedRealtime() - putAt) / 1000;
        check("put down screen-down on its charger at night: the check starts by itself, the screen kept on", started && awake && after >= 15 && after <= 40,
                after + " s after it was put down" + (awake ? "" : ", the screen not kept on"));
        Night.shot("checking");
        long end = SystemClock.elapsedRealtime() + 10 * 60_000L;
        while (started && main.firstNight().running() && SystemClock.elapsedRealtime() < end) Night.step();
        Night.run(1500);
        Prefs pr = new Prefs(Monkey.app);
        CameraFacts f = CameraFacts.parse(pr.cameraFacts("0"));
        check("it ran to the end and stored the camera's findings", f != null && f.complete() && f.dark, f == null ? "nothing stored" : f.headline());
        check("the camera's limit stored: 4 s", Math.abs(pr.clampDeliveredNs("0") - 4_000_000_000L) < 100_000_000L,
                pr.clampDeliveredNs("0") / 1e9 + " s");
        check("the screen may go off again", !main.getWindow().getDecorView().getKeepScreenOn(), "");
        Shots.call(Monkey.a, "showHome", new Class<?>[0]);
        Night.run(500);
        String home = Night.screenTexts();
        check("the Tonight card: \"Ready: frames up to 4 s (the camera's limit) measured tonight\"",
                home.contains("Ready: frames up to 4 s (the camera's limit) measured tonight"), cut(home, "Ready", 90));
        check("the first night's card has gone (the camera's measured)", !home.contains("Before your first night: check the camera"), "");
        Night.shot("ready");
        // the meteor night's plan: its one line on being ready
        Shots.call(Monkey.a, "planMeteorNight", new Class<?>[0]);
        Night.run(800);
        String plan = Night.screenTexts();
        String line = cut(plan, "Ready: frames", 400);
        Monkey.say("  the plan's line: " + line);
        check("the meteor night's plan: frames of 4 s known, room for its longest session, on the charger",
                line.startsWith("Ready: frames up to 4 s (the camera's limit) measured tonight.") && line.contains("Space: ")
                        && line.contains("free, the longest session needs") && line.contains("Battery: on the charger"), "");
        Night.shot("plan");
        // and a session plans its frames with the stored limit from the start
        Night.backHome();
        battery(70, false);
        cam.covered = false;
        Night.minutes(1);
        Night.startAndPutDown();
        Night.follow(15 * 60_000L);
        SessionController.Status st = Monkey.svc.controller().status();
        String folder = st.result != null ? st.result.session : "";
        Properties p = folder.isEmpty() ? new Properties() : new SessionStore(new File(Monkey.root, folder)).readSettings();
        Monkey.say("  the session: " + Night.outcome() + "; frames " + p.getProperty("capture.framesDone") + " of " + p.getProperty("capture.framesPlanned")
                + ", " + p.getProperty("capture.framesPerUnit") + " to a unit; " + p.getProperty("capture.shortWhy", ""));
        check("a session after it plans short frames from the start (the camera's limit)",
                "The camera has cut long exposures short before".equals(p.getProperty("capture.shortWhy")), p.getProperty("capture.shortWhy", "(none)"));
        Night.backHome();
    }

    /** {@code n} characters of {@code s} from where {@code from} is in it ("" if it isn't). */
    static String cut(String s, String from, int n) {
        int k = s.indexOf(from);
        if (k < 0) return "";
        String r = s.substring(k, Math.min(s.length(), k + n));
        int bar = r.indexOf(" | ");
        return bar > 0 ? r.substring(0, bar) : r;
    }

    // ------------------------------------------------------------------------------------------------
    // the count on the watch

    static void count() throws Exception {
        Night.begin("the meteor count on the watch while the phone rehearses a night");
        final Context ctx = Monkey.app;
        com.brandon.nightsky.sim.MockNtfy relay = new com.brandon.nightsky.sim.MockNtfy();
        WatchLink.relayOverride = relay.base();
        WatchProbe.setup(relay.base(), false);
        android.bluetooth.BluetoothAdapter bt = ((android.bluetooth.BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
        org.robolectric.shadows.ShadowBluetoothAdapter sbt = Shadow.extract(bt);
        sbt.setEnabled(false);
        Night.wristPart = "count";
        try {
            countOn(ctx, relay);
        } finally {
            if (Night.wctl != null) {
                try {
                    if (Night.wristOn) Night.wctl.pause().stop();
                    Night.wctl.destroy();
                } catch (Throwable ignored) {
                }
            }
            Night.wristOn = false;
            WatchProbe.end(ctx);
            relay.stop();
            WatchLink.relayOverride = null;
        }
    }

    /** The status the phone sends the watch now (its own words, for the log). */
    static String phoneStatus() {
        try {
            java.lang.reflect.Method m = WatchLink.class.getDeclaredMethod("status", SessionController.Status.class);
            m.setAccessible(true);
            String[] r = (String[]) m.invoke(Monkey.svc.watch(), Monkey.svc.controller().status());
            return r[0].length() + " chars: " + r[0];
        } catch (Exception e) {
            return "(" + e + ")";
        }
    }

    static void countOn(final Context ctx, com.brandon.nightsky.sim.MockNtfy relay) throws Exception {
        // paired over the internet, as the wrist scenario does
        Night.wctl = Robolectric.buildActivity(com.brandon.nightsky.watch.WatchActivity.class).setup();
        Night.wa = Night.wctl.get();
        final Activity wa = Night.wa;
        Night.wristOn = true;
        if (!Night.untilW("a code on the watch", new Night.Check() {
            @Override
            public boolean ok() {
                return !WatchProbe.code(ctx).isEmpty();
            }
        }, 30_000)) return;
        Night.pairFromPhone(WatchProbe.code(ctx));
        if (!Night.untilW("paired on both", new Night.Check() {
            @Override
            public boolean ok() {
                return WatchProbe.paired(ctx) && Monkey.svc.watch().paired();
            }
        }, 120_000)) return;
        Night.wa.action("ok");
        if (!Night.untilW("Ready on the watch", new Night.Check() {
            @Override
            public boolean ok() {
                return "idle".equals(WatchProbe.state(ctx));
            }
        }, 90_000)) return;
        Night.backHome();
        // the rehearsal: screen-up on a table, the camera covered
        SimCamera.get().covered = true;
        Night.press("Rehearse a night indoors");
        Night.hold(2500);
        Night.screenUp = true;
        Night.down = true;
        Night.shake = 0.0015;
        if (!Night.untilW("capturing, 2 frames in, on the watch", new Night.Check() {
            @Override
            public boolean ok() {
                return "capturing".equals(WatchProbe.state(ctx)) && Monkey.svc.controller().status().done >= 2;
            }
        }, 10 * 60_000L)) return;
        if (!Night.untilW("a shower's dark night in the phone's status", new Night.Check() {
            @Override
            public boolean ok() {
                return CountProbe.statusHas(ctx, "count");
            }
        }, 30_000)) {
            Monkey.say("    the phone's status now: " + phoneStatus());
            Monkey.say("    the relay: " + relay.publishes.get() + " published, " + relay.refused.get() + " refused");
        }
        Night.wshot("capturing");
        String shower = CountProbe.status(ctx, "count", "shower");
        check("the capturing screen on a shower's dark night takes a hold (" + shower + ")", CountProbe.ways(wa).contains("holds") && !shower.isEmpty(),
                CountProbe.ways(wa));
        // a hold in the middle opens the count
        CountProbe.down(wa, 0.5f, 0.45f);
        Night.run(750);
        CountProbe.up(wa, 0.5f, 0.45f);
        Night.run(300);
        String face = WatchProbe.face(wa);
        Night.wshot("count_open");
        check("a hold in the middle opens the count: dark red, the shower's name, 0, Hold: done", CountProbe.counting(wa)
                        && CountProbe.ways(wa).equals("dim holds swipes counting") && face.startsWith(shower + " | 0 | Tap for each meteor") && face.contains("[Hold: done]"),
                face);
        SessionController.Status before = Monkey.svc.controller().status();
        int framesBefore = before.done;
        String toastBefore = WatchProbe.toast(ctx);
        Random rnd = new Random(312);
        float[] done = CountProbe.button(wa, "Hold: done");
        boolean capturingAll = true;
        // 14 meteors: taps round the face, a fireball held, the crown and a swipe for lone ones, a quick tap on Done
        for (int i = 0; i < 14; i++) {
            if (i == 5) {
                // a fireball: held (its own meteor: the last tap was more than 5 s ago; a hold sooner makes that one the fireball)
                Night.run(CountProbe.JOIN_MS + 500);
                CountProbe.down(wa, 0.45f, 0.55f);
                Night.run(750);
                CountProbe.up(wa, 0.45f, 0.55f);
            } else if (i == 10 && done != null) {
                // a quick tap on the Done button is a meteor too (it takes a hold to stop)
                CountProbe.down(wa, done[0], done[1]);
                Night.run(80);
                CountProbe.up(wa, done[0], done[1]);
            } else {
                float x = 0.3f + 0.4f * rnd.nextFloat(), y = 0.3f + 0.4f * rnd.nextFloat();
                CountProbe.down(wa, x, y);
                Night.run(80);
                CountProbe.up(wa, x, y);
            }
            Night.run(200);
            if (i == 3) {
                // the crown, turned back: a lone one
                Night.wa.rotate(-1);
                Night.run(200);
            }
            if (i == 8) {
                // no crown in reach: a swipe down, a lone one
                CountProbe.down(wa, 0.5f, 0.3f);
                Night.run(60);
                CountProbe.move(wa, 0.5f, 0.55f);
                Night.run(60);
                CountProbe.up(wa, 0.5f, 0.8f);
                Night.run(200);
            }
            if (i == 4) Night.wshot("count_5");
            Night.run(2500 + rnd.nextInt(4000));
            // a quiet spell: nothing for a minute of the fake clock, half a minute of the watch's (the camera catches one
            // there that the eyes miss)
            if (i == 9) Night.run(60_000);
            capturingAll &= Monkey.svc.controller().status().phase == SessionController.Phase.CAPTURING;
        }
        // the eyes keep watching a while after the last one (and the camera catches another)
        Night.run(40_000);
        Night.wshot("count_14");
        List<long[]> got = CountProbe.taps(wa);
        int lone = 0, fire = 0;
        for (long[] t : got) {
            lone += (int) t[1];
            fire += (int) t[2];
        }
        check("14 meteors on the watch: 1 fireball, 2 lone ones (the crown's and the swipe's)", got.size() == 14 && fire == 1 && lone == 2
                && got.get(3)[1] == 1 && got.get(8)[1] == 1 && got.get(5)[2] == 1, got.size() + " taps, " + fire + " fireballs, " + lone + " lone");
        final String id = CountProbe.id(wa);
        Night.untilW("all 14 on the phone", new Night.Check() {
            @Override
            public boolean ok() {
                EyeCount.Count c = WatchMeteors.book(ctx).byId(id);
                return c != null && c.taps.size() == 14;
            }
        }, 90_000);
        EyeCount.Count kept = WatchMeteors.book(ctx).byId(id);
        boolean same = kept != null && kept.taps.size() == got.size();
        for (int i = 0; same && i < got.size(); i++) {
            EyeCount.Tap t = kept.sorted().get(i);
            same = Math.abs(t.utcMs - got.get(i)[0]) <= 50 && t.lone == (got.get(i)[1] == 1) && t.fireball == (got.get(i)[2] == 1);
        }
        check("the phone's tally: the same 14, to a tenth of a second, lone ones and the fireball as tapped", same, kept == null ? "none" : kept.taps.size() + "");
        Night.untilW("the watch hearing the phone has all 14", new Night.Check() {
            @Override
            public boolean ok() throws Exception {
                return CountProbe.phoneHas(wa) == 14;
            }
        }, 60_000);
        face = WatchProbe.face(wa);
        Night.wshot("count_acked");
        check("the watch says so: \"Phone has all 14\"", face.contains("| Phone has all 14"), face);
        SessionController.Status now = Monkey.svc.controller().status();
        check("the session went on undisturbed: capturing throughout, frames still coming, nothing said on the watch", capturingAll
                        && now.phase == SessionController.Phase.CAPTURING && now.done > framesBefore + 2 && WatchProbe.toast(ctx).equals(toastBefore),
                "frames " + framesBefore + " -> " + now.done + ", toast \"" + WatchProbe.toast(ctx) + "\"");
        Night.shot("capturing_with_count");
        // a hold on Done ends the count
        float[] d2 = CountProbe.button(wa, "Hold: done");
        if (d2 != null) {
            CountProbe.down(wa, d2[0], d2[1]);
            Night.run(750);
            CountProbe.up(wa, d2[0], d2[1]);
        }
        Night.run(500);
        face = WatchProbe.face(wa);
        Night.wshot("count_done");
        check("a hold on Done ends the count: the capturing screen again", !CountProbe.counting(wa) && face.startsWith("Capturing"), face);
        Night.untilW("the count's end on the phone", new Night.Check() {
            @Override
            public boolean ok() {
                EyeCount.Count c = WatchMeteors.book(ctx).byId(id);
                return c != null && !c.open.isEmpty() && c.looking().get(0)[1] < System.currentTimeMillis() - 1000;
            }
        }, 60_000);
        // the rehearsal to its end, its check passing
        Night.follow(25 * 60_000L);
        Night.screenUp = false;
        SimCamera.get().covered = false;
        SessionController.Status st = Monkey.svc.controller().status();
        SessionController.Result r = st.result;
        com.brandon.nightsky.processing.RehearsalCheck rc = r != null ? r.rehearsal : null;
        check("the rehearsal finished, its check passing", rc != null && rc.failed == 0, rc == null ? Night.outcome() : rc.headline);
        session = r != null ? r.session : "";
        EyeCount.Count c = WatchMeteors.book(ctx).byId(id);
        taps = new ArrayList<long[]>();
        if (c != null) for (EyeCount.Tap t : c.sorted()) taps.add(new long[]{t.utcMs, t.lone ? 1 : 0, t.fireball ? 1 : 0});
        List<long[]> look = c != null ? c.looking() : new ArrayList<long[]>();
        check("the phone kept the looking: one stretch, from the hold to Done", look.size() == 1 && look.get(0)[1] - look.get(0)[0] > 40_000,
                look.isEmpty() ? "none" : (look.get(0)[1] - look.get(0)[0]) / 1000 + " s");
    }

    // ------------------------------------------------------------------------------------------------
    // the shower picture

    static void picture() throws Exception {
        Night.begin("the shower picture: the eye's taps beside the camera's meteors");
        if (session.isEmpty() || taps.size() < 14) {
            Monkey.problem(Night.scenario + ": no counted rehearsal to picture");
            return;
        }
        TimeZone z = TimeZone.getDefault();
        File dir = new File(Monkey.root, session);
        // the camera's meteors in the rehearsal's frames: 8 round 8 taps (give or take 1.5 s), 2 the eye didn't tap
        Random rnd = new Random(1214);
        int[] seen = {0, 2, 3, 5, 7, 9, 11, 13};
        List<MeteorLog.Meteor> ms = new ArrayList<MeteorLog.Meteor>();
        for (int i : seen) {
            long[] t = taps.get(i);
            long at = t[0] - 4000 + Math.round((2 * rnd.nextDouble() - 1) * 1500);
            MeteorLog.Meteor m = t[1] == 1 ? Shower.sporadic(at, rnd) : Shower.geminid(at, rnd);
            if (t[2] == 1) m.mag = -5;
            ms.add(m);
        }
        // two the eyes missed while they counted, each frame more than 3 s from any tap: one in the quiet spell (its
        // frame in the middle of the longest wait between taps, on the watch's clock), one in the 8 s frame from 8 s after
        // the last tap
        int camOnly = 0, quiet = 0;
        for (int k = 1; k + 1 < taps.size(); k++) if (taps.get(k + 1)[0] - taps.get(k)[0] > taps.get(quiet + 1)[0] - taps.get(quiet)[0]) quiet = k;
        long qa = taps.get(quiet)[0], qb = taps.get(quiet + 1)[0];
        if (qb - qa >= 16_000) {
            ms.add(Shower.geminid((qa + qb) / 2 - 4000, rnd));
            camOnly++;
        }
        ms.add(Shower.geminid(taps.get(taps.size() - 1)[0] + 8000, rnd));
        camOnly++;
        new SessionStore(dir).writeText(PostProcessor.METEORS_CSV, MeteorLog.csv(ms));
        Monkey.say(String.format(Locale.US, "  the camera's meteors: %d round taps, %d the eye didn't tap", seen.length, camOnly));
        Intent i = new Intent(Monkey.app, ShowerActivity.class).putExtra(ShowerActivity.EXTRA_FOLDER, session);
        org.robolectric.android.controller.ActivityController<ShowerActivity> sc = Robolectric.buildActivity(ShowerActivity.class, i).setup();
        ShowerActivity sa = sc.get();
        long end = SystemClock.elapsedRealtime() + 120_000;
        while (SystemClock.elapsedRealtime() < end && Moon.field(sa, "pic") == null) Night.step();
        Night.run(500);
        EyeCount.Together eye = (EyeCount.Together) Moon.field(sa, "eye");
        check("the picture made, the count beside it", Moon.field(sa, "pic") != null && eye != null, eye == null ? "no count" : "");
        if (eye == null) return;
        boolean right = true;
        for (int k = 0; k < seen.length; k++) right &= eye.match.tapToCam[seen[k]] >= 0;
        check("8 taps matched, each to its own camera meteor; 6 only the eyes'; 2 only the camera's", eye.pairs == 8 && right && eye.eyeOnly == 6
                && camOnly == 2 && eye.cameraOnly == 2, eye.pairs + " matched, " + eye.eyeOnly + " eyes only, " + eye.cameraOnly + " camera only (of "
                + camOnly + " put there)");
        StringBuilder all = new StringBuilder();
        for (String l : eye.lines) all.append(l).append(" | ");
        Monkey.say("  the card: " + all);
        String text = texts(sa.findViewById(android.R.id.content));
        check("the card: \"Your eyes and the camera\", 14 tapped, 8 in the photos too, 6 only your eyes, 2 only the camera, a fireball",
                text.contains("Your eyes and the camera") && text.contains("Your eyes: 14 meteors tapped on the watch")
                        && text.contains("8 of them are in the photos too (ringed on the picture)") && text.contains("6 only your eyes caught")
                        && text.contains("The camera caught 2 meteors your eyes missed while you counted.") && text.contains("A fireball!"),
                "");
        page(sa, "shower_picture");
        sc.pause().stop().destroy();
    }

    /** Every text on the page, joined. */
    static String texts(View v) {
        StringBuilder b = new StringBuilder();
        collect(v, b);
        return b.toString();
    }

    private static void collect(View v, StringBuilder b) {
        if (v instanceof TextView) b.append(((TextView) v).getText()).append(" | ");
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) collect(g.getChildAt(k), b);
        }
    }

    /** The whole scrolling page drawn to a PNG. */
    static void page(Activity a, String name) throws Exception {
        View content = a.findViewById(android.R.id.content);
        ScrollView sv = Moon.findScroll(content);
        View draw = sv != null && sv.getChildCount() > 0 ? sv.getChildAt(0) : content;
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int w = dm.widthPixels;
        draw.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = Math.max(1, draw.getMeasuredHeight());
        draw.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        draw.draw(new Canvas(b));
        Moon.save(Bitmap.createScaledBitmap(b, w / 2, h / 2, true), name);
    }
}
