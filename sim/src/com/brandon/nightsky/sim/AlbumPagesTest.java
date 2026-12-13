package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.AlbumPages;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.TradingCards;
import com.brandon.nightsky.remote.JsonTree;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * Show-a-friend trading cards and the Family Album (3.12), off the phone. The days a card's been seen on, against
 * java.time's own count of 5 AM-to-5 AM days (five catches in one day are one day; past midnight is the same day); the
 * ribbons at 3, 10 and 25 days; your measurement through the album's JSON (with ± and °), cut to 60 letters, an album
 * from 3.11 read with none and its cards counted from their first day; the words each Day tool's number makes; Show my
 * cards' order (Legendary to Common, then the newest, sorted here by the 3.11 notes' points); a card's face and back.
 * The Family Album's week (Sunday 11 PM in its week, Monday 11 AM still in it, Monday 1 PM in the next, against
 * java.time's Mondays of the noon-to-noon night), foils before points before dates, four shown and the rest counted, a
 * card both saw marked once in each hunter's row and only there, the week's line as the research words it, the goal's
 * patch, the weeks listed; Our winter's twelve from 21 December to 20 March (the nights at each end in, the ones past
 * them out), each card once with who caught it, and when it opens.
 * <p>
 * Usage: AlbumPagesTest
 */
public final class AlbumPagesTest {
    static int failed, passed;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static final ZoneId ZET = ZoneId.of("America/New_York");

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (ok) passed++;
        else failed++;
    }

    /** y-mo-d h:mi in Philadelphia. */
    static long et(int y, int mo, int d, int h, int mi) {
        return ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ZET).toInstant().toEpochMilli();
    }

    /** java.time's quest day: the local date 5 hours earlier. */
    static LocalDate questDay(long ms) {
        return Instant.ofEpochMilli(ms).atZone(ZET).minusHours(5).toLocalDate();
    }

    /** java.time's family week: the Monday on or before the night's date (the local date 12 hours earlier). */
    static String mondayOf(long ms) {
        LocalDate night = Instant.ofEpochMilli(ms).atZone(ZET).minusHours(12).toLocalDate();
        return night.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
    }

    /** A card's rarity by the 3.11 notes: Common to 20, Uncommon 25 to 45, Rare 50 to 95, Epic 100 to 195, Legendary 200 and up. */
    static int tier(int points) {
        return points >= 200 ? 4 : points >= 100 ? 3 : points >= 50 ? 2 : points >= 25 ? 1 : 0;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        SkyWindow.Sky sky = SkyWindow.sky(cat, et(2027, 1, 12, 21, 0), 40, -75, true);
        SkyHunt.Deck d = SkyHunt.deck(sky, stars);

        days(d);
        notes(d);
        order(d);
        face(d);
        week(d);
        winter(d);

        System.out.println(String.format(Locale.US, "%d checks passed, %d failed", passed, failed));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
    }

    // ------------------------------------------------------------------------------------------------
    // the days and the ribbons

    static void days(SkyHunt.Deck d) {
        System.out.println("== the days a card's been seen on, and its ribbons");
        SkyHunt h = new SkyHunt();
        SkyHunt.Card cu = d.get("cloud:cu");
        // five catches on Tuesday 12 January, the last at 2 AM on the 13th: one quest day
        long[] one = {et(2027, 1, 12, 9, 0), et(2027, 1, 12, 13, 0), et(2027, 1, 12, 18, 0), et(2027, 1, 12, 23, 0), et(2027, 1, 13, 2, 0)};
        Set<LocalDate> jt = new HashSet<LocalDate>();
        for (long t : one) {
            h.caught(d, cu, t, false, ET, null);
            jt.add(questDay(t));
        }
        SkyHunt.Caught k = h.caught.get("cloud:cu");
        check("five catches from 9 AM to 2 AM the next morning: one day (java.time's 5 AM days: " + jt.size() + ")", k.days == 1 && jt.size() == 1
                && TradingCards.days(k, ET) == 1 && k.times == 5, k.days + " days, " + k.times + " times, last day " + k.lastDay);
        h.caught(d, cu, et(2027, 1, 13, 6, 0), false, ET, null);
        jt.add(questDay(et(2027, 1, 13, 6, 0)));
        check("6 AM the next morning: a second day", k.days == 2 && jt.size() == 2 && "2027-01-13".equals(k.lastDay), k.days + ", " + k.lastDay);
        // a month of one to three catches a day at any hour from 11 AM to 7:54 AM the next morning, against java.time's count
        SkyHunt g = new SkyHunt();
        SkyHunt.Card ci = d.get("cloud:ci");
        Set<LocalDate> seen = new HashSet<LocalDate>();
        boolean ok = true;
        StringBuilder bad = new StringBuilder();
        long t0 = et(2027, 1, 4, 11, 0);
        Random r = new Random(7);
        int maxDays = 0;
        for (int day = 0; day < 30; day++) {
            int n = 1 + r.nextInt(3);
            long[] ts = new long[n];
            for (int i = 0; i < n; i++) ts[i] = t0 + day * 86400_000L + (long) (r.nextDouble() * 20.9 * 3600_000L);
            Arrays.sort(ts); // catches come in the clock's order
            for (long t : ts) {
                g.caught(d, ci, t, false, ET, null);
                seen.add(questDay(t));
            }
            SkyHunt.Caught kc = g.caught.get("cloud:ci");
            int rib = seen.size() >= 25 ? 3 : seen.size() >= 10 ? 2 : seen.size() >= 3 ? 1 : 0;
            if (kc.days != seen.size() || TradingCards.ribbons(kc.days) != rib) {
                ok = false;
                if (bad.length() < 300) bad.append("day ").append(day + 1).append(": ").append(kc.days).append(" counted, ").append(seen.size())
                        .append(" by java.time; ");
            }
            maxDays = kc.days;
        }
        check("a month of one to three catches a day at any hour: the days as java.time counts them each day, and the ribbons with them (" + maxDays
                + " days, gold)", ok && TradingCards.ribbons(maxDays) == 3, bad.toString());
        check("the ribbons: none at 2 days, bronze at 3, still one at 9, silver at 10, two at 24, gold at 25", TradingCards.ribbons(2) == 0
                && TradingCards.ribbons(3) == 1 && TradingCards.ribbons(9) == 1 && TradingCards.ribbons(10) == 2 && TradingCards.ribbons(24) == 2
                && TradingCards.ribbons(25) == 3 && TradingCards.ribbons(400) == 3, "");
        check("what's next: \"1 more day to the bronze ribbon\", \"6 more days to the silver ribbon\", \"1 more day to the gold ribbon\", \"All three "
                + "ribbons!\"", "1 more day to the bronze ribbon".equals(TradingCards.ribbonWords(2)) && "6 more days to the silver ribbon".equals(
                TradingCards.ribbonWords(4)) && "1 more day to the gold ribbon".equals(TradingCards.ribbonWords(24)) && "All three ribbons!".equals(
                TradingCards.ribbonWords(25)), TradingCards.ribbonWords(4));
        // the Moon's catch counts its phase card's day too
        SkyHunt m = new SkyHunt();
        m.caught(d, d.get("moon"), et(2027, 1, 14, 17, 0), false, ET, "phase:waxing-crescent");
        m.caught(d, d.get("moon"), et(2027, 1, 16, 18, 0), false, ET, "phase:first-quarter");
        m.caught(d, d.get("moon"), et(2027, 1, 16, 19, 0), false, ET, "phase:first-quarter");
        check("the Moon on two days, its first-quarter card on one (its phase card counted with it)", m.caught.get("moon").days == 2
                && m.caught.get("phase:first-quarter").days == 1 && m.caught.get("phase:waxing-crescent").days == 1, m.caught.get("moon").days + " days");
    }

    // ------------------------------------------------------------------------------------------------
    // your measurement, kept

    static void notes(SkyHunt.Deck d) {
        System.out.println("== your measurement, kept in the album");
        SkyHunt h = new SkyHunt();
        h.caught(d, d.get("bow:index"), et(2027, 1, 9, 14, 30), false, ET, null);
        TradingCards.note(h.caught.get("bow:index"), TradingCards.rainbowNote("1.334 ± 0.003", false, 42.1));
        h.caught(d, d.get("day:earth"), et(2027, 1, 10, 12, 30), false, ET, null);
        TradingCards.note(h.caught.get("day:earth"), TradingCards.earthNote(39321, -1.7));
        h.caught(d, d.get("sunset:flat"), et(2027, 1, 10, 16, 50), false, ET, null);
        TradingCards.note(h.caught.get("sunset:flat"), TradingCards.squashNote(0.87, 1.2));
        h.caught(d, d.get("snow:dendrite"), et(2027, 1, 11, 8, 0), false, ET, null);
        TradingCards.note(h.caught.get("snow:dendrite"), "   2.4 mm\nacross   ");
        TradingCards.note(h.caught.get("snow:dendrite"), null);
        String long80 = "This measurement is far too long for the back of a card, so it has to be cut short somewhere";
        h.caught(d, d.get("sky:blue"), et(2027, 1, 11, 11, 0), false, ET, null);
        TradingCards.note(h.caught.get("sky:blue"), long80);
        String json = h.toJson();
        SkyHunt back = SkyHunt.fromJson(json);
        JsonTree.Obj o = JsonTree.object(json);
        check("the notes through the JSON: \"Water's index 1.334 ± 0.003\", \"39,300 km round (1.7% off)\", \"Squashed to 0.87, 1.2° up\"",
                "Water's index 1.334 ± 0.003".equals(back.caught.get("bow:index").note) && "39,300 km round (1.7% off)".equals(back.caught.get("day:earth").note)
                        && "Squashed to 0.87, 1.2° up".equals(back.caught.get("sunset:flat").note), back.caught.get("day:earth").note);
        check("spaces tidied (\"2.4 mm across\"), and no note given keeps the one it had", "2.4 mm across".equals(back.caught.get("snow:dendrite").note),
                back.caught.get("snow:dendrite").note);
        String cut = back.caught.get("sky:blue").note;
        check("a note too long: cut at a word to 60 letters at most, ending \"…\"", cut.length() <= TradingCards.NOTE_MAX && cut.endsWith("…")
                && long80.startsWith(cut.substring(0, cut.length() - 1).trim()) && !cut.substring(0, cut.length() - 1).endsWith(" "), cut.length() + ": " + cut);
        check("the album's version is still 2 (the new fields are optional), the days and last day kept", o != null && o.integer("v", 0) == 2
                && back.caught.get("day:earth").days == 1 && "2027-01-10".equals(back.caught.get("day:earth").lastDay), "");
        // an album from 3.11 (a foil, no notes or days): read with none, counted from each card's first day
        String v311 = "{\"v\":2,\"points\":160,\"streak\":0,\"best\":1,\"streakNight\":\"\",\"locked\":1,\"night\":\"2026-12-10\",\"cards\":["
                + "{\"id\":\"planet:Jupiter\",\"first\":" + et(2026, 12, 1, 21, 0) + ",\"last\":" + et(2026, 12, 6, 20, 0) + ",\"times\":2,\"pts\":75,"
                + "\"lock\":true,\"snap\":\"planet_jupiter.jpg\",\"foil\":\"opposition\",\"foilAt\":" + et(2026, 12, 6, 20, 0) + "},"
                + "{\"id\":\"con:Ori\",\"first\":" + et(2026, 12, 2, 22, 0) + ",\"last\":" + et(2026, 12, 2, 22, 30) + ",\"times\":2,\"pts\":10,"
                + "\"lock\":false,\"snap\":\"con_ori.jpg\"}],\"missions\":[],\"badges\":[{\"id\":\"first\",\"at\":" + et(2026, 12, 1, 21, 0) + "}],"
                + "\"nights\":[{\"n\":\"2026-12-01\",\"p\":150,\"c\":1}]}";
        SkyHunt old = SkyHunt.fromJson(v311);
        SkyHunt.Caught oj = old.caught.get("planet:Jupiter"), oo = old.caught.get("con:Ori");
        check("a 3.11 album reads: no notes, no days kept; its foil and points as they were", oj != null && oo != null && oj.note.isEmpty() && oj.days == 0
                && oj.lastDay.isEmpty() && "opposition".equals(oj.foil) && oj.points == 75 && old.points == 160, "");
        check("its cards counted from what it knew: Jupiter first and last caught days apart, 2 days; Orion twice in one evening, 1",
                TradingCards.days(oj, ET) == 2 && TradingCards.days(oo, ET) == 1, TradingCards.days(oj, ET) + " and " + TradingCards.days(oo, ET));
        old.caught(d, d.get("con:Ori"), et(2027, 1, 12, 20, 0), false, ET, null);
        check("Orion caught again in January: its second day (from its first, 2 December)", oo.days == 2 && "2027-01-12".equals(oo.lastDay), oo.days + "");
        String again = old.toJson();
        check("written again: Jupiter still without the new fields, Orion with them", !again.contains("\"note\"") && again.contains("\"lastDay\":\"2027-01-12\"")
                && SkyHunt.fromJson(again).caught.get("planet:Jupiter").days == 0, "");
        // each tool's words, at most 60 letters
        String[] ws = {TradingCards.rainbowNote("1.3335 ± 0.0004", false, 42), TradingCards.rainbowNote("", true, 38.9), TradingCards.earthNote(40012, 0.03),
                TradingCards.snowNote(2.4, true), TradingCards.snowNote(1.25, false), TradingCards.cloudNote(27.4, 0.1), TradingCards.cloudNote(Double.NaN, 0.62),
                TradingCards.squashNote(0.87, Double.NaN)};
        String[] want = {"Water's index 1.3335 ± 0.0004", "A fogbow 38.9° from your shadow", "40,000 km round (spot on)", "2.4 mm across",
                "About 1.3 mm across", "Cyanometer 27: a deep blue", "62% of the sky cloudy", "Squashed to 0.87"};
        boolean all = true;
        StringBuilder wb = new StringBuilder();
        for (int i = 0; i < ws.length; i++) {
            all &= want[i].equals(ws[i]) && ws[i].length() <= TradingCards.NOTE_MAX;
            if (!want[i].equals(ws[i])) wb.append(ws[i]).append(" (").append(want[i]).append("); ");
        }
        check("the Day tools' words: water's index, a fogbow, the Earth, a snowflake (about, unmeasured), the cyanometer, a cloud's cover, the squash",
                all, wb.toString());
    }

    // ------------------------------------------------------------------------------------------------
    // Show my cards: the order

    static void order(SkyHunt.Deck d) {
        System.out.println("== Show my cards: Legendary to Common, then the newest");
        final SkyHunt h = new SkyHunt();
        String[] ids = {"con:Ori", "planet:Jupiter", "bow:moon", "day:venus", "sunset:greenflash", "cloud:cu", "moon", "planet:Saturn", "snow:triangle",
                "day:sundog", "transit:double", "plane:airliner"};
        long t = et(2027, 1, 5, 19, 0);
        Random r = new Random(3);
        for (String id : ids) h.caught(d, d.get(id), t + r.nextInt(20 * 86400) * 1000L, false, ET, null);
        List<SkyHunt.Card> got = TradingCards.order(h, d);
        List<SkyHunt.Card> want = new ArrayList<SkyHunt.Card>();
        for (String id : ids) want.add(d.get(id));
        Collections.sort(want, new Comparator<SkyHunt.Card>() {
            @Override
            public int compare(SkyHunt.Card a, SkyHunt.Card b) {
                int ta = tier(a.points), tb = tier(b.points);
                if (ta != tb) return tb - ta;
                return Long.compare(h.caught.get(b.id).firstMs, h.caught.get(a.id).firstMs);
            }
        });
        StringBuilder b = new StringBuilder();
        for (SkyHunt.Card c : got) b.append(c.id).append(' ');
        check("12 cards in order: the four Legendary first, newest first among each rarity (sorted here by the 3.11 notes' points)", got.equals(want)
                && tier(got.get(0).points) == 4 && tier(got.get(got.size() - 1).points) == 0, b.toString().trim());
    }

    // ------------------------------------------------------------------------------------------------
    // a card's face and back

    static void face(SkyHunt.Deck d) {
        System.out.println("== a card's face and back");
        SkyHunt h = new SkyHunt();
        SkyHunt.Card ju = d.get("planet:Jupiter");
        h.caught(d, ju, et(2027, 1, 12, 20, 15), true, ET, null);
        h.caught(d, ju, et(2027, 1, 14, 20, 15), true, ET, null);
        h.caught(d, ju, et(2027, 1, 20, 20, 15), true, ET, null);
        SkyHunt.Caught k = h.caught.get("planet:Jupiter");
        k.foil = Foils.OPPOSITION;
        k.foilMs = et(2027, 1, 20, 20, 15);
        int n = TradingCards.number(d, ju);
        TradingCards.Face f = TradingCards.face(ju, k, n, d.cards.size(), "Sam Lee", 0xFF81C784, false, TradingCards.fact(ju, ""), ET);
        check("the face: Jupiter, Uncommon, its 50 points (checked by the stars, doubled), caught 12 January 2027, ★, Sam's (his first name), its number",
                "Jupiter".equals(f.name) && "Uncommon".equals(f.tier) && f.points == 50 && "12 January 2027".equals(f.date) && f.star && "Sam".equals(f.hunter)
                        && (n + "/" + d.cards.size()).equals(f.number) && n == d.cards.indexOf(ju) + 1, f.frontWords());
        check("a foil says why: \"✦ Foil: Jupiter at opposition, its closest and brightest\"", f.isFoil && f.foil.equals("✦ Foil: Jupiter at opposition, its "
                + "closest and brightest"), f.foil);
        check("the back: Jupiter's own fact (11 times as wide as the Earth), seen on 3 days, first 12 January 2027, the bronze ribbon, 7 more to silver",
                f.fact.startsWith("11 times as wide as the Earth") && "Seen on 3 days · first 12 January 2027".equals(f.days) && f.ribbons == 1
                        && "7 more days to the silver ribbon".equals(f.next), f.backWords());
        TradingCards.Face hidden = TradingCards.face(ju, k, n, d.cards.size(), "Sam Lee", 0xFF81C784, true, "", ET);
        check("\"Hide names on shared cards\": no name on it at all", hidden.hunter.isEmpty() && !hidden.frontWords().contains("Sam")
                && !hidden.backWords().contains("Sam"), hidden.frontWords());
        check("facts: the Moon's size and distance, a constellation's name (\"Orion's name means the Hunter.\"), a cloud's own words",
                TradingCards.fact(d.get("moon"), "").startsWith("The Moon is 3,474 km") && "Orion's name means the Hunter.".equals(TradingCards.fact(d.get("con:Ori"), ""))
                        && "The puffy fair-weather heaps.".equals(TradingCards.fact(d.get("cloud:cu"), "")), TradingCards.fact(d.get("con:Ori"), ""));
    }

    // ------------------------------------------------------------------------------------------------
    // the Family Album's week

    static void week(SkyHunt.Deck d) {
        System.out.println("== the Family Album: a family week's page");
        Family f = new Family();
        f.hunter(1).name = "Dad";
        f.add("Sam");
        SkyHunt dad = new SkyHunt(), sam = new SkyHunt();
        dad.hunter = 1;
        sam.hunter = 2;
        List<SkyHunt> albums = Arrays.asList(dad, sam);
        String wk = "2027-01-11", next = "2027-01-18";
        // Sunday 17 January 11 PM, Monday 18th 11 AM (still Sunday's night), Monday 18th 1 PM (Monday's night: the next week)
        long sun11pm = et(2027, 1, 17, 23, 0), mon11am = et(2027, 1, 18, 11, 0), mon1pm = et(2027, 1, 18, 13, 0);
        sam.caught(d, d.get("day:sundog"), sun11pm - 9 * 3600_000L, false, ET, null);
        sam.caught(d, d.get("con:Ori"), sun11pm, false, ET, null);
        dad.caught(d, d.get("planet:Jupiter"), mon11am, false, ET, null);
        dad.caught(d, d.get("day:venus"), mon1pm, false, ET, null);
        check("java.time's Mondays: Sunday 11 PM and Monday 11 AM in the week of 11 January, Monday 1 PM in the week of 18 January",
                wk.equals(mondayOf(sun11pm)) && wk.equals(mondayOf(mon11am)) && next.equals(mondayOf(mon1pm)), "");
        // both saw the Moon on Wednesday 13 January, 5:30 PM
        long wed = et(2027, 1, 13, 17, 30);
        sam.caught(d, d.get("moon"), wed, false, ET, "phase:waxing-crescent");
        Family.bothSaw(d, sam, dad, d.get("moon"), "phase:waxing-crescent", false, wed, ET);
        // Dad's own Saturn on Thursday, and Sam's own Saturn three hours later: not one sighting
        dad.caught(d, d.get("planet:Saturn"), et(2027, 1, 14, 18, 0), false, ET, null);
        sam.caught(d, d.get("planet:Saturn"), et(2027, 1, 14, 21, 0), false, ET, null);
        AlbumPages.Page p = AlbumPages.plan(albums, f, wk, d, ET);
        AlbumPages.Column cd = p.columns.get(0), cs = p.columns.get(1);
        check("the week of 11 January: Sam's Sunday 11 PM Orion in it, Dad's Monday 11 AM Jupiter in it, his Monday 1 PM Venus not",
                has(cs, "con:Ori") && has(cd, "planet:Jupiter") && !has(cd, "day:venus"), cd.all + " / " + cs.all);
        AlbumPages.Page pn = AlbumPages.plan(albums, f, next, d, ET);
        check("the week of 18 January: Dad's Venus", has(pn.columns.get(0), "day:venus") && pn.columns.get(0).all.size() == 1, pn.columns.get(0).all.toString());
        int moonBoth = 0, moonRows = 0;
        for (AlbumPages.Column c : p.columns) {
            for (AlbumPages.Slot s : c.all) {
                if (s.card.id.equals("moon")) {
                    moonRows++;
                    if (s.both) moonBoth++;
                }
                if (s.card.id.equals("planet:Saturn") && s.both) moonBoth += 100;
            }
        }
        check("the Moon both saw: once in each hunter's row, marked both both times; the Saturns three hours apart not both", moonRows == 2 && moonBoth == 2, moonRows
                + " rows, " + moonBoth);
        // Dad's best of his own: Saturn (30 points) over Jupiter (25)
        check("the week's line: \"Week of 11 January · N catches together · Dad's Saturn, Sam's sundog, both: the Moon\" (N as This week counts them)",
                p.line.equals("Week of 11 January · " + Family.catches(albums, wk) + " catches together · Dad's Saturn, Sam's sundog, both: the Moon")
                        && p.together == Family.catches(albums, wk) && p.together > 0, p.line);
        check("the dates: \"11–17 January 2027\"; across a year's end \"28 December 2026 – 3 January 2027\"", "11–17 January 2027".equals(p.dates)
                && "28 December 2026 – 3 January 2027".equals(AlbumPages.span("2026-12-28", "2027-01-03")), p.dates);
        // foils before points before dates, four shown and the rest counted
        SkyHunt kid = new SkyHunt();
        kid.hunter = 2;
        long base = et(2027, 2, 1, 19, 0);
        kid.caught(d, d.get("moon"), base, false, ET, null);
        kid.caught(d, d.get("day:venus"), base + 3600_000L, false, ET, null);
        kid.caught(d, d.get("day:sundog"), base + 2 * 86400_000L, false, ET, null);
        kid.caught(d, d.get("cloud:cs"), base + 86400_000L, false, ET, null);
        kid.caught(d, d.get("cloud:cu"), base + 3 * 86400_000L, false, ET, null);
        SkyHunt.Caught km = kid.caught.get("moon");
        km.foil = Foils.SUPERMOON;
        km.foilMs = base;
        AlbumPages.Page pf = AlbumPages.plan(Arrays.asList(kid), new Family(), Family.weekOf(SkyHunt.nightOf(base, ET)), d, ET);
        AlbumPages.Column c1 = pf.columns.get(0);
        String order = c1.shown.toString();
        check("foils first (the Moon, 20 points), then points (Venus 100), then the newest of the 50s (Thursday's sundog before Tuesday's cirrostratus); four "
                + "shown, one more", order.equals("[moon foil, day:venus, day:sundog, cloud:cs]") && c1.more == 1 && c1.all.size() == 5, order + ", " + c1.more + " more");
        check("one hunter: \"Your\" week (no family goal, no \"together\")", !pf.family && pf.line.contains(" catches · Your Moon") && !pf.goalKnown, pf.line);
        // the goal met: its patch on the page
        Family.Goal g = f.goal(wk, albums);
        g.met = true;
        AlbumPages.Page pg = AlbumPages.plan(albums, f, wk, d, ET);
        check("the family goal met that week: its patch on the page (\"Week of 11 Jan\")", pg.met && pg.goalKnown && pg.patch != null
                && "Week of 11 Jan".equals(pg.patch.name), pg.patch == null ? "none" : pg.patch.name);
        List<String> ws = AlbumPages.weeks(albums, "2027-01-25", ET);
        check("the weeks: this one first, then each with a catch, newest first", ws.equals(Arrays.asList("2027-01-25", "2027-01-18", "2027-01-11")), ws.toString());
        check("and nothing after this week", AlbumPages.weeks(albums, "2027-01-11", ET).equals(Arrays.asList("2027-01-11")), "");
    }

    static boolean has(AlbumPages.Column c, String id) {
        for (AlbumPages.Slot s : c.all) if (s.card.id.equals(id)) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------------
    // Our winter

    static void winter(SkyHunt.Deck d) {
        System.out.println("== Our winter: 21 December to 20 March");
        Family f = new Family();
        f.hunter(1).name = "Dad";
        f.add("Sam");
        SkyHunt dad = new SkyHunt(), sam = new SkyHunt();
        dad.hunter = 1;
        sam.hunter = 2;
        // the edges: 8 PM on 20 December out, 8 PM on 21 December in, 11 PM on 20 March in, 1 PM on 21 March out
        dad.caught(d, d.get("transit:double"), et(2026, 12, 20, 20, 0), false, ET, null);
        dad.caught(d, d.get("bow:moon"), et(2026, 12, 21, 20, 0), false, ET, null);
        sam.caught(d, d.get("snow:triangle"), et(2027, 3, 20, 23, 0), false, ET, null);
        sam.caught(d, d.get("sunset:greenflash"), et(2027, 3, 21, 13, 0), false, ET, null);
        // fourteen more between them, a both-saw-it among them and a card each caught on his own a month apart
        String[] more = {"day:venus", "day:sundog", "cloud:cs", "cloud:cu", "planet:Jupiter", "planet:Saturn", "con:Ori", "day:halo22", "snow:dendrite",
                "plane:jumbo", "day:earth", "bow:own"};
        long t = et(2027, 1, 3, 15, 0);
        for (int i = 0; i < more.length; i++) (i % 2 == 0 ? dad : sam).caught(d, d.get(more[i]), t + i * 5 * 86400_000L, false, ET, null);
        long both = et(2027, 2, 20, 18, 13);
        dad.caught(d, d.get("moon"), both, false, ET, "phase:full");
        Family.bothSaw(d, dad, sam, d.get("moon"), "phase:full", false, both, ET);
        sam.caught(d, d.get("planet:Jupiter"), et(2027, 2, 10, 19, 29), false, ET, null);
        AlbumPages.Page w = AlbumPages.winter(Arrays.asList(dad, sam), f, 2027, d, ET);
        Set<String> ids = new HashSet<String>();
        for (AlbumPages.Slot s : w.best) ids.add(s.card.id);
        check("the edges: 21 December's moonbow and 20 March's 11 PM triangle in; 20 December's two-in-one and 21 March's green flash out",
                ids.contains("bow:moon") && ids.contains("snow:triangle") && !ids.contains("transit:double") && !ids.contains("sunset:greenflash"), ids.toString());
        // the expected twelve, worked here: every card caught in the window, each once, by points then the newest
        List<long[]> cands = new ArrayList<long[]>();
        List<String> names = new ArrayList<String>();
        for (SkyHunt h : Arrays.asList(dad, sam)) {
            for (SkyHunt.Caught k : h.caught.values()) {
                String night = Instant.ofEpochMilli(k.firstMs).atZone(ZET).minusHours(12).toLocalDate().toString();
                if (night.compareTo("2026-12-21") < 0 || night.compareTo("2027-03-20") > 0 || names.contains(k.id)) {
                    if (names.contains(k.id)) {
                        int at = names.indexOf(k.id);
                        cands.get(at)[1] = Math.min(cands.get(at)[1], k.firstMs);
                    }
                    continue;
                }
                names.add(k.id);
                cands.add(new long[]{d.get(k.id).points, k.firstMs});
            }
        }
        final List<String> fn = names;
        final List<long[]> fc = cands;
        List<Integer> idx = new ArrayList<Integer>();
        for (int i = 0; i < fn.size(); i++) idx.add(i);
        Collections.sort(idx, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                if (fc.get(a)[0] != fc.get(b)[0]) return Long.compare(fc.get(b)[0], fc.get(a)[0]);
                return Long.compare(fc.get(b)[1], fc.get(a)[1]);
            }
        });
        List<String> want = new ArrayList<String>();
        for (int i = 0; i < 12 && i < idx.size(); i++) want.add(fn.get(idx.get(i)));
        List<String> got = new ArrayList<String>();
        for (AlbumPages.Slot s : w.best) got.add(s.card.id);
        check("the twelve best, each once, by points then the newest, as worked here (" + fn.size() + " different cards in the window)", got.equals(want)
                && w.best.size() == 12 && w.together == fn.size(), got + " / " + want);
        // the Moon (20 points) may be past the twelfth: the same albums with only the Moon and Jupiter in them
        AlbumPages.Slot moon = null, jup = null;
        for (AlbumPages.Slot s : winterAll(dad, sam, f, d).best) {
            if (s.card.id.equals("moon")) moon = s;
            if (s.card.id.equals("planet:Jupiter")) jup = s;
        }
        check("the full Moon both saw: once, both, Dad first then Sam; Jupiter caught by each on his own: once, Dad then Sam, not both", moon != null
                && moon.both && moon.hunters.equals(Arrays.asList(1, 2)) && jup != null && !jup.both && jup.hunters.equals(Arrays.asList(1, 2)),
                (moon == null ? "no Moon" : moon.hunters + " both " + moon.both) + " / " + (jup == null ? "no Jupiter" : jup.hunters + " both " + jup.both));
        check("Our winter's line: \"Our winter · " + fn.size() + " different cards between you · the best twelve\"", w.line.equals("Our winter · " + fn.size()
                + " different cards between you · the best twelve") && "21 December 2026 – 20 March 2027".equals(w.dates), w.line + " / " + w.dates);
        check("it opens on 20 March (not on the 19th), and shows that winter until 20 December; from 21 December, not until the next 20 March",
                AlbumPages.winterYear(et(2027, 3, 19, 23, 59), ET) == 0 && AlbumPages.winterYear(et(2027, 3, 20, 0, 30), ET) == 2027
                        && AlbumPages.winterYear(et(2027, 12, 20, 22, 0), ET) == 2027 && AlbumPages.winterYear(et(2027, 12, 21, 9, 0), ET) == 0
                        && AlbumPages.winterYear(et(2027, 1, 10, 9, 0), ET) == 0, "");
    }

    /** Our winter with room for every card (the Moon's 20 points may be past the twelfth). */
    static AlbumPages.Page winterAll(SkyHunt dad, SkyHunt sam, Family f, SkyHunt.Deck d) {
        // the same albums with only the Moon and Jupiter: both of them among the best then
        SkyHunt a = SkyHunt.fromJson(dad.toJson()), b = SkyHunt.fromJson(sam.toJson());
        a.hunter = 1;
        b.hunter = 2;
        for (SkyHunt h : Arrays.asList(a, b)) {
            List<String> drop = new ArrayList<String>();
            for (String id : h.caught.keySet()) if (!id.equals("moon") && !id.equals("planet:Jupiter")) drop.add(id);
            for (String id : drop) h.caught.remove(id);
        }
        return AlbumPages.winter(Arrays.asList(a, b), f, 2027, d, ET);
    }
}
