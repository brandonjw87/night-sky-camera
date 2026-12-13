package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CameraModel;
import com.brandon.nightsky.processing.ColorMath;
import com.brandon.nightsky.processing.CometPhoto;
import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.RgbImage;
import com.brandon.nightsky.processing.StarList;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SessionStore;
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
        BrightStars stars = SimRunner.loadCatalog();
        window(stars);
        tonight();
        ahead();
        photo();
        File out = new File(args.length > 0 ? args[0] : "comet-out");
        pipeline(stars, out);
        propped(stars, out);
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

    /**
     * A comet in a stacked photo (CometPhoto): a sky with noise, 40 stars 2.6 pixels wide and a comet's head 7 pixels wide
     * with a faint tail, 50 pixels to a degree; predicted 4 pixels off. Found, as wide as drawn; then a star where it should
     * be (sharp: not a comet), an empty sky, and the comet 0.5 degrees from where it should be: none of them found.
     */
    static void photo() {
        System.out.println("A comet in a photo");
        double cx = 300, cy = 200;
        StarList stars = new StarList(64);
        RgbImage img = sky(stars, new java.util.Random(7), cx, cy, true, false);
        CometPhoto.Result r = CometPhoto.measureAt(img, cx + 3, cy - 3, 50, stars);
        check("found: a fuzzy blob where it should be", r.found && r.offDeg <= 0.2, String.format(Locale.US,
                "%.3f deg off, %.1f px wide, stars %.1f px, %.0f sigma; %s", r.offDeg, r.fwhmPx, r.starFwhmPx, r.snr, r.why));
        check("  its width as drawn (7 px +-1.5), the stars' (2.6 +-0.6)", Math.abs(r.fwhmPx - 7) <= 1.5 && Math.abs(r.starFwhmPx - 2.6) <= 0.6,
                String.format(Locale.US, "%.2f, %.2f", r.fwhmPx, r.starFwhmPx));
        check("  where it is (within a pixel of the head)", Math.hypot(r.x - cx, r.y - cy) <= 1, String.format(Locale.US, "%.2f, %.2f", r.x, r.y));
        CometPhoto.Result back = CometPhoto.Result.fromJson(withName(r).toJson());
        check("  kept as JSON and read back", back != null && back.found && Math.abs(back.fwhmPx - r.fwhmPx) < 1e-3 && back.comet.equals("Comet Encke"), "");
        StarList s2 = new StarList(64);
        RgbImage star = sky(s2, new java.util.Random(7), cx, cy, false, true);
        CometPhoto.Result rs = CometPhoto.measureAt(star, cx + 3, cy - 3, 50, s2);
        check("a star where it should be: sharp, not the comet", !rs.found && rs.snr >= 5 && rs.fwhmPx < 1.5 * rs.starFwhmPx,
                String.format(Locale.US, "%.1f px wide, stars %.1f: %s", rs.fwhmPx, rs.starFwhmPx, rs.why));
        StarList s3 = new StarList(64);
        RgbImage none = sky(s3, new java.util.Random(7), cx, cy, false, false);
        CometPhoto.Result rn = CometPhoto.measureAt(none, cx + 3, cy - 3, 50, s3);
        check("an empty sky there: not found", !rn.found, String.format(Locale.US, "%.1f sigma: %s", rn.snr, rn.why));
        CometPhoto.Result rf = CometPhoto.measureAt(img, cx + 25, cy, 50, stars);
        check("the comet 0.5 deg from where it should be: not found", !rf.found, String.format(Locale.US, "%.2f deg: %s", rf.offDeg, rf.why));
    }

    /**
     * The photo's own path: a simulated session of the real sky (12 frames at a third of the size, the phone face up)
     * developed with the Comet preset's aim, that aim 60 degrees from where the camera really pointed (so the search round
     * it fails, and the whole sky's finds it); then the solution's pixels against the photo's: a bright star
     * measured where the solution puts it (sharp, on the spot), and a comet's head drawn into the photo at a direction
     * found there.
     */
    static void pipeline(BrightStars cat, File dir) throws Exception {
        System.out.println("A Comet preset session's photo, developed");
        int scale = 3, W = 4080 / scale, H = 3072 / scale;
        CameraModel truth = CameraModel.nominal(W, H, 2875.0 / scale);
        truth.cx = W / 2.0 + 14.0 / scale;
        truth.cy = H / 2.0 - 9.0 / scale;
        truth.k1 = -0.045;
        truth.k2 = 0.018;
        truth.source = "truth";
        SkySim sim = MergeTest.night(W, H, truth, cat, SimRunner.DEFAULT_TIME_MS, SimRunner.DEFAULT_LON, scale);
        SensorSpec spec = sim.spec(true);
        ColorMath.compute(spec, ColorMath.DEFAULT_CCT);
        File root = new File(dir, "sessions");
        //noinspection ResultOfMethodCallIgnored
        root.mkdirs();
        SessionStore store = MergeTest.capture(sim, spec, root, 12, 7);
        com.brandon.nightsky.processing.PostProcessor pp = new com.brandon.nightsky.processing.PostProcessor(store, spec);
        pp.sky = MergeTest.sky(sim, cat, SimRunner.DEFAULT_TIME_MS, SimRunner.DEFAULT_LON);
        // the zenith then, and an aim 60 degrees from it
        double jd = Astro.jdUtc(SimRunner.DEFAULT_TIME_MS);
        double[] zen = new double[3];
        Rot.apply(Rot.transpose(Astro.j2000ToEnu(jd, sim.latitudeDeg * Astro.DEG, SimRunner.DEFAULT_LON * Astro.DEG)), 0, 0, 1, zen);
        pp.aimAxis = CometPhoto.nudgeFor(zen, 60);
        com.brandon.nightsky.processing.PostProcessor.Output o = pp.run(false, PhotoVideoTest.QUIET);
        for (String d : o.decisions) if (d.startsWith("sky")) System.out.println("    " + d);
        check("aimed 60 deg off (it lay face up after all): the photo still solved", o.solution != null, o.summary);
        if (o.solution == null) return;
        double[] axis = o.solution.direction(o.solution.model.cx, o.solution.model.cy);
        // the truth: the simulated camera's own pointing (its middle) for the reference frame
        double[] R = sim.cameraToJ2000(o.referenceUnit), tb = new double[3], tw = new double[3];
        truth.unproject(truth.cx, truth.cy, tb);
        double tn = Math.sqrt(tb[0] * tb[0] + tb[1] * tb[1] + tb[2] * tb[2]);
        Rot.apply(R, tb[0] / tn, tb[1] / tn, tb[2] / tn, tw);
        double[] tp = o.solution.pixel(tw);
        double off = Astro.sep(axis, tw) / Astro.DEG;
        System.out.println(String.format(Locale.US, "    photo %d x %d, sim %d x %d; the true middle at %.1f, %.1f by the solution (truth %.1f, %.1f); %.1f deg from the zenith",
                o.image.width, o.image.height, W, H, tp == null ? Double.NaN : tp[0], tp == null ? Double.NaN : tp[1], truth.cx, truth.cy,
                Astro.sep(tw, zen) / Astro.DEG));
        check("  pointing where the simulated camera did", off < 0.2, String.format(Locale.US, "%.3f deg", off));
        // aimed 10 degrees from where it pointed (a comet found by eye, roughly): the search round the aim finds it
        com.brandon.nightsky.processing.SkySolver.Prior pr = new com.brandon.nightsky.processing.SkySolver.Prior();
        pr.axis = CometPhoto.nudgeFor(axis, 10);
        pr.maxTilt = 25 * Astro.DEG;
        com.brandon.nightsky.processing.SkySolver.Solution near = com.brandon.nightsky.processing.SkySolver.solve(o.referenceStars, null,
                o.solution.model, cat, pr);
        double offNear = near == null ? Double.NaN : Astro.sep(near.direction(near.model.cx, near.model.cy), axis) / Astro.DEG;
        check("aimed 10 deg off: solved round the aim, the same pointing", near != null && offNear < 0.2, String.format(Locale.US, "%.3f deg", offNear));
        // a bright star where the solution puts it: measured there, as sharp as the stars
        int best = -1;
        for (int i = 0; i < cat.n; i++) {
            double[] p = o.solution.pixel(cat.vec(i));
            if (p == null || p[0] < 100 || p[1] < 100 || p[0] > o.image.width - 100 || p[1] > o.image.height - 100) continue;
            if (cat.vmag[i] < 2.5) continue; // too bright: its top flattened in the stack
            if (best < 0 || cat.vmag[i] < cat.vmag[best]) best = i;
        }
        CometPhoto.Result st = best < 0 ? null : CometPhoto.lookAt(o.image, o.solution, cat.vec(best), o.referenceStars);
        check("a bright star (" + (best < 0 ? "none" : cat.label(best)) + ") measured where the solution puts it: on it, and sharp",
                st != null && st.snr >= 5 && st.offDeg < 0.06 && !st.found && st.fwhmPx < 1.5 * st.starFwhmPx, // 0.06 deg: a pixel here
                st == null ? "not in the picture" : String.format(Locale.US, "%.3f deg off, %.1f px wide, stars %.1f, %.0f sigma", st.offDeg,
                        st.fwhmPx, st.starFwhmPx, st.snr));
        // a comet's head drawn into the photo 1.5 degrees from that star: found where the solution says
        double[] cd = CometPhoto.nudgeFor(cat.vec(best < 0 ? 0 : best), 1.5);
        double[] cp = o.solution.pixel(cd);
        if (cp == null) return;
        double sw = (Double.isNaN(st == null ? Double.NaN : st.starFwhmPx) ? 2.5 : st.starFwhmPx) * 3 / 2.3548;
        double peak = 0;
        for (float v : o.image.g) peak = Math.max(peak, v);
        double flux = 2 * Math.PI * sw * sw * peak * 0.08;
        blob(new float[][]{o.image.r, o.image.g, o.image.b}, o.image.width, o.image.height, cp[0], cp[1], sw, sw, flux);
        CometPhoto.Result cr = CometPhoto.lookAt(o.image, o.solution, cd, o.referenceStars);
        check("a comet's head drawn in: found where it should be, fuzzy", cr != null && cr.found && cr.offDeg < 0.05, cr == null ? "not in the picture"
                : String.format(Locale.US, "%.3f deg off, %.1f px wide, stars %.1f, %.0f sigma; %s", cr.offDeg, cr.fwhmPx, cr.starFwhmPx, cr.snr, cr.why));
    }

    /**
     * A propped phone, aimed 45 degrees up in the west-south-west (the sim draws real stars to 62 degrees from the
     * zenith, so a comet's real 10-30 degrees is out of its reach): developed with the Comet preset's aim 10 degrees off
     * (found round the aim), and with no comet to aim at (a practice night: found by searching everywhere).
     */
    static void propped(BrightStars cat, File dir) throws Exception {
        System.out.println("A propped phone, aimed low");
        for (int k = 0; k < 2; k++) {
            int scale = 3, W = 4080 / scale, H = 3072 / scale;
            CameraModel truth = CameraModel.nominal(W, H, 2875.0 / scale);
            truth.cx = W / 2.0 + 14.0 / scale;
            truth.cy = H / 2.0 - 9.0 / scale;
            truth.k1 = -0.045;
            truth.k2 = 0.018;
            truth.source = "truth";
            SkySim sim = MergeTest.night(W, H, truth, cat, SimRunner.DEFAULT_TIME_MS, SimRunner.DEFAULT_LON, scale);
            sim.setAttitude(160, 45, 250);
            SensorSpec spec = sim.spec(true);
            ColorMath.compute(spec, ColorMath.DEFAULT_CCT);
            File root = new File(dir, "propped" + k);
            //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
            SessionStore store = MergeTest.capture(sim, spec, root, 12, 11);
            com.brandon.nightsky.processing.PostProcessor pp = new com.brandon.nightsky.processing.PostProcessor(store, spec);
            pp.sky = MergeTest.sky(sim, cat, SimRunner.DEFAULT_TIME_MS, SimRunner.DEFAULT_LON);
            double[] tb = new double[3], t0 = new double[3];
            truth.unproject(truth.cx, truth.cy, tb);
            double tn = Math.sqrt(tb[0] * tb[0] + tb[1] * tb[1] + tb[2] * tb[2]);
            Rot.apply(sim.cameraToJ2000(0), tb[0] / tn, tb[1] / tn, tb[2] / tn, t0);
            pp.aimed = true;
            pp.aimAxis = k == 0 ? CometPhoto.nudgeFor(t0, 10) : null;
            com.brandon.nightsky.processing.PostProcessor.Output o = pp.run(false, PhotoVideoTest.QUIET);
            if (k == 1 && o.referenceStars != null) {
                // why not round the zenith: a phone pointing 45 degrees away finds a few chance matches there
                com.brandon.nightsky.processing.SkySolver.Prior zp = new com.brandon.nightsky.processing.SkySolver.Prior();
                zp.jdUtc = o.solutionJd;
                zp.lat = sim.latitudeDeg * Astro.DEG;
                zp.lon = SimRunner.DEFAULT_LON * Astro.DEG;
                com.brandon.nightsky.processing.SkySolver.Solution za = com.brandon.nightsky.processing.SkySolver.solve(o.referenceStars, null,
                        CameraModel.nominal(W, H, 2875.0 / scale), cat, zp);
                check("  round the zenith it finds only chance matches, which don't count", !com.brandon.nightsky.processing.PostProcessor.convincing(za),
                        za == null ? "none" : za.matched + " of " + za.tried);
            }
            double off = Double.NaN;
            if (o.solution != null) {
                double[] tw = new double[3];
                Rot.apply(sim.cameraToJ2000(o.referenceUnit), tb[0] / tn, tb[1] / tn, tb[2] / tn, tw);
                off = Astro.sep(o.solution.direction(o.solution.model.cx, o.solution.model.cy), tw) / Astro.DEG;
            }
            double[] zen = new double[3];
            Rot.apply(Rot.transpose(Astro.j2000ToEnu(Astro.jdUtc(SimRunner.DEFAULT_TIME_MS), sim.latitudeDeg * Astro.DEG,
                    SimRunner.DEFAULT_LON * Astro.DEG)), 0, 0, 1, zen);
            check((k == 0 ? "aimed 10 deg off" : "no comet to aim at (a practice night)") + ", " + Math.round(Astro.sep(t0, zen) / Astro.DEG)
                    + " deg from the zenith: solved, where the simulated camera pointed", o.solution != null && off < 0.2,
                    String.format(Locale.US, "%.3f deg; %s", off, o.solution == null ? o.summary : o.solution.matched + " of " + o.solution.tried + " stars"));
        }
    }

    static CometPhoto.Result withName(CometPhoto.Result r) {
        r.comet = "Comet Encke";
        r.id = "encke";
        return r;
    }

    /** A stacked sky 600 x 400: background, noise, 40 stars (listed, brightest first), and a comet or a star at (cx, cy). */
    static RgbImage sky(StarList list, java.util.Random rnd, double cx, double cy, boolean comet, boolean star) {
        int w = 600, h = 400;
        RgbImage img = new RgbImage(w, h);
        float[][] ch = {img.r, img.g, img.b};
        for (float[] c : ch) for (int i = 0; i < w * h; i++) c[i] = (float) (100 + 3 * rnd.nextGaussian());
        double sStar = 2.6 / 2.3548, sComet = 7 / 2.3548;
        List<double[]> st = new java.util.ArrayList<double[]>();
        while (st.size() < 40) {
            double x = 20 + rnd.nextDouble() * (w - 40), y = 20 + rnd.nextDouble() * (h - 40);
            if (Math.hypot(x - cx, y - cy) < 60) continue;
            st.add(new double[]{x, y, 300 + rnd.nextDouble() * 3000});
        }
        java.util.Collections.sort(st, new java.util.Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                return Double.compare(b[2], a[2]);
            }
        });
        for (double[] t : st) {
            blob(ch, w, h, t[0], t[1], sStar, sStar, t[2]);
            list.add((float) t[0], (float) t[1], (float) t[2], 1.3f, 1f, false);
        }
        if (comet) {
            blob(ch, w, h, cx, cy, sComet, sComet, 2.0 * Math.PI * sComet * sComet * 40);
            // a faint tail, up the picture
            blob(ch, w, h, cx, cy - 14, 2.5, 10, 2.0 * Math.PI * 25 * 8);
        }
        if (star) blob(ch, w, h, cx, cy, sStar, sStar, 1500);
        return img;
    }

    /** A Gaussian of flux f (each channel), widths sx, sy. */
    static void blob(float[][] ch, int w, int h, double x0, double y0, double sx, double sy, double f) {
        int r = (int) Math.ceil(4 * Math.max(sx, sy));
        double a = f / (2 * Math.PI * sx * sy);
        for (int y = (int) y0 - r; y <= (int) y0 + r; y++) {
            if (y < 0 || y >= h) continue;
            for (int x = (int) x0 - r; x <= (int) x0 + r; x++) {
                if (x < 0 || x >= w) continue;
                double v = a * Math.exp(-0.5 * ((x - x0) * (x - x0) / (sx * sx) + (y - y0) * (y - y0) / (sy * sy)));
                for (float[] c : ch) c[y * w + x] += (float) v;
            }
        }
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
