package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.GreenFlash;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SunsetLook;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The Sunset Lab (3.9), checked. The air's bending against the almanacs' numbers (Bennett's 34.5' at the horizon, 5.3'
 * at 10°, 1' at 45°), turned round exactly, denser in cold air; the low Sun's squash (0.84 with its bottom on the
 * horizon, nearly round by 5°) and the green image's lift over the red (about 10" at the horizon); how fast the Sun
 * sinks. Then pictures of the low Sun drawn from the textbook's outlines, one per colour, each lifted by its own
 * bending, limb-darkened, dimmed toward the bottom by the longer path through the air (more in green and blue), blurred
 * and noisy: {@link SunsetLook} must measure their squash and green rim as the textbook's, and a round Sun with no rim,
 * drawn at the same height, must measure round and rimless (it measures, it doesn't echo the textbook). The skyline
 * cutting the Sun: its height read against the Sun. Burnt white, and no Sun: refused, with why.
 * <p>
 * The green flash: the 5x's RAW crops of the last seconds of a sunset over a flat sea, drawn pixel by pixel through the
 * colour filters (the Sun sinking 12" a second, the seeing jittering it, the sky's and the sensor's noise), read by
 * {@link GreenFlash#measure} and judged by {@link GreenFlash#detect}: with the textbook's green image 10" above the
 * red, its last light turns green; with no colour split (a Sun sinking into a cloud bank) it doesn't, over many tries.
 * <p>
 * Usage: java com.brandon.nightsky.sim.SunsetTest
 */
public final class SunsetTest {
    static int failed;
    /** The Sun's radius (degrees) on a December evening. */
    static final double SEMI = 0.2717;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static String f(String fmt, Object... a) {
        return String.format(Locale.US, fmt, a);
    }

    public static void main(String[] args) {
        refraction();
        shapes();
        skyline();
        refusals();
        flash();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------

    static void refraction() {
        System.out.println("== the air's bending");
        check("Bennett at the horizon: 34.5'", Math.abs(Refraction.bennett(0) - 34.5) < 0.5, f("%.2f'", Refraction.bennett(0)));
        check("  at 10° up: 5.3'", Math.abs(Refraction.bennett(10) - 5.3) < 0.15, f("%.2f'", Refraction.bennett(10)));
        check("  at 45° up: 1.0'", Math.abs(Refraction.bennett(45) - 1.0) < 0.05, f("%.3f'", Refraction.bennett(45)));
        double worst = 0;
        for (double t = -1.5; t <= 30; t += 0.25) {
            double a = Refraction.trueToApparent(t, 1);
            worst = Math.max(worst, Math.abs(Refraction.apparentToTrue(a, 1) - t));
        }
        check("true to apparent and back, -1.5° to 30°: the same height", worst < 1e-6, f("worst %.1e°", worst));
        double cold = Refraction.factor(1030, -10), hot = Refraction.factor(1000, 30);
        check("cold dense air bends more, hot thin air less", cold > 1.05 && hot < 0.95, f("%.3f and %.3f of the standard", cold, hot));
        // the squash with the Sun's middle at these apparent heights (its bottom on the horizon first)
        double bottomOn = Refraction.apparentToTrue(0, 1) + SEMI;
        double s0 = Refraction.squash(bottomOn, SEMI, 1), s1 = Refraction.squash(Refraction.apparentToTrue(1, 1), SEMI, 1);
        double s2 = Refraction.squash(Refraction.apparentToTrue(2, 1), SEMI, 1), s5 = Refraction.squash(Refraction.apparentToTrue(5, 1), SEMI, 1);
        check("the squash with the Sun's bottom on the horizon: about 0.84", s0 > 0.82 && s0 < 0.86, f("%.3f", s0));
        check("  rounder as it climbs: 1°, 2°, 5° up", s0 < s1 && s1 < s2 && s2 < s5 && s1 > 0.87 && s1 < 0.92 && s2 > 0.91 && s2 < 0.95 && s5 > 0.965 && s5 < 0.99,
                f("%.3f, %.3f, %.3f", s1, s2, s5));
        double d0 = Refraction.dispersion(0, Refraction.GREEN_NM, Refraction.RED_NM, 1), d5 = Refraction.dispersion(5, Refraction.GREEN_NM, Refraction.RED_NM, 1);
        check("the green image over the red at the horizon: about 10\"", d0 > 8.5 && d0 < 11.5, f("%.2f\"", d0));
        check("  and a quarter of that at 5° up", d5 > 1.8 && d5 < 3.4, f("%.2f\"", d5));
        double eq = Refraction.sinkRate(0.0, 0.0, 90.0), mid = Refraction.sinkRate(40.0, 0.0, 90.0);
        check("the Sun sinks 15' a minute at the equator's equinox sunset, 11.5' at 40°", Math.abs(eq - 15) < 0.01 && Math.abs(mid - 11.49) < 0.05,
                f("%.2f', %.2f'", eq, mid));
    }

    // ------------------------------------------------------------------------------------------------
    // pictures of the low Sun

    /** Where a ray from (ox, oy) along (dx, dy) leaves a closed polygon (the farthest crossing; -1 none). */
    static double hit(double[] p, double ox, double oy, double dx, double dy) {
        int n = p.length / 2;
        double best = -1;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double ax = p[2 * j] - ox, ay = p[2 * j + 1] - oy, bx = p[2 * i] - ox, by = p[2 * i + 1] - oy;
            double ex = bx - ax, ey = by - ay, den = dx * ey - dy * ex;
            if (Math.abs(den) < 1e-12) continue;
            double t = (ax * ey - ay * ex) / den, u = (ax * dy - ay * dx) / den;
            if (u < 0 || u > 1 || t <= 0) continue;
            best = Math.max(best, t);
        }
        return best;
    }

    /** One colour's Sun: an outline (arcseconds round its own middle, y up), lifted by {@code lift}, drawn on the picture. */
    static final class Disk {
        final double[] line;
        final double ox, oy, top, bottom, lift;
        final double[] r = new double[3600];

        Disk(double[] line, double lift) {
            this.line = line;
            this.lift = lift;
            int n = line.length / 2;
            double sx = 0, sy = 0, t = -1e9, b = 1e9;
            for (int i = 0; i < n; i++) {
                sx += line[2 * i];
                sy += line[2 * i + 1];
                t = Math.max(t, line[2 * i + 1]);
                b = Math.min(b, line[2 * i + 1]);
            }
            ox = sx / n;
            oy = sy / n;
            top = t;
            bottom = b;
            for (int k = 0; k < 3600; k++) {
                double a = 2 * Math.PI * k / 3600;
                r[k] = hit(line, ox, oy, Math.cos(a), Math.sin(a));
            }
        }

        /** How much of a pixel (its middle at X, Y, arcseconds, y up; {@code sc} wide) is inside, and the limb's darkening there. */
        double[] at(double X, double Y, double sc, double limb) {
            double dx = X - ox, dy = Y - lift - oy, rho = Math.hypot(dx, dy);
            double a = Math.atan2(dy, dx);
            int k = (int) Math.round((a < 0 ? a + 2 * Math.PI : a) / (2 * Math.PI) * 3600) % 3600;
            double edge = r[k];
            double cover = Math.max(0, Math.min(1, 0.5 + (edge - rho) / sc));
            double q = Math.min(1, rho / edge);
            return new double[]{cover, 1 - limb * (1 - Math.sqrt(1 - q * q))};
        }
    }

    /** A Gaussian blur, rows then columns. */
    static void blur(float[] a, int w, int h, double sigma) {
        int rad = (int) Math.ceil(3 * sigma);
        double[] k = new double[2 * rad + 1];
        double s = 0;
        for (int i = -rad; i <= rad; i++) s += k[i + rad] = Math.exp(-i * i / (2 * sigma * sigma));
        for (int i = 0; i < k.length; i++) k[i] /= s;
        float[] t = new float[a.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = 0;
                for (int i = -rad; i <= rad; i++) v += k[i + rad] * a[y * w + Math.max(0, Math.min(w - 1, x + i))];
                t[y * w + x] = (float) v;
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = 0;
                for (int i = -rad; i <= rad; i++) v += k[i + rad] * t[Math.max(0, Math.min(h - 1, y + i)) * w + x];
                a[y * w + x] = (float) v;
            }
        }
    }

    static final int W = 400, H = 400;
    static final double SC = 8, CX = 200.3, CY = 205.7;

    /**
     * The picture of the Sun with its true middle {@code trueAlt} up, as the stack gives it (8" a pixel, linear, the sky's
     * up the picture's up): {r, g, b}. {@code rim} false draws each colour round, unrefracted, at the same place.
     * {@code groundApp}: the flat skyline's apparent height (NaN: none). {@code k}: the surface's level (1: well exposed).
     */
    static float[][] picture(double trueAlt, boolean bent, double groundApp, double k, long seed) {
        Random rnd = new Random(seed);
        double eyeApp = Refraction.trueToApparent(trueAlt, 1);
        double app = Math.max(0, eyeApp);
        double[] nms = {Refraction.RED_NM, Refraction.GREEN_NM, Refraction.BLUE_NM};
        // the disk's level, the sky's, the bottom's dimming against the top (magnitudes: the longer path through the air) and the limb's darkening
        double[] level = {0.62 * k, 0.38 * k, 0.16 * k}, sky = {0.05, 0.045, 0.05};
        double[] dim = {1.1 * Math.exp(-app / 1.2), 1.5 * Math.exp(-app / 1.2), 2.0 * Math.exp(-app / 1.2)}, limb = {0.45, 0.55, 0.65};
        float[][] out = new float[3][W * H];
        for (int c = 0; c < 3; c++) {
            Disk d;
            if (bent) {
                d = new Disk(Refraction.outline(trueAlt, SEMI, 1, nms[c], 720), (Refraction.trueToApparent(trueAlt, 1, nms[c]) - eyeApp) * 3600);
            } else {
                // high in the sky the outline is a circle: the same circle for every colour
                d = new Disk(Refraction.outline(60, SEMI, 1, Refraction.EYE_NM, 720), 0);
            }
            double groundY = Double.isNaN(groundApp) ? -1e9 : (groundApp - eyeApp) * 3600;
            float[] p = out[c];
            for (int j = 0; j < H; j++) {
                double Y = -(j + 0.5 - CY) * SC;
                for (int i = 0; i < W; i++) {
                    double X = (i + 0.5 - CX) * SC;
                    double[] a = d.at(X, Y, SC, limb[c]);
                    double v = sky[c];
                    if (a[0] > 0) {
                        double fall = Math.pow(10, -0.4 * dim[c] * (d.top + d.lift - Y) / Math.max(1, d.top - d.bottom));
                        v += a[0] * level[c] * a[1] * fall;
                    }
                    // the ground: dark, with the boundary pixel shared
                    double g = Math.max(0, Math.min(1, 0.5 + (groundY - Y) / SC));
                    p[j * W + i] = (float) (v * (1 - g) + 0.012 * g);
                }
            }
            blur(p, W, H, 1.3);
            for (int i = 0; i < p.length; i++) p[i] = (float) Math.min(1, Math.max(0, p[i] + 0.004 * rnd.nextGaussian()));
        }
        return out;
    }

    static SunsetLook.Result look(float[][] p, double trueAlt) {
        SunsetLook.Crop c = new SunsetLook.Crop(p[0], p[1], p[2], W, H, SC);
        c.trueAltDeg = trueAlt;
        c.semiDeg = SEMI;
        c.factor = 1;
        return SunsetLook.measure(c);
    }

    static void shapes() {
        System.out.println("== the low Sun's shape and green rim, measured");
        double[] apps = {0.35, 1, 2, 5};
        for (int i = 0; i < apps.length; i++) {
            double t = Refraction.apparentToTrue(apps[i], 1);
            SunsetLook.Result r = look(picture(t, true, Double.NaN, 1, 11 + i), t);
            System.out.println("    " + f("%.2f° up: ", apps[i]) + r);
            check(f("its middle %.2f° up: found, squashed as the textbook says", apps[i]), r.found && Math.abs(r.ratio - r.predictedRatio) < 0.006,
                    f("%.4f against %.4f", r.ratio, r.predictedRatio));
            check("  the green image above the red by the textbook's", Math.abs(r.greenRed - r.predictedGreenRed) < Math.max(1.5, 0.25 * r.predictedGreenRed),
                    f("%.2f\" against %.2f\"", r.greenRed, r.predictedGreenRed));
            check("  the blue above the green", r.blueRed > r.greenRed, f("%.2f\" over %.2f\"", r.blueRed, r.greenRed));
        }
        // a round Sun with no rim, said to be 0.35° up: it measures round and rimless, against the textbook's squash
        double t = Refraction.apparentToTrue(0.35, 1);
        SunsetLook.Result r = look(picture(t, false, Double.NaN, 1, 21), t);
        System.out.println("    round: " + r);
        check("a round Sun, no rim, at the same height: measured round (it measures, not echoes the textbook)", r.found && r.ratio > 0.985
                && r.predictedRatio < 0.87, f("%.4f against the textbook's %.4f", r.ratio, r.predictedRatio));
        check("  and no green rim", Math.abs(r.greenRed) < 1.5, f("%.2f\"", r.greenRed));
        String w = SunsetLook.squashWords(r, false);
        check("  and the words say it's rounder than the textbook's", !w.isEmpty(), w);
    }

    static void skyline() {
        System.out.println("== the skyline cutting the Sun");
        double t = Refraction.apparentToTrue(0.5, 1), eyeApp = Refraction.trueToApparent(t, 1);
        double ground = eyeApp - 0.12;
        SunsetLook.Result r = look(picture(t, true, ground, 1, 31), t);
        System.out.println("    " + r);
        check("the skyline seen and cutting the Sun", r.found && r.horizonInView && r.horizonCuts, "");
        check("  its height read against the Sun's", Math.abs(r.horizonAltDeg - ground) < 0.01, f("%.4f° against %.4f°", r.horizonAltDeg, ground));
        // the share of the Sun above the skyline, the eye's outline cut by it
        Disk d = new Disk(Refraction.outline(t, SEMI, 1, Refraction.EYE_NM, 720), 0);
        double gy = (ground - eyeApp) * 3600, all = 0, above = 0;
        for (double y = -1200; y <= 1200; y += 2) {
            for (double x = -1200; x <= 1200; x += 2) {
                if (d.at(x, y, 2, 0)[0] < 0.5) continue;
                all++;
                if (y > gy) above++;
            }
        }
        check("  the share of the Sun above it", Math.abs(r.visibleFraction - above / all) < 0.05, f("%.3f against %.3f", r.visibleFraction, above / all));
        check("  and the shape still measured from the rays above it", !Double.isNaN(r.ratio) && Math.abs(r.ratio - r.predictedRatio) < 0.01,
                f("%.4f against %.4f", r.ratio, r.predictedRatio));
    }

    static void refusals() {
        System.out.println("== refused, with why");
        double t = Refraction.apparentToTrue(1, 1);
        SunsetLook.Result white = look(picture(t, true, Double.NaN, 3, 41), t);
        check("a Sun burnt white isn't measured: it needs a shorter exposure", white.found && white.whyNot.contains("burnt white"), white.whyNot);
        float[][] sky = picture(t, true, Double.NaN, 0, 42);
        SunsetLook.Result none = look(sky, t);
        check("no Sun in the picture: said so", !none.found && none.whyNot.contains("No Sun"), none.whyNot);
    }

    // ------------------------------------------------------------------------------------------------
    // the green flash

    static final int FW = 96, FH = 64, SKYLINE = 40;
    /** The 5x's RAW pixel (arcseconds), the Sun's half-width and half-height at the horizon, the sink (arcseconds a second), frames a second. */
    static final double PX = 16, SA = 978, SB = 822, SINK = 12, FPS = 30;

    /**
     * The last seconds of a sunset over a flat sea: RAW frames for {@code durS} seconds, the red image's top
     * {@code fromS} seconds of sinking above the sea at the start; the green's {@code gr} arcseconds above the red's,
     * the blue's {@code br}.
     */
    static List<MoonStack.Frame> sunset(double gr, double br, double fromS, double durS, Random rnd, SensorSpec spec) {
        List<MoonStack.Frame> out = new ArrayList<MoonStack.Frame>();
        double[] level = {0.5, 0.28, 0.08}, sky = {0.06, 0.05, 0.05};
        double range = spec.white - spec.black[0];
        int n = (int) Math.round(durS * FPS);
        for (int fi = 0; fi < n; fi++) {
            double t = fi / FPS;
            // the seeing's jitter, a few arcseconds
            double jit = 2.5 * rnd.nextGaussian();
            double[] top = {SINK * (fromS - t) + jit, SINK * (fromS - t) + jit + gr, SINK * (fromS - t) + jit + br};
            // each colour's light through the lens (its blur: the telephoto's optics and the low air's seeing, 0.8 px), then the colour grid
            float[][] plane = new float[3][FW * FH];
            for (int c = 0; c < 3; c++) {
                for (int y = 0; y < FH; y++) {
                    for (int x = 0; x < FW; x++) {
                        double v;
                        if (y >= SKYLINE) v = 0.01;
                        else {
                            double lit = 0;
                            for (int sy = 0; sy < 4; sy++) {
                                for (int sx = 0; sx < 4; sx++) {
                                    double X = (x + (sx + 0.5) / 4 - FW / 2.0) * PX, Y = (SKYLINE - y - (sy + 0.5) / 4) * PX;
                                    if (Y < top[c] - SB * X * X / (2 * SA * SA)) lit++;
                                }
                            }
                            v = sky[c] + level[c] * lit / 16;
                        }
                        plane[c][y * FW + x] = (float) v;
                    }
                }
                blur(plane[c], FW, FH, 0.8);
            }
            short[] raw = new short[FW * FH];
            for (int y = 0; y < FH; y++) {
                for (int x = 0; x < FW; x++) {
                    int c = spec.cfa[((y & 1) << 1) | (x & 1)];
                    double dn = spec.black[0] + plane[c][y * FW + x] * range + 3 * rnd.nextGaussian();
                    raw[y * FW + x] = (short) Math.max(0, Math.min(spec.white, Math.round(dn)));
                }
            }
            out.add(new MoonStack.Frame(raw, FW, FH, 0, 0, Math.round(t * 1e9)));
        }
        return out;
    }

    static GreenFlash.Result watch(List<MoonStack.Frame> frames, SensorSpec spec) {
        List<GreenFlash.Sample> s = new ArrayList<GreenFlash.Sample>();
        for (MoonStack.Frame f : frames) s.add(GreenFlash.measure(f, spec));
        return GreenFlash.detect(s);
    }

    static void flash() {
        System.out.println("== the green flash, in the 5x's RAW frames");
        SensorSpec spec = new SensorSpec();
        Random rnd = new Random(7);
        // one frame read: the light's colour as drawn (a sliver 40" thick: red and green both well lit)
        List<MoonStack.Frame> one = sunset(0, 0, 40 / SINK, 1 / FPS, rnd, spec);
        GreenFlash.Sample s = GreenFlash.measure(one.get(0), spec);
        check("a frame read: the Sun's cells found, its colour as drawn (0.56 green over red)", s.cells > 0 && Math.abs(s.gr - 0.56) < 0.03 && s.snr() > 20,
                s.toString());
        GreenFlash.Sample sea = GreenFlash.measure(sunset(0, 0, -5, 1 / FPS, rnd, spec).get(0), spec);
        check("  and no Sun, no light", sea.snr() < GreenFlash.LIGHT, sea.toString());
        // the textbook's rim (10" at the horizon) against none, many times
        double gr = Refraction.dispersion(0, Refraction.GREEN_NM, Refraction.RED_NM, 1), br = Refraction.dispersion(0, Refraction.BLUE_NM, Refraction.RED_NM, 1);
        int tries = 12, flashRim = 0, greenerRim = 0, seenRim = 0, flashNone = 0, greenerNone = 0, seenNone = 0, lastOk = 0;
        GreenFlash.Result example = null;
        for (int k = 0; k < tries; k++) {
            GreenFlash.Result a = watch(sunset(gr, br, 4, 5.5, rnd, spec), spec);
            if (a.flash) flashRim++;
            if (a.greener) greenerRim++;
            if (a.lastSeen) seenRim++;
            // the last light: after the red image has set (4 s in), before the green one's top does (its lift later); the
            // faintest sliver of green is lost in the noise a little before that
            double end = 4 + gr / SINK, last = a.lastNs / 1e9;
            if (last > 4 - 0.1 && last < end + 0.1) lastOk++;
            else System.out.println(f("    last light at %.2f s: the red image set at 4.00 s, the green at %.2f s", last, end));
            if (k == 0) example = a;
            GreenFlash.Result b = watch(sunset(0, 0, 4, 5.5, rnd, spec), spec);
            if (b.flash) flashNone++;
            if (b.flash || b.greener) System.out.println("    no split: " + b);
            if (b.greener) greenerNone++;
            if (b.lastSeen) seenNone++;
        }
        System.out.println("    " + example.words);
        check(f("the textbook's rim (%.1f\"): the last light seen going", gr), seenRim == tries && seenNone == tries, f("%d and %d of %d", seenRim, seenNone, tries));
        check("  its last light after the red image had set, before the green one did", lastOk >= tries - 1, f("%d of %d", lastOk, tries));
        check("  its last light greener", greenerRim >= tries - 1, f("%d of %d", greenerRim, tries));
        check("  and a green flash", flashRim >= tries - 2, f("%d of %d", flashRim, tries));
        check("no colour split (into a cloud bank): no green flash", flashNone == 0, f("%d of %d", flashNone, tries));
        check("  and seldom even greener by chance", greenerNone <= tries / 4, f("%d of %d", greenerNone, tries));
        // stopped too soon, and too few frames
        GreenFlash.Result early = watch(sunset(gr, br, 4, 2, rnd, spec), spec);
        check("the watch stopped while the Sun was still up: its going not seen", !early.lastSeen, early.words);
        GreenFlash.Result few = watch(sunset(gr, br, 0.2, 0.2, rnd, spec), spec);
        check("too few frames: said so", few.words.startsWith("Too few frames"), few.words);
    }
}
