package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The eye count (3.12): Meteor Watch on the Pixel Watch while the phone photographs. One phone can't run Meteor Watch
 * and a session at once (the camera is busy), so the eyes count on the wrist instead: a tap on the watch's dark red face
 * for each meteor, a press and hold for a fireball, the crown (or a swipe) for "from the radiant" or not. The watch sends
 * its tally to the phone over the watch link while the phone lies screen-down shooting, and the phone keeps it by night.
 * <p>
 * Afterwards the shower picture puts the two together. Each tap is matched to a meteor the camera caught when it falls in
 * that meteor's frame, give or take {@link #MATCH_MS} (a reaction, and the two clocks), and no tap or camera meteor is
 * matched twice: the matching with the most pairs and, among those, the least time apart, with a pair whose "from the
 * radiant" or fireball doesn't agree with what the camera measured costing a little more ({@link #match}). A matched
 * tap borrows the camera meteor's direction (and so its shower); the eye's other meteors keep what the crown said. The
 * eye count then gives the shower's rate with Meteor Watch's own sums ({@link MeteorWatch#night}), the faintest stars
 * taken from the session's own sky reading (its photo's measured sky brightness, as a sky-quality meter would read it).
 * <p>
 * The watch's tally on the link, and in the phone's file, is plain text: the taps as seconds after the count began,
 * each with a letter (r: from the radiant, l: not from it; R and L: a fireball), and the stretches the count was open
 * as seconds, so a whole night's count fits in a message: "12.3r;45.0l;60.2R" and "0-3600;3720-7200".
 */
public final class EyeCount {
    private EyeCount() {}

    /** A tap matches a camera meteor whose frame it falls in, give or take this (ms). */
    public static final long MATCH_MS = 3000;
    /** What a pair costs more when the eye's "from the radiant", or its fireball, disagrees with the camera's (ms). */
    static final double DISAGREE_MS = 600;
    /** A tap left unmatched costs this (more than any pair), so the most pairs come first. */
    static final double UNMATCHED = 1e7;
    /** A camera meteor at least this bright (magnitude) is a fireball as the camera sees it. */
    public static final double FIREBALL_MAG = -3;
    /** The counts kept in the phone's file. */
    static final int KEEP = 60;
    /** The most taps the watch sends in one message (about 1.2 KB of text: the internet way takes small messages). */
    public static final int CHUNK = 150;

    // ------------------------------------------------------------------------------------------------
    // a tap, and a night's count

    /** One meteor tapped on the watch. */
    public static final class Tap {
        /** When (UTC ms, the watch's clock). */
        public long utcMs;
        /** Not from the radiant (the crown or a swipe said so); brighter than Venus (a press and hold). */
        public boolean lone, fireball;

        public Tap() {}

        public Tap(long utcMs, boolean lone, boolean fireball) {
            this.utcMs = utcMs;
            this.lone = lone;
            this.fireball = fireball;
        }
    }

    /** A count from the watch: when it began, its taps, and the stretches its face was open (looking). */
    public static final class Count {
        public String id = "";
        /** The evening's date of its night ("2026-12-13"). */
        public String night = "";
        public long startMs;
        public final List<Tap> taps = new ArrayList<Tap>();
        /** Each {from, to} (UTC ms) the watch's count was open. */
        public final List<long[]> open = new ArrayList<long[]>();
        /** When the phone last heard it (UTC ms). */
        public long heardMs;

        /** The taps in the order they came. */
        public List<Tap> sorted() {
            List<Tap> out = new ArrayList<Tap>(taps);
            Collections.sort(out, new Comparator<Tap>() {
                @Override
                public int compare(Tap a, Tap b) {
                    return Long.compare(a.utcMs, b.utcMs);
                }
            });
            return out;
        }

        public int fireballs() {
            int n = 0;
            for (Tap t : taps) if (t.fireball) n++;
            return n;
        }

        /** The looking: the open stretches in order (or, without them, a minute either side of the taps). */
        public List<long[]> looking() {
            List<long[]> out = new ArrayList<long[]>();
            for (long[] o : open) if (o[1] > o[0]) out.add(new long[]{o[0], o[1]});
            if (out.isEmpty() && !taps.isEmpty()) {
                List<Tap> s = sorted();
                out.add(new long[]{s.get(0).utcMs - 60_000L, s.get(s.size() - 1).utcMs + 60_000L});
            }
            Collections.sort(out, new Comparator<long[]>() {
                @Override
                public int compare(long[] a, long[] b) {
                    return Long.compare(a[0], b[0]);
                }
            });
            // overlapping stretches (two counts of one night) as one
            List<long[]> merged = new ArrayList<long[]>();
            for (long[] o : out) {
                long[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
                if (last != null && o[0] <= last[1]) last[1] = Math.max(last[1], o[1]);
                else merged.add(o);
            }
            return merged;
        }

        /** Whether a moment was inside the looking. */
        public boolean looked(double ms) {
            for (long[] o : looking()) if (ms >= o[0] && ms <= o[1]) return true;
            return false;
        }
    }

    /** "12.3r;45.0l;60.2R": the taps as the link carries them, seconds after {@code t0}. */
    public static String tapsText(long t0, List<Tap> taps) {
        StringBuilder b = new StringBuilder();
        for (Tap t : taps) {
            if (b.length() > 0) b.append(';');
            b.append(String.format(Locale.US, "%.1f", (t.utcMs - t0) / 1000.0));
            b.append(t.fireball ? (t.lone ? 'L' : 'R') : (t.lone ? 'l' : 'r'));
        }
        return b.toString();
    }

    /** The taps back from {@link #tapsText} (a piece it can't read is left out). */
    public static List<Tap> parseTaps(long t0, String s) {
        List<Tap> out = new ArrayList<Tap>();
        if (s == null) return out;
        for (String p : s.split(";")) {
            p = p.trim();
            if (p.length() < 2) continue;
            char k = p.charAt(p.length() - 1);
            if ("rlRL".indexOf(k) < 0) continue;
            try {
                double sec = Double.parseDouble(p.substring(0, p.length() - 1));
                if (Double.isNaN(sec) || Double.isInfinite(sec) || sec < -86_400 || sec > 3 * 86_400) continue;
                out.add(new Tap(t0 + Math.round(sec * 1000), k == 'l' || k == 'L', k == 'R' || k == 'L'));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    /** "0-3600;3720-7200": the open stretches, seconds after {@code t0}. */
    public static String openText(long t0, List<long[]> open) {
        StringBuilder b = new StringBuilder();
        for (long[] o : open) {
            if (b.length() > 0) b.append(';');
            b.append((o[0] - t0) / 1000).append('-').append((o[1] - t0) / 1000);
        }
        return b.toString();
    }

    public static List<long[]> parseOpen(long t0, String s) {
        List<long[]> out = new ArrayList<long[]>();
        if (s == null) return out;
        for (String p : s.split(";")) {
            int k = p.indexOf('-', 1);
            if (k < 0) continue;
            try {
                long a = Long.parseLong(p.substring(0, k).trim()), b = Long.parseLong(p.substring(k + 1).trim());
                if (b >= a && b - a < 86_400L) out.add(new long[]{t0 + a * 1000, t0 + b * 1000});
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    /** The night a moment belongs to (its evening's date, noon to noon). */
    public static String nightOf(long ms, TimeZone tz) {
        return ShowerPicture.nightOf(ms, tz);
    }

    // ------------------------------------------------------------------------------------------------
    // the phone's file: the counts by night

    /** The counts the phone has heard, the newest last. */
    public static final class Book {
        public final List<Count> counts = new ArrayList<Count>();

        /** A count heard again (its whole tally): it replaces what was kept for it. */
        public void put(Count c) {
            for (int i = counts.size() - 1; i >= 0; i--) if (counts.get(i).id.equals(c.id)) counts.remove(i);
            counts.add(c);
            while (counts.size() > KEEP) counts.remove(0);
        }

        public Count byId(String id) {
            for (Count c : counts) if (c.id.equals(id)) return c;
            return null;
        }

        /** A night's taps and looking, from every count of it (one taps' twin from two counts kept once), or null. */
        public Count night(String night) {
            Count out = null;
            for (Count c : counts) {
                if (!c.night.equals(night)) continue;
                if (out == null) {
                    out = new Count();
                    out.id = c.id;
                    out.night = night;
                    out.startMs = c.startMs;
                }
                out.startMs = Math.min(out.startMs, c.startMs);
                out.heardMs = Math.max(out.heardMs, c.heardMs);
                out.open.addAll(c.open);
                for (Tap t : c.taps) {
                    boolean twin = false;
                    for (Tap o : out.taps) twin |= Math.abs(o.utcMs - t.utcMs) < 50;
                    if (!twin) out.taps.add(t);
                }
            }
            return out;
        }

        /**
         * A tally heard from the watch: its taps from number {@code from} on (0: the whole tally; the ones before kept as
         * the phone has them, since a long night's tally comes a piece at a time, {@link #CHUNK} taps to a message) and
         * its open stretches. Returns the count as the phone now keeps it (null: not a tally).
         */
        public Count heard(String id, long t0, int from, String taps, String open, long nowMs, TimeZone tz) {
            Count c = fromLink(id, t0, taps, open, nowMs, tz);
            if (c == null) return null;
            Count old = byId(id);
            if (from > 0 && old != null && old.startMs == t0) {
                List<Tap> head = new ArrayList<Tap>(old.sorted().subList(0, Math.min(from, old.taps.size())));
                head.addAll(c.taps);
                c.taps.clear();
                c.taps.addAll(head);
            }
            put(c);
            return c;
        }

        public String toJson() {
            Json j = new Json().obj();
            j.put("v", 1);
            j.arr("counts");
            for (Count c : counts) {
                j.obj().put("id", c.id).put("night", c.night).put("t0", c.startMs).put("heard", c.heardMs)
                        .put("taps", tapsText(c.startMs, c.sorted())).put("open", openText(c.startMs, c.open)).end();
            }
            j.end();
            return j.end().toString();
        }

        /** What {@link #toJson} wrote (an empty book for anything else). */
        public static Book fromJson(String text) {
            Book b = new Book();
            if (text == null || text.trim().isEmpty()) return b;
            try {
                JsonTree.Obj o = JsonTree.object(text);
                if (o == null) return b;
                for (JsonTree.Obj e : o.objs("counts")) {
                    Count c = new Count();
                    c.id = e.str("id", "");
                    c.night = e.str("night", "");
                    c.startMs = e.lng("t0", 0);
                    c.heardMs = e.lng("heard", 0);
                    if (c.id.isEmpty() || c.night.isEmpty() || c.startMs <= 0) continue;
                    c.taps.addAll(parseTaps(c.startMs, e.str("taps", "")));
                    c.open.addAll(parseOpen(c.startMs, e.str("open", "")));
                    b.counts.add(c);
                }
            } catch (RuntimeException ignored) {
                // a file it can't read: an empty book
            }
            return b;
        }
    }

    /** A count from the watch's tally message (its id, start, taps and open stretches), or null if it isn't one. */
    public static Count fromLink(String id, long t0, String taps, String open, long nowMs, TimeZone tz) {
        if (id == null || id.isEmpty() || id.length() > 40 || t0 <= 0 || t0 > nowMs + 3600_000L) return null;
        Count c = new Count();
        c.id = id;
        c.startMs = t0;
        c.night = nightOf(t0, tz);
        c.heardMs = nowMs;
        c.taps.addAll(parseTaps(t0, taps));
        c.open.addAll(parseOpen(t0, open));
        return c;
    }

    // ------------------------------------------------------------------------------------------------
    // the eye's taps matched to the camera's meteors

    /** The matching: for each tap the camera meteor it was matched to (-1: none), and back. */
    public static final class Match {
        public final int[] tapToCam, camToTap;
        public int pairs;

        Match(int taps, int cams) {
            tapToCam = new int[taps];
            camToTap = new int[cams];
            Arrays.fill(tapToCam, -1);
            Arrays.fill(camToTap, -1);
        }
    }

    /** A camera meteor's frame: from its exposure's start to its end (UTC ms; NaN: no clock). */
    static double[] window(MeteorLog.Meteor m) {
        double a = m.fromMs, b = Double.isNaN(m.toMs) ? m.fromMs : m.toMs;
        return new double[]{Math.min(a, b), Math.max(a, b)};
    }

    /**
     * What pairing tap {@code t} with camera meteor {@code m} costs (ms), or NaN when they can't be the same meteor: how
     * far the tap is outside the meteor's frame (none inside it) up to {@link #MATCH_MS}, a little more where the eye's
     * "from the radiant" disagrees with the shower the camera put it down to, or its fireball with the camera's brightness,
     * and a hair for the distance from the frame's middle so that ties always come out the same way.
     */
    static double cost(Tap t, MeteorLog.Meteor m) {
        double[] w = window(m);
        if (Double.isNaN(w[0])) return Double.NaN;
        double d = Math.max(0, Math.max(w[0] - t.utcMs, t.utcMs - w[1]));
        if (d > MATCH_MS) return Double.NaN;
        double c = d;
        if (m.attributed && t.lone != (m.shower == null)) c += DISAGREE_MS;
        if (!Double.isNaN(m.mag) && t.fireball != (m.mag <= FIREBALL_MAG)) c += DISAGREE_MS;
        return c + 1e-4 * Math.abs(t.utcMs - (w[0] + w[1]) / 2);
    }

    /**
     * Matches the eye's taps to the camera's meteors, each at most once: within each group of taps and meteors that
     * could be paired (linked by frames give or take {@link #MATCH_MS}), the assignment with the most pairs and the least
     * cost ({@link #cost}), worked out exactly (the Hungarian method, a tap's own "unmatched" as a column of its own).
     */
    public static Match match(List<Tap> taps, List<MeteorLog.Meteor> cams) {
        int n = taps.size(), m = cams.size();
        Match out = new Match(n, m);
        if (n == 0 || m == 0) return out;
        // which pairs could be: the meteors in the order their frames start, swept along the taps
        Integer[] byStart = new Integer[m];
        for (int j = 0; j < m; j++) byStart[j] = j;
        final List<MeteorLog.Meteor> fc = cams;
        Arrays.sort(byStart, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Double.compare(nanLast(window(fc.get(a))[0]), nanLast(window(fc.get(b))[0]));
            }
        });
        int[] parent = new int[n + m];
        for (int k = 0; k < parent.length; k++) parent[k] = k;
        List<int[]> edges = new ArrayList<int[]>();
        for (int i = 0; i < n; i++) {
            Tap t = taps.get(i);
            for (Integer j : byStart) {
                double[] w = window(cams.get(j));
                if (Double.isNaN(w[0]) || w[0] - MATCH_MS > t.utcMs) break;
                if (!Double.isNaN(cost(t, cams.get(j)))) {
                    edges.add(new int[]{i, j});
                    union(parent, i, n + j);
                }
            }
        }
        // each group on its own
        List<List<Integer>> groupTaps = new ArrayList<List<Integer>>(), groupCams = new ArrayList<List<Integer>>();
        int[] groupOf = new int[n + m];
        Arrays.fill(groupOf, -1);
        for (int[] e : edges) {
            int r = find(parent, e[0]);
            if (groupOf[r] < 0) {
                groupOf[r] = groupTaps.size();
                groupTaps.add(new ArrayList<Integer>());
                groupCams.add(new ArrayList<Integer>());
            }
        }
        for (int i = 0; i < n; i++) {
            int g = groupOf[find(parent, i)];
            if (g >= 0) groupTaps.get(g).add(i);
        }
        for (int j = 0; j < m; j++) {
            int g = groupOf[find(parent, n + j)];
            if (g >= 0) groupCams.get(g).add(j);
        }
        for (int g = 0; g < groupTaps.size(); g++) {
            List<Integer> ti = groupTaps.get(g), cj = groupCams.get(g);
            int rows = ti.size(), cols = cj.size() + rows;
            double[][] a = new double[rows][cols];
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    if (c < cj.size()) {
                        double v = cost(taps.get(ti.get(r)), cams.get(cj.get(c)));
                        a[r][c] = Double.isNaN(v) ? 1e12 : v;
                    } else {
                        a[r][c] = c - cj.size() == r ? UNMATCHED : 1e12;
                    }
                }
            }
            int[] col = hungarian(a);
            for (int r = 0; r < rows; r++) {
                int c = col[r];
                if (c < 0 || c >= cj.size() || a[r][c] >= UNMATCHED) continue;
                int i = ti.get(r), j = cj.get(c);
                out.tapToCam[i] = j;
                out.camToTap[j] = i;
                out.pairs++;
            }
        }
        return out;
    }

    private static double nanLast(double v) {
        return Double.isNaN(v) ? Double.MAX_VALUE : v;
    }

    private static int find(int[] p, int x) {
        while (p[x] != x) {
            p[x] = p[p[x]];
            x = p[x];
        }
        return x;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }

    /**
     * The least-cost assignment of every row to its own column (rows no more than columns): the Hungarian method with
     * potentials (Kuhn 1955, Munkres 1957), O(rows² columns). For each row, its column.
     */
    static int[] hungarian(double[][] a) {
        int n = a.length, m = a[0].length;
        double[] u = new double[n + 1], v = new double[m + 1];
        int[] p = new int[m + 1], way = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            p[0] = i;
            int j0 = 0;
            double[] minv = new double[m + 1];
            Arrays.fill(minv, Double.MAX_VALUE);
            boolean[] used = new boolean[m + 1];
            do {
                used[j0] = true;
                int i0 = p[j0], j1 = -1;
                double delta = Double.MAX_VALUE;
                for (int j = 1; j <= m; j++) {
                    if (used[j]) continue;
                    double cur = a[i0 - 1][j - 1] - u[i0] - v[j];
                    if (cur < minv[j]) {
                        minv[j] = cur;
                        way[j] = j0;
                    }
                    if (minv[j] < delta) {
                        delta = minv[j];
                        j1 = j;
                    }
                }
                for (int j = 0; j <= m; j++) {
                    if (used[j]) {
                        u[p[j]] += delta;
                        v[j] -= delta;
                    } else {
                        minv[j] -= delta;
                    }
                }
                j0 = j1;
            } while (p[j0] != 0);
            do {
                int j1 = way[j0];
                p[j0] = p[j1];
                j0 = j1;
            } while (j0 != 0);
        }
        int[] col = new int[n];
        Arrays.fill(col, -1);
        for (int j = 1; j <= m; j++) if (p[j] > 0) col[p[j] - 1] = j - 1;
        return col;
    }

    // ------------------------------------------------------------------------------------------------
    // the rate from the eye's count

    /**
     * The eye's count as a Meteor Watch, for its sums: looking through the count's open stretches (the gaps between them
     * as pauses), each tap a meteor at its moment, of the camera's shower where the tap was matched (its direction
     * borrowed), else of {@code shower} when it was from the radiant (a lone one otherwise), the fireballs as tapped, and
     * the darkness {@code lm} found as {@code how}.
     */
    public static MeteorWatch.Watch watch(Count c, Match mt, List<MeteorLog.Meteor> cams, MeteorShowers.Shower shower,
                                          double latDeg, double lonDeg, double lm, String how) {
        List<long[]> look = c.looking();
        long start = look.isEmpty() ? c.startMs : look.get(0)[0], end = look.isEmpty() ? c.startMs : look.get(look.size() - 1)[1];
        MeteorWatch.Watch w = MeteorWatch.Watch.begin(start, latDeg, lonDeg, lm, how, 0);
        for (int k = 1; k < look.size(); k++) {
            w.pause(look.get(k - 1)[1]);
            w.resume(look.get(k)[0]);
        }
        for (int i = 0; i < c.taps.size(); i++) {
            Tap t = c.taps.get(i);
            MeteorWatch.Meteor m = new MeteorWatch.Meteor();
            m.utcMs = t.utcMs;
            m.fireball = t.fireball;
            int j = mt != null && i < mt.tapToCam.length ? mt.tapToCam[i] : -1;
            if (j >= 0 && cams != null) {
                MeteorLog.Meteor cm = cams.get(j);
                m.shower = cm.shower != null ? cm.shower.code : "";
                if (!Double.isNaN(cm.ra0)) {
                    m.a = Astro.vec(cm.ra0 * Astro.DEG, cm.dec0 * Astro.DEG);
                    m.b = Astro.vec(cm.ra1 * Astro.DEG, cm.dec1 * Astro.DEG);
                }
            } else {
                m.shower = !t.lone && shower != null ? shower.code : "";
            }
            w.meteors.add(m);
        }
        Collections.sort(w.meteors, new Comparator<MeteorWatch.Meteor>() {
            @Override
            public int compare(MeteorWatch.Meteor a, MeteorWatch.Meteor b) {
                return Long.compare(a.utcMs, b.utcMs);
            }
        });
        w.end(Math.max(end, start));
        return w;
    }

    /** The night's shower for the eye's "from the radiant" taps: the picture's, else the busiest worth a watch then (null: none). */
    public static MeteorShowers.Shower shower(MeteorShowers.Shower picture, long atMs, double latDeg) {
        if (picture != null) return picture;
        return busiest(atMs, latDeg);
    }

    /** A shower's dark night: the Sun this far down (degrees) at least. */
    public static final double DARK_DEG = -12;

    /**
     * The shower to count on a shower's dark night at a place (degrees): the busiest worth a watch, once the Sun is 12°
     * down; null in the day or twilight, or with no shower worth a watch.
     */
    public static MeteorShowers.Shower darkShower(long atMs, double latDeg, double lonDeg) {
        if (Double.isNaN(latDeg) || Double.isNaN(lonDeg)) return null;
        // (Tonight's sums take the place in radians)
        if (Tonight.sunAlt(atMs, latDeg * Astro.DEG, lonDeg * Astro.DEG) > DARK_DEG) return null;
        return busiest(atMs, latDeg);
    }

    /** The busiest shower worth a watch at a moment from this latitude (its ZHR then), or null. */
    public static MeteorShowers.Shower busiest(long atMs, double latDeg) {
        if (Double.isNaN(latDeg)) return null;
        double lon = MeteorShowers.solarLongitude(Astro.jdUtc(atMs));
        MeteorShowers.Shower best = null;
        for (MeteorShowers.Shower s : MeteorWatch.watchable(atMs, latDeg)) if (best == null || s.zhr(lon) > best.zhr(lon)) best = s;
        return best;
    }

    /** The faintest stars seen by eye from a photo's measured sky brightness (magnitudes per square arcsecond; NaN: none). */
    public static double lmFromSky(double skyMag) {
        return Double.isNaN(skyMag) ? Double.NaN : SkyReading.nelm(skyMag);
    }

    // ------------------------------------------------------------------------------------------------
    // what the shower picture says and draws

    /** The eye and the camera, put together for the shower picture. */
    public static final class Together {
        public Count count;
        public Match match;
        public List<MeteorLog.Meteor> cams;
        public MeteorShowers.Shower shower;
        /** Taps matched, only the eye's, and the camera's meteors while the eye looked that it didn't tap. */
        public int pairs, eyeOnly, cameraOnly;
        /** The rate from the eye's count (null: no shower to count for). */
        public MeteorWatch.Night night;
        public double lm = Double.NaN;
        public String lmHow = "";
        public final List<String> lines = new ArrayList<String>();
    }

    /**
     * Puts a night's eye count beside its camera meteors: the matching, the counts, the rate (the shower's, with the
     * darkness from the night's sky reading, {@code skyMag}; a suburb's when there's none) and the card's lines.
     */
    public static Together together(Count c, List<MeteorLog.Meteor> cams, MeteorShowers.Shower pictureShower, double latDeg,
                                    double lonDeg, double skyMag, long nowMs, TimeZone tz) {
        Together t = new Together();
        t.count = c;
        t.cams = cams;
        List<Tap> taps = c.taps;
        t.match = match(taps, cams);
        t.pairs = t.match.pairs;
        t.eyeOnly = taps.size() - t.pairs;
        for (int j = 0; j < cams.size(); j++) {
            if (t.match.camToTap[j] < 0 && c.looked(window(cams.get(j))[0])) t.cameraOnly++;
        }
        long first = taps.isEmpty() ? c.startMs : c.sorted().get(0).utcMs;
        t.shower = shower(pictureShower, first, latDeg);
        t.lm = lmFromSky(skyMag);
        t.lmHow = Double.isNaN(t.lm) ? "a guess: a suburb" : "the photo's own sky reading";
        if (!Double.isNaN(latDeg) && !Double.isNaN(lonDeg) && t.shower != null) {
            MeteorWatch.Watch w = watch(c, t.match, cams, t.shower, latDeg, lonDeg, Double.isNaN(t.lm) ? MeteorWatch.DEFAULT_LM : t.lm, t.lmHow);
            t.night = MeteorWatch.night(w, t.shower, nowMs);
        }
        words(t, tz);
        return t;
    }

    private static void words(Together t, TimeZone tz) {
        List<String> l = t.lines;
        Count c = t.count;
        int n = c.taps.size();
        List<Tap> s = c.sorted();
        String when = n == 0 ? "" : n == 1 ? ", at " + Tonight.clock(s.get(0).utcMs, tz)
                : ", " + Tonight.clock(s.get(0).utcMs, tz) + " to " + Tonight.clock(s.get(n - 1).utcMs, tz);
        l.add("Your eyes: " + (n == 1 ? "1 meteor" : n + " meteors") + " tapped on the watch" + when + ".");
        if (t.pairs > 0) {
            int members = 0;
            for (int j = 0; j < t.cams.size(); j++) if (t.match.camToTap[j] >= 0 && t.cams.get(j).shower != null) members++;
            String kinds = t.shower != null && members > 0 ? ": " + members + " " + (members == 1 ? t.shower.member : MeteorWatch.plural(t.shower.member))
                    + (t.pairs - members > 0 ? ", " + (t.pairs - members) + " other" + (t.pairs - members == 1 ? "" : "s") : "") : "";
            l.add((t.pairs == 1 ? "1 of them is" : t.pairs + " of them are") + " in the photos too (ringed on the picture), so "
                    + (t.pairs == 1 ? "it has its" : "they have their") + " directions" + kinds + ".");
        } else if (!t.cams.isEmpty()) {
            l.add("None of them is in the photos: the camera sees only its patch of the sky.");
        }
        if (t.eyeOnly > 0) {
            l.add((t.eyeOnly == 1 ? "1 only your eyes caught" : t.eyeOnly + " only your eyes caught")
                    + ": they saw the whole sky, the camera only its patch.");
        }
        if (t.cameraOnly > 0) {
            l.add("The camera caught " + (t.cameraOnly == 1 ? "1 meteor" : t.cameraOnly + " meteors") + " your eyes missed while you counted.");
        }
        int fb = c.fireballs();
        if (fb > 0) l.add(fb == 1 ? "A fireball!" : fb + " fireballs!");
        MeteorWatch.Night nt = t.night;
        if (nt != null && t.shower != null) {
            String sky = String.format(Locale.US, " (your sky: stars to magnitude %.1f, from %s)",
                    Double.isNaN(t.lm) ? MeteorWatch.DEFAULT_LM : t.lm, t.lmHow);
            if (!Double.isNaN(nt.zhr) && nt.counted > 0) {
                l.add(String.format(Locale.US, "From your count, the %s' rate (ZHR): %d ± %d. The IMO expected %d%s.",
                        t.shower.name, Math.round(nt.zhr), Math.round(nt.err), Math.round(nt.predicted), sky));
            } else {
                l.add("Not enough counting with the " + t.shower.member + " radiant up high for a rate"
                        + (Double.isNaN(nt.predicted) ? "" : String.format(Locale.US, " (the IMO expected %d)", Math.round(nt.predicted))) + ".");
            }
        }
    }

    /** The middle of each matched camera meteor's line on the picture, ringed: the eye saw it too. How many were ringed. */
    public static int mark(Painter g, ShowerPicture.Picture p, Together t) {
        if (t == null || t.match == null) return 0;
        float s = p.w / 2000f;
        int n = 0;
        for (ShowerPicture.Line l : p.lines) {
            int j = t.cams.indexOf(l.m);
            if (j < 0 || t.match.camToTap[j] < 0) continue;
            float x = (float) ((l.x0 + l.x1) / 2), y = (float) ((l.y0 + l.y1) / 2);
            g.ring(x, y, 22 * s, 3f * s, 0xE0FFFFFF);
            n++;
        }
        return n;
    }

    /** The strip's colours: the eye's taps matched, only the eye's, a fireball, the camera's not tapped, the words. */
    public static final int MATCHED = 0xFFFFD54F, EYE = 0xFFFFFFFF, FIRE = 0xFFFFAB40, CAMERA = 0xFF78909C, WORDS = 0xFFB0BEC5;

    /** What {@link #strip} drew. */
    public static final class Strip {
        public int eyeTicks, cameraTicks, links;
    }

    /**
     * The night as a strip {@code w} x {@code h}: the time along it (the hours marked), the stretches the eye counted
     * shaded, the eye's taps above the line (gold when the camera has it too, white when only the eye does, orange
     * fireballs taller) and the camera's meteors below (gold when tapped, grey when not), each pair joined.
     */
    public static Strip strip(Painter g, int w, int h, Together t, TimeZone tz) {
        Strip out = new Strip();
        g.gradient(0, 0, w, h, 0xFF0B1426, 0xFF03060D);
        Count c = t.count;
        List<long[]> look = c.looking();
        double t0 = Double.MAX_VALUE, t1 = -Double.MAX_VALUE;
        for (long[] o : look) {
            t0 = Math.min(t0, o[0]);
            t1 = Math.max(t1, o[1]);
        }
        for (Tap x : c.taps) {
            t0 = Math.min(t0, x.utcMs);
            t1 = Math.max(t1, x.utcMs);
        }
        if (t0 > t1) return out;
        if (t1 - t0 < 10 * 60_000L) {
            double mid = (t0 + t1) / 2;
            t0 = mid - 5 * 60_000L;
            t1 = mid + 5 * 60_000L;
        }
        float pad = w * 0.04f, size = h * 0.11f, mid = h * 0.52f, x0 = pad, x1 = w - pad;
        double span = t1 - t0;
        for (long[] o : look) {
            float a = (float) (x0 + (o[0] - t0) / span * (x1 - x0)), b = (float) (x0 + (o[1] - t0) / span * (x1 - x0));
            g.line(a, mid, Math.max(a + 1, b), mid, h * 0.30f, 0x26FFFFFF);
        }
        g.line(x0, mid, x1, mid, Math.max(1f, h * 0.008f), 0x80FFFFFF);
        // the hours
        long hour = 3600_000L;
        for (long k = (long) Math.ceil(t0 / hour) * hour; k <= t1; k += hour) {
            float x = (float) (x0 + (k - t0) / span * (x1 - x0));
            g.line(x, mid - h * 0.03f, x, mid + h * 0.03f, Math.max(1f, h * 0.008f), 0xB0FFFFFF);
            String lab = Tonight.clock(k, tz);
            float lw = g.width(lab, size * 0.8f, false);
            g.text(lab, Math.max(0, Math.min(w - lw, x - lw / 2)), h - size * 0.25f, size * 0.8f, false, WORDS);
        }
        g.text("Your taps", pad, size * 1.05f, size, true, EYE);
        String cam = "The camera";
        g.text(cam, pad, h - size * 1.45f, size * 0.9f, true, CAMERA);
        float up = h * 0.17f, down = h * 0.13f;
        for (int i = 0; i < c.taps.size(); i++) {
            Tap x = c.taps.get(i);
            float px = (float) (x0 + (x.utcMs - t0) / span * (x1 - x0));
            boolean matched = t.match.tapToCam[i] >= 0;
            float top = mid - (x.fireball ? up * 1.45f : up);
            g.line(px, mid - h * 0.02f, px, top, Math.max(1.5f, w * 0.0025f), x.fireball ? FIRE : matched ? MATCHED : EYE);
            out.eyeTicks++;
            if (matched) {
                double[] wnd = window(t.cams.get(t.match.tapToCam[i]));
                float cx = (float) (x0 + ((wnd[0] + wnd[1]) / 2 - t0) / span * (x1 - x0));
                g.line(px, mid - h * 0.02f, cx, mid + h * 0.02f, Math.max(1f, w * 0.0012f), 0xC0FFD54F);
                out.links++;
            }
        }
        for (int j = 0; j < t.cams.size(); j++) {
            double[] wnd = window(t.cams.get(j));
            if (Double.isNaN(wnd[0]) || wnd[0] < t0 - 60_000L || wnd[1] > t1 + 60_000L) continue;
            float px = (float) (x0 + ((wnd[0] + wnd[1]) / 2 - t0) / span * (x1 - x0));
            boolean tapped = t.match.camToTap[j] >= 0;
            g.line(px, mid + h * 0.02f, px, mid + down, Math.max(1.5f, w * 0.0025f), tapped ? MATCHED : CAMERA);
            out.cameraTicks++;
        }
        return out;
    }
}
