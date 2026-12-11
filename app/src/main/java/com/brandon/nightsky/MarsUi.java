package com.brandon.nightsky;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.LoopChart;
import com.brandon.nightsky.processing.PlanetLoop;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarLock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12) on the Sky Window: the Paths chip draws Mars's loop (and Jupiter's smaller one) on the sky
 * with a tick at each month's 1st, its stops and the family's points; and while the camera has a fresh star lock with
 * Mars in its frame, Mars is measured among the frame's stars, a point a night (the median of 10 frames), with a buzz
 * and "Mars measured: point 7 of your loop".
 */
final class MarsUi {
    static final int MARS = 0xFFFF8A65, JUPITER = 0xFFFFD180, GOLD = 0xFFFFD54F, GREY = 0xFFB0BEC5, LINE = 0xFF37474F, WHITE = 0xFFFFFFFF;
    static final String PREFS = "mars_paths";

    final SkyWindowActivity a;
    final Handler main = new Handler(Looper.getMainLooper());
    final SharedPreferences prefs;
    Button chip;
    /** The chip's own row, over the window's row of chips (which is full), shown in Mars's loop's season. */
    LinearLayout row;
    boolean on;
    final Paths paths;
    /** Both planets' paths and seasons, the family's points (null until read, off the main thread). */
    volatile LoopChart.Track mars, jupiter;
    volatile PlanetLoop.Loop marsLoop, jupiterLoop;
    volatile List<PlanetLoop.Point> dots = Collections.emptyList();
    /** The night whose point is in (noon to noon, "2027-02-19"), so the window doesn't measure it again. */
    volatile String doneNight = "";
    /** The frames measured towards the next point, and whether one is being kept. */
    final List<PlanetLoop.Found> frames = new ArrayList<PlanetLoop.Found>();
    boolean adding;

    private MarsUi(SkyWindowActivity a) {
        this.a = a;
        paths = new Paths();
        prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        on = prefs.getBoolean("on", false);
    }

    /** Puts the paths on the Sky Window (from its build, once its views are made). */
    static MarsUi attach(SkyWindowActivity a) {
        final MarsUi u = new MarsUi(a);
        u.build();
        a.window.getOverlay().add(u.paths);
        a.window.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                u.paths.setBounds(0, 0, r - l, b - t);
            }
        });
        u.load();
        return u;
    }

    private void build() {
        // the chip, in a row of its own at the right over the bottom's row of chips (eight would squeeze every chip's words)
        chip = new Button(a);
        chip.setText("Paths");
        chip.setAllCaps(false);
        chip.setTextSize(14);
        chip.setStateListAnimator(null);
        chip.setMinWidth(0);
        chip.setMinimumWidth(0);
        chip.setMinHeight(0);
        chip.setMinimumHeight(0);
        chip.setPadding(a.dp(6), a.dp(8), a.dp(6), a.dp(8));
        chip.setMaxLines(1);
        chip.setContentDescription("Paths: Mars's and Jupiter's loops drawn on the sky, a tick at each month");
        style();
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                on = !on;
                prefs.edit().putBoolean("on", on).apply();
                style();
                android.widget.Toast.makeText(a, on ? "Paths: Mars's loop (orange) and Jupiter's (yellow), a tick at each month's 1st"
                        : "Paths off", android.widget.Toast.LENGTH_SHORT).show();
                a.window.invalidate();
            }
        });
        row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = a.dp(2);
        row.addView(chip, lp);
        row.setVisibility(View.GONE);
        View bar = (View) a.bTime.getParent();
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = a.dp(6);
        a.bottomBar.addView(row, a.bottomBar.indexOfChild(bar), rlp);
    }

    private void style() {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(on ? 0xE03E2F00 : 0xB0000000);
        g.setStroke(a.dp(on ? 2 : 1), on ? GOLD : LINE);
        chip.setBackground(g);
        chip.setTextColor(on ? GOLD : GREY);
        chip.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /** The seasons, paths and points, worked out off the main thread. */
    void load() {
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    TimeZone z = TimeZone.getDefault();
                    PlanetLoop.Loop m = MarsWatch.season(PlanetLoop.MARS), j = MarsWatch.season(PlanetLoop.JUPITER);
                    LoopChart.Track tm = LoopChart.track(PlanetLoop.MARS, m, z), tj = LoopChart.track(PlanetLoop.JUPITER, m, z);
                    MarsWatch.State s = MarsWatch.read(app);
                    marsLoop = m;
                    jupiterLoop = j;
                    mars = tm;
                    jupiter = tj;
                    dots = new ArrayList<PlanetLoop.Point>(s.diary.points);
                    PlanetLoop.Point tonight = s.diary.on(ShowerPicture.nightOf(MarsWatch.now(), z));
                    doneNight = tonight != null ? tonight.night : "";
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "mars paths", e);
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        PlanetLoop.Loop L = marsLoop;
                        boolean season = L != null && !Double.isNaN(L.oppositionJd)
                                && Math.abs(PlanetLoop.jdTt(MarsWatch.now()) - L.oppositionJd) <= PlanetLoop.SEASON_DAYS;
                        row.setVisibility(season ? View.VISIBLE : View.GONE);
                        if (!season) on = false;
                        a.window.invalidate();
                    }
                });
            }
        }, "mars-paths").start();
    }

    // ------------------------------------------------------------------------------------------------
    // Mars measured while the lock is fresh

    /** A star lock from the camera's frame (the window's onLock): Mars measured in it when it's in the frame. */
    void onLock(StarLock.Fix fix, SkyCamera.Frame f) {
        try {
            measure(fix, f);
        } catch (RuntimeException e) {
            android.util.Log.w("NightSky", "mars in the window", e);
        }
    }

    private void measure(StarLock.Fix fix, SkyCamera.Frame f) {
        PlanetLoop.Loop L = marsLoop;
        if (fix == null || fix.sun || fix.solution == null || f == null || f.starList == null || L == null || adding) return;
        if (a.offsetMs != 0 || Double.isNaN(L.oppositionJd)) return; // time travel isn't tonight's sky
        long utc = fix.utcMs;
        double jd = PlanetLoop.jdTt(utc);
        if (Math.abs(jd - L.oppositionJd) > PlanetLoop.SEASON_DAYS) return;
        final TimeZone z = TimeZone.getDefault();
        final String night = ShowerPicture.nightOf(utc, z);
        if (night.equals(doneNight)) return;
        PlanetLoop.Day d = PlanetLoop.at(PlanetLoop.MARS, jd);
        double[] p = fix.solution.pixel(d.dir);
        if (p == null || p[0] < 0 || p[1] < 0 || p[0] > fix.solution.model.width || p[1] > fix.solution.model.height) {
            frames.clear(); // Mars isn't in this frame: the 10 must be in a row
            return;
        }
        frames.add(PlanetLoop.measure(f.starList, fix.solution, d.dir, d.mag, SkyCatalog.get(a), utc));
        if (frames.size() < PlanetLoop.WINDOW_TRIES) return;
        PlanetLoop.Found m = PlanetLoop.median(frames);
        frames.clear();
        if (m == null) return;
        final PlanetLoop.Point pt = new PlanetLoop.Point();
        pt.utcMs = m.utcMs;
        pt.raDeg = m.raDeg;
        pt.decDeg = m.decDeg;
        pt.sigmaDeg = m.sigmaDeg;
        pt.source = PlanetLoop.WINDOW;
        adding = true;
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int n = 0;
                List<PlanetLoop.Point> now = null;
                try {
                    n = MarsWatch.addWindow(app, pt);
                    now = MarsWatch.read(app).diary.points;
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "mars in the window", e);
                }
                final int fn = n;
                final List<PlanetLoop.Point> fp = now;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        adding = false;
                        if (fn == 0) return;
                        doneNight = night;
                        if (fp != null) dots = new ArrayList<PlanetLoop.Point>(fp);
                        if (fn > 0 && !a.isFinishing()) {
                            a.window.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                            android.widget.Toast.makeText(a, PlanetLoop.measuredWords(fn), android.widget.Toast.LENGTH_LONG).show();
                        }
                        a.window.invalidate();
                    }
                });
            }
        }, "mars-window-point").start();
    }

    // ------------------------------------------------------------------------------------------------
    // the paths on the sky

    final class Paths extends Drawable {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG),
                dot = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();
        final double[] p = new double[2], q = new double[2], e = new double[3], mid = new double[2];
        /** The words drawn so far this time (a month's name that would cover them is left out), and the months' names to draw. */
        final List<android.graphics.RectF> taken = new ArrayList<android.graphics.RectF>();
        final List<Object[]> months = new ArrayList<Object[]>();
        /** What was drawn last time (for the robot): segments of Mars's path and Jupiter's on the screen, ticks, points. */
        int marsDrawn, jupiterDrawn, ticksDrawn, dotsDrawn;

        Paths() {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(a.dp(2.5f));
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setShadowLayer(a.dp(2), 0, 0, 0xFF000000);
            tick.setStyle(Paint.Style.STROKE);
            tick.setStrokeWidth(a.dp(2));
            words.setTextSize(a.dp(12));
            words.setShadowLayer(a.dp(2), 0, 0, 0xFF000000);
            dot.setStyle(Paint.Style.FILL);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(a.dp(1.5f));
            edge.setColor(WHITE);
        }

        @Override
        public void draw(Canvas c) {
            marsDrawn = jupiterDrawn = ticksDrawn = dotsDrawn = 0;
            taken.clear();
            months.clear();
            if (!on) return;
            SkyWindow.View v = a.lastView;
            Locator.Place pl = a.place;
            LoopChart.Track tm = mars, tj = jupiter;
            if (v == null || pl == null || tm == null) return;
            long utc = a.now() + a.offsetMs;
            double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(utc), pl.latDeg * Astro.DEG, pl.lonDeg * Astro.DEG);
            // the middle of Mars's loop on the screen: words go on the side away from it
            double sx = 0, sy = 0;
            int sn = 0;
            for (double[] d : tm.dirs) {
                if (!at(v, toEnu, d, p) || !v.onScreen(p[0], p[1], 0)) continue;
                sx += p[0];
                sy += p[1];
                sn++;
            }
            mid[0] = sn > 0 ? sx / sn : v.cx;
            mid[1] = sn > 0 ? sy / sn : v.cy;
            if (tj != null) jupiterDrawn = track(c, v, toEnu, tj, JUPITER, false);
            marsDrawn = track(c, v, toEnu, tm, MARS, true);
            PlanetLoop.Loop L = marsLoop;
            if (L != null) {
                TimeZone z = TimeZone.getDefault();
                mark(c, v, toEnu, L.backJd, "stops " + LoopChart.shortDate(L.backJd, z));
                mark(c, v, toEnu, L.oppositionJd, "closest " + LoopChart.shortDate(L.closestJd, z));
                mark(c, v, toEnu, L.forwardJd, "forward again " + LoopChart.shortDate(L.forwardJd, z));
            }
            // the months' names where they leave the marks' words clear
            words.setColor(MARS);
            for (Object[] m : months) label(c, (String) m[0], (Float) m[1], (Float) m[2], (Float) m[3], (Float) m[4], a.dp(10), v, false);
            // the family's points, numbered
            List<PlanetLoop.Point> pts = dots;
            for (int i = 0; i < pts.size(); i++) {
                if (!at(v, toEnu, pts.get(i).dir(), p) || !v.onScreen(p[0], p[1], 0)) continue;
                dot.setColor(MARS);
                c.drawCircle((float) p[0], (float) p[1], a.dp(5), dot);
                c.drawCircle((float) p[0], (float) p[1], a.dp(5), edge);
                words.setColor(WHITE);
                c.drawText(Integer.toString(i + 1), (float) p[0] + a.dp(7), (float) p[1] - a.dp(6), words);
                dotsDrawn++;
            }
        }

        /** A path, dashed, with a tick across it at each month's 1st (named on Mars's). Returns the segments on the screen. */
        int track(Canvas c, SkyWindow.View v, double[] toEnu, LoopChart.Track t, int colour, boolean named) {
            path.reset();
            boolean pen = false;
            int n = 0;
            for (int k = 0; k < t.dirs.size(); k++) {
                boolean in = at(v, toEnu, t.dirs.get(k), p) && Math.abs(p[0]) < 1e5 && Math.abs(p[1]) < 1e5;
                if (!in) {
                    pen = false;
                    continue;
                }
                if (pen) {
                    path.lineTo((float) p[0], (float) p[1]);
                    if (v.onScreen(p[0], p[1], 0)) n++;
                } else {
                    path.moveTo((float) p[0], (float) p[1]);
                }
                pen = true;
            }
            line.setColor(colour);
            line.setPathEffect(new DashPathEffect(new float[]{a.dp(9), a.dp(6)}, 0));
            c.drawPath(path, line);
            tick.setColor(colour);
            words.setColor(colour);
            for (int i = 0; i < t.ticks.size(); i++) {
                int k = t.ticks.get(i);
                if (k <= 0 || k >= t.dirs.size() - 1) continue;
                if (!at(v, toEnu, t.dirs.get(k - 1), q) || !at(v, toEnu, t.dirs.get(k + 1), p)) continue;
                double dx = p[0] - q[0], dy = p[1] - q[1], L = Math.hypot(dx, dy);
                if (!at(v, toEnu, t.dirs.get(k), p) || !v.onScreen(p[0], p[1], 0) || L < 1e-6) continue;
                float nx = (float) (-dy / L), ny = (float) (dx / L), r = a.dp(7);
                c.drawLine((float) p[0] - nx * r, (float) p[1] - ny * r, (float) p[0] + nx * r, (float) p[1] + ny * r, tick);
                if (named) {
                    // the month's name ("Mar"), outside the loop, once the marks have their words
                    String w = t.tickWords.get(i);
                    months.add(new Object[]{w.substring(w.indexOf(' ') + 1), (float) p[0], (float) p[1], nx, ny});
                }
                ticksDrawn++;
            }
            return n;
        }

        /** One of the loop's marks: a ring on Mars's path, and its words. */
        void mark(Canvas c, SkyWindow.View v, double[] toEnu, double jdTt, String s) {
            if (Double.isNaN(jdTt) || !at(v, toEnu, PlanetLoop.at(PlanetLoop.MARS, jdTt).dir, p) || !v.onScreen(p[0], p[1], 0)) return;
            edge.setColor(GOLD);
            c.drawCircle((float) p[0], (float) p[1], a.dp(6), edge);
            edge.setColor(WHITE);
            words.setColor(GOLD);
            double ox = p[0] - mid[0], oy = p[1] - mid[1], L = Math.hypot(ox, oy);
            label(c, s, (float) p[0], (float) p[1], L > 1 ? (float) (ox / L) : 0, L > 1 ? (float) (oy / L) : 1, a.dp(10), v, true);
        }

        /**
         * Words beside a point of the path, {@code gap} px out along (nx, ny) turned to point away from the loop's middle,
         * lined up on that side and kept on the screen; left out ({@code must} false) where it would cover words drawn already.
         */
        void label(Canvas c, String s, float x, float y, float nx, float ny, float gap, SkyWindow.View v, boolean must) {
            if ((x - mid[0]) * nx + (y - mid[1]) * ny < 0) {
                nx = -nx;
                ny = -ny;
            }
            float w = words.measureText(s), h = words.getTextSize();
            float lx = x + nx * gap, ly = y + ny * gap;
            float left = nx > 0.35f ? lx : nx < -0.35f ? lx - w : lx - w / 2;
            float base = ny > 0.35f ? ly + h * 0.8f : ny < -0.35f ? ly : ly + h * 0.35f;
            left = Math.max(a.dp(4), Math.min((float) v.width - a.dp(4) - w, left));
            android.graphics.RectF r = new android.graphics.RectF(left - a.dp(2), base - h, left + w + a.dp(2), base + h * 0.25f);
            if (!must) {
                for (android.graphics.RectF o : taken) if (android.graphics.RectF.intersects(o, r)) return;
            }
            taken.add(r);
            c.drawText(s, left, base, words);
        }

        /** Where a J2000 direction is on the screen now. */
        boolean at(SkyWindow.View v, double[] toEnu, double[] d, double[] out) {
            Rot.apply(toEnu, d[0], d[1], d[2], e);
            return v.project(e, out);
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
}
