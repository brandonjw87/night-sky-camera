package com.brandon.nightsky.processing;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The Sun spinning (3.11): a movie of the Sun turning, made from your own Sunshots. Each Sunshot keeps a spin frame:
 * the stacked Sun redrawn {@link #SIDE} px square with the Sun's own north up and its west on the right (the way its
 * turn carries the spots), its middle in the same place and its radius {@link #R} px every day (the Sun looks 3% bigger
 * in January than in July, as the Earth is nearer it; and the phone was held at a different turn each day). Its
 * brightness is evened out too: divided by the limb darkening measured on that day's photo ({@link SunSpots}), times one
 * standard law, so a hazy day and a clear one look alike.
 * <p>
 * Then the days play as a flip book, two a second with a short fade, as Galileo's 38 drawings of 1612 would if you
 * riffled them; or smoothly, six frames for each day between them: each point of a frame in between is found on the
 * days before and after it where the Sun's turn at its latitude (faster at the equator: {@link SunSpin#law}) puts it
 * then (the idea of SunPy's differential_rotate), and the two blended by time and by how well each day saw it
 * (a point near the edge is seen at a slant). Where neither day saw a point, the plain disk shows.
 */
public final class SunSpinMovie {
    private SunSpinMovie() {}

    static final double DEG = Math.PI / 180;
    static final double DAY = 86_400_000.0;

    /** A spin frame's side (px), the disk's middle (pixel indices) and radius (px). */
    public static final int SIDE = 512;
    public static final double CX = 256, CY = 256, R = 240;
    /** The one limb darkening every frame gets: {@code 1 - LIMB (1 - mu)}. */
    public static final double LIMB = 0.6;
    /** The most days in one movie. */
    public static final int MAX_DAYS = 30;
    /** The movie card: this many days, spanning this many. */
    public static final int CARD_DAYS = 5;
    public static final double CARD_SPAN = 7;
    /** The flip book: each day this long (ms), the fade into it this long, in this many steps. */
    public static final int DAY_MS = 500, FADE_MS = 150, FADE_STEPS = 3;
    /** The smooth movie: frames for each day between photos, frames a second. */
    public static final int PER_DAY = 6, FPS = 12;
    /** A day sees a point well enough to show it from this mu (fading in to the second). */
    static final double SEEN_FROM = 0.15, SEEN_WELL = 0.3;

    // ------------------------------------------------------------------------------------------------
    // a day's frame

    /**
     * The day's spin frame as light (1: the disk's middle), {@link #SIDE} square: the stack's brightness {@code L}
     * ({@code w} x {@code h}) with its disk and up as the spots were found ({@code sp}, its up after NOAA's regions put it
     * right) and the Sun's turn then ({@code v}).
     */
    public static float[] light(float[] L, int w, int h, SunSpots.Result sp, SunGeo.View v) {
        float[] out = new float[SIDE * SIDE];
        double turn = (v.p - sp.upPa) * DEG, c = Math.cos(turn), s = Math.sin(turn);
        double[] abc = {sp.centre, -sp.u * sp.centre, -sp.v * sp.centre};
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                double ux = (i - CX) / R, uy = -(j - CY) / R, d = Math.hypot(i - CX, j - CY);
                if (d > R + 0.5) continue;
                double cover = Math.min(1, R + 0.5 - d);
                // the edge's pixels are sampled just inside it
                double rho = d / R, k = rho > 0.995 ? 0.995 / rho : 1;
                double ax = ux * k, ay = uy * k, rr = ax * ax + ay * ay, mu = Math.sqrt(Math.max(0, 1 - rr));
                // the Sun's north up turned to the photo's up
                double px = ax * c - ay * s, py = ax * s + ay * c;
                double x = sp.cx + sp.r * px, y = sp.cy - sp.r * py;
                double q = 1 - mu, law = abc[0] + abc[1] * q + abc[2] * q * q;
                double flat = law > 0 ? MoonStack.cubic(L, w, h, x, y) / law : 1;
                // right at the edge the photo's own blur darkens it: the plain disk there
                double edge = smoothstep(0.965, 0.995, Math.sqrt(rr));
                flat = flat * (1 - edge) + edge;
                out[j * SIDE + i] = (float) (Math.max(0, flat) * (1 - LIMB * q) * cover);
            }
        }
        return out;
    }

    /** The light in the Sunshot's gold (as {@link SunLook#enlarge}): the frame to save. */
    public static int[] gold(float[] y) {
        int n = y.length;
        float[] R = new float[n], G = new float[n], B = new float[n];
        for (int k = 0; k < n; k++) {
            double v = y[k], t = Math.max(0, Math.min(1.15, v));
            R[k] = (float) v;
            G[k] = (float) (v * (0.47 + 0.22 * t));
            B[k] = (float) (v * (0.05 + 0.15 * t * t));
        }
        return MoonLook.argb(R, G, B);
    }

    /** The day's spin frame, in gold: {@link #light} then {@link #gold}. */
    public static int[] frame(float[] L, int w, int h, SunSpots.Result sp, SunGeo.View v) {
        return gold(light(L, w, h, sp, v));
    }

    /** Where a place on the Sun is in a spin frame with the Sun's B0: {x, y (px), mu}. */
    public static double[] pixel(double lat, double cmd, double b0) {
        SunGeo.View v = new SunGeo.View();
        v.b0 = b0;
        double[] d = v.disk(lat, cmd);
        return new double[]{CX + R * d[0], CY - R * d[1], d[2]};
    }

    /** The place on the Sun at a point of a spin frame: {latitude, central meridian distance, mu}; null off the disk. */
    public static double[] place(double x, double y, double b0) {
        SunGeo.View v = new SunGeo.View();
        v.b0 = b0;
        return v.fromPicture(x, y, CX, CY, R, 0);
    }

    static double smoothstep(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    // ------------------------------------------------------------------------------------------------
    // the movie

    /** One day of a movie: when, the Sun's B0 and L0 then, its spin frame's file name. */
    public static final class Day {
        public long ms;
        public double b0, l0;
        public String file = "";
    }

    /** Where the frames come from (the app's files; the tests' memory): ARGB, {@link #SIDE} square, or null. */
    public interface Frames {
        int[] load(Day d) throws IOException;
    }

    /** Where the movie goes, frame after frame: shown for {@code ms}, with its caption ("Day 5 · the Sun has turned 66°"). */
    public interface Out {
        void frame(int[] argb, int ms, String caption) throws IOException;
    }

    /** The movie's days: the diary's days with a spin frame, oldest first, the last {@link #MAX_DAYS} days' worth. */
    public static List<Day> days(List<SunDiary.Entry> diary) {
        List<Day> out = new ArrayList<Day>();
        for (SunDiary.Entry e : diary) {
            if (e.spin == null || e.spin.isEmpty()) continue;
            Day d = new Day();
            d.ms = e.ms;
            d.file = e.spin;
            if (!Double.isNaN(e.b0) && !Double.isNaN(e.l0)) {
                d.b0 = e.b0;
                d.l0 = e.l0;
            } else {
                double[] ph = SunGeo.physical(Astro.jdTt(Astro.jdUtc(e.ms)));
                d.b0 = ph[1];
                d.l0 = ph[2];
            }
            out.add(d);
        }
        Collections.sort(out, new Comparator<Day>() {
            @Override
            public int compare(Day a, Day b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        if (!out.isEmpty()) {
            long last = out.get(out.size() - 1).ms;
            while (out.size() > 1 && last - out.get(0).ms > MAX_DAYS * DAY) out.remove(0);
        }
        return out;
    }

    /** Enough days for the movie card: five or more, spanning a week or more. */
    public static boolean card(List<Day> days) {
        return days.size() >= CARD_DAYS && (days.get(days.size() - 1).ms - days.get(0).ms) / DAY >= CARD_SPAN - 0.25;
    }

    /** "Day 5 · the Sun has turned 66°": the days since the first, and how far the Sun has turned as we see it since. */
    public static String caption(Day first, long ms) {
        double days = (ms - first.ms) / DAY;
        double turned = days * (SunGeo.CARRINGTON_RATE - SunSpin.earth(first.ms));
        return String.format(Locale.US, "Day %d · the Sun has turned %.0f°", Math.round(Math.floor(days + 0.5)) + 1, turned);
    }

    /**
     * The flip book: each day {@link #DAY_MS}, faded into from the day before over {@link #FADE_MS}. The frames made;
     * days whose frames won't load are left out.
     */
    public static int flipBook(List<Day> days, Frames in, Out out) throws IOException {
        int[] prev = null;
        int n = 0;
        Day first = null;
        for (Day d : days) {
            int[] cur = in.load(d);
            if (cur == null || cur.length != SIDE * SIDE) continue;
            if (first == null) first = d;
            String cap = caption(first, d.ms);
            if (prev != null) {
                for (int k = 1; k <= FADE_STEPS; k++) {
                    out.frame(blend(prev, cur, k / (FADE_STEPS + 1.0)), FADE_MS / FADE_STEPS, cap);
                    n++;
                }
            }
            out.frame(cur, prev != null ? DAY_MS - FADE_MS : DAY_MS, cap);
            n++;
            prev = cur;
        }
        return n;
    }

    /** Two frames mixed, {@code f} of the second (in light, not in the gold's codes). */
    static int[] blend(int[] a, int[] b, double f) {
        int[] out = new int[a.length];
        float[] lin = linear();
        for (int k = 0; k < a.length; k++) {
            int p = a[k], q = b[k], o = 0xFF000000;
            for (int sh = 16; sh >= 0; sh -= 8) {
                double v = lin[(p >> sh) & 255] * (1 - f) + lin[(q >> sh) & 255] * f;
                o |= encode(v) << sh;
            }
            out[k] = o;
        }
        return out;
    }

    /**
     * The smooth movie: {@link #PER_DAY} frames for each day between photos, at {@link #FPS} a second, each in-between
     * frame worked out from the photos before and after it ({@link #between}); the last day held for half a second.
     */
    public static int smooth(List<Day> days, Frames in, Out out, Progress pr) throws IOException {
        int n = 0;
        int[] prev = null;
        Day prevDay = null, first = null;
        int frameMs = Math.round(1000f / FPS);
        int total = 0;
        for (int i = 0; i + 1 < days.size(); i++) total += Math.max(1, (int) Math.round((days.get(i + 1).ms - days.get(i).ms) / DAY * PER_DAY));
        int done = 0;
        for (Day d : days) {
            int[] cur = in.load(d);
            if (cur == null || cur.length != SIDE * SIDE) continue;
            if (first == null) first = d;
            if (prev != null) {
                int steps = Math.max(1, (int) Math.round((d.ms - prevDay.ms) / DAY * PER_DAY));
                for (int s = 0; s < steps; s++) {
                    if (pr != null && pr.cancelled()) throw new CancelledException();
                    long t = prevDay.ms + Math.round((d.ms - prevDay.ms) * (s / (double) steps));
                    int[] f = s == 0 ? prev : between(prevDay, prev, d, cur, t);
                    out.frame(f, frameMs, caption(first, t));
                    n++;
                    done++;
                    if (pr != null) pr.update("Turning the Sun", total > 0 ? done / (float) total : 1f);
                }
            }
            prev = cur;
            prevDay = d;
        }
        if (prev != null) {
            out.frame(prev, Math.max(frameMs, 500), caption(first, prevDay.ms));
            n++;
        }
        return n;
    }

    /**
     * The Sun at {@code ms}, between day {@code a} and day {@code b}: each point of the frame put on the Sun (its latitude
     * and Carrington longitude then), carried back and on by the turn at its latitude to where it was on each day, and
     * looked up there (if that day saw it well), shaded for where it is now, and the two mixed by how near in time each
     * day is and how well it saw the point. Where neither did, the plain disk.
     */
    public static int[] between(Day a, int[] fa, Day b, int[] fb, long ms) {
        int[] out = new int[SIDE * SIDE];
        double[] ph = SunGeo.physical(Astro.jdTt(Astro.jdUtc(ms)));
        double b0 = ph[1], l0 = ph[2];
        double ta = (ms - a.ms) / DAY, tb = (ms - b.ms) / DAY, f = (ms - a.ms) / (double) (b.ms - a.ms);
        float[] lin = linear();
        double cb = Math.cos(b0 * DEG), sb = Math.sin(b0 * DEG);
        double cba = Math.cos(a.b0 * DEG), sba = Math.sin(a.b0 * DEG), cbb = Math.cos(b.b0 * DEG), sbb = Math.sin(b.b0 * DEG);
        double[] pa = new double[3], pb = new double[3];
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                double ux = (i - CX) / R, uy = -(j - CY) / R, d = Math.hypot(i - CX, j - CY);
                if (d > R + 0.5) {
                    out[j * SIDE + i] = 0xFF000000;
                    continue;
                }
                double cover = Math.min(1, R + 0.5 - d);
                double rho = d / R, k = rho > 0.995 ? 0.995 / rho : 1;
                double x = ux * k, y = uy * k, z = Math.sqrt(Math.max(0, 1 - x * x - y * y));
                // on the Sun now: latitude and longitude from the disk's middle
                double sl = y * cb + z * sb, lat = Math.asin(Math.max(-1, Math.min(1, sl)));
                double cmd = Math.atan2(x, -y * sb + z * cb);
                double L = l0 * DEG + cmd, drift = (SunSpin.law(lat / DEG) - SunGeo.CARRINGTON_RATE) * DEG;
                double wa = look(L - drift * ta - a.l0 * DEG, lat, cba, sba, pa) ? (1 - f) * seen(pa[2]) : 0;
                double wb = look(L - drift * tb - b.l0 * DEG, lat, cbb, sbb, pb) ? f * seen(pb[2]) : 0;
                double plain = 1 - LIMB * (1 - z);
                int o = 0xFF000000;
                double sum = wa + wb;
                for (int sh = 16; sh >= 0; sh -= 8) {
                    double v;
                    if (sum > 1e-6) {
                        double va = wa > 0 ? sample(fa, pa[0], pa[1], sh, lin) / (1 - LIMB * (1 - pa[2])) : 0;
                        double vb = wb > 0 ? sample(fb, pb[0], pb[1], sh, lin) / (1 - LIMB * (1 - pb[2])) : 0;
                        v = (wa * va + wb * vb) / sum * plain;
                    } else {
                        // the plain disk, in the frames' own gold
                        v = goldLight(plain, sh);
                    }
                    o |= encode(v * cover) << sh;
                }
                out[j * SIDE + i] = o;
            }
        }
        return out;
    }

    /** A place (longitude from the day's disk middle, latitude; radians) on a day's frame: {x, y, mu} into {@code p}; false on the far side. */
    static boolean look(double cmd, double lat, double cb, double sb, double[] p) {
        double cl = Math.cos(lat), sl = Math.sin(lat), cc = Math.cos(cmd);
        double x = cl * Math.sin(cmd), y = cb * sl - sb * cl * cc, z = sb * sl + cb * cl * cc;
        if (z <= SEEN_FROM) return false;
        p[0] = CX + R * x;
        p[1] = CY - R * y;
        p[2] = z;
        return true;
    }

    /** How well a day saw a point at {@code mu}: none at the edge, fully from {@link #SEEN_WELL} in. */
    static double seen(double mu) {
        return smoothstep(SEEN_FROM, SEEN_WELL, mu);
    }

    /** One colour of a frame at (x, y), bilinear, in light. */
    static double sample(int[] f, double x, double y, int sh, float[] lin) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy;
        ix = Math.max(0, Math.min(SIDE - 2, ix));
        iy = Math.max(0, Math.min(SIDE - 2, iy));
        int k = iy * SIDE + ix;
        double v00 = lin[(f[k] >> sh) & 255], v10 = lin[(f[k + 1] >> sh) & 255], v01 = lin[(f[k + SIDE] >> sh) & 255], v11 = lin[(f[k + SIDE + 1] >> sh) & 255];
        return (v00 * (1 - fx) + v10 * fx) * (1 - fy) + (v01 * (1 - fx) + v11 * fx) * fy;
    }

    /** One colour of the gold of plain light {@code y} (red 16, green 8, blue 0), in light, as {@link #gold} makes it below its shoulder. */
    static double goldLight(double y, int sh) {
        double t = Math.max(0, Math.min(1.15, y));
        return sh == 16 ? y : sh == 8 ? y * (0.47 + 0.22 * t) : y * (0.05 + 0.15 * t * t);
    }

    private static float[] LINEAR;

    /** sRGB codes to light. */
    static synchronized float[] linear() {
        if (LINEAR == null) {
            float[] l = new float[256];
            for (int i = 0; i < 256; i++) {
                double e = i / 255.0;
                l[i] = (float) (e <= 0.04045 ? e / 12.92 : Math.pow((e + 0.055) / 1.055, 2.4));
            }
            LINEAR = l;
        }
        return LINEAR;
    }

    private static int[] CODES;

    /** Light to an sRGB code (from a table of 4096 steps). */
    static int encode(double v) {
        int[] c = CODES;
        if (c == null) {
            c = new int[4096];
            for (int i = 0; i < c.length; i++) c[i] = MoonLook.srgb8(i / 4095.0);
            CODES = c;
        }
        int i = (int) Math.round(v * 4095);
        return c[i < 0 ? 0 : i > 4095 ? 4095 : i];
    }
}
