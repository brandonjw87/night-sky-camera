package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The app's tabs (3.5), along the bottom of its main screens: Photos (the long exposures: the home screen), Sky (the Sky
 * tab: the Sky Window, everything the camera sees named), Day (3.7: the daytime sky: the Sunshot, the Halo & Rainbow
 * Hunter, Venus in daylight, today's Sun) and Hunt (Sky Hunt's collection). A tab already open
 * further down is brought back, with the screens above it closed, rather than opened again: going from tab to tab never
 * piles screens up, and Back from any of them goes where it always did.
 */
final class Tabs {
    static final int PHOTOS = 0, SKY = 1, DAY = 2, HUNT = 3;
    static final String[] NAMES = {"Photos", "Sky", "Day", "Hunt"};
    /** The bar's height without the gesture bar's room under it (dp). */
    static final int HEIGHT_DP = 58;

    private Tabs() {}

    /** The screen each tab is. */
    static Class<? extends Activity> screen(int tab) {
        return tab == PHOTOS ? MainActivity.class : tab == SKY ? SkyWindowActivity.class : tab == DAY ? DayActivity.class : SkyHuntActivity.class;
    }

    /** How a tab is opened: the one already open brought back (the screens above it closed), else a new one; no slide. */
    static Intent intent(Context from, int tab) {
        return new Intent(from, screen(tab)).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    /** Opens a tab from a screen (nothing if it's that tab already). */
    static void open(Activity from, int tab) {
        if (screen(tab).isInstance(from)) return;
        from.startActivity(intent(from, tab));
    }

    /**
     * The bar for a screen that is tab {@code here}: each tab's picture and name, {@code here}'s lit in {@code lit}, the
     * others {@code dim}, on {@code bg}. {@code insetBottom}: the bar makes room under itself for the gesture bar (a
     * screen whose own padding doesn't).
     */
    static LinearLayout bar(final Activity a, final int here, int lit, int dim, int bg, boolean insetBottom) {
        float d = a.getResources().getDisplayMetrics().density;
        final LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(bg);
        bar.setClickable(true);
        // a hairline along its top, then the tabs
        View line = new View(a);
        line.setBackgroundColor((dim & 0x00FFFFFF) | 0x60000000);
        bar.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(d / 2))));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int t = 0; t < NAMES.length; t++) {
            final int tab = t;
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, Math.round(6 * d), 0, Math.round(5 * d));
            boolean on = t == here;
            Icon icon = new Icon(a, t, on ? lit : dim, on);
            cell.addView(icon, new LinearLayout.LayoutParams(Math.round(26 * d), Math.round(26 * d)));
            TextView name = new TextView(a);
            name.setText(NAMES[t]);
            name.setTextSize(12);
            name.setTextColor(on ? lit : dim);
            name.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Math.round(2 * d);
            cell.addView(name, nlp);
            cell.setContentDescription(NAMES[t] + (on ? ", this tab" : ""));
            cell.setTag("tab:" + NAMES[t]);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    open(a, tab);
                }
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (insetBottom) {
            bar.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                    android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.navigationBars());
                    v.setPadding(i.left, 0, i.right, i.bottom);
                    return in;
                }
            });
        }
        return bar;
    }

    /** A tab's cell in a bar (for the robots), or null. */
    static View cell(View bar, int tab) {
        return bar == null ? null : bar.findViewWithTag("tab:" + NAMES[tab]);
    }

    /** A tab's picture: a camera for Photos, a constellation in the window's ring for Sky, the Sun for Day, two cards for Hunt. */
    static final class Icon extends View {
        final int tab, colour;
        final boolean on;
        final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, int tab, int colour, boolean on) {
            super(c);
            this.tab = tab;
            this.colour = colour;
            this.on = on;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(colour);
            fill.setColor(colour);
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            stroke.setStrokeWidth(Math.max(1.5f, s * (on ? 0.085f : 0.07f)));
            switch (tab) {
                case PHOTOS: {
                    // a camera: the body, the bump, the lens
                    RectF body = new RectF(s * 0.08f, s * 0.30f, s * 0.92f, s * 0.84f);
                    Path p = new Path();
                    p.moveTo(s * 0.32f, s * 0.30f);
                    p.lineTo(s * 0.39f, s * 0.17f);
                    p.lineTo(s * 0.61f, s * 0.17f);
                    p.lineTo(s * 0.68f, s * 0.30f);
                    c.drawPath(p, stroke);
                    c.drawRoundRect(body, s * 0.1f, s * 0.1f, stroke);
                    c.drawCircle(s * 0.5f, s * 0.57f, s * 0.16f, stroke);
                    if (on) c.drawCircle(s * 0.5f, s * 0.57f, s * 0.06f, fill);
                    break;
                }
                case SKY: {
                    // a constellation, its stars joined, inside the window's ring
                    float[][] st = {{0.20f, 0.66f}, {0.38f, 0.56f}, {0.52f, 0.62f}, {0.64f, 0.42f}, {0.82f, 0.30f}};
                    Paint thin = new Paint(stroke);
                    thin.setStrokeWidth(stroke.getStrokeWidth() * 0.6f);
                    for (int k = 0; k + 1 < st.length; k++) c.drawLine(s * st[k][0], s * st[k][1], s * st[k + 1][0], s * st[k + 1][1], thin);
                    for (int k = 0; k < st.length; k++) c.drawCircle(s * st[k][0], s * st[k][1], s * (k == 3 ? 0.085f : 0.06f), fill);
                    Paint ring = new Paint(stroke);
                    ring.setAlpha(on ? 255 : 170);
                    c.drawCircle(s * 0.5f, s * 0.5f, s * 0.44f, ring);
                    break;
                }
                case DAY: {
                    // the Sun: a disk (filled when lit) and eight rays
                    float cx = s * 0.5f, cy = s * 0.5f;
                    if (on) c.drawCircle(cx, cy, s * 0.19f, fill);
                    else c.drawCircle(cx, cy, s * 0.19f, stroke);
                    for (int k = 0; k < 8; k++) {
                        double a = Math.PI * k / 4;
                        float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                        c.drawLine(cx + ca * s * 0.31f, cy + sa * s * 0.31f, cx + ca * s * 0.44f, cy + sa * s * 0.44f, stroke);
                    }
                    break;
                }
                default: {
                    // two cards, the front one with a star
                    c.save();
                    c.rotate(-12, s * 0.5f, s * 0.5f);
                    Paint back = new Paint(stroke);
                    back.setAlpha(150);
                    c.drawRoundRect(new RectF(s * 0.20f, s * 0.14f, s * 0.66f, s * 0.80f), s * 0.07f, s * 0.07f, back);
                    c.restore();
                    c.save();
                    c.rotate(8, s * 0.5f, s * 0.5f);
                    RectF front = new RectF(s * 0.36f, s * 0.18f, s * 0.82f, s * 0.86f);
                    Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bg.setColor(0xFF000000);
                    c.drawRoundRect(front, s * 0.07f, s * 0.07f, bg);
                    c.drawRoundRect(front, s * 0.07f, s * 0.07f, stroke);
                    Path star = new Path();
                    float cx = front.centerX(), cy = front.centerY(), R = s * 0.15f, r = s * 0.06f;
                    for (int k = 0; k < 10; k++) {
                        double a = Math.PI / 2 + Math.PI * k / 5;
                        float rr = k % 2 == 0 ? R : r;
                        float x = cx + (float) (Math.cos(a) * rr), y = cy - (float) (Math.sin(a) * rr);
                        if (k == 0) star.moveTo(x, y);
                        else star.lineTo(x, y);
                    }
                    star.close();
                    c.drawPath(star, on ? fill : stroke);
                    c.restore();
                    break;
                }
            }
        }
    }
}
