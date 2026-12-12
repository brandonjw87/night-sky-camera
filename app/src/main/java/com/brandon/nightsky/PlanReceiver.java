package com.brandon.nightsky;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.brandon.nightsky.processing.NightPlan;

/**
 * The night plan's alarms (E2) and the phone's restarts. A start alarm goes to the capture service, which has
 * been waiting in the foreground since the plan was armed; if it isn't there any more (the phone or the app
 * restarted), Android won't let the camera start from the background, so Brandon gets a notification to re-arm
 * with one tap. The morning alarm posts the night's summary; the evening one says tonight's plan isn't armed. Since 3.6
 * also the space station alerts' alarm ({@link PassAlerts}).
 */
public final class PlanReceiver extends BroadcastReceiver {
    static final String ACTION_START = "com.brandon.nightsky.PLAN_START";
    static final String ACTION_MORNING = "com.brandon.nightsky.PLAN_MORNING";
    static final String ACTION_EVENING = "com.brandon.nightsky.PLAN_EVENING";
    /** Space station alerts (3.6): a pass is a few minutes away; and "No more alerts" from the notification. */
    static final String ACTION_PASS = "com.brandon.nightsky.STATION_PASS";
    static final String ACTION_PASS_OFF = "com.brandon.nightsky.STATION_PASS_OFF";
    /** A big meteor shower's night (3.6): the afternoon's reminder. */
    static final String ACTION_SHOWER = "com.brandon.nightsky.SHOWER_NIGHT";

    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent != null ? intent.getAction() : null;
        if (a == null) return;
        long now = System.currentTimeMillis();
        if (ACTION_PASS.equals(a)) {
            // the orbits are read and the passes worked out off the main thread
            final PendingResult r = goAsync();
            final Context app = c.getApplicationContext();
            final int norad = intent.getIntExtra(PassAlerts.EXTRA_NORAD, 0);
            final long start = intent.getLongExtra(PassAlerts.EXTRA_START, 0);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        PassAlerts.onAlarm(app, norad, start);
                    } catch (RuntimeException e) {
                        android.util.Log.w("NightSky", "station alert", e);
                    } finally {
                        r.finish();
                    }
                }
            }, "station-alert").start();
            return;
        }
        if (ACTION_PASS_OFF.equals(a)) {
            PassAlerts.stop(c);
            return;
        }
        if (EventReminders.ACTION.equals(a)) { // 3.12 Sky Window: a Coming up reminder
            EventReminders.onAlarm(c);
            return;
        }
        if (ACTION_SHOWER.equals(a)) {
            // the shower's words for tonight are worked out off the main thread
            final PendingResult r = goAsync();
            final Context app = c.getApplicationContext();
            final String code = intent.getStringExtra(MeteorNights.EXTRA_SHOWER), night = intent.getStringExtra(MeteorNights.EXTRA_NIGHT);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        MeteorNights.onAlarm(app, code != null ? code : "", night != null ? night : "");
                    } catch (RuntimeException e) {
                        android.util.Log.w("NightSky", "meteor night", e);
                    } finally {
                        r.finish();
                    }
                }
            }, "meteor-night").start();
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            // a restart or an update forgets the alarms: the next station alert and a meteor night's reminder set again
            PassAlerts.planSoon(c);
            MeteorNights.restore(c);
            EventReminders.restore(c); // 3.12 Sky Window: Coming up's reminders set again
        }
        if (ACTION_START.equals(a)) {
            CaptureService svc = CaptureService.instance;
            if (svc != null) {
                // runs on the main thread like the service; it takes its own wake lock before this returns
                svc.onPlanAlarm();
                return;
            }
            NightPlan p = Plans.load(c);
            if (p != null && p.armed && !p.finished()) {
                p.note(now, "the start alarm found the app stopped: waiting to be re-armed");
                Plans.save(c, p);
                Plans.notifyRearm(c, "The app was stopped while the plan was armed.");
            }
        } else if (ACTION_MORNING.equals(a)) {
            NightPlan p = Plans.load(c);
            if (p == null || p.armed || p.summaryDone) return;
            Plans.notifyMorning(c, p);
        } else if (ACTION_EVENING.equals(a)) {
            NightPlan p = Plans.load(c);
            if (p == null || p.armed || p.finished()) return;
            Plans.notifyEvening(c, p);
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a);
            NightPlan p = Plans.load(c);
            if (p == null) return;
            if (p.armed && !p.finished()) {
                p.note(now, boot ? "the phone restarted: waiting to be re-armed" : "the app was updated: waiting to be re-armed");
                Plans.save(c, p);
                Plans.notifyRearm(c, boot ? "The phone restarted while tonight's plan was armed."
                        : "The app was updated while tonight's plan was armed.");
            } else if (!p.armed && !p.finished() && boot) {
                // a restart forgets alarms: set the evening reminder again
                Plans.remindToArm(c, p, null, now);
            } else if (!p.armed && p.finished() && !p.summaryDone && boot) {
                // and the morning summary's
                long ended = 0;
                for (NightPlan.Item it : p.items) ended = Math.max(ended, it.endedMs);
                long at = NightPlan.morningMs(null, ended > 0 ? ended : now, p.zone);
                if (at <= now) Plans.notifyMorning(c, p);
                else Plans.setMorningAlarm(c, at);
            }
        }
    }
}
