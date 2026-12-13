package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A rainbow measured in one picture (3.10, the Rainbow Lab): the 0.5x's view away from the Sun, where the phone pointed
 * from its sensors, and the Sun's (or the Moon's) place from the ephemeris.
 * <ul>
 * <li><b>Finding it.</b> A rainbow is a circle round the shadow of your head (the antisolar point), so the search is
 * for a centre near where the sensors put that shadow (the compass is good to 5-10°, the tilt to about a degree): round
 * each trial centre the picture's light is gathered into rings a quarter of a degree wide and compared with the
 * textbook's bow, its brightness and its red-against-blue (a broad white fogbow has its own pattern).</li>
 * <li><b>Its shape.</b> Round the best centre, 72 slices of 5° each give the bow's brightest ring. A rainbow is a cone
 * of directions from your eye, so a cone is fitted to those points as directions in the camera (not a circle in
 * pixels: off the picture's middle a 42° cone draws an ellipse), slices that don't fit dropped, with the sensors' tilt
 * pulling gently on its height when the arc is short.</li>
 * <li><b>Its light.</b> Round the fitted centre, the red, green and blue across the bow in rings a tenth of a degree wide
 * (the middle value of the good slices), and the textbook's bow ({@link RainbowOptics}) fitted to them: water's index,
 * the drops' size and how much the sizes spread, each colour's brightness and the sky behind it.</li>
 * <li><b>Like for like.</b> Every number is set beside the textbook's bow, drawn with the same drops on the same sky and
 * measured by the same code, as the Sunset Lab does: the brightest ring, each colour's ring, the colours' spread, the
 * faint stripes' spacing, the second bow.</li>
 * <li><b>The second bow and the stripes.</b> The second bow is fitted outside the first with the same drops; the gap
 * between them gives water's index almost free of the lens's scale (a 1% error moves the main bow 0.3°, the gap a few
 * hundredths). The faint stripes inside the main bow (supernumeraries) are spaced by the drops' size.</li>
 * <li><b>Not a rainbow</b> (the notes' TL;DR 8): the camera within 60° of the Sun; a ring outside 37-44° (49-55° for the
 * second, 34-41° for a fogbow); a centre away from the shadow of your head (painted bows, flags, halos round the Sun);
 * colours too faint or the wrong way round; a band under 3% over the sky; under 20° of arc, or points straying more than
 * 0.4° from the circle; the bow's sky burnt white.</li>
 * </ul>
 * Angles in degrees unless said. The camera's axes are the screen's: x right, y down, z out of the phone's back.
 */
public final class RainbowLook {
    private RainbowLook() {}

    static final double DEG = Math.PI / 180;

    /** The main bow's, the second bow's and a fogbow's brightest ring must fall in these (degrees from the shadow of your head). */
    public static final double MAIN_LO = 37, MAIN_HI = 44, SECOND_LO = 49, SECOND_HI = 55, FOG_LO = 34, FOG_HI = 41;
    /** The camera is never pointed nearer the Sun (or the Moon) than this (degrees). */
    public static final double SUN_KEEP_OFF = 60;
    /** How much the band must stand out over the sky: the main bow (3%) and the second (1.5%). */
    public static final double CONTRAST = 0.03, CONTRAST2 = 0.015;
    /** The least of the ring that must be measured (degrees round it), and the most its points may stray (degrees; a fogbow's more). */
    public static final double ARC_MIN = 20, RMS_MAX = 0.4, RMS_FOG = 0.8;
    /** A fogbow is at least this wide (degrees, where it's half as bright over the sky as at its brightest) and this near white. */
    public static final double FOG_WIDTH = 3, FOG_CHROMA = 0.45;
    /** How far out the lens's scale may be (a share of the focal length): the radius can't be trusted better than that. */
    public static final double LENS_SCALE = 0.015;
    /** The compass's accuracy when the phone doesn't say (degrees). */
    public static final double HEADING_SIGMA = 6;
    /** The bow's centre must be within this of the shadow's height (degrees: the tilt is good to about one). */
    public static final double CENTRE_TILT = 5;
    /** How hard the tilt pulls on a short arc's centre (degrees), and below what arc it does (degrees). */
    public static final double TILT_SIGMA = 1, SHORT_ARC = 90;
    /** Above this (degrees) the Sun is high enough for a reflection rainbow (off a lake) to be told from the ordinary one. */
    public static final double REFLECT_ALT = 5;
    /** Slices round the ring. */
    public static final int SECTORS = 72;
    /** A channel this bright (0..255) is burnt white. */
    static final int CLIP = 254;
    /** More of the bow's pixels than this burnt white and it isn't measured. */
    public static final double MAX_CLIPPED = 0.02;
    /** The drops' size spread the textbook's bow starts from (15% either way). */
    public static final double SPREAD = 0.15;
    /** The textbook's index for the card "Water measured" (water near room temperature, to 0.5%). */
    public static final double WATER = 1.333;

    // ------------------------------------------------------------------------------------------------
    // what goes in, what comes out

    /** A picture to measure, with where the camera pointed. */
    public static final class Frame {
        public final int[] argb;
        public final int w, h;
        /** The focal length (pixels): the picture as a pinhole camera's, the lens's distortion taken out. */
        public final double f;
        /** The camera's axes (x right, y down, z out of the back) into east-north-up, 3 x 3 row-major. */
        public final double[] viewToEnu;
        /** Where the light comes from (east-north-up, as it appears: the air's bending included). */
        public final double[] light;
        /** The light is the Moon's (a moonbow). */
        public boolean moon;
        /** The compass's accuracy (degrees; NaN: the phone didn't say). */
        public double headingSigma = Double.NaN;
        public long ms;

        public Frame(int[] argb, int w, int h, double f, double[] viewToEnu, double[] light) {
            this.argb = argb;
            this.w = w;
            this.h = h;
            this.f = f;
            this.viewToEnu = viewToEnu.clone();
            this.light = light.clone();
        }
    }

    /** What the picture showed. */
    public static final class Result {
        /** A bow was measured; else {@link #refusal} says why not (a short code) and {@link #whyNot} in words. */
        public boolean found;
        public String refusal = "", whyNot = "";
        /** A fogbow (tiny drops: wide and white), a reflection rainbow (centred above the horizon), a moonbow. */
        public boolean fog, reflection, moon;
        /** The light's height (degrees) and how far the camera pointed from it (degrees). */
        public double lightAlt = Double.NaN, sunOff = Double.NaN;
        /** The bow's centre (east-north-up), how far from where the sensors put the shadow of your head and how far off its height (degrees). */
        public double[] centre;
        public double centreOff = Double.NaN, centreTiltOff = Double.NaN;
        /** The brightest ring from the slices (degrees) and its uncertainty from the fit, the slices' scatter about it, the arc measured. */
        public double rho = Double.NaN, rhoSigma = Double.NaN, rms = Double.NaN, arc;
        /** What the lens's scale being {@link #LENS_SCALE} out would move the radius by (degrees). */
        public double scaleShift = Double.NaN;
        /** The light across the main bow: radii (degrees) and linear red, green and blue, measured, the fitted bow, the textbook's. */
        public double[] radii;
        public double[][] data, model, textbook;
        /** The same across the second bow (null without one). */
        public double[] radii2;
        public double[][] data2, model2, textbook2;
        /**
         * Water's index (yellow light) from the main bow and its uncertainty; the drops' radius (mm), its uncertainty (a
         * share) and how much the sizes spread.
         */
        public double n = Double.NaN, nSigma = Double.NaN, aMm = Double.NaN, aSigma = Double.NaN, spread = Double.NaN;
        /** The brightest ring in the light across the bow, yours and the textbook's (the same code). */
        public double peak = Double.NaN, peakTextbook = Double.NaN;
        /** Red's, green's and blue's brightest rings, yours and the textbook's. */
        public final double[] rgbPeaks = {Double.NaN, Double.NaN, Double.NaN}, rgbPeaksTextbook = {Double.NaN, Double.NaN, Double.NaN};
        /** Red's ring less blue's: the colours' spread, yours and the textbook's (degrees). */
        public double colourSpread = Double.NaN, colourSpreadTextbook = Double.NaN;
        /** The band over the sky (a share), and red-over-blue's slope across it (per degree outward). */
        public double contrast = Double.NaN, colourSlope = Double.NaN;
        /** The band's width at half height, yours and the textbook's (degrees), and how coloured it is (0 white, 1 a single colour). */
        public double width = Double.NaN, widthTextbook = Double.NaN, chroma = Double.NaN;
        /** The faint stripes inside the bow: how many, the first's gap from the bow's ring, the textbook's, the drops' radius it gives (mm). */
        public int stripes;
        public double stripeGap = Double.NaN, stripeGapTextbook = Double.NaN, aStripesMm = Double.NaN;
        /** The second bow: found, its brightest ring (yours and the textbook's), its own index, contrast and colour slope (outward). */
        public boolean second;
        public double peak2 = Double.NaN, peak2Textbook = Double.NaN, n2 = Double.NaN, contrast2 = Double.NaN, colourSlope2 = Double.NaN;
        /** The gap between the bows (Descartes's radii, degrees) and water's index from it, with its uncertainty. */
        public double gap = Double.NaN, nGap = Double.NaN, nGapSigma = Double.NaN;
        /** Alexander's dark band: how much darker than inside the main bow and outside the second (shares). */
        public double darkVsInside = Double.NaN, darkVsOutside = Double.NaN;
        /** The index to tell (the gap's when there are two bows) and its uncertainty. */
        public double nBest = Double.NaN, nBestSigma = Double.NaN;
        /** The cards it earns (the Rainbow Lab's and the daytime sky's). */
        public final List<String> cards = new ArrayList<String>();
        public long ms;
    }

    // ------------------------------------------------------------------------------------------------
    // measuring

    /** Measures a picture; never null. Throws {@link CancelledException} when {@code p} is cancelled. */
    public static Result measure(Frame fr, Progress p) {
        if (p == null) p = Progress.NONE;
        Result r = new Result();
        r.ms = fr.ms;
        r.moon = fr.moon;
        double[] M = fr.viewToEnu, L = unit(fr.light);
        r.lightAlt = Math.asin(clamp(L[2])) / DEG;
        r.sunOff = angle(new double[]{M[2], M[5], M[8]}, L);
        if (r.sunOff < SUN_KEEP_OFF) return refuse(r, "sun");
        double[] up = {M[6], M[7], M[8]};
        double[] antiEnu = {-L[0], -L[1], -L[2]}, anti = toCam(M, antiEnu);
        double heading = Double.isNaN(fr.headingSigma) || fr.headingSigma <= 0 ? HEADING_SIGMA : fr.headingSigma;
        double reach = Math.max(15, 3 * heading);

        // 1. where is it? (not in a sky burnt white)
        check(p);
        p.update("Looking for the bow", 0.02f);
        if (clippedAround(fr, anti, 60000) > 0.5) return refuse(r, "clipped");
        Samples s = samples(fr, 60000);
        Templates t = templates();
        Hit hit = search(s, anti, up, reach, t, p);
        double[] seedEnu = antiEnu;
        if (r.lightAlt >= REFLECT_ALT) {
            double[] reflEnu = {antiEnu[0], antiEnu[1], -antiEnu[2]};
            Hit h2 = search(s, toCam(M, reflEnu), up, reach, t, p);
            if (h2 != null && (hit == null || h2.score > hit.score + 0.1)) {
                hit = h2;
                r.reflection = true;
                seedEnu = reflEnu;
            }
        }
        if (hit == null) return refuse(r, "view");

        // 2. its shape: the brightest ring slice by slice, and a cone through it
        double elevPrior = Math.asin(clamp(seedEnu[2])) / DEG;
        boolean fog = hit.fog;
        int stride = (long) fr.w * fr.h > 3300000L ? 2 : 1;
        double[] c = hit.c;
        double R0 = hit.rho;
        Cone cone = null;
        Rings rg = null;
        List<Ridge> rid = null;
        int[] clip = new int[2];
        for (int it = 0; it < 3; it++) {
            check(p);
            p.update("Measuring the bow's circle", 0.3f + 0.08f * it);
            rg = rings(fr, c, up, fog ? R0 - 8.5 : R0 - 5, fog ? R0 + 7 : R0 + 4, 0.05, stride);
            rid = ridges(rg, R0, fog, clip);
            if (rid.size() < 4) {
                cone = null;
                break;
            }
            boolean shortArc = rid.size() * 360.0 / SECTORS < SHORT_ARC;
            Cone k = coneFit(points(rg, rid), c, R0, up, shortArc ? elevPrior : Double.NaN, TILT_SIGMA);
            if (k == null || Math.abs(k.rho - hit.rho) > 4) {
                // nothing, or wandered off to some other ring: not the bow that was found
                cone = null;
                break;
            }
            for (int i = 0; i < rid.size(); i++) rid.get(i).kept = k.kept[i];
            cone = k;
            boolean settled = angle(c, k.c) < 0.02 && Math.abs(R0 - k.rho) < 0.02;
            c = k.c;
            R0 = k.rho;
            if (settled && it > 0) break;
        }
        if (cone == null) return refuse(r, clip[0] > 0 && clip[0] >= clip[1] / 3 ? "clipped" : "nobow");
        r.rho = cone.rho;
        r.rhoSigma = cone.sigmaRho;
        r.rms = cone.rms;
        r.arc = cone.used * 360.0 / SECTORS;
        r.centre = toEnu(M, cone.c);
        r.centreTiltOff = Math.asin(clamp(r.centre[2])) / DEG - elevPrior;
        r.centreOff = angle(r.centre, seedEnu);
        if (r.arc < ARC_MIN) return refuse(r, "arc");
        if (r.rms > (fog ? RMS_FOG : RMS_MAX)) return refuse(r, "rms");
        if (Math.abs(r.centreTiltOff) > CENTRE_TILT || r.centreOff > reach) return refuse(r, "place");

        // what the lens's scale could do to the radius
        boolean shortArc = r.arc < SHORT_ARC;
        double[][] keptPts = keptPoints(rg, rid);
        Cone scaled = coneFit(rescale(keptPts, 1 + LENS_SCALE), cone.c, cone.rho, up, shortArc ? elevPrior : Double.NaN, TILT_SIGMA);
        r.scaleShift = scaled == null ? cone.rho * LENS_SCALE * 0.7 : Math.abs(scaled.rho - cone.rho);

        // 3. its light: red, green and blue across it, the slices' middle value
        check(p);
        p.update("Reading its colours", 0.58f);
        Rings pr = rings(fr, cone.c, up, R0 - 10, R0 + 17, 0.1, stride);
        double[] radii = new double[pr.nb];
        for (int j = 0; j < pr.nb; j++) radii[j] = pr.rhoOf(j);
        boolean[] use = new boolean[SECTORS];
        for (Ridge q : rid) if (q.kept) use[q.sector] = true;
        int[] used = new int[1];
        int n0 = pr.bin(R0 - (fog ? 7 : 4.5)), n1 = pr.bin(R0 + (fog ? 5.5 : 3)) + 1;
        double[][] prof = median(pr, use, n0, n1, used);
        if (prof == null) return refuse(r, "nobow");
        if (clippedShare(pr, use, n0, n1) > MAX_CLIPPED) return refuse(r, "clipped");
        double[] lum = lum(prof);
        int w0 = pr.bin(R0 - (fog ? 9 : 6)), w1 = pr.bin(R0 + (fog ? 6.5 : 4)) + 1;

        // the band over the sky, and its colours
        r.peak = peakOf(radii, lum, R0 - (fog ? 3 : 1.5), R0 + (fog ? 2.5 : 1.2), fog ? 4 : 1);
        if (Double.isNaN(r.peak)) return refuse(r, "nobow");
        r.contrast = fog ? contrastOf(radii, lum, r.peak, -9, -5, 4.5, 6.5, 1.0) : contrastOf(radii, lum, r.peak, -5, -2.5, 1.5, 3.5, 0.5);
        r.colourSlope = colourSlope(radii, prof, r.peak - 1.2, r.peak + 0.6);
        if (r.peak < FOG_LO || r.peak > MAIN_HI) return refuse(r, "radius");
        if (Double.isNaN(r.contrast) || r.contrast < CONTRAST) return refuse(r, "faint");
        if (r.colourSlope < -HaloFinder.BOW_COLOUR) return refuse(r, "colours");

        // 4. the textbook's bow fitted to it: a fogbow is wide and white, else it's an ordinary bow
        check(p);
        p.update("Fitting the textbook's rainbow", 0.65f);
        int mi0 = Math.max(0, w0), mi1 = Math.min(pr.nb, w1);
        r.radii = Arrays.copyOfRange(radii, mi0, mi1);
        r.data = slice(prof, mi0, mi1);
        Fit fit = fitBow(radii, prof, r.peak, fog, p);
        if (fit == null) return refuse(r, "nobow");
        likeForLike(r, fit, radii, mi0, mi1, fog);
        boolean wideWhite = r.width >= FOG_WIDTH && r.chroma <= FOG_CHROMA && r.peak <= FOG_HI;
        if (wideWhite != fog) {
            fog = wideWhite;
            check(p);
            Fit again = fitBow(radii, prof, r.peak, fog, p);
            if (again == null) return refuse(r, "nobow");
            fit = again;
            likeForLike(r, fit, radii, mi0, mi1, fog);
        }
        r.fog = fog;
        if (!fog) {
            if (r.peak < MAIN_LO || r.peak > MAIN_HI) return refuse(r, "radius");
            if (!(r.colourSlope > HaloFinder.BOW_COLOUR)) return refuse(r, "nocolour");
        }
        if (!fog) {
            r.n = fit.n;
            double slope = Math.abs(dRadius(1, fit.n));
            double sStat = Double.isNaN(fit.nSigmaStat) ? 0.002 : fit.nSigmaStat;
            r.nSigma = Math.sqrt(sStat * sStat + sq(r.rhoSigma / slope) + sq(r.scaleShift / slope));
            r.nBest = r.n;
            r.nBestSigma = r.nSigma;
            stripes(r, fit);
            check(p);
            p.update("Looking for the second bow", 0.88f);
            second(r, fit, pr, use, radii, keptPts, rg, cone, up, shortArc ? elevPrior : Double.NaN, p);
        }
        r.found = true;
        cards(r);
        p.update("Done", 1f);
        return r;
    }

    /**
     * The fitted bow and the textbook's (the same drops, sky and gains, the index 1.33299) beside the light measured, and
     * the same measures on each: the brightest ring, each colour's, the colours' spread, the width; and how coloured.
     */
    static void likeForLike(Result r, Fit fit, double[] radii, int mi0, int mi1, boolean fog) {
        r.model = render(fit, fit.n, radii, mi0, mi1);
        r.textbook = render(fit, RainbowOptics.WATER_D, radii, mi0, mi1);
        r.aMm = fit.aMm;
        r.aSigma = fit.aSigma;
        r.spread = fit.sigma;
        double[] lumT = lum(r.textbook), lumD = lum(r.data);
        // wide enough for both bows' rings (salt water's is smaller than the textbook's)
        double tb = fog ? r.peak : RainbowOptics.radius(1, RainbowOptics.WATER_D) - 0.4;
        double lo = Math.min(r.peak, tb) - (fog ? 4 : 2.5), hi = Math.max(r.peak, tb) + (fog ? 3 : 2);
        int half = fog ? 4 : 1;
        r.peakTextbook = peakOf(r.radii, lumT, lo, hi, half);
        for (int ch = 0; ch < 3; ch++) {
            r.rgbPeaks[ch] = peakOf(r.radii, r.data[ch], lo, hi, half);
            r.rgbPeaksTextbook[ch] = peakOf(r.radii, r.textbook[ch], lo, hi, half);
        }
        r.colourSpread = r.rgbPeaks[0] - r.rgbPeaks[2];
        r.colourSpreadTextbook = r.rgbPeaksTextbook[0] - r.rgbPeaksTextbook[2];
        double[] bg = background(fit, r.radii);
        r.width = width(r.radii, minus(lumD, bg), r.peak);
        r.widthTextbook = width(r.radii, minus(lumT, bg), r.peakTextbook);
        r.chroma = chroma(fit, r.radii, r.data, r.peak);
    }

    // ------------------------------------------------------------------------------------------------
    // the search

    /** The picture's light, one pixel in every few: directions in the camera, linear brightness and red less blue. */
    static final class Samples {
        float[] x, y, z, lum, rb;
        int n;
    }

    /** The share of the picture's pixels 36-54° from {@code c} (camera axes) that are burnt white (0 if none are in view). */
    static double clippedAround(Frame fr, double[] c, int target) {
        int st = Math.max(1, (int) Math.round(Math.sqrt((double) fr.w * fr.h / target)));
        double cLo = Math.cos(54 * DEG), cHi = Math.cos(36 * DEG), cx = fr.w / 2.0, cy = fr.h / 2.0;
        long cl = 0, tot = 0;
        for (int y = st / 2; y < fr.h; y += st) {
            double Y = (y + 0.5 - cy) / fr.f;
            for (int x = st / 2; x < fr.w; x += st) {
                double X = (x + 0.5 - cx) / fr.f, cs = (X * c[0] + Y * c[1] + c[2]) / Math.sqrt(X * X + Y * Y + 1);
                if (cs < cLo || cs > cHi) continue;
                tot++;
                int px = fr.argb[y * fr.w + x];
                if (((px >> 16) & 255) >= CLIP || ((px >> 8) & 255) >= CLIP || (px & 255) >= CLIP) cl++;
            }
        }
        return tot == 0 ? 0 : (double) cl / tot;
    }

    static Samples samples(Frame fr, int target) {
        int st = Math.max(1, (int) Math.round(Math.sqrt((double) fr.w * fr.h / target)));
        int cap = (fr.w / st + 1) * (fr.h / st + 1);
        Samples s = new Samples();
        s.x = new float[cap];
        s.y = new float[cap];
        s.z = new float[cap];
        s.lum = new float[cap];
        s.rb = new float[cap];
        double cx = fr.w / 2.0, cy = fr.h / 2.0;
        for (int y = st / 2; y < fr.h; y += st) {
            double Y = (y + 0.5 - cy) / fr.f;
            for (int x = st / 2; x < fr.w; x += st) {
                int px = fr.argb[y * fr.w + x];
                int r8 = (px >> 16) & 255, g8 = (px >> 8) & 255, b8 = px & 255;
                if (r8 >= CLIP || g8 >= CLIP || b8 >= CLIP) continue;
                double X = (x + 0.5 - cx) / fr.f, inv = 1 / Math.sqrt(X * X + Y * Y + 1);
                float R = HaloFinder.LIN[r8], G = HaloFinder.LIN[g8], B = HaloFinder.LIN[b8];
                s.x[s.n] = (float) (X * inv);
                s.y[s.n] = (float) (Y * inv);
                s.z[s.n] = (float) inv;
                s.lum[s.n] = (float) RainbowOptics.luminance(R, G, B);
                s.rb[s.n] = R - B;
                s.n++;
            }
        }
        return s;
    }

    /** The search's rings: a quarter of a degree wide, from 24° to 64°. */
    static final double S_LO = 24, S_STEP = 0.25;
    static final int S_N = 160;
    /** The textbook's main bow is compared over 34-48° (bins 40 to 96), shifted from 5° in to 2.5° out; the fogbow's over 30-47°, 5° in to 1.5° out. */
    static final int TM0 = 40, TM1 = 96, TM_IN = -20, TM_OUT = 10, TF0 = 24, TF1 = 92, TF_IN = -20, TF_OUT = 6;
    /** The high-pass: each ring less the mean of the rings within 3° of it. */
    static final int HP = 12;
    /** Directions' cosines from the centre into the search's rings, by table. */
    static final double LUT_LO = 0.43, LUT_HI = 0.92;
    static final int LUT_N = 8192;
    static final double LUT_K = LUT_N / (LUT_HI - LUT_LO);
    private static final int[] LUT = new int[LUT_N];

    static {
        for (int k = 0; k < LUT_N; k++) {
            double rho = Math.acos(LUT_LO + (k + 0.5) / LUT_K) / DEG;
            int b = (int) Math.floor((rho - S_LO) / S_STEP);
            LUT[k] = b >= 0 && b < S_N ? b : -1;
        }
    }

    /** The textbook's bow and fogbow as the search sees them: brightness and red less blue, high-passed, and where each is brightest. */
    static final class Templates {
        final double[] mainL = new double[S_N], mainC = new double[S_N], fogL = new double[S_N];
        double mainPeak, fogPeak;
    }

    private static Templates templates;

    static synchronized Templates templates() {
        if (templates != null) return templates;
        Templates t = new Templates();
        double[] rho = new double[S_N];
        for (int j = 0; j < S_N; j++) rho[j] = S_LO + (j + 0.5) * S_STEP;
        double[][] m = RainbowOptics.profile(RainbowOptics.pattern(1, 0.25, 0.3), RainbowOptics.WATER_D, rho);
        double[][] f = RainbowOptics.profile(RainbowOptics.pattern(1, 0.025, SPREAD), RainbowOptics.WATER_D, rho);
        double[] lm = lum(m), lf = lum(f), cm = new double[S_N], flat = new double[S_N];
        for (int j = 0; j < S_N; j++) {
            cm[j] = m[0][j] - m[2][j];
            flat[j] = 1;
        }
        t.mainPeak = peakOf(rho, lm, 38, 45, 0);
        t.fogPeak = peakOf(rho, lf, 34, 43, 0);
        highPass(lm, flat, t.mainL);
        highPass(cm, flat, t.mainC);
        highPass(lf, flat, t.fogL);
        templates = t;
        return t;
    }

    /** A trial centre and how well the rings round it matched. */
    static final class Hit {
        double[] c;
        double score, rho, xi, eta;
        boolean fog;
    }

    /** Work space for {@link #scoreAt}. */
    static final class Work {
        final double[] sl = new double[S_N], sc = new double[S_N], L = new double[S_N], C = new double[S_N], hL = new double[S_N],
                hC = new double[S_N];
        final int[] n = new int[S_N];
    }

    /**
     * The best centre within {@code reach} degrees across and {@link #CENTRE_TILT} up or down of {@code seed} (camera
     * axes): every degree, then every quarter round the best; null if the rings are never in the picture.
     */
    static Hit search(Samples s, double[] seed, double[] up, double reach, Templates t, Progress p) {
        double[][] e = tangent(seed, up);
        int nx = (int) Math.ceil(reach + 3), ny = (int) Math.ceil(CENTRE_TILT);
        Work w = new Work();
        Hit best = null;
        for (int i = -nx; i <= nx; i++) {
            check(p);
            for (int j = -ny; j <= ny; j++) {
                Hit h = scoreAt(s, offset(seed, e, i, j), t, w);
                if (h != null && (best == null || h.score > best.score)) {
                    best = h;
                    best.xi = i;
                    best.eta = j;
                }
            }
        }
        if (best == null) return null;
        double xi0 = best.xi, eta0 = best.eta;
        for (int i = -5; i <= 5; i++)
            for (int j = -5; j <= 5; j++) {
                if (i == 0 && j == 0) continue;
                Hit h = scoreAt(s, offset(seed, e, xi0 + 0.25 * i, eta0 + 0.25 * j), t, w);
                if (h != null && h.score > best.score) {
                    best = h;
                    best.xi = xi0 + 0.25 * i;
                    best.eta = eta0 + 0.25 * j;
                }
            }
        return best;
    }

    /** How well the rings round {@code c} match the textbook's bow (or fogbow); null if too few of them are in the picture. */
    static Hit scoreAt(Samples s, double[] c, Templates t, Work w) {
        Arrays.fill(w.sl, 0);
        Arrays.fill(w.sc, 0);
        Arrays.fill(w.n, 0);
        double c0 = c[0], c1 = c[1], c2 = c[2];
        float[] x = s.x, y = s.y, z = s.z;
        for (int i = 0; i < s.n; i++) {
            double cs = x[i] * c0 + y[i] * c1 + z[i] * c2;
            if (cs <= LUT_LO || cs >= LUT_HI) continue;
            int b = LUT[(int) ((cs - LUT_LO) * LUT_K)];
            if (b < 0) continue;
            w.sl[b] += s.lum[i];
            w.sc[b] += s.rb[i];
            w.n[b]++;
        }
        for (int j = 0; j < S_N; j++) {
            if (w.n[j] >= 3) {
                w.L[j] = w.sl[j] / w.n[j];
                w.C[j] = w.sc[j] / w.n[j];
            } else {
                w.L[j] = Double.NaN;
                w.C[j] = Double.NaN;
            }
        }
        highPass(w.L, w.L, w.hL);
        highPass(w.C, w.L, w.hC);
        double bestM = Double.NaN, rC = 0;
        int shM = 0;
        for (int sh = TM_IN; sh <= TM_OUT; sh++) {
            double rL = pearson(t.mainL, w.hL, TM0, TM1, sh);
            if (Double.isNaN(rL)) continue;
            if (Double.isNaN(bestM) || rL > bestM) {
                bestM = rL;
                shM = sh;
            }
        }
        double bestF = Double.NaN;
        int shF = 0;
        for (int sh = TF_IN; sh <= TF_OUT; sh++) {
            double rL = pearson(t.fogL, w.hL, TF0, TF1, sh);
            if (Double.isNaN(rL)) continue;
            if (Double.isNaN(bestF) || rL > bestF) {
                bestF = rL;
                shF = sh;
            }
        }
        if (Double.isNaN(bestM) && Double.isNaN(bestF)) return null;
        if (!Double.isNaN(bestM)) {
            double v = pearson(t.mainC, w.hC, TM0, TM1, shM);
            if (!Double.isNaN(v)) rC = v;
        }
        Hit h = new Hit();
        h.c = c;
        h.fog = !Double.isNaN(bestF) && (Double.isNaN(bestM) || bestF > bestM + 0.05 && Math.abs(rC) < 0.5);
        h.score = (h.fog ? bestF : bestM) + 0.5 * Math.abs(rC);
        h.rho = h.fog ? t.fogPeak + shF * S_STEP : t.mainPeak + shM * S_STEP;
        return h;
    }

    /** Each value less the mean of its neighbours within {@link #HP} bins, over the level's mean there (NaN stays NaN). */
    static void highPass(double[] v, double[] level, double[] out) {
        int n = v.length;
        double[] cs = new double[n + 1], cl = new double[n + 1];
        int[] cn = new int[n + 1];
        for (int j = 0; j < n; j++) {
            boolean ok = !Double.isNaN(v[j]) && !Double.isNaN(level[j]);
            cs[j + 1] = cs[j] + (ok ? v[j] : 0);
            cl[j + 1] = cl[j] + (ok ? level[j] : 0);
            cn[j + 1] = cn[j] + (ok ? 1 : 0);
        }
        for (int j = 0; j < n; j++) {
            if (Double.isNaN(v[j]) || Double.isNaN(level[j])) {
                out[j] = Double.NaN;
                continue;
            }
            int a = Math.max(0, j - HP), b = Math.min(n, j + HP + 1), k = cn[b] - cn[a];
            double m = (cs[b] - cs[a]) / k, lv = (cl[b] - cl[a]) / k;
            out[j] = lv > 0 ? (v[j] - m) / lv : Double.NaN;
        }
    }

    /** The correlation of the template's bins t0..t1 with the data's shifted {@code sh} bins; NaN if under 70% of them have data. */
    static double pearson(double[] T, double[] D, int t0, int t1, int sh) {
        double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0;
        int n = 0;
        for (int j = t0; j < t1; j++) {
            int k = j + sh;
            if (k < 0 || k >= D.length) continue;
            double yv = D[k];
            if (Double.isNaN(yv)) continue;
            double xv = T[j];
            sx += xv;
            sy += yv;
            sxx += xv * xv;
            syy += yv * yv;
            sxy += xv * yv;
            n++;
        }
        if (n < 0.7 * (t1 - t0)) return Double.NaN;
        double vx = sxx - sx * sx / n, vy = syy - sy * sy / n, cxy = sxy - sx * sy / n;
        if (vx <= 0 || vy <= 0) return Double.NaN;
        return cxy / Math.sqrt(vx * vy);
    }

    /** Two directions square to {@code seed}: across (level) and up. */
    static double[][] tangent(double[] seed, double[] up) {
        double d = dot(up, seed);
        double[] ev = {up[0] - d * seed[0], up[1] - d * seed[1], up[2] - d * seed[2]};
        if (norm(ev) < 1e-6) ev = HaloOptics.perp(seed);
        ev = unit(ev);
        return new double[][]{unit(HaloOptics.cross(ev, seed)), ev};
    }

    /** The direction {@code xi} degrees across and {@code eta} up from {@code seed}. */
    static double[] offset(double[] seed, double[][] e, double xi, double eta) {
        double a = Math.tan(xi * DEG), b = Math.tan(eta * DEG);
        return unit(new double[]{seed[0] + a * e[0][0] + b * e[1][0], seed[1] + a * e[0][1] + b * e[1][1], seed[2] + a * e[0][2] + b * e[1][2]});
    }

    // ------------------------------------------------------------------------------------------------
    // rings round a centre, slice by slice

    /** The picture's light in thin rings round a centre, in {@link #SECTORS} slices: sums of linear red, green and blue, and counts. */
    static final class Rings {
        final double[] c, e1, e2;
        final double lo, step;
        final int nb;
        final float[][] r, g, b;
        final int[][] n, clip;

        Rings(double[] c, double[] e1, double[] e2, double lo, double step, int nb) {
            this.c = c;
            this.e1 = e1;
            this.e2 = e2;
            this.lo = lo;
            this.step = step;
            this.nb = nb;
            r = new float[SECTORS][nb];
            g = new float[SECTORS][nb];
            b = new float[SECTORS][nb];
            n = new int[SECTORS][nb];
            clip = new int[SECTORS][nb];
        }

        double rhoOf(int j) {
            return lo + (j + 0.5) * step;
        }

        int bin(double rho) {
            return Math.max(0, Math.min(nb - 1, (int) Math.floor((rho - lo) / step)));
        }

        /** The middle of a slice: its angle round the ring from the top (radians, toward e2). */
        static double psiOf(int s) {
            return -Math.PI + (s + 0.5) * 2 * Math.PI / SECTORS;
        }

        /** Slice s's brightness in ring j (NaN if under 2 pixels). */
        double lum(int s, int j) {
            int k = n[s][j];
            return k >= 2 ? RainbowOptics.luminance(r[s][j], g[s][j], b[s][j]) / k : Double.NaN;
        }
    }

    /** The light round {@code c} (camera axes) from {@code lo} to {@code hi} degrees, in rings {@code step} wide, every {@code stride}-th pixel. */
    static Rings rings(Frame fr, double[] c, double[] up, double lo, double hi, double step, int stride) {
        double[] e1 = tangent(c, up)[1], e2 = HaloOptics.cross(c, e1);
        int nb = (int) Math.ceil((hi - lo) / step);
        Rings rg = new Rings(c, e1, e2, lo, step, nb);
        double cosLo = Math.cos(Math.max(0, lo) * DEG), cosHi = Math.cos(Math.min(180, hi) * DEG);
        double cx = fr.w / 2.0, cy = fr.h / 2.0, f = fr.f, k = SECTORS / (2 * Math.PI);
        for (int y = 0; y < fr.h; y += stride) {
            double Y = (y + 0.5 - cy) / f;
            int row = y * fr.w;
            for (int x = 0; x < fr.w; x += stride) {
                double X = (x + 0.5 - cx) / f, inv = 1 / Math.sqrt(X * X + Y * Y + 1);
                double dx = X * inv, dy = Y * inv, dz = inv;
                double cs = dx * c[0] + dy * c[1] + dz * c[2];
                if (cs > cosLo || cs <= cosHi) continue;
                int j = (int) ((Math.acos(cs) / DEG - lo) / step);
                if (j < 0 || j >= nb) continue;
                double psi = Math.atan2(dx * e2[0] + dy * e2[1] + dz * e2[2], dx * e1[0] + dy * e1[1] + dz * e1[2]);
                int s = (int) ((psi + Math.PI) * k);
                if (s >= SECTORS) s = SECTORS - 1;
                if (s < 0) s = 0;
                int px = fr.argb[row + x];
                int r8 = (px >> 16) & 255, g8 = (px >> 8) & 255, b8 = px & 255;
                if (r8 >= CLIP || g8 >= CLIP || b8 >= CLIP) {
                    rg.clip[s][j]++;
                    continue;
                }
                rg.r[s][j] += HaloFinder.LIN[r8];
                rg.g[s][j] += HaloFinder.LIN[g8];
                rg.b[s][j] += HaloFinder.LIN[b8];
                rg.n[s][j]++;
            }
        }
        return rg;
    }

    /** One slice's brightest ring: where (degrees), how much it stands out, and whether the cone fit kept it. */
    static final class Ridge {
        int sector;
        double rho, contrast;
        boolean kept = true;
    }

    /**
     * Each slice's brightest ring near {@code R0} (smoothed over a quarter of a degree, a fogbow's over nearly one), kept
     * when the whole band is in the picture, little of it is burnt white and it stands out from the sky either side
     * more than the slice's own noise. {@code clipOut}: the slices lost to burnt white, and those in view.
     */
    static List<Ridge> ridges(Rings rg, double R0, boolean fog, int[] clipOut) {
        List<Ridge> out = new ArrayList<Ridge>();
        double lo = fog ? R0 - 3.5 : R0 - 1.6, hi = fog ? R0 + 2.5 : R0 + 1.1;
        double in = fog ? 4.0 : 2.2, outside = fog ? 3.5 : 1.8;
        int half = fog ? 8 : 2, nb = rg.nb;
        int need0 = rg.bin(lo - in - 0.4), need1 = rg.bin(hi + outside + 0.4), jlo = rg.bin(lo), jhi = rg.bin(hi);
        double[] lum = new double[nb], sm = new double[nb];
        int clipped = 0, inView = 0;
        for (int s = 0; s < SECTORS; s++) {
            boolean seen = true, full = true;
            int cl = 0, tot = 0;
            for (int j = need0; j <= need1; j++) {
                int k = rg.n[s][j], q = rg.clip[s][j];
                if (k + q < 2) seen = false;
                if (k < 2) full = false;
                cl += q;
                tot += k + q;
            }
            if (!seen) continue;
            inView++;
            if (cl > MAX_CLIPPED * tot) {
                clipped++;
                continue;
            }
            if (!full) continue;
            for (int j = 0; j < nb; j++) lum[j] = rg.lum(s, j);
            smooth(lum, half, sm);
            int best = -1;
            for (int j = jlo; j <= jhi; j++) if (!Double.isNaN(sm[j]) && (best < 0 || sm[j] > sm[best])) best = j;
            if (best <= jlo || best >= jhi) continue;
            double a = sm[best - 1], b = sm[best], c = sm[best + 1], den = a - 2 * b + c;
            double off = den < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / den)) : 0;
            double rho = rg.rhoOf(best) + off * rg.step;
            double li = mean(lum, rg.bin(rho - in - 0.3), rg.bin(rho - in + 0.3)), lout = mean(lum, rg.bin(rho + outside - 0.3), rg.bin(rho + outside + 0.3));
            if (Double.isNaN(li) || Double.isNaN(lout)) continue;
            double base = li + (lout - li) * in / (in + outside);
            if (!(base > 0)) continue;
            double ss = 0;
            int k = 0;
            for (int j = need0; j <= need1; j++) {
                if (Double.isNaN(lum[j]) || Double.isNaN(sm[j])) continue;
                double e = lum[j] - sm[j];
                ss += e * e;
                k++;
            }
            double noise = k > 0 ? Math.sqrt(ss / k / (2 * half + 1)) / base : 1;
            double con = b / base - 1;
            if (con < Math.max(0.006, 4 * noise)) continue;
            Ridge q = new Ridge();
            q.sector = s;
            q.rho = rho;
            q.contrast = con;
            out.add(q);
        }
        clipOut[0] = clipped;
        clipOut[1] = inView;
        return out;
    }

    /** The ridges as directions in the camera. */
    static double[][] points(Rings rg, List<Ridge> rid) {
        double[][] d = new double[rid.size()][];
        for (int i = 0; i < d.length; i++) d[i] = pointOn(rg, rid.get(i).rho, Rings.psiOf(rid.get(i).sector));
        return d;
    }

    static double[][] keptPoints(Rings rg, List<Ridge> rid) {
        List<double[]> l = new ArrayList<double[]>();
        for (Ridge q : rid) if (q.kept) l.add(pointOn(rg, q.rho, Rings.psiOf(q.sector)));
        return l.toArray(new double[0][]);
    }

    /** The direction {@code rho} degrees from the rings' centre, {@code psi} radians round from the top. */
    static double[] pointOn(Rings rg, double rho, double psi) {
        double cr = Math.cos(rho * DEG), sr = Math.sin(rho * DEG), cp = Math.cos(psi), sp = Math.sin(psi);
        double[] d = new double[3];
        for (int a = 0; a < 3; a++) d[a] = cr * rg.c[a] + sr * (cp * rg.e1[a] + sp * rg.e2[a]);
        return d;
    }

    /** Directions as they would be if the focal length were {@code k} times longer than thought (the same pixels). */
    static double[][] rescale(double[][] d, double k) {
        double[][] o = new double[d.length][];
        for (int i = 0; i < d.length; i++) o[i] = unit(new double[]{d[i][0] / d[i][2] / k, d[i][1] / d[i][2] / k, 1});
        return o;
    }

    // ------------------------------------------------------------------------------------------------
    // the cone

    /** A cone through the ridges: its axis (camera), radius (degrees), the points' scatter, the radius's uncertainty, which points it kept. */
    static final class Cone {
        double[] c;
        double rho, rms, sigmaRho;
        boolean[] kept;
        int used;
    }

    /**
     * The cone through directions {@code d}: Gauss-Newton on each point's angle from the axis less the radius, Huber's
     * weights, points over 3 sigma out dropped (and taken back if they come in again); with {@code elevDeg} not NaN, the
     * axis's height is pulled toward it with uncertainty {@code elevSigmaDeg}. Null if it can't be fitted.
     */
    static Cone coneFit(double[][] d, double[] c0, double rhoDeg, double[] up, double elevDeg, double elevSigmaDeg) {
        int n = d.length;
        if (n < 4) return null;
        double[] c = unit(c0.clone());
        double rho = rhoDeg * DEG, s = 0.05 * DEG;
        boolean[] kept = new boolean[n];
        Arrays.fill(kept, true);
        boolean prior = !Double.isNaN(elevDeg);
        double[] res = new double[n], abs = new double[n];
        double[][] A = null;
        for (int pass = 0; pass < 4; pass++) {
            for (int it = 0; it < 40; it++) {
                double[][] e = perpPair(c);
                int m = 0;
                for (int i = 0; i < n; i++) {
                    res[i] = Math.acos(clamp(dot(d[i], c))) - rho;
                    if (kept[i]) abs[m++] = Math.abs(res[i]);
                }
                if (m < 4) return null;
                s = Math.max(0.02 * DEG, 1.4826 * median(abs, m));
                A = new double[3][4];
                for (int i = 0; i < n; i++) {
                    if (!kept[i]) continue;
                    double sn = Math.max(1e-6, Math.sin(res[i] + rho));
                    double[] J = {-dot(d[i], e[0]) / sn, -dot(d[i], e[1]) / sn, -1};
                    double u = Math.abs(res[i]) / s;
                    add(A, J, res[i], (u <= 1.5 ? 1 : 1.5 / u) / (s * s));
                }
                if (prior) {
                    double el = Math.asin(clamp(dot(up, c))), ce = Math.max(1e-6, Math.cos(el)), sg = elevSigmaDeg * DEG;
                    add(A, new double[]{dot(up, e[0]) / ce, dot(up, e[1]) / ce, 0}, el - elevDeg * DEG, 1 / (sg * sg));
                }
                double[] st = SunsetLook.solve(copy(A), 3);
                if (st == null) return null;
                double lim = 5 * DEG;
                for (int a = 0; a < 3; a++) st[a] = Math.max(-lim, Math.min(lim, st[a]));
                c = unit(new double[]{c[0] + st[0] * e[0][0] + st[1] * e[1][0], c[1] + st[0] * e[0][1] + st[1] * e[1][1],
                        c[2] + st[0] * e[0][2] + st[1] * e[1][2]});
                rho += st[2];
                if (Math.abs(st[0]) + Math.abs(st[1]) + Math.abs(st[2]) < 1e-9) break;
            }
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                res[i] = Math.acos(clamp(dot(d[i], c))) - rho;
                boolean k = Math.abs(res[i]) <= 3 * s;
                if (k != kept[i]) changed = true;
                kept[i] = k;
            }
            if (!changed) break;
        }
        Cone k = new Cone();
        k.c = c;
        k.rho = rho / DEG;
        k.kept = kept;
        double ss = 0;
        for (int i = 0; i < n; i++) {
            if (!kept[i]) continue;
            ss += res[i] * res[i];
            k.used++;
        }
        if (k.used < 4) return null;
        k.rms = Math.sqrt(ss / k.used) / DEG;
        double[][] B = copy(A);
        for (int a = 0; a < 3; a++) B[a][3] = a == 2 ? 1 : 0;
        double[] col = SunsetLook.solve(B, 3);
        k.sigmaRho = col == null || col[2] <= 0 ? Double.NaN : Math.sqrt(col[2]) / DEG;
        return k;
    }

    /** Adds a weighted row to normal equations {@code A} (3 x 4: J'WJ and -J'Wr). */
    static void add(double[][] A, double[] J, double r, double w) {
        for (int a = 0; a < 3; a++) {
            for (int b = 0; b < 3; b++) A[a][b] += w * J[a] * J[b];
            A[a][3] -= w * J[a] * r;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // light across the bow

    /**
     * Bin by bin, the middle value across the chosen slices of each slice's light scaled to its own level over bins
     * {@code n0..n1} (which a slice must cover to count), times the slices' middle level: {@code [3][nb]}, NaN where
     * fewer than 3 slices have light; null if fewer than 3 slices count. {@code usedOut[0]}: the slices counted.
     */
    static double[][] median(Rings pr, boolean[] use, int n0, int n1, int[] usedOut) {
        int nb = pr.nb;
        int[] ss = new int[SECTORS];
        double[] lv = new double[SECTORS];
        int m = 0;
        for (int s = 0; s < SECTORS; s++) {
            if (use != null && !use[s]) continue;
            double sum = 0;
            boolean ok = true;
            for (int j = n0; j < n1; j++) {
                double v = pr.lum(s, j);
                if (Double.isNaN(v)) {
                    ok = false;
                    break;
                }
                sum += v;
            }
            if (!ok || sum <= 0) continue;
            ss[m] = s;
            lv[m] = sum / (n1 - n0);
            m++;
        }
        usedOut[0] = m;
        if (m < 3) return null;
        double level = median(lv.clone(), m);
        double[][] out = new double[3][nb];
        double[] tmp = new double[m];
        for (int j = 0; j < nb; j++) {
            for (int ch = 0; ch < 3; ch++) {
                int k = 0;
                for (int i = 0; i < m; i++) {
                    int s = ss[i], cnt = pr.n[s][j];
                    if (cnt < 2) continue;
                    float[] src = ch == 0 ? pr.r[s] : ch == 1 ? pr.g[s] : pr.b[s];
                    tmp[k++] = src[j] / cnt / lv[i];
                }
                out[ch][j] = k >= 3 ? median(tmp, k) * level : Double.NaN;
            }
        }
        return out;
    }

    /** The share of the chosen slices' pixels in bins n0..n1 burnt white. */
    static double clippedShare(Rings pr, boolean[] use, int n0, int n1) {
        long cl = 0, tot = 0;
        for (int s = 0; s < SECTORS; s++) {
            if (use != null && !use[s]) continue;
            for (int j = n0; j < n1; j++) {
                cl += pr.clip[s][j];
                tot += pr.clip[s][j] + pr.n[s][j];
            }
        }
        return tot == 0 ? 0 : (double) cl / tot;
    }

    /** The brightness of linear red, green and blue profiles. */
    public static double[] lum(double[][] p) {
        double[] o = new double[p[0].length];
        for (int j = 0; j < o.length; j++) o[j] = RainbowOptics.luminance(p[0][j], p[1][j], p[2][j]);
        return o;
    }

    /**
     * The brightest point of {@code v} between radii {@code lo} and {@code hi} (degrees), smoothed over ±{@code half}
     * bins, placed between bins by a parabola; NaN if the brightest is at the window's edge (no peak inside). The same
     * code measures yours and the textbook's.
     */
    public static double peakOf(double[] radii, double[] v, double lo, double hi, int half) {
        int n = radii.length;
        double[] sm = new double[n];
        smooth(v, half, sm);
        int best = -1, first = -1, last = -1;
        for (int j = 0; j < n; j++) {
            if (radii[j] < lo || radii[j] > hi) continue;
            if (first < 0) first = j;
            last = j;
            if (Double.isNaN(sm[j])) continue;
            if (best < 0 || sm[j] > sm[best]) best = j;
        }
        if (best <= first || best >= last || Double.isNaN(sm[best - 1]) || Double.isNaN(sm[best + 1])) return Double.NaN;
        double a = sm[best - 1], b = sm[best], c = sm[best + 1], den = a - 2 * b + c;
        double off = den < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / den)) : 0;
        return radii[best] + off * (radii[1] - radii[0]);
    }

    /**
     * How much the band stands out: its mean over ±{@code band} degrees of the peak against a straight line through the
     * sky {@code in0..in1} and {@code out0..out1} degrees from it (negative inside), as a share.
     */
    static double contrastOf(double[] radii, double[] v, double peak, double in0, double in1, double out0, double out1, double band) {
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        for (int j = 0; j < radii.length; j++) {
            double x = radii[j] - peak;
            if (Double.isNaN(v[j]) || !(x >= in0 && x <= in1 || x >= out0 && x <= out1)) continue;
            sx += x;
            sy += v[j];
            sxx += x * x;
            sxy += x * v[j];
            n++;
        }
        if (n < 6) return Double.NaN;
        double den = n * sxx - sx * sx;
        if (den <= 0) return Double.NaN;
        double sl = (n * sxy - sx * sy) / den, ic = (sy - sl * sx) / n;
        double s = 0;
        int k = 0;
        for (int j = 0; j < radii.length; j++) {
            double x = radii[j] - peak;
            if (Double.isNaN(v[j]) || Math.abs(x) > band) continue;
            double line = ic + sl * x;
            if (line <= 0) return Double.NaN;
            s += v[j] / line - 1;
            k++;
        }
        return k == 0 ? Double.NaN : s / k;
    }

    /** Red over blue's slope across lo..hi (per degree outward): (R - B) / (R + B) by least squares; NaN if too few. */
    static double colourSlope(double[] radii, double[][] p, double lo, double hi) {
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        for (int j = 0; j < radii.length; j++) {
            if (radii[j] < lo || radii[j] > hi) continue;
            double R = p[0][j], B = p[2][j];
            if (Double.isNaN(R) || Double.isNaN(B) || R + B <= 0) continue;
            double x = radii[j], y = (R - B) / (R + B);
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
            n++;
        }
        if (n < 3) return Double.NaN;
        double den = n * sxx - sx * sx;
        return den <= 0 ? Double.NaN : (n * sxy - sx * sy) / den;
    }

    /**
     * The band's width where it's half as bright (over the sky) as at {@code peak}: outward to where it falls to half,
     * inward the same (within 6°; if the light inside never falls that far, twice the outer half).
     */
    static double width(double[] radii, double[] bow, double peak) {
        if (Double.isNaN(peak)) return Double.NaN;
        int n = radii.length;
        double step = radii[1] - radii[0];
        int jp = (int) Math.round((peak - radii[0]) / step);
        if (jp < 1 || jp >= n - 1) return Double.NaN;
        double[] sm = new double[n];
        smooth(bow, 1, sm);
        double top = sm[jp], half = top / 2;
        if (!(top > 0)) return Double.NaN;
        double out = Double.NaN, in = Double.NaN;
        for (int j = jp; j < n - 1; j++) {
            if (Double.isNaN(sm[j + 1])) break;
            if (sm[j + 1] < half) {
                out = radii[j] + step * (sm[j] - half) / (sm[j] - sm[j + 1]);
                break;
            }
        }
        for (int j = jp; j > 0 && peak - radii[j] < 6; j--) {
            if (Double.isNaN(sm[j - 1])) break;
            if (sm[j - 1] < half) {
                in = radii[j] - step * (sm[j] - half) / (sm[j] - sm[j - 1]);
                break;
            }
        }
        if (Double.isNaN(out)) return Double.NaN;
        return Double.isNaN(in) ? 2 * (out - peak) : out - in;
    }

    /** How coloured the bow's own light (over the sky) is at its peak: (most - least) / most of red, green and blue. */
    static double chroma(Fit fit, double[] radii, double[][] data, double peak) {
        double step = radii[1] - radii[0];
        int jp = (int) Math.round((peak - radii[0]) / step);
        if (jp < 1 || jp >= radii.length - 1) return Double.NaN;
        double[] v = new double[3];
        for (int ch = 0; ch < 3; ch++) {
            double s = 0;
            for (int j = jp - 1; j <= jp + 1; j++) s += data[ch][j] - (fit.b0[ch] + fit.b1[ch] * (radii[j] - fit.x0));
            v[ch] = s / 3;
        }
        double mx = Math.max(v[0], Math.max(v[1], v[2])), mn = Math.min(v[0], Math.min(v[1], v[2]));
        return mx > 0 ? Math.min(1, (mx - mn) / mx) : Double.NaN;
    }

    // ------------------------------------------------------------------------------------------------
    // the textbook's bow fitted

    /** The textbook's bow fitted to the light across a bow. */
    static final class Fit {
        int k;
        double n, aMm, sigma, chi2, x0;
        RainbowOptics.Pattern pat;
        final double[] gain = new double[3], b0 = new double[3], b1 = new double[3];
        double nSigmaStat = Double.NaN;
        /** The drop size's uncertainty, as a share (NaN: not worked out). */
        double aSigma = Double.NaN;
        int points;
    }

    /** The best so far. */
    static final class Best {
        double chi = Double.POSITIVE_INFINITY, n, a, sigma;
        RainbowOptics.Pattern pat;
    }

    /**
     * The bow's pattern at index {@code n} against the light in bins j0..j1: each colour's own gain and a straight-line
     * sky by least squares. Returns the squared misfit (infinite if it can't be fitted); {@code out} gets the gains.
     */
    static double fitAt(RainbowOptics.Pattern pat, double n, double[] radii, double[][] prof, int j0, int j1, double x0, Fit out) {
        int m = j1 - j0;
        double[] rr = RainbowOptics.radii(pat.k, n), c = new double[3];
        double[][] mod = new double[3][m];
        for (int j = 0; j < m; j++) {
            RainbowOptics.rgb(pat, rr, radii[j0 + j], c);
            mod[0][j] = c[0];
            mod[1][j] = c[1];
            mod[2][j] = c[2];
        }
        double chi = 0;
        int pts = 0;
        for (int ch = 0; ch < 3; ch++) {
            double[][] A = new double[3][4];
            int cnt = 0;
            for (int j = 0; j < m; j++) {
                double P = prof[ch][j0 + j];
                if (Double.isNaN(P)) continue;
                double x = radii[j0 + j] - x0, mv = mod[ch][j];
                A[0][0] += mv * mv;
                A[0][1] += mv;
                A[0][2] += mv * x;
                A[1][1] += 1;
                A[1][2] += x;
                A[2][2] += x * x;
                A[0][3] += mv * P;
                A[1][3] += P;
                A[2][3] += x * P;
                cnt++;
            }
            if (cnt < 6) return Double.POSITIVE_INFINITY;
            A[1][0] = A[0][1];
            A[2][0] = A[0][2];
            A[2][1] = A[1][2];
            double[] sol = SunsetLook.solve(A, 3);
            if (sol == null) return Double.POSITIVE_INFINITY;
            for (int j = 0; j < m; j++) {
                double P = prof[ch][j0 + j];
                if (Double.isNaN(P)) continue;
                double e = P - (sol[0] * mod[ch][j] + sol[1] + sol[2] * (radii[j0 + j] - x0));
                chi += e * e;
            }
            pts += cnt;
            if (out != null) {
                out.gain[ch] = sol[0];
                out.b0[ch] = sol[1];
                out.b1[ch] = sol[2];
            }
        }
        if (out != null) out.points = pts;
        return chi;
    }

    /** A straight line per colour, no bow: the squared misfit. */
    static double lineChi2(double[] radii, double[][] prof, int j0, int j1, double x0) {
        double chi = 0;
        for (int ch = 0; ch < 3; ch++) {
            double sx = 0, sy = 0, sxx = 0, sxy = 0;
            int n = 0;
            for (int j = j0; j < j1; j++) {
                double P = prof[ch][j];
                if (Double.isNaN(P)) continue;
                double x = radii[j] - x0;
                sx += x;
                sy += P;
                sxx += x * x;
                sxy += x * P;
                n++;
            }
            if (n < 3) return Double.POSITIVE_INFINITY;
            double den = n * sxx - sx * sx, sl = den > 0 ? (n * sxy - sx * sy) / den : 0, ic = (sy - sl * sx) / n;
            for (int j = j0; j < j1; j++) {
                double P = prof[ch][j];
                if (Double.isNaN(P)) continue;
                double e = P - ic - sl * (radii[j] - x0);
                chi += e * e;
            }
        }
        return chi;
    }

    /** Tries every drop size in {@code as} and spread in {@code sigmas} and the index from nLo to nHi every nStep. */
    static void scan(Best b, int k, double[] as, double[] sigmas, double nLo, double nHi, double nStep, double[] radii, double[][] prof, int j0,
                     int j1, double x0, Progress p) {
        for (double sg : sigmas)
            for (double a : as) {
                check(p);
                RainbowOptics.Pattern pat = RainbowOptics.pattern(k, a, sg);
                for (double n = nLo; n <= nHi + 1e-12; n += nStep) {
                    double chi = fitAt(pat, n, radii, prof, j0, j1, x0, null);
                    if (chi < b.chi) {
                        b.chi = chi;
                        b.n = n;
                        b.a = a;
                        b.sigma = sg;
                        b.pat = pat;
                    }
                }
            }
    }

    /** Sizes from lo to hi, each {@code f} times the last. */
    static double[] grid(double lo, double hi, double f) {
        List<Double> l = new ArrayList<Double>();
        for (double a = lo; a <= hi * 1.0001; a *= f) l.add(a);
        double[] o = new double[l.size()];
        for (int i = 0; i < o.length; i++) o[i] = l.get(i);
        return o;
    }

    /** {@code a} and {@code k} sizes either side of it, each {@code f} times the last. */
    static double[] around(double a, double f, int k) {
        double[] o = new double[2 * k + 1];
        for (int i = -k; i <= k; i++) o[i + k] = a * Math.pow(f, i);
        return o;
    }

    /**
     * The main bow's fit: drop sizes from 0.03 to 2.5 mm with the index free near what the brightest ring suggests,
     * then the sizes' spread, then finer, then the index between steps by a parabola; its statistical uncertainty from
     * how fast the misfit grows either side, the drop size refitted at each. A fogbow: tiny drops, the index the
     * textbook's (fog can't tell it).
     */
    static Fit fitBow(double[] radii, double[][] prof, double peak, boolean fog, Progress p) {
        int nb = radii.length;
        double step = radii[1] - radii[0];
        int j0 = Math.max(0, (int) Math.floor((peak - (fog ? 7 : 4.5) - radii[0]) / step));
        int j1 = Math.min(nb, (int) Math.ceil((peak + (fog ? 5.5 : 3) - radii[0]) / step) + 1);
        double x0 = peak;
        Best b = new Best();
        if (fog) {
            double nD = RainbowOptics.WATER_D;
            scan(b, 1, grid(0.006, 0.09, 1.1), new double[]{SPREAD}, nD, nD, 1, radii, prof, j0, j1, x0, p);
            scan(b, 1, around(b.a, 1.03, 3), new double[]{0.1, 0.15, 0.25}, nD, nD, 1, radii, prof, j0, j1, x0, p);
        } else {
            double nLo = RainbowOptics.indexFromRadius(1, peak + 2.6), nHi = RainbowOptics.indexFromRadius(1, peak - 0.4);
            if (Double.isNaN(nLo) || Double.isNaN(nHi)) return null;
            scan(b, 1, grid(0.03, 2.5, 1.15), new double[]{SPREAD}, nLo, nHi, 0.0005, radii, prof, j0, j1, x0, p);
            if (b.pat == null) return null;
            scan(b, 1, around(b.a, 1.05, 4), new double[]{0.05, 0.1, 0.15, 0.25}, b.n - 0.0015, b.n + 0.0015, 0.00025, radii, prof, j0, j1, x0, p);
            scan(b, 1, around(b.a, 1.015, 3), new double[]{b.sigma}, b.n - 0.0003, b.n + 0.0003, 0.0001, radii, prof, j0, j1, x0, p);
            b.n = polish(b, radii, prof, j0, j1, x0);
        }
        if (b.pat == null) return null;
        Fit f = new Fit();
        f.k = 1;
        f.n = b.n;
        f.aMm = b.a;
        f.sigma = b.sigma;
        f.pat = b.pat;
        f.x0 = x0;
        f.chi2 = fitAt(b.pat, b.n, radii, prof, j0, j1, x0, f);
        if (!fog) {
            // the misfit either side, the drop size free: its curvature is the index's uncertainty
            double d = 0.0008, cm = Double.POSITIVE_INFINITY, cp = Double.POSITIVE_INFINITY;
            for (double a : around(b.a, 1.04, 5)) {
                check(p);
                RainbowOptics.Pattern pat = RainbowOptics.pattern(1, a, b.sigma);
                cm = Math.min(cm, fitAt(pat, b.n - d, radii, prof, j0, j1, x0, null));
                cp = Math.min(cp, fitAt(pat, b.n + d, radii, prof, j0, j1, x0, null));
            }
            f.nSigmaStat = curvatureSigma(cm, f.chi2, cp, d, f.points - 11);
            // and the drop size's (a share): the misfit at sizes 12% either side, the index free near its best
            double ca = Double.POSITIVE_INFINITY, cb = Double.POSITIVE_INFINITY;
            RainbowOptics.Pattern pa = RainbowOptics.pattern(1, b.a / 1.12, b.sigma), pb = RainbowOptics.pattern(1, b.a * 1.12, b.sigma);
            for (double n = b.n - 0.0008; n <= b.n + 0.0008 + 1e-12; n += 0.0002) {
                ca = Math.min(ca, fitAt(pa, n, radii, prof, j0, j1, x0, null));
                cb = Math.min(cb, fitAt(pb, n, radii, prof, j0, j1, x0, null));
            }
            f.aSigma = curvatureSigma(ca, f.chi2, cb, Math.log(1.12), f.points - 11);
            // the width only tells the size where the waves' spread beats the Sun's disk (drops under about 0.3 mm): past
            // that the Sun and the colours set the width, and any misfit of the camera's colours shows as size
            double airy = RainbowOptics.AIRY_FWHM * RainbowOptics.scale(1, b.n, 550, b.a);
            double floor = 0.1 + 0.25 * sq(2 * RainbowOptics.SUN_DEG / airy);
            f.aSigma = Double.isNaN(f.aSigma) ? floor : Math.sqrt(f.aSigma * f.aSigma + floor * floor);
        }
        return f;
    }

    /** The index between the scan's steps: a parabola through the misfit 0.0001 either side. */
    static double polish(Best b, double[] radii, double[][] prof, int j0, int j1, double x0) {
        double h = 0.0001, cm = fitAt(b.pat, b.n - h, radii, prof, j0, j1, x0, null), cp = fitAt(b.pat, b.n + h, radii, prof, j0, j1, x0, null);
        double den = cm - 2 * b.chi + cp;
        if (!(den > 0)) return b.n;
        return b.n + Math.max(-h, Math.min(h, 0.5 * h * (cm - cp) / den));
    }

    /**
     * An uncertainty from how fast the misfit grows either side ({@code chi2 = min + (x/sigma)^2 s^2}): s^2 the misfit
     * per point, widened by sqrt(3) because neighbouring bins share light.
     */
    static double curvatureSigma(double cm, double c0, double cp, double d, int dof) {
        double curv = (cm + cp - 2 * c0) / (d * d);
        if (!(curv > 0) || dof < 1) return Double.NaN;
        double s2 = c0 / dof;
        return Math.sqrt(2 * s2 / curv) * Math.sqrt(3);
    }

    /** The fitted bow (or the textbook's, at index {@code n}), its sky included, at radii j0..j1: {@code [3][j1 - j0]}. */
    static double[][] render(Fit f, double n, double[] radii, int j0, int j1) {
        double[] rr = RainbowOptics.radii(f.k, n), c = new double[3];
        double[][] o = new double[3][j1 - j0];
        for (int j = j0; j < j1; j++) {
            RainbowOptics.rgb(f.pat, rr, radii[j], c);
            for (int ch = 0; ch < 3; ch++) o[ch][j - j0] = f.gain[ch] * c[ch] + f.b0[ch] + f.b1[ch] * (radii[j] - f.x0);
        }
        return o;
    }

    /** The fitted sky's brightness at each radius. */
    static double[] background(Fit f, double[] radii) {
        double[] o = new double[radii.length];
        for (int j = 0; j < o.length; j++) {
            double x = radii[j] - f.x0;
            o[j] = RainbowOptics.luminance(f.b0[0] + f.b1[0] * x, f.b0[1] + f.b1[1] * x, f.b0[2] + f.b1[2] * x);
        }
        return o;
    }

    /** How fast Descartes's radius moves with the index (degrees per unit). */
    static double dRadius(int k, double n) {
        return (RainbowOptics.radius(k, n + 1e-4) - RainbowOptics.radius(k, n - 1e-4)) / 2e-4;
    }

    // ------------------------------------------------------------------------------------------------
    // the stripes and the second bow

    /** The faint stripes inside the main bow, in its green over the sky, yours and the fitted bow's, and the drop size they give. */
    static void stripes(Result r, Fit fit) {
        int m = r.radii.length;
        double[] gD = new double[m], gM = new double[m], gT = new double[m];
        for (int j = 0; j < m; j++) {
            double bg = fit.b0[1] + fit.b1[1] * (r.radii[j] - fit.x0);
            gD[j] = r.data[1][j] - bg;
            gM[j] = r.model[1][j] - bg;
            gT[j] = r.textbook[1][j] - bg;
        }
        // the noise: green's scatter about the fitted bow, over the fit's window
        double ss = 0;
        int k = 0;
        for (int j = 0; j < m; j++) {
            if (Math.abs(r.radii[j] - fit.x0) > 4 || Double.isNaN(gD[j])) continue;
            double e = gD[j] - gM[j];
            ss += e * e;
            k++;
        }
        double noise = k > 0 ? Math.sqrt(ss / k / 3) : 0;
        double pk = peakOf(r.radii, gD, r.peak - 1.5, r.peak + 1.5, 1), pkM = peakOf(r.radii, gM, r.peak - 1.5, r.peak + 1.5, 1),
                pkT = peakOf(r.radii, gT, r.peak - 2.5, r.peak + 2.5, 1);
        double[] sd = stripes(r.radii, gD, pk, noise), sm = stripes(r.radii, gM, pkM, 0), st = stripes(r.radii, gT, pkT, 0);
        r.stripes = (int) sd[0];
        r.stripeGap = sd[1];
        r.stripeGapTextbook = st[1];
        if (r.stripes > 0 && !Double.isNaN(r.stripeGap)) {
            // like for like: the fitted bow's own stripes, spaced as (λ / a)^(2/3)
            r.aStripesMm = sm[0] > 0 && !Double.isNaN(sm[1]) ? fit.aMm * Math.pow(sm[1] / r.stripeGap, 1.5)
                    : RainbowOptics.dropFromSpacing(1, fit.n, 540, r.stripeGap);
        }
    }

    /**
     * Stripes inward of {@code peak} in {@code v} (the bow over the sky): a dip and a rise each more than five times the
     * noise and 4% of the bow, within 6° of it. {count, the first's gap from the peak (degrees)}.
     */
    static double[] stripes(double[] radii, double[] v, double peak, double noise) {
        if (Double.isNaN(peak)) return new double[]{0, Double.NaN};
        int n = radii.length;
        double step = radii[1] - radii[0];
        double[] sm = new double[n];
        smooth(v, 1, sm);
        int jp = (int) Math.round((peak - radii[0]) / step);
        if (jp < 1 || jp >= n) return new double[]{0, Double.NaN};
        double top = sm[jp], th = Math.max(5 * noise, 0.04 * top);
        if (!(top > 0)) return new double[]{0, Double.NaN};
        int count = 0, state = 0, jMax = -1;
        double runMin = top, runMax = 0, first = Double.NaN;
        for (int j = jp - 1; j >= 1 && peak - radii[j] <= 6; j--) {
            double y = sm[j];
            if (Double.isNaN(y)) break;
            if (state == 0) {
                if (y < runMin) runMin = y;
                else if (y > runMin + th) {
                    state = 1;
                    runMax = y;
                    jMax = j;
                }
            } else {
                if (y > runMax) {
                    runMax = y;
                    jMax = j;
                } else if (y < runMax - th) {
                    count++;
                    if (count == 1) {
                        double a = sm[jMax + 1], b = sm[jMax], c = sm[jMax - 1], den = a - 2 * b + c;
                        // radii fall as j falls: a is the outer neighbour
                        double off = den < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / den)) : 0;
                        first = peak - (radii[jMax] - off * step);
                    }
                    state = 0;
                    runMin = y;
                }
            }
        }
        return new double[]{count, first};
    }

    /**
     * The second bow, outside the first with the same drops: its own index free; found when it clearly beats a plain
     * sky, stands out 1.5% and has its colours the other way round. Then water's index from the gap between the bows,
     * the lens's part of the gap's uncertainty from refitting both with the scale {@link #LENS_SCALE} out, and
     * Alexander's dark band between them.
     */
    static void second(Result r, Fit main, Rings pr, boolean[] use, double[] radii, double[][] keptPts, Rings rg, Cone cone, double[] up, double elevPrior,
                       Progress p) {
        double R2 = RainbowOptics.radius(2, main.n);
        int n0 = pr.bin(R2 - 3), n1 = pr.bin(R2 + 4.5) + 1;
        if (pr.rhoOf(n1 - 1) < R2 + 4.4) return;
        int[] used = new int[1];
        double[][] prof = median(pr, use, n0, n1, used);
        if (prof == null || used[0] < 4) {
            prof = median(pr, null, n0, n1, used);
            if (prof == null || used[0] < 4) return;
        }
        RainbowOptics.Pattern pat = RainbowOptics.pattern(2, main.aMm, main.sigma);
        double x0 = R2;
        Best b = new Best();
        for (double n = main.n - 0.012; n <= main.n + 0.012 + 1e-12; n += 0.0005) {
            check(p);
            double chi = fitAt(pat, n, radii, prof, n0, n1, x0, null);
            if (chi < b.chi) {
                b.chi = chi;
                b.n = n;
                b.pat = pat;
            }
        }
        if (b.pat == null) return;
        for (double n = b.n - 0.0005; n <= b.n + 0.0005 + 1e-12; n += 0.0001) {
            double chi = fitAt(pat, n, radii, prof, n0, n1, x0, null);
            if (chi < b.chi) {
                b.chi = chi;
                b.n = n;
            }
        }
        b.n = polish(b, radii, prof, n0, n1, x0);
        Fit f = new Fit();
        f.k = 2;
        f.n = b.n;
        f.aMm = main.aMm;
        f.sigma = main.sigma;
        f.pat = pat;
        f.x0 = x0;
        f.chi2 = fitAt(pat, b.n, radii, prof, n0, n1, x0, f);
        double d = 0.0008;
        f.nSigmaStat = curvatureSigma(fitAt(pat, b.n - d, radii, prof, n0, n1, x0, null), f.chi2, fitAt(pat, b.n + d, radii, prof, n0, n1, x0, null), d,
                f.points - 7);
        double plain = lineChi2(radii, prof, n0, n1, x0), s2 = f.chi2 / Math.max(1, f.points - 7);
        int w0 = pr.bin(R2 - 4), w1 = Math.min(pr.nb, pr.bin(R2 + 5.5) + 1);
        double[][] data = slice(prof, w0, w1), model = render(f, f.n, radii, w0, w1), tb = render(f, RainbowOptics.WATER_D, radii, w0, w1);
        double[] rad = Arrays.copyOfRange(radii, w0, w1), lumD = lum(data);
        // 3.12: the second bow's brightest ring is looked for in its own light, the fitted sky taken away. It's faint (a
        // few percent over the sky) and broad, so a sky brightening toward the horizon moved its top a tenth of a degree
        double[] sky = background(f, rad);
        double pk = peakOf(rad, minus(lumD, sky), R2 - 1, R2 + 3, 1);
        boolean clear = plain - f.chi2 > 25 * s2 && f.gain[1] > 0;
        if (!clear || Double.isNaN(pk)) return;
        r.contrast2 = contrastOf(rad, lumD, pk, -3.5, -1.5, 2.0, 3.5, 0.6);
        r.colourSlope2 = colourSlope(rad, data, pk - 0.8, pk + 1.6);
        if (!(r.contrast2 >= CONTRAST2) || !(r.colourSlope2 < -0.5 * HaloFinder.BOW_COLOUR) || pk < SECOND_LO || pk > SECOND_HI) return;
        r.second = true;
        r.peak2 = pk;
        r.peak2Textbook = peakOf(rad, minus(lum(tb), sky), R2 - 2, R2 + 3.5, 1);
        r.n2 = f.n;
        r.radii2 = rad;
        r.data2 = data;
        r.model2 = model;
        r.textbook2 = tb;
        // water's index from the gap: the lens's scale moves both bows nearly alike
        r.gap = RainbowOptics.radius(2, f.n) - RainbowOptics.radius(1, main.n);
        r.nGap = RainbowOptics.indexFromGap(r.gap);
        double gapScale = gapScaleShift(keptPts, rg, cone, use, up, elevPrior, R2);
        double s1 = Double.isNaN(main.nSigmaStat) ? 0.002 : main.nSigmaStat, sTwo = Double.isNaN(f.nSigmaStat) ? 0.002 : f.nSigmaStat;
        double sg = Math.sqrt(sq(s1 * dRadius(1, main.n)) + sq(sTwo * dRadius(2, f.n)) + sq(gapScale));
        r.nGapSigma = sg / Math.abs(RainbowOptics.gap(r.nGap + 1e-4) - RainbowOptics.gap(r.nGap - 1e-4)) * 2e-4;
        if (!Double.isNaN(r.nGap) && r.nGapSigma < r.nSigma) {
            r.nBest = r.nGap;
            r.nBestSigma = r.nGapSigma;
        }
        // Alexander's dark band: slice by slice, the sky between the bows against inside the first and outside the second
        double R1 = r.peak;
        int a0 = pr.bin(R1 - 5), a1 = pr.bin(R1 - 2), b0 = pr.bin(R1 + 1.5), b1 = pr.bin(pk - 1.5), c0 = pr.bin(pk + 2), c1 = pr.bin(pk + 4);
        if (pr.rhoOf(c1) < pk + 3.9 || b1 <= b0) return;
        double[] in = new double[SECTORS], out = new double[SECTORS];
        int m = 0;
        for (int s = 0; s < SECTORS; s++) {
            double li = meanLum(pr, s, a0, a1), lb = meanLum(pr, s, b0, b1), lo = meanLum(pr, s, c0, c1);
            if (Double.isNaN(li) || Double.isNaN(lb) || Double.isNaN(lo) || li <= 0 || lo <= 0) continue;
            in[m] = 1 - lb / li;
            out[m] = 1 - lb / lo;
            m++;
        }
        if (m >= 3) {
            r.darkVsInside = median(in, m);
            r.darkVsOutside = median(out, m);
        }
    }

    /** How much the gap between the bows would move with the lens's scale {@link #LENS_SCALE} out (degrees). */
    static double gapScaleShift(double[][] keptPts, Rings rg, Cone cone, boolean[] use, double[] up, double elevPrior, double R2) {
        double k = 1 + LENS_SCALE;
        Cone c1 = coneFit(rescale(keptPts, k), cone.c, cone.rho, up, elevPrior, TILT_SIGMA);
        if (c1 == null) return 0.1;
        // the second bow's points round the same slices, seen through the rescaled lens, from the rescaled centre
        double s = 0;
        int n = 0;
        for (int sct = 0; sct < SECTORS; sct++) {
            if (!use[sct]) continue;
            double[] d = pointOn(rg, R2, Rings.psiOf(sct));
            if (d[2] < 0.05) continue;
            double[] q = rescale(new double[][]{d}, k)[0];
            s += Math.acos(clamp(dot(q, c1.c))) / DEG - R2;
            n++;
        }
        if (n == 0) return 0.1;
        return Math.abs(s / n - (c1.rho - cone.rho));
    }

    /** Slice s's mean brightness over bins j0..j1 (NaN if any is empty). */
    static double meanLum(Rings pr, int s, int j0, int j1) {
        double sum = 0;
        int k = 0;
        for (int j = j0; j <= j1; j++) {
            double v = pr.lum(s, j);
            if (Double.isNaN(v)) return Double.NaN;
            sum += v;
            k++;
        }
        return k == 0 ? Double.NaN : sum / k;
    }

    // ------------------------------------------------------------------------------------------------
    // cards

    /** The cards a measured bow earns (the notes' card table), and the daytime sky's rainbow cards. */
    static void cards(Result r) {
        List<String> c = r.cards;
        if (!r.found) return;
        c.add("bow:own");
        double radiusSigma = Math.sqrt(sq(nz(r.rhoSigma)) + sq(nz(r.scaleShift)));
        if (radiusSigma <= 0.5) c.add("bow:measured");
        if (r.fog) {
            if (r.width >= FOG_WIDTH && r.peak >= FOG_LO && r.peak <= FOG_HI && r.chroma <= FOG_CHROMA) c.add("bow:fog");
        } else {
            if (r.colourSlope > HaloFinder.BOW_COLOUR && r.rgbPeaks[0] > r.rgbPeaks[1] && r.rgbPeaks[1] > r.rgbPeaks[2] && r.colourSpread >= 0.5)
                c.add("bow:colours");
            if (Math.abs(r.nBest - WATER) <= 0.005 * WATER && r.nBestSigma <= 0.005 * WATER) c.add("bow:index");
            if (Math.abs(r.nBest - RainbowOptics.WATER_D) <= 0.0013 && r.nBestSigma <= 0.0013) c.add("bow:index2");
            if (r.second) c.add("bow:second");
            if (r.second && r.darkVsInside >= 0.1 && r.darkVsOutside >= 0.1) c.add("bow:dark");
            if (r.stripes >= 1 && !Double.isNaN(r.aStripesMm)) c.add("bow:super");
            if (r.peak <= r.peakTextbook - 1 && r.nBest >= 1.340) c.add("bow:salt");
            String day = SkyHunt.dayCard("rainbow");
            if (day != null) c.add(day);
            if (r.second) {
                String day2 = SkyHunt.dayCard("rainbow2");
                if (day2 != null) c.add(day2);
            }
        }
        if (r.arc >= 300) c.add("bow:circle");
        if (!r.moon && r.lightAlt < 5 && r.arc >= 150) c.add("bow:sunset");
        if (r.moon) c.add("bow:moon");
        if (r.reflection) c.add("bow:reflect");
    }

    // ------------------------------------------------------------------------------------------------
    // words

    static Result refuse(Result r, String code) {
        r.found = false;
        r.refusal = code;
        r.whyNot = whyNot(r);
        return r;
    }

    /** Why a picture wasn't measured, in a few plain sentences. */
    public static String whyNot(Result r) {
        String c = r.refusal;
        if ("sun".equals(c)) return r.moon ? "That's toward the Moon. A moonbow is on the other side of the sky: turn so the Moon is behind you."
                : "That's too near the Sun! Turn round so the Sun is behind you: a rainbow is always on the other side of the sky from it. Never look at the Sun.";
        if ("view".equals(c)) return "The shadow of your head is too far out of the picture for its rainbow to show. Turn so the "
                + (r.moon ? "Moon" : "Sun") + " is right behind you and the circles on the screen are in view.";
        if ("clipped".equals(c)) return "Too much of the bow's sky is burnt white in the picture, so its colours can't be read. "
                + "Turn a little so the brightest sky is out of view, or wait for a cloud.";
        if ("arc".equals(c)) return String.format(Locale.US, "Only a scrap of the bow could be measured (%.0f° of it). "
                + "Get more of its curve in the picture: a quarter of the way round or more is best.", r.arc);
        if ("rms".equals(c)) return "That doesn't sit on a clean circle (spray blowing about?). Try again with a steady mist.";
        if ("place".equals(c)) return String.format(Locale.US, "There's a bow-like shape, but it isn't round the shadow of your head "
                + "(it's %.0f° off), so it isn't a rainbow from drops in front of you. A painted rainbow, a flag or a halo?", r.centreOff);
        if ("radius".equals(c)) return String.format(Locale.US, "That ring is %.1f° from the shadow of your head, not a rainbow's 40-42°. "
                + "A halo, or a painted bow?", r.peak);
        if ("faint".equals(c)) return String.format(Locale.US, "The bow is too faint to measure (only %.1f%% brighter than the sky round it). "
                + "Try a darker background behind the spray, like shady trees.", 100 * Math.max(0, r.contrast));
        if ("colours".equals(c)) return "Its colours are the wrong way round for a rainbow: a real one always has red on the outside. "
                + "A painted or printed rainbow?";
        if ("nocolour".equals(c)) return "That bright ring has hardly any colour, and a rainbow always has red on the outside. "
                + "Try again where the bow is brighter.";
        return "I couldn't find a rainbow round the shadow of your head. Put the " + (r.moon ? "Moon" : "Sun")
                + " at your back and look 42° from your shadow (the red circle on the screen), with the bow in the picture.";
    }

    /** The result's headline. */
    public static String headline(Result r) {
        if (!r.found) return "No rainbow measured";
        if (r.fog) return "A fogbow!";
        if (r.reflection) return "A reflection rainbow, measured!";
        if (r.moon) return r.second ? "A double moonbow, measured!" : "A moonbow, measured!";
        return r.second ? "A double rainbow, measured!" : "A rainbow, measured!";
    }

    /** What was measured, a sentence each, each beside the textbook's. */
    public static List<String> words(Result r) {
        List<String> w = new ArrayList<String>();
        if (!r.found) {
            w.add(r.whyNot);
            return w;
        }
        if (r.fog) {
            w.add(String.format(Locale.US, "Tiny fog drops, about %s across, make a wide white bow: its brightest ring is %.1f° from the shadow "
                    + "of your head and %.1f° wide (the textbook's fogbow with drops that size: %.1f°, %.1f° wide).", mm(2 * r.aMm), r.peak, r.width,
                    r.peakTextbook, r.widthTextbook));
            w.add("Fog drops are too small to bend the colours apart cleanly: their light spreads out as waves do, so the colours overlap into white.");
        } else {
            w.add(String.format(Locale.US, "Its brightest ring is %.1f° from the shadow of your head. The textbook's rainbow, measured the same way: %.1f°.",
                    r.peak, r.peakTextbook));
            w.add(String.format(Locale.US, "Water's index from your rainbow: %.3f ± %.3f; the textbook: %.3f. That number is how much water bends light: "
                    + "a bigger one would make a smaller bow.", r.n, Math.max(0.001, r.nSigma), RainbowOptics.WATER_D));
            if (r.second && !Double.isNaN(r.nGap)) w.add(String.format(Locale.US, "From the %.1f° gap between your two bows: %.4f ± %.4f. "
                    + "The gap doesn't care how the lens stretches the picture, so it's the sharper measure.", r.gap, r.nGap, Math.max(0.0001, r.nGapSigma)));
            if (!Double.isNaN(r.colourSpread)) w.add(String.format(Locale.US, "Red is on the outside and blue inside, %.1f° apart; the textbook's are %.1f° apart. "
                    + "Newton showed that white light is all these colours mixed.", r.colourSpread, r.colourSpreadTextbook));
            if (r.stripes > 0 && !Double.isNaN(r.aStripesMm)) w.add(String.format(Locale.US, "Your drops are about %s across: the faint stripe inside "
                    + "the bow is %.1f° from it, and drops that size space it just so (%d stripe%s, light waves adding up and cancelling).", mm(2 * r.aStripesMm),
                    r.stripeGap, r.stripes, r.stripes == 1 ? "" : "s"));
            else if (r.aSigma <= 0.3) w.add(String.format(Locale.US, "Your drops are about %s across, from how sharp the bow is.", mm(2 * r.aMm)));
            else if (r.aMm >= 0.4) w.add("Your drops are big ones, a millimetre or more across: big drops make a sharp, bright bow.");
            if (r.second) w.add(String.format(Locale.US, "The second bow is %.1f° out (the textbook's: %.1f°), with its colours the other way round: "
                    + "red inside. Its light bounced twice inside each drop.", r.peak2, r.peak2Textbook));
            if (r.second && !Double.isNaN(r.darkVsInside)) w.add(String.format(Locale.US, "Between the bows the sky is %.0f%% darker than inside the "
                    + "main bow: Alexander's dark band, where no drop sends you any light.", 100 * r.darkVsInside));
            if (r.nBest >= 1.337) w.add("Your water bends light more than plain water does. Salt in it?");
        }
        if (r.arc >= 300) w.add("You caught the whole circle!");
        else w.add(String.format(Locale.US, "You measured %.0f° of its circle.", r.arc));
        return w;
    }

    /** A length in millimetres for a kid: "0.4 mm", "1 mm", "0.05 mm". */
    static String mm(double v) {
        if (v >= 0.95) return String.format(Locale.US, "%.0f mm", v);
        if (v >= 0.095) return String.format(Locale.US, "%.1f mm", v);
        return String.format(Locale.US, "%.2f mm", v);
    }

    // ------------------------------------------------------------------------------------------------
    // small things

    static void check(Progress p) {
        if (p.cancelled()) throw new CancelledException();
    }

    static double sq(double v) {
        return v * v;
    }

    static double nz(double v) {
        return Double.isNaN(v) ? 0 : v;
    }

    static double clamp(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double norm(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    static double[] unit(double[] a) {
        double n = norm(a);
        return new double[]{a[0] / n, a[1] / n, a[2] / n};
    }

    /** The angle between two directions (degrees). */
    static double angle(double[] a, double[] b) {
        return Astro.sep(a, b) / DEG;
    }

    /** East-north-up into the camera's axes. */
    static double[] toCam(double[] M, double[] v) {
        return new double[]{M[0] * v[0] + M[3] * v[1] + M[6] * v[2], M[1] * v[0] + M[4] * v[1] + M[7] * v[2], M[2] * v[0] + M[5] * v[1] + M[8] * v[2]};
    }

    /** The camera's axes into east-north-up. */
    static double[] toEnu(double[] M, double[] v) {
        return new double[]{M[0] * v[0] + M[1] * v[1] + M[2] * v[2], M[3] * v[0] + M[4] * v[1] + M[5] * v[2], M[6] * v[0] + M[7] * v[1] + M[8] * v[2]};
    }

    /** Two unit vectors square to {@code c} and to each other. */
    static double[][] perpPair(double[] c) {
        double[] u = HaloOptics.perp(c);
        return new double[][]{u, unit(HaloOptics.cross(c, u))};
    }

    static double[][] copy(double[][] a) {
        double[][] o = new double[a.length][];
        for (int i = 0; i < a.length; i++) o[i] = a[i].clone();
        return o;
    }

    static double[][] slice(double[][] p, int j0, int j1) {
        double[][] o = new double[p.length][];
        for (int i = 0; i < p.length; i++) o[i] = Arrays.copyOfRange(p[i], j0, j1);
        return o;
    }

    static double[] minus(double[] a, double[] b) {
        double[] o = new double[a.length];
        for (int i = 0; i < o.length; i++) o[i] = a[i] - b[i];
        return o;
    }

    /** The middle of the first {@code n} values (reorders them). */
    static double median(double[] v, int n) {
        Arrays.sort(v, 0, n);
        return n % 2 == 1 ? v[n / 2] : 0.5 * (v[n / 2 - 1] + v[n / 2]);
    }

    /** The mean of v over bins a..b (NaN ones left out; NaN if all are). */
    static double mean(double[] v, int a, int b) {
        double s = 0;
        int k = 0;
        for (int j = Math.max(0, a); j <= Math.min(v.length - 1, b); j++) {
            if (Double.isNaN(v[j])) continue;
            s += v[j];
            k++;
        }
        return k == 0 ? Double.NaN : s / k;
    }

    /** A running mean over ±{@code half} bins, NaN where the middle is NaN (NaN neighbours left out). */
    static void smooth(double[] v, int half, double[] out) {
        int n = v.length;
        for (int j = 0; j < n; j++) {
            if (Double.isNaN(v[j])) {
                out[j] = Double.NaN;
                continue;
            }
            double s = 0;
            int k = 0;
            for (int i = Math.max(0, j - half); i <= Math.min(n - 1, j + half); i++) {
                if (Double.isNaN(v[i])) continue;
                s += v[i];
                k++;
            }
            out[j] = s / k;
        }
    }
}
