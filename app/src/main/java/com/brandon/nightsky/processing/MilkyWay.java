package com.brandon.nightsky.processing;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The Milky Way's band (3.12): d3-celestial's outline of it (from Jose R. Vieira's Milky Way Outline Catalog; in
 * {@code assets/milkyway.bin}, made by {@code tools/make_milkyway.py}). Five levels of brightness, each a set of rings on
 * the sky. The window fills every level faintly, so where they pile up the band looks brighter. A ring has no inside of
 * its own: a direction is inside a level when the great circle to it from the nearer galactic pole crosses the level's
 * rings an odd number of times (both poles are outside every level).
 */
public final class MilkyWay {
    public static final int LEVELS = 5;

    /** Each level's points (x, y, z: J2000 unit vectors), and where each of its rings ends (counted in points). */
    final double[][] pts;
    final int[][] ends;
    final int longest;

    private MilkyWay(double[][] pts, int[][] ends) {
        this.pts = pts;
        this.ends = ends;
        int m = 0;
        for (int[] e : ends) {
            int s = 0;
            for (int k : e) {
                m = Math.max(m, k - s);
                s = k;
            }
        }
        longest = m;
    }

    private static volatile MilkyWay band;

    /** The band, once {@link #load} has read it (null before). */
    public static MilkyWay get() {
        return band;
    }

    /** Reads the band (once; later calls give the same one). */
    public static synchronized MilkyWay load(InputStream in) throws IOException {
        if (band == null) band = read(in);
        return band;
    }

    /** Reads a band file: "NSMW", version 1, the number of levels, then each level's rings of points (big-endian). */
    public static MilkyWay read(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(new BufferedInputStream(in));
        byte[] magic = new byte[4];
        d.readFully(magic);
        if (magic[0] != 'N' || magic[1] != 'S' || magic[2] != 'M' || magic[3] != 'W') throw new IOException("not a Milky Way file");
        if (d.readInt() != 1) throw new IOException("a Milky Way file of another version");
        if (d.readInt() != LEVELS) throw new IOException("a Milky Way file with another number of levels");
        double[][] pts = new double[LEVELS][];
        int[][] ends = new int[LEVELS][];
        for (int l = 0; l < LEVELS; l++) {
            int rings = d.readInt();
            if (rings < 0 || rings > 100000) throw new IOException("a broken Milky Way file");
            ends[l] = new int[rings];
            double[] p = new double[3 * 1024];
            int n = 0;
            for (int r = 0; r < rings; r++) {
                int k = d.readInt();
                if (k < 3 || k > 1000000) throw new IOException("a broken Milky Way file");
                for (int i = 0; i < k; i++) {
                    if (3 * n + 3 > p.length) p = java.util.Arrays.copyOf(p, 2 * p.length);
                    p[3 * n] = d.readFloat();
                    p[3 * n + 1] = d.readFloat();
                    p[3 * n + 2] = d.readFloat();
                    n++;
                }
                ends[l][r] = n;
            }
            pts[l] = java.util.Arrays.copyOf(p, 3 * n);
        }
        return new MilkyWay(pts, ends);
    }

    /** How many rings and points a level has. */
    public int rings(int level) {
        return ends[level].length;
    }

    public int points(int level) {
        return pts[level].length / 3;
    }

    /** A copy of a level's points (x, y, z each) and of where its rings end, for the tests. */
    public double[] xyz(int level) {
        return pts[level].clone();
    }

    public int[] ringEnds(int level) {
        return ends[level].clone();
    }

    /** The north galactic pole (J2000). */
    static final double[] NGP = DeepSky.galactic(0, 90);

    /** Whether a J2000 direction is inside a level (see the class's note). */
    public boolean inside(int level, double x, double y, double z) {
        double s = x * NGP[0] + y * NGP[1] + z * NGP[2];
        double px = s >= 0 ? NGP[0] : -NGP[0], py = s >= 0 ? NGP[1] : -NGP[1], pz = s >= 0 ? NGP[2] : -NGP[2];
        // the great circle through the pole and the direction, and the two half-spaces whose meeting is the arc between them
        double nx = py * z - pz * y, ny = pz * x - px * z, nz = px * y - py * x;
        double ux = ny * pz - nz * py, uy = nz * px - nx * pz, uz = nx * py - ny * px;
        double vx = y * nz - z * ny, vy = z * nx - x * nz, vz = x * ny - y * nx;
        double[] p = pts[level];
        int[] e = ends[level];
        int count = 0, start = 0;
        for (int end : e) {
            for (int k = start; k < end; k++) {
                int j = k + 1 < end ? k + 1 : start;
                double ax = p[3 * k], ay = p[3 * k + 1], az = p[3 * k + 2], bx = p[3 * j], by = p[3 * j + 1], bz = p[3 * j + 2];
                double sa = ax * nx + ay * ny + az * nz, sb = bx * nx + by * ny + bz * nz;
                if ((sa > 0) == (sb > 0)) continue;
                // where the edge crosses the great circle, and whether that's on the arc from the pole to the direction
                double fa = Math.abs(sb), fb = Math.abs(sa);
                double cx = fa * ax + fb * bx, cy = fa * ay + fb * by, cz = fa * az + fb * bz;
                if (cx * ux + cy * uy + cz * uz >= 0 && cx * vx + cy * vy + cz * vz >= 0) count++;
            }
            start = end;
        }
        return (count & 1) == 1;
    }

    /** How many of the levels a J2000 direction is inside (0: off the band; 5: its brightest part). */
    public int depth(double x, double y, double z) {
        int n = 0;
        for (int l = 0; l < LEVELS; l++) if (inside(l, x, y, z)) n++;
        return n;
    }

    /** The band can't be seen in a bright sky: the Sun less than 12° down, or the Moon up and more than half lit. */
    public static boolean hidden(double sunAltDeg, double moonAltDeg, double moonLit) {
        return sunAltDeg > -12 || (moonAltDeg > 0 && moonLit > 0.5);
    }

    /** {@link #hidden} at a moment (Unix ms) and place (degrees). */
    public static boolean hiddenAt(long utcMs, double latDeg, double lonDeg) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        double sun = Astro.altitude(Astro.sunEnu(utcMs, lat, lon)) / Astro.DEG;
        if (sun > -12) return true;
        double moon = Astro.altitude(Astro.moonEnu(utcMs, lat, lon)) / Astro.DEG;
        return hidden(sun, moon, moon > 0 ? Astro.moonIllumination(Astro.jdTt(Astro.jdUtc(utcMs))) : 0);
    }

    // ------------------------------------------------------------------------------------------------
    // On the screen

    /** One level's outline on a screen, in buffers kept from one frame to the next (nothing made while drawing). */
    public static final class Outline {
        /** The rings' points on the screen (x, y pairs), and where each ring ends (counted in points): fill them even-odd. */
        public float[] xy = new float[4096];
        public int[] ends = new int[64];
        public int rings, n;
        double[] vx = new double[256], vy = new double[256], vz = new double[256];
        private double minX, minY, maxX, maxY;

        void add(double x, double y) {
            if (2 * n + 2 > xy.length) xy = java.util.Arrays.copyOf(xy, 2 * xy.length);
            xy[2 * n] = (float) x;
            xy[2 * n + 1] = (float) y;
            n++;
        }

        /** A point of the band's own edge (not of a way round off the screen), which counts for whether the ring shows. */
        void edge(double x, double y) {
            add(x, y);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }

        void endRing() {
            if (rings == ends.length) ends = java.util.Arrays.copyOf(ends, 2 * ends.length);
            ends[rings++] = n;
        }
    }

    /**
     * One level's outline on a screen {@code w} by {@code h} pixels, its focal length {@code f} and middle ({@code cx},
     * {@code cy}), with {@code m} J2000 into the screen camera's axes; false if none of it shows. The parts of a ring
     * behind the phone are cut off where the ring goes round the back, and the cut ends joined by a way round far off
     * the screen. A great circle is a straight line on the screen, so each edge is exact. Joined that way, the even-odd
     * fill is right everywhere on the screen or wrong everywhere: the true inside at one point of the screen says which,
     * and a frame round the screen turns it over when it's wrong.
     */
    public boolean outline(int level, double[] m, double f, double cx, double cy, int w, int h, Outline o) {
        o.rings = 0;
        o.n = 0;
        double circ = Math.hypot(Math.max(cx, w - cx), Math.max(cy, h - cy));
        // cut where the ring's points are far enough round that every cut end lands well off the screen
        double q = 1.5 * circ / f;
        double zMin = Math.min(0.2, 0.9 / Math.sqrt(1 + q * q));
        if (o.vx.length < longest) {
            o.vx = new double[longest];
            o.vy = new double[longest];
            o.vz = new double[longest];
        }
        double[] p = pts[level], vx = o.vx, vy = o.vy, vz = o.vz;
        int start = 0;
        for (int end : ends[level]) {
            int len = end - start, first = -1;
            for (int k = 0; k < len; k++) {
                int i = 3 * (start + k);
                double x = p[i], y = p[i + 1], z = p[i + 2];
                vx[k] = m[0] * x + m[1] * y + m[2] * z;
                vy[k] = m[3] * x + m[4] * y + m[5] * z;
                vz[k] = m[6] * x + m[7] * y + m[8] * z;
                if (first < 0 && vz[k] >= zMin) first = k;
            }
            start = end;
            if (first < 0) continue;
            int ringStart = o.n;
            o.minX = o.minY = Double.MAX_VALUE;
            o.maxX = o.maxY = -Double.MAX_VALUE;
            o.edge(cx + f * vx[first] / vz[first], cy + f * vy[first] / vz[first]);
            boolean prevIn = true;
            double exitA = 0, exitR = 0;
            for (int i = 1; i <= len; i++) {
                int a = (first + i - 1) % len, b = (first + i) % len;
                boolean in = vz[b] >= zMin;
                if (prevIn && in) {
                    if (i < len) o.edge(cx + f * vx[b] / vz[b], cy + f * vy[b] / vz[b]);
                } else if (prevIn || in) {
                    double t = (zMin - vz[a]) / (vz[b] - vz[a]);
                    double x = cx + f * (vx[a] + t * (vx[b] - vx[a])) / zMin, y = cy + f * (vy[a] + t * (vy[b] - vy[a])) / zMin;
                    if (prevIn) {
                        // going round the back: where it went
                        o.edge(x, y);
                        exitA = Math.atan2(y - cy, x - cx);
                        exitR = Math.hypot(x - cx, y - cy);
                    } else {
                        // coming back: the way round from where it went, far off the screen, steps of 30° at most
                        double inA = Math.atan2(y - cy, x - cx), r = Math.max(Math.max(exitR, Math.hypot(x - cx, y - cy)), 2 * circ);
                        double da = inA - exitA;
                        while (da > Math.PI) da -= 2 * Math.PI;
                        while (da < -Math.PI) da += 2 * Math.PI;
                        int steps = Math.max(1, (int) Math.ceil(Math.abs(da) / (Math.PI / 6)));
                        for (int s = 0; s <= steps; s++) {
                            double ang = exitA + da * s / steps;
                            o.add(cx + r * Math.cos(ang), cy + r * Math.sin(ang));
                        }
                        o.edge(x, y);
                        if (i < len) o.edge(cx + f * vx[b] / vz[b], cy + f * vy[b] / vz[b]);
                    }
                }
                prevIn = in;
            }
            // a ring all off the screen changes nothing there but the whole screen's even-odd, which is put right below
            if (o.maxX < 0 || o.minX > w || o.maxY < 0 || o.minY > h) o.n = ringStart;
            else o.endRing();
        }
        // the truth at one point of the screen well away from every edge, against the even-odd there
        double bestX = cx, bestY = cy, bestD = -1;
        boolean bestOdd = false;
        for (int c = 0; c < TRY.length; c += 2) {
            double tx = TRY[c] * w, ty = TRY[c + 1] * h;
            double d = Double.MAX_VALUE;
            boolean odd = false;
            int s = 0;
            for (int r = 0; r < o.rings; r++) {
                int e = o.ends[r];
                for (int k = s; k < e; k++) {
                    int j = k + 1 < e ? k + 1 : s;
                    double ax = o.xy[2 * k], ay = o.xy[2 * k + 1], bx = o.xy[2 * j], by = o.xy[2 * j + 1];
                    if ((ay > ty) != (by > ty) && tx < ax + (ty - ay) * (bx - ax) / (by - ay)) odd = !odd;
                    d = Math.min(d, toSegment(tx, ty, ax, ay, bx, by));
                }
                s = e;
            }
            if (d > bestD) {
                bestD = d;
                bestX = tx;
                bestY = ty;
                bestOdd = odd;
            }
            if (d > 3) break;
        }
        double x = (bestX - cx) / f, y = (bestY - cy) / f;
        double jx = m[0] * x + m[3] * y + m[6], jy = m[1] * x + m[4] * y + m[7], jz = m[2] * x + m[5] * y + m[8];
        if (inside(level, jx, jy, jz) != bestOdd) {
            o.add(-2, -2);
            o.add(w + 2, -2);
            o.add(w + 2, h + 2);
            o.add(-2, h + 2);
            o.endRing();
        }
        return o.rings > 0;
    }

    /** Points of the screen to test the truth at (fractions of its width and height): the middle first. */
    private static final double[] TRY = {0.5, 0.5, 0.3, 0.3, 0.7, 0.3, 0.3, 0.7, 0.7, 0.7, 0.5, 0.2, 0.5, 0.8, 0.2, 0.5, 0.8, 0.5};

    static double toSegment(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        double t = l2 > 0 ? Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2)) : 0;
        double ex = ax + t * dx - px, ey = ay + t * dy - py;
        return Math.sqrt(ex * ex + ey * ey);
    }

    /** Whether a point of the screen is inside an outline (even-odd), as a canvas fills it. */
    public static boolean filled(Outline o, double tx, double ty) {
        boolean odd = false;
        int s = 0;
        for (int r = 0; r < o.rings; r++) {
            int e = o.ends[r];
            for (int k = s; k < e; k++) {
                int j = k + 1 < e ? k + 1 : s;
                double ax = o.xy[2 * k], ay = o.xy[2 * k + 1], bx = o.xy[2 * j], by = o.xy[2 * j + 1];
                if ((ay > ty) != (by > ty) && tx < ax + (ty - ay) * (bx - ax) / (by - ay)) odd = !odd;
            }
            s = e;
        }
        return odd;
    }

    /** How far a point of the screen is from the outline's nearest edge (pixels). */
    public static double fromEdge(Outline o, double tx, double ty) {
        double d = Double.MAX_VALUE;
        int s = 0;
        for (int r = 0; r < o.rings; r++) {
            int e = o.ends[r];
            for (int k = s; k < e; k++) {
                int j = k + 1 < e ? k + 1 : s;
                d = Math.min(d, toSegment(tx, ty, o.xy[2 * k], o.xy[2 * k + 1], o.xy[2 * j], o.xy[2 * j + 1]));
            }
            s = e;
        }
        return d;
    }
}
