package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Whether the camera's picture really shows a halo, a sundog or a rainbow (3.7, the Halo & Rainbow Hunter). Each
 * pixel is a direction on the sky (from the phone's sensors, put right by the Sun itself when it is in the picture),
 * so each pixel's angle from the Sun, and from the antisolar point, is known, and the sky can be measured in rings
 * round them:
 * <ul>
 * <li>a halo is a ring brighter than the sky's smooth fall-off from the Sun, with darker sky just inside it (no light
 * is bent by less than 22°): the ring's brightness against a smooth curve fitted inside and outside it, less the
 * band just inside, and in how many of twelve sectors round the Sun it shows;</li>
 * <li>a sundog, the circumzenithal arc: a patch brighter than the sky at the same distance from the Sun either side
 * of it (which cancels the fall-off);</li>
 * <li>a rainbow: a ring round the antisolar point with its colours in order, red outside (the colour index climbs
 * outward across the band), the second bow the other way round.</li>
 * </ul>
 * The picture is an ordinary camera frame (sRGB, made linear first). Pixels that are clipped, or much darker than the
 * sky at their distance from the Sun (a roof, a tree), are left out of the medians.
 */
public final class HaloFinder {
    private HaloFinder() {}

    static final double DEG = Math.PI / 180;
    /** Ring bins (degrees wide) out to 180° from the Sun. */
    public static final double BIN = 0.5;
    static final int BINS = (int) (180 / BIN);
    /** The fewest samples for a ring bin to count, and for a patch. */
    static final int MIN_BIN = 20, MIN_PATCH = 12;
    /** Seen: a halo's ring over its inside, a sundog's or arc's patch over its sides, a rainbow's ring over the curve. */
    public static final double HALO_EDGE = 0.05, HALO_PEAK = 0.02, HALO46_EDGE = 0.035, DOG = 0.10, ARC = 0.08, BOW = 0.04, BOW_COLOUR = 0.004;

    /** A frame's pixel as a direction on the sky. */
    public interface Sky {
        /** The direction (east-north-up unit vector) of the frame's pixel (x, y), or null. */
        double[] dir(double x, double y);
    }

    /** One feature's measurement. */
    public static final class Seen {
        public final String id, name;
        /** Enough of it in the picture to measure. */
        public boolean inFrame;
        public boolean seen;
        /** Its brightness over what's round it (0.1: 10% brighter), and for a halo the share of its ring that shows. */
        public double contrast = Double.NaN, share = Double.NaN;
        /** A rainbow's colour order: the colour index's climb outward (per degree; positive: red outside). */
        public double colour = Double.NaN;

        Seen(String id, String name) {
            this.id = id;
            this.name = name;
        }

        /** "22° halo: 7% brighter than the sky inside it, round 9 of 12 parts of the ring." */
        public String words() {
            if (!inFrame) return name + ": not in the picture";
            String c = Double.isNaN(contrast) ? "" : String.format(Locale.US, "%+.0f%%", 100 * contrast);
            String s = !Double.isNaN(share) ? String.format(Locale.US, ", %.0f%% of the ring", 100 * share) : "";
            return String.format(Locale.US, "%s: %s (%s%s)", name, seen ? "seen" : "not seen", c, s);
        }
    }

    /** All of it, for one frame. */
    public static final class Report {
        public final List<Seen> all = new ArrayList<Seen>();
        /** The sky's brightness in rings out from the Sun (linear, median; NaN where too few samples), every {@link #BIN}°. */
        public double[] profile, colour;
        public int samples;

        public Seen get(String id) {
            for (Seen s : all) if (s.id.equals(id)) return s;
            return null;
        }

        /** The ids seen. */
        public List<String> seenIds() {
            List<String> out = new ArrayList<String>();
            for (Seen s : all) if (s.seen) out.add(s.id);
            return out;
        }
    }

    /** sRGB (0..255) to linear light. */
    static final float[] LIN = new float[256];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LIN[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    /**
     * Measures a frame ({@code argb}, {@code w} x {@code h}) for the features of the Sun at {@code sun} (east-north-up),
     * with {@code sky} saying where each pixel looks.
     */
    public static Report check(int[] argb, int w, int h, Sky sky, double[] sun) {
        Report rep = new Report();
        List<HaloOptics.Feature> fs = HaloOptics.features(sun);
        double sunAlt = Math.asin(Math.max(-1, Math.min(1, sun[2]))) / DEG;
        int step = Math.max(1, Math.min(w, h) / 200);
        int nx = (w + step - 1) / step, ny = (h + step - 1) / step;
        int n = nx * ny;
        // every sample: its angle from the Sun, its light, its colour, its direction
        float[] th = new float[n], Y = new float[n], C = new float[n];
        float[][] dir = new float[n][];
        int k = 0;
        for (int y = step / 2; y < h; y += step) {
            for (int x = step / 2; x < w; x += step) {
                int p = argb[y * w + x];
                int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                double[] d = sky.dir(x + 0.5, y + 0.5);
                if (d == null || r >= 250 || g >= 250 || b >= 250 || d[2] < -0.02) continue;
                double lr = LIN[r], lg = LIN[g], lb = LIN[b];
                double yy = 0.2126 * lr + 0.7152 * lg + 0.0722 * lb;
                if (yy <= 1e-4) continue;
                th[k] = (float) HaloOptics.angle(d, sun);
                Y[k] = (float) yy;
                C[k] = (float) ((lr - lb) / (lr + lb + 1e-6));
                dir[k] = new float[]{(float) d[0], (float) d[1], (float) d[2]};
                k++;
            }
        }
        n = k;
        rep.samples = n;
        // the rings' medians, then the dark things (roofs, trees) left out: under 55% of their ring's median
        rep.profile = ringMedian(th, Y, n, null);
        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) {
            int b = (int) (th[i] / BIN);
            double m = b < BINS ? rep.profile[b] : Double.NaN;
            keep[i] = Double.isNaN(m) || Y[i] >= 0.55 * m;
        }
        rep.profile = ringMedian(th, Y, n, keep);
        rep.colour = ringMedian(th, C, n, keep);
        for (HaloOptics.Feature f : fs) {
            Seen s = new Seen(f.id, f.name);
            rep.all.add(s);
            if (!f.possible) continue;
            if ("halo22".equals(f.id)) halo(rep, s, th, Y, dir, keep, n, sun, HaloOptics.HALO22, HALO_EDGE);
            else if ("halo46".equals(f.id)) halo(rep, s, th, Y, dir, keep, n, sun, HaloOptics.HALO46, HALO46_EDGE);
            else if (f.id.startsWith("sundog")) sundog(s, f, th, Y, dir, keep, n, sun);
            else if ("cza".equals(f.id) || "cha".equals(f.id)) arc(s, f, Y, dir, keep, n, sunAlt);
            else if ("rainbow".equals(f.id)) bow(rep, s, true);
            else if ("rainbow2".equals(f.id)) bow(rep, s, false);
        }
        return rep;
    }

    static double[] ringMedian(float[] th, float[] v, int n, boolean[] keep) {
        int[] cnt = new int[BINS];
        for (int i = 0; i < n; i++) {
            int b = (int) (th[i] / BIN);
            if (b < BINS && (keep == null || keep[i])) cnt[b]++;
        }
        float[][] vals = new float[BINS][];
        for (int b = 0; b < BINS; b++) vals[b] = new float[cnt[b]];
        Arrays.fill(cnt, 0);
        for (int i = 0; i < n; i++) {
            int b = (int) (th[i] / BIN);
            if (b < BINS && (keep == null || keep[i])) vals[b][cnt[b]++] = v[i];
        }
        double[] out = new double[BINS];
        for (int b = 0; b < BINS; b++) {
            if (cnt[b] < MIN_BIN) {
                out[b] = Double.NaN;
                continue;
            }
            Arrays.sort(vals[b]);
            out[b] = vals[b][cnt[b] / 2];
        }
        return out;
    }

    /** A smooth curve (a quadratic in the log of the angle, of the log of the light) through the bins in the ranges given. */
    static double[] fit(double[] prof, double[][] ranges) {
        double[][] m = new double[3][4];
        int used = 0;
        for (double[] rg : ranges) {
            for (int b = (int) Math.ceil(rg[0] / BIN); b * BIN + BIN <= rg[1] + 1e-9 && b < BINS; b++) {
                if (Double.isNaN(prof[b]) || prof[b] <= 0) continue;
                double x = Math.log((b + 0.5) * BIN), y = Math.log(prof[b]);
                double[] f = {1, x, x * x};
                for (int i = 0; i < 3; i++) {
                    for (int j = 0; j < 3; j++) m[i][j] += f[i] * f[j];
                    m[i][3] += f[i] * y;
                }
                used++;
            }
        }
        if (used < 6) return null;
        return SunSpots.solve3(m);
    }

    static double curve(double[] c, double thDeg) {
        double x = Math.log(thDeg);
        return Math.exp(c[0] + c[1] * x + c[2] * x * x);
    }

    /** The profile's mean over a range of angles against a curve (ratio - 1); NaN if no bins there. */
    static double over(double[] prof, double[] c, double a, double b) {
        double s = 0;
        int n = 0;
        for (int i = (int) Math.ceil(a / BIN); i * BIN + BIN <= b + 1e-9 && i < BINS; i++) {
            if (Double.isNaN(prof[i])) continue;
            s += prof[i] / curve(c, (i + 0.5) * BIN);
            n++;
        }
        return n == 0 ? Double.NaN : s / n - 1;
    }

    /** A halo of radius {@code rad}: its ring against the fall-off, less the band inside it; and round how much of the ring. */
    static void halo(Report rep, Seen s, float[] th, float[] Y, float[][] dir, boolean[] keep, int n, double[] sun, double rad, double edge) {
        double[] c = fit(rep.profile, new double[][]{{rad - 8.5, rad - 2.5}, {rad + 3.5, rad + 10.5}});
        if (c == null) return;
        double peak = over(rep.profile, c, rad, rad + 1.5), inside = over(rep.profile, c, rad - 2.5, rad - 0.5);
        if (Double.isNaN(peak) || Double.isNaN(inside)) return;
        s.inFrame = true;
        s.contrast = peak - inside;
        // the ring's twelve sectors round the Sun (from the zenith's way, clockwise as seen looking at the Sun)
        double[] u = HaloOptics.perp(sun), w = HaloOptics.cross(sun, u);
        double[] in = new double[12], on = new double[12];
        int[] nIn = new int[12], nOn = new int[12];
        for (int i = 0; i < n; i++) {
            if (!keep[i]) continue;
            double t = th[i];
            boolean ring = t >= rad && t < rad + 1.5, inner = t >= rad - 2.5 && t < rad - 0.5;
            if (!ring && !inner) continue;
            float[] d = dir[i];
            double a = Math.atan2(d[0] * w[0] + d[1] * w[1] + d[2] * w[2], d[0] * u[0] + d[1] * u[1] + d[2] * u[2]);
            int sct = (int) Math.floor((a / (2 * Math.PI) + 1) * 12) % 12;
            double rel = Y[i] / curve(c, t);
            if (ring) {
                on[sct] += rel;
                nOn[sct]++;
            } else {
                in[sct] += rel;
                nIn[sct]++;
            }
        }
        int have = 0, show = 0;
        for (int k = 0; k < 12; k++) {
            if (nOn[k] < 6 || nIn[k] < 6) continue;
            have++;
            if (on[k] / nOn[k] - in[k] / nIn[k] > edge * 0.7) show++;
        }
        s.share = have == 0 ? Double.NaN : show / (double) have;
        s.seen = s.contrast > edge && peak > HALO_PEAK && have >= 2 && show * 3 >= have;
    }

    /** The mean light within {@code radDeg} of a direction; NaN if too few samples. */
    static double patch(float[] Y, float[][] dir, boolean[] keep, int n, double[] at, double radDeg) {
        double cr = Math.cos(radDeg * DEG), s = 0;
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (!keep[i]) continue;
            float[] d = dir[i];
            if (d[0] * at[0] + d[1] * at[1] + d[2] * at[2] < cr) continue;
            s += Y[i];
            k++;
        }
        return k < MIN_PATCH ? Double.NaN : s / k;
    }

    /** A direction turned about {@code axis} by {@code deg}. */
    static double[] turn(double[] v, double[] axis, double deg) {
        double a = deg * DEG, c = Math.cos(a), s = Math.sin(a);
        double dot = v[0] * axis[0] + v[1] * axis[1] + v[2] * axis[2];
        double[] x = HaloOptics.cross(axis, v);
        return new double[]{v[0] * c + x[0] * s + axis[0] * dot * (1 - c), v[1] * c + x[1] * s + axis[1] * dot * (1 - c),
                v[2] * c + x[2] * s + axis[2] * dot * (1 - c)};
    }

    /** A sundog: its patch over the sky at the same distance from the Sun, turned 9° up and down the ring from it. */
    static void sundog(Seen s, HaloOptics.Feature f, float[] th, float[] Y, float[][] dir, boolean[] keep, int n, double[] sun) {
        if (f.spot == null) return;
        double on = patch(Y, dir, keep, n, f.spot, 1.3);
        double a = patch(Y, dir, keep, n, turn(f.spot, sun, 9), 1.3), b = patch(Y, dir, keep, n, turn(f.spot, sun, -9), 1.3);
        if (Double.isNaN(on) || Double.isNaN(a) && Double.isNaN(b)) return;
        double ref = Double.isNaN(a) ? b : Double.isNaN(b) ? a : (a + b) / 2;
        s.inFrame = true;
        s.contrast = on / ref - 1;
        s.seen = s.contrast > DOG;
    }

    /** An arc: its patch in the Sun's direction over the sky 4° above and below it. */
    static void arc(Seen s, HaloOptics.Feature f, float[] Y, float[][] dir, boolean[] keep, int n, double sunAlt) {
        if (f.spot == null) return;
        double alt = Math.asin(Math.max(-1, Math.min(1, f.spot[2]))) / DEG, az = Math.atan2(f.spot[0], f.spot[1]) / DEG;
        double on = patch(Y, dir, keep, n, f.spot, 1.2);
        double a = patch(Y, dir, keep, n, HaloOptics.enu(alt + 4, az), 1.2), b = patch(Y, dir, keep, n, HaloOptics.enu(alt - 4, az), 1.2);
        if (Double.isNaN(on) || Double.isNaN(a) && Double.isNaN(b)) return;
        double ref = Double.isNaN(a) ? b : Double.isNaN(b) ? a : (a + b) / 2;
        s.inFrame = true;
        s.contrast = on / ref - 1;
        s.seen = s.contrast > ARC;
    }

    /**
     * A rainbow at {@code thSun} degrees from the Sun ({@code 180 - its radius}): its band over a smooth curve either side,
     * and its colours' order (red outward from the antisolar point: the colour index falls with the angle from the Sun
     * for the main bow, climbs for the second).
     */
    /**
     * A rainbow: its band (red to violet, as water bends them: 40.6° to 42.4° from the shadow of your head for the first
     * bow, 50.4° to 53.6° for the second), widened by half the Sun's width, over the sky either side; and its colours'
     * order across the band (red outside on the first bow, inside on the second).
     */
    static void bow(Report rep, Seen s, boolean main) {
        int k = main ? 1 : 2;
        double red = HaloOptics.rainbow(k, HaloOptics.WATER_RED), violet = HaloOptics.rainbow(k, HaloOptics.WATER_VIOLET);
        // in degrees from the Sun, as the profile is kept
        double a = 180 - Math.max(red, violet) - 0.25, b = 180 - Math.min(red, violet) + 0.25;
        double[] c = fit(rep.profile, new double[][]{{a - 6, a - 1.5}, {b + 1.5, b + 6}});
        if (c == null) return;
        double band = over(rep.profile, c, a, b);
        if (Double.isNaN(band)) return;
        s.inFrame = true;
        s.contrast = band;
        // the colour index's slope across the band, per degree outward from the antisolar point
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        for (int i = (int) Math.ceil(a / BIN); (i + 1) * BIN <= b + 1e-9 && i < BINS; i++) {
            if (Double.isNaN(rep.colour[i])) continue;
            double x = 180 - (i + 0.5) * BIN, y = rep.colour[i];
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
            n++;
        }
        if (n >= 3) {
            double slope = (n * sxy - sx * sy) / (n * sxx - sx * sx);
            s.colour = main ? slope : -slope;
        }
        boolean ordered = !Double.isNaN(s.colour) && s.colour > BOW_COLOUR;
        s.seen = band > BOW && ordered || band > 2.5 * BOW;
    }

    // ------------------------------------------------------------------------------------------------
    // the Sun lock (3.7): the burnt-white Sun in the picture puts the compass right

    /**
     * The Sun in a frame: the middle of its burnt-white blob {x, y, pixels}, or null if there's no blob or it isn't small
     * and round enough to be the Sun (a white cloud, the sky burnt out).
     */
    public static double[] sunBlob(int[] argb, int w, int h) {
        long n = 0;
        double sx = 0, sy = 0, sxx = 0, syy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                if (((c >> 16) & 255) < 250 || ((c >> 8) & 255) < 250 || (c & 255) < 245) continue;
                n++;
                sx += x;
                sy += y;
                sxx += (double) x * x;
                syy += (double) y * y;
            }
        }
        if (n < 6 || n > 0.03 * w * h) return null;
        double mx = sx / n, my = sy / n;
        double rms = Math.sqrt(Math.max(0, sxx / n - mx * mx + syy / n - my * my));
        // a disk of n pixels has an rms radius of sqrt(n / (2 pi)); a blob much more spread out than that isn't the Sun
        if (rms > 2.5 * Math.sqrt(n / (2 * Math.PI)) + 2 || rms > 0.08 * Math.min(w, h)) return null;
        return new double[]{mx, my, n};
    }

    /** The turn (row-major 3 x 3) that takes unit direction {@code a} onto {@code b} about the axis square to both. */
    public static double[] turnBetween(double[] a, double[] b) {
        double cx = a[1] * b[2] - a[2] * b[1], cy = a[2] * b[0] - a[0] * b[2], cz = a[0] * b[1] - a[1] * b[0];
        double s = Math.sqrt(cx * cx + cy * cy + cz * cz), c = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        if (s < 1e-12) return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        double kx = cx / s, ky = cy / s, kz = cz / s, t = 1 - c;
        return new double[]{
                c + kx * kx * t, kx * ky * t - kz * s, kx * kz * t + ky * s,
                ky * kx * t + kz * s, c + ky * ky * t, ky * kz * t - kx * s,
                kz * kx * t - ky * s, kz * ky * t + kx * s, c + kz * kz * t};
    }
}
