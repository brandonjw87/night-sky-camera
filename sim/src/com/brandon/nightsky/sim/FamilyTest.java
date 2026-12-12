package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Quests;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Family Hunt's rules (3.10), off the phone, with the albums kept the way the phone keeps them (each hunter's under its
 * own key): a 3.9 album carried over as hunter 1 with nothing lost (every field read against the album as written), and
 * "Not now" changing nothing; two hunters' albums kept apart, every catch the active hunter's, tonight's missions the
 * same for both; "Both saw it" (the other hunter's own points: a new card's, nothing for one they had, the Moon's new
 * phase, their own mission; a family catch counted once); the week from Monday's night to Sunday's (Sunday 11 PM and
 * Monday 11 AM in the old week, Monday 1 PM in the new, against java.time's Mondays); the week's star and a dead heat;
 * the family goal over five weeks (10 the first week, then last week's catches + 2 within 8 to 25, fixed for its week;
 * met once: 100 points each and one patch; the Sky Team badge on the fourth week met); and the JSON.
 * <p>
 * Usage: FamilyTest
 */
public final class FamilyTest {
    static int failed;
    static final double LAT = 39.0, LON = -77.0;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The phone's Sky Hunt preferences: each album under its key, the family under "family". */
    static final Map<String, String> prefs = new HashMap<String, String>();

    /** An album as Sky Hunt 3.9 wrote it (version 1): what hunter 1 starts with. */
    static final String V1 = "{\"v\":1,\"points\":445,\"streak\":2,\"best\":3,\"streakNight\":\"2026-12-04\",\"locked\":4,\"night\":\"2026-12-05\","
            + "\"cards\":[{\"id\":\"planet:Jupiter\",\"first\":1796100000000,\"last\":1796360000000,\"times\":3,\"pts\":50,\"lock\":true,"
            + "\"snap\":\"planet_jupiter.jpg\"},{\"id\":\"moon\",\"first\":1796101000000,\"last\":1796101000000,\"times\":1,\"pts\":20,"
            + "\"lock\":false,\"snap\":\"moon.jpg\"},{\"id\":\"phase:waxing-gibbous\",\"first\":1796101000000,\"last\":1796101000000,\"times\":1,"
            + "\"pts\":20,\"lock\":false,\"snap\":\"phase_waxing_gibbous.jpg\"},{\"id\":\"con:Ori\",\"first\":1796190000000,\"last\":1796190000000,"
            + "\"times\":1,\"pts\":20,\"lock\":true,\"snap\":\"con_ori.jpg\"},{\"id\":\"day:sundog\",\"first\":1796230000000,"
            + "\"last\":1796230000000,\"times\":1,\"pts\":50,\"lock\":false,\"snap\":\"day_sundog.jpg\"}],"
            + "\"missions\":[{\"id\":\"con:Cas\",\"words\":\"Find Cassiopeia, the Queen\",\"level\":0,\"pts\":50,\"done\":true,\"at\":1796360000000},"
            + "{\"id\":\"planet:Saturn\",\"words\":\"Catch Saturn, the ringed planet\",\"level\":1,\"pts\":75,\"done\":false,\"at\":0},"
            + "{\"id\":\"planet:Uranus\",\"words\":\"Catch Uranus, the planet tipped on its side\",\"level\":2,\"pts\":100,\"done\":false,\"at\":0}],"
            + "\"badges\":[{\"id\":\"first\",\"at\":1796100000000},{\"id\":\"locked\",\"at\":1796360000000}]}";

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        SkyWindow.Sky sky = SkyWindow.sky(cat, MoonshotTest.utc(2026, 12, 8, 2, 0), LAT, LON, true);
        SkyHunt.Deck d = SkyHunt.deck(sky, stars);
        SkyHunt.Card vega = d.get("star:Vega"), saturn = d.get("planet:Saturn"), jupiter = d.get("planet:Jupiter"), moon = d.get("moon");
        SkyHunt.Card crescent = d.get("phase:waning-crescent");

        System.out.println("== a 3.9 album, carried over as hunter 1");
        prefs.put("hunt", V1);
        Family f0 = family();
        check("no family yet: one hunter, the album there already, not asked", f0.hunters.size() == 1 && f0.active == 1 && !f0.isFamily()
                && !f0.asked, f0.toJson());
        SkyHunt old = load(f0.activeHunter().id);
        check("read as hunter 1, from where it always was (its snapshots in the hunt folder itself)", old.hunter == 1
                && "hunt".equals(Family.albumKey(1)) && "".equals(Family.snapFolder(1)), "");
        String diff = v1Diff(old);
        check("every field of the 3.9 album read as it was written", diff.isEmpty(), diff);
        check("no nights in a 3.9 album: its week starts now", old.nights.isEmpty(), "");
        // "Add a second hunter?" ... "Not now"
        f0.asked = true;
        save(f0);
        Family fn = family();
        check("\"Not now\": one hunter still, never asked again, the album untouched", fn.hunters.size() == 1 && fn.asked && !fn.isFamily()
                && V1.equals(prefs.get("hunt")) && prefs.size() == 2, prefs.keySet().toString());
        // kept again, as version 2: nothing lost
        save(old);
        String v2 = prefs.get("hunt");
        SkyHunt again = load(1);
        String diff2 = v1Diff(again);
        check("kept as version 2 and read back: nothing lost", v2.contains("\"v\":2") && v2.contains("\"nights\":[]") && diff2.isEmpty()
                && again.toJson().equals(v2), diff2);
        // one hunter: catches tallied by the night, but no family goal
        long mon930 = MoonshotTest.utc(2026, 12, 8, 2, 30);
        SkyHunt.Outcome o1 = catchNow(d, "star:Vega", mon930, false);
        SkyHunt h1 = load(1);
        int[] n7 = h1.nights.get("2026-12-07");
        check("one hunter: a catch on Monday 7 December's night is tallied there, and there's no family goal", o1.fresh && n7 != null
                && n7[0] == vega.points && n7[1] == 1 && family().goals.isEmpty(), n7 == null ? "no night" : n7[0] + " points, " + n7[1] + " catch");

        System.out.println("== two hunters, their albums apart");
        Family f = family();
        f.hunters.get(0).name = Family.clean("Dad");
        Family.Hunter sam = f.add("  Sam ");
        save(f);
        check("Sam added: hunter 2, his album under \"hunt:2\", his snapshots in \"2/\", his own colour", sam != null && sam.id == 2
                && "Sam".equals(sam.name) && "hunt:2".equals(Family.albumKey(2)) && "2/".equals(Family.snapFolder(2))
                && sam.colour != f.hunter(1).colour && family().isFamily(), sam == null ? "none" : sam.id + " " + sam.name);
        String n1 = "2026-12-07";
        SkyHunt dad = load(1);
        dad.setNight(n1, missions());
        save(dad);
        switchTo(2);
        SkyHunt sm = load(2);
        check("Sam's turn: the same three missions tonight, none done yet", n1.equals(sm.night) && ids(sm.missions).equals(ids(dad.missions))
                && sm.missions.size() == 3 && sm.missionsDone() == 0, ids(sm.missions));
        long t2 = mon930 + 10 * 60_000L;
        SkyHunt.Outcome o2 = catchNow(d, "planet:Saturn", t2, false);
        SkyHunt dadNow = load(1), samNow = load(2);
        check("Sam's catch is his: Saturn and its mission in his album (+" + (saturn.points + 75) + "), not in Dad's", o2.fresh
                && o2.points == saturn.points + 75 && samNow.has("planet:Saturn") && !dadNow.has("planet:Saturn"), o2.lines().toString());
        check("and Dad's are Dad's: Vega and his 3.9 cards, none of them in Sam's", dadNow.has("star:Vega") && dadNow.has("planet:Jupiter")
                && dadNow.has("day:sundog") && !samNow.has("star:Vega") && !samNow.has("planet:Jupiter") && samNow.caught.size() == 1
                && dadNow.points == 445 + vega.points, "Sam has " + samNow.caught.keySet());

        System.out.println("== Both saw it");
        SkyHunt.Outcome b1 = bothSaw(d, 2, 1, o2, t2);
        dadNow = load(1);
        SkyHunt.Caught ds = dadNow.caught.get("planet:Saturn");
        check("Saturn for Dad too, at the same moment: his own points, the card and his own mission (+" + (saturn.points + 75) + ")", b1.fresh
                && b1.points == saturn.points + 75 && ds != null && ds.firstMs == t2 && dadNow.missionsDone() == 1, b1.lines().toString());
        SkyHunt.Outcome o3 = catchNow(d, "star:Vega", t2 + 60_000L, false);
        SkyHunt.Outcome b2 = bothSaw(d, 2, 1, o3, t2 + 60_000L);
        dadNow = load(1);
        check("Vega, which Dad had: Sam's new card (+" + vega.points + "), nothing for Dad (but seen again)", o3.fresh && o3.points == vega.points
                && !b2.fresh && b2.points == 0 && dadNow.caught.get("star:Vega").times == 2, b2.lines().toString());
        SkyHunt.Outcome o4 = catchNow(d, "planet:Jupiter", t2 + 120_000L, true);
        SkyHunt.Outcome b3 = bothSaw(d, 2, 1, o4, t2 + 120_000L);
        check("Jupiter, the stars checking it: double for Sam (+" + 2 * jupiter.points + "); Dad had it checked already: nothing", o4.fresh
                && o4.locked && o4.points == 2 * jupiter.points && b3.points == 0 && !b3.lockUpgrade, b3.lines().toString());
        long t5 = t2 + 180_000L;
        SkyHunt smm = load(2);
        SkyHunt.Outcome o5 = smm.caught(d, moon, t5, false, ET, crescent.id);
        save(smm);
        afterCatch(smm, t5);
        SkyHunt.Outcome b4 = bothSaw(d, 2, 1, o5, t5);
        dadNow = load(1);
        check("the Moon, a waning crescent: Sam both cards (+" + (moon.points + crescent.points) + "); Dad had the Moon, so only the crescent (+"
                + crescent.points + ")", o5.points == moon.points + crescent.points && b4.points == crescent.points && b4.phaseFresh
                && dadNow.has(crescent.id) && dadNow.caught.get(crescent.id).firstMs == t5, b4.lines().toString());
        List<SkyHunt> both = Arrays.asList(load(1), load(2));
        check("the family's catches this week: each catch once (Dad 1 before Sam came, Sam 4; Both saw it adds none)",
                Family.catches(both, n1) == 5 && Family.catches(both.get(0), n1) == 1 && Family.catches(both.get(1), n1) == 4,
                Family.catches(both.get(0), n1) + " + " + Family.catches(both.get(1), n1));
        int dadWeek = vega.points + b1.points + b2.points + b3.points + b4.points, samWeek = o2.points + o3.points + o4.points + o5.points;
        check("this week's scores: the points each made (Dad 135, Sam 205)", Family.score(both.get(0), n1) == dadWeek && dadWeek == 135
                && Family.score(both.get(1), n1) == samWeek && samWeek == 205, Family.score(both.get(0), n1) + " and " + Family.score(both.get(1), n1));
        check("the week's star: Sam's", Family.star(both, n1) == 2 && !Family.deadHeat(both, n1)
                && "★ Sam leads with 205 points".equals(family().starWords(both, n1, false)), family().starWords(both, n1, false));
        Family.Goal g1 = family().goals.get(n1);
        check("the family goal, its first week: 10 catches, 5 so far", g1 != null && g1.target == 10 && g1.got == 5 && !g1.met,
                g1 == null ? "none" : g1.got + " of " + g1.target);

        System.out.println("== the week: Monday's night to Sunday's");
        long sun11pm = MoonshotTest.utc(2026, 12, 14, 4, 0), mon11am = MoonshotTest.utc(2026, 12, 14, 16, 0), mon1pm = MoonshotTest.utc(2026, 12, 14, 18, 0);
        String wSun = Family.weekOf(SkyHunt.nightOf(sun11pm, ET)), wMonAm = Family.weekOf(SkyHunt.nightOf(mon11am, ET)),
                wMonPm = Family.weekOf(SkyHunt.nightOf(mon1pm, ET));
        check("Sunday 13 December, 11 PM: the week of Monday 7th", "2026-12-07".equals(wSun), wSun);
        check("Monday 14th, 11 AM: still Sunday's night, the same week", "2026-12-07".equals(wMonAm), wMonAm);
        check("Monday 14th, 1 PM: Monday's night, a new week", "2026-12-14".equals(wMonPm), wMonPm);
        SkyHunt e = new SkyHunt();
        SkyHunt.Outcome ea = e.caught(d, d.get("con:Cyg"), sun11pm, false, ET, null), eb = e.caught(d, d.get("con:Lyr"), mon1pm, false, ET, null);
        check("a catch at Sunday 11 PM scores in the old week, one at Monday 1 PM in the new", Family.score(e, "2026-12-07") == ea.points
                && Family.score(e, "2026-12-14") == eb.points && Family.catches(e, "2026-12-07") == 1 && Family.catches(e, "2026-12-14") == 1, "");
        List<String> nyw = Family.nightsOf("2026-12-28");
        check("a week across the new year: Monday 28 December to Sunday 3 January", nyw.equals(Arrays.asList("2026-12-28", "2026-12-29",
                "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03")) && "2026-12-28".equals(Family.weekOf("2027-01-03")), nyw.toString());
        long dst = MoonshotTest.utc(2026, 3, 9, 3, 0);
        check("the clocks going forward (Sunday 8 March, 11 PM): Sunday's night, the week of 2 March", "2026-03-02".equals(Family.weekOf(SkyHunt.nightOf(dst, ET))),
                SkyHunt.nightOf(dst, ET));
        int wrong = 0;
        String first = "";
        LocalDate day = LocalDate.of(2026, 11, 1);
        for (int k = 0; k < 400; k++, day = day.plusDays(1)) {
            String truth = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
            if (!truth.equals(Family.weekOf(day.toString()))) {
                wrong++;
                if (first.isEmpty()) first = day + ": " + Family.weekOf(day.toString()) + ", not " + truth;
            }
        }
        check("400 nights, each in the week of the Monday on or before it", wrong == 0, first);
        check("nights left: 7 on Monday, 3 on Friday, 1 on Sunday", Family.nightsLeft("2026-12-07") == 7 && Family.nightsLeft("2026-12-11") == 3
                && Family.nightsLeft("2026-12-13") == 1, "");

        System.out.println("== the week's star");
        SkyHunt a = new SkyHunt(), b = new SkyHunt();
        a.hunter = 1;
        b.hunter = 2;
        List<SkyHunt> ab = Arrays.asList(a, b);
        Family fam = family();
        check("nobody's scored: no star", Family.star(ab, n1) == 0 && !Family.deadHeat(ab, n1) && fam.starWords(ab, n1, false).startsWith("No points"), "");
        Family.tally(a, "2026-12-08", 120, 2);
        Family.tally(b, "2026-12-09", 90, 3);
        check("120 to 90: Dad's star", Family.star(ab, n1) == 1 && "★ Dad leads with 120 points".equals(fam.starWords(ab, n1, false))
                && "Last week's ★: Dad, with 120 points".equals(fam.starWords(ab, n1, true)), fam.starWords(ab, n1, false));
        Family.tally(b, "2026-12-13", 30, 1);
        check("120 to 120: \"Dead heat!\"", Family.star(ab, n1) == 0 && Family.deadHeat(ab, n1) && "Dead heat! 120 points each".equals(fam.starWords(ab, n1, false)),
                fam.starWords(ab, n1, false));
        Family.tally(a, "2026-12-14", 500, 1);
        check("and points the next Monday afternoon belong to the next week", Family.deadHeat(ab, n1) && Family.score(a, "2026-12-14") == 500, "");

        System.out.println("== the family goal, five weeks");
        prefs.clear();
        Family g = new Family();
        g.hunters.get(0).name = "Dad";
        g.add("Sam");
        g.asked = true;
        save(g);
        int[] earned = new int[3];
        // week 1: 12 catches between them; met at the 10th
        List<Integer> met1 = week(d, "2026-12-07", 12, earned);
        Family gf = family();
        Family.Goal w1 = gf.goals.get("2026-12-07");
        SkyHunt dad1 = load(1), sam1 = load(2);
        check("week 1: the target 10, met by the 10th catch, once", w1 != null && w1.target == 10 && w1.got == 12 && w1.met
                && met1.equals(Arrays.asList(10)), w1 == null ? "none" : w1.got + " of " + w1.target + ", met at " + met1);
        check("met: 100 points each, on the week's score too, and just once", dad1.points == earned[1] + 100 && sam1.points == earned[2] + 100
                && Family.score(dad1, "2026-12-07") + Family.score(sam1, "2026-12-07") == earned[1] + earned[2] + 200,
                dad1.points + " and " + sam1.points + " for " + earned[1] + " and " + earned[2] + " in cards");
        check("the week's patch: one", gf.patches().size() == 1 && gf.weeksMet() == 1 && "2026-12-07".equals(gf.patches().get(0).week)
                && Family.patch(gf.patches().get(0)).name.equals("Week of 7 Dec"), gf.patches().size() + " patches");
        // week 2: target 12 + 2; three catches and a Both saw it (no new catch)
        List<Integer> met2 = week(d, "2026-12-14", 3, earned);
        Family f2 = family();
        Family.Goal w2 = f2.goals.get("2026-12-14");
        // a card new to both: Sam's catch, and Dad saw it too (his points, but no new catch for the family)
        SkyHunt.Card extra = next(d, load(1), load(2));
        long late = evening("2026-12-17") + 3 * 3600_000L;
        switchTo(2);
        SkyHunt.Outcome xo = catchNow(d, extra.id, late, false);
        SkyHunt.Outcome xb = bothSaw(d, 2, 1, xo, late);
        Family f2b = family();
        List<SkyHunt> two = Arrays.asList(load(1), load(2));
        w2 = f2b.goal("2026-12-14", two);
        check("week 2: last week's 12 + 2 = 14; 4 catches, Dad's Both saw it no new one (his +" + xb.points + " all the same): not met",
                w2 != null && w2.target == 14 && w2.got == 4 && !w2.met && met2.isEmpty() && xo.fresh && xb.fresh && xb.points == extra.points,
                w2 == null ? "none" : w2.got + " of " + w2.target);
        // the target is the week's own: last week's catches changing later doesn't move it
        Family.tally(two.get(0), "2026-12-08", 0, 5);
        int ruleNow = f2b.target("2026-12-14", two);
        Family.Goal w2b = f2b.goal("2026-12-14", two);
        check("a week's target stays as it was made (with 5 more catches found in week 1, the rule would say " + ruleNow + " now)",
                w2b.target == 14 && ruleNow == 19, "");
        // week 3: 4 + 2 = 6, kept at 8; a big week of 30
        List<Integer> met3 = week(d, "2026-12-21", 30, earned);
        Family.Goal w3 = family().goals.get("2026-12-21");
        check("week 3: last week's 4 + 2 is 6, kept at least 8; met at the 8th catch", w3 != null && w3.target == 8 && w3.met
                && met3.equals(Arrays.asList(8)), w3 == null ? "none" : w3.target + ", met at " + met3);
        // week 4: 30 + 2, kept at most 25
        List<Integer> met4 = week(d, "2026-12-28", 25, earned);
        Family f4 = family();
        Family.Goal w4 = f4.goals.get("2026-12-28");
        check("week 4: last week's 30 + 2 is 32, kept at most 25; met at the 25th", w4 != null && w4.target == 25 && w4.met
                && met4.equals(Arrays.asList(25)), w4 == null ? "none" : w4.target + ", met at " + met4);
        check("three weeks met: no Sky Team yet", f4.weeksMet() == 3 && !load(1).badges.containsKey(Family.TEAM) && !load(2).badges.containsKey(Family.TEAM), "");
        // week 5: the fourth met: the Sky Team badge for both
        Family.Met[] team = new Family.Met[1];
        List<Integer> met5 = week(d, "2027-01-04", 26, earned, team);
        Family f5 = family();
        SkyHunt dad5 = load(1), sam5 = load(2);
        check("week 5: met a fourth time: the Sky Team badge for Dad and Sam, kept in their albums", met5.equals(Arrays.asList(25))
                && f5.weeksMet() == 4 && team[0] != null && team[0].team.equals(Arrays.asList(1, 2)) && dad5.badges.containsKey(Family.TEAM)
                && sam5.badges.containsKey(Family.TEAM) && SkyHunt.badge(Family.TEAM) != null, team[0] == null ? "not met" : "team " + team[0].team);
        check("patches: the four weeks met, newest first", f5.patches().size() == 4 && "2027-01-04".equals(f5.patches().get(0).week)
                && "2026-12-07".equals(f5.patches().get(3).week), "");
        check("each hunter's points: their cards' and 100 for each of the four weeks met", dad5.points == earned[1] + xb.points + 400
                && sam5.points == earned[2] + xo.points + 400, dad5.points + " (cards " + (earned[1] + xb.points) + "), " + sam5.points
                + " (cards " + (earned[2] + xo.points) + ")");

        System.out.println("== kept");
        String fj = f5.toJson();
        Family fb = Family.fromJson(fj);
        check("the family kept and read back the same: hunters, who's hunting, the goals", fb.toJson().equals(fj) && fb.hunters.size() == 2
                && "Dad".equals(fb.hunter(1).name) && "Sam".equals(fb.hunter(2).name) && fb.hunter(2).colour == f5.hunter(2).colour
                && fb.active == f5.active && fb.asked && fb.goals.size() == 5 && fb.weeksMet() == 4, fj.length() + " characters");
        String sj = sam5.toJson();
        SkyHunt sb = SkyHunt.fromJson(sj);
        check("an album (version 2) kept and read back the same, its nights too", sb.toJson().equals(sj) && sb.nights.size() == sam5.nights.size()
                && sb.badges.containsKey(Family.TEAM), sam5.nights.size() + " nights");
        SkyHunt many = new SkyHunt();
        LocalDate nd = LocalDate.of(2026, 9, 1);
        for (int k = 0; k < 100; k++) Family.tally(many, nd.plusDays(k).toString(), 10, 1);
        SkyHunt manyBack = SkyHunt.fromJson(many.toJson());
        check("only the last 70 nights kept", many.nights.size() == 70 && nd.plusDays(30).toString().equals(many.nights.firstKey())
                && manyBack.nights.size() == 70, many.nights.firstKey());
        Family bad = Family.fromJson("{\"hunters\": [nonsense");
        check("a damaged family record: one hunter, without an error", bad.hunters.size() == 1 && bad.active == 1 && !bad.isFamily(), "");
        Family lost = Family.fromJson("{\"active\":3,\"hunters\":[{\"id\":2,\"name\":\"Sam\",\"colour\":\"#FF8A65\"}]}");
        check("hunter 1 always there; one gone from the list isn't hunting", lost.hunter(1) != null && lost.hunter(2) != null && lost.active == 1
                && lost.hunters.get(0).id == 1, lost.toJson());
        Family four = new Family();
        Family.Hunter h2 = four.add("Sam"), h3 = four.add("Mia"), h4 = four.add("Max"), h5 = four.add("Zoe");
        four.active = 3;
        boolean noFirst = !four.remove(1), gone = four.remove(3);
        check("four hunters at most, each their own colour; hunter 1 stays; the one removed hands the hunt back to hunter 1",
                h2 != null && h3 != null && h4 != null && h5 == null && h2.colour != h3.colour && h3.colour != h4.colour && four.hunter(1).colour != h4.colour
                        && noFirst && gone && four.active == 1 && four.hunters.size() == 3, "");
        check("names tidied: \"  Sam   the  Great Explorer \" kept as 16 letters", "Sam the Great Ex".equals(Family.clean("  Sam   the  Great Explorer ")),
                Family.clean("  Sam   the  Great Explorer "));

        System.out.println("== 3.12 Sky Quests: each cloudy evening takes a seventh off the goal");
        boolean never = true;
        for (int t = Family.MIN_TARGET; t <= Family.MAX_TARGET; t++) {
            for (int c = 0; c <= 7; c++) {
                int gl = Quests.goal(t, c);
                never &= gl <= t && gl >= Math.min(t, Quests.MIN_GOAL) && (c > 0 || gl == t);
            }
        }
        check("the goal: a target of 21 with 3 cloudy evenings is 12, with 7 is 5; never over the target nor under 5", Quests.goal(21, 3) == 12
                && Quests.goal(21, 7) == 5 && never, Quests.goal(21, 3) + ", " + Quests.goal(21, 7));
        // the week of 11 January 2027: its target made 21, three cloudy evenings (and a frozen day that wasn't one) in Dad's album
        Family f6 = family();
        Family.Goal g6 = f6.goal("2027-01-11", Arrays.asList(load(1), load(2)));
        g6.target = 21;
        save(f6);
        SkyHunt dad6 = load(1);
        for (String night : new String[]{"2027-01-11", "2027-01-12", "2027-01-13"}) dad6.quests.sky.put(night, Quests.CLOUDY);
        dad6.quests.sky.put("2027-01-14", Quests.FROZEN);
        dad6.quests.sky.put("2027-01-04", Quests.CLOUDY);
        save(dad6);
        List<Integer> met6 = week(d, "2027-01-11", 14, earned);
        Family.Goal w6 = family().goals.get("2027-01-11");
        check("a target of 21 and 3 cloudy evenings: the goal down to 12, met at the 12th catch", w6 != null && w6.target == 21 && w6.cloudy == 3
                && w6.goalNow() == 12 && w6.met && met6.equals(Arrays.asList(12)), w6 == null ? "none" : w6.cloudy + " cloudy, goal " + w6.goalNow()
                + ", met at " + met6);
        Family fk = Family.fromJson(family().toJson());
        check("  kept with the goal: its cloudy evenings", fk.goals.get("2027-01-11") != null && fk.goals.get("2027-01-11").cloudy == 3
                && fk.goals.get("2027-01-04").cloudy == 0, "");
        Family nf = new Family();
        nf.add("Sam");
        SkyHunt a1 = new SkyHunt(), a2 = new SkyHunt();
        a2.hunter = 2;
        Family.Goal clearWeek = nf.goal("2027-01-11", Arrays.asList(a1, a2));
        a1.quests.sky.put("2027-01-19", Quests.CLOUDY);
        a2.quests.sky.put("2027-01-20", Quests.CLOUDY);
        Family nf2 = new Family();
        nf2.add("Sam");
        Family.Goal cloudyWeek = nf2.goal("2027-01-18", Arrays.asList(a1, a2));
        check("a family's first week: still 10 (and 7 to meet with 2 cloudy evenings: the goal, not the target)", clearWeek.target == 10
                && clearWeek.goalNow() == 10 && cloudyWeek.target == 10 && cloudyWeek.goalNow() == 7, cloudyWeek.target + ", " + cloudyWeek.goalNow());
        SkyHunt dadOwl = load(1);
        dadOwl.badges.put("owl", 1796360000000L);
        save(dadOwl);
        switchTo(2);
        catchNow(d, next(d, load(1), load(2)).id, evening("2027-01-16") + 3600_000L, false);
        switchTo(1);
        SkyHunt dadBack = load(1), samBack = load(2);
        check("Night Owl, earned before 3.12: kept through turns and a catch, shown to its hunter (and not to Sam)", dadBack.badges.containsKey("owl")
                && Quests.badgesFor(dadBack).contains(SkyHunt.badge("owl")) && !Quests.badgesFor(samBack).contains(SkyHunt.badge("owl")), "");
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------
    // the phone's way: albums by key, the active hunter's catch, the goal checked after

    static Family family() {
        return Family.fromJson(prefs.get("family"));
    }

    static void save(Family f) {
        prefs.put("family", f.toJson());
    }

    static SkyHunt load(int hunter) {
        SkyHunt h = SkyHunt.fromJson(prefs.get(Family.albumKey(hunter)));
        h.hunter = hunter;
        return h;
    }

    static void save(SkyHunt h) {
        prefs.put(Family.albumKey(h.hunter), h.toJson());
    }

    /** Another hunter's turn, as the phone switches: tonight's missions shared with them. */
    static void switchTo(int id) {
        Family f = family();
        SkyHunt was = load(f.active), now = load(id);
        f.active = id;
        save(f);
        if (Family.shareMissions(was, now)) save(now);
    }

    /** A catch, as the phone makes one: into the active hunter's album, kept, then the family's goal checked. */
    static SkyHunt.Outcome catchNow(SkyHunt.Deck d, String id, long ms, boolean locked) {
        SkyHunt h = load(family().activeHunter().id);
        SkyHunt.Outcome o = h.caught(d, d.get(id), ms, locked, ET, null);
        save(h);
        afterCatch(h, ms);
        return o;
    }

    static Family.Met afterCatch(SkyHunt h, long ms) {
        Family f = family();
        if (!f.isFamily()) return null;
        List<SkyHunt> all = new ArrayList<SkyHunt>();
        for (Family.Hunter hu : f.hunters) all.add(hu.id == h.hunter ? h : load(hu.id));
        Family.Met m = f.check(all, ms, ET);
        if (m != null) for (SkyHunt a : all) save(a);
        save(f);
        return m;
    }

    /** "Both saw it" on the banner: hunter {@code to} given hunter {@code from}'s catch. */
    static SkyHunt.Outcome bothSaw(SkyHunt.Deck d, int from, int to, SkyHunt.Outcome o, long atMs) {
        SkyHunt fh = load(from), th = load(to);
        SkyHunt.Outcome got = Family.bothSaw(d, fh, th, o.card, o.phase != null ? o.phase.id : null, o.locked, atMs, ET);
        save(th);
        return got;
    }

    /** {@code n} new catches in a week, the hunters taking turns, spread over its nights; which catches met the goal (1 on). */
    static List<Integer> week(SkyHunt.Deck d, String week, int n, int[] earned) {
        return week(d, week, n, earned, new Family.Met[1]);
    }

    static List<Integer> week(SkyHunt.Deck d, String week, int n, int[] earned, Family.Met[] last) {
        List<Integer> met = new ArrayList<Integer>();
        List<String> nights = Family.nightsOf(week);
        for (int i = 0; i < n; i++) {
            int who = i % 2 + 1;
            switchTo(who);
            SkyHunt h = load(who);
            SkyHunt.Card c = next(d, h);
            long t = evening(nights.get(i * 7 / n)) + i * 60_000L;
            SkyHunt.Outcome o = h.caught(d, c, t, false, ET, null);
            earned[who] += o.points;
            save(h);
            Family.Met m = afterCatch(h, t);
            if (m != null) {
                met.add(i + 1);
                last[0] = m;
            }
        }
        return met;
    }

    /** The next card none of these hunters has (not the Moon or a phase: those come together). */
    static SkyHunt.Card next(SkyHunt.Deck d, SkyHunt... hs) {
        for (SkyHunt.Card c : d.cards) {
            if (c.set == SkyHunt.Set.PHASES || "moon".equals(c.id)) continue;
            boolean had = false;
            for (SkyHunt h : hs) had |= h.has(c.id);
            if (!had) return c;
        }
        return null;
    }

    /** 7 PM in the eastern US on a night's evening. */
    static long evening(String night) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 19, 0);
        return c.getTimeInMillis();
    }

    /** Tonight's three missions, as the night's sky would give them. */
    static List<SkyHunt.Mission> missions() {
        List<SkyHunt.Mission> ms = new ArrayList<SkyHunt.Mission>();
        String[][] m = {{"con:Cas", "Find Cassiopeia, the Queen", "0", "50"}, {"planet:Saturn", "Catch Saturn, the ringed planet", "1", "75"},
                {"planet:Uranus", "Catch Uranus, the planet tipped on its side", "2", "100"}};
        for (String[] x : m) {
            SkyHunt.Mission mm = new SkyHunt.Mission();
            mm.id = x[0];
            mm.words = x[1];
            mm.level = Integer.parseInt(x[2]);
            mm.points = Integer.parseInt(x[3]);
            ms.add(mm);
        }
        return ms;
    }

    static String ids(List<SkyHunt.Mission> ms) {
        StringBuilder b = new StringBuilder();
        for (SkyHunt.Mission m : ms) b.append(m.id).append(m.done ? "+" : "").append(' ');
        return b.toString().trim();
    }

    /** What differs from the 3.9 album as written ("" if nothing). */
    static String v1Diff(SkyHunt h) {
        StringBuilder w = new StringBuilder();
        if (h.points != 445 || h.streak != 2 || h.bestStreak != 3 || !"2026-12-04".equals(h.streakNight) || h.lockedCatches != 4
                || !"2026-12-05".equals(h.night)) w.append("totals; ");
        Object[][] cards = {{"planet:Jupiter", 1796100000000L, 1796360000000L, 3, 50, true, "planet_jupiter.jpg"},
                {"moon", 1796101000000L, 1796101000000L, 1, 20, false, "moon.jpg"},
                {"phase:waxing-gibbous", 1796101000000L, 1796101000000L, 1, 20, false, "phase_waxing_gibbous.jpg"},
                {"con:Ori", 1796190000000L, 1796190000000L, 1, 20, true, "con_ori.jpg"},
                {"day:sundog", 1796230000000L, 1796230000000L, 1, 50, false, "day_sundog.jpg"}};
        if (h.caught.size() != cards.length) w.append(h.caught.size()).append(" cards; ");
        int i = 0;
        for (SkyHunt.Caught k : h.caught.values()) {
            if (i >= cards.length) break;
            Object[] c = cards[i++];
            if (!c[0].equals(k.id) || (Long) c[1] != k.firstMs || (Long) c[2] != k.lastMs || (Integer) c[3] != k.times || (Integer) c[4] != k.points
                    || (Boolean) c[5] != k.locked || !c[6].equals(k.snap)) w.append(k.id).append("; ");
        }
        if (!"con:Cas+ planet:Saturn planet:Uranus".equals(ids(h.missions)) || h.missions.get(0).doneMs != 1796360000000L
                || !"Find Cassiopeia, the Queen".equals(h.missions.get(0).words) || h.missions.get(1).points != 75 || h.missions.get(2).level != 2) {
            w.append("missions ").append(ids(h.missions)).append("; ");
        }
        if (!"[first, locked]".equals(h.badges.keySet().toString()) || h.badges.get("first") != 1796100000000L || h.badges.get("locked") != 1796360000000L) {
            w.append("badges ").append(h.badges.keySet()).append("; ");
        }
        return w.toString();
    }
}
