package com.brandon.nightsky;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;

import com.brandon.nightsky.processing.LoopChart;
import com.brandon.nightsky.processing.Master;
import com.brandon.nightsky.processing.PlanetLoop;
import com.brandon.nightsky.processing.SessionLibrary;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkySolver;
import com.brandon.nightsky.processing.Tonight;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12), the phone's side of {@link PlanetLoop}: the family's loop kept in the app's files (and
 * copied to Documents/NightSky as mars_loop.json and mars_loop.csv each time it grows), the photos looked at for Mars,
 * the Sky Window's points, the chart drawn, the Sky Hunt's cards caught and the home screen's line.
 */
final class MarsWatch {
    private MarsWatch() {}

    /** Where the loop is kept, in the app's own files. */
    static File dir(Context c) {
        return new File(c.getFilesDir(), "mars");
    }

    /** (robot seam) How far the MarsLoop robot's clock runs ahead of the phone's (ms): always 0 on a phone. */
    static volatile long robotAheadMs;

    /** The phone's clock (robot seam: plus {@link #robotAheadMs}, 0 on a phone). */
    static long now() {
        return System.currentTimeMillis() + robotAheadMs;
    }

    private static final Object LOCK = new Object();
    private static final PlanetLoop.Loop[] seasons = new PlanetLoop.Loop[4];
    private static final long[] seasonDay = new long[4];

    /** Planet {@code k}'s loop round now ({@link PlanetLoop#season}), worked out once a day. */
    static PlanetLoop.Loop season(int k) {
        long day = now() / 86_400_000L;
        synchronized (seasons) {
            if (seasons[k] == null || seasonDay[k] != day) {
                seasons[k] = PlanetLoop.season(k, PlanetLoop.jdTt(now()));
                seasonDay[k] = day;
            }
            return seasons[k];
        }
    }

    /**
     * Whether a session can hold a point of the loop: developed (not star trails, a rehearsal or several nights merged),
     * plate-solved, in this loop's season, with Mars inside its picture.
     */
    static boolean offered(SessionLibrary.Entry e) {
        try {
            if (e == null || !e.developed() || e.trails || e.rehearsal || e.startMs <= 0) return false;
            PlanetLoop.Loop L = season(PlanetLoop.MARS);
            if (Double.isNaN(L.oppositionJd)) return false;
            double t = PlanetLoop.jdTt(e.startMs + Math.max(0, e.durationSec) * 500L);
            if (Math.abs(t - L.oppositionJd) > PlanetLoop.SEASON_DAYS) return false;
            Master.Meta m = e.developMaster();
            if (m == null || m.trails || m.sessions.size() > 1 || (m.merge != null && !m.merge.isEmpty())) return false;
            SkySolver.Solution s = m.solution();
            if (s == null) return false;
            double[] p = s.pixel(PlanetLoop.at(PlanetLoop.MARS, t).dir);
            return p != null && p[0] >= 0 && p[1] >= 0 && p[0] <= s.model.width && p[1] <= s.model.height;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** The loop as it stands: its points, both planets' seasons, the distance its points give, and what was just added. */
    static final class State {
        PlanetLoop.Diary diary;
        PlanetLoop.Loop mars, jupiter;
        PlanetLoop.Distance dist;
        List<PlanetLoop.Point> added;
        /** Sky Hunt cards new or caught again this time. */
        List<String> cards;
    }

    /** The loop as kept, nothing looked at. */
    static State read(Context c) {
        State s = new State();
        s.mars = season(PlanetLoop.MARS);
        s.jupiter = season(PlanetLoop.JUPITER);
        synchronized (LOCK) {
            s.diary = PlanetLoop.Diary.read(dir(c));
        }
        s.dist = PlanetLoop.distance(s.diary.points, s.mars);
        s.added = new java.util.ArrayList<PlanetLoop.Point>();
        s.cards = new java.util.ArrayList<String>();
        return s;
    }

    /**
     * Looks for Mars in the developed sessions not looked at yet, keeps what it finds (a point a night), copies the loop
     * to Documents/NightSky when it grew and catches the cards it earned. Off the main thread.
     */
    static State update(Context c) {
        TimeZone z = TimeZone.getDefault();
        State s = new State();
        s.mars = season(PlanetLoop.MARS);
        s.jupiter = season(PlanetLoop.JUPITER);
        synchronized (LOCK) {
            File d = dir(c);
            s.diary = PlanetLoop.Diary.read(d);
            int tried = s.diary.tried.size();
            s.added = PlanetLoop.scan(s.diary, SessionController.sessionsRoot(c), SkyCatalog.get(c), s.mars, z);
            if (!s.added.isEmpty() || s.diary.tried.size() != tried) {
                try {
                    s.diary.write(d, z);
                } catch (IOException e) {
                    android.util.Log.w("NightSky", "mars loop", e);
                }
            }
        }
        s.dist = PlanetLoop.distance(s.diary.points, s.mars);
        s.cards = new java.util.ArrayList<String>();
        if (!s.added.isEmpty()) {
            export(c, s.diary);
            s.cards = catchCards(c, s);
        }
        return s;
    }

    /**
     * A Sky Window point: kept if it's tonight's first (a photo's point beats it), copied to Documents/NightSky, the cards
     * caught. Returns its number in the loop, or minus the number of tonight's point that stays. Off the main thread.
     */
    static int addWindow(Context c, PlanetLoop.Point p) {
        TimeZone z = TimeZone.getDefault();
        State s = new State();
        int n;
        synchronized (LOCK) {
            File d = dir(c);
            s.diary = PlanetLoop.Diary.read(d);
            n = s.diary.add(p, z);
            if (n > 0) {
                try {
                    s.diary.write(d, z);
                } catch (IOException e) {
                    android.util.Log.w("NightSky", "mars loop", e);
                }
            }
        }
        if (n > 0) {
            s.mars = season(PlanetLoop.MARS);
            s.dist = PlanetLoop.distance(s.diary.points, s.mars);
            export(c, s.diary);
            catchCards(c, s);
        }
        return n;
    }

    /** Whether tonight (noon to noon) has its point already. */
    static boolean doneTonight(Context c, long nowMs) {
        synchronized (LOCK) {
            return PlanetLoop.Diary.read(dir(c)).on(ShowerPicture.nightOf(nowMs, TimeZone.getDefault())) != null;
        }
    }

    /** The home screen's line for tonight, or null ({@link PlanetLoop#tonight}). */
    static String tonight(Context c, Tonight t, long nowMs) {
        try {
            PlanetLoop.Loop L = season(PlanetLoop.MARS);
            if (Double.isNaN(L.oppositionJd) || Math.abs(PlanetLoop.jdTt(nowMs) - L.oppositionJd) > PlanetLoop.SEASON_DAYS) return null;
            return PlanetLoop.tonight(t, L, nowMs, doneTonight(c, nowMs));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The chart of the loop, {@code width} px wide. */
    static LoopChart.Chart plan(Context c, State s, int width) {
        return LoopChart.plan(s.mars, s.jupiter, s.diary, s.dist, SkyCatalog.get(c), width, TimeZone.getDefault());
    }

    static Bitmap draw(LoopChart.Chart ch) {
        Bitmap b = Bitmap.createBitmap(ch.w, ch.h, Bitmap.Config.ARGB_8888);
        LoopChart.paint(new CanvasPainter(b), ch);
        return b;
    }

    /** The Sky Hunt's cards the loop has earned, caught (a card's face: the chart). Returns the ones newly caught. */
    private static List<String> catchCards(Context c, State s) {
        List<String> fresh = new java.util.ArrayList<String>();
        List<String> earned = PlanetLoop.cardsEarned(s.diary, s.mars, s.dist);
        if (earned.isEmpty()) return fresh;
        Bitmap snap = null;
        try {
            if (s.jupiter == null) s.jupiter = season(PlanetLoop.JUPITER);
            snap = draw(plan(c, s, Hunt.SNAP));
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("NightSky", "mars loop card", e);
        }
        try {
            for (String id : earned) {
                SkyHunt.Outcome o = Hunt.catchDay(c, id, snap);
                if (o != null && o.fresh) fresh.add(id);
            }
        } catch (RuntimeException e) {
            android.util.Log.w("NightSky", "mars loop card", e);
        } finally {
            if (snap != null) snap.recycle();
        }
        return fresh;
    }

    // ------------------------------------------------------------------------------------------------
    // Documents/NightSky

    /** The loop's JSON and its table in Documents/NightSky, written over the app's own earlier copies. */
    static void export(Context c, PlanetLoop.Diary d) {
        try {
            replaceDocument(c, PlanetLoop.JSON, "application/json", d.toJson());
            replaceDocument(c, PlanetLoop.CSV, "text/csv", d.toCsv(TimeZone.getDefault()));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("NightSky", "mars loop: Documents/NightSky", e);
        }
    }

    /** A file in Documents/NightSky: one all season, written over the app's earlier copy when there is one. */
    static Uri replaceDocument(Context c, String name, String mime, final String text) throws IOException {
        ContentResolver cr = c.getContentResolver();
        Uri coll = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri found = null;
        Cursor q = null;
        try {
            q = cr.query(coll, new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND ("
                            + MediaStore.MediaColumns.RELATIVE_PATH + "=? OR " + MediaStore.MediaColumns.RELATIVE_PATH + "=?)",
                    new String[]{name, MediaSaver.DOCS_DIR + "/", MediaSaver.DOCS_DIR}, null);
            if (q != null && q.moveToFirst()) found = ContentUris.withAppendedId(coll, q.getLong(0));
        } catch (RuntimeException e) {
            found = null;
        } finally {
            if (q != null) q.close();
        }
        if (found != null) {
            OutputStream os = null;
            try {
                os = cr.openOutputStream(found, "wt");
            } catch (IOException | RuntimeException e) {
                os = null;
            }
            if (os != null) {
                try {
                    os.write(text.getBytes("UTF-8"));
                } finally {
                    os.close();
                }
                return found;
            }
        }
        return MediaSaver.saveDocument(c, name, mime, new MediaSaver.Writer() {
            @Override
            public void write(OutputStream os) throws IOException {
                os.write(text.getBytes("UTF-8"));
            }
        });
    }
}
