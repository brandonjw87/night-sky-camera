package com.brandon.nightsky.processing;

import java.util.Arrays;

/**
 * Finding a plane in the 5x camera's picture (3.8, the Plane Spotter). Through the 5x an airliner 15 km away is a
 * speck about 0.15° long: a few pixels of the analysis frame, brighter than the blue sky where the Sun lights its
 * white paint, darker where its belly is in shadow, a light or two at night. So the sky's own slow changes (the
 * lens's vignetting, the glow toward the Sun, a sky darker overhead) are taken out first, each pixel against the
 * median of the sky round it (in {@link #BLOCK}-pixel blocks, blended smoothly), and what stands out clearly from
 * what's left, in any colour, either way, is gathered into connected specks. Of those, too big is cloud (an edge or
 * a puff), so is a speck with more of the same just round it (a piece of a cloud's edge: a plane has clear sky all
 * round it), long and thin is a contrail (and the plane is at its head, the end it's flying toward), and of the
 * compact ones the plane is the strongest, nearer where the flight's own reported position says it should be
 * counting for more (the compass can be several degrees out, so it's a preference, not a fence), and nearer the
 * size its distance and length say.
 */
public final class PlaneFinder {
    private PlaneFinder() {}

    /** The sky's blocks (px). */
    static final int BLOCK = 24;
    /** A speck stands out by this many times the sky's own noise, and at least this much (0-255 levels). */
    static final double SIGMA = 5, MIN_LEVEL = 7;
    /** Too many pixels for a plane (when its size isn't known), and the fewest. */
    static final int MAX_AREA = 2500, MIN_AREA = 2;
    /** Long and thin: a contrail (length over width, and long enough). */
    static final double TRAIL_RATIO = 4.5, TRAIL_LEN = 24;
    /**
     * The sky just round a plane is quiet: at most this share of it stands out by more than {@link #RING_LEVEL} times
     * the noise. (A share, not the ring's mean: its own contrail or its other light crossing the ring is a thin line or
     * a dot, where the rest of a cloud fills much of it.)
     */
    static final double RING_BUSY = 0.2, RING_LEVEL = 2.5;

    /** What was found. */
    public static final class Result {
        /** The plane: found, where (px), how many pixels, darker than the sky or brighter, and how strongly it stands out. */
        public boolean ok;
        public double x = Double.NaN, y = Double.NaN;
        public int area;
        public boolean dark;
        public double strength;
        /** Its size (px): along its longest way and across. */
        public double lengthPx, widthPx;
        /** A contrail in the picture: its length (px), and whether the plane was found at its head rather than on its own. */
        public boolean trail, atTrailHead;
        public double trailLengthPx;
        /** The sky's noise (0-255 levels), the specks looked at, and those left out as pieces of cloud. */
        public double noise;
        public int specks, cloudy;
    }

    /** {@link #find(int[], int, int, double, double, double, double, double, double)} with the plane's size unknown. */
    public static Result find(int[] argb, int w, int h, double ex, double ey, double reachPx, double mx, double my) {
        return find(argb, w, h, ex, ey, reachPx, mx, my, Double.NaN);
    }

    /**
     * The plane in {@code argb} ({@code w} x {@code h}): looked for within {@code reachPx} of where it should be
     * ({@code ex, ey}; NaN for anywhere), {@code mx, my} the way it's flying on the picture (a unit vector, or 0, 0 if
     * unknown), for the head of a contrail; {@code expectPx} how long it should look (px; NaN unknown).
     */
    public static Result find(int[] argb, int w, int h, double ex, double ey, double reachPx, double mx, double my, double expectPx) {
        Result o = new Result();
        if (argb == null || w < BLOCK * 2 || h < BLOCK * 2) return o;
        boolean anywhere = Double.isNaN(ex) || Double.isNaN(ey) || !(reachPx > 0);
        int x0 = 0, y0 = 0, x1 = w, y1 = h;
        if (!anywhere) {
            x0 = Math.max(0, (int) Math.floor(ex - reachPx));
            y0 = Math.max(0, (int) Math.floor(ey - reachPx));
            x1 = Math.min(w, (int) Math.ceil(ex + reachPx) + 1);
            y1 = Math.min(h, (int) Math.ceil(ey + reachPx) + 1);
            if (x1 - x0 < 8 || y1 - y0 < 8) return o;
        }
        boolean sized = expectPx > 0;
        int maxArea = sized ? (int) Math.min(MAX_AREA, 6 * (expectPx + 3) * (expectPx + 3)) : MAX_AREA;
        double maxLen = sized ? 2.5 * expectPx + 8 : Double.MAX_VALUE;
        // the sky: each block's median in each colour
        int bw = (w + BLOCK - 1) / BLOCK, bh = (h + BLOCK - 1) / BLOCK;
        float[][] med = new float[3][bw * bh];
        int[] tmp = new int[BLOCK * BLOCK / 4 + 4];
        for (int bj = 0; bj < bh; bj++) {
            for (int bi = 0; bi < bw; bi++) {
                for (int ch = 0; ch < 3; ch++) {
                    int n = 0, shift = 16 - 8 * ch;
                    for (int y = bj * BLOCK; y < Math.min(h, bj * BLOCK + BLOCK); y += 2) {
                        for (int x = bi * BLOCK; x < Math.min(w, bi * BLOCK + BLOCK); x += 2) tmp[n++] = (argb[y * w + x] >> shift) & 255;
                    }
                    Arrays.sort(tmp, 0, n);
                    med[ch][bj * bw + bi] = n > 0 ? tmp[n / 2] : 0;
                }
            }
        }
        // each pixel's distance from its sky (the blocks' medians blended between their middles), and which way
        int sw = x1 - x0, sh = y1 - y0;
        float[] dist = new float[sw * sh];
        byte[] sign = new byte[sw * sh];
        for (int y = y0; y < y1; y++) {
            double fy = (y + 0.5) / BLOCK - 0.5;
            int j0 = (int) Math.floor(fy);
            double ty = fy - j0;
            int ja = Math.max(0, Math.min(bh - 1, j0)), jb = Math.max(0, Math.min(bh - 1, j0 + 1));
            for (int x = x0; x < x1; x++) {
                double fx = (x + 0.5) / BLOCK - 0.5;
                int i0 = (int) Math.floor(fx);
                double tx = fx - i0;
                int ia = Math.max(0, Math.min(bw - 1, i0)), ib = Math.max(0, Math.min(bw - 1, i0 + 1));
                int c = argb[y * w + x];
                double d2 = 0, dl = 0;
                for (int ch = 0; ch < 3; ch++) {
                    float[] m = med[ch];
                    double sky = (1 - ty) * ((1 - tx) * m[ja * bw + ia] + tx * m[ja * bw + ib]) + ty * ((1 - tx) * m[jb * bw + ia] + tx * m[jb * bw + ib]);
                    double d = ((c >> (16 - 8 * ch)) & 255) - sky;
                    d2 += d * d;
                    dl += d * (ch == 1 ? 0.6 : 0.2);
                }
                int k = (y - y0) * sw + (x - x0);
                dist[k] = (float) Math.sqrt(d2);
                sign[k] = (byte) (dl < 0 ? -1 : 1);
            }
        }
        // the sky's noise: the median distance of a sample (most pixels are sky), as a spread
        float[] sm = new float[Math.min(dist.length, 4096)];
        int step = Math.max(1, dist.length / sm.length), m = 0;
        for (int k = 0; k < dist.length && m < sm.length; k += step) sm[m++] = dist[k];
        Arrays.sort(sm, 0, m);
        double noise = m > 0 ? Math.max(0.5, sm[m / 2] * 1.2) : 1;
        o.noise = noise;
        double thr = Math.max(MIN_LEVEL, SIGMA * noise);
        // the specks: pixels over the threshold, gathered (8 neighbours)
        int[] label = new int[sw * sh];
        int[] stack = new int[sw * sh];
        int[] pix = new int[sw * sh];
        double best = 0, trailBest = 0;
        int nextLabel = 0;
        for (int start = 0; start < dist.length; start++) {
            if (dist[start] < thr || label[start] != 0) continue;
            nextLabel++;
            int sp = 0, area = 0;
            stack[sp++] = start;
            label[start] = nextLabel;
            double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0, flux = 0, signed = 0, peak = 0;
            boolean edge = false;
            while (sp > 0) {
                int k = stack[--sp];
                pix[area++] = k;
                int px = k % sw, py = k / sw;
                double v = dist[k];
                flux += v;
                signed += v * sign[k];
                peak = Math.max(peak, v);
                sx += v * px;
                sy += v * py;
                sxx += v * px * px;
                syy += v * py * py;
                sxy += v * px * py;
                edge |= x0 + px == 0 || y0 + py == 0 || x0 + px == w - 1 || y0 + py == h - 1;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = py + dy;
                    if (ny < 0 || ny >= sh) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = px + dx;
                        if ((dx == 0 && dy == 0) || nx < 0 || nx >= sw) continue;
                        int q = ny * sw + nx;
                        if (label[q] != 0 || dist[q] < thr) continue;
                        label[q] = nextLabel;
                        stack[sp++] = q;
                    }
                }
            }
            o.specks++;
            if (area < MIN_AREA && peak < 2 * thr) continue;
            if (area > MAX_AREA) continue;
            double cx = sx / flux, cy = sy / flux;
            double vxx = Math.max(0, sxx / flux - cx * cx), vyy = Math.max(0, syy / flux - cy * cy), vxy = sxy / flux - cx * cy;
            double tr = vxx + vyy, det = vxx * vyy - vxy * vxy, disc = Math.sqrt(Math.max(0, tr * tr / 4 - det));
            double l1 = tr / 2 + disc, l2 = Math.max(0, tr / 2 - disc);
            double len = 4 * Math.sqrt(l1) + 1, wid = 4 * Math.sqrt(l2) + 1;
            // the major axis
            double ax = vxy, ay = l1 - vxx;
            if (Math.abs(ax) + Math.abs(ay) < 1e-9) {
                ax = vxx >= vyy ? 1 : 0;
                ay = vxx >= vyy ? 0 : 1;
            }
            double an = Math.hypot(ax, ay);
            ax /= an;
            ay /= an;
            double gx = x0 + cx, gy = y0 + cy;
            if (len / wid >= TRAIL_RATIO && len >= TRAIL_LEN) {
                if (len > trailBest) {
                    trailBest = len;
                    o.trail = true;
                    o.trailLengthPx = len;
                }
                // a contrail joined to its plane: the plane is its head, the end it flies toward
                if (best <= 0 && !(mx == 0 && my == 0)) {
                    if (ax * mx + ay * my < 0) {
                        ax = -ax;
                        ay = -ay;
                    }
                    double far = -Double.MAX_VALUE;
                    for (int i = 0; i < area; i++) far = Math.max(far, (pix[i] % sw - cx) * ax + (pix[i] / sw - cy) * ay);
                    double hx = 0, hy = 0;
                    int hn = 0;
                    for (int i = 0; i < area; i++) {
                        double u = (pix[i] % sw - cx) * ax + (pix[i] / sw - cy) * ay;
                        if (u < far - 3) continue;
                        hx += pix[i] % sw;
                        hy += pix[i] / sw;
                        hn++;
                    }
                    hx = x0 + hx / hn;
                    hy = y0 + hy / hn;
                    double near = anywhere ? 1 : 1 / (1 + Math.pow(Math.hypot(hx - ex, hy - ey) / reachPx, 2));
                    double score = 0.5 * flux / Math.max(1, len) * near;
                    if (!o.ok || o.atTrailHead && score > o.strength) {
                        o.ok = true;
                        o.atTrailHead = true;
                        o.x = hx;
                        o.y = hy;
                        o.area = area;
                        o.dark = signed < 0;
                        o.strength = score;
                        o.lengthPx = len;
                        o.widthPx = wid;
                    }
                }
                continue;
            }
            // too big for the plane its distance says, or half off the picture's edge
            if (area > maxArea || len > maxLen || (edge && area > 50)) {
                o.cloudy++;
                continue;
            }
            // a plane has clear sky round it; a piece of a cloud's edge has more of the cloud
            if (!quietRound(dist, sw, sh, cx, cy, len, noise)) {
                o.cloudy++;
                continue;
            }
            double near = anywhere ? 1 : 1 / (1 + Math.pow(Math.hypot(gx - ex, gy - ey) / reachPx, 2));
            double fit = sized ? 1 / (1 + Math.pow(Math.log(Math.max(1, len) / Math.max(1, expectPx)), 2)) : 1;
            double score = flux / noise * near * fit;
            if (score > best) {
                best = score;
                o.ok = true;
                o.atTrailHead = false;
                o.x = gx;
                o.y = gy;
                o.area = area;
                o.dark = signed < 0;
                o.strength = score;
                o.lengthPx = len;
                o.widthPx = wid;
            }
        }
        return o;
    }

    /** The ring just round a speck (from its size out a few pixels more) is quiet: little of it stands out from the sky. */
    static boolean quietRound(float[] dist, int sw, int sh, double cx, double cy, double len, double noise) {
        double r0 = len / 2 + 3, r1 = r0 + 6, lit = RING_LEVEL * noise;
        int n = 0, busy = 0;
        for (int y = (int) Math.floor(cy - r1); y <= cy + r1; y++) {
            if (y < 0 || y >= sh) continue;
            for (int x = (int) Math.floor(cx - r1); x <= cx + r1; x++) {
                if (x < 0 || x >= sw) continue;
                double d = Math.hypot(x - cx, y - cy);
                if (d < r0 || d > r1) continue;
                n++;
                if (dist[y * sw + x] > lit) busy++;
            }
        }
        return n < 8 || busy <= RING_BUSY * n;
    }

    /**
     * How big the plane should look (px across its length) at {@code distM} for a plane {@code lengthM} long on a
     * picture with {@code pxPerDeg}.
     */
    public static double expectedPx(double lengthM, double distM, double pxPerDeg) {
        if (!(distM > 0) || !(lengthM > 0)) return Double.NaN;
        return Math.toDegrees(lengthM / distM) * pxPerDeg;
    }
}
