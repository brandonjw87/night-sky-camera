package com.brandon.nightsky.processing;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The first night right (3.12). How long each frame can be is the Pixel's to decide, and the app finds out the first
 * time it asks (or in the camera check), so a family's first session could start with shorter frames than it needs. So
 * the camera check runs by itself the first evening the phone lies still on its charger, screen-down, in the dark: it
 * needs no sky, only the dark (the camera looks at a dark ceiling, so the check's dark part works too). Then the Tonight
 * card says so ("Ready: frames up to 16 s measured last night"), and the meteor-night plan has one line on being ready:
 * the frame length known, room for its longest session (the same rule as the check before each session,
 * {@link Preflight}), and the battery's plan for a cold night.
 */
public final class FirstNight {
    private FirstNight() {}

    /** Still this long (on the charger, screen-down) before the check starts by itself (ms). */
    public static final long STILL_MS = 20_000;
    /** Night outside: the Sun at least this far down (degrees), so the room is as dark as it gets. */
    public static final double SUN_DEG = -6;

    /** The Sun's height (degrees) at a place given in degrees (Tonight's sums take radians). */
    public static double sunAltDeg(long nowMs, double latDeg, double lonDeg) {
        return Tonight.sunAlt(nowMs, latDeg * Astro.DEG, lonDeg * Astro.DEG);
    }
    /** After a try that found the room lit (or was stopped), the next waits this long (ms). */
    public static final long RETRY_MS = 30 * 60_000L;
    /** Screen-down: gravity at least this much into the screen (m/s², of 9.8: within about 30° of flat). */
    public static final double DOWN_G = 8.5;

    /** What the phone knows now. */
    public static final class Input {
        /** The camera's been measured (a check stored its findings): nothing to do. */
        public boolean measured;
        public boolean charging;
        /** Gravity along the screen's own axis (m/s²; -9.8 lying screen-down, +9.8 screen-up; NaN: not known). */
        public double gravityZ = Double.NaN;
        /** How long the phone has lain still (ms). */
        public long stillMs;
        /** The Sun's height here now (degrees; NaN: no place). */
        public double sunAltDeg = Double.NaN;
        /** Something else has the camera or the screen: a session, an armed plan, another page. */
        public boolean busy;
        public long nowMs, lastTryMs;
    }

    /** Run it now, wait (and why), or never (measured already). */
    public enum Verdict {RUN, WAIT, NEVER}

    public static final class Decision {
        public Verdict verdict = Verdict.WAIT;
        /** Why it waits, in a few words ("not on the charger"). */
        public String why = "";
        /** All but the stillness is right: the screen stays on meanwhile, so its timeout doesn't end the chance. */
        public boolean soon;
    }

    public static Decision decide(Input in) {
        Decision d = new Decision();
        if (in.measured) {
            d.verdict = Verdict.NEVER;
            d.why = "measured already";
            return d;
        }
        if (in.busy) d.why = "busy";
        else if (!in.charging) d.why = "not on the charger";
        else if (Double.isNaN(in.gravityZ) || in.gravityZ > -DOWN_G) d.why = "not lying screen-down";
        else if (Double.isNaN(in.sunAltDeg)) d.why = "no place to know the night by";
        else if (in.sunAltDeg > SUN_DEG) d.why = "not night yet";
        else if (in.lastTryMs > 0 && in.nowMs - in.lastTryMs < RETRY_MS) d.why = "tried a little while ago";
        if (!d.why.isEmpty()) return d;
        d.soon = true;
        if (in.stillMs < STILL_MS) {
            d.why = "not still long enough";
            return d;
        }
        d.verdict = Verdict.RUN;
        return d;
    }

    // ------------------------------------------------------------------------------------------------
    // what the Tonight card says

    /**
     * "Ready: frames up to 16 s measured last night": the longest exposure the camera gave in full ({@code fullNs}), or
     * the length it cut the night's frames to ({@code cutNs} > 0: the camera's limit), and when it was measured. "" when
     * nothing was.
     */
    public static String readyLine(long fullNs, long cutNs, long measuredMs, long nowMs, TimeZone tz) {
        long ns = cutNs > 0 ? cutNs : fullNs;
        if (ns <= 0 || measuredMs <= 0) return "";
        return "Ready: frames up to " + secs(ns) + (cutNs > 0 ? " (the camera's limit)" : "") + " measured " + when(measuredMs, nowMs, tz);
    }

    /** "16 s", "2.5 s". */
    public static String secs(long ns) {
        double s = ns / 1e9;
        return Math.abs(s - Math.rint(s)) < 0.05 ? Math.round(s) + " s" : String.format(Locale.US, "%.1f s", s);
    }

    /** "tonight", "last night", "on Dec 9": the night (noon to noon) a moment belongs to, from now. */
    public static String when(long ms, long nowMs, TimeZone tz) {
        String a = ShowerPicture.nightOf(ms, tz), b = ShowerPicture.nightOf(nowMs, tz);
        if (a.equals(b)) return "tonight";
        if (a.equals(ShowerPicture.nightOf(nowMs - 86_400_000L, tz))) return "last night";
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms - 12 * 3600_000L);
        String[] mon = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        return "on " + mon[c.get(Calendar.MONTH)] + " " + c.get(Calendar.DAY_OF_MONTH);
    }

    // ------------------------------------------------------------------------------------------------
    // the meteor night's one line on being ready

    /**
     * The storage a session takes (bytes), as the session itself works it out: two bytes a pixel for each stacked unit
     * of frames ({@code unitNs} long, the target exposure: frames cut shorter are stacked in units this long), two more,
     * and 400 MB to spare.
     */
    public static long needBytes(int width, int height, int durationSec, long unitNs) {
        long units = Math.max(1, Math.round(durationSec * 1e9 / Math.max(1, unitNs)));
        return 2L * width * height * (units + 2) + (400L << 20);
    }

    /** The plan's longest session (seconds; 0: none). */
    public static int longestSec(List<NightPlan.Item> items) {
        int best = 0;
        for (NightPlan.Item it : items) best = Math.max(best, it.durationSec);
        return best;
    }

    /** The plan's sessions in all (seconds). */
    public static int totalSec(List<NightPlan.Item> items) {
        int sum = 0;
        for (NightPlan.Item it : items) sum += it.durationSec;
        return sum;
    }

    /** What the check before each session would say of this much free space for a session that needs {@code need}. */
    public static Preflight.Item storage(long freeBytes, long needBytes) {
        Preflight.Input in = new Preflight.Input();
        in.freeBytes = freeBytes;
        in.needBytes = needBytes;
        Preflight.Report r = new Preflight.Report();
        Preflight.checkStorage(in, r);
        return r.items.isEmpty() ? null : r.items.get(0);
    }

    /** The night's battery use (%), planned as for a cold battery: half again the use, and each session's developing. */
    public static double coldUsePct(List<NightPlan.Item> items) {
        return Preflight.DEFAULT_DRAIN * 1.5 * totalSec(items) / 3600.0 + Preflight.DEVELOP_PCT * items.size();
    }

    /** The plan's readiness, in parts and as the one line. */
    public static final class Readiness {
        public String line = "";
        /** The free space's verdict for the longest session (null: free space not known). */
        public Preflight.Level storage;
        public long needBytes;
        /** The night's use on a cold battery (%), and whether that means a charger or a power bank. */
        public double usePct;
        public boolean plugIn;
    }

    /**
     * The meteor night's one line: the frame length known ({@code frameLine}: {@link #readyLine}'s, or "" before the
     * camera's measured), room for its longest session (frames stacked in {@code unitNs} units of a {@code width} x
     * {@code height} RAW), and the cold-battery plan (the battery now, {@code pct}, -1: not known).
     */
    public static Readiness readiness(List<NightPlan.Item> items, String frameLine, int width, int height, long unitNs,
                                      long freeBytes, int pct, boolean charging) {
        Readiness r = new Readiness();
        StringBuilder b = new StringBuilder();
        b.append(frameLine.isEmpty() ? "Frames: not measured yet (the first session finds out: lay the phone screen-down on its charger in a dark room tonight, Night Sky open, and it checks the camera by itself)."
                : frameLine + ".");
        int longest = longestSec(items);
        if (longest > 0 && width > 0 && height > 0) {
            r.needBytes = needBytes(width, height, longest, unitNs);
            Preflight.Item s = freeBytes >= 0 ? storage(freeBytes, r.needBytes) : null;
            r.storage = s != null ? s.level : null;
            String need = String.format(Locale.US, "%.1f GB", r.needBytes / 1e9), free = String.format(Locale.US, "%.1f GB", freeBytes / 1e9);
            if (r.storage == null) b.append(" The longest session needs ").append(need).append(".");
            else if (r.storage == Preflight.Level.STOP) b.append(" Not enough space: ").append(free).append(" free, the longest session needs ").append(need).append(".");
            else if (r.storage == Preflight.Level.WARN) b.append(" Space: ").append(free).append(" free, enough for the longest session (").append(need).append(") but not two.");
            else b.append(" Space: ").append(free).append(" free, the longest session needs ").append(need).append(".");
        }
        if (!items.isEmpty()) {
            r.usePct = coldUsePct(items);
            double reserve = 15;
            r.plugIn = !charging && (pct < 0 || pct - r.usePct < reserve);
            if (charging) {
                b.append(" Battery: on the charger, so a cold night can't run it down.");
            } else if (r.plugIn && (pct < 0 || r.usePct >= 100)) {
                b.append(String.format(Locale.US, " Battery: on a cold night these sessions use about %.0f%% of a charge, so plug it into a charger or a power bank.",
                        r.usePct));
            } else if (r.plugIn) {
                b.append(String.format(Locale.US, " Battery %d%%: on a cold night these sessions use about %.0f%%, so plug it into a charger or a power bank.",
                        pct, r.usePct));
            } else {
                b.append(String.format(Locale.US, " Battery %d%%: enough even on a cold night (about %.0f%%).", pct, r.usePct));
            }
        }
        r.line = b.toString();
        return r;
    }
}
