package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A star chart in the gnomonic projection, for the app's pictures of the sky: the shower picture (3.10) and the Mars
 * loop (3.12), which share it. The gnomonic projection is the one map that draws every great circle as a straight line
 * (Snyder 1987, Map Projections: A Working Manual, USGS PP 1395): a meteor's path, the ecliptic, a constellation's
 * lines. North is up and east on the left, as the sky is seen looking up. The chart holds where it points and its
 * scale; {@link #sky} draws the night-blue sky with the catalogue's stars, {@link #figureLines} the constellations'
 * figures among them, and {@link Labels} puts the words where they cover nothing.
 */
public class SkyChart {
    static final double DEG = Astro.DEG;
    /** The sky's colour at the top and the bottom, and the words' band under it. */
    static final int SKY_TOP = 0xFF0B1426, SKY_BOTTOM = 0xFF03060D, BAND = 0xFF05070C;
    /** The constellations' figures and their names. */
    public static final int FIGURE = 0x6687A9C8, FIGURE_NAME = 0x9987A9C8;

    /** Its size (px) and the sky's height (the words' band below it). */
    public int w, h, skyH;
    /** The projection's centre (J2000 unit vector) and its east and north. */
    public double[] centre, east, north;
    /** Pixels per unit of the tangent plane (the tan of the angle from the centre), and where the centre falls (px). */
    public double scale, cx, cy;
    /** The farthest from the centre the chart reaches (degrees): a gnomonic map stretches without end towards 90. */
    public double reachDeg = 70;
    /** The bright stars named on it. */
    final List<Name> names = new ArrayList<Name>();

    /** A star named on the chart. */
    static final class Name {
        double x, y, r;
        String name;
    }

    /** Points the chart at {@code c} (J2000 unit vector), north up. */
    public void aim(double[] c) {
        centre = c;
        double ra = Math.atan2(c[1], c[0]), dec = Math.asin(Math.max(-1, Math.min(1, c[2])));
        east = new double[]{-Math.sin(ra), Math.cos(ra), 0};
        north = new double[]{-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
    }

    /** Where a J2000 direction falls on the chart (px), or null beyond its reach. */
    public double[] at(double[] v) {
        double z = dot(v, centre);
        if (z < Math.cos(reachDeg * DEG) - 1e-12) return null;
        return new double[]{cx - scale * dot(v, east) / z, cy - scale * dot(v, north) / z};
    }

    /** The tangent plane's (X east, Y north) of a direction (in front of the centre). */
    double[] plane(double[] v) {
        double z = dot(v, centre);
        return new double[]{dot(v, east) / z, dot(v, north) / z};
    }

    /** Whether a point is on the sky part of the chart. */
    boolean onSky(double x, double y, double margin) {
        return x >= -margin && y >= -margin && x <= w + margin && y <= skyH + margin;
    }

    /**
     * Sizes the chart {@code width} px wide round a box of the tangent plane (X east from {@code box[0]} to {@code box[1]},
     * Y north from {@code box[2]} to {@code box[3]}), with a strip {@code top} px tall over it for the title and a band
     * {@code bottom} px tall under it for the words: east on the left, the box's east edge at x = 0.
     */
    void frame(double[] box, int width, int top, int bottom) {
        w = width;
        scale = width / (box[1] - box[0]);
        skyH = (int) Math.round(scale * (box[3] - box[2])) + top;
        h = skyH + bottom;
        cx = scale * box[1];
        cy = scale * box[3] + top;
    }

    /** Widens a box of the tangent plane (X0, X1, Y0, Y1) to take in point q. */
    static void grow(double[] box, double[] q) {
        box[0] = Math.min(box[0], q[0]);
        box[1] = Math.max(box[1], q[0]);
        box[2] = Math.min(box[2], q[1]);
        box[3] = Math.max(box[3], q[1]);
    }

    /**
     * Names the bright stars on the chart: those of {@code stars} at magnitude {@code brightest} or brighter, and those
     * in {@code also}, each name once (the catalogue has Castor's two stars), at most {@code most}, brightest first.
     */
    void nameStars(BrightStars stars, double brightest, int most, String... also) {
        if (stars == null) return;
        for (int i = 0; i < stars.n && names.size() < most; i++) {
            if (stars.name[i].isEmpty()) continue;
            boolean wanted = stars.vmag[i] <= brightest;
            for (String a : also) wanted |= a.equals(stars.name[i]);
            if (!wanted) continue;
            boolean named = false;
            for (Name o : names) named |= o.name.equals(stars.name[i]);
            if (named) continue;
            double[] q = at(stars.vec(i));
            if (q == null || !onSky(q[0], q[1], -20)) continue;
            Name nm = new Name();
            nm.x = q[0];
            nm.y = q[1];
            nm.r = starRadius(stars.vmag[i], w);
            nm.name = stars.name[i];
            names.add(nm);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // The sky

    /** A star's size on the chart (px) from its magnitude. */
    static double starRadius(double mag, int w) {
        double m = Math.max(-1.5, Math.min(6.5, mag));
        return (0.55 + 0.38 * (6.5 - m)) * w / 2000.0;
    }

    /** The chart's sky (ARGB, w x h): night blue, with the catalogue's stars where they are, the words' band below. */
    public static int[] sky(SkyChart p, BrightStars stars) {
        int w = p.w, h = p.h, sh = p.skyH;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int c = y >= sh ? BAND : mix(SKY_TOP, SKY_BOTTOM, sh > 1 ? y / (double) (sh - 1) : 0);
            Arrays.fill(out, y * w, (y + 1) * w, c);
        }
        double s = w / 2000.0;
        if (stars != null) {
            double far = Math.cos((p.reachDeg + 2) * DEG);
            for (int i = 0; i < stars.n; i++) {
                double mag = stars.vmag[i];
                if (mag > 6.5) continue;
                double[] v = stars.vec(i);
                if (dot(v, p.centre) < far) continue;
                double[] q = p.at(v);
                if (q == null || !p.onSky(q[0], q[1], 12 * s)) continue;
                int c = SkyWindow.starColour(stars.bv[i], stars.kelvin[i]);
                double cr = ((c >> 16) & 255) / 255.0, cg = ((c >> 8) & 255) / 255.0, cb = (c & 255) / 255.0;
                double rad = starRadius(mag, w), peak = Math.min(1.0, 0.42 + 0.13 * (6.5 - Math.max(-1.5, mag)));
                splat(out, w, sh, q[0], q[1], Math.max(0.55, rad * 0.6), peak * 1.6, cr, cg, cb);
                // a soft glow round the bright ones
                if (mag < 2.5) splat(out, w, sh, q[0], q[1], rad * 2.2, 0.16 * (2.5 - mag + 0.5), cr, cg, cb);
            }
        }
        return out;
    }

    /** A Gaussian dot of light (sigma {@code sd} px, peak {@code a}) added at (x, y) to the sky's top {@code h} rows. */
    static void splat(int[] px, int w, int h, double x, double y, double sd, double a, double cr, double cg, double cb) {
        int reach = (int) Math.ceil(3 * sd + 1);
        int x0 = Math.max(0, (int) Math.floor(x - reach)), x1 = Math.min(w - 1, (int) Math.ceil(x + reach));
        int y0 = Math.max(0, (int) Math.floor(y - reach)), y1 = Math.min(h - 1, (int) Math.ceil(y + reach));
        double k = -1 / (2 * sd * sd);
        for (int yy = y0; yy <= y1; yy++) {
            double dy = yy + 0.5 - y;
            for (int xx = x0; xx <= x1; xx++) {
                double dx = xx + 0.5 - x, v = 255 * a * Math.exp((dx * dx + dy * dy) * k);
                if (v < 0.5) continue;
                int i = yy * w + xx, c = px[i];
                px[i] = 0xFF000000 | clamp(((c >> 16) & 255) + (int) Math.round(v * cr)) << 16
                        | clamp(((c >> 8) & 255) + (int) Math.round(v * cg)) << 8 | clamp((c & 255) + (int) Math.round(v * cb));
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Lines

    /**
     * The part of the great-circle arc from a to b within {@code reach} of c (its ends), or null if none of it is: along
     * the arc the cosine of the distance from c goes as R cos(t - phi), so it's within reach for |t - phi| up to
     * acos(cos(reach) / R).
     */
    public static double[][] clip(double[] a, double[] b, double[] c, double reach) {
        double len = Astro.sep(a, b);
        double ab = dot(a, b);
        double[] u = {b[0] - ab * a[0], b[1] - ab * a[1], b[2] - ab * a[2]};
        if (!normalize(u)) return dot(a, c) >= Math.cos(reach) ? new double[][]{a, b} : null;
        double ac = dot(a, c), uc = dot(u, c), R = Math.hypot(ac, uc), cr = Math.cos(reach);
        if (R < cr) return null;
        double phi = Math.atan2(uc, ac), half = Math.acos(Math.min(1, cr / R));
        double t0 = Math.max(0, phi - half), t1 = Math.min(len, phi + half);
        // the window may wrap round the circle: its other turn
        if (t0 > t1) {
            t0 = Math.max(0, phi - half - 2 * Math.PI);
            t1 = Math.min(len, phi + half - 2 * Math.PI);
            if (t0 > t1) {
                t0 = Math.max(0, phi - half + 2 * Math.PI);
                t1 = Math.min(len, phi + half + 2 * Math.PI);
            }
        }
        if (t0 > t1) return null;
        return new double[][]{along(a, u, t0), along(a, u, t1)};
    }

    private static double[] along(double[] a, double[] u, double t) {
        double ct = Math.cos(t), st = Math.sin(t);
        return new double[]{a[0] * ct + u[0] * st, a[1] * ct + u[1] * st, a[2] * ct + u[2] * st};
    }

    /** The part of the line (x0, y0)-(x1, y1) inside the rectangle 0..w, 0..h (Liang and Barsky's cut), or null if none of it is. */
    static double[] inside(double x0, double y0, double x1, double y1, double w, double h) {
        double dx = x1 - x0, dy = y1 - y0, t0 = 0, t1 = 1;
        double[] pp = {-dx, dx, -dy, dy}, qq = {x0, w - x0, y0, h - y0};
        for (int i = 0; i < 4; i++) {
            if (pp[i] == 0) {
                if (qq[i] < 0) return null;
                continue;
            }
            double t = qq[i] / pp[i];
            if (pp[i] < 0) {
                if (t > t1) return null;
                if (t > t0) t0 = t;
            } else {
                if (t < t0) return null;
                if (t < t1) t1 = t;
            }
        }
        return new double[]{x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy};
    }

    /** A dashed line from (x0, y0) to (x1, y1), starting {@code phase} px into its pattern; returns where the pattern ends. */
    static float dashed(Painter g, double x0, double y0, double x1, double y1, float stroke, int argb, float on, float off, float phase) {
        double len = Math.hypot(x1 - x0, y1 - y0);
        if (len < 1e-6) return phase;
        double ux = (x1 - x0) / len, uy = (y1 - y0) / len, period = on + off;
        double t = -(phase % period);
        for (; t < len; t += period) {
            double a = Math.max(0, t), e = Math.min(len, t + on);
            if (e > a) g.line((float) (x0 + ux * a), (float) (y0 + uy * a), (float) (x0 + ux * e), (float) (y0 + uy * e), stroke, argb);
        }
        return (float) ((phase + len) % period);
    }

    /** A dashed line from (x0, y0) to (x1, y1). */
    static void dashed(Painter g, double x0, double y0, double x1, double y1, float stroke, int argb, float on, float off) {
        if (Math.hypot(x1 - x0, y1 - y0) < 1) return;
        dashed(g, x0, y0, x1, y1, stroke, argb, on, off, 0);
    }

    /**
     * The constellations' figures on the chart ({@code only}: those of these abbreviations, null for all): each line
     * between two of its stars (a great circle: straight here), cut at the chart's reach and at the sky's edges, with a
     * short gap at each star so the stars stand clear of the lines; the figures with a line on the sky go into
     * {@code shown}.
     */
    static List<float[]> figureLines(SkyChart p, float s, List<Figures.Figure> shown, Set<String> only) {
        List<float[]> out = new ArrayList<float[]>();
        double reach = p.reachDeg * DEG;
        for (Figures.Figure f : Figures.all()) {
            if (only != null && !only.contains(f.abbr)) continue;
            boolean any = false;
            for (double[][] run : f.runs) {
                for (int k = 0; k + 1 < run.length; k++) {
                    double[][] seg = clip(run[k], run[k + 1], p.centre, reach);
                    if (seg == null) continue;
                    double[] a = p.at(seg[0]), b = p.at(seg[1]);
                    if (a == null || b == null) continue;
                    double dx = b[0] - a[0], dy = b[1] - a[1], len = Math.hypot(dx, dy), gap = 9 * s;
                    if (len <= 2 * gap) continue;
                    double ux = dx / len, uy = dy / len;
                    double[] e = inside(a[0] + ux * gap, a[1] + uy * gap, b[0] - ux * gap, b[1] - uy * gap, p.w, p.skyH);
                    if (e == null) continue;
                    out.add(new float[]{(float) e[0], (float) e[1], (float) e[2], (float) e[3]});
                    any = true;
                }
            }
            if (any) shown.add(f);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // Words

    /** Words at (x, y), shrunk to fit {@code max} px. */
    static void fit(Painter g, String t, float x, float y, float size, boolean bold, int argb, float max) {
        if (t.isEmpty()) return;
        float sz = size;
        while (sz > 10 && g.width(t, sz, bold) > max) sz -= 1;
        g.text(t, x, y, sz, bold, argb);
    }

    /** Words over the sky: their baseline's left end, size and colour. */
    static final class Label {
        final String text;
        final float x, y, size;
        final boolean bold;
        final int argb;

        Label(String text, float x, float y, float size, boolean bold, int argb) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.size = size;
            this.bold = bold;
            this.argb = argb;
        }

        void draw(Painter g) {
            g.text(text, x, y, size, bold, argb);
        }
    }

    /**
     * Where the words over the sky go, each in the first of its places that's free: a picture's own marks' names first
     * (always shown), then the bright stars' ({@link #starNames}), then the constellations' ({@link #figureNames}),
     * left out where there's no room.
     */
    static class Labels {
        final List<float[]> taken = new ArrayList<float[]>();
        final List<Label> names = new ArrayList<Label>();
        final Painter g;
        final SkyChart p;

        Labels(Painter g, SkyChart p) {
            this.g = g;
            this.p = p;
        }

        boolean free(float[] b) {
            if (b[0] < 0 || b[1] < 0 || b[2] > p.w || b[3] > p.skyH) return false;
            for (float[] t : taken) if (b[0] < t[2] && b[2] > t[0] && b[1] < t[3] && b[3] > t[1]) return false;
            return true;
        }

        /** Words beside box {@code m}: right, left, below, above, then the corners; the first free place, else (when {@code anyway}) the first. */
        Label beside(String text, float size, boolean bold, int argb, float[] m, float s, boolean anyway) {
            float tw = g.width(text, size, bold), cx = (m[0] + m[2]) / 2, cy = (m[1] + m[3]) / 2, gap = 8 * s;
            float[] xy = {
                    m[2] + gap, cy + 0.35f * size,
                    m[0] - gap - tw, cy + 0.35f * size,
                    cx - tw / 2, m[3] + gap + 0.8f * size,
                    cx - tw / 2, m[1] - gap - 0.25f * size,
                    m[2] + gap, m[3] + 0.8f * size,
                    m[0] - gap - tw, m[3] + 0.8f * size,
                    m[2] + gap, m[1] - 0.25f * size,
                    m[0] - gap - tw, m[1] - 0.25f * size};
            return first(text, size, bold, argb, tw, xy, anyway);
        }

        Label first(String text, float size, boolean bold, int argb, float tw, float[] xy, boolean anyway) {
            for (int k = 0; k + 1 < xy.length; k += 2) {
                float[] b = box(xy[k], xy[k + 1], tw, size);
                if (!free(b)) continue;
                taken.add(b);
                return new Label(text, xy[k], xy[k + 1], size, bold, argb);
            }
            if (!anyway) return null;
            taken.add(box(xy[0], xy[1], tw, size));
            return new Label(text, xy[0], xy[1], size, bold, argb);
        }

        static float[] box(float x, float y, float tw, float size) {
            return new float[]{x - 2, y - 0.8f * size, x + tw + 2, y + 0.25f * size};
        }

        /** The named stars' dots kept clear of words. */
        void starDots(float s) {
            for (Name nm : p.names) {
                float r = (float) nm.r + 3 * s;
                taken.add(new float[]{(float) nm.x - r, (float) nm.y - r, (float) nm.x + r, (float) nm.y + r});
            }
        }

        /** The bright stars' names beside them, where there's room. */
        void starNames(float s) {
            for (Name nm : p.names) {
                float size = 24 * s, r = (float) nm.r + 6 * s;
                float[] m = {(float) nm.x - r + 4 * s, (float) nm.y - r, (float) nm.x + r - 4 * s, (float) nm.y + r};
                Label l = beside(nm.name, size, false, 0xB0E3F2FD, m, 0.5f * s, false);
                if (l != null) names.add(l);
            }
        }

        /** The constellations' names in capitals at their figures' middles, where there's room. */
        void figureNames(float s, List<Figures.Figure> shown) {
            for (Figures.Figure f : shown) {
                double[] q = p.at(f.label);
                if (q == null) continue;
                String name = BrightStars.constellation(f.abbr).toUpperCase(Locale.US);
                float size = 22 * s, w = g.width(name, size, false), x = (float) q[0] - w / 2, y = (float) q[1];
                Label l = first(name, size, false, FIGURE_NAME, w, new float[]{x, y, x, y - 1.3f * size, x, y + 1.3f * size}, false);
                if (l != null) names.add(l);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------

    static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static boolean normalize(double[] v) {
        double l = Math.sqrt(dot(v, v));
        if (!(l > 1e-12)) return false;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
        return true;
    }
}
