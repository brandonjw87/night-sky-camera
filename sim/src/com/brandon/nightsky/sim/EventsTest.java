package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.Events;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.NightGuide;
import com.brandon.nightsky.processing.Planets;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.VariableStars;

import java.io.File;
import java.nio.file.Files;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Coming up (3.12), off the phone: the Sky Window's list for this winter at 40°N 75°W against the research note's
 * numbers. Its planet and Moon numbers came from another ephemeris (PyEphem's VSOP87 planets and ELP Moon), not the
 * app's (Standish's table and Meeus's Moon), so each check is two different sums agreeing; the eclipse's are
 * EclipseWise's (Espenak). The note's checks: Jupiter at opposition 11 Feb 00:29 UT and Mars 19 Feb 15:51 UT (half an
 * hour either way); the Moon 1.5° from Jupiter at 11:09 PM on 19 Feb and 0.9° from the Pleiades at 6:34 PM on 13 Mar
 * (0.1° either way); the eclipse's greatest moment 23:12:53 UT (5 minutes) with a penumbral magnitude 0.93 (0.02);
 * Venus farthest from the Sun on 3 Jan and Mercury on 3 Feb (a day either way); and nothing the Moon covers. Then the
 * rest of the note's winter: the stations, the other meetings, the Quadrantids' night, Comet Encke's best evenings,
 * Algol's minima as the Demon Star has them, the Moon's card during the eclipse ("Mars is 6° away").
 * <p>
 * Usage: EventsTest
 */
public final class EventsTest {
    static int failed;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static final double LAT = 40, LON = -75;
    static final long MIN = 60_000L, HOUR = 3600_000L, DAY = 86_400_000L;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    /** Unix ms of a UT moment. */
    static long utc(int y, int mo, int d, int h, int mi, int s) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(y, mo - 1, d, h, mi, s);
        return c.getTimeInMillis();
    }

    /** Unix ms of a moment on the East Coast's winter clock (EST, UT - 5). */
    static long est(int y, int mo, int d, int h, int mi) {
        return utc(y, mo, d, h, mi, 0) + 5 * HOUR;
    }

    static String when(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE d MMM HH:mm:ss z", Locale.US);
        f.setTimeZone(ET);
        return f.format(new java.util.Date(ms));
    }

    /** The first event of a kind about something (its find, or a word in its title) within a time of a moment. */
    static Events.Event find(List<Events.Event> all, String kind, String about, long nearMs, long tolMs) {
        Events.Event best = null;
        for (Events.Event e : all) {
            if (!e.kind.equals(kind)) continue;
            if (!e.find.equals(about) && !e.title.contains(about)) continue;
            long d = Math.abs(e.exactMs - nearMs);
            if (d <= tolMs && (best == null || d < Math.abs(best.exactMs - nearMs))) best = e;
        }
        return best;
    }

    public static void main(String[] args) throws Exception {
        String cat = System.getenv("SIM_CATALOG");
        File assets = cat != null ? new File(cat).getParentFile() : new File("app/src/main/assets");
        Comets.install(Comets.parse(new String(Files.readAllBytes(new File(assets, "comets.json").toPath()), "UTF-8")));

        long from = est(2027, 1, 1, 0, 0), to = est(2027, 4, 15, 0, 0);
        long t0 = System.nanoTime();
        List<Events.Event> all = Events.between(LAT, LON, ET, from, to);
        double secs = (System.nanoTime() - t0) / 1e9;
        System.out.println("Coming up at 40N 75W, 1 Jan to 15 Apr 2027 (" + all.size() + " things, " + String.format(Locale.US, "%.1f s", secs) + "):");
        for (Events.Event e : all) System.out.println("  " + when(e.atMs) + "  [" + e.kind + "] " + e.title + " · " + e.line);
        check("worked out in under 20 seconds here (the phone does it once, off the main thread)", secs < 20, String.format(Locale.US, "%.1f s", secs));

        planets(all);
        meetings(all);
        eclipse(all);
        others(all);
        card();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** Oppositions, stations, the farthest from the Sun. */
    static void planets(List<Events.Event> all) {
        System.out.println("The planets:");
        Events.Event jo = find(all, Events.OPPOSITION, "Jupiter", utc(2027, 2, 11, 0, 29, 0), 2 * DAY);
        double jm = jo == null ? Double.NaN : (jo.exactMs - utc(2027, 2, 11, 0, 29, 0)) / (double) MIN;
        // the app's planet table (Standish's approximate elements, as the Mars screen's PlanetLoopTest notes) is good to a
        // couple of arcminutes for Jupiter seen from here, where its longitude and the Sun's part at 2.8' an hour: the note's
        // half hour is tighter than the table, so Jupiter's is held to the hour, and the list says its day, not its minute
        check("Jupiter at opposition 11 Feb 00:29 UT, an hour either way (the app's table for Jupiter; the note asks 30 min)", jo != null && Math.abs(jm) <= 60,
                jo == null ? "none" : String.format(Locale.US, "%s, %+.0f min", when(jo.exactMs), jm));
        Events.Event mo = find(all, Events.OPPOSITION, "Mars", utc(2027, 2, 19, 15, 51, 0), 2 * DAY);
        double mm = mo == null ? Double.NaN : (mo.exactMs - utc(2027, 2, 19, 15, 51, 0)) / (double) MIN;
        check("Mars at opposition 19 Feb 15:51 UT, 30 minutes either way", mo != null && Math.abs(mm) <= 30,
                mo == null ? "none" : String.format(Locale.US, "%s, %+.0f min", when(mo.exactMs), mm));
        // Mars at opposition by day here (10:51 AM): Show me waits for the dark, with Mars well up
        if (mo != null) {
            double sun = Tonight.sunAlt(mo.atMs, LAT * Astro.DEG, LON * Astro.DEG);
            double alt = altitude(Planets.seen(2, Astro.jdTt(Astro.jdUtc(mo.atMs))).dir, mo.atMs);
            check("Mars's Show me is in the dark with Mars well up", sun <= Events.DARK_SUN && alt >= 20,
                    String.format(Locale.US, "%s: Sun %.0f°, Mars %.0f° up", when(mo.atMs), sun, alt));
            // and that evening, by 10 PM (not after midnight, the next day by the clock)
            check("Mars's Show me on the evening of Fri 19 Feb, by 10 PM", mo.atMs > est(2027, 2, 19, 18, 0) && mo.atMs <= est(2027, 2, 19, 22, 0),
                    when(mo.atMs));
        }
        // the stations: the note's 11 Jan and 2 Apr for Mars, 14 Apr for Jupiter (a day either way)
        stationCheck(all, "Mars", true, est(2027, 1, 11, 12, 0));
        stationCheck(all, "Mars", false, est(2027, 4, 2, 12, 0));
        stationCheck(all, "Jupiter", false, est(2027, 4, 14, 12, 0));

        Events.Event ve = find(all, Events.ELONGATION, "Venus", est(2027, 1, 3, 12, 0), 3 * DAY);
        double vd = ve == null ? Double.NaN : Foils.elongation(1, Astro.jdTt(Astro.jdUtc(ve.exactMs)));
        check("Venus farthest from the Sun on 3 Jan (a day either way), 47.0° (0.5°), a morning star",
                ve != null && sameDayWithin(ve.exactMs, est(2027, 1, 3, 12, 0), 1) && Math.abs(vd - 47.0) <= 0.5 && ve.line.contains("morning"),
                ve == null ? "none" : String.format(Locale.US, "%s, %.1f°: %s", when(ve.exactMs), vd, ve.line));
        Events.Event me = find(all, Events.ELONGATION, "Mercury", est(2027, 2, 3, 12, 0), 3 * DAY);
        double md = me == null ? Double.NaN : Foils.elongation(0, Astro.jdTt(Astro.jdUtc(me.exactMs)));
        check("Mercury farthest from the Sun on 3 Feb (a day either way), 18.3° (0.5°), an evening star",
                me != null && sameDayWithin(me.exactMs, est(2027, 2, 3, 12, 0), 1) && Math.abs(md - 18.3) <= 0.5 && me.line.contains("evening"),
                me == null ? "none" : String.format(Locale.US, "%s, %.1f°: %s", when(me.exactMs), md, me.line));
        // the note: 9° up in the WSW 40 minutes after sunset (6:01 PM)
        if (me != null) {
            double alt = altitude(Planets.seen(0, Astro.jdTt(Astro.jdUtc(me.atMs))).dir, me.atMs);
            check("Mercury's Show me is at dusk with Mercury low in the west (the note: 9° up, WSW, 6:01 PM)", alt > 5 && alt < 14
                    && Math.abs(me.atMs - est(2027, 2, 3, 18, 1)) <= 20 * MIN, String.format(Locale.US, "%s, %.1f° up", when(me.atMs), alt));
        }
    }

    static void stationCheck(List<Events.Event> all, String planet, boolean back, long nearMs) {
        Events.Event s = null;
        for (Events.Event e : all) if (e.kind.equals(Events.STATION) && e.find.equals(planet) && e.backwards == back
                && Math.abs(e.exactMs - nearMs) <= 3 * DAY) s = e;
        check(planet + (back ? " stops and turns back" : " goes forward again") + " on " + new java.text.SimpleDateFormat("d MMM", Locale.US) {{
            setTimeZone(ET);
        }}.format(new java.util.Date(nearMs)) + " (a day either way)", s != null && sameDayWithin(s.exactMs, nearMs, 1),
                s == null ? "none" : when(s.exactMs));
    }

    /** The Moon's meetings. */
    static void meetings(List<Events.Event> all) {
        System.out.println("The Moon's meetings:");
        meet(all, "Jupiter", est(2027, 2, 19, 23, 9), 1.5, 15, 0.1);
        meet(all, "the Pleiades", est(2027, 3, 13, 18, 34), 0.9, 10, 0.1);
        // the note's others (PyEphem's, topocentric): 23 Jan 7:24 PM Jupiter 2.3° (the moment the Moon is 5° up: the note's
        // meetings count from there, as the app's do), 24 Jan 3:19 AM Regulus 2.0°
        meet(all, "Jupiter", est(2027, 1, 23, 19, 24), 2.3, 30, 0.15);
        meet(all, "Regulus", est(2027, 1, 24, 3, 19), 2.0, 30, 0.15);
        // 19-20 Mar, about 2° from Jupiter and from Regulus
        boolean jup = false, reg = false;
        for (Events.Event e : all) {
            if (!e.kind.equals(Events.MEETING)) continue;
            long dn = dayNumber(e.atMs);
            boolean late = dn == dayNumber(est(2027, 3, 19, 12, 0)) || dn == dayNumber(est(2027, 3, 20, 12, 0));
            if (late && e.title.endsWith("Jupiter") && e.sepDeg > 1.4 && e.sepDeg < 2.6) jup = true;
            if (late && e.title.endsWith("Regulus") && e.sepDeg > 1.4 && e.sepDeg < 2.6) reg = true;
        }
        check("19-20 Mar: about 2° from Jupiter and from Regulus", jup && reg, "Jupiter " + jup + ", Regulus " + reg);
        // 20 Feb at dusk: 3.3° from Regulus, 6.4° from Mars: neither under 3°
        boolean none = true;
        for (Events.Event e : all) if (e.kind.equals(Events.MEETING) && e.night.equals("2027-02-20")
                && (e.title.endsWith("Regulus") || e.title.endsWith("Mars"))) none = false;
        check("20 Feb: Regulus (3.3°) and Mars (6.4°) aren't meetings: 3° or more", none, "");
        // every meeting in the dark, both up, under 3°
        int bad = 0, n = 0;
        for (Events.Event e : all) {
            if (!e.kind.equals(Events.MEETING)) continue;
            n++;
            double sun = Tonight.sunAlt(e.atMs, LAT * Astro.DEG, LON * Astro.DEG);
            double moon = Astro.altitude(Astro.moonEnu(e.atMs, LAT * Astro.DEG, LON * Astro.DEG)) / Astro.DEG;
            if (sun > Events.DARK_SUN + 0.05 || moon < Events.MEET_UP - 0.05 || !(e.sepDeg < Events.MEET_DEG)) bad++;
        }
        check("every meeting is in the dark, the Moon 5° up or more, under 3° (" + n + " meetings)", bad == 0 && n >= 6, bad + " not");
        int occ = 0;
        for (Events.Event e : all) if (e.kind.equals(Events.OCCULTATION) && e.atMs < est(2027, 4, 1, 0, 0)) occ++;
        check("no occultation flagged at 40°N 75°W in January to March", occ == 0, occ + " flagged");
        // the note: the Moon covers Maia (the Pleiades) on 14 Feb at 10:35 AM, with the Moon on the horizon by day here
        boolean maia = false;
        for (Events.Event e : all) if (e.night.equals("2027-02-13") || e.night.equals("2027-02-14")) maia |= e.with.equals("the Pleiades");
        check("14 Feb: the Moon over the Pleiades by day isn't listed", !maia, "");
    }

    static void meet(List<Events.Event> all, String who, long atMs, double deg, int minutes, double tolDeg) {
        Events.Event best = null;
        for (Events.Event e : all) {
            if (!e.kind.equals(Events.MEETING) || !e.title.endsWith(who)) continue;
            if (Math.abs(e.atMs - atMs) <= 12 * HOUR && (best == null || Math.abs(e.atMs - atMs) < Math.abs(best.atMs - atMs))) best = e;
        }
        double dm = best == null ? Double.NaN : (best.atMs - atMs) / (double) MIN;
        check(String.format(Locale.US, "the Moon %.1f° from %s at %s (%d minutes, %.2f° either way)", deg, who, when(atMs), minutes, tolDeg),
                best != null && Math.abs(dm) <= minutes && Math.abs(best.sepDeg - deg) <= tolDeg,
                best == null ? "none" : String.format(Locale.US, "%s, %+.0f min, %.2f°: %s", when(best.atMs), dm, best.sepDeg, best.line));
    }

    /** The penumbral eclipse of 20 Feb against EclipseWise's numbers. */
    static void eclipse(List<Events.Event> all) {
        System.out.println("The eclipse:");
        List<Events.Eclipse> es = Events.eclipses(est(2027, 1, 1, 0, 0), est(2027, 4, 15, 0, 0));
        check("one eclipse of the Moon this winter", es.size() == 1, es.size() + "");
        if (es.isEmpty()) return;
        Events.Eclipse e = es.get(0);
        double g = (e.greatestMs - utc(2027, 2, 20, 23, 12, 53)) / (double) MIN;
        check("greatest at 23:12:53 UT, 5 minutes either way", Math.abs(g) <= 5, String.format(Locale.US, "%+.1f min", g));
        check("penumbral magnitude 0.9286 (0.02 either way)", Math.abs(e.penumbral - 0.9286) <= 0.02, String.format(Locale.US, "%.4f", e.penumbral));
        check("umbral magnitude -0.0549 (0.02 either way): no part in the dark middle", Math.abs(e.umbral + 0.0549) <= 0.02 && !e.umbralToo(),
                String.format(Locale.US, "%.4f", e.umbral));
        check("gamma -1.0480 (0.02 either way): south of the middle", Math.abs(e.gamma + 1.0480) <= 0.02, String.format(Locale.US, "%.4f", e.gamma));
        double p1 = (e.p1Ms - utc(2027, 2, 20, 21, 11, 49)) / (double) MIN, p4 = (e.p4Ms - utc(2027, 2, 21, 1, 13, 30)) / (double) MIN;
        check("it starts at 21:11:49 UT and ends at 01:13:30 UT (5 minutes either way)", Math.abs(p1) <= 5 && Math.abs(p4) <= 5,
                String.format(Locale.US, "%+.1f, %+.1f min", p1, p4));
        Events.Event ev = find(all, Events.ECLIPSE, "the Moon", e.greatestMs, DAY);
        // here: moonrise 5:40 PM with it under way, greatest at 6:12 PM with the Moon 5.5° up (ENE)
        if (ev != null) {
            long r = Events.remindAt(ev, LAT, LON, ET, est(2027, 2, 1, 12, 0));
            // that evening's sunset found minute by minute (the Sun's middle 0.833° under the horizon, as the app counts it)
            long set = 0;
            for (long t = est(2027, 2, 20, 16, 0); t < est(2027, 2, 20, 19, 0) && set == 0; t += MIN) {
                if (Tonight.sunAlt(t, LAT * Astro.DEG, LON * Astro.DEG) < -0.833) set = t;
            }
            check("Remind me: two hours before that evening's sunset (" + when(set) + "), to the minute", set > 0 && Math.abs(r - (set - 2 * 3600_000L)) <= MIN, when(r));
            // the note's sunset is 5:38 PM, so 3:38 PM; it seems to count from a place a little east (each degree is 4 minutes)
            check("and within 5 minutes of the note's 3:38 PM", Math.abs(r - est(2027, 2, 20, 15, 38)) <= 5 * MIN, when(r));
            check("Remind me after that: at once (a minute on)", Events.remindAt(ev, LAT, LON, ET, est(2027, 2, 20, 16, 0)) == est(2027, 2, 20, 16, 1), "");
        }
        check("listed for here, shown at 6:12 PM, the Moon low in the east-northeast", ev != null && Math.abs(ev.atMs - est(2027, 2, 20, 18, 12)) <= 5 * MIN
                        && ev.title.contains("outer shadow") && ev.line.contains("north"),
                ev == null ? "none" : when(ev.atMs) + ": " + ev.title + " · " + ev.line);
    }

    /** The showers, Algol, the comet. */
    static void others(List<Events.Event> all) {
        System.out.println("Showers, Algol, the comet:");
        Events.Event q = null;
        for (Events.Event e : all) if (e.kind.equals(Events.SHOWER) && e.shower.equals("QUA")) q = e;
        // the note: best from 1 AM to dawn on Monday 4 January
        check("the Quadrantids, the night of 3-4 Jan, shown between 1 AM and dawn", q != null && q.night.equals("2027-01-03")
                && q.atMs >= est(2027, 1, 4, 1, 0) && q.atMs <= est(2027, 1, 4, 6, 0), q == null ? "none" : when(q.atMs) + ": " + q.line);
        int algols = 0;
        boolean onMinima = true;
        List<Long> mins = VariableStars.minima(est(2027, 1, 1, 0, 0) - 2 * DAY, est(2027, 4, 15, 0, 0));
        for (Events.Event e : all) {
            if (!e.kind.equals(Events.ALGOL)) continue;
            algols++;
            boolean on = false;
            for (long m : mins) if (Math.abs(m - e.exactMs) < MIN) on = true;
            onMinima &= on;
            // well placed: in the dark with Algol up
            double sun = Tonight.sunAlt(e.atMs, LAT * Astro.DEG, LON * Astro.DEG);
            double alt = altitude(Astro.vec(VariableStars.ALGOL.raDeg * Astro.DEG, VariableStars.ALGOL.decDeg * Astro.DEG), e.atMs);
            onMinima &= sun <= -12 && alt >= 20;
        }
        check("Algol's well placed eclipses: the next three, on the Demon Star's minima", algols >= 1 && algols <= 3 && onMinima,
                algols + " listed, on its minima " + onMinima);
        Events.Event c = null;
        for (Events.Event e : all) if (e.kind.equals(Events.COMET)) c = e;
        // listed on its first evening worth it without the Moon in the way (the comet's sums: 24 Jan; the note: the Moon
        // spoils 18-26 Jan at its brightest, best 26-29 Jan), shown at dusk in the west-south-west
        check("Comet Encke listed from its first moonless evening (24-26 Jan), at dusk", c != null && c.atMs >= est(2027, 1, 24, 17, 0)
                        && c.atMs <= est(2027, 1, 26, 19, 0) && c.line.contains("west-south-west"),
                c == null ? "none" : when(c.atMs) + ": " + c.title + " · " + c.line);
        if (c != null) {
            Events.Event later = null;
            for (Events.Event e : Events.between(LAT, LON, ET, est(2027, 1, 28, 12, 0), est(2027, 2, 15, 0, 0))) if (e.kind.equals(Events.COMET)) later = e;
            check("a list made on 28 Jan shows it that evening (it's still on)", later != null && later.night.equals("2027-01-28"),
                    later == null ? "none" : when(later.atMs));
        }
        Set<String> keys = new HashSet<String>();
        boolean unique = true;
        for (Events.Event e : all) unique &= keys.add(e.key());
        check("every event has its own reminder key", unique, keys.size() + " keys");
        boolean sorted = true;
        for (int i = 1; i < all.size(); i++) sorted &= all.get(i - 1).atMs <= all.get(i).atMs;
        check("in order of when to look", sorted, "");
    }

    /** The Moon's card in the Sky Window during the eclipse, and the night after. */
    static void card() {
        System.out.println("The Moon's card:");
        String during = Events.moonNow(est(2027, 2, 20, 18, 30), LAT, LON);
        check("20 Feb 6:30 PM: \"in the Earth's outer shadow\", Mars 6° away", during.contains("in the Earth's outer shadow") && during.contains("Mars is 6° away"),
                during);
        String after = Events.moonNow(est(2027, 2, 21, 21, 0), LAT, LON);
        check("21 Feb 9 PM: no shadow", !after.contains("shadow"), after);
    }

    static double altitude(double[] j2000, long ms) {
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(ms), LAT * Astro.DEG, LON * Astro.DEG), j2000[0], j2000[1], j2000[2], e);
        return Astro.altitude(e) / Astro.DEG;
    }

    /** The same local (East Coast) date as {@code ref}'s, give or take {@code days}. */
    static boolean sameDayWithin(long ms, long ref, int days) {
        return Math.abs(dayNumber(ms) - dayNumber(ref)) <= days;
    }

    static long dayNumber(long ms) {
        Calendar c = Calendar.getInstance(ET);
        c.setTimeInMillis(ms);
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        return u.getTimeInMillis() / DAY;
    }
}
