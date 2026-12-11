package com.brandon.nightsky;

import android.app.Activity;

/** 3.12 Comet: from the Sky Window's comet to the Photos tab, ready to photograph it. */
final class CometShot {
    /** The Sky Window's button for a comet (its card's, and Find's when it's in the 5x camera's frame). */
    static final String BUTTON = "Photograph it with the Comet preset";

    private CometShot() {
    }

    /** Opens the Photos tab. */
    static void open(Activity a, String comet) {
        Tabs.open(a, Tabs.PHOTOS);
    }
}
