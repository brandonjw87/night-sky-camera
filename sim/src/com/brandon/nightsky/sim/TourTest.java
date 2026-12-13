package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.NightGuide;
import com.brandon.nightsky.processing.Probes;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.Tour;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Star-hop tours (3.11), off the phone. tours.json read (five tours, every target and every hop's start a thing the Sky
 * Window draws, every blank in the words one Tour fills); hands at arm's length for known angles; the eight ways across
 * the screen for known vectors; every hop measured again from stars.csv by the haversine formula, and against the
 * research note's numbers (Alnitak to Sirius 21.7°, Aldebaran to the Pleiades 13.7°, Merak to Dubhe 5.4°, the Winter
 * Hexagon's sides 25.7, 22.8, 34.2, 30.7, 26.5 and 23.7°); which way a hop runs on a phone's screen (the belt to Sirius
 * down and to the left with Orion due south, turned over with the phone, along the straight line between the two stars
 * as the window draws them); which tours are up, counted again from the stars' places by precession and sidereal time;
 * steps skipped below 5° and in a bright sky, the times said checked by hand; whole tours found by holding the middle on
 * each target a second; tonight's planets; and the Sky Hunt cards and the Star Hopper badge.
 * <p>
 * Usage: TourTest [work dir]
 */
public final class TourTest {
    static int failed;
    static final double LAT = 40.0, LON = -75.0, DEG = Math.PI / 180;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The phone's window: the Pixel's screen in pixels and a focal length (MeteorWatchTest's). */
    static final int W = 1344, H = 2992;
    static final double F = 1400;
    /** The deep-sky targets' places (J2000 degrees), from SIMBAD rather than the app's own lists. */
    static final Object[][] DEEP = {{"Pleiades", 56.75, 24.1167}, {"Orion Nebula", 83.8221, -5.3911}, {"Andromeda Galaxy", 10.6847, 41.2688}};

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        File csvFile = catalogFile();
        List<Tour> tours = Tour.parse(new String(Files.readAllBytes(new File(csvFile.getParentFile(), "tours.json").toPath()), StandardCharsets.UTF_8));
        Map<String, double[]> csv = csv(csvFile);
        // midnight in the eastern US, 13 to 14 December 2026: Orion due south
        long midnight = MoonshotTest.utc(2026, 12, 14, 5, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, midnight, LAT, LON, false);
        file(tours, s, cat);
        hands();
        ways();
        hops(tours, s, cat, csv);
        screen(tours, s, cat);
        up(tours, cat, csv);
        skips(tours, cat, csv);
        going(tours, s, cat);
        planets(tours, cat);
        hunt(tours, s, stars);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------

    static void file(List<Tour> tours, SkyWindow.Sky s, SkyWindow.Catalogue cat) {
        System.out.println("== the tours' file");
        StringBuilder ids = new StringBuilder();
        for (Tour t : tours) ids.append(ids.length() > 0 ? " " : "").append(t.id);
        check("five tours: Orion's signposts, the Winter Hexagon, Cassiopeia to Andromeda, the North Star, tonight's planets",
                "orion hexagon andromeda northstar planets".equals(ids.toString()), ids.toString());
        int steps = 0, hops = 0;
        StringBuilder missing = new StringBuilder(), shape = new StringBuilder(), blanks = new StringBuilder(), tooLong = new StringBuilder();
        Pattern blank = Pattern.compile("\\{([^}]*)\\}");
        for (Tour t : tours) {
            List<String> texts = new ArrayList<String>(Arrays.asList(t.intro, t.first, t.hop, t.far));
            texts.addAll(t.looks.values());
            texts.addAll(t.gots.values());
            for (int i = 0; i < t.steps.size(); i++) {
                Tour.Step st = t.steps.get(i);
                steps++;
                if (s.find(st.target) == null) missing.append(st.target).append(' ');
                if (!st.from.isEmpty()) {
                    hops++;
                    if (s.find(st.from) == null) missing.append(st.from).append(' ');
                }
                // a tour's first step is found on its own (no hop, nothing drawn); every one after is a hop from a star, drawn
                boolean ok = i == 0 ? st.from.isEmpty() && !st.line : !st.from.isEmpty() && st.line;
                if (!ok || st.say.isEmpty() || st.got.isEmpty()) shape.append(t.id).append(':').append(st.target).append(' ');
                texts.add(st.say);
                texts.add(st.far);
                texts.add(st.got);
            }
            for (String x : texts) {
                if (x.length() > 300) tooLong.append(t.id).append(": ").append(x, 0, 40).append("... ");
                Matcher m = blank.matcher(x);
                while (m.find()) {
                    String k = m.group(1);
                    boolean known = Arrays.asList(Tour.BLANKS).contains(k)
                            || k.startsWith("heat:") && !Tour.words("{" + k + "}", t, null, null, cat).isEmpty();
                    if (!known) blanks.append(k).append(' ');
                }
            }
        }
        check("every target, and every star a hop starts from, a thing the window draws (so Find can ring it)", missing.length() == 0,
                steps + " steps written, " + hops + " hops" + (missing.length() > 0 ? "; not in the window: " + missing : ""));
        check("each tour starts at a target found on its own, and every step after is a hop from a star, drawn; each with its words",
                shape.length() == 0, shape.toString());
        check("every blank in the words one Tour fills ({heat:Betelgeuse} a star the catalogue knows)", blanks.length() == 0, blanks.toString());
        check("every line short enough to say in one go (under 300 letters)", tooLong.length() == 0, tooLong.toString());
        boolean dec = true;
        for (Tour t : tours) dec &= t.inSeason(12);
        Tour orion = byId(tours, "orion");
        check("all five are December's; Orion's isn't July's", dec && orion != null && !orion.inSeason(7), "");
        HashSet<String> cards = new HashSet<String>(), want = new HashSet<String>();
        for (String[] c : Tour.CARDS) cards.add(c[0]);
        for (Tour t : tours) want.add(t.cardId());
        check("a Sky Hunt card for each tour", cards.equals(want), cards.toString());
        check("a file that can't be read gives no tours", Tour.parse("not json").isEmpty() && Tour.parse(null).isEmpty(), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void hands() {
        System.out.println("== hands at arm's length: a fist 10°, three fingers 5°, a little finger 1°");
        check("the hands as NASA's Night Sky Network gives them", Tour.FIST == 10 && Tour.THREE_FINGERS == 5 && Tour.LITTLE_FINGER == 1, "");
        Object[][] known = {{10.0, "a fist"}, {5.0, "three fingers"}, {1.0, "a little finger"}, {0.5, "half a little finger"},
                {2.0, "two little fingers"}, {2.7, "three little fingers"}, {5.4, "three fingers"}, {7.4, "three fingers"}, {7.6, "a fist"},
                {12.4, "a fist"}, {13.7, "a fist and three fingers"}, {15.0, "a fist and three fingers"}, {20.0, "two fists"},
                {21.7, "two fists"}, {25.7, "two fists and three fingers"}, {28.7, "three fists"}, {34.2, "three fists and three fingers"},
                {40.0, "four fists"}, {90.0, "nine fists"}};
        StringBuilder bad = new StringBuilder();
        for (Object[] k : known) {
            String w = Tour.hands((Double) k[0]);
            if (!w.equals(k[1])) bad.append(k[0]).append("° said ").append(w).append("; ");
        }
        check(known.length + " angles in hands: 21.7° two fists, 13.7° a fist and three fingers, 5.4° three fingers, 2.7° three little fingers",
                bad.length() == 0, bad.toString());
        double worst = 0;
        for (double d = 7.5; d <= 120; d += 0.01) worst = Math.max(worst, Math.abs(Tour.measure(d) - d));
        check("from 7.5° up, never more than half of three fingers out", worst <= 2.5 + 1e-9, String.format(Locale.US, "worst %.2f°", worst));
        check("no hands for no angle", Tour.hands(Double.NaN).isEmpty() && Tour.hands(-1).isEmpty(), "");
    }

    static void ways() {
        System.out.println("== which way across the screen (x to the right, y down)");
        double[][] v = {{1, 0}, {1, -1}, {0, -1}, {-1, -1}, {-1, 0}, {-1, 1}, {0, 1}, {1, 1}};
        String[] w = {"to the right", "up and to the right", "up", "up and to the left", "to the left", "down and to the left", "down",
                "down and to the right"};
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            String d = Tour.direction(v[i][0] * 37, v[i][1] * 37);
            if (!d.equals(w[i])) bad.append(Arrays.toString(v[i])).append(": ").append(d).append("; ");
        }
        check("the eight ways, from to the right round to down and to the right", bad.length() == 0, bad.toString());
        check("each 45° wide: 20° above the right is to the right, 25° up and to the right",
                "to the right".equals(way(20)) && "up and to the right".equals(way(25)), way(20) + ", " + way(25));
        check("110° round is up, 250° down, 200° to the left, 340° to the right",
                "up".equals(way(110)) && "down".equals(way(250)) && "to the left".equals(way(200)) && "to the right".equals(way(340)), "");
        check("no way for no vector", Tour.direction(0, 0).isEmpty() && Tour.direction(Double.NaN, 1).isEmpty(), "");
    }

    /** The way said for a vector this many degrees round from the right, anticlockwise. */
    static String way(double deg) {
        return Tour.direction(Math.cos(deg * DEG), -Math.sin(deg * DEG));
    }

    // ------------------------------------------------------------------------------------------------

    static void hops(List<Tour> tours, SkyWindow.Sky s, SkyWindow.Catalogue cat, Map<String, double[]> csv) {
        System.out.println("== every hop measured again from stars.csv (the haversine formula on its RA and Dec)");
        double worst = 0;
        String worstHop = "";
        int n = 0;
        for (Tour t : tours) {
            for (Tour.Step st : t.steps) {
                if (st.from.isEmpty()) continue;
                Tour.Hop h = Tour.hop(Tour.item(s, cat, st.from), Tour.item(s, cat, st.target), null);
                double[] a = csv.get(st.from), b = csv.get(st.target);
                if (a == null || b == null) {
                    check("a place in stars.csv for " + st.from + " and " + st.target, false, "");
                    continue;
                }
                double truth = hav(a, b);
                n++;
                System.out.println(String.format(Locale.US, "    %-10s %-16s to %-16s %6.2f° (by hand %6.2f°): %s", t.id, st.from, st.target, h.deg, truth,
                        Tour.hands(h.deg)));
                if (!(Math.abs(h.deg - truth) <= worst)) {
                    worst = Math.abs(h.deg - truth);
                    worstHop = st.from + " to " + st.target;
                }
            }
        }
        check("each of the " + n + " hops as long as stars.csv makes it, within 0.02°", n >= 15 && worst < 0.02,
                String.format(Locale.US, "worst %.4f°, %s", worst, worstHop));
        Object[][] note = {{"orion", "Alnitak", "Sirius", 21.7}, {"orion", "Aldebaran", "Pleiades", 13.7}, {"northstar", "Merak", "Dubhe", 5.4},
                {"hexagon", "Sirius", "Procyon", 25.7}, {"hexagon", "Procyon", "Pollux", 22.8}, {"hexagon", "Pollux", "Capella", 34.2},
                {"hexagon", "Capella", "Aldebaran", 30.7}, {"hexagon", "Aldebaran", "Rigel", 26.5}, {"hexagon", "Rigel", "Sirius", 23.7}};
        for (Object[] o : note) {
            Tour.Step st = step(byId(tours, (String) o[0]), (String) o[1], (String) o[2]);
            double want = (Double) o[3];
            double got = st == null ? Double.NaN : Tour.hop(Tour.item(s, cat, st.from), Tour.item(s, cat, st.target), null).deg;
            check(String.format(Locale.US, "%s: %s to %s about %.1f°, as the research note has it", o[0], o[1], o[2], want), Math.abs(got - want) <= 0.06,
                    String.format(Locale.US, "%.2f°, %s", got, Tour.hands(got)));
        }
        double md = hav(csv.get("Merak"), csv.get("Dubhe")), dp = hav(csv.get("Dubhe"), csv.get("Polaris"));
        check("the pointers: Dubhe to Polaris about five times as far as Merak to Dubhe", dp / md > 4.5 && dp / md < 6,
                String.format(Locale.US, "%.1f times", dp / md));
    }

    // ------------------------------------------------------------------------------------------------

    static void screen(List<Tour> tours, SkyWindow.Sky s, SkyWindow.Catalogue cat) {
        System.out.println("== which way a hop runs on the phone's screen");
        SkyWindow.Item alnitak = s.find("Alnitak"), sirius = s.find("Sirius");
        double[] mid = Tour.slerp(alnitak.enu, sirius.enu, 0.5);
        Tour.Hop h = Tour.hop(alnitak, sirius, view(mid, 0));
        check("midnight, Orion due south: from the belt to Sirius is down and to the left, as the note says",
                "down and to the left".equals(Tour.direction(h.dx, h.dy)), String.format(Locale.US, "Alnitak %.0f° up in the %s, Sirius %.0f° up in the %s",
                        alnitak.altDeg, Probes.compass(alnitak.azDeg), sirius.altDeg, Probes.compass(sirius.azDeg)));
        Tour.Hop over = Tour.hop(alnitak, sirius, view(mid, Math.PI));
        check("the phone held upside down: the words turn with the screen, up and to the right",
                "up and to the right".equals(Tour.direction(over.dx, over.dy)), Tour.direction(over.dx, over.dy));
        Tour.Hop none = Tour.hop(alnitak, sirius, null), at = Tour.hop(alnitak, sirius, view(alnitak.enu, 0));
        check("before the phone's way is known, as for a phone held upright looking at the belt: down and to the left",
                "down and to the left".equals(Tour.direction(none.dx, none.dy)) && angle(none.dx, none.dy, at.dx, at.dy) < 0.01,
                String.format(Locale.US, "%.4f° from an upright window's", angle(none.dx, none.dy, at.dx, at.dy)));
        // the window is a pinhole camera, so the sky's great circles are straight lines on it: each hop's way where it starts
        // is the line from its first star to its last, and every point of the dashed hop lies on that line
        double worst = 0, worstPx = 0;
        int n = 0;
        for (Tour t : tours) {
            for (Tour.Step st : t.steps) {
                if (st.from.isEmpty()) continue;
                SkyWindow.Item a = Tour.item(s, cat, st.from), b = Tour.item(s, cat, st.target);
                SkyWindow.View v = view(Tour.slerp(a.enu, b.enu, 0.5), 0.4);
                double[] pa = new double[2], pb = new double[2], pq = new double[2];
                if (!v.project(a.enu, pa) || !v.project(b.enu, pb)) continue;
                Tour.Hop hh = Tour.hop(a, b, v);
                worst = Math.max(worst, angle(hh.dx, hh.dy, pb[0] - pa[0], pb[1] - pa[1]));
                for (double[] q : Tour.arc(a.enu, b.enu, Tour.ARC_POINTS)) if (v.project(q, pq)) worstPx = Math.max(worstPx, lineDist(pa, pb, pq));
                n++;
            }
        }
        check("each hop's way is the line from one star to the other as the window draws them (" + n + " hops, the phone held crooked)",
                n >= 15 && worst < 0.01, String.format(Locale.US, "worst %.5f°", worst));
        check("and every point of every dashed hop on that line", worstPx < 0.5, String.format(Locale.US, "worst %.4f px", worstPx));
        double[][] arc = Tour.arc(alnitak.enu, sirius.enu, Tour.ARC_POINTS);
        double each = Astro.sep(alnitak.enu, sirius.enu) / (Tour.ARC_POINTS - 1), off = 0;
        for (int k = 1; k < arc.length; k++) off = Math.max(off, Math.abs(Astro.sep(arc[k - 1], arc[k]) - each));
        check("the dashed hop from the belt to Sirius: " + Tour.ARC_POINTS + " points, its ends on the stars, evenly spaced",
                arc.length == Tour.ARC_POINTS && Astro.sep(arc[0], alnitak.enu) < 1e-9 && Astro.sep(arc[arc.length - 1], sirius.enu) < 1e-9 && off < 1e-9,
                String.format(Locale.US, "%.3f° apart", each / DEG));
        SkyWindow.View back = view(new double[]{-mid[0], -mid[1], -mid[2]}, 0);
        double[] w = Tour.screenWay(back, alnitak.enu, sirius.enu);
        double ar = SkyWindow.guide(back, sirius, sirius.enu, 2).arrowDeg * DEG;
        check("with the hop behind the phone, the way Find's arrow points to the target",
                w != null && Tour.direction(w[0], w[1]).equals(Tour.direction(Math.sin(ar), -Math.cos(ar))), w == null ? "none" : Tour.direction(w[0], w[1]));
    }

    // ------------------------------------------------------------------------------------------------

    static void up(List<Tour> tours, SkyWindow.Catalogue cat, Map<String, double[]> csv) {
        System.out.println("== which tours are up (counted again by hand: precession and sidereal time)");
        long ten = MoonshotTest.utc(2026, 12, 14, 3, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, ten, LAT, LON, false);
        for (Tour t0 : tours) {
            Tour t = t0.tonight(s, ET);
            Tour.Status st = Tour.status(t, s, cat, ET);
            System.out.println(String.format(Locale.US, "    10 PM, %s: %s (%d of %d up)", t.title, st.words, st.up, st.of));
            if (t.planets) {
                check("tonight's planets: up now, or when", st.now == "Up now".equals(st.words) && !st.words.isEmpty(), st.words);
                continue;
            }
            int up = 0, of = 0;
            for (String target : targets(t)) {
                of++;
                if (altByHand(csv.get(target), ten) >= Tour.MIN_ALT) up++;
            }
            check(t.title + " up now at 10 PM, " + up + " of its " + of + " targets 5° up by hand", st.now && "Up now".equals(st.words) && st.up == up && st.of == of,
                    st.words + ", " + st.up + " of " + st.of);
        }
        long noon = MoonshotTest.utc(2026, 12, 13, 17, 0);
        SkyWindow.Sky day = SkyWindow.sky(cat, noon, LAT, LON, false);
        for (Tour t : tours) {
            if (t.planets) continue;
            Tour.Status st = Tour.status(t, day, cat, ET);
            List<String> ts = targets(t);
            long before = st.fromMs - 15 * 60_000L;
            boolean then = st.fromMs > 0 && sunByHand(st.fromMs) <= Tour.MAX_SUN + 0.3 && enough(ts, csv, st.fromMs, -0.3);
            boolean notBefore = sunByHand(before) > Tour.MAX_SUN - 0.3 || !enough(ts, csv, before, 0.3);
            check("at noon, " + t.title + ": \"" + st.words + "\", the first quarter hour the Sun's 6° down and four in five of its targets 5° up (by hand)",
                    !st.now && st.words.equals("From " + SkyWindow.clock(st.fromMs, ET)) && then && notBefore,
                    String.format(Locale.US, "the Sun %.1f° then, %.1f° a quarter hour before", sunByHand(st.fromMs), sunByHand(before)));
        }
        List<Tour> south = Tour.parse("{\"tours\":[{\"id\":\"cross\",\"title\":\"The Southern Cross\",\"steps\":[{\"target\":\"Acrux\",\"say\":\"Find it\","
                + "\"got\":\"Yes\"},{\"target\":\"Mimosa\",\"from\":\"Acrux\",\"say\":\"Go {dir}\",\"got\":\"Yes\"}]}]}");
        Tour.Status ss = south.isEmpty() ? null : Tour.status(south.get(0), s, cat, ET);
        check("a tour of the Southern Cross from 40°N: not up tonight", ss != null && !ss.now && ss.fromMs == 0 && "Not up tonight".equals(ss.words),
                ss == null ? "not read" : ss.words);
    }

    /** Four in five of {@code targets} at least 5° (and {@code slack}) up at {@code ms}, by hand. */
    static boolean enough(List<String> targets, Map<String, double[]> csv, long ms, double slack) {
        int up = 0;
        for (String t : targets) if (altByHand(csv.get(t), ms) >= Tour.MIN_ALT + slack) up++;
        return up * 5 >= targets.size() * 4;
    }

    // ------------------------------------------------------------------------------------------------

    static void skips(List<Tour> tours, SkyWindow.Catalogue cat, Map<String, double[]> csv) {
        System.out.println("== steps skipped, and why");
        Tour orion = byId(tours, "orion");
        long eight = MoonshotTest.utc(2026, 12, 14, 1, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, eight, LAT, LON, false);
        Tour.Run r = new Tour.Run(orion);
        String w0 = r.next(s, cat, ET);
        check("8 PM: Orion's tour starts at the belt, nothing skipped", w0.isEmpty() && r.step() != null && "Alnilam".equals(r.step().target), w0);
        r.foundIt();
        String w1 = r.next(s, cat, ET);
        SkyWindow.Item sirius = s.find("Sirius");
        long upAt = Tour.whenUp(sirius, eight, LAT, LON), mine = -1;
        for (int k = 1; k <= 14 * 60 && mine < 0; k++) if (altByHand(csv.get("Sirius"), eight + k * 60_000L) >= Tour.MIN_ALT) mine = eight + k * 60_000L;
        System.out.println("    \"" + w1 + "\"");
        check(String.format(Locale.US, "then Sirius is skipped (%.1f° up): 5° up at %s, by hand %s", sirius.altDeg, clock(upAt), clock(mine)),
                w1.startsWith("Skipping Sirius: it's ") && w1.contains("until about " + SkyWindow.clock(upAt, ET)) && Math.abs(upAt - mine) <= 6 * 60_000L
                        && r.step() != null && "Aldebaran".equals(r.step().target), r.step() == null ? "over" : "on to " + r.step().target);
        check("and why, kept for the tour's end", r.skipped.size() == 1 && r.skipped.get(0).startsWith("Sirius: "), r.skipped.toString());
        String below = "", low = "";
        for (int k = 0; k < 48 && (below.isEmpty() || low.isEmpty()); k++) {
            long u = MoonshotTest.utc(2026, 12, 14, 0, 0) + k * 5 * 60_000L;
            SkyWindow.Sky su = SkyWindow.sky(cat, u, LAT, LON, false);
            SkyWindow.Item si = su.find("Sirius");
            if (si.altDeg < 0 && below.isEmpty()) below = Tour.skipWhy(si, su, ET);
            if (si.altDeg > 0 && si.altDeg < Tour.MIN_ALT && low.isEmpty()) low = Tour.skipWhy(si, su, ET);
        }
        check("Sirius under the horizon: \"" + below + "\"", below.startsWith("Sirius: it's below the horizon until about "), "");
        check("Sirius up but under 5°: \"" + low + "\"", low.startsWith("Sirius: it's too low, behind the trees and houses until about "), "");
        String never = Tour.skipWhy(Tour.item(s, cat, "Acrux"), s, ET);
        check("a star that never rises here: \"" + never + "\"", "Acrux: it's below the horizon tonight".equals(never), "");

        long noon = MoonshotTest.utc(2026, 12, 13, 17, 0);
        SkyWindow.Sky day = SkyWindow.sky(cat, noon, LAT, LON, false);
        Tour.Run d = new Tour.Run(orion);
        d.next(day, cat, ET);
        long dark = Tour.whenDark(noon, LAT, LON), mineDark = -1;
        for (int k = 1; k <= 18 * 60 && mineDark < 0; k++) if (sunByHand(noon + k * 60_000L) <= Tour.MAX_SUN) mineDark = noon + k * 60_000L;
        boolean allBright = d.skipped.size() == orion.steps.size();
        for (String why : d.skipped) allBright &= why.contains("the sky's still too bright to see it until about " + SkyWindow.clock(dark, ET));
        check("by day every step is skipped, the sky too bright until the Sun's 6° down at " + clock(dark) + " (by hand " + clock(mineDark) + ")",
                d.over() && allBright && Math.abs(dark - mineDark) <= 6 * 60_000L, d.skipped.isEmpty() ? "" : "\"" + d.skipped.get(0) + "\"");
        check("and a tour with nothing found earns nothing", d.found == 0 && !d.earned(), "");
        SkyWindow.Item venus = new SkyWindow.Item("Venus", SkyWindow.Kind.PLANET), vega = new SkyWindow.Item("Vega", SkyWindow.Kind.STAR);
        venus.mag = -4.3;
        vega.mag = 0.03;
        venus.altDeg = vega.altDeg = 30;
        venus.azDeg = vega.azDeg = 200;
        check("but Venus, brighter than magnitude " + Tour.TWILIGHT_MAG + ", isn't skipped by day; Vega is",
                Tour.skipWhy(venus, day, ET).isEmpty() && Tour.skipWhy(vega, day, ET).contains("too bright"), "");
        long t6 = -1;
        for (int k = 0; k < 240 && t6 < 0; k++) {
            long u = MoonshotTest.utc(2026, 12, 13, 21, 0) + k * 60_000L;
            if (Astro.altitude(Astro.sunEnu(u, LAT * Astro.DEG, LON * Astro.DEG)) / Astro.DEG <= Tour.MAX_SUN) t6 = u;
        }
        SkyWindow.Sky b5 = SkyWindow.sky(cat, t6 - 5 * 60_000L, LAT, LON, false), a1 = SkyWindow.sky(cat, t6 + 60_000L, LAT, LON, false);
        String wb = Tour.skipWhy(b5.find("Capella"), b5, ET), wa = Tour.skipWhy(a1.find("Capella"), a1, ET);
        check("at dusk Capella waits for the Sun to be 6° down (" + clock(t6) + "): skipped five minutes before, found a minute after",
                wb.contains("too bright") && wa.isEmpty(), wb + " / " + wa);
    }

    // ------------------------------------------------------------------------------------------------

    static void going(List<Tour> tours, SkyWindow.Sky s, SkyWindow.Catalogue cat) {
        System.out.println("== whole tours at midnight, each target found by holding the middle on it a second");
        Tour orion = byId(tours, "orion");
        for (Tour t : tours) {
            if (t.planets) continue;
            Tour.Run r = new Tour.Run(t);
            String skipped = r.next(s, cat, ET);
            long ms = 1_000_000L;
            StringBuilder bad = new StringBuilder();
            while (!r.over()) {
                Tour.Step st = r.step();
                SkyWindow.Item it = Tour.item(s, cat, st.target), from = st.from.isEmpty() ? null : Tour.item(s, cat, st.from);
                // the phone held upright at the star the hop starts from, as it is when the last one's just been found
                Tour.Hop h = from == null ? null : Tour.hop(from, it, view(from.enu, 0));
                String say = Tour.sayFor(st, t, it, h, cat), got = Tour.words(st.got, t, it, h, cat);
                SkyWindow.Guide g = SkyWindow.guide(view(it.enu, 0.2), it, it.enu, Tour.gotDeg(st.sizeDeg));
                boolean h0 = r.hold(g.got, ms), h1 = r.hold(g.got, ms + 999), h2 = r.hold(g.got, ms + 1000);
                if (!g.got || h0 || h1 || !h2) bad.append(st.target).append(" (hold) ");
                if (!plain(say) || !plain(got)) bad.append(st.target).append(" (words) ");
                if (t == orion) System.out.println("    Say: " + say + "\n      found: " + got);
                r.foundIt();
                ms += 20_000;
                String more = r.next(s, cat, ET);
                if (!more.isEmpty()) skipped += more;
            }
            check(t.title + ": all " + t.steps.size() + " found, each held a second, its words all filled in; the card earned",
                    bad.length() == 0 && skipped.isEmpty() && r.found == t.steps.size() && r.skipped.isEmpty() && r.earned(), bad + skipped);
        }
        Tour.Run w = new Tour.Run(orion);
        w.next(s, cat, ET);
        boolean a1 = w.hold(true, 0), a2 = w.hold(true, 600), a3 = w.hold(false, 650), a4 = w.hold(true, 700), a5 = w.hold(true, 1600),
                a6 = w.hold(true, 1700);
        check("a wobble off the target starts the second again", !a1 && !a2 && !a3 && !a4 && !a5 && a6 && Math.abs(w.held(1200) - 0.5) < 1e-9, "");
        SkyWindow.Item bet = s.find("Betelgeuse"), rigel = s.find("Rigel"), navi = s.find("Navi"), polaris = s.find("Polaris");
        double br = Astro.sep(bet.enu, rigel.enu), np = Astro.sep(navi.enu, polaris.enu);
        boolean off3 = SkyWindow.guide(view(Tour.slerp(bet.enu, rigel.enu, 3 * DEG / br), 0), bet, bet.enu, Tour.gotDeg(0)).got,
                off15 = SkyWindow.guide(view(Tour.slerp(bet.enu, rigel.enu, 1.5 * DEG / br), 0), bet, bet.enu, Tour.gotDeg(0)).got,
                navi6 = SkyWindow.guide(view(Tour.slerp(navi.enu, polaris.enu, 6 * DEG / np), 0), navi, navi.enu, Tour.gotDeg(13)).got;
        check("on a star within 2° of the middle, not 3°; anywhere on Cassiopeia's W (6° from its middle star)", !off3 && off15 && navi6,
                String.format(Locale.US, "the W's reach %.1f°", Tour.gotDeg(13)));
        Tour.Run e = new Tour.Run(orion);
        e.found = 3;
        boolean e3 = e.earned();
        e.found = 4;
        boolean e4 = e.earned();
        Tour.Run e1 = new Tour.Run(byId(tours, "northstar"));
        e1.found = 1;
        boolean n1 = e1.earned();
        e1.found = 2;
        check("the card for half a tour or more: Orion's with 4 of its 7, not 3; the North Star's with 2 of its 3, not 1", !e3 && e4 && !n1 && e1.earned(), "");
        Tour ns = byId(tours, "northstar");
        String pw = Tour.words(ns.steps.get(2).got, ns, polaris, null, cat);
        Matcher m = Pattern.compile("It's (\\d+) degrees up, about ([a-z ]+):").matcher(pw);
        check("Polaris as many degrees up as we are north of the equator (40), about four fists",
                m.find() && Math.abs(Integer.parseInt(m.group(1)) - LAT) <= 1 && "four fists".equals(m.group(2)), pw);
        Tour.Step bs = step(orion, "Alnilam", "Betelgeuse"), rs = step(orion, "Betelgeuse", "Rigel");
        String bw = Tour.words(bs.got, orion, bet, null, cat), rw = Tour.words(rs.got, orion, rigel, null, cat);
        List<Integer> bf = fahrenheits(bw), rf = fahrenheits(rw);
        check("Betelgeuse's red surface " + bf + " °F; Rigel's blue-white one far hotter, then Betelgeuse's again " + rf,
                bf.size() == 1 && rf.size() == 2 && bf.get(0) > 4500 && bf.get(0) < 8000 && rf.get(0) > 15000 && rf.get(0) > 3 * bf.get(0)
                        && rf.get(1).equals(bf.get(0)), "");
        Tour.Step fs = new Tour.Step();
        fs.say = "Now go {dir}, about {hands}, to {name}.";
        fs.far = "Now turn: {name} is {where}.";
        Tour.Hop big = new Tour.Hop();
        big.deg = 120;
        big.dx = 1;
        big.dy = 0;
        String fw = Tour.sayFor(fs, null, s.find("Sirius"), big, cat);
        big.deg = 30;
        String nw = Tour.sayFor(fs, null, s.find("Sirius"), big, cat);
        check("a hop longer than 50° is told by where to look, a shorter one along the sky",
                fw.startsWith("Now turn: Sirius is in the ") && fw.endsWith(" up.") && "Now go to the right, about three fists, to Sirius.".equals(nw),
                fw + " / " + nw);
    }

    /** Words with every blank filled and nothing left loose. */
    static boolean plain(String w) {
        return !w.isEmpty() && w.indexOf('{') < 0 && w.indexOf('}') < 0 && !w.contains("  ") && !w.contains(" ,") && !w.contains(" .");
    }

    static List<Integer> fahrenheits(String w) {
        List<Integer> out = new ArrayList<Integer>();
        Matcher m = Pattern.compile("([0-9][0-9,]*) °F").matcher(w);
        while (m.find()) out.add(Integer.parseInt(m.group(1).replace(",", "")));
        return out;
    }

    // ------------------------------------------------------------------------------------------------

    static void planets(List<Tour> tours, SkyWindow.Catalogue cat) {
        System.out.println("== tonight's planets, 10 PM");
        long ten = MoonshotTest.utc(2026, 12, 14, 3, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, ten, LAT, LON, false);
        Tour written = byId(tours, "planets");
        Tour p = written.tonight(s, ET);
        List<NightGuide.PlanetNight> all = NightGuide.planets(Tonight.compute(LAT, LON, ten, ET, null, Double.NaN));
        HashSet<String> want = new HashSet<String>(), got = new HashSet<String>();
        for (NightGuide.PlanetNight pn : all) want.add(pn.name);
        for (Tour.Step st : p.steps) got.add(st.target);
        check("the tour is the night guide's planets", !want.isEmpty() && want.equals(got) && p.steps.size() == all.size(), want + " / " + got);
        boolean order = true, later = false;
        long lastTo = Long.MIN_VALUE, lastFrom = Long.MIN_VALUE;
        StringBuilder which = new StringBuilder();
        for (Tour.Step st : p.steps) {
            SkyWindow.Item it = s.find(st.target);
            NightGuide.PlanetNight pn = null;
            for (NightGuide.PlanetNight q : all) if (q.name.equals(st.target)) pn = q;
            if (it == null || pn == null) {
                order = false;
                continue;
            }
            boolean up = it.altDeg >= Tour.MIN_ALT;
            which.append(st.target).append(String.format(Locale.US, " %.0f° up, there till %s; ", it.altDeg, clock(pn.toMs)));
            if (up) {
                if (later || pn.toMs < lastTo) order = false;
                lastTo = pn.toMs;
            } else {
                later = true;
                if (pn.fromMs < lastFrom) order = false;
                lastFrom = pn.fromMs;
            }
        }
        check("those up now first, the one setting soonest leading; then those still to come up", order, which.toString());
        Tour.Run r = new Tour.Run(p);
        r.next(s, cat, ET);
        SkyWindow.Item prev = null;
        StringBuilder bad = new StringBuilder();
        while (!r.over()) {
            Tour.Step st = r.step();
            SkyWindow.Item it = Tour.item(s, cat, st.target);
            Tour.Hop h = prev == null ? null : Tour.hop(prev, it, view(prev.enu, 0));
            String say = Tour.sayFor(st, p, it, h, cat), gw = Tour.words(st.got, p, it, h, cat);
            System.out.println("    Say: " + say + "\n      found: " + gw);
            boolean first = prev == null;
            if (first ? !say.startsWith("Start with " + it.name + ", ") : !(say.startsWith("Now go ") || say.startsWith("Now turn: "))) bad.append(st.target).append(" (say) ");
            String look = written.looks.get(it.name);
            if (look != null && !say.endsWith(look)) bad.append(st.target).append(" (look) ");
            String g = written.gots.get(it.name);
            if (g != null && !gw.equals(g)) bad.append(st.target).append(" (found) ");
            if (!plain(say) || !plain(gw) || st.line == first) bad.append(st.target).append(" (words or line) ");
            r.foundIt();
            prev = it;
            r.next(s, cat, ET);
        }
        check("the first said where to look, each after a hop from the last (or where to turn); each planet's own look and its found line",
                bad.length() == 0, bad.toString());
    }

    // ------------------------------------------------------------------------------------------------

    static void hunt(List<Tour> tours, SkyWindow.Sky s, BrightStars stars) {
        System.out.println("== the Sky Hunt cards and the Star Hopper badge");
        SkyHunt.Deck d = SkyHunt.deck(s, stars);
        List<SkyHunt.Card> tc = d.of(SkyHunt.Set.TOURS);
        HashSet<String> ids = new HashSet<String>(), want = new HashSet<String>();
        for (SkyHunt.Card c : tc) ids.add(c.id);
        for (Tour t : tours) want.add(t.cardId());
        check("a card for each tour in Sky Hunt's deck, in a set of their own (" + SkyHunt.Set.TOURS.title + ")", ids.equals(want) && tc.size() == want.size(),
                ids.toString());
        SkyHunt h = new SkyHunt();
        long ms = MoonshotTest.utc(2026, 12, 14, 5, 0);
        SkyHunt.Card orion = d.get("tour:orion");
        SkyHunt.Outcome o1 = h.caught(d, orion, ms, false, ET, null), o2 = h.caught(d, d.get("tour:hexagon"), ms + 60_000, false, ET, null),
                o3 = h.caught(d, d.get("tour:northstar"), ms + 120_000, false, ET, null);
        check("finishing Orion's tour: a new card, worth " + (orion == null ? 0 : orion.points), o1.fresh && orion != null && orion.points == 60,
                o1.lines().toString());
        check("three tours finished: the Star Hopper badge, and not before", !hasBadge(o1, "hopper") && !hasBadge(o2, "hopper") && hasBadge(o3, "hopper"),
                o3.lines().toString());
        SkyHunt.Badge b = SkyHunt.badge("hopper");
        check("drawn with lines between stars", b != null && "lines".equals(b.shape) && "Star Hopper".equals(b.name), b == null ? "" : b.what);
        SkyHunt k = SkyHunt.fromJson(h.toJson());
        check("kept: the cards and the badge come back from the album's JSON", k.has("tour:orion") && k.has("tour:northstar") && k.badges.containsKey("hopper"), "");
    }

    static boolean hasBadge(SkyHunt.Outcome o, String id) {
        for (SkyHunt.Badge b : o.badges) if (b.id.equals(id)) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------------
    // by hand

    static File catalogFile() {
        String path = System.getenv("SIM_CATALOG");
        File f = path != null ? new File(path) : new File("app/src/main/assets/stars.csv");
        if (!f.exists()) f = new File("/home/claude/night-sky-camera/app/src/main/assets/stars.csv");
        return f;
    }

    /** stars.csv read again on its own: each named star's J2000 place {RA, Dec} (degrees), the brightest of a name; and the deep sky's. */
    static Map<String, double[]> csv(File f) throws Exception {
        Map<String, double[]> m = new HashMap<String, double[]>();
        for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
            if (line.startsWith("#")) continue;
            String[] p = line.split(",", -1);
            if (p.length < 7 || p[6].isEmpty() || m.containsKey(p[6])) continue;
            m.put(p[6], new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])});
        }
        for (Object[] d : DEEP) m.put((String) d[0], new double[]{(Double) d[1], (Double) d[2]});
        return m;
    }

    /** The angle between two places {RA, Dec} (degrees), by the haversine formula. */
    static double hav(double[] p, double[] q) {
        double d1 = p[1] * DEG, d2 = q[1] * DEG, da = (q[0] - p[0]) * DEG;
        double h = Math.pow(Math.sin((d2 - d1) / 2), 2) + Math.cos(d1) * Math.cos(d2) * Math.pow(Math.sin(da / 2), 2);
        return 2 * Math.asin(Math.min(1, Math.sqrt(h))) / DEG;
    }

    /** A J2000 place {RA, Dec} (degrees) brought to the date by precession (Meeus 21.3), and its height (degrees) at {@code ms}. */
    static double altByHand(double[] radec, long ms) {
        double jd = ms / 86_400_000.0 + 2440587.5, t = (jd - 2451545) / 36525;
        double zeta = (2306.2181 * t + 0.30188 * t * t) / 3600 * DEG, z = (2306.2181 * t + 1.09468 * t * t) / 3600 * DEG,
                th = (2004.3109 * t - 0.42665 * t * t) / 3600 * DEG;
        double a0 = radec[0] * DEG, d0 = radec[1] * DEG;
        double a = Math.cos(d0) * Math.sin(a0 + zeta), b = Math.cos(th) * Math.cos(d0) * Math.cos(a0 + zeta) - Math.sin(th) * Math.sin(d0),
                c = Math.sin(th) * Math.cos(d0) * Math.cos(a0 + zeta) + Math.cos(th) * Math.sin(d0);
        return height(Math.atan2(a, b) + z, Math.asin(c), jd);
    }

    /** The Sun's height (degrees) at {@code ms}, by the Astronomical Almanac's short formula (good to about 0.01°). */
    static double sunByHand(long ms) {
        double jd = ms / 86_400_000.0 + 2440587.5, n = jd - 2451545;
        double l = 280.460 + 0.9856474 * n, g = (357.528 + 0.9856003 * n) * DEG;
        double lam = (l + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)) * DEG, eps = (23.439 - 0.0000004 * n) * DEG;
        return height(Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam)), Math.asin(Math.sin(eps) * Math.sin(lam)), jd);
    }

    /** The height (degrees) from LAT, LON of a place of date (radians) at Julian date {@code jd}, by sidereal time (Meeus 12.4). */
    static double height(double ra, double dec, double jd) {
        double t = (jd - 2451545) / 36525;
        double gmst = 280.46061837 + 360.98564736629 * (jd - 2451545) + 0.000387933 * t * t;
        double ha = (gmst + LON) * DEG - ra, lat = LAT * DEG;
        return Math.asin(Math.sin(lat) * Math.sin(dec) + Math.cos(lat) * Math.cos(dec) * Math.cos(ha)) / DEG;
    }

    // ------------------------------------------------------------------------------------------------

    static Tour byId(List<Tour> tours, String id) {
        for (Tour t : tours) if (t.id.equals(id)) return t;
        return null;
    }

    static Tour.Step step(Tour t, String from, String target) {
        if (t == null) return null;
        for (Tour.Step st : t.steps) if (st.from.equals(from) && st.target.equals(target)) return st;
        return null;
    }

    /** A tour's targets, each once. */
    static List<String> targets(Tour t) {
        List<String> out = new ArrayList<String>();
        for (Tour.Step st : t.steps) if (!out.contains(st.target)) out.add(st.target);
        return out;
    }

    static String clock(long ms) {
        return ms > 0 ? SkyWindow.clock(ms, ET) : "never";
    }

    /** The window looking along {@code axis} (east-north-up), the screen's top toward the sky's top, turned by {@code roll}. */
    static SkyWindow.View view(double[] axis, double roll) {
        double[] z = unit(axis.clone());
        double[] up = Math.abs(z[2]) > 0.98 ? new double[]{0, 1, 0} : new double[]{0, 0, 1};
        double[] y = unit(scale(sub(up, scale(z, dot(up, z))), -1)), x = cross(y, z);
        double c = Math.cos(roll), s = Math.sin(roll);
        double[] xr = add(scale(x, c), scale(y, s)), yr = add(scale(y, c), scale(x, -s));
        return new SkyWindow.View(W, H, F, new double[]{xr[0], yr[0], z[0], xr[1], yr[1], z[1], xr[2], yr[2], z[2]});
    }

    /** The angle between two directions on the screen (degrees). */
    static double angle(double ax, double ay, double bx, double by) {
        return Math.abs(Math.toDegrees(Math.atan2(ax * by - ay * bx, ax * bx + ay * by)));
    }

    /** How far the point {@code q} is from the line through {@code a} and {@code b} (pixels). */
    static double lineDist(double[] a, double[] b, double[] q) {
        double dx = b[0] - a[0], dy = b[1] - a[1];
        return Math.abs(dx * (q[1] - a[1]) - dy * (q[0] - a[0])) / Math.hypot(dx, dy);
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] scale(double[] a, double k) {
        return new double[]{a[0] * k, a[1] * k, a[2] * k};
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] unit(double[] a) {
        return scale(a, 1 / Math.sqrt(dot(a, a)));
    }
}
