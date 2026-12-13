package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.QuestSky;
import com.brandon.nightsky.processing.Quests;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * Sky Quests (3.12), off the phone: the quest day (5 AM to 5 AM) and week (Monday 5 AM); a day's three quests the same all
 * day and for every hunter, new at 5 AM, each hunter's progress their own and "Both saw it" doing it for both; the ☀ from
 * the forecast (no halo without high cloud, no snowflake without snow, a high cloud with 60% of it, nothing on a day
 * covered all day); the ☾ up before bedtime; Sky Stamps and their Breakthrough; the clear-sky streak through a cloudy day
 * and a clear one missed; this week's quests kept through the week; a 3.11 album read, given quests and kept; Night Owl
 * kept by those who earned it; the Early Bird.
 * <p>
 * Usage: QuestTest
 */
public final class QuestTest {
    static int failed, passed;
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static SkyWindow.Catalogue cat;
    static SkyHunt.Deck d;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (ok) passed++;
        else failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        cat = new SkyWindow.Catalogue(stars);
        d = SkyHunt.deck(SkyWindow.sky(cat, local(2027, 1, 15, 14, 0), LAT, LON, true), stars);
        SkyHunt.Card vega = d.get("star:Vega"), capella = d.get("star:Capella");

        System.out.println("== the quest day (5 AM to 5 AM), bedtime, the week (Monday 5 AM)");
        check("4:59 AM on the 15th is the 14th's day; 5 AM starts the 15th's, which runs to 4:59 AM on the 16th",
                "2027-01-14".equals(Quests.dayOf(local(2027, 1, 15, 4, 59), ET)) && "2027-01-15".equals(Quests.dayOf(local(2027, 1, 15, 5, 0), ET))
                        && "2027-01-15".equals(Quests.dayOf(local(2027, 1, 16, 4, 59), ET)) && "2027-01-16".equals(Quests.dayOf(local(2027, 1, 16, 5, 0), ET)), "");
        check("bedtime: 8:30 PM on a school night (Thursday the 14th, Sunday the 17th), 10 PM on Friday and Saturday",
                "8:30 PM".equals(Quests.clock(Quests.bedtime("2027-01-14", ET), ET)) && "10 PM".equals(Quests.clock(Quests.bedtime("2027-01-15", ET), ET))
                        && "10 PM".equals(Quests.clock(Quests.bedtime("2027-01-16", ET), ET)) && "8:30 PM".equals(Quests.clock(Quests.bedtime("2027-01-17", ET), ET)), "");
        String sun17 = Quests.dayOf(local(2027, 1, 18, 4, 59), ET), mon18 = Quests.dayOf(local(2027, 1, 18, 5, 0), ET);
        check("the week turns at Monday 5 AM: 4:59 AM on the 18th is still the week of 11 January; 5 AM starts the week of the 18th",
                "2027-01-17".equals(sun17) && "2027-01-11".equals(Quests.weekOf(sun17)) && "2027-01-18".equals(mon18) && "2027-01-18".equals(Quests.weekOf(mon18))
                        && "2027-01-11".equals(Quests.weekOf("2027-01-11")), sun17 + " " + Quests.weekOf(sun17) + ", " + mon18 + " " + Quests.weekOf(mon18));

        System.out.println("== a day's three quests: the same all day and for every hunter, new at 5 AM");
        QuestSky.Weather cirrus = weather(local(2027, 1, 14, 0, 0), 96, 60, 0, 0, 60, 0, 0, Double.NaN);
        SkyHunt dad = new SkyHunt(), sam = new SkyHunt();
        dad.hunter = 1;
        sam.hunter = 2;
        long t0501 = local(2027, 1, 15, 5, 1), t1400 = local(2027, 1, 15, 14, 0);
        phone(dad, t0501, cirrus);
        List<SkyHunt.Mission> first = new ArrayList<SkyHunt.Mission>(dad.missions);
        String q1 = words(Quests.today(dad));
        System.out.println("  15 January: " + q1);
        for (long t : new long[]{t1400, local(2027, 1, 15, 23, 0), local(2027, 1, 16, 4, 59)}) phone(dad, t, cirrus);
        List<SkyHunt.Mission> qs = Quests.today(dad);
        check("a ☀, a ☾ and a ✦, the same ones at 5:01 AM, 2 PM, 11 PM and 4:59 AM", qs.size() == 3 && qs.get(0).slot == Quests.DAY
                && qs.get(1).slot == Quests.EVENING && qs.get(2).slot == Quests.ANY && dad.missions.equals(first) && words(qs).equals(q1), "");
        check("made again from nothing: the same three (picked by the day and the place)", words(daily(make("2027-01-15", cirrus))).equals(q1), "");
        Family.shareMissions(dad, sam);
        check("Sam's turn: the same three for him, none done", words(Quests.today(sam)).equals(q1) && Quests.week(sam).size() == 3
                && "2027-01-15".equals(sam.night), words(Quests.today(sam)));
        SkyHunt.Mission sunDad = qs.get(0), sunSam = Quests.today(sam).get(0);
        check("with 60% high cloud (no ice-cold level known: no halo): the ☀ is a high cloud, caught in the Cloud Collector",
                Arrays.asList("cloud:ci", "cloud:cs", "cloud:cc").contains(sunDad.id) && "clouds".equals(sunDad.tool) && sunDad.points == 50
                        && sunDad.words.startsWith("Catch a"), sunDad.id + ": " + sunDad.words);
        SkyHunt.Card cl = d.get(sunDad.id);
        SkyHunt.Outcome od = dad.caught(d, cl, t1400, false, ET, null);
        check("Dad catches it at 2 PM: done, +50, \"Quest done\", and today's Sky Stamp (1 of 7)", sunDad.done && od.missions.contains(sunDad)
                && od.points == cl.points + 50 && od.lines().contains("Quest done: " + sunDad.words) && od.lines().contains("Sky Stamp: 1 of 7 to a Breakthrough")
                && dad.quests.toNext() == 1, od.lines().toString());
        check("Sam's ☀ still open (his progress is his own)", !sunSam.done && Quests.have(sam, sunSam) == 0, "");
        SkyHunt.Outcome ob = Family.bothSaw(d, dad, sam, cl, null, false, t1400, ET);
        check("\"Both saw it\": Sam gets the card and his ☀ done too (+50), and his own stamp", sunSam.done && ob.missions.contains(sunSam)
                && ob.points == cl.points + 50 && sam.quests.stamps.contains("2027-01-15"), ob.lines().toString());
        // the evening's closes at bedtime
        SkyHunt.Mission ev = qs.get(1);
        long bed = Quests.bedtime("2027-01-15", ET);
        check("the ☾ is open until bedtime (10 PM on a Friday), then closed: a catch after it does nothing for it",
                dad.missionOpen(ev.id, bed - 60_000L) && !dad.missionOpen(ev.id, bed + 60_000L) && ev.until == bed, ev.words);
        SkyHunt late = SkyHunt.fromJson(dad.toJson());
        late.hunter = 1;
        SkyHunt.Outcome ol = late.caught(d, d.get(ev.id), bed + 30 * 60_000L, false, ET, null);
        check("  (caught at 10:30 PM: the ☾ not done)", !late.missions.get(1).done && !ol.missions.contains(late.missions.get(1)), ol.lines().toString());
        phone(dad, local(2027, 1, 16, 5, 0), cirrus);
        List<SkyHunt.Mission> q16 = Quests.today(dad);
        boolean newDay = "2027-01-16".equals(dad.night) && !q16.isEmpty();
        for (SkyHunt.Mission m : q16) newDay &= m.from == Quests.startOf("2027-01-16", ET) && !m.done;
        check("at 5 AM on the 16th: the 16th's quests, none done", newDay, words(q16));

        System.out.println("== the ☀ and the forecast");
        Random rnd = new Random(12);
        int halo0 = 0, snow0 = 0, haloCtl = 0, snowCtl = 0, n = 90;
        for (int k = 0; k < n; k++) {
            String day = Quests.after("2027-01-01", k);
            long start = Quests.at(day, 0, 0, ET);
            QuestSky.Weather w = weather(start, 30, 0, 0, 0, 0, 0, 0, -45);
            for (int i = 0; i < w.size(); i++) {
                w.low[i] = rnd.nextInt(101);
                w.mid[i] = rnd.nextInt(101);
                w.cloud[i] = Math.max(w.low[i], w.mid[i]);
                w.precip[i] = rnd.nextDouble() < 0.15 ? rnd.nextDouble() * 2 : 0;
                w.t300[i] = -55 + rnd.nextInt(30);
            }
            List<String> ids = QuestSky.offered(w, day, LAT, LON, ET, new HashSet<String>());
            if (ids.contains("q:halo")) halo0++;
            if (ids.contains("q:snow")) snow0++;
            QuestSky.Weather ice = weather(start, 30, 60, 0, 0, 60, 0, 0, -45);
            if (QuestSky.offered(ice, day, LAT, LON, ET, new HashSet<String>()).contains("q:halo")) haloCtl++;
            QuestSky.Weather snowy = weather(start, 30, 95, 80, 60, 0, 0, 0, -45);
            int noon = (int) ((Quests.at(day, 12, 0, ET) - start) / 3600_000L);
            snowy.snow[noon] = 0.4;
            snowy.precip[noon] = 0.3;
            SkyHunt.Mission sq = QuestSky.dayQuest(snowy, day, LAT, LON, ET, new HashSet<String>(), Quests.random(day, LAT, LON, Quests.DAY));
            if (sq != null && "q:snow".equals(sq.id) && sq.pool.contains("snow:dendrite")) snowCtl++;
        }
        check("high cloud 0: never a halo over " + n + " days of January to March (60% of it, ice-cold up there: a halo offered on " + haloCtl + ")",
                halo0 == 0 && haloCtl == n, halo0 + " halos");
        check("snowfall 0: never a snowflake (snow at noon: the ☀ is a snowflake every day, " + snowCtl + " of " + n + ")", snow0 == 0 && snowCtl == n,
                snow0 + " snowflakes");
        QuestSky.Weather rain = weather(local(2027, 1, 15, 0, 0), 30, 100, 100, 100, 100, 1.2, 0, -40);
        SkyHunt.Mission covered = QuestSky.dayQuest(rain, "2027-01-15", LAT, LON, ET, new HashSet<String>(), new Random(1));
        SkyHunt.Mission none = QuestSky.dayQuest(null, "2027-01-15", LAT, LON, ET, new HashSet<String>(), new Random(1));
        Quests.Today wet = make("2027-01-15", rain);
        check("rain all day: no ☀ (the Hunt tab says nothing's lost), the ☾ and the ✦ still there; no forecast: any plane", covered == null
                && wet.size() == 5 && wet.get(0).slot == Quests.EVENING && none != null && "q:planes".equals(none.id) && none.pool.contains("plane:jumbo"),
                covered == null ? "none" : covered.id);
        QuestSky.Weather clear = weather(local(2027, 1, 15, 0, 0), 30, 5, 0, 0, 5, 0, 0, -40);
        List<String> clearIds = QuestSky.offered(clear, "2027-01-15", LAT, LON, ET, new HashSet<String>());
        check("a clear 15 January: Venus by day (a morning star 40° from the Sun), Measure the Earth and the sunset offered; no cloud",
                clearIds.contains("day:venus") && clearIds.contains("q:earth") && clearIds.contains("q:sunset") && !clearIds.contains("cloud:ci"), clearIds.toString());
        HashSet<String> everyone = new HashSet<String>(Arrays.asList("cloud:cs", "cloud:cc"));
        List<String> rare = QuestSky.offered(cirrus, "2027-01-15", LAT, LON, ET, everyone);
        check("the rarer high clouds only while somebody hasn't them", rare.contains("cloud:ci") && !rare.contains("cloud:cs") && !rare.contains("cloud:cc")
                && QuestSky.offered(cirrus, "2027-01-15", LAT, LON, ET, new HashSet<String>()).contains("cloud:cc"), rare.toString());

        System.out.println("== the ☾: 20° up half an hour before bedtime");
        for (String day : new String[]{"2027-01-14", "2027-01-15"}) {
            SkyHunt.Mission e = make(day, null).get(1);
            long up = upBy(d.get(e.id), day);
            check(String.format(Locale.US, "%s (bedtime %s): %s, 20° up in a dark enough sky from %s", day, Quests.clock(Quests.bedtime(day, ET), ET), e.words,
                    up > 0 ? Quests.clock(up, ET) : "never"), e.slot == Quests.EVENING && up > 0 && up <= Quests.bedtime(day, ET) - 30 * 60_000L, "");
        }
        int ok = 0, all = 0;
        StringBuilder bad = new StringBuilder();
        for (int k = 0; k < 60; k += 3) {
            String day = Quests.after("2027-01-01", k);
            SkyHunt.Mission e = null;
            for (SkyHunt.Mission m : make(day, null)) if (m.slot == Quests.EVENING) e = m;
            all++;
            long up = e == null ? 0 : upBy(d.get(e.id), day);
            if (up > 0 && up <= Quests.bedtime(day, ET) - 30 * 60_000L) ok++;
            else bad.append(day).append(' ').append(e == null ? "none" : e.id).append("; ");
        }
        check("every third day of January and February: each ☾ up half an hour before its bedtime", ok == all, ok + " of " + all + " " + bad);

        System.out.println("== 3.11's space station as the ☾: a pass before bedtime, about half such days");
        int stDays = 0, stAll = 0;
        boolean stWords = true, stHours = true, stNever = true, stSame = true, stFamily = true, stOpen = true, stBest = true;
        String stEx = "", stOpenEx = "";
        for (int k = 0; k < 40; k++) {
            String day = Quests.after("2027-01-01", k);
            List<SkyWindow.Pass> sEve = passes(day, 25544, 18, 40, 30), sLate = passes(day, 25544, 22, 30, 60), sLight = passes(day, 25544, 14, 0, 60);
            Quests.Today sNone = make(day, null, null), sWith = make(day, null, sEve);
            SkyHunt.Mission sEv = slotOf(sWith, Quests.EVENING);
            stAll++;
            if (sEv != null && "sat:25544".equals(sEv.id)) {
                stDays++;
                SkyWindow.Pass sP = sEve.get(0);
                stWords &= sEv.words.equals("Catch the ISS at " + Quests.clock(sP.startMs, ET) + ", rising in the west");
                stHours &= sEv.from == sP.startMs - 5 * 60_000L && sEv.until == sP.endMs + 5 * 60_000L && sEv.points == 100 && Quests.CARD.equals(sEv.kind);
                stFamily &= words(make(day, null, sEve)).equals(words(sWith));
                if (stEx.isEmpty()) {
                    stEx = day + ": " + sEv.words + " (+" + sEv.points + ")";
                    // open only round the pass: a catch 10 minutes before it rises does nothing for it, one as it flies does it
                    SkyHunt sEarly = new SkyHunt(), sOn = new SkyHunt();
                    Quests.set(sEarly, day, make(day, null, sEve));
                    Quests.set(sOn, day, make(day, null, sEve));
                    SkyHunt.Outcome sOe = sEarly.caught(d, d.get("sat:25544"), sP.startMs - 10 * 60_000L, false, ET, null);
                    SkyHunt.Outcome sOo = sOn.caught(d, d.get("sat:25544"), sP.startMs + 2 * 60_000L, false, ET, null);
                    stOpen = sOe.missions.isEmpty() && !slotOf(sEarly.missions, Quests.EVENING).done && slotOf(sOn.missions, Quests.EVENING).done
                            && sOo.lines().contains("Quest done: " + sEv.words);
                    stOpenEx = sOe.lines() + " / " + sOo.lines();
                    // with Tiangong higher the same evening, Tiangong (and never Hubble)
                    List<SkyWindow.Pass> sTwo = passes(day, 25544, 18, 40, 30);
                    sTwo.addAll(passes(day, 48274, 19, 20, 70));
                    sTwo.addAll(passes(day, 20580, 19, 0, 80));
                    SkyHunt.Mission sTg = slotOf(make(day, null, sTwo), Quests.EVENING);
                    stBest = sTg != null && "sat:48274".equals(sTg.id) && sTg.words.startsWith("Catch Tiangong at 7:20 PM");
                    stEx += "; with Tiangong higher: " + (sTg == null ? "none" : sTg.words);
                }
            } else {
                // the coin said no: the day exactly as without the pass (its coin is its own)
                stSame &= words(sWith).equals(words(sNone));
            }
            // after bedtime (10:30 PM, past even Friday's) or by day: never
            SkyHunt.Mission sEvL = slotOf(make(day, null, sLate), Quests.EVENING), sEvD = slotOf(make(day, null, sLight), Quests.EVENING);
            stNever &= (sEvL == null || !sEvL.id.startsWith("sat:")) && (sEvD == null || !sEvD.id.startsWith("sat:"));
            // no passes, an empty list, or only ones that don't count: the day's quests unchanged
            stSame &= words(make(day, null, new ArrayList<SkyWindow.Pass>())).equals(words(sNone)) && words(make(day, null, sLate)).equals(words(sNone))
                    && words(make(day, null, sLight)).equals(words(sNone)) && words(make(day, null)).equals(words(sNone));
        }
        check(String.format(Locale.US, "a pass at 6:40 PM is the ☾ on about half the days (%d of %d), worded with its time and where it rises, +100", stDays, stAll),
                stDays >= 12 && stDays <= 28 && stWords && stHours && stFamily, stEx);
        check("  open only round the pass: a catch 10 minutes before it rises does nothing for it, one as it flies does it", stOpen, stOpenEx);
        check("  two stations up: the higher one (Tiangong), never Hubble", stBest, "");
        check("a pass after bedtime (10:30 PM) or by day (2 PM) is never the ☾", stNever, "");
        check("no passes, none that count, or the coin says no: the day's quests exactly as without them", stSame, "");

        System.out.println("== Sky Stamps and Breakthroughs");
        SkyHunt st = new SkyHunt();
        int[] days = {1, 3, 4, 8, 9, 12, 15};
        StringBuilder bk = new StringBuilder();
        int pts15 = -1;
        for (int k : days) {
            String day = String.format(Locale.US, "2027-01-%02d", k);
            Quests.set(st, day, minimal(day));
            SkyHunt.Outcome o = st.caught(d, vega, Quests.at(day, 10, 0, ET), false, ET, null);
            for (String l : o.lines()) if (l.startsWith("Breakthrough")) bk.append(day).append(' ');
            if (k == 15) pts15 = o.points;
        }
        SkyHunt.Outcome again = st.caught(d, vega, Quests.at("2027-01-15", 18, 0, ET), false, ET, null);
        check("stamps on 1, 3, 4, 8, 9, 12 and 15 January: one Breakthrough, on the 15th (+150 and a tip to come)", st.quests.breaks.size() == 1
                && "2027-01-15".equals(st.quests.breaks.get(0).day) && pts15 == 150 && st.quests.stampN == 7 && st.quests.toNext() == 0
                && "2027-01-15 ".equals(bk.toString()), bk + "+" + pts15 + ", " + st.quests.stampN + " stamps");
        check("a second catch the same day: no second stamp", again.points == 0 && st.quests.stampN == 7 && again.quests.isEmpty(), again.lines().toString());
        List<SkyWindow.Sky> week = new ArrayList<SkyWindow.Sky>();
        for (int k = 0; k < 7; k++) week.add(SkyWindow.sky(cat, Quests.at(Quests.after("2027-01-15", k), 20, 0, ET), LAT, LON, true));
        String tip = Quests.tip(d, st, week, ET);
        check("the tip from the sky: a Rare or better card not caught, up in the next week's evenings", tip.startsWith("A tip from the sky: find ")
                && tip.contains(" PM on "), tip);

        System.out.println("== the clear-sky streak");
        long noon20 = Quests.at("2027-01-20", 12, 0, ET);
        QuestSky.Weather overcast = weather(Quests.at("2027-01-19", 0, 0, ET), 72, 100, 100, 90, 60, 0.3, 0, -40);
        QuestSky.Weather fine = weather(Quests.at("2027-01-19", 0, 0, ET), 72, 10, 5, 5, 10, 0, 0, -40);
        QuestSky.Weather greyEve = weather(Quests.at("2027-01-19", 0, 0, ET), 72, 20, 10, 10, 10, 0, 0, -40);
        for (int i = 0; i < greyEve.size(); i++) if (greyEve.ms[i] >= Quests.at("2027-01-19", 15, 0, ET)) greyEve.cloud[i] = 90;
        int fo = QuestSky.verdict(overcast, "2027-01-19", LAT, LON, ET, noon20), ff = QuestSky.verdict(fine, "2027-01-19", LAT, LON, ET, noon20),
                fg = QuestSky.verdict(greyEve, "2027-01-19", LAT, LON, ET, noon20);
        check("what a day's sky did: overcast and wet, frozen (a cloudy evening too); clear, neither; grey only from the afternoon, a cloudy evening "
                + "but not frozen", fo == (Quests.FROZEN | Quests.CLOUDY) && ff == 0 && fg == Quests.CLOUDY, fo + ", " + ff + ", " + fg);
        check("  (and not before the evening's come)", QuestSky.verdict(overcast, "2027-01-19", LAT, LON, ET, Quests.at("2027-01-19", 15, 0, ET)) == -1, "");
        SkyHunt k = new SkyHunt();
        k.quests.sky.put("2027-01-19", ff);
        k.quests.sky.put("2027-01-20", fo);
        k.quests.sky.put("2027-01-21", ff);
        k.quests.sky.put("2027-01-22", ff);
        stamp(k, "2027-01-19", capella);
        stamp(k, "2027-01-21", capella);
        check("clear (a catch), cloudy (none), clear (a catch): a streak of 2; the cloudy day neither broke it nor added", k.quests.clear == 2
                && Quests.streakNow(k, "2027-01-21") == 2 && Quests.streakNow(k, "2027-01-22") == 2, k.quests.clear + "");
        int before = Quests.streakNow(k, "2027-01-23");
        stamp(k, "2027-01-23", capella);
        check("a clear day missed (the 22nd): 0, then 1 with the next catch; the best kept", before == 0 && k.quests.clear == 1 && k.quests.best == 2,
                before + " then " + k.quests.clear + " (best " + k.quests.best + ")");
        stamp(k, "2027-01-24", capella);
        SkyHunt.Outcome o3 = stamp(k, "2027-01-25", capella);
        boolean three = false;
        for (SkyHunt.Badge b : o3.badges) three |= "streak3".equals(b.id);
        check("no forecast kept for a day counts as cloudy (nothing lost); three clear days in a row: Three in a Row", k.quests.clear == 3 && three
                && k.badges.containsKey("streak3"), o3.lines().toString());

        System.out.println("== this week's quests");
        SkyHunt wk = new SkyHunt();
        phone(wk, local(2027, 1, 12, 9, 0), cirrus);
        List<SkyHunt.Mission> w1 = Quests.week(wk);
        boolean w1ok = w1.size() == 3;
        for (SkyHunt.Mission m : w1) w1ok &= m.id.startsWith("w:2027-01-11:") && m.points == 75 && m.until == Quests.startOf("2027-01-18", ET);
        SkyHunt.Mission wq = w1.get(0);
        complete(wk, wq, Quests.at("2027-01-12", 12, 0, ET));
        boolean doneTue = wq.done;
        phone(wk, local(2027, 1, 14, 9, 0), cirrus);
        phone(wk, local(2027, 1, 18, 4, 59), cirrus);
        boolean kept = Quests.week(wk).get(0) == wq && wq.done && "2027-01-17".equals(wk.night);
        phone(wk, local(2027, 1, 18, 5, 0), cirrus);
        boolean fresh = true;
        for (SkyHunt.Mission m : Quests.week(wk)) fresh &= m.id.startsWith("w:2027-01-18:") && !m.done;
        check("three for the week of 11 January (+75 each), the first done on Tuesday (" + wq.words + ") and still done on Sunday", w1ok && doneTue && kept,
                words(w1));
        check("at Monday 5 AM: the next week's three, none done", fresh && Quests.week(wk).size() == 3, words(Quests.week(wk)));
        // all three in a week: +150 and a week stamp
        SkyHunt all3 = new SkyHunt();
        phone(all3, local(2027, 1, 19, 9, 0), cirrus);
        int wkPts = 0;
        for (SkyHunt.Mission m : Quests.week(all3)) wkPts += complete(all3, m, Quests.at("2027-01-19", 13, 0, ET));
        boolean allWeek = all3.quests.weeks.contains("2027-01-18");
        for (SkyHunt.Mission m : Quests.week(all3)) allWeek &= m.done;
        check("all three of a week's: each +75, then +150 and a week stamp", allWeek, wkPts + " points from those catches");

        System.out.println("== a 3.11 album; Night Owl; the Early Bird");
        SkyHunt a = SkyHunt.fromJson(V311);
        a.hunter = 1;
        SkyHunt.Caught jk = a.caught.get("planet:Jupiter");
        check("a 3.11 album reads: its cards (a foil among them), its night's missions, its badges (Night Owl), its nights", a.points == 630
                && a.caught.size() == 2 && jk != null && "opposition".equals(jk.foil) && a.missions.size() == 3 && !Quests.hasQuests(a)
                && a.badges.containsKey(Quests.OWL) && a.nights.size() == 2 && a.quests.stampN == 0, a.caught.keySet().toString());
        check("written again unchanged (nothing of 3.12's while it has none)", a.toJson().equals(V311), "");
        phone(a, t1400, cirrus);
        SkyHunt.Outcome oa = a.caught(d, d.get(Quests.today(a).get(0).id), t1400, false, ET, null);
        String ja = a.toJson();
        SkyHunt back = SkyHunt.fromJson(ja);
        boolean same = back.toJson().equals(ja) && back.missions.size() == a.missions.size() && back.quests.stampN == 1
                && back.quests.stamps.contains("2027-01-15") && "2027-01-15".equals(back.night);
        for (int i = 0; same && i < a.missions.size(); i++) {
            SkyHunt.Mission x = a.missions.get(i), y = back.missions.get(i);
            same = x.id.equals(y.id) && x.slot == y.slot && x.kind.equals(y.kind) && x.pool.equals(y.pool) && x.need == y.need && x.from == y.from
                    && x.until == y.until && x.done == y.done && x.tool.equals(y.tool);
        }
        check("it gains today's quests and this week's, catches one, and round-trips (the quests, the stamp, the streak)", Quests.today(a).size() == 3
                && Quests.week(a).size() == 3 && !oa.missions.isEmpty() && same, ja.length() + " characters");
        check("Night Owl kept by the hunter who earned it, and shown", back.badges.containsKey(Quests.OWL)
                && Quests.badgesFor(back).contains(SkyHunt.badge(Quests.OWL)), "");
        SkyHunt nu = new SkyHunt();
        phone(nu, local(2027, 1, 16, 1, 0), cirrus);
        SkyHunt.Outcome owl = nu.caught(d, vega, local(2027, 1, 16, 1, 30), false, ET, null);
        check("a new hunter: a catch at 1:30 AM earns no Night Owl, and it's left off their badges", !nu.badges.containsKey(Quests.OWL)
                && !Quests.badgesFor(nu).contains(SkyHunt.badge(Quests.OWL)) && Quests.badgesFor(nu).size() == SkyHunt.BADGES.length - 1, owl.lines().toString());
        SkyHunt bird = new SkyHunt(), noBird = new SkyHunt();
        phone(bird, local(2027, 1, 15, 6, 30), cirrus);
        phone(noBird, local(2027, 1, 15, 8, 0), cirrus);
        SkyHunt.Outcome ob1 = bird.caught(d, d.get("moon"), local(2027, 1, 15, 6, 30), false, ET, null);
        noBird.caught(d, d.get("moon"), local(2027, 1, 15, 8, 0), false, ET, null);
        boolean gotBird = false;
        for (SkyHunt.Badge b : ob1.badges) gotBird |= Quests.BIRD.equals(b.id);
        check("Early Bird: a catch at 6:30 AM (sunrise " + Quests.clock(bird.quests.rise, ET) + ") earns it; one at 8 AM doesn't", gotBird
                && !noBird.badges.containsKey(Quests.BIRD), ob1.lines().toString());

        System.out.println(String.format(Locale.US, "  %d checks passed", passed));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** An album as Sky Hunt 3.11 wrote it (version 2: nights, a foil, Night Owl earned). */
    static final String V311 = "{\"v\":2,\"points\":630,\"streak\":2,\"best\":4,\"streakNight\":\"2026-12-09\",\"locked\":3,\"night\":\"2026-12-10\","
            + "\"cards\":[{\"id\":\"planet:Jupiter\",\"first\":1796100000000,\"last\":1796360000000,\"times\":3,\"pts\":100,\"lock\":true,"
            + "\"snap\":\"planet_jupiter.jpg\",\"foil\":\"opposition\",\"foilAt\":1796360000000},{\"id\":\"cloud:ci\",\"first\":1796230000000,"
            + "\"last\":1796230000000,\"times\":1,\"pts\":30,\"lock\":false,\"snap\":\"cloud_ci.jpg\"}],"
            + "\"missions\":[{\"id\":\"con:Cas\",\"words\":\"Find Cassiopeia, the Queen\",\"level\":0,\"pts\":50,\"done\":true,\"at\":1796360000000},"
            + "{\"id\":\"planet:Saturn\",\"words\":\"Catch Saturn, the ringed planet\",\"level\":1,\"pts\":75,\"done\":false,\"at\":0},"
            + "{\"id\":\"planet:Uranus\",\"words\":\"Catch Uranus, the planet tipped on its side\",\"level\":2,\"pts\":100,\"done\":false,\"at\":0}],"
            + "\"badges\":[{\"id\":\"first\",\"at\":1796100000000},{\"id\":\"owl\",\"at\":1796360000000}],"
            + "\"nights\":[{\"n\":\"2026-12-09\",\"p\":200,\"c\":2},{\"n\":\"2026-12-10\",\"p\":100,\"c\":1}]}";

    /** As the phone does (QuestBook): today's quests into the album when its aren't today's. */
    static void phone(SkyHunt h, long now, QuestSky.Weather w) {
        String day = Quests.dayOf(now, ET);
        if (Quests.hasQuests(h) && day.equals(h.night)) return;
        Quests.set(h, day, make(day, w));
    }

    /** A day's quests from a forecast (null: none), with the day's sunrise, as QuestBook makes them. */
    static Quests.Today make(String day, QuestSky.Weather w) {
        List<SkyWindow.Sky> ev = new ArrayList<SkyWindow.Sky>();
        for (long t : Quests.evening(day, LAT, LON, ET)) ev.add(SkyWindow.sky(cat, t, LAT, LON, true));
        Quests.Today t = Quests.forDay(d, day, LAT, LON, ET, w, ev, new HashSet<String>());
        t.rise = DayGuide.day(LAT, LON, Quests.at(day, 12, 0, ET), ET).sunrise;
        return t;
    }

    /** As {@link #make(String, QuestSky.Weather)}, with the space stations' passes. */
    static Quests.Today make(String day, QuestSky.Weather w, List<SkyWindow.Pass> passes) {
        List<SkyWindow.Sky> ev = new ArrayList<SkyWindow.Sky>();
        for (long t : Quests.evening(day, LAT, LON, ET)) ev.add(SkyWindow.sky(cat, t, LAT, LON, true));
        Quests.Today t = Quests.forDay(d, day, LAT, LON, ET, w, ev, new HashSet<String>(), passes);
        t.rise = DayGuide.day(LAT, LON, Quests.at(day, 12, 0, ET), ET).sunrise;
        return t;
    }

    /** A 6-minute pass of satellite {@code norad} rising in the west at {@code h}:{@code m} on {@code day}, up to {@code alt}°. */
    static List<SkyWindow.Pass> passes(String day, int norad, int h, int m, double alt) {
        SkyWindow.Pass p = new SkyWindow.Pass();
        p.norad = norad;
        p.startMs = Quests.at(day, h, m, ET);
        p.peakMs = p.startMs + 3 * 60_000L;
        p.endMs = p.startMs + 6 * 60_000L;
        p.startAzDeg = 265;
        p.peakAzDeg = 340;
        p.endAzDeg = 45;
        p.maxAltDeg = alt;
        p.mag = -2;
        List<SkyWindow.Pass> out = new ArrayList<SkyWindow.Pass>();
        out.add(p);
        return out;
    }

    static SkyHunt.Mission slotOf(List<SkyHunt.Mission> ms, int slot) {
        for (SkyHunt.Mission m : ms) if (m.slot == slot) return m;
        return null;
    }

    /** One quest for a day (two new cards): enough for the album's quests to be the day's. */
    static List<SkyHunt.Mission> minimal(String day) {
        SkyHunt.Mission m = new SkyHunt.Mission();
        m.id = "q:new2";
        m.slot = Quests.ANY;
        m.kind = Quests.NEW;
        m.need = 2;
        m.points = 100;
        m.words = "Two new cards today";
        m.from = Quests.startOf(day, ET);
        m.until = Quests.endOf(day, ET);
        List<SkyHunt.Mission> l = new ArrayList<SkyHunt.Mission>();
        l.add(m);
        return l;
    }

    /** A catch at noon on a day, the album given that day's (minimal) quests. */
    static SkyHunt.Outcome stamp(SkyHunt h, String day, SkyHunt.Card c) {
        Quests.set(h, day, minimal(day));
        return h.caught(d, c, Quests.at(day, 12, 0, ET), false, ET, null);
    }

    /** Catches that do quest {@code m} at {@code t}: its card, enough of its list (or its groups), or new cards. The points. */
    static int complete(SkyHunt h, SkyHunt.Mission m, long t) {
        int pts = 0, got = 0;
        if (Quests.CARD.equals(m.kind)) return h.caught(d, d.get(m.id), t, false, ET, null).points;
        if (Quests.NEW.equals(m.kind)) {
            for (SkyHunt.Card c : d.cards) {
                if (got >= m.need) break;
                if (h.has(c.id) || c.set == SkyHunt.Set.PHASES || "moon".equals(c.id)) continue;
                pts += h.caught(d, c, t + got * 1000L, false, ET, null).points;
                got++;
            }
            return pts;
        }
        boolean groups = m.pool.indexOf('|') >= 0;
        for (String g : m.pool.split("\\|")) {
            for (String id : g.split(",")) {
                if (got >= m.need) return pts;
                SkyHunt.Card c = d.get(id);
                if (c == null) continue;
                pts += h.caught(d, c, t + got * 1000L, false, ET, null).points;
                got++;
                if (groups) break;
            }
        }
        return pts;
    }

    /** When a card is first 20° up in a dark enough sky (the Sun 4° down for the Moon and the planets, 8° for the rest) before bedtime; 0 never. */
    static long upBy(SkyHunt.Card c, String day) {
        long bed = Quests.bedtime(day, ET);
        for (long t = Quests.at(day, 16, 0, ET); t <= bed; t += 5 * 60_000L) {
            SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
            boolean dark = c.set == SkyHunt.Set.SOLAR ? s.sunAltDeg < -4 : s.sunAltDeg < -8;
            if (!dark) continue;
            double alt;
            if (c.dir != null) {
                alt = Astro.altitude(s.enu(c.dir)) / Astro.DEG;
            } else {
                SkyWindow.Item it = s.find(c.find);
                if (it == null) continue;
                alt = it.altDeg;
            }
            if (alt >= 20) return t;
        }
        return 0;
    }

    /** A forecast of {@code hours} hours from {@code start}, every hour alike: cloud (%), low, middle, high, rain (mm), snow (cm), °C at 300 hPa. */
    static QuestSky.Weather weather(long start, int hours, double cloud, double low, double mid, double high, double precip, double snow, double t300) {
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
        long h0 = start / 3600_000L * 3600_000L;
        for (int i = 0; i < hours; i++) {
            w.ms[i] = h0 + i * 3600_000L;
            w.cloud[i] = cloud;
            w.low[i] = low;
            w.mid[i] = mid;
            w.high[i] = high;
            w.precip[i] = precip;
            w.snow[i] = snow;
            w.t300[i] = t300;
            w.t250[i] = Double.NaN;
        }
        return w;
    }

    /** The ☀, the ☾ and the ✦ of a list of quests, in that order. */
    static List<SkyHunt.Mission> daily(List<SkyHunt.Mission> ms) {
        SkyHunt h = new SkyHunt();
        h.missions.addAll(ms);
        return Quests.today(h);
    }

    static String words(List<SkyHunt.Mission> ms) {
        StringBuilder b = new StringBuilder();
        for (SkyHunt.Mission m : ms) b.append(m.slot >= 0 && m.slot < Quests.MARKS.length ? Quests.MARKS[m.slot] : "?").append(' ').append(m.words)
                .append(" (").append(m.id).append(", +").append(m.points).append(m.done ? ", done" : "").append("); ");
        return b.toString();
    }

    /** A local time in the eastern US. */
    static long local(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }
}
