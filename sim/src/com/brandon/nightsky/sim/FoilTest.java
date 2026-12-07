package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.Planets;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.SatSky;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

/**
 * Rare Sky foils and rarity gems (3.11), off the phone. Every card has a rarity; the rare skies come when the
 * published tables say they do (oppositions, greatest elongations, Algol's minima, supermoons, eclipses of the Moon, a
 * station flying into the Earth's shadow); none is so common it's on more than one evening in ten; a foil earns half
 * the card's points once, a caught card turns foil when caught again in a rare sky, "Both saw it" gets it too, the
 * badges, the shimmer, and the album kept as JSON (an older album still read).
 * <p>
 * Usage: FoilTest
 */
public final class FoilTest {
    static int failed;
    static final double LAT = 39.0, LON = -77.0;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static SkyWindow.Catalogue cat;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        return MoonshotTest.utc(y, mo, d, h, mi);
    }

    static String when(long t) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.setTimeInMillis(t);
        return String.format(Locale.US, "%04d-%02d-%02d %02d:%02d UT", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    static double tt(long t) {
        return Astro.jdTt(Astro.jdUtc(t));
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        cat = new SkyWindow.Catalogue(stars);
        // Jupiter's opposition night (11 February 2027), midnight in the eastern US
        long tj = utc(2027, 2, 11, 5, 0);
        SkyWindow.Sky sj = SkyWindow.sky(cat, tj, LAT, LON, true);
        SkyHunt.Deck d = SkyHunt.deck(sj, stars);
        tiers(d);
        oppositions(d);
        elongations();
        algol(d);
        moons(d);
        stations(d);
        rules(d, sj, tj);
        year(d);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------

    static void tiers(SkyHunt.Deck d) {
        System.out.println("== rarity");
        Foils.Tier[] all = Foils.Tier.values();
        int[] n = new int[all.length];
        int none = 0;
        for (SkyHunt.Card c : d.cards) {
            Foils.Tier t = Foils.tier(c);
            if (t == null) none++;
            else n[t.ordinal()]++;
        }
        StringBuilder w = new StringBuilder();
        for (Foils.Tier t : all) w.append(t.gem).append(' ').append(t.word).append(' ').append(n[t.ordinal()]).append(", ");
        System.out.println("  " + d.cards.size() + " cards: " + w);
        check("every card has a tier", none == 0, none + " without");
        check("by points: 20 Common, 25 and 40 Uncommon, 50 and 80 Rare, 100 and 150 Epic, 200 and 300 Legendary",
                Foils.tier(20) == Foils.Tier.COMMON && Foils.tier(10) == Foils.Tier.COMMON && Foils.tier(25) == Foils.Tier.UNCOMMON
                        && Foils.tier(40) == Foils.Tier.UNCOMMON && Foils.tier(50) == Foils.Tier.RARE && Foils.tier(80) == Foils.Tier.RARE
                        && Foils.tier(100) == Foils.Tier.EPIC && Foils.tier(150) == Foils.Tier.EPIC && Foils.tier(200) == Foils.Tier.LEGENDARY
                        && Foils.tier(300) == Foils.Tier.LEGENDARY, "");
        boolean some = true;
        for (int k : n) some &= k > 0;
        check("some of every tier, Legendary the fewest", some && n[Foils.Tier.LEGENDARY.ordinal()] <= n[Foils.Tier.EPIC.ordinal()]
                && n[Foils.Tier.LEGENDARY.ordinal()] < n[Foils.Tier.COMMON.ordinal()], w.toString());
        HashSet<String> gems = new HashSet<String>();
        HashSet<Integer> cols = new HashSet<Integer>();
        for (Foils.Tier t : all) {
            gems.add(t.gem);
            cols.add(t.colour);
        }
        SkyHunt.Card jup = d.get("planet:Jupiter");
        check("each its own gem and colour; Jupiter (25) Uncommon", gems.size() == all.length && cols.size() == all.length && jup != null
                && "◆ Uncommon".equals(Foils.tierWords(jup)), jup == null ? "" : Foils.tierWords(jup));
    }

    // ------------------------------------------------------------------------------------------------

    /** J2000 ecliptic longitude of a J2000 direction (radians). */
    static double eclLon(double[] v) {
        double e = 23.4392911 * Astro.DEG;
        return Math.atan2(v[1] * Math.cos(e) + v[2] * Math.sin(e), v[0]);
    }

    /** Planet {@code k}'s ecliptic longitude less the Sun's, less 180° (degrees, -180 to 180): 0 at opposition. */
    static double fromOpposition(int k, long t) {
        double x = (eclLon(Planets.seen(k, tt(t)).dir) - eclLon(Foils.sunJ2000(tt(t)))) / Astro.DEG - 180;
        while (x <= -180) x += 360;
        while (x > 180) x -= 360;
        return x;
    }

    /** When planet {@code k} is at opposition between two times (UTC ms), to the second, or -1. */
    static long opposition(int k, long from, long to) {
        double fp = fromOpposition(k, from);
        for (long t = from + 3600_000L; t <= to; t += 3600_000L) {
            double f = fromOpposition(k, t);
            if ((fp < 0) != (f < 0) && Math.abs(f - fp) < 10) {
                long a = t - 3600_000L, b = t;
                boolean neg = fp < 0;
                while (b - a > 1000) {
                    long m = (a + b) / 2;
                    if ((fromOpposition(k, m) < 0) == neg) a = m;
                    else b = m;
                }
                return a;
            }
            fp = f;
        }
        return -1;
    }

    static void oppositions(SkyHunt.Deck d) {
        System.out.println("== oppositions (2027)");
        // Published: Jupiter at opposition 11 February 2027 01:29, Mars 19 February 2027 16:51, in UT+1 (the National
        // Astronomical Observatory of Japan's koyomi "phenomena" table, eco.mtk.nao.ac.jp, set to UT+1; the same times in
        // hemel.waarnemen.com's "Jupiteroppositie 11 februari 2027" and "Marsoppositie 19 februari 2027", Dutch winter
        // time), so 00:29 and 15:51 UT. Opposition: the planet's ecliptic longitude 180° from the Sun's.
        int[] ks = {3, 2};
        long[] pub = {utc(2027, 2, 11, 0, 29), utc(2027, 2, 19, 15, 51)};
        for (int i = 0; i < ks.length; i++) {
            int k = ks[i];
            long o = opposition(k, utc(2027, 1, 20, 0, 0), utc(2027, 3, 10, 0, 0));
            double h = (o - pub[i]) / 3600_000.0;
            check(Planets.NAMES[k] + "'s opposition within a day of the published time", o > 0 && Math.abs(h) <= 24,
                    String.format(Locale.US, "%s, %+.2f h from %s", when(o), h, when(pub[i])));
            // how long the foil's on: 170° from the Sun or more, a night at a time
            int nights = 0;
            long mid = utc(2027, 2, k == 3 ? 11 : 20, 5, 0);
            for (int day = -40; day <= 40; day++) {
                if (Foils.elongation(k, tt(mid + day * 86400_000L)) >= 170) nights++;
            }
            check(Planets.NAMES[k] + " at opposition for a couple of weeks, not more", nights >= 5 && nights <= 25, nights + " nights 170° or more from the Sun");
        }
        // the foil itself, at midnight in the eastern US, the planet high in the south
        SkyWindow.Sky s = SkyWindow.sky(cat, utc(2027, 2, 11, 5, 0), LAT, LON, true);
        Foils.Foil fj = Foils.check(d.get("planet:Jupiter"), s, s.utcMs);
        check("Jupiter that night: a foil, at opposition", fj != null && Foils.OPPOSITION.equals(fj.code)
                && fj.words.equals("Jupiter at opposition: the closest and brightest it gets this year"), String.valueOf(fj));
        SkyWindow.Sky sm = SkyWindow.sky(cat, utc(2027, 2, 20, 5, 0), LAT, LON, true);
        Foils.Foil fm = Foils.check(d.get("planet:Mars"), sm, sm.utcMs);
        check("Mars on its night: at opposition, the closest for two years", fm != null && Foils.OPPOSITION.equals(fm.code)
                && fm.words.endsWith("for two years"), String.valueOf(fm));
        SkyWindow.Sky sb = SkyWindow.sky(cat, utc(2027, 1, 11, 5, 0), LAT, LON, true);
        Foils.Foil fb = Foils.check(d.get("planet:Jupiter"), sb, sb.utcMs);
        check("a month before: not at opposition", sb.find("Jupiter").altDeg > 0 && (fb == null || !Foils.OPPOSITION.equals(fb.code)),
                String.format(Locale.US, "%.0f° from the Sun", Foils.elongation(3, tt(sb.utcMs))));
    }

    static void elongations() {
        System.out.println("== Mercury and Venus at their farthest from the Sun");
        // Published (the NAOJ koyomi table above, UT+1, to the hour): Venus greatest elongation west 3 January 2027 19h
        // (46°57'), Mercury east 3 February 07h (18°19'), west 17 March 08h (27°38'), east 28 May 11h (22°55'), west
        // 15 July 20h (20°42').
        int[] k = {1, 0, 0, 0, 0};
        long[] pub = {utc(2027, 1, 3, 18, 0), utc(2027, 2, 3, 6, 0), utc(2027, 3, 17, 7, 0), utc(2027, 5, 28, 10, 0), utc(2027, 7, 15, 19, 0)};
        double[] deg = {46 + 57 / 60.0, 18 + 19 / 60.0, 27 + 38 / 60.0, 22 + 55 / 60.0, 20 + 42 / 60.0};
        double worstH = 0, worstDeg = 0;
        boolean found = true;
        StringBuilder w = new StringBuilder();
        for (int i = 0; i < k.length; i++) {
            double g = Foils.greatestElongation(k[i], tt(pub[i]));
            if (Double.isNaN(g)) {
                found = false;
                continue;
            }
            double h = (g - tt(pub[i])) * 24, e = Foils.elongation(k[i], g);
            worstH = Math.max(worstH, Math.abs(h));
            worstDeg = Math.max(worstDeg, Math.abs(e - deg[i]));
            w.append(String.format(Locale.US, "%s %+.1f h %.2f°; ", Planets.NAMES[k[i]], h, e));
        }
        System.out.println("  " + w);
        check("each within 12 hours of the published time, and the right size (within 0.2°)", found && worstH <= 12 && worstDeg <= 0.2,
                String.format(Locale.US, "worst %.1f h, %.2f°", worstH, worstDeg));
        double far = Foils.greatestElongation(0, tt(utc(2027, 2, 10, 6, 0)));
        check("a week after one: not near another", Double.isNaN(far) || Math.abs(far - tt(utc(2027, 2, 10, 6, 0))) > 3, "");
    }

    // ------------------------------------------------------------------------------------------------

    static void algol(SkyHunt.Deck d) {
        System.out.println("== Algol at its faintest");
        // Published minima: Sky & Telescope's "This Week's Sky at a Glance" (skyandtelescope.org): "centered on 7:17 p.m.
        // EST" on Saturday 20 December 2025, "9:52 p.m. EDT" on Saturday 17 October 2026, "10:34 p.m. EST" on Friday
        // 6 November 2026, "7:23 p.m. EST" on Monday 9 November 2026. In UT: the next day 00:17, 01:52, 03:34, 00:23.
        long[] pub = {utc(2025, 12, 21, 0, 17), utc(2026, 10, 18, 1, 52), utc(2026, 11, 7, 3, 34), utc(2026, 11, 10, 0, 23)};
        double worst = 0;
        boolean next = true;
        StringBuilder w = new StringBuilder();
        for (long p : pub) {
            double m = Foils.algolHours(p) * 60;
            worst = Math.max(worst, Math.abs(m));
            long n = Foils.nextAlgolMinimum(p - 3 * 3600_000L);
            next &= Math.abs(n - p) <= 15 * 60_000L;
            w.append(String.format(Locale.US, "%s %+.1f min; ", when(p), m));
        }
        System.out.println("  " + w);
        check("each within 15 minutes of Sky & Telescope's", worst <= 15, String.format(Locale.US, "worst %.1f min", worst));
        check("the next minimum found from 3 hours before each", next, "");
        SkyHunt.Card alg = d.get("star:Algol");
        SkyWindow.Sky s = SkyWindow.sky(cat, pub[2], LAT, LON, true), s2 = SkyWindow.sky(cat, pub[2] + 90 * 60_000L, LAT, LON, true);
        Foils.Foil f = Foils.check(alg, s, s.utcMs), f2 = Foils.check(alg, s2, s2.utcMs);
        check("Algol's card: a foil at the minimum, not an hour and a half later", alg != null && s.find("Algol").altDeg > 0 && f != null
                && Foils.ALGOL.equals(f.code) && s2.find("Algol").altDeg > 0 && f2 == null, String.valueOf(f));
    }

    // ------------------------------------------------------------------------------------------------

    /** The sky at the place the Moon is overhead at {@code t}. */
    static SkyWindow.Sky underMoon(long t) {
        double jd = Astro.jdUtc(t);
        double[] m = Astro.moonOfDate(Astro.jdTt(jd));
        double ra = Math.atan2(m[1], m[0]), dec = Math.asin(Math.max(-1, Math.min(1, m[2])));
        double lon = (ra - Astro.gmst(jd)) / Astro.DEG;
        lon = ((lon % 360) + 540) % 360 - 180;
        return SkyWindow.sky(cat, t, dec / Astro.DEG, lon, true);
    }

    static Foils.Foil moonFoil(long t) {
        SkyWindow.Sky s = underMoon(t);
        return Foils.rare(s, t).get("moon");
    }

    static boolean is(Foils.Foil f, String code) {
        return f != null && code.equals(f.code);
    }

    static void moons(SkyHunt.Deck d) {
        System.out.println("== supermoons");
        // Published: every full Moon of 2027 with its distance from the Earth's centre (surf-life.blue's "Supermoon guide
        // 2027", times in JST, UT+9): only 22 January's (357,644 km) is under the 360,000 km timeanddate.com uses for a
        // supermoon ("less than 360,000 kilometers from the center of Earth"); timeanddate.com's next "Super Full Moon"
        // is 24 December 2026 (UTC).
        long[] pub = {utc(2027, 1, 22, 12, 17), utc(2027, 2, 20, 23, 23), utc(2027, 3, 22, 10, 43), utc(2027, 4, 20, 22, 27),
                utc(2027, 5, 20, 10, 58), utc(2027, 6, 19, 0, 44), utc(2027, 7, 18, 15, 44), utc(2027, 8, 17, 7, 28),
                utc(2027, 9, 15, 23, 3), utc(2027, 10, 15, 13, 46), utc(2027, 11, 14, 3, 25), utc(2027, 12, 13, 16, 8)};
        int[] km = {357644, 363306, 372527, 383430, 393902, 401952, 405979, 405080, 399353, 389938, 378766, 368141};
        double worstKm = 0;
        int right = 0, supers = 0;
        StringBuilder w = new StringBuilder();
        for (int i = 0; i < pub.length; i++) {
            double dist = Astro.moonOfDate(tt(pub[i]))[3];
            worstKm = Math.max(worstKm, Math.abs(dist - km[i]));
            boolean on = is(moonFoil(pub[i]), Foils.SUPERMOON);
            if (on) supers++;
            if (on == (km[i] < 360000)) right++;
            else w.append(when(pub[i])).append(on ? " on " : " off ").append(Math.round(dist)).append(" km; ");
        }
        check("each 2027 full Moon's distance within 500 km of the published", worstKm <= 500, String.format(Locale.US, "worst %.0f km", worstKm));
        check("a supermoon foil for every full Moon under 360,000 km and no other (one in 2027)", right == pub.length && supers == 1, w.toString());
        // 24 December 2026: the full Moon that day, by the app's own Moon
        long full = -1;
        double best = 0;
        for (long t = utc(2026, 12, 22, 0, 0); t < utc(2026, 12, 27, 0, 0); t += 600_000L) {
            double lit = Astro.moonIllumination(tt(t));
            if (lit > best) {
                best = lit;
                full = t;
            }
        }
        check("24 December 2026: full that day, a supermoon", when(full).startsWith("2026-12-24") && is(moonFoil(full), Foils.SUPERMOON),
                when(full) + String.format(Locale.US, ", %.0f km", Astro.moonOfDate(tt(full))[3]));
        Foils.Foil fp = Foils.rare(underMoon(pub[0]), pub[0]).get("phase:full");
        check("the Full Moon card a supermoon too, with the distance in its words", is(fp, Foils.SUPERMOON) && fp.words.contains("358,000 km"), String.valueOf(fp));

        System.out.println("== eclipses of the Moon");
        // Published (NASA's eclipse site, eclipse.gsfc.nasa.gov, "2026" and "2027" pages): 3 March 2026, total, partial
        // from 09:50 to 13:17 UT; 28 August 2026, partial, 02:34 to 05:52 UT, greatest 04:13; in 2027 only penumbral
        // ones (20 February 23:13, 18 July 16:03, 17 August 07:14 UT), the Moon never in the umbra.
        long[][] on = {{utc(2026, 3, 3, 10, 0), utc(2026, 3, 3, 11, 34), utc(2026, 3, 3, 13, 7)},
                {utc(2026, 8, 28, 2, 44), utc(2026, 8, 28, 4, 13), utc(2026, 8, 28, 5, 42)}};
        long[] off = {utc(2026, 3, 3, 9, 40), utc(2026, 3, 3, 13, 27), utc(2026, 8, 28, 2, 24), utc(2026, 8, 28, 6, 2),
                utc(2027, 2, 20, 23, 13), utc(2027, 7, 18, 16, 3), utc(2027, 8, 17, 7, 14)};
        int ok = 0, n = 0;
        StringBuilder bad = new StringBuilder();
        for (long[] e : on) {
            for (long t : e) {
                n++;
                if (is(moonFoil(t), Foils.ECLIPSE)) ok++;
                else bad.append("off at ").append(when(t)).append("; ");
            }
        }
        for (long t : off) {
            n++;
            if (!is(moonFoil(t), Foils.ECLIPSE)) ok++;
            else bad.append("on at ").append(when(t)).append("; ");
        }
        check("in the umbra from 10 minutes after the partial eclipse starts to 10 before it ends, not 10 minutes outside, never in a penumbral one",
                ok == n, ok + " of " + n + " " + bad);
        Foils.Foil fe = moonFoil(on[0][1]);
        check("an eclipse before a supermoon: the eclipse its reason", is(fe, Foils.ECLIPSE) && fe.words.startsWith("An eclipse"), String.valueOf(fe));

        System.out.println("== earthshine");
        // a thin evening Moon in January 2027 (a few days after the new Moon), after dusk in the eastern US
        long te = -1;
        for (long t = utc(2027, 1, 8, 22, 0); t < utc(2027, 1, 13, 4, 0) && te < 0; t += 1800_000L) {
            SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
            double lit = Astro.moonIllumination(tt(t));
            if (lit > 0.05 && lit < 0.13 && s.sunAltDeg < -9 && s.find("the Moon").altDeg > 5) te = t;
        }
        SkyWindow.Sky se = te < 0 ? null : SkyWindow.sky(cat, te, LAT, LON, true);
        Foils.Rare re = se == null ? null : Foils.rare(se, te);
        String ph = se == null ? "" : SkyHunt.moonPhase(se);
        check("a thin crescent after dusk: the Moon and its crescent card in earthshine", re != null && is(re.get("moon"), Foils.EARTHSHINE)
                && "phase:waxing-crescent".equals(ph) && is(re.get(ph), Foils.EARTHSHINE), te < 0 ? "no thin Moon found" : when(te));
        SkyWindow.Sky sh = SkyWindow.sky(cat, utc(2027, 1, 22, 5, 0), LAT, LON, true);
        check("the full Moon: no earthshine", !is(Foils.rare(sh, sh.utcMs).get("moon"), Foils.EARTHSHINE), "");
    }

    // ------------------------------------------------------------------------------------------------

    /** A space station's orbit like the ISS's (51.6° tilt, 15.5 times round a day), as the Sky Window has it. */
    static SatCatalog.Sat station(long epochMs) {
        String epoch = when(epochMs).substring(0, 10) + "T00:00:00.000000";
        String json = "[{\"OBJECT_NAME\":\"ISS (ZARYA)\",\"NORAD_CAT_ID\":25544,\"EPOCH\":\"" + epoch + "\",\"MEAN_MOTION\":15.50,"
                + "\"ECCENTRICITY\":0.0005,\"INCLINATION\":51.64,\"RA_OF_ASC_NODE\":120.0,\"ARG_OF_PERICENTER\":90.0,\"MEAN_ANOMALY\":270.0,"
                + "\"BSTAR\":0.0,\"MEAN_MOTION_DOT\":0.0,\"MEAN_MOTION_DDOT\":0.0}]";
        SatCatalog c = new SatCatalog();
        c.add(json, "stations", Astro.jdUtc(epochMs));
        return c.get(25544);
    }

    static void stations(SkyHunt.Deck d) {
        System.out.println("== a space station fading into the Earth's shadow");
        long epoch = utc(2027, 1, 10, 0, 0);
        SatCatalog.Sat iss = station(epoch);
        List<SatCatalog.Sat> sats = new java.util.ArrayList<SatCatalog.Sat>();
        if (iss != null) sats.add(iss);
        // the first time it flies into the shadow 20° or more up from the test place
        SatSky.Site site = new SatSky.Site(LAT * Astro.DEG, LON * Astro.DEG, 0.1);
        SatSky.Look a = new SatSky.Look();
        long in = -1;
        boolean was = false;
        for (long t = epoch; iss != null && t < epoch + 30 * 86400_000L && in < 0; t += 1000L) {
            boolean up = SatSky.look(iss.orbit, iss.stdMag, site.moment(Astro.jdUtc(t)), a) && a.altDeg > 20;
            boolean lit = up && a.sunlit;
            if (was && up && !a.sunlit) in = t;
            was = lit;
        }
        check("an ISS-like orbit flies into the shadow over the test place", in > 0, in > 0 ? when(in) : "none in 30 days");
        if (in < 0) return;
        SkyHunt.Card card = d.get("sat:25544");
        SkyWindow.Sky s = SkyWindow.sky(cat, in - 30_000L, LAT, LON, true);
        Foils.watchStations(sats, LAT, LON, 0.1, in - 30_000L);
        Foils.Foil f30 = Foils.check(card, s, in - 30_000L), fNow = Foils.now("sat:25544", in - 27_000L);
        Foils.watchStations(sats, LAT, LON, 0.1, in - 90_000L);
        Foils.Foil f90 = Foils.now("sat:25544", in - 90_000L);
        Foils.watchStations(sats, LAT, LON, 0.1, in + 10_000L);
        Foils.Foil fIn = Foils.now("sat:25544", in + 10_000L);
        Foils.watchStations(sats, LAT, LON, 0.1, in - 50_000L);
        Foils.Foil fStale = Foils.now("sat:25544", in - 40_000L);
        check("30 seconds before: a foil, fading; 90 before, in the shadow, or an old word: not", is(f30, Foils.FADING) && is(fNow, Foils.FADING)
                && f90 == null && fIn == null && fStale == null && f30.words.startsWith("The ISS fading into the Earth's shadow"), String.valueOf(f30));
        Foils.watchStations(null, LAT, LON, 0.1, in);
    }

    // ------------------------------------------------------------------------------------------------

    static void rules(SkyHunt.Deck d, SkyWindow.Sky s, long t) {
        System.out.println("== the rules");
        SkyHunt.Card jup = d.get("planet:Jupiter");
        SkyWindow.Item j = s.find("Jupiter");
        double[] toJ = Rot.transpose(s.toEnu);
        int bonus = Foils.bonus(jup);
        check("a foil's bonus: half the points, rounded up to 5 (25: +15, 20: +10, 40: +20, 60: +30)", bonus == 15 && Foils.bonus(d.get("moon")) == 10
                && Foils.bonus(d.get("planet:Uranus")) == 20 && Foils.bonus(d.get("planet:Mercury")) == 30, jup.points + " points: +" + bonus);
        Foils.watch(s);
        // a new card in a rare sky
        SkyHunt h = new SkyHunt();
        SkyHunt.Aim a = h.aim(d, s, null, j.enu, HuntTest.j2000(toJ, j.enu));
        check("pointed at Jupiter at opposition: new, and a foil worth half again", a != null && a.card == jup && a.fresh && is(a.foil, Foils.OPPOSITION)
                && h.worth(d, a, false) == jup.points + bonus && "✦ Foil! ".equals(Foils.ring(a)), a == null ? "nothing" : h.worth(d, a, false) + " points");
        SkyHunt.Outcome o = h.caught(d, jup, t, false, ET, null);
        SkyHunt.Caught k = h.caught.get(jup.id);
        check("caught: a foil, its points and half again, the reason kept", o.points == jup.points + bonus && is(o.foil, Foils.OPPOSITION)
                && Foils.OPPOSITION.equals(k.foil) && k.foilMs == t && k.points == jup.points + bonus
                && o.lines().contains("✦ Foil! Jupiter at opposition: the closest and brightest it gets this year"), o.lines().toString());
        SkyHunt.Outcome o2 = h.caught(d, jup, t + 30_000L, false, ET, null);
        SkyHunt.Aim a2 = h.aim(d, s, null, j.enu, HuntTest.j2000(toJ, j.enu));
        check("again: no more points, no other foil, not offered again", o2.points == 0 && o2.foil == null && h.caught.get(jup.id).points == jup.points + bonus
                && (a2 == null || a2.card != jup), o2.lines().toString());
        // a card caught before turns foil when caught again in the rare sky
        SkyHunt b = new SkyHunt();
        b.caught(d, jup, t - 30 * 86400_000L, false, ET, null);
        boolean plain = !Foils.isFoil(b.caught.get(jup.id));
        SkyHunt.Aim ab = b.aim(d, s, null, j.enu, HuntTest.j2000(toJ, j.enu));
        int wb = b.worth(d, ab, false);
        SkyHunt.Outcome ob = b.caught(d, jup, t, false, ET, null);
        check("caught a month before (no foil then): offered again, and a foil now, for half its points, with the shimmer", plain && ab != null
                && ab.card == jup && !ab.fresh && is(ab.foil, Foils.OPPOSITION) && wb == bonus && ob.points == bonus && Foils.isFoil(b.caught.get(jup.id))
                && Chimes.forCatch(ob) == Chimes.FOIL, ab == null ? "nothing" : String.format(Locale.US, "worth %d, got %d, sound %d: %s", wb, ob.points,
                Chimes.forCatch(ob), ob.lines()));
        // the sky the window placed two minutes ago and more: nothing
        check("a sky from more than two minutes ago: no foil", Foils.now(jup.id, t + 5 * 60_000L) == null && Foils.now(jup.id, t + 60_000L) != null, "");
        // Family Hunt: both saw it, both get the foil
        SkyHunt sam = new SkyHunt(), dad = new SkyHunt();
        sam.caught(d, jup, t, false, ET, null);
        SkyHunt.Outcome od = Family.bothSaw(d, sam, dad, jup, null, false, t, ET);
        check("\"Both saw it\": the other hunter's album gets the foil too, by its own points", Foils.isFoil(dad.caught.get(jup.id))
                && od.points == jup.points + bonus && is(od.foil, Foils.OPPOSITION), od.lines().toString());
        // the set header and the card's words
        check("the set header counts foils", " · ✦ 1".equals(Foils.setWords(h, d, SkyHunt.Set.SOLAR)) && "".equals(Foils.setWords(h, d, SkyHunt.Set.STARS))
                && Foils.count(h) == 1 && Foils.kinds(h) == 1, Foils.setWords(h, d, SkyHunt.Set.SOLAR));
        String cw = Foils.cardWords(jup, k);
        check("the card's words: its gem and its foil", cw.startsWith("◆ Uncommon card") && cw.contains("✦ Foil: Jupiter at opposition"), cw.replace('\n', '/'));

        // badges: Shiny Hunter at 5 foils, Rare Sky at 4 kinds
        SkyHunt g = new SkyHunt();
        String[][] earlier = {{"moon", Foils.SUPERMOON}, {"star:Algol", Foils.ALGOL}, {"shower:GEM", Foils.PEAK}, {"star:Regulus", Foils.MEETUP}};
        for (String[] e : earlier) {
            SkyHunt.Caught c = new SkyHunt.Caught();
            c.id = e[0];
            c.firstMs = c.lastMs = c.foilMs = t - 86400_000L;
            c.times = 1;
            c.points = 30;
            c.foil = e[1];
            g.caught.put(c.id, c);
        }
        SkyHunt.Outcome og = g.caught(d, jup, t, false, ET, null);
        boolean shiny = false, kinds = false;
        for (SkyHunt.Badge x : og.badges) {
            shiny |= Foils.BADGE_SHINY.equals(x.id);
            kinds |= Foils.BADGE_KINDS.equals(x.id);
        }
        check("the fifth foil, the fifth kind: Shiny Hunter and Rare Sky", shiny && kinds && !g.badges.containsKey(Foils.BADGE_ECLIPSE)
                && Chimes.forCatch(og) == Chimes.BADGE, og.lines().toString());
        // Eclipse Chaser: the Moon caught in the Earth's shadow (28 August 2026), even with the Moon a foil already
        long te = utc(2026, 8, 28, 4, 13);
        SkyWindow.Sky se = underMoon(te);
        Foils.watch(se);
        SkyWindow.Item m = se.find("the Moon");
        double[] toJe = Rot.transpose(se.toEnu);
        String phase = SkyHunt.moonPhase(se);
        SkyHunt e1 = new SkyHunt();
        SkyHunt.Aim ae = e1.aim(d, se, null, m.enu, HuntTest.j2000(toJe, m.enu));
        SkyHunt.Outcome oe = ae == null ? null : e1.caught(d, ae.card, te, false, ET, ae.phase);
        boolean chaser = false;
        if (oe != null) for (SkyHunt.Badge x : oe.badges) chaser |= Foils.BADGE_ECLIPSE.equals(x.id);
        check("the Moon in an eclipse: a foil, and Eclipse Chaser", ae != null && "moon".equals(ae.card.id) && is(ae.foil, Foils.ECLIPSE)
                && chaser && Foils.ECLIPSE.equals(e1.caught.get("moon").foil) && "phase:full".equals(phase)
                && Foils.ECLIPSE.equals(e1.caught.get("phase:full").foil), oe == null ? "nothing" : oe.lines().toString());
        SkyHunt e2 = new SkyHunt();
        for (String id : new String[]{"moon", "phase:full"}) {
            SkyHunt.Caught c = new SkyHunt.Caught();
            c.id = id;
            c.firstMs = c.lastMs = c.foilMs = t - 200 * 86400_000L;
            c.times = 1;
            c.points = 30;
            c.foil = Foils.SUPERMOON;
            e2.caught.put(id, c);
        }
        SkyHunt.Aim ae2 = e2.aim(d, se, null, m.enu, HuntTest.j2000(toJe, m.enu));
        SkyHunt.Outcome oe2 = ae2 == null ? null : e2.caught(d, ae2.card, te, false, ET, ae2.phase);
        check("the Moon a supermoon foil already: offered for the badge, no points, the first reason kept", ae2 != null && ae2.foil != null && ae2.foil.chase
                && "✦ Eclipse! ".equals(Foils.ring(ae2)) && e2.worth(d, ae2, false) == 0 && oe2.points == 0 && e2.badges.containsKey(Foils.BADGE_ECLIPSE)
                && Foils.SUPERMOON.equals(e2.caught.get("moon").foil), oe2 == null ? "nothing" : oe2.lines().toString());
        SkyHunt.Aim ae3 = e2.aim(d, se, null, m.enu, HuntTest.j2000(toJe, m.enu));
        check("with the badge: not offered again", ae3 == null || !"moon".equals(ae3.card.id), "");
        Foils.watch(null);
        check("no sky worked out: no foil", Foils.now("moon", te) == null, "");

        System.out.println("== kept");
        String json = h.toJson();
        SkyHunt back = SkyHunt.fromJson(json);
        SkyHunt.Caught kb = back.caught.get(jup.id);
        check("a foil kept and read back the same", back.toJson().equals(json) && kb != null && Foils.OPPOSITION.equals(kb.foil) && kb.foilMs == t
                && json.contains("\"foil\":\"opposition\""), json.length() + " characters");
        // an album from before foils: no "foil" in it
        String old = json.replaceAll(",\"foil\":\"[a-z]*\",\"foilAt\":[0-9]*", "");
        SkyHunt ob2 = SkyHunt.fromJson(old);
        check("an older album: read, no foils, and written without them", !old.contains("foil") && ob2.caught.size() == h.caught.size()
                && Foils.count(ob2) == 0 && !ob2.toJson().contains("foil"), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void year(SkyHunt.Deck d) {
        System.out.println("== a year of evenings (2027, 39° N 77° W, a moment between 7 and 10 PM each night)");
        Random rnd = new Random(2027);
        SatCatalog.Sat iss = station(utc(2027, 1, 1, 0, 0));
        List<SatCatalog.Sat> sats = new java.util.ArrayList<SatCatalog.Sat>();
        sats.add(iss);
        Map<String, Integer> kindNights = new LinkedHashMap<String, Integer>();
        Map<String, Integer> cardNights = new LinkedHashMap<String, Integer>();
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, Calendar.JANUARY, 1, 19, 0, 0);
        int nights = 0;
        long t0 = System.nanoTime();
        for (; c.get(Calendar.YEAR) == 2027; c.add(Calendar.DAY_OF_MONTH, 1)) {
            long t = c.getTimeInMillis() + (long) (rnd.nextDouble() * 3 * 3600_000L);
            nights++;
            SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
            Foils.Rare r = Foils.rare(s, t);
            HashSet<String> kinds = new HashSet<String>();
            for (String id : r.ids()) {
                Foils.Foil f = r.get(id);
                kinds.add(f.code);
                add(cardNights, f.code + " " + id);
            }
            Foils.watchStations(sats, LAT, LON, 0.1, t);
            Foils.Foil fs = Foils.now("sat:25544", t);
            if (fs != null) {
                kinds.add(fs.code);
                add(cardNights, fs.code + " sat:25544");
            }
            for (String k : kinds) add(kindNights, k);
        }
        Foils.watchStations(null, LAT, LON, 0.1, 0);
        System.out.println(String.format(Locale.US, "  %d nights in %.0f s", nights, (System.nanoTime() - t0) / 1e9));
        double worst = 0;
        String worstWhat = "";
        StringBuilder w = new StringBuilder();
        for (String kind : Foils.KINDS) {
            int any = kindNights.containsKey(kind) ? kindNights.get(kind) : 0;
            int most = 0;
            String which = "";
            for (Map.Entry<String, Integer> e : cardNights.entrySet()) {
                if (e.getKey().startsWith(kind + " ") && e.getValue() > most) {
                    most = e.getValue();
                    which = e.getKey().substring(kind.length() + 1);
                }
            }
            double share = most / (double) nights;
            if (share > worst) {
                worst = share;
                worstWhat = kind + " " + which;
            }
            w.append(String.format(Locale.US, "  %-11s any card %4.1f%% of nights; one card at most %4.1f%%%s%n", kind, 100.0 * any / nights, 100 * share,
                    which.isEmpty() ? "" : " (" + which + ")"));
        }
        System.out.print(w);
        check("each kind of rare sky on for any one card under 10% of the year's evenings", worst < 0.10,
                String.format(Locale.US, "the most: %s, %.1f%%", worstWhat, 100 * worst));
        // all the cards together: the planets' oppositions add up (five planets, a couple of weeks each), the rest stay rare
        int most = 0;
        String mostKind = "";
        for (Map.Entry<String, Integer> e : kindNights.entrySet()) {
            if (e.getValue() > most) {
                most = e.getValue();
                mostKind = e.getKey();
            }
        }
        check("any card at all: under a quarter of the evenings for every kind", most < 0.25 * nights,
                String.format(Locale.US, "the most: %s, %.1f%%", mostKind, 100.0 * most / nights));
    }

    static void add(Map<String, Integer> m, String k) {
        Integer v = m.get(k);
        m.put(k, v == null ? 1 : v + 1);
    }
}
