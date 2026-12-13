package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.GoodNow;
import com.brandon.nightsky.processing.QuestSky;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Good right now" (3.12, with the Sunbeam Finder): two or three chips under the Day tab's date, each opening the tool
 * that works now ({@link DayGuide#goodNow}: the Sun, the Moon, Venus and the hour's forecast, read off the main thread
 * from the forecast the app keeps), and a line saying why the first is good. Hidden when nothing is (after dark).
 */
final class GoodNowChips extends LinearLayout {
    private final Activity a;
    private final DayUi ui;
    private final Flow row;
    final TextView why;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The chips shown, best first (for the robots). */
    volatile List<GoodNow.Pick> picks = new ArrayList<GoodNow.Pick>();

    GoodNowChips(Activity a, DayUi ui) {
        super(a);
        this.a = a;
        this.ui = ui;
        setOrientation(VERTICAL);
        addView(ui.kicker("GOOD RIGHT NOW", DayUi.ORANGE));
        row = new Flow(a, ui.dp(8));
        addView(row, ui.gap(6));
        why = ui.text("", 13, DayUi.SUB, false);
        addView(why, ui.gap(6));
        setVisibility(GONE);
    }

    /** The chips for now where you are (none without a place). */
    void fill(final Locator.Place p) {
        if (p == null) {
            show(new ArrayList<GoodNow.Pick>());
            return;
        }
        final Context app = a.getApplicationContext();
        final long now = System.currentTimeMillis();
        new Thread(new Runnable() {
            @Override
            public void run() {
                QuestSky.Weather w = QuestSky.parse(Forecasts.json(app, p.latDeg, p.lonDeg));
                final List<GoodNow.Pick> l = DayGuide.goodNow(p.latDeg, p.lonDeg, now, w);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.isFinishing()) show(l);
                    }
                });
            }
        }, "good-now").start();
    }

    void show(List<GoodNow.Pick> l) {
        picks = l;
        row.removeAllViews();
        for (int i = 0; i < l.size(); i++) {
            final GoodNow.Pick k = l.get(i);
            Button b = ui.chip(k.name, i == 0);
            b.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
            b.setTag("day:now:" + k.tool.name().toLowerCase(Locale.US));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.startActivity(intent(a, k.tool));
                }
            });
            row.addView(b);
        }
        why.setText(l.isEmpty() ? "" : l.get(0).why);
        setVisibility(l.isEmpty() ? GONE : VISIBLE);
    }

    /** What a chip opens: the tool's own screen (the Moon: the Sky tab's Find, as the Moon card's button does). */
    static Intent intent(Context c, GoodNow.Tool t) {
        switch (t) {
            case SNOW:
                return new Intent(c, SnowActivity.class);
            case RAINBOW:
                return new Intent(c, RainbowActivity.class);
            case HALO:
                return new Intent(c, HaloActivity.class);
            case SUNSET:
                return new Intent(c, SunsetActivity.class);
            case SHADOW:
                return new Intent(c, ShadowActivity.class);
            case EARTH:
                return new Intent(c, EarthActivity.class);
            case SUNBEAMS:
                return new Intent(c, SunbeamActivity.class);
            case VENUS:
                return new Intent(c, VenusActivity.class);
            case MOON:
                return Tabs.intent(c, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, "the Moon").putExtra(SkyWindowActivity.EXTRA_FROM, "day");
            case CLOUDS:
                return new Intent(c, CloudActivity.class);
            case PLANES:
            default:
                return new Intent(c, PlaneActivity.class);
        }
    }

    /** Chips side by side, onto the next line when one doesn't fit. */
    static final class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int max = MeasureSpec.getSize(wSpec);
            if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) max = Integer.MAX_VALUE / 2;
            int x = 0, y = 0, rowH = 0, widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                c.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int w = c.getMeasuredWidth(), h = c.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += rowH + gap;
                    rowH = 0;
                }
                x += w + gap;
                widest = Math.max(widest, x - gap);
                rowH = Math.max(rowH, h);
            }
            int width = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : Math.min(widest, max);
            setMeasuredDimension(width, y + rowH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int w = c.getMeasuredWidth(), h = c.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += rowH + gap;
                    rowH = 0;
                }
                c.layout(x, y, x + w, y + h);
                x += w + gap;
                rowH = Math.max(rowH, h);
            }
        }
    }
}
