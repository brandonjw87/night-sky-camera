package com.brandon.nightsky.processing;

import java.nio.ShortBuffer;

/**
 * The Sun lock (3.7): by day the compass is put right by the Sun, as the stars put it right by night ({@link StarLock}).
 * In a daytime photo's exposure the Sun is the one place burnt white with a round glare round it, so its middle is
 * where the camera saw it; against where the Sun truly is now, that says how far off the compass was.
 * <p>
 * Only the compass's turn about the vertical is taken from it: the tilt comes from gravity, which is good to a fraction
 * of a degree, and one point can't say how the picture is turned about it. A white cloud or a wall burnt white is told
 * from the Sun by being lumpy, too big, or nowhere near where the compass puts the Sun.
 */
public final class SunLock {
    private SunLock() {}

    /** A green sample this near the white level is burnt white (share of the range). */
    public static final double WHITE = 0.97;
    /** The Sun as seen may be this far from where the compass says (degrees): no compass is worse, a cloud often is. */
    public static final double MAX_OFF_DEG = 25;
    /** The tilt the Sun may say the sensors had (degrees): gravity is never this far wrong, so more is something else. */
    public static final double MAX_TILT_DEG = 4;
    /** Too near the zenith, the Sun can't tell which way the compass is off. */
    public static final double MAX_ALT_DEG = 82;
    /** The glare's radius, at most, as a share of the frame's short side. */
    public static final double MAX_RADIUS = 0.12;
    /** The grid the burnt-white samples are first gathered on (RAW px). */
    static final int CELL = 32;

    /** Burnt-white places tried, densest first: the Sun is usually the first, a white cloud or roof may come before it. */
    static final int TRIES = 4;
    /** A frame more than this share burnt white is too overexposed (or too cloudy) to say. */
    static final double MAX_WHITE_SHARE = 0.25;

    /**
     * The Sun in a RAW frame ({@code rowStride} in samples): {x, y, radius} in RAW pixels (the middle of the burnt-white
     * glare and its size), or null if nothing in it looks like the Sun. Every second green sample across and down is read;
     * the densest burnt-white places are tried in turn, and of those that are round and whole, the biggest glare is the Sun.
     */
    public static double[] find(ShortBuffer raw, int rowStride, int w, int h, SensorSpec spec) {
        int gp = MoonFinder.greenPlane(spec), gx = gp & 1, gy = gp >> 1;
        float black = spec.black[gp];
        float t = (float) (black + WHITE * (spec.white - black));
        int cw = (w + CELL - 1) / CELL, ch = (h + CELL - 1) / CELL;
        int[] cells = new int[cw * ch];
        int n = 0, all = 0;
        for (int y = gy; y < h; y += 4) {
            int row = y * rowStride;
            for (int x = gx; x < w; x += 4) {
                all++;
                if ((raw.get(row + x) & 0xffff) >= t) {
                    cells[(y / CELL) * cw + x / CELL]++;
                    n++;
                }
            }
        }
        if (n < 3 || n > MAX_WHITE_SHARE * all) return null;
        double[] best = null;
        for (int k = 0; k < TRIES; k++) {
            // the densest place left (a cell and its neighbours) is where to start
            int most = 0, bi = 0, bj = 0;
            for (int j = 0; j < ch; j++) {
                for (int i = 0; i < cw; i++) {
                    int s = 0;
                    for (int dj = -1; dj <= 1; dj++) {
                        for (int di = -1; di <= 1; di++) {
                            int ii = i + di, jj = j + dj;
                            if (ii >= 0 && jj >= 0 && ii < cw && jj < ch) s += cells[jj * cw + ii];
                        }
                    }
                    if (s > most) {
                        most = s;
                        bi = i;
                        bj = j;
                    }
                }
            }
            if (most < 3) break;
            double[] got = grow(raw, rowStride, w, h, gx, gy, t, (bi + 0.5) * CELL, (bj + 0.5) * CELL);
            // that place done with: its cells cleared, out to where its glare reached
            double cx = got[0], cy = got[1], reach = got[3];
            int i0 = Math.max(0, (int) ((cx - reach) / CELL) - 1), i1 = Math.min(cw - 1, (int) ((cx + reach) / CELL) + 1);
            int j0 = Math.max(0, (int) ((cy - reach) / CELL) - 1), j1 = Math.min(ch - 1, (int) ((cy + reach) / CELL) + 1);
            for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) cells[j * cw + i] = 0;
            for (int dj = -1; dj <= 1; dj++) {
                for (int di = -1; di <= 1; di++) {
                    int ii = bi + di, jj = bj + dj;
                    if (ii >= 0 && jj >= 0 && ii < cw && jj < ch) cells[jj * cw + ii] = 0;
                }
            }
            if (got[4] > 0 && (best == null || got[2] > best[2])) best = new double[]{got[0], got[1], got[2]};
        }
        return best;
    }

    /**
     * The burnt-white place round (mx, my): its middle (the samples' centre, the circle widened to take in all the glare
     * and centred on it again), {x, y, radius, reach, 1 if it's round, filled and whole in the frame else 0}.
     */
    static double[] grow(ShortBuffer raw, int rowStride, int w, int h, int gx, int gy, float t, double mx, double my) {
        double reach = 3 * CELL;
        int m = 0;
        double sxx = 0, syy = 0, sxy = 0;
        for (int it = 0; it < 8; it++) {
            double sx = 0, sy = 0;
            m = 0;
            sxx = 0;
            syy = 0;
            sxy = 0;
            int x0 = Math.max(0, (int) (mx - reach)), x1 = Math.min(w - 1, (int) (mx + reach));
            int y0 = Math.max(0, (int) (my - reach)), y1 = Math.min(h - 1, (int) (my + reach));
            double r2 = reach * reach;
            for (int y = (y0 & ~3) + gy; y <= y1; y += 4) {
                int row = y * rowStride;
                double dy = y - my;
                for (int x = (x0 & ~3) + gx; x <= x1; x += 4) {
                    double dx = x - mx;
                    if (dx * dx + dy * dy > r2) continue;
                    if ((raw.get(row + x) & 0xffff) >= t) {
                        sx += x;
                        sy += y;
                        sxx += dx * dx;
                        syy += dy * dy;
                        sxy += dx * dy;
                        m++;
                    }
                }
            }
            if (m < 3) return new double[]{mx, my, 0, reach, 0};
            mx = sx / m;
            my = sy / m;
            // the glare as a filled disk: its radius from its area (each sample stands for 4 x 4 pixels)
            double rad = Math.sqrt(m * 16.0 / Math.PI);
            double want = Math.max(2 * CELL, 1.6 * rad + CELL);
            if (Math.abs(want - reach) < 2) break;
            reach = want;
        }
        double rad = Math.sqrt(m * 16.0 / Math.PI);
        boolean ok = rad <= MAX_RADIUS * Math.min(w, h);
        // round and filled: its spread as a disk's would be, and not drawn out one way (moments about the last middle)
        double vxx = sxx / m, vyy = syy / m, vxy = sxy / m;
        double tr = vxx + vyy, det = vxx * vyy - vxy * vxy;
        double disc = Math.sqrt(Math.max(0, tr * tr / 4 - det));
        double l1 = tr / 2 + disc, l2 = Math.max(1e-9, tr / 2 - disc);
        double rms = Math.sqrt(tr);
        ok &= rms <= 1.25 * rad / Math.sqrt(2) + 6;
        ok &= l1 / l2 <= 2.5;
        // the whole glare in the frame: one cut by the edge has its middle pulled in
        ok &= mx - rad >= 2 && my - rad >= 2 && mx + rad <= w - 3 && my + rad <= h - 3;
        return new double[]{mx, my, rad, Math.max(reach, rad), ok ? 1 : 0};
    }

    /**
     * The lock from the Sun seen at {@code seenEnu} (where the sensors put the camera's bearing to it) and the Sun truly
     * at {@code sunEnu}: a turn about the vertical only. Null if they're too far apart, the tilts disagree, or the Sun is
     * too low or too high to say.
     */
    public static StarLock.Fix fix(double[] seenEnu, double[] sunEnu, long utcMs) {
        if (seenEnu == null || sunEnu == null) return null;
        double sunAlt = Astro.altitude(sunEnu) / Astro.DEG, seenAlt = Astro.altitude(seenEnu) / Astro.DEG;
        if (sunAlt < -1 || sunAlt > MAX_ALT_DEG) return null;
        double off = Astro.sep(seenEnu, sunEnu) / Astro.DEG;
        if (off > MAX_OFF_DEG || Math.abs(seenAlt - sunAlt) > MAX_TILT_DEG) return null;
        double heading = MoonGeo.norm180((Astro.azimuth(sunEnu) - Astro.azimuth(seenEnu)) / Astro.DEG);
        StarLock.Fix f = new StarLock.Fix();
        f.C = turn(heading);
        f.headingDeg = heading;
        f.offDeg = off;
        f.tiltDeg = Math.abs(seenAlt - sunAlt);
        f.stars = 0;
        f.rmsPx = 0;
        f.utcMs = utcMs;
        f.sun = true;
        return f;
    }

    /** The correction that adds {@code headingDeg} to every azimuth (clockwise from above, as a compass turns). */
    public static double[] turn(double headingDeg) {
        double a = -headingDeg * Astro.DEG, c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
    }
}
