package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.TradingCards;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 3.12 trading cards: Show my cards. A hunter's cards one at a time, as big as the screen allows: the rarest first
 * (Legendary to Common), then the newest. Swipe or ‹ › for the next, tap to turn one over, Share this card; a foil's
 * sheen moves as the phone tilts. With a family, each hunter's chip shows their cards.
 */
public final class CardsActivity extends Activity {
    /** Whose cards (a hunter's number; whoever's hunting if none), and which to open on (a card's id). */
    static final String EXTRA_HUNTER = "hunter", EXTRA_ID = "id";
    static final int BG = 0xFF000000;

    FrameLayout root;
    LinearLayout chips;
    TextView title, count, empty;
    Button prev, next, share;
    CardViews.Flip flip;
    final Handler main = new Handler(Looper.getMainLooper());
    SkyHunt.Deck deck;
    SkyHunt album;
    Family family;
    final List<SkyHunt.Card> order = new ArrayList<SkyHunt.Card>();
    int hunter, at;
    boolean south;
    /** For the robots: the cards are out. */
    volatile boolean ready;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setBackgroundColor(BG);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return in;
            }
        });
        setContentView(root);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(16), dp(10), dp(16), dp(12));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        title = CardViews.text(this, "My cards", 20, CardViews.GOLD, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        count = CardViews.text(this, "", 15, CardViews.GREY, false);
        top.addView(count);
        col.addView(top, CardViews.lp(this, 0));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(chips);
        col.addView(hs, CardViews.lp(this, 6));
        // the card, as big as fits: 5 wide to 7 high
        int sw = getResources().getDisplayMetrics().widthPixels - dp(32), sh = getResources().getDisplayMetrics().heightPixels - dp(330);
        int w = Math.max(dp(160), Math.min(sw, sh * 5 / 7));
        flip = new CardViews.Flip(this, false);
        final GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                flip.holder.performClick();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (Math.abs(vx) < Math.abs(vy) * 1.2f || Math.abs(vx) < dp(300)) return false;
                go(vx < 0 ? at + 1 : at - 1);
                return true;
            }
        });
        flip.holder.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                return g.onTouchEvent(e);
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(w, w * 7 / 5);
        clp.topMargin = dp(8);
        col.addView(flip.holder, clp);
        empty = CardViews.text(this, "No cards yet. Catch something in the Sky Window, or with one of the Day tools, and it becomes a card "
                + "here to show a friend.", 16, CardViews.WHITE, false);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        col.addView(empty, CardViews.lp(this, 24));
        TextView hint = CardViews.text(this, "Tap the card to turn it over · swipe for the next", 12, CardViews.GREY, false);
        hint.setGravity(Gravity.CENTER);
        col.addView(hint, CardViews.lp(this, 6));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        prev = CardViews.button(this, "‹", false);
        next = CardViews.button(this, "›", false);
        prev.setContentDescription("The card before");
        next.setContentDescription("The next card");
        prev.setTextSize(22);
        next.setTextSize(22);
        share = CardViews.button(this, "Share this card", true);
        share.setTag(CardViews.SHARE);
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go(at - 1);
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go(at + 1);
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CardViews.share(CardsActivity.this, root, flip);
            }
        });
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(prev, side);
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mid.leftMargin = dp(8);
        mid.rightMargin = dp(8);
        row.addView(share, mid);
        row.addView(next, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(row, CardViews.lp(this, 10));
        col.addView(CardViews.hideSwitch(this), CardViews.lp(this, 10));
        showButtons(false);
        hunter = getIntent().getIntExtra(EXTRA_HUNTER, 0);
        load(hunter, getIntent().getStringExtra(EXTRA_ID));
    }

    /** Hunter {@code who}'s cards (0: whoever's hunting), opened on card {@code id} (null: the rarest), off the main thread. */
    void load(final int who, final String id) {
        ready = false;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Deck d = Hunt.deck(app);
                final Family f = Hunters.family(app);
                final int h = who > 0 && f.hunter(who) != null ? who : f.activeHunter().id;
                final SkyHunt a = Hunt.load(app, h);
                final List<SkyHunt.Card> o = d == null ? new ArrayList<SkyHunt.Card>() : TradingCards.order(a, d);
                Locator.Place p = Locator.best(app, new Prefs(app));
                final boolean sth = p != null && p.latDeg < 0;
                // what the first card says, worked out here (a star's facts read the catalogue)
                int first = 0;
                for (int i = 0; id != null && i < o.size(); i++) if (o.get(i).id.equals(id)) first = i;
                final int start = first;
                final TradingCards.Face face = o.isEmpty() ? null : CardViews.face(app, d, o.get(start), a.caught.get(o.get(start).id), h, false);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        deck = d;
                        family = f;
                        hunter = h;
                        album = a;
                        south = sth;
                        order.clear();
                        order.addAll(o);
                        flip.south = sth; // (the Moon's phases as the southern skies show them)
                        chips();
                        at = start;
                        show(face);
                        ready = true;
                    }
                });
            }
        }, "show-cards").start();
    }

    /** The family's chips: whose cards these are. */
    void chips() {
        chips.removeAllViews();
        if (family == null || !family.isFamily()) {
            ((View) chips.getParent()).setVisibility(View.GONE);
            Family.Hunter h = family == null ? null : family.hunter(hunter);
            title.setText(h != null && !h.name.isEmpty() ? h.label() + "'s cards" : "My cards");
            return;
        }
        ((View) chips.getParent()).setVisibility(View.VISIBLE);
        for (final Family.Hunter h : family.hunters) {
            Button c = CardViews.chip(this, h.label(), h.colour | 0xFF000000, h.id == hunter);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (h.id != hunter) load(h.id, null);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chips.addView(c, lp);
        }
        Family.Hunter h = family.hunter(hunter);
        title.setText((h != null ? h.label() : "My") + "'s cards");
        if (h != null) title.setTextColor(h.colour | 0xFF000000);
    }

    /** Card {@code i} (kept to the cards there are). */
    void go(int i) {
        if (order.isEmpty() || flip.busy) return;
        int to = Math.max(0, Math.min(order.size() - 1, i));
        if (to == at) return;
        int from = at;
        at = to;
        SkyHunt.Card c = order.get(at);
        show(CardViews.face(this, deck, c, album.caught.get(c.id), hunter, false));
        flip.holder.setAlpha(0.3f);
        flip.holder.setTranslationX((to > from ? 1 : -1) * dp(24));
        flip.holder.animate().alpha(1f).translationX(0).setDuration(160).start();
    }

    /** The card at {@link #at}, face up, {@code f} what it says. */
    void show(TradingCards.Face f) {
        if (order.isEmpty() || f == null) {
            flip.holder.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
            count.setText("");
            showButtons(false);
            return;
        }
        SkyHunt.Card c = order.get(at);
        flip.holder.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        flip.show(c, album.caught.get(c.id), f);
        int foils = Foils.count(album);
        count.setText(String.format(Locale.US, "%d of %d%s", at + 1, order.size(), foils > 0 ? " · " + foils + (foils == 1 ? " foil" : " foils") : ""));
        showButtons(true);
        prev.setEnabled(at > 0);
        next.setEnabled(at < order.size() - 1);
        prev.setAlpha(at > 0 ? 1f : 0.35f);
        next.setAlpha(at < order.size() - 1 ? 1f : 0.35f);
    }

    void showButtons(boolean on) {
        int v = on ? View.VISIBLE : View.INVISIBLE;
        prev.setVisibility(v);
        next.setVisibility(v);
        share.setVisibility(v);
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
