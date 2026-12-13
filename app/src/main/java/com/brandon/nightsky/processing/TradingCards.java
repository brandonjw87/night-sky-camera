package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Show-a-friend trading cards (3.12): what a caught card says when it's opened as a trading card. Its face: the card's
 * name and set, its rarity and the points it earned, the day it was caught, the stars' ★, the hunter's first name in
 * their colour and its number in the deck. Its back: one fact, your own measurement (the number the Day tool measured
 * when it caught it: water's index from your rainbow, the Earth's size, a snowflake's...) and ribbons for a card seen on
 * 3, 10 and 25 different days: bronze, silver and gold. Ribbons earn no points, so there's nothing to farm.
 * <p>
 * A day here is a quest day ({@link Quests#dayOf}: 5 AM to 5 AM, as the Sky Stamps count them), so a night out past
 * midnight is one day. The measurement and the days are kept in the album beside each card ({@link SkyHunt.Caught}'s
 * {@code note}, {@code days} and {@code lastDay}) as optional fields: an older album reads without them, and a card
 * kept before 3.12 counts from its first day.
 */
public final class TradingCards {
    private TradingCards() {}

    /** A card's measurement is at most this many letters. */
    public static final int NOTE_MAX = 60;
    /** The ribbons: seen on this many different days, its name and colour. */
    public static final int[] RIBBON_DAYS = {3, 10, 25};
    public static final String[] RIBBONS = {"bronze", "silver", "gold"};
    public static final int[] RIBBON_COLOURS = {0xFFCD7F32, 0xFFC9D1D9, 0xFFFFC94A};
    static final String[] MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
            "November", "December"};

    // ------------------------------------------------------------------------------------------------
    // your measurement

    /** A measurement as a card's back keeps it: one line, the spaces tidied, at most {@link #NOTE_MAX} letters ("" for none). */
    public static String clean(String note) {
        if (note == null) return "";
        String s = note.trim().replaceAll("\\s+", " ");
        if (s.length() <= NOTE_MAX) return s;
        String cut = s.substring(0, NOTE_MAX - 1);
        int sp = cut.lastIndexOf(' ');
        if (sp > NOTE_MAX / 2) cut = cut.substring(0, sp);
        return cut.trim() + "…";
    }

    /** A catch's measurement onto its card, the newest kept (none given: the card keeps the one it had). */
    public static void note(SkyHunt.Caught k, String note) {
        String n = clean(note);
        if (k != null && !n.isEmpty()) k.note = n;
    }

    /** The Rainbow Lab's: "Water's index 1.334 ± 0.003", or for a fogbow how far it was from your shadow. */
    public static String rainbowNote(String index, boolean fog, double peakDeg) {
        if (fog) return String.format(Locale.US, "A fogbow %.1f° from your shadow", peakDeg);
        return index == null || index.isEmpty() ? "" : "Water's index " + index;
    }

    /** Measure the Earth's: "39,300 km round (1.7% off)", "40,000 km round (spot on)". */
    public static String earthNote(double km, double percentOff) {
        if (Double.isNaN(km) || km <= 0) return "";
        double off = Math.abs(percentOff);
        long tens = Math.round(km / 100) * 100;
        return String.format(Locale.US, "%,d km round (%s)", tens, off < 0.05 ? "spot on" : String.format(Locale.US, "%.1f%% off", off));
    }

    /** The Snowflake Catcher's: "2.4 mm across" ("About 2.4 mm across" when the phone's distance wasn't measured). */
    public static String snowNote(double mm, boolean scaleKnown) {
        if (Double.isNaN(mm) || mm <= 0) return "";
        return String.format(Locale.US, "%s%.1f mm across", scaleKnown ? "" : "About ", mm);
    }

    /** The Cloud Collector's: "Cyanometer 27: a deep blue" where it measured the sky's blue, else the cloud's cover. */
    public static String cloudNote(double cyan, double cover) {
        if (!Double.isNaN(cyan)) {
            String how = cyan < 8 ? "a pale, milky sky" : cyan < 16 ? "a soft blue" : cyan < 25 ? "a good clear blue" : cyan < 35 ? "a deep blue"
                    : "a very deep blue";
            return String.format(Locale.US, "Cyanometer %.0f: %s", cyan, how);
        }
        if (!Double.isNaN(cover) && cover > 0) return String.format(Locale.US, "%.0f%% of the sky cloudy", Math.min(100, cover * 100));
        return "";
    }

    /** The Sunset Lab's: "Squashed to 0.87, 1.2° up". */
    public static String squashNote(double ratio, double altDeg) {
        if (Double.isNaN(ratio) || ratio <= 0) return "";
        return Double.isNaN(altDeg) ? String.format(Locale.US, "Squashed to %.2f", ratio) : String.format(Locale.US, "Squashed to %.2f, %.1f° up", ratio, altDeg);
    }

    // ------------------------------------------------------------------------------------------------
    // the days it's been seen on, and the ribbons

    /** After a catch at {@code nowMs}: the card (and with the Moon its phase card) counted for one more day if it's a new one. */
    public static void seen(SkyHunt h, SkyHunt.Card c, SkyHunt.Card ph, long nowMs, TimeZone tz) {
        if (h == null) return;
        if (c != null) seen(h.caught.get(c.id), nowMs, tz);
        if (ph != null) seen(h.caught.get(ph.id), nowMs, tz);
    }

    /**
     * Card {@code k} seen at {@code nowMs}: one more day when it's a later day than the last one counted. A card new now, or
     * kept before 3.12, counts from its first day (so a card first caught on another day is on its second now).
     */
    public static void seen(SkyHunt.Caught k, long nowMs, TimeZone tz) {
        if (k == null) return;
        String today = Quests.dayOf(nowMs, tz);
        if (k.lastDay.isEmpty()) {
            String first = Quests.dayOf(k.firstMs > 0 ? k.firstMs : nowMs, tz);
            k.days = first.equals(today) ? 1 : 2;
            k.lastDay = today.compareTo(first) >= 0 ? today : first;
            return;
        }
        if (today.compareTo(k.lastDay) > 0) {
            k.days++;
            k.lastDay = today;
        }
    }

    /** The different days a card's been seen on (one kept before 3.12 and not seen since: 1, or 2 if its first and last catches were days apart). */
    public static int days(SkyHunt.Caught k, TimeZone tz) {
        if (k == null) return 0;
        if (k.days > 0) return k.days;
        return Quests.dayOf(k.firstMs, tz).equals(Quests.dayOf(Math.max(k.firstMs, k.lastMs), tz)) ? 1 : 2;
    }

    /** The ribbons a card seen on {@code days} different days has: 0 to 3 (bronze at 3, silver at 10, gold at 25). */
    public static int ribbons(int days) {
        int n = 0;
        for (int d : RIBBON_DAYS) if (days >= d) n++;
        return n;
    }

    /** "Seen on 7 days · first 12 January 2027"; "Seen on 1 day: 12 January 2027". */
    public static String daysWords(SkyHunt.Caught k, TimeZone tz) {
        if (k == null) return "";
        int n = days(k, tz);
        return n <= 1 ? "Seen on 1 day: " + longDate(k.firstMs, tz) : "Seen on " + n + " days · first " + longDate(k.firstMs, tz);
    }

    /** What's next: "2 more days to the bronze ribbon", "All three ribbons!" */
    public static String ribbonWords(int days) {
        for (int i = 0; i < RIBBON_DAYS.length; i++) {
            if (days < RIBBON_DAYS[i]) {
                int more = RIBBON_DAYS[i] - days;
                return String.format(Locale.US, "%d more day%s to the %s ribbon", more, more == 1 ? "" : "s", RIBBONS[i]);
            }
        }
        return "All three ribbons!";
    }

    /** "12 January 2027", in the zone. */
    public static String longDate(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms);
        return c.get(Calendar.DAY_OF_MONTH) + " " + MONTHS[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR);
    }

    // ------------------------------------------------------------------------------------------------
    // a hunter's cards in order, and what each says

    /** A hunter's cards for Show my cards: Legendary first, down to Common, and within each the newest first. */
    public static List<SkyHunt.Card> order(final SkyHunt h, SkyHunt.Deck d) {
        List<SkyHunt.Card> out = new ArrayList<SkyHunt.Card>();
        if (h == null || d == null) return out;
        for (SkyHunt.Caught k : h.caught.values()) {
            SkyHunt.Card c = d.get(k.id);
            if (c != null) out.add(c);
        }
        Collections.sort(out, new Comparator<SkyHunt.Card>() {
            @Override
            public int compare(SkyHunt.Card a, SkyHunt.Card b) {
                int t = Foils.tier(b).ordinal() - Foils.tier(a).ordinal();
                if (t != 0) return t;
                long fa = h.caught.get(a.id).firstMs, fb = h.caught.get(b.id).firstMs;
                if (fa != fb) return fa > fb ? -1 : 1;
                return a.id.compareTo(b.id);
            }
        });
        return out;
    }

    /** A hunter's first name: their name up to its first space ("" for none). */
    public static String firstName(String name) {
        if (name == null) return "";
        String s = name.trim();
        int sp = s.indexOf(' ');
        return sp > 0 ? s.substring(0, sp) : s;
    }

    /**
     * One fact for a card's back: a planet's own (its size, moons, day and year), the Moon's, a star's from the catalogue
     * ({@code starLine}, worked out on the phone: "" for none), else what the card says it is.
     */
    public static String fact(SkyHunt.Card c, String starLine) {
        if (c == null) return "";
        if (c.id.startsWith("planet:")) {
            String name = c.id.substring(7);
            for (int p = 0; p < Planets.NAMES.length; p++) if (Planets.NAMES[p].equals(name)) return WorldFacts.planet(p);
        }
        if ("moon".equals(c.id) || c.set == SkyHunt.Set.PHASES) {
            return "The Moon is 3,474 km (2,159 miles) across, about a quarter as wide as the Earth, and about 384,000 km (239,000 miles) "
                    + "away: light from it takes 1.3 seconds to reach you.";
        }
        if (starLine != null && !starLine.isEmpty()) return starLine;
        if (c.about.isEmpty()) return "";
        if (c.set == SkyHunt.Set.CONSTELLATIONS) return c.name + "'s name means " + c.about + ".";
        String a = cap(c.about);
        return a.endsWith(".") || a.endsWith("!") || a.endsWith("?") ? a : a + ".";
    }

    /** Everything a trading card says, face and back. */
    public static final class Face {
        public String name = "", set = "", tier = "", date = "", hunter = "", number = "", foil = "", about = "";
        public int points, tierColour, hunterColour;
        public Foils.Tier rarity = Foils.Tier.COMMON;
        public boolean star, isFoil;
        public String fact = "", note = "", days = "", next = "";
        public int dayCount, ribbons;

        /** The same card with no name on it, as a card shared with "Hide names on shared cards" on. */
        public Face withoutName() {
            Face f = new Face();
            f.name = name;
            f.set = set;
            f.tier = tier;
            f.date = date;
            f.number = number;
            f.foil = foil;
            f.about = about;
            f.points = points;
            f.tierColour = tierColour;
            f.hunterColour = hunterColour;
            f.rarity = rarity;
            f.star = star;
            f.isFoil = isFoil;
            f.fact = fact;
            f.note = note;
            f.days = days;
            f.next = next;
            f.dayCount = dayCount;
            f.ribbons = ribbons;
            return f;
        }

        /** The face's words, as a screen reader says them. */
        public String frontWords() {
            StringBuilder b = new StringBuilder(name).append(". ").append(tier).append(" card, ").append(points).append(" points. ").append(set)
                    .append(". Caught ").append(date).append('.');
            if (star) b.append(" Checked by the stars.");
            if (isFoil) b.append(' ').append(foil).append('.');
            if (!hunter.isEmpty()) b.append(" ").append(hunter).append("'s card.");
            return b.append(" Number ").append(number).append(". Tap to turn it over.").toString();
        }

        /** The back's words, as a screen reader says them. */
        public String backWords() {
            StringBuilder b = new StringBuilder(name).append(", the back. ");
            if (!fact.isEmpty()) b.append(fact).append(' ');
            if (!note.isEmpty()) b.append("Your measurement: ").append(note).append(". ");
            b.append(days).append(". ");
            if (ribbons > 0) b.append(ribbons == 1 ? "A bronze ribbon. " : ribbons == 2 ? "Bronze and silver ribbons. " : "Bronze, silver and gold ribbons! ");
            b.append(next).append('.');
            if (!hunter.isEmpty()) b.append(" ").append(hunter).append("'s card.");
            return b.append(" Tap to turn it back.").toString();
        }
    }

    /**
     * What card {@code c} ({@code k} in the album) says as hunter {@code hunterName}'s trading card (their first name only;
     * none when {@code hideName}, as for a card shared with "Hide names" on): number {@code number} of {@code of} in the
     * deck, {@code fact} for its back.
     */
    public static Face face(SkyHunt.Card c, SkyHunt.Caught k, int number, int of, String hunterName, int hunterColour, boolean hideName,
                            String fact, TimeZone tz) {
        Face f = new Face();
        Foils.Tier t = Foils.tier(c);
        f.name = cap(c.name);
        f.set = c.set.title;
        f.about = c.set == SkyHunt.Set.CONSTELLATIONS || c.set == SkyHunt.Set.SOLAR ? cap(c.title()) : cap(c.about);
        f.rarity = t;
        f.tier = t.word;
        f.tierColour = t.colour;
        f.points = k != null ? k.points : c.points;
        f.date = k != null ? longDate(k.firstMs, tz) : "";
        f.star = k != null && k.locked;
        f.isFoil = Foils.isFoil(k);
        f.foil = f.isFoil ? "✦ Foil: " + Foils.reason(k.foil, c) : "";
        f.hunter = hideName ? "" : firstName(hunterName);
        f.hunterColour = hunterColour | 0xFF000000;
        f.number = number > 0 ? number + "/" + of : "";
        f.fact = fact == null ? "" : fact;
        f.note = k != null ? k.note : "";
        f.dayCount = days(k, tz);
        f.days = daysWords(k, tz);
        f.ribbons = ribbons(f.dayCount);
        f.next = ribbonWords(f.dayCount);
        return f;
    }

    /** A card's number in the deck (1 for the first), 0 if it isn't there. */
    public static int number(SkyHunt.Deck d, SkyHunt.Card c) {
        return d == null || c == null ? 0 : d.cards.indexOf(c) + 1;
    }

    static String cap(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // kept in the album

    /** Into a card's JSON: its measurement and its days, each left out while it has none (an older album's reader never sees them). */
    public static void toJson(Json j, SkyHunt.Caught k) {
        if (!k.note.isEmpty()) j.put("note", k.note);
        if (k.days > 0 && !k.lastDay.isEmpty()) j.put("days", k.days).put("lastDay", k.lastDay);
    }

    /** And back: none in an album from before 3.12 (a card then counts from its first day). */
    public static void fromJson(JsonTree.Obj e, SkyHunt.Caught k) {
        k.note = clean(e.str("note", ""));
        String last = e.str("lastDay", "");
        k.lastDay = last.matches("\\d{4}-\\d{2}-\\d{2}") ? last : "";
        k.days = k.lastDay.isEmpty() ? 0 : Math.max(1, e.integer("days", 1));
    }
}
