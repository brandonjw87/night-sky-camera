package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.CometPhoto;
import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.PostProcessor;
import com.brandon.nightsky.processing.RgbImage;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.SkyHunt;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;

/**
 * 3.12 Comet: once a photo is developed, a comet that should be in it looked for ({@link CometPhoto}); what was found
 * kept with the session (comet.json) for the result's card, and when it's there, the comet's "photographed" Sky Hunt card
 * caught with a close-up of it.
 */
final class CometWatch {
    static final String FILE = "comet.json";

    private CometWatch() {
    }

    /** Looks (never costs the photo: anything wrong is written in the session's log). */
    static void measure(Context c, SessionStore st, PostProcessor.Output o) {
        try {
            if (o == null || o.image == null || o.solution == null || Double.isNaN(o.solutionJd) || Comets.all().isEmpty()) return;
            CometPhoto.Result r = CometPhoto.look(o.image, o.solution, o.solutionJd, o.referenceStars);
            if (r == null) return;
            st.log(String.format(Locale.US, "comet: %s %s (predicted %.1f, %.1f; %s): %s", r.comet, r.found ? "found" : "not found",
                    r.px, r.py, Double.isNaN(r.fwhmPx) ? "not measured" : String.format(Locale.US,
                            "%.1f px wide, the stars %.1f, %.2f deg off, %.0f sigma", r.fwhmPx, r.starFwhmPx, r.offDeg, r.snr), r.line));
            write(new File(st.dir, FILE), r.toJson());
            Comets.Comet k = Comets.find(r.id);
            if (!r.found || k == null) return;
            Bitmap snap = null;
            try {
                snap = snap(o.image, r.x, r.y, Hunt.SNAP);
                SkyHunt.Outcome out = Hunt.catchDay(c, k.photoCardId(), snap);
                if (out != null) st.log("comet: Sky Hunt " + k.photoCardId() + (out.fresh ? ", a new card" : "") + (out.points > 0 ? ", +" + out.points : ""));
            } finally {
                if (snap != null) snap.recycle();
            }
        } catch (IOException | RuntimeException e) {
            st.log("comet: " + e);
        }
    }

    /** Whether a session (its folder's name) has a comet looked for in it. */
    static boolean offered(Context c, String folder) {
        return folder != null && !folder.isEmpty() && new File(new File(SessionController.sessionsRoot(c), folder), FILE).isFile();
    }

    static CometPhoto.Result load(File dir) {
        try {
            File f = new File(dir, FILE);
            return f.isFile() ? CometPhoto.Result.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** The result's card: the comet, and what was found. */
    static View resultCard(Activity a, String folder, int red, int redDim) {
        CometPhoto.Result r = load(new File(SessionController.sessionsRoot(a), folder));
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        float d = a.getResources().getDisplayMetrics().density;
        l.setPadding(Math.round(14 * d), Math.round(12 * d), Math.round(14 * d), Math.round(12 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF140404);
        g.setStroke(Math.max(1, Math.round(d)), 0xFF3A0E0C);
        g.setCornerRadius(12 * d);
        l.setBackground(g);
        TextView t = new TextView(a);
        t.setText(r == null ? "Comet" : r.comet + (r.found ? ": photographed!" : ""));
        t.setTextSize(17);
        t.setTextColor(red);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        l.addView(t);
        TextView line = new TextView(a);
        line.setText(r == null ? "" : r.line);
        line.setTextSize(14);
        line.setTextColor(redDim);
        l.addView(line);
        return l;
    }

    /** A close-up round (x, y), {@code size} square: the sky's level taken off and the faint glow lifted. */
    static Bitmap snap(RgbImage img, double x, double y, int size) {
        int half = 80, cx = (int) Math.round(x), cy = (int) Math.round(y), n = 2 * half;
        float[][] ch = {img.r, img.g, img.b};
        double[] bg = new double[3];
        double peak = 0;
        for (int c = 0; c < 3; c++) {
            float[] v = new float[n * n];
            int k = 0;
            for (int j = -half; j < half; j++) {
                for (int i = -half; i < half; i++) {
                    int xx = Math.max(0, Math.min(img.width - 1, cx + i)), yy = Math.max(0, Math.min(img.height - 1, cy + j));
                    v[k++] = ch[c][yy * img.width + xx];
                }
            }
            Arrays.sort(v);
            bg[c] = v[v.length / 2];
        }
        for (int j = -2; j <= 2; j++) {
            for (int i = -2; i <= 2; i++) {
                int xx = Math.max(0, Math.min(img.width - 1, cx + i)), yy = Math.max(0, Math.min(img.height - 1, cy + j));
                int o = yy * img.width + xx;
                peak = Math.max(peak, img.r[o] - bg[0] + img.g[o] - bg[1] + img.b[o] - bg[2]);
            }
        }
        double scale = Math.max(1e-6, peak / 3);
        int[] px = new int[size * size];
        for (int j = 0; j < size; j++) {
            for (int i = 0; i < size; i++) {
                int xx = Math.max(0, Math.min(img.width - 1, cx - half + i * n / size)), yy = Math.max(0, Math.min(img.height - 1, cy - half + j * n / size));
                int o = yy * img.width + xx, rgb = 0xFF000000;
                for (int c = 0; c < 3; c++) {
                    double v = Math.max(0, (ch[c][o] - bg[c]) / scale);
                    int b = (int) Math.round(255 * Math.min(1, asinh(6 * v) / asinh(6)));
                    rgb |= b << (16 - 8 * c);
                }
                px[j * size + i] = rgb;
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    private static double asinh(double x) {
        return Math.log(x + Math.sqrt(x * x + 1));
    }

    private static void write(File f, String text) throws IOException {
        try (OutputStream os = new FileOutputStream(f)) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
