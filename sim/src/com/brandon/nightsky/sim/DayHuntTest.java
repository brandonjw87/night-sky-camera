package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.BothSawOffer;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.DayHunt;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.Tonight;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * The Day tab and the Hunt tab working together (3.11), off the phone. The day sets: every set is either a day set or
 * the Sky Window's, each day set's list is the deck's set card for card, and the Day tab's total is the deck's day
 * cards counted one by one, the number the Hunt tab's How to play says too; the Day tab's card counts every day set (the
 * Rainbow Lab's, the transits' and the day stars' among them). Each day card still out there has the tool that catches
 * it (the Halo Hunter's own features' cards the Halo Hunter's). Tonight's missions by day: from the minute the Sun is 4°
 * down (checked against the Sun's own height and the almanac's dusk), nothing after dark, last night's in the morning,
 * none on a summer night at 70°N. And "Both saw it" on the Day tab: a Sunshot's cards offered together, given to hunter
 * 2 at hunter 2's own points (nothing for one they had), at the same moments, not another catch for the family goal; a
 * new offer after a ✓ or after 8 seconds; a foil carried over in a rare sky; with one hunter, nothing offered.
 * <p>
 * Usage: DayHuntTest
 */
public final class DayHuntTest {
    static int failed;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The sets the Sky Window catches (or the window's tours and meteor watches): not the Day tab's. */
    static final Set<SkyHunt.Set> WINDOW = EnumSet.of(SkyHunt.Set.SOLAR, SkyHunt.Set.PHASES, SkyHunt.Set.STARS, SkyHunt.Set.CONSTELLATIONS,
            SkyHunt.Set.TOURS, SkyHunt.Set.DEEP, SkyHunt.Set.HOLES, SkyHunt.Set.HIDDEN, SkyHunt.Set.CRAFT, SkyHunt.Set.SATS, SkyHunt.Set.SHOWERS,
            SkyHunt.Set.METEORS,
            SkyHunt.Set.VARIABLES, // the Demon Star (3.11): measured in a night session's frames, so the night side's
            SkyHunt.Set.COMETS, // 3.12 Comet: found in the Sky Window, photographed at night
            SkyHunt.Set.LOOPS); // 3.12 Mars goes backwards: the loop's points, measured at night

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        return MoonshotTest.utc(y, mo, d, h, mi);
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        // Jupiter's opposition night (11 February 2027), midnight in the eastern US: a rare sky for the foils
        long tj = utc(2027, 2, 11, 5, 0);
        SkyWindow.Sky sj = SkyWindow.sky(cat, tj, 39.0, -77.0, true);
        SkyHunt.Deck d = SkyHunt.deck(sj, stars);
        sets(d);
        tools(d);
        missions();
        bothSaw(d, sj, tj);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    static boolean isDay(SkyHunt.Set s) {
        return Arrays.asList(SkyHunt.DAY_SETS).contains(s);
    }

    // ------------------------------------------------------------------------------------------------

    static void sets(SkyHunt.Deck d) {
        System.out.println("== the day sets: one list, both tabs");
        StringBuilder odd = new StringBuilder();
        for (SkyHunt.Set s : SkyHunt.Set.values()) {
            boolean day = isDay(s), window = WINDOW.contains(s);
            if (day == window) odd.append(s).append(day ? " (both) " : " (neither) ");
        }
        check("every set is the Day tab's or the Sky Window's, none both: a new set has to be put in one", odd.length() == 0, odd.toString());
        // each day set's list (what the tabs count, without the deck) is the deck's set, card for card
        StringBuilder sizes = new StringBuilder(), wrong = new StringBuilder();
        int bySets = 0;
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) {
            String[][] listed = SkyHunt.dayCards(s);
            List<SkyHunt.Card> inDeck = d.of(s);
            bySets += inDeck.size();
            sizes.append(s.name().toLowerCase(Locale.US)).append(' ').append(inDeck.size()).append(", ");
            HashSet<String> a = new HashSet<String>(), b = new HashSet<String>();
            if (listed != null) for (String[] c : listed) a.add(c[0]);
            for (SkyHunt.Card c : inDeck) b.add(c.id);
            if (listed == null || !a.equals(b)) wrong.append(s).append(' ');
        }
        System.out.println("  " + sizes);
        check("each day set's list is the deck's set, card for card (the rainbows', the transits' and the day stars' too)", wrong.length() == 0,
                wrong.toString());
        // the deck's day cards, counted one by one
        int oneByOne = 0;
        for (SkyHunt.Card c : d.cards) if (isDay(c.set)) oneByOne++;
        int total = DayHunt.total();
        check("the Day tab's total is the sum of the day sets, and the deck's day cards one by one (" + total + ")", total == bySets
                && total == oneByOne && total > 0, total + " vs " + bySets + " by set, " + oneByOne + " one by one");
        check("the Rainbow Lab's 14, the transits' 12 and the day stars' 11 are in it", d.of(SkyHunt.Set.RAINBOW).size() == 14
                && d.of(SkyHunt.Set.TRANSITS).size() == 12 && d.of(SkyHunt.Set.DAYSTARS).size() == 11 && isDay(SkyHunt.Set.RAINBOW)
                && isDay(SkyHunt.Set.TRANSITS) && isDay(SkyHunt.Set.DAYSTARS), "");
        String how = DayHunt.byDayWords();
        check("the Hunt tab's How to play says the same number, and that the window catches the Moon and planes by day",
                how.contains("catch " + total + " daytime cards") && how.contains("only the Moon and planes"), how);

        // the Day tab's card, for an album with one card of each day set and two of the window's
        SkyHunt h = new SkyHunt();
        long t = utc(2026, 12, 9, 17, 0);
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) h.caught(d, d.of(s).get(0), t, false, ET, null);
        h.caught(d, d.get("planet:Jupiter"), t, false, ET, null);
        h.caught(d, d.get("star:Vega"), t, false, ET, null);
        String line = DayHunt.dayLine(h);
        String[] lines = line.split("\n");
        int n = SkyHunt.DAY_SETS.length;
        boolean each = lines.length == n + 1;
        StringBuilder missing = new StringBuilder();
        for (SkyHunt.Set s : SkyHunt.DAY_SETS) {
            String want = s.title + ": 1 of " + d.of(s).size();
            if (s == SkyHunt.Set.DAY) want += " (" + d.of(s).get(0).name + ")";
            boolean there = false;
            for (String l : lines) there |= l.equals(want);
            if (!there) missing.append('"').append(want).append("\" ");
        }
        System.out.println("  " + line.replace("\n", " / "));
        check("the Day tab's card: " + n + " of " + total + " caught (the window's cards not counted), then a line for each day set",
                lines[0].equals(n + " of " + total + " daytime cards caught.") && each && missing.length() == 0 && DayHunt.caught(h) == n,
                lines[0] + " " + missing);
        check("its lines name the sets as the Hunt tab's album does: the Rainbow Lab, the transits, the day stars",
                line.contains("\nThe Rainbow Lab: 1 of 14") && line.contains("\nPlanes across the Moon and Sun: 1 of 12")
                        && line.contains("\nPlanets and stars by day: 1 of 11"), "");
        String none = DayHunt.dayLine(new SkyHunt());
        check("nothing caught yet: all of them to catch, every set at 0", none.startsWith(total + " daytime cards to catch") && !none.contains(": 1 of"),
                none.split("\n")[0]);
        SkyHunt all = new SkyHunt();
        for (SkyHunt.Card c : d.cards) if (isDay(c.set)) all.caught(d, c, t, false, ET, null);
        String full = DayHunt.dayLine(all);
        check("every one caught: all of them, every set full", full.startsWith("All " + total + " daytime cards caught!")
                && full.contains("The Rainbow Lab: 14 of 14") && full.contains("Planets and stars by day: 11 of 11"), full.split("\n")[0]);
    }

    // ------------------------------------------------------------------------------------------------

    static void tools(SkyHunt.Deck d) {
        System.out.println("== a day card still out there opens the tool that catches it");
        StringBuilder none = new StringBuilder();
        int n = 0;
        for (SkyHunt.Card c : d.cards) {
            if (!isDay(c.set)) continue;
            n++;
            if (DayHunt.tool(c.id) == null) none.append(c.id).append(' ');
        }
        check("every one of the " + n + " day cards has its tool (none left to a toast)", none.length() == 0 && n == DayHunt.total(), none.toString());
        // the daytime sky's, against where they're caught
        StringBuilder w = new StringBuilder();
        for (String id : new String[]{"day:sun", "day:sunspots", "day:giant", "day:transit"}) {
            if (DayHunt.tool(id) != DayHunt.Tool.SUNSHOT) w.append(id).append(' ');
        }
        check("the Sun, its spots, a giant group and the station across the Sun: the Sunshot", w.length() == 0, w.toString());
        // the Halo Hunter's own features, high Sun and low, and the cards they're caught as
        HashSet<String> halo = new HashSet<String>();
        StringBuilder hw = new StringBuilder();
        for (double alt : new double[]{5, 25, 45, 65}) {
            double a = Math.toRadians(alt);
            for (HaloOptics.Feature f : HaloOptics.features(new double[]{0, Math.cos(a), Math.sin(a)})) {
                String card = SkyHunt.dayCard(f.id);
                if (card == null) continue;
                halo.add(card);
                if (DayHunt.tool(card) != DayHunt.Tool.HALO) hw.append(card).append(' ');
            }
        }
        int dayHalo = 0;
        for (SkyHunt.Card c : d.of(SkyHunt.Set.DAY)) if (DayHunt.tool(c.id) == DayHunt.Tool.HALO) dayHalo++;
        check("every card the Halo Hunter's features are caught as (" + halo.size() + "): the Halo Hunter, and only those", hw.length() == 0
                && halo.size() == dayHalo && halo.size() >= 7, hw + " " + halo);
        check("Venus in daylight: Venus; the Earth measured: Measure the Earth", DayHunt.tool("day:venus") == DayHunt.Tool.VENUS
                && DayHunt.tool("day:earth") == DayHunt.Tool.EARTH && DayHunt.tool("day:earth2") == DayHunt.Tool.EARTH, "");
        check("the Earth's shadow and the Belt of Venus: the shadow screen; the green flash: the Sunset Lab",
                DayHunt.tool("sunset:shadow") == DayHunt.Tool.SHADOW && DayHunt.tool("sunset:belt") == DayHunt.Tool.SHADOW
                        && DayHunt.tool("sunset:greenflash") == DayHunt.Tool.SUNSET, "");
        check("the station across the Moon: the Moonshot; a plane across the Sun: the Plane Transit Hunter",
                DayHunt.tool("transit:station") == DayHunt.Tool.MOONSHOT && DayHunt.tool("transit:sunplane") == DayHunt.Tool.TRANSITS, "");
        // what the day-target screen earns (Jupiter with the Moon and Mars in the picture) is its own
        boolean ds = true;
        for (String id : SkyHunt.dayStarCards("jupiter", 25, Arrays.asList("moon", "mars"))) ds &= DayHunt.tool(id) == DayHunt.Tool.DAYSTARS;
        check("Jupiter in full daylight with the Moon and Mars: the day stars' screen, though its ids start \"day:\" too", ds
                && DayHunt.tool("day:spin") == DayHunt.Tool.SPIN, "");
        check("the window's cards have none: they're found in the Sky Window", DayHunt.tool("planet:Jupiter") == null && DayHunt.tool("moon") == null
                && DayHunt.tool("con:Ori") == null && DayHunt.tool("shower:GEM") == null, "");
    }

    // ------------------------------------------------------------------------------------------------

    static void missions() {
        System.out.println("== tonight's missions, by day");
        double lat = 40.0, lon = -75.0;
        String night = "2026-12-09";
        long threePm = utc(2026, 12, 9, 20, 0);
        long from = DayHunt.missionsFrom(night, threePm, lat, lon, ET);
        double at = SunGeo.view(from, lat, lon).alt, before = SunGeo.view(from - 60_000L, lat, lon).alt;
        String words = DayHunt.missionsWords(night, threePm, lat, lon, ET);
        System.out.println(String.format(Locale.US, "  3 PM, 9 December at 40°N 75°W: from %s (the Sun %.2f° then, %.2f° a minute before): %s",
                Tonight.clock(from, ET), at, before, words));
        // the almanac: sunset 4:36 PM, civil dusk (6° down) 5:05 PM in Philadelphia that day
        check("3 PM: from the minute the Sun is 4° down, between sunset and the end of civil dusk", at <= -3.95 && before > -4.05
                && from % 60_000L == 0 && from >= utc(2026, 12, 9, 21, 40) && from <= utc(2026, 12, 9, 22, 5), Tonight.clock(from, ET));
        check("its words: for after dark, from then", words.equals("They're for after dark: from " + Tonight.clock(from, ET) + ", when the stars come out."),
                words);
        long ninePm = utc(2026, 12, 10, 2, 0);
        check("9 PM: dark, they can be done now (no words: Find as always)", DayHunt.missionsFrom(night, ninePm, lat, lon, ET) == ninePm
                && DayHunt.missionsWords(night, ninePm, lat, lon, ET).isEmpty(), "");
        long sixAm = utc(2026, 12, 10, 11, 0);
        check("6 AM the next morning, before sunrise: still dark, still tonight's", DayHunt.missionsFrom(night, sixAm, lat, lon, ET) == sixAm
                && DayHunt.missionsWords(night, sixAm, lat, lon, ET).isEmpty(), "");
        long tenAm = utc(2026, 12, 10, 15, 0);
        String morning = DayHunt.missionsWords(night, tenAm, lat, lon, ET);
        check("10 AM: light till the night's over at noon, so those were last night's", DayHunt.missionsFrom(night, tenAm, lat, lon, ET) == 0
                && morning.startsWith("Those were last night's"), morning);
        check("after noon: that night's over (tonight's are made then), nothing said of it", DayHunt.missionsWords(night, utc(2026, 12, 10, 18, 0), lat, lon,
                ET).isEmpty(), "");
        // midsummer at 70°N: the Sun never 4° down
        TimeZone oslo = TimeZone.getTimeZone("Europe/Oslo");
        long tromso = utc(2027, 6, 21, 13, 0);
        String polar = DayHunt.missionsWords("2027-06-21", tromso, 69.65, 18.96, oslo);
        check("midsummer at 70°N, 3 PM: never dark enough tonight, and it says so", DayHunt.missionsFrom("2027-06-21", tromso, 69.65, 18.96, oslo) == 0
                && polar.startsWith("It doesn't get dark enough here tonight"), polar);
    }

    // ------------------------------------------------------------------------------------------------

    static void bothSaw(SkyHunt.Deck d, SkyWindow.Sky sj, long tj) {
        System.out.println("== Both saw it on the Day tab");
        Family one = new Family();
        Family f = new Family();
        f.hunters.get(0).name = "Dad";
        Family.Hunter sam = f.add("Sam");
        f.active = 1;
        SkyHunt dad = new SkyHunt(), sm = new SkyHunt();
        sm.hunter = 2;
        SkyHunt.Card sun = d.get("day:sun"), spots = d.get("day:sunspots"), bow = d.get("bow:own"), halo = d.get("day:halo22");
        // Sam had the Sun from a Sunshot of his own a week before, and the 22° halo
        sm.caught(d, sun, utc(2026, 12, 2, 17, 0), false, ET, null);
        sm.caught(d, halo, utc(2026, 12, 2, 17, 5), false, ET, null);
        int samBefore = sm.points;
        // Dad's Sunshot at noon: the Sun and its spots, kept as Hunt.catchDay keeps a day catch
        long t = utc(2026, 12, 9, 17, 0);
        SkyHunt.Outcome o1 = dad.caught(d, sun, t, false, ET, null), o2 = dad.caught(d, spots, t + 3, false, ET, null);
        check("one hunter: nothing offered; two: offered", !BothSawOffer.wanted(one, o1) && BothSawOffer.wanted(f, o1) && !BothSawOffer.wanted(f, null), "");
        BothSawOffer offer = new BothSawOffer(1);
        int i1 = offer.join(1, o1, t), i2 = offer.join(2, o2, t + 3), i3 = offer.join(1, o2, t + 3);
        check("the Sunshot's cards offered together, Dad's only, each with its own moment", i1 == 0 && i2 == -1 && i3 == 1 && offer.catches.size() == 2
                && offer.times.get(1) == t + 3 && "The Sun, Sunspots".equals(offer.words()) && offer.open(t + 7_000L) && !offer.open(t + 8_100L),
                offer.words());
        // Sam's ✓ 4 seconds on: each card through Family.bothSaw, as Hunters.bothSaw does it
        boolean ok = offer.give(2, t + 4_000L), again = offer.give(2, t + 4_100L), self = offer.give(1, t + 4_200L);
        List<SkyHunt.Outcome> got = new ArrayList<SkyHunt.Outcome>();
        for (int i = 0; i < offer.catches.size(); i++) {
            SkyHunt.Outcome c = offer.catches.get(i);
            got.add(Family.bothSaw(d, dad, sm, c.card, c.phase != null ? c.phase.id : null, c.locked, offer.times.get(i), ET));
        }
        SkyHunt.Caught ks = sm.caught.get(spots.id), ksun = sm.caught.get(sun.id);
        check("✓ Sam: given once (not twice, not to Dad himself)", ok && !again && !self && offer.given.equals(Arrays.asList(2)), "");
        check("Sunspots, new to Sam: in his album at his points (+" + spots.points + "), at the moment Dad caught them", got.get(1).fresh
                && got.get(1).points == spots.points && ks != null && ks.firstMs == t + 3 && ks.points == spots.points, got.get(1).lines().toString());
        check("the Sun, which Sam had: nothing for him (0), but seen again then", got.get(0).points == 0 && !got.get(0).fresh && ksun.times == 2
                && ksun.lastMs == t, got.get(0).lines().toString());
        check("his points up by exactly those; the ✓ says so", sm.points == samBefore + spots.points
                && ("Sam +" + spots.points + " ✓").equals(BothSawOffer.givenWords(sam.label(), got)) && BothSawOffer.loudest(got) == got.get(1),
                BothSawOffer.givenWords(sam.label(), got));
        String week = Family.weekOf(SkyHunt.nightOf(t, ET));
        check("not another catch for the family goal: Dad's two count, Sam's gifts none", Family.catches(Arrays.asList(dad, sm), week) == 2
                && Family.catches(sm, week) == 0, Family.catches(dad, week) + " + " + Family.catches(sm, week));

        // the Rainbow Lab after the ✓: a new offer; Sam doesn't have the bow, so it's his card's points
        long t2 = t + 5_000L;
        SkyHunt.Outcome o3 = dad.caught(d, bow, t2, false, ET, null);
        boolean newOffer = offer.join(1, o3, t2) < 0;
        BothSawOffer second = new BothSawOffer(1);
        second.join(1, o3, t2);
        SkyHunt.Outcome again3 = dad.caught(d, bow, t2 + 2_000L, false, ET, null);
        int same = second.join(1, again3, t2 + 2_000L);
        check("a catch after the ✓ needs an offer of its own; the same card again takes its old place, at its new moment", newOffer && same == 0
                && second.catches.size() == 1 && second.times.get(0) == t2 + 2_000L, "");
        second.give(2, t2 + 3_000L);
        SkyHunt.Outcome gb = Family.bothSaw(d, dad, sm, bow, null, false, second.times.get(0), ET);
        check("a Rainbow Lab bow given to hunter 2: in his album at his points (+" + bow.points + ")", gb.fresh && gb.points == bow.points && sm.has(bow.id)
                && sm.caught.get(bow.id).firstMs == t2 + 2_000L, gb.lines().toString());
        // the 22° halo, which Sam had: "Sam had it"
        long t3 = t2 + 20_000L;
        SkyHunt.Outcome o4 = dad.caught(d, halo, t3, false, ET, null);
        check("8 seconds on, the offer's over: a new one", !second.open(t3) && second.join(1, o4, t3) < 0, "");
        BothSawOffer third = new BothSawOffer(1);
        third.join(1, o4, t3);
        third.give(2, t3 + 1_000L);
        List<SkyHunt.Outcome> had = new ArrayList<SkyHunt.Outcome>();
        had.add(Family.bothSaw(d, dad, sm, halo, null, false, t3, ET));
        check("a halo Sam had: 0 points, \"Sam had it ✓\", no sound of a new card", BothSawOffer.points(had) == 0
                && "Sam had it ✓".equals(BothSawOffer.givenWords(sam.label(), had)) && BothSawOffer.loudest(had) == null, "");

        // foils: in a rare sky, Sam's card is the foil Dad's is, as on the Sky tab
        Foils.watch(sj);
        SkyHunt dj = new SkyHunt(), sj2 = new SkyHunt();
        sj2.hunter = 2;
        SkyHunt.Card jup = d.get("planet:Jupiter"), dayJup = d.get("day:jupiter");
        SkyHunt.Outcome oj = dj.caught(d, jup, tj, false, ET, null), od = dj.caught(d, dayJup, tj + 2, false, ET, null);
        BothSawOffer fo = new BothSawOffer(1);
        fo.join(1, oj, tj);
        fo.join(1, od, tj + 2);
        fo.give(2, tj + 3_000L);
        List<SkyHunt.Outcome> fg = new ArrayList<SkyHunt.Outcome>();
        for (int i = 0; i < fo.catches.size(); i++) fg.add(Family.bothSaw(d, dj, sj2, fo.catches.get(i).card, null, false, fo.times.get(i), ET));
        check("Jupiter at opposition: a foil for Dad and, given, for Sam too (+" + (jup.points + Foils.bonus(jup)) + ")", oj.foil != null
                && Foils.isFoil(sj2.caught.get(jup.id)) && fg.get(0).points == jup.points + Foils.bonus(jup), fg.get(0).lines().toString());
        check("a day card in the same sky: no foil for either (there are no daytime foils)", od.foil == null && !Foils.isFoil(dj.caught.get(dayJup.id))
                && !Foils.isFoil(sj2.caught.get(dayJup.id)) && fg.get(1).points == dayJup.points, "");
    }
}
