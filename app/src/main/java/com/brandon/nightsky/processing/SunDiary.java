package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The sunspot diary (3.7): a line for each day's Sunshot (the latest of the day kept), so the Sun can be watched
 * turning. A group seen again a few days later has moved across the disk by the Sun's turn (13° a day); one that comes
 * back after a whole turn (about 27 days) has been round the far side, and NOAA gives it a new number, so it's
 * recognised by where it is on the Sun itself: the same latitude and Carrington longitude (the Sun's own map, which
 * turns with it).
 * <p>
 * Version 2 (3.10, the Sun's spin) keeps what measuring the Sun's turn needs: each day's disk in the photo, its up
 * (after NOAA's regions put it right) and the Sun's own tilt and turn then (P, B0, L0), how high the Sun was, and its
 * spin frame (the Sun north-up, the same size every day, for the movie); and for each group, how near the disk's middle
 * it was (mu), its area, its spots, how long it is east to west, and its leading part's place (its dark pixels within
 * {@link #LEAD_DEG} of its west end: when a group's trailing spots die, its middle jumps west, but its leader keeps
 * going steadily; worked out from the pixels, as two spots that run together near the edge are still one patch with
 * a west end). A diary written before 3.10 is read as it is, the new numbers missing (NaN).
 */
public final class SunDiary {
    private SunDiary() {}

    /** The most days kept. */
    public static final int MAX = 400;
    /** A group come back round is this near where one was (degrees of latitude and of Carrington longitude). */
    static final double BACK_LAT = 6, BACK_LON = 15;
    /**
     * Where each number is in a group's {@link Entry#regions} line (3.10): NOAA's number (0: none), latitude and
     * Carrington longitude (degrees) as before 3.10, then mu, the area (millionths of the hemisphere), the spots, the
     * east-west length of its dark pixels (degrees) and its leading part's latitude and Carrington longitude. Lines from
     * before 3.10 have the first three only: read them with {@link #get}.
     */
    public static final int NUM = 0, LAT = 1, LON = 2, MU = 3, MSH = 4, SPOTS = 5, EXTENT = 6, LEAD_LAT = 7, LEAD_LON = 8, FIELDS = 9;
    /** A group's leading part: its dark pixels this near its west end (degrees on the Sun: about a big spot's width). */
    static final double LEAD_DEG = 3.5;

    /** One day's Sunshot. */
    public static final class Entry {
        /** The day ("2026-12-04", where it was taken) and the moment (Unix ms). */
        public String day = "";
        public long ms;
        public int count, groups, spots, noaa = -1;
        /** The biggest group's size (Earths' disks). */
        public double biggestEarths;
        /** Its groups: {NOAA's number (0: none), latitude, Carrington longitude, and since 3.10 the rest of {@link #FIELDS}}. */
        public final List<double[]> regions = new ArrayList<double[]>();
        /** The labelled photo in the gallery ("" if it wasn't saved). */
        public String photo = "";
        /** 3.10: the disk in the stacked photo (px; NaN in a diary from before). */
        public double cx = Double.NaN, cy = Double.NaN, r = Double.NaN;
        /** 3.10: the photo's up (a position angle, degrees, as NOAA's regions put it right) and that correction (NaN: none made). */
        public double upPa = Double.NaN, turnDeg = Double.NaN;
        /** 3.10: the Sun's P, B0 and L0 at the photo (degrees), and how high it was (NaN: not known). */
        public double p = Double.NaN, b0 = Double.NaN, l0 = Double.NaN, alt = Double.NaN;
        /** 3.10: the day's spin frame's file name in the app's sunspin folder ("" if none). */
        public String spin = "";
    }

    /** A number of a group's line, NaN when the line hasn't got it (a diary from before 3.10). */
    public static double get(double[] g, int k) {
        return g != null && k >= 0 && k < g.length ? g[k] : Double.NaN;
    }

    /** Today's entry from a Sunshot's spots, at {@code ms} in {@code tz}. */
    public static Entry of(SunSpots.Result sp, SunGeo.View v, long ms, TimeZone tz) {
        Entry e = new Entry();
        e.ms = ms;
        e.day = day(ms, tz);
        e.count = sp.count();
        e.groups = sp.groups.size();
        e.spots = sp.spotCount();
        e.noaa = sp.noaaCount;
        SunSpots.Group b = sp.biggest();
        e.biggestEarths = b != null ? b.earths() : 0;
        e.cx = sp.cx;
        e.cy = sp.cy;
        e.r = sp.r;
        e.upPa = sp.upPa;
        e.turnDeg = sp.turnDeg;
        if (v != null) {
            e.p = v.p;
            e.b0 = v.b0;
            e.l0 = v.l0;
            e.alt = v.alt;
        }
        for (SunSpots.Group g : sp.groups) e.regions.add(line(g, sp, v));
        return e;
    }

    /** A group's line (3.10: all of {@link #FIELDS}; no places on the Sun without {@code v}). */
    static double[] line(SunSpots.Group g, SunSpots.Result sp, SunGeo.View v) {
        double[] out = new double[FIELDS];
        out[NUM] = g.region != null ? g.region.number : 0;
        out[LAT] = g.lat;
        out[LON] = v != null ? v.carrington(g.cmd) : Double.NaN;
        double rho = sp.r > 0 ? Math.hypot(g.x - sp.cx, g.y - sp.cy) / sp.r : Double.NaN;
        out[MU] = Math.sqrt(Math.max(0, 1 - rho * rho));
        out[MSH] = g.msh;
        out[SPOTS] = g.count();
        out[EXTENT] = out[LEAD_LAT] = out[LEAD_LON] = Double.NaN;
        if (v == null || sp.width <= 0) return out;
        // the group's dark pixels on the Sun: how far they reach east and west, and the leading part's middle
        List<double[]> on = new ArrayList<double[]>();
        double east = Double.MAX_VALUE, west = -Double.MAX_VALUE;
        for (SunSpots.Spot s : g.spots) {
            if (s.px == null) continue;
            for (int i : s.px) {
                double[] hp = v.fromPicture(i % sp.width, i / sp.width, sp.cx, sp.cy, sp.r, sp.upPa);
                if (hp == null) continue;
                on.add(hp);
                east = Math.min(east, hp[1]);
                west = Math.max(west, hp[1]);
            }
        }
        if (on.isEmpty()) return out;
        double lat = 0, cmd = 0;
        int n = 0;
        for (double[] hp : on) {
            if (hp[1] < west - LEAD_DEG) continue;
            lat += hp[0];
            cmd += hp[1];
            n++;
        }
        out[EXTENT] = west - east;
        out[LEAD_LAT] = lat / n;
        out[LEAD_LON] = v.carrington(cmd / n);
        return out;
    }

    /** "2026-12-04". */
    public static String day(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }

    /** Adds a day (newest first; the same day's earlier one replaced), keeping {@link #MAX}. */
    public static void add(List<Entry> d, Entry e) {
        for (int i = d.size() - 1; i >= 0; i--) if (d.get(i).day.equals(e.day)) d.remove(i);
        int at = 0;
        while (at < d.size() && d.get(at).ms > e.ms) at++;
        d.add(at, e);
        while (d.size() > MAX) d.remove(d.size() - 1);
    }

    /**
     * What the diary says about a day's photo: each group seen on an earlier day (by NOAA's number, and how far the Sun has
     * carried it since) or come back round from the far side (by its place on the Sun's own map, a turn or more later),
     * and the diary's highest count.
     */
    public static List<String> lines(List<Entry> d, Entry now, TimeZone tz) {
        List<String> out = new ArrayList<String>();
        if (now == null) return out;
        for (double[] g : now.regions) {
            int num = (int) g[0];
            Entry seen = null, back = null;
            double[] backReg = null;
            for (Entry e : d) {
                if (e.ms >= now.ms - 3600_000L) continue;
                double days = (now.ms - e.ms) / 86_400_000.0;
                for (double[] o : e.regions) {
                    if (num > 0 && (int) o[0] == num && days < 16) {
                        if (seen == null || e.ms > seen.ms) seen = e;
                    } else if (days >= 20 && !Double.isNaN(g[2]) && !Double.isNaN(o[2]) && Math.abs(g[1] - o[1]) < BACK_LAT
                            && Math.abs(MoonGeo.norm180(g[2] - o[2])) < BACK_LON) {
                        if (back == null || e.ms > back.ms) {
                            back = e;
                            backReg = o;
                        }
                    }
                }
            }
            String name = num > 0 ? String.format(Locale.US, "AR %04d", num) : "A new group";
            if (seen != null) {
                double days = (now.ms - seen.ms) / 86_400_000.0;
                out.add(String.format(Locale.US, "%s is in your diary from %s too: in those %s the Sun has carried it about %.0f° across.", name,
                        pretty(seen.ms, tz), daysWords(days), days * SunGeo.synodicRate(g[1])));
            } else if (back != null) {
                int was = (int) backReg[0];
                double days = (now.ms - back.ms) / 86_400_000.0;
                out.add(String.format(Locale.US, "%s is where %s was on %s, %s ago: it may be the same one, come back round the far side of the Sun.",
                        name, was > 0 ? String.format(Locale.US, "AR %04d", was) : "a group", pretty(back.ms, tz), daysWords(days)));
            }
        }
        Entry top = null;
        for (Entry e : d) if (top == null || e.count > top.count) top = e;
        if (d.size() >= 2 && top != null) {
            out.add(String.format(Locale.US, "Your diary: %d %s. The most spots: a sunspot number of %d, on %s.", d.size(), d.size() == 1 ? "day" : "days",
                    top.count, pretty(top.ms, tz)));
        }
        return out;
    }

    static String daysWords(double days) {
        long n = Math.round(days);
        return n == 1 ? "1 day" : n + " days";
    }

    /** "December 1". */
    static String pretty(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MMMM d", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }

    // ------------------------------------------------------------------------------------------------
    // kept as JSON

    /**
     * The diary as JSON: version 2 since 3.10. Each group is a line of numbers joined by colons, "4302:-14.0:212.3" before
     * 3.10 and the rest of {@link #FIELDS} after them since (-999 where a number isn't known).
     */
    public static String toJson(List<Entry> d) {
        Json j = new Json().obj();
        j.put("v", 2);
        j.arr("days");
        for (Entry e : d) {
            StringBuilder rg = new StringBuilder();
            for (double[] g : e.regions) {
                if (rg.length() > 0) rg.append(';');
                rg.append(String.format(Locale.US, "%d:%s:%s", (int) g[NUM], num(g[LAT], 1), num(g[LON], 1)));
                if (g.length >= FIELDS) {
                    rg.append(String.format(Locale.US, ":%s:%s:%s:%s:%s:%s", num(g[MU], 3), num(g[MSH], 0), num(g[SPOTS], 0), num(g[EXTENT], 1),
                            num(g[LEAD_LAT], 1), num(g[LEAD_LON], 1)));
                }
            }
            j.obj().put("day", e.day).put("ms", e.ms).put("count", e.count).put("groups", e.groups).put("spots", e.spots).put("noaa", e.noaa)
                    .put("big", e.biggestEarths, 1).put("regions", rg.toString()).put("photo", e.photo)
                    .put("cx", e.cx, 7).put("cy", e.cy, 7).put("r", e.r, 6).put("up", e.upPa, 6).put("turn", e.turnDeg, 3)
                    .put("p", e.p, 6).put("b0", e.b0, 5).put("l0", e.l0, 7).put("alt", e.alt, 4).put("spin", e.spin).end();
        }
        j.end();
        return j.end().toString();
    }

    /** A number at {@code places} decimal places, -999 when it isn't known. */
    static String num(double v, int places) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "-999";
        return String.format(Locale.US, "%." + places + "f", v);
    }

    /** What {@link #toJson} wrote, either version (empty, and no error, if the text isn't that). */
    public static List<Entry> fromJson(String text) {
        List<Entry> d = new ArrayList<Entry>();
        if (text == null || text.trim().isEmpty()) return d;
        try {
            JsonTree.Obj o = JsonTree.object(text);
            if (o == null) return d;
            for (JsonTree.Obj x : o.objs("days")) {
                Entry e = new Entry();
                e.day = x.str("day", "");
                e.ms = x.lng("ms", 0);
                if (e.day.isEmpty() || e.ms <= 0) continue;
                e.count = x.integer("count", 0);
                e.groups = x.integer("groups", 0);
                e.spots = x.integer("spots", 0);
                e.noaa = x.integer("noaa", -1);
                e.biggestEarths = x.num("big", 0);
                e.photo = x.str("photo", "");
                for (String g : x.str("regions", "").split(";")) {
                    String[] f = g.split(":");
                    // a line from before 3.10 has three numbers; one from since, nine
                    if (f.length != 3 && f.length != FIELDS) continue;
                    try {
                        double[] line = new double[f.length];
                        line[NUM] = Integer.parseInt(f[0]);
                        for (int k = 1; k < f.length; k++) {
                            double v = Double.parseDouble(f[k]);
                            line[k] = v < -900 ? Double.NaN : v;
                        }
                        e.regions.add(line);
                    } catch (NumberFormatException ignored) {
                        // a damaged group is left out
                    }
                }
                // 3.10's numbers (absent from a diary written before: NaN)
                e.cx = x.num("cx", Double.NaN);
                e.cy = x.num("cy", Double.NaN);
                e.r = x.num("r", Double.NaN);
                e.upPa = x.num("up", Double.NaN);
                e.turnDeg = x.num("turn", Double.NaN);
                e.p = x.num("p", Double.NaN);
                e.b0 = x.num("b0", Double.NaN);
                e.l0 = x.num("l0", Double.NaN);
                e.alt = x.num("alt", Double.NaN);
                e.spin = x.str("spin", "");
                d.add(e);
            }
        } catch (RuntimeException ignored) {
            // a damaged diary starts again
        }
        return d;
    }
}
