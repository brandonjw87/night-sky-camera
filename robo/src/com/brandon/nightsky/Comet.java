package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyWindow;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;

import java.io.File;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Comet Encke (3.12) from 40 N 75 W, the robot's clock at 6:15 PM on Wednesday 27 January 2027 (nautical dusk): the Sky
 * Window with the phone held up to the comet (its head and its tail, away from the Sun), Find listing it with its brightness
 * and "west-south-west", found with the 5x camera's frame and the Comet preset's button, its card when tapped; the Tonight
 * card's comet line, and its tap to the Sky tab; then 5 February, when neither shows. The screens are drawn to PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Comet {
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static int failed, passed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    /** The phone in a hand, as the Meteors robot has it (its sensors, the screen drawn). */
    final Meteors hand = new Meteors();
    /** The tail's end higher on the screen than the head (the Sun below the horizon under it). */
    boolean tailUp;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        System.out.flush();
        if (ok) passed++;
        else failed++;
    }

    static void say(String s) {
        System.out.println(s);
        System.out.flush();
    }

    @Test
    public void comet() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "comet");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        Shadows.shadowOf(app).declareComponentUnbindable(new ComponentName(app, CaptureService.class));
        Prefs prefs = new Prefs(app);
        // nothing asked of the internet: no weather forecast, no satellites' orbits
        prefs.setForecast(false);
        prefs.setSatelliteData(false);
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 20;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        prefs.savePlace(place);
        phone();
        FakeMediaStore.install(new File(out, "media"));
        check("the app read its comets (assets/comets.json): Comet Encke", Comets.find("Comet Encke") != null, Comets.all().size() + " comet(s)");
        try {
            evening();
            gone();
        } finally {
            SkyWindowActivity.robotAheadMs = 0;
            DemonStarActivity.robotAheadMs = 0;
        }
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", failed, passed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** The phone: its main camera and 5x as a Pixel 10 Pro XL describes them, its rotation sensors, the GPS on, predictive back. */
    void phone() throws Exception {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", Window.camera(6.9f, 1.68f, 9.792f, 7.3728f, 10f, 4080, 3072));
        Shadows.shadowOf(cm).addCamera("3", Moon.camera((float) SimTele.FOCAL_MM, (float) SimTele.F_NUMBER, (float) (SimTele.W * SimTele.PITCH_UM / 1000),
                (float) (SimTele.H * SimTele.PITCH_UM / 1000), 3f));
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        hand.ssm = Shadows.shadowOf(sm);
        hand.game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        hand.rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        hand.ssm.addSensor(hand.game);
        hand.ssm.addSensor(hand.rv);
        hand.cat = SkyCatalog.get(app);
        LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        Shadows.shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
    }

    /** The robot's clock (both seams: the Sky Window's and the Tonight card's) at {@code h}:{@code m} Eastern on a day of 2027. */
    static void clock(int mo, int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, mo - 1, d, h, m, 0);
        long t = c.getTimeInMillis();
        SkyWindowActivity.robotAheadMs = t - System.currentTimeMillis();
        DemonStarActivity.robotAheadMs = t - System.currentTimeMillis();
    }

    // ------------------------------------------------------------------------------------------------
    // Wednesday 27 January 2027, 6:15 PM

    void evening() throws Exception {
        say("== Wednesday 27 January 2027, 6:15 PM (nautical dusk), 40 N 75 W");
        clock(1, 27, 18, 15);
        open();
        SkyWindow.Item it = a.sky.find("Comet Encke");
        check("the window's sky has Comet Encke, a comet", it != null && it.kind == SkyWindow.Kind.COMET, it == null ? "none" : it.kind.toString());
        if (it == null) return;
        say(String.format(Locale.US, "  the comet %.1f° up, azimuth %.1f°, magnitude %.1f, tail %.1f°", it.altDeg, it.azDeg, it.mag, it.tailDeg));
        // held up to it, the compass right (the window's own lock isn't what's tried here)
        hold(it.azDeg, it.altDeg);
        android.graphics.Bitmap shot1 = screen("1_comet_in_the_window");
        double[] p = new double[2];
        boolean onScreen = a.lastView != null && a.lastView.project(enu(it), p) && Math.abs(p[0] - a.lastView.width / 2.0) < 30
                && Math.abs(p[1] - a.lastView.height / 2.0) < 30;
        check("held up to it: the comet in the middle of the window", onScreen, String.format(Locale.US, "at %.0f, %.0f", p[0], p[1]));
        int lit = tail(shot1, p, it);
        check("its tail drawn up the screen, away from the Sun (set below the comet, in the west-south-west)", lit >= 40 && tailUp, lit + " tail pixels");

        // off the middle, so nothing's over it: its name beside it; then red at night
        hold(it.azDeg + 6, it.altDeg + 4);
        screen("1b_comet_named");
        a.bRed.performClick();
        hand.idle(100);
        hold(it.azDeg + 6, it.altDeg + 4);
        screen("1c_comet_in_red");
        a.bRed.performClick();
        hand.idle(100);
        hold(it.azDeg, it.altDeg);

        // Find
        a.bFind.performClick();
        hand.idle(150);
        TextView row = findRow("Comet Encke");
        String rowText = row == null ? "" : Meteors.text(row);
        check("Find lists Comet Encke, with its brightness and west-south-west", row != null && rowText.contains("magnitude")
                && rowText.contains("west-south-west") && rowText.contains("binoculars"), rowText.replace('\n', '|'));
        hand.screen("2_find_lists_it");
        if (row != null) {
            row.performClick();
            hand.idle(150);
            check("chosen: it's being found", a.target != null && "Comet Encke".equals(a.target.name), a.target == null ? "none" : a.target.name);
            hold(it.azDeg, it.altDeg);
            hand.screen("3_found_with_the_5x_frame");
            check("got it: in the 5x camera's frame, and the button to photograph it", a.bShoot.getVisibility() == View.VISIBLE
                    && CometShot.BUTTON.equals(a.bShoot.getText().toString()), a.bShoot.getVisibility() == View.VISIBLE ? a.bShoot.getText().toString() : "no button");
            a.setTarget(null);
            hand.idle(100);
        }

        // its card
        hold(it.azDeg, it.altDeg);
        hand.screen(null);
        if (a.lastView != null && a.lastView.project(enu(it), p)) a.window.tap((float) p[0] + 3, (float) p[1] - 2);
        hand.idle(200);
        String title = Meteors.text(a.cardTitle), line = Meteors.text(a.cardLine), about = Meteors.text(a.cardAbout), story = Meteors.text(a.cardStory);
        say("  " + title + " / " + line + " / " + about + " / " + story);
        check("tapped: its card, Comet Encke", a.cardBox.getVisibility() == View.VISIBLE && "Comet Encke".equals(title), title);
        check("the card: its brightness, and west-south-west", about.contains("magnitude") && line.contains("west-south-west"), line + " / " + about);
        check("the card's story: 3.3 years round the Sun, the Taurids, the tail away from the Sun", story.contains("every 3.3 years")
                && story.contains("Taurid") && story.contains("away from the Sun"), story);
        check("the card's button: photograph it with the Comet preset", a.cardShoot.isShown() && CometShot.BUTTON.equals(Meteors.text(a.cardShoot)),
                Meteors.text(a.cardShoot));
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return !Meteors.text(a.cardRise).startsWith("Working");
            }
        }, 10_000);
        hand.screen("4_its_card");
        // its button: the Photos tab, the Comet preset chosen
        Prefs prefs = new Prefs(app);
        check("  (the Backyard preset in place before)", !Preset.COMET.equals(prefs.preset()), prefs.preset());
        a.cardShoot.performClick();
        Intent ph = Shadows.shadowOf(a).getNextStartedActivity();
        String phc = ph == null || ph.getComponent() == null ? "" : ph.getComponent().getClassName();
        check("the card's button: the Photos tab, with the Comet preset chosen", phc.equals(Tabs.screen(Tabs.PHOTOS).getName())
                && Preset.COMET.equals(prefs.preset()), phc + ", preset " + prefs.preset());
        Presets.pick(prefs, Presets.find(prefs, Preset.BACKYARD), false);
        close();

        // the Tonight card
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        DemonStar.waitIdle(1500);
        Day.layout(main);
        TextView tl = DemonStar.view(main, "Comet Encke tonight: ");
        String tonight = tl == null ? "" : tl.getText().toString();
        say("  Tonight: " + tonight);
        check("the Tonight card: Comet Encke tonight, west-south-west, at 6:14 PM, binoculars, gone by 1 February", tonight.startsWith(
                "Comet Encke tonight: 14° up in the west-south-west at 6:14 PM, about magnitude 5.") && tonight.contains(": binoculars.")
                && tonight.contains("Gone by 1 February.") && !tonight.contains("Moon"), tonight);
        DemonStar.shot(main, Math.max(0, DemonStar.top(main, "Comet Encke tonight: ") - DemonStar.dp(main, 360)), "5_tonight");
        android.widget.Button use = Moon.button((android.view.ViewGroup) DemonStar.content(main), CometShot.USE);
        check("the Tonight card: \"Use the Comet preset\"", use != null && use.isShown(), "");
        if (use != null) {
            use.performClick();
            DemonStar.waitIdle(300);
            check("  tapped: the Comet preset chosen, the button gone", Preset.COMET.equals(new Prefs(app).preset())
                    && Moon.button((android.view.ViewGroup) DemonStar.content(main), CometShot.USE) == null, new Prefs(app).preset());
            Presets.pick(new Prefs(app), Presets.find(new Prefs(app), Preset.BACKYARD), false);
        }
        if (tl != null) {
            tl.performClick();
            Intent next = Shadows.shadowOf(main).getNextStartedActivity();
            String cls = next == null || next.getComponent() == null ? "" : next.getComponent().getClassName();
            check("tapped: the Sky tab, finding Comet Encke", cls.endsWith("SkyWindowActivity") && "Comet Encke".equals(next.getStringExtra(SkyWindowActivity.EXTRA_FIND)),
                    cls + " " + (next == null ? "" : next.getStringExtra(SkyWindowActivity.EXTRA_FIND)));
        }
        mc.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // Friday 5 February 2027

    void gone() throws Exception {
        say("== Friday 5 February 2027, 6:20 PM: gone");
        clock(2, 5, 18, 20);
        open();
        check("the window's sky: no comet", a.sky.find("Comet Encke") == null, "");
        a.bFind.performClick();
        hand.idle(150);
        check("Find: no Comet Encke", a.findBox.isShown() && findRow("Comet Encke") == null && a.findList.getChildCount() > 10,
                a.findList.getChildCount() + " rows");
        hand.screen("6_feb5_find");
        close();
        ActivityController<MainActivity> mc = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity main = mc.get();
        DemonStar.waitIdle(1500);
        Day.layout(main);
        TextView tl = DemonStar.view(main, "Comet Encke");
        check("the Tonight card: no comet line", tl == null, tl == null ? "" : tl.getText().toString());
        List<String> words = DemonStar.texts(main);
        check("  (the Tonight card is there)", words.toString().contains("Planets tonight") || words.toString().contains("Plan the night"), "");
        DemonStar.shot(main, 0, "7_feb5_tonight");
        mc.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------

    void open() throws Exception {
        NightRed.afterDark(app, false); // 3.12 Red after dark: this robot's checks are on the white window
        ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        a = ctrl.get();
        hand.a = a;
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null;
            }
        }, 30_000);
        hand.screen(null);
        hand.idle(200);
    }

    void close() {
        ctrl.pause().stop().destroy();
    }

    /** The window drawn as a person sees it (saved as {@code name}, if not null). */
    android.graphics.Bitmap screen(String name) throws Exception {
        // red at night is a layer over the whole screen: drawn afresh each time (as the Meteors robot does)
        if (a.root != null && a.root.getLayerType() != View.LAYER_TYPE_NONE) a.root.destroyDrawingCache();
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        View v = a.findViewById(android.R.id.content);
        for (int k = 0; k < 2; k++) {
            v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, dm.widthPixels, dm.heightPixels);
            ShadowLooper.idleMainLooper();
        }
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, android.graphics.Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new android.graphics.Canvas(b));
        if (name != null) Moon.save(b, name);
        return b;
    }

    /** Find's row for a name. */
    TextView findRow(String name) {
        for (int i = 0; i < a.findList.getChildCount(); i++) {
            View v = a.findList.getChildAt(i);
            if (v instanceof TextView && Meteors.text((TextView) v).startsWith(name + "\n")) return (TextView) v;
        }
        return null;
    }

    /** Where the comet is now (east-north-up). */
    double[] enu(SkyWindow.Item it) {
        double[] e = new double[3];
        Rot.apply(com.brandon.nightsky.processing.Astro.j2000ToEnu(com.brandon.nightsky.processing.Astro.jdUtc(a.now()), LAT * Math.PI / 180,
                LON * Math.PI / 180), it.dir[0], it.dir[1], it.dir[2], e);
        return e;
    }

    /** The phone held up to a height and direction, the gyro's own north off but the compass right: a few readings. */
    void hold(double azDeg, double altDeg) throws Exception {
        double[] dev = Window.hold(azDeg, altDeg, 0);
        double decl = Locator.declination(a.place);
        double[] g = Rot.mul(SkyWindowActivity.rz(Meteors.GYRO_NORTH), dev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), dev);
        for (int k = 0; k < 8; k++) {
            long t = SystemClock.elapsedRealtimeNanos();
            hand.ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(hand.rv).setValues(Window.quat(m)).setTimestamp(t).build());
            hand.ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(hand.game).setValues(Window.quat(g)).setTimestamp(t).build());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * The comet's colour lit on the drawn window along where its tail should go: the pixels of its colour in a box beyond
     * the head on the side away from the Sun (the head and its glow left out).
     */
    int tail(android.graphics.Bitmap b, double[] head, SkyWindow.Item it) throws Exception {
        double[] e = enu(it), sun = com.brandon.nightsky.processing.Astro.sunEnu(a.now(), LAT * Math.PI / 180, LON * Math.PI / 180);
        double[] u = CometMark.away(e, sun);
        if (u == null) return 0;
        double len = Math.toRadians(Math.max(1, it.tailDeg));
        double[] t = {Math.cos(len) * e[0] + Math.sin(len) * u[0], Math.cos(len) * e[1] + Math.sin(len) * u[1], Math.cos(len) * e[2] + Math.sin(len) * u[2]};
        double[] q = new double[2];
        if (!a.lastView.project(t, q)) return 0;
        double dx = q[0] - head[0], dy = q[1] - head[1], l = Math.hypot(dx, dy);
        tailUp = dy < -0.8 * l;
        double k = Math.max(l, 28 * a.getResources().getDisplayMetrics().density) / l;
        int n = 0, rgb = Comets.COLOUR & 0xFFFFFF;
        for (double f = 0.55; f <= 0.95; f += 0.05) {
            int x = (int) Math.round(head[0] + dx * k * f), y = (int) Math.round(head[1] + dy * k * f);
            for (int oy = -2; oy <= 2; oy++) {
                for (int ox = -2; ox <= 2; ox++) {
                    int px = x + ox, py = y + oy;
                    if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) continue;
                    int c = b.getPixel(px, py);
                    int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
                    // tinted toward the comet's green-cyan and brighter than the sky behind it
                    if (g > 40 && g >= r + 10 && bl >= r && g + bl > 90 && (rgb & 0xFF00) != 0) n++;
                }
            }
        }
        return n;
    }
}
