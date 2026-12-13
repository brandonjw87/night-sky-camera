package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.AnimatedWebp;
import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SunDiary;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSpin;
import com.brandon.nightsky.processing.SunSpinMovie;
import com.brandon.nightsky.processing.SunSpots;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sun's spin (3.11): Galileo's sunspot experiment of 1612-13, done with the Sunshot's diary ({@link SunSpin}). The
 * groups' tracks drawn on the disk as Galileo drew them, how fast the Sun turns as each group measures it, Galileo's
 * proof that the spots are on the Sun, the race between its equator and the groups further out, the movie of it
 * turning ({@link SunSpinMovie}) and what to shoot next. This screen never opens the camera: everything comes from
 * Sunshots already taken, after "My solar filter is on". The Sunshot keeps each day's spin frame ({@link #saveFrame})
 * and shows this screen's box ({@link #box}).
 */
public final class SunSpinActivity extends Activity {
    private static final String TAG = "NightSky";
    /** The spin frames' folder in the app's files, and the last movie's flip book there. */
    static final String DIR = "sunspin", MOVIE = "movie.webp";
    static final int SIDE = SunSpinMovie.SIDE;
    /** The movie's frames: the spin frame with a strip for its caption under it. */
    static final int STRIP = 64, MOVIE_H = SIDE + STRIP;
    /** The tracks drawn on the disk: the last month's, at most this many. */
    static final int MAX_TRACKS = 8;
    static final double MONTH_MS = 30 * 86_400_000.0;
    /** The tracks' colours on the disk. */
    static final int[] COLOURS = {0xFF0D47A1, 0xFF1B5E20, 0xFF6A1B9A, 0xFFB71C1C, 0xFF00695C, 0xFF4E342E, 0xFFAD1457, 0xFF37474F};

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<SunDiary.Entry> diary;
    private SunSpin.Report report;
    private ImageView movieView;
    private TextView movieText;
    private ProgressBar movieBar;
    private Button make, watch;
    private Uri smoothUri;
    private volatile boolean cancelled;
    private volatile Thread job;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        diary = SunDiary.fromJson(prefs.sunDiary());
        report = SunSpin.report(diary);
        build();
        // a diary kept before this screen came may have earned cards already
        catches(report.cards);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelled = true;
        stopMovie();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(DayUi.BG);
        LinearLayout col = ui.column();
        col.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(28));
        sv.addView(col);
        setContentView(sv);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(0, i.top, 0, i.bottom);
                return in;
            }
        });

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ui.text("THE SUN'S SPIN", 26, DayUi.ORANGE, true);
        title.setLetterSpacing(0.12f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = ui.button("Done", false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(close);
        col.addView(top);
        col.addView(ui.text("Galileo's experiment of 1612, from your own Sunshots: follow the spots across the Sun and time its turn.", 15,
                DayUi.INK, false), ui.gap(4));

        // the disk, with the groups' tracks
        LinearLayout disk = ui.card();
        disk.addView(ui.kicker("YOUR SPOTS ON THE SUN", DayUi.ORANGE));
        disk.addView(new SpinDisk(this, report, latestFrame()), ui.gap(8));
        disk.addView(ui.text(report.tracks.isEmpty()
                ? "Your groups will be drawn here, each day's place joined to the next, as Galileo drew them in 1612."
                : "Each dot is a group on one day, where your Sunshot saw it, joined day to day. North is up: groups come round the "
                + "left-hand edge and ride across to the right as the Sun turns. Hollow dots were too near the edge to measure.",
                13, DayUi.SUB, false), ui.gap(6));
        col.addView(disk, ui.gap(14));

        // how fast it turns
        LinearLayout turn = ui.card();
        turn.addView(ui.kicker("HOW FAST IT TURNS", DayUi.ORANGE));
        turn.addView(ui.text(turnWords(), 15, DayUi.INK, false), ui.gap(6));
        String others = groupsWords();
        if (!others.isEmpty()) turn.addView(ui.text(others, 13, DayUi.SUB, false), ui.gap(8));
        col.addView(turn, ui.gap(14));

        // Galileo's proof
        LinearLayout gal = ui.card();
        gal.addView(ui.kicker("GALILEO'S PROOF", DayUi.ORANGE));
        String gw = SunSpin.galileoWords(report.galileo);
        gal.addView(ui.text(gw.isEmpty() ? "Were the spots on the Sun, or little moons circling close to it? Galileo saw them slow down and squeeze "
                + "thin as a thread near the edge, just as marks on a turning ball do. To check it yourself, catch one group far out, 60° or more "
                + "from the middle (a day or two before it goes round the right-hand edge), and twice near the middle." : gw, 15, DayUi.INK, false),
                ui.gap(6));
        if (report.galileo != null && report.galileo.height != null && !report.galileo.height.speeds.isEmpty()) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(190));
            lp.topMargin = ui.dp(8);
            gal.addView(new SpeedChart(this, report.galileo.height), lp);
            gal.addView(ui.text("Each dot: how fast " + report.galileo.name() + " crossed the picture between two days, against how far out it was. "
                    + "On the Sun it slows right down near the edge (the orange line); floating a twentieth of the Sun's width above it, it "
                    + "wouldn't slow as much (the blue line).", 13, DayUi.SUB, false), ui.gap(4));
        }
        col.addView(gal, ui.gap(14));

        // the equator's race and the whole curve
        LinearLayout race = ui.card();
        race.addView(ui.kicker("THE EQUATOR'S RACE", DayUi.ORANGE));
        String rw = SunSpin.raceWords(report.race);
        race.addView(ui.text(rw.isEmpty() ? "The Sun isn't solid. Measure two groups well (each to 1.5%), 12° or more of latitude apart, and see "
                + "which turns faster: the one nearer the Sun's equator should win." : rw, 15, DayUi.INK, false), ui.gap(6));
        String cw = SunSpin.curveWords(report.curve);
        race.addView(ui.text(cw.isEmpty() ? "With eight or more groups measured you can draw Carrington's curve: how the Sun's turn slows away "
                + "from its equator." : cw, 14, DayUi.INK, false), ui.gap(8));
        col.addView(race, ui.gap(14));

        // the movie
        col.addView(movieCard(), ui.gap(14));

        // what to shoot next
        LinearLayout next = ui.card();
        next.addView(ui.kicker("WHAT TO SHOOT NEXT", DayUi.ORANGE));
        next.addView(ui.text(SunSpin.next(report, System.currentTimeMillis(), TimeZone.getDefault()), 15, DayUi.INK, false), ui.gap(6));
        col.addView(next, ui.gap(14));

        // safety: this screen never opens the camera, but the Sunshots it needs do
        LinearLayout safe = ui.card(DayUi.RED);
        safe.addView(ui.kicker("SAFETY FIRST", DayUi.RED));
        String[] rules = {
                "This screen never opens the camera: it works only from the Sunshots you've already taken. Make the movie and the charts indoors.",
                "On a project lasting many days, check the solar film before every Sunshot: hold it up to a lamp (never to the Sun) and look for "
                        + "pinholes and creases. If it's damaged, put on new film.",
                "Never look at the Sun, kids only with a grown-up, and don't leave the phone pointing at the Sun between shots.",
        };
        for (String r : rules) safe.addView(ui.text("• " + r, 14, DayUi.INK, false), ui.gap(6));
        col.addView(safe, ui.gap(14));

        // who found it out
        LinearLayout hist = ui.card();
        hist.addView(ui.kicker("WHO FOUND IT OUT", DayUi.ORANGE));
        hist.addView(ui.text("Thomas Harriot drew sunspots through a telescope first, in December 1610, but never published his drawings. "
                + "Johannes Fabricius printed first, in 1611: the spots move, so the Sun turns.\n\n"
                + "Christoph Scheiner thought the spots were little moons circling close to the Sun. Galileo traced the Sun's image on paper day "
                + "after day in 1612 (38 drawings from 2 June to 8 July) and showed they're on it: near the edge they squeeze thin as a thread and "
                + "slow down, exactly as marks on a turning ball do. His answer for the turn: about a lunar month. Galileo had paper and patience; "
                + "your phone does his experiment in a week.\n\n"
                + "Scheiner timed spots at 25 to 28 days and never knew why they didn't agree. It took 230 years to find out: from 1853 to 1861 "
                + "Richard Carrington followed 954 groups and found the Sun isn't solid. Near its equator it turns faster than further out, and "
                + "its equator laps the 30° latitudes about once every 17 months.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(hist, ui.gap(14));
    }

    /** The best-measured group's words, Galileo's way first, and how sure. */
    private String turnWords() {
        SunSpin.Track b = report.best;
        if (b == null) {
            if (report.tracks.isEmpty()) {
                return "Your diary has no groups on the Sun's map yet. Shoot the Sun on two clear days three or more days apart, and the diary "
                        + "will time its turn from how far the spots have moved.";
            }
            return SunSpin.words(report.tracks.get(report.tracks.size() - 1));
        }
        String sure = SunSpin.sureWords(b);
        return SunSpin.words(b) + (sure.isEmpty() ? "" : "\n\n" + sure);
    }

    /** The other groups, a line each (the latest dozen). */
    private String groupsWords() {
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, report.tracks.size() - 12);
        for (int i = from; i < report.tracks.size(); i++) {
            SunSpin.Track k = report.tracks.get(i);
            if (k == report.best) continue;
            double lat = k.lat();
            String where = Math.abs(lat) < 0.5 ? "on the equator" : String.format(Locale.US, "%.0f° %s", Math.abs(lat), lat >= 0 ? "north" : "south");
            if (sb.length() > 0) sb.append('\n');
            if (k.fit != null) {
                sb.append(String.format(Locale.US, "%s, %s: a turn in %.1f days as we see it, %.1f%% off the textbook%s.", k.name(), where, k.fit.tSyn,
                        100 * Math.abs(k.fit.off), k.changing ? " (it changed shape as it went)" : ""));
            } else {
                sb.append(String.format(Locale.US, "%s, %s: seen on %s; catch it again a few days later to time it.", k.name(), where,
                        k.seen.size() == 1 ? "one day" : k.seen.size() + " days"));
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // the movie

    private LinearLayout movieCard() {
        LinearLayout box = ui.card();
        box.addView(ui.kicker("THE SUN SPINNING", DayUi.ORANGE));
        final List<SunSpinMovie.Day> days = SunSpinMovie.days(diary);
        String words;
        if (days.size() < 2) {
            words = "Each Sunshot from now on keeps a spin frame: the Sun turned north up and made the same size every day. Two or more make a "
                    + "movie of the Sun turning; five or more over a week earn its card." + (days.size() == 1 ? " You have one so far." : "");
        } else {
            double span = (days.get(days.size() - 1).ms - days.get(0).ms) / 86_400_000.0;
            words = String.format(Locale.US, "%d Sunshots have a spin frame, over %.0f days. The movie plays them as a flip book, as Galileo's "
                    + "drawings would if you riffled them, and smoothly, with the days between worked out from the Sun's own turn.%s", days.size(), span,
                    SunSpinMovie.card(days) ? "" : " Five or more over a week earn its card.");
        }
        movieText = ui.text(words, 14, DayUi.INK, false);
        box.addView(movieText, ui.gap(6));
        // the flip book plays here: as wide as the card, as tall as its frames are
        movieView = new ImageView(this) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                int w = MeasureSpec.getSize(wSpec);
                setMeasuredDimension(w, w * MOVIE_H / SIDE);
            }
        };
        movieView.setBackgroundColor(Color.BLACK);
        movieView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        movieView.setVisibility(View.GONE);
        box.addView(movieView, ui.gap(10));
        movieBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        movieBar.setMax(1000);
        movieBar.setProgressTintList(ColorStateList.valueOf(DayUi.ORANGE));
        movieBar.setVisibility(View.GONE);
        box.addView(movieBar, ui.gap(10));
        make = ui.button("Make the movie", true);
        make.setEnabled(days.size() >= 2);
        make.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                makeMovie(days);
            }
        });
        box.addView(make, ui.gap(10));
        watch = ui.button("Watch the smooth movie", false);
        watch.setVisibility(View.GONE);
        watch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (smoothUri == null) return;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(smoothUri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (RuntimeException e) {
                    ui.toast("It's in Pictures/NightSky: open it from the gallery.");
                }
            }
        });
        box.addView(watch, ui.gap(8));
        // the last movie made, if there is one
        File last = new File(new File(getFilesDir(), DIR), MOVIE);
        if (last.isFile() && days.size() >= 2) play(last);
        return box;
    }

    /** Makes the flip book (an animated WebP, played here) and the smooth movie (an MP4), both saved in Pictures/NightSky. */
    private void makeMovie(final List<SunSpinMovie.Day> days) {
        if (job != null || days.size() < 2) return;
        make.setEnabled(false);
        movieBar.setVisibility(View.VISIBLE);
        movieBar.setProgress(0);
        movieText.setText("Making the flip book…");
        cancelled = false;
        final Context app = getApplicationContext();
        final File dir = new File(getFilesDir(), DIR);
        final File mp4 = new File(getCacheDir(), "sunspin.mp4");
        final boolean card = SunSpinMovie.card(days);
        final Progress smoothProgress = progress(0.25f, 1f);
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                Uri smooth = null;
                File flip = null;
                boolean noVideo = false;
                VideoEncoder enc = null;
                try {
                    final Framer fr = new Framer();
                    SunSpinMovie.Frames in = new SunSpinMovie.Frames() {
                        @Override
                        public int[] load(SunSpinMovie.Day d) {
                            return loadFrame(dir, d.file);
                        }
                    };
                    // the flip book: each day half a second, faded into
                    final AnimatedWebp webp = new AnimatedWebp(SIDE, MOVIE_H);
                    final ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int n = SunSpinMovie.flipBook(days, in, new SunSpinMovie.Out() {
                        @Override
                        public void frame(int[] argb, int ms, String caption) throws IOException {
                            if (cancelled) throw new CancelledException();
                            bos.reset();
                            if (!fr.draw(argb, caption).compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, bos)) throw new IOException("WebP encoding failed");
                            webp.add(bos.toByteArray(), ms);
                        }
                    });
                    if (n == 0) throw new IOException("the spin frames won't load");
                    byte[] wb = webp.toBytes();
                    flip = new File(dir, MOVIE);
                    File part = new File(dir, MOVIE + ".part");
                    FileOutputStream os = new FileOutputStream(part);
                    try {
                        os.write(wb);
                    } finally {
                        os.close();
                    }
                    if (!part.renameTo(flip)) throw new IOException("couldn't keep the flip book");
                    Date when = new Date();
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(when);
                    MediaSaver.saveWebp(app, wb, "SunSpin_" + stamp + "_flipbook", when);
                    smoothProgress.update("Turning the Sun", 0f);
                    // the smooth movie, if the phone can make one this size: six frames a day, twelve a second
                    if (Mp4Writer.factory.supports(SIDE, MOVIE_H)) {
                        enc = Mp4Writer.factory.open(mp4, SIDE, MOVIE_H, SunSpinMovie.FPS);
                        final VideoEncoder out = enc;
                        final long[] pts = {0};
                        SunSpinMovie.smooth(days, in, new SunSpinMovie.Out() {
                            @Override
                            public void frame(int[] argb, int ms, String caption) throws IOException {
                                int[] px = fr.pixels(argb, caption);
                                // a frame held longer (the last day's) is repeated: the movie keeps one steady pace
                                int copies = Math.max(1, Math.round(ms * SunSpinMovie.FPS / 1000f));
                                for (int i = 0; i < copies; i++) {
                                    out.frame(px, pts[0]);
                                    pts[0] += 1_000_000L / SunSpinMovie.FPS;
                                }
                            }
                        }, smoothProgress);
                        enc.finish();
                        enc = null;
                        smooth = MediaSaver.saveVideo(app, mp4, "SunSpin_" + stamp, when);
                    } else {
                        noVideo = true;
                    }
                } catch (CancelledException e) {
                    fail = "";
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    Log.w(TAG, "the Sun's spin movie", e);
                    fail = "The movie went wrong: " + e.getMessage();
                } finally {
                    if (enc != null) enc.close();
                    //noinspection ResultOfMethodCallIgnored
                    mp4.delete();
                }
                final String f = fail;
                final Uri u = smooth;
                final File fl = flip;
                final boolean nv = noVideo;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        job = null;
                        if (isFinishing() || isDestroyed()) return;
                        movieBar.setVisibility(View.GONE);
                        make.setEnabled(true);
                        make.setText("Make it again");
                        if (fl != null && fl.isFile()) play(fl);
                        if (f != null && u == null && fl == null) {
                            movieText.setText(f.isEmpty() ? "Stopped." : f);
                            return;
                        }
                        smoothUri = u;
                        watch.setVisibility(u != null ? View.VISIBLE : View.GONE);
                        movieText.setText(u != null ? "Saved in Pictures/NightSky: the flip book (an animated WebP) and the smooth movie (an MP4)."
                                : nv ? "The flip book is saved in Pictures/NightSky. This phone can't make the smooth movie at this size."
                                : "The flip book is saved in Pictures/NightSky." + (f != null && !f.isEmpty() ? " " + f : ""));
                        if (card) catches(Collections.singletonList("day:spinmovie"));
                    }
                });
            }
        }, "sunspin-movie");
        job = th;
        th.start();
    }

    private Progress progress(final float from, final float to) {
        return new Progress() {
            long last;

            @Override
            public void update(final String stage, final float fraction) {
                long now = SystemClock.elapsedRealtime();
                if (now - last < 200 && fraction > 0f && fraction < 1f) return;
                last = now;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (movieBar == null) return;
                        movieBar.setProgress(Math.round((from + (to - from) * fraction) * 1000));
                        movieText.setText(stage + "…");
                    }
                });
            }

            @Override
            public boolean cancelled() {
                return cancelled;
            }
        };
    }

    private void play(File f) {
        stopMovie();
        try {
            Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f));
            movieView.setImageDrawable(d);
            if (d instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) d).start();
            movieView.setVisibility(View.VISIBLE);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "the flip book won't play here", e);
        }
    }

    private void stopMovie() {
        if (movieView != null && movieView.getDrawable() instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) movieView.getDrawable()).stop();
    }

    /** A movie frame: the spin frame, its caption in a strip under it. */
    static final class Framer {
        final Bitmap bm = Bitmap.createBitmap(SIDE, MOVIE_H, Bitmap.Config.ARGB_8888);
        final Canvas cv = new Canvas(bm);
        final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] out = new int[SIDE * MOVIE_H];

        Framer() {
            big.setColor(0xFFFFB74D);
            big.setTextSize(26);
            big.setTypeface(Typeface.DEFAULT_BOLD);
            big.setTextAlign(Paint.Align.CENTER);
            small.setColor(0xFFBDBDBD);
            small.setTextSize(16);
            small.setTextAlign(Paint.Align.CENTER);
        }

        Bitmap draw(int[] frame, String caption) {
            bm.eraseColor(Color.BLACK);
            bm.setPixels(frame, 0, SIDE, 0, 0, SIDE, SIDE);
            // 3.12 captions fit: each line made smaller, never larger, if it would run off the frame
            String north = "North up · the spots ride left to right as the Sun turns";
            big.setTextSize(26);
            CanvasPainter.fit(big, caption, SIDE - 16);
            cv.drawText(caption, SIDE / 2f, SIDE + 28, big);
            small.setTextSize(16);
            CanvasPainter.fit(small, north, SIDE - 16);
            cv.drawText(north, SIDE / 2f, SIDE + 52, small);
            return bm;
        }

        int[] pixels(int[] frame, String caption) {
            draw(frame, caption).getPixels(out, 0, SIDE, 0, 0, SIDE, MOVIE_H);
            return out;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the cards

    /** Catches cards (those already caught are only kept), off the main thread, with the latest spin frame as their snapshot. */
    private void catches(final List<String> ids) {
        if (ids.isEmpty()) return;
        final Context app = getApplicationContext();
        final File dir = new File(getFilesDir(), DIR);
        final String latest = latestSpinFile();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap snap = null;
                try {
                    int[] px = loadFrame(dir, latest);
                    if (px != null) {
                        Bitmap bm = Bitmap.createBitmap(px, SIDE, SIDE, Bitmap.Config.ARGB_8888);
                        snap = Bitmap.createScaledBitmap(bm, Hunt.SNAP, Hunt.SNAP, true);
                        if (snap != bm) bm.recycle();
                    }
                } catch (RuntimeException | OutOfMemoryError e) {
                    Log.w(TAG, "the Sun's spin snapshot", e);
                }
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap);
                    BothSaw.afterCatch(SunSpinActivity.this, o, snap); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                    if (o == null || !(o.fresh || !o.badges.isEmpty() || !o.rankUp.isEmpty())) continue;
                    lines.addAll(o.lines());
                    if (best == null || o.points > best.points) best = o;
                }
                if (snap != null) snap.recycle();
                final SkyHunt.Outcome play = best;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || lines.isEmpty()) return;
                        if (play != null) HuntSounds.play(SunSpinActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "sunspin-hunt").start();
    }

    // ------------------------------------------------------------------------------------------------
    // the spin frames

    /** The newest diary day's spin frame's file name that's there ("" if none). */
    private String latestSpinFile() {
        File dir = new File(getFilesDir(), DIR);
        String best = "";
        long at = Long.MIN_VALUE;
        for (SunDiary.Entry e : diary) {
            if (e.spin == null || e.spin.isEmpty() || e.ms <= at || !new File(dir, e.spin).isFile()) continue;
            best = e.spin;
            at = e.ms;
        }
        return best;
    }

    /** The newest spin frame, for the disk's picture (null if none). */
    private Bitmap latestFrame() {
        String name = latestSpinFile();
        if (name.isEmpty()) return null;
        try {
            return BitmapFactory.decodeFile(new File(new File(getFilesDir(), DIR), name).getPath());
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    /** A spin frame's pixels (null if it isn't there or isn't one). */
    static int[] loadFrame(File dir, String name) {
        if (name == null || name.isEmpty()) return null;
        File f = new File(dir, name);
        if (!f.isFile()) return null;
        Bitmap bm = BitmapFactory.decodeFile(f.getPath());
        if (bm == null) return null;
        try {
            if (bm.getWidth() != SIDE || bm.getHeight() != SIDE) return null;
            int[] px = new int[SIDE * SIDE];
            bm.getPixels(px, 0, SIDE, 0, 0, SIDE, SIDE);
            return px;
        } finally {
            bm.recycle();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // for the Sunshot's screen

    /**
     * The day's spin frame (the stacked Sun redrawn north up, the same size every day: {@link SunSpinMovie#frame}) kept
     * in the app's files as the day's name: its file name, or "" if it couldn't be. Off the main thread.
     */
    static String saveFrame(Context c, float[] L, int w, int h, SunSpots.Result sp, SunGeo.View v, long ms) {
        Bitmap bm = null;
        try {
            int[] argb = SunSpinMovie.frame(L, w, h, sp, v);
            bm = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
            bm.setPixels(argb, 0, SIDE, 0, 0, SIDE, SIDE);
            File dir = new File(c.getFilesDir(), DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) return "";
            String name = SunDiary.day(ms, TimeZone.getDefault()) + ".webp";
            File part = new File(dir, name + ".part");
            FileOutputStream os = new FileOutputStream(part);
            try {
                if (!bm.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, os)) return "";
            } finally {
                os.close();
            }
            if (!part.renameTo(new File(dir, name))) return "";
            return name;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "the Sun's spin frame", e);
            return "";
        } finally {
            if (bm != null) bm.recycle();
        }
    }

    /** The Sunshot's card for the Sun's spin: how fast the diary says the Sun turns, and the way in to this screen. */
    static void box(final Activity a, DayUi ui, LinearLayout box, String diaryJson) {
        box.removeAllViews();
        box.addView(ui.kicker("THE SUN'S SPIN", DayUi.ORANGE));
        String s;
        try {
            SunSpin.Report r = SunSpin.report(SunDiary.fromJson(diaryJson));
            SunSpin.Track b = r.best;
            if (b != null && b.fit != null) {
                s = String.format(Locale.US, "%s says the Sun turns once in %.1f days as we see it (the textbook says %.2f): %.1f%% off. Galileo got "
                        + "about a month.", b.name(), b.fit.tSyn, b.fit.refSyn, 100 * Math.abs(b.fit.off));
            } else if (!r.tracks.isEmpty()) {
                s = "Your diary is following the spots. Catch the same group again three or more days later and it will time the Sun's turn, as "
                        + "Galileo did in 1612.";
            } else {
                s = "Shoot the Sun on two clear days three or more days apart, and your diary will time its turn from how far the spots have moved, "
                        + "as Galileo did in 1612.";
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "the Sun's spin", e);
            s = "Follow the spots across the Sun and time its turn, as Galileo did in 1612.";
        }
        box.addView(ui.text(s, 14, DayUi.INK, false), ui.gap(6));
        Button open = ui.button("Open the Sun's spin", false);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, SunSpinActivity.class));
            }
        });
        box.addView(open, ui.gap(10));
    }

    /** The Sky Hunt cards the diary earns (the movie's is caught when the movie is made). */
    static List<String> cards(String diaryJson) {
        try {
            return SunSpin.report(SunDiary.fromJson(diaryJson)).cards;
        } catch (RuntimeException e) {
            Log.w(TAG, "the Sun's spin cards", e);
            return new ArrayList<String>();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the drawings

    /** The disk, north up, the newest spin frame on it (or a plain one), and the last month's groups' tracks. */
    static final class SpinDisk extends View {
        private final List<SunSpin.Track> tracks = new ArrayList<SunSpin.Track>();
        private final Bitmap frame;
        private final double b0;
        private final float d;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), grid = new Paint(Paint.ANTI_ALIAS_FLAG),
                line = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);

        SpinDisk(Context c, SunSpin.Report r, Bitmap frame) {
            super(c);
            this.frame = frame;
            d = c.getResources().getDisplayMetrics().density;
            long newest = Long.MIN_VALUE;
            for (SunSpin.Track k : r.tracks) newest = Math.max(newest, k.last().ms);
            double latestB0 = Double.NaN;
            for (SunSpin.Track k : r.tracks) {
                if (newest - k.last().ms > MONTH_MS) continue;
                tracks.add(k);
                if (k.last().ms == newest) latestB0 = k.last().b0;
            }
            while (tracks.size() > MAX_TRACKS) tracks.remove(0);
            if (Double.isNaN(latestB0)) latestB0 = SunGeo.physical(Astro.jdTt(Astro.jdUtc(System.currentTimeMillis())))[1];
            b0 = latestB0;
            grid.setStyle(Paint.Style.STROKE);
            grid.setStrokeWidth(d);
            grid.setColor(0x66FFFFFF);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2 * d);
            line.setPathEffect(new DashPathEffect(new float[]{4 * d, 3 * d}, 0));
            label.setTextSize(12 * d);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setShadowLayer(2 * d, 0, 0, Color.WHITE);
            setContentDescription("The Sun's disk with your groups' tracks across it");
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            setMeasuredDimension(w, w);
        }

        /** A spin frame's point (px) on this view. */
        private float x(double fx, float cx, float k) {
            return cx + (float) ((fx - SunSpinMovie.CX) * k);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), c = w / 2f, rv = w * 0.46f, k = rv / (float) SunSpinMovie.R;
            if (frame != null) {
                float half = SIDE / 2f * k;
                cv.drawBitmap(frame, null, new RectF(c - half, c - half, c + half, c + half), fill);
            } else {
                fill.setShader(new RadialGradient(c, c, rv, new int[]{0xFFFFCC80, 0xFFFFA726, 0xFFE65100}, new float[]{0f, 0.7f, 1f},
                        Shader.TileMode.CLAMP));
                cv.drawCircle(c, c, rv, fill);
                fill.setShader(null);
            }
            // the equator and 30° north and south, tilted as the Sun was on the newest day
            for (int lat = -30; lat <= 30; lat += 30) {
                Path p = new Path();
                boolean on = false;
                for (int cmd = -90; cmd <= 90; cmd += 3) {
                    double[] q = SunSpinMovie.pixel(lat, cmd, b0);
                    if (q[2] < 0) {
                        on = false;
                        continue;
                    }
                    float px = x(q[0], c, k), py = x(q[1], c, k);
                    if (on) p.lineTo(px, py);
                    else p.moveTo(px, py);
                    on = true;
                }
                grid.setColor(lat == 0 ? 0xAAFFFFFF : 0x55FFFFFF);
                cv.drawPath(p, grid);
            }
            // each group's places, day after day
            int ci = 0;
            for (SunSpin.Track t : tracks) {
                int colour = COLOURS[ci++ % COLOURS.length];
                Path p = new Path();
                boolean first = true;
                float lx = 0, ly = 0;
                List<float[]> dots = new ArrayList<float[]>();
                for (SunSpin.Sighting s : t.seen) {
                    double[] q = SunSpinMovie.pixel(s.lat, s.cmd, s.b0);
                    if (q[2] < 0) continue;
                    float px = x(q[0], c, k), py = x(q[1], c, k);
                    if (first) p.moveTo(px, py);
                    else p.lineTo(px, py);
                    first = false;
                    lx = px;
                    ly = py;
                    dots.add(new float[]{px, py, s.usable && !s.clipped && !s.cut ? 1 : 0});
                }
                if (first) continue;
                line.setColor(colour);
                cv.drawPath(p, line);
                for (float[] q : dots) {
                    dot.setStyle(Paint.Style.FILL);
                    dot.setColor(Color.WHITE);
                    cv.drawCircle(q[0], q[1], 5 * d, dot);
                    dot.setColor(colour);
                    if (q[2] > 0) {
                        cv.drawCircle(q[0], q[1], 3.6f * d, dot);
                    } else {
                        dot.setStyle(Paint.Style.STROKE);
                        dot.setStrokeWidth(1.6f * d);
                        cv.drawCircle(q[0], q[1], 3.2f * d, dot);
                    }
                }
                label.setColor(colour);
                String name = t.name();
                float tw = label.measureText(name);
                float tx = Math.min(w - tw - 2 * d, Math.max(2 * d, lx + 7 * d)), ty = Math.max(14 * d, ly - 7 * d);
                cv.drawText(name, tx, ty, label);
            }
        }
    }

    /** Galileo's proof drawn: the group's speed across the picture against how far out it was, on the Sun and floating above it. */
    static final class SpeedChart extends View {
        private final SunSpin.Height h;
        private final float d;
        private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG), on = new Paint(Paint.ANTI_ALIAS_FLAG), up = new Paint(Paint.ANTI_ALIAS_FLAG),
                dot = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);

        SpeedChart(Context c, SunSpin.Height h) {
            super(c);
            this.h = h;
            d = c.getResources().getDisplayMetrics().density;
            axis.setStyle(Paint.Style.STROKE);
            axis.setStrokeWidth(d);
            axis.setColor(DayUi.SUB);
            on.setStyle(Paint.Style.STROKE);
            on.setStrokeWidth(2.5f * d);
            on.setColor(DayUi.ORANGE);
            up.setStyle(Paint.Style.STROKE);
            up.setStrokeWidth(2 * d);
            up.setColor(DayUi.SKY);
            up.setPathEffect(new DashPathEffect(new float[]{6 * d, 4 * d}, 0));
            dot.setColor(DayUi.INK);
            text.setColor(DayUi.SUB);
            text.setTextSize(11 * d);
            setContentDescription("Galileo's proof: the group's speed against how far out it was");
        }

        @Override
        protected void onDraw(Canvas cv) {
            float l = 12 * d, r = getWidth() - 10 * d, t = 8 * d, b = getHeight() - 22 * d;
            cv.drawLine(l, b, r, b, axis);
            cv.drawLine(l, t, l, b, axis);
            text.setTextAlign(Paint.Align.LEFT);
            cv.drawText("the middle", l, b + 15 * d, text);
            text.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("the edge", px(1, l, r), b + 15 * d, text);
            // on the Sun: sqrt(1 - x²); floating a tenth of the radius up: sqrt(1 - x²/1.1²), each against its own middle's speed
            Path a = new Path(), f = new Path();
            for (int i = 0; i <= 100; i++) {
                double x = i / 100.0;
                float sx = px(x, l, r);
                float ya = py(Math.sqrt(Math.max(0, 1 - x * x)), t, b), yf = py(Math.sqrt(Math.max(0, 1 - x * x / 1.21)), t, b);
                if (i == 0) {
                    a.moveTo(sx, ya);
                    f.moveTo(sx, yf);
                } else {
                    a.lineTo(sx, ya);
                    f.lineTo(sx, yf);
                }
            }
            cv.drawPath(f, up);
            cv.drawPath(a, on);
            for (double[] p : h.speeds) {
                double x = Math.min(1.05, Math.abs(p[0])), v = Math.max(0, Math.min(1.2, p[1]));
                cv.drawCircle(px(x, l, r), py(v, t, b), 3.5f * d, dot);
            }
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(DayUi.ORANGE);
            cv.drawText("on the Sun", l + 8 * d, b - 8 * d - 0.42f * (b - t), text);
            text.setColor(DayUi.SKY);
            cv.drawText("floating above it", l + 8 * d, t + 12 * d, text);
            text.setColor(DayUi.SUB);
        }

        private static float px(double x, float l, float r) {
            return l + (float) (x / 1.05) * (r - l);
        }

        private static float py(double v, float t, float b) {
            return b - (float) (v / 1.2) * (b - t);
        }
    }
}
