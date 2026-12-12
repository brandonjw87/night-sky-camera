package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * Family Hunt (3.10): two to four hunters sharing one phone, each with their own Sky Hunt album ({@link SkyHunt}: its
 * cards, points, rank and badges). One of them is hunting at a time, and every catch is theirs. Right after a catch,
 * "Both saw it" gives another hunter the same card, caught at the same moment and checked by the stars the same way;
 * what it earns them is what their own album makes of it (nothing for a card they had). Tonight's missions are the
 * same for everyone, and each does them for themselves.
 * <p>
 * A week runs from Monday's night to Sunday's (a night is noon to noon, {@link SkyHunt#nightOf}). Each hunter's score
 * for it is the points they made in it; the higher gets the week's star, and a tie is a dead heat. The family also has
 * a goal together: a number of catches between them (a catch both saw counts once), 10 the first week, then two more
 * than last week's catches, never under 8 or over 25. Meeting it earns every hunter 100 points and the family the week's
 * patch; four weeks met, everyone gets the Sky Team badge.
 * <p>
 * The album there before (3.4 to 3.9) is hunter 1's, kept where it always was; the others are kept apart, each under
 * its own key with its own snapshot folder. The family is kept as JSON beside the albums.
 */
public final class Family {
    /** At most this many hunters. */
    public static final int MAX = 4;
    /** The hunters' colours to pick from; a new hunter gets the first nobody has. */
    public static final int[] COLOURS = {0xFF4FC3F7, 0xFFFF8A65, 0xFFBA68C8, 0xFF81C784, 0xFFF06292, 0xFFFFD54F};
    /** How long after a catch "Both saw it" can give it to another hunter (ms). */
    public static final long BOTH_MS = 8000;
    /** The family goal: the first week's, the fewest and the most catches, and how many more than last week's. */
    public static final int FIRST_TARGET = 10, MIN_TARGET = 8, MAX_TARGET = 25, MORE = 2;
    /** What meeting it earns each hunter, and the weeks met that make a Sky Team. */
    public static final int MET_POINTS = 100, TEAM_WEEKS = 4;
    /** The Sky Team badge (one of {@link SkyHunt#BADGES}: earned here, never by a catch itself). */
    public static final String TEAM = "team";
    /** The nights of points and catches each album keeps (ten weeks). */
    public static final int KEEP_NIGHTS = 70;
    /** A hunter's name is at most this long. */
    public static final int NAME_MAX = 16;
    /** The patches' colours, week after week. */
    static final int[] PATCH_COLOURS = {0xFF4FC3F7, 0xFFFFB74D, 0xFF81C784, 0xFFBA68C8, 0xFFF06292, 0xFF4DB6AC, 0xFFFFD54F, 0xFF9575CD};

    /** A hunter: their number (1 to 4: which album is theirs), their name and their colour. */
    public static final class Hunter {
        public final int id;
        public String name;
        public int colour;

        public Hunter(int id, String name, int colour) {
            this.id = id;
            this.name = clean(name);
            this.colour = colour | 0xFF000000;
        }

        /** Their name, or "Hunter 2" when they haven't given one. */
        public String label() {
            return name.isEmpty() ? "Hunter " + id : name;
        }
    }

    /** A week's family goal: the week (its Monday's night), the catches to make and made, and when it was met. */
    public static final class Goal {
        public final String week;
        public int target, got;
        public boolean met;
        public long metMs;
        /** 3.12 Sky Quests: the week's cloudy evenings so far, each a seventh off the goal ({@link #goalNow}). */
        public int cloudy;

        Goal(String week) {
            this.week = week;
        }

        /** 3.12 Sky Quests: the catches it takes now: the target, a seventh off for each cloudy evening, never under 5. */
        public int goalNow() {
            return Quests.goal(target, cloudy);
        }
    }

    /** What meeting a week's goal did: the goal (the week's patch), and who got the Sky Team badge with it (their ids). */
    public static final class Met {
        public final Goal goal;
        public final List<Integer> team = new ArrayList<Integer>();

        Met(Goal goal) {
            this.goal = goal;
        }
    }

    /** The hunters, by number. */
    public final List<Hunter> hunters = new ArrayList<Hunter>();
    /** Who's hunting (a hunter's number): every catch is theirs. */
    public int active = 1;
    /** "Add a second hunter?" has been asked, and answered or skipped: it's asked once. */
    public boolean asked;
    /** Each week's goal, by its week (Monday's night), oldest first. The ones met are the family's patches. */
    public final TreeMap<String, Goal> goals = new TreeMap<String, Goal>();

    /** One hunter: the album that's there already. */
    public Family() {
        hunters.add(new Hunter(1, "", COLOURS[0]));
    }

    // ------------------------------------------------------------------------------------------------
    // the hunters

    /** Two hunters or more: then there's a week to score, a goal to meet, and "Both saw it". */
    public boolean isFamily() {
        return hunters.size() >= 2;
    }

    public Hunter hunter(int id) {
        for (Hunter h : hunters) if (h.id == id) return h;
        return null;
    }

    /** Whoever's hunting (hunter 1 if the one kept has gone). */
    public Hunter activeHunter() {
        Hunter h = hunter(active);
        return h != null ? h : hunters.get(0);
    }

    /** A new hunter with the first free number and colour; null when there are four already. */
    public Hunter add(String name) {
        if (hunters.size() >= MAX) return null;
        int id = 2;
        while (hunter(id) != null) id++;
        Hunter h = new Hunter(id, name, freeColour());
        hunters.add(h);
        Collections.sort(hunters, new Comparator<Hunter>() {
            @Override
            public int compare(Hunter a, Hunter b) {
                return a.id - b.id;
            }
        });
        return h;
    }

    /** A hunter gone (never hunter 1, whose album was the first); if they were hunting, hunter 1 is now. */
    public boolean remove(int id) {
        Hunter h = hunter(id);
        if (h == null || id == 1) return false;
        hunters.remove(h);
        if (active == id) active = 1;
        return true;
    }

    /** The first colour no hunter has (the first of all if they're all taken). */
    int freeColour() {
        for (int c : COLOURS) {
            boolean used = false;
            for (Hunter h : hunters) used |= h.colour == c;
            if (!used) return c;
        }
        return COLOURS[hunters.size() % COLOURS.length];
    }

    /** A name as kept: no spaces at the ends or doubled, at most {@link #NAME_MAX} letters. */
    public static String clean(String name) {
        if (name == null) return "";
        String s = name.trim().replaceAll("\\s+", " ");
        return s.length() > NAME_MAX ? s.substring(0, NAME_MAX).trim() : s;
    }

    /** Where a hunter's album is kept in Sky Hunt's preferences: hunter 1's where the one album always was. */
    public static String albumKey(int hunter) {
        return hunter <= 1 ? "hunt" : "hunt:" + hunter;
    }

    /** A hunter's snapshots, in the hunt folder: hunter 1's in the folder itself (as always), the others' in "2/" and so on. */
    public static String snapFolder(int hunter) {
        return hunter <= 1 ? "" : hunter + "/";
    }

    // ------------------------------------------------------------------------------------------------
    // the nights and the weeks

    /**
     * A catch's points, and whether it counts as one of the family's catches, added to its night in an album (only the
     * last {@link #KEEP_NIGHTS} nights are kept). {@link SkyHunt#caught} calls it for every catch.
     */
    public static void tally(SkyHunt h, String night, int points, int catches) {
        if (!isNight(night)) return;
        int[] n = h.nights.get(night);
        if (n == null) h.nights.put(night, n = new int[2]);
        n[0] = Math.max(0, n[0] + points);
        n[1] = Math.max(0, n[1] + catches);
        prune(h.nights);
    }

    static void prune(TreeMap<String, int[]> nights) {
        while (nights.size() > KEEP_NIGHTS) nights.remove(nights.firstKey());
    }

    /** "2026-12-07": a night's date (and only that). */
    static boolean isNight(String s) {
        return s != null && s.matches("\\d{4}-\\d{2}-\\d{2}");
    }

    /** The week a night is in, named by its Monday's night: "2026-12-07" for any night from Monday 7 to Sunday 13 December. */
    public static String weekOf(String night) {
        Calendar c = date(night);
        if (c == null) return "";
        c.add(Calendar.DAY_OF_MONTH, -((c.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7));
        return name(c);
    }

    /** A week's seven nights, Monday's to Sunday's. */
    public static List<String> nightsOf(String week) {
        List<String> out = new ArrayList<String>();
        Calendar c = date(week);
        if (c == null) return out;
        for (int k = 0; k < 7; k++) {
            out.add(name(c));
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        return out;
    }

    /** The week before ("2026-11-30" for "2026-12-07"). */
    public static String weekBefore(String week) {
        Calendar c = date(week);
        if (c == null) return "";
        c.add(Calendar.DAY_OF_MONTH, -7);
        return name(c);
    }

    /** The nights left in a night's week, that night's too: 7 on a Monday, 1 on a Sunday. */
    public static int nightsLeft(String night) {
        return 7 - Math.max(0, nightsOf(weekOf(night)).indexOf(night));
    }

    /** A night's date at noon, in UTC (the date is all that matters: no clock changes); null if it isn't one. */
    private static Calendar date(String night) {
        if (!isNight(night)) return null;
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 12, 0);
        return c;
    }

    private static String name(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** "7 Dec" for "2026-12-07". */
    public static String shortDate(String night) {
        Calendar c = date(night);
        if (c == null) return night;
        String[] mon = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        return c.get(Calendar.DAY_OF_MONTH) + " " + mon[c.get(Calendar.MONTH)];
    }

    // ------------------------------------------------------------------------------------------------
    // the week's scores and the star

    /** A hunter's score for a week: the points they made in its nights. */
    public static int score(SkyHunt h, String week) {
        int s = 0;
        for (String n : nightsOf(week)) {
            int[] v = h.nights.get(n);
            if (v != null) s += v[0];
        }
        return s;
    }

    /** A hunter's own catches in a week (a card they got with "Both saw it" was someone else's catch). */
    public static int catches(SkyHunt h, String week) {
        int s = 0;
        for (String n : nightsOf(week)) {
            int[] v = h.nights.get(n);
            if (v != null) s += v[1];
        }
        return s;
    }

    /** The family's catches in a week, between them all. */
    public static int catches(List<SkyHunt> albums, String week) {
        int s = 0;
        for (SkyHunt h : albums) s += catches(h, week);
        return s;
    }

    /** The week's star: the hunter with the most points (0 when nobody has any yet, or two are level at the top). */
    public static int star(List<SkyHunt> albums, String week) {
        int best = 0, who = 0;
        boolean level = false;
        for (SkyHunt h : albums) {
            int s = score(h, week);
            if (s > best) {
                best = s;
                who = h.hunter;
                level = false;
            } else if (s == best && s > 0) {
                level = true;
            }
        }
        return level ? 0 : who;
    }

    /** Two hunters or more level at the top, with points: a dead heat. */
    public static boolean deadHeat(List<SkyHunt> albums, String week) {
        int best = 0, at = 0;
        for (SkyHunt h : albums) {
            int s = score(h, week);
            if (s > best) {
                best = s;
                at = 1;
            } else if (s == best && s > 0) {
                at++;
            }
        }
        return best > 0 && at >= 2;
    }

    /**
     * The week's star in words: "★ Sam leads with 240 points", "Dead heat! 120 points each" or "No points yet this
     * week"; for a week that's over ({@code over}), "Last week's ★: Sam, with 310 points" ("" if nobody scored).
     */
    public String starWords(List<SkyHunt> albums, String week, boolean over) {
        int best = 0;
        for (SkyHunt h : albums) best = Math.max(best, score(h, week));
        if (best == 0) return over ? "" : "No points yet this week: every catch counts";
        if (deadHeat(albums, week)) {
            return (over ? "Last week: a dead heat, " : "Dead heat! ") + String.format(Locale.US, "%,d points each", best);
        }
        Hunter h = hunter(star(albums, week));
        String who = h != null ? h.label() : "Hunter " + star(albums, week);
        return over ? String.format(Locale.US, "Last week's ★: %s, with %,d points", who, best)
                : String.format(Locale.US, "★ %s leads with %,d points", who, best);
    }

    // ------------------------------------------------------------------------------------------------
    // tonight's missions, and "Both saw it"

    /**
     * Tonight's missions, the same for everyone: {@code to} gets {@code from}'s night's missions (none of them done yet)
     * unless it has that night's already (or a later night's). True if it changed.
     */
    public static boolean shareMissions(SkyHunt from, SkyHunt to) {
        if (from == null || to == null || from == to || from.night.isEmpty() || from.missions.isEmpty()) return false;
        if (to.night.compareTo(from.night) > 0 || from.night.equals(to.night) && !to.missions.isEmpty()) return false;
        List<SkyHunt.Mission> ms = new ArrayList<SkyHunt.Mission>();
        for (SkyHunt.Mission m : from.missions) {
            SkyHunt.Mission c = new SkyHunt.Mission();
            c.id = m.id;
            c.words = m.words;
            c.level = m.level;
            c.points = m.points;
            Quests.copy(m, c); // 3.12 Sky Quests: a quest's slot, cards and hours too
            ms.add(c);
        }
        to.setNight(from.night, ms);
        return true;
    }

    /**
     * "Both saw it": hunter {@code h} gets the card {@code from}'s hunter just caught ({@code card}, with the Moon its
     * phase card {@code phaseId}), caught at the same moment and checked by the stars the same way, tonight's missions
     * shared first. Its points are what {@code h}'s own album makes of it: the card's for a new one, nothing for one it
     * had (but a mission it hadn't done yet still counts). It isn't another catch for the family goal: that one counts once.
     */
    public static SkyHunt.Outcome bothSaw(SkyHunt.Deck d, SkyHunt from, SkyHunt h, SkyHunt.Card card, String phaseId, boolean locked, long atMs,
                                          TimeZone tz) {
        shareMissions(from, h);
        SkyHunt.Outcome o = h.caught(d, card, atMs, locked, tz, phaseId);
        if (o.points > 0) tally(h, SkyHunt.nightOf(atMs, tz), 0, -1);
        return o;
    }

    // ------------------------------------------------------------------------------------------------
    // the family goal

    /**
     * A week's goal, made the first time it's wanted (its target fixed then: {@link #target}), its catches counted again
     * from every hunter's album ({@code albums}).
     */
    public Goal goal(String week, List<SkyHunt> albums) {
        Goal g = goals.get(week);
        if (g == null) {
            g = new Goal(week);
            g.target = target(week, albums);
            goals.put(week, g);
        }
        g.got = catches(albums, week);
        g.cloudy = Math.max(g.cloudy, Quests.cloudyEvenings(albums, week)); // 3.12 Sky Quests: cloudy evenings cost nothing
        return g;
    }

    /**
     * A new week's target: 10 for the family's first week; after that, two more than last week's catches between them,
     * but never under 8 or over 25 (a week off doesn't make the next one hard, a huge one doesn't make it impossible).
     */
    public int target(String week, List<SkyHunt> albums) {
        if (goals.lowerKey(week) == null) return FIRST_TARGET;
        String last = weekBefore(week);
        int got = catches(albums, last);
        Goal lg = goals.get(last);
        // (its own count too: a hunter gone since took their catches with them)
        if (lg != null) got = Math.max(got, lg.got);
        return Math.max(MIN_TARGET, Math.min(MAX_TARGET, got + MORE));
    }

    /**
     * After a catch at {@code nowMs}: the week's goal counted again from every hunter's album ({@code albums}, one each),
     * and when that meets it for the first time, 100 points for every hunter (on the week's score too), the week's patch,
     * and on the fourth week met, the Sky Team badge for every hunter without it. Null when nothing new was met (and with
     * one hunter: no family, no goal).
     */
    public Met check(List<SkyHunt> albums, long nowMs, TimeZone tz) {
        if (!isFamily()) return null;
        String night = SkyHunt.nightOf(nowMs, tz);
        Goal g = goal(weekOf(night), albums);
        if (g.met || g.got < g.goalNow()) return null; // 3.12 Sky Quests: less for each cloudy evening
        g.met = true;
        g.metMs = nowMs;
        Met m = new Met(g);
        for (SkyHunt h : albums) {
            h.points += MET_POINTS;
            tally(h, night, MET_POINTS, 0);
        }
        if (weeksMet() >= TEAM_WEEKS) {
            for (SkyHunt h : albums) {
                if (h.badges.containsKey(TEAM)) continue;
                h.badges.put(TEAM, nowMs);
                m.team.add(h.hunter);
            }
        }
        return m;
    }

    /** The weeks the family met its goal. */
    public int weeksMet() {
        int n = 0;
        for (Goal g : goals.values()) if (g.met) n++;
        return n;
    }

    /** The family's patches: the weeks met, newest first. */
    public List<Goal> patches() {
        List<Goal> out = new ArrayList<Goal>();
        for (Goal g : goals.descendingMap().values()) if (g.met) out.add(g);
        return out;
    }

    /** A week's patch, to draw as a badge: two stars, in a colour that changes week by week. */
    public static SkyHunt.Badge patch(Goal g) {
        Calendar c = date(g.week);
        int k = c == null ? 0 : (int) Math.floorMod(c.getTimeInMillis() / (7 * 86400_000L), (long) PATCH_COLOURS.length);
        return new SkyHunt.Badge("patch:" + g.week, "Week of " + shortDate(g.week), String.format(Locale.US, "%d catches together, and the "
                + "family goal met!", g.got), PATCH_COLOURS[k], "team");
    }

    /** The news of a goal met, as a catch's line ("Badge: Family goal met! +100 each"). */
    public static SkyHunt.Badge metNews(Goal g) {
        return new SkyHunt.Badge("patch:" + g.week, "Family goal met! +" + MET_POINTS + " each, and this week's patch", "", patch(g).colour, "team");
    }

    // ------------------------------------------------------------------------------------------------
    // kept as JSON

    public String toJson() {
        Json j = new Json().obj();
        j.put("v", 1).put("active", active).put("asked", asked);
        j.arr("hunters");
        for (Hunter h : hunters) j.obj().put("id", h.id).put("name", h.name).put("colour", String.format(Locale.US, "#%06X", h.colour & 0xFFFFFF)).end();
        j.end();
        j.arr("goals");
        for (Goal g : goals.values()) {
            j.obj().put("week", g.week).put("target", g.target).put("got", g.got).put("met", g.met).put("at", g.metMs);
            if (g.cloudy > 0) j.put("cloudy", g.cloudy); // 3.12 Sky Quests
            j.end();
        }
        j.end();
        return j.end().toString();
    }

    /** What {@link #toJson} wrote (one hunter, and no error, if the text isn't that). */
    public static Family fromJson(String text) {
        Family f = new Family();
        if (text == null || text.trim().isEmpty()) return f;
        try {
            JsonTree.Obj o = JsonTree.object(text);
            if (o == null) return f;
            List<Hunter> hs = new ArrayList<Hunter>();
            for (JsonTree.Obj e : o.objs("hunters")) {
                int id = e.integer("id", 0);
                boolean dup = false;
                for (Hunter h : hs) dup |= h.id == id;
                if (id < 1 || id > MAX || dup) continue;
                hs.add(new Hunter(id, e.str("name", ""), colour(e.str("colour", ""), COLOURS[(id - 1) % COLOURS.length])));
            }
            if (!hs.isEmpty()) {
                Hunter first = f.hunters.get(0);
                f.hunters.clear();
                f.hunters.addAll(hs);
                // hunter 1 is always there: the first album
                if (f.hunter(1) == null) f.hunters.add(first);
                Collections.sort(f.hunters, new Comparator<Hunter>() {
                    @Override
                    public int compare(Hunter a, Hunter b) {
                        return a.id - b.id;
                    }
                });
            }
            f.active = o.integer("active", 1);
            if (f.hunter(f.active) == null) f.active = 1;
            f.asked = o.bool("asked", false);
            for (JsonTree.Obj e : o.objs("goals")) {
                String w = e.str("week", "");
                if (!isNight(w)) continue;
                Goal g = new Goal(w);
                g.target = Math.max(1, e.integer("target", FIRST_TARGET));
                g.got = Math.max(0, e.integer("got", 0));
                g.met = e.bool("met", false);
                g.metMs = e.lng("at", 0);
                g.cloudy = Math.max(0, Math.min(7, e.integer("cloudy", 0))); // 3.12 Sky Quests (none before)
                f.goals.put(w, g);
            }
        } catch (RuntimeException ignored) {
            // a damaged record: one hunter, the album as it is
        }
        return f;
    }

    /** "#4FC3F7" as a colour ({@code def} if it isn't one). */
    static int colour(String s, int def) {
        if (s == null || !s.matches("#[0-9A-Fa-f]{6}")) return def;
        return 0xFF000000 | Integer.parseInt(s.substring(1), 16);
    }

    /** An album's nights, into its JSON (version 2 on): [{"n":"2026-12-06","p":40,"c":2}, ...]. */
    public static void nightsToJson(Json j, Map<String, int[]> nights) {
        j.arr("nights");
        for (Map.Entry<String, int[]> e : nights.entrySet()) j.obj().put("n", e.getKey()).put("p", e.getValue()[0]).put("c", e.getValue()[1]).end();
        j.end();
    }

    /** And back (a version 1 album has none: its nights start now). */
    public static void nightsFromJson(JsonTree.Obj o, TreeMap<String, int[]> nights) {
        for (JsonTree.Obj e : o.objs("nights")) {
            String n = e.str("n", "");
            if (isNight(n)) nights.put(n, new int[]{Math.max(0, e.integer("p", 0)), Math.max(0, e.integer("c", 0))});
        }
        prune(nights);
    }
}
