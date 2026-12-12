package com.brandon.nightsky;

import android.content.Context;

import com.brandon.nightsky.processing.EyeCount;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.io.File;
import java.util.TimeZone;

/**
 * 3.12 Watch count: the meteors you count on the Pixel Watch while the phone photographs (see {@link EyeCount}). The
 * watch sends its tally over the watch link; the phone keeps it by night in its own files ("eye-count.json"), and tells
 * the watch back how many taps it has, and when it's a shower's dark night (so the watch offers the count, and opens it
 * by itself while a Meteors session runs). The shower picture puts the count beside the camera's meteors afterwards.
 */
final class WatchMeteors {
    private WatchMeteors() {}

    static final String FILE = "eye-count.json";
    /** Dark enough to count meteors: the Sun this far down (degrees). */
    static final double DARK_DEG = -12;

    private static EyeCount.Book book;
    /** The count heard last, and how many taps the phone has of it (what the watch is told). */
    private static String lastId = "";
    private static int lastN;

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    static synchronized EyeCount.Book book(Context c) {
        if (book == null) {
            book = EyeCount.Book.fromJson(VariableWatch.read(file(c)));
            if (!book.counts.isEmpty()) {
                EyeCount.Count last = book.counts.get(book.counts.size() - 1);
                lastId = last.id;
                lastN = last.taps.size();
            }
        }
        return book;
    }

    /** A tally from the watch (on the link's thread): kept, and the next status says how many taps the phone has. */
    static synchronized void heard(Context c, JsonTree.Obj m, long now) {
        EyeCount.Count k = book(c).heard(m.str("id", ""), m.lng("t0", 0), m.integer("from", 0), m.str("taps", ""),
                m.str("open", ""), now, TimeZone.getDefault());
        if (k == null) return;
        lastId = k.id;
        lastN = k.taps.size();
        MeteorWatchUi.write(file(c), book.toJson());
    }

    /** A night's count (every count of that night put together), or null. */
    static synchronized EyeCount.Count night(Context c, String night) {
        return book(c).night(night);
    }

    /** For the tests: forget what was heard (the file too). */
    static synchronized void forget(Context c) {
        book = null;
        lastId = "";
        lastN = 0;
        //noinspection ResultOfMethodCallIgnored
        file(c).delete();
    }

    /**
     * Into the watch's status: what the phone has of the count ("eye"), and on a shower's dark night its name ("count";
     * "auto" while a Meteors session runs, for the watch to open the count by itself). What of it counts as a change.
     */
    static String status(Context c, Json j, Locator.Place place, boolean meteorSession, long now) {
        String sig;
        synchronized (WatchMeteors.class) {
            book(c);
            sig = lastId + ":" + lastN;
            if (!lastId.isEmpty()) j.obj("eye").put("id", lastId).put("n", lastN).end();
        }
        if (place != null && !Double.isNaN(place.latDeg) && !Double.isNaN(place.lonDeg)
                && Tonight.sunAlt(now, place.latDeg, place.lonDeg) <= DARK_DEG) {
            MeteorShowers.Shower s = EyeCount.busiest(now, place.latDeg);
            if (s != null) {
                j.obj("count").put("shower", s.name).put("auto", meteorSession).end();
                sig += "|" + s.code + "|" + meteorSession;
            }
        }
        return sig;
    }
}
