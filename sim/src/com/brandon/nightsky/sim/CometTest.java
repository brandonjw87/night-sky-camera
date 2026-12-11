package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Comet Encke (3.12), off the phone. Kepler's equation for Encke's long ellipse; Encke's 2027 path from the app's own
 * comets.json against numbers worked out independently for the research note (its height and direction at nautical dusk
 * from 40 N 75 W on three evenings, its distances on 24 January), the BAA's "8 degrees from M2 on 29 January", the
 * closest approach (about 3 February, 0.63 AU, hemel.waarnemen.com's table) and the BAA-based magnitudes; a nearly
 * parabolic orbit through the ellipse's (and a nearly straight hyperbola's) code and the parabola's code; the tail
 * pointing away from the Sun; the Sky Window's item and Find's list; the Tonight card's line on the robot's evening, the
 * Moon's evenings, and nothing once it's gone; and the evenings-ahead list.
 */
public final class CometTest {
    static int failed;
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static final double ARCSEC = Math.PI / 180 / 3600;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        String cat = System.getenv("SIM_CATALOG");
        File assets = cat != null ? new File(cat).getParentFile() : new File("app/src/main/assets");
        List<Comets.Comet> all = Comets.parse(new String(Files.readAllBytes(new File(assets, "comets.json").toPath()), "UTF-8"));
        check("comets.json reads: Encke", all.size() == 1 && all.get(0).id.equals("encke"), all.size() + " comet(s)");
        Comets.install(all);
        Comets.Comet encke = Comets.find("Comet Encke");
        check("found by its name and its id", encke != null && Comets.find("encke") == encke, "");
        kepler();
        research(encke);
        m2(encke);
        closest(encke);
        nearParabolic();
        magnitudes(encke);
        tail(encke);
        window(SimRunner.loadCatalog());
        tonight();
        ahead();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** Kepler's equation for e = 0.84711: M to E and back, over a whole orbit. */
    static void kepler() {
        System.out.println("Kepler's equation, e = 0.84711");
        double e = 0.84711, worst = 0;
        int n = 200000;
        for (int k = 0; k < n; k++) {
            double M = 2 * Math.PI * k / n;
            double E = Comets.keplerE(M, e);
            worst = Math.max(worst, Math.abs(E - e * Math.sin(E) - M));
        }
        check("M -> E -> M over [0, 2 pi) within 1e-12", worst <= 1e-12, String.format(Locale.US, "worst %.1e over %d", worst, n));
    }

    static long utc(int mo, int d, int h, int mi) {
        return MoonshotTest.utc(2027, mo, d, h, mi);
    }

    /** The research note's independent numbers: nautical dusk from 40 N 75 W. */
    static void research(Comets.Comet c) {
        System.out.println("Encke at nautical dusk from 40 N 75 W (research: alt/az each +-1 deg)");
        int[][] when = {{1, 16, 23, 3}, {1, 24, 23, 11}, {1, 29, 23, 16}};
        double[][] want = {{31, 242}, {19, 250}, {9, 255}};
        for (int i = 0; i < when.length; i++) {
            long t = utc(when[i][0], when[i][1], when[i][2], when[i][3]);
            double[] aa = Comets.altAz(c, t, LAT, LON);
            double sunAlt = Astro.altitude(Astro.sunEnu(t, LAT * Astro.DEG, LON * Astro.DEG)) / Astro.DEG;
            check(String.format(Locale.US, "%d Jan %02d:%02d UT: %.0f deg up, az %.0f", when[i][1], when[i][2], when[i][3], want[i][0], want[i][1]),
                    Math.abs(aa[0] - want[i][0]) <= 1 && Math.abs(aa[1] - want[i][1]) <= 1,
                    String.format(Locale.US, "%.2f up, az %.2f; the Sun %.1f", aa[0], aa[1], sunAlt));
        }
        Comets.Seen s = Comets.seen(c, Astro.jdTt(Astro.jdUtc(utc(1, 24, 23, 11))));
        check("24 Jan: 0.54 AU from the Sun, 0.69 AU from us", Math.abs(s.sunAu - 0.54) <= 0.006 && Math.abs(s.distAu - 0.69) <= 0.006,
                String.format(Locale.US, "r %.3f, delta %.3f", s.sunAu, s.distAu));
        double[] aa = Comets.altAz(c, utc(1, 27, 23, 15), LAT, LON);
        check("27 Jan dusk (the robot's evening): about 14 deg up in the west-south-west", Math.abs(aa[0] - 14) <= 1
                && Comets.compass16(aa[1]).equals("west-south-west"), String.format(Locale.US, "%.1f up, az %.1f", aa[0], aa[1]));
    }

    /** The BAA: "passes 8 degrees from the globular M2 on 29 January" (the research's 8.2: at 0h UT, both J2000). */
    static void m2(Comets.Comet c) {
        double[] m2 = Astro.vec((21 + 33 / 60.0 + 27 / 3600.0) * 15 * Astro.DEG, -(49 / 60.0) * Astro.DEG);
        double sep = Astro.sep(Comets.seen(c, Astro.jdTt(Astro.jdUtc(utc(1, 29, 0, 0)))).dir, m2) / Astro.DEG;
        double dusk = Astro.sep(Comets.seen(c, Astro.jdTt(Astro.jdUtc(utc(1, 29, 23, 16)))).dir, m2) / Astro.DEG;
        check("29 Jan 0h UT: 8.2 deg from M2 (+-0.3)", Math.abs(sep - 8.2) <= 0.3, String.format(Locale.US, "%.2f deg; %.2f at dusk that evening", sep, dusk));
    }

    static void closest(Comets.Comet c) {
        double jd0 = Astro.jdUtc(utc(1, 10, 0, 0)), jd1 = Astro.jdUtc(utc(2, 28, 0, 0));
        double[] cl = Comets.closest(c, jd0, jd1);
        double day = cl[0] - Astro.jdUtc(utc(2, 3, 0, 0));
        check("closest about 3 Feb (+-1 day), 0.62-0.63 AU", Math.abs(day) <= 1 && cl[1] >= 0.6195 && cl[1] <= 0.6305,
                String.format(Locale.US, "3 Feb %+.2f days, %.4f AU", day, cl[1]));
    }

    /** A surprise comet: nearly parabolic orbits through the ellipse's (hyperbola's) code and the parabola's must agree. */
    static void nearParabolic() {
        System.out.println("Nearly parabolic orbits: within 1 arcsecond");
        for (double e : new double[]{0.9999, 1.0001}) {
            double worst = 0;
            int nulls = 0;
            for (double q : new double[]{0.3, 1.0, 2.5}) {
                for (double dt = -400; dt <= 400; dt += 2.5) {
                    double[] a = e < 1 ? Comets.elliptic(q, e, dt) : Comets.hyperbolic(q, e, dt);
                    double[] b = Comets.nearParabolic(q, e, dt);
                    if (b == null) {
                        nulls++;
                        continue;
                    }
                    double dv = Math.abs(a[0] - b[0]), dr = Math.abs(a[1] - b[1]) / a[1];
                    worst = Math.max(worst, Math.max(dv, dr));
                }
            }
            check(String.format(Locale.US, "e = %.4f: %s and parabolic code agree within 1\"", e, e < 1 ? "elliptic" : "hyperbolic"),
                    nulls == 0 && worst <= ARCSEC, String.format(Locale.US, "worst %.4f\", %d unsolved", worst / ARCSEC, nulls));
        }
        double[] p34 = Comets.parabolic(0.921326, 138.4783), l34 = Comets.nearParabolic(0.921326, 1.0, 138.4783);
        check("a parabola: Meeus's example 34.a (v 102.74426 deg, r 2.364192 AU)", Math.abs(p34[0] / Astro.DEG - 102.74426) < 1e-5
                && Math.abs(p34[1] - 2.364192) < 1e-6 && Math.abs(l34[0] - p34[0]) <= ARCSEC, String.format(Locale.US, "%.5f deg, %.6f AU",
                p34[0] / Astro.DEG, p34[1]));
        double worst = 0;
        for (double dt = -400; dt <= 400; dt += 2.5) {
            double[] a = Comets.parabolic(1.0, dt), b = Comets.nearParabolic(1.0, 1 - 1e-9, dt);
            worst = Math.max(worst, b == null ? 1 : Math.abs(a[0] - b[0]));
        }
        check("a true parabola (Barker) and e = 1 - 1e-9 (Landgraf) agree within 1\"", worst <= ARCSEC,
                String.format(Locale.US, "worst %.4f\"", worst / ARCSEC));
        // a comet in comets.json with e = 0.9999 is drawn through the parabolic code
        Comets.Comet s = new Comets.Comet();
        s.id = "surprise";
        s.name = "Comet Surprise";
        s.q = 0.8;
        s.e = 0.9999;
        s.tJd = 2461446.7;
        s.iDeg = 120;
        s.nodeDeg = 40;
        s.periDeg = 70;
        s.h = 6;
        s.k = 10;
        double[] p = Comets.onOrbit(s, s.tJd + 30), w = Comets.elliptic(s.q, s.e, 30);
        check("a surprise comet's orbit is solved", Math.abs(p[0] - w[0]) <= ARCSEC && Math.abs(p[1] - w[1]) / w[1] <= ARCSEC,
                String.format(Locale.US, "v %.4f deg, r %.4f AU", p[0] / Astro.DEG, p[1]));
    }

    /** The BAA-based predictions (hemel.waarnemen.com): the fitted law within half a magnitude. */
    static void magnitudes(Comets.Comet c) {
        int[][] days = {{1, 16}, {1, 25}, {1, 29}, {2, 1}};
        double[] want = {7.9, 6.4, 5.4, 4.2};
        StringBuilder sb = new StringBuilder();
        boolean ok = true;
        for (int i = 0; i < days.length; i++) {
            double m = Comets.seen(c, Astro.jdTt(Astro.jdUtc(utc(days[i][0], days[i][1], 0, 0)))).mag;
            sb.append(String.format(Locale.US, "%s%.1f (%.1f)", i == 0 ? "" : ", ", m, want[i]));
            ok &= Math.abs(m - want[i]) <= 0.5;
        }
        check("magnitudes 16 Jan, 25 Jan, 29 Jan, 1 Feb within 0.5 of the BAA's", ok, sb.toString());
    }

    /** The tail: straight away from the Sun, 1-3 degrees drawn. */
    static void tail(Comets.Comet c) {
        boolean away = true, len = true;
        for (int d = 10; d <= 31; d++) {
            long t = utc(1, d, 23, 15);
            double jd = Astro.jdTt(Astro.jdUtc(t));
            Comets.Seen s = Comets.seen(c, jd);
            double[] sun = sunDir(t);
            away &= Astro.sep(s.tailDir, sun) > Astro.sep(s.dir, sun) + 0.1 * Astro.DEG;
            len &= s.tailDeg >= 1 && s.tailDeg <= 3;
        }
        check("the tail points away from the Sun every evening, 1-3 deg long", away && len, "");
    }

    static double[] sunDir(long t) {
        double[] e = Astro.sunEnu(t, 0, 0), out = new double[3];
        // back from east-north-up at 0 N 0 E to J2000 (the transposed turn)
        Rot.apply(Rot.transpose(Astro.j2000ToEnu(Astro.jdUtc(t), 0, 0)), e[0], e[1], e[2], out);
        return out;
    }

    /** The Sky Window: the comet is drawn, listed in Find with its card's words, and not after its dates. */
    static void window(BrightStars stars) {
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        long t = utc(1, 27, 23, 15); // 27 Jan 2027, 6:15 PM EST
        SkyWindow.Sky sky = SkyWindow.sky(cat, t, LAT, LON, true);
        SkyWindow.Item it = sky.find("Comet Encke");
        check("27 Jan: the window draws Comet Encke as a comet", it != null && it.kind == SkyWindow.Kind.COMET, "");
        if (it == null) return;
        check("Find lists it", SkyWindow.targets(sky).contains(it), "");
        check("its card: magnitude and west-south-west", it.about.contains("magnitude") && it.where().contains("west-south-west"),
                it.about + " / " + it.where());
        check("its story", it.story.contains("3.3 years") && it.story.contains("Taurid") && it.story.contains("away from the Sun"), it.story);
        check("the 5x frame offered", "comet".equals(it.shoot), it.shoot);
        double[] aa = Comets.altAz(Comets.find("encke"), t, LAT, LON);
        check("placed where Comets puts it", Math.abs(it.altDeg - aa[0]) < 0.01 && Math.abs(it.azDeg - aa[1]) < 0.01,
                String.format(Locale.US, "%.2f/%.2f", it.altDeg, it.azDeg));
        // Sky Hunt: two cards, the seen one caught by aiming at it
        SkyHunt.Deck d = SkyHunt.deck(sky, stars);
        List<SkyHunt.Card> cs = d.of(SkyHunt.Set.COMETS);
        check("Sky Hunt: Comet Encke seen (100) and photographed (200)", cs.size() == 2 && d.get("comet:encke") != null
                && d.get("comet:encke").points == 100 && d.get("comet:encke:photo") != null && d.get("comet:encke:photo").points == 200, cs.size() + " cards");
        SkyHunt.Aim aim = new SkyHunt().aim(d, sky, null, it.enu, it.dir);
        check("aimed at it in the window: caught as Comet Encke", aim != null && aim.card.id.equals("comet:encke") && aim.fresh,
                aim == null ? "nothing" : aim.card.id);
        SkyWindow.Sky gone = SkyWindow.sky(cat, utc(2, 5, 23, 20), LAT, LON, true);
        check("5 Feb: not drawn, not in Find", gone.find("Comet Encke") == null, "");
        SkyWindow.Sky early = SkyWindow.sky(cat, utc(1, 9, 23, 0), LAT, LON, true);
        check("9 Jan: not drawn yet", early.find("Comet Encke") == null, "");
    }

    /** The Tonight card's line, evening by evening; the Moon's evenings; the robot's evening; gone after 1 February. */
    static void tonight() {
        System.out.println("Evenings from 40 N 75 W (Eastern time)");
        boolean moonOk = true;
        StringBuilder moonDays = new StringBuilder();
        for (int d = 10; d <= 33; d++) {
            int mo = d > 31 ? 2 : 1, day = d > 31 ? d - 31 : d;
            long t = utc(mo, day, 23, 30); // 6:30 PM EST
            Comets.Night n = Comets.tonight(Comets.find("encke"), t, LAT, LON, ET);
            MoonGeo.View mv = MoonGeo.view(n.atMs == 0 ? t : n.atMs, LAT, LON);
            System.out.println(String.format(Locale.US, "    %s %s %5.1f up az %5.1f mag %4.1f  Moon %3.0f%% lit %s %s", n.evening,
                    n.atMs == 0 ? "--:--" : clock(n.atMs), n.altDeg, n.azDeg, n.mag, mv.illum * 100, n.worth ? "WORTH" : "     ", n.line));
            if (n.worth && n.moonHides) moonDays.append(moonDays.length() == 0 ? "" : " ").append(day);
            // a Moon over half lit is up while the comet is: 16-23 Jan. On 24-26 Jan (inside the research's rough "18-26")
            // the Moon rises after the comet has sunk under 8 degrees (ephem: 8:09, 9:21 and 10:31 PM EST)
            boolean hidden = mo == 1 && day >= 16 && day <= 23;
            if (n.worth && n.moonHides != hidden) moonOk = false;
        }
        check("the Moon's light hides it 16-23 Jan (the research's 18-23 Jan of 18-26), not 24-29 Jan", moonOk, "hidden: " + moonDays);
        Comets.Night r = Comets.tonight(Comets.find("encke"), utc(1, 27, 23, 15), LAT, LON, ET);
        check("27 Jan 6:15 PM: the Tonight line", r.worth && r.line.startsWith("Comet Encke tonight: ") && r.line.contains("west-south-west")
                && r.line.contains("binoculars") && r.line.contains("Gone by 1 February.") && !r.line.contains("Moon"), r.line);
        Comets.Night m = Comets.tonight(Comets.find("encke"), utc(1, 21, 23, 15), LAT, LON, ET);
        check("21 Jan: the Moon's light hides it, out of the way again on Sunday 24 January", m.worth
                && m.line.contains("the Moon's light hides it tonight") && m.line.contains("Sunday 24 January"), m.line);
        List<Comets.Night> none = Comets.tonight(utc(2, 5, 23, 20), LAT, LON, ET);
        check("5 Feb: no comet line", none.isEmpty(), none.isEmpty() ? "" : none.get(0).line);
        List<Comets.Night> after = Comets.tonight(utc(2, 1, 4, 0), LAT, LON, ET); // 11 PM on 31 Jan, Eastern
        check("31 Jan, late: too low by then (2-6 deg at dusk)", after.isEmpty(), after.isEmpty() ? "" : after.get(0).line);
    }

    static String clock(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("h:mm a", Locale.US);
        f.setTimeZone(ET);
        return f.format(new java.util.Date(ms));
    }

    /** The evenings ahead (for "Coming up"): from mid-January to the 29th, best with the Moon out of the way. */
    static void ahead() {
        List<Comets.Window> ws = Comets.windows(LAT, LON, ET, utc(1, 1, 17, 0), utc(3, 1, 17, 0));
        check("one comet coming up in January", ws.size() == 1, ws.size() + "");
        if (ws.isEmpty()) return;
        Comets.Window w = ws.get(0);
        System.out.println("    " + w.line);
        check("its evenings: from about 16 Jan to 29 Jan", w.first.compareTo("2027-01-14") >= 0 && w.first.compareTo("2027-01-17") <= 0
                && w.last.equals("2027-01-29"), w.first + " to " + w.last);
        check("its best evening: without the Moon, 26-29 Jan", w.best != null && !w.best.moonHides
                && w.best.evening.compareTo("2027-01-26") >= 0 && w.best.evening.compareTo("2027-01-29") <= 0, w.best == null ? "" : w.best.evening);
    }
}
