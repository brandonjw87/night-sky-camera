package com.brandon.nightsky;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.SkyHunt;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * Family Hunt on the phone (3.10): the family ({@link Family}) kept in Sky Hunt's preferences beside the albums, each
 * hunter's album under its own key (hunter 1's is the album kept since 3.4, untouched) and its snapshots in its own
 * folder; whose turn it is; the family's goal checked after every catch (the Sky tab's and the Day tools', all through
 * {@link Hunt}); "Both saw it"; hunters added, changed and removed. What changes an album holds {@link Hunt}'s lock,
 * as a Day tool's catch does.
 */
final class Hunters {
    /** The family's key in Sky Hunt's preferences. */
    static final String KEY = "family";

    private Hunters() {}

    /**
     * (3.11 robot seam) How far the Family robot's clock runs ahead of the phone's (ms), so it can hunt through a week's
     * end and four weeks whatever day it runs. Always 0 on a phone.
     */
    static volatile long robotAheadMs;

    /** The time now (Unix ms) for a Sky tab catch and the family's weeks: the phone's clock. */
    static long now() {
        return System.currentTimeMillis() + robotAheadMs;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(Hunt.PREFS, Context.MODE_PRIVATE);
    }

    /** The family as kept: one hunter, the album that's there, until a second is added. */
    static Family family(Context c) {
        return Family.fromJson(prefs(c).getString(KEY, ""));
    }

    static void save(Context c, Family f) {
        prefs(c).edit().putString(KEY, f.toJson()).apply();
    }

    /** Who's hunting: every catch is theirs (1, the album there already, with no family). */
    static int active(Context c) {
        return family(c).activeHunter().id;
    }

    /** Every hunter's album, in the family's order; {@code mine} (an album in memory) stands for its own hunter's. */
    static List<SkyHunt> albums(Context c, Family f, SkyHunt mine) {
        List<SkyHunt> out = new ArrayList<SkyHunt>();
        for (Family.Hunter h : f.hunters) out.add(mine != null && mine.hunter == h.id ? mine : Hunt.load(c, h.id));
        return out;
    }

    /** This week's family goal, counted again; a new week's kept the first time it's seen (its target fixed from then). */
    static Family.Goal goal(Context c, String week, List<SkyHunt> albums) {
        synchronized (Hunt.class) {
            Family f = family(c);
            boolean fresh = !f.goals.containsKey(week);
            Family.Goal g = f.goal(week, albums);
            if (fresh) save(c, f);
            return g;
        }
    }

    /** Hunter {@code id}'s turn: every catch theirs from now, and tonight's missions the same as the last hunter's. */
    static void switchTo(Context c, int id) {
        synchronized (Hunt.class) {
            Family f = family(c);
            if (f.hunter(id) == null || f.active == id) return;
            SkyHunt was = Hunt.load(c, f.active), now = Hunt.load(c, id);
            f.active = id;
            save(c, f);
            if (Family.shareMissions(was, now)) Hunt.save(c, now);
        }
    }

    /**
     * After a catch by {@code h}'s hunter (kept already): the family's goal counted again, and when it's just been met,
     * every album kept with its 100 points (and the Sky Team badge on the fourth week), and the news on the catch's
     * lines ({@code o}, when given) for its banner. Null with one hunter, or when nothing new was met.
     */
    static Family.Met afterCatch(Context c, SkyHunt h, SkyHunt.Outcome o) {
        synchronized (Hunt.class) {
            Family f = family(c);
            if (!f.isFamily()) return null;
            List<SkyHunt> all = albums(c, f, h);
            Family.Met m = f.check(all, now(), TimeZone.getDefault());
            if (m != null) {
                for (SkyHunt a : all) Hunt.save(c, a);
                if (o != null) {
                    o.badges.add(Family.metNews(m.goal));
                    SkyHunt.Badge team = SkyHunt.badge(Family.TEAM);
                    if (team != null && m.team.contains(h.hunter)) o.badges.add(team);
                }
            }
            save(c, f);
            return m;
        }
    }

    /**
     * "Both saw it": hunter {@code other} gets catch {@code o}, made by {@code from}'s hunter at {@code atMs} (the same
     * card, the stars' check the same, tonight's missions shared), and the moment's snapshot {@code snap} in their own
     * folder when it's a new card for them (or one they had without a snapshot). Its points are their own album's. Null
     * if there's no such hunter.
     */
    static SkyHunt.Outcome bothSaw(Context c, SkyHunt.Deck d, SkyHunt from, int other, SkyHunt.Outcome o, long atMs, Bitmap snap) {
        synchronized (Hunt.class) {
            if (d == null || from == null || o == null || other == from.hunter || family(c).hunter(other) == null) return null;
            SkyHunt h = Hunt.load(c, other);
            SkyHunt.Outcome got = Family.bothSaw(d, from, h, o.card, o.phase != null ? o.phase.id : null, o.locked, atMs, TimeZone.getDefault());
            if (snap != null) {
                SkyHunt.Caught k = h.caught.get(o.card.id);
                if (k != null && (got.fresh || got.lockUpgrade || k.snap.isEmpty())) {
                    String name = Hunt.keepSnap(c, other, k.id, snap);
                    if (!name.isEmpty()) k.snap = name;
                }
                SkyHunt.Caught kp = got.phase != null ? h.caught.get(got.phase.id) : null;
                if (kp != null && (got.phaseFresh || kp.snap.isEmpty())) {
                    String name = Hunt.keepSnap(c, other, kp.id, snap);
                    if (!name.isEmpty()) kp.snap = name;
                }
            }
            Hunt.save(c, h);
            return got;
        }
    }

    /**
     * The family begun ("Add a second hunter?"): hunter 1 (the album so far) named {@code firstName}, a second hunter
     * {@code name} with an empty album, and the question never asked again. The new hunter, or null.
     */
    static Family.Hunter begin(Context c, String firstName, String name) {
        synchronized (Hunt.class) {
            Family f = family(c);
            f.asked = true;
            f.hunter(1).name = Family.clean(firstName);
            Family.Hunter h = f.add(name);
            if (h != null) clear(c, h.id);
            save(c, f);
            return h;
        }
    }

    /** "Not now": one hunter, nothing changed, the question not asked again. */
    static void skip(Context c) {
        synchronized (Hunt.class) {
            Family f = family(c);
            f.asked = true;
            save(c, f);
        }
    }

    /** Another hunter (null when there are four). */
    static Family.Hunter add(Context c, String name) {
        synchronized (Hunt.class) {
            Family f = family(c);
            f.asked = true;
            Family.Hunter h = f.add(name);
            if (h != null) clear(c, h.id);
            save(c, f);
            return h;
        }
    }

    /** A hunter's new name and colour. */
    static void change(Context c, int id, String name, int colour) {
        synchronized (Hunt.class) {
            Family f = family(c);
            Family.Hunter h = f.hunter(id);
            if (h == null) return;
            h.name = Family.clean(name);
            h.colour = colour | 0xFF000000;
            save(c, f);
        }
    }

    /** A hunter gone, their album and snapshots with them (never hunter 1's: the first album). */
    static void remove(Context c, int id) {
        synchronized (Hunt.class) {
            Family f = family(c);
            if (!f.remove(id)) return;
            save(c, f);
            clear(c, id);
        }
    }

    /** No album or snapshots left under a hunter's number (a new hunter starts empty, one removed leaves nothing). */
    private static void clear(Context c, int id) {
        if (id <= 1) return;
        prefs(c).edit().remove(Family.albumKey(id)).apply();
        File dir = Hunt.snapFile(c, Family.snapFolder(id));
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (File x : fs) {
                //noinspection ResultOfMethodCallIgnored
                x.delete();
            }
        }
        //noinspection ResultOfMethodCallIgnored
        dir.delete();
    }
}
