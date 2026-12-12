package com.brandon.nightsky.processing;

/**
 * Words on a saved picture that never run off its edge (3.12). 3.11 made {@code CanvasPainter.fit} for four tools; here
 * is the same rule where both the app's pictures and the tests can use it: a caption is made smaller, never larger, until
 * it fits the room it has, and a label beside a mark goes to the mark's other side when there's no room after it.
 * Every picture with words that change (a name, a number, a date) lays them out with these, so the longest a tool can
 * write still fits; sim/CaptionTest tries each with the longest words it can get.
 */
public final class Captions {
    private Captions() {
    }

    /** How wide words come out at a text size (px): Android's Paint in the app, AWT's letters in the tests. */
    public interface Width {
        float of(String s, float size);
    }

    /**
     * The text size, never larger than {@code size}, at which {@code s} fits in {@code room} px. Measured again at each
     * size, as the letters' widths don't shrink quite in step (3.11's rule: at most 8 tries, each a hair under the room).
     */
    public static float fit(Width w, String s, float size, float room) {
        if (s == null || s.isEmpty() || !(room > 0) || !(size > 0)) return size;
        for (int k = 0; k < 8; k++) {
            float wide = w.of(s, size);
            if (wide <= room) break;
            size = size * room / wide * 0.99f;
        }
        return size;
    }

    /** {@link #fit(Width, String, float, float)} with a picture's own letters. */
    public static float fit(final Painter p, String s, float size, final boolean bold, float room) {
        return fit(new Width() {
            @Override
            public float of(String t, float sz) {
                return p.width(t, sz, bold);
            }
        }, s, size, room);
    }

    /** {@code s} with its left end at (x, y), made smaller if it needs to be to fit in {@code room} px; the size it took. */
    public static float line(Painter p, String s, float x, float y, float size, boolean bold, int argb, float room) {
        float f = fit(p, s, size, bold, room);
        p.text(s, x, y, f, bold, argb);
        return f;
    }

    /** {@code s} centred on {@code cx}, made smaller if it needs to be to fit in {@code room} px; the size it took. */
    public static float centred(Painter p, String s, float cx, float y, float size, boolean bold, int argb, float room) {
        float f = fit(p, s, size, bold, room);
        p.text(s, cx - p.width(s, f, bold) / 2, y, f, bold, argb);
        return f;
    }

    /**
     * Where a label {@code wide} px across starts beside a mark at {@code x} on a picture {@code pictureW} px wide: after
     * the mark, {@code gap} px off, if it ends {@code pad} px or more inside the right edge; else before it, ending
     * {@code gap} px short of it; never starting nearer the left edge than {@code pad}.
     */
    public static float beside(float x, float gap, float wide, float pictureW, float pad) {
        float after = x + gap;
        if (after + wide <= pictureW - pad) return after;
        float before = x - gap - wide;
        return Math.max(pad, Math.min(before, pictureW - pad - wide));
    }
}
