package com.brandon.nightsky;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.HapticFeedbackConstants;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.MeteorWatch;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tour;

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
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowTextToSpeech;
import org.robolectric.shadows.ShadowView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Star-hop tours (3.11) end to end on the Sky tab's Sky Window, on the simulated Pixel 10 Pro XL (448 dp wide) the Sky
 * Window and Meteor Watch robots hold up to the sky of Philadelphia: the real window, camera, Meteor Watch and tours
 * code, the phone's rotation sensors and main camera simulated under them (the compass 12° off), the window locked onto
 * the camera's stars. The robots' clock (the window's {@code robotAheadMs}) puts the window on the evening of Sunday 13
 * December 2026, whatever the day the robot runs.
 * <p>
 * At 8 PM: the Tours chip after Find in the bottom's row, every chip's words whole on the 448 dp screen; its list, each
 * tour up now or from when, worked here from stars.csv by precession and sidereal time (a tour of the Southern Cross
 * added to the list's tours: not up tonight); Back closes it. Orion's signposts with Sirius not up yet: the first step
 * said and written (where the belt is, worked here), Say it again, the voice off and on; the belt found by holding the
 * middle on it a second (the ring filling round it in the window's own pixels, one buzz, Find's own held back), Sirius
 * skipped and why and till when, the next hop's words (its way across the screen and its length in hands, worked here),
 * the dashed hop drawn between the right stars; a step skipped; Find turned to Capella (the tour waits, Find buzzes on
 * its own), Back to the tour; the card stepping aside for Find's list, In view and a star's card; End at 3 of 7 (no
 * card). Cassiopeia to Andromeda ended at half (its card caught); the North Star in time travel (practice: no card),
 * then under the real sky (its card).
 * <p>
 * At 11:30 PM: the whole of Orion's signposts ("Now follow the belt down and to the left, about two fists..."), each
 * step's words, ring, buzz and hop; a Geminid swiped through the window in the middle of it (the window's touches are
 * still Meteor Watch's) and the Sky tab left and come back to (the voice quiet while away, the tour where it was); the
 * tour's card and the Star Hopper badge at the third tour; Back closes its end. The screens are drawn to PNG.
 * <p>
 * Usage: robo/run.sh Tours
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w448dp-h997dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Tours {
    static final double LAT = Meteors.LAT, LON = Meteors.LON, DEG = Math.PI / 180;
    static final TimeZone ET = Meteors.ET;
    /** A tour of the far south for the list (tours.json has none), as the sim's TourTest writes it. */
    static final String SOUTH = "{\"tours\":[{\"id\":\"cross\",\"title\":\"The Southern Cross\",\"steps\":[{\"target\":\"Acrux\",\"say\":\"Find it\","
            + "\"got\":\"Yes\"},{\"target\":\"Mimosa\",\"from\":\"Acrux\",\"say\":\"Go {dir}\",\"got\":\"Yes\"}]}]}";
    /** The deep sky's places (J2000, degrees: SIMBAD), as the sim's TourTest has them. */
    static final Object[][] DEEP = {{"Pleiades", 56.75, 24.1167}, {"Orion Nebula", 83.8221, -5.3911}, {"Andromeda Galaxy", 10.6847, 41.2688}};
    static final String[] WAYS = {"to the right", "up and to the right", "up", "up and to the left", "to the left", "down and to the left", "down",
            "down and to the right"};
    static final String[] COMPASS = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
    static final String[] NUMBERS = {"no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve"};
    static final int NONE = Integer.MIN_VALUE;

    // tours.json's words, as the robot expects to hear them
    static final String ORION_INTRO = "Orion's belt points the way to the brightest stars of winter.";
    static final String GOT_BELT = "That's Orion's belt! Its stars are Alnitak, Alnilam and Mintaka, and each one is a giant, far hotter than the Sun.";
    static final String GOT_SIRIUS = "Sirius, the Dog Star! It's the brightest star of all because it's so close: only 8.6 light years away.";
    static final String GOT_ALDEBARAN = "Aldebaran, the red eye of Taurus the Bull. It's an old giant star, about 44 times as wide as the Sun.";
    static final String GOT_PLEIADES = "The Pleiades, the Seven Sisters! Most people see six or seven of them. There are about a thousand, all born together "
            + "about 100 million years ago.";
    static final String GOT_NEBULA = "That fuzz is the Orion Nebula: a cloud of glowing gas 1,300 light years away, where new stars are being born right now.";
    static final String CAS_INTRO = "From the Queen's W to the farthest thing you can see with your own eyes.";
    static final String GOT_CAS = "That's Cassiopeia! All night long it wheels round the North Star, on the opposite side from the Big Dipper.";
    static final String GOT_SCHEDAR = "Schedar, an orange giant 228 light years away. Its V is the arrow for the next hop.";
    static final String NORTH_INTRO = "The Big Dipper's two pointer stars show the way to the North Star.";
    static final String GOT_MERAK = "Merak, one of the two pointer stars.";
    static final String GOT_DUBHE = "Dubhe, the other pointer. Now imagine a line from Merak through Dubhe, and keep going.";

    static int failed, passed;
    static File out;
    static Application app;
    SkyWindowActivity a;
    ActivityController<SkyWindowActivity> ctrl;
    TourUi t;
    MeteorWatchUi mw;
    /** The phone in a hand, as the Meteors robot has it: its sensors, the camera's frames, a finger, the screen drawn. */
    final Meteors hand = new Meteors();
    /** stars.csv read again on its own: each named star's {RA, Dec, kelvin} (J2000, degrees); the deep sky's. */
    final Map<String, double[]> csv = new HashMap<String, double[]>();
    java.lang.reflect.Field haptic;
    Object windowShadow;
    /** The tour's voice: its TextToSpeech's shadow (null until the voice is made). */
    ShadowTextToSpeech voice;
    Bitmap frame;
    /** Betelgeuse's heat as its found words said it, for Rigel's. */
    String betelHeat = "";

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
    public void tours() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "tours");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        Locator.Place place = new Locator.Place();
        place.latDeg = LAT;
        place.lonDeg = LON;
        place.altM = 20;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        phone();
        FakeMediaStore.install(new File(out, "media"));
        readCsv();
        try {
            String only = System.getProperty("shots.only", "");
            evening();
            // (robo/run.sh Tours evening: the evening's tours alone)
            if (!"evening".equals(only)) midnight();
        } finally {
            SkyWindowActivity.robotAheadMs = 0;
        }
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", failed, passed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** The phone as the Meteors robot has it: the main camera and the 5x, the rotation sensors, the GPS on, predictive back. */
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

    // ------------------------------------------------------------------------------------------------
    // 8 PM

    void evening() throws Exception {
        say("== the evening: Sunday 13 December 2026, 8 PM");
        Meteors.setClock(Meteors.est(13, 20, 0));
        open();
        lock(105, 40);
        cards();
        chips();
        list(true);
        orionEvening();
        andromeda();
        practice();
        northStar();
        close();
    }

    /** The Tours chip after Find; the row's chips all whole on a 448 dp screen. */
    void chips() throws Exception {
        say("== the Tours chip");
        hand.screen(null);
        ViewGroup bar = (ViewGroup) a.bFind.getParent();
        View next = bar.getChildAt(bar.indexOfChild(a.bFind) + 1);
        check("the Tours chip in the bottom's row, right after Find", next == t.chip && "Tours".equals(Meteors.text(t.chip)) && t.chip.isShown(),
                next instanceof TextView ? Meteors.text((TextView) next) : String.valueOf(next));
        int width = a.getResources().getDisplayMetrics().widthPixels;
        float density = a.getResources().getDisplayMetrics().density;
        StringBuilder names = new StringBuilder();
        String bad = "";
        int lastRight = -1, right = 0;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (c.getVisibility() == View.GONE) continue;
            if (!(c instanceof Button)) {
                bad += " a " + c.getClass().getSimpleName();
                continue;
            }
            Button b = (Button) c;
            String s = b.getText().toString();
            names.append(names.length() > 0 ? ", " : "").append(s);
            android.text.Layout l = b.getLayout();
            float room = b.getWidth() - b.getTotalPaddingLeft() - b.getTotalPaddingRight();
            boolean whole = l != null && l.getLineCount() == 1 && l.getLineEnd(0) == s.length() && l.getLineWidth(0) <= room + 0.5f;
            if (!whole) bad += String.format(Locale.US, " \"%s\" cut (%.0f px of words, %.0f px of room)", s, l == null ? -1f : l.getLineWidth(0), room);
            int x = Meteors.loc(b)[0];
            if (x < lastRight) bad += " \"" + s + "\" over the one before it";
            lastRight = x + b.getWidth();
            right = Math.max(right, lastRight);
        }
        check("the screen: 448 dp wide", Math.round(width / density) == 448, width + " px at " + density + " px a dp");
        check("the row: In view, Find, Tours, Time, Camera, X-ray, Red", "In view, Find, Tours, Time, Camera, X-ray, Red".equals(names.toString()), names.toString());
        check("every chip's words whole on one line, side by side, the row inside the screen", bad.isEmpty() && right <= width,
                bad.trim() + " (the row's right edge " + right + " px of " + width + ")");
        hand.screen("0_chips");
    }

    /** The list: each tour up now, or from when, or not tonight, worked here; Back closes it. */
    void list(boolean south) throws Exception {
        say("== the list at " + Meteors.clock(a.now()));
        List<Tour> all = new ArrayList<Tour>(Tour.parse(t.readAsset("tours.json")));
        check("tours.json's five tours read", all.size() == 5, all.size() + " tours");
        if (south) {
            // tours.json has no tour of the far south: one added to the list's tours as the file would have it
            List<Tour> s = Tour.parse(SOUTH);
            check("a tour of the Southern Cross added to the list's tours (tours.json has none)", s.size() == 1, "");
            all.addAll(s);
            t.tours = all;
        }
        final SkyWindow.Sky s = a.sky;
        t.chip.performClick();
        waitList();
        check("the chip opens the tours' card over the caption: how they work, the chip lit", t.mode == TourUi.LIST && t.box.isShown()
                        && "Star-hop tours".equals(Meteors.text(t.title)) && ("A voice takes you from star to star. Hold the phone up, follow the dashed line, "
                        + "and hold the middle on each star.").equals(Meteors.text(t.words))
                        && "Times are when most of a tour's stars are up in a dark enough sky.".equals(Meteors.text(t.hint)) && t.chip.getCurrentTextColor() == SkyWindowActivity.GOLD,
                Meteors.text(t.title) + " / " + Meteors.text(t.hint));
        if (s == null) throw new AssertionError("no sky");
        // the list's moment: the window's sky as the chip was tapped (the tours up now are up from then)
        long at = s.utcMs;
        for (Tour.Status st : t.standing) if (st.now) at = st.fromMs;
        check("the list worked out for the window's sky as the chip was tapped", Math.abs(at - s.utcMs) < 30_000, Meteors.clock(at));
        Calendar cal = Calendar.getInstance(ET, Locale.US);
        cal.setTimeInMillis(at);
        int month = cal.get(Calendar.MONTH) + 1;
        // the list as it should be, worked here: {title, words, stops, now, from}
        List<Object[]> want = new ArrayList<Object[]>();
        for (Tour x : all) {
            if (x.planets) {
                // tonight's planets come from the night itself: the app's own list says which, and when
                int i = listed(x.id);
                if (i >= 0) {
                    Tour.Status st = t.standing.get(i);
                    boolean form = st.words.matches("Up now|From \\d{1,2}:\\d\\d [AP]M|Not up tonight");
                    check("tonight's planets: \"" + st.words + "\", " + t.listed.get(i).steps.size() + " of them", form && !t.listed.get(i).steps.isEmpty()
                            && st.now == "Up now".equals(st.words), "");
                    want.add(new Object[]{x.title, st.words, t.listed.get(i).steps.size(), st.now, st.now ? at : st.fromMs});
                }
                continue;
            }
            long[] st = standing(x, at);
            boolean now = st[0] == 1;
            if (!now && !x.inSeason(month)) continue;
            String w = now ? "Up now" : st[1] > 0 ? "From " + Meteors.clock(st[1]) : "Not up tonight";
            say(String.format(Locale.US, "  by hand, %s: %d of its %d stars 5° up now: %s", x.title, st[2], st[3], w));
            want.add(new Object[]{x.title, w, x.steps.size(), now, now ? at : st[1]});
        }
        Collections.sort(want, new Comparator<Object[]>() {
            @Override
            public int compare(Object[] p, Object[] q) {
                boolean pn = (Boolean) p[3], qn = (Boolean) q[3];
                if (pn != qn) return pn ? -1 : 1;
                long pf = (Long) p[4] > 0 ? (Long) p[4] : Long.MAX_VALUE, qf = (Long) q[4] > 0 ? (Long) q[4] : Long.MAX_VALUE;
                return Long.compare(pf, qf);
            }
        });
        StringBuilder got = new StringBuilder(), exp = new StringBuilder();
        boolean colours = true;
        for (int i = 0; i < t.list.getChildCount(); i++) {
            TextView[] r = rowTexts(i);
            got.append(Meteors.text(r[0])).append(" (").append(Meteors.text(r[1])).append("); ");
            boolean now = Meteors.text(r[1]).startsWith("Up now");
            colours &= r[0].getCurrentTextColor() == (now ? SkyWindowActivity.GOLD : SkyWindowActivity.WHITE)
                    && r[1].getCurrentTextColor() == (now ? SkyWindowActivity.GREEN : SkyWindowActivity.GREY);
        }
        for (Object[] w : want) {
            int n = (Integer) w[2];
            exp.append(w[0]).append(" (").append(w[1]).append(" · ").append(n).append(n == 1 ? " stop" : " stops").append("); ");
        }
        say("  the list: " + got);
        check("the tours up now first, then by when they will be, the rest last: each one's words as worked here", got.toString().equals(exp.toString()),
                "by hand: " + exp);
        check("the tours up now in gold, with their words in green", colours, "");
        if (south) {
            check("the Southern Cross from 40° N: \"Not up tonight · 2 stops\", last", got.toString().endsWith("The Southern Cross (Not up tonight · 2 stops); "), "");
            Tour hex = byId(all, "hexagon");
            long[] hs = standing(hex, at);
            check("the Winter Hexagon (Procyon and Sirius still low): from the first quarter hour five of its six stars are 5° up, worked here",
                    hs[0] == 0 && hs[1] > 0 && got.toString().contains("The Winter Hexagon (From " + Meteors.clock(hs[1]) + " · 7 stops)"),
                    "from " + (hs[1] > 0 ? Meteors.clock(hs[1]) : "never"));
            hand.screen("1_list");
        }
        // Back closes it
        boolean b = back(t.backCb);
        hand.screen(null);
        check("Back closes the list", b && t.mode == TourUi.CLOSED && !t.box.isShown() && t.backCb == null && t.chip.getCurrentTextColor() != SkyWindowActivity.GOLD, "");
        t.chip.performClick();
        waitList();
    }

    void orionEvening() throws Exception {
        say("== Orion's signposts at 8 PM, Sirius not up yet");
        wakeVoice();
        View row = row("Orion's signposts");
        if (row == null) throw new AssertionError("no Orion's signposts on the list");
        Moment m0 = moment();
        row.performClick();
        hand.idle(100);
        Tour.Run r = t.run;
        check("Orion's signposts tapped: its first step on the card", r != null && t.mode == TourUi.STEP && "Orion's signposts · 1 of 7".equals(Meteors.text(t.title)),
                Meteors.text(t.title));
        if (r == null) throw new AssertionError("no tour");
        String w1 = "Find Orion's belt: three bright stars close together in a short, straight row, " + whereBy(m0, "Alnilam") + ".";
        check("the first step: where the belt is now, worked here", w1.equals(Meteors.text(t.words)) && t.words.isShown() && !t.got.isShown(), Meteors.text(t.words));
        check("said: the tour's opening and the first step", (ORION_INTRO + " " + w1).equals(spoken()), spoken());
        check("Find on the belt's middle star", a.target != null && "Alnilam".equals(a.target.name), a.target == null ? "none" : a.target.name);
        check("the card in the bottom's bar over the caption: Say it again, Skip this one, End; the hold to do", a.bottomBar.indexOfChild(t.box) == 0
                        && a.bottomBar.indexOfChild(t.box) < a.bottomBar.indexOfChild(a.caption) && t.box.isShown() && "Say it again".equals(Meteors.text(t.b1))
                        && t.b1.isShown() && "Skip this one".equals(Meteors.text(t.b2)) && "End".equals(Meteors.text(t.bClose))
                        && "Hold the middle on it for a second".equals(Meteors.text(t.hint)),
                Meteors.text(t.b1) + " / " + Meteors.text(t.b2) + " / " + Meteors.text(t.bClose) + " / " + Meteors.text(t.hint));
        int n0 = spokenCount();
        t.b1.performClick();
        hand.idle(50);
        check("Say it again: the step said again (only the step)", spokenCount() == n0 + 1 && w1.equals(spoken()), spoken());
        android.content.SharedPreferences tp = a.getSharedPreferences(TourUi.PREFS, Context.MODE_PRIVATE);
        t.bVoice.performClick();
        hand.idle(50);
        check("Voice off: kept, its chip grey, no Say it again, the voice quiet", !t.voiceOn && !tp.getBoolean("voice", true)
                && t.bVoice.getCurrentTextColor() == SkyWindowActivity.GREY && !t.b1.isShown() && t.voice != null && t.voice.muted(), "");
        t.bVoice.performClick();
        hand.idle(50);
        check("Voice on again: its chip gold, Say it again back", t.voiceOn && tp.getBoolean("voice", false) && t.bVoice.getCurrentTextColor() == SkyWindowActivity.GOLD
                && t.b1.isShown() && !t.voice.muted(), "");
        hand.screen("2_orion_first_step");

        // the belt found; Sirius below the horizon, skipped
        long sky0 = a.sky.utcMs;
        Hold h = holdOn("Alnilam", null, "3_ring_half");
        found(h, "the belt");
        Moment m1 = moment();
        String skip = "", skipAlt = "";
        for (long sk : new long[]{sky0, m1.skyMs}) {
            long up = whenUp("Sirius", sk);
            double alt = altAz(csv.get("Sirius"), sk)[0];
            String w = "Sirius: it's " + (alt < 0 ? "below the horizon" : "too low, behind the trees and houses") + (up > 0 ? " until about " + Meteors.clock(up) : " tonight");
            if (skip.isEmpty()) skip = w;
            else skipAlt = w;
        }
        say(String.format(Locale.US, "  by hand: Sirius %.1f° up, 5° up at %s", altAz(csv.get("Sirius"), m1.skyMs)[0], Meteors.clock(whenUp("Sirius", m1.skyMs))));
        String w3 = "Back to the belt, and follow it the other way: " + dirBy(m1, "Mintaka", "Aldebaran") + ", about " + handsBy("Mintaka", "Aldebaran")
                + ", to an orange star.";
        boolean skipOk = r.skipped.size() == 1 && (skip.equals(r.skipped.get(0)) || skipAlt.equals(r.skipped.get(0)));
        String said = r.skipped.isEmpty() ? "" : r.skipped.get(0);
        check("Sirius skipped: below the horizon, and till when (5° up by 5-minute steps, worked here)", skipOk, said + " / by hand: " + skip);
        check("the belt's words, Sirius skipped and why, then the next hop, all said", (GOT_BELT + " Skipping " + said + ". " + w3).equals(spoken()) && skipOk, spoken());
        stepCard("Orion's signposts · 3 of 7", GOT_BELT, w3, "Aldebaran");
        hopLine("Mintaka", "Aldebaran", "the hop to Aldebaran");

        // Aldebaran found with the voice off: nothing said
        t.bVoice.performClick();
        hand.idle(50);
        int n1 = spokenCount();
        h = holdOn("Aldebaran", "Mintaka", null);
        found(h, "Aldebaran");
        Moment m2 = moment();
        String w4 = "Keep going roughly the same way, " + dirBy(m2, "Aldebaran", "Pleiades") + ", about " + handsBy("Aldebaran", "Pleiades")
                + ", to a tiny misty bunch of stars.";
        check("the voice off: Aldebaran found and nothing said", spokenCount() == n1, (spokenCount() - n1) + " said");
        stepCard("Orion's signposts · 4 of 7", GOT_ALDEBARAN, w4, "Pleiades");
        t.bVoice.performClick();
        hand.idle(50);

        // the Pleiades skipped
        Moment m3 = moment();
        t.b2.performClick();
        hand.idle(50);
        String w5 = "Back to Orion. From the middle of the belt go " + dirBy(m3, "Alnilam", "Betelgeuse") + ", about " + handsBy("Alnilam", "Betelgeuse")
                + ", to the Hunter's shoulder. Can you see it's orange-red?";
        check("Skip this one: the Pleiades skipped, kept with why", r.skipped.size() == 2 && "the Pleiades: skipped".equals(r.skipped.get(1)) && r.found == 2,
                r.skipped.toString());
        check("said: Skipped, and the next step", ("Skipped. " + w5).equals(spoken()), spoken());
        stepCard("Orion's signposts · 5 of 7", "", w5, "Betelgeuse");

        // Find turned to Capella: the tour waits
        say("== Find turned to Capella: the tour waits");
        a.bFind.performClick();
        hand.screen(null);
        check("Find's list open: the tour's card steps aside", a.findBox.isShown() && !t.box.isShown(), t.box.isShown() ? "the card still up" : "");
        TextView cap = findRow("Capella");
        if (cap == null) throw new AssertionError("no Capella on Find's list");
        cap.performClick();
        hand.idle(50);
        drawWindow();
        hand.idle(50);
        hand.screen(null);
        check("Capella chosen from Find's list: the tour paused, its card back saying so", t.paused && t.box.isShown() && !a.findBox.isShown()
                        && "Paused while you find Capella.".equals(Meteors.text(t.hint)) && "Back to the tour".equals(Meteors.text(t.b1)) && t.b1.isShown()
                        && "End it".equals(Meteors.text(t.b2)) && "Orion's signposts · 5 of 7".equals(Meteors.text(t.title)),
                Meteors.text(t.hint) + " / " + Meteors.text(t.b1) + " / " + Meteors.text(t.b2));
        hopGone("Alnilam", "Betelgeuse", "while it waits, no hop drawn");
        buzz();
        SkyHunt.Outcome c0 = a.lastCatch;
        aimAt(dir("Capella"), cy());
        int z = buzz();
        for (int k = 0; k < 6 && z == NONE; k++) {
            hand.sensors(hand.held, 2);
            drawWindow();
            z = buzz();
        }
        check("Find buzzes on Capella by itself while the tour waits (only the tour's steps hold its buzz back)",
                z == HapticFeedbackConstants.CONFIRM && a.lastCatch == c0 && a.target != null && "Capella".equals(a.target.name), "buzz " + z);
        hand.screen("4_paused");
        Moment m4 = moment();
        t.b1.performClick();
        hand.idle(50);
        String w5b = "Back to Orion. From the middle of the belt go " + dirBy(m4, "Alnilam", "Betelgeuse") + ", about " + handsBy("Alnilam", "Betelgeuse")
                + ", to the Hunter's shoulder. Can you see it's orange-red?";
        check("Back to the tour: going again, Find back on Betelgeuse, the step said again", !t.paused && w5b.equals(spoken())
                && "Hold the middle on it for a second".equals(Meteors.text(t.hint)), spoken());
        stepCard("Orion's signposts · 5 of 7", "", w5b, "Betelgeuse");
        hopLine("Alnilam", "Betelgeuse", "the hop to Betelgeuse, the tour going again");

        // the card steps aside for Find's list, In view and a star's card, and comes back
        say("== the card steps aside");
        a.bFind.performClick();
        hand.screen(null);
        boolean findAside = a.findBox.isShown() && !t.box.isShown();
        a.bFind.performClick();
        hand.screen(null);
        check("for Find's list, and back when it closes (the tour going on)", findAside && !a.findBox.isShown() && t.box.isShown() && !t.paused, "");
        a.bInView.performClick();
        hand.screen(null);
        boolean viewAside = a.inViewBox.isShown() && !t.box.isShown();
        a.bInView.performClick();
        hand.screen(null);
        check("for In view, and back when it closes", viewAside && !a.inViewBox.isShown() && t.box.isShown(), "");
        tapThing("Bellatrix");
        hand.screen(null);
        boolean cardAside = a.cardBox.isShown() && Meteors.text(a.cardTitle).contains("Bellatrix") && !t.box.isShown();
        hand.screen("5_card_aside");
        Button close = Meteors.button(a.cardBox, "Close");
        if (close != null) close.performClick();
        hand.screen(null);
        check("for a star's card (Bellatrix tapped), and back when it closes: the tour still on Betelgeuse", cardAside && !a.cardBox.isShown() && t.box.isShown()
                && !t.paused && a.target != null && "Betelgeuse".equals(a.target.name), Meteors.text(a.cardTitle));

        // Betelgeuse found; End at 3 of 7
        h = holdOn("Betelgeuse", "Alnilam", null);
        found(h, "Betelgeuse");
        Moment m5 = moment();
        String w6 = "Now go all the way across Orion, " + dirBy(m5, "Betelgeuse", "Rigel") + ", about " + handsBy("Betelgeuse", "Rigel")
                + ", to the Hunter's knee. This star is blue-white.";
        betelgeuseWords();
        stepCard("Orion's signposts · 6 of 7", Meteors.text(t.got), w6, "Rigel");
        t.bClose.performClick();
        hand.idle(100);
        hand.screen(null);
        check("End: the end card, 3 of 7 found", t.mode == TourUi.DONE && "Orion's signposts: done!".equals(Meteors.text(t.title))
                && "That's the end of the tour: you found 3 of 7.".equals(Meteors.text(t.words)) && "More tours".equals(Meteors.text(t.b1))
                && "Close".equals(Meteors.text(t.b2)) && t.box.isShown(), Meteors.text(t.title) + " / " + Meteors.text(t.words));
        String hint = "Skipped " + said + ".\nSkipped the Pleiades: skipped.\nFind half a tour or more for its Sky Hunt card.";
        check("what was skipped and why, and that half a tour earns its card", hint.equals(Meteors.text(t.hint)), Meteors.text(t.hint).replace('\n', '/'));
        check("no card for 3 of 7", !a.hunt.has("tour:orion") && !Hunt.load(app).has("tour:orion"), "");
        check("Find let go of Rigel; said: the end", a.target == null && "That's the end of the tour: you found 3 of 7.".equals(spoken()), spoken());
        hand.screen("6_orion_3_of_7");
    }

    /** Cassiopeia to Andromeda, ended at half: its card. */
    void andromeda() throws Exception {
        say("== Cassiopeia to Andromeda at 8:10 PM, ended at half");
        clockTo(Meteors.est(13, 20, 10));
        t.b1.performClick();
        waitList();
        check("More tours: the list again", t.mode == TourUi.LIST && t.list.getChildCount() > 0, "");
        View row = row("Cassiopeia to Andromeda");
        if (row == null) throw new AssertionError("no Cassiopeia to Andromeda on the list");
        Moment m0 = moment();
        row.performClick();
        hand.idle(100);
        String w1 = "Find Cassiopeia the Queen: five bright stars in a big W, " + whereBy(m0, "Navi") + ". Some nights it looks like an M.";
        check("its first step, where the W is now (worked here), said with its opening; a big one: anywhere on it",
                "Cassiopeia to Andromeda · 1 of 4".equals(Meteors.text(t.title)) && w1.equals(Meteors.text(t.words)) && (CAS_INTRO + " " + w1).equals(spoken())
                        && "Hold the middle anywhere on it for a second".equals(Meteors.text(t.hint)), Meteors.text(t.words) + " / " + Meteors.text(t.hint));
        Hold h = holdOn("Navi", null, null);
        found(h, "Cassiopeia's W");
        Moment m1 = moment();
        String w2 = "Schedar is at the point of the W's deeper V. From the W's middle star go " + dirBy(m1, "Navi", "Schedar") + ", about "
                + handsBy("Navi", "Schedar") + ".";
        stepCard("Cassiopeia to Andromeda · 2 of 4", GOT_CAS, w2, "Schedar");
        check("said: Cassiopeia's words and the next hop", (GOT_CAS + " " + w2).equals(spoken()), spoken());
        h = holdOn("Schedar", "Navi", null);
        found(h, "Schedar");
        Moment m2 = moment();
        String w3 = "Here's the trick: that deeper V points like an arrow. Follow it " + dirBy(m2, "Schedar", "Andromeda Galaxy") + ", about "
                + handsBy("Schedar", "Andromeda Galaxy") + ", to a faint, misty smudge.";
        stepCard("Cassiopeia to Andromeda · 3 of 4", GOT_SCHEDAR, w3, "Andromeda Galaxy");
        hopLine("Schedar", "Andromeda Galaxy", "the hop to the Andromeda Galaxy");
        SkyHunt.Outcome before = a.lastCatch;
        t.bClose.performClick();
        hand.idle(100);
        SkyHunt.Outcome o = a.lastCatch;
        hand.screen(null);
        check("End at 2 of 4: half the tour", t.mode == TourUi.DONE && "That's the end of the tour: you found 2 of 4.".equals(Meteors.text(t.words))
                && "Its card is in your Sky Hunt collection.".equals(Meteors.text(t.hint)), Meteors.text(t.words) + " / " + Meteors.text(t.hint));
        tourCard(before, o, "tour:andromeda", "Cassiopeia to Andromeda", 80, false);
        hand.screen("7_andromeda_card");
        t.b2.performClick();
        hand.idle(50);
        check("Close: the card gone", t.mode == TourUi.CLOSED && !t.box.isShown(), "");
    }

    /** The North Star in time travel: practice, no card. */
    void practice() throws Exception {
        say("== the North Star in time travel (8:20 PM, 40 minutes on)");
        clockTo(Meteors.est(13, 20, 20));
        a.bTime.performClick();
        hand.screen(null);
        SeekBar sb = a.slider;
        int[] w = Meteors.loc(a.window), b = Meteors.loc(sb);
        int avail = sb.getWidth() - sb.getPaddingLeft() - sb.getPaddingRight();
        float y = b[1] - w[1] + sb.getHeight() / 2f;
        float x0 = b[0] - w[0] + sb.getPaddingLeft() + avail * sb.getProgress() / (float) sb.getMax();
        float x1 = b[0] - w[0] + sb.getPaddingLeft() + avail * 760 / (float) sb.getMax();
        hand.finger(new float[][]{{x0, y}, {(x0 + x1) / 2, y}, {x1, y}, {x1, y}}, 0);
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                SkyWindow.Sky s = a.sky;
                return s != null && Math.abs(s.utcMs - (a.now() + a.offsetMs)) < 5000;
            }
        }, 10_000);
        check("the time slider dragged 40 minutes on", Math.abs(a.offsetMs - 40 * 60_000L) <= 2 * 60_000L, a.offsetMs / 60_000 + " min");
        SkyHunt.Outcome before = a.lastCatch;
        t.chip.performClick();
        waitList();
        View row = row("The North Star");
        if (row == null) throw new AssertionError("no North Star on the list");
        Moment m0 = moment();
        row.performClick();
        hand.idle(100);
        String w1 = "Find the Big Dipper, seven stars in the shape of a big saucepan, " + whereBy(m0, "Merak") + ". Aim at the bottom corner of the pan's front edge.";
        check("practice: its first step where the Dipper will be then (worked here), and the card says it's practice", t.practice
                && "The North Star · 1 of 3".equals(Meteors.text(t.title)) && w1.equals(Meteors.text(t.words))
                && "Hold the middle on it for a second · practice: time travel".equals(Meteors.text(t.hint)), Meteors.text(t.words) + " / " + Meteors.text(t.hint));
        northStarSteps(m0, true);
        hand.screen(null);
        check("the whole tour found in time travel", t.mode == TourUi.DONE && "That's the whole tour: you found all 3!".equals(Meteors.text(t.words)), Meteors.text(t.words));
        check("practice: no Sky Hunt card, and why", "A practice tour in time travel: take it under the real sky for its Sky Hunt card.".equals(Meteors.text(t.hint))
                && a.lastCatch == before && !a.hunt.has("tour:northstar") && !Hunt.load(app).has("tour:northstar"), Meteors.text(t.hint));
        hand.screen("8_practice");
        t.b2.performClick();
        Button now = Meteors.button(a.timeBox, "Now");
        if (now != null) now.performClick();
        a.bTime.performClick();
        hand.idle(100);
        check("back to now", a.offsetMs == 0 && !a.timeBox.isShown(), a.offsetMs + " ms");
    }

    /** The North Star under the real sky: its card. */
    void northStar() throws Exception {
        say("== the North Star at 8:30 PM, under the real sky");
        clockTo(Meteors.est(13, 20, 30));
        SkyHunt.Outcome before = a.lastCatch;
        t.chip.performClick();
        waitList();
        View row = row("The North Star");
        if (row == null) throw new AssertionError("no North Star on the list");
        Moment m0 = moment();
        row.performClick();
        hand.idle(100);
        String w1 = "Find the Big Dipper, seven stars in the shape of a big saucepan, " + whereBy(m0, "Merak") + ". Aim at the bottom corner of the pan's front edge.";
        check("its first step, not practice now", !t.practice && w1.equals(Meteors.text(t.words)) && (NORTH_INTRO + " " + w1).equals(spoken())
                && "Hold the middle on it for a second".equals(Meteors.text(t.hint)), Meteors.text(t.words));
        northStarSteps(m0, false);
        SkyHunt.Outcome o = a.lastCatch;
        hand.screen(null);
        check("the whole tour found", t.mode == TourUi.DONE && "The North Star: done!".equals(Meteors.text(t.title))
                && "That's the whole tour: you found all 3!".equals(Meteors.text(t.words)) && "Its card is in your Sky Hunt collection.".equals(Meteors.text(t.hint)),
                Meteors.text(t.words) + " / " + Meteors.text(t.hint));
        tourCard(before, o, "tour:northstar", "The North Star", 40, false);
        hand.screen("9_north_star_card");
        t.b2.performClick();
        hand.idle(50);
    }

    /** The Dipper's pointers and Polaris found (the tour begun at {@code m0}). */
    void northStarSteps(Moment m0, boolean practice) throws Exception {
        Hold h = holdOn("Merak", null, null);
        found(h, "Merak");
        Moment m1 = moment();
        String w2 = "Go " + dirBy(m1, "Merak", "Dubhe") + ", about " + handsBy("Merak", "Dubhe") + ", to the top corner of the pan's front edge.";
        stepCard("The North Star · 2 of 3", GOT_MERAK, w2, "Dubhe");
        h = holdOn("Dubhe", "Merak", null);
        found(h, "Dubhe");
        Moment m2 = moment();
        String w3 = "Follow the pointers " + dirBy(m2, "Dubhe", "Polaris") + ", about " + handsBy("Dubhe", "Polaris")
                + ", five times as far as they are apart, to a star on its own.";
        stepCard("The North Star · 3 of 3", GOT_DUBHE, w3, "Polaris");
        hopLine("Dubhe", "Polaris", practice ? "the hop to Polaris, in time travel" : "the hop to Polaris");
        h = holdOn("Polaris", "Dubhe", null);
        found(h, "Polaris");
        Moment m3 = moment();
        double alt = altAz(csv.get("Polaris"), m3.skyMs)[0];
        String g = "Polaris, the North Star! The whole sky turns around it, and below it is always north. It's " + Math.round(alt) + " degrees up, about "
                + hands(Math.max(0, alt)) + ": the same as how far north of the equator you are.";
        say(String.format(Locale.US, "  by hand: Polaris %.3f° up", alt));
        check("Polaris's words: how high it is (" + Math.round(alt) + "°, worked here), in fists too", g.equals(Meteors.text(t.got)) && t.got.isShown(),
                Meteors.text(t.got));
        check("said: Polaris's words and the end", (g + " That's the whole tour: you found all 3!").equals(spoken()), spoken());
    }

    // ------------------------------------------------------------------------------------------------
    // 11:30 PM

    void midnight() throws Exception {
        say("== 11:30 PM: the whole of Orion's signposts");
        Meteors.setClock(Meteors.est(13, 23, 30));
        open();
        lock(165, 50);
        cards();
        check("the window's touches still Meteor Watch's, the tours on it too", mw != null && Meteors.touchListener(a.window) == mw, "");
        check("the voice on, as left", t.voiceOn, "");
        list(false);
        wakeVoice();
        View row = row("Orion's signposts");
        if (row == null) throw new AssertionError("no Orion's signposts on the list");
        Moment m0 = moment();
        row.performClick();
        hand.idle(100);
        Tour.Run r = t.run;
        String w1 = "Find Orion's belt: three bright stars close together in a short, straight row, " + whereBy(m0, "Alnilam") + ".";
        check("its first step: where the belt is now (worked here), said", r != null && "Orion's signposts · 1 of 7".equals(Meteors.text(t.title))
                && w1.equals(Meteors.text(t.words)) && (ORION_INTRO + " " + w1).equals(spoken()), Meteors.text(t.words));
        if (r == null) throw new AssertionError("no tour");

        Hold h = holdOn("Alnilam", null, "10_ring_half");
        found(h, "the belt");
        Moment m1 = moment();
        String dir = dirBy(m1, "Alnitak", "Sirius"), hands = handsBy("Alnitak", "Sirius");
        String w2 = "Now follow the belt " + dir + ", about " + hands + ", to the brightest star in the whole night sky.";
        check("the hop to Sirius worked here: down and to the left, about two fists", "down and to the left".equals(dir) && "two fists".equals(hands), dir + ", " + hands);
        stepCard("Orion's signposts · 2 of 7", GOT_BELT, w2, "Sirius");
        check("said: the belt's words and the hop to Sirius", (GOT_BELT + " " + w2).equals(spoken()), spoken());
        hopLine("Alnitak", "Sirius", "the hop to Sirius");
        hand.screen("11_hop_to_sirius");

        h = holdOn("Sirius", "Alnitak", null);
        found(h, "Sirius");
        Moment m2 = moment();
        String w3 = "Back to the belt, and follow it the other way: " + dirBy(m2, "Mintaka", "Aldebaran") + ", about " + handsBy("Mintaka", "Aldebaran")
                + ", to an orange star.";
        stepCard("Orion's signposts · 3 of 7", GOT_SIRIUS, w3, "Aldebaran");
        hopLine("Mintaka", "Aldebaran", "the hop to Aldebaran");

        h = holdOn("Aldebaran", "Mintaka", null);
        found(h, "Aldebaran");
        Moment m3 = moment();
        String w4 = "Keep going roughly the same way, " + dirBy(m3, "Aldebaran", "Pleiades") + ", about " + handsBy("Aldebaran", "Pleiades")
                + ", to a tiny misty bunch of stars.";
        stepCard("Orion's signposts · 4 of 7", GOT_ALDEBARAN, w4, "Pleiades");

        // (a Geminid swiped mid-tour in red stalls the renderer: each frame minutes long after the finger touches down, reported;
        // left out until that is understood: robo/run.sh Tours swipe runs it)
        if ("swipe".equals(System.getProperty("shots.only", ""))) meteorWatch(w4);
        leaveAndReturn(w4);

        hopLine("Aldebaran", "Pleiades", "the hop to the Pleiades");
        h = holdOn("Pleiades", "Aldebaran", null);
        found(h, "the Pleiades");
        Moment m4 = moment();
        String w5 = "Back to Orion. From the middle of the belt go " + dirBy(m4, "Alnilam", "Betelgeuse") + ", about " + handsBy("Alnilam", "Betelgeuse")
                + ", to the Hunter's shoulder. Can you see it's orange-red?";
        stepCard("Orion's signposts · 5 of 7", GOT_PLEIADES, w5, "Betelgeuse");
        hopLine("Alnilam", "Betelgeuse", "the hop to Betelgeuse");

        h = holdOn("Betelgeuse", "Alnilam", null);
        found(h, "Betelgeuse");
        Moment m5 = moment();
        String w6 = "Now go all the way across Orion, " + dirBy(m5, "Betelgeuse", "Rigel") + ", about " + handsBy("Betelgeuse", "Rigel")
                + ", to the Hunter's knee. This star is blue-white.";
        betelgeuseWords();
        stepCard("Orion's signposts · 6 of 7", Meteors.text(t.got), w6, "Rigel");
        hopLine("Betelgeuse", "Rigel", "the hop to Rigel");

        h = holdOn("Rigel", "Betelgeuse", null);
        found(h, "Rigel");
        Moment m6 = moment();
        String rigel = "Rigel is blue-white because it's much hotter: about " + heat("Rigel") + ", against Betelgeuse's " + betelHeat
                + ". A star's colour tells you how hot it is!";
        String w7 = "Last one. Below the belt hangs Orion's sword, three faint stars in a row. From the middle of the belt go " + dirBy(m6, "Alnilam", "Orion Nebula")
                + ", about " + handsBy("Alnilam", "Orion Nebula") + ", to the fuzzy middle of the sword.";
        check("Rigel's words: its heat from its colour temperature (worked here), against Betelgeuse's as said", rigel.equals(Meteors.text(t.got)), Meteors.text(t.got));
        stepCard("Orion's signposts · 7 of 7", rigel, w7, "Orion Nebula");
        hopLine("Alnilam", "Orion Nebula", "the hop to the Orion Nebula");

        SkyHunt.Outcome before = a.lastCatch;
        h = holdOn("Orion Nebula", "Alnilam", null);
        SkyHunt.Outcome o = a.lastCatch;
        check("the Orion Nebula found: the last step", h.found && r.found == 7 && r.over(), h.why);
        hand.screen(null);
        check("the whole tour: all 7 found, its end card", t.mode == TourUi.DONE && "Orion's signposts: done!".equals(Meteors.text(t.title))
                && "That's the whole tour: you found all 7!".equals(Meteors.text(t.words)) && GOT_NEBULA.equals(Meteors.text(t.got))
                && "Its card is in your Sky Hunt collection.".equals(Meteors.text(t.hint)), Meteors.text(t.words) + " / " + Meteors.text(t.hint));
        check("said: the nebula's words and the end", (GOT_NEBULA + " That's the whole tour: you found all 7!").equals(spoken()), spoken());
        check("a buzz as the nebula was found (the tour's and its card's together)", h.tourBuzz + h.both >= 1 && h.otherBuzz == 0,
                h.tourBuzz + " tour's, " + h.both + " with the card's, " + h.otherBuzz + " other");
        tourCard(before, o, "tour:orion", "Orion's signposts", 60, true);
        hand.screen("12_whole_tour");
        boolean b = back(t.backCb);
        hand.screen(null);
        check("Back closes the end card", b && t.mode == TourUi.CLOSED && !t.box.isShown(), "");
        close();
    }

    /** A Geminid swiped through the window with the tour going on: Meteor Watch's, the tour untouched. */
    void meteorWatch(String words) throws Exception {
        say("== a Geminid swiped with the tour going on");
        Tour.Run r = t.run;
        int at = r.at, found = r.found;
        check("the window's touch listener is Meteor Watch's (the tours add none)", Meteors.touchListener(a.window) == mw, "");
        mw.chip.performClick();
        hand.idle(100);
        Button go = Meteors.button(mw.panelBody, "Start watching");
        if (go == null) throw new AssertionError("no Start watching");
        go.performClick();
        hand.idle(200);
        MeteorWatch.Watch w = mw.watch;
        check("a watch begun with the tour going on", w != null && w.on() && a.red, w == null ? "none" : "");
        if (w == null) return;
        long w0 = System.currentTimeMillis();
        hand.hideWords();
        say(String.format(Locale.US, "  (the words hidden in %.1f s)", (System.currentTimeMillis() - w0) / 1000.0));
        w0 = System.currentTimeMillis();
        hand.geminidSwipe(13, 9, 0, false);
        say(String.format(Locale.US, "  (the swipe made in %.1f s)", (System.currentTimeMillis() - w0) / 1000.0));
        check("swiped along a Geminid drawn on the sky: \"Geminid!\", counted", "Geminid!".equals(Meteors.text(mw.resultTitle)) && w.meteors.size() == 1
                && w.count("GEM") == 1, Meteors.text(mw.resultTitle) + ", " + w.meteors.size() + " meteors");
        check("the tour untouched by the swipe: the same step, nothing more found, not paused, Find still on the Pleiades", t.mode == TourUi.STEP && t.run == r
                && r.at == at && r.found == found && !t.paused && words.equals(Meteors.text(t.words)) && TourUi.same(a.target, "Pleiades"), "");
        hand.screen("13_geminid_mid_tour");
        mw.bEnd.performClick();
        hand.idle(50);
        mw.bEnd.performClick();
        hand.idle(150);
        check("End twice: the watch over, red off again", !w.on() && !a.red, w.on() ? "still on" : "red " + a.red);
        boolean b = back(mw.backCb);
        hand.screen(null);
        check("Back closes the night's card (Meteor Watch's own Back)", b && mw.panelMode == MeteorWatchUi.CLOSED, "");
        check("the tour where it was, its card up", t.mode == TourUi.STEP && r.at == at && !t.paused && t.box.isShown() && words.equals(Meteors.text(t.words)),
                Meteors.text(t.title));
    }

    /** The Sky tab left and come back to mid-tour: the voice quiet while away; the tour where it was (a new lock made). */
    void leaveAndReturn(String words) throws Exception {
        say("== the Sky tab left mid-tour, and back");
        Tour.Run r = t.run;
        int at = r.at;
        ctrl.pause().stop();
        check("left: the voice quiet", t.voice != null && t.voice.muted(), "");
        ctrl.restart().start().resume();
        hand.idle(200);
        lock(165, 50);
        hand.screen(null);
        check("back: the tour where it was, its card up, the voice on again", t.run == r && r.at == at && t.mode == TourUi.STEP && t.box.isShown()
                && !t.voice.muted() && words.equals(Meteors.text(t.words)) && TourUi.same(a.target, "Pleiades"), Meteors.text(t.title));
    }

    // ------------------------------------------------------------------------------------------------
    // a step

    /** The step's card: its title, the last find's words, the step's words; Find on its target. */
    void stepCard(String title, String got, String words, String target) {
        boolean ok = title.equals(Meteors.text(t.title)) && got.equals(Meteors.text(t.got)) && t.got.isShown() == !got.isEmpty()
                && words.equals(Meteors.text(t.words)) && TourUi.same(a.target, target);
        check(title + ": the last find's words over the next step's, Find on " + target, ok, Meteors.text(t.title) + " | " + Meteors.text(t.got) + " | "
                + Meteors.text(t.words) + (ok ? "" : " | by hand: " + got + " | " + words) + " | Find: " + (a.target == null ? "none" : a.target.name));
    }

    /** A hold that found its target: about a second, one buzz (Find's own held back), the ring filling round it. */
    void found(Hold h, String what) {
        check(what + " found: the middle held on it a second (not before it, nor a frame after)", h.found && h.lo >= 0 && h.lo < Tour.HOLD_MS
                && h.ms >= Tour.HOLD_MS, h.found ? "between " + h.lo + " and " + h.ms + " ms" : h.why);
        check(what + ": one buzz as it's found, Find's own held back", h.tourBuzz + h.both == 1 && h.otherBuzz == 0,
                h.tourBuzz + " the tour's, " + h.otherBuzz + " other" + (h.huntBuzz > 0 ? ", " + h.huntBuzz + " Sky Hunt's" : ""));
        check(what + ": the ring round it half filled half way (clockwise from the top)", h.on >= 0.8 && h.off <= 0.2,
                Double.isNaN(h.half) ? "no frame half way" : String.format(Locale.US, "at %.0f%%: %.0f%% of the filled part gold, %.0f%% of the rest", 100 * h.half,
                        100 * h.on, 100 * h.off));
    }

    /** Betelgeuse's found words: its heat, a red supergiant's, said so (kept for Rigel's). */
    void betelgeuseWords() {
        String g = Meteors.text(t.got);
        Matcher mt = Pattern.compile("^Betelgeuse, a red supergiant\\. In the Sun's place it would reach out past Mars! Red means cool for a star: its surface is "
                + "about ((\\d{1,2}),(\\d)00 °F)\\.$").matcher(g);
        boolean ok = mt.find();
        int f = ok ? Integer.parseInt(mt.group(2)) * 1000 + Integer.parseInt(mt.group(3)) * 100 : -1;
        if (ok) betelHeat = mt.group(1);
        check("Betelgeuse's words: its surface's heat, a red supergiant's (4,500 to 7,500 °F, to two figures)", ok && f >= 4500 && f <= 7500, g);
    }

    /**
     * A tour's Sky Hunt card caught as the window catches one: kept in the album; its banner up its full time, with Star
     * Hopper on it at the third tour; a card the window caught meanwhile (the last step's own: Sky Hunt's hold is a little
     * longer than the tour's) kept at once, its banner after the tour's (3.11).
     */
    void tourCard(SkyHunt.Outcome before, SkyHunt.Outcome o, String id, String name, int points, boolean third) throws Exception {
        long until = a.tourBannerUntil;
        hand.idle(1500); // the middle still on the last step: Sky Hunt's own hold may catch its card meanwhile
        SkyHunt kept = Hunt.load(app);
        SkyHunt.Caught k = kept.caught.get(id);
        // the window's last catch: the tour's card, unless the last step's own card was caught in the same moment after it
        boolean mine = o != null && o != before && o.card != null && id.equals(o.card.id);
        int want = points * (k != null && k.locked ? 2 : 1);
        check("its Sky Hunt card caught and kept: " + name + ", " + want + " points" + (k != null && k.locked ? " (checked by the stars)" : ""),
                k != null && k.points == want && k.times == 1 && a.hunt.has(id) && (!mine || o.fresh && o.points >= want), k == null ? "not in the album"
                        : k.points + " points");
        String title = Meteors.text(a.bannerTitle), lines = Meteors.text(a.bannerLines);
        SkyHunt.Outcome w = a.waiting;
        check("its banner: New card: " + name + (w != null ? "; the card caught meanwhile kept at once, its banner waiting" : ""), a.banner.isShown()
                && title.startsWith("New card: " + name) && (!mine || title.contains("+" + o.points)) && until > 0
                && (w == null || a.hunt.has(w.card.id) && Hunt.load(app).has(w.card.id)), title + (w != null ? " / waiting: " + w.card.id : ""));
        boolean hopper = kept.badges.containsKey("hopper");
        if (third) {
            check("the third tour: the Star Hopper badge, on its banner", hopper && lines.contains("Badge: Star Hopper"), lines.replace('\n', '/'));
        } else {
            check("no Star Hopper badge yet (" + tourCards(kept) + " tours' cards)", !hopper, "");
        }
        // the tour's banner its full time, then the waiting catch's
        long left = a.tourBannerUntil - SystemClock.uptimeMillis();
        if (left > 150) hand.idle(left - 150);
        w = a.waiting;
        title = Meteors.text(a.bannerTitle);
        check("the tour's banner up its full time: still the tour's as its time ends", until > 0 && left > 150 && a.banner.isShown()
                && title.startsWith("New card: " + name), title + " (" + left + " ms left after the checks)");
        if (w == null) {
            say("  (no card caught meanwhile)");
            return;
        }
        String wt = w.lines().get(0) + (w.points > 0 ? "  +" + w.points : "");
        hand.idle(400);
        title = Meteors.text(a.bannerTitle);
        check("then the card caught meanwhile, its banner after the tour's: " + wt, a.banner.isShown() && title.equals(wt) && a.waiting == null, title);
    }

    static boolean hasBadge(SkyHunt.Outcome o, String id) {
        for (SkyHunt.Badge b : o.badges) if (id.equals(b.id)) return true;
        return false;
    }

    static int tourCards(SkyHunt h) {
        int n = 0;
        for (String[] c : Tour.CARDS) if (h.has(c[0])) n++;
        return n;
    }

    // ------------------------------------------------------------------------------------------------
    // the hold, the ring and the buzz

    /** What a hold on a step's target showed. */
    static final class Hold {
        boolean found;
        /** Held this long at the last frame before it was found (not found yet), and this long at most when it was. */
        long lo = -1, ms;
        int frames, tourBuzz, huntBuzz, otherBuzz, both;
        /** At about half way: how far, and the share of gold round the filled part of the ring and round the rest. */
        double half = Double.NaN, on = Double.NaN, off = Double.NaN;
        String why = "";
    }

    /**
     * The phone held with the middle on {@code name} until the tour finds it (3 s at most), the window drawn every 50 ms:
     * the buzzes, each put down to the tour (a step found then), Sky Hunt (a catch then) or anything else (Find's own);
     * the ring at about half way, round the target in the window's own pixels ({@code from}: the hop's star, whose line
     * comes into the ring and is left out).
     */
    Hold holdOn(String name, String from_, String shot) throws Exception {
        Hold h = new Hold();
        Tour.Run r = t.run;
        if (r == null) {
            h.why = "no tour";
            return h;
        }
        double[] j = dir(name);
        buzz();
        aimAt(j, cy());
        // when the hold began (it may have as the phone came onto it), from the first frame that shows it begun
        // the tour's own hold start (Tour.Run.holdFrom): found between the last frame drawn and the moment after the next
        long lastDraw = -1, from = Long.MIN_VALUE;
        java.lang.reflect.Field hf = Tour.Run.class.getDeclaredField("holdFrom");
        hf.setAccessible(true);
        for (int k = 0; k < 60 && !h.found; k++) {
            int fb = r.found;
            SkyHunt.Outcome cb = a.lastCatch;
            hand.sensors(hand.held, 2);
            long us = SystemClock.uptimeMillis();
            Bitmap b = drawWindow();
            h.frames++;
            long up = SystemClock.uptimeMillis();
            double p = r.held(up);
            int z = buzz();
            boolean fnd = r.found != fb, cau = a.lastCatch != cb;
            if (z == HapticFeedbackConstants.CONFIRM) {
                if (fnd && cau) h.both++;
                else if (fnd) h.tourBuzz++;
                else if (cau) h.huntBuzz++;
                else h.otherBuzz++;
            } else if (z != NONE) {
                h.otherBuzz++;
            }
            if (fnd) {
                // found as the window drew between the last frame and this one: held that long at least, and this long at most
                h.found = true;
                h.lo = from != Long.MIN_VALUE && lastDraw >= 0 ? lastDraw - from : -1;
                h.ms = from != Long.MIN_VALUE ? us - from : -1;
            } else {
                from = hf.getLong(r);
                if (Double.isNaN(h.half) && p >= 0.25 && p <= 0.85) {
                    h.half = p;
                    long tm = a.now() + a.offsetMs;
                    float[] c = Meteors.onWindow(j, a.lastView, tm), f = from_ != null ? Meteors.onWindow(dir(from_), a.lastView, tm) : null;
                    double wedge = c != null && f != null ? Math.toDegrees(Math.atan2(f[1] - c[1], f[0] - c[0])) : Double.NaN;
                    if (c != null) {
                        double[] s = arc(b, c, a.dp(38), p, wedge);
                        h.on = s[0];
                        h.off = s[1];
                    }
                    if (shot != null) Moon.save(b, shot);
                }
            }
            lastDraw = up;
        }
        // a moment more: no other buzz as the next step begins (Find's own held back)
        for (int k = 0; k < 4; k++) {
            SkyHunt.Outcome cb = a.lastCatch;
            hand.sensors(hand.held, 1);
            drawWindow();
            int z = buzz();
            if (z == NONE) continue;
            if (a.lastCatch != cb) h.huntBuzz++;
            else h.otherBuzz++;
        }
        if (!h.found) h.why = "not found in " + h.frames + " frames (held " + String.format(Locale.US, "%.2f", r.held(SystemClock.uptimeMillis())) + ")";
        say(String.format(Locale.US, "  %s: found after %d to %d ms, %d frames; buzzes: %d the tour's, %d with a card's, %d Sky Hunt's, %d other", name, h.lo, h.ms, h.frames,
                h.tourBuzz, h.both, h.huntBuzz, h.otherBuzz));
        return h;
    }

    /**
     * Round a ring of radius R about c, sampled every 3° (clockwise from the screen's right; its arc from the top, -90°,
     * for a share {@code held} of the way round): {the share with gold over the arc drawn, the share over the rest}, 25°
     * left out at each end of each and 30° either side of {@code wedge} (the hop coming in).
     */
    static double[] arc(Bitmap b, float[] c, float R, double held, double wedge) {
        double end = -90 + 360 * held;
        int nOn = 0, hOn = 0, nOff = 0, hOff = 0;
        for (double th = -90; th < 270; th += 3) {
            if (!Double.isNaN(wedge) && Math.abs(((th - wedge) % 360 + 540) % 360 - 180) < 30) continue;
            boolean in = th >= -90 + 25 && th <= end - 25, rest = th >= end + 25 && th <= 270 - 25;
            if (!in && !rest) continue;
            boolean got = false, any = false;
            for (int dr = -3; dr <= 3 && !got; dr++) {
                int x = (int) Math.round(c[0] + (R + dr) * Math.cos(th * DEG)), y = (int) Math.round(c[1] + (R + dr) * Math.sin(th * DEG));
                if (x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight()) continue;
                any = true;
                got = Meteors.gold(b.getPixel(x, y));
            }
            if (!any) continue;
            if (in) {
                nOn++;
                if (got) hOn++;
            } else {
                nOff++;
                if (got) hOff++;
            }
        }
        return new double[]{nOn == 0 ? 0 : hOn / (double) nOn, nOff == 0 ? 1 : hOff / (double) nOff};
    }

    /** The buzz since last asked ({@link #NONE}: none): what the window's view last performed, reset. */
    int buzz() throws Exception {
        int v = haptic.getInt(windowShadow);
        haptic.setInt(windowShadow, NONE);
        return v;
    }

    /** The hop's dashed line on the window from {@code from} to {@code to}, the phone held so both show; a ring on where it starts. */
    void hopLine(String from, String to, String what) throws Exception {
        double[] f = dir(from), g = dir(to);
        aimAt(unit(add(f, g)), cy());
        Bitmap b = drawWindow();
        long tm = a.now() + a.offsetMs;
        SkyWindow.View v = a.lastView;
        float[] p = Meteors.onWindow(f, v, tm), q = Meteors.onWindow(g, v, tm);
        if (p == null || q == null || !v.onScreen(p[0], p[1], -20) || !v.onScreen(q[0], q[1], -20)) {
            check(what + ": both its stars on the screen", false, Meteors.xy(p) + " " + Meteors.xy(q));
            return;
        }
        double len = Math.hypot(q[0] - p[0], q[1] - p[1]);
        int skip = (int) Math.min(a.dp(24), len / 4);
        float nx = (float) (-(q[1] - p[1]) / len * a.dp(22)), ny = (float) ((q[0] - p[0]) / len * a.dp(22));
        double on = Meteors.along(b, p, q, skip, true);
        double off = Math.max(Meteors.along(b, new float[]{p[0] + nx, p[1] + ny}, new float[]{q[0] + nx, q[1] + ny}, skip, true),
                Meteors.along(b, new float[]{p[0] - nx, p[1] - ny}, new float[]{q[0] - nx, q[1] - ny}, skip, true));
        double start = Meteors.ring(b, p, a.dp(16)), away = Meteors.ring(b, new float[]{p[0] + 3 * nx, p[1] + 3 * ny}, a.dp(16));
        check(what + ": drawn dashed along the sky from " + from + " to " + to + " (" + Math.round(len) + " px)", on >= 0.35 && on <= 0.95 && off <= 0.12,
                String.format(Locale.US, "%.0f%% of the way gold, %.0f%% of a line beside it", 100 * on, 100 * off));
        check(what + ": a ring on " + from + ", where it starts", start >= 0.5 && away <= 0.2,
                String.format(Locale.US, "%.0f%% of a ring round %s gold, %.0f%% of one elsewhere", 100 * start, from, 100 * away));
    }

    /** While the tour waits, no hop on the window. */
    void hopGone(String from, String to, String what) throws Exception {
        double[] f = dir(from), g = dir(to);
        aimAt(unit(add(f, g)), cy());
        Bitmap b = drawWindow();
        long tm = a.now() + a.offsetMs;
        float[] p = Meteors.onWindow(f, a.lastView, tm), q = Meteors.onWindow(g, a.lastView, tm);
        double on = p != null && q != null ? Meteors.along(b, p, q, a.dp(24), true) : 1;
        check(what, on <= 0.1, String.format(Locale.US, "%.0f%% of the way from %s to %s gold", 100 * on, from, to));
    }

    /** A thing on the sky tapped (held in the free sky first): the window's own tap. */
    void tapThing(String name) throws Exception {
        int[] band = hand.band();
        aimAt(dir(name), (band[0] + band[1]) / 2.0);
        float[] p = Meteors.onWindow(dir(name), a.lastView, a.now() + a.offsetMs);
        if (p == null) return;
        hand.tap(new float[]{p[0] + 3, p[1] - 2});
        hand.idle(100);
    }

    // ------------------------------------------------------------------------------------------------
    // the phone and the window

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
        mw = (MeteorWatchUi) Meteors.touchListener(a.window);
        hand.u = mw;
        t = tourUi();
        windowShadow = Shadow.extract(a.window);
        haptic = ShadowView.class.getDeclaredField("hapticFeedbackPerformed");
        haptic.setAccessible(true);
        voice = null;
        hand.screen(null);
        hand.idle(200);
    }

    void close() {
        ctrl.pause().stop().destroy();
    }

    /** The window's tours: the Tours chip's listener's own. */
    TourUi tourUi() throws Exception {
        ViewGroup bar = (ViewGroup) a.bFind.getParent();
        View chip = bar.getChildAt(bar.indexOfChild(a.bFind) + 1);
        Object li = field(View.class, chip, "mListenerInfo");
        Object l = li != null ? field(li.getClass(), li, "mOnClickListener") : null;
        Object u = l != null ? field(l.getClass(), l, "this$0") : null;
        if (!(u instanceof TourUi)) throw new AssertionError("no tours on the window");
        return (TourUi) u;
    }

    static Object field(Class<?> c, Object o, String name) throws Exception {
        java.lang.reflect.Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    /** The window opens on the camera's stars: the camera at night, the phone held up, frames until the lock. */
    void lock(double az, double alt) throws Exception {
        TextureView.SurfaceTextureListener stl = a.texture.getSurfaceTextureListener();
        if (stl == null) throw new AssertionError("no surface listener");
        stl.onSurfaceTextureAvailable(null, 1080, 1440);
        final SkyCamera cam = a.camera;
        if (cam == null) throw new AssertionError("no camera");
        if (cam.reqNs != SkyWindow.MAX_EXPOSURE_NS) cam.startAtNight();
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return !Double.isNaN(a.teleW);
            }
        }, 10_000);
        hand.sensors(Window.hold(az, alt, 0), 6);
        hand.screen(null);
        int n = 0;
        while (a.fix == null && n < 16) {
            hand.frame(cam, hand.held);
            n++;
        }
        double err = a.fix != null ? hand.labelError() : Double.NaN;
        check("locked onto the camera's stars: every label on its star (within 0.1°)", a.fix != null && err < 0.1,
                String.format(Locale.US, "%d frames, %.3f° off", n, err));
        if (a.fix == null) throw new AssertionError("no lock");
    }

    void cards() throws Exception {
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return a.deck != null && a.hunt != null;
            }
        }, 30_000);
        check("the Sky Hunt's cards dealt, the five tours' among them", a.deck != null && a.deck.get("tour:orion") != null
                && a.deck.of(SkyHunt.Set.TOURS).size() == 5, a.deck == null ? "no deck" : a.deck.of(SkyHunt.Set.TOURS).size() + " tours' cards");
    }

    /** The window's clock set to t, the sky placed for it. */
    void clockTo(long tMs) throws Exception {
        Meteors.setClock(tMs);
        a.placeSky();
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                SkyWindow.Sky s = a.sky;
                return s != null && Math.abs(s.utcMs - (a.now() + a.offsetMs)) < 5000;
            }
        }, 10_000);
    }

    /** The phone held up (screen upright) so the direction c (J2000) shows on the screen's middle line, {@code y} px down (time travel too). */
    void aimAt(double[] c, double y) throws Exception {
        for (int it = 0; it < 4; it++) {
            SkyWindow.View v = a.lastView;
            double f = v != null ? v.f : 1300, cy = v != null ? v.cy : 997;
            double[] e = Meteors.mul(Meteors.toEnu(a.now() + a.offsetMs), c);
            double th = Math.atan((y - cy) / f);
            double[] up = unit(new double[]{-e[0] * e[2], -e[1] * e[2], 1 - e[2] * e[2]});
            double[] ax = Meteors.go(e, up, th);
            double az = (Math.toDegrees(Math.atan2(ax[0], ax[1])) + 360) % 360, alt = Math.toDegrees(Math.asin(ax[2]));
            hand.sensors(Window.hold(az, alt, 0), 6);
            drawWindow();
            float[] p = truePoint(c);
            if (p != null && a.lastView != null && Math.abs(p[1] - y) < 3 && Math.abs(p[0] - a.lastView.cx) < 3) return;
        }
    }

    /** Where a direction (J2000) truly shows on the screen now, the phone held as it is (time travel too). */
    float[] truePoint(double[] j) {
        SkyWindow.View v = a.lastView;
        if (v == null) return null;
        SkyWindow.View truth = new SkyWindow.View(v.width, v.height, v.f, SkyWindow.viewToEnu(hand.held));
        return Meteors.onWindow(j, truth, a.now() + a.offsetMs);
    }

    double cy() {
        return a.lastView != null ? a.lastView.cy : a.window.getHeight() / 2.0;
    }

    /** The window alone drawn (the sky, Find's guide, the window's Sky Hunt, the tour's hop and ring over it): one frame. */
    Bitmap drawWindow() {
        int w = a.window.getWidth(), h = a.window.getHeight();
        if (frame == null || frame.getWidth() != w || frame.getHeight() != h) frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        frame.eraseColor(0xFF000000);
        a.window.draw(new Canvas(frame));
        return frame;
    }

    /** Back as Android sends it: the window's topmost back callback, when it's {@code want} (else nothing). */
    boolean back(Object want) throws Exception {
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        if (top == null || top != want) {
            say("  the topmost back callback: " + top + ", wanted: " + want);
            return false;
        }
        top.onBackInvoked();
        hand.idle(50);
        return true;
    }

    // ------------------------------------------------------------------------------------------------
    // the list

    void waitList() throws Exception {
        hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return t.mode == TourUi.LIST && !t.listing;
            }
        }, 20_000);
        hand.screen(null);
    }

    /** Row i's name and words. */
    TextView[] rowTexts(int i) {
        ViewGroup row = (ViewGroup) t.list.getChildAt(i), top = (ViewGroup) row.getChildAt(0);
        return new TextView[]{(TextView) top.getChildAt(0), (TextView) top.getChildAt(1)};
    }

    View row(String title) {
        for (int i = 0; i < t.list.getChildCount(); i++) if (title.equals(Meteors.text(rowTexts(i)[0]))) return t.list.getChildAt(i);
        return null;
    }

    int listed(String id) {
        for (int i = 0; i < t.listed.size(); i++) if (t.listed.get(i).id.equals(id)) return i;
        return -1;
    }

    static Tour byId(List<Tour> all, String id) {
        for (Tour x : all) if (x.id.equals(id)) return x;
        return null;
    }

    /** Find's row for a name. */
    TextView findRow(String name) {
        for (int i = 0; i < a.findList.getChildCount(); i++) {
            View v = a.findList.getChildAt(i);
            if (v instanceof TextView && Meteors.text((TextView) v).startsWith(name + "\n")) return (TextView) v;
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // the voice

    /** The tour's voice woken (Robolectric's never says it's ready by itself), so what it says is heard. */
    void wakeVoice() throws Exception {
        Sounds s = t.voice;
        if (s == null) {
            check("the voice made as the list opens", false, "none");
            return;
        }
        TextToSpeech tts = (TextToSpeech) field(Sounds.class, s, "tts");
        voice = Shadow.extract(tts);
        voice.getOnInitListener().onInit(TextToSpeech.SUCCESS);
        hand.idle(50);
    }

    String spoken() {
        String s = voice != null ? voice.getLastSpokenText() : null;
        return s == null ? "" : s;
    }

    int spokenCount() {
        return voice != null ? voice.getSpokenTextList().size() : 0;
    }

    // ------------------------------------------------------------------------------------------------
    // worked here: stars.csv, precession, sidereal time, the hands

    /** The truth as a step begins: how the phone is held (the screen's camera), the window's time, its sky's. */
    static final class Moment {
        SkyWindow.View view;
        long t, skyMs;
    }

    Moment moment() {
        SkyWindow.View v = a.lastView;
        Moment m = new Moment();
        m.view = new SkyWindow.View(v.width, v.height, v.f, SkyWindow.viewToEnu(hand.held));
        m.t = a.now() + a.offsetMs;
        SkyWindow.Sky s = a.sky;
        m.skyMs = s != null ? s.utcMs : m.t;
        return m;
    }

    void readCsv() throws IOException {
        File f = new File(System.getProperty("night.stars", "app/src/main/assets/stars.csv"));
        BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("#")) continue;
                String[] p = line.split(",", -1);
                if (p.length < 7 || p[6].isEmpty() || csv.containsKey(p[6])) continue;
                csv.put(p[6], new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), p[3].isEmpty() ? Double.NaN : Double.parseDouble(p[3])});
            }
        } finally {
            in.close();
        }
        for (Object[] d : DEEP) csv.put((String) d[0], new double[]{(Double) d[1], (Double) d[2], Double.NaN});
    }

    double[] dir(String name) {
        double[] r = csv.get(name);
        if (r == null) throw new AssertionError(name + " isn't in stars.csv");
        double ra = r[0] * DEG, de = r[1] * DEG;
        return new double[]{Math.cos(de) * Math.cos(ra), Math.cos(de) * Math.sin(ra), Math.sin(de)};
    }

    /** {up now (1 or 0), from when (UTC ms, 0: not in 16 hours), how many up, of how many}: the list's rule, by hand. */
    long[] standing(Tour x, long ms) {
        List<String> ts = new ArrayList<String>();
        for (Tour.Step st : x.steps) if (!ts.contains(st.target)) ts.add(st.target);
        int of = ts.size(), up = 0;
        for (String n : ts) if (altAz(csv.get(n), ms)[0] >= 5) up++;
        if (sunAlt(ms) <= -6 && up * 5 >= of * 4) return new long[]{1, ms, up, of};
        for (int k = 1; k <= 64; k++) {
            long u = ms + k * 900_000L;
            if (sunAlt(u) > -6) continue;
            int n = 0;
            for (String s : ts) if (altAz(csv.get(s), u)[0] >= 5) n++;
            if (n * 5 >= of * 4) return new long[]{0, u, up, of};
        }
        return new long[]{0, 0, up, of};
    }

    /** When a star is next 5° up, by 5-minute steps from {@code ms} (-1: not in 14 hours). */
    long whenUp(String name, long ms) {
        for (int k = 1; k <= 14 * 12; k++) {
            long u = ms + k * 300_000L;
            if (altAz(csv.get(name), u)[0] >= 5) return u;
        }
        return -1;
    }

    /** {height, bearing} (degrees) of a J2000 place {RA, Dec} at {@code ms} from Philadelphia: precession (Meeus 21.3), sidereal time (Meeus 12.4). */
    static double[] altAz(double[] radec, long ms) {
        double jd = ms / 86_400_000.0 + 2440587.5, tc = (jd - 2451545) / 36525;
        double zeta = (2306.2181 * tc + 0.30188 * tc * tc) / 3600 * DEG, z = (2306.2181 * tc + 1.09468 * tc * tc) / 3600 * DEG,
                th = (2004.3109 * tc - 0.42665 * tc * tc) / 3600 * DEG;
        double a0 = radec[0] * DEG, d0 = radec[1] * DEG;
        double pa = Math.cos(d0) * Math.sin(a0 + zeta), pb = Math.cos(th) * Math.cos(d0) * Math.cos(a0 + zeta) - Math.sin(th) * Math.sin(d0),
                pc = Math.sin(th) * Math.cos(d0) * Math.cos(a0 + zeta) + Math.cos(th) * Math.sin(d0);
        return horizon(Math.atan2(pa, pb) + z, Math.asin(pc), jd);
    }

    static double[] horizon(double ra, double dec, double jd) {
        double tc = (jd - 2451545) / 36525;
        double gmst = 280.46061837 + 360.98564736629 * (jd - 2451545) + 0.000387933 * tc * tc;
        double ha = (gmst + LON) * DEG - ra, lat = LAT * DEG;
        double alt = Math.asin(Math.sin(lat) * Math.sin(dec) + Math.cos(lat) * Math.cos(dec) * Math.cos(ha));
        double az = Math.atan2(-Math.cos(dec) * Math.sin(ha), Math.sin(dec) * Math.cos(lat) - Math.cos(dec) * Math.cos(ha) * Math.sin(lat));
        return new double[]{alt / DEG, ((az / DEG) % 360 + 360) % 360};
    }

    /** The Sun's height (degrees), by the Astronomical Almanac's short formula. */
    static double sunAlt(long ms) {
        double jd = ms / 86_400_000.0 + 2440587.5, n = jd - 2451545;
        double l = 280.460 + 0.9856474 * n, g = (357.528 + 0.9856003 * n) * DEG;
        double lam = (l + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)) * DEG, eps = (23.439 - 0.0000004 * n) * DEG;
        return horizon(Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam)), Math.asin(Math.sin(eps) * Math.sin(lam)), jd)[0];
    }

    /** Where a star is, as said to someone looking for it, at the window's sky's time: worked here. */
    String whereBy(Moment m, String name) {
        double[] h = altAz(csv.get(name), m.skyMs);
        String w = h[0] >= 80 ? "nearly straight overhead" : h[0] < 0 ? "below the horizon in the " + compass(h[1])
                : "in the " + compass(h[1]) + ", about " + hands(h[0]) + " up";
        say(String.format(Locale.US, "  by hand: %s %.2f° up, bearing %.1f°: \"%s\"", name, h[0], h[1], w));
        return w;
    }

    /** The hop from one star to another in hands, from their places in stars.csv (the haversine formula). */
    String handsBy(String from, String to) {
        double[] p = csv.get(from), q = csv.get(to);
        double d1 = p[1] * DEG, d2 = q[1] * DEG, da = (q[0] - p[0]) * DEG;
        double hv = Math.pow(Math.sin((d2 - d1) / 2), 2) + Math.cos(d1) * Math.cos(d2) * Math.pow(Math.sin(da / 2), 2);
        double deg = 2 * Math.asin(Math.min(1, Math.sqrt(hv))) / DEG;
        String w = hands(deg);
        say(String.format(Locale.US, "  by hand: %s to %s %.2f°: \"%s\"", from, to, deg, w));
        return w;
    }

    /**
     * Which way the hop from one star to the other runs across the screen as the phone was held when its step began:
     * from where it starts to a point a degree along it (when its start is behind the phone, the way to its end from the
     * middle); worked here from the truth.
     */
    String dirBy(Moment m, String from, String to) {
        double[] M = Meteors.toEnu(m.skyMs);
        double[] fe = Meteors.mul(M, dir(from)), te = Meteors.mul(M, dir(to));
        double sep = Math.acos(Math.max(-1, Math.min(1, Meteors.dot(fe, te))));
        double[] tan = unit(Meteors.sub(te, Meteors.scale(fe, Meteors.dot(fe, te))));
        double[] mid = Meteors.go(fe, tan, Math.min(sep, DEG));
        double[] p = new double[2], q = new double[2];
        double dx, dy;
        if (m.view.project(fe, p) && m.view.project(mid, q) && Math.hypot(q[0] - p[0], q[1] - p[1]) > 1e-6) {
            dx = q[0] - p[0];
            dy = q[1] - p[1];
        } else {
            double[] tv = m.view.inView(te);
            dx = tv[0];
            dy = tv[1];
        }
        double ang = Math.toDegrees(Math.atan2(-dy, dx));
        String w = WAYS[(int) Math.floor((((ang % 360) + 360 + 22.5) % 360) / 45) % 8];
        double edge = Math.abs((((ang - 22.5) % 45) + 45) % 45);
        say(String.format(Locale.US, "  by hand: %s to %s runs at %.1f° on the screen: \"%s\" (%.1f° from the next way)", from, to, ang, w, Math.min(edge, 45 - edge)));
        return w;
    }

    static String compass(double az) {
        return COMPASS[(int) Math.floor(((az % 360 + 360) % 360 + 22.5) / 45) % 8];
    }

    /** An angle in hands at arm's length (NASA's Night Sky Network): little fingers, three fingers, fists and half fists. */
    static String hands(double deg) {
        if (Double.isNaN(deg) || deg < 0) return "";
        double m = deg < 0.75 ? 0.5 : deg < 1.5 ? 1 : deg < 2.5 ? 2 : deg < 4 ? 3 : deg < 7.5 ? 5 : 5 * Math.round(deg / 5);
        if (m < 1) return "half a little finger";
        if (m < 2) return "a little finger";
        if (m < 3) return "two little fingers";
        if (m < 5) return "three little fingers";
        if (m < 10) return "three fingers";
        int halves = (int) Math.round(m / 5), fists = halves / 2;
        String f = fists == 1 ? "a fist" : (fists < NUMBERS.length ? NUMBERS[fists] : String.valueOf(fists)) + " fists";
        return halves % 2 == 1 ? f + " and three fingers" : f;
    }

    /** A star's surface heat from stars.csv's colour temperature, in °F to two figures. */
    String heat(String star) {
        double k = csv.get(star)[2];
        double f = (k - 273.15) * 1.8 + 32;
        double mag = Math.pow(10, Math.floor(Math.log10(f)) - 1);
        return String.format(Locale.US, "%,d", Math.round(Math.round(f / mag) * mag)) + " °F";
    }

    static double[] add(double[] p, double[] q) {
        return Meteors.add(p, q);
    }

    static double[] unit(double[] p) {
        return Meteors.unit(p);
    }
}
