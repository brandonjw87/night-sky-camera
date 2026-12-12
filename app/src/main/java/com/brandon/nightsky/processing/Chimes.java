package com.brandon.nightsky.processing;

/**
 * Sky Hunt's sounds (3.6), made from sums rather than recordings: a bell-like note is a few of its overtones dying away
 * at their own speeds (a struck metal bar's are at 1, 2.76 and 5.4 times the note, the higher ones fading faster, which
 * is why a glockenspiel sounds bright then sweet), and each sound is a few such notes one after another. 16-bit mono
 * samples at {@link #RATE}, ready for the speaker.
 */
public final class Chimes {
    private Chimes() {}

    public static final int RATE = 44100;
    /** The loudest a sound gets (of 32767): loud enough outdoors, short of the speaker's harshest. */
    static final double PEAK = 0.55 * 32767;

    /** The sounds: a catch again, a new card, a mission done, a badge, a new rank (or all of tonight's missions). */
    public static final int CATCH = 0, NEW_CARD = 1, MISSION = 2, BADGE = 3, RANK = 4;
    /** foils (3.11): a card caught in a rare sky, a foil: a shimmer. */
    public static final int FOIL = 5;

    /** A note's pitch (Hz) from its number of semitones above the A below middle C... in plain terms: A4 = 440 Hz. */
    public static double hz(int semitonesFromA4) {
        return 440 * Math.pow(2, semitonesFromA4 / 12.0);
    }

    // note numbers from A4
    static final int C5 = 3, E5 = 7, G5 = 10, C6 = 15, D6 = 17, E6 = 19, G6 = 22, A6 = 24, B6 = 26, C7 = 27, D7 = 29, E7 = 31, G7 = 34, C8 = 39;

    /** One of the sounds above, as samples. */
    public static short[] sound(int which) {
        switch (which) {
            case NEW_CARD:
                // a rising major chord, the last note held
                return notes(new int[]{C6, E6, G6, C7}, new double[]{0, 0.07, 0.14, 0.21}, new double[]{0.35, 0.35, 0.35, 0.7}, 0.9);
            case MISSION:
                // "ta-da"
                return notes(new int[]{G5, C6, E6}, new double[]{0, 0.11, 0.11}, new double[]{0.25, 0.6, 0.6}, 0.85);
            case BADGE:
                // a sparkle: a quick run up high
                return notes(new int[]{C7, D7, E7, G7, C8}, new double[]{0, 0.045, 0.09, 0.135, 0.18}, new double[]{0.25, 0.25, 0.25, 0.3, 0.6}, 0.7);
            case RANK:
                // a fanfare: up the chord, then the top held over the chord
                return notes(new int[]{C5, E5, G5, C6, E6, G6, C7}, new double[]{0, 0.12, 0.24, 0.36, 0.52, 0.52, 0.52},
                        new double[]{0.3, 0.3, 0.3, 0.4, 1.1, 1.1, 1.1}, 1.0);
            case FOIL:
                // foils (3.11): a shimmer, a quick ripple of high notes up and back down, all ringing together
                return notes(new int[]{C7, E7, G7, C8, G7, E7, C8}, new double[]{0, 0.04, 0.08, 0.12, 0.2, 0.26, 0.34},
                        new double[]{0.5, 0.5, 0.5, 0.6, 0.5, 0.5, 0.9}, 0.75);
            default:
                // a catch again: ding-ding
                return notes(new int[]{E6, B6}, new double[]{0, 0.09}, new double[]{0.3, 0.45}, 0.8);
        }
    }

    /**
     * Notes {@code n} (semitones from A4) starting at {@code at} (seconds), each ringing about {@code len} seconds, mixed
     * and scaled so the loudest moment is {@link #PEAK} times {@code level}.
     */
    public static short[] notes(int[] n, double[] at, double[] len, double level) {
        double end = 0;
        for (int i = 0; i < n.length; i++) end = Math.max(end, at[i] + len[i]);
        int total = (int) Math.ceil((end + 0.02) * RATE);
        double[] mix = new double[total];
        for (int i = 0; i < n.length; i++) bell(mix, (int) Math.round(at[i] * RATE), hz(n[i]), len[i]);
        double peak = 1e-9;
        for (double v : mix) peak = Math.max(peak, Math.abs(v));
        double k = PEAK * level / peak;
        short[] out = new short[total];
        for (int i = 0; i < total; i++) out[i] = (short) Math.round(Math.max(-32767, Math.min(32767, mix[i] * k)));
        // no click at the very end
        int fade = Math.min(total, RATE / 100);
        for (int i = 0; i < fade; i++) out[total - 1 - i] = (short) Math.round(out[total - 1 - i] * (i / (double) fade));
        return out;
    }

    /** A struck bar's note added into {@code mix} from sample {@code from}: its overtones, each dying away. */
    static void bell(double[] mix, int from, double f, double len) {
        double[] ratio = {1, 2.76, 5.4}, amp = {1, 0.45, 0.18}, decay = {len / 4.6, len / 7.5, len / 12};
        int n = (int) Math.min(mix.length - from, Math.ceil(len * RATE));
        int attack = RATE / 500;
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE, v = 0;
            for (int h = 0; h < ratio.length; h++) {
                double fh = f * ratio[h];
                if (fh > RATE * 0.45) continue;
                v += amp[h] * Math.exp(-t / decay[h]) * Math.sin(2 * Math.PI * fh * t);
            }
            // a soft start (2 ms), so the strike doesn't click
            if (i < attack) v *= i / (double) attack;
            mix[from + i] += v;
        }
    }

    /** Which sound a catch makes: the biggest thing it earned. */
    public static int forCatch(SkyHunt.Outcome o) {
        if (!o.rankUp.isEmpty() || o.allMissions) return RANK;
        if (!o.badges.isEmpty()) return BADGE;
        if (o.foil != null) return FOIL; // foils (3.11)
        if (!o.missions.isEmpty()) return MISSION;
        if (o.fresh || o.phaseFresh || o.lockUpgrade) return NEW_CARD;
        return CATCH;
    }
}
