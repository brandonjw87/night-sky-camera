package com.brandon.nightsky.processing;

import java.nio.ShortBuffer;
import java.util.Arrays;

/**
 * Keeping the 5x telephoto safe from the Sun (3.7). Through a proper solar filter (density 5: a hundred-thousandth of
 * the light through) the Sun is about as bright as the full Moon, so its disk sits well inside the sensor's range at
 * the camera's shortest exposure; without one (or through sunglasses, or a torn film) it is thousands of times too
 * bright and its whole disk is burnt white even then. So a frame at the shortest exposure with at least
 * {@link #DISK_SHARE} of a Sun's disk at the white level means the bare Sun: the camera is closed at once.
 * <p>
 * The burnt-white share is counted on a grid of {@link #CLIP_SAMPLES} samples of one green plane, 14 pixels apart on the
 * 5x's 12-megapixel frame, so the Sun's disk (about 115 pixels across there) covers fifty or so of them and a few
 * moving across its edge as the hand shakes can't decide it. (The sky's level for Venus by day needs only a sparse look.)
 */
public final class SunSafety {
    private SunSafety() {}

    /** The share of a Sun's disk that must be burnt white at the shortest exposure to mean no filter. */
    public static final double DISK_SHARE = 0.4;
    /** How near the white level a sample counts as burnt white (share of the range). */
    static final double WHITE = 0.97;
    /** The samples the burnt-white share is counted on. */
    public static final int CLIP_SAMPLES = 65536;

    /** The share of a frame burnt white, on a grid of about {@code samples} samples of one green plane (no sorting: every frame can afford it). */
    public static double clipped(ShortBuffer raw, int rowStride, int w, int h, SensorSpec spec, int samples) {
        int gp = MoonFinder.greenPlane(spec), gx = gp & 1, gy = gp >> 1;
        float black = spec.black[gp];
        float t = (float) (black + WHITE * Math.max(1, spec.white - black));
        int step = Math.max(2, ((int) Math.sqrt((double) w * h / samples)) & ~1);
        int m = 0, clipped = 0;
        for (int y = gy; y < h; y += step) {
            int row = y * rowStride;
            for (int x = gx; x < w; x += step) {
                if ((raw.get(row + x) & 0xffff) >= t) clipped++;
                m++;
            }
        }
        return m == 0 ? 0 : clipped / (double) m;
    }

    /** A sparse look at a RAW frame: {its green median and the share of samples at the white level (shares of the range), the samples' spacing (px)}. */
    public static double[] look(ShortBuffer raw, int rowStride, int w, int h, SensorSpec spec) {
        int gp = MoonFinder.greenPlane(spec), gx = gp & 1, gy = gp >> 1;
        float black = spec.black[gp], range = Math.max(1, spec.white - black);
        int step = Math.max(2, ((int) Math.sqrt((double) w * h / 4096.0)) & ~1);
        float[] s = new float[(w / step + 1) * (h / step + 1)];
        int m = 0, clipped = 0;
        for (int y = gy; y < h; y += step) {
            for (int x = gx; x < w; x += step) {
                float v = ((raw.get(y * rowStride + x) & 0xffff) - black) / range;
                if (v >= WHITE) clipped++;
                s[m++] = v;
            }
        }
        if (m == 0) return new double[]{0, 0, step};
        Arrays.sort(s, 0, m);
        return new double[]{s[m / 2], clipped / (double) m, step};
    }

    /**
     * Whether {@code clippedShare} of a {@code w} x {@code h} frame burnt white means the bare Sun, for a Sun
     * {@code sunRadiusPx} across (NaN: unknown, taken as 60 px, the 5x's).
     */
    public static boolean bareSun(double clippedShare, int w, int h, double sunRadiusPx) {
        double r = Double.isNaN(sunRadiusPx) || sunRadiusPx <= 0 ? 60 : sunRadiusPx;
        double disk = Math.PI * r * r / ((double) w * h);
        return clippedShare >= DISK_SHARE * Math.min(disk, 0.25);
    }
}
