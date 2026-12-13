package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeSet;

/**
 * The Family Album (3.12): a page for each family week, and from 20 March one for the whole winter, worked out here and
 * drawn on the phone. A week is {@link Family}'s (Monday's night to Sunday's, a night running noon to noon), so a catch
 * at 11 PM on Sunday is in that week and one at 1 PM on Monday in the next.
 * <p>
 * A week's page: the family's catches together (as This week counts them), the goal and its patch when it was met, and
 * each hunter's cards of the week, up to four shown: foils first, then the rarest (the card's points), then the newest.
 * A card is in a week when the album saw it then: caught for the first time, turned foil, or last caught. One that two
 * hunters caught within ten minutes of each other ("Both saw it" gives the same moment) is marked "both" in each of
 * their rows. Our winter: the twelve best cards anyone in the family caught from 21 December to 20 March, each once,
 * with who caught it.
 */
public final class AlbumPages {
    private AlbumPages() {}

    /** A hunter's cards shown on a week's page; the cards on Our winter's. */
    public static final int SHOWN = 4, WINTER = 12;
    /** Two hunters' catches of one card this close (ms) were the same sighting: "both". */
    public static final long BOTH_MS = 10 * 60_000L;

    /** One card on a page: whose, when the album saw it, a foil (by the page's end), new then, both saw it. */
    public static final class Slot {
        public final SkyHunt.Card card;
        public int hunter;
        public long atMs;
        public boolean foil, fresh, both;
        /** Our winter: everyone who caught it then, the first first. */
        public final List<Integer> hunters = new ArrayList<Integer>();
        final List<long[]> seen = new ArrayList<long[]>();

        Slot(SkyHunt.Card card, int hunter, long atMs) {
            this.card = card;
            this.hunter = hunter;
            this.atMs = atMs;
        }

        @Override
        public String toString() {
            return card.id + (foil ? " foil" : "") + (both ? " both" : "");
        }
    }

    /** A hunter's row on a week's page. */
    public static final class Column {
        public int hunter, colour, score;
        public String name = "";
        /** This week's star (the most points, no dead heat). */
        public boolean star;
        /** Every card of theirs in the week, best first; the ones shown; how many more. */
        public final List<Slot> all = new ArrayList<Slot>(), shown = new ArrayList<Slot>();
        public int more;
    }

    /** A page: a week's, or Our winter. */
    public static final class Page {
        public String week = "", title = "", dates = "", line = "", summary = "";
        public boolean winter, family, met, goalKnown;
        /** The family's catches together that week (This week's count); Our winter: the different cards caught. */
        public int together, goal;
        /** The week's patch, when the family goal was met. */
        public SkyHunt.Badge patch;
        public final List<Column> columns = new ArrayList<Column>();
        /** Our winter's twelve. */
        public final List<Slot> best = new ArrayList<Slot>();
    }

    /** Foils first, then the rarest (the card's points), then the newest. */
    public static final Comparator<Slot> ORDER = new Comparator<Slot>() {
        @Override
        public int compare(Slot a, Slot b) {
            if (a.foil != b.foil) return a.foil ? -1 : 1;
            if (a.card.points != b.card.points) return b.card.points - a.card.points;
            if (a.atMs != b.atMs) return a.atMs > b.atMs ? -1 : 1;
            return a.card.id.compareTo(b.card.id);
        }
    };

    // ------------------------------------------------------------------------------------------------
    // a week's page

    /** Week {@code week}'s page (its Monday's night, as {@link Family#weekOf} names it) from every hunter's album. */
    public static Page plan(List<SkyHunt> albums, Family f, String week, SkyHunt.Deck d, TimeZone tz) {
        Page p = new Page();
        p.week = week;
        List<String> nights = Family.nightsOf(week);
        if (nights.isEmpty() || d == null || albums == null) return p;
        String from = nights.get(0), to = nights.get(6);
        p.family = f != null && f.isFamily();
        p.title = "Week of " + dayMonth(week);
        p.dates = span(from, to);
        p.together = Family.catches(albums, week);
        Family.Goal g = f != null ? f.goals.get(week) : null;
        if (p.family && g != null) {
            p.goalKnown = true;
            p.goal = g.goalNow();
            p.met = g.met;
            if (g.met) p.patch = Family.patch(g);
        }
        int star = p.family ? Family.star(albums, week) : 0;
        for (SkyHunt h : albums) {
            Column col = new Column();
            col.hunter = h.hunter;
            Family.Hunter who = f != null ? f.hunter(h.hunter) : null;
            col.name = who != null ? who.label() : "Hunter " + h.hunter;
            col.colour = who != null ? who.colour : Family.COLOURS[(Math.max(1, h.hunter) - 1) % Family.COLOURS.length];
            col.score = Family.score(h, week);
            col.star = star == h.hunter && star > 0;
            for (SkyHunt.Caught k : h.caught.values()) {
                SkyHunt.Card c = d.get(k.id);
                if (c == null) continue;
                boolean[] fresh = new boolean[1];
                long at = moment(k, from, to, tz, fresh);
                if (at < 0) continue;
                Slot s = new Slot(c, h.hunter, at);
                s.fresh = fresh[0];
                s.foil = Foils.isFoil(k) && SkyHunt.nightOf(k.foilMs, tz).compareTo(to) <= 0;
                s.both = bothSaw(albums, h, k.id, at);
                col.all.add(s);
            }
            Collections.sort(col.all, ORDER);
            for (int i = 0; i < col.all.size() && i < SHOWN; i++) col.shown.add(col.all.get(i));
            col.more = col.all.size() - col.shown.size();
            p.columns.add(col);
        }
        p.summary = summary(p);
        p.line = p.title + " · " + (p.family ? p.together + (p.together == 1 ? " catch together" : " catches together")
                : p.together + (p.together == 1 ? " catch" : " catches")) + (p.summary.isEmpty() ? "" : " · " + p.summary);
        return p;
    }

    /**
     * When album {@code k} saw its card between the nights {@code from} and {@code to}: its first catch (then
     * {@code fresh[0]}), the moment it turned foil, or its last catch; -1 if none of them was then.
     */
    static long moment(SkyHunt.Caught k, String from, String to, TimeZone tz, boolean[] fresh) {
        if (in(k.firstMs, from, to, tz)) {
            fresh[0] = true;
            return k.firstMs;
        }
        if (Foils.isFoil(k) && in(k.foilMs, from, to, tz)) return k.foilMs;
        if (in(k.lastMs, from, to, tz)) return k.lastMs;
        return -1;
    }

    static boolean in(long ms, String from, String to, TimeZone tz) {
        if (ms <= 0) return false;
        String n = SkyHunt.nightOf(ms, tz);
        return n.compareTo(from) >= 0 && n.compareTo(to) <= 0;
    }

    /** Another hunter caught card {@code id} within {@link #BOTH_MS} of {@code atMs}. */
    static boolean bothSaw(List<SkyHunt> albums, SkyHunt mine, String id, long atMs) {
        for (SkyHunt o : albums) {
            if (o == mine || o.hunter == mine.hunter) continue;
            SkyHunt.Caught k = o.caught.get(id);
            if (k == null) continue;
            if (near(k.firstMs, atMs) || near(k.lastMs, atMs) || Foils.isFoil(k) && near(k.foilMs, atMs)) return true;
        }
        return false;
    }

    static boolean near(long a, long b) {
        return a > 0 && b > 0 && Math.abs(a - b) <= BOTH_MS;
    }

    /**
     * The week in a line: each hunter's best card that only they caught ("Sam's sundog, Dad's Jupiter"), then the best
     * one they both saw ("both: the Moon"); "" with nothing caught.
     */
    static String summary(Page p) {
        List<String> parts = new ArrayList<String>();
        Slot both = null;
        for (Column c : p.columns) {
            for (Slot s : c.all) if (s.both && (both == null || ORDER.compare(s, both) < 0)) both = s;
            for (Slot s : c.all) {
                if (s.both) continue;
                parts.add((p.family || !c.name.startsWith("Hunter ") ? c.name + "'s" : "Your") + " " + bare(s.card.name));
                break;
            }
        }
        if (both != null) parts.add("both: " + lower(both.card.name));
        StringBuilder b = new StringBuilder();
        for (String s : parts) b.append(b.length() > 0 ? ", " : "").append(s);
        return b.toString();
    }

    /** A card's name after "Sam's": "sundog" for "A sundog", "Moon" for "the Moon", "Jupiter". */
    public static String bare(String name) {
        String n = name.trim();
        String l = n.toLowerCase(Locale.US);
        if (l.startsWith("the ")) return n.substring(4);
        if (l.startsWith("an ")) return n.substring(3);
        if (l.startsWith("a ")) return n.substring(2);
        return n;
    }

    /** A card's name in the middle of a line: "the Moon", "a sundog", "Jupiter". */
    public static String lower(String name) {
        String n = name.trim();
        String l = n.toLowerCase(Locale.US);
        if (l.startsWith("the ") || l.startsWith("an ") || l.startsWith("a ")) return Character.toLowerCase(n.charAt(0)) + n.substring(1);
        return n;
    }

    // ------------------------------------------------------------------------------------------------
    // the weeks there are, and Our winter

    /** The weeks with something in any album, newest first, this week ({@code thisWeek}) always among them and nothing after it. */
    public static List<String> weeks(List<SkyHunt> albums, String thisWeek, TimeZone tz) {
        TreeSet<String> s = new TreeSet<String>();
        if (!thisWeek.isEmpty()) s.add(thisWeek);
        if (albums != null) {
            for (SkyHunt h : albums) {
                for (SkyHunt.Caught k : h.caught.values()) {
                    addWeek(s, k.firstMs, tz);
                    addWeek(s, k.lastMs, tz);
                    if (Foils.isFoil(k)) addWeek(s, k.foilMs, tz);
                }
                for (Map.Entry<String, int[]> e : h.nights.entrySet()) if (e.getValue()[0] > 0 || e.getValue()[1] > 0) s.add(Family.weekOf(e.getKey()));
            }
        }
        List<String> out = new ArrayList<String>();
        for (String w : s.descendingSet()) if (!w.isEmpty() && (thisWeek.isEmpty() || w.compareTo(thisWeek) <= 0)) out.add(w);
        return out;
    }

    private static void addWeek(TreeSet<String> s, long ms, TimeZone tz) {
        if (ms > 0) s.add(Family.weekOf(SkyHunt.nightOf(ms, tz)));
    }

    /** The winter Our winter shows now: the year it ended in (from 20 March to 20 December), 0 before 20 March. */
    public static int winterYear(long nowMs, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(nowMs);
        int md = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
        return md >= 320 && md <= 1220 ? c.get(Calendar.YEAR) : 0;
    }

    /**
     * Our winter, the one ending in March of {@code year}: the twelve best cards anyone caught from the night of 21
     * December to the night of 20 March, each once, with everyone who caught it (the first first), "both" when two caught
     * it within ten minutes of each other.
     */
    public static Page winter(List<SkyHunt> albums, Family f, int year, SkyHunt.Deck d, TimeZone tz) {
        Page p = new Page();
        p.winter = true;
        p.family = f != null && f.isFamily();
        String from = String.format(Locale.US, "%04d-12-21", year - 1), to = String.format(Locale.US, "%04d-03-20", year);
        p.title = "Our winter";
        p.dates = span(from, to);
        if (albums == null || d == null) return p;
        Map<String, Slot> byId = new LinkedHashMap<String, Slot>();
        for (SkyHunt h : albums) {
            for (SkyHunt.Caught k : h.caught.values()) {
                SkyHunt.Card c = d.get(k.id);
                if (c == null) continue;
                boolean[] fresh = new boolean[1];
                long at = moment(k, from, to, tz, fresh);
                if (at < 0) continue;
                boolean foil = Foils.isFoil(k) && SkyHunt.nightOf(k.foilMs, tz).compareTo(to) <= 0;
                Slot s = byId.get(k.id);
                if (s == null) byId.put(k.id, s = new Slot(c, h.hunter, at));
                for (long[] o : s.seen) if (o[0] != h.hunter && near(o[1], at)) s.both = true;
                s.seen.add(new long[]{h.hunter, at});
                s.foil |= foil;
                s.fresh |= fresh[0];
            }
        }
        for (Slot s : byId.values()) {
            Collections.sort(s.seen, new Comparator<long[]>() {
                @Override
                public int compare(long[] a, long[] b) {
                    return a[1] != b[1] ? (a[1] < b[1] ? -1 : 1) : (int) (a[0] - b[0]);
                }
            });
            s.atMs = s.seen.get(0)[1];
            s.hunter = (int) s.seen.get(0)[0];
            for (long[] o : s.seen) if (!s.hunters.contains((int) o[0])) s.hunters.add((int) o[0]);
        }
        List<Slot> all = new ArrayList<Slot>(byId.values());
        Collections.sort(all, ORDER);
        for (int i = 0; i < all.size() && i < WINTER; i++) p.best.add(all.get(i));
        p.together = all.size();
        p.line = "Our winter · " + p.together + (p.together == 1 ? " card" : " different cards") + (p.family ? " between you" : "")
                + (p.best.isEmpty() ? "" : " · the best " + (p.best.size() == WINTER ? "twelve" : String.valueOf(p.best.size())));
        return p;
    }

    // ------------------------------------------------------------------------------------------------
    // dates in words

    /** "11 January" for "2027-01-11". */
    public static String dayMonth(String night) {
        int[] v = ymd(night);
        return v == null ? night : v[2] + " " + TradingCards.MONTHS[v[1] - 1];
    }

    /** "11–17 January 2027", "28 December 2026 – 3 January 2027". */
    public static String span(String from, String to) {
        int[] a = ymd(from), b = ymd(to);
        if (a == null || b == null) return from + " – " + to;
        if (a[0] == b[0] && a[1] == b[1]) return a[2] + "–" + b[2] + " " + TradingCards.MONTHS[b[1] - 1] + " " + b[0];
        if (a[0] == b[0]) return a[2] + " " + TradingCards.MONTHS[a[1] - 1] + " – " + b[2] + " " + TradingCards.MONTHS[b[1] - 1] + " " + b[0];
        return a[2] + " " + TradingCards.MONTHS[a[1] - 1] + " " + a[0] + " – " + b[2] + " " + TradingCards.MONTHS[b[1] - 1] + " " + b[0];
    }

    static int[] ymd(String night) {
        if (night == null || !night.matches("\\d{4}-\\d{2}-\\d{2}")) return null;
        return new int[]{Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)), Integer.parseInt(night.substring(8, 10))};
    }
}
