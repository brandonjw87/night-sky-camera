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
 * Here: when Algol's eclipses come (the Rare Sky foils' sums, {@link Foils#nextAlgolMinimum}), which one is well placed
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

    /*
     * Algol's primary minima come from the Rare Sky foils' elements (Foils.ALGOL_T0, a minimum measured on 18 December
     * 2025, and Foils.ALGOL_P, the period Sky & Telescope's predictions use) and their light-time sum (Foils.helio), so
     * the Demon Star and the "Algol at its faintest" foil never disagree. Older elements drift: the GCVS's 1980s ones
     * (HJD 2445641.5135 + 2.8673043 E) now run more than four hours early, because Algol's period has lengthened since
     * the 1990s (Jetsu 2021, ApJ 920, 137); and the third star, Algol C, swings the times by about 7 minutes either way
     * every 1.86 years, so a measured minimum a few minutes off the prediction is real.
     */

    /**
     * Algol's two stars (Baron et al. 2012, ApJ 752, 20; Richards 1993): the bright blue-white B8 star's radius, the
     * dim orange K0 subgiant's, their distance apart (solar radii), and the orbit's tilt from edge-on. The orange star
     * gives about 5% of the pair's light in V: from the eclipse's depth with these sizes.
     */
    public static final double ALGOL_RA_RSUN = 2.73, ALGOL_RB_RSUN = 3.48, ALGOL_A_RSUN = 14.1, ALGOL_TILT_DEG = 8.6;
    static final double ALGOL_LIGHT_A = 0.949;

    /** Algol's period (days): the foils'. */
    public static final double ALGOL_PERIOD_D = Foils.ALGOL_P;

    static long msOfJd(double jd) {
        return Math.round((jd - 2440587.5) * 86_400_000.0);
    }

    /**
     * Algol's primary minimum nearest a time (Unix ms), seen from the Earth, by given elements (a heliocentric Julian
     * date of one, the period in days): the light's time across the Earth's orbit taken off as the foils do.
     */
    public static long minimumNear(long ms, double epochHjd, double period) {
        double jd = Astro.jdUtc(ms);
        double e = Math.rint((jd + Foils.helio(jd) - epochHjd) / period);
        double hjd = epochHjd + e * period, t = hjd;
        for (int i = 0; i < 3; i++) t = hjd - Foils.helio(t);
        return msOfJd(t);
    }

    /** Algol's primary minimum nearest a time (Unix ms), by the foils' elements. */
    public static long minimumNear(long ms) {
        return minimumNear(ms, Foils.ALGOL_T0, Foils.ALGOL_P);
    }

    /** Algol's primary minima between two times (Unix ms), in order. */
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

    /** Short frames a session may take while Algol's eclipse is on (each is a whole raw frame on the disk until it's developed). */
    public static final int ECLIPSE_BRACKETS = 60;

    /**
     * The most short frames a session starting now should take: {@code usual}, or {@link #ECLIPSE_BRACKETS} when it
     * falls in the 3 hours round one of Algol's eclipses with Algol up, so the light curve has points enough to time
     * the minimum (the bottom of the dip is round: its time comes from many points on its sides).
     */
    public static int bracketCap(long nowMs, double latDeg, double lonDeg, int usual) {
        if (Double.isNaN(latDeg) || Double.isNaN(lonDeg)) return usual;
        long m = minimumNear(nowMs);
        if (nowMs < m - (WINDOW_MIN + 15) * 60_000L || nowMs > m + WINDOW_MIN * 60_000L) return usual;
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(m), latDeg * Astro.DEG, lonDeg * Astro.DEG), ALGOL.dir[0], ALGOL.dir[1], ALGOL.dir[2], e);
        return Astro.altitude(e) / Astro.DEG >= WINDOW_ALT ? Math.max(usual, ECLIPSE_BRACKETS) : usual;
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

    /** Neighbours further than this aren't comparison stars (degrees). */
    static final double COMP_RADIUS = 25;
    /**
     * The comparison stars come in two sets, the nearest of each: bright ones (V {@link #COMP_BRIGHT} to {@link
     * #COMP_MID}) for the short frames, fainter ones (to {@link #COMP_FAINT}) for long frames, where the bright ones are
     * burnt white. Each frame uses the ones it can measure well.
     */
    static final double COMP_BRIGHT = -1.0, COMP_MID = 4.0, COMP_FAINT = 6.0;
    /** At most this many of each set. */
    static final int MAX_COMPS = 16;
    /**
     * A comparison star counts in a frame when the light it should give (from the catalogue, not from what came out,
     * so a faint one isn't picked just when it happens to come out bright) is at least this many times its noise.
     */
    static final double MIN_SNR = 8;
    /** Twinkling and the catalogue's own small errors (magnitudes), added to each comparison star's noise. */
    static final double COMP_FLOOR = 0.03;
    /** A frame this much dimmer than the clearest (magnitudes) is under cloud. */
    public static final double CLOUD_MAG = 0.4;
    /** The comparison stars dimmer on one side of the picture than the other by this much (magnitudes): a patch of cloud. */
    public static final double PATCH_MAG = 0.15;
    /** The camera's colour term when the comparison stars can't give it (too few, or all much the same colour). */
    static final double DEFAULT_COLOUR = 0;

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

    /** A star's comparison stars: steady catalogue stars with a colour, near it; the bright set, then the faint one. */
    public static int[] comparisons(BrightStars c, Star s) {
        int[] near = c.within(s.dir, COMP_RADIUS * Astro.DEG, COMP_FAINT);
        List<int[]> bright = new ArrayList<int[]>(), faint = new ArrayList<int[]>();
        for (int i : near) {
            if (c.vmag[i] < COMP_BRIGHT || Float.isNaN(c.bv[i]) || variable(c, i) || nearWatched(c, i)) continue;
            int sep = (int) Math.round(Astro.sep(s.dir, c.vec(i)) / Astro.DEG * 1000);
            (c.vmag[i] <= COMP_MID ? bright : faint).add(new int[]{i, sep});
        }
        Comparator<int[]> nearest = new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(a[1], b[1]);
            }
        };
        Collections.sort(bright, nearest);
        Collections.sort(faint, nearest);
        int nb = Math.min(MAX_COMPS, bright.size()), nf = Math.min(MAX_COMPS, faint.size());
        int[] out = new int[nb + nf];
        for (int k = 0; k < nb; k++) out[k] = bright.get(k)[0];
        for (int k = 0; k < nf; k++) out[nb + k] = faint.get(k)[0];
        return out;
    }

    /** At most this many stars in the picture fit the camera's colour term. */
    static final int MAX_COLOUR_STARS = 60;

    /**
     * The steady catalogue stars with a colour in the reference frame's picture (bright enough for the short frames),
     * the brightest first: all of them together give the camera's colour term, the same over the whole picture, far
     * better than a star's few neighbours can (Betelgeuse is much redder than any of its own).
     */
    static int[] colourStars(Setup s) {
        BrightStars c = s.catalog;
        double[] Rt = Rot.transpose(s.solutionR);
        List<int[]> keep = new ArrayList<int[]>();
        for (int i = 0; i < c.n; i++) {
            if (c.vmag[i] > COMP_MID || c.vmag[i] < COMP_BRIGHT || Float.isNaN(c.bv[i]) || variable(c, i) || nearWatched(c, i)) continue;
            double[] p = pixel(s, Rt, null, c.vec(i));
            if (p == null || !inside(p, s.width, s.height, s.ringOut + 4)) continue;
            keep.add(new int[]{i, Math.round(c.vmag[i] * 1000)});
        }
        Collections.sort(keep, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(a[1], b[1]);
            }
        });
        int n = Math.min(MAX_COLOUR_STARS, keep.size());
        int[] out = new int[n];
        for (int k = 0; k < n; k++) out[k] = keep.get(k)[0];
        return out;
    }

    /**
     * Within 0.2 degrees of a watched star: never a comparison star. (The catalogue lists T CrB itself as a star of
     * magnitude 2.0, its brightness in the 1866 eruption.)
     */
    static boolean nearWatched(BrightStars c, int i) {
        for (Star w : ALL) if (Astro.sep(w.dir, c.vec(i)) < 0.2 * Astro.DEG) return true;
        return false;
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

    /**
     * One star's measurement in a frame: flux per second (shading taken out), its noise (the sky's part, and the factor
     * that gives the light's own: its variance is {@code perFlux} times the light), the centre, and saturation.
     */
    static final class Phot {
        double flux = Double.NaN, err = Double.NaN, skyErr = Double.NaN, perFlux = Double.NaN, x, y, bgSigma = Double.NaN;
        boolean saturated, ok;
    }

    /**
     * One watched star through the session, and its comparison stars, as measured frame by frame: their light (flux a
     * second; NaN where not measured or burnt white), the sky's noise there and the light's noise factor (see {@link
     * Phot}), where they were in the frame, and their airmass.
     */
    static final class Track {
        final Star star;
        final int[] comps;
        final double[][] flux, skyErr, perFlux, x, y, air;
        final boolean[][] sat;
        final double[] tFlux, tSkyErr, tPerFlux, tx, ty, tAir;
        final boolean[] tSat, inPic;

        Track(Star star, int[] comps, int n) {
            this.star = star;
            this.comps = comps;
            int m = comps.length;
            flux = nans(n, m);
            skyErr = nans(n, m);
            perFlux = nans(n, m);
            x = nans(n, m);
            y = nans(n, m);
            air = nans(n, m);
            sat = new boolean[n][m];
            tFlux = nans(n);
            tSkyErr = nans(n);
            tPerFlux = nans(n);
            tx = nans(n);
            ty = nans(n);
            tAir = nans(n);
            tSat = new boolean[n];
            inPic = new boolean[n];
        }
    }

    static double[][] nans(int n, int m) {
        double[][] a = new double[n][m];
        for (double[] r : a) Arrays.fill(r, Double.NaN);
        return a;
    }

    static double[] nans(int n) {
        double[] a = new double[n];
        Arrays.fill(a, Double.NaN);
        return a;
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
        int W = s.width, H = s.height, n = shots.size(), nT = ALL.length;
        Track[] tracks = new Track[nT];
        for (int k = 0; k < nT; k++) tracks[k] = new Track(ALL[k], comparisons(s.catalog, ALL[k]), n);
        // the whole picture's bright stars, for the camera's colour term
        Track picture = new Track(null, colourStars(s), n);
        // which stars each frame holds (from where the sky lay), so a frame with none of them isn't read
        double[] Rt = Rot.transpose(s.solutionR);
        double margin = s.ringOut + 4;
        short[] raw = null;
        for (int f = 0; f < n; f++) {
            if (progress != null) {
                if (progress.cancelled()) throw new CancelledException();
                progress.update("Measuring the variable stars", f / (float) n);
            }
            Shot sh = shots.get(f);
            double[][] tp = new double[nT][];
            boolean any = false;
            for (int k = 0; k < nT; k++) {
                tp[k] = pixel(s, Rt, sh.R, ALL[k].dir);
                if (tp[k] != null && inside(tp[k], W, H, margin)) {
                    tracks[k].inPic[f] = true;
                    any = true;
                }
            }
            if (!any) continue;
            if (raw == null) raw = new short[W * H];
            reader.read(sh, raw);
            double[] enu = Double.isNaN(s.latDeg) ? null : Astro.j2000ToEnu(Astro.jdUtc(sh.utcMs), s.latDeg * Astro.DEG, s.lonDeg * Astro.DEG);
            for (int k = 0; k < nT; k++) {
                Track t = tracks[k];
                if (!t.inPic[f]) continue;
                // T CrB is usually far too faint to centre on: it's measured where it should be
                Phot p = phot(raw, s, sh, tp[k][0], tp[k][1], ALL[k] != T_CRB);
                t.tSat[f] = p.saturated;
                t.tAir[f] = airmass(enu, ALL[k].dir);
                t.tx[f] = p.ok ? p.x : tp[k][0];
                t.ty[f] = p.ok ? p.y : tp[k][1];
                if (p.ok) {
                    t.tFlux[f] = p.flux;
                    t.tSkyErr[f] = p.skyErr;
                    t.tPerFlux[f] = p.perFlux;
                }
                measureComps(t, f, raw, s, sh, Rt, enu, margin);
            }
            picture.inPic[f] = true;
            measureComps(picture, f, raw, s, sh, Rt, enu, margin);
        }
        // the camera's colour term from the whole picture, when its stars give it
        Ens pe = ensemble(s, picture, Double.NaN);
        double colour = pe.fitted ? pe.colour : Double.NaN;
        for (Track t : tracks) {
            boolean anyIn = false;
            for (boolean b : t.inPic) anyIn |= b;
            if (anyIn) out.watches.add(solve(s, shots, t, colour));
        }
        if (progress != null) progress.update("Measuring the variable stars", 1f);
        return out;
    }

    /**
     * A session's short frames as shots: each one's turn from the reference frame read off the stacked frames either
     * side of it ({@code frameT}: their times on the units' clock, seconds; {@code frameR}: their turns from the
     * reference frame), its time by the reference frame's ({@code refT} on that clock, {@code refUtcMs} by the wall
     * clock). Frames with no stacked frame within {@code maxGap} seconds are left out.
     */
    public static List<Shot> shotsFrom(List<StarBrackets.Frame> frames, double[] frameT, List<double[]> frameR, double refT, long refUtcMs,
                                       double maxGap) {
        List<Shot> out = new ArrayList<Shot>();
        int n = frameT.length;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final double[] ft = frameT;
        Arrays.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Double.compare(ft[a], ft[b]);
            }
        });
        double[] t = new double[n];
        List<double[]> R = new ArrayList<double[]>();
        for (int i = 0; i < n; i++) {
            t[i] = frameT[order[i]];
            R.add(frameR.get(order[i]));
        }
        for (StarBrackets.Frame fr : frames) {
            double[] turn = turnAt(t, R, fr.t, maxGap);
            if (turn == null) continue;
            Shot s = new Shot();
            s.index = fr.index;
            s.isShort = true;
            s.utcMs = refUtcMs + Math.round((fr.t - refT) * 1000);
            s.exposure = fr.exposure;
            System.arraycopy(fr.black, 0, s.black, 0, 4);
            s.R = turn;
            out.add(s);
        }
        return out;
    }

    /** The turn at time {@code at}: a share of the way from the stacked frame before to the one after (sorted by time). */
    static double[] turnAt(double[] t, List<double[]> R, double at, double maxGap) {
        int n = t.length;
        if (n == 0) return null;
        int b = 0;
        while (b < n && t[b] <= at) b++;
        int a = b - 1;
        if (a < 0 || b >= n) {
            // the ends: the nearest one's turn
            int k = a < 0 ? 0 : n - 1;
            return Math.abs(t[k] - at) <= maxGap ? R.get(k) : null;
        }
        if (at - t[a] > maxGap || t[b] - at > maxGap) return null;
        double span = t[b] - t[a], s = span > 1e-9 ? (at - t[a]) / span : 0;
        double[] v = Rot.toRotVec(Rot.mul(R.get(b), Rot.transpose(R.get(a))));
        return Rot.mul(Rot.fromRotVec(v[0] * s, v[1] * s, v[2] * s), R.get(a));
    }

    /** A track's comparison stars in frame f: each one in the picture measured, its sky's noise kept even when it's burnt white. */
    static void measureComps(Track t, int f, short[] raw, Setup s, Shot sh, double[] Rt, double[] enu, double margin) {
        for (int j = 0; j < t.comps.length; j++) {
            int ci = t.comps[j];
            double[] cp = pixel(s, Rt, sh.R, s.catalog.vec(ci));
            if (cp == null || !inside(cp, s.width, s.height, margin)) continue;
            Phot q = phot(raw, s, sh, cp[0], cp[1], true);
            if (!q.ok) continue;
            t.air[f][j] = airmass(enu, s.catalog.vec(ci));
            t.x[f][j] = q.x;
            t.y[f][j] = q.y;
            t.skyErr[f][j] = q.skyErr;
            t.perFlux[f][j] = q.perFlux;
            t.sat[f][j] = q.saturated;
            if (!q.saturated) t.flux[f][j] = q.flux;
        }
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
        out.skyErr = 2 * Math.sqrt(n) * skySd * gain / e;
        out.perFlux = 2 * gain / e;
        out.err = Math.sqrt(out.skyErr * out.skyErr + out.perFlux * Math.max(0, out.flux));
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

    /** One set of comparison stars worked through the session (see {@link #ensemble}). */
    static final class Ens {
        /** The colour term, and whether the stars gave it (rather than {@link #DEFAULT_COLOUR} or a given one). */
        double colour;
        boolean fitted;
        double[] V, BV, zp, scat, delta;
        int[] nc;
        boolean[] bad;
        boolean[][] use;
        double[][] mag, noise;
    }

    /**
     * The ensemble: each frame's zero point from the comparison stars it measures well (each against its catalogue V,
     * its colour and its airmass), the colour term fitted on them (or {@code fixedColour}, when it's a number), and
     * each one's small catalogue error measured against the rest (so a star leaving the picture doesn't shift the zero
     * point; one far off the line, a double star or an unknown variable, is left out).
     */
    static Ens ensemble(Setup s, Track t, double fixedColour) {
        int n = t.flux.length, m = t.comps.length;
        BrightStars c = s.catalog;
        double kx = Double.isNaN(s.latDeg) ? 0 : s.extinction;
        Ens e = new Ens();
        double[] V = e.V = new double[m], BV = e.BV = new double[m];
        for (int j = 0; j < m; j++) {
            V[j] = c.vmag[t.comps[j]];
            BV[j] = c.bv[t.comps[j]];
        }
        double[][] mag = e.mag = new double[n][m];
        for (int f = 0; f < n; f++) {
            for (int j = 0; j < m; j++) mag[f][j] = t.flux[f][j] > 0 ? -2.5 * Math.log10(t.flux[f][j]) : Double.NaN;
        }
        double colour = Double.isNaN(fixedColour) ? DEFAULT_COLOUR : fixedColour;
        double[] delta = e.delta = new double[m], zp = e.zp = nans(n), scat = e.scat = nans(n);
        int[] nc = e.nc = new int[n];
        boolean[] bad = e.bad = new boolean[m];
        boolean[][] use = e.use = new boolean[n][m];
        double[][] noise = e.noise = nans(n, m);
        // a first zero point in each frame: the median over the comparison stars plainly seen
        double[] tmp = new double[Math.max(n, m)];
        for (int f = 0; f < n; f++) {
            int k = 0;
            for (int j = 0; j < m; j++) {
                double F = t.flux[f][j];
                if (!(F > 0) || Double.isNaN(t.air[f][j])) continue;
                if (F < 5 * Math.sqrt(t.skyErr[f][j] * t.skyErr[f][j] + t.perFlux[f][j] * F)) continue;
                tmp[k++] = V[j] + colour * BV[j] + kx * t.air[f][j] - mag[f][j];
            }
            if (k > 0) zp[f] = medianOf(tmp, k);
        }
        for (int it = 0; it < 8; it++) {
            // each frame's zero point: the weighted mean over the comparison stars it measures well, far-off ones left out
            for (int f = 0; f < n; f++) {
                nc[f] = 0;
                for (int j = 0; j < m; j++) use[f][j] = false;
                if (Double.isNaN(zp[f])) continue;
                for (int j = 0; j < m; j++) {
                    if (bad[j] || Double.isNaN(mag[f][j]) || Double.isNaN(t.air[f][j])) continue;
                    double ex = Math.pow(10, -0.4 * (V[j] + colour * BV[j] + kx * t.air[f][j] + delta[j] - zp[f]));
                    double sig = Math.sqrt(t.skyErr[f][j] * t.skyErr[f][j] + t.perFlux[f][j] * ex);
                    if (ex < MIN_SNR * sig) continue;
                    noise[f][j] = 1.0857 * sig / ex;
                    use[f][j] = true;
                }
                double z0 = Double.NaN, rms = 0;
                for (int pass = 0; pass < 2; pass++) {
                    double sw = 0, sz = 0, s2 = 0;
                    int k = 0;
                    for (int j = 0; j < m; j++) {
                        if (!use[f][j]) continue;
                        double z = V[j] + colour * BV[j] + kx * t.air[f][j] + delta[j] - mag[f][j];
                        double e2 = noise[f][j] * noise[f][j] + COMP_FLOOR * COMP_FLOOR;
                        if (pass == 1 && nCount(use[f]) >= 4 && Math.abs(z - z0) > Math.max(3 * Math.sqrt(e2), 2.5 * Math.max(rms, 0.02))) {
                            use[f][j] = false;
                            continue;
                        }
                        sw += 1 / e2;
                        sz += z / e2;
                        k++;
                    }
                    if (sw == 0) break;
                    z0 = sz / sw;
                    for (int j = 0; j < m; j++) {
                        if (!use[f][j]) continue;
                        double z = V[j] + colour * BV[j] + kx * t.air[f][j] + delta[j] - mag[f][j];
                        double e2 = noise[f][j] * noise[f][j] + COMP_FLOOR * COMP_FLOOR;
                        s2 += (z - z0) * (z - z0) / e2;
                    }
                    rms = Math.sqrt(s2 / sw);
                    nc[f] = k;
                }
                if (nc[f] < 2 || Double.isNaN(z0)) {
                    zp[f] = Double.NaN;
                    nc[f] = 0;
                    continue;
                }
                zp[f] = z0;
                scat[f] = rms;
            }
            // each comparison star's median offset from the frames' zero points: its colour, and its catalogue error
            double[] g = nans(m), gw = new double[m];
            for (int j = 0; j < m; j++) {
                int k = 0;
                for (int f = 0; f < n; f++) if (use[f][j]) tmp[k++] = V[j] + kx * t.air[f][j] - mag[f][j] - zp[f];
                if (k < 2) continue;
                double med = medianOf(tmp, k);
                for (int i = 0; i < k; i++) tmp[i] = Math.abs(tmp[i] - med);
                double sd = Math.max(0.01, 1.4826 * medianOf(tmp, k));
                g[j] = med;
                gw[j] = 1 / (1.57 * sd * sd / k + COMP_FLOOR * COMP_FLOOR);
            }
            // g = a0 - colour BV - delta: the line through them gives the colour term, what's left each one's error
            double[] line = colourLine(g, gw, BV, bad, fixedColour);
            if (line == null) break;
            colour = line[1];
            e.fitted = line[2] > 0;
            if (it >= 1) {
                // one far off the line is a double star or a variable the catalogue doesn't say: left out
                double[] r = new double[m];
                int k = 0;
                for (int j = 0; j < m; j++) if (!bad[j] && !Double.isNaN(g[j])) r[k++] = Math.abs(g[j] - (line[0] - colour * BV[j]));
                double lim = k >= 4 ? Math.max(0.15, 4 * 1.4826 * medianOf(r, k)) : 1e9;
                for (int j = 0; j < m; j++) if (!bad[j] && !Double.isNaN(g[j]) && Math.abs(g[j] - (line[0] - colour * BV[j])) > lim) bad[j] = true;
            }
            for (int j = 0; j < m; j++) {
                delta[j] = bad[j] || Double.isNaN(g[j]) ? 0 : Math.max(-0.15, Math.min(0.15, -(g[j] - (line[0] - colour * BV[j]))));
            }
        }
        e.colour = colour;
        return e;
    }

    /**
     * A watched star through the session: its comparison stars' ensemble (with the camera's colour term from the whole
     * picture, {@code colour}, when that's a number), then its brightness in each frame, and the frames under cloud left
     * out: much dimmer than the clearest, the comparison stars gone, disagreeing, or dimmer on one side of the picture.
     */
    static Watch solve(Setup s, List<Shot> shots, Track t, double pictureColour) {
        int n = shots.size(), m = t.comps.length;
        Star star = t.star;
        BrightStars c = s.catalog;
        Watch w = new Watch();
        w.star = star;
        double kx = Double.isNaN(s.latDeg) ? 0 : s.extinction;
        Ens e = ensemble(s, t, pictureColour);
        double colour = e.colour;
        double[] V = e.V, BV = e.BV, zp = e.zp, scat = e.scat, delta = e.delta;
        int[] nc = e.nc;
        boolean[][] use = e.use;
        double[][] mag = e.mag, noise = e.noise;
        double[] tmp = new double[Math.max(n, m)];
        w.colourTerm = colour;
        // the comparison stars used, by name
        StringBuilder names = new StringBuilder();
        int usedComps = 0;
        for (int j = 0; j < m; j++) {
            boolean any = false;
            for (int f = 0; f < n && !any; f++) any = use[f][j];
            if (!any) continue;
            usedComps++;
            String l = c.label(t.comps[j]);
            if (usedComps <= 6 && !l.isEmpty()) names.append(names.length() == 0 ? "" : ", ").append(l);
        }
        w.comps = usedComps;
        w.compNames = names.toString();
        // the clearest frames' zero point (by kind of frame: the short and the long ones' needn't quite agree), the usual scatter
        double clearShort = clearest(zp, shots, true), clearLong = clearest(zp, shots, false);
        int ns = 0;
        for (int f = 0; f < n; f++) if (!Double.isNaN(zp[f]) && nc[f] >= 3) tmp[ns++] = scat[f];
        double typical = ns > 0 ? Math.max(0.015, medianOf(tmp, ns)) : 0.03;
        // a patch of cloud: the comparison stars dimmer on one side of the picture than the session usually has them
        double[] patch = patches(t, use, noise, zp, V, BV, delta, mag, colour, kx);
        boolean nova = star == T_CRB;
        for (int f = 0; f < n; f++) {
            if (!t.inPic[f]) continue;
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
                // enough of them in the picture that a clear sky would have shown: cloud hid them
                if (clearCount(t, f, clear, V, BV, delta, colour, kx) >= 3) {
                    p.why = "cloud (the comparison stars faded away)";
                    w.cloudy++;
                } else {
                    p.why = "too few comparison stars";
                }
            } else if (p.dimming > CLOUD_MAG) {
                p.why = String.format(Locale.US, "cloud (the stars %.1f magnitudes dimmer)", p.dimming);
                w.cloudy++;
            } else if (scat[f] > Math.max(0.06, 3 * typical)) {
                p.why = String.format(Locale.US, "patchy cloud (the comparison stars disagree by %.2f)", scat[f]);
                w.cloudy++;
            } else if (patch[f] > PATCH_MAG) {
                p.why = String.format(Locale.US, "patchy cloud (the stars %.2f magnitudes dimmer on one side)", patch[f]);
                w.cloudy++;
            } else if (t.tSat[f] && !nova) {
                p.why = "too bright in this frame (burnt white)";
            } else if (Double.isNaN(t.tFlux[f])) {
                p.why = "not measured";
            } else {
                double air1 = Double.isNaN(t.tAir[f]) ? 1 : t.tAir[f];
                double base = zp[f] - colour * star.bv - kx * air1;
                double F = t.tFlux[f], sig = Math.sqrt(t.tSkyErr[f] * t.tSkyErr[f] + t.tPerFlux[f] * Math.max(0, F));
                if (nova) {
                    // T CrB: its light where it should be, as a magnitude if it's there at all; the faintest the frame would show
                    p.err = t.tSkyErr[f] > 0 ? base - 2.5 * Math.log10(5 * t.tSkyErr[f]) : Double.NaN;
                    if (t.tSat[f]) p.v = base - 2.5 * Math.log10(Math.max(1, F));
                    else p.v = F > 3 * sig ? base - 2.5 * Math.log10(F) : Double.NaN;
                    p.used = true;
                } else if (!(F > 0)) {
                    p.why = "not measured";
                } else {
                    p.v = base - 2.5 * Math.log10(F);
                    double er = 1.0857 * sig / F;
                    p.err = Math.sqrt(er * er + typical * typical / Math.max(1, nc[f]));
                    p.used = true;
                }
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

    static int nCount(boolean[] b) {
        int k = 0;
        for (boolean x : b) if (x) k++;
        return k;
    }

    /** The median of the first k values (they're reordered). */
    static double medianOf(double[] a, int k) {
        double[] b = Arrays.copyOf(a, k);
        Arrays.sort(b);
        return (k & 1) == 1 ? b[k / 2] : 0.5 * (b[k / 2 - 1] + b[k / 2]);
    }

    /**
     * The line g = a0 - colour BV through the comparison stars' offsets (weighted): {a0, colour, 1 if fitted}. The colour
     * term is {@code fixed} when that's a number; else fitted when four of them at least span half a magnitude in B-V,
     * else {@link #DEFAULT_COLOUR}. Null when there's no star.
     */
    static double[] colourLine(double[] g, double[] gw, double[] BV, boolean[] bad, double fixed) {
        double sw = 0, sx = 0, sy = 0, sxx = 0, sxy = 0, lo = 9, hi = -9;
        int k = 0;
        for (int j = 0; j < g.length; j++) {
            if (bad[j] || Double.isNaN(g[j])) continue;
            double wt = gw[j];
            sw += wt;
            sx += wt * BV[j];
            sy += wt * g[j];
            sxx += wt * BV[j] * BV[j];
            sxy += wt * BV[j] * g[j];
            lo = Math.min(lo, BV[j]);
            hi = Math.max(hi, BV[j]);
            k++;
        }
        if (sw == 0) return null;
        if (!Double.isNaN(fixed)) return new double[]{(sy + fixed * sx) / sw, fixed, 0};
        double den = sw * sxx - sx * sx;
        if (k >= 4 && hi - lo >= 0.5 && den > 1e-9) {
            double slope = (sw * sxy - sx * sy) / den;
            double colour = Math.max(-0.5, Math.min(0.5, -slope));
            return new double[]{(sy + colour * sx) / sw, colour, 1};
        }
        return new double[]{(sy + DEFAULT_COLOUR * sx) / sw, DEFAULT_COLOUR, 0};
    }

    /**
     * Each frame's patch of cloud (magnitudes): a plane fitted through the comparison stars' zero points across the
     * picture, less the session's usual tilt (the lens's shading is never quite flat), across their spread; 0 where
     * the tilt is no more than the stars' own noise could make (or too few stars to tell).
     */
    static double[] patches(Track t, boolean[][] use, double[][] noise, double[] zp, double[] V, double[] BV, double[] delta, double[][] mag,
                            double colour, double kx) {
        int n = zp.length, m = V.length;
        double[] gx = nans(n), gy = nans(n), span = nans(n), out = new double[n];
        double[][] inv = new double[n][];
        for (int f = 0; f < n; f++) {
            if (Double.isNaN(zp[f]) || nCount(use[f]) < 6 || Double.isNaN(t.tx[f])) continue;
            double[][] M = new double[3][4];
            double sd = 0, sw = 0;
            double[] r = new double[m], wt = new double[m], dx = new double[m], dy = new double[m];
            for (int j = 0; j < m; j++) {
                if (!use[f][j]) continue;
                r[j] = V[j] + colour * BV[j] + kx * t.air[f][j] + delta[j] - mag[f][j] - zp[f];
                wt[j] = 1 / (COMP_FLOOR * COMP_FLOOR + noise[f][j] * noise[f][j]);
                dx[j] = (t.x[f][j] - t.tx[f]) / 1000;
                dy[j] = (t.y[f][j] - t.ty[f]) / 1000;
                double[] row = {1, dx[j], dy[j]};
                for (int a = 0; a < 3; a++) {
                    for (int b = 0; b < 3; b++) M[a][b] += wt[j] * row[a] * row[b];
                    M[a][3] += wt[j] * row[a] * r[j];
                }
                sd += wt[j] * (dx[j] * dx[j] + dy[j] * dy[j]);
                sw += wt[j];
            }
            double[][] N = {M[0].clone(), M[1].clone(), M[2].clone()};
            double[] sol = LightCurve.solve3(M);
            if (sol == null) continue;
            // the residuals' own size against their expected noise: the tilt's noise scaled by it
            double chi = 0;
            int k = 0;
            for (int j = 0; j < m; j++) {
                if (!use[f][j]) continue;
                double e = r[j] - sol[0] - sol[1] * dx[j] - sol[2] * dy[j];
                chi += wt[j] * e * e;
                k++;
            }
            double s2 = Math.max(1, chi / Math.max(1, k - 3));
            // the tilt's inverse covariance: the normal matrix with the mean taken out
            double a = N[0][0];
            inv[f] = new double[]{(N[1][1] - N[0][1] * N[0][1] / a) / s2, (N[1][2] - N[0][1] * N[0][2] / a) / s2,
                    (N[2][2] - N[0][2] * N[0][2] / a) / s2};
            gx[f] = sol[1];
            gy[f] = sol[2];
            span[f] = 2 * Math.sqrt(sd / sw);
        }
        double[] a = new double[n], b = new double[n];
        int k = 0;
        for (int f = 0; f < n; f++) {
            if (Double.isNaN(gx[f])) continue;
            a[k] = gx[f];
            b[k++] = gy[f];
        }
        if (k == 0) return out;
        double mx = medianOf(a, k), my = medianOf(b, k);
        for (int f = 0; f < n; f++) {
            if (Double.isNaN(gx[f])) continue;
            double ux = gx[f] - mx, uy = gy[f] - my;
            double chi2 = inv[f][0] * ux * ux + 2 * inv[f][1] * ux * uy + inv[f][2] * uy * uy;
            // two numbers' worth of noise: more than 16 happens by chance once in 3000 frames
            if (chi2 > 16) out[f] = Math.hypot(ux, uy) * span[f];
        }
        return out;
    }

    static double sq(double x) {
        return x * x;
    }

    /** How many comparison stars in a frame a clear sky (zero point {@code clear}) would have shown well. */
    static int clearCount(Track t, int f, double clear, double[] V, double[] BV, double[] delta, double colour, double kx) {
        if (Double.isNaN(clear)) return 0;
        int k = 0;
        for (int j = 0; j < V.length; j++) {
            if (Double.isNaN(t.skyErr[f][j]) || t.sat[f][j] || Double.isNaN(t.air[f][j])) continue;
            double ex = Math.pow(10, -0.4 * (V[j] + colour * BV[j] + kx * t.air[f][j] + delta[j] - clear));
            if (ex >= MIN_SNR * Math.sqrt(t.skyErr[f][j] * t.skyErr[f][j] + t.perFlux[f][j] * ex)) k++;
        }
        return k;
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

    /**
     * Algol through a whole night: the points of every session that watched the same eclipse (the plan's two, one after
     * the other) put together, and the light curve fitted on them all; null when none of them watched one. The first
     * session's eclipse decides which.
     */
    public static Watch algolNight(List<Session> sessions) {
        Watch out = null;
        for (Session s : sessions) {
            Watch w = s == null ? null : s.get(ALGOL);
            if (w == null || w.points.isEmpty() || w.predictedMs == 0) continue;
            if (out == null) {
                out = new Watch();
                out.star = ALGOL;
                out.predictedMs = w.predictedMs;
                out.colourTerm = w.colourTerm;
                out.compNames = w.compNames;
            } else if (Math.abs(w.predictedMs - out.predictedMs) > 2 * 60_000L) {
                continue;
            }
            out.points.addAll(w.points);
            out.used += w.used;
            out.cloudy += w.cloudy;
            out.comps = Math.max(out.comps, w.comps);
        }
        if (out == null) return null;
        Collections.sort(out.points, new Comparator<Point>() {
            @Override
            public int compare(Point a, Point b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        long predicted = out.predictedMs;
        algol(out, null);
        out.predictedMs = predicted;
        out.fit = LightCurve.minimum(out.times(), out.values(), out.usedFlags(), predicted);
        out.line = algolWords(out, TimeZone.getDefault());
        return out;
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

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt

    /** The Demon Star's Sky Hunt cards, in the "Variable stars" set: {id, name, about, points}. */
    public static final String[][] CARDS = {
            {"var:algol", "Algol's eclipse measured", "the Demon Star's faintest moment timed from your own frames", "150"},
            {"var:betelgeuse", "Betelgeuse measured", "the red giant's brightness, a night for its winter diary", "60"},
            {"var:tcrb", "The Blaze Star checked", "T Coronae Borealis looked for, in case it has erupted", "40"},
            {"var:nova", "NOVA!", "the Blaze Star erupting, caught in your own frames", "500"},
    };

    /** The cards a session's measuring earns ({@code night}: Algol through the whole night, or null). */
    public static List<String> cardsEarned(Session s, Watch night) {
        List<String> out = new ArrayList<String>();
        if (night != null && night.fit != null && night.fit.ok) out.add("var:algol");
        Watch b = s == null ? null : s.get(BETELGEUSE);
        if (b != null && b.measured() && !Double.isNaN(b.v)) out.add("var:betelgeuse");
        Watch t = s == null ? null : s.get(T_CRB);
        if (t != null && t.measured()) {
            out.add("var:tcrb");
            if (t.nova) out.add("var:nova");
        }
        return out;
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
