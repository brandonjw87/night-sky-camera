package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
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
import android.widget.TextView;

import com.brandon.nightsky.processing.AlbumPages;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.SkyHunt;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * 3.12 the Family Album: a page for each family week (Monday night to Sunday night), the newest first: the week's best
 * card, then each hunter's best four, "both saw it" marked, the family goal's patch when it was met. Make the album page
 * saves it in Pictures/NightSky. From 20 March, Our winter: the twelve best catches between 21 December and 20 March.
 * The pages are planned by {@link AlbumPages} and drawn by {@link CardArt}, 1080 × 1920, off the main thread.
 */
public final class AlbumActivity extends Activity {
    static final int BG = 0xFF000000;
    /** For the robots: the page, Make the album page, Our winter. */
    static final String PAGE = "album:page", MAKE = "album:make", WINTER = "album:winter";

    FrameLayout root;
    ImageView pageView;
    TextView title, words;
    Button older, newer, make, winter;
    final Handler main = new Handler(Looper.getMainLooper());
    HandlerThread work;
    Handler wh;
    Family family;
    List<SkyHunt> albums;
    SkyHunt.Deck deck;
    boolean south;
    final List<String> weeks = new ArrayList<String>();
    int at, winterYear;
    boolean showingWinter;
    /** What's on the screen: the page, its bitmap. */
    AlbumPages.Page page;
    Bitmap shown;
    /** For the robots: a page drawn; one saved. */
    volatile boolean ready;
    volatile Uri saved;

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
        older = CardViews.button(this, "‹", false);
        newer = CardViews.button(this, "›", false);
        older.setTextSize(22);
        newer.setTextSize(22);
        older.setContentDescription("The week before");
        newer.setContentDescription("The week after");
        title = CardViews.text(this, "The Family Album", 19, CardViews.GOLD, true);
        title.setGravity(Gravity.CENTER);
        top.addView(older, new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(newer, new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(top, CardViews.lp(this, 0));
        // the page, as big as fits: 9 wide to 16 high
        int sw = getResources().getDisplayMetrics().widthPixels - dp(32), sh = getResources().getDisplayMetrics().heightPixels - dp(270);
        int w = Math.max(dp(160), Math.min(sw, sh * 9 / 16));
        pageView = new ImageView(this);
        pageView.setTag(PAGE);
        pageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(w, w * 16 / 9);
        plp.topMargin = dp(8);
        col.addView(pageView, plp);
        words = CardViews.text(this, "Getting the album out…", 13, CardViews.GREY, false);
        words.setGravity(Gravity.CENTER);
        col.addView(words, CardViews.lp(this, 6));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        make = CardViews.button(this, "Make the album page", true);
        make.setTag(MAKE);
        winter = CardViews.button(this, "Our winter", false);
        winter.setTag(WINTER);
        row.addView(make, CardViews.weight(this));
        row.addView(winter, CardViews.weight(this));
        col.addView(row, CardViews.lp(this, 10));
        older.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!showingWinter && at + 1 < weeks.size()) draw(at + 1, false);
            }
        });
        newer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!showingWinter && at > 0) draw(at - 1, false);
            }
        });
        make.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        winter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                draw(at, !showingWinter);
            }
        });
        buttons();
        work = new HandlerThread("family-album");
        work.start();
        wh = new Handler(work.getLooper());
        load();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (work != null) work.quitSafely();
        pageView.setImageDrawable(null);
        if (shown != null) shown.recycle();
        shown = null;
    }

    /** The family, every album, the deck and the weeks there are, on the worker; then this week's page. */
    void load() {
        final Context app = getApplicationContext();
        wh.post(new Runnable() {
            @Override
            public void run() {
                final SkyHunt.Deck d = Hunt.deck(app);
                final Family f = Hunters.family(app);
                final List<SkyHunt> as = Hunters.albums(app, f, null);
                long now = Hunters.now();
                TimeZone tz = TimeZone.getDefault();
                final List<String> ws = AlbumPages.weeks(as, Family.weekOf(SkyHunt.nightOf(now, tz)), tz);
                final int wy = AlbumPages.winterYear(now, tz);
                Locator.Place p = Locator.best(app, new Prefs(app));
                final boolean sth = p != null && p.latDeg < 0;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        deck = d;
                        family = f;
                        albums = as;
                        weeks.clear();
                        weeks.addAll(ws);
                        winterYear = wy;
                        south = sth;
                        if (deck == null) {
                            words.setText("The star catalogue couldn't be read, so there's no album to show.");
                            return;
                        }
                        draw(0, false);
                    }
                });
            }
        });
    }

    /** Week {@code i}'s page (or Our winter), planned and drawn on the worker. */
    void draw(final int i, final boolean ourWinter) {
        if (deck == null || weeks.isEmpty()) return;
        ready = false;
        final Context app = getApplicationContext();
        final String week = weeks.get(Math.max(0, Math.min(weeks.size() - 1, i)));
        final SkyHunt.Deck d = deck;
        final Family f = family;
        final List<SkyHunt> as = albums;
        final boolean sth = south;
        final int wy = winterYear;
        wh.post(new Runnable() {
            @Override
            public void run() {
                TimeZone tz = TimeZone.getDefault();
                final AlbumPages.Page pg = ourWinter ? AlbumPages.winter(as, f, wy, d, tz) : AlbumPages.plan(as, f, week, d, tz);
                Bitmap bm = null;
                try {
                    bm = ourWinter ? CardArt.winter(app, pg, f, as, sth) : CardArt.week(app, pg, f, as, sth);
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "family album", e);
                }
                final Bitmap b = bm;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            if (b != null) b.recycle();
                            return;
                        }
                        Bitmap old = shown;
                        shown = b;
                        page = pg;
                        at = Math.max(0, Math.min(weeks.size() - 1, i));
                        showingWinter = ourWinter;
                        pageView.setImageBitmap(b);
                        pageView.setContentDescription(pg.line);
                        if (old != null) old.recycle();
                        words.setText(pg.line);
                        buttons();
                        ready = true;
                    }
                });
            }
        });
    }

    /** ‹ › while there are weeks either side; Our winter from 20 March to 20 December. */
    void buttons() {
        boolean o = !showingWinter && at + 1 < weeks.size(), n = !showingWinter && at > 0;
        older.setEnabled(o);
        newer.setEnabled(n);
        older.setAlpha(o ? 1f : 0.35f);
        newer.setAlpha(n ? 1f : 0.35f);
        winter.setVisibility(winterYear > 0 ? View.VISIBLE : View.GONE);
        winter.setText(showingWinter ? "Back to the weeks" : "Our winter");
        make.setEnabled(shown != null);
        title.setText(showingWinter ? "Our winter" : "The Family Album");
    }

    /** Make the album page: the page on the screen saved in Pictures/NightSky. */
    void save() {
        final Bitmap b = shown;
        final AlbumPages.Page pg = page;
        if (b == null || pg == null) return;
        make.setEnabled(false);
        final Context app = getApplicationContext();
        final String name = pg.winter ? "NightSky_album_our_winter_" + pg.dates.substring(Math.max(0, pg.dates.length() - 4))
                : "NightSky_album_week_of_" + pg.week;
        wh.post(new Runnable() {
            @Override
            public void run() {
                Uri u = null;
                try {
                    // (no Exif: nothing about where)
                    if (!b.isRecycled()) u = MediaSaver.saveJpeg(app, b, name, null);
                } catch (IOException | RuntimeException e) {
                    android.util.Log.w("NightSky", "album page", e);
                }
                final Uri done = u;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        saved = done;
                        if (isFinishing() || isDestroyed()) return;
                        make.setEnabled(shown != null);
                        FamilyViews.toast(AlbumActivity.this, done == null ? "The page couldn't be saved"
                                : "Saved in your photos (Pictures/NightSky): " + (pg.winter ? "Our winter" : pg.title));
                    }
                });
            }
        });
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
