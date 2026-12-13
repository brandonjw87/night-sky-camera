package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CameraModel;
import com.brandon.nightsky.processing.HotPixels;
import com.brandon.nightsky.processing.LightCurve;
import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.Parallel;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.ShadingMap;
import com.brandon.nightsky.processing.StarBrackets;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.VariableStars;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * The Demon Star (3.11), off the phone. Algol's predicted minima against published ones (the research note's from the
 * GCVS elements, Sky &amp; Telescope's of late 2025 from today's), the Tonight card's eclipse and its plan; then a
 * 3-hour simulated session of short frames straight up at 40 N, Algol following a model eclipse whose middle is known,
 * steady comparison stars from the catalogue, the camera's own colour, the air's dimming, seeing and twinkling, a lens
 * that darkens to the corners, hot pixels, small errors in where each frame is thought to point, and a passing cloud:
 * the minimum's time must come back within 5 minutes, its depth within 0.1 magnitude, and the cloud's frames left out.
 * Betelgeuse set to 0.95 must be measured within 0.1 (its colour term matters: it's far redder than its neighbours);
 * T CrB at 2.5 must raise the nova flag, and at 10 (with one frame lit by a passing satellite) it must not.
 * <p>
 * Usage: VariableTest [work dir]
 */
public final class VariableTest {
    static int failed;
    static final double LAT = 40, LON = -75;
    static final TimeZone ZONE = TimeZone.getTimeZone("America/New_York");

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        File work = new File(args.length > 0 ? args[0] : ".");
        BrightStars cat = SimRunner.loadCatalog();
        published();
        tonightCard();
        appPath();
        algolSession(cat, work);
        betelgeuse(cat, work);
        blazeStar(cat);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** A moment by the New York clock. */
    static long ny(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ZONE, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static String when(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE d MMM yyyy h:mm a z", Locale.US);
        f.setTimeZone(ZONE);
        return f.format(new java.util.Date(ms));
    }

    static double min(long a, long b) {
        return (a - b) / 60_000.0;
    }

    /** Why the frames that didn't count were left out, counted. */
    static String whys(VariableStars.Watch w) {
        java.util.Map<String, Integer> m = new java.util.TreeMap<String, Integer>();
        for (VariableStars.Point p : w.points) {
            if (p.used) continue;
            String k = p.why.replaceAll("[0-9.]+", "#");
            m.put(k, m.containsKey(k) ? m.get(k) + 1 : 1);
        }
        return m.isEmpty() ? "" : "; left out: " + m;
    }

    // ------------------------------------------------------------------------------------------------
    // the predictions against published lists

    /** The GCVS's 1980s elements for Algol (Samus et al. 2017): HJD 2445641.5135 + 2.8673043 E. */
    static final double GCVS_T0 = 2445641.5135, GCVS_P = 2.8673043;

    static void published() {
        System.out.println("== Algol's minima against published lists");
        // Sky & Telescope's "This Week's Sky at a Glance", November and December 2025 (EST)
        long[] st = {ny(2025, 11, 24, 23, 55), ny(2025, 11, 27, 20, 44), ny(2025, 12, 20, 19, 17)};
        double worst = 0, gcvs = 0;
        for (long t : st) {
            long m = VariableStars.minimumNear(t);
            long g = VariableStars.minimumNear(t, GCVS_T0, GCVS_P);
            worst = Math.max(worst, Math.abs(min(m, t)));
            gcvs = Math.max(gcvs, Math.abs(min(g, t)));
            check("the app's minimum near S&T's " + when(t), Math.abs(min(m, t)) <= 5,
                    String.format(Locale.US, "%s, %+.1f min; the GCVS's would be %+.0f min", when(m), min(m, t), min(g, t)));
        }
        System.out.println(String.format(Locale.US, "  (S&T's 2025 minima: the app's elements within %.1f min, the GCVS's off by up to %.0f min)",
                worst, gcvs));
        // the same sums as the Rare Sky foils' "Algol at its faintest", to the second, all winter
        double apart = 0;
        int count = 0;
        for (long m : VariableStars.minima(ny(2026, 12, 1, 12, 0), ny(2027, 3, 31, 12, 0))) {
            long f = com.brandon.nightsky.processing.Foils.nextAlgolMinimum(m - 3600_000L);
            apart = Math.max(apart, Math.abs(f - m) / 1000.0);
            count++;
        }
        check("the Demon Star's minima are the foils' minima", count > 30 && apart <= 2,
                String.format(Locale.US, "%d minima, at most %.1f s apart", count, apart));
        // the research note's times (6 December 2026) came from the GCVS's elements: they're hours early
        long[] note = {ny(2026, 12, 16, 21, 40), ny(2027, 1, 8, 20, 13)};
        for (long t : note) {
            long g = VariableStars.minimumNear(t, GCVS_T0, GCVS_P), m = VariableStars.minimumNear(t + 3 * 3600_000L);
            System.out.println(String.format(Locale.US, "  the research note's %s is the GCVS's (%+.1f min); the app's minimum is %s (%+.0f min)",
                    when(t), min(g, t), when(m), min(m, t)));
        }
        // one period from one minimum to the next
        long a = VariableStars.minimumNear(ny(2027, 1, 1, 0, 0));
        List<Long> next = VariableStars.minima(a + 1, a + 4 * 86_400_000L);
        double p = next.isEmpty() ? 0 : (next.get(0) - a) / 86_400_000.0;
        check("one minimum to the next is Algol's period", Math.abs(p - 2.86734) * 1440 <= 2.5, String.format(Locale.US, "%.5f days", p));
        // this winter's well placed evening eclipses at 40 N 75 W, for the record
        StringBuilder sb = new StringBuilder();
        long t = ny(2026, 12, 1, 12, 0);
        int k = 0;
        while (t < ny(2027, 3, 31, 12, 0) && k < 40) {
            VariableStars.Dimming d = VariableStars.next(LAT, LON, t, ZONE, 120);
            if (d == null) break;
            sb.append(String.format(Locale.US, "    %s, Algol %.0f deg up%n", when(d.minMs), d.alt));
            t = d.toMs + 3600_000L;
            k++;
        }
        System.out.print("  this winter's well placed eclipses at 40 N 75 W:\n" + sb);
    }

    // ------------------------------------------------------------------------------------------------
    // the Tonight card and the plan

    static void tonightCard() {
        System.out.println("== The Tonight card's eclipse and its plan");
        VariableStars.Dimming d = VariableStars.next(LAT, LON, ny(2026, 12, 8, 12, 0), ZONE, 30);
        check("a well placed eclipse within a month", d != null, d != null ? when(d.minMs) : "none");
        if (d == null) return;
        // the afternoon of its night, as the home screen would see it
        long noon = com.brandon.nightsky.processing.NightGuide.noonOf(d.night, ZONE);
        Tonight t = Tonight.compute(LAT, LON, noon, ZONE, null, Double.NaN);
        VariableStars.Dimming td = VariableStars.tonight(t, noon);
        check("the Tonight card finds it on its night", td != null && td.minMs == d.minMs, td != null ? td.line : "none");
        if (td == null) return;
        check("its line reads as the card's", td.line.startsWith("Algol, the Demon Star, dims tonight: faintest at ")
                && td.line.contains("Lay the phone down from "), td.line);
        double lat = LAT * Astro.DEG, lon = LON * Astro.DEG;
        double sun = Tonight.sunAlt(td.minMs, lat, lon);
        check("dark at the minimum, Algol high", sun <= -10 && td.alt >= 40, String.format(Locale.US, "Sun %.0f deg, Algol %.0f deg", sun, td.alt));
        check("the window holds 40 minutes either side", td.minMs - td.fromMs >= 40 * 60_000L && td.toMs - td.minMs >= 40 * 60_000L,
                String.format(Locale.US, "%.0f min before, %.0f after", min(td.minMs, td.fromMs), min(td.toMs, td.minMs)));
        List<NightPlan.Item> plan = VariableStars.plan(td, noon);
        boolean ok = !plan.isEmpty();
        long prevEnd = 0;
        StringBuilder sb = new StringBuilder();
        for (NightPlan.Item it : plan) {
            ok &= it.durationSec <= NightPlan.MAX_SESSION_SEC && it.clockMs >= prevEnd && !it.trails && it.onlyIfClear;
            prevEnd = it.endMs;
            sb.append(Tonight.clock(it.clockMs, ZONE)).append("-").append(Tonight.clock(it.endMs, ZONE)).append(' ');
        }
        check("the plan: sessions of 2 hours at most, one after another", ok, sb.toString().trim());
        check("the minimum is inside the first session", !plan.isEmpty() && plan.get(0).clockMs < td.minMs && plan.get(0).endMs > td.minMs + 20 * 60_000L,
                plan.isEmpty() ? "" : when(plan.get(0).clockMs));
        // the night after has none
        long noon2 = noon + 86_400_000L;
        VariableStars.Dimming none = VariableStars.tonight(Tonight.compute(LAT, LON, noon2, ZONE, null, Double.NaN), noon2);
        check("the night after has no eclipse to show", none == null || none.minMs != td.minMs, none == null ? "none" : none.line);
    }

    // ------------------------------------------------------------------------------------------------
    // the simulated sky

    /** Short frames of the sky as the phone records them, rendered when they're read. */
    static final class Sky {
        final int W = 2040, H = 1536;
        final CameraModel model;
        final BrightStars cat;
        /** ENU bearings to the camera's (the phone fixed to the ground). */
        double[] M = Rot.identity();
        /** Light (ADU per second) of a V 0 star in green; the camera's green against V per unit of B-V; the air's dimming. */
        double f0 = 1.5e4, colour = 0.12, extinction = 0.25;
        /** The sky's glow (ADU/s per photosite), read noise (ADU), electrons per ADU, twinkling (fraction, per star per frame). */
        double skyRate = 1.1, read = 1.6, ePerAdu = 2, scint = 0.05;
        final int black = 64, white = 1023;
        final int[] hot;
        /** Stars set by the test: catalogue index (or -1 for one not in it) to its brightness. */
        final List<Source> sources = new ArrayList<Source>();
        Cloud cloud;

        Sky(BrightStars cat, long seed) {
            this.cat = cat;
            model = CameraModel.nominal(W, H, 1437.5);
            model.cx = W / 2.0 + 7;
            model.cy = H / 2.0 - 4.5;
            model.k1 = -0.045;
            model.k2 = 0.018;
            Random r = new Random(seed);
            hot = new int[150];
            for (int i = 0; i < hot.length; i++) hot[i] = r.nextInt(W * H);
        }

        /** Points the phone: its top turned {@code headingDeg} from north, tilted {@code tiltDeg} towards {@code tiltAzDeg}. */
        void point(double headingDeg, double tiltDeg, double tiltAzDeg) {
            double h = headingDeg * Astro.DEG, ta = tiltAzDeg * Astro.DEG, tt = tiltDeg * Astro.DEG;
            // the camera's axis: up, leaning towards tiltAz
            double[] z = {Math.sin(tt) * Math.sin(ta), Math.sin(tt) * Math.cos(ta), Math.cos(tt)};
            double[] north = {Math.sin(h), Math.cos(h), 0};
            // y: the picture's down is the heading's opposite, square to z
            double d = north[0] * z[0] + north[1] * z[1] + north[2] * z[2];
            double[] y = {-(north[0] - d * z[0]), -(north[1] - d * z[1]), -(north[2] - d * z[2])};
            double ny = Math.sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2]);
            for (int i = 0; i < 3; i++) y[i] /= ny;
            double[] x = {y[1] * z[2] - y[2] * z[1], y[2] * z[0] - y[0] * z[2], y[0] * z[1] - y[1] * z[0]};
            M = new double[]{x[0], x[1], x[2], y[0], y[1], y[2], z[0], z[1], z[2]};
        }

        /** J2000 directions to the camera's bearings at a time. */
        double[] camera(long ms) {
            return Rot.mul(M, Astro.j2000ToEnu(Astro.jdUtc(ms), LAT * Astro.DEG, LON * Astro.DEG));
        }

        float vignetting(double x, double y) {
            double dx = (x - W / 2.0) / (W / 2.0), dy = (y - H / 2.0) / (W / 2.0);
            double r2 = (dx * dx + dy * dy) / 1.5625;
            double v = 1 / (1 + 0.6 * r2);
            return (float) (v * v);
        }

        ShadingMap shading() {
            int cols = 17, rows = 13;
            float[] g = new float[4 * cols * rows];
            for (int p = 0; p < 4; p++) {
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < cols; c++) {
                        double x = c * (W / (double) (cols - 1)), y = r * (H / (double) (rows - 1));
                        g[(p * rows + r) * cols + c] = 1f / vignetting(x, y);
                    }
                }
            }
            return new ShadingMap(cols, rows, g, 0, 0, W, H);
        }

        HotPixels hotPixels() {
            HotPixels h = HotPixels.empty(W, H);
            for (int i : hot) h.add(i % W, i / W);
            h.rebuildList();
            return h;
        }

        /** A frame at {@code ms} (the middle of its exposure), {@code exp} s long, stars {@code sigma} px wide. */
        void render(int frame, long ms, double exp, double sigma, long seed, short[] raw) {
            final float[] mean = new float[W * H];
            // the sky's glow, darker to the corners, a little brighter towards one side (a town)
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    mean[y * W + x] = (float) (skyRate * exp * vignetting(x + 0.5, y + 0.5) * (1 + 0.25 * (x - W / 2.0) / W));
                }
            }
            double[] C = camera(ms);
            double[] enu = Astro.j2000ToEnu(Astro.jdUtc(ms), LAT * Astro.DEG, LON * Astro.DEG);
            Random r = new Random(seed * 31 + 7);
            double[] b = new double[3], p = new double[2], e = new double[3];
            for (int i = 0; i < cat.n; i++) {
                if (cat.vmag[i] > 7) continue;
                Source s = sourceOf(i);
                double v = s != null ? s.at(ms, frame) : cat.vmag[i];
                double bv = s != null && !Double.isNaN(s.bv) ? s.bv : Float.isNaN(cat.bv[i]) ? 0.6 : cat.bv[i];
                star(cat.vec(i), v, bv, ms, exp, sigma, frame, C, enu, r, b, p, e, mean);
            }
            for (Source s : sources) if (s.cat < 0) star(s.dir, s.at(ms, frame), Double.isNaN(s.bv) ? 0.6 : s.bv, ms, exp, sigma, frame, C, enu, r, b, p, e, mean);
            for (int i : hot) mean[i] += 300;
            final long sd = seed;
            final short[] out = raw;
            Parallel.forRange(H, 32, new Parallel.Range() {
                @Override
                public void run(int y0, int y1) {
                    Random g = new Random(sd * 1_000_003L + y0);
                    for (int y = y0; y < y1; y++) {
                        for (int x = 0; x < W; x++) {
                            int i = y * W + x;
                            double m = mean[i];
                            double v = black + m + Math.sqrt(Math.max(0, m) / ePerAdu + read * read) * g.nextGaussian();
                            out[i] = (short) Math.max(0, Math.min(white, Math.round(v)));
                        }
                    }
                }
            });
        }

        private void star(double[] dir, double v, double bv, long ms, double exp, double sigma, int frame, double[] C, double[] enu, Random r,
                          double[] b, double[] p, double[] e, float[] mean) {
            Rot.apply(C, dir[0], dir[1], dir[2], b);
            if (b[2] <= 0.2) return;
            if (!model.project(b[0], b[1], b[2], p)) return;
            double u = p[0], w = p[1];
            if (u < -10 || w < -10 || u > W + 10 || w > H + 10) return;
            Rot.apply(enu, dir[0], dir[1], dir[2], e);
            double alt = Astro.altitude(e) / Astro.DEG;
            if (alt <= 2) return;
            double air = 1 / (Math.sin(alt * Astro.DEG) + 0.50572 * Math.pow(alt + 6.07995, -1.6364));
            double t = cloud != null ? cloud.t(frame, u, w) : 1;
            double s = f0 * Math.pow(10, -0.4 * (v + colour * bv + extinction * air)) * exp * vignetting(u, w) * t
                    * Math.exp(scint * r.nextGaussian() - scint * scint / 2);
            int rad = (int) Math.ceil(5 * sigma) + 1;
            int x0 = (int) Math.floor(u) - rad, x1 = (int) Math.floor(u) + rad, y0 = (int) Math.floor(w) - rad, y1 = (int) Math.floor(w) + rad;
            double[] gx = new double[x1 - x0 + 1], gy = new double[y1 - y0 + 1];
            double k = 1 / (sigma * Math.sqrt(2));
            for (int x = x0; x <= x1; x++) gx[x - x0] = 0.5 * (erf((x + 1 - u) * k) - erf((x - u) * k));
            for (int y = y0; y <= y1; y++) gy[y - y0] = 0.5 * (erf((y + 1 - w) * k) - erf((y - w) * k));
            double cr = Math.max(0.1, 0.55 + 0.45 * bv), cb = Math.max(0.15, 1.25 - 0.55 * bv);
            for (int y = Math.max(0, y0); y <= Math.min(H - 1, y1); y++) {
                for (int x = Math.max(0, x0); x <= Math.min(W - 1, x1); x++) {
                    int pl = ((y & 1) << 1) | (x & 1);
                    double ch = pl == 0 ? cr : pl == 3 ? cb : 1;
                    mean[y * W + x] += (float) (s * gx[x - x0] * gy[y - y0] * ch);
                }
            }
        }

        Source sourceOf(int i) {
            for (Source s : sources) if (s.cat == i) return s;
            return null;
        }
    }

    /** A star whose brightness the test sets. */
    static class Source {
        int cat = -1;
        double[] dir;
        /** Its colour (NaN: the catalogue's). */
        double bv = Double.NaN;
        /** A frame where something bright (a satellite's glint) crosses it (-1: none). */
        int flash = -1;
        double fixed = Double.NaN;

        double v(long ms) {
            return fixed;
        }

        /** Its brightness in a frame: lit to 3 in the frame a satellite's glint crosses it. */
        double at(long ms, int frame) {
            return frame == flash ? Math.min(3.0, v(ms)) : v(ms);
        }
    }

    interface Cloud {
        double t(int frame, double x, double y);
    }

    /** Abramowitz and Stegun 7.1.26 (error under 1.5e-7). */
    static double erf(double x) {
        double s = Math.signum(x);
        x = Math.abs(x);
        double t = 1 / (1 + 0.3275911 * x);
        double y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
        return s * y;
    }

    /** The shots of a session: frame f at times[f], each pointing as the sky turned, with small errors in where they're thought to point. */
    static List<VariableStars.Shot> shots(Sky sky, long[] times, double exp, int ref, Random r, double[] solutionOut) {
        return shots(sky, times, exp, ref, r, solutionOut, 0);
    }

    /** The same, frame f numbered first + f. */
    static List<VariableStars.Shot> shots(Sky sky, long[] times, double exp, int ref, Random r, double[] solutionOut, int first) {
        double[] cRef = sky.camera(times[ref]);
        double[] solTrue = Rot.transpose(cRef);
        // the plate solution's own small error: about 0.8 px
        double[] eSol = small(r, 0.8 / 1437.5);
        double[] sol = Rot.mul(solTrue, eSol);
        System.arraycopy(sol, 0, solutionOut, 0, 9);
        List<VariableStars.Shot> out = new ArrayList<VariableStars.Shot>();
        for (int f = 0; f < times.length; f++) {
            VariableStars.Shot s = new VariableStars.Shot();
            s.index = first + f;
            s.isShort = true;
            s.utcMs = times[f];
            s.exposure = exp;
            java.util.Arrays.fill(s.black, sky.black);
            double[] Rf = Rot.mul(sky.camera(times[f]), Rot.transpose(cRef));
            s.R = Rot.mul(small(r, 0.4 / 1437.5), Rf);
            out.add(s);
        }
        return out;
    }

    static double[] small(Random r, double angle) {
        double x = r.nextGaussian(), y = r.nextGaussian(), z = r.nextGaussian();
        double n = Math.sqrt(x * x + y * y + z * z);
        return Rot.fromRotVec(x / n * angle, y / n * angle, z / n * angle);
    }

    static VariableStars.Setup setup(Sky sky, double[] solution) {
        VariableStars.Setup s = new VariableStars.Setup();
        s.width = sky.W;
        s.height = sky.H;
        s.white = sky.white;
        s.model = sky.model;
        s.solutionR = solution;
        s.hot = sky.hotPixels();
        s.shading = sky.shading();
        s.catalog = sky.cat;
        s.latDeg = Math.round(LAT * 10) / 10.0;
        s.lonDeg = Math.round(LON * 10) / 10.0;
        return s;
    }

    static VariableStars.Reader reader(final Sky sky, final double exp, final double[] seeing) {
        return new VariableStars.Reader() {
            @Override
            public void read(VariableStars.Shot s, short[] raw) {
                sky.render(s.index, s.utcMs, exp, seeing[s.index], 1000L + s.index, raw);
            }
        };
    }

    static int catIndex(BrightStars cat, double[] dir) {
        int best = -1;
        double bd = 1e9;
        for (int i = 0; i < cat.n; i++) {
            double d = Astro.sep(dir, cat.vec(i));
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return bd < 0.05 * Astro.DEG ? best : -1;
    }

    // ------------------------------------------------------------------------------------------------
    // Algol's eclipse

    // ------------------------------------------------------------------------------------------------
    // the app's path: a session's short frames, their turns read off the stacked frames

    static void appPath() {
        System.out.println("== The app's path: short frames between the stacked ones");
        // stacked frames every 10 s for 20 minutes, the sky turning about its pole; none for 2 minutes in the middle (a
        // plane's frames left out); listed last first, as a report might
        double rate = 2 * Math.PI / 86164.1, refT = 600.5;
        double[] ax = {0.3, 0.5, 0.81};
        double an = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
        List<Double> ts = new ArrayList<Double>();
        List<double[]> rs = new ArrayList<double[]>();
        for (double t = 0.5; t < 1200; t += 10) {
            if (t > 700 && t < 820) continue;
            double a = (t - refT) * rate;
            ts.add(0, t);
            rs.add(0, Rot.fromRotVec(ax[0] / an * a, ax[1] / an * a, ax[2] / an * a));
        }
        double[] t = new double[ts.size()];
        for (int i = 0; i < t.length; i++) t[i] = ts.get(i);
        // a short frame every minute
        List<StarBrackets.Frame> frames = new ArrayList<StarBrackets.Frame>();
        for (int k = 0; k < 20; k++) {
            StarBrackets.Frame f = new StarBrackets.Frame();
            f.index = k;
            f.t = 25.3 + k * 60;
            f.exposure = 0.5;
            java.util.Arrays.fill(f.black, 64);
            frames.add(f);
        }
        long refMs = utc(2026, 12, 19, 3, 0);
        List<VariableStars.Shot> shots = VariableStars.shotsFrom(frames, t, rs, refT, refMs, 27);
        double worst = 0;
        long late = 0;
        int inGap = 0;
        for (VariableStars.Shot s : shots) {
            StarBrackets.Frame f = frames.get(s.index);
            if (f.t > 690.5 + 27 && f.t < 820.5 - 27) inGap++;
            double a = (f.t - refT) * rate;
            double[] d = Rot.toRotVec(Rot.mul(s.R, Rot.transpose(Rot.fromRotVec(ax[0] / an * a, ax[1] / an * a, ax[2] / an * a))));
            worst = Math.max(worst, Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]));
            late = Math.max(late, Math.abs(s.utcMs - (refMs + Math.round((f.t - refT) * 1000))));
            if (!s.isShort || s.black[2] != 64 || s.exposure != 0.5) worst = 1;
        }
        check("each short frame's turn read off the stacked frames either side", worst < 1e-9,
                String.format(Locale.US, "%.1e radians at worst", worst));
        check("its time by the reference frame's", late == 0, late + " ms");
        check("the short frames in the stack's gap left out", shots.size() == 18 && inGap == 0, shots.size() + " of 20 kept");
    }

    /**
     * Algol's eclipse through the plan's sessions, simulated (the test's and the robots'): the winter's best placed
     * eclipse at 40 N 75 W and the truth ({@link #eclipse}), the plan's short frames and the cloud ({@link #frames}),
     * then each session measured by itself ({@link #measure}).
     */
    static final class Eclipse {
        VariableStars.Dimming best;
        long predicted, trueMin;
        /** The truth's depth (magnitudes). */
        final double depth = 1.23;
        Sky sky;
        List<NightPlan.Item> plan;
        /** The short frames' moments and seeing, where each session's frames start in them (and the end), the frames under cloud. */
        long[] times;
        final double exp = 0.55;
        double[] seeing;
        final List<Integer> starts = new ArrayList<Integer>();
        final Set<Integer> cloudy = new HashSet<Integer>();
        int n;
        final List<VariableStars.Session> sessions = new ArrayList<VariableStars.Session>();

        /** The plan's sessions, each taking a short frame after every few long ones (8.8 s each) as the phone does, more while the eclipse is on; the cloud. */
        void frames() {
            plan = VariableStars.plan(best, best.fromMs - 3600_000L);
            List<Long> all = new ArrayList<Long>();
            Random r = new Random(5);
            for (NightPlan.Item it : plan) {
                int cap = VariableStars.bracketCap(it.clockMs, LAT, LON, 24);
                int longs = (int) ((it.endMs - it.clockMs) / 9100L), every = Math.max(4, (longs + cap - 1) / cap);
                starts.add(all.size());
                for (int k = every; k <= longs && all.size() - starts.get(starts.size() - 1) < cap; k += every) {
                    all.add(it.clockMs + k * 9100L + Math.round(r.nextGaussian() * 400));
                }
            }
            starts.add(all.size());
            n = all.size();
            times = new long[n];
            seeing = new double[n];
            for (int f = 0; f < n; f++) {
                times[f] = all.get(f);
                seeing[f] = 1.1 + 0.15 * Math.sin(f / 9.0) + 0.05 * r.nextGaussian();
            }
            // the cloud: thick across the picture for about 12 minutes after the minimum, and a cloud's edge across one side an hour before it
            int pf = -1;
            for (int f = 0; f < n; f++) {
                double dm = min(times[f], trueMin);
                if (dm >= 28 && dm <= 42) cloudy.add(f);
                if (pf < 0 && dm >= -62) pf = f;
            }
            final int patchy = pf;
            cloudy.add(patchy);
            sky.cloud = new Cloud() {
                @Override
                public double t(int frame, double x, double y) {
                    if (frame == patchy) return 0.45 + 0.55 * x / 2040.0;
                    if (cloudy.contains(frame)) return 0.22 * (1 + 0.4 * Math.sin(x / 260.0 + frame) * Math.cos(y / 310.0));
                    return 1;
                }
            };
        }

        /** Each session measured by itself (its own plate solution). */
        void measure() throws java.io.IOException {
            Random rs = new Random(17);
            for (int k = 0; k + 1 < starts.size(); k++) {
                int a0 = starts.get(k), a1 = starts.get(k + 1);
                if (a1 <= a0) continue;
                double[] sol = new double[9];
                List<VariableStars.Shot> shots = shots(sky, java.util.Arrays.copyOfRange(times, a0, a1), exp, (a1 - a0) / 2, rs, sol, a0);
                sessions.add(VariableStars.measure(setup(sky, sol), shots, reader(sky, exp, seeing), null));
            }
        }
    }

    /** The best placed eclipse of the winter (Algol nearest the zenith at the minimum, in a dark sky), and a sky with Algol following the truth; null if none. */
    static Eclipse eclipse(BrightStars cat) {
        VariableStars.Dimming best = null;
        long t = ny(2026, 12, 1, 12, 0);
        while (t < ny(2027, 2, 28, 12, 0)) {
            VariableStars.Dimming d = VariableStars.next(LAT, LON, t, ZONE, 90);
            if (d == null) break;
            if (best == null || d.alt > best.alt) best = d;
            t = d.toMs + 3600_000L;
        }
        if (best == null) return null;
        final Eclipse e = new Eclipse();
        e.best = best;
        e.predicted = best.minMs;
        // the truth: 7 minutes late (the third star's swing), 1.23 magnitudes deep
        e.trueMin = e.predicted + 7 * 60_000L;
        e.sky = new Sky(cat, 11);
        e.sky.point(25, 2.5, 140);
        Source a = new Source() {
            @Override
            double v(long ms) {
                double model = VariableStars.algolModel((ms - e.trueMin) / 3600_000.0);
                return VariableStars.ALGOL.v + (model - VariableStars.ALGOL.v) * e.depth / (VariableStars.ALGOL.vOther - VariableStars.ALGOL.v);
            }
        };
        a.cat = catIndex(cat, VariableStars.ALGOL.dir);
        e.sky.sources.add(a);
        return e;
    }

    static void algolSession(BrightStars cat, File work) throws Exception {
        System.out.println("== Algol's eclipse through the plan's 3 hours");
        Eclipse ec = eclipse(cat);
        if (ec == null) {
            check("an eclipse to simulate", false, "none");
            return;
        }
        VariableStars.Dimming best = ec.best;
        final long predicted = ec.predicted, trueMin = ec.trueMin;
        final double depth = ec.depth;
        System.out.println("  predicted " + when(predicted) + String.format(Locale.US, " (Algol %.0f deg up); true minimum 7 min later, %.2f deep", best.alt, depth));
        Sky sky = ec.sky;
        // the plan's sessions, each taking a short frame after every few long ones (8.8 s each) as the phone does, with
        // more of them while the eclipse is on
        check("a session in the eclipse takes more short frames", VariableStars.bracketCap(predicted - 60 * 60_000L, LAT, LON, 24)
                == VariableStars.ECLIPSE_BRACKETS && VariableStars.bracketCap(predicted - 12 * 3600_000L, LAT, LON, 24) == 24, "");
        ec.frames();
        List<NightPlan.Item> plan = ec.plan;
        int n = ec.n;
        final long[] times = ec.times;
        System.out.println(String.format(Locale.US, "  %d sessions, %d short frames, from %s to %s", plan.size(), n, when(times[0]), when(times[n - 1])));
        final Set<Integer> cloudy = ec.cloudy;
        // each session measured by itself (its own plate solution), then the night's curve from both
        long t0 = System.currentTimeMillis();
        ec.measure();
        List<VariableStars.Session> sessions = ec.sessions;
        System.out.println(String.format(Locale.US, "  measured %d frames in %.1f s", n, (System.currentTimeMillis() - t0) / 1000.0));
        VariableStars.Session s = sessions.get(0);
        VariableStars.Watch w = VariableStars.algolNight(sessions);
        check("Algol measured", w != null && w.used > 0, w == null ? "not in the picture" : w.used + " frames used, " + w.comps
                + " comparison stars (" + w.compNames + ")");
        if (w == null) return;
        LightCurve.Fit f = w.fit;
        check("its light curve fitted", f != null && f.ok, f == null ? "no fit" : f.why);
        if (f == null || !f.ok) return;
        double dt = min(f.minMs, trueMin);
        check("the minimum's time within 5 minutes", Math.abs(dt) <= 5, String.format(Locale.US, "%s, %+.1f min from the truth, +/- %.1f min",
                when(f.minMs), dt, f.sigmaMin));
        double vTrue = VariableStars.ALGOL.v + depth;
        check("its depth within 0.1 magnitude", Math.abs(f.vMin - vTrue) <= 0.1, String.format(Locale.US,
                "faintest %.3f (true %.3f), depth %.2f (true %.2f)", f.vMin, vTrue, f.vMin - VariableStars.ALGOL.v, depth));
        check("against the prediction it reads as late", VariableStars.offsetWords(f.minMs, predicted).endsWith("late")
                || VariableStars.offsetWords(f.minMs, predicted).equals("right on time"), VariableStars.offsetWords(f.minMs, predicted));
        // the cloud's frames left out, and the clear ones kept
        int left = 0, keptCloudy = 0, clearOut = 0;
        StringBuilder clearWhy = new StringBuilder();
        StringBuilder why = new StringBuilder();
        for (int k = 0; k < w.points.size(); k++) {
            VariableStars.Point p = w.points.get(k);
            int frame = -1;
            for (int g = 0; g < n; g++) if (times[g] == p.ms) frame = g;
            boolean isCloud = cloudy.contains(frame);
            boolean outForCloud = !p.used && (p.why.startsWith("cloud") || p.why.startsWith("patchy"));
            if (isCloud && outForCloud) left++;
            if (isCloud && why.length() < 400) why.append(frame).append(": ").append(p.used ? "kept" : p.why).append("; ");
            if (isCloud && p.used) keptCloudy++;
            if (!isCloud && outForCloud) {
                clearOut++;
                if (clearWhy.length() < 300) clearWhy.append(frame).append(": ").append(p.why).append("; ");
            }
        }
        check("the cloud's frames left out", left == cloudy.size() && keptCloudy == 0, left + " of " + cloudy.size() + " (" + why + ")");
        check("the clear frames kept", clearOut <= 1, clearOut + " clear frames left out for cloud" + (clearOut > 0 ? ": " + clearWhy : ""));
        System.out.println(String.format(Locale.US, "  colour term %.3f (the camera's %.2f); %s", w.colourTerm, sky.colour, w.line));
        // the chart and the stars' drawing, for a look
        if (work != null) {
            try {
                int[] black = new int[1000 * 640];
                java.util.Arrays.fill(black, 0xFF000000);
                AwtPainter ap = new AwtPainter(black, 1000, 640);
                LightCurve.Chart c = new LightCurve.Chart();
                c.ms = w.times();
                c.v = w.values();
                c.used = w.usedFlags();
                c.fit = f;
                c.predictedMs = predicted;
                c.zone = ZONE;
                LightCurve.paint(ap, 1000, 640, c);
                for (int k = 0; k < 5; k++) LightCurve.paintPair(ap, 660 + k * 70, 150, 64, (k - 2) * 1.5);
                work.mkdirs();
                javax.imageio.ImageIO.write(ap.img, "png", new File(work, "algol_curve.png"));
                System.out.println("  chart: " + new File(work, "algol_curve.png").getAbsolutePath());
            } catch (RuntimeException | java.io.IOException e) {
                System.out.println("  (no chart: " + e + ")");
            }
        }
        // the session's file, written and read back
        VariableStars.Watch w0 = s.get(VariableStars.ALGOL);
        VariableStars.Session back = VariableStars.fromJson(VariableStars.toJson(s));
        VariableStars.Watch wb = back.get(VariableStars.ALGOL);
        check("the session's file keeps the curve and the fit", wb != null && w0 != null && wb.points.size() == w0.points.size()
                && (w0.fit == null) == (wb.fit == null) && (w0.fit == null || wb.fit.minMs == w0.fit.minMs), wb == null ? "lost" : wb.points.size() + " points");
        // and the night put together again from the files
        List<VariableStars.Session> read = new ArrayList<VariableStars.Session>();
        for (VariableStars.Session x : sessions) read.add(VariableStars.fromJson(VariableStars.toJson(x)));
        VariableStars.Watch wn = VariableStars.algolNight(read);
        check("the night's curve from the sessions' files", wn != null && wn.fit != null && wn.fit.ok && Math.abs(wn.fit.minMs - f.minMs) < 60_000L,
                wn == null || wn.fit == null ? "none" : when(wn.fit.minMs));
        List<String> cards = VariableStars.cardsEarned(sessions.get(0), wn);
        check("the night earns the Sky Hunt's \"Algol's eclipse measured\"", cards.contains("var:algol"), cards.toString());
    }

    // ------------------------------------------------------------------------------------------------
    // Betelgeuse

    /**
     * A night of Betelgeuse set to {@code v}: 8 short frames 3 minutes apart from {@code fromMs}, the phone flat and a little
     * towards the south (at the test's moment, a January evening, Orion is high there; any night at the same star time sees
     * the same sky).
     */
    static VariableStars.Session betelgeuseNight(Sky sky, long fromMs, double v) throws java.io.IOException {
        sky.point(10, 12, 180);
        Source b = new Source();
        b.cat = catIndex(sky.cat, VariableStars.BETELGEUSE.dir);
        b.fixed = v;
        sky.sources.add(b);
        int n = 8;
        long[] times = new long[n];
        double[] seeing = new double[n];
        Random r = new Random(9);
        for (int f = 0; f < n; f++) {
            times[f] = fromMs + f * 3 * 60_000L;
            seeing[f] = 1.1 + 0.1 * r.nextGaussian();
        }
        double[] sol = new double[9];
        List<VariableStars.Shot> shots = shots(sky, times, 0.55, n / 2, new Random(3), sol);
        return VariableStars.measure(setup(sky, sol), shots, reader(sky, 0.55, seeing), null);
    }

    static void betelgeuse(BrightStars cat, File work) throws Exception {
        System.out.println("== Betelgeuse set to 0.95");
        Sky sky = new Sky(cat, 23);
        // Orion high in the south on a January evening; the phone flat, a little towards it
        VariableStars.Session s = betelgeuseNight(sky, utc(2027, 1, 20, 2, 45), 0.95);
        VariableStars.Watch w = s.get(VariableStars.BETELGEUSE);
        check("Betelgeuse in the picture and measured", w != null && !Double.isNaN(w.v), w == null ? "not in the picture" : w.used + " frames" + whys(w));
        if (w == null || Double.isNaN(w.v)) return;
        check("Betelgeuse recovered within 0.1", Math.abs(w.v - 0.95) <= 0.1, String.format(Locale.US, "%.3f +/- %.3f; colour term %.3f "
                + "(the camera's %.2f), %d comparison stars: %s", w.v, w.err, w.colourTerm, sky.colour, w.comps, w.compNames));
        check("its colour term found", Math.abs(w.colourTerm - sky.colour) <= 0.06, String.format(Locale.US, "%.3f", w.colourTerm));
        System.out.println("  " + w.line);
        // its diary: the night's entry, and the table
        List<VariableStars.DiaryEntry> d = VariableStars.diary(VariableStars.addToDiary(new ArrayList<VariableStars.DiaryEntry>(), s, "session_test", ZONE));
        List<VariableStars.DiaryEntry> nights = VariableStars.nights(d, VariableStars.BETELGEUSE);
        check("the diary has the night", nights.size() == 1 && Math.abs(nights.get(0).v - w.v) < 1e-3, nights.size() + " nights");
        System.out.print("  " + VariableStars.diaryCsv(d, ZONE).replace("\n", "\n  "));
        System.out.println();
        List<String> cards = VariableStars.cardsEarned(s, null);
        check("it earns the Sky Hunt's \"Betelgeuse measured\" (and not Algol's)", cards.contains("var:betelgeuse") && !cards.contains("var:algol"),
                cards.toString());
        // the diary's chart, with a T CrB night in the diary too (left off it) and a few more winter nights
        List<VariableStars.DiaryEntry> more = new ArrayList<VariableStars.DiaryEntry>(d);
        for (int k = 1; k <= 6; k++) {
            VariableStars.DiaryEntry e = new VariableStars.DiaryEntry();
            e.star = VariableStars.BETELGEUSE.id;
            e.ms = nights.get(0).ms + k * 9 * 86_400_000L;
            e.night = "2027-02-" + (10 + k);
            e.v = 0.95 - 0.04 * k;
            e.err = 0.05;
            e.frames = 8;
            more.add(e);
        }
        VariableStars.DiaryEntry tc = new VariableStars.DiaryEntry();
        tc.star = VariableStars.T_CRB.id;
        tc.night = "2027-02-01";
        tc.ms = nights.get(0).ms + 86_400_000L;
        tc.limit = 4.5;
        more.add(tc);
        try {
            int[] black = new int[1000 * 600];
            java.util.Arrays.fill(black, 0xFF000000);
            AwtPainter ap = new AwtPainter(black, 1000, 600);
            LightCurve.paintDiary(ap, 1000, 600, more, ZONE);
            work.mkdirs();
            javax.imageio.ImageIO.write(ap.img, "png", new File(work, "betelgeuse_diary.png"));
            check("the diary's chart drawn", true, new File(work, "betelgeuse_diary.png").getAbsolutePath());
        } catch (RuntimeException | java.io.IOException e) {
            check("the diary's chart drawn", false, e.toString());
        }
    }

    // ------------------------------------------------------------------------------------------------
    // T CrB

    /** T CrB set to {@code v} on an April morning (6 short frames from 7:00 UTC), the phone tipped a little east; at 10, a satellite's glint crosses it in one frame. */
    static VariableStars.Session blazeNight(Sky sky, double v) throws java.io.IOException {
        sky.point(40, 2, 90);
        Source t = new Source();
        // the catalogue lists T CrB at 2.0, its brightness in the 1866 eruption: here it's set by the test
        t.cat = catIndex(sky.cat, VariableStars.T_CRB.dir);
        t.dir = VariableStars.T_CRB.dir;
        t.bv = 1.4;
        t.fixed = v;
        // at 10, one frame has a satellite's glint at its place
        if (v > 5) t.flash = 2;
        sky.sources.add(t);
        int n = 6;
        long[] times = new long[n];
        double[] seeing = new double[n];
        for (int f = 0; f < n; f++) {
            times[f] = utc(2027, 4, 15, 7, 0) + f * 3 * 60_000L;
            seeing[f] = 1.15;
        }
        double[] sol = new double[9];
        List<VariableStars.Shot> shots = shots(sky, times, 0.55, n / 2, new Random(4), sol);
        return VariableStars.measure(setup(sky, sol), shots, reader(sky, 0.55, seeing), null);
    }

    static void blazeStar(BrightStars cat) throws Exception {
        System.out.println("== The Blaze Star");
        for (double v : new double[]{2.5, 10.0}) {
            Sky sky = new Sky(cat, 31);
            VariableStars.Session s = blazeNight(sky, v);
            VariableStars.Watch w = s.get(VariableStars.T_CRB);
            boolean in = w != null && w.used > 0;
            check("T CrB at " + v + " is in the picture and checked", in, w == null ? "not in the picture" : w.used + " frames" + whys(w));
            if (!in) continue;
            List<String> cards = VariableStars.cardsEarned(s, null);
            if (v < 5) {
                check("at 2.5 it raises the nova flag", w.nova, String.format(Locale.US, "measured %.2f", w.v));
                check("and is measured near 2.5", Math.abs(w.v - 2.5) <= 0.3, String.format(Locale.US, "%.2f", w.v));
                check("and earns the Sky Hunt's \"NOVA!\"", cards.contains("var:nova") && cards.contains("var:tcrb"), cards.toString());
            } else {
                check("at 10 it doesn't (a satellite's glint in one frame or not)", !w.nova, String.format(Locale.US, "faintest seen %.1f", w.limit));
                check("checked, but no \"NOVA!\" card", cards.contains("var:tcrb") && !cards.contains("var:nova"), cards.toString());
            }
            System.out.println("  " + w.line);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // for the robots (robo/DemonStar: the screens themselves)

    /** The test's January evening for Betelgeuse (Unix ms), and a star day (ms): a night a whole number of star days away sees the same sky. */
    public static final long BETELGEUSE_MS = utc(2027, 1, 20, 2, 45), STAR_DAY_MS = 86_164_091L;

    /** The robots' nights, measured as the app measures a session's short frames (each session by itself). */
    public static final class Robot {
        /** Algol's eclipse (the winter's best placed at 40 N 75 W): the predicted minimum, and the truth (7 minutes late, {@link #depth} deep). */
        public long predictedMs, trueMinMs;
        public double depth;
        /** The plan's sessions (in order), each one's start and end (Unix ms), and the moments of the short frames a cloud covered. */
        public final List<VariableStars.Session> algol = new ArrayList<VariableStars.Session>();
        public final List<long[]> algolSpans = new ArrayList<long[]>();
        public final Set<Long> cloudyMs = new HashSet<Long>();
        /** Betelgeuse's nights (in order) and what it was set to on each. */
        public final List<VariableStars.Session> betelgeuse = new ArrayList<VariableStars.Session>();
        public final List<Double> betelgeuseV = new ArrayList<Double>();
        /** The Blaze Star on an April morning: quiet (set to 10, a satellite's glint in one frame) and erupting (set to 2.5). */
        public VariableStars.Session tcrbQuiet, tcrbNova;
    }

    /**
     * For the robots: Algol's eclipse through the plan's two sessions as {@link #algolSession} has it (the cloud, the truth
     * 7 minutes late); Betelgeuse set to {@code betelgeuseV[k]} on a night of 8 frames from {@code betelgeuseFromMs[k]}
     * ({@link #BETELGEUSE_MS} a whole number of {@link #STAR_DAY_MS} away has Orion high in the south); the Blaze Star
     * quiet and erupting. The catalogue as the sims load it; the stars' lines worded in the default time zone.
     */
    public static Robot robotNights(long[] betelgeuseFromMs, double[] betelgeuseV) throws Exception {
        BrightStars cat = SimRunner.loadCatalog();
        Robot r = new Robot();
        Eclipse e = eclipse(cat);
        if (e == null) throw new IllegalStateException("no eclipse to simulate");
        e.frames();
        e.measure();
        r.predictedMs = e.predicted;
        r.trueMinMs = e.trueMin;
        r.depth = e.depth;
        r.algol.addAll(e.sessions);
        for (int k = 0; k + 1 < e.starts.size(); k++) {
            if (e.starts.get(k + 1) > e.starts.get(k)) r.algolSpans.add(new long[]{e.plan.get(k).clockMs, e.plan.get(k).endMs});
        }
        for (int f : e.cloudy) r.cloudyMs.add(e.times[f]);
        for (int k = 0; k < betelgeuseFromMs.length; k++) {
            r.betelgeuse.add(betelgeuseNight(new Sky(cat, 23), betelgeuseFromMs[k], betelgeuseV[k]));
            r.betelgeuseV.add(betelgeuseV[k]);
        }
        r.tcrbQuiet = blazeNight(new Sky(cat, 31), 10.0);
        r.tcrbNova = blazeNight(new Sky(cat, 31), 2.5);
        return r;
    }
}
