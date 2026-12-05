package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.SunGeo;

/**
 * A simulated Sun through a solar filter (3.7, the Sunshot), as the Pixel's 5x telephoto would see it: the disk turned as
 * {@link SunGeo} says (its pole's tilt P and B0), darker towards its edge as the real one is (limb darkening, more in
 * blue than in red), and sunspots at given places on it: each a dark umbra inside a grey penumbra, squeezed as it nears
 * the limb because it lies flat on the turning globe. Taken by {@link MoonSim}'s camera (the same lens, shake, Bayer
 * filter and noise as the Moonshot's tests), through an orange filter like eclipse glasses' black polymer.
 */
public final class SunSim {
    private SunSim() {}

    /** The filter's colour (the light through it, green = 1). */
    static final double[] TINT = {1.0, 0.78, 0.52};
    /** Limb darkening's linear coefficient in each colour (stronger in blue). */
    static final double[] U = {0.50, 0.60, 0.72};

    /**
     * The Sun at {@code v}, its picture's up at {@code upPa}, {@code arcsecPerPx} on the sensor, drawn {@code os} samples a
     * pixel, with {@code spots}: {latitude, central meridian distance (west +), umbra radius, penumbra radius} (degrees on
     * the Sun).
     */
    public static MoonSim make(final SunGeo.View v, final double upPa, double arcsecPerPx, int os, final double[][] spots) {
        double rPx = v.radius * 3600 / arcsecPerPx;
        return new MoonSim(rPx, upPa, os, arcsecPerPx, new MoonSim.Face() {
            @Override
            public float[][] draw(int T, double scale) {
                float[][] out = new float[3][T * T];
                double phi = v.p - upPa, bb = Math.toRadians(v.b0);
                double half = T / 2.0;
                double[][] sv = new double[spots == null ? 0 : spots.length][];
                for (int k = 0; k < sv.length; k++) {
                    double la = Math.toRadians(spots[k][0]), lo = Math.toRadians(spots[k][1]);
                    sv[k] = new double[]{Math.cos(la) * Math.sin(lo), Math.sin(la), Math.cos(la) * Math.cos(lo)};
                }
                for (int j = 0; j < T; j++) {
                    for (int i = 0; i < T; i++) {
                        double u = (i - half + 0.5) / scale, w = -(j - half + 0.5) / scale;
                        double rr = u * u + w * w;
                        if (rr >= 1) continue;
                        double[] xy = MoonGeo.turn(u, w, -phi);
                        double x = xy[0], y = xy[1], z = Math.sqrt(Math.max(0, 1 - x * x - y * y));
                        // to the Sun's own frame (its pole up, the central meridian at z)
                        double sy = y * Math.cos(bb) + z * Math.sin(bb), sz = -y * Math.sin(bb) + z * Math.cos(bb);
                        double mu = z;
                        double f = 1;
                        for (int k = 0; k < sv.length; k++) {
                            double c = x * sv[k][0] + sy * sv[k][1] + sz * sv[k][2];
                            double d = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, c))));
                            double um = spots[k][2], pen = spots[k][3];
                            if (d > pen + 0.3) continue;
                            // soft edges a tenth of a degree wide
                            double inPen = smooth((pen - d) / 0.12), inUm = smooth((um - d) / 0.08);
                            double s = 1 - 0.28 * inPen - 0.50 * inUm;
                            f = Math.min(f, s);
                        }
                        int k0 = j * T + i;
                        for (int c = 0; c < 3; c++) out[c][k0] = (float) (TINT[c] * (1 - U[c] * (1 - mu)) * f);
                    }
                }
                return out;
            }
        });
    }

    static double smooth(double t) {
        if (t <= -1) return 0;
        if (t >= 1) return 1;
        return 0.5 + 0.5 * Math.sin(t * Math.PI / 2);
    }
}
