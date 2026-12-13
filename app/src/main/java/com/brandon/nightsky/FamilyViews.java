package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.SkyHunt;

import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Family Hunt on the Hunt tab (3.10), above the album of whoever's hunting: the hunters as chips (tap one to hunt as
 * them, hold one to change its name or colour, + for another hunter), and This week: each hunter's points as a bar in
 * their colour with the week's star, the family goal's bar and the days left, last week's star, the family's patches and
 * the Sky Team badge. With one hunter, the first time: "Add a second hunter?" ("Not now" keeps one hunter and changes
 * nothing; a small link stays for later).
 */
final class FamilyViews {
    static final int GOLD = SkyHuntActivity.GOLD, WHITE = SkyHuntActivity.WHITE, GREY = SkyHuntActivity.GREY, DIM = SkyHuntActivity.DIM,
            CARD = SkyHuntActivity.CARD, LINE = SkyHuntActivity.LINE, GREEN = SkyHuntActivity.GREEN;
    /** The views' tags, for the robots: the question, the link, the chips ("hunter:2"), This week, the goal's words. */
    static final String ASK = "family:ask", LINK = "family:link", WEEK = "family:week", GOAL = "family:goal", STAR = "family:star";

    private FamilyViews() {}

    /** The family's part of the page, into {@code col} (the page's column) just under its top. */
    static void add(SkyHuntActivity a, LinearLayout col) {
        Family f = Hunters.family(a);
        if (!f.isFamily()) {
            col.addView(f.asked ? link(a) : ask(a), gap(a, f.asked ? 4 : 12));
            return;
        }
        col.addView(chips(a, f), gap(a, 10));
        col.addView(week(a, f), gap(a, 10));
    }

    // ------------------------------------------------------------------------------------------------
    // one hunter: the question

    /** "Add a second hunter?", the first time. */
    static View ask(final SkyHuntActivity a) {
        LinearLayout c = card(a);
        c.setTag(ASK);
        c.addView(text(a, "Add a second hunter?", 18, GOLD, true));
        c.addView(text(a, "Two of you on one phone? Each hunter gets their own album, cards and badges, and every week you score "
                + "points and work on a family goal together.", 14, WHITE, false), gap(a, 4));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button yes = button(a, "Add a hunter", true), no = button(a, "Not now", false);
        yes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                begin(a);
            }
        });
        no.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Hunters.skip(a);
                a.fill();
            }
        });
        row.addView(yes, weight(a));
        row.addView(no, weight(a));
        c.addView(row, gap(a, 10));
        return c;
    }

    /** After "Not now": a small way to add one later. */
    static View link(final SkyHuntActivity a) {
        TextView t = text(a, "Hunting with someone? Add a hunter ›", 13, DIM, false);
        t.setTag(LINK);
        t.setPadding(0, a.dp(4), 0, a.dp(4));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                begin(a);
            }
        });
        return t;
    }

    /** The family begun: whose the album so far is, and the new hunter's name. */
    static void begin(final SkyHuntActivity a) {
        LinearLayout box = panel(a, "Two hunters", GOLD);
        box.addView(text(a, "Whose are the cards so far?", 14, WHITE, false), gap(a, 10));
        final EditText first = field(a, "Your name");
        String was = Hunters.family(a).hunter(1).name;
        first.setText(was);
        first.setSelection(was.length());
        box.addView(first, gap(a, 4));
        box.addView(text(a, "And the new hunter?", 14, WHITE, false), gap(a, 12));
        final EditText second = field(a, "Their name");
        box.addView(second, gap(a, 4));
        box.addView(text(a, "The cards so far stay theirs; the new hunter starts a fresh album.", 12, DIM, false), gap(a, 8));
        final Runnable go = new Runnable() {
            @Override
            public void run() {
                Family.Hunter h = Hunters.begin(a, first.getText().toString(), second.getText().toString());
                done(a, first);
                if (h == null) return;
                Hunters.switchTo(a, h.id);
                toast(a, h.label() + "'s album is ready: " + h.label() + "'s hunting now. Tap a name to switch.");
                a.load();
            }
        };
        buttons(a, box, "Add", go, second);
        show(a, first);
    }

    // ------------------------------------------------------------------------------------------------
    // the hunters' chips

    /** The hunters as chips: whoever's hunting filled in their colour; a tap switches, a hold changes one; + adds one. */
    static View chips(final SkyHuntActivity a, final Family f) {
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(a, "Hunting:", 14, GREY, false));
        for (final Family.Hunter h : f.hunters) {
            final boolean on = h.id == f.active;
            Button b = chip(a, (on ? "● " : "") + h.label(), h.colour, on);
            b.setTag("hunter:" + h.id);
            b.setContentDescription(h.label() + (on ? ", hunting now" : ": tap to hunt as " + h.label()) + ". Hold to change.");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (on) {
                        toast(a, "It's " + h.label() + "'s turn: every catch is " + h.label() + "'s. Hold a name to change it.");
                        return;
                    }
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    Hunters.switchTo(a, h.id);
                    toast(a, h.label() + "'s turn: every catch is " + h.label() + "'s now");
                    a.load();
                }
            });
            b.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    edit(a, h);
                    return true;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = a.dp(8);
            row.addView(b, lp);
        }
        if (f.hunters.size() < Family.MAX) {
            Button plus = chip(a, "+", GOLD, false);
            plus.setTag("hunter:add");
            plus.setContentDescription("Add a hunter");
            plus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addOne(a);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = a.dp(8);
            row.addView(plus, lp);
        }
        sc.addView(row);
        return sc;
    }

    /** Another hunter: a name and a colour. */
    static void addOne(final SkyHuntActivity a) {
        Family f = Hunters.family(a);
        if (f.hunters.size() >= Family.MAX) {
            toast(a, "Four hunters is the most for one phone");
            return;
        }
        LinearLayout box = panel(a, "Add a hunter", GOLD);
        box.addView(text(a, "Their name", 14, WHITE, false), gap(a, 10));
        final EditText name = field(a, "Name");
        box.addView(name, gap(a, 4));
        final int[] colour = {freeColour(f)};
        box.addView(text(a, "Their colour", 14, WHITE, false), gap(a, 12));
        box.addView(swatches(a, colour), gap(a, 6));
        Runnable go = new Runnable() {
            @Override
            public void run() {
                Family.Hunter h = Hunters.add(a, name.getText().toString());
                done(a, name);
                if (h == null) return;
                Hunters.change(a, h.id, h.name, colour[0]);
                Hunters.switchTo(a, h.id);
                toast(a, h.label() + "'s album is ready: " + h.label() + "'s hunting now");
                a.load();
            }
        };
        buttons(a, box, "Add", go, name);
        show(a, name);
    }

    /** A hunter changed: their name and colour; or removed, with their album (never hunter 1's, the first). */
    static void edit(final SkyHuntActivity a, final Family.Hunter h) {
        final LinearLayout box = panel(a, h.label(), h.colour);
        box.addView(text(a, "Name", 14, WHITE, false), gap(a, 10));
        final EditText name = field(a, "Name");
        name.setText(h.name);
        name.setSelection(h.name.length());
        box.addView(name, gap(a, 4));
        final int[] colour = {h.colour};
        box.addView(text(a, "Colour", 14, WHITE, false), gap(a, 12));
        box.addView(swatches(a, colour), gap(a, 6));
        buttons(a, box, "Save", new Runnable() {
            @Override
            public void run() {
                Hunters.change(a, h.id, name.getText().toString(), colour[0]);
                done(a, name);
                a.fill();
            }
        }, name);
        if (h.id > 1) {
            Button rm = button(a, "Remove " + h.label() + "…", false);
            rm.setTextColor(0xFFEF9A9A);
            rm.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideKeyboard(a, name);
                    sure(a, h);
                }
            });
            box.addView(rm, gap(a, 14));
        }
    }

    /** Removing a hunter takes their album with them: asked once more. */
    static void sure(final SkyHuntActivity a, final Family.Hunter h) {
        LinearLayout box = panel(a, "Remove " + h.label() + "?", h.colour);
        box.addView(text(a, h.label() + "'s cards, points, badges and snapshots will be deleted from this phone. This can't be undone.", 14, WHITE,
                false), gap(a, 8));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button keep = button(a, "Keep " + h.label(), true), rm = button(a, "Remove", false);
        rm.setTextColor(0xFFEF9A9A);
        keep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.closeDetail();
            }
        });
        rm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Hunters.remove(a, h.id);
                a.closeDetail();
                toast(a, h.label() + " removed");
                a.load();
            }
        });
        row.addView(keep, weight(a));
        row.addView(rm, weight(a));
        box.addView(row, gap(a, 12));
    }

    // ------------------------------------------------------------------------------------------------
    // This week

    /** This week: each hunter's points, the star, the family goal and the days left; last week; the patches and the Sky Team. */
    static View week(SkyHuntActivity a, Family f) {
        long now = Hunters.now(); // (3.11 robot seam) the phone's clock
        String night = SkyHunt.nightOf(now, TimeZone.getDefault()), wk = Family.weekOf(night), last = Family.weekBefore(wk);
        List<SkyHunt> albums = Hunters.albums(a, f, a.hunt);
        Family.Goal g = Hunters.goal(a, wk, albums);
        LinearLayout c = card(a);
        c.setTag(WEEK);
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(a, "This week", 18, GOLD, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int left = Family.nightsLeft(night);
        top.addView(text(a, left <= 1 ? "Last day!" : left + " days left", 13, left <= 1 ? GOLD : GREY, left <= 1));
        c.addView(top);
        // each hunter's points, the bars side by side in their colours
        int best = 0;
        for (SkyHunt h : albums) best = Math.max(best, Family.score(h, wk));
        int star = Family.star(albums, wk);
        for (SkyHunt h : albums) {
            Family.Hunter who = f.hunter(h.hunter);
            if (who == null) continue;
            int s = Family.score(h, wk);
            LinearLayout r = new LinearLayout(a);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(text(a, who.label() + (who.id == star ? "  ★" : ""), 14, who.colour, true), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(text(a, String.format(Locale.US, "%,d", s), 14, WHITE, who.id == star));
            c.addView(r, gap(a, 8));
            c.addView(bar(a, best > 0 ? s / (double) best : 0, who.colour), gap(a, 3));
        }
        TextView sw = text(a, f.starWords(albums, wk, false), 13, Family.deadHeat(albums, wk) ? GOLD : GREY, false);
        sw.setTag(STAR);
        c.addView(sw, gap(a, 6));
        // the family goal
        View rule = new View(a);
        rule.setBackgroundColor(LINE);
        c.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.dp(1))));
        ((LinearLayout.LayoutParams) rule.getLayoutParams()).topMargin = a.dp(10);
        TextView gt = text(a, g.met ? String.format(Locale.US, "Family goal met! %d catches together ✓", g.got)
                : String.format(Locale.US, "Family goal: %d of %d catches together", Math.min(g.got, g.goalNow()), g.goalNow()), 15, g.met ? GREEN : WHITE, true);
        gt.setTag(GOAL);
        c.addView(gt, gap(a, 8));
        c.addView(bar(a, g.goalNow() > 0 ? g.got / (double) g.goalNow() : 0, g.met ? GREEN : GOLD), gap(a, 4));
        if (g.cloudy > 0 && !g.met) c.addView(QuestViews.cloudyLine(a, g), gap(a, 4)); // 3.12 Sky Quests: why it's less
        c.addView(text(a, g.met ? "100 points each, and this week's patch. Keep hunting: every point still counts for the star."
                : "Every catch that earns points counts, whoever makes it (one you both saw counts once). Meet it by Sunday night: "
                + "100 points each, and this week's patch.", 12, DIM, false), gap(a, 4));
        String lw = f.starWords(albums, last, true);
        if (!lw.isEmpty()) c.addView(text(a, lw, 13, GREY, false), gap(a, 8));
        // the Sky Team badge, and the family's patches
        LinearLayout pr = new LinearLayout(a);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        pr.setGravity(Gravity.CENTER_VERTICAL);
        int met = f.weeksMet(), side = a.dp(40);
        SkyHunt.Badge team = SkyHunt.badge(Family.TEAM);
        boolean teamGot = met >= Family.TEAM_WEEKS;
        if (team != null) {
            ImageView tv = new ImageView(a);
            tv.setImageBitmap(HuntArt.badge(team, teamGot, side));
            pr.addView(tv, new LinearLayout.LayoutParams(side, side));
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = a.dp(10);
        pr.addView(text(a, teamGot ? "Sky Team ✓ · " + met + " weeks met" : String.format(Locale.US, "Sky Team: %d of %d weeks met", met,
                Family.TEAM_WEEKS), 13, teamGot ? GREEN : GREY, teamGot), tlp);
        c.addView(pr, gap(a, 10));
        List<Family.Goal> ps = f.patches();
        if (!ps.isEmpty()) {
            HorizontalScrollView sc = new HorizontalScrollView(a);
            sc.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int ps2 = a.dp(48);
            for (final Family.Goal p : ps) {
                final SkyHunt.Badge pb = Family.patch(p);
                LinearLayout cell = new LinearLayout(a);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                ImageView iv = new ImageView(a);
                iv.setImageBitmap(HuntArt.badge(pb, true, ps2));
                cell.addView(iv, new LinearLayout.LayoutParams(ps2, ps2));
                TextView d = text(a, Family.shortDate(p.week), 11, GREY, false);
                d.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.addView(d);
                final Context ctx = a;
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toast(ctx, "The family's patch, " + pb.name + ": " + pb.what);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = a.dp(8);
                row.addView(cell, lp);
            }
            sc.addView(row);
            c.addView(sc, gap(a, 8));
        }
        return c;
    }

    // ------------------------------------------------------------------------------------------------
    // panels over the page (as a caught card's story is shown: Back or a tap outside closes one)

    static LinearLayout panel(final SkyHuntActivity a, String title, int colour) {
        a.closeDetail();
        FrameLayout over = new FrameLayout(a);
        over.setBackgroundColor(0xD0000000);
        over.setClickable(true);
        over.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideKeyboard(a, v);
                a.closeDetail();
            }
        });
        LinearLayout box = card(a);
        box.setClickable(true);
        box.addView(text(a, title, 20, colour, true));
        int w = Math.min(a.getResources().getDisplayMetrics().widthPixels - a.dp(40), a.dp(380));
        // high on the screen, clear of the keyboard
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = a.dp(72);
        over.addView(box, lp);
        a.detail = over;
        a.root.addView(over, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        a.backCloses(true); // (3.11 robot fix)
        return box;
    }

    /** The panel's buttons: {@code yes} ({@code go}, also on the keyboard's Done in {@code last}) and Cancel. */
    static void buttons(final SkyHuntActivity a, LinearLayout box, String yes, final Runnable go, final EditText last) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button ok = button(a, yes, true), cancel = button(a, "Cancel", false);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go.run();
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                done(a, last);
            }
        });
        last.setImeOptions(EditorInfo.IME_ACTION_DONE);
        last.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                go.run();
                return true;
            }
        });
        row.addView(ok, weight(a));
        row.addView(cancel, weight(a));
        box.addView(row, gap(a, 14));
    }

    /** The panel closed, the keyboard with it. */
    static void done(SkyHuntActivity a, View field) {
        hideKeyboard(a, field);
        a.closeDetail();
    }

    /** A name to type: white on the dark, a gold edge. */
    static EditText field(SkyHuntActivity a, String hint) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setTextColor(WHITE);
        e.setHintTextColor(DIM);
        e.setTextSize(17);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(Family.NAME_MAX)});
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF0B1016);
        g.setStroke(a.dp(1), GOLD);
        g.setCornerRadius(a.dp(10));
        e.setBackground(g);
        e.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
        GradientDrawable cur = new GradientDrawable();
        cur.setColor(GOLD);
        cur.setSize(a.dp(2), a.dp(20));
        e.setTextCursorDrawable(cur);
        return e;
    }

    static void show(SkyHuntActivity a, EditText e) {
        e.requestFocus();
        InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
    }

    static void hideKeyboard(SkyHuntActivity a, View v) {
        InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null && v != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** The colours to pick from, as round swatches; {@code pick[0]} the one picked. */
    static View swatches(final SkyHuntActivity a, final int[] pick) {
        final LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final int side = a.dp(36);
        for (final int col : Family.COLOURS) {
            final View s = new View(a);
            s.setTag(col);
            s.setContentDescription("Colour " + String.format(Locale.US, "#%06X", col & 0xFFFFFF));
            s.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick[0] = col;
                    for (int i = 0; i < row.getChildCount(); i++) ring(a, row.getChildAt(i), (Integer) row.getChildAt(i).getTag(), pick[0]);
                }
            });
            ring(a, s, col, pick[0]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(side, side);
            lp.rightMargin = a.dp(8);
            row.addView(s, lp);
        }
        return row;
    }

    private static void ring(SkyHuntActivity a, View s, int col, int picked) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(col);
        if ((col | 0xFF000000) == (picked | 0xFF000000)) g.setStroke(a.dp(3), WHITE);
        s.setBackground(g);
    }

    /** The first colour no hunter has. */
    static int freeColour(Family f) {
        for (int c : Family.COLOURS) {
            boolean used = false;
            for (Family.Hunter h : f.hunters) used |= (h.colour | 0xFF000000) == (c | 0xFF000000);
            if (!used) return c;
        }
        return Family.COLOURS[0];
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers, in the Hunt tab's look

    static LinearLayout.LayoutParams gap(SkyHuntActivity a, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(topDp);
        return lp;
    }

    static LinearLayout.LayoutParams weight(SkyHuntActivity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = a.dp(3);
        lp.rightMargin = a.dp(3);
        return lp;
    }

    static TextView text(Context a, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout card(SkyHuntActivity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(a.dp(1), LINE);
        g.setCornerRadius(a.dp(14));
        l.setBackground(g);
        return l;
    }

    static Button button(SkyHuntActivity a, String s, boolean primary) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.BLACK : GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        if (primary) {
            g.setColor(GOLD);
        } else {
            g.setColor(0xFF101418);
            g.setStroke(a.dp(1), LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10));
        return b;
    }

    /** A hunter's chip: filled in their colour while they're hunting, else their colour's edge and name. */
    static Button chip(SkyHuntActivity a, String s, int colour, boolean on) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(18));
        g.setColor(on ? colour : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), colour);
        b.setBackground(g);
        b.setTextColor(on ? Color.BLACK : colour);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return b;
    }

    /** A bar {@code f} full (0 to 1) in a colour. */
    static View bar(SkyHuntActivity a, double f, int colour) {
        FrameLayout b = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF263238);
        bg.setCornerRadius(a.dp(5));
        b.setBackground(bg);
        View fill = new View(a);
        GradientDrawable fg = new GradientDrawable();
        fg.setColor(colour);
        fg.setCornerRadius(a.dp(5));
        fill.setBackground(fg);
        final View ff = fill;
        final double frac = f <= 0 ? 0 : Math.max(0.03, Math.min(1, f));
        b.addView(fill, new FrameLayout.LayoutParams(0, a.dp(10)));
        b.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                int w = (int) Math.round((r - l) * frac);
                if (ff.getLayoutParams().width != w) {
                    ff.getLayoutParams().width = w;
                    ff.requestLayout();
                }
            }
        });
        b.setMinimumHeight(a.dp(10));
        return b;
    }

    static void toast(Context c, String s) {
        android.widget.Toast.makeText(c, s, android.widget.Toast.LENGTH_LONG).show();
    }
}
