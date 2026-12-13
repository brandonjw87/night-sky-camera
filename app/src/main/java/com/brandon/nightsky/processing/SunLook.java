package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sunshot's photo (3.7): the stacked Sun in a square of black (the Moonshot's: the disk 900 px across in 1440), in
 * the gold that white light through a solar filter is usually shown in, and its labelled copy: the Sun's own grid of
 * latitude and longitude turned as the Sun is turned today ({@link SunGeo}), each spot group bracketed with NOAA's
 * number for it (or "New" when NOAA hasn't one) and its size in Earths, the Earth itself drawn to scale beside the
 * biggest, the sunspot number in the corner, which way the Sun turns, and north and east.
 */
public final class SunLook {
    private SunLook() {}

    /** The labels' colours: NOAA's regions, groups NOAA hasn't numbered, the grid, its equator, the Earth. */
    public static final int GOLD = 0xFFFFE082, WHITE = 0xFFFFFFFF, GREY = 0xFFCFD8DC, GRID = 0x38FFFFFF, EQUATOR = 0x70FFFFFF,
            EARTH_BLUE = 0xFF4FC3F7, FRESH = 0xFF80DEEA;
    /** The words after the Earth drawn to scale. */
    static final String EARTH_WORD = "= the Earth";

    /** The stacked Sun as the square photo, in gold. */
    public static MoonLook.Picture enlarge(MoonStack.Result r) {
        return enlarge(r.r, r.g, r.b, r.w, r.h, r.cx, r.cy, r.radius, r.upPa);
    }

    /** Linear light (1: the disk's middle) as the square photo, in gold: white-gold in the middle, deeper towards the edge. */
    public static MoonLook.Picture enlarge(float[] r, float[] g, float[] b, int w, int h, double cx, double cy, double radius, double upPa) {
        int n = w * h;
        float[] R = new float[n], G = new float[n], B = new float[n];
        for (int k = 0; k < n; k++) {
            double y = 0.2126 * r[k] + 0.7152 * g[k] + 0.0722 * b[k];
            double t = Math.max(0, Math.min(1.15, y));
            R[k] = (float) (y * 1.0);
            G[k] = (float) (y * (0.47 + 0.22 * t));
            B[k] = (float) (y * (0.05 + 0.15 * t * t));
        }
        return MoonLook.enlarge(R, G, B, w, h, cx, cy, radius, upPa);
    }

    /** A point of the stack ({@code r}'s pixels) on the photo. */
    public static double[] onPhoto(MoonLook.Picture p, MoonStack.Result r, double x, double y) {
        double k = r.radius / p.r;
        return new double[]{p.cx + (x - r.cx) / k, p.cy + (y - r.cy) / k};
    }

    /** A spot group on the photo and its words. */
    public static final class Label {
        public SunSpots.Group group;
        /** "AR 4302" (or "New group"), and "13 Earths". */
        public String title = "", sub = "";
        /** The group's box on the photo (px), and where its words go (the title's baseline's left end). */
        public float x0, y0, x1, y1, tx, ty;
        public int colour = GOLD;
        /** The Earth to scale goes after its words (the biggest group's). */
        public boolean earth;
    }

    /**
     * The groups' brackets and words on the photo, biggest first, each set where it overlaps no other's: right of its
     * group, else left, above, below.
     */
    public static List<Label> layout(MoonLook.Picture p, MoonStack.Result r, SunSpots.Result sp, boolean report, Painter pt, float size) {
        List<SunSpots.Group> gs = new ArrayList<SunSpots.Group>(sp.groups);
        Collections.sort(gs, new Comparator<SunSpots.Group>() {
            @Override
            public int compare(SunSpots.Group a, SunSpots.Group b) {
                return Double.compare(b.msh, a.msh);
            }
        });
        List<Label> out = new ArrayList<Label>();
        List<float[]> taken = new ArrayList<float[]>();
        float pad = size * 0.35f, min = size * 0.9f;
        int unnamed = 0;
        for (int i = 0; i < gs.size(); i++) {
            SunSpots.Group g = gs.get(i);
            Label l = new Label();
            l.group = g;
            double[] a = onPhoto(p, r, g.x0, g.y0), b = onPhoto(p, r, g.x1, g.y1);
            float cx = (float) ((a[0] + b[0]) / 2), cy = (float) ((a[1] + b[1]) / 2);
            float hw = Math.max(min / 2, (float) Math.abs(b[0] - a[0]) / 2 + pad), hh = Math.max(min / 2, (float) Math.abs(b[1] - a[1]) / 2 + pad);
            l.x0 = cx - hw;
            l.x1 = cx + hw;
            l.y0 = cy - hh;
            l.y1 = cy + hh;
            if (g.region != null) {
                l.title = g.region.label();
            } else {
                unnamed++;
                l.title = report ? "New group" : "Group " + (char) ('A' + Math.min(25, unnamed - 1));
                l.colour = report ? FRESH : GOLD;
            }
            double e = g.earths();
            l.sub = e >= 1.5 ? String.format(Locale.US, "%.0f Earths", e) : e >= 0.75 ? "1 Earth" : "smaller than Earth";
            l.earth = i == 0 && e >= 0.75;
            taken.add(new float[]{l.x0, l.y0, l.x1, l.y1});
            out.add(l);
        }
        // the words, biggest first, where they overlap nothing placed
        float ts = size, ss = size * 0.72f;
        for (Label l : out) {
            float w = Math.max(pt.width(l.title, ts, true), pt.width(l.sub, ss, false) + (l.earth ? pt.width(EARTH_WORD, ss * 0.85f, false) + ss * 1.3f : 0));
            float hgt = ts + ss * 1.25f;
            float midY = (l.y0 + l.y1) / 2;
            float[][] tries = {
                    {l.x1 + pad, midY - hgt / 2},
                    {l.x0 - pad - w, midY - hgt / 2},
                    {(l.x0 + l.x1) / 2 - w / 2, l.y0 - pad - hgt},
                    {(l.x0 + l.x1) / 2 - w / 2, l.y1 + pad},
            };
            float[] best = tries[0];
            double bestCost = Double.MAX_VALUE;
            for (float[] t : tries) {
                float[] box = {t[0], t[1], t[0] + w, t[1] + hgt};
                double cost = 0;
                if (box[0] < size * 0.5f || box[2] > p.w - size * 0.5f || box[1] < size * 3f || box[3] > p.h - size * 2.6f) cost += 1e6;
                for (float[] o : taken) cost += overlap(box, o);
                if (cost < bestCost - 1e-3) {
                    bestCost = cost;
                    best = t;
                }
            }
            l.tx = best[0];
            l.ty = best[1] + ts * 0.85f;
            taken.add(new float[]{best[0], best[1], best[0] + w, best[1] + hgt});
        }
        return out;
    }

    static double overlap(float[] a, float[] b) {
        double w = Math.min(a[2], b[2]) - Math.max(a[0], b[0]), h = Math.min(a[3], b[3]) - Math.max(a[1], b[1]);
        return w > 0 && h > 0 ? w * h : 0;
    }

    /**
     * The count, top left under the title, on a picture {@code w} px wide: the headline in gold, then its lines. 3.12:
     * each made smaller, never larger, to fit (sim/CaptionTest tries the longest).
     */
    public static void count(Painter pt, int w, float size, String headline, List<String> lines) {
        float x = size * 0.8f, y = size * 4.0f;
        if (headline != null && !headline.isEmpty()) {
            Captions.line(pt, headline, x, y, size * 1.25f, true, GOLD, w - 2 * x);
            y += size * 1.1f;
        }
        if (lines != null) {
            for (String s : lines) {
                Captions.line(pt, s, x, y, size * 0.7f, false, WHITE, w - 2 * x);
                y += size * 0.9f;
            }
        }
    }

    /**
     * The labels on the photo: the Sun's grid (every 15°, the equator brighter; {@code v} the Sun at the photo's moment,
     * {@code upPa} the photo's up as the spots put it right), each group's brackets and words, the Earth to scale, the
     * count in the top corner ({@code headline} and {@code lines} under it), which way the Sun turns, north and east.
     */
    public static void paint(Painter pt, MoonLook.Picture p, SunGeo.View v, double upPa, List<Label> labels, String headline, List<String> lines,
                             float size) {
        float thin = Math.max(1f, size * 0.05f);
        if (v != null) {
            // the grid: lines of latitude, then of longitude (from the disk's middle), on the near side only
            for (int lat = -75; lat <= 75; lat += 15) gridLine(pt, p, v, upPa, lat, Double.NaN, lat == 0 ? EQUATOR : GRID, lat == 0 ? thin * 1.6f : thin);
            for (int lon = -75; lon <= 75; lon += 15) gridLine(pt, p, v, upPa, Double.NaN, lon, GRID, thin);
            // which way it turns: along the equator, under the disk
            double[] e0 = v.inPicture(0, -12, p.cx, p.cy, p.r, upPa), e1 = v.inPicture(0, 12, p.cx, p.cy, p.r, upPa);
            double ux = e1[0] - e0[0], uy = e1[1] - e0[1], un = Math.hypot(ux, uy);
            if (un > 1e-6) {
                ux /= un;
                uy /= un;
                float ax = (float) p.cx, ay = (float) (p.cy + p.r + size * 1.5);
                float len = size * 1.6f;
                float x0 = ax - (float) ux * len, y0 = ay - (float) uy * len, x1 = ax + (float) ux * len, y1 = ay + (float) uy * len;
                pt.line(x0, y0, x1, y1, thin * 2.2f, GREY);
                float hx = (float) (-ux * size * 0.5 - uy * size * 0.32), hy = (float) (-uy * size * 0.5 + ux * size * 0.32);
                float kx = (float) (-ux * size * 0.5 + uy * size * 0.32), ky = (float) (-uy * size * 0.5 - ux * size * 0.32);
                pt.line(x1, y1, x1 + hx, y1 + hy, thin * 2.2f, GREY);
                pt.line(x1, y1, x1 + kx, y1 + ky, thin * 2.2f, GREY);
                String turn = "turns this way, once in 27 days";
                float tw = pt.width(turn, size * 0.62f, false);
                pt.text(turn, ax - tw / 2, ay + size * 1.15f, size * 0.62f, false, GREY);
            }
        }
        // the groups: brackets round each, its words on a dark plate (gold on the bright Sun doesn't read by itself)
        for (Label l : labels) {
            brackets(pt, l.x0, l.y0, l.x1, l.y1, Math.max(size * 0.35f, Math.min(l.x1 - l.x0, l.y1 - l.y0) * 0.3f), thin * 2.4f, 0xE0000000);
            brackets(pt, l.x0, l.y0, l.x1, l.y1, Math.max(size * 0.35f, Math.min(l.x1 - l.x0, l.y1 - l.y0) * 0.3f), thin * 1.3f, l.colour);
            float ss = size * 0.72f, sy = l.ty + size * 0.95f;
            float w = Math.max(pt.width(l.title, size, true), pt.width(l.sub, ss, false) + (l.earth ? pt.width(EARTH_WORD, ss * 0.85f, false) + ss * 1.3f : 0));
            float pad = size * 0.28f;
            pt.gradient(l.tx - pad, l.ty - size * 0.92f, l.tx + w + pad, sy + ss * 0.42f, 0xB8000000, 0xB8000000);
            pt.text(l.title, l.tx, l.ty, size, true, l.colour);
            pt.text(l.sub, l.tx, sy, ss, false, WHITE);
            if (l.earth) {
                // the Earth to scale, after the words
                float er = (float) Math.max(1.6, p.r * SunGeo.EARTH_KM / SunGeo.RADIUS_KM);
                float ex = l.tx + pt.width(l.sub, ss, false) + ss * 0.65f, ey = sy - ss * 0.33f;
                pt.disc(ex, ey, er, EARTH_BLUE);
                pt.text(EARTH_WORD, ex + er + ss * 0.3f, sy, ss * 0.85f, false, EARTH_BLUE);
            }
        }
        count(pt, p.w, size, headline, lines);
        // north and east, bottom left
        if (!Double.isNaN(upPa)) {
            float ox = size * 2.4f, oy = p.h - size * 4.4f, len = size * 1.5f;
            double u = Math.toRadians(upPa);
            float nx = (float) Math.sin(u), ny = (float) -Math.cos(u), ex = (float) -Math.cos(u), ey = (float) -Math.sin(u);
            pt.line(ox, oy, ox + nx * len, oy + ny * len, thin * 2f, GREY);
            pt.line(ox, oy, ox + ex * len, oy + ey * len, thin * 2f, GREY);
            float ls = size * 0.62f;
            pt.text("N", ox + nx * (len + ls * 0.7f) - pt.width("N", ls, true) / 2, oy + ny * (len + ls * 0.7f) + ls * 0.35f, ls, true, GREY);
            pt.text("E", ox + ex * (len + ls * 0.7f) - pt.width("E", ls, true) / 2, oy + ey * (len + ls * 0.7f) + ls * 0.35f, ls, true, GREY);
        }
    }

    /** One line of the grid: latitude {@code lat} (cmd NaN) or longitude {@code cmd} from the middle (lat NaN), near side only. */
    static void gridLine(Painter pt, MoonLook.Picture p, SunGeo.View v, double upPa, double lat, double cmd, int colour, float stroke) {
        double[] last = null;
        for (int k = 0; k <= 60; k++) {
            double t = -90 + 3 * k;
            double[] q = Double.isNaN(cmd) ? v.inPicture(lat, t, p.cx, p.cy, p.r, upPa) : v.inPicture(t, cmd, p.cx, p.cy, p.r, upPa);
            boolean near = q[2] > 0.02;
            if (near && last != null) pt.line((float) last[0], (float) last[1], (float) q[0], (float) q[1], stroke, colour);
            last = near ? q : null;
        }
    }

    /** Corner brackets round a box. */
    static void brackets(Painter pt, float x0, float y0, float x1, float y1, float arm, float stroke, int colour) {
        pt.line(x0, y0, x0 + arm, y0, stroke, colour);
        pt.line(x0, y0, x0, y0 + arm, stroke, colour);
        pt.line(x1, y0, x1 - arm, y0, stroke, colour);
        pt.line(x1, y0, x1, y0 + arm, stroke, colour);
        pt.line(x0, y1, x0 + arm, y1, stroke, colour);
        pt.line(x0, y1, x0, y1 - arm, stroke, colour);
        pt.line(x1, y1, x1 - arm, y1, stroke, colour);
        pt.line(x1, y1, x1, y1 - arm, stroke, colour);
    }

    /** The count in the corner: "Sunspot number 35". */
    public static String headline(SunSpots.Result sp) {
        return "Sunspot number " + sp.count();
    }

    /** The lines under it: "3 groups · 5 spots", "NOAA's today: 64". */
    public static List<String> lines(SunSpots.Result sp) {
        List<String> l = new ArrayList<String>();
        int g = sp.groups.size(), s = sp.spotCount();
        l.add(g == 0 ? "No spots today" : String.format(Locale.US, "%d %s · %d %s", g, g == 1 ? "group" : "groups", s, s == 1 ? "spot" : "spots"));
        if (sp.noaaCount >= 0) l.add("NOAA's count: " + sp.noaaCount);
        return l;
    }

    /** The photo's title: "The Sun · December 4, 2026". */
    public static String title(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MMMM d, yyyy", Locale.US);
        f.setTimeZone(tz);
        return "The Sun · " + f.format(new java.util.Date(ms));
    }

    /** The caption under the photo: the time, where from, the frames, the filter. */
    public static String caption(MoonStack.Result r, String when, String where) {
        return String.format(Locale.US, "%s%s · %d of %d frames stacked · through a solar filter, colour added", when,
                where == null || where.isEmpty() ? "" : " · " + where, r.used, r.total);
    }

    /**
     * What the photo shows, for the card under it: the count and how it's made, each group (biggest first) with its
     * size, NOAA's classes in words and when the Sun's turn takes it out of sight, NOAA's regions too small to show,
     * and the edge's darkening.
     */
    public static List<String> story(SunSpots.Result sp, long ms, TimeZone tz) {
        List<String> out = new ArrayList<String>();
        out.add(sp.words() + " That's counted the way Rudolf Wolf counted in Zurich in 1848: ten for each group, one for each spot. "
                + (sp.noaaCount >= 0 ? String.format(Locale.US, "NOAA's count today, from bigger telescopes: %d.", sp.noaaCount) : ""));
        List<SunSpots.Group> gs = new ArrayList<SunSpots.Group>(sp.groups);
        Collections.sort(gs, new Comparator<SunSpots.Group>() {
            @Override
            public int compare(SunSpots.Group a, SunSpots.Group b) {
                return Double.compare(b.msh, a.msh);
            }
        });
        for (SunSpots.Group g : gs) {
            StringBuilder sb = new StringBuilder();
            double km = SunGeo.widthKm(g.msh);
            String name = g.region != null ? g.region.label() : "A group NOAA hasn't numbered yet";
            sb.append(String.format(Locale.US, "%s: %d %s, %s of dark spot (as wide as a %s km circle)", name, g.count(), g.count() == 1 ? "spot" : "spots",
                    earthsWords(g.earths()), Probes.bigNumber(Math.round(km / 1000.0) * 1000.0)));
            if (g.region != null) {
                String m = g.region.magWords();
                if (!m.isEmpty()) sb.append("; ").append(m);
            }
            sb.append(". ");
            long sets = SunGeo.setsAt(ms, g.lat, g.cmd), rises = SunGeo.risesAt(ms, g.lat, g.cmd);
            sb.append(String.format(Locale.US, "The Sun's turn carries it out of sight round the edge the arrow points to %s, and if it lasts, "
                    + "back round the other edge %s.", dayWords(sets, ms, tz), dayWords(rises, ms, tz)));
            out.add(sb.toString());
        }
        if (!sp.unmatched.isEmpty()) {
            StringBuilder sb = new StringBuilder("Too small for the phone: ");
            for (int i = 0; i < sp.unmatched.size(); i++) {
                SolarRegions.Region rg = sp.unmatched.get(i);
                if (i > 0) sb.append(i == sp.unmatched.size() - 1 ? " and " : ", ");
                sb.append(rg.label()).append(String.format(Locale.US, " (%s)", earthsWords(SunGeo.earths(rg.area))));
            }
            sb.append(".");
            out.add(sb.toString());
        }
        if (sp.limbShare > 0 && sp.limbShare < 1) {
            out.add(String.format(Locale.US, "The edge is %.0f%% as bright as the middle: there you're looking in at a slant, through the cooler "
                    + "top of the Sun's glowing surface, while in the middle you see deeper down, where it's hotter.", sp.limbShare * 100));
        }
        return out;
    }

    /** "13 Earths", "about 1 Earth", "less than an Earth". */
    static String earthsWords(double e) {
        if (e >= 1.5) return String.format(Locale.US, "%.0f Earths", e);
        if (e >= 0.75) return "about 1 Earth";
        return "less than an Earth";
    }

    /** "on Thursday, December 10" (within a week: the day's name; else the date). */
    static String dayWords(long t, long now, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat((t - now) < 6.5 * 86_400_000L ? "EEEE, MMMM d" : "MMMM d", Locale.US);
        f.setTimeZone(tz);
        return "around " + f.format(new java.util.Date(t));
    }
}
