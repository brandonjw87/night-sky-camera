package com.brandon.nightsky;

import android.app.Activity;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.SessionSky;

import java.util.Properties;

/** 3.12 Comet: from the Sky Window's comet, or the Tonight card's, to the Photos tab with the Comet preset chosen. */
final class CometShot {
    /** The Sky Window's button for a comet (its card's, and Find's when it's in the 5x camera's frame). */
    static final String BUTTON = "Photograph it with the Comet preset";
    /** The Tonight card's. */
    static final String USE = "Use the Comet preset";
    /** The preset's id ({@code Preset.COMET}). */
    static final String ID = "comet";

    private CometShot() {
    }

    /** Whether to offer the Comet preset on the Tonight card: it's there and isn't the one chosen. */
    static boolean offer(Prefs prefs) {
        return Presets.find(prefs, ID) != null && !ID.equals(prefs.preset());
    }

    /** Chooses the Comet preset (if it's there). */
    static void pick(Prefs prefs) {
        Preset p = Presets.find(prefs, ID);
        if (p != null) Presets.pick(prefs, p, true);
    }

    // ------------------------------------------------------------------------------------------------
    // the session

    /** Frames of 4 s at most: aimed low, where the sky crosses the frame fastest. */
    static final long FRAME_NS = 4_000_000_000L;
    static final String FRAME_WHY = "The Comet preset: frames of 4 s at most, aimed low";
    /** What the Photos tab says while it waits for the phone to be put in place. */
    static final String PLACE_TITLE = "Prop the phone, aimed at the comet";
    static final String PLACE_TEXT = "Point the back camera where the Sky tab's Find shows the comet, and lean the phone on something "
            + "steady or put it on a tripod. It starts by itself once the phone is still.";

    /** The Photos tab's words under Start while the Comet preset is chosen. */
    static final String START_HINT = "Tap Start, then prop the phone or put it on a tripod, the back camera aimed at the comet "
            + "(the Sky tab's Find shows where). Once it's still, it checks the sky, then starts by itself. It beeps when it's done.";

    /** A session with the Comet preset (not a rehearsal, a plan's or a sky reading): propped and aimed, any way up. */
    static boolean aimed(SessionController.Settings s) {
        return s != null && Preset.COMET.equals(s.presetId) && !s.trails && !s.rehearsal && !s.scheduled && !s.readingOnly;
    }

    /**
     * Where a Comet preset session's camera was aimed: the brightest comet worth looking for (magnitude 9 or brighter) at
     * the session's time (J2000); null for any other session, or with no comet about.
     */
    /** A session taken with the Comet preset (its properties), comet or not: the phone propped and aimed. */
    static boolean aimed(Properties props) {
        return props != null && Preset.COMET.equals(props.getProperty("preset.id", ""));
    }

    static double[] aimAxis(Properties props, SessionSky sk) {
        if (!aimed(props)) return null;
        long ms = sk != null && sk.clockValid ? sk.clockWallMs : System.currentTimeMillis();
        double jdTt = Astro.jdTt(Astro.jdUtc(ms));
        Comets.Seen best = null;
        for (Comets.Comet c : Comets.all()) {
            Comets.Seen s = Comets.seen(c, jdTt);
            if (s.mag <= 9 && (best == null || s.mag < best.mag)) best = s;
        }
        return best == null ? null : best.dir;
    }

    /** The Comet preset chosen, and the Photos tab opened. */
    static void open(Activity a, String comet) {
        pick(new Prefs(a));
        Tabs.open(a, Tabs.PHOTOS);
    }
}
