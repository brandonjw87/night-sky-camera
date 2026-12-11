package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayHunt;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Sky Hunt's collection (3.4): your rank and points, tonight's three missions and the streak, the badges, and every
 * card set by set: the ones caught with the window's snapshot of the moment, the ones still out there as silhouettes
 * saying when they're up. Tap a card still out there and the Sky Window opens to find it; tap one caught for its story.
 */
public final class SkyHuntActivity extends Activity {
    static final int GOLD = SkyWindowActivity.GOLD, WHITE = SkyWindowActivity.WHITE, GREY = SkyWindowActivity.GREY, DIM = SkyWindowActivity.DIM,
            CARD = SkyWindowActivity.CARD, LINE = SkyWindowActivity.LINE, GREEN = SkyWindowActivity.GREEN, BG = 0xFF000000;
    /** Cards in a row, badges in a row. */
    static final int PER_ROW = 3, BADGES_PER_ROW = 4;
    /** A card's face at most this many pixels across (its snapshot is 360). */
    static final int FACE_MAX = 240;
    /** A meteor shower's hint when it isn't on (nothing for the window to find then). */
    static final String SHOWER_OFF = "Only while the shower is on";

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread work;
    private Handler wh;
    Prefs prefs;
    SkyHunt hunt;
    SkyHunt.Deck deck;
    /** Each card's word on when it's up ("Up now", "Rises 9:40 PM"), by id. */
    volatile Map<String, String> hints = new HashMap<String, String>();
    FrameLayout root;
    /** The tabs along the bottom (3.5). */
    LinearLayout tabs;
    ScrollView scroll;
    LinearLayout col;
    /** A caught card's story, over the page. */
    FrameLayout detail;
    /** (3.11 robot fix) Back while something's over the page: it closes. */
    private OnBackInvokedCallback detailBack;
    /** For the robots: each card's cell and its words, by id; the missions' rows. */
    final Map<String, LinearLayout> cells = new HashMap<String, LinearLayout>();
    final Map<String, TextView> cellWords = new HashMap<String, TextView>();
    final List<LinearLayout> missionRows = new ArrayList<LinearLayout>();
    /** The faces drawn on the worker: each caught card's by its id, the silhouettes by {@link #silhouetteKey}. */
    Map<String, Bitmap> faces = new HashMap<String, Bitmap>();
    /** Southern skies: the Moon's phases drawn lit on the other side. */
    boolean south;
    TextView rankText, pointsText, countText;
    boolean filled;
    /** By day, from when tonight's missions can be done ("" after dark): the two tabs agree (3.11). */
    String missionsLater = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        getWindow().getDecorView().setBackgroundColor(BG);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        // clear of the status bar and the camera's cutout at the top; the tabs make their own room at the bottom
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, 0);
                return in;
            }
        });
        setContentView(root);
        scroll = new ScrollView(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(16), dp(16), dp(28) + dp(Tabs.HEIGHT_DP) + dp(24));
        scroll.addView(col);
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // the tabs along the bottom (3.5): Photos, Sky, Hunt (this)
        tabs = Tabs.bar(this, Tabs.HUNT, GOLD, GREY, 0xF2050608, true);
        root.addView(tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        head();
        col.addView(text("Getting the cards out…", 15, GREY, false), gap(16));
        work = new HandlerThread("sky-hunt");
        work.start();
        wh = new Handler(work.getLooper());
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // the Sky Window may have caught more since
        if (filled) load();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (work != null) work.quitSafely();
    }

    /** The deck, the collection, tonight's missions and the hints, on the worker; then the page. */
    void load() {
        final Context ctx = getApplicationContext();
        wh.post(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Deck d = Hunt.deck(ctx);
                final SkyHunt h = Hunt.load(ctx);
                Locator.Place p = Locator.best(ctx, prefs);
                long now = System.currentTimeMillis();
                List<SkyWindow.Pass> passes = null;
                try {
                    SatCatalog cat = Satellites.catalogNow(ctx);
                    if (cat != null && p != null) passes = SkyWindow.stationPasses(cat.all(), p.latDeg, p.lonDeg, now, 24);
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "sky hunt passes", e);
                }
                if (d != null && Hunt.tonight(ctx, h, p, passes, now)) Hunt.save(ctx, h);
                final Map<String, String> hs = d != null ? hints(ctx, d, h, p, passes, now) : new HashMap<String, String>();
                // the two tabs agree (3.11): by day, from when tonight's missions can be done
                final String later = p != null ? DayHunt.missionsWords(h.night, now, p.latDeg, p.lonDeg, TimeZone.getDefault()) : "";
                final boolean sth = p != null && p.latDeg < 0;
                final Map<String, Bitmap> fs = d != null ? faces(ctx, d, h, faceSize(), sth) : new HashMap<String, Bitmap>();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        deck = d;
                        hunt = h;
                        hints = hs;
                        faces = fs;
                        south = sth;
                        missionsLater = later;
                        fill();
                    }
                });
            }
        });
    }

    /** When each card still out there is up, in a few words. */
    static Map<String, String> hints(Context ctx, SkyHunt.Deck d, SkyHunt h, Locator.Place p, List<SkyWindow.Pass> passes, long now) {
        Map<String, String> out = new HashMap<String, String>();
        SkyWindow.Catalogue cat = Hunt.catalogue(ctx);
        if (p == null || cat == null) return out;
        TimeZone tz = TimeZone.getDefault();
        SkyWindow.Sky s = SkyWindow.sky(cat, now, p.latDeg, p.lonDeg, true);
        MoonGeo.View mv = MoonGeo.view(now, p.latDeg, p.lonDeg);
        String phaseNow = SkyHunt.phaseId(mv.illum, mv.waxing);
        for (SkyHunt.Card c : d.cards) {
            if (h.has(c.id)) continue;
            String w;
            switch (c.set) {
                case PHASES:
                    w = c.id.equals(phaseNow) ? "The Moon is like this now" : "When the Moon looks like this";
                    break;
                case SATS:
                    w = "When it flies over";
                    if (passes != null) {
                        for (SkyWindow.Pass ps : passes) {
                            if (c.id.equals("sat:" + ps.norad) && ps.startMs > now) {
                                w = "Flies over at " + SkyWindow.clock(ps.startMs, tz);
                                break;
                            }
                        }
                    }
                    break;
                case SHOWERS:
                    w = s.find(c.find) != null ? "On now: point at its radiant" : SHOWER_OFF;
                    break;
                case METEORS:
                    // 3.10 Meteor Watch: caught by swiping one in a watch
                    w = "Swipe one in a Meteor Watch (Sky tab)";
                    break;
                case TOURS:
                    // 3.11 star-hop tours: earned by finishing a tour
                    w = "Take the tour: Sky tab, Tours";
                    break;
                case CONSTELLATIONS:
                    w = c.dir == null ? "" : upWords(s, c.dir, now, p, cat, tz);
                    break;
                case PLANES:
                    // 3.8: one of the planes heard just now would earn it
                    w = planeNear(c, p, now) ? "One's flying near you now!" : "Spot one: Day tab, Plane Spotter";
                    break;
                case CLOUDS:
                    w = c.id.startsWith("sky:") ? "Measure the blue: Day tab, Cloud Collector" : "Name one: Day tab, Cloud Collector";
                    break;
                default:
                    SkyWindow.Item it = s.find(c.find);
                    if (it == null) {
                        w = "";
                    } else if (it.altDeg > 5) {
                        w = c.set == SkyHunt.Set.HIDDEN ? "Up now: turn on X-ray" : "Up now";
                    } else {
                        SkyWindow.RiseSet r = SkyWindow.riseSet(it, now, p.latDeg, p.lonDeg);
                        w = r.neverUp ? "Not up today from here" : r.rise > 0 ? "Rises at " + SkyWindow.clock(r.rise, tz) : "Below the horizon";
                    }
            }
            out.put(c.id, w);
        }
        return out;
    }

    /** Whether a plane heard in the last two minutes, flying, would earn the card. */
    static boolean planeNear(SkyHunt.Card c, Locator.Place p, long now) {
        if (now - PlaneData.fetchedMs > 120_000L) return false;
        Map<String, com.brandon.nightsky.processing.Planes.Route> routes = PlaneData.routes();
        for (com.brandon.nightsky.processing.Planes.Plane pl : PlaneData.planes) {
            if (pl.onGround) continue;
            com.brandon.nightsky.processing.Planes.Route r = routes.get(pl.callsign.toUpperCase(Locale.US));
            if (com.brandon.nightsky.processing.Planes.cards(pl, r, p.latDeg, p.lonDeg).contains(c.id)) return true;
        }
        return false;
    }

    /** "Up now", "Up from 9 PM" or "Not up from here", for a direction among the stars. */
    static String upWords(SkyWindow.Sky s, double[] dir, long now, Locator.Place p, SkyWindow.Catalogue cat, TimeZone tz) {
        if (Astro.altitude(s.enu(dir)) / Astro.DEG > 10) return "Up now";
        double lat = p.latDeg * Astro.DEG, lon = p.lonDeg * Astro.DEG;
        for (int k = 1; k <= 48; k++) {
            long t = now + k * 1800_000L;
            double[] e = new double[3];
            com.brandon.nightsky.processing.Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(t), lat, lon), dir[0], dir[1], dir[2], e);
            if (Astro.altitude(e) / Astro.DEG > 10) return "Up from " + SkyWindow.clock(t, tz);
        }
        return "Not up from here";
    }

    // ------------------------------------------------------------------------------------------------
    // the page

    private void head() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = chip("Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(back);
        TextView t = text("Sky Hunt", 28, GOLD, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        top.addView(t, lp);
        // the catch sounds (3.6): on or off, a fanfare to show which
        final Prefs prefs = new Prefs(this);
        final Button sound = chip(prefs.huntSounds() ? "Sounds on" : "Sounds off");
        sound.setContentDescription("Sky Hunt's sounds: a chime for each catch, a fanfare for a new rank");
        sound.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !prefs.huntSounds();
                prefs.setHuntSounds(on);
                sound.setText(on ? "Sounds on" : "Sounds off");
                if (on) HuntSounds.play(SkyHuntActivity.this, com.brandon.nightsky.processing.Chimes.RANK);
                toast(on ? "Sounds on: a chime for each catch (not while the phone is on silent)" : "Sounds off");
            }
        });
        top.addView(sound);
        col.addView(top);
    }

    /** The whole page from the collection. */
    void fill() {
        filled = true;
        col.removeAllViews();
        cells.clear();
        cellWords.clear();
        missionRows.clear();
        head();
        if (deck == null || hunt == null) {
            col.addView(text("The star catalogue couldn't be read, so there are no cards to show.", 15, GREY, false), gap(16));
            return;
        }
        // Family Hunt (3.10): the hunters and This week above the album of whoever's hunting (or "Add a second hunter?")
        FamilyViews.add(this, col);
        int pts = hunt.points, r = SkyHunt.rank(pts);
        // the rank and the points
        LinearLayout you = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView rb = new ImageView(this);
        rb.setImageBitmap(HuntArt.badge(SkyHunt.rankBadge(r), true, dp(64)));
        row.addView(rb, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout rc = new LinearLayout(this);
        rc.setOrientation(LinearLayout.VERTICAL);
        rankText = text(SkyHunt.RANKS[r], 22, GOLD, true);
        rc.addView(rankText);
        String next = r + 1 < SkyHunt.RANKS.length ? String.format(Locale.US, " · %d more to %s", SkyHunt.RANK_POINTS[r + 1] - pts, SkyHunt.RANKS[r + 1])
                : " · the top rank";
        pointsText = text(pts + " points" + next, 14, WHITE, false);
        rc.addView(pointsText, gap(2));
        rc.addView(bar(SkyHunt.rankProgress(pts)), gap(6));
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rclp.leftMargin = dp(12);
        row.addView(rc, rclp);
        you.addView(row);
        countText = text(String.format(Locale.US, "%d of %d cards · %d of %d badges", hunt.caught.size(), deck.cards.size(), hunt.badges.size(),
                SkyHunt.BADGES.length), 14, GREY, false);
        you.addView(countText, gap(8));
        Button go = button("Go hunting in the Sky Window", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tabs.open(SkyHuntActivity.this, Tabs.SKY);
            }
        });
        you.addView(go, gap(10));
        col.addView(you, gap(12));

        // tonight's missions
        LinearLayout ms = card();
        ms.addView(text("Tonight's missions", 18, GOLD, true));
        if (hunt.missions.isEmpty()) {
            ms.addView(text("Allow location in the Sky Window, and tonight's three missions show here.", 14, GREY, false), gap(4));
        }
        // the two tabs agree (3.11): by day, when they can be done, and no Find into a daylit Sky tab
        final boolean later = !missionsLater.isEmpty() && !hunt.missions.isEmpty();
        if (later) ms.addView(text(missionsLater, 14, WHITE, false), gap(4));
        for (final SkyHunt.Mission m : hunt.missions) {
            LinearLayout mr = new LinearLayout(this);
            mr.setOrientation(LinearLayout.HORIZONTAL);
            mr.setGravity(Gravity.CENTER_VERTICAL);
            TextView mark = text(m.done ? "✓" : "○", 20, m.done ? GREEN : GREY, true);
            mr.addView(mark, new LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT));
            String lvl = m.level == 0 ? "Easy" : m.level == 1 ? "Medium" : "Hard";
            TextView w = text(m.words + "\n" + lvl + " · +" + m.points + " points", 14, m.done ? GREY : WHITE, false);
            mr.addView(w, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final SkyHunt.Card c = deck.get(m.id);
            if (!m.done && c != null && !findName(c).isEmpty() && !later) {
                Button f = chip("Find");
                f.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        find(c);
                    }
                });
                mr.addView(f);
            }
            missionRows.add(mr);
            ms.addView(mr, gap(8));
        }
        if (!hunt.missions.isEmpty()) {
            int done = hunt.missionsDone();
            String st = hunt.streak > 0 && (hunt.streakNight.equals(hunt.night) || SkyHunt.nightBefore(hunt.night).equals(hunt.streakNight))
                    ? String.format(Locale.US, "Streak: %d night%s in a row%s", hunt.streak, hunt.streak == 1 ? "" : "s",
                    hunt.bestStreak > hunt.streak ? " (best " + hunt.bestStreak + ")" : "")
                    : "All three in a night starts a streak: nights in a row earn more";
            ms.addView(text(done + " of " + hunt.missions.size() + " done tonight · " + st, 13, GOLD, false), gap(10));
        }
        col.addView(ms, gap(12));
        col.addView(text("How to play: hold the middle of the Sky Window on something in the sky for a second to catch it. New cards earn "
                + "points, and double when the stars check the catch (after dark, once the labels lock onto the stars); a card caught "
                + "without the lock earns the rest when caught again with it. The Moon counts again in each new phase. Nothing below the "
                + "horizon or in time travel can be caught. Never point the Sky Window at the Sun. "
                + DayHunt.byDayWords(), 13, DIM, false), gap(10)); // the two tabs agree (3.11): what's true by day now, counted

        // the badges
        LinearLayout bs = card();
        bs.addView(text(String.format(Locale.US, "Badges · %d of %d", hunt.badges.size(), SkyHunt.BADGES.length), 18, GOLD, true));
        LinearLayout brow = null;
        int bpx = (getResources().getDisplayMetrics().widthPixels - dp(60)) / BADGES_PER_ROW;
        for (int i = 0; i < SkyHunt.BADGES.length; i++) {
            if (i % BADGES_PER_ROW == 0) {
                brow = new LinearLayout(this);
                brow.setOrientation(LinearLayout.HORIZONTAL);
                bs.addView(brow, gap(8));
            }
            final SkyHunt.Badge g = SkyHunt.BADGES[i];
            final boolean got = hunt.badges.containsKey(g.id);
            LinearLayout bc = new LinearLayout(this);
            bc.setOrientation(LinearLayout.VERTICAL);
            bc.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(HuntArt.badge(g, got, Math.min(dp(64), bpx)));
            bc.addView(iv, new LinearLayout.LayoutParams(Math.min(dp(64), bpx), Math.min(dp(64), bpx)));
            TextView bn = text(g.name, 11, got ? WHITE : DIM, got);
            bn.setGravity(Gravity.CENTER_HORIZONTAL);
            bc.addView(bn, gap(2));
            bc.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toast(g.name + (got ? " (earned): " : ": ") + g.what);
                }
            });
            brow.addView(bc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (brow != null) for (int k = SkyHunt.BADGES.length % BADGES_PER_ROW; k > 0 && k < BADGES_PER_ROW; k++) {
            brow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        col.addView(bs, gap(12));

        // the sets
        int face = faceSize();
        for (SkyHunt.Set set : SkyHunt.Set.values()) {
            List<SkyHunt.Card> cards = deck.of(set);
            col.addView(text(String.format(Locale.US, "%s · %d of %d", set.title, hunt.count(deck, set), cards.size())
                    + Foils.setWords(hunt, deck, set), 18, GOLD, true), gap(18)); // foils (3.11): " · ✦ 2"
            LinearLayout crow = null;
            for (int i = 0; i < cards.size(); i++) {
                if (i % PER_ROW == 0) {
                    crow = new LinearLayout(this);
                    crow.setOrientation(LinearLayout.HORIZONTAL);
                    col.addView(crow, gap(8));
                }
                crow.addView(cell(cards.get(i), face), cellParams());
            }
            if (crow != null) for (int k = cards.size() % PER_ROW; k > 0 && k < PER_ROW; k++) crow.addView(new View(this), cellParams());
        }
    }

    /** A card's face across (px): three to a row, at most {@link #FACE_MAX}. */
    int faceSize() {
        return Math.min(FACE_MAX, (getResources().getDisplayMetrics().widthPixels - dp(44)) / PER_ROW);
    }

    /** Which silhouette a card still out there shows: its set's in its rarity (one for each), or a Moon phase's own. */
    static String silhouetteKey(SkyHunt.Card c) {
        // (3.11 robot fix) a silhouette wears its card's rarity gem and edge: one per set drew every card still out there in the first one's rarity
        return c.set == SkyHunt.Set.PHASES ? "sil:" + c.id : "set:" + c.set.name() + ":" + Foils.tier(c).name();
    }

    /**
     * On the worker: every caught card's face (its snapshot read from its file) and the silhouettes (one for each set
     * and rarity, each Moon phase its own), so a long collection doesn't hold up the page. Short of memory, the rest
     * are drawn as the page is made.
     */
    static Map<String, Bitmap> faces(Context ctx, SkyHunt.Deck d, SkyHunt h, int face, boolean south) {
        Map<String, Bitmap> fs = new HashMap<String, Bitmap>();
        try {
            for (SkyHunt.Card c : d.cards) {
                SkyHunt.Caught k = h.caught.get(c.id);
                if (k != null) {
                    Bitmap snap = Hunt.snap(ctx, k, face);
                    fs.put(c.id, HuntArt.card(c, true, k.locked, snap, face, south));
                    if (snap != null) snap.recycle();
                } else if (!fs.containsKey(silhouetteKey(c))) {
                    fs.put(silhouetteKey(c), HuntArt.card(c, false, false, null, face, south));
                }
            }
        } catch (OutOfMemoryError e) {
            android.util.Log.w("NightSky", "sky hunt faces", e);
        }
        return fs;
    }

    private LinearLayout.LayoutParams cellParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    /** One card: its face, its name, and when caught or when it's up. */
    private LinearLayout cell(final SkyHunt.Card c, int face) {
        final SkyHunt.Caught k = hunt.caught.get(c.id);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b = faces.get(k != null ? c.id : silhouetteKey(c));
        if (b == null) {
            // not drawn on the worker (caught since, or short of memory there)
            b = k != null ? HuntArt.card(c, true, k.locked, Hunt.snap(this, k, face), face, south) : HuntArt.card(c, false, false, null, face, south);
            if (k == null) faces.put(silhouetteKey(c), b);
        }
        iv.setImageBitmap(b);
        FoilArt.sheen(iv, k); // foils (3.11): a foil shimmers
        l.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView n = text(SkyWindowActivity.cap(c.name), 12, k != null ? WHITE : GREY, k != null);
        n.setMaxLines(2);
        l.addView(n, gap(3));
        String w;
        if (k != null) w = "Caught " + new SimpleDateFormat("d MMM", Locale.US).format(new Date(k.firstMs)) + (k.locked ? " ★" : "")
                + (Foils.isFoil(k) ? " ✦" : ""); // foils (3.11)
        else w = hints.containsKey(c.id) ? hints.get(c.id) : "";
        if (k == null && hunt.missionOpen(c.id)) w = "Tonight's mission! " + w;
        TextView sub = text(w, 11, k != null ? GREEN : hunt.missionOpen(c.id) ? GOLD : DIM, false);
        sub.setMaxLines(2);
        l.addView(sub);
        l.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent tool = k == null ? dayTool(SkyHuntActivity.this, c) : null; // the two tabs agree (3.11): a day card's own tool
                if (k != null) showCaught(c, k);
                else if (tool != null) startActivity(tool);
                else if (c.set == SkyHunt.Set.VARIABLES) startActivity(new Intent(SkyHuntActivity.this, DemonStarActivity.class)); // the Demon Star (3.11)
                else if (c.set == SkyHunt.Set.LOOPS) startActivity(new Intent(SkyHuntActivity.this, MarsActivity.class)); // 3.12 Mars goes backwards
                else if (!findName(c).isEmpty() && !SHOWER_OFF.equals(hints.get(c.id))) find(c);
                else toast(SkyWindowActivity.cap(c.title()) + ": " + (c.about.isEmpty() ? "still out there" : c.about)
                        + (SHOWER_OFF.equals(hints.get(c.id)) ? ". " + SHOWER_OFF + "." : ""));
            }
        });
        cells.put(c.id, l);
        cellWords.put(c.id, sub);
        return l;
    }

    /**
     * The two tabs agree (3.11): the screen that catches a day card still out there ({@link DayHunt#tool}: the daytime
     * sky's open the Sunshot, the Halo Hunter or Venus, as a cloud opens the Cloud Collector), or null for the Sky Window's.
     */
    static Intent dayTool(Context ctx, SkyHunt.Card c) {
        DayHunt.Tool t = DayHunt.tool(c.id);
        if (t == null) return null;
        switch (t) {
            case SUNSHOT:
                return new Intent(ctx, SunActivity.class);
            case SPIN:
                return new Intent(ctx, SunSpinActivity.class);
            case HALO:
                return new Intent(ctx, HaloActivity.class);
            case RAINBOW:
                return new Intent(ctx, RainbowActivity.class);
            case VENUS:
                return new Intent(ctx, VenusActivity.class);
            case DAYSTARS:
                return new Intent(ctx, DayTargetActivity.class).putExtra(DayTargetActivity.EXTRA_TARGET, DayTargetActivity.targetFor(c.id));
            case EARTH:
                return new Intent(ctx, EarthActivity.class);
            case SUNSET:
                return new Intent(ctx, SunsetActivity.class);
            case SHADOW:
                return new Intent(ctx, ShadowActivity.class);
            case PLANES:
                return new Intent(ctx, PlaneActivity.class);
            case CLOUDS:
                return new Intent(ctx, CloudActivity.class);
            case SNOW:
                return new Intent(ctx, SnowActivity.class);
            case TRANSITS:
                return new Intent(ctx, PlaneTransitActivity.class);
            case MOONSHOT:
                return new Intent(ctx, MoonActivity.class);
            default:
                return null;
        }
    }

    /** What the Sky Window finds a card by ("" for none). */
    static String findName(SkyHunt.Card c) {
        if (c.set == SkyHunt.Set.SATS) return "";
        return c.find;
    }

    /** The Sky Window, finding the card's thing. */
    void find(SkyHunt.Card c) {
        // the Sky tab: the one open under this brought back (it hears what to find), else a new one
        Intent in = Tabs.intent(this, Tabs.SKY);
        in.putExtra(SkyWindowActivity.EXTRA_FIND, findName(c));
        in.putExtra(SkyWindowActivity.EXTRA_FROM, "hunt");
        startActivity(in);
        if (c.set == SkyHunt.Set.CONSTELLATIONS) toast("Follow the arrow to " + c.find + ", in " + c.name + ", then hold the middle there");
    }

    /** A caught card's story, over the page. */
    void showCaught(final SkyHunt.Card c, SkyHunt.Caught k) {
        closeDetail();
        detail = new FrameLayout(this);
        detail.setBackgroundColor(0xD0000000);
        detail.setClickable(true);
        detail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDetail();
            }
        });
        LinearLayout box = card();
        int side = Math.min(getResources().getDisplayMetrics().widthPixels - dp(80), dp(300));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(HuntArt.card(c, true, k.locked, Hunt.snap(this, k, Hunt.SNAP), side, south));
        box.addView(FoilArt.inCard(this, iv, k), new LinearLayout.LayoutParams(side, side)); // foils (3.11): the sheen moves as the phone tilts
        box.addView(text(SkyWindowActivity.cap(c.title()), 22, GOLD, true), gap(10));
        if (!c.about.isEmpty() && c.set != SkyHunt.Set.CONSTELLATIONS && c.set != SkyHunt.Set.SOLAR) {
            box.addView(text(SkyWindowActivity.cap(c.about), 15, WHITE, false), gap(4));
        }
        String when = new SimpleDateFormat("d MMMM yyyy, h:mm a", Locale.US).format(new Date(k.firstMs));
        box.addView(text(String.format(Locale.US, "Caught %s%s · %d points%s", when, k.times > 1 ? " · seen " + k.times + " times" : "", k.points,
                k.locked ? "\n★ Checked by the stars: the camera had locked onto them" : ""), 14, GREY, false), gap(8));
        box.addView(text(Foils.cardWords(c, k), 14, Foils.tier(c).colour, false), gap(6)); // foils (3.11): its rarity, its foil
        LinearLayout br = new LinearLayout(this);
        br.setOrientation(LinearLayout.HORIZONTAL);
        if (!findName(c).isEmpty()) {
            Button again = button("Find it again", false);
            again.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeDetail();
                    find(c);
                }
            });
            br.addView(again, weight());
        }
        Button close = button("Close", false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDetail();
            }
        });
        br.addView(close, weight());
        box.addView(br, gap(12));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        detail.addView(box, lp);
        root.addView(detail, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backCloses(true); // (3.11 robot fix)
    }

    void closeDetail() {
        if (detail != null) root.removeView(detail);
        detail = null;
        backCloses(false); // (3.11 robot fix)
    }

    /**
     * (3.11 robot fix) Back closes what's over the page (a caught card's story, a panel): from Android 13 on the callbacks
     * take Back and onBackPressed isn't called, so Back went past it and left the Hunt tab.
     */
    void backCloses(boolean on) {
        if (on && detailBack == null) {
            detailBack = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    closeDetail();
                }
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, detailBack);
        } else if (!on && detailBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(detailBack);
            detailBack = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (detail != null) closeDetail();
        else super.onBackPressed();
    }

    /** The rank's progress, as a bar. */
    private View bar(double f) {
        FrameLayout b = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF263238);
        bg.setCornerRadius(dp(5));
        b.setBackground(bg);
        View fill = new View(this);
        GradientDrawable fg = new GradientDrawable();
        fg.setColor(GOLD);
        fg.setCornerRadius(dp(5));
        fill.setBackground(fg);
        final View ff = fill;
        final double frac = Math.max(0.03, Math.min(1, f));
        b.addView(fill, new FrameLayout.LayoutParams(0, dp(10)));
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
        b.setMinimumHeight(dp(10));
        return b;
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers (as the Sky Window's)

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(dp(1), LINE);
        g.setCornerRadius(dp(14));
        l.setBackground(g);
        return l;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.BLACK : GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(GOLD);
        } else {
            g.setColor(0xFF101418);
            g.setStroke(dp(1), LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        return b;
    }

    private Button chip(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(0xB0000000);
        g.setStroke(dp(1), LINE);
        b.setBackground(g);
        b.setTextColor(GOLD);
        return b;
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }
}
