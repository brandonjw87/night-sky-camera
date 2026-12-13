package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarFacts;
import com.brandon.nightsky.processing.TradingCards;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 3.12 trading cards on the screen: a card that turns over when it's tapped (a foil's sheen still moving as the phone
 * tilts, as 3.11's), the Hunt tab's Trading cards (Show my cards, The Family Album), and Share this card: asked the first
 * time, saved in Pictures/NightSky with nothing about where or when in the file, then handed to Android's own share sheet.
 * Nothing goes anywhere else.
 */
final class CardViews {
    static final int GOLD = SkyHuntActivity.GOLD, WHITE = SkyHuntActivity.WHITE, GREY = SkyHuntActivity.GREY;
    /** For the robots: the Hunt tab's section, its buttons, a card, Share, the first time's question. */
    static final String SECTION = "cards:section", SHOW = "cards:show", ALBUM = "cards:album", CARD = "cards:card", SHARE = "cards:share",
            ASK = "cards:ask";
    /** Kept with the Sky Hunt's own: asked once (and said yes), and names hidden on shared cards. */
    static final String ASKED = "cards:asked", HIDE = "cards:hideNames";
    static final String QUESTION = "This picture shows only the sky, the card and your first name. Share it?";
    static final String HIDE_WORDS = "Hide names on shared cards";

    private CardViews() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(Hunt.PREFS, Context.MODE_PRIVATE);
    }

    static boolean hideNames(Context c) {
        return prefs(c).getBoolean(HIDE, false);
    }

    // ------------------------------------------------------------------------------------------------
    // a card, front and back

    /** What hunter {@code hunter}'s card {@code c} says ({@code hide}: no name on it). Off the main thread the first time (the stars). */
    static TradingCards.Face face(Context ctx, SkyHunt.Deck d, SkyHunt.Card c, SkyHunt.Caught k, int hunter, boolean hide) {
        Family f = Hunters.family(ctx);
        Family.Hunter h = f.hunter(hunter);
        // a hunter on their own with no name: no name on the card
        String name = h == null || (!f.isFamily() && h.name.isEmpty()) ? "" : h.label();
        int colour = h == null ? GOLD : h.colour;
        return TradingCards.face(c, k, TradingCards.number(d, c), d == null ? 0 : d.cards.size(), name, colour, hide,
                TradingCards.fact(c, starLine(ctx, c)), TimeZone.getDefault());
    }

    /** A star's card: what kind of star it is, how big and how far, from the catalogue ("" for anything else). */
    static String starLine(Context ctx, SkyHunt.Card c) {
        if (c.dir == null || (c.set != SkyHunt.Set.STARS && c.set != SkyHunt.Set.VARIABLES)) return "";
        SkyWindow.Catalogue cat = Hunt.catalogue(ctx);
        if (cat == null) return "";
        BrightStars st = cat.stars;
        double best = Math.cos(Math.toRadians(0.1));
        int at = -1;
        for (int i = 0; i < st.n; i++) {
            double dot = st.dir[3 * i] * c.dir[0] + st.dir[3 * i + 1] * c.dir[1] + st.dir[3 * i + 2] * c.dir[2];
            if (dot > best) {
                best = dot;
                at = i;
            }
        }
        return at < 0 ? "" : StarFacts.of(st, at).line();
    }

    /**
     * One trading card on the screen, its face or its back, turned over by a tap: one bitmap, drawn again in place, let
     * go when the card leaves the screen. A foil's face in {@link FoilArt#inCard} (its sheen moves as the phone tilts).
     */
    static final class Flip {
        final Context ctx;
        final FrameLayout holder;
        final ImageView iv;
        boolean south;
        Bitmap bmp;
        View wrapped;
        SkyHunt.Card card;
        SkyHunt.Caught k;
        TradingCards.Face face;
        boolean back, busy;

        Flip(Context ctx, boolean south) {
            this.ctx = ctx;
            this.south = south;
            holder = new FrameLayout(ctx);
            holder.setTag(CARD);
            holder.setCameraDistance(ctx.getResources().getDisplayMetrics().density * 9000);
            iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            holder.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    if (bmp == null && card != null) draw();
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    release();
                }
            });
            holder.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    flip();
                }
            });
        }

        /** Card {@code c} ({@code k} in its album) face up, {@code f} saying what's on it. */
        void show(SkyHunt.Card c, SkyHunt.Caught k, TradingCards.Face f) {
            card = c;
            this.k = k;
            face = f;
            back = false;
            holder.removeAllViews();
            if (iv.getParent() instanceof ViewGroup) ((ViewGroup) iv.getParent()).removeView(iv);
            wrapped = FoilArt.inCard(ctx, iv, k);
            holder.addView(wrapped, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            draw();
        }

        /** The side it's on, drawn into its bitmap. */
        void draw() {
            if (card == null || face == null) return;
            Bitmap snap = back ? null : Hunt.snap(ctx, k, Hunt.SNAP);
            bmp = HuntArt.tradingCard(card, face, snap, back, south, bmp);
            if (snap != null) snap.recycle();
            iv.setImageBitmap(bmp);
            iv.invalidate();
            holder.setContentDescription(back ? face.backWords() : face.frontWords());
            // a foil's sheen on its face only
            if (wrapped instanceof FrameLayout && ((FrameLayout) wrapped).getChildCount() > 1) {
                ((FrameLayout) wrapped).getChildAt(1).setVisibility(back ? View.INVISIBLE : View.VISIBLE);
            }
        }

        /** Turned over: a quarter turn, the other side drawn, the quarter turn back. */
        void flip() {
            if (card == null || busy) return;
            busy = true;
            holder.animate().rotationY(90).setDuration(140).withEndAction(new Runnable() {
                @Override
                public void run() {
                    back = !back;
                    if (bmp != null) draw();
                    holder.setRotationY(-90);
                    holder.animate().rotationY(0).setDuration(140).withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                        }
                    }).start();
                }
            }).start();
        }

        /** Off the screen: its bitmap let go (drawn again if it comes back). */
        void release() {
            holder.animate().cancel();
            holder.setRotationY(0);
            busy = false;
            iv.setImageDrawable(null);
            if (bmp != null) bmp.recycle();
            bmp = null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the Hunt tab

    /** The Hunt tab's Trading cards: the best three, small; how many there are to show; Show my cards and The Family Album. */
    static void add(final SkyHuntActivity a, LinearLayout col) {
        final SkyHunt h = a.hunt;
        final SkyHunt.Deck d = a.deck;
        if (h == null || d == null) return;
        LinearLayout box = FamilyViews.card(a);
        box.setTag(SECTION);
        box.addView(FamilyViews.text(a, "Trading cards", 18, GOLD, true));
        TimeZone tz = TimeZone.getDefault();
        int n = h.caught.size(), foils = Foils.count(h), ribbons = 0;
        for (SkyHunt.Caught k : h.caught.values()) ribbons += TradingCards.ribbons(TradingCards.days(k, tz));
        String words = n == 0 ? "Everything you catch becomes a trading card: its picture, its points and your name on the front; a fact, your own "
                + "measurement and its ribbons on the back. Catch something, then show a friend."
                : String.format(Locale.US, "%d %s to show a friend%s%s. Tap one to turn it over: a fact, your own measurement, and a ribbon "
                + "for a card seen on 3, 10 and 25 different days.", n, n == 1 ? "card" : "cards", foils > 0 ? " · " + foils
                + (foils == 1 ? " foil" : " foils") : "", ribbons > 0 ? " · " + ribbons + (ribbons == 1 ? " ribbon" : " ribbons") : "");
        box.addView(FamilyViews.text(a, words, 14, GREY, false), FamilyViews.gap(a, 4));
        if (n > 0) {
            // the best three, small, drawn off the main thread
            LinearLayout fan = new LinearLayout(a);
            fan.setOrientation(LinearLayout.HORIZONTAL);
            fan.setGravity(Gravity.CENTER_HORIZONTAL);
            final List<SkyHunt.Card> best = TradingCards.order(h, d);
            final int shown = Math.min(3, best.size());
            final ImageView[] ivs = new ImageView[shown];
            int w = a.dp(96);
            for (int i = 0; i < shown; i++) {
                final SkyHunt.Card c = best.get(i);
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setContentDescription(SkyWindowActivity.cap(c.name));
                iv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.startActivity(new Intent(a, CardsActivity.class).putExtra(CardsActivity.EXTRA_ID, c.id));
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, w * 7 / 5);
                lp.leftMargin = a.dp(5);
                lp.rightMargin = a.dp(5);
                fan.addView(iv, lp);
                ivs[i] = iv;
            }
            box.addView(fan, FamilyViews.gap(a, 10));
            final Context app = a.getApplicationContext();
            final int hunter = h.hunter, px = Math.min(w * 2, 300);
            final boolean south = a.south;
            final Handler main = new Handler(Looper.getMainLooper());
            new Thread(new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < shown; i++) {
                        SkyHunt.Card c = best.get(i);
                        SkyHunt.Caught k = h.caught.get(c.id);
                        Bitmap snap = Hunt.snap(app, k, Hunt.SNAP);
                        final Bitmap b;
                        try {
                            b = CardArt.small(c, face(app, d, c, k, hunter, false), snap, south, px);
                        } catch (RuntimeException | OutOfMemoryError e) {
                            android.util.Log.w("NightSky", "trading card", e);
                            return;
                        } finally {
                            if (snap != null) snap.recycle();
                        }
                        final ImageView iv = ivs[i];
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (a.isFinishing() || a.isDestroyed()) b.recycle();
                                else iv.setImageBitmap(b);
                            }
                        });
                    }
                }
            }, "trading-cards").start();
        }
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button show = FamilyViews.button(a, "Show my cards", true);
        show.setTag(SHOW);
        show.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, CardsActivity.class));
            }
        });
        Button album = FamilyViews.button(a, "The Family Album", false);
        album.setTag(ALBUM);
        album.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, AlbumActivity.class));
            }
        });
        row.addView(show, FamilyViews.weight(a));
        row.addView(album, FamilyViews.weight(a));
        box.addView(row, FamilyViews.gap(a, 12));
        col.addView(box, FamilyViews.gap(a, 12));
    }

    /**
     * A caught card opened on the Hunt tab: its trading card {@code side} wide (and 7/5 of that high, less on a short
     * screen), turned over by a tap, with a line that says so.
     */
    static View opened(SkyHuntActivity a, SkyHunt.Card c, SkyHunt.Caught k, int side) {
        int high = a.getResources().getDisplayMetrics().heightPixels - a.dp(470);
        int w = Math.max(a.dp(160), Math.min(side, high * 5 / 7));
        Flip f = new Flip(a, a.south);
        f.show(c, k, face(a, a.deck, c, k, a.hunt != null ? a.hunt.hunter : 1, false));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(f.holder, new LinearLayout.LayoutParams(w, w * 7 / 5));
        TextView hint = FamilyViews.text(a, "Tap the card to turn it over", 12, GREY, false);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.setTag(f);
        return box;
    }

    /** Share this card, for the card {@link #opened} shows. */
    static Button shareButton(final SkyHuntActivity a, final View opened) {
        Button b = FamilyViews.button(a, "Share this card", true);
        b.setTag(SHARE);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (opened.getTag() instanceof Flip) share(a, a.root, (Flip) opened.getTag());
            }
        });
        return b;
    }

    // ------------------------------------------------------------------------------------------------
    // Share this card

    /**
     * Share this card: the first time, asked (with the switch to hide names); then its face, as it's shared (no name with
     * names hidden), drawn into the card's own bitmap, saved in Pictures/NightSky with nothing about where or when in the
     * file, and handed to Android's share sheet.
     */
    static void share(final Activity a, final FrameLayout root, final Flip flip) {
        if (flip.card == null || flip.face == null || flip.busy) return;
        if (!prefs(a).getBoolean(ASKED, false)) {
            ask(a, root, new Runnable() {
                @Override
                public void run() {
                    share(a, root, flip);
                }
            });
            return;
        }
        flip.busy = true;
        final TradingCards.Face own = flip.face;
        flip.face = hideNames(a) ? own.withoutName() : own;
        flip.back = false;
        flip.draw();
        flip.face = own;
        final Bitmap b = flip.bmp;
        final Context app = a.getApplicationContext();
        final String name = "NightSky_card_" + Hunt.snapName(flip.card.id).replace(".jpg", "");
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                Uri u = null;
                try {
                    // (no Exif: no place, no time)
                    if (b != null && !b.isRecycled()) u = MediaSaver.saveJpeg(app, b, name, null);
                } catch (IOException | RuntimeException e) {
                    android.util.Log.w("NightSky", "share card", e);
                }
                final Uri saved = u;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        flip.busy = false;
                        if (flip.bmp != null) flip.draw();
                        if (a.isFinishing() || a.isDestroyed()) return;
                        if (saved == null) {
                            FamilyViews.toast(a, "The card couldn't be saved, so there's nothing to share");
                            return;
                        }
                        Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, saved)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        a.startActivity(Intent.createChooser(s, "Share this card"));
                    }
                });
            }
        }, "share-card").start();
    }

    /** The first time: what the picture shows, Hide names, Share it or Not now (Back: not now). */
    static void ask(final Activity a, final FrameLayout root, final Runnable yes) {
        final FrameLayout over = new FrameLayout(a);
        over.setTag(ASK);
        over.setBackgroundColor(0xD8000000);
        over.setClickable(true);
        float dn = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        int pad = Math.round(16 * dn);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable g = new GradientDrawable();
        g.setColor(SkyWindowActivity.CARD);
        g.setStroke(Math.round(dn), SkyWindowActivity.LINE);
        g.setCornerRadius(14 * dn);
        box.setBackground(g);
        TextView q = text(a, QUESTION, 17, WHITE, true);
        box.addView(q);
        box.addView(hideSwitch(a), lp(a, 12));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button ok = button(a, "Share it", true), no = button(a, "Not now", false);
        row.addView(ok, weight(a));
        row.addView(no, weight(a));
        box.addView(row, lp(a, 14));
        final OnBackInvokedCallback[] back = new OnBackInvokedCallback[1];
        final Runnable close = new Runnable() {
            @Override
            public void run() {
                root.removeView(over);
                if (back[0] != null) a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back[0]);
                back[0] = null;
            }
        };
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs(a).edit().putBoolean(ASKED, true).apply();
                close.run();
                yes.run();
            }
        });
        View.OnClickListener not = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close.run();
            }
        };
        no.setOnClickListener(not);
        over.setOnClickListener(not);
        back[0] = new OnBackInvokedCallback() {
            @Override
            public void onBackInvoked() {
                close.run();
            }
        };
        a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back[0]);
        int w = Math.min(a.getResources().getDisplayMetrics().widthPixels - Math.round(40 * dn), Math.round(380 * dn));
        over.addView(box, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(over, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** "Hide names on shared cards", kept as it's switched. */
    static Switch hideSwitch(final Context a) {
        Switch s = new Switch(a);
        s.setText(HIDE_WORDS);
        s.setTextSize(15);
        s.setTextColor(WHITE);
        s.setChecked(hideNames(a));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs(a).edit().putBoolean(HIDE, on).apply();
            }
        });
        return s;
    }

    // ------------------------------------------------------------------------------------------------
    // the cards' own screens' parts (as the Hunt tab's)

    static TextView text(Context a, String s, int sp, int colour, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button button(Context a, String s, boolean primary) {
        float dn = a.getResources().getDisplayMetrics().density;
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.BLACK : GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(14 * dn);
        if (primary) {
            g.setColor(GOLD);
        } else {
            g.setColor(0xFF101418);
            g.setStroke(Math.round(dn), SkyWindowActivity.LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(Math.round(8 * dn), Math.round(10 * dn), Math.round(8 * dn), Math.round(10 * dn));
        return b;
    }

    /** A hunter's chip: filled in their colour when it's theirs on the screen. */
    static Button chip(Context a, String s, int colour, boolean on) {
        float dn = a.getResources().getDisplayMetrics().density;
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(Math.round(14 * dn), Math.round(6 * dn), Math.round(14 * dn), Math.round(6 * dn));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(18 * dn);
        g.setColor(on ? colour : 0xB0000000);
        g.setStroke(Math.round((on ? 2 : 1) * dn), colour);
        b.setBackground(g);
        b.setTextColor(on ? Color.BLACK : colour);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return b;
    }

    static LinearLayout.LayoutParams lp(Context a, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(topDp * a.getResources().getDisplayMetrics().density);
        return lp;
    }

    static LinearLayout.LayoutParams weight(Context a) {
        float dn = a.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Math.round(3 * dn);
        lp.rightMargin = Math.round(3 * dn);
        return lp;
    }
}
