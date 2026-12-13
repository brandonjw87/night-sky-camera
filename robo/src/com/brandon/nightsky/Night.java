package com.brandon.nightsky;

import android.Manifest;
import android.app.AlarmManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.BlackLevelPattern;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.VideoView;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CameraFacts;
import com.brandon.nightsky.processing.CameraModel;
import com.brandon.nightsky.processing.MotionPhoto;
import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.Tonight;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
import org.robolectric.shadows.ShadowStatFs;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.ShadowVideoView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Whole sessions through the real capture code: the app as Brandon uses it (Start on the home screen, the phone put
 * down screen-up... screen-down), the session controller's own state machine, focus sweep, pre-flight check,
 * countdown, capture, live stacking and developing, with the camera simulated ({@link FakeRig}, {@link SimCamera}:
 * the real stars at this time and place) and the phone's motion sensors fed as it lies on the ground.
 * <p>
 * The fake clock runs {@code night.speed} times as fast as the real one (it waits for an exposure still being drawn,
 * and keeps to real time while the phone is busy measuring or stacking), so the app's timeouts see what they would.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeRig.class},
        instrumentedPackages = {"com.brandon.nightsky.CameraRig"})
public class Night {
    static final long STEP_MS = 50;
    static double speed;
    static ShadowSensorManager ssm;
    static Sensor gravity, gyro, accel, rotation;
    /** The phone lies screen-down (else it's held), and how much it shakes (rad/s). */
    static volatile boolean down;
    /** Down means screen-up on a table (a rehearsal, 2.1), not screen-down to the sky. */
    static volatile boolean screenUp;
    static volatile double shake = 0.3;
    static double headingMag;
    static Locator.Place place;
    static BrightStars catalog;
    static final Random rnd = new Random(5);
    static final List<String> summary = new ArrayList<String>();
    static String scenario = "";

    @Test
    public void night() throws Exception {
        speed = Double.parseDouble(System.getProperty("night.speed", "2"));
        setup();
        for (String sc : System.getProperty("night.only", "base").split(",")) {
            scenario = sc.trim();
            if (scenario.isEmpty()) continue;
            long t0 = System.currentTimeMillis();
            try {
                Night.class.getDeclaredMethod(scenario).invoke(null);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Monkey.problem(scenario + " stopped: " + Monkey.trace(e.getCause()));
            }
            Monkey.checkUncaught(scenario);
            summary.add(String.format(Locale.US, "%-10s %s (%.0f s real)", scenario, outcome(), (System.currentTimeMillis() - t0) / 1000.0));
        }
        Monkey.say("");
        Monkey.say("==== scenarios");
        for (String s : summary) Monkey.say("  " + s);
        Monkey.say("==== " + Monkey.problems.size() + " problems");
        for (String p : Monkey.problems) Monkey.say("PROBLEM " + p);
        Monkey.log.close();
    }

    // ---- the scenarios ----

    /** Start on the home screen with the settings as they come (5 minutes, deep sky), put the phone down, wait. */
    static void base() throws Exception {
        begin("a 5-minute deep-sky session, as the app comes");
        tap("Start");
        // a laptop on the same Wi-Fi with Mission Control open the whole night (2.3)
        laptop = new Laptop();
        laptop.start();
        hold(2500);
        putDown();
        // three particles from space through the chip (2.6), each in one frame, for Cosmic Ray Hunter to find
        untilFrames(2);
        SimCamera cam = SimCamera.get();
        cam.particle(3, 520, 410, 30, 12, 120);
        cam.particle(6, 1310, 905, 0, 1, 160);
        cam.particle(9, 905, 1210, 115, 8, 110);
        particlesSent = 3;
        follow(20 * 60_000L);
        report();
        Monkey.say("  result screen: " + labels());
        videoCheck(true, null);
        hdrCheck(true);
        hdrFallbackCheck();
        namesCheck();
        songCheck();
        missionCheck();
        nasaCheck();
        xrayCheck();
        extrasCheck();
    }

    // ---- the Pixel Watch (2.5) ----

    static com.brandon.nightsky.watch.WatchActivity wa;
    static org.robolectric.android.controller.ActivityController<com.brandon.nightsky.watch.WatchActivity> wctl;
    static boolean wristOn;
    static String wristPart = "", wristSeen = "";

    interface Check {
        boolean ok() throws Exception;
    }

    /**
     * The Pixel Watch (2.5): Night Sky on the watch paired with the phone by the code it shows, then a session started,
     * followed (with the watch's screen off too) and stopped from the wrist. First over the internet alone (the relay: a
     * stand-in for ntfy.sh on this computer, keeping its limits), then over Bluetooth alone (the relay down); unpaired
     * from the watch, then from the phone, each end hearing it from the other.
     */
    static void wrist() throws Exception {
        begin("the Pixel Watch: paired by its code, a session started, followed and stopped from the wrist");
        com.brandon.nightsky.sim.MockNtfy relay = new com.brandon.nightsky.sim.MockNtfy();
        Monkey.say("  the relay's stand-in at " + relay.base() + " (ntfy.sh's limits: 60 requests, then one every 5 s)");
        WatchLink.relayOverride = relay.base();
        com.brandon.nightsky.watch.WatchProbe.setup(relay.base(), false);
        android.bluetooth.BluetoothAdapter bt = ((android.bluetooth.BluetoothManager) Monkey.app.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
        org.robolectric.shadows.ShadowBluetoothAdapter sbt = Shadow.extract(bt);
        sbt.setEnabled(false);
        try {
            if (wristInternet(relay)) wristBluetooth(relay, sbt);
        } finally {
            if (wctl != null) {
                try {
                    if (wristOn) wctl.pause().stop();
                    wctl.destroy();
                } catch (Throwable ignored) {
                }
            }
            wristOn = false;
            com.brandon.nightsky.watch.WatchProbe.end(Monkey.app);
            relay.stop();
            WatchLink.relayOverride = null;
            sbt.setEnabled(false);
        }
    }

    /** Over the internet: pairing typed on the phone, Ready, the crown, Start, Mute, +5 min, the screen off, Stop, Done. */
    static boolean wristInternet(com.brandon.nightsky.sim.MockNtfy relay) throws Exception {
        final Context ctx = Monkey.app;
        wristPart = "net";
        Monkey.say("  -- over the internet only (Bluetooth off on the phone, none on the watch)");
        wctl = Robolectric.buildActivity(com.brandon.nightsky.watch.WatchActivity.class).setup();
        wa = wctl.get();
        wristOn = true;
        if (!untilW("a code on the watch", new Check() {
            @Override
            public boolean ok() {
                return !com.brandon.nightsky.watch.WatchProbe.code(ctx).isEmpty();
            }
        }, 30_000)) return false;
        String code = com.brandon.nightsky.watch.WatchProbe.code(ctx);
        wshot("pair");
        pairFromPhone(code);
        if (!untilW("paired on both", new Check() {
            @Override
            public boolean ok() {
                return com.brandon.nightsky.watch.WatchProbe.paired(ctx) && Monkey.svc.watch().paired();
            }
        }, 120_000)) return false;
        String check = com.brandon.nightsky.watch.WatchProbe.check(ctx), line = Monkey.svc.watch().line();
        Monkey.say("  paired: the watch shows " + check + "; the phone says: " + line);
        if (check.length() != 4 || !line.contains(check)) Monkey.problem(scenario + ": the check digits differ: watch " + check + ", phone: " + line);
        if (!"paired".equals(com.brandon.nightsky.watch.WatchProbe.lastBuzz())) {
            Monkey.problem(scenario + ": the watch didn't buzz for pairing (last: " + com.brandon.nightsky.watch.WatchProbe.lastBuzz() + ")");
        }
        wshot("paired");
        wa.action("ok");
        if (!untilW("Ready on the watch", new Check() {
            @Override
            public boolean ok() {
                return "idle".equals(com.brandon.nightsky.watch.WatchProbe.state(ctx));
            }
        }, 90_000)) return false;
        run(1000);
        String face = com.brandon.nightsky.watch.WatchProbe.face(wa);
        wshot("ready");
        if (!face.startsWith("Ready") || !face.contains("[Start, Sky, Moon]")) Monkey.problem(scenario + ": the watch's ready screen: " + face);
        // the Moon screen (3.0) from Ready, with the phone's Moonshot closed: the phase, how much is lit, only Back
        wa.action("moon");
        run(500);
        String moon = com.brandon.nightsky.watch.WatchProbe.face(wa);
        wshot("moon");
        Monkey.say("  the watch's Moon screen: " + moon);
        if (!moon.matches("(New Moon|Waxing crescent|First quarter|Waxing gibbous|Full Moon|Waning gibbous|Last quarter|Waning crescent)"
                + " \\| \\d+% \\| .*\\| \\[Back\\] \\|.*")) {
            Monkey.problem(scenario + ": the watch's Moon screen: " + moon);
        }
        wa.action("moon-back");
        run(500);
        face = com.brandon.nightsky.watch.WatchProbe.face(wa);
        if (!face.startsWith("Ready") || !face.contains("[Start, Sky, Moon]")) Monkey.problem(scenario + ": Back from the watch's Moon screen: " + face);
        // the Sky Pointer (2.6), from the ready screen, while the phone waits
        wristSky();
        // the crown: a setup picked on the watch becomes the phone's
        final Prefs prefs = new Prefs(ctx);
        final String[] want = {prefs.preset()};
        String trail = want[0].isEmpty() ? "(none)" : want[0];
        for (int turn : new int[]{1, 1, -1}) {
            final String was = prefs.preset();
            wa.rotate(turn);
            if (!untilW("the crown's setup on the phone", new Check() {
                @Override
                public boolean ok() {
                    return !prefs.preset().equals(was);
                }
            }, 30_000)) break;
            trail += " -> " + prefs.preset();
        }
        run(2000);
        Monkey.say("  the crown: " + trail + "; the watch says \"" + com.brandon.nightsky.watch.WatchProbe.toast(ctx) + "\"");
        // Start on the watch, the phone put down
        wa.action("start");
        if (!untilW("the phone starting", new Check() {
            @Override
            public boolean ok() {
                return Monkey.svc.controller().status().phase != SessionController.Phase.IDLE;
            }
        }, 30_000)) return false;
        Monkey.say("  the watch says \"" + com.brandon.nightsky.watch.WatchProbe.toast(ctx) + "\"");
        hold(1500);
        putDown();
        if (!untilW("capturing, 3 frames in, on the watch", new Check() {
            @Override
            public boolean ok() {
                return "capturing".equals(com.brandon.nightsky.watch.WatchProbe.state(ctx)) && Monkey.svc.controller().status().done >= 3;
            }
        }, 15 * 60_000L)) return false;
        wshot("capturing");
        if (!"capturing".equals(com.brandon.nightsky.watch.WatchProbe.lastBuzz()) && com.brandon.nightsky.watch.WatchProbe.buzzes() < 3) {
            Monkey.problem(scenario + ": no buzz for the first frame (last: " + com.brandon.nightsky.watch.WatchProbe.lastBuzz() + ")");
        }
        // Mute, from the wrist
        wa.action("mute");
        untilW("the phone muted", new Check() {
            @Override
            public boolean ok() {
                return Monkey.svc.controller().status().muted && com.brandon.nightsky.watch.WatchProbe.statusBool(ctx, "muted");
            }
        }, 60_000);
        if (!com.brandon.nightsky.watch.WatchProbe.buttons(wa).contains("unmute")) Monkey.problem(scenario + ": no Sound button once muted: " + com.brandon.nightsky.watch.WatchProbe.face(wa));
        // +5 min
        final int planned = Monkey.svc.controller().status().planned;
        wa.action("add-time");
        untilW("five more minutes", new Check() {
            @Override
            public boolean ok() {
                return Monkey.svc.controller().status().planned > planned;
            }
        }, 60_000);
        run(1500);
        Monkey.say("  +5 min: " + planned + " -> " + Monkey.svc.controller().status().planned + " frames; the watch says \""
                + com.brandon.nightsky.watch.WatchProbe.toast(ctx) + "\"");
        // the watch's screen off: the service follows the session
        wristScreen(false);
        org.robolectric.android.controller.ServiceController<com.brandon.nightsky.watch.WatchService> sc =
                Robolectric.buildService(com.brandon.nightsky.watch.WatchService.class).create().startCommand(0, 1);
        run(6000);
        android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        org.robolectric.shadows.ShadowNotificationManager snm = Shadows.shadowOf(nm);
        android.app.Notification ongoing = snm.getNotification(7101);
        String ot = ongoing != null ? ongoing.extras.getString(android.app.Notification.EXTRA_TITLE) : null;
        Monkey.say("  screen off: the watch's notification says \"" + ot + "\"");
        if (ot == null || !ot.startsWith("Capturing")) Monkey.problem(scenario + ": the watch's ongoing notification: " + ot);
        if (!com.brandon.nightsky.watch.WatchProbe.active(ctx)) Monkey.problem(scenario + ": the link closed with the screen");
        // the screen on: Stop asks once more, then stops
        wristScreen(true);
        wa.action("stop");
        if (!com.brandon.nightsky.watch.WatchProbe.face(wa).contains("Sure?")) Monkey.problem(scenario + ": Stop didn't ask first: " + com.brandon.nightsky.watch.WatchProbe.face(wa));
        if (Monkey.svc.controller().status().phase != SessionController.Phase.CAPTURING) Monkey.problem(scenario + ": one tap on Stop stopped it");
        wa.action("stop");
        untilW("the phone stopping", new Check() {
            @Override
            public boolean ok() {
                SessionController.Phase p = Monkey.svc.controller().status().phase;
                return p != SessionController.Phase.CAPTURING && p != SessionController.Phase.PAUSED;
            }
        }, 60_000);
        // the screen off till it's done: the buzz, and a notification to say so
        wristScreen(false);
        final org.robolectric.shadows.ShadowService ss = Shadows.shadowOf(sc.get());
        if (!untilW("the photo, with the watch's screen off", new Check() {
            @Override
            public boolean ok() {
                return ss.isStoppedBySelf();
            }
        }, 25 * 60_000L)) return false;
        android.app.Notification done = snm.getNotification(7102);
        String dt = done != null ? done.extras.getString(android.app.Notification.EXTRA_TITLE) : null;
        String dx = done != null ? String.valueOf(done.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)) : null;
        Monkey.say("  done: the watch buzzed \"" + com.brandon.nightsky.watch.WatchProbe.lastBuzz() + "\" and says \"" + dt + ": " + dx + "\"");
        if (!"Your photo is ready".equals(dt)) Monkey.problem(scenario + ": the watch's last notification: " + dt + " / " + dx + " (" + outcome() + ")");
        if (!"done".equals(com.brandon.nightsky.watch.WatchProbe.lastBuzz())) Monkey.problem(scenario + ": no done buzz: " + com.brandon.nightsky.watch.WatchProbe.lastBuzz());
        sc.destroy();
        if (com.brandon.nightsky.watch.WatchProbe.active(ctx)) Monkey.problem(scenario + ": the link stayed up after the service, with the screen off");
        // the screen on: Done
        wristScreen(true);
        untilW("Done on the watch", new Check() {
            @Override
            public boolean ok() throws Exception {
                return com.brandon.nightsky.watch.WatchProbe.face(wa).startsWith("Done!");
            }
        }, 90_000);
        wshot("done");
        Monkey.say(String.format(Locale.US, "  the relay: %d requests, %d messages, %d refused (ntfy.sh's limits)", relay.requests.get(),
                relay.publishes.get(), relay.refused.get()));
        if (relay.refused.get() > 0) Monkey.problem(scenario + ": the relay refused " + relay.refused.get() + " requests: too many");
        return true;
    }

    /** Over Bluetooth: unpaired from the watch, paired again with the relay down, a session with the live picture, unpaired from the phone. */
    static void wristBluetooth(com.brandon.nightsky.sim.MockNtfy relay, org.robolectric.shadows.ShadowBluetoothAdapter sbt) throws Exception {
        final Context ctx = Monkey.app;
        wristPart = "bt";
        Monkey.say("  -- unpaired on the watch; then Bluetooth only (the relay down)");
        wa.action("tap");
        wshot("more");
        wa.action("unpair");
        if (!com.brandon.nightsky.watch.WatchProbe.face(wa).contains("Sure?")) Monkey.problem(scenario + ": Unpair didn't ask first: " + com.brandon.nightsky.watch.WatchProbe.face(wa));
        wa.action("unpair");
        untilW("the phone forgetting the watch", new Check() {
            @Override
            public boolean ok() {
                return !Monkey.svc.watch().paired();
            }
        }, 60_000);
        Monkey.say("  the phone says: " + Monkey.svc.watch().line());
        if (!Monkey.svc.watch().line().contains("unpaired on the watch")) Monkey.problem(scenario + ": the phone's line after the watch unpaired: " + Monkey.svc.watch().line());
        if (!untilW("a new code on the watch", new Check() {
            @Override
            public boolean ok() {
                return !com.brandon.nightsky.watch.WatchProbe.code(ctx).isEmpty();
            }
        }, 30_000)) return;
        // no internet now; Bluetooth on at both ends, the phone bonded to the watch
        relay.down = true;
        relay.dropStreams();
        Monkey.sa.grantPermissions(Manifest.permission.BLUETOOTH_CONNECT);
        sbt.setEnabled(true);
        android.bluetooth.BluetoothDevice phoneDev = org.robolectric.shadows.ShadowBluetoothDevice.newInstance("00:11:22:33:44:55");
        final android.bluetooth.BluetoothDevice watchDev = org.robolectric.shadows.ShadowBluetoothDevice.newInstance("66:77:88:99:AA:BB");
        sbt.setBondedDevices(new java.util.HashSet<android.bluetooth.BluetoothDevice>(Arrays.asList(phoneDev)));
        String why = Monkey.svc.watch().pair(com.brandon.nightsky.watch.WatchProbe.code(ctx));
        if (why != null) {
            Monkey.problem(scenario + ": pairing again: " + why);
            return;
        }
        if (!untilW("the phone listening on Bluetooth", new Check() {
            @Override
            public boolean ok() throws Exception {
                return Shots.field(Monkey.svc.watch(), "btServer") != null;
            }
        }, 30_000)) return;
        com.brandon.nightsky.watch.WatchProbe.bluetooth(ctx, true);
        if (!untilW("the watch's Bluetooth socket", new Check() {
            @Override
            public boolean ok() throws Exception {
                return com.brandon.nightsky.watch.WatchProbe.socket(ctx) != null;
            }
        }, 30_000)) return;
        // the radio between them: what one end writes, the other reads
        android.bluetooth.BluetoothSocket ws = com.brandon.nightsky.watch.WatchProbe.socket(ctx);
        org.robolectric.shadows.ShadowBluetoothServerSocket server = Shadow.extract(Shots.field(Monkey.svc.watch(), "btServer"));
        android.bluetooth.BluetoothSocket ps = server.deviceConnected(watchDev);
        org.robolectric.shadows.ShadowBluetoothSocket sw = Shadow.extract(ws), sp = Shadow.extract(ps);
        bridge(sw.getOutputStreamSink(), sp.getInputStreamFeeder(), "watch-to-phone");
        bridge(sp.getOutputStreamSink(), sw.getInputStreamFeeder(), "phone-to-watch");
        if (!untilW("paired over Bluetooth", new Check() {
            @Override
            public boolean ok() {
                return com.brandon.nightsky.watch.WatchProbe.paired(ctx) && Monkey.svc.watch().paired();
            }
        }, 60_000)) return;
        if (!untilW("the phone heard over Bluetooth", new Check() {
            @Override
            public boolean ok() {
                return "Bluetooth".equals(com.brandon.nightsky.watch.WatchProbe.via(ctx));
            }
        }, 60_000)) return;
        wa.action("ok");
        run(1500);
        Monkey.say("  paired over Bluetooth: the phone says: " + Monkey.svc.watch().line());
        wshot("ready_bt");
        // Again, from the watch: the live picture comes over Bluetooth
        wa.action("start");
        untilW("the phone starting again", new Check() {
            @Override
            public boolean ok() {
                SessionController.Phase p = Monkey.svc.controller().status().phase;
                return p != SessionController.Phase.IDLE && p != SessionController.Phase.DONE && p != SessionController.Phase.FAILED;
            }
        }, 30_000);
        hold(1500);
        putDown();
        if (!untilW("capturing, with the live picture on the watch", new Check() {
            @Override
            public boolean ok() {
                return "capturing".equals(com.brandon.nightsky.watch.WatchProbe.state(ctx)) && com.brandon.nightsky.watch.WatchProbe.picture(ctx)
                        && Monkey.svc.controller().status().done >= 2;
            }
        }, 15 * 60_000L)) return;
        wshot("capturing_bt");
        wa.action("stop");
        wa.action("stop");
        if (!untilW("Done on the watch, over Bluetooth", new Check() {
            @Override
            public boolean ok() {
                return "done".equals(com.brandon.nightsky.watch.WatchProbe.state(ctx));
            }
        }, 25 * 60_000L)) return;
        run(10_000);
        wshot("done_bt");
        // unpaired on the phone: the watch hears it, and shows a new code
        Monkey.svc.watch().unpair();
        if (!untilW("the watch forgetting the phone", new Check() {
            @Override
            public boolean ok() {
                return !com.brandon.nightsky.watch.WatchProbe.paired(ctx) && !com.brandon.nightsky.watch.WatchProbe.code(ctx).isEmpty();
            }
        }, 60_000)) return;
        Monkey.say("  unpaired on the phone; the watch says \"" + com.brandon.nightsky.watch.WatchProbe.toast(ctx) + "\"");
        wshot("unpaired");
        Monkey.say(String.format(Locale.US, "  the relay (down for this part): %d requests in all", relay.requests.get()));
    }

    /** Runs until {@code c}, taking a picture of the watch each time what it shows changes; false (and a problem) at {@code maxMs}. */
    static boolean untilW(String what, Check c, long maxMs) throws Exception {
        long end = SystemClock.elapsedRealtime() + maxMs;
        while (SystemClock.elapsedRealtime() < end) {
            step();
            wristLook();
            if (c.ok()) return true;
        }
        Monkey.problem(scenario + ": no " + what + " after " + maxMs / 1000 + " s: watch " + (wa != null ? com.brandon.nightsky.watch.WatchProbe.face(wa) : "")
                + "; phone " + outcome());
        return false;
    }

    /**
     * The Sky Pointer (2.6): Sky on the ready screen; the arm held at a bright star (as the watch's rotation sensor would
     * say, magnetic north and all) and it names it; Find, and it steers the arm to the Moon ("Higher", then "Got it!" and
     * the found buzz); the crown on to the next thing; the middle tapped to flip the arm; Back.
     */
    static void wristSky() throws Exception {
        final Context ctx = Monkey.app;
        if (!untilW("the phone's place on the watch", new Check() {
            @Override
            public boolean ok() {
                return com.brandon.nightsky.watch.WatchProbe.place(ctx) != null;
            }
        }, 60_000)) return;
        double[] at = com.brandon.nightsky.watch.WatchProbe.place(ctx);
        Locator.Place phone = new Prefs(ctx).savedPlace();
        if (phone == null || Math.abs(at[0] - phone.latDeg) > 0.06 || Math.abs(at[1] - phone.lonDeg) > 0.06) {
            Monkey.problem(scenario + ": the watch's place " + at[0] + ", " + at[1] + " isn't the phone's, to a tenth of a degree: "
                    + (phone == null ? "none" : phone.latDeg + ", " + phone.lonDeg));
        }
        wa.action("sky");
        if (!untilW("the stars read on the watch", new Check() {
            @Override
            public boolean ok() {
                return com.brandon.nightsky.watch.WatchProbe.skyStars();
            }
        }, 30_000)) return;
        if (!com.brandon.nightsky.watch.WatchProbe.skyOn(wa)) {
            Monkey.problem(scenario + ": Sky didn't open the Sky Pointer: " + com.brandon.nightsky.watch.WatchProbe.face(wa));
            return;
        }
        if (!com.brandon.nightsky.watch.WatchProbe.skyListening(wa, ssm)) Monkey.problem(scenario + ": the Sky Pointer isn't listening to the rotation sensor");
        // the arm at a bright star that's up
        String star = null;
        double[] dir = null;
        for (String s : new String[]{"Vega", "Capella", "Arcturus", "Deneb", "Altair", "Polaris"}) {
            double[] d = com.brandon.nightsky.watch.WatchProbe.skyWhere(wa, s);
            if (d != null && d[2] > 0.2) {
                star = s;
                dir = d;
                break;
            }
        }
        if (dir == null) {
            Monkey.problem(scenario + ": no bright star up for the Sky Pointer");
            return;
        }
        skyPoint(dir, at);
        String face = com.brandon.nightsky.watch.WatchProbe.face(wa);
        wshot("sky_" + star.toLowerCase(Locale.US));
        if (!face.startsWith("Pointing at | " + star + " | ")) Monkey.problem(scenario + ": pointing at " + star + ", the watch says: " + face);
        // Find: the Moon first on the crown's list
        wa.action("sky-find");
        run(300);
        String first = com.brandon.nightsky.watch.WatchProbe.skyFinding(wa);
        if (!"the Moon".equals(first)) Monkey.problem(scenario + ": Find began with " + first + ", not the Moon");
        double[] moon = com.brandon.nightsky.watch.WatchProbe.skyWhere(wa, "the Moon");
        if (moon != null) {
            // 30 degrees under it: higher
            double alt = Math.asin(moon[2]), az = Math.atan2(moon[0], moon[1]), lo = alt - Math.toRadians(30);
            skyPoint(new double[]{Math.cos(lo) * Math.sin(az), Math.cos(lo) * Math.cos(az), Math.sin(lo)}, at);
            face = com.brandon.nightsky.watch.WatchProbe.face(wa);
            wshot("sky_find_moon");
            if (!face.contains(" | Higher")) Monkey.problem(scenario + ": 30 degrees under the Moon, the watch says: " + face);
            int buzzes = com.brandon.nightsky.watch.WatchProbe.buzzes();
            skyPoint(moon, at);
            run(800);
            face = com.brandon.nightsky.watch.WatchProbe.face(wa);
            wshot("sky_got_moon");
            if (!face.contains("Got it!") || !face.contains(" | tick")) Monkey.problem(scenario + ": on the Moon, the watch says: " + face);
            if (!"found".equals(com.brandon.nightsky.watch.WatchProbe.lastBuzz()) || com.brandon.nightsky.watch.WatchProbe.buzzes() <= buzzes) {
                Monkey.problem(scenario + ": no found buzz on the Moon (last: " + com.brandon.nightsky.watch.WatchProbe.lastBuzz() + ")");
            }
        }
        // the crown: on to the next thing
        wa.rotate(1);
        run(300);
        String next = com.brandon.nightsky.watch.WatchProbe.skyFinding(wa);
        if (next.isEmpty() || next.equals(first)) Monkey.problem(scenario + ": the crown didn't move Find on from " + first + " (" + next + ")");
        // the middle: the arm flipped (the crown toward the elbow), and back
        boolean was = com.brandon.nightsky.watch.WatchProbe.crownToElbow(ctx);
        wa.action("tap");
        boolean flipped = com.brandon.nightsky.watch.WatchProbe.crownToElbow(ctx);
        wa.action("tap");
        if (flipped == was || com.brandon.nightsky.watch.WatchProbe.crownToElbow(ctx) != was) Monkey.problem(scenario + ": the middle tap didn't flip the arm");
        Monkey.say("  the Sky Pointer: " + star + " named, Find from " + first + " on to " + next + "; the arm flipped and back");
        wa.action("sky-back");
        run(300);
        face = com.brandon.nightsky.watch.WatchProbe.face(wa);
        if (com.brandon.nightsky.watch.WatchProbe.skyOn(wa) || !face.startsWith("Ready")) Monkey.problem(scenario + ": Back didn't leave the Sky Pointer: " + face);
    }

    /**
     * The watch's rotation sensor saying its arm points along {@code enu} (true north; the sensor's own is magnetic, so
     * turned back by the declination where the watch is): a run of readings, as the sensor gives them while the arm is held.
     */
    static void skyPoint(double[] enu, double[] at) throws Exception {
        double d = Math.toRadians(new android.hardware.GeomagneticField((float) at[0], (float) at[1], 0f, System.currentTimeMillis()).getDeclination());
        // true to magnetic: the level part turned back by the declination
        double e = enu[0] * Math.cos(d) - enu[1] * Math.sin(d), n = enu[0] * Math.sin(d) + enu[1] * Math.cos(d), u = enu[2];
        double[] x = {e, n, u};
        // the face as near up as it can be, then the watch's y axis
        double k = x[2];
        double[] z = {-k * x[0], -k * x[1], 1 - k * x[2]};
        double zn = Math.sqrt(z[0] * z[0] + z[1] * z[1] + z[2] * z[2]);
        if (zn < 1e-6) {
            z = new double[]{0, -1, 0};
            zn = 1;
        }
        for (int i = 0; i < 3; i++) z[i] /= zn;
        double[] y = {z[1] * x[2] - z[2] * x[1], z[2] * x[0] - z[0] * x[2], z[0] * x[1] - z[1] * x[0]};
        // rows: east, north, up; columns: the watch's x, y, z
        double[] R = {x[0], y[0], z[0], x[1], y[1], z[1], x[2], y[2], z[2]};
        float[] q = quaternion(R);
        // to the watch's listener alone (the rotation sensor is the phone's too, in this one process)
        for (int i = 0; i < 40; i++) {
            android.hardware.SensorEvent ev = org.robolectric.shadows.SensorEventBuilder.newBuilder().setSensor(rotation)
                    .setValues(new float[]{q[0], q[1], q[2], q[3], (float) Math.toRadians(4)}).setTimestamp(System.nanoTime())
                    .setAccuracy(android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_HIGH).build();
            com.brandon.nightsky.watch.WatchProbe.skyEvent(wa, ev);
            run(20);
        }
        run(100);
    }

    /** Android's rotation vector (x, y, z, w) for the rotation matrix {@code R} (rows first), as getRotationMatrixFromVector reads it. */
    static float[] quaternion(double[] R) {
        double tr = R[0] + R[4] + R[8], x, y, z, w;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1) * 2;
            w = s / 4;
            x = (R[7] - R[5]) / s;
            y = (R[2] - R[6]) / s;
            z = (R[3] - R[1]) / s;
        } else if (R[0] > R[4] && R[0] > R[8]) {
            double s = Math.sqrt(1 + R[0] - R[4] - R[8]) * 2;
            w = (R[7] - R[5]) / s;
            x = s / 4;
            y = (R[1] + R[3]) / s;
            z = (R[2] + R[6]) / s;
        } else if (R[4] > R[8]) {
            double s = Math.sqrt(1 + R[4] - R[0] - R[8]) * 2;
            w = (R[2] - R[6]) / s;
            x = (R[1] + R[3]) / s;
            y = s / 4;
            z = (R[5] + R[7]) / s;
        } else {
            double s = Math.sqrt(1 + R[8] - R[0] - R[4]) * 2;
            w = (R[3] - R[1]) / s;
            x = (R[2] + R[6]) / s;
            y = (R[5] + R[7]) / s;
            z = s / 4;
        }
        // getRotationMatrixFromVector takes w as given (or works it out from x, y, z if left out): keep it positive
        if (w < 0) {
            w = -w;
            x = -x;
            y = -y;
            z = -z;
        }
        return new float[]{(float) x, (float) y, (float) z, (float) w};
    }

    /** A picture of the watch each time the phone's state on it changes. */
    static void wristLook() throws Exception {
        if (wa == null || !wristOn) return;
        String st = com.brandon.nightsky.watch.WatchProbe.state(Monkey.app);
        if (st.isEmpty() || st.equals(wristSeen)) return;
        wristSeen = st;
        wshot("state_" + st);
    }

    /** The watch's screen as it is now: in the log, and drawn to a picture 456 pixels across (a Pixel Watch's). */
    static void wshot(String name) throws Exception {
        String face = com.brandon.nightsky.watch.WatchProbe.face(wa);
        Monkey.say("  " + clock() + ": watch " + name + ": " + face);
        Bitmap b = com.brandon.nightsky.watch.WatchProbe.draw(wa, 456);
        FileOutputStream fo = new FileOutputStream(new File(Monkey.out, "watch_" + wristPart + "_" + name + ".png"));
        try {
            b.compress(Bitmap.CompressFormat.PNG, 100, fo);
        } finally {
            fo.close();
        }
    }

    /** The watch's screen going off (lowered wrist) or on again. */
    static void wristScreen(boolean on) throws Exception {
        if (on == wristOn) return;
        if (on) wctl.restart().resume();
        else wctl.pause().stop();
        wristOn = on;
        run(500);
        Monkey.say("  " + clock() + ": the watch's screen " + (on ? "on" : "off"));
    }

    /** The code typed on the phone: Settings' Pixel Watch card, Pair a watch, the six digits as the watch shows them. */
    static void pairFromPhone(String code) throws Exception {
        View b = findLabel("Pair a watch");
        if (b == null) throw new IllegalStateException("no Pair a watch among: " + labels());
        b.performClick();
        run(300);
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        android.widget.EditText e = editText(d.getWindow().getDecorView());
        if (e == null) throw new IllegalStateException("no box for the code in the dialog");
        e.setText(code.substring(0, 3) + " " + code.substring(3));
        ((android.app.AlertDialog) d).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        run(300);
        String asked = Monkey.answerPermissions();
        run(300);
        Monkey.say("  " + clock() + ": typed " + code + " in Pair a watch" + asked + " -> " + Monkey.svc.watch().line());
    }

    static android.widget.EditText editText(View v) {
        if (v instanceof android.widget.EditText) return (android.widget.EditText) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.EditText e = editText(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    /** Copies what one Bluetooth end writes into what the other reads. */
    static void bridge(final InputStream from, final java.io.OutputStream to, String name) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] b = new byte[8192];
                try {
                    int n;
                    while ((n = from.read(b)) > 0) {
                        to.write(b, 0, n);
                        to.flush();
                    }
                } catch (java.io.IOException ignored) {
                    // an end closed
                }
                try {
                    to.close();
                } catch (java.io.IOException ignored) {
                }
            }
        }, "bt-" + name);
        t.setDaemon(true);
        t.start();
    }

    /**
     * A rehearsal (2.1): started from the home screen's button, the phone laid screen-up on a table with its camera
     * covered, a clear night drawn into the dark frames. The whole session runs, and every step of its check must pass;
     * the check opens over the photo and shares as text; nothing of it is offered as a night (repeated, minutes added).
     */
    static void rehearsal() throws Exception {
        begin("a rehearsal: screen-up on a table, the camera covered, a clear night drawn into its frames");
        SimCamera.get().covered = true;
        press("Rehearse a night indoors");
        hold(2500);
        screenUp = true;
        down = true;
        shake = 0.0015;
        Monkey.say(String.format(Locale.US, "  %s: put down screen-up, the camera against the table", clock()));
        String during = "";
        long end = SystemClock.elapsedRealtime() + 15 * 60_000L;
        while (SystemClock.elapsedRealtime() < end) {
            step();
            SessionController.Status st = Monkey.svc.controller().status();
            if (st.phase == SessionController.Phase.CAPTURING && st.done >= 2) {
                during = StopRecorder.current();
                break;
            }
            if (st.phase == SessionController.Phase.FAILED || st.phase == SessionController.Phase.DONE) break;
        }
        Monkey.say("  capturing screen: " + labels());
        Monkey.say("  the stop recorder, while capturing: " + during);
        if (!during.startsWith("a rehearsal, capturing frame ") || !during.contains("|session_")) {
            Monkey.problem(scenario + ": while capturing, the stop recorder says " + during);
        }
        follow(25 * 60_000L);
        screenUp = false;
        SimCamera.get().covered = false;
        report();
        Monkey.say("  result screen: " + labels());
        SessionController.Status st = Monkey.svc.controller().status();
        SessionController.Result r = st.result;
        com.brandon.nightsky.processing.RehearsalCheck c = r != null ? r.rehearsal : null;
        if (c == null) {
            Monkey.problem(scenario + ": no rehearsal check on the result: " + outcome());
            return;
        }
        Monkey.say("  " + c.describe().replace("\n", "\n  "));
        if (c.failed > 0 || c.notes > 0) Monkey.problem(scenario + ": " + c.headline);
        if (!"Rehearsal done".equals(st.headline)) Monkey.problem(scenario + ": the result says " + st.headline);
        if (!r.fromRehearsal || !r.name.endsWith("_rehearsal")) Monkey.problem(scenario + ": the photo isn't marked a rehearsal's: " + r.name);
        if (!r.summary.startsWith(SessionController.REHEARSAL_PHOTO)) Monkey.problem(scenario + ": its summary doesn't say so: " + r.summary);
        for (String no : new String[]{"Repeat tomorrow", "Add 5 minutes", "Merge"}) {
            if (findLabel(no) != null) Monkey.problem(scenario + ": a rehearsal is offered " + no);
        }
        String log = new com.brandon.nightsky.processing.SessionStore(new File(Monkey.root, r.session)).readLog();
        for (String want : new String[]{"rehearsal: the sky drawn on", "focus: not saved for next time", "rehearsal check:"}) {
            if (!log.contains(want)) Monkey.problem(scenario + ": the log has no \"" + want + "\"");
        }
        // the check over the photo, and shared as text
        press(c.headline);
        shot("check");
        Monkey.say("  check: " + labels());
        Shadows.shadowOf(Monkey.a).getNextStartedActivity();
        Monkey.drainActivities();
        press("Share the check");
        Intent i = Shadows.shadowOf(Monkey.a).getNextStartedActivity();
        Intent inner = i != null ? (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        String text = inner != null ? inner.getStringExtra(Intent.EXTRA_TEXT) : null;
        Monkey.say("  shared: " + (text == null ? "nothing" : text.replace("\n", "\n          ")));
        if (text == null || !text.contains("Night Sky " + BuildInfo.VERSION + " rehearsal") || !text.contains(c.headline)) {
            Monkey.problem(scenario + ": Share the check shared " + text);
        }
        press("Close");
        // back home: it says how the last one went
        press("New photo");
        run(800);
        shot("home after");
        StringBuilder home = new StringBuilder();
        Monkey.texts(Monkey.a.findViewById(android.R.id.content), home);
        String want = "Last rehearsal, ";
        int k = home.indexOf(want);
        Monkey.say("  home: " + (k < 0 ? "no last rehearsal line" : home.substring(k, Math.min(home.length(), home.indexOf(" | ", k) < 0
                ? home.length() : home.indexOf(" | ", k)))));
        if (k < 0) Monkey.problem(scenario + ": the home screen doesn't say how the last rehearsal went");
    }

    /** Stopped from the phone after a few frames: what there is is developed. */
    static void stop() throws Exception {
        begin("3 minutes, stopped on the phone after 4 frames");
        minutes(3);
        startAndPutDown();
        untilFrames(4);
        Monkey.say("  capturing screen: " + labels());
        longPress("Hold to stop");
        follow(15 * 60_000L);
        report();
        videoCheck(true, null); // made of the 4 frames there are
    }

    /** Picked up for a few seconds mid-session (to look), then put back. */
    static void pickup() throws Exception {
        begin("3 minutes, picked up for 6 s after 3 frames, then put back");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        Monkey.say("  " + clock() + ": picked up");
        hold(6000);
        Monkey.say("  " + clock() + ": now " + outcome());
        putDown();
        follow(15 * 60_000L);
        report();
    }

    /** Knocked mid-session (still screen-down): the view shifts a quarter of a degree. */
    static void knock() throws Exception {
        begin("3 minutes, knocked after 3 frames (the view shifts 0.25 deg)");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        Monkey.say("  " + clock() + ": knocked");
        SimCamera.get().bumped = true;
        shake = 0.8;
        run(300);
        shake = 0.0015;
        follow(15 * 60_000L);
        report();
    }

    /** The camera stops answering for a while: the watchdog restarts the capture session. */
    static void stall() throws Exception {
        begin("3 minutes, the camera stalls after 3 frames (a new capture session cures it)");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        Monkey.say("  " + clock() + ": the camera stalls");
        SimCamera.get().stall = true;
        follow(20 * 60_000L);
        report();
    }

    /** The camera stops answering for good: restarted, reopened, then given up with what there is. */
    static void stallhard() throws Exception {
        begin("3 minutes, the camera stalls for good after 3 frames");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        Monkey.say("  " + clock() + ": the camera stalls for good");
        SimCamera.get().stallSticky = true;
        SimCamera.get().stall = true;
        follow(20 * 60_000L);
        report();
        SimCamera.get().stallSticky = false;
        SimCamera.get().stall = false;
    }

    /** Three frames fail in a row mid-session. */
    static void fail() throws Exception {
        begin("3 minutes, 3 frames fail after 3");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        SimCamera.get().failNext = 3;
        follow(15 * 60_000L);
        report();
    }

    /** Two frames lose their image (the result comes, the image doesn't). */
    static void lose() throws Exception {
        begin("3 minutes, 2 frames lose their image after 3");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        SimCamera.get().loseNext = 2;
        follow(15 * 60_000L);
        report();
    }

    /** The first long exposures fail outright: the session falls back to shorter frames. */
    static void longfail() throws Exception {
        begin("3 minutes, the first 2 session frames fail (long exposures refused)");
        minutes(3);
        startAndPutDown();
        untilPhase(SessionController.Phase.CAPTURING);
        SimCamera.get().failNext = 2;
        follow(15 * 60_000L);
        report();
    }

    /** Even the longest exposure the camera admits to fails every time: the session halves it. */
    static void deadlong() throws Exception {
        begin("3 minutes, every exposure of 12 s or more fails");
        minutes(3);
        SimCamera.get().failAtLeastNs = 12_000_000_000L;
        startAndPutDown();
        follow(15 * 60_000L);
        report();
    }

    /** The battery runs down to 4% after 4 frames: the session stops and develops what it has. */
    static void battery() throws Exception {
        begin("3 minutes, the battery falls to 4% after 4 frames");
        minutes(3);
        setBattery(80);
        startAndPutDown();
        untilFrames(4);
        setBattery(4);
        follow(15 * 60_000L);
        report();
        setBattery(80);
    }

    static void setBattery(int pct) {
        Intent b = new Intent(Intent.ACTION_BATTERY_CHANGED);
        b.putExtra(android.os.BatteryManager.EXTRA_LEVEL, pct);
        b.putExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        b.putExtra(android.os.BatteryManager.EXTRA_STATUS, android.os.BatteryManager.BATTERY_STATUS_DISCHARGING);
        b.putExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 250);
        org.robolectric.RuntimeEnvironment.getApplication().sendStickyBroadcast(b);
        Monkey.say("    battery at " + pct + "%");
    }

    /** The camera gives 4 s however long the exposure asked for. */
    static void clamp() throws Exception {
        begin("3 minutes, the camera cuts every exposure to 4 s");
        minutes(3);
        SimCamera.get().maxExposureNs = 4_000_000_000L;
        startAndPutDown();
        follow(15 * 60_000L);
        report();
    }

    /**
     * The camera gives 4 s, so four frames make one 16-second frame; volume up after 8 frames adds 5 minutes, which
     * must be whole 16-second frames too.
     */
    static void addkey() throws Exception {
        begin("1 minute, the camera cuts every exposure to 4 s, volume up after 8 frames adds 5 minutes");
        minutes(1);
        SimCamera.get().maxExposureNs = 4_000_000_000L;
        startAndPutDown();
        untilFrames(8);
        android.view.KeyEvent dn = new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_VOLUME_UP);
        android.view.KeyEvent up = new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_VOLUME_UP);
        boolean took = Monkey.a.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_UP, dn);
        Monkey.a.onKeyUp(android.view.KeyEvent.KEYCODE_VOLUME_UP, up);
        run(1000);
        SessionController.Status st = Monkey.svc.controller().status();
        Monkey.say("    volume up taken: " + took + "; now " + st.done + " of " + st.planned + " frames");
        if (!took) Monkey.problem("addkey: volume up wasn't taken while capturing");
        if (st.planned % 4 != 0) Monkey.problem("addkey: " + st.planned + " frames planned, not whole 16-second frames");
        follow(20 * 60_000L);
        report();
    }

    /** The capture session never comes up. */
    static void camerror() throws Exception {
        begin("1 minute, the camera fails as it opens (once): it's opened again");
        minutes(1);
        SimCamera.get().failOpen = "the camera hit an error (code 4)";
        startAndPutDown();
        follow(10 * 60_000L);
        report();
    }

    /** The camera fails as it opens, and again: the session can't start, and says why in words. */
    static void camerror2() throws Exception {
        begin("the camera fails as it opens, twice");
        SimCamera.get().failOpen = "the camera hit an error (code 4)";
        SimCamera.get().failOpenAgain = 1;
        startAndPutDown();
        follow(5 * 60_000L);
        expect("code 4");
        expect("the session failed");
        Monkey.say("  failed screen: " + labels());
        report();
    }

    /** Another app takes the camera mid-session. */
    static void taken() throws Exception {
        begin("3 minutes, another app takes the camera after 3 frames");
        minutes(3);
        startAndPutDown();
        untilFrames(3);
        SimCamera.get().errorNext = "the camera was taken by another app or the system";
        follow(15 * 60_000L);
        report();
    }

    /** Cancelled while focusing, then started again and left to finish. */
    static void cancel() throws Exception {
        begin("cancelled while focusing, then a 1-minute session");
        minutes(1);
        startAndPutDown();
        untilPhase(SessionController.Phase.FOCUS);
        run(3000);
        press("Cancel");
        run(3000);
        Monkey.say("  after cancelling: " + outcome() + ", camera open: " + rigOpen());
        if (rigOpen()) Monkey.problem(scenario + ": the camera is still open after cancelling");
        hold(1000);
        tap("Start");
        hold(1500);
        putDown();
        follow(15 * 60_000L);
        report();
    }

    /** The screen goes off mid-session (the activity stops) and comes back after it's developed. */
    static void screenoff() throws Exception {
        begin("2 minutes, the screen off after 2 frames until it's done");
        minutes(2);
        startAndPutDown();
        untilFrames(2);
        Monkey.say("  " + clock() + ": screen off");
        Monkey.ctrl.pause().stop();
        untilPhase(SessionController.Phase.DONE);
        run(2000);
        Monkey.say("  " + clock() + ": screen on");
        Monkey.ctrl.restart().start().resume();
        run(1500);
        Monkey.say("  shows " + Monkey.signature());
        shot("back");
        report();
    }

    /** The activity is made again mid-session (as after the system reclaimed it). */
    static void remade() throws Exception {
        begin("2 minutes, the activity made again after 2 frames");
        minutes(2);
        startAndPutDown();
        untilFrames(2);
        Monkey.ctrl.pause().stop().destroy();
        Monkey.ctrl = Robolectric.buildActivity(MainActivity.class).setup();
        Monkey.a = Monkey.ctrl.get();
        run(1500);
        Monkey.say("  " + clock() + ": made again, shows " + Monkey.signature());
        shot("remade");
        follow(15 * 60_000L);
        report();
    }

    /**
     * The widget's quick session from a cold start; then the screen made again (as after Android reclaimed the app,
     * on the sessions page) and reopened from the recent apps, both with the intent it was first opened by: those
     * start nothing, and the page comes back.
     */
    static void replay() throws Exception {
        begin("the widget's quick session, then the screen made again and reopened from the recent apps");
        Context c = RuntimeEnvironment.getApplication();
        Intent widget = new Intent(c, MainActivity.class).setAction(MainActivity.ACTION_LAUNCH).setData(MainActivity.launchUri("quick"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        reopen(new Intent(widget), null);
        SessionController.Phase p = Monkey.svc.controller().status().phase;
        Monkey.say("  " + clock() + ": opened by the widget: " + p + ", shows " + Monkey.signature());
        if (p == SessionController.Phase.IDLE) Monkey.problem(scenario + ": the widget's quick session didn't start");
        Monkey.idle();
        run(1000);
        press("Sessions");
        String before = Monkey.signature();
        android.os.Bundle saved = new android.os.Bundle();
        Monkey.ctrl.pause().saveInstanceState(saved).stop().destroy();
        Monkey.ctrl = null;
        reopen(new Intent(widget), saved);
        p = Monkey.svc.controller().status().phase;
        String after = Monkey.signature();
        Monkey.say("  " + clock() + ": made again: " + p + ", shows " + after + " (was " + before + ")");
        if (p != SessionController.Phase.IDLE) Monkey.problem(scenario + ": made again, the widget's session started again (" + p + ")");
        if (!after.equals(before)) Monkey.problem(scenario + ": made again, the page wasn't kept: " + after + " (was " + before + ")");
        Monkey.idle();
        reopen(new Intent(widget).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY), null);
        p = Monkey.svc.controller().status().phase;
        Monkey.say("  " + clock() + ": from the recent apps: " + p + ", shows " + Monkey.signature());
        if (p != SessionController.Phase.IDLE) Monkey.problem(scenario + ": from the recent apps, the widget's session started again (" + p + ")");
        Monkey.idle();
        reopen(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN), null);
    }

    /** A new activity in place of the current one, opened by {@code i} (with its saved state, if made again). */
    static void reopen(Intent i, android.os.Bundle saved) throws Exception {
        if (Monkey.ctrl != null) Monkey.ctrl.pause().stop().destroy();
        Monkey.ctrl = Robolectric.buildActivity(MainActivity.class, i);
        if (saved != null) Monkey.ctrl.setup(saved);
        else Monkey.ctrl.setup();
        Monkey.a = Monkey.ctrl.get();
        run(3000);
    }

    /** Star trails for 2 minutes. */
    static void trails() throws Exception {
        begin("2 minutes of star trails");
        minutes(2);
        press("Star trails");
        startAndPutDown();
        follow(15 * 60_000L);
        report();
        videoCheck(true, null);
        Monkey.idle();
        run(500);
        press("Deep sky");
    }

    /**
     * The Earth's turn (2.2): 3 minutes in its mode. The clip is in the session's folder, H.264, 153 pictures (4 s of the
     * turn, 0.5 s held, 0.6 s back to the start), in the gallery as an MP4 and an animated WebP; the result screen says what
     * the turn measured (the day by the stars within a minute of 23 h 56 min) and plays it; and the bright-star brackets
     * were taken and used, as in every deep-sky session.
     */
    static void earth() throws Exception {
        begin("3 minutes of the Earth's turn");
        minutes(3);
        press("Earth's turn");
        startAndPutDown();
        follow(20 * 60_000L);
        report();
        Monkey.say("  result screen: " + labels());
        SessionController.Result r = Monkey.svc.controller().status().result;
        // the next scenario as the app comes: deep sky
        new Prefs(Monkey.app).setMode(false, false, false);
        if (r == null) {
            Monkey.problem(scenario + ": no result");
            return;
        }
        String log = new com.brandon.nightsky.processing.SessionStore(new File(Monkey.root, r.session)).readLog();
        for (String l : log.split("\n")) {
            if (l.contains("earth's turn") || l.contains("bright stars")) Monkey.say("    log: " + l.replaceFirst("^\\S+ ", ""));
        }
        if (!log.contains("bright stars: a ")) Monkey.problem(scenario + ": no short frames planned");
        if (!log.contains("short frames (1/16 of the exposure)") && !log.contains("none repaired from the short frames")) {
            Monkey.problem(scenario + ": the short frames weren't used");
        }
        if (r.earth == null || !r.earth.isFile()) {
            Monkey.problem(scenario + ": no Earth's turn");
            return;
        }
        if (!r.earthWords.contains("23 h 5")) Monkey.problem(scenario + ": the words: " + r.earthWords);
        Monkey.say("  words: " + r.earthWords);
        if (r.earthVideo == null || FakeMediaStore.file(r.earthVideo) == null) Monkey.problem(scenario + ": the clip isn't in the gallery");
        if (r.earthWebp == null) {
            Monkey.problem(scenario + ": no animated WebP in the gallery");
        } else {
            byte[] w = java.nio.file.Files.readAllBytes(FakeMediaStore.file(r.earthWebp).toPath());
            String head = new String(w, 0, 4, "ISO-8859-1") + new String(w, 8, 8, "ISO-8859-1");
            Monkey.say("  animated WebP: " + w.length / 1024 + " KB, " + head);
            if (!"RIFFWEBPVP8X".equals(head)) Monkey.problem(scenario + ": the WebP starts " + head);
        }
        if (FfmpegVideo.haveFfmpeg()) {
            String[] p = exec("ffprobe", "-v", "error", "-select_streams", "v:0", "-count_frames", "-show_entries",
                    "stream=codec_name,width,height,nb_read_frames", "-of", "csv=p=0", r.earth.getPath()).trim().split(",");
            Monkey.say("  clip: " + Arrays.toString(p) + ", " + r.earth.length() / 1024 + " KB");
            if (p.length < 4 || !"h264".equals(p[0].trim()) || Integer.parseInt(p[3].trim()) != 153) {
                Monkey.problem(scenario + ": the clip is " + Arrays.toString(p));
            }
        }
        if (findLabel("Play it") == null || findLabel("Share as GIF") == null) Monkey.problem(scenario + ": the result screen has no Earth's turn: " + labels());
        shot("earth");
    }

    /**
     * The time lapse (2.5): 10 minutes in its mode, in the comet tails look (choosing the mode moves the length to its own
     * 30 minutes; 10 is among its lengths). The film is in the session's folder: H.264 in a 16:12 shape, a picture for every
     * frame of the night (stretched to 8 seconds: 4 pictures a frame at most) and 0.7 s held at the end; in the gallery; the
     * result screen says what it is and plays it. Then it's made again from the result screen in another look (Trails
     * growing), which replaces the folder's copy and adds a gallery copy; and opened again from the sessions page, the card
     * and its looks are still there.
     */
    static void lapse() throws Exception {
        begin("10 minutes of time lapse, comet tails");
        press("Time lapse");
        Prefs prefs = new Prefs(Monkey.app);
        if (!prefs.timelapse() || prefs.durationMin() != Prefs.LAPSE_DEFAULT_MIN) {
            Monkey.problem(scenario + ": choosing the time lapse: mode " + prefs.timelapse() + ", " + prefs.durationMin() + " min");
        }
        minutes(10);
        press("Comet tails");
        try {
            startAndPutDown();
            follow(30 * 60_000L);
            report();
        } finally {
            // the next scenario as the app comes: deep sky
            prefs.setMode(false, false, false);
            prefs.setLapseStyle("sky");
        }
        Monkey.say("  result screen: " + labels());
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null) {
            Monkey.problem(scenario + ": no result");
            return;
        }
        com.brandon.nightsky.processing.SessionStore st = new com.brandon.nightsky.processing.SessionStore(new File(Monkey.root, r.session));
        String log = st.readLog();
        for (String l : log.split("\n")) if (l.contains("time lapse")) Monkey.say("    log: " + l.replaceFirst("^\\S+ ", ""));
        int units = 0;
        for (com.brandon.nightsky.processing.UnitRecord u : st.readUnits()) if (!u.disturbed) units++;
        if (r.lapse == null || !r.lapse.isFile()) {
            Monkey.problem(scenario + ": no time lapse (" + units + " frames)");
            return;
        }
        if (!"comet".equals(r.lapseStyle)) Monkey.problem(scenario + ": the look is " + r.lapseStyle);
        Monkey.say("  words: " + r.lapseWords);
        if (!r.lapseWords.contains("times faster") || !r.lapseWords.contains("comet tails")) Monkey.problem(scenario + ": the words: " + r.lapseWords);
        if (!"developed".equals(st.state())) Monkey.problem(scenario + ": the session is " + st.state());
        if (r.lapseVideo == null || FakeMediaStore.file(r.lapseVideo) == null) Monkey.problem(scenario + ": the time lapse isn't in the gallery");
        lapseClip(r.lapse, units);
        if (findLabel("Play it") == null || findLabel("Share video") == null || findLabel("Trails growing") == null) {
            Monkey.problem(scenario + ": the result screen has no time lapse card: " + labels());
        }
        shot("lapse");

        // made again in another look, from the result screen
        android.net.Uri first = r.lapseVideo;
        press("Trails growing");
        lapseMade(r, "trails");
        SessionController.Status after = Monkey.svc.controller().status();
        Monkey.say("  made again: " + after.headline + " / " + after.detail);
        if (after.result != r || !"trails".equals(r.lapseStyle) || !r.lapse.isFile()) {
            Monkey.problem(scenario + ": made again: " + r.lapseStyle + ", " + after.headline + " / " + after.detail);
        }
        if (r.lapseVideo == null || r.lapseVideo.equals(first)) Monkey.problem(scenario + ": made again, no new gallery copy");
        if (!"Your time lapse is ready".equals(after.headline)) Monkey.problem(scenario + ": made again, it says " + after.headline);
        lapseClip(r.lapse, units);
        if (new File(r.lapse.getParentFile(), r.name + "_timelapse.part.mp4").exists()) Monkey.problem(scenario + ": the part made is left behind");
        shot("lapse-again");

        // opened again from the sessions page: the card, its looks (the frames are kept)
        Monkey.idle();
        Monkey.svc.controller().openSession(new File(Monkey.root, r.session));
        until("the session opened again", new Cond() {
            @Override
            public boolean ok(SessionController.Status s) {
                return s.phase == SessionController.Phase.DONE && s.result != null && s.result != r;
            }
        }, 180_000L);
        run(1500);
        SessionController.Result o = Monkey.svc.controller().status().result;
        if (o.lapse == null || !o.lapse.equals(r.lapse) || !"trails".equals(o.lapseStyle) || !String.valueOf(r.lapseVideo).equals(String.valueOf(o.lapseVideo))) {
            Monkey.problem(scenario + ": opened again, the time lapse is " + o.lapse + " (" + o.lapseStyle + ", " + o.lapseVideo + ")");
        }
        if (!o.lapseFrames) Monkey.problem(scenario + ": opened again, its frames aren't offered for another look");
        if (findLabel("Play it") == null || findLabel("Sky turning") == null) Monkey.problem(scenario + ": opened again, no time lapse card: " + labels());
        Monkey.say("  opened again from the sessions page: " + labels());
        // a look made from the frames as they're kept (their defective pixels found again)
        press("Sky turning");
        lapseMade(o, "sky");
        after = Monkey.svc.controller().status();
        Monkey.say("  from the kept frames: " + after.headline + " / " + after.detail);
        if (!"sky".equals(o.lapseStyle) || o.lapseSource == null) Monkey.problem(scenario + ": from the kept frames: " + o.lapseStyle + ", " + after.detail);
        lapseClip(o.lapse, units);
        shot("lapse-reopened");
    }

    /** Until the time lapse asked for on the result screen is made in {@code style} (or making it ended otherwise). */
    static void lapseMade(final SessionController.Result r, final String style) throws Exception {
        until("the time lapse made", new Cond() {
            @Override
            public boolean ok(SessionController.Status s) {
                return s.phase == SessionController.Phase.FAILED || (s.phase == SessionController.Phase.DONE
                        && (style.equals(r.lapseStyle) || s.headline.equals("No time lapse") || s.headline.equals("Cancelled")));
            }
        }, 20 * 60_000L);
        run(1500);
    }

    /** A time lapse's film: H.264, its pictures as its night's {@code units} frames make them. */
    static void lapseClip(File f, int units) throws Exception {
        if (!FfmpegVideo.haveFfmpeg()) return;
        String[] p = exec("ffprobe", "-v", "error", "-select_streams", "v:0", "-count_frames", "-show_entries",
                "stream=codec_name,width,height,nb_read_frames", "-of", "csv=p=0", f.getPath()).trim().split(",");
        Monkey.say("  film: " + Arrays.toString(p) + ", " + f.length() / 1024 + " KB, " + units + " frames of the night");
        int want = Math.max(units, Math.min(units * 4, 240)) + 21;
        if (p.length < 4 || !"h264".equals(p[0].trim()) || Integer.parseInt(p[3].trim()) != want) {
            Monkey.problem(scenario + ": the film is " + Arrays.toString(p) + ", " + want + " pictures expected");
        }
    }

    /**
     * The photo's video (1.8) when there's none to put in: a phone without a video encoder for it, the video off in
     * Advanced settings, the encoder failing part way, and the video skipped from the developing screen. Each time the
     * photo is saved as before, a plain JPEG, and the session's log says why.
     */
    static void video() throws Exception {
        begin("1 minute on a phone with no video encoder");
        minutes(1);
        Mp4Writer.factory = phoneEncoders; // Android's own, and Robolectric lists no encoders
        try {
            startAndPutDown();
            follow(15 * 60_000L);
        } finally {
            Mp4Writer.factory = FfmpegVideo.FACTORY;
        }
        report();
        videoCheck(false, "decision: the photo saved without its video: the phone has no video encoder for ");

        begin("1 minute with the photo's video off in Advanced settings");
        minutes(1);
        setVideo(false);
        try {
            startAndPutDown();
            follow(15 * 60_000L);
            report();
            videoCheck(false, "decision: the photo saved without its video (off in Advanced settings)");
        } finally {
            Monkey.idle();
            run(500);
            setVideo(true);
        }

        begin("1 minute, the video's encoder failing part way");
        minutes(1);
        int opened = FfmpegVideo.opened;
        FfmpegVideo.failAfter = 30;
        try {
            startAndPutDown();
            follow(15 * 60_000L);
        } finally {
            FfmpegVideo.failAfter = -1;
        }
        report();
        if (FfmpegVideo.opened != opened + 1) {
            Monkey.problem(scenario + ": the video's encoder was opened " + (FfmpegVideo.opened - opened) + " times, not once");
        }
        videoCheck(false, "decision: the photo saved without its video, making it failed: ");

        begin("1 minute, the video skipped from the developing screen");
        minutes(1);
        startAndPutDown();
        until("the photo's video being made", new Cond() {
            @Override
            public boolean ok(SessionController.Status st) {
                return st.phase == SessionController.Phase.DEVELOPING && st.detail.startsWith("Making the photo's video");
            }
        }, 15 * 60_000L);
        // the screen catches up with the status (it looks four times a second)
        for (int k = 0; k < 40 && findLabel("Skip the video") == null; k++) run(100);
        Monkey.say("  developing screen: " + labels());
        press("Skip the video");
        follow(15 * 60_000L);
        report();
        videoCheck(false, "decision: the photo saved without its video, cancelled while it was being made");
    }

    /** The photo's video setting (Advanced settings) as {@code on}. */
    static void setVideo(boolean on) throws Exception {
        if (new Prefs(Monkey.app).photoVideo() == on) return;
        if (findLabel("Save each photo with a few") == null) press("Advanced");
        press("Save each photo with a few");
        if (new Prefs(Monkey.app).photoVideo() != on) Monkey.problem(scenario + ": the photo's video didn't turn " + (on ? "on" : "off"));
    }

    /** A sky reading (how dark it is), from the home screen's Advanced section. */
    static void reading() throws Exception {
        begin("a sky reading");
        if (findLabel("Sky reading") == null) press("Advanced");
        press("Sky reading");
        hold(1500);
        putDown();
        follow(10 * 60_000L);
        SessionController.Status st = Monkey.svc.controller().status();
        Monkey.say("  reading: " + (st.reading != null ? st.reading.headline : "none"));
        Monkey.say("  screen: " + labels());
    }

    /**
     * Keep meteors, chosen in the settings: two bright meteors cross the picture during a 3-minute session. Both must
     * be in the session's meteor list, kept, and on the session report.
     */
    static void meteors() throws Exception {
        begin("3 minutes with Keep meteors chosen; two bright meteors cross the picture");
        minutes(3);
        if (findLabel("Keep meteors") == null) press("Advanced");
        press("Keep meteors");
        startAndPutDown();
        untilFrames(2);
        SimCamera cam = SimCamera.get();
        double now = (SystemClock.elapsedRealtimeNanos() - cam.t0Ns) / 1e9;
        // beyond the frames already drawn: the app keeps one capture waiting behind the one exposing, and a frame is
        // drawn when it's asked for, so a meteor sooner than two frames ahead (32 s) can miss the picture
        cam.meteor(now + 40, 0.45, 0.40, 25, 9, 0.6, -1.5);
        cam.meteor(now + 75, 0.30, 0.65, 200, 12, 0.5, -1.0);
        follow(20 * 60_000L);
        report();
        videoCheck(true, null); // the kept meteors drawn in from their frames
        File[] ss = Monkey.root.listFiles();
        File d = null;
        if (ss != null && ss.length > 0) {
            Arrays.sort(ss);
            d = ss[ss.length - 1];
        }
        File csv = d == null ? null : new File(d, "meteors.csv");
        List<String> rows = new ArrayList<String>();
        if (csv != null && csv.exists()) {
            BufferedReader r = new BufferedReader(new FileReader(csv));
            String line;
            while ((line = r.readLine()) != null) rows.add(line);
            r.close();
        }
        for (String row : rows) Monkey.say("  meteors.csv | " + row);
        int kept = 0;
        for (int k = 1; k < rows.size(); k++) {
            String[] c = rows.get(k).split(",", -1);
            if (c.length > 17 && c[17].equals("1")) kept++;
        }
        if (rows.size() != 3 || kept != 2) Monkey.problem(scenario + ": " + (rows.size() - 1) + " meteors in meteors.csv, " + kept + " kept (2 of 2 wanted)");
        String rep = d == null ? "" : read(new File(d, "report.json"));
        if (!rep.contains("\"meteors\"") || !rep.contains("All kept in the picture")) Monkey.problem(scenario + ": the report has no kept meteors");
        // and the table, in Documents/NightSky for Excel
        String log = d == null ? "" : read(new File(d, "log.txt"));
        if (!log.contains("meteors: the list saved in Documents/NightSky as ")) Monkey.problem(scenario + ": the meteor table wasn't saved");
        // the meteor highlights (3.6): the kept meteors cut out of the photo, a tile each, and on the result screen to share
        File reel = null;
        File[] fs = d == null ? null : d.listFiles();
        if (fs != null) for (File x : fs) if (x.getName().endsWith("_meteors.jpg")) reel = x;
        String reelLine = "";
        for (String l : log.split("\n")) if (l.contains("Meteor highlights: ") || l.contains("no meteor highlights") || l.contains("no Meteor highlights")) reelLine = l.trim();
        Monkey.say("  highlights: " + (reel == null ? "no picture" : reel.getName() + ", " + reel.length() + " bytes") + " | " + reelLine);
        if (reel == null || !reelLine.contains("2 tiles")) Monkey.problem(scenario + ": no meteor highlights of the 2 kept meteors (" + reelLine + ")");
        else if (reelLine.contains("in the gallery as") && findLabel("Share the meteors") == null) {
            Monkey.problem(scenario + ": the result screen has no Share the meteors");
        }
        Monkey.idle();
        run(500);
        // as the app comes again
        if (findLabel("Take them out") == null) press("Advanced");
        press("Take them out");
    }

    /**
     * A new phone's first two nights (1.7): nothing learned yet. The first night is 1.3 magnitudes hazy all session:
     * the sky check names the haze against what the camera's specs say a clear sky gives, and the hazy night isn't
     * learned as the clear one. The second night is clear: it reads clear against the specs too, and is learned as the
     * clear night the next check compares with.
     */
    static void haze() throws Exception {
        begin("a new phone's first night, 1.3 magnitudes of haze all session");
        // nothing learned about a clear night yet (other scenarios in the run may have taught it one)
        android.content.SharedPreferences sp = Monkey.app.getSharedPreferences("nightsky", android.content.Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor ed = sp.edit();
        for (String k : sp.getAll().keySet()) if (k.startsWith("zp|")) ed.remove(k);
        ed.commit();
        minutes(1);
        SimCamera.get().transparency = 0.3;
        try {
            startAndPutDown();
            follow(15 * 60_000L);
        } finally {
            SimCamera.get().transparency = 1;
        }
        report();
        String log = read(new File(newestSession(), "log.txt"));
        if (!log.contains("note clouds: Some haze: stars about ") || !log.contains("dimmer than this camera's specs say a clear sky gives")) {
            Monkey.problem(scenario + ": the first night's sky check didn't name the haze against the camera's specs");
        }
        if (!log.contains("clear sky from the camera's specs: zero point ")) Monkey.problem(scenario + ": no clear-sky estimate in the log");
        if (!log.contains("clear night zero point ") || !log.contains("(the camera's specs: no clear night measured yet)")) {
            Monkey.problem(scenario + ": the hazy night was learned as the clear one");
        }

        begin("the second night, clear");
        minutes(1);
        startAndPutDown();
        follow(15 * 60_000L);
        report();
        log = read(new File(newestSession(), "log.txt"));
        if (!log.contains("ok clouds: Clear sky: ") || !log.contains("going by the camera's specs until a clear night is measured")) {
            Monkey.problem(scenario + ": the second night didn't read clear against the camera's specs");
        }
        if (!log.contains("learned for the next check: ") || log.contains("(the camera's specs: no clear night measured yet)")) {
            Monkey.problem(scenario + ": the clear night wasn't learned as the one to compare with");
        }
    }

    /** The newest session's folder (null if none). */
    static File newestSession() {
        File[] ss = Monkey.root.listFiles();
        if (ss == null || ss.length == 0) return null;
        Arrays.sort(ss);
        return ss[ss.length - 1];
    }

    static String read(File f) throws Exception {
        if (f == null || !f.exists()) return "";
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8");
    }

    /** Clouds over everything for three frames. */
    static void clouds() throws Exception {
        begin("3 minutes, clouds (a quarter of the light) over frames 3 to 5");
        minutes(3);
        startAndPutDown();
        untilFrames(2);
        SimCamera.get().transparency = 0.25;
        untilFrames(5);
        SimCamera.get().transparency = 1;
        follow(15 * 60_000L);
        report();
    }

    /** Not enough free storage for the session. */
    static void storage() throws Exception {
        begin("not enough free storage");
        ShadowStatFs.registerStats("/", 16_000_000, 40_000, 40_000);
        startAndPutDown();
        follow(5 * 60_000L);
        Monkey.say("  screen: " + labels());
        ShadowStatFs.registerStats("/", 16_000_000, 10_000_000, 10_000_000);
        report();
    }

    /** One minute, then "Add 5 minutes" from the result. */
    static void more() throws Exception {
        begin("1 minute, then 5 more added from the result");
        minutes(1);
        startAndPutDown();
        follow(15 * 60_000L);
        Monkey.say("  result screen: " + labels());
        View add = findLabel("Add 5 minutes");
        if (add == null) add = findLabel("Add");
        if (add == null) {
            Monkey.problem(scenario + ": no way to add minutes on the result: " + labels());
            return;
        }
        press(Monkey.label(add));
        hold(1500);
        putDown();
        follow(20 * 60_000L);
        report();
    }

    /**
     * Tonight's plan: a 1-minute session at a set time 2.5 minutes from now (only if clear), armed from the
     * widget's link. The start alarm wakes the service, the session runs by itself with the phone lying
     * screen-down, and how it went goes back into the plan: done with its photo, the plan over, the morning
     * summary set.
     */
    static void plan() throws Exception {
        begin("tonight's plan: a 1-minute session at a set time, armed, then started by its alarm");
        makePlan(150_000L);
        if (!armPlan()) return;
        putDown();
        if (!fireStart()) return;
        follow(15 * 60_000L);
        report();
        run(3000);
        NightPlan p = Plans.load(Monkey.app);
        NightPlan.Item it = p.items.get(0);
        Monkey.say("  plan: armed " + p.armed + ", " + it.what() + ": " + it.state + ", " + it.outcome + (it.photo.isEmpty() ? "" : ", photo " + new File(it.photo).getName()));
        for (String l : p.log) Monkey.say("  plan | " + l);
        if (p.armed) Monkey.problem(scenario + ": the plan is still armed after its only session");
        if (it.state != NightPlan.State.DONE) Monkey.problem(scenario + ": the plan's session ended " + it.state + ": " + it.outcome);
        if (it.photo.isEmpty() || it.session.isEmpty()) Monkey.problem(scenario + ": the plan didn't keep the session's photo");
        if (alarm(PlanReceiver.ACTION_START) != null) Monkey.problem(scenario + ": a start alarm is still set");
        if (alarm(PlanReceiver.ACTION_MORNING) == null) Monkey.problem(scenario + ": no morning summary alarm");
        Monkey.idle();
    }

    /**
     * The plan's session under clouds (only if clear): it doesn't start, the plan tries again 10 minutes later,
     * then it's cancelled from the notification's button.
     */
    static void plancloudy() throws Exception {
        begin("tonight's plan under clouds: it waits to try again, then is cancelled");
        makePlan(150_000L);
        if (!armPlan()) return;
        putDown();
        SimCamera.get().transparency = 0.03;
        try {
            if (!fireStart()) return;
            follow(15 * 60_000L);
        } finally {
            SimCamera.get().transparency = 1;
        }
        run(3000);
        NightPlan p = Plans.load(Monkey.app);
        NightPlan.Item it = p.items.get(0);
        ShadowAlarmManager.ScheduledAlarm again = alarm(PlanReceiver.ACTION_START);
        Monkey.say("  " + clock() + ": " + outcome() + "; plan: armed " + p.armed + ", " + it.state + ": " + it.outcome + "; next alarm in "
                + (again == null ? "none" : String.format(Locale.US, "%.1f min", (again.triggerAtTime - System.currentTimeMillis()) / 60_000.0)));
        if (it.state != NightPlan.State.WAITING) Monkey.problem(scenario + ": under clouds the plan's session is " + it.state + ": " + it.outcome);
        if (again == null || Math.abs(again.triggerAtTime - it.nextTryMs) > 1000) Monkey.problem(scenario + ": no start alarm for the next try");
        if (rigOpen()) Monkey.problem(scenario + ": the camera is open while the plan waits");
        Monkey.app.startService(new Intent(Monkey.app, CaptureService.class).setAction(CaptureService.ACTION_CANCEL_PLAN));
        run(2000);
        p = Plans.load(Monkey.app);
        it = p.items.get(0);
        Monkey.say("  " + clock() + ": cancelled: armed " + p.armed + ", " + it.state + ": " + it.outcome);
        for (String l : p.log) Monkey.say("  plan | " + l);
        if (p.armed || it.state != NightPlan.State.CANCELLED) Monkey.problem(scenario + ": cancelling left the plan " + (p.armed ? "armed" : "") + " " + it.state);
        if (alarm(PlanReceiver.ACTION_START) != null) Monkey.problem(scenario + ": a start alarm is still set after cancelling");
        Monkey.idle();
    }

    /**
     * Half an hour with the lens's focus drifting as the night cools (0.5 diopters between minutes 8 and 20): the
     * stars swell, the focus watch notices, and a two-frame check between frames finds the focus again.
     */
    static void drift() throws Exception {
        begin("30 minutes, the focus drifts 0.5 D between minutes 8 and 20");
        minutes(30);
        startAndPutDown();
        untilPhase(SessionController.Phase.CAPTURING);
        SimCamera cam = SimCamera.get();
        double f0 = cam.bestFocus;
        long t0 = SystemClock.elapsedRealtime(), end = t0 + 45 * 60_000L;
        try {
            while (SystemClock.elapsedRealtime() < end) {
                step();
                double min = (SystemClock.elapsedRealtime() - t0) / 60_000.0;
                cam.bestFocus = f0 + 0.5 * Math.max(0, Math.min(1, (min - 8) / 12));
                SessionController.Phase ph = Monkey.svc.controller().status().phase;
                if (ph != SessionController.Phase.CAPTURING && ph != SessionController.Phase.PAUSED) break;
            }
            Monkey.say(String.format(Locale.US, "  %s: capture over, the sharpest focus now %.2f", clock(), cam.bestFocus));
            follow(20 * 60_000L);
        } finally {
            cam.bestFocus = f0;
        }
        report();
    }

    // ---- the camera check (indoors, the lens against a table) and capture sessions renewed before a stop ----

    /** The check on a covered camera that does everything right. */
    static void check() throws Exception {
        begin("the camera check: covered, a camera that does everything right");
        forgetCamera();
        SimCamera.get().covered = true;
        runCheck();
    }

    /** The check on a camera that stops after 63 frames in a row until it gets a new capture session (the Pixel bug). */
    static void checkstall() throws Exception {
        begin("the camera check: covered, a camera that stops after 63 in a row (a new capture session gets it going)");
        forgetCamera();
        SimCamera.get().covered = true;
        SimCamera.get().stallAfter = 63;
        runCheck();
    }

    /** The same, but only opening the camera again gets it going. */
    static void checkreopen() throws Exception {
        begin("the camera check: covered, a camera that stops after 63 in a row until it is opened again");
        forgetCamera();
        SimCamera.get().covered = true;
        SimCamera.get().stallAfter = 63;
        SimCamera.get().stallReopen = true;
        runCheck();
    }

    /** The check with light reaching the sensor all along: it waits, then goes on without the dark. */
    static void checklit() throws Exception {
        begin("the camera check: never covered (room light reaches the sensor)");
        forgetCamera();
        SimCamera.get().lightPerS = 400;
        runCheck();
    }

    /** The check started with the camera uncovered, covered 8 seconds later. */
    static void checkcover() throws Exception {
        begin("the camera check: started uncovered, covered 8 s later");
        forgetCamera();
        SimCamera cam = SimCamera.get();
        cam.lightPerS = 400;
        openCheck();
        press("Start");
        run(8000);
        Monkey.say("  " + clock() + ": covered");
        cam.lightPerS = 0;
        cam.covered = true;
        untilCheckDone(10 * 60_000L);
        reportCheck();
    }

    /** The check on a camera that cuts long exposures to 4 seconds: sessions then plan with 4 from the start. */
    static void checkclamp() throws Exception {
        begin("the camera check: covered, a camera that cuts exposures to 4 seconds; then a 3-minute session");
        forgetCamera();
        SimCamera.get().covered = true;
        SimCamera.get().maxExposureNs = 4_000_000_000L;
        runCheck();
        // a session after it: planned with 4-second exposures from the start
        SimCamera cam = SimCamera.get();
        cam.covered = false;
        backHome();
        minutes(3);
        startAndPutDown();
        follow(20 * 60_000L);
        report();
        forgetCamera();
    }

    /** The check stopped part way by the person: nothing saved, the camera let go. */
    static void checkstop() throws Exception {
        begin("the camera check: stopped by hand during the run");
        forgetCamera();
        SimCamera.get().covered = true;
        openCheck();
        press("Start");
        run(20_000);
        press("Stop");
        run(2000);
        Monkey.say("  stopped: check " + (Monkey.field(Monkey.a, "cameraCheck") == null ? "gone" : "STILL THERE") + "; facts saved: "
                + !new Prefs(Monkey.app).cameraFacts("0").isEmpty() + "; " + screenTexts());
        if (!new Prefs(Monkey.app).cameraFacts("0").isEmpty()) Monkey.problem(scenario + ": a stopped check saved its findings");
        backHome();
        // a session right after: the camera is free
        SimCamera.get().covered = false;
        minutes(1);
        startAndPutDown();
        follow(15 * 60_000L);
        report();
    }

    /** A short session, then Share the log from its report; then from the sessions page (the log copied from its folder). */
    static void sharelog() throws Exception {
        begin("1 minute, then Share the log from its report, and again from the sessions page");
        minutes(1);
        startAndPutDown();
        follow(10 * 60_000L);
        Monkey.drainActivities();
        press("Session report");
        press("Share the log");
        shared("from the result", "plan:", "report:");
        press("Close");
        press("New photo");
        run(1000);
        press("Sessions");
        run(1500);
        press("Open");
        follow(5 * 60_000L);
        press("Session report");
        press("Share the log");
        run(1500);
        shared("from the sessions page", "plan:", "report:");
        press("Close");
        press("Sessions");
        run(500);
        backHome();
        // a session that can't start (the camera fails as it opens, twice): its failure screen shares what was logged
        SimCamera.get().failOpen = "the camera hit an error (code 4)";
        SimCamera.get().failOpenAgain = 1;
        startAndPutDown();
        follow(5 * 60_000L);
        expect("code 4");
        expect("the session failed");
        Monkey.say("  failed screen: " + labels());
        press("Share the log");
        shared("from the failure screen", "failed: ", "code 4");
        press("OK");
    }

    /** The share sheet the last tap opened: a text file, readable by the app it goes to, with the session's log in it. */
    static void shared(String where, String... has) throws Exception {
        Intent ch = Shadows.shadowOf(Monkey.a).getNextStartedActivity();
        Intent i = ch == null ? null : (Intent) ch.getParcelableExtra(Intent.EXTRA_INTENT);
        android.net.Uri u = i == null ? null : (android.net.Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
        String text = "";
        if (u != null) {
            java.io.InputStream in = Monkey.app.getContentResolver().openInputStream(u);
            if (in != null) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                in.close();
                text = bo.toString("UTF-8");
            }
        }
        boolean ok = i != null && Intent.ACTION_SEND.equals(i.getAction()) && "text/plain".equals(i.getType()) && u != null
                && (i.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
        for (String h : has) ok &= text.contains(h);
        Monkey.say(String.format(Locale.US, "  shared %s: %s, %s, %d characters%s", where, ch == null ? "nothing" : String.valueOf(ch.getAction()),
                u, text.length(), ok ? "" : " (NOT THE LOG)"));
        if (text.length() < 800) for (String l : text.split("\n")) Monkey.say("    | " + l);
        if (!ok) Monkey.problem(scenario + ": Share the log " + where + " didn't share the log");
    }

    /** A session on a camera that stops after 20 captures in a row, nothing learned: the watchdog finds it, then renewals. */
    static void stoplearn() throws Exception {
        begin("10 minutes, the camera stops after 20 captures in a row, nothing learned yet");
        forgetCamera();
        SimCamera.get().stallAfter = 20;
        minutes(10);
        startAndPutDown();
        follow(30 * 60_000L);
        report();
        Prefs pr = new Prefs(Monkey.app);
        Monkey.say("  learned: renew after " + pr.renewAfter("0") + " (" + pr.renewHow("0") + ")");
        if (pr.renewAfter("0") != 17) Monkey.problem(scenario + ": learned renew after " + pr.renewAfter("0") + ", not 17");
        forgetCamera();
    }

    /** A session on a camera whose stop the check found: renewed before it, the camera never stops. */
    static void renewknown() throws Exception {
        begin("5 minutes, the camera stops after 18 in a row, known: renewed every 15");
        forgetCamera();
        new Prefs(Monkey.app).noteRenew("0", 15, "session");
        SimCamera.get().stallAfter = 18;
        minutes(5);
        startAndPutDown();
        follow(20 * 60_000L);
        report();
        forgetCamera();
    }

    /**
     * A camera whose check found a stop after 33 in a row (renewals planned every 30) but that stops after 20 with a
     * night's long frames: the first stop makes the renewals sooner, and there's no second.
     */
    static void renewsooner() throws Exception {
        begin("10 minutes, renewals planned every 30, but the camera stops after 20 in a row");
        forgetCamera();
        new Prefs(Monkey.app).noteRenew("0", 30, "session");
        SimCamera.get().stallAfter = 20;
        minutes(10);
        startAndPutDown();
        follow(30 * 60_000L);
        report();
        Prefs pr = new Prefs(Monkey.app);
        Monkey.say("  learned: renew after " + pr.renewAfter("0") + " (" + pr.renewHow("0") + ")");
        if (pr.renewAfter("0") != 17) Monkey.problem(scenario + ": learned renew after " + pr.renewAfter("0") + ", not 17");
        int stalls = Integer.parseInt(newestProps().getProperty("capture.stalls", "-1"));
        if (stalls != 1) Monkey.problem(scenario + ": " + stalls + " stalls, not 1");
        forgetCamera();
    }

    /** The same, renewing by opening the camera again. */
    static void renewreopen() throws Exception {
        begin("5 minutes, the camera stops after 18 since it was opened, known: reopened every 15");
        forgetCamera();
        new Prefs(Monkey.app).noteRenew("0", 15, "reopen");
        SimCamera.get().stallAfter = 18;
        SimCamera.get().stallReopen = true;
        minutes(5);
        startAndPutDown();
        follow(20 * 60_000L);
        report();
        forgetCamera();
    }

    /** A camera whose fresh capture sessions don't come up: the renewal opens it again instead, and from then on. */
    static void renewfail() throws Exception {
        begin("5 minutes, renewed every 15, but the first new capture session fails to come up");
        forgetCamera();
        new Prefs(Monkey.app).noteRenew("0", 15, "session");
        SimCamera cam = SimCamera.get();
        minutes(5);
        startAndPutDown();
        untilPhase(SessionController.Phase.CAPTURING);
        cam.failOpen = "the camera refused the RAW stream";
        follow(20 * 60_000L);
        report();
        Prefs pr = new Prefs(Monkey.app);
        Monkey.say("  learned: renew after " + pr.renewAfter("0") + " (" + pr.renewHow("0") + ")");
        forgetCamera();
    }

    /** Forgets what earlier scenarios taught the app about the camera (exposures, stops, the check's findings). */
    static void forgetCamera() throws Exception {
        android.content.SharedPreferences sp = (android.content.SharedPreferences) Monkey.field(new Prefs(Monkey.app), "sp");
        android.content.SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) {
            if (k.startsWith("verifiedExp|") || k.startsWith("clampedExp|") || k.startsWith("clampDelivered|") || k.startsWith("renewAfter|")
                    || k.startsWith("renewHow|") || k.startsWith("cameraFacts|")) e.remove(k);
        }
        e.remove("checkOffered");
        e.commit();
    }

    static void backHome() throws Exception {
        for (int k = 0; k < 5 && ((Integer) Monkey.field(Monkey.a, "page")) != 0; k++) {
            Monkey.a.onBackPressed();
            run(300);
        }
    }

    /** The check's page: from the home screen's offer if it's there, else Advanced settings. */
    static void openCheck() throws Exception {
        backHome();
        Shots.call(Monkey.a, "showHome", new Class<?>[0]);
        run(300);
        if (findLabel("Check the camera") != null) {
            press("Check the camera");
        } else {
            if (findLabel("Camera check") == null) press("Advanced");
            press("Camera check");
        }
    }

    static void runCheck() throws Exception {
        openCheck();
        press("Start");
        untilCheckDone(10 * 60_000L);
        reportCheck();
    }

    /** Runs until the check is over, saying each step it reaches. */
    static void untilCheckDone(long maxMs) throws Exception {
        long end = SystemClock.elapsedRealtime() + maxMs;
        String last = "";
        while (SystemClock.elapsedRealtime() < end) {
            step();
            Object cc = Monkey.field(Monkey.a, "cameraCheck");
            if (cc == null) {
                run(1000);
                return;
            }
            Object f = Shots.field(cc, "f");
            String now = Shots.field(cc, "step") + ", " + Shots.field(f, "runDone") + " of " + Shots.field(cc, "runTarget")
                    + " in the run, " + Shots.field(f, "stops") + " stops";
            if (!now.equals(last) && (!now.startsWith(last.split(",")[0]) || !Shots.field(f, "stops").toString().equals(stopsOf(last)))) {
                Monkey.say("  " + clock() + ": " + now);
            }
            last = now;
        }
        Monkey.problem(scenario + ": the check was still running after " + maxMs / 60000 + " min");
    }

    static String stopsOf(String s) {
        int k = s.lastIndexOf(", ");
        return k < 0 ? "" : s.substring(k + 2).replace(" stops", "");
    }

    /** What the check showed and saved, and what the simulated camera did. */
    static void reportCheck() throws Exception {
        shot("check");
        Monkey.say("  screen: " + screenTexts());
        Prefs pr = new Prefs(Monkey.app);
        CameraFacts f = CameraFacts.parse(pr.cameraFacts("0"));
        Monkey.say("  saved for sessions: renew after " + pr.renewAfter("0") + " (" + pr.renewHow("0") + "), exposure verified "
                + pr.verifiedExposureNs("0") / 1e9 + " s, cut to " + pr.clampDeliveredNs("0") / 1e9 + " s");
        if (f == null) {
            Monkey.say("  no findings saved");
        } else {
            for (String l : f.text().split("\n")) Monkey.say("  | " + l);
        }
        SimCamera cam = SimCamera.get();
        Monkey.say(String.format(Locale.US, "  camera: %d opens, %d captures, %d delivered, %d failed, %d lost, %d aborted", cam.opens,
                cam.captures, cam.delivered, cam.failedShots, cam.lostShots, cam.aborted));
        for (String e : cam.events) Monkey.say("    cam " + e);
    }

    /** Every text on the screen, in order. */
    static String screenTexts() throws Exception {
        List<String> out = new ArrayList<String>();
        texts(Monkey.a.findViewById(android.R.id.content), out);
        StringBuilder b = new StringBuilder();
        for (String t : out) b.append(b.length() > 0 ? " | " : "").append(t);
        return b.toString();
    }

    static void texts(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof android.widget.TextView) {
            CharSequence t = ((android.widget.TextView) v).getText();
            if (t != null && t.length() > 0) out.add(t.toString().replace('\n', ' '));
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), out);
        }
    }

    /** Tonight's plan with one 1-minute session at a set time {@code inMs} from now, only if clear, saved. */
    static NightPlan.Item makePlan(long inMs) {
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        Tonight t = Tonight.compute(place.latDeg, place.lonDeg, now, zone, Forecasts.cached(Monkey.app, place.latDeg, place.lonDeg), Double.NaN);
        NightPlan p = new NightPlan();
        p.night = Plans.planningNight(now, t, zone);
        p.createdMs = now;
        p.zone = zone;
        p.latDeg = place.latDeg;
        p.lonDeg = place.lonDeg;
        p.minBatteryPct = 10;
        NightPlan.Item it = new NightPlan.Item();
        it.rule = NightPlan.Rule.CLOCK;
        it.clockMs = now + inMs;
        it.durationSec = 60;
        it.onlyIfClear = true;
        p.add(it);
        Plans.save(Monkey.app, p);
        return it;
    }

    /** Arms the saved plan the way the widget's "arm" link does (the app opened on it); false if no start alarm came of it. */
    static boolean armPlan() throws Exception {
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        int dialogs = ShadowDialog.getShownDialogs().size();
        reopen(new Intent(Monkey.app, MainActivity.class).setAction(MainActivity.ACTION_LAUNCH).setData(MainActivity.launchUri("armplan"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), null);
        String d = Monkey.answerDialogs(dialogs, 1);
        run(1000);
        ShadowAlarmManager.ScheduledAlarm a = alarm(PlanReceiver.ACTION_START);
        Monkey.say("  " + clock() + ": armed from the widget" + (d.isEmpty() ? "" : ", dialog: " + d) + " -> " + Monkey.signature()
                + "; start alarm " + (a == null ? "none" : String.format(Locale.US, "in %.0f s%s", (a.triggerAtTime - System.currentTimeMillis()) / 1000.0,
                a.getAlarmClockInfo() != null ? " (an alarm clock)" : "")));
        if (a == null) Monkey.problem(scenario + ": arming the plan set no start alarm: " + outcome());
        return a != null;
    }

    /** Waits (the phone left alone) until the start alarm is due, then delivers it as Android would. */
    static boolean fireStart() throws Exception {
        ShadowAlarmManager.ScheduledAlarm a = alarm(PlanReceiver.ACTION_START);
        if (a == null) {
            Monkey.problem(scenario + ": no start alarm to wait for");
            return false;
        }
        long end = System.currentTimeMillis() + 10 * 60_000L;
        while (System.currentTimeMillis() < a.triggerAtTime && System.currentTimeMillis() < end) step();
        Monkey.say("  " + clock() + ": the start alarm goes off");
        new PlanReceiver().onReceive(Monkey.app, new Intent(PlanReceiver.ACTION_START));
        run(500);
        return true;
    }

    /** The alarm set for one of the plan's receiver actions, or null. */
    static ShadowAlarmManager.ScheduledAlarm alarm(String action) {
        AlarmManager am = (AlarmManager) Monkey.app.getSystemService(Context.ALARM_SERVICE);
        for (ShadowAlarmManager.ScheduledAlarm s : Shadows.shadowOf(am).getScheduledAlarms()) {
            if (s.operation == null) continue;
            Intent i = Shadows.shadowOf(s.operation).getSavedIntent();
            if (i != null && action.equals(i.getAction())) return s;
        }
        return null;
    }

    // ---- the photo's video (1.8) ----

    /** The app's own video encoders (the phone's MediaCodec: Robolectric lists none), for the scenario without one. */
    static VideoEncoder.Factory phoneEncoders;

    /**
     * The photo's video after a session (1.8). {@code want}: the result has its video, kept in the session's folder; the
     * photo is in the gallery as name.MP.jpg, a Motion Photo with that video inside right after the photo, where
     * Google Photos looks for it; the photo still decodes and has its EXIF block; the video is H.264 in the photo's
     * shape with the frames its timeline gives, ending on the photo; "Play its video" plays it where the photo is; and
     * opened again from the sessions page, it's there to play. Else: a plain name.jpg, no video kept or offered, and
     * the log line {@code why}.
     */
    static void videoCheck(boolean want, String why) throws Exception {
        SessionController.Status st = Monkey.svc.controller().status();
        SessionController.Result r = st.result;
        if (st.phase != SessionController.Phase.DONE || r == null || r.jpeg == null) {
            Monkey.problem(scenario + ": no photo to check its video on: " + outcome());
            return;
        }
        File dir = new File(Monkey.root, r.session);
        String log = read(new File(dir, "log.txt"));
        String name = FakeMediaStore.name(r.jpeg);
        File photo = FakeMediaStore.file(r.jpeg);
        if (photo == null || photo.length() == 0) {
            Monkey.problem(scenario + ": the photo isn't in the gallery (" + r.jpeg + ")");
            return;
        }
        Bitmap pic = BitmapFactory.decodeFile(photo.getPath());
        if (pic == null) Monkey.problem(scenario + ": the photo in the gallery, " + name + ", doesn't decode");
        MotionPhoto.Info info = MotionPhoto.read(photo);
        File[] mp4s = dir.listFiles(new java.io.FilenameFilter() {
            @Override
            public boolean accept(File d, String n) {
                return n.endsWith(".mp4");
            }
        });
        if (!want) {
            Monkey.say(String.format(Locale.US, "  the photo's video: none; the photo is %s (%d KB)", name, photo.length() / 1024));
            if (!(r.name + ".jpg").equals(name)) Monkey.problem(scenario + ": the photo is in the gallery as " + name + ", not " + r.name + ".jpg");
            if (info != null) Monkey.problem(scenario + ": " + name + " has a video inside");
            if (r.video != null || r.motion) Monkey.problem(scenario + ": the result has a video (" + r.video + ", inside: " + r.motion + ")");
            if (mp4s != null && mp4s.length > 0) Monkey.problem(scenario + ": a video was left in the session's folder: " + mp4s[0].getName());
            if (findLabel("Play its video") != null) Monkey.problem(scenario + ": Play its video is offered without a video");
            if (!log.contains(why)) Monkey.problem(scenario + ": the log doesn't say why there's no video (\"" + why + "\"): " + lines(log, "video"));
            return;
        }
        if (r.video == null || !r.video.isFile()) {
            Monkey.problem(scenario + ": no video with the photo: " + lines(log, "video"));
            return;
        }
        byte[] all = java.nio.file.Files.readAllBytes(photo.toPath()), mp4 = java.nio.file.Files.readAllBytes(r.video.toPath());
        Monkey.say(String.format(Locale.US, "  the photo's video: the photo is %s (%d KB, %d KB of it the video, kept as %s)", name,
                all.length / 1024, mp4.length / 1024, r.video.getName()));
        Monkey.say("    " + lines(log, "a Motion Photo"));
        if (!r.motion) Monkey.problem(scenario + ": the result says the video isn't inside the photo");
        if (!(r.name + ".MP.jpg").equals(name)) Monkey.problem(scenario + ": the photo is in the gallery as " + name + ", not " + r.name + ".MP.jpg");
        if (!dir.equals(r.video.getParentFile())) Monkey.problem(scenario + ": the video isn't kept with the session: " + r.video);
        if (!log.contains("a Motion Photo: Google Photos plays its ")) Monkey.problem(scenario + ": the log doesn't say the photo was saved as a Motion Photo");
        if (info == null) {
            Monkey.problem(scenario + ": " + name + " isn't a Motion Photo");
        } else {
            Monkey.say(String.format(Locale.US, "    inside: the photo's %d bytes, then the video at %d (%d bytes); the photo's frame at %d us",
                    info.imageEnd, info.videoStart, info.videoLength, info.stillUs));
            // an HDR photo (2.0) has its brightness map between the photo and the video
            com.brandon.nightsky.processing.UltraHdr.Info hdr = com.brandon.nightsky.processing.UltraHdr.read(photo);
            long after = hdr != null ? hdr.gainEnd : info.imageEnd;
            if (info.videoLength != mp4.length || info.videoStart != after || info.videoStart + info.videoLength != all.length) {
                Monkey.problem(scenario + ": the video isn't right after the photo" + (hdr != null ? " and its brightness map" : "")
                        + ", to the end of the file");
            } else if (!Arrays.equals(Arrays.copyOfRange(all, (int) info.videoStart, all.length), mp4)) {
                Monkey.problem(scenario + ": the video inside isn't the one kept with the session");
            }
            if (info.stillUs <= 0) Monkey.problem(scenario + ": no frame of the video is named as the photo");
        }
        if (!log.contains("saved without its EXIF block")) {
            ExifInterface x = new ExifInterface(photo.getPath());
            if (!"Night Sky Camera".equals(x.getAttribute(ExifInterface.TAG_SOFTWARE)) || x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) {
                Monkey.problem(scenario + ": the Motion Photo lost its EXIF block");
            }
        }
        if (!FfmpegVideo.haveFfmpeg()) {
            Monkey.say("    (no ffmpeg here: the video's frames aren't checked)");
        } else {
            // the video as a player sees it
            String[] p = exec("ffprobe", "-v", "error", "-select_streams", "v:0", "-count_frames", "-show_entries",
                    "stream=codec_name,width,height,nb_read_frames", "-of", "csv=p=0", r.video.getPath()).trim().split(",");
            int frames = r.trails ? 129 : 111; // 3 s of trails drawing or 2.4 s of the stack adding up, then 0.5 s fading and 0.8 s held, at 30 a second
            if (p.length < 4) {
                Monkey.problem(scenario + ": ffprobe can't read the video: " + Arrays.toString(p));
            } else {
                Monkey.say("    video: " + p[0] + ", " + p[1] + "x" + p[2] + ", " + p[3] + " frames");
                int vw = Integer.parseInt(p[1].trim()), vh = Integer.parseInt(p[2].trim()), n = Integer.parseInt(p[3].trim());
                if (!"h264".equals(p[0].trim())) Monkey.problem(scenario + ": the video is " + p[0] + ", not H.264");
                if (n != frames) Monkey.problem(scenario + ": the video has " + n + " frames, not " + frames);
                if (Math.max(vw, vh) > 1440) Monkey.problem(scenario + ": the video is " + vw + "x" + vh + ", over 1440 pixels");
                if (pic != null) {
                    // the photo's shape, and it ends on the photo but doesn't start there
                    double[] last = apart(frame(r.video, n - 1, vw, vh), pic), first = apart(frame(r.video, 0, vw, vh), pic);
                    if (last == null || first == null) {
                        Monkey.problem(scenario + ": the video is " + vw + "x" + vh + ", not the size a " + pic.getWidth() + "x" + pic.getHeight()
                                + " photo makes (or its frames couldn't be read)");
                    } else {
                        Monkey.say(String.format(Locale.US, "    against the photo: the last frame %.2f levels apart on average (%.3f%% of pixels by "
                                + "over 24), the first %.2f (%.3f%%)", last[0], last[1] * 100, first[0], first[1] * 100));
                        if (last[0] > 4 || last[1] > 0.005) Monkey.problem(scenario + ": the video doesn't end on the photo");
                        if (!(first[1] > 3 * last[1] && first[1] > 0.01)) Monkey.problem(scenario + ": the video's first frame is already the photo");
                    }
                }
            }
        }
        playCheck(r);
        reopenCheck(r);
    }

    /**
     * Names on the result (2.0): the report places the constellations' figures; Names draws them on the photo with the
     * names (the picture changes; it's written to names.png to look at) and takes them off again; Save this copy saves a
     * copy with them that decodes, the photo's own size.
     */
    static void namesCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        com.brandon.nightsky.processing.ReportCard card = r != null ? r.report : null;
        if (card == null || card.sky == null || !card.sky.placed) {
            Monkey.problem(scenario + ": the photo wasn't placed on the sky, so there are no names to check");
            return;
        }
        java.util.Set<String> cons = new java.util.TreeSet<String>();
        for (com.brandon.nightsky.processing.SkyGuide.Line l : card.sky.figures) cons.add(l.c);
        Monkey.say("  figures: " + card.sky.figures.size() + " lines of " + cons.size() + " constellations " + cons);
        if (card.sky.figures.size() < 10) Monkey.problem(scenario + ": only " + card.sky.figures.size() + " lines of the constellations' figures");
        View z = (View) Monkey.field(Monkey.a, "zoom");
        Bitmap plain = shown(z);
        if (findLabel("Names") == null) {
            Monkey.problem(scenario + ": no Names on the result screen: " + labels());
            return;
        }
        press("Names");
        run(1500);
        Bitmap named = shown(z);
        int changed = differ(plain, named);
        Monkey.say(String.format(Locale.US, "  Names on: %d pixels of %dx%d drawn on", changed, named != null ? named.getWidth() : 0,
                named != null ? named.getHeight() : 0));
        if (changed < 2000) Monkey.problem(scenario + ": Names drew nothing on the photo (" + changed + " pixels changed)");
        if (named != null && named.hasGainmap()) Monkey.problem(scenario + ": the picture with names on it still has its brightness map");
        if (named != null) {
            java.io.OutputStream os = new java.io.FileOutputStream(new File(Monkey.out, "names.png"));
            named.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.close();
        }
        shot("names");
        press("Save this copy");
        // saved, and the result screen back
        for (int k = 0; k < 600 && (r.labelled == null || Monkey.svc.controller().status().phase != SessionController.Phase.DONE
                || findLabel("Names") == null); k++) {
            run(100);
        }
        if (r.labelled == null) {
            Monkey.problem(scenario + ": Save this copy saved nothing");
        } else {
            Bitmap copy = decode(r.labelled);
            Monkey.say("  the copy with names: " + r.labelled + (copy != null ? " (" + copy.getWidth() + "x" + copy.getHeight() + ")" : " doesn't decode"));
            if (copy == null) Monkey.problem(scenario + ": the copy with names doesn't decode");
            // its lettering would shine with the stars: an ordinary photo
            if (copy != null && copy.hasGainmap()) Monkey.problem(scenario + ": the copy with names was saved as an HDR photo");
            File cf = FakeMediaStore.file(r.labelled);
            if (cf != null && com.brandon.nightsky.processing.UltraHdr.read(cf) != null) {
                Monkey.problem(scenario + ": the copy with names has a brightness map behind it");
            }
        }
        press("Names");
        run(1500);
        // the result screen was built again after the save, so the picture view is a new one
        z = (View) Monkey.field(Monkey.a, "zoom");
        int back = differ(plain, shown(z));
        if (back > 0) Monkey.problem(scenario + ": " + back + " pixels still differ with Names off again");
        if (new Prefs(Monkey.app).hdrPhotos() && (shown(z) == null || !shown(z).hasGainmap())) {
            Monkey.problem(scenario + ": with Names off again the picture has no brightness map");
        }
    }

    /**
     * The photo as an HDR photo (2.0). {@code want}: the gallery's file is the photo followed by its brightness map,
     * where an Ultra HDR reader looks for it; the map is as large as the photo, lifts up to four times white, and
     * matches the photo's pixels (stars lifted, sky not); the log says so, and how the file was checked before it was
     * saved; the result screen's picture carries a map too, in a window that asks for HDR. Else: an ordinary photo, on
     * screen too.
     * <p>
     * A phone's Android (14 and later) hands the map over with the decoded photo, and the app checks every HDR photo
     * that way before saving it ({@link HdrScreen#readsBack}). This computer's Android decoder reads no brightness maps
     * at all, not even from a photo it wrote itself, so here the map's own JPEG is taken out of the file and decoded,
     * and the numbers are the ones in the file's XMP; sim/UltraHdrTest holds the file's layout against the rules of
     * Android's and Google's readers.
     */
    static void hdrCheck(boolean want) throws Exception {
        SessionController.Status st = Monkey.svc.controller().status();
        SessionController.Result r = st.result;
        if (st.phase != SessionController.Phase.DONE || r == null || r.jpeg == null) {
            Monkey.problem(scenario + ": no photo to check as an HDR photo: " + outcome());
            return;
        }
        File dir = new File(Monkey.root, r.session);
        String log = read(new File(dir, "log.txt"));
        File photo = FakeMediaStore.file(r.jpeg);
        if (photo == null || photo.length() == 0) {
            Monkey.problem(scenario + ": the photo isn't in the gallery (" + r.jpeg + ")");
            return;
        }
        com.brandon.nightsky.processing.UltraHdr.Info info = com.brandon.nightsky.processing.UltraHdr.read(photo);
        Bitmap pic = BitmapFactory.decodeFile(photo.getPath());
        View z = (View) Monkey.field(Monkey.a, "zoom");
        Bitmap onScreen = shown(z);
        int mode = Monkey.a.getWindow().getColorMode();
        if (!want) {
            Monkey.say("  HDR: off; the photo is an ordinary one");
            if (info != null || (pic != null && pic.hasGainmap())) Monkey.problem(scenario + ": the photo has a brightness map with HDR photos off");
            if (onScreen != null && onScreen.hasGainmap()) Monkey.problem(scenario + ": the picture on screen has a brightness map with HDR photos off");
            if (mode == android.content.pm.ActivityInfo.COLOR_MODE_HDR) Monkey.problem(scenario + ": the window asks for HDR with HDR photos off");
            if (log.contains("saved as an HDR photo")) Monkey.problem(scenario + ": the log says an HDR photo was saved");
            return;
        }
        Monkey.say("  HDR: " + lines(log, "HDR photo"));
        if (!log.contains("saved as an HDR photo: a screen with the headroom")) Monkey.problem(scenario + ": the log doesn't say the photo was saved as an HDR photo");
        int back = HdrScreen.readsBack(photo);
        String said = back == HdrScreen.READ ? "read back by this phone's own decoder before it was saved"
                : "not read back, as this Android's decoder reads no brightness maps";
        if (back == HdrScreen.NOT_READ) {
            Monkey.problem(scenario + ": Android's decoder reads brightness maps here, and not this photo's");
        } else if (!log.contains(said)) {
            Monkey.problem(scenario + ": the log doesn't say how the HDR photo was checked (\"" + said + "\")");
        }
        Bitmap m = null;
        if (info == null) {
            Monkey.problem(scenario + ": the photo in the gallery isn't an HDR photo");
        } else {
            Monkey.say(String.format(Locale.US, "    inside: the photo's %d bytes, then its brightness map (%d bytes, %.1f%% more)", info.primaryEnd,
                    info.gainEnd - info.primaryEnd, 100.0 * (info.gainEnd - info.primaryEnd) / info.primaryEnd));
            if (info.mpfImages != 2 || info.mpfGainStart != info.primaryEnd || info.dirGainLength != info.gainEnd - info.primaryEnd) {
                Monkey.problem(scenario + ": the HDR photo's index or directory doesn't point at its map");
            }
            com.brandon.nightsky.processing.UltraHdr.Meta x = info.meta;
            if (x == null || x.gainMapMin != 0 || x.gainMapMax != 2 || x.gamma != 1 || x.capacityMin != 0 || x.capacityMax != 2
                    || Math.abs(x.offsetSdr - 1.0 / 64) > 1e-6 || Math.abs(x.offsetHdr - 1.0 / 64) > 1e-6) {
                Monkey.problem(scenario + ": the map's numbers in the file aren't the ones meant");
            }
        }
        if (pic == null) {
            Monkey.problem(scenario + ": the HDR photo doesn't decode");
        } else if (pic.hasGainmap()) {
            android.graphics.Gainmap g = pic.getGainmap();
            m = g.getGainmapContents();
            float[] max = g.getRatioMax(), min = g.getRatioMin(), gamma = g.getGamma();
            Monkey.say(String.format(Locale.US, "    Android decodes it with its map: %dx%d %s, %.2fx to %.2fx, gamma %.2f, in full from %.2fx headroom",
                    m.getWidth(), m.getHeight(), m.getConfig(), min[0], max[0], gamma[0], g.getDisplayRatioForFullHdr()));
            if (Math.abs(max[0] - 4f) > 0.01f || Math.abs(min[0] - 1f) > 0.01f || Math.abs(gamma[0] - 1f) > 0.01f
                    || Math.abs(g.getDisplayRatioForFullHdr() - 4f) > 0.01f || Math.abs(g.getMinDisplayRatioForHdrTransition() - 1f) > 0.01f) {
                Monkey.problem(scenario + ": the map's numbers aren't the ones written");
            }
            if (back != HdrScreen.READ) Monkey.problem(scenario + ": Android decodes the photo with its map, and the app's own check says it doesn't");
        } else if (info != null) {
            byte[] all = java.nio.file.Files.readAllBytes(photo.toPath());
            m = BitmapFactory.decodeByteArray(all, (int) info.primaryEnd, (int) (info.gainEnd - info.primaryEnd));
            if (m == null) {
                Monkey.problem(scenario + ": the brightness map's own JPEG doesn't decode");
            } else {
                Monkey.say(String.format(Locale.US, "    the map's own JPEG, taken out of the file (this computer's Android decoder reads no brightness "
                        + "maps): %dx%d", m.getWidth(), m.getHeight()));
            }
        }
        if (pic != null && m != null) {
            if (m.getWidth() != pic.getWidth() || m.getHeight() != pic.getHeight()) {
                Monkey.problem(scenario + ": the map is " + m.getWidth() + "x" + m.getHeight() + ", not the photo's size");
            } else {
                // the map against the photo's own pixels: what HdrGain makes of the decoded photo, within the JPEGs' loss
                int w = pic.getWidth(), h = pic.getHeight();
                com.brandon.nightsky.processing.HdrGain hg = new com.brandon.nightsky.processing.HdrGain(w, h);
                int[] row = new int[w];
                for (int y = 0; y < h; y++) {
                    pic.getPixels(row, 0, w, 0, y, w, 1);
                    hg.measure(y, row, 0);
                }
                byte[] want8 = new byte[w];
                int[] got = new int[w];
                boolean alphaOnly = m.getConfig() == Bitmap.Config.ALPHA_8;
                java.nio.ByteBuffer alpha = null;
                if (alphaOnly) {
                    alpha = java.nio.ByteBuffer.allocate(m.getRowBytes() * h);
                    m.copyPixelsToBuffer(alpha);
                }
                long sum = 0, lifted = 0, skyLifted = 0, sky = 0;
                int worst = 0, top = 0;
                for (int y = 0; y < h; y++) {
                    pic.getPixels(row, 0, w, 0, y, w, 1);
                    hg.row(y, row, 0, want8, 0);
                    if (!alphaOnly) m.getPixels(got, 0, w, 0, y, w, 1);
                    for (int x = 0; x < w; x++) {
                        int v = alphaOnly ? alpha.get(y * m.getRowBytes() + x) & 255 : (got[x] >> 8) & 255;
                        int d = Math.abs(v - (want8[x] & 255));
                        sum += d;
                        worst = Math.max(worst, d);
                        top = Math.max(top, v);
                        if (v >= 32) lifted++;
                        int lv = Math.max((row[x] >> 16) & 255, Math.max((row[x] >> 8) & 255, row[x] & 255));
                        if (lv < 60) {
                            sky++;
                            if (v >= 16) skyLifted++;
                        }
                    }
                }
                Monkey.say(String.format(Locale.US, "    the map against the photo: %.3f levels apart on average (worst %d), %.2f%% of the photo lifted, "
                        + "the most %d of 255; %d of %d dark sky pixels lifted", sum / (double) (w * h), worst, 100.0 * lifted / (w * h), top, skyLifted, sky));
                if (sum / (double) (w * h) > 0.5) Monkey.problem(scenario + ": the map isn't the photo's brightness map");
                if (top < 200) Monkey.problem(scenario + ": no star in the photo gets most of the lift (the most is " + top + " of 255)");
                if (lifted == 0 || lifted > w * h / 20) Monkey.problem(scenario + ": " + lifted + " pixels lifted: not just the stars");
                if (skyLifted > sky / 2000) Monkey.problem(scenario + ": " + skyLifted + " dark sky pixels are lifted");
            }
        }
        if (onScreen == null || !onScreen.hasGainmap()) {
            Monkey.problem(scenario + ": the picture on the result screen has no brightness map");
        } else {
            android.graphics.Gainmap g = onScreen.getGainmap();
            Monkey.say(String.format(Locale.US, "    on screen: the %dx%d picture has its map (%s, up to %.1fx), the window's colour mode is %s",
                    onScreen.getWidth(), onScreen.getHeight(), g.getGainmapContents().getConfig(), g.getRatioMax()[0],
                    mode == android.content.pm.ActivityInfo.COLOR_MODE_HDR ? "HDR" : String.valueOf(mode)));
            if (Math.abs(g.getRatioMax()[0] - 4f) > 0.01f) Monkey.problem(scenario + ": the on-screen map's top isn't 4x");
            // everything written from a picture that carries a map stays an ordinary JPEG: the map is this app's to write
            Bitmap c = HdrScreen.withoutMap(onScreen);
            if (c == onScreen || c.hasGainmap() || !onScreen.hasGainmap() || differ(c, onScreen) != 0) {
                Monkey.problem(scenario + ": the copy without a map isn't the same picture without its map");
            }
            if (c != onScreen) c.recycle();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            if (!HdrScreen.compressPlain(onScreen, 90, bo) || !onScreen.hasGainmap()) {
                Monkey.problem(scenario + ": writing the on-screen picture as an ordinary JPEG failed, or took its map off");
            } else {
                File f = new File(Monkey.out, "plain-check.jpg");
                java.nio.file.Files.write(f.toPath(), bo.toByteArray());
                Bitmap d = BitmapFactory.decodeFile(f.getPath());
                if (d == null || d.hasGainmap() || com.brandon.nightsky.processing.UltraHdr.read(f) != null) {
                    Monkey.problem(scenario + ": the on-screen picture written as an ordinary JPEG isn't one");
                }
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        if (mode != android.content.pm.ActivityInfo.COLOR_MODE_HDR) Monkey.problem(scenario + ": the result screen's window doesn't ask for HDR");
        // the session's small picture (the sessions page, the widget, the laptop viewer) is an ordinary JPEG
        File thumb = new File(dir, "thumb.jpg");
        if (thumb.isFile() && com.brandon.nightsky.processing.UltraHdr.read(thumb) != null) {
            Monkey.problem(scenario + ": the session's small picture has a brightness map behind it");
        }
    }

    /**
     * An HDR photo this phone's own decoder can't read back isn't kept (2.0): the saver is told the decoder read maps
     * and not this one's, and saves the photo the way 1.9 did, a Motion Photo with its video and no map, and says why;
     * without a video, an ordinary photo. Then, with the decoder reading it, an HDR photo with its video again.
     */
    static void hdrFallbackCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null || r.jpeg == null || r.video == null) {
            Monkey.problem(scenario + ": no photo with a video to save again");
            return;
        }
        Bitmap decoded = decode(r.jpeg);
        if (decoded == null) {
            Monkey.problem(scenario + ": the photo doesn't decode, to save it again");
            return;
        }
        // its pixels alone, as the app's own photo is before it's saved: Robolectric's decoder (4.18, Android 17) keeps
        // the photo's brightness map out of sight of hasGainmap and getGainmap, yet its encoder still writes it, so the
        // map would come back in a photo saved "without" one (a phone shows the map, and the app takes it off itself)
        int pw = decoded.getWidth(), ph = decoded.getHeight();
        int[] px = new int[pw * ph];
        decoded.getPixels(px, 0, pw, 0, 0, pw, ph);
        Bitmap pic = Bitmap.createBitmap(px, pw, ph, Bitmap.Config.ARGB_8888);
        px = null;
        decoded.recycle();
        Integer before = HdrScreen.readsBackForced;
        try {
            String[] names = {"fallback-video", "fallback-plain", "read-back"};
            for (int k = 0; k < names.length; k++) {
                HdrScreen.readsBackForced = k < 2 ? HdrScreen.NOT_READ : HdrScreen.READ;
                MediaSaver.Exif ex = new MediaSaver.Exif();
                ex.width = pic.getWidth();
                ex.height = pic.getHeight();
                android.net.Uri u = MediaSaver.saveJpeg(Monkey.app, pic, "hdr-" + names[k], ex, k == 1 ? null : r.video, 1_000_000L, true);
                File f = FakeMediaStore.file(u);
                String name = FakeMediaStore.name(u);
                com.brandon.nightsky.processing.UltraHdr.Info info = f != null ? com.brandon.nightsky.processing.UltraHdr.read(f) : null;
                MotionPhoto.Info mp = f != null ? MotionPhoto.read(f) : null;
                Bitmap d = f != null ? BitmapFactory.decodeFile(f.getPath()) : null;
                Monkey.say(String.format(Locale.US, "  HDR photo %s: %s, %d KB, map %s, video %s; %s", k < 2 ? "its own decoder can't read" : "read back",
                        name, f != null ? f.length() / 1024 : 0, info != null ? "inside" : "none", mp != null ? "inside" : "none",
                        ex.hdr != null ? ex.hdr : "not HDR: " + ex.hdrFailed));
                if (d == null) Monkey.problem(scenario + ": " + name + " doesn't decode");
                if (k < 2) {
                    if (info != null || ex.hdr != null) Monkey.problem(scenario + ": " + name + " kept a map its own decoder couldn't read");
                    if (ex.hdrFailed == null || !ex.hdrFailed.contains("this phone's own decoder didn't find the brightness map")) {
                        Monkey.problem(scenario + ": " + name + " doesn't say why it isn't an HDR photo (" + ex.hdrFailed + ")");
                    }
                    if (k == 0 && (mp == null || !"hdr-fallback-video.MP.jpg".equals(name) || ex.videoFailed != null
                            || mp.videoLength != r.video.length() || mp.videoStart + mp.videoLength != f.length())) {
                        Monkey.problem(scenario + ": " + name + " isn't the Motion Photo 1.9 would have saved");
                    }
                    if (k == 1 && (mp != null || !"hdr-fallback-plain.jpg".equals(name))) Monkey.problem(scenario + ": " + name + " isn't an ordinary photo");
                } else {
                    if (info == null || mp == null || ex.hdrFailed != null || ex.hdr == null
                            || !ex.hdr.endsWith("read back by this phone's own decoder before it was saved") || !"hdr-read-back.MP.jpg".equals(name)) {
                        Monkey.problem(scenario + ": " + name + " isn't an HDR photo with its video when its decoder reads it (" + ex.hdr + ", "
                                + ex.hdrFailed + ")");
                    }
                }
                if (f != null) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } finally {
            HdrScreen.readsBackForced = before;
            pic.recycle();
        }
    }

    /** The bitmap a picture view shows (null if none). */
    static Bitmap shown(View v) {
        if (!(v instanceof android.widget.ImageView)) return null;
        android.graphics.drawable.Drawable d = ((android.widget.ImageView) v).getDrawable();
        return d instanceof android.graphics.drawable.BitmapDrawable ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null;
    }

    /** How many pixels of two same-sized bitmaps differ (all of them if either is missing or the sizes differ). */
    static int differ(Bitmap a, Bitmap b) {
        if (a == null || b == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return a == null && b == null ? 0 : Integer.MAX_VALUE;
        }
        int w = a.getWidth(), h = a.getHeight();
        int[] pa = new int[w * h], pb = new int[w * h];
        a.getPixels(pa, 0, w, 0, 0, w, h);
        b.getPixels(pb, 0, w, 0, 0, w, h);
        int n = 0;
        for (int i = 0; i < pa.length; i++) if (pa[i] != pb[i]) n++;
        return n;
    }

    /** A saved photo, decoded (null if it can't be). */
    static Bitmap decode(android.net.Uri u) {
        File f = FakeMediaStore.file(u);
        return f == null || f.length() == 0 ? null : BitmapFactory.decodeFile(f.getPath());
    }

    /** "Play its video" on the result: it plays where the photo is, and the photo comes back when it ends, on a tap, and when it can't be played. */
    static void playCheck(SessionController.Result r) throws Exception {
        String[] how = {"it ended", "a tap", "it couldn't be played"};
        for (int way = 0; way < how.length; way++) {
            press("Play its video");
            VideoView vv = find(Monkey.a.getWindow().getDecorView(), VideoView.class);
            View photo = (View) Monkey.field(Monkey.a, "zoom");
            if (vv == null) {
                Monkey.problem(scenario + ": Play its video showed no video");
                return;
            }
            ShadowVideoView sv = Shadow.extract(vv);
            if (!r.video.getPath().equals(sv.getVideoPath())) Monkey.problem(scenario + ": Play its video played " + sv.getVideoPath() + ", not " + r.video);
            if (sv.getCurrentVideoState() != ShadowVideoView.START) Monkey.problem(scenario + ": the video wasn't started");
            if (photo == null || photo.getVisibility() == View.VISIBLE) Monkey.problem(scenario + ": the photo still shows while its video plays");
            if (way == 0) shot("playing its video");
            View box = (View) vv.getParent();
            if (way == 0) sv.getOnCompletionListener().onCompletion(null);
            else if (way == 1) box.performClick();
            else sv.getOnErrorListener().onError(null, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0);
            run(300);
            if (box.getParent() != null) Monkey.problem(scenario + ": the video is still on the screen after " + how[way]);
            if (photo != null && photo.getVisibility() != View.VISIBLE) Monkey.problem(scenario + ": the photo didn't come back after " + how[way]);
            if (way == 2 && !"The video couldn't be played".equals(ShadowToast.getTextOfLatestToast())) {
                Monkey.problem(scenario + ": no word that the video couldn't be played");
            }
        }
        Monkey.say("  played its video where the photo is: the photo back after it ended, after a tap, and after an error");
    }

    /**
     * Hear the Stars (2.3): the photo's song (its stars, the brightest of them named as they play) and its card on the
     * result screen; the picture at moments of the song, as the screen draws it (each to a PNG); Hear it plays it where
     * the photo is and a tap brings the photo back; Share the song makes its video, with the song as its sound, puts it
     * in the gallery and offers to share it.
     */
    static void songCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null || r.song == null || r.song.isEmpty()) {
            Monkey.problem(scenario + ": the photo has no song");
            return;
        }
        int stars = 0, said = 0;
        for (com.brandon.nightsky.processing.StarSong.Note n : r.song) {
            if ("star".equals(n.kind)) stars++;
            if (!SongArt.label(n).isEmpty()) said++;
        }
        Monkey.say("  song: " + com.brandon.nightsky.processing.StarSong.describe(r.song) + ", " + said + " of them named as they play");
        Monkey.say("  its card: " + MainActivity.songWords(r.song));
        if (stars < 20) Monkey.problem(scenario + ": only " + stars + " stars sing");
        if (findLabel("Hear it") == null || findLabel("Share the song") == null) {
            Monkey.problem(scenario + ": no Hear the Stars on the result screen: " + labels());
            return;
        }
        // the picture at moments of the song
        Bitmap pic = Monkey.svc.controller().songPicture();
        if (pic == null) {
            Monkey.problem(scenario + ": no picture for the song");
            return;
        }
        SongArt art = new SongArt(r.song);
        Bitmap prev = null;
        for (double t : new double[]{0.5, 8, 16, 25.5}) {
            Bitmap b = Bitmap.createBitmap(pic.getWidth(), pic.getHeight(), Bitmap.Config.ARGB_8888);
            art.draw(new android.graphics.Canvas(b), pic, new android.graphics.RectF(0, 0, b.getWidth(), b.getHeight()), t, 2.5f, true);
            java.io.OutputStream os = new java.io.FileOutputStream(new File(Monkey.out, String.format(Locale.US, "song-%04.1fs.png", t)));
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.close();
            if (prev != null && differ(prev, b) < 2000) Monkey.problem(scenario + ": the song's picture hardly changed by " + t + " s");
            prev = b;
        }
        // played where the photo is, until a tap
        press("Hear it");
        // the sound is made first (on a thread of its own, in real time): a minute at most
        SongView sv = null;
        for (long until = System.currentTimeMillis() + 60_000L; sv == null && System.currentTimeMillis() < until; ) {
            run(100);
            Thread.sleep(20);
            sv = find(Monkey.a.getWindow().getDecorView(), SongView.class);
        }
        View photo = (View) Monkey.field(Monkey.a, "zoom");
        if (sv == null) {
            Monkey.problem(scenario + ": Hear it showed nothing");
            return;
        }
        if (photo == null || photo.getVisibility() == View.VISIBLE) Monkey.problem(scenario + ": the photo still shows while its song plays");
        run(600);
        shot("hear the stars");
        sv.performClick();
        run(300);
        if (sv.getParent() != null) Monkey.problem(scenario + ": the song is still on the screen after a tap");
        if (photo != null && photo.getVisibility() != View.VISIBLE) Monkey.problem(scenario + ": the photo didn't come back after the song");
        // its video, with its sound
        Shadows.shadowOf(Monkey.a).getNextStartedActivity();
        long t0 = System.currentTimeMillis();
        press("Share the song");
        // made on a thread of its own; the share sheet is offered once the screen's thread has heard it's done
        long end = t0 + 400_000L;
        while (Monkey.field(Monkey.a, "songJob") != null && System.currentTimeMillis() < end) {
            run(100);
            Thread.sleep(20);
        }
        run(500);
        if (r.songVideo == null) {
            Monkey.problem(scenario + ": Share the song made no video (" + ShadowToast.getTextOfLatestToast() + ")");
            return;
        }
        File mp4 = FakeMediaStore.file(r.songVideo);
        Monkey.say(String.format(Locale.US, "  the song's video: %s, %d KB, made in %.0f s", mp4 != null ? mp4.getName() : "missing",
                mp4 != null ? mp4.length() / 1024 : 0, (System.currentTimeMillis() - t0) / 1000.0));
        if (mp4 == null || mp4.length() == 0) Monkey.problem(scenario + ": the song's video isn't in the gallery");
        else if (FfmpegVideo.haveFfmpeg()) {
            String streams = exec("ffprobe", "-v", "error", "-show_entries", "stream=codec_type,codec_name,width,height,sample_rate,channels",
                    "-show_entries", "format=duration", "-of", "compact=p=0", mp4.getPath()).trim();
            Monkey.say("  " + streams.replace("\n", "; "));
            if (!streams.contains("codec_name=h264") || !streams.contains("codec_name=aac") || !streams.contains("sample_rate=44100")) {
                Monkey.problem(scenario + ": the song's video isn't H.264 with AAC sound: " + streams);
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("duration=([0-9.]+)").matcher(streams);
            double dur = m.find() ? Double.parseDouble(m.group(1)) : -1;
            if (Math.abs(dur - SongArt.seconds()) > 0.6) Monkey.problem(scenario + ": the song's video lasts " + dur + " s");
        }
        Intent ch = Shadows.shadowOf(Monkey.a).getNextStartedActivity();
        Intent in = ch != null ? (Intent) ch.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        if (ch == null || !Intent.ACTION_CHOOSER.equals(ch.getAction()) || in == null || !"video/mp4".equals(in.getType())) {
            Monkey.problem(scenario + ": Share the song didn't offer to share the video: " + ch);
        }
        if (findLabel("Share the song") == null) Monkey.problem(scenario + ": the share button didn't come back: " + labels());
    }

    /**
     * Mission Control (2.3): what the computer's page reads from the phone's own web server after the session: the page,
     * the mission's story from Mission Control coming online to the mission complete, with its frames, the sky as
     * solved, the photo, its song and the patches.
     */
    /** The laptop watching the night, while it runs. */
    static Laptop laptop;

    /**
     * A laptop with Mission Control open (2.3), polling as its page does: the page once, then every 2 seconds the
     * status and the story's news since the last event it heard, on a thread of its own while the night goes on.
     * What it heard, and in which state the phone was when it heard it, is kept for {@link #missionCheck}.
     */
    static final class Laptop extends Thread {
        volatile boolean stop;
        /** "state: text" of each event, in the order heard. */
        final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
        volatile int polls, mission = -1, last;
        volatile boolean paged;
        volatile String problem;

        Laptop() {
            super("laptop");
            setDaemon(true);
        }

        @Override
        public void run() {
            while (!stop) {
                try {
                    RemoteHost rh = Monkey.svc.remote();
                    if (rh != null && rh.running()) {
                        String base = "http://127.0.0.1:" + rh.port(), t = "t=" + rh.token();
                        if (!paged) paged = new String(get(base + "/mission?" + t), "UTF-8").contains("Mission Control");
                        get(base + "/api/status?" + t);
                        org.json.JSONObject j = new org.json.JSONObject(new String(get(base + "/api/events?since=" + last + "&" + t), "UTF-8"));
                        if (j.getInt("mission") != mission) {
                            // a new mission: its story from the start, as the page does
                            if (mission != -1) last = 0;
                            mission = j.getInt("mission");
                        }
                        org.json.JSONObject state = j.optJSONObject("state");
                        String st = state != null ? state.optString("state", "?") : "?";
                        org.json.JSONArray es = j.getJSONArray("events");
                        int seq = last;
                        for (int i = 0; i < es.length(); i++) {
                            org.json.JSONObject e = es.getJSONObject(i);
                            if (e.getInt("seq") <= seq && problem == null) problem = "event " + e.getInt("seq") + " came again after " + seq;
                            seq = e.getInt("seq");
                            heard.add(st + ": " + e.getString("text"));
                        }
                        last = j.getInt("last");
                        polls++;
                    }
                } catch (Exception e) {
                    if (problem == null && !stop) problem = String.valueOf(e);
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }

        /** The state the phone was in when the laptop heard the first event that starts with {@code text}, or null. */
        String heardWhile(String text) {
            synchronized (heard) {
                for (String h : heard) {
                    int c = h.indexOf(": ");
                    if (h.startsWith(text, c + 2)) return h.substring(0, c);
                }
            }
            return null;
        }
    }

    static void missionCheck() throws Exception {
        Laptop lap = laptop;
        laptop = null;
        if (lap != null) {
            lap.stop = true;
            lap.interrupt();
            lap.join(30_000);
            Monkey.say(String.format(Locale.US, "  the laptop watching: %d polls, %d events heard, Mission Control %s", lap.polls,
                    lap.heard.size(), lap.paged ? "open" : "never opened"));
            String[] live = {"Liftoff!", "Frame 1 is in"};
            for (String w : live) {
                String st = lap.heardWhile(w);
                Monkey.say("    heard \"" + w + "\" while " + st);
                if (!"capturing".equals(st) && !"countdown".equals(st)) Monkey.problem(scenario + ": the laptop didn't hear \"" + w + "\" live: " + st);
            }
            if (lap.heardWhile("Mission complete!") == null) Monkey.problem(scenario + ": the laptop never heard \"Mission complete!\"");
            if (lap.problem != null) Monkey.problem(scenario + ": the laptop watching: " + lap.problem);
            if (!lap.paged) Monkey.problem(scenario + ": the laptop couldn't open Mission Control");
        }
        RemoteHost rh = Monkey.svc.remote();
        if (rh == null || !rh.running()) {
            Monkey.problem(scenario + ": the viewer isn't running" + (lap != null ? " after a night watched from a laptop" : "") + ", so there's no Mission Control");
            return;
        }
        String base = "http://127.0.0.1:" + rh.port(), t = "t=" + rh.token();
        String page = new String(get(base + "/mission?" + t), "UTF-8");
        if (!page.contains("Mission Control")) Monkey.problem(scenario + ": /mission isn't Mission Control's page");
        String ev = new String(get(base + "/api/events?since=0&" + t), "UTF-8");
        String[] want = {"Mission Control is online", "Liftoff!", "Frame 1 is in", "Capture complete", "Mission complete!"};
        for (String w : want) if (!ev.contains(w)) Monkey.problem(scenario + ": Mission Control's story has no \"" + w + "\"");
        int events = ev.split("\"kind\"").length - 1;
        String sky = new String(get(base + "/api/sky?" + t), "UTF-8");
        String song = new String(get(base + "/api/song?" + t), "UTF-8");
        String patches = new String(get(base + "/api/patches?" + t), "UTF-8");
        byte[] photo = get(base + "/photo.jpg?" + t);
        Monkey.say(String.format(Locale.US, "  Mission Control: page %d KB, %d events, sky %d KB, song %d KB, patches %d KB, photo %d KB",
                page.length() / 1024, events, sky.length() / 1024, song.length() / 1024, patches.length() / 1024, photo.length / 1024));
        if (!sky.contains("\"stars\"")) Monkey.problem(scenario + ": Mission Control has no sky: " + sky.substring(0, Math.min(200, sky.length())));
        if (!song.contains("\"notes\"")) Monkey.problem(scenario + ": Mission Control has no song: " + song.substring(0, Math.min(200, song.length())));
        if (photo.length < 1000 || (photo[0] & 0xFF) != 0xFF || (photo[1] & 0xFF) != 0xD8) Monkey.problem(scenario + ": Mission Control's photo isn't a JPEG");
        if (!patches.contains("\"id\":\"first-light\",\"name\":\"First Light\",") || !patches.matches("(?s).*\"id\":\"first-light\"[^}]*\"got\":true.*")) {
            Monkey.problem(scenario + ": no First Light patch earned: " + patches.substring(0, Math.min(300, patches.length())));
        }
        if (lap != null && !patches.matches("(?s).*\"id\":\"commander\"[^}]*\"got\":true.*")) {
            Monkey.problem(scenario + ": a night watched from a laptop earned no Mission Commander patch");
        }
    }

    /**
     * The NASA version (2.4) on the result screen: Mission Replay's GIF in the gallery, read back frame by frame, and
     * shared; Deep Space Zoom's close-ups in the gallery (1080 x 1080 pictures), on the screen and shared all at once;
     * Deep Space Network's card, with this sky's Pioneer 10 in the photo, and Show all filling in the rest.
     */
    static void nasaCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null) {
            Monkey.problem(scenario + ": no result for 2.4's checks");
            return;
        }
        // Mission Replay
        File gif = r.replayGif != null ? FakeMediaStore.file(r.replayGif) : null;
        if (r.replay == null || gif == null || !gif.isFile()) {
            Monkey.problem(scenario + ": no Mission Replay in the gallery (" + r.replayWords + ")");
        } else {
            javax.imageio.ImageReader rd = javax.imageio.ImageIO.getImageReadersByFormatName("gif").next();
            javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(gif);
            int frames;
            try {
                rd.setInput(in);
                frames = rd.getNumImages(true);
                java.awt.image.BufferedImage last = rd.read(frames - 1);
                Monkey.say(String.format(Locale.US, "  Mission Replay: %s, %d KB, %d frames of %d x %d", gif.getName(), gif.length() / 1024, frames,
                        last.getWidth(), last.getHeight()));
            } finally {
                in.close();
            }
            if (frames < 10) Monkey.problem(scenario + ": Mission Replay has only " + frames + " frames");
            if (gif.length() > (8L << 20)) Monkey.problem(scenario + ": Mission Replay is " + gif.length() / 1024 + " KB, too big for a message");
            if (findLabel("Mission Replay") == null) Monkey.problem(scenario + ": Mission Replay isn't on the result screen");
            shareCheck("Share the GIF", Intent.ACTION_SEND, "image/gif", r.replayGif);
        }
        // Deep Space Zoom
        if (r.zooms.isEmpty()) {
            Monkey.problem(scenario + ": no Deep Space Zoom close-ups: " + r.zoomWords);
        } else {
            StringBuilder names = new StringBuilder();
            for (SessionController.ZoomShot z : r.zooms) {
                File f = z.uri != null ? FakeMediaStore.file(z.uri) : null;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                if (f != null) BitmapFactory.decodeFile(f.getPath(), o);
                names.append(names.length() > 0 ? ", " : "").append(z.title).append(f != null ? " (" + f.length() / 1024 + " KB)" : "");
                if (f == null || o.outWidth != 1080 || o.outHeight != 1080) {
                    Monkey.problem(scenario + ": the close-up of " + z.title + " isn't a 1080 x 1080 picture in the gallery: " + o.outWidth + " x " + o.outHeight);
                }
                if (findLabel(z.title) == null) Monkey.problem(scenario + ": " + z.title + " isn't on the result screen");
            }
            Monkey.say("  Deep Space Zoom: " + names);
            if (r.zooms.size() == 1) shareCheck("Share the close-up", Intent.ACTION_SEND, "image/jpeg", r.zooms.get(0).uri);
            else shareCheck("Share the close-ups", Intent.ACTION_SEND_MULTIPLE, "image/jpeg", null);
        }
        // Deep Space Network: this sky has Pioneer 10 (and L2) in the photo
        List<String> before = networkHeads();
        if (before.isEmpty()) {
            Monkey.problem(scenario + ": no Deep Space Network card: " + labels());
            return;
        }
        boolean pioneer = false;
        for (String hd : before) pioneer |= hd.startsWith("Pioneer 10: in your photo");
        if (!pioneer) Monkey.problem(scenario + ": Pioneer 10 isn't in this photo's Deep Space Network card: " + before);
        // (X-Ray Vision's card has a Show all of its own, above this one)
        View more = findLabel("Show all 7");
        if (more == null) {
            if (before.size() < 7) Monkey.problem(scenario + ": the Deep Space Network card shows " + before.size() + " of 7, and no Show all");
        } else {
            press("Show all 7");
            List<String> after = networkHeads();
            if (findLabel("Show all 7") != null) Monkey.problem(scenario + ": Show all is still there after a tap");
            if (after.size() != 7) Monkey.problem(scenario + ": Show all shows " + after.size() + " of the 7 far travellers: " + after);
            before = after;
        }
        for (String hd : before) Monkey.say("    " + hd);
    }

    /**
     * X-Ray Vision (2.5) on the result screen: the photo as an X-ray film in the gallery (kept as xray.jpg to look at),
     * on the screen with its things' stories (Show all filling in the rest), shared, and the pulsars' beats played: the
     * button says which one is playing, and a tap stops them.
     */
    static void xrayCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null) {
            Monkey.problem(scenario + ": no result for X-Ray Vision's checks");
            return;
        }
        File xf = r.xrayUri != null ? FakeMediaStore.file(r.xrayUri) : null;
        if (r.xray == null || xf == null || !xf.isFile()) {
            Monkey.problem(scenario + ": no X-Ray Vision picture in the gallery (" + r.xrayWords + ", " + r.xray + ")");
            return;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(xf.getPath(), o);
        Monkey.say(String.format(Locale.US, "  X-Ray Vision: %s, %d KB, %d x %d: %s", xf.getName(), xf.length() / 1024, o.outWidth, o.outHeight,
                r.xrayWords));
        java.nio.file.Files.copy(xf.toPath(), new File(Monkey.out, scenario + "_xray.jpg").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        if (o.outWidth < 1000 || o.outHeight < 700) Monkey.problem(scenario + ": the X-Ray Vision picture is only " + o.outWidth + " x " + o.outHeight);
        if (r.xrayWords.isEmpty()) Monkey.problem(scenario + ": X-Ray Vision says nothing of what's in the photo");
        List<String> heads = new ArrayList<String>();
        collectTexts(Monkey.a.getWindow().getDecorView(), new String[]{""}, heads);
        int before = 0;
        for (String t : heads) if (t.contains(": in your photo, ")) before++;
        if (before == 0) Monkey.problem(scenario + ": the X-Ray Vision card names nothing in the photo");
        View more = null;
        for (View v : Monkey.controls()) {
            String l = Monkey.label(v);
            if (l.startsWith("Show all ") && v.getParent() != null && hasText((View) v.getParent(), "X-Ray Vision")) more = v;
        }
        if (more != null) {
            more.performClick();
            run(300);
            heads.clear();
            collectTexts(Monkey.a.getWindow().getDecorView(), new String[]{""}, heads);
            int after = 0;
            for (String t : heads) if (t.contains(": in your photo, ") || t.contains(": up in your sky, ")) after++;
            Monkey.say("  X-Ray Vision's list: " + before + " named in the photo at first, " + after + " after Show all");
            if (after <= before) Monkey.problem(scenario + ": X-Ray Vision's Show all added nothing");
        }
        shareCheck("Share the X-ray", Intent.ACTION_SEND, "image/jpeg", r.xrayUri);
        View hear = findLabel("Hear the pulsar");
        if (hear == null) {
            Monkey.say("  X-Ray Vision: no pulsar in this photo or up in its sky");
            return;
        }
        press("Hear the pulsar");
        String playing = "";
        for (long until = System.currentTimeMillis() + 5000; System.currentTimeMillis() < until && !playing.contains("\u00b7 stop"); ) {
            run(200);
            playing = String.valueOf(((android.widget.TextView) hear).getText());
        }
        Monkey.say("  X-Ray Vision's pulsars: " + playing);
        if (!playing.contains("\u00b7 stop")) Monkey.problem(scenario + ": Hear the pulsars didn't say which one is playing: " + playing);
        ((View) hear).performClick();
        run(300);
        String after = String.valueOf(((android.widget.TextView) hear).getText());
        if (!after.startsWith("Hear the pulsar")) Monkey.problem(scenario + ": a tap didn't stop the pulsars: " + after);
        if (Monkey.field(Monkey.a, "beats") != null) Monkey.problem(scenario + ": the pulsars still play after a tap");
    }

    /**
     * The 2.6 extras on the result screen: Cosmic Ray Hunter, Earth's Address and the postcard, each a picture in the gallery
     * (kept as base_cosmic.jpg and so on to look at) and a card with its share; the map's pulsars played (the button says
     * which one is ticking), X-Ray Vision's taking over when tapped while they play, and a tap stopping those.
     */
    static void extrasCheck() throws Exception {
        SessionController.Result r = Monkey.svc.controller().status().result;
        if (r == null) {
            Monkey.problem(scenario + ": no result for the 2.6 extras' checks");
            return;
        }
        if (r.cosmicHits < 0) Monkey.problem(scenario + ": Cosmic Ray Hunter didn't run");
        // the particles sent through the chip found (one may fall on a star and be left out with it), and nothing else
        if (particlesSent > 0 && (r.cosmicHits < particlesSent - 1 || r.cosmicHits > particlesSent)) {
            Monkey.problem(scenario + ": Cosmic Ray Hunter found " + r.cosmicHits + " of the " + particlesSent + " particles sent through the chip: "
                    + r.cosmicWords);
        }
        if (r.cosmicHits > 0 && !r.cosmicWords.startsWith(r.cosmicHits == 1 ? "1 particle from space" : r.cosmicHits + " particles from space")) {
            Monkey.problem(scenario + ": Cosmic Ray Hunter's words don't say how many: " + r.cosmicWords);
        }
        extraPicture("Cosmic Ray Hunter", r.cosmic, r.cosmicUri, "cosmic", 1600, 1600, r.cosmicWords);
        extraPicture("Earth's Address", r.address, r.addressUri, "address", 1600, 1600, r.addressWords);
        extraPicture("Postcard from Another World", r.postcard, r.postcardUri, "postcard", 1800, 1200, r.postcardFrom + ": " + r.postcardWords);
        if (r.postcardFrom.isEmpty() || !r.postcardWords.startsWith("Wish you were here!")) {
            Monkey.problem(scenario + ": the postcard says nothing (" + r.postcardFrom + ": " + r.postcardWords + ")");
        }
        List<String> texts = new ArrayList<String>();
        collectTexts(Monkey.a.getWindow().getDecorView(), new String[]{""}, texts);
        for (String card : new String[]{"Cosmic Ray Hunter", "Earth's Address", "Postcard from Another World"}) {
            if (!texts.contains(card)) Monkey.problem(scenario + ": no " + card + " card on the result screen");
        }
        shareCheck("Share the particles", Intent.ACTION_SEND, "image/jpeg", r.cosmicUri);
        shareCheck("Share the map", Intent.ACTION_SEND, "image/jpeg", r.addressUri);
        shareCheck("Send the postcard", Intent.ACTION_SEND, "image/jpeg", r.postcardUri);
        // the map's pulsars, one after another
        View map = findLabel("Hear its pulsars");
        if (map == null) {
            Monkey.problem(scenario + ": no Hear its pulsars on Earth's Address: " + labels());
            return;
        }
        map.performClick();
        String ticking = waitText(map, "\u00b7 stop");
        Monkey.say("  Earth's Address's pulsars: " + ticking);
        if (!ticking.contains("\u00b7 stop")) Monkey.problem(scenario + ": Hear its pulsars didn't say which one is ticking: " + ticking);
        View xr = findLabel("Hear the pulsar");
        if (xr != null) {
            // X-Ray Vision's pulsars tapped while the map's tick: they take over
            xr.performClick();
            String playing = waitText(xr, "\u00b7 stop");
            run(400);
            String mapNow = String.valueOf(((android.widget.TextView) map).getText());
            Monkey.say("  then X-Ray Vision's: " + playing + "; the map's button: " + mapNow);
            if (!playing.contains("\u00b7 stop")) Monkey.problem(scenario + ": X-Ray Vision's pulsars didn't take over from the map's: " + playing);
            if (!mapNow.equals("Hear its pulsars")) Monkey.problem(scenario + ": the map's button still says " + mapNow);
            xr.performClick();
        } else {
            map.performClick();
        }
        run(300);
        String after = String.valueOf(((android.widget.TextView) map).getText());
        if (!after.equals("Hear its pulsars")) Monkey.problem(scenario + ": a tap didn't stop the pulsars: " + after);
        if (Monkey.field(Monkey.a, "beats") != null) Monkey.problem(scenario + ": the pulsars still play after a tap");
    }

    /** Particles from space sent through the simulated chip in this scenario (2.6). */
    static int particlesSent;

    /** A 2.6 extra's picture: in the gallery at its size, a copy kept to look at, its words said. */
    static void extraPicture(String what, File own, android.net.Uri uri, String suffix, int w, int h, String words) throws Exception {
        File f = uri != null ? FakeMediaStore.file(uri) : null;
        if (own == null || !own.isFile() || f == null || !f.isFile()) {
            Monkey.problem(scenario + ": no " + what + " picture in the gallery (" + own + ", " + uri + ")");
            return;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        Monkey.say(String.format(Locale.US, "  %s: %s, %d KB, %d x %d: %s", what, f.getName(), f.length() / 1024, o.outWidth, o.outHeight, words));
        java.nio.file.Files.copy(f.toPath(), new File(Monkey.out, scenario + "_" + suffix + ".jpg").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        if (o.outWidth != w || o.outHeight != h) Monkey.problem(scenario + ": the " + what + " picture is " + o.outWidth + " x " + o.outHeight);
        if (words.trim().isEmpty() || words.trim().equals(":")) Monkey.problem(scenario + ": " + what + " says nothing");
    }

    /** The control's text once it contains {@code part} (5 s at most), or as it is then. */
    static String waitText(View v, String part) throws Exception {
        String t = "";
        for (long until = System.currentTimeMillis() + 5000; System.currentTimeMillis() < until && !t.contains(part); ) {
            run(200);
            t = String.valueOf(((android.widget.TextView) v).getText());
        }
        return t;
    }

    /** Whether {@code v} or a view in it shows a text starting with {@code s}. */
    static boolean hasText(View v, String s) {
        if (v instanceof android.widget.TextView && String.valueOf(((android.widget.TextView) v).getText()).startsWith(s)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hasText(g.getChildAt(i), s)) return true;
        }
        return false;
    }

    /** The Deep Space Network card's lines on the screen: "Voyager 1: up in your sky, ..." */
    static List<String> networkHeads() {
        List<String> out = new ArrayList<String>();
        String[] names = {"Voyager 1:", "Voyager 2:", "New Horizons:", "Pioneer 10:", "Pioneer 11:", "L2, Webb's home:", "Pluto:"};
        collectTexts(Monkey.a.getWindow().getDecorView(), names, out);
        return out;
    }

    static void collectTexts(View v, String[] starts, List<String> out) {
        if (v instanceof android.widget.TextView) {
            String t = String.valueOf(((android.widget.TextView) v).getText());
            for (String s : starts) if (t.startsWith(s)) out.add(t);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectTexts(g.getChildAt(i), starts, out);
        }
    }

    /** Taps {@code label}; the share sheet it opens must offer {@code action} of {@code type} with {@code uri} (null: any). */
    static void shareCheck(String label, String action, String type, android.net.Uri uri) throws Exception {
        if (findLabel(label) == null) {
            Monkey.problem(scenario + ": no " + label + " on the result screen");
            return;
        }
        org.robolectric.shadows.ShadowActivity sa = Shadows.shadowOf(Monkey.a);
        while (sa.getNextStartedActivity() != null) {
            // what was started before
        }
        press(label);
        Intent chooser = sa.getNextStartedActivity();
        Intent i = chooser != null ? (Intent) chooser.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        if (i == null || !action.equals(i.getAction()) || !type.equals(i.getType())) {
            Monkey.problem(scenario + ": " + label + " offered " + (i == null ? "nothing" : i.getAction() + " of " + i.getType()));
            return;
        }
        if (Intent.ACTION_SEND.equals(action) && uri != null && !uri.equals(i.getParcelableExtra(Intent.EXTRA_STREAM))) {
            Monkey.problem(scenario + ": " + label + " shared " + i.getParcelableExtra(Intent.EXTRA_STREAM) + ", not " + uri);
        }
        if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            java.util.ArrayList<android.net.Uri> all = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (all == null || all.size() < 2) Monkey.problem(scenario + ": " + label + " shared " + (all == null ? 0 : all.size()) + " pictures");
        }
    }

    /** A GET from the phone's own server (straight, never through a proxy). */
    static byte[] get(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection(java.net.Proxy.NO_PROXY);
        c.setConnectTimeout(5000);
        c.setReadTimeout(20000);
        try {
            InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while (in != null && (n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    /** Opened again from the sessions page, the photo still has its video to play. */
    static void reopenCheck(SessionController.Result r) throws Exception {
        Monkey.idle();
        Monkey.svc.controller().openSession(new File(Monkey.root, r.session));
        long end = System.currentTimeMillis() + 180_000L;
        SessionController.Status st;
        do {
            run(200);
            st = Monkey.svc.controller().status();
        } while (!(st.phase == SessionController.Phase.DONE && st.result != null) && st.phase != SessionController.Phase.FAILED
                && System.currentTimeMillis() < end);
        run(1500); // the screen catches up
        st = Monkey.svc.controller().status();
        SessionController.Result o = st.result;
        if (st.phase != SessionController.Phase.DONE || o == null) {
            Monkey.problem(scenario + ": opened again, the session didn't open: " + outcome());
            return;
        }
        if (!r.video.equals(o.video) || !o.motion) Monkey.problem(scenario + ": opened again, the photo has no video (" + o.video + ", inside: " + o.motion + ")");
        if (findLabel("Play its video") == null) Monkey.problem(scenario + ": opened again, there's no Play its video: " + labels());
        Monkey.say("  opened again from the sessions page: " + labels());
        // 2.4: the night's Mission Replay and close-ups come back with it, the same gallery copies
        if (r.replay != null) {
            if (o.replay == null || !String.valueOf(r.replayGif).equals(String.valueOf(o.replayGif)) || findLabel("Mission Replay") == null) {
                Monkey.problem(scenario + ": opened again, no Mission Replay (" + o.replay + ", " + o.replayGif + ")");
            }
        }
        StringBuilder back = new StringBuilder();
        if (o.zooms.size() != r.zooms.size()) {
            Monkey.problem(scenario + ": opened again, " + o.zooms.size() + " close-ups where it had " + r.zooms.size());
        } else {
            for (int i = 0; i < r.zooms.size(); i++) {
                SessionController.ZoomShot a = r.zooms.get(i), b = o.zooms.get(i);
                if (!a.title.equals(b.title) || !String.valueOf(a.uri).equals(String.valueOf(b.uri)) || b.small == null || findLabel(b.title) == null) {
                    Monkey.problem(scenario + ": opened again, close-up " + (i + 1) + " is " + b.title + " " + b.uri + " (was " + a.title + " " + a.uri + ")");
                }
                back.append(i > 0 ? ", " : "").append(b.title);
            }
        }
        if (r.replay != null || !r.zooms.isEmpty()) {
            Monkey.say("  opened again, still there: " + (o.replay != null ? "Mission Replay" : "no replay") + "; " + o.zooms.size() + " close-ups"
                    + (back.length() > 0 ? " (" + back + ")" : ""));
        }
        // 2.5: and its X-Ray Vision, the same gallery copy
        if (r.xray != null) {
            if (o.xray == null || !String.valueOf(r.xrayUri).equals(String.valueOf(o.xrayUri)) || !r.xrayWords.equals(o.xrayWords)
                    || findLabel("Share the X-ray") == null) {
                Monkey.problem(scenario + ": opened again, no X-Ray Vision (" + o.xray + ", " + o.xrayUri + ", " + o.xrayWords + ")");
            } else {
                Monkey.say("  opened again, X-Ray Vision still there: " + o.xrayWords);
            }
        }
        // 2.6: and its three extras, the same gallery copies
        if (r.cosmicHits >= 0 || r.address != null || r.postcard != null) {
            boolean same = r.cosmicHits == o.cosmicHits && String.valueOf(r.cosmicUri).equals(String.valueOf(o.cosmicUri))
                    && String.valueOf(r.addressUri).equals(String.valueOf(o.addressUri)) && r.addressWords.equals(o.addressWords)
                    && String.valueOf(r.postcardUri).equals(String.valueOf(o.postcardUri)) && r.postcardFrom.equals(o.postcardFrom)
                    && r.postcardWords.equals(o.postcardWords);
            boolean shown = (r.cosmicUri == null || findLabel("Share the particles") != null) && (r.addressUri == null || findLabel("Share the map") != null)
                    && (r.postcardUri == null || findLabel("Send the postcard") != null);
            if (!same || !shown) {
                Monkey.problem(scenario + ": opened again, the 2.6 extras aren't all back (" + o.cosmicHits + " " + o.cosmicUri + ", " + o.addressUri
                        + ", " + o.postcardUri + " " + o.postcardFrom + "; on the screen: " + shown + ")");
            } else {
                Monkey.say("  opened again, still there: Cosmic Ray Hunter (" + o.cosmicHits + " caught), Earth's Address, the postcard from "
                        + o.postcardFrom);
            }
        }
    }

    /**
     * Frame {@code k} of {@code video}, decoded by ffmpeg (BT.709, limited range, as the app writes it) to plain RGB
     * codes, as the Pixel shows its own Motion Photos' videos: their codes are the photo's codes, BT.709 or not (see
     * Mp4Writer). Read raw, not through a PNG: ffmpeg tags its PNGs with BT.709's transfer, and Android's decoder then
     * converts them on reading. The frame is kept as a PNG (without the tag) to look at.
     */
    static Bitmap frame(File video, int k, int w, int h) throws Exception {
        File raw = new File(Monkey.out, scenario + "_video_" + k + ".rgb"), png = new File(Monkey.out, scenario + "_video_" + k + ".png");
        //noinspection ResultOfMethodCallIgnored
        raw.delete();
        exec("ffmpeg", "-v", "error", "-y", "-i", video.getPath(), "-vf", "select=eq(n\\," + k + "),scale=in_color_matrix=bt709:in_range=tv,format=rgb24",
                "-fps_mode", "passthrough", "-frames:v", "1", "-f", "rawvideo", raw.getPath());
        byte[] b = raw.isFile() ? java.nio.file.Files.readAllBytes(raw.toPath()) : new byte[0];
        //noinspection ResultOfMethodCallIgnored
        raw.delete();
        if (b.length != 3 * w * h) return null;
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = 0xff000000 | (b[3 * i] & 255) << 16 | (b[3 * i + 1] & 255) << 8 | (b[3 * i + 2] & 255);
        Bitmap f = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        FileOutputStream o = new FileOutputStream(png);
        try {
            f.compress(Bitmap.CompressFormat.PNG, 100, o);
        } finally {
            o.close();
        }
        return f;
    }

    /**
     * How far {@code f} (a video frame) is from {@code photo} as the video shows it: the photo averaged down in linear
     * light to the size the video is cut from (its long side 1440 pixels at most), then cut to the video's size as the
     * app cuts it (centred, a multiple of 16 each way). The mean difference (levels, all three colours) and the share
     * of pixels more than 24 levels apart in any colour; null if the frame isn't the size the photo makes.
     */
    static double[] apart(Bitmap f, Bitmap photo) {
        int pw = photo.getWidth(), ph = photo.getHeight();
        double s = Math.min(1.0, 1440.0 / Math.max(pw, ph));
        int fw = (int) Math.round(pw * s), fh = (int) Math.round(ph * s), vw = fw & ~15, vh = fh & ~15;
        if (f == null || f.getWidth() != vw || f.getHeight() != vh) return null;
        int cx = (fw - vw) / 2, cy = (fh - vh) / 2;
        int[] a = new int[vw * vh], b = new int[pw * ph];
        f.getPixels(a, 0, vw, 0, 0, vw, vh);
        photo.getPixels(b, 0, pw, 0, 0, pw, ph);
        double[] dec = new double[256];
        for (int i = 0; i < 256; i++) {
            double v = i / 255.0;
            dec[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        double[][] wx = spans(fw, pw), wy = spans(fh, ph);
        double sum = 0;
        long far = 0;
        double[] row = new double[3];
        for (int y = 0; y < vh; y++) {
            double[] ry = wy[cy + y];
            for (int x = 0; x < vw; x++) {
                double[] rx = wx[cx + x];
                row[0] = row[1] = row[2] = 0;
                for (int j = 1; j < ry.length; j += 2) {
                    int yy = (int) ry[j - 1];
                    for (int i = 1; i < rx.length; i += 2) {
                        int v = b[yy * pw + (int) rx[i - 1]];
                        double w = ry[j] * rx[i];
                        row[0] += w * dec[(v >> 16) & 255];
                        row[1] += w * dec[(v >> 8) & 255];
                        row[2] += w * dec[v & 255];
                    }
                }
                int v = a[y * vw + x];
                int[] got = {(v >> 16) & 255, (v >> 8) & 255, v & 255};
                double worst = 0;
                for (int c = 0; c < 3; c++) {
                    double l = Math.max(0, Math.min(1, row[c]));
                    double e = 255 * (l <= 0.0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - 0.055);
                    double d = Math.abs(got[c] - e);
                    sum += d;
                    worst = Math.max(worst, d);
                }
                if (worst > 24) far++;
            }
        }
        return new double[]{sum / (3.0 * vw * vh), far / (double) (vw * vh)};
    }

    /** Resampling n source pixels to m by area: for each output pixel, its source pixels and their shares (index, weight, ...). */
    static double[][] spans(int m, int n) {
        double sc = n / (double) m;
        double[][] out = new double[m][];
        for (int o = 0; o < m; o++) {
            double lo = o * sc, hi = (o + 1) * sc;
            int i0 = (int) Math.floor(lo), i1 = Math.min(n, (int) Math.ceil(hi));
            double[] e = new double[2 * (i1 - i0)];
            for (int i = i0; i < i1; i++) {
                e[2 * (i - i0)] = i;
                e[2 * (i - i0) + 1] = (Math.min(hi, i + 1) - Math.max(lo, i)) / sc;
            }
            out[o] = e;
        }
        return out;
    }

    static <T extends View> T find(View v, Class<T> c) {
        if (c.isInstance(v)) return c.cast(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                T t = find(g.getChildAt(i), c);
                if (t != null) return t;
            }
        }
        return null;
    }

    /** The lines of {@code log} that have {@code has} in them, joined. */
    static String lines(String log, String has) {
        StringBuilder sb = new StringBuilder();
        for (String l : log.split("\n")) {
            if (l.contains(has)) sb.append(sb.length() > 0 ? " / " : "").append(l.trim());
        }
        return sb.toString();
    }

    /** Runs {@code cmd}; what it printed. */
    static String exec(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        InputStream in = p.getInputStream();
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        p.waitFor();
        return b.toString("UTF-8");
    }

    // ---- driving it ----

    static void begin(String what) throws Exception {
        Monkey.say("");
        Monkey.say("######## " + scenario + ": " + what);
        down = false;
        screenUp = false;
        shake = 0.3;
        problemsBefore = Monkey.problems.size();
        Monkey.idle();
        // the app reopens on the page it was left on (a plan scenario leaves it on the plan page): home first
        for (int k = 0; k < 5 && ((Integer) Monkey.field(Monkey.a, "page")) != 0; k++) {
            Monkey.a.onBackPressed();
            Monkey.pump(300);
        }
        // the sky from now, where it's the middle of the night
        SimCamera cam = new SimCamera(catalog, System.currentTimeMillis(), place.lonDeg, 25);
        SimCamera.set(cam);
        headingMag = cam.sim.headingTopDeg() - Locator.declination(place);
        lastPhase = null;
        run(500);
    }

    static int problemsBefore;

    /** Problems this scenario was meant to cause (a status that says "error") are not problems. */
    static void expect(String what) {
        for (int k = Monkey.problems.size() - 1; k >= problemsBefore; k--) {
            if (Monkey.problems.get(k).contains(what)) Monkey.problems.remove(k);
        }
    }

    /** The session length chip on the home screen. */
    static void minutes(int m) throws Exception {
        press(m + "m");
    }

    static void startAndPutDown() throws Exception {
        tap("Start");
        hold(2000);
        putDown();
    }

    static void untilFrames(final int n) throws Exception {
        until("frame " + n, new Cond() {
            @Override
            public boolean ok(SessionController.Status st) {
                return st.phase == SessionController.Phase.CAPTURING && st.done >= n;
            }
        }, 15 * 60_000L);
    }

    static void untilPhase(final SessionController.Phase p) throws Exception {
        until(p.name(), new Cond() {
            @Override
            public boolean ok(SessionController.Status st) {
                return st.phase == p;
            }
        }, 15 * 60_000L);
    }

    interface Cond {
        boolean ok(SessionController.Status st);
    }

    static void until(String what, Cond c, long maxMs) throws Exception {
        long end = SystemClock.elapsedRealtime() + maxMs;
        while (SystemClock.elapsedRealtime() < end) {
            step();
            if (c.ok(Monkey.svc.controller().status())) return;
        }
        throw new IllegalStateException("no " + what + " after " + maxMs / 60000 + " min: " + outcome());
    }

    static boolean rigOpen() throws Exception {
        Object rig = Shots.field(Monkey.svc.controller(), "rig");
        if (rig == null) return false;
        FakeRig f = Shadow.extract(rig);
        return f.opened && !f.closed;
    }

    static View findLabel(String text) throws Exception {
        List<View> cs = Monkey.controls();
        // the very label first ("Hear it" is the song's, not Earth's Address's "Hear its pulsars" above it), then one it starts
        for (View v : cs) {
            if (Monkey.label(v).equals(text)) return v;
        }
        for (View v : cs) {
            if (Monkey.label(v).startsWith(text)) return v;
        }
        // a control with several lines of text (the result screen's "4 frames, all used. | Session report"): any of them
        for (View v : cs) {
            for (String part : Monkey.label(v).split(" \\| ")) {
                if (part.startsWith(text)) return v;
            }
        }
        return null;
    }

    static String labels() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (View v : Monkey.controls()) sb.append(sb.length() > 0 ? " | " : "").append(Monkey.label(v));
        return sb.toString();
    }

    /** Taps the control whose label is (or starts with) {@code text}, and answers a dialog it opens with its first choice. */
    static void press(String text) throws Exception {
        View v = findLabel(text);
        if (v == null) throw new IllegalStateException("no \"" + text + "\" among: " + labels());
        int dialogs = ShadowDialog.getShownDialogs().size();
        try {
            v.performClick();
        } catch (Throwable e) {
            Monkey.crash("tap " + text, e);
            return;
        }
        run(300);
        String asked = Monkey.answerPermissions();
        String d = Monkey.answerDialogs(dialogs, 0);
        run(300);
        Monkey.say("  " + clock() + ": tapped \"" + Monkey.label(v) + "\"" + asked + (d.isEmpty() ? "" : " dialog: " + d) + " -> "
                + Monkey.signature());
    }

    /** Touches and holds the control whose label starts with {@code text}. */
    static void longPress(String text) throws Exception {
        View v = findLabel(text);
        if (v == null) throw new IllegalStateException("no \"" + text + "\" among: " + labels());
        try {
            v.performLongClick();
        } catch (Throwable e) {
            Monkey.crash("hold " + text, e);
            return;
        }
        run(600);
        Monkey.say("  " + clock() + ": held \"" + Monkey.label(v) + "\" -> " + Monkey.signature());
    }

    static void tap(String key) throws Exception {
        if (!Monkey.tapKey(key)) throw new IllegalStateException("no " + key + " on " + Monkey.signature());
        Monkey.say("  " + clock() + ": tapped " + key + " -> " + Monkey.signature());
    }

    /** The phone in the hand for a while (pointing about, not still). */
    static void hold(long ms) throws Exception {
        down = false;
        shake = 0.3;
        run(ms);
    }

    static void putDown() throws Exception {
        down = true;
        shake = 0.0015;
        Monkey.say(String.format(Locale.US, "  %s: put down screen-down", clock()));
    }

    /** Runs until the session is over (a result, a failure, idle again) or {@code maxMs} of fake time. */
    static void follow(long maxMs) throws Exception {
        long start = SystemClock.elapsedRealtime(), end = start + maxMs;
        while (SystemClock.elapsedRealtime() < end) {
            step();
            SessionController.Status st = Monkey.svc.controller().status();
            if ((st.phase == SessionController.Phase.DONE && (st.result != null || st.reading != null))
                    || st.phase == SessionController.Phase.FAILED) {
                run(1500);
                shot("end");
                // a scenario meant to fail says so with expect("the session failed")
                if (st.phase == SessionController.Phase.FAILED) {
                    Monkey.problem(scenario + ": the session failed: " + st.headline + " / " + st.detail.replace('\n', ' '));
                }
                return;
            }
            if (st.phase == SessionController.Phase.IDLE && SystemClock.elapsedRealtime() > start + 5000) {
                Monkey.say("  idle again");
                return;
            }
        }
        Monkey.problem(scenario + ": still " + Monkey.svc.controller().status().phase + " after " + maxMs / 60000 + " min");
    }

    static SessionController.Phase lastPhase;

    /** A picture of the screen each time the phase changes. */
    static void watch() {
        SessionController.Phase p = Monkey.svc.controller().status().phase;
        if (p == lastPhase) return;
        lastPhase = p;
        if (Monkey.ctrl != null && Monkey.a != null && !Monkey.a.isFinishing()) shot(p.name().toLowerCase(Locale.US));
    }

    static String clock() {
        SimCamera c = SimCamera.get();
        return c == null ? "" : String.format(Locale.US, "%6.1f s", (SystemClock.elapsedRealtimeNanos() - c.t0Ns) / 1e9);
    }

    static void run(long ms) throws Exception {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) step();
    }

    /**
     * Moves the fake clock on a step: the main looper's work, the services the app started, the sensors' readings for
     * the step, the controller's status. The clock waits while an exposure that is due back is still being drawn.
     */
    static void step() throws Exception {
        SimCamera cam = SimCamera.get();
        long before = SystemClock.elapsedRealtimeNanos();
        long waited = 0;
        while (cam != null && cam.overdue(before + STEP_MS * 1_000_000L) && waited < 30_000) {
            Thread.sleep(5);
            waited += 5;
        }
        if (waited >= 30_000) Monkey.problem(scenario + ": an exposure took 30 s to draw");
        boolean busy = busy();
        try {
            ShadowLooper.idleMainLooper(STEP_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable e) {
            Monkey.crash("posted work", e);
        }
        feed(before, SystemClock.elapsedRealtimeNanos());
        Intent i;
        while ((i = Monkey.sa.getNextStartedService()) != null) {
            if (i.getComponent() == null || !i.getComponent().getClassName().equals(CaptureService.class.getName())) continue;
            Monkey.checkIntent("service", i);
            try {
                Monkey.svc.onStartCommand(i, 0, ++Monkey.startId);
            } catch (Throwable e) {
                Monkey.crash("service " + i.getAction(), e);
            }
        }
        Monkey.noteStatus();
        watch();
        Thread.sleep(busy ? STEP_MS : Math.max(1, (long) (STEP_MS / speed)));
    }

    /** Whether the phone is busy with work that takes real time (measuring focus, reading the test frame, stacking). */
    static boolean busy() {
        try {
            SessionController c = Monkey.svc.controller();
            if (Boolean.TRUE.equals(Shots.field(c, "focusMeasuring"))) return true;
            Object pf = Shots.field(c, "pfStep");
            if (pf instanceof Integer && (Integer) pf == 3) return true;
            Object up = Shots.field(c, "up");
            if (up != null) {
                java.util.concurrent.BlockingQueue<?> pool = (java.util.concurrent.BlockingQueue<?>) Shots.field(up, "pool");
                if (pool.remainingCapacity() > 1) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** The motion sensors' readings from t0 to t1 (ns): screen-down and still, or held and moving. */
    static void feed(long t0, long t1) {
        int n = 4;
        float[] g = down ? new float[]{0f, 0f, screenUp ? 9.81f : -9.81f} : new float[]{0.4f, 6.9f, 6.9f};
        for (int k = 1; k <= n; k++) {
            long t = t0 + (t1 - t0) * k / n;
            double s = shake * (0.5 + rnd.nextDouble());
            double a = rnd.nextDouble() * Math.PI * 2, b = Math.acos(2 * rnd.nextDouble() - 1);
            send(gyro, t, (float) (s * Math.sin(b) * Math.cos(a)), (float) (s * Math.sin(b) * Math.sin(a)), (float) (s * Math.cos(b)));
            float jit = down ? 0.02f : 0.6f;
            send(accel, t, g[0] + jit * (float) rnd.nextGaussian(), g[1] + jit * (float) rnd.nextGaussian(), g[2] + jit * (float) rnd.nextGaussian());
        }
        send(gravity, t1, g[0], g[1], g[2]);
        if (down && screenUp) {
            // screen-up with the top edge toward headingMag: a turn about the vertical
            double h = Math.toRadians(headingMag) / 2;
            send(rotation, t1, 0f, 0f, (float) -Math.sin(h), (float) Math.cos(h), (float) Math.toRadians(8));
        } else if (down) {
            // screen-down with the top edge toward headingMag: a half-turn about a level axis
            double h = Math.toRadians(headingMag) / 2;
            send(rotation, t1, (float) Math.sin(h), (float) Math.cos(h), 0f, 0f, (float) Math.toRadians(8));
        }
    }

    static void send(Sensor s, long t, float... v) {
        ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(s).setValues(v).setTimestamp(t).build());
    }

    static void shot(String what) {
        Monkey.shot(new Monkey.Screen(scenario, new ArrayList<String>(), null), what);
    }

    // ---- what came of it ----

    static String outcome() {
        SessionController.Status st = Monkey.svc.controller().status();
        return st.phase + ": " + st.headline + (st.detail.isEmpty() ? "" : " / " + st.detail.replace('\n', ' '));
    }

    /** The newest session folder: what's in it, its log, and what the simulated camera did. */
    static void report() throws Exception {
        SessionController.Status st = Monkey.svc.controller().status();
        Monkey.say("");
        Monkey.say("  outcome: " + outcome());
        if (st.result != null) Monkey.say("  result: " + st.result.summary);
        SimCamera cam = SimCamera.get();
        Monkey.say(String.format(Locale.US, "  camera: %d opens, %d captures, %d delivered, %d failed, %d lost, %d aborted", cam.opens,
                cam.captures, cam.delivered, cam.failedShots, cam.lostShots, cam.aborted));
        for (String e : cam.events) Monkey.say("    cam " + e);
        File[] ss = Monkey.root.listFiles();
        if (ss == null || ss.length == 0) {
            Monkey.say("  no session folder");
            return;
        }
        Arrays.sort(ss);
        File d = ss[ss.length - 1];
        Monkey.say("  folder " + d.getName() + ":");
        list(d, "    ");
        File log = new File(d, "log.txt");
        if (log.exists()) {
            Monkey.say("  ---- log.txt");
            BufferedReader r = new BufferedReader(new FileReader(log));
            String line;
            while ((line = r.readLine()) != null) Monkey.say("  | " + line);
            r.close();
        }
    }

    /** The newest session folder's settings and capture record (its session.properties), empty if there's none. */
    static java.util.Properties newestProps() throws Exception {
        java.util.Properties p = new java.util.Properties();
        File[] ss = Monkey.root.listFiles();
        if (ss == null || ss.length == 0) return p;
        Arrays.sort(ss);
        File f = new File(ss[ss.length - 1], "session.properties");
        if (f.exists()) {
            FileInputStream in = new FileInputStream(f);
            p.load(in);
            in.close();
        }
        return p;
    }

    static void list(File d, String ind) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        int frames = 0;
        long bytes = 0;
        for (File f : fs) {
            if (f.isDirectory()) {
                String[] in = f.list();
                Monkey.say(ind + f.getName() + "/ (" + (in == null ? 0 : in.length) + ")");
                if (!f.getName().equals("frames") && !f.getName().equals("stars")) list(f, ind + "  ");
            } else {
                Monkey.say(String.format(Locale.US, "%s%s (%d KB)", ind, f.getName(), f.length() / 1024));
            }
        }
    }

    // ---- the phone ----

    static void setup() throws Exception {
        Monkey.out = new File(System.getProperty("shots.out"), "night");
        Monkey.out.mkdirs();
        Monkey.log = new PrintStream(new FileOutputStream(new File(Monkey.out, "night.log")), true, "UTF-8");
        Monkey.app = RuntimeEnvironment.getApplication();
        Monkey.sa = Shadows.shadowOf(Monkey.app);
        Monkey.sa.grantPermissions(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES, "android.permission.ACCESS_LOCAL_NETWORK", Manifest.permission.READ_MEDIA_IMAGES);
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                Monkey.uncaught.add(new RuntimeException("on thread " + t.getName(), e));
            }
        });
        Monkey.root = SessionController.sessionsRoot(Monkey.app);
        Monkey.pristine = new File[0];
        // the gallery: what the app saves through MediaStore lands in files, to be read back (1.8's Motion Photos)
        FakeMediaStore.install(new File(Monkey.out, "media"));
        // the photo's video: Robolectric has no video encoder, so ffmpeg's (the app's own kept for the scenario without one)
        phoneEncoders = Mp4Writer.factory;
        Mp4Writer.factory = FfmpegVideo.FACTORY;
        // plenty of storage: 64 GB, 40 GB free
        ShadowStatFs.registerStats("/", 16_000_000, 10_000_000, 10_000_000);
        // the motion sensors
        SensorManager sm = (SensorManager) Monkey.app.getSystemService(Context.SENSOR_SERVICE);
        ssm = Shadows.shadowOf(sm);
        gravity = ShadowSensor.newInstance(Sensor.TYPE_GRAVITY);
        gyro = ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE);
        accel = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER);
        rotation = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        for (Sensor s : new Sensor[]{gravity, gyro, accel, rotation}) ssm.addSensor(s);
        // the stars, and a place at 40 N where it's the middle of the night now
        FileInputStream in = new FileInputStream(System.getProperty("night.stars", "app/src/main/assets/stars.csv"));
        catalog = BrightStars.load(in);
        in.close();
        place = new Locator.Place();
        place.latDeg = 40.0;
        double utcH = (System.currentTimeMillis() % 86_400_000L) / 3_600_000.0;
        double lon = -15 * utcH;
        while (lon < -180) lon += 360;
        place.lonDeg = Math.round(lon * 100) / 100.0;
        place.altM = 1600;
        place.accuracyM = 30;
        place.timeMs = System.currentTimeMillis() - 10 * 60_000L;
        place.source = "gps";
        new Prefs(Monkey.app).savePlace(place);
        // the camera
        SimCamera probe = new SimCamera(catalog, System.currentTimeMillis(), place.lonDeg, 25);
        CameraManager cm = (CameraManager) Monkey.app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", characteristics(probe));
        // the app
        Monkey.svc = Robolectric.buildService(CaptureService.class).create().get();
        Monkey.sa.setComponentNameAndServiceForBindService(new ComponentName(Monkey.app, CaptureService.class), Monkey.svc.onBind(new Intent()));
        Monkey.ctrl = Robolectric.buildActivity(MainActivity.class).setup();
        Monkey.a = Monkey.ctrl.get();
        Monkey.pump(1000);
        Monkey.say(String.format(Locale.US, "place %.2f, %.2f; %d stars in the sim's field; speed %.1fx", place.latDeg, place.lonDeg,
                probe.sim.starCount(), speed));
    }

    /** What the Pixel's main camera reports, for a 2040 x 1536 RAW (binned 2x2 from the 4080 x 3072 one). */
    static CameraCharacteristics characteristics(SimCamera cam) {
        CameraCharacteristics cc = ShadowCameraCharacteristics.newCameraCharacteristics();
        ShadowCameraCharacteristics s = Shadow.extract(cc);
        CameraModel t = cam.truth();
        s.set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK);
        s.set(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, new int[]{0, 1, 3});
        s.set(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE, CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
        s.set(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, new Range<Integer>(50, 6400));
        s.set(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY, 800);
        s.set(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, new Range<Long>(10_000L, 16_000_000_000L));
        s.set(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL, 1023);
        s.set(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN, new BlackLevelPattern(new int[]{64, 64, 64, 64}));
        s.set(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB);
        float[] cm = cam.sim.colorMatrixD65();
        Rational[] e = new Rational[9];
        for (int k = 0; k < 9; k++) e[k] = new Rational(Math.round(cm[k] * 10000), 10000);
        s.set(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1, new ColorSpaceTransform(e));
        s.set(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1, CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1_D65);
        s.set(CameraCharacteristics.SENSOR_ORIENTATION, 90);
        s.set(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, new float[]{6.9f});
        s.set(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, new float[]{1.68f});
        s.set(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE, new SizeF(9.792f, 7.3728f));
        s.set(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE, new Size(cam.W, cam.H));
        s.set(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, new Rect(0, 0, cam.W, cam.H));
        s.set(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, new Rect(0, 0, cam.W, cam.H));
        s.set(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION, new float[]{(float) t.fx, (float) t.fy, (float) t.cx, (float) t.cy, 0f});
        s.set(CameraCharacteristics.LENS_DISTORTION, new float[]{(float) t.k1, (float) t.k2, 0f, 0f, 0f});
        s.set(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, SimCamera.MIN_FOCUS);
        s.set(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE, 0.3f);
        s.set(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION, CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE);
        return cc;
    }
}
