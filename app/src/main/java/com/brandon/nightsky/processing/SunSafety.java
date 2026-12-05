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
 * The frame is looked at sparsely (a thousand or so samples of one green plane), which is plenty for a disk that
 * covers a thousandth of the frame or more: the Sun on the 5x is about 120 pixels across.
 */
public final class SunSafety {
    private SunSafety() {}

    /** The share of a Sun's disk that must be burnt white at the shortest exposure to mean no filter. */
    public static final double DISK_SHARE = 0.4;
    /** How near the white level a sample counts as burnt white (share of the range). */
    static final double WHITE = 0.97;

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
