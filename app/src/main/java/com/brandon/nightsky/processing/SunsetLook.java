package com.brandon.nightsky.processing;

import java.util.Arrays;
import java.util.Locale;

/**
 * The low Sun measured in one picture (3.9, the Sunset Lab): the 5x's view of the Sun from about 6° up until it sets,
 * as linear red, green and blue (a stack of RAW frames, or any picture that hasn't been through a phone's colour and
 * sharpening steps), with the zenith's direction in it from the gravity sensor and the Sun's true place from the
 * ephemeris.
 * <ul>
 * <li><b>Its outline:</b> on {@link #RAYS} rays from the disk's middle, the edge is where the brightness is half-way
 * between the disk just inside and the sky just outside: a blur (the lens's, the air's) spreads an edge but leaves that
 * point where it was, and the disk's darker rim (limb darkening) and the air's dimming of its lower half don't move it
 * either. An ellipse with upright axes is fitted to the edge points (twice, the rays the second time from the first
 * ellipse's middle), leaving out rays that end on the skyline or run off the picture. The refracted Sun isn't an
 * ellipse (its bottom is flatter than its top), so the textbook's outline ({@link Refraction#predict}) is measured on
 * the same rays and fitted the same way: like for like.</li>
 * <li><b>The green rim:</b> each colour's own edge on the same rays (half-way between that colour's plateau and its
 * sky), against the overall edge ray by ray: the shift that best explains the differences (with a uniform growth
 * allowed, which is all a different blur or limb darkening in that colour does) is the colour's offset. Not the
 * colours' brightness-weighted middles: at the horizon the disk's bottom shines through about six more airmasses than
 * its top, dimming it by 1.5 magnitudes in green and 1.1 in red, which would pull the green middle up about 25" more
 * than the red, three times the effect being measured.</li>
 * <li><b>The skyline:</b> trees, roofs and hills are dark against the sky; up each upright column of the picture the
 * ground ends where the brightness is half-way between the ground's and the sky's (or the Sun's) just above. Its
 * altitude is read against the Sun in the same picture (the textbook's apparent altitude of the fitted middle, less the
 * distance in pixels times the scale), not from the gravity sensor, which is out by a tenth of a degree or more.</li>
 * <li><b>Its light:</b> each colour summed over the Sun above the skyline (and the few rows below it its blur spills
 * onto), less the sky round it (a plane fitted to a ring of sky) and the ground's own level: its colour, green over red,
 * and how much of it is still above the skyline.</li>
 * </ul>
 * Coordinates: the picture's x right, y down; "upright" ones are along the horizon (X, right) and toward the zenith (Y,
 * up), from the picture's middle, in pixels.
 */
public final class SunsetLook {
    private SunsetLook() {}

    /** Rays from the disk's middle the edge is found on (every 5°). */
    public static final int RAYS = 72;
    /** A channel this near the top of its range (0..1) is burnt white. */
    public static final double WHITE = 0.98;
    /** More of the Sun than this burnt white and nothing is measured. */
    public static final double MAX_WHITE = 0.005;
    /** At most this share of the Sun above the skyline is a sliver. */
    public static final double SLIVER = 0.08;
    /** The fewest rays the shape is fitted to, and a colour's shift. */
    public static final int MIN_RAYS = 24, MIN_COLOUR_RAYS = 16;
    /** Within this of the textbook's height over width, a normal evening; past the second, a lot more. */
    public static final double SQUASH_OK = 0.02, SQUASH_LOTS = 0.05;
    /** An edge this near the skyline (px) is the skyline's, not the Sun's. */
    static final double CUT_PX = 4;
    /** The plateau inside an edge and the sky outside it are read this far from it (px). */
    static final double IN0 = 3, IN1 = 6;
    /** The step along a ray (px). */
    static final double STEP = 0.25;
    /** The Sun's pixels: brighter than this share of its brightest (over the sky). */
    static final double SUN_LEVEL = 0.08;
    /** Rows below the skyline the Sun's blur spills onto, counted in its light (px). */
    static final double SPILL = 4;

    /** A picture to measure: linear red, green and blue (0..1 of the range) and what's known about it. */
    public static final class Crop {
        public final float[] r, g, b;
        public final int w, h;
        /** Arcseconds a pixel. */
        public final double arcsecPerPx;
        /** The zenith's direction in the picture: a unit vector, x right, y down ((0, -1): upright). */
        public double upX = 0, upY = -1;
        /** The Sun's true (airless) centre altitude and its radius (degrees), from the ephemeris; NaN if unknown. */
        public double trueAltDeg = Double.NaN, semiDeg = Double.NaN;
        /** The air's density against the standard's ({@link Refraction#factor}). */
        public double factor = 1;
        /** When (Unix ms). */
        public long ms;
        /** The exposure (time times gain, any unit, the same for every picture), so brightness can be compared. */
        public double exposure = 1;
        /** The share of the Sun burnt white in the RAW frames, if known (NaN: counted here, on the planes). */
        public double whiteShare = Double.NaN;

        public Crop(float[] r, float[] g, float[] b, int w, int h, double arcsecPerPx) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.w = w;
            this.h = h;
            this.arcsecPerPx = arcsecPerPx;
        }

        /** The zenith's direction from the picture's up and the zenith's position angles (degrees from north through east). */
        public Crop up(double upPa, double zenithPa) {
            double[] u = upFromPa(upPa, zenithPa);
            upX = u[0];
            upY = u[1];
            return this;
        }

        /**
         * The Moonshot's stack of the low Sun ({@link MoonStack}, run without deconvolution so the colours' edges stay
         * where they are): its planes at its grid ({@code frameArcsecPerPx / gridS} a pixel), turned by its up and the
         * Sun's parallactic angle {@code zenithPa} (degrees; {@link SunGeo.View#q}). The planes are scaled to their top
         * at 1, so the burnt-white share must come from the frames ({@link GreenFlash#measure}). Its colours are the
         * brightness times each colour's smoothed share, so they share one edge: for the green rim use {@link #fromPlanes}
         * with the stack's own colours.
         */
        public static Crop fromStack(MoonStack.Result st, double frameArcsecPerPx, double zenithPa) {
            Crop c = new Crop(st.r, st.g, st.b, st.w, st.h, frameArcsecPerPx / Math.max(1e-9, st.gridS));
            if (!Double.isNaN(st.upPa) && !Double.isNaN(zenithPa)) c.up(st.upPa, zenithPa);
            c.whiteShare = 0;
            return c;
        }
    }

    /**
     * The colours as the camera saw them, the way to measure the rim: the stack's own red, green and blue ({@link
     * MoonStack.Result#cam}, with {@link MoonStack.Options#keepCam}), each merged from its own samples only, so each
     * colour's edge is where it fell (the stack's photo colours share the brightness's one edge, which would put the rim
     * at nothing). Scaled by one factor, the brightest colour's 99.5th percentile to 1, so the colours keep their ratios;
     * the zenith's direction from the stack's up and the Sun's parallactic angle {@code zenithPa}; burnt white from the
     * frames, so 0 here.
     */
    public static Crop fromPlanes(float[] r, float[] g, float[] b, int w, int h, double gridS, double upPa, double frameArcsecPerPx,
                                  double zenithPa) {
        float top = Math.max(top(r), Math.max(top(g), top(b)));
        float k = top > 1e-9f ? 1 / top : 1;
        Crop c = new Crop(times(r, k), times(g, k), times(b, k), w, h, frameArcsecPerPx / Math.max(1e-9, gridS));
        if (!Double.isNaN(upPa) && !Double.isNaN(zenithPa)) c.up(upPa, zenithPa);
        c.whiteShare = 0;
        return c;
    }

    /** A plane's 99.5th percentile. */
    static float top(float[] p) {
        if (p == null || p.length == 0) return 0;
        float[] a = p.clone();
        Arrays.sort(a);
        return a[Math.min(a.length - 1, (int) (0.995 * a.length))];
    }

    static float[] times(float[] p, float k) {
        float[] o = new float[p.length];
        for (int i = 0; i < p.length; i++) o[i] = p[i] * k;
        return o;
    }

    /** The zenith's direction in a picture whose up is at position angle {@code upPa}, the zenith at {@code zenithPa}. */
    public static double[] upFromPa(double upPa, double zenithPa) {
        if (Double.isNaN(upPa) || Double.isNaN(zenithPa)) return new double[]{0, -1};
        // a position angle turns counterclockwise from the picture's up (east is left with north up)
        double t = Math.toRadians(zenithPa - upPa);
        return new double[]{-Math.sin(t), -Math.cos(t)};
    }

    /** What was measured. NaN where it couldn't be. */
    public static final class Result {
        public boolean found;
        /** Why something wasn't measured ("" when everything was). */
        public String whyNot = "";
        public long ms;
        /** The fitted ellipse's middle (px, the picture's) and its half-width and half-height (px); the Sun's light's middle before a fit. */
        public double cx = Double.NaN, cy = Double.NaN, a = Double.NaN, b = Double.NaN;
        /** Width and height (arcminutes) and height over width; the textbook's, fitted the same way. */
        public double widthArcmin = Double.NaN, heightArcmin = Double.NaN, ratio = Double.NaN, predictedRatio = Double.NaN;
        /** The green and blue images' heights over the red one (arcseconds), and the textbook's, fitted the same way. */
        public double greenRed = Double.NaN, blueRed = Double.NaN, predictedGreenRed = Double.NaN, predictedBlueRed = Double.NaN;
        /** The brightest channel's peak (0..1 of the range) and the share of the Sun burnt white. */
        public double peak, whiteShare;
        /** The skyline in view, and cutting the Sun. */
        public boolean horizonInView, horizonCuts;
        /** The skyline's point under the Sun's middle (px, the picture's) and its apparent altitude there (degrees). */
        public double horizonX = Double.NaN, horizonY = Double.NaN, horizonAltDeg = Double.NaN;
        /** The share of the whole Sun above the skyline, and whether that's a sliver. */
        public double visibleFraction = Double.NaN;
        public boolean sliver;
        /** Its colour (green over red, linear), and its light (the three colours less the sky, over the exposure). */
        public double gr = Double.NaN, flux = Double.NaN;
        /** The top edge's height over the skyline (arcseconds). */
        public double topAboveArcsec = Double.NaN;
        /** Structure in the sky round it against the noise (1: smooth; much more: cloud). */
        public double rough = Double.NaN;
        /** The rays the shape was fitted to (true: used), and how many. */
        public boolean[] used;
        public int rays;
        /** The textbook's Sun for this picture (null without the ephemeris). */
        public Refraction.Prediction prediction;
        /** The skyline this picture saw: azimuths from the Sun's (degrees, right +) and apparent altitudes (degrees). */
        public double[] skyAz = new double[0], skyAlt = new double[0];
        /** How high the Sun's middle stood over the skyline (arcminutes): the higher, the less the horizon reading leans on the air near it. */
        public double refAboveArcmin = Double.NaN;
        /** The Sun's apparent altitude of its fitted middle, from the textbook (degrees). */
        public double centreAppDeg = Double.NaN;

        public String toString() {
            return String.format(Locale.US, "found %s, ratio %.4f (textbook %.4f), G-R %.2f\" (%.2f\"), B-R %.2f\" (%.2f\"), peak %.2f, white %.3f, "
                            + "horizon %s/%s at %.4f°, visible %.3f%s, G/R %.3f, rays %d%s", found, ratio, predictedRatio, greenRed, predictedGreenRed,
                    blueRed, predictedBlueRed, peak, whiteShare, horizonInView, horizonCuts, horizonAltDeg, visibleFraction, sliver ? " (sliver)" : "", gr,
                    rays, whyNot.isEmpty() ? "" : ": " + whyNot);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the picture

    /** The rays' directions, upright: {cos, sin} of {@code k} times 360°/{@link #RAYS} from the right, counterclockwise. */
    public static double[] ray(int k) {
        double t = 2 * Math.PI * k / RAYS;
        return new double[]{Math.cos(t), Math.sin(t)};
    }

    /** Measures one picture. */
    public static Result measure(Crop c) {
        Result o = new Result();
        o.ms = c.ms;
        double sc = c.arcsecPerPx;
        boolean ephem = !Double.isNaN(c.trueAltDeg) && c.semiDeg > 0 && sc > 0;
        double rExp = ephem ? c.semiDeg * 3600 / sc : Double.NaN;
        Light l = light(c.r, c.g, c.b, c.w, c.h, c.upX, c.upY, rExp);
        o.peak = l.peak;
        if (!l.found) {
            o.whyNot = "No Sun in the picture: behind a cloud, or already set.";
            return o;
        }
        o.found = true;
        o.whiteShare = Double.isNaN(c.whiteShare) ? l.white : c.whiteShare;
        o.cx = l.mx;
        o.cy = l.my;
        o.horizonInView = l.sky.found > 0;
        o.horizonCuts = l.cuts;
        o.gr = l.net[0] > 0 ? l.net[1] / l.net[0] : Double.NaN;
        o.flux = (l.net[0] + l.net[1] + l.net[2]) / c.exposure;
        o.rough = l.rough;
        if (o.whiteShare > MAX_WHITE) {
            o.whyNot = String.format(Locale.US, "The Sun is burnt white (%.0f%% of it): it needs a shorter exposure before it can be measured.",
                    Math.max(1, 100 * o.whiteShare));
            return o;
        }
        int w = c.w, h = c.h;
        double fullArea = ephem ? Math.abs(Refraction.area(Refraction.outline(c.trueAltDeg, c.semiDeg, c.factor, Refraction.EYE_NM, 360))) : Double.NaN;
        if (ephem) o.visibleFraction = Math.min(1.2, l.lit * sc * sc / fullArea);
        // the rays: from the light's middle, then again from the first ellipse's
        double[] rS = new double[RAYS], rC0 = new double[RAYS], rC1 = new double[RAYS], rC2 = new double[RAYS];
        boolean[] used = new boolean[RAYS], ok0 = new boolean[RAYS], ok1 = new boolean[RAYS], ok2 = new boolean[RAYS];
        double[] ex = new double[RAYS], ey = new double[RAYS], lv = new double[3];
        double oX = l.X(l.mx, l.my), oY = l.Y(l.mx, l.my);
        double lo = 0.4 * l.rPx, hi = 1.5 * l.rPx;
        double minStep = Math.max(10 * l.noise, 0.06 * (l.top - l.bg));
        float[][] ch = {c.r, c.g, c.b};
        Fit fit = null;
        int nUsed = 0;
        for (int pass = 0; pass < 2; pass++) {
            double ix = l.ix(oX, oY), iy = l.iy(oX, oY);
            nUsed = 0;
            for (int k = 0; k < RAYS; k++) {
                double[] d = ray(k);
                double dx = d[0] * l.rx + d[1] * l.ux, dy = d[0] * l.ry + d[1] * l.uy;
                rS[k] = edge(l.S, w, h, ix, iy, dx, dy, lo, hi, minStep, lv);
                used[k] = false;
                if (Double.isNaN(rS[k]) || rS[k] + IN1 + 1 > lv[2]) continue;
                ex[k] = oX + rS[k] * d[0];
                ey[k] = oY + rS[k] * d[1];
                double sy = l.sky.at(ex[k]);
                if (!Double.isNaN(sy) && ey[k] - sy < CUT_PX) continue;
                used[k] = true;
                nUsed++;
                if (pass == 1) {
                    rC0[k] = edgeNear(c.r, w, h, ix, iy, dx, dy, rS[k], 8 * l.chNoise[0], lv);
                    ok0[k] = !Double.isNaN(rC0[k]);
                    rC1[k] = edgeNear(c.g, w, h, ix, iy, dx, dy, rS[k], 8 * l.chNoise[1], lv);
                    ok1[k] = !Double.isNaN(rC1[k]);
                    rC2[k] = edgeNear(c.b, w, h, ix, iy, dx, dy, rS[k], 8 * l.chNoise[2], lv);
                    ok2[k] = !Double.isNaN(rC2[k]);
                }
            }
            fit = nUsed >= MIN_RAYS && covered(used) ? fitEllipse(ex, ey, used) : null;
            if (fit == null) break;
            if (pass == 0) {
                oX = fit.x0;
                oY = fit.y0;
            }
        }
        o.used = used;
        o.rays = nUsed;
        if (fit == null) {
            o.whyNot = l.cuts ? "Too little of the Sun is left above the skyline to measure its shape." : "The Sun's edge isn't clear enough to measure its shape.";
            topAndHorizon(o, l, null, null, sc, Double.NaN);
            return o;
        }
        o.cx = l.ix(fit.x0, fit.y0);
        o.cy = l.iy(fit.x0, fit.y0);
        o.a = fit.a;
        o.b = fit.b;
        o.widthArcmin = 2 * fit.a * sc / 60;
        o.heightArcmin = 2 * fit.b * sc / 60;
        o.ratio = fit.ratio();
        // each colour against the overall edge, on the rays where both colours have one
        boolean[] gr = new boolean[RAYS], br = new boolean[RAYS];
        int nGr = 0, nBr = 0;
        for (int k = 0; k < RAYS; k++) {
            gr[k] = used[k] && ok0[k] && ok1[k];
            br[k] = used[k] && ok0[k] && ok2[k];
            if (gr[k]) nGr++;
            if (br[k]) nBr++;
        }
        if (nGr >= MIN_COLOUR_RAYS) {
            double[] s0 = shift(oX, oY, rS, rC0, gr, fit), s1 = shift(oX, oY, rS, rC1, gr, fit);
            if (s0 != null && s1 != null) o.greenRed = (s1[2] - s0[2]) * sc;
        }
        if (nBr >= MIN_COLOUR_RAYS) {
            double[] s0 = shift(oX, oY, rS, rC0, br, fit), s2 = shift(oX, oY, rS, rC2, br, fit);
            if (s0 != null && s2 != null) o.blueRed = (s2[2] - s0[2]) * sc;
        }
        Refraction.Prediction p = null;
        if (ephem) {
            p = Refraction.predict(c.trueAltDeg, c.semiDeg, c.factor, used, gr);
            o.prediction = p;
            o.predictedRatio = p.ratio;
            o.predictedGreenRed = p.greenRed;
            if (!Double.isNaN(o.blueRed)) {
                Refraction.Prediction pb = Refraction.predict(c.trueAltDeg, c.semiDeg, c.factor, used, br);
                o.predictedBlueRed = pb.blueRed;
            }
            o.centreAppDeg = p.fitAltDeg();
        }
        topAndHorizon(o, l, fit, p, sc, o.centreAppDeg);
        if (Double.isNaN(o.greenRed) && o.whyNot.isEmpty()) o.whyNot = "The colours' edges are too faint to compare.";
        return o;
    }

    /** The skyline under the Sun, its altitude against the Sun's, and the top edge's height over it. */
    static void topAndHorizon(Result o, Light l, Fit fit, Refraction.Prediction p, double sc, double centreAppDeg) {
        double X = fit != null ? fit.x0 : l.X(l.mx, l.my);
        double sy = l.sky.at(X);
        if (!Double.isNaN(sy)) {
            o.horizonX = l.ix(X, sy);
            o.horizonY = l.iy(X, sy);
        }
        double top = fit != null ? fit.y0 + fit.b : l.topY;
        double tx = fit != null ? fit.x0 : l.topX;
        double st = l.sky.at(tx);
        if (!Double.isNaN(top) && !Double.isNaN(st)) o.topAboveArcsec = (top - st) * sc;
        if (fit == null || p == null || Double.isNaN(sy)) {
            o.sliver = l.cuts && o.visibleFraction < SLIVER;
            return;
        }
        o.sliver = l.cuts && o.visibleFraction < SLIVER;
        o.horizonAltDeg = centreAppDeg + (sy - fit.y0) * sc / 3600;
        o.refAboveArcmin = (fit.y0 - sy) * sc / 60;
        // the skyline's points this picture saw, against the Sun's azimuth
        int n = 0;
        for (double v : l.sky.y) if (!Double.isNaN(v)) n++;
        o.skyAz = new double[n];
        o.skyAlt = new double[n];
        double cos = Math.cos(Math.toRadians(centreAppDeg));
        int j = 0;
        for (int i = 0; i < l.sky.y.length; i++) {
            if (Double.isNaN(l.sky.y[i])) continue;
            o.skyAz[j] = (i - l.sky.half - fit.x0) * sc / 3600 / cos;
            o.skyAlt[j] = centreAppDeg + (l.sky.y[i] - fit.y0) * sc / 3600;
            j++;
        }
    }

    /** Used rays on both sides and over the top: enough to pin an upright ellipse. */
    static boolean covered(boolean[] used) {
        boolean right = false, left = false, top = false;
        int q = RAYS / 4, span = RAYS / 14;
        for (int d = -span; d <= span; d++) {
            right |= used[(d + RAYS) % RAYS];
            top |= used[q + d];
            left |= used[2 * q + d];
        }
        return right && left && top;
    }

    // ------------------------------------------------------------------------------------------------
    // the Sun's light in a picture (shared with GreenFlash's RAW frames)

    /** The Sun and the skyline in a picture: what both the picture's measurement and a RAW frame's need. */
    static final class Light {
        int w, h;
        float[] S;
        /** The picture's typical level and noise (the channels' sum), and each channel's noise. */
        double bg, noise;
        double[] chNoise = new double[3];
        /** The brightest channel (0..1) and the share of the Sun's pixels burnt white in any channel. */
        double peak, white;
        boolean found;
        /** The Sun's brightest 3x3 (the sum), its light's middle (px), its radius (px: given, or from its area). */
        double top, mx, my, rPx;
        /** Upright: the zenith (ux, uy), the horizon's right (rx, ry), from the picture's middle (ox, oy). */
        double ux, uy, rx, ry, ox, oy;
        Sky sky = new Sky();
        /** The skyline cuts the Sun. */
        boolean cuts;
        /** Pixels lit at least half their neighbourhood's brightest, above the skyline. */
        double lit;
        /** Each colour's light less the sky's (summed), its noise, and the sky round it's structure against the noise. */
        double[] net = new double[3], sig = new double[3];
        double rough = Double.NaN;
        /** The top edge (upright px) above the light's middle's column (topX). */
        double topY = Double.NaN, topX = Double.NaN;

        double X(double x, double y) {
            return (x - ox) * rx + (y - oy) * ry;
        }

        double Y(double x, double y) {
            return (x - ox) * ux + (y - oy) * uy;
        }

        double ix(double X, double Y) {
            return ox + X * rx + Y * ux;
        }

        double iy(double X, double Y) {
            return oy + X * ry + Y * uy;
        }
    }

    /** The skyline: for each upright column (i - half px right of the middle) its height (px up from the middle), NaN where none. */
    static final class Sky {
        int half;
        double[] y = new double[0];
        int found;
        double ground = Double.NaN, sky = Double.NaN;

        /** The skyline's height at upright X (px), between the columns found; NaN if none within 3 px. */
        double at(double x) {
            if (found == 0) return Double.NaN;
            double f = x + half;
            int i0 = (int) Math.floor(f);
            if (i0 >= 0 && i0 + 1 < y.length && !Double.isNaN(y[i0]) && !Double.isNaN(y[i0 + 1])) return y[i0] + (f - i0) * (y[i0 + 1] - y[i0]);
            int i = (int) Math.round(f);
            for (int d = 0; d <= 3; d++) {
                if (i - d >= 0 && i - d < y.length && !Double.isNaN(y[i - d])) return y[i - d];
                if (i + d >= 0 && i + d < y.length && !Double.isNaN(y[i + d])) return y[i + d];
            }
            return Double.NaN;
        }
    }

    /** The Sun's light and the skyline in planes {@code r, g, b} ({@code w} x {@code h}), up {@code (upX, upY)}, the Sun {@code rPx} across (NaN: unknown). */
    static Light light(float[] r, float[] g, float[] b, int w, int h, double upX, double upY, double rPx) {
        Light l = new Light();
        l.w = w;
        l.h = h;
        int n = w * h;
        float[] S = new float[n];
        for (int k = 0; k < n; k++) S[k] = r[k] + g[k] + b[k];
        l.S = S;
        double un = Math.hypot(upX, upY);
        l.ux = un > 0 ? upX / un : 0;
        l.uy = un > 0 ? upY / un : -1;
        l.rx = -l.uy;
        l.ry = l.ux;
        l.ox = (w - 1) / 2.0;
        l.oy = (h - 1) / 2.0;
        if (w < 16 || h < 16) return l;
        // the picture's typical level, and the noise from neighbours' differences
        int step = Math.max(1, (int) Math.sqrt(n / 20000.0));
        float[] lev = new float[(w / step + 1) * (h / step + 1)];
        float[][] dif = new float[4][lev.length];
        int m = 0;
        for (int y = 0; y < h - 1; y += step) {
            for (int x = 0; x < w - 1; x += step) {
                int k = y * w + x;
                lev[m] = S[k];
                dif[0][m] = Math.abs(S[k] - S[k + 1]);
                dif[1][m] = Math.abs(r[k] - r[k + 1]);
                dif[2][m] = Math.abs(g[k] - g[k + 1]);
                dif[3][m] = Math.abs(b[k] - b[k + 1]);
                m++;
            }
        }
        l.bg = quantile(lev, m, 0.5);
        // a close crop (the stack's) can be mostly Sun, its middle level the Sun's own: the sky is then at its edges
        l.bg = Math.min(l.bg, edges(S, w, h));
        l.noise = Math.max(1e-6, quantile(dif[0], m, 0.5) * 1.4826 / Math.sqrt(2));
        for (int c = 0; c < 3; c++) l.chNoise[c] = Math.max(1e-6, quantile(dif[c + 1], m, 0.5) * 1.4826 / Math.sqrt(2));
        // the Sun: the brightest 3x3 patch
        int at = -1;
        double top = -1;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int k = y * w + x;
                if (S[k] <= top) continue;
                double v = (S[k - w - 1] + S[k - w] + S[k - w + 1] + S[k - 1] + S[k] + S[k + 1] + S[k + w - 1] + S[k + w] + S[k + w + 1]) / 9.0;
                if (v > top) {
                    top = v;
                    at = k;
                }
            }
        }
        l.top = top;
        if (at < 0 || !(top > l.bg + 12 * l.noise) || !(top > 2 * l.bg)) return l;
        l.found = true;
        // its pixels: joined to the brightest, over a share of it
        double thr = l.bg + SUN_LEVEL * (top - l.bg);
        int[] comp = new int[n];
        boolean[] in = new boolean[n];
        int cn = 0;
        comp[cn++] = at;
        in[at] = true;
        for (int q = 0; q < cn; q++) {
            int k = comp[q], x = k % w, y = k / w;
            for (int dy = -1; dy <= 1; dy++) {
                int yy = y + dy;
                if (yy < 0 || yy >= h) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx;
                    if (xx < 0 || xx >= w) continue;
                    int j = yy * w + xx;
                    if (in[j] || S[j] < thr) continue;
                    in[j] = true;
                    comp[cn++] = j;
                }
            }
        }
        double sw = 0, sx = 0, sy = 0;
        int burnt = 0;
        int x0 = w, y0 = h, x1 = 0, y1 = 0;
        for (int q = 0; q < cn; q++) {
            int k = comp[q], x = k % w, y = k / w;
            double v = S[k] - l.bg;
            sw += v;
            sx += v * x;
            sy += v * y;
            double mxc = Math.max(r[k], Math.max(g[k], b[k]));
            l.peak = Math.max(l.peak, mxc);
            if (mxc >= WHITE) burnt++;
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
        }
        l.white = burnt / (double) cn;
        l.mx = sx / sw;
        l.my = sy / sw;
        l.rPx = rPx > 0 ? rPx : Math.max(4, Math.sqrt(cn / Math.PI));
        skyline(l);
        // lit: at least half its neighbourhood's brightest (7 x 7), above the skyline; touching the skyline: cut
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        float[] mx = new float[bw * bh], tmp = new float[bw * bh];
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                float v = 0;
                for (int d = -3; d <= 3; d++) {
                    int xx = x0 + x + d;
                    if (xx >= 0 && xx < w) v = Math.max(v, S[(y0 + y) * w + xx]);
                }
                tmp[y * bw + x] = v;
            }
        }
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                float v = 0;
                for (int d = -3; d <= 3; d++) {
                    int yy = y + d;
                    if (yy >= 0 && yy < bh) v = Math.max(v, tmp[yy * bw + x]);
                }
                mx[y * bw + x] = v;
            }
        }
        int touching = 0;
        for (int q = 0; q < cn; q++) {
            int k = comp[q], x = k % w, y = k / w;
            double half = l.bg + 0.5 * (mx[(y - y0) * bw + (x - x0)] - l.bg);
            if (S[k] < half) continue;
            double X = l.X(x, y), Y = l.Y(x, y), s = l.sky.at(X);
            if (!Double.isNaN(s) && Y < s) continue;
            l.lit++;
            if (!Double.isNaN(s) && Y - s < 2.5) touching++;
        }
        l.cuts = touching >= 3;
        photometry(l, r, g, b);
        // the top edge above the light's middle
        double[] lv = new double[3];
        double mX = l.X(l.mx, l.my), mY = l.Y(l.mx, l.my);
        double st = edgeUp(S, w, h, l, mX, mY, lv);
        if (!Double.isNaN(st)) {
            l.topY = mY + st;
            l.topX = mX;
        }
        return l;
    }

    /** The skyline up each upright column: where the ground's dark gives way to sky (or the Sun). */
    static void skyline(Light l) {
        Sky k = l.sky;
        int w = l.w, h = l.h;
        float[] S = l.S;
        int half = (int) Math.ceil(Math.hypot(w, h) / 2) + 1;
        k.half = half;
        k.y = new double[2 * half + 1];
        Arrays.fill(k.y, Double.NaN);
        // the levels away from the Sun: the darkest (the ground) and the sky
        int step = Math.max(1, (int) Math.sqrt(w * h / 30000.0));
        float[] far = new float[(w / step + 1) * (h / step + 1)];
        int m = 0;
        double away = 1.3 * l.rPx + 4;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                if (Math.hypot(x - l.mx, y - l.my) > away) far[m++] = S[y * w + x];
            }
        }
        if (m < 100) return;
        double ground = quantile(far, m, 0.05), sky = quantile(far, m, 0.75);
        if (!(sky - ground > 10 * l.noise) || !(sky > 2.5 * Math.max(0, ground) + 4 * l.noise)) return;
        k.ground = ground;
        k.sky = sky;
        double T = ground + 0.35 * (sky - ground), bottomMax = ground + 0.5 * (sky - ground);
        double[] col = new double[2 * half + 2];
        for (int i = 0; i < k.y.length; i++) {
            double X = i - half;
            int cm = 0;
            double yStart = Double.NaN;
            for (int Y = -half; Y <= half; Y++) {
                double x = l.ix(X, Y), y = l.iy(X, Y);
                if (x < 0 || y < 0 || x > w - 1 || y > h - 1) {
                    if (cm > 0) break;
                    continue;
                }
                if (cm == 0) yStart = Y;
                col[cm++] = at(S, w, h, x, y);
            }
            if (cm < 16) continue;
            if ((col[0] + col[1] + col[2]) / 3 > bottomMax) continue;
            int cross = -1;
            for (int j = 1; j + 1 < cm; j++) {
                if ((col[j - 1] + col[j] + col[j + 1]) / 3 > T) {
                    cross = j;
                    break;
                }
            }
            if (cross < 0) continue;
            double below = mean(col, cm, cross - 6, cross - 3), above = mean(col, cm, cross + 3, cross + 6);
            if (above - below < 6 * l.noise) continue;
            double hv = (below + above) / 2, yc = Double.NaN;
            for (int j = Math.max(0, cross - 5); j < Math.min(cm - 1, cross + 5); j++) {
                if (col[j] < hv && col[j + 1] >= hv) {
                    yc = j + (hv - col[j]) / (col[j + 1] - col[j]);
                    break;
                }
            }
            if (Double.isNaN(yc)) continue;
            k.y[i] = yStart + yc;
        }
        // a running median of five columns, and lone points dropped
        double[] sm = new double[k.y.length];
        Arrays.fill(sm, Double.NaN);
        double[] win = new double[5];
        for (int i = 0; i < k.y.length; i++) {
            if (Double.isNaN(k.y[i])) continue;
            int c = 0;
            for (int d = -2; d <= 2; d++) if (i + d >= 0 && i + d < k.y.length && !Double.isNaN(k.y[i + d])) win[c++] = k.y[i + d];
            if (c < 3) continue;
            Arrays.sort(win, 0, c);
            sm[i] = win[c / 2];
        }
        k.y = sm;
        k.found = 0;
        for (double v : sm) if (!Double.isNaN(v)) k.found++;
    }

    /** Each colour's light over the Sun less the sky round it (a plane fitted to a ring) and the ground's level below the skyline. */
    static void photometry(Light l, float[] r, float[] g, float[] b) {
        int w = l.w, h = l.h;
        float[][] ch = {r, g, b};
        double Rp = 1.12 * l.rPx + 6, Ra = Rp + 2, Rb = Rp + 2 + Math.max(6, 0.08 * l.rPx);
        int x0 = Math.max(0, (int) Math.floor(l.mx - Rb - 12)), x1 = Math.min(w - 1, (int) Math.ceil(l.mx + Rb + 12));
        int y0 = Math.max(0, (int) Math.floor(l.my - Rb - 12)), y1 = Math.min(h - 1, (int) Math.ceil(l.my + Rb + 12));
        // the ring's planes: sums of 1, X, Y and their products, and of each colour against them
        double[][] A = new double[3][3];
        double[][] B = new double[4][3];
        double[] vv = new double[4];
        int ringN = 0;
        double difS = 0;
        int difN = 0;
        int gcap = 4000, gn = 0;
        float[][] gs = new float[3][gcap];
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double d = Math.hypot(x - l.mx, y - l.my);
                double X = l.X(x, y), Y = l.Y(x, y), s = l.sky.at(X);
                int k = y * w + x;
                if (d >= Ra && d <= Rb && (Double.isNaN(s) || Y >= s + 3)) {
                    double[] f = {1, X, Y};
                    for (int i = 0; i < 3; i++) {
                        for (int j = 0; j < 3; j++) A[i][j] += f[i] * f[j];
                        for (int c = 0; c < 3; c++) B[c][i] += f[i] * ch[c][k];
                        B[3][i] += f[i] * l.S[k];
                    }
                    for (int c = 0; c < 3; c++) vv[c] += ch[c][k] * (double) ch[c][k];
                    vv[3] += l.S[k] * (double) l.S[k];
                    ringN++;
                    if (x + 1 <= x1 && Math.hypot(x + 1 - l.mx, y - l.my) >= Ra) {
                        double e = l.S[k] - l.S[k + 1];
                        difS += e * e;
                        difN++;
                    }
                } else if (!Double.isNaN(s) && Y < s - SPILL - 1 && d <= Rb + 12 && gn < gcap) {
                    for (int c = 0; c < 3; c++) gs[c][gn] = ch[c][k];
                    gn++;
                }
            }
        }
        double[][] plane = new double[4][];
        double[] rms = new double[4];
        for (int c = 0; c < 4; c++) {
            plane[c] = ringN >= 30 ? solve3(A, B[c]) : null;
            if (plane[c] == null) {
                plane[c] = new double[]{c < 3 ? l.sky.sky / 3 : l.sky.sky, 0, 0};
                if (Double.isNaN(plane[c][0])) plane[c][0] = c < 3 ? l.bg / 3 : l.bg;
            }
            // the residual's spread: sum v^2 less the fitted part
            if (ringN > 3) {
                double fitPart = 0;
                for (int i = 0; i < 3; i++) fitPart += plane[c][i] * B[c][i];
                rms[c] = Math.sqrt(Math.max(0, (vv[c] - fitPart) / (ringN - 3)));
            }
        }
        double[] groundLev = new double[3];
        for (int c = 0; c < 3; c++) groundLev[c] = gn > 10 ? quantile(gs[c], gn, 0.5) : Double.isNaN(l.sky.ground) ? 0 : l.sky.ground / 3;
        double pix = difN > 10 ? Math.sqrt(difS / difN / 2) : l.noise;
        l.rough = rms[3] / Math.max(1e-9, pix);
        // the light over the Sun's disk, above the skyline, and the few rows its blur spills below it
        int nA = 0, nB = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (Math.hypot(x - l.mx, y - l.my) > Rp) continue;
                double X = l.X(x, y), Y = l.Y(x, y), s = l.sky.at(X);
                int k = y * w + x;
                if (Double.isNaN(s) || Y >= s) {
                    for (int c = 0; c < 3; c++) l.net[c] += ch[c][k] - (plane[c][0] + plane[c][1] * X + plane[c][2] * Y);
                    nA++;
                } else if (Y >= s - SPILL) {
                    for (int c = 0; c < 3; c++) l.net[c] += ch[c][k] - groundLev[c];
                    nB++;
                }
            }
        }
        for (int c = 0; c < 3; c++) {
            double rc = rms[c] > 0 ? rms[c] : l.chNoise[c];
            l.sig[c] = Math.sqrt(nA * rc * rc + nB * l.chNoise[c] * l.chNoise[c]);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // edges

    /**
     * The edge on a ray from (ox, oy) along (dx, dy) (px): the steepest fall between {@code lo} and {@code hi} from the
     * start, then the point half-way between the plateau just inside and the sky just outside; NaN if the step is
     * under {@code minStep}. {@code lv} gets {inside, outside, how far the ray stays in the picture}.
     */
    static double edge(float[] P, int w, int h, double ox, double oy, double dx, double dy, double lo, double hi, double minStep, double[] lv) {
        double rMax = border(w, h, ox, oy, dx, dy);
        lv[2] = rMax;
        double end = Math.min(hi + IN1 + 1.5, rMax);
        int m = (int) Math.floor(end / STEP);
        if (m * STEP < lo + IN1 + 1) return Double.NaN;
        double[] p = new double[m + 1];
        for (int i = 0; i <= m; i++) p[i] = at(P, w, h, ox + i * STEP * dx, oy + i * STEP * dy);
        int d1 = (int) Math.round(1 / STEP);
        int i0 = Math.max(d1, (int) (lo / STEP)), i1 = Math.min(m - d1, (int) ((end - IN1 - 0.5) / STEP));
        double best = 0;
        int peak = -1;
        for (int i = i0; i <= i1; i++) {
            double f = p[i - d1] - p[i + d1];
            if (f > best) {
                best = f;
                peak = i;
            }
        }
        if (peak < 0) return Double.NaN;
        return crossing(p, m, peak * STEP, minStep, lv);
    }

    /** A colour's edge on the same ray near the overall edge at {@code rRef} (px), NaN if its step is under {@code minStep}. */
    static double edgeNear(float[] P, int w, int h, double ox, double oy, double dx, double dy, double rRef, double minStep, double[] lv) {
        double end = Math.min(rRef + IN1 + 1.5, border(w, h, ox, oy, dx, dy));
        int m = (int) Math.floor(end / STEP);
        if (m * STEP < rRef + IN1 || rRef < IN1 + 1) return Double.NaN;
        double[] p = new double[m + 1];
        int from = Math.max(0, (int) ((rRef - IN1 - 1) / STEP));
        for (int i = from; i <= m; i++) p[i] = at(P, w, h, ox + i * STEP * dx, oy + i * STEP * dy);
        return crossing(p, m, rRef, minStep, lv);
    }

    /** Where a profile (samples {@link #STEP} apart) crosses half-way between its levels just inside and outside r0, nearest r0. */
    static double crossing(double[] p, int m, double r0, double minStep, double[] lv) {
        double pin = mean(p, m + 1, (int) Math.round((r0 - IN1) / STEP), (int) Math.round((r0 - IN0) / STEP));
        double pout = mean(p, m + 1, (int) Math.round((r0 + IN0) / STEP), (int) Math.round((r0 + IN1) / STEP));
        lv[0] = pin;
        lv[1] = pout;
        if (!(pin - pout >= minStep)) return Double.NaN;
        double half = (pin + pout) / 2, best = Double.NaN, bd = Double.MAX_VALUE;
        int a = Math.max(0, (int) Math.floor((r0 - IN0) / STEP)), b = Math.min(m - 1, (int) Math.ceil((r0 + IN0) / STEP));
        for (int i = a; i < b; i++) {
            if (p[i] >= half && p[i + 1] < half) {
                double x = (i + (p[i] - half) / (p[i] - p[i + 1])) * STEP;
                if (Math.abs(x - r0) < bd) {
                    bd = Math.abs(x - r0);
                    best = x;
                }
            }
        }
        return best;
    }

    /** The top edge straight up from (X, Y) upright (its distance, px), NaN if none: the last fall from the brightest above. */
    static double edgeUp(float[] S, int w, int h, Light l, double X, double Y, double[] lv) {
        double ix = l.ix(X, Y), iy = l.iy(X, Y);
        double rMax = border(w, h, ix, iy, l.ux, l.uy);
        double end = Math.min(1.6 * l.rPx + IN1, rMax);
        int m = (int) Math.floor(end / STEP);
        if (m < 8) return Double.NaN;
        double[] p = new double[m + 1];
        int top = 0;
        for (int i = 0; i <= m; i++) {
            p[i] = at(S, w, h, ix + i * STEP * l.ux, iy + i * STEP * l.uy);
            if (p[i] > p[top]) top = i;
        }
        double pout = mean(p, m + 1, m - (int) (3 / STEP), m);
        double half = (p[top] + Math.min(pout, l.bg + 0.3 * (p[top] - l.bg))) / 2;
        for (int i = top; i < m; i++) if (p[i] >= half && p[i + 1] < half) return (i + (p[i] - half) / (p[i] - p[i + 1])) * STEP;
        return Double.NaN;
    }

    /** How far a ray from (ox, oy) along (dx, dy) stays inside the picture, a pixel in from its edge. */
    static double border(int w, int h, double ox, double oy, double dx, double dy) {
        double t = Double.MAX_VALUE;
        if (dx > 1e-9) t = Math.min(t, (w - 2 - ox) / dx);
        else if (dx < -1e-9) t = Math.min(t, (1 - ox) / dx);
        if (dy > 1e-9) t = Math.min(t, (h - 2 - oy) / dy);
        else if (dy < -1e-9) t = Math.min(t, (1 - oy) / dy);
        return Math.max(0, t);
    }

    /** A plane's value between its pixels' centres (bilinear). */
    static double at(float[] P, int w, int h, double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        if (x0 < 0) x0 = 0;
        if (y0 < 0) y0 = 0;
        if (x0 > w - 2) x0 = w - 2;
        if (y0 > h - 2) y0 = h - 2;
        double tx = Math.max(0, Math.min(1, x - x0)), ty = Math.max(0, Math.min(1, y - y0));
        int k = y0 * w + x0;
        return (P[k] * (1 - tx) + P[k + 1] * tx) * (1 - ty) + (P[k + w] * (1 - tx) + P[k + w + 1] * tx) * ty;
    }

    static double mean(double[] p, int n, int a, int b) {
        a = Math.max(0, a);
        b = Math.min(n - 1, b);
        if (b < a) return Double.NaN;
        double s = 0;
        for (int i = a; i <= b; i++) s += p[i];
        return s / (b - a + 1);
    }

    /** The middle level of a picture's outermost two rows and columns. */
    static double edges(float[] S, int w, int h) {
        float[] e = new float[4 * (w + h)];
        int m = 0;
        for (int y = 0; y < h; y++) {
            boolean row = y < 2 || y >= h - 2;
            for (int x = 0; x < w; x++) {
                if (row || x < 2 || x >= w - 2) e[m++] = S[y * w + x];
                else x = w - 3;
            }
        }
        return quantile(e, m, 0.5);
    }

    static double quantile(float[] v, int n, double q) {
        if (n <= 0) return Double.NaN;
        float[] c = Arrays.copyOf(v, n);
        Arrays.sort(c);
        return c[Math.max(0, Math.min(n - 1, (int) Math.round(q * (n - 1))))];
    }

    // ------------------------------------------------------------------------------------------------
    // fitting (the picture's and the textbook's alike)

    /** An ellipse with upright axes: its middle, half-width a and half-height b, and the points' spread off it. */
    public static final class Fit {
        public double x0, y0, a, b, rms;
        public int n;

        /** Height over width. */
        public double ratio() {
            return b / a;
        }
    }

    /**
     * The ellipse {@code ((x - x0) / a)^2 + ((y - y0) / b)^2 = 1} through the points {@code used}, by least squares on
     * {@code A x^2 + B y^2 + C x + D y = 1} about their mean; null if they don't make one.
     */
    public static Fit fitEllipse(double[] x, double[] y, boolean[] used) {
        double mx = 0, my = 0;
        int n = 0;
        for (int k = 0; k < x.length; k++) {
            if (!used[k]) continue;
            mx += x[k];
            my += y[k];
            n++;
        }
        if (n < 6) return null;
        mx /= n;
        my /= n;
        double[][] m = new double[4][5];
        for (int k = 0; k < x.length; k++) {
            if (!used[k]) continue;
            double u = x[k] - mx, v = y[k] - my;
            double[] f = {u * u, v * v, u, v};
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) m[i][j] += f[i] * f[j];
                m[i][4] += f[i];
            }
        }
        double[] s = solve(m, 4);
        if (s == null || !(s[0] > 0) || !(s[1] > 0)) return null;
        double u0 = -s[2] / (2 * s[0]), v0 = -s[3] / (2 * s[1]);
        double G = 1 + s[0] * u0 * u0 + s[1] * v0 * v0;
        if (!(G > 0)) return null;
        Fit f = new Fit();
        f.x0 = mx + u0;
        f.y0 = my + v0;
        f.a = Math.sqrt(G / s[0]);
        f.b = Math.sqrt(G / s[1]);
        f.n = n;
        double ss = 0;
        for (int k = 0; k < x.length; k++) {
            if (!used[k]) continue;
            double e = Math.hypot((x[k] - f.x0) / f.a, (y[k] - f.y0) / f.b) - 1;
            ss += e * e;
        }
        f.rms = Math.sqrt(ss / n) * Math.sqrt(f.a * f.b);
        return f;
    }

    /**
     * A colour's shift against the overall edge: on each ray {@code used} (from (ox, oy), along {@link #ray}), the
     * colour's edge {@code rCh} less the overall {@code rRef}, fitted as {@code c0 + n . (dx, dy)} over the outline's
     * slant on that ray (n the fitted ellipse's outward normal): {c0 (a uniform growth), dx, dy}, or null.
     */
    public static double[] shift(double ox, double oy, double[] rRef, double[] rCh, boolean[] used, Fit f) {
        double[][] m = new double[3][4];
        int n = 0;
        for (int k = 0; k < RAYS; k++) {
            if (!used[k] || Double.isNaN(rCh[k]) || !(rCh[k] > 0)) continue;
            double[] d = ray(k);
            double px = ox + rRef[k] * d[0] - f.x0, py = oy + rRef[k] * d[1] - f.y0;
            double nx = px / (f.a * f.a), ny = py / (f.b * f.b), nn = Math.hypot(nx, ny);
            if (nn <= 0) continue;
            nx /= nn;
            ny /= nn;
            double c = nx * d[0] + ny * d[1];
            if (c < 0.3) continue;
            double[] q = {1 / c, nx / c, ny / c};
            double dv = rCh[k] - rRef[k];
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) m[i][j] += q[i] * q[j];
                m[i][3] += q[i] * dv;
            }
            n++;
        }
        if (n < 8) return null;
        return solve(m, 3);
    }

    /** Solves {@code A s = b} for 3 unknowns ({@code A} 3x3, {@code b} its right side); null if singular. */
    static double[] solve3(double[][] A, double[] b) {
        double[][] m = new double[3][4];
        for (int i = 0; i < 3; i++) {
            System.arraycopy(A[i], 0, m[i], 0, 3);
            m[i][3] = b[i];
        }
        return solve(m, 3);
    }

    /** Gaussian elimination with pivoting on an n x (n + 1) system (changed in place); null if singular. */
    static double[] solve(double[][] m, int n) {
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            if (Math.abs(m[p][c]) < 1e-300) return null;
            double[] t = m[c];
            m[c] = m[p];
            m[p] = t;
            for (int r = 0; r < n; r++) {
                if (r == c) continue;
                double f = m[r][c] / m[c][c];
                if (f == 0) continue;
                for (int k = c; k <= n; k++) m[r][k] -= f * m[c][k];
            }
        }
        double[] s = new double[n];
        for (int i = 0; i < n; i++) s[i] = m[i][n] / m[i][i];
        return s;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "The air has squashed the Sun to 85% as tall as it is wide; the textbook says 86% at this height: a normal evening." */
    public static String squashWords(Result r, boolean morning) {
        if (r == null) return "";
        if (!r.found || Double.isNaN(r.ratio)) return r.whyNot;
        long m = Math.round(r.ratio * 100);
        if (Double.isNaN(r.predictedRatio)) return String.format(Locale.US, "The air has squashed the Sun to %d%% as tall as it is wide.", m);
        return String.format(Locale.US, "The air has squashed the Sun to %d%% as tall as it is wide; the textbook says %d%% at this height: %s", m,
                Math.round(r.predictedRatio * 100), squashVerdict(r.ratio - r.predictedRatio, morning));
    }

    /** What a difference from the textbook's squash (measured less predicted) says about the air. */
    public static String squashVerdict(double d, boolean morning) {
        if (Math.abs(d) <= SQUASH_OK) return morning ? "a normal morning." : "a normal evening.";
        if (d < -SQUASH_LOTS) return "a lot more than the textbook: a layer of cold air near the ground is bending the light extra, the kind that makes green flashes.";
        if (d < 0) return "a little more than the textbook: cool air near the ground is bending the light a little extra.";
        return "less than the textbook: warm air near the ground is bending the light less than usual.";
    }

    /** The green rim in a sentence, for one picture. */
    public static String rimWords(Result r) {
        if (r == null || Double.isNaN(r.greenRed)) return "";
        String t = Double.isNaN(r.predictedGreenRed) ? "" : String.format(Locale.US, " (the textbook says %.1f\")", r.predictedGreenRed);
        return String.format(Locale.US, "Air bends green light a little more than red, so the Sun's green image sits %.1f\" above its red one%s: "
                + "a green rim on top and a red rim underneath, too thin for your eye but not for the 5x.", r.greenRed, t);
    }
}
