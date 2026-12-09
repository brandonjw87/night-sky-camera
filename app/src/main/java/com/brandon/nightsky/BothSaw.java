package com.brandon.nightsky;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.BothSawOffer;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.SkyHunt;

import java.util.ArrayList;
import java.util.List;

/**
 * Family Hunt's "Both saw it" off the Sky tab (3.12). With two hunters or more, a catch made on a Day tab screen (or any
 * screen that catches through {@link Hunt#catchDay}) is offered the way the Sky tab's banner offers its catches: a card
 * floating near the bottom of the screen for 8 seconds, "For Sam: A sundog", "Both saw it? ✓ Dad", and a tap gives Dad
 * the same card in his own album at his own points, with the snapshot of the moment ({@link Hunters#bothSaw}; a foil
 * too, in the same sky). A tool that catches a few cards at once (the Sunshot: the Sun and its spots) offers them
 * together ({@link BothSawOffer}). With one hunter nothing shows.
 */
final class BothSaw extends LinearLayout {
    /** The card's tag over the screen (for the robots); its ✓s are "both:2", "both:2:given" once tapped, as on the Sky tab. */
    static final String TAG = "family:bothsaw";
    /** How long a ✓'s answer ("Dad +50 ✓") stays to be read (ms). */
    static final long READ_MS = 2500;

    final Activity a;
    /** The night screens' look (gold on black), else the Day tab's (dark words on a white card). */
    final boolean night;
    final TextView who, ask;
    final LinearLayout buttons;
    Family family;
    BothSawOffer offer;
    /** Each catch's snapshot (a copy, this card's to recycle), beside the offer's catches. */
    final List<Bitmap> snaps = new ArrayList<Bitmap>();
    /** Kept up until then at least (UTC ms): a ✓'s answer being read. */
    long keepUntil;
    /** Faded in already. */
    boolean shown;
    private final Runnable expire = new Runnable() {
        @Override
        public void run() {
            close();
        }
    };

    /**
     * After a catch through {@link Hunt#catchDay}, on the thread that made it and before its snapshot is recycled: with a
     * family, "Both saw it?" over screen {@code a}, in the Day tab's look.
     */
    static void afterCatch(Activity a, SkyHunt.Outcome o, Bitmap snap) {
        afterCatch(a, o, snap, false);
    }

    /** The same, in the night screens' look ({@code night}: the Moonshot's, the meteor shower's). */
    static void afterCatch(final Activity a, final SkyHunt.Outcome o, Bitmap snap, final boolean night) {
        if (a == null || o == null || o.card == null || a.isFinishing()) return;
        final Family f;
        final int catcher;
        final long at;
        try {
            f = Hunters.family(a);
            if (!BothSawOffer.wanted(f, o)) return;
            // whoever's hunting made it: the moment it was kept at, for the other's album too
            catcher = f.activeHunter().id;
            SkyHunt.Caught k = Hunt.load(a, catcher).caught.get(o.card.id);
            at = k != null ? k.lastMs : System.currentTimeMillis();
        } catch (RuntimeException e) {
            android.util.Log.w("NightSky", "both saw it", e);
            return;
        }
        Bitmap copy = null;
        try {
            if (snap != null && !snap.isRecycled()) copy = snap.copy(Bitmap.Config.ARGB_8888, false);
        } catch (RuntimeException | OutOfMemoryError e) {
            // offered without its snapshot
            copy = null;
        }
        final Bitmap kept = copy;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                View root = a.isFinishing() || a.isDestroyed() ? null : a.findViewById(android.R.id.content);
                // (3.11) the Sky Window (Meteor Watch's catches): inside its own root, so red mode reddens the card too
                if (root != null && a instanceof SkyWindowActivity && ((SkyWindowActivity) a).root != null) {
                    root = ((SkyWindowActivity) a).root;
                }
                if (!(root instanceof FrameLayout)) {
                    if (kept != null) kept.recycle();
                    return;
                }
                FrameLayout content = (FrameLayout) root;
                View v = content.findViewWithTag(TAG);
                BothSaw card;
                if (v instanceof BothSaw) {
                    card = (BothSaw) v;
                } else {
                    card = new BothSaw(a, night);
                    content.addView(card, card.place(content));
                }
                card.add(f, catcher, o, at, kept);
            }
        });
    }

    BothSaw(Activity a, boolean night) {
        super(a);
        this.a = a;
        this.night = night;
        setOrientation(VERTICAL);
        setTag(TAG);
        // a tap on the card itself doesn't reach the screen under it
        setClickable(true);
        setPadding(dp(14), dp(10), dp(14), dp(10));
        setElevation(dp(8));
        who = text("", 15, night ? SkyWindowActivity.WHITE : DayUi.INK, true);
        addView(who);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ask = text("Both saw it?", 14, night ? SkyWindowActivity.GREY : DayUi.SUB, false);
        row.addView(ask);
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        buttons = new LinearLayout(a);
        buttons.setOrientation(HORIZONTAL);
        sc.addView(buttons);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = dp(4);
        row.addView(sc, slp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        addView(row, rlp);
    }

    /** Near the bottom, clear of the navigation bar and of the catch's own toast under it. */
    FrameLayout.LayoutParams place(View content) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        WindowInsets in = content.getRootWindowInsets();
        int bar = in != null ? in.getInsets(WindowInsets.Type.systemBars()).bottom : dp(48);
        lp.setMargins(dp(12), 0, dp(12), bar + dp(96));
        return lp;
    }

    /** A catch on offer: a new offer (its ✓ for each other hunter), or onto the one showing when it's caught with it. */
    void add(Family f, int catcher, SkyHunt.Outcome o, long atMs, Bitmap snap) {
        family = f;
        int i = offer != null ? offer.join(catcher, o, atMs) : -1;
        if (i < 0) {
            recycleSnaps();
            offer = new BothSawOffer(catcher);
            i = offer.join(catcher, o, atMs);
            keepUntil = 0;
            chips(f, catcher);
        }
        if (i < 0) {
            // nothing to offer after all
            if (snap != null) snap.recycle();
            close();
            return;
        }
        if (i < snaps.size()) {
            Bitmap old = snaps.set(i, snap);
            if (old != null && old != snap) old.recycle();
        } else {
            snaps.add(snap);
        }
        Family.Hunter c = f.hunter(catcher);
        int colour = c != null ? c.colour : SkyWindowActivity.GOLD;
        SpannableString s = new SpannableString("● For " + (c != null ? c.label() : "") + ": " + offer.words());
        s.setSpan(new ForegroundColorSpan(colour), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        who.setText(s);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(night ? SkyWindowActivity.CARD : DayUi.CARD);
        g.setStroke(dp(2), colour);
        setBackground(g);
        if (!shown) {
            // in once: the catches after the first join it where it is
            shown = true;
            setAlpha(0f);
            setTranslationY(dp(16));
            animate().alpha(1f).translationY(0).setDuration(250).start();
        }
        schedule();
    }

    /** A ✓ for each hunter but the catcher. */
    void chips(Family f, int catcher) {
        buttons.removeAllViews();
        int others = 0;
        for (final Family.Hunter h : f.hunters) {
            if (h.id == catcher) continue;
            others++;
            final Button b = chip("✓ " + h.label(), h.colour);
            b.setTag("both:" + h.id);
            b.setContentDescription(h.label() + " saw it too: give " + h.label() + " this card");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    give(h, b);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(6);
            buttons.addView(b, lp);
        }
        ask.setText(others > 1 ? "Saw it too?" : "Both saw it?");
    }

    /** "✓ Dad": every card on offer for Dad too, at his own points, with each one's snapshot; the ✓ says what he got. */
    void give(Family.Hunter h, Button b) {
        BothSawOffer of = offer;
        long now = System.currentTimeMillis();
        SkyHunt.Deck d = Hunt.deck(a); // made already: the catch needed it
        if (of == null || d == null || !of.give(h.id, now)) return;
        SkyHunt from = Hunt.load(a, of.catcher);
        List<SkyHunt.Outcome> got = new ArrayList<SkyHunt.Outcome>();
        for (int i = 0; i < of.catches.size(); i++) {
            SkyHunt.Outcome g = Hunters.bothSaw(a, d, from, h.id, of.catches.get(i), of.times.get(i), i < snaps.size() ? snaps.get(i) : null);
            if (g != null) got.add(g);
        }
        b.setText(BothSawOffer.givenWords(h.label(), got));
        b.setEnabled(false);
        b.setTag("both:" + h.id + ":given");
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(h.colour);
        b.setBackground(g);
        b.setTextColor(Color.BLACK);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        SkyHunt.Outcome loud = BothSawOffer.loudest(got);
        HuntSounds.play(a, loud != null ? Chimes.forCatch(loud) : Chimes.CATCH);
        keepUntil = now + READ_MS;
        schedule();
    }

    /** Closes when the offer's over (or once everyone's been given it), with time to read a ✓'s answer. */
    void schedule() {
        removeCallbacks(expire);
        if (offer == null) return;
        boolean all = family != null && offer.given.size() >= family.hunters.size() - 1;
        long until = all ? keepUntil : Math.max(offer.closesAt(), keepUntil);
        postDelayed(expire, Math.max(0, until - System.currentTimeMillis()));
    }

    /** The offer over: the card fades away; a catch from now on makes a new one. */
    void close() {
        removeCallbacks(expire);
        setTag(null);
        offer = null;
        recycleSnaps();
        animate().alpha(0f).translationY(dp(16)).setDuration(200).withEndAction(new Runnable() {
            @Override
            public void run() {
                ViewParent p = getParent();
                if (p instanceof ViewGroup) ((ViewGroup) p).removeView(BothSaw.this);
            }
        }).start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(expire);
        recycleSnaps();
    }

    void recycleSnaps() {
        for (Bitmap b : snaps) if (b != null) b.recycle();
        snaps.clear();
    }

    // ------------------------------------------------------------------------------------------------

    /** A hunter's ✓: their colour's edge, on a tint of it by day (dark words), on black by night (their colour's words). */
    Button chip(String s, int colour) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(7), dp(12), dp(7));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(night ? 0xB0000000 : (colour & 0x00FFFFFF) | 0x38000000);
        g.setStroke(dp(night ? 1 : 2), colour);
        b.setBackground(g);
        b.setTextColor(night ? colour : DayUi.INK);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
