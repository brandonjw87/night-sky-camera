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
 */
public final class SunDiary {
    private SunDiary() {}

    /** The most days kept. */
    public static final int MAX = 400;
    /** A group come back round is this near where one was (degrees of latitude and of Carrington longitude). */
    static final double BACK_LAT = 6, BACK_LON = 15;

    /** One day's Sunshot. */
    public static final class Entry {
        /** The day ("2026-12-04", where it was taken) and the moment (Unix ms). */
        public String day = "";
        public long ms;
        public int count, groups, spots, noaa = -1;
        /** The biggest group's size (Earths' disks). */
        public double biggestEarths;
        /** Its groups: {NOAA's number (0: none), latitude, Carrington longitude}. */
        public final List<double[]> regions = new ArrayList<double[]>();
        /** The labelled photo in the gallery ("" if it wasn't saved). */
        public String photo = "";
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
        for (SunSpots.Group g : sp.groups) {
            e.regions.add(new double[]{g.region != null ? g.region.number : 0, g.lat, v != null ? v.carrington(g.cmd) : Double.NaN});
        }
        return e;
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

    public static String toJson(List<Entry> d) {
        Json j = new Json().obj();
        j.put("v", 1);
        j.arr("days");
        for (Entry e : d) {
            StringBuilder rg = new StringBuilder();
            for (double[] g : e.regions) {
                if (rg.length() > 0) rg.append(';');
                rg.append(String.format(Locale.US, "%d:%.1f:%.1f", (int) g[0], g[1], Double.isNaN(g[2]) ? -999.0 : g[2]));
            }
            j.obj().put("day", e.day).put("ms", e.ms).put("count", e.count).put("groups", e.groups).put("spots", e.spots).put("noaa", e.noaa)
                    .put("big", e.biggestEarths, 1).put("regions", rg.toString()).put("photo", e.photo).end();
        }
        j.end();
        return j.end().toString();
    }

    /** What {@link #toJson} wrote (empty, and no error, if the text isn't that). */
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
                    if (f.length != 3) continue;
                    try {
                        double lon = Double.parseDouble(f[2]);
                        e.regions.add(new double[]{Integer.parseInt(f[0]), Double.parseDouble(f[1]), lon < -900 ? Double.NaN : lon});
                    } catch (NumberFormatException ignored) {
                        // a damaged group is left out
                    }
                }
                d.add(e);
            }
        } catch (RuntimeException ignored) {
            // a damaged diary starts again
        }
        return d;
    }
}
