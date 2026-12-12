package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageManager;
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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Events;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.NightGuide;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tonight;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Time travel to any date, and Coming up (3.12). Under the Time slider (which slides 12 hours either way) a row of
 * three: <b>◀ Day</b> and <b>Day ▶</b> step the window's clock a day (hold one for a month), and <b>Coming up</b> lists
 * what the sky does in the next ten weeks from here ({@link Events}): planets opposite the Sun or turning back, Mercury
 * and Venus farthest from the Sun, the Moon by a planet or a bright star, eclipses, meteor showers, Algol's dimmings,
 * comets. Each has <b>Show me</b>, which sets the window's clock to the moment to look and turns you there with Find's
 * arrow, and <b>Remind me</b>, a notification that afternoon (the meteor showers' own reminder for a shower). A
 * reminder's tap opens the window at its moment ({@link #EXTRA_SHOW_AT}).
 */
final class TimeTravelUi {
    /** A reminder's moment to look (Unix ms): the window opens there. */
    static final String EXTRA_SHOW_AT = "showAt";
    static final long DAY = 86_400_000L, MIN = 60_000L, HOUR = 3_600_000L;
    /** Coming up looks this many days ahead. */
    static final int AHEAD_DAYS = 70;
    private static final int REQ_NOTIFY = 36;

    final SkyWindowActivity a;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();
    Button dayBack, dayOn, coming;
    LinearLayout panel, list;
    TextView panelSub;
    OnBackInvokedCallback backCb;
    /** The list shown, and a count so a list that arrives late for an older ask is dropped. */
    List<Events.Event> events = new ArrayList<Events.Event>();
    int asks;

    private TimeTravelUi(SkyWindowActivity a) {
        this.a = a;
    }

    /** Puts the day steps and Coming up on the Sky Window (from its build, once its views are made). */
    static TimeTravelUi attach(SkyWindowActivity a) {
        TimeTravelUi u = new TimeTravelUi(a);
        u.build();
        a.registerActivityLifecycleCallbacks(u.life);
        u.onIntent(a.getIntent());
        return u;
    }

    // ------------------------------------------------------------------------------------------------
    // the day steps

    private void build() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        dayBack = chip(a, "◀ Day");
        dayBack.setContentDescription("A day back; hold for a month back");
        coming = chip(a, "Coming up");
        coming.setContentDescription("Coming up: what the sky does in the next ten weeks, each with Show me");
        dayOn = chip(a, "Day ▶");
        dayOn.setContentDescription("A day on; hold for a month on");
        dayBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(-1, false);
            }
        });
        dayOn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(1, false);
            }
        });
        dayBack.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                step(-1, true);
                return true;
            }
        });
        dayOn.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                step(1, true);
                return true;
            }
        });
        coming.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (panel.getVisibility() == View.VISIBLE) close();
                else open();
            }
        });
        row.addView(dayBack, weight(a));
        row.addView(coming, weight(a));
        row.addView(dayOn, weight(a));
        a.timeBox.addView(row, gap(a, 6));
        buildPanel();
    }

    /** The window's clock a day (or a calendar month) on or back, the slider's hours kept. */
    void step(int way, boolean month) {
        long slid = (a.slider.getProgress() - 720) * MIN;
        if (month) {
            long t = a.now() + a.offsetMs;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(t);
            c.add(Calendar.MONTH, way);
            a.dayMs += Math.round((c.getTimeInMillis() - t) / (double) DAY) * DAY;
        } else {
            a.dayMs += way * DAY;
        }
        a.setOffset(a.dayMs + slid);
    }

    /** The window's clock to a moment (Unix ms): whole days, and the rest on the slider. */
    void goTo(long atMs) {
        long off = atMs - a.now();
        long days = Math.round(off / (double) DAY);
        int p = (int) Math.max(0, Math.min(1440, 720 + Math.round((off - days * DAY) / (double) MIN)));
        a.dayMs = days * DAY;
        a.slider.setProgress(p);
        a.timeBox.setVisibility(View.VISIBLE);
        a.setOffset(a.dayMs + (p - 720) * MIN);
    }

    /**
     * "Sat 20 Feb, 6:12 PM · in 71 days" for the Time box (and In view's line) when the window's clock is off by more than
     * the slider's 12 hours.
     */
    static String dateWords(long offsetMs) {
        long now = System.currentTimeMillis() + SkyWindowActivity.robotAheadMs, t = now + offsetMs;
        TimeZone tz = TimeZone.getDefault();
        Calendar a = Calendar.getInstance(tz), b = Calendar.getInstance(tz);
        a.setTimeInMillis(now);
        b.setTimeInMillis(t);
        long days = dayNumber(b) - dayNumber(a);
        String when = days == 1 ? "tomorrow" : days == -1 ? "yesterday" : days > 0 ? "in " + days + " days" : -days + " days ago";
        String date = String.format(Locale.US, "%ta %<te %<tb", b) + (b.get(Calendar.YEAR) != a.get(Calendar.YEAR) ? " " + b.get(Calendar.YEAR) : "");
        return date + ", " + SkyWindow.clock(t, tz) + " · " + when;
    }

    private static long dayNumber(Calendar c) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        return u.getTimeInMillis() / DAY;
    }

    /** A reminder's tap: the window at its moment (its Find is the window's own). */
    void onIntent(Intent in) {
        if (in == null) return;
        long at = in.getLongExtra(EXTRA_SHOW_AT, 0);
        if (at <= 0) return;
        in.removeExtra(EXTRA_SHOW_AT);
        close();
        goTo(at);
    }

    // ------------------------------------------------------------------------------------------------
    // Coming up

    private void buildPanel() {
        panel = card(a);
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text(a, "Coming up", 18, SkyWindowActivity.GOLD, true));
        panelSub = text(a, "", 13, SkyWindowActivity.GREY, false);
        titles.addView(panelSub);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button x = chip(a, "✕");
        x.setContentDescription("Close Coming up");
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        head.addView(x);
        panel.addView(head);
        ScrollView scroll = new ScrollView(a);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        panel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(a.dp(12), a.dp(64), a.dp(12), a.dp(150 + Tabs.HEIGHT_DP));
        a.overlay.addView(panel, lp);
        // fitted again whenever the top bar or the dock changes size (a card closing, the time box opening)
        View.OnLayoutChangeListener refit = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (panel.getVisibility() == View.VISIBLE && (t != ot || b != ob)) panel.post(placeTask);
            }
        };
        a.dock.addOnLayoutChangeListener(refit);
        a.topBar.addOnLayoutChangeListener(refit);
    }

    private final Runnable placeTask = new Runnable() {
        @Override
        public void run() {
            place();
        }
    };

    /** Opens the list: worked out off the main thread from the window's day, ten weeks on. */
    void open() {
        final Locator.Place p = a.place;
        if (p == null) {
            toast("Where are you? Allow location, and Coming up works it out for here.");
            return;
        }
        a.closeInView();
        a.closeCard();
        a.hideTip();
        a.findBox.setVisibility(View.GONE);
        place();
        panel.setVisibility(View.VISIBLE);
        if (a.lineUp != null) a.lineUp.refresh();
        chipOn(coming, true);
        backOn(true);
        list.removeAllViews();
        list.addView(text(a, "Working out the next ten weeks…", 15, SkyWindowActivity.GREY, false));
        final long from = a.now() + a.offsetMs - 6 * HOUR, to = from + AHEAD_DAYS * DAY;
        final TimeZone tz = TimeZone.getDefault();
        panelSub.setText("From " + (a.offsetMs == 0 ? "tonight" : Events.day(from + 6 * HOUR, tz)) + ", here. Show me sets the window's clock and turns you there.");
        final int ask = ++asks;
        io.execute(new Runnable() {
            @Override
            public void run() {
                List<Events.Event> got;
                try {
                    got = Events.between(p.latDeg, p.lonDeg, tz, from, to);
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "coming up", e);
                    got = new ArrayList<Events.Event>();
                }
                final List<Events.Event> done = got;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ask != asks || panel.getVisibility() != View.VISIBLE) return;
                        events = done;
                        fill(p, tz);
                    }
                });
            }
        });
    }

    /** The panel between the top bar and the dock, wherever they've got to (margins count inside the overlay's padding). */
    private void place() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        int top = a.topMargin(6, 64);
        int bottom = a.dock.getHeight() > 0 ? a.overlay.getHeight() - a.overlay.getPaddingBottom() - a.dock.getTop() + a.dp(8) : a.dp(150 + Tabs.HEIGHT_DP);
        if (lp.topMargin != top || lp.bottomMargin != bottom) {
            lp.topMargin = top;
            lp.bottomMargin = bottom;
            panel.setLayoutParams(lp);
        }
    }

    void fill(Locator.Place p, TimeZone tz) {
        list.removeAllViews();
        if (events.isEmpty()) {
            list.addView(text(a, "Nothing big in the next ten weeks. The everyday sky is still worth a look!", 15, SkyWindowActivity.GREY, false));
            return;
        }
        for (Events.Event e : events) list.addView(row(e, p, tz));
    }

    private View row(final Events.Event e, final Locator.Place p, final TimeZone tz) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, a.dp(10), 0, a.dp(10));
        r.addView(text(a, Events.day(e.atMs, tz) + " · " + Tonight.clock(e.atMs, tz), 13, SkyWindowActivity.GOLD, true));
        r.addView(text(a, e.title, 16, SkyWindowActivity.WHITE, true), gap(a, 2));
        r.addView(text(a, e.line, 14, SkyWindowActivity.GREY, false), gap(a, 2));
        LinearLayout buttons = new LinearLayout(a);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button show = chip(a, "Show me");
        show.setContentDescription("Show me: " + e.title);
        show.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                show(e, tz);
            }
        });
        buttons.addView(show, weight(a));
        if (e.atMs > a.now()) {
            final Button remind = chip(a, reminding(e) ? "✓ Reminder set" : "Remind me");
            remind.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    remind(e, p, tz, remind);
                }
            });
            buttons.addView(remind, weight(a));
        }
        r.addView(buttons, gap(a, 6));
        View line = new View(a);
        line.setBackgroundColor(SkyWindowActivity.LINE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(r);
        box.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.dp(1))));
        return box;
    }

    /** Show me: the window's clock at the moment to look, Find's arrow to it. */
    void show(Events.Event e, TimeZone tz) {
        close();
        goTo(e.atMs);
        a.closeCard();
        a.findName = e.find;
        a.placeSky();
        toast(Events.day(e.atMs, tz) + ", " + Tonight.clock(e.atMs, tz) + ": " + e.title + ". Now is under Time.");
    }

    boolean reminding(Events.Event e) {
        if (Events.SHOWER.equals(e.kind)) return (e.shower + "@" + e.night).equals(new Prefs(a).showerReminder());
        return EventReminders.has(a, e.key());
    }

    /** Remind me (or, set already, the reminder off). */
    void remind(Events.Event e, Locator.Place p, TimeZone tz, Button b) {
        if (reminding(e)) {
            if (Events.SHOWER.equals(e.kind)) MeteorNights.cancel(a);
            else EventReminders.cancel(a, e.key());
            b.setText("Remind me");
            toast("Reminder off");
            return;
        }
        long at;
        if (Events.SHOWER.equals(e.kind)) {
            // the shower reminder's own machinery (one shower at a time): that afternoon, and a tap plans the night
            NightGuide.ShowerAhead s = new NightGuide.ShowerAhead();
            s.shower = MeteorShowers.byCode(e.shower);
            s.night = e.night;
            s.peakMs = e.exactMs;
            s.sky = Tonight.compute(p.latDeg, p.lonDeg, NightGuide.noonOf(e.night, tz), tz, null, Double.NaN);
            if (s.shower == null) return;
            MeteorNights.remind(a, s);
            at = new Prefs(a).showerReminderAt();
        } else {
            at = Events.remindAt(e, p.latDeg, p.lonDeg, tz, System.currentTimeMillis());
            EventReminders.add(a, e, at);
        }
        b.setText("✓ Reminder set");
        toast("A reminder on " + Events.day(at, tz) + " at " + Tonight.clock(at, tz) + ", on the phone and the watch");
        if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }
    }

    void close() {
        if (panel == null) return;
        panel.setVisibility(View.GONE);
        chipOn(coming, false);
        backOn(false);
        if (a.lineUp != null) a.lineUp.refresh();
    }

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

    void toast(String s) {
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show();
    }

    final Application.ActivityLifecycleCallbacks life = new Application.ActivityLifecycleCallbacks() {
        @Override
        public void onActivityCreated(Activity x, Bundle b) {}

        @Override
        public void onActivityStarted(Activity x) {}

        @Override
        public void onActivityResumed(Activity x) {}

        @Override
        public void onActivityPaused(Activity x) {}

        @Override
        public void onActivityStopped(Activity x) {}

        @Override
        public void onActivitySaveInstanceState(Activity x, Bundle b) {}

        @Override
        public void onActivityDestroyed(Activity x) {
            if (x != a) return;
            io.shutdownNow();
            a.unregisterActivityLifecycleCallbacks(this);
        }
    };

    // ------------------------------------------------------------------------------------------------
    // the Sky Window's look, for the three 3.12 pieces (this, NightRed, LineUpUi)

    static Button chip(SkyWindowActivity a, String s) {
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
        b.setMaxLines(1);
        chipOn(b, false);
        return b;
    }

    static void chipOn(Button b, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(b.getResources().getDisplayMetrics().density * 14);
        g.setColor(on ? 0xE03E2F00 : 0xB0000000);
        g.setStroke(Math.round(b.getResources().getDisplayMetrics().density * (on ? 2 : 1)), on ? SkyWindowActivity.GOLD : SkyWindowActivity.LINE);
        b.setBackground(g);
        b.setTextColor(on ? SkyWindowActivity.GOLD : SkyWindowActivity.GREY);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    static LinearLayout card(SkyWindowActivity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(SkyWindowActivity.CARD);
        g.setStroke(a.dp(1), SkyWindowActivity.LINE);
        g.setCornerRadius(a.dp(14));
        l.setBackground(g);
        l.setClickable(true);
        return l;
    }

    static TextView text(SkyWindowActivity a, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(a.dp(3), 0, a.dp(1), Color.BLACK);
        return t;
    }

    static LinearLayout.LayoutParams gap(SkyWindowActivity a, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(topDp);
        return lp;
    }

    static LinearLayout.LayoutParams weight(SkyWindowActivity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = a.dp(3);
        lp.rightMargin = a.dp(3);
        return lp;
    }
}
