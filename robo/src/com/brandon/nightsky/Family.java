package com.brandon.nightsky;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.brandon.nightsky.processing.SkyHunt;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Family Hunt (3.10) end to end on the simulated Pixel 10 Pro XL: the Hunt tab's hunters and This week, and the Sky
 * tab's whose-turn chip, picker and "Both saw it?" on a catch's banner, over hunter 1's album as Sky Hunt 3.9 left it.
 * The family's clock ({@code Hunters.robotAheadMs}) runs in January 2031, so its weeks turn whatever the day the robot
 * runs; the Sky Window is the Tours robot's (Philadelphia, 11:30 PM on 13 December 2026, locked onto the camera's stars).
 * <p>
 * The Hunt tab: "Add a second hunter?" the first time, "Not now" changing nothing (a small link left for later), the
 * family begun (Dad's album the one there, Sam's new and empty), hunters added up to four in their colours (the fifth
 * refused), one renamed and recoloured, one removed with its album and snapshots (keeping it first; hunter 1 can't be),
 * the chips switching whose turn it is. The Sky tab: the chip in the hunter's colour with their points, the picker,
 * a catch going to whoever's hunting, "Saw it too? ✓ Sam ✓ Granny" giving Sam the same card at Sam's own points (the
 * other offer gone after 8 s). This week: the bars, "Dead heat!", the star, the family goal of 10 met by a catch (+100
 * each, the week's patch), the week turning on Monday's night (the goal two more than last week's catches, last week's
 * star), the goal met four weeks (two of them kept as the app keeps them) and the Sky Team badge. Every album kept apart
 * across leaving and coming back; the 3.9 album card for card at the end. Sums by hand.
 * <p>
 * Usage: robo/run.sh Family
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w448dp-h997dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Family {
    static final TimeZone ET = Meteors.ET;
    static final int[] C = com.brandon.nightsky.processing.Family.COLOURS;
    /** An album as Sky Hunt 3.9 wrote it (version 1), as the sim's FamilyTest has it: what hunter 1 starts with. */
    static final String V1 = "{\"v\":1,\"points\":445,\"streak\":2,\"best\":3,\"streakNight\":\"2026-12-04\",\"locked\":4,\"night\":\"2026-12-05\","
            + "\"cards\":[{\"id\":\"planet:Jupiter\",\"first\":1796100000000,\"last\":1796360000000,\"times\":3,\"pts\":50,\"lock\":true,"
            + "\"snap\":\"planet_jupiter.jpg\"},{\"id\":\"moon\",\"first\":1796101000000,\"last\":1796101000000,\"times\":1,\"pts\":20,"
            + "\"lock\":false,\"snap\":\"moon.jpg\"},{\"id\":\"phase:waxing-gibbous\",\"first\":1796101000000,\"last\":1796101000000,\"times\":1,"
            + "\"pts\":20,\"lock\":false,\"snap\":\"phase_waxing_gibbous.jpg\"},{\"id\":\"con:Ori\",\"first\":1796190000000,\"last\":1796190000000,"
            + "\"times\":1,\"pts\":20,\"lock\":true,\"snap\":\"con_ori.jpg\"},{\"id\":\"day:sundog\",\"first\":1796230000000,"
            + "\"last\":1796230000000,\"times\":1,\"pts\":50,\"lock\":false,\"snap\":\"day_sundog.jpg\"}],"
            + "\"missions\":[{\"id\":\"con:Cas\",\"words\":\"Find Cassiopeia, the Queen\",\"level\":0,\"pts\":50,\"done\":true,\"at\":1796360000000},"
            + "{\"id\":\"planet:Saturn\",\"words\":\"Catch Saturn, the ringed planet\",\"level\":1,\"pts\":75,\"done\":false,\"at\":0},"
            + "{\"id\":\"planet:Uranus\",\"words\":\"Catch Uranus, the planet tipped on its side\",\"level\":2,\"pts\":100,\"done\":false,\"at\":0}],"
            + "\"badges\":[{\"id\":\"first\",\"at\":1796100000000},{\"id\":\"locked\",\"at\":1796360000000}]}";
    static final String[] V1_SNAPS = {"planet_jupiter.jpg", "moon.jpg", "phase_waxing_gibbous.jpg", "con_ori.jpg", "day_sundog.jpg"};
    /** The family's weeks, by hand: each named by its Monday (1 January 2031 is a Wednesday). */
    static final String W1 = "2031-01-06", W2 = "2031-01-13", W3 = "2031-01-20", W4 = "2031-01-27";

    static int failed, passed;
    static File out;
    static Application app;
    /** The Sky tab, as the Tours robot holds it: the window, its lock, the phone aimed, a frame drawn. */
    final Tours sky = new Tours();
    ActivityController<SkyHuntActivity> hctrl;
    SkyHuntActivity hs;
    SkyHunt.Deck deck;
    SkyHunt v1;
    final Map<String, byte[]> v1Bytes = new HashMap<String, byte[]>();
    /** The constellations' cards for the catches of the nights the robot doesn't hunt (Orion and Taurus left out). */
    final List<SkyHunt.Card> cons = new ArrayList<SkyHunt.Card>();
    /** By hand: each hunter's points in all (by number), and each week's {family catches, hunter 1's, 2's, 3's, 4's points}. */
    final int[] total = new int[5];
    final Map<String, int[]> wk = new HashMap<String, int[]>();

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
    public void family() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "family");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Tours.app = app;
        Tours.out = out;
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION);
        Locator.Place place = new Locator.Place();
        place.latDeg = Meteors.LAT;
        place.lonDeg = Meteors.LON;
        place.altM = 20;
        place.accuracyM = 8;
        place.timeMs = System.currentTimeMillis() - 5 * 60_000L;
        place.source = "gps";
        new Prefs(app).savePlace(place);
        sky.phone();
        FakeMediaStore.install(new File(out, "media"));
        sky.readCsv();
        try {
            album39();
            huntTabAlone();
            hunters();
            skyTab();
            weeks();
            last();
        } finally {
            Hunters.robotAheadMs = 0;
            SkyWindowActivity.robotAheadMs = 0;
        }
        int f = failed + Tours.failed, p = passed + Tours.passed;
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", f, p, (System.currentTimeMillis() - started) / 1000.0));
        if (f == 0) say("ALL PASS");
        if (f > 0) throw new AssertionError(f + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the album 3.9 left, and the Hunt tab with one hunter

    void album39() throws Exception {
        prefs().edit().putString("hunt", V1).commit();
        v1 = SkyHunt.fromJson(V1);
        for (String n : V1_SNAPS) {
            Bitmap b = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFF000000 | n.hashCode());
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 90, bo);
            File fl = Hunt.snapFile(app, n);
            //noinspection ResultOfMethodCallIgnored
            fl.getParentFile().mkdirs();
            FileOutputStream fo = new FileOutputStream(fl);
            fo.write(bo.toByteArray());
            fo.close();
            v1Bytes.put(n, bo.toByteArray());
        }
        total[1] = 445;
        deck = Hunt.deck(app);
        if (deck == null) throw new AssertionError("no deck");
        for (SkyHunt.Card c : deck.of(SkyHunt.Set.CONSTELLATIONS)) if (!c.id.equals("con:Ori") && !c.id.equals("con:Tau")) cons.add(c);
        Collections.sort(cons, new Comparator<SkyHunt.Card>() {
            @Override
            public int compare(SkyHunt.Card x, SkyHunt.Card y) {
                return x.id.compareTo(y.id);
            }
        });
        // the family's clock: Monday 6 January 2031, 9 PM, the first night of week 1
        familyAt(jan(6, 21, 0));
    }

    void huntTabAlone() throws Exception {
        say("== the Hunt tab, one hunter (3.9's album)");
        huntTab();
        View ask = tag(FamilyViews.ASK);
        check("the first time: \"Add a second hunter?\", what a family gets, Add a hunter and Not now", ask != null && ask.isShown()
                && texts(ask).startsWith("Add a second hunter? | Two of you on one phone? Each hunter gets their own album, cards and badges, and every week")
                && Meteors.button(ask, "Add a hunter") != null && Meteors.button(ask, "Not now") != null, ask == null ? "none" : texts(ask));
        check("no hunters' chips or This week with one hunter", tag("hunter:1") == null && tag(FamilyViews.WEEK) == null && tag(FamilyViews.LINK) == null, "");
        check("the album shown is 3.9's: 445 points, its five cards caught", hs.hunt.hunter == 1 && hs.hunt.points == 445 && caughtShown(v1),
                hs.hunt.points + " points");
        Window.screenOf(hs, "1_add_a_second_hunter");
        Meteors.button(ask, "Not now").performClick();
        idle(100);
        View link = tag(FamilyViews.LINK);
        com.brandon.nightsky.processing.Family f = Hunters.family(app);
        check("Not now: the question gone, a small link left (\"Hunting with someone? Add a hunter ›\")", tag(FamilyViews.ASK) == null && link != null
                && "Hunting with someone? Add a hunter ›".equals(Meteors.text((TextView) link)), link == null ? "none" : Meteors.text((TextView) link));
        check("and nothing else changed: one hunter, asked, the album as it was", !f.isFamily() && f.asked && f.hunters.size() == 1 && same39(Hunt.load(app, 1)), "");
        huntTab();
        check("left and come back: the link, not the question again", tag(FamilyViews.LINK) != null && tag(FamilyViews.ASK) == null, "");
    }

    // ------------------------------------------------------------------------------------------------
    // the hunters

    void hunters() throws Exception {
        say("== a second hunter, and more");
        ((TextView) tag(FamilyViews.LINK)).performClick();
        idle(50);
        List<EditText> fs = fields(hs.detail);
        check("the link: \"Two hunters\", whose the cards so far are, the new hunter's name", hs.detail != null && fs.size() == 2
                && texts(hs.detail).contains("Two hunters | Whose are the cards so far?") && texts(hs.detail).contains("And the new hunter?")
                && "Your name".contentEquals(fs.get(0).getHint()) && "Their name".contentEquals(fs.get(1).getHint()), hs.detail == null ? "none" : texts(hs.detail));
        if (fs.size() < 2) throw new AssertionError("no names to type");
        fs.get(0).setText("Dad");
        fs.get(1).setText("Sam");
        final Button add = Meteors.button(hs.detail, "Add");
        reload(new Runnable() {
            @Override
            public void run() {
                add.performClick();
            }
        });
        com.brandon.nightsky.processing.Family f = Hunters.family(app);
        check("Add: Dad (the album so far) and Sam, Sam's turn, said so", f.hunters.size() == 2 && "Dad".equals(f.hunter(1).name) && "Sam".equals(f.hunter(2).name)
                && f.active == 2 && "Sam's album is ready: Sam's hunting now. Tap a name to switch.".equals(toast()), toast());
        check("their colours: Dad's the first, Sam's the second", (f.hunter(1).colour | 0xFF000000) == C[0] && (f.hunter(2).colour | 0xFF000000) == C[1], "");
        check("Sam's album new and empty, the one shown", hs.hunt.hunter == 2 && hs.hunt.points == 0 && hs.hunt.caught.isEmpty() && !caughtShown(v1), "");
        check("Dad's album untouched under its 3.9 key", same39(Hunt.load(app, 1)) && prefs().getString("hunt", "").contains("planet:Jupiter"), "");
        chipLook(1, "Dad", false);
        chipLook(2, "Sam", true);
        check("+ for another hunter", tag("hunter:add") instanceof Button && "+".equals(Meteors.text((Button) tag("hunter:add"))), "");
        View w = tag(FamilyViews.WEEK);
        String wt = w == null ? "" : texts(w);
        check("This week: 7 days left on Monday's night, both at 0, no points yet, the family goal 0 of 10 (the first week's), Sky Team 0 of 4",
                wt.startsWith("This week | 7 days left | Dad | 0 | Sam | 0 | No points yet this week: every catch counts | Family goal: 0 of 10 catches together")
                        && wt.contains("Sky Team: 0 of 4 weeks met"), wt);
        Window.screenOf(hs, "2_two_hunters");

        // a third, in a colour picked; a fourth in the first colour free
        addHunter("Mum", C[3]);
        addHunter("Gran", 0);
        f = Hunters.family(app);
        check("Mum in the colour picked, Gran in the first one free (the third), Gran's turn", f.hunters.size() == 4
                && (f.hunter(3).colour | 0xFF000000) == C[3] && (f.hunter(4).colour | 0xFF000000) == C[2] && f.active == 4
                && "Gran's album is ready: Gran's hunting now".equals(toast()), toast());
        check("four hunters: no + left", tag("hunter:add") == null && tag("hunter:4") != null, "");
        FamilyViews.addOne(hs);
        idle(50);
        check("a fifth refused", "Four hunters is the most for one phone".equals(toast()) && hs.detail == null && Hunters.family(app).hunters.size() == 4, toast());

        // Gran renamed and recoloured
        tag("hunter:4").performLongClick();
        idle(50);
        fs = fields(hs.detail);
        check("held: Gran's name and colour to change, and Remove Gran…", hs.detail != null && fs.size() == 1 && "Gran".equals(fs.get(0).getText().toString())
                && Meteors.button(hs.detail, "Save") != null && Meteors.button(hs.detail, "Remove Gran") != null, hs.detail == null ? "none" : texts(hs.detail));
        fs.get(0).setText("Granny");
        swatch(C[4]).performClick();
        Meteors.button(hs.detail, "Save").performClick();
        idle(100);
        f = Hunters.family(app);
        check("Save: Granny, in the colour picked", "Granny".equals(f.hunter(4).name) && (f.hunter(4).colour | 0xFF000000) == C[4] && hs.detail == null, f.hunter(4).name);
        chipLook(4, "Granny", true);

        // hunter 1 can't be removed
        tag("hunter:1").performLongClick();
        idle(50);
        check("held: Dad (hunter 1, the first album) has no Remove", hs.detail != null && Meteors.button(hs.detail, "Save") != null
                && Meteors.button(hs.detail, "Remove") == null, "");
        Meteors.button(hs.detail, "Cancel").performClick();
        idle(50);

        // Mum removed, with her album and snapshots (kept the first time)
        SkyHunt mum = Hunt.load(app, 3);
        SkyHunt.Card mc = cons.get(0);
        mum.caught(deck, mc, jan(3, 21, 0), false, ET, null);
        Hunt.save(app, mum);
        Bitmap sb = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
        String mumSnap = Hunt.keepSnap(app, 3, mc.id, sb);
        File mumDir = Hunt.snapFile(app, "3/");
        check("Mum's album has a card, its snapshot in her own folder", prefs().contains("hunt:3") && mumSnap.startsWith("3/") && new File(mumDir,
                new File(mumSnap).getName()).exists(), mumSnap);
        tag("hunter:3").performLongClick();
        idle(50);
        Meteors.button(hs.detail, "Remove Mum").performClick();
        idle(50);
        check("Remove Mum…: asked once more, what goes with her", hs.detail != null && texts(hs.detail).contains("Remove Mum? | Mum's cards, points, badges and "
                + "snapshots will be deleted from this phone. This can't be undone.") && Meteors.button(hs.detail, "Keep Mum") != null, texts(hs.detail));
        Meteors.button(hs.detail, "Keep Mum").performClick();
        idle(50);
        check("Keep Mum: nothing removed", hs.detail == null && Hunters.family(app).hunter(3) != null && prefs().contains("hunt:3"), "");
        tag("hunter:3").performLongClick();
        idle(50);
        Meteors.button(hs.detail, "Remove Mum").performClick();
        idle(50);
        final Button rm = Meteors.button(hs.detail, "Remove");
        reload(new Runnable() {
            @Override
            public void run() {
                rm.performClick();
            }
        });
        f = Hunters.family(app);
        check("Remove: Mum gone, her album and her snapshots' folder with her, said so", f.hunter(3) == null && f.hunters.size() == 3 && !prefs().contains("hunt:3")
                && !mumDir.exists() && "Mum removed".equals(toast()) && tag("hunter:3") == null, toast());
        check("the others' albums kept: Dad's 3.9 album card for card", same39(Hunt.load(app, 1)) && f.hunter(2) != null && f.hunter(4) != null, "");

        // whose turn: Dad's chip
        final View dad = tag("hunter:1");
        reload(new Runnable() {
            @Override
            public void run() {
                dad.performClick();
            }
        });
        check("Dad's chip tapped: Dad's turn, said so, Dad's album shown", Hunters.family(app).active == 1 && hs.hunt.hunter == 1 && hs.hunt.points == 445
                && caughtShown(v1) && "Dad's turn: every catch is Dad's now".equals(toast()), toast());
        chipLook(1, "Dad", true);
        chipLook(2, "Sam", false);
        tag("hunter:1").performClick();
        idle(50);
        check("tapped again: it's already Dad's turn", "It's Dad's turn: every catch is Dad's. Hold a name to change it.".equals(toast()), toast());
        Window.screenOf(hs, "3_hunters");
    }

    void addHunter(String name, int colour) throws Exception {
        tag("hunter:add").performClick();
        idle(50);
        List<EditText> fs = fields(hs.detail);
        check("+: \"Add a hunter\", a name and the colours to pick from", hs.detail != null && fs.size() == 1 && texts(hs.detail).startsWith("Add a hunter | Their name")
                && texts(hs.detail).contains("Their colour") && swatch(C[5]) != null, hs.detail == null ? "none" : texts(hs.detail));
        fs.get(0).setText(name);
        if (colour != 0) swatch(colour).performClick();
        final Button add = Meteors.button(hs.detail, "Add");
        reload(new Runnable() {
            @Override
            public void run() {
                add.performClick();
            }
        });
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab

    void skyTab() throws Exception {
        say("== the Sky tab: whose turn, a catch, \"Both saw it?\"");
        // the nights before: Dad's and Sam's catches on Tuesday night, as the app keeps them
        seed(1, 4, jan(7, 21, 0), W1);
        seed(2, 4, jan(7, 21, 30), W1);
        familyAt(jan(8, 21, 0));
        quietMissions();
        closeHunt();
        Meteors.setClock(Meteors.est(13, 23, 30));
        sky.open();
        sky.lock(165, 50);
        sky.cards();
        SkyWindowActivity a = sky.a;
        chipOnSky("Dad", total[1], C[0]);
        a.bHunt.performClick();
        idle(50);
        View pick = a.overlay.findViewWithTag(FamilyBanner.PICK);
        check("the chip tapped: Who's hunting? each hunter, the album", pick != null && texts(pick).equals("Who's hunting? | ● Dad | Sam | Granny | Open the album › | ")
                && pick.findViewWithTag("pick:2") != null && pick.findViewWithTag("pick:album") != null, pick == null ? "none" : texts(pick));
        pick.performClick();
        idle(50);
        check("a tap outside closes it", a.overlay.findViewWithTag(FamilyBanner.PICK) == null, "");
        a.bHunt.performClick();
        idle(50);
        a.overlay.findViewWithTag(FamilyBanner.PICK).findViewWithTag("pick:2").performClick();
        idle(50);
        check("Sam picked: Sam's turn, said so, Sam's album in the window", Hunters.family(app).active == 2 && a.hunt.hunter == 2
                && "Sam's turn: every catch is Sam's now".equals(toast()) && a.overlay.findViewWithTag(FamilyBanner.PICK) == null, toast());
        chipOnSky("Sam", total[2], C[1]);
        a.bHunt.performClick();
        idle(50);
        a.overlay.findViewWithTag(FamilyBanner.PICK).findViewWithTag("pick:album").performClick();
        idle(50);
        Intent hi = Shadows.shadowOf(a).getNextStartedActivity();
        check("Open the album › opens the Hunt tab", hi != null && hi.getComponent() != null && hi.getComponent().getClassName().endsWith("SkyHuntActivity"), "");
        a.bHunt.performClick();
        idle(50);
        a.overlay.findViewWithTag(FamilyBanner.PICK).findViewWithTag("pick:1").performClick();
        idle(50);
        chipOnSky("Dad", total[1], C[0]);

        // Dad catches Betelgeuse: whose it is, and the offer to the others
        SkyHunt.Outcome o = catchStar("Betelgeuse");
        SkyHunt.Card bet = deck.get("star:Betelgeuse");
        int pb = bet.points * 2;
        check("Dad's catch: Betelgeuse, new, checked by the stars (" + pb + " points)", o != null && o.card != null && o.card.id.equals(bet.id) && o.fresh && o.locked && o.points == pb
                && Meteors.text(a.bannerTitle).equals("New card: Betelgeuse  +" + pb) && a.banner.isShown(), o == null ? "none" : Meteors.text(a.bannerTitle));
        total[1] += pb;
        tally(W1, 1, pb, 1);
        FamilyBanner row = (FamilyBanner) a.banner.findViewWithTag(FamilyBanner.TAG);
        check("the banner: For Dad, in Dad's colour; Saw it too? ✓ Sam ✓ Granny in theirs", row != null && row.isShown() && "For Dad".equals(Meteors.text(row.who))
                && row.who.getCurrentTextColor() == C[0] && "· Saw it too?".equals(Meteors.text(row.ask)) && "✓ Sam".equals(Meteors.text((Button) row.findViewWithTag("both:2")))
                && ((Button) row.findViewWithTag("both:2")).getCurrentTextColor() == C[1] && "✓ Granny".equals(Meteors.text((Button) row.findViewWithTag("both:4"))),
                row == null ? "none" : texts(row));
        SkyHunt dad = Hunt.load(app, 1), sam = Hunt.load(app, 2);
        SkyHunt.Caught kd = dad.caught.get(bet.id);
        check("into Dad's album only (Wednesday's night of week 1), its snapshot in his folder", kd != null && "2031-01-08".equals(SkyHunt.nightOf(kd.firstMs, ET))
                && !sam.has(bet.id) && !Hunt.load(app, 4).has(bet.id) && Hunt.snapFile(app, kd.snap).exists() && !kd.snap.contains("/"), kd == null ? "none" : kd.snap);
        Button both = row == null ? null : (Button) row.findViewWithTag("both:2");
        if (both == null) throw new AssertionError("no ✓ Sam");
        both.performClick();
        idle(50);
        sam = Hunt.load(app, 2);
        SkyHunt.Caught ks = sam.caught.get(bet.id);
        check("✓ Sam: the same card for Sam, the same moment, checked the same, at Sam's own points; the chip says so", ks != null && ks.firstMs == kd.lastMs
                && ks.locked && ks.points == pb && row.findViewWithTag("both:2:given") != null && ("Sam +" + pb + " ✓").equals(Meteors.text(both)) && !both.isEnabled(),
                Meteors.text(both));
        check("with the moment's snapshot, in Sam's own folder", ks != null && ks.snap.startsWith("2/") && Hunt.snapFile(app, ks.snap).exists(), ks == null ? "" : ks.snap);
        total[2] += pb;
        tally(W1, 2, pb, 0);
        Window.screenOf(a, "4_both_saw_it");
        idle(8100);
        check("8 s on: the offer over, Granny's ✓ gone, Sam's answer left", row.findViewWithTag("both:4") == null && row.ask.getVisibility() == View.GONE
                && row.findViewWithTag("both:2:given") != null && !Hunt.load(app, 4).has(bet.id), texts(row));

        // away to the Hunt tab: the week so far
        sky.ctrl.pause().stop();
        huntTab();
        check("the Hunt tab: Dad's turn, Dad's album with Betelgeuse", hs.hunt.hunter == 1 && hs.hunt.has(bet.id) && hs.hunt.points == total[1], hs.hunt.points + "");
        week(W1, 5, "Dead heat! " + String.format(Locale.US, "%,d", score(W1, 1)) + " points each", 0, "5_dead_heat");
        final View sv = tag("hunter:2");
        reload(new Runnable() {
            @Override
            public void run() {
                sv.performClick();
            }
        });
        check("Sam's chip: Sam's album (Betelgeuse, given; none of Dad's 3.9 cards)", hs.hunt.hunter == 2 && hs.hunt.has(bet.id) && !hs.hunt.has("planet:Jupiter")
                && hs.hunt.points == total[2], hs.hunt.points + "");
        closeHunt();

        // back to the Sky tab: Sam's turn kept; Sam's catch meets the goal
        sky.ctrl.restart().start().resume();
        idle(200);
        sky.lock(165, 50);
        chipOnSky("Sam", total[2], C[1]);
        o = catchStar("Aldebaran");
        SkyHunt.Card ald = deck.get("star:Aldebaran");
        int pa = ald.points * 2;
        total[2] += pa;
        tally(W1, 2, pa, 1);
        for (int id : new int[]{1, 2, 4}) {
            total[id] += 100;
            tally(W1, id, 100, 0);
        }
        String lines = Meteors.text(a.bannerLines);
        check("Sam's catch, the 10th of the week: the family goal met, on its banner", o != null && o.card != null && o.card.id.equals(ald.id) && o.points == pa
                && Meteors.text(a.bannerTitle).equals("New card: Aldebaran  +" + pa) && lines.contains("Badge: Family goal met! +100 each, and this week's patch")
                && "For Sam".equals(Meteors.text(row.who)), Meteors.text(a.bannerTitle) + " / " + lines.replace('\n', '/'));
        com.brandon.nightsky.processing.Family f = Hunters.family(app);
        com.brandon.nightsky.processing.Family.Goal g = f.goals.get(W1);
        check("the week's goal kept met: 10 of 10", g != null && g.met && g.got == 10 && g.target == 10 && f.weeksMet() == 1, g == null ? "none" : g.got + " of " + g.target);
        pointsByHand("+100 for every hunter");
        chipOnSky("Sam", total[2], C[1]);
        Window.screenOf(a, "6_goal_met");
        sky.ctrl.pause().stop();
        huntTab();
        week(W1, 5, "★ Sam leads with " + String.format(Locale.US, "%,d", score(W1, 2)) + " points", 2, "7_this_week");
    }

    // ------------------------------------------------------------------------------------------------
    // the weeks

    void weeks() throws Exception {
        say("== the week turns on Monday's night");
        familyAt(jan(13, 11, 30));
        huntTab();
        String wt = texts(tag(FamilyViews.WEEK));
        check("Monday 11:30 AM is still Sunday's night: week 1, its last day", wt.startsWith("This week | Last day! | ") && wt.contains("Family goal met! 10 catches "
                + "together ✓"), wt);
        familyAt(jan(13, 21, 0));
        huntTab();
        wt = texts(tag(FamilyViews.WEEK));
        String last = "Last week's ★: Sam, with " + String.format(Locale.US, "%,d", score(W1, 2)) + " points";
        check("Monday 9 PM: a new week: 7 days left, all at 0, the goal two more than last week's 10 catches (12), last week's star, Sky Team 1 of 4",
                wt.startsWith("This week | 7 days left | Dad | 0 | Sam | 0 | Granny | 0 | No points yet this week: every catch counts | Family goal: 0 of 12 catches "
                        + "together") && wt.contains(last) && wt.contains("Sky Team: 1 of 4 weeks met"), wt);
        check("the first week's patch kept", wt.contains("6 Jan"), "");
        Window.screenOf(hs, "8_new_week");
        closeHunt();

        // weeks 2 and 3 met as the app keeps them (each hunter's catches, the goal checked after the last)
        metWeek(W2, jan(14, 21, 0), 6, 6, 12);
        metWeek(W3, jan(21, 21, 0), 7, 7, 14);
        // week 4: one catch short, then the last
        familyAt(jan(27, 21, 0));
        seed(1, 8, jan(27, 19, 0), W4);
        seed(2, 7, jan(27, 19, 30), W4);
        huntTab();
        wt = texts(tag(FamilyViews.WEEK));
        check("week 4: the goal 16 (week 3's 14 and two), 15 so far; Sky Team 3 of 4", wt.contains("Family goal: 15 of 16 catches together")
                && wt.contains("Sky Team: 3 of 4 weeks met"), wt);
        closeHunt();
        familyAt(jan(29, 21, 0));
        SkyHunt dad = Hunt.load(app, 1);
        SkyHunt.Card c = nextCard(dad);
        SkyHunt.Outcome o = dad.caught(deck, c, jan(29, 21, 0), false, ET, null);
        Hunt.save(app, dad);
        total[1] += c.points;
        tally(W4, 1, c.points, 1);
        com.brandon.nightsky.processing.Family.Met m = Hunters.afterCatch(app, dad, o);
        for (int id : new int[]{1, 2, 4}) {
            total[id] += 100;
            tally(W4, id, 100, 0);
        }
        boolean news = false, team = false;
        for (SkyHunt.Badge b : o.badges) {
            news |= b.name.startsWith("Family goal met!");
            team |= "team".equals(b.id);
        }
        check("the 16th catch: week 4 met, the fourth week: Sky Team for every hunter, on the catch's news", m != null && m.goal.met && m.goal.got == 16 && news && team
                && Hunt.load(app, 1).badges.containsKey("team") && Hunt.load(app, 2).badges.containsKey("team") && Hunt.load(app, 4).badges.containsKey("team"),
                m == null ? "not met" : m.team.toString());
        pointsByHand("four weeks met");
        huntTab();
        wt = texts(tag(FamilyViews.WEEK));
        check("This week: Sky Team ✓ 4 weeks met, the goal met, four patches newest first", wt.contains("Sky Team ✓ · 4 weeks met") && wt.contains("Family goal met! 16 "
                + "catches together ✓") && wt.indexOf("27 Jan") >= 0 && wt.indexOf("27 Jan") < wt.indexOf("20 Jan") && wt.indexOf("20 Jan") < wt.indexOf("13 Jan")
                && wt.indexOf("13 Jan") < wt.indexOf("6 Jan"), wt);
        Window.screenOf(hs, "9_sky_team");
    }

    /** A week met as the app keeps it: Dad's and Sam's catches on its Tuesday, the goal checked after the last. */
    void metWeek(String week, long tue, int dadN, int samN, int target) throws Exception {
        familyAt(tue + 2 * 3600_000L);
        seed(1, dadN, tue, week);
        seed(2, samN, tue + 30 * 60_000L, week);
        com.brandon.nightsky.processing.Family.Met m = Hunters.afterCatch(app, Hunt.load(app, 2), null);
        for (int id : new int[]{1, 2, 4}) {
            total[id] += 100;
            tally(week, id, 100, 0);
        }
        check("week of " + week + ": its goal " + target + " (last week's catches and two), met by " + (dadN + samN), m != null && m.goal.week.equals(week)
                && m.goal.target == target && m.goal.got == dadN + samN && m.team.isEmpty(), m == null ? "not met" : m.goal.got + " of " + m.goal.target);
    }

    void last() throws Exception {
        say("== the albums at the end");
        SkyHunt dad = Hunt.load(app, 1);
        check("Dad's album: 3.9's five cards card for card, its badges kept, its snapshots unchanged", same39(dad) && snapsKept(), "");
        pointsByHand("at the end");
        check("each album under its own key: hunt, hunt:2, hunt:4 (and Mum's gone)", prefs().contains("hunt") && prefs().contains("hunt:2") && prefs().contains("hunt:4")
                && !prefs().contains("hunt:3"), prefs().getAll().keySet().toString());
        hctrl.pause().stop().destroy();
        sky.ctrl.destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // checks

    /** This week's card as worked here: the days left, each hunter's points (★ for the star), the bars, the star's words. */
    void week(String week, int left, String starWords, int star, String shot) throws Exception {
        Window.screenOf(hs, shot);
        View w = tag(FamilyViews.WEEK);
        String wt = w == null ? "" : texts(w);
        StringBuilder want = new StringBuilder("This week | " + (left <= 1 ? "Last day!" : left + " days left") + " | ");
        int best = 0;
        for (int id : new int[]{1, 2, 4}) best = Math.max(best, score(week, id));
        String[] names = {"", "Dad", "Sam", "", "Granny"};
        for (int id : new int[]{1, 2, 4}) want.append(names[id]).append(id == star ? "  ★" : "").append(" | ").append(String.format(Locale.US, "%,d", score(week, id))).append(" | ");
        want.append(starWords).append(" | ");
        check("This week: " + left + " days left, each hunter's points (worked here), " + starWords, wt.startsWith(want.toString()), wt);
        // the bars: each hunter's points over the best, in their colour
        List<double[]> bars = new ArrayList<double[]>();
        ViewGroup g = (ViewGroup) w;
        for (int i = 0; g != null && i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof FrameLayout && ((FrameLayout) v).getChildCount() == 1 && v.getWidth() > 0) {
                View fill = ((FrameLayout) v).getChildAt(0);
                bars.add(new double[]{fill.getWidth() / (double) v.getWidth(), colour(fill)});
            }
        }
        boolean ok = bars.size() >= 3;
        StringBuilder bs = new StringBuilder();
        int[] ids = {1, 2, 4};
        int[] cols = {C[0], C[1], C[4]};
        for (int k = 0; k < 3 && ok; k++) {
            double want2 = best > 0 ? score(week, ids[k]) / (double) best : 0;
            want2 = want2 <= 0 ? 0 : Math.max(0.03, want2);
            ok &= Math.abs(bars.get(k)[0] - want2) < 0.02 && (want2 == 0 || (int) bars.get(k)[1] == cols[k]);
            bs.append(String.format(Locale.US, "%.2f (%.2f) ", bars.get(k)[0], want2));
        }
        check("the bars: each hunter's points over the best, in their colours", ok, bs.toString());
        TextView sw = (TextView) tag(FamilyViews.STAR);
        boolean heat = starWords.startsWith("Dead heat!");
        check("the star's words " + (heat ? "in gold" : "in grey"), sw != null && sw.getCurrentTextColor() == (heat ? SkyHuntActivity.GOLD : SkyHuntActivity.GREY), "");
    }

    /** The Sky tab's Hunt chip: whoever's hunting, their points, in their colour. */
    void chipOnSky(String name, int points, int colour) {
        Button b = sky.a.bHunt;
        String want = points > 0 ? name + " · " + points : name;
        check("the Sky tab's chip: " + want + ", in " + name + "'s colour", want.equals(Meteors.text(b)) && b.getCurrentTextColor() == colour, Meteors.text(b));
    }

    /** A Hunt tab chip: the hunter's name, filled in their colour while it's their turn. */
    void chipLook(int id, String name, boolean on) {
        View v = tag("hunter:" + id);
        int col = Hunters.family(app).hunter(id).colour | 0xFF000000;
        boolean ok = v instanceof Button && ((on ? "● " : "") + name).equals(Meteors.text((Button) v))
                && (on ? colour(v) == col && ((Button) v).getCurrentTextColor() == 0xFF000000 : ((Button) v).getCurrentTextColor() == col);
        check(name + "'s chip" + (on ? ": filled in " : ": its words in ") + name + "'s colour", ok, v instanceof Button ? Meteors.text((Button) v) : "none");
    }

    /** Every album's points as worked here. */
    void pointsByHand(String when) {
        StringBuilder s = new StringBuilder();
        boolean ok = true;
        for (int id : new int[]{1, 2, 4}) {
            int p = Hunt.load(app, id).points;
            ok &= p == total[id];
            s.append(id).append(": ").append(p).append(" (").append(total[id]).append(") ");
        }
        check("every album's points as worked here, " + when, ok, s.toString());
    }

    /** Hunter 1's album still has 3.9's cards card for card, and its badges. */
    boolean same39(SkyHunt h) {
        for (SkyHunt.Caught k : v1.caught.values()) {
            SkyHunt.Caught n = h.caught.get(k.id);
            if (n == null || n.firstMs != k.firstMs || n.lastMs != k.lastMs || n.times != k.times || n.points != k.points || n.locked != k.locked
                    || !n.snap.equals(k.snap)) return false;
        }
        for (Map.Entry<String, Long> e : v1.badges.entrySet()) if (!e.getValue().equals(h.badges.get(e.getKey()))) return false;
        return h.hunter == 1;
    }

    boolean snapsKept() throws Exception {
        for (String n : V1_SNAPS) {
            File fl = Hunt.snapFile(app, n);
            if (!fl.exists() || !java.util.Arrays.equals(Files.readAllBytes(fl.toPath()), v1Bytes.get(n))) return false;
        }
        return true;
    }

    /** The Hunt tab shows these cards caught. */
    boolean caughtShown(SkyHunt h) {
        for (String id : h.caught.keySet()) {
            if (id.startsWith("day:")) continue; // (the Day tab's cards: its own list)
            TextView t = hs.cellWords.get(id);
            if (t == null || !t.getText().toString().startsWith("Caught")) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky tab's catches

    /** The phone held with the middle on a star until Sky Hunt catches it (the window drawn every 50 ms). */
    SkyHunt.Outcome catchStar(String name) throws Exception {
        SkyHunt.Outcome before = sky.a.lastCatch;
        sky.aimAt(sky.dir(name), sky.cy());
        for (int k = 0; k < 80 && sky.a.lastCatch == before; k++) {
            sky.hand.sensors(sky.hand.held, 2);
            sky.drawWindow();
        }
        idle(100);
        return sky.a.lastCatch != before ? sky.a.lastCatch : null;
    }

    /** Hunter {@code id}'s catches of the nights the robot doesn't hunt: {@code n} new constellations a minute apart. */
    void seed(int id, int n, long t, String week) {
        SkyHunt h = Hunt.load(app, id);
        for (int k = 0; k < n; k++) {
            SkyHunt.Card c = nextCard(h);
            h.caught(deck, c, t + k * 60_000L, false, ET, null);
            total[id] += c.points;
            tally(week, id, c.points, 1);
        }
        Hunt.save(app, h);
    }

    SkyHunt.Card nextCard(SkyHunt h) {
        for (SkyHunt.Card c : cons) if (!h.has(c.id)) return c;
        throw new AssertionError("no constellations left");
    }

    /** Tonight's missions (the real night's) all done in every album: nothing a mission, the catches the robot's own. */
    void quietMissions() {
        String night = SkyHunt.nightOf(System.currentTimeMillis(), ET);
        for (com.brandon.nightsky.processing.Family.Hunter hu : Hunters.family(app).hunters) {
            SkyHunt h = Hunt.load(app, hu.id);
            h.night = night;
            h.missions.clear();
            for (String id : new String[]{"moon", "planet:Neptune", "con:UMa"}) {
                SkyHunt.Mission m = new SkyHunt.Mission();
                m.id = id;
                m.words = "done";
                m.done = true;
                m.doneMs = System.currentTimeMillis();
                h.missions.add(m);
            }
            Hunt.save(app, h);
        }
    }

    void tally(String week, int hunter, int points, int catches) {
        int[] v = wk.get(week);
        if (v == null) wk.put(week, v = new int[5]);
        v[hunter] += points;
        v[0] += catches;
    }

    int score(String week, int hunter) {
        int[] v = wk.get(week);
        return v == null ? 0 : v[hunter];
    }

    // ------------------------------------------------------------------------------------------------
    // the Hunt tab

    void huntTab() throws Exception {
        closeHunt();
        hctrl = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        hs = hctrl.get();
        waitFilled();
    }

    void closeHunt() {
        if (hctrl != null) hctrl.pause().stop().destroy();
        hctrl = null;
    }

    void waitFilled() throws Exception {
        sky.hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return hs.filled && hs.hunt != null;
            }
        }, 60_000);
        if (!hs.filled) throw new AssertionError("the Hunt tab never filled");
        idle(50);
    }

    /** Something on the Hunt tab that loads its page again: done, and the page filled again. */
    void reload(Runnable r) throws Exception {
        hs.filled = false;
        r.run();
        waitFilled();
    }

    View tag(String t) {
        return hs.root.findViewWithTag(t);
    }

    View swatch(int colour) {
        return hs.detail == null ? null : hs.detail.findViewWithTag(Integer.valueOf(colour));
    }

    static List<EditText> fields(View v) {
        List<EditText> out = new ArrayList<EditText>();
        if (v instanceof EditText) out.add((EditText) v);
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(fields(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    static String texts(View v) {
        StringBuilder sb = new StringBuilder();
        if (v != null) Meteors.texts(v, sb);
        return sb.toString();
    }

    static int colour(View v) {
        Drawable d = v.getBackground();
        return d instanceof GradientDrawable && ((GradientDrawable) d).getColor() != null ? ((GradientDrawable) d).getColor().getDefaultColor() : 0;
    }

    static String toast() {
        String t = ShadowToast.getTextOfLatestToast();
        return t == null ? "" : t;
    }

    static SharedPreferences prefs() {
        return app.getSharedPreferences(Hunt.PREFS, Context.MODE_PRIVATE);
    }

    void idle(long ms) {
        sky.hand.idle(ms);
    }

    /** The family's clock at {@code t}. */
    static void familyAt(long t) {
        Hunters.robotAheadMs = t - System.currentTimeMillis();
    }

    /** h:m on day d of January 2031, in Philadelphia. */
    static long jan(int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2031, Calendar.JANUARY, d, h, m, 0);
        return c.getTimeInMillis();
    }
}
