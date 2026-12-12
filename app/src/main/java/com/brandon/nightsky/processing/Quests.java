package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Sky Quests (3.12): something to catch every day, so a cloudy winter still has wins in it. Each quest day (5 AM to 5 AM)
 * has a ☀ day quest from what today's forecast allows ({@link QuestSky}), a ☾ evening quest from the missions' easy
 * pools, up before bedtime (8:30 PM on school nights, 10 PM on Friday and Saturday), and a ✦ quest for any time; each
 * week (Monday 5 AM to Monday 5 AM) three more. The same quests for the whole family (picked by the day and the place,
 * as {@link SkyHunt#missions} picks), each hunter's progress their own.
 * <p>
 * They ride in the album's missions ({@link SkyHunt.Mission}, with a slot, a kind, their cards and their hours), so the
 * Sky Window's gold ring, a catch's points and lines, "Both saw it" and the ta-da work for them as they did for the
 * missions. A quest's progress is counted from the album's catches in its hours, so a catch made before the quests were
 * (or by "Both saw it") counts.
 * <p>
 * Sky Stamps: a stamp for any day with a catch; every seventh, on any days and never expiring, a Breakthrough (+150 and a
 * tip from the sky). The clear-sky streak: one more for each day with a stamp; a cloudy day neither breaks it nor adds
 * (frozen), a clear day missed sets it to 0, the best kept. Each cloudy evening takes a seventh off the family's goal
 * ({@link Family.Goal#goalNow}).
 */
public final class Quests {
    private Quests() {}

    /** The quests' slots: the day's, the evening's, any time today's, this week's. A night's mission from before 3.12: -1. */
    public static final int DAY = 0, EVENING = 1, ANY = 2, WEEK = 3;
    /** Their marks on the Hunt tab. */
    public static final String[] MARKS = {"☀", "☾", "✦", "★"};
    /** A quest's kinds: one card (caught again counts); some of a list of cards (or of its groups); new cards. */
    public static final String CARD = "card", SET = "set", NEW = "new";
    public static final int DAY_POINTS = 50, ANY_POINTS = 100, WEEK_POINTS = 75, ALL_DAY_POINTS = 100, ALL_WEEK_POINTS = 150,
            BREAK_POINTS = 150, STAMPS = 7;
    /** The quest day starts at 5 AM. */
    public static final int DAY_START_HOUR = 5;
    /** What a day's sky did: too cloudy (or wet) to count against the streak; cloudy all evening (civil dusk to 9 PM). */
    public static final int FROZEN = 1, CLOUDY = 2;
    /** The family's goal never goes under this for cloud. */
    public static final int MIN_GOAL = 5;
    /** The days of stamps and of the sky kept in an album. */
    static final int KEEP_DAYS = 70, KEEP_SKY = 35;

    /** Night Owl (no longer earned: it stays with those who have it) and the Early Bird that came after it. */
    public static final String OWL = "owl", BIRD = "bird";

    // ------------------------------------------------------------------------------------------------
    // the days and the weeks

    /** The quest day a moment is in (5 AM to 5 AM in the zone): "2027-01-15". */
    public static String dayOf(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms);
        if (c.get(Calendar.HOUR_OF_DAY) < DAY_START_HOUR) c.add(Calendar.DAY_OF_MONTH, -1);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** A local time on a day ("2027-01-15", 20, 30): ms; 0 if the day can't be read. */
    public static long at(String day, int hour, int minute, TimeZone tz) {
        Calendar c = date(day, tz);
        if (c == null) return 0;
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        return c.getTimeInMillis();
    }

    /** 5 AM on a quest day, when it starts; the next 5 AM, when it ends. */
    public static long startOf(String day, TimeZone tz) {
        return at(day, DAY_START_HOUR, 0, tz);
    }

    public static long endOf(String day, TimeZone tz) {
        return startOf(after(day, 1), tz);
    }

    /** Bedtime on a quest day: 8:30 PM on a school night (Sunday to Thursday), 10 PM on Friday and Saturday. */
    public static long bedtime(String day, TimeZone tz) {
        return schoolNight(day) ? at(day, 20, 30, tz) : at(day, 22, 0, tz);
    }

    public static boolean schoolNight(String day) {
        int w = weekday(day);
        return w != Calendar.FRIDAY && w != Calendar.SATURDAY;
    }

    /** The day's weekday ({@link Calendar#MONDAY} ...; 0 if unreadable). */
    public static int weekday(String day) {
        Calendar c = date(day, TimeZone.getTimeZone("UTC"));
        return c == null ? 0 : c.get(Calendar.DAY_OF_WEEK);
    }

    /** {@code n} days on ("2027-01-16" for "2027-01-15", 1); "" if unreadable. */
    public static String after(String day, int n) {
        Calendar c = date(day, TimeZone.getTimeZone("UTC"));
        if (c == null) return "";
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.add(Calendar.DAY_OF_MONTH, n);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** The quest week a day is in: its Monday (the week runs Monday 5 AM to Monday 5 AM). */
    public static String weekOf(String day) {
        int w = weekday(day);
        if (w == 0) return "";
        return after(day, -((w + 5) % 7));
    }

    private static Calendar date(String day, TimeZone tz) {
        try {
            Calendar c = Calendar.getInstance(tz, Locale.US);
            c.clear();
            c.set(Integer.parseInt(day.substring(0, 4)), Integer.parseInt(day.substring(5, 7)) - 1, Integer.parseInt(day.substring(8, 10)), 0, 0, 0);
            return c;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** "7 PM", "7:15 PM". */
    public static String clock(long ms, TimeZone tz) {
        String s = Tonight.clock(ms, tz);
        return s.replace(":00 ", " ");
    }

    /** The seed the family's quests are picked by (as {@link SkyHunt#missions} picks tonight's). */
    public static Random random(String key, double latDeg, double lonDeg, int slot) {
        return new Random(key.hashCode() * 1_000_003L + Math.round(latDeg) * 1000L + Math.round(lonDeg) + slot * 7919L);
    }

    // ------------------------------------------------------------------------------------------------
    // one quest

    /** A quest, not a night's mission from before 3.12. */
    public static boolean isQuest(SkyHunt.Mission m) {
        return m.slot >= 0;
    }

    /** The album's quests are 3.12's (not only a night's missions). */
    public static boolean hasQuests(SkyHunt h) {
        for (SkyHunt.Mission m : h.missions) if (m.slot >= 0) return true;
        return false;
    }

    /** Its hours hold {@code ms} (0: any time; a mission from before 3.12 has none). */
    public static boolean live(SkyHunt.Mission m, long ms) {
        return ms <= 0 || (m.from <= 0 || ms >= m.from) && (m.until <= 0 || ms < m.until);
    }

    /** Catching card {@code id} would count for it (not done, and not counted for it already). */
    public static boolean wants(SkyHunt h, SkyHunt.Mission m, String id) {
        if (m.done || id == null) return false;
        if (m.slot < 0 || CARD.equals(m.kind)) return m.id.equals(id);
        if (!SET.equals(m.kind)) return false;
        boolean groups = m.pool.indexOf('|') >= 0;
        for (String g : m.pool.split("\\|")) {
            boolean here = false, got = false;
            for (String c : g.split(",")) {
                if (c.equals(id)) here = true;
                if (!c.isEmpty() && counts(h != null ? h.caught.get(c) : null, m)) {
                    got = true;
                    if (!groups && c.equals(id)) return false;
                }
            }
            if (here) return !groups || !got;
        }
        return false;
    }

    /** Caught (or caught again) in the quest's hours. */
    static boolean counts(SkyHunt.Caught k, SkyHunt.Mission m) {
        return k != null && k.lastMs >= m.from && (m.until <= 0 || k.lastMs < m.until);
    }

    /** How far along it is, from the album's catches: its card caught in its hours (1), its cards or groups, new cards. */
    public static int have(SkyHunt h, SkyHunt.Mission m) {
        if (CARD.equals(m.kind)) return counts(h.caught.get(m.id), m) ? 1 : 0;
        if (NEW.equals(m.kind)) {
            int n = 0;
            for (SkyHunt.Caught k : h.caught.values()) if (k.firstMs >= m.from && (m.until <= 0 || k.firstMs < m.until)) n++;
            return n;
        }
        if (!SET.equals(m.kind)) return m.done ? 1 : 0;
        boolean groups = m.pool.indexOf('|') >= 0;
        int n = 0;
        for (String g : m.pool.split("\\|")) {
            int here = 0;
            for (String c : g.split(",")) {
                if (c.isEmpty() || !counts(h.caught.get(c), m)) continue;
                here++;
                if (groups) break;
            }
            n += here;
        }
        return n;
    }

    /** Copies a quest's own fields (not its progress) for another hunter. */
    public static void copy(SkyHunt.Mission from, SkyHunt.Mission to) {
        to.slot = from.slot;
        to.kind = from.kind;
        to.pool = from.pool;
        to.tool = from.tool;
        to.need = from.need;
        to.from = from.from;
        to.until = from.until;
    }

    /** A fresh copy of a list of quests (nothing done). */
    public static List<SkyHunt.Mission> fresh(List<SkyHunt.Mission> ms) {
        List<SkyHunt.Mission> out = new ArrayList<SkyHunt.Mission>();
        for (SkyHunt.Mission m : ms) {
            SkyHunt.Mission c = new SkyHunt.Mission();
            c.id = m.id;
            c.words = m.words;
            c.level = m.level;
            c.points = m.points;
            copy(m, c);
            out.add(c);
        }
        return out;
    }

    /** Today's quests (the ☀, the ☾ and the ✦) in the album, in that order. */
    public static List<SkyHunt.Mission> today(SkyHunt h) {
        List<SkyHunt.Mission> out = new ArrayList<SkyHunt.Mission>();
        for (int s = DAY; s <= ANY; s++) for (SkyHunt.Mission m : h.missions) if (m.slot == s) out.add(m);
        return out;
    }

    /** This week's quests in the album. */
    public static List<SkyHunt.Mission> week(SkyHunt h) {
        List<SkyHunt.Mission> out = new ArrayList<SkyHunt.Mission>();
        for (SkyHunt.Mission m : h.missions) if (m.slot == WEEK) out.add(m);
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // a day's quests in an album

    /** A day's quests as made: the quests, and the day's sunrise and what the sky did (yesterday's and today's). */
    public static final class Today extends ArrayList<SkyHunt.Mission> {
        public long rise;
        public final TreeMap<String, Integer> sky = new TreeMap<String, Integer>();
    }

    /**
     * The quests for {@code day} into album {@code h}: the day's replace the last day's, this week's kept with what's done
     * of them when the week's the same (else the new week's). With a {@link Today}, its sunrise and its sky kept too.
     */
    public static void set(SkyHunt h, String day, List<SkyHunt.Mission> ms) {
        List<SkyHunt.Mission> kept = week(h);
        h.night = day;
        h.missions.clear();
        for (SkyHunt.Mission m : ms) {
            SkyHunt.Mission k = null;
            if (m.slot == WEEK) for (SkyHunt.Mission w : kept) if (w.id.equals(m.id)) k = w;
            h.missions.add(k != null ? k : m);
        }
        if (ms instanceof Today) {
            Today t = (Today) ms;
            if (t.rise > 0) h.quests.rise = t.rise;
            sky(h, t.sky);
        }
    }

    /** What the sky did, into the album (the last {@link #KEEP_SKY} days kept). True if it changed. */
    public static boolean sky(SkyHunt h, Map<String, Integer> sky) {
        boolean changed = false;
        for (Map.Entry<String, Integer> e : sky.entrySet()) {
            Integer was = h.quests.sky.put(e.getKey(), e.getValue());
            changed |= was == null || !was.equals(e.getValue());
        }
        while (h.quests.sky.size() > KEEP_SKY) h.quests.sky.pollFirstEntry();
        return changed;
    }

    // ------------------------------------------------------------------------------------------------
    // a catch

    /**
     * After catch {@code c} (with the Moon, its phase card {@code ph}) at {@code nowMs}, kept in album {@code h} already:
     * the quests it does (a night's mission from before 3.12 as before, that night only), all of today's (+100) and all
     * three of this week's (+150 and a week stamp); and when the album's quests are today's, the day's Sky Stamp, the
     * clear-sky streak and each seventh stamp's Breakthrough (+150). The points it adds; what it did on {@code o}.
     */
    public static int onCatch(SkyHunt h, SkyHunt.Card c, SkyHunt.Card ph, long nowMs, TimeZone tz, SkyHunt.Outcome o) {
        State st = h.quests;
        st.bird = false;
        String day = dayOf(nowMs, tz), night = SkyHunt.nightOf(nowMs, tz);
        boolean quests = hasQuests(h), today = quests && day.equals(h.night);
        int gain = 0;
        boolean dayDone = false, weekDone = false;
        for (SkyHunt.Mission m : h.missions) {
            if (m.done) continue;
            boolean did;
            if (m.slot < 0) did = night.equals(h.night) && (m.id.equals(c.id) || ph != null && m.id.equals(ph.id));
            else did = live(m, nowMs) && have(h, m) >= Math.max(1, m.need);
            if (!did) continue;
            m.done = true;
            m.doneMs = nowMs;
            gain += m.points;
            o.missions.add(m);
            if (m.slot == WEEK) weekDone = true;
            else dayDone = true;
        }
        if (dayDone) {
            int n = 0, done = 0;
            for (SkyHunt.Mission m : h.missions) {
                if (m.slot == WEEK) continue;
                n++;
                if (m.done) done++;
            }
            if (n > 0 && done == n) {
                o.allMissions = true;
                gain += ALL_DAY_POINTS;
                o.quests.add(0, allWords(h));
            }
        }
        if (weekDone) {
            List<SkyHunt.Mission> w = week(h);
            int done = 0;
            for (SkyHunt.Mission m : w) if (m.done) done++;
            if (w.size() >= 3 && done == w.size()) {
                gain += ALL_WEEK_POINTS;
                st.weeks.add(weekOf(day));
                o.quests.add("All three of this week's quests! +" + ALL_WEEK_POINTS + " and a week stamp");
            }
        }
        if (today) {
            if (!st.stamps.contains(day)) {
                st.stamps.add(day);
                while (st.stamps.size() > KEEP_DAYS) st.stamps.pollFirst();
                st.stampN++;
                streak(st, day);
                if (st.stampN % STAMPS == 0) {
                    Break b = new Break();
                    b.day = day;
                    b.at = nowMs;
                    st.breaks.add(b);
                    while (st.breaks.size() > 20) st.breaks.remove(0);
                    gain += BREAK_POINTS;
                    o.quests.add("Breakthrough! +" + BREAK_POINTS + ", and a tip from the sky on the Hunt tab");
                } else {
                    o.quests.add(String.format(Locale.US, "Sky Stamp: %d of %d to a Breakthrough", st.stampN % STAMPS, STAMPS));
                }
            }
            st.bird = st.rise > 0 && nowMs >= startOf(day, tz) && nowMs < st.rise;
        }
        return gain;
    }

    /** The line for all of today's quests done (all of tonight's missions, in an album from before 3.12). */
    static String allWords(SkyHunt h) {
        if (!hasQuests(h)) return "All three of tonight's missions!";
        int n = today(h).size();
        return (n >= 3 ? "All three of today's quests!" : n == 2 ? "Both of today's quests!" : "Today's quest done!") + " +" + ALL_DAY_POINTS;
    }

    /** What catching the aimed card would add for the quests and missions (the Sky Window's "+"): those it would finish. */
    public static int worth(SkyHunt h, SkyHunt.Aim a, SkyHunt.Card ph) {
        int n = 0;
        for (SkyHunt.Mission m : h.missions) {
            if (m.done) continue;
            if (m.slot < 0 || CARD.equals(m.kind) || SET.equals(m.kind)) {
                if (!a.mission || !(wants(h, m, a.card.id) || ph != null && wants(h, m, ph.id))) continue;
                if (m.slot < 0 || have(h, m) + 1 >= Math.max(1, m.need)) n += m.points;
            } else if (NEW.equals(m.kind) && (a.fresh || ph != null && !h.has(ph.id)) && have(h, m) + 1 >= m.need) {
                n += m.points;
            }
        }
        return n;
    }

    /** The clear-sky streak on a new stamp's day: a clear day missed since the last sets it to 0 first; then one more. */
    static void streak(State st, String day) {
        if (missed(st, day)) st.clear = 0;
        if (!day.equals(st.last)) {
            st.clear++;
            st.last = day;
            st.best = Math.max(st.best, st.clear);
        }
    }

    /** A day between the streak's last day and {@code day} (both out) that was clear and had no stamp. */
    static boolean missed(State st, String day) {
        if (st.last.isEmpty() || st.last.compareTo(day) >= 0) return false;
        String d = after(st.last, 1);
        for (int k = 0; k < 400 && !d.isEmpty() && d.compareTo(day) < 0; k++, d = after(d, 1)) {
            if (!frozen(st, d)) return true;
        }
        return d.compareTo(day) < 0;
    }

    /** Frozen: too cloudy or wet to count, or nothing known of it (no forecast). */
    public static boolean frozen(State st, String day) {
        Integer f = st.sky.get(day);
        return f == null || (f & FROZEN) != 0;
    }

    /** The clear-sky streak as it stands on {@code today}: 0 once a clear day went by without a stamp. */
    public static int streakNow(SkyHunt h, String today) {
        State st = h.quests;
        return missed(st, today) ? 0 : st.clear;
    }

    /** The Early Bird: a catch just now between 5 AM and sunrise (today's quests in the album). */
    static boolean earlyBird(SkyHunt h) {
        return h.quests.bird;
    }

    /** The badges to show: every one, but Night Owl only to those who earned it before 3.12. */
    public static List<SkyHunt.Badge> badgesFor(SkyHunt h) {
        List<SkyHunt.Badge> out = new ArrayList<SkyHunt.Badge>();
        for (SkyHunt.Badge b : SkyHunt.BADGES) if (!OWL.equals(b.id) || h.badges.containsKey(OWL)) out.add(b);
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // the family's goal

    /** Cloudy evenings among a family week's nights ({@link Family#nightsOf}), from any album's sky. */
    public static int cloudyEvenings(List<SkyHunt> albums, String week) {
        int n = 0;
        for (String night : Family.nightsOf(week)) {
            for (SkyHunt h : albums) {
                Integer f = h.quests.sky.get(night);
                if (f != null && (f & CLOUDY) != 0) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    /** The week's goal with {@code cloudy} cloudy evenings: a seventh off for each, never under 5 nor over the target. */
    public static int goal(int target, int cloudy) {
        if (cloudy <= 0) return target;
        int g = (int) Math.round(target * (7 - Math.min(7, cloudy)) / 7.0);
        return Math.min(target, Math.max(MIN_GOAL, g));
    }

    // ------------------------------------------------------------------------------------------------
    // making a day's quests

    /**
     * A day's quests for a place: the ☀ from the forecast ({@code day}: {@link QuestSky#dayQuest}'s, null on a covered day),
     * the ☾ from {@code evening} (the sky every 15 minutes from the end of civil twilight to bedtime), the ✦, and the
     * week's three. {@code layers}: the forecast has a high, a middle and a low cloud today.
     */
    public static Today make(SkyHunt.Deck d, String day, double latDeg, double lonDeg, TimeZone tz, SkyHunt.Mission sun,
                             List<SkyWindow.Sky> evening, boolean layers) {
        return make(d, day, latDeg, lonDeg, tz, sun, evening, layers, null);
    }

    /** As {@link #make}, the ☾ a space station's pass about half the evenings one flies over before bedtime ({@code passes}). */
    public static Today make(SkyHunt.Deck d, String day, double latDeg, double lonDeg, TimeZone tz, SkyHunt.Mission sun,
                             List<SkyWindow.Sky> evening, boolean layers, List<SkyWindow.Pass> passes) {
        Today t = new Today();
        if (sun != null) t.add(sun);
        long bed = bedtime(day, tz);
        SkyHunt.Mission ev = station(d, day, latDeg, lonDeg, tz, passes);
        if (ev == null) ev = evening(d, day, evening, bed, tz, random(day, latDeg, lonDeg, EVENING), sun != null && CARD.equals(sun.kind) ? sun.id : "");
        if (ev != null) t.add(ev);
        t.add(any(d, day, evening, bed, tz, random(day, latDeg, lonDeg, ANY), layers, ev != null ? ev.id : ""));
        t.addAll(week(d, weekOf(day), latDeg, lonDeg, tz));
        return t;
    }

    /**
     * A day's quests for a place from its forecast ({@code w}, null for none) and its evening's sky ({@code evening}, at
     * {@link #evening}'s moments): the ☀ ({@link QuestSky#dayQuest}), the ☾, the ✦ and the week's. {@code everyoneHas}: the
     * rarer cards every hunter has (the ☀ doesn't ask for them).
     */
    public static Today forDay(SkyHunt.Deck d, String day, double latDeg, double lonDeg, TimeZone tz, QuestSky.Weather w,
                               List<SkyWindow.Sky> evening, java.util.Set<String> everyoneHas) {
        return forDay(d, day, latDeg, lonDeg, tz, w, evening, everyoneHas, null);
    }

    /** As {@link #forDay}, with the space stations' passes ({@link SkyWindow#stationPasses}; null for none known). */
    public static Today forDay(SkyHunt.Deck d, String day, double latDeg, double lonDeg, TimeZone tz, QuestSky.Weather w,
                               List<SkyWindow.Sky> evening, java.util.Set<String> everyoneHas, List<SkyWindow.Pass> passes) {
        SkyHunt.Mission sun = QuestSky.dayQuest(w, day, latDeg, lonDeg, tz, everyoneHas, random(day, latDeg, lonDeg, DAY));
        return make(d, day, latDeg, lonDeg, tz, sun, evening, QuestSky.layers(w, day, latDeg, lonDeg, tz), passes);
    }

    /** The station quest's own coin (a slot of its own, so the other picks don't move); its hours round the pass. */
    static final int STATION = 5;
    static final long AROUND = 5 * 60_000L;

    /**
     * 3.11's station mission as the ☾ (+100): a pass of the ISS or Tiangong that peaks between the end of civil twilight
     * and bedtime, the highest if there are more, on about half such days (the day's and the place's coin, so the family
     * gets the same one), open from a few minutes before it rises to a few minutes after it's gone. Null otherwise.
     */
    static SkyHunt.Mission station(SkyHunt.Deck d, String day, double latDeg, double lonDeg, TimeZone tz, List<SkyWindow.Pass> passes) {
        if (passes == null || passes.isEmpty()) return null;
        long dusk = Tonight.crossing(at(day, 12, 0, tz), 12 * 3600_000L, Tonight.CIVIL_DEG, latDeg * Astro.DEG, lonDeg * Astro.DEG, false, false);
        long bed = bedtime(day, tz);
        if (dusk <= 0 || dusk >= bed) return null;
        SkyWindow.Pass best = null;
        SkyHunt.Card card = null;
        for (SkyWindow.Pass p : passes) {
            if (p.norad != SkyHunt.ISS && p.norad != SkyHunt.TIANGONG || p.peakMs < dusk || p.peakMs > bed) continue;
            SkyHunt.Card c = d.get("sat:" + p.norad);
            if (c != null && (best == null || p.maxAltDeg > best.maxAltDeg)) {
                best = p;
                card = c;
            }
        }
        if (best == null || random(day, latDeg, lonDeg, STATION).nextDouble() >= 0.5) return null;
        SkyHunt.Mission m = new SkyHunt.Mission();
        m.id = card.id;
        m.slot = EVENING;
        m.kind = CARD;
        m.level = 2;
        m.points = 100;
        m.words = "Catch " + card.name + " at " + clock(best.startMs, tz) + ", rising in the " + DayGuide.way(best.startAzDeg);
        m.from = best.startMs - AROUND;
        m.until = best.endMs + AROUND;
        return m;
    }

    /** The evening's moments the ☾ and the ✦ look at: every 15 minutes from the end of civil twilight to bedtime (none when it's light till then). */
    public static long[] evening(String day, double latDeg, double lonDeg, TimeZone tz) {
        long dusk = Tonight.crossing(at(day, 12, 0, tz), 12 * 3600_000L, Tonight.CIVIL_DEG, latDeg * Astro.DEG, lonDeg * Astro.DEG, false, false);
        long bed = bedtime(day, tz), q = 15 * 60_000L;
        if (dusk <= 0 || dusk > bed) return new long[0];
        long[] out = new long[(int) ((bed - dusk) / q) + 1];
        for (int i = 0; i < out.length; i++) out[i] = dusk + i * q;
        return out;
    }

    /** One thing up in the evening: its card, when it's first well up in a dark enough sky, and where then. */
    static final class Up {
        SkyHunt.Card card;
        long ms;
        double alt, az;
    }

    /** Up at least this long before bedtime: time to find it. */
    static final long SOON = 30 * 60_000L;

    /** The evening's things of a level (0 easy, 1 middling, 2 hard), each 20° up in a dark enough sky half an hour before bedtime. */
    static List<Up> ups(SkyHunt.Deck d, List<SkyWindow.Sky> skies, long bed, int levelFrom, int levelTo) {
        List<Up> out = new ArrayList<Up>();
        if (skies == null) return out;
        for (SkyHunt.Card c : d.cards) {
            int lv = SkyHunt.level(c);
            if (lv < levelFrom || lv > levelTo) continue;
            for (SkyWindow.Sky s : skies) {
                if (s.utcMs > bed - SOON) break;
                // the Moon and the planets from when the window catches them; the stars once it's dark
                boolean darkEnough = c.set == SkyHunt.Set.SOLAR ? !SkyHunt.daylight(s) : s.dark();
                if (!darkEnough) continue;
                double alt, az;
                if (c.dir != null) {
                    double[] e = s.enu(c.dir);
                    alt = Astro.altitude(e) / Astro.DEG;
                    az = Astro.azimuth(e) / Astro.DEG;
                } else {
                    SkyWindow.Item it = c.find.isEmpty() ? null : s.find(c.find);
                    if (it == null) continue;
                    alt = it.altDeg;
                    az = it.azDeg;
                }
                if (alt < SkyHunt.MISSION_ALT) continue;
                Up u = new Up();
                u.card = c;
                u.ms = s.utcMs;
                u.alt = alt;
                u.az = az;
                out.add(u);
                break;
            }
        }
        return out;
    }

    /** "high in the east from 7 PM" (the first quarter hour it's well up in a dark enough sky). */
    static String where(Up u, TimeZone tz) {
        String h = u.alt >= 45 ? "high" : u.alt >= 30 ? "halfway up" : "low";
        long q = 15 * 60_000L, t = (u.ms + q - 1) / q * q;
        return h + " in the " + DayGuide.way(u.az) + " from " + clock(t, tz);
    }

    static String name(SkyHunt.Card c) {
        return c.set == SkyHunt.Set.DEEP ? SkyHunt.the(c.name) : c.set == SkyHunt.Set.SOLAR && "moon".equals(c.id) ? "the Moon" : c.name;
    }

    /** The ☾: an easy or middling thing up before bedtime (+50, +75); null when nothing is. */
    static SkyHunt.Mission evening(SkyHunt.Deck d, String day, List<SkyWindow.Sky> skies, long bed, TimeZone tz, Random r, String avoid) {
        List<Up> ups = ups(d, skies, bed, 0, 1);
        for (int i = ups.size() - 1; i >= 0; i--) if (ups.get(i).card.id.equals(avoid)) ups.remove(i);
        if (ups.isEmpty()) return null;
        Up u = ups.get(r.nextInt(ups.size()));
        SkyHunt.Mission m = new SkyHunt.Mission();
        m.id = u.card.id;
        m.slot = EVENING;
        m.kind = CARD;
        m.level = SkyHunt.level(u.card);
        m.points = m.level == 0 ? 50 : 75;
        m.words = "Find " + name(u.card) + ", " + where(u, tz);
        m.from = startOf(day, tz);
        m.until = bed;
        return m;
    }

    /** The ✦: two new cards today, a hard thing up before bedtime, or a high, a middle and a low cloud (+100). */
    static SkyHunt.Mission any(SkyHunt.Deck d, String day, List<SkyWindow.Sky> skies, long bed, TimeZone tz, Random r, boolean layers, String avoid) {
        List<Up> hard = ups(d, skies, bed, 2, 2);
        for (int i = hard.size() - 1; i >= 0; i--) if (hard.get(i).card.id.equals(avoid)) hard.remove(i);
        int options = 1 + (hard.isEmpty() ? 0 : 1) + (layers ? 1 : 0), k = r.nextInt(options);
        SkyHunt.Mission m = new SkyHunt.Mission();
        m.slot = ANY;
        m.points = ANY_POINTS;
        m.level = 2;
        m.from = startOf(day, tz);
        m.until = endOf(day, tz);
        if (k == 1 && !hard.isEmpty()) {
            Up u = hard.get(r.nextInt(hard.size()));
            m.id = u.card.id;
            m.kind = CARD;
            m.words = "Find " + name(u.card) + ", " + where(u, tz);
            m.until = bed;
            return m;
        }
        if (k >= 1 && layers) {
            m.id = "q:layers";
            m.kind = SET;
            m.pool = "cloud:ci,cloud:cc,cloud:cs|cloud:ac,cloud:as,cloud:ns|cloud:cu,cloud:sc,cloud:st,cloud:cb";
            m.need = 3;
            m.tool = "clouds";
            m.words = "Catch a high, a middle and a low cloud";
            return m;
        }
        m.id = "q:new2";
        m.kind = NEW;
        m.need = 2;
        m.words = "Two new cards today";
        return m;
    }

    /** The cards a week's measuring quest takes: the Day tab's measurements. */
    static final String MEASURES = "day:earth,day:earth2,bow:measured,bow:index,bow:index2,bow:second,sunset:flat,sunset:greenrim,sky:blue,"
            + "day:spin,day:spin5,day:spin2,transit:measured";

    /** The week's three, picked by the week and the place from five (+75 each). */
    static List<SkyHunt.Mission> week(SkyHunt.Deck d, String week, double latDeg, double lonDeg, TimeZone tz) {
        StringBuilder clouds = new StringBuilder(), phases = new StringBuilder(), planets = new StringBuilder();
        for (SkyHunt.Card c : d.cards) {
            if (c.id.startsWith("cloud:")) clouds.append(clouds.length() > 0 ? "," : "").append(c.id);
            if (c.set == SkyHunt.Set.PHASES) phases.append(phases.length() > 0 ? "," : "").append(c.id);
            if (c.id.startsWith("planet:") && !c.id.equals("planet:Pluto")) planets.append(planets.length() > 0 ? "," : "").append(c.id);
        }
        planets.append(",day:venus,day:jupiter,day:jupiter-high,day:mars,day:mars-high,day:saturn");
        String[][] all = {
                {"clouds", SET, clouds.toString(), "2", "Catch 2 kinds of cloud", "clouds"},
                {"phases", SET, phases.toString(), "2", "Catch the Moon in 2 phases", "moon"},
                {"planet", SET, planets.toString(), "1", "Catch a planet, by day or by night", ""},
                {"new5", NEW, "", "5", "Find 5 new cards", ""},
                {"measure", SET, MEASURES, "1", "Make a Day measurement (the Earth, a rainbow, the Sun's turn)", ""}};
        List<String[]> pick = new ArrayList<String[]>();
        Collections.addAll(pick, all);
        Collections.shuffle(pick, random(week, latDeg, lonDeg, WEEK));
        List<SkyHunt.Mission> out = new ArrayList<SkyHunt.Mission>();
        long from = startOf(week, tz), until = startOf(after(week, 7), tz);
        for (int i = 0; i < 3; i++) {
            String[] w = pick.get(i);
            SkyHunt.Mission m = new SkyHunt.Mission();
            m.id = "w:" + week + ":" + w[0];
            m.slot = WEEK;
            m.kind = w[1];
            m.pool = w[2];
            m.need = Integer.parseInt(w[3]);
            m.words = w[4];
            m.tool = w[5];
            m.points = WEEK_POINTS;
            m.level = 1;
            m.from = from;
            m.until = until;
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // a Breakthrough's tip

    /**
     * A tip from the sky: the best Rare-or-better card {@code h} hasn't caught that's 20° up in one of {@code skies} (the
     * next seven evenings), scored by magnitude (6 for what only the window shows: a black hole, a spacecraft) + (40 -
     * altitude) / 10, two more within 10° of the Moon; lowest best. "" when none is.
     */
    public static String tip(SkyHunt.Deck d, SkyHunt h, List<SkyWindow.Sky> skies, TimeZone tz) {
        SkyHunt.Card best = null;
        SkyWindow.Sky bestSky = null;
        double bestScore = Double.MAX_VALUE, bestAlt = 0, bestAz = 0;
        for (SkyHunt.Card c : d.cards) {
            if (h.has(c.id) || Foils.tier(c).ordinal() < Foils.Tier.RARE.ordinal() || SkyHunt.level(c) < 0) continue;
            for (SkyWindow.Sky s : skies) {
                if (!s.dark()) continue;
                double[] e;
                if (c.dir != null) {
                    e = s.enu(c.dir);
                } else {
                    SkyWindow.Item it = c.find.isEmpty() ? null : s.find(c.find);
                    if (it == null || it.enu == null) continue;
                    e = it.enu;
                }
                double alt = Astro.altitude(e) / Astro.DEG;
                if (alt < SkyHunt.MISSION_ALT) continue;
                double score = (Double.isNaN(c.mag) ? 6 : c.mag) + (40 - alt) / 10;
                SkyWindow.Item moon = s.find("Moon");
                if (moon != null && moon.enu != null && moon.altDeg > 0 && Astro.sep(e, moon.enu) / Astro.DEG < 10) score += 2;
                if (score < bestScore) {
                    bestScore = score;
                    best = c;
                    bestSky = s;
                    bestAlt = alt;
                    bestAz = Astro.azimuth(e) / Astro.DEG;
                }
            }
        }
        if (best == null) return "";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEEE d MMMM", Locale.US);
        f.setTimeZone(tz);
        String high = bestAlt >= 45 ? "high" : bestAlt >= 30 ? "halfway up" : "low";
        return String.format(Locale.US, "A tip from the sky: find %s, %s in the %s at %s on %s. A %s card, +%d!", name(best), high, DayGuide.way(bestAz),
                clock(bestSky.utcMs, tz), f.format(new java.util.Date(bestSky.utcMs)), Foils.tier(best).word, best.points);
    }

    // ------------------------------------------------------------------------------------------------
    // kept in the album

    /** An album's stamps, streak and sky. */
    public static final class State {
        /** The quest day's sunrise (0: not known): a catch from 5 AM to then is the Early Bird's. */
        public long rise;
        /** The days with a stamp (the last 70), and every stamp ever. */
        public final TreeSet<String> stamps = new TreeSet<String>();
        public int stampN;
        public final List<Break> breaks = new ArrayList<Break>();
        /** The clear-sky streak, its best, and the last day it counted. */
        public int clear, best;
        public String last = "";
        /** What the sky did each day ({@link #FROZEN}, {@link #CLOUDY}). */
        public final TreeMap<String, Integer> sky = new TreeMap<String, Integer>();
        /** The weeks all three of the week's quests were done. */
        public final TreeSet<String> weeks = new TreeSet<String>();
        /** A catch between 5 AM and sunrise just now (not kept). */
        boolean bird;

        boolean empty() {
            return rise == 0 && stamps.isEmpty() && stampN == 0 && breaks.isEmpty() && clear == 0 && best == 0 && sky.isEmpty() && weeks.isEmpty();
        }

        /** Stamps toward the next Breakthrough (0 to 6). */
        public int toNext() {
            return stampN % STAMPS;
        }
    }

    /** A Breakthrough: its day, when, and its tip from the sky ("" until the Hunt tab works it out). */
    public static final class Break {
        public String day = "", tip = "";
        public long at;
    }

    /** A quest's own fields, after the mission's (none for a night's mission). */
    public static void toJson(Json j, SkyHunt.Mission m) {
        if (m.slot < 0) return;
        j.put("slot", m.slot).put("kind", m.kind).put("need", m.need).put("from", m.from).put("until", m.until);
        if (!m.pool.isEmpty()) j.put("pool", m.pool);
        if (!m.tool.isEmpty()) j.put("tool", m.tool);
    }

    public static void fromJson(JsonTree.Obj e, SkyHunt.Mission m) {
        m.slot = e.integer("slot", -1);
        if (m.slot < 0) return;
        m.kind = e.str("kind", CARD);
        m.need = Math.max(1, e.integer("need", 1));
        m.from = e.lng("from", 0);
        m.until = e.lng("until", 0);
        m.pool = e.str("pool", "");
        m.tool = e.str("tool", "");
    }

    /** The album's stamps, streak and sky, as "quests" (left out while there are none). */
    public static void toJson(Json j, SkyHunt h) {
        State st = h.quests;
        if (st.empty()) return;
        j.obj("quests").put("rise", st.rise).put("n", st.stampN).put("clear", st.clear).put("best", st.best).put("last", st.last);
        j.arr("stamps");
        for (String s : st.stamps) j.val(s);
        j.end();
        j.arr("breaks");
        for (Break b : st.breaks) j.obj().put("day", b.day).put("at", b.at).put("tip", b.tip).end();
        j.end();
        j.arr("sky");
        for (Map.Entry<String, Integer> e : st.sky.entrySet()) j.obj().put("d", e.getKey()).put("f", e.getValue()).end();
        j.end();
        j.arr("weeks");
        for (String w : st.weeks) j.val(w);
        j.end();
        j.end();
    }

    public static void fromJson(JsonTree.Obj o, SkyHunt h) {
        JsonTree.Obj q = o.obj("quests");
        if (q == null) return;
        State st = h.quests;
        st.rise = q.lng("rise", 0);
        st.stampN = Math.max(0, q.integer("n", 0));
        st.clear = Math.max(0, q.integer("clear", 0));
        st.best = Math.max(st.clear, q.integer("best", 0));
        st.last = q.str("last", "");
        for (String s : q.strs("stamps")) if (s.length() == 10) st.stamps.add(s);
        st.stampN = Math.max(st.stampN, st.stamps.size());
        for (JsonTree.Obj b : q.objs("breaks")) {
            Break k = new Break();
            k.day = b.str("day", "");
            k.at = b.lng("at", 0);
            k.tip = b.str("tip", "");
            st.breaks.add(k);
        }
        for (JsonTree.Obj s : q.objs("sky")) {
            String d = s.str("d", "");
            if (d.length() == 10) st.sky.put(d, s.integer("f", 0));
        }
        for (String w : q.strs("weeks")) if (w.length() == 10) st.weeks.add(w);
    }
}
