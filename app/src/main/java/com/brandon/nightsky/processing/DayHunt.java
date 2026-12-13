package com.brandon.nightsky.processing;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Day tab and the Hunt tab telling the same story (3.11). Both count the daytime cards from one list of the day
 * sets ({@link SkyHunt#DAY_SETS}): the Day tab's Sky Hunt card set by set ({@link #dayLine}), the Hunt tab's How to
 * play in one number ({@link #byDayWords}). A day card still out there opens the tool that catches it ({@link #tool}),
 * as a cloud's or a plane's always did. And by day, tonight's missions say from when they can be done
 * ({@link #missionsWords}): the Sky Window can't catch the stars and planets until the Sun is 4° down.
 */
public final class DayHunt {
    private DayHunt() {}

    /** The tools that catch the day cards: each card still out there opens its own. */
    public enum Tool {
        /** The Sunshot: the Sun, its spots, a giant group, a station across it. */
        SUNSHOT,
        /** The Sun's spin, from the Sunshot's diary. */
        SPIN,
        /** The Halo & Rainbow Hunter: the halos, sundogs, arcs and rainbows. */
        HALO,
        /** The Rainbow Lab. */
        RAINBOW,
        /** Venus in daylight. */
        VENUS,
        /** Planets and stars by day, on the 5x. */
        DAYSTARS,
        /** Measure the Earth. */
        EARTH,
        /** The Sunset Lab. */
        SUNSET,
        /** The Earth's shadow and the Belt of Venus. */
        SHADOW,
        /** The Plane Spotter. */
        PLANES,
        /** The Cloud Collector. */
        CLOUDS,
        /** The Snowflake Catcher. */
        SNOW,
        /** The Plane Transit Hunter. */
        TRANSITS,
        /** The Moonshot: a space station across the Moon. */
        MOONSHOT,
        /** 3.12 Sunbeams: the Sunbeam Finder. */
        SUNBEAMS
    }

    /** The daytime sky's cards the Sunshot catches, and the Halo & Rainbow Hunter's ({@link SkyHunt#dayCard}). */
    static final String[] SUNSHOT_IDS = {"day:sun", "day:sunspots", "day:giant", "day:transit"},
            HALO_IDS = {"day:halo22", "day:sundog", "day:cza", "day:halo46", "day:cha", "day:rainbow", "day:rainbow2"};

    /** The day set card {@code id} is in, or null when it isn't a day card. */
    public static SkyHunt.Set setOf(String id) {
        if (id == null) return null;
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) {
            for (String[] c : SkyHunt.dayCards(s)) if (c[0].equals(id)) return s;
        }
        return null;
    }

    /** The tool that catches day card {@code id}; null when it isn't a day card (or no tool catches it yet). */
    public static Tool tool(String id) {
        SkyHunt.Set s = setOf(id);
        if (s == null) return null;
        switch (s) {
            case DAY:
                for (String x : SUNSHOT_IDS) if (x.equals(id)) return Tool.SUNSHOT;
                for (String x : HALO_IDS) if (x.equals(id)) return Tool.HALO;
                if ("day:venus".equals(id)) return Tool.VENUS;
                if (id.startsWith("day:earth")) return Tool.EARTH;
                if (id.startsWith("ray:")) return Tool.SUNBEAMS; // 3.12 Sunbeams
                return null;
            case PLANES:
                return Tool.PLANES;
            case CLOUDS:
                return Tool.CLOUDS;
            case SUNSET:
                // the shadow's band and the pink one above it are caught looking the other way, on their own screen
                return "sunset:shadow".equals(id) || "sunset:belt".equals(id) ? Tool.SHADOW : Tool.SUNSET;
            case SNOW:
                return Tool.SNOW;
            case RAINBOW:
                return Tool.RAINBOW;
            case SPIN:
                return Tool.SPIN;
            case TRANSITS:
                return "transit:station".equals(id) ? Tool.MOONSHOT : Tool.TRANSITS;
            case DAYSTARS:
                return Tool.DAYSTARS;
            default:
                return null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the count, for both tabs

    /** Every daytime card there is: the day sets' together. */
    public static int total() {
        int n = 0;
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) n += SkyHunt.dayCards(s).length;
        return n;
    }

    /** How many of them album {@code h} has. */
    public static int caught(SkyHunt h) {
        int n = 0;
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) {
            for (String[] c : SkyHunt.dayCards(s)) if (h.has(c[0])) n++;
        }
        return n;
    }

    /**
     * The Day tab's Sky Hunt card: how many daytime cards are caught of them all, then each day set on a line of its own
     * (by the names the Hunt tab's album gives them), with the daytime sky's caught cards named.
     */
    public static String dayLine(SkyHunt h) {
        int got = 0;
        StringBuilder sets = new StringBuilder();
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) {
            String[][] cards = SkyHunt.dayCards(s);
            int n = 0;
            StringBuilder names = new StringBuilder();
            for (String[] c : cards) {
                if (!h.has(c[0])) continue;
                n++;
                names.append(names.length() > 0 ? ", " : "").append(c[1]);
            }
            got += n;
            sets.append('\n').append(s.title).append(": ").append(n).append(" of ").append(cards.length);
            if (s == SkyHunt.Set.DAY && n > 0) sets.append(" (").append(names).append(')');
        }
        int all = total();
        String lead;
        if (got == 0) {
            lead = String.format(Locale.US, "%d daytime cards to catch with the tools above: the Sun and its spots, halos, sundogs, rainbows, clouds, "
                    + "planes, sunsets, snowflakes, Venus and Jupiter in a blue sky, and a space station crossing the Sun (300 points).", all);
        } else if (got >= all) {
            lead = String.format(Locale.US, "All %d daytime cards caught!", all);
        } else {
            lead = String.format(Locale.US, "%d of %d daytime cards caught.", got, all);
        }
        return lead + sets;
    }

    /** The Hunt tab's How to play, on the daytime: what the Sky Window catches by day, and the Day tab's cards, counted. */
    public static String byDayWords() {
        return String.format(Locale.US, "By day the Sky Window catches only the Moon and planes, and the Day tab's tools catch %d daytime cards: "
                + "halos and rainbows, clouds, planes, sunsets, snowflakes, planets in a blue sky, the Sun's spots through a solar filter, and more.",
                total());
    }

    // ------------------------------------------------------------------------------------------------
    // tonight's missions, by day

    /** How often the Sun's height is looked at (ms), before the minute is found. */
    static final long STEP_MS = 5 * 60_000L;

    /**
     * From when tonight's missions can be done ({@code night}: the night they're for, noon to noon, {@link SkyHunt#nightOf}),
     * at a place: {@code nowMs} itself when the Sun is 4° down or more already ({@link SkyHunt#DAY_SUN_DEG}: the Sky
     * Window catches the stars and planets from then), else the first whole minute it is, before the night is over;
     * 0 when it isn't again before then (a morning, or a summer night too light for the stars).
     */
    public static long missionsFrom(String night, long nowMs, double latDeg, double lonDeg, TimeZone tz) {
        long end = nightEnd(night, tz);
        if (end <= 0 || nowMs >= end) return 0;
        if (!light(nowMs, latDeg, lonDeg)) return nowMs;
        long first = (nowMs / 60_000L + 1) * 60_000L;
        for (long t = first; t <= end; t += STEP_MS) {
            if (light(t, latDeg, lonDeg)) continue;
            // dark enough at t: the minute it got so
            long m = Math.max(first, t - STEP_MS + 60_000L);
            while (m < t && light(m, latDeg, lonDeg)) m += 60_000L;
            return m;
        }
        return 0;
    }

    /**
     * Tonight's missions' line, by day: "They're for after dark: from 4:58 PM, when the stars come out." Empty when
     * they can be done now (it's dark enough), or the night they're for is over.
     */
    public static String missionsWords(String night, long nowMs, double latDeg, double lonDeg, TimeZone tz) {
        long end = nightEnd(night, tz);
        if (end <= 0 || nowMs >= end) return "";
        long from = missionsFrom(night, nowMs, latDeg, lonDeg, tz);
        if (from == nowMs) return "";
        if (from > 0) return "They're for after dark: from " + Tonight.clock(from, tz) + ", when the stars come out.";
        // light until the night is over: a morning (less than half a day left), or a summer night too light for the stars
        if (end - nowMs < 12 * 3600_000L) return "Those were last night's: tonight's three come at noon, for after dark.";
        return "It doesn't get dark enough here tonight for the stars: by day the Sky Window catches only the Moon and planes.";
    }

    /** The Sun too high for the Sky Window to catch the stars and planets (as {@link SkyHunt#daylight} says of a sky). */
    static boolean light(long ms, double latDeg, double lonDeg) {
        return Astro.altitude(Astro.sunEnu(ms, latDeg * Astro.DEG, lonDeg * Astro.DEG)) / Astro.DEG > SkyHunt.DAY_SUN_DEG;
    }

    /** When a night is over: noon the day after its date ("2026-12-09": noon on 10 December); 0 for no date. */
    static long nightEnd(String night, TimeZone tz) {
        if (night == null || !night.matches("\\d{4}-\\d{2}-\\d{2}")) return 0;
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.clear();
        c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 12, 0);
        c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }
}
