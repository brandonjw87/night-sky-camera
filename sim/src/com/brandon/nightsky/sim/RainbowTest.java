package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.RainbowLook;
import com.brandon.nightsky.processing.RainbowOptics;
import com.brandon.nightsky.processing.YuvFrame;

import java.io.File;
import java.util.Locale;

/**
 * The Rainbow Lab (3.10), checked.
 * <p>
 * The physics first: water's index against the IAPWS numbers in the notes (1.33299 at 20 °C in yellow light, relative
 * to air; 1.34319 in violet, 1.33016 in red; warmer water bends less), Descartes's radii and how fast they move with
 * the index (42.080° and 50.887°, −145.4° and +262.1° per unit), the simulator's own numeric Descartes against the
 * Lab's; Airy's function against high-precision values; the notes' table of the bow's shift, width and stripe spacing
 * for drops from 0.05 to 1 mm; sunlight balanced to white; the Lab's bow (tables and a strip kernel) against the
 * simulator's (41 drop sizes, the Sun's disk point by point, 5 nm steps), peak by peak.
 * <p>
 * Then pictures drawn by {@link RainbowSim} from the physics, through the 0.5x's projection, with sky, clouds, ground,
 * trees and noise, measured by {@link RainbowLook} against the truth drawn: a double bow from a shower with the Sun 20°
 * up, a full circle from a hose, the centre in a corner with stripes, the centre off the picture with only 60° of arc,
 * salt water, the compass and tilt out, the lens's scale out, a fogbow, trees over a third of the ring, a sunset bow, a
 * reflection bow, a moonbow. The brightest ring must be within 0.2° of the drawn one's (measured by the same code),
 * water's index within 0.005 from the main bow alone and within 0.002 from a double bow's gap, the drops' size within
 * 20% when the stripes show. Then what must be refused: a plain sky, a halo round the Sun, a painted rainbow away from
 * the shadow of your head, colours the wrong way round, a burnt-white sky, the camera too near the Sun.
 * <p>
 * Usage: java com.brandon.nightsky.sim.RainbowTest (RAINBOW_PNG=1 writes the pictures).
 */
public final class RainbowTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static String f(String fmt, Object... a) {
        return String.format(Locale.US, fmt, a);
    }

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        water();
        airy();
        colours();
        decode();
        scenes();
        refusals();
        cards();
        System.out.println(f("(%.0f s)", (System.currentTimeMillis() - t0) / 1000.0));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------

    static void water() {
        System.out.println("== water and Descartes");
        double nD = RainbowOptics.WATER_D;
        check("water at 20 °C in yellow light, relative to air: 1.33299", Math.abs(nD - 1.33299) < 0.00002, f("%.5f", nD));
        double[][] table = {{400, 1.34319}, {450, 1.33924}, {500, 1.33643}, {550, 1.33432}, {600, 1.33266}, {650, 1.33131}, {700, 1.33016}};
        double worst = 0;
        for (double[] t : table) worst = Math.max(worst, Math.abs(RainbowOptics.water(t[0], 20) - t[1]));
        check("the notes' table from violet to red", worst < 0.00003, f("worst %.6f", worst));
        double[][] temps = {{0, 1.33394}, {10, 1.33369}, {30, 1.33194}, {40, 1.33061}};
        worst = 0;
        for (double[] t : temps) worst = Math.max(worst, Math.abs(RainbowOptics.water(RainbowOptics.NM_D, t[0]) - t[1]));
        check("warmer water bends less: 0 to 40 °C", worst < 0.00005, f("worst %.6f", worst));
        double R1 = RainbowOptics.radius(1, nD), R2 = RainbowOptics.radius(2, nD);
        check("Descartes: the main bow 42.080°", Math.abs(R1 - 42.080) < 0.002, f("%.3f°", R1));
        check("  the second bow 50.887°, the gap 8.807°", Math.abs(R2 - 50.887) < 0.002 && Math.abs(RainbowOptics.gap(nD) - 8.807) < 0.003,
                f("%.3f°, %.3f°", R2, RainbowOptics.gap(nD)));
        double h = 1e-4;
        double s1 = (RainbowOptics.radius(1, nD + h) - RainbowOptics.radius(1, nD - h)) / (2 * h);
        double s2 = (RainbowOptics.radius(2, nD + h) - RainbowOptics.radius(2, nD - h)) / (2 * h);
        double sg = (RainbowOptics.gap(nD + h) - RainbowOptics.gap(nD - h)) / (2 * h);
        check("slopes: −145.4°, +262.1° and +407.5° per unit of index", Math.abs(s1 + 145.4) < 0.5 && Math.abs(s2 - 262.1) < 0.5 && Math.abs(sg - 407.5) < 0.8,
                f("%.1f, %.1f, %.1f", s1, s2, sg));
        double worstR = 0, worstH = 0;
        for (double n = 1.32; n <= 1.40; n += 0.01) {
            for (int k = 1; k <= 2; k++) {
                double[] d = RainbowSim.descartes(k, n);
                worstR = Math.max(worstR, Math.abs(d[0] - RainbowOptics.radius(k, n)));
                worstH = Math.max(worstH, Math.abs(d[1] / RainbowOptics.curvature(k, n) - 1));
            }
        }
        check("the simulator's own Descartes (the least turn, found numerically) agrees", worstR < 0.001 && worstH < 1e-3,
                f("radius %.5f°, curvature %.1e", worstR, worstH));
        check("  the curvature h'': 9.80 for the main bow, 55.8 for the second",
                Math.abs(RainbowOptics.curvature(1, nD) - 9.80) < 0.01 && Math.abs(RainbowOptics.curvature(2, nD) - 55.8) < 0.1,
                f("%.3f, %.2f", RainbowOptics.curvature(1, nD), RainbowOptics.curvature(2, nD)));
        double back1 = RainbowOptics.indexFromRadius(1, 41.5), back2 = RainbowOptics.indexFromRadius(2, 51.3), backG = RainbowOptics.indexFromGap(9.2);
        check("turned round: the index from a radius and from a gap",
                Math.abs(RainbowOptics.radius(1, back1) - 41.5) < 1e-6 && Math.abs(RainbowOptics.radius(2, back2) - 51.3) < 1e-6
                        && Math.abs(RainbowOptics.gap(backG) - 9.2) < 1e-6 && Double.isNaN(RainbowOptics.indexFromRadius(1, 70)),
                f("%.5f, %.5f, %.5f", back1, back2, backG));
    }

    static void airy() {
        System.out.println("== Airy's bow");
        double[][] ref = {{0, 0.3550281}, {-1, 0.5355609}, {-2, 0.2274074}, {-3, -0.3788143}, {-4, -0.0702655}, {-5, 0.3507610}, {-6, -0.3291452},
                {-7, 0.1842808}, {-7.5, 0.3217757}, {-10, 0.0402412}, {-12, -0.0665552}, {-15, 0.2782175}, {-20, -0.1764061}, {1, 0.1352924},
                {2, 0.0349241}, {5, 1.0834443e-4}, {6, 9.947694e-6}};
        double worst = 0;
        for (double[] r : ref) worst = Math.max(worst, Math.abs(RainbowOptics.ai(r[0]) - r[1]) / Math.max(1e-4, Math.abs(r[1])));
        check("Airy's function against high-precision values (−20 to 6)", worst < 2e-5, f("worst relative %.1e", worst));
        double j1 = Math.abs(RainbowOptics.ai(-7 - 1e-9) - RainbowOptics.ai(-7 + 1e-9)), j2 = Math.abs(RainbowOptics.ai(5 + 1e-9) - RainbowOptics.ai(5 - 1e-9));
        check("  no step where its methods change (−7 and 5)", j1 < 1e-6 && j2 < 1e-8, f("%.1e, %.1e", j1, j2));
        boolean peaks = true;
        for (int i = 0; i < 2; i++) {
            double g = RainbowOptics.AIRY_MAX[i], a = sq(RainbowOptics.ai(-g)), lo = sq(RainbowOptics.ai(-g + 0.002)), hi = sq(RainbowOptics.ai(-g - 0.002));
            peaks &= a > lo && a > hi;
        }
        for (double z : RainbowOptics.AIRY_ZERO) peaks &= Math.abs(RainbowOptics.ai(-z)) < 2e-6;
        check("  its stripes' tops and dark gaps where the tables say", peaks, "");
        // the notes' table: green light, drops of radius a
        double n550 = RainbowOptics.index(RainbowOptics.WATER_D, 550);
        double[][] t = {{0.05, 1.44, 2.30, 3.15}, {0.1, 0.91, 1.45, 1.99}, {0.2, 0.57, 0.91, 1.25}, {0.5, 0.31, 0.50, 0.68}, {1.0, 0.20, 0.31, 0.43}};
        double ws = 0, ww = 0, wg = 0;
        for (double[] r : t) {
            ws = Math.max(ws, Math.abs(RainbowOptics.peakShift(1, n550, 550, r[0]) - r[1]));
            ww = Math.max(ww, Math.abs(RainbowOptics.AIRY_FWHM * RainbowOptics.scale(1, n550, 550, r[0]) - r[2]));
            wg = Math.max(wg, Math.abs(RainbowOptics.supernumeraryGap(1, n550, 550, r[0]) - r[3]));
        }
        check("the notes' table, 0.05 to 1 mm drops: the bow's shift inward", ws < 0.02, f("worst %.3f°", ws));
        check("  its width", ww < 0.02, f("worst %.3f°", ww));
        check("  the first stripe's gap", wg < 0.02, f("worst %.3f°", wg));
        double sh2 = RainbowOptics.peakShift(2, RainbowOptics.index(RainbowOptics.WATER_D, 550), 550, 0.5);
        check("  the second bow's shift outward, 0.5 mm drops: 0.55°", Math.abs(sh2 - 0.55) < 0.02, f("%.3f°", sh2));
        double a = RainbowOptics.dropFromSpacing(1, n550, 550, RainbowOptics.supernumeraryGap(1, n550, 550, 0.237));
        check("the drop size from the stripes' spacing, turned round", Math.abs(a - 0.237) < 1e-6, f("%.6f mm", a));
        double ratio = RainbowOptics.strength(2, n550) / RainbowOptics.strength(1, n550);
        check("the second bow 0.13 as strong as the first (one size, one colour)", Math.abs(ratio - 0.13) < 0.01, f("%.3f", ratio));
    }

    static void colours() {
        System.out.println("== the colours");
        double[] sum = new double[3];
        for (int i = 0; i < RainbowOptics.NL; i++) for (int c = 0; c < 3; c++) sum[c] += RainbowOptics.weights(i)[c];
        check("plain sunlight comes out white", Math.abs(sum[0] - 1) < 1e-9 && Math.abs(sum[1] - 1) < 1e-9 && Math.abs(sum[2] - 1) < 1e-9,
                f("%.4f %.4f %.4f", sum[0], sum[1], sum[2]));
        double[] b = RainbowOptics.weights(5), g = RainbowOptics.weights(15), r = RainbowOptics.weights(25);
        check("  450 nm is blue, 550 green, 650 red", b[2] > b[0] && b[2] > b[1] && g[1] > g[0] && g[1] > g[2] && r[0] > r[1] && r[0] > r[2], "");
        // the Lab's bow (tables, strip kernel) against the simulator's (sizes, the Sun's disk point by point, 5 nm)
        for (double aMm : new double[]{0.1, 0.5, 1.0}) {
            int m = 3001;
            double[] rho = new double[m];
            for (int j = 0; j < m; j++) rho[j] = 30 + 0.01 * j;
            double[][] lab = RainbowOptics.profile(RainbowOptics.pattern(1, aMm, 0.15), RainbowOptics.WATER_D, rho);
            double[][] lab2 = RainbowOptics.profile(RainbowOptics.pattern(2, aMm, 0.15), RainbowOptics.WATER_D, rho);
            double[][] sim = RainbowSim.bowLight(RainbowOptics.WATER_D, aMm, 0.15, true, false, rho);
            for (int c = 0; c < 3; c++) for (int j = 0; j < m; j++) lab[c][j] += lab2[c][j];
            double worst = 0;
            String detail = "";
            for (int c = 0; c < 4; c++) {
                double[] vl = c < 3 ? lab[c] : RainbowLook.lum(lab), vs = c < 3 ? sim[c] : RainbowLook.lum(sim);
                double pl = RainbowLook.peakOf(rho, vl, 39, 44, 5), ps = RainbowLook.peakOf(rho, vs, 39, 44, 5);
                worst = Math.max(worst, Math.abs(pl - ps));
                detail += f("%s %.2f/%.2f ", "RGBL".charAt(c), pl, ps);
            }
            double ql = peakValue(rho, RainbowLook.lum(lab), 49, 55) / peakValue(rho, RainbowLook.lum(lab), 39, 44);
            double qs = peakValue(rho, RainbowLook.lum(sim), 49, 55) / peakValue(rho, RainbowLook.lum(sim), 39, 44);
            check(f("the Lab's bow and the simulator's agree, %.1f mm drops", aMm), worst < 0.03 && Math.abs(ql / qs - 1) < 0.05,
                    detail + f("second/first %.3f/%.3f", ql, qs));
            if (aMm == 0.5) {
                double[] pr = new double[3], p2 = new double[3];
                for (int c = 0; c < 3; c++) {
                    pr[c] = RainbowLook.peakOf(rho, sim[c], 39, 44, 5);
                    p2[c] = RainbowLook.peakOf(rho, sim[c], 49, 55, 5);
                }
                check("Newton's colours: red outside, blue inside the main bow; the other way round in the second",
                        pr[0] > pr[1] && pr[1] > pr[2] && p2[0] < p2[1] && p2[1] < p2[2], f("%.2f %.2f %.2f | %.2f %.2f %.2f", pr[0], pr[1], pr[2], p2[0], p2[1], p2[2]));
                check("  red's ring 0.8-1.1° outside blue's", pr[0] - pr[2] > 0.8 && pr[0] - pr[2] < 1.1, f("%.2f°", pr[0] - pr[2]));
            }
        }
    }

    static double peakValue(double[] rho, double[] v, double lo, double hi) {
        double best = 0;
        for (int j = 0; j < rho.length; j++) if (rho[j] >= lo && rho[j] <= hi) best = Math.max(best, v[j]);
        return best;
    }

    static double sq(double v) {
        return v * v;
    }

    // ------------------------------------------------------------------------------------------------

    /** A scene drawn and measured: the shot, the result, a line about it. */
    static RainbowLook.Result run(RainbowSim.Scene sc, RainbowSim.Shot[] keep) throws Exception {
        long t0 = System.currentTimeMillis();
        RainbowSim.Shot shot = RainbowSim.draw(sc);
        long t1 = System.currentTimeMillis();
        RainbowLook.Result r = RainbowLook.measure(shot.frame(), null);
        long t2 = System.currentTimeMillis();
        if (keep != null) keep[0] = shot;
        System.out.println(f("  -- %s: drawn %.1f s, measured %.1f s", sc.name, (t1 - t0) / 1000.0, (t2 - t1) / 1000.0));
        if (r.found) {
            System.out.println(f("     peak %.3f° (drawn %.3f°), radius %.3f ± %.3f (lens %.2f), rms %.3f°, arc %.0f°, centre %.1f° off (tilt %.2f°)",
                    r.peak, shot.peak1, r.rho, r.rhoSigma, r.scaleShift, r.rms, r.arc, r.centreOff, r.centreTiltOff));
            System.out.println(f("     n %.4f ± %.4f (drawn %.4f), drops %.3f mm ± %.0f%% (drawn %.3f) spread %.2f, contrast %.3f, colour slope %.4f, width %.2f, chroma %.2f%s",
                    r.n, r.nSigma, sc.nD, r.aMm, 100 * r.aSigma, sc.aMm, r.spread, r.contrast, r.colourSlope, r.width, r.chroma, r.fog ? ", FOG" : ""));
            System.out.println(f("     textbook peak %.3f, rgb %.2f %.2f %.2f (textbook %.2f %.2f %.2f), spread %.2f (textbook %.2f)", r.peakTextbook, r.rgbPeaks[0],
                    r.rgbPeaks[1], r.rgbPeaks[2], r.rgbPeaksTextbook[0], r.rgbPeaksTextbook[1], r.rgbPeaksTextbook[2], r.colourSpread, r.colourSpreadTextbook));
            if (r.stripes > 0) System.out.println(f("     stripes %d, gap %.3f° (textbook %.3f°), drops %.3f mm", r.stripes, r.stripeGap, r.stripeGapTextbook, r.aStripesMm));
            if (r.second) System.out.println(f("     second %.3f° (drawn %.3f°, textbook %.3f), n2 %.4f, gap %.3f°, n from gap %.4f ± %.4f, dark band %.2f/%.2f",
                    r.peak2, shot.peak2, r.peak2Textbook, r.n2, r.gap, r.nGap, r.nGapSigma, r.darkVsInside, r.darkVsOutside));
            System.out.println("     cards " + r.cards);
        } else {
            System.out.println("     refused: " + r.refusal + ": " + r.whyNot);
        }
        if (System.getenv("RAINBOW_PNG") != null) {
            java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(shot.w, shot.h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            im.setRGB(0, 0, shot.w, shot.h, shot.argb, 0, shot.w);
            javax.imageio.ImageIO.write(im, "png", new File(sc.name.replaceAll("[^A-Za-z0-9]+", "_") + ".png"));
        }
        return r;
    }

    static RainbowSim.Scene doubleBow() {
        RainbowSim.Scene s = new RainbowSim.Scene();
        s.name = "double bow, Sun 20° up";
        s.sunAlt = 20;
        s.camAlt = 12;
        s.aMm = 0.5;
        s.contrast = 0.25;
        s.seed = 11;
        return s;
    }

    static RainbowSim.Scene hose() {
        RainbowSim.Scene s = new RainbowSim.Scene();
        s.name = "full circle from a hose";
        s.sunAlt = 40;
        s.sunAz = 200;
        s.camAlt = -40;
        s.aMm = 0.3;
        s.contrast = 0.6;
        s.natural = false;
        s.backdrop = 1;
        s.seed = 12;
        return s;
    }

    static void scenes() throws Exception {
        System.out.println("== rainbows drawn and measured");
        RainbowSim.Shot[] keep = new RainbowSim.Shot[1];

        RainbowSim.Scene s1 = doubleBow();
        RainbowLook.Result r1 = run(s1, keep);
        RainbowSim.Shot shot1 = keep[0];
        check("a double bow: measured", r1.found && r1.second, r1.refusal);
        if (r1.found) {
            check("  its brightest ring within 0.2° of the drawn one's", Math.abs(r1.peak - shot1.peak1) < 0.2, f("%.3f against %.3f", r1.peak, shot1.peak1));
            check("  water's index within 0.005 from the main bow", Math.abs(r1.n - s1.nD) < 0.005, f("%.4f against %.4f", r1.n, s1.nD));
            check("  within 0.002 from the gap between the bows", Math.abs(r1.nGap - s1.nD) < 0.002, f("%.4f ± %.4f", r1.nGap, r1.nGapSigma));
            check("  the second bow within 0.1° of the drawn one's (3.12: in its own light, the sky taken away)", Math.abs(r1.peak2 - shot1.peak2) < 0.1,
                    f("%.3f against %.3f", r1.peak2, shot1.peak2));
            check("  the cards: own, measured, colours, water, second, the daytime rainbows",
                    r1.cards.contains("bow:own") && r1.cards.contains("bow:measured") && r1.cards.contains("bow:colours") && r1.cards.contains("bow:index")
                            && r1.cards.contains("bow:second") && r1.cards.contains("day:rainbow") && r1.cards.contains("day:rainbow2"), r1.cards.toString());
            check("  words beside the textbook's", RainbowLook.words(r1).size() >= 5 && RainbowLook.headline(r1).contains("double"), RainbowLook.words(r1).get(1));
        }

        cameraFrames();

        RainbowSim.Scene s6 = doubleBow();
        s6.name = "the same, the compass 10° out and the tilt 1.5° out";
        s6.headingErr = 10;
        s6.tiltErr = 1.5;
        RainbowLook.Result r6 = run(s6, null);
        check("the sensors out: measured", r6.found, r6.refusal);
        if (r6.found && r1.found)
            check("  the ring moves under 0.05°, the index under 0.0005", Math.abs(r6.peak - r1.peak) < 0.05 && Math.abs(r6.n - r1.n) < 0.0005,
                    f("%.3f°, %.4f", r6.peak - r1.peak, r6.n - r1.n));

        RainbowSim.Scene s7 = doubleBow();
        s7.name = "the same, the lens's scale 1% out";
        s7.scaleErr = 0.01;
        RainbowLook.Result r7 = run(s7, null);
        check("the lens's scale out: measured", r7.found, r7.refusal);
        if (r7.found) {
            check("  water's index still within 0.005 from the main bow", Math.abs(r7.n - s7.nD) < 0.005, f("%.4f", r7.n));
            check("  and within 0.002 from the gap", r7.second && Math.abs(r7.nGap - s7.nD) < 0.002, f("%.4f", r7.nGap));
        }

        RainbowSim.Scene s2 = hose();
        RainbowLook.Result r2 = run(s2, keep);
        RainbowSim.Shot shot2 = keep[0];
        check("a full circle from a hose: measured", r2.found, r2.refusal);
        if (r2.found) {
            check("  its brightest ring within 0.2°", Math.abs(r2.peak - shot2.peak1) < 0.2, f("%.3f against %.3f", r2.peak, shot2.peak1));
            check("  water's index within 0.005", Math.abs(r2.n - s2.nD) < 0.005, f("%.4f", r2.n));
            check("  the whole circle", r2.arc >= 300 && r2.cards.contains("bow:circle"), f("%.0f°", r2.arc));
        }

        RainbowSim.Scene s9 = hose();
        s9.name = "the hose's circle with trees over a third of it";
        s9.trees = 0.3;
        s9.seed = 19;
        RainbowLook.Result r9 = run(s9, keep);
        check("trees in front: measured", r9.found, r9.refusal);
        if (r9.found) check("  its brightest ring within 0.2°", Math.abs(r9.peak - keep[0].peak1) < 0.2, f("%.3f against %.3f, arc %.0f°", r9.peak, keep[0].peak1, r9.arc));

        RainbowSim.Scene s3 = new RainbowSim.Scene();
        s3.name = "the centre in a corner, 0.2 mm drops all alike (stripes)";
        s3.sunAlt = 30;
        s3.camAlt = -5;
        s3.camAzOff = 30;
        s3.aMm = 0.2;
        s3.sigma = 0.08;
        s3.contrast = 0.6;
        s3.natural = false;
        s3.backdrop = 1;
        s3.second = false;
        s3.seed = 13;
        RainbowLook.Result r3 = run(s3, keep);
        check("the centre in a corner: measured", r3.found, r3.refusal);
        if (r3.found) {
            check("  its brightest ring within 0.2°", Math.abs(r3.peak - keep[0].peak1) < 0.2, f("%.3f against %.3f", r3.peak, keep[0].peak1));
            check("  water's index within 0.005", Math.abs(r3.n - s3.nD) < 0.005, f("%.4f", r3.n));
            check("  the stripes seen, the drops' size from them within 20%", r3.stripes >= 1 && Math.abs(r3.aStripesMm / s3.aMm - 1) < 0.2,
                    f("%d stripes, %.3f mm against %.3f", r3.stripes, r3.aStripesMm, s3.aMm));
            check("  and from the whole bow's fit within 20%", Math.abs(r3.aMm / s3.aMm - 1) < 0.2, f("%.3f mm", r3.aMm));
            check("  the stripes' card", r3.cards.contains("bow:super"), r3.cards.toString());
        }

        RainbowSim.Scene s4 = new RainbowSim.Scene();
        s4.name = "the centre off the picture, 60° of arc, 1 mm drops";
        s4.sunAlt = 25;
        s4.camAlt = 38;
        s4.aMm = 1.0;
        s4.contrast = 0.25;
        s4.arcFrom = -30;
        s4.arcTo = 30;
        s4.seed = 14;
        RainbowLook.Result r4 = run(s4, keep);
        check("only 60° of arc, the centre off the picture: measured", r4.found, r4.refusal);
        if (r4.found) {
            check("  its brightest ring within 0.2°", Math.abs(r4.peak - keep[0].peak1) < 0.2, f("%.3f against %.3f", r4.peak, keep[0].peak1));
            check("  water's index within 0.005", Math.abs(r4.n - s4.nD) < 0.005, f("%.4f", r4.n));
        }

        RainbowSim.Scene s5 = hose();
        s5.name = "salt water from a spray bottle (index 1.345)";
        s5.nD = 1.345;
        s5.seed = 15;
        RainbowLook.Result r5 = run(s5, keep);
        check("salt water: measured", r5.found, r5.refusal);
        if (r5.found) {
            check("  its brightest ring within 0.2°", Math.abs(r5.peak - keep[0].peak1) < 0.2, f("%.3f against %.3f", r5.peak, keep[0].peak1));
            check("  its index within 0.005 of the drawn 1.345", Math.abs(r5.n - s5.nD) < 0.005, f("%.4f", r5.n));
            check("  the salt-water card", r5.cards.contains("bow:salt"), r5.cards.toString());
        }

        RainbowSim.Scene s8 = new RainbowSim.Scene();
        s8.name = "a fogbow";
        s8.sunAlt = 15;
        s8.camAlt = 5;
        s8.aMm = 0.025;
        s8.contrast = 0.25;
        s8.natural = false;
        s8.backdrop = 2;
        s8.second = false;
        s8.seed = 18;
        RainbowLook.Result r8 = run(s8, keep);
        check("a fogbow: measured as one", r8.found && r8.fog, r8.refusal);
        if (r8.found) {
            check("  wide, white, 34-41°", r8.width >= 3 && r8.peak >= 34 && r8.peak <= 41 && r8.cards.contains("bow:fog"), f("%.2f° wide at %.2f°", r8.width, r8.peak));
            check("  its brightest ring within 0.3° of the drawn one's", Math.abs(r8.peak - keep[0].peak1) < 0.3, f("%.3f against %.3f", r8.peak, keep[0].peak1));
            check("  its drops' size within 30%", Math.abs(r8.aMm / s8.aMm - 1) < 0.3, f("%.4f mm", r8.aMm));
        }

        RainbowSim.Scene s10 = new RainbowSim.Scene();
        s10.name = "a sunset rainbow, the Sun 2° up";
        s10.sunAlt = 2;
        s10.camAlt = 20;
        s10.aMm = 0.5;
        s10.contrast = 0.25;
        s10.seed = 20;
        RainbowLook.Result r10 = run(s10, keep);
        check("a sunset rainbow: measured", r10.found, r10.refusal);
        if (r10.found) {
            check("  its brightest ring within 0.2°", Math.abs(r10.peak - keep[0].peak1) < 0.2, f("%.3f against %.3f", r10.peak, keep[0].peak1));
            check("  the whole half-circle: the sunset card", r10.cards.contains("bow:sunset"), f("arc %.0f°, %s", r10.arc, r10.cards));
        }

        RainbowSim.Scene s11 = new RainbowSim.Scene();
        s11.name = "a reflection rainbow (sunlight off a lake)";
        s11.sunAlt = 15;
        s11.camAlt = 35;
        s11.reflection = true;
        s11.second = false;
        s11.contrast = 0.2;
        s11.seed = 21;
        RainbowLook.Result r11 = run(s11, keep);
        check("a reflection rainbow: measured, centred above the horizon", r11.found && r11.reflection && r11.cards.contains("bow:reflect"), r11.refusal);

        RainbowSim.Shot moon = RainbowSim.draw(doubleBow());
        RainbowLook.Frame mf = moon.frame();
        mf.moon = true;
        RainbowLook.Result rm = RainbowLook.measure(mf, null);
        check("a moonbow (the Moon behind you): measured, its card", rm.found && rm.cards.contains("bow:moon") && RainbowLook.headline(rm).contains("moonbow"),
                rm.refusal + " " + rm.cards);
    }

    /**
     * The camera's YUV frames turned back into colours (3.12, {@link YuvFrame}: the Day tab's camera's decode): every
     * colour comes back within a level, and on average right, the grey-blue of a rainy sky too. 3.10 cut the colours
     * toward zero instead of rounding them, half a level too red and too dim in blue on average, with green stuck at
     * the brightness for nearly grey pixels; and a picture turned upright the way the sensor lies.
     */
    static void decode() {
        System.out.println("== the camera's colours (YUV)");
        // every whole Y, U and V of a grey-blue sky (U above 128, V below) against the exact sums: within half a level,
        // and right on average (3.10's cut colours were half a level too red and half a level too dim in blue)
        double worstHalf = 0;
        double[] sum = new double[3];
        int n = 0;
        for (int y = 60; y <= 220; y++) {
            for (int u = 128; u <= 150; u++) {
                for (int v = 108; v <= 128; v++) {
                    double R = y + 1.402 * (v - 128), G = y - 0.344136 * (u - 128) - 0.714136 * (v - 128), B = y + 1.772 * (u - 128);
                    if (R < 0 || G < 0 || B < 0 || R > 255 || G > 255 || B > 255) continue;
                    int px = YuvFrame.argb(y, u, v);
                    double dr = ((px >> 16) & 255) - R, dg = ((px >> 8) & 255) - G, db = (px & 255) - B;
                    worstHalf = Math.max(worstHalf, Math.max(Math.abs(dr), Math.max(Math.abs(dg), Math.abs(db))));
                    sum[0] += dr;
                    sum[1] += dg;
                    sum[2] += db;
                    n++;
                }
            }
        }
        check("a grey-blue sky's colours decoded to the nearest level", n > 50000 && worstHalf <= 0.5001, f("worst %.3f over %d", worstHalf, n));
        check("  and right on average: red, green and blue", Math.abs(sum[0] / n) < 0.05 && Math.abs(sum[1] / n) < 0.05 && Math.abs(sum[2] / n) < 0.05,
                f("%+.3f %+.3f %+.3f levels", sum[0] / n, sum[1] / n, sum[2] / n));
        // a camera's whole round trip, each pixel its own colours: every 8-bit colour back within a level
        int worst = 0;
        for (int r = 0; r < 256; r += 3) {
            for (int g = 0; g < 256; g += 3) {
                for (int b = 0; b < 256; b += 3) {
                    double l = 0.299 * r + 0.587 * g + 0.114 * b;
                    int px = YuvFrame.argb(RainbowSim.level(l), RainbowSim.level(128 + (b - l) / 1.772), RainbowSim.level(128 + (r - l) / 1.402));
                    worst = Math.max(worst, Math.max(Math.abs(((px >> 16) & 255) - r), Math.max(Math.abs(((px >> 8) & 255) - g), Math.abs((px & 255) - b))));
                }
            }
        }
        check("  every colour through the camera and back within a level", worst <= 1, f("worst %d", worst));
        // a picture through the sensor (turned a quarter) and back: each corner where it was
        int w = 64, h = 96;
        int[] pic = new int[w * h];
        java.util.Arrays.fill(pic, 0xFF808080);
        int[] at = {0, w - 1, (h - 1) * w, h * w - 1}, col = {0xFFF02020, 0xFF20F020, 0xFF2020F0, 0xFFF0F020};
        for (int k = 0; k < 4; k++) {
            for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) pic[at[k] + (k >= 2 ? -dy : dy) * w + (k % 2 == 1 ? -dx : dx)] = col[k];
        }
        int[] back = RainbowSim.throughCamera(pic, w, h);
        boolean corners = true;
        for (int k = 0; k < 4; k++) {
            int c = back[at[k]];
            int want = col[k];
            for (int sh = 0; sh <= 16; sh += 8) corners &= Math.abs(((c >> sh) & 255) - ((want >> sh) & 255)) <= 2;
        }
        check("  a picture through the sensor (lying a quarter turned) and back upright: each coloured corner where it was", corners, "");
    }

    /**
     * The double bow as the phone's camera hands it over (3.12): YUV with the colours at half size, decoded by the app's
     * own {@link YuvFrame}. From those frames 3.11's Rainbow robot found the second bow 0.27° in (51.40° against 51.67°)
     * where this test's frames, straight from the simulator, showed nothing: the decode cut the colours toward zero.
     * The Sun in three places (the robot's December morning in the south-east, a spring morning, an afternoon).
     */
    static void cameraFrames() throws Exception {
        for (double az : new double[]{146, 105, 250}) {
            RainbowSim.Scene s = doubleBow();
            s.name = f("the double bow through the camera's frames, the Sun at %.0f°", az);
            s.sunAz = az;
            s.headingErr = 9;
            RainbowSim.Shot shot = RainbowSim.draw(s);
            long t0 = System.currentTimeMillis();
            int[] cam = RainbowSim.throughCamera(shot.argb, shot.w, shot.h);
            RainbowLook.Result r = RainbowLook.measure(new RainbowLook.Frame(cam, shot.w, shot.h, shot.f, shot.viewToEnu, shot.light), null);
            System.out.println(f("  -- %s: measured %.1f s", s.name, (System.currentTimeMillis() - t0) / 1000.0));
            if (r.found && r.second) System.out.println(f("     peak %.3f° (drawn %.3f°), second %.3f° (drawn %.3f°, textbook %.3f°), n from gap %.4f", r.peak, shot.peak1,
                    r.peak2, shot.peak2, r.peak2Textbook, r.nGap));
            check(s.name + ": a double bow", r.found && r.second, r.refusal);
            if (!r.found || !r.second) continue;
            check("  the second bow within 0.1° of the drawn one's, the textbook's too", Math.abs(r.peak2 - shot.peak2) < 0.1
                    && Math.abs(r.peak2Textbook - shot.peak2) < 0.1, f("%.3f (the textbook's %.3f) against %.3f", r.peak2, r.peak2Textbook, shot.peak2));
            check("  the main bow within 0.2°, water's index from the gap within 0.002", Math.abs(r.peak - shot.peak1) < 0.2 && Math.abs(r.nGap - s.nD) < 0.002,
                    f("%.3f against %.3f, %.4f", r.peak, shot.peak1, r.nGap));
        }
    }

    static void refusals() throws Exception {
        System.out.println("== what isn't a rainbow");
        RainbowSim.Scene a = doubleBow();
        a.name = "a plain sky";
        a.noBow = true;
        RainbowLook.Result ra = run(a, null);
        check("a plain sky: refused", !ra.found, ra.refusal);

        RainbowSim.Scene b = new RainbowSim.Scene();
        b.name = "a 22° halo round the Sun, the camera 66° from it";
        b.sunAlt = 30;
        b.sunAz = 200;
        b.camAlt = 30;
        b.camAzOff = -180 + 78;
        b.halo = true;
        b.seed = 22;
        RainbowLook.Result rb = run(b, null);
        check("a halo round the Sun: refused", !rb.found, rb.refusal);

        RainbowSim.Scene c = doubleBow();
        c.name = "a painted rainbow 35° round from the shadow of your head";
        c.paintedOff = 35;
        c.camAzOff = 30;
        c.camAlt = 20;
        c.arcFrom = -70;
        c.arcTo = 70;
        c.second = false;
        c.natural = false;
        c.seed = 23;
        RainbowLook.Result rc = run(c, null);
        check("a painted rainbow in the wrong place: refused", !rc.found, rc.refusal);

        RainbowSim.Scene d = doubleBow();
        d.name = "colours the wrong way round";
        d.reversed = true;
        d.second = false;
        d.seed = 24;
        RainbowLook.Result rd = run(d, null);
        check("colours the wrong way round: refused as such", !rd.found && "colours".equals(rd.refusal), rd.refusal);

        RainbowSim.Scene e = doubleBow();
        e.name = "the sky burnt white";
        e.exposure = 4;
        e.seed = 25;
        RainbowLook.Result re = run(e, null);
        check("a burnt-white sky: refused as such", !re.found && "clipped".equals(re.refusal), re.refusal);

        RainbowSim.Scene g = doubleBow();
        g.name = "the camera 50° from the Sun";
        g.camAlt = 20;
        g.camAzOff = 180 - 52;
        RainbowLook.Result rg = run(g, null);
        check("the camera within 60° of the Sun: refused, with why", !rg.found && "sun".equals(rg.refusal) && rg.whyNot.contains("Sun"), rg.refusal);
        double[] P = RainbowSim.pose(g.camAlt, (g.sunAz + 180 + g.camAzOff) % 360, 0);
        double sep = HaloOptics.angle(new double[]{P[2], P[5], P[8]}, HaloOptics.enu(g.sunAlt, g.sunAz));
        check("  (the camera really was under 60° from the Sun)", sep < 60, f("%.1f°", sep));
    }

    /** The notes' card table: {id, points}. */
    static final String[][] TABLE = {{"bow:own", "30"}, {"bow:measured", "40"}, {"bow:colours", "40"}, {"bow:index", "80"}, {"bow:index2", "200"},
            {"bow:second", "80"}, {"bow:dark", "100"}, {"bow:super", "150"}, {"bow:fog", "200"}, {"bow:circle", "150"}, {"bow:salt", "120"},
            {"bow:sunset", "80"}, {"bow:moon", "300"}, {"bow:reflect", "300"}};

    static void cards() throws Exception {
        System.out.println("== the Sky Hunt's cards");
        com.brandon.nightsky.processing.BrightStars stars = SimRunner.loadCatalog();
        com.brandon.nightsky.processing.SkyWindow.Sky sky = com.brandon.nightsky.processing.SkyWindow.sky(
                new com.brandon.nightsky.processing.SkyWindow.Catalogue(stars), MoonshotTest.utc(2026, 12, 6, 15, 0), 39.0, -77.1, true);
        com.brandon.nightsky.processing.SkyHunt.Deck d = com.brandon.nightsky.processing.SkyHunt.deck(sky, stars);
        StringBuilder bad = new StringBuilder();
        for (String[] t : TABLE) {
            com.brandon.nightsky.processing.SkyHunt.Card c = d.get(t[0]);
            if (c == null || c.set != com.brandon.nightsky.processing.SkyHunt.Set.RAINBOW || c.points != Integer.parseInt(t[1]) || c.about.isEmpty())
                bad.append(t[0]).append(' ');
        }
        check("the notes' fourteen cards in the Rainbow Lab's set, their points kept", bad.length() == 0, bad.toString());
        check("  and the daytime sky's rainbows, as the Hunter's", d.get("day:rainbow") != null && d.get("day:rainbow2") != null
                && "day:rainbow".equals(com.brandon.nightsky.processing.SkyHunt.dayCard("rainbow")), "");
        com.brandon.nightsky.processing.SkyHunt h = new com.brandon.nightsky.processing.SkyHunt();
        long t = MoonshotTest.utc(2026, 12, 6, 15, 0);
        java.util.TimeZone tz = java.util.TimeZone.getTimeZone("America/New_York");
        for (String id : new String[]{"bow:index", "bow:second"}) h.caught(d, d.get(id), t += 60_000, false, tz, null);
        boolean descartes = h.badges.containsKey("descartes") && !h.badges.containsKey("young");
        for (String id : new String[]{"bow:super", "bow:fog"}) h.caught(d, d.get(id), t += 60_000, false, tz, null);
        check("the badges: Descartes (water and the second bow), Young's Waves (stripes and a fogbow)", descartes && h.badges.containsKey("young"),
                h.badges.keySet().toString());
        check("  each with its emblem", com.brandon.nightsky.processing.SkyHunt.badge("descartes") != null
                && "drop".equals(com.brandon.nightsky.processing.SkyHunt.badge("descartes").shape)
                && "waves".equals(com.brandon.nightsky.processing.SkyHunt.badge("young").shape), "");
    }
}
