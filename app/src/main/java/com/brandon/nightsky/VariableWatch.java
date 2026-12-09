package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.FrameStore;
import com.brandon.nightsky.processing.LightCurve;
import com.brandon.nightsky.processing.PostProcessor;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SessionSky;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.StarBrackets;
import com.brandon.nightsky.processing.Stats;
import com.brandon.nightsky.processing.VariableStars;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Demon Star (3.11), while a session is developed and its short frames are still here: Algol, Betelgeuse and T CrB
 * measured in them ({@link VariableStars}), kept in the session's folder as {@link #FILE}; Betelgeuse and T CrB added to
 * the winter diary; and the Sky Hunt cards the night earns caught. Never costs the photo: anything that goes wrong is
 * only logged.
 */
final class VariableWatch {
    /** The session's measurements. */
    static final String FILE = "variables.json";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private VariableWatch() {}

    /**
     * Measures the session's variable stars; null when it couldn't (the log says why) or was stopped ({@code progress}
     * may be null). Call off the main thread.
     */
    static VariableStars.Session measure(Context c, SessionStore st, PostProcessor.Output o, SensorSpec sp, SessionSky sky, Progress progress) {
        long t0 = SystemClock.elapsedRealtime();
        try {
            if (o == null || o.trails || o.solution == null || o.solution.R == null || Double.isNaN(o.solutionJd)) {
                st.log("variable stars: not measured (the stars weren't matched to the catalogue)");
                return null;
            }
            List<StarBrackets.Frame> bf = StarBrackets.list(st, sp.width, sp.height);
            if (bf.isEmpty()) {
                st.log("variable stars: not measured (no short frames: bright stars are burnt white in the long ones)");
                return null;
            }
            BrightStars cat = sky != null && sky.catalog != null ? sky.catalog : SkyCatalog.get(c);
            if (cat == null) return null;
            // the stacked frames' turns and times, and the reference frame's, so each short frame's sky is known
            List<double[]> turns = new ArrayList<double[]>();
            double[] t = new double[o.frames.size()], ex = new double[o.frames.size()];
            int k = 0, ne = 0;
            double refT = Double.NaN;
            for (PostProcessor.FrameReport fr : o.frames) {
                if (fr.index == o.referenceUnit) refT = fr.t;
                if (fr.exposure > 0) ex[ne++] = fr.exposure;
                if (fr.R == null) continue;
                t[k++] = fr.t;
                turns.add(fr.R);
            }
            if (k == 0 || Double.isNaN(refT)) {
                st.log("variable stars: not measured (no lined-up frames)");
                return null;
            }
            double gap = 3 * Math.max(1, ne > 0 ? Stats.median(ex, ne) : 1);
            long refMs = Math.round((o.solutionJd - 2440587.5) * 86_400_000.0);
            List<VariableStars.Shot> shots = VariableStars.shotsFrom(bf, Arrays.copyOf(t, k), turns, refT, refMs, gap);
            if (shots.isEmpty()) {
                st.log("variable stars: not measured (no short frame between lined-up long ones)");
                return null;
            }
            VariableStars.Setup s = new VariableStars.Setup();
            s.width = sp.width;
            s.height = sp.height;
            s.cfa = sp.cfa.clone();
            s.white = sp.white;
            s.model = o.solution.model != null ? o.solution.model : o.model;
            s.solutionR = o.solution.R;
            s.hot = o.hot;
            s.shading = sp.shading != null && !sp.shading.isUnity() ? sp.shading : null;
            s.catalog = cat;
            // the place, to a tenth of a degree, only for how much the air dims a lower star; it goes nowhere
            if (sky != null && sky.located()) {
                s.latDeg = Math.round(sky.latDeg * 10) / 10.0;
                s.lonDeg = Math.round(sky.lonDeg * 10) / 10.0;
            }
            final FrameStore fs = StarBrackets.store(st, sp.width, sp.height);
            VariableStars.Session r = VariableStars.measure(s, shots, new VariableStars.Reader() {
                @Override
                public void read(VariableStars.Shot sh, short[] raw) throws IOException {
                    fs.read(sh.index, raw);
                }
            }, progress);
            if (r.watches.isEmpty()) {
                st.log("variable stars: none of them in the picture");
                return r;
            }
            st.writeText(FILE, VariableStars.toJson(r));
            for (VariableStars.Watch w : r.watches) {
                st.log(String.format(Locale.US, "variable stars: %s in %d frames (%d under cloud), %d comparison stars, colour term %.3f: %s",
                        w.star.name, w.used, w.cloudy, w.comps, w.colourTerm, w.line));
            }
            st.log(String.format(Locale.US, "variable stars: %d short frames measured (%d ms)", shots.size(), SystemClock.elapsedRealtime() - t0));
            addToDiary(c, st.dir.getName(), r);
            catchCards(c, st, r);
            return r;
        } catch (CancelledException e) {
            st.log("variable stars: stopped");
            return null;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            st.log("variable stars: couldn't be measured: " + e);
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the files

    /** A session's measurements, or null. */
    static VariableStars.Session load(File sessionDir) {
        String json = read(new File(sessionDir, FILE));
        if (json == null) return null;
        try {
            return VariableStars.fromJson(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Whether a session has measurements to show. */
    static boolean has(File sessionDir) {
        return sessionDir != null && new File(sessionDir, FILE).isFile();
    }

    /** The session measured last (its folder), or null: what the Sky Hunt's cards open on. */
    static File latest(Context c) {
        File best = null;
        long when = 0;
        File[] dirs = SessionController.sessionsRoot(c).listFiles();
        if (dirs == null) return null;
        for (File d : dirs) {
            File f = new File(d, FILE);
            if (f.isFile() && f.lastModified() > when) {
                when = f.lastModified();
                best = d;
            }
        }
        return best;
    }

    /**
     * Algol through the night of a session: its points with those of every other session that watched the same eclipse
     * (the plan's two), the light curve fitted on them all; null if it didn't watch one.
     */
    static VariableStars.Watch algolNight(Context c, File sessionDir, VariableStars.Session s) {
        VariableStars.Watch a = s == null ? null : s.get(VariableStars.ALGOL);
        if (a == null || a.predictedMs == 0) return null;
        List<VariableStars.Session> all = new ArrayList<VariableStars.Session>();
        all.add(s);
        File[] dirs = SessionController.sessionsRoot(c).listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                if (d.equals(sessionDir) || !has(d)) continue;
                VariableStars.Session o = load(d);
                VariableStars.Watch w = o == null ? null : o.get(VariableStars.ALGOL);
                if (w != null && Math.abs(w.predictedMs - a.predictedMs) <= 2 * 60_000L) all.add(o);
            }
        }
        return VariableStars.algolNight(all);
    }

    static File diaryDir(Context c) {
        return new File(c.getFilesDir(), "variables");
    }

    /** The winter diary's nights (Betelgeuse, T CrB). */
    static List<VariableStars.DiaryEntry> diary(Context c) {
        return VariableStars.diary(read(new File(diaryDir(c), "diary.json")));
    }

    /** The diary with this session's nights in it, kept as JSON and as a table for a spreadsheet. */
    private static void addToDiary(Context c, String session, VariableStars.Session r) throws IOException {
        File d = diaryDir(c);
        if (!d.isDirectory() && !d.mkdirs()) throw new IOException("Cannot create " + d);
        synchronized (VariableWatch.class) {
            String json = VariableStars.addToDiary(diary(c), r, session, TimeZone.getDefault());
            write(new File(d, "diary.json"), json);
            write(new File(d, "diary.csv"), VariableStars.diaryCsv(VariableStars.diary(json), TimeZone.getDefault()));
        }
    }

    /** The night's Sky Hunt cards, caught (Algol's with its light curve for a picture, Betelgeuse's with its diary). */
    private static void catchCards(Context c, SessionStore st, VariableStars.Session r) {
        VariableStars.Watch night = algolNight(c, st.dir, r);
        for (String id : VariableStars.cardsEarned(r, night)) {
            Bitmap snap = null;
            try {
                if (id.equals("var:algol")) snap = chart(night, Hunt.SNAP, Hunt.SNAP);
                else if (id.equals("var:betelgeuse")) snap = diaryChart(diary(c), Hunt.SNAP, Hunt.SNAP);
                SkyHunt.Outcome o = Hunt.catchDay(c, id, snap);
                if (o != null) st.log("variable stars: Sky Hunt " + id + (o.fresh ? ", a new card" : "") + (o.points > 0 ? ", +" + o.points : ""));
            } catch (RuntimeException e) {
                st.log("variable stars: Sky Hunt " + id + ": " + e);
            } finally {
                if (snap != null) snap.recycle();
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // pictures

    /** Algol's light curve, {@code width} wide. */
    static Bitmap chart(VariableStars.Watch w, int width) {
        return chart(w, width, Math.round(width * 0.64f));
    }

    /** Algol's light curve, {@code width} by {@code h} (square for a Sky Hunt card, whose face is cut square). */
    static Bitmap chart(VariableStars.Watch w, int width, int h) {
        Bitmap b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        LightCurve.Chart ch = new LightCurve.Chart();
        ch.ms = w.times();
        ch.v = w.values();
        ch.used = w.usedFlags();
        ch.fit = w.fit;
        ch.predictedMs = w.predictedMs;
        ch.zone = TimeZone.getDefault();
        LightCurve.paint(new CanvasPainter(b), width, h, ch);
        return b;
    }

    /** Betelgeuse's winter diary as a chart, {@code width} wide (the diary's other stars are left off it). */
    static Bitmap diaryChart(List<VariableStars.DiaryEntry> entries, int width) {
        return diaryChart(entries, width, Math.round(width * 0.6f));
    }

    static Bitmap diaryChart(List<VariableStars.DiaryEntry> entries, int width, int h) {
        Bitmap b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        LightCurve.paintDiary(new CanvasPainter(b), width, h, entries, TimeZone.getDefault());
        return b;
    }

    // ------------------------------------------------------------------------------------------------

    static String read(File f) {
        if (!f.isFile()) return null;
        try {
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[(int) Math.min(f.length(), 8 << 20)];
                int n = 0, r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                return new String(buf, 0, n, UTF8);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static void write(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes(UTF8));
        } finally {
            out.close();
        }
        if (!tmp.renameTo(f)) throw new IOException("Cannot write " + f);
    }
}
