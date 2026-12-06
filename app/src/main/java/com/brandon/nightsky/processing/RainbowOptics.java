package com.brandon.nightsky.processing;

import java.util.HashMap;
import java.util.Map;

/**
 * A rainbow worked out from the physics (3.10, the Rainbow Lab), so that a measured bow can be set beside the
 * textbook's.
 * <ul>
 * <li><b>Water.</b> How much a raindrop bends light is water's refractive index, a little more for violet than for red:
 * the IAPWS formula (R9-97, the international standard for water) at the air's temperature, divided by the air's own
 * index (Edlén), because a raindrop bends light coming from air, not from a vacuum. At 20 °C in yellow light it is
 * {@link #WATER_D} = 1.33299; violet 1.343, red 1.330. Salt water bends more (1.339 for sea water).</li>
 * <li><b>Descartes (1637).</b> Light going into a drop, reflecting once inside it and coming out is turned round by an
 * amount that depends on where it hit the drop; at one place the turn is least, and light piles up there: that pile-up
 * is the bow, 42.08° from the shadow of your head ({@link HaloOptics#rainbow}). Twice reflected: the second bow,
 * 50.89°. Each colour has its own index, so its own radius: red 42.3°, violet 40.6° (Newton's colours).</li>
 * <li><b>Airy (1838).</b> Light is a wave, so the bow is not a sharp line: near Descartes's angle the light's waves add
 * and cancel, as {@code Ai²(−g)} (Airy's function, {@link #ai}), {@code g} the angle from Descartes's in units of
 * {@link #scale}, which grows as the drops get smaller ({@code (λ / a)^(2/3)}). The brightest stripe sits a little
 * inside Descartes's angle (0.3° for half-millimetre drops, 0.9° for tenth-of-a-millimetre ones), and inside it come
 * fainter stripes: the supernumerary bows, which Young explained in 1803 as light waves adding up and cancelling. Their
 * spacing says how big the drops are ({@link #dropFromSpacing}).</li>
 * <li><b>Real rain.</b> The drops are not all one size ({@link Spread}: a spread of sizes washes the fainter stripes
 * out) and the Sun is not a point: its disk, half a degree across and darker at its edge, smears every colour's bow by
 * that much ({@link #sunKernel}).</li>
 * <li><b>The colours.</b> Every wavelength from 400 to 700 nm its own bow, mixed as the eye's (and the camera's) three
 * colours see them (the CIE 1931 colour-matching functions, into sRGB), balanced so that plain sunlight comes out white,
 * as the camera's daylight white balance does ({@link #rgb}).</li>
 * </ul>
 * Angles in degrees unless said; {@code rho} is the angle from the antisolar point (the bow's radius), {@code u} the
 * angle from Descartes's angle toward the bow's bright side (inward for the main bow, outward for the second).
 */
public final class RainbowOptics {
    private RainbowOptics() {}

    static final double DEG = Math.PI / 180;

    // ------------------------------------------------------------------------------------------------
    // water

    /** The wavelengths the bow is worked out at (nm): violet to red, 400 to 700 every 10. */
    public static final int NM0 = 400, NM_STEP = 10, NL = 31;
    /** Sodium's yellow light (nm), where water's index is quoted. */
    public static final double NM_D = 589.3;
    /** The temperature the textbook's water is at (°C). */
    public static final double TEXTBOOK_C = 20;

    /** IAPWS R9-97's coefficients and its ultraviolet and infrared resonances (micrometres over 0.589). */
    private static final double[] IAPWS = {0.244257733, 0.00974634476, -0.00373234996, 0.000268678472, 0.0015892057, 0.00245934259,
            0.90070492, -0.0166626219};
    private static final double LUV = 0.229202, LIR = 5.432937;

    /** Water's density (kilograms a litre) at {@code tC} °C (Tanaka et al. 2001). */
    public static double density(double tC) {
        return 0.999974950 * (1 - (tC - 3.983035) * (tC - 3.983035) * (tC + 301.797) / (522528.9 * (tC + 69.34881)));
    }

    /** Water's refractive index against a vacuum (IAPWS R9-97) at a wavelength (nm) and temperature (°C). */
    public static double waterVacuum(double nm, double tC) {
        double T = (tC + 273.15) / 273.15, rho = density(tC), L = nm / 589.0, L2 = L * L;
        double s = IAPWS[0] + IAPWS[1] * rho + IAPWS[2] * T + IAPWS[3] * L2 * T + IAPWS[4] / L2 + IAPWS[5] / (L2 - LUV * LUV)
                + IAPWS[6] / (L2 - LIR * LIR) + IAPWS[7] * rho * rho;
        double q = s * rho;
        return Math.sqrt((1 + 2 * q) / (1 - q));
    }

    /** Air's refractive index (Edlén 1966, standard air) at a wavelength (nm) and temperature (°C). */
    public static double air(double nm, double tC) {
        double s2 = 1e6 / (nm * nm);
        double ns = 1e-8 * (8342.54 + 2406147 / (130 - s2) + 15998 / (38.9 - s2));
        return 1 + ns * 288.15 / (273.15 + tC);
    }

    /** Water's index relative to the air round it: what bends light in a raindrop. */
    public static double water(double nm, double tC) {
        return waterVacuum(nm, tC) / air(nm, tC);
    }

    /** The textbook's water: 20 °C, yellow light, relative to air (1.33299). */
    public static final double WATER_D = water(NM_D, TEXTBOOK_C);

    /** Each model wavelength's index less the yellow's, for water at 20 °C (salt or warmth shift the whole curve, not its slope). */
    static final double[] DN = new double[NL];

    static {
        for (int i = 0; i < NL; i++) DN[i] = water(nm(i), TEXTBOOK_C) - WATER_D;
    }

    /** The model's i-th wavelength (nm). */
    public static double nm(int i) {
        return NM0 + NM_STEP * i;
    }

    /** The index at a wavelength for drops whose yellow-light index is {@code nD}. */
    public static double index(double nD, double nm) {
        return nD + water(nm, TEXTBOOK_C) - WATER_D;
    }

    // ------------------------------------------------------------------------------------------------
    // Descartes

    /** The bow's radius (degrees) for {@code k} reflections inside the drop at index {@code n}: Descartes's angle. */
    public static double radius(int k, double n) {
        return HaloOptics.rainbow(k, n);
    }

    /**
     * The index that puts the bow at {@code radiusDeg} (by halving: the main bow shrinks as the index grows, the second
     * grows); NaN outside 1.2 to 1.6.
     */
    public static double indexFromRadius(int k, double radiusDeg) {
        double lo = 1.2, hi = 1.6;
        double rLo = radius(k, lo), rHi = radius(k, hi);
        if (!(radiusDeg >= Math.min(rLo, rHi) && radiusDeg <= Math.max(rLo, rHi))) return Double.NaN;
        for (int it = 0; it < 60; it++) {
            double m = (lo + hi) / 2;
            boolean below = k == 1 ? radius(k, m) > radiusDeg : radius(k, m) < radiusDeg;
            if (below) lo = m;
            else hi = m;
        }
        return (lo + hi) / 2;
    }

    /** The gap between the two bows (degrees, second less main) at index {@code n}: 8.81° for the textbook's water. */
    public static double gap(double n) {
        return radius(2, n) - radius(1, n);
    }

    /**
     * The index whose bows stand {@code gapDeg} apart (by halving; NaN outside 1.2 to 1.6). The gap needs no lens scale:
     * a camera 1% out moves the main bow 0.29°, the gap 0.01°.
     */
    public static double indexFromGap(double gapDeg) {
        double lo = 1.2, hi = 1.6;
        if (!(gapDeg >= gap(lo) && gapDeg <= gap(hi))) return Double.NaN;
        for (int it = 0; it < 60; it++) {
            double m = (lo + hi) / 2;
            if (gap(m) < gapDeg) lo = m;
            else hi = m;
        }
        return (lo + hi) / 2;
    }

    /** The angle of incidence of the bow's own ray (radians): cos² i = (n² − 1) / (k (k + 2)). */
    static double incidence(int k, double n) {
        return Math.acos(Math.sqrt((n * n - 1) / (k * (k + 2))));
    }

    /**
     * How sharply the turn grows either side of the least (h'', the deviation's second derivative against the impact
     * parameter sin i, at the bow's ray): 9.80 for the main bow, 55.8 for the second. The bigger, the narrower the bow.
     */
    public static double curvature(int k, double n) {
        double i = incidence(k, n), si = Math.sin(i), ci = Math.cos(i);
        double sr = si / n, cr = Math.sqrt(1 - sr * sr);
        return 2 * si / (ci * ci * ci) - 2 * (k + 1) * sr / (n * n * cr * cr * cr);
    }

    /** The share of the light that comes back along the bow's ray (Fresnel: in, k reflections inside, out), both polarisations' mean. */
    public static double fresnel(int k, double n) {
        double i = incidence(k, n), ci = Math.cos(i), sr = Math.sin(i) / n, cr = Math.sqrt(1 - sr * sr);
        double rs = (ci - n * cr) / (ci + n * cr), rp = (n * ci - cr) / (n * ci + cr);
        rs *= rs;
        rp *= rp;
        return 0.5 * ((1 - rs) * (1 - rs) * Math.pow(rs, k) + (1 - rp) * (1 - rp) * Math.pow(rp, k));
    }

    /**
     * A bow's strength against the other's for the same drops: its share of the light over its curvature to the 2/3
     * (Airy's integral): the second bow's peak is 0.13 of the main bow's for one wavelength and one drop size.
     */
    public static double strength(int k, double n) {
        return fresnel(k, n) * Math.pow(curvature(k, n), -2.0 / 3);
    }

    // ------------------------------------------------------------------------------------------------
    // Airy

    /** Airy's function's value and slope at 0. */
    private static final double AI0 = 0.355028053887817239, AIP0 = 0.258819403792806798;
    /** The asymptotic series' coefficients u_k. */
    private static final double U1 = 0.0694444444444444, U2 = 0.0371334876543210, U3 = 0.0379930591278006, U4 = 0.0576491904126608;

    /** Where Ai²(−g) is brightest: the bow (g = 1.0188), then its supernumeraries. */
    public static final double[] AIRY_MAX = {1.018793, 3.248198, 4.820099, 6.163307, 7.372177};
    /** Where Ai(−g) is zero: the dark gaps between them. */
    public static final double[] AIRY_ZERO = {2.338107, 4.087949, 5.520560, 6.786708};
    /** The main stripe's full width at half its brightness, in g (from 0.092 to 1.722). */
    public static final double AIRY_FWHM = 1.630;

    /** Airy's function Ai(x): its power series near 0, the asymptotic forms far out either side. */
    public static double ai(double x) {
        if (x > 5) {
            double z = 2.0 / 3 * x * Math.sqrt(x), iz = 1 / z;
            return Math.exp(-z) / (2 * Math.sqrt(Math.PI) * Math.sqrt(Math.sqrt(x))) * (1 + iz * (-U1 + iz * (U2 + iz * (-U3 + iz * U4))));
        }
        if (x < -7) {
            double xx = -x, z = 2.0 / 3 * xx * Math.sqrt(xx), iz = 1 / z, iz2 = iz * iz;
            double p = 1 - U2 * iz2 + U4 * iz2 * iz2, q = U1 * iz - U3 * iz2 * iz;
            return (Math.sin(z + Math.PI / 4) * p - Math.cos(z + Math.PI / 4) * q) / (Math.sqrt(Math.PI) * Math.sqrt(Math.sqrt(xx)));
        }
        double x3 = x * x * x, f = 1, g = x, tf = 1, tg = x;
        for (int k = 1; k < 120; k++) {
            tf *= x3 / ((3.0 * k - 1) * (3.0 * k));
            tg *= x3 / ((3.0 * k) * (3.0 * k + 1));
            f += tf;
            g += tg;
            if (Math.abs(tf) + Math.abs(tg) < 1e-17 * (1 + Math.abs(f) + Math.abs(g))) break;
        }
        return AI0 * f - AIP0 * g;
    }

    /**
     * The Airy scale (degrees): one unit of g is this far on the sky, {@code (h''/2)^(1/3) (λ / 2πa)^(2/3)} radians, for
     * drops of radius {@code aMm} (mm) at wavelength {@code nm}.
     */
    public static double scale(int k, double n, double nm, double aMm) {
        double lam = nm * 1e-6;
        return Math.cbrt(curvature(k, n) / 2) * Math.pow(lam / (2 * Math.PI * aMm), 2.0 / 3) / DEG;
    }

    /** How far the brightest stripe sits from Descartes's angle (degrees, toward the bow's bright side: inward for the main bow). */
    public static double peakShift(int k, double n, double nm, double aMm) {
        return AIRY_MAX[0] * scale(k, n, nm, aMm);
    }

    /** The gap between the bow's brightest stripe and its first supernumerary (degrees). */
    public static double supernumeraryGap(int k, double n, double nm, double aMm) {
        return (AIRY_MAX[1] - AIRY_MAX[0]) * scale(k, n, nm, aMm);
    }

    /** Turned round: the drops' radius (mm) whose first supernumerary stands {@code gapDeg} inside the bow at {@code nm}. */
    public static double dropFromSpacing(int k, double n, double nm, double gapDeg) {
        if (!(gapDeg > 0)) return Double.NaN;
        // gap = dG (h''/2)^(1/3) (λ / 2πa)^(2/3): a = λ / 2π (dG (h''/2)^(1/3) / gap)^(3/2)
        double lam = nm * 1e-6, c = (AIRY_MAX[1] - AIRY_MAX[0]) * Math.cbrt(curvature(k, n) / 2) / (gapDeg * DEG);
        return lam / (2 * Math.PI) * Math.pow(c, 1.5);
    }

    /** One wavelength and drops all one size, the Sun a point: the bow's light at radius {@code rhoDeg} (any units, the same for both bows). */
    public static double airyLight(int k, double n, double nm, double aMm, double rhoDeg) {
        double r = radius(k, n), s = scale(k, n, nm, aMm);
        double g = (k == 1 ? r - rhoDeg : rhoDeg - r) / s;
        double a = ai(-g);
        return strength(k, n) * Math.pow(aMm, 7.0 / 3) * Math.pow(nm / 550.0, -1.0 / 3) * a * a;
    }

    // ------------------------------------------------------------------------------------------------
    // drops of many sizes

    /** Ai²(−g), kept in a table: g every {@link #A_STEP} from {@link #A_LO} to {@link #A_HI}. */
    static final double A_LO = -12, A_HI = 220, A_STEP = 0.002;
    private static float[] airy2;

    static synchronized float[] airy2Table() {
        if (airy2 != null) return airy2;
        int n = (int) Math.round((A_HI - A_LO) / A_STEP) + 1;
        float[] t = new float[n];
        for (int i = 0; i < n; i++) {
            double a = ai(-(A_LO + i * A_STEP));
            t[i] = (float) (a * a);
        }
        airy2 = t;
        return t;
    }

    /** Ai²(−g) from the table (0 far out on the dark side; past its end, the stripes' mean, 1 / (2π√g)). */
    static double airy2(float[] t, double g) {
        if (g <= A_LO) return 0;
        if (g >= A_HI) return 1 / (2 * Math.PI * Math.sqrt(g));
        double x = (g - A_LO) / A_STEP;
        int i = (int) x;
        double f = x - i;
        return t[i] + f * (t[i + 1] - t[i]);
    }

    /**
     * Drops whose sizes spread round a middle one (log-normal, {@code sigma} its spread: 0.15 is sizes 15% either way):
     * the light {@code F(g) = Σ w r^(7/3) Ai²(−g r^(2/3)) / Σ w r^(7/3)} over the sizes {@code r} times the middle one,
     * g in the middle size's units (a drop's light grows as its radius to the 7/3). Far enough inside, the sizes' stripes
     * fall out of step and only their mean is left: past {@link #washed}, F is that mean.
     */
    public static final class Spread {
        public final double sigma;
        /** Where the stripes are washed out (g), and F every {@link #F_STEP} from {@link #F_LO} to there. */
        final double gWashed;
        final float[] f;
        /** The mean's factor: F = mean / sqrt(g) out there. */
        final double meanK;
        static final double F_LO = -10, F_STEP = 0.004, F_MAX = 200;

        Spread(double sigma) {
            this.sigma = sigma;
            float[] t = airy2Table();
            gWashed = washed(sigma);
            int nz = sigma > 0 ? 161 : 1;
            double[] r = new double[nz], w = new double[nz];
            double wSum = 0, mSum = 0;
            for (int i = 0; i < nz; i++) {
                double z = nz == 1 ? 0 : -4 + 8.0 * i / (nz - 1);
                r[i] = Math.exp(sigma * z);
                w[i] = Math.exp(-z * z / 2) * Math.pow(r[i], 7.0 / 3);
                wSum += w[i];
                mSum += Math.exp(-z * z / 2) * r[i] * r[i];
            }
            meanK = mSum / wSum / (2 * Math.PI);
            int n = (int) Math.ceil((Math.min(gWashed, F_MAX) - F_LO) / F_STEP) + 2;
            f = new float[n];
            for (int j = 0; j < n; j++) {
                double g = F_LO + j * F_STEP, s = 0;
                for (int i = 0; i < nz; i++) s += w[i] * airy2(t, g * Math.pow(r[i], 2.0 / 3));
                f[j] = (float) (s / wSum);
            }
        }

        /**
         * Where a spread of sizes washes the stripes out (g): the sizes' phases there differ by π either way (their
         * oscillation is then e^(-2π²), a billionth, of the mean); infinite for drops all one size.
         */
        static double washed(double sigma) {
            return sigma > 1e-6 ? Math.pow(1.5 * Math.PI / sigma, 2.0 / 3) : Double.POSITIVE_INFINITY;
        }

        /** F(g). */
        public double at(double g) {
            if (g <= F_LO) return 0;
            double x = (g - F_LO) / F_STEP;
            int i = (int) x;
            if (i + 1 >= f.length) return g > 0 ? meanK / Math.sqrt(g) : 0;
            double fr = x - i;
            return f[i] + fr * (f[i + 1] - f[i]);
        }
    }

    private static final Map<Long, Spread> SPREADS = new HashMap<Long, Spread>();

    /** The spread of sizes {@code sigma} (kept: worked out once). */
    public static Spread spread(double sigma) {
        long key = Math.round(Math.max(0, sigma) * 10000);
        synchronized (SPREADS) {
            Spread s = SPREADS.get(key);
            if (s == null) {
                s = new Spread(key / 10000.0);
                SPREADS.put(key, s);
            }
            return s;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the Sun's disk

    /** The Sun's radius (degrees, the year's mean) and how much darker its edge is (limb darkening: 1 − u (1 − μ)). */
    public static final double SUN_DEG = 0.267, LIMB = 0.6;

    /**
     * The Sun's disk seen across the bow: each point of the disk makes its own bow, shifted by how far the point is from
     * the disk's middle along the bow's radius, so the bow is smeared by the disk's light summed along strips square to
     * the radius ({@code 2 (1 − u) Y + u π Y² / 2R}, Y the strip's half-length). Taps every {@code du} degrees, summing to 1.
     */
    public static double[] sunKernel(double du) {
        int h = (int) Math.ceil(SUN_DEG / du);
        double[] k = new double[2 * h + 1];
        double sum = 0;
        for (int j = -h; j <= h; j++) {
            double s = 0;
            for (int q = 0; q < 10; q++) {
                double x = (j - 0.5 + (q + 0.5) / 10) * du;
                double y2 = SUN_DEG * SUN_DEG - x * x;
                if (y2 <= 0) continue;
                double y = Math.sqrt(y2);
                s += 2 * (1 - LIMB) * y + LIMB * Math.PI * y2 / (2 * SUN_DEG);
            }
            k[j + h] = s;
            sum += s;
        }
        for (int j = 0; j < k.length; j++) k[j] /= sum;
        return k;
    }

    // ------------------------------------------------------------------------------------------------
    // colour

    /** The CIE 1931 colour-matching functions (x̄, ȳ, z̄), 400 to 700 nm every 10. */
    static final double[][] CMF = {
            {0.01431, 0.000396, 0.06785}, {0.04351, 0.00121, 0.2074}, {0.13438, 0.004, 0.6456}, {0.2839, 0.0116, 1.3856},
            {0.34828, 0.023, 1.74706}, {0.3362, 0.038, 1.77211}, {0.2908, 0.06, 1.6692}, {0.19536, 0.09098, 1.28764},
            {0.09564, 0.13902, 0.81295}, {0.03201, 0.20802, 0.46518}, {0.0049, 0.323, 0.272}, {0.0093, 0.503, 0.1582},
            {0.06327, 0.71, 0.07825}, {0.1655, 0.862, 0.04216}, {0.2904, 0.954, 0.0203}, {0.43345, 0.99495, 0.00875},
            {0.5945, 0.995, 0.0039}, {0.7621, 0.952, 0.0021}, {0.9163, 0.87, 0.00165}, {1.0263, 0.757, 0.0011},
            {1.0622, 0.631, 0.0008}, {1.0026, 0.503, 0.00034}, {0.85445, 0.381, 0.00019}, {0.6424, 0.265, 0.00005},
            {0.4479, 0.175, 0.00002}, {0.2835, 0.107, 0}, {0.1649, 0.061, 0}, {0.0874, 0.032, 0},
            {0.04677, 0.017, 0}, {0.0227, 0.00821, 0}, {0.011359, 0.004102, 0}};
    /** XYZ into linear sRGB (D65). */
    static final double[][] SRGB = {{3.2406, -1.5372, -0.4986}, {-0.9689, 1.8758, 0.0415}, {0.0557, -0.2040, 1.0570}};
    /** The Sun's colour: a body at 5800 K. */
    public static final double SUN_K = 5800;

    /** Planck's law (relative) at a wavelength (nm) and temperature (K). */
    public static double planck(double nm, double kelvin) {
        double l = nm * 1e-9;
        return 1e-30 / (Math.pow(l, 5) * (Math.exp(1.438777e-2 / (l * kelvin)) - 1));
    }

    /** The CIE colour-matching functions at any wavelength from 400 to 700 nm (between the table's steps, in a straight line). */
    public static double[] cmf(double nm) {
        double x = (nm - NM0) / NM_STEP;
        if (x <= 0) return CMF[0].clone();
        if (x >= NL - 1) return CMF[NL - 1].clone();
        int i = (int) x;
        double f = x - i;
        double[] o = new double[3];
        for (int c = 0; c < 3; c++) o[c] = CMF[i][c] + f * (CMF[i + 1][c] - CMF[i][c]);
        return o;
    }

    /** Linear sRGB from XYZ. */
    public static double[] toRgb(double[] xyz) {
        double[] o = new double[3];
        for (int r = 0; r < 3; r++) o[r] = SRGB[r][0] * xyz[0] + SRGB[r][1] * xyz[1] + SRGB[r][2] * xyz[2];
        return o;
    }

    /**
     * Each model wavelength's share of the red, green and blue (linear sRGB from the CIE functions and sunlight's
     * spectrum), scaled so that every wavelength at 1 (plain sunlight) is white (1, 1, 1): the camera's daylight balance.
     */
    static final double[][] W = new double[NL][3];

    static {
        double[] white = new double[3];
        double[][] rgb = new double[NL][];
        for (int i = 0; i < NL; i++) {
            double s = planck(nm(i), SUN_K);
            rgb[i] = toRgb(new double[]{s * CMF[i][0], s * CMF[i][1], s * CMF[i][2]});
            for (int c = 0; c < 3; c++) white[c] += rgb[i][c];
        }
        for (int i = 0; i < NL; i++) for (int c = 0; c < 3; c++) W[i][c] = rgb[i][c] / white[c];
    }

    /** The model's i-th wavelength's red, green and blue per unit of light (a copy). */
    public static double[] weights(int i) {
        return W[i].clone();
    }

    /** Linear light's brightness from red, green and blue (Rec. 709). */
    public static double luminance(double r, double g, double b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    // ------------------------------------------------------------------------------------------------
    // a whole bow

    /**
     * One bow's light for drops of radius {@code aMm} (their sizes spread by {@code sigma}), each wavelength's profile
     * across Descartes's angle with the Sun's disk smeared in: {@code p[λ][j]} at u = {@link #U_LO} + j {@link #DU} degrees
     * toward the bright side. Where the bow lands is left to {@link #rgb}, so one pattern serves any index.
     */
    public static final class Pattern {
        public final int k;
        public final double aMm, sigma;
        final float[][] p;

        Pattern(int k, double aMm, double sigma, float[][] p) {
            this.k = k;
            this.aMm = aMm;
            this.sigma = sigma;
            this.p = p;
        }

        /** Wavelength {@code i}'s light at {@code u} degrees from its Descartes angle (toward the bright side). */
        double at(int i, double u) {
            if (u <= U_LO) return 0;
            float[] q = p[i];
            double x = (u - U_LO) / DU;
            int j = (int) x;
            if (j + 1 >= q.length) return q[q.length - 1] * Math.sqrt(U_HI / Math.max(U_HI, u));
            double f = x - j;
            return q[j] + f * (q[j + 1] - q[j]);
        }
    }

    /** The patterns' grid: u from {@code U_LO} to {@code U_HI} every {@code DU} degrees. */
    public static final double U_LO = -9, U_HI = 20, DU = 0.01;

    /** A bow's pattern ({@code k} 1 the main bow, 2 the second) for drops of radius {@code aMm} mm, spread {@code sigma}. */
    public static Pattern pattern(int k, double aMm, double sigma) {
        Spread sp = spread(sigma);
        double[] sun = sunKernel(DU);
        int h = sun.length / 2, n = (int) Math.round((U_HI - U_LO) / DU) + 1;
        float[][] p = new float[NL][];
        double[] raw = new double[n + 2 * h];
        for (int i = 0; i < NL; i++) {
            double ni = WATER_D + DN[i], s = scale(k, ni, nm(i), aMm);
            double amp = strength(k, ni) * Math.pow(aMm, 7.0 / 3) * Math.pow(nm(i) / 550.0, -1.0 / 3);
            for (int j = 0; j < raw.length; j++) raw[j] = amp * sp.at((U_LO + (j - h) * DU) / s);
            float[] q = new float[n];
            for (int j = 0; j < n; j++) {
                double acc = 0;
                for (int t = 0; t < sun.length; t++) acc += sun[t] * raw[j + t];
                q[j] = (float) acc;
            }
            p[i] = q;
        }
        return new Pattern(k, aMm, sigma, p);
    }

    /** Each model wavelength's Descartes radius for drops of yellow-light index {@code nD}. */
    public static double[] radii(int k, double nD) {
        double[] r = new double[NL];
        for (int i = 0; i < NL; i++) r[i] = radius(k, nD + DN[i]);
        return r;
    }

    /**
     * The bow's linear red, green and blue at radius {@code rho} (sunlight's white is (1, 1, 1) per unit of light),
     * its wavelengths at {@code radii} ({@link #radii}).
     */
    public static void rgb(Pattern pat, double[] radii, double rho, double[] out) {
        double r = 0, g = 0, b = 0;
        for (int i = 0; i < NL; i++) {
            double u = pat.k == 1 ? radii[i] - rho : rho - radii[i];
            double v = pat.at(i, u);
            if (v == 0) continue;
            r += v * W[i][0];
            g += v * W[i][1];
            b += v * W[i][2];
        }
        out[0] = r;
        out[1] = g;
        out[2] = b;
    }

    /** The bow's red, green and blue ({@code [3][n]}) at each of {@code rho}, for index {@code nD}. */
    public static double[][] profile(Pattern pat, double nD, double[] rho) {
        double[] rr = radii(pat.k, nD), c = new double[3];
        double[][] o = new double[3][rho.length];
        for (int j = 0; j < rho.length; j++) {
            rgb(pat, rr, rho[j], c);
            o[0][j] = c[0];
            o[1][j] = c[1];
            o[2][j] = c[2];
        }
        return o;
    }
}
