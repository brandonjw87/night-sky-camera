package com.brandon.nightsky;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Events;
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
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * The Sky Window's three 3.12 upgrades from 40 N 75 W, the robot's clock at 6:30 PM on Wednesday 20 January 2027:
 * <ol>
 * <li>Time travel: under Time, Day ▶ held for a month, to Saturday 20 February at 6:30 PM; the Moon's card says it's in
 * the Earth's outer shadow (the penumbral eclipse) with Mars 6° away.</li>
 * <li>Coming up from tonight: this winter's events (the Moon by Jupiter, both oppositions, the eclipse, Comet Encke, Mercury,
 * the Moon by the Pleiades), Remind me on the eclipse (an alarm two hours before sunset that day, a notification whose tap opens the
 * window at its moment), Show me on the Moon by Jupiter (the clock at 11:13 PM on 19 February, Find's arrow to the Moon).</li>
 * <li>Line up: the compass 6° off and no star lock; Line up, then a tap on where the Moon truly is: "Lined up on the Moon",
 * every label within 0.3° of the truth, the ring on the Moon; a tap far from anything bright changes nothing.</li>
 * <li>Red after dark (on, as it comes): white at 1 PM, red and at a tenth at 9 PM; White for a minute, red again after it;
 * White tonight kept through leaving the tab, and gone the next night; the switch.</li>
 * </ol>
 * The screens are drawn to PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class TimeTravel {
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The compass this far off (degrees), the gyro's own north this far round. */
    static final double COMPASS_ERR = 6, GYRO_NORTH = 40;
    static final long DAY = 86_400_000L, MIN = 60_000L;
    static int failed, passed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    /** The phone in a hand (its sensors, the screen drawn), as the Meteors robot has it. */
    final Meteors hand = new Meteors();
    /** How the phone truly points (east-north-up from the phone's axes). */
    double[] held;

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
    public void timeTravel() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "timetravel");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Field.app = app;
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS);
        Shadows.shadowOf(app).declareComponentUnbindable(new ComponentName(app, CaptureService.class));
        Prefs prefs = new Prefs(app);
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
            travel();
            comingUp();
            lineUp();
            red();
        } finally {
            SkyWindowActivity.robotAheadMs = 0;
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

    /** The robot's clock at {@code h}:{@code m} Eastern on a day of 2027. */
    static void clock(int mo, int d, int h, int m) {
        SkyWindowActivity.robotAheadMs = at(mo, d, h, m) - System.currentTimeMillis();
    }

    static long at(int mo, int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, mo - 1, d, h, m, 0);
        return c.getTimeInMillis();
    }

    static String when(long t) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE d MMM h:mm a", Locale.US);
        f.setTimeZone(ET);
        return f.format(new java.util.Date(t));
    }

    void open() throws Exception {
        ctrl = Robolectric.buildActivity(SkyWindowActivity.class).setup();
        a = ctrl.get();
        hand.a = a;
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return a.sky != null && a.catalogue != null;
            }
        }, 30_000);
        hold(120, 30, 0);
        hand.screen(null);
        hand.idle(200);
    }

    void close() {
        ctrl.pause().stop().destroy();
    }

    /** The sky placed again for the window's clock. */
    void placed() throws Exception {
        final long want = a.now() + a.offsetMs;
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return a.sky != null && Math.abs(a.sky.utcMs - want) < 2 * MIN;
            }
        }, 20_000);
        hand.idle(100);
    }

    /** {@code n} readings of a phone held at {@code dev}: the gyro's (its own north off) and the compass's ({@code compass}° off). */
    void sensors(double[] dev, double compass, int n) throws Exception {
        held = dev;
        double decl = Locator.declination(a.place);
        double[] g = Rot.mul(SkyWindowActivity.rz(GYRO_NORTH), dev);
        double[] m = Rot.mul(Rot.transpose(SkyWindow.trueNorth(decl)), Rot.mul(SkyWindowActivity.rz(compass), dev));
        for (int k = 0; k < n; k++) {
            long t = SystemClock.elapsedRealtimeNanos();
            hand.ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(hand.rv).setValues(Window.quat(m)).setTimestamp(t).build());
            hand.ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(hand.game).setValues(Window.quat(g)).setTimestamp(t).build());
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS);
        }
    }

    /** Held up to a direction (the compass right). */
    void hold(double az, double alt, double compass) throws Exception {
        sensors(Window.hold(az, alt, 0), compass, 8);
    }

    /** Where a thing is drawn and where it truly is, as the drawn window's labels go (degrees off, the worst on the screen). */
    double labelError() throws Exception {
        hand.screen(null);
        SkyWindow.View v = a.lastView;
        if (v == null) return Double.NaN;
        return Math.toDegrees(Rot.angle(Rot.mul(Rot.transpose(SkyWindow.viewToEnu(held)), v.viewToEnu)));
    }

    /** The true screen (the phone as it truly points), the window's own size and zoom. */
    SkyWindow.View truth() {
        SkyWindow.View v = a.lastView;
        return new SkyWindow.View(v.width, v.height, v.f, SkyWindow.viewToEnu(held));
    }

    double[] enuNow(SkyWindow.Item it) {
        return LineUpUi.enuNow(it, a.now() + a.offsetMs, LAT, LON);
    }

    // ------------------------------------------------------------------------------------------------
    // 1. time travel

    void travel() throws Exception {
        say("== time travel: Wednesday 20 January 2027, 6:30 PM, then a month on");
        NightRed.afterDark(app, false); // white screens for the first three parts; Red after dark is tried last, as it comes
        clock(1, 20, 18, 30);
        open();
        a.bTime.performClick();
        hand.idle(200);
        hand.screen(null);
        check("under Time: ◀ Day, Coming up, Day ▶ in a row of their own, the words whole", a.timeTravel.dayBack.isShown() && a.timeTravel.coming.isShown()
                && a.timeTravel.dayOn.isShown() && whole(a.timeTravel.dayBack) && whole(a.timeTravel.coming) && whole(a.timeTravel.dayOn), "");
        chipsWhole();
        a.timeTravel.dayOn.performClick();
        check("Day ▶: tomorrow, the same time", Meteors.text(a.timeLabel).startsWith("Thu 21 Jan, 6:30 PM · tomorrow") && Math.abs(a.offsetMs - DAY) < MIN,
                Meteors.text(a.timeLabel));
        a.timeTravel.dayBack.performClick();
        check("◀ Day: back to now", a.offsetMs == 0 && Meteors.text(a.timeLabel).equals("Now"), Meteors.text(a.timeLabel));
        a.timeTravel.dayOn.performLongClick();
        placed();
        long t = a.now() + a.offsetMs;
        check("Day ▶ held: a month on, Saturday 20 February at 6:30 PM", Meteors.text(a.timeLabel).startsWith("Sat 20 Feb, 6:30 PM · in 31 days")
                && Math.abs(t - at(2, 20, 18, 30)) < MIN, Meteors.text(a.timeLabel));
        // the slider still slides the hours on that day
        a.slider.setProgress(720 + 60);
        check("the slider on that day: 7:30 PM", Meteors.text(a.timeLabel).startsWith("Sat 20 Feb, 7:30 PM"), Meteors.text(a.timeLabel));
        a.slider.setProgress(720);
        placed();
        SkyWindow.Item moon = a.sky.find("the Moon");
        check("the Moon is up in the east-northeast", moon != null && moon.altDeg > 3 && moon.azDeg > 60 && moon.azDeg < 100,
                moon == null ? "none" : String.format(Locale.US, "%.0f° up, az %.0f°", moon.altDeg, moon.azDeg));
        if (moon == null) return;
        hold(moon.azDeg + 8, moon.altDeg + 10, 0);
        a.showCard(moon, enuNow(moon));
        hand.idle(200);
        String facts = Meteors.text(a.cardFacts);
        say("  the Moon's card: " + facts);
        check("the Moon's card: in the Earth's outer shadow (the penumbral eclipse)", facts.contains("in the Earth's outer shadow"), facts);
        check("the Moon's card: Mars nearby, 6° away", facts.contains("Mars is 6° away"), facts);
        hand.screen("1_twenty_february_the_moons_card");
        a.closeCard();
    }

    /** No chip's words cut in the bottom's row (as the Tours and MarsLoop robots ask). */
    void chipsWhole() {
        StringBuilder cut = new StringBuilder();
        ViewGroup bar = (ViewGroup) a.bTime.getParent();
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (c instanceof Button && c.isShown() && !whole((Button) c)) cut.append(((Button) c).getText()).append(' ');
        }
        check("the bottom's row of chips keeps every chip's words whole", cut.length() == 0, cut.toString());
    }

    static boolean whole(Button b) {
        String w = b.getText().toString();
        return b.getWidth() > 0 && b.getPaint().measureText(w) <= b.getWidth() - b.getPaddingLeft() - b.getPaddingRight() + 1;
    }

    // ------------------------------------------------------------------------------------------------
    // 2. Coming up

    void comingUp() throws Exception {
        say("== Coming up, from tonight (20 January)");
        Button now = button(a.timeBox, "Now");
        if (now != null) now.performClick();
        check("Now: back to tonight", a.offsetMs == 0 && a.dayMs == 0, "");
        a.timeTravel.coming.performClick();
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return !a.timeTravel.events.isEmpty();
            }
        }, 30_000);
        hand.idle(200);
        List<String> titles = new ArrayList<String>();
        for (Events.Event e : a.timeTravel.events) titles.add(Events.day(e.atMs, ET) + " " + e.title);
        say("  " + titles);
        check("Coming up open, over the sky, Line up out of its way", a.timeTravel.panel.isShown() && !a.lineUp.button.isShown(), "");
        String all = titles.toString();
        check("this winter's events: the Moon by Jupiter (23 Jan, 19 Feb), the oppositions, the eclipse, Comet Encke, Mercury, the Moon by the Pleiades",
                all.contains("Sat 23 Jan The Moon meets Jupiter") && all.contains("Fri 19 Feb The Moon meets Jupiter") && all.contains("Wed 10 Feb Jupiter at opposition")
                        && all.contains("Mars at opposition") && all.contains("Sat 20 Feb The Moon in the Earth's outer shadow") && all.contains("Comet Encke after dusk")
                        && all.contains("Wed 3 Feb Mercury at its farthest from the Sun") && all.contains("Sat 13 Mar The Moon meets the Pleiades"), all);
        boolean from = true;
        for (Events.Event e : a.timeTravel.events) from &= e.atMs > a.now() - 6 * 3600_000L;
        check("nothing from before tonight", from, "");
        hand.screen("2_coming_up");
        // the list fills the room between the top bar and the dock, its rows showing (not squeezed to its heading)
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) a.timeTravel.panel.getLayoutParams();
        android.graphics.Rect seen = new android.graphics.Rect();
        boolean rows = a.timeTravel.list.getChildCount() > 2 && a.timeTravel.list.getChildAt(1).getGlobalVisibleRect(seen) && seen.height() > a.dp(40);
        check("the list fills the room between the top and the dock, its rows showing", rows && a.timeTravel.panel.getHeight() > a.overlay.getHeight() * 2 / 5
                        && a.timeTravel.panel.getBottom() <= a.dock.getTop(),
                String.format(Locale.US, "panel %d px tall (margins %d, %d), overlay %d, dock %d tall from %d, top bar to %d", a.timeTravel.panel.getHeight(),
                        plp.topMargin, plp.bottomMargin, a.overlay.getHeight(), a.dock.getHeight(), a.dock.getTop(), a.topBar.getBottom()) + kids(a.bottomBar));

        // Remind me on the eclipse
        Events.Event ecl = event("The Moon in the Earth's outer shadow");
        Button rm = ecl == null ? null : rowButton(ecl.title, Events.day(ecl.atMs, ET), "Remind me");
        if (rm != null) rm.performClick();
        hand.idle(100);
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        long due = 0;
        for (ShadowAlarmManager.ScheduledAlarm al : Shadows.shadowOf(am).getScheduledAlarms()) {
            Intent ai = al.operation == null ? null : Shadows.shadowOf(al.operation).getSavedIntent();
            if (ai != null && EventReminders.ACTION.equals(ai.getAction())) due = al.getTriggerAtMs();
        }
        check("Remind me on the eclipse: set, its button says so", ecl != null && EventReminders.has(app, ecl.key()) && rm != null
                && rm.getText().toString().equals("✓ Reminder set"), rm == null ? "no button" : rm.getText().toString());
        // two hours before that evening's sunset: 3:41 PM by the app's sunset here (5:41 PM), 3:38 PM in the note (5 minutes either way)
        long want = ecl == null ? 0 : Events.remindAt(ecl, LAT, LON, ET, System.currentTimeMillis());
        check("the alarm two hours before sunset on 20 February (about 3:40 PM), the toast saying when", Math.abs(due - want) <= MIN
                && Math.abs(due - at(2, 20, 15, 38)) <= 5 * MIN
                && String.valueOf(ShadowToast.getTextOfLatestToast()).startsWith("A reminder on Sat 20 Feb at 3:"), when(due) + "; " + ShadowToast.getTextOfLatestToast());

        // Show me on the Moon by Jupiter, 19 February
        Events.Event mj = null;
        for (Events.Event e : a.timeTravel.events) if (e.title.equals("The Moon meets Jupiter") && e.night.equals("2027-02-19")) mj = e;
        Button show = mj == null ? null : rowButton(mj.title, Events.day(mj.atMs, ET), "Show me");
        if (show != null) show.performClick();
        placed();
        hand.idle(300);
        long t = a.now() + a.offsetMs;
        check("Show me: Coming up closed, the window's clock at 11:13 PM on Friday 19 February", mj != null && !a.timeTravel.panel.isShown()
                && Math.abs(t - mj.atMs) < MIN && Meteors.text(a.timeLabel).startsWith("Fri 19 Feb, 11:"), when(t) + " · " + Meteors.text(a.timeLabel));
        check("Show me: Find's arrow to the Moon", a.target != null && a.target.name.equals("the Moon"), a.target == null ? "no target" : a.target.name);
        SkyWindow.Item moon = a.sky.find("the Moon"), jup = a.sky.find("Jupiter");
        if (moon != null && jup != null) {
            hold(moon.azDeg, moon.altDeg - 4, 0);
            double sep = Math.toDegrees(Astro.sep(enuNow(moon), enuNow(jup)));
            check("turned to it: the Moon high in the south, Jupiter 1.5° from it", moon.altDeg > 55 && moon.azDeg > 150 && moon.azDeg < 215 && Math.abs(sep - 1.5) < 0.15,
                    String.format(Locale.US, "%.0f° up, az %.0f°, %.2f° apart", moon.altDeg, moon.azDeg, sep));
            hand.screen("3_show_me_the_moon_by_jupiter");
        }

        // the reminder's notification: its tap opens the window at the eclipse's moment, turned to the Moon
        if (ecl != null) {
            EventReminders.Reminder r = null;
            for (EventReminders.Reminder x : EventReminders.all(app)) if (x.key.equals(ecl.key())) r = x;
            if (r != null) EventReminders.notifyOne(app, r);
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification n = null;
            for (Notification x : Shadows.shadowOf(nm).getAllNotifications()) if (EventReminders.CHANNEL.equals(x.getChannelId())) n = x;
            String title = n == null ? "" : String.valueOf(n.extras.getCharSequence(Notification.EXTRA_TITLE));
            check("the reminder: \"Tonight: The Moon in the Earth's outer shadow\"", title.equals("Tonight: The Moon in the Earth's outer shadow"), title);
            Intent in = n == null ? null : Shadows.shadowOf(n.contentIntent).getSavedIntent();
            if (in != null) {
                a.setTarget(null);
                a.onNewIntent(in);
                placed();
                hand.idle(300);
                long tt = a.now() + a.offsetMs;
                check("its tap: the window at 6:12 PM on 20 February, Find's arrow to the Moon", Math.abs(tt - ecl.atMs) < MIN && a.target != null
                        && a.target.name.equals("the Moon"), when(tt) + ", " + (a.target == null ? "no target" : a.target.name));
            } else {
                check("its tap: the window at its moment", false, "no notification");
            }
        }
        // a Back closes Coming up
        a.timeTravel.coming.performClick();
        hand.idle(500);
        boolean open = a.timeTravel.panel.isShown();
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        android.window.OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean ours = top != null && top == a.timeTravel.backCb;
        if (ours) top.onBackInvoked();
        hand.idle(100);
        check("Back closes Coming up (its callback on top)", open && ours && !a.timeTravel.panel.isShown() && a.timeTravel.backCb == null, "");
    }

    Events.Event event(String title) {
        for (Events.Event e : a.timeTravel.events) if (e.title.equals(title)) return e;
        return null;
    }

    /** In Coming up's list, the row with this title and date: its button with these words (or starting so). */
    Button rowButton(String title, String day, String words) {
        ViewGroup list = a.timeTravel.list;
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            List<TextView> ts = new ArrayList<TextView>();
            texts(row, ts);
            boolean isIt = false, onDay = false;
            for (TextView t : ts) {
                String s = t.getText().toString();
                if (s.equals(title)) isIt = true;
                if (s.startsWith(day + " · ")) onDay = true;
            }
            if (!isIt || !onDay) continue;
            for (TextView t : ts) if (t instanceof Button && t.getText().toString().startsWith(words)) return (Button) t;
        }
        return null;
    }

    /** The heights of a box's parts (for a failure's detail). */
    static String kids(android.view.ViewGroup g) {
        StringBuilder b = new StringBuilder(";");
        for (int i = 0; i < g.getChildCount(); i++) {
            View k = g.getChildAt(i);
            if (k.getVisibility() == View.VISIBLE) b.append(' ').append(k.getClass().getSimpleName()).append(' ').append(k.getHeight());
        }
        return b.toString();
    }

    static void texts(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    static Button button(View v, String words) {
        List<TextView> ts = new ArrayList<TextView>();
        texts(v, ts);
        for (TextView t : ts) if (t instanceof Button && t.getText().toString().equals(words)) return (Button) t;
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // 3. Line up

    void lineUp() throws Exception {
        say("== Line up: tonight, the compass 6° off, no star lock");
        Button now = button(a.timeBox, "Now");
        if (now != null) now.performClick();
        a.setTarget(null);
        placed();
        SkyWindow.Item moon = a.sky.find("the Moon");
        check("the Moon up tonight, a bright light to line up on", moon != null && moon.altDeg > 15, moon == null ? "none" : String.format(Locale.US, "%.0f° up", moon.altDeg));
        if (moon == null) return;
        // held up a little right of and under the Moon, the compass off
        // (the window follows the compass slowly, 5% a reading, so 150 readings bring all 6° of it)
        sensors(Window.hold(moon.azDeg + 7, moon.altDeg - 6, 0), COMPASS_ERR, 150);
        hand.idle(1200);
        double before = labelError();
        check("by the compass, the labels 6° off", Math.abs(before - COMPASS_ERR) < 0.6, String.format(Locale.US, "%.2f°", before));
        check("no star lock: the Line up button, at the right", a.lineUp.button.isShown() && !a.locked(), "");
        hand.screen("4a_by_the_compass");
        // armed, a Back stops it waiting for a tap (and stays in the window)
        a.lineUp.button.performClick();
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        android.window.OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean ours = top != null && top == a.lineUp.backCb;
        if (ours) top.onBackInvoked();
        hand.idle(100);
        check("Back while Line up waits for a tap: it stops waiting (its callback on top)", ours && !a.lineUp.armed && a.lineUp.backCb == null
                && !a.lineUp.catcher.isShown(), "");
        a.lineUp.button.performClick();
        check("Line up: \"Tap the bright light you see\"", a.lineUp.armed && String.valueOf(ShadowToast.getTextOfLatestToast()).startsWith("Tap the bright light you see"),
                String.valueOf(ShadowToast.getTextOfLatestToast()));
        // a tap where nothing bright is: nothing changes
        double[] p = new double[2];
        SkyWindow.View tv = truth();
        double[] empty = Window.enu(moon.azDeg + 70, 15);
        double[] c0 = a.C;
        if (tv.project(empty, p)) tapCatcher(p[0], p[1]);
        hand.idle(100);
        check("a tap far from anything bright: nothing taken, nothing changed", a.C == c0 && !a.lineUp.held()
                && String.valueOf(ShadowToast.getTextOfLatestToast()).startsWith("Nothing bright near there"), String.valueOf(ShadowToast.getTextOfLatestToast()));
        // a tap on the Moon as it truly is
        boolean on = tv.project(enuNow(moon), p);
        if (on) tapCatcher(p[0], p[1]);
        hand.idle(200);
        // the ring shows for 5 seconds after the tap: looked at straight away
        hand.screen("4_lined_up_on_the_moon");
        double dx = a.lineUp.ringX - p[0], dy = a.lineUp.ringY - p[1];
        check("the ring on the Moon (where it truly is on the screen)", Math.hypot(dx, dy) < 4, String.format(Locale.US, "%.1f px off (%s, %d ms left, at %.0f, %.0f)",
                Math.hypot(dx, dy), a.lineUp.lastAxis == null ? "never drawn" : "drawn", a.lineUp.ringUntil - SystemClock.uptimeMillis(), p[0], p[1]));
        sensors(held, COMPASS_ERR, 10);
        double after = labelError();
        String toast = String.valueOf(ShadowToast.getTextOfLatestToast()), pill = Meteors.text(a.pill);
        check("the tap on the Moon: \"Lined up on the Moon\"", on && toast.equals("Lined up on the Moon") && a.lineUp.held(), toast);
        check("the top: \"◎ Lined up on the Moon · the compass was 6° off\"", pill.startsWith("◎ Lined up on the Moon · the compass was 6° off"), pill);
        check("every label within 0.3° of the truth now", after < 0.3, String.format(Locale.US, "%.3f° (was %.2f°)", after, before));
        // still held when the compass wanders (the gyro carries it)
        sensors(held, COMPASS_ERR + 3, 30);
        double wander = labelError();
        check("the compass wandering 3° more: the labels stay put", wander < 0.3, String.format(Locale.US, "%.3f°", wander));
        // the gyro's assumed drift: let go after five minutes held still, back to the compass
        a.lineUp.atMs -= 6 * MIN;
        hand.idle(1200);
        check("six minutes on: let go, by the compass again", !a.lineUp.held() && !Meteors.text(a.pill).startsWith("◎") && labelError() > 4,
                Meteors.text(a.pill));
    }

    /** A tap at window pixels on Line up's catcher. */
    void tapCatcher(double x, double y) {
        int[] c = new int[2], w = new int[2];
        a.lineUp.catcher.getLocationOnScreen(c);
        a.window.getLocationOnScreen(w);
        float cx = (float) (x - c[0] + w[0]), cy = (float) (y - c[1] + w[1]);
        long t = SystemClock.uptimeMillis();
        a.lineUp.catcher.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0));
        a.lineUp.catcher.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, cx, cy, 0));
    }

    // ------------------------------------------------------------------------------------------------
    // 4. Red after dark

    void red() throws Exception {
        say("== Red after dark, as it comes (on)");
        close();
        app.getSharedPreferences(NightRed.PREFS, Context.MODE_PRIVATE).edit().remove(NightRed.AFTER_DARK).commit();
        clock(1, 20, 13, 0);
        open();
        float b = brightness();
        check("1 PM: white, the screen's own brightness", !a.red && a.root.getLayerType() == View.LAYER_TYPE_NONE && b == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                (a.red ? "red" : "white") + ", " + b);
        hand.screen("5_one_pm_white");
        // the evening comes while the window is open: red by itself within 15 seconds of the Sun 6° down
        clock(1, 20, 21, 0);
        hand.idle(16_000);
        a.placeSky(); // the sky drawn for 9 PM too (the window does it every 20 seconds)
        placed();
        b = brightness();
        check("9 PM: red, and at a tenth of the brightness", a.red && a.root.getLayerType() == View.LAYER_TYPE_HARDWARE && b == 0.10f, (a.red ? "red" : "white") + ", " + b);
        hand.screen("6_nine_pm_red");
        // White for a minute
        a.bRed.performClick();
        hand.idle(200);
        check("a tap on Red: White for a minute, its card", !a.red && a.nightRed.card.isShown() && Meteors.text(a.nightRed.title).equals("White for a minute"),
                Meteors.text(a.nightRed.title) + " / " + Meteors.text(a.nightRed.words));
        hand.screen("7_white_for_a_minute");
        clock(1, 20, 21, 1);
        SkyWindowActivity.robotAheadMs += 5_000L;
        hand.idle(1500);
        check("a minute on: red again by itself, the card gone", a.red && !a.nightRed.card.isShown(), "");
        // White tonight, kept through leaving the tab
        a.bRed.performClick();
        hand.idle(200);
        a.nightRed.whiteTonight.performClick();
        hand.idle(200);
        check("White tonight: white, the card gone", !a.red && !a.nightRed.card.isShown(), String.valueOf(ShadowToast.getTextOfLatestToast()));
        ctrl.pause().stop();
        hand.idle(200);
        ctrl.restart().start().resume();
        hand.idle(500);
        check("away from the tab and back: still white", !a.red, "");
        close();
        clock(1, 20, 23, 30);
        open();
        check("the window opened again at 11:30 PM: still white tonight", !a.red, "");
        close();
        // the next night: red by itself again
        clock(1, 21, 21, 0);
        open();
        check("the next night at 9 PM: red by itself again", a.red && brightness() == 0.10f, "");
        // the switch, from a long press on Red
        a.bRed.performLongClick();
        hand.idle(200);
        check("a long press on Red: the card with the Red after dark switch, on", a.nightRed.card.isShown() && a.nightRed.afterDark.isChecked(), "");
        hand.screen("8_the_switch");
        a.nightRed.afterDark.setChecked(false);
        hand.idle(200);
        check("Red after dark off: white", !a.red, "");
        a.nightRed.afterDark.setChecked(true);
        hand.idle(200);
        check("and on again: red", a.red, "");
        close();
    }

    float brightness() {
        return a.getWindow().getAttributes().screenBrightness;
    }
}
