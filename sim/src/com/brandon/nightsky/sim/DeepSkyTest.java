package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.DeepSky;
import com.brandon.nightsky.processing.MilkyWay;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

/**
 * The deep sky at its real size and the winter Milky Way (3.12), off the phone. The list made from OpenNGC (every
 * Messier object, M40 and M45 among them; sizes, turns and distances in range; the window's own 38 found in it); the
 * shapes on the screen (M31's half-axes at f = 1000 px against f tan(axis/2), its long axis at its position angle on a
 * north-up view, east kept on the right side when the view is mirrored, turned or upside down); our galaxy's frame
 * ((l, b) = (0, 0) and (180°, 0) against the research's RA and Dec); the band (the galactic equator inside its faintest
 * level, Polaris and both poles outside, checked against a second, plain way of counting crossings); its outline on the
 * screen against the true inside at every point of a grid, for views every way round, the band behind the phone included;
 * when it hides (the robot's evening: the Moon); the window's sky with the list read (its own 39 kept word for word, the
 * rest added, the Sky Hunt deck unchanged); "Where in our galaxy?" against the research's formula; and the words.
 */
public final class DeepSkyTest {
    static int failed;
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The research's galactic frame (ESA 1997): the directions of l = 0, l = 90° and the north galactic pole, in J2000. */
    static final double[][] GAL = {{-0.0548755604, -0.8734370902, -0.4838350155}, {0.4941094279, -0.4448296300, 0.7469822445},
            {-0.8676661490, -0.1980763734, 0.4559837762}};

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        String catPath = System.getenv("SIM_CATALOG");
        File assets = catPath != null ? new File(catPath).getParentFile() : new File("app/src/main/assets");
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        long t = local(2027, 1, 15, 21, 0);
        // the window as it was, before the list is read
        SkyWindow.Sky before = SkyWindow.sky(cat, t, LAT, LON, true);
        SkyHunt.Deck deckBefore = SkyHunt.deck(before, stars);
        check("before the list is read, nothing changes: no shapes, no frame", deepCount(before) == 39 && before.find(DeepSky.MIDDLE) == null,
                deepCount(before) + " deep-sky things");
        InputStream in = new FileInputStream(new File(assets, "deepsky.csv"));
        boolean read = DeepSky.load(in);
        in.close();
        in = new FileInputStream(new File(assets, "milkyway.bin"));
        MilkyWay band = MilkyWay.load(in);
        in.close();
        check("deepsky.csv and milkyway.bin read", read && band != null, "");
        System.out.println("== the list");
        list();
        System.out.println("== shapes on the screen");
        shapes();
        System.out.println("== our galaxy's frame");
        frame();
        System.out.println("== the band");
        band(band);
        System.out.println("== the band's outline on the screen");
        outlines(band);
        System.out.println("== when the band hides");
        hiding();
        System.out.println("== the window's sky");
        window(cat, stars, before, deckBefore, t);
        System.out.println("== where in our galaxy");
        where(cat, t);
        System.out.println("== words");
        words(cat, t);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
    }

    static long local(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    static int deepCount(SkyWindow.Sky s) {
        int n = 0;
        for (SkyWindow.Item it : s.items) if (it.kind == SkyWindow.Kind.DEEP) n++;
        return n;
    }

    // ------------------------------------------------------------------------------------------------

    static void list() {
        List<DeepSky.Obj> all = DeepSky.all();
        int sized = 0, turned = 0, withV = 0, withLy = 0, own = 0, badRange = 0;
        HashSet<Integer> messier = new HashSet<Integer>();
        StringBuilder bad = new StringBuilder();
        for (DeepSky.Obj o : all) {
            if (o.messier > 0) messier.add(o.messier);
            if (o.sized()) sized++;
            if (!Double.isNaN(o.paDeg)) turned++;
            if (!Double.isNaN(o.mag)) withV++;
            if (!Double.isNaN(o.lightYears)) withLy++;
            if (!o.added) own++;
            boolean ok = o.raDeg >= 0 && o.raDeg < 360 && o.decDeg >= -90 && o.decDeg <= 90
                    && (Double.isNaN(o.majArcmin) || (o.majArcmin > 0 && o.majArcmin < 700))
                    && (Double.isNaN(o.minArcmin) || (o.minArcmin > 0 && o.minArcmin <= o.majArcmin))
                    && (Double.isNaN(o.paDeg) || (o.paDeg >= 0 && o.paDeg <= 180))
                    && (Double.isNaN(o.mag) || (o.mag > -1 && o.mag < 12))
                    && (Double.isNaN(o.lightYears) || (o.lightYears > 50 && o.lightYears < 100000))
                    && (o.messier > 0 || o.decDeg > -40 || !o.added);
            if (!ok) {
                badRange++;
                bad.append(o.id).append(' ');
            }
        }
        System.out.println(String.format(Locale.US, "  %d rows: %d Messier numbers, %d with a size, %d turned, %d with V, %d with a distance",
                all.size(), messier.size(), sized, turned, withV, withLy));
        check("about 170 rows (the research's guess), from every Messier object and the NGC and IC ones to V 7 north of -40",
                all.size() >= 160 && all.size() <= 190, all.size() + " rows");
        int resolved = 0;
        for (int m = 1; m <= 110; m++) if (DeepSky.messier(m) != null) resolved++;
        check("all 110 Messier numbers found (M102 is M101 counted twice, as OpenNGC has it): 109 rows", resolved == 110 && messier.size() == 109,
                resolved + " found, " + messier.size() + " rows");
        check("M40 (a double star) and M45 (the Pleiades, from the addendum) there", DeepSky.messier(40) != null && DeepSky.messier(45) != null
                && DeepSky.messier(45).id.equals("Mel022"), "");
        check("every row's numbers in range", badRange == 0, bad.toString());
        check("the window's own 38 found in the list (the Alpha Persei Cluster isn't in OpenNGC)", own == 38, own + "");
        check("most have a size (M40 and M73 haven't)", sized == all.size() - 2, sized + " of " + all.size());
    }

    // ------------------------------------------------------------------------------------------------

    /** A view looking at {@code d} with screen right {@code right} and screen down {@code down} (J2000 as east-north-up). */
    static SkyWindow.View view(int w, int h, double f, double[] right, double[] down, double[] d) {
        double[] m = {right[0], down[0], d[0], right[1], down[1], d[1], right[2], down[2], d[2]};
        return new SkyWindow.View(w, h, f, m);
    }

    static final double[] I = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    static double[] north(DeepSky.Obj o) {
        double ra = o.raDeg * Astro.DEG, dec = o.decDeg * Astro.DEG;
        return new double[]{-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
    }

    static double[] east(DeepSky.Obj o) {
        double ra = o.raDeg * Astro.DEG;
        return new double[]{-Math.sin(ra), Math.cos(ra), 0};
    }

    static double[] neg(double[] a) {
        return new double[]{-a[0], -a[1], -a[2]};
    }

    static double[] mix(double[] a, double ka, double[] b, double kb) {
        return new double[]{ka * a[0] + kb * b[0], ka * a[1] + kb * b[1], ka * a[2] + kb * b[2]};
    }

    /** The long axis's angle on the screen from the way north goes there toward the way east goes (degrees, 0..180). */
    static double paOnScreen(SkyWindow.View v, double[] m, DeepSky.Obj o, float[] e) {
        double step = 0.1 * Astro.DEG;
        double[] s0 = new double[2], sn = new double[2], se = new double[2];
        // the view's east-north-up is J2000 here
        v.project(o.dir, s0);
        v.project(mix(o.dir, Math.cos(step), north(o), Math.sin(step)), sn);
        v.project(mix(o.dir, Math.cos(step), east(o), Math.sin(step)), se);
        double nx = sn[0] - s0[0], ny = sn[1] - s0[1], ex = se[0] - s0[0], ey = se[1] - s0[1];
        double nl = Math.hypot(nx, ny), el = Math.hypot(ex, ey);
        double un = (e[2] * nx + e[3] * ny) / nl, ue = (e[2] * ex + e[3] * ey) / el;
        double a = Math.toDegrees(Math.atan2(ue, un));
        return ((a % 180) + 180) % 180;
    }

    static double angDiff180(double a, double b) {
        double d = Math.abs(a - b) % 180;
        return Math.min(d, 180 - d);
    }

    static void shapes() {
        DeepSky.Obj m31 = DeepSky.messier(31);
        float[] e = new float[6];
        double f = 1000;
        double[] N = north(m31), E = east(m31);
        // north up, east to the left: the sky as you see it looking up
        SkyWindow.View up = view(1000, 2000, f, neg(E), neg(N), m31.dir);
        double[] m = up.fromJ2000(I);
        boolean ok = DeepSky.ellipse(up, m, m31, e);
        double A = Math.hypot(e[2], e[3]), B = Math.hypot(e[4], e[5]);
        double wantA = f * Math.tan(m31.majArcmin / 120 * Astro.DEG), wantB = f * Math.tan(m31.minArcmin / 120 * Astro.DEG);
        check("M31 at f = 1000 px: half-axes A = f tan(MajAx/2), B = f tan(MinAx/2) within 1 px", ok && Math.abs(A - wantA) <= 1 && Math.abs(B - wantB) <= 1,
                String.format(Locale.US, "A %.2f (%.2f), B %.2f (%.2f) px; MajAx %.2f', MinAx %.2f'", A, wantA, B, wantB, m31.majArcmin, m31.minArcmin));
        check("M31 drawn at the middle of the screen", ok && Math.abs(e[0] - 500) < 0.01 && Math.abs(e[1] - 1000) < 0.01, e[0] + ", " + e[1]);
        // on the screen, from straight up toward the left (east)
        double screenPa = Math.toDegrees(Math.atan2(-e[2], -e[3]));
        screenPa = ((screenPa % 180) + 180) % 180;
        check("north-up view: M31's long axis at its position angle (35°) within 1°, turned toward the east (left)", angDiff180(screenPa, m31.paDeg) <= 1,
                String.format(Locale.US, "%.2f° from up toward the left", screenPa));
        // mirrored: east on the right
        SkyWindow.View mir = view(1000, 2000, f, E, neg(N), m31.dir);
        double[] mm = mir.fromJ2000(I);
        DeepSky.ellipse(mir, mm, m31, e);
        double[] s0 = new double[2], se = new double[2];
        mir.project(m31.dir, s0);
        mir.project(mix(m31.dir, Math.cos(0.002), E, Math.sin(0.002)), se);
        double paMir = paOnScreen(mir, mm, m31, e);
        check("mirrored view: east on the right, and the long axis still 35° from north toward east (up and to the right)",
                se[0] > s0[0] && angDiff180(paMir, 35) <= 1 && e[2] * e[3] < 0, String.format(Locale.US, "%.2f°, axis (%.1f, %.1f)", paMir, e[2], e[3]));
        // upside down, and turned 70°
        SkyWindow.View down = view(1000, 2000, f, E, N, m31.dir);
        double[] md = down.fromJ2000(I);
        DeepSky.ellipse(down, md, m31, e);
        double paDown = paOnScreen(down, md, m31, e);
        double c = Math.cos(Math.toRadians(70)), s = Math.sin(Math.toRadians(70));
        double[] r = mix(neg(E), c, neg(N), s), dn = mix(neg(N), c, E, s);
        SkyWindow.View turned = view(1000, 2000, f, r, dn, m31.dir);
        double[] mt = turned.fromJ2000(I);
        float[] e2 = new float[6];
        DeepSky.ellipse(turned, mt, m31, e2);
        double paTurned = paOnScreen(turned, mt, m31, e2);
        check("upside down and turned 70°: the long axis still at 35° from north toward east", angDiff180(paDown, 35) <= 1 && angDiff180(paTurned, 35) <= 1,
                String.format(Locale.US, "%.2f°, %.2f°", paDown, paTurned));
        // a cluster with no turn: a circle of its long axis (the Pleiades: 150')
        DeepSky.Obj pl = DeepSky.messier(45);
        SkyWindow.View vp = view(824, 1830, 1409, neg(east(pl)), neg(north(pl)), pl.dir);
        DeepSky.ellipse(vp, vp.fromJ2000(I), pl, e);
        double want = 1409 * Math.tan(pl.majArcmin / 120 * Astro.DEG);
        check("the Pleiades: a circle of radius f tan(MajAx/2), 30.75 px at the robot's f of 1409 px",
                Math.abs(Math.hypot(e[2], e[3]) - want) <= 0.5 && Math.abs(Math.hypot(e[4], e[5]) - want) <= 0.5 && Math.abs(want - 30.75) < 0.1,
                String.format(Locale.US, "%.2f and %.2f px, want %.2f", Math.hypot(e[2], e[3]), Math.hypot(e[4], e[5]), want));
        DeepSky.Obj orion = DeepSky.messier(42);
        SkyWindow.View vo = view(824, 1830, 1000, neg(east(orion)), neg(north(orion)), orion.dir);
        DeepSky.ellipse(vo, vo.fromJ2000(I), orion, e);
        check("no turn known (the Orion Nebula, 90' by 60'): a circle of its long axis", Math.abs(Math.hypot(e[2], e[3]) - Math.hypot(e[4], e[5])) < 0.01
                && Math.abs(Math.hypot(e[2], e[3]) - 1000 * Math.tan(45.0 / 60 * Astro.DEG)) < 0.5, "");
        check("no size known (M40, M73): no shape, today's small oval", !DeepSky.ellipse(vo, vo.fromJ2000(I), DeepSky.messier(40), e)
                && !DeepSky.ellipse(vo, vo.fromJ2000(I), DeepSky.messier(73), e), "");
        DeepSky.Obj ring = DeepSky.messier(57);
        SkyWindow.View vr = view(824, 1830, 1409, neg(east(ring)), neg(north(ring)), ring.dir);
        DeepSky.ellipse(vr, vr.fromJ2000(I), ring, e);
        check("the Ring Nebula at 1x: under 6 px, so today's small oval", Math.hypot(e[2], e[3]) < DeepSky.TINY_PX,
                String.format(Locale.US, "%.2f px", Math.hypot(e[2], e[3])));
        check("behind the phone (Omega Centauri, with the phone on M31): no shape", !DeepSky.ellipse(up, m, DeepSky.byId("NGC5139"), e), "");
        // how long it takes: every shape, every frame
        long t0 = System.nanoTime();
        int n = 0;
        for (int k = 0; k < 200; k++) for (DeepSky.Obj o : DeepSky.all()) if (DeepSky.ellipse(vp, vp.fromJ2000(I), o, e)) n++;
        double us = (System.nanoTime() - t0) / 1e3 / 200;
        check("all the shapes worked out in well under a millisecond a frame", us < 1000, String.format(Locale.US, "%.0f µs for %d", us, n / 200));
    }

    static double[] mul(double[] m, double[] v) {
        return new double[]{m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }

    /** Whether some of the faintest level's points are behind the phone, and some in front of it. */
    static boolean behind(MilkyWay band, double[] m) {
        double[] p = band.xyz(0);
        boolean back = false, front = false;
        for (int i = 0; i < p.length; i += 3) {
            double z = m[6] * p[i] + m[7] * p[i + 1] + m[8] * p[i + 2];
            if (z < 0) back = true;
            else front = true;
        }
        return back && front;
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    // ------------------------------------------------------------------------------------------------

    static void frame() {
        double[] c = Astro.raDec(DeepSky.galactic(0, 0)), a = Astro.raDec(DeepSky.galactic(180, 0));
        double cra = Math.toDegrees(c[0]), cdec = Math.toDegrees(c[1]), ara = Math.toDegrees(a[0]), adec = Math.toDegrees(a[1]);
        check("(l, b) = (0, 0): RA 266.405°, Dec -28.936° within 0.01°", Math.abs(cra - 266.405) <= 0.01 && Math.abs(cdec + 28.936) <= 0.01,
                String.format(Locale.US, "%.4f, %.4f", cra, cdec));
        check("(l, b) = (180°, 0): RA 86.405°, Dec +28.936° within 0.01°", Math.abs(ara - 86.405) <= 0.01 && Math.abs(adec - 28.936) <= 0.01,
                String.format(Locale.US, "%.4f, %.4f", ara, adec));
        double worst = 0;
        Random r = new Random(7);
        for (int k = 0; k < 500; k++) {
            double l = r.nextDouble() * 360, b = Math.toDegrees(Math.asin(2 * r.nextDouble() - 1));
            double[] lb = DeepSky.lb(DeepSky.galactic(l, b));
            double dl = Math.abs(lb[0] - l) % 360;
            worst = Math.max(worst, Math.max(Math.min(dl, 360 - dl) * Math.cos(Math.toRadians(b)), Math.abs(lb[1] - b)));
        }
        check("(l, b) there and back", worst < 1e-4, String.format(Locale.US, "worst %.1e°", worst));
        double[] elnath = Astro.vec(81.5728 * Astro.DEG, 28.6074 * Astro.DEG);
        double sep = Math.toDegrees(Astro.sep(elnath, DeepSky.galactic(180, 0)));
        check("the edge we look out through is by Elnath", sep < 5, String.format(Locale.US, "%.1f° from it", sep));
    }

    // ------------------------------------------------------------------------------------------------

    /** Inside a level the plain way: great-circle pieces crossing from {@code ref} to {@code d}, by cross products (as the converter does). */
    static boolean insidePlain(MilkyWay band, int level, double[] ref, double[] d) {
        double[] p = band.xyz(level);
        int[] ends = band.ringEnds(level);
        int n = 0, s = 0;
        for (int e : ends) {
            for (int k = s; k < e; k++) {
                int j = k + 1 < e ? k + 1 : s;
                if (crosses(ref, d, new double[]{p[3 * k], p[3 * k + 1], p[3 * k + 2]}, new double[]{p[3 * j], p[3 * j + 1], p[3 * j + 2]})) n++;
            }
            s = e;
        }
        return n % 2 == 1;
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static boolean crosses(double[] p, double[] q, double[] a, double[] b) {
        double[] n1 = cross(p, q), n2 = cross(a, b), x = cross(n1, n2);
        double l = Math.sqrt(dot(x, x));
        if (l < 1e-15) return false;
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            double[] s = {sgn * x[0] / l, sgn * x[1] / l, sgn * x[2] / l};
            if (dot(cross(p, s), n1) >= 0 && dot(cross(s, q), n1) >= 0 && dot(cross(a, s), n2) >= 0 && dot(cross(s, b), n2) >= 0) return true;
        }
        return false;
    }

    static boolean in(MilkyWay band, int level, double[] d) {
        return band.inside(level, d[0], d[1], d[2]);
    }

    static void band(MilkyWay band) {
        StringBuilder sb = new StringBuilder();
        int total = 0;
        double longest = 0;
        for (int l = 0; l < MilkyWay.LEVELS; l++) {
            sb.append(String.format(Locale.US, "ol%d %d rings %d points; ", l + 1, band.rings(l), band.points(l)));
            total += band.points(l);
            double[] p = band.xyz(l);
            int s = 0;
            for (int e : band.ringEnds(l)) {
                for (int k = s; k < e; k++) {
                    int j = k + 1 < e ? k + 1 : s;
                    longest = Math.max(longest, Math.toDegrees(Astro.sep(new double[]{p[3 * k], p[3 * k + 1], p[3 * k + 2]},
                            new double[]{p[3 * j], p[3 * j + 1], p[3 * j + 2]})));
                }
                s = e;
            }
        }
        System.out.println("  " + sb);
        check("five levels, 1,905 points (thinned to 0.3° from 30,676)", total == 1905, total + "");
        check("no edge longer than 30° (so every cut end lands well off the screen)", longest < 30, String.format(Locale.US, "longest %.1f°", longest));
        int eq = 0;
        StringBuilder out = new StringBuilder();
        for (int l = 0; l < 360; l += 5) {
            if (in(band, 0, DeepSky.galactic(l, 0))) eq++;
            else out.append(l).append(' ');
        }
        check("the galactic equator inside the faintest level at 85% or more of its points every 5° (the research hoped for 90%: d3-celestial's outline "
                + "has the Great Rift's dark lanes and a thin stretch in Perseus and Camelopardalis cut out, before and after thinning)", eq >= 61,
                eq + " of 72 (" + Math.round(eq * 100 / 72.0) + "%); outside at l = " + out.toString().trim());
        double[] polaris = Astro.vec(37.95456 * Astro.DEG, 89.26411 * Astro.DEG);
        check("Polaris outside the band", !in(band, 0, polaris), "");
        check("the middle (l 0°, b -2°) inside all five levels; the anticentre inside the faintest", band.depth(DeepSky.galactic(0, -2)[0],
                DeepSky.galactic(0, -2)[1], DeepSky.galactic(0, -2)[2]) == 5 && in(band, 0, DeepSky.galactic(180, 0)), "");
        // both galactic poles outside every level: counting from either pole gives the same answer, and the plain way agrees
        double[] ngp = DeepSky.galactic(0, 90), sgp = DeepSky.galactic(0, -90);
        Random r = new Random(11);
        int disagree = 0, poles = 0;
        for (int k = 0; k < 400; k++) {
            double[] d = Astro.vec(r.nextDouble() * 2 * Math.PI, Math.asin(2 * r.nextDouble() - 1));
            int l = k % MilkyWay.LEVELS;
            boolean fast = in(band, l, d), fromN = insidePlain(band, l, ngp, d), fromS = insidePlain(band, l, sgp, d);
            if (fast != (dot(d, ngp) >= 0 ? fromN : fromS)) disagree++;
            if (fromN != fromS) poles++;
        }
        check("the window's quick count agrees with the plain one at 400 random places", disagree == 0, disagree + " disagree");
        check("counting from the north or the south pole gives the same answer: both poles outside every level", poles == 0, poles + " differ");
        int high = 0;
        for (int k = 0; k < 200; k++) {
            double gb = (50 + 40 * r.nextDouble()) * (k % 2 == 0 ? 1 : -1);
            double[] d = DeepSky.galactic(r.nextDouble() * 360, gb);
            if (band.depth(d[0], d[1], d[2]) > 0) high++;
        }
        check("far from the galactic equator (more than 50° off), no band", high == 0, high + " of 200 inside");
    }

    // ------------------------------------------------------------------------------------------------

    static void outlines(MilkyWay band) {
        Random r = new Random(2027);
        MilkyWay.Outline o = new MilkyWay.Outline();
        int views = 0, compared = 0, wrong = 0, cutViews = 0;
        long ns = 0;
        StringBuilder bad = new StringBuilder();
        for (int k = 0; k < 120; k++) {
            boolean landscape = k % 7 == 3, mirrored = k % 5 == 2;
            int w = landscape ? 1830 : 824, h = landscape ? 824 : 1830;
            double f1 = Math.min(w, h) == 824 && !landscape ? 1409 : 634;
            double zoom = new double[]{0.5, 1, 1, 2, 4, 8}[k % 6];
            double f = f1 * zoom;
            double[] d;
            if (k % 3 == 0) d = Astro.vec(r.nextDouble() * 2 * Math.PI, Math.asin(2 * r.nextDouble() - 1));
            else d = DeepSky.galactic(r.nextDouble() * 360, (r.nextDouble() - 0.5) * 50);
            // screen right and down, any roll
            double[] a = Math.abs(d[2]) < 0.9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0};
            double[] x = unit(cross(a, d)), y = cross(d, x);
            double roll = r.nextDouble() * 2 * Math.PI;
            double[] right = mix(x, Math.cos(roll), y, Math.sin(roll)), down = cross(d, right);
            if (mirrored) right = neg(right);
            SkyWindow.View v = view(w, h, f, right, down, d);
            double[] m = v.fromJ2000(I);
            views++;
            boolean cut = false;
            for (int l = 0; l < MilkyWay.LEVELS; l++) {
                long t0 = System.nanoTime();
                boolean shows = band.outline(l, m, f, v.cx, v.cy, w, h, o);
                ns += System.nanoTime() - t0;
                if (l == 0 && shows && o.rings > 0 && o.ends[0] > 0 && behind(band, m)) cut = true;
                for (int gy = 0; gy < 24; gy++) {
                    for (int gx = 0; gx < 12; gx++) {
                        double sx = (gx + 0.5) * w / 12.0, sy = (gy + 0.5) * h / 24.0;
                        if (MilkyWay.fromEdge(o, sx, sy) < 1.5) continue;
                        double[] j = v.enuAt(sx, sy); // J2000 here: the view's east-north-up is J2000
                        compared++;
                        if (MilkyWay.filled(o, sx, sy) != band.inside(l, j[0], j[1], j[2])) {
                            wrong++;
                            if (bad.length() < 200) bad.append(String.format(Locale.US, "view %d level %d at %.0f,%.0f; ", k, l + 1, sx, sy));
                        }
                    }
                }
            }
            if (cut) cutViews++;
        }
        check("the outline's even-odd fill matches the true inside everywhere on the screen, " + views + " views every way round (mirrored, landscape, 0.5x to 8x)",
                wrong == 0 && compared > 100000, String.format(Locale.US, "%d points compared, %d wrong%s", compared, wrong, bad.length() > 0 ? ": " + bad : ""));
        check("among them views where the band goes round the back of the phone (cut and joined off the screen)", cutViews >= 20, cutViews + " views");
        double msFrame = ns / 1e6 / views;
        check("the five levels' outlines in about a millisecond a frame", msFrame < 3, String.format(Locale.US, "%.2f ms", msFrame));
        // nothing made from frame to frame once the buffers have grown
        double[] d = DeepSky.galactic(180, 0);
        double[] x = unit(cross(new double[]{0, 0, 1}, d));
        SkyWindow.View v = view(824, 1830, 1409, x, cross(d, x), d);
        double[] m = v.fromJ2000(I);
        for (int l = 0; l < MilkyWay.LEVELS; l++) band.outline(l, m, v.f, v.cx, v.cy, 824, 1830, o);
        float[] xy = o.xy;
        int[] ends = o.ends;
        for (int l = 0; l < MilkyWay.LEVELS; l++) band.outline(l, m, v.f, v.cx, v.cy, 824, 1830, o);
        check("the same buffers frame after frame (nothing made while drawing)", xy == o.xy && ends == o.ends, "");
        band.outline(0, m, v.f, v.cx, v.cy, 824, 1830, o);
        check("looking at the anticentre, the band's faintest level fills the middle of the screen", MilkyWay.filled(o, 412, 915), "");
    }

    static double[] unit(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    // ------------------------------------------------------------------------------------------------

    static String clock(long ms) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.setTimeInMillis(ms);
        int h = c.get(Calendar.HOUR_OF_DAY), mi = c.get(Calendar.MINUTE);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, mi, h < 12 ? "AM" : "PM");
    }

    static double[] sunMoon(long t) {
        double lat = LAT * Astro.DEG, lon = LON * Astro.DEG;
        return new double[]{Math.toDegrees(Astro.altitude(Astro.sunEnu(t, lat, lon))), Math.toDegrees(Astro.altitude(Astro.moonEnu(t, lat, lon))),
                Astro.moonIllumination(Astro.jdTt(Astro.jdUtc(t)))};
    }

    static void hiding() {
        long t = local(2027, 1, 15, 21, 0);
        double[] sm = sunMoon(t);
        check("the robot's evening, 15 January 2027 at 9:00 PM: the Moon is up and more than half lit, so the band hides",
                MilkyWay.hiddenAt(t, LAT, LON) && sm[0] < -12 && sm[1] > 0 && sm[2] > 0.5,
                String.format(Locale.US, "Sun %.0f°, Moon %.0f° up and %.0f%% lit", sm[0], sm[1], 100 * sm[2]));
        long set = t;
        while (sunMoon(set)[1] > 0 && set < t + 8 * 3600_000L) set += 5 * 60_000L;
        double[] after = sunMoon(set + 10 * 60_000L);
        check("after the Moon sets that night the band shows (" + clock(set) + ")", set < t + 8 * 3600_000L && !MilkyWay.hiddenAt(set + 10 * 60_000L, LAT, LON),
                String.format(Locale.US, "Sun %.0f°, Moon %.0f°", after[0], after[1]));
        long dusk = local(2027, 1, 15, 17, 45);
        check("at 5:45 PM, in twilight (the Sun less than 12° down), it hides", MilkyWay.hiddenAt(dusk, LAT, LON),
                String.format(Locale.US, "Sun %.1f°", sunMoon(dusk)[0]));
        long crescent = local(2027, 1, 11, 19, 30);
        double[] cs = sunMoon(crescent);
        check("a thin Moon up (11 January, 7:30 PM) doesn't hide it", cs[1] > 0 && cs[2] < 0.5 && !MilkyWay.hiddenAt(crescent, LAT, LON),
                String.format(Locale.US, "Moon %.0f° up, %.0f%% lit", cs[1], 100 * cs[2]));
        check("the rule itself", MilkyWay.hidden(-11.9, -5, 0) && !MilkyWay.hidden(-12.1, -5, 1) && MilkyWay.hidden(-20, 1, 0.51) && !MilkyWay.hidden(-20, 1, 0.49)
                && !MilkyWay.hidden(-20, -1, 1), "");
        System.out.println("  for the robot: on 15 January 2027 the Moon sets at about " + clock(set) + " (the band shows after that)");
    }

    // ------------------------------------------------------------------------------------------------

    static void window(SkyWindow.Catalogue cat, BrightStars stars, SkyWindow.Sky before, SkyHunt.Deck deckBefore, long t) {
        SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
        Map<String, SkyWindow.Item> now = new HashMap<String, SkyWindow.Item>();
        for (SkyWindow.Item it : s.items) now.put(it.name, it);
        int kept = 0, shaped = 0, ownDeep = 0;
        StringBuilder changed = new StringBuilder();
        for (SkyWindow.Item b : before.items) {
            if (b.kind != SkyWindow.Kind.DEEP) continue;
            ownDeep++;
            SkyWindow.Item a = now.get(b.name);
            if (a != null && a.kind == b.kind && a.about.equals(b.about) && a.story.equals(b.story) && same(a.lightYears, b.lightYears)
                    && same(a.mag, b.mag) && Astro.sep(a.dir, b.dir) < 1e-9) kept++;
            else changed.append(b.name).append("; ");
            if (a != null && a.deep != null) shaped++;
        }
        check("the window's own 39 galaxies, clusters and nebulae kept word for word (names, stories, distances)", ownDeep == 39 && kept == 39,
                kept + " of " + ownDeep + (changed.length() > 0 ? ": " + changed : ""));
        check("38 of them get their shapes (all but the Alpha Persei Cluster)", shaped == 38, shaped + "");
        int added = 0, words = 0;
        HashSet<String> names = new HashSet<String>(), had = new HashSet<String>();
        for (SkyWindow.Item it : before.items) had.add(it.name + "|" + it.kind);
        boolean unique = true;
        StringBuilder twice = new StringBuilder();
        for (SkyWindow.Item it : s.items) {
            String key = it.name + "|" + it.kind;
            if (!names.add(key) && !had.contains(key)) {
                unique = false;
                twice.append(key).append("; ");
            }
            if (it.kind != SkyWindow.Kind.DEEP || it.deep == null || !it.deep.added) continue;
            added++;
            if (!it.about.isEmpty() && !it.story.isEmpty() && !Double.isNaN(it.mag)) words++;
        }
        check("the rest of the list added (one each), each with words, a story and a brightness", added == DeepSky.all().size() - 38 && words == added,
                added + " added, " + words + " with words");
        check("nothing added twice, or under a name already taken", unique, twice.toString());
        SkyWindow.Item mid = s.find(DeepSky.MIDDLE), edge = s.find(DeepSky.EDGE);
        check("our galaxy's middle and edge in the sky, as points in space", mid != null && edge != null && mid.kind == SkyWindow.Kind.POINT
                && edge.kind == SkyWindow.Kind.POINT && Astro.sep(mid.dir, DeepSky.galactic(0, 0)) < 1e-9, "");
        check("the middle below the horizon on the robot's winter evening (seen through the Earth), the edge high up",
                mid != null && mid.altDeg < 0 && edge != null && edge.altDeg > 50, String.format(Locale.US, "middle %.0f°, edge %.0f°",
                        mid != null ? mid.altDeg : 0, edge != null ? edge.altDeg : 0));
        List<SkyWindow.Item> find = SkyWindow.targets(s);
        check("Find lists them", find.contains(mid) && find.contains(edge), "");
        SkyHunt.Deck d = SkyHunt.deck(s, stars);
        check("the Sky Hunt deck unchanged by the list (" + deckBefore.cards.size() + " cards: deep sky " + deckBefore.of(SkyHunt.Set.DEEP).size()
                        + ", spacecraft " + deckBefore.of(SkyHunt.Set.CRAFT).size() + ")", d.cards.size() == deckBefore.cards.size()
                        && d.of(SkyHunt.Set.DEEP).size() == deckBefore.of(SkyHunt.Set.DEEP).size() && d.of(SkyHunt.Set.CRAFT).size() == 6,
                d.cards.size() + " cards, deep sky " + d.of(SkyHunt.Set.DEEP).size());
        // Taurus at 9 PM: the Pleiades high up, Andromeda in the west
        SkyWindow.Item pl = s.find("Pleiades");
        check("the Pleiades high up at 9 PM", pl != null && pl.altDeg > 50 && pl.deep != null && pl.deep.id.equals("Mel022"),
                pl != null ? String.format(Locale.US, "%.0f° up", pl.altDeg) : "");
    }

    static boolean same(double a, double b) {
        return Double.isNaN(a) ? Double.isNaN(b) : a == b;
    }

    // ------------------------------------------------------------------------------------------------

    static void where(SkyWindow.Catalogue cat, long t) {
        SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
        SkyWindow.Item pl = s.find("Pleiades");
        DeepSky.Where w = DeepSky.where(pl);
        // the research's formula, with the research's frame
        double[] d = pl.dir;
        double gx = dot(GAL[0], d), gy = dot(GAL[1], d), gz = dot(GAL[2], d);
        double l = Math.atan2(gy, gx), b = Math.asin(gz), ly = pl.lightYears;
        double x = -26700 + ly * Math.cos(b) * Math.cos(l), y = ly * Math.cos(b) * Math.sin(l);
        check("the Pleiades from above: x = -R0 + d cos b cos l, y = d cos b sin l (R0 26,700 light years)", w != null && Math.abs(w.x - x) < 1
                && Math.abs(w.y - y) < 1 && !w.outside, w != null ? String.format(Locale.US, "(%.0f, %.0f) want (%.0f, %.0f); l %.2f°, b %.2f°", w.x, w.y, x, y,
                Math.toDegrees(l), Math.toDegrees(b)) : "");
        check("the Pleiades' words: \"The Pleiades are 444 light years from us\", close by", w != null && w.words.startsWith("The Pleiades are 444 light years")
                && w.words.contains("close"), w != null ? w.words : "");
        DeepSky.Where m31 = DeepSky.where(s.find("Andromeda Galaxy"));
        check("Andromeda: outside ours, 2.5 million light years", m31 != null && m31.outside && m31.words.contains("outside ours")
                && m31.words.contains("2.5 million light years"), m31 != null ? m31.words : "");
        DeepSky.Where mid = DeepSky.where(s.find(DeepSky.MIDDLE));
        check("the middle of our galaxy at the middle of the map", mid != null && Math.abs(mid.x) < 1 && Math.abs(mid.y) < 1, mid != null ? mid.x + ", " + mid.y : "");
        DeepSky.Where edge = DeepSky.where(s.find(DeepSky.EDGE));
        check("the edge: straight out from the middle, past us", edge != null && Double.isNaN(edge.x) && Math.abs(edge.lDeg - 180) < 1e-6
                && edge.words.contains("thin outer edge"), edge != null ? edge.words : "");
        DeepSky.Where m13 = DeepSky.where(s.find("Hercules Cluster"));
        check("the Hercules Cluster floats above the disc", m13 != null && m13.z > 10000 && m13.words.contains("above"), m13 != null ? m13.words : "");
        DeepSky.Where crab = DeepSky.where(s.find("Crab Nebula"));
        check("the Crab Nebula placed on the map (6,500 light years), though the window has no distance for it", crab != null && !Double.isNaN(crab.x),
                crab != null ? crab.words : "");
        check("not for a star or a planet; for a black hole", !DeepSky.placed(s.find("Sirius")) && !DeepSky.placed(s.find("Jupiter"))
                && DeepSky.placed(s.find("Sagittarius A*")), "");
        DeepSky.Where sgr = DeepSky.where(s.find("Sagittarius A*")), m87 = DeepSky.where(s.find("M87's black hole")), cyg = DeepSky.where(s.find("Cygnus X-1"));
        check("the black holes: Sagittarius A* at the very middle, M87's in another galaxy, Cygnus X-1 7,200 light years off", sgr != null
                && Math.abs(sgr.x) < 1 && Math.abs(sgr.y) < 1 && sgr.words.contains("very middle") && m87 != null && m87.outside
                && m87.words.contains("in another galaxy") && m87.words.contains("55 million") && cyg != null && cyg.words.contains("7,200 light years"),
                (sgr != null ? sgr.words : "") + " | " + (m87 != null ? m87.words : "") + " | " + (cyg != null ? cyg.words : ""));
    }

    // ------------------------------------------------------------------------------------------------

    static void words(SkyWindow.Catalogue cat, long t) {
        SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
        String m31 = DeepSky.sizeWords(DeepSky.messier(31)), pl = DeepSky.sizeWords(DeepSky.messier(45)), ring = DeepSky.sizeWords(DeepSky.messier(57));
        check("sizes in full Moons: Andromeda nearly 6 full Moons long (not the research's three), the Pleiades nearly 5 across, the Ring Nebula tiny",
                m31.equals("nearly 6 full Moons long") && pl.equals("nearly 5 full Moons across") && ring.startsWith("so small the full Moon is"),
                m31 + "; " + pl + "; " + ring);
        check("the card's line", DeepSky.facts(s.find("Andromeda Galaxy")).equals("How big it looks: nearly 6 full Moons long."), DeepSky.facts(s.find("Andromeda Galaxy")));
        SkyWindow.Item ringNeb = s.find("Ring Nebula (M57)"), m62 = s.find("M62"), owl = s.find("Owl Cluster");
        check("new ones named as people know them: Ring Nebula (M57), M62, Owl Cluster", ringNeb != null && m62 != null && owl != null, "");
        if (ringNeb != null) System.out.println("  " + ringNeb.name + ": " + ringNeb.about + ". " + ringNeb.story);
        if (m62 != null) System.out.println("  " + m62.name + ": " + m62.about + ". " + m62.story);
        SkyWindow.Item m82 = s.find("Cigar Galaxy (M82)");
        check("a galaxy with no distance known: far outside ours", m82 != null && m82.about.equals("a galaxy far outside ours"), m82 != null ? m82.about : "");
        int jargon = 0;
        for (SkyWindow.Item it : s.items) {
            if (it.deep == null || !it.deep.added) continue;
            String w = (it.about + " " + it.story).toLowerCase(Locale.US);
            if (w.contains("opencl") || w.contains("globular") || w.contains("nebulosity") || w.contains("arcmin") || w.contains("magnitude")) jargon++;
        }
        check("the words a kid knows (no 'globular', 'arcmin' or 'magnitude')", jargon == 0, jargon + "");
    }
}
