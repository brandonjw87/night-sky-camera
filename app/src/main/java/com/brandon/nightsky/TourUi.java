package com.brandon.nightsky;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tour;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Star-hop tours (3.11) on the Sky Window. A Tours chip after Find lists the tours up now (and when the others will be);
 * a tour's card sits over the caption: what to find, said by the voice and written out, the last find's fact above it.
 * Each step's target is Find's target, so Find's arrow and ring lead to it; the hop from the last star is drawn on the
 * sky as a dashed line with an arrowhead, and the middle held on the target for a second finds it: a buzz, the voice
 * says what it is and where next. Steps that can't be seen (too low, or the sky too bright) are skipped and why is said.
 * A finished tour catches its Sky Hunt card (not in time travel: that's practice). The voice can be turned off; it's
 * quiet while the camera takes a long exposure. The tours' sums are {@link Tour}'s; the words are tours.json's.
 * <p>
 * It joins the window from {@link SkyWindowActivity}'s build with {@link #attach}: its own views and a drawing on the
 * window's overlay, no touch listener on the window (Meteor Watch's).
 */
final class TourUi {
    static final String PREFS = "sky_tours";
    static final int GOLD = SkyWindowActivity.GOLD, WHITE = SkyWindowActivity.WHITE, GREY = SkyWindowActivity.GREY, GREEN = SkyWindowActivity.GREEN,
            CARD = SkyWindowActivity.CARD, LINE = SkyWindowActivity.LINE;
    /** What the card shows: nothing, the tours, a step, the end. */
    static final int CLOSED = 0, LIST = 1, STEP = 2, DONE = 3;

    final SkyWindowActivity a;
    final SharedPreferences prefs;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();
    Sounds voice;
    boolean voiceOn;

    /** The tours as written (null until read), and those on the list with how they stand now. */
    List<Tour> tours;
    final List<Tour> listed = new ArrayList<Tour>();
    final List<Tour.Status> standing = new ArrayList<Tour.Status>();
    boolean listing;

    int mode = CLOSED;
    /** The tour going on; paused while Find is on something else; begun in time travel (practice: no card). */
    Tour.Run run;
    boolean paused, practice;
    /** The step's words, the last find's words, the last said (for Say it again). */
    String stepWords = "", gotWords = "", said = "";
    /** A find being made (the second held), so it's made once. */
    boolean finding;

    Button chip, bVoice, bClose, b1, b2;
    LinearLayout box, list, buttons;
    TextView title, got, words, hint;
    OnBackInvokedCallback backCb;
    // (3.11 robot fix) made in the constructor once a is set: as a field initialiser it ran first, with a still null,
    // and the Sky Window crashed as it opened
    final Hops hops;

    private TourUi(SkyWindowActivity a) {
        this.a = a;
        hops = new Hops();
        prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        voiceOn = prefs.getBoolean("voice", true);
    }

    /** Puts the tours on the Sky Window (from its build, once its views are made). */
    static TourUi attach(SkyWindowActivity a) {
        TourUi u = new TourUi(a);
        u.build();
        a.registerActivityLifecycleCallbacks(u.life);
        a.window.getOverlay().add(u.hops);
        return u;
    }

    // ------------------------------------------------------------------------------------------------
    // the views

    private void build() {
        // the chip, after Find in the bottom's row
        chip = chip("Tours", false);
        chip.setContentDescription("Star-hop tours: a voice takes you from star to star");
        chip.setPadding(a.dp(6), a.dp(8), a.dp(6), a.dp(8));
        chip.setMaxLines(1);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == STEP) return;
                if (mode == LIST || mode == DONE) close();
                else openList();
            }
        });
        ViewGroup bar = (ViewGroup) a.bFind.getParent();
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = a.dp(2);
        clp.rightMargin = a.dp(2);
        bar.addView(chip, bar.indexOfChild(a.bFind) + 1, clp);

        // the card, over the caption
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(a.dp(1), LINE);
        g.setCornerRadius(a.dp(14));
        box.setBackground(g);
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        title = text("Star-hop tours", 18, GOLD, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bVoice = chip("Voice", voiceOn);
        bVoice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setVoice(!voiceOn);
            }
        });
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = a.dp(6);
        head.addView(bVoice, vlp);
        bClose = chip("Close", false);
        bClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == STEP) end();
                else close();
            }
        });
        head.addView(bClose, vlp);
        box.addView(head);
        got = text("", 14, GOLD, false);
        box.addView(got, gap(6));
        words = text("", 16, WHITE, true);
        box.addView(words, gap(6));
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list, gap(4));
        hint = text("", 13, GREY, false);
        box.addView(hint, gap(6));
        buttons = new LinearLayout(a);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        b1 = chip("", false);
        b2 = chip("", false);
        buttons.addView(b1, weight());
        buttons.addView(b2, weight());
        box.addView(buttons, gap(8));
        b1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == STEP && paused) resume();
                else if (mode == STEP) sayAgain();
                else if (mode == DONE) openList();
            }
        });
        b2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == STEP && paused) end();
                else if (mode == STEP) skip();
                else close();
            }
        });
        box.setVisibility(View.GONE);
        a.bottomBar.addView(box, 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // the window's own panels come first: the card steps aside while Find's list or In view is open
        a.overlay.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                layoutMine();
            }
        });
        a.window.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                hops.setBounds(0, 0, r - l, b - t);
            }
        });
    }

    void layoutMine() {
        // and while a thing's card is open (a tap on the sky), so the sky isn't hidden: the tour goes on under it
        boolean other = shows(a.findBox) || shows(a.inViewBox) || shows(a.cardBox);
        show(box, mode != CLOSED && !other);
    }

    static boolean shows(View v) {
        return v != null && v.getVisibility() == View.VISIBLE;
    }

    static void show(View v, boolean on) {
        int want = on ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != want) v.setVisibility(want);
    }

    /** The card as the mode has it. */
    void fill() {
        chipStyle(chip, mode != CLOSED);
        bClose.setText(mode == STEP ? "End" : "Close");
        list.removeAllViews();
        Tour.Run r = run;
        if (mode == LIST) {
            title.setText("Star-hop tours");
            setText(got, "");
            setText(words, "A voice takes you from star to star. Hold the phone up, follow the dashed line, and hold the middle on each star.");
            words.setTypeface(Typeface.DEFAULT);
            words.setTextSize(14);
            fillList();
            show(buttons, false);
        } else if (mode == STEP && r != null) {
            int n = r.tour.steps.size();
            title.setText(String.format(Locale.US, "%s · %d of %d", r.tour.title, Math.min(r.at + 1, n), n));
            setText(got, gotWords);
            setText(words, stepWords);
            words.setTypeface(Typeface.DEFAULT_BOLD);
            words.setTextSize(16);
            Tour.Step st = r.step();
            if (paused) {
                SkyWindow.Item t = a.target;
                setText(hint, "Paused while you find " + (t != null ? t.name : "something else") + ".");
                b1.setText("Back to the tour");
                b2.setText("End it");
            } else {
                setText(hint, (st != null && st.sizeDeg >= 5 ? "Hold the middle anywhere on it for a second" : "Hold the middle on it for a second")
                        + (practice ? " · practice: time travel" : ""));
                b1.setText("Say it again");
                b2.setText("Skip this one");
            }
            show(b1, paused || voiceOn);
            show(buttons, true);
        } else if (mode == DONE && r != null) {
            title.setText(r.tour.title + ": done!");
            setText(got, gotWords);
            setText(words, stepWords);
            words.setTypeface(Typeface.DEFAULT_BOLD);
            words.setTextSize(16);
            b1.setText("More tours");
            b2.setText("Close");
            show(b1, true);
            show(buttons, true);
        }
        layoutMine();
    }

    /** The tours that can be done, up now first, then by when; or what's being worked out. */
    void fillList() {
        if (listing || tours == null) {
            setText(hint, "Looking at tonight's sky...");
            return;
        }
        if (listed.isEmpty()) {
            setText(hint, a.sky == null ? "The sky's still being worked out: try again in a moment." : "No tours to take from here this month.");
            return;
        }
        setText(hint, "Times are when most of a tour's stars are up in a dark enough sky.");
        for (int i = 0; i < listed.size(); i++) {
            final Tour t = listed.get(i);
            Tour.Status st = standing.get(i);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(a.dp(10), a.dp(8), a.dp(10), a.dp(8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xB0000000);
            g.setStroke(a.dp(st.now ? 2 : 1), st.now ? GOLD : LINE);
            g.setCornerRadius(a.dp(12));
            row.setBackground(g);
            LinearLayout top = new LinearLayout(a);
            top.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = text(t.title, 16, st.now ? GOLD : WHITE, true);
            top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            int stops = t.steps.size();
            top.addView(text(st.words + (stops > 0 ? " · " + stops + (stops == 1 ? " stop" : " stops") : ""), 13, st.now ? GREEN : GREY, st.now));
            row.addView(top);
            if (!t.intro.isEmpty()) row.addView(text(t.intro, 13, GREY, false), gap(2));
            row.setClickable(true);
            row.setContentDescription(t.title + ", " + st.words);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    start(t);
                }
            });
            list.addView(row, gap(i == 0 ? 2 : 6));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the list

    void openList() {
        if (voiceOn && voice == null) voice = new Sounds(a, true); // its voice takes a moment to wake: by the first step it has
        mode = LIST;
        run = null;
        backOn(true);
        if (a.findBox != null) a.findBox.setVisibility(View.GONE);
        a.closeInView();
        listing = true;
        fill();
        final SkyWindow.Sky s = a.sky;
        final SkyWindow.Catalogue c = a.catalogue;
        final TimeZone tz = TimeZone.getDefault();
        final List<Tour> written = tours;
        try {
            io.execute(new Runnable() {
                @Override
                public void run() {
                    final List<Tour> all = written != null ? written : Tour.parse(readAsset("tours.json"));
                    final List<Tour> show = new ArrayList<Tour>();
                    final List<Tour.Status> how = new ArrayList<Tour.Status>();
                    if (s != null) {
                        Calendar cal = Calendar.getInstance(tz, Locale.US);
                        cal.setTimeInMillis(s.utcMs);
                        int month = cal.get(Calendar.MONTH) + 1;
                        final List<Object[]> rows = new ArrayList<Object[]>();
                        for (Tour t : all) {
                            Tour tt;
                            Tour.Status st;
                            try {
                                tt = t.tonight(s, tz);
                                st = Tour.status(tt, s, c, tz);
                            } catch (RuntimeException e) {
                                continue;
                            }
                            if (!st.now && !t.inSeason(month)) continue;
                            if (tt.steps.isEmpty()) continue;
                            rows.add(new Object[]{tt, st});
                        }
                        Collections.sort(rows, new Comparator<Object[]>() {
                            @Override
                            public int compare(Object[] x, Object[] y) {
                                Tour.Status p = (Tour.Status) x[1], q = (Tour.Status) y[1];
                                if (p.now != q.now) return p.now ? -1 : 1;
                                long pf = p.fromMs > 0 ? p.fromMs : Long.MAX_VALUE, qf = q.fromMs > 0 ? q.fromMs : Long.MAX_VALUE;
                                return Long.compare(pf, qf);
                            }
                        });
                        for (Object[] o : rows) {
                            show.add((Tour) o[0]);
                            how.add((Tour.Status) o[1]);
                        }
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            tours = all;
                            listed.clear();
                            listed.addAll(show);
                            standing.clear();
                            standing.addAll(how);
                            listing = false;
                            if (mode == LIST) fill();
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            listing = false;
        }
    }

    String readAsset(String name) {
        try {
            InputStream in = a.getAssets().open(name);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    void close() {
        if (mode == STEP) return;
        mode = CLOSED;
        run = null;
        backOn(false);
        fill();
    }

    // ------------------------------------------------------------------------------------------------
    // a tour

    void start(Tour t) {
        SkyWindow.Sky s = a.sky;
        if (s == null) return;
        run = new Tour.Run(t);
        practice = a.offsetMs != 0;
        paused = false;
        finding = false;
        mode = STEP;
        backOn(false);
        String skipped = run.next(s, a.catalogue, TimeZone.getDefault());
        gotWords = "";
        if (run.over()) {
            finish(t.intro, skipped);
            return;
        }
        step(join(t.intro, skipped));
    }

    /** On to the step the run is at: Find on its target, its words written and said ({@code before} them). */
    void step(String before) {
        Tour.Run r = run;
        SkyWindow.Sky s = a.sky;
        Tour.Step st = r != null ? r.step() : null;
        if (st == null || s == null) return;
        SkyWindow.Catalogue c = a.catalogue;
        SkyWindow.Item to = Tour.item(s, c, st.target), from = st.from.isEmpty() ? null : Tour.item(s, c, st.from);
        Tour.Hop h = from != null ? Tour.hop(from, to, a.lastView) : null;
        stepWords = Tour.sayFor(st, r.tour, to, h, c);
        aim(to);
        speak(join(before, stepWords));
        fill();
    }

    /** Find's target: the tour's (Find's arrow, its ring; its own buzz left to the tour's). */
    void aim(SkyWindow.Item to) {
        a.target = to;
        a.gotTarget = true;
        a.window.invalidate();
    }

    /** The middle held on the target a second: found. */
    void found() {
        finding = false;
        Tour.Run r = run;
        SkyWindow.Sky s = a.sky;
        if (r == null || mode != STEP || paused || r.step() == null || s == null) return;
        Tour.Step st = r.step();
        SkyWindow.Catalogue c = a.catalogue;
        SkyWindow.Item it = Tour.item(s, c, st.target);
        String g = Tour.words(st.got, r.tour, it, null, c);
        r.foundIt();
        if (!exposing()) a.window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        String skipped = r.next(s, c, TimeZone.getDefault());
        gotWords = g;
        if (r.over()) finish(g, skipped);
        else step(join(g, skipped));
    }

    void skip() {
        Tour.Run r = run;
        SkyWindow.Sky s = a.sky;
        if (r == null || r.step() == null || s == null) return;
        Tour.Step st = r.step();
        SkyWindow.Item it = Tour.item(s, a.catalogue, st.target);
        r.skipThis((it != null ? Tour.spoken(it) : st.target) + ": skipped");
        String skipped = r.next(s, a.catalogue, TimeZone.getDefault());
        gotWords = "";
        if (r.over()) finish("Skipped.", skipped);
        else step(join("Skipped.", skipped));
    }

    void sayAgain() {
        speak(stepWords);
    }

    /** The tour's end: what was found, what was skipped and why, and its card if it's earned. */
    void finish(String before, String skipped) {
        Tour.Run r = run;
        if (r == null) return;
        mode = DONE;
        letGo();
        int n = r.tour.steps.size();
        String end = r.found == 0 ? "Nothing on this tour could be found just now." : r.found == n ? "That's the whole tour: you found all " + n + "!"
                : "That's the end of the tour: you found " + r.found + " of " + n + ".";
        stepWords = end;
        StringBuilder more = new StringBuilder();
        for (String why : r.skipped) more.append(more.length() > 0 ? "\n" : "").append("Skipped ").append(why).append('.');
        boolean earned = r.earned();
        if (earned && (practice || a.offsetMs != 0)) {
            more.append(more.length() > 0 ? "\n" : "").append("A practice tour in time travel: take it under the real sky for its Sky Hunt card.");
        } else if (earned) {
            if (catchCard(r.tour)) more.append(more.length() > 0 ? "\n" : "").append("Its card is in your Sky Hunt collection.");
        } else if (r.found > 0) {
            more.append(more.length() > 0 ? "\n" : "").append("Find half a tour or more for its Sky Hunt card.");
        }
        setText(hint, more.toString());
        backOn(true);
        speak(join(join(before, skipped), end));
        fill();
        setText(hint, more.toString());
    }

    /** The tour's Sky Hunt card caught, as a catch in the window is (its snapshot, banner and sound). */
    boolean catchCard(Tour t) {
        SkyHunt h = a.hunt;
        SkyHunt.Deck d = a.deck;
        SkyHunt.Card card = d != null ? d.get(t.cardId()) : null;
        if (h == null || card == null) return false;
        SkyHunt.Aim aim = new SkyHunt.Aim();
        aim.card = card;
        aim.fresh = !h.has(card.id);
        a.catchIt(aim, a.locked());
        return true;
    }

    /** Ended before its end (End). */
    void end() {
        Tour.Run r = run;
        if (r == null || mode != STEP) return;
        finish("", "");
    }

    void resume() {
        Tour.Run r = run;
        if (r == null || r.step() == null || a.sky == null) return;
        paused = false;
        step("");
    }

    /** Find let go of the tour's target (when it's still on it: the step's, or the one just found). */
    void letGo() {
        Tour.Run r = run;
        SkyWindow.Item t = a.target;
        if (r == null || t == null) return;
        int n = r.tour.steps.size();
        for (int i = Math.max(0, r.at - 1); i <= Math.min(r.at, n - 1); i++) {
            if (same(t, r.tour.steps.get(i).target)) {
                a.setTarget(null);
                return;
            }
        }
    }

    static boolean same(SkyWindow.Item t, String name) {
        return t != null && name != null && (t.name.equalsIgnoreCase(name) || bare(t.name).equals(bare(name)));
    }

    static String bare(String n) {
        return n.toLowerCase(Locale.US).replace("the ", "").trim();
    }

    // ------------------------------------------------------------------------------------------------
    // the voice

    void speak(String text) {
        said = text == null ? "" : text.trim();
        if (said.isEmpty() || !voiceOn || exposing()) return;
        if (voice == null) voice = new Sounds(a, true);
        voice.say(said, null);
    }

    void setVoice(boolean on) {
        voiceOn = on;
        prefs.edit().putBoolean("voice", on).apply();
        chipStyle(bVoice, on);
        if (on && voice == null) voice = new Sounds(a, true);
        if (voice != null) voice.setMuted(!on);
        fill();
    }

    /** The camera taking a long exposure (a session steadying, focusing, counting down or shooting): no voice, no buzz. */
    static boolean exposing() {
        try {
            CaptureService svc = CaptureService.instance;
            SessionController.Status s = svc != null ? svc.controller().status() : null;
            if (s == null) return false;
            int o = s.phase.ordinal();
            return o >= SessionController.Phase.STEADY.ordinal() && o <= SessionController.Phase.CAPTURING.ordinal();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the screen's life

    final Application.ActivityLifecycleCallbacks life = new Application.ActivityLifecycleCallbacks() {
        @Override
        public void onActivityCreated(Activity x, Bundle b) {}

        @Override
        public void onActivityStarted(Activity x) {}

        @Override
        public void onActivityResumed(Activity x) {
            if (voice != null) voice.setMuted(!voiceOn);
        }

        @Override
        public void onActivityPaused(Activity x) {
            if (voice != null) voice.setMuted(true);
        }

        @Override
        public void onActivityStopped(Activity x) {}

        @Override
        public void onActivitySaveInstanceState(Activity x, Bundle b) {}

        @Override
        public void onActivityDestroyed(Activity x) {
            main.removeCallbacksAndMessages(null);
            io.shutdownNow();
            if (voice != null) voice.release();
            voice = null;
        }
    };

    void backOn(boolean on) {
        if (on && backCb == null) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    close();
                }
            };
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCb = cb;
        } else if (!on && backCb != null) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCb);
            backCb = null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // on the sky: the hop, and the second held

    final class Hops extends Drawable {
        final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG), head = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                start = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path(), arrow = new Path();
        final double[] p = new double[2];
        final RectF oval = new RectF();
        final float period;

        Hops() {
            period = a.dp(17);
            dash.setStyle(Paint.Style.STROKE);
            dash.setStrokeWidth(a.dp(2.5f));
            dash.setStrokeCap(Paint.Cap.ROUND);
            dash.setColor(GOLD);
            dash.setShadowLayer(a.dp(2), 0, 0, 0xFF000000);
            head.setStyle(Paint.Style.FILL);
            head.setColor(GOLD);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(a.dp(4));
            ring.setStrokeCap(Paint.Cap.ROUND);
            ring.setColor(GOLD);
            start.setStyle(Paint.Style.STROKE);
            start.setStrokeWidth(a.dp(2));
            start.setColor(0xC0FFD54F);
        }

        @Override
        public void draw(Canvas c) {
            Tour.Run r = run;
            if (r == null || mode != STEP || paused || a.snapping) return;
            Tour.Step st = r.step();
            SkyWindow.View v = a.lastView;
            SkyWindow.Sky s = a.sky;
            Locator.Place pl = a.place;
            if (st == null || v == null || s == null || pl == null) return;
            SkyWindow.Item t = a.target;
            if (t == null) {
                // Find let go of it: it's the tour's to keep
                SkyWindow.Item it = Tour.item(s, a.catalogue, st.target);
                if (it != null) {
                    a.target = it;
                    a.gotTarget = true;
                    a.window.invalidate();
                }
                return;
            }
            if (!same(t, st.target)) {
                // Find is on something else (chosen from its list, or a card's Find it): the tour waits
                paused = true;
                r.hold(false, 0);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        fill();
                    }
                });
                return;
            }
            // the tour buzzes when the second's held, not Find at the first touch
            a.gotTarget = true;
            long utc = a.now() + a.offsetMs, up = SystemClock.uptimeMillis();
            double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(utc), pl.latDeg * Astro.DEG, pl.lonDeg * Astro.DEG);
            double[] te = a.window.targetEnu != null ? a.window.targetEnu : enuOf(t, toEnu);
            if (te == null) return;
            if (st.line && !st.from.isEmpty()) {
                SkyWindow.Item f = Tour.item(s, a.catalogue, st.from);
                double[] fe = f != null ? enuOf(f, toEnu) : null;
                if (fe != null) hop(c, v, fe, te, up);
            }
            SkyWindow.Guide g = SkyWindow.guide(v, t, te, Tour.gotDeg(st.sizeDeg));
            boolean done = r.hold(g.got, up);
            double held = r.held(up);
            if (g.got && g.onScreen && held > 0) {
                float R = a.dp(38);
                oval.set((float) g.x - R, (float) g.y - R, (float) g.x + R, (float) g.y + R);
                c.drawArc(oval, -90, (float) (360 * held), false, ring);
            }
            if (done && !finding) {
                finding = true;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        found();
                    }
                });
            }
        }

        /** The hop: a dashed line along the sky from the last star to the target, moving toward it, an arrowhead at its end. */
        void hop(Canvas c, SkyWindow.View v, double[] fe, double[] te, long up) {
            double[][] pts = Tour.arc(fe, te, Tour.ARC_POINTS);
            path.reset();
            boolean pen = false;
            int n = 0;
            float lx = 0, ly = 0, px = 0, py = 0;
            boolean endOn = false;
            for (int k = 0; k < pts.length; k++) {
                boolean on = v.project(pts[k], p) && Math.abs(p[0]) < 1e5 && Math.abs(p[1]) < 1e5;
                if (!on) {
                    pen = false;
                    continue;
                }
                float x = (float) p[0], y = (float) p[1];
                if (pen) path.lineTo(x, y);
                else path.moveTo(x, y);
                if (pen) {
                    px = lx;
                    py = ly;
                    n++;
                }
                pen = true;
                lx = x;
                ly = y;
                endOn = k == pts.length - 1 && n > 0;
            }
            float phase = period - (up % 1000) / 1000f * period;
            dash.setPathEffect(new DashPathEffect(new float[]{a.dp(10), a.dp(7)}, phase));
            c.drawPath(path, dash);
            if (v.project(fe, p) && v.onScreen(p[0], p[1], a.dp(20))) c.drawCircle((float) p[0], (float) p[1], a.dp(16), start);
            if (endOn) {
                double dx = lx - px, dy = ly - py, L = Math.hypot(dx, dy);
                if (L > 1e-3) {
                    float ux = (float) (dx / L), uy = (float) (dy / L);
                    // the head stops short of Find's ring round the target
                    float tx = lx - ux * a.dp(30), ty = ly - uy * a.dp(30), back = a.dp(16), wide = a.dp(9);
                    arrow.reset();
                    arrow.moveTo(tx, ty);
                    arrow.lineTo(tx - ux * back - uy * wide, ty - uy * back + ux * wide);
                    arrow.lineTo(tx - ux * back + uy * wide, ty - uy * back - ux * wide);
                    arrow.close();
                    c.drawPath(arrow, head);
                }
            }
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter cf) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Where an item is now (east-north-up): from its J2000 direction when it has one, else as placed. */
    static double[] enuOf(SkyWindow.Item it, double[] toEnu) {
        if (it.dir == null) return it.enu;
        double[] e = new double[3];
        Rot.apply(toEnu, it.dir[0], it.dir[1], it.dir[2], e);
        return e;
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers (the window's own are its own)

    static String join(String x, String y) {
        x = x == null ? "" : x.trim();
        y = y == null ? "" : y.trim();
        return x.isEmpty() ? y : y.isEmpty() ? x : x + " " + y;
    }

    static void setText(TextView t, String s) {
        if (!s.contentEquals(t.getText())) t.setText(s);
        show(t, !s.isEmpty());
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(a.dp(3), 0, a.dp(1), 0xFF000000);
        return t;
    }

    Button chip(String s, boolean on) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        chipStyle(b, on);
        return b;
    }

    void chipStyle(Button b, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(on ? 0xE03E2F00 : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), on ? GOLD : LINE);
        b.setBackground(g);
        b.setTextColor(on ? GOLD : GREY);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(topDp);
        return lp;
    }

    LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = a.dp(3);
        lp.rightMargin = a.dp(3);
        return lp;
    }
}
