package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 3.12 Comet: a comet looked for in a stacked photo. Where it should be comes from its orbit ({@link Comets}) at the
 * photo's moment and the photo's own plate solution; it counts as photographed when a fuzzy blob stands out of the sky
 * there: its brightest smoothed spot within {@link #WITHIN_DEG} of the prediction, at least {@link #MIN_SNR} times the
 * sky's noise, and at least {@link #WIDER} times as wide as the stars (full width at half its height, measured the same
 * way on the photo's own stars). A star there isn't a comet: it's as narrow as the other stars.
 */
public final class CometPhoto {
    public static final double WITHIN_DEG = 0.2, WIDER = 1.5, MIN_SNR = 5;

    private CometPhoto() {
    }

    /** What was found. */
    public static final class Result {
        /** The comet's name ("Comet Encke"), and its id. */
        public String comet = "", id = "";
        /** In the picture at all; and found there (a fuzzy blob where it should be). */
        public boolean inPicture, found;
        /** Where it should be, and where the blob is (pixels of the photo); NaN when not looked for. */
        public double px = Double.NaN, py = Double.NaN, x = Double.NaN, y = Double.NaN;
        /** How far the blob is from the prediction (degrees), how wide it is and the stars are (pixels, full width at half height), how far it stands out of the noise. */
        public double offDeg = Double.NaN, fwhmPx = Double.NaN, starFwhmPx = Double.NaN, snr = Double.NaN;
        /** Its predicted brightness (magnitude). */
        public double mag = Double.NaN;
        /** The result's words ("Comet Encke is in your photo: ..."), and why it wasn't found ("" when it was). */
        public String line = "", why = "";

        public String toJson() {
            Json j = new Json().obj();
            j.put("v", 1).put("comet", comet).put("id", id).put("inPicture", inPicture).put("found", found);
            put(j, "px", px);
            put(j, "py", py);
            put(j, "x", x);
            put(j, "y", y);
            put(j, "offDeg", offDeg);
            put(j, "fwhmPx", fwhmPx);
            put(j, "starFwhmPx", starFwhmPx);
            put(j, "snr", snr);
            put(j, "mag", mag);
            j.put("line", line).put("why", why);
            return j.end().toString();
        }

        private static void put(Json j, String k, double v) {
            if (!Double.isNaN(v)) j.put(k, v, 4);
        }

        /** Read back (null if it isn't one). */
        public static Result fromJson(String s) {
            if (s == null || s.isEmpty()) return null;
            JsonTree.Obj o;
            try {
                o = JsonTree.object(s);
            } catch (RuntimeException e) {
                return null;
            }
            Result r = new Result();
            r.comet = o.str("comet", "");
            r.id = o.str("id", "");
            r.inPicture = o.bool("inPicture", false);
            r.found = o.bool("found", false);
            r.px = o.num("px", Double.NaN);
            r.py = o.num("py", Double.NaN);
            r.x = o.num("x", Double.NaN);
            r.y = o.num("y", Double.NaN);
            r.offDeg = o.num("offDeg", Double.NaN);
            r.fwhmPx = o.num("fwhmPx", Double.NaN);
            r.starFwhmPx = o.num("starFwhmPx", Double.NaN);
            r.snr = o.num("snr", Double.NaN);
            r.mag = o.num("mag", Double.NaN);
            r.line = o.str("line", "");
            r.why = o.str("why", "");
            return r.comet.isEmpty() ? null : r;
        }
    }

    /**
     * Looks in a photo (its pixels those of the solution's camera, or a scaled copy) for the brightest comet worth
     * looking for (magnitude 9 or brighter) that's in it, at the photo's moment {@code jdUtc}. Null when none is.
     */
    public static Result look(RgbImage img, SkySolver.Solution sol, double jdUtc, StarList stars) {
        if (img == null || sol == null || Double.isNaN(jdUtc)) return null;
        Result best = null;
        for (Comets.Comet c : Comets.all()) {
            Comets.Seen s = Comets.seen(c, Astro.jdTt(jdUtc));
            if (s.mag > 9 || (best != null && s.mag >= best.mag)) continue;
            Result r = lookAt(img, sol, s.dir, stars);
            if (r == null) continue;
            r.comet = c.name;
            r.id = c.id;
            r.mag = s.mag;
            r.line = words(r);
            best = r;
        }
        return best;
    }

    /** The measurement where a J2000 direction falls in the photo; null when it's not in it. */
    public static Result lookAt(RgbImage img, SkySolver.Solution sol, double[] dir, StarList stars) {
        double sx = sol.model != null && sol.model.width > 0 ? (double) img.width / sol.model.width : 1;
        double sy = sol.model != null && sol.model.height > 0 ? (double) img.height / sol.model.height : 1;
        double[] p = sol.pixel(dir);
        if (p == null) return null;
        double px = p[0] * sx, py = p[1] * sy;
        if (px < 0 || py < 0 || px >= img.width || py >= img.height) return null;
        // the scale here: a point 0.2 degrees away
        double[] q = sol.pixel(nudge(dir, WITHIN_DEG * Astro.DEG));
        if (q == null) return null;
        double pxPerDeg = Math.hypot(q[0] * sx - px, q[1] * sy - py) / WITHIN_DEG;
        return measureAt(img, px, py, pxPerDeg, scaled(stars, sx, sy));
    }

    /** A direction moved {@code deg} degrees away (for tests and the like). */
    public static double[] nudgeFor(double[] d, double deg) {
        return nudge(d, deg * Astro.DEG);
    }

    /** A direction moved {@code rad} away, square to it. */
    static double[] nudge(double[] d, double rad) {
        double[] a = Math.abs(d[2]) < 0.9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0};
        double[] u = {a[1] * d[2] - a[2] * d[1], a[2] * d[0] - a[0] * d[2], a[0] * d[1] - a[1] * d[0]};
        double n = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        return new double[]{Math.cos(rad) * d[0] + Math.sin(rad) * u[0] / n, Math.cos(rad) * d[1] + Math.sin(rad) * u[1] / n,
                Math.cos(rad) * d[2] + Math.sin(rad) * u[2] / n};
    }

    private static StarList scaled(StarList s, double sx, double sy) {
        if (s == null || (sx == 1 && sy == 1)) return s;
        StarList o = new StarList(s.count);
        for (int i = 0; i < s.count; i++) o.add((float) (s.x[i] * sx), (float) (s.y[i] * sy), s.flux[i], (float) (s.hfr[i] * sx), s.elong[i], s.saturated[i]);
        return o;
    }

    /**
     * The measurement where a comet should be ({@code px}, {@code py}), {@code pxPerDeg} pixels to a degree there: the
     * brightest spot of the smoothed photo within {@link #WITHIN_DEG}, how far it stands out of the sky, and how wide it
     * is against the stars ({@code stars}: the photo's, brightest first; each measured the same way).
     */
    public static Result measureAt(RgbImage img, double px, double py, double pxPerDeg, StarList stars) {
        Result r = new Result();
        r.px = px;
        r.py = py;
        r.inPicture = px >= 0 && py >= 0 && px < img.width && py < img.height;
        if (!r.inPicture) {
            r.why = "it's outside the picture";
            return r;
        }
        float[] v = luminance(img);
        int w = img.width, h = img.height;
        double rSearch = Math.max(3, WITHIN_DEG * pxPerDeg);
        // the stars' width first: it sets how much to smooth
        r.starFwhmPx = starWidth(v, w, h, stars, px, py, rSearch);
        double starW = Double.isNaN(r.starFwhmPx) ? 2.5 : r.starFwhmPx;
        int k = Math.max(1, (int) Math.round(starW / 2));
        // the sky around: a ring outside the searched circle
        double[] bn = ring(v, w, h, px, py, rSearch + 3 * starW + 4, rSearch + 3 * starW + 24);
        if (bn == null) {
            r.why = "it's too near the picture's edge to measure";
            return r;
        }
        double bg = bn[0], noise = Math.max(1e-9, bn[1]);
        // the brightest smoothed spot inside the circle
        double best = -Double.MAX_VALUE;
        int bx = -1, by = -1;
        int x0 = (int) Math.floor(px - rSearch), x1 = (int) Math.ceil(px + rSearch), y0 = (int) Math.floor(py - rSearch), y1 = (int) Math.ceil(py + rSearch);
        for (int y = Math.max(k, y0); y <= Math.min(h - 1 - k, y1); y++) {
            for (int x = Math.max(k, x0); x <= Math.min(w - 1 - k, x1); x++) {
                if (Math.hypot(x - px, y - py) > rSearch) continue;
                double s = box(v, w, x, y, k);
                if (s > best) {
                    best = s;
                    bx = x;
                    by = y;
                }
            }
        }
        if (bx < 0) {
            r.why = "it's too near the picture's edge to measure";
            return r;
        }
        double n = (2 * k + 1);
        r.snr = (best - bg) / (noise / n);
        double[] c = centroid(v, w, h, bx, by, k + 1, bg);
        r.x = c[0];
        r.y = c[1];
        r.offDeg = Math.hypot(r.x - px, r.y - py) / pxPerDeg;
        r.fwhmPx = width(v, w, h, r.x, r.y, bg, rSearch + 3 * starW);
        boolean bright = r.snr >= MIN_SNR, wide = !Double.isNaN(r.fwhmPx) && r.fwhmPx >= WIDER * starW, near = r.offDeg <= WITHIN_DEG;
        r.found = bright && wide && near;
        if (!bright) r.why = "nothing stands out of the sky where it should be";
        else if (!wide) r.why = String.format(Locale.US, "what's there is sharp like a star (%.1f pixels wide, the stars %.1f)", r.fwhmPx, starW);
        else if (!near) r.why = String.format(Locale.US, "the fuzzy spot is %.2f° from where it should be", r.offDeg);
        return r;
    }

    /** The result's words, for a person. */
    static String words(Result r) {
        if (!r.inPicture) return r.comet + " isn't in this photo.";
        if (r.found) {
            return String.format(Locale.US, "%s is in your photo: its fuzzy head, %.1f times as wide as the stars, %s where it should be. "
                    + "Ringed and named on the picture.", r.comet, r.fwhmPx / (Double.isNaN(r.starFwhmPx) ? 2.5 : r.starFwhmPx), r.offDeg < 0.05 ? "right"
                    : String.format(Locale.US, "%.2f° from", r.offDeg));
        }
        return r.comet + " should be in this photo (ringed), but it wasn't found: " + r.why + ". Twilight, the Moon, haze or a "
                + "low horizon can hide it; try a darker evening.";
    }

    // ------------------------------------------------------------------------------------------------

    static float[] luminance(RgbImage img) {
        int n = img.width * img.height;
        float[] v = new float[n];
        for (int i = 0; i < n; i++) v[i] = img.r[i] + img.g[i] + img.b[i];
        return v;
    }

    /** The mean over a (2k+1)-square box. */
    static double box(float[] v, int w, int x, int y, int k) {
        double s = 0;
        for (int j = -k; j <= k; j++) {
            int o = (y + j) * w + x;
            for (int i = -k; i <= k; i++) s += v[o + i];
        }
        return s / ((2 * k + 1) * (2 * k + 1));
    }

    /** The light's middle near a spot (above the sky). */
    static double[] centroid(float[] v, int w, int h, int x, int y, int k, double bg) {
        double sx = 0, sy = 0, s = 0;
        for (int j = -k; j <= k; j++) {
            for (int i = -k; i <= k; i++) {
                int xx = x + i, yy = y + j;
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                double a = Math.max(0, v[yy * w + xx] - bg);
                sx += a * xx;
                sy += a * yy;
                s += a;
            }
        }
        return s > 0 ? new double[]{sx / s, sy / s} : new double[]{x, y};
    }

    /** The sky in a ring: {median, noise (1.4826 x the median absolute deviation)}; null if too little of it is in the picture. */
    static double[] ring(float[] v, int w, int h, double cx, double cy, double r0, double r1) {
        List<Float> l = new ArrayList<Float>();
        for (int y = (int) Math.floor(cy - r1); y <= Math.ceil(cy + r1); y++) {
            if (y < 0 || y >= h) continue;
            for (int x = (int) Math.floor(cx - r1); x <= Math.ceil(cx + r1); x++) {
                if (x < 0 || x >= w) continue;
                double d = Math.hypot(x - cx, y - cy);
                if (d >= r0 && d <= r1) l.add(v[y * w + x]);
            }
        }
        if (l.size() < 40) return null;
        float[] a = new float[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        Arrays.sort(a);
        double med = a[a.length / 2];
        for (int i = 0; i < a.length; i++) a[i] = (float) Math.abs(a[i] - med);
        Arrays.sort(a);
        return new double[]{med, 1.4826 * a[a.length / 2]};
    }

    /**
     * Full width at half height (pixels): the light averaged in rings round (cx, cy), out to {@code rMax}; twice the
     * radius where it falls to half of the middle's. NaN if it never does.
     */
    static double width(float[] v, int w, int h, double cx, double cy, double bg, double rMax) {
        int nb = (int) Math.ceil(rMax / 0.5) + 1;
        double[] sum = new double[nb];
        int[] cnt = new int[nb];
        for (int y = (int) Math.floor(cy - rMax); y <= Math.ceil(cy + rMax); y++) {
            if (y < 0 || y >= h) continue;
            for (int x = (int) Math.floor(cx - rMax); x <= Math.ceil(cx + rMax); x++) {
                if (x < 0 || x >= w) continue;
                double d = Math.hypot(x - cx, y - cy);
                if (d > rMax) continue;
                int b = (int) (d / 0.5);
                sum[b] += v[y * w + x] - bg;
                cnt[b]++;
            }
        }
        // the middle: within a pixel
        double mid = 0;
        int mc = 0;
        for (int b = 0; b < 2; b++) {
            mid += sum[b];
            mc += cnt[b];
        }
        if (mc == 0 || mid <= 0) return Double.NaN;
        mid /= mc;
        double prevR = 0.5, prev = mid;
        for (int b = 2; b < nb; b++) {
            if (cnt[b] == 0) continue;
            double m = sum[b] / cnt[b], rr = (b + 0.5) * 0.5;
            if (m <= mid / 2) {
                double f = (prev - mid / 2) / Math.max(1e-12, prev - m);
                return 2 * (prevR + f * (rr - prevR));
            }
            prev = m;
            prevR = rr;
        }
        return Double.NaN;
    }

    /** The stars' width: the median of up to 15 bright, unsaturated stars of the photo's own, measured as the comet is. */
    static double starWidth(float[] v, int w, int h, StarList stars, double px, double py, double keepOff) {
        if (stars == null || stars.count == 0) return Double.NaN;
        List<Double> ws = new ArrayList<Double>();
        for (int i = 0; i < stars.count && ws.size() < 15; i++) {
            if (stars.saturated != null && stars.saturated[i]) continue;
            double x = stars.x[i], y = stars.y[i];
            if (x < 30 || y < 30 || x >= w - 30 || y >= h - 30) continue;
            if (Math.hypot(x - px, y - py) < 2 * keepOff + 20) continue;
            double[] bn = ring(v, w, h, x, y, 8, 16);
            if (bn == null) continue;
            int ix = (int) Math.round(x), iy = (int) Math.round(y);
            double[] c = centroid(v, w, h, ix, iy, 2, bn[0]);
            double fw = width(v, w, h, c[0], c[1], bn[0], 8);
            if (!Double.isNaN(fw)) ws.add(fw);
        }
        if (ws.size() < 3) return Double.NaN;
        java.util.Collections.sort(ws);
        return ws.get(ws.size() / 2);
    }
}
