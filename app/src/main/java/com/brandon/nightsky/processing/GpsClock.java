package com.brandon.nightsky.processing;

import java.util.Arrays;
import java.util.Locale;

/**
 * The phone's clock checked against GPS time (3.5, the Sky tab).
 * <p>
 * A GPS fix carries the time the satellites gave it, good to a few thousandths of a second. The phone's own clock is set
 * over the network and can be off by a fraction of a second, or by seconds when it hasn't been set for a while. The stars
 * don't mind, but the space station does: it moves 7.7 km in a second, so a clock half a second off draws it 4 km from
 * where it really is, half a degree when it's overhead.
 * <p>
 * Each fix gives one reading: its GPS time against what the phone's clock said at the moment the fix was taken (from the
 * fix's elapsed-realtime stamp, so how long the fix took to be handed over doesn't count). The median of the last
 * readings is the correction. A reading more than {@link #MAX_MS} off isn't believed; one from a provider that stamps its
 * fixes with the phone's own clock reads 0, which does no harm.
 * <p>
 * A phone whose GPS doesn't say when on the realtime clock its fix was taken (only when it was handed over) gives
 * readings late by however long the handing over took, a few tenths of a second: its clock is then kept {@link #rough},
 * and its correction used only when the phone's clock is a second or more off, where the lateness doesn't matter.
 */
public final class GpsClock {
    /** Readings further off than this aren't believed (ms). */
    public static final long MAX_MS = 120_000;
    /** Readings before the correction is used. */
    public static final int NEED = 3;
    /** Within this the phone's clock is right (ms). */
    public static final long RIGHT_MS = 50;
    /** A rough clock's correction is used only past this (ms). */
    public static final long ROUGH_MS = 1000;
    private static final int KEEP = 15;
    private final double[] got = new double[KEEP];
    private int n, next;
    /** Readings from fixes stamped when they were handed over, not when they were taken. */
    public final boolean rough;

    /** A clock checked by fixes stamped when they were taken. */
    public GpsClock() {
        this(false);
    }

    public GpsClock(boolean rough) {
        this.rough = rough;
    }

    /**
     * One fix: its GPS time ({@code fixUtcMs}) and elapsed-realtime stamp ({@code fixElapsedNs}), with the phone's clock
     * ({@code wallNowMs}) and elapsed realtime ({@code elapsedNowNs}) read together now. False if it isn't believed.
     */
    public synchronized boolean add(long fixUtcMs, long fixElapsedNs, long wallNowMs, long elapsedNowNs) {
        if (fixUtcMs <= 0 || fixElapsedNs <= 0 || fixElapsedNs > elapsedNowNs + 1_000_000_000L) return false;
        double wallAtFix = wallNowMs - (elapsedNowNs - fixElapsedNs) / 1e6;
        double off = fixUtcMs - wallAtFix;
        if (Math.abs(off) > MAX_MS) return false;
        got[next] = off;
        next = (next + 1) % KEEP;
        if (n < KEEP) n++;
        return true;
    }

    /** Whether enough fixes have come to trust the correction. */
    public synchronized boolean known() {
        return n >= NEED;
    }

    public synchronized int readings() {
        return n;
    }

    /**
     * What to add to the phone's clock for GPS time (ms; positive: the phone's clock is behind); 0 until known, and for a
     * rough clock 0 while it's within {@link #ROUGH_MS}.
     */
    public synchronized long offsetMs() {
        long m = measuredMs();
        return rough && Math.abs(m) < ROUGH_MS ? 0 : m;
    }

    /** The readings' median (ms), used or not; 0 until known. */
    public synchronized long measuredMs() {
        if (n < NEED) return 0;
        double[] a = Arrays.copyOf(got, n);
        Arrays.sort(a);
        double m = n % 2 == 1 ? a[n / 2] : (a[n / 2 - 1] + a[n / 2]) / 2;
        return Math.round(m);
    }

    /**
     * "the phone's clock matches GPS time (within 0.05 s)", "the phone's clock is 0.4 s slow: the window keeps GPS time"
     * (a rough clock: "the phone's clock is within a second of GPS time"); "" until known.
     */
    public String words() {
        if (!known()) return "";
        long o = offsetMs();
        if (rough && o == 0) return "the phone's clock is within a second of GPS time";
        if (Math.abs(o) < RIGHT_MS) return "the phone's clock matches GPS time (within 0.05 s)";
        return String.format(Locale.US, "the phone's clock is %s %s: the window keeps GPS time", seconds(Math.abs(o)), o > 0 ? "slow" : "fast");
    }

    /** For the top of the window: "clock right to 0.05 s", "clock 0.4 s slow, fixed", "clock within 1 s"; "" until known. */
    public String shortWords() {
        if (!known()) return "";
        long o = offsetMs();
        if (rough && o == 0) return "clock within 1 s";
        if (Math.abs(o) < RIGHT_MS) return "clock right to 0.05 s";
        return String.format(Locale.US, "clock %s %s, fixed", seconds(Math.abs(o)), o > 0 ? "slow" : "fast");
    }

    /** "0.4 s", "12 s", "2 min 5 s". */
    public static String seconds(long ms) {
        if (ms < 10_000) return String.format(Locale.US, "%.1f s", ms / 1000.0).replace(".0 s", " s");
        long s = Math.round(ms / 1000.0);
        if (s < 60) return s + " s";
        return s / 60 + " min " + s % 60 + " s";
    }
}
