package com.brandon.nightsky;

import android.content.Context;

import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Quests;
import com.brandon.nightsky.processing.QuestSky;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * Sky Quests (3.12) on the phone: today's quests made for where you are (from the cached forecast, as the Day tab keeps it,
 * and the evening's sky), or copied from another hunter's album so the family has the same; what the sky did yesterday
 * and today; each Breakthrough's tip from the sky. The rules are {@link Quests}' and {@link QuestSky}'s; the place never
 * leaves the phone (the forecast was asked for with it rounded to 0.1°).
 */
final class QuestBook {
    /** (robot seam) How far the quests' clock (the Hunt tab's, a Day tool's catch) is ahead of the phone's. */
    static volatile long robotAheadMs;
    /** What's worth spotting in the daylight now, worked out with today's quests ("" for nothing): the Hunt tab shows it. */
    static volatile String rightNow = "";

    private QuestBook() {}

    static long now() {
        return System.currentTimeMillis() + robotAheadMs;
    }

    /** The album's quests are today's (or, in an album from before 3.12, its night's missions are still tonight's). */
    static boolean current(SkyHunt h, long nowMs) {
        TimeZone tz = TimeZone.getDefault();
        if (Quests.hasQuests(h)) return Quests.dayOf(nowMs, tz).equals(h.night);
        return !h.missions.isEmpty() && SkyHunt.nightOf(nowMs, tz).equals(h.night);
    }

    /**
     * Album {@code h} with today's quests (made, or the family's), what the sky did yesterday and today, today's sunrise,
     * and its Breakthroughs' tips: true if it changed (to keep). Off the main thread.
     */
    static boolean ensure(Context c, SkyHunt h, Locator.Place p, long nowMs) {
        return ensure(c, h, p, null, nowMs);
    }

    /** As {@link #ensure}, with the space stations' passes when they're known (one can be the evening's quest). */
    static boolean ensure(Context c, SkyHunt h, Locator.Place p, List<SkyWindow.Pass> passes, long nowMs) {
        if (p == null || h == null) return false;
        TimeZone tz = TimeZone.getDefault();
        String day = Quests.dayOf(nowMs, tz);
        boolean changed = false;
        QuestSky.Weather w = QuestSky.parse(Forecasts.json(c, p.latDeg, p.lonDeg));
        if (!current(h, nowMs)) {
            Quests.Today t = make(c, day, p, h.hunter, passes);
            if (t != null) {
                Quests.set(h, day, t);
                changed = true;
            }
        }
        Map<String, Integer> sky = new TreeMap<String, Integer>();
        verdicts(w, day, p, tz, nowMs, sky);
        changed |= Quests.sky(h, sky);
        changed |= tips(c, h, p, nowMs);
        rightNow = QuestSky.rightNow(p.latDeg, p.lonDeg, nowMs, w);
        return changed;
    }

    /** A day's quests (null if they can't be made: no stars). The family's when another album has the day's already. */
    static Quests.Today make(Context c, String day, Locator.Place p, int hunter) {
        return make(c, day, p, hunter, null);
    }

    /** As {@link #make}, with the space stations' passes ({@code passes}, null when not known). */
    static Quests.Today make(Context c, String day, Locator.Place p, int hunter, List<SkyWindow.Pass> passes) {
        if (p == null) return null;
        SkyHunt.Deck d = Hunt.deck(c);
        SkyWindow.Catalogue cat = Hunt.catalogue(c);
        if (d == null || cat == null) return null;
        TimeZone tz = TimeZone.getDefault();
        Family f = Hunters.family(c);
        Quests.Today t = new Quests.Today();
        SkyHunt from = null;
        List<SkyHunt> albums = new ArrayList<SkyHunt>();
        for (Family.Hunter hu : f.hunters) {
            SkyHunt o = Hunt.load(c, hu.id);
            albums.add(o);
            if (hu.id != hunter && from == null && day.equals(o.night) && Quests.hasQuests(o)) from = o;
        }
        if (from != null) {
            t.addAll(Quests.fresh(from.missions));
        } else {
            QuestSky.Weather w = QuestSky.parse(Forecasts.json(c, p.latDeg, p.lonDeg));
            List<SkyWindow.Sky> evening = new ArrayList<SkyWindow.Sky>();
            for (long ms : Quests.evening(day, p.latDeg, p.lonDeg, tz)) evening.add(SkyWindow.sky(cat, ms, p.latDeg, p.lonDeg, true));
            t.addAll(Quests.forDay(d, day, p.latDeg, p.lonDeg, tz, w, evening, everyoneHas(albums), passes));
        }
        DayGuide.Day dd = DayGuide.day(p.latDeg, p.lonDeg, Quests.at(day, 12, 0, tz), tz);
        t.rise = dd.sunrise;
        return t;
    }

    /** The rarer high clouds every hunter has already (the day quest asks for them only while somebody hasn't). */
    static Set<String> everyoneHas(List<SkyHunt> albums) {
        Set<String> out = new HashSet<String>();
        for (String id : new String[]{"cloud:cs", "cloud:cc"}) {
            boolean all = !albums.isEmpty();
            for (SkyHunt h : albums) all &= h.has(id);
            if (all) out.add(id);
        }
        return out;
    }

    /** What the sky did yesterday and today (as far as today's gone), from the forecast, into {@code out}. */
    static void verdicts(QuestSky.Weather w, String day, Locator.Place p, TimeZone tz, long nowMs, Map<String, Integer> out) {
        if (w == null) return;
        for (String d : new String[]{Quests.after(day, -1), day}) {
            int f = QuestSky.verdict(w, d, p.latDeg, p.lonDeg, tz, nowMs);
            if (f >= 0) out.put(d, f);
        }
    }

    /** Each Breakthrough's tip from the sky, worked out the first time it's wanted (the next seven evenings at 8 PM). */
    static boolean tips(Context c, SkyHunt h, Locator.Place p, long nowMs) {
        boolean changed = false;
        for (Quests.Break b : h.quests.breaks) {
            if (!b.tip.isEmpty()) continue;
            SkyHunt.Deck d = Hunt.deck(c);
            SkyWindow.Catalogue cat = Hunt.catalogue(c);
            if (d == null || cat == null) return changed;
            TimeZone tz = TimeZone.getDefault();
            List<SkyWindow.Sky> skies = new ArrayList<SkyWindow.Sky>();
            String day = Quests.dayOf(Math.max(nowMs, b.at), tz);
            for (int k = 0; k < 7; k++) skies.add(SkyWindow.sky(cat, Quests.at(Quests.after(day, k), 20, 0, tz), p.latDeg, p.lonDeg, true));
            b.tip = Quests.tip(d, h, skies, tz);
            if (b.tip.isEmpty()) b.tip = "A tip from the sky: every Rare card that's up this week is yours already. Try a Day tool!";
            changed = true;
        }
        return changed;
    }
}
