package com.brandon.nightsky;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.brandon.nightsky.processing.NightGuide;

import java.util.TimeZone;

/**
 * A big meteor shower's night (3.6): a reminder on the afternoon of its best night, on the phone and the Pixel Watch
 * (Android passes the notification on), and a tap on it plans the whole night in one go: the Meteors preset from full
 * darkness (or moonset) until dawn ({@link NightGuide#meteorNight}). Nothing is sent anywhere.
 */
final class MeteorNights {
    static final String CHANNEL = "meteor_nights";
    static final int NOTIF = 74;
    private static final int REQ_ALARM = 75, REQ_OPEN = 76;
    static final String EXTRA_SHOWER = "shower", EXTRA_NIGHT = "night";
    /** MainActivity's extra: plan tonight as a meteor night. */
    static final String EXTRA_PLAN = "meteorNight";

    private MeteorNights() {}

    /** The reminder's key for a shower's night ("GEM@2026-12-13"). */
    static String key(NightGuide.ShowerAhead a) {
        return a.shower.code + "@" + a.night;
    }

    /** Whether the reminder for this night is set. */
    static boolean reminding(Prefs prefs, NightGuide.ShowerAhead a) {
        return a != null && key(a).equals(prefs.showerReminder());
    }

    /** When the reminder goes off: two hours before sunset on the night (at once if that's gone by). */
    static long remindAt(NightGuide.ShowerAhead a, long nowMs) {
        long at = a.sky != null && a.sky.sunsetMs > 0 ? a.sky.sunsetMs - 2 * 3600_000L : NightGuide.at(a.night, 15, 0, TimeZone.getDefault());
        return Math.max(nowMs + 60_000L, at);
    }

    /** Sets the reminder for a shower's best night. */
    static void remind(Context c, NightGuide.ShowerAhead a) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = remindAt(a, System.currentTimeMillis());
        PendingIntent pi = alarmIntent(c, a.shower.code, a.night);
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
        new Prefs(c).setShowerReminder(key(a), at);
    }

    static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c, "", ""));
        new Prefs(c).setShowerReminder("", 0);
    }

    /** After a restart (alarms are forgotten): the reminder set again if its night hasn't gone by. */
    static void restore(Context c) {
        Prefs prefs = new Prefs(c);
        String k = prefs.showerReminder();
        int at = k.indexOf('@');
        if (at < 0) return;
        long when = prefs.showerReminderAt(), now = System.currentTimeMillis();
        if (when <= 0 || now > when + 12 * 3600_000L) {
            prefs.setShowerReminder("", 0);
            return;
        }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(now + 60_000L, when), alarmIntent(c, k.substring(0, at), k.substring(at + 1)));
    }

    private static PendingIntent alarmIntent(Context c, String code, String night) {
        Intent i = new Intent(c, PlanReceiver.class).setAction(PlanReceiver.ACTION_SHOWER).putExtra(EXTRA_SHOWER, code).putExtra(EXTRA_NIGHT, night);
        return PendingIntent.getBroadcast(c, REQ_ALARM, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The reminder went off (not on the main thread): tonight's words worked out again, and the notification. */
    static void onAlarm(Context c, String code, String night) {
        Prefs prefs = new Prefs(c);
        prefs.setShowerReminder("", 0);
        Locator.Place p = Locator.best(c, prefs);
        long now = System.currentTimeMillis();
        NightGuide.ShowerAhead a = p != null ? NightGuide.nextShower(now, p.latDeg, p.lonDeg, TimeZone.getDefault(), 1, Double.NaN) : null;
        String title, text;
        if (a != null && a.shower.code.equals(code) && a.nights == 0) {
            title = "The " + a.shower.name + " are tonight!";
            text = a.line;
        } else {
            title = "Tonight: a meteor shower";
            text = "Tonight is its best night.";
        }
        notifyNight(c, title, text + " Tap to plan the night: the phone shoots the sky until dawn and keeps every meteor.");
    }

    static void notifyNight(Context c, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        channel(c);
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_PLAN, true);
        PendingIntent open = PendingIntent.getActivity(c, REQ_OPEN, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(MainActivity.RED)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true);
        nm.notify(NOTIF, b.build());
    }

    static void channel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Meteor shower nights", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("The afternoon of a big meteor shower's best night, when you asked to be reminded");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }
}
