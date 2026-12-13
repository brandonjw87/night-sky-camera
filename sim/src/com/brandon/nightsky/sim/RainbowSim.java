package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.RainbowLook;
import com.brandon.nightsky.processing.RainbowOptics;
import com.brandon.nightsky.processing.YuvFrame;

import java.nio.ByteBuffer;
import java.util.Random;

/**
 * Rainbows drawn from the physics as the 0.5x camera sees them (3.10, the Rainbow Lab's simulator).
 * <p>
 * The bow's light is worked out here on its own, not with the Lab's tables: every 5 nm from 400 to 700, water's index
 * (the IAPWS curve shifted to the scene's water); Descartes's angle and the turn's curvature found numerically from the
 * turn itself ({@code kπ + 2 asin b − 2(k+1) asin(b/n)}, its least by halving, its curvature by differences); the
 * Fresnel share; Airy's pattern {@code Ai²(−g)} from a fine table of its own, for 41 drop sizes across a log-normal
 * spread; the Sun's limb-darkened disk sampled point by point in two dimensions; then the colours through the CIE
 * functions into sRGB balanced to white sunlight. Both bows, the light inside the first and outside the second.
 * <p>
 * The picture: a pinhole 0.5x (110° on its long side, 1200 x 1600 upright), a sky of rain cloud brighter toward the
 * horizon with soft clouds in it, the ground below the horizon (where a far-off shower's bow doesn't reach; a hose's
 * spray is in front of the ground and its bow goes on), or a shady backdrop or fog; trees in front of everything; the
 * camera's exposure, the sRGB curve, noise and 8 bits. The phone's sensors can be out (the compass, the tilt) and the
 * lens's scale can be out, as the Lab will be told.
 */
public final class RainbowSim {
    private RainbowSim() {}

    static final double DEG = Math.PI / 180;

    /** What to draw. */
    public static final class Scene {
        public String name = "";
        /** The Sun (apparent, degrees). */
        public double sunAlt = 20, sunAz = 250;
        /** Where the camera points: its height, how far round from the shadow's direction, its roll (degrees). */
        public double camAlt = 12, camAzOff = 0, camRoll = 0;
        /** The drops: water's index (yellow light), their radius (mm) and spread. */
        public double nD = RainbowOptics.WATER_D, aMm = 0.5, sigma = 0.15;
        /** The main bow's brightest over the background there (a share). */
        public double contrast = 0.15;
        public boolean second = true;
        /** The colours the wrong way round (a painted bow). */
        public boolean reversed;
        /** A far-off shower: the bow only above the horizon. Else spray in front of everything. */
        public boolean natural = true;
        /** The backdrop: 0 rain cloud and ground, 1 a shady garden (hose), 2 fog. */
        public int backdrop;
        /** The part of the ring with drops in it (degrees round from its top). */
        public double arcFrom = -180, arcTo = 180;
        /** A reflection rainbow (off a lake): centred as high above the horizon as the Sun. */
        public boolean reflection;
        /** A painted rainbow this far round (degrees) from the shadow of your head instead of a real one (0: none). */
        public double paintedOff;
        /** Trees hiding this share of the ring. */
        public double trees;
        /** A 22° halo round the Sun, no bow. */
        public boolean halo;
        public boolean noBow;
        /** The camera's exposure against the usual. */
        public double exposure = 1;
        /** The noise (8-bit levels). */
        public double noiseDn = 1.5;
        public int w = 1200, h = 1600;
        /** The camera's view on its long side (degrees). */
        public double fovLong = 109.7;
        public long seed = 1;
        /** What the phone believes: its compass and tilt this far out (degrees), its lens's scale this share out. */
        public double headingErr, tiltErr, scaleErr;
    }

    /** A picture drawn, what the phone believes about it, and the truth. */
    public static final class Shot {
        public int[] argb;
        public int w, h;
        /** The focal length (px) and pose the phone believes. */
        public double f;
        public double[] viewToEnu;
        /** The Sun. */
        public double[] light;
        /** The truth: Descartes's radii of the drawn water, and the brightest rings measured on the drawn light by the Lab's code. */
        public double R1, R2, peak1 = Double.NaN, peak2 = Double.NaN;
        public double[] rho;
        public double[][] bow;

        public RainbowLook.Frame frame() {
            return new RainbowLook.Frame(argb, w, h, f, viewToEnu, light);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the bow's light, straight from the physics

    /** Ai²(−g), g from {@link #G_LO} every {@link #G_STEP}: the simulator's own table. */
    static final double G_LO = -25, G_HI = 160, G_STEP = 0.002;
    private static float[] ai2;

    static synchronized float[] ai2() {
        if (ai2 != null) return ai2;
        int n = (int) Math.round((G_HI - G_LO) / G_STEP) + 1;
        float[] t = new float[n];
        for (int i = 0; i < n; i++) {
            double a = RainbowOptics.ai(-(G_LO + i * G_STEP));
            t[i] = (float) (a * a);
        }
        ai2 = t;
        return t;
    }

    static double ai2(float[] t, double g) {
        if (g <= G_LO) return 0;
        if (g >= G_HI) return 1 / (2 * Math.PI * Math.sqrt(g));
        double x = (g - G_LO) / G_STEP;
        int i = (int) x;
        return t[i] + (x - i) * (t[i + 1] - t[i]);
    }

    /** The turn of a ray entering at impact parameter {@code b} (radians) after {@code k} reflections inside. */
    static double turn(int k, double n, double b) {
        return k * Math.PI + 2 * Math.asin(b) - 2 * (k + 1) * Math.asin(b / n);
    }

    /** {radius (degrees), the turn's curvature h'', the impact parameter} at the least turn, found numerically. */
    public static double[] descartes(int k, double n) {
        double lo = 0, hi = 1 - 1e-12;
        for (int it = 0; it < 200; it++) {
            double m = (lo + hi) / 2;
            double slope = 2 / Math.sqrt(1 - m * m) - 2 * (k + 1) / Math.sqrt(n * n - m * m);
            if (slope < 0) lo = m;
            else hi = m;
        }
        double b = (lo + hi) / 2, d = 1e-4;
        double D = turn(k, n, b), h2 = (turn(k, n, b + d) - 2 * D + turn(k, n, b - d)) / (d * d);
        return new double[]{Math.abs(D / DEG - 180), h2, b};
    }

    /** The share of the light along the bow's ray (in, k reflections, out), both polarisations' mean. */
    static double fresnel(int k, double n, double b) {
        double ci = Math.sqrt(1 - b * b), sr = b / n, cr = Math.sqrt(1 - sr * sr);
        double rs = Math.pow((ci - n * cr) / (ci + n * cr), 2), rp = Math.pow((n * ci - cr) / (n * ci + cr), 2);
        return 0.5 * ((1 - rs) * (1 - rs) * Math.pow(rs, k) + (1 - rp) * (1 - rp) * Math.pow(rp, k));
    }

    /** The Sun's disk across the bow: taps every {@code step} degrees, from points of the disk (limb-darkened) summed. */
    static double[] sunTaps(double step) {
        double R = RainbowOptics.SUN_DEG, u = RainbowOptics.LIMB;
        int h = (int) Math.ceil(R / step);
        double[] k = new double[2 * h + 1];
        double sum = 0;
        for (int t = -h; t <= h; t++) {
            double s = 0;
            for (int i = 0; i < 12; i++) {
                double x = (t - 0.5 + (i + 0.5) / 12) * step;
                for (int j = 0; j < 80; j++) {
                    double y = -R + (j + 0.5) * 2 * R / 80, r2 = (x * x + y * y) / (R * R);
                    if (r2 >= 1) continue;
                    s += 1 - u * (1 - Math.sqrt(1 - r2));
                }
            }
            k[t + h] = s;
            sum += s;
        }
        for (int i = 0; i < k.length; i++) k[i] /= sum;
        return k;
    }

    /**
     * The bow's own light (linear red, green and blue; a unit of plain sunlight is white) at radii {@code rho} (an even
     * grid): the main bow, and the second when asked; the colours turned round when {@code reversed}.
     */
    public static double[][] bowLight(double nD, double aMm, double sigma, boolean second, boolean reversed, double[] rho) {
        float[] t = ai2();
        int nl = 61;
        double[][] W = new double[nl][3];
        double[] white = new double[3];
        for (int l = 0; l < nl; l++) {
            double lam = 400 + 5 * l, s = RainbowOptics.planck(lam, RainbowOptics.SUN_K);
            double[] c = RainbowOptics.cmf(lam);
            W[l] = RainbowOptics.toRgb(new double[]{s * c[0], s * c[1], s * c[2]});
            for (int ch = 0; ch < 3; ch++) white[ch] += W[l][ch];
        }
        for (int l = 0; l < nl; l++) for (int ch = 0; ch < 3; ch++) W[l][ch] /= white[ch];
        int nz = sigma > 0 ? 41 : 1;
        double[] r = new double[nz], w = new double[nz];
        double wSum = 0;
        for (int i = 0; i < nz; i++) {
            double z = nz == 1 ? 0 : -3 + 6.0 * i / (nz - 1);
            r[i] = Math.exp(sigma * z);
            w[i] = Math.exp(-z * z / 2);
            wSum += w[i];
        }
        double step = rho[1] - rho[0];
        double[] sun = sunTaps(step);
        int h = sun.length / 2, m = rho.length;
        double[][] out = new double[3][m];
        double[] I = new double[m + 2 * h];
        for (int k = 1; k <= (second ? 2 : 1); k++) {
            for (int l = 0; l < nl; l++) {
                double lam = 400 + 5 * l;
                double n = nD + (reversed ? -1 : 1) * (RainbowOptics.water(lam, 20) - RainbowOptics.WATER_D);
                double[] dd = descartes(k, n);
                double R = dd[0], amp0 = fresnel(k, n, dd[2]) * Math.pow(dd[1], -2.0 / 3) * Math.pow(lam, -1.0 / 3);
                double[] s = new double[nz], amp = new double[nz];
                for (int i = 0; i < nz; i++) {
                    double a = aMm * r[i];
                    s[i] = Math.cbrt(dd[1] / 2) * Math.pow(lam * 1e-6 / (2 * Math.PI * a), 2.0 / 3) / DEG;
                    amp[i] = w[i] * amp0 * Math.pow(a, 7.0 / 3) / wSum;
                }
                for (int j = 0; j < I.length; j++) {
                    double rr = rho[0] + (j - h) * step, u = k == 1 ? R - rr : rr - R, v = 0;
                    for (int i = 0; i < nz; i++) v += amp[i] * ai2(t, u / s[i]);
                    I[j] = v;
                }
                for (int j = 0; j < m; j++) {
                    double v = 0;
                    for (int q = 0; q < sun.length; q++) v += sun[q] * I[j + q];
                    for (int ch = 0; ch < 3; ch++) out[ch][j] += v * W[l][ch];
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // the picture

    /** The camera's axes (x right, y down, z out of the back) into east-north-up, pointing at a height and azimuth with a roll. */
    public static double[] pose(double altDeg, double azDeg, double rollDeg) {
        double[] F = HaloOptics.enu(altDeg, azDeg);
        double az = azDeg * DEG;
        double[] r0 = {Math.cos(az), -Math.sin(az), 0};
        double[] d0 = cross(F, r0);
        double c = Math.cos(rollDeg * DEG), s = Math.sin(rollDeg * DEG);
        double[] right = new double[3], down = new double[3];
        for (int i = 0; i < 3; i++) {
            right[i] = c * r0[i] + s * d0[i];
            down[i] = -s * r0[i] + c * d0[i];
        }
        return new double[]{right[0], down[0], F[0], right[1], down[1], F[1], right[2], down[2], F[2]};
    }

    /** The backdrop's linear light in a direction (before the exposure). */
    static void backdrop(Scene sc, double[] d, double[][] waves, double[] out) {
        double el = Math.asin(Math.max(-1, Math.min(1, d[2]))) / DEG;
        double tex = 0;
        for (double[] wv : waves) tex += wv[3] * Math.sin(wv[0] * d[0] + wv[1] * d[1] + wv[2] * d[2] + wv[4]);
        if (sc.backdrop == 2) {
            double v = 0.30 * (1 + 0.004 * el) * (1 + 0.03 * tex);
            out[0] = v;
            out[1] = v * 1.02;
            out[2] = v * 1.05;
            return;
        }
        if (sc.backdrop == 1) {
            double v = 0.05 * (1 + 0.25 * tex) * (1 + 0.003 * el);
            out[0] = v * 0.8;
            out[1] = v * 1.2;
            out[2] = v * 0.55;
            return;
        }
        if (el < 0) {
            double v = 0.045 * (1 + 0.3 * tex);
            out[0] = v;
            out[1] = v * 1.2;
            out[2] = v * 0.7;
            return;
        }
        double v = (1 + 0.6 * Math.exp(-el / 14)) * (1 + 0.06 * tex) * (1 + 0.05 * Math.sin(Math.atan2(d[0], d[1]) * 2));
        out[0] = 0.17 * v;
        out[1] = 0.19 * v;
        out[2] = 0.24 * v;
    }

    /** Draws the scene. */
    public static Shot draw(Scene sc) {
        Random rnd = new Random(sc.seed);
        double[] sun = HaloOptics.enu(sc.sunAlt, sc.sunAz);
        double antiAz = (sc.sunAz + 180) % 360;
        double[] M = pose(sc.camAlt, antiAz + sc.camAzOff, sc.camRoll);
        double f = (Math.max(sc.w, sc.h) / 2.0) / Math.tan(sc.fovLong / 2 * DEG);
        double[] centre = sc.reflection ? HaloOptics.enu(sc.sunAlt, antiAz)
                : sc.paintedOff != 0 ? HaloOptics.enu(-sc.sunAlt + 8, antiAz + sc.paintedOff) : new double[]{-sun[0], -sun[1], -sun[2]};
        double[] e1 = upPerp(centre), e2 = cross(centre, e1);

        // the bow's light from 5° to 70°, every 0.01° (the light inside the bow fading toward the middle)
        double step = 0.01;
        double[] rho = new double[6501];
        for (int j = 0; j < rho.length; j++) rho[j] = 5 + j * step;
        double rhoLo = rho[0], rhoHi = rho[rho.length - 1];
        boolean ring = sc.arcTo - sc.arcFrom >= 360;
        double[][] bow = sc.noBow || sc.halo ? null : bowLight(sc.nD, sc.aMm, sc.sigma, sc.second, sc.reversed, rho);
        Shot shot = new Shot();
        shot.R1 = descartes(1, sc.nD)[0];
        shot.R2 = descartes(2, sc.nD)[0];
        shot.rho = rho;
        shot.bow = bow;

        // soft clouds and texture: a few waves over the sky
        double[][] waves = new double[7][];
        for (int i = 0; i < waves.length; i++) {
            double kk = 4 + 10 * rnd.nextDouble();
            double[] dir = unit(new double[]{rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()});
            waves[i] = new double[]{kk * dir[0], kk * dir[1], kk * dir[2], (0.5 + rnd.nextDouble()) / Math.sqrt(waves.length), 2 * Math.PI * rnd.nextDouble()};
        }
        // the bow's brightness: its brightest over the backdrop at the bow's top
        double scale = 0;
        if (bow != null) {
            double best = 0;
            for (int j = 0; j < rho.length; j++) if (Math.abs(rho[j] - shot.R1) < 3) best = Math.max(best, lum(bow, j));
            double[] top = new double[3], bg = new double[3];
            for (int i = 0; i < 3; i++) top[i] = Math.cos(shot.R1 * DEG) * centre[i] + Math.sin(shot.R1 * DEG) * e1[i];
            backdrop(sc, top, waves, bg);
            scale = sc.contrast * RainbowOptics.luminance(bg[0], bg[1], bg[2]) / best;
        }
        // trees in front, along the ring
        int nTrees = (int) Math.round(sc.trees * 360 / 25);
        double[][] trees = new double[nTrees][];
        for (int i = 0; i < nTrees; i++) {
            double psi = (sc.arcFrom + (i + 0.5) * (sc.arcTo - sc.arcFrom) / nTrees) * DEG, r = (shot.R1 + 1) * DEG;
            double[] c = new double[3];
            for (int q = 0; q < 3; q++) c[q] = Math.cos(r) * centre[q] + Math.sin(r) * (Math.cos(psi) * e1[q] + Math.sin(psi) * e2[q]);
            trees[i] = new double[]{c[0], c[1], c[2], Math.cos(8.5 * DEG)};
        }
        // the halo's ring round the Sun (red inside)
        double[] haloAt = {21.7, 21.85, 22.05};

        int w = sc.w, h = sc.h;
        int[] argb = new int[w * h];
        double cx = w / 2.0, cy = h / 2.0;
        double[] d = new double[3], bg = new double[3];
        int[] lut = srgbLut();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double X = (x + 0.5 - cx) / f, Y = (y + 0.5 - cy) / f, inv = 1 / Math.sqrt(X * X + Y * Y + 1);
                double vx = X * inv, vy = Y * inv, vz = inv;
                d[0] = M[0] * vx + M[1] * vy + M[2] * vz;
                d[1] = M[3] * vx + M[4] * vy + M[5] * vz;
                d[2] = M[6] * vx + M[7] * vy + M[8] * vz;
                backdrop(sc, d, waves, bg);
                double R = bg[0], G = bg[1], B = bg[2];
                if (bow != null) {
                    double cs = d[0] * centre[0] + d[1] * centre[1] + d[2] * centre[2];
                    double rr = Math.acos(Math.max(-1, Math.min(1, cs))) / DEG;
                    if (rr > rhoLo && rr < rhoHi) {
                        double psi = Math.atan2(d[0] * e2[0] + d[1] * e2[1] + d[2] * e2[2], d[0] * e1[0] + d[1] * e1[1] + d[2] * e1[2]) / DEG;
                        double a = ring ? 1 : ramp(psi - sc.arcFrom, 5) * ramp(sc.arcTo - psi, 5);
                        if (sc.natural) a *= ramp(Math.asin(d[2]) / DEG, 0.3);
                        if (a > 0) {
                            double fj = (rr - rhoLo) / step;
                            int j = Math.min(rho.length - 2, (int) fj);
                            double fr = fj - j;
                            R += scale * a * (bow[0][j] + fr * (bow[0][j + 1] - bow[0][j]));
                            G += scale * a * (bow[1][j] + fr * (bow[1][j + 1] - bow[1][j]));
                            B += scale * a * (bow[2][j] + fr * (bow[2][j + 1] - bow[2][j]));
                        }
                    }
                }
                if (sc.halo) {
                    double g = Math.acos(Math.max(-1, Math.min(1, d[0] * sun[0] + d[1] * sun[1] + d[2] * sun[2]))) / DEG;
                    double[] c = {R, G, B};
                    for (int ch = 0; ch < 3; ch++) if (g > haloAt[ch]) c[ch] *= 1 + 0.2 * Math.exp(-(g - haloAt[ch]) / 1.5);
                    // and the sky brighter toward the Sun
                    double glow = 1 + 1.5 * Math.exp(-g / 25);
                    R = c[0] * glow;
                    G = c[1] * glow;
                    B = c[2] * glow;
                }
                for (double[] tr : trees) {
                    if (d[0] * tr[0] + d[1] * tr[1] + d[2] * tr[2] > tr[3]) {
                        double v = 0.025 * (1 + 0.3 * Math.sin(37 * d[0] + 41 * d[1]) * Math.sin(43 * d[2] + 29 * d[0]));
                        R = v * 0.7;
                        G = v;
                        B = v * 0.5;
                        break;
                    }
                }
                double ex = 1.6 * sc.exposure;
                int r8 = toByte(lut, R * ex, rnd, sc.noiseDn), g8 = toByte(lut, G * ex, rnd, sc.noiseDn), b8 = toByte(lut, B * ex, rnd, sc.noiseDn);
                argb[y * w + x] = 0xFF000000 | (r8 << 16) | (g8 << 8) | b8;
            }
        }
        shot.argb = argb;
        shot.w = w;
        shot.h = h;
        shot.f = f * (1 + sc.scaleErr);
        shot.viewToEnu = pose(sc.camAlt + sc.tiltErr, antiAz + sc.camAzOff + sc.headingErr, sc.camRoll);
        shot.light = sun;
        if (bow != null) {
            // the truth, measured on the drawn light (0.1° bins) by the Lab's own peak code
            int nb = (rho.length - 1) / 10;
            double[] rb = new double[nb], lb = new double[nb];
            for (int b = 0; b < nb; b++) {
                rb[b] = rhoLo + (b + 0.5) * 0.1;
                double s = 0;
                for (int q = 0; q < 10; q++) s += lum(bow, b * 10 + q);
                lb[b] = s / 10;
            }
            shot.peak1 = RainbowLook.peakOf(rb, lb, shot.R1 - 3, shot.R1 + 1, 1);
            if (sc.second) shot.peak2 = RainbowLook.peakOf(rb, lb, shot.R2 - 1, shot.R2 + 3, 1);
        }
        return shot;
    }

    /**
     * The picture as the phone's camera hands it to the app (3.12): a YUV 4:2:0 frame from a sensor turned a quarter
     * (the brightness of every pixel, the colours averaged over each 2 x 2, full-range BT.601, rounded to whole levels,
     * as the Rainbow robot's frames are made), turned back upright by the app's own {@link YuvFrame}.
     */
    public static int[] throughCamera(int[] argb, int w, int h) {
        int W = h, H = w;
        byte[] y = new byte[W * H], u = new byte[W * H / 4], v = new byte[W * H / 4];
        for (int j = 0; j < H; j += 2) {
            for (int i = 0; i < W; i += 2) {
                int rs = 0, gs = 0, bs = 0;
                for (int dj = 0; dj < 2; dj++) {
                    for (int di = 0; di < 2; di++) {
                        int ii = i + di, jj = j + dj;
                        // the sensor's (ii, jj) is the upright picture's (H - 1 - jj, ii)
                        int c = argb[ii * w + (H - 1 - jj)];
                        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                        y[jj * W + ii] = (byte) level(0.299 * r + 0.587 * g + 0.114 * b);
                        rs += r;
                        gs += g;
                        bs += b;
                    }
                }
                double r = rs / 4.0, g = gs / 4.0, b = bs / 4.0, l = 0.299 * r + 0.587 * g + 0.114 * b;
                int ci = (j / 2) * (W / 2) + i / 2;
                u[ci] = (byte) level(128 + (b - l) / 1.772);
                v[ci] = (byte) level(128 + (r - l) / 1.402);
            }
        }
        int[] out = new int[w * h];
        YuvFrame.upright(ByteBuffer.wrap(y), W, ByteBuffer.wrap(u), ByteBuffer.wrap(v), W / 2, 1, 0, 0, W, H, 1, 90, out);
        return out;
    }

    static int level(double v) {
        long q = Math.round(v);
        return (int) Math.max(0, Math.min(255, q));
    }

    /** 0 below 0, 1 above {@code soft}, a straight ramp between. */
    static double ramp(double v, double soft) {
        return v <= 0 ? 0 : v >= soft ? 1 : v / soft;
    }

    static double lum(double[][] p, int j) {
        return RainbowOptics.luminance(p[0][j], p[1][j], p[2][j]);
    }

    /** Linear light (0..1) into sRGB levels ×16, by table. */
    static int[] srgbLut() {
        int[] t = new int[4097];
        for (int i = 0; i <= 4096; i++) {
            double v = i / 4096.0, s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
            t[i] = (int) Math.round(s * 255 * 16);
        }
        return t;
    }

    static int toByte(int[] lut, double v, Random rnd, double noise) {
        double c = Math.max(0, Math.min(1, v)) * 4096;
        int i = (int) c;
        double s = i >= 4096 ? lut[4096] : lut[i] + (c - i) * (lut[i + 1] - lut[i]);
        long q = Math.round(s / 16 + noise * rnd.nextGaussian());
        return (int) Math.max(0, Math.min(255, q));
    }

    /** A unit vector square to c, toward the zenith. */
    static double[] upPerp(double[] c) {
        double[] up = {0, 0, 1};
        double dd = c[2];
        double[] u = {up[0] - dd * c[0], up[1] - dd * c[1], up[2] - dd * c[2]};
        double n = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        if (n < 1e-6) return unit(new double[]{-c[1], c[0], 0.0001});
        return new double[]{u[0] / n, u[1] / n, u[2] / n};
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] unit(double[] a) {
        double n = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        return new double[]{a[0] / n, a[1] / n, a[2] / n};
    }
}
