package com.brandon.nightsky;

import android.os.SystemClock;

/**
 * How far off the phone's compass was when something last showed it (3.7): the Sun in the Halo Hunter's picture or the
 * Sky tab's, or Venus found on the 5x. Kept for a few minutes, for the screens that point by the rotation sensor alone
 * (Venus in daylight), as a turn added to every azimuth the sensor gives. The compass drifts as the phone moves about
 * and near metal, so an old one is dropped.
 */
final class CompassFix {
    /** How long a correction is trusted (ms of uptime). */
    static final long TRUST_MS = 10 * 60_000L;

    private static double headingDeg = Double.NaN;
    private static long atMs;
    private static String by = "";

    private CompassFix() {}

    /** The rotation sensor's azimuths are {@code deg} short of the truth (clockwise positive), as {@code what} showed. */
    static synchronized void set(double deg, String what) {
        if (Double.isNaN(deg) || Double.isInfinite(deg)) return;
        headingDeg = deg;
        atMs = SystemClock.elapsedRealtime();
        by = what;
    }

    /** The correction (degrees), or NaN if there's none recent. */
    static synchronized double get() {
        return atMs > 0 && SystemClock.elapsedRealtime() - atMs < TRUST_MS ? headingDeg : Double.NaN;
    }

    /** What set it ("the Sun", "Venus"), or "" if there's none recent. */
    static synchronized String by() {
        return Double.isNaN(get()) ? "" : by;
    }
}
