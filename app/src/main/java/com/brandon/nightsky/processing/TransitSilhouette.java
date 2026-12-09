package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A plane's silhouette across the Moon or the Sun (3.11, the Plane Transit Hunter), found in a burst of frames.
 * <p>
 * A space station is a speck three or four pixels across ({@link MoonStack}'s crossing is made for that); a plane is
 * 14 to 40 pixels on the Moon, a plane coming in to land bigger than the Moon, and by day it can be grey or even
 * lighter than the Moon (its sunlit paint). So, as the research notes have it:
 * <ol>
 * <li>every frame is lined up on a sharp reference far from when the plane is due ({@link MoonStack}'s disk and warps);</li>
 * <li>the clean disk is each pixel's median over frames spread through the burst (the plane covers any pixel in a few
 * frames at most);</li>
 * <li>each frame's difference from it, D = (M − L) / M on the lit disk, blurred a pixel, picks out spots darker
 * <em>or lighter</em> by a tenth, or five times the noise, of at least six pixels;</li>
 * <li>the straight track at a steady speed through the most of them (RANSAC), along the way and at the speed the
 * prediction says (within 25° and 40%), in at least four frames; one found freely is a mystery flyer;</li>
 * <li>the silhouettes along it laid over each other (each frame shifted by the track) make the plane's own shape, even a
 * plane bigger than the disk, seen a part a frame; each frame matched against that shape puts the track to a tenth of
 * a pixel, and the shape gives its size across and along its motion.</li>
 * </ol>
 * A burst of 450 frames is too big to hold as numbers, so each frame's brightness is made from its RAW crop when it's
 * needed ({@link Source}), a few times over.
 */
public final class TransitSilhouette {
    private TransitSilhouette() {}

    /** A spot darker (or lighter) than the clean disk by this share, or this many times the noise, is a candidate. */
    static final double MIN_D = 0.10, NOISE_K = 5;
    /** Candidates have at least this many pixels. */
    static final int MIN_PX = 6;
    /** A crossing shows in at least this many frames. */
    static final int MIN_FRAMES = 4;
    /** Within this of the predicted way (degrees) and speed (a share of it). */
    static final double DIR_TOL = 25, SPEED_TOL = 0.4;
    /** Frames the clean disk is the median of. */
    static final int MEDIAN_FRAMES = 45;
    /** The most candidates kept from a frame. */
    static final int MAX_SPOTS = 6;
    /** A flyer found freely moves this fast (the disk's radii a second): a bird near by can be very fast. */
    static final double[] FREE_SPEED = {0.2, 40};
    /** The shape's length is measured where it's past this share of its strongest, its span past this. */
    static final double LENGTH_LEVEL = 0.33, SPAN_LEVEL = 0.15;
    /** Along a track, the share of the frames with its place well on the disk that must show it. */
    static final double MIN_SHARE = 0.6;
    /** Frames apart that pairs of candidates are taken from for the tracks to try. */
    static final int MAX_GAP = 6;
    /** The most times the shape is made and matched again (it stops sooner when the track settles). */
    static final int MAX_PASSES = 6;

    // ------------------------------------------------------------------------------------------------
    // what it's given and what it finds

    /** The frames, each one's brightness made when asked. */
    public interface Source {
        int count();

        int width();

        int height();

        /** When the frame was taken (seconds from the first). */
        double timeS(int i);

        /** Its brightness (width x height), linear. */
        float[] luma(int i);
    }

    /** RAW crops as a source (their luminance as the Moonshot's stack makes it). */
    public static Source source(final List<MoonStack.Frame> frames, final SensorSpec spec) {
        return new Source() {
            @Override
            public int count() {
                return frames.size();
            }

            @Override
            public int width() {
                return frames.get(0).w;
            }

            @Override
            public int height() {
                return frames.get(0).h;
            }

            @Override
            public double timeS(int i) {
                return (frames.get(i).tNs - frames.get(0).tNs) * 1e-9;
            }

            @Override
            public float[] luma(int i) {
                MoonStack.Frame f = frames.get(i);
                return MoonStack.luma(MoonStack.balanced(f, spec, null), f.w, f.h);
            }
        };
    }

    /** What the prediction says (NaN: not known). */
    public static final class Hint {
        /** Which way the plane goes across the picture (degrees counterclockwise from its up) and how fast (px a second). */
        public double dirDeg = Double.NaN, speedPx = Double.NaN;
        /** When it's nearest the disk's middle (seconds from the first frame), and the time's error (s). */
        public double dueS = Double.NaN, sigmaS = Double.NaN;
        /** Its size across and along its motion (px), and the disk's radius (px). */
        public double spanPx = Double.NaN, lengthPx = Double.NaN, rPx = Double.NaN;

        boolean gated() {
            return !Double.isNaN(dirDeg) && !Double.isNaN(speedPx) && speedPx > 0;
        }
    }

    /** A flyer found crossing the disk. */
    public static final class Flyer {
        /** Found along the way and at the speed predicted (false: found freely, a mystery flyer). */
        public boolean predicted;
        /** Lighter than the disk (a sunlit plane by day) rather than darker. */
        public boolean bright;
        /** All of it was seen against the lit disk (not a wing over the Moon's dark side or off its edge): its size can be trusted. */
        public boolean whole;
        /** Its track on the reference frame: where its middle was at the first frame (px) and how fast it went (px a second). */
        public double x0, y0, vx, vy;
        /** Which way it went (degrees counterclockwise from the picture's up) and how fast (px a second). */
        public double dirDeg, speedPx;
        /** When it was nearest the disk's middle, and how near (px); when any of it was first and last on the disk (s). */
        public double midS, missPx, firstS, lastS;
        /** Its size across its motion (the wings) and along it (px). */
        public double spanPx, lengthPx;
        /** How dark (or light) it is at its strongest (a share of the disk's light). */
        public double depth;
        /** The frames it was seen in, and where its middle was in each (reference px). */
        public int[] frames;
        public double[][] at;
        /** Its shape: (2·na+1) x (2·nc+1), along its motion by columns and across by rows, the darkening (lightening negative). */
        public float[] shape;
        public int na, nc;
        /** The shape's way along (a unit vector, px) and across. */
        public double ux, uy, nx, ny;

        /** Its middle at {@code tS} seconds (reference px). */
        public double[] at(double tS) {
            return new double[]{x0 + vx * tS, y0 + vy * tS};
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s flyer in %d frames, nearest the middle at %.3f s (%.1f px off), %.0f px/s towards %.1f°, %.1f x %.1f px%s, %.0f%% %s",
                    predicted ? "the predicted" : "a mystery", frames.length, midS, missPx, speedPx, dirDeg, spanPx, lengthPx, whole ? "" : " (not all seen)",
                    100 * depth, bright ? "lighter" : "darker");
        }
    }

    /** What the burst showed. */
    public static final class Result {
        /** The flyers found: the predicted plane first (if found), then any others. */
        public final List<Flyer> flyers = new ArrayList<Flyer>();
        /** The clean disk on the reference grid (its view box filled), the crop's size. */
        public float[] median;
        public int w, h;
        /** The disk on the reference frame (px), its brightest (the median's 99.5th percentile), the reference frame. */
        public double cx, cy, r, top;
        public int reference;
        /** The box around the disk that the pictures show: {x0, y0, x1, y1} (reference px). */
        public int[] view;
        /** The frames' times (s). */
        public double[] t;
        public String log = "";
        MoonStack.Warp[] warps;
        byte[] lit;

        /** The predicted plane, or null. */
        public Flyer plane() {
            for (Flyer f : flyers) if (f.predicted) return f;
            return null;
        }

        /** Whether frame {@code i} lined up. */
        public boolean ok(int i) {
            return warps != null && warps[i] != null && warps[i].ok;
        }
    }

    /** A candidate: a spot darker (or lighter) than the clean disk in one frame. */
    static final class Spot {
        int frame;
        double t, x, y, area, sum, peak, extent;
        boolean bright, clipped, used;
    }

    /** A track through candidates. */
    static final class Track {
        double x0, y0, vx, vy;
        boolean bright;
        final List<Spot> spots = new ArrayList<Spot>();
        double rms;
    }

    // ------------------------------------------------------------------------------------------------
    // the search

    /** The flyers in a burst: the predicted one along {@code hint}'s way and speed (if it says), then any others. */
    public static Result find(Source src, Hint hint, Progress pr) {
        if (hint == null) hint = new Hint();
        Result res = new Result();
        int n = src.count(), w = src.width(), h = src.height();
        res.w = w;
        res.h = h;
        res.t = new double[n];
        for (int i = 0; i < n; i++) res.t[i] = src.timeS(i);
        StringBuilder log = new StringBuilder();
        if (n < MIN_FRAMES) {
            res.log = "plane transit: too few frames";
            return res;
        }
        // 1: each frame's lit centroid; every third's sharpness
        double[][] cent = new double[n][];
        double[] q = new double[n];
        Arrays.fill(q, -1);
        for (int i = 0; i < n; i++) {
            if (pr.cancelled()) throw new CancelledException();
            float[] L = src.luma(i);
            cent[i] = MoonStack.centroid(L, w, h);
            if (i % 3 == 0) q[i] = MoonStack.quality(L, w, h);
            pr.update("Scoring the frames", 0.12f * (i + 1f) / n);
        }
        double[] lit = new double[n];
        for (int i = 0; i < n; i++) lit[i] = cent[i][2];
        double litMed = median(lit);
        // 2: the reference: the sharpest frame not clouded, well away from when the plane is due
        double away = !Double.isNaN(hint.dueS) ? Math.max(1.5, 3 * (Double.isNaN(hint.sigmaS) ? 0.7 : hint.sigmaS) + 0.5) : 0;
        int ref = -1;
        for (int pass = 0; pass < 2 && ref < 0; pass++) {
            for (int i = 0; i < n; i++) {
                if (q[i] < 0 || lit[i] < 0.7 * litMed || lit[i] > 1.3 * litMed) continue;
                if (pass == 0 && away > 0 && Math.abs(res.t[i] - hint.dueS) < away) continue;
                if (ref < 0 || q[i] > q[ref]) ref = i;
            }
        }
        if (ref < 0) ref = 0;
        float[] R = src.luma(ref);
        MoonStack.Disk disk = MoonStack.findDisk(R, w, h, hint.rPx);
        log.append(String.format(Locale.US, "plane transit: %d frames %dx%d over %.2f s; reference %d; disk %s", n, w, h, res.t[n - 1], ref, disk));
        if (!disk.ok) {
            res.log = log.append("; no disk found").toString();
            return res;
        }
        res.cx = disk.cx;
        res.cy = disk.cy;
        res.r = disk.r;
        res.reference = ref;
        double half = Math.max(1.6 * disk.r, disk.r + 12);
        res.view = new int[]{Math.max(1, (int) Math.floor(disk.cx - half)), Math.max(1, (int) Math.floor(disk.cy - half)),
                Math.min(w - 2, (int) Math.ceil(disk.cx + half)), Math.min(h - 2, (int) Math.ceil(disk.cy + half))};
        // 3: every frame lined up on the reference
        int[] msk = MoonStack.mask(w, h, disk, R);
        res.warps = new MoonStack.Warp[n];
        int bad = 0;
        for (int i = 0; i < n; i++) {
            if (pr.cancelled()) throw new CancelledException();
            float[] L = i == ref ? R : src.luma(i);
            float[][] g = MoonStack.gradients(L, w, h);
            MoonStack.Warp init = new MoonStack.Warp();
            init.cx = disk.cx;
            init.cy = disk.cy;
            init.tx = cent[i][0] - cent[ref][0];
            init.ty = cent[i][1] - cent[ref][1];
            res.warps[i] = MoonStack.align(R, L, g[0], g[1], w, h, msk, init);
            if (!res.warps[i].ok || lit[i] < 0.5 * litMed) {
                res.warps[i].ok = false;
                bad++;
            }
            pr.update("Lining the frames up", 0.12f + 0.3f * (i + 1f) / n);
        }
        // 4: the clean disk: each pixel's median over frames spread through the burst
        List<Integer> good = new ArrayList<Integer>();
        for (int i = 0; i < n; i++) if (res.warps[i].ok && lit[i] >= 0.7 * litMed && lit[i] <= 1.3 * litMed) good.add(i);
        if (good.size() < MIN_FRAMES) {
            res.log = log.append("; too few frames lined up").toString();
            return res;
        }
        int m = Math.min(MEDIAN_FRAMES, good.size());
        int[] box = res.view;
        int bw = box[2] - box[0] + 1, bh = box[3] - box[1] + 1;
        float[][] stackB = new float[m][];
        float[] W = new float[w * h];
        for (int k = 0; k < m; k++) {
            if (pr.cancelled()) throw new CancelledException();
            int i = good.get((int) ((k + 0.5) * good.size() / m));
            warpInto(src.luma(i), res.warps[i], w, h, box, W);
            float[] b = new float[bw * bh];
            for (int y = 0; y < bh; y++) System.arraycopy(W, (y + box[1]) * w + box[0], b, y * bw, bw);
            stackB[k] = b;
            pr.update("Making the clean disk", 0.42f + 0.08f * (k + 1f) / m);
        }
        float[] M = new float[w * h], col = new float[m];
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                for (int k = 0; k < m; k++) col[k] = stackB[k][y * bw + x];
                Arrays.sort(col);
                M[(y + box[1]) * w + x + box[0]] = (m & 1) == 1 ? col[m / 2] : 0.5f * (col[m / 2 - 1] + col[m / 2]);
            }
        }
        stackB = null;
        res.median = M;
        res.top = percentileInDisk(M, w, disk.cx, disk.cy, disk.r, 0.995);
        // where a silhouette can show: the lit disk, off its very edge
        byte[] litM = new byte[w * h];
        double rr = (disk.r - 2.5) * (disk.r - 2.5);
        int litN = 0;
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                double dx = x - disk.cx, dy = y - disk.cy;
                if (dx * dx + dy * dy < rr && M[y * w + x] > 0.15f * res.top) {
                    litM[y * w + x] = 1;
                    litN++;
                }
            }
        }
        res.lit = litM;
        // its rim: two pixels in from where it ends (the limb, the dark side, a shadow); a spot touching it is cut off
        byte[] rim = new byte[w * h];
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                if (litM[y * w + x] == 0) continue;
                boolean edge = false;
                for (int dy = -2; dy <= 2 && !edge; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || yy < 0 || xx >= w || yy >= h || litM[yy * w + xx] == 0) {
                            edge = true;
                            break;
                        }
                    }
                }
                if (edge) rim[y * w + x] = 1;
            }
        }
        // 5: each frame's spots. A big silhouette pulls the lining up (its edges, and the frame's brightness, which
        // the lining up fits too) and the difference everywhere grows: such a frame, and one that didn't line up at
        // all, is lined up again without what stands off the rest of its difference. The usual threshold first (a
        // frame's with nothing in front: every fourth frame's middle one)
        float[] D = new float[w * h];
        double[] tau = new double[n];
        List<Double> usual = new ArrayList<Double>();
        for (int i = 0; i < n; i += 4) {
            if (!res.warps[i].ok) continue;
            if (pr.cancelled()) throw new CancelledException();
            usual.add(Math.max(MIN_D, NOISE_K * spread(diff(src.luma(i), res.warps[i], res, W, D), litM, w, box)));
        }
        double typical = MIN_D;
        if (!usual.isEmpty()) {
            double[] u = new double[usual.size()];
            for (int k = 0; k < u.length; k++) u[k] = usual.get(k);
            typical = median(u);
        }
        List<Spot> all = new ArrayList<Spot>();
        List<List<Spot>> byFrame = new ArrayList<List<Spot>>();
        int realigned = 0;
        for (int i = 0; i < n; i++) {
            List<Spot> mine = new ArrayList<Spot>();
            byFrame.add(mine);
            boolean clouded = lit[i] < 0.5 * litMed;
            if (clouded) continue;
            if (pr.cancelled()) throw new CancelledException();
            float[] L = src.luma(i);
            List<Spot> s = null;
            double area = 0;
            if (res.warps[i].ok) {
                float[] Db = diff(L, res.warps[i], res, W, D);
                tau[i] = Math.max(MIN_D, NOISE_K * spread(Db, litM, w, box));
                s = spots(Db, litM, w, h, box, tau[i], i, res.t[i], rim);
                for (Spot sp : s) area += sp.area;
            }
            if (s == null || tau[i] > 1.5 * typical || area > 0.02 * litN) {
                // from its own lining up, or (if it had none) the frame before's
                MoonStack.Warp start = res.warps[i];
                if (!start.ok) for (int j = i - 1; j >= Math.max(0, i - 6) && !start.ok; j--) if (res.warps[j].ok) start = res.warps[j];
                if (!start.ok) for (int j = i + 1; j <= Math.min(n - 1, i + 6) && !start.ok; j++) if (res.warps[j].ok) start = res.warps[j];
                MoonStack.Warp again = start.ok ? robust(R, L, w, h, msk, start, res, W, D) : null;
                if (again != null) {
                    float[] Db = diff(L, again, res, W, D);
                    double t2 = Math.max(MIN_D, NOISE_K * spread(Db, litM, w, box));
                    if (s == null || t2 < tau[i]) {
                        res.warps[i] = again;
                        tau[i] = t2;
                        s = spots(Db, litM, w, h, box, t2, i, res.t[i], rim);
                        realigned++;
                    }
                }
            }
            if (s == null) continue;
            mine.addAll(s);
            all.addAll(s);
            pr.update("Looking for the plane", 0.5f + 0.3f * (i + 1f) / n);
        }
        bad = 0;
        for (int i = 0; i < n; i++) if (!res.warps[i].ok) bad++;
        log.append(String.format(Locale.US, "; %d didn't line up, %d lined up again without what's in front; %d candidates (threshold %.3f usually)",
                bad, realigned, all.size(), typical));
        // 6: the tracks: the predicted plane's, then any others found freely
        double r = disk.r;
        if (hint.gated()) {
            Track tr = search(all, byFrame, res, hint, true);
            if (tr != null) {
                Flyer f = refine(src, res, tr, hint, true, pr);
                if (f != null) {
                    res.flyers.add(f);
                    claim(all, f);
                }
            }
        }
        for (int k = 0; k < 2; k++) {
            Track tr = search(all, byFrame, res, hint, false);
            if (tr == null) break;
            Flyer f = refine(src, res, tr, hint, false, pr);
            if (f != null) {
                res.flyers.add(f);
                claim(all, f);
            }
        }
        for (Flyer f : res.flyers) log.append("; ").append(f);
        if (res.flyers.isEmpty()) log.append("; nothing crossed");
        res.log = log.toString();
        pr.update("Found", 1f);
        return res;
    }

    /** The frame warped onto the reference over the box ({@code out} elsewhere untouched). */
    static void warpInto(float[] F, MoonStack.Warp wp, int w, int h, int[] box, float[] out) {
        double[] o = new double[2];
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                wp.fwd(x, y, o);
                out[y * w + x] = (float) (wp.gain * MoonStack.sample(F, w, h, o[0], o[1]) + wp.off);
            }
        }
    }

    /** A frame's difference from the clean disk, (M − W) / M on the lit disk, blurred a pixel (W and D are scratch). */
    static float[] diff(float[] L, MoonStack.Warp wp, Result res, float[] W, float[] D) {
        int w = res.w, h = res.h;
        int[] box = res.view;
        warpInto(L, wp, w, h, box, W);
        Arrays.fill(D, 0);
        float floor = 0.1f * (float) res.top;
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                int k = y * w + x;
                if (res.lit[k] == 0) continue;
                D[k] = (res.median[k] - W[k]) / Math.max(res.median[k], floor);
            }
        }
        return MoonStack.blur(D, w, h, 1.0);
    }

    /** The unblurred difference (for the shape: the blur would widen it). */
    static void rawDiff(float[] L, MoonStack.Warp wp, Result res, float[] W, float[] D) {
        int w = res.w, h = res.h;
        int[] box = res.view;
        warpInto(L, wp, w, h, box, W);
        Arrays.fill(D, 0);
        float floor = 0.1f * (float) res.top;
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                int k = y * w + x;
                if (res.lit[k] == 0) continue;
                D[k] = (res.median[k] - W[k]) / Math.max(res.median[k], floor);
            }
        }
    }

    /** The spread of a difference over the lit disk (the median absolute deviation as a sigma). */
    static double spread(float[] D, byte[] lit, int w, int[] box) {
        float[] v = new float[((box[2] - box[0] + 3) / 2) * ((box[3] - box[1] + 3) / 2)];
        int m = 0;
        for (int y = box[1]; y <= box[3]; y += 2) {
            for (int x = box[0]; x <= box[2]; x += 2) {
                int k = y * w + x;
                if (lit[k] != 0 && m < v.length) v[m++] = Math.abs(D[k]);
            }
        }
        if (m == 0) return 0;
        Arrays.sort(v, 0, m);
        return 1.4826 * v[m / 2];
    }

    /**
     * The spots of one frame's difference past ±tau: 8-connected (pieces two pixels apart joined), the biggest few;
     * one touching the lit disk's {@code rim} is cut off.
     */
    static List<Spot> spots(float[] Db, byte[] lit, int w, int h, int[] box, double tau, int frame, double t, byte[] rim) {
        byte[] sgn = new byte[w * h];
        for (int y = box[1]; y <= box[3]; y++) {
            for (int x = box[0]; x <= box[2]; x++) {
                int k = y * w + x;
                if (lit[k] == 0) continue;
                if (Db[k] > tau) sgn[k] = 1;
                else if (Db[k] < -tau) sgn[k] = 2;
            }
        }
        // joined over a pixel's gap: the labels are made on the mask grown by one
        byte[] grown = new byte[w * h];
        for (int y = box[1] + 1; y < box[3]; y++) {
            for (int x = box[0] + 1; x < box[2]; x++) {
                int k = y * w + x;
                if (sgn[k] != 0) {
                    grown[k] = sgn[k];
                    continue;
                }
                for (int dy = -1; dy <= 1 && grown[k] == 0; dy++) for (int dx = -1; dx <= 1; dx++) if (sgn[k + dy * w + dx] != 0) {
                    grown[k] = sgn[k + dy * w + dx];
                    break;
                }
            }
        }
        int[] label = new int[w * h];
        int[] queue = new int[w * h];
        List<Spot> out = new ArrayList<Spot>();
        int next = 0;
        for (int y = box[1] + 1; y < box[3]; y++) {
            for (int x = box[0] + 1; x < box[2]; x++) {
                int k0 = y * w + x;
                if (grown[k0] == 0 || label[k0] != 0) continue;
                byte s = grown[k0];
                next++;
                int qh = 0, qt = 0;
                queue[qt++] = k0;
                label[k0] = next;
                double area = 0, sum = 0, sx = 0, sy = 0, peak = 0;
                int x0 = x, x1 = x, y0 = y, y1 = y;
                boolean clipped = false;
                while (qh < qt) {
                    int k = queue[qh++];
                    int kx = k % w, ky = k / w;
                    if (sgn[k] == s) {
                        double v = Math.abs(Db[k]);
                        area++;
                        sum += v;
                        sx += v * kx;
                        sy += v * ky;
                        peak = Math.max(peak, v);
                        x0 = Math.min(x0, kx);
                        x1 = Math.max(x1, kx);
                        y0 = Math.min(y0, ky);
                        y1 = Math.max(y1, ky);
                        if (rim[k] != 0) clipped = true;
                    }
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = kx + dx, ny = ky + dy;
                            if (nx <= box[0] || ny <= box[1] || nx >= box[2] || ny >= box[3]) continue;
                            int kk = ny * w + nx;
                            if (grown[kk] == s && label[kk] == 0) {
                                label[kk] = next;
                                queue[qt++] = kk;
                            }
                        }
                    }
                }
                if (area < MIN_PX) continue;
                Spot sp = new Spot();
                sp.frame = frame;
                sp.t = t;
                sp.x = sx / sum;
                sp.y = sy / sum;
                sp.area = area;
                sp.sum = sum;
                sp.peak = peak;
                sp.extent = Math.max(x1 - x0 + 1, y1 - y0 + 1);
                sp.bright = s == 2;
                sp.clipped = clipped;
                out.add(sp);
            }
        }
        Collections.sort(out, new Comparator<Spot>() {
            @Override
            public int compare(Spot a, Spot b) {
                return Double.compare(b.sum, a.sum);
            }
        });
        return out.size() > MAX_SPOTS ? new ArrayList<Spot>(out.subList(0, MAX_SPOTS)) : out;
    }

    /**
     * The frame lined up again on the reference from {@code start}, without the pixels whose difference stands off
     * the rest of it (and two around them): twice, the second time with the first's better difference. Null if it
     * couldn't be.
     */
    static MoonStack.Warp robust(float[] R, float[] L, int w, int h, int[] msk, MoonStack.Warp start, Result res, float[] W, float[] D) {
        float[][] g = MoonStack.gradients(L, w, h);
        int[] box = res.view;
        byte[] out = new byte[w * h];
        int[] keep = new int[msk.length];
        MoonStack.Warp wp = start, got = null;
        for (int it = 0; it < 2; it++) {
            float[] Db = diff(L, wp, res, W, D);
            double[] ms = bulk(Db, res.lit, w, box);
            double cut = Math.max(3 * ms[1], 0.5 * MIN_D);
            Arrays.fill(out, (byte) 0);
            for (int y = box[1]; y <= box[3]; y++) {
                for (int x = box[0]; x <= box[2]; x++) {
                    int k = y * w + x;
                    if (res.lit[k] == 0 || Math.abs(Db[k] - ms[0]) <= cut) continue;
                    for (int yy = Math.max(0, y - 2); yy <= Math.min(h - 1, y + 2); yy++) {
                        for (int xx = Math.max(0, x - 2); xx <= Math.min(w - 1, x + 2); xx++) out[yy * w + xx] = 1;
                    }
                }
            }
            int m = 0;
            for (int k : msk) if (out[k] == 0) keep[m++] = k;
            if (m < msk.length / 3) return got;
            MoonStack.Warp init = new MoonStack.Warp();
            init.cx = wp.cx;
            init.cy = wp.cy;
            init.tx = wp.tx;
            init.ty = wp.ty;
            init.th = wp.th;
            init.sc = wp.sc;
            MoonStack.Warp again = MoonStack.align(R, L, g[0], g[1], w, h, Arrays.copyOf(keep, m), init);
            if (!again.ok) return got;
            got = again;
            wp = again;
        }
        return got;
    }

    /** The bulk of a difference over the lit disk (every other pixel): {its middle, its spread as a sigma}. */
    static double[] bulk(float[] D, byte[] lit, int w, int[] box) {
        float[] v = new float[((box[2] - box[0] + 3) / 2) * ((box[3] - box[1] + 3) / 2)];
        int m = 0;
        for (int y = box[1]; y <= box[3]; y += 2) {
            for (int x = box[0]; x <= box[2]; x += 2) {
                int k = y * w + x;
                if (lit[k] != 0 && m < v.length) v[m++] = D[k];
            }
        }
        if (m == 0) return new double[]{0, 0};
        Arrays.sort(v, 0, m);
        float mid = v[m / 2];
        for (int k = 0; k < m; k++) v[k] = Math.abs(v[k] - mid);
        Arrays.sort(v, 0, m);
        return new double[]{mid, 1.4826 * v[m / 2]};
    }

    /** The spots inside a found flyer (where it was in their frames), either way darker or lighter, taken: they're its. */
    static void claim(List<Spot> all, Flyer f) {
        for (Spot s : all) {
            if (s.used) continue;
            double[] p = f.at(s.t);
            double dx = s.x - p[0], dy = s.y - p[1];
            if (Math.abs(dx * f.ux + dy * f.uy) <= 0.5 * f.lengthPx + 3 && Math.abs(dx * f.nx + dy * f.ny) <= 0.5 * f.spanPx + 3) s.used = true;
        }
    }

    /** How far a spot may be from a track and still be on it (px): more for a big one, and for one cut off by the disk's edge. */
    static double tol(Spot s) {
        return Math.max(2.5, 0.3 * s.extent) + (s.clipped ? 0.5 * s.extent : 0);
    }

    /**
     * The straight, steady track through the most frames' spots ({@code gated}: along the predicted way and speed;
     * else any flyer's speed), confirmed by the frames along it. Its spots are marked used. Null if none.
     */
    static Track search(List<Spot> all, List<List<Spot>> byFrame, Result res, Hint hint, boolean gated) {
        double r = res.r;
        double hvx = 0, hvy = 0, hs = 0;
        if (gated) {
            double a = Math.toRadians(hint.dirDeg);
            hs = hint.speedPx;
            hvx = -Math.sin(a) * hs;
            hvy = -Math.cos(a) * hs;
        }
        List<double[]> hyps = new ArrayList<double[]>();
        int n = byFrame.size();
        for (Spot a : all) {
            if (a.used) continue;
            if (gated) hyps.add(new double[]{a.x - hvx * a.t, a.y - hvy * a.t, hvx, hvy, a.bright ? 1 : 0});
            for (int g = 1; g <= MAX_GAP && a.frame + g < n; g++) {
                for (Spot b : byFrame.get(a.frame + g)) {
                    if (b.used || b.bright != a.bright) continue;
                    double dt = b.t - a.t;
                    if (dt < 1e-4) continue;
                    double vx = (b.x - a.x) / dt, vy = (b.y - a.y) / dt, sp = Math.hypot(vx, vy);
                    if (gated) {
                        if (Math.abs(sp / hs - 1) > SPEED_TOL) continue;
                        double cos = (vx * hvx + vy * hvy) / (sp * hs);
                        if (cos < Math.cos(Math.toRadians(DIR_TOL))) continue;
                    } else if (sp < FREE_SPEED[0] * r || sp > FREE_SPEED[1] * r) {
                        continue;
                    }
                    hyps.add(new double[]{a.x - vx * a.t, a.y - vy * a.t, vx, vy, a.bright ? 1 : 0});
                }
            }
        }
        Track best = null;
        int bestN = 0;
        double bestRes = Double.POSITIVE_INFINITY;
        for (double[] hy : hyps) {
            Track tr = new Track();
            tr.x0 = hy[0];
            tr.y0 = hy[1];
            tr.vx = hy[2];
            tr.vy = hy[3];
            tr.bright = hy[4] > 0;
            double rs = collect(tr, byFrame, res);
            int c = tr.spots.size();
            if (c > bestN || c == bestN && c > 0 && rs < bestRes) {
                best = tr;
                bestN = c;
                bestRes = rs;
            }
        }
        if (best == null || bestN < MIN_FRAMES) return null;
        // least squares on its own spots (those cut off by the edge count less), and again; a plane longer than the
        // disk (or the lit part) is cut off in every frame, and what shows of it moves slower than it does: its speed
        // is the prediction's (the shape's matching then finds the true one), or else the hypothesis's
        for (int pass = 0; pass < 3; pass++) {
            int whole = 0;
            for (Spot s : best.spots) if (!s.clipped) whole++;
            if (whole < 3 && gated) {
                best.vx = hvx;
                best.vy = hvy;
            }
            if (!fit(best, whole < 3)) return null;
            collect(best, byFrame, res);
            if (best.spots.size() < MIN_FRAMES) return null;
        }
        if (gated) {
            double sp = Math.hypot(best.vx, best.vy), cos = (best.vx * hvx + best.vy * hvy) / (sp * hs);
            if (Math.abs(sp / hs - 1) > SPEED_TOL || cos < Math.cos(Math.toRadians(DIR_TOL))) return null;
        } else {
            double sp = Math.hypot(best.vx, best.vy);
            if (sp < FREE_SPEED[0] * r || sp > FREE_SPEED[1] * r) return null;
        }
        // confirmed: most of the frames with its place well on the disk show it
        double size = 0;
        for (Spot s : best.spots) size = Math.max(size, s.clipped ? 0 : s.extent);
        int expected = 0, seen = 0;
        boolean[] has = new boolean[n];
        for (Spot s : best.spots) has[s.frame] = true;
        for (int i = 0; i < n; i++) {
            if (!res.ok(i)) continue;
            double x = best.x0 + best.vx * res.t[i], y = best.y0 + best.vy * res.t[i];
            if (Math.hypot(x - res.cx, y - res.cy) < r - 3 - 0.5 * size) {
                expected++;
                if (has[i]) seen++;
            }
        }
        if (expected >= MIN_FRAMES && seen < MIN_SHARE * expected) return null;
        for (Spot s : best.spots) s.used = true;
        return best;
    }

    /** The frames' spots on a track (the nearest in each, of its kind): their mean distance from it. */
    static double collect(Track tr, List<List<Spot>> byFrame, Result res) {
        tr.spots.clear();
        double sum = 0;
        double sp = Math.hypot(tr.vx, tr.vy);
        // only the frames when it can be on the disk
        double tc = sp > 0 ? -((tr.x0 - res.cx) * tr.vx + (tr.y0 - res.cy) * tr.vy) / (sp * sp) : 0;
        double reach = sp > 0 ? (2.5 * res.r + 40) / sp : Double.POSITIVE_INFINITY;
        for (int i = 0; i < byFrame.size(); i++) {
            double t = res.t[i];
            if (Math.abs(t - tc) > reach) continue;
            double x = tr.x0 + tr.vx * t, y = tr.y0 + tr.vy * t;
            Spot best = null;
            double bd = Double.POSITIVE_INFINITY;
            for (Spot s : byFrame.get(i)) {
                if (s.used || s.bright != tr.bright) continue;
                double d = Math.hypot(s.x - x, s.y - y);
                if (d <= tol(s) && d < bd) {
                    bd = d;
                    best = s;
                }
            }
            if (best != null) {
                tr.spots.add(best);
                sum += bd;
            }
        }
        tr.rms = tr.spots.isEmpty() ? Double.POSITIVE_INFINITY : sum / tr.spots.size();
        return tr.rms;
    }

    /** Least squares of the track on its spots: x and y each straight in time ({@code keepV}: its speed kept, only its place). */
    static boolean fit(Track tr, boolean keepV) {
        if (keepV) {
            double sw = 0, sx = 0, sy = 0;
            for (Spot s : tr.spots) {
                double wt = s.clipped ? 0.15 : 1;
                sw += wt;
                sx += wt * (s.x - tr.vx * s.t);
                sy += wt * (s.y - tr.vy * s.t);
            }
            if (sw <= 0) return false;
            tr.x0 = sx / sw;
            tr.y0 = sy / sw;
            return true;
        }
        double sw = 0, st = 0, stt = 0, sx = 0, sxt = 0, sy = 0, syt = 0;
        for (Spot s : tr.spots) {
            double wt = s.clipped ? 0.15 : 1;
            sw += wt;
            st += wt * s.t;
            stt += wt * s.t * s.t;
            sx += wt * s.x;
            sxt += wt * s.x * s.t;
            sy += wt * s.y;
            syt += wt * s.y * s.t;
        }
        double det = sw * stt - st * st;
        if (Math.abs(det) < 1e-12) return false;
        tr.vx = (sw * sxt - st * sx) / det;
        tr.x0 = (sx - tr.vx * st) / sw;
        tr.vy = (sw * syt - st * sy) / det;
        tr.y0 = (sy - tr.vy * st) / sw;
        return true;
    }

    // ------------------------------------------------------------------------------------------------
    // the shape, the track to a tenth of a pixel, the size

    /**
     * The flyer along a track: its silhouettes laid over each other in its own moving frame (its shape, even a plane
     * bigger than the disk, a part a frame), each frame matched against the shape (its place), the track fitted to
     * those places, again until it settles; then its size from the shape, and its middle put in the shape's middle.
     */
    static Flyer refine(Source src, Result res, Track tr, Hint hint, boolean predicted, Progress pr) {
        int w = res.w, h = res.h;
        double sp = Math.hypot(tr.vx, tr.vy);
        if (sp <= 0) return null;
        double ux = tr.vx / sp, uy = tr.vy / sp, nx = -uy, ny = ux;
        // the shape's box: what the spots and the prediction say, with room
        double size = 0;
        for (Spot s : tr.spots) size = Math.max(size, s.extent);
        double along = Math.max(size, Double.isNaN(hint.lengthPx) || !predicted ? 0 : hint.lengthPx);
        double across = Math.max(size, Double.isNaN(hint.spanPx) || !predicted ? 0 : hint.spanPx);
        int na = (int) Math.ceil(Math.min(2.2 * res.r, 0.75 * along + 6)), nc = (int) Math.ceil(Math.min(2.2 * res.r, 0.75 * across + 6));
        double x0 = tr.x0, y0 = tr.y0, vx = tr.vx, vy = tr.vy;
        float[] W = new float[w * h], D = new float[w * h];
        float[] shape = null;
        int[] seen = null;
        double[][] at = new double[res.t.length][];
        double[] wt = new double[res.t.length];
        boolean settled = false;
        for (int pass = 0; ; pass++) {
            sp = Math.hypot(vx, vy);
            ux = vx / sp;
            uy = vy / sp;
            nx = -uy;
            ny = ux;
            List<Integer> win = window(res, x0, y0, vx, vy, Math.max(na, nc));
            // the shape: each frame's difference sampled in the moving frame, averaged where it was on the lit disk
            float[] sum = new float[(2 * na + 1) * (2 * nc + 1)];
            int[] cnt = new int[sum.length];
            for (int i : win) {
                if (pr.cancelled()) throw new CancelledException();
                rawDiff(src.luma(i), res.warps[i], res, W, D);
                double px = (at[i] != null && pass > 0 ? at[i][0] : x0 + vx * res.t[i]), py = (at[i] != null && pass > 0 ? at[i][1] : y0 + vy * res.t[i]);
                for (int c = -nc; c <= nc; c++) {
                    for (int a = -na; a <= na; a++) {
                        double x = px + a * ux + c * nx, y = py + a * uy + c * ny;
                        if (!litAt(res, x, y)) continue;
                        int k = (c + nc) * (2 * na + 1) + a + na;
                        sum[k] += MoonStack.sample(D, w, h, x, y);
                        cnt[k]++;
                    }
                }
            }
            shape = new float[sum.length];
            seen = cnt;
            for (int k = 0; k < sum.length; k++) shape[k] = cnt[k] >= 2 ? sum[k] / cnt[k] : 0;
            if (tr.bright) for (int k = 0; k < shape.length; k++) shape[k] = -shape[k];
            if (settled || pass == MAX_PASSES - 1) break;
            // each frame's place: matched against the shape near where the track puts it
            Arrays.fill(wt, 0);
            int reach = (int) Math.min(8, Math.max(2, Math.ceil(0.12 * Math.max(na, nc))));
            for (int i : win) {
                if (pr.cancelled()) throw new CancelledException();
                rawDiff(src.luma(i), res.warps[i], res, W, D);
                if (tr.bright) for (int k = 0; k < D.length; k++) D[k] = -D[k];
                double px = x0 + vx * res.t[i], py = y0 + vy * res.t[i];
                double[] m = match(D, res, shape, na, nc, ux, uy, nx, ny, px, py, reach);
                if (m == null) {
                    at[i] = null;
                    continue;
                }
                at[i] = new double[]{px + m[0] * ux + m[1] * nx, py + m[0] * uy + m[1] * ny};
                wt[i] = m[2];
            }
            // the track through those places
            double sw = 0, st = 0, stt = 0, sx = 0, sxt = 0, sy = 0, syt = 0;
            int used = 0;
            for (int i : win) {
                if (at[i] == null || wt[i] <= 0) continue;
                double ww = wt[i], t = res.t[i];
                sw += ww;
                st += ww * t;
                stt += ww * t * t;
                sx += ww * at[i][0];
                sxt += ww * at[i][0] * t;
                sy += ww * at[i][1];
                syt += ww * at[i][1] * t;
                used++;
            }
            double det = sw * stt - st * st;
            if (used < MIN_FRAMES || Math.abs(det) < 1e-12) break;
            double nvx = (sw * sxt - st * sx) / det, nvy = (sw * syt - st * sy) / det;
            double nx0 = (sx - nvx * st) / sw, ny0 = (sy - nvy * st) / sw, tm = st / sw;
            // settled when the speed's within a third of a percent and the place a fifth of a pixel of the last pass's
            settled = Math.hypot(nvx - vx, nvy - vy) < 0.003 * sp
                    && Math.hypot(nx0 + nvx * tm - x0 - vx * tm, ny0 + nvy * tm - y0 - vy * tm) < 0.2;
            vx = nvx;
            vy = nvy;
            x0 = nx0;
            y0 = ny0;
        }
        if (shape == null) return null;
        // its size: its length where the shape is past a third of its strongest (the body, long and solid), its span
        // where it's past a seventh (the wings are thin: seen from behind, a pixel or less, and the blur greys them)
        double peak = 0;
        for (float v : shape) peak = Math.max(peak, v);
        if (peak <= MIN_D * 0.5) return null;
        double[] ext = extents(shape, na, nc, LENGTH_LEVEL * peak), wide = extents(shape, na, nc, SPAN_LEVEL * peak);
        if (ext == null || wide == null) return null;
        ext[2] = wide[2];
        ext[3] = wide[3];
        Flyer f = new Flyer();
        f.predicted = predicted;
        f.bright = tr.bright;
        f.depth = peak;
        f.whole = whole(shape, seen, na, nc, SPAN_LEVEL * peak);
        // the middle: the shape's box's middle
        double ca = 0.5 * (ext[0] + ext[1]), cc = 0.5 * (ext[2] + ext[3]);
        f.x0 = x0 + ca * ux + cc * nx;
        f.y0 = y0 + ca * uy + cc * ny;
        f.vx = vx;
        f.vy = vy;
        f.lengthPx = ext[1] - ext[0] + 1;
        f.spanPx = ext[3] - ext[2] + 1;
        f.speedPx = Math.hypot(vx, vy);
        f.dirDeg = MoonGeo.norm360(Math.toDegrees(Math.atan2(-vx, -vy)));
        f.ux = ux;
        f.uy = uy;
        f.nx = nx;
        f.ny = ny;
        // the shape re-centred on its middle
        f.na = na;
        f.nc = nc;
        f.shape = shifted(shape, na, nc, ca, cc);
        double s2 = f.speedPx * f.speedPx;
        f.midS = -((f.x0 - res.cx) * f.vx + (f.y0 - res.cy) * f.vy) / s2;
        double[] pm = f.at(f.midS);
        f.missPx = Math.hypot(pm[0] - res.cx, pm[1] - res.cy);
        double reachR = res.r + 0.5 * f.lengthPx, chord = reachR * reachR - f.missPx * f.missPx;
        double halfT = chord > 0 ? Math.sqrt(chord) / f.speedPx : 0;
        f.firstS = f.midS - halfT;
        f.lastS = f.midS + halfT;
        List<Integer> fr = new ArrayList<Integer>();
        for (int i = 0; i < res.t.length; i++) if (at[i] != null && wt[i] > 0) fr.add(i);
        f.frames = new int[fr.size()];
        f.at = new double[fr.size()][];
        for (int k = 0; k < fr.size(); k++) {
            int i = fr.get(k);
            f.frames[k] = i;
            f.at[k] = new double[]{at[i][0] + ca * ux + cc * nx, at[i][1] + ca * uy + cc * ny};
        }
        if (f.frames.length < MIN_FRAMES) return null;
        return f;
    }

    /**
     * Whether all of the shape was seen: none of it (past {@code thr}, joined to its strongest pixel near the middle)
     * borders a place never on the lit disk (a wing over the Moon's dark side or off its edge) or the box's edge.
     */
    static boolean whole(float[] shape, int[] seen, int na, int nc, double thr) {
        int W = 2 * na + 1, H = 2 * nc + 1;
        int seed = -1;
        float best = 0;
        for (int c = -nc / 2; c <= nc / 2; c++) {
            for (int a = -na / 2; a <= na / 2; a++) {
                int k = (c + nc) * W + a + na;
                if (shape[k] > best) {
                    best = shape[k];
                    seed = k;
                }
            }
        }
        if (seed < 0 || seen == null) return false;
        boolean[] in = new boolean[W * H];
        int[] queue = new int[W * H];
        int qh = 0, qt = 0;
        queue[qt++] = seed;
        in[seed] = true;
        while (qh < qt) {
            int k = queue[qh++];
            int a = k % W, c = k / W;
            for (int dc = -1; dc <= 1; dc++) {
                for (int da = -1; da <= 1; da++) {
                    int aa = a + da, cc = c + dc;
                    if (aa < 0 || cc < 0 || aa >= W || cc >= H) return false;
                    int kk = cc * W + aa;
                    if (seen[kk] < 2) return false;
                    if (!in[kk] && shape[kk] >= thr) {
                        in[kk] = true;
                        queue[qt++] = kk;
                    }
                }
            }
        }
        return true;
    }

    /** The frames a track's shape (half-size {@code reach}) can touch the lit disk in. */
    static List<Integer> window(Result res, double x0, double y0, double vx, double vy, int reach) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < res.t.length; i++) {
            if (!res.ok(i)) continue;
            double x = x0 + vx * res.t[i], y = y0 + vy * res.t[i];
            if (Math.hypot(x - res.cx, y - res.cy) < res.r + 1.42 * reach) out.add(i);
        }
        return out;
    }

    /** Whether a place (reference px) is on the lit disk (the nearest pixel). */
    static boolean litAt(Result res, double x, double y) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        if (ix < 0 || iy < 0 || ix >= res.w || iy >= res.h) return false;
        return res.lit[iy * res.w + ix] != 0;
    }

    /**
     * The shape matched against a frame's difference near (px, py), shifting by whole pixels along and across up to
     * {@code reach} (every other pixel first, with every other pixel of a big shape; then each pixel round the best,
     * with all of it), the best's place to a tenth (a parabola each way): {along, across, weight}, or null if too little
     * of it was on the disk or it doesn't look like it.
     */
    static double[] match(float[] D, Result res, float[] shape, int na, int nc, double ux, double uy, double nx, double ny, double px, double py, int reach) {
        int W = 2 * na + 1, m = 0;
        for (float v : shape) if (v != 0) m++;
        int[] pa = new int[m], pc = new int[m];
        float[] pv = new float[m];
        double total = 0;
        m = 0;
        for (int k = 0; k < shape.length; k++) {
            if (shape[k] == 0) continue;
            pa[m] = k % W - na;
            pc[m] = k / W - nc;
            pv[m] = shape[k];
            total += shape[k] * shape[k];
            m++;
        }
        if (total <= 0) return null;
        int step = reach > 4 ? 2 : 1, sub = m > 3000 ? 2 : 1;
        double[] cover = new double[1];
        double best = -2;
        int ba = 0, bc = 0;
        if (step > 1 || sub > 1) {
            for (int sc = -reach; sc <= reach; sc += step) {
                for (int sa = -reach; sa <= reach; sa += step) {
                    double s = ncc(D, res, pa, pc, pv, m, sub, ux, uy, nx, ny, px + sa * ux + sc * nx, py + sa * uy + sc * ny, cover);
                    if (s > best) {
                        best = s;
                        ba = sa;
                        bc = sc;
                    }
                }
            }
        }
        // each pixel round it (all of them for a small reach), with all of the shape
        int f = step > 1 || sub > 1 ? 2 : reach, side = 2 * f + 1;
        double[] score = new double[side * side], cov = new double[side * side];
        best = -2;
        int bi = -1;
        for (int dc = -f; dc <= f; dc++) {
            for (int da = -f; da <= f; da++) {
                int sa = ba + da, sc = bc + dc, k = (dc + f) * side + da + f;
                score[k] = ncc(D, res, pa, pc, pv, m, 1, ux, uy, nx, ny, px + sa * ux + sc * nx, py + sa * uy + sc * ny, cover);
                cov[k] = cover[0] / total;
                if (score[k] > best) {
                    best = score[k];
                    bi = k;
                }
            }
        }
        if (bi < 0 || best < 0.5 || cov[bi] < 0.2) return null;
        int ia = bi % side, ic = bi / side;
        double fa = 0, fc = 0;
        if (ia > 0 && ia < side - 1) {
            double l = score[bi - 1], r = score[bi + 1], c = score[bi], d = l - 2 * c + r;
            if (d < -1e-9) fa = Math.max(-0.5, Math.min(0.5, 0.5 * (l - r) / d));
        }
        if (ic > 0 && ic < side - 1) {
            double u = score[bi - side], dn = score[bi + side], c = score[bi], d = u - 2 * c + dn;
            if (d < -1e-9) fc = Math.max(-0.5, Math.min(0.5, 0.5 * (u - dn) / d));
        }
        return new double[]{ba + ia - f + fa, bc + ic - f + fc, best * cov[bi]};
    }

    /**
     * The normalised match of the shape's pixels (every {@code sub}-th) with a frame's difference, the shape's middle at
     * (px, py), over the part on the lit disk; {@code cover[0]}: the shape's energy there.
     */
    static double ncc(float[] D, Result res, int[] pa, int[] pc, float[] pv, int m, int sub, double ux, double uy, double nx, double ny,
                      double px, double py, double[] cover) {
        double st = 0, tt = 0, dd = 0;
        for (int k = 0; k < m; k += sub) {
            double x = px + pa[k] * ux + pc[k] * nx, y = py + pa[k] * uy + pc[k] * ny;
            if (!litAt(res, x, y)) continue;
            double d = MoonStack.sample(D, res.w, res.h, x, y), v = pv[k];
            st += v * d;
            tt += v * v;
            dd += d * d;
        }
        cover[0] = tt * sub * sub;
        return tt > 0 && dd > 0 ? st / Math.sqrt(tt * dd) : -1;
    }

    /**
     * The shape's extent past {@code thr}, the part joined to its strongest pixel near the middle: {along from, to,
     * across from, to} (px from the box's middle, to a tenth: each edge where it crosses the threshold), or null.
     */
    static double[] extents(float[] shape, int na, int nc, double thr) {
        int W = 2 * na + 1, H = 2 * nc + 1;
        // the strongest pixel near the middle (within half the box)
        int seed = -1;
        float best = 0;
        for (int c = -nc / 2; c <= nc / 2; c++) {
            for (int a = -na / 2; a <= na / 2; a++) {
                int k = (c + nc) * W + a + na;
                if (shape[k] > best) {
                    best = shape[k];
                    seed = k;
                }
            }
        }
        if (seed < 0 || best < thr) return null;
        boolean[] in = new boolean[W * H];
        int[] queue = new int[W * H];
        int qh = 0, qt = 0;
        queue[qt++] = seed;
        in[seed] = true;
        double a0 = 1e9, a1 = -1e9, c0 = 1e9, c1 = -1e9;
        while (qh < qt) {
            int k = queue[qh++];
            int a = k % W, c = k / W;
            // each edge to a tenth: where the threshold is crossed between this pixel and the next one out
            a0 = Math.min(a0, a - edge(shape, k, -1, a > 0, thr));
            a1 = Math.max(a1, a + edge(shape, k, 1, a < W - 1, thr));
            c0 = Math.min(c0, c - edge(shape, k, -W, c > 0, thr));
            c1 = Math.max(c1, c + edge(shape, k, W, c < H - 1, thr));
            for (int dc = -1; dc <= 1; dc++) {
                for (int da = -1; da <= 1; da++) {
                    int aa = a + da, cc = c + dc;
                    if (aa < 0 || cc < 0 || aa >= W || cc >= H) continue;
                    int kk = cc * W + aa;
                    if (!in[kk] && shape[kk] >= thr) {
                        in[kk] = true;
                        queue[qt++] = kk;
                    }
                }
            }
        }
        // the +1 the caller adds is a pixel's width; the edges found already stand half a pixel out
        return new double[]{a0 - na + 0.5, a1 - na - 0.5, c0 - nc + 0.5, c1 - nc - 0.5};
    }

    /** How far past pixel k (towards its neighbour {@code step} away) the shape falls to {@code thr}: 0 to 1 (0.5 if the neighbour's out of the box). */
    static double edge(float[] shape, int k, int step, boolean has, double thr) {
        if (!has) return 0.5;
        float v = shape[k], u = shape[k + step];
        if (u >= thr) return 0;
        return Math.max(0, Math.min(1, (v - thr) / Math.max(1e-6, v - u)));
    }

    /** The shape moved so that (ca, cc) is its middle. */
    static float[] shifted(float[] shape, int na, int nc, double ca, double cc) {
        int W = 2 * na + 1, H = 2 * nc + 1;
        float[] out = new float[shape.length];
        for (int c = 0; c < H; c++) {
            for (int a = 0; a < W; a++) {
                double x = a + ca, y = c + cc;
                if (x < 0 || y < 0 || x > W - 1 || y > H - 1) continue;
                out[c * W + a] = MoonStack.sample(shape, W, H, x, y);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // the pictures

    /** Frame {@code i} lined up on the reference (its view box filled; the clean disk elsewhere). */
    public static float[] aligned(Source src, Result res, int i) {
        float[] out = res.median.clone();
        if (!res.ok(i)) return out;
        warpInto(src.luma(i), res.warps[i], res.w, res.h, res.view, out);
        return out;
    }

    /**
     * The strobe (the research notes' "strobe"): the clean disk with the flyer's silhouette from every k-th frame laid
     * on it, k the frames it takes to fly its own length, so they stand one after another without overlapping: each
     * frame's own pixels inside its silhouette (grown a pixel, its edge softened), the darker of the two for a dark one,
     * the lighter for a light one. {@code count[0]}: how many silhouettes it holds.
     */
    public static float[] strobe(Source src, Result res, Flyer f, int[] count) {
        float[] out = res.median.clone();
        int w = res.w, h = res.h;
        double dt = res.t.length > 1 ? (res.t[res.t.length - 1] - res.t[0]) / (res.t.length - 1) : 1 / 30.0;
        int k = Math.max(1, (int) Math.ceil(f.lengthPx / Math.max(1e-6, f.speedPx * dt)));
        // the silhouette's mask in its own frame: past a fifth of its strongest, grown a pixel
        int W = 2 * f.na + 1, H = 2 * f.nc + 1;
        float peak = 0;
        for (float v : f.shape) peak = Math.max(peak, v);
        float[] mask = new float[W * H];
        for (int c = 1; c < H - 1; c++) {
            for (int a = 1; a < W - 1; a++) {
                float m = 0;
                for (int dc = -1; dc <= 1; dc++) for (int da = -1; da <= 1; da++) if (f.shape[(c + dc) * W + a + da] > 0.2f * peak) m = 1;
                mask[c * W + a] = m;
            }
        }
        float[] soft = MoonStack.blur(mask, W, H, 0.7);
        int got = 0, from = -1;
        float[] Wf = new float[w * h];
        for (int idx = 0; idx < res.t.length; idx++) {
            if (res.t[idx] < f.firstS || res.t[idx] > f.lastS || !res.ok(idx)) continue;
            if (from < 0) from = idx;
            if ((idx - from) % k != 0) continue;
            double[] p = f.at(res.t[idx]);
            // its middle on the disk, or most of it
            if (Math.hypot(p[0] - res.cx, p[1] - res.cy) > res.r - 0.25 * Math.min(f.spanPx, f.lengthPx)) continue;
            warpInto(src.luma(idx), res.warps[idx], w, h, res.view, Wf);
            int box0 = (int) Math.floor(p[0] - 1.5 * Math.max(f.na, f.nc)), box1 = (int) Math.ceil(p[0] + 1.5 * Math.max(f.na, f.nc));
            int boy0 = (int) Math.floor(p[1] - 1.5 * Math.max(f.na, f.nc)), boy1 = (int) Math.ceil(p[1] + 1.5 * Math.max(f.na, f.nc));
            for (int y = Math.max(res.view[1], boy0); y <= Math.min(res.view[3], boy1); y++) {
                for (int x = Math.max(res.view[0], box0); x <= Math.min(res.view[2], box1); x++) {
                    double dx = x - p[0], dy = y - p[1];
                    double a = dx * f.ux + dy * f.uy + f.na, c = dx * f.nx + dy * f.ny + f.nc;
                    if (a < 0 || c < 0 || a > W - 1 || c > H - 1) continue;
                    float m = MoonStack.sample(soft, W, H, a, c);
                    if (m <= 0.01f) continue;
                    int kk = y * w + x;
                    float v = f.bright ? Math.max(out[kk], Wf[kk]) : Math.min(out[kk], Wf[kk]);
                    out[kk] = out[kk] * (1 - m) + v * m;
                }
            }
            got++;
        }
        if (count != null && count.length > 0) count[0] = got;
        return out;
    }

    /** The frames for the slow-motion GIF: from half a second before any of it touched the disk to half a second after it left (the middle {@code max}). */
    public static int[] gifFrames(Result res, Flyer f, int max) {
        List<Integer> l = new ArrayList<Integer>();
        for (int i = 0; i < res.t.length; i++) if (res.t[i] >= f.firstS - 0.5 && res.t[i] <= f.lastS + 0.5 && res.ok(i)) l.add(i);
        if (l.size() > max) {
            // the middle max, around when it was nearest the middle
            int mid = 0;
            for (int k = 0; k < l.size(); k++) if (Math.abs(res.t[l.get(k)] - f.midS) < Math.abs(res.t[l.get(mid)] - f.midS)) mid = k;
            int from = Math.max(0, Math.min(l.size() - max, mid - max / 2));
            l = l.subList(from, from + max);
        }
        int[] out = new int[l.size()];
        for (int k = 0; k < out.length; k++) out[k] = l.get(k);
        return out;
    }

    /** A frame's label in the GIF: its time from the middle of the crossing, "+0.27 s". */
    public static String label(double s) {
        return String.format(Locale.US, "%+.2f s", s);
    }

    /**
     * A picture (ARGB, {@code side} x {@code side}) of the disk and the sky around it from a brightness on the reference
     * grid: the square {@code half} px either side of the disk's middle, {@code white} as white, a gamma for the screen,
     * in the colour {@code tint} (r, g, b, 0..1; the Moon grey, the Sun through its filter orange).
     */
    public static int[] picture(float[] L, Result res, int side, double half, double white, double[] tint) {
        int[] out = new int[side * side];
        double s = 2 * half / side;
        for (int j = 0; j < side; j++) {
            for (int i = 0; i < side; i++) {
                double x = res.cx - half + (i + 0.5) * s, y = res.cy - half + (j + 0.5) * s;
                double v = x < 0 || y < 0 || x > res.w - 1 || y > res.h - 1 ? 0 : MoonStack.sample(L, res.w, res.h, x, y);
                double g = Math.pow(Math.max(0, Math.min(1, v / white)), 1 / 2.2);
                int r = (int) Math.round(255 * g * tint[0]), gg = (int) Math.round(255 * g * tint[1]), b = (int) Math.round(255 * g * tint[2]);
                out[j * side + i] = 0xFF000000 | (Math.min(255, r) << 16) | (Math.min(255, gg) << 8) | Math.min(255, b);
            }
        }
        return out;
    }

    /**
     * The flyer laid on the Moonshot's stacked photo (made from frames without it), at its middle moment: each of the
     * photo's pixels taken back to the stack's reference frame ({@code burstIndex} in the burst), from there to this
     * reference through that frame's alignment, and darkened (or lightened) by the flyer's shape there.
     */
    public static void overlay(MoonStack.Result st, int burstIndex, Result res, Flyer f) {
        if (st == null || st.r == null || !res.ok(burstIndex)) return;
        MoonStack.Warp wp = res.warps[burstIndex];
        double c = Math.cos(st.gridPsi), sn = Math.sin(st.gridPsi);
        double[] p = f.at(f.midS), o = new double[2];
        int W = 2 * f.na + 1, H = 2 * f.nc + 1;
        for (int j = 0; j < st.h; j++) {
            for (int i = 0; i < st.w; i++) {
                double ox = (i - st.cx) / st.gridS, oy = (j - st.cy) / st.gridS;
                double x = st.gridRcx + c * ox - sn * oy, y = st.gridRcy + sn * ox + c * oy;
                wp.inv(x, y, o);
                double dx = o[0] - p[0], dy = o[1] - p[1];
                double a = dx * f.ux + dy * f.uy + f.na, cc = dx * f.nx + dy * f.ny + f.nc;
                if (a < 0 || cc < 0 || a > W - 1 || cc > H - 1) continue;
                double d = MoonStack.sample(f.shape, W, H, a, cc);
                if (Math.abs(d) < 0.02) continue;
                float k = (float) Math.max(0, f.bright ? 1 + d : 1 - d);
                int q = j * st.w + i;
                st.r[q] *= k;
                st.g[q] *= k;
                st.b[q] *= k;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // small sums

    static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return s.length == 0 ? 0 : s[s.length / 2];
    }

    static double percentileInDisk(float[] L, int w, double cx, double cy, double r, double q) {
        List<Float> v = new ArrayList<Float>();
        int x0 = (int) Math.max(0, cx - r), x1 = (int) Math.min(w - 1, cx + r), y0 = (int) Math.max(0, cy - r), y1 = (int) Math.min(L.length / w - 1, cy + r);
        float[] a = new float[(x1 - x0 + 1) * (y1 - y0 + 1)];
        int m = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if (Math.hypot(x - cx, y - cy) < r) a[m++] = L[y * w + x];
        if (m == 0) return 1;
        Arrays.sort(a, 0, m);
        return a[Math.max(0, Math.min(m - 1, (int) Math.round(q * (m - 1))))];
    }
}
