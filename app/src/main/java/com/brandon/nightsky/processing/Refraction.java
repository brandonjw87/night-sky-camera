package com.brandon.nightsky.processing;

/**
 * How the air bends the light of the low Sun (3.9, the Sunset Lab). Light coming in at a slant passes from thin air
 * into thicker air and bends down toward it, so everything in the sky looks a little higher than it really is: half a
 * degree at the horizon (more than the Sun's own width), five arcminutes at 10° up, a few seconds of arc overhead.
 * <ul>
 * <li><b>How much:</b> Bennett's formula (1982) from the apparent altitude, {@code R = cot(h + 7.31/(h + 4.4))} in
 * arcminutes, with the small correction Meeus gives (Astronomical Algorithms, chapter 16), good to about 0.015'
 * against the Pulkovo tables; and Sæmundsson's (1986) from the true altitude, {@code R = 1.02 cot(h + 10.3/(h + 5.11))}.
 * Both are for air at 1010 hPa and 10 °C; other air bends in proportion to its density, so they are scaled by
 * {@code (P / 1010) (283 / (273 + T))}.</li>
 * <li><b>The squashed Sun:</b> the bending grows quickly toward the horizon, so the Sun's bottom edge is lifted more than
 * its top and the disk looks squashed, most of all at the bottom: an egg lying on its side. Here every point of the
 * true disk is lifted by the bending at its own height, and the outline that makes is measured exactly as the camera's
 * picture is ({@link SunsetLook}: edge points on rays from the middle, an ellipse with upright axes fitted to them),
 * so the textbook's squash and the measured one are like for like.</li>
 * <li><b>Colours:</b> the bending is in proportion to the air's refractivity {@code n - 1}, which is a little larger for
 * shorter wavelengths: Edlén's formula (1966) for standard air (15 °C, 1013.25 hPa) gives 2.780e-4 at 540 nm (green) and
 * 2.768e-4 at 610 nm (red). So the Sun's green image sits higher than its red one, by 0.43% of the bending (a little
 * more near the horizon, where a ray trace through the US Standard Atmosphere (1976) gives 1.09 times that at 0°, 1.04
 * at 2°, 1.01 at 5°): about 10" at the horizon, a green rim on top and a red rim underneath. The standard formulas are
 * taken to be for the eye's wavelength, about 574 nm.</li>
 * <li><b>How fast it sinks:</b> the true altitude falls at {@code 15' cos(lat) cos(dec) sin(H) / cos(h)} a minute, H
 * the Sun's hour angle (15' of arc a minute, a turn a day): 15' a minute at the equator, slower farther from it, where
 * the Sun goes down at a slant.</li>
 * </ul>
 * Angles are degrees unless a name says otherwise; refraction comes in arcminutes, colour offsets in arcseconds.
 */
public final class Refraction {
    private Refraction() {}

    /** The air the standard formulas are for: 1010 hPa and 10 °C. */
    public static final double STD_HPA = 1010, STD_C = 10;
    /** The camera's colours' effective wavelengths (nm): red, green, blue. */
    public static final double RED_NM = 610, GREEN_NM = 540, BLUE_NM = 460;
    /** The wavelength the standard refraction is taken to be for (nm): the eye's. */
    public static final double EYE_NM = 574;
    /** The Sun's hour angle grows this many arcminutes a minute of time (a turn a day). */
    public static final double HOUR_RATE = 15;
    /** Bennett's formula is used down to this apparent altitude (degrees): lower, the ground is in the way. */
    public static final double LOWEST = -2;
    /** Points round the predicted outline. */
    static final int OUTLINE = 720;
    static final double ARCSEC_PER_RAD = 180 * 3600 / Math.PI;

    /** Bennett (1982): the bending (arcminutes) at an apparent altitude, standard air, with Meeus's correction. */
    public static double bennett(double appAltDeg) {
        double h = Math.max(LOWEST, appAltDeg);
        double r = 1 / Math.tan(Math.toRadians(h + 7.31 / (h + 4.4)));
        return r - 0.06 * Math.sin(Math.toRadians(14.7 * r + 13));
    }

    /** Sæmundsson (1986): the bending (arcminutes) at a true altitude, standard air. */
    public static double saemundsson(double trueAltDeg) {
        double h = Math.max(LOWEST - 0.7, trueAltDeg);
        return 1.02 / Math.tan(Math.toRadians(h + 10.3 / (h + 5.11)));
    }

    /** The air's density against the standard's: {@code (P / 1010) (283 / (273 + T))}. */
    public static double factor(double pressureHpa, double tempC) {
        return (pressureHpa / STD_HPA) * (283 / (273 + tempC));
    }

    /** Edlén (1966): the refractivity {@code n - 1} of standard air (15 °C, 1013.25 hPa) at a wavelength (nm). */
    public static double refractivity(double nm) {
        double s2 = 1e6 / (nm * nm);
        return (8342.13 + 2406030 / (130 - s2) + 15997 / (38.9 - s2)) * 1e-8;
    }

    /** The refractivity at a wavelength in other air: in proportion to its density (the gas law). */
    public static double refractivity(double nm, double pressureHpa, double tempC) {
        return refractivity(nm) * (pressureHpa / 1013.25) * (288.15 / (273.15 + tempC));
    }

    /** The air's refractivity at a wavelength against the eye's light's. */
    public static double relative(double nm) {
        return refractivity(nm) / refractivity(EYE_NM);
    }

    /** How much more the colours part near the horizon than the refractivity alone says: 1.09 at 0°, 1.04 at 2°, 1.01 at 5°. */
    public static double beta(double appAltDeg) {
        return 1 + 0.09 * Math.exp(-Math.max(0, appAltDeg) / 2.4);
    }

    /** The bending (arcminutes) at an apparent altitude in air {@code factor}, for light {@code rel} times as refracted as the eye's. */
    public static double bend(double appAltDeg, double factor, double rel) {
        return factor * (1 + beta(appAltDeg) * (rel - 1)) * bennett(appAltDeg);
    }

    /** The true altitude of what's seen at an apparent altitude, in air {@code factor}, at the eye's wavelength. */
    public static double apparentToTrue(double appAltDeg, double factor) {
        return appAltDeg - factor * bennett(appAltDeg) / 60;
    }

    /** As above at a wavelength (nm). */
    public static double apparentToTrue(double appAltDeg, double factor, double nm) {
        return appAltDeg - bend(appAltDeg, factor, relative(nm)) / 60;
    }

    /** Where something at a true altitude is seen (degrees): Bennett's formula turned round exactly, at the eye's wavelength. */
    public static double trueToApparent(double trueAltDeg, double factor) {
        return invert(trueAltDeg, factor, 1);
    }

    /** As above at a wavelength (nm). */
    public static double trueToApparent(double trueAltDeg, double factor, double nm) {
        return invert(trueAltDeg, factor, relative(nm));
    }

    /** The apparent altitude {@code a} with {@code a - bend(a) / 60 = t}, by Newton's method. */
    static double invert(double t, double factor, double rel) {
        double a = t + factor * saemundsson(t) / 60;
        for (int i = 0; i < 12; i++) {
            double f = a - bend(a, factor, rel) / 60 - t;
            double d = 1 - (bend(a + 1e-4, factor, rel) - bend(a - 1e-4, factor, rel)) / 2e-4 / 60;
            double step = f / Math.max(0.2, d);
            a -= step;
            if (Math.abs(step) < 1e-10) break;
        }
        return a;
    }

    /** The green image's height over the red one, or any two wavelengths' (arcseconds), at an apparent altitude. */
    public static double dispersion(double appAltDeg, double nm1, double nm2, double factor) {
        return factor * bennett(appAltDeg) * 60 * beta(appAltDeg) * (relative(nm1) - relative(nm2));
    }

    /**
     * The refracted Sun's outline at a wavelength: each point of the true disk (its centre {@code trueAltDeg} up, radius
     * {@code semiDeg}) lifted by the bending at its own height, seen on the sky's tangent plane round where the true
     * centre appears: {x0, y0, x1, y1, ...} in arcseconds, x along the horizon (right), y up. {@code n} points,
     * starting at the top and going clockwise (toward the right first).
     */
    public static double[] outline(double trueAltDeg, double semiDeg, double factor, double nm, int n) {
        double rel = relative(nm);
        double c = Math.toRadians(trueAltDeg), s = Math.toRadians(semiDeg);
        double cc = Math.toRadians(invert(trueAltDeg, factor, rel));
        double[] out = new double[2 * n];
        for (int i = 0; i < n; i++) {
            double phi = 2 * Math.PI * i / n;
            // the point at angle phi (from up toward the right) on the true disk
            double sinAlt = Math.sin(c) * Math.cos(s) + Math.cos(c) * Math.sin(s) * Math.cos(phi);
            double alt = Math.asin(sinAlt);
            double az = Math.atan2(Math.sin(phi) * Math.sin(s) * Math.cos(c), Math.cos(s) - Math.sin(c) * sinAlt);
            // lifted by the bending at its own height (the azimuth stays)
            double app = Math.toRadians(invert(Math.toDegrees(alt), factor, rel));
            // onto the tangent plane at the apparent centre
            double d = Math.sin(cc) * Math.sin(app) + Math.cos(cc) * Math.cos(app) * Math.cos(az);
            out[2 * i] = Math.cos(app) * Math.sin(az) / d * ARCSEC_PER_RAD;
            out[2 * i + 1] = (Math.cos(cc) * Math.sin(app) - Math.sin(cc) * Math.cos(app) * Math.cos(az)) / d * ARCSEC_PER_RAD;
        }
        return out;
    }

    /** The textbook's Sun, measured as the picture is. */
    public static final class Prediction {
        /** The height over the width of the fitted ellipse, its width and height (arcminutes). */
        public double ratio = Double.NaN, widthArcmin = Double.NaN, heightArcmin = Double.NaN;
        /** Where the true centre appears (degrees), and the fitted ellipse's middle above that (arcseconds). */
        public double centreAppDeg = Double.NaN, fitAboveArcsec;
        /** The green and blue images' heights over the red one, fitted as the picture's are (arcseconds). */
        public double greenRed = Double.NaN, blueRed = Double.NaN;
        /** The same from the plain formula at the apparent height of the middle (arcseconds). */
        public double greenRedPlain = Double.NaN, blueRedPlain = Double.NaN;
        /** The whole disk's area (square arcseconds). */
        public double area;

        /** The fitted middle's apparent altitude (degrees). */
        public double fitAltDeg() {
            return centreAppDeg + fitAboveArcsec / 3600;
        }
    }

    /**
     * The textbook's squash and colour offsets for the Sun's true centre {@code trueAltDeg} up (its radius
     * {@code semiDeg}) in air {@code factor}, measured exactly as {@link SunsetLook} measures the picture: edge points on
     * {@link SunsetLook#RAYS} rays from the middle (first from the disk's middle, then again from the ellipse fitted to
     * those), only the rays {@code used} (null: all; the ones the picture lost to the trees or its edge are left out here
     * too), an ellipse with upright axes fitted to them, and each colour's shift from the ray-by-ray differences of its
     * edge on the rays {@code colourUsed} (null: the same).
     */
    public static Prediction predict(double trueAltDeg, double semiDeg, double factor, boolean[] used, boolean[] colourUsed) {
        Prediction p = new Prediction();
        p.centreAppDeg = invert(trueAltDeg, factor, 1);
        double[] eye = outline(trueAltDeg, semiDeg, factor, EYE_NM, OUTLINE);
        p.area = Math.abs(area(eye));
        int n = SunsetLook.RAYS;
        double[] o = centroid(eye), r = new double[n], ex = new double[n], ey = new double[n];
        boolean[] use = new boolean[n];
        SunsetLook.Fit fit = null;
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < n; k++) {
                double[] d = SunsetLook.ray(k);
                r[k] = hit(eye, o[0], o[1], d[0], d[1]);
                use[k] = (used == null || used[k]) && r[k] > 0;
                ex[k] = o[0] + r[k] * d[0];
                ey[k] = o[1] + r[k] * d[1];
            }
            SunsetLook.Fit f = SunsetLook.fitEllipse(ex, ey, use);
            if (f == null) return p;
            fit = f;
            // the second pass's rays come from the first fit's middle, as the picture's do
            if (pass == 0) o = new double[]{f.x0, f.y0};
        }
        p.ratio = fit.ratio();
        p.widthArcmin = 2 * fit.a / 60;
        p.heightArcmin = 2 * fit.b / 60;
        p.fitAboveArcsec = fit.y0;
        // each colour's edge on the same rays from the same middle, against the eye's
        boolean[] cu = new boolean[n];
        for (int k = 0; k < n; k++) cu[k] = use[k] && (colourUsed == null || colourUsed[k]);
        double[] dy = new double[3];
        double[] nms = {RED_NM, GREEN_NM, BLUE_NM};
        for (int ch = 0; ch < 3; ch++) {
            double rel = relative(nms[ch]);
            double[] line = outline(trueAltDeg, semiDeg, factor, nms[ch], OUTLINE);
            // the colour's outline is drawn round where its own true centre appears: lift it onto the eye's plane
            double lift = (invert(trueAltDeg, factor, rel) - p.centreAppDeg) * 3600;
            double[] rc = new double[n];
            for (int k = 0; k < n; k++) {
                if (!cu[k]) continue;
                double[] d = SunsetLook.ray(k);
                rc[k] = hit(line, o[0], o[1] - lift, d[0], d[1]);
            }
            double[] s = SunsetLook.shift(o[0], o[1], r, rc, cu, fit);
            dy[ch] = s == null ? Double.NaN : s[2];
        }
        p.greenRed = dy[1] - dy[0];
        p.blueRed = dy[2] - dy[0];
        p.greenRedPlain = dispersion(p.fitAltDeg(), GREEN_NM, RED_NM, factor);
        p.blueRedPlain = dispersion(p.fitAltDeg(), BLUE_NM, RED_NM, factor);
        return p;
    }

    /** The predicted squash (height over width) of the Sun's true centre {@code trueAltDeg} up, all rays. */
    public static double squash(double trueAltDeg, double semiDeg, double factor) {
        return predict(trueAltDeg, semiDeg, factor, null, null).ratio;
    }

    /** A closed polygon's signed area. */
    static double area(double[] p) {
        int n = p.length / 2;
        double s = 0;
        for (int i = 0, j = n - 1; i < n; j = i++) s += p[2 * j] * p[2 * i + 1] - p[2 * i] * p[2 * j + 1];
        return s / 2;
    }

    /** A closed polygon's area centroid. */
    static double[] centroid(double[] p) {
        int n = p.length / 2;
        double a = 0, cx = 0, cy = 0;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double c = p[2 * j] * p[2 * i + 1] - p[2 * i] * p[2 * j + 1];
            a += c;
            cx += (p[2 * j] + p[2 * i]) * c;
            cy += (p[2 * j + 1] + p[2 * i + 1]) * c;
        }
        return new double[]{cx / (3 * a), cy / (3 * a)};
    }

    /** Where a ray from (ox, oy) along (dx, dy) leaves a closed polygon: its distance (the farthest crossing), or -1. */
    static double hit(double[] p, double ox, double oy, double dx, double dy) {
        int n = p.length / 2;
        double best = -1;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double ax = p[2 * j] - ox, ay = p[2 * j + 1] - oy, bx = p[2 * i] - ox, by = p[2 * i + 1] - oy;
            double ex = bx - ax, ey = by - ay;
            double den = dx * ey - dy * ex;
            if (Math.abs(den) < 1e-12) continue;
            // the ray t (dx, dy) = a + u e
            double t = (ax * ey - ay * ex) / den, u = (ax * dy - ay * dx) / den;
            if (u < 0 || u > 1 || t <= 0) continue;
            best = Math.max(best, t);
        }
        return best;
    }

    /**
     * How fast the Sun's true altitude falls (arcminutes a minute; negative while it climbs) at latitude {@code latDeg},
     * declination {@code decDeg} and hour angle {@code haDeg} (west positive: the afternoon).
     */
    public static double sinkRate(double latDeg, double decDeg, double haDeg) {
        double f = Math.toRadians(latDeg), d = Math.toRadians(decDeg), h = Math.toRadians(haDeg);
        double sinAlt = Math.sin(f) * Math.sin(d) + Math.cos(f) * Math.cos(d) * Math.cos(h);
        double cosAlt = Math.sqrt(Math.max(1e-12, 1 - sinAlt * sinAlt));
        return HOUR_RATE * Math.cos(f) * Math.cos(d) * Math.sin(h) / cosAlt;
    }

    /** The Sun's sink rate (arcminutes a minute) at a time and place, from its declination and hour angle now. */
    public static double sinkRate(long ms, double latDeg, double lonDeg) {
        double jd = Astro.jdUtc(ms);
        double[] s = Astro.sunOfDate(Astro.jdTt(jd));
        double ra = Math.atan2(s[1], s[0]), dec = Math.asin(Math.max(-1, Math.min(1, s[2])));
        double ha = Astro.gast(jd) + Math.toRadians(lonDeg) - ra;
        return sinkRate(latDeg, Math.toDegrees(dec), Math.toDegrees(Math.atan2(Math.sin(ha), Math.cos(ha))));
    }
}
