package com.brandon.nightsky;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.PassAlert;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.List;
import java.util.TimeZone;

/**
 * Space station alerts (3.6): a buzz on the phone, and on the Pixel Watch (Android passes the notification on), a few
 * minutes before each bright pass of a station with people on board, saying where to look. A tap opens the Sky tab,
 * which shows the pass and turns you to the station as soon as it's up.
 * <p>
 * One exact alarm at a time, for the next pass worth it ({@link PassAlert}), worked out from the orbits the app keeps:
 * when the app opens, every couple of hours ({@link SkyJob}, which also keeps the orbits fresh), after a restart, and
 * after each alert. Nothing is sent anywhere. During a long exposure the alert is silent: a buzzing phone would shake
 * the camera.
 */
final class PassAlerts {
    static final String CHANNEL = "station_passes";
    static final int NOTIF = 71;
    private static final int REQ_ALARM = 70, REQ_OPEN = 72, REQ_OFF = 73;
    static final String EXTRA_NORAD = "norad", EXTRA_START = "startMs";

    private PassAlerts() {}

    private static volatile long plannedAt;

    /** Works the next alert out again, on a background thread, unless it was in the last five minutes. */
    static void planSoon(Context c) {
        if (System.currentTimeMillis() - plannedAt < 5 * 60_000L) return;
        planSoon(c, true);
    }

    /** Works the next alert out again, on a background thread (now: a setting changed). */
    static void planSoon(Context c, boolean now) {
        plannedAt = System.currentTimeMillis();
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    planNow(app);
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "station alerts", e);
                }
            }
        }, "station-alerts").start();
    }

    /**
     * Works the next alert out now (not on the main thread): the alarm for the next pass worth it, or none. Returns that
     * pass, or null (alerts off, no place, no orbits, or no pass worth it in the next day and a half).
     */
    static SkyWindow.Pass planNow(Context c) {
        Prefs prefs = new Prefs(c);
        cancelAlarm(c);
        if (!prefs.stationAlerts()) {
            prefs.setNextAlert(0, 0);
            return null;
        }
        // every couple of hours: the orbits kept fresh, and this worked out again
        SkyJob.schedule(c);
        long now = System.currentTimeMillis();
        List<SkyWindow.Pass> ps = passes(c, prefs, now, 36);
        SkyWindow.Pass next = ps == null ? null : PassAlert.next(ps, now, prefs.alertedPass());
        if (next == null) {
            prefs.setNextAlert(0, 0);
            return null;
        }
        setAlarm(c, PassAlert.alertAt(next, now), next);
        prefs.setNextAlert(next.norad, next.startMs);
        return next;
    }

    /** The stations' passes from {@code fromMs} for {@code hours}, with orbits fresh enough to trust; null if unknown. */
    static List<SkyWindow.Pass> passes(Context c, Prefs prefs, long fromMs, double hours) {
        Locator.Place p = Locator.best(c, prefs);
        if (p == null) return null;
        SatCatalog cat = Satellites.catalogNow(c);
        if (cat == null) return null;
        List<SatCatalog.Sat> fresh = new java.util.ArrayList<SatCatalog.Sat>();
        double jd = Astro.jdUtc(fromMs);
        for (SatCatalog.Sat s : cat.all()) {
            if (PassAlert.station(s.norad) && s.ageDays(jd) <= PassAlert.MAX_AGE_DAYS) fresh.add(s);
        }
        if (fresh.isEmpty()) return null;
        return SkyWindow.stationPasses(fresh, p.latDeg, p.lonDeg, fromMs, hours);
    }

    /**
     * The Tonight card's words about the space station (not on the main thread): the next bright pass in the next three
     * days, or why it isn't known. The orbits are downloaded first if they're missing or old (and the phone is online).
     */
    static String cardLine(Context c) {
        Prefs prefs = new Prefs(c);
        if (Locator.best(c, prefs) == null) return "Allow location to see when the space station flies over you.";
        if (!prefs.satelliteData()) return "The space station's passes need the satellites' orbits: turn on satellite data in Settings.";
        long now = System.currentTimeMillis();
        List<SkyWindow.Pass> ps = passes(c, prefs, now - 10 * 60_000L, 72);
        if (ps == null) {
            Satellites.refreshNow(c, false);
            ps = passes(c, prefs, now - 10 * 60_000L, 72);
        }
        if (ps == null) return "The space station's orbit downloads by itself when the phone is online.";
        SkyWindow.Pass p = PassAlert.upcoming(ps, now);
        if (p == null) {
            return "No bright pass of the space station in the next 3 days. They come in runs of a week or two, a few weeks apart.";
        }
        return PassAlert.card(p, now, TimeZone.getDefault());
    }

    /** The alarm went off (not on the main thread): the alert, if the pass is still coming, then the next one planned. */
    static void onAlarm(Context c, int norad, long startMs) {
        Prefs prefs = new Prefs(c);
        if (!prefs.stationAlerts()) return;
        long now = System.currentTimeMillis();
        // the pass as the orbits say now (they may have been updated since): the same station within ten minutes
        List<SkyWindow.Pass> ps = passes(c, prefs, now - 10 * 60_000L, 2);
        SkyWindow.Pass hit = null;
        if (ps != null) {
            for (SkyWindow.Pass p : ps) {
                if (p.norad == norad && Math.abs(p.startMs - startMs) < 10 * 60_000L && p.endMs > now && PassAlert.worth(p)) {
                    hit = p;
                    break;
                }
            }
        }
        if (hit != null && !PassAlert.key(hit).equals(prefs.alertedPass())) {
            notifyPass(c, hit, now);
            prefs.setAlertedPass(PassAlert.key(hit));
        }
        planNow(c);
    }

    /** Whether the camera is taking a photo now (an alert then makes no sound and doesn't buzz). */
    static boolean shooting() {
        CaptureService svc = CaptureService.instance;
        SessionController ctl = svc != null ? svc.controller() : null;
        if (ctl == null) return false;
        switch (ctl.status().phase) {
            case STEADY:
            case FOCUS:
            case PREFLIGHT:
            case COUNTDOWN:
            case CAPTURING:
            case PAUSED:
                return true;
            default:
                return false;
        }
    }

    static void notifyPass(Context c, SkyWindow.Pass p, long now) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        channel(c);
        String title = PassAlert.title(p, now), text = PassAlert.text(p, TimeZone.getDefault());
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(MainActivity.RED)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text + " Tap to open the Sky tab: it points you to it."))
                .setContentIntent(openSky(c, p))
                .addAction(new Notification.Action.Builder(null, "No more alerts", stopIntent(c)).build())
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                // a countdown to the moment it appears, and gone once it has passed
                .setWhen(p.startMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(Math.max(60_000L, p.endMs - now + 60_000L));
        if (shooting()) {
            // quiet, by the public route Plans uses: a group that alerts only through its summary, and this one has none
            b.setGroup("nightsky.quiet").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY);
        }
        nm.notify(NOTIF, b.build());
    }

    static void channel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Space station passes", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("A few minutes before the space station flies over where you are, bright enough to see");
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 180, 120, 180, 120, 420});
        nm.createNotificationChannel(ch);
    }

    /** Opens the Sky tab on the pass: its card first, the station itself once it's up. */
    static PendingIntent openSky(Context c, SkyWindow.Pass p) {
        Intent i = new Intent(c, SkyWindowActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(SkyWindowActivity.EXTRA_STATION, p.norad)
                .putExtra(SkyWindowActivity.EXTRA_STATION_AT, p.startMs)
                .putExtra(SkyWindowActivity.EXTRA_FROM, "alert");
        return PendingIntent.getActivity(c, REQ_OPEN, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent stopIntent(Context c) {
        Intent i = new Intent(c, PlanReceiver.class).setAction(PlanReceiver.ACTION_PASS_OFF);
        return PendingIntent.getBroadcast(c, REQ_OFF, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** "No more alerts", from the notification: the setting off, the alarm and the notification gone. */
    static void stop(Context c) {
        new Prefs(c).setStationAlerts(false);
        cancelAlarm(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF);
    }

    private static PendingIntent alarmIntent(Context c, int norad, long startMs) {
        Intent i = new Intent(c, PlanReceiver.class).setAction(PlanReceiver.ACTION_PASS).putExtra(EXTRA_NORAD, norad).putExtra(EXTRA_START, startMs);
        return PendingIntent.getBroadcast(c, REQ_ALARM, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void setAlarm(Context c, long atMs, SkyWindow.Pass p) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = alarmIntent(c, p.norad, p.startMs);
        try {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi);
                return;
            }
        } catch (SecurityException e) {
            android.util.Log.w("NightSky", "exact alarm refused", e);
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi);
    }

    static void cancelAlarm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c, 0, 0));
    }
}
