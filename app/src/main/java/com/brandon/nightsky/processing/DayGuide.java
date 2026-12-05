package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The day's sky (3.7, the Day tab): when the Sun rises and sets and from where, its highest, the photographers' golden
 * hour (the Sun between 6° up and 4° down: long warm light, long shadows) and blue hour (4° to 6° down: the deep blue
 * between sunset and dark), how long the day is and how fast that's changing, the Sun's path across today's sky for
 * the Sky tab, and Venus in daylight: at its brightest it can be seen with the eye in a clear blue sky, if you know
 * exactly where to look.
 * <p>
 * Sunrise and sunset are the moment the Sun's top edge meets a flat horizon, refraction lifting it: the centre 0.833°
 * down (the Almanac's rule). Times come from {@link Tonight}'s search on the Sun's height.
 */
public final class DayGuide {
    private DayGuide() {}

    public static final double RISE_DEG = -0.833, GOLDEN_TOP = 6, GOLDEN_BOTTOM = -4, BLUE_BOTTOM = -6;
    /** Venus can be found by eye in daylight when this bright (magnitude), this far from the Sun and this high (degrees). */
    public static final double VENUS_MAG = -3.9, VENUS_ELONG = 18, VENUS_ALT = 8;
    /** Venus's diameter (km). */
    static final double VENUS_KM = 12104;

    /** One day at one place. Times are Unix ms (0: doesn't happen that day), angles degrees. */
    public static final class Day {
        public long start, sunrise, sunset, noon;
        public double noonAlt, sunriseAz, sunsetAz;
        /** The morning's blue hour from {@code blueAm} to {@code goldenAm}, its golden hour on to {@code goldenAmEnd}; the evening's the other way. */
        public long blueAm, goldenAm, goldenAmEnd, goldenPm, bluePm, bluePmEnd;
        /** The day's length (minutes) and the change since yesterday (minutes). */
        public double dayMin = Double.NaN, changeMin = Double.NaN;
        /** The Sun now: height and azimuth. */
        public double altNow, azNow;
        public long nowMs;

        /** How long a shadow is now, in heights of what casts it (infinite with the Sun down). */
        public double shadow() {
            return altNow <= 0 ? Double.POSITIVE_INFINITY : 1 / Math.tan(Math.toRadians(altNow));
        }

        /** Whether the golden hour is on now (morning or evening). */
        public boolean golden() {
            return altNow <= GOLDEN_TOP && altNow >= GOLDEN_BOTTOM;
        }

        public boolean blue() {
            return altNow < GOLDEN_BOTTOM && altNow >= BLUE_BOTTOM;
        }
    }

    /** The day holding {@code nowMs} (midnight to midnight in {@code tz}) at a place. */
    public static Day day(double latDeg, double lonDeg, long nowMs, TimeZone tz) {
        // Tonight and Astro take radians
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        Day d = new Day();
        d.nowMs = nowMs;
        d.start = midnight(nowMs, tz);
        long span = 24 * 3600_000L + 3600_000L;
        d.sunrise = Tonight.crossing(d.start, span, RISE_DEG, lat, lon, true, true);
        d.sunset = Tonight.crossing(d.start, span, RISE_DEG, lat, lon, false, true);
        d.blueAm = Tonight.crossing(d.start, span, BLUE_BOTTOM, lat, lon, true, true);
        d.goldenAm = Tonight.crossing(d.start, span, GOLDEN_BOTTOM, lat, lon, true, true);
        d.goldenAmEnd = Tonight.crossing(d.start, span, GOLDEN_TOP, lat, lon, true, true);
        d.goldenPm = Tonight.crossing(d.start, span, GOLDEN_TOP, lat, lon, false, true);
        d.bluePm = Tonight.crossing(d.start, span, GOLDEN_BOTTOM, lat, lon, false, true);
        d.bluePmEnd = Tonight.crossing(d.start, span, BLUE_BOTTOM, lat, lon, false, true);
        // the highest: the hour round the meridian, by ternary search on the height
        long lo = d.start, hi = d.start + 24 * 3600_000L, best = lo;
        double bestAlt = -99;
        for (long t = lo; t <= hi; t += 15 * 60_000L) {
            double a = Tonight.sunAlt(t, lat, lon);
            if (a > bestAlt) {
                bestAlt = a;
                best = t;
            }
        }
        long a = best - 15 * 60_000L, b = best + 15 * 60_000L;
        while (b - a > 20_000L) {
            long m1 = a + (b - a) / 3, m2 = b - (b - a) / 3;
            if (Tonight.sunAlt(m1, lat, lon) < Tonight.sunAlt(m2, lat, lon)) a = m1;
            else b = m2;
        }
        d.noon = (a + b) / 2;
        d.noonAlt = Tonight.sunAlt(d.noon, lat, lon);
        if (d.sunrise > 0) d.sunriseAz = Astro.azimuth(Astro.sunEnu(d.sunrise, lat, lon)) / Astro.DEG;
        if (d.sunset > 0) d.sunsetAz = Astro.azimuth(Astro.sunEnu(d.sunset, lat, lon)) / Astro.DEG;
        if (d.sunrise > 0 && d.sunset > d.sunrise) {
            d.dayMin = (d.sunset - d.sunrise) / 60_000.0;
            long y0 = midnight(d.start - 12 * 3600_000L, tz);
            long yr = Tonight.crossing(y0, span, RISE_DEG, lat, lon, true, true), ys = Tonight.crossing(y0, span, RISE_DEG, lat, lon, false, true);
            if (yr > 0 && ys > yr) d.changeMin = d.dayMin - (ys - yr) / 60_000.0;
        }
        double[] s = Astro.sunEnu(nowMs, lat, lon);
        d.altNow = Astro.altitude(s) / Astro.DEG;
        d.azNow = Astro.azimuth(s) / Astro.DEG;
        return d;
    }

    /** Midnight at the start of the day holding {@code ms} in {@code tz}. */
    public static long midnight(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** "south-west" for an azimuth (degrees). */
    public static String way(double azDeg) {
        String[] w = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        return w[(int) Math.floor(MoonGeo.norm360(azDeg + 22.5) / 45) % 8];
    }

    /** "9 h 48 min". */
    public static String hm(double minutes) {
        long m = Math.round(minutes);
        return m >= 60 ? String.format(Locale.US, "%d h %02d min", m / 60, m % 60) : m + " min";
    }

    /** The day in a few lines for the Day tab's card. */
    public static List<String> lines(Day d, TimeZone tz) {
        List<String> out = new ArrayList<String>();
        if (d.sunrise == 0 || d.sunset == 0) {
            out.add(d.noonAlt > 0 ? "The Sun doesn't set today." : "The Sun doesn't rise today.");
            return out;
        }
        out.add(String.format(Locale.US, "Sunrise %s in the %s, sunset %s in the %s.", Tonight.clock(d.sunrise, tz), way(d.sunriseAz),
                Tonight.clock(d.sunset, tz), way(d.sunsetAz)));
        String change = Double.isNaN(d.changeMin) ? "" : Math.abs(d.changeMin) < 0.5 ? ", the same as yesterday"
                : String.format(Locale.US, ", %s %s than yesterday", hm(Math.abs(d.changeMin)).replace(" min", Math.abs(d.changeMin) < 1.5 ? " minute" : " minutes"),
                d.changeMin > 0 ? "longer" : "shorter");
        out.add(String.format(Locale.US, "%s of daylight%s. Highest at %s, %.0f° up.", hm(d.dayMin), change, Tonight.clock(d.noon, tz), d.noonAlt));
        boolean morning = d.goldenAmEnd > 0 && d.nowMs < d.goldenAmEnd;
        if (morning && d.goldenAm > 0) {
            out.add(String.format(Locale.US, "Morning light: blue hour %s to %s, golden hour on to %s.", Tonight.clock(d.blueAm, tz),
                    Tonight.clock(d.goldenAm, tz), Tonight.clock(d.goldenAmEnd, tz)));
        } else if (d.goldenPm > 0 && d.bluePm > 0 && d.nowMs < d.bluePmEnd) {
            out.add(String.format(Locale.US, "Golden hour %s to %s, then blue hour to %s.", Tonight.clock(d.goldenPm, tz), Tonight.clock(d.bluePm, tz),
                    Tonight.clock(d.bluePmEnd, tz)));
        } else if (d.bluePmEnd > 0) {
            out.add("Today's golden and blue hours are over: the sky's dark for the night.");
        }
        return out;
    }

    /**
     * Today's path of the Sun across the sky, every {@code stepMin} minutes from sunrise to sunset (or the whole day when it
     * doesn't set): {Unix ms, east, north, up}.
     */
    public static List<double[]> sunPath(Day d, double latDeg, double lonDeg, int stepMin) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        List<double[]> out = new ArrayList<double[]>();
        long from = d.sunrise > 0 ? d.sunrise : d.start, to = d.sunset > from ? d.sunset : d.start + 24 * 3600_000L;
        long step = stepMin * 60_000L;
        for (long t = from; t <= to + 1; t += step) {
            double[] s = Astro.sunEnu(t, lat, lon);
            out.add(new double[]{t, s[0], s[1], s[2]});
        }
        if (out.isEmpty() || (long) out.get(out.size() - 1)[0] != to) {
            double[] s = Astro.sunEnu(to, lat, lon);
            out.add(new double[]{to, s[0], s[1], s[2]});
        }
        return out;
    }

    /** The whole hours between sunrise and sunset, for the path's marks: {Unix ms, east, north, up}. */
    public static List<double[]> hourMarks(Day d, double latDeg, double lonDeg, TimeZone tz) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        List<double[]> out = new ArrayList<double[]>();
        if (d.sunrise == 0 || d.sunset == 0) return out;
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(d.sunrise);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.HOUR_OF_DAY, 1);
        while (c.getTimeInMillis() < d.sunset) {
            long t = c.getTimeInMillis();
            double[] s = Astro.sunEnu(t, lat, lon);
            out.add(new double[]{t, s[0], s[1], s[2]});
            c.add(Calendar.HOUR_OF_DAY, 1);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // Venus in daylight

    /** Venus now: where, how bright, how far from the Sun, and whether the eye can find it in daylight. */
    public static final class Venus {
        public double alt, az, mag, elong, illum, sizeArcsec;
        /** Its direction (east-north-up) and the Sun's. */
        public double[] enu, sun;
        public double sunAlt;
        /** Up in a daylit sky, and bright enough and far enough from the Sun to find by eye. */
        public boolean daylight, findable;
        /** Right of the Sun as you face it (Venus west of it: a morning star) or left. */
        public boolean rightOfSun;
        /** When today it's highest while the Sun is up, how high then, and in which direction (degrees). */
        public long bestMs;
        public double bestAlt, bestAz;
    }

    public static Venus venus(double lat, double lon, long nowMs, TimeZone tz) {
        Venus v = at(lat, lon, nowMs);
        // the best moment today with the Sun up: Venus highest (every 10 minutes)
        Day d = day(lat, lon, nowMs, tz);
        if (d.sunrise > 0 && d.sunset > d.sunrise) {
            for (long t = d.sunrise + 30 * 60_000L; t < d.sunset - 30 * 60_000L; t += 10 * 60_000L) {
                Venus w = at(lat, lon, t);
                if (w.alt > v.bestAlt || v.bestMs == 0) {
                    v.bestAlt = w.alt;
                    v.bestAz = w.az;
                    v.bestMs = t;
                }
            }
        }
        return v;
    }

    static Venus at(double lat, double lon, long ms) {
        Venus v = new Venus();
        double jd = Astro.jdUtc(ms), jdTt = Astro.jdTt(jd);
        Planets.Seen p = Planets.seen(1, jdTt);
        double[] m = Astro.j2000ToEnu(jd, lat * Astro.DEG, lon * Astro.DEG);
        double[] e = new double[3];
        Rot.apply(m, p.dir[0], p.dir[1], p.dir[2], e);
        v.enu = e;
        v.alt = Astro.altitude(e) / Astro.DEG;
        v.az = Astro.azimuth(e) / Astro.DEG;
        v.mag = p.mag;
        v.illum = (1 + Math.cos(p.phaseDeg * Astro.DEG)) / 2;
        v.sizeArcsec = 2 * Math.atan(VENUS_KM / 2 / (p.distAu * Astro.AU_KM)) / Astro.DEG * 3600;
        v.sun = Astro.sunEnu(ms, lat * Astro.DEG, lon * Astro.DEG);
        v.sunAlt = Astro.altitude(v.sun) / Astro.DEG;
        v.elong = Astro.sep(e, v.sun) / Astro.DEG;
        // right of the Sun as you face it: Venus's azimuth past the Sun's going clockwise (west of it in the sky)
        double sunAz = Astro.azimuth(v.sun) / Astro.DEG;
        v.rightOfSun = MoonGeo.norm180(v.az - sunAz) > 0;
        v.daylight = v.sunAlt > 0 && v.alt > 0;
        v.findable = v.daylight && v.mag <= VENUS_MAG && v.elong >= VENUS_ELONG && v.alt >= VENUS_ALT;
        return v;
    }

    /** Venus in a few words for the Day tab. */
    public static String venusWords(Venus v, TimeZone tz) {
        String lit = String.format(Locale.US, "%.0f%% lit", v.illum * 100);
        if (v.findable) {
            return String.format(Locale.US, "Venus is up in the daylight now: %.0f° high in the %s, %.0f° to the %s of the Sun, at magnitude %.1f "
                            + "(%s, %.0f\" across). Stand in a shadow so the Sun is hidden, and let the Find arrow and the 5x camera show you the dot.",
                    v.alt, way(v.az), v.elong, v.rightOfSun ? "right" : "left", v.mag, lit, v.sizeArcsec);
        }
        if (v.mag <= VENUS_MAG && v.elong >= VENUS_ELONG && v.bestMs > 0 && v.bestAlt >= VENUS_ALT) {
            return String.format(Locale.US, "Venus is bright enough to see in daylight today (magnitude %.1f, %.0f° from the Sun): best around %s, "
                    + "%.0f° high in the %s.", v.mag, v.elong, Tonight.clock(v.bestMs, tz), v.bestAlt, way(v.bestAz));
        }
        if (v.elong < VENUS_ELONG) {
            return String.format(Locale.US, "Venus is only %.0f° from the Sun now: too close to look for (never point at the Sun).", v.elong);
        }
        return String.format(Locale.US, "Venus is magnitude %.1f now, %.0f° from the Sun: too faint to pick out of the blue by eye.", v.mag, v.elong);
    }

    // ------------------------------------------------------------------------------------------------
    // the Moon by day (3.8)

    /** The Moon is findable by day this far from the Sun and this high (degrees): nearer, a thin crescent lost in the glare. */
    public static final double MOON_ELONG = 25, MOON_ALT = 5;

    /**
     * The Moon in the daylit sky. It's up with the Sun on about half the days of every month: best around first quarter
     * (in the afternoon, to the left of the Sun as you face it, rising round noon) and last quarter (in the morning, to the
     * right, setting round noon). Near new Moon it's too close to the Sun to see; near full it rises as the Sun sets.
     */
    public static final class MoonDay {
        public double alt, az, illum, elong, sunAlt;
        public boolean waxing;
        /** Up in a daylit sky, and far enough from the Sun and high enough to find. */
        public boolean daylight, findable;
        /** The rest of today's daylight with the Moon findable: from, to (0: none), and when it's highest then. */
        public long fromMs, toMs, bestMs;
        public double bestAlt, bestAz;
    }

    public static MoonDay moon(double lat, double lon, long nowMs, TimeZone tz) {
        MoonDay m = moonAt(lat, lon, nowMs);
        Day d = day(lat, lon, nowMs, tz);
        if (d.sunrise > 0 && d.sunset > d.sunrise) {
            for (long t = Math.max(nowMs, d.sunrise); t <= d.sunset; t += 10 * 60_000L) {
                MoonDay w = moonAt(lat, lon, t);
                if (!w.findable) continue;
                if (m.fromMs == 0) m.fromMs = t;
                m.toMs = t;
                if (m.bestMs == 0 || w.alt > m.bestAlt) {
                    m.bestAlt = w.alt;
                    m.bestAz = w.az;
                    m.bestMs = t;
                }
            }
        }
        return m;
    }

    static MoonDay moonAt(double lat, double lon, long ms) {
        MoonDay m = new MoonDay();
        double[] e = Astro.moonEnu(ms, lat * Astro.DEG, lon * Astro.DEG), s = Astro.sunEnu(ms, lat * Astro.DEG, lon * Astro.DEG);
        m.alt = Astro.altitude(e) / Astro.DEG;
        m.az = Astro.azimuth(e) / Astro.DEG;
        m.sunAlt = Astro.altitude(s) / Astro.DEG;
        m.elong = Astro.sep(e, s) / Astro.DEG;
        MoonGeo.View v = MoonGeo.view(ms, lat, lon);
        m.illum = v.illum;
        m.waxing = v.waxing;
        m.daylight = m.sunAlt > 0 && m.alt > 0;
        m.findable = m.daylight && m.elong >= MOON_ELONG && m.alt >= MOON_ALT;
        return m;
    }

    /** "a waxing crescent", "a half Moon (first quarter)", "a waning gibbous Moon", "a full Moon", "a new Moon". */
    public static String moonPhaseWords(double illum, boolean waxing) {
        if (illum < 0.03) return "a new Moon";
        if (illum > 0.97) return "a full Moon";
        if (illum < 0.4) return waxing ? "a waxing crescent" : "a waning crescent";
        if (illum <= 0.6) return waxing ? "a half Moon (first quarter)" : "a half Moon (last quarter)";
        return waxing ? "a waxing gibbous Moon" : "a waning gibbous Moon";
    }

    /** The Moon by day in a few words for the Day tab. */
    public static String moonWords(MoonDay m, TimeZone tz) {
        String phase = moonPhaseWords(m.illum, m.waxing);
        int lit = (int) Math.round(m.illum * 100);
        if (m.findable) {
            return String.format(Locale.US, "The Moon is up in the daylight now: %s, %d%% lit, %.0f° high in the %s and %.0f° from the Sun. Look for "
                    + "a pale shape in the blue: the sunlit part always faces the Sun.", phase, lit, m.alt, way(m.az), m.elong);
        }
        if (m.fromMs > 0) {
            return String.format(Locale.US, "The Moon is in today's daytime sky from %s to %s: %s, %d%% lit. Highest around %s, %.0f° up in the %s.",
                    Tonight.clock(m.fromMs, tz), Tonight.clock(m.toMs, tz), phase, lit, Tonight.clock(m.bestMs, tz), m.bestAlt, way(m.bestAz));
        }
        if (m.elong < MOON_ELONG && m.sunAlt > -6) {
            return String.format(Locale.US, "The Moon is only %.0f° from the Sun now (%s, %d%% lit): lost in the glare until it moves further out.",
                    m.elong, phase, lit);
        }
        return String.format(Locale.US, "No Moon in the daytime sky for the rest of today: it's %s, %d%% lit, up at night. It's up by day about half "
                + "of every month, best around the half Moons.", phase, lit);
    }
}
