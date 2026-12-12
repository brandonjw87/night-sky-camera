package com.brandon.nightsky;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Quests;
import com.brandon.nightsky.processing.SkyHunt;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Sky Quests (3.12) on the Hunt tab: today's quests (☀ ☾ ✦), each with the button that opens what catches it, the Sky
 * Stamps and the clear-sky streak, what to spot right now, a Breakthrough's tip; this week's three. A quest newly done
 * plays the ta-da once. With no quests yet (no place known), how to get them.
 */
final class QuestViews {
    static final int GOLD = SkyHuntActivity.GOLD, WHITE = SkyHuntActivity.WHITE, GREY = SkyHuntActivity.GREY, DIM = SkyHuntActivity.DIM,
            GREEN = SkyHuntActivity.GREEN;
    /** For the robots: a quest's row ("quest:0", the ☀'s; "quest:w0" this week's first), its button ("quest:0:go"), the stamps, the streak. */
    static final String ROW = "quest:", STAMPS = "quest:stamps", STREAK = "quest:streak", COVERED = "quest:covered", NOW = "quest:now",
            TIP = "quest:tip";
    /** Where the quests the Hunt tab has shown done are kept (their ta-da played once). */
    static final String PREFS = "sky_quests", SEEN = "seen";

    private QuestViews() {}

    /** Today's quests and this week's, into the page. */
    static void add(final SkyHuntActivity a, LinearLayout col) {
        SkyHunt h = a.hunt;
        long now = QuestBook.now();
        TimeZone tz = TimeZone.getDefault();
        String today = Quests.dayOf(now, tz);
        LinearLayout c = FamilyViews.card(a);
        c.addView(FamilyViews.text(a, "Today's quests", 18, GOLD, true));
        boolean fresh = Quests.hasQuests(h) && today.equals(h.night);
        // (an album from before 3.12: its night's missions while they're tonight's)
        List<SkyHunt.Mission> qs = fresh ? Quests.today(h) : !Quests.hasQuests(h) && QuestBook.current(h, now) ? h.missions
                : new java.util.ArrayList<SkyHunt.Mission>();
        if (qs.isEmpty()) {
            c.addView(FamilyViews.text(a, "Allow location in the Sky Window, and today's quests show here: one for the daytime sky, one "
                    + "for the evening before bedtime, one for any time.", 14, GREY, false), FamilyViews.gap(a, 4));
        }
        if (fresh && !hasSun(qs)) {
            TextView cv = FamilyViews.text(a, "☁ The sky's covered today. Nothing's lost: your stamps and streak wait for the next clear sky.",
                    14, WHITE, false);
            cv.setTag(COVERED);
            c.addView(cv, FamilyViews.gap(a, 8));
        }
        Set<String> seen = seen(a), shown = new HashSet<String>(seen);
        boolean tada = false;
        int k = 0;
        for (SkyHunt.Mission m : qs) {
            LinearLayout r = row(a, h, m, now, tz, ROW + (m.slot >= 0 ? m.slot : k));
            a.missionRows.add(r);
            c.addView(r, FamilyViews.gap(a, 8));
            k++;
            if (m.done && seen.add(key(h, m))) tada |= !shown.isEmpty() || m.doneMs > now - 10 * 60_000L;
        }
        if (fresh) {
            int done = 0;
            boolean missed = false;
            for (SkyHunt.Mission m : qs) {
                if (m.done) done++;
                else if (m.until > 0 && now >= m.until) missed = true;
            }
            // (once one's past its bedtime, "all of them" can't be had today: just how many)
            c.addView(FamilyViews.text(a, done == qs.size() ? "All of today's done: +" + Quests.ALL_DAY_POINTS + " ✓"
                    : missed ? String.format(Locale.US, "%d of %d done", done, qs.size())
                    : String.format(Locale.US, "%d of %d done · all of them: +%d more", done, qs.size(), Quests.ALL_DAY_POINTS), 13,
                    done == qs.size() ? GREEN : GOLD, false), FamilyViews.gap(a, 8));
        }
        // the stamps and the streak
        Quests.State st = h.quests;
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < Quests.STAMPS; i++) dots.append(i < st.toNext() ? '●' : '○');
        TextView sv = FamilyViews.text(a, String.format(Locale.US, "Sky Stamps %s · %d of %d to a Breakthrough", dots, st.toNext(), Quests.STAMPS), 15,
                WHITE, true);
        sv.setTag(STAMPS);
        c.addView(sv, FamilyViews.gap(a, 12));
        c.addView(FamilyViews.text(a, st.stamps.contains(today) ? "Today's stamp: ✓. Any catch on any day earns one; they never run out."
                : "Catch anything today for today's stamp. Every 7th (any days, they never run out): +" + Quests.BREAK_POINTS
                + " and a tip from the sky.", 12, DIM, false), FamilyViews.gap(a, 2));
        int streak = Quests.streakNow(h, today);
        TextView kv = FamilyViews.text(a, String.format(Locale.US, "Clear-sky streak: %d · cloudy days don't count%s", streak,
                st.best > streak ? " (best " + st.best + ")" : ""), 15, WHITE, true);
        kv.setTag(STREAK);
        c.addView(kv, FamilyViews.gap(a, 10));
        // what to spot now, in the daylight
        String rn = QuestBook.rightNow;
        if (!rn.isEmpty()) {
            final boolean venus = rn.startsWith("Venus");
            LinearLayout r = new LinearLayout(a);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setTag(NOW);
            r.addView(FamilyViews.text(a, "Right now: " + rn, 14, WHITE, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final SkyHunt.Card card = a.deck.get(venus ? "day:venus" : "moon");
            if (card != null) {
                Button b = chip(a, venus ? "Spot it" : "Find");
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        go(a, card, venus ? "venus" : "find");
                    }
                });
                r.addView(b);
            }
            c.addView(r, FamilyViews.gap(a, 10));
        }
        // the last Breakthrough's tip, for a week
        if (!st.breaks.isEmpty()) {
            Quests.Break b = st.breaks.get(st.breaks.size() - 1);
            if (!b.tip.isEmpty() && now - b.at < 7 * 86400_000L) {
                TextView tv = FamilyViews.text(a, "Breakthrough! " + b.tip, 14, GOLD, false);
                tv.setTag(TIP);
                c.addView(tv, FamilyViews.gap(a, 10));
            }
        }
        col.addView(c, FamilyViews.gap(a, 0));
        // this week's
        List<SkyHunt.Mission> ws = new java.util.ArrayList<SkyHunt.Mission>();
        for (SkyHunt.Mission m : Quests.week(h)) if (m.until > now && m.from <= now) ws.add(m);
        if (!ws.isEmpty()) {
            LinearLayout w = FamilyViews.card(a);
            w.addView(FamilyViews.text(a, "This week's quests", 18, GOLD, true));
            w.addView(FamilyViews.text(a, "New each Monday at 5 AM · all three: +" + Quests.ALL_WEEK_POINTS + " and a week stamp" + (st.weeks.isEmpty() ? ""
                    : String.format(Locale.US, " (%d so far)", st.weeks.size())), 12, DIM, false), FamilyViews.gap(a, 2));
            int i = 0;
            for (SkyHunt.Mission m : ws) {
                LinearLayout r = row(a, h, m, now, tz, ROW + "w" + i++);
                w.addView(r, FamilyViews.gap(a, 8));
                if (m.done && seen.add(key(h, m))) tada |= !shown.isEmpty() || m.doneMs > now - 10 * 60_000L;
            }
            col.addView(w, FamilyViews.gap(a, 12));
        }
        if (seen.size() != shown.size()) keep(a, seen);
        if (tada) HuntSounds.play(a, Chimes.MISSION);
    }

    static boolean hasSun(List<SkyHunt.Mission> qs) {
        for (SkyHunt.Mission m : qs) if (m.slot == Quests.DAY) return true;
        return false;
    }

    /** A quest's row: its mark (✓ when done), its words, how far along and its points, and the button to what catches it. */
    static LinearLayout row(final SkyHuntActivity a, SkyHunt h, final SkyHunt.Mission m, long now, TimeZone tz, String tag) {
        LinearLayout r = new LinearLayout(a);
        r.setTag(tag);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        String mark = m.done ? "✓" : m.slot >= 0 ? Quests.MARKS[Math.min(m.slot, Quests.MARKS.length - 1)] : "○";
        r.addView(FamilyViews.text(a, mark, 20, m.done ? GREEN : GOLD, true), new LinearLayout.LayoutParams(a.dp(30), ViewGroup.LayoutParams.WRAP_CONTENT));
        boolean over = !m.done && m.until > 0 && now >= m.until, early = !m.done && m.from > 0 && now < m.from;
        String sub;
        boolean pass = m.id.startsWith("sat:"); // a station's pass: its time is in its words, its hours just round it
        if (m.done) sub = "+" + m.points + " ✓";
        else if (over) sub = m.slot == Quests.WEEK ? "Over: new ones come on Monday" : pass ? "It's flown over: a new quest tomorrow"
                : "Bedtime's past: a new one tomorrow";
        else if (m.need > 1) sub = String.format(Locale.US, "%d of %d · +%d", Math.min(Quests.have(h, m), m.need), m.need, m.points);
        else sub = "+" + m.points + (early && !pass ? " · from " + Quests.clock(m.from, tz) : "");
        r.addView(FamilyViews.text(a, m.words + "\n" + sub, 14, m.done || over ? GREY : WHITE, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final SkyHunt.Card card = card(a, m);
        String label = m.done || over || card == null ? "" : label(a, card, m.tool);
        // the two tabs agree (3.11): no Find into a daylit Sky tab, which catches only the Moon (and planes) by day
        if ("Find".equals(label) && !a.missionsLater.isEmpty() && !"moon".equals(card.id)) label = "";
        if (!label.isEmpty()) {
            Button b = chip(a, label);
            b.setTag(tag + ":go");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    go(a, card, m.tool);
                }
            });
            r.addView(b);
        }
        return r;
    }

    /** The card a quest's button goes for: its own, the first of its list, or the Moon for the Moon's phases. */
    static SkyHunt.Card card(SkyHuntActivity a, SkyHunt.Mission m) {
        if (a.deck == null) return null;
        if ("moon".equals(m.tool)) return a.deck.get("moon");
        if (Quests.NEW.equals(m.kind) || m.slot == Quests.WEEK && m.tool.isEmpty() && !m.pool.startsWith("day:earth")) return null;
        if (Quests.SET.equals(m.kind)) {
            String first = m.pool.split("[,|]")[0];
            return a.deck.get(first);
        }
        return a.deck.get(m.id);
    }

    /** The button's words: the tool's name, "Spot it" for Venus, "Find" for the Sky Window's. */
    static String label(SkyHuntActivity a, SkyHunt.Card c, String tool) {
        if ("venus".equals(tool)) return "Spot it";
        Intent in = SkyHuntActivity.dayTool(a, c);
        if (in == null || in.getComponent() == null) return SkyHuntActivity.findName(c).isEmpty() ? "" : "Find";
        String k = in.getComponent().getShortClassName();
        if (k.endsWith("CloudActivity")) return "Cloud Collector";
        if (k.endsWith("HaloActivity")) return "Halo Hunter";
        if (k.endsWith("SnowActivity")) return "Snowflake Catcher";
        if (k.endsWith("PlaneActivity")) return "Plane Spotter";
        if (k.endsWith("SunsetActivity")) return "Sunset Lab";
        if (k.endsWith("ShadowActivity")) return "Earth's shadow";
        if (k.endsWith("EarthActivity")) return "Measure the Earth";
        if (k.endsWith("VenusActivity")) return "Spot it";
        if (k.endsWith("RainbowActivity")) return "Rainbow Lab";
        if (k.endsWith("SunActivity")) return "Sunshot";
        return "Open";
    }

    /** Opens what catches it: a Day tool (as a card still out there opens it), else the Sky Window finding it. */
    static void go(SkyHuntActivity a, SkyHunt.Card c, String tool) {
        Intent in = SkyHuntActivity.dayTool(a, c);
        if (in != null) a.startActivity(in);
        else if (!SkyHuntActivity.findName(c).isEmpty()) a.find(c);
    }

    static Button chip(SkyHuntActivity a, String s) {
        Button b = FamilyViews.button(a, s, false);
        b.setTextSize(14);
        b.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    /** "3 cloudy evenings: this week's goal is down to 12". */
    static TextView cloudyLine(SkyHuntActivity a, Family.Goal g) {
        return FamilyViews.text(a, String.format(Locale.US, "%d cloudy evening%s: this week's goal is down to %d", g.cloudy, g.cloudy == 1 ? "" : "s",
                g.goalNow()), 13, GOLD, false);
    }

    // ------------------------------------------------------------------------------------------------
    // the ta-da, once for each quest done

    static String key(SkyHunt h, SkyHunt.Mission m) {
        return h.hunter + ":" + (m.slot == Quests.WEEK ? "" : h.night + ":") + m.id;
    }

    static Set<String> seen(Context c) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new HashSet<String>(p.getStringSet(SEEN, new HashSet<String>()));
    }

    /** Kept, the last 60 or so (the oldest days' go). */
    static void keep(Context c, Set<String> seen) {
        if (seen.size() > 80) {
            java.util.List<String> l = new java.util.ArrayList<String>(seen);
            java.util.Collections.sort(l);
            seen = new HashSet<String>(l.subList(l.size() - 60, l.size()));
        }
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(SEEN, seen).apply();
    }
}
