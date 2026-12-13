package com.brandon.nightsky.processing;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Algol's light curve (3.11, the Demon Star): its brightness frame by frame through a night, put in bins of a few
 * minutes, the moment it was faintest found the way eclipse timers have found it since 1956 (Kwee and van Woerden's
 * method: the time about which the dip is most nearly the same on both sides), how faint it got, and the chart drawn
 * for the screen with the predicted moment beside the measured one. Also the little drawing of the dim orange star
 * passing in front of the bright blue-white one, and Betelgeuse's winter diary as a chart.
 */
public final class LightCurve {
    private LightCurve() {}

    /** Frames are put in bins this long (minutes) for the chart. */
    public static final double BIN_MIN = 8;
    /** The faintest moment is looked for this far either side of the first guess (minutes). */
    static final double SEARCH_MIN = 50;
    /**
     * The two sides of the dip are compared this far out (minutes), as far as the frames reach: the bottom is round, so
     * the time comes mostly from the steeper sides further out.
     */
    static final double REACH_MIN = 100;
    /** The bottom of the dip, fitted for how faint it got: this far either side of the minimum (minutes). */
    static final double BOTTOM_MIN = 45;
    /** Fewest frames, either side of the minimum, for a fit to be trusted. */
    static final int MIN_SIDE = 4;

    /** A bin: its middle (minutes from the curve's start), the median brightness in it (V) and its spread. */
    public static final class Bin {
        public double t, v, err;
        public int n;
    }

    /** What the fit found. */
    public static final class Fit {
        public boolean ok;
        /** Why there's no fit, in a few plain words ("" when there is). */
        public String why = "";
        /** The faintest moment (Unix ms) and how sure it is (minutes, one standard deviation). */
        public long minMs;
        public double sigmaMin = Double.NaN;
        /** How faint it got (V) and how sure that is. */
        public double vMin = Double.NaN, vMinErr = Double.NaN;
        /** Frames used, and on each side of the minimum. */
        public int points, before, after;
    }

    // ------------------------------------------------------------------------------------------------
    // binning

    /**
     * The points in bins of {@code minutes}, counted from {@code t0} (Unix ms): each bin's median brightness and its
     * spread (the median's, from the points' scatter). Points not {@code use}d are left out.
     */
    public static List<Bin> bin(long[] ms, double[] v, boolean[] use, long t0, double minutes) {
        List<Bin> out = new ArrayList<Bin>();
        int n = ms.length;
        if (n == 0) return out;
        long last = Long.MIN_VALUE;
        for (int i = 0; i < n; i++) if (use == null || use[i]) last = Math.max(last, ms[i]);
        if (last == Long.MIN_VALUE) return out;
        int nb = (int) Math.floor((last - t0) / 60_000.0 / minutes) + 1;
        double[] tmp = new double[n];
        for (int b = 0; b < nb; b++) {
            int k = 0;
            double ts = 0;
            for (int i = 0; i < n; i++) {
                if (use != null && !use[i]) continue;
                if (Double.isNaN(v[i])) continue;
                double tm = (ms[i] - t0) / 60_000.0;
                if (tm < b * minutes || tm >= (b + 1) * minutes) continue;
                tmp[k++] = v[i];
                ts += tm;
            }
            if (k == 0) continue;
            Bin bi = new Bin();
            bi.n = k;
            bi.t = ts / k;
            double[] s = Arrays.copyOf(tmp, k);
            Arrays.sort(s);
            bi.v = (k & 1) == 1 ? s[k / 2] : 0.5 * (s[k / 2 - 1] + s[k / 2]);
            if (k >= 3) {
                double[] d = new double[k];
                for (int i = 0; i < k; i++) d[i] = Math.abs(s[i] - bi.v);
                Arrays.sort(d);
                double mad = 1.4826 * ((k & 1) == 1 ? d[k / 2] : 0.5 * (d[k / 2 - 1] + d[k / 2]));
                bi.err = 1.2533 * mad / Math.sqrt(k);
            } else {
                bi.err = Double.NaN;
            }
            out.add(bi);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // the minimum

    /**
     * The moment of least light and how faint it got, from the frames' times (Unix ms) and brightness (V; NaN where not
     * measured), those not {@code use}d left out. {@code guessMs}: where to look (the prediction).
     */
    public static Fit minimum(long[] ms, double[] v, boolean[] use, long guessMs) {
        Fit f = new Fit();
        int n = 0;
        for (int i = 0; i < ms.length; i++) if ((use == null || use[i]) && !Double.isNaN(v[i])) n++;
        if (n < 2 * MIN_SIDE) {
            f.why = n == 0 ? "Algol wasn't measured in any frame" : "too few frames with Algol measured (" + n + ")";
            return f;
        }
        // times in minutes from the guess, sorted
        double[] t = new double[n], m = new double[n];
        int k = 0;
        for (int i = 0; i < ms.length; i++) {
            if ((use != null && !use[i]) || Double.isNaN(v[i])) continue;
            t[k] = (ms[i] - guessMs) / 60_000.0;
            m[k] = v[i];
            k++;
        }
        sort(t, m);
        // a first guess: the faintest of a running median (single frames are noisy)
        double first = faintest(t, m);
        // Kwee and van Woerden's symmetry search about it
        double[] kw = kwee(t, m, first, SEARCH_MIN, REACH_MIN);
        if (kw == null) {
            f.why = "the frames don't reach far enough on both sides of the faintest moment";
            return f;
        }
        double t0 = kw[0];
        int before = 0, after = 0;
        for (double x : t) {
            if (x < t0 && x > t0 - 2 * SEARCH_MIN) before++;
            else if (x >= t0 && x < t0 + 2 * SEARCH_MIN) after++;
        }
        f.before = before;
        f.after = after;
        f.points = n;
        if (before < MIN_SIDE || after < MIN_SIDE) {
            f.why = before < MIN_SIDE ? "too few frames before the faintest moment" : "too few frames after the faintest moment";
            return f;
        }
        f.minMs = guessMs + Math.round(t0 * 60_000.0);
        f.sigmaMin = kw[1];
        // how faint: a parabola through the bottom of the dip, its lowest point at the minimum
        double[] bottom = bottom(t, m, t0, BOTTOM_MIN);
        if (bottom != null) {
            f.vMin = bottom[0];
            f.vMinErr = bottom[1];
        }
        f.ok = !Double.isNaN(f.sigmaMin) && !Double.isNaN(f.vMin);
        if (!f.ok) f.why = "the dip's shape couldn't be fitted";
        return f;
    }

    /** The middle of the faintest stretch: the faintest point of a running median over about 20 minutes. */
    static double faintest(double[] t, double[] m) {
        int n = t.length;
        double best = -1e9, at = t[n / 2];
        double[] tmp = new double[n];
        for (int i = 0; i < n; i++) {
            int k = 0;
            for (int j = 0; j < n; j++) if (Math.abs(t[j] - t[i]) <= 10) tmp[k++] = m[j];
            if (k < 3) continue;
            double[] s = Arrays.copyOf(tmp, k);
            Arrays.sort(s);
            double med = s[k / 2];
            if (med > best) {
                best = med;
                at = t[i];
            }
        }
        return at;
    }

    /**
     * Kwee and van Woerden (1956, Bull. Astron. Inst. Netherlands 12, 327): for a trial time T, the curve on one side
     * is compared with its mirror image on the other (read off straight lines between the frames), S(T) being the
     * mean squared difference over the reach both sides share (at most {@code reach} minutes). S is least about the
     * minimum; a parabola S = A T^2 + B T + C through its lowest stretch gives the time, -B / 2A, and its uncertainty,
     * sqrt((4AC - B^2) / (4A^2 (Z - 1))), Z the independent pairs (a quarter of the frames used). {time, sigma}
     * (minutes), or null when the frames don't reach both sides.
     */
    static double[] kwee(double[] t, double[] m, double guess, double search, double reach) {
        int n = t.length;
        double lo = t[0], hi = t[n - 1];
        // the step of the comparison grid: about the frames' own spacing
        double[] gaps = new double[n - 1];
        for (int i = 1; i < n; i++) gaps[i - 1] = t[i] - t[i - 1];
        Arrays.sort(gaps);
        double dt = Math.max(0.5, Math.min(6, gaps[(n - 1) / 2]));
        // S on a fine scan of trial times about the guess
        int steps = 161;
        double span = 0.8 * search;
        double[] ts = new double[steps], ss = new double[steps];
        int[] used = new int[steps];
        int ok = 0;
        for (int s = 0; s < steps; s++) {
            double T = guess - span + 2 * span * s / (steps - 1);
            double r = Math.min(reach, Math.min(T - lo, hi - T));
            ts[s] = T;
            if (r < 4 * dt) {
                ss[s] = Double.NaN;
                continue;
            }
            double sum = 0;
            int c = 0;
            for (double d = dt / 2; d <= r; d += dt) {
                double a = interp(t, m, T - d), b = interp(t, m, T + d);
                if (Double.isNaN(a) || Double.isNaN(b)) continue;
                sum += (a - b) * (a - b);
                c++;
            }
            ss[s] = c >= 4 ? sum / c : Double.NaN;
            used[s] = c;
            if (c >= 4) ok++;
        }
        if (ok < 5) return null;
        int best = -1;
        for (int s = 0; s < steps; s++) if (!Double.isNaN(ss[s]) && (best < 0 || ss[s] < ss[best])) best = s;
        // the parabola through S about its least value: the scan points within a few grid steps
        double w = Math.max(3 * dt, 6);
        double[] fit = null;
        for (int tries = 0; tries < 3 && fit == null; tries++, w *= 1.6) fit = parabola(ts, ss, ts[best], w);
        if (fit == null || fit[0] <= 0) return null;
        // in terms of x = T - ts[best]: S = A x^2 + B x + C
        double A = fit[0], B = fit[1], C = fit[2];
        double x0 = -B / (2 * A);
        if (Math.abs(x0) > w) return null;
        double T0 = ts[best] + x0;
        // independent pairs: a quarter of the frames within the reach about T0
        int nIn = 0;
        for (double x : t) if (Math.abs(x - T0) <= reach) nIn++;
        double Z = Math.max(2, nIn / 4.0);
        double var = (4 * A * C - B * B) / (4 * A * A * (Z - 1));
        double sigma = var > 0 ? Math.sqrt(var) : dt / 4;
        return new double[]{T0, sigma};
    }

    /** Least squares y = a x^2 + b x + c over the points within w of x0 (x measured from x0); null if too few. */
    static double[] parabola(double[] xs, double[] ys, double x0, double w) {
        double s0 = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, t0 = 0, t1 = 0, t2 = 0;
        int n = 0;
        for (int i = 0; i < xs.length; i++) {
            if (Double.isNaN(ys[i]) || Math.abs(xs[i] - x0) > w) continue;
            double x = xs[i] - x0, y = ys[i], x2 = x * x;
            s0 += 1;
            s1 += x;
            s2 += x2;
            s3 += x2 * x;
            s4 += x2 * x2;
            t0 += y;
            t1 += x * y;
            t2 += x2 * y;
            n++;
        }
        if (n < 5) return null;
        // normal equations [s4 s3 s2; s3 s2 s1; s2 s1 s0] [a b c] = [t2 t1 t0]
        double[][] M = {{s4, s3, s2, t2}, {s3, s2, s1, t1}, {s2, s1, s0, t0}};
        return solve3(M);
    }

    /** The bottom of the dip: y = c + a (x - x0)^2 over |x - x0| <= w, robustly; {c, its uncertainty} or null. */
    static double[] bottom(double[] t, double[] m, double x0, double w) {
        boolean[] keep = new boolean[t.length];
        for (int i = 0; i < t.length; i++) keep[i] = Math.abs(t[i] - x0) <= w;
        double c = Double.NaN, a = 0, rms = Double.NaN;
        int n = 0;
        for (int it = 0; it < 4; it++) {
            double s0 = 0, s2 = 0, s4 = 0, y0 = 0, y2 = 0;
            n = 0;
            for (int i = 0; i < t.length; i++) {
                if (!keep[i]) continue;
                double u2 = (t[i] - x0) * (t[i] - x0);
                s0 += 1;
                s2 += u2;
                s4 += u2 * u2;
                y0 += m[i];
                y2 += u2 * m[i];
                n++;
            }
            if (n < 5) return null;
            double det = s0 * s4 - s2 * s2;
            if (Math.abs(det) < 1e-12) return null;
            c = (y0 * s4 - y2 * s2) / det;
            a = (s0 * y2 - s2 * y0) / det;
            double ss = 0;
            for (int i = 0; i < t.length; i++) {
                if (!keep[i]) continue;
                double r = m[i] - c - a * (t[i] - x0) * (t[i] - x0);
                ss += r * r;
            }
            rms = Math.sqrt(ss / Math.max(1, n - 2));
            // points far off the curve (a satellite, a gust) are left out and it's fitted again
            boolean changed = false;
            for (int i = 0; i < t.length; i++) {
                if (Math.abs(t[i] - x0) > w) continue;
                double r = Math.abs(m[i] - c - a * (t[i] - x0) * (t[i] - x0));
                boolean k = r <= 3 * Math.max(rms, 0.01);
                if (k != keep[i]) {
                    keep[i] = k;
                    changed = true;
                }
            }
            if (!changed) break;
        }
        return new double[]{c, rms / Math.sqrt(Math.max(1, n - 2)) * 1.5};
    }

    /** The value at x on straight lines between the points (x sorted); NaN outside them or across a gap over 20 min. */
    static double interp(double[] x, double[] y, double at) {
        int n = x.length;
        if (at < x[0] || at > x[n - 1]) return Double.NaN;
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (x[mid] <= at) lo = mid;
            else hi = mid;
        }
        double span = x[hi] - x[lo];
        if (span > 20) return Double.NaN;
        if (span <= 1e-9) return y[lo];
        double f = (at - x[lo]) / span;
        return y[lo] + f * (y[hi] - y[lo]);
    }

    private static void sort(double[] t, double[] m) {
        int n = t.length;
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        final double[] tt = t;
        Arrays.sort(idx, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Double.compare(tt[a], tt[b]);
            }
        });
        double[] t2 = new double[n], m2 = new double[n];
        for (int i = 0; i < n; i++) {
            t2[i] = t[idx[i]];
            m2[i] = m[idx[i]];
        }
        System.arraycopy(t2, 0, t, 0, n);
        System.arraycopy(m2, 0, m, 0, n);
    }

    /** Gaussian elimination of a 3 x 4 augmented matrix; null if singular. */
    static double[] solve3(double[][] M) {
        for (int c = 0; c < 3; c++) {
            int p = c;
            for (int r = c + 1; r < 3; r++) if (Math.abs(M[r][c]) > Math.abs(M[p][c])) p = r;
            if (Math.abs(M[p][c]) < 1e-15) return null;
            double[] tmp = M[c];
            M[c] = M[p];
            M[p] = tmp;
            for (int r = 0; r < 3; r++) {
                if (r == c) continue;
                double f = M[r][c] / M[c][c];
                for (int k = c; k < 4; k++) M[r][k] -= f * M[c][k];
            }
        }
        return new double[]{M[0][3] / M[0][0], M[1][3] / M[1][1], M[2][3] / M[2][2]};
    }

    // ------------------------------------------------------------------------------------------------
    // the chart

    /** What the chart shows. */
    public static final class Chart {
        /** Every frame: its time (Unix ms), brightness (V; NaN if not measured) and whether it was used (not cloudy). */
        public long[] ms = new long[0];
        public double[] v = new double[0];
        public boolean[] used = new boolean[0];
        /** The fit (may be null or not ok) and the predicted minimum (Unix ms; 0 if none). */
        public Fit fit;
        public long predictedMs;
        public TimeZone zone = TimeZone.getDefault();
        public String title = "Algol, the Demon Star";
    }

    /** Colours of the night screens: gold on black. */
    public static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GREY = 0xFFB0BEC5, DIM = 0xFF78909C, GRID = 0xFF263238,
            BLUE = 0xFF90CAF9, ORANGE = 0xFFFF8A3D;

    /**
     * Algol's night on a chart {@code w} x {@code h} px: brighter is up (as a star chart's magnitudes go, smaller numbers
     * brighter), the clock along the bottom; every frame a small dot (those left out for cloud a faint ring), the bins
     * larger, the expected dip a faint line, and the predicted and measured faintest moments marked.
     */
    public static void paint(Painter p, int w, int h, Chart c) {
        p.gradient(0, 0, w, h, 0xFF05080C, 0xFF0B1118);
        float s = w / 1000f;
        float left = 92 * s, right = w - 28 * s, top = 96 * s, bottom = h - 70 * s;
        // 3.12 captions fit: a long star's name and night stay on the picture
        Captions.line(p, c.title, 28 * s, 46 * s, 34 * s, true, GOLD, w - 56 * s);
        Captions.line(p, "Its brightness through the night: higher is brighter", 28 * s, 78 * s, 20 * s, false, GREY, w - 56 * s);
        int n = c.ms.length;
        if (n == 0) {
            p.text("Not measured", left, (top + bottom) / 2, 26 * s, false, DIM);
            return;
        }
        long t0 = Long.MAX_VALUE, t1 = Long.MIN_VALUE;
        double vTop = 2.0, vBot = 3.6;
        for (int i = 0; i < n; i++) {
            t0 = Math.min(t0, c.ms[i]);
            t1 = Math.max(t1, c.ms[i]);
            if (!Double.isNaN(c.v[i]) && c.used[i]) {
                vTop = Math.min(vTop, c.v[i] - 0.1);
                vBot = Math.max(vBot, c.v[i] + 0.1);
            }
        }
        vTop = Math.max(vTop, 1.0);
        vBot = Math.min(vBot, 5.0);
        if (c.predictedMs > 0) {
            t0 = Math.min(t0, c.predictedMs - 20 * 60_000L);
            t1 = Math.max(t1, c.predictedMs + 20 * 60_000L);
        }
        long pad = Math.max(5 * 60_000L, (t1 - t0) / 30);
        t0 -= pad;
        t1 += pad;
        // the grid: every half magnitude, every hour
        for (double g = Math.ceil(vTop * 2) / 2; g <= vBot; g += 0.5) {
            float y = yOf(g, vTop, vBot, top, bottom);
            p.line(left, y, right, y, Math.max(1, 1.5f * s), GRID);
            p.text(String.format(Locale.US, "%.1f", g), 22 * s, y + 8 * s, 22 * s, false, DIM);
        }
        SimpleDateFormat hf = new SimpleDateFormat("h a", Locale.US);
        hf.setTimeZone(c.zone);
        long hour = 3600_000L;
        for (long t = (t0 / hour + 1) * hour; t < t1; t += hour) {
            float x = xOf(t, t0, t1, left, right);
            p.line(x, top, x, bottom, Math.max(1, 1.5f * s), GRID);
            String l = hf.format(new Date(t));
            p.text(l, x - p.width(l, 22 * s, false) / 2, bottom + 34 * s, 22 * s, false, DIM);
        }
        // the expected dip, from the prediction
        if (c.predictedMs > 0) {
            float px = 0, py = 0;
            boolean first = true;
            for (long t = t0; t <= t1; t += 2 * 60_000L) {
                double v = VariableStars.algolModel((t - c.predictedMs) / 3600_000.0);
                if (v < vTop || v > vBot) {
                    first = true;
                    continue;
                }
                float x = xOf(t, t0, t1, left, right), y = yOf(v, vTop, vBot, top, bottom);
                if (!first) p.line(px, py, x, y, 2.5f * s, 0x6690CAF9);
                px = x;
                py = y;
                first = false;
            }
            float x = xOf(c.predictedMs, t0, t1, left, right);
            for (float y = top; y < bottom; y += 18 * s) p.line(x, y, x, Math.min(bottom, y + 9 * s), 2 * s, BLUE);
            String l = "expected " + clock(c.predictedMs, c.zone);
            p.text(l, Math.min(right - p.width(l, 20 * s, false), x + 8 * s), top + 22 * s, 20 * s, false, BLUE);
        }
        // the frames, then the bins
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(c.v[i])) continue;
            double v = Math.max(vTop, Math.min(vBot, c.v[i]));
            float x = xOf(c.ms[i], t0, t1, left, right), y = yOf(v, vTop, vBot, top, bottom);
            if (c.used[i]) p.disc(x, y, 4.5f * s, 0xCCFFFFFF);
            else p.ring(x, y, 5 * s, 1.5f * s, 0x99B0BEC5);
        }
        List<Bin> bins = bin(c.ms, c.v, c.used, t0, BIN_MIN);
        for (Bin b : bins) {
            if (b.n < 2) continue;
            float x = xOf(t0 + Math.round(b.t * 60_000.0), t0, t1, left, right), y = yOf(b.v, vTop, vBot, top, bottom);
            if (!Double.isNaN(b.err)) {
                float e = (float) (b.err / (vBot - vTop) * (bottom - top));
                p.line(x, y - e, x, y + e, 3 * s, GOLD);
            }
            p.disc(x, y, 9 * s, GOLD);
        }
        // the measured faintest moment
        Fit f = c.fit;
        if (f != null && f.ok) {
            float x = xOf(f.minMs, t0, t1, left, right);
            p.line(x, top + 30 * s, x, bottom, 3 * s, GOLD);
            String l = "faintest " + clock(f.minMs, c.zone) + String.format(Locale.US, ", %.1f", f.vMin);
            p.text(l, Math.max(left + 4 * s, Math.min(right - p.width(l, 22 * s, true), x + 8 * s)), bottom - 14 * s, 22 * s, true, GOLD);
        }
    }

    private static float xOf(long t, long t0, long t1, float left, float right) {
        return (float) (left + (right - left) * (t - t0) / (double) Math.max(1, t1 - t0));
    }

    private static float yOf(double v, double vTop, double vBot, float top, float bottom) {
        return (float) (top + (bottom - top) * (v - vTop) / (vBot - vTop));
    }

    static String clock(long ms, TimeZone z) {
        return Tonight.clock(ms, z);
    }

    /**
     * The two stars of Algol as they would look from close by at {@code hours} from the middle of the eclipse: the bright
     * blue-white star, and the bigger, dimmer orange one passing in front of it (it's behind at the other half of the
     * orbit). Centred at (cx, cy), {@code size} px across.
     */
    public static void paintPair(Painter p, float cx, float cy, float size, double hours) {
        double[] d = VariableStars.algolSeparation(hours);
        // the picture's scale: the orbit's size fits the box
        double scale = size / (2 * (VariableStars.ALGOL_A_RSUN * 0.55 + VariableStars.ALGOL_RB_RSUN));
        float bx = cx, by = cy;
        float ox = (float) (cx + d[0] * scale), oy = (float) (cy + d[1] * scale);
        float rb = (float) (VariableStars.ALGOL_RA_RSUN * scale), ro = (float) (VariableStars.ALGOL_RB_RSUN * scale);
        boolean inFront = d[2] > 0;
        if (!inFront) {
            p.disc(ox, oy, ro, ORANGE);
        }
        // the blue-white star's glow, then itself
        p.disc(bx, by, rb * 1.25f, 0x3390CAF9);
        p.disc(bx, by, rb, 0xFFE3F2FD);
        p.disc(bx, by, rb * 0.8f, 0xFFBBDEFB);
        if (inFront) {
            p.disc(ox, oy, ro, ORANGE);
            p.disc(ox, oy, ro * 0.82f, 0xFFF57C00);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Betelgeuse's winter

    /**
     * Betelgeuse's diary on a chart {@code w} x {@code h} px: each night measured a gold dot with its error bar, brighter
     * up, the winter along the bottom (December to March), its usual brightness a faint line. The diary's other stars
     * are left off it, and two sessions on one night make one dot.
     */
    public static void paintDiary(Painter p, int w, int h, List<VariableStars.DiaryEntry> diary, TimeZone z) {
        List<VariableStars.DiaryEntry> entries = VariableStars.nights(diary, VariableStars.BETELGEUSE);
        p.gradient(0, 0, w, h, 0xFF05080C, 0xFF0B1118);
        float s = w / 1000f;
        float left = 92 * s, right = w - 28 * s, top = 96 * s, bottom = h - 70 * s;
        p.text("Betelgeuse's winter", 28 * s, 46 * s, 34 * s, true, GOLD);
        p.text("Orion's red shoulder, night by night: higher is brighter", 28 * s, 78 * s, 20 * s, false, GREY);
        if (entries.isEmpty()) {
            p.text("No nights measured yet", left, (top + bottom) / 2, 26 * s, false, DIM);
            return;
        }
        long t0 = Long.MAX_VALUE, t1 = Long.MIN_VALUE;
        double vTop = 0.0, vBot = 1.2;
        for (VariableStars.DiaryEntry e : entries) {
            t0 = Math.min(t0, e.ms);
            t1 = Math.max(t1, e.ms);
            vTop = Math.min(vTop, e.v - 0.2);
            vBot = Math.max(vBot, e.v + 0.2);
        }
        long day = 86_400_000L;
        t0 = Math.min(t0, t1 - 30 * day) - 3 * day;
        t1 = t1 + 3 * day;
        for (double g = Math.ceil(vTop * 5) / 5; g <= vBot + 1e-9; g += 0.2) {
            float y = yOf(g, vTop, vBot, top, bottom);
            p.line(left, y, right, y, Math.max(1, 1.5f * s), GRID);
            p.text(String.format(Locale.US, "%.1f", g), 22 * s, y + 8 * s, 22 * s, false, DIM);
        }
        SimpleDateFormat mf = new SimpleDateFormat("MMM d", Locale.US);
        mf.setTimeZone(z);
        long step = Math.max(7 * day, (t1 - t0) / 5 / day * day);
        for (long t = t0 + 3 * day; t < t1; t += step) {
            float x = xOf(t, t0, t1, left, right);
            p.line(x, top, x, bottom, Math.max(1, 1.5f * s), GRID);
            String l = mf.format(new Date(t));
            p.text(l, x - p.width(l, 22 * s, false) / 2, bottom + 34 * s, 22 * s, false, DIM);
        }
        float yu = yOf(VariableStars.BETELGEUSE.v, vTop, vBot, top, bottom);
        for (float x = left; x < right; x += 18 * s) p.line(x, yu, Math.min(right, x + 9 * s), yu, 2 * s, 0x88FF8A3D);
        p.text("its usual 0.5", right - p.width("its usual 0.5", 20 * s, false), yu - 8 * s, 20 * s, false, ORANGE);
        for (VariableStars.DiaryEntry e : entries) {
            float x = xOf(e.ms, t0, t1, left, right), y = yOf(e.v, vTop, vBot, top, bottom);
            if (!Double.isNaN(e.err)) {
                float d = (float) (e.err / (vBot - vTop) * (bottom - top));
                p.line(x, y - d, x, y + d, 3 * s, GOLD);
            }
            p.disc(x, y, 9 * s, GOLD);
        }
    }
}
