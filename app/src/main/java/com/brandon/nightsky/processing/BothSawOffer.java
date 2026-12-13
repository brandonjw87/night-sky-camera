package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Family Hunt's "Both saw it" off the Sky tab (3.11). The Day tab's tools (and the Moonshot and the meteor shower's
 * picture) catch through {@code Hunt.catchDay}, often a few cards at once: a Sunshot gives the Sun, its spots and a giant
 * group, a plane its kind and its height. So what's on offer to the other hunters is every catch the hunter made in the
 * last {@link Family#BOTH_MS} (8 seconds after the last one), each with its own moment. A ✓ gives that hunter all of
 * them, each through {@link Family#bothSaw} as on the Sky tab: the same card caught at the same moment (a foil too, in
 * the same sky), at their own album's points, nothing for a card they had. A catch after the 8 seconds, or by another
 * hunter, or once someone has been given these, starts a new offer.
 */
public final class BothSawOffer {
    /** Whose catches these are (a hunter's number). */
    public final int catcher;
    /** The catches on offer, in the order they came, and each one's moment (UTC ms). */
    public final List<SkyHunt.Outcome> catches = new ArrayList<SkyHunt.Outcome>();
    public final List<Long> times = new ArrayList<Long>();
    /** The hunters given them (their numbers). */
    public final List<Integer> given = new ArrayList<Integer>();
    private long lastMs;

    public BothSawOffer(int catcher) {
        this.catcher = catcher;
    }

    /** Whether a catch is offered at all: a card caught, with two hunters or more (one hunter: nobody to give it to). */
    public static boolean wanted(Family f, SkyHunt.Outcome o) {
        return f != null && f.isFamily() && o != null && o.card != null;
    }

    /**
     * Catch {@code o}, made by hunter {@code who} at {@code atMs}, onto this offer: where it went (the same card caught
     * again takes its old place, at its new moment), or -1 when it needs an offer of its own (another hunter's, the 8
     * seconds over, or these given already).
     */
    public int join(int who, SkyHunt.Outcome o, long atMs) {
        if (o == null || o.card == null || who != catcher || !given.isEmpty() || !catches.isEmpty() && !open(atMs)) return -1;
        int i = indexOf(o.card.id);
        if (i >= 0) {
            catches.set(i, o);
            times.set(i, atMs);
        } else {
            catches.add(o);
            times.add(atMs);
            i = catches.size() - 1;
        }
        lastMs = Math.max(lastMs, atMs);
        return i;
    }

    /** Where card {@code id} is on the offer, or -1. */
    public int indexOf(String id) {
        for (int i = 0; i < catches.size(); i++) if (catches.get(i).card.id.equals(id)) return i;
        return -1;
    }

    /** Still on offer at {@code nowMs}: within {@link Family#BOTH_MS} of the last catch. */
    public boolean open(long nowMs) {
        return !catches.isEmpty() && nowMs - lastMs < Family.BOTH_MS;
    }

    /** When the offer closes (UTC ms). */
    public long closesAt() {
        return lastMs + Family.BOTH_MS;
    }

    /**
     * Hunter {@code to}'s ✓ at {@code nowMs}: true the first time, while it's open (false for the catcher, a hunter
     * given them already, or an offer that's over). Then each catch goes into their album through {@link Family#bothSaw}.
     */
    public boolean give(int to, long nowMs) {
        if (to == catcher || given.contains(to) || !open(nowMs)) return false;
        given.add(to);
        return true;
    }

    /** What's on offer, in words: "A sundog", "The Sun, Sunspots", "The Sun, Sunspots and 2 more". */
    public String words() {
        int n = catches.size();
        if (n == 0) return "";
        String a = cap(catches.get(0).card.title());
        if (n == 1) return a;
        String b = cap(catches.get(1).card.title());
        if (n == 2) return a + ", " + b;
        return a + ", " + b + " and " + (n - 2) + " more";
    }

    /** What a ✓ says once given: "Dad +90 ✓", or "Dad had it ✓" ("had them" for more than one) when nothing was new to them. */
    public static String givenWords(String name, List<SkyHunt.Outcome> got) {
        int pts = points(got);
        if (pts > 0) return String.format(Locale.US, "%s +%d ✓", name, pts);
        return name + (got != null && got.size() > 1 ? " had them ✓" : " had it ✓");
    }

    /** The points a ✓ earned, all together. */
    public static int points(List<SkyHunt.Outcome> got) {
        int pts = 0;
        if (got != null) for (SkyHunt.Outcome g : got) pts += g.points;
        return pts;
    }

    /** Of what a ✓ earned, the one whose sound to play ({@link Chimes#forCatch}): the most points; null when nothing earned any. */
    public static SkyHunt.Outcome loudest(List<SkyHunt.Outcome> got) {
        SkyHunt.Outcome best = null;
        if (got != null) for (SkyHunt.Outcome g : got) if (g.points > 0 && (best == null || g.points > best.points)) best = g;
        return best;
    }

    static String cap(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
