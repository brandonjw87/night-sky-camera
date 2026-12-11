package com.brandon.nightsky.processing;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * The Mars loop's picture (3.12): Leo and Cancer on a {@link SkyChart} (the shower picture's gnomonic chart, where the
 * ecliptic and every great circle are straight), centred on the loop. Mars's path as the app works it out is dashed
 * across it with a tick on the 1st of each month, its stations marked in a kid's words ("stops", "goes backwards",
 * "forward again"), Jupiter's smaller loop beside it in a second colour, and the family's own points as dots coloured
 * by month, with their dates. The words under the sky say where the loop is, how far away Mars is from how fast it
 * slid back ({@link PlanetLoop#distance}), and why it goes backwards.
 */
public final class LoopChart {
    private LoopChart() {}

    static final double DEG = Astro.DEG;
    /** Mars's path, Jupiter's, the words. */
    public static final int MARS = 0xFFFF8A65, JUPITER = 0xFFFFD180, WHITE = 0xFFFFFFFF, DIM = 0xFF90A4AE, GOLD = 0xFFFFD54F;
    /** The family's dots by month, January first: cool to warm through the winter, so the loop reads in order. */
    static final int[] MONTHS = {0xFF80DEEA, 0xFFFFF176, 0xFFFFB74D, 0xFFF48FB1, 0xFFAED581, 0xFF4DB6AC,
            0xFF4FC3F7, 0xFF9FA8DA, 0xFFCE93D8, 0xFFBCAAA4, 0xFFB39DDB, 0xFF90CAF9};
    /** The chart is at least this wide and tall (degrees): Leo and Cancer, the loops and room round them. */
    static final double MIN_WIDE_DEG = 30, MIN_TALL_DEG = 20;
    /** The figures drawn: Leo and Cancer. */
    static final Set<String> FIGURES = new HashSet<String>(Arrays.asList("Leo", "Cnc"));
    /** Acubens, Cancer's star nearest Leo (J2000): the chart reaches it, so Cancer's figure starts on it. */
    static final double[] ACUBENS = Astro.vec(134.6218 * Astro.DEG, 11.8578 * Astro.DEG);
    /** The path is drawn from the 1st of the month this many days before opposition to the 1st after this many days after it. */
    static final int PATH_BEFORE = 110, PATH_AFTER = 100;

    /** A tick on the path, the 1st of a month. */
    public static final class Tick {
        public double x, y, nx, ny;
        public String month;
    }

    /** One of the family's dots. */
    public static final class Dot {
        public double x, y;
        public int colour, number;
        public String date;
        public PlanetLoop.Point point;
    }

    /** The picture: its chart, the paths, the ticks, the dots and the words. */
    public static final class Chart extends SkyChart {
        Chart() {
            reachDeg = 60;
        }

        public PlanetLoop.Loop mars, jupiter;
        /** The paths on the chart, a point a day ({x, y}). */
        public final List<double[]> marsPath = new ArrayList<double[]>(), jupiterPath = new ArrayList<double[]>();
        public final List<Tick> ticks = new ArrayList<Tick>();
        public final List<Dot> dots = new ArrayList<Dot>();
        /** Where Mars stops, is closest and goes forward again on the chart (null: off it); where the arrow goes and which way. */
        public double[] back, closest, forward, arrow;
        /** Jupiter's opposition on the chart (null: off it). */
        public double[] jupiterMark;
        /** The words: the title and the line under it, then under the sky the loop, the distance, why, and the key. */
        public String title = "MARS GOES BACKWARDS", subtitle = "", caption = "", distance = "", why = PlanetLoop.WHY, legend = "";
        public boolean distanceOk;
        public String backWords = "", closestWords = "", forwardWords = "";
        TimeZone zone;
    }

    /**
     * The picture {@code width} px wide of Mars's loop ({@code mars}: its season, {@link PlanetLoop#season}), Jupiter's
     * ({@code jupiter}, or null), the family's diary {@code d} and what its dots say about the distance.
     */
    public static Chart plan(PlanetLoop.Loop mars, PlanetLoop.Loop jupiter, PlanetLoop.Diary d, PlanetLoop.Distance dist, BrightStars stars,
                             int width, TimeZone z) {
        Chart c = new Chart();
        c.mars = mars;
        c.jupiter = jupiter;
        c.zone = z;
        // aimed at the middle of the loop, framed round it (a month either side of its stations) and Jupiter's
        double[] mid = new double[3];
        double[] a = mars.days.isEmpty() ? Astro.vec(154 * DEG, 14.5 * DEG) : null;
        if (a == null) {
            double t0 = Double.isNaN(mars.backJd) ? mars.days.get(0).jdTt : mars.backJd, t1 = Double.isNaN(mars.forwardJd)
                    ? mars.days.get(mars.days.size() - 1).jdTt : mars.forwardJd;
            double[] p = PlanetLoop.at(PlanetLoop.MARS, t0).dir, q = PlanetLoop.at(PlanetLoop.MARS, t1).dir;
            for (int k = 0; k < 3; k++) mid[k] = p[k] + q[k];
            if (!SkyChart.normalize(mid)) mid = Astro.vec(154 * DEG, 14.5 * DEG);
        } else {
            mid = a;
        }
        c.aim(mid);
        double hw = Math.tan(MIN_WIDE_DEG / 2 * DEG), hh = Math.tan(MIN_TALL_DEG / 2 * DEG);
        double[] box = {-hw, hw, -hh, hh};
        for (PlanetLoop.Day day : mars.days) {
            boolean inLoop = Double.isNaN(mars.backJd) || (day.jdTt >= mars.backJd - 30 && day.jdTt <= mars.forwardJd + 30);
            if (inLoop && SkyChart.dot(day.dir, mid) > 0.5) SkyChart.grow(box, c.plane(day.dir));
        }
        if (jupiter != null && !Double.isNaN(jupiter.backJd)) {
            for (PlanetLoop.Day day : jupiter.days) {
                if (day.jdTt >= jupiter.backJd - 10 && day.jdTt <= jupiter.forwardJd + 10 && SkyChart.dot(day.dir, mid) > 0.5) {
                    SkyChart.grow(box, c.plane(day.dir));
                }
            }
        }
        if (SkyChart.dot(ACUBENS, mid) > 0.7) SkyChart.grow(box, c.plane(ACUBENS));
        double mx = 0.06 * (box[1] - box[0]), my = 0.08 * (box[3] - box[2]);
        box[0] -= mx;
        box[1] += mx;
        box[2] -= my;
        box[3] += my;
        // not too tall for a phone's screen and a message
        double bw = box[1] - box[0], bh = box[3] - box[2];
        if (bh < 0.62 * bw) {
            double add = (0.62 * bw - bh) / 2;
            box[2] -= add;
            box[3] += add;
        }
        c.frame(box, width, ShowerPicture.strip(width), band(width));
        // the paths, whole months from November to May (for a February opposition)
        double[] span = span(mars, z);
        for (PlanetLoop.Day day : mars.days) if (day.jdTt >= span[0] && day.jdTt <= span[1]) c.marsPath.add(c.at(day.dir));
        if (jupiter != null) {
            for (PlanetLoop.Day day : jupiter.days) if (day.jdTt >= span[0] && day.jdTt <= span[1]) c.jupiterPath.add(c.at(day.dir));
        }
        ticks(c, z, span);
        if (!Double.isNaN(mars.backJd)) {
            c.back = c.at(PlanetLoop.at(PlanetLoop.MARS, mars.backJd).dir);
            c.backWords = "stops " + shortDate(mars.backJd, z);
        }
        if (!Double.isNaN(mars.forwardJd)) {
            c.forward = c.at(PlanetLoop.at(PlanetLoop.MARS, mars.forwardJd).dir);
            c.forwardWords = "forward again " + shortDate(mars.forwardJd, z);
        }
        if (!Double.isNaN(mars.closestJd)) {
            c.closest = c.at(PlanetLoop.at(PlanetLoop.MARS, mars.closestJd).dir);
            c.closestWords = "closest " + shortDate(mars.closestJd, z);
        }
        if (!Double.isNaN(mars.oppositionJd) && !Double.isNaN(mars.backJd)) {
            // the arrow beside the path halfway from where it stops to the closest, the way Mars goes then (backwards),
            // on the path's south side, clear of the dots on it
            double t = (mars.backJd + mars.oppositionJd) / 2;
            double[] p = c.at(PlanetLoop.at(PlanetLoop.MARS, t).dir), q = c.at(PlanetLoop.at(PlanetLoop.MARS, t + 1).dir);
            if (p != null && q != null) {
                double dx = q[0] - p[0], dy = q[1] - p[1], l = Math.hypot(dx, dy);
                if (l > 0) {
                    double ux = dx / l, uy = dy / l, nx = -uy, ny = ux, off = 46 * width / 2000.0;
                    if (ny < 0) {
                        nx = -nx;
                        ny = -ny;
                    }
                    c.arrow = new double[]{p[0] + nx * off, p[1] + ny * off, ux, uy};
                }
            }
        }
        if (jupiter != null && !Double.isNaN(jupiter.oppositionJd)) c.jupiterMark = c.at(PlanetLoop.at(PlanetLoop.JUPITER, jupiter.oppositionJd).dir);
        // the family's dots
        for (int i = 0; i < d.points.size(); i++) {
            PlanetLoop.Point pt = d.points.get(i);
            double[] q = c.at(pt.dir());
            if (q == null) continue;
            Dot dot = new Dot();
            dot.x = q[0];
            dot.y = q[1];
            dot.point = pt;
            dot.number = i + 1;
            Calendar cal = Calendar.getInstance(z, Locale.US);
            cal.setTimeInMillis(pt.utcMs - 12 * 3600_000L);
            dot.colour = MONTHS[cal.get(Calendar.MONTH)];
            dot.date = shortDate(PlanetLoop.jdTt(pt.utcMs - 12 * 3600_000L), z);
            c.dots.add(dot);
        }
        c.nameStars(stars, 1.6, 6, "Regulus", "Denebola", "Algieba");
        words(c, d, dist, z);
        return c;
    }

    /** The words' band under the sky (px). */
    static int band(int w) {
        return Math.round(w * 0.2f);
    }

    /**
     * The path's span (TT Julian dates): from the 1st of the month {@link #PATH_BEFORE} days before opposition is in, to
     * the 1st of the month after the one {@link #PATH_AFTER} days after it is in (November to May, for 19 February).
     */
    public static double[] span(PlanetLoop.Loop mars, TimeZone z) {
        if (mars.days.isEmpty()) return new double[]{0, 0};
        if (Double.isNaN(mars.oppositionJd)) return new double[]{mars.days.get(0).jdTt, mars.days.get(mars.days.size() - 1).jdTt};
        return new double[]{firstOfMonth(mars.oppositionJd - PATH_BEFORE, z, 0), firstOfMonth(mars.oppositionJd + PATH_AFTER, z, 1)};
    }

    /** Midnight on the 1st of the month a moment is in (in the zone), {@code add} months on (TT Julian date). */
    private static double firstOfMonth(double jdTt, TimeZone z, int add) {
        Calendar cal = Calendar.getInstance(z, Locale.US);
        cal.setTimeInMillis(PlanetLoop.utcMs(jdTt));
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MONTH, add);
        return PlanetLoop.jdTt(cal.getTimeInMillis());
    }

    /** A planet's path for the Sky Window's Paths: where it is each day of the loop's span (J2000), and the months' first days. */
    public static final class Track {
        public final List<double[]> dirs = new ArrayList<double[]>();
        public final List<Double> jds = new ArrayList<Double>();
        /** Where each month's first day is in {@link #dirs}, and its words ("1 Jan"). */
        public final List<Integer> ticks = new ArrayList<Integer>();
        public final List<String> tickWords = new ArrayList<String>();
    }

    /** Planet {@code k}'s path, a point a day (midnight in the zone) over Mars's loop's span ({@link #span}). */
    public static Track track(int k, PlanetLoop.Loop mars, TimeZone z) {
        Track t = new Track();
        double[] s = span(mars, z);
        if (!(s[1] > s[0])) return t;
        Calendar cal = Calendar.getInstance(z, Locale.US);
        for (double jd = s[0]; jd <= s[1] + 1e-6; jd += 1) {
            t.dirs.add(PlanetLoop.at(k, jd).dir);
            t.jds.add(jd);
            cal.setTimeInMillis(PlanetLoop.utcMs(jd) + 3600_000L);
            if (cal.get(Calendar.DAY_OF_MONTH) == 1) {
                t.ticks.add(t.dirs.size() - 1);
                t.tickWords.add(shortDate(jd + 1 / 24.0, z));
            }
        }
        return t;
    }

    /** A tick across the path at each 1st of the month (midnight in the zone) in its span, and the month's name. */
    private static void ticks(Chart c, TimeZone z, double[] span) {
        if (c.mars.days.isEmpty()) return;
        double t0 = span[0] - 0.5, t1 = span[1] + 0.5;
        Calendar cal = Calendar.getInstance(z, Locale.US);
        cal.setTimeInMillis(PlanetLoop.utcMs(t0));
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        SimpleDateFormat f = new SimpleDateFormat("MMM", Locale.US);
        f.setTimeZone(z);
        for (int i = 0; i < 14; i++) {
            double t = PlanetLoop.jdTt(cal.getTimeInMillis());
            if (t > t1) break;
            if (t >= t0) {
                double[] p = c.at(PlanetLoop.at(PlanetLoop.MARS, t).dir), q = c.at(PlanetLoop.at(PlanetLoop.MARS, t + 0.5).dir);
                if (p != null && q != null && c.onSky(p[0], p[1], -10)) {
                    double dx = q[0] - p[0], dy = q[1] - p[1], l = Math.hypot(dx, dy);
                    Tick k = new Tick();
                    k.x = p[0];
                    k.y = p[1];
                    // square to the path (upright where it barely moves)
                    if (l < 1e-3) {
                        k.nx = 0;
                        k.ny = 1;
                    } else {
                        k.nx = -dy / l;
                        k.ny = dx / l;
                    }
                    k.month = f.format(cal.getTime());
                    c.ticks.add(k);
                }
            }
            cal.add(Calendar.MONTH, 1);
        }
    }

    private static void words(Chart c, PlanetLoop.Diary d, PlanetLoop.Distance dist, TimeZone z) {
        int n = d.points.size();
        SimpleDateFormat f = new SimpleDateFormat("d MMM yyyy", Locale.US);
        f.setTimeZone(z);
        if (n == 0) c.subtitle = "Mars's path through Leo this winter, and Jupiter's";
        else if (n == 1) c.subtitle = "Your Mars loop: 1 point, " + f.format(new Date(d.points.get(0).utcMs - 12 * 3600_000L));
        else c.subtitle = "Your Mars loop: " + n + " points, " + f.format(new Date(d.points.get(0).utcMs - 12 * 3600_000L)) + " to "
                + f.format(new Date(d.points.get(n - 1).utcMs - 12 * 3600_000L));
        c.caption = PlanetLoop.headline(d, c.mars, z);
        if (dist != null) {
            c.distance = PlanetLoop.distanceWords(dist, c.mars, z);
            c.distanceOk = dist.ok;
        }
        c.legend = "Dashed: Mars's path as the app works it out, a tick on the 1st of each month. Dots: your points, coloured by month."
                + (c.jupiter != null ? " Yellow: Jupiter's smaller loop." : "");
    }

    /** "11 Jan" (in the zone). */
    public static String shortDate(double jdTt, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat("d MMM", Locale.US);
        f.setTimeZone(z);
        return f.format(new Date(PlanetLoop.utcMs(jdTt)));
    }

    /** The picture's sky: night blue, with the catalogue's stars. */
    public static int[] sky(Chart c, BrightStars stars) {
        return SkyChart.sky(c, stars);
    }

    /** What {@link #paint} drew. */
    public static final class Drawn {
        public int pathSegments, jupiterSegments, ticks, dots, stations, figures;
        public boolean regulus;
    }

    /** The paths, marks, dots and words over the sky. */
    public static Drawn paint(Painter g, Chart c) {
        Drawn d = new Drawn();
        float s = c.w / 2000f;
        List<Figures.Figure> shown = new ArrayList<Figures.Figure>();
        List<float[]> figs = SkyChart.figureLines(c, s, shown, FIGURES);
        d.figures = shown.size();
        SkyChart.Labels L = new SkyChart.Labels(g, c);
        float pad = 34 * s;
        float tw = Math.max(g.width(c.title, 62 * s, true), g.width(c.subtitle, 32 * s, false));
        L.taken.add(new float[]{0, 0, pad + tw + 16 * s, pad + 120 * s});
        L.starDots(s);
        // the marks first, so no words cover them
        for (Dot dot : c.dots) L.taken.add(new float[]{(float) dot.x - 14 * s, (float) dot.y - 14 * s, (float) dot.x + 14 * s, (float) dot.y + 14 * s});
        double[][] marks = {c.back, c.closest, c.forward};
        for (double[] m : marks) if (m != null) L.taken.add(new float[]{(float) m[0] - 16 * s, (float) m[1] - 16 * s, (float) m[0] + 16 * s, (float) m[1] + 16 * s});
        // their words: the stations' always, then the ticks', the latest dot's and the first's, the others' where there's room
        List<SkyChart.Label> words = new ArrayList<SkyChart.Label>();
        String[] said = {c.backWords, c.closestWords, c.forwardWords};
        for (int k = 0; k < 3; k++) {
            double[] m = marks[k];
            if (m == null || !c.onSky(m[0], m[1], 0)) continue;
            float[] b = {(float) m[0] - 16 * s, (float) m[1] - 16 * s, (float) m[0] + 16 * s, (float) m[1] + 16 * s};
            SkyChart.Label l = L.beside(said[k], 28 * s, true, MARS, b, s, true);
            words.add(l);
            d.stations++;
        }
        if (c.arrow != null && c.onSky(c.arrow[0], c.arrow[1], 0)) {
            float[] b = {(float) c.arrow[0] - 42 * s, (float) c.arrow[1] - 20 * s, (float) c.arrow[0] + 42 * s, (float) c.arrow[1] + 20 * s};
            L.taken.add(b);
            SkyChart.Label l = L.beside("goes backwards", 28 * s, true, MARS, b, s, true);
            words.add(l);
        }
        for (Tick k : c.ticks) {
            float x = (float) (k.x + k.nx * 30 * s), y = (float) (k.y + k.ny * 30 * s);
            float[] b = {x - 4 * s, y - 4 * s, x + 4 * s, y + 4 * s};
            SkyChart.Label l = L.beside(k.month, 24 * s, false, MARS & 0x00FFFFFF | 0xC0000000, b, s, false);
            if (l == null) {
                x = (float) (k.x - k.nx * 30 * s);
                y = (float) (k.y - k.ny * 30 * s);
                l = L.beside(k.month, 24 * s, false, MARS & 0x00FFFFFF | 0xC0000000, new float[]{x - 4 * s, y - 4 * s, x + 4 * s, y + 4 * s}, s, false);
            }
            if (l != null) words.add(l);
        }
        if (c.jupiterMark != null && c.onSky(c.jupiterMark[0], c.jupiterMark[1], 0)) {
            float[] b = {(float) c.jupiterMark[0] - 10 * s, (float) c.jupiterMark[1] - 10 * s, (float) c.jupiterMark[0] + 10 * s,
                    (float) c.jupiterMark[1] + 10 * s};
            SkyChart.Label l = L.beside("Jupiter's loop", 26 * s, true, JUPITER, b, s, true);
            words.add(l);
        }
        for (int i = c.dots.size() - 1; i >= 0; i--) {
            Dot dot = c.dots.get(i);
            boolean must = i == c.dots.size() - 1 || i == 0;
            float[] b = {(float) dot.x - 14 * s, (float) dot.y - 14 * s, (float) dot.x + 14 * s, (float) dot.y + 14 * s};
            SkyChart.Label l = L.beside(dot.date, 24 * s, true, dot.colour, b, s, must);
            if (l != null) words.add(l);
        }
        L.starNames(s);
        L.figureNames(s, shown);
        // drawn from the back: the figures, the names, Jupiter, Mars's path, its ticks and marks, the dots, the words
        for (float[] f : figs) g.line(f[0], f[1], f[2], f[3], 2f * s, SkyChart.FIGURE);
        for (SkyChart.Label l : L.names) {
            l.draw(g);
            if (l.text.equals("Regulus")) d.regulus = true;
        }
        d.jupiterSegments = path(g, c, c.jupiterPath, 3.5f * s, JUPITER & 0x00FFFFFF | 0xB0000000, 0, 0);
        d.pathSegments = path(g, c, c.marsPath, 4.5f * s, MARS, 20 * s, 13 * s);
        for (Tick k : c.ticks) {
            g.line((float) (k.x - k.nx * 16 * s), (float) (k.y - k.ny * 16 * s), (float) (k.x + k.nx * 16 * s), (float) (k.y + k.ny * 16 * s), 4 * s, MARS);
            d.ticks++;
        }
        for (double[] m : marks) if (m != null && c.onSky(m[0], m[1], 0)) g.ring((float) m[0], (float) m[1], 13 * s, 3.5f * s, MARS);
        if (c.jupiterMark != null && c.onSky(c.jupiterMark[0], c.jupiterMark[1], 0)) {
            g.disc((float) c.jupiterMark[0], (float) c.jupiterMark[1], 7 * s, JUPITER);
        }
        if (c.arrow != null && c.onSky(c.arrow[0], c.arrow[1], 0)) arrow(g, c.arrow, s);
        for (int i = 0; i < c.dots.size(); i++) {
            Dot dot = c.dots.get(i);
            float x = (float) dot.x, y = (float) dot.y;
            g.disc(x, y, 13 * s, 0xC0000000);
            g.disc(x, y, 10 * s, dot.colour);
            if (i == c.dots.size() - 1) g.ring(x, y, 17 * s, 3 * s, WHITE);
            d.dots++;
        }
        for (SkyChart.Label l : words) l.draw(g);
        // the title, and the words under the sky
        g.text(c.title, pad, pad + 58 * s, 62 * s, true, MARS);
        if (!c.subtitle.isEmpty()) g.text(c.subtitle, pad, pad + 104 * s, 32 * s, false, 0xFFE0E0E0);
        float y = c.skyH + 60 * s, max = c.w - 2 * pad;
        SkyChart.fit(g, c.caption, pad, y, 44 * s, true, WHITE, max);
        y += 54 * s;
        y = lines(g, c.distance, pad, y, 31 * s, c.distanceOk ? GOLD : 0xFFE0E0E0, max, 2);
        y = lines(g, c.why, pad, y + 6 * s, 28 * s, 0xFFCFD8DC, max, 2);
        SkyChart.fit(g, c.legend, pad, y + 8 * s, 24 * s, false, DIM, max);
        return d;
    }

    /** A path on the chart, a segment a day (dashed when {@code on} > 0), cut at the sky's edges; how many segments show. */
    private static int path(Painter g, Chart c, List<double[]> pts, float stroke, int argb, float on, float off) {
        int n = 0;
        float phase = 0;
        for (int i = 0; i + 1 < pts.size(); i++) {
            double[] a = pts.get(i), b = pts.get(i + 1);
            if (a == null || b == null) continue;
            double[] e = SkyChart.inside(a[0], a[1], b[0], b[1], c.w, c.skyH);
            if (e == null) continue;
            if (on > 0) phase = SkyChart.dashed(g, e[0], e[1], e[2], e[3], stroke, argb, on, off, phase);
            else g.line((float) e[0], (float) e[1], (float) e[2], (float) e[3], stroke, argb);
            n++;
        }
        return n;
    }

    /** An arrow 80 px long (at 2000 px wide) whose middle is at (x, y), pointing along (dx, dy). */
    private static void arrow(Painter g, double[] a, float s) {
        float dx = (float) a[2], dy = (float) a[3], half = 40 * s, L = 22 * s, W = 12 * s;
        float x = (float) a[0] + dx * half, y = (float) a[1] + dy * half;
        g.line((float) a[0] - dx * half, (float) a[1] - dy * half, x, y, 5 * s, MARS);
        float bx = x - dx * L, by = y - dy * L;
        g.line(x, y, bx - dy * W, by + dx * W, 5 * s, MARS);
        g.line(x, y, bx + dy * W, by - dx * W, 5 * s, MARS);
    }

    /** Words wrapped onto at most {@code most} lines {@code max} px wide (the last one shrunk to fit); returns the next line's baseline. */
    static float lines(Painter g, String t, float x, float y, float size, int argb, float max, int most) {
        if (t == null || t.isEmpty()) return y;
        String[] w = t.split(" ");
        StringBuilder line = new StringBuilder();
        int made = 0;
        int i = 0;
        while (i < w.length) {
            line.setLength(0);
            if (made == most - 1) {
                for (int k = i; k < w.length; k++) line.append(k > i ? " " : "").append(w[k]);
                SkyChart.fit(g, line.toString(), x, y, size, false, argb, max);
                return y + size * 1.3f;
            }
            line.append(w[i++]);
            while (i < w.length && g.width(line + " " + w[i], size, false) <= max) line.append(' ').append(w[i++]);
            g.text(line.toString(), x, y, size, false, argb);
            y += size * 1.3f;
            made++;
        }
        return y;
    }
}
