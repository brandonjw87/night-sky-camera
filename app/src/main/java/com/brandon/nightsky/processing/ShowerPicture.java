package com.brandon.nightsky.processing;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.TimeZone;

/**
 * The shower picture (3.10): every meteor of a night, from every session of it, drawn on one sky where it crossed among
 * the stars. The sky is a star chart in the gnomonic projection centred on the shower's radiant: the one map that draws
 * every great circle as a straight line, and a meteor's path across the sky is a great circle, so the shower's meteors
 * come out as straight lines that all point back to the radiant, as parallel paths seen from inside the stream do
 * (Snyder 1987, Map Projections: A Working Manual, USGS PP 1395). The stars are the app's catalogue's, the
 * constellations' figures are drawn among them, the shower's meteors are gold and the others grey, the radiant is
 * marked, and "Trace them back" draws each line on backwards, faintly, so they're seen to meet.
 * <p>
 * Where they meet is measured from the meteors alone, never from the shower's list: each meteor's path is a great
 * circle, the plane through it and the Earth's middle has a normal n, and the radiant r lies in the plane of every one
 * of its meteors, so it is the direction that makes the sum of (n . r)^2 smallest: the eigenvector with the smallest
 * eigenvalue of the sum of the normals' outer products, each weighted by how well its line is known. The lines that
 * don't point back to it (sporadic meteors, a satellite taken for a meteor) are left out: the spot the most lines pass
 * near is found first among the crossings of pairs of lines, then refined, leaving out the lines more than three of
 * their sigmas from it, until the same lines are in. Then it's compared with the shower's radiant for the night (its
 * place on the IMO's list moved by its drift, and towards the zenith by the Earth's pull, as the meteors saw it). A
 * night of sporadic meteors has no such spot: about as many lines would pass near the best one by chance.
 * <p>
 * A night runs from noon to noon (the evening's date, as the sessions page counts nights); its meteors come from each
 * session's list ({@link PostProcessor#METEORS_CSV}, written by {@link MeteorLog#csv}), each once. The picture is drawn
 * as a plan (where everything goes, {@link #plan}), the sky with its stars ({@link #sky}) and the lines and words over it
 * ({@link #paint}, through a {@link Painter}: the app's Canvas, the tests' AWT); {@link #replay} makes the night's
 * meteors appear one by one, in the order they flew, as an animated GIF.
 */
public final class ShowerPicture {
    private ShowerPicture() {}

    static final double DEG = Astro.DEG;
    /** The farthest from the radiant the picture reaches (degrees): a gnomonic map stretches without end towards 90. */
    public static final double REACH_DEG = 70;
    /** The picture shows at least this far round the radiant (degrees). */
    static final double MIN_HALF_DEG = 16;
    /**
     * How far a shower's meteors' own radiants spread round its radiant (degrees, one sigma; the list's are 1 to 3), for
     * a line pointing back to a spot.
     */
    static final double SPREAD_DEG = 1.5;
    /** How well a meteor's ends are known (its photo's pixels, as {@link MeteorShowers} takes them), and the photo's scale when its list doesn't say (degrees a pixel). */
    static final double END_PX = 2.0, DEG_PER_PX = 0.02;
    /** A line points back to a spot when it passes within this many of its sigmas of it. */
    static final double CUT = 3;
    /** Fewest lines that can show a radiant, and the most pairs of lines tried as where they meet. */
    public static final int MIN_LINES = 4;
    static final int MAX_PAIRS = 6000;
    /** A spot is clear when as many lines would meet anywhere in the sky by chance less often than this. */
    static final double CLEAR_P = 0.01;
    /** A line shorter than this (degrees) can't say which way it points. */
    static final double MIN_LENGTH_DEG = 0.3;
    /** A meteor is seen at most this far from its radiant (degrees; {@link MeteorShowers#MAX_DISTANCE}). */
    static final double MAX_FROM_DEG = MeteorShowers.MAX_DISTANCE;
    /** The measured radiant this near a shower's (degrees) is that shower's: its Sky Hunt card is caught. */
    public static final double MATCH_DEG = 5;
    /** The colours: the shower's meteors, the others, the words. */
    public static final int GOLD = 0xFFFFD54F, GREY = 0xFFB0BEC5, WHITE = 0xFFFFFFFF, DIM = 0xFF90A4AE;
    static final int SKY_TOP = 0xFF0B1426, SKY_BOTTOM = 0xFF03060D, BAND = 0xFF05070C;

    // ------------------------------------------------------------------------------------------------
    // The night's meteors

    /** One session of the night. */
    public static final class Session {
        /** Its folder's name ("session_20261213_221500"). */
        public String folder = "";
        /** When it began (Unix ms; 0 if unknown) and how long it was set to run (s). */
        public long startMs;
        public int durationSec;
        /** Where it was (degrees; NaN if unknown). */
        public double lat = Double.NaN, lon = Double.NaN;
        /** The meteors in its list, and those of them it couldn't place on the sky (the stars weren't found: cloud). */
        public int meteors, unplaced;
    }

    /** A night's meteors, from every session of it. */
    public static final class Night {
        /** The evening's date ("2026-12-13"; "" when the session's start isn't known). */
        public String date = "";
        /** Its sessions, in the order they began. */
        public final List<Session> sessions = new ArrayList<Session>();
        /** Every meteor placed on the sky, each once, in the order they flew; and the session each came from. */
        public final List<MeteorLog.Meteor> meteors = new ArrayList<MeteorLog.Meteor>();
        public final List<Session> from = new ArrayList<Session>();
        /** Meteors left out: not placed on the sky, or in two lists (the same frame and the same ends). */
        public int unplaced, twice;
        /** When its first session began (Unix ms; 0 if unknown). */
        public long startMs;
    }

    /** The evening's date of the night a moment falls in ("2026-12-13"): noon to noon in the zone. */
    public static String nightOf(long ms, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(z);
        return f.format(new Date(ms - 12 * 3600_000L));
    }

    /** Whether a session's folder has a meteor in its list (cheap: the list's size). */
    public static boolean hasMeteors(File sessionDir) {
        File f = new File(sessionDir, PostProcessor.METEORS_CSV);
        return f.isFile() && f.length() > MeteorLog.HEADER.length() + 2;
    }

    /**
     * The night of the session in {@code folder} under {@code root}: every session that began in the same night (noon to
     * noon in zone {@code z}) and is of the same kind (a rehearsal's drawn sky only with rehearsals), with its meteors.
     * A session whose start isn't known is a night of its own.
     */
    public static Night night(File root, String folder, TimeZone z) {
        Night n = new Night();
        SessionStore base = new SessionStore(new File(root, folder));
        if (!base.dir.isDirectory()) return n;
        Properties bp = settings(base);
        long start = parseLong(bp.getProperty("capture.startWallMs"));
        boolean rehearsal = "true".equals(bp.getProperty("rehearsal"));
        List<SessionStore> mine = new ArrayList<SessionStore>();
        if (start <= 0) {
            mine.add(base);
        } else {
            n.date = nightOf(start, z);
            for (SessionStore s : SessionStore.list(root)) {
                Properties p = settings(s);
                long st = parseLong(p.getProperty("capture.startWallMs"));
                if (st <= 0 || !nightOf(st, z).equals(n.date) || "true".equals(p.getProperty("rehearsal")) != rehearsal) continue;
                mine.add(s);
            }
        }
        List<Session> ss = new ArrayList<Session>();
        List<List<MeteorLog.Meteor>> lists = new ArrayList<List<MeteorLog.Meteor>>();
        for (SessionStore s : mine) {
            Properties p = settings(s);
            Session ses = new Session();
            ses.folder = s.dir.getName();
            ses.startMs = parseLong(p.getProperty("capture.startWallMs"));
            ses.durationSec = (int) parseLong(p.getProperty("capture.durationSec", p.getProperty("durationSec")));
            ses.lat = parseDouble(p.getProperty("lat"));
            ses.lon = parseDouble(p.getProperty("lon"));
            ss.add(ses);
            lists.add(parse(s.readText(PostProcessor.METEORS_CSV)));
        }
        // the sessions in the order they began
        Integer[] order = new Integer[ss.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        final List<Session> fs = ss;
        Arrays.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Long.compare(fs.get(a).startMs, fs.get(b).startMs);
                return c != 0 ? c : fs.get(a).folder.compareTo(fs.get(b).folder);
            }
        });
        List<MeteorLog.Meteor> all = new ArrayList<MeteorLog.Meteor>();
        List<Session> of = new ArrayList<Session>();
        for (Integer k : order) {
            Session ses = ss.get(k);
            n.sessions.add(ses);
            if (n.startMs <= 0 && ses.startMs > 0) n.startMs = ses.startMs;
            for (MeteorLog.Meteor m : lists.get(k)) {
                ses.meteors++;
                if (!placed(m)) {
                    ses.unplaced++;
                    n.unplaced++;
                    continue;
                }
                boolean seen = false;
                for (MeteorLog.Meteor o : all) {
                    if (same(o, m)) {
                        seen = true;
                        break;
                    }
                }
                if (seen) {
                    n.twice++;
                    continue;
                }
                all.add(m);
                of.add(ses);
            }
        }
        // the meteors in the order they flew (those without the time by their session's start and frame)
        Integer[] by = new Integer[all.size()];
        for (int i = 0; i < by.length; i++) by[i] = i;
        final List<MeteorLog.Meteor> fa = all;
        final List<Session> fo = of;
        Arrays.sort(by, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Double.compare(when(fa.get(a), fo.get(a)), when(fa.get(b), fo.get(b)));
                return c != 0 ? c : fa.get(a).unit - fa.get(b).unit;
            }
        });
        for (Integer k : by) {
            n.meteors.add(all.get(k));
            n.from.add(of.get(k));
        }
        return n;
    }

    /** When a meteor flew (Unix ms), or its session's start when its frame's time isn't known. */
    static double when(MeteorLog.Meteor m, Session s) {
        return !Double.isNaN(m.fromMs) ? m.fromMs : s != null ? s.startMs : 0;
    }

    /** Whether a meteor is on the sky: both its ends' RA and Dec. */
    static boolean placed(MeteorLog.Meteor m) {
        return !Double.isNaN(m.ra0) && !Double.isNaN(m.dec0) && !Double.isNaN(m.ra1) && !Double.isNaN(m.dec1);
    }

    /** The same meteor in two lists: the same frame's time and the same ends (either way round). */
    static boolean same(MeteorLog.Meteor a, MeteorLog.Meteor b) {
        boolean time = Double.isNaN(a.fromMs) || Double.isNaN(b.fromMs) ? Double.isNaN(a.fromMs) && Double.isNaN(b.fromMs) && a.unit == b.unit
                : Math.abs(a.fromMs - b.fromMs) < 1;
        if (!time) return false;
        double[] a0 = Astro.vec(a.ra0 * DEG, a.dec0 * DEG), a1 = Astro.vec(a.ra1 * DEG, a.dec1 * DEG);
        double[] b0 = Astro.vec(b.ra0 * DEG, b.dec0 * DEG), b1 = Astro.vec(b.ra1 * DEG, b.dec1 * DEG);
        double tol = 0.02 * DEG;
        return Astro.sep(a0, b0) < tol && Astro.sep(a1, b1) < tol || Astro.sep(a0, b1) < tol && Astro.sep(a1, b0) < tol;
    }

    /** A session's meteor list ({@link MeteorLog#csv}) read back, by its header's names; rows it can't read are skipped. */
    public static List<MeteorLog.Meteor> parse(String csv) {
        List<MeteorLog.Meteor> out = new ArrayList<MeteorLog.Meteor>();
        if (csv == null || csv.isEmpty()) return out;
        String[] rows = csv.split("\r?\n");
        Map<String, Integer> col = new HashMap<String, Integer>();
        String[] head = rows[0].split(",", -1);
        for (int i = 0; i < head.length; i++) col.put(head[i].trim(), i);
        if (!col.containsKey("unit") || !col.containsKey("from_ra")) return out;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.S'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int k = 1; k < rows.length; k++) {
            String[] c = rows[k].split(",", -1);
            if (c.length < 2) continue;
            try {
                MeteorLog.Meteor m = new MeteorLog.Meteor();
                m.unit = Integer.parseInt(cell(c, col, "unit"));
                m.fromMs = time(f, cell(c, col, "utc_start"));
                m.toMs = time(f, cell(c, col, "utc_end"));
                String code = cell(c, col, "shower");
                m.attributed = !code.isEmpty();
                // an unknown code (a later list's shower) counts as sporadic here
                m.shower = code.isEmpty() || "SPO".equals(code) ? null : MeteorShowers.byCode(code);
                m.flew = "1".equals(cell(c, col, "direction_known"));
                m.ra0 = num(c, col, "from_ra");
                m.dec0 = num(c, col, "from_dec");
                m.ra1 = num(c, col, "to_ra");
                m.dec1 = num(c, col, "to_dec");
                m.alt0 = num(c, col, "from_alt");
                m.az0 = num(c, col, "from_az");
                m.alt1 = num(c, col, "to_alt");
                m.az1 = num(c, col, "to_az");
                m.lengthDeg = num(c, col, "length_deg");
                m.fromRadiant = num(c, col, "from_radiant_deg");
                m.mag = num(c, col, "mag");
                m.speedDegS = num(c, col, "speed_deg_s");
                m.kept = "1".equals(cell(c, col, "kept"));
                m.x0 = (float) num(c, col, "x0");
                m.y0 = (float) num(c, col, "y0");
                m.x1 = (float) num(c, col, "x1");
                m.y1 = (float) num(c, col, "y1");
                m.faint = "1".equals(cell(c, col, "faint"));
                if (placed(m)) {
                    double[] a = Astro.vec(m.ra0 * DEG, m.dec0 * DEG), b = Astro.vec(m.ra1 * DEG, m.dec1 * DEG);
                    m.con0 = Constellations.at(a);
                    m.con1 = Constellations.at(b);
                }
                out.add(m);
            } catch (NumberFormatException e) {
                // a row it can't read: left out
            }
        }
        return out;
    }

    private static String cell(String[] c, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        return i == null || i >= c.length ? "" : c[i].trim();
    }

    private static double num(String[] c, Map<String, Integer> col, String name) {
        String s = cell(c, col, name);
        return s.isEmpty() ? Double.NaN : Double.parseDouble(s);
    }

    private static double time(SimpleDateFormat f, String s) {
        if (s.isEmpty()) return Double.NaN;
        try {
            return f.parse(s).getTime();
        } catch (ParseException e) {
            return Double.NaN;
        }
    }

    private static Properties settings(SessionStore s) {
        try {
            return s.readSettings();
        } catch (IOException e) {
            return new Properties();
        }
    }

    private static long parseLong(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double parseDouble(String s) {
        try {
            return s == null ? Double.NaN : Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Where the lines meet

    /** The spot the night's meteors point back to, measured from their lines alone. */
    public static final class Fit {
        /** Where the lines meet (J2000 unit vector; null when too few lines say), and whether that's clear. */
        public double[] radiant;
        public boolean clear;
        /** For each meteor of the list: whether its line points back to the spot, and how far it passes from it (degrees; NaN: no line). */
        public final boolean[] inLine;
        public final double[] offDeg;
        /** Lines that point back to it, and lines that could say (long enough). */
        public int lines, usable;
        /** How well the spot is known (degrees, one sigma), and how many lines would pass as near it by chance. */
        public double sigmaDeg = Double.NaN, chance = Double.NaN;
        /** The odds of as many lines meeting anywhere in the sky by chance (smaller is clearer). */
        public double odds = 1;

        Fit(int n) {
            inLine = new boolean[n];
            offDeg = new double[n];
            Arrays.fill(offDeg, Double.NaN);
        }
    }

    /** One meteor's line on the sky. */
    private static final class Arc {
        int index;
        /** Its ends, the normal of its great circle's plane, its middle (J2000 unit vectors). */
        double[] a, b, n, mid;
        /** Its length, and how well its ends are known across it (radians). */
        double len, sigEnd;
    }

    private static List<Arc> arcs(List<MeteorLog.Meteor> ms) {
        List<Arc> out = new ArrayList<Arc>();
        for (int i = 0; i < ms.size(); i++) {
            MeteorLog.Meteor m = ms.get(i);
            if (!placed(m)) continue;
            Arc c = new Arc();
            c.index = i;
            c.a = Astro.vec(m.ra0 * DEG, m.dec0 * DEG);
            c.b = Astro.vec(m.ra1 * DEG, m.dec1 * DEG);
            c.len = Astro.sep(c.a, c.b);
            c.n = cross(c.a, c.b);
            if (c.len < MIN_LENGTH_DEG * DEG || !normalize(c.n)) continue;
            c.mid = new double[]{c.a[0] + c.b[0], c.a[1] + c.b[1], c.a[2] + c.b[2]};
            normalize(c.mid);
            // the photo's scale from the list's own length in pixels and degrees
            double px = Float.isNaN(m.x0) || Float.isNaN(m.x1) ? Double.NaN : Math.hypot(m.x1 - m.x0, m.y1 - m.y0);
            double degPx = px > 5 && !Double.isNaN(m.lengthDeg) ? m.lengthDeg / px : DEG_PER_PX;
            c.sigEnd = END_PX * Math.max(0.002, Math.min(0.2, degPx)) * DEG;
            out.add(c);
        }
        return out;
    }

    /**
     * Where the night's meteors point back to: the spot most of their lines pass near (each within {@link #CUT} of its
     * sigmas: the shower's spread and its line's own error there), refined as the direction nearest all their great
     * circles. Clear when at least {@link #MIN_LINES} lines meet there and that many would meet anywhere by chance less
     * often than {@link #CLEAR_P}.
     */
    public static Fit fit(List<MeteorLog.Meteor> ms) {
        Fit f = new Fit(ms.size());
        List<Arc> arcs = arcs(ms);
        int n = arcs.size();
        f.usable = n;
        if (n < 2) return f;
        // the sky the meteors were seen in: the spot is on this side of the Earth's middle, not its opposite
        double[] towards = new double[3];
        for (Arc c : arcs) {
            towards[0] += c.mid[0];
            towards[1] += c.mid[1];
            towards[2] += c.mid[2];
        }
        normalize(towards);
        // the crossing of a pair of lines that most lines pass near
        double[] best = null;
        int bestCount = -1;
        double bestChi = 0;
        long pairs = (long) n * (n - 1) / 2;
        Random rnd = new Random(n * 7919L);
        int tries = (int) Math.min(pairs, MAX_PAIRS);
        for (int t = 0, i = 0, j = 1; t < tries; t++) {
            int p, q;
            if (pairs <= MAX_PAIRS) {
                p = i;
                q = j;
                if (++j >= n) {
                    i++;
                    j = i + 1;
                }
            } else {
                p = rnd.nextInt(n);
                q = rnd.nextInt(n - 1);
                if (q >= p) q++;
            }
            double[] x = cross(arcs.get(p).n, arcs.get(q).n);
            if (Math.sqrt(dot(x, x)) < Math.sin(1 * DEG) || !normalize(x)) continue;
            if (dot(x, towards) < 0) negate(x);
            int count = 0;
            double chi = 0;
            for (Arc c : arcs) {
                double s = sigmas(c, x);
                if (s <= CUT) {
                    count++;
                    chi += s * s;
                }
            }
            if (count > bestCount || count == bestCount && chi < bestChi) {
                best = x;
                bestCount = count;
                bestChi = chi;
            }
        }
        if (best == null || bestCount < 2) return f;
        // refined: the direction nearest the great circles of the lines that point back to it, until the same lines do
        double[] r = best.clone();
        boolean[] in = inLine(arcs, r);
        for (int it = 0; it < 25; it++) {
            double[] v = nearest(arcs, in, r);
            if (v == null) break;
            r = v;
            boolean[] next = inLine(arcs, r);
            if (Arrays.equals(next, in)) break;
            in = next;
        }
        int count = 0;
        for (boolean b : in) if (b) count++;
        if (count < 2) return f;
        f.radiant = r;
        f.lines = count;
        for (int i = 0; i < n; i++) {
            Arc c = arcs.get(i);
            f.offDeg[c.index] = Math.asin(Math.min(1, Math.abs(dot(c.n, r)))) / DEG;
            f.inLine[c.index] = in[i];
        }
        // how well it's known: the lines' information across the spot, scaled up by their scatter if it's wider than expected
        double[] e1 = perpendicular(r), e2 = cross(r, e1);
        double huu = 0, huv = 0, hvv = 0, chi = 0;
        for (int i = 0; i < n; i++) {
            if (!in[i]) continue;
            Arc c = arcs.get(i);
            double s = sigma(c, Astro.sep(r, c.mid)), w = 1 / (s * s);
            double nu = dot(c.n, e1), nv = dot(c.n, e2), o = dot(c.n, r);
            huu += w * nu * nu;
            huv += w * nu * nv;
            hvv += w * nv * nv;
            chi += w * o * o;
        }
        double det = huu * hvv - huv * huv;
        if (det > 0) {
            double scatter = count > 2 ? Math.max(1, chi / (count - 2)) : 1;
            f.sigmaDeg = Math.sqrt((hvv / det + huu / det) / 2 * scatter) / DEG;
        }
        // as many lines by chance: each line, pointing any way from where it was, passes within its reach of the spot
        // with odds 2 asin(sin(reach) / sin(distance)) / pi; the count's tail, times the spots in the sky looked at
        double[] odds = new double[n];
        double[] reach = new double[n];
        double chance = 0;
        for (int i = 0; i < n; i++) {
            Arc c = arcs.get(i);
            double d = Astro.sep(r, c.mid);
            reach[i] = CUT * sigma(c, d);
            if (d > MAX_FROM_DEG * DEG || onTrail(c, r)) continue;
            odds[i] = Math.min(1, 2 * Math.asin(Math.min(1, Math.sin(reach[i]) / Math.max(1e-9, Math.sin(d)))) / Math.PI);
            chance += odds[i];
        }
        f.chance = chance;
        double[] sorted = reach.clone();
        Arrays.sort(sorted);
        double typical = Math.max(0.5 * DEG, sorted[n / 2]);
        double spots = 2 / (typical * typical);
        f.odds = Math.min(1, tail(odds, count) * spots);
        f.clear = count >= MIN_LINES && f.odds < CLEAR_P;
        return f;
    }

    /** How far line c passes from spot p, in its sigmas (infinite where p can't be where it came from). */
    private static double sigmas(Arc c, double[] p) {
        double d = Astro.sep(p, c.mid);
        if (d > MAX_FROM_DEG * DEG || onTrail(c, p)) return Double.POSITIVE_INFINITY;
        return Math.asin(Math.min(1, Math.abs(dot(c.n, p)))) / sigma(c, d);
    }

    /**
     * How far line c may pass from its radiant (radians, one sigma) when that's {@code d} from its middle: the shower's
     * spread, and the line's own error carried that far (its ends' errors across it, s each: s^2 (1/2 + 2 (d/L)^2)).
     */
    private static double sigma(Arc c, double d) {
        double k = c.sigEnd * Math.sqrt(0.5 + 2 * (d / c.len) * (d / c.len));
        double s = SPREAD_DEG * DEG;
        return Math.sqrt(s * s + k * k);
    }

    /** Whether p lies over the trail itself (a meteor never comes from a point on its own trail). */
    private static boolean onTrail(Arc c, double[] p) {
        double h = dot(p, c.n);
        double[] q = {p[0] - h * c.n[0], p[1] - h * c.n[1], p[2] - h * c.n[2]};
        if (!normalize(q)) return false;
        double along = Math.atan2(dot(cross(c.a, q), c.n), dot(c.a, q));
        return along > 0.15 * c.len && along < 0.85 * c.len;
    }

    private static boolean[] inLine(List<Arc> arcs, double[] r) {
        boolean[] in = new boolean[arcs.size()];
        for (int i = 0; i < in.length; i++) in[i] = sigmas(arcs.get(i), r) <= CUT;
        return in;
    }

    /** The direction nearest the great circles of the lines in {@code in}, weighted, on the side of {@code near}; null with fewer than two. */
    private static double[] nearest(List<Arc> arcs, boolean[] in, double[] near) {
        double[][] M = new double[3][3];
        int k = 0;
        for (int i = 0; i < in.length; i++) {
            if (!in[i]) continue;
            Arc c = arcs.get(i);
            double s = sigma(c, Astro.sep(near, c.mid)), w = 1 / (s * s);
            for (int u = 0; u < 3; u++) for (int v = 0; v < 3; v++) M[u][v] += w * c.n[u] * c.n[v];
            k++;
        }
        if (k < 2) return null;
        double[] d = new double[3];
        double[][] V = new double[3][3];
        Rot.jacobi(M, d, V);
        int m = 0;
        for (int u = 1; u < 3; u++) if (d[u] < d[m]) m = u;
        double[] v = {V[0][m], V[1][m], V[2][m]};
        if (!normalize(v)) return null;
        if (dot(v, near) < 0) negate(v);
        return v;
    }

    /** The odds that at least {@code k} of the lines pass near by chance, each with its own odds (the count's exact tail). */
    static double tail(double[] odds, int k) {
        double[] p = new double[odds.length + 1];
        p[0] = 1;
        int top = 0;
        for (double q : odds) {
            if (q <= 0) continue;
            top++;
            for (int j = top; j >= 1; j--) p[j] = p[j] * (1 - q) + p[j - 1] * q;
            p[0] *= 1 - q;
        }
        double t = 0;
        for (int j = Math.max(0, k); j <= top; j++) t += p[j];
        return Math.min(1, t);
    }

    // ------------------------------------------------------------------------------------------------
    // The plan: where everything goes

    /** One meteor as drawn. */
    public static final class Line {
        public MeteorLog.Meteor m;
        /** Its number in the order they flew, from 1. */
        public int number;
        /** One of the shower's (gold), and whether its line points back to where the lines meet (it's traced back). */
        public boolean member, pointsBack;
        /** Its ends on the picture (px; where it began first when that's known); whether a part beyond the picture's reach was cut off. */
        public double x0, y0, x1, y1;
        public boolean cut;
        /** "Trace them back": from its end (sx, sy) back to where its line passes nearest the radiant (tx, ty); NaN: not traced. */
        public double sx = Double.NaN, sy = Double.NaN, tx = Double.NaN, ty = Double.NaN;
    }

    /** A star named on the picture. */
    static final class Name {
        double x, y, r;
        String name;
    }

    /** The picture: its size, its projection, the lines and the words. */
    public static final class Picture {
        /** Its size (px) and the sky's height (the words' band below it). */
        public int w, h, skyH;
        /** The projection's centre (J2000 unit vector) and its east and north. */
        public double[] centre, east, north;
        /** Pixels per unit of the tangent plane (the tan of the angle from the centre), and where the centre falls (px). */
        public double scale, cx, cy;
        /** The meteors as drawn, in the order they flew, and how many lay wholly beyond the picture's reach. */
        public final List<Line> lines = new ArrayList<Line>();
        public int offPicture;
        public Night night;
        public Fit fit;
        /** The night's shower (null: none), how many of its meteors, and its radiant for the night as the meteors saw it (J2000). */
        public MeteorShowers.Shower shower;
        public int members;
        public double[] listed;
        /** How far the measured radiant is from the shower's (degrees; NaN without both). */
        public double offsetDeg = Double.NaN;
        /** The words: the title and the date under it, the caption, what the lines say, the key. */
        public String title = "", subtitle = "", caption = "", verdict = "", legend = "";
        /** The Sky Hunt card the measured radiant catches ("shower:GEM"), or null. */
        public String huntCard;
        /** Where the lines are traced back to (px; NaN: no tracing), and the measured radiant on the picture (NaN: none). */
        public double traceX = Double.NaN, traceY = Double.NaN, fitX = Double.NaN, fitY = Double.NaN;
        final List<Name> names = new ArrayList<Name>();
        TimeZone zone;

        /** Where a J2000 direction falls on the picture (px), or null beyond its reach. */
        public double[] at(double[] v) {
            double z = dot(v, centre);
            if (z < Math.cos(REACH_DEG * DEG) - 1e-12) return null;
            return new double[]{cx - scale * dot(v, east) / z, cy - scale * dot(v, north) / z};
        }

        /** Whether a point is on the sky part of the picture. */
        boolean onSky(double x, double y, double margin) {
            return x >= -margin && y >= -margin && x <= w + margin && y <= skyH + margin;
        }
    }

    /**
     * The plan of a night's picture {@code width} px wide: centred on the shower's radiant (the night's shower: the one
     * most of its meteors were put down to; else the measured radiant; else the middle of the meteors), framing every
     * meteor out to {@link #REACH_DEG} from it, north up and east on the left as the sky is seen looking up.
     */
    public static Picture plan(Night night, Fit fit, BrightStars stars, int width, TimeZone z) {
        Picture p = new Picture();
        p.night = night;
        p.fit = fit;
        p.zone = z;
        List<MeteorLog.Meteor> ms = night.meteors;
        // the night's shower: the one most of its meteors came from, else the one whose radiant the lines meet at
        Map<MeteorShowers.Shower, Integer> count = new LinkedHashMap<MeteorShowers.Shower, Integer>();
        for (MeteorLog.Meteor m : ms) {
            if (m.shower == null) continue;
            Integer c = count.get(m.shower);
            count.put(m.shower, c == null ? 1 : c + 1);
        }
        for (Map.Entry<MeteorShowers.Shower, Integer> e : count.entrySet()) {
            if (p.shower == null || e.getValue() > p.members) {
                p.shower = e.getKey();
                p.members = e.getValue();
            }
        }
        double jdMid = middle(night);
        if (p.shower == null && fit.clear && !Double.isNaN(jdMid)) {
            double nearest = MATCH_DEG * DEG;
            for (MeteorShowers.Shower s : MeteorShowers.active(jdMid)) {
                double d = Astro.sep(fit.radiant, listed(s, night, null, jdMid));
                if (d < nearest) {
                    nearest = d;
                    p.shower = s;
                }
            }
        }
        if (p.shower != null) {
            p.listed = listed(p.shower, night, fit, jdMid);
            if (fit.clear) p.offsetDeg = Astro.sep(fit.radiant, p.listed) / DEG;
            if (fit.clear && p.offsetDeg <= MATCH_DEG && p.shower.major()) p.huntCard = "shower:" + p.shower.code;
        }
        // the centre: the shower's radiant, else the measured one, else the middle of the meteors
        double[] c;
        if (p.listed != null) c = p.listed.clone();
        else if (fit.clear) c = fit.radiant.clone();
        else {
            c = new double[3];
            for (MeteorLog.Meteor m : ms) {
                double[] a = Astro.vec(m.ra0 * DEG, m.dec0 * DEG), b = Astro.vec(m.ra1 * DEG, m.dec1 * DEG);
                for (int k = 0; k < 3; k++) c[k] += a[k] + b[k];
            }
            if (!normalize(c)) c = new double[]{0, 0, 1};
        }
        p.centre = c;
        double ra = Math.atan2(c[1], c[0]), dec = Math.asin(Math.max(-1, Math.min(1, c[2])));
        p.east = new double[]{-Math.sin(ra), Math.cos(ra), 0};
        p.north = new double[]{-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
        // the meteors on the tangent plane (X east, Y north), cut at the reach; the frame round them and the radiants
        double h0 = Math.tan(MIN_HALF_DEG * DEG);
        double[] box = {-h0, h0, -h0, h0};
        List<double[]> ends = new ArrayList<double[]>();
        for (MeteorLog.Meteor m : ms) {
            double[] a = Astro.vec(m.ra0 * DEG, m.dec0 * DEG), b = Astro.vec(m.ra1 * DEG, m.dec1 * DEG);
            double[][] cutArc = clip(a, b, c, REACH_DEG * DEG);
            if (cutArc == null) {
                ends.add(null);
                p.offPicture++;
                continue;
            }
            double[] pa = plane(cutArc[0], p), pb = plane(cutArc[1], p);
            ends.add(new double[]{pa[0], pa[1], pb[0], pb[1], Astro.sep(cutArc[0], a) > 1e-9 || Astro.sep(cutArc[1], b) > 1e-9 ? 1 : 0});
            grow(box, pa);
            grow(box, pb);
        }
        if (fit.clear && Astro.sep(fit.radiant, c) < REACH_DEG * DEG) grow(box, plane(fit.radiant, p));
        double mx = Math.max(0.06 * (box[1] - box[0]), Math.tan(3 * DEG)), my = Math.max(0.06 * (box[3] - box[2]), Math.tan(3 * DEG));
        box[0] -= mx;
        box[1] += mx;
        box[2] -= my;
        box[3] += my;
        // not too tall nor too wide for a phone's screen and a message
        double bw = box[1] - box[0], bh = box[3] - box[2];
        if (bh < 0.7 * bw) {
            double add = (0.7 * bw - bh) / 2;
            box[2] -= add;
            box[3] += add;
        } else if (bh > 1.3 * bw) {
            double add = (bh / 1.3 - bw) / 2;
            box[0] -= add;
            box[1] += add;
        }
        p.w = width;
        p.scale = width / (box[1] - box[0]);
        // a strip over the top for the title, with no meteor under it
        int top = strip(width);
        p.skyH = (int) Math.round(p.scale * (box[3] - box[2])) + top;
        p.h = p.skyH + band(width);
        // east on the left: the box's east edge (largest X) at x = 0, its north edge just under the title's strip
        p.cx = p.scale * box[1];
        p.cy = p.scale * box[3] + top;
        // the lines
        Fit fi = fit;
        for (int i = 0; i < ms.size(); i++) {
            double[] e = ends.get(i);
            if (e == null) continue;
            MeteorLog.Meteor m = ms.get(i);
            Line l = new Line();
            l.m = m;
            l.number = p.lines.size() + 1;
            l.member = p.shower != null && m.shower == p.shower;
            l.x0 = p.cx - p.scale * e[0];
            l.y0 = p.cy - p.scale * e[1];
            l.x1 = p.cx - p.scale * e[2];
            l.y1 = p.cy - p.scale * e[3];
            l.cut = e[4] > 0;
            l.pointsBack = fi.clear ? fi.inLine[i] : l.member;
            p.lines.add(l);
        }
        // traced back to the measured radiant, else to the shower's
        double[] to = fit.clear ? fit.radiant : p.listed;
        double[] tp = to != null ? p.at(to) : null;
        if (fit.clear && tp != null) {
            p.fitX = tp[0];
            p.fitY = tp[1];
        }
        if (tp != null) {
            p.traceX = tp[0];
            p.traceY = tp[1];
            for (Line l : p.lines) if (l.pointsBack) trace(l, tp[0], tp[1]);
        }
        // the brightest named stars, and the Twins
        if (stars != null) {
            for (int i = 0; i < stars.n && p.names.size() < 16; i++) {
                if (stars.name[i].isEmpty() || !(stars.vmag[i] <= 1.6 || "Castor".equals(stars.name[i]) || "Pollux".equals(stars.name[i]))) continue;
                // once each (the catalogue has Castor's two stars)
                boolean named = false;
                for (Name o : p.names) named |= o.name.equals(stars.name[i]);
                if (named) continue;
                double[] q = p.at(stars.vec(i));
                if (q == null || !p.onSky(q[0], q[1], -20)) continue;
                Name nm = new Name();
                nm.x = q[0];
                nm.y = q[1];
                nm.r = starRadius(stars.vmag[i], width);
                nm.name = stars.name[i];
                p.names.add(nm);
            }
        }
        words(p);
        return p;
    }

    /** "Trace them back": the line from its end nearer the spot back to where it passes nearest it, unless the spot is beside the trail itself. */
    private static void trace(Line l, double rx, double ry) {
        double dx = l.x1 - l.x0, dy = l.y1 - l.y0, len2 = dx * dx + dy * dy;
        if (len2 < 1) return;
        double u = ((rx - l.x0) * dx + (ry - l.y0) * dy) / len2;
        if (u > 0 && u < 1) return;
        boolean back = u <= 0;
        l.sx = back ? l.x0 : l.x1;
        l.sy = back ? l.y0 : l.y1;
        l.tx = l.x0 + u * dx;
        l.ty = l.y0 + u * dy;
    }

    /** The tangent plane's (X east, Y north) of a direction (in front of the centre). */
    private static double[] plane(double[] v, Picture p) {
        double z = dot(v, p.centre);
        return new double[]{dot(v, p.east) / z, dot(v, p.north) / z};
    }

    private static void grow(double[] box, double[] q) {
        box[0] = Math.min(box[0], q[0]);
        box[1] = Math.max(box[1], q[0]);
        box[2] = Math.min(box[2], q[1]);
        box[3] = Math.max(box[3], q[1]);
    }

    /**
     * The part of the great-circle arc from a to b within {@code reach} of c (its ends), or null if none of it is: along
     * the arc the cosine of the distance from c goes as R cos(t - phi), so it's within reach for |t - phi| up to
     * acos(cos(reach) / R).
     */
    public static double[][] clip(double[] a, double[] b, double[] c, double reach) {
        double len = Astro.sep(a, b);
        double ab = dot(a, b);
        double[] u = {b[0] - ab * a[0], b[1] - ab * a[1], b[2] - ab * a[2]};
        if (!normalize(u)) return dot(a, c) >= Math.cos(reach) ? new double[][]{a, b} : null;
        double ac = dot(a, c), uc = dot(u, c), R = Math.hypot(ac, uc), cr = Math.cos(reach);
        if (R < cr) return null;
        double phi = Math.atan2(uc, ac), half = Math.acos(Math.min(1, cr / R));
        double t0 = Math.max(0, phi - half), t1 = Math.min(len, phi + half);
        // the window may wrap round the circle: its other turn
        if (t0 > t1) {
            t0 = Math.max(0, phi - half - 2 * Math.PI);
            t1 = Math.min(len, phi + half - 2 * Math.PI);
            if (t0 > t1) {
                t0 = Math.max(0, phi - half + 2 * Math.PI);
                t1 = Math.min(len, phi + half + 2 * Math.PI);
            }
        }
        if (t0 > t1) return null;
        return new double[][]{along(a, u, t0), along(a, u, t1)};
    }

    private static double[] along(double[] a, double[] u, double t) {
        double ct = Math.cos(t), st = Math.sin(t);
        return new double[]{a[0] * ct + u[0] * st, a[1] * ct + u[1] * st, a[2] * ct + u[2] * st};
    }

    /** The middle of the night's meteors (UTC Julian date; NaN without a time). */
    static double middle(Night night) {
        double sum = 0;
        int n = 0;
        for (MeteorLog.Meteor m : night.meteors) {
            if (Double.isNaN(m.fromMs)) continue;
            sum += m.fromMs;
            n++;
        }
        if (n > 0) return Astro.jdUtc(sum / n / 1000.0);
        for (Session s : night.sessions) if (s.startMs > 0) return Astro.jdUtc((s.startMs + s.durationSec * 500L) / 1000.0);
        return Double.NaN;
    }

    /**
     * Shower s's radiant as the night's meteors saw it (J2000): its place on the list moved by its drift to each meteor's
     * time, and towards the zenith by the Earth's pull where the place is known ({@link MeteorShowers#apparentRadiant}),
     * averaged over its meteors (over the lines that meet at the measured spot when none was put down to it; over the
     * night's middle when no meteor says).
     */
    static double[] listed(MeteorShowers.Shower s, Night night, Fit fit, double jdMid) {
        double[] sum = new double[3];
        int n = 0;
        boolean anyMember = false;
        for (MeteorLog.Meteor m : night.meteors) anyMember |= m.shower == s;
        for (int i = 0; i < night.meteors.size(); i++) {
            MeteorLog.Meteor m = night.meteors.get(i);
            boolean use = anyMember ? m.shower == s : fit != null && fit.clear && fit.inLine[i];
            if (!use || Double.isNaN(m.fromMs)) continue;
            add(sum, seen(s, Astro.jdUtc((m.fromMs + (Double.isNaN(m.toMs) ? m.fromMs : m.toMs)) / 2000.0), night.from.get(i)));
            n++;
        }
        if (n == 0) {
            Session any = null;
            for (Session ss : night.sessions) if (!Double.isNaN(ss.lat)) any = ss;
            if (!Double.isNaN(jdMid)) add(sum, seen(s, jdMid, any));
            else add(sum, Astro.vec(s.ra * DEG, s.dec * DEG));
        }
        normalize(sum);
        return sum;
    }

    /** Shower s's radiant at a moment, as seen from the session's place (J2000; as listed without the place). */
    static double[] seen(MeteorShowers.Shower s, double jdUtc, Session at) {
        double[] r = s.radiant(MeteorShowers.solarLongitude(jdUtc));
        if (at == null || Double.isNaN(at.lat) || Double.isNaN(at.lon)) return r;
        SatSky.Moment mo = SatSky.moment(jdUtc, at.lat * DEG, at.lon * DEG, 0);
        double[] zen = new double[3];
        mo.toJ2000(new double[]{0, 0, 1}, zen);
        return MeteorShowers.apparentRadiant(r, zen, s.speed);
    }

    // ------------------------------------------------------------------------------------------------
    // The words

    /** The words' band under the sky (px). */
    static int band(int w) {
        return Math.round(w * 0.105f);
    }

    /** The title's strip over the top of the sky (px). */
    static int strip(int w) {
        return Math.round(w * 0.075f);
    }

    private static void words(Picture p) {
        Night night = p.night;
        List<MeteorLog.Meteor> ms = night.meteors;
        p.title = p.shower != null ? "The " + p.shower.name : "The night's meteors";
        p.subtitle = night.startMs > 0 ? "Night of " + date(night.startMs - 12 * 3600_000L, p.zone) : "";
        // the shower's count only when some of the meteors were put down to it (the lines may meet at its radiant without)
        p.caption = caption(ms, p.members > 0 ? p.shower : null, p.zone);
        Fit f = p.fit;
        int n = ms.size();
        if (f.usable < MIN_LINES) {
            p.verdict = n == 0 ? "No meteors were placed on the sky this night."
                    : "Too few meteors to find where they came from: it takes four or more.";
        } else if (!f.clear) {
            p.verdict = p.members >= MIN_LINES ? "No clear radiant yet: not enough of the lines meet at one spot to be sure."
                    : "No clear radiant: these meteors came from all over the sky, as sporadic meteors do.";
        } else if (p.shower != null && !Double.isNaN(p.offsetDeg)) {
            p.verdict = "Your meteors point back to a spot " + degrees(p.offsetDeg) + " from the " + p.shower.member + " radiant. "
                    + f.lines + " of the " + n + " lines meet there.";
        } else {
            String con = BrightStars.constellation(Constellations.at(f.radiant));
            p.verdict = "Your meteors point back to one spot, in " + con + ": " + f.lines + " of the " + n + " lines meet there.";
        }
        StringBuilder key = new StringBuilder();
        if (p.shower != null && p.members > 0) key.append("Gold: ").append(p.shower.name).append(". Grey: other meteors.");
        else key.append("Each line is a meteor, where it crossed the stars.");
        if (p.listed != null) key.append(" Ring: the ").append(p.shower.member).append(" radiant.");
        if (f.clear) key.append(" Cross: where your lines meet.");
        if (p.offPicture > 0) {
            key.append(' ').append(p.offPicture == 1 ? "1 meteor was" : p.offPicture + " meteors were").append(" too far across the sky to fit.");
        }
        if (night.unplaced > 0) {
            key.append(' ').append(night.unplaced == 1 ? "1 more meteor" : night.unplaced + " more meteors").append(" couldn't be placed among the stars.");
        }
        p.legend = key.toString();
    }

    /** "31 meteors, 10:12 PM to 5:40 AM, 27 Geminids". */
    public static String caption(List<MeteorLog.Meteor> ms, MeteorShowers.Shower s, TimeZone z) {
        int n = ms.size();
        if (n == 0) return "No meteors";
        double first = Double.NaN, last = Double.NaN;
        int members = 0;
        for (MeteorLog.Meteor m : ms) {
            if (s != null && m.shower == s) members++;
            if (Double.isNaN(m.fromMs)) continue;
            if (Double.isNaN(first) || m.fromMs < first) first = m.fromMs;
            if (Double.isNaN(last) || m.fromMs > last) last = m.fromMs;
        }
        StringBuilder sb = new StringBuilder().append(n).append(n == 1 ? " meteor" : " meteors");
        if (!Double.isNaN(first)) {
            String a = Tonight.clock((long) first, z), b = Tonight.clock((long) last, z);
            sb.append(n == 1 || a.equals(b) ? ", at " + a : ", " + a + " to " + b);
        }
        if (s != null) {
            if (n == 1) sb.append(", ").append(MeteorLog.article(s.member)).append(' ').append(s.member);
            else sb.append(", ").append(members).append(' ').append(members == 1 ? s.member : s.name);
        }
        return sb.toString();
    }

    /** "1.6°", "12°". */
    static String degrees(double d) {
        return d < 9.95 ? String.format(Locale.US, "%.1f°", d) : String.format(Locale.US, "%.0f°", d);
    }

    static String date(long ms, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat("MMMM d, yyyy", Locale.US);
        f.setTimeZone(z);
        return f.format(new Date(ms));
    }

    // ------------------------------------------------------------------------------------------------
    // Drawing

    /** A star's size on the picture (px) from its magnitude. */
    static double starRadius(double mag, int w) {
        double m = Math.max(-1.5, Math.min(6.5, mag));
        return (0.55 + 0.38 * (6.5 - m)) * w / 2000.0;
    }

    /** The picture's sky (ARGB, w x h): a night-blue chart with the catalogue's stars where they are, the words' band below. */
    public static int[] sky(Picture p, BrightStars stars) {
        int w = p.w, h = p.h, sh = p.skyH;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int c = y >= sh ? BAND : mix(SKY_TOP, SKY_BOTTOM, sh > 1 ? y / (double) (sh - 1) : 0);
            Arrays.fill(out, y * w, (y + 1) * w, c);
        }
        double s = w / 2000.0;
        if (stars != null) {
            double far = Math.cos((REACH_DEG + 2) * DEG);
            for (int i = 0; i < stars.n; i++) {
                double mag = stars.vmag[i];
                if (mag > 6.5) continue;
                double[] v = stars.vec(i);
                if (dot(v, p.centre) < far) continue;
                double[] q = p.at(v);
                if (q == null || !p.onSky(q[0], q[1], 12 * s)) continue;
                int c = SkyWindow.starColour(stars.bv[i], stars.kelvin[i]);
                double cr = ((c >> 16) & 255) / 255.0, cg = ((c >> 8) & 255) / 255.0, cb = (c & 255) / 255.0;
                double rad = starRadius(mag, w), peak = Math.min(1.0, 0.42 + 0.13 * (6.5 - Math.max(-1.5, mag)));
                splat(out, w, sh, q[0], q[1], Math.max(0.55, rad * 0.6), peak * 1.6, cr, cg, cb);
                // a soft glow round the bright ones
                if (mag < 2.5) splat(out, w, sh, q[0], q[1], rad * 2.2, 0.16 * (2.5 - mag + 0.5), cr, cg, cb);
            }
        }
        return out;
    }

    /** A Gaussian dot of light (sigma {@code sd} px, peak {@code a}) added at (x, y) to the sky's top {@code h} rows. */
    private static void splat(int[] px, int w, int h, double x, double y, double sd, double a, double cr, double cg, double cb) {
        int reach = (int) Math.ceil(3 * sd + 1);
        int x0 = Math.max(0, (int) Math.floor(x - reach)), x1 = Math.min(w - 1, (int) Math.ceil(x + reach));
        int y0 = Math.max(0, (int) Math.floor(y - reach)), y1 = Math.min(h - 1, (int) Math.ceil(y + reach));
        double k = -1 / (2 * sd * sd);
        for (int yy = y0; yy <= y1; yy++) {
            double dy = yy + 0.5 - y;
            for (int xx = x0; xx <= x1; xx++) {
                double dx = xx + 0.5 - x, v = 255 * a * Math.exp((dx * dx + dy * dy) * k);
                if (v < 0.5) continue;
                int i = yy * w + xx, c = px[i];
                px[i] = 0xFF000000 | clamp(((c >> 16) & 255) + (int) Math.round(v * cr)) << 16
                        | clamp(((c >> 8) & 255) + (int) Math.round(v * cg)) << 8 | clamp((c & 255) + (int) Math.round(v * cb));
            }
        }
    }

    /** What {@link #paint} drew: the meteors (and how many of the shower's), the lines traced back, the radiants marked. */
    public static final class Drawn {
        public int meteors, members, traced;
        public boolean listedMark, fitMark;
    }

    /**
     * The lines and words over the sky: the constellations' figures and names, the bright stars' names, the first
     * {@code upTo} meteors (in the order they flew; {@code flash}: the one just flown, drawn white, -1 for none), the
     * radiant (the shower's ring; where the lines meet, a cross, once they're all drawn), "Trace them back" when
     * {@code trace}, the title (and {@code clock} at the top right; null: a still picture, with no clock's corner kept)
     * and the words under the sky.
     */
    public static Drawn paint(Painter g, Picture p, int upTo, int flash, boolean trace, String clock) {
        Drawn d = new Drawn();
        float s = p.w / 2000f;
        List<Figures.Figure> shown = new ArrayList<Figures.Figure>();
        List<float[]> figs = figureLines(p, s, shown);
        Labels words = labels(g, p, s, shown, clock != null);
        for (float[] f : figs) g.line(f[0], f[1], f[2], f[3], 2f * s, 0x6687A9C8);
        for (Label l : words.names) g.text(l.text, l.x, l.y, l.size, l.bold, l.argb);
        int n = Math.min(upTo, p.lines.size());
        boolean all = n == p.lines.size();
        // traced back: under the meteors, faint and dashed
        if (trace) {
            for (int i = 0; i < n; i++) {
                Line l = p.lines.get(i);
                if (Double.isNaN(l.tx)) continue;
                double[] e = inside(l.sx, l.sy, l.tx, l.ty, p.w, p.skyH);
                if (e != null) dashed(g, e[0], e[1], e[2], e[3], 2.2f * s, (l.member ? GOLD : GREY) & 0x00FFFFFF | 0x80000000, 16 * s, 10 * s);
                d.traced++;
            }
        }
        for (int i = 0; i < n; i++) {
            Line l = p.lines.get(i);
            streak(g, l, s, i == flash);
            d.meteors++;
            if (l.member) d.members++;
        }
        // the radiant: the shower's ring, and where the lines meet (once they're all drawn)
        if (words.ring != null) {
            g.ring(words.ringX, words.ringY, RING * s, 3.5f * s, 0xE0FFD54F);
            Label l = words.ring;
            g.text(l.text, l.x, l.y, l.size, l.bold, l.argb);
            d.listedMark = true;
        }
        if ((all || trace) && words.cross != null) {
            float x = words.crossX, y = words.crossY, a = CROSS * s;
            g.line(x - a, y, x + a, y, 3f * s, WHITE);
            g.line(x, y - a, x, y + a, 3f * s, WHITE);
            float rr = sigmaRing(p);
            if (rr > a * 1.2f) g.ring(x, y, rr, 1.5f * s, 0x90FFFFFF);
            Label l = words.cross;
            g.text(l.text, l.x, l.y, l.size, l.bold, l.argb);
            d.fitMark = true;
        }
        // the title, the clock, and the words under the sky
        float pad = 34 * s;
        g.text(p.title.toUpperCase(Locale.US), pad, pad + 58 * s, 62 * s, true, p.shower != null ? GOLD : WHITE);
        if (!p.subtitle.isEmpty()) g.text(p.subtitle, pad, pad + 104 * s, 32 * s, false, 0xFFE0E0E0);
        if (clock != null && !clock.isEmpty()) {
            float cs = 50 * s;
            g.text(clock, p.w - pad - g.width(clock, cs, true), pad + 52 * s, cs, true, WHITE);
        }
        float y = p.skyH + 62 * s, max = p.w - 2 * pad;
        fit(g, p.caption, pad, y, 46 * s, true, WHITE, max);
        fit(g, p.verdict, pad, y + 58 * s, 32 * s, false, p.fit.clear ? GOLD : 0xFFE0E0E0, max);
        fit(g, p.legend, pad, y + 106 * s, 25 * s, false, DIM, max);
        return d;
    }

    /** The shower's ring's radius and the cross's arms (px at 2000 px wide). */
    static final float RING = 26, CROSS = 14;

    /** The ring round the measured radiant that shows how well it's known (px; 0 if it isn't). */
    private static float sigmaRing(Picture p) {
        if (!(p.fit.sigmaDeg > 0) || Double.isNaN(p.fitX)) return 0;
        double[] e = p.at(offset(p.fit.radiant, p.fit.sigmaDeg * DEG));
        return e == null ? 0 : (float) Math.hypot(e[0] - p.fitX, e[1] - p.fitY);
    }

    /** Words over the sky: their baseline's left end, size and colour. */
    private static final class Label {
        final String text;
        final float x, y, size;
        final boolean bold;
        final int argb;

        Label(String text, float x, float y, float size, boolean bold, int argb) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.size = size;
            this.bold = bold;
            this.argb = argb;
        }
    }

    /**
     * Where the words over the sky go, each in the first of its places that's free: the radiants' names first (always
     * shown), then the bright stars', then the constellations' (left out where there's no room). The same in every
     * frame of the replay, as the cross's place is kept even before it's drawn.
     */
    private static final class Labels {
        final List<float[]> taken = new ArrayList<float[]>();
        final List<Label> names = new ArrayList<Label>();
        Label ring, cross;
        float ringX, ringY, crossX, crossY;
        private final Painter g;
        private final Picture p;

        Labels(Painter g, Picture p) {
            this.g = g;
            this.p = p;
        }

        boolean free(float[] b) {
            if (b[0] < 0 || b[1] < 0 || b[2] > p.w || b[3] > p.skyH) return false;
            for (float[] t : taken) if (b[0] < t[2] && b[2] > t[0] && b[1] < t[3] && b[3] > t[1]) return false;
            return true;
        }

        /** Words beside box {@code m}: right, left, below, above, then the corners; the first free place, else (when {@code anyway}) the first. */
        Label beside(String text, float size, boolean bold, int argb, float[] m, float s, boolean anyway) {
            float tw = g.width(text, size, bold), cx = (m[0] + m[2]) / 2, cy = (m[1] + m[3]) / 2, gap = 8 * s;
            float[] xy = {
                    m[2] + gap, cy + 0.35f * size,
                    m[0] - gap - tw, cy + 0.35f * size,
                    cx - tw / 2, m[3] + gap + 0.8f * size,
                    cx - tw / 2, m[1] - gap - 0.25f * size,
                    m[2] + gap, m[3] + 0.8f * size,
                    m[0] - gap - tw, m[3] + 0.8f * size,
                    m[2] + gap, m[1] - 0.25f * size,
                    m[0] - gap - tw, m[1] - 0.25f * size};
            return first(text, size, bold, argb, tw, xy, anyway);
        }

        Label first(String text, float size, boolean bold, int argb, float tw, float[] xy, boolean anyway) {
            for (int k = 0; k + 1 < xy.length; k += 2) {
                float[] b = box(xy[k], xy[k + 1], tw, size);
                if (!free(b)) continue;
                taken.add(b);
                return new Label(text, xy[k], xy[k + 1], size, bold, argb);
            }
            if (!anyway) return null;
            taken.add(box(xy[0], xy[1], tw, size));
            return new Label(text, xy[0], xy[1], size, bold, argb);
        }

        static float[] box(float x, float y, float tw, float size) {
            return new float[]{x - 2, y - 0.8f * size, x + tw + 2, y + 0.25f * size};
        }
    }

    private static Labels labels(Painter g, Picture p, float s, List<Figures.Figure> shown, boolean clock) {
        Labels L = new Labels(g, p);
        float pad = 34 * s;
        // the title's corner, and the clock's
        float tw = g.width(p.title.toUpperCase(Locale.US), 62 * s, true);
        if (!p.subtitle.isEmpty()) tw = Math.max(tw, g.width(p.subtitle, 32 * s, false));
        L.taken.add(new float[]{0, 0, pad + tw + 16 * s, pad + 120 * s});
        if (clock) L.taken.add(new float[]{p.w - pad - g.width("12:59 AM", 50 * s, true) - 16 * s, 0, p.w, pad + 72 * s});
        // the named stars' dots, so no words cover them
        for (Name nm : p.names) {
            float r = (float) nm.r + 3 * s;
            L.taken.add(new float[]{(float) nm.x - r, (float) nm.y - r, (float) nm.x + r, (float) nm.y + r});
        }
        // the radiants' marks, and their names beside them (beside both, when one is inside the other)
        float[] rm = null, cm = null;
        if (p.listed != null) {
            double[] q = p.at(p.listed);
            if (q != null && p.onSky(q[0], q[1], 0)) {
                L.ringX = (float) q[0];
                L.ringY = (float) q[1];
                float r = RING * s + 4 * s;
                rm = new float[]{L.ringX - r, L.ringY - r, L.ringX + r, L.ringY + r};
            }
        }
        if (!Double.isNaN(p.fitX) && p.onSky(p.fitX, p.fitY, 0)) {
            L.crossX = (float) p.fitX;
            L.crossY = (float) p.fitY;
            float a = Math.max(CROSS * s, sigmaRing(p)) + 4 * s;
            cm = new float[]{L.crossX - a, L.crossY - a, L.crossX + a, L.crossY + a};
        }
        if (rm != null && cm != null && rm[0] < cm[2] && rm[2] > cm[0] && rm[1] < cm[3] && rm[3] > cm[1]) {
            float[] u = {Math.min(rm[0], cm[0]), Math.min(rm[1], cm[1]), Math.max(rm[2], cm[2]), Math.max(rm[3], cm[3])};
            rm = u;
            cm = u;
        }
        if (rm != null) L.taken.add(rm);
        if (cm != null && cm != rm) L.taken.add(cm);
        if (rm != null) L.ring = L.beside(p.shower.member + " radiant", 28 * s, true, GOLD, rm, s, true);
        if (cm != null) L.cross = L.beside("your meteors' radiant", 26 * s, false, WHITE, cm, s, true);
        // the bright stars' names, then the constellations'
        for (Name nm : p.names) {
            float size = 24 * s, r = (float) nm.r + 6 * s;
            float[] m = {(float) nm.x - r + 4 * s, (float) nm.y - r, (float) nm.x + r - 4 * s, (float) nm.y + r};
            Label l = L.beside(nm.name, size, false, 0xB0E3F2FD, m, 0.5f * s, false);
            if (l != null) L.names.add(l);
        }
        for (Figures.Figure f : shown) {
            double[] q = p.at(f.label);
            if (q == null) continue;
            String name = BrightStars.constellation(f.abbr).toUpperCase(Locale.US);
            float size = 22 * s, w = g.width(name, size, false), x = (float) q[0] - w / 2, y = (float) q[1];
            Label l = L.first(name, size, false, 0x9987A9C8, w, new float[]{x, y, x, y - 1.3f * size, x, y + 1.3f * size}, false);
            if (l != null) L.names.add(l);
        }
        return L;
    }

    /** Words at (x, y), shrunk to fit {@code max} px. */
    private static void fit(Painter g, String t, float x, float y, float size, boolean bold, int argb, float max) {
        if (t.isEmpty()) return;
        float sz = size;
        while (sz > 10 && g.width(t, sz, bold) > max) sz -= 1;
        g.text(t, x, y, sz, bold, argb);
    }

    /** A meteor: a soft glow and a core, brightening towards where it ended when that's known (as meteors do). */
    private static void streak(Painter g, Line l, float s, boolean flash) {
        int c = flash ? WHITE : l.member ? GOLD : GREY;
        float x0 = (float) l.x0, y0 = (float) l.y0, x1 = (float) l.x1, y1 = (float) l.y1;
        g.line(x0, y0, x1, y1, (flash ? 14 : 9) * s, c & 0x00FFFFFF | 0x38000000);
        if (!l.m.flew) {
            g.line(x0, y0, x1, y1, (flash ? 4.5f : 3f) * s, c);
            return;
        }
        int pieces = 6;
        for (int k = 0; k < pieces; k++) {
            float t0 = k / (float) pieces, t1 = (k + 1) / (float) pieces, f = (k + 1) / (float) pieces;
            int alpha = Math.round(255 * (0.45f + 0.55f * f));
            g.line(x0 + (x1 - x0) * t0, y0 + (y1 - y0) * t0, x0 + (x1 - x0) * t1, y0 + (y1 - y0) * t1, (1.4f + 2.6f * f) * s * (flash ? 1.5f : 1),
                    c & 0x00FFFFFF | alpha << 24);
        }
    }

    /** A dashed line from (x0, y0) to (x1, y1). */
    private static void dashed(Painter g, double x0, double y0, double x1, double y1, float stroke, int argb, float on, float off) {
        double len = Math.hypot(x1 - x0, y1 - y0);
        if (len < 1) return;
        double ux = (x1 - x0) / len, uy = (y1 - y0) / len;
        for (double t = 0; t < len; t += on + off) {
            double e = Math.min(len, t + on);
            g.line((float) (x0 + ux * t), (float) (y0 + uy * t), (float) (x0 + ux * e), (float) (y0 + uy * e), stroke, argb);
        }
    }

    /**
     * The constellations' figures on the picture: each line between two of its stars (a great circle: straight here),
     * cut at the picture's reach and at the sky's edges, with a short gap at each star so the stars stand clear of the
     * lines; the figures with a line on the sky go into {@code shown}.
     */
    private static List<float[]> figureLines(Picture p, float s, List<Figures.Figure> shown) {
        List<float[]> out = new ArrayList<float[]>();
        double reach = REACH_DEG * DEG;
        for (Figures.Figure f : Figures.all()) {
            boolean any = false;
            for (double[][] run : f.runs) {
                for (int k = 0; k + 1 < run.length; k++) {
                    double[][] seg = clip(run[k], run[k + 1], p.centre, reach);
                    if (seg == null) continue;
                    double[] a = p.at(seg[0]), b = p.at(seg[1]);
                    if (a == null || b == null) continue;
                    double dx = b[0] - a[0], dy = b[1] - a[1], len = Math.hypot(dx, dy), gap = 9 * s;
                    if (len <= 2 * gap) continue;
                    double ux = dx / len, uy = dy / len;
                    double[] e = inside(a[0] + ux * gap, a[1] + uy * gap, b[0] - ux * gap, b[1] - uy * gap, p.w, p.skyH);
                    if (e == null) continue;
                    out.add(new float[]{(float) e[0], (float) e[1], (float) e[2], (float) e[3]});
                    any = true;
                }
            }
            if (any) shown.add(f);
        }
        return out;
    }

    /** The part of the line (x0, y0)-(x1, y1) inside the rectangle 0..w, 0..h (Liang and Barsky's cut), or null if none of it is. */
    static double[] inside(double x0, double y0, double x1, double y1, double w, double h) {
        double dx = x1 - x0, dy = y1 - y0, t0 = 0, t1 = 1;
        double[] pp = {-dx, dx, -dy, dy}, qq = {x0, w - x0, y0, h - y0};
        for (int i = 0; i < 4; i++) {
            if (pp[i] == 0) {
                if (qq[i] < 0) return null;
                continue;
            }
            double t = qq[i] / pp[i];
            if (pp[i] < 0) {
                if (t > t1) return null;
                if (t > t0) t0 = t;
            } else {
                if (t < t0) return null;
                if (t < t1) t1 = t;
            }
        }
        return new double[]{x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy};
    }

    /** A direction {@code ang} from v (any way). */
    private static double[] offset(double[] v, double ang) {
        double[] e = perpendicular(v);
        double c = Math.cos(ang), sn = Math.sin(ang);
        return new double[]{v[0] * c + e[0] * sn, v[1] * c + e[1] * sn, v[2] * c + e[2] * sn};
    }

    // ------------------------------------------------------------------------------------------------
    // The replay

    /** Where the replay's frames are painted: the app's Canvas, the tests' AWT. */
    public interface Frames {
        /** A painter over a copy of {@code argb} ({@code w} x {@code h}). */
        Painter begin(int[] argb, int w, int h);

        /** The frame begun, painted (ARGB). */
        int[] end();
    }

    /** The replay's meteors take about this long (s); the first picture and the last (traced back) are held this long (hundredths of a second). */
    static final double REPLAY_SEC = 9;
    static final int FIRST_CS = 120, LAST_CS = 400;

    /**
     * The shower replay: the night's sky, then its meteors one by one in the order they flew (the newest white, the clock
     * at the top), then all of them traced back to where they meet, held; an animated GIF ({@link GifWriter}) into
     * {@code os}, looping. Returns how many frames it has.
     */
    public static int replay(Picture p, int[] sky, Frames f, OutputStream os) throws IOException {
        int n = p.lines.size();
        // one palette for the film, from its last picture (everything in it) and the sky
        Painter g = f.begin(sky, p.w, p.h);
        paint(g, p, n, -1, true, "");
        int[] last = f.end();
        int step = Math.max(1, (p.w * p.h) / 60000);
        int[] samples = new int[2 * (p.w * p.h / step + 1)];
        int k = 0;
        for (int i = 0; i < last.length; i += step) samples[k++] = last[i] & 0xFFFFFF;
        for (int i = step / 2; i < sky.length; i += step) samples[k++] = sky[i] & 0xFFFFFF;
        GifWriter.Palette pal = GifWriter.Palette.cut(samples, k, 255, new int[]{0xFFFFFF, 0x000000, GOLD & 0xFFFFFF, GREY & 0xFFFFFF});
        GifWriter gif = new GifWriter(os, p.w, p.h, pal.rgb, 0);
        byte[] idx = new byte[p.w * p.h];
        g = f.begin(sky, p.w, p.h);
        paint(g, p, 0, -1, false, n > 0 ? clockOf(p.lines.get(0), p.zone) : "");
        pal.index(f.end(), p.w, p.h, idx);
        gif.frame(idx, FIRST_CS);
        int each = (int) Math.max(8, Math.min(60, Math.round(REPLAY_SEC * 100 / Math.max(1, n))));
        for (int i = 1; i <= n; i++) {
            g = f.begin(sky, p.w, p.h);
            paint(g, p, i, i - 1, false, clockOf(p.lines.get(i - 1), p.zone));
            pal.index(f.end(), p.w, p.h, idx);
            gif.frame(idx, each);
        }
        pal.index(last, p.w, p.h, idx);
        gif.frame(idx, LAST_CS);
        gif.finish();
        return gif.frames();
    }

    /** "1:42 AM": when a meteor flew ("" without the time). */
    static String clockOf(Line l, TimeZone z) {
        return Double.isNaN(l.m.fromMs) ? "" : Tonight.clock((long) l.m.fromMs, z);
    }

    // ------------------------------------------------------------------------------------------------

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static boolean normalize(double[] v) {
        double l = Math.sqrt(dot(v, v));
        if (!(l > 1e-12)) return false;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
        return true;
    }

    private static void negate(double[] v) {
        v[0] = -v[0];
        v[1] = -v[1];
        v[2] = -v[2];
    }

    private static void add(double[] sum, double[] v) {
        sum[0] += v[0];
        sum[1] += v[1];
        sum[2] += v[2];
    }

    /** A unit vector at right angles to v. */
    private static double[] perpendicular(double[] v) {
        double[] a = Math.abs(v[2]) < 0.9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0};
        double[] e = cross(v, a);
        normalize(e);
        return e;
    }
}
