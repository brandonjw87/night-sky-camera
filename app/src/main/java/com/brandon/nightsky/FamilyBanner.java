package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.SkyHunt;

/**
 * Family Hunt on the Sky tab (3.10). With two hunters or more, the top's Hunt chip says whose turn it is, in their
 * colour ("Sam · 120"), and a tap on it asks who's hunting (two taps to switch); a catch's banner says whose catch it
 * is, and for 8 seconds "Both saw it? ✓ Dad": a tap gives Dad the same card in his own album, with the snapshot of the
 * moment. It's a row of the banner, made the first time it's wanted; with one hunter nothing here shows.
 */
final class FamilyBanner extends LinearLayout {
    /** The row's tag in the banner, and the picker's in the overlay (for the robots too). */
    static final String TAG = "family:banner", PICK = "family:pick";
    static final int GOLD = SkyWindowActivity.GOLD, WHITE = SkyWindowActivity.WHITE, GREY = SkyWindowActivity.GREY, CARD = SkyWindowActivity.CARD,
            LINE = SkyWindowActivity.LINE;

    final SkyWindowActivity a;
    final TextView who, ask;
    final LinearLayout buttons;
    /** The catch on offer: whose it was, what it did, when, and the window's snapshot of it (a copy, kept 8 s). */
    int catcher;
    SkyHunt.Outcome caught;
    long atMs;
    Bitmap snap;
    private final Runnable expire = new Runnable() {
        @Override
        public void run() {
            close();
        }
    };

    FamilyBanner(SkyWindowActivity a) {
        super(a);
        this.a = a;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setTag(TAG);
        who = text(a, "", 14, GOLD, true);
        addView(who);
        ask = text(a, "", 14, GREY, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = a.dp(8);
        addView(ask, alp);
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        buttons = new LinearLayout(a);
        buttons.setOrientation(HORIZONTAL);
        sc.addView(buttons);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = a.dp(6);
        addView(sc, slp);
    }

    // ------------------------------------------------------------------------------------------------
    // the top's chip

    /**
     * The Hunt chip for a family: whoever's hunting and their points ("Sam · 120") in their colour, lit while the middle
     * is on something to catch ({@code on}). False with one hunter (the chip stays as it was).
     */
    static boolean chip(SkyWindowActivity a, Button b, SkyHunt h, boolean on) {
        Family f = Hunters.family(a);
        if (!f.isFamily()) return false;
        Family.Hunter who = f.hunter(h.hunter);
        if (who == null) who = f.activeHunter();
        String name = who.label().length() > 10 ? who.label().substring(0, 9) + "…" : who.label();
        String t = h.points > 0 ? name + " · " + h.points : name;
        if (!t.contentEquals(b.getText())) b.setText(t);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(on ? (who.colour & 0x00FFFFFF) | 0x50000000 : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), who.colour);
        b.setBackground(g);
        b.setTextColor(who.colour);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setContentDescription(who.label() + "'s Sky Hunt, " + h.points + " points: tap to switch hunter or open the album");
        return true;
    }

    /**
     * The Hunt chip tapped, with a family: who's hunting? (each hunter, and the album). False with one hunter: the
     * chip opens the album, as always.
     */
    static boolean pick(final SkyWindowActivity a) {
        final Family f = Hunters.family(a);
        if (!f.isFamily()) return false;
        View old = a.overlay.findViewWithTag(PICK);
        if (old != null) {
            a.overlay.removeView(old);
            return true;
        }
        final FrameLayout shade = new FrameLayout(a);
        shade.setTag(PICK);
        shade.setClickable(true);
        shade.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.overlay.removeView(shade);
            }
        });
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(VERTICAL);
        box.setClickable(true);
        box.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setStroke(a.dp(1), LINE);
        bg.setCornerRadius(a.dp(14));
        box.setBackground(bg);
        box.addView(text(a, "Who's hunting?", 16, GOLD, true));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(HORIZONTAL);
        for (final Family.Hunter h : f.hunters) {
            final boolean on = h.id == f.active;
            Button b = chip(a, (on ? "● " : "") + h.label(), h.colour, on);
            b.setTag("pick:" + h.id);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.overlay.removeView(shade);
                    if (on) return;
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    Hunters.switchTo(a, h.id);
                    switched(a);
                    toast(a, h.label() + "'s turn: every catch is " + h.label() + "'s now");
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.dp(8);
            row.addView(b, lp);
        }
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        sc.addView(row);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = a.dp(8);
        box.addView(sc, rlp);
        Button album = chip(a, "Open the album ›", GOLD, false);
        album.setTag("pick:album");
        album.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.overlay.removeView(shade);
                a.openHunt();
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = a.dp(10);
        box.addView(album, alp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        lp.topMargin = a.topMargin(6, 64);
        lp.rightMargin = a.dp(12);
        lp.leftMargin = a.dp(12);
        shade.addView(box, lp);
        a.overlay.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    /** Another hunter's turn on the Sky tab: their album in memory, nothing held for the last one, no "Both saw it" left over. */
    static void switched(SkyWindowActivity a) {
        a.hunt = Hunt.load(a);
        a.hold.reset();
        a.aiming = null;
        a.catching = false;
        a.updateHuntChip();
        View row = a.banner != null ? a.banner.findViewWithTag(TAG) : null;
        if (row instanceof FamilyBanner) ((FamilyBanner) row).close();
        a.window.invalidate();
    }

    // ------------------------------------------------------------------------------------------------
    // the banner

    /**
     * A catch made on the Sky tab (kept already, its banner showing): with a family, the goal checked (met: its news on
     * the banner, and a fanfare after the catch's own sound), and the banner's row: whose catch, "Both saw it?" for 8 s.
     * How long the banner should stay up for it (ms), or 0 with one hunter.
     */
    static long caught(final SkyWindowActivity a, SkyHunt.Outcome o, Bitmap snap) {
        if (a.banner == null) return 0;
        View v = a.banner.findViewWithTag(TAG);
        FamilyBanner row = v instanceof FamilyBanner ? (FamilyBanner) v : null;
        SkyHunt h = a.hunt;
        Family f = Hunters.family(a);
        if (h == null || o == null || !f.isFamily()) {
            if (row != null) row.close();
            if (row != null) row.setVisibility(GONE);
            return 0;
        }
        Family.Met m = Hunters.afterCatch(a, h, o);
        if (m != null) {
            a.showBanner(o, snap);
            a.banner.postDelayed(new Runnable() {
                @Override
                public void run() {
                    HuntSounds.play(a, Chimes.RANK);
                }
            }, 900);
        }
        if (row == null) {
            row = new FamilyBanner(a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = a.dp(8);
            a.banner.addView(row, lp);
        }
        SkyHunt.Caught k = h.caught.get(o.card.id);
        row.offer(f, h.hunter, o, k != null ? k.lastMs : Hunters.now(), snap); // (3.11 robot seam) the phone's clock
        return Math.max(Family.BOTH_MS + 1500, SkyWindowActivity.BANNER_MS + 1200L * Math.max(0, o.lines().size() - 2));
    }

    /** The catch on offer: "For Sam", then "Both saw it?" with a ✓ for each other hunter, for 8 s. */
    void offer(Family f, int catcher, SkyHunt.Outcome o, long atMs, Bitmap snap) {
        close();
        this.catcher = catcher;
        this.caught = o;
        this.atMs = atMs;
        try {
            this.snap = snap != null && !snap.isRecycled() ? snap.copy(Bitmap.Config.ARGB_8888, false) : null;
        } catch (RuntimeException | OutOfMemoryError e) {
            this.snap = null;
        }
        Family.Hunter c = f.hunter(catcher);
        who.setText(c != null ? "For " + c.label() : "");
        who.setTextColor(c != null ? c.colour : GOLD);
        buttons.removeAllViews();
        int others = 0;
        for (final Family.Hunter h : f.hunters) {
            if (h.id == catcher) continue;
            others++;
            final Button b = chip(a, "✓ " + h.label(), h.colour, false);
            b.setTag("both:" + h.id);
            b.setContentDescription(h.label() + " saw it too: give " + h.label() + " this card");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    give(h, b);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = a.dp(6);
            buttons.addView(b, lp);
        }
        ask.setText(others > 1 ? "· Saw it too?" : "· Both saw it?");
        ask.setVisibility(VISIBLE);
        buttons.setVisibility(VISIBLE);
        setVisibility(VISIBLE);
        postDelayed(expire, Family.BOTH_MS);
    }

    /** "✓ Dad": the card for Dad too, his own points; the chip says what he got. */
    void give(Family.Hunter h, Button b) {
        SkyHunt from = a.hunt;
        if (caught == null || from == null || from.hunter != catcher) {
            close();
            return;
        }
        SkyHunt.Outcome got = Hunters.bothSaw(a, a.deck, from, h.id, caught, atMs, snap);
        if (got == null) return;
        b.setText(got.points > 0 ? h.label() + " +" + got.points + " ✓" : h.label() + " had it ✓");
        b.setEnabled(false);
        b.setTag("both:" + h.id + ":given");
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(h.colour);
        b.setBackground(g);
        b.setTextColor(Color.BLACK);
        b.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        HuntSounds.play(a, got.points > 0 ? Chimes.forCatch(got) : Chimes.CATCH);
    }

    /** The offer over: the ✓s not tapped gone, "For Sam" and what was given left while the banner shows. */
    void close() {
        removeCallbacks(expire);
        boolean given = false;
        for (int i = buttons.getChildCount() - 1; i >= 0; i--) {
            View c = buttons.getChildAt(i);
            if (c.isEnabled()) buttons.removeViewAt(i);
            else given = true;
        }
        ask.setVisibility(GONE);
        if (!given) buttons.setVisibility(GONE);
        caught = null;
        if (snap != null) snap.recycle();
        snap = null;
    }

    // ------------------------------------------------------------------------------------------------

    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(3 * c.getResources().getDisplayMetrics().density, 0, c.getResources().getDisplayMetrics().density, 0xFF000000);
        return t;
    }

    /** A hunter's chip: filled in their colour while it's them, else their colour's edge and name. */
    static Button chip(SkyWindowActivity a, String s, int colour, boolean on) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(12), a.dp(7), a.dp(12), a.dp(7));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(on ? colour : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), colour);
        b.setBackground(g);
        b.setTextColor(on ? Color.BLACK : colour);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return b;
    }

    static void toast(Context c, String s) {
        android.widget.Toast.makeText(c, s, android.widget.Toast.LENGTH_LONG).show();
    }
}
