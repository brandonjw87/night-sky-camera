package com.brandon.nightsky;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.CancelledException;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.GifWriter;
import com.brandon.nightsky.processing.GreenFlash;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunsetForecast;
import com.brandon.nightsky.processing.SunsetLook;
import com.brandon.nightsky.processing.Tonight;
import com.brandon.nightsky.processing.TradingCards;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sunset Lab (3.9): the low Sun on the 5x telephoto, measured. Near the horizon the air bends the Sun's light up by
 * about the Sun's own width, its bottom edge more than its top, so the setting Sun is squashed (to about 0.84 of its
 * width as its lower edge touches a sea horizon); and it bends green light a few arcseconds more than red, so a green
 * Sun stands just above the red one: when the red has set, that green sliver is the green flash. Two things to do:
 * <ul>
 * <li><b>Measure its shape:</b> two seconds of RAW frames stacked ({@link MoonStack}, each colour kept from its own
 * samples, unsharpened so the edges stay where they fell), then its outline on rays from the middle and an ellipse
 * fitted, against the textbook's refraction for this air measured the same way ({@link SunsetLook},
 * {@link Refraction}); and each colour's edge against the others: the green rim.</li>
 * <li><b>Watch for the green flash:</b> every frame kept, the last five seconds, till the Sun has been gone a second and
 * a half ({@link MoonCamera#watch}); then each frame's light and colour ({@link GreenFlash}); the moment it went
 * against the almanac's sunset, which is for a flat sea, so the difference is the skyline's own height; and the end as
 * a GIF four times slower than life.</li>
 * </ul>
 * Safety: the camera stays shut while the Sun's middle is more than {@link #OPEN_DEG}° up; above {@link #BARE_DEG}° the
 * solar filter stays on (the bare Sun stops the camera, as on the Sunshot); lower, the air itself dims it thousands of
 * times, and the 5x may look at it bare. The screen says never to look at the Sun through anything.
 */
public final class SunsetActivity extends Activity implements MoonCamera.Listener {
    private static final int REQ_CAMERA = 43;
    /** The camera opens with the Sun's middle this low (apparent degrees), and may see it bare this low. */
    static final double OPEN_DEG = 8, BARE_DEG = 3;
    /** The Sun's middle this far below the horizon (apparent degrees) and it has set: the Lab waits for the next. */
    static final double SET_DEG = -1.2;
    /** Frames for the shape (two seconds). */
    static final int SHAPE_FRAMES = 60;
    /** Height over width under this: the flattened Sun's card. */
    static final double FLAT = 0.95;
    /** The first of the Sun's card: measured in the morning with its middle at most this high (apparent degrees). */
    static final double SUNRISE_DEG = 2;
    /** The end as a GIF: frames at most (three and a half seconds), each this long (hundredths: four times slower), its side (px). */
    static final int GIF_FRAMES = 105, GIF_CS = 13, GIF_SIDE = 360;
    /** The diary keeps this many lines. */
    static final int DIARY = 40;

    private DayUi ui;
    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Locator.Place place;
    private ScrollView scroll;
    private TextView sunLine, status, details, forecastText, diaryText;
    private LinearLayout warnBox, safetyBox, cameraBox, resultBox;
    private TextureView texture;
    private Overlay overlay;
    private ImageView closeUp;
    private Button agree, shapeBtn, watchBtn, refocus;
    private TextView watchHint;
    private ProgressBar bar;
    private TextView barText;
    private MoonCamera camera;
    private MoonCamera.Live live;
    private volatile Thread job;
    private volatile boolean jobCancelled;
    boolean agreed;
    private boolean askedFix, forecastAsked;
    private MediaActionSound clicks;
    /** The Sun's middle's apparent altitude now (degrees; NaN: unknown), and whether it's climbing (a morning). */
    double appAlt = Double.NaN;
    boolean morning;
    /** When the Lab next opens (Unix ms; 0: not in the next two days), when it goes under 3°, and when those were found. */
    private long opensAt, bareAt, foundAt;
    private Bitmap shown;
    private Uri saved;
    /** Whether the camera was asked for on this visit. */
    private boolean askedCamera;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            main.postDelayed(this, 10_000L);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        clicks = new MediaActionSound();
        clicks.load(MediaActionSound.SHUTTER_CLICK);
        clicks.load(MediaActionSound.STOP_VIDEO_RECORDING);
        clicks.load(MediaActionSound.START_VIDEO_RECORDING);
        build();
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
        scroll = sv;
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
        TextView title = ui.text("SUNSET LAB", 28, DayUi.ORANGE, true);
        title.setLetterSpacing(0.15f);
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
        sunLine = ui.text("", 15, DayUi.INK, false);
        col.addView(sunLine, ui.gap(4));

        // a stopped camera: the big warning
        warnBox = ui.card(DayUi.RED);
        warnBox.setVisibility(View.GONE);
        col.addView(warnBox, ui.gap(12));

        // the rules, first
        safetyBox = ui.card(DayUi.RED);
        col.addView(safetyBox, ui.gap(12));
        fillSafety();

        // the 5x's picture, the Sun ringed, its close-up in the corner
        cameraBox = ui.column();
        cameraBox.setVisibility(View.GONE);
        col.addView(cameraBox, ui.gap(12));
        // the picture is 4:3 on its side: three wide, four tall. Measured, not set after a layout: the box starts
        // hidden, so a size read from it then is 0 and the preview (and the camera, which waits for it) never comes
        FrameLayout liveBox = new FrameLayout(this) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                int w = MeasureSpec.getSize(wSpec);
                super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(w * 4 / 3, MeasureSpec.EXACTLY));
            }
        };
        liveBox.setBackgroundColor(Color.BLACK);
        texture = new TextureView(this);
        liveBox.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay = new Overlay(this);
        liveBox.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        closeUp = new ImageView(this);
        closeUp.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(Color.BLACK);
        cb.setStroke(ui.dp(1), DayUi.ORANGE);
        closeUp.setBackground(cb);
        closeUp.setPadding(ui.dp(1), ui.dp(1), ui.dp(1), ui.dp(1));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ui.dp(150), ui.dp(150), Gravity.TOP | Gravity.END);
        cl.setMargins(0, ui.dp(8), ui.dp(8), 0);
        liveBox.addView(closeUp, cl);
        status = ui.text("Opening the telephoto…", 15, Color.WHITE, true);
        status.setShadowLayer(ui.dp(3), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        liveBox.addView(status, sl);
        cameraBox.addView(liveBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        details = ui.text("", 12, DayUi.SUB, false);
        cameraBox.addView(details, ui.gap(6));
        shapeBtn = ui.button("Measure its shape", true);
        shapeBtn.setTextSize(20);
        shapeBtn.setMinHeight(ui.dp(60));
        shapeBtn.setEnabled(false);
        shapeBtn.setTag("sunset:shape");
        shapeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera == null) return;
                if (place == null) {
                    say("The Lab needs to know where you are, to tell which way is up and how low the Sun is: allow the location.");
                    return;
                }
                clicks.play(MediaActionSound.SHUTTER_CLICK);
                camera.shoot(SHAPE_FRAMES);
            }
        });
        cameraBox.addView(shapeBtn, ui.gap(12));
        watchBtn = ui.button("Watch for the green flash", false);
        watchBtn.setTextSize(18);
        watchBtn.setMinHeight(ui.dp(56));
        watchBtn.setEnabled(false);
        watchBtn.setTag("sunset:watch");
        watchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera == null) return;
                if (live != null && live.watching) {
                    camera.stopWatch();
                    return;
                }
                if (place == null) {
                    say("The Lab needs to know where you are, to tell when the Sun really set: allow the location.");
                    return;
                }
                clicks.play(MediaActionSound.START_VIDEO_RECORDING);
                camera.watch();
            }
        });
        cameraBox.addView(watchBtn, ui.gap(8));
        watchHint = ui.text("Brace the phone on something steady: a wall, a fence post, a car roof. Measure the shape any time it's under 3°: the "
                + "lower, the more squashed. Start the watch when the Sun touches the skyline and keep still till it's gone: the app keeps the "
                + "last five seconds and looks for the green.", 13, DayUi.SUB, false);
        cameraBox.addView(watchHint, ui.gap(6));
        refocus = ui.button("Focus again", false);
        refocus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (camera != null) camera.refocus();
            }
        });
        cameraBox.addView(refocus, ui.gap(8));

        // the work, then the results
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(DayUi.ORANGE));
        bar.setVisibility(View.GONE);
        col.addView(bar, ui.gap(14));
        barText = ui.text("", 14, DayUi.INK, false);
        barText.setVisibility(View.GONE);
        col.addView(barText, ui.gap(4));
        resultBox = ui.column();
        resultBox.setVisibility(View.GONE);
        col.addView(resultBox, ui.gap(14));

        // tonight's colours
        LinearLayout fc = ui.card();
        fc.addView(ui.kicker("SUNSET COLOURS", DayUi.ORANGE));
        forecastText = ui.text(Double.isNaN(placeLat()) ? "Allow the location for the sunset colour forecast." : "Asking the forecast…", 14, DayUi.INK, false);
        fc.addView(forecastText, ui.gap(6));
        col.addView(fc, ui.gap(16));

        // turn round: the Earth's shadow
        LinearLayout sh = ui.card();
        sh.addView(ui.kicker("THEN TURN ROUND", DayUi.SKY));
        sh.addView(ui.text("Once the Sun has set, look the other way, low over the opposite horizon: a blue-grey band is rising there, the Earth's own "
                + "shadow on the air, with a pink glow above it, the Belt of Venus. Best 5 to 20 minutes after sunset (and before sunrise, setting).",
                14, DayUi.INK, false), ui.gap(6));
        Button shadow = ui.button("Catch the Earth's shadow", true);
        shadow.setTag("sunset:shadow");
        shadow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SunsetActivity.this, ShadowActivity.class));
            }
        });
        sh.addView(shadow, ui.gap(10));
        col.addView(sh, ui.gap(16));

        // the diary
        LinearLayout db = ui.card();
        db.addView(ui.kicker("YOUR SUNSETS", DayUi.ORANGE));
        diaryText = ui.text("", 14, DayUi.INK, false);
        db.addView(diaryText, ui.gap(6));
        col.addView(db, ui.gap(16));
        fillDiary();

        // what's going on
        LinearLayout about = ui.card();
        about.addView(ui.kicker("WHAT'S GOING ON", DayUi.ORANGE));
        about.addView(ui.text("The air bends light coming in at a slant, like a glass of water bends a straw, and near the horizon by about half a "
                + "degree: the Sun's own width. So when the Sun's bottom edge seems to touch the skyline, the real Sun has already set. The bottom "
                + "edge comes in through more air and is bent more than the top, so the low Sun looks squashed, up to a sixth.\n\n"
                + "The air bends green and blue light a little more than red, so there's a green Sun a few arcseconds (a hair's width at arm's "
                + "length is about 30) above the red one. At the very last moment, when the red Sun has set, its green top can still show: the "
                + "green flash, a second or two long. The blue is scattered away on its long path through the air, which is also why the Sun "
                + "goes red. You need clear air and a far, flat horizon, like the sea's.", 14, DayUi.INK, false), ui.gap(6));
        col.addView(about, ui.gap(16));
        tick();
    }

    private double placeLat() {
        return place != null ? place.latDeg : Double.NaN;
    }

    /** The rules: the long version the first three times, then the short one; the camera opens only after the button. */
    private void fillSafety() {
        safetyBox.removeAllViews();
        safetyBox.addView(ui.kicker("SAFETY FIRST", DayUi.RED));
        boolean full = prefs.sunsetAgreed() < 3;
        if (full) {
            safetyBox.addView(ui.text("Even low and red, the Sun is still the Sun.", 16, DayUi.INK, true), ui.gap(6));
            String[] rules = {
                    "Never look at the Sun through the phone's zoom, binoculars or anything else. Watch the screen.",
                    "The 5x opens only when the Sun is under 8° up (less than a fist's width above the skyline at arm's length).",
                    "Until it's under 3°, keep the solar filter taped over the whole camera bar: if the bare Sun comes through, the app stops the "
                            + "camera by itself.",
                    "Under 3° the air dims the Sun thousands of times, so the filter can come off for the true colours. A Sun still burnt white "
                            + "isn't measured: wait till it's lower and redder.",
                    "Kids: only with a grown-up, every time.",
            };
            for (int i = 0; i < rules.length; i++) safetyBox.addView(ui.text((i + 1) + ". " + rules[i], 15, DayUi.INK, false), ui.gap(6));
        } else {
            safetyBox.addView(ui.text("Never look at the Sun through anything: watch the screen. Filter on till the Sun is under 3°, and kids only with a "
                    + "grown-up.", 15, DayUi.INK, false), ui.gap(6));
        }
        agree = ui.button("Got it: open the 5x", true);
        agree.setTag("sunset:agree");
        agree.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!inWindow()) return;
                agreed = true;
                prefs.agreeSunset();
                safetyBox.setVisibility(View.GONE);
                warnBox.setVisibility(View.GONE);
                cameraBox.setVisibility(View.VISIBLE);
                startWithPermission();
            }
        });
        safetyBox.addView(agree, ui.gap(12));
        gate();
    }

    /** Whether the Sun is low enough for the Lab and not yet set. Not while its height is unknown: the 5x stays shut. */
    boolean inWindow() {
        return !Double.isNaN(appAlt) && appAlt <= OPEN_DEG && appAlt >= SET_DEG;
    }

    private void gate() {
        if (agree == null) return;
        boolean ok = inWindow();
        agree.setEnabled(ok);
        agree.setText(ok ? "Got it: open the 5x" : opensAt > 0 ? "The Lab opens " + at(opensAt, System.currentTimeMillis()) : "The Lab opens when the Sun is low");
    }

    // ------------------------------------------------------------------------------------------------
    // the clock: how low the Sun is, every ten seconds

    void tick() {
        long now = System.currentTimeMillis();
        if (place == null) {
            appAlt = Double.NaN;
            sunLine.setText("Where you are isn't known yet, so the Lab can't tell how low the Sun is. Allow the location: the 5x stays shut "
                    + "till then.");
            if (camera != null) camera.bareOk = false;
            gate();
            return;
        }
        SunGeo.View v = SunGeo.view(now, place.latDeg, place.lonDeg);
        double app = Refraction.trueToApparent(v.alt, airFactor(now));
        appAlt = app;
        morning = SunGeo.view(now + 60_000L, place.latDeg, place.lonDeg).alt > v.alt;
        if (camera != null) {
            camera.setSun(v);
            camera.bareOk = app <= BARE_DEG;
        }
        if (now - foundAt > 5 * 60_000L || opensAt > 0 && opensAt < now || bareAt > 0 && bareAt < now) {
            opensAt = next(now, OPEN_DEG);
            bareAt = morning ? 0 : next(now, BARE_DEG);
            foundAt = now;
        }
        sunLine.setText(sunWords(v, app, now));
        watchBtn.setVisibility(morning ? View.GONE : View.VISIBLE);
        if (!inWindow() && cameraBox.getVisibility() == View.VISIBLE && job == null && (live == null || !live.watching)) {
            // the Sun climbed past 8° (a morning) or set a while ago: the camera shuts, the rules come back
            closeCamera();
            agreed = false;
            cameraBox.setVisibility(View.GONE);
            fillSafety();
            safetyBox.setVisibility(View.VISIBLE);
        }
        gate();
        if (!forecastAsked) {
            forecastAsked = true;
            forecast();
        }
    }

    /** The next moment (within two days, minute by minute) the Sun's middle is at most {@code deg} up and not yet set; 0 if none. */
    long next(long now, double deg) {
        return place == null ? 0 : nextLow(place.latDeg, place.lonDeg, now, deg);
    }

    /** {@link #next} for any place (the Day tab's card asks it too). */
    static long nextLow(double lat, double lon, long now, double deg) {
        for (long t = now; t < now + 48 * 3600_000L; t += 60_000L) {
            double a = Refraction.trueToApparent(SunGeo.view(t, lat, lon).alt, 1);
            if (a <= deg && a >= SET_DEG) return t;
        }
        return 0;
    }

    private String sunWords(SunGeo.View v, double app, long now) {
        TimeZone tz = TimeZone.getDefault();
        DayGuide.Day d = DayGuide.day(place.latDeg, place.lonDeg, now, tz);
        String way = DayGuide.way(v.az);
        if (app < SET_DEG) {
            if (d.sunset > 0 && now > d.sunset && now - d.sunset < 45 * 60_000L) {
                return "The Sun set at " + Tonight.clock(d.sunset, tz) + ". Turn round: the Earth's shadow is rising on the other side of the sky "
                        + "(below)." + (opensAt > 0 ? " The Lab opens again " + at(opensAt, now) + "." : "");
            }
            return "The Sun is down." + (opensAt > 0 ? " The Lab opens again " + at(opensAt, now) + ", for the " + (isMorning(opensAt) ? "sunrise." : "sunset.") : "");
        }
        if (app > OPEN_DEG) {
            String s = String.format(Locale.US, "The Sun is %.0f° up in the %s.", app, way);
            if (opensAt > 0) s += " The Lab opens " + at(opensAt, now) + ", when it's under 8°";
            if (d.sunset > now && !isMorning(opensAt)) s += String.format(Locale.US, "; it sets at %s in the %s", Tonight.clock(d.sunset, tz), DayGuide.way(d.sunsetAz));
            return s + ".";
        }
        String s = String.format(Locale.US, "The Sun is %.1f° up in the %s", app, way);
        if (morning) {
            s += d.sunrise > 0 ? ": it rose at " + Tonight.clock(d.sunrise, tz) + "." : ".";
        } else if (d.sunset > now) {
            s += String.format(Locale.US, " and sets at %s, in %s.", Tonight.clock(d.sunset, tz), span(d.sunset - now));
        } else {
            s += ".";
        }
        if (app > BARE_DEG) s += " Keep the solar filter on till it's under 3°" + (bareAt > now ? " (" + at(bareAt, now) + ")" : "") + ".";
        else s += " It's under 3°: the 5x can look at it bare now.";
        return s;
    }

    private boolean isMorning(long ms) {
        return ms > 0 && place != null && SunGeo.view(ms + 60_000L, place.latDeg, place.lonDeg).alt > SunGeo.view(ms, place.latDeg, place.lonDeg).alt;
    }

    /** "at 4:05 PM", or "tomorrow at 7:02 AM". */
    static String at(long ms, long now) {
        TimeZone tz = TimeZone.getDefault();
        long days = Math.round((DayGuide.midnight(ms, tz) - DayGuide.midnight(now, tz)) / 86_400_000.0);
        return (days == 1 ? "tomorrow at " : days > 1 ? new SimpleDateFormat("EEEE", Locale.US).format(new Date(ms)) + " at " : "at ") + Tonight.clock(ms, tz);
    }

    /** "8 minutes", "a minute", "1 hour 12 minutes". */
    static String span(long ms) {
        long m = Math.max(0, Math.round(ms / 60_000.0));
        if (m < 1) return "less than a minute";
        if (m == 1) return "a minute";
        if (m < 60) return m + " minutes";
        long h = m / 60;
        m %= 60;
        return h + (h == 1 ? " hour" : " hours") + (m > 0 ? " " + m + (m == 1 ? " minute" : " minutes") : "");
    }

    /** The air's density against the standard's at {@code t}, from the forecast's temperature and pressure (1 without them). */
    double airFactor(long t) {
        if (place == null) return 1;
        Tonight.Forecast f = Forecasts.cached(this, place.latDeg, place.lonDeg);
        if (f == null) return 1;
        int i = f.index(t);
        if (i < 0) return 1;
        double temp = f.temp != null ? f.temp[i] : Double.NaN, p = f.pressure != null ? f.pressure[i] : Double.NaN;
        if (Double.isNaN(temp)) temp = Refraction.STD_C;
        if (Double.isNaN(p) || p < 500 || p > 1100) p = Refraction.STD_HPA;
        return Refraction.factor(p, temp);
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        main.removeCallbacks(ticker);
        // the Sun's height now, not from before the pause, and then every ten seconds
        ticker.run();
        if (agreed && inWindow() && !(camera != null && camera.tooBright)) startWithPermission();
        freshPlace();
    }

    private void startWithPermission() {
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (!cam) {
            // once a visit: a camera turned down for good answers at once, and asking again from onResume would loop
            if (!askedCamera) {
                askedCamera = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_CAMERA);
            } else {
                say("The Sunset Lab needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
            }
            return;
        }
        startCamera();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code != REQ_CAMERA) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else say("The Sunset Lab needs the camera: allow it in Settings > Apps > Night Sky > Permissions.");
    }

    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing()) return;
                place = p;
                foundAt = 0;
                tick();
            }
        });
    }

    private void startCamera() {
        if (camera != null || !agreed) return;
        if (texture.isAvailable()) open(texture.getSurfaceTexture());
        else {
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                    open(st);
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });
        }
    }

    private void open(SurfaceTexture st) {
        if (camera != null || isFinishing() || !agreed || !inWindow()) return;
        camera = new MoonCamera(this, this, MoonCamera.SUNSET);
        if (place != null) camera.setSun(SunGeo.view(System.currentTimeMillis(), place.latDeg, place.lonDeg));
        camera.bareOk = !Double.isNaN(appAlt) && appAlt <= BARE_DEG;
        String why = camera.open(st);
        if (why != null) {
            camera = null;
            say(why);
        }
    }

    private void closeCamera() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        live = null;
        shapeBtn.setEnabled(false);
        watchBtn.setEnabled(false);
    }

    private void say(String w) {
        status.setText(w);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(ticker);
        closeCamera();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        jobCancelled = true;
        main.removeCallbacks(ticker);
        clicks.release();
    }

    @Override
    public void onLive(MoonCamera.Live l) {
        live = l;
        String w;
        if (l.stage == MoonCamera.Stage.SHOOTING && l.watching) w = l.lostFrames > 0 ? "It's gone… watching the last of it" : "Watching the last of the Sun: hold still";
        else if (l.stage == MoonCamera.Stage.SHOOTING) w = String.format(Locale.US, "Measuring: %d of %d, hold steady", l.got, l.want);
        else w = l.words;
        say(w);
        details.setText(l.lens + (l.exposure.isEmpty() ? "" : " · " + l.exposure) + (l.focus.isEmpty() ? "" : " · " + l.focus)
                + (l.fps > 0 ? String.format(Locale.US, " · %.0f frames a second", l.fps) : ""));
        boolean ready = l.stage == MoonCamera.Stage.READY && job == null;
        shapeBtn.setEnabled(ready);
        shapeBtn.setText(l.stage == MoonCamera.Stage.SHOOTING && !l.watching ? String.format(Locale.US, "Measuring %d of %d", l.got, l.want) : "Measure its shape");
        watchBtn.setEnabled(ready || l.watching);
        watchBtn.setText(l.watching ? "Stop watching" : "Watch for the green flash");
        refocus.setEnabled(l.stage == MoonCamera.Stage.READY);
        Bitmap b = MoonCamera.bitmap(l);
        if (b != null) closeUp.setImageBitmap(b);
        overlay.invalidate();
    }

    @Override
    public void onProblem(String why) {
        if (why.startsWith(MoonCamera.TOO_BRIGHT)) {
            // the bare Sun while it's still too high: the camera shut, the rules again before it opens
            closeCamera();
            agreed = false;
            cameraBox.setVisibility(View.GONE);
            warnBox.removeAllViews();
            warnBox.addView(ui.kicker("CAMERA STOPPED", DayUi.RED));
            warnBox.addView(ui.text(why.substring(MoonCamera.TOO_BRIGHT.length()), 17, DayUi.INK, true), ui.gap(6));
            warnBox.addView(ui.text("Put the solar filter back on, or wait till the Sun is under 3°" + (bareAt > System.currentTimeMillis()
                    ? " (" + at(bareAt, System.currentTimeMillis()) + ")" : "") + ".", 14, DayUi.SUB, false), ui.gap(6));
            warnBox.setVisibility(View.VISIBLE);
            fillSafety();
            safetyBox.setVisibility(View.VISIBLE);
            warnBox.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT);
            if (scroll != null) scroll.smoothScrollTo(0, 0);
            return;
        }
        // anything else (another app took the camera, an error mid-watch): shut it, so the clock can put the rules back
        closeCamera();
        say(why);
    }

    @Override
    public void onBurst(final MoonCamera.Burst b) {
        clicks.play(MediaActionSound.STOP_VIDEO_RECORDING);
        if (b.watch) {
            flash(b);
            return;
        }
        if (b.frames.size() < 12) {
            say("The Sun slipped out of the picture: only " + b.frames.size() + " frames. Try again, braced against something.");
            return;
        }
        shape(b);
    }

    /** The Sun ringed on the telephoto's picture (the frame turned as the screen shows it). */
    private final class Overlay extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

        Overlay(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(DayUi.ORANGE);
            ring.setStrokeWidth(ui.dp(2));
        }

        @Override
        protected void onDraw(Canvas c) {
            MoonCamera.Live l = live;
            if (l == null || l.spot == null || !l.spot.ok || l.frameW <= 0 || l.stage == MoonCamera.Stage.SEARCHING) return;
            int so = camera != null && camera.spec != null ? camera.spec.sensorOrientation : 90;
            double nx = l.spot.x / l.frameW, ny = l.spot.y / l.frameH, vx, vy;
            switch (((so % 360) + 360) % 360) {
                case 90: vx = 1 - ny; vy = nx; break;
                case 180: vx = 1 - nx; vy = 1 - ny; break;
                case 270: vx = ny; vy = 1 - nx; break;
                default: vx = nx; vy = ny; break;
            }
            ring.setColor(l.burnt ? DayUi.RED : l.watching ? DayUi.GREEN : DayUi.ORANGE);
            float r = (float) Math.max(ui.dp(14), l.spot.r / Math.max(l.frameW, l.frameH) * getHeight() * 1.3);
            c.drawCircle((float) (vx * getWidth()), (float) (vy * getHeight()), r, ring);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // its shape

    private void shape(final MoonCamera.Burst b) {
        if (job != null || place == null) return;
        startJob("Stacking " + b.frames.size() + " frames…");
        final long t = b.startMs + 1000;
        final Locator.Place pl = place;
        final double factor = airFactor(t);
        final boolean am = morning;
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                MoonStack.Result r = null;
                SunsetLook.Result look = null;
                MoonLook.Picture p = null;
                SunGeo.View v = null;
                try {
                    v = SunGeo.view(t, pl.latDeg, pl.lonDeg);
                    MoonStack.Options o = new MoonStack.Options();
                    o.expectedRadius = b.rExp;
                    // unsharpened, and each colour kept from its own samples: the edges where they fell
                    o.deconvolve = false;
                    o.keepCam = true;
                    // room for its whole width when it's squashed
                    o.room = 0.35;
                    // the zenith at the top
                    o.outUpPa = v.q;
                    r = MoonStack.stack(b.frames, b.spec, o, progress(0, 0.8f));
                    android.util.Log.i("NightSky", r != null ? r.log : "sunset stack: nothing");
                    if (r == null || r.r == null || r.cam == null) fail = "No Sun in the frames: point the phone at it and try again.";
                    else {
                        post(0.84f, "Measuring its shape and its colours");
                        SunsetLook.Crop c = SunsetLook.fromPlanes(r.cam[0], r.cam[1], r.cam[2], r.w, r.h, r.gridS, r.upPa, b.arcsecPerPx, v.q);
                        c.trueAltDeg = v.alt;
                        c.semiDeg = v.radius;
                        c.factor = factor;
                        c.ms = t;
                        c.exposure = b.exposureNs * 1e-9 * Math.max(1, b.iso);
                        c.whiteShare = whiteShare(b);
                        look = SunsetLook.measure(c);
                        android.util.Log.i("NightSky", "sunset: " + look);
                        post(0.95f, "Finishing the photo");
                        p = MoonLook.enlarge(r.r, r.g, r.b, r.w, r.h, r.cx, r.cy, r.radius, r.upPa);
                    }
                } catch (CancelledException e) {
                    fail = "";
                } catch (RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "sunset shape", e);
                    fail = "The measurement went wrong: " + e;
                }
                final String f = fail;
                final MoonStack.Result rr = r;
                final SunsetLook.Result ll = look;
                final MoonLook.Picture pp = p;
                final SunGeo.View vv = v;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        endJob();
                        if (isFinishing()) return;
                        if (f != null) {
                            if (!f.isEmpty()) say(f);
                            return;
                        }
                        showShape(rr, ll, pp, b, vv, am, factor);
                    }
                });
            }
        }, "sunset-shape");
        job = th;
        th.start();
    }

    /** The share of the Sun's samples burnt white in the burst (its middle few frames): the planes can't tell, being scaled. */
    static double whiteShare(MoonCamera.Burst b) {
        SensorSpec s = b.spec;
        int n = b.frames.size();
        double sum = 0;
        int nf = 0;
        for (int i = Math.max(0, n / 2 - 3); i < Math.min(n, n / 2 + 4); i++) {
            short[] raw = b.frames.get(i).raw;
            int top = 0;
            for (short v : raw) top = Math.max(top, v & 0xFFFF);
            double black = s.black[0], cut = black + 0.3 * (top - black), white = black + 0.98 * (s.white - black);
            int sun = 0, burnt = 0;
            for (short v : raw) {
                int x = v & 0xFFFF;
                if (x > cut) {
                    sun++;
                    if (x >= white) burnt++;
                }
            }
            if (sun > 0) {
                sum += burnt / (double) sun;
                nf++;
            }
        }
        return nf > 0 ? sum / nf : 0;
    }

    /** The shape measured: the photo with its outline, the words, saved, in the diary, and its cards caught. */
    void showShape(MoonStack.Result r, SunsetLook.Result look, MoonLook.Picture p, MoonCamera.Burst b, SunGeo.View v, boolean am, double factor) {
        clearResult();
        resultBox.setVisibility(View.VISIBLE);
        bringIntoView(resultBox);
        double app = Refraction.trueToApparent(v.alt, factor);
        resultBox.addView(ui.text(am ? "Your sunrise Sun" : "Your sunset Sun", 22, DayUi.INK, true));
        boolean got = look != null && look.found && !Double.isNaN(look.ratio);
        String head = got ? String.format(Locale.US, "%.0f%% squashed", Math.max(0, 100 * (1 - look.ratio))) : "Couldn't measure its shape";
        resultBox.addView(ui.text(head, 30, DayUi.ORANGE, true), ui.gap(2));
        resultBox.addView(ui.text(String.format(Locale.US, "The %d sharpest of %d frames, lined up and stacked, the Sun's middle %.1f° up.", r.used, r.total, app),
                13, DayUi.SUB, false), ui.gap(2));
        Bitmap bm = drawShape(p, r, look);
        ZoomImageView photo = new ZoomImageView(this);
        photo.setBackgroundColor(Color.BLACK);
        resultBox.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, getResources().getDisplayMetrics().widthPixels - ui.dp(32)));
        photo.show(bm, true);
        Bitmap old = shown;
        shown = bm;
        if (old != null && old != bm) old.recycle();
        if (got) resultBox.addView(ui.text("Dashed: a round Sun as wide as yours. Orange: the shape measured.", 13, DayUi.SUB, false), ui.gap(4));
        LinearLayout story = ui.card();
        story.addView(ui.kicker("WHAT YOU MEASURED", DayUi.ORANGE));
        StringBuilder sb = new StringBuilder();
        if (look == null) sb.append("Nothing to measure.");
        else {
            sb.append(SunsetLook.squashWords(look, am));
            // the green rim's words only when the 5x saw it
            String rim = rimSeen(look) ? SunsetLook.rimWords(look) : "";
            if (rim != null && !rim.isEmpty()) sb.append("\n\n").append(rim);
            if (!look.found && look.whyNot != null && !look.whyNot.isEmpty() && sb.indexOf(look.whyNot) < 0) sb.append("\n\n").append(look.whyNot);
        }
        story.addView(ui.text(sb.toString(), 14, DayUi.INK, false), ui.gap(6));
        resultBox.addView(story, ui.gap(10));
        LinearLayout row = new LinearLayout(this);
        Button share = ui.button("Share", true), again = ui.button("Measure again", false);
        row.addView(share, ui.weight());
        row.addView(again, ui.weight());
        resultBox.addView(row, ui.gap(10));
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (saved == null) return;
                Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, saved)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Share your sunset"));
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                resultBox.setVisibility(View.GONE);
                if (scroll != null) scroll.smoothScrollTo(0, 0);
                if (live != null) onLive(live);
            }
        });
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(b.startMs));
        saveJpeg(bm, "Sunset_" + stamp, b, got ? head + ", " + (am ? "sunrise" : "sunset") : "the low Sun");
        // the diary and the cards
        if (got) {
            addDiary(b.startMs, am ? "sunrise" : "sunset", String.format(Locale.US, "%.0f%% squashed at %.1f°", 100 * (1 - look.ratio), app)
                    + (rimSeen(look) ? String.format(Locale.US, ", green rim %.1f″", look.greenRed) : ""));
        }
        List<String> ids = new ArrayList<String>();
        if (got && look.ratio <= FLAT) ids.add("sunset:flat");
        if (got && rimSeen(look)) ids.add("sunset:greenrim");
        if (got && am && app <= SUNRISE_DEG) ids.add("sunset:sunrise");
        catches(ids, shown == null ? null : Bitmap.createScaledBitmap(shown, Hunt.SNAP, Hunt.SNAP, true),
                got ? TradingCards.squashNote(look.ratio, app) : null); // 3.12 trading cards: the squash on its back
        if (live != null) onLive(live);
    }

    /** The green rim seen: green above red by more than its own uncertainty and at least a third of the textbook's. */
    static boolean rimSeen(SunsetLook.Result r) {
        if (r == null || !r.found || Double.isNaN(r.greenRed)) return false;
        double want = Double.isNaN(r.predictedGreenRed) ? 3 : Math.max(1.5, r.predictedGreenRed / 3);
        return r.greenRed >= want;
    }

    /** The photo with the measured outline (orange) and a round Sun as wide (dashed). */
    private Bitmap drawShape(MoonLook.Picture p, MoonStack.Result r, SunsetLook.Result look) {
        Bitmap bm = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
        bm.setPixels(p.argb, 0, p.w, 0, 0, p.w, p.h);
        if (look == null || !look.found || Double.isNaN(look.a) || Double.isNaN(look.b)) return bm;
        Canvas c = new Canvas(bm);
        // the stack's pixels to the photo's (MoonLook.enlarge: k stack px a photo px, the disk's middle at the photo's)
        double k = r.radius / p.r;
        float x = (float) (p.cx + (look.cx - r.cx) / k), y = (float) (p.cy + (look.cy - r.cy) / k);
        float a = (float) (look.a / k), bb = (float) (look.b / k);
        Paint round = new Paint(Paint.ANTI_ALIAS_FLAG);
        round.setStyle(Paint.Style.STROKE);
        round.setColor(0xCCFFFFFF);
        round.setStrokeWidth(4);
        round.setPathEffect(new DashPathEffect(new float[]{18, 14}, 0));
        Paint fit = new Paint(Paint.ANTI_ALIAS_FLAG);
        fit.setStyle(Paint.Style.STROKE);
        fit.setColor(0xFFFF8F00);
        fit.setStrokeWidth(5);
        c.drawCircle(x, y, a, round);
        c.drawOval(new RectF(x - a, y - bb, x + a, y + bb), fit);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Color.WHITE);
        t.setTextSize(40);
        t.setShadowLayer(4, 0, 0, Color.BLACK);
        t.setTextAlign(Paint.Align.CENTER);
        String squashed = String.format(Locale.US, "%.0f%% squashed", 100 * (1 - look.ratio));
        CanvasPainter.fit(t, squashed, p.w - 20); // 3.12 captions fit: a small picture keeps its words
        c.drawText(squashed, p.w / 2f, p.h - 60, t);
        if (!Double.isNaN(look.predictedRatio)) {
            t.setTextSize(30);
            String book = String.format(Locale.US, "the textbook: %.0f%%", 100 * (1 - look.predictedRatio));
            CanvasPainter.fit(t, book, p.w - 20);
            c.drawText(book, p.w / 2f, p.h - 20, t);
        }
        return bm;
    }

    // ------------------------------------------------------------------------------------------------
    // the green flash

    private void flash(final MoonCamera.Burst b) {
        if (job != null) return;
        if (b.frames.size() < 10) {
            say("Too few frames were kept: start the watch again when the Sun touches the skyline.");
            return;
        }
        startJob("Looking at the last " + b.frames.size() + " frames…");
        final Locator.Place pl = place;
        final double factor = airFactor(b.startMs);
        Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                String fail = null;
                GreenFlash.Result g = null;
                Uri gif = null;
                File gifFile = null;
                Bitmap snap = null;
                try {
                    List<GreenFlash.Sample> s = new ArrayList<GreenFlash.Sample>();
                    int n = b.frames.size();
                    for (int i = 0; i < n; i++) {
                        if (jobCancelled) throw new CancelledException();
                        s.add(GreenFlash.measure(b.frames.get(i), b.spec));
                        if (i % 10 == 0) post(0.5f * i / n, "Reading each frame's light");
                    }
                    g = GreenFlash.detect(s);
                    android.util.Log.i("NightSky", "green flash: " + g);
                    // the Sky Hunt card's picture: the last light itself
                    snap = lastLightSnap(b, g);
                    post(0.55f, "Making the slow-motion GIF");
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(b.startMs));
                    // a file of its own: the last watch's GIF may still be playing from the one before
                    gifFile = new File(getCacheDir(), "sunset_" + b.startMs + ".gif");
                    writeGif(b, g, gifFile);
                    if (jobCancelled) throw new CancelledException();
                    gif = MediaSaver.saveGif(SunsetActivity.this, gifFile, "Sunset_" + stamp + "_last", new Date(b.startMs));
                } catch (CancelledException e) {
                    fail = "";
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "green flash", e);
                    if (g == null) fail = "The watch went wrong: " + e;
                }
                final String f = fail;
                final GreenFlash.Result gg = g;
                final Uri gu = gif;
                final File gf = gifFile;
                final Bitmap sn = snap;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        endJob();
                        if (isFinishing() || f != null) {
                            if (sn != null) sn.recycle();
                            if (f != null && !f.isEmpty() && !isFinishing()) say(f);
                            return;
                        }
                        showFlash(b, gg, gu, gf, pl, factor, sn);
                    }
                });
            }
        }, "sunset-flash");
        job = th;
        th.start();
    }

    /** The last light's frame as a Sky Hunt snapshot ({@link Hunt#SNAP} square), or null (off the main thread). */
    static Bitmap lastLightSnap(MoonCamera.Burst b, GreenFlash.Result g) {
        int n = b.frames.size();
        if (n == 0) return null;
        int k = n - 1;
        if (g != null && g.lastNs > 0) {
            for (int i = 0; i < n; i++) {
                if (b.frames.get(i).tNs == g.lastNs) {
                    k = i;
                    break;
                }
            }
        } else if (b.lostFrames > 0 && b.lostFrames < n) {
            k = n - b.lostFrames - 1;
        }
        MoonStack.Frame f = b.frames.get(k);
        // its own brightness: the last sliver is faint against the whole Sun's
        int[] cu = MoonLook.closeUp(f.raw, f.w, f.h, f.x0, f.y0, b.spec, Math.max(0.02, peak(f, b.spec)));
        Bitmap src = Bitmap.createBitmap(cu, Math.max(1, f.w / 2), Math.max(1, f.h / 2), Bitmap.Config.ARGB_8888);
        Bitmap out = Bitmap.createScaledBitmap(src, Hunt.SNAP, Hunt.SNAP, true);
        if (out != src) src.recycle();
        return out;
    }

    /** Clears the result, stopping a GIF still playing there. */
    private void clearResult() {
        for (int i = 0; i < resultBox.getChildCount(); i++) {
            View c = resultBox.getChildAt(i);
            if (c instanceof ImageView && ((ImageView) c).getDrawable() instanceof android.graphics.drawable.AnimatedImageDrawable) {
                ((android.graphics.drawable.AnimatedImageDrawable) ((ImageView) c).getDrawable()).stop();
            }
        }
        resultBox.removeAllViews();
    }

    /** The wall-clock moment of the last light (Unix ms): the frame the green flash's reading says, else where the camera lost it. */
    static long lastLightMs(MoonCamera.Burst b, GreenFlash.Result g) {
        int n = b.frames.size();
        long lostNs = b.lostFrames > 0 && b.lostFrames <= n ? b.frames.get(n - b.lostFrames).tNs : b.frames.get(n - 1).tNs;
        long lostMs = b.lostMs > 0 ? b.lostMs : System.currentTimeMillis();
        if (g != null && g.lastNs > 0) return lostMs + Math.round((g.lastNs - lostNs) / 1e6);
        return lostMs;
    }

    void showFlash(MoonCamera.Burst b, GreenFlash.Result g, Uri gif, File gifFile, Locator.Place pl, double factor, Bitmap snap) {
        clearResult();
        // the earlier watches' GIFs, no longer shown
        File[] old = getCacheDir().listFiles();
        if (old != null) {
            for (File o : old) {
                if (o.getName().startsWith("sunset_") && o.getName().endsWith(".gif") && !o.equals(gifFile)) o.delete();
            }
        }
        resultBox.setVisibility(View.VISIBLE);
        bringIntoView(resultBox);
        boolean set = b.lostFrames > 0 && g != null && g.lastSeen;
        boolean green = g != null && g.flash;
        resultBox.addView(ui.text(set ? "The last of the Sun" : "The watch", 22, DayUi.INK, true));
        resultBox.addView(ui.text(green ? "A GREEN FLASH!" : set ? "Gone!" : "Stopped before it set", 30, green ? DayUi.GREEN : DayUi.ORANGE, true), ui.gap(2));
        // the slowed-down end, playing
        if (gifFile != null && gifFile.exists()) {
            ImageView iv = new ImageView(this);
            iv.setBackgroundColor(Color.BLACK);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            try {
                android.graphics.drawable.Drawable d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(gifFile));
                iv.setImageDrawable(d);
                if (d instanceof android.graphics.drawable.AnimatedImageDrawable) ((android.graphics.drawable.AnimatedImageDrawable) d).start();
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("NightSky", "the GIF won't play here", e);
            }
            int side = getResources().getDisplayMetrics().widthPixels - ui.dp(32);
            resultBox.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side));
            resultBox.addView(ui.text("Four times slower than life" + (gif != null ? ": saved in Pictures/NightSky." : "."), 13, DayUi.SUB, false), ui.gap(4));
        }
        LinearLayout story = ui.card();
        story.addView(ui.kicker("WHAT THE CAMERA SAW", DayUi.ORANGE));
        StringBuilder sb = new StringBuilder();
        if (g != null && g.words != null) sb.append(g.words);
        String skyline = null;
        if (set && pl != null) {
            long last = lastLightMs(b, g);
            TimeZone tz = TimeZone.getDefault();
            DayGuide.Day d = DayGuide.day(pl.latDeg, pl.lonDeg, last, tz);
            SunGeo.View v = SunGeo.view(last, pl.latDeg, pl.lonDeg);
            // the top edge's apparent height at the last light: where the skyline is
            double top = Refraction.trueToApparent(v.alt + v.radius, factor);
            skyline = String.format(Locale.US, "%.2f°", top);
            SimpleDateFormat sec = new SimpleDateFormat("h:mm:ss a", Locale.US);
            sec.setTimeZone(tz);
            if (sb.length() > 0) sb.append("\n\n");
            sb.append("The last of it went at ").append(sec.format(new Date(last))).append('.');
            if (d.sunset > 0 && Math.abs(last - d.sunset) < 3 * 3600_000L) {
                long diff = last - d.sunset;
                sb.append(" The almanac's sunset was ").append(sec.format(new Date(d.sunset))).append(": yours came ")
                        .append(Math.abs(diff) < 1000 ? "right on time" : seconds(Math.abs(diff)) + (diff < 0 ? " earlier" : " later")).append('.');
            }
            sb.append(' ').append(skylineWords(top));
        }
        story.addView(ui.text(sb.toString(), 14, DayUi.INK, false), ui.gap(6));
        resultBox.addView(story, ui.gap(10));
        LinearLayout row = new LinearLayout(this);
        Button share = ui.button("Share the GIF", true), again = ui.button("Done", false);
        row.addView(share, ui.weight());
        row.addView(again, ui.weight());
        resultBox.addView(row, ui.gap(10));
        final Uri gu = gif;
        share.setEnabled(gu != null);
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (gu == null) return;
                Intent s = new Intent(Intent.ACTION_SEND).setType("image/gif").putExtra(Intent.EXTRA_STREAM, gu)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Share the last of the Sun"));
            }
        });
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                resultBox.setVisibility(View.GONE);
                if (scroll != null) scroll.smoothScrollTo(0, 0);
            }
        });
        if (gu != null) prefs.setLastResultUri(gu.toString());
        if (set) addDiary(lastLightMs(b, g), "watch", (green ? "a green flash!" : "the last light") + (skyline != null ? ", skyline " + skyline : ""));
        List<String> ids = new ArrayList<String>();
        if (set) ids.add("sunset:last");
        if (green) ids.add("sunset:greenflash");
        catches(ids, snap);
        if (live != null) onLive(live);
    }

    /** "1 min 20 s", "35 s". */
    static String seconds(long ms) {
        long s = Math.round(ms / 1000.0);
        return s >= 60 ? (s / 60) + " min " + (s % 60) + " s" : s + " s";
    }

    /** What the skyline's height says about where you stand. */
    static String skylineWords(double deg) {
        if (deg > 0.05) {
            return String.format(Locale.US, "So your skyline stands %.2f° up, about %s: the almanac's sunset is for a flat sea, and trees, roofs "
                    + "and hills hide the Sun sooner.", deg, deg >= 1 ? String.format(Locale.US, "%.0f finger%s width at arm's length", deg,
                    deg >= 1.5 ? "s'" : "'s") : String.format(Locale.US, "%.0f%% of the Moon's width", deg / 0.52 * 100));
        }
        if (deg >= -0.05) return "So your skyline is as flat and low as the sea's: the almanac's own horizon.";
        return String.format(Locale.US, "So your horizon is %.2f° below the level: you're up high, looking down to a far horizon, and the Sun "
                + "stays in view longer.", -deg);
    }

    /**
     * The end as a GIF: the last frames' close-ups at one brightness (so it fades as it really did), four times slower,
     * with the time to the last light on each. Two passes: the colours, then the frames (one in memory at a time).
     */
    void writeGif(MoonCamera.Burst b, GreenFlash.Result g, File out) throws IOException {
        int n = b.frames.size(), from = Math.max(0, n - GIF_FRAMES);
        SensorSpec spec = b.spec;
        // one brightness for all: the brightest of the first few frames shown
        double level = 0.05;
        for (int i = from; i < Math.min(n, from + 8); i++) level = Math.max(level, peak(b.frames.get(i), spec));
        long zero = g != null && g.lastNs > 0 ? g.lastNs : b.frames.get(Math.max(0, n - Math.max(1, b.lostFrames))).tNs;
        Bitmap frame = Bitmap.createBitmap(GIF_SIDE, GIF_SIDE, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(frame);
        Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.WHITE);
        tp.setTextSize(24);
        tp.setShadowLayer(3, 0, 0, Color.BLACK);
        Rect dst = new Rect(0, 0, GIF_SIDE, GIF_SIDE);
        int[] px = new int[GIF_SIDE * GIF_SIDE];
        int[] samples = new int[200_000];
        int ns = 0;
        for (int pass = 0; pass < 2; pass++) {
            GifWriter.Palette pal = null;
            GifWriter gw = null;
            OutputStream os = null;
            byte[] idx = null;
            if (pass == 1) {
                pal = GifWriter.Palette.cut(samples, Math.max(1, ns), 255, new int[]{0x000000, 0xFFFFFF, 0x00E676});
                os = new BufferedOutputStream(new FileOutputStream(out));
                gw = new GifWriter(os, GIF_SIDE, GIF_SIDE, pal.rgb, 0);
                idx = new byte[GIF_SIDE * GIF_SIDE];
            }
            try {
                for (int i = from; i < n; i++) {
                    if (pass == 0 && (i - from) % 3 != 0) continue;
                    MoonStack.Frame f = b.frames.get(i);
                    int[] cu = MoonLook.closeUp(f.raw, f.w, f.h, f.x0, f.y0, spec, level);
                    Bitmap src = Bitmap.createBitmap(cu, Math.max(1, f.w / 2), Math.max(1, f.h / 2), Bitmap.Config.ARGB_8888);
                    cv.drawColor(Color.BLACK);
                    cv.drawBitmap(src, null, dst, fp);
                    src.recycle();
                    double s = (f.tNs - zero) / 1e9;
                    cv.drawText(String.format(Locale.US, "%+.1f s", s), 14, GIF_SIDE - 16, tp);
                    cv.drawText("4x slower", 14, 32, tp);
                    frame.getPixels(px, 0, GIF_SIDE, 0, 0, GIF_SIDE, GIF_SIDE);
                    if (pass == 0) {
                        for (int k = (i * 7) % 11; k < px.length && ns < samples.length; k += 11) samples[ns++] = px[k] & 0xFFFFFF;
                    } else {
                        pal.index(px, GIF_SIDE, GIF_SIDE, idx);
                        gw.frame(idx, GIF_CS);
                    }
                }
                if (gw != null) gw.finish();
            } finally {
                if (os != null) os.close();
            }
        }
        frame.recycle();
    }

    /** A frame's brightest (the 99.9th percentile), as a share of the range. */
    static double peak(MoonStack.Frame f, SensorSpec spec) {
        int[] hist = new int[65536];
        for (short v : f.raw) hist[v & 0xFFFF]++;
        int want = Math.max(1, f.raw.length / 1000), seen = 0, top = 0;
        for (int v = hist.length - 1; v >= 0; v--) {
            seen += hist[v];
            if (seen >= want) {
                top = v;
                break;
            }
        }
        return Math.max(0, (top - spec.black[0]) / Math.max(1, spec.white - spec.black[0]));
    }

    // ------------------------------------------------------------------------------------------------
    // saving, the cards, the diary, the forecast

    private void saveJpeg(final Bitmap bm, final String name, final MoonCamera.Burst b, final String what) {
        saved = null;
        final Bitmap copy = bm.copy(Bitmap.Config.ARGB_8888, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MediaSaver.Exif e = new MediaSaver.Exif();
                    e.make = android.os.Build.MANUFACTURER;
                    e.model = android.os.Build.MODEL;
                    e.description = "Night Sky Sunset Lab: " + what + ", " + b.frames.size() + " frames stacked, " + b.lens;
                    e.exposureSeconds = b.exposureNs * 1e-9;
                    e.iso = b.iso;
                    e.fNumber = b.spec.fNumber;
                    e.focalLengthMm = b.spec.focalLengthMm;
                    e.time = new Date(b.startMs);
                    e.width = copy.getWidth();
                    e.height = copy.getHeight();
                    final Uri u = MediaSaver.saveJpeg(SunsetActivity.this, copy, name, e);
                    copy.recycle();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            saved = u;
                            if (u != null) prefs.setLastResultUri(u.toString());
                            if (!isFinishing()) ui.toast("Saved in Pictures/NightSky");
                        }
                    });
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    android.util.Log.w("NightSky", "sunset save", e);
                }
            }
        }, "sunset-save").start();
    }

    /** The Sky Hunt cards earned (off the main thread), with {@code snap} (theirs to recycle), a chime and a line for the new ones. */
    private void catches(final List<String> ids, final Bitmap snap) {
        catches(ids, snap, null);
    }

    /** 3.12 trading cards: {@link #catches(List, Bitmap)} with your measurement for the cards' backs. */
    private void catches(final List<String> ids, final Bitmap snap, final String note) {
        if (ids.isEmpty()) {
            if (snap != null) snap.recycle();
            return;
        }
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> lines = new ArrayList<String>();
                SkyHunt.Outcome best = null;
                for (String id : ids) {
                    SkyHunt.Outcome o = Hunt.catchDay(app, id, snap, note);
                    BothSaw.afterCatch(SunsetActivity.this, o, snap); // Family Hunt off the Sky tab (3.11): "Both saw it?" for the other hunters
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
                        if (play != null) HuntSounds.play(SunsetActivity.this, Chimes.forCatch(play));
                        StringBuilder sb = new StringBuilder("Sky Hunt: ");
                        for (int i = 0; i < lines.size(); i++) sb.append(i == 0 ? "" : " · ").append(lines.get(i));
                        ui.toast(sb.toString());
                    }
                });
            }
        }, "sunset-hunt").start();
    }

    /** Adds a line to the diary: when, what kind, what was found. */
    void addDiary(long ms, String kind, String what) {
        try {
            JSONArray a = new JSONArray(prefs.sunsetLog().isEmpty() ? "[]" : prefs.sunsetLog());
            JSONObject o = new JSONObject();
            o.put("ms", ms);
            o.put("kind", kind);
            o.put("what", what);
            JSONArray b = new JSONArray();
            b.put(o);
            for (int i = 0; i < a.length() && b.length() < DIARY; i++) b.put(a.get(i));
            prefs.setSunsetLog(b.toString());
        } catch (JSONException e) {
            prefs.setSunsetLog("");
        }
        fillDiary();
    }

    private void fillDiary() {
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray a = new JSONArray(prefs.sunsetLog().isEmpty() ? "[]" : prefs.sunsetLog());
            SimpleDateFormat f = new SimpleDateFormat("EEE MMM d, h:mm a", Locale.US);
            for (int i = 0; i < Math.min(6, a.length()); i++) {
                JSONObject o = a.getJSONObject(i);
                if (sb.length() > 0) sb.append('\n');
                sb.append(f.format(new Date(o.getLong("ms")))).append(": ").append(o.optString("what"));
            }
        } catch (JSONException e) {
            sb.setLength(0);
        }
        diaryText.setText(sb.length() > 0 ? sb.toString() : "Each sunset you measure or watch goes in here. Measure a few: the squash changes with the "
                + "air's temperature and pressure, and a cold, clear evening over a far horizon is the one for the green flash.");
    }

    /** The next sunset's and sunrise's colour forecast, from the cache at once and fetched if it's old. */
    private void forecast() {
        if (place == null) return;
        SunsetForecasts.refresh(this, place.latDeg, place.lonDeg, false, new SunsetForecasts.Callback() {
            @Override
            public void done(List<SunsetForecast.Outlook> o, String error) {
                if (isFinishing()) return;
                if (o == null || o.isEmpty()) {
                    forecastText.setText(error != null && !error.isEmpty() ? "No forecast right now: " + error
                            : new Prefs(SunsetActivity.this).forecast() ? "No forecast for here yet." : "The forecast is switched off in Settings.");
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (SunsetForecast.Outlook x : o) {
                    if (sb.length() > 0) sb.append("\n\n");
                    sb.append(x.sentence);
                }
                sb.append("\n\nWeather data by Open-Meteo.com; haze from CAMS (Copernicus).");
                forecastText.setText(sb.toString());
            }
        });
    }

    // ------------------------------------------------------------------------------------------------
    // the progress bar

    private void startJob(String words) {
        shapeBtn.setEnabled(false);
        watchBtn.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        barText.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        barText.setText(words);
        jobCancelled = false;
    }

    private void endJob() {
        job = null;
        bar.setVisibility(View.GONE);
        barText.setVisibility(View.GONE);
    }

    private void post(final float at, final String words) {
        main.post(new Runnable() {
            @Override
            public void run() {
                bar.setProgress(Math.round(at * 1000));
                barText.setText(words + "…");
            }
        });
    }

    private Progress progress(final float from, final float to) {
        return new Progress() {
            @Override
            public void update(final String stage, final float fraction) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        bar.setProgress(Math.round((from + (to - from) * fraction) * 1000));
                        barText.setText(stage + "…");
                    }
                });
            }

            @Override
            public boolean cancelled() {
                return jobCancelled;
            }
        };
    }

    private void bringIntoView(final View v) {
        if (scroll == null) return;
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.smoothScrollTo(0, Math.max(0, v.getTop() - ui.dp(12)));
            }
        });
    }
}
