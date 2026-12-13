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
 * <p>
 * Since 3.10 also the other planets and the brightest stars by day ({@link Target}): how bright the blue sky is round
 * each ({@link #skyMu}), how much brighter than it each is ({@link #contrast}), how many 5x frames it takes to be sure
 * of it ({@link #frames}), and when today each can be found ({@link #today}).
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

    /**
     * 3.12 Sunbeams: "Good right now", the Day tab's two or three chips under the date ({@link GoodNow}: the Sun, the Moon,
     * Venus and the hour's forecast, which may be null).
     */
    public static List<GoodNow.Pick> goodNow(double lat, double lon, long utcMs, QuestSky.Weather forecast) {
        return GoodNow.picks(lat, lon, utcMs, forecast);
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

    // ------------------------------------------------------------------------------------------------
    // planets and bright stars by day, on the 5x (3.10)

    /** Offered by day only this high and this far from the Sun (degrees: the 5x shuts within 20° of it, so 30 leaves room), with the Sun up. */
    public static final double TARGET_ALT = 15, TARGET_ELONG = 30;
    /**
     * Offered only if perfect sums would be sure of it in this many frames or fewer. The research note allowed 300 (10
     * seconds); the real stack ({@link DayStack#EFFICIENCY}) takes about twice that, and a chunk can't be longer than 5
     * seconds before the gyro's drift smears the point, so 120 is what it can still find in half a minute or so.
     */
    public static final double FRAMES_MAX = 120;
    /**
     * The 5x as the frame counts take it: electrons of sky in a green pixel each frame (a dim sensor's: the counts are
     * on the safe side), arcseconds a pixel, the blur's spread (px: 2.5 px across at half its height), and how sure a
     * find must be (7 times the sky's grain).
     */
    public static final double NE_REF = 600, ARCSEC_PX = 16.0, PSF_SIGMA = 1.06, SURE = 7;
    /** How much the air dims a star at the zenith (magnitudes): a clear day, a deep blue dry one, a hazy one. */
    public static final double K_CLEAR = 0.25, K_BLUE = 0.20, K_HAZY = 0.40;
    /** Schaefer's daylight constant (10^(-0.4 (M_sun - M_0 + 43.27)), the Sun at -26.74 and his zero at -11.05) and the night sky's own glow. */
    static final double SCHAEFER_DAY = 9.2897e-12, SUN_MAG = -26.74, MAG0 = -11.05, NIGHT_B = 1e-13;
    /** Today's findable stretches are worked out on this step (ms), their ends to a minute. */
    static final long STEP_MS = 10 * 60_000L;
    /** The planets' diameters (km, the equator's), by {@link Planets#NAMES}. */
    static final double[] PLANET_KM = {4879, VENUS_KM, 6779, 142984, 120536, 51118, 49528};

    /**
     * Something the 5x can find in the daytime sky (3.10): a planet ({@link Planets}) or a bright star
     * ({@link BrightStars}). Each is a point a little brighter than the blue sky round it. The eye needs about
     * magnitude -3 to pick a point out of a blue sky (Schaefer), so only Venus is easy by eye; the camera adds up
     * frames, and the sky's grain averages away while the point's light keeps adding, so it goes 3 or 4 magnitudes
     * deeper: Jupiter in a second, Sirius and Mars in a few.
     */
    public static final class Target {
        /** "jupiter", "sirius"; "Jupiter", "Sirius". */
        public final String id, name;
        /** The planet's place in {@link Planets#NAMES}, or -1 for a star. */
        public final int planet;
        /** A star's J2000 direction and V magnitude (null and NaN for a planet). */
        final double[] dir;
        final double vmag;
        /** The planet's diameter (km); 0 for a star, a point. */
        public final double km;
        /** For experts: a star near magnitude 0, a hundred frames or so held still. */
        public final boolean expert;

        private Target(String id, String name, int planet, double[] dir, double vmag, double km, boolean expert) {
            this.id = id;
            this.name = name;
            this.planet = planet;
            this.dir = dir;
            this.vmag = vmag;
            this.km = km;
            this.expert = expert;
        }

        /** Planet {@code k} of {@link Planets#NAMES}. */
        public static Target planet(int k) {
            return new Target(Planets.NAMES[k].toLowerCase(Locale.US), Planets.NAMES[k], k, null, Double.NaN, PLANET_KM[k], false);
        }

        /** A star at J2000 right ascension and declination (degrees) and V magnitude. */
        public static Target star(String name, double raDeg, double decDeg, double vmag, boolean expert) {
            return new Target(name.toLowerCase(Locale.US).replace(' ', '-'), name, -1, Astro.vec(raDeg * Astro.DEG, decDeg * Astro.DEG), vmag, 0,
                    expert);
        }

        /** Star {@code i} of the catalogue: for experts unless it's at least as bright as magnitude -1. */
        public static Target star(BrightStars s, int i) {
            String n = s.label(i).isEmpty() ? "star " + i : s.label(i);
            return new Target(n.toLowerCase(Locale.US).replace(' ', '-'), n, -1, s.vec(i), s.vmag[i], 0, s.vmag[i] > -1);
        }

        public boolean isStar() {
            return planet < 0;
        }
    }

    /**
     * What the 5x looks for by day (3.10): Venus, Jupiter, Mars and Saturn, Sirius, and for experts Vega, Arcturus and
     * Capella (the catalogue's places and brightness). Not Mercury: it never gets 30° from the Sun.
     */
    public static final Target[] TARGETS = {Target.planet(1), Target.planet(3), Target.planet(2), Target.planet(4),
            Target.star("Sirius", 101.28708, -16.71611, -1.46, false), Target.star("Vega", 279.23458, 38.78361, 0.03, true),
            Target.star("Arcturus", 213.91542, 19.18250, -0.04, true), Target.star("Capella", 79.17250, 45.99806, 0.08, true)};

    /** The target with this id ("jupiter"), or null. */
    public static Target target(String id) {
        if (id == null) return null;
        for (Target t : TARGETS) if (t.id.equalsIgnoreCase(id)) return t;
        return null;
    }

    /** A target at a moment, from a place: where, how bright against the sky there, and whether the 5x can find it. */
    public static final class Sight {
        public Target target;
        public long ms;
        /** Height and direction (degrees), magnitude (above the air), how far from the Sun (degrees), size (arcseconds), lit share. */
        public double alt, az, mag, elong, sizeArcsec, illum = 1;
        /** How far away (AU; NaN for a star), and the air's dimming used (magnitudes at the zenith). */
        public double distAu = Double.NaN, k;
        /** Its direction (east-north-up) and the Sun's. */
        public double[] enu, sun;
        public double sunAlt;
        /**
         * The sky's brightness round it ({@link #skyMu}, magnitudes a square arcsecond), its light against one 5x pixel's
         * worth of that sky ({@link #contrast}), and the frames to be sure of it ({@link #frames}, at {@link #NE_REF}).
         */
        public double mu = Double.NaN, contrast = Double.NaN, frames = Double.POSITIVE_INFINITY;
        /** Up with the Sun up; and high enough, far enough from the Sun and bright enough for the 5x. */
        public boolean daylight, findable;
        /** To the right of the Sun as you face it (west of it: in the morning sky). */
        public boolean rightOfSun;

        /** Its radius on the 5x (px). */
        public double radiusPx() {
            return sizeArcsec / 2 / ARCSEC_PX;
        }
    }

    public static Sight sight(Target t, double lat, double lon, long ms) {
        return sight(t, lat, lon, ms, K_CLEAR);
    }

    /** {@code t} from (lat, lon) (degrees) at {@code ms}, the air dimming {@code k} magnitudes at the zenith. */
    public static Sight sight(Target t, double lat, double lon, long ms, double k) {
        Sight s = new Sight();
        s.target = t;
        s.ms = ms;
        s.k = k;
        double jd = Astro.jdUtc(ms);
        double[] dir;
        if (t.planet >= 0) {
            Planets.Seen p = Planets.seen(t.planet, Astro.jdTt(jd));
            dir = p.dir;
            s.mag = p.mag;
            s.distAu = p.distAu;
            s.sizeArcsec = 2 * Math.atan(t.km / 2 / (p.distAu * Astro.AU_KM)) / Astro.DEG * 3600;
            s.illum = (1 + Math.cos(p.phaseDeg * Astro.DEG)) / 2;
        } else {
            dir = t.dir;
            s.mag = t.vmag;
        }
        double[] m = Astro.j2000ToEnu(jd, lat * Astro.DEG, lon * Astro.DEG);
        double[] e = new double[3];
        Rot.apply(m, dir[0], dir[1], dir[2], e);
        s.enu = e;
        s.alt = Astro.altitude(e) / Astro.DEG;
        s.az = Astro.azimuth(e) / Astro.DEG;
        s.sun = Astro.sunEnu(ms, lat * Astro.DEG, lon * Astro.DEG);
        s.sunAlt = Astro.altitude(s.sun) / Astro.DEG;
        s.elong = Astro.sep(e, s.sun) / Astro.DEG;
        s.rightOfSun = MoonGeo.norm180(s.az - Astro.azimuth(s.sun) / Astro.DEG) > 0;
        s.daylight = s.sunAlt > 0 && s.alt > 0;
        if (s.alt > 0) {
            double z = 90 - s.alt;
            s.mu = skyMu(z, s.elong, s.sunAlt, k);
            s.contrast = contrast(s.mag, z, s.mu, k, ARCSEC_PX);
            s.frames = frames(s.contrast, NE_REF, s.radiusPx());
        }
        s.findable = s.daylight && t.planet != 0 && s.alt >= TARGET_ALT && s.elong >= TARGET_ELONG && s.frames <= FRAMES_MAX;
        return s;
    }

    /** The air's thickness toward zenith distance {@code zDeg} (1 overhead; Schaefer's formula, which stays finite at the horizon: 40). */
    public static double airmass(double zDeg) {
        double c = Math.cos(Math.min(90, Math.max(0, zDeg)) * Astro.DEG);
        return 1 / (c + 0.025 * Math.exp(-11 * c));
    }

    /**
     * The sky's brightness in the V band (magnitudes a square arcsecond: the smaller, the brighter), toward a point
     * {@code zDeg} from the zenith and {@code rhoDeg} from the Sun, the Sun {@code sunAltDeg} up, the air dimming
     * {@code k} magnitudes at the zenith. Schaefer's model (1993, "Astronomy and the limits of vision"; the constants as
     * Stellarium's Skybright has them): sunlight scattered by the air's molecules and its dust (F, brightest near the
     * Sun), dimmed on its way down and lit along the line of sight; at twilight, Schaefer's twilight formula instead,
     * whichever is fainter. A clear blue sky 60° to 120° from the Sun comes out at 3.3 to 4.6 (1,600 to 5,000 candela a
     * square metre, as measured skies are); darkest high up, 90° or so from a low Sun, in dry air.
     */
    public static double skyMu(double zDeg, double rhoDeg, double sunAltDeg, double k) {
        double rho = Math.max(0.5, rhoDeg);
        double ext = 1 - Math.pow(10, -0.4 * k * airmass(zDeg));
        double c = sunAltDeg > 0 ? Math.pow(10, -0.4 * k * airmass(90 - sunAltDeg)) : 0;
        double cr = Math.cos(rho * Astro.DEG);
        double f = 6.2e7 / (rho * rho) + Math.pow(10, 6.15 - rho / 40) + Math.pow(10, 5.36) * (1.06 + cr * cr);
        double day = SCHAEFER_DAY * ext * (f * c + 440000 * (1 - c));
        double twilight = Math.pow(10, -0.4 * (SUN_MAG - MAG0 + 32.5 - sunAltDeg - zDeg / (360 * k))) * (100 / rho) * ext;
        double nanoLamberts = (Math.min(day, twilight) + NIGHT_B) / 1.11e-15;
        return (20.7233 - Math.log(nanoLamberts / 34.08)) / 0.92104;
    }

    /** A sky of {@code mu} magnitudes a square arcsecond in candela a square metre. */
    public static double candela(double mu) {
        return 3.183e-6 * 34.08 * Math.exp(20.7233 - 0.92104 * mu);
    }

    /**
     * A point's light against the sky round it ("c"): its whole light (magnitude {@code mag} above the air, dimmed by
     * {@code k} airmasses' worth at zenith distance {@code zDeg}) in pixels' worth of a sky of {@code mu}, each pixel
     * {@code arcsecPerPx} across. Jupiter by day is 0.3 to 1: less light than one pixel of sky, spread over several.
     */
    public static double contrast(double mag, double zDeg, double mu, double k, double arcsecPerPx) {
        return Math.pow(10, -0.4 * (mag + k * airmass(zDeg) - mu)) / (arcsecPerPx * arcsecPerPx);
    }

    /**
     * How sure one frame is of a point of light {@code c} (its light in pixels' worth of sky), on a sky giving each
     * green pixel {@code ne} electrons, the point {@code radiusPx} in radius blurred by the lens: the matched filter's
     * signal against the sky's grain (photon noise: the square root of the electrons) on the green pixels, half of them.
     */
    public static double snr1(double c, double ne, double radiusPx) {
        double r = Double.isNaN(radiusPx) ? 0 : radiusPx;
        double sig = Math.sqrt(PSF_SIGMA * PSF_SIGMA + r * r / 4);
        return c * Math.sqrt(ne) / (Math.sqrt(8 * Math.PI) * sig);
    }

    /** Frames to add up to be {@link #SURE} of it: the grain falls as the square root of the frames, the light adds. */
    public static double frames(double c, double ne, double radiusPx) {
        double s = snr1(c, ne, radiusPx);
        return s > 0 && !Double.isNaN(s) ? (SURE / s) * (SURE / s) : Double.POSITIVE_INFINITY;
    }

    /** The frames for a sight at another sky's electrons (measured: the sky's level over its grain, squared). */
    public static double frames(Sight s, double ne) {
        return frames(s.contrast, ne, s.radiusPx());
    }

    /**
     * How long to hold still for a find (seconds) at {@code fps}: {@link DayStack} adds up chunks of at least a second,
     * each long enough on its own, and is sure only once two of three agree.
     */
    public static double holdSeconds(double frames, double fps) {
        return DayStack.holdFrames(frames) / Math.max(1, fps);
    }

    /** "about 3 seconds". */
    public static String holdWords(double seconds) {
        long s = Math.max(1, (long) Math.ceil(seconds - 0.25));
        return s == 1 ? "about a second" : "about " + s + " seconds";
    }

    /** A target over today: how it is now, today's findable stretches, and its best moment. */
    public static final class Today {
        public Target target;
        public Sight now;
        /** Today's stretches with it findable, {from, to} (Unix ms, to a minute), earliest first. */
        public final List<long[]> windows = new ArrayList<long[]>();
        /** Its best moment today (the fewest frames), or null. */
        public Sight best;

        /** A stretch that hasn't ended by {@code ms} (null: none left today). */
        public long[] next(long ms) {
            for (long[] w : windows) if (w[1] > ms) return w;
            return null;
        }
    }

    /** {@code t} today (midnight to midnight in {@code tz}) from (lat, lon). */
    public static Today today(Target t, double lat, double lon, long nowMs, TimeZone tz) {
        Today d = new Today();
        d.target = t;
        d.now = sight(t, lat, lon, nowMs);
        long start = midnight(nowMs, tz), end = midnight(start + 30 * 3600_000L, tz);
        boolean was = false;
        long from = 0;
        for (long ms = start; ms <= end; ms += STEP_MS) {
            Sight s = sight(t, lat, lon, ms);
            if (s.findable && (d.best == null || s.frames < d.best.frames)) d.best = s;
            if (s.findable != was) {
                long at = ms == start ? ms : edge(t, lat, lon, ms - STEP_MS, ms, was);
                if (s.findable) from = at;
                else d.windows.add(new long[]{from, at});
            }
            was = s.findable;
        }
        if (was) d.windows.add(new long[]{from, end});
        return d;
    }

    /** Where between {@code a} (findable or not, as {@code at}) and {@code b} (the other) it changes, to a minute. */
    static long edge(Target t, double lat, double lon, long a, long b, boolean at) {
        while (b - a > 60_000L) {
            long m = (a + b) / 2;
            if (sight(t, lat, lon, m).findable == at) a = m;
            else b = m;
        }
        return at ? a : b;
    }

    /**
     * The targets findable today from (lat, lon) ({@code experts}: the faint stars too): the ones findable now first,
     * then the rest of today's in order, then those whose stretch is over. Mercury and anything without a stretch today
     * are left out.
     */
    public static List<Today> todays(double lat, double lon, long nowMs, TimeZone tz, boolean experts) {
        List<Today> out = new ArrayList<Today>();
        for (Target t : TARGETS) {
            if (t.expert && !experts) continue;
            Today d = today(t, lat, lon, nowMs, tz);
            if (!d.windows.isEmpty() || d.now.findable) out.add(d);
        }
        final long now = nowMs;
        java.util.Collections.sort(out, new java.util.Comparator<Today>() {
            @Override
            public int compare(Today a, Today b) {
                return Long.compare(rank(a, now), rank(b, now));
            }
        });
        return out;
    }

    /** For the order: now first, then by the next stretch's start, then the stretches over (latest first). */
    static long rank(Today d, long now) {
        if (d.now.findable) return Long.MIN_VALUE / 2 + (long) Math.min(1e6, d.now.frames);
        long[] w = d.next(now);
        if (w != null) return w[0];
        long[] last = d.windows.isEmpty() ? null : d.windows.get(d.windows.size() - 1);
        return Long.MAX_VALUE / 2 - (last == null ? 0 : last[1] / 1000);
    }

    /**
     * One target in a line for the Day tab: "Jupiter: now, 36° up in the west, 103° from the Sun. Hold still about 3
     * seconds." or when it can be found today.
     */
    public static String todayWords(Today d, long nowMs, TimeZone tz) {
        Sight s = d.now;
        String n = d.target.name;
        if (s.findable) {
            return String.format(Locale.US, "%s: now, %.0f° up in the %s, %.0f° from the Sun. Hold the phone still %s.", n, s.alt, way(s.az), s.elong,
                    holdWords(holdSeconds(s.frames, 30)));
        }
        long[] w = d.next(nowMs);
        if (w != null) {
            Sight b = d.best;
            String best = b != null && b.ms >= w[0] && b.ms <= w[1] ? String.format(Locale.US, ", best around %s (%.0f° up in the %s)",
                    Tonight.clock(b.ms, tz), b.alt, way(b.az)) : "";
            return String.format(Locale.US, "%s: today from %s to %s%s.", n, Tonight.clock(w[0], tz), Tonight.clock(w[1], tz), best);
        }
        if (!d.windows.isEmpty()) {
            long[] last = d.windows.get(d.windows.size() - 1);
            return String.format(Locale.US, "%s: earlier today (%s to %s).", n, Tonight.clock(d.windows.get(0)[0], tz), Tonight.clock(last[1], tz));
        }
        if (s.elong < TARGET_ELONG) return String.format(Locale.US, "%s: only %.0f° from the Sun, too close to look for.", n, s.elong);
        return n + ": not in today's daylight sky.";
    }
}
