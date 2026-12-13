package com.brandon.nightsky;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The Day tab's look (3.7): its screens are used in sunshine, where dark words on a light page read best (the night
 * screens' red and gold on black would vanish), so warm paper, white cards, near-black words and a deep orange.
 */
final class DayUi {
    static final int BG = 0xFFFFF6E8, CARD = 0xFFFFFFFF, LINE = 0xFFFFD8A8, INK = 0xFF1C1B1A, SUB = 0xFF6D5A4B, ORANGE = 0xFFE65100,
            ORANGE_DOWN = 0xFFBF360C, SKY = 0xFF0277BD, GREEN = 0xFF2E7D32, RED = 0xFFC62828, TAB_BG = 0xFFFFF0DA, TAB_DIM = 0xFF9C8676,
            CHIP_ON = 0xFFFFE0B2, DISABLED = 0xFFBDB3AA;

    private final Activity a;

    DayUi(Activity a) {
        this.a = a;
    }

    int dp(float v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.08f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card() {
        return card(LINE);
    }

    LinearLayout card(int stroke) {
        LinearLayout l = column();
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(16));
        l.setBackground(g);
        l.setElevation(dp(1));
        return l;
    }

    Button button(String s, boolean primary) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{DISABLED, primary ? Color.WHITE : ORANGE}));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_pressed}, {}},
                    new int[]{0xFFEFE6DC, ORANGE_DOWN, ORANGE}));
        } else {
            g.setColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {}}, new int[]{CHIP_ON, CARD}));
            g.setStroke(dp(1.5f), ORANGE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    Button chip(String s, boolean on) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        chipStyle(b, on);
        return b;
    }

    void chipStyle(Button b, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(on ? CHIP_ON : CARD);
        g.setStroke(dp(on ? 2 : 1), on ? ORANGE : LINE);
        b.setBackground(g);
        b.setTextColor(on ? ORANGE_DOWN : SUB);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /** A small heading over a card's words: "TODAY'S SUN". */
    TextView kicker(String s, int color) {
        TextView t = text(s, 12, color, true);
        t.setLetterSpacing(0.12f);
        return t;
    }

    void toast(String s) {
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show();
    }
}
