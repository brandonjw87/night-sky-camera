package com.brandon.nightsky;

import android.app.Activity;

import com.brandon.nightsky.processing.Preset;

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

    /** The Comet preset chosen, and the Photos tab opened. */
    static void open(Activity a, String comet) {
        pick(new Prefs(a));
        Tabs.open(a, Tabs.PHOTOS);
    }
}
