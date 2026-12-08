package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Demon Star (3.11): three stars whose brightness changes, measured in the app's own frames. Algol, in Perseus,
 * dims from magnitude 2.1 to 3.4 for a few hours every 2 days 20 hours 49 minutes, when a big dim orange star passes in
 * front of a small bright blue-white one (Goodricke 1783 timed it; Baron et al. 2012 photographed the pair's orbit).
 * Betelgeuse, Orion's red shoulder, swells and shrinks by itself and faded to 1.6 in early 2020, the Great Dimming
 * (Montargès et al. 2021). T Coronae Borealis, the Blaze Star, is about magnitude 10, too faint to see, and is due to
 * flare up to about 2 for a week, as it did in 1866 and 1946.
 * <p>
 * Here: when Algol's eclipses come (its published elements, see {@link #ALGOL_EPOCH_HJD}), which one is well placed
 * tonight for the Tonight card and its plan, and the measuring itself: each star's light in the session's short frames
 * (the bright-star brackets, {@link StarBrackets}, 16 times shorter, so bright stars aren't burnt white) against an
 * ensemble of steady neighbours from the catalogue, the way the AAVSO's DSLR observers do it: the frame's zero point
 * from the neighbours, a colour term fitted on them (the camera's green isn't quite the eye's V), the air's dimming
 * (a little more for a lower star) taken out, and frames under cloud left out. Algol's frames then make a light curve
 * ({@link LightCurve}); Betelgeuse's give one value a night for its diary; T CrB's say "Quiet tonight" or "NOVA!".
 */
public final class VariableStars {
    private VariableStars() {}

    // ------------------------------------------------------------------------------------------------
    // the stars

    /** A variable star the app watches. */
    public static final class Star {
        public final String id, name, nick;
        /** J2000 (degrees), as the Hipparcos and Gaia positions give them. */
        public final double raDeg, decDeg;
        /** Its usual brightness (V), the faintest or brightest it gets, and its colour (B-V). */
        public final double v, vOther, bv;
        public final double[] dir;

        Star(String id, String name, String nick, double raDeg, double decDeg, double v, double vOther, double bv) {
            this.id = id;
            this.name = name;
            this.nick = nick;
            this.raDeg = raDeg;
            this.decDeg = decDeg;
            this.v = v;
            this.vOther = vOther;
            this.bv = bv;
            dir = Astro.vec(raDeg * Astro.DEG, decDeg * Astro.DEG);
        }
    }

    /** Algol, beta Persei: V 2.12 out of eclipse, 3.39 at the primary minimum (GCVS). */
    public static final Star ALGOL = new Star("algol", "Algol", "the Demon Star", 47.04221, 40.95565, 2.12, 3.39, -0.05);
    /** Betelgeuse, alpha Orionis: about 0.5 usually (0.0 to 1.6), very red. */
    public static final Star BETELGEUSE = new Star("betelgeuse", "Betelgeuse", "Orion's red shoulder", 88.79294, 7.40706, 0.50, 1.6, 1.85);
    /** T Coronae Borealis: about 10 between eruptions, about 2 at the top of one (1866: 2.0; 1946: 3.0). */
    public static final Star T_CRB = new Star("tcrb", "T Coronae Borealis", "the Blaze Star", 239.87567, 25.92017, 10.0, 2.0, 1.40);
    public static final Star[] ALL = {ALGOL, BETELGEUSE, T_CRB};

    /** Brighter than this at T CrB's place is an eruption: it's never brighter than about 9.5 between them. */
    public static final double NOVA_MAG = 6.0;

    // ------------------------------------------------------------------------------------------------
    // Algol's eclipses

    /**
     * Algol's primary minima: heliocentric Julian date of one, and the period (days). Kreiner's up-to-date elements
     * (Kreiner 2004, Acta Astronomica 54, 207, as the BAV quotes them: BAV Rundbrief 65 (2016) no. 2, p. 49): HJD
     * 2452500.1750 + 2.8673390 E. They agree within 11 minutes with Sky &amp; Telescope's published minima of
     * November and December 2025 (see the sim's VariableTest). The GCVS's older linear elements ({@link
     * #GCVS_EPOCH_HJD}) now run more than four hours early: Algol's period has lengthened since the 1990s (its O-C, the
     * observed minus the computed time, has risen by about 0.18 day since, Jetsu 2021, ApJ 920, 137), and the third
     * star, Algol C, swings the times by about 7 minutes either way every 1.86 years.
     */
    public static final double ALGOL_EPOCH_HJD = 2452500.1750, ALGOL_PERIOD_D = 2.8673390;
    /** The GCVS's elements (Samus et al. 2017, http://www.sai.msu.su/gcvs/gcvs/): HJD 2445641.5135 + 2.8673043 E. */
    public static final double GCVS_EPOCH_HJD = 2445641.5135, GCVS_PERIOD_D = 2.8673043;
    /** Light's time across one astronomical unit (days). */
    static final double AU_LIGHT_DAYS = 499.004784 / 86400.0;

    /**
     * Algol's two stars (Baron et al. 2012, ApJ 752, 20; Richards 1993): the bright blue-white B8 star's radius, the
     * dim orange K0 subgiant's, their distance apart (solar radii), and the orbit's tilt from edge-on. The orange star
     * gives about 5% of the pair's light in V: from the eclipse's depth with these sizes.
     */
    public static final double ALGOL_RA_RSUN = 2.73, ALGOL_RB_RSUN = 3.48, ALGOL_A_RSUN = 14.1, ALGOL_TILT_DEG = 8.6;
    static final double ALGOL_LIGHT_A = 0.949;

    /** The heliocentric correction (days) at a UTC Julian date for a star's J2000 direction: HJD = JD + this. */
    public static double helio(double jdUtc, double[] dir) {
        double[] s = Astro.sunOfDate(Astro.jdTt(jdUtc));
        double au = s[3] / Astro.AU_KM;
        // the light reaches the Earth before the Sun when the Earth is on the star's side (the Sun opposite it)
        return -(s[0] * dir[0] + s[1] * dir[1] + s[2] * dir[2]) * au * AU_LIGHT_DAYS;
    }

    /** The UTC Julian date at the Earth of a heliocentric one, for a star. */
    public static double jdOf(double hjd, double[] dir) {
        double jd = hjd;
        for (int i = 0; i < 3; i++) jd = hjd - helio(jd, dir);
        return jd;
    }

    static long msOfJd(double jd) {
        return Math.round((jd - 2440587.5) * 86_400_000.0);
    }

    /** Algol's primary minimum nearest a time (Unix ms), by the given elements. */
    public static long minimumNear(long ms, double epochHjd, double period) {
        double hjd = Astro.jdUtc(ms) + helio(Astro.jdUtc(ms), ALGOL.dir);
        double e = Math.rint((hjd - epochHjd) / period);
        return msOfJd(jdOf(epochHjd + e * period, ALGOL.dir));
    }

    /** Algol's primary minimum nearest a time (Unix ms), by the adopted elements. */
    public static long minimumNear(long ms) {
        return minimumNear(ms, ALGOL_EPOCH_HJD, ALGOL_PERIOD_D);
    }

    /** Algol's primary minima between two times (Unix ms), by the adopted elements, in order. */
    public static List<Long> minima(long fromMs, long toMs) {
        List<Long> out = new ArrayList<Long>();
        double p = ALGOL_PERIOD_D * 86_400_000.0;
        long m = minimumNear(fromMs);
        if (m < fromMs) m = minimumNear(m + Math.round(p));
        while (m <= toMs) {
            out.add(m);
            m = minimumNear(m + Math.round(p));
        }
        return out;
    }

    /**
     * Where Algol's dim orange star is against the bright one, {@code hours} from the middle of a primary eclipse (solar
     * radii, as we see them: {x along the orbit, y across it, +1 if the orange star is the nearer}).
     */
    public static double[] algolSeparation(double hours) {
        double ph = 2 * Math.PI * hours / (ALGOL_PERIOD_D * 24);
        double ci = Math.sin(ALGOL_TILT_DEG * Astro.DEG);
        return new double[]{ALGOL_A_RSUN * Math.sin(ph), ALGOL_A_RSUN * ci * Math.cos(ph), Math.cos(ph) > 0 ? 1 : -1};
    }

    /**
     * Algol's V magnitude {@code hours} from the middle of a primary eclipse: two even discs (the sizes above), the
     * bright one partly covered by the dim one, scaled so the eclipse takes it from {@link Star#v} to {@link
     * Star#vOther}. About 9.5 hours from start to end; the shallow secondary eclipse half an orbit later.
     */
    public static double algolModel(double hours) {
        double[] s = algolSeparation(hours);
        double d = Math.hypot(s[0], s[1]);
        double la = ALGOL_LIGHT_A, lb = 1 - la;
        double f;
        if (s[2] > 0) f = la * (1 - overlap(d, ALGOL_RA_RSUN, ALGOL_RB_RSUN) / (Math.PI * ALGOL_RA_RSUN * ALGOL_RA_RSUN)) + lb;
        else f = la + lb * (1 - overlap(d, ALGOL_RB_RSUN, ALGOL_RA_RSUN) / (Math.PI * ALGOL_RB_RSUN * ALGOL_RB_RSUN));
        return ALGOL.v - 2.5 * Math.log10(Math.max(1e-6, f));
    }

    /** The area two discs of radii r1 and r2, d apart, share. */
    static double overlap(double d, double r1, double r2) {
        if (d >= r1 + r2) return 0;
        if (d <= Math.abs(r1 - r2)) return Math.PI * Math.min(r1, r2) * Math.min(r1, r2);
        double a = r1 * r1 * Math.acos(Math.max(-1, Math.min(1, (d * d + r1 * r1 - r2 * r2) / (2 * d * r1))));
        double b = r2 * r2 * Math.acos(Math.max(-1, Math.min(1, (d * d + r2 * r2 - r1 * r1) / (2 * d * r2))));
        double c = 0.5 * Math.sqrt(Math.max(0, (-d + r1 + r2) * (d + r1 - r2) * (d - r1 + r2) * (d + r1 + r2)));
        return a + b - c;
    }

    // ------------------------------------------------------------------------------------------------
    // tonight

    /** Around the minimum the phone lies down this long either side (minutes): the steep part of the dip. */
    public static final int WINDOW_MIN = 90;
    /** The window must hold at least this much either side of the minimum (minutes). */
    static final int NEED_MIN = 40;
    /** Algol at least this high at the minimum, and through the window (degrees); the Sun this low (degrees). */
    static final double MIN_ALT = 40, WINDOW_ALT = 25, SUN_DOWN = -10;

    /** An eclipse of Algol well placed on a night. */
    public static final class Dimming {
        /** The predicted minimum, and when to lie the phone down (Unix ms). */
        public long minMs, fromMs, toMs;
        /** Algol's height and direction at the minimum (degrees; azimuth from north). */
        public double alt, az;
        /** "Algol, the Demon Star, dims tonight: faintest at 9:40 PM, right overhead. Lay the phone down from 8:10 to 11:10." */
        public String line = "";
        /** The night it's on (yyyy-MM-dd, the evening's date). */
        public String night = "";
    }

    /** Algol's eclipse well placed in tonight's dark (the night {@code t} covers, from now), or null. */
    public static Dimming tonight(Tonight t, long nowMs) {
        if (t == null) return null;
        for (long m : minima(t.fromMs - WINDOW_MIN * 60_000L, t.toMs + WINDOW_MIN * 60_000L)) {
            Dimming d = placed(m, t.latDeg, t.lonDeg, t.zone);
            if (d == null || d.toMs < nowMs + 30 * 60_000L) continue;
            d.line = line(d, t.zone, true);
            return d;
        }
        return null;
    }

    /** The next well placed eclipse within {@code days} from now, at a place, or null. */
    public static Dimming next(double latDeg, double lonDeg, long nowMs, TimeZone z, int days) {
        for (long m : minima(nowMs - WINDOW_MIN * 60_000L, nowMs + days * 86_400_000L)) {
            Dimming d = placed(m, latDeg, lonDeg, z);
            if (d == null || d.toMs < nowMs + 30 * 60_000L) continue;
            d.line = line(d, z, NightGuide.eveningOf(m, z).equals(NightGuide.eveningOf(nowMs, z)));
            return d;
        }
        return null;
    }

    /** The eclipse at {@code minMs} as seen from a place: its window in the dark with Algol high, or null if it's not. */
    static Dimming placed(long minMs, double latDeg, double lonDeg, TimeZone z) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(minMs), lat, lon), ALGOL.dir[0], ALGOL.dir[1], ALGOL.dir[2], e);
        double alt = Astro.altitude(e) / Astro.DEG;
        if (alt < MIN_ALT || Tonight.sunAlt(minMs, lat, lon) > SUN_DOWN) return null;
        long step = 5 * 60_000L, from = minMs, to = minMs;
        while (from - step >= minMs - WINDOW_MIN * 60_000L && good(from - step, lat, lon)) from -= step;
        while (to + step <= minMs + WINDOW_MIN * 60_000L && good(to + step, lat, lon)) to += step;
        if (minMs - from < NEED_MIN * 60_000L || to - minMs < NEED_MIN * 60_000L) return null;
        Dimming d = new Dimming();
        d.minMs = minMs;
        d.fromMs = from / step * step;
        d.toMs = (to + step - 1) / step * step;
        d.alt = alt;
        d.az = Astro.azimuth(e) / Astro.DEG;
        d.night = NightGuide.eveningOf(minMs, z != null ? z : TimeZone.getDefault());
        return d;
    }

    private static boolean good(long ms, double lat, double lon) {
        if (Tonight.sunAlt(ms, lat, lon) > SUN_DOWN) return false;
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(ms), lat, lon), ALGOL.dir[0], ALGOL.dir[1], ALGOL.dir[2], e);
        return Astro.altitude(e) / Astro.DEG >= WINDOW_ALT;
    }

    /** Where Algol is at the minimum, in words: "right overhead", "high in the north-east". */
    public static String where(Dimming d) {
        return d.alt >= 70 ? "right overhead" : "high in the " + Probes.compass(d.az);
    }

    static String line(Dimming d, TimeZone z, boolean tonight) {
        String from = Tonight.clock(d.fromMs, z), to = Tonight.clock(d.toMs, z);
        // "from 8:10 to 11:10 PM": the first one's AM or PM left off when they share it
        if (from.length() > 3 && to.length() > 3 && from.substring(from.length() - 2).equals(to.substring(to.length() - 2))) {
            from = from.substring(0, from.length() - 3);
        }
        String day = tonight ? "tonight" : "on " + dayWords(d.minMs, z);
        return "Algol, the Demon Star, dims " + day + ": faintest at " + Tonight.clock(d.minMs, z) + ", " + where(d)
                + ". Lay the phone down from " + from + " to " + to + ".";
    }

    /** "Friday night" for the night a time belongs to. */
    static String dayWords(long ms, TimeZone z) {
        String ev = NightGuide.eveningOf(ms, z);
        SimpleDateFormat f = new SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(NightGuide.calendar(ev, TimeZone.getTimeZone("UTC")).getTimeInMillis())) + " night";
    }

    /** Between the plan's two sessions: time for the first to be developed (minutes). */
    static final int PLAN_GAP_MIN = 15;

    /**
     * The night plan for an eclipse (3.11): deep-sky sessions over its window, at most {@link NightPlan#MAX_SESSION_SEC}
     * each, the first ending half an hour after the minimum so the bottom of the dip is in one session; each only if
     * clear. Starts no sooner than 5 minutes from now. Empty when too little of the window is left.
     */
    public static List<NightPlan.Item> plan(Dimming d, long nowMs) {
        List<NightPlan.Item> out = new ArrayList<NightPlan.Item>();
        if (d == null) return out;
        long step = 5 * 60_000L;
        long start = Math.max(d.fromMs, (nowMs + 5 * 60_000L + step - 1) / step * step);
        long end = d.toMs;
        if (end - start < 60 * 60_000L || start > d.minMs - 15 * 60_000L) return out;
        long max = NightPlan.MAX_SESSION_SEC * 1000L;
        long firstEnd = end - start <= max ? end : Math.min(start + max, Math.max(d.minMs + 30 * 60_000L, start + 60 * 60_000L));
        out.add(item(start, firstEnd, Math.min(firstEnd - 20 * 60_000L, d.minMs - 30 * 60_000L)));
        long s2 = firstEnd + PLAN_GAP_MIN * 60_000L;
        if (end - s2 >= 20 * 60_000L) out.add(item(s2, Math.min(end, s2 + max), end - 10 * 60_000L));
        return out;
    }

    private static NightPlan.Item item(long from, long to, long giveUp) {
        NightPlan.Item it = new NightPlan.Item();
        it.trails = false;
        it.rule = NightPlan.Rule.CLOCK;
        it.clockMs = from;
        it.durationSec = (int) ((to - from) / 60_000L) * 60;
        it.endMs = from + it.durationSec * 1000L;
        it.onlyIfClear = true;
        it.giveUpMs = Math.max(from + 10 * 60_000L, giveUp);
        return it;
    }

    // ------------------------------------------------------------------------------------------------
    // measuring

    /** How a session's frames are read: the sensor, the lens, where the reference frame pointed, the place. */
    public static final class Setup {
        public int width, height;
        public int[] cfa = {0, 1, 1, 2};
        /** The raw level at which a photosite is full. */
        public float white = 1023;
        public CameraModel model;
        /** The reference frame's pointing: its camera bearings to J2000 directions (the plate solution's). */
        public double[] solutionR;
        public HotPixels hot;
        /** The lens's shading (null: flat). */
        public ShadingMap shading;
        public BrightStars catalog;
        /** The place, for the air's dimming (NaN: not known, not taken out). */
        public double latDeg = Double.NaN, lonDeg = Double.NaN;
        /** The aperture's radius and its sky ring (pixels). */
        public float aperture = 4.5f, ringIn = 7f, ringOut = 11f;
        /** The air's dimming in V (magnitudes per airmass) taken out: a typical clear night near sea level. */
        public double extinction = 0.2;
    }

    /** One frame to measure. */
    public static final class Shot {
        /** Its number in its store, and whether it's a short bright-star frame. */
        public int index;
        public boolean isShort;
        /** The middle of its exposure (Unix ms), and its length (s). */
        public long utcMs;
        public double exposure;
        public final float[] black = new float[4];
        /** Stored value times this is ADU. */
        public float invScale = 1f;
        /** The turn from the reference frame's bearings to this frame's (null: the reference frame's own). */
        public double[] R;
    }

    /** Reads a frame's raw values. */
    public interface Reader {
        void read(Shot s, short[] raw) throws IOException;
    }

    /** Neighbours further than this aren't comparison stars (degrees), nor brighter or fainter than these (V). */
    static final double COMP_RADIUS = 25, COMP_BRIGHT = -1.0, COMP_FAINT = 4.6;
    /** At most this many comparison stars, the nearest first. */
    static final int MAX_COMPS = 14;
    /** A frame this much dimmer than the clearest (magnitudes) is under cloud. */
    public static final double CLOUD_MAG = 0.4;

    /**
     * Stars in the catalogue that vary by more than a few hundredths: never comparison stars. {constellation, letter}
     * as the catalogue spells them.
     */
    static final String[][] VARIABLE = {
            {"Per", "beta"}, {"Per", "rho"}, {"Ori", "alpha"}, {"Ori", "delta"}, {"Cas", "gamma"}, {"Cas", "alpha"},
            {"Aur", "epsilon"}, {"Aur", "zeta"}, {"Gem", "eta"}, {"Gem", "zeta"}, {"Tau", "lambda"}, {"Her", "alpha"},
            {"Cet", "omicron"}, {"Peg", "beta"}, {"Lyr", "beta"}, {"Cep", "delta"}, {"Cep", "mu"}, {"Sco", "alpha"},
            {"Gru", "beta"}, {"Car", "eta"}, {"Ori", "lambda"}, {"Lib", "delta"}, {"Sge", "..."}, {"CrB", "R"}, {"Her", "g"},
    };

    static boolean variable(BrightStars c, int i) {
        String con = c.con[i], l = c.letter[i] == null ? "" : c.letter[i];
        for (String[] v : VARIABLE) {
            if (!v[0].equals(con)) continue;
            if (l.equals(v[1])) return true;
            if (l.startsWith(v[1]) && l.length() > v[1].length() && Character.isDigit(l.charAt(v[1].length()))) return true;
        }
        return false;
    }

    /** A star's comparison stars: steady catalogue stars with a colour, near it, the nearest first. */
    public static int[] comparisons(BrightStars c, Star s) {
        int[] near = c.within(s.dir, COMP_RADIUS * Astro.DEG, COMP_FAINT);
        List<int[]> keep = new ArrayList<int[]>();
        for (int i : near) {
            if (c.vmag[i] < COMP_BRIGHT || Float.isNaN(c.bv[i]) || variable(c, i)) continue;
            double sep = Astro.sep(s.dir, c.vec(i));
            if (sep < 0.2 * Astro.DEG) continue;
            keep.add(new int[]{i, (int) Math.round(sep / Astro.DEG * 1000)});
        }
        Collections.sort(keep, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(a[1], b[1]);
            }
        });
        int n = Math.min(MAX_COMPS, keep.size());
        int[] out = new int[n];
        for (int k = 0; k < n; k++) out[k] = keep.get(k)[0];
        return out;
    }

    /** One frame of a star's night. */
    public static final class Point {
        public long ms;
        /** Its brightness (V; NaN if not measured), that frame's zero point and its dimming against the clearest frames. */
        public double v = Double.NaN, err = Double.NaN, zp = Double.NaN, dimming = Double.NaN;
        /** How much the comparison stars disagreed (magnitudes), and how many there were. */
        public double scatter = Double.NaN;
        public int comps;
        public boolean used, isShort;
        /** Why it was left out ("" if it wasn't). */
        public String why = "";
    }

    /** One star through a session. */
    public static final class Watch {
        public Star star;
        public final List<Point> points = new ArrayList<Point>();
        /** The camera's colour term fitted on the comparison stars (magnitudes per unit of B-V), and how many there were. */
        public double colourTerm;
        public int comps;
        public String compNames = "";
        /** Frames used, and left out for cloud. */
        public int used, cloudy;
        /** Betelgeuse, T CrB: its brightness over the session (V) and how sure. */
        public double v = Double.NaN, err = Double.NaN;
        /** T CrB: erupting (brighter than {@link #NOVA_MAG}), and the faintest the frames would show there (V). */
        public boolean nova;
        public double limit = Double.NaN;
        /** Algol: the predicted minimum nearest the session (Unix ms), and the light curve's fit. */
        public long predictedMs;
        public LightCurve.Fit fit;
        /** What it says, in plain words. */
        public String line = "";

        /** Whether it was measured at all (in a frame that counts). */
        public boolean measured() {
            return used > 0;
        }

        public long[] times() {
            long[] t = new long[points.size()];
            for (int i = 0; i < t.length; i++) t[i] = points.get(i).ms;
            return t;
        }

        public double[] values() {
            double[] v = new double[points.size()];
            for (int i = 0; i < v.length; i++) v[i] = points.get(i).v;
            return v;
        }

        public boolean[] usedFlags() {
            boolean[] u = new boolean[points.size()];
            for (int i = 0; i < u.length; i++) u[i] = points.get(i).used;
            return u;
        }
    }

    /** A session's watched stars. */
    public static final class Session {
        public final List<Watch> watches = new ArrayList<Watch>();
        public int frames;
        public long startMs, endMs;

        public Watch get(Star s) {
            for (Watch w : watches) if (w.star == s) return w;
            return null;
        }
    }

    /** One star's measurement in a frame: flux per second (shading taken out), its noise, the centre, and saturation. */
    static final class Phot {
        double flux = Double.NaN, err = Double.NaN, x, y, bgSigma = Double.NaN;
        boolean saturated, ok;
    }

    /**
     * Measures the watched stars in a session's frames: each star in the frames where it's in the picture, with its
     * comparison stars. {@code progress} may be null.
     */
    public static Session measure(Setup s, List<Shot> shots, Reader reader, Progress progress) throws IOException {
        Session out = new Session();
        out.frames = shots.size();
        if (shots.isEmpty() || s.solutionR == null || s.model == null || s.catalog == null) return out;
        out.startMs = Long.MAX_VALUE;
        out.endMs = Long.MIN_VALUE;
        for (Shot sh : shots) {
            out.startMs = Math.min(out.startMs, sh.utcMs);
            out.endMs = Math.max(out.endMs, sh.utcMs);
        }
        int W = s.width, H = s.height;
        // each star and its comparison stars
        int nT = ALL.length;
        int[][] comps = new int[nT][];
        double[][][] mags = new double[nT][][], errs = new double[nT][][], air = new double[nT][][];
        double[][] tMag = new double[nT][], tErr = new double[nT][], tAir = new double[nT][];
        boolean[][] tSat = new boolean[nT][], inPic = new boolean[nT][];
        for (int k = 0; k < nT; k++) {
            comps[k] = comparisons(s.catalog, ALL[k]);
            int n = shots.size(), m = comps[k].length;
            mags[k] = new double[n][m];
            errs[k] = new double[n][m];
            air[k] = new double[n][m];
            tMag[k] = new double[n];
            tErr[k] = new double[n];
            tAir[k] = new double[n];
            tSat[k] = new boolean[n];
            inPic[k] = new boolean[n];
            for (double[] r : mags[k]) Arrays.fill(r, Double.NaN);
            Arrays.fill(tMag[k], Double.NaN);
        }
        // which stars each frame holds (from where the sky lay), so a frame with none of them isn't read
        double[] Rt = Rot.transpose(s.solutionR);
        short[] raw = null;
        for (int f = 0; f < shots.size(); f++) {
            if (progress != null) {
                if (progress.cancelled()) throw new CancelledException();
                progress.update("Measuring the variable stars", f / (float) shots.size());
            }
            Shot sh = shots.get(f);
            double[][] tp = new double[nT][];
            boolean any = false;
            for (int k = 0; k < nT; k++) {
                tp[k] = pixel(s, Rt, sh.R, ALL[k].dir);
                if (tp[k] != null && inside(tp[k], W, H, s.ringOut + 4)) {
                    inPic[k][f] = true;
                    any = true;
                }
            }
            if (!any) continue;
            if (raw == null) raw = new short[W * H];
            reader.read(sh, raw);
            double[] enu = Double.isNaN(s.latDeg) ? null : Astro.j2000ToEnu(Astro.jdUtc(sh.utcMs), s.latDeg * Astro.DEG, s.lonDeg * Astro.DEG);
            for (int k = 0; k < nT; k++) {
                if (!inPic[k][f]) continue;
                // T CrB is usually far too faint to centre on: it's measured where it should be
                boolean forced = ALL[k] == T_CRB;
                Phot p = phot(raw, s, sh, tp[k][0], tp[k][1], !forced);
                tSat[k][f] = p.saturated;
                tAir[k][f] = airmass(enu, ALL[k].dir);
                if (p.ok) {
                    tMag[k][f] = p.flux > 0 ? -2.5 * Math.log10(p.flux) : Double.POSITIVE_INFINITY;
                    tErr[k][f] = p.flux > 0 ? 1.0857 * p.err / p.flux : Double.NaN;
                    if (forced) tErr[k][f] = p.err; // T CrB: the noise in flux, for its limit
                }
                for (int j = 0; j < comps[k].length; j++) {
                    int ci = comps[k][j];
                    double[] cp = pixel(s, Rt, sh.R, s.catalog.vec(ci));
                    if (cp == null || !inside(cp, W, H, s.ringOut + 4)) continue;
                    Phot q = phot(raw, s, sh, cp[0], cp[1], true);
                    if (!q.ok || q.saturated || !(q.flux > 0) || q.err > 0.25 * q.flux) continue;
                    mags[k][f][j] = -2.5 * Math.log10(q.flux);
                    errs[k][f][j] = 1.0857 * q.err / q.flux;
                    air[k][f][j] = airmass(enu, s.catalog.vec(ci));
                }
                if (forced && p.ok) tMag[k][f] = p.flux; // kept as flux for T CrB, turned into V below
            }
        }
        for (int k = 0; k < nT; k++) {
            boolean anyIn = false;
            for (boolean b : inPic[k]) anyIn |= b;
            if (!anyIn) continue;
            Watch w = solve(s, ALL[k], shots, comps[k], mags[k], errs[k], air[k], tMag[k], tErr[k], tAir[k], tSat[k], inPic[k]);
            if (w != null) out.watches.add(w);
        }
        if (progress != null) progress.update("Measuring the variable stars", 1f);
        return out;
    }

    /** A star's place in a frame (pixels), or null when it's behind the camera. */
    static double[] pixel(Setup s, double[] Rt, double[] R, double[] dir) {
        double[] b = new double[3], q = new double[3], p = new double[2];
        Rot.apply(Rt, dir[0], dir[1], dir[2], b);
        if (R != null) Rot.apply(R, b[0], b[1], b[2], q);
        else System.arraycopy(b, 0, q, 0, 3);
        if (q[2] <= 0) return null;
        return s.model.project(q[0], q[1], q[2], p) ? p : null;
    }

    static boolean inside(double[] p, int W, int H, double margin) {
        return p[0] >= margin && p[1] >= margin && p[0] < W - margin && p[1] < H - margin;
    }

    /** Airmass at a star's height (Kasten and Young 1989); 1 when the place isn't known, NaN below the horizon. */
    static double airmass(double[] enu, double[] dir) {
        if (enu == null) return 1;
        double[] e = new double[3];
        Rot.apply(enu, dir[0], dir[1], dir[2], e);
        double alt = Astro.altitude(e) / Astro.DEG;
        if (alt <= 0) return Double.NaN;
        return 1 / (Math.sin(alt * Astro.DEG) + 0.50572 * Math.pow(alt + 6.07995, -1.6364));
    }

    /**
     * Aperture photometry on the green photosites (the camera's colour nearest the eye's V): the sky from the median of
     * a ring round the star (per green plane), the light inside the aperture less it. With {@code centre}, the star is
     * first found within a few pixels of where it should be (the brightest green photosite there, then the light's
     * middle). Flux per second, shading taken out.
     */
    static Phot phot(short[] raw, Setup s, Shot sh, double px, double py, boolean centre) {
        Phot out = new Phot();
        int W = s.width, H = s.height;
        float rIn = s.ringIn, rOut = s.ringOut, rAp = s.aperture;
        int ro = (int) Math.ceil(rOut) + 4;
        if (px - ro < 0 || py - ro < 0 || px + ro >= W || py + ro >= H) return out;
        float sat = s.white - Math.max(3f, 0.01f * s.white);
        // the sky: each green plane's median in the ring, and its spread
        float[][] ring = new float[4][(2 * ro + 1) * (2 * ro + 1) / 2 + 8];
        int[] nr = new int[4];
        int x0 = (int) Math.floor(px - rOut), x1 = (int) Math.ceil(px + rOut), y0 = (int) Math.floor(py - rOut), y1 = (int) Math.ceil(py + rOut);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int p = ((y & 1) << 1) | (x & 1);
                if (s.cfa[p] != 1) continue;
                double dx = x + 0.5 - px, dy = y + 0.5 - py, r2 = dx * dx + dy * dy;
                if (r2 < rIn * rIn || r2 > rOut * rOut) continue;
                if (s.hot != null && s.hot.isBad(x, y)) continue;
                ring[p][nr[p]++] = (raw[y * W + x] & 0xFFFF) * sh.invScale - sh.black[p];
            }
        }
        float[] bg = new float[4];
        double var = 0;
        int planes = 0;
        for (int p = 0; p < 4; p++) {
            if (s.cfa[p] != 1) continue;
            if (nr[p] < 6) return out;
            float[] a = Arrays.copyOf(ring[p], nr[p]);
            Arrays.sort(a);
            bg[p] = median(a);
            for (int i = 0; i < a.length; i++) a[i] = Math.abs(a[i] - bg[p]);
            Arrays.sort(a);
            double sd = 1.4826 * median(a);
            var += sd * sd;
            planes++;
        }
        double skySd = Math.sqrt(var / Math.max(1, planes));
        out.bgSigma = skySd;
        double cx = px, cy = py;
        if (centre) {
            // the brightest green photosite within 3.5 px, then the light's middle round it
            double best = -1e9;
            int bx = -1, by = -1;
            for (int y = (int) Math.floor(py - 3.5); y <= (int) Math.ceil(py + 3.5); y++) {
                for (int x = (int) Math.floor(px - 3.5); x <= (int) Math.ceil(px + 3.5); x++) {
                    int p = ((y & 1) << 1) | (x & 1);
                    if (s.cfa[p] != 1 || (s.hot != null && s.hot.isBad(x, y))) continue;
                    double dx = x + 0.5 - px, dy = y + 0.5 - py;
                    if (dx * dx + dy * dy > 3.5 * 3.5) continue;
                    double v = (raw[y * W + x] & 0xFFFF) * sh.invScale - sh.black[p] - bg[p];
                    if (v > best) {
                        best = v;
                        bx = x;
                        by = y;
                    }
                }
            }
            if (bx >= 0 && best > 5 * skySd) {
                double sw = 0, sx = 0, sy = 0;
                for (int y = by - 3; y <= by + 3; y++) {
                    for (int x = bx - 3; x <= bx + 3; x++) {
                        int p = ((y & 1) << 1) | (x & 1);
                        if (s.cfa[p] != 1 || (s.hot != null && s.hot.isBad(x, y))) continue;
                        double dx = x - bx, dy = y - by;
                        if (dx * dx + dy * dy > 2.6 * 2.6) continue;
                        double v = (raw[y * W + x] & 0xFFFF) * sh.invScale - sh.black[p] - bg[p];
                        if (v <= 0) continue;
                        sw += v;
                        sx += v * (x + 0.5);
                        sy += v * (y + 0.5);
                    }
                }
                if (sw > 0) {
                    double nx = sx / sw, ny = sy / sw;
                    if (Math.hypot(nx - px, ny - py) <= 4) {
                        cx = nx;
                        cy = ny;
                    }
                }
            }
        }
        double sum = 0;
        int n = 0;
        boolean saturated = false;
        for (int y = (int) Math.floor(cy - rAp); y <= (int) Math.ceil(cy + rAp); y++) {
            for (int x = (int) Math.floor(cx - rAp); x <= (int) Math.ceil(cx + rAp); x++) {
                int p = ((y & 1) << 1) | (x & 1);
                if (s.cfa[p] != 1) continue;
                double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
                if (dx * dx + dy * dy > rAp * rAp) continue;
                if (s.hot != null && s.hot.isBad(x, y)) continue;
                float rawV = (raw[y * W + x] & 0xFFFF) * sh.invScale;
                if (rawV >= sat) saturated = true;
                sum += rawV - sh.black[p] - bg[p];
                n++;
            }
        }
        if (n == 0) return out;
        // the green photosites hold half the light that falls on them: the count is doubled to stand for the whole
        double gain = 1;
        if (s.shading != null) {
            double g = 0;
            int ng = 0;
            for (int p = 0; p < 4; p++) {
                if (s.cfa[p] != 1) continue;
                g += s.shading.gain(p, cx, cy);
                ng++;
            }
            gain = ng > 0 ? g / ng : 1;
        }
        double e = sh.exposure > 0 ? sh.exposure : 1;
        out.flux = 2 * sum * gain / e;
        out.err = 2 * Math.sqrt(n * skySd * skySd + Math.max(0, sum)) * gain / e;
        out.x = cx;
        out.y = cy;
        out.saturated = saturated;
        out.ok = true;
        return out;
    }

    private static float median(float[] sorted) {
        int n = sorted.length;
        return (n & 1) == 1 ? sorted[n / 2] : 0.5f * (sorted[n / 2 - 1] + sorted[n / 2]);
    }

    /**
     * The ensemble: each frame's zero point from the comparison stars (each against its catalogue V, its colour and its
     * airmass), the colour term fitted on them, and each one's small catalogue error measured against the rest (so a
     * star leaving the picture doesn't shift the zero point); then the star's brightness in each frame, and the frames
     * under cloud (much dimmer than the clearest, or the comparison stars disagreeing) left out.
     */
    static Watch solve(Setup s, Star star, List<Shot> shots, int[] comps, double[][] mags, double[][] errs, double[][] air,
                       double[] tMag, double[] tErr, double[] tAir, boolean[] tSat, boolean[] inPic) {
        int n = shots.size(), m = comps.length;
        BrightStars c = s.catalog;
        Watch w = new Watch();
        w.star = star;
        double kx = Double.isNaN(s.latDeg) ? 0 : s.extinction;
        double[] V = new double[m], BV = new double[m];
        for (int j = 0; j < m; j++) {
            V[j] = c.vmag[comps[j]];
            BV[j] = c.bv[comps[j]];
        }
        double colour = 0;
        double[] delta = new double[m], sig = new double[m], zp = new double[n], scat = new double[n];
        int[] nc = new int[n];
        Arrays.fill(sig, 0.05);
        Arrays.fill(zp, Double.NaN);
        double bvMin = 9, bvMax = -9;
        for (int j = 0; j < m; j++) {
            bvMin = Math.min(bvMin, BV[j]);
            bvMax = Math.max(bvMax, BV[j]);
        }
        boolean fitColour = bvMax - bvMin >= 0.5;
        boolean[][] out = new boolean[n][m];
        for (int it = 0; it < 6; it++) {
            // each frame's zero point: the weighted mean over its comparison stars, the far-off ones left out
            for (int f = 0; f < n; f++) {
                zp[f] = Double.NaN;
                nc[f] = 0;
                double sw = 0, sz = 0;
                for (int j = 0; j < m; j++) {
                    out[f][j] = false;
                    if (Double.isNaN(mags[f][j]) || Double.isNaN(air[f][j])) continue;
                    double z = V[j] + colour * BV[j] + kx * air[f][j] + delta[j] - mags[f][j];
                    double wt = 1 / (sig[j] * sig[j] + errs[f][j] * errs[f][j] + 1e-4);
                    sw += wt;
                    sz += wt * z;
                }
                if (sw == 0) continue;
                double z0 = sz / sw;
                // once round: the comparison stars far from the rest are left out of this frame
                double ss = 0;
                int cnt = 0;
                for (int j = 0; j < m; j++) {
                    if (Double.isNaN(mags[f][j]) || Double.isNaN(air[f][j])) continue;
                    double r = V[j] + colour * BV[j] + kx * air[f][j] + delta[j] - mags[f][j] - z0;
                    ss += r * r;
                    cnt++;
                }
                double rms = Math.sqrt(ss / Math.max(1, cnt));
                sw = 0;
                sz = 0;
                double s2 = 0;
                for (int j = 0; j < m; j++) {
                    if (Double.isNaN(mags[f][j]) || Double.isNaN(air[f][j])) continue;
                    double z = V[j] + colour * BV[j] + kx * air[f][j] + delta[j] - mags[f][j];
                    double lim = Math.max(3 * sig[j], 2.5 * Math.max(rms, 0.02));
                    if (it > 0 && Math.abs(z - z0) > lim) {
                        out[f][j] = true;
                        continue;
                    }
                    double wt = 1 / (sig[j] * sig[j] + errs[f][j] * errs[f][j] + 1e-4);
                    sw += wt;
                    sz += wt * z;
                    s2 += wt * (z - z0) * (z - z0);
                    nc[f]++;
                }
                if (sw == 0 || nc[f] < 2) continue;
                zp[f] = sz / sw;
                scat[f] = Math.sqrt(s2 / sw);
            }
            // each comparison star's median offset from the frames' zero points: its colour, and its catalogue error
            double[] g = new double[m];
            int[] ng = new int[m];
            double[] tmp = new double[n];
            for (int j = 0; j < m; j++) {
                int k = 0;
                for (int f = 0; f < n; f++) {
                    if (Double.isNaN(zp[f]) || Double.isNaN(mags[f][j]) || Double.isNaN(air[f][j]) || out[f][j]) continue;
                    tmp[k++] = V[j] + kx * air[f][j] - mags[f][j] - zp[f];
                }
                ng[j] = k;
                if (k == 0) {
                    g[j] = Double.NaN;
                    continue;
                }
                double[] a = Arrays.copyOf(tmp, k);
                Arrays.sort(a);
                g[j] = a[k / 2];
                // its own scatter frame to frame
                for (int i = 0; i < k; i++) a[i] = Math.abs(a[i] - g[j]);
                Arrays.sort(a);
                sig[j] = Math.max(0.01, 1.4826 * a[k / 2]);
            }
            // g = a0 - colour BV - delta: the line through them gives the colour term, what's left each one's error
            double sw = 0, sx = 0, sy = 0, sxx = 0, sxy = 0;
            for (int j = 0; j < m; j++) {
                if (Double.isNaN(g[j]) || ng[j] < 2) continue;
                double wt = 1 / (sig[j] * sig[j] + 0.03 * 0.03);
                sw += wt;
                sx += wt * BV[j];
                sy += wt * g[j];
                sxx += wt * BV[j] * BV[j];
                sxy += wt * BV[j] * g[j];
            }
            if (sw == 0) break;
            double slope = 0, a0 = sy / sw;
            double den = sw * sxx - sx * sx;
            if (fitColour && den > 1e-9) {
                slope = (sw * sxy - sx * sy) / den;
                a0 = (sy - slope * sx) / sw;
            }
            colour = Math.max(-0.5, Math.min(0.5, -slope));
            for (int j = 0; j < m; j++) {
                if (Double.isNaN(g[j]) || ng[j] < 2) {
                    delta[j] = 0;
                    continue;
                }
                // what the line doesn't explain, kept within the catalogue's few hundredths
                delta[j] = Math.max(-0.15, Math.min(0.15, -(g[j] - (a0 - colour * BV[j]))));
            }
        }
        w.colourTerm = colour;
        // the comparison stars used, by name
        StringBuilder names = new StringBuilder();
        int usedComps = 0;
        for (int j = 0; j < m; j++) {
            boolean any = false;
            for (int f = 0; f < n && !any; f++) any = !Double.isNaN(mags[f][j]) && !out[f][j];
            if (!any) continue;
            usedComps++;
            String l = c.label(comps[j]);
            if (usedComps <= 6 && !l.isEmpty()) names.append(names.length() == 0 ? "" : ", ").append(l);
        }
        w.comps = usedComps;
        w.compNames = names.toString();
        // the clearest frames' zero point (by kind of frame: the short and the long ones' needn't quite agree)
        double clearShort = clearest(zp, shots, true), clearLong = clearest(zp, shots, false);
        double[] sc = new double[n];
        int ns = 0;
        for (int f = 0; f < n; f++) if (!Double.isNaN(zp[f]) && nc[f] >= 3) sc[ns++] = scat[f];
        double typical = 0.03;
        if (ns > 0) {
            double[] a = Arrays.copyOf(sc, ns);
            Arrays.sort(a);
            typical = Math.max(0.015, a[ns / 2]);
        }
        boolean nova = star == T_CRB;
        for (int f = 0; f < n; f++) {
            if (!inPic[f]) continue;
            Shot sh = shots.get(f);
            Point p = new Point();
            p.ms = sh.utcMs;
            p.isShort = sh.isShort;
            p.zp = zp[f];
            p.comps = nc[f];
            p.scatter = scat[f];
            double clear = sh.isShort ? clearShort : clearLong;
            p.dimming = Double.isNaN(zp[f]) || Double.isNaN(clear) ? Double.NaN : clear - zp[f];
            if (Double.isNaN(zp[f]) || nc[f] < 3) {
                p.why = "too few comparison stars";
            } else if (p.dimming > CLOUD_MAG) {
                p.why = String.format(Locale.US, "cloud (the stars %.1f magnitudes dimmer)", p.dimming);
                w.cloudy++;
            } else if (scat[f] > Math.max(0.06, 3 * typical)) {
                p.why = String.format(Locale.US, "patchy cloud (the comparison stars disagree by %.2f)", scat[f]);
                w.cloudy++;
            } else if (tSat[f] && !nova) {
                p.why = "too bright in this frame (burnt white)";
            } else if (nova) {
                // T CrB: its light where it should be, as a magnitude if it's there at all
                double flux = tMag[f], ferr = tErr[f];
                if (Double.isNaN(flux) && !tSat[f]) {
                    p.why = "not measured";
                } else {
                    double air1 = Double.isNaN(tAir[f]) ? 1 : tAir[f];
                    double base = zp[f] - colour * star.bv - kx * air1;
                    p.err = Double.isNaN(ferr) || ferr <= 0 ? Double.NaN : base - 2.5 * Math.log10(5 * ferr);
                    if (tSat[f]) p.v = base - 2.5 * Math.log10(Math.max(1, flux));
                    else p.v = flux > 3 * ferr ? base - 2.5 * Math.log10(flux) : Double.NaN;
                    p.used = true;
                }
            } else if (Double.isNaN(tMag[f]) || Double.isInfinite(tMag[f])) {
                p.why = "not measured";
            } else {
                double air1 = Double.isNaN(tAir[f]) ? 1 : tAir[f];
                p.v = tMag[f] - colour * star.bv - kx * air1 + zp[f];
                p.err = Math.sqrt(tErr[f] * tErr[f] + typical * typical / Math.max(1, nc[f]));
                p.used = true;
            }
            if (p.used) w.used++;
            w.points.add(p);
        }
        Collections.sort(w.points, new Comparator<Point>() {
            @Override
            public int compare(Point a, Point b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        if (star == ALGOL) algol(w, shots);
        else if (star == BETELGEUSE) betelgeuse(w);
        else tcrb(w);
        return w;
    }

    /** The clearest frames' zero point among the short (or long) ones: the 85th percentile; NaN if none. */
    static double clearest(double[] zp, List<Shot> shots, boolean isShort) {
        double[] a = new double[zp.length];
        int k = 0;
        for (int f = 0; f < zp.length; f++) if (!Double.isNaN(zp[f]) && shots.get(f).isShort == isShort) a[k++] = zp[f];
        if (k == 0) return Double.NaN;
        a = Arrays.copyOf(a, k);
        Arrays.sort(a);
        return a[Math.min(k - 1, (int) Math.floor(0.85 * (k - 1) + 0.5))];
    }

    /** Algol's night: the predicted minimum nearest the session's middle, and the light curve's fit. */
    static void algol(Watch w, List<Shot> shots) {
        if (w.points.isEmpty()) return;
        long mid = (w.points.get(0).ms + w.points.get(w.points.size() - 1).ms) / 2;
        w.predictedMs = minimumNear(mid);
        // an eclipse more than half a day away: this night shows only Algol's usual light
        if (Math.abs(w.predictedMs - mid) > 12 * 3600_000L) w.predictedMs = 0;
        w.fit = LightCurve.minimum(w.times(), w.values(), w.usedFlags(), w.predictedMs > 0 ? w.predictedMs : mid);
        w.v = median(w);
        w.line = algolWords(w, TimeZone.getDefault());
    }

    static void betelgeuse(Watch w) {
        double[] me = meanErr(w);
        w.v = me[0];
        w.err = me[1];
        w.line = betelgeuseWords(w);
    }

    /** T CrB: erupting if most of the frames show it brighter than {@link #NOVA_MAG}; else the faintest they'd show. */
    static void tcrb(Watch w) {
        int k = 0, bright = 0;
        double[] lim = new double[w.points.size()], vs = new double[w.points.size()];
        int nv = 0;
        for (Point p : w.points) {
            if (!p.used) continue;
            k++;
            if (!Double.isNaN(p.err)) lim[nv] = p.err;
            if (!Double.isNaN(p.v)) vs[nv] = p.v;
            if (!Double.isNaN(p.v) && p.v < NOVA_MAG) bright++;
            nv++;
        }
        w.used = k;
        if (k == 0) {
            w.line = "";
            return;
        }
        double[] l = new double[nv];
        int nl = 0;
        for (Point p : w.points) if (p.used && !Double.isNaN(p.err)) l[nl++] = p.err;
        if (nl > 0) {
            l = Arrays.copyOf(l, nl);
            Arrays.sort(l);
            w.limit = l[nl / 2];
        }
        // a satellite or a cosmic ray lights one frame: an eruption shows in most of them (and in two at least)
        w.nova = bright >= 2 && bright * 2 > k;
        if (w.nova) {
            double[] b = new double[bright];
            int i = 0;
            for (Point p : w.points) if (p.used && !Double.isNaN(p.v) && p.v < NOVA_MAG) b[i++] = p.v;
            Arrays.sort(b);
            w.v = b[bright / 2];
        } else {
            int seen = 0;
            for (Point p : w.points) if (p.used && !Double.isNaN(p.v)) seen++;
            if (seen * 2 > k) {
                double[] mm = meanErr(w);
                w.v = mm[0];
                w.err = mm[1];
            }
        }
        w.line = tcrbWords(w);
    }

    private static double median(Watch w) {
        double[] a = new double[w.points.size()];
        int k = 0;
        for (Point p : w.points) if (p.used && !Double.isNaN(p.v)) a[k++] = p.v;
        if (k == 0) return Double.NaN;
        a = Arrays.copyOf(a, k);
        Arrays.sort(a);
        return a[k / 2];
    }

    /** The frames' median brightness, and how sure it is (their spread, plus the catalogue's few hundredths). */
    static double[] meanErr(Watch w) {
        double[] a = new double[w.points.size()];
        int k = 0;
        for (Point p : w.points) if (p.used && !Double.isNaN(p.v)) a[k++] = p.v;
        if (k == 0) return new double[]{Double.NaN, Double.NaN};
        a = Arrays.copyOf(a, k);
        Arrays.sort(a);
        double med = (k & 1) == 1 ? a[k / 2] : 0.5 * (a[k / 2 - 1] + a[k / 2]);
        double[] d = new double[k];
        for (int i = 0; i < k; i++) d[i] = Math.abs(a[i] - med);
        Arrays.sort(d);
        double sd = 1.4826 * d[k / 2];
        double err = k >= 3 ? 1.2533 * sd / Math.sqrt(k) : 0.1;
        return new double[]{med, Math.sqrt(err * err + 0.03 * 0.03)};
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "3 minutes late", "right on time", "1 hour 20 minutes early". */
    public static String offsetWords(long measuredMs, long predictedMs) {
        long d = Math.round((measuredMs - predictedMs) / 60_000.0);
        if (Math.abs(d) <= 1) return "right on time";
        long a = Math.abs(d), h = a / 60, mi = a % 60;
        String t = h > 0 ? h + (h == 1 ? " hour" : " hours") + (mi > 0 ? " " + mi + (mi == 1 ? " minute" : " minutes") : "")
                : mi + " minutes";
        return t + (d > 0 ? " late" : " early");
    }

    static String algolWords(Watch w, TimeZone z) {
        LightCurve.Fit f = w.fit;
        if (f != null && f.ok) {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "Algol was faintest at %s, magnitude %.1f (it's %.1f the rest of the time)", Tonight.clock(f.minMs, z),
                    f.vMin, ALGOL.v));
            if (w.predictedMs > 0) {
                sb.append(": ").append(offsetWords(f.minMs, w.predictedMs)).append(" against the prediction (").append(Tonight.clock(w.predictedMs, z)).append(").");
                long d = Math.abs(f.minMs - w.predictedMs);
                if (d > 2 * 60_000L && d <= 15 * 60_000L) {
                    sb.append(" Algol has a third star, and as the eclipsing pair swings round it their light has a little further or less "
                            + "far to come, so the eclipses come a few minutes early or late.");
                } else if (d > 15 * 60_000L) {
                    sb.append(" The predicted times come from sums made years ago, and Algol's orbit has slowly changed since: "
                            + "your measurement shows by how much.");
                }
            } else {
                sb.append('.');
            }
            return sb.toString();
        }
        if (w.used == 0) return "Algol was in the picture, but it couldn't be measured" + (f != null && !f.why.isEmpty() ? ": " + f.why : "") + ".";
        if (w.predictedMs == 0) return String.format(Locale.US, "Algol tonight: magnitude %.1f, its usual brightness: no eclipse this night.", w.v);
        return String.format(Locale.US, "Algol was measured in %d frames (around magnitude %.1f), but its faintest moment couldn't be found: %s.",
                w.used, w.v, f != null ? f.why : "too few frames");
    }

    static String betelgeuseWords(Watch w) {
        if (Double.isNaN(w.v)) return "";
        String vs = Math.abs(w.v - BETELGEUSE.v) < 0.15 ? "about its usual brightness"
                : w.v < BETELGEUSE.v ? "brighter than usual" : "fainter than usual";
        return String.format(Locale.US, "Betelgeuse tonight: magnitude %.1f (give or take %.1f), %s. In February 2020 it faded to 1.6, "
                + "the Great Dimming, when it puffed out a cloud of dust.", w.v, Math.max(0.05, w.err), vs);
    }

    static String tcrbWords(Watch w) {
        if (w.nova) {
            return String.format(Locale.US, "NOVA! The Blaze Star is shining at magnitude %.1f, where it's usually far too faint to see. "
                    + "It erupts only about every 80 years: go outside and look between Arcturus and Vega!", w.v);
        }
        String lim = !Double.isNaN(w.v) ? String.format(Locale.US, "about magnitude %.1f, as it has been since 1946", w.v)
                : !Double.isNaN(w.limit) ? String.format(Locale.US, "fainter than magnitude %.1f, too faint to see", Math.min(w.limit, 12)) : "too faint to see";
        return "The Blaze Star: quiet tonight (" + lim + "). It's due to flare up to about magnitude 2, as bright as the North Star, "
                + "as it did in 1866 and 1946.";
    }

    // ------------------------------------------------------------------------------------------------
    // the session's file

    public static String toJson(Session s) {
        Json j = new Json().obj();
        j.put("version", 1).put("frames", s.frames).put("startMs", s.startMs).put("endMs", s.endMs);
        j.arr("stars");
        for (Watch w : s.watches) {
            j.obj().put("star", w.star.id).put("colourTerm", w.colourTerm, 4).put("comps", w.comps).put("compNames", w.compNames)
                    .put("used", w.used).put("cloudy", w.cloudy).put("v", w.v, 5).put("err", w.err, 4).put("nova", w.nova)
                    .put("limit", w.limit, 5).put("predictedMs", w.predictedMs).put("line", w.line);
            if (w.fit != null) {
                j.obj("fit").put("ok", w.fit.ok).put("why", w.fit.why).put("minMs", w.fit.minMs).put("sigmaMin", w.fit.sigmaMin, 4)
                        .put("vMin", w.fit.vMin, 5).put("vMinErr", w.fit.vMinErr, 4).put("points", w.fit.points).end();
            }
            j.arr("points");
            for (Point p : w.points) {
                j.obj().put("ms", p.ms).put("v", p.v, 5).put("err", p.err, 4).put("zp", p.zp, 6).put("dimming", p.dimming, 4)
                        .put("scatter", p.scatter, 4).put("comps", p.comps).put("used", p.used).put("short", p.isShort).put("why", p.why).end();
            }
            j.end();
            j.end();
        }
        j.end();
        return j.end().toString();
    }

    public static Session fromJson(String json) {
        JsonTree.Obj o = JsonTree.object(json);
        Session s = new Session();
        s.frames = o.integer("frames", 0);
        s.startMs = o.lng("startMs", 0);
        s.endMs = o.lng("endMs", 0);
        for (JsonTree.Obj x : o.objs("stars")) {
            Star st = byId(x.str("star", ""));
            if (st == null) continue;
            Watch w = new Watch();
            w.star = st;
            w.colourTerm = x.num("colourTerm", 0);
            w.comps = x.integer("comps", 0);
            w.compNames = x.str("compNames", "");
            w.used = x.integer("used", 0);
            w.cloudy = x.integer("cloudy", 0);
            w.v = x.num("v", Double.NaN);
            w.err = x.num("err", Double.NaN);
            w.nova = x.bool("nova", false);
            w.limit = x.num("limit", Double.NaN);
            w.predictedMs = x.lng("predictedMs", 0);
            w.line = x.str("line", "");
            JsonTree.Obj fo = x.obj("fit");
            if (fo != null) {
                LightCurve.Fit f = new LightCurve.Fit();
                f.ok = fo.bool("ok", false);
                f.why = fo.str("why", "");
                f.minMs = fo.lng("minMs", 0);
                f.sigmaMin = fo.num("sigmaMin", Double.NaN);
                f.vMin = fo.num("vMin", Double.NaN);
                f.vMinErr = fo.num("vMinErr", Double.NaN);
                f.points = fo.integer("points", 0);
                w.fit = f;
            }
            for (JsonTree.Obj po : x.objs("points")) {
                Point p = new Point();
                p.ms = po.lng("ms", 0);
                p.v = po.num("v", Double.NaN);
                p.err = po.num("err", Double.NaN);
                p.zp = po.num("zp", Double.NaN);
                p.dimming = po.num("dimming", Double.NaN);
                p.scatter = po.num("scatter", Double.NaN);
                p.comps = po.integer("comps", 0);
                p.used = po.bool("used", false);
                p.isShort = po.bool("short", false);
                p.why = po.str("why", "");
                w.points.add(p);
            }
            s.watches.add(w);
        }
        return s;
    }

    public static Star byId(String id) {
        for (Star s : ALL) if (s.id.equals(id)) return s;
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // the winter diary

    /** One night of a star (Betelgeuse, T CrB) in the diary. */
    public static final class DiaryEntry {
        public String star = "", night = "", session = "";
        public long ms;
        public double v = Double.NaN, err = Double.NaN, limit = Double.NaN;
        public boolean nova;
        public int frames;
    }

    /** The diary's entries from its JSON ("" or unreadable: none). */
    public static List<DiaryEntry> diary(String json) {
        List<DiaryEntry> out = new ArrayList<DiaryEntry>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JsonTree.Obj o = JsonTree.object(json);
            for (JsonTree.Obj x : o.objs("entries")) {
                DiaryEntry e = new DiaryEntry();
                e.star = x.str("star", "");
                e.night = x.str("night", "");
                e.session = x.str("session", "");
                e.ms = x.lng("ms", 0);
                e.v = x.num("v", Double.NaN);
                e.err = x.num("err", Double.NaN);
                e.limit = x.num("limit", Double.NaN);
                e.nova = x.bool("nova", false);
                e.frames = x.integer("frames", 0);
                out.add(e);
            }
        } catch (RuntimeException ignored) {
            // a damaged diary starts again
        }
        return out;
    }

    /** The diary with a session's Betelgeuse and T CrB added (in place of what that session gave before), as JSON. */
    public static String addToDiary(List<DiaryEntry> entries, Session s, String session, TimeZone z) {
        List<DiaryEntry> keep = new ArrayList<DiaryEntry>();
        for (DiaryEntry e : entries) if (!e.session.equals(session)) keep.add(e);
        for (Watch w : s.watches) {
            if (w.star == ALGOL || !w.measured()) continue;
            if (w.star == BETELGEUSE && Double.isNaN(w.v)) continue;
            DiaryEntry e = new DiaryEntry();
            e.star = w.star.id;
            e.session = session;
            long mid = 0;
            int k = 0;
            for (Point p : w.points) {
                if (!p.used) continue;
                mid += (p.ms - w.points.get(0).ms);
                k++;
            }
            e.ms = w.points.get(0).ms + (k > 0 ? mid / k : 0);
            e.night = NightGuide.eveningOf(e.ms, z);
            e.v = w.v;
            e.err = w.err;
            e.limit = w.limit;
            e.nova = w.nova;
            e.frames = w.used;
            keep.add(e);
        }
        Collections.sort(keep, new Comparator<DiaryEntry>() {
            @Override
            public int compare(DiaryEntry a, DiaryEntry b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        Json j = new Json().obj().put("version", 1).arr("entries");
        for (DiaryEntry e : keep) {
            j.obj().put("star", e.star).put("night", e.night).put("session", e.session).put("ms", e.ms).put("v", e.v, 5)
                    .put("err", e.err, 4).put("limit", e.limit, 5).put("nova", e.nova).put("frames", e.frames).end();
        }
        return j.end().end().toString();
    }

    /** One star's diary entries (several a night become the night's median). */
    public static List<DiaryEntry> nights(List<DiaryEntry> all, Star s) {
        List<DiaryEntry> out = new ArrayList<DiaryEntry>();
        for (DiaryEntry e : all) {
            if (!e.star.equals(s.id) || Double.isNaN(e.v)) continue;
            DiaryEntry same = null;
            for (DiaryEntry o : out) if (o.night.equals(e.night)) same = o;
            if (same == null) {
                DiaryEntry c = new DiaryEntry();
                c.star = e.star;
                c.night = e.night;
                c.ms = e.ms;
                c.v = e.v;
                c.err = e.err;
                c.frames = e.frames;
                out.add(c);
            } else {
                // two sessions on one night: weighted by their frames
                double wa = Math.max(1, same.frames), wb = Math.max(1, e.frames);
                same.v = (same.v * wa + e.v * wb) / (wa + wb);
                same.err = Math.min(same.err, e.err);
                same.frames += e.frames;
            }
        }
        return out;
    }

    /** The diary as a table for a spreadsheet. */
    public static String diaryCsv(List<DiaryEntry> all, TimeZone z) {
        StringBuilder sb = new StringBuilder("star,night,utc,v,err,faintest_seen,nova,frames\n");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (DiaryEntry e : all) {
            sb.append(e.star).append(',').append(e.night).append(',').append(f.format(new Date(e.ms))).append(',')
                    .append(Double.isNaN(e.v) ? "" : String.format(Locale.US, "%.2f", e.v)).append(',')
                    .append(Double.isNaN(e.err) ? "" : String.format(Locale.US, "%.2f", e.err)).append(',')
                    .append(Double.isNaN(e.limit) ? "" : String.format(Locale.US, "%.1f", e.limit)).append(',')
                    .append(e.nova ? "yes" : "no").append(',').append(e.frames).append('\n');
        }
        return sb.toString();
    }
}
