package com.brandon.nightsky.watch;

import android.app.Activity;
import android.content.Context;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;

import com.brandon.nightsky.remote.JsonTree;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * The watch's meteor count (3.12 Watch count) as the robot sees it: the count kept on the watch, the face's ways of touch,
 * and real touches on the screen (a finger down and up, held, or swiped), as the watch's touch screen would send them. The
 * screen is laid out {@link #SIDE} pixels across (a Pixel Watch's) for each touch, so the buttons are where they're drawn.
 */
public final class CountProbe {
    private CountProbe() {}

    public static final int SIDE = 456;
    /** A hold this soon after a tap makes that tap the fireball (ms). */
    public static final long JOIN_MS = MeteorCount.JOIN_MS;

    private static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static MeteorCount count(Activity a) throws Exception {
        return (MeteorCount) get(a, "count");
    }

    private static DialView dial(Activity a) throws Exception {
        return (DialView) get(a, "dial");
    }

    public static boolean counting(Activity a) throws Exception {
        return count(a).on;
    }

    /** The count's id ("" before one began). */
    public static String id(Activity a) throws Exception {
        return count(a).id;
    }

    /** Each tap so far: {when (ms), 1 if a lone one, 1 if a fireball}. */
    public static List<long[]> taps(Activity a) throws Exception {
        List<long[]> out = new ArrayList<long[]>();
        for (long[] t : count(a).taps) out.add(t.clone());
        return out;
    }

    /** How many taps the phone says it has of this count (-1: not heard). */
    public static int phoneHas(Activity a) throws Exception {
        return count(a).phoneHas(WatchClient.get(a));
    }

    /** The face's ways of touch that are on: "dim holds swipes counting". */
    public static String ways(Activity a) {
        DialView.Face f = ((WatchActivity) a).face(System.currentTimeMillis());
        StringBuilder b = new StringBuilder();
        if (f.dim) b.append("dim ");
        if (f.holds) b.append("holds ");
        if (f.swipes) b.append("swipes ");
        if (f.counting) b.append("counting ");
        return b.toString().trim();
    }

    /** Whether the phone's status (as the watch last heard it) has this part ("count", "eye"). */
    public static boolean statusHas(Context c, String k) {
        JsonTree.Obj s = WatchClient.get(c).status();
        return s != null && s.obj(k) != null;
    }

    /** A field of a part of the phone's status ("" for none). */
    public static String status(Context c, String k, String field) {
        JsonTree.Obj s = WatchClient.get(c).status();
        JsonTree.Obj o = s != null ? s.obj(k) : null;
        return o != null ? o.str(field, "") : "";
    }

    // ---- touches

    private static long downAt;

    /** Where the button with this label is (fractions of the screen), or null. */
    public static float[] button(Activity a, String label) throws Exception {
        WatchActivity w = (WatchActivity) a;
        w.refresh();
        DialView d = dial(a);
        d.draw(SIDE);
        DialView.Face f = d.face();
        @SuppressWarnings("unchecked")
        List<RectF> hit = (List<RectF>) get(d, "hit");
        for (int i = 0; i < f.buttons.size() && i < hit.size(); i++) {
            if (f.buttons.get(i).label.equals(label)) return new float[]{hit.get(i).centerX() / SIDE, hit.get(i).centerY() / SIDE};
        }
        return null;
    }

    private static void send(Activity a, int action, float fx, float fy) throws Exception {
        WatchActivity w = (WatchActivity) a;
        w.refresh();
        DialView d = dial(a);
        // laid out and drawn as the watch shows it: the buttons where the finger finds them
        d.draw(SIDE);
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downAt = now;
        MotionEvent e = MotionEvent.obtain(downAt, now, action, fx * SIDE, fy * SIDE, 0);
        try {
            d.dispatchTouchEvent(e);
        } finally {
            e.recycle();
        }
    }

    /** A finger down at (fx, fy), fractions of the screen across and down. */
    public static void down(Activity a, float fx, float fy) throws Exception {
        send(a, MotionEvent.ACTION_DOWN, fx, fy);
    }

    /** The finger moved to (fx, fy). */
    public static void move(Activity a, float fx, float fy) throws Exception {
        send(a, MotionEvent.ACTION_MOVE, fx, fy);
    }

    /** The finger up at (fx, fy). */
    public static void up(Activity a, float fx, float fy) throws Exception {
        send(a, MotionEvent.ACTION_UP, fx, fy);
    }
}
