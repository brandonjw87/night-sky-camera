package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Captions;
import com.brandon.nightsky.processing.JupiterLook;
import com.brandon.nightsky.processing.LightCurve;
import com.brandon.nightsky.processing.MeteorReel;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.Painter;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SunLook;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 3.12 captions fit: words on a saved picture never run off it. The rule (processing's Captions, which the app's
 * CanvasPainter.fit uses for every Snap, the Sunset Lab, the spin movie, Meteor Watch's chart, the Sky Window's
 * picture and the videos) measured with real letters, a label beside a mark near the edge, and the pictures drawn
 * through a Painter (the Moonshot, Jupiter, the Demon Star's light curve, the meteor reel, the shower picture, the
 * Sunshot) each given the longest words it can get, on a wide picture and a narrow one.
 */
public class CaptionTest {
    static int failed = 0;

    /** The longest words a picture can get: long strings with no place in them, big numbers, the widest letters. */
    static final String[] WORST = {
            "Wednesday, September 30, 2026 · 11:59 PM · the Alpha Monocerotids at their very best",
            "999,999,999 km · 88,888 meteors · 100% lit · magnitude -26.74 · 359.9° · 1,000,000×",
            "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWW",
            "Altocumulus stratiformis perlucidus translucidus undulatus · 8 oktas · cyanometer 53",
    };

    public static void main(String[] args) {
        rule();
        beside();
        pictures();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    /** The rule: fits its room, never larger, untouched when it already fits, and no smaller than it needs to be. */
    static void rule() {
        System.out.println("== the rule, measured with real letters");
        Painter p = new AwtPainter(new int[16 * 16], 16, 16);
        List<String> words = new ArrayList<String>(Arrays.asList(WORST));
        words.add("Sun");
        words.add("Rainbow Lab · Dec 12, 2026 10:42 PM");
        int n = 0, over = 0, larger = 0, touched = 0, loose = 0;
        String worst = "";
        for (String s : words) {
            for (boolean bold : new boolean[]{false, true}) {
                for (float size : new float[]{12, 20, 34, 62, 120}) {
                    for (float room : new float[]{60, 150, 400, 1000, 3000}) {
                        n++;
                        float f = Captions.fit(p, s, size, bold, room), wide = p.width(s, f, bold);
                        boolean fitted = p.width(s, size, bold) <= room;
                        if (wide > room + 0.01f) {
                            over++;
                            worst = String.format(Locale.US, "\"%s\" at %.0f in %.0f: %.1f px", s.substring(0, Math.min(12, s.length())), size, room, wide);
                        }
                        if (f > size) larger++;
                        if (fitted && f != size) touched++;
                        if (!fitted && wide < 0.9f * room) loose++;
                    }
                }
            }
        }
        check(n + " captions, each within its room", over == 0, worst);
        check("  never made larger", larger == 0, larger + "");
        check("  left as they were when they fit", touched == 0, touched + "");
        check("  and made no smaller than they need (90% of the room or more)", loose == 0, loose + "");
        Captions.Width w = new Captions.Width() {
            @Override
            public float of(String s, float size) {
                return s.length() * size * 0.5f;
            }
        };
        check("  nothing to fit, or no room at all: the size kept", Captions.fit(w, "", 30, 100) == 30 && Captions.fit(w, null, 30, 100) == 30
                && Captions.fit(w, "Sun", 30, 0) == 30 && Captions.fit(w, "Sun", 30, -5) == 30, "");
    }

    /** A label beside a mark: after it while there's room, else before it, never off either edge. */
    static void beside() {
        System.out.println("== a label beside a mark near the edge");
        int bad = 0, n = 0;
        String why = "";
        for (float wide : new float[]{20, 120, 300}) {
            for (float x = 0; x <= 1000; x += 2.5f) {
                n++;
                float pad = 4, gap = 20, left = Captions.beside(x, gap, wide, 1000, pad);
                boolean inside = left >= pad - 0.01f && left + wide <= 1000 - pad + 0.01f;
                boolean side = x + gap + wide <= 1000 - pad ? left == x + gap : left + wide <= x - gap + 0.01f || left == pad;
                if (!inside || !side) {
                    bad++;
                    why = String.format(Locale.US, "%.0f px wide at %.1f: from %.1f", wide, x, left);
                }
            }
        }
        check(n + " marks across a 1000 px picture: each label on it, after its mark or before it", bad == 0, why);
    }

    /** A Painter that draws with AWT and notes every word that would run off the picture. */
    static final class Edges implements Painter {
        final AwtPainter awt;
        final int w, h;
        final List<String> off = new ArrayList<String>();
        int texts;

        Edges(int w, int h) {
            awt = new AwtPainter(new int[w * h], w, h);
            this.w = w;
            this.h = h;
        }

        @Override
        public float width(String s, float size, boolean bold) {
            return awt.width(s, size, bold);
        }

        @Override
        public void text(String s, float x, float y, float size, boolean bold, int argb) {
            if (s.isEmpty()) return;
            texts++;
            float x1 = x + awt.width(s, size, bold);
            if (x < -0.5f || x1 > w + 0.5f || y - 0.7f * size < -0.5f || y > h + 0.5f) {
                off.add(String.format(Locale.US, "\"%s\" %.0f-%.0f of %d", s.substring(0, Math.min(14, s.length())), x, x1, w));
            }
            awt.text(s, x, y, size, bold, argb);
        }

        @Override
        public void gradient(float x0, float y0, float x1, float y1, int top, int bottom) {
            awt.gradient(x0, y0, x1, y1, top, bottom);
        }

        @Override
        public void ring(float cx, float cy, float r, float stroke, int argb) {
            awt.ring(cx, cy, r, stroke, argb);
        }

        @Override
        public void disc(float cx, float cy, float r, int argb) {
            awt.disc(cx, cy, r, argb);
        }

        @Override
        public void line(float x0, float y0, float x1, float y1, float stroke, int argb) {
            awt.line(x0, y0, x1, y1, stroke, argb);
        }
    }

    /** Each picture with the longest words, wide and narrow: every word on it. */
    static void pictures() {
        System.out.println("== the pictures, each with the longest words it can get");
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        for (int w : new int[]{1080, 480}) {
            List<String> off = new ArrayList<String>();
            int[] texts = new int[6];
            String[] names = {"the Moonshot", "Jupiter", "the Demon Star's light curve", "the meteor reel", "the shower picture", "the Sunshot"};
            for (String s : WORST) {
                Edges e = new Edges(w, w);
                MoonLook.Picture pic = new MoonLook.Picture();
                pic.w = w;
                pic.h = w;
                MoonLook.captions(e, pic, s, s, w / 24f);
                texts[0] += e.texts;
                off.addAll(e.off);

                e = new Edges(w, w);
                JupiterLook.captions(e, w, w, s, s, w / 24f);
                texts[1] += e.texts;
                off.addAll(e.off);

                e = new Edges(w, w * 64 / 100);
                LightCurve.Chart c = new LightCurve.Chart();
                c.title = s;
                LightCurve.paint(e, w, w * 64 / 100, c);
                texts[2] += e.texts;
                off.addAll(e.off);

                MeteorReel.Layout l = new MeteorReel.Layout();
                l.w = w * 5 / 3;
                l.h = 400;
                e = new Edges(l.w, l.h);
                MeteorReel.paint(e, l, s, ny);
                texts[3] += e.texts;
                off.addAll(e.off);

                e = new Edges(w, w);
                ShowerPicture.heading(e, w, w / 1080f, s, s, "11:59:59 PM", true);
                texts[4] += e.texts;
                off.addAll(e.off);

                e = new Edges(w, w);
                SunLook.count(e, w, w / 27f, s, Arrays.asList(s, s));
                texts[5] += e.texts;
                off.addAll(e.off);
            }
            StringBuilder drawn = new StringBuilder();
            boolean all = true;
            for (int k = 0; k < names.length; k++) {
                drawn.append(k == 0 ? "" : ", ").append(names[k]).append(' ').append(texts[k]);
                all &= texts[k] >= WORST.length;
            }
            check(String.format(Locale.US, "%d px wide: every word on its picture (%s words)", w, drawn), all && off.isEmpty(),
                    off.isEmpty() ? "" : off.size() + " off: " + off.get(0));
        }
    }
}
