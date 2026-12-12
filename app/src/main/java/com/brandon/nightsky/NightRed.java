package com.brandon.nightsky;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.Tonight;

import java.util.TimeZone;

/**
 * Red and dim by itself after dark (3.12). Your eyes take 20 to 30 minutes to get used to the dark, and one look at a
 * bright screen undoes much of it; kids won't remember the Red chip. So once the Sun is 6° down (the real Sun, whatever
 * the Time slider says) the Sky Window turns red and dims to a tenth, by itself ("Red after dark", on unless it's
 * switched off). A tap on Red then is <b>White for a minute</b> (to read something, or find a dropped cap), red again
 * after it; the little card it brings offers <b>White tonight</b>. A choice made with the chip (red by day, white
 * tonight) is kept for the night, leaving the tab and coming back included, and forgotten by the next (noon to noon).
 * A long press on Red brings the card any time, with the switch.
 */
final class NightRed {
    /** The Sky Window's own settings, and this one's keys in them. */
    static final String PREFS = "sky_window", AFTER_DARK = "redAfterDark", CHOICE = "redChoice", CHOICE_NIGHT = "redNight",
            WHITE_UNTIL = "whiteUntil";
    static final String RED = "red", WHITE = "white";
    /** Red once the Sun is this far down (degrees: the end of the evening's first twilight). */
    static final double SUN_DOWN_DEG = -6;
    /** The screen's brightness when red: at most a tenth. */
    static final float BRIGHTNESS = 0.10f;
    /** White for a minute (ms); how often the Sun and the minute are looked at (ms). */
    static final long WHITE_MS = 60_000L, TICK_MS = 15_000L;

    final SkyWindowActivity a;
    final SharedPreferences opts;
    final Handler main = new Handler(Looper.getMainLooper());
    LinearLayout card;
    TextView title, words;
    Button whiteTonight, redNow;
    Switch afterDark;
    OnBackInvokedCallback backCb;
    boolean resumed, cardAsked;

    private NightRed(SkyWindowActivity a) {
        this.a = a;
        opts = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Takes over the Sky Window's Red chip (from its build, once its views are made). */
    static NightRed attach(SkyWindowActivity a) {
        NightRed n = new NightRed(a);
        n.build();
        a.registerActivityLifecycleCallbacks(n.life);
        n.update();
        return n;
    }

    /** "Red after dark" on or off (the card's switch; a robot whose checks are on the white window). */
    static void afterDark(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(AFTER_DARK, on).commit();
    }

    // ------------------------------------------------------------------------------------------------
    // what the screen should be

    boolean afterDarkOn() {
        return opts.getBoolean(AFTER_DARK, true);
    }

    /** Tonight's night (noon to noon), by the window's clock. */
    String night() {
        return SkyHunt.nightOf(a.now(), TimeZone.getDefault());
    }

    /** The chip's choice for tonight: {@link #RED}, {@link #WHITE}, or "" (none, or made on another night). */
    String choice() {
        return night().equals(opts.getString(CHOICE_NIGHT, "")) ? opts.getString(CHOICE, "") : "";
    }

    void choose(String c) {
        opts.edit().putString(CHOICE, c).putString(CHOICE_NIGHT, c.isEmpty() ? "" : night()).apply();
    }

    /** The real Sun 6° down where you are (the Time slider doesn't count: it's your eyes that are in the dark). */
    boolean sunDown() {
        Locator.Place p = a.place;
        if (p == null) return false;
        return Tonight.sunAlt(a.now(), p.latDeg * Astro.DEG, p.lonDeg * Astro.DEG) <= SUN_DOWN_DEG;
    }

    boolean autoRed() {
        return afterDarkOn() && sunDown();
    }

    boolean whiteMinute() {
        long until = opts.getLong(WHITE_UNTIL, 0);
        return until > 0 && a.now() < until;
    }

    /** Red now? */
    boolean shown() {
        if (whiteMinute()) return false;
        String c = choice();
        if (RED.equals(c)) return true;
        if (WHITE.equals(c)) return false;
        return autoRed();
    }

    /** The screen as it should be, the chip lit to match, the card's words. */
    void update() {
        if (opts.getLong(WHITE_UNTIL, 0) > 0 && !whiteMinute()) opts.edit().remove(WHITE_UNTIL).apply();
        boolean want = shown();
        if (want != a.red) {
            a.red = want;
            a.applyRed();
            a.chipStyle(a.bRed, want);
        }
        fillCard();
        main.removeCallbacks(tick);
        if (resumed) main.postDelayed(tick, whiteMinute() ? 1000 : TICK_MS);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update();
        }
    };

    // ------------------------------------------------------------------------------------------------
    // the chip and the card

    /** A tap on Red. */
    void tap() {
        if (whiteMinute()) {
            // red again now
            opts.edit().remove(WHITE_UNTIL).apply();
            cardAsked = false;
        } else if (a.red) {
            if (autoRed()) {
                // White for a minute, then red by itself again
                opts.edit().putLong(WHITE_UNTIL, a.now() + WHITE_MS).apply();
                if (RED.equals(choice())) choose("");
            } else {
                choose("");
            }
        } else {
            // white: red again (it's dark and white was tonight's choice), or red for tonight (by day, or switched off)
            choose(autoRed() ? "" : RED);
            cardAsked = false;
        }
        update();
    }

    private void build() {
        a.bRed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap();
            }
        });
        a.bRed.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                cardAsked = card.getVisibility() != View.VISIBLE;
                update();
                return true;
            }
        });
        a.bRed.setContentDescription("Red: keeps your eyes used to the dark. It turns on by itself after dark; hold it for the settings");

        card = TimeTravelUi.card(a);
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        title = TimeTravelUi.text(a, "", 16, SkyWindowActivity.GOLD, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = TimeTravelUi.chip(a, "✕");
        close.setContentDescription("Close");
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cardAsked = false;
                if (whiteMinute()) opts.edit().remove(WHITE_UNTIL).apply();
                update();
            }
        });
        head.addView(close);
        card.addView(head);
        words = TimeTravelUi.text(a, "", 14, SkyWindowActivity.GREY, false);
        card.addView(words, TimeTravelUi.gap(a, 4));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        whiteTonight = TimeTravelUi.chip(a, "White tonight");
        whiteTonight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                opts.edit().remove(WHITE_UNTIL).apply();
                choose(WHITE);
                cardAsked = false;
                toast("White tonight: red by itself again tomorrow night");
                update();
            }
        });
        redNow = TimeTravelUi.chip(a, "Red now");
        redNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                opts.edit().remove(WHITE_UNTIL).apply();
                if (!autoRed()) choose(RED);
                else if (WHITE.equals(choice())) choose("");
                cardAsked = false;
                update();
            }
        });
        row.addView(whiteTonight, TimeTravelUi.weight(a));
        row.addView(redNow, TimeTravelUi.weight(a));
        card.addView(row, TimeTravelUi.gap(a, 8));
        afterDark = new Switch(a);
        afterDark.setText("Red after dark");
        afterDark.setTextColor(SkyWindowActivity.WHITE);
        afterDark.setTextSize(15);
        afterDark.setChecked(afterDarkOn());
        afterDark.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                if (on == afterDarkOn()) return;
                opts.edit().putBoolean(AFTER_DARK, on).apply();
                toast(on ? "Red after dark: on. The window turns red and dim by itself once the Sun is 6° down"
                        : "Red after dark: off. The Red chip still turns it red");
                update();
            }
        });
        card.addView(afterDark, TimeTravelUi.gap(a, 8));
        card.setVisibility(View.GONE);
        // where a thing's card goes, just after it (only while it's wanted, so the chips keep their room); rows other
        // features keep right over the chips (Mars's Paths) stay there
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(6);
        a.bottomBar.addView(card, a.bottomBar.indexOfChild(a.cardBox) + 1, lp);
    }

    /** The card: during White for a minute, or when asked for by a long press on Red. */
    void fillCard() {
        boolean minute = whiteMinute();
        boolean show = minute || cardAsked;
        if (show) {
            if (minute) {
                long left = Math.max(0, (opts.getLong(WHITE_UNTIL, 0) - a.now() + 999) / 1000);
                title.setText("White for a minute");
                words.setText("Red again by itself in " + left + " s, so your eyes stay used to the dark.");
            } else {
                title.setText(a.red ? "Red: your eyes stay used to the dark" : "White");
                String c = choice();
                words.setText(!afterDarkOn() ? "Red after dark is off: the Red chip turns it red."
                        : RED.equals(c) && !sunDown() ? "Red for tonight (you chose it). Red after dark turns it red by itself once the Sun is 6° down."
                        : WHITE.equals(c) ? "White tonight (you chose it): red by itself again tomorrow night."
                        : "Red after dark: red and dim by itself once the Sun is 6° down" + (sunDown() ? " (it is now)." : "."));
            }
            whiteTonight.setVisibility(minute || (a.red && autoRed()) ? View.VISIBLE : View.GONE);
            redNow.setVisibility(minute || !a.red ? View.VISIBLE : View.GONE);
            if (afterDark.isChecked() != afterDarkOn()) afterDark.setChecked(afterDarkOn());
        }
        if (show != (card.getVisibility() == View.VISIBLE)) {
            card.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) a.hideTip(); // the first look's tip goes, as for a thing's card
        }
        backOn(show);
    }

    void backOn(boolean on) {
        if (on && backCb == null) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    cardAsked = false;
                    if (whiteMinute()) opts.edit().remove(WHITE_UNTIL).apply();
                    update();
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
        public void onActivityResumed(Activity x) {
            if (x != a) return;
            resumed = true;
            update();
        }

        @Override
        public void onActivityPaused(Activity x) {
            if (x != a) return;
            resumed = false;
            main.removeCallbacks(tick);
        }

        @Override
        public void onActivityStopped(Activity x) {}

        @Override
        public void onActivitySaveInstanceState(Activity x, Bundle b) {}

        @Override
        public void onActivityDestroyed(Activity x) {
            if (x != a) return;
            main.removeCallbacks(tick);
            a.unregisterActivityLifecycleCallbacks(this);
        }
    };
}
