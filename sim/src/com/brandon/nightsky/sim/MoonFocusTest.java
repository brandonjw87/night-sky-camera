package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.FocusSweep;
import com.brandon.nightsky.processing.MoonFinder;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.SensorSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The Moonshot's focus by hand (3.4): the lens stepped through the app's sweep ({@link FocusSweep#full}) on the
 * simulated Moon, each setting scored from a few frames as the app scores them ({@link MoonStack#sharpness}), each
 * frame blurred by the hand's shake as the robot's telephoto blurs it (most a little, some more, a few badly) on top
 * of the lens's own blur away from its sharpest setting, over many hands and many lenses (each sharpest somewhere
 * else, off the sweep's steps). Where the focus lands is measured against where the lens is sharpest, for the app's
 * way of scoring a setting ({@link FocusSweep#handHeld} of {@link FocusSweep#HAND_FRAMES}) and for 3.0's (the middle
 * of three), on the same frames.
 * <p>
 * Usage: MoonFocusTest [work dir] [hands]
 */
public final class MoonFocusTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    /** Blur (sigma, px) a diopter away from the sharpest setting: the 18 mm f/2.8 telephoto's (the robot's too). */
    static final double BLUR_PER_DIOPTER = 20;
    static final int W = 4080, H = 3072;

    /** How far off the focus landed for each hand, and the frames it took. */
    static final class Run {
        final String name;
        final double[] off;
        final int[] frames;

        Run(String name, int hands) {
            this.name = name;
            off = new double[hands];
            frames = new int[hands];
        }

        double[] sorted() {
            double[] a = new double[off.length];
            for (int i = 0; i < a.length; i++) a[i] = Double.isNaN(off[i]) ? 9 : Math.abs(off[i]);
            Arrays.sort(a);
            return a;
        }

        double at(double q) {
            double[] a = sorted();
            return a[(int) Math.round(q * (a.length - 1))];
        }

        int past(double tol) {
            int n = 0;
            for (double e : off) if (!(Math.abs(e) < tol)) n++;
            return n;
        }

        double meanFrames() {
            double s = 0;
            for (int f : frames) s += f;
            return s / frames.length;
        }

        double bias() {
            double s = 0;
            int n = 0;
            for (double e : off) {
                if (Double.isNaN(e)) continue;
                s += e;
                n++;
            }
            return n > 0 ? s / n : Double.NaN;
        }

        String describe() {
            return String.format(Locale.US, "%s: off by %.4f typically, %.4f for one hand in ten, %.4f at most; on average %+.4f; past 0.02 for %d of %d; %.0f frames",
                    name, at(0.5), at(0.9), at(1), bias(), past(0.02), off.length, meanFrames());
        }
    }

    public static void main(String[] args) {
        int hands = args.length > 1 ? Integer.parseInt(args[1]) : 100;
        SensorSpec spec = MoonshotTest.spec();
        long t = MoonshotTest.find(MoonshotTest.utc(2026, 12, 1, 0, 0), 0.55, 0.75, 30);
        MoonGeo.View v = MoonGeo.view(t, MoonshotTest.LAT, MoonshotTest.LON);
        MoonSim sim = new MoonSim(t, MoonshotTest.LAT, MoonshotTest.LON, MoonshotTest.SCALE, v.q, 4);
        sim.smoothBlur = true;
        int side = MoonFinder.side(sim.rPx);
        System.out.println(String.format(Locale.US, "== focusing on a %.0f%% lit Moon (radius %.1f px) by hand: %d hands, each with a lens of its own",
                v.illum * 100, sim.rPx, hands));
        Run app = new Run("the sharpest of " + FocusSweep.HAND_FRAMES + " (3.4)", hands), old = new Run("the middle of 3 (3.0 to 3.3)", hands);
        long t0 = System.currentTimeMillis();
        for (int k = 0; k < hands; k++) {
            // a lens sharpest somewhere in the first part of its sweep, not on its steps
            double best = 0.03 + 0.12 * new Random(1000 + k).nextDouble();
            // each setting's frames the same for both ways of scoring it
            Map<Long, double[]> memo = new HashMap<Long, double[]>();
            for (Run run : new Run[]{app, old}) {
                FocusSweep.Lens lens = new FocusSweep.Lens();
                lens.calibrated = true;
                lens.fine = 0.02;
                lens.max = 0.4;
                FocusSweep sweep = FocusSweep.full(lens, FocusSweep.Kind.DAYLIGHT, "the Moon");
                int settings = 0, n = run == app ? FocusSweep.HAND_FRAMES : 3;
                for (double f = sweep.next(); !Double.isNaN(f) && !sweep.done() && settings < 80; f = sweep.next(), settings++) {
                    long key = Math.round(f * 1e5);
                    double[] sc = memo.get(key);
                    if (sc == null) {
                        sc = sharpness(sim, spec, side, best, f, 7919L * (k + 1) ^ (key * 0x9E3779B97F4A7C15L), Math.max(3, FocusSweep.HAND_FRAMES));
                        memo.put(key, sc);
                    }
                    double val;
                    if (run == app) {
                        List<Double> l = new ArrayList<Double>();
                        for (int i = 0; i < n; i++) l.add(sc[i]);
                        val = FocusSweep.handHeld(l);
                    } else {
                        double[] three = Arrays.copyOf(sc, 3);
                        Arrays.sort(three);
                        val = three[1];
                    }
                    sweep.add(f, val, 0, 0, val > 0);
                }
                FocusSweep.Result r = sweep.result();
                run.off[k] = r != null && r.ok && !Double.isNaN(r.focus) ? r.focus - best : Double.NaN;
                // each setting: the lens's move (three frames asked for before it, one still moving), then the frames scored
                run.frames[k] = settings * (4 + n);
            }
        }
        System.out.println("  " + old.describe());
        System.out.println("  " + app.describe());
        System.out.println(String.format(Locale.US, "  (%.0f s)", (System.currentTimeMillis() - t0) / 1000.0));
        // 0.01 diopters is a fifth of a pixel's blur on this lens: lost under the hand's own
        check("the app's focus lands within 0.01 for nine hands in ten", app.at(0.9) < 0.01, String.format(Locale.US, "%.4f", app.at(0.9)));
        check("and within 0.02 for every one", app.past(0.02) == 0, app.past(0.02) + " past it");
        check("no lean either way", Math.abs(app.bias()) < 0.002, String.format(Locale.US, "%+.4f", app.bias()));
        check("half as far off as 3.0's way, for the one hand in ten", app.at(0.9) < 0.5 * old.at(0.9),
                String.format(Locale.US, "%.4f against %.4f", app.at(0.9), old.at(0.9)));
        check("within four seconds of frames", app.meanFrames() < 120, String.format(Locale.US, "%.0f frames", app.meanFrames()));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** The sharpness of {@code n} hand-held frames at a focus setting, the lens sharpest at {@code best}. */
    static double[] sharpness(MoonSim sim, SensorSpec spec, int side, double best, double focus, long seed, int n) {
        Random r = new Random(seed);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double mx = 2040.3 + 6 * r.nextGaussian(), my = 1530.7 + 6 * r.nextGaussian(), rot = 0.3 * r.nextGaussian();
            // the robot telephoto's shake: most frames a little, some more, a few badly
            double u = r.nextDouble();
            double shake = u < 0.6 ? 0.2 + 0.3 * r.nextDouble() : u < 0.9 ? 0.6 + 0.4 * r.nextDouble() : 1.2 + 0.6 * r.nextDouble();
            double d = BLUR_PER_DIOPTER * Math.abs(focus - best);
            double blur = Math.min(2.4, Math.sqrt(shake * shake + d * d));
            int[] c = MoonFinder.corner(mx, my, side, W, H);
            short[] raw = sim.frame(side, side, c[0], c[1], mx, my, rot, blur, 0.9 * (1 + 0.01 * r.nextGaussian()), r);
            out[i] = MoonStack.sharpness(new MoonStack.Frame(raw, side, side, c[0], c[1], 0), spec);
        }
        return out;
    }
}
