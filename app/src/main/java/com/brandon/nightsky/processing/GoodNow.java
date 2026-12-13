package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Good right now" (3.12, with the Sunbeam Finder): the Day tab's two or three chips under the date, so the tool that
 * works now is at the top, not tenth in a fixed list. Pure: the Sun, the Moon and Venus where you are, and the hour's
 * forecast ({@link QuestSky.Weather}, Open-Meteo's hours as the Hunt tab's quests read them). Snow and sunny showers
 * come first (they don't last), then thin high cloud (halos), a low Sun with a clear sky (the Sunset Lab, then the
 * Earth's shadow once it's down, or before sunrise), the Sun 15-35° up in a clear sky (Measure the Earth), broken cloud
 * with the Sun low (sunbeams), Venus and the Moon in daylight (exactly when the Hunt tab's "Right now" names them:
 * {@link QuestSky#rightNow}), and the Cloud Collector or the Plane Spotter when nothing else fits, by day or in
 * twilight. Nothing after dark, unless it's snowing.
 */
public final class GoodNow {
    private GoodNow() {}

    /** The tools a chip opens. */
    public enum Tool { SNOW, RAINBOW, HALO, SUNSET, SHADOW, EARTH, SUNBEAMS, VENUS, MOON, CLOUDS, PLANES }

    /** At most this many chips. */
    public static final int MAX = 3;
    /** The Sun's height (degrees) for Measure the Earth: high enough for a crisp shadow, low enough for a long one. */
    public static final double EARTH_LO = 15, EARTH_HI = 35;
    /** The Sunset Lab: the Sun under this (degrees) and not yet down (its centre above -0.8°). */
    public static final double SUNSET_HI = 8, DOWN = -0.8;
    /** The Earth's shadow and the Belt of Venus: the Sun down to this (degrees). */
    public static final double SHADOW_LO = -6;
    /** Clear (total cloud under this, %), a clear west for a sunset (under this, %), high cloud for halos (at least this, %). */
    public static final double CLEAR = 30, CLEAR_WEST = 40, HIGH = 30;
    /** A rainbow needs the Sun below 42° (and above the horizon). */
    public static final double BOW_HI = 42;
    /** Sunbeams: the Sun between these (degrees), with broken cloud (total between these, %) and some low or middle cloud. */
    public static final double BEAMS_LO = -6, BEAMS_HI = 25, BROKEN_LO = 20, BROKEN_HI = 85, BEAMS_LOWMID = 20;

    /** One chip: its tool, its words, and why it's good now. */
    public static final class Pick {
        public final Tool tool;
        public final String name, why;

        Pick(Tool tool, String name, String why) {
            this.tool = tool;
            this.name = name;
            this.why = why;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** The chips for {@code utcMs} at a place, best first; {@code w} may be null (no forecast: the sky's state unknown). */
    public static List<Pick> picks(double lat, double lon, long utcMs, QuestSky.Weather w) {
        List<Pick> out = new ArrayList<Pick>();
        double[] s = Astro.sunEnu(utcMs, lat * Astro.DEG, lon * Astro.DEG);
        double sun = Astro.altitude(s) / Astro.DEG, sunAz = Astro.azimuth(s) / Astro.DEG;
        boolean west = sunAz > 180;
        int i = QuestSky.index(w, utcMs);
        boolean known = i >= 0;
        double cloud = known ? QuestSky.v(w.cloud[i]) : Double.NaN, high = known ? QuestSky.v(w.high[i]) : Double.NaN;
        double lowMid = known ? QuestSky.v(w.low[i]) + QuestSky.v(w.mid[i]) : Double.NaN;
        boolean dry = !known || QuestSky.dry(w, i);
        boolean snow = known && (QuestSky.v(w.snow[i]) > 0 || (i + 1 < w.size() && QuestSky.v(w.snow[i + 1]) > 0));
        boolean wet = known && (!dry || (i + 1 < w.size() && !QuestSky.dry(w, i + 1)));

        if (snow) out.add(new Pick(Tool.SNOW, "Snowflake Catcher", "Snow is forecast: catch a flake on a dark sleeve and look at its shape."));
        if (sun < SHADOW_LO) return out; // after dark: the Sky tab's
        if (wet && !snow && sun > 0 && sun < BOW_HI && cloud < BROKEN_HI) {
            out.add(new Pick(Tool.RAINBOW, "Rainbow Lab", String.format(Locale.US, "Showers with sunshine and the Sun %.0f° up: stand with the Sun at "
                    + "your back and look for a rainbow.", sun)));
        }
        if (known && dry && sun > 5 && high >= HIGH && lowMid < 50) {
            out.add(new Pick(Tool.HALO, "Halo Hunter", String.format(Locale.US, "Thin high cloud (%.0f%% of the sky) with the Sun %.0f° up: "
                    + "look for a ring round the Sun.", high, sun)));
        }
        boolean clearWest = known ? cloud < CLEAR_WEST && dry : true;
        if (west && sun >= DOWN && sun < SUNSET_HI && clearWest) {
            int min = minutesToSet(lat, lon, utcMs);
            out.add(new Pick(Tool.SUNSET, "Sunset Lab", (min > 0 ? "The Sun sets in " + min + (min == 1 ? " minute" : " minutes") : "The Sun is setting")
                    + (known ? " and the sky looks clear: watch it flatten." : ": if the west is clear, watch it flatten.")));
        }
        if (sun < DOWN && sun >= SHADOW_LO && clearWest) {
            out.add(new Pick(Tool.SHADOW, "Earth's shadow", west ? "The Sun has just set: look east for the Earth's dark-blue shadow rising, with a "
                    + "pink band on top." : "The Sun rises soon: look west for the Earth's dark-blue shadow sinking, with a pink band on top."));
        }
        if (sun >= EARTH_LO && sun <= EARTH_HI && (!known || (cloud < CLEAR && dry))) {
            out.add(new Pick(Tool.EARTH, "Measure the Earth", String.format(Locale.US, "The Sun is %.0f° up%s: just right to measure the Earth by a "
                    + "shadow.", sun, known ? " in a clear sky" : "")));
        }
        if (known && dry && sun >= BEAMS_LO && sun <= BEAMS_HI && cloud >= BROKEN_LO && cloud < BROKEN_HI && lowMid >= BEAMS_LOWMID) {
            out.add(new Pick(Tool.SUNBEAMS, "Sunbeam Finder", sun < DOWN ? "The Sun is just below the horizon in the " + DayGuide.way(sunAz)
                    + ", with broken cloud: look for rays fanning up from there, and meeting again in the " + DayGuide.way(sunAz + 180) + "."
                    : "Broken cloud with the Sun low: look for rays and trace them back to the Sun."));
        }
        // the same rule as the Hunt tab's "Right now" line
        if (!known || QuestSky.v(w.cloud[i]) < 80) {
            DayGuide.Venus vs = DayGuide.at(lat, lon, utcMs);
            if (vs.findable) {
                out.add(new Pick(Tool.VENUS, "Venus by day", String.format(Locale.US, "Venus is %.0f° from the Sun in the %s: you can find it in the "
                        + "blue sky.", vs.elong, DayGuide.way(vs.az))));
            }
            DayGuide.MoonDay m = DayGuide.moonAt(lat, lon, utcMs);
            if (m.findable) {
                out.add(new Pick(Tool.MOON, "Moon by day", String.format(Locale.US, "The Moon is %.0f° up in the %s, %.0f° from the Sun: easy to "
                        + "see in daylight.", m.alt, DayGuide.way(m.az), m.elong)));
            }
        }
        if (out.size() < 2) {
            // day or twilight (after dark has gone already): never fewer than two chips when a fallback fits
            if (!known || cloud >= 10) {
                if (!has(out, Tool.CLOUDS)) out.add(new Pick(Tool.CLOUDS, "Cloud Collector", "Which clouds are up there? Collect them."));
            }
            if (out.size() < 2 && (!known || cloud < 70)) {
                out.add(new Pick(Tool.PLANES, "Plane Spotter", sun > 0 ? "Planes are up all day: point at one and find out where it's going."
                        : "Planes are still easy to see in twilight: point at one and find out where it's going."));
            }
        }
        while (out.size() > MAX) out.remove(out.size() - 1);
        return out;
    }

    static boolean has(List<Pick> l, Tool t) {
        for (Pick p : l) if (p.tool == t) return true;
        return false;
    }

    /** Minutes until the Sun's centre is 0.833° down (sunset) within two hours; 0 if it's down already or not that soon. */
    static int minutesToSet(double lat, double lon, long ms) {
        double la = lat * Astro.DEG, lo = lon * Astro.DEG;
        if (Tonight.sunAlt(ms, la, lo) <= DayGuide.RISE_DEG) return 0;
        for (int m = 1; m <= 120; m++) if (Tonight.sunAlt(ms + m * 60_000L, la, lo) <= DayGuide.RISE_DEG) return m;
        return 0;
    }
}
