package com.brandon.nightsky;

import android.app.Activity;
import android.app.Application;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.LineUp;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarLock;

import java.util.Locale;

/**
 * Line up on one bright light (3.12). With no star lock the Sky Window goes by the compass, a few degrees off. A
 * <b>Line up</b> button at the right edge, then <b>Tap the bright light you see</b>: the nearest bright thing to the tap
 * (the Moon, a planet, a star brighter than 1.5, within 15°) is taken, and the window's idea of where the phone points
 * turns so its label lands on it ({@link LineUp}: the compass and the tilt put right, the roll left to gravity). It
 * holds until the gyro could have drifted half a degree, or a star lock takes over; the top says "Lined up on Jupiter".
 */
final class LineUpUi {
    /** The ring round the thing lined up on stays this long (ms); the button and the fix are looked at this often (ms). */
    static final long RING_MS = 5000, TICK_MS = 1000;

    final SkyWindowActivity a;
    final Handler main = new Handler(Looper.getMainLooper());
    Button button;
    View catcher;
    final Ring ring = new Ring();
    boolean armed, resumed;
    /** The fix held: what on, when (System ms), the compass's and the tilt's errors put right, how far the phone has turned since. */
    String name = "";
    long atMs, ringUntil;
    double headingDeg, tiltDeg, turnedDeg;
    double[] lastAxis, cBefore;
    boolean frozeBefore;
    StarLock.Fix fixBefore;
    /** Where the ring was drawn last (window pixels; NaN: not drawn). */
    volatile float ringX = Float.NaN, ringY = Float.NaN;

    private LineUpUi(SkyWindowActivity a) {
        this.a = a;
    }

    /** Puts Line up on the Sky Window (from its build, once its views are made). */
    static LineUpUi attach(SkyWindowActivity a) {
        LineUpUi u = new LineUpUi(a);
        u.build();
        a.registerActivityLifecycleCallbacks(u.life);
        a.window.getOverlay().add(u.ring);
        a.window.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                u.ring.setBounds(0, 0, r - l, b - t);
            }
        });
        return u;
    }

    private void build() {
        button = TimeTravelUi.chip(a, "◎ Line up");
        button.setContentDescription("Line up: tap the bright light you see, and the labels move onto it");
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                arm(!armed);
            }
        });
        button.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        blp.rightMargin = a.dp(8);
        a.overlay.addView(button, blp);
        // while armed, the next tap on the sky (under every panel and bar) is the bright light
        catcher = new View(a);
        catcher.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    int[] c = new int[2], w = new int[2];
                    v.getLocationOnScreen(c);
                    a.window.getLocationOnScreen(w);
                    tap(e.getX() + c[0] - w[0], e.getY() + c[1] - w[1]);
                }
                return true;
            }
        });
        catcher.setVisibility(View.GONE);
        a.overlay.addView(catcher, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void arm(boolean on) {
        armed = on;
        catcher.setVisibility(on ? View.VISIBLE : View.GONE);
        button.setText(on ? "◎ Tap it" : "◎ Line up");
        TimeTravelUi.chipOn(button, on);
        if (on) toast("Tap the bright light you see: the Moon, a planet or a bright star");
        backOn(on);
    }

    /** While it waits for a tap, Back stops waiting (and doesn't leave the window). */
    OnBackInvokedCallback backCb;

    void backOn(boolean on) {
        if (on && backCb == null) {
            backCb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    arm(false);
                }
            };
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCb);
        } else if (!on && backCb != null) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCb);
            backCb = null;
        }
    }

    /** Lining up makes sense: the real sky now, no star lock, something bright up. */
    boolean wanted() {
        if (a.place == null || a.offsetMs != 0 || a.locked() || a.readings.size() == 0) return false;
        // not over a list (Find, In view, Coming up): it would sit on its rows
        if (shown(a.findBox) || shown(a.inViewBox) || (a.timeTravel != null && shown(a.timeTravel.panel))) return false;
        if (a.deepSky != null && shown(a.deepSky.panel)) return false; // 3.12 Deep sky: nor over Where in our galaxy?
        SkyWindow.Sky s = a.sky;
        if (s == null) return false;
        for (SkyWindow.Item it : s.items) if (LineUp.bright(it) && it.altDeg > 0) return true;
        return false;
    }

    /** The button shown or hidden at once (a list opened or closed), not at the next tick. */
    void refresh() {
        if (!resumed) return;
        main.removeCallbacks(tick);
        main.post(tick);
    }

    static boolean shown(View v) {
        return v != null && v.getVisibility() == View.VISIBLE;
    }

    /** A tap at window pixels (x, y): the nearest bright thing lined up on. */
    void tap(float x, float y) {
        SkyWindow.View v = a.lastView;
        SkyWindow.Sky s = a.sky;
        Locator.Place p = a.place;
        if (v == null || s == null || p == null) return;
        double[] d = v.enuAt(x, y);
        SkyWindow.Item it = LineUp.nearest(s.items, d);
        if (it == null) {
            toast("Nothing bright near there. Tap right on the Moon, a planet or a bright star");
            return;
        }
        LineUp.Turn t = LineUp.correction(v.viewToEnu, d, enuNow(it, a.now(), p.latDeg, p.lonDeg));
        if (t == null) {
            toast("Hold the phone upright, not on its side, and tap again");
            return;
        }
        if (name.isEmpty()) {
            cBefore = a.C;
            frozeBefore = a.yawFrozen;
            fixBefore = a.fix;
            headingDeg = 0;
            tiltDeg = 0;
        }
        // from now the gyro carries it, not the compass (as a star lock does)
        a.yawFrozen = true;
        a.C = Rot.mul(t.R, a.C);
        name = it.name;
        headingDeg += t.headingDeg;
        tiltDeg += t.tiltDeg;
        atMs = System.currentTimeMillis();
        turnedDeg = 0;
        lastAxis = null;
        ringUntil = SystemClock.uptimeMillis() + RING_MS; // the ring by the animation clock
        ringX = ringY = Float.NaN;
        // the window draws again with every reading of the sensors, which fades the ring; once more at its end, to clear it
        a.window.postInvalidateDelayed(RING_MS + 50);
        arm(false);
        toast("Lined up on " + it.name);
        a.updatePill();
        a.window.invalidate();
    }

    /** A fix in force. */
    boolean held() {
        return !name.isEmpty();
    }

    /** "◎ Lined up on Jupiter · the compass was 6° off". */
    String pill() {
        long min = (System.currentTimeMillis() - atMs) / 60_000L;
        return String.format(Locale.US, "◎ Lined up on %s · the compass was %.0f° off%s", name, Math.abs(headingDeg), min >= 1 ? " · " + min + " min ago" : "");
    }

    /** The fix let go: a star lock took over ({@code keep}), or the gyro may have drifted (back to the compass). */
    void drop(boolean keep) {
        if (!held()) return;
        if (!keep && a.fix == fixBefore) {
            a.C = cBefore != null ? cBefore : new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
            a.yawFrozen = frozeBefore;
        }
        name = "";
        ringUntil = 0;
        a.updatePill();
        a.window.invalidate();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (held()) {
                if (a.fix != fixBefore) drop(true);
                else if (!LineUp.holds(System.currentTimeMillis() - atMs, turnedDeg)) drop(false);
                else a.updatePill();
            }
            boolean want = wanted() || armed;
            if (want != (button.getVisibility() == View.VISIBLE)) button.setVisibility(want ? View.VISIBLE : View.GONE);
            if (!want && armed) arm(false);
            if (resumed) main.postDelayed(this, TICK_MS);
        }
    };

    static double[] enuNow(SkyWindow.Item it, long utc, double latDeg, double lonDeg) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        if (it.kind == SkyWindow.Kind.MOON) return Astro.moonEnu(utc, lat, lon);
        if (it.dir != null) {
            double[] e = new double[3];
            Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(utc), lat, lon), it.dir[0], it.dir[1], it.dir[2], e);
            return e;
        }
        return it.enu;
    }

    /** The ring round the thing lined up on, for a few seconds; and, every frame, how far the phone has turned. */
    final class Ring extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Ring() {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(SkyWindowActivity.GREEN);
        }

        @Override
        public void draw(Canvas c) {
            SkyWindow.View v = a.lastView;
            if (!held() || v == null) return;
            // the phone's turning since the fix: each frame's step in where it points
            double[] ax = v.axis();
            if (lastAxis != null) turnedDeg += Astro.sep(lastAxis, ax) / Astro.DEG;
            lastAxis = ax;
            long now = SystemClock.uptimeMillis();
            Locator.Place p = a.place;
            SkyWindow.Sky s = a.sky;
            if (now > ringUntil || p == null || s == null) return;
            SkyWindow.Item it = s.find(name);
            double[] px = new double[2];
            if (it == null || !v.project(enuNow(it, a.now(), p.latDeg, p.lonDeg), px)) return;
            ringX = (float) px[0];
            ringY = (float) px[1];
            paint.setStrokeWidth(a.dp(3));
            paint.setAlpha((int) Math.min(255, 255 * (ringUntil - now) / 1500.0));
            c.drawCircle(ringX, ringY, a.dp(30), paint);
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
            // the window starts again by the compass (its own resume forgets every fix)
            name = "";
            if (armed) arm(false);
            resumed = true;
            main.removeCallbacks(tick);
            main.post(tick);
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
