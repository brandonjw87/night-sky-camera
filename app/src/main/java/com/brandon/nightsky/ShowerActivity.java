package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Constellations;
import com.brandon.nightsky.processing.Painter;
import com.brandon.nightsky.processing.EyeCount;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.Tonight;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The shower picture (3.10): a night's meteors, from every session of it, on one map of the sky where they flew among
 * the stars, a shower's all pointing back to where they came from ({@link ShowerPicture}). Opened from a meteor
 * night's photo and from its session on the Photos tab. It's made off the main thread, then shown, traced back, saved,
 * shared, and played as a replay of the night's meteors one by one. When the night's own lines meet at a big shower's
 * radiant, its Sky Hunt card is caught.
 */
public final class ShowerActivity extends Activity {
    static final String EXTRA_FOLDER = "folder";
    static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GREY = 0xFFB0BEC5, DIM = 0xFF78909C, CARD = 0xFF101418, LINE = 0xFF37474F;
    /** The picture's width and the replay's (px): sharp when zoomed in on the phone, and small enough for a message. */
    static final int WIDTH = 2000, REPLAY_WIDTH = 1000;
    /** The steps of making the picture, for the bar. */
    private static final int STEPS = 4;

    /** Opens the shower picture of the night of the session in {@code folder} (its folder's name). */
    static void open(Context c, String folder) {
        c.startActivity(new Intent(c, ShowerActivity.class).putExtra(EXTRA_FOLDER, folder));
    }

    /** Whether a session (its folder's name) has meteors for a shower picture: a quick look at its list's size. */
    static boolean offered(Context c, String folder) {
        return folder != null && !folder.isEmpty() && offered(new File(SessionController.sessionsRoot(c), folder));
    }

    /** Whether a session's folder has meteors for a shower picture. */
    static boolean offered(File sessionDir) {
        return sessionDir != null && ShowerPicture.hasMeteors(sessionDir);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private String folder = "";
    private volatile boolean gone;
    private LinearLayout resultBox;
    private ProgressBar bar;
    private TextView status, replayWords, huntLine;
    private ZoomImageView photo;
    private Button plainChip, traceChip, makeReplay, shareReplay;
    private ImageView replayView;

    private ShowerPicture.Night night;
    private ShowerPicture.Fit fit;
    private ShowerPicture.Picture pic;
    private Bitmap plain, traced;
    /** 3.12 Watch count: the night's count on the watch beside the camera's meteors, and its strip (null: none). */
    private EyeCount.Together eye;
    private Bitmap eyeStrip;
    private boolean trace, saving, replaying, caught;
    private Uri savedPlain, savedTraced, replayUri;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        String f = getIntent().getStringExtra(EXTRA_FOLDER);
        folder = f != null ? f : "";
        build();
        make();
    }

    @Override
    protected void onDestroy() {
        gone = true;
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(14), dp(16), dp(24));
        sv.addView(col);
        setContentView(sv);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("SHOWER PICTURE", 26, GOLD, true);
        title.setLetterSpacing(0.12f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button done = button("Done", false);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(done);
        col.addView(top);
        col.addView(text("Every meteor of the night, from every session of it, on one map of the sky where it flew among the stars.", 14, GREY,
                false), gap(4));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(STEPS * 100);
        bar.setProgressTintList(ColorStateList.valueOf(GOLD));
        col.addView(bar, gap(16));
        status = text("Reading the night's meteors…", 15, WHITE, false);
        col.addView(status, gap(6));

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.setVisibility(View.GONE);
        col.addView(resultBox, gap(12));
    }

    /** The bar at step {@code k} of {@link #STEPS}, and what's being done. */
    private void step(final int k, final String what) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (gone) return;
                bar.setProgress(k * 100);
                status.setText(what + "…");
            }
        });
    }

    /**
     * Makes the picture off the main thread: the night's meteors, the spot they point back to, the sky, and the picture
     * twice (as they flew, and traced back).
     */
    private void make() {
        final Context app = getApplicationContext();
        final String f = folder;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    TimeZone z = TimeZone.getDefault();
                    step(0, "Reading the night's meteors");
                    final ShowerPicture.Night n = ShowerPicture.night(SessionController.sessionsRoot(app), f, z);
                    if (gone) return;
                    if (n.meteors.isEmpty()) {
                        // 3.12 Watch count: the eyes' meteors even when the camera placed none
                        eye = EyeCard.together(app, n, null, z);
                        if (eye != null) eyeStrip = EyeCard.strip(eye, z);
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!gone) nothing(n);
                            }
                        });
                        return;
                    }
                    step(1, "Finding where " + (n.meteors.size() == 1 ? "it points" : "they point") + " back to");
                    final ShowerPicture.Fit fi = ShowerPicture.fit(n.meteors);
                    step(2, "Drawing the stars");
                    BrightStars st = SkyCatalog.get(app);
                    final ShowerPicture.Picture p = ShowerPicture.plan(n, fi, st, WIDTH, z);
                    int[] sky = ShowerPicture.sky(p, st);
                    if (gone) return;
                    step(3, "Drawing the meteors");
                    final Bitmap a = draw(p, sky, false), b = draw(p, sky, true);
                    // 3.12 Watch count: the meteors your eyes saw too, ringed
                    eye = EyeCard.together(app, n, p.shower, z);
                    if (eye != null) {
                        EyeCount.mark(new CanvasPainter(a), p, eye);
                        EyeCount.mark(new CanvasPainter(b), p, eye);
                        eyeStrip = EyeCard.strip(eye, z);
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gone || isFinishing()) return;
                            shown(n, fi, p, a, b);
                        }
                    });
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "shower picture", e);
                    final String why = e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gone) return;
                            bar.setVisibility(View.GONE);
                            status.setText("Couldn't make the picture" + (why != null ? ": " + why : "."));
                        }
                    });
                }
            }
        }, "shower-picture").start();
    }

    /** The picture on a bitmap: the sky, then the lines and words, traced back or not. */
    static Bitmap draw(ShowerPicture.Picture p, int[] sky, boolean trace) {
        Bitmap b = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
        b.setPixels(sky, 0, p.w, 0, 0, p.w, p.h);
        ShowerPicture.paint(new CanvasPainter(b), p, p.lines.size(), -1, trace, null);
        return b;
    }

    /** No meteor of the night was placed on the sky: why. */
    private void nothing(ShowerPicture.Night n) {
        bar.setVisibility(View.GONE);
        if (n.sessions.isEmpty()) {
            status.setText("This session isn't on the phone any more.");
        } else if (n.unplaced > 0) {
            status.setText((n.unplaced == 1 ? "This night's meteor couldn't" : "None of this night's " + n.unplaced + " meteors could")
                    + " be placed among the stars: the stars weren't found in the photos (cloud, perhaps). A shower picture needs meteors "
                    + "with stars round them.");
        } else {
            status.setText("No meteors were found in this night's sessions, so there's nothing to draw yet.");
        }
        // 3.12 Watch count
        if (eye != null) {
            resultBox.removeAllViews();
            resultBox.setVisibility(View.VISIBLE);
            resultBox.addView(EyeCard.card(this, eye, eyeStrip), gap(12));
        }
    }

    /** The picture made: shown, what it says, Save and Share, the replay, and the Sky Hunt card if it's caught. */
    private void shown(ShowerPicture.Night n, ShowerPicture.Fit f, ShowerPicture.Picture p, Bitmap a, Bitmap b) {
        night = n;
        fit = f;
        pic = p;
        plain = a;
        traced = b;
        bar.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        resultBox.removeAllViews();
        resultBox.setVisibility(View.VISIBLE);

        photo = new ZoomImageView(this);
        photo.setBackgroundColor(Color.BLACK);
        photo.setContentDescription(p.caption);
        int pw = getResources().getDisplayMetrics().widthPixels - dp(32);
        resultBox.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pw * p.h / p.w));
        photo.show(plain, false);
        resultBox.addView(text("Pinch to zoom in.", 12, DIM, false), gap(4));
        LinearLayout chips = new LinearLayout(this);
        plainChip = chip("As they flew", true);
        traceChip = chip("Trace them back", false);
        chips.addView(plainChip, weight());
        chips.addView(traceChip, weight());
        resultBox.addView(chips, gap(8));
        View.OnClickListener pick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace = v == traceChip;
                chipStyle(plainChip, !trace);
                chipStyle(traceChip, trace);
                photo.show(trace ? traced : plain, true);
            }
        };
        plainChip.setOnClickListener(pick);
        traceChip.setOnClickListener(pick);

        LinearLayout says = card();
        says.addView(text(p.caption, 17, WHITE, true));
        says.addView(text(p.verdict, 14, f.clear ? GOLD : GREY, false), gap(6));
        TextView why = text(why(p), 13, GREY, false);
        why.setLineSpacing(0, 1.1f);
        says.addView(why, gap(8));
        says.addView(text(sessions(n), 12, DIM, false), gap(8));
        resultBox.addView(says, gap(12));
        // 3.12 Watch count
        if (eye != null) resultBox.addView(EyeCard.card(this, eye, eyeStrip), gap(12));
        huntLine = text("", 14, GOLD, true);
        huntLine.setVisibility(View.GONE);
        resultBox.addView(huntLine, gap(10));

        LinearLayout row = new LinearLayout(this);
        Button save = button("Save", true), share = button("Share", false);
        row.addView(save, weight());
        row.addView(share, weight());
        resultBox.addView(row, gap(10));
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(false);
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(true);
            }
        });

        // the replay
        LinearLayout rc = card();
        rc.addView(text("The replay", 18, GOLD, true));
        rc.addView(text("The night again in a few seconds: its meteors one by one, in the order they flew, with the time of each, then all of "
                + "them traced back. A GIF that loops in any message.", 13, GREY, false), gap(4));
        replayView = new ImageView(this);
        replayView.setAdjustViewBounds(true);
        replayView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        replayView.setContentDescription("The night's meteors, one by one");
        replayView.setVisibility(View.GONE);
        replayView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (replayUri != null) view(replayUri, "image/gif");
            }
        });
        rc.addView(replayView, gap(10));
        replayWords = text("", 13, WHITE, false);
        replayWords.setVisibility(View.GONE);
        rc.addView(replayWords, gap(6));
        LinearLayout rr = new LinearLayout(this);
        makeReplay = button("Make the replay", false);
        shareReplay = button("Share the replay", true);
        shareReplay.setVisibility(View.GONE);
        rr.addView(makeReplay, weight());
        rr.addView(shareReplay, weight());
        rc.addView(rr, gap(10));
        makeReplay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                replay();
            }
        });
        shareReplay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (replayUri != null) share(replayUri, "image/gif", "Share the replay");
            }
        });
        resultBox.addView(rc, gap(14));

        if (p.huntCard != null) catchCard(p.huntCard, plain);
    }

    /** Why the lines meet (or don't), for the kid. */
    static String why(ShowerPicture.Picture p) {
        ShowerPicture.Fit f = p.fit;
        String map = "On this map every meteor's path is a straight line, as it was in the sky, so you can trace them back with a ruler.";
        if (f.usable < ShowerPicture.MIN_LINES) return "It takes four or more meteors to find where they come from. " + map;
        if (f.clear) {
            String where = BrightStars.constellation(Constellations.at(f.radiant));
            return "Why they meet: a shower's bits of dust fly through space side by side, like rain falling straight down. Seen from "
                    + "inside the stream, paths side by side seem to spread out from one spot, as long straight railway tracks seem to meet "
                    + "far away. That spot is the radiant" + (where.isEmpty() ? "" : ", in " + where) + ". " + map;
        }
        if (p.members >= ShowerPicture.MIN_LINES) {
            return "More meteors make the spot clearer: on the shower's best night, a longer session (or two) catches more. " + map;
        }
        return "Sporadic meteors are bits of dust going every which way round the Sun, so their lines cross anywhere. On a shower's night, "
                + "most lines point back to one spot. " + map;
    }

    /** "From 3 sessions: 10:00 PM, 14 meteors · 1:00 AM, 10 meteors · ...", and the meteors left out. */
    static String sessions(ShowerPicture.Night n) {
        TimeZone z = TimeZone.getDefault();
        StringBuilder sb = new StringBuilder(n.sessions.size() == 1 ? "From 1 session: " : "From " + n.sessions.size() + " sessions: ");
        boolean first = true;
        for (ShowerPicture.Session s : n.sessions) {
            if (!first) sb.append(" · ");
            first = false;
            sb.append(s.startMs > 0 ? Tonight.clock(s.startMs, z) : "a session").append(", ")
                    .append(s.meteors == 1 ? "1 meteor" : s.meteors + " meteors");
            if (s.unplaced > 0) sb.append(" (").append(s.unplaced).append(" not placed among the stars)");
        }
        sb.append('.');
        if (n.twice > 0) sb.append(' ').append(n.twice == 1 ? "1 meteor was" : n.twice + " meteors were").append(" in two lists, and is drawn once.");
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // saving and sharing

    /** "Shower_Geminids_20261213" (and "_traced", "_replay"). */
    private String fileName(String end) {
        String what = pic != null && pic.shower != null ? pic.shower.name.replaceAll("[^A-Za-z]+", "_") : "meteors";
        String day = night.date.isEmpty() ? new java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(nightDate()) : night.date.replace("-", "");
        return "Shower_" + what + "_" + day + end;
    }

    private Date nightDate() {
        return new Date(night.startMs > 0 ? night.startMs : System.currentTimeMillis());
    }

    /** Saves the picture as shown (traced back or not) in Pictures/NightSky, once; then shares it when asked. */
    private void save(final boolean thenShare) {
        final boolean t = trace;
        Uri done = t ? savedTraced : savedPlain;
        if (done != null) {
            if (thenShare) share(done, "image/jpeg", "Share the shower picture");
            else toast("It's saved in Pictures/NightSky");
            return;
        }
        if (saving) return;
        saving = true;
        final Bitmap b = t ? traced : plain;
        final String name = fileName(t ? "_traced" : "");
        final MediaSaver.Exif e = new MediaSaver.Exif();
        e.make = android.os.Build.MANUFACTURER;
        e.model = android.os.Build.MODEL;
        e.description = "Night Sky, the shower picture: " + pic.caption
                + (pic.subtitle.isEmpty() ? "" : ", " + Character.toLowerCase(pic.subtitle.charAt(0)) + pic.subtitle.substring(1));
        e.time = nightDate();
        e.width = b.getWidth();
        e.height = b.getHeight();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Uri u = null;
                String why = null;
                try {
                    u = MediaSaver.saveJpeg(ShowerActivity.this, b, name, e);
                } catch (IOException | RuntimeException err) {
                    android.util.Log.w("NightSky", "shower save", err);
                    why = err.getMessage();
                }
                final Uri fu = u;
                final String fw = why;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        saving = false;
                        if (t) savedTraced = fu;
                        else savedPlain = fu;
                        if (gone) return;
                        if (fu == null) {
                            toast("Couldn't save the picture" + (fw != null ? ": " + fw : ""));
                            return;
                        }
                        new Prefs(ShowerActivity.this).setLastResultUri(fu.toString());
                        if (thenShare) share(fu, "image/jpeg", "Share the shower picture");
                        else toast("Saved in Pictures/NightSky");
                    }
                });
            }
        }, "shower-save").start();
    }

    private void share(Uri u, String type, String title) {
        Intent s = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, title));
    }

    private void view(Uri u, String type) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) {
            toast("No app can open it");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the replay

    /** Makes the replay off the main thread (a smaller picture, a frame for each meteor), saves it and plays it here. */
    private void replay() {
        if (replaying || pic == null) return;
        replaying = true;
        makeReplay.setEnabled(false);
        replayWords.setVisibility(View.VISIBLE);
        replayWords.setText("Making the replay…");
        final ShowerPicture.Night n = night;
        final ShowerPicture.Fit f = fit;
        final Context app = getApplicationContext();
        final String name = fileName("_replay");
        final Date when = nightDate();
        final File out = new File(getCacheDir(), "shower_replay.gif");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap frame = null;
                try {
                    TimeZone z = TimeZone.getDefault();
                    BrightStars st = SkyCatalog.get(app);
                    final ShowerPicture.Picture p = ShowerPicture.plan(n, f, st, REPLAY_WIDTH, z);
                    int[] sky = ShowerPicture.sky(p, st);
                    final Bitmap bm = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
                    frame = bm;
                    // the palette's picture, the sky, a frame for each meteor, and the last
                    final int total = p.lines.size() + 3;
                    final int[] count = {0};
                    ShowerPicture.Frames frames = new ShowerPicture.Frames() {
                        @Override
                        public Painter begin(int[] argb, int w, int h) {
                            if (gone) throw new CancelledException();
                            bm.setPixels(argb, 0, w, 0, 0, w, h);
                            final int k = ++count[0];
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!gone) replayWords.setText(String.format(Locale.US, "Making the replay: picture %d of %d…", k, total));
                                }
                            });
                            return new CanvasPainter(bm);
                        }

                        @Override
                        public int[] end() {
                            // a new array each time: the replay keeps its first picture till the end
                            int[] px = new int[p.w * p.h];
                            bm.getPixels(px, 0, p.w, 0, 0, p.w, p.h);
                            return px;
                        }
                    };
                    OutputStream os = new BufferedOutputStream(new FileOutputStream(out));
                    try {
                        ShowerPicture.replay(p, sky, frames, os);
                    } finally {
                        os.close();
                    }
                    final Uri u = MediaSaver.saveGif(app, out, name, when);
                    Drawable d = null;
                    try {
                        d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(out));
                    } catch (IOException | RuntimeException e) {
                        android.util.Log.w("NightSky", "shower replay: can't play it here", e);
                    }
                    final Drawable fd = d;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            replaying = false;
                            replayUri = u;
                            if (gone) return;
                            makeReplay.setVisibility(View.GONE);
                            shareReplay.setVisibility(u != null ? View.VISIBLE : View.GONE);
                            replayWords.setText(u != null ? "Saved in Pictures/NightSky. Tap it to see it full size." : "Made, but it couldn't be saved.");
                            if (fd != null) {
                                replayView.setImageDrawable(fd);
                                replayView.setVisibility(View.VISIBLE);
                                if (fd instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) fd).start();
                            }
                        }
                    });
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    if (!(e instanceof CancelledException)) android.util.Log.w("NightSky", "shower replay", e);
                    final String why = e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            replaying = false;
                            if (gone) return;
                            makeReplay.setEnabled(true);
                            replayWords.setText("Couldn't make the replay" + (why != null ? ": " + why : "."));
                        }
                    });
                } finally {
                    if (frame != null) frame.recycle();
                }
            }
        }, "shower-replay").start();
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt

    /**
     * The shower's Sky Hunt card ("where the Geminids fly from, while they're on"), caught: the night's own meteors
     * point back to its radiant. Kept with a small copy of the picture; its words under the picture.
     */
    private void catchCard(final String id, Bitmap picture) {
        if (caught) return;
        caught = true;
        final Context app = getApplicationContext();
        final Bitmap snap = Bitmap.createScaledBitmap(picture, Hunt.SNAP, Math.max(1, Hunt.SNAP * picture.getHeight() / picture.getWidth()), true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                SkyHunt.Outcome o = null;
                try {
                    o = Hunt.catchDay(app, id, snap);
                    BothSaw.afterCatch(ShowerActivity.this, o, snap, true); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "shower hunt", e);
                } finally {
                    snap.recycle();
                }
                final SkyHunt.Outcome fo = o;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fo == null || gone) return;
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        boolean first = true;
                        for (String s : fo.lines()) {
                            if (!first) sb.append(" · ");
                            first = false;
                            sb.append(s);
                        }
                        if (fo.points > 0) sb.append(" · +").append(fo.points);
                        huntLine.setText(sb.toString());
                        huntLine.setVisibility(View.VISIBLE);
                        if (fo.fresh || !fo.badges.isEmpty() || !fo.rankUp.isEmpty()) HuntSounds.play(ShowerActivity.this, Chimes.forCatch(fo));
                    }
                });
            }
        }, "shower-hunt").start();
    }

    // ------------------------------------------------------------------------------------------------
    // the look (the night screens' gold on black, as Jupiter's)

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setStroke(dp(1), LINE);
        g.setCornerRadius(dp(12));
        l.setBackground(g);
        return l;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{0xFF546E7A, primary ? Color.BLACK : GOLD}));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_pressed}, {}},
                    new int[]{0xFF263238, 0xFFFFB300, GOLD}));
        } else {
            g.setColor(CARD);
            g.setStroke(dp(1), LINE);
        }
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    private Button chip(String s, boolean on) {
        Button b = new Button(this);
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

    private void chipStyle(Button b, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(on ? 0xFF3E2F00 : Color.BLACK);
        g.setStroke(dp(on ? 2 : 1), on ? GOLD : LINE);
        b.setBackground(g);
        b.setTextColor(on ? GOLD : GREY);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }
}
