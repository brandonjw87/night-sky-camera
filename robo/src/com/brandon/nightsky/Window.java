package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.BlackLevelPattern;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.JupiterGeo;
import com.brandon.nightsky.processing.RehearsalSky;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarLock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowLocationManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
import org.robolectric.shadows.StreamConfigurationMapBuilder;

import java.io.File;
import java.nio.ShortBuffer;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * The Sky Window end to end (3.3), on a simulated Pixel 10 Pro XL held up to a simulated night sky: the real window and
 * camera code, with the phone's rotation sensors and its main camera simulated under them. The phone points one way;
 * its compass says it points 12 degrees anticlockwise of that (the gyro, as on a real phone, knows the turns but not
 * north); the camera's RAW frames are the real sky drawn as an eighth of a second at ISO 3200 shows it
 * ({@link RehearsalSky}). The window draws the sky where the compass says; the frames show the stars; the star lock must
 * find them and move every label onto its star, to a tenth of a degree. Then: a star tapped for its card, Jupiter (or
 * the Moon) found with the arrow and the 5x's frame, the hand-off to Jupiter's moons, Sky Hunt (3.4: tonight's missions,
 * something new held in the middle and caught, checked by the stars, its snapshot, a mission, the collection's screen),
 * time travel, X-ray, red, the camera off and on, looking through the Earth, a pause, the window opened from the Jupiter
 * screen and going back to it, and day. The Sky tab (3.5): the tabs, the stars the camera sees circled, the GPS's fixes
 * putting the phone's clock right, In view now with where the window points, the cards' facts, a constellation's card,
 * and the tabs taking each other's place. The screens are drawn to PNG.
 * <p>
 * Usage: robo/run.sh Window
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Window {
    static int failed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    ShadowSensorManager ssm;
    Sensor game, rv;
    Locator.Place place;
    BrightStars cat;
    ShadowLocationManager slm;
    /** The compass's error (degrees: it says the phone points this far anticlockwise of the truth), and the gyro's own north. */
    static final double COMPASS = 12, GYRO_NORTH = 40;
    int seed = 1;

    interface Until {
        boolean done() throws Exception;
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        if (!ok) failed++;
    }

    /** How the phone was last held (its axes into east-north-up, the truth). */
    double[] held;

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void skyWindow() throws Exception {
        long started = System.currentTimeMillis();
        out = new File(System.getProperty("shots.out", "build/robo"), "window");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        ShadowApplication sa = Shadows.shadowOf(app);
        sa.grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);

        // a place where it's dark now, the Moon down if it can be, and Jupiter up if it can be
        long now = System.currentTimeMillis();
        double bestLon = Double.NaN, bestScore = -1e9;
        for (double lon = -180; lon < 180; lon += 1) {
            double sun = Astro.altitude(Astro.sunEnu(now, 39 * Astro.DEG, lon * Astro.DEG)) / Astro.DEG;
            if (sun > -18) continue;
            double moon = Astro.altitude(Astro.moonEnu(now, 39 * Astro.DEG, lon * Astro.DEG)) / Astro.DEG;
            double jup = JupiterGeo.altOnly(now, 39.0, lon);
            double score = (moon < -5 ? 100 : 0) + Math.min(jup, 50);
            if (score > bestScore) {
                bestScore = score;
                bestLon = lon;
            }
        }
        check("somewhere it's dark now at 39°N", !Double.isNaN(bestLon), "");
        if (Double.isNaN(bestLon)) throw new AssertionError("no dark sky anywhere at 39°N");
        place = new Locator.Place();
        place.latDeg = 39.0;
        place.lonDeg = bestLon;
        place.altM = 120;
        place.accuracyM = 8;
        place.timeMs = now - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        // the phone's clock in the place's own time zone, as a phone there would be (Sky Hunt's night is its evening)
        TimeZone.setDefault(TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", (int) Math.round(bestLon / 15))));
        double jupAlt = JupiterGeo.altOnly(now, 39.0, bestLon);
        say(String.format(Locale.US, "place 39.0, %.0f: Sun %.0f° down, Moon %.0f°, Jupiter %.0f° up", bestLon,
                -Astro.altitude(Astro.sunEnu(now, 39 * Astro.DEG, bestLon * Astro.DEG)) / Astro.DEG,
                Astro.altitude(Astro.moonEnu(now, 39 * Astro.DEG, bestLon * Astro.DEG)) / Astro.DEG, jupAlt));

        // the phone: its main camera (4080 x 3072 RAW, 6.9 mm f/1.68), the 5x telephoto, the rotation sensors
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        Shadows.shadowOf(cm).addCamera("0", camera(6.9f, 1.68f, 9.792f, 7.3728f, 10f, 4080, 3072));
        Shadows.shadowOf(cm).addCamera("3", Moon.camera((float) SimTele.FOCAL_MM, (float) SimTele.F_NUMBER, (float) (SimTele.W * SimTele.PITCH_UM / 1000),
                (float) (SimTele.H * SimTele.PITCH_UM / 1000), 3f));
        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        ssm = Shadows.shadowOf(sm);
        game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR);
        rv = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR);
        ssm.addSensor(game);
        ssm.addSensor(rv);
        cat = SkyCatalog.get(app);
        // the GPS (3.5): on, its fixes simulated below
        LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        slm = Shadows.shadowOf(lm);
        slm.setProviderEnabled(LocationManager.GPS_PROVIDER, true);

        // ---- the window opens
        say("== the window opens");
        NightRed.afterDark(app, false); // 3.12 Red after dark: this robot's checks are on the white window
        ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null;
            }
        }, 30_000);
        check("the sky placed for here and now", a.sky != null && a.sky.items.size() > 100, a.sky == null ? "none" : a.sky.items.size() + " things");
        TextureView tv = (TextureView) Moon.field(a, "texture");
        TextureView.SurfaceTextureListener stl = tv.getSurfaceTextureListener();
        if (stl == null) throw new AssertionError("no surface listener");
        stl.onSurfaceTextureAvailable(null, 1080, 1440);
        SkyCamera cam = a.camera;
        check("the main camera opened", cam != null && FakeSkyCamera.opened == cam && "0".equals(cam.cameraId), cam == null ? "none" : cam.cameraId);
        if (cam == null) throw new AssertionError("no camera");
        check("it started at a night exposure (the Sun is down)", cam.reqNs == SkyWindow.MAX_EXPOSURE_NS, SkyCamera.words(cam.reqNs, cam.reqIso));
        waitFor(new Until() {
            @Override
            public boolean done() {
                return !Double.isNaN(a.teleW);
            }
        }, 10_000);
        check("the 5x camera's field known, for its frame", !Double.isNaN(a.teleW) && a.teleW > 5 && a.teleW < 25,
                String.format(Locale.US, "%.1f° by %.1f°", a.teleW, a.teleH));

        // ---- held up: the compass 12 degrees off, the drawing where the compass says
        say("== held up to the sky, the compass 12° off");
        double az0 = 140, alt0 = 50;
        double[] dev = hold(az0, alt0, 0);
        sensors(dev, 6);
        screen("0_before_lock");
        double before = labelError(dev);
        check("before the lock the labels are where the compass says (about 12° off)", Math.abs(before - COMPASS) < 2.5,
                String.format(Locale.US, "%.1f° off", before));
        String pill0 = a.pill.getText().toString();
        say("  pill: " + pill0);

        // ---- the camera's frames: the night picture, then the lock
        say("== the camera's frames, and the star lock");
        final SkyCamera c0 = cam;
        int n = 0;
        while (a.fix == null && n < 16) {
            frame(c0, dev);
            n++;
        }
        check("the night picture shows (the RAW frame, stretched)", a.picture != null && a.picture.picture != null,
                a.lastFrame == null ? "no frame" : String.format(Locale.US, "%s, night %.2f", a.lastFrame.exposureWords(), a.lastFrame.night));
        check("locked onto the stars within a few frames", a.fix != null, n + " frames, " + c0.lockTries + " tries");
        if (a.fix == null) {
            for (org.robolectric.shadows.ShadowLog.LogItem li : org.robolectric.shadows.ShadowLog.getLogsForTag("NightSky"))
                if (li.msg.contains("sky window")) say("  log: " + li.msg + (li.throwable != null ? " " + li.throwable : ""));
            say("  the last frame's UTC " + (a.lastFrame == null ? "none" : new java.util.Date(a.lastFrame.utcMs) + " (" + a.lastFrame.utcMs + ")")
                    + ", the robot's clock " + new java.util.Date(System.currentTimeMillis()));
            throw new AssertionError("no lock");
        }
        say("  " + a.fix.describe());
        check("the compass's error read back", Math.abs(a.fix.headingDeg - COMPASS) < 0.5, String.format(Locale.US, "%+.2f°", a.fix.headingDeg));
        screen("1_locked");
        double after = labelError(dev);
        check("after the lock every label sits on its star (within 0.1°)", after < 0.1, String.format(Locale.US, "%.3f° off", after));
        String pill1 = a.pill.getText().toString();
        check("the top says so", pill1.startsWith("★ Star lock"), pill1);
        check("the compass no longer moves the lock (the gyro carries it)", a.yawFrozen, "");

        // ---- the Sky tab (3.5)
        skyTab(dev);

        // ---- a turn: the gyro carries the lock, the compass doesn't spoil it
        say("== a turn of 60°, the compass still off (and now 3° more)");
        double[] dev2 = hold(az0 + 60, 35, 10);
        sensors(dev2, 6, COMPASS + 3);
        double turned = labelError(dev2);
        check("after turning, the labels still on the stars", turned < 0.1, String.format(Locale.US, "%.3f° off", turned));

        // ---- a star tapped
        say("== a star tapped");
        screen(null);
        SkyWindow.View v = a.lastView;
        int bright = brightestOnScreen(v);
        check("a bright star on the screen", bright >= 0, bright >= 0 ? cat.label(bright) : "");
        if (bright >= 0) {
            double[] e = enuOf(bright);
            double[] p = new double[2];
            v.project(e, p);
            a.window.tap((float) p[0] + 4, (float) p[1] - 3);
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
            String title = a.cardTitle.getText().toString();
            check("its card opens", a.cardBox.getVisibility() == View.VISIBLE && !title.isEmpty(), title);
            waitFor(new Until() {
                @Override
                public boolean done() {
                    return !a.cardRise.getText().toString().startsWith("Working");
                }
            }, 10_000);
            say("  " + title + " / " + a.cardLine.getText() + " / " + a.cardAbout.getText() + " / " + a.cardStory.getText() + " / " + a.cardRise.getText());
            check("with when it rises and sets (or that it never sets)", a.cardRise.getText().length() > 8, a.cardRise.getText().toString());
            screen("2_card");
            String mid = a.caption.getText().toString().trim();
            check("the middle's caption names what's there (a star's constellation too)", !mid.endsWith(" in"), mid.isEmpty() ? "(nothing in the middle)" : mid);
            a.closeCard();
        }

        // ---- Find: Jupiter (or the Moon), the arrow, the 5x's frame, the hand-off
        SkyWindow.Item want = SkyWindowActivity.findItem(a.sky, "Jupiter");
        if (want == null || !(want.altDeg > 10)) want = SkyWindowActivity.findItem(a.sky, "the Moon");
        boolean shootable = want != null && want.altDeg > 10;
        say("== Find " + (want == null ? "nothing" : want.name + String.format(Locale.US, " (%.0f° up)", want.altDeg)));
        a.bFind.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("Find's list opens", a.findBox.getVisibility() == View.VISIBLE && a.findList.getChildCount() > 10, a.findList.getChildCount() + " rows");
        TextView row = null;
        for (int k = 0; k < a.findList.getChildCount(); k++) {
            View r = a.findList.getChildAt(k);
            if (r instanceof TextView && want != null && ((TextView) r).getText().toString().startsWith(SkyWindowActivity.cap(want.name))) row = (TextView) r;
        }
        check("with a row for it", row != null, "");
        if (row != null && shootable) {
            row.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            check("it's being found", a.target != null && a.target.name.equals(want.name), a.target == null ? "none" : a.target.name);
            screen("3_find");
            String cap0 = a.caption.getText().toString();
            check("the way to it, in words", cap0.startsWith(SkyWindowActivity.cap(want.name) + ":") && cap0.contains("° away"), cap0);
            // turned to it
            double[] devT = hold(want.azDeg, want.altDeg, 0);
            sensors(devT, 6, COMPASS + 3);
            screen("4_got_it");
            check("got it: the buzz, and the words", a.gotTarget && a.caption.getText().toString().startsWith("Got it!"), a.caption.getText().toString());
            check("the 5x's button shows once it's in the 5x's frame", a.bShoot.getVisibility() == View.VISIBLE, a.bShoot.getText().toString());
            a.bShoot.performClick();
            Intent next = Shadows.shadowOf(a).getNextStartedActivity();
            String cls = next == null || next.getComponent() == null ? "" : next.getComponent().getClassName();
            check("Shoot opens the 5x screen for it", cls.endsWith("moon".equals(want.shoot) ? "MoonActivity" : "JupiterActivity"), cls);
            a.setTarget(null);
        } else {
            say("  (neither Jupiter nor the Moon is up here now: the arrow and the hand-off not tried)");
        }

        // ---- Sky Hunt
        hunt();

        // ---- time travel
        say("== time travel");
        a.bTime.performClick();
        check("the time slider shows", a.timeBox.getVisibility() == View.VISIBLE, "");
        final long t0 = System.currentTimeMillis();
        a.slider.setProgress(720 + 180);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && Math.abs(a.sky.utcMs - (t0 + 3 * 3600_000L)) < 60_000;
            }
        }, 15_000);
        check("the sky three hours on", a.offsetMs == 3 * 3600_000L && a.sky != null && Math.abs(a.sky.utcMs - (t0 + 3 * 3600_000L)) < 60_000,
                a.timeLabel.getText().toString());
        check("its words", a.timeLabel.getText().toString().contains("in 3 h"), a.timeLabel.getText().toString());
        double moved = starsMoved(held, 3);
        check("the stars where they'll be (the drawing turned with the sky)", moved < 0.1, String.format(Locale.US, "%.3f° off", moved));
        screen("5_time_travel");
        a.slider.setProgress(720);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && Math.abs(a.sky.utcMs - System.currentTimeMillis()) < 60_000;
            }
        }, 15_000);
        a.bTime.performClick();

        // ---- X-ray and red
        say("== X-ray and red");
        boolean x0 = a.xray;
        a.bXray.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hasKind(SkyWindow.Kind.XRAY) == a.xray;
            }
        }, 15_000);
        check("X-ray marks the unseen", a.xray != x0 && hasKind(SkyWindow.Kind.XRAY) == a.xray, a.xray ? "on" : "off");
        if (!a.xray) a.bXray.performClick();
        a.bRed.performClick();
        check("red: the whole window red", a.red && a.root.getLayerType() == View.LAYER_TYPE_HARDWARE, "");
        screen("6_red");
        a.bRed.performClick();
        check("and back", !a.red && a.root.getLayerType() == View.LAYER_TYPE_NONE, "");
        a.bXray.performClick();

        // ---- Snap (3.6): the window saved as a photo, names and all, then shared
        say("== Snap");
        FakeMediaStore.install(new File(out, "media"));
        a.bSnap.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.snapUri != null;
            }
        }, 20_000);
        File snapFile = a.snapUri != null ? FakeMediaStore.file(a.snapUri) : null;
        Bitmap snapPic = snapFile != null ? BitmapFactory.decodeFile(snapFile.getPath()) : null;
        check("Snap saves the window in the gallery, the whole screen", snapPic != null && snapPic.getWidth() == a.window.getWidth()
                && snapPic.getHeight() == a.window.getHeight(), snapPic == null ? "nothing saved" : snapPic.getWidth() + "x" + snapPic.getHeight());
        check("named for the Sky tab", String.valueOf(FakeMediaStore.name(a.snapUri)).startsWith("NightSky_sky_"), String.valueOf(FakeMediaStore.name(a.snapUri)));
        if (snapPic != null) {
            // the words along its foot: light pixels in the dark band at the bottom left
            int lit = 0;
            for (int y = snapPic.getHeight() - 80; y < snapPic.getHeight() - 10; y++) {
                for (int x = 30; x < 400; x++) if ((snapPic.getPixel(x, y) & 0xFF) > 180) lit++;
            }
            check("with its words along the foot", lit > 200, lit + " light pixels");
            Moon.save(snapPic, "12_snap");
        }
        check("the chip says Share for a few seconds", "Share".equals(a.bSnap.getText().toString()), a.bSnap.getText().toString());
        a.bSnap.performClick();
        Intent shared = Shadows.shadowOf(a).getNextStartedActivity();
        Intent sent = shared != null ? (Intent) shared.getParcelableExtra(Intent.EXTRA_INTENT) : null;
        check("Share sends the photo", shared != null && Intent.ACTION_CHOOSER.equals(shared.getAction()) && sent != null
                && a.snapUri.equals(sent.getParcelableExtra(Intent.EXTRA_STREAM)), shared == null ? "nothing" : String.valueOf(shared.getAction()));

        // ---- a space station alert tapped (3.6): the window waits for the station (no orbits offline, so its pass isn't known)
        say("== a space station alert tapped");
        long passAt = System.currentTimeMillis() + 4 * 60_000L;
        a.onNewIntent(new Intent(app, SkyWindowActivity.class).putExtra(SkyWindowActivity.EXTRA_STATION, 25544)
                .putExtra(SkyWindowActivity.EXTRA_STATION_AT, passAt).putExtra(SkyWindowActivity.EXTRA_FROM, "alert"));
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        check("it waits for the space station, its panels closed", a.waitNorad == 25544 && a.waitAtMs == passAt
                && a.inViewBox.getVisibility() != View.VISIBLE, "waiting for " + a.waitNorad);
        a.waitNorad = 0;

        // ---- the camera off and on
        say("== the camera off and on");
        int opens = FakeSkyCamera.opens;
        a.bCam.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("camera off: closed, the drawing on its own", a.camera == null && !a.camOn && a.picture == null, "");
        screen("7_camera_off");
        a.bCam.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        // (on the phone the TextureView's surface outlives its being hidden; here it never was, so it's handed over)
        TextureView.SurfaceTextureListener stl0 = tv.getSurfaceTextureListener();
        if (a.camera == null && stl0 != null) stl0.onSurfaceTextureAvailable(null, 1080, 1440);
        check("camera on: opened again", a.camera != null && FakeSkyCamera.opens == opens + 1, "");
        check("the lock kept meanwhile", a.fix != null, "");

        // ---- through the Earth
        say("== through the Earth");
        double[] down = hold(az0 + 180, -55, 0);
        sensors(down, 6, COMPASS + 3);
        screen("8_through_the_earth");
        String sub = a.sub.getText().toString();
        check("looking down: the sky on the other side of the Earth", sub.contains("Through the Earth"), sub);
        double under = labelError(down);
        check("and its stars where they are, under your feet", under < 0.1, String.format(Locale.US, "%.3f° off", under));

        // ---- a pause: the lock starts again
        say("== a pause");
        ctrl.pause();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("paused: the camera closed", a.camera == null, "");
        ctrl.resume();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("back: the lock to be found again (the gyro's north may have moved)", a.fix == null && !a.yawFrozen, "");
        stl = tv.getSurfaceTextureListener();
        if (a.camera == null && stl != null) stl.onSurfaceTextureAvailable(null, 1080, 1440);
        check("and the camera open again", a.camera != null, "");

        // ---- day: the camera's own preview, no RAW picture, the compass
        say("== by day");
        sensors(dev, 4);
        for (int k = 0; k < 14; k++) dayFrame(a.camera);
        check("by day the RAW picture gives way to the camera's preview", a.picture == null && a.lastFrame != null && a.lastFrame.night < SkyCamera.PICTURE_OFF,
                a.lastFrame == null ? "no frame" : String.format(Locale.US, "%s, night %.2f", a.lastFrame.exposureWords(), a.lastFrame.night));
        String pillDay = a.pill.getText().toString();
        check("and the top says the labels are by the compass", pillDay.startsWith("By the compass"), pillDay);
        ctrl.pause().stop().destroy();

        // ---- opened from the Jupiter screen: found, then back to it
        say("== opened from the Jupiter screen");
        Intent in = new Intent(app, SkyWindowActivity.class).putExtra(SkyWindowActivity.EXTRA_FIND, "Jupiter").putExtra(SkyWindowActivity.EXTRA_FROM, "jupiter");
        ctrl = Robolectric.buildActivity(SkyWindowActivity.class, in).setup();
        a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.target != null && !Double.isNaN(a.teleW);
            }
        }, 30_000);
        check("it's finding Jupiter from the start", a.target != null && "Jupiter".equals(a.target.name), a.target == null ? "none" : a.target.name);
        if (a.target != null && a.target.altDeg > 10) {
            double[] devJ = hold(a.target.azDeg, a.target.altDeg, 0);
            sensors(devJ, 6, 1.5);
            screen(null);
            check("in the 5x's frame (the compass nearly right)", a.bShoot.getVisibility() == View.VISIBLE, a.caption.getText().toString());
            a.bShoot.performClick();
            check("Shoot goes back to the Jupiter screen (no second one)", a.isFinishing() && Shadows.shadowOf(a).getNextStartedActivity() == null, "");
        } else {
            say("  (Jupiter not up here now: the way back not tried)");
        }
        ctrl.pause().stop().destroy();

        tonightCard();

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab (3.5)

    /**
     * The Sky tab, the phone held at {@code dev} and locked: the tabs along the bottom; every star the camera caught
     * circled; GPS fixes (the phone's clock 1.5 s slow) putting the place and the clock right; In view now, with where
     * the window points and its rows opening cards with their facts; a constellation's card; the planets' and the Moon's
     * facts; the tabs opening each other's screens; a tab bringing the window back to find something.
     */
    void skyTab(double[] dev) throws Exception {
        say("== the Sky tab");
        check("the tabs along the bottom, Sky lit", a.tabs != null && Tabs.cell(a.tabs, Tabs.SKY) != null && a.dock.indexOfChild(a.tabs) == 1, "");
        screen("1b_sky_tab");
        check("the stars the camera caught are circled", a.ringsOn() && a.window.rings >= 5 && a.window.rings <= a.seenCount,
                a.window.rings + " circled on the screen, " + a.seenCount + " caught in the lock's frame");
        a.updatePill();
        check("and the top says so", a.pill.getText().toString().startsWith("★ Star lock: " + a.fix.stars + " stars (" + a.window.rings + " circled here)"),
                a.pill.getText().toString().split("\n")[0]);

        // the GPS: three fixes a second apart, stamped when they were taken, their GPS time 1.5 s ahead of the phone's clock
        say("== the GPS, and the phone's clock 1.5 s slow");
        check("the GPS listened to while the window shows", a.gpsOn, "");
        for (int k = 0; k < 3; k++) {
            Location l = new Location(LocationManager.GPS_PROVIDER);
            l.setLatitude(place.latDeg + 0.00002);
            l.setLongitude(place.lonDeg);
            l.setAltitude(130);
            l.setAccuracy(4);
            l.setTime(System.currentTimeMillis() + 1500);
            l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            l.setElapsedRealtimeUncertaintyNanos(2e6);
            slm.simulateLocation(l);
            // handed over at once (the realtime stamp is the fix's own), then a second on to the next
            ShadowLooper.idleMainLooper();
            ShadowLooper.idleMainLooper(1100, TimeUnit.MILLISECONDS);
        }
        // twenty satellites in view, fourteen used (Android's own builder: Robolectric's doesn't know Android 17's)
        GnssStatus.Builder gb = new GnssStatus.Builder();
        for (int k = 0; k < 20; k++) {
            gb.addSatellite(GnssStatus.CONSTELLATION_GPS, k + 1, 35f, 20 + 3 * k, 18 * k, true, true, k < 14, false, 0f, false, 0f);
        }
        slm.simulateGnssStatus(gb.build());
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        a.updatePill();
        String pillGps = a.pill.getText().toString();
        say("  pill: " + pillGps.replace("\n", " / "));
        check("the place from the GPS (within 4 m)", "GPS".equals(a.place.source) && a.place.accuracyM == 4 && a.gpsFresh(),
                a.place.source + ", " + a.place.accuracyM + " m");
        check("the phone's clock checked: 1.5 s slow", a.gpsClock.known() && Math.abs(a.gpsClock.offsetMs() - 1500) <= 30,
                a.gpsClock.readings() + " readings, " + a.gpsClock.offsetMs() + " ms");
        long ahead = a.now() - System.currentTimeMillis();
        check("the window keeps GPS time", Math.abs(ahead - 1500) <= 30, ahead + " ms ahead of the phone's clock");
        check("the top's second line: the GPS, its satellites, the clock", pillGps.contains("\n📍 GPS ±4 m · 14 satellites · clock 1.5 s slow, fixed"),
                pillGps.replace("\n", " / "));
        check("the satellites from the GPS's height", Math.abs(SkyWindowActivity.heightKm(a.place) - 0.13) < 1e-9, "");
        sensors(dev, 3);

        // In view now
        say("== In view now");
        a.bInView.performClick();
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("In view opens", a.inViewBox.getVisibility() == View.VISIBLE && a.inView != null && a.inViewList.getChildCount() > 20,
                a.inViewList.getChildCount() + " rows");
        if (a.inView == null) return;
        // the top wraps to three or four lines here (the lock, the GPS, the clock): the panel must start under it
        int ivTop = ((FrameLayout.LayoutParams) a.inViewBox.getLayoutParams()).topMargin;
        check("In view starts under the top, however many lines it has", a.topBar.getHeight() > 0 && ivTop >= a.topBar.getHeight(),
                "the top " + a.topBar.getHeight() + " px high, the panel " + ivTop + " px down");
        String you = rowStarting("You: "), middle = rowStarting("The middle: "), names = rowStarting("The names: "), clock = rowStarting("The phone's clock");
        say("  " + you.replace("\n", " / "));
        say("  " + middle);
        say("  " + names);
        say("  " + a.inView.summary());
        check("where you are, by GPS, to the metre", you.contains("39.00002° N") && you.contains("130 m up") && you.contains("By GPS, within 4 m, from 14 satellites (20 in view)"),
                you.replace("\n", " / "));
        check("the clock in words", clock.equals("The phone's clock is 1.5 s slow: the window keeps GPS time."), clock);
        // the middle as the window draws it: its height and bearing to a tenth of a degree, its RA and Dec
        double[] ax = a.lastView.axis();
        double alt = Math.toDegrees(Math.asin(ax[2])), az = (Math.toDegrees(Math.atan2(ax[0], ax[1])) + 360) % 360;
        check("where the middle points, to a tenth of a degree", middle.startsWith(String.format(Locale.US, "The middle: %.1f° up, bearing %.1f°", alt, az))
                && middle.contains("RA ") && middle.contains("Dec "), middle);
        check("how sure the names are: locked onto the camera's stars", names.startsWith("The names: locked onto " + a.fix.stars + " stars") && names.contains("within about"),
                names);
        check("the constellations on the screen, and the one the middle is in", !a.inView.constellations.isEmpty() && !a.inView.middle.isEmpty(),
                a.inView.constellations + ", the middle in " + a.inView.middle);
        check("the stars on the screen, brightest first, the camera's marked", a.inView.stars.length > 10 && cat.vmag[a.inView.stars[0]] <= cat.vmag[a.inView.stars[5]]
                && rowStarting("Stars, brightest first (◎").length() > 0, a.inView.stars.length + " stars");
        screen("1c_in_view");

        // a star's row: its card, with its facts next to the Sun's
        int si = a.inView.stars[0];
        String sl = cat.label(si);
        TextView srow = sl.isEmpty() ? rowTitled("A star in", false) : rowTitled(sl, true);
        check("a star's row", srow != null, sl);
        if (srow != null) {
            srow.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            String facts = a.cardFacts.getText().toString();
            say("  " + a.cardTitle.getText() + ": " + a.cardAbout.getText() + " / " + facts.replace("\n", " / "));
            check("its card, In view closed", a.cardBox.getVisibility() == View.VISIBLE && a.inViewBox.getVisibility() == View.GONE
                    && a.cardTitle.getText().toString().startsWith(sl.isEmpty() ? "A star in" : sl), a.cardTitle.getText().toString());
            check("its facts: next to the Sun", a.cardFacts.getVisibility() == View.VISIBLE && facts.contains("Sun"), facts);
            check("and that the camera sees it, when it does", a.sees(si) == facts.contains("The camera sees it"), a.sees(si) ? "seen" : "not seen");
            screen("1d_star_facts");
            a.closeCard();
        }
        // a constellation's row: its card
        a.showInView();
        String con = a.inView.constellations.get(0);
        TextView crow = rowTitled(BrightStars.constellation(con), true);
        check("a constellation's row", crow != null, con);
        if (crow != null) {
            crow.performClick();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            say("  " + a.cardTitle.getText() + ": " + a.cardLine.getText() + " / " + a.cardAbout.getText() + " / " + a.cardFacts.getText() + " / " + a.cardStory.getText());
            check("its card: what it shows, its brightest stars here", a.cardTitle.getText().toString().equals(BrightStars.constellation(con))
                    && a.cardLine.getText().toString().startsWith("Constellation · ") && a.cardAbout.getText().toString().startsWith("It shows the ")
                    && a.cardFacts.getText().toString().startsWith("Its brightest here: "), a.cardLine.getText().toString());
            a.closeCard();
        }
        // the planets' facts and the Moon's tonight
        SkyWindow.Item jup = SkyWindowActivity.findItem(a.sky, "Jupiter"), moon = SkyWindowActivity.findItem(a.sky, "the Moon");
        String jf = jup == null ? "" : a.factsOf(jup), mf = moon == null ? "" : a.factsOf(moon);
        say("  Jupiter: " + jf);
        say("  the Moon: " + mf);
        check("a planet's facts: its size, its moons, its day and year", jf.startsWith("11 times as wide as the Earth, with more than 90 moons. A day there lasts 9 hours 56 minutes"), jf);
        check("the Moon's: how far tonight", mf.startsWith("Tonight it's ") && mf.contains(" km (") && mf.contains("miles) away"), mf);

        // the tabs: Hunt and Photos open as tabs; Sky (this one) does nothing; brought back to find something
        say("== the tabs");
        int tabFlags = Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
        Shadows.shadowOf(a).clearNextStartedActivities();
        Tabs.cell(a.tabs, Tabs.PHOTOS).performClick();
        Intent ti = Shadows.shadowOf(a).getNextStartedActivity();
        String tc = ti == null || ti.getComponent() == null ? "" : ti.getComponent().getClassName();
        check("Photos: the home screen, as a tab", tc.endsWith("MainActivity") && (ti.getFlags() & tabFlags) == tabFlags, tc);
        Tabs.cell(a.tabs, Tabs.HUNT).performClick();
        ti = Shadows.shadowOf(a).getNextStartedActivity();
        tc = ti == null || ti.getComponent() == null ? "" : ti.getComponent().getClassName();
        check("Hunt: the collection, as a tab", tc.endsWith("SkyHuntActivity") && (ti.getFlags() & tabFlags) == tabFlags, tc);
        Tabs.cell(a.tabs, Tabs.SKY).performClick();
        check("Sky, this tab: nothing", Shadows.shadowOf(a).getNextStartedActivity() == null, "");
        a.onNewIntent(Tabs.intent(app, Tabs.SKY).putExtra(SkyWindowActivity.EXTRA_FIND, "Jupiter").putExtra(SkyWindowActivity.EXTRA_FROM, "hunt"));
        check("brought back to find something: found", a.target != null && "Jupiter".equals(a.target.name), a.target == null ? "nothing" : a.target.name);
        a.setTarget(null);
        a.closeInView();
    }

    /** In view's row whose words start so ("" if none). */
    String rowStarting(String start) {
        for (int k = 0; k < a.inViewList.getChildCount(); k++) {
            View v = a.inViewList.getChildAt(k);
            if (v instanceof TextView && !(v instanceof Button) && ((TextView) v).getText().toString().startsWith(start)) return ((TextView) v).getText().toString();
        }
        return "";
    }

    /** In view's row for a thing whose name starts so, or ({@code whole}) is just that (null if none). */
    TextView rowTitled(String start, boolean whole) {
        for (int k = 0; k < a.inViewList.getChildCount(); k++) {
            View v = a.inViewList.getChildAt(k);
            if (!(v instanceof TextView) || v instanceof Button || !v.hasOnClickListeners()) continue;
            String t = ((TextView) v).getText().toString();
            if (whole ? t.startsWith(start + "\n") || t.startsWith(start + "  ◎") : t.startsWith(start)) return (TextView) v;
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt

    /**
     * Sky Hunt in the window: tonight's missions made, something new (Jupiter, else a bright star) held in the middle and
     * caught, checked by the stars, its snapshot kept, not caught twice; a mission caught when one is up; the collection's
     * screen with the card in it.
     */
    /**
     * The home screen's Tonight card (3.6), at the dark place: first on the screen, its planets (a tap finds one in the Sky
     * tab), the space station's line and its alerts switch, the next big meteor shower and its reminder, and the meteor
     * night planned in one go. Drawn whole to PNG.
     */
    void tonightCard() throws Exception {
        say("== the Tonight card");
        // the home screen binds to the capture service as it opens: give it one, as the monkey does
        org.robolectric.android.controller.ServiceController<CaptureService> sctl = Robolectric.buildService(CaptureService.class).create();
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(new android.content.ComponentName(app, CaptureService.class),
                sctl.get().onBind(new Intent()));
        ActivityController<MainActivity> mctrl = Robolectric.buildActivity(MainActivity.class).setup();
        final MainActivity m = mctrl.get();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        java.util.List<TextView> tv = new java.util.ArrayList<TextView>();
        texts(m.findViewById(android.R.id.content), tv);
        int tonight = -1, window = -1, planets = -1, station = -1;
        for (int i = 0; i < tv.size(); i++) {
            String t = tv.get(i).getText().toString();
            if (tonight < 0 && t.startsWith("Tonight ")) tonight = i;
            if (window < 0 && t.equals("Sky Window")) window = i;
            if (t.equals("Planets tonight")) planets = i;
            if (t.equals("Space station")) station = i;
        }
        check("the Tonight card first, above the Sky Window", tonight >= 0 && window > tonight, tonight + " vs " + window);
        check("with tonight's planets and the space station", planets > tonight && station > planets, planets + ", " + station);
        // a planet tapped: the Sky tab finds it
        TextView planet = planets >= 0 && planets + 1 < tv.size() ? tv.get(planets + 1) : null;
        String pName = planet != null ? planet.getText().toString() : "";
        pName = pName.contains(":") ? pName.substring(0, pName.indexOf(':')) : "";
        if (planet != null) planet.performClick();
        Intent find = Shadows.shadowOf(m).getNextStartedActivity();
        check("a planet tapped: the Sky tab finds it", find != null && find.getComponent() != null && find.getComponent().getClassName().endsWith("SkyWindowActivity")
                && pName.equals(find.getStringExtra(SkyWindowActivity.EXTRA_FIND)), pName);
        // the station's line, worked out off the main thread (no orbits offline: it says they download)
        final TextView sLine = station >= 0 && station + 1 < tv.size() ? tv.get(station + 1) : null;
        waitFor(new Until() {
            @Override
            public boolean done() {
                return sLine == null || !sLine.getText().toString().startsWith("Working out");
            }
        }, 20_000);
        String sl = sLine != null ? sLine.getText().toString() : "";
        check("the station's line says what it knows", sl.startsWith("The space station") || sl.startsWith("China's space station"), sl);
        Prefs prefs = new Prefs(app);
        // notifications not allowed yet: the switch says the alerts can't show, and a tap asks for them
        Button blocked = button(m, "Alerts on, but notifications are off");
        check("alerts on, but notifications not allowed: the switch says so", blocked != null && prefs.stationAlerts(), "");
        if (blocked != null) {
            blocked.performClick();
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
            org.robolectric.shadows.ShadowActivity.PermissionsRequest asked = Shadows.shadowOf(m).getLastRequestedPermission();
            check("a tap asks for them", asked != null && java.util.Arrays.asList(asked.requestedPermissions).contains(Manifest.permission.POST_NOTIFICATIONS),
                    asked == null ? "nothing asked" : java.util.Arrays.toString(asked.requestedPermissions));
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
            m.onRequestPermissionsResult(asked != null ? asked.requestCode : 13, new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED});
            ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        }
        Button alerts = button(m, "\u2713 Alerts on");
        check("allowed: the alerts switch, on to start with", alerts != null && prefs.stationAlerts(), "");
        if (alerts != null) {
            alerts.performClick();
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
            check("off with a tap", !prefs.stationAlerts() && button(m, "Alerts off") != null, "");
            Button off = button(m, "Alerts off");
            if (off != null) off.performClick();
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
            check("and on again", prefs.stationAlerts() && button(m, "\u2713 Alerts on") != null, "");
        }
        // the next big shower, when one is within three weeks: a reminder, or tonight's plan
        Button remind = button(m, "Remind me on ");
        Button tonightPlan = button(m, "Plan the meteor night");
        if (remind != null) {
            remind.performClick();
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
            check("Remind me: set for its night, the button says so", prefs.showerReminder().contains("@") && button(m, "\u2713 Reminder set") != null,
                    prefs.showerReminder());
        } else if (tonightPlan == null) {
            say("  (no big meteor shower in the next three weeks: its reminder not tried)");
        }
        // the meteor night planned in one go (as the shower night's button and its reminder's tap do)
        java.lang.reflect.Method plan = MainActivity.class.getDeclaredMethod("planMeteorNight");
        plan.setAccessible(true);
        plan.invoke(m);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        com.brandon.nightsky.processing.NightPlan np = Plans.load(app);
        int meteorItems = 0;
        if (np != null) for (com.brandon.nightsky.processing.NightPlan.Item it : np.items) if ("meteors".equals(it.preset) && it.endMs > it.clockMs) meteorItems++;
        check("the meteor night: the Meteors preset's sessions until dawn, on the plan page", np != null && meteorItems >= 1 && !np.armed
                && Integer.valueOf(1).equals(field(m, "page")), (np == null ? "no plan" : meteorItems + " sessions") + ", page " + field(m, "page"));
        if (np != null && !np.items.isEmpty()) {
            com.brandon.nightsky.processing.NightPlan.Item first = np.items.get(0);
            com.brandon.nightsky.processing.Preset ps = Presets.find(prefs, first.preset);
            SessionController.Settings st = PlanRunner.settingsFor(np, first, System.currentTimeMillis(), prefs);
            check("and each session keeps its meteors, whatever the settings, named for its preset", ps != null && st.keepMeteors
                    && first.preset.equals(st.presetId) && !st.presetName.isEmpty(), st.presetName);
        }
        Shots.out = out;
        Shots.drawWhole(m, Shots.findScroll(m.findViewById(android.R.id.content)).getChildAt(0), "13_plan_meteor_night");
        // back home, drawn whole
        java.lang.reflect.Method open = MainActivity.class.getDeclaredMethod("openPage", int.class);
        open.setAccessible(true);
        open.invoke(m, 0);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        Shots.drawWhole(m, Shots.findScroll(m.findViewById(android.R.id.content)).getChildAt(0), "14_home_tonight");
        mctrl.pause().stop().destroy();
        sctl.destroy();
    }

    static Object field(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static void texts(View v, java.util.List<TextView> out) {
        if (v instanceof TextView && !(v instanceof Button)) out.add((TextView) v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), out);
        }
    }

    /** The first button whose words start with {@code start}, or null. */
    static Button button(android.app.Activity act, String start) {
        java.util.List<Button> bs = new java.util.ArrayList<Button>();
        buttons(act.findViewById(android.R.id.content), bs);
        for (Button b : bs) if (b.getText().toString().startsWith(start)) return b;
        return null;
    }

    static void buttons(View v, java.util.List<Button> out) {
        if (v instanceof Button) out.add((Button) v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) buttons(g.getChildAt(i), out);
        }
    }

    void hunt() throws Exception {
        say("== Sky Hunt");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.deck != null && a.hunt != null && !a.hunt.missions.isEmpty();
            }
        }, 30_000);
        check("every card dealt", a.deck != null && a.deck.cards.size() > 200, a.deck == null ? "none" : a.deck.cards.size() + " cards");
        if (a.deck == null || a.hunt == null) return;
        StringBuilder mw = new StringBuilder();
        for (SkyHunt.Mission m : a.hunt.missions) mw.append(m.words).append(m.done ? " (done)" : "").append("; ");
        // 3.12 Sky Quests: today's quests (two or three) and this week's three ride in the missions
        int daily = com.brandon.nightsky.processing.Quests.today(a.hunt).size();
        check("today's quests and this week's", daily >= 2 && daily <= 3 && a.hunt.missions.size() == daily + 3, a.hunt.night + ": " + mw);
        say("  caught on the way (the phone held still): " + a.hunt.caught.keySet() + ", " + a.hunt.points + " points");
        // something new to catch: Jupiter if it's up, else the brightest star well up
        SkyWindow.Item it = SkyWindowActivity.findItem(a.sky, "Jupiter");
        if (it == null || it.altDeg < 15 || a.hunt.has("planet:Jupiter")) {
            it = null;
            for (SkyHunt.Card c : a.deck.of(SkyHunt.Set.STARS)) {
                SkyWindow.Item st = a.sky.find(c.find);
                if (st != null && st.altDeg > 20 && !a.hunt.has(c.id)) {
                    it = st;
                    break;
                }
            }
        }
        check("something new up to catch", it != null, it == null ? "" : it.name);
        if (it == null) return;
        String id = SkyHunt.idOf(it);
        SkyHunt.Card card = a.deck.get(id);
        int pts0 = a.hunt.points;
        double[] devH = hold(it.azDeg, it.altDeg, 0);
        double prog = 0;
        for (int k = 0; k < 10 && !a.hunt.has(id); k++) {
            sensors(devH, 8, COMPASS + 3);
            screen(k == 0 ? "9_hunt_holding" : null);
            if (a.aiming != null && a.aiming.card.id.equals(id)) prog = Math.max(prog, a.aimProgress);
            if (k == 0) say("  holding: " + a.caption.getText() + " / " + a.sub.getText());
        }
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("held in the middle: the ring filling", prog > 0.4, String.format(Locale.US, "%.0f%% at most before the catch", prog * 100));
        SkyHunt.Outcome o = a.lastCatch;
        check("caught: " + it.name + " in the collection", a.hunt.has(id) && o != null && o.card.id.equals(id), o == null ? "no catch" : o.lines().toString());
        if (o == null || !a.hunt.has(id)) return;
        SkyHunt.Caught k = a.hunt.caught.get(id);
        check("checked by the stars (the lock on): double points", o.locked && o.fresh && k.locked && k.points == 2 * card.points
                && a.hunt.points - pts0 == o.points, String.format(Locale.US, "+%d (%s is worth %d)", o.points, card.name, card.points));
        String bt = a.bannerTitle.getText().toString();
        check("the banner says so", a.banner.getVisibility() == View.VISIBLE && bt.startsWith("New card: ") && bt.contains("+" + o.points),
                bt + " / " + a.bannerLines.getText().toString().replace('\n', '/'));
        File f = Hunt.snapFile(app, k.snap);
        Bitmap snap = f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
        check("its snapshot kept (the window round the middle, " + Hunt.SNAP + " px)", snap != null && snap.getWidth() == Hunt.SNAP
                && snap.getHeight() == Hunt.SNAP, k.snap + (f.exists() ? String.format(Locale.US, ", %d bytes", f.length()) : ", missing"));
        if (snap != null) Moon.save(snap, "9b_hunt_snapshot");
        check("kept: the collection read back has it", Hunt.load(app).has(id), "");
        check("the top's Hunt chip shows the points", ("Hunt · " + a.hunt.points).equals(a.bHunt.getText().toString()), a.bHunt.getText().toString());
        screen("9c_hunt_caught");
        int times = k.times;
        sensors(devH, 30, COMPASS + 3);
        screen(null);
        sensors(devH, 30, COMPASS + 3);
        screen(null);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        check("caught already: not caught again", a.hunt.caught.get(id).times == times && (a.aiming == null || !a.aiming.card.id.equals(id)),
                a.aiming == null ? "nothing new there now" : "now on " + a.aiming.card.id);

        // one of tonight's missions, if one is up now
        SkyHunt.Mission mm = null;
        double[] mEnu = null;
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(System.currentTimeMillis()), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        for (SkyHunt.Mission m : a.hunt.missions) {
            SkyHunt.Card c = a.deck.get(m.id);
            if (m.done || c == null || !a.hunt.missionOpen(m.id, System.currentTimeMillis())) continue; // 3.12 Sky Quests: open now
            double[] e = null;
            if (c.dir != null) {
                e = new double[3];
                Rot.apply(toEnu, c.dir[0], c.dir[1], c.dir[2], e);
            } else {
                SkyWindow.Item mi = SkyWindowActivity.findItem(a.sky, c.find);
                if (mi != null) e = mi.enu;
            }
            if (e != null && Math.toDegrees(Math.asin(e[2])) > 15) {
                mm = m;
                mEnu = e;
                break;
            }
        }
        if (mm == null) {
            say("  (none of tonight's missions still to do is up now: a mission's catch not tried)");
        } else {
            double alt = Math.toDegrees(Math.asin(mEnu[2])), az = (Math.toDegrees(Math.atan2(mEnu[0], mEnu[1])) + 360) % 360;
            double[] devM = hold(az, alt, 0);
            for (int n = 0; n < 10 && !mm.done; n++) {
                sensors(devM, 8, COMPASS + 3);
                screen(null);
            }
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            SkyHunt.Outcome mo = a.lastCatch;
            check("a mission caught: done, with its points", mm.done && mo != null && mo.missions.contains(mm), mm.words + (mo == null ? "" : ": " + mo.lines()));
            screen("9d_hunt_mission");
        }

        // the collection's screen
        a.bHunt.performClick();
        Intent hi = Shadows.shadowOf(a).getNextStartedActivity();
        String hc = hi == null || hi.getComponent() == null ? "" : hi.getComponent().getClassName();
        check("the Hunt chip opens the collection", hc.endsWith("SkyHuntActivity"), hc);
        if (hi == null) return;
        int tabFlags = Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
        check("as its tab: the one open further down brought back, not another made", (hi.getFlags() & tabFlags) == tabFlags,
                Integer.toHexString(hi.getFlags()));
        long t0 = System.currentTimeMillis();
        ActivityController<SkyHuntActivity> hctrl = Robolectric.buildActivity(SkyHuntActivity.class, hi).setup();
        final SkyHuntActivity hs = hctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hs.filled;
            }
        }, 60_000);
        say(String.format(Locale.US, "  the collection filled in %.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        TextView cw = hs.cellWords.get(id);
        check("the collection: the card caught, with its day", cw != null && cw.getText().toString().startsWith("Caught"), cw == null ? "no card" : cw.getText().toString());
        check("today's quests listed", hs.missionRows.size() == daily, hs.missionRows.size() + " rows"); // 3.12 Sky Quests
        java.util.Set<String> wanted = new java.util.HashSet<String>();
        for (SkyHunt.Card c : hs.deck.cards) wanted.add(a.hunt.caught.containsKey(c.id) ? c.id : SkyHuntActivity.silhouetteKey(c));
        check("the faces drawn on the worker: each card caught, each set's silhouette, each Moon phase's own", hs.faces.containsKey(id)
                && hs.faces.keySet().equals(wanted), hs.faces.size() + " faces, " + wanted.size() + " wanted");
        // the Moon's phases still out there, each drawn as it looks: how much is lit, and on which side
        StringBuilder ph = new StringBuilder();
        boolean phOk = true;
        int phN = 0;
        for (SkyHunt.Card c : hs.deck.cards) {
            if (c.set != SkyHunt.Set.PHASES || a.hunt.caught.containsKey(c.id)) continue;
            Bitmap pf = hs.faces.get(SkyHuntActivity.silhouetteKey(c));
            if (pf == null) {
                phOk = false;
                ph.append(c.id).append(" not drawn; ");
                continue;
            }
            double[] m = litShareAndSide(pf);
            double share = HuntArt.litShare(c.id);
            boolean right = HuntArt.waxing(c.id) != hs.south;
            phOk &= Math.abs(m[0] - share) < 0.07 && (share >= 1 ? Math.abs(m[1]) < 0.05 : right ? m[1] > 0.1 : m[1] < -0.1);
            phN++;
            ph.append(String.format(Locale.US, "%s %.2f lit, %+.2f; ", c.id.substring(6), m[0], m[1]));
        }
        check("each Moon phase still out there drawn as it looks (how much lit, which side)", phOk && phN > 0, ph.toString());
        check("the rank and the points", hs.pointsText != null && hs.pointsText.getText().toString().startsWith(a.hunt.points + " points"),
                hs.pointsText == null ? "" : hs.rankText.getText() + " · " + hs.pointsText.getText());
        int hinted = 0;
        for (TextView t : hs.cellWords.values()) if (t.getText().length() > 0) hinted++;
        check("the cards still out there say when they're up", hinted > hs.cellWords.size() / 2, hinted + " of " + hs.cellWords.size());
        screenOf(hs, "10_collection");
        // its tabs: Hunt lit; Sky goes back to the window, a mission's Find too, telling it what to find
        check("the collection has the tabs along the bottom", hs.tabs != null && Tabs.cell(hs.tabs, Tabs.HUNT) != null, "");
        if (hs.tabs != null) {
            Tabs.cell(hs.tabs, Tabs.SKY).performClick();
            Intent si = Shadows.shadowOf(hs).getNextStartedActivity();
            String sc = si == null || si.getComponent() == null ? "" : si.getComponent().getClassName();
            check("its Sky tab goes to the window, as a tab", sc.endsWith("SkyWindowActivity") && (si.getFlags() & tabFlags) == tabFlags, sc);
            Tabs.cell(hs.tabs, Tabs.HUNT).performClick();
            check("its own tab does nothing", Shadows.shadowOf(hs).getNextStartedActivity() == null, "");
        }
        for (SkyHunt.Card fc : hs.deck.cards) {
            if (SkyHuntActivity.findName(fc).isEmpty()) continue;
            hs.find(fc);
            Intent fi = Shadows.shadowOf(hs).getNextStartedActivity();
            check("Find from the collection: the window's tab, told what to find", fi != null && (fi.getFlags() & tabFlags) == tabFlags
                    && SkyHuntActivity.findName(fc).equals(fi.getStringExtra(SkyWindowActivity.EXTRA_FIND)), fi == null ? "none" : fi.getStringExtra(SkyWindowActivity.EXTRA_FIND));
            break;
        }
        LinearLayout cell = hs.cells.get(id);
        if (cell != null) {
            View row = (View) cell.getParent();
            hs.scroll.scrollTo(0, Math.max(0, row.getTop() - hs.dp(90)));
            screenOf(hs, "10b_collection_cards");
            cell.performClick();
            check("its card opens: the snapshot, the story", hs.detail != null, "");
            screenOf(hs, "11_hunt_card");
            hs.closeDetail();
        }
        hctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the phone in a hand

    /** A phase card's Moon (the disk HuntArt draws there): the share of it lit, and the lit part's middle across, in radii. */
    static double[] litShareAndSide(Bitmap f) {
        int px = f.getWidth();
        double cx = px / 2.0, cy = px * 0.44, r = px * 0.28;
        int all = 0, lit = 0;
        double sx = 0;
        for (int y = (int) (cy - r); y <= (int) (cy + r) + 1; y++) {
            for (int x = (int) (cx - r); x <= (int) (cx + r) + 1; x++) {
                double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
                if (dx * dx + dy * dy > (r - 0.5) * (r - 0.5)) continue;
                all++;
                if (((f.getPixel(x, y) >> 8) & 0xFF) >= 60) {
                    lit++;
                    sx += dx;
                }
            }
        }
        return new double[] {all == 0 ? 0 : (double) lit / all, lit == 0 ? 0 : sx / lit / r};
    }

    static double[] enu(double azDeg, double altDeg) {
        double az = Math.toRadians(azDeg), h = Math.toRadians(altDeg);
        return new double[]{Math.cos(h) * Math.sin(az), Math.cos(h) * Math.cos(az), Math.sin(h)};
    }

    /** The phone's axes into east-north-up, its back toward (az, alt), turned {@code rollDeg} clockwise. */
    static double[] hold(double azDeg, double altDeg, double rollDeg) {
        double[] b = enu(azDeg, altDeg);
        double[] z = {-b[0], -b[1], -b[2]};
        double[] up = {0, 0, 1};
        double d = b[2];
        double[] y = {up[0] - d * b[0], up[1] - d * b[1], up[2] - d * b[2]};
        double ny = Math.sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2]);
        if (ny < 1e-6) y = new double[]{0, 1, 0};
        else for (int i = 0; i < 3; i++) y[i] /= ny;
        double r = Math.toRadians(rollDeg);
        double[] x0 = cross(y, z);
        double[] y1 = {Math.cos(r) * y[0] + Math.sin(r) * x0[0], Math.cos(r) * y[1] + Math.sin(r) * x0[1], Math.cos(r) * y[2] + Math.sin(r) * x0[2]};
        double[] x = cross(y1, z);
        return new double[]{x[0], y1[0], z[0], x[1], y1[1], z[1], x[2], y1[2], z[2]};
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    void sensors(double[] trueDev, int n) throws Exception {
        sensors(trueDev, n, COMPASS);
    }

    /**
     * {@code n} readings, 25 ms apart, of a phone held at {@code trueDev}: the gyro's (its own north {@link #GYRO_NORTH}
     * degrees off, as a gyro's is) and the compass's (magnetic, {@code compassDeg} anticlockwise of the truth).
     */
    void sensors(double[] trueDev, int n, double compassDeg) throws Exception {
        held = trueDev;
        double decl = Locator.declination(a.place);
        double[] g = Rot.mul(SkyWindowActivity.rz(GYRO_NORTH), trueDev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(compassDeg), trueDev));
        for (int k = 0; k < n; k++) {
            long t = SystemClock.elapsedRealtimeNanos();
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(rv).setValues(quat(m)).setTimestamp(t).build());
            ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(game).setValues(quat(g)).setTimestamp(t).build());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /** Android's rotation vector (x, y, z, w) for a rotation matrix (row-major: device axes into the world's). */
    static float[] quat(double[] R) {
        double tr = R[0] + R[4] + R[8], w, x, y, z;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1) * 2;
            w = s / 4;
            x = (R[7] - R[5]) / s;
            y = (R[2] - R[6]) / s;
            z = (R[3] - R[1]) / s;
        } else if (R[0] > R[4] && R[0] > R[8]) {
            double s = Math.sqrt(1 + R[0] - R[4] - R[8]) * 2;
            w = (R[7] - R[5]) / s;
            x = s / 4;
            y = (R[1] + R[3]) / s;
            z = (R[2] + R[6]) / s;
        } else if (R[4] > R[8]) {
            double s = Math.sqrt(1 + R[4] - R[0] - R[8]) * 2;
            w = (R[2] - R[6]) / s;
            x = (R[1] + R[3]) / s;
            y = s / 4;
            z = (R[5] + R[7]) / s;
        } else {
            double s = Math.sqrt(1 + R[8] - R[0] - R[4]) * 2;
            w = (R[3] - R[1]) / s;
            x = (R[2] + R[6]) / s;
            y = (R[5] + R[7]) / s;
            z = s / 4;
        }
        if (w < 0) {
            w = -w;
            x = -x;
            y = -y;
            z = -z;
        }
        return new float[]{(float) x, (float) y, (float) z, (float) w};
    }

    // ------------------------------------------------------------------------------------------------
    // the camera's frames

    /** One RAW frame of the sky as the camera truly points, an eighth of a second at the camera's own settings, fed in. */
    void frame(final SkyCamera cam, double[] trueDev) throws Exception {
        final int W = cam.raw.getWidth(), H = cam.raw.getHeight();
        long eNs = cam.reqNs;
        int iso = cam.reqIso;
        final long t0 = SystemClock.elapsedRealtimeNanos();
        // the readings through the exposure, the phone held still
        sensors(trueDev, (int) Math.max(2, eNs / 25_000_000L + 2), COMPASS);
        long utc = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000L;
        short[] raw = new short[W * H];
        dark(raw, W, H, iso, seed++);
        RehearsalSky.Setup su = new RehearsalSky.Setup();
        su.spec = cam.spec;
        su.model = cam.model;
        su.catalog = cat;
        su.latDeg = place.latDeg;
        su.lonDeg = place.lonDeg;
        su.altM = 120;
        su.camToEnu = SkyWindow.cameraToEnu(trueDev, cam.sensorOrientation);
        su.startUtcMs = utc;
        su.seed = seed++;
        su.hours = 0.05;
        RehearsalSky.Frame f = new RehearsalSky.Frame();
        f.utcStartMs = utc;
        f.exposureS = eNs / 1e9;
        f.iso = iso;
        f.focus = Double.NaN;
        java.util.Arrays.fill(f.black, 64);
        f.electronsPerLevel = 6.0 * 100 / iso;
        f.noiseSeed = seed++;
        RehearsalSky.build(su).draw(raw, f);
        feed(cam, raw, W, H, t0, eNs, iso);
    }

    /** A bright daylight frame (a blue sky's level), fed in. */
    void dayFrame(SkyCamera cam) throws Exception {
        if (cam == null) return;
        final int W = cam.raw.getWidth(), H = cam.raw.getHeight();
        long eNs = cam.reqNs;
        int iso = cam.reqIso;
        long t0 = SystemClock.elapsedRealtimeNanos();
        ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS);
        // daylight: a level that fills the range at a millisecond and ISO 50, so it scales with the exposure
        double level = Math.min(959, 0.7 * 959 * (eNs / 1e6) * iso / 50.0);
        short[] raw = new short[W * H];
        java.util.Arrays.fill(raw, (short) (64 + level));
        feed(cam, raw, W, H, t0, eNs, iso);
    }

    void feed(final SkyCamera cam, short[] raw, final int W, final int H, final long t0, long eNs, int iso) throws Exception {
        cam.results.put(t0, new long[]{eNs, iso, 0});
        final ShortBuffer sb = ShortBuffer.wrap(raw);
        final boolean[] done = {false};
        cam.h.post(new Runnable() {
            @Override
            public void run() {
                cam.frame(sb, W, W, H, t0);
                synchronized (done) {
                    done[0] = true;
                    done.notifyAll();
                }
            }
        });
        synchronized (done) {
            long end = System.currentTimeMillis() + 10_000;
            while (!done[0] && System.currentTimeMillis() < end) done.wait(100);
        }
        // the picture and the lock on their own threads, then the main thread hears
        long end = System.currentTimeMillis() + 15_000;
        while ((cam.picBusy || cam.lockBusy) && System.currentTimeMillis() < end) Thread.sleep(10);
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS);
    }

    /** A covered camera's frame: the black level, read noise, a few hot pixels. */
    static void dark(short[] raw, int W, int H, int iso, long seed) {
        SplittableRandom r = new SplittableRandom(seed);
        double sig = 1.6 / (6.0 * 100 / iso);
        for (int i = 0; i < raw.length; i++) {
            double u = Math.max(1e-300, r.nextDouble()), v = r.nextDouble();
            double g = Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v);
            raw[i] = (short) Math.max(0, Math.min(1023, Math.round(64 + sig * g)));
        }
        SplittableRandom hot = new SplittableRandom(99);
        for (int k = 0; k < raw.length / 20000; k++) raw[hot.nextInt(raw.length)] = (short) (64 + 150 + hot.nextInt(700));
    }

    // ------------------------------------------------------------------------------------------------
    // checking

    /** How far the window's drawing is from the truth (degrees): the screen's middle as drawn against as truly seen. */
    double labelError(double[] trueDev) throws Exception {
        screen(null);
        SkyWindow.View v = a.lastView;
        if (v == null) return Double.NaN;
        double[] trueView = SkyWindow.viewToEnu(trueDev);
        return Math.toDegrees(Rot.angle(Rot.mul(Rot.transpose(trueView), v.viewToEnu)));
    }

    /** With the window's time moved on {@code hours}: how far its stars are from where they'll truly be then (degrees). */
    double starsMoved(double[] trueDev, double hours) throws Exception {
        screen(null);
        SkyWindow.View v = a.lastView;
        int i = brightestOnScreen(v);
        if (v == null) return Double.NaN;
        // the star the window draws in the middle-ish: where it truly is in hours' time, through the true view
        double worst = 0;
        long t = System.currentTimeMillis() + a.offsetMs;
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        SkyWindow.View truth = new SkyWindow.View(v.width, v.height, v.f, SkyWindow.viewToEnu(trueDev));
        double[] p = new double[2], q = new double[2];
        for (int k = 0; k < cat.n && k < 400; k++) {
            double[] d = cat.vec(k);
            double[] e = new double[3];
            Rot.apply(toEnu, d[0], d[1], d[2], e);
            if (!truth.project(e, p) || !truth.onScreen(p[0], p[1], 0)) continue;
            // the window projects it through its own view; both have the same pinhole, so compare directions
            double[] tv = truth.inView(e), wv = v.inView(e);
            worst = Math.max(worst, Math.toDegrees(Math.acos(Math.min(1, tv[0] * wv[0] + tv[1] * wv[1] + tv[2] * wv[2]))));
        }
        return worst + (i < 0 ? 0 : 0);
    }

    int brightestOnScreen(SkyWindow.View v) {
        if (v == null) return -1;
        long t = System.currentTimeMillis() + a.offsetMs;
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double[] p = new double[2];
        for (int k = 0; k < cat.n; k++) {
            if (cat.label(k).isEmpty()) continue;
            double[] d = cat.vec(k);
            double[] e = new double[3];
            Rot.apply(toEnu, d[0], d[1], d[2], e);
            if (v.project(e, p) && v.onScreen(p[0], p[1], -60) && Math.hypot(p[0] - v.cx, p[1] - v.cy) > 80) return k;
        }
        return -1;
    }

    double[] enuOf(int k) {
        long t = System.currentTimeMillis() + a.offsetMs;
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), place.latDeg * Astro.DEG, place.lonDeg * Astro.DEG);
        double[] d = cat.vec(k), e = new double[3];
        Rot.apply(toEnu, d[0], d[1], d[2], e);
        return e;
    }

    boolean hasKind(SkyWindow.Kind kind) {
        SkyWindow.Sky s = a.sky;
        if (s == null) return false;
        for (SkyWindow.Item it : s.items) if (it.kind == kind) return true;
        return false;
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    /** Draws the window as it is (and so places its view); saves it if named. */
    void screen(String name) throws Exception {
        screenOf(a, name);
    }

    /** Draws a screen as it is; saves it if named. */
    static void screenOf(android.app.Activity act, String name) throws Exception {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        View v = act.findViewById(android.R.id.content);
        for (int k = 0; k < 2; k++) {
            v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, dm.widthPixels, dm.heightPixels);
            ShadowLooper.idleMainLooper();
        }
        Bitmap b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new Canvas(b));
        if (name != null) Moon.save(b, name);
    }

    // ------------------------------------------------------------------------------------------------
    // the phone's cameras

    /** A back camera with RAW and manual control, as a Pixel describes it. */
    static CameraCharacteristics camera(float focalMm, float fNumber, float sensorW, float sensorH, float minFocus, int w, int h) {
        CameraCharacteristics cc = ShadowCameraCharacteristics.newCameraCharacteristics();
        ShadowCameraCharacteristics s = Shadow.extract(cc);
        s.set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK);
        s.set(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, new int[]{0, 1, 3});
        s.set(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE, CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
        s.set(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, new Range<Integer>(50, 6400));
        s.set(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY, 3200);
        s.set(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, new Range<Long>(10_000L, 1_000_000_000L));
        s.set(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL, 1023);
        s.set(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN, new BlackLevelPattern(new int[]{64, 64, 64, 64}));
        s.set(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB);
        s.set(CameraCharacteristics.SENSOR_ORIENTATION, 90);
        s.set(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, new float[]{focalMm});
        s.set(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, new float[]{fNumber});
        s.set(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE, new SizeF(sensorW, sensorH));
        s.set(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE, new Size(w, h));
        s.set(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, new Rect(0, 0, w, h));
        s.set(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, new Rect(0, 0, w, h));
        s.set(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, minFocus);
        s.set(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE, 0.2f);
        s.set(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION, CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE);
        s.set(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION, new int[]{0, 1});
        s.set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, StreamConfigurationMapBuilder.newBuilder()
                .addOutputSize(ImageFormat.RAW_SENSOR, new Size(w, h)).addOutputSize(new Size(1440, 1080)).build());
        return cc;
    }
}
