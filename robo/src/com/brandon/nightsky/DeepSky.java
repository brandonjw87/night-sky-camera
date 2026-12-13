package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.os.SystemClock;
import android.view.View;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.MilkyWay;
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
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * The deep sky at its real size and the winter Milky Way (3.12), on the Sky Window from 40 N 75 W with the camera off.
 * Friday 15 January 2027, 9:00 PM, the phone held up to Taurus: the Pleiades drawn as a dashed ring as big as they
 * really look (f tan(MajAx/2), measured on the drawn screen too); no band, the Moon up and over half lit; the Pleiades
 * tapped: the card's size line and <b>Where in our galaxy?</b>, its map, Back; Andromeda and the Orion Nebula zoomed in;
 * red mode. Then 1:30 AM, the Moon down: the band drawn near the anticentre, brighter than the sky off it, the caption
 * "The Milky Way", the edge's card and map, red mode. The screens are drawn to PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class DeepSky {
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static int failed, passed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    /** The phone in a hand, as the Meteors robot has it (its sensors, the screen drawn). */
    final Meteors hand = new Meteors();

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
    public void deepSky() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "deepsky");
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
        try {
            evening();
            late();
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

    /** The robot's clock (the Sky Window's seam) at {@code h}:{@code m} Eastern on a day of January 2027. */
    static void clock(int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, Calendar.JANUARY, d, h, m, 0);
        long t = c.getTimeInMillis();
        SkyWindowActivity.robotAheadMs = t - System.currentTimeMillis();
        DemonStarActivity.robotAheadMs = t - System.currentTimeMillis();
    }

    // ------------------------------------------------------------------------------------------------
    // Friday 15 January 2027, 9:00 PM

    void evening() throws Exception {
        say("== Friday 15 January 2027, 9:00 PM, 40 N 75 W, the camera off");
        clock(15, 21, 0);
        open();
        check("the app read OpenNGC's list and the Milky Way's band", com.brandon.nightsky.processing.DeepSky.loaded() && MilkyWay.get() != null
                && a.deepSky != null, com.brandon.nightsky.processing.DeepSky.all().size() + " galaxies, clusters and nebulae");
        SkyWindow.Item pl = a.sky.find("Pleiades"), ald = a.sky.find("Aldebaran");
        check("the window's sky has the Pleiades with their shape, and our galaxy's middle and edge", pl != null && pl.deep != null && ald != null
                && a.sky.find(com.brandon.nightsky.processing.DeepSky.MIDDLE) != null && a.sky.find(com.brandon.nightsky.processing.DeepSky.EDGE) != null, "");
        if (pl == null || ald == null) return;
        // held up to Taurus: halfway between the Pleiades and Aldebaran
        double[] mid = unit(new double[]{pl.enu[0] + ald.enu[0], pl.enu[1] + ald.enu[1], pl.enu[2] + ald.enu[2]});
        hold(Math.toDegrees(Astro.azimuth(mid)), Math.toDegrees(Astro.altitude(mid)));
        Bitmap s1 = screen("1_taurus_9pm");
        double[] sm = sunMoon();
        check("9 PM: the Moon up and over half lit, so no Milky Way", a.deepSky.bandHidden && a.deepSky.levelsDrawn == 0 && sm[1] > 0 && sm[2] > 0.5,
                String.format(Locale.US, "the Moon %.0f° up, %.0f%% lit; the Sun %.0f°", sm[1], 100 * sm[2], sm[0]));
        double[] st = bandStats(s1);
        check("and none on the screen: the sky's blue the same on and off where the band would be", st[2] > 50 && st[3] > 50 && Math.abs(st[0] - st[1]) <= 2,
                String.format(Locale.US, "blue %.0f on (%d points), %.0f off (%d)", st[0], (int) st[2], st[1], (int) st[3]));
        // the Pleiades' dashed ring, as big as they really look
        float[] got = a.deepSky.drawnSize(pl);
        double want = a.lastView.f * Math.tan(Math.toRadians(pl.deep.majArcmin / 120.0));
        check("the Pleiades drawn as big as they look: radius f tan(MajAx/2) within 2 px", got != null && Math.abs(got[0] - want) <= 2
                && Math.abs(got[1] - want) <= 2, got == null ? "not drawn as a shape" : String.format(Locale.US, "%.1f by %.1f px, f tan(%.0f'/2) = %.1f px (f %.0f px)",
                got[0], got[1], pl.deep.majArcmin, want, a.lastView.f));
        if (got != null) {
            double[] ring = ring(s1, got[2], got[3], want);
            check("and on the drawn screen: the dashed ring's pixels at that radius, not inside or outside it", ring[1] >= 0.3 && ring[1] >= 3 * Math.max(ring[0], ring[2]),
                    String.format(Locale.US, "warm pixels round the circle at r - 7: %.0f%%, r: %.0f%%, r + 7: %.0f%%", 100 * ring[0], 100 * ring[1], 100 * ring[2]));
        }
        // tapped: the card, its size, Where in our galaxy?
        if (got != null) tap(got[2], got[3]);
        hand.idle(200);
        String title = a.cardTitle.getText().toString(), facts = a.cardFacts.getText().toString();
        check("tap the Pleiades: their card, how big they look, and Where in our galaxy?", a.cardBox.getVisibility() == View.VISIBLE && title.equals("Pleiades")
                        && facts.contains("How big it looks: nearly 5 full Moons across.") && a.deepSky.whereButton.getVisibility() == View.VISIBLE,
                title + " | " + facts.replace('\n', ' '));
        screen("2_pleiades_card");
        a.deepSky.whereButton.performClick();
        hand.idle(200);
        String words = a.deepSky.panelWords.getText().toString();
        check("Where in our galaxy?: the map from above, the Pleiades 444 light years from us, close by", a.deepSky.panel.getVisibility() == View.VISIBLE
                && a.cardBox.getVisibility() != View.VISIBLE && words.contains("444 light years") && words.contains("close"), words);
        screen("3_where_in_our_galaxy");
        boolean ours = back();
        hand.idle(100);
        check("Back closes the map (its callback on top), back to the card, still in the window", ours && a.deepSky.panel.getVisibility() != View.VISIBLE
                && a.deepSky.backCb == null && a.cardBox.getVisibility() == View.VISIBLE && !a.isFinishing(), "");
        a.closeCard();
        hand.idle(50);
        // a star's card has no map
        SkyWindow.Item betel = a.sky.find("Betelgeuse");
        if (betel != null) {
            a.showCard(betel, null);
            hand.idle(50);
            check("a star's card: no Where in our galaxy?", a.deepSky.whereButton.getVisibility() == View.GONE, "");
            a.closeCard();
        }
        zoomed("Andromeda Galaxy", 3f, "4_andromeda_3x");
        // Andromeda's map: an arrow off it, another galaxy
        SkyWindow.Item m31 = a.sky.find("Andromeda Galaxy");
        if (m31 != null) {
            a.showCard(m31, null);
            hand.idle(50);
            a.deepSky.whereButton.performClick();
            hand.idle(100);
            String mw = a.deepSky.panelWords.getText().toString();
            check("Andromeda's map: a whole other galaxy, 2.5 million light years away, off the map", a.deepSky.panel.getVisibility() == View.VISIBLE
                    && mw.contains("outside ours") && mw.contains("2.5 million light years"), mw);
            screen("4b_andromeda_map");
            a.deepSky.close();
            a.closeCard();
            hand.idle(50);
        }
        zoomed("Orion Nebula", 3f, "5_orion_nebula_3x");
        // red at night: all of it red
        hold(Math.toDegrees(Astro.azimuth(mid)), Math.toDegrees(Astro.altitude(mid)));
        a.bRed.performClick();
        hand.idle(100);
        Bitmap red = screen("6_taurus_in_red");
        int[] nr = nonRed(red);
        check("red mode: the shapes and everything else red (the window's red layer on, nothing but red drawn)", a.red
                && a.root.getLayerType() == View.LAYER_TYPE_HARDWARE && nr[0] == 0 && nr[1] > 500, nr[0] + " pixels not red, " + nr[1] + " red");
        a.bRed.performClick();
        hand.idle(100);
    }

    /** Held up to a thing, zoomed in: its shape at f tan(MajAx/2) there too. */
    void zoomed(String name, float zoom, String shot) throws Exception {
        SkyWindow.Item it = a.sky.find(name);
        if (it == null || it.deep == null) {
            check(name + " in the sky with its shape", false, "");
            return;
        }
        hold(it.azDeg, it.altDeg);
        a.zoom = zoom;
        a.window.invalidate();
        screen(shot);
        float[] got = a.deepSky.drawnSize(it);
        double wantA = a.lastView.f * Math.tan(Math.toRadians(it.deep.majArcmin / 120.0));
        double wantB = a.lastView.f * Math.tan(Math.toRadians((Double.isNaN(it.deep.paDeg) ? it.deep.majArcmin : it.deep.minArcmin) / 120.0));
        check(String.format(Locale.US, "%s at %.0fx (%.0f° up): drawn %.0f by %.0f px, f tan(axis/2)", name, zoom, it.altDeg, wantA, wantB), got != null
                && Math.abs(got[0] - wantA) <= Math.max(2, 0.02 * wantA) && Math.abs(got[1] - wantB) <= Math.max(2, 0.02 * wantB),
                got == null ? "not drawn as a shape" : String.format(Locale.US, "%.1f by %.1f px", got[0], got[1]));
        a.zoom = 1f;
        a.window.invalidate();
    }

    // ------------------------------------------------------------------------------------------------
    // Saturday 16 January 2027, 1:30 AM

    void late() throws Exception {
        say("== Saturday 16 January 2027, 1:30 AM: the Moon set at about 1:00 AM");
        close();
        clock(16, 1, 30);
        open();
        SkyWindow.Item edge = a.sky.find(com.brandon.nightsky.processing.DeepSky.EDGE);
        if (edge == null) {
            check("the edge we look out through in the sky", false, "");
            return;
        }
        // just off the edge's mark, so its own ring and line don't count as the band
        hold(edge.azDeg + 4, edge.altDeg + 3);
        Bitmap s = screen("7_milky_way_1_30am");
        double[] sm = sunMoon();
        check("1:30 AM, the Moon down: the band drawn", !a.deepSky.bandHidden && a.deepSky.levelsDrawn >= 1,
                String.format(Locale.US, "%d levels drawn; the Moon %.0f°", a.deepSky.levelsDrawn, sm[1]));
        double[] p = new double[2];
        boolean on = a.lastView.project(enu(edge.dir), p) && a.lastView.onScreen(p[0], p[1], 0);
        check("near the anticentre, the faintest level fills the screen", on && MilkyWay.filled(a.deepSky.outlines[0], p[0], p[1]),
                String.format(Locale.US, "the anticentre at %.0f, %.0f", p[0], p[1]));
        double[] st = bandStats(s);
        check("on the drawn screen the band is brighter and bluer than the sky off it", st[2] > 50 && st[3] > 20 && st[0] - st[1] >= 6,
                String.format(Locale.US, "blue %.0f on the band (%d points), %.0f off it (%d)", st[0], (int) st[2], st[1], (int) st[3]));
        // the caption on the band, away from anything named
        String caption = "";
        String sub = "";
        for (int k = 0; k < 24 && !caption.equals("The Milky Way"); k++) {
            double l = 166 + 3 * (k % 12), b = k < 12 ? 2.5 : -2.5;
            double[] d = com.brandon.nightsky.processing.DeepSky.galactic(l, b);
            if (!MilkyWay.get().inside(0, d[0], d[1], d[2])) continue;
            double[] e = enu(d);
            hold(Math.toDegrees(Astro.azimuth(e)), Math.toDegrees(Astro.altitude(e)));
            screen(null);
            caption = a.caption.getText().toString();
            sub = a.sub.getText().toString();
        }
        check("the middle on the band, nothing named near it: the caption says The Milky Way, and that we look out through its thin edge",
                caption.equals("The Milky Way") && sub.contains("thin outer edge"), caption + " | " + sub);
        screen("8_the_milky_way_caption");
        // the edge's card and map
        hold(edge.azDeg + 4, edge.altDeg + 3);
        screen(null);
        a.showCard(edge, null);
        hand.idle(100);
        check("the edge's card: Where in our galaxy?", a.cardTitle.getText().toString().equals("The edge we look out through")
                && a.deepSky.whereButton.getVisibility() == View.VISIBLE && a.cardStory.getText().toString().contains("Cassiopeia, Perseus, Auriga and Gemini"),
                a.cardTitle.getText().toString());
        a.deepSky.whereButton.performClick();
        hand.idle(200);
        check("its map: straight out from the middle, through the thin outer edge", a.deepSky.panel.getVisibility() == View.VISIBLE
                && a.deepSky.panelWords.getText().toString().contains("thin outer edge"), a.deepSky.panelWords.getText().toString());
        screen("9_edge_map");
        back();
        a.closeCard();
        hand.idle(50);
        a.bRed.performClick();
        hand.idle(100);
        Bitmap red = screen("10_milky_way_in_red");
        int[] nr = nonRed(red);
        check("red mode at 1:30 AM: the band red too", a.red && nr[0] == 0 && nr[1] > 500, nr[0] + " pixels not red, " + nr[1] + " red");
        a.bRed.performClick();
        hand.idle(100);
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
        if (a.camOn) a.bCam.performClick();
        hand.idle(100);
        check("the camera off", !a.camOn, "");
    }

    void close() {
        ctrl.pause().stop().destroy();
    }

    /** The window drawn as a person sees it (saved as {@code name}, if not null). */
    Bitmap screen(String name) throws Exception {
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
        Bitmap b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new android.graphics.Canvas(b));
        if (name != null) Moon.save(b, name);
        return b;
    }

    /** A tap on the window at window pixels (x, y), through the window's own "what's under a tap" (as the Comet robot does). */
    void tap(float x, float y) {
        a.window.tap(x, y);
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
    }

    /** Back as Android sends it: the window's topmost back callback, when it's the map's. */
    boolean back() {
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        android.window.OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean ours = top != null && top == a.deepSky.backCb;
        if (ours) top.onBackInvoked();
        return ours;
    }

    /** A J2000 direction at the window's moment (east-north-up). */
    double[] enu(double[] j2000) {
        double[] e = new double[3];
        Rot.apply(toEnu(), j2000[0], j2000[1], j2000[2], e);
        return e;
    }

    double[] toEnu() {
        return Astro.j2000ToEnu(Astro.jdUtc(a.now() + a.offsetMs), Math.toRadians(LAT), Math.toRadians(LON));
    }

    double[] sunMoon() {
        long t = a.now() + a.offsetMs;
        double lat = Math.toRadians(LAT), lon = Math.toRadians(LON);
        return new double[]{Math.toDegrees(Astro.altitude(Astro.sunEnu(t, lat, lon))), Math.toDegrees(Astro.altitude(Astro.moonEnu(t, lat, lon))),
                Astro.moonIllumination(Astro.jdTt(Astro.jdUtc(t)))};
    }

    static double[] unit(double[] v) {
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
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
     * The sky's blue on the drawn screen where the band is (in at least one level, by the band's own count at each
     * point's direction) and where it isn't: medians over a grid of points above the horizon, leaving out anything
     * brighter than the night sky and the band (stars, lines, words, shapes). {on, off, points on, points off}.
     */
    double[] bandStats(Bitmap b) {
        SkyWindow.View v = a.lastView;
        MilkyWay mw = MilkyWay.get();
        double[] R = toEnu();
        List<Integer> on = new ArrayList<Integer>(), off = new ArrayList<Integer>();
        for (int y = (int) (0.12 * b.getHeight()); y < 0.66 * b.getHeight(); y += 9) {
            for (int x = 6; x < b.getWidth() - 6; x += 9) {
                double[] e = v.enuAt(x, y);
                if (e[2] < 0.05) continue;
                int c = b.getPixel(x, y);
                int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
                if (Math.max(r, Math.max(g, bl)) > 60) continue;
                // east-north-up back to J2000
                double jx = R[0] * e[0] + R[3] * e[1] + R[6] * e[2], jy = R[1] * e[0] + R[4] * e[1] + R[7] * e[2], jz = R[2] * e[0] + R[5] * e[1] + R[8] * e[2];
                (mw.depth(jx, jy, jz) > 0 ? on : off).add(bl);
            }
        }
        return new double[]{median(on), median(off), on.size(), off.size()};
    }

    static double median(List<Integer> l) {
        if (l.isEmpty()) return Double.NaN;
        Collections.sort(l);
        return l.get(l.size() / 2);
    }

    /** The share of 180 directions round (x, y) with a warm (the ring's) pixel at radius r - 7, r and r + 7 (within 1.5 px). */
    double[] ring(Bitmap b, float x, float y, double r) {
        double[] out = new double[3];
        for (int j = 0; j < 3; j++) {
            double rr = r + (j - 1) * 7;
            int hits = 0;
            for (int k = 0; k < 180; k++) {
                double ang = 2 * Math.PI * k / 180;
                boolean warm = false;
                for (double dr = -1.5; dr <= 1.5 && !warm; dr += 0.5) {
                    int px = (int) Math.round(x + (rr + dr) * Math.cos(ang)), py = (int) Math.round(y + (rr + dr) * Math.sin(ang));
                    if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) continue;
                    int c = b.getPixel(px, py);
                    int cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255;
                    warm = cr > 110 && cg > 90 && cb < cr - 30;
                }
                if (warm) hits++;
            }
            out[j] = hits / 180.0;
        }
        return out;
    }

    /** Pixels of the drawn screen with green or blue in them (not red), and red ones. */
    static int[] nonRed(Bitmap b) {
        int not = 0, red = 0;
        for (int y = 0; y < b.getHeight(); y += 2) {
            for (int x = 0; x < b.getWidth(); x += 2) {
                int c = b.getPixel(x, y);
                int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
                if (g > 6 || bl > 6) not++;
                else if (r > 6) red++;
            }
        }
        return new int[]{not, red};
    }
}
