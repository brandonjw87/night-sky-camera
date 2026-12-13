package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.EyeCount;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.ReportCard;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.ShowerPicture;

import java.io.File;
import java.util.TimeZone;

/**
 * 3.12 Watch count: the shower picture's card for the meteors you counted on the watch that night. The taps are matched
 * to the camera's meteors (each at most once; see {@link EyeCount}), the matched ones ringed on the picture, and the
 * card shows the night as a strip (your taps above, the camera's meteors below, each pair joined) with what it says:
 * how many both caught, how many only your eyes did, and the shower's rate from your count.
 */
final class EyeCard {
    private EyeCard() {}

    /** The strip's size (px). */
    static final int STRIP_W = 1000, STRIP_H = 300;

    /**
     * The night's eye count beside its camera meteors (off the main thread), or null when the watch counted nothing that
     * night. The rate's faintest stars come from the sessions' own sky readings (each photo's measured sky brightness).
     */
    static EyeCount.Together together(Context app, ShowerPicture.Night n, MeteorShowers.Shower shower, TimeZone tz) {
        if (n == null || n.date.isEmpty()) return null;
        EyeCount.Count c = WatchMeteors.night(app, n.date);
        if (c == null || c.taps.isEmpty()) return null;
        double lat = Double.NaN, lon = Double.NaN, sum = 0;
        int k = 0;
        File root = SessionController.sessionsRoot(app);
        for (ShowerPicture.Session s : n.sessions) {
            if (Double.isNaN(lat) && !Double.isNaN(s.lat) && !Double.isNaN(s.lon)) {
                lat = s.lat;
                lon = s.lon;
            }
            try {
                String json = new SessionStore(new File(root, s.folder)).readText("report.json");
                if (json == null || json.isEmpty()) continue;
                double m = ReportCard.fromJson(json).skyMag;
                if (!Double.isNaN(m)) {
                    sum += m;
                    k++;
                }
            } catch (RuntimeException ignored) {
                // no reading from this one
            }
        }
        if (Double.isNaN(lat)) {
            Locator.Place p = new Prefs(app).savedPlace();
            if (p != null) {
                lat = p.latDeg;
                lon = p.lonDeg;
            }
        }
        return EyeCount.together(c, n.meteors, shower, lat, lon, k > 0 ? sum / k : Double.NaN, System.currentTimeMillis(), tz);
    }

    /** The night's strip (off the main thread). */
    static Bitmap strip(EyeCount.Together t, TimeZone tz) {
        Bitmap b = Bitmap.createBitmap(STRIP_W, STRIP_H, Bitmap.Config.ARGB_8888);
        EyeCount.strip(new CanvasPainter(b), STRIP_W, STRIP_H, t, tz);
        return b;
    }

    /** The card, styled as the shower picture's own. */
    static LinearLayout card(Activity a, EyeCount.Together t, Bitmap strip) {
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(d, 14), dp(d, 12), dp(d, 14), dp(d, 12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(ShowerActivity.CARD);
        g.setStroke(dp(d, 1), ShowerActivity.LINE);
        g.setCornerRadius(dp(d, 12));
        l.setBackground(g);
        l.addView(text(a, "Your eyes and the camera", 18, ShowerActivity.GOLD, true));
        if (strip != null) {
            ImageView iv = new ImageView(a);
            iv.setImageBitmap(strip);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setContentDescription("The night's meteors: your taps on the watch above the line, the camera's below, each pair joined");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(d, 8);
            l.addView(iv, lp);
            TextView key = text(a, "Gold: both saw it. White: only your eyes. Grey: only the camera. Orange: a fireball.", 12, ShowerActivity.DIM, false);
            l.addView(key, top(d, 4));
        }
        for (int i = 0; i < t.lines.size(); i++) {
            String s = t.lines.get(i);
            boolean rate = s.startsWith("From your count");
            l.addView(text(a, s, i == 0 ? 15 : 14, i == 0 || rate ? ShowerActivity.WHITE : ShowerActivity.GREY, i == 0 || rate), top(d, 6));
        }
        return l;
    }

    private static TextView text(Activity a, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static LinearLayout.LayoutParams top(float d, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(d, topDp);
        return lp;
    }

    private static int dp(float d, int v) {
        return Math.round(v * d);
    }
}
