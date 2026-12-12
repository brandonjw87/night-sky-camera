package com.brandon.nightsky.processing;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Coming up (3.12): what the sky does in the weeks ahead, worked out on the phone from where you are, for the Sky
 * Window's list. Each one says when and where, and has a moment to show it: the window's Show me sets its clock to
 * that moment and turns you to it.
 * <ul>
 * <li>Mars, Jupiter and Saturn opposite the Sun, and where each stops and turns back or goes forward again: the Mars
 * screen's sums ({@link PlanetLoop}), so the two always agree.</li>
 * <li>Mercury and Venus at their farthest from the Sun (a peak of the angle between them).</li>
 * <li>The Moon passing within {@link #MEET_DEG} of a planet, a bright star near its path or a cluster, as seen from here
 * (its parallax, up to a degree, included), at the closest moment while both are up in the dark; one it covers is an
 * occultation.</li>
 * <li>Eclipses of the Moon, umbral and penumbral: the Moon's middle against the Earth's shadow, the shadow's radii as
 * Danjon made them (the Earth 1/85 bigger for its air, as EclipseWise does), its greatest moment, magnitudes, gamma.</li>
 * <li>The rich meteor showers' best nights ({@link MeteorShowers}, the Tonight card's sums), Algol's well placed eclipses
 * ({@link VariableStars}, as the Demon Star finds them) and the comets' evenings ({@link Comets#windows}).</li>
 * </ul>
 * Pure Java: the simulator's EventsTest checks it against the published numbers for the winter of 2027.
 */
public final class Events {
    private Events() {}

    public static final String OPPOSITION = "opposition", STATION = "station", ELONGATION = "elongation", MEETING = "meeting",
            OCCULTATION = "occultation", ECLIPSE = "eclipse", SHOWER = "shower", ALGOL = "algol", COMET = "comet";
    /** The Moon this close (degrees) to a planet or a bright star, as seen from here, is a meeting. */
    public static final double MEET_DEG = 3;
    /** In the dark: the Sun at least this far down (degrees). */
    public static final double DARK_SUN = -6;
    /** A meeting counts while the Moon and the other are both at least this high (degrees): clear of the houses and trees. */
    public static final double MEET_UP = 5;
    /** The planets with oppositions and stations, and those with greatest elongations ({@link Planets#NAMES}). */
    static final int[] OUTER = {2, 3, 4}, INNER = {0, 1};
    /** The planets the Moon meets (Mercury to Saturn: the ones you see with your eyes). */
    static final int[] EYE_PLANETS = {0, 1, 2, 3, 4};
    /** The bright stars and clusters near the Moon's path (J2000 RA and Dec, degrees: SIMBAD). */
    static final Object[][] NEAR_PATH = {
            {"Regulus", 152.092962, 11.967209}, {"Spica", 201.298247, -11.161319}, {"Antares", 247.351915, -26.432003},
            {"Aldebaran", 68.980163, 16.509302}, {"Pollux", 116.328958, 28.026199}, {"the Pleiades", 56.75, 24.1167},
            {"the Beehive", 130.1, 19.67}};
    /** Algol's well placed eclipses listed at most (there's one every few nights in winter). */
    static final int ALGOL_MOST = 3;
    /** The Sun's radius (km), as {@link Foils} has it for the umbra. */
    static final double SUN_KM = 696000;
    static final long MIN = 60_000L, HOUR = 3600_000L, DAY = 86_400_000L;

    /** Something coming up. */
    public static final class Event {
        /** {@link #OPPOSITION}, {@link #MEETING}...; "Jupiter at opposition"; "Tue 10 Feb, 7:29 PM · ..." (plain words). */
        public String kind = "", title = "", line = "";
        /** What Show me turns to, by the window's name for it ("Jupiter", "the Moon", "Algol", "Quadrantids", "Comet Encke"). */
        public String find = "";
        /** The moment Show me shows (Unix ms): seen from here, in the dark when it can be. */
        public long atMs;
        /** When it happens exactly (an opposition, the eclipse's greatest moment...), which may be by day (Unix ms). */
        public long exactMs;
        /** The evening of the night it's on, noon to noon (yyyy-MM-dd): a morning's belongs to the evening before. */
        public String night = "";
        /** A meeting's distance (degrees); an eclipse's penumbral and umbral magnitudes and gamma; NaN otherwise. */
        public double sepDeg = Double.NaN, magnitude = Double.NaN, umbral = Double.NaN, gamma = Double.NaN;
        /** A meeting's or an opposition's planet ({@link Planets#NAMES}), -1 otherwise; a shower's code; who the Moon meets. */
        public int planet = -1;
        public String shower = "", with = "";
        /** Mars stops and turns back (true) or goes forward again (false), for a station. */
        public boolean backwards;
        /** For a reminder: the same event always has the same key ("opposition:Jupiter@2027-02-10", "meeting:Pleiades@2027-03-13"). */
        public String key() {
            String who = with.isEmpty() ? find : with;
            return kind + ":" + (who.startsWith("the ") ? who.substring(4) : who) + "@" + night;
        }

        @Override
        public String toString() {
            return title + " · " + line;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the list

    /** Everything coming up between two moments from a place, in order (the comets need {@link Comets#install} first). */
    public static List<Event> between(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        if (z == null) z = TimeZone.getDefault();
        List<Event> out = new ArrayList<Event>();
        for (int k : OUTER) {
            for (long t : oppositions(k, fromMs, toMs)) out.add(opposition(k, t, latDeg, lonDeg, z));
            for (long[] s : stations(k, fromMs, toMs)) out.add(station(k, s[0], s[1] < 0, latDeg, lonDeg, z));
        }
        for (int k : INNER) for (long t : elongations(k, fromMs, toMs)) out.add(elongation(k, t, latDeg, lonDeg, z));
        out.addAll(meetings(latDeg, lonDeg, z, fromMs, toMs));
        for (Eclipse e : eclipses(fromMs, toMs)) {
            Event ev = eclipse(e, latDeg, lonDeg, z);
            if (ev != null) out.add(ev);
        }
        out.addAll(showers(latDeg, lonDeg, z, fromMs, toMs));
        out.addAll(algol(latDeg, lonDeg, z, fromMs, toMs));
        out.addAll(comets(latDeg, lonDeg, z, fromMs, toMs));
        Collections.sort(out, new Comparator<Event>() {
            @Override
            public int compare(Event a, Event b) {
                return Long.compare(a.atMs, b.atMs);
            }
        });
        return out;
    }

    /**
     * When Remind me's reminder goes off: two hours before sunset on the event's night, as the meteor shower's does (at
     * once if that's gone by, and never after the moment to look).
     */
    public static long remindAt(Event e, double latDeg, double lonDeg, TimeZone z, long nowMs) {
        if (z == null) z = TimeZone.getDefault();
        long noon = NightGuide.noonOf(e.night, z);
        long sunset = Tonight.crossing(noon, DAY / 2, -0.833, latDeg * Astro.DEG, lonDeg * Astro.DEG, false, true);
        long at = sunset > 0 ? sunset - 2 * HOUR : NightGuide.at(e.night, 15, 0, z);
        return Math.max(nowMs + MIN, Math.min(at, e.atMs - 30 * MIN));
    }

    // ------------------------------------------------------------------------------------------------
    // the planets: oppositions, stations, elongations

    static double tt(long ms) {
        return Astro.jdTt(Astro.jdUtc(ms));
    }

    /**
     * Planet {@code k}'s oppositions between two moments (Unix ms, to the minute): {@link PlanetLoop}'s, so the list and
     * the Mars screen agree to the minute.
     */
    public static List<Long> oppositions(int k, long fromMs, long toMs) {
        List<Long> out = new ArrayList<Long>();
        double prev = Double.NaN;
        for (long t = fromMs - DAY; t <= toMs + DAY; t += DAY) {
            double f = PlanetLoop.fromOpposition(k, tt(t));
            if (!Double.isNaN(prev) && Math.abs(prev) < 90 && prev * f <= 0) {
                long at = PlanetLoop.utcMs(PlanetLoop.opposition(k, tt(t - DAY), tt(t)));
                if (at >= fromMs && at <= toMs) out.add(at);
            }
            prev = f;
        }
        return out;
    }

    /**
     * Planet {@code k}'s stations between two moments, {when (Unix ms, to the hour), -1 stopping to go backwards or +1
     * going forward again}: where its right ascension stops changing, as {@link PlanetLoop} (the Mars screen) has them.
     */
    public static List<long[]> stations(int k, long fromMs, long toMs) {
        List<long[]> out = new ArrayList<long[]>();
        double prev = Double.NaN;
        for (long t = fromMs - DAY; t <= toMs + DAY; t += DAY) {
            double r = PlanetLoop.raRate(k, tt(t));
            if (!Double.isNaN(prev) && (prev > 0) != (r > 0)) {
                long at = PlanetLoop.utcMs(PlanetLoop.station(k, tt(t - DAY), tt(t)));
                if (at >= fromMs && at <= toMs) out.add(new long[]{at, prev > 0 ? -1 : 1});
            }
            prev = r;
        }
        return out;
    }

    /** East of the Sun (an evening star) or west (a morning star), for planet {@code k} at a moment. */
    static boolean eastOfSun(int k, long ms) {
        double t = tt(ms);
        return wrap(PlanetLoop.lon(k, t) - PlanetLoop.sunLon(t)) > 0;
    }

    /** Mercury's or Venus's greatest elongations between two moments (Unix ms, to about ten minutes). */
    public static List<Long> elongations(int k, long fromMs, long toMs) {
        List<Long> out = new ArrayList<Long>();
        double e0 = Double.NaN, e1 = Double.NaN;
        for (long t = fromMs - 2 * DAY; t <= toMs + DAY; t += DAY) {
            double e2 = Foils.elongation(k, tt(t));
            if (!Double.isNaN(e0) && e1 >= e0 && e1 > e2) {
                // the peak is within a day of t - DAY: golden-section search there
                long lo = t - 2 * DAY, hi = t;
                while (hi - lo > 10 * MIN) {
                    long m1 = lo + (hi - lo) / 3, m2 = hi - (hi - lo) / 3;
                    if (Foils.elongation(k, tt(m1)) < Foils.elongation(k, tt(m2))) lo = m1;
                    else hi = m2;
                }
                long at = (lo + hi) / 2;
                if (at >= fromMs && at <= toMs) out.add(at);
            }
            e0 = e1;
            e1 = e2;
        }
        return out;
    }

    static Event opposition(int k, long t, double latDeg, double lonDeg, TimeZone z) {
        Event e = new Event();
        e.kind = OPPOSITION;
        e.planet = k;
        e.find = Planets.NAMES[k];
        e.exactMs = t;
        e.atMs = bestDark(k, t, latDeg, lonDeg, z);
        e.night = night(e.atMs, z);
        Planets.Seen s = Planets.seen(k, tt(t));
        e.title = Planets.NAMES[k] + " at opposition";
        // its day, not its minute: the app's planet table puts Jupiter's within the hour, Mars's within minutes
        e.line = day(t, z) + ": " + Planets.NAMES[k] + " is opposite the Sun, so it's up all night, at its "
                + "brightest " + (k == 2 ? "for two years" : "this year") + ", " + Probes.bigNumber(s.distAu * Astro.AU_KM) + " km away.";
        return e;
    }

    static Event station(int k, long t, boolean back, double latDeg, double lonDeg, TimeZone z) {
        Event e = new Event();
        e.kind = STATION;
        e.planet = k;
        e.backwards = back;
        e.find = Planets.NAMES[k];
        e.exactMs = t;
        e.atMs = bestDark(k, t, latDeg, lonDeg, z);
        e.night = night(e.atMs, z);
        String n = Planets.NAMES[k];
        e.title = back ? n + " stops and turns back" : n + " goes forward again";
        e.line = back ? day(t, z) + ": " + n + " stands still against the stars, then slides backwards (west) for a few weeks, as the Earth "
                + "overtakes it on the inside lane." : day(t, z) + ": " + n + " stands still against the stars, then moves on east again: "
                + "its backwards loop is over.";
        return e;
    }

    static Event elongation(int k, long t, double latDeg, double lonDeg, TimeZone z) {
        Event e = new Event();
        e.kind = ELONGATION;
        e.planet = k;
        e.find = Planets.NAMES[k];
        e.exactMs = t;
        double tt = tt(t), deg = Foils.elongation(k, tt);
        boolean east = eastOfSun(k, t);
        // an evening star after sunset, a morning star before sunrise: when the Sun is 6 degrees down
        e.atMs = twilight(t, latDeg, lonDeg, z, east);
        e.night = night(e.atMs, z);
        String n = Planets.NAMES[k];
        double[] en = enu(Planets.seen(k, tt(e.atMs)).dir, e.atMs, latDeg, lonDeg);
        double alt = Astro.altitude(en) / Astro.DEG;
        e.title = n + " at its farthest from the Sun";
        e.line = String.format(Locale.US, "%s: %.0f° from the Sun, the best time to see it: %s, %s at %s.", day(t, z), deg,
                east ? "an evening star after sunset" : "a morning star before sunrise",
                alt > 0 ? SkyPointer.where(alt, Astro.azimuth(en) / Astro.DEG) : "low", Tonight.clock(e.atMs, z));
        return e;
    }

    /** Show me looks no later than this in the evening when it can (10 PM): a time a kid can stay up for. */
    static final int BEDTIME_HOUR = 22;

    /**
     * The best moment to see planet {@code k} on the night of {@code t} (Unix ms): {@code t} itself when it's dark and the
     * planet is 10° up then, else when it's highest while the Sun is 12° down (or 6°, or at all, if it never is): first
     * from dusk to {@link #BEDTIME_HOUR} if it's 10° up by then, else all night.
     */
    static long bestDark(int k, long t, double latDeg, double lonDeg, TimeZone z) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        double[] d = Planets.seen(k, tt(t)).dir;
        if (Tonight.sunAlt(t, lat, lon) <= DARK_SUN && Astro.altitude(enu(d, t, latDeg, lonDeg)) / Astro.DEG >= 10) return t;
        String evening = NightGuide.eveningOf(t, z);
        long noon = NightGuide.noonOf(evening, z), bed = NightGuide.at(evening, BEDTIME_HOUR, 0, z);
        for (long end : new long[]{bed, noon + DAY}) {
            for (double sun : end == bed ? new double[]{-12, DARK_SUN} : new double[]{-12, DARK_SUN, 90}) {
                long best = -1;
                double high = end == bed ? 10 : 5;
                for (long s = noon; s <= end; s += 10 * MIN) {
                    if (Tonight.sunAlt(s, lat, lon) > sun) continue;
                    double a = Astro.altitude(enu(d, s, latDeg, lonDeg)) / Astro.DEG;
                    if (a > high) {
                        high = a;
                        best = s;
                    }
                }
                if (best >= 0) return best;
            }
        }
        return t;
    }

    /**
     * On the date of {@code t} (where you are): when the Sun gets {@link #DARK_SUN} down that evening ({@code evening}),
     * or comes up to it that morning. A planet farthest from the Sun at 1 AM on 3 Feb is shown on the evening of 3 Feb.
     */
    static long twilight(long t, double latDeg, double lonDeg, TimeZone z, boolean evening) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        long noon = NightGuide.noonOf(day(t, z, "yyyy-MM-dd"), z);
        long from = evening ? noon : noon - DAY / 2, to = evening ? noon + DAY / 2 : noon;
        boolean wasDark = Tonight.sunAlt(from, lat, lon) <= DARK_SUN;
        for (long s = from + MIN; s <= to; s += MIN) {
            boolean dark = Tonight.sunAlt(s, lat, lon) <= DARK_SUN;
            if (dark != wasDark) return evening ? s : s - MIN;
            wasDark = dark;
        }
        return t;
    }

    /** A night (yyyy-MM-dd), noon to noon: 3 AM on 4 Jan is the night of 3 Jan. */
    static String night(long ms, TimeZone z) {
        return day(ms - DAY / 2, z, "yyyy-MM-dd");
    }

    // ------------------------------------------------------------------------------------------------
    // the Moon's meetings

    /** A direction (J2000) at a moment from a place, east-north-up. */
    static double[] enu(double[] j2000, long ms, double latDeg, double lonDeg) {
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(ms), latDeg * Astro.DEG, lonDeg * Astro.DEG), j2000[0], j2000[1], j2000[2], e);
        return e;
    }

    /** The Moon's apparent radius from here (degrees), from its distance. */
    static double moonRadiusDeg(long ms, double latDeg, double lonDeg) {
        double[] m = Astro.moonOfDate(tt(ms));
        double alt = Astro.altitude(Astro.moonEnu(ms, latDeg * Astro.DEG, lonDeg * Astro.DEG));
        // nearer by about the Earth's radius times the sine of its height
        double d = m[3] - Astro.EARTH_RADIUS_KM * Math.sin(alt);
        return Math.asin(MoonGeo.RADIUS_KM / d) / Astro.DEG;
    }

    /** The things the Moon meets: their names, and their J2000 directions at noon and the next noon (stars: the same). */
    private static final class Target {
        final String name;
        final int planet;
        double[] at0, at1;

        Target(String name, int planet) {
            this.name = name;
            this.planet = planet;
        }

        /** Its J2000 direction at a moment between the two noons ({@code f} 0 to 1). */
        double[] dir(double f) {
            if (planet < 0) return at0;
            double[] d = {at0[0] + f * (at1[0] - at0[0]), at0[1] + f * (at1[1] - at0[1]), at0[2] + f * (at1[2] - at0[2])};
            double n = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
            d[0] /= n;
            d[1] /= n;
            d[2] /= n;
            return d;
        }
    }

    /**
     * The Moon's meetings with the planets and the bright stars near its path between two moments, from a place: for
     * each night, each one's closest moment while the Sun is {@link #DARK_SUN} down and both are above the horizon,
     * if under {@link #MEET_DEG} (an occultation if the Moon covers it).
     */
    public static List<Event> meetings(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        List<Event> out = new ArrayList<Event>();
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        List<Target> ts = new ArrayList<Target>();
        for (int k : EYE_PLANETS) ts.add(new Target(Planets.NAMES[k], k));
        for (Object[] s : NEAR_PATH) {
            Target t = new Target((String) s[0], -1);
            t.at0 = Astro.vec((Double) s[1] * Astro.DEG, (Double) s[2] * Astro.DEG);
            ts.add(t);
        }
        String last = NightGuide.eveningOf(toMs, z);
        for (String ev = NightGuide.eveningOf(fromMs, z); ev.compareTo(last) <= 0; ev = Comets.nextDay(ev, 1)) {
            long noon = NightGuide.noonOf(ev, z), next = noon + DAY;
            for (Target t : ts) {
                if (t.planet < 0) continue;
                t.at0 = Planets.seen(t.planet, tt(noon)).dir;
                t.at1 = Planets.seen(t.planet, tt(next)).dir;
            }
            // only the ones the Moon comes near tonight (it moves about 7 degrees in half a day, the parallax adds 1)
            double[] mid = Astro.moonOfDate(tt(noon + DAY / 2)), midJ = new double[3];
            Rot.apply(Rot.transpose(Astro.j2000ToDate(tt(noon + DAY / 2))), mid[0], mid[1], mid[2], midJ);
            List<Target> near = new ArrayList<Target>();
            for (Target t : ts) if (Astro.sep(midJ, t.dir(0.5)) / Astro.DEG < MEET_DEG + 9.5) near.add(t);
            if (near.isEmpty()) continue;
            int n = near.size();
            double[] best = new double[n];
            long[] bestT = new long[n];
            java.util.Arrays.fill(best, Double.MAX_VALUE);
            for (long s = noon; s <= next; s += 10 * MIN) {
                if (s < fromMs || s > toMs) continue;
                for (int j = 0; j < n; j++) {
                    double d = sepIfSeen(near.get(j), s, noon, latDeg, lonDeg, lat, lon);
                    if (d < best[j]) {
                        best[j] = d;
                        bestT[j] = s;
                    }
                }
            }
            for (int j = 0; j < n; j++) {
                if (best[j] > MEET_DEG + 0.5) continue;
                // to the minute round the best sample (still seen, still dark)
                long bt = bestT[j];
                double bd = best[j];
                for (long s = bestT[j] - 10 * MIN; s <= bestT[j] + 10 * MIN; s += MIN) {
                    if (s < fromMs || s > toMs || s < noon || s > next) continue;
                    double d = sepIfSeen(near.get(j), s, noon, latDeg, lonDeg, lat, lon);
                    if (d < bd) {
                        bd = d;
                        bt = s;
                    }
                }
                if (bd >= MEET_DEG) continue;
                out.add(meeting(near.get(j), bt, bd, latDeg, lonDeg, z));
            }
        }
        return out;
    }

    /** The Moon's distance from a target as seen from here (degrees), or MAX_VALUE unless both are well up in the dark. */
    private static double sepIfSeen(Target t, long s, long noon, double latDeg, double lonDeg, double lat, double lon) {
        if (Tonight.sunAlt(s, lat, lon) > DARK_SUN) return Double.MAX_VALUE;
        double[] m = Astro.moonEnu(s, lat, lon);
        if (Astro.altitude(m) / Astro.DEG < MEET_UP) return Double.MAX_VALUE;
        double[] e = enu(t.dir((s - noon) / (double) DAY), s, latDeg, lonDeg);
        if (Astro.altitude(e) / Astro.DEG < MEET_UP) return Double.MAX_VALUE;
        return Astro.sep(m, e) / Astro.DEG;
    }

    private static Event meeting(Target t, long at, double sep, double latDeg, double lonDeg, TimeZone z) {
        Event e = new Event();
        double r = moonRadiusDeg(at, latDeg, lonDeg);
        e.kind = sep < r ? OCCULTATION : MEETING;
        e.find = "the Moon";
        e.with = t.name;
        e.planet = t.planet;
        e.atMs = e.exactMs = at;
        e.night = night(at, z);
        e.sepDeg = sep;
        double[] m = Astro.moonEnu(at, latDeg * Astro.DEG, lonDeg * Astro.DEG);
        double alt = Astro.altitude(m) / Astro.DEG, az = Astro.azimuth(m) / Astro.DEG;
        double lit = Astro.moonIllumination(tt(at));
        String who = cap(t.name);
        if (e.kind.equals(OCCULTATION)) {
            e.title = "The Moon covers " + t.name;
            e.line = day(at, z) + ", " + Tonight.clock(at, z) + ": the Moon passes right in front of " + t.name + ", " + SkyPointer.where(alt, az)
                    + ". Watch it vanish behind the Moon's edge.";
        } else {
            e.title = "The Moon meets " + t.name;
            e.line = String.format(Locale.US, "%s, %s: %s %s just %s from %s (%s), %s.", day(at, z), Tonight.clock(at, z), who, isAre(t.name),
                    degrees(sep), moonWords(lit), moonWidths(sep), SkyPointer.where(alt, az));
        }
        return e;
    }

    /** "The Pleiades are", "Jupiter is". */
    static String isAre(String name) {
        return name.startsWith("the ") && name.endsWith("s") ? "are" : "is";
    }

    /** "the full Moon", "the half Moon", "a 31%-lit crescent Moon". */
    static String moonWords(double lit) {
        if (lit >= 0.97) return "the full Moon";
        if (lit >= 0.85) return "the nearly full Moon";
        if (lit <= 0.03) return "the new Moon";
        if (Math.abs(lit - 0.5) <= 0.06) return "the half Moon";
        return String.format(Locale.US, "a %d%%-lit %s Moon", Math.round(lit * 100), lit < 0.5 ? "crescent" : "gibbous");
    }

    /** "a gap of about 3 Moons": the Moon is half a degree across. */
    static String moonWidths(double deg) {
        long n = Math.round(deg / 0.52);
        return n <= 1 ? "a gap of about one Moon" : "a gap of about " + n + " Moons";
    }

    static String degrees(double d) {
        return d >= 3 ? Math.round(d) + "°" : String.format(Locale.US, "%.1f°", d);
    }

    // ------------------------------------------------------------------------------------------------
    // eclipses of the Moon

    /** An eclipse of the Moon. */
    public static final class Eclipse {
        /** The greatest moment, the penumbra's first and last touch, the umbra's (0: none), Unix ms. */
        public long greatestMs, p1Ms, p4Ms, u1Ms, u4Ms;
        /** Penumbral and umbral magnitudes at greatest, and gamma (Earth radii; negative: the Moon south of the shadow's middle). */
        public double penumbral, umbral, gamma;

        public boolean umbralToo() {
            return umbral > 0;
        }

        public boolean total() {
            return umbral >= 1;
        }
    }

    /**
     * Where the Moon is against the Earth's shadow at a moment: {its middle's distance from the shadow's middle, the
     * penumbra's radius, the umbra's, the Moon's radius} (degrees, as from the Earth's middle), then the Moon's ecliptic
     * latitude less the shadow's (degrees: its sign, north or south).
     */
    public static double[] shadow(long ms) {
        double t = tt(ms);
        double[] m = Astro.moonOfDate(t), s = Astro.sunOfDate(t);
        double off = Astro.sep(new double[]{m[0], m[1], m[2]}, new double[]{-s[0], -s[1], -s[2]});
        double pm = Math.asin(Astro.EARTH_RADIUS_KM / m[3]), ps = Math.asin(Astro.EARTH_RADIUS_KM / s[3]), ss = Math.asin(SUN_KM / s[3]);
        // Danjon's shadow (as EclipseWise has it): the Earth's radius at 45° latitude, 1/85 bigger for the air
        double earth = 0.998340 * pm * (1 + 1 / 85.0);
        double pen = earth + ps + ss, umb = earth + ps - ss, sm = Math.asin(MoonGeo.RADIUS_KM / m[3]);
        double[] ecl = eclipticOfDate(new double[]{-s[0], -s[1], -s[2]}, t);
        return new double[]{off / Astro.DEG, pen / Astro.DEG, umb / Astro.DEG, sm / Astro.DEG, m[5] / Astro.DEG - ecl[1], pm / Astro.DEG};
    }

    /** {longitude, latitude} (degrees) of a direction of date on the ecliptic of date. */
    private static double[] eclipticOfDate(double[] v, double jdTt) {
        double eps = Astro.nutation(jdTt)[2];
        double l = Math.atan2(v[1] * Math.cos(eps) + v[2] * Math.sin(eps), v[0]) / Astro.DEG;
        double b = Math.asin(Math.max(-1, Math.min(1, -v[1] * Math.sin(eps) + v[2] * Math.cos(eps)))) / Astro.DEG;
        return new double[]{l, b};
    }

    /** The eclipses of the Moon, umbral and penumbral, whose greatest moment is between two moments. */
    public static List<Eclipse> eclipses(long fromMs, long toMs) {
        List<Eclipse> out = new ArrayList<Eclipse>();
        // the full Moons: the Moon's distance from the shadow's middle at a dip, every six hours
        double a = Double.NaN, b = Double.NaN;
        for (long t = fromMs - 12 * HOUR; t <= toMs + 6 * HOUR; t += 6 * HOUR) {
            double c = shadow(t)[0];
            if (!Double.isNaN(a) && b < a && b <= c && b < 3) {
                long lo = t - 12 * HOUR, hi = t;
                while (hi - lo > 5000L) {
                    long m1 = lo + (hi - lo) / 3, m2 = hi - (hi - lo) / 3;
                    if (shadow(m1)[0] < shadow(m2)[0]) hi = m2;
                    else lo = m1;
                }
                long g = (lo + hi) / 2;
                double[] sh = shadow(g);
                double pen = (sh[1] + sh[3] - sh[0]) / (2 * sh[3]), umb = (sh[2] + sh[3] - sh[0]) / (2 * sh[3]);
                if (pen > 0 && g >= fromMs && g <= toMs) {
                    Eclipse e = new Eclipse();
                    e.greatestMs = g;
                    e.penumbral = pen;
                    e.umbral = umb;
                    e.gamma = Math.signum(sh[4]) * sh[0] / sh[5];
                    e.p1Ms = contact(g, -1, 1);
                    e.p4Ms = contact(g, 1, 1);
                    if (umb > 0) {
                        e.u1Ms = contact(g, -1, 2);
                        e.u4Ms = contact(g, 1, 2);
                    }
                    out.add(e);
                }
            }
            a = b;
            b = c;
        }
        return out;
    }

    /** When the Moon's edge first ({@code way} -1) or last touches the penumbra ({@code which} 1) or the umbra (2). */
    static long contact(long greatest, int way, int which) {
        long in = greatest, outT = greatest + way * 5 * HOUR;
        for (int i = 0; i < 40 && Math.abs(outT - in) > 1000L; i++) {
            long m = (in + outT) / 2;
            double[] sh = shadow(m);
            if (sh[0] < sh[which] + sh[3]) in = m;
            else outT = m;
        }
        return (in + outT) / 2;
    }

    /** An eclipse as seen from here, or null if the Moon is down all through it. */
    static Event eclipse(Eclipse x, double latDeg, double lonDeg, TimeZone z) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        long from = x.umbralToo() ? x.u1Ms : x.p1Ms, to = x.umbralToo() ? x.u4Ms : x.p4Ms;
        // when it's seen: the greatest moment if the Moon is up then, else its highest moment during the eclipse
        long show = -1;
        if (Tonight.moonAlt(x.greatestMs, lat, lon) > 1) show = x.greatestMs;
        else {
            double high = 1;
            for (long s = from; s <= to; s += 5 * MIN) {
                double a = Tonight.moonAlt(s, lat, lon);
                if (a > high) {
                    high = a;
                    show = s;
                }
            }
        }
        if (show < 0) return null;
        Event e = new Event();
        e.kind = ECLIPSE;
        e.find = "the Moon";
        e.exactMs = x.greatestMs;
        e.atMs = show;
        e.night = night(show, z);
        e.magnitude = x.penumbral;
        e.umbral = x.umbral;
        e.gamma = x.gamma;
        double[] m = Astro.moonEnu(show, lat, lon);
        String where = SkyPointer.where(Astro.altitude(m) / Astro.DEG, Astro.azimuth(m) / Astro.DEG);
        // the Moon comes up with it already on: say when
        long rise = Tonight.moonAlt(from, lat, lon) < 0 ? Tonight.moonCrossing(from, to, lat, lon, true) : 0;
        String start = rise > 0 ? "The Moon rises at " + Tonight.clock(rise, z) + " with it already on. " : "";
        String end = " It's over at " + Tonight.clock(to, z) + ".";
        String edge = x.gamma < 0 ? "northern" : "southern";
        if (x.total()) {
            e.title = "A total eclipse of the Moon";
            e.line = day(show, z) + ": the Moon goes right into the Earth's shadow and turns a coppery red. " + start + "Greatest at "
                    + Tonight.clock(x.greatestMs, z) + ", " + where + "." + end;
        } else if (x.umbralToo()) {
            e.title = "A partial eclipse of the Moon";
            e.line = String.format(Locale.US, "%s: the Earth's shadow takes a bite out of the Moon (%d%% of it at the most). %sMost at %s, %s.%s",
                    day(show, z), Math.round(Math.min(1, x.umbral) * 100), start, Tonight.clock(show, z), where, end);
        } else {
            e.title = "The Moon in the Earth's outer shadow";
            e.line = String.format(Locale.US, "%s: the full Moon slips through the Earth's outer shadow (a penumbral eclipse). %sAt %s, %s, its "
                    + "%s edge looks a little dusky: a camera sees it better than eyes.%s", day(show, z), start, Tonight.clock(show, z), where, edge, end);
        }
        return e;
    }

    /**
     * For the Moon's card: whether it's in the Earth's shadow now, and what bright things are near it (within 8°, as seen
     * from here): "Right now it's in the Earth's outer shadow... Nearby: Regulus is 3° away and Mars is 6° away." ("" if
     * neither).
     */
    public static String moonNow(long ms, double latDeg, double lonDeg) {
        StringBuilder b = new StringBuilder();
        double[] sh = shadow(ms);
        String edge = sh[4] < 0 ? "northern" : "southern";
        if (sh[0] < sh[2] - sh[3]) b.append("Right now it's inside the Earth's shadow: a total eclipse, so it glows a dim coppery red.");
        else if (sh[0] < sh[2] + sh[3]) b.append("Right now part of it is in the Earth's shadow: an eclipse!");
        else if (sh[0] < sh[1] + sh[3]) b.append("Right now it's in the Earth's outer shadow: a penumbral eclipse. Its ").append(edge)
                .append(" edge looks a little dusky.");
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        double[] m = Astro.moonEnu(ms, lat, lon);
        List<String> names = new ArrayList<String>();
        List<Double> seps = new ArrayList<Double>();
        double t = tt(ms);
        for (int k : EYE_PLANETS) addNear(names, seps, Planets.NAMES[k], Astro.sep(m, enu(Planets.seen(k, t).dir, ms, latDeg, lonDeg)) / Astro.DEG);
        for (Object[] s : NEAR_PATH) {
            double[] d = Astro.vec((Double) s[1] * Astro.DEG, (Double) s[2] * Astro.DEG);
            addNear(names, seps, (String) s[0], Astro.sep(m, enu(d, ms, latDeg, lonDeg)) / Astro.DEG);
        }
        if (!names.isEmpty()) {
            if (b.length() > 0) b.append(' ');
            b.append("Nearby: ");
            for (int i = 0; i < names.size(); i++) {
                b.append(i == 0 ? "" : i == names.size() - 1 ? " and " : ", ").append(i == 0 ? cap(names.get(i)) : names.get(i))
                        .append(' ').append(isAre(names.get(i))).append(' ').append(degrees(seps.get(i))).append(" away");
            }
            b.append('.');
        }
        return b.toString();
    }

    private static void addNear(List<String> names, List<Double> seps, String name, double sep) {
        if (sep > 8) return;
        int at = 0;
        while (at < seps.size() && seps.get(at) < sep) at++;
        names.add(at, name);
        seps.add(at, sep);
    }

    // ------------------------------------------------------------------------------------------------
    // meteor showers, Algol, comets

    /** The rich showers' best nights between two moments, as the Tonight card works them out. */
    static List<Event> showers(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        List<Event> out = new ArrayList<Event>();
        for (MeteorShowers.Shower sh : MeteorShowers.ALL) {
            if (sh.fireballs || sh.zhr < NightGuide.AHEAD_ZHR) continue;
            // each of its peaks in the time (once a year)
            for (long near = fromMs; near <= toMs + 200 * DAY; near += 365 * DAY) {
                double dDays = MeteorShowers.wrap(sh.peak - MeteorShowers.solarLongitude(Astro.jdUtc(near))) / 0.9856;
                long peak = Tonight.peakTime(sh, near + Math.round(dDays * DAY));
                if (peak < fromMs - DAY || peak > toMs + DAY) continue;
                String pe = NightGuide.eveningOf(peak, z);
                Tonight.ShowerNight pick = null;
                String night = "";
                for (String ev : new String[]{Comets.nextDay(pe, -1), pe}) {
                    Tonight sky = Tonight.compute(latDeg, lonDeg, NightGuide.noonOf(ev, z), z, null, Double.NaN);
                    for (Tonight.ShowerNight s : sky.showers) {
                        if (s.shower != sh) continue;
                        if (pick == null || s.eyeRate > pick.eyeRate) {
                            pick = s;
                            night = ev;
                        }
                    }
                }
                if (pick == null || pick.bestMs < fromMs || pick.bestMs > toMs) continue;
                Event e = new Event();
                e.kind = SHOWER;
                e.shower = sh.code;
                e.find = sh.name;
                e.exactMs = peak;
                e.atMs = pick.bestMs;
                e.night = night;
                e.title = "The " + sh.name;
                e.line = String.format(Locale.US, "The night of %s, best around %s: %s, when the radiant is %s. They peak at %s.", day(NightGuide.noonOf(night, z), z),
                        Tonight.clock(pick.bestMs, z), pick.eyeRate < 1.5 ? "a meteor or so an hour to the eye from here" : "about "
                                + Tonight.rate(pick.eyeRate) + " meteors an hour to the eye from here", pick.radiantAlt > 50 ? "high" : "up",
                        Tonight.clock(peak, z) + (night(peak, z).equals(night) ? "" : night(peak, z).compareTo(night) > 0 ? " the next night"
                                : " the night before"));
                if (pick.moonGain > 1.5) e.line += " The Moon's light hides the fainter ones.";
                out.add(e);
            }
        }
        return out;
    }

    /** Algol's next few well placed eclipses between two moments (as the Demon Star and the Tonight card find them). */
    static List<Event> algol(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        List<Event> out = new ArrayList<Event>();
        for (long m : VariableStars.minima(fromMs, toMs)) {
            VariableStars.Dimming d = VariableStars.placed(m, latDeg, lonDeg, z);
            if (d == null) continue;
            Event e = new Event();
            e.kind = ALGOL;
            e.find = "Algol";
            e.atMs = e.exactMs = m;
            e.night = d.night;
            e.title = "The Demon Star dims";
            e.line = VariableStars.line(d, z, false);
            out.add(e);
            if (out.size() >= ALGOL_MOST) break;
        }
        return out;
    }

    /** The comets' evenings between two moments ({@link Comets#windows}): each at its best evening. */
    static List<Event> comets(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        List<Event> out = new ArrayList<Event>();
        for (Comets.Window w : Comets.windows(latDeg, lonDeg, z, fromMs, toMs)) {
            if (w.best == null) continue;
            // listed (and shown) on its first evening worth it without the Moon in the way, or its first at all
            Comets.Night first = null;
            for (Comets.Night n : w.nights) {
                if (!n.worth || n.atMs < fromMs - DAY / 2) continue;
                if (!n.moonHides) {
                    first = n;
                    break;
                }
                if (first == null) first = n;
            }
            if (first == null) first = w.best;
            Event e = new Event();
            e.kind = COMET;
            e.find = w.comet.name;
            e.atMs = first.atMs;
            e.exactMs = w.best.atMs;
            e.night = first.evening;
            e.title = w.comet.name + (first.morning ? " before dawn" : " after dusk");
            e.line = w.line;
            out.add(e);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "Tue 10 Feb" in a zone. */
    public static String day(long ms, TimeZone z) {
        return day(ms, z, "EEE d MMM");
    }

    static String day(long ms, TimeZone z, String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(z != null ? z : TimeZone.getDefault());
        return f.format(new Date(ms));
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static double wrap(double d) {
        return ((d + 180) % 360 + 360) % 360 - 180;
    }
}
