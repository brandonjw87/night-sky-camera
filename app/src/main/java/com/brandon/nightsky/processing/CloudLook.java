package com.brandon.nightsky.processing;

/**
 * What the camera's picture says about the clouds in it (3.8, the Cloud Collector), measured the way the WMO's
 * International Cloud Atlas tells the clouds apart, so {@link Clouds} can name them:
 * <ul>
 * <li><b>Cloud or clear sky</b>, pixel by pixel, from red against blue: clear sky scatters blue far more than red
 * (Rayleigh: as the inverse fourth power of the wavelength, five times as much at 450 nm as at 700 nm), while cloud
 * droplets and ice scatter all colours alike and look white or grey. The ratio of red to blue light, R/B, is the
 * all-sky cameras' classic test (Long and others, 2006): above about 0.7 here, cloud. The ground, trees and roofs (dark,
 * and greener or redder than any sky) and the glare round the Sun are left out.</li>
 * <li><b>How big the cloud's elements look</b>, its grains, ripples and rounded masses, from the picture's
 * autocorrelation (how alike it is to itself shifted by each distance, worked out through its Fourier transform and
 * averaged over every direction): a cloud made of regular elements dips and rises again to a peak at their spacing,
 * an element being about half of it across, where an even layer or a texture of every size only falls. The Atlas
 * separates three clouds by just this: elements narrower than one degree (a little finger at arm's length) are
 * cirrocumulus, one to five degrees altocumulus, wider than five stratocumulus (seen more than 30° up).</li>
 * <li><b>Fibrous or not:</b> cirrus's hair-like streaks run one way, which shows in the brightness's gradients (the
 * structure tensor's coherence, from 0 for no direction to 1 for parallel streaks), measured on the picture with its
 * slow changes taken out, so the smooth side of a heap doesn't count as a streak.</li>
 * <li><b>Shading, evenness and edges:</b> dark parts (stratocumulus, altocumulus, cumulus bases) against the brightest
 * parts; how even the grey is (stratus, altostratus, nimbostratus); and how sharp the cloud's edge against clear sky is
 * (cumulus's are sharp, cirrus's soft).</li>
 * <li><b>The Sun through it:</b> a burnt-white disk with cloud round it (a thin veil: cirrostratus, which makes halos),
 * a dim glow with no edge ("as through ground glass": altostratus), or nothing (thick cloud).</li>
 * <li><b>How blue the clear sky is</b> on Horace-Bénédict de Saussure's cyanometer (1789), whose 53 shades of Prussian
 * blue run from 0, white, to 52, almost black: he found 19.7 at Geneva and 23.6 on the Col du Géant at 3,365 m;
 * Humboldt found 46 high on Chimborazo in 1802. Here it's read from the clear sky's red against blue (with the
 * camera's white balance fixed at daylight): about 20 times the logarithm of B/R, so a milky sky is near 10, a fine
 * lowland blue near 20, a deep mountain blue past 40.</li>
 * </ul>
 * The picture is an ordinary camera frame (sRGB, made linear first), each pixel a known direction on the sky.
 */
public final class CloudLook {
    private CloudLook() {}

    /** Red over blue (linear) above which a pixel is cloud. */
    public static final double CLOUD_RB = 0.70;
    /** Pixels nearer the Sun than this (degrees) are its glare; nearer the horizon than this, the ground's clutter. */
    public static final double SUN_GLARE_DEG = 10, LOW_DEG = 6;
    /** How far from where it should be the Sun is looked for, by default (degrees: the compass's error). */
    public static final double SUN_SEARCH_DEG = 8;
    /** The spectrum's square (pixels). */
    static final int FFT = 128;

    /** How the Sun shows. */
    public enum Sun { NOT_IN_VIEW, CLEAR, THIN, GROUND_GLASS, HIDDEN }

    /** What was measured. */
    public static final class Look {
        /** Sky pixels measured, and the share of them that is cloud. */
        public int skyPx;
        public double cover = Double.NaN;
        /** How high the picture's middle is (degrees). */
        public double centreAltDeg = Double.NaN;
        /** The elements' width (degrees, NaN: no regular elements) and how clearly they stand out (the bump's height over the smooth fall, 1 = none). */
        public double elementDeg = Double.NaN, elementPeak = 1;
        /** 0 (no direction) to 1 (parallel streaks). */
        public double fibrous;
        /** 0 (no dark parts) to 1 (dark parts black against the brightest). */
        public double shading;
        /** 0 (uneven) to 1 (perfectly even grey). */
        public double evenness;
        /** 0 (soft, smeared edges against clear sky) to 1 (sharp), NaN if there's no clear sky to have an edge against. */
        public double edges = Double.NaN;
        /** The cloud's brightness against the clear sky's (NaN: no clear sky). */
        public double cloudOverSky = Double.NaN;
        /** The cloud's mean brightness (linear, 0 to 1) and the clear sky's. */
        public double cloudLum = Double.NaN, skyLum = Double.NaN;
        public Sun sun = Sun.NOT_IN_VIEW;
        /** The cyanometer's degree for the clear sky (0 white to 52), NaN if too little clear sky or it's too near the Sun. */
        public double cyan = Double.NaN;
        /** The clear sky's mean colour (sRGB, for showing). */
        public int skyColour;
    }

    static final double[] LIN = new double[256];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LIN[i] = c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
    }

    /**
     * Measures a picture: {@code argb} {@code w} x {@code h}, {@code sky} each pixel's direction, {@code sun} the Sun's
     * (east-north-up; null if it's down), its place in the picture ({@code sunX, sunY}, NaN if outside) and the pixels
     * a degree spans in the middle.
     */
    public static Look measure(int[] argb, int w, int h, HaloFinder.Sky sky, double[] sun, double sunX, double sunY, double pxPerDeg) {
        return measure(argb, w, h, sky, sun, sunX, sunY, pxPerDeg, SUN_SEARCH_DEG);
    }

    /**
     * As above, the Sun looked for within {@code sunSearchDeg} of {@code sunX, sunY} (the compass's error, when the
     * Sun's place comes from the compass rather than from its burnt-white disk seen in the picture).
     */
    public static Look measure(int[] argb, int w, int h, HaloFinder.Sky sky, double[] sun, double sunX, double sunY, double pxPerDeg,
                               double sunSearchDeg) {
        Look o = new Look();
        int n = w * h;
        float[] lum = new float[n];
        byte[] cls = new byte[n]; // 0 left out, 1 clear, 2 cloud
        double[] mid = sky.dir(w / 2.0, h / 2.0);
        if (mid != null) o.centreAltDeg = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, mid[2]))));
        double cosGlare = Math.cos(Math.toRadians(SUN_GLARE_DEG)), sinLow = Math.sin(Math.toRadians(LOW_DEG)), cos45 = Math.cos(Math.toRadians(45));
        // the directions on a coarse grid (they change slowly), each pixel's from the nearest
        int g = 8, gw = w / g + 2, gh = h / g + 2;
        double[][] dirs = new double[gw * gh][];
        for (int j = 0; j < gh; j++) for (int i = 0; i < gw; i++) dirs[j * gw + i] = sky.dir(Math.min(w - 1, i * g) + 0.5, Math.min(h - 1, j * g) + 0.5);
        double sumClearR = 0, sumClearG = 0, sumClearB = 0, cyanR = 0, cyanB = 0;
        int clear = 0, cloud = 0, cyanN = 0;
        double sumCloudL = 0, sumClearL = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int k = y * w + x;
                double[] d = dirs[((y + g / 2) / g) * gw + (x + g / 2) / g];
                if (d == null || d[2] < sinLow) continue;
                double dotSun = sun == null ? -1 : d[0] * sun[0] + d[1] * sun[1] + d[2] * sun[2];
                if (dotSun > cosGlare) continue;
                int c = argb[k];
                int ri = (c >> 16) & 255, gi = (c >> 8) & 255, bi = c & 255;
                if (ri >= 250 || gi >= 250 || bi >= 250) continue;
                double r = LIN[ri], gg = LIN[gi], b = LIN[bi];
                double l = 0.2126 * r + 0.7152 * gg + 0.0722 * b;
                lum[k] = (float) l;
                double rb = r / Math.max(b, 1e-4);
                // the ground and things on it: dark, and greener or redder than sky or cloud
                if (l < 0.02 || (rb > 1.25 && l < 0.25) || (gg > 1.25 * b && gg > 1.05 * r && l < 0.3)) continue;
                if (rb >= CLOUD_RB) {
                    cls[k] = 2;
                    cloud++;
                    sumCloudL += l;
                } else {
                    cls[k] = 1;
                    clear++;
                    sumClearL += l;
                    sumClearR += r;
                    sumClearG += gg;
                    sumClearB += b;
                    if (dotSun < cos45 && d[2] > Math.sin(Math.toRadians(30))) {
                        cyanR += r;
                        cyanB += b;
                        cyanN++;
                    }
                }
            }
        }
        o.skyPx = clear + cloud;
        if (o.skyPx < 0.05 * n) return o;
        o.cover = cloud / (double) o.skyPx;
        if (cloud > 0) o.cloudLum = sumCloudL / cloud;
        if (clear > 0) {
            o.skyLum = sumClearL / clear;
            int cr = (int) Math.round(255 * gamma(sumClearR / clear)), cg = (int) Math.round(255 * gamma(sumClearG / clear)), cb = (int) Math.round(255 * gamma(sumClearB / clear));
            o.skyColour = 0xFF000000 | (clamp(cr) << 16) | (clamp(cg) << 8) | clamp(cb);
        }
        if (cloud > 0 && clear > 0.02 * o.skyPx) o.cloudOverSky = o.cloudLum / Math.max(1e-4, o.skyLum);
        if (cyanN > 0.05 * o.skyPx && cyanN > 200) o.cyan = cyan(cyanR / cyanN, cyanB / cyanN);
        if (cloud >= 0.03 * o.skyPx) {
            shadingAndEvenness(lum, cls, n, o);
            o.fibrous = fibrous(lum, cls, w, h, (int) Math.round(pxPerDeg / 2));
            if (clear > 0.03 * o.skyPx) o.edges = edges(lum, cls, w, h, pxPerDeg, o);
            spectrum(lum, cls, w, h, pxPerDeg, o);
        }
        o.sun = sun(argb, lum, cls, w, h, sunX, sunY, pxPerDeg, sunSearchDeg, o);
        return o;
    }

    /** The cyanometer's degree from the clear sky's mean red and blue (linear): 20 ln(B/R), 0 to 52. */
    public static double cyan(double r, double b) {
        if (r <= 0 || b <= 0) return Double.NaN;
        return Math.max(0, Math.min(52, 20 * Math.log(b / r)));
    }

    static double gamma(double l) {
        return l <= 0.0031308 ? 12.92 * l : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    /** Shading (the dark tenth against the bright tenth) and evenness (from the spread) of the cloud's pixels. */
    static void shadingAndEvenness(float[] lum, byte[] cls, int n, Look o) {
        int[] hist = new int[1024];
        int m = 0;
        double s = 0, ss = 0;
        for (int k = 0; k < n; k++) {
            if (cls[k] != 2) continue;
            double l = lum[k];
            hist[Math.min(1023, (int) (l * 1023))]++;
            s += l;
            ss += l * l;
            m++;
        }
        if (m < 10) return;
        double mean = s / m, sd = Math.sqrt(Math.max(0, ss / m - mean * mean));
        double p10 = pct(hist, m, 0.10), p90 = pct(hist, m, 0.90);
        o.shading = p90 <= 0 ? 0 : Math.max(0, Math.min(1, 1 - p10 / p90));
        o.evenness = Math.max(0, Math.min(1, 1 - sd / Math.max(1e-4, mean) / 0.35));
    }

    static double pct(int[] hist, int m, double q) {
        int want = (int) Math.round(q * (m - 1)), c = 0;
        for (int i = 0; i < hist.length; i++) {
            c += hist[i];
            if (c > want) return (i + 0.5) / 1023;
        }
        return 1;
    }

    /**
     * The structure tensor's coherence over the cloud's fine structure (its brightness less a blur of it over {@code
     * blurPx}, so the slow rise and fall across a big lump, which runs one way in any small window, doesn't count), in
     * 16-pixel windows weighted by their texture.
     */
    static double fibrous(float[] lum, byte[] cls, int w, int h, int blurPx) {
        float[] fine = highPass(lum, w, h, Math.max(1, blurPx));
        int win = 16;
        double num = 0, den = 0;
        for (int wy = 1; wy + win < h - 1; wy += win) {
            for (int wx = 1; wx + win < w - 1; wx += win) {
                double jxx = 0, jyy = 0, jxy = 0;
                int cnt = 0;
                for (int y = wy; y < wy + win; y++) {
                    for (int x = wx; x < wx + win; x++) {
                        int k = y * w + x;
                        if (cls[k] != 2 || cls[k - 1] != 2 || cls[k + 1] != 2 || cls[k - w] != 2 || cls[k + w] != 2) continue;
                        double gx = (fine[k + 1] - fine[k - 1]) / 2, gy = (fine[k + w] - fine[k - w]) / 2;
                        jxx += gx * gx;
                        jyy += gy * gy;
                        jxy += gx * gy;
                        cnt++;
                    }
                }
                if (cnt < win * win / 2) continue;
                double tr = jxx + jyy;
                if (tr <= 1e-12) continue;
                double disc = Math.sqrt((jxx - jyy) * (jxx - jyy) + 4 * jxy * jxy);
                double coh = disc / tr;
                num += coh * tr;
                den += tr;
            }
        }
        return den > 0 ? num / den : 0;
    }

    /** The picture less its box blur of radius {@code r} (two passes of running sums). */
    static float[] highPass(float[] lum, int w, int h, int r) {
        float[] a = new float[w * h], b = new float[w * h];
        for (int y = 0; y < h; y++) {
            double s = 0;
            int row = y * w;
            for (int x = -r; x <= r; x++) s += lum[row + Math.max(0, Math.min(w - 1, x))];
            for (int x = 0; x < w; x++) {
                a[row + x] = (float) (s / (2 * r + 1));
                s += lum[row + Math.min(w - 1, x + r + 1)] - lum[row + Math.max(0, x - r)];
            }
        }
        for (int x = 0; x < w; x++) {
            double s = 0;
            for (int y = -r; y <= r; y++) s += a[Math.max(0, Math.min(h - 1, y)) * w + x];
            for (int y = 0; y < h; y++) {
                b[y * w + x] = lum[y * w + x] - (float) (s / (2 * r + 1));
                s += a[Math.min(h - 1, y + r + 1) * w + x] - a[Math.max(0, y - r) * w + x];
            }
        }
        return b;
    }

    /**
     * How sharp the cloud's edges are: at each cloud pixel next to clear sky, the steepest change of brightness over a
     * few pixels, against the whole step from clear sky to cloud; 1 when the step is over within a third of a degree.
     */
    static double edges(float[] lum, byte[] cls, int w, int h, double pxPerDeg, Look o) {
        double step = Math.abs(o.cloudLum - o.skyLum);
        if (step < 1e-3) return Double.NaN;
        int reach = Math.max(1, (int) Math.round(pxPerDeg / 3));
        double sum = 0;
        int m = 0;
        for (int y = reach; y < h - reach; y++) {
            for (int x = reach; x < w - reach; x++) {
                int k = y * w + x;
                if (cls[k] != 2) continue;
                boolean edge = cls[k - 1] == 1 || cls[k + 1] == 1 || cls[k - w] == 1 || cls[k + w] == 1;
                if (!edge) continue;
                double d = Math.max(Math.abs(lum[k + reach] - lum[k - reach]), Math.abs(lum[k + reach * w] - lum[k - reach * w]));
                sum += Math.min(1, d / step);
                m++;
            }
        }
        return m < 10 ? Double.NaN : sum / m;
    }

    /** Elements narrower than this (degrees) are measured in the finer of the two squares. */
    static final double FINE_DEG = 1.5;
    /** How far above the dip before it the autocorrelation's next peak must stand for regular elements (0 to 1). */
    static final double REGULAR = 0.1;

    /**
     * The elements' size from the autocorrelation of the cloud's brightness in the middle of the picture: how alike the
     * picture is to itself shifted by each distance, averaged over every direction. Regular elements (grains, masses,
     * lumps) make it dip and then rise again to a peak at their spacing, an element being about half of it across;
     * a cloud with no elements (an even layer, or texture at every size) only falls. At two scales: the biggest square
     * of the middle (for masses and lumps of a few degrees and more), and the middle half of it sampled twice as finely
     * (for grains smaller than a degree, which the big square's samples are too coarse to see).
     */
    static void spectrum(float[] lum, byte[] cls, int w, int h, double pxPerDeg, Look o) {
        int side = Math.min(w, h);
        double[] coarse = regular(lum, cls, w, h, side, pxPerDeg), fine = regular(lum, cls, w, h, side / 2, pxPerDeg);
        double[] use;
        if (fine != null && fine[1] >= REGULAR && fine[0] < FINE_DEG) use = fine;
        else if (coarse != null && coarse[1] >= REGULAR) use = coarse;
        else use = fine == null ? coarse : coarse == null ? fine : fine[1] > coarse[1] ? fine : coarse;
        if (use == null) return;
        // as a ratio, 1 for none: 2 at the threshold, 4 for a strong pattern
        o.elementPeak = 1 + 10 * Math.max(0, use[1]);
        if (use[1] >= REGULAR) o.elementDeg = use[0];
    }

    /** The Hann window's own autocorrelation by distance (for taking its fall out), worked out once. */
    private static double[] windowAcf;

    /**
     * The autocorrelation's first peak in the {@code side} x {@code side} square of the picture's middle (each sample
     * the mean of the cloud pixels in its patch): {element width in degrees (half the peak's distance), how far the
     * peak stands above the dip before it}, or null if the square isn't mostly cloud. The square is windowed and
     * padded to twice its size so the shifts don't wrap round, and the window's own fall with distance is divided out.
     */
    static double[] regular(float[] lum, byte[] cls, int w, int h, int side, double pxPerDeg) {
        if (side < FFT) return null;
        int x0 = (w - side) / 2, y0 = (h - side) / 2;
        double[] v = new double[FFT * FFT];
        double sc = side / (double) FFT;
        int inCloud = 0;
        double mean = 0;
        for (int j = 0; j < FFT; j++) {
            int ya = y0 + (int) (j * sc), yb = Math.max(ya + 1, y0 + (int) ((j + 1) * sc));
            for (int i = 0; i < FFT; i++) {
                int xa = x0 + (int) (i * sc), xb = Math.max(xa + 1, x0 + (int) ((i + 1) * sc));
                double sum = 0;
                int c = 0, all = 0;
                for (int y = ya; y < Math.min(h, yb); y++) {
                    for (int x = xa; x < Math.min(w, xb); x++) {
                        all++;
                        int k = y * w + x;
                        if (cls[k] != 2) continue;
                        sum += lum[k];
                        c++;
                    }
                }
                if (c * 2 > all) {
                    v[j * FFT + i] = sum / c;
                    mean += sum / c;
                    inCloud++;
                } else {
                    v[j * FFT + i] = Double.NaN;
                }
            }
        }
        if (inCloud < 0.6 * FFT * FFT) return null;
        mean /= inCloud;
        int n2 = 2 * FFT;
        double[] re = new double[n2 * n2], im = new double[n2 * n2];
        for (int j = 0; j < FFT; j++) {
            double wy = 0.5 - 0.5 * Math.cos(2 * Math.PI * (j + 0.5) / FFT);
            for (int i = 0; i < FFT; i++) {
                double wx = 0.5 - 0.5 * Math.cos(2 * Math.PI * (i + 0.5) / FFT);
                double x = v[j * FFT + i];
                re[j * n2 + i] = (Double.isNaN(x) ? 0 : (x - mean) / Math.max(1e-4, mean)) * wx * wy;
            }
        }
        double[] acf = ringAcf(re, im, n2);
        double[] wa = windowAcf();
        int maxLag = (int) (0.4 * FFT);
        double[] a = new double[maxLag + 1];
        if (acf[0] <= 0) return null;
        for (int r = 0; r <= maxLag; r++) a[r] = acf[r] / acf[0] / Math.max(1e-6, wa[r] / wa[0]);
        // the first peak standing clearly above the lowest point before it (later ones are its multiples, or noise)
        int at = -1;
        double low = a[1], strongest = 0;
        for (int r = 2; r < maxLag; r++) {
            low = Math.min(low, a[r - 1]);
            if (!(a[r] >= a[r - 1] && a[r] > a[r + 1])) continue;
            double rise = a[r] - low;
            strongest = Math.max(strongest, rise);
            if (rise >= REGULAR) {
                at = r;
                break;
            }
        }
        if (at < 0) return new double[]{Double.NaN, strongest};
        double rise = a[at] - low;
        // the peak's distance to a fraction of a sample (a parabola through it and its neighbours)
        double den = a[at - 1] - 2 * a[at] + a[at + 1], off = den < 0 ? 0.5 * (a[at - 1] - a[at + 1]) / den : 0;
        double lagDeg = (at + Math.max(-0.5, Math.min(0.5, off))) * sc / pxPerDeg;
        return new double[]{lagDeg / 2, rise};
    }

    /** The autocorrelation of a padded n x n picture (in {@code re}; {@code im} zeros), averaged round each distance (in samples). */
    static double[] ringAcf(double[] re, double[] im, int n) {
        fft2(re, im, n);
        for (int k = 0; k < re.length; k++) {
            re[k] = re[k] * re[k] + im[k] * im[k];
            im[k] = 0;
        }
        fft2(re, im, n);
        int rings = n / 2;
        double[] sum = new double[rings];
        int[] cnt = new int[rings];
        for (int j = 0; j < n; j++) {
            int dy = j <= n / 2 ? j : j - n;
            for (int i = 0; i < n; i++) {
                int dx = i <= n / 2 ? i : i - n;
                int r = (int) Math.round(Math.sqrt(dx * dx + dy * dy));
                if (r >= rings) continue;
                sum[r] += re[j * n + i];
                cnt[r]++;
            }
        }
        for (int r = 0; r < rings; r++) if (cnt[r] > 0) sum[r] /= cnt[r];
        return sum;
    }

    static synchronized double[] windowAcf() {
        if (windowAcf != null) return windowAcf;
        int n2 = 2 * FFT;
        double[] re = new double[n2 * n2], im = new double[n2 * n2];
        for (int j = 0; j < FFT; j++) {
            double wy = 0.5 - 0.5 * Math.cos(2 * Math.PI * (j + 0.5) / FFT);
            for (int i = 0; i < FFT; i++) re[j * n2 + i] = wy * (0.5 - 0.5 * Math.cos(2 * Math.PI * (i + 0.5) / FFT));
        }
        windowAcf = ringAcf(re, im, n2);
        return windowAcf;
    }

    /** An in-place 2D FFT of an n x n complex array (n a power of two). */
    static void fft2(double[] re, double[] im, int n) {
        double[] r = new double[n], i = new double[n];
        for (int y = 0; y < n; y++) {
            System.arraycopy(re, y * n, r, 0, n);
            System.arraycopy(im, y * n, i, 0, n);
            fft(r, i);
            System.arraycopy(r, 0, re, y * n, n);
            System.arraycopy(i, 0, im, y * n, n);
        }
        for (int x = 0; x < n; x++) {
            for (int y = 0; y < n; y++) {
                r[y] = re[y * n + x];
                i[y] = im[y * n + x];
            }
            fft(r, i);
            for (int y = 0; y < n; y++) {
                re[y * n + x] = r[y];
                im[y * n + x] = i[y];
            }
        }
    }

    /** A radix-2 FFT in place. */
    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double a = -2 * Math.PI / len, wr = Math.cos(a), wi = Math.sin(a);
            for (int s = 0; s < n; s += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int u = s + k, v = s + k + len / 2;
                    double tr = re[v] * cr - im[v] * ci, ti = re[v] * ci + im[v] * cr;
                    re[v] = re[u] - tr;
                    im[v] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                    double nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
    }

    /**
     * How the Sun shows, if it's in the picture (looked for within {@code searchDeg} of where it should be): its disk
     * burnt white (clear, or through a thin veil if cloud is all round it), a dim glow brighter than the cloud round it
     * but nowhere white (ground glass), or nothing (hidden).
     */
    static Sun sun(int[] argb, float[] lum, byte[] cls, int w, int h, double sx, double sy, double pxPerDeg, double searchDeg, Look o) {
        if (Double.isNaN(sx) || Double.isNaN(sy)) return Sun.NOT_IN_VIEW;
        double reach = Math.max(1.0, searchDeg) * pxPerDeg;
        if (sx < -reach || sy < -reach || sx >= w + reach || sy >= h + reach) return Sun.NOT_IN_VIEW;
        double r1 = Math.max(2, 1.0 * pxPerDeg);
        int burnt = 0, inside = 0;
        double bx = 0, by = 0, peak = 0;
        for (int y = Math.max(0, (int) (sy - reach)); y < Math.min(h, (int) (sy + reach) + 1); y++) {
            for (int x = Math.max(0, (int) (sx - reach)); x < Math.min(w, (int) (sx + reach) + 1); x++) {
                if (Math.hypot(x - sx, y - sy) > reach) continue;
                inside++;
                int c = argb[y * w + x];
                int ri = (c >> 16) & 255, gi = (c >> 8) & 255, bi = c & 255;
                if (ri >= 250 && gi >= 250 && bi >= 245) {
                    burnt++;
                    bx += x;
                    by += y;
                }
                peak = Math.max(peak, 0.2126 * LIN[ri] + 0.7152 * LIN[gi] + 0.0722 * LIN[bi]);
            }
        }
        // too little of where it could be is in the picture to say
        if (inside < 0.25 * Math.PI * reach * reach) return Sun.NOT_IN_VIEW;
        if (burnt >= 0.3 * Math.PI * r1 * r1) {
            bx /= burnt;
            by /= burnt;
            // the sky round the burnt disk, from the glare's edge out to 20 degrees: cloud all round, or blue
            int r2 = (int) Math.round(SUN_GLARE_DEG * pxPerDeg), r3 = (int) Math.round(20 * pxPerDeg);
            int ringCloud = 0, ringAll = 0;
            for (int y = Math.max(0, (int) by - r3); y < Math.min(h, (int) by + r3 + 1); y += 2) {
                for (int x = Math.max(0, (int) bx - r3); x < Math.min(w, (int) bx + r3 + 1); x += 2) {
                    double d = Math.hypot(x - bx, y - by);
                    int k = y * w + x;
                    if (d <= r2 || d > r3 || cls[k] == 0) continue;
                    ringAll++;
                    if (cls[k] == 2) ringCloud++;
                }
            }
            double around = ringAll > 0 ? ringCloud / (double) ringAll : 0;
            return around > 0.5 ? Sun.THIN : Sun.CLEAR;
        }
        double base = Double.isNaN(o.cloudLum) ? 0 : o.cloudLum;
        if (peak > 1.6 * base && peak > 0.3) return Sun.GROUND_GLASS;
        return Sun.HIDDEN;
    }
}
