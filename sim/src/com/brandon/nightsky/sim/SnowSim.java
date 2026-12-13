package com.brandon.nightsky.sim;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Snow crystals caught on a dark glove, as the ultrawide camera sees them at its closest focus (3.9, the Snowflake
 * Catcher's simulator): one or two hundredths of a millimetre per pixel.
 * <p>
 * The glove is a knitted one (rows of V-shaped stitches of plied wool, each about 3 mm wide, a little soft, with a
 * fuzz of loose fibres over it, some sharp and some out of focus) or black felt (a mat of short fibres). The light
 * is uneven, as it is under the phone held 2 cm over the glove: brighter on one side, sometimes a soft shadow.
 * <p>
 * The crystal is clear ice: its edges catch the light and look bright, its flat faces only a little (the glove shows
 * through them), its ridges and ribs are bright lines; rime and graupel are white and opaque, a ball of frozen
 * droplets lit from one side. Each kind is drawn as photographs show it (Libbrecht's field guide, 2006): stellar
 * dendrites with six arms and side branches parallel to the neighbouring arms, never quite alike; fernlike ones
 * denser; stellar plates with broad flat arm ends; sectored plates with ridges to the corners; clear hexagonal plates
 * with bright edges; columns side on, often hollow at the ends; needles; capped columns (a column with a plate on
 * each end, seen edge on); bullet rosettes; graupel; clumps of several crystals; the twelve-armed twin; triangular
 * plates. Then a little blur, the sensor's noise after the phone's own processing, and the picture in sRGB.
 */
public final class SnowSim {
    private SnowSim() {}

    /** What the crystal lies on. */
    public enum Cloth { KNIT, FELT }

    /** A picture drawn. */
    public static final class Shot {
        public int[] argb;
        public int w, h;
        public double mmPerPx;
        /** Where the crystal really is (its pixels before the blur), and its middle (px). */
        public boolean[] truth;
        public double cx, cy;
        public String kind;
    }

    /** Edge brightness, clear faces, ribs and ridges, rime's white (linear, for full light). */
    static final float RIM = 0.5f, CLEAR = 0.035f, RIB = 0.22f, WHITE = 0.42f;
    /** Ice's slight blue. */
    static final double[] TINT = {0.92, 0.96, 1.0};

    /**
     * A picture {@code w} x {@code h} at {@code mmPerPx} of the kind {@code kind} (a {@link
     * com.brandon.nightsky.processing.Snowflakes} id; null for the glove alone), about {@code sizeMm} across, turned at
     * random, near the middle; blurred by {@code blurPx} (a Gaussian's sigma: a little for a sharp picture, several
     * pixels for one out of focus); {@code rime} 0 to 1 adds frozen droplets.
     */
    public static Shot shot(String kind, double sizeMm, double mmPerPx, Cloth cloth, int w, int h, long seed, double blurPx, double rime) {
        Random r = new Random(seed);
        float[][] tex = texture(cloth, (int) Math.abs(seed % 2), w, h, mmPerPx);
        float[] light = light(w, h, r);
        float[][] img = new float[3][w * h];
        for (int c = 0; c < 3; c++) for (int k = 0; k < w * h; k++) img[c][k] = tex[c][k] * light[k];
        boolean defocus = blurPx > 2;
        if (defocus) for (int c = 0; c < 3; c++) gauss(img[c], w, h, 0.8 * blurPx);
        Shot s = new Shot();
        s.w = w;
        s.h = h;
        s.mmPerPx = mmPerPx;
        s.kind = kind;
        s.truth = new boolean[w * h];
        if (kind != null) {
            double cx = w / 2.0 + (r.nextDouble() - 0.5) * 0.16 * w, cy = h / 2.0 + (r.nextDouble() - 0.5) * 0.16 * h;
            int half = (int) Math.ceil(sizeMm / mmPerPx * 0.75) + 24;
            int x0 = Math.max(0, (int) cx - half), y0 = Math.max(0, (int) cy - half);
            Ice ice = new Ice(x0, y0, Math.min(w, (int) cx + half) - x0, Math.min(h, (int) cy + half) - y0, mmPerPx);
            ice.place(cx, cy, r.nextDouble() * 2 * Math.PI, 1, 0);
            build(kind, ice, r, sizeMm);
            if (rime > 0) rime(ice, r, rime);
            composite(img, w, ice, light, Math.max(0.3, blurPx));
            double sx = 0, sy = 0;
            int m = 0;
            for (int j = 0; j < ice.h; j++) {
                for (int i = 0; i < ice.w; i++) {
                    if (ice.sdf[j * ice.w + i] >= 0) continue;
                    s.truth[(ice.y0 + j) * w + ice.x0 + i] = true;
                    sx += ice.x0 + i + 0.5;
                    sy += ice.y0 + j + 0.5;
                    m++;
                }
            }
            s.cx = m > 0 ? sx / m : cx;
            s.cy = m > 0 ? sy / m : cy;
        }
        // the sensor's noise after the phone's processing, in sRGB
        int[] px = new int[w * h];
        for (int k = 0; k < w * h; k++) {
            double luma = r.nextGaussian() * 1.8;
            int rr = clamp((int) Math.round(DayTest.srgb(img[0][k]) + luma + r.nextGaussian() * 1.2));
            int gg = clamp((int) Math.round(DayTest.srgb(img[1][k]) + luma + r.nextGaussian() * 1.2));
            int bb = clamp((int) Math.round(DayTest.srgb(img[2][k]) + luma + r.nextGaussian() * 1.2));
            px[k] = 0xFF000000 | rr << 16 | gg << 8 | bb;
        }
        s.argb = px;
        return s;
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    /** Uneven light: brighter toward one side, sometimes the phone's soft shadow over part of the glove. */
    static float[] light(int w, int h, Random r) {
        float[] l = new float[w * h];
        double a = r.nextDouble() * 2 * Math.PI, dx = Math.cos(a), dy = Math.sin(a), g = 0.25 + 0.2 * r.nextDouble(), l0 = 0.95 + 0.15 * r.nextDouble();
        boolean shadow = r.nextDouble() < 0.4;
        double sa = r.nextDouble() * 2 * Math.PI, sr = (0.35 + 0.15 * r.nextDouble()) * w;
        double scx = w / 2.0 + Math.cos(sa) * 0.75 * w, scy = h / 2.0 + Math.sin(sa) * 0.75 * h;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double t = Math.max(0, Math.min(1, ((x - w / 2.0) * dx + (y - h / 2.0) * dy) / w + 0.5));
                double v = l0 * (1 - g * t);
                if (shadow) v *= 1 - 0.35 * (1 - CloudTest.smooth(sr - 0.1 * w, sr + 0.1 * w, Math.hypot(x - scx, y - scy)));
                l[y * w + x] = (float) v;
            }
        }
        return l;
    }

    // ------------------------------------------------------------------------------------------------
    // the glove

    private static final Map<String, float[][]> TEXTURES = new HashMap<String, float[][]>();

    /** The cloth (linear RGB at full light), made once for each kind, variant, size and scale. */
    static synchronized float[][] texture(Cloth cloth, int variant, int w, int h, double s) {
        String key = cloth + "/" + variant + "/" + w + "x" + h + "/" + s;
        float[][] t = TEXTURES.get(key);
        if (t != null) return t;
        Random r = new Random(1000 + variant * 7 + cloth.ordinal() * 31);
        double[] colour = cloth == Cloth.FELT ? new double[]{0.010, 0.010, 0.011}
                : variant == 0 ? new double[]{0.036, 0.036, 0.038} : new double[]{0.014, 0.020, 0.044};
        float[] base = cloth == Cloth.FELT ? felt(w, h, s, r) : knit(w, h, s, r);
        t = new float[3][w * h];
        for (int c = 0; c < 3; c++) for (int k = 0; k < w * h; k++) t[c][k] = (float) (colour[c] * base[k]);
        TEXTURES.put(key, t);
        return t;
    }

    /** A knitted glove's brightness (1 on the yarn's tops): V-shaped stitches of plied yarn, a little soft, a fuzz of fibres over them. */
    static float[] knit(int w, int h, double s, Random r) {
        double sw = 3.1 + 0.5 * r.nextDouble(), sh = 2.4 + 0.3 * r.nextDouble(), ry = 0.27 * sw;
        double offX = r.nextDouble() * sw, offY = r.nextDouble() * sh, rot = (r.nextDouble() - 0.5) * 0.4, cr = Math.cos(rot), sr = Math.sin(rot);
        double ply = Math.toRadians(55), period = 0.42;
        int seed = r.nextInt(1000);
        float[] b = new float[w * h];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                double px = (i + 0.5) * s, py = (j + 0.5) * s;
                double X = px * cr - py * sr + offX, Y = px * sr + py * cr + offY;
                int ci = (int) Math.floor(X / sw), rj = (int) Math.floor(Y / sh);
                double best = 0, along = 0, across = 0;
                for (int cj = rj - 1; cj <= rj + 1; cj++) {
                    for (int cc = ci - 1; cc <= ci + 1; cc++) {
                        for (int leg = 0; leg < 2; leg++) {
                            double ax = cc * sw + (leg == 0 ? 0.12 : 0.88) * sw, ay = cj * sh - 0.25 * sh;
                            double bx = cc * sw + 0.5 * sw, by = cj * sh + 0.95 * sh;
                            double vx = bx - ax, vy = by - ay, l2 = vx * vx + vy * vy;
                            double t = Math.max(0, Math.min(1, ((X - ax) * vx + (Y - ay) * vy) / l2));
                            double dx = X - ax - t * vx, dy = Y - ay - t * vy, d = Math.hypot(dx, dy);
                            if (d >= ry) continue;
                            // the yarn's round top, lower where the leg dips under the next loop
                            double z = Math.sqrt(1 - (d / ry) * (d / ry)) * (0.7 + 0.3 * Math.sin(Math.PI * t));
                            if (z > best) {
                                best = z;
                                along = t * Math.sqrt(l2);
                                across = (dx * vy - dy * vx) / Math.sqrt(l2);
                            }
                        }
                    }
                }
                double v;
                if (best > 0) {
                    double stripes = 0.72 + 0.28 * Math.sin(2 * Math.PI * (along * Math.cos(ply) + across * Math.sin(ply)) / period);
                    double streak = 0.75 + 0.5 * (CloudTest.fbm(along / 0.5, across / 0.05, seed, 3) - 0.5);
                    v = (0.1 + 0.9 * Math.pow(best, 0.7)) * stripes * streak;
                } else {
                    v = 0.08 * (0.8 + 0.4 * CloudTest.fbm(X / 0.3, Y / 0.3, seed + 5, 2));
                }
                b[j * w + i] = (float) v;
            }
        }
        gauss(b, w, h, 1.1);
        fuzz(b, w, h, s, r, (int) (w * h * s * s * 1.3), 0.5, 2.6, 0.55, 1.4);
        return b;
    }

    /** Black felt's brightness: a mat of short fibres, mottled. */
    static float[] felt(int w, int h, double s, Random r) {
        int seed = r.nextInt(1000);
        float[] b = new float[w * h];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) b[j * w + i] = (float) (0.7 + 0.4 * (CloudTest.fbm(i * s / 1.2, j * s / 1.2, seed, 3) - 0.5));
        }
        fuzz(b, w, h, s, r, (int) (w * h * s * s * 30), 0.2, 1.0, 0.8, 1.5);
        gauss(b, w, h, 0.7);
        return b;
    }

    /** Fibres over the cloth: {@code count} curved hairs {@code lenLo} to {@code lenHi} mm long, {@code lo} to {@code hi} times as bright as what's under them; a third of them out of focus. */
    static void fuzz(float[] b, int w, int h, double s, Random r, int count, double lenLo, double lenHi, double lo, double hi) {
        for (int f = 0; f < count; f++) {
            double x = r.nextDouble() * w, y = r.nextDouble() * h, a = r.nextDouble() * 2 * Math.PI, bend = (r.nextDouble() - 0.5) * 0.6;
            double len = (lenLo + (lenHi - lenLo) * r.nextDouble()) / s;
            boolean soft = r.nextDouble() < 0.33;
            double sig = Math.max(0.45, (0.006 + 0.005 * r.nextDouble()) / s) * (soft ? 3 : 1);
            double lev = (lo + (hi - lo) * r.nextDouble()) * (soft ? 0.6 : 1) * 0.9;
            int rad = (int) Math.ceil(2.5 * sig);
            for (double t = 0; t < len; t += 0.7) {
                a += bend * 0.7 / Math.max(10, len) * 3;
                x += 0.7 * Math.cos(a);
                y += 0.7 * Math.sin(a);
                int xi = (int) x, yi = (int) y;
                for (int dy = -rad; dy <= rad; dy++) {
                    int yy = yi + dy;
                    if (yy < 0 || yy >= h) continue;
                    for (int dx = -rad; dx <= rad; dx++) {
                        int xx = xi + dx;
                        if (xx < 0 || xx >= w) continue;
                        double g = Math.exp(-((xx + 0.5 - x) * (xx + 0.5 - x) + (yy + 0.5 - y) * (yy + 0.5 - y)) / (2 * sig * sig));
                        float v = (float) (lev * g);
                        if (v > b[yy * w + xx]) b[yy * w + xx] = v;
                    }
                }
            }
        }
    }

    /** A separable Gaussian blur in place. */
    static void gauss(float[] img, int w, int h, double sigma) {
        if (sigma < 0.2) return;
        int rad = (int) Math.ceil(3 * sigma);
        double[] k = new double[2 * rad + 1];
        double sum = 0;
        for (int i = -rad; i <= rad; i++) sum += k[i + rad] = Math.exp(-i * i / (2 * sigma * sigma));
        for (int i = 0; i < k.length; i++) k[i] /= sum;
        float[] tmp = new float[img.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = 0;
                for (int i = -rad; i <= rad; i++) v += k[i + rad] * img[y * w + Math.max(0, Math.min(w - 1, x + i))];
                tmp[y * w + x] = (float) v;
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = 0;
                for (int i = -rad; i <= rad; i++) v += k[i + rad] * tmp[Math.max(0, Math.min(h - 1, y + i)) * w + x];
                img[y * w + x] = (float) v;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the ice

    /** The crystal drawn piece by piece in millimetres about its middle, into a box of the picture: its outline's distance, faces, ribs, shadows. */
    static final class Ice {
        final int x0, y0, w, h;
        final double s;
        final float[] sdf, fill, rib, dark;
        /** Placement: box px = (ox + a x + b y, oy + c x + d y) for x, y in mm. */
        double ox, oy, a, b, c, d;
        /** A ball's shading (graupel): its middle and radius (box px), the light's way; radius 0 for none. */
        double ballX, ballY, ballR, lx = -0.5, ly = -0.6;

        Ice(int x0, int y0, int w, int h, double s) {
            this.x0 = x0;
            this.y0 = y0;
            this.w = Math.max(1, w);
            this.h = Math.max(1, h);
            this.s = s;
            sdf = new float[this.w * this.h];
            fill = new float[this.w * this.h];
            rib = new float[this.w * this.h];
            dark = new float[this.w * this.h];
            Arrays.fill(sdf, 1e9f);
        }

        /** Places the pieces: middle at picture px ({@code px}, {@code py}), turned {@code rot}, squashed to {@code squash} along {@code dir} (a crystal lying tilted). */
        void place(double px, double py, double rot, double squash, double dir) {
            double ux = Math.cos(dir), uy = Math.sin(dir), k = 1 - squash;
            double s00 = 1 - k * ux * ux, s01 = -k * ux * uy, s11 = 1 - k * uy * uy;
            double cr = Math.cos(rot), sr = Math.sin(rot);
            a = (cr * s00 - sr * s01) / s;
            b = (cr * s01 - sr * s11) / s;
            c = (sr * s00 + cr * s01) / s;
            d = (sr * s01 + cr * s11) / s;
            ox = px - x0;
            oy = py - y0;
        }

        double X(double x, double y) {
            return ox + a * x + b * y;
        }

        double Y(double x, double y) {
            return oy + c * x + d * y;
        }

        void put(int k, double dist, float f) {
            if (dist < sdf[k]) sdf[k] = (float) dist;
            if (dist < 0 && f > fill[k]) fill[k] = f;
        }

        /** A rod with round ends, {@code r} mm thick each side. */
        void rod(double ax, double ay, double bx, double by, double r, float f) {
            double pax = X(ax, ay), pay = Y(ax, ay), pbx = X(bx, by), pby = Y(bx, by), rp = r / s;
            double vx = pbx - pax, vy = pby - pay, l2 = Math.max(1e-9, vx * vx + vy * vy);
            int i0 = Math.max(0, (int) Math.floor(Math.min(pax, pbx) - rp - 2)), i1 = Math.min(w - 1, (int) Math.ceil(Math.max(pax, pbx) + rp + 2));
            int j0 = Math.max(0, (int) Math.floor(Math.min(pay, pby) - rp - 2)), j1 = Math.min(h - 1, (int) Math.ceil(Math.max(pay, pby) + rp + 2));
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    double qx = i + 0.5 - pax, qy = j + 0.5 - pay, t = Math.max(0, Math.min(1, (qx * vx + qy * vy) / l2));
                    put(j * w + i, Math.hypot(qx - t * vx, qy - t * vy) - rp, f);
                }
            }
        }

        /** A convex polygon (mm). */
        void poly(double[] xs, double[] ys, float f) {
            int n = xs.length;
            double[] px = new double[n], py = new double[n];
            double area = 0;
            for (int i = 0; i < n; i++) {
                px[i] = X(xs[i], ys[i]);
                py[i] = Y(xs[i], ys[i]);
            }
            for (int i = 0; i < n; i++) area += px[i] * py[(i + 1) % n] - px[(i + 1) % n] * py[i];
            double sign = area > 0 ? 1 : -1;
            double lo = 1e9, hi = -1e9, lo2 = 1e9, hi2 = -1e9;
            for (int i = 0; i < n; i++) {
                lo = Math.min(lo, px[i]);
                hi = Math.max(hi, px[i]);
                lo2 = Math.min(lo2, py[i]);
                hi2 = Math.max(hi2, py[i]);
            }
            int i0 = Math.max(0, (int) Math.floor(lo - 2)), i1 = Math.min(w - 1, (int) Math.ceil(hi + 2));
            int j0 = Math.max(0, (int) Math.floor(lo2 - 2)), j1 = Math.min(h - 1, (int) Math.ceil(hi2 + 2));
            double[] nx = new double[n], ny = new double[n], off = new double[n];
            for (int i = 0; i < n; i++) {
                double ex = px[(i + 1) % n] - px[i], ey = py[(i + 1) % n] - py[i], l = Math.max(1e-9, Math.hypot(ex, ey));
                // the outward normal
                nx[i] = sign * ey / l;
                ny[i] = -sign * ex / l;
                off[i] = nx[i] * px[i] + ny[i] * py[i];
            }
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    double qx = i + 0.5, qy = j + 0.5, dist = -1e9;
                    for (int e = 0; e < n; e++) dist = Math.max(dist, nx[e] * qx + ny[e] * qy - off[e]);
                    put(j * w + i, dist, f);
                }
            }
        }

        /** A hexagon of corner radius {@code r} mm about ({@code x}, {@code y}), a corner at {@code rot}. */
        void hexagon(double x, double y, double r, double rot, float f) {
            double[] xs = new double[6], ys = new double[6];
            for (int k = 0; k < 6; k++) {
                xs[k] = x + r * Math.cos(rot + k * Math.PI / 3);
                ys[k] = y + r * Math.sin(rot + k * Math.PI / 3);
            }
            poly(xs, ys, f);
        }

        void triangle(double ax, double ay, double bx, double by, double cx, double cy, float f) {
            poly(new double[]{ax, bx, cx}, new double[]{ay, by, cy}, f);
        }

        /** A disk of radius {@code rp} px at box px ({@code px}, {@code py}). */
        void diskPx(double px, double py, double rp, float f) {
            int i0 = Math.max(0, (int) Math.floor(px - rp - 2)), i1 = Math.min(w - 1, (int) Math.ceil(px + rp + 2));
            int j0 = Math.max(0, (int) Math.floor(py - rp - 2)), j1 = Math.min(h - 1, (int) Math.ceil(py + rp + 2));
            for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) put(j * w + i, Math.hypot(i + 0.5 - px, j + 0.5 - py) - rp, f);
        }

        /** A bright line (a rib or a ridge) {@code widthPx} wide, {@code v} bright. */
        void line(double ax, double ay, double bx, double by, double widthPx, float v) {
            mark(rib, ax, ay, bx, by, widthPx, v);
        }

        /** A shadowed line or patch inside (a hollow's darker inside). */
        void shadow(double ax, double ay, double bx, double by, double widthPx, float v) {
            mark(dark, ax, ay, bx, by, widthPx, v);
        }

        private void mark(float[] buf, double ax, double ay, double bx, double by, double widthPx, float v) {
            double pax = X(ax, ay), pay = Y(ax, ay), pbx = X(bx, by), pby = Y(bx, by), hw = widthPx / 2;
            double vx = pbx - pax, vy = pby - pay, l2 = Math.max(1e-9, vx * vx + vy * vy);
            int i0 = Math.max(0, (int) Math.floor(Math.min(pax, pbx) - hw - 2)), i1 = Math.min(w - 1, (int) Math.ceil(Math.max(pax, pbx) + hw + 2));
            int j0 = Math.max(0, (int) Math.floor(Math.min(pay, pby) - hw - 2)), j1 = Math.min(h - 1, (int) Math.ceil(Math.max(pay, pby) + hw + 2));
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    double qx = i + 0.5 - pax, qy = j + 0.5 - pay, t = Math.max(0, Math.min(1, (qx * vx + qy * vy) / l2));
                    double cover = Math.max(0, Math.min(1, hw + 0.5 - Math.hypot(qx - t * vx, qy - t * vy)));
                    int k = j * w + i;
                    if (cover * v > buf[k]) buf[k] = (float) (cover * v);
                }
            }
        }
    }

    /** Lights the crystal and lays it over the glove: bright edges, faint clear faces (the glove through them), white rime; blurred by {@code blur} px. */
    static void composite(float[][] img, int iw, Ice ice, float[] light, double blur) {
        int n = ice.w * ice.h;
        double rimPx = Math.max(1.0, 0.02 / ice.s);
        float[] p = new float[n], a = new float[n];
        for (int j = 0; j < ice.h; j++) {
            for (int i = 0; i < ice.w; i++) {
                int k = j * ice.w + i;
                double sd = ice.sdf[k], alpha = Math.max(0, Math.min(1, 0.5 - sd));
                if (alpha <= 0 && ice.rib[k] <= 0) continue;
                double depth = Math.max(0, -sd), f = ice.fill[k];
                if (ice.ballR > 0 && f > 0.2) {
                    double ux = (i + 0.5 - ice.ballX) / ice.ballR, uy = (j + 0.5 - ice.ballY) / ice.ballR, rr = ux * ux + uy * uy;
                    double nz = Math.sqrt(Math.max(0, 1 - Math.min(1, rr)));
                    f *= 0.55 + 0.55 * Math.max(0, ux * ice.lx + uy * ice.ly + nz * 0.6);
                }
                double opaque = Math.min(1, ice.fill[k] / WHITE);
                double rim = RIM * Math.exp(-depth / rimPx) * (1 - 0.6 * opaque);
                double rad = (rim + f + ice.rib[k]) * (1 - ice.dark[k]);
                double lt = light[(ice.y0 + j) * iw + ice.x0 + i];
                p[k] = (float) (alpha * rad * lt);
                a[k] = (float) (alpha * (0.1 + 0.85 * opaque));
            }
        }
        gauss(p, ice.w, ice.h, blur);
        gauss(a, ice.w, ice.h, blur);
        for (int j = 0; j < ice.h; j++) {
            for (int i = 0; i < ice.w; i++) {
                int k = j * ice.w + i, q = (ice.y0 + j) * iw + ice.x0 + i;
                for (int c = 0; c < 3; c++) img[c][q] = (float) (img[c][q] * (1 - a[k]) + p[k] * TINT[c]);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the kinds

    /** Draws kind {@code id} about {@code size} mm across. */
    static void build(String id, Ice ice, Random r, double size) {
        if ("dendrite".equals(id)) star(ice, r, size / 2, Style.DENDRITE);
        else if ("fern".equals(id)) star(ice, r, size / 2, Style.FERN);
        else if ("stellarplate".equals(id)) star(ice, r, size / 2, Style.PLATES);
        else if ("sectored".equals(id)) sectored(ice, r, size / 2);
        else if ("plate".equals(id)) plate(ice, r, size / 2);
        else if ("triangle".equals(id)) triangle(ice, r, size / 2);
        else if ("column".equals(id)) column(ice, r, size);
        else if ("needle".equals(id)) needle(ice, r, size);
        else if ("capped".equals(id)) capped(ice, r, size);
        else if ("rosette".equals(id)) rosette(ice, r, size / 2);
        else if ("graupel".equals(id)) graupel(ice, r, size / 2);
        else if ("aggregate".equals(id)) aggregate(ice, r, size);
        else if ("twelve".equals(id)) twelve(ice, r, size / 2);
        else throw new IllegalArgumentException(id);
    }

    enum Style { DENDRITE, FERN, PLATES, SPARSE }

    /** A six-armed star of radius {@code R} mm: arms with side branches (dendrites, ferns), or broad arms with plate ends. */
    static void star(Ice ice, Random r, double R, Style st) {
        if (st == Style.PLATES) {
            double core = R * (0.2 + 0.08 * r.nextDouble());
            ice.hexagon(0, 0, core, 0, CLEAR);
            for (int k = 0; k < 6; k++) {
                double ang = Math.toRadians(60 * k + r.nextGaussian() * 1.2), len = R * (0.9 + 0.1 * r.nextDouble());
                double ux = Math.cos(ang), uy = Math.sin(ang), hw = R * (0.075 + 0.035 * r.nextDouble()), pr = R * (0.15 + 0.06 * r.nextDouble());
                double s0 = core * 0.6, s1 = len - pr * 1.5;
                ice.poly(new double[]{s0 * ux + hw * uy, s1 * ux + 1.15 * hw * uy, s1 * ux - 1.15 * hw * uy, s0 * ux - hw * uy},
                        new double[]{s0 * uy - hw * ux, s1 * uy - 1.15 * hw * ux, s1 * uy + 1.15 * hw * ux, s0 * uy + hw * ux}, CLEAR);
                ice.hexagon((len - pr) * ux, (len - pr) * uy, pr, ang, CLEAR);
                ice.line(0, 0, len * 0.97 * ux, len * 0.97 * uy, 1.2, RIB);
                for (int q = 1; q < 6; q += 2) {
                    double qa = ang + q * Math.PI / 3;
                    ice.line((len - pr) * ux, (len - pr) * uy, (len - pr) * ux + 0.85 * pr * Math.cos(qa), (len - pr) * uy + 0.85 * pr * Math.sin(qa), 1.0, RIB * 0.6f);
                }
            }
            return;
        }
        boolean fern = st == Style.FERN, sparse = st == Style.SPARSE;
        double core = R * (fern ? 0.08 : sparse ? 0.12 : 0.11);
        ice.hexagon(0, 0, core, 0, CLEAR);
        hexLine(ice, 0, 0, core * 0.6, 0, 1.0, RIB * 0.7f);
        double hw = Math.max(0.016, R * (fern ? 0.02 : 0.028));
        for (int k = 0; k < 6; k++) {
            double ang = Math.toRadians(60 * k + r.nextGaussian() * 1.5), len = R * (0.86 + 0.14 * r.nextDouble());
            double ux = Math.cos(ang), uy = Math.sin(ang);
            ice.rod(0, 0, len * ux, len * uy, hw, CLEAR);
            ice.line(core * 0.5 * ux, core * 0.5 * uy, len * 0.96 * ux, len * 0.96 * uy, 1.0, RIB);
            double spacing = R * (fern ? 0.075 : sparse ? 0.2 : 0.14);
            for (double s = core + spacing * (0.6 + 0.4 * r.nextDouble()); s < len * 0.9; s += spacing * (0.75 + 0.5 * r.nextDouble())) {
                double t = s / len;
                double env = fern ? 0.42 * Math.pow(1 - t, 0.8) : 0.5 * (1 - t) * (0.55 + 0.45 * Math.min(1, t / 0.35));
                if (sparse) env *= 0.45;
                for (int side = -1; side <= 1; side += 2) {
                    if (r.nextDouble() < (fern ? 0.06 : 0.12)) continue;
                    double bl = R * env * (0.7 + 0.3 * r.nextDouble());
                    if (bl < 1.5 * hw) continue;
                    double ba = ang + side * Math.PI / 3, bx = Math.cos(ba), by = Math.sin(ba), sx = s * ux, sy = s * uy;
                    ice.rod(sx, sy, sx + bl * bx, sy + bl * by, hw * (fern ? 0.6 : 0.75), CLEAR);
                    if (!(fern || (!sparse && bl > 0.2 * R))) continue;
                    // little branches off the side branch, parallel to the arm
                    double sp2 = R * (fern ? 0.06 : 0.08);
                    for (double q = sp2; q < bl * 0.85; q += sp2 * (0.8 + 0.4 * r.nextDouble())) {
                        if (!fern && r.nextDouble() < 0.5) continue;
                        double l2 = (bl - q) * (fern ? 0.35 : 0.4) * (0.6 + 0.4 * r.nextDouble());
                        if (l2 < 1.5 * hw) continue;
                        double qx = sx + q * bx, qy = sy + q * by;
                        ice.rod(qx, qy, qx + l2 * ux, qy + l2 * uy, hw * 0.5, CLEAR);
                    }
                }
            }
        }
    }

    /** A hexagon's outline as bright lines (a ridge inside a plate). */
    static void hexLine(Ice ice, double x, double y, double r, double rot, double widthPx, float v) {
        for (int k = 0; k < 6; k++) {
            double a0 = rot + k * Math.PI / 3, a1 = a0 + Math.PI / 3;
            ice.line(x + r * Math.cos(a0), y + r * Math.sin(a0), x + r * Math.cos(a1), y + r * Math.sin(a1), widthPx, v);
        }
    }

    /** A sectored plate: a hexagon split into six by ridges to its corners, its sides a little notched in their middles. */
    static void sectored(Ice ice, Random r, double R) {
        double notch = R * (0.05 + 0.07 * r.nextDouble());
        double[] cx = new double[6], cy = new double[6];
        for (int k = 0; k < 6; k++) {
            double rr = R * (1 + 0.03 * r.nextGaussian());
            cx[k] = rr * Math.cos(k * Math.PI / 3);
            cy[k] = rr * Math.sin(k * Math.PI / 3);
        }
        for (int k = 0; k < 6; k++) {
            int k1 = (k + 1) % 6;
            double ma = (k + 0.5) * Math.PI / 3, mr = R * Math.cos(Math.PI / 6) - notch;
            double mx = mr * Math.cos(ma), my = mr * Math.sin(ma);
            float f = k % 2 == 0 ? CLEAR : CLEAR * 1.8f;
            ice.triangle(0, 0, cx[k], cy[k], mx, my, f);
            ice.triangle(0, 0, mx, my, cx[k1], cy[k1], f);
            ice.line(0, 0, cx[k] * 0.97, cy[k] * 0.97, 1.3, RIB * 1.2f);
        }
        if (r.nextDouble() < 0.6) hexLine(ice, 0, 0, R * 0.3, 0, 1.0, RIB * 0.6f);
    }

    /** A clear hexagonal plate, its sides not quite equal, maybe a smaller hexagon drawn inside and a bubble or two. */
    static void plate(Ice ice, Random r, double R) {
        double[] xs = new double[6], ys = new double[6];
        double rot = r.nextGaussian() * 0.02;
        for (int k = 0; k < 6; k++) {
            double rr = R * (1 + 0.035 * r.nextGaussian()), a = rot + k * Math.PI / 3 + r.nextGaussian() * 0.015;
            xs[k] = rr * Math.cos(a);
            ys[k] = rr * Math.sin(a);
        }
        ice.poly(xs, ys, CLEAR);
        if (r.nextDouble() < 0.6) hexLine(ice, 0, 0, R * (0.5 + 0.2 * r.nextDouble()), rot, 1.0, RIB * 0.45f);
        for (int b = r.nextInt(3); b > 0; b--) {
            double a = r.nextDouble() * 2 * Math.PI, d = R * 0.5 * r.nextDouble(), br = R * 0.03;
            ice.line(d * Math.cos(a), d * Math.sin(a), d * Math.cos(a) + br, d * Math.sin(a), 2.0, RIB * 0.8f);
        }
    }

    /** A triangular plate: a triangle with its corners cut off, three long sides and three short. */
    static void triangle(Ice ice, Random r, double R) {
        double cut = 0.2 + 0.1 * r.nextDouble();
        double[] tx = new double[3], ty = new double[3];
        for (int k = 0; k < 3; k++) {
            tx[k] = R * 1.15 * Math.cos(Math.PI / 2 + k * 2 * Math.PI / 3);
            ty[k] = R * 1.15 * Math.sin(Math.PI / 2 + k * 2 * Math.PI / 3);
        }
        double[] xs = new double[6], ys = new double[6];
        for (int k = 0; k < 3; k++) {
            int p = (k + 2) % 3, q = (k + 1) % 3;
            xs[2 * k] = tx[k] + cut * (tx[p] - tx[k]);
            ys[2 * k] = ty[k] + cut * (ty[p] - ty[k]);
            xs[2 * k + 1] = tx[k] + cut * (tx[q] - tx[k]);
            ys[2 * k + 1] = ty[k] + cut * (ty[q] - ty[k]);
        }
        ice.poly(xs, ys, CLEAR);
        for (int k = 0; k < 3; k++) ice.line(0.45 * tx[k], 0.45 * ty[k], 0.45 * tx[(k + 1) % 3], 0.45 * ty[(k + 1) % 3], 1.0, RIB * 0.5f);
    }

    /** A column side on, {@code L} mm long: a six-sided prism's edges along it, often hollow cones in its ends. */
    static void column(Ice ice, Random r, double L) {
        double W = L / (2.0 + 1.5 * r.nextDouble());
        ice.poly(new double[]{-L / 2, L / 2, L / 2, -L / 2}, new double[]{-W / 2, -W / 2, W / 2, W / 2}, CLEAR * 1.6f);
        ice.line(-L / 2, -W / 4, L / 2, -W / 4, 1.0, RIB * 0.6f);
        ice.line(-L / 2, W / 4, L / 2, W / 4, 1.0, RIB * 0.6f);
        if (r.nextDouble() < 0.7) {
            double depth = L * (0.22 + 0.12 * r.nextDouble());
            for (int e = -1; e <= 1; e += 2) {
                double x = e * L / 2, tip = x - e * depth;
                ice.line(x, -0.32 * W, tip, 0, 1.0, RIB);
                ice.line(x, 0.32 * W, tip, 0, 1.0, RIB);
                for (double f = 0.1; f < 0.9; f += 0.2) ice.shadow(x - e * depth * f, -0.3 * W * (1 - f), x - e * depth * f, 0.3 * W * (1 - f), 2.0, 0.4f);
            }
        }
    }

    /** A needle {@code L} mm long, maybe with a shorter one stuck alongside. */
    static void needle(Ice ice, Random r, double L) {
        double hw = 0.016 + 0.012 * r.nextDouble();
        needlePiece(ice, 0, 0, L, hw);
        if (r.nextDouble() < 0.4) needlePiece(ice, (r.nextDouble() - 0.5) * 0.3 * L, 2.3 * hw, L * (0.5 + 0.3 * r.nextDouble()), hw * 0.8);
    }

    static void needlePiece(Ice ice, double x, double y, double L, double hw) {
        double e = 3 * hw;
        ice.poly(new double[]{x - L / 2, x - L / 2 + e, x + L / 2 - e, x + L / 2, x + L / 2 - e, x - L / 2 + e},
                new double[]{y, y - hw, y - hw, y, y + hw, y + hw}, CLEAR * 2.5f);
    }

    /** A capped column side on: a column with a hexagonal plate on each end, the plates seen nearly edge on, {@code size} mm across the plates. */
    static void capped(Ice ice, Random r, double size) {
        double rp = size / 2 * (0.92 + 0.08 * r.nextDouble()), lc = size * (0.45 + 0.35 * r.nextDouble()), wc = Math.min(lc / 1.6, rp * 0.5);
        double tilt = Math.toRadians(10 + 12 * r.nextDouble()), rot = r.nextDouble() * Math.PI / 3;
        ice.poly(new double[]{-lc / 2, lc / 2, lc / 2, -lc / 2}, new double[]{-wc / 2, -wc / 2, wc / 2, wc / 2}, CLEAR * 1.6f);
        ice.line(-lc / 2, 0, lc / 2, 0, 1.0, RIB * 0.5f);
        for (int e = -1; e <= 1; e += 2) {
            double[] xs = new double[6], ys = new double[6];
            for (int q = 0; q < 6; q++) {
                double a = rot + q * Math.PI / 3;
                xs[q] = e * lc / 2 + rp * Math.sin(a) * Math.sin(tilt);
                ys[q] = rp * Math.cos(a);
            }
            ice.poly(xs, ys, CLEAR * 1.5f);
            ice.line(e * lc / 2, -rp * 0.95, e * lc / 2, rp * 0.95, 1.2, RIB);
        }
    }

    /** A bullet rosette: three to six bullets (columns with a point at the middle) pointing out every way, as projected onto the picture. */
    static void rosette(Ice ice, Random r, double R) {
        int n = 3 + r.nextInt(4);
        double[][] v = new double[n][3];
        int shown;
        do {
            for (double[] u : v) {
                double z = 2 * r.nextDouble() - 1, a = r.nextDouble() * 2 * Math.PI, q = Math.sqrt(1 - z * z);
                u[0] = q * Math.cos(a);
                u[1] = q * Math.sin(a);
                u[2] = z;
            }
            // spread them out, as the bullets push apart
            for (int it = 0; it < 30; it++) {
                for (int i = 0; i < n; i++) {
                    double fx = 0, fy = 0, fz = 0;
                    for (int j = 0; j < n; j++) {
                        if (i == j) continue;
                        double dx = v[i][0] - v[j][0], dy = v[i][1] - v[j][1], dz = v[i][2] - v[j][2], d2 = dx * dx + dy * dy + dz * dz + 1e-3;
                        fx += dx / d2;
                        fy += dy / d2;
                        fz += dz / d2;
                    }
                    v[i][0] += 0.05 * fx;
                    v[i][1] += 0.05 * fy;
                    v[i][2] += 0.05 * fz;
                    double l = Math.sqrt(v[i][0] * v[i][0] + v[i][1] * v[i][1] + v[i][2] * v[i][2]);
                    for (int c = 0; c < 3; c++) v[i][c] /= l;
                }
            }
            shown = 0;
            for (double[] u : v) if (Math.hypot(u[0], u[1]) > 0.5) shown++;
        } while (shown < 3);
        double wb = R * (0.22 + 0.1 * r.nextDouble());
        for (double[] u : v) {
            double p = Math.hypot(u[0], u[1]);
            if (p < 0.25) continue;
            double ux = u[0] / p, uy = u[1] / p, len = R * p * (0.85 + 0.15 * r.nextDouble()), sh = Math.min(len * 0.35, wb * 1.2);
            double nx = -uy, ny = ux, hw = wb / 2;
            ice.poly(new double[]{0.02 * R * ux, sh * ux + hw * nx, len * ux + hw * nx, len * ux - hw * nx, sh * ux - hw * nx},
                    new double[]{0.02 * R * uy, sh * uy + hw * ny, len * uy + hw * ny, len * uy - hw * ny, sh * uy - hw * ny}, CLEAR * 1.6f);
            ice.line(sh * ux, sh * uy, len * ux, len * uy, 1.0, RIB * 0.6f);
        }
    }

    /** Graupel: a white, lumpy ball of frozen droplets, a little cone-shaped, lit from one side. */
    static void graupel(Ice ice, Random r, double R) {
        double rg = R * 0.93, cone = 0.12 * r.nextDouble(), ca = r.nextDouble() * 2 * Math.PI;
        int seed = r.nextInt(1000), nv = 72;
        double[] vx = new double[nv], vy = new double[nv];
        for (int k = 0; k < nv; k++) {
            double a = 2 * Math.PI * k / nv;
            double rr = rg * (1 + 0.14 * (CloudTest.fbm(3 * Math.cos(a) + 5, 3 * Math.sin(a) + 5, seed, 2) - 0.5) + cone * Math.cos(a - ca));
            vx[k] = rr * Math.cos(a);
            vy[k] = rr * Math.sin(a);
        }
        for (int k = 0; k < nv; k++) ice.triangle(0, 0, vx[k], vy[k], vx[(k + 1) % nv], vy[(k + 1) % nv], WHITE);
        // the droplets: bumps round the edge and speckle over the face
        int bumps = (int) (180 * R / 1.0) + 60;
        for (int b = 0; b < bumps; b++) {
            int k = r.nextInt(nv);
            double f = 0.9 + 0.12 * r.nextDouble(), br = (0.02 + 0.03 * r.nextDouble()) / ice.s;
            ice.diskPx(ice.X(vx[k] * f, vy[k] * f), ice.Y(vx[k] * f, vy[k] * f), br, WHITE);
        }
        for (int b = 0; b < bumps * 3; b++) {
            double a = r.nextDouble() * 2 * Math.PI, d = rg * Math.sqrt(r.nextDouble()) * 0.9;
            double x = d * Math.cos(a), y = d * Math.sin(a), dl = 0.015 + 0.02 * r.nextDouble();
            if (r.nextBoolean()) ice.line(x, y, x + dl * 0.3, y, 2.5, 0.12f);
            else ice.shadow(x, y, x + dl * 0.3, y, 2.5, 0.3f);
        }
        ice.ballX = ice.X(0, 0);
        ice.ballY = ice.Y(0, 0);
        ice.ballR = rg / ice.s;
        double la = r.nextDouble() * 2 * Math.PI;
        ice.lx = 0.6 * Math.cos(la);
        ice.ly = 0.6 * Math.sin(la);
    }

    /** A clump of three to five crystals stuck together, each lying at its own tilt, about {@code size} mm across. */
    static void aggregate(Ice ice, Random r, double size) {
        int n = 3 + r.nextInt(3);
        double[] px = new double[n], py = new double[n], rr = new double[n];
        double cx0 = ice.ox + ice.x0, cy0 = ice.oy + ice.y0;
        for (int i = 0; i < n; i++) {
            rr[i] = size * (0.16 + 0.08 * r.nextDouble());
            if (i == 0) continue;
            int j = r.nextInt(i);
            double a = r.nextDouble() * 2 * Math.PI, d = (0.5 + 0.3 * r.nextDouble()) * (rr[i] + rr[j]);
            px[i] = px[j] + d * Math.cos(a);
            py[i] = py[j] + d * Math.sin(a);
        }
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            mx += px[i] / n;
            my += py[i] / n;
        }
        for (int i = 0; i < n; i++) {
            ice.place(cx0 + (px[i] - mx) / ice.s, cy0 + (py[i] - my) / ice.s, r.nextDouble() * 2 * Math.PI, 0.5 + 0.5 * r.nextDouble(), r.nextDouble() * Math.PI);
            double u = r.nextDouble();
            if (u < 0.55) star(ice, r, rr[i], Style.DENDRITE);
            else if (u < 0.85) star(ice, r, rr[i], Style.PLATES);
            else if (u < 0.93) plate(ice, r, rr[i] * 0.6);
            else needle(ice, r, rr[i] * 1.6);
        }
        ice.place(cx0, cy0, 0, 1, 0);
    }

    /** The twelve-armed twin: two six-armed stars on one middle, one turned 30° to the other, a little smaller. */
    static void twelve(Ice ice, Random r, double R) {
        double cx0 = ice.ox + ice.x0, cy0 = ice.oy + ice.y0, base = Math.atan2(ice.c, ice.a);
        star(ice, r, R, Style.SPARSE);
        ice.place(cx0, cy0, base + Math.toRadians(30 + r.nextGaussian() * 1.5), 1, 0);
        star(ice, r, R * (0.8 + 0.12 * r.nextDouble()), Style.SPARSE);
        ice.place(cx0, cy0, base, 1, 0);
    }

    /** Rime: frozen droplets along the crystal's edges and over its faces ({@code amount} 0 to 1). */
    static void rime(Ice ice, Random r, double amount) {
        int n = ice.w * ice.h, edge = 0;
        for (int k = 0; k < n; k++) if (Math.abs(ice.sdf[k]) < 0.8) edge++;
        int count = (int) (amount * edge / 3);
        int[] picks = new int[Math.max(1, edge)];
        int m = 0;
        for (int k = 0; k < n && m < picks.length; k++) if (Math.abs(ice.sdf[k]) < 0.8) picks[m++] = k;
        float[] before = ice.sdf.clone();
        for (int i = 0; i < count && m > 0; i++) {
            int k = picks[r.nextInt(m)];
            double br = (0.012 + 0.018 * r.nextDouble()) / ice.s;
            ice.diskPx(k % ice.w + 0.5 + r.nextGaussian() * 0.6, k / ice.w + 0.5 + r.nextGaussian() * 0.6, br, WHITE * (float) (0.4 + 0.4 * amount));
        }
        for (int k = 0; k < n; k++) {
            if (before[k] < -1 && r.nextDouble() < 0.12 * amount) {
                ice.rib[k] = Math.max(ice.rib[k], 0.15f);
                ice.fill[k] = Math.max(ice.fill[k], WHITE * (float) (0.25 + 0.35 * amount));
            }
        }
    }
}
