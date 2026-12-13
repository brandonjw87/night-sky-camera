package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.DayStack;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.Tonight;

import java.io.File;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * Planets and stars by day (3.10) checked. The daytime sky's brightness (Schaefer's model) against the research note's
 * check and its worked table for 40°N 75°W; when each target can be found (Jupiter's daytime stretches this season
 * against the note's; never Mercury); then the stacker on a simulated 5x: a patch of blue sky with a gradient, the lens's
 * darker corners, the pixels' own small differences in sensitivity and the photons' grain, a hand that shakes, a gyro
 * that tells the truth give or take a little and drifts, and in it a faint point at a given contrast. The point found
 * where it was drawn, after about the frames the guide promised; nothing found in an empty sky, nor in hot pixels (the
 * phone shaken or held still), a plane with its contrail, a bird, or a balloon drifting through.
 * <p>
 * Usage: DayStackTest [out dir]
 */
public final class DayStackTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static final double LAT = 40, LON = -75;
    static final TimeZone NY = TimeZone.getTimeZone("America/New_York");

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/daystacktest");
        out.mkdirs();
        skyModel();
        worked();
        findable();
        windows();
        hunt();
        stacker();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------
    // the sky's brightness

    static void skyModel() {
        System.out.println("== the daytime sky's brightness (Schaefer 1993)");
        double mu = DayGuide.skyMu(30, 90, 30, 0.25);
        double cd = DayGuide.candela(mu);
        // the note's check says about 4.1 (2,500 cd/m²); its own formula gives 4.3 there (4.1 at k 0.30, or 60° from the Sun)
        check("the note's check: 90° from the Sun, the Sun 30° up, 60° up, k 0.25: about 4.1 mag/arcsec²", Math.abs(mu - 4.1) < 0.25,
                String.format(Locale.US, "%.2f, %.0f cd/m²; at k 0.30 %.2f; 60° from the Sun %.2f", mu, cd, DayGuide.skyMu(30, 90, 30, 0.30),
                        DayGuide.skyMu(30, 60, 30, 0.25)));
        check("a clear blue sky 60° to 120° from the Sun: 1,600 to 5,000 cd/m² (as measured)", inRange(30, 60, 30) && inRange(30, 120, 30)
                && inRange(45, 90, 45), String.format(Locale.US, "%.0f, %.0f, %.0f cd/m²", DayGuide.candela(DayGuide.skyMu(30, 60, 30, 0.25)),
                DayGuide.candela(DayGuide.skyMu(30, 120, 30, 0.25)), DayGuide.candela(DayGuide.skyMu(45, 90, 45, 0.25))));
        check("brighter nearer the Sun, in haze and low down", DayGuide.skyMu(30, 30, 30, 0.25) < DayGuide.skyMu(30, 90, 30, 0.25)
                && DayGuide.skyMu(30, 90, 30, 0.45) < DayGuide.skyMu(30, 90, 30, 0.25) && DayGuide.skyMu(80, 90, 30, 0.25) < DayGuide.skyMu(30, 90, 30, 0.25), "");
        // (between 15° and 5° Schaefer's daylight sky barely changes, even brightens a little: less direct sunlight, more of it scattered twice)
        check("much darker with the Sun at the horizon: 15°, 5°, 1° up, -3°", DayGuide.skyMu(40, 90, 1, 0.25) > DayGuide.skyMu(40, 90, 15, 0.25) + 1
                && DayGuide.skyMu(40, 90, 1, 0.25) > DayGuide.skyMu(40, 90, 5, 0.25) + 1 && DayGuide.skyMu(40, 90, -3, 0.25) > DayGuide.skyMu(40, 90, 1, 0.25) + 1,
                String.format(Locale.US, "%.1f, %.1f, %.1f, %.1f", DayGuide.skyMu(40, 90, 15, 0.25), DayGuide.skyMu(40, 90, 5, 0.25),
                        DayGuide.skyMu(40, 90, 1, 0.25), DayGuide.skyMu(40, 90, -3, 0.25)));
        check("the air's thickness: 1 overhead, 2 at 30° up, finite (40) at the horizon", Math.abs(DayGuide.airmass(0) - 1) < 0.001
                && Math.abs(DayGuide.airmass(60) - 2) < 0.01 && Math.abs(DayGuide.airmass(90) - 40) < 0.01, "");
        double s1 = DayGuide.snr1(0.61, 600, 1.3);
        check("one frame of Jupiter at c 0.61: 2.4 times the grain, 8 or 9 frames to 7 (the note's sums)", Math.abs(s1 - 2.4) < 0.1
                && Math.abs(DayGuide.frames(0.61, 600, 1.3) - 8.5) < 0.8, String.format(Locale.US, "%.2f, %.1f frames", s1, DayGuide.frames(0.61, 600, 1.3)));
        check("at 2,000 electrons a third of the frames", Math.abs(DayGuide.frames(0.61, 600, 1.3) / DayGuide.frames(0.61, 2000, 1.3) - 3.33) < 0.05, "");
    }

    static boolean inRange(double z, double rho, double sun) {
        double cd = DayGuide.candela(DayGuide.skyMu(z, rho, sun, 0.25));
        return cd >= 1600 && cd <= 5000;
    }

    /** A row of the note's worked table: a target at a moment (UTC), the air's k; the note's sky, contrast and frames. */
    static void row(String what, String id, long ms, double k, double mu, double c, double frames, double cTol) {
        DayGuide.Sight s = DayGuide.sight(DayGuide.target(id), LAT, LON, ms, k);
        // with the Sun within a few degrees of the horizon the sky darkens fast, and the note's Sun heights are lifted by
        // the air's bending (about half a degree there): looser there
        boolean low = s.sunAlt < 3;
        double f = Math.max(1, s.frames), g = Math.max(1, frames);
        boolean ok = Math.abs(s.mu - mu) < (low ? 0.6 : 0.2) && s.contrast > c / (low ? 2 : cTol) && s.contrast < c * (low ? 2 : cTol)
                && f < g * (low ? 3 : 2.1) && f > g / (low ? 3 : 2.1);
        check(what, ok, String.format(Locale.US, "%.0f° up, %.0f° from the Sun, the Sun %.1f° up: μ %.2f (note %.2f), c %.2f (%.2f), %.0f frames (%.0f)",
                s.alt, s.elong, s.sunAlt, s.mu, mu, s.contrast, c, s.frames, frames));
    }

    /** The first minute after {@code from} the Sun is {@code deg} up. */
    static long sunAt(long from, double deg) {
        for (long t = from; t < from + 12 * 3600_000L; t += 60_000L) {
            if (Tonight.sunAlt(t, LAT * Astro.DEG, LON * Astro.DEG) >= deg) return t;
        }
        return from;
    }

    /** The first minute after {@code from} the Sun is lower than {@code deg}. */
    static long sunBelow(long from, double deg) {
        for (long t = from; t < from + 12 * 3600_000L; t += 60_000L) {
            if (Tonight.sunAlt(t, LAT * Astro.DEG, LON * Astro.DEG) < deg) return t;
        }
        return from;
    }

    static void worked() {
        System.out.println("== the note's worked numbers, 40°N 75°W (k 0.25 unless said, 600 electrons)");
        long dec1 = MoonshotTest.utc(2026, 12, 1, 11, 0);
        // (the app's planets' brightness is Mallama and Hilton's: Jupiter a tenth of a magnitude brighter than the note's,
        // Venus near its greatest brilliancy half a magnitude; and the note doesn't say which December morning)
        row("Jupiter at sunrise December 1 (the Sun 1° up): one frame", "jupiter", sunAt(dec1, 1), 0.25, 6.1, 5.2, 1, 1.5);
        row("Jupiter December 1 8:50 a.m.: 8 frames", "jupiter", MoonshotTest.utc(2026, 12, 1, 13, 50), 0.25, 3.85, 0.61, 8, 1.5);
        row("Jupiter April 15 6:10 p.m.: 5 frames", "jupiter", MoonshotTest.utc(2027, 4, 15, 22, 10), 0.25, 4.06, 0.83, 5, 1.5);
        row("the same in haze (k 0.45): 23 frames", "jupiter", MoonshotTest.utc(2027, 4, 15, 22, 10), 0.45, 3.45, 0.37, 23, 1.5);
        row("Mars April 15 6 p.m., a deep blue sky (k 0.20): 105 frames", "mars", MoonshotTest.utc(2027, 4, 15, 22, 0), 0.20, 4.2, 0.15, 105, 1.5);
        row("the same, a paler sky (k 0.30): 304 frames", "mars", MoonshotTest.utc(2027, 4, 15, 22, 0), 0.30, 3.8, 0.09, 304, 1.5);
        row("Sirius April 5 5:50 p.m.: 24 frames", "sirius", MoonshotTest.utc(2027, 4, 5, 21, 50), 0.25, 3.9, 0.31, 24, 1.5);
        row("Vega overhead December 5 1:20 p.m.: 91 frames", "vega", MoonshotTest.utc(2026, 12, 5, 18, 20), 0.25, 4.4, 0.16, 91, 1.5);
        row("Saturn January 1 2:50 p.m.: 1,600 frames (not findable)", "saturn", MoonshotTest.utc(2027, 1, 1, 19, 50), 0.25, 3.8, 0.04, 1600, 1.5);
        row("Saturn at sunset January 1 (4:40 p.m.): 21 frames", "saturn", MoonshotTest.utc(2027, 1, 1, 21, 40), 0.25, 6.0, 0.34, 21, 1.5);
        row("Venus on a December morning, the Sun 15° up: one frame", "venus", sunAt(dec1, 15), 0.25, 3.6, 4.4, 1, 1.7);
    }

    static void findable() {
        System.out.println("== what can be found when");
        DayGuide.Target jup = DayGuide.target("jupiter");
        DayGuide.Sight a = DayGuide.sight(jup, LAT, LON, MoonshotTest.utc(2026, 12, 1, 13, 50));
        DayGuide.Sight b = DayGuide.sight(jup, LAT, LON, MoonshotTest.utc(2027, 4, 15, 22, 10));
        DayGuide.Sight c = DayGuide.sight(jup, LAT, LON, MoonshotTest.utc(2027, 2, 11, 17, 0));
        check("Jupiter findable December 1 8:50 a.m. and April 15 6:10 p.m.; not at noon on February 11 (below the horizon at opposition)",
                a.findable && b.findable && !c.findable, String.format(Locale.US, "%.0f°, %.0f°, %.0f° up", a.alt, b.alt, c.alt));
        check("hold still about 3 seconds for Jupiter on December 1", DayGuide.holdWords(DayGuide.holdSeconds(a.frames, 30)).equals("about 3 seconds"),
                DayGuide.holdWords(DayGuide.holdSeconds(a.frames, 30)));
        DayGuide.Sight sat = DayGuide.sight(DayGuide.target("saturn"), LAT, LON, MoonshotTest.utc(2027, 1, 1, 19, 50));
        DayGuide.Sight satSet = DayGuide.sight(DayGuide.target("saturn"), LAT, LON, MoonshotTest.utc(2027, 1, 1, 21, 40));
        check("Saturn: not in the afternoon (too many frames), yes at sunset", !sat.findable && satSet.findable,
                String.format(Locale.US, "%.0f and %.0f frames", sat.frames, satSet.frames));
        // Mercury: never 30° from the Sun this season, so never offered
        DayGuide.Target mercury = DayGuide.Target.planet(0);
        double most = 0;
        boolean ever = false;
        for (long t = MoonshotTest.utc(2026, 12, 1, 0, 0); t < MoonshotTest.utc(2027, 5, 1, 0, 0); t += 3600_000L) {
            DayGuide.Sight m = DayGuide.sight(mercury, LAT, LON, t);
            most = Math.max(most, m.elong);
            ever |= m.findable;
        }
        check("Mercury never (at most 28° from the Sun, December to April), and not on the list", !ever && most < 30 && DayGuide.target("mercury") == null,
                String.format(Locale.US, "at most %.1f°", most));
        boolean near = false;
        for (DayGuide.Target t : DayGuide.TARGETS) {
            for (long ms = MoonshotTest.utc(2026, 12, 1, 0, 0); ms < MoonshotTest.utc(2027, 5, 1, 0, 0); ms += 3 * 3600_000L) {
                DayGuide.Sight s = DayGuide.sight(t, LAT, LON, ms);
                if (s.findable && s.elong < DayGuide.TARGET_ELONG) near = true;
            }
        }
        check("nothing is ever offered closer than 30° to the Sun", !near, "");
        List<DayGuide.Today> list = DayGuide.todays(LAT, LON, MoonshotTest.utc(2026, 12, 1, 13, 50), NY, false);
        StringBuilder names = new StringBuilder();
        for (DayGuide.Today d : list) names.append(names.length() == 0 ? "" : ", ").append(d.target.name);
        check("December 1 at 8:50 a.m.: Venus and Jupiter findable now, the experts' stars left out",
                list.size() >= 2 && list.get(0).now.findable && list.get(1).now.findable && names.indexOf("Jupiter") >= 0 && names.indexOf("Venus") >= 0
                        && names.indexOf("Vega") < 0, names.toString());
        for (DayGuide.Today d : list) System.out.println("    " + DayGuide.todayWords(d, MoonshotTest.utc(2026, 12, 1, 13, 50), NY));
        List<DayGuide.Today> experts = DayGuide.todays(LAT, LON, MoonshotTest.utc(2026, 12, 5, 18, 20), NY, true);
        boolean vega = false;
        for (DayGuide.Today d : experts) vega |= d.target.id.equals("vega") && d.now.findable;
        check("December 5 at 1:20 p.m., for experts: Vega overhead", vega, "");
    }

    /** Jupiter's findable stretches on a day (local), against the note's (local clock, minutes after midnight); -1, -1: none. */
    static void window(int y, int mo, int d, int from, int to, String note) {
        long noon = MoonshotTest.utc(y, mo, d, 17, 0);
        DayGuide.Today t = DayGuide.today(DayGuide.target("jupiter"), LAT, LON, noon, NY);
        StringBuilder sb = new StringBuilder();
        for (long[] w : t.windows) sb.append(sb.length() == 0 ? "" : ", ").append(Tonight.clock(w[0], NY)).append("-").append(Tonight.clock(w[1], NY));
        long midnight = DayGuide.midnight(noon, NY);
        boolean ok;
        if (from < 0) {
            ok = t.windows.isEmpty() || (to > 0 && t.windows.get(t.windows.size() - 1)[1] <= midnight + to * 60_000L);
        } else {
            ok = false;
            for (long[] w : t.windows) {
                double a = (w[0] - midnight) / 60_000.0, b = (w[1] - midnight) / 60_000.0;
                if (Math.abs(a - from) <= 20 && Math.abs(b - to) <= 20) ok = true;
            }
        }
        check(String.format(Locale.US, "Jupiter %d-%02d-%02d: %s", y, mo, d, note), ok, sb.length() == 0 ? "none" : sb.toString());
    }

    static void windows() {
        System.out.println("== Jupiter by day, 2026-27 (the note's stretches, to 20 minutes)");
        window(2026, 12, 1, 7 * 60 + 10, 10 * 60 + 40, "7:10 to 10:40 a.m.");
        window(2026, 12, 15, 7 * 60 + 20, 9 * 60 + 40, "7:20 to 9:40 a.m.");
        window(2027, 1, 1, 7 * 60 + 30, 8 * 60 + 30, "7:30 to 8:30 a.m.");
        window(2027, 1, 15, -1, 7 * 60 + 45, "gone by 7:40 a.m.");
        window(2027, 2, 11, -1, -1, "none (opposite the Sun)");
        window(2027, 3, 15, 17 * 60 + 20, 19 * 60, "5:20 to 7 p.m.");
        window(2027, 4, 1, 16 * 60 + 10, 19 * 60 + 20, "4:10 to 7:20 p.m.");
        window(2027, 4, 15, 15 * 60 + 10, 19 * 60 + 30, "3:10 to 7:30 p.m.");
        window(2027, 4, 30, 14 * 60 + 20, 19 * 60 + 50, "2:20 to 7:50 p.m.");
    }

    static void hunt() throws Exception {
        System.out.println("== the Sky Hunt's cards for planets and stars by day");
        com.brandon.nightsky.processing.BrightStars stars = SimRunner.loadCatalog();
        com.brandon.nightsky.processing.SkyWindow.Catalogue cat = new com.brandon.nightsky.processing.SkyWindow.Catalogue(stars);
        com.brandon.nightsky.processing.SkyHunt.Deck deck = com.brandon.nightsky.processing.SkyHunt.deck(
                com.brandon.nightsky.processing.SkyWindow.sky(cat, MoonshotTest.utc(2026, 12, 5, 3, 0), LAT, LON, true), stars);
        int n = deck.of(com.brandon.nightsky.processing.SkyHunt.Set.DAYSTARS).size();
        int points = 0;
        for (com.brandon.nightsky.processing.SkyHunt.Card c : deck.of(com.brandon.nightsky.processing.SkyHunt.Set.DAYSTARS)) points += c.points;
        check("eleven cards, the research note's points (2,000 in all)", n == 11 && points == 2000, n + " cards, " + points + " points");
        java.util.List<String> moon = java.util.Arrays.asList("moon"), mars = java.util.Arrays.asList("mars"), trio = java.util.Arrays.asList("moon", "mars");
        check("Jupiter with the Sun 16° up: its own card; 25° up: the full-daylight one too", com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", 16, null)
                .equals(java.util.Arrays.asList("day:jupiter")) && com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", 25, null).contains("day:jupiter-high"), "");
        check("April 15: Jupiter with Mars and the Moon in the picture: two planets and the trio",
                com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", 30, trio).containsAll(java.util.Arrays.asList("day:jupiter", "day:jupiter-high",
                        "day:jupiter-moon", "day:two-planets", "day:trio")) && com.brandon.nightsky.processing.SkyHunt.dayStarCards("mars", 18, mars).isEmpty() == false
                        && com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", 30, moon).indexOf("day:trio") < 0,
                com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", 30, trio).toString());
        check("Saturn only with the Sun 0° to 5° up; a star at noon only with the Sun 15° up; nothing with the Sun down",
                com.brandon.nightsky.processing.SkyHunt.dayStarCards("saturn", 3, null).contains("day:saturn")
                        && com.brandon.nightsky.processing.SkyHunt.dayStarCards("saturn", 12, null).isEmpty()
                        && com.brandon.nightsky.processing.SkyHunt.dayStarCards("vega", 24, null).contains("day:star-noon")
                        && com.brandon.nightsky.processing.SkyHunt.dayStarCards("vega", 10, null).isEmpty()
                        && com.brandon.nightsky.processing.SkyHunt.dayStarCards("jupiter", -2, null).isEmpty(), "");
        com.brandon.nightsky.processing.SkyHunt h = new com.brandon.nightsky.processing.SkyHunt();
        long t = MoonshotTest.utc(2026, 12, 5, 14, 0);
        for (String id : new String[]{"day:venus", "day:jupiter"}) h.caught(deck, deck.get(id), t += 60_000, false, NY, null);
        boolean before = h.badges.containsKey("daylight");
        com.brandon.nightsky.processing.SkyHunt.Outcome o = h.caught(deck, deck.get("day:mars"), t + 60_000, false, NY, null);
        check("Venus, Jupiter and Mars by day: the Daylight Planets badge (not before Mars)", !before && h.badges.containsKey("daylight"),
                o == null ? "" : o.lines().toString());
    }

    // ------------------------------------------------------------------------------------------------
    // the stacker on a simulated 5x

    /**
     * Something in the simulated sky: a point (a planet, a star, a plane, a balloon), a blob (a bird) or a line (a
     * contrail). Public for the robots (robo/Daylight: the 5x's frames for the screen itself).
     */
    public static final class Thing {
        /** Where in the sky at frame 0 (px of the first frame), and its own motion (px a frame). */
        public double u, v, du, dv;
        /** Its light: a point's or a blob's whole light in pixels' worth of the sky round it; a line's at its middle, as a share of the sky. */
        public double c;
        /** Its blur (px). */
        public double sigma;
        public int from, to = Integer.MAX_VALUE;
        public boolean line;

        public static Thing point(double u, double v, double c, double sigma) {
            Thing t = new Thing();
            t.u = u;
            t.v = v;
            t.c = c;
            t.sigma = sigma;
            return t;
        }
    }

    /**
     * The 5x on a patch of blue sky: RGGB 10-bit RAW, black 64, the sky at 0.40 of the range in the middle, the corners
     * 35% darker (the lens), a gradient across the sky (brighter toward the Sun's side), each pixel's sensitivity 0.7%
     * its own, the photons' grain (600 electrons a green pixel in the middle) and the read noise; a hand that shakes it
     * about 15 px a frame round where it's held and turns it a little; a gyro that says where it went, half a pixel out
     * each frame and drifting 1 px a second. 1024 x 768 here; the robots (robo/Daylight) take the stack's whole crop,
     * the hand's place and turn each frame ({@link #tx}, {@link #ty}, {@link #th}) for the phone's true pointing and the
     * gyro's ({@link #gtx}, {@link #gty}, {@link #gth}) for its turn sensor.
     */
    public static final class Sky5x {
        static final int W = 1024, H = 768;
        public final int w, h;
        public final SensorSpec spec = new SensorSpec();
        public final double level = 0.40 * (1023 - 64), ne, gain, read = 1.5;
        public final double cx, cy;
        final float[] vp;
        final float[] extra;
        public final short[] frame;
        final Random rnd;
        final float[] gauss = new float[1 << 22];
        /** The hand: how much of the last frame's place it keeps, how far it moves each frame (px), its turn (radians). */
        public double keep = 0.95, shake = 15, turn = 0.0003;
        public double gyroNoise = 0.5, driftX, driftY;
        /** The sky's gradient: this much brighter across half the frame, toward this direction (radians). */
        public double grad = 0.25, gradDir = 0.4;
        public double tx, ty, th, gtx, gty, gth;
        public int n = -1;
        public final List<Thing> things = new ArrayList<Thing>();
        /** Hot pixels: {x, y, DN over the rest}. */
        public final List<int[]> hot = new ArrayList<int[]>();

        Sky5x(long seed, double electrons) {
            this(seed, electrons, W, H);
        }

        /** {@code w} x {@code h} RAW pixels (even). */
        public Sky5x(long seed, double electrons, int w, int h) {
            this.w = w;
            this.h = h;
            cx = (w - 1) / 2.0;
            cy = (h - 1) / 2.0;
            vp = new float[w * h];
            extra = new float[w * h];
            frame = new short[w * h];
            rnd = new Random(seed);
            ne = electrons;
            gain = ne / level;
            for (int i = 0; i < gauss.length; i++) gauss[i] = (float) rnd.nextGaussian();
            double r2c = cx * cx + cy * cy;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    double r2 = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                    double ch = ((x & 1) == 0 && (y & 1) == 0) ? 0.55 : ((x & 1) == 1 && (y & 1) == 1) ? 1.25 : 1;
                    vp[y * w + x] = (float) ((1 - 0.35 * r2 / r2c) * (1 + 0.007 * rnd.nextGaussian()) * ch);
                }
            }
            double a = rnd.nextDouble() * 2 * Math.PI;
            driftX = Math.cos(a) / 30.0;
            driftY = Math.sin(a) / 30.0;
        }

        /** Held still (on a wall, say): the hand barely moves it. */
        public void still() {
            shake = 0.03;
            turn = 0;
        }

        /** The next frame. */
        public ShortBuffer next() {
            n++;
            tx = keep * tx + shake * rnd.nextGaussian();
            ty = keep * ty + shake * rnd.nextGaussian();
            th = keep * th + turn * rnd.nextGaussian();
            gtx = tx + gyroNoise * rnd.nextGaussian() + driftX * n;
            gty = ty + gyroNoise * rnd.nextGaussian() + driftY * n;
            gth = th + 0.0001 * rnd.nextGaussian();
            java.util.Arrays.fill(extra, 0);
            double cs = Math.cos(th), sn = Math.sin(th);
            // the sky's gradient on the sensor: the sky's direction turned with the phone
            double ex = Math.cos(gradDir) * cs - Math.sin(gradDir) * sn, ey = Math.cos(gradDir) * sn + Math.sin(gradDir) * cs;
            double gk = grad / (w / 2.0);
            for (Thing t : things) {
                if (n < t.from || n >= t.to) continue;
                double su = t.u + t.du * n, sv = t.v + t.dv * n;
                double x = cs * (su - cx) - sn * (sv - cy) + cx + tx, y = sn * (su - cx) + cs * (sv - cy) + cy + ty;
                if (t.line) drawLine(x, y, t.du, t.dv, t.c, t.sigma, cs, sn, ex, ey, gk);
                else drawPoint(x, y, t.c, t.sigma, ex, ey, gk);
            }
            int start = rnd.nextInt(gauss.length), stride = 2 * rnd.nextInt(1 << 20) + 1, mask = gauss.length - 1;
            int k = start;
            double r2 = read * read;
            for (int y = 0; y < h; y++) {
                double g0 = 1 + gk * ((0 - cx - tx) * ex + (y - cy - ty) * ey);
                int o = y * w;
                for (int x = 0; x < w; x++, o++) {
                    double sky = level * (g0 + gk * x * ex);
                    double s = vp[o] * (sky + extra[o]);
                    double v = s + Math.sqrt(Math.max(0, s) / gain + r2) * gauss[k & mask];
                    k += stride;
                    int dn = (int) Math.round(64 + v);
                    frame[o] = (short) Math.max(0, Math.min(1023, dn));
                }
            }
            for (int[] hp : hot) {
                int o = hp[1] * w + hp[0];
                frame[o] = (short) Math.min(1023, frame[o] + hp[2]);
            }
            return ShortBuffer.wrap(frame);
        }

        /** The sky's level (DN) at a place on the sensor, without the pixels' own sensitivity. */
        double skyAt(double x, double y, double ex, double ey, double gk) {
            double r2 = (x - cx) * (x - cx) + (y - cy) * (y - cy);
            return level * (1 + gk * ((x - cx - tx) * ex + (y - cy - ty) * ey)) * (1 - 0.35 * r2 / (cx * cx + cy * cy));
        }

        /** A Gaussian point of light {@code c} pixels' worth of the sky round it, at (x, y) on the sensor. */
        void drawPoint(double x, double y, double c, double sigma, double ex, double ey, double gk) {
            double f = c * skyAt(x, y, ex, ey, gk) / (1 - 0.35 * ((x - cx) * (x - cx) + (y - cy) * (y - cy)) / (cx * cx + cy * cy));
            // (the lens darkens the point as much as the sky: vp has it per pixel)
            int r = (int) Math.ceil(5 * sigma);
            int x0 = (int) Math.round(x), y0 = (int) Math.round(y);
            double[] wx = new double[2 * r + 1], wy = new double[2 * r + 1];
            for (int i = -r; i <= r; i++) {
                wx[i + r] = phi((x0 + i + 0.5 - x) / sigma) - phi((x0 + i - 0.5 - x) / sigma);
                wy[i + r] = phi((y0 + i + 0.5 - y) / sigma) - phi((y0 + i - 0.5 - y) / sigma);
            }
            for (int j = -r; j <= r; j++) {
                int yy = y0 + j;
                if (yy < 0 || yy >= h) continue;
                for (int i = -r; i <= r; i++) {
                    int xx = x0 + i;
                    if (xx < 0 || xx >= w) continue;
                    double col = ((xx & 1) == 0 && (yy & 1) == 0) ? 1.4 : ((xx & 1) == 1 && (yy & 1) == 1) ? 0.6 : 1;
                    extra[yy * w + xx] += (float) (f * wx[i + r] * wy[j + r] * col);
                }
            }
        }

        /** A line through (x, y) on the sensor along the sky's (du, dv), {@code share} of the sky at its middle, {@code sigma} px wide. */
        void drawLine(double x, double y, double du, double dv, double share, double sigma, double cs, double sn, double ex, double ey, double gk) {
            double len = Math.hypot(du, dv);
            double lx = (cs * du - sn * dv) / len, ly = (sn * du + cs * dv) / len;
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    double d = (xx - x) * ly - (yy - y) * lx;
                    if (Math.abs(d) > 5 * sigma) continue;
                    extra[yy * w + xx] += (float) (share * level * (1 + gk * ((xx - cx - tx) * ex + (yy - cy - ty) * ey)) * Math.exp(-d * d / (2 * sigma * sigma)));
                }
            }
        }

        /** The gyro's map for this frame: the stack's superpixels (the first frame's sky) to this frame's. */
        double[] stackToFrame() {
            double cs = Math.cos(gth), sn = Math.sin(gth);
            double ax = 0.5 - cx, ay = 0.5 - cy;
            double bx = (cs * ax - sn * ay + cx + gtx - 0.5) / 2, by = (sn * ax + cs * ay + cy + gty - 0.5) / 2;
            return new double[]{cs, -sn, bx, sn, cs, by, 0, 0, 1};
        }

        /** Where a still point of the sky (px of the first frame) is in the stack at frame {@code at} (superpixels): the gyro's drift moves it. */
        double[] inStack(double u, double v, double at) {
            return new double[]{DayStack.superOf(u - driftX * at), DayStack.superOf(v - driftY * at)};
        }
    }

    static double phi(double z) {
        return 0.5 * (1 + erf(z / Math.sqrt(2)));
    }

    /** Abramowitz and Stegun 7.1.26 (to 1.5e-7). */
    static double erf(double x) {
        double t = 1 / (1 + 0.3275911 * Math.abs(x));
        double y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
        return x >= 0 ? y : -y;
    }

    /** A run: frames until found (or {@code max}); the stack's result. */
    static final class Run {
        DayStack.Result res;
        int foundAt = -1;
        double errPx = Double.NaN;
        String log = "";
    }

    static Run run(Sky5x sky, DayStack st, int max, Thing truth) {
        Run r = new Run();
        StringBuilder log = new StringBuilder();
        int chunks = 0;
        for (int f = 0; f < max; f++) {
            ShortBuffer b = sky.next();
            DayStack.Result res = st.add(b, Sky5x.W, sky.stackToFrame());
            if (res.chunks != chunks) {
                chunks = res.chunks;
                String own = "";
                if (truth != null) {
                    // the drawn target's own strength in this chunk's stack: the matched filter's best right round where it is
                    double mid = res.frames - st.result().chunk / 2.0;
                    double[] at = sky.inStack(truth.u + truth.du * mid, truth.v + truth.dv * mid, mid);
                    own = String.format(Locale.US, "; the target itself %.1f", filtered(st, at[0], at[1]));
                }
                log.append(String.format(Locale.US, "      chunk %d (%d frames): %s; best near %.1f%s%s%n", chunks, res.frames, res.why, res.bestNear,
                        res.still ? "; too still" : "", own));
            }
            if (res.found && r.foundAt < 0) {
                r.foundAt = res.frames;
                if (truth != null) {
                    double[] at = sky.inStack(truth.u + truth.du * res.atFrame, truth.v + truth.dv * res.atFrame, res.atFrame);
                    r.errPx = 2 * Math.hypot(res.x - at[0], res.y - at[1]);
                }
                break;
            }
        }
        r.res = st.result();
        r.log = log.toString();
        return r;
    }

    /** The last chunk's stack through the matched filter (its four half-superpixel steps), the best within a superpixel of (x, y). */
    static double filtered(DayStack st, double x, double y) {
        float[] z = st.closeUp(x, y, 8);
        if (z == null) return Double.NaN;
        double best = Double.NEGATIVE_INFINITY;
        int[] w2 = {1, 2, 1, 0}, w3 = {1, 3, 3, 1};
        double[] noise = {DayStack.KERNEL_NOISE, DayStack.NOISE_HALF, DayStack.NOISE_BOTH};
        // (closeUp puts (x, y) at index 4: look from a superpixel before it to one after)
        for (int j = 3; j <= 5; j++) {
            for (int i = 3; i <= 5; i++) {
                for (int ph = 0; ph < 4; ph++) {
                    int a = ph & 1, b = ph >> 1;
                    int[] wx = a == 0 ? w2 : w3, wy = b == 0 ? w2 : w3;
                    double acc = 0;
                    for (int dy = 0; dy < 4; dy++) for (int dx = 0; dx < 4; dx++) acc += wy[dy] * wx[dx] * z[(j - 1 + dy) * 8 + i - 1 + dx];
                    best = Math.max(best, acc / ((a == 0 ? 4 : 8) * (b == 0 ? 4 : 8)) / noise[a + b]);
                }
            }
        }
        return best;
    }

    static DayStack stackFor(Sky5x sky, double predU, double predV, double cPred, double framesPred, double nearDeg) {
        DayStack st = new DayStack(Sky5x.W, Sky5x.H, sky.spec);
        st.setChunk(DayStack.chunkFor(framesPred));
        st.setPrediction(DayStack.superOf(predU), DayStack.superOf(predV), 3600 / (2 * DayGuide.ARCSEC_PX), nearDeg, cPred);
        return st;
    }

    /** A target of contrast {@code c} and radius {@code radiusPx} drawn {@code offPx} from where it's predicted: found where drawn, about when promised? */
    /**
     * A target of contrast {@code c} and radius {@code radiusPx} drawn ({@code offX}, {@code offY}) px from where it's
     * predicted: found where drawn, as bright as drawn, and within {@code allow} times the time the screen promises (and
     * a chunk to spare)?
     */
    static void target(String what, long seed, double c, double radiusPx, double offX, double offY, double allow) {
        Sky5x sky = new Sky5x(seed, DayGuide.NE_REF);
        double sigma = Math.sqrt(DayGuide.PSF_SIGMA * DayGuide.PSF_SIGMA + radiusPx * radiusPx / 4);
        double u = sky.cx + 0.37 - offX / 2, v = sky.cy - 0.21 - offY / 2;
        Thing t = Thing.point(u, v, c, sigma);
        sky.things.add(t);
        double predicted = DayGuide.frames(c, DayGuide.NE_REF, radiusPx);
        int chunk = DayStack.chunkFor(predicted), promised = (int) Math.round(DayStack.holdFrames(predicted));
        int limit = (int) Math.round(allow * promised) + chunk;
        DayStack st = stackFor(sky, u + offX, v + offY, c, predicted, 12);
        Run r = run(sky, st, limit, t);
        System.out.print(r.log);
        check(what + ": found within 2 px of where it was drawn", r.foundAt > 0 && r.errPx <= 2, r.foundAt > 0 ? String.format(Locale.US,
                "%.2f px off, after %d frames (%s; promised %s), c %.2f (drawn %.2f)", r.errPx, r.foundAt, DayGuide.holdWords(r.foundAt / 30.0),
                DayGuide.holdWords(promised / 30.0), r.res.c, c) : "not found: " + r.res.why);
        if (r.foundAt > 0) {
            // how sure one chunk got of it, against the guide's sums with the stack's efficiency
            double measured = r.res.snr;
            double simFrames = Math.max(1, chunk * (DayGuide.SURE / measured) * (DayGuide.SURE / measured)), guide = Math.max(1, DayStack.stackFrames(predicted));
            check(what + ": the frames to be sure as the guide works them out (with the stack's efficiency), to a factor of 2",
                    simFrames < 2 * guide && simFrames > guide / 2, String.format(Locale.US, "%.1f times the grain in %d frames: %.0f frames to 7 (guide %.0f, perfect sums %.1f)",
                            measured, chunk, simFrames, DayStack.stackFrames(predicted), predicted));
            // (a faint find reads a little bright: it's found in the chunks where the grain happened to add to it)
            check(what + ": its brightness measured to 60%", r.res.c > c / 1.6 && r.res.c < c * 1.6, String.format(Locale.US, "c %.2f (drawn %.2f)", r.res.c, c));
            if (offX != 0 || offY != 0) {
                double fixDeg = Math.hypot(r.res.x - DayStack.superOf(u + offX), r.res.y - DayStack.superOf(v + offY)) / (3600 / (2 * DayGuide.ARCSEC_PX));
                double drawn = Math.hypot(offX, offY) * DayGuide.ARCSEC_PX / 3600;
                check(what + ": the compass's error measured to 0.05°", Math.abs(fixDeg - drawn) < 0.05,
                        String.format(Locale.US, "%.2f° (drawn %.2f°)", fixDeg, drawn));
            }
            check(what + (allow > 1 ? String.format(Locale.US, ": found within %.0f times the promised time", allow) : ": found within the promised time")
                    + " (or a chunk more)", r.foundAt <= limit, r.foundAt + " frames, promised " + promised);
        }
    }

    /** Nothing that should be found: not found in {@code frames}. */
    static Run nothing(String what, Sky5x sky, double cPred, double framesPred, int frames, String extra) {
        DayStack st = stackFor(sky, sky.cx + 40, sky.cy - 30, cPred, framesPred, 12);
        Run r = run(sky, st, frames, null);
        System.out.print(r.log.length() > 2000 ? r.log.substring(r.log.length() - 2000) : r.log);
        double strongest = 0;
        for (DayStack.Candidate c : r.res.last) strongest = Math.max(strongest, c.snr);
        check(what, !r.res.found, String.format(Locale.US, "%d frames, %d chunks; %s%s", r.res.frames, r.res.chunks,
                r.res.found ? "found: " + r.res.why : "last: " + r.res.why, extra));
        return r;
    }

    /** The gyro's turns into the stack's map: a point fixed in the sky lands where the turned camera sees it. */
    static void turns() {
        System.out.println("== the phone's turns and the sky's into the stack's map");
        double f = 206264.8 / DayGuide.ARCSEC_PX, cx = 1023.5, cy = 767.5;
        double[] c0 = com.brandon.nightsky.processing.SkyWindow.cameraToEnu(com.brandon.nightsky.processing.Rot.fromRotVec(0.3, -0.2, 1.1), 90);
        // the hand turns the phone 0.4° one way and 0.25° another, and twists it 1°
        double[] ck = com.brandon.nightsky.processing.Rot.mul(c0, com.brandon.nightsky.processing.Rot.fromRotVec(Math.toRadians(0.25), Math.toRadians(0.4),
                Math.toRadians(1)));
        double[] sky = DayStack.skyTurn(LAT, 20);
        double[] h = DayStack.turnMap(c0, ck, sky, f, cx, cy);
        double worst = 0;
        for (double[] s : new double[][]{{100, 80}, {511, 383}, {900, 700}}) {
            double[] d0 = com.brandon.nightsky.processing.Rot.mulVec(c0, DayStack.ray(DayStack.rawOf(s[0]), DayStack.rawOf(s[1]), f, cx, cy));
            double[] dk = com.brandon.nightsky.processing.Rot.mulVec(sky, d0);
            double[] px = DayStack.pixel(com.brandon.nightsky.processing.Rot.mulVec(com.brandon.nightsky.processing.Rot.transpose(ck), dk), f, cx, cy);
            double[] m = DayStack.map(h, s[0], s[1]);
            worst = Math.max(worst, Math.hypot(m[0] - DayStack.superOf(px[0]), m[1] - DayStack.superOf(px[1])));
        }
        check("a point fixed in the sky lands where the turned, twisted camera sees it 20 seconds later", worst < 0.01,
                String.format(Locale.US, "worst %.4f superpixels", worst));
        double[] sp = DayStack.map(DayStack.turnMap(c0, c0, sky, f, cx, cy), 511, 383);
        double moved = Math.hypot(sp[0] - 511, sp[1] - 383) * 2 * DayGuide.ARCSEC_PX;
        check("the sky turns 15 arcseconds a second at most (less away from the celestial equator)", moved > 0 && moved <= 20 * 15.05,
                String.format(Locale.US, "%.0f\" in 20 seconds", moved));
    }

    static void stacker() {
        turns();
        System.out.println("== the stacker on a simulated 5x (1024 x 768 of the sensor, 600 electrons of sky)");
        long t0 = System.currentTimeMillis();
        check("a chunk a second, or two seconds at least, five at most: two or three times the perfect sums' frames", DayStack.chunkFor(1) == 30
                && DayStack.chunkFor(8.5) == 30 && DayStack.chunkFor(15) == 60 && DayStack.chunkFor(50) == 131 && DayStack.chunkFor(1e6) == 150
                && DayStack.chunkFor(Double.NaN) == 150, DayStack.chunkFor(8.5) + ", " + DayStack.chunkFor(15) + ", " + DayStack.chunkFor(50));
        target("Jupiter (c 0.6, a 1.3 px disk)", 11, 0.6, 1.3, 0, 0, 1);
        target("Venus-bright (c 5, one frame's worth)", 12, 5, 1.0, 0, 0, 1);
        target("Sirius (c 0.3), the compass 1.5° out", 14, 0.3, 0, 337, 0, 1);
        target("Mars in a deep blue sky (c 0.18)", 13, 0.18, 0.3, 0, 0, 1);
        // the faintest the guide offers (about 100 frames' worth): each 5-second chunk only just sure, so give it longer
        target("Mars in a paler sky (c 0.15)", 15, 0.15, 0.3, 0, 0, 2);
        // an empty sky with a steep gradient: nothing
        Sky5x blank = new Sky5x(21, DayGuide.NE_REF);
        blank.grad = 0.6;
        nothing("an empty sky, a steep gradient, 1,000 frames as for Jupiter: nothing", blank, 0.6, 8.5, 1000, "");
        Sky5x blank2 = new Sky5x(22, DayGuide.NE_REF);
        blank2.grad = 0.6;
        nothing("the same, 600 frames in five-second chunks as for a faint star: nothing", blank2, 0.1, 300, 600, "");
        // hot pixels, fixed on the sensor: smeared away when the phone moves; when it's held still they'd look like stars, so nothing is sure
        Sky5x hot = new Sky5x(31, DayGuide.NE_REF);
        addHot(hot);
        nothing("hot pixels, the phone in the hand: nothing", hot, 0.6, 8.5, 300, "");
        Sky5x hotStill = new Sky5x(32, DayGuide.NE_REF);
        addHot(hotStill);
        hotStill.still();
        Run rs = nothing("hot pixels, the phone held still: nothing taken for the target", hotStill, 0.6, 8.5, 300, "");
        check("... and the screen told the phone is too still to tell", rs.res.still, rs.res.why);
        // a plane (a bright point crossing in a second) and its contrail (a faint line left in the sky)
        Sky5x plane = new Sky5x(41, DayGuide.NE_REF);
        Thing p = Thing.point(plane.cx - 330, plane.cy - 120, 5, 1.2);
        p.du = 10;
        p.dv = 3.6;
        p.from = 20;
        p.to = 85;
        plane.things.add(p);
        Thing trail = new Thing();
        trail.line = true;
        trail.u = p.u;
        trail.v = p.v;
        trail.du = 1e-9 * p.du;
        trail.dv = 1e-9 * p.dv;
        trail.c = 0.03;
        trail.sigma = 1.5;
        trail.from = 40;
        plane.things.add(trail);
        nothing("a plane crossing in a second and its contrail staying: nothing", plane, 0.6, 8.5, 300, "");
        // a bird: an 8 px blob crossing at 100 px a second
        Sky5x bird = new Sky5x(51, DayGuide.NE_REF);
        Thing b = Thing.point(bird.cx - 200, bird.cy + 60, 3, 3.4);
        b.du = 100 / 30.0;
        b.dv = -1;
        bird.things.add(b);
        nothing("a bird crossing at 100 px a second: nothing", bird, 0.6, 8.5, 240, "");
        // a balloon: a Jupiter-bright point drifting 3 px a second, the same way as the gyro's drift (the hardest case: it seems to creep only 2 px a second)
        Sky5x balloon = new Sky5x(61, DayGuide.NE_REF);
        Thing bl = Thing.point(balloon.cx + 30, balloon.cy - 20, 0.6, 1.3);
        double dl = Math.hypot(balloon.driftX, balloon.driftY);
        bl.du = 3 / 30.0 * balloon.driftX / dl;
        bl.dv = 3 / 30.0 * balloon.driftY / dl;
        balloon.things.add(bl);
        nothing("a balloon drifting 3 px a second: nothing (a light that moved)", balloon, 0.6, 8.5, 300, "");
        System.out.println(String.format(Locale.US, "  (the stacker's runs took %.0f s)", (System.currentTimeMillis() - t0) / 1000.0));
    }

    /** Forty hot pixels, from barely there to 30% of the range, some of them near where the target is looked for. */
    static void addHot(Sky5x sky) {
        Random r = new Random(7);
        for (int i = 0; i < 40; i++) {
            int x = i < 8 ? (int) sky.cx + 40 + r.nextInt(60) - 30 : 20 + r.nextInt(Sky5x.W - 40);
            int y = i < 8 ? (int) sky.cy - 30 + r.nextInt(60) - 30 : 20 + r.nextInt(Sky5x.H - 40);
            int dn = i % 4 == 0 ? 3 : i % 4 == 1 ? 30 : i % 4 == 2 ? 100 : 300;
            sky.hot.add(new int[]{x, y, dn});
        }
    }
}
