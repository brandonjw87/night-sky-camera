package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The green flash (3.9, the Sunset Lab): the last seconds of the setting Sun, frame by frame from the 5x's RAW crops
 * ({@link com.brandon.nightsky.processing.MoonStack.Frame}, kept by the camera's watch at one fixed exposure).
 * <p>
 * Why it happens: the air bends green light a little more than red (its refractivity at 540 nm is about 1% above that
 * at 610 nm), so near the horizon the green image of the Sun stands about 10 arcseconds above the red one. The setting
 * Sun sinks some 10 to 15 arcseconds a second, so in its last second the red image has set while the green one's top
 * still shows: the last light turns green. (Blue would show too, but the long path through the air has scattered it
 * away.) Usually that sliver is too thin and faint for the eye; a mirage over warm sea or cold air can stretch it into
 * a flash of a second or two. The camera doesn't need the mirage: the sliver's surface is as bright as the disk's, so
 * at the exposure set for the disk its colour can be read until it's gone.
 * <p>
 * How it's read: each 2x2 colour block (cell) of the crop, white-balanced, against the sky (the brighter quarter of the
 * crop's border, since the ground below the skyline is dark) and the sky's noise. The Sun's cells are the ones well
 * above both, and a cell all round them that isn't darker than the sky (so the faint edges count in every colour alike,
 * and the ground under the skyline doesn't); its light is their sum in
 * each colour, its colour green over red. The green is the one in the red's rows: a sliver's edges run along the rows,
 * and a sliver a pixel or two thick lights the red's rows and the rows between unequally, which the other green (in
 * the blue's rows) would read as a change of colour. The last light is the last frame with
 * that light well above its noise; the colour is compared with the same Sun's 1 to 3 seconds before, so the air's
 * reddening and the camera's own colour cancel. Greener by {@link #GREENER} times at the end is the green rim's light;
 * {@link #FLASH} times in {@link #FLASH_FRAMES} frames in a row is a green flash.
 */
public final class GreenFlash {
    private GreenFlash() {}

    /** A cell is the Sun's when it's this many times the sky's noise above the sky, and at least this share of the range. */
    public static final double SIGMA = 6, MIN_LEVEL = 0.008;
    /** The Sun is in a frame while its light is this many times its noise; its colour is read while it's this many. */
    public static final double LIGHT = 5, COLOUR_LIGHT = 8;
    /** Frames with no light after the last for the Sun to count as gone (a fifth of a second at 30 a second). */
    public static final int GONE = 6;
    /** The colour's baseline: from this long before the last light (s) to this long. */
    public static final double BASE_FROM_S = 3.0, BASE_TO_S = 1.0;
    /** The end: the last this long before the last light (s). */
    public static final double END_S = 1.0;
    /** Green over red this many times the baseline: greener; this many, in this many frames in a row: a green flash. */
    public static final double GREENER = 1.3, FLASH = 1.8;
    public static final int FLASH_FRAMES = 2;
    /** More of the Sun than this burnt white and its colour isn't read. */
    public static final double MAX_WHITE = 0.05;
    /** The border the sky is read from (a share of the crop's side). */
    static final double BORDER = 0.08;

    /** One frame's Sun. */
    public static final class Sample {
        public long tNs;
        /** The Sun's light above the sky in red, green and blue (white-balanced, the range's units summed over its cells), and the noise of its green and red together. */
        public double r, g, b, noise;
        /** The Sun's cells (2x2 colour blocks), and the share of them burnt white. */
        public int cells;
        public double white;
        /** The brightest cell's level (share of the range) and the sky's (green). */
        public double peak, sky;
        /** Green over red (NaN without light). */
        public double gr = Double.NaN;

        /** Its light (green and red together) over its noise. */
        public double snr() {
            return noise > 0 ? (g + r) / noise : 0;
        }

        public String toString() {
            return String.format(Locale.US, "t %.3f s, cells %d, light %.4f/%.4f/%.4f, snr %.1f, G/R %.3f, white %.3f, peak %.3f, sky %.4f",
                    tNs / 1e9, cells, r, g, b, snr(), gr, white, peak, sky);
        }
    }

    /** Reads one frame. */
    public static Sample measure(MoonStack.Frame f, SensorSpec spec) {
        Sample s = new Sample();
        s.tNs = f.tNs;
        int ox = f.x0 & 1, oy = f.y0 & 1;
        int cw = (f.w - ox) / 2, ch = (f.h - oy) / 2;
        if (cw < 4 || ch < 4) return s;
        double range = Math.max(1, spec.white - spec.black[0]);
        double[] wb = new double[3];
        for (int c = 0; c < 3; c++) wb[c] = 1 / Math.max(0.05, spec.camNeutral[c]);
        // the green in the red's row (both greens if the colour grid has none there)
        int posR = 0, posG = -1;
        for (int p = 0; p < 4; p++) if (spec.cfa[p] == 0) posR = p;
        for (int p = 0; p < 4; p++) if (spec.cfa[p] == 1 && (p >> 1) == (posR >> 1)) posG = p;
        int n = cw * ch;
        float[] R = new float[n], G = new float[n], B = new float[n];
        boolean[] burnt = new boolean[n];
        double whiteAt = spec.white - 0.02 * range;
        double[] sum = new double[3];
        int[] cnt = new int[3];
        for (int j = 0; j < ch; j++) {
            for (int i = 0; i < cw; i++) {
                sum[0] = sum[1] = sum[2] = 0;
                cnt[0] = cnt[1] = cnt[2] = 0;
                boolean bw = false;
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        int x = ox + 2 * i + dx, y = oy + 2 * j + dy;
                        int pos = (((y + f.y0) & 1) << 1) | ((x + f.x0) & 1);
                        int v = f.raw[y * f.w + x] & 0xFFFF;
                        if (v >= whiteAt) bw = true;
                        int c = spec.cfa[pos];
                        if (c == 1 && posG >= 0 && pos != posG) continue;
                        sum[c] += (v - spec.black[pos]) / range;
                        cnt[c]++;
                    }
                }
                int k = j * cw + i;
                R[k] = (float) (cnt[0] > 0 ? sum[0] / cnt[0] * wb[0] : 0);
                G[k] = (float) (cnt[1] > 0 ? sum[1] / cnt[1] * wb[1] : 0);
                B[k] = (float) (cnt[2] > 0 ? sum[2] / cnt[2] * wb[2] : 0);
                burnt[k] = bw;
            }
        }
        // the sky: the brighter quarter of the border (the ground below the skyline is dark), and its noise
        int bx = Math.max(1, (int) Math.round(cw * BORDER)), by = Math.max(1, (int) Math.round(ch * BORDER));
        List<Integer> ring = new ArrayList<Integer>();
        for (int j = 0; j < ch; j++) {
            for (int i = 0; i < cw; i++) if (i < bx || j < by || i >= cw - bx || j >= ch - by) ring.add(j * cw + i);
        }
        double[] skyR = skyOf(R, ring), skyG = skyOf(G, ring), skyB = skyOf(B, ring);
        s.sky = skyG[0];
        double sigma = Math.max(1e-5, Math.hypot(skyR[1], skyG[1]));
        double cut = Math.max(SIGMA * sigma, MIN_LEVEL);
        double peak = 0;
        int burntCells = 0, sunCells = 0;
        boolean[] sun = new boolean[n];
        for (int k = 0; k < n; k++) {
            peak = Math.max(peak, Math.max(R[k], G[k]));
            if (R[k] - skyR[0] + G[k] - skyG[0] <= cut) continue;
            sun[k] = true;
            sunCells++;
            if (burnt[k]) burntCells++;
        }
        // the Sun's cells and a cell all round them
        for (int j = 0; j < ch; j++) {
            for (int i = 0; i < cw; i++) {
                boolean in = false;
                for (int dj = -1; dj <= 1 && !in; dj++) {
                    for (int di = -1; di <= 1 && !in; di++) {
                        int jj = j + dj, ii = i + di;
                        in = jj >= 0 && jj < ch && ii >= 0 && ii < cw && sun[jj * cw + ii];
                    }
                }
                int k = j * cw + i;
                // not a cell clearly darker than the sky: the ground under the skyline
                if (!in || !sun[k] && R[k] - skyR[0] + G[k] - skyG[0] < -3 * sigma) continue;
                s.cells++;
                s.r += R[k] - skyR[0];
                s.g += G[k] - skyG[0];
                s.b += B[k] - skyB[0];
            }
        }
        s.peak = peak;
        s.noise = sigma * Math.sqrt(Math.max(1, s.cells));
        if (sunCells > 0) s.white = burntCells / (double) sunCells;
        if (s.cells > 0 && s.r > 0 && s.g > 0) s.gr = s.g / s.r;
        return s;
    }

    /** {level, noise} of a colour over the ring: the 75th percentile, and the spread of the upper half (1.48 times its median deviation). */
    static double[] skyOf(float[] v, List<Integer> ring) {
        int m = ring.size();
        if (m == 0) return new double[]{0, 0};
        double[] a = new double[m];
        for (int i = 0; i < m; i++) a[i] = v[ring.get(i)];
        Arrays.sort(a);
        double level = a[Math.min(m - 1, (int) (0.75 * m))];
        int from = m / 2;
        double med = a[Math.min(m - 1, from + (m - from) / 2)];
        double[] dev = new double[m - from];
        for (int i = from; i < m; i++) dev[i - from] = Math.abs(a[i] - med);
        Arrays.sort(dev);
        double mad = dev.length > 0 ? dev[dev.length / 2] : 0;
        return new double[]{level, 1.4826 * mad};
    }

    /** What the watch saw. */
    public static final class Result {
        /** The Sun was seen to go (no light for {@link #GONE} frames after its last). */
        public boolean lastSeen;
        /** The last light turned greener ({@link #GREENER}), or flashed green ({@link #FLASH}). */
        public boolean greener, flash;
        /** The frame with the last light (-1: none), and its time (the frames' clock, ns). */
        public int lastIndex = -1;
        public long lastNs;
        /** The Sun's colour (green over red) 1 to 3 seconds before; the greenest at the end against it (what the frame surely was: its colour less twice its noise; 99 all green); frames surely at {@link #GREENER} or more, and how long that was. */
        public double baseGr = Double.NaN, peakGreen = Double.NaN, flashS;
        public int greenFrames;
        /** Each frame's light (green) and its green over red against the baseline (NaN where unread). */
        public double[] light = new double[0], ratio = new double[0];
        public String words = "";

        public String toString() {
            return String.format(Locale.US, "last %d (seen %s), base G/R %.3f, peak %.2fx, green frames %d (%.2f s), flash %s", lastIndex, lastSeen,
                    baseGr, peakGreen, greenFrames, flashS, flash);
        }
    }

    /** Reads the watch's frames, in order. */
    public static Result detect(List<Sample> s) {
        Result o = new Result();
        int n = s.size();
        o.light = new double[n];
        o.ratio = new double[n];
        Arrays.fill(o.ratio, Double.NaN);
        for (int i = 0; i < n; i++) o.light[i] = s.get(i).g;
        if (n < 10) {
            o.words = "Too few frames to tell: start the watch when the Sun touches the skyline.";
            return o;
        }
        int last = -1;
        for (int i = n - 1; i >= 0; i--) {
            Sample x = s.get(i);
            if (x.cells > 0 && x.snr() > LIGHT) {
                last = i;
                break;
            }
        }
        if (last < 0) {
            o.words = "The Sun wasn't in the frames kept: start the watch while it's still in view, and keep it in the picture.";
            return o;
        }
        o.lastIndex = last;
        o.lastNs = s.get(last).tNs;
        o.lastSeen = n - 1 - last >= GONE;
        // the colour before the end: 1 to 3 seconds before the last light (or the first half of what's there)
        List<Double> base = new ArrayList<Double>();
        for (int i = 0; i <= last; i++) {
            Sample x = s.get(i);
            double dt = (o.lastNs - x.tNs) / 1e9;
            if (dt <= BASE_FROM_S && dt >= BASE_TO_S && readable(x)) base.add(x.gr);
        }
        if (base.size() < 5) {
            base.clear();
            for (int i = 0; i <= last / 2; i++) if (readable(s.get(i))) base.add(s.get(i).gr);
        }
        if (base.isEmpty()) {
            o.words = "The Sun was too faint (or too burnt white) to read its colour: start the watch a little sooner, while it's still round.";
            return o;
        }
        o.baseGr = median(base);
        // each frame's green share of its light, g / (g + r): steady where the red has gone, when green over red isn't;
        // a frame counts as greener only if it surely is, its share less twice its noise still over the mark
        double markGreener = share(GREENER * o.baseGr), markFlash = share(FLASH * o.baseGr);
        int run = 0, best = 0;
        double peak = Double.NaN;
        for (int i = 0; i <= last; i++) {
            Sample x = s.get(i);
            if (!lit(x)) continue;
            double sum = x.g + x.r, p = Math.max(0, Math.min(1, x.g / sum));
            o.ratio[i] = ratioOf(p) / o.baseGr;
            if ((o.lastNs - x.tNs) / 1e9 > END_S) continue;
            double sig = x.noise / Math.sqrt(2), low = p - 2 * Math.hypot(x.r * sig, x.g * sig) / (sum * sum);
            double q = ratioOf(low) / o.baseGr;
            peak = Double.isNaN(peak) ? q : Math.max(peak, q);
            if (low >= markFlash) best = Math.max(best, ++run);
            else run = 0;
            if (low >= markGreener) o.greenFrames++;
        }
        o.peakGreen = peak;
        // the colour at the very end is only judged if the end was seen
        o.greener = o.lastSeen && !Double.isNaN(peak) && peak >= GREENER;
        o.flash = o.lastSeen && best >= FLASH_FRAMES;
        o.flashS = o.greenFrames * frameS(s);
        o.words = words(o);
        return o;
    }

    /** A frame whose colour can be read: plenty of light, not burnt white. */
    static boolean readable(Sample x) {
        return lit(x) && !Double.isNaN(x.gr);
    }

    /** A frame with enough light to read its green share, not burnt white (its red may be gone). */
    static boolean lit(Sample x) {
        return x.cells > 0 && x.snr() > COLOUR_LIGHT && x.white <= MAX_WHITE && x.g + x.r > 0;
    }

    /** The green share of green over red {@code q}, and back (99 for all green). */
    static double share(double q) {
        return q / (1 + q);
    }

    static double ratioOf(double p) {
        return p >= 0.99 ? 99 : Math.max(0, p) / (1 - p);
    }

    /** The time between frames (s): the median of the steps (1/30 if unknown). */
    static double frameS(List<Sample> s) {
        int n = s.size();
        if (n < 2) return 1 / 30.0;
        double[] d = new double[n - 1];
        for (int i = 1; i < n; i++) d[i - 1] = (s.get(i).tNs - s.get(i - 1).tNs) / 1e9;
        Arrays.sort(d);
        double m = d[d.length / 2];
        return m > 0 && m < 1 ? m : 1 / 30.0;
    }

    static double median(List<Double> v) {
        double[] a = new double[v.size()];
        for (int i = 0; i < a.length; i++) a[i] = v.get(i);
        Arrays.sort(a);
        return a.length % 2 == 1 ? a[a.length / 2] : (a[a.length / 2 - 1] + a[a.length / 2]) / 2;
    }

    /** What it means, for the screen. */
    public static String words(Result o) {
        if (o.lastIndex < 0) return o.words;
        if (!o.lastSeen) {
            return "The Sun was still in view when the watch ended, so its last light wasn't caught: keep watching until it has gone "
                    + "completely, and a moment longer.";
        }
        StringBuilder sb = new StringBuilder();
        if (o.flash) {
            String much = o.peakGreen >= 5 ? "many times" : String.format(Locale.US, "%.1f times", o.peakGreen);
            sb.append(String.format(Locale.US, "The last light turned green: %s greener than the Sun a moment before, for about %.1f seconds. "
                    + "That's a green flash: the red Sun had set, and its green top was still above the skyline. Only a few sunsets in a "
                    + "hundred show one to the eye, so keep this GIF!", much, Math.max(o.flashS, 0.1)));
        } else if (o.greener) {
            sb.append(String.format(Locale.US, "The last light turned %.0f%% greener as the red Sun set a moment before the green one: the green rim's "
                    + "light, too thin this time for a real flash. Clear, cold air over a far, flat horizon gives the best chance.",
                    (o.peakGreen - 1) * 100));
        } else if (!Double.isNaN(o.peakGreen)) {
            sb.append("No green this time: the last light stayed red. Haze, or a skyline close by, usually hides it: try over the sea or open "
                    + "fields on a cold, clear evening.");
        } else {
            sb.append("The last sliver was too faint to read its colour.");
        }
        return sb.toString();
    }
}
