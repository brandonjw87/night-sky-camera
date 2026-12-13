package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.LoopChart;
import com.brandon.nightsky.processing.PlanetLoop;
import com.brandon.nightsky.processing.SessionLibrary;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12): Mars's loop through Leo, measured in the family's own photos (and the Sky Window), on a
 * chart of Leo and Cancer with the path the app predicts, its stops, Jupiter's smaller loop and the family's dots; how
 * far away Mars is from how fast it slides back; Save and Share the picture. Opened from a session on the Photos tab
 * (when Mars is in its picture) or from the Sky Hunt's "Planets going backwards" cards.
 */
public final class MarsActivity extends Activity {
    static final String EXTRA_FOLDER = "folder";
    static final int GOLD = 0xFFFFD54F, WHITE = 0xFFFFFFFF, GREY = 0xFFB0BEC5, DIM = 0xFF78909C, CARD = 0xFF101418, LINE = 0xFF37474F;
    /** The picture's width (px), as the shower picture's. */
    static final int WIDTH = 2000;

    /** Opens the loop for the session in {@code folder} (its folder's name; "" for none). */
    static void open(Context c, String folder) {
        c.startActivity(new Intent(c, MarsActivity.class).putExtra(EXTRA_FOLDER, folder == null ? "" : folder));
    }

    /** Whether a session (the Photos tab's) can hold a point of the loop: Mars in its plate-solved picture this season. */
    static boolean offered(SessionLibrary.Entry e) {
        return MarsWatch.offered(e);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean gone;
    private String folder = "";
    private LinearLayout col;
    private TextView status;
    /** What's shown: the chart, its picture, the session's line; the picture once saved (null until then). */
    LoopChart.Chart chart;
    Bitmap picture;
    String result = "";
    Uri saved;
    private boolean saving;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        String f = getIntent().getStringExtra(EXTRA_FOLDER);
        folder = f != null ? f : "";
        build();
        load();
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
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(14), dp(16), dp(24));
        sv.addView(col);
        setContentView(sv);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("MARS GOES BACKWARDS", 24, GOLD, true);
        title.setLetterSpacing(0.1f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button done = button("Done");
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(done);
        col.addView(top);
        col.addView(text("Mars's loop through Leo, from your own photos", 15, GREY, false), gap(2));
        status = text("Looking for Mars in your photos…", 15, DIM, false);
        col.addView(status, gap(14));
    }

    /** The photos looked at, the loop kept and its chart drawn, off the main thread; then shown. */
    private void load() {
        final Context app = getApplicationContext();
        final String named = folder;
        new Thread(new Runnable() {
            @Override
            public void run() {
                MarsWatch.State s = null;
                LoopChart.Chart ch = null;
                Bitmap pic = null;
                try {
                    s = MarsWatch.update(app);
                    ch = MarsWatch.plan(app, s, WIDTH);
                    pic = MarsWatch.draw(ch);
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "mars loop", e);
                }
                final MarsWatch.State fs = s;
                final LoopChart.Chart fc = ch;
                final Bitmap fp = pic;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gone) return;
                        show(fs, fc, fp, named);
                    }
                });
            }
        }, "mars-loop").start();
    }

    /** "Mars measured: point 3 of your loop", or why this session gave none. */
    static String sessionLine(PlanetLoop.Diary d, String folder) {
        if (d == null || folder == null || folder.isEmpty()) return "";
        for (int i = 0; i < d.points.size(); i++) {
            if (folder.equals(d.points.get(i).session)) return PlanetLoop.measuredWords(i + 1);
        }
        String why = d.tried.get(folder);
        if (why == null) return "";
        if ("a better point that night".equals(why)) return "This photo: Mars measured, but that night's other point is better known.";
        if ("point".equals(why)) return "This photo: Mars measured.";
        return "This photo: " + why + ".";
    }

    private void show(MarsWatch.State s, LoopChart.Chart ch, Bitmap pic, String named) {
        if (s == null || ch == null || pic == null) {
            status.setText("Couldn't draw Mars's loop.");
            return;
        }
        status.setVisibility(View.GONE);
        chart = ch;
        picture = pic;
        result = sessionLine(s.diary, named);
        LinearLayout c = card();
        if (!result.isEmpty()) c.addView(text(result, 17, result.startsWith("Mars measured") ? GOLD : WHITE, result.startsWith("Mars measured")));
        // pinch to see Leo's stars: the picture is 2000 px wide, the screen a third of that
        ZoomImageView iv = new ZoomImageView(this);
        iv.setBackgroundColor(Color.BLACK);
        iv.setContentDescription("Mars's loop through Leo: the path the app works out, dashed, with your points on it");
        int pw = getResources().getDisplayMetrics().widthPixels - dp(56);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pw * pic.getHeight() / pic.getWidth());
        ilp.topMargin = dp(result.isEmpty() ? 0 : 8);
        c.addView(iv, ilp);
        iv.show(pic, false);
        c.addView(text("Pinch to zoom in.", 12, DIM, false), gap(4));
        c.addView(text(PlanetLoop.headline(s.diary, s.mars, TimeZone.getDefault()), 15, WHITE, false), gap(8));
        String far = PlanetLoop.distanceWords(s.dist, s.mars, TimeZone.getDefault());
        if (!far.isEmpty()) c.addView(text(far, 15, s.dist.ok ? GOLD : GREY, s.dist.ok), gap(6));
        c.addView(text(PlanetLoop.WHY, 13, GREY, false), gap(6));
        LinearLayout row = new LinearLayout(this);
        Button save = button("Save"), share = button("Share");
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
        row.addView(save, weight());
        row.addView(share, weight());
        c.addView(row, gap(10));
        col.addView(c, gap(4));
        if (!s.diary.points.isEmpty()) {
            final String csv = s.diary.toCsv(TimeZone.getDefault());
            Button table = button("Share the points as a table");
            table.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Mars loop")
                            .putExtra(Intent.EXTRA_TEXT, csv);
                    startActivity(Intent.createChooser(i, "Share the points"));
                }
            });
            col.addView(table, gap(10));
            col.addView(text("Your points are kept in Documents/NightSky too, as mars_loop.csv (it opens in a spreadsheet) and mars_loop.json.",
                    13, DIM, false), gap(6));
        }
        if (s.cards != null && !s.cards.isEmpty()) {
            StringBuilder sb = new StringBuilder("Sky Hunt: ");
            for (int k = 0; k < s.cards.size(); k++) {
                if (k > 0) sb.append(" · ");
                for (String[] cd : PlanetLoop.CARDS) if (cd[0].equals(s.cards.get(k))) sb.append(cd[1]);
            }
            col.addView(text(sb.toString(), 14, GOLD, true), gap(12));
        }
        col.addView(text("How it's measured: in each photo the app knows where every star is (the same matching that names them). "
                + "It looks where Mars should be, finds the brightest light there that isn't a star in its catalogue (so Regulus is "
                + "never taken for Mars) and measures exactly where it is against the stars round it. One point a night: a photo's "
                + "beats the Sky Window's. The Sky Window adds one too, held on Leo for about 10 seconds once it has locked onto the stars.",
                13, DIM, false), gap(16));
    }

    // ------------------------------------------------------------------------------------------------
    // Save and Share

    private void save(final boolean thenShare) {
        final Bitmap b = picture;
        if (b == null) return;
        if (saved != null) {
            if (thenShare) share(saved);
            else toast("It's saved in Pictures/NightSky");
            return;
        }
        if (saving) return;
        saving = true;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        final String name = "MarsLoop_" + f.format(new Date(MarsWatch.now()));
        final MediaSaver.Exif e = new MediaSaver.Exif();
        e.make = android.os.Build.MANUFACTURER;
        e.model = android.os.Build.MODEL;
        e.description = "Night Sky, Mars goes backwards: " + (chart != null ? chart.subtitle : "Mars's loop");
        e.time = new Date(MarsWatch.now());
        e.width = b.getWidth();
        e.height = b.getHeight();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Uri u = null;
                String why = null;
                try {
                    u = MediaSaver.saveJpeg(MarsActivity.this, b, name, e);
                } catch (IOException | RuntimeException err) {
                    android.util.Log.w("NightSky", "mars loop save", err);
                    why = err.getMessage();
                }
                final Uri fu = u;
                final String fw = why;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        saving = false;
                        saved = fu;
                        if (gone) return;
                        if (fu == null) {
                            toast("Couldn't save the picture" + (fw != null ? ": " + fw : ""));
                            return;
                        }
                        new Prefs(MarsActivity.this).setLastResultUri(fu.toString());
                        if (thenShare) share(fu);
                        else toast("Saved in Pictures/NightSky");
                    }
                });
            }
        }, "mars-save").start();
    }

    private void share(Uri u) {
        Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "Share Mars's loop"));
    }

    // ------------------------------------------------------------------------------------------------
    // little helpers

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(0xFF1A1A1A);
        g.setStroke(dp(1), LINE);
        b.setBackground(g);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(CARD);
        g.setStroke(dp(1), LINE);
        c.setBackground(g);
        return c;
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

}
