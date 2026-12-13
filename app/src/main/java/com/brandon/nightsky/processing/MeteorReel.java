package com.brandon.nightsky.processing;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Meteor highlights (3.6): the meteors a session caught and kept in its photo, each cut out of the photo around its trail
 * and enlarged, side by side in one picture, with when it flew, which shower it came from and how bright it was: the
 * night's meteors at a glance, to show and to share. Only the meteors kept in the photo (the Meteors preset keeps them),
 * since one taken out of the stack isn't in it to cut out, and not the faint ones only the deep search saw.
 */
public final class MeteorReel {
    private MeteorReel() {}

    /** At most this many meteors (the brightest), the picture's width (px), its title band's height and the gaps. */
    public static final int MAX = 12, WIDTH = 1800, TOP = 150, PAD = 18;
    /** A tile shows at least this much of the photo (its pixels) round a meteor, and this much beyond its ends. */
    static final double MIN_SIDE = 128, MARGIN = 0.18;
    static final int BG = 0xFF07080C;

    /** Stack pixels to the photo's pixels. */
    public interface Place {
        double[] at(double x, double y);
    }

    /** One meteor's tile. */
    public static final class Tile {
        public MeteorLog.Meteor m;
        /** Its number in time order, from 1. */
        public int number;
        /** Its ends on the photo, and the square of the photo the tile shows: middle and side (photo pixels). */
        public double x0, y0, x1, y1, cx, cy, side;
        /** Where the tile sits in the picture, and its size (px). */
        public int px, py, size;
    }

    /** The picture: its size, columns and rows, and the tiles. */
    public static final class Layout {
        public int w, h, cols, rows, size;
        public final List<Tile> tiles = new ArrayList<Tile>();
    }

    /** The meteors worth a tile: kept in the photo and not faint. */
    public static List<MeteorLog.Meteor> shown(List<MeteorLog.Meteor> all) {
        List<MeteorLog.Meteor> out = new ArrayList<MeteorLog.Meteor>();
        if (all == null) return out;
        for (MeteorLog.Meteor m : all) if (m.kept && !m.faint) out.add(m);
        return out;
    }

    /**
     * The picture's layout for a session's meteors on its photo ({@code pw} x {@code ph}, reached from the stack's pixels by
     * {@code place}): the brightest {@link #MAX} that land on the photo, in time order. Null when none does.
     */
    public static Layout layout(List<MeteorLog.Meteor> meteors, Place place, int pw, int ph) {
        List<MeteorLog.Meteor> ms = shown(meteors);
        List<Tile> tiles = new ArrayList<Tile>();
        for (MeteorLog.Meteor m : ms) {
            double[] a = place.at(m.x0, m.y0), b = place.at(m.x1, m.y1);
            if (a == null || b == null) continue;
            Tile t = new Tile();
            t.m = m;
            t.x0 = a[0];
            t.y0 = a[1];
            t.x1 = b[0];
            t.y1 = b[1];
            double len = Math.hypot(t.x1 - t.x0, t.y1 - t.y0);
            double side = Math.max(MIN_SIDE, len * (1 + 2 * MARGIN));
            side = Math.min(side, Math.min(pw, ph));
            double cx = (t.x0 + t.x1) / 2, cy = (t.y0 + t.y1) / 2;
            // its middle must be on the photo; the square is moved inside it
            if (cx < 0 || cy < 0 || cx >= pw || cy >= ph) continue;
            t.cx = Math.max(side / 2, Math.min(pw - side / 2, cx));
            t.cy = Math.max(side / 2, Math.min(ph - side / 2, cy));
            t.side = side;
            tiles.add(t);
        }
        if (tiles.isEmpty()) return null;
        if (tiles.size() > MAX) {
            // the brightest (unknown brightness last), then back in time order
            Collections.sort(tiles, new Comparator<Tile>() {
                @Override
                public int compare(Tile a, Tile b) {
                    double ma = Double.isNaN(a.m.mag) ? 99 : a.m.mag, mb = Double.isNaN(b.m.mag) ? 99 : b.m.mag;
                    return Double.compare(ma, mb);
                }
            });
            tiles = new ArrayList<Tile>(tiles.subList(0, MAX));
        }
        Collections.sort(tiles, new Comparator<Tile>() {
            @Override
            public int compare(Tile a, Tile b) {
                double ta = Double.isNaN(a.m.fromMs) ? a.m.unit : a.m.fromMs, tb = Double.isNaN(b.m.fromMs) ? b.m.unit : b.m.fromMs;
                return Double.compare(ta, tb);
            }
        });
        Layout l = new Layout();
        int n = tiles.size();
        l.cols = n <= 1 ? 1 : n <= 4 ? 2 : n <= 9 ? 3 : 4;
        l.rows = (n + l.cols - 1) / l.cols;
        l.w = WIDTH;
        l.size = (WIDTH - PAD * (l.cols + 1)) / l.cols;
        // one big meteor: a square picture's worth, not the full width
        if (n == 1) l.size = Math.min(l.size, 1200);
        l.h = TOP + l.rows * (l.size + PAD) + PAD;
        for (int i = 0; i < n; i++) {
            Tile t = tiles.get(i);
            t.number = i + 1;
            t.size = l.size;
            int r = i / l.cols, c = i % l.cols;
            // the last row's tiles centred
            int inRow = Math.min(l.cols, n - r * l.cols);
            int rowW = inRow * l.size + (inRow - 1) * PAD;
            t.px = (WIDTH - rowW) / 2 + c * (l.size + PAD);
            t.py = TOP + PAD + r * (l.size + PAD);
            l.tiles.add(t);
        }
        return l;
    }

    /** The picture's pixels: each tile enlarged from the photo (ARGB, {@code pw} x {@code ph}), on a dark ground. */
    public static int[] background(Layout l, int[] photo, int pw, int ph) {
        int[] out = new int[l.w * l.h];
        java.util.Arrays.fill(out, BG);
        for (Tile t : l.tiles) {
            double k = t.side / t.size, x0 = t.cx - t.side / 2, y0 = t.cy - t.side / 2;
            for (int y = 0; y < t.size; y++) {
                int oy = t.py + y;
                if (oy < 0 || oy >= l.h) continue;
                double sy = y0 + (y + 0.5) * k - 0.5;
                for (int x = 0; x < t.size; x++) {
                    int ox = t.px + x;
                    if (ox < 0 || ox >= l.w) continue;
                    out[oy * l.w + ox] = sample(photo, pw, ph, x0 + (x + 0.5) * k - 0.5, sy);
                }
            }
        }
        return out;
    }

    /** The photo's colour at a point between pixels (bilinear). */
    static int sample(int[] px, int w, int h, double x, double y) {
        x = Math.max(0, Math.min(w - 1.001, x));
        y = Math.max(0, Math.min(h - 1.001, y));
        int x0 = (int) x, y0 = (int) y;
        double fx = x - x0, fy = y - y0;
        int a = px[y0 * w + x0], b = px[y0 * w + x0 + 1], c = px[(y0 + 1) * w + x0], d = px[(y0 + 1) * w + x0 + 1];
        int r = mix(a >> 16, b >> 16, c >> 16, d >> 16, fx, fy), g = mix(a >> 8, b >> 8, c >> 8, d >> 8, fx, fy), bl = mix(a, b, c, d, fx, fy);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private static int mix(int a, int b, int c, int d, double fx, double fy) {
        double v = ((a & 255) * (1 - fx) + (b & 255) * fx) * (1 - fy) + ((c & 255) * (1 - fx) + (d & 255) * fx) * fy;
        return Math.max(0, Math.min(255, (int) Math.round(v)));
    }

    /** What's drawn: how many tiles, and how many have a shower's name on them. */
    public static final class Drawn {
        public int tiles, named;
    }

    /**
     * The words and marks over the tiles: the title ({@code title}, e.g. "Meteors of the night of December 13"), and on
     * each tile its number, its time, what it was ("a Geminid") and how bright, with small ticks at its trail's ends.
     */
    public static Drawn paint(Painter p, Layout l, String title, TimeZone z) {
        Drawn d = new Drawn();
        float big = 58, small = l.size >= 500 ? 30 : l.size >= 400 ? 26 : 22;
        // 3.12 captions fit: the night's title and its count, however long, across the reel
        Captions.line(p, title, PAD * 2, 84, big, true, 0xFFFFFFFF, l.w - PAD * 4);
        Captions.line(p, summary(l.tiles, z), PAD * 2, 130, 30, false, 0xFFB0BEC5, l.w - PAD * 4);
        for (Tile t : l.tiles) {
            d.tiles++;
            float x = t.px, y = t.py, s = t.size;
            // a band at the tile's foot for its words
            p.gradient(x, y + s - small * 3.4f, x + s, y + s, 0x00000000, 0xC0000000);
            String what = Tonight.capital(t.m.what());
            if (t.m.shower != null) d.named++;
            String when = Double.isNaN(t.m.fromMs) ? "" : clock((long) t.m.fromMs, z);
            p.text("#" + t.number + (when.isEmpty() ? "" : "  " + when), x + small * 0.6f, y + s - small * 1.75f, small, true, 0xFFFFFFFF);
            String line2 = what + (Double.isNaN(t.m.mag) ? "" : ", " + brightness(t.m.mag));
            float size2 = small * 0.85f;
            while (size2 > 12 && p.width(line2, size2, false) > s - small * 1.2f) size2 -= 1;
            p.text(line2, x + small * 0.6f, y + s - small * 0.55f, size2, false, 0xFFE0E0E0);
            // the trail's ends, just outside them, so the eye finds a faint one
            double k = t.size / t.side;
            float ax = (float) (x + (t.x0 - (t.cx - t.side / 2)) * k), ay = (float) (y + (t.y0 - (t.cy - t.side / 2)) * k);
            float bx = (float) (x + (t.x1 - (t.cx - t.side / 2)) * k), by = (float) (y + (t.y1 - (t.cy - t.side / 2)) * k);
            tick(p, ax, ay, bx, by, s * 0.03f, 0xA0FFD54F);
            tick(p, bx, by, ax, ay, s * 0.03f, 0xA0FFD54F);
        }
        return d;
    }

    /** A short tick beyond a trail's end {@code (x, y)}, pointing back at it from the direction away from {@code (ox, oy)}. */
    static void tick(Painter p, float x, float y, float ox, float oy, float len, int argb) {
        double dx = x - ox, dy = y - oy, n = Math.hypot(dx, dy);
        if (n < 1) return;
        dx /= n;
        dy /= n;
        float gx = (float) (x + dx * len * 0.8), gy = (float) (y + dy * len * 0.8);
        p.line(gx, gy, (float) (gx + dx * len), (float) (gy + dy * len), Math.max(2, len * 0.18f), argb);
    }

    /** "as bright as Jupiter", "brighter than Venus", "as bright as the brightest stars", "as bright as a faint star". */
    public static String brightness(double mag) {
        if (mag <= -6) return "a fireball, brighter than Venus";
        if (mag <= -3.5) return "as bright as Venus";
        if (mag <= -1.5) return "as bright as Jupiter";
        if (mag <= 0.5) return "as bright as the brightest stars";
        if (mag <= 2.5) return "as bright as a bright star";
        return "as bright as a faint star";
    }

    /** "9 meteors: 7 Geminids and 2 sporadic ones. The brightest at 1:42 AM, as bright as Jupiter." */
    public static String summary(List<Tile> tiles, TimeZone z) {
        int n = tiles.size();
        if (n == 0) return "";
        java.util.LinkedHashMap<String, Integer> by = new java.util.LinkedHashMap<String, Integer>();
        int sporadic = 0;
        Tile brightest = null;
        for (Tile t : tiles) {
            if (t.m.shower != null) {
                Integer c = by.get(t.m.shower.member);
                by.put(t.m.shower.member, c == null ? 1 : c + 1);
            } else if (t.m.attributed) {
                sporadic++;
            }
            if (!Double.isNaN(t.m.mag) && (brightest == null || t.m.mag < brightest.m.mag)) brightest = t;
        }
        StringBuilder sb = new StringBuilder().append(n).append(n == 1 ? " meteor" : " meteors");
        List<String> parts = new ArrayList<String>();
        for (java.util.Map.Entry<String, Integer> e : by.entrySet()) parts.add(e.getValue() + " " + e.getKey() + (e.getValue() == 1 ? "" : "s"));
        if (sporadic > 0) parts.add(sporadic + (sporadic == 1 ? " sporadic one" : " sporadic ones"));
        // all of one kind: "11 meteors, all Geminids", "2 meteors, both sporadic"
        boolean oneKind = parts.size() == 1 && (by.size() == 1 ? by.values().iterator().next() == n : sporadic == n);
        if (oneKind && n > 1) {
            sb.append(n == 2 ? ", both " : ", all ").append(by.size() == 1 ? by.keySet().iterator().next() + "s" : "sporadic");
        } else if (!parts.isEmpty() && !(parts.size() == 1 && n == 1)) {
            sb.append(": ");
            for (int i = 0; i < parts.size(); i++) sb.append(i == 0 ? "" : i == parts.size() - 1 ? " and " : ", ").append(parts.get(i));
        }
        sb.append('.');
        if (brightest != null && n > 1) {
            sb.append(" The brightest").append(Double.isNaN(brightest.m.fromMs) ? "" : " at " + clock((long) brightest.m.fromMs, z)).append(", ")
                    .append(brightness(brightest.m.mag)).append('.');
        }
        return sb.toString();
    }

    /** "Meteors of the night of December 13" (or of "tonight" without the time). */
    public static String title(long startedMs, TimeZone z) {
        if (startedMs <= 0) return "Meteors caught tonight";
        SimpleDateFormat f = new SimpleDateFormat("MMMM d", Locale.US);
        f.setTimeZone(z);
        java.util.Calendar c = java.util.Calendar.getInstance(z, Locale.US);
        c.setTimeInMillis(startedMs);
        long ms = c.get(java.util.Calendar.HOUR_OF_DAY) < 6 ? startedMs - 86_400_000L : startedMs;
        return "Meteors of the night of " + f.format(new Date(ms));
    }

    static String clock(long ms, TimeZone z) {
        return Tonight.clock(ms, z);
    }
}
