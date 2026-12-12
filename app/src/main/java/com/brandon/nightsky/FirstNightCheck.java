package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.StatFs;
import android.util.Size;

import com.brandon.nightsky.processing.CameraFacts;
import com.brandon.nightsky.processing.FirstNight;
import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.Tonight;

import java.util.List;
import java.util.TimeZone;

/**
 * 3.12 First night: the camera check, run by itself the first evening the phone lies still on its charger, screen-down,
 * in the dark, with Night Sky open on its home page (Android lets the camera start only while the app is on screen). It
 * needs no sky: the camera looks up at a dark ceiling, so the check's dark part works too, and a lit room stops it at
 * once (it tries again half an hour later). Nothing is kept but its numbers, as the check from the settings keeps them,
 * and the sessions plan their frames with them from the first night. See {@link FirstNight} for when, and the words.
 */
final class FirstNightCheck {
    interface Host {
        /** Something else has the camera or the screen: a session, an armed plan, another page. */
        boolean busy();

        /** The check ran by itself and stored what it found (main thread). */
        void measured(CameraFacts f);

        /** The screen stays on (the check is about to start, or runs), or may go off. */
        void keepAwake(boolean on);
    }

    /** How often it looks (ms); and once the camera's measured, now and then (the findings can be forgotten in the settings). */
    static final long TICK_MS = 2000, IDLE_MS = 60_000;

    private final Activity a;
    private final Prefs prefs;
    private final Handler main;
    private final Host host;
    private final SharedPreferences sp;
    private MotionMonitor motion;
    private CameraCheck check;
    private String cam;
    private boolean on, awake, idle;
    /** What the check is doing now ("" when none runs), and why it waits, for the tests. */
    volatile String state = "", why = "";

    FirstNightCheck(Activity a, Prefs prefs, Handler main, Host host) {
        this.a = a;
        this.prefs = prefs;
        this.main = main;
        this.host = host;
        sp = a.getSharedPreferences("first-night", Context.MODE_PRIVATE);
    }

    void resume() {
        on = true;
        main.removeCallbacks(tick);
        main.post(tick);
    }

    /** Off the screen: the motion sensors stop, and a check under way stops (it tries again another time). */
    void pause() {
        on = false;
        main.removeCallbacks(tick);
        stopCheck();
        stopMotion();
        setAwake(false);
    }

    /** It's running now. */
    boolean running() {
        return check != null;
    }

    /** When it last ran by itself to the end (UTC ms; 0: never). */
    long ranMs() {
        return sp.getLong("ran", 0);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!on) return;
            step();
            if (on) main.postDelayed(this, idle ? IDLE_MS : TICK_MS);
        }
    };

    private void step() {
        long now = DemonStarActivity.now();
        if (check != null) {
            // picked up, or turned over: stop, and try another time
            if (motion != null && motion.stillNs() == 0) {
                why = "picked up while it checked";
                stopCheck();
                setAwake(false);
            }
            return;
        }
        if (cam == null) cam = FocusCalibrator.cameraOf(a);
        FirstNight.Input in = new FirstNight.Input();
        in.measured = cam == null || !prefs.cameraFacts(cam).isEmpty();
        idle = in.measured;
        if (in.measured) {
            // nothing to do: it looks again now and then
            why = cam == null ? "no camera" : "measured already";
            stopMotion();
            setAwake(false);
            return;
        }
        BatteryInfo b = BatteryInfo.read(a);
        in.charging = b.charging;
        in.busy = host.busy();
        Locator.Place p = Locator.best(a, prefs);
        in.sunAltDeg = p != null ? Tonight.sunAlt(now, p.latDeg, p.lonDeg) : Double.NaN;
        in.nowMs = now;
        in.lastTryMs = sp.getLong("try", 0);
        // the motion sensors only while the rest is right (they cost a little battery)
        in.gravityZ = -9.81;
        in.stillMs = Long.MAX_VALUE;
        FirstNight.Decision pre = FirstNight.decide(in);
        if (pre.verdict != FirstNight.Verdict.RUN) {
            why = pre.why;
            stopMotion();
            setAwake(false);
            return;
        }
        if (motion == null) {
            motion = new MotionMonitor(a);
            motion.start();
        }
        in.gravityZ = motion.known() ? (motion.faceDown() ? -9.81 : 0) : Double.NaN;
        in.stillMs = motion.stillNs() / 1_000_000L;
        FirstNight.Decision d = FirstNight.decide(in);
        why = d.verdict == FirstNight.Verdict.RUN ? "running" : d.why;
        setAwake(d.soon);
        if (d.verdict == FirstNight.Verdict.RUN) start(now);
    }

    private void start(long now) {
        sp.edit().putLong("try", now).apply();
        final CameraCheck[] mine = new CameraCheck[1];
        mine[0] = check = new CameraCheck(a, prefs, main, new CameraCheck.Listener() {
            @Override
            public void onState(String headline, String detail, int percent) {
                if (check == mine[0]) state = headline;
            }

            @Override
            public void onDone(CameraFacts f) {
                if (check != mine[0]) return;
                check = null;
                state = "";
                setAwake(false);
                stopMotion();
                if (f.complete()) {
                    sp.edit().putLong("ran", f.timeMs).apply();
                    host.measured(f);
                }
            }

            @Override
            public void onError(String text) {
                if (check != mine[0]) return;
                check = null;
                state = "";
                setAwake(false);
            }
        });
        check.needDark = true;
        state = "Opening the camera";
        String err = check.start();
        if (err != null) {
            check = null;
            state = "";
        }
    }

    private void stopCheck() {
        if (check == null) return;
        check.stop();
        check = null;
        state = "";
    }

    private void stopMotion() {
        if (motion == null) return;
        motion.stop();
        motion = null;
    }

    private void setAwake(boolean b) {
        if (b == awake) return;
        awake = b;
        host.keepAwake(b);
    }

    // ------------------------------------------------------------------------------------------------
    // what the home page and the plan say

    /** The camera's stored findings, or null before a check got through. */
    static CameraFacts facts(Context c, Prefs prefs) {
        String cam = FocusCalibrator.cameraOf(c);
        String s = cam != null ? prefs.cameraFacts(cam) : "";
        if (s.isEmpty()) return null;
        CameraFacts f = CameraFacts.parse(s);
        return f != null && f.complete() ? f : null;
    }

    /** The Tonight card's "Ready: frames up to 16 s measured last night", for three nights after it was measured ("" otherwise). */
    static String readyLine(Context c, Prefs prefs, long now) {
        CameraFacts f = facts(c, prefs);
        if (f == null || now - f.timeMs > 3 * 86_400_000L || f.timeMs > now + 60_000L) return "";
        return FirstNight.readyLine(f.longestFull(), f.cutTo(), f.timeMs, now, TimeZone.getDefault());
    }

    /** Whether a plan has a meteor session (the Meteors preset's). */
    static boolean meteors(NightPlan p) {
        if (p == null) return false;
        for (NightPlan.Item it : p.items) if (Preset.METEORS.equals(it.preset) && !it.finished()) return true;
        return false;
    }

    /**
     * The meteor night's one line on being ready: the frame length known, room for its longest session (this camera's
     * RAW, its frames stacked in units of the night's trail-free exposure, as a session works it out) and the battery's
     * plan for a cold night.
     */
    static FirstNight.Readiness readiness(Context c, Prefs prefs, List<NightPlan.Item> items, Locator.Place place, long now) {
        CameraFacts f = facts(c, prefs);
        String frames = f == null ? "" : FirstNight.readyLine(f.longestFull(), f.cutTo(), f.timeMs, now, TimeZone.getDefault());
        int w = 0, h = 0;
        long unit = 16_000_000_000L;
        String cam = FocusCalibrator.cameraOf(c);
        if (cam != null) {
            try {
                CameraCharacteristics cc = ((CameraManager) c.getSystemService(Context.CAMERA_SERVICE)).getCameraCharacteristics(cam);
                Size raw = CameraRig.rawSize(cc);
                SensorSpec spec = SensorSpecFactory.build(cc, cam, raw, SensorSpecFactory.geometry(cc, raw));
                w = spec.width;
                h = spec.height;
                double lat = place != null ? place.latDeg : ExposurePlan.DEFAULT_LATITUDE;
                double t = ExposurePlan.trailFreeSeconds(spec.model.fx, lat, ExposurePlan.DRIFT_PX);
                unit = Math.round(Math.max(2.0, Math.min(16.0, t)) * 1e9);
            } catch (Exception | LinkageError e) {
                // a 12.5-megapixel RAW and 16 s units, as a guess
                w = 4080;
                h = 3072;
            }
        }
        long free;
        try {
            free = new StatFs(SessionController.sessionsRoot(c).getAbsolutePath()).getAvailableBytes();
        } catch (IllegalArgumentException e) {
            free = -1;
        }
        BatteryInfo b = BatteryInfo.read(c);
        return FirstNight.readiness(items, frames, w, h, unit, free, b.pct, b.charging);
    }
}
