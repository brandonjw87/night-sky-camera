package com.brandon.nightsky;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Clouds;
import com.brandon.nightsky.processing.Contrails;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.Eratosthenes;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Snowflakes;
import com.brandon.nightsky.processing.SolarRegions;
import com.brandon.nightsky.processing.SunDiary;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunsetForecast;
import com.brandon.nightsky.processing.Tonight;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Day tab (3.7): the daytime sky, for the camera. Today's Sun (sunrise, sunset, the golden and blue hours, how
 * long your shadow is, its path across today's sky drawn), then the two big ones, the Sunshot (sunspots through a solar
 * filter on the 5x, counted, numbered as NOAA numbers them) and the Halo &amp; Rainbow Hunter (the wide camera shows
 * where the ice-crystal halos and rainbows would be, and checks for them), then Venus in daylight, and the daytime
 * cards caught for Sky Hunt. Since 3.8 also the Plane Spotter (the planes overhead, named, and found on the 5x) with
 * today's contrails, the Cloud Collector (the ten kinds of cloud, named on the main camera) and the Moon by day. Since
 * 3.9 the Sunset Lab (the low Sun measured on the 5x, the green flash watched for, the Earth's shadow, with the sunset
 * colour forecast), the Snowflake Catcher (snow crystals named on the macro camera) and Measure the Earth (as
 * Eratosthenes did).
 */
public final class DayActivity extends Activity {
    private DayUi ui;
    private Prefs prefs;
    private Locator.Place place;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout col;
    private TextView sunNow, sunLines, sunshotLine, haloLine, venusLine, huntLine, dateLine, planeLine, contrailLine, cloudLine, moonLine;
    /** The Sunset Lab's, the Snowflake Catcher's and Measure the Earth's lines (3.9). */
    private TextView sunsetLine, sunsetColourLine, snowLine, earthLine;
    /** The Rainbow Lab's line (3.10). */
    private TextView rainbowLine;
    /** Planets and stars by day's lines, in Venus's card (3.11). */
    private DayTargetActivity.DayLines dayStars;
    private SunPathView pathView;
    private Button venusFind, venusShoot, moonFind;
    /** The tab bar (for the robots). */
    View tabs;
    private boolean askedFix;
    private final Runnable minute = new Runnable() {
        @Override
        public void run() {
            fill();
            main.postDelayed(this, 60_000L);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new DayUi(this);
        prefs = new Prefs(this);
        place = Locator.best(this, prefs);
        getWindow().getDecorView().setBackgroundColor(DayUi.BG);
        getWindow().setStatusBarColor(DayUi.BG);
        getWindow().setNavigationBarColor(DayUi.TAB_BG);
        // dark icons on the light bars
        getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        build();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(DayUi.BG);
        ScrollView sv = new ScrollView(this);
        col = ui.column();
        col.setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(24));
        sv.addView(col);
        FrameLayout.LayoutParams svlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        svlp.bottomMargin = ui.dp(Tabs.HEIGHT_DP);
        root.addView(sv, svlp);
        tabs = Tabs.bar(this, Tabs.DAY, DayUi.ORANGE, DayUi.TAB_DIM, DayUi.TAB_BG, true);
        root.addView(tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.statusBars());
                col.setPadding(ui.dp(16), i.top + ui.dp(14), ui.dp(16), ui.dp(24));
                tabs.dispatchApplyWindowInsets(in);
                return in;
            }
        });
        setContentView(root);

        col.addView(ui.text("Day", 32, DayUi.INK, true));
        dateLine = ui.text("", 14, DayUi.SUB, false);
        col.addView(dateLine, ui.gap(2));

        // today's Sun: the numbers, the shadow, the path
        LinearLayout sun = ui.card();
        sun.addView(ui.kicker("TODAY'S SUN", DayUi.ORANGE));
        sunNow = ui.text("", 18, DayUi.INK, true);
        sun.addView(sunNow, ui.gap(6));
        pathView = new SunPathView(this);
        sun.addView(pathView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(170)));
        sunLines = ui.text("", 15, DayUi.INK, false);
        sun.addView(sunLines, ui.gap(6));
        Button path = ui.button("See its path in the sky", false);
        path.setTag("day:path");
        path.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(Tabs.intent(DayActivity.this, Tabs.SKY));
            }
        });
        sun.addView(path, ui.gap(10));
        col.addView(sun, ui.gap(14));

        // the Sunshot
        LinearLayout shot = ui.card();
        shot.addView(ui.kicker("SUNSHOT", DayUi.ORANGE));
        shot.addView(ui.text("Sunspots on the 5x", 21, DayUi.INK, true), ui.gap(4));
        shot.addView(ui.text("Tape a solar filter over the camera bar and the phone stacks 150 frames of the Sun, finds every spot group, "
                + "counts them the way astronomers have since 1848, and names each one with NOAA's number for it.", 14, DayUi.SUB, false), ui.gap(4));
        sunshotLine = ui.text("", 15, DayUi.INK, false);
        shot.addView(sunshotLine, ui.gap(8));
        Button open = ui.button("Open the Sunshot", true);
        open.setTag("day:sunshot");
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, SunActivity.class));
            }
        });
        shot.addView(open, ui.gap(10));
        TextView warn = ui.text("Never point the camera, or your eyes, at the Sun without a solar filter.", 13, DayUi.RED, true);
        shot.addView(warn, ui.gap(8));
        col.addView(shot, ui.gap(14));

        // the Sunset Lab (3.9)
        LinearLayout sunset = ui.card();
        sunset.addView(ui.kicker("SUNSET LAB", DayUi.ORANGE));
        sunset.addView(ui.text("The sunset, measured on the 5x", 21, DayUi.INK, true), ui.gap(4));
        sunset.addView(ui.text("The air near the ground bends the low Sun's light: it squashes the Sun and paints a thin green rim on top. "
                + "The 5x measures both against the textbook, watches the last sliver for the green flash, and makes a slow-motion GIF of "
                + "the last seconds. Then turn round for the Earth's shadow and the pink Belt of Venus.", 14, DayUi.SUB, false), ui.gap(4));
        sunsetLine = ui.text("", 15, DayUi.INK, false);
        sunset.addView(sunsetLine, ui.gap(8));
        sunsetColourLine = ui.text("", 14, DayUi.SUB, false);
        sunset.addView(sunsetColourLine, ui.gap(6));
        LinearLayout sr = new LinearLayout(this);
        Button shadow = ui.button("The Earth's shadow", false);
        shadow.setTag("day:shadow");
        shadow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, ShadowActivity.class));
            }
        });
        Button lab = ui.button("Open the Sunset Lab", true);
        lab.setTag("day:sunset");
        lab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, SunsetActivity.class));
            }
        });
        sr.addView(shadow, ui.weight());
        sr.addView(lab, ui.weight());
        sunset.addView(sr, ui.gap(10));
        col.addView(sunset, ui.gap(14));

        // the Halo & Rainbow Hunter
        LinearLayout halo = ui.card();
        halo.addView(ui.kicker("HALO & RAINBOW HUNTER", DayUi.SKY));
        halo.addView(ui.text("Rings round the Sun, sundogs, rainbows", 21, DayUi.INK, true), ui.gap(4));
        halo.addView(ui.text("Hold the phone up: the wide camera shows where each would be in the sky right now, worked out from how ice "
                + "crystals and raindrops bend sunlight, and checks the picture for the real thing.", 14, DayUi.SUB, false), ui.gap(4));
        haloLine = ui.text("", 15, DayUi.INK, false);
        halo.addView(haloLine, ui.gap(8));
        Button hunt = ui.button("Open the Halo Hunter", true);
        hunt.setTag("day:halo");
        hunt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, HaloActivity.class));
            }
        });
        halo.addView(hunt, ui.gap(10));
        col.addView(halo, ui.gap(14));

        // the Rainbow Lab (3.10)
        LinearLayout bow = ui.card();
        bow.addView(ui.kicker("RAINBOW LAB", DayUi.SKY));
        bow.addView(ui.text("Make a rainbow and measure it", 21, DayUi.INK, true), ui.gap(4));
        bow.addView(ui.text("Stand with the Sun at your back and spray a hose's mist. The wide camera finds the bow, measures how big it is and "
                + "reads its colours, and works out from them how much water bends light and how big your drops are, each beside the "
                + "textbook's.", 14, DayUi.SUB, false), ui.gap(4));
        rainbowLine = ui.text("", 15, DayUi.INK, false);
        bow.addView(rainbowLine, ui.gap(8));
        Button bowLab = ui.button("Open the Rainbow Lab", true);
        bowLab.setTag("day:rainbowlab");
        bowLab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, RainbowActivity.class));
            }
        });
        bow.addView(bowLab, ui.gap(10));
        col.addView(bow, ui.gap(14));

        // the Plane Spotter (3.8)
        LinearLayout plane = ui.card();
        plane.addView(ui.kicker("PLANE SPOTTER", DayUi.SKY));
        plane.addView(ui.text("Every plane overhead, named", 21, DayUi.INK, true), ui.gap(4));
        plane.addView(ui.text("Airliners radio out who they are, where, how high and how fast, twice a second. Thousands of volunteers' "
                + "receivers share what they hear: the Sky tab shows each plane where it is, and the 5x finds the speck and tells you it's "
                + "a Boeing 787 from London, 7 miles up.", 14, DayUi.SUB, false), ui.gap(4));
        planeLine = ui.text("", 15, DayUi.INK, false);
        plane.addView(planeLine, ui.gap(8));
        contrailLine = ui.text("", 14, DayUi.SUB, false);
        plane.addView(contrailLine, ui.gap(6));
        LinearLayout pr = new LinearLayout(this);
        Button planeSky = ui.button("See them in the sky", false);
        planeSky.setTag("day:planesky");
        planeSky.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(Tabs.intent(DayActivity.this, Tabs.SKY));
            }
        });
        Button plane5x = ui.button("Spot one on the 5x", true);
        plane5x.setTag("day:plane");
        plane5x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, PlaneActivity.class));
            }
        });
        pr.addView(planeSky, ui.weight());
        pr.addView(plane5x, ui.weight());
        plane.addView(pr, ui.gap(10));
        col.addView(plane, ui.gap(14));

        // the Plane Transit Hunter (3.11)
        LinearLayout transit = ui.card();
        transit.addView(ui.kicker("PLANE TRANSITS", DayUi.SKY));
        transit.addView(ui.text("A plane across the Moon or the Sun", 21, DayUi.INK, true), ui.gap(4));
        transit.addView(ui.text("From the planes' own broadcasts the phone works out which one will fly right in front of the Moon (or the Sun, "
                + "through the solar filter), where to stand and when. Then it counts down, shoots the half-second crossing on the 5x by "
                + "itself, and names the plane.", 14, DayUi.SUB, false), ui.gap(4));
        Button tr = ui.button("Open the Plane Transit Hunter", true);
        tr.setTag("day:planetransit");
        tr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, PlaneTransitActivity.class));
            }
        });
        transit.addView(tr, ui.gap(10));
        transit.addView(ui.text("The Sun only through a solar filter, and never look at it: watch only the phone.", 13, DayUi.RED, true), ui.gap(8));
        col.addView(transit, ui.gap(14));

        // the Cloud Collector (3.8)
        LinearLayout cloud = ui.card();
        cloud.addView(ui.kicker("CLOUD COLLECTOR", DayUi.SKY));
        cloud.addView(ui.text("Name the ten kinds of cloud", 21, DayUi.INK, true), ui.gap(4));
        cloud.addView(ui.text("The camera measures a cloud the way weather observers do (how big its lumps look, fibres, shading, edges, "
                + "the Sun through it), checks the forecast's cloud at each height, and offers its three best guesses. You decide. "
                + "Plus a cyanometer: how blue is the sky?", 14, DayUi.SUB, false), ui.gap(4));
        cloudLine = ui.text("", 15, DayUi.INK, false);
        cloud.addView(cloudLine, ui.gap(8));
        Button cl = ui.button("Open the Cloud Collector", true);
        cl.setTag("day:cloud");
        cl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, CloudActivity.class));
            }
        });
        cloud.addView(cl, ui.gap(10));
        col.addView(cloud, ui.gap(14));

        // the Snowflake Catcher (3.9)
        LinearLayout snow = ui.card();
        snow.addView(ui.kicker("SNOWFLAKE CATCHER", DayUi.SKY));
        snow.addView(ui.text("Name the snow crystal on your sleeve", 21, DayUi.INK, true), ui.gap(4));
        snow.addView(ui.text("Catch falling snow on a dark glove and hold the phone close: the macro camera measures a crystal (how big, how "
                + "many arms, branched or plain, frosted or clumped), the forecast says how cold the cloud it grew in was, and together "
                + "they name it, from the classic six-armed star to the rare twelve-armed one.", 14, DayUi.SUB, false), ui.gap(4));
        snowLine = ui.text("", 15, DayUi.INK, false);
        snow.addView(snowLine, ui.gap(8));
        Button sn = ui.button("Open the Snowflake Catcher", true);
        sn.setTag("day:snow");
        sn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, SnowActivity.class));
            }
        });
        snow.addView(sn, ui.gap(10));
        col.addView(snow, ui.gap(14));

        // Venus in daylight
        LinearLayout venus = ui.card();
        venus.addView(ui.kicker("VENUS IN DAYLIGHT", DayUi.SKY));
        venusLine = ui.text("", 15, DayUi.INK, false);
        venus.addView(venusLine, ui.gap(6));
        LinearLayout vr = new LinearLayout(this);
        venusFind = ui.button("Find it", false);
        venusFind.setTag("day:venusfind");
        venusFind.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(Tabs.intent(DayActivity.this, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, "Venus")
                        .putExtra(SkyWindowActivity.EXTRA_FROM, "day"));
            }
        });
        venusShoot = ui.button("Spot it on the 5x", true);
        venusShoot.setTag("day:venus5x");
        venusShoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, VenusActivity.class));
            }
        });
        vr.addView(venusFind, ui.weight());
        vr.addView(venusShoot, ui.weight());
        venus.addView(vr, ui.gap(10));
        dayStars = new DayTargetActivity.DayLines(this, ui, venus); // planets and stars by day (3.11)
        col.addView(venus, ui.gap(14));

        // Measure the Earth (3.9)
        LinearLayout earth = ui.card();
        earth.addView(ui.kicker("MEASURE THE EARTH", DayUi.ORANGE));
        earth.addView(ui.text("How big is the Earth? Measure it", 21, DayUi.INK, true), ui.gap(4));
        earth.addView(ui.text("About 240 BC, Eratosthenes measured the whole Earth with a shadow and a map. Your phone does it in two "
                + "minutes: the camera measures how far the Sun is from straight overhead, the almanac knows where on Earth it's straight "
                + "overhead right now, and the map says how far away that is.", 14, DayUi.SUB, false), ui.gap(4));
        earthLine = ui.text("", 15, DayUi.INK, false);
        earth.addView(earthLine, ui.gap(8));
        Button ea = ui.button("Measure the Earth", true);
        ea.setTag("day:measure");
        ea.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(DayActivity.this, EarthActivity.class));
            }
        });
        earth.addView(ea, ui.gap(10));
        col.addView(earth, ui.gap(14));

        // the Moon by day (3.8)
        LinearLayout moon = ui.card();
        moon.addView(ui.kicker("THE MOON BY DAY", DayUi.SKY));
        moonLine = ui.text("", 15, DayUi.INK, false);
        moon.addView(moonLine, ui.gap(6));
        moonFind = ui.button("Find it", false);
        moonFind.setTag("day:moonfind");
        moonFind.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(Tabs.intent(DayActivity.this, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, "the Moon")
                        .putExtra(SkyWindowActivity.EXTRA_FROM, "day"));
            }
        });
        moon.addView(moonFind, ui.gap(10));
        col.addView(moon, ui.gap(14));

        // the daytime cards
        LinearLayout cards = ui.card();
        cards.addView(ui.kicker("DAYTIME SKY HUNT", DayUi.ORANGE));
        huntLine = ui.text("", 15, DayUi.INK, false);
        cards.addView(huntLine, ui.gap(6));
        Button coll = ui.button("Open your collection", false);
        coll.setTag("day:hunt");
        coll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tabs.open(DayActivity.this, Tabs.HUNT);
            }
        });
        cards.addView(coll, ui.gap(10));
        col.addView(cards, ui.gap(14));
    }

    @Override
    protected void onResume() {
        super.onResume();
        place = Locator.best(this, prefs);
        fill();
        main.removeCallbacks(minute);
        main.postDelayed(minute, 60_000L);
        freshPlace();
        fetchReport();
        planes();
        clouds();
        sunsetColours();
        snow();
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(minute);
    }

    private void freshPlace() {
        if (askedFix || !Locator.allowed(this)) return;
        askedFix = true;
        Locator.refresh(this, prefs, main, 20_000L, new Locator.Listener() {
            @Override
            public void onPlace(Locator.Place p) {
                if (p == null || isFinishing()) return;
                place = p;
                fill();
            }
        });
    }

    /** The nearest plane now (asked of the open networks when the forecast is on) and today's contrails, for the Plane Spotter's card. */
    void planes() {
        final Locator.Place p = place;
        if (p == null) {
            planeLine.setText("");
            contrailLine.setText("");
            return;
        }
        if (!PlaneData.allowed(this)) {
            planeLine.setText("Planes are off: the forecast switch in Settings turns them on (it lets the app ask the internet).");
            contrailLine.setText("");
            return;
        }
        if (planeLine.getText().length() == 0) planeLine.setText("Listening for planes near you…");
        PlaneData.refresh(this, p.latDeg, p.lonDeg, false, new PlaneData.Callback() {
            @Override
            public void done(List<com.brandon.nightsky.processing.Planes.Plane> heard, String error) {
                if (isFinishing()) return;
                List<SkyWindow.Item> up = SkyWindow.planes(heard, PlaneData.routes(), p.latDeg, p.lonDeg, Double.isNaN(p.altM) ? 0 : p.altM,
                        System.currentTimeMillis());
                planeLine.setText(planeWords(up, heard, error));
            }
        });
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Contrails.Outlook o = Contrails.fromOpenMeteo(Forecasts.json(app, p.latDeg, p.lonDeg), System.currentTimeMillis());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) contrailLine.setText(Contrails.words(o));
                    }
                });
            }
        }, "contrails").start();
    }

    /** "Nearest now: Delta 1234, an Airbus A321, 34,000 ft up, ATL to BOS, 8 miles away, 41° up in the south-west. 12 planes up." */
    static String planeWords(List<SkyWindow.Item> up, List<com.brandon.nightsky.processing.Planes.Plane> heard, String error) {
        if (up.isEmpty()) {
            if (heard == null || heard.isEmpty()) return error.isEmpty() ? "No planes heard near you just now." : "No planes heard: " + error;
            return "No planes above your horizon within about 55 miles just now.";
        }
        SkyWindow.Item n = up.get(0);
        return String.format(Locale.US, "Nearest now: %s, %s, %.0f° up in the %s. %d %s over your horizon.", n.name, n.about, n.altDeg,
                DayGuide.way(n.azDeg), up.size(), up.size() == 1 ? "plane" : "planes");
    }

    /** The forecast's cloud by height for the Cloud Collector's card, and the kinds collected. */
    void clouds() {
        final Locator.Place p = place;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Clouds.Weather w = p == null ? null : Clouds.weatherFromOpenMeteo(Forecasts.json(app, p.latDeg, p.lonDeg), System.currentTimeMillis());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        SkyHunt h = Hunt.load(DayActivity.this);
                        int got = 0;
                        for (Clouds.Genus g : Clouds.ALL) if (h.has(g.card())) got++;
                        String s = Clouds.weatherWords(w);
                        cloudLine.setText((s.isEmpty() ? "" : s + "\n") + (got == 0 ? "None of the ten kinds collected yet." : got == 10
                                ? "All ten kinds collected: the Cloud Atlas is yours!" : got + " of the ten kinds collected."));
                    }
                });
            }
        }, "clouds").start();
    }

    /** NOAA's count for the Sunshot's card, fetched off the main thread. */
    private void fetchReport() {
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SolarRegions.Report r = SolarReport.get(app);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) sunshotWords(r);
                    }
                });
            }
        }, "solar-report").start();
    }

    /** Everything that changes with the time and the place. */
    void fill() {
        TimeZone tz = TimeZone.getDefault();
        long now = System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("EEEE, MMMM d", Locale.US);
        f.setTimeZone(tz);
        if (place == null) {
            dateLine.setText(f.format(new Date(now)));
            sunNow.setText("Where are you? Allow the location on the Photos tab and today's Sun is worked out for right where you stand.");
            sunLines.setText("");
            haloLine.setText("");
            venusLine.setText("");
            venusFind.setVisibility(View.GONE);
            venusShoot.setVisibility(View.GONE);
            moonLine.setText("");
            moonFind.setVisibility(View.GONE);
            sunsetLine.setText("");
            earthLine.setText("");
        } else {
            dateLine.setText(f.format(new Date(now)) + String.format(Locale.US, " · %.2f°%s, %.2f°%s", Math.abs(place.latDeg), place.latDeg >= 0 ? "N" : "S",
                    Math.abs(place.lonDeg), place.lonDeg >= 0 ? "E" : "W"));
            DayGuide.Day d = DayGuide.day(place.latDeg, place.lonDeg, now, tz);
            sunNow.setText(nowWords(d));
            StringBuilder sb = new StringBuilder();
            for (String s : DayGuide.lines(d, tz)) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(s);
            }
            sunLines.setText(sb.toString());
            pathView.set(d, DayGuide.sunPath(d, place.latDeg, place.lonDeg, 10), DayGuide.hourMarks(d, place.latDeg, place.lonDeg, tz), tz);
            haloLine.setText(HaloOptics.outlook(d.altNow));
            DayGuide.Venus v = DayGuide.venus(place.latDeg, place.lonDeg, now, tz);
            venusLine.setText(DayGuide.venusWords(v, tz));
            venusFind.setVisibility(View.VISIBLE);
            venusShoot.setVisibility(v.alt > 0 ? View.VISIBLE : View.GONE);
            DayGuide.MoonDay md = DayGuide.moon(place.latDeg, place.lonDeg, now, tz);
            moonLine.setText(DayGuide.moonWords(md, tz));
            moonFind.setVisibility(md.alt > 0 ? View.VISIBLE : View.GONE);
            sunsetLine.setText(sunsetWords(place.latDeg, place.lonDeg, now, tz));
            earthLine.setText(earthWords(Eratosthenes.advice(place.latDeg, place.lonDeg, now, tz), tz));
        }
        rainbowLine.setText(RainbowActivity.dayWords(this, place, now, tz)); // the Rainbow Lab (3.10)
        dayStars.fill(this, place); // planets and stars by day (3.11)
        huntWords();
        if (sunshotLine.getText().length() == 0) sunshotWords(SolarReport.kept(this));
    }

    /** "The Sun is 28° up in the south. Your shadow is 1.9 times as long as you are tall." */
    static String nowWords(DayGuide.Day d) {
        if (d.altNow <= -0.8) {
            long next = d.sunrise > d.nowMs ? d.sunrise : 0;
            return next > 0 ? "The Sun is down: it rises at " + Tonight.clock(next, TimeZone.getDefault()) + "." : "The Sun is down for today.";
        }
        double sh = d.shadow();
        String shadow = sh > 20 ? "Shadows are very long now." : sh >= 1.05 ? String.format(Locale.US, "Your shadow is %.1f times as long as you are tall.", sh)
                : sh >= 0.95 ? "Your shadow is as long as you are tall." : String.format(Locale.US, "Your shadow is only %.0f%% of your height.", sh * 100);
        return String.format(Locale.US, "The Sun is %.0f° up in the %s. %s", d.altNow, DayGuide.way(d.azNow), shadow);
    }

    private void sunshotWords(SolarRegions.Report r) {
        StringBuilder sb = new StringBuilder();
        if (r != null) {
            int g = r.regions.size();
            sb.append(String.format(Locale.US, "NOAA's count today: %d (%d numbered %s, %d spots).", r.count(), g, g == 1 ? "group" : "groups", r.spots()));
        } else {
            sb.append("NOAA's count shows here when the phone is online.");
        }
        List<SunDiary.Entry> diary = SunDiary.fromJson(prefs.sunDiary());
        if (!diary.isEmpty()) {
            SunDiary.Entry e = diary.get(0);
            SimpleDateFormat f = new SimpleDateFormat("MMMM d", Locale.US);
            sb.append(String.format(Locale.US, "\nYour last Sunshot, %s: a sunspot number of %d.", f.format(new Date(e.ms)), e.count));
        }
        sunshotLine.setText(sb.toString());
    }

    /** "Today's sunset is at 4:38 PM in the south-west. The Lab opens at 3:52 PM, when the Sun is under 8° up." */
    static String sunsetWords(double lat, double lon, long now, TimeZone tz) {
        DayGuide.Day d = DayGuide.day(lat, lon, now, tz);
        long opens = SunsetActivity.nextLow(lat, lon, now, SunsetActivity.OPEN_DEG);
        StringBuilder sb = new StringBuilder();
        if (d.sunset > now) sb.append(String.format(Locale.US, "Today's sunset is at %s in the %s.", Tonight.clock(d.sunset, tz), DayGuide.way(d.sunsetAz)));
        else if (d.sunset > 0 && now - d.sunset < 45 * 60_000L) sb.append("The Sun has set: turn round for the Earth's shadow and the Belt of Venus.");
        else if (d.sunset > 0) sb.append("Today's sunset was at ").append(Tonight.clock(d.sunset, tz)).append('.');
        else sb.append("No sunset here today.");
        if (opens > 0 && opens <= now + 60_000L) sb.append(" The Lab is open now: the Sun is low.");
        else if (opens > 0) {
            boolean morning = SunGeo.view(opens + 60_000L, lat, lon).alt > SunGeo.view(opens, lat, lon).alt;
            sb.append(" The Lab opens ").append(SunsetActivity.at(opens, now)).append(morning ? ", for the sunrise." : ", when the Sun is under 8° up.");
        }
        return sb.toString();
    }

    /** "Best today from 10:05 AM to 2:20 PM, while the Sun is over 15° up." */
    static String earthWords(Eratosthenes.Advice a, TimeZone tz) {
        if (a == null) return "";
        if (a.noonAlt < Eratosthenes.MIN_ALT_DEG) {
            return String.format(Locale.US, "The Sun only gets %.0f° up today: too low to measure well. Try on a day when it climbs past %.0f°.", a.noonAlt,
                    Eratosthenes.MIN_ALT_DEG);
        }
        if (a.amFrom == 0 || a.pmTo == 0) return "The Sun is high all day today: any time is good.";
        if (a.allDay) {
            return String.format(Locale.US, "Best today any time from %s to %s, while the Sun is over %.0f° up.", Tonight.clock(a.amFrom, tz),
                    Tonight.clock(a.pmTo, tz), Eratosthenes.MIN_ALT_DEG);
        }
        return String.format(Locale.US, "Best today from %s to %s or from %s to %s, while the Sun is %.0f° to %.0f° up: the lower it is, the better the "
                        + "answer.", Tonight.clock(a.amFrom, tz), Tonight.clock(a.amTo, tz), Tonight.clock(a.pmFrom, tz), Tonight.clock(a.pmTo, tz),
                Eratosthenes.MIN_ALT_DEG, Eratosthenes.BEST_TOP_DEG);
    }

    /** The next sunset's (and sunrise's) colour forecast, for the Sunset Lab's card. */
    void sunsetColours() {
        final Locator.Place p = place;
        if (p == null) {
            sunsetColourLine.setText("");
            return;
        }
        if (!prefs.forecast()) {
            sunsetColourLine.setText("The sunset colour forecast is off: the forecast switch in Settings turns it on.");
            return;
        }
        SunsetForecasts.refresh(this, p.latDeg, p.lonDeg, false, new SunsetForecasts.Callback() {
            @Override
            public void done(List<SunsetForecast.Outlook> o, String error) {
                if (isFinishing()) return;
                if (o == null || o.isEmpty()) {
                    sunsetColourLine.setText(error.isEmpty() ? "" : "No sunset colour forecast just now: " + error);
                    return;
                }
                sunsetColourLine.setText(o.get(0).sentence);
            }
        });
    }

    /** Snow in the forecast and where it grows, for the Snowflake Catcher's card, and the kinds caught. */
    void snow() {
        final Locator.Place p = place;
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Snowflakes.Weather w = p == null ? null : Snowflakes.fromOpenMeteo(Forecasts.json(app, p.latDeg, p.lonDeg), System.currentTimeMillis());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        SkyHunt h = Hunt.load(DayActivity.this);
                        int got = 0;
                        for (String[] c : SkyHunt.SNOW_CARDS) if (h.has(c[0])) got++;
                        String s = Snowflakes.weatherWords(w);
                        int all = SkyHunt.SNOW_CARDS.length;
                        snowLine.setText((s.isEmpty() ? "" : s + "\n") + (got == 0 ? "No snow crystals caught yet." : got == all
                                ? "All " + all + " kinds caught: you're a snow scientist!" : got + " of the " + all + " kinds caught."));
                    }
                });
            }
        }, "snow").start();
    }

    private void huntWords() {
        SkyHunt h = Hunt.load(this);
        int got = 0;
        StringBuilder names = new StringBuilder();
        for (String[] c : SkyHunt.DAYTIME) {
            if (!h.has(c[0])) continue;
            got++;
            if (names.length() > 0) names.append(", ");
            names.append(c[1]);
        }
        int planes = 0, clouds = 0;
        for (String[] c : SkyHunt.PLANE_CARDS) if (h.has(c[0])) planes++;
        for (String[] c : SkyHunt.CLOUD_CARDS) if (h.has(c[0])) clouds++;
        int sunsets = 0, snow = 0;
        for (String[] c : SkyHunt.SUNSET_CARDS) if (h.has(c[0])) sunsets++;
        for (String[] c : SkyHunt.SNOW_CARDS) if (h.has(c[0])) snow++;
        String more = String.format(Locale.US, " Planes: %d of %d. Clouds and the blue: %d of %d. Sunsets and twilight: %d of %d. Snow crystals: %d of %d.",
                planes, SkyHunt.PLANE_CARDS.length, clouds, SkyHunt.CLOUD_CARDS.length, sunsets, SkyHunt.SUNSET_CARDS.length, snow,
                SkyHunt.SNOW_CARDS.length);
        // the Sun's spin (3.11)
        int spin = 0;
        for (String[] c : SkyHunt.SPIN_CARDS) if (h.has(c[0])) spin++;
        more += String.format(Locale.US, " The Sun's spin: %d of %d.", spin, SkyHunt.SPIN_CARDS.length);
        huntLine.setText((got == 0 ? String.format(Locale.US, "%d daytime cards to catch: the Sun and its spots, halos, sundogs, rainbows, Venus at "
                + "noon, and a space station crossing the Sun (300 points).", SkyHunt.DAYTIME.length)
                : String.format(Locale.US, "%d of %d daytime cards caught: %s.", got, SkyHunt.DAYTIME.length, names)) + more);
    }

    /**
     * Today's path of the Sun across the sky, as if looking south (north in the southern half of the world): the
     * horizon along the bottom, east on the left, the hours marked, the golden hours deeper gold, and the Sun now.
     */
    static final class SunPathView extends View {
        private DayGuide.Day day;
        private List<double[]> path, marks;
        private TimeZone tz;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), gold = new Paint(Paint.ANTI_ALIAS_FLAG), ground = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), sun = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG);

        SunPathView(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(3 * d);
            line.setColor(0xFFFFB74D);
            line.setStrokeCap(Paint.Cap.ROUND);
            gold.set(line);
            gold.setStrokeWidth(5 * d);
            gold.setColor(0xFFE65100);
            ground.setColor(0xFFD7C4B2);
            ground.setStrokeWidth(2 * d);
            text.setColor(DayUi.SUB);
            text.setTextSize(11 * d);
            tick.setColor(0xFF8D6E63);
            tick.setStrokeWidth(1.5f * d);
            sun.setColor(0xFFFFA000);
            setContentDescription("Today's path of the Sun across the sky");
        }

        void set(DayGuide.Day d, List<double[]> p, List<double[]> m, TimeZone z) {
            day = d;
            path = p;
            marks = m;
            tz = z;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (day == null || path == null || path.size() < 2) return;
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), padX = 14 * d, top = 18 * d, base = h - 26 * d;
            // azimuth along the bottom from the path's ends (a little room each side), height up to the noon height
            double az0 = 1e9, az1 = -1e9, maxAlt = 5;
            boolean south = day.noonAlt > 0 && Math.abs(az(path.get(path.size() / 2)) - 180) < 90;
            for (double[] q : path) {
                double a = azFacing(q, south);
                az0 = Math.min(az0, a);
                az1 = Math.max(az1, a);
                maxAlt = Math.max(maxAlt, alt(q));
            }
            az0 -= 8;
            az1 += 8;
            double topAlt = maxAlt + 6;
            c.drawLine(0, base, w, base, ground);
            float[] xy = new float[2];
            Path pp = new Path();
            boolean started = false;
            for (double[] q : path) {
                place(q, south, az0, az1, topAlt, padX, w - padX, top, base, xy);
                if (!started) pp.moveTo(xy[0], xy[1]);
                else pp.lineTo(xy[0], xy[1]);
                started = true;
            }
            c.drawPath(pp, line);
            // the golden hours: the path under 6° up, deeper gold
            Path gp = new Path();
            float[] prev = null;
            for (double[] q : path) {
                place(q, south, az0, az1, topAlt, padX, w - padX, top, base, xy);
                boolean low = alt(q) <= DayGuide.GOLDEN_TOP;
                if (low && prev != null) {
                    gp.moveTo(prev[0], prev[1]);
                    gp.lineTo(xy[0], xy[1]);
                }
                prev = low ? new float[]{xy[0], xy[1]} : null;
            }
            c.drawPath(gp, gold);
            // where the Sun is now (its hour's label is left out under it)
            float[] sunXy = null;
            if (day.altNow > -0.8) {
                double[] now = {day.nowMs, Math.sin(Math.toRadians(day.azNow)) * Math.cos(Math.toRadians(day.altNow)),
                        Math.cos(Math.toRadians(day.azNow)) * Math.cos(Math.toRadians(day.altNow)), Math.sin(Math.toRadians(day.altNow))};
                place(now, south, az0, az1, topAlt, padX, w - padX, top, base, xy);
                sunXy = new float[]{xy[0], xy[1]};
            }
            // the hours
            if (marks != null) {
                SimpleDateFormat f = new SimpleDateFormat("h", Locale.US);
                f.setTimeZone(tz);
                for (double[] q : marks) {
                    place(q, south, az0, az1, topAlt, padX, w - padX, top, base, xy);
                    c.drawCircle(xy[0], xy[1], 3 * d, tick);
                    String s = f.format(new Date((long) q[0]));
                    float tx = xy[0] - text.measureText(s) / 2, ty = xy[1] - 7 * d;
                    if (sunXy != null && Math.abs(xy[0] - sunXy[0]) < 18 * d && Math.abs(ty - text.getTextSize() / 3 - sunXy[1]) < 20 * d) continue;
                    c.drawText(s, tx, ty, text);
                }
            }
            // the ends: sunrise and sunset, and which way
            String l = south ? "East" : "West", r = south ? "West" : "East";
            c.drawText(l, padX * 0.4f, h - 8 * d, text);
            c.drawText(r, w - padX * 0.4f - text.measureText(r), h - 8 * d, text);
            String mid = south ? "South" : "North";
            c.drawText(mid, w / 2 - text.measureText(mid) / 2, h - 8 * d, text);
            // the Sun now, if it's up
            if (sunXy != null) {
                xy[0] = sunXy[0];
                xy[1] = sunXy[1];
                for (int k = 0; k < 8; k++) {
                    double a = Math.PI * k / 4;
                    c.drawLine(xy[0] + (float) Math.cos(a) * 9 * d, xy[1] + (float) Math.sin(a) * 9 * d, xy[0] + (float) Math.cos(a) * 13 * d,
                            xy[1] + (float) Math.sin(a) * 13 * d, gold);
                }
                c.drawCircle(xy[0], xy[1], 7 * d, sun);
            }
        }

        static double alt(double[] q) {
            return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, q[3]))));
        }

        static double az(double[] q) {
            double a = Math.toDegrees(Math.atan2(q[1], q[2]));
            return a < 0 ? a + 360 : a;
        }

        /** The azimuth as the chart runs: east to west through south, or (facing north) west to east through north. */
        static double azFacing(double[] q, boolean south) {
            double a = az(q);
            if (south) return a;
            // facing north: east on the right; measured from west (270) round through north to east (90)
            double b = 360 - a;
            return b >= 180 ? b - 360 : b;
        }

        static void place(double[] q, boolean south, double az0, double az1, double topAlt, float x0, float x1, float top, float base, float[] out) {
            double a = azFacing(q, south);
            out[0] = (float) (x0 + (a - az0) / (az1 - az0) * (x1 - x0));
            out[1] = (float) (base - Math.max(0, alt(q)) / topAlt * (base - top));
        }
    }
}
