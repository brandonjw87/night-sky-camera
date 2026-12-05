package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.SnowLook;
import com.brandon.nightsky.processing.Snowflakes;

import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Snowflake Catcher (3.9), checked. Nakaya's diagram: what grows at each temperature and dampness (plates near 0
 * °C, needles at -5 °C, columns at -8 °C, the six-armed stars at -15 °C in soaking cloud, plates again colder,
 * rosettes in the cold), and the air's humidity over ice (at -15 °C air saturated over water is 16% over ice). The
 * forecast read from Open-Meteo's answer: when the snow comes, and where in the cloud it grows. Then pictures of each
 * kind of crystal on a dark glove ({@link SnowSim}: drawn as the macro camera sees it, turned at random, blurred a
 * little, noisy), measured by {@link SnowLook}: found, its size, six arms on the stars, long and thin for columns and
 * needles, solid for plates, frosted for graupel; and {@link Snowflakes#guess} with the weather it grew in, which
 * must put the right kind among its three. Nothing on the glove, a blurred picture, a flake off the edge: said so.
 * <p>
 * Usage: java com.brandon.nightsky.sim.SnowTest
 */
public final class SnowTest {
    static int failed;
    static final double MM_PX = 0.015;
    static final int SIDE = 512;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static String f(String fmt, Object... a) {
        return String.format(Locale.US, fmt, a);
    }

    public static void main(String[] args) {
        diagram();
        forecast();
        pictures();
        refusals();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------

    static void diagram() {
        System.out.println("== Nakaya's diagram");
        Snowflakes.Damp wet = Snowflakes.Damp.HIGH;
        check("-2 °C: plates", Snowflakes.habit(-2, wet).contains("plates"), Snowflakes.habit(-2, wet));
        check("-5 °C: needles", Snowflakes.habit(-5, wet).contains("needles"), Snowflakes.habit(-5, wet));
        check("-8 °C: columns", Snowflakes.habit(-8, wet).contains("columns"), Snowflakes.habit(-8, wet));
        check("-15 °C in soaking cloud: the six-armed stars", Snowflakes.habit(-15, wet).contains("six-armed stars"), Snowflakes.habit(-15, wet));
        check("  in drier air there: plates", Snowflakes.habit(-15, Snowflakes.Damp.LOW).contains("plates"), Snowflakes.habit(-15, Snowflakes.Damp.LOW));
        check("-19 °C: plates again", Snowflakes.habit(-19, wet).contains("plates"), Snowflakes.habit(-19, wet));
        check("-30 °C: rosettes", Snowflakes.habit(-30, wet).contains("rosettes"), Snowflakes.habit(-30, wet));
        check("above freezing: nothing grows", Snowflakes.habit(1, wet).isEmpty() && Snowflakes.Band.of(1) == null, "");
        double ice = Snowflakes.rhIce(-15, 100), ice5 = Snowflakes.rhIce(-5, 100);
        check("air saturated over water at -15 °C is 16% over ice, at -5 °C 5%", Math.abs(ice - 115.9) < 1.5 && Math.abs(ice5 - 105.0) < 1,
                f("%.1f%%, %.1f%%", ice, ice5));
        check("too dry over ice: no growth", Snowflakes.damp(-15, 80) == Snowflakes.Damp.DRY && Snowflakes.damp(-15, 99) == Snowflakes.Damp.HIGH,
                Snowflakes.damp(-15, 80) + ", " + Snowflakes.damp(-15, 99));
    }

    // ------------------------------------------------------------------------------------------------

    /** A day of Open-Meteo's hourly answer from {@code t0} (unix s): snow from hour {@code from} to {@code to} (cm an hour), and one profile every hour. */
    static String json(long t0, int from, int to, int code, double[] temps, double[] rhs) {
        StringBuilder sb = new StringBuilder("{\"elevation\":150,\"hourly\":{\"time\":[");
        for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(t0 + 3600L * i);
        sb.append("],\"temperature_2m\":[");
        for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(temps[0] + 1);
        sb.append("],\"snowfall\":[");
        for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(i > from && i <= to + 1 ? "0.6" : "0.0");
        sb.append("],\"weather_code\":[");
        for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(i >= from && i <= to ? code : 3);
        sb.append("],\"freezing_level_height\":[");
        for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append("0");
        int[] lv = Snowflakes.LEVELS;
        double[] hm = {110, 760, 1460, 2950, 4100, 5450};
        for (int k = 0; k < lv.length; k++) {
            sb.append("],\"temperature_").append(lv[k]).append("hPa\":[");
            for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(temps[k]);
            sb.append("],\"relative_humidity_").append(lv[k]).append("hPa\":[");
            for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(rhs[k]);
            sb.append("],\"geopotential_height_").append(lv[k]).append("hPa\":[");
            for (int i = 0; i < 24; i++) sb.append(i > 0 ? "," : "").append(hm[k]);
        }
        sb.append("]}}");
        return sb.toString();
    }

    /** Profiles (1000 to 500 hPa): the stars' cloud, the columns', the warm plates', the cold rosettes'. */
    static final double[][] STARS = {{-1, -5, -9, -15, -21, -30}, {92, 97, 99, 100, 85, 50}};
    static final double[][] COLUMNS = {{-1, -4, -7, -9, -14, -24}, {95, 99, 100, 99, 60, 40}};
    static final double[][] WARM = {{0, -1.5, -3, -6, -12, -22}, {97, 100, 100, 70, 40, 30}};
    static final double[][] COLD = {{-14, -18, -24, -32, -38, -45}, {80, 90, 100, 100, 90, 60}};

    static Snowflakes.Weather weather(double[][] p, long now) {
        return Snowflakes.fromOpenMeteo(json(now / 1000 - 1800, 0, 6, 73, p[0], p[1]), now);
    }

    static void forecast() {
        System.out.println("== the forecast");
        TimeZone tz = TimeZone.getTimeZone("America/New_York");
        long now = MoonshotTest.utc(2026, 12, 15, 17, 0);
        Snowflakes.Weather w = weather(STARS, now);
        check("snow now read from the forecast, until it stops", w != null && w.snow() && w.snowNow && w.snowToMs > now && w.snowCm > 3,
                w == null ? "none" : f("%.1f cm", w.snowCm));
        Snowflakes.Growth g = Snowflakes.growth(w);
        check("  the cloud found, its crystals growing at about -15 °C in soaking air", g.cloud && g.starZone && g.starZoneWet && Math.abs(g.growC + 15) < 2.5,
                f("%.1f °C, %.0f m up", g.growC, g.growM));
        String words = Snowflakes.weatherWords(w, tz);
        System.out.println("    " + words);
        check("  and said: the classic stars", words.startsWith("Snow now") && words.contains("six-armed stars"), words);
        String later = Snowflakes.weatherWords(Snowflakes.fromOpenMeteo(json(now / 1000 - 1800, 8, 12, 73, COLUMNS[0], COLUMNS[1]), now), tz);
        System.out.println("    " + later);
        check("snow later, in a cloud at -8 °C: from what time, and columns or needles", later.startsWith("Snow") && later.contains("from")
                && (later.contains("columns") || later.contains("needles")), later);
        String none = Snowflakes.weatherWords(Snowflakes.fromOpenMeteo(json(now / 1000 - 1800, 30, 30, 3, WARM[0], WARM[1]), now), tz);
        check("no snow coming: said so", none.equals("No snow in the forecast."), none);
        check("no forecast: nothing said", Snowflakes.weatherWords(null, tz).isEmpty() && Snowflakes.fromOpenMeteo("{}", now) == null, "");
    }

    // ------------------------------------------------------------------------------------------------

    /** {kind, size (mm), the weather it grows in}. */
    static final Object[][] KINDS = {
            {"dendrite", 3.0, STARS}, {"fern", 4.0, STARS}, {"stellarplate", 2.2, STARS}, {"twelve", 2.5, STARS},
            {"sectored", 2.0, STARS}, {"plate", 1.2, WARM}, {"triangle", 1.0, WARM}, {"column", 0.7, COLUMNS},
            {"needle", 1.8, COLUMNS}, {"capped", 1.0, COLUMNS}, {"rosette", 1.2, COLD}, {"graupel", 2.0, STARS}, {"aggregate", 5.0, WARM}};

    static void pictures() {
        System.out.println("== crystals on a dark glove, measured and named");
        long now = MoonshotTest.utc(2026, 12, 15, 17, 0);
        int found = 0, sized = 0, top3 = 0, first = 0, n = KINDS.length;
        int starsSix = 0, stars = 0, longOk = 0, longs = 0, solidOk = 0, solids = 0;
        StringBuilder missed = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String kind = (String) KINDS[i][0];
            double size = (Double) KINDS[i][1];
            Snowflakes.Weather w = weather((double[][]) KINDS[i][2], now);
            if ("graupel".equals(kind)) w.showers = true;
            SnowSim.Shot s = SnowSim.shot(kind, size, MM_PX, i % 2 == 0 ? SnowSim.Cloth.KNIT : SnowSim.Cloth.FELT, SIDE, SIDE, 100 + i, 0.8,
                    "graupel".equals(kind) ? 1 : 0);
            SnowLook.Look l = SnowLook.measure(s.argb, s.w, s.h, MM_PX);
            List<Snowflakes.Guess> g = Snowflakes.guess(l, w);
            StringBuilder gs = new StringBuilder();
            int rank = -1;
            for (int k = 0; k < g.size() && k < 3; k++) {
                gs.append(k > 0 ? ", " : "").append(g.get(k).kind.id).append(f(" %.1f", g.get(k).points));
                if (g.get(k).kind.id.equals(kind)) rank = k;
            }
            System.out.println(f("    %-12s %s | %s | %s", kind, l.found ? f("%.2f mm, %d arms, six-fold %.2f, solid %.2f, aspect %.1f, branching %.1f",
                    l.sizeMm, l.arms, l.sixfold, l.solidity, l.aspect, l.branching) : l.why, Snowflakes.lookWords(l, true), gs));
            if (!l.found) {
                missed.append(kind).append(' ');
                continue;
            }
            found++;
            // against the drawn crystal's own tip-to-tip size (the drawing's size is the kind's nominal one)
            double truth = feret(s.truth, s.w, s.h) * MM_PX;
            if (Math.abs(l.sizeMm / truth - 1) < 0.1) sized++;
            else System.out.println(f("    %s: %.2f mm measured, %.2f mm drawn", kind, l.sizeMm, truth));
            if (rank >= 0) top3++;
            if (rank == 0) first++;
            if (kind.equals("dendrite") || kind.equals("fern") || kind.equals("stellarplate")) {
                stars++;
                if (l.arms == 6 && l.sixfold > 0.25) starsSix++;
            }
            if (kind.equals("column") || kind.equals("needle")) {
                longs++;
                if (l.aspect > 2) longOk++;
            }
            if (kind.equals("plate") || kind.equals("graupel")) {
                solids++;
                if (l.solidity > 0.85) solidOk++;
            }
        }
        check("crystals found on the glove", found >= n - 1, f("%d of %d%s", found, n, missed.length() > 0 ? ", missed: " + missed.toString().trim() : ""));
        check("  their size tip to tip within 10%", sized >= found - 1, f("%d of %d", sized, found));
        check("  the six-armed stars: six arms, six-fold (shapes that aren't score nought)", starsSix == stars, f("%d of %d", starsSix, stars));
        check("  columns and needles: long and thin", longOk == longs, f("%d of %d", longOk, longs));
        check("  plates and graupel: solid", solidOk == solids, f("%d of %d", solidOk, solids));
        check("  the right kind among the three guesses (with the weather it grew in)", top3 >= found - 2, f("%d of %d", top3, found));
        check("  and first for most", first >= found / 2, f("%d of %d", first, found));
    }

    /** The longest extent of a mask (px): its widest over 180 directions. */
    static double feret(boolean[] m, int w, int h) {
        double best = 0;
        for (int a = 0; a < 180; a++) {
            double c = Math.cos(Math.toRadians(a)), sn = Math.sin(Math.toRadians(a)), lo = 1e9, hi = -1e9;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (!m[y * w + x]) continue;
                    double p = x * c + y * sn;
                    lo = Math.min(lo, p);
                    hi = Math.max(hi, p);
                }
            }
            best = Math.max(best, hi - lo + 1);
        }
        return best;
    }

    static void refusals() {
        System.out.println("== what the screen asks for");
        SnowSim.Shot glove = SnowSim.shot(null, 0, MM_PX, SnowSim.Cloth.KNIT, SIDE, SIDE, 7, 0.8, 0);
        SnowLook.Look l = SnowLook.measure(glove.argb, glove.w, glove.h, MM_PX);
        check("nothing on the glove: no flake, and how to catch one", !l.found && l.status == SnowLook.Status.NOTHING, l.why);
        SnowSim.Shot soft = SnowSim.shot("dendrite", 3, MM_PX, SnowSim.Cloth.FELT, SIDE, SIDE, 8, 9, 0);
        SnowLook.Look b = SnowLook.measure(soft.argb, soft.w, soft.h, MM_PX);
        check("out of focus: not measured, and how far to hold it", !b.found && (b.status == SnowLook.Status.BLURRED || b.status == SnowLook.Status.NOTHING), b.why);
        SnowSim.Shot big = SnowSim.shot("dendrite", 9, MM_PX, SnowSim.Cloth.KNIT, SIDE, SIDE, 9, 0.8, 0);
        SnowLook.Look c = SnowLook.measure(big.argb, big.w, big.h, MM_PX);
        check("a flake bigger than the picture: not measured, move it to the middle", !c.found && c.status == SnowLook.Status.CUT, c.why);
    }
}
