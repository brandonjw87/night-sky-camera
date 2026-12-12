package com.brandon.nightsky;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.brandon.nightsky.processing.Events;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Coming up's Remind me (3.12), for everything but the meteor showers (those use the shower reminder, {@link
 * MeteorNights}): the afternoon of the night, two hours before sunset, a notification on the phone and the Pixel Watch
 * (Android passes it on); a tap opens the Sky Window at the moment to look, turned to it. Several can be set at once;
 * the alarm waits for the soonest. Kept in the app's own settings, and nothing is sent anywhere.
 */
final class EventReminders {
    static final String PREFS = "sky_events", KEY = "reminders";
    /** PlanReceiver's action for the alarm. */
    static final String ACTION = "com.brandon.nightsky.SKY_EVENT";
    static final String CHANNEL = "sky_events";
    private static final int REQ_ALARM = 7390, NOTIF = 7391;

    private EventReminders() {}

    /** One reminder: the event's key, when it goes off, the moment to look, what to turn to, its words. */
    static final class Reminder {
        String key = "", find = "", title = "", line = "";
        long atMs, showMs;

        JSONObject json() throws JSONException {
            return new JSONObject().put("key", key).put("at", atMs).put("show", showMs).put("find", find).put("title", title).put("line", line);
        }

        static Reminder of(JSONObject o) {
            Reminder r = new Reminder();
            r.key = o.optString("key", "");
            r.atMs = o.optLong("at", 0);
            r.showMs = o.optLong("show", 0);
            r.find = o.optString("find", "");
            r.title = o.optString("title", "");
            r.line = o.optString("line", "");
            return r;
        }
    }

    static List<Reminder> all(Context c) {
        List<Reminder> out = new ArrayList<Reminder>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Reminder.of(a.getJSONObject(i)));
        } catch (JSONException e) {
            // unreadable: none
        }
        return out;
    }

    private static void save(Context c, List<Reminder> rs) {
        JSONArray a = new JSONArray();
        try {
            for (Reminder r : rs) a.put(r.json());
        } catch (JSONException e) {
            return;
        }
        prefs(c).edit().putString(KEY, a.toString()).commit();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether the event with this key has a reminder. */
    static boolean has(Context c, String key) {
        for (Reminder r : all(c)) if (r.key.equals(key)) return true;
        return false;
    }

    /** Sets a reminder for an event, going off at {@code atMs}. */
    static void add(Context c, Events.Event e, long atMs) {
        List<Reminder> rs = all(c);
        for (int i = rs.size() - 1; i >= 0; i--) if (rs.get(i).key.equals(e.key())) rs.remove(i);
        Reminder r = new Reminder();
        r.key = e.key();
        r.atMs = atMs;
        r.showMs = e.atMs;
        r.find = e.find;
        r.title = e.title;
        r.line = e.line;
        rs.add(r);
        save(c, rs);
        schedule(c);
    }

    static void cancel(Context c, String key) {
        List<Reminder> rs = all(c);
        for (int i = rs.size() - 1; i >= 0; i--) if (rs.get(i).key.equals(key)) rs.remove(i);
        save(c, rs);
        schedule(c);
    }

    /** The alarm set for the soonest reminder (or none). */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long soonest = Long.MAX_VALUE;
        for (Reminder r : all(c)) soonest = Math.min(soonest, r.atMs);
        PendingIntent pi = alarmIntent(c);
        if (soonest == Long.MAX_VALUE) {
            am.cancel(pi);
            return;
        }
        long at = Math.max(System.currentTimeMillis() + 5_000L, soonest);
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException ex) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    /** After a restart (alarms are forgotten): the ones whose night hasn't gone by, set again. */
    static void restore(Context c) {
        long now = System.currentTimeMillis();
        List<Reminder> rs = all(c), keep = new ArrayList<Reminder>();
        for (Reminder r : rs) if (r.showMs + 6 * 3600_000L > now) keep.add(r);
        if (keep.size() != rs.size()) save(c, keep);
        schedule(c);
    }

    /** The alarm went off: each reminder that's due, notified and dropped; the next one's alarm set. */
    static void onAlarm(Context c) {
        long now = System.currentTimeMillis();
        List<Reminder> rs = all(c), keep = new ArrayList<Reminder>();
        for (Reminder r : rs) {
            if (r.atMs <= now + 60_000L) {
                if (r.showMs + 6 * 3600_000L > now) notifyOne(c, r);
            } else {
                keep.add(r);
            }
        }
        save(c, keep);
        schedule(c);
    }

    static void notifyOne(Context c, Reminder r) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        channel(c);
        Intent i = new Intent(c, SkyWindowActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(TimeTravelUi.EXTRA_SHOW_AT, r.showMs).putExtra(SkyWindowActivity.EXTRA_FIND, r.find);
        int id = NOTIF + (r.key.hashCode() & 0xFFFF);
        PendingIntent open = PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String text = r.line + " Tap to see it in the Sky Window.";
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(MainActivity.RED)
                .setContentTitle("Tonight: " + r.title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true);
        nm.notify(id, b.build());
    }

    static void channel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Sky events", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("The afternoon before something in the sky you asked to be reminded about: the Moon by a planet, an eclipse");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }

    private static PendingIntent alarmIntent(Context c) {
        Intent i = new Intent(c, PlanReceiver.class).setAction(ACTION);
        return PendingIntent.getBroadcast(c, REQ_ALARM, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
