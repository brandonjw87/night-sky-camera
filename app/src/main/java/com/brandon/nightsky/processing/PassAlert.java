package com.brandon.nightsky.processing;

import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Space station alerts (3.6): which passes are worth a buzz on the phone and the watch, when it comes, and what it says.
 * <p>
 * Only the stations with people on board, and only passes worth going outside for: high enough to clear the trees and
 * houses, and bright enough to see from a town ({@link #MIN_ALT}, {@link #MAX_MAG}). The alert comes {@link #LEAD_MS}
 * before the station climbs past 10 degrees lit by the Sun, time to put shoes on.
 */
public final class PassAlert {
    /** How long before a pass the alert comes (ms). */
    public static final long LEAD_MS = 5 * 60_000L;
    /** A pass worth an alert reaches this high (degrees) and this bright (magnitude) at least. */
    public static final double MIN_ALT = 25, MAX_MAG = 0.0;
    /** Orbital elements older than this (days) at the pass aren't trusted to the minute. */
    public static final double MAX_AGE_DAYS = 7;

    private PassAlert() {}

    /** The International Space Station and China's Tiangong: the ones with people on board. */
    public static boolean station(int norad) {
        return norad == 25544 || norad == 48274;
    }

    /** Whether a pass is worth an alert. */
    public static boolean worth(SkyWindow.Pass p) {
        return p != null && station(p.norad) && p.maxAltDeg >= MIN_ALT && p.mag <= MAX_MAG;
    }

    /** A pass's name for the alerts already given (a station and its minute). */
    public static String key(SkyWindow.Pass p) {
        return p.norad + "@" + p.startMs / 60_000L;
    }

    /**
     * The next pass worth an alert whose alert is still to come (at least 30 seconds from {@code nowMs}), and not the one
     * already given ({@code doneKey}); null if none. A pass starting within the lead time is still alerted, at once.
     */
    public static SkyWindow.Pass next(List<SkyWindow.Pass> passes, long nowMs, String doneKey) {
        if (passes == null) return null;
        SkyWindow.Pass best = null;
        for (SkyWindow.Pass p : passes) {
            if (!worth(p) || p.startMs < nowMs + 30_000L) continue;
            if (doneKey != null && doneKey.equals(key(p))) continue;
            if (best == null || p.startMs < best.startMs) best = p;
        }
        return best;
    }

    /** The pass worth an alert that's on now or comes next (its end still to come); null if none. */
    public static SkyWindow.Pass upcoming(List<SkyWindow.Pass> passes, long nowMs) {
        if (passes == null) return null;
        SkyWindow.Pass best = null;
        for (SkyWindow.Pass p : passes) {
            if (!worth(p) || p.endMs <= nowMs) continue;
            if (best == null || p.startMs < best.startMs) best = p;
        }
        return best;
    }

    /** A pass's day from now: "tonight", "this morning", "tomorrow night", "Saturday evening". */
    public static String day(long ms, long nowMs, TimeZone tz) {
        java.util.Calendar a = java.util.Calendar.getInstance(tz, Locale.US), b = java.util.Calendar.getInstance(tz, Locale.US);
        a.setTimeInMillis(nowMs);
        b.setTimeInMillis(ms);
        int h = b.get(java.util.Calendar.HOUR_OF_DAY);
        String part = h < 12 ? "morning" : h < 17 ? "afternoon" : h < 21 ? "evening" : "night";
        long days = Math.round((midnight(b) - midnight(a)) / 86_400_000.0);
        if (days == 0) return h >= 17 ? "tonight" : "this " + part;
        if (days == 1) return "tomorrow " + part;
        return new java.text.SimpleDateFormat("EEEE", Locale.US).format(b.getTime()) + " " + part;
    }

    private static long midnight(java.util.Calendar c) {
        java.util.Calendar m = (java.util.Calendar) c.clone();
        m.set(java.util.Calendar.HOUR_OF_DAY, 12);
        m.set(java.util.Calendar.MINUTE, 0);
        m.set(java.util.Calendar.SECOND, 0);
        m.set(java.util.Calendar.MILLISECOND, 0);
        return m.getTimeInMillis();
    }

    /**
     * The Tonight card's words for a pass: "The space station, tomorrow evening: look west at 6:12 PM. It climbs to 54°
     * (high) in the south-west and leaves in the north-east at 6:17 PM. Brighter than any star."
     */
    public static String card(SkyWindow.Pass p, long nowMs, TimeZone tz) {
        String t = text(p, tz);
        if (p.startMs <= nowMs) {
            return String.format(Locale.US, "%s is up now! It climbs to %d° in the %s and leaves in the %s at %s. %s.", cap(who(p.norad)),
                    Math.round(p.maxAltDeg), Probes.compass(p.peakAzDeg), Probes.compass(p.endAzDeg), SkyWindow.clock(p.endMs, tz), cap(bright(p.mag)));
        }
        return cap(who(p.norad)) + ", " + day(p.startMs, nowMs, tz) + ": " + Character.toLowerCase(t.charAt(0)) + t.substring(1);
    }

    /** When the alert for a pass goes off (ms): {@link #LEAD_MS} before, but never before now. */
    public static long alertAt(SkyWindow.Pass p, long nowMs) {
        return Math.max(nowMs, p.startMs - LEAD_MS);
    }

    /** "the space station" or "China's space station". */
    public static String who(int norad) {
        return norad == 48274 ? "China's space station" : "the space station";
    }

    /** "The space station in 5 minutes!", "The space station now!" */
    public static String title(SkyWindow.Pass p, long nowMs) {
        long min = Math.round((p.startMs - nowMs) / 60_000.0);
        String w = cap(who(p.norad));
        return min <= 0 ? w + " now!" : String.format(Locale.US, "%s in %d minute%s!", w, min, min == 1 ? "" : "s");
    }

    /**
     * "Look west at 6:12 PM. It climbs to 54° (high) in the south-west and leaves in the north-east at 6:17. Brighter than
     * any star." The words for the notification and the watch.
     */
    public static String text(SkyWindow.Pass p, TimeZone tz) {
        String high = p.maxAltDeg >= 70 ? " (nearly overhead)" : p.maxAltDeg >= 45 ? " (high)" : "";
        return String.format(Locale.US, "Look %s at %s. It climbs to %d°%s in the %s and leaves in the %s at %s. %s.",
                Probes.compass(p.startAzDeg), SkyWindow.clock(p.startMs, tz), Math.round(p.maxAltDeg), high, Probes.compass(p.peakAzDeg),
                Probes.compass(p.endAzDeg), SkyWindow.clock(p.endMs, tz), cap(bright(p.mag)));
    }

    /** "nearly as bright as Venus", "brighter than any star", "as bright as the brightest stars", "easy to see". */
    public static String bright(double mag) {
        if (mag <= -3.5) return "nearly as bright as Venus";
        if (mag <= -1.5) return "brighter than any star";
        if (mag <= 0.5) return "as bright as the brightest stars";
        return "easy to see from a dark place";
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
