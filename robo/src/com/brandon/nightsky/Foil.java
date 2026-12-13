package com.brandon.nightsky;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.SkyHunt;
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
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * Rare Sky foils and rarity gems (3.11) on the real screens of the simulated Pixel 10 Pro XL, with two Family Hunt
 * hunters, Dad (hunter 1) and Sam. The Sky Window is the Tours robot's (Philadelphia, held up, locked onto the camera's
 * stars); the robots' clocks (the window's and the family's) move it from night to night, and Foils itself says which
 * nights are rare. Dad's album starts with three foils caught on autumn nights the robot doesn't hunt (two planets at
 * opposition, the Moon beside something), each night found by Foils and caught by the app's own rules.
 * <p>
 * Friday 11 December, 11:30 PM: the Geminids' radiant up, their peak two days off: Dad catches it, a plain card (the
 * ring's colour and words, the banner, the chime, the album). Sunday 13 December, 11:30 PM, the Geminids' peak: Sam
 * catches the radiant: the ring goes round the rainbow and says "✦ Foil! +N" (N worked here from the card's points, the
 * stars' check and the half-again rule), the banner names the rare sky and its card shimmers, the foil's shimmer is the
 * sound played, the album keeps the foil; "Both saw it? ✓ Dad" gives Dad, who has the card already, the foil and half its
 * points; neither is offered it again. Thursday 17 December, 1:30 AM, Algol at its faintest: Dad's Algol, caught before,
 * offered again ("✦ Foil! +5"), caught, his fifth foil of a fourth kind: Shiny Hunter and Rare Sky; "✓ Sam" gives Sam the
 * card and its foil. Back on the window. Then the Hunt tab: every card's gem and edge in its rarity's colour (one of each
 * rarity named), the sets' "✦" counts, the foils' shimmer, the Geminids' card opened: its words, its rainbow sliding as the
 * phone tilts (the game rotation vector) and listened to only while it's open, Back, the badges, leaving and coming back.
 * <p>
 * Usage: robo/run.sh Foil
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w448dp-h997dp-port-xhdpi", shadows = {FakeSkyCamera.class, FakeMoonCamera.class})
public class Foil {
    static final TimeZone ET = Meteors.ET;
    static final String GEM = "shower:GEM", ALGOL = "star:Algol";
    /** The rarities as the 3.11 notes give them: the least points for each, its word, its gem, its colour. */
    static final int[] TIER_FROM = {0, 25, 50, 100, 200};
    static final String[] TIER_WORD = {"Common", "Uncommon", "Rare", "Epic", "Legendary"}, TIER_GEM = {"●", "◆", "◆◆", "★", "♛"};
    static final int[] TIER_COLOUR = {0xFFB0BEC5, 0xFF66BB6A, 0xFF42A5F5, 0xFFBA68C8, 0xFFFFC107};
    /** A card still out there: its edge and gem dimmed this far toward this grey. */
    static final int OUT_GREY = 0xFF263238;
    /** The ring's words over the middle: "+40", "✦ Foil! +60", "✦ Eclipse!". */
    static final Pattern RING = Pattern.compile("✦ [A-Za-z]+!( \\+\\d+)?|\\+\\d+");
    /**
     * Algol at its faintest, as Sky & Telescope published it: 7:23 PM EST on Monday 9 November 2026 (10 November 00:23
     * UT), one every 2.867328 days (the period their predictions use).
     */
    static final long ALGOL_PUBLISHED = Date.utc(2026, 11, 10, 0, 23);
    static final double ALGOL_DAYS = 2.867328;

    static int failed, passed;
    static File out;
    static Application app;
    /** The Sky tab, as the Tours robot holds it: the window, its lock, the phone aimed, a frame drawn. */
    final Tours sky = new Tours();
    SkyHunt.Deck deck;
    SkyWindow.Catalogue cat;
    ActivityController<SkyHuntActivity> hctrl;
    SkyHuntActivity hs;
    /** The Hunt tab's Back with nothing over the page (Android's own). */
    OnBackInvokedCallback base;
    Bitmap frame;
    final String[] soundNames = new String[Chimes.FOIL + 1];
    /** Dad's foils by hand: card, kind. */
    final List<String[]> dadFoils = new ArrayList<String[]>();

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
    public void foils() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "foil");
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
        soundNames[Chimes.CATCH] = "catch";
        soundNames[Chimes.NEW_CARD] = "new card";
        soundNames[Chimes.MISSION] = "mission";
        soundNames[Chimes.BADGE] = "badge";
        soundNames[Chimes.RANK] = "rank";
        soundNames[Chimes.FOIL] = "foil";
        try {
            albums();
            ordinary();
            peak();
            algol();
            huntTab();
        } finally {
            Hunters.robotAheadMs = 0;
            SkyWindowActivity.robotAheadMs = 0;
            Foils.watch(null);
        }
        int f = failed + Tours.failed, p = passed + Tours.passed;
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", f, p, (System.currentTimeMillis() - started) / 1000.0));
        if (f == 0) say("ALL PASS");
        if (f > 0) throw new AssertionError(f + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the albums before the week: found by Foils, caught by the app's own rules

    void albums() throws Exception {
        say("== the albums: Dad's autumn foils, found by Foils on nights the robot doesn't hunt");
        deck = Hunt.deck(app);
        cat = Hunt.catalogue(app);
        if (deck == null || cat == null) throw new AssertionError("no deck");
        Hunters.begin(app, "Dad", "Sam");
        SkyHunt dad = Hunt.load(app, 1), sam = Hunt.load(app, 2);
        // three foils: Saturn and Uranus at opposition, then the Moon beside a planet or a bright star
        Object[] ts = rareNight("planet:Saturn", Foils.OPPOSITION, et(2026, 9, 10, 0, 0), 50);
        Object[] tu = rareNight("planet:Uranus", Foils.OPPOSITION, et(2026, 11, 5, 0, 0), 30);
        Object[] tm = rareNight(null, Foils.MEETUP, et(2026, 10, 1, 0, 0), 40);
        int byHand = 0;
        StringBuilder w = new StringBuilder();
        boolean all = ts != null && tu != null && tm != null;
        if (all) {
            for (Object[] r : new Object[][]{ts, tu, tm}) {
                long t = (Long) r[0];
                String id = (String) r[1];
                Foils.watch((SkyWindow.Sky) r[2]);
                SkyHunt.Outcome o = dad.caught(deck, deck.get(id), t, false, ET, null);
                Foils.watch(null);
                SkyHunt.Card c = deck.get(id);
                all &= o.foil != null && o.foil.code.equals(r[3]) && o.points == c.points + half(c.points);
                byHand += c.points + half(c.points);
                dadFoils.add(new String[]{id, (String) r[3]});
                w.append(String.format(Locale.US, "%s %s %s (+%d); ", id, r[3], Meteors.day(t), o.points));
            }
        }
        check("three autumn foils for Dad: Saturn and Uranus at opposition, the Moon beside a card, each its points and half again", all, w.toString());
        if (!all) throw new AssertionError("no autumn foils");
        // his plain cards (no rare sky worked out then): Jupiter, Algol, Gemini and Perseus checked by the stars (nothing
        // there new, or for the stars to check again, once the Geminids' radiant and Algol are caught), the Moon, a phase,
        // twelve more constellations
        long t = et(2026, 12, 1, 21, 0);
        String[] plain = {"planet:Jupiter", ALGOL, "con:Gem", "con:Per", "moon", "phase:waxing-gibbous"};
        boolean[] locked = {true, true, true, true, false, false};
        for (int i = 0; i < plain.length; i++) {
            SkyHunt.Card c = deck.get(plain[i]);
            dad.caught(deck, c, t + i * 60_000L, locked[i], ET, null);
            byHand += c.points * (locked[i] ? 2 : 1);
        }
        int n = 0;
        for (SkyHunt.Card c : deck.of(SkyHunt.Set.CONSTELLATIONS)) {
            if (n >= 12 || dad.has(c.id)) continue;
            dad.caught(deck, c, t + (10 + n) * 60_000L, false, ET, null);
            byHand += c.points;
            n++;
        }
        Hunt.save(app, dad);
        // Sam's: Gemini and Perseus and seven more constellations, the week before (the family's catches this week the
        // robot's own: no goal met), six checked by the stars (over 100 points: no new rank or Locked On to come)
        long ts2 = et(2026, 11, 30, 21, 0);
        int samHand = 0;
        n = 0;
        for (String id : new String[]{"con:Gem", "con:Per"}) {
            sam.caught(deck, deck.get(id), ts2 + n++ * 60_000L, true, ET, null);
            samHand += 2 * deck.get(id).points;
        }
        for (SkyHunt.Card c : deck.of(SkyHunt.Set.CONSTELLATIONS)) {
            if (n >= 9 || dad.has(c.id) || sam.has(c.id)) continue;
            sam.caught(deck, c, ts2 + n * 60_000L, n < 6, ET, null);
            samHand += (n < 6 ? 2 : 1) * c.points;
            n++;
        }
        Hunt.save(app, sam);
        SkyHunt d1 = Hunt.load(app, 1), s1 = Hunt.load(app, 2);
        check("Dad's album as kept: " + byHand + " points (worked here), three foils, no foil badge; Sam's: " + samHand,
                d1.points == byHand && Foils.count(d1) == 3 && s1.points == samHand && Foils.count(s1) == 0
                        && !d1.badges.containsKey(Foils.BADGE_SHINY) && !d1.badges.containsKey(Foils.BADGE_KINDS),
                d1.points + " and " + s1.points + " points, " + Foils.count(d1) + " foils");
        quietMissions();
    }

    /**
     * The first moment, at one of a night's hours, from {@code from} for {@code nights} nights, when Foils makes card
     * {@code id} (null: any but the Geminids' and Algol's) a foil of {@code kind}: {moment, card, the sky then, kind}.
     */
    Object[] rareNight(String id, String kind, long from, int nights) {
        int[] mins = {20 * 60, 21 * 60 + 30, 23 * 60};
        Calendar c = Calendar.getInstance(ET, Locale.US);
        for (int k = 0; k < nights; k++) {
            for (int m : mins) {
                c.setTimeInMillis(from);
                c.add(Calendar.DAY_OF_MONTH, k);
                long t = c.getTimeInMillis() + m * 60_000L;
                SkyWindow.Sky s = SkyWindow.sky(cat, t, Meteors.LAT, Meteors.LON, true);
                Foils.Rare r = Foils.rare(s, t);
                for (String x : r.ids()) {
                    if (id != null ? !id.equals(x) : x.equals(GEM) || x.equals(ALGOL) || x.startsWith("planet:Saturn") || x.startsWith("planet:Uranus")) continue;
                    if (kind.equals(r.get(x).code) && deck.get(x) != null) return new Object[]{t, x, s, kind};
                }
            }
        }
        return null;
    }

    /**
     * Tonight's missions (the phone's real night's: the Great Bear, the Andromeda Galaxy, Neptune, in the app's words) all
     * done in both albums: nothing a mission, the catches the robot's own.
     */
    void quietMissions() {
        String night = SkyHunt.nightOf(System.currentTimeMillis(), ET);
        String[] ids = {"con:UMa", "deep:Andromeda Galaxy", "planet:Neptune"};
        for (int id = 1; id <= 2; id++) {
            SkyHunt h = Hunt.load(app, id);
            h.night = night;
            h.missions.clear();
            for (int level = 0; level < ids.length; level++) {
                SkyHunt.Card c = deck.get(ids[level]);
                SkyHunt.Mission x = new SkyHunt.Mission();
                x.id = c.id;
                x.level = level;
                x.points = level == 0 ? 50 : level == 1 ? 75 : 100;
                x.words = (c.set == SkyHunt.Set.SOLAR ? "Catch " : "Find ") + (c.set == SkyHunt.Set.DEEP ? SkyHunt.the(c.name) : c.title());
                x.done = true;
                x.doneMs = System.currentTimeMillis();
                h.missions.add(x);
            }
            Hunt.save(app, h);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Friday 11 December: an ordinary evening

    void ordinary() throws Exception {
        say("== an ordinary evening: Friday 11 December 2026, 11:30 PM, Dad's turn");
        Hunters.switchTo(app, 1);
        clock(Meteors.est(11, 23, 30));
        // (locked onto Aries, in the west-southwest: the Geminids rise in the east)
        openWindow(250, 45);
        SkyWindowActivity a = sky.a;
        SkyWindow.Item g = a.sky.find("Geminids");
        check("Dad's turn in the window; the Geminids' radiant up", a.hunt.hunter == 1 && g != null && g.altDeg > 30,
                g == null ? "no radiant" : String.format(Locale.US, "%.0f° up", g.altDeg));
        if (g == null) throw new AssertionError("no radiant");
        double hp = hoursFromPeak(a.sky.utcMs);
        Foils.Foil f = Foils.rare(a.sky, a.sky.utcMs).get(GEM);
        check("Foils: an ordinary sky for the radiant tonight (the peak worked here " + Math.round(-hp) + " hours off)", f == null && Math.abs(hp) > 24, String.valueOf(f));
        SkyHunt.Card card = deck.get(GEM);
        boolean locked = a.locked();
        int want = card.points * (locked ? 2 : 1);
        int p0 = a.hunt.points;
        Held h = hold(GEM, g.dir, null, false);
        check("held on the radiant: the ring fills, in Sky Hunt's blue, \"+" + want + "\" (the card's " + card.points + (locked ? ", doubled by the stars" : "") + "), no foil",
                h.most > 0.4 && !h.words.isEmpty() && allEqual(h.words, "+" + want) && allColour(h.colours, SkyWindowActivity.HUNT),
                h.words.size() + " frames: " + distinct(h.words) + String.format(Locale.US, ", %.0f%% filled", 100 * h.most));
        SkyHunt.Outcome o = h.o;
        check("caught: a new card, no foil, +" + want, o != null && GEM.equals(o.card.id) && o.fresh && o.foil == null && o.points == want && a.hunt.points - p0 == want,
                o == null ? "no catch" : o.lines() + ", +" + o.points);
        String bt = Meteors.text(a.bannerTitle), bl = Meteors.text(a.bannerLines);
        check("the banner: \"New card: the Geminids  +" + want + "\", no foil line, its card plain", ("New card: the Geminids  +" + want).equals(bt)
                && !bl.contains("✦") && !(a.bannerArt.getForeground() instanceof FoilArt.Sheen), bt + " / " + bl.replace('\n', '/'));
        String snd = sounds();
        check("a new card's chime, not the foil's shimmer", ("new card").equals(snd), snd);
        SkyHunt.Caught k = Hunt.load(app, 1).caught.get(GEM);
        check("kept plain in Dad's album", k != null && !Foils.isFoil(k) && k.foil.isEmpty() && k.points == want, k == null ? "missing" : "foil \"" + k.foil + "\", " + k.points);
        sky.close();
    }

    // ------------------------------------------------------------------------------------------------
    // Sunday 13 December: the Geminids' peak

    void peak() throws Exception {
        say("== the Geminids' peak: Sunday 13 December 2026, 11:30 PM, Sam's turn");
        Hunters.switchTo(app, 2);
        clock(Meteors.est(13, 23, 30));
        openWindow(250, 45);
        SkyWindowActivity a = sky.a;
        SkyWindow.Item g = a.sky.find("Geminids");
        if (g == null) throw new AssertionError("no radiant");
        double hp = hoursFromPeak(a.sky.utcMs);
        Foils.Foil f = Foils.rare(a.sky, a.sky.utcMs).get(GEM);
        String words = "The Geminids at their peak: the most meteors they make all year";
        check(String.format(Locale.US, "Foils: the radiant a foil tonight, their peak (worked here: %+.1f hours from it)", hp), f != null
                && Foils.PEAK.equals(f.code) && words.equals(f.words) && Math.abs(hp) <= 24, String.valueOf(f));
        SkyHunt.Card card = deck.get(GEM);
        boolean locked = a.locked();
        int want = card.points * (locked ? 2 : 1) + half(card.points);
        int p0 = a.hunt.points;
        check("Sam's turn, Sam hasn't the card", a.hunt.hunter == 2 && !a.hunt.has(GEM), "");
        Held h = hold(GEM, g.dir, "1_rainbow_ring", true);
        check("held on the radiant: the ring says \"✦ Foil! +" + want + "\" (" + card.points + (locked ? " doubled by the stars" : "") + ", and half its "
                + card.points + " again, rounded up to 5)", h.most > 0.4 && !h.words.isEmpty() && allEqual(h.words, "✦ Foil! +" + want),
                h.words.size() + " frames: " + distinct(h.words));
        check("the ring goes round the rainbow: each frame's colour the hue of the window's clock (a turn every 3 s), pastel",
                rainbow(h), rainbowWords(h));
        SkyHunt.Outcome o = h.o;
        check("caught: a new card and a foil, +" + want, o != null && GEM.equals(o.card.id) && o.fresh && o.foil != null && Foils.PEAK.equals(o.foil.code)
                && o.points == want && a.hunt.points - p0 == want, o == null ? "no catch" : o.lines() + ", +" + o.points);
        sky.hand.idle(300);
        String bt = Meteors.text(a.bannerTitle), bl = Meteors.text(a.bannerLines);
        check("the banner: \"New card: the Geminids  +" + want + "\", then the foil line naming the rare sky", ("New card: the Geminids  +" + want).equals(bt)
                && bl.startsWith("✦ Foil! " + words), bt + " / " + bl.replace('\n', '/'));
        check("its card shimmers (the foil's sheen over the face)", a.banner.isShown() && a.bannerArt.getForeground() instanceof FoilArt.Sheen, "");
        gps();
        Window.screenOf(a, "2_foil_banner");
        String snd = sounds();
        check("the sound: the foil's shimmer, and only that", "foil".equals(snd), snd);
        SkyHunt.Caught k = Hunt.load(app, 2).caught.get(GEM);
        check("kept in Sam's album as a foil: the reason, the moment, the points", k != null && Foils.PEAK.equals(k.foil) && k.foilMs >= h.from
                && k.foilMs <= h.to && k.foilMs == k.firstMs && k.points == want, k == null ? "missing" : k.foil + " at " + Meteors.clock(k.foilMs) + ", " + k.points);

        // Both saw it: Dad had the card already (plain, Friday's)
        say("== \"Both saw it\": Dad, who has the card already");
        FamilyBanner row = (FamilyBanner) a.banner.findViewWithTag(FamilyBanner.TAG);
        Button both = row == null ? null : (Button) row.findViewWithTag("both:1");
        check("the banner offers it: For Sam · Both saw it? ✓ Dad", row != null && row.isShown() && "For Sam".equals(Meteors.text(row.who))
                && "· Both saw it?".equals(Meteors.text(row.ask)) && both != null && "✓ Dad".equals(Meteors.text(both)), row == null ? "none" : Family.texts(row));
        if (both == null) throw new AssertionError("no ✓ Dad");
        SkyHunt dad0 = Hunt.load(app, 1);
        SkyHunt.Caught kd0 = dad0.caught.get(GEM);
        int dp0 = dad0.points, h2 = half(card.points);
        Field.clearSounds();
        both.performClick();
        sky.hand.idle(100);
        SkyHunt dad1 = Hunt.load(app, 1);
        SkyHunt.Caught kd = dad1.caught.get(GEM);
        check("✓ Dad: Dad's card turns foil for half its points, +" + h2 + ", the chip says so", kd0 != null && !Foils.isFoil(kd0) && kd != null
                && Foils.PEAK.equals(kd.foil) && kd.foilMs == k.lastMs && kd.points == kd0.points + h2 && dad1.points - dp0 == h2
                && ("Dad +" + h2 + " ✓").equals(Meteors.text(both)) && !both.isEnabled(), Meteors.text(both) + ", " + (dad1.points - dp0) + " points");
        String snd2 = sounds();
        check("with the foil's shimmer", "foil".equals(snd2), snd2);
        gps();
        Window.screenOf(a, "3_both_saw_it");
        dadFoils.add(new String[]{GEM, Foils.PEAK});

        // neither is offered it again (Gemini, round it, in both albums already)
        say("== only once");
        int sp = a.hunt.points;
        String was = kept(a.hunt.caught.get(GEM));
        Held again = hold(GEM, g.dir, null, false);
        check("Sam's foil isn't offered again: the radiant never aimed at, no ring, nothing caught, the card as it was", nothing(again)
                && a.hunt.points == sp && was.equals(kept(Hunt.load(app, 2).caught.get(GEM))), whatHappened(again) + was);
        a.bHunt.performClick();
        sky.hand.idle(50);
        View pick = a.overlay.findViewWithTag(FamilyBanner.PICK);
        View p1 = pick == null ? null : pick.findViewWithTag("pick:1");
        if (p1 != null) p1.performClick();
        sky.hand.idle(50);
        SkyHunt.Caught kw = a.hunt.caught.get(GEM);
        check("Dad's turn from the chip: his album in the window, with the foil \"Both saw it\" gave him", a.hunt.hunter == 1 && kw != null
                && Foils.PEAK.equals(kw.foil), a.hunt.hunter + ", " + kept(kw));
        int dp = a.hunt.points;
        String dwas = kept(kw);
        Held dadAgain = hold(GEM, g.dir, null, false);
        check("nor Dad's: half its points once, and only once (never aimed at, nothing caught, his card as it was)", nothing(dadAgain) && a.hunt.points == dp
                && Hunt.load(app, 1).points == dp && dwas.equals(kept(Hunt.load(app, 1).caught.get(GEM))), whatHappened(dadAgain) + dwas);
        // away and back: the foils kept
        sky.ctrl.pause().stop();
        sky.hand.idle(200);
        sky.ctrl.restart().start().resume();
        sky.hand.idle(300);
        SkyHunt.Caught back = sky.a.hunt == null ? null : sky.a.hunt.caught.get(GEM);
        check("the window left and come back: Dad's album, his foil kept", sky.a.hunt != null && sky.a.hunt.hunter == 1 && back != null && Foils.PEAK.equals(back.foil), "");
        sky.close();
    }

    // ------------------------------------------------------------------------------------------------
    // Thursday 17 December, 1:30 AM: Algol at its faintest

    void algol() throws Exception {
        say("== Algol at its faintest: Thursday 17 December 2026, 1:30 AM, Dad's turn");
        clock(Meteors.est(16, 25, 30));
        // (locked onto the south: Algol is in the west)
        openWindow(165, 50);
        SkyWindowActivity a = sky.a;
        check("Dad's turn kept", a.hunt.hunter == 1, a.hunt.hunter + "");
        long t = a.sky.utcMs;
        double mins = minutesFromAlgolMinimum(t);
        Foils.Foil f = Foils.rare(a.sky, t).get(ALGOL);
        String words = "Algol at its faintest: its dim partner star is passing in front of it";
        check(String.format(Locale.US, "Foils: Algol a foil now (worked here from Sky & Telescope's 9 November minimum: %+.0f minutes from one)", mins),
                f != null && Foils.ALGOL.equals(f.code) && words.equals(f.words) && Math.abs(mins) <= 60, String.valueOf(f));
        SkyHunt.Card card = deck.get(ALGOL);
        // (the album's card as it was: the catch changes it in place)
        SkyHunt.Caught k0 = a.hunt.caught.get(ALGOL);
        boolean wasPlain = k0 != null && !Foils.isFoil(k0) && k0.locked;
        int k0points = k0 == null ? -1 : k0.points, k0times = k0 == null ? -1 : k0.times;
        int want = half(card.points), p0 = a.hunt.points;
        Held h = hold(ALGOL, sky.dir("Algol"), "4_algol_ring", true);
        check("Algol, caught on 1 December (checked by the stars then): offered again, \"✦ Foil! +" + want + "\" (half its " + card.points
                        + ", rounded up to 5), round the rainbow", wasPlain && !h.words.isEmpty() && allEqual(h.words, "✦ Foil! +" + want) && rainbow(h),
                h.words.size() + " frames: " + distinct(h.words) + "; " + rainbowWords(h));
        SkyHunt.Outcome o = h.o;
        SkyHunt.Caught k = Hunt.load(app, 1).caught.get(ALGOL);
        check("caught: +" + want + " and the foil, kept with the card (" + k0points + " points, then " + (k0points + want) + ")", o != null
                && ALGOL.equals(o.card.id) && !o.fresh && o.foil != null && Foils.ALGOL.equals(o.foil.code) && o.points == want && a.hunt.points - p0 == want
                && k != null && k.points == k0points + want && k.times == k0times + 1 && Foils.ALGOL.equals(k.foil) && k.foilMs == k.lastMs
                && k.firstMs < k.foilMs, (o == null ? "no catch" : o.lines() + ", +" + o.points) + "; " + kept(k));
        dadFoils.add(new String[]{ALGOL, Foils.ALGOL});
        int foils = dadFoils.size();
        java.util.Set<String> kinds = new java.util.HashSet<String>();
        for (String[] x : dadFoils) kinds.add(x[1]);
        String bl = Meteors.text(a.bannerLines);
        boolean shiny = false, rare = false;
        if (o != null) for (SkyHunt.Badge b : o.badges) {
            shiny |= Foils.BADGE_SHINY.equals(b.id);
            rare |= Foils.BADGE_KINDS.equals(b.id);
        }
        check("his " + foils + "th foil, of a " + kinds.size() + "th kind (worked here): Shiny Hunter and Rare Sky, on the banner",
                foils == 5 && kinds.size() == 4 && shiny && rare && Meteors.text(a.bannerTitle).equals("Algol  +" + want) && bl.startsWith("✦ Foil! " + words)
                        && bl.contains("Badge: Shiny Hunter") && bl.contains("Badge: Rare Sky") && a.hunt.badges.containsKey(Foils.BADGE_SHINY)
                        && a.hunt.badges.containsKey(Foils.BADGE_KINDS), Meteors.text(a.bannerTitle) + " / " + bl.replace('\n', '/'));
        String snd = sounds();
        check("the badges' sparkle this time (a badge outranks a foil)", snd.contains("badge") && !snd.contains("foil"), snd);
        gps();
        Window.screenOf(a, "5_algol_banner");
        // Both saw it: Sam hasn't Algol
        FamilyBanner row = (FamilyBanner) a.banner.findViewWithTag(FamilyBanner.TAG);
        Button both = row == null ? null : (Button) row.findViewWithTag("both:2");
        SkyHunt sam0 = Hunt.load(app, 2);
        int sp0 = sam0.points, sw = card.points * (o != null && o.locked ? 2 : 1) + half(card.points);
        if (both != null) both.performClick();
        sky.hand.idle(100);
        SkyHunt sam1 = Hunt.load(app, 2);
        SkyHunt.Caught ks = sam1.caught.get(ALGOL);
        check("✓ Sam: the card and its foil for Sam, at Sam's own points (+" + sw + ")", both != null && !sam0.has(ALGOL) && ks != null && Foils.ALGOL.equals(ks.foil)
                && ks.points == sw && sam1.points - sp0 == sw && ("Sam +" + sw + " ✓").equals(Meteors.text(both)), both == null ? "no ✓ Sam" : Meteors.text(both));
        int dp = a.hunt.points;
        String was = kept(a.hunt.caught.get(ALGOL));
        Held again = hold(ALGOL, sky.dir("Algol"), null, false);
        check("Dad's Algol not offered again (Perseus, round it, his already): never aimed at, nothing caught, the card as it was", nothing(again)
                && a.hunt.points == dp && was.equals(kept(Hunt.load(app, 1).caught.get(ALGOL))), whatHappened(again) + was);
        // Back, as Android sends it: whatever has it, no crash
        android.view.ViewRootImpl vri = a.getWindow().getDecorView().getViewRootImpl();
        OnBackInvokedCallback top = vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
        boolean crashed = false;
        try {
            if (top != null) top.onBackInvoked();
            sky.hand.idle(200);
        } catch (RuntimeException e) {
            crashed = true;
            say("  Back: " + e);
        }
        check("Back on the window: no crash", top != null && !crashed, a.isFinishing() ? "the window closes" : "the window stays");
        if (!a.isDestroyed()) sky.close();
    }

    // ------------------------------------------------------------------------------------------------
    // the Hunt tab

    void huntTab() throws Exception {
        say("== the Hunt tab: Dad's album");
        clock(Meteors.est(17, 10, 0));
        openHunt();
        SkyHunt dad = hs.hunt;
        check("Dad's album shown", dad != null && dad.hunter == 1 && Foils.count(dad) == 5, dad == null ? "none" : Foils.count(dad) + " foils");
        // the sets' foils, counted here
        StringBuilder bad = new StringBuilder();
        int sets = 0;
        for (SkyHunt.Set set : SkyHunt.Set.values()) {
            int n = 0, got = 0;
            List<SkyHunt.Card> cs = deck.of(set);
            for (SkyHunt.Card c : cs) {
                SkyHunt.Caught k = dad.caught.get(c.id);
                if (k != null) got++;
                if (k != null && !k.foil.isEmpty()) n++;
            }
            String want = String.format(Locale.US, "%s · %d of %d", set.title, got, cs.size()) + (n > 0 ? " · ✦ " + n : "");
            TextView t = header(set.title + " · ");
            if (t == null || !want.equals(Meteors.text(t))) bad.append(t == null ? set.title + ": none; " : Meteors.text(t) + " (" + want + "); ");
            if (n > 0) sets++;
        }
        TextView sh = header(SkyHunt.Set.SHOWERS.title + " · ");
        check("each set's header: its foils counted (\"" + (sh == null ? "" : Meteors.text(sh)) + "\"), none where there are none",
                bad.length() == 0 && sets >= 3 && sh != null && Meteors.text(sh).endsWith(" · ✦ 1"), bad.toString());
        // every card's face: its gem and edge in its rarity's colour (dimmed while it's still out there)
        int faces = 0, wrong = 0;
        StringBuilder wr = new StringBuilder();
        java.util.Map<String, Integer> wrongBySet = new java.util.LinkedHashMap<String, Integer>();
        for (SkyHunt.Card c : deck.cards) {
            String why = faceWrong(c, dad.caught.get(c.id));
            faces++;
            if (why == null) continue;
            wrong++;
            Integer v = wrongBySet.get(c.set.name());
            wrongBySet.put(c.set.name(), v == null ? 1 : v + 1);
            if (wr.length() < 600) wr.append(c.id).append(": ").append(why).append("; ");
        }
        check("every card wears its rarity's gem and edge (" + faces + " cards, the rarity worked here from each card's points)", wrong == 0,
                wrong + " wrong, by set " + wrongBySet + ": " + wr);
        // one of each rarity, named
        StringBuilder each = new StringBuilder();
        boolean eachOk = true;
        for (int t = 0; t < TIER_FROM.length; t++) {
            SkyHunt.Card c = oneOf(t, dad);
            if (c == null) {
                eachOk = false;
                each.append(TIER_WORD[t]).append(": none; ");
                continue;
            }
            Foils.Tier ft = Foils.tier(c);
            String why = faceWrong(c, dad.caught.get(c.id));
            eachOk &= why == null && ft.word.equals(TIER_WORD[t]) && ft.gem.equals(TIER_GEM[t]) && (ft.colour | 0xFF000000) == TIER_COLOUR[t];
            each.append(String.format(Locale.US, "%s %s %d points%s: %s; ", TIER_GEM[t], c.id, c.points, dad.has(c.id) ? " (caught)" : "", why == null ? "right" : why));
        }
        check("one of each rarity: Common, Uncommon, Rare, Epic, Legendary, by SkyHunt's points, its gem and colour", eachOk, each.toString());
        // the foils shimmer, the rest don't
        int sheen = 0, plainSheen = 0, marks = 0;
        for (SkyHunt.Card c : deck.cards) {
            SkyHunt.Caught k = dad.caught.get(c.id);
            ImageView iv = face(c);
            boolean s = iv != null && iv.getForeground() instanceof FoilArt.Sheen;
            if (k != null && !k.foil.isEmpty()) {
                if (s) sheen++;
                TextView cw = hs.cellWords.get(c.id);
                if (cw != null && Meteors.text(cw).endsWith(" ✦")) marks++;
            } else if (s) plainSheen++;
        }
        check("each foil's face shimmers and its words end \" ✦\"; no other card shimmers", sheen == 5 && marks == 5 && plainSheen == 0,
                sheen + " shimmering, " + marks + " marked, " + plainSheen + " others shimmering");
        // the picture: the Moon and the planets (two foils, a plain card, the rest still out there in their rarities)
        scrollTo(header(SkyHunt.Set.SOLAR.title + " · "));
        Window.screenOf(hs, "6_album");

        // the Geminids' card opened
        say("== the Geminids' foil card opened");
        View cell = hs.cells.get(GEM);
        if (cell == null) throw new AssertionError("no Geminids cell");
        cell.performClick();
        sky.hand.idle(100);
        SkyHunt.Card gem = deck.get(GEM);
        SkyHunt.Caught kg = dad.caught.get(GEM);
        String words = TIER_GEM[tier(gem.points)] + " " + TIER_WORD[tier(gem.points)] + " card\n✦ Foil: The Geminids at their peak";
        String all = hs.detail == null ? "" : Family.texts(hs.detail);
        check("its words: \"" + words.replace("\n", " / ") + "\", " + kg.points + " points", hs.detail != null && all.contains(words + " | ")
                && all.contains(" · seen 2 times · " + kg.points + " points"), all.replace("\n", " / "));
        FoilArt.Tilt tilt = find(hs.detail, FoilArt.Tilt.class);
        FoilArt.Sheen sheen1 = tilt == null ? null : (FoilArt.Sheen) tilt.getForeground();
        check("its face in its own view, the sheen over it, listening to the phone's tilt (the game rotation vector)", tilt != null && sheen1 != null
                && sky.hand.ssm.hasListener(tilt, sky.hand.game), "");
        if (tilt == null || sheen1 == null) return;
        // held at 40° to the ground, then tilted 20° to the right, then 20° to the left
        tiltTo(40, 0, 3);
        float s0 = sheen1.shift;
        tiltTo(40, 20, 14);
        float right = sheen1.shift;
        Bitmap bRight = drawn(tilt.getParent() instanceof View ? (View) tilt.getParent() : tilt);
        tiltTo(40, -20, 20);
        float left = sheen1.shift;
        Bitmap bLeft = drawn(tilt.getParent() instanceof View ? (View) tilt.getParent() : tilt);
        double moved = difference(bRight, bLeft);
        // by hand: 0.9 of the card's width per quarter turn of roll, from where it was as the card opened
        check("tilted right the rainbow slides one way, left the other (0.9 of a card per quarter turn: 0.70 and 0.30, worked here)",
                Math.abs(s0 - 0.5f) < 0.02 && Math.abs(right - 0.7f) < 0.03 && Math.abs(left - 0.3f) < 0.03,
                String.format(Locale.US, "%.3f level, %.3f right, %.3f left", s0, right, left));
        check("and the card's pixels with it", moved > 2, String.format(Locale.US, "%.1f levels apart on average", moved));
        tiltTo(40, 6, 14);
        Window.screenOf(hs, "7_album_foil_open");
        // Back (as Android 13 and later send it, to the screen's top callback): the card closes, the tilt no longer listened to
        boolean own = top(hs) != null && top(hs) != base;
        String crash = back(hs);
        check("Back closes the card (its own Back while it's open, gone with it), the Hunt tab still there; the tilt no longer listened to", crash == null
                && own && hs.detail == null && !hs.isFinishing() && top(hs) == base && !sky.hand.ssm.hasListener(tilt), (crash != null ? crash
                : hs.detail != null ? "the card still open" : "closed") + (own ? "" : ", no Back of its own") + (hs.isFinishing() ? ", the Hunt tab closing" : ""));
        if (hs.isFinishing()) {
            openHunt();
        }
        // the badges
        View shiny = badge("Shiny Hunter"), rare = badge("Rare Sky"), eclipse = badge("Eclipse Chaser");
        if (shiny != null) ((View) shiny.getParent()).performClick();
        String toast = Family.toast();
        check("Shiny Hunter and Rare Sky earned (lit), Eclipse Chaser not yet; a tap says what earned it", shiny != null && rare != null && eclipse != null
                && ((TextView) shiny).getCurrentTextColor() == SkyHuntActivity.WHITE && ((TextView) rare).getCurrentTextColor() == SkyHuntActivity.WHITE
                && ((TextView) eclipse).getCurrentTextColor() != SkyHuntActivity.WHITE && toast.startsWith("Shiny Hunter (earned): Catch 5 foils"), toast);
        // leaving with the card open and coming back: the page made again from the album, the card still open
        final View c2 = hs.cells.get(GEM);
        if (c2 != null) c2.performClick();
        sky.hand.idle(100);
        FoilArt.Tilt tilt2 = hs.detail == null ? null : find(hs.detail, FoilArt.Tilt.class);
        boolean open = tilt2 != null && sky.hand.ssm.hasListener(tilt2, sky.hand.game);
        hctrl.pause().stop();
        // (as Android hides a stopped screen's window: Robolectric leaves it showing)
        View decor = hs.getWindow().getDecorView();
        decor.setVisibility(View.INVISIBLE);
        sky.hand.idle(100);
        boolean away = tilt2 != null && sky.hand.ssm.hasListener(tilt2);
        hctrl.restart().start().resume();
        decor.setVisibility(View.VISIBLE);
        sky.hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return hs.cells.get(GEM) != null && hs.cells.get(GEM) != c2;
            }
        }, 60_000);
        sky.hand.idle(100);
        boolean backOn = tilt2 != null && sky.hand.ssm.hasListener(tilt2, sky.hand.game);
        check("the card opened again, then the Hunt tab left: the tilt not listened to while it's away, listened to again back", open && !away && backOn,
                (open ? "" : "not listening open; ") + (away ? "still listening away; " : "") + (backOn ? "" : "not listening back"));
        Window.screenOf(hs, null);
        check("come back: no crash, the page made again from the album, its five foils shimmering, the card still open over it",
                hs.hunt != null && Foils.count(hs.hunt) == 5 && hs.cells.get(GEM) != c2 && face(deck.get(GEM)) != null
                        && face(deck.get(GEM)).getForeground() instanceof FoilArt.Sheen && !hs.isFinishing() && hs.detail != null && hs.detail.isShown(), "");
        // Back twice: the card closes, then Android's own Back for the screen
        String crash1 = back(hs);
        boolean closed = hs.detail == null && !hs.isFinishing() && top(hs) == base;
        String crash2 = back(hs);
        check("Back: the card closes; Back again goes to Android's own Back for the screen: no crash", crash1 == null && closed && crash2 == null,
                (crash1 != null ? crash1 + "; " : crash2 != null ? crash2 + "; " : "") + (closed ? "" : "the card not closed first; ")
                        + (hs.isFinishing() ? "the Hunt tab closing" : "the Hunt tab stays (the first screen of its task: Android moves the task back)"));
        check("rotation: the Sky Window and the Hunt tab both keep to portrait (the manifest), nothing to turn", portrait(SkyWindowActivity.class)
                && portrait(SkyHuntActivity.class), "");
        hctrl.pause().stop().destroy();
    }

    /** The callback Android 13 and later send Back to: the screen's top one. */
    static OnBackInvokedCallback top(android.app.Activity x) {
        android.view.ViewRootImpl vri = x.getWindow().getDecorView().getViewRootImpl();
        return vri != null ? vri.getOnBackInvokedDispatcher().getTopCallback() : null;
    }

    /** Back as Android 13 and later send it: to the screen's top callback. Null, or what it threw. */
    String back(android.app.Activity x) {
        try {
            OnBackInvokedCallback top = top(x);
            if (top == null) return "no Back callback";
            top.onBackInvoked();
            sky.hand.idle(100);
            return null;
        } catch (RuntimeException e) {
            say("  Back: " + e);
            return e.toString();
        }
    }

    static boolean portrait(Class<?> c) {
        try {
            return app.getPackageManager().getActivityInfo(new android.content.ComponentName(app, c), 0).screenOrientation
                    == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the window

    /**
     * The window opened and held up to the sky at azimuth {@code az}, {@code alt} up, until it locks onto the camera's
     * stars (away from what the scene hunts: the night picture the lock leaves stays where the camera took it).
     */
    void openWindow(double az, double alt) throws Exception {
        sky.open();
        sky.lock(az, alt);
        sky.cards();
        SkyWindowActivity a = sky.a;
        if (a.lastCatch != null) say("  (held up for the lock, the window caught " + a.lastCatch.card.id + ", +" + a.lastCatch.points + ")");
        // that catch's banner and Family Hunt's offer gone, before the robot's own
        for (int k = 0; k < 40 && a.banner.isShown(); k++) sky.hand.idle(500);
        Thread.sleep(300);
    }

    /**
     * A GPS fix as the phone outdoors gets one every second (stamped when taken, the phone's clock right), fourteen
     * satellites used: the top's second line then (for the pictures: the robot's hand gives the window no GPS otherwise).
     */
    void gps() {
        SkyWindowActivity a = sky.a;
        android.location.LocationManager lm = (android.location.LocationManager) app.getSystemService(android.content.Context.LOCATION_SERVICE);
        android.location.Location l = new android.location.Location(android.location.LocationManager.GPS_PROVIDER);
        l.setLatitude(Meteors.LAT);
        l.setLongitude(Meteors.LON);
        l.setAltitude(20);
        l.setAccuracy(4);
        l.setTime(System.currentTimeMillis());
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        l.setElapsedRealtimeUncertaintyNanos(2e6);
        Shadows.shadowOf(lm).simulateLocation(l);
        android.location.GnssStatus.Builder gb = new android.location.GnssStatus.Builder();
        for (int k = 0; k < 20; k++) {
            gb.addSatellite(android.location.GnssStatus.CONSTELLATION_GPS, k + 1, 35f, 20 + 3 * k, 18 * k, true, true, k < 14, false, 0f, false, 0f);
        }
        Shadows.shadowOf(lm).simulateGnssStatus(gb.build());
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        a.updatePill();
    }

    /** What the window showed while the middle was held on a card until Sky Hunt caught it (or for 2 s if it never did). */
    static final class Held {
        final List<String> words = new ArrayList<String>();
        final List<Integer> colours = new ArrayList<Integer>();
        /** Each frame's hue as the window's clock gave it just before and just after it was drawn (degrees). */
        final List<double[]> hues = new ArrayList<double[]>();
        double most;
        boolean aimed;
        /** Anything else the middle was on, to be caught; the frames with a ring's words. */
        final List<String> others = new ArrayList<String>();
        int rings;
        SkyHunt.Outcome o;
        long from, to;
    }

    /** Held there, nothing happened: nothing aimed at, no ring, nothing caught. */
    static boolean nothing(Held h) {
        return !h.aimed && h.others.isEmpty() && h.rings == 0 && h.o == null;
    }

    static String whatHappened(Held h) {
        return (h.o != null ? "caught " + h.o.lines() + "; " : "") + (h.others.isEmpty() ? "" : "aimed at " + distinct(h.others) + "; ")
                + (h.rings > 0 ? h.rings + " frames with a ring; " : "");
    }

    /** A card as an album keeps it: seen how often, its points, its foil, the last time. */
    static String kept(SkyHunt.Caught k) {
        return k == null ? "missing" : String.format(Locale.US, "seen %d times, %d points, foil %s%s, last %s", k.times, k.points, k.foil.isEmpty() ? "none" : k.foil,
                k.foil.isEmpty() ? "" : " at " + seconds(k.foilMs), seconds(k.lastMs));
    }

    static String seconds(long t) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE d MMM h:mm:ss a", Locale.US);
        f.setTimeZone(ET);
        return f.format(new java.util.Date(t));
    }

    Held hold(String id, double[] dir, String shot, boolean slow) throws Exception {
        SkyWindowActivity a = sky.a;
        SkyHunt.Outcome before = a.lastCatch;
        sky.aimAt(dir, sky.cy());
        Field.clearSounds();
        Held h = new Held();
        h.from = Hunters.now();
        boolean shotDone = shot == null;
        for (int k = 0; k < 40 && a.lastCatch == before; k++) {
            sky.hand.sensors(sky.hand.held, 2);
            // (a moment between frames, so the ring's colour has time to move round the rainbow)
            if (slow) Thread.sleep(60);
            long t0 = a.now();
            Words w = drawRing();
            long t1 = a.now();
            boolean on = a.aiming != null && id.equals(a.aiming.card.id);
            h.aimed |= on;
            if (on) {
                h.most = Math.max(h.most, a.aimProgress);
                int i = w.ring();
                if (i >= 0) {
                    h.words.add(w.said.get(i));
                    h.colours.add(w.colours.get(i));
                    h.hues.add(new double[]{hueAt(t0), hueAt(t1)});
                }
                if (!shotDone && a.aimProgress >= 0.6) {
                    gps();
                    Window.screenOf(a, shot);
                    shotDone = true;
                }
            } else if (a.aiming != null) {
                h.others.add(a.aiming.card.id);
            }
            h.rings += w.ring() >= 0 ? 1 : 0;
        }
        sky.hand.idle(100);
        h.to = Hunters.now();
        h.o = a.lastCatch != before ? a.lastCatch : null;
        return h;
    }

    /** A canvas that writes down the words drawn on it, and their colours, as it draws them. */
    static final class Words extends Canvas {
        final List<String> said = new ArrayList<String>();
        final List<Integer> colours = new ArrayList<Integer>();

        Words(Bitmap b) {
            super(b);
        }

        void note(String s, Paint p) {
            said.add(s);
            colours.add(p.getColor());
        }

        @Override
        public void drawText(String text, float x, float y, Paint paint) {
            note(text, paint);
            super.drawText(text, x, y, paint);
        }

        @Override
        public void drawText(String text, int start, int end, float x, float y, Paint paint) {
            note(text.substring(start, end), paint);
            super.drawText(text, start, end, x, y, paint);
        }

        @Override
        public void drawText(CharSequence text, int start, int end, float x, float y, Paint paint) {
            note(text.subSequence(start, end).toString(), paint);
            super.drawText(text, start, end, x, y, paint);
        }

        /** The ring's words: the last drawn that look like them (-1: none). */
        int ring() {
            for (int i = said.size() - 1; i >= 0; i--) if (RING.matcher(said.get(i)).matches()) return i;
            return -1;
        }
    }

    /** The window drawn once (as the screen draws it) on a canvas that writes down its words. */
    Words drawRing() {
        SkyWindowActivity a = sky.a;
        int w = a.window.getWidth(), h = a.window.getHeight();
        if (frame == null || frame.getWidth() != w || frame.getHeight() != h) frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        frame.eraseColor(0xFF000000);
        Words c = new Words(frame);
        a.window.draw(c);
        return c;
    }

    /** Sky Hunt's sounds made since they were cleared (each is made as it first plays), once one has been. */
    String sounds() throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            boolean any = false;
            for (short[] s : Field.made()) any |= s != null;
            if (any) break;
            Thread.sleep(20);
        }
        Thread.sleep(200);
        StringBuilder b = new StringBuilder();
        short[][] m = Field.made();
        for (int i = 0; i < m.length; i++) if (m[i] != null) b.append(b.length() > 0 ? ", " : "").append(soundNames[i]);
        return b.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // the Hunt tab's pieces

    void openHunt() throws Exception {
        if (hctrl != null && !hs.isDestroyed()) hctrl.pause().stop().destroy();
        hctrl = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        hs = hctrl.get();
        waitFilled();
        // Back with nothing over the page: Android's own for the screen
        base = top(hs);
    }

    void waitFilled() throws Exception {
        sky.hand.waitFor(new Meteors.Until() {
            @Override
            public boolean done() {
                return hs.filled && hs.hunt != null;
            }
        }, 60_000);
        if (!hs.filled) throw new AssertionError("the Hunt tab never filled");
        sky.hand.idle(50);
        Window.screenOf(hs, null);
    }

    /** A set's header: the first words on the page starting so. */
    TextView header(String start) {
        List<TextView> ts = new ArrayList<TextView>();
        Window.texts(hs.root, ts);
        for (TextView t : ts) if (Meteors.text(t).startsWith(start)) return t;
        return null;
    }

    /** The page scrolled so these words are near its top (a set's header: its cards under it). */
    void scrollTo(View t) {
        if (t == null) return;
        int y = 0;
        for (View v = t; v != null && v != hs.col; v = v.getParent() instanceof View ? (View) v.getParent() : null) y += v.getTop();
        hs.scroll.scrollTo(0, Math.max(0, y - hs.dp(12)));
        sky.hand.idle(50);
    }

    /** A badge's name on the page. */
    View badge(String name) {
        List<TextView> ts = new ArrayList<TextView>();
        Window.texts(hs.root, ts);
        for (TextView t : ts) if (name.equals(Meteors.text(t)) && t.getParent() instanceof View && ((View) t.getParent()).hasOnClickListeners()) return t;
        return null;
    }

    /** A card's face on the page (its cell's picture). */
    ImageView face(SkyHunt.Card c) {
        ViewGroup l = hs.cells.get(c.id);
        return l != null && l.getChildCount() > 0 && l.getChildAt(0) instanceof ImageView ? (ImageView) l.getChildAt(0) : null;
    }

    /** Why a card's face on the page has the wrong gem or edge for its rarity (null: right). */
    String faceWrong(SkyHunt.Card c, SkyHunt.Caught k) {
        ImageView iv = face(c);
        Drawable d = iv == null ? null : iv.getDrawable();
        Bitmap b = d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : null;
        if (b == null) return "no face";
        int px = b.getWidth(), t = tier(c.points);
        boolean caught = k != null;
        int gem = caught ? TIER_COLOUR[t] : mix(TIER_COLOUR[t], OUT_GREY, 0.4f), edge = caught ? TIER_COLOUR[t] : mix(TIER_COLOUR[t], OUT_GREY, 0.55f);
        float sw = Math.max(2f, px * 0.025f);
        int g = b.getPixel(Math.round(px * 0.15f), Math.round(px * 0.15f)), e = b.getPixel(px / 2, Math.round(px - sw / 2));
        boolean okG = near(g, gem), okE = near(e, edge);
        if (okG && okE) return null;
        return String.format(Locale.US, "%s (%d points)%s: gem %06X (%06X), edge %06X (%06X)", TIER_WORD[t], c.points, caught ? "" : " still out", g & 0xFFFFFF,
                gem & 0xFFFFFF, e & 0xFFFFFF, edge & 0xFFFFFF);
    }

    /** A card of rarity t: one Dad has if there is one, else one still out there in a set of mixed rarities. */
    SkyHunt.Card oneOf(int t, SkyHunt h) {
        SkyHunt.Card out = null;
        for (SkyHunt.Card c : deck.cards) {
            if (tier(c.points) != t) continue;
            if (h.has(c.id)) return c;
            if (out == null || c.set == SkyHunt.Set.SOLAR || c.set == SkyHunt.Set.SATS) out = c;
        }
        return out;
    }

    /** The phone held at {@code pitchDeg} to the ground, rolled {@code rollDeg} about its long side: n readings of the game rotation vector. */
    void tiltTo(double pitchDeg, double rollDeg, int n) {
        double a = Math.toRadians(pitchDeg), r = Math.toRadians(rollDeg);
        // device into the world: about its short side by a, then its long side by r
        double[] rx = {1, 0, 0, 0, Math.cos(a), -Math.sin(a), 0, Math.sin(a), Math.cos(a)};
        double[] ry = {Math.cos(r), 0, Math.sin(r), 0, 1, 0, -Math.sin(r), 0, Math.cos(r)};
        double[] m = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int q = 0; q < 3; q++) m[3 * i + j] += rx[3 * i + q] * ry[3 * q + j];
        float[] v = Window.quat(m);
        for (int k = 0; k < n; k++) {
            sky.hand.ssm.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(sky.hand.game).setValues(v)
                    .setTimestamp(SystemClock.elapsedRealtimeNanos()).build());
            sky.hand.idle(20);
        }
    }

    static Bitmap drawn(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new Canvas(b));
        return b;
    }

    /** The mean difference of two pictures' channels (0 to 255). */
    static double difference(Bitmap x, Bitmap y) {
        if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) return -1;
        long sum = 0;
        int n = 0;
        for (int j = 0; j < x.getHeight(); j += 2) {
            for (int i = 0; i < x.getWidth(); i += 2) {
                int p = x.getPixel(i, j), q = y.getPixel(i, j);
                sum += Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)) + Math.abs(((p >> 8) & 255) - ((q >> 8) & 255)) + Math.abs((p & 255) - (q & 255));
                n += 3;
            }
        }
        return n == 0 ? 0 : sum / (double) n;
    }

    @SuppressWarnings("unchecked")
    static <T> T find(View v, Class<T> c) {
        if (c.isInstance(v)) return (T) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                T t = find(g.getChildAt(i), c);
                if (t != null) return t;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // worked here

    /** The robots' clocks (the window's and the family's) at t. */
    static void clock(long t) {
        long d = t - System.currentTimeMillis();
        SkyWindowActivity.robotAheadMs = d;
        Hunters.robotAheadMs = d;
    }

    /** y-mo-d h:mi in Philadelphia. */
    static long et(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    /** UTC moments. */
    static final class Date {
        static long utc(int y, int mo, int d, int h, int mi) {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            c.clear();
            c.set(y, mo - 1, d, h, mi, 0);
            return c.getTimeInMillis();
        }
    }

    /** A card's rarity by the 3.11 notes: Common to 20, Uncommon 25 to 45, Rare 50 to 95, Epic 100 to 195, Legendary 200 and up. */
    static int tier(int points) {
        int t = 0;
        for (int i = 0; i < TIER_FROM.length; i++) if (points >= TIER_FROM[i]) t = i;
        return t;
    }

    /** Half a card's points, rounded up to 5. */
    static int half(int points) {
        return (points + 9) / 10 * 5;
    }

    /** Hours from the Geminids' peak (negative before it): the Sun's longitude then against the peak's, a day a degree less a bit. */
    static double hoursFromPeak(long t) {
        MeteorShowers.Shower g = MeteorShowers.byCode("GEM");
        double d = MeteorShowers.solarLongitude(Astro.jdUtc(t)) - g.peak;
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d * 365.2422 / 360 * 24;
    }

    /** Minutes from Algol's nearest minimum, by Sky & Telescope's published one and the period. */
    static double minutesFromAlgolMinimum(long t) {
        double days = (t - ALGOL_PUBLISHED) / 86400_000.0;
        double n = Math.rint(days / ALGOL_DAYS);
        return (days - n * ALGOL_DAYS) * 24 * 60;
    }

    /** The ring's hue at the window's clock t: once round the rainbow every 3 s (degrees). */
    static double hueAt(long t) {
        return (t % 3000) / 3000.0 * 360;
    }

    /** Every frame's colour: pastel (45% saturated, full brightness), its hue the window's clock's as the frame was drawn; and it moves. */
    static boolean rainbow(Held h) {
        if (h.colours.size() < 4) return false;
        double lo = 360, hi = 0;
        for (int i = 0; i < h.colours.size(); i++) {
            double[] hsv = hsv(h.colours.get(i));
            double[] w = h.hues.get(i);
            if (Math.abs(hsv[1] - 0.45) > 0.03 || hsv[2] < 0.97) return false;
            if (!between(hsv[0], w[0] - 3, w[1] + 3)) return false;
            lo = Math.min(lo, hsv[0]);
            hi = Math.max(hi, hsv[0]);
        }
        return hi - lo > 20;
    }

    static String rainbowWords(Held h) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < h.colours.size() && i < 12; i++) {
            double[] hsv = hsv(h.colours.get(i));
            b.append(String.format(Locale.US, "%.0f°(%.0f-%.0f) %.2f %.2f; ", hsv[0], h.hues.get(i)[0], h.hues.get(i)[1], hsv[1], hsv[2]));
        }
        return h.colours.size() + " frames: " + b;
    }

    /** x within [a, b] going round the circle (degrees). */
    static boolean between(double x, double a, double b) {
        double span = ((b - a) % 360 + 360) % 360, off = ((x - a) % 360 + 360) % 360;
        return off <= span;
    }

    static double[] hsv(int c) {
        double r = ((c >> 16) & 255) / 255.0, g = ((c >> 8) & 255) / 255.0, b = (c & 255) / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min, hue = 0;
        if (d > 0) {
            if (max == r) hue = 60 * (((g - b) / d) % 6);
            else if (max == g) hue = 60 * ((b - r) / d + 2);
            else hue = 60 * ((r - g) / d + 4);
        }
        if (hue < 0) hue += 360;
        return new double[]{hue, max == 0 ? 0 : d / max, max};
    }

    static int mix(int a, int b, float f) {
        int r = Math.round(((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f), g = Math.round(((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bl = Math.round((a & 255) * (1 - f) + (b & 255) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** Two colours the same to within a face's 16-bit colour (a few levels a channel). */
    static boolean near(int x, int y) {
        return Math.abs(((x >> 16) & 255) - ((y >> 16) & 255)) <= 9 && Math.abs(((x >> 8) & 255) - ((y >> 8) & 255)) <= 6 && Math.abs((x & 255) - (y & 255)) <= 9;
    }

    static boolean allEqual(List<String> l, String want) {
        for (String s : l) if (!want.equals(s)) return false;
        return true;
    }

    static boolean allColour(List<Integer> l, int want) {
        for (int c : l) if ((c | 0xFF000000) != (want | 0xFF000000)) return false;
        return !l.isEmpty();
    }

    static String distinct(List<String> l) {
        return new java.util.LinkedHashSet<String>(l).toString();
    }
}
