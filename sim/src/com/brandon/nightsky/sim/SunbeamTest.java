package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.DayHunt;
import com.brandon.nightsky.processing.GoodNow;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.QuestSky;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Sunbeams;
import com.brandon.nightsky.processing.TradingCards;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * The Sunbeam Finder and "Good right now" (3.12), off the phone. Rays drawn on great circles through the Sun 3.1° below
 * the horizon (azimuth 250°), two points on each between heights 5° and 40°, the finger's 0.3° of wobble: where they
 * meet against the Sun, in one scene and in a thousand; the same on the far side of the sky, meeting at the point
 * opposite the Sun; a pair worked by hand (a circle through the Sun and the zenith, one through the Sun and the horizon
 * at 230°: they cross exactly at the Sun); the refusals (two rays, random great circles, rays along one line, a meeting
 * point 40° from the Sun); the verdict's words as the research has them, judged on the height alone and on the whole
 * place; the air's bending; the drawn lines; the cards, the Day set and the Parallel Light badge. Then the Day tab's chips
 * on 15 January 2027 at 40° N 75° W, the Sun's height and the sunset checked against NOAA's solar calculator worked
 * here: clear at 12:30 PM (Measure the Earth first, the Sun 28.7° up), 4:40 PM (the Sunset Lab), 60% high cloud (the
 * Halo Hunter), snow, sunny showers, broken cloud low and after sunset (sunbeams), after dark, no forecast, overcast; and
 * Venus and the Moon in agreement with the Hunt tab's "Right now" line through all of January.
 * <p>
 * Usage: SunbeamTest
 */
public final class SunbeamTest {
    static int failed, passed;
    static final double DEG = Math.PI / 180;
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The Sun as the research puts it: 3.1° below the horizon at azimuth 250°. */
    static final double[] S = HaloOptics.enu(-3.1, 250);

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (ok) passed++;
        else failed++;
    }

    public static void main(String[] args) throws Exception {
        meeting();
        antisolar();
        byHand();
        refusals();
        words();
        air();
        drawn();
        cards();
        goodNow();
        agreement();
        System.out.println(String.format(Locale.US, "==== %d passed, %d failed", passed, failed));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------
    // where the rays meet

    static void meeting() {
        System.out.println("== rays to the Sun 3.1° below the horizon at azimuth 250° (6 rays, heights 5-40°, each end wobbling 0.3°)");
        Random rnd = new Random(312);
        List<Sunbeams.Ray> rays = scene(S, 6, 5, 40, 0.3, 70, rnd);
        Sunbeams.Verdict v = Sunbeams.judge(rays, S, false);
        double off = v.meet == null ? 99 : Sunbeams.angle(v.meet.r, S);
        check("they meet within 0.5° of the Sun, called crepuscular (rays to the Sun), with a give or take under 1°", v.ok() && !v.anti
                && off < 0.5 && v.meet.sigmaDeg < 1, String.format(Locale.US, "%.3f° off, height %.2f°, give or take %.2f°, rays %s long",
                off, v.meet.heightDeg(), v.meet.sigmaDeg, lengths(rays)));
        check("and found on the height alone: 'you found it'", v.found && v.words.contains("you found it"), v.words);

        // a thousand such scenes
        double[] offs = new double[1000], hoffs = new double[1000];
        int crep = 0, found = 0;
        for (int k = 0; k < offs.length; k++) {
            List<Sunbeams.Ray> r = scene(S, 6, 5, 40, 0.3, 70, rnd);
            Sunbeams.Verdict w = Sunbeams.judge(r, S, false);
            offs[k] = w.meet == null ? 99 : Sunbeams.angle(w.meet.r, S);
            hoffs[k] = w.meet == null ? 99 : Math.abs(w.meet.heightDeg() + 3.1);
            if (w.ok() && !w.anti) crep++;
            if (w.ok() && w.found) found++;
        }
        double[] so = offs.clone(), sh = hoffs.clone();
        Arrays.sort(so);
        Arrays.sort(sh);
        int within = 0;
        for (double o : offs) if (o < 0.5) within++;
        System.out.println(String.format(Locale.US, "    1,000 scenes: off the Sun median %.3f°, 95%% %.3f°, worst %.3f°, %d within 0.5°; in height median %.3f°, "
                + "95%% %.3f°", so[500], so[949], so[999], within, sh[500], sh[949]));
        check("in 1,000 such scenes: every one crepuscular, typically (the median) within 0.5° of the Sun, 95% within 1.5°", crep == offs.length
                && so[500] < 0.5 && so[949] < 1.5, String.format(Locale.US, "median %.3f°, 95%% %.3f°", so[500], so[949]));
        check("found on its height in at least 93% (an honest twice-the-give-or-take keeps 95%)", found >= 930, found + " found");
        // rays to a point 3° (and 5°) below the Sun are seldom (never) taken for it
        int fooled3 = 0, fooled5 = 0;
        for (int k = 0; k < 1000; k++) {
            Sunbeams.Verdict w3 = Sunbeams.judge(scene(HaloOptics.enu(-6.1, 250), 6, 5, 40, 0.3, 70, rnd), S, false);
            Sunbeams.Verdict w5 = Sunbeams.judge(scene(HaloOptics.enu(-8.1, 250), 6, 5, 40, 0.3, 70, rnd), S, false);
            if (w3.ok() && w3.found) fooled3++;
            if (w5.ok() && w5.found) fooled5++;
        }
        check("rays meeting 3° below the Sun taken for it in under 5% of 1,000, 5° below in under 1% (the tolerance is 1° to 3°)", fooled3 < 50
                && fooled5 < 10,
                fooled3 + " and " + fooled5 + " taken");
        // more rays, a surer meeting point; a sloppier finger, a less sure one
        double m3 = medianOff(S, 3, 0.3, rnd), m10 = medianOff(S, 10, 0.3, rnd), m10s = medianOff(S, 10, 1.0, rnd);
        check("more rays, nearer the Sun: 3 rays' median miss more than 10 rays'; 1° of wobble more than 0.3°", m3 > m10 && m10s > m10,
                String.format(Locale.US, "3 rays %.3f°, 10 rays %.3f°, 10 rays with 1° wobble %.3f°", m3, m10, m10s));
    }

    static void antisolar() {
        System.out.println("== rays across the sky to the point opposite the Sun (azimuth 70°, heights 5-30°)");
        double[] o = {-S[0], -S[1], -S[2]};
        Random rnd = new Random(1225);
        List<Sunbeams.Ray> rays = scene(o, 6, 5, 30, 0.3, 70, rnd);
        Sunbeams.Verdict v = Sunbeams.judge(rays, S, false);
        double off = v.meet == null ? 99 : Sunbeams.angle(v.meet.r, o);
        check("they meet within 0.5° of the point opposite the Sun, 3.1° up, called anticrepuscular", v.ok() && v.anti && off < 0.5
                && Math.abs(v.meet.heightDeg() - 3.1) < 0.5 && Math.abs(v.targetAltDeg - 3.1) < 1e-9, String.format(Locale.US,
                "%.3f° off, height %.2f°, azimuth %.1f°", off, v.meet.heightDeg(), v.meet.azDeg()));
        int anti = 0, within = 0;
        for (int k = 0; k < 500; k++) { // (the 1,000 scenes above, on the other side of the sky)
            Sunbeams.Verdict w = Sunbeams.judge(scene(o, 6, 5, 30, 0.3, 70, rnd), S, false);
            if (w.ok() && w.anti) anti++;
            if (w.meet != null && Sunbeams.angle(w.meet.r, o) < 0.5) within++;
        }
        check("in 500 such scenes: every one anticrepuscular, typically (more than half) within 0.5°", anti == 500 && within > 250,
                anti + " anti, " + within + " within 0.5°");
    }

    static void byHand() {
        System.out.println("== worked by hand: a circle through the Sun and the zenith, one through the Sun and the horizon at 230°");
        // the first is the vertical circle at azimuth 250°: any two points on it at azimuth 250°
        Sunbeams.Ray up = new Sunbeams.Ray(HaloOptics.enu(10, 250), HaloOptics.enu(30, 250));
        // the second: the great circle through S and Q = (0°, 230°), two points on it past S toward Q and beyond
        double[] q = HaloOptics.enu(0, 230);
        double[] t = unit(sub(q, scale(S, dot(q, S))));
        Sunbeams.Ray side = new Sunbeams.Ray(onCircle(S, t, 8), onCircle(S, t, 30));
        Sunbeams.Meet m = Sunbeams.meet(Arrays.asList(up, side));
        double off = m == null ? 99 : Sunbeams.angle(m.r, S);
        check("they cross exactly at the Sun (to a millionth of a degree), on the side the rays were drawn", m != null && off < 1e-6,
                String.format(Locale.US, "%.2e° off, height %.6f°, azimuth %.6f°", off, m == null ? 0 : m.heightDeg(), m == null ? 0 : m.azDeg()));
        check("each ray's plane holds the Sun: the vertical one's normal is horizontal, at right angles to azimuth 250°", up.normal() != null
                && Math.abs(up.normal()[2]) < 1e-12 && Math.abs(dot(up.normal(), HaloOptics.enu(0, 250))) < 1e-12
                && Math.abs(dot(side.normal(), S)) < 1e-12 && Math.abs(dot(side.normal(), q)) < 1e-12, "");
        Sunbeams.Verdict v = Sunbeams.judge(Arrays.asList(up, side), S, false);
        check("but two rays aren't enough for a verdict: \"Trace at least three rays.\"", !v.ok() && "Trace at least three rays.".equals(v.refusal), v.refusal);
        Sunbeams.Ray third = new Sunbeams.Ray(onCircle(S, unit(sub(HaloOptics.enu(0, 270), scale(S, dot(HaloOptics.enu(0, 270), S)))), 6),
                onCircle(S, unit(sub(HaloOptics.enu(0, 270), scale(S, dot(HaloOptics.enu(0, 270), S)))), 25));
        Sunbeams.Verdict v3 = Sunbeams.judge(Arrays.asList(up, side, third), S, false);
        check("a third through the horizon at 270°: found exactly, no give or take", v3.ok() && v3.found && v3.meet.sigmaDeg < 1e-6
                && Sunbeams.angle(v3.meet.r, S) < 1e-6, v3.words);
    }

    static void refusals() {
        System.out.println("== what isn't sunbeams");
        Random rnd = new Random(77);
        List<Sunbeams.Ray> five = randomCircles(5, rnd);
        Sunbeams.Verdict v = Sunbeams.judge(five, S, false);
        check("five random great circles: they don't meet in one place (give or take over 5°), refused, teaching", !v.ok()
                && v.refusal.equals("These lines don't meet in one place, and sunbeams always do. Contrails or cloud streets?")
                && v.meet.sigmaDeg > 5, String.format(Locale.US, "give or take %.1f°", v.meet.sigmaDeg));
        int refused = 0;
        double least = 1e9;
        for (int k = 0; k < 1000; k++) {
            Sunbeams.Verdict w = Sunbeams.judge(randomCircles(5, rnd), S, false);
            if (!w.ok()) refused++;
            if (w.meet != null) least = Math.min(least, w.meet.sigmaDeg);
        }
        check("in 1,000 sets of five random great circles, at least 99% refused", refused >= 990,
                String.format(Locale.US, "%d refused, the least give or take %.1f°", refused, least));

        // three pieces of one line: nowhere to meet
        Sunbeams.Ray a = new Sunbeams.Ray(HaloOptics.enu(10, 200), HaloOptics.enu(20, 205));
        double[] along = unit(cross(a.normal(), a.a));
        Sunbeams.Ray b = new Sunbeams.Ray(onCircle(a.a, along, 15), onCircle(a.a, along, 25)), c = new Sunbeams.Ray(onCircle(a.a, along, 30),
                onCircle(a.a, along, 38));
        Sunbeams.Verdict line = Sunbeams.judge(Arrays.asList(a, b, c), S, false);
        check("three pieces of one line: refused (side by side, they can't show where they meet)", !line.ok()
                && line.refusal.startsWith("These rays run side by side"),
                line.refusal + String.format(Locale.US, " (fixed to %.1f°)", line.meet.sureDeg));

        // a meeting point 40° from the Sun, and 40° from the point opposite it
        double[] up = upAt(S);
        double[] east = unit(cross(S, new double[]{0, 0, 1}));
        double[] tp = add(scale(up, Math.cos(60 * DEG)), scale(east, Math.sin(60 * DEG)));
        double[] p40 = onCircle(S, tp, 40);
        Sunbeams.Verdict far = Sunbeams.judge(scene(p40, 5, Math.max(5, hDeg(p40) + 4), hDeg(p40) + 30, 0.2, 60, rnd), S, false);
        check("rays meeting 40° from the Sun: \"They meet far from the Sun: not sunbeams.\"", !far.ok()
                && "They meet far from the Sun: not sunbeams.".equals(far.refusal) && Math.abs(far.offDeg - 40) < 2,
                String.format(Locale.US, "%.1f° from the Sun", far.offDeg));
        double[] o = {-S[0], -S[1], -S[2]};
        double[] po = onCircle(o, unit(add(scale(upAt(o), Math.cos(-50 * DEG)), scale(unit(cross(o, new double[]{0, 0, 1})), Math.sin(-50 * DEG)))), 40);
        Sunbeams.Verdict farO = Sunbeams.judge(scene(po, 5, Math.max(5, hDeg(po) + 4), hDeg(po) + 30, 0.2, 60, rnd), S, false);
        check("and 40° from the point opposite it: refused the same", !farO.ok() && "They meet far from the Sun: not sunbeams.".equals(farO.refusal),
                String.format(Locale.US, "%.1f° from the point opposite", farO.offDeg));
        double[] p20 = onCircle(S, tp, 20);
        Sunbeams.Verdict near = Sunbeams.judge(scene(p20, 5, Math.max(5, hDeg(p20) + 4), hDeg(p20) + 30, 0.1, 60, rnd), S, false);
        check("20° from the Sun: within 25°, so a verdict, but not found (10° off in height)", near.ok() && !near.found
                && near.words.contains("apart") && near.words.contains("Trace them again"), near.words);
    }

    // ------------------------------------------------------------------------------------------------
    // the words

    static void words() {
        System.out.println("== the verdict's words");
        Sunbeams.Verdict v = Sunbeams.judge(exact(HaloOptics.enu(-3.4, 250), 4), S, false);
        check("rays meeting 3.4° below the horizon, the Sun 3.1° below, no Sun lock: the research's words, and the compass's caveat",
                v.found && v.words.startsWith("Your rays meet 3.4° below the horizon. The Sun is 3.1° below it there right now: you found it!")
                        && v.words.contains("The compass may be a few degrees out, so only the heights were compared."), v.words);
        double[] o = {-S[0], -S[1], -S[2]};
        Sunbeams.Verdict a = Sunbeams.judge(exact(o, 4), S, false);
        check("rays meeting exactly opposite: 3.1° above the eastern horizon, the parallel beams like a long straight road", a.found && a.anti
                && a.words.startsWith("They meet 3.1° above the horizon in the east: exactly opposite the Sun, which is 3.1° down in the west. "
                + "The beams are parallel; they only look as if they fan out, like a long straight road."), a.words);
        // judged on the whole place: 0.5° off in azimuth
        Sunbeams.Verdict l = Sunbeams.judge(exact(HaloOptics.enu(-3.1, 250.5), 4), S, true);
        check("with a Sun lock, 0.5° off: found on the whole place, no caveat", l.found && l.locked && Math.abs(l.offDeg - 0.5) < 0.01
                && l.words.startsWith("Your rays meet 3.1° below the horizon, 0.5° from where the Sun is right now (3.1° below the horizon in the "
                + "west): you found it!") && !l.words.contains("compass"), l.words);
        // a compass 9° out: the height is right, the direction isn't
        Sunbeams.Verdict c9 = Sunbeams.judge(exact(HaloOptics.enu(-3.1, 259), 4), S, false), c9l = Sunbeams.judge(exact(HaloOptics.enu(-3.1, 259), 4), S, true);
        check("rays meeting at the right height 9° along the horizon: found on the height alone, not on the whole place", c9.found && !c9l.found
                && c9l.words.contains("Close!") && Math.abs(c9l.offDeg - 9) < 0.1, c9l.words);
        Sunbeams.Verdict low = Sunbeams.judge(exact(HaloOptics.enu(-6.2, 250), 4), S, false);
        check("rays meeting 6.2° below: not found, how far apart, try again", !low.found && low.words.startsWith("Your rays meet 6.2° below the horizon, "
                + "but the Sun is 3.1° below the horizon: 3.1° apart. Trace them again"), low.words);
        double[] s12 = HaloOptics.enu(12, 230);
        Sunbeams.Verdict hi = Sunbeams.judge(exact(Sunbeams.seen(HaloOptics.enu(12.3, 230)), 4), s12, false);
        check("the Sun 12° up behind a cloud (12.1° as seen): \"The Sun is 12.1° up right now: you found it!\"", hi.found && !hi.anti
                && hi.words.contains("The Sun is 12.1° up right now: you found it!"), hi.words);
    }

    static void air() {
        System.out.println("== the air's bending (above -1°)");
        double[] s1 = Sunbeams.seen(HaloOptics.enu(-1.5, 250)), s2 = Sunbeams.seen(HaloOptics.enu(-0.5, 250)), s3 = Sunbeams.seen(HaloOptics.enu(10, 250));
        double r2 = Refraction.saemundsson(-0.5) / 60, r3 = Refraction.saemundsson(10) / 60;
        check("below -1° as it is; at -0.5° raised by Sæmundsson's 0.56°; at 10° by 0.09°; the azimuth kept", Math.abs(hDeg(s1) + 1.5) < 1e-9
                && Math.abs(hDeg(s2) - (-0.5 + r2)) < 1e-9 && Math.abs(r2 - 0.56) < 0.01 && Math.abs(hDeg(s3) - (10 + r3)) < 1e-9 && Math.abs(r3 - 0.089) < 0.002
                && Math.abs(azDeg(s2) - 250) < 1e-9, String.format(Locale.US, "%.3f°, %.3f°, %.3f°", hDeg(s1), hDeg(s2), hDeg(s3)));
        Sunbeams.Verdict v = Sunbeams.judge(exact(HaloOptics.enu(0.1, 250), 4), HaloOptics.enu(-0.5, 250), false);
        check("rays meeting 0.1° up with the Sun's centre truly 0.5° down: the Sun is seen 0.06° up, found", v.found
                && Math.abs(v.sunAltDeg - (-0.5 + r2)) < 1e-9, v.words);
    }

    static void drawn() {
        System.out.println("== the lines drawn on the sky");
        Sunbeams.Ray r = new Sunbeams.Ray(HaloOptics.enu(12, 240), HaloOptics.enu(30, 262));
        double len = r.lengthDeg();
        List<double[]> line = Sunbeams.along(r, 0, len, 0.5), on = Sunbeams.along(r, len, len + 150, 1), back = Sunbeams.along(r, -150, 0, 1);
        double worst = 0, step = 0;
        List<double[]> all = new ArrayList<double[]>(line);
        all.addAll(on);
        all.addAll(back);
        for (double[] p : all) worst = Math.max(worst, Math.abs(dot(p, r.normal())));
        for (int k = 1; k < on.size(); k++) step = Math.max(step, Math.abs(Sunbeams.angle(on.get(k - 1), on.get(k)) - 1));
        check("the traced line runs from one end to the other, the dashes on beyond, every point on the ray's great circle, 1° apart",
                Sunbeams.angle(line.get(0), r.a) < 1e-9 && Sunbeams.angle(line.get(line.size() - 1), r.b) < 1e-9 && worst < 1e-12 && step < 1e-9
                        && Sunbeams.angle(on.get(on.size() - 1), r.b) > 149 && Sunbeams.angle(back.get(0), r.a) > 149, String.format(Locale.US,
                        "%d + %d + %d points, %.1e off the circle", line.size(), on.size(), back.size(), worst));
        // the dashes beyond the ends of rays to the Sun reach it
        Random rnd = new Random(5);
        boolean reach = true;
        for (Sunbeams.Ray ray : scene(S, 6, 5, 40, 0, 70, rnd)) {
            double best = 99;
            for (double[] p : Sunbeams.along(ray, -150, 0, 0.25)) best = Math.min(best, Sunbeams.angle(p, S));
            for (double[] p : Sunbeams.along(ray, ray.lengthDeg(), ray.lengthDeg() + 150, 0.25)) best = Math.min(best, Sunbeams.angle(p, S));
            reach &= best < 0.2;
        }
        check("each ray's dashes pass through the Sun", reach, "");
        check("a swipe 2.9° long on the sky isn't a ray, 3.1° is", !Sunbeams.longEnough(HaloOptics.enu(20, 200), HaloOptics.enu(22.9, 200))
                && Sunbeams.longEnough(HaloOptics.enu(20, 200), HaloOptics.enu(23.1, 200)), "");
    }

    // ------------------------------------------------------------------------------------------------
    // the cards

    static void cards() throws Exception {
        System.out.println("== the Sunbeam Finder's cards, the Day set, Parallel Light");
        long now = 1_800_000_000_000L;
        Sunbeams.Verdict set = Sunbeams.judge(exact(HaloOptics.enu(-3.4, 250), 4), S, false);
        check("rays to a Sun 3.1° down, no lock: Crepuscular rays and Rays from a set Sun", Sunbeams.cards(set, now, 0).equals(Arrays.asList("ray:crep", "ray:set")),
                Sunbeams.cards(set, now, 0).toString());
        Sunbeams.Verdict lock = Sunbeams.judge(exact(HaloOptics.enu(-3.1, 250.4), 4), S, true);
        check("with a Sun lock, 0.4° off: The hidden Sun found to 1° too", Sunbeams.cards(lock, now, 0).equals(Arrays.asList("ray:crep", "ray:set", "ray:found")),
                Sunbeams.cards(lock, now, 0).toString());
        Sunbeams.Verdict lock15 = Sunbeams.judge(exact(HaloOptics.enu(-3.1, 251.5), 4), S, true);
        check("1.5° off: found (under 2°), but not to 1°", lock15.found && !Sunbeams.cards(lock15, now, 0).contains("ray:found"), "");
        Sunbeams.Verdict up = Sunbeams.judge(exact(Sunbeams.seen(HaloOptics.enu(12.1, 230)), 4), HaloOptics.enu(12, 230), false);
        check("the Sun 12° up: Crepuscular rays only (not set)", Sunbeams.cards(up, now, 0).equals(Arrays.asList("ray:crep")), Sunbeams.cards(up, now, 0).toString());
        double[] o = {-S[0], -S[1], -S[2]};
        Sunbeams.Verdict anti = Sunbeams.judge(exact(o, 4), S, false);
        check("rays to the opposite point: Anticrepuscular rays; with rays to the Sun 20 minutes ago, Both ends; 31 minutes ago, not",
                Sunbeams.cards(anti, now, 0).equals(Arrays.asList("ray:anti")) && Sunbeams.cards(anti, now, now - 20 * 60_000L).equals(Arrays.asList("ray:anti", "ray:both"))
                        && Sunbeams.cards(anti, now, now - 31 * 60_000L).equals(Arrays.asList("ray:anti")) && "ray:crep".equals(Sunbeams.otherEnd(anti))
                        && "ray:anti".equals(Sunbeams.otherEnd(set)), Sunbeams.cards(anti, now, now - 20 * 60_000L).toString());
        Sunbeams.Verdict miss = Sunbeams.judge(exact(HaloOptics.enu(-6.2, 250), 4), S, false);
        check("not found, or refused: no cards", Sunbeams.cards(miss, now, now).isEmpty()
                && Sunbeams.cards(Sunbeams.judge(randomCircles(5, new Random(3)), S, false), now, now).isEmpty(), "");
        String nLock = Sunbeams.note(lock), nSet = Sunbeams.note(set), nUp = Sunbeams.note(up), nAnti = Sunbeams.note(anti);
        check("the card's back: \"Sun 3.1° down, found 0.4° off\" (with a lock), \"... 0.3° off in height\" (without), \"Sun found\" with it up, "
                + "\"Opposite point found\", none unless found; never over 60 letters", "Sun 3.1° down, found 0.4° off".equals(nLock)
                && "Sun 3.1° down, found 0.3° off in height".equals(nSet) && nUp.startsWith("Sun found ") && nUp.endsWith("° off in height")
                && nAnti.startsWith("Opposite point found ") && Sunbeams.note(miss).isEmpty() && TradingCards.clean(nSet).equals(nSet)
                && Math.max(Math.max(nLock.length(), nSet.length()), Math.max(nUp.length(), nAnti.length())) <= TradingCards.NOTE_MAX,
                nLock + " / " + nSet + " / " + nUp + " / " + nAnti);

        // the deck
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        SkyHunt.Deck d = SkyHunt.deck(SkyWindow.sky(cat, MoonshotTest.utc(2027, 1, 15, 22, 0), LAT, LON, true), stars);
        String[][] day = SkyHunt.dayCards(SkyHunt.Set.DAY);
        boolean listed = day.length == SkyHunt.DAYTIME.length + 5;
        for (int k = 0; k < 5; k++) listed &= day[SkyHunt.DAYTIME.length + k] == SkyHunt.SUNBEAM_CARDS[k];
        String[] pts = {"30", "60", "100", "80", "150"};
        String[] ids = {"ray:crep", "ray:set", "ray:anti", "ray:found", "ray:both"};
        boolean inDeck = true;
        for (int k = 0; k < 5; k++) {
            SkyHunt.Card c = d.get(ids[k]);
            inDeck &= c != null && c.set == SkyHunt.Set.DAY && c.points == Integer.parseInt(pts[k]) && DayHunt.tool(ids[k]) == DayHunt.Tool.SUNBEAMS
                    && DayHunt.setOf(ids[k]) == SkyHunt.Set.DAY;
        }
        check("five cards in the Day set after the daytime sky's fourteen, with the research's points, caught by the Sunbeam Finder", listed && inDeck
                && d.of(SkyHunt.Set.DAY).size() == 19, d.of(SkyHunt.Set.DAY).size() + " in the Day set");
        SkyHunt h = new SkyHunt();
        long t = MoonshotTest.utc(2027, 1, 15, 22, 10);
        SkyHunt.Outcome o1 = h.caught(d, d.get("ray:crep"), t, false, ET, null), o2 = h.caught(d, d.get("ray:anti"), t + 60_000, false, ET, null);
        boolean before = !h.badges.containsKey("parallel");
        SkyHunt.Outcome o3 = h.caught(d, d.get("ray:found"), t + 120_000, false, ET, null);
        boolean got = false;
        for (SkyHunt.Badge b : o3.badges) got |= "parallel".equals(b.id) && "Parallel Light".equals(b.name);
        check("Parallel Light: not for crepuscular and anticrepuscular rays alone; earned with the hidden Sun found to 1°", o1.fresh && o2.fresh
                && before && got && h.badges.containsKey("parallel"), h.badges.keySet().toString());
    }

    // ------------------------------------------------------------------------------------------------
    // Good right now

    static void goodNow() {
        System.out.println("== Good right now: 15 January 2027 at 40° N 75° W");
        long noon30 = local(2027, 1, 15, 12, 30), t440 = local(2027, 1, 15, 16, 40);
        QuestSky.Weather clear = weather(local(2027, 1, 15, 0, 0), 48, 0, 0, 0, 0, 0, 0);
        double noaa = noaaAlt(noon30, LAT, LON), app = Astro.altitude(Astro.sunEnu(noon30, LAT * DEG, LON * DEG)) / DEG;
        double top = -90;
        long topAt = 0;
        for (long t = local(2027, 1, 15, 11, 30); t <= local(2027, 1, 15, 12, 50); t += 60_000L) {
            double a = noaaAlt(t, LAT, LON);
            if (a > top) {
                top = a;
                topAt = t;
            }
        }
        check("the Sun at 12:30 PM EST: 28.7° up by NOAA's solar calculator (worked here) and by the app's; the research's 28.9° is its "
                + "height at noon, 12:09 PM", Math.abs(noaa - 28.74) < 0.05 && Math.abs(app - noaa) < 0.05 && Math.abs(top - 28.9) < 0.05
                && Math.abs(topAt - local(2027, 1, 15, 12, 9)) <= 60_000L, String.format(Locale.US, "NOAA %.2f°, the app %.2f°; noon %.2f° at %s",
                noaa, app, top, clock(topAt)));
        List<GoodNow.Pick> p = GoodNow.picks(LAT, LON, noon30, clear);
        check("12:30 PM, clear: Measure the Earth first", !p.isEmpty() && p.get(0).tool == GoodNow.Tool.EARTH
                && p.get(0).why.equals("The Sun is 29° up in a clear sky: just right to measure the Earth by a shadow."), names(p) + ": " + why(p));
        check("DayGuide.goodNow gives the same chips", names(DayGuide.goodNow(LAT, LON, noon30, clear)).equals(names(p)), "");
        List<GoodNow.Pick> s = GoodNow.picks(LAT, LON, t440, clear);
        int noaaSet = noaaSunsetMinutes(t440, LAT, LON);
        check("4:40 PM, clear: the Sunset Lab first, the minutes to sunset as NOAA's", !s.isEmpty() && s.get(0).tool == GoodNow.Tool.SUNSET
                && s.get(0).why.contains("The Sun sets in ") && Math.abs(minutesIn(s.get(0).why) - noaaSet) <= 1, names(s) + ": " + s.get(0).why
                + " (NOAA: " + noaaSet + " minutes)");
        QuestSky.Weather cirrus = weather(local(2027, 1, 15, 0, 0), 48, 60, 0, 0, 60, 0, 0);
        List<GoodNow.Pick> hc = GoodNow.picks(LAT, LON, noon30, cirrus);
        check("12:30 PM with 60% high cloud: the Halo Hunter first (and not Measure the Earth: not clear)", !hc.isEmpty() && hc.get(0).tool == GoodNow.Tool.HALO
                && !has(hc, GoodNow.Tool.EARTH), names(hc) + ": " + hc.get(0).why);
        QuestSky.Weather snow = weather(local(2027, 1, 15, 0, 0), 48, 100, 90, 80, 50, 0.4, 0.6);
        List<GoodNow.Pick> sn = GoodNow.picks(LAT, LON, noon30, snow);
        check("snowing: the Snowflake Catcher first, nothing that needs the Sun", !sn.isEmpty() && sn.get(0).tool == GoodNow.Tool.SNOW
                && !has(sn, GoodNow.Tool.EARTH) && !has(sn, GoodNow.Tool.HALO) && !has(sn, GoodNow.Tool.RAINBOW), names(sn));
        long ten = local(2027, 1, 15, 10, 0);
        QuestSky.Weather showers = weather(local(2027, 1, 15, 0, 0), 48, 55, 45, 10, 0, 0.6, 0);
        List<GoodNow.Pick> rb = GoodNow.picks(LAT, LON, ten, showers);
        check("10 AM, sunny showers: the Rainbow Lab first", !rb.isEmpty() && rb.get(0).tool == GoodNow.Tool.RAINBOW, names(rb) + ": " + rb.get(0).why);
        QuestSky.Weather broken = weather(local(2027, 1, 15, 0, 0), 48, 50, 40, 10, 0, 0, 0);
        List<GoodNow.Pick> bk = GoodNow.picks(LAT, LON, local(2027, 1, 15, 16, 10), broken);
        check("4:10 PM, broken cloud: the Sunbeam Finder (and not the Sunset Lab: the west isn't clear)", has(bk, GoodNow.Tool.SUNBEAMS)
                && !has(bk, GoodNow.Tool.SUNSET), names(bk));
        long t510 = local(2027, 1, 15, 17, 10);
        List<GoodNow.Pick> af = GoodNow.picks(LAT, LON, t510, broken), afc = GoodNow.picks(LAT, LON, t510, clear);
        GoodNow.Pick beams = pick(af, GoodNow.Tool.SUNBEAMS);
        check("5:10 PM, the Sun just set behind broken cloud: rays fanning up in the south-west, meeting again in the north-east", beams != null
                && beams.why.contains("just below the horizon in the south-west") && beams.why.contains("meeting again in the north-east"),
                names(af) + (beams == null ? "" : ": " + beams.why));
        check("5:10 PM, clear: the Earth's shadow, then the Plane Spotter (two chips in twilight too)", names(afc).equals("[Earth's shadow, Plane Spotter]")
                && afc.get(0).why.contains("look east") && afc.get(1).why.contains("twilight"), names(afc));
        check("5:10 PM, broken cloud: the Sunbeam Finder, then the Cloud Collector", names(af).equals("[Sunbeam Finder, Cloud Collector]"), names(af));
        long t700 = local(2027, 1, 15, 7, 0);
        double dawn = Astro.altitude(Astro.sunEnu(t700, LAT * DEG, LON * DEG)) / DEG;
        List<GoodNow.Pick> am = GoodNow.picks(LAT, LON, t700, clear);
        check(String.format(Locale.US, "7:00 AM, clear, the Sun %.1f° down and rising: the Earth's shadow in the west first", -dawn), dawn < GoodNow.DOWN
                && dawn > GoodNow.SHADOW_LO && !am.isEmpty() && am.get(0).tool == GoodNow.Tool.SHADOW && am.get(0).why.contains("look west"),
                names(am) + (am.isEmpty() ? "" : ": " + am.get(0).why));
        long nine = local(2027, 1, 15, 21, 0);
        check("9 PM: no chips; snowing at 9 PM, the Snowflake Catcher alone", GoodNow.picks(LAT, LON, nine, clear).isEmpty()
                && names(GoodNow.picks(LAT, LON, nine, snow)).equals("[Snowflake Catcher]"), names(GoodNow.picks(LAT, LON, nine, snow)));
        List<GoodNow.Pick> nf = GoodNow.picks(LAT, LON, noon30, null);
        check("no forecast at 12:30 PM: Measure the Earth, without promising a clear sky", !nf.isEmpty() && nf.get(0).tool == GoodNow.Tool.EARTH
                && !nf.get(0).why.contains("clear"), names(nf) + ": " + nf.get(0).why);
        QuestSky.Weather grey = weather(local(2027, 1, 15, 0, 0), 48, 95, 90, 40, 0, 0, 0);
        check("overcast at noon: the Cloud Collector alone (Venus and the Moon hidden, as the Hunt tab's line has them)",
                names(GoodNow.picks(LAT, LON, noon30, grey)).equals("[Cloud Collector]"), names(GoodNow.picks(LAT, LON, noon30, grey)));
        int most = 0, empty = 0;
        for (long tt = local(2027, 1, 15, 0, 0); tt < local(2027, 1, 16, 0, 0); tt += 10 * 60_000L) {
            List<GoodNow.Pick> l = GoodNow.picks(LAT, LON, tt, clear);
            most = Math.max(most, l.size());
            double sun = Astro.altitude(Astro.sunEnu(tt, LAT * DEG, LON * DEG)) / DEG;
            if (sun > GoodNow.SHADOW_LO && l.isEmpty()) empty++;
        }
        check("all day, every 10 minutes: never more than three chips, never none from first light to last", most <= 3 && empty == 0,
                most + " at most, " + empty + " times none");
    }

    /** Venus and the Moon: the chips name them exactly when the Hunt tab's "Right now" line does (it names Venus first). */
    static void agreement() {
        System.out.println("== Good right now and the Hunt tab's Right now line, every 20 minutes of January 2027");
        QuestSky.Weather clear = weather(local(2027, 1, 1, 0, 0), 32 * 24, 0, 0, 0, 0, 0, 0);
        QuestSky.Weather cloudy = weather(local(2027, 1, 1, 0, 0), 32 * 24, 85, 40, 40, 30, 0, 0);
        int venus = 0, moon = 0, wrong = 0, capped = 0, hidden = 0;
        String first = "";
        for (long t = local(2027, 1, 1, 0, 0); t < local(2027, 2, 1, 0, 0); t += 20 * 60_000L) {
            String rn = QuestSky.rightNow(LAT, LON, t, clear);
            List<GoodNow.Pick> p = GoodNow.picks(LAT, LON, t, clear);
            boolean v = has(p, GoodNow.Tool.VENUS), m = has(p, GoodNow.Tool.MOON);
            if (rn.startsWith("Venus")) {
                venus++;
                if (!v) {
                    if (p.size() == GoodNow.MAX) capped++;
                    else wrong++;
                }
            } else if (rn.startsWith("the Moon")) {
                moon++;
                if (v) wrong++;
                if (!m) {
                    if (p.size() == GoodNow.MAX) capped++;
                    else wrong++;
                }
            } else if (v || m) {
                wrong++;
            }
            if (first.isEmpty() && v) first = names(p) + ": " + pick(p, GoodNow.Tool.VENUS).why;
            List<GoodNow.Pick> pc = GoodNow.picks(LAT, LON, t, cloudy);
            if (has(pc, GoodNow.Tool.VENUS) || has(pc, GoodNow.Tool.MOON) || !QuestSky.rightNow(LAT, LON, t, cloudy).isEmpty()) hidden++;
        }
        System.out.println("  " + first);
        check("never one without the other: the line names Venus at " + venus + " times, the Moon at " + moon + "; a chip missing only when "
                + "three better ones came first", venus > 100 && moon > 100 && wrong == 0, wrong + " disagreements, " + capped + " capped");
        check("under 85% cloud neither names Venus or the Moon", hidden == 0, hidden + "");
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    /** {@code n} rays on great circles through {@code c} at random position angles (within ±spread° of straight up), two points on each between heights lo and hi, with {@code noise}° of wobble. */
    static List<Sunbeams.Ray> scene(double[] c, int n, double lo, double hi, double noise, double spread, Random rnd) {
        double[] up = upAt(c), east = unit(cross(c, new double[]{0, 0, 1}));
        List<Sunbeams.Ray> out = new ArrayList<Sunbeams.Ray>();
        int tries = 0;
        while (out.size() < n && tries++ < 10000) {
            double th = (rnd.nextDouble() * 2 - 1) * spread * DEG;
            double[] t = add(scale(up, Math.cos(th)), scale(east, Math.sin(th)));
            double[] a = atHeight(c, t, lo + rnd.nextDouble() * (hi - lo)), b = atHeight(c, t, lo + rnd.nextDouble() * (hi - lo));
            if (a == null || b == null || Sunbeams.angle(a, b) < Sunbeams.MIN_RAY_DEG + 0.5) continue;
            out.add(new Sunbeams.Ray(wobble(a, noise, rnd), wobble(b, noise, rnd)));
        }
        return out;
    }

    /** Four (or {@code n}) rays exactly through {@code c}, fanning up from it. */
    static List<Sunbeams.Ray> exact(double[] c, int n) {
        double[] up = upAt(c), east = unit(cross(c, new double[]{0, 0, 1}));
        List<Sunbeams.Ray> out = new ArrayList<Sunbeams.Ray>();
        for (int k = 0; k < n; k++) {
            double th = (-45 + 90.0 * k / Math.max(1, n - 1)) * DEG;
            double[] t = add(scale(up, Math.cos(th)), scale(east, Math.sin(th)));
            out.add(new Sunbeams.Ray(onCircle(c, t, 10 + 3 * k), onCircle(c, t, 30 + 2 * k)));
        }
        return out;
    }

    /** Rays on {@code n} random great circles, each two points above the horizon 10-40° apart. */
    static List<Sunbeams.Ray> randomCircles(int n, Random rnd) {
        List<Sunbeams.Ray> out = new ArrayList<Sunbeams.Ray>();
        while (out.size() < n) {
            double[] nn = unit(new double[]{rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()});
            double[] u = unit(cross(nn, unit(new double[]{rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()})));
            double[] b = onCircle(u, cross(nn, u), 10 + rnd.nextDouble() * 30);
            if (u[2] < 0.05 || b[2] < 0.05) continue;
            out.add(new Sunbeams.Ray(u, b));
        }
        return out;
    }

    static double medianOff(double[] c, int n, double noise, Random rnd) {
        double[] o = new double[400];
        for (int k = 0; k < o.length; k++) {
            Sunbeams.Meet m = Sunbeams.meet(scene(c, n, 5, 40, noise, 70, rnd));
            o[k] = m == null ? 99 : Sunbeams.angle(m.r, c);
        }
        Arrays.sort(o);
        return o[o.length / 2];
    }

    /** Straight up along the sky at {@code c}: the unit tangent toward the zenith. */
    static double[] upAt(double[] c) {
        double[] east = unit(cross(c, new double[]{0, 0, 1}));
        return cross(east, c);
    }

    /** The point {@code deg} along the great circle from {@code c} in direction {@code t} (a unit tangent at c). */
    static double[] onCircle(double[] c, double[] t, double deg) {
        double p = deg * DEG;
        return unit(add(scale(c, Math.cos(p)), scale(t, Math.sin(p))));
    }

    /** Where the great circle from {@code c} along {@code t} first reaches height {@code h}° going up; null if it doesn't. */
    static double[] atHeight(double[] c, double[] t, double h) {
        double r = Math.hypot(c[2], t[2]), alpha = Math.atan2(t[2], c[2]), sh = Math.sin(h * DEG);
        if (sh >= r) return null;
        double phi = alpha - Math.acos(sh / r);
        if (phi <= 0) return null;
        return unit(add(scale(c, Math.cos(phi)), scale(t, Math.sin(phi))));
    }

    /** {@code p} moved at random by {@code deg} (RMS, in any direction across the sky). */
    static double[] wobble(double[] p, double deg, Random rnd) {
        if (deg <= 0) return p;
        double[] e1 = unit(cross(p, Math.abs(p[2]) < 0.9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0})), e2 = cross(p, e1);
        double each = deg / Math.sqrt(2);
        double a = rnd.nextGaussian() * each * DEG, b = rnd.nextGaussian() * each * DEG;
        return unit(add(p, add(scale(e1, a), scale(e2, b))));
    }

    static String lengths(List<Sunbeams.Ray> rays) {
        StringBuilder sb = new StringBuilder();
        for (Sunbeams.Ray r : rays) sb.append(sb.length() == 0 ? "" : ", ").append(String.format(Locale.US, "%.0f°", r.lengthDeg()));
        return sb.toString();
    }

    static double hDeg(double[] e) {
        return Math.asin(Math.max(-1, Math.min(1, e[2]))) / DEG;
    }

    static double azDeg(double[] e) {
        double a = Math.atan2(e[0], e[1]) / DEG;
        return a < 0 ? a + 360 : a;
    }

    static boolean has(List<GoodNow.Pick> l, GoodNow.Tool t) {
        return pick(l, t) != null;
    }

    static GoodNow.Pick pick(List<GoodNow.Pick> l, GoodNow.Tool t) {
        for (GoodNow.Pick p : l) if (p.tool == t) return p;
        return null;
    }

    static String names(List<GoodNow.Pick> l) {
        return l.toString();
    }

    static String why(List<GoodNow.Pick> l) {
        return l.isEmpty() ? "" : l.get(0).why;
    }

    /** "The Sun sets in 17 minutes ...": 17. */
    static int minutesIn(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("sets in (\\d+) minute").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : -99;
    }

    static QuestSky.Weather weather(long start, int hours, double cloud, double low, double mid, double high, double precip, double snow) {
        QuestSky.Weather w = new QuestSky.Weather();
        w.ms = new long[hours];
        w.cloud = new double[hours];
        w.low = new double[hours];
        w.mid = new double[hours];
        w.high = new double[hours];
        w.precip = new double[hours];
        w.snow = new double[hours];
        w.t300 = new double[hours];
        w.t250 = new double[hours];
        for (int i = 0; i < hours; i++) {
            w.ms[i] = start + i * 3600_000L;
            w.cloud[i] = cloud;
            w.low[i] = low;
            w.mid[i] = mid;
            w.high[i] = high;
            w.precip[i] = precip;
            w.snow[i] = snow;
            w.t300[i] = Double.NaN;
            w.t250[i] = Double.NaN;
        }
        return w;
    }

    static String clock(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("h:mm a", Locale.US);
        f.setTimeZone(ET);
        return f.format(new java.util.Date(ms));
    }

    static long local(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    /** The Sun's height (degrees, no refraction) by NOAA's solar calculator (Meeus's low-precision formulas, as its spreadsheet has them). */
    static double noaaAlt(long ms, double latDeg, double lonDeg) {
        double jd = ms / 86400000.0 + 2440587.5, t = (jd - 2451545) / 36525;
        double l0 = mod360(280.46646 + t * (36000.76983 + t * 0.0003032));
        double m = 357.52911 + t * (35999.05029 - 0.0001537 * t);
        double e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t);
        double c = Math.sin(m * DEG) * (1.914602 - t * (0.004817 + 0.000014 * t)) + Math.sin(2 * m * DEG) * (0.019993 - 0.000101 * t)
                + Math.sin(3 * m * DEG) * 0.000289;
        double omega = 125.04 - 1934.136 * t;
        double lambda = l0 + c - 0.00569 - 0.00478 * Math.sin(omega * DEG);
        double eps0 = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60;
        double eps = eps0 + 0.00256 * Math.cos(omega * DEG);
        double decl = Math.asin(Math.sin(eps * DEG) * Math.sin(lambda * DEG));
        double y = Math.pow(Math.tan(eps * DEG / 2), 2);
        double eot = 4 / DEG * (y * Math.sin(2 * l0 * DEG) - 2 * e * Math.sin(m * DEG) + 4 * e * y * Math.sin(m * DEG) * Math.cos(2 * l0 * DEG)
                - 0.5 * y * y * Math.sin(4 * l0 * DEG) - 1.25 * e * e * Math.sin(2 * m * DEG));
        double minutes = ((ms % 86400000L) + 86400000L) % 86400000L / 60000.0;
        double tst = minutes + eot + 4 * lonDeg;
        double ha = tst / 4 - 180;
        double cz = Math.sin(latDeg * DEG) * Math.sin(decl) + Math.cos(latDeg * DEG) * Math.cos(decl) * Math.cos(ha * DEG);
        return 90 - Math.acos(Math.max(-1, Math.min(1, cz))) / DEG;
    }

    /** Minutes from {@code ms} until NOAA's Sun is 0.833° down. */
    static int noaaSunsetMinutes(long ms, double lat, double lon) {
        for (int m = 0; m < 240; m++) if (noaaAlt(ms + m * 60_000L, lat, lon) <= -0.833) return m;
        return -1;
    }

    static double mod360(double x) {
        double r = x % 360;
        return r < 0 ? r + 360 : r;
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] scale(double[] a, double s) {
        return new double[]{a[0] * s, a[1] * s, a[2] * s};
    }

    static double[] unit(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }
}
