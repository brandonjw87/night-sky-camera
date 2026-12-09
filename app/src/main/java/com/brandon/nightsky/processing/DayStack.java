package com.brandon.nightsky.processing;

import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finding a planet or a bright star in the blue sky on the 5x (3.10): a point only a little brighter than the sky round
 * it, often too faint to show in any one frame. What hides it is the sky's grain: each pixel's light arrives as a
 * random count of photons, a few hundred of them, so it jitters by their square root from frame to frame. Adding
 * frames up averages the grain away while the point's light keeps adding: after N frames the point stands out √N
 * times more clearly. The hand moves the picture between frames, so each frame is first put back where the sky is
 * (the caller says where, from the gyro), then added: "shift and add".
 * <p>
 * Each frame: the green pixels averaged in 2 x 2 squares ("superpixels", 32 arcseconds on the 5x); the sky's own level
 * under each from the middle value of {@link #BLOCK} x {@link #BLOCK}-superpixel blocks, blended smoothly between the
 * blocks' middles (a step between blocks would show up in a deep stack), and its grain from each block's spread (the
 * middle half of its values, so a star or a planet in it doesn't count); then each superpixel's light over its sky in
 * units of that grain. Every chunk of frames ({@link #chunkFor}: a second or more) the sum is looked over through a
 * small blur the size of a point's image (the "matched filter" [1 2 1; 2 4 2; 1 2 1] / 16; against pure grain it gives
 * 0.375 of it, so dividing by that reads each place as how many times the grain its light is). Lights
 * {@link #SIGMA_WIDE} times the grain anywhere, or {@link #SIGMA_NEAR} times within {@link #NEAR_SEARCH_DEG} of where
 * the target should be, are measured: small (not the edge of a cloud or of the Moon), and how bright against the sky.
 * <p>
 * Sure only when two of the last three chunks, at least {@link #BASELINE} frames apart, show it in the same place in
 * the sky ({@link #SAME_PLACE}, or as far as the gyro can drift meanwhile: {@link #DRIFT}), about as bright
 * ({@link #FLUX_RATIO}), as bright as the target should be ({@link #C_LO} to {@link #C_HI} times), not too far from
 * where it should be, and the hand moved the picture meanwhile ({@link #MOVED_SP}): a speck fixed on the sensor (a hot
 * pixel, a speck of dust) would move with the phone, while a planet stays put in the sky; and a bird, a plane or a
 * drifting balloon is somewhere else a few seconds later. One thread.
 */
public final class DayStack {
    /** The sky's blocks (superpixels a side). */
    public static final int BLOCK = 32;
    /** The matched filter's response to pure grain of 1 ([1 2 1] each way, / 16); half a superpixel over one way ([1 3 3 1] / 8 that way), and both ways. */
    public static final double KERNEL_NOISE = 0.375, NOISE_HALF = 0.34233, NOISE_BOTH = 0.3125;
    /** How sure a light must be in a chunk (times the grain): anywhere, and near where the target should be. */
    public static final double SIGMA_WIDE = 6, SIGMA_NEAR = 5;
    /** "Near where it should be" for {@link #SIGMA_NEAR} (degrees). */
    public static final double NEAR_SEARCH_DEG = 1;
    /** The same place in the sky in two chunks (superpixels); lights this near count as one thing (superpixels). */
    public static final double SAME_PLACE = 1.5, LINK = 4;
    /**
     * The gyro's drift the stack allows for (superpixels a frame: 1.5 px a second at 30 frames a second): a planet seems
     * to creep across the stack that fast at most, a balloon faster.
     */
    public static final double DRIFT = 0.025;
    /** Two looks this many frames apart at least (2 seconds), so that something creeping faster than the gyro has moved off. */
    public static final int BASELINE = 60;
    /** About as bright from chunk to chunk (the most one may be over another). */
    public static final double FLUX_RATIO = 2;
    /** As bright as the target should be: this share of it to this many times it. */
    public static final double C_LO = 0.25, C_HI = 4;
    /** Small: the light in the ring round it at most this share of its middle's (plus the ring's own grain). */
    public static final double RING_MAX = 0.6;
    /** Small, measured on the brightest only (at least {@link #SHAPE_SNR} times the grain): half its light within 0.5 to 3 px, not drawn out more than 2.5 to 1. */
    public static final double HALF_LO = 0.5, HALF_HI = 3, MOMENT_MAX = 2.5, SHAPE_SNR = 25;
    /** Not sharper than the lens can draw a point: at most this share of the middle's light in one superpixel (a hot pixel has nearly all of it). */
    public static final double SHARP_MAX = 0.6;
    /**
     * How sure the stack is of a point against the perfect sums {@link DayGuide#frames} works with: about 0.6 for a star
     * or Mars, 0.7 for Jupiter's bigger disk (measured in the simulator, DayStackTest). The superpixels are coarse for a
     * point 2.5 px across, each frame goes in at the nearest superpixel, and the gyro jitters and drifts; so it takes
     * two or three times the frames. The stars' figure, where it matters most.
     */
    public static final double EFFICIENCY = 0.62;
    /** A chunk's frames: at least a second's, at most five seconds' (the gyro drifts: longer smears the point). */
    public static final int CHUNK_MIN = 30, CHUNK_MAX = 150;
    /** The hand must move the picture at least this far in a chunk (superpixels) to tell a light in the sky from a speck on the sensor. */
    public static final double MOVED_SP = 3;
    /** A place in the stack counts once this share of the chunk's frames covered it. */
    static final double COVER = 0.6;
    /** The stack's leftover sky is taken away in squares this many superpixels a side, each with the eight round it. */
    static final int TILE = 8;
    /** A line (a contrail, a cloud's thin edge): the ring's light along one direction more than this many times its grain, and this share of the middle's. */
    static final double LINE_SIGMA = 3, LINE_SHARE = 0.3;
    /** The middle and the ring round it (superpixels), and the most lights measured in a chunk. */
    static final int CORE = 2, RING = 4, MAX_CAND = 48;

    /** A light in one chunk. */
    public static final class Candidate {
        /** Where in the stack (superpixels), how sure (times the grain), its light in pixels' worth of sky ({@link DayGuide#contrast}). */
        public double x, y, snr, c;
        /** The light in its middle and in the ring round it (sums, grain units). */
        public double core, ring;
        /** Half its light within this radius (px), and how drawn out it is (NaN: too faint to measure). */
        public double halfPx = Double.NaN, moments = Double.NaN;
        public boolean compact;
        /** A line through it (a contrail, a thin cloud's edge), not a point. */
        public boolean line;
        /** Which chunk (counted from the start). */
        public int chunk;

        @Override
        public String toString() {
            return String.format(Locale.US, "(%.1f, %.1f) %.1fσ c %.2f%s", x, y, snr, c, line ? " a line" : compact ? "" : " not small");
        }
    }

    /** What's known so far. */
    public static final class Result {
        /** Sure of it, where in the stack (superpixels), how sure (times the grain, a chunk's) and its light ({@link DayGuide#contrast}). */
        public boolean found;
        public double x, y, snr, c;
        /** Frames added, chunks done, frames into this chunk and the chunk's length. */
        public int frames, chunks, inChunk, chunk;
        /** The phone was too still in the last chunk to tell a light in the sky from a speck on the sensor. */
        public boolean still;
        /** The strongest light near where the target should be in the last chunk (times the grain; 0 none). */
        public double bestNear;
        /** The middle frame (counted from the start) of the looks it was found in: where it is in the stack then. */
        public double atFrame = Double.NaN;
        /** The last chunk's lights. */
        public List<Candidate> last = new ArrayList<Candidate>();
        /** What happened last, for the log. */
        public String why = "";
    }

    /** One chunk's lights, how far the hand moved the picture during it, and its middle frame (counted from the start). */
    static final class Chunk {
        final List<Candidate> cands = new ArrayList<Candidate>();
        double span;
        int index, mid, frames;
    }

    private final int fw, fh, rawW, rawH;
    private final SensorSpec spec;
    private final int g1x, g1y, g2x, g2y;
    private final float black1, black2;
    private final int nbx, nby;
    private final float[] bg, sig, rowBg, rowSig, tmp, diff;
    /** Each column's and row's four blocks and their shares in the smooth blend between the blocks' middles. */
    private final int[] colIdx, rowIdx;
    private final float[] colW, rowW;
    /** The stack's leftover sky: sums and counts in {@link #TILE}-superpixel squares, and their neighbourhoods' averages. */
    private final int ntx, nty;
    private final double[] tileSum;
    private final int[] tileCnt;
    private final float[] tileMean;
    /** This frame's light over its sky in grain units; the chunk's sum and frame count; the last chunk's sum over √count. */
    private float[] zf, sum, zLast;
    private final short[] cnt;
    private boolean haveLast;
    private int chunk = CHUNK_MIN, inChunk;
    private final List<Chunk> chunks = new ArrayList<Chunk>();
    private int chunkNo;
    /** The grain's share of the sky's level, added over the chunk's frames. */
    private double ratioSum;
    /** Where the target should be in the stack (superpixels), superpixels a degree, how far it may be (degrees), how bright it should be. */
    private double predX, predY, pxPerDeg = 3600 / (2 * DayGuide.ARCSEC_PX), nearDeg = 12, cPred = Double.NaN;
    private final List<double[]> masks = new ArrayList<double[]>();
    /** Where the target's place in the stack fell on the sensor this chunk (superpixels): the least and most. */
    private double minX, maxX, minY, maxY;
    private final Result res = new Result();
    private final float[] invSqrt = new float[CHUNK_MAX * 2 + 2];

    /** For RAW frames {@code rawW} x {@code rawH} from a sensor with {@code spec}'s colour pattern and black levels. */
    public DayStack(int rawW, int rawH, SensorSpec spec) {
        this.rawW = rawW;
        this.rawH = rawH;
        this.spec = spec;
        fw = rawW / 2;
        fh = rawH / 2;
        int[] gp = new int[2];
        int n = 0;
        for (int p = 0; p < 4 && n < 2; p++) if (spec.cfa[p] == 1) gp[n++] = p;
        if (n < 2) gp[1] = gp[0] ^ 3;
        g1x = gp[0] & 1;
        g1y = gp[0] >> 1;
        g2x = gp[1] & 1;
        g2y = gp[1] >> 1;
        black1 = spec.black[gp[0]];
        black2 = spec.black[gp[1]];
        nbx = Math.max(1, (fw + BLOCK / 2) / BLOCK);
        nby = Math.max(1, (fh + BLOCK / 2) / BLOCK);
        bg = new float[nbx * nby];
        sig = new float[nbx * nby];
        rowBg = new float[nbx];
        rowSig = new float[nbx];
        tmp = new float[(BLOCK / 2 + 2) * (BLOCK / 2 + 2) * 4];
        diff = new float[tmp.length];
        colIdx = new int[4 * fw];
        colW = new float[4 * fw];
        rowIdx = new int[4 * fh];
        rowW = new float[4 * fh];
        blend(fw, nbx, colIdx, colW);
        blend(fh, nby, rowIdx, rowW);
        ntx = (fw + TILE - 1) / TILE;
        nty = (fh + TILE - 1) / TILE;
        tileSum = new double[ntx * nty];
        tileCnt = new int[ntx * nty];
        tileMean = new float[ntx * nty];
        zf = new float[fw * fh];
        sum = new float[fw * fh];
        zLast = new float[fw * fh];
        cnt = new short[fw * fh];
        for (int k = 1; k < invSqrt.length; k++) invSqrt[k] = (float) (1 / Math.sqrt(k));
        predX = fw / 2.0;
        predY = fh / 2.0;
        resetSpan();
    }

    /** Block {@code b}'s first superpixel of {@code n} along a side of {@code size}. */
    static int edge(int b, int n, int size) {
        return (int) Math.round(b * (size / (double) n));
    }

    /** Where block {@code b}'s sky value sits (superpixels): the middle of the every-other superpixels it's taken from. */
    static double centre(int b, int n, int size) {
        int a = edge(b, n, size), e = edge(b + 1, n, size);
        int k = (e - a + 1) / 2;
        return a + (k - 1);
    }

    /**
     * For each place along a side of {@code size} superpixels, the four blocks of {@code n} round it and their shares:
     * Catmull and Rom's smooth curve through the blocks' middles (it follows the lens's darker corners, a curve, where a
     * straight blend between them would leave a step-free but bent error that a deep stack shows); straight on past the
     * first and last middles.
     */
    static void blend(int size, int n, int[] idx, float[] w) {
        for (int i = 0; i < size; i++) {
            int o = 4 * i;
            if (n == 1) {
                idx[o] = idx[o + 1] = idx[o + 2] = idx[o + 3] = 0;
                w[o] = 1;
                continue;
            }
            int a = 0;
            while (a < n - 2 && centre(a + 1, n, size) <= i) a++;
            double c0 = centre(a, n, size), c1 = centre(a + 1, n, size);
            double t = (i - c0) / (c1 - c0);
            double[] q = new double[4];
            int[] k = {a - 1, a, a + 1, a + 2};
            if (t < 0 || t > 1) {
                t = Math.max(-0.5, Math.min(1.5, t));
                q[1] = 1 - t;
                q[2] = t;
            } else {
                double t2 = t * t, t3 = t2 * t;
                q[0] = (-t3 + 2 * t2 - t) / 2;
                q[1] = (3 * t3 - 5 * t2 + 2) / 2;
                q[2] = (-3 * t3 + 4 * t2 + t) / 2;
                q[3] = (t3 - t2) / 2;
            }
            // past the first or last block: carried on in a straight line from the two nearest
            if (k[0] < 0) {
                q[1] += 2 * q[0];
                q[2] -= q[0];
                q[0] = 0;
                k[0] = a;
            }
            if (k[3] >= n) {
                q[2] += 2 * q[3];
                q[1] -= q[3];
                q[3] = 0;
                k[3] = a + 1;
            }
            for (int m = 0; m < 4; m++) {
                idx[o + m] = k[m];
                w[o + m] = (float) q[m];
            }
        }
    }

    /** The frames this stack takes to be as sure as {@code frames} perfect ones ({@link DayGuide#frames}). */
    public static double stackFrames(double frames) {
        return frames / (EFFICIENCY * EFFICIENCY);
    }

    /** A chunk's frames for a target that needs {@code frames} to be sure of ({@link DayGuide#frames}): each chunk alone about that sure, if it can be. */
    public static int chunkFor(double frames) {
        double n = stackFrames(frames);
        if (Double.isNaN(n) || n > CHUNK_MAX) return CHUNK_MAX;
        // a second, or at least two (then two chunks side by side are far enough apart: BASELINE)
        if (n <= CHUNK_MIN) return CHUNK_MIN;
        return Math.max(BASELINE, (int) Math.ceil(n));
    }

    /**
     * About how many frames it takes to be sure of a target that needs {@code frames} ({@link DayGuide#frames}): three
     * chunks (two to see it and one to spare), more when even the longest chunk alone isn't sure enough.
     */
    public static double holdFrames(double frames) {
        return 3 * chunkFor(frames) * Math.max(1, stackFrames(frames) / CHUNK_MAX);
    }

    public void setChunk(int frames) {
        chunk = Math.max(CHUNK_MIN / 2, Math.min(CHUNK_MAX, frames));
    }

    /**
     * Where the target should be in the stack (superpixels), superpixels a degree, how far from there a find may be
     * (degrees: 12 by the compass alone, 3 once something has put it right), and how bright it should be (its
     * {@link DayGuide#contrast}; NaN: unknown).
     */
    public void setPrediction(double x, double y, double pxPerDegree, double nearDegrees, double contrast) {
        predX = x;
        predY = y;
        if (pxPerDegree > 0) pxPerDeg = pxPerDegree;
        if (nearDegrees > 0) nearDeg = nearDegrees;
        cPred = contrast;
    }

    /** A disk in the stack (superpixels) where nothing is taken for the target: the Moon, say. */
    public void addMask(double x, double y, double r) {
        masks.add(new double[]{x, y, r});
    }

    public void clearMasks() {
        masks.clear();
    }

    /** The stack's size (superpixels). */
    public int width() {
        return fw;
    }

    public int height() {
        return fh;
    }

    public Result result() {
        return res;
    }

    /** Starts again from nothing (a new target, the phone pointed elsewhere). */
    public void reset() {
        java.util.Arrays.fill(sum, 0);
        java.util.Arrays.fill(cnt, (short) 0);
        inChunk = 0;
        ratioSum = 0;
        chunks.clear();
        haveLast = false;
        res.found = false;
        res.atFrame = Double.NaN;
        res.frames = res.chunks = res.inChunk = 0;
        res.still = false;
        res.bestNear = 0;
        res.last = new ArrayList<Candidate>();
        res.why = "";
        resetSpan();
    }

    private void resetSpan() {
        minX = minY = Double.MAX_VALUE;
        maxX = maxY = -Double.MAX_VALUE;
    }

    /**
     * Adds a RAW frame ({@code rowStride} in samples). {@code stackToFrame}: where each superpixel of the stack falls in
     * this frame (superpixels), a 3 x 3 projective map, row-major, from the stack's (x, y, 1).
     */
    public Result add(ShortBuffer raw, int rowStride, double[] stackToFrame) {
        double ratio = blocks(raw, rowStride);
        zmap(raw, rowStride);
        accumulate(stackToFrame);
        double[] at = map(stackToFrame, predX, predY);
        minX = Math.min(minX, at[0]);
        maxX = Math.max(maxX, at[0]);
        minY = Math.min(minY, at[1]);
        maxY = Math.max(maxY, at[1]);
        ratioSum += ratio;
        inChunk++;
        res.frames++;
        if (inChunk >= chunk) endChunk();
        res.inChunk = inChunk;
        res.chunk = chunk;
        return res;
    }

    /** A stack place (superpixels) through a 3 x 3 projective map. */
    public static double[] map(double[] h, double x, double y) {
        double w = h[6] * x + h[7] * y + h[8];
        if (Math.abs(w) < 1e-12) w = 1e-12;
        return new double[]{(h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w};
    }

    // ------------------------------------------------------------------------------------------------
    // a frame

    /** A superpixel's green (the two greens' average over their black), straight from the RAW frame. */
    private float green(ShortBuffer raw, int rowStride, int i, int j) {
        int x = 2 * i, y = 2 * j;
        return 0.5f * ((raw.get((y + g1y) * rowStride + x + g1x) & 0xffff) - black1 + (raw.get((y + g2y) * rowStride + x + g2x) & 0xffff) - black2);
    }

    /**
     * Each block's sky (the middle value of every other superpixel in it) and grain (from the middle of the steps between
     * neighbours: 1.4826 / √2 times it); the grain's share of the sky, the blocks' middle.
     */
    private double blocks(ShortBuffer raw, int rowStride) {
        float[] ratios = new float[nbx * nby];
        int nr = 0;
        for (int bj = 0; bj < nby; bj++) {
            int j0 = edge(bj, nby, fh), j1 = edge(bj + 1, nby, fh);
            for (int bi = 0; bi < nbx; bi++) {
                int i0 = edge(bi, nbx, fw), i1 = edge(bi + 1, nbx, fw);
                int n = 0;
                for (int j = j0; j < j1 && n < tmp.length; j += 2) {
                    for (int i = i0; i < i1 && n < tmp.length; i += 2) {
                        float g = green(raw, rowStride, i, j);
                        tmp[n] = g;
                        // the grain from the step to the next superpixel along: the sky's slow slope (the lens's
                        // darker corners, the gradient away from the Sun) cancels there, where a spread of the levels
                        // themselves would count it as grain
                        diff[n++] = Math.abs(g - green(raw, rowStride, i + 1 < fw ? i + 1 : i - 1, j));
                    }
                }
                int b = bj * nbx + bi;
                if (n == 0) {
                    bg[b] = 0;
                    sig[b] = 1;
                    continue;
                }
                float med = select(tmp, n, n / 2);
                float mad = select(diff, n, n / 2);
                bg[b] = med;
                sig[b] = Math.max(0.5f, 1.4826f * mad / (float) Math.sqrt(2));
                if (med > 1) ratios[nr++] = sig[b] / med;
            }
        }
        return nr == 0 ? 0 : select(ratios, nr, nr / 2);
    }

    /** This frame's light over its sky, in grain units, every superpixel: the blocks' values blended smoothly between their middles. */
    private void zmap(ShortBuffer raw, int rowStride) {
        for (int j = 0; j < fh; j++) {
            int r = 4 * j;
            int r0 = rowIdx[r] * nbx, r1 = rowIdx[r + 1] * nbx, r2 = rowIdx[r + 2] * nbx, r3 = rowIdx[r + 3] * nbx;
            float w0 = rowW[r], w1 = rowW[r + 1], w2 = rowW[r + 2], w3 = rowW[r + 3];
            for (int bi = 0; bi < nbx; bi++) {
                rowBg[bi] = w0 * bg[r0 + bi] + w1 * bg[r1 + bi] + w2 * bg[r2 + bi] + w3 * bg[r3 + bi];
                rowSig[bi] = w0 * sig[r0 + bi] + w1 * sig[r1 + bi] + w2 * sig[r2 + bi] + w3 * sig[r3 + bi];
            }
            int row = j * fw;
            int y1 = (2 * j + g1y) * rowStride + g1x, y2 = (2 * j + g2y) * rowStride + g2x;
            for (int i = 0, c = 0; i < fw; i++, c += 4) {
                int a0 = colIdx[c], a1 = colIdx[c + 1], a2 = colIdx[c + 2], a3 = colIdx[c + 3];
                float v0 = colW[c], v1 = colW[c + 1], v2 = colW[c + 2], v3 = colW[c + 3];
                float b = v0 * rowBg[a0] + v1 * rowBg[a1] + v2 * rowBg[a2] + v3 * rowBg[a3];
                float s = Math.max(0.5f, v0 * rowSig[a0] + v1 * rowSig[a1] + v2 * rowSig[a2] + v3 * rowSig[a3]);
                float g = 0.5f * ((raw.get(y1 + 2 * i) & 0xffff) - black1 + (raw.get(y2 + 2 * i) & 0xffff) - black2);
                zf[row + i] = (g - b) / s;
            }
        }
    }

    /** The frame into the chunk's sum, each stack place from the frame's superpixel nearest where it falls. */
    private void accumulate(double[] h) {
        boolean affine = h[6] == 0 && h[7] == 0;
        double h0 = h[0], h3 = h[3], h6 = h[6];
        for (int v = 0; v < fh; v++) {
            double X = h[1] * v + h[2], Y = h[4] * v + h[5], W = h[7] * v + h[8];
            int o = v * fw;
            for (int u = 0; u < fw; u++, o++, X += h0, Y += h3, W += h6) {
                double x = X, y = Y;
                if (!affine) {
                    x /= W;
                    y /= W;
                }
                if (x < -0.5 || y < -0.5) continue;
                int xi = (int) (x + 0.5), yi = (int) (y + 0.5);
                if (xi >= fw || yi >= fh) continue;
                sum[o] += zf[yi * fw + xi];
                cnt[o]++;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // a chunk

    private void endChunk() {
        int frames = inChunk;
        int minCnt = Math.max(1, (int) Math.ceil(COVER * frames));
        // the sum over √(frames): each place how many times the grain its light is
        for (int o = 0; o < sum.length; o++) {
            int n = cnt[o];
            sum[o] = n >= minCnt ? sum[o] * (n < invSqrt.length ? invSqrt[n] : (float) (1 / Math.sqrt(n))) : Float.NaN;
        }
        flatten();
        // through the matched filter (into the frame's scratch, free till the next frame)
        float[] f = zf;
        filter(f);
        double ratio = ratioSum / Math.max(1, frames);
        Chunk ch = new Chunk();
        ch.index = chunkNo++;
        ch.frames = frames;
        ch.mid = res.frames - frames / 2;
        ch.span = Math.max(maxX - minX, maxY - minY);
        // the lights: places sure enough, brighter than all round them
        double near = NEAR_SEARCH_DEG * pxPerDeg;
        float lo = (float) Math.min(SIGMA_NEAR, SIGMA_WIDE);
        List<Candidate> found = new ArrayList<Candidate>();
        double bestNear = 0;
        for (int y = 2; y < fh - 2; y++) {
            int o = y * fw + 2;
            for (int x = 2; x < fw - 2; x++, o++) {
                float v = f[o];
                if (!(v >= lo)) continue;
                double d = Math.hypot(x - predX, y - predY);
                if (d <= near) bestNear = Math.max(bestNear, v);
                if (v < (d <= near ? SIGMA_NEAR : SIGMA_WIDE)) continue;
                if (!(v > f[o - 1] && v >= f[o + 1] && v > f[o - fw - 1] && v > f[o - fw] && v > f[o - fw + 1] && v >= f[o + fw - 1] && v >= f[o + fw]
                        && v >= f[o + fw + 1])) continue;
                Candidate c = measure(x, y, f, ratio);
                if (c == null) continue;
                c.chunk = ch.index;
                found.add(c);
            }
        }
        // the strongest few
        java.util.Collections.sort(found, new java.util.Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Double.compare(b.snr, a.snr);
            }
        });
        for (int i = 0; i < found.size() && i < MAX_CAND; i++) ch.cands.add(found.get(i));
        chunks.add(ch);
        while (chunks.size() > 3) chunks.remove(0);
        res.chunks++;
        res.last = ch.cands;
        res.bestNear = bestNear;
        res.still = ch.span < MOVED_SP;
        judge();
        // this chunk's stack kept for the close-up; a fresh one started
        float[] t = zLast;
        zLast = sum;
        sum = t;
        haveLast = true;
        java.util.Arrays.fill(sum, 0);
        java.util.Arrays.fill(cnt, (short) 0);
        inChunk = 0;
        ratioSum = 0;
        resetSpan();
    }

    /**
     * The stack's leftover sky taken away: what the frames' smooth sky missed adds up over a chunk (the lens's darker
     * corners curve between the blocks' middles; a bright patch of haze drifts by), and the matched filter would read a
     * small even rise as a light. Each place less the average of the {@link #TILE}-superpixel square it's in and the
     * eight round it, blended smoothly between the squares' middles: a planet's own light hardly moves that average.
     */
    private void flatten() {
        java.util.Arrays.fill(tileSum, 0);
        java.util.Arrays.fill(tileCnt, 0);
        for (int y = 0; y < fh; y++) {
            int ty = (y / TILE) * ntx, o = y * fw;
            for (int x = 0; x < fw; x++, o++) {
                float v = sum[o];
                if (v != v) continue;
                tileSum[ty + x / TILE] += v;
                tileCnt[ty + x / TILE]++;
            }
        }
        for (int ty = 0; ty < nty; ty++) {
            for (int tx = 0; tx < ntx; tx++) {
                double s = 0;
                int c = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = ty + dy;
                    if (yy < 0 || yy >= nty) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = tx + dx;
                        if (xx < 0 || xx >= ntx) continue;
                        s += tileSum[yy * ntx + xx];
                        c += tileCnt[yy * ntx + xx];
                    }
                }
                tileMean[ty * ntx + tx] = c > 0 ? (float) (s / c) : 0;
            }
        }
        for (int y = 0; y < fh; y++) {
            double fy = (y + 0.5) / TILE - 0.5;
            int y0 = Math.max(0, Math.min(nty - 1, (int) Math.floor(fy))), y1 = Math.min(nty - 1, y0 + 1);
            float wy = (float) Math.max(0, Math.min(1, fy - y0));
            int o = y * fw;
            for (int x = 0; x < fw; x++, o++) {
                float v = sum[o];
                if (v != v) continue;
                double fx = (x + 0.5) / TILE - 0.5;
                int x0 = Math.max(0, Math.min(ntx - 1, (int) Math.floor(fx))), x1 = Math.min(ntx - 1, x0 + 1);
                float wx = (float) Math.max(0, Math.min(1, fx - x0));
                float top = tileMean[y0 * ntx + x0] * (1 - wx) + tileMean[y0 * ntx + x1] * wx;
                float bot = tileMean[y1 * ntx + x0] * (1 - wx) + tileMean[y1 * ntx + x1] * wx;
                sum[o] = v - (top * (1 - wy) + bot * wy);
            }
        }
    }

    /**
     * The chunk's stack through the matched filter, four ways: on each superpixel, and half a superpixel right, down and
     * both (a point between superpixels splits its light, and a filter sitting where it is catches more of it: up to a
     * fifth more for a star); each place keeps the best of its four, in grain units. Row by row, each row's two
     * across-blurs ([1 2 1] and [1 3 3 1]) kept for the four rows the up-and-down blurs need.
     */
    private void filter(float[] f) {
        java.util.Arrays.fill(f, Float.NaN);
        float[][] h2 = new float[4][fw], h3 = new float[4][fw];
        for (int r = 0; r < Math.min(3, fh); r++) across(r, h2[r & 3], h3[r & 3]);
        float k00 = (float) (1 / (16 * KERNEL_NOISE)), k10 = (float) (1 / (32 * NOISE_HALF)), k11 = (float) (1 / (64 * NOISE_BOTH));
        for (int y = 1; y < fh - 2; y++) {
            across(y + 2, h2[(y + 2) & 3], h3[(y + 2) & 3]);
            float[] a2 = h2[(y - 1) & 3], b2 = h2[y & 3], c2 = h2[(y + 1) & 3], d2 = h2[(y + 2) & 3];
            float[] a3 = h3[(y - 1) & 3], b3 = h3[y & 3], c3 = h3[(y + 1) & 3], d3 = h3[(y + 2) & 3];
            int o = y * fw;
            for (int x = 1; x < fw - 2; x++) {
                float v00 = (a2[x] + 2 * b2[x] + c2[x]) * k00;
                if (v00 != v00) continue;
                float v10 = (a3[x] + 2 * b3[x] + c3[x]) * k10;
                float v01 = (a2[x] + 3 * b2[x] + 3 * c2[x] + d2[x]) * k10;
                float v11 = (a3[x] + 3 * b3[x] + 3 * c3[x] + d3[x]) * k11;
                float v = v00;
                if (v10 > v) v = v10;
                if (v01 > v) v = v01;
                if (v11 > v) v = v11;
                f[o + x] = v;
            }
        }
    }

    /** Row {@code y} of the stack blurred across: [1 2 1] on each superpixel, [1 3 3 1] half a superpixel right of it (NaN off the edges). */
    private void across(int y, float[] h2, float[] h3) {
        java.util.Arrays.fill(h2, Float.NaN);
        java.util.Arrays.fill(h3, Float.NaN);
        if (y < 0 || y >= fh) return;
        int o = y * fw;
        for (int x = 1; x < fw - 1; x++) {
            h2[x] = sum[o + x - 1] + 2 * sum[o + x] + sum[o + x + 1];
            if (x < fw - 2) h3[x] = sum[o + x - 1] + 3 * sum[o + x] + 3 * sum[o + x + 1] + sum[o + x + 2];
        }
    }

    /** The matched filter at (x, y) of the stack, its half-superpixel step {@code a} right and {@code b} down (0 or 1), in grain units (NaN off the edges). */
    private double phase(int x, int y, int a, int b) {
        if (x < 1 || y < 1 || x + 1 + a >= fw || y + 1 + b >= fh) return Double.NaN;
        int[] w2 = {1, 2, 1, 0}, w3 = {1, 3, 3, 1};
        int[] wx = a == 0 ? w2 : w3, wy = b == 0 ? w2 : w3;
        double acc = 0;
        for (int j = 0; j < 4; j++) {
            if (wy[j] == 0) continue;
            int row = (y - 1 + j) * fw;
            for (int i = 0; i < 4; i++) {
                if (wx[i] == 0) continue;
                acc += wy[j] * wx[i] * sum[row + x - 1 + i];
            }
        }
        double norm = (a == 0 ? 4 : 8) * (b == 0 ? 4 : 8) * (a + b == 0 ? KERNEL_NOISE : a + b == 1 ? NOISE_HALF : NOISE_BOTH);
        return acc / norm;
    }

    /** A light at (x, y) measured on the chunk's stack: where exactly, how sure, how bright, how small. */
    private Candidate measure(int x, int y, float[] f, double ratio) {
        int o = y * fw + x;
        Candidate c = new Candidate();
        c.snr = f[o];
        // which of the four filters caught it best: its place to half a superpixel
        int pa = 0, pb = 0;
        double best = phase(x, y, 0, 0);
        for (int k = 1; k < 4; k++) {
            double v = phase(x, y, k & 1, k >> 1);
            if (v > best) {
                best = v;
                pa = k & 1;
                pb = k >> 1;
            }
        }
        // then to a fraction: a parabola through it and the half-superpixel steps either side, each way
        double l = pa == 0 ? phase(x - 1, y, 1, pb) : phase(x, y, 0, pb), r = pa == 0 ? phase(x, y, 1, pb) : phase(x + 1, y, 0, pb);
        double u = pb == 0 ? phase(x, y - 1, pa, 1) : phase(x, y, pa, 0), dn = pb == 0 ? phase(x, y, pa, 1) : phase(x, y + 1, pa, 0);
        double dx = 0, dy = 0;
        if (l == l && r == r && l - 2 * best + r < 0) dx = Math.max(-0.25, Math.min(0.25, 0.25 * (l - r) / (l - 2 * best + r)));
        if (u == u && dn == dn && u - 2 * best + dn < 0) dy = Math.max(-0.25, Math.min(0.25, 0.25 * (u - dn) / (u - 2 * best + dn)));
        c.x = x + 0.5 * pa + dx;
        c.y = y + 0.5 * pb + dy;
        // its middle's light and the ring's (grain units)
        double core = 0, ring = 0;
        int nRing = 0, nCore = 0;
        double sxx = 0, syy = 0, sxy = 0, sw = 0;
        // the ring in four directions (across, up the diagonal, up, down the diagonal), each both sides of the middle
        double[] arc = new double[4];
        int[] nArc = new int[4];
        for (int j = -RING; j <= RING; j++) {
            int yy = y + j;
            if (yy < 0 || yy >= fh) continue;
            for (int i = -RING; i <= RING; i++) {
                int xx = x + i;
                if (xx < 0 || xx >= fw) continue;
                double rx = xx - c.x, ry = yy - c.y, r2 = rx * rx + ry * ry;
                if (r2 > RING * RING) continue;
                float z = sum[yy * fw + xx];
                if (z != z) continue;
                if (r2 <= CORE * CORE) {
                    core += z;
                    nCore++;
                    sxx += z * rx * rx;
                    syy += z * ry * ry;
                    sxy += z * rx * ry;
                    sw += z;
                } else {
                    ring += z;
                    nRing++;
                    double ang = Math.atan2(ry, rx);
                    if (ang < 0) ang += Math.PI;
                    int dir = (int) ((ang + Math.PI / 8) / (Math.PI / 4)) & 3;
                    arc[dir] += z;
                    nArc[dir]++;
                }
            }
        }
        c.core = core;
        c.ring = ring;
        int n = cnt[o];
        // its light in pixels' worth of sky, over the ring's (each superpixel holds a quarter of a pixel's share: two greens of four)
        double net = core - (nRing > 0 ? ring / nRing * nCore : 0);
        c.c = n > 0 ? 4 * ratio * net / Math.sqrt(n) : Double.NaN;
        c.compact = core > 0 && ring <= RING_MAX * core + 1.5 * Math.sqrt(Math.max(1, nRing));
        // a line through it: its ring's light all along one direction (a point's ring is dark all round)
        int way = 0;
        for (int d = 1; d < 4; d++) if (arc[d] > arc[way]) way = d;
        int nOther = nRing - nArc[way];
        double along = arc[way] - (nOther > 0 ? (ring - arc[way]) / nOther * nArc[way] : 0);
        c.line = nArc[way] > 0 && along > LINE_SIGMA * Math.sqrt(nArc[way]) && along > LINE_SHARE * core;
        c.compact &= !c.line;
        if (c.snr >= SHAPE_SNR && sw > 0) {
            // sharper than a point can be: a hot pixel, a cosmic ray
            float peak = sum[o];
            c.compact &= peak == peak && peak <= SHARP_MAX * core;
            // bright enough to measure its shape: how drawn out (the moments' axes) and half its light's radius
            double a = sxx / sw, b = syy / sw, h = sxy / sw;
            double tr = a + b, det = a * b - h * h, disc = Math.sqrt(Math.max(0, tr * tr / 4 - det));
            double l1 = tr / 2 + disc, l2 = Math.max(1e-3, tr / 2 - disc);
            c.moments = l1 / l2;
            c.halfPx = 2 * halfLight(c.x, c.y, core);
            c.compact &= c.moments <= MOMENT_MAX && c.halfPx >= HALF_LO && c.halfPx <= HALF_HI;
        }
        return c;
    }

    /** The radius (superpixels) holding half of {@code total} round (cx, cy). */
    private double halfLight(double cx, double cy, double total) {
        double[] rs = new double[(2 * CORE + 1) * (2 * CORE + 1)], zs = new double[rs.length];
        int n = 0;
        int x0 = (int) Math.round(cx), y0 = (int) Math.round(cy);
        for (int j = -CORE; j <= CORE; j++) {
            for (int i = -CORE; i <= CORE; i++) {
                int xx = x0 + i, yy = y0 + j;
                if (xx < 0 || yy < 0 || xx >= fw || yy >= fh) continue;
                double r = Math.hypot(xx - cx, yy - cy);
                float z = sum[yy * fw + xx];
                if (r > CORE || z != z) continue;
                rs[n] = r;
                zs[n++] = z;
            }
        }
        // out from the middle
        for (int a = 1; a < n; a++) {
            for (int b = a; b > 0 && rs[b] < rs[b - 1]; b--) {
                double t = rs[b];
                rs[b] = rs[b - 1];
                rs[b - 1] = t;
                t = zs[b];
                zs[b] = zs[b - 1];
                zs[b - 1] = t;
            }
        }
        double acc = 0;
        for (int k = 0; k < n; k++) {
            acc += zs[k];
            if (acc >= total / 2) return Math.max(0.25, rs[k]);
        }
        return CORE;
    }

    /** A light fit to be the target: small, bright as it should be, near where it should be, not under a mask. */
    private boolean fit(Candidate c) {
        if (!c.compact) return false;
        if (Math.hypot(c.x - predX, c.y - predY) > nearDeg * pxPerDeg) return false;
        if (cPred > 0 && !Double.isNaN(c.c) && (c.c < C_LO * cPred || c.c > C_HI * cPred)) return false;
        for (double[] m : masks) if (Math.hypot(c.x - m[0], c.y - m[1]) <= m[2]) return false;
        return true;
    }

    /** How far apart (superpixels) two looks {@code frames} apart may see the same thing in the sky: the same place, or as far as the gyro drifts meanwhile. */
    public static double allowed(double frames) {
        return Math.max(SAME_PLACE, DRIFT * Math.abs(frames));
    }

    private Chunk chunkOf(int index) {
        for (Chunk ch : chunks) if (ch.index == index) return ch;
        return null;
    }

    /** After a chunk: sure of something yet? (Once sure, each chunk that shows it again moves its place on.) */
    private void judge() {
        Chunk now = chunks.get(chunks.size() - 1);
        if (res.found) {
            // following it: a light again where it was, or where the gyro's drift could have carried it
            double reach = 2 * SAME_PLACE + DRIFT * Math.abs(now.mid - res.atFrame);
            Candidate best = null;
            for (Candidate c : now.cands) {
                if (c.snr < SIGMA_NEAR || !c.compact || Math.hypot(c.x - res.x, c.y - res.y) > reach) continue;
                if (best == null || c.snr > best.snr) best = c;
            }
            if (best != null) {
                res.x = best.x;
                res.y = best.y;
                res.atFrame = now.mid;
                res.snr = best.snr;
                res.c = best.c;
                res.why = "seen again: " + best;
            }
            return;
        }
        if (chunks.size() < 2) {
            res.why = "first look";
            return;
        }
        // the lights of the last three chunks fit to be it, put together by place
        List<List<Candidate>> things = new ArrayList<List<Candidate>>();
        for (Chunk ch : chunks) {
            for (Candidate c : ch.cands) {
                if (!fit(c)) continue;
                List<Candidate> join = null;
                for (int k = 0; k < things.size() && join == null; k++) {
                    for (Candidate m : things.get(k)) {
                        Chunk mc = chunkOf(m.chunk);
                        double df = mc == null ? 0 : Math.abs(mc.mid - ch.mid);
                        if (Math.hypot(m.x - c.x, m.y - c.y) <= LINK + DRIFT * df) {
                            join = things.get(k);
                            break;
                        }
                    }
                }
                if (join == null) things.add(join = new ArrayList<Candidate>());
                join.add(c);
            }
        }
        List<Candidate> sure = null;
        double sureOff = Double.MAX_VALUE;
        String why = "nothing seen twice";
        for (List<Candidate> t : things) {
            // the strongest in each chunk
            List<Candidate> per = new ArrayList<Candidate>();
            for (Candidate c : t) {
                Candidate same = null;
                for (Candidate p : per) if (p.chunk == c.chunk) same = p;
                if (same == null) per.add(c);
                else if (c.snr > same.snr) per.set(per.indexOf(same), c);
            }
            if (per.size() < 2) continue;
            boolean together = true, moved = true;
            int apart = 0;
            double cMin = Double.MAX_VALUE, cMax = 0;
            for (int a = 0; a < per.size(); a++) {
                Candidate p = per.get(a);
                Chunk pc = chunkOf(p.chunk);
                for (int b = 0; b < a; b++) {
                    Candidate q = per.get(b);
                    Chunk qc = chunkOf(q.chunk);
                    int df = pc == null || qc == null ? 0 : Math.abs(pc.mid - qc.mid);
                    together &= Math.hypot(p.x - q.x, p.y - q.y) <= allowed(df);
                    apart = Math.max(apart, df);
                }
                if (p.c > 0) {
                    cMin = Math.min(cMin, p.c);
                    cMax = Math.max(cMax, p.c);
                }
                moved &= pc != null && pc.span >= MOVED_SP;
            }
            boolean alike = cMax <= 0 || cMax <= FLUX_RATIO * cMin;
            if (!together) {
                why = "a light that moved: " + per;
                continue;
            }
            if (!alike) {
                why = "a light that changed: " + per;
                continue;
            }
            if (!moved) {
                why = "the phone too still to tell: " + per;
                continue;
            }
            if (apart < BASELINE) {
                why = "seen twice, looking once more: " + per;
                continue;
            }
            Candidate latest = per.get(0);
            for (Candidate p : per) if (p.chunk > latest.chunk) latest = p;
            double off = Math.hypot(latest.x - predX, latest.y - predY);
            if (off < sureOff) {
                sureOff = off;
                sure = per;
            }
        }
        if (sure == null) {
            res.why = why;
            return;
        }
        // its place now: the latest look's (the gyro's drift moves it on a little each chunk); its light: the looks' average
        Candidate latest = sure.get(0);
        double cs = 0, best = 0;
        int nc = 0;
        for (Candidate p : sure) {
            if (p.chunk > latest.chunk) latest = p;
            if (p.c > 0) {
                cs += p.c;
                nc++;
            }
            best = Math.max(best, p.snr);
        }
        Chunk lc = chunkOf(latest.chunk);
        res.found = true;
        res.x = latest.x;
        res.y = latest.y;
        res.atFrame = lc == null ? res.frames : lc.mid;
        res.snr = best;
        res.c = nc > 0 ? cs / nc : Double.NaN;
        res.why = "sure: " + sure;
    }

    // ------------------------------------------------------------------------------------------------
    // for the screen

    /** The Earth's turn (radians a second, against the stars). */
    public static final double EARTH_TURN = 7.2921159e-5;

    /**
     * The sky's turn over {@code seconds} as seen from latitude {@code latDeg} (3 x 3, east-north-up): everything turns
     * about the celestial pole, westward.
     */
    public static double[] skyTurn(double latDeg, double seconds) {
        double p = Math.toRadians(latDeg), a = -EARTH_TURN * seconds;
        return Rot.fromRotVec(0, a * Math.cos(p), a * Math.sin(p));
    }

    /**
     * Where the stack's superpixels fall in a frame (the 3 x 3 map {@link #add} takes) when the phone has only turned
     * between the stack's first frame and this one: the camera's bearings into the world then ({@code camToWorld0}) and
     * now ({@code camToWorldK}, both as {@link SkyWindow#cameraToEnu} gives them: x along the rows, y down the columns,
     * z out through the lens), the sky's turn meanwhile in the same world ({@code skyTurn}, or null), the lens's focal
     * length ({@code fPx}, RAW px) and the lens's middle in the frame the stack is fed ({@code cx}, {@code cy}: RAW px,
     * a pixel's middle at its index). A point fixed in the sky stays at one place in the stack.
     */
    public static double[] turnMap(double[] camToWorld0, double[] camToWorldK, double[] skyTurn, double fPx, double cx, double cy) {
        double[] r = Rot.mul(Rot.transpose(camToWorldK), skyTurn != null ? Rot.mul(skyTurn, camToWorld0) : camToWorld0);
        double[] k = {fPx, 0, cx, 0, fPx, cy, 0, 0, 1};
        double[] kInv = {1 / fPx, 0, -cx / fPx, 0, 1 / fPx, -cy / fPx, 0, 0, 1};
        double[] a = {2, 0, 0.5, 0, 2, 0.5, 0, 0, 1};
        double[] aInv = {0.5, 0, -0.25, 0, 0.5, -0.25, 0, 0, 1};
        double[] h = Rot.mul(aInv, Rot.mul(k, Rot.mul(r, Rot.mul(kInv, a))));
        double s = Math.abs(h[8]) > 1e-12 ? 1 / h[8] : 1;
        for (int i = 0; i < 9; i++) h[i] *= s;
        return h;
    }

    /** The direction (camera bearings: x along the rows, y down the columns, z out through the lens) of RAW pixel (px, py). */
    public static double[] ray(double px, double py, double fPx, double cx, double cy) {
        double x = (px - cx) / fPx, y = (py - cy) / fPx, n = Math.sqrt(x * x + y * y + 1);
        return new double[]{x / n, y / n, 1 / n};
    }

    /** Where a direction (camera bearings) falls in the frame (RAW px), or null behind the lens. */
    public static double[] pixel(double[] cam, double fPx, double cx, double cy) {
        if (cam[2] <= 1e-9) return null;
        return new double[]{cx + fPx * cam[0] / cam[2], cy + fPx * cam[1] / cam[2]};
    }

    /**
     * The last chunk's stack round (x, y) (superpixels), {@code side} a side: each place how many times the grain its
     * light is (NaN where the frames didn't reach), for a close-up; null before the first chunk is done.
     */
    public float[] closeUp(double x, double y, int side) {
        if (!haveLast) return null;
        float[] out = new float[side * side];
        int x0 = (int) Math.round(x) - side / 2, y0 = (int) Math.round(y) - side / 2;
        for (int j = 0; j < side; j++) {
            for (int i = 0; i < side; i++) {
                int xx = x0 + i, yy = y0 + j;
                out[j * side + i] = xx < 0 || yy < 0 || xx >= fw || yy >= fh ? Float.NaN : zLast[yy * fw + xx];
            }
        }
        return out;
    }

    /** A RAW frame's place (px) of a superpixel's middle. */
    public static double rawOf(double superpixel) {
        return 2 * superpixel + 0.5;
    }

    /** A RAW frame's place (px) as a superpixel's (its middle at {@link #rawOf}). */
    public static double superOf(double rawPx) {
        return (rawPx - 0.5) / 2;
    }

    /** The k-th smallest of a[0..n) (moves them about). */
    static float select(float[] a, int n, int k) {
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            float p = a[(lo + hi) >>> 1];
            int i = lo, j = hi;
            while (i <= j) {
                while (a[i] < p) i++;
                while (a[j] > p) j--;
                if (i <= j) {
                    float t = a[i];
                    a[i] = a[j];
                    a[j] = t;
                    i++;
                    j--;
                }
            }
            if (k <= j) hi = j;
            else if (k >= i) lo = i;
            else break;
        }
        return a[k];
    }
}
