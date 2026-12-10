package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.LightCurve;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.VariableStars;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Demon Star (3.11): stars that change, measured in the app's own frames ({@link VariableStars}, measured while a
 * session is developed by {@link VariableWatch}). Algol's light curve through the night with its faintest moment against
 * the prediction, the two stars passing in front of each other, Betelgeuse's winter diary and the Blaze Star's check.
 * Opened from a session (the Photos tab, the result) or from the Sky Hunt's "Variable stars" cards.
 */
public final class DemonStarActivity extends Activity {
    static final String EXTRA_FOLDER = "folder";
    static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GREY = 0xFFB0BEC5, DIM = 0xFF78909C, CARD = 0xFF101418, LINE = 0xFF37474F;
    /** The charts' width (px): sharp on the phone. */
    static final int WIDTH = 1200;

    /**
     * (3.11 robot seam) How far the DemonStar robot's clock runs ahead of the phone's (ms), so it can plan an eclipse
     * evening from the Tonight card: always 0 on a phone.
     */
    static volatile long robotAheadMs;

    /** The phone's clock for the Tonight card, its plan and {@link #plan} (3.11 robot seam: plus {@link #robotAheadMs}, 0 on a phone). */
    static long now() {
        return System.currentTimeMillis() + robotAheadMs;
    }

    /** Opens the Demon Star for the session in {@code folder} (its folder's name; "" for none). */
    static void open(Context c, String folder) {
        c.startActivity(new Intent(c, DemonStarActivity.class).putExtra(EXTRA_FOLDER, folder == null ? "" : folder));
    }

    /** Whether a session (its folder's name) has variable stars measured. */
    static boolean offered(Context c, String folder) {
        return folder != null && !folder.isEmpty() && offered(new File(SessionController.sessionsRoot(c), folder));
    }

    static boolean offered(File sessionDir) {
        return VariableWatch.has(sessionDir);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean gone;
    private String folder = "";
    private LinearLayout col;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        String f = getIntent().getStringExtra(EXTRA_FOLDER);
        folder = f != null ? f : "";
        build();
        load();
    }

    @Override
    protected void onDestroy() {
        gone = true;
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(14), dp(16), dp(24));
        sv.addView(col);
        setContentView(sv);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("THE DEMON STAR", 26, GOLD, true);
        title.setLetterSpacing(0.12f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button done = button("Done");
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(done);
        col.addView(top);
        col.addView(text("Stars that change, measured in your own photos", 15, GREY, false), gap(2));
        status = text("Working it out…", 15, DIM, false);
        col.addView(status, gap(14));
    }

    /** Everything read and drawn off the main thread, then shown. */
    private void load() {
        final Context app = getApplicationContext();
        final String named = folder;
        final Prefs prefs = new Prefs(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                VariableStars.Session s = null;
                VariableStars.Watch night = null;
                Bitmap curve = null, pairs = null, diary = null;
                String next = "";
                List<VariableStars.DiaryEntry> entries = null;
                try {
                    // no session named (from the Sky Hunt): the one measured last
                    File dir = named.isEmpty() ? VariableWatch.latest(app) : new File(SessionController.sessionsRoot(app), named);
                    if (dir != null) s = VariableWatch.load(dir);
                    night = s == null ? null : VariableWatch.algolNight(app, dir, s);
                    if (night != null) curve = VariableWatch.chart(night, WIDTH);
                    pairs = pairs();
                    entries = VariableWatch.diary(app);
                    if (!VariableStars.nights(entries, VariableStars.BETELGEUSE).isEmpty()) diary = VariableWatch.diaryChart(entries, WIDTH);
                    Locator.Place p = Locator.best(app, prefs);
                    if (p != null) {
                        VariableStars.Dimming d = VariableStars.next(p.latDeg, p.lonDeg, System.currentTimeMillis(), TimeZone.getDefault(), 30);
                        if (d != null) next = d.line;
                    }
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "demon star", e);
                }
                final VariableStars.Session fs = s;
                final VariableStars.Watch fn = night;
                final Bitmap fc = curve, fp = pairs, fd = diary;
                final String fx = next;
                final List<VariableStars.DiaryEntry> fe = entries;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gone) return;
                        show(fs, fn, fc, fp, fd, fe, fx);
                    }
                });
            }
        }, "demon-star").start();
    }

    private void show(VariableStars.Session s, VariableStars.Watch night, Bitmap curve, Bitmap pairs, Bitmap diary,
                      List<VariableStars.DiaryEntry> entries, String next) {
        status.setVisibility(View.GONE);
        // Algol
        LinearLayout a = card();
        a.addView(kicker("ALGOL, THE DEMON STAR"));
        if (night != null && curve != null) {
            a.addView(image(curve), gap(8));
            a.addView(text(night.line, 15, WHITE, false), gap(8));
            a.addView(text(String.format(Locale.US, "From %d short photos (%d left out under cloud), measured against %d steady stars nearby%s.",
                    night.used, night.cloudy, night.comps, night.compNames.isEmpty() ? "" : " (" + night.compNames + ")"), 13, GREY, false), gap(6));
        } else {
            VariableStars.Watch w = s == null ? null : s.get(VariableStars.ALGOL);
            a.addView(text(w != null && !w.line.isEmpty() ? w.line : s != null ? "Algol wasn't in this session's picture."
                    : "Algol, in Perseus, dims from magnitude 2.1 to 3.4 for a few hours every 2 days, 20 hours and 49 minutes.", 15, WHITE, false), gap(6));
        }
        if (!next.isEmpty()) a.addView(text("Next: " + next, 14, GOLD, false), gap(8));
        if (pairs != null) {
            a.addView(image(pairs), gap(10));
            a.addView(text("Why it dims: Algol is two stars going round each other. Every 2 days 21 hours the big dim orange one passes in "
                    + "front of the small bright blue-white one, and for a few hours Algol fades to about a third of its usual light. Goodricke, "
                    + "a deaf 18-year-old, timed it in 1783 and guessed why.", 13, GREY, false), gap(6));
        }
        col.addView(a, gap(12));
        // Betelgeuse
        LinearLayout b = card();
        b.addView(kicker("BETELGEUSE'S WINTER DIARY"));
        VariableStars.Watch bw = s == null ? null : s.get(VariableStars.BETELGEUSE);
        if (bw != null && !bw.line.isEmpty()) b.addView(text(bw.line, 15, WHITE, false), gap(6));
        int nights = entries == null ? 0 : VariableStars.nights(entries, VariableStars.BETELGEUSE).size();
        if (diary != null) b.addView(image(diary), gap(8));
        b.addView(text(nights == 0 ? "No nights yet: any session with Orion in the picture adds one."
                : nights + (nights == 1 ? " night" : " nights") + " so far. Orion's red shoulder swells and shrinks by itself, over months.", 13, GREY, false), gap(6));
        if (entries != null && !entries.isEmpty()) {
            final String csv = VariableStars.diaryCsv(entries, TimeZone.getDefault());
            Button share = button("Share the diary as a table");
            share.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Variable star diary")
                            .putExtra(Intent.EXTRA_TEXT, csv);
                    startActivity(Intent.createChooser(i, "Share the diary"));
                }
            });
            b.addView(share, gap(8));
        }
        col.addView(b, gap(12));
        // T CrB
        LinearLayout t = card();
        t.addView(kicker("THE BLAZE STAR"));
        VariableStars.Watch tw = s == null ? null : s.get(VariableStars.T_CRB);
        t.addView(text(tw != null && !tw.line.isEmpty() ? tw.line : "T Coronae Borealis, between Arcturus and Vega, is about magnitude 10, "
                + "far too faint to see, and is due to flare up to about 2 for a week, as it did in 1866 and 1946. Any session with "
                + "the Northern Crown in the picture checks it.", 15, tw != null && tw.nova ? GOLD : WHITE, tw != null && tw.nova), gap(6));
        col.addView(t, gap(12));
        // the night's cards
        List<String> cards = VariableStars.cardsEarned(s, night);
        if (!cards.isEmpty()) {
            StringBuilder sb = new StringBuilder("Sky Hunt: ");
            for (int k = 0; k < cards.size(); k++) {
                if (k > 0) sb.append(" · ");
                for (String[] c : VariableStars.CARDS) if (c[0].equals(cards.get(k))) sb.append(c[1]);
            }
            col.addView(text(sb.toString(), 14, GOLD, true), gap(12));
        }
        col.addView(text("How it's measured: the phone takes a short photo now and then through the night, short enough that bright stars "
                + "aren't burnt white. In each one the app measures each star's light against steady stars near it, which the air and any "
                + "haze dim just as much, so only the star's own change is left. Algol's faintest moment is where its dip looks the same "
                + "on both sides, the way astronomers have timed eclipses since 1956.", 13, DIM, false), gap(16));
    }

    /** Algol's two stars at five moments of an eclipse, from 3 hours before the middle to 3 hours after. */
    private static Bitmap pairs() {
        int w = WIDTH, h = 260;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.BLACK);
        CanvasPainter p = new CanvasPainter(b);
        String[] words = {"3 hours before", "1½ before", "faintest", "1½ after", "3 hours after"};
        for (int k = 0; k < 5; k++) {
            float cx = w * (k + 0.5f) / 5f;
            LightCurve.paintPair(p, cx, 105, 150, (k - 2) * 1.5);
            float tw = p.width(words[k], 26, k == 2);
            p.text(words[k], cx - tw / 2, 236, 26, k == 2, k == 2 ? GOLD : GREY);
        }
        return b;
    }

    // ------------------------------------------------------------------------------------------------
    // the result screen's card

    /** A card for the result screen: the session's Demon Star line and a way in. Night colours, as the result's. */
    static View resultCard(final Activity a, final String folder, int red, int redDim) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        float d = a.getResources().getDisplayMetrics().density;
        l.setPadding(Math.round(14 * d), Math.round(12 * d), Math.round(14 * d), Math.round(12 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF140404);
        g.setStroke(Math.max(1, Math.round(d)), 0xFF3A0E0C);
        g.setCornerRadius(12 * d);
        l.setBackground(g);
        TextView t = new TextView(a);
        t.setText("The Demon Star");
        t.setTextSize(17);
        t.setTextColor(red);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        l.addView(t);
        VariableStars.Session s = VariableWatch.load(new File(SessionController.sessionsRoot(a), folder));
        StringBuilder sb = new StringBuilder();
        if (s != null) {
            for (VariableStars.Watch w : s.watches) {
                if (w.line.isEmpty()) continue;
                if (sb.length() > 0) sb.append("\n");
                sb.append(w.line);
            }
        }
        TextView line = new TextView(a);
        line.setText(sb.length() > 0 ? sb.toString() : "Variable stars measured in this session's frames.");
        line.setTextSize(14);
        line.setTextColor(redDim);
        line.setMaxLines(6);
        l.addView(line);
        Button open = new Button(a);
        open.setText("See the light curve");
        open.setAllCaps(false);
        open.setTextColor(red);
        // (3.11 robot fix) as the result's other buttons: Android's own grey button glared on the red night screen
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(14 * d);
        bg.setColor(MainActivity.RED_DARK);
        bg.setStroke(Math.max(1, Math.round(d)), redDim);
        open.setBackground(bg);
        open.setStateListAnimator(null);
        open.setTextSize(16);
        open.setPadding(Math.round(12 * d), Math.round(12 * d), Math.round(12 * d), Math.round(12 * d));
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, folder);
            }
        });
        l.addView(open);
        return l;
    }

    // ------------------------------------------------------------------------------------------------
    // the look (the night screens' gold on black, as the shower picture's)

    private ImageView image(Bitmap b) {
        ImageView v = new ImageView(this);
        v.setImageBitmap(b);
        v.setAdjustViewBounds(true);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private TextView kicker(String s) {
        TextView t = text(s, 13, GOLD, true);
        t.setLetterSpacing(0.1f);
        return t;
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
        g.setCornerRadius(dp(12));
        l.setBackground(g);
        return l;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{0xFF546E7A, GOLD}));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(CARD);
        g.setStroke(dp(1), LINE);
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(top);
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** The night's plan for an eclipse (3.11, from the Tonight card): its sessions added to tonight's plan; what was done, in words. */
    static String plan(Context c, Locator.Place place, Tonight t, VariableStars.Dimming d) {
        long now = now(); // (3.11 robot seam) the phone's clock
        if (place == null || t == null || d == null) return "Allow location first: the eclipse's times come from where you are";
        String night = Plans.planningNight(now, t, TimeZone.getDefault());
        com.brandon.nightsky.processing.NightPlan p = Plans.forNight(c, night, place, now);
        if (p.armed) return "Tonight's plan is armed already";
        List<com.brandon.nightsky.processing.NightPlan.Item> items = VariableStars.plan(d, now);
        if (items.isEmpty()) return "There's not enough of the eclipse left tonight to plan it";
        // (3.11 robot fix) tapped again: a session the plan has already isn't added a second time, nor one that would run
        // over a session already planned (tapped again once the window has opened, the eclipse's sessions start later;
        // and any session in the eclipse's hours measures Algol: the phone can't take two at once)
        List<com.brandon.nightsky.processing.NightPlan.Item> fresh = new java.util.ArrayList<com.brandon.nightsky.processing.NightPlan.Item>();
        for (com.brandon.nightsky.processing.NightPlan.Item it : items) {
            boolean there = false;
            long s = it.clockMs, e = it.clockMs + it.durationSec * 1000L;
            for (com.brandon.nightsky.processing.NightPlan.Item o : p.items) {
                there |= o.rule == it.rule && o.clockMs == it.clockMs && o.durationSec == it.durationSec;
                // only a session still to come or running holds its time (one given up for cloud can be planned again)
                if (o.state != com.brandon.nightsky.processing.NightPlan.State.PLANNED && o.state != com.brandon.nightsky.processing.NightPlan.State.WAITING
                        && o.state != com.brandon.nightsky.processing.NightPlan.State.RUNNING) continue;
                long os = o.rule == com.brandon.nightsky.processing.NightPlan.Rule.CLOCK ? o.clockMs : o.startMs;
                if (os <= 0) continue;
                long oe = o.endMs > os ? o.endMs : os + o.durationSec * 1000L;
                there |= os < e && s < oe;
            }
            if (!there) fresh.add(it);
        }
        if (fresh.isEmpty()) return "Algol's eclipse is in tonight's plan already";
        items = fresh;
        for (com.brandon.nightsky.processing.NightPlan.Item it : items) p.add(it);
        p.note(now, String.format(Locale.US, "Algol's eclipse planned: %d %s, faintest at %s", items.size(), items.size() == 1 ? "session" : "sessions",
                com.brandon.nightsky.processing.Tonight.clock(d.minMs, TimeZone.getDefault())));
        p.resolve(t, now);
        Plans.save(c, p);
        Plans.remindToArm(c, p, t, now);
        return "Algol's eclipse planned: " + items.size() + (items.size() == 1 ? " session" : " sessions")
                + ". Phone screen-down and plugged in, then arm the plan.";
    }
}
