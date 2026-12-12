package com.brandon.nightsky.processing;

import java.util.List;

/**
 * Line up on one bright light (3.12): with no star lock (by day, under cloud, in a bright town) the Sky Window goes by the
 * compass, and a car or a railing bends it. But a family still sees the Moon, Venus, Jupiter or a bright star. Tap the
 * one you see and the window takes the bright thing nearest the tap ({@link #REACH_DEG}), then turns its idea of where the
 * phone points so that thing's label lands where you tapped.
 * <p>
 * One light fixes two of the three ways the phone can be wrong. The third, the phone's sideways tilt (its roll), comes from
 * gravity and is already right, so the turn keeps it: a turn about the screen's sideways axis puts the light at its true
 * height, then a turn about the straight-up axis puts it at its true compass direction. (The shortest turn from the tap
 * to the light would roll the picture round it, a little for every degree it moves, and labels far from the light would
 * slide off.) The fix holds until the gyro could have drifted {@link #DRIFT_DEG}.
 */
public final class LineUp {
    private LineUp() {}

    /** Bright enough to line up on: stars brighter than this, planets this bright or brighter (magnitudes). */
    public static final double STAR_MAG = 1.5, PLANET_MAG = 2.0;
    /** The tap must be within this of a bright thing's label (degrees). */
    public static final double REACH_DEG = 15;
    /** The fix holds until the gyro could have drifted this far (degrees). */
    public static final double DRIFT_DEG = 0.5;
    /**
     * How fast the gyro is taken to drift: degrees a minute, and degrees for each degree the phone turns. Estimates for a
     * phone's fused gyro, not measured on the Pixel: held still, a fix lasts five minutes.
     */
    public static final double DRIFT_PER_MIN = 0.1, DRIFT_PER_TURN = 0.002;

    /** A fix: the turn (east-north-up, applied before the phone's frame) and how far off the compass and the tilt were. */
    public static final class Turn {
        public final double[] R;
        /** The turn about the vertical (degrees; positive: the labels move anticlockwise seen from above) and the tilt's. */
        public final double headingDeg, tiltDeg;

        Turn(double[] r, double headingDeg, double tiltDeg) {
            R = r;
            this.headingDeg = headingDeg;
            this.tiltDeg = tiltDeg;
        }
    }

    /** The Moon, a planet you see by eye (Mercury to Saturn) at magnitude 2 or brighter, a star brighter than 1.5; up. */
    public static boolean bright(SkyWindow.Item it) {
        if (it == null || it.enu == null || it.altDeg < -2) return false;
        switch (it.kind) {
            case MOON:
                return true;
            case PLANET:
                return it.planet >= 0 && it.planet <= 4 && !(it.mag > PLANET_MAG);
            case STAR:
                return it.mag < STAR_MAG;
            default:
                return false;
        }
    }

    /** The bright thing nearest a tapped direction (east-north-up), within {@link #REACH_DEG}; null if none is. */
    public static SkyWindow.Item nearest(List<SkyWindow.Item> items, double[] tap) {
        SkyWindow.Item best = null;
        double bestDeg = REACH_DEG;
        for (SkyWindow.Item it : items) {
            if (!bright(it)) continue;
            double d = Astro.sep(tap, it.enu) / Astro.DEG;
            if (d <= bestDeg) {
                bestDeg = d;
                best = it;
            }
        }
        return best;
    }

    /**
     * The turn that carries the tapped direction {@code tap} (east-north-up, through the phone's frame {@code viewToEnu}
     * as it is) onto where the thing truly is ({@code truth}), keeping the screen's sideways axis at its height: first
     * about that axis (the tilt), then about the vertical (the compass). The new frame is {@code R × viewToEnu}. null when
     * no tilt reaches the thing's height (the screen's sideways axis close to upright, the phone on its side).
     */
    public static Turn correction(double[] viewToEnu, double[] tap, double[] truth) {
        double[] d = unit(tap), e = unit(truth);
        double[] x = unit(new double[]{viewToEnu[0], viewToEnu[3], viewToEnu[6]});
        // the height after a turn of t about x: A cos t + B sin t + K (Rodrigues' formula's up part)
        double xd = dot(x, d);
        double a = d[2] - x[2] * xd, b = cross(x, d)[2], k = x[2] * xd;
        double r = Math.hypot(a, b);
        if (r < 1e-6) return null;
        double q = (e[2] - k) / r;
        if (Math.abs(q) > 1) return null;
        double phi = Math.atan2(b, a), w = Math.acos(q);
        double t1 = wrapRad(phi + w), t2 = wrapRad(phi - w), t = Math.abs(t1) <= Math.abs(t2) ? t1 : t2;
        double[] rx = about(x, t);
        double[] d2 = new double[3];
        Rot.apply(rx, d[0], d[1], d[2], d2);
        // then about the vertical, from the turned tap's compass direction to the thing's
        double turn = Math.atan2(d2[0] * e[1] - d2[1] * e[0], d2[0] * e[0] + d2[1] * e[1]);
        double c = Math.cos(turn), s = Math.sin(turn);
        double[] rz = {c, -s, 0, s, c, 0, 0, 0, 1};
        return new Turn(Rot.mul(rz, rx), Math.toDegrees(turn), Math.toDegrees(t));
    }

    /** How far the gyro may have drifted (degrees) after a fix held this long with the phone turned this far. */
    public static double drift(long heldMs, double turnedDeg) {
        return DRIFT_PER_MIN * heldMs / 60_000.0 + DRIFT_PER_TURN * turnedDeg;
    }

    /** Whether a fix still holds. */
    public static boolean holds(long heldMs, double turnedDeg) {
        return drift(heldMs, turnedDeg) < DRIFT_DEG;
    }

    /** A turn of {@code t} radians about the unit axis {@code k} (Rodrigues), row-major. */
    static double[] about(double[] k, double t) {
        double c = Math.cos(t), s = Math.sin(t), v = 1 - c;
        return new double[]{
                c + k[0] * k[0] * v, k[0] * k[1] * v - k[2] * s, k[0] * k[2] * v + k[1] * s,
                k[1] * k[0] * v + k[2] * s, c + k[1] * k[1] * v, k[1] * k[2] * v - k[0] * s,
                k[2] * k[0] * v - k[1] * s, k[2] * k[1] * v + k[0] * s, c + k[2] * k[2] * v};
    }

    static double[] unit(double[] v) {
        double n = Math.sqrt(dot(v, v));
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double wrapRad(double t) {
        while (t > Math.PI) t -= 2 * Math.PI;
        while (t < -Math.PI) t += 2 * Math.PI;
        return t;
    }
}
