package com.brandon.nightsky;

import android.app.Application;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Switch;

import com.brandon.nightsky.processing.AlbumPages;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.TradingCards;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * 3.12 trading cards and the Family Album on the Hunt tab, two hunters (Dad and Sam) at 40° N 75° W in the week of 11
 * January 2027: Dad's Jupiter (a foil), Sam's "Water to 0.1%" measured on three days in the Rainbow Lab's way (its index on
 * the back, a bronze ribbon), a cloud with its cyanometer, and the Moon both saw. Sam's card opens as a trading card with
 * his name in his colour; tapped, its back; Share this card asks first, saves the card in Pictures/NightSky with nothing
 * about where or when in the file, and offers Android's share sheet a JPEG; with names hidden the next one has no name.
 * Show my cards: the rarest first, Dad's foil with its tilt. The Family Album's week, and Make the album page; on 21 March,
 * Our winter. The screens and the cards are drawn to PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w448dp-h997dp-port-xhdpi")
public class Cards {
    static final double LAT = 40, LON = -75;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    static final String NOTE1 = "Water's index 1.3341 ± 0.0009", NOTE3 = "Water's index 1.3336 ± 0.0007";
    static int failed, passed;
    static Application app;
    static File out;

    interface Until {
        boolean done() throws Exception;
    }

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
    public void cards() throws Exception {
        long started = System.currentTimeMillis();
        TimeZone.setDefault(ET);
        out = new File(System.getProperty("shots.out", "build/robo"), "cards");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        FakeMediaStore.install(new File(out, "media"));
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION);
        app.getApplicationInfo().setEnableOnBackInvokedCallback(true);
        Prefs prefs = new Prefs(app);
        // nothing asked of the internet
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
        try {
            catches();
            SkyHuntActivity hs = huntTab();
            showMyCards(hs);
            album(hs);
            ourWinter();
        } finally {
            QuestBook.robotAheadMs = 0;
            Hunters.robotAheadMs = 0;
        }
        say(String.format(Locale.US, "==== %d problems, %d checks passed (%.0f s)", failed, passed, (System.currentTimeMillis() - started) / 1000.0));
        if (failed == 0) say("ALL PASS");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    /** The robot's clock (the quests' and the family's, together) at {@code h}:{@code m} on day {@code d} of month {@code mo} of 2027, Eastern. */
    static void clock(int mo, int d, int h, int m) {
        Calendar c = Calendar.getInstance(ET, Locale.US);
        c.clear();
        c.set(2027, mo - 1, d, h, m, 0);
        QuestBook.robotAheadMs = c.getTimeInMillis() - System.currentTimeMillis();
        Hunters.robotAheadMs = QuestBook.robotAheadMs;
    }

    // ------------------------------------------------------------------------------------------------
    // the week's catches

    /** Dad's Jupiter (made a foil, as at opposition); Sam's water three days running, a cloud, the Moon both saw. */
    void catches() throws Exception {
        say("== the week of 11 January 2027: Dad and Sam");
        Hunters.begin(app, "Dad", "Sam");
        SkyHunt.Deck deck = Hunt.deck(app);
        if (deck == null) throw new AssertionError("no deck");
        clock(1, 11, 19, 30);
        SkyHunt.Outcome oj = Hunt.catchDay(app, "planet:Jupiter", jupiterPic());
        synchronized (Hunt.class) {
            SkyHunt dad = Hunt.load(app, 1);
            SkyHunt.Caught kj = dad.caught.get("planet:Jupiter");
            if (kj != null) {
                kj.foil = Foils.OPPOSITION;
                kj.foilMs = kj.firstMs;
                Hunt.save(app, dad);
            }
        }
        Hunters.switchTo(app, 2);
        clock(1, 12, 15, 40);
        Hunt.catchDay(app, "bow:index2", rainbowPic(), NOTE1);
        clock(1, 13, 16, 5);
        Hunt.catchDay(app, "bow:index2", rainbowPic(), null);
        clock(1, 14, 15, 50);
        Hunt.catchDay(app, "bow:index2", rainbowPic(), NOTE3);
        clock(1, 14, 16, 30);
        Hunt.catchDay(app, "cloud:cu", cloudPic(), TradingCards.cloudNote(27, 0.25));
        clock(1, 14, 18, 2);
        Bitmap mp = moonPic();
        SkyHunt.Outcome om = Hunt.catchDay(app, "moon", mp);
        SkyHunt.Outcome ob = Hunters.bothSaw(app, deck, Hunt.load(app, 2), 1, om, QuestBook.now(), mp);
        mp.recycle();
        SkyHunt dad = Hunt.load(app, 1), sam = Hunt.load(app, 2);
        SkyHunt.Caught kw = sam.caught.get("bow:index2");
        check("caught: Dad's Jupiter (a foil) and the Moon (both saw it); Sam's water on three days, its newest measurement kept, a cloud, the Moon",
                oj != null && ob != null && dad.caught.keySet().containsAll(java.util.Arrays.asList("planet:Jupiter", "moon")) && Foils.isFoil(dad.caught.get("planet:Jupiter"))
                        && kw != null && kw.days == 3 && kw.times == 3 && NOTE3.equals(kw.note) && sam.caught.containsKey("cloud:cu") && sam.caught.containsKey("moon"),
                dad.caught.keySet() + " / " + sam.caught.keySet() + (kw == null ? "" : ", water: " + kw.days + " days, \"" + kw.note + "\""));
    }

    // ------------------------------------------------------------------------------------------------
    // the Hunt tab: the section, a card, its back, Share

    SkyHuntActivity huntTab() throws Exception {
        say("== Sam's Hunt tab: Trading cards; his water card opened, turned over, shared");
        ActivityController<SkyHuntActivity> ctrl = Robolectric.buildActivity(SkyHuntActivity.class).setup();
        final SkyHuntActivity hs = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return hs.filled && hs.hunt != null && hs.col.findViewWithTag(CardViews.SECTION) != null;
            }
        }, 120_000);
        View section = hs.col.findViewWithTag(CardViews.SECTION);
        String sw = com.brandon.nightsky.Family.texts(section);
        check("the Hunt tab's Trading cards: Sam's three cards to show a friend, a ribbon, Show my cards and The Family Album", section != null
                && sw.contains("3 cards to show a friend · 1 ribbon") && hs.col.findViewWithTag(CardViews.SHOW) != null
                && hs.col.findViewWithTag(CardViews.ALBUM) != null, sw);
        waitFor(new Until() {
            @Override
            public boolean done() {
                return false;
            }
        }, 1500); // the three small cards, drawn off the main thread
        Quests.scrollTo(hs, section);
        Window.screenOf(hs, "1_hunt_tab_cards");
        // his water card opened
        View cell = hs.cells.get("bow:index2");
        if (cell == null) throw new AssertionError("no water cell");
        cell.performClick();
        idle(200);
        CardViews.Flip f = flipIn(hs.detail);
        String all = com.brandon.nightsky.Family.texts(hs.detail);
        int samCol = Hunters.family(app).hunter(2).colour | 0xFF000000;
        int named = f == null || f.bmp == null ? -1 : near(f.bmp, 70, 1390, 640, 1455, samCol);
        check("opened: its trading card (1080 × 1512), Sam's name on it in his colour, the 3.11 words still under it, Share this card",
                f != null && f.bmp != null && f.bmp.getWidth() == CardArt.W && f.bmp.getHeight() == CardArt.H && "Sam".equals(f.face.hunter)
                        && f.face.hunterColour == samCol && named > 300 && String.valueOf(f.holder.getContentDescription()).contains("Sam's card")
                        && all.contains("Legendary card") && hs.detail.findViewWithTag(CardViews.SHARE) != null,
                (f == null ? "no card" : f.face.hunter + ", " + named + " px of his colour") + " / " + all.replace("\n", " / "));
        Window.screenOf(hs, "2_card_open");
        if (f != null) Moon.save(f.bmp, "2b_card_front");
        // tapped: its back
        if (f != null) f.holder.performClick();
        idle(700);
        String backWords = f == null ? "" : String.valueOf(f.holder.getContentDescription());
        check("tapped: its back, a fact, Sam's measurement (\"" + NOTE3 + "\"), seen on 3 days, the bronze ribbon", f != null && f.back
                && backWords.contains("Your measurement: " + NOTE3) && backWords.contains("Seen on 3 days") && backWords.contains("A bronze ribbon")
                && f.face.ribbons == 1 && !f.face.fact.isEmpty(), backWords);
        Window.screenOf(hs, "3_card_back");
        if (f != null) Moon.save(f.bmp, "3b_card_back");
        if (f != null) f.holder.performClick();
        idle(700);
        // Share: asked the first time
        Shadows.shadowOf(hs).getNextStartedActivity();
        Button share = (Button) hs.detail.findViewWithTag(CardViews.SHARE);
        share.performClick();
        idle(100);
        View ask = hs.root.findViewWithTag(CardViews.ASK);
        String aw = com.brandon.nightsky.Family.texts(ask);
        check("Share the first time: asked, exactly: \"" + CardViews.QUESTION + "\", the switch to hide names, nothing shared yet", ask != null
                && aw.startsWith(CardViews.QUESTION + " | ") && aw.contains(CardViews.HIDE_WORDS) && Moon.button((ViewGroup) ask, "Share it") != null
                && Shadows.shadowOf(hs).peekNextStartedActivity() == null && FakeMediaStore.rows.isEmpty(), aw);
        Window.screenOf(hs, "4_share_asked");
        int rows0 = FakeMediaStore.rows.size();
        Moon.button((ViewGroup) ask, "Share it").performClick();
        Intent sent = waitShare(hs);
        Uri u = sent == null ? null : (Uri) sent.getParcelableExtra(Intent.EXTRA_STREAM);
        File file = u == null ? null : FakeMediaStore.file(u);
        ContentValues row = u == null ? null : FakeMediaStore.rows.get(android.content.ContentUris.parseId(u));
        Bitmap shared = file == null ? null : BitmapFactory.decodeFile(file.getPath());
        int sharedName = shared == null ? -1 : near(shared, 70, 1390, 640, 1455, samCol);
        check("Share it: the card saved in Pictures/NightSky (NightSky_card_bow_index2.jpg, 1080 × 1512, Sam's name on it), the share sheet "
                + "offered it: image/jpeg, EXTRA_STREAM, read permission granted", sent != null && Intent.ACTION_SEND.equals(sent.getAction())
                && "image/jpeg".equals(sent.getType()) && (sent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0 && file != null
                && "NightSky_card_bow_index2.jpg".equals(FakeMediaStore.name(u)) && row != null
                && String.valueOf(row.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)).startsWith(MediaSaver.PICTURES_DIR) && shared != null
                && shared.getWidth() == CardArt.W && shared.getHeight() == CardArt.H && sharedName > 300 && FakeMediaStore.rows.size() == rows0 + 1
                && hs.root.findViewWithTag(CardViews.ASK) == null, (u == null ? "nothing shared" : FakeMediaStore.name(u)) + ", " + sharedName
                + " px of his colour, " + sent);
        check("nothing about where or when in the file: no Exif at all", file != null && !hasExif(file), file == null ? "" : file.getName());
        Moon.save(shared, "4b_shared_card");
        // names hidden: asked no more, no name on the next
        Switch hide = ask == null ? null : com.brandon.nightsky.Foil.find(ask, Switch.class);
        if (hide != null) hide.setChecked(true);
        else CardViews.prefs(app).edit().putBoolean(CardViews.HIDE, true).apply();
        share.performClick();
        Intent sent2 = waitShare(hs);
        Uri u2 = sent2 == null ? null : (Uri) sent2.getParcelableExtra(Intent.EXTRA_STREAM);
        File file2 = u2 == null ? null : FakeMediaStore.file(u2);
        Bitmap shared2 = file2 == null ? null : BitmapFactory.decodeFile(file2.getPath());
        int hidden = shared2 == null ? -1 : near(shared2, 70, 1390, 640, 1455, samCol);
        int onScreen = f == null || f.bmp == null ? -1 : near(f.bmp, 70, 1390, 640, 1455, samCol);
        check("\"Hide names on shared cards\" on: asked no more, the next card shared with no name on it (the card on the screen keeps his)",
                hide != null && CardViews.hideNames(app) && sent2 != null && hs.root.findViewWithTag(CardViews.ASK) == null && shared2 != null
                        && hidden >= 0 && hidden < 20 && onScreen > 300, hidden + " px of his colour shared, " + onScreen + " on the screen");
        Moon.save(shared2, "4c_shared_no_name");
        CardViews.prefs(app).edit().putBoolean(CardViews.HIDE, false).apply();
        hs.closeDetail();
        idle(100);
        check("closed: its bitmap let go", f != null && f.bmp == null && hs.detail == null, "");
        return hs;
    }

    // ------------------------------------------------------------------------------------------------
    // Show my cards

    void showMyCards(SkyHuntActivity hs) throws Exception {
        say("== Show my cards: Sam's, then Dad's");
        Shadows.shadowOf(hs).getNextStartedActivity();
        ((Button) hs.col.findViewWithTag(CardViews.SHOW)).performClick();
        Intent in = Shadows.shadowOf(hs).getNextStartedActivity();
        check("Show my cards opens its own screen", in != null && in.getComponent() != null && in.getComponent().getClassName().equals(CardsActivity.class.getName()),
                String.valueOf(in));
        if (in == null) return;
        ActivityController<CardsActivity> ctrl = Robolectric.buildActivity(CardsActivity.class, in).setup();
        final CardsActivity a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.ready;
            }
        }, 60_000);
        SkyHunt sam = Hunt.load(app, 2);
        List<String> want = ids(TradingCards.order(sam, Hunt.deck(app))), got = ids(a.order);
        check("Sam's cards, the rarest first (his Legendary water), then the newest: " + got, got.equals(want) && !got.isEmpty()
                && got.get(0).equals("bow:index2") && a.count.getText().toString().startsWith("1 of 3") && "Sam".equals(a.flip.face.hunter)
                && a.title.getText().toString().equals("Sam's cards"), got + " / " + want + ", " + a.count.getText());
        Window.screenOf(a, "5_show_my_cards");
        a.next.performClick();
        idle(300);
        check("› : the next card", a.at == 1 && a.count.getText().toString().startsWith("2 of 3") && a.flip.card.id.equals(got.size() > 1 ? got.get(1) : ""),
                a.count.getText().toString());
        // Dad's chip: his cards, his foil first, its sheen moving with the tilt
        Button dadChip = Moon.button(a.chips, "Dad");
        if (dadChip != null) dadChip.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.ready && a.hunter == 1;
            }
        }, 30_000);
        idle(200);
        FoilArt.Tilt tilt = com.brandon.nightsky.Foil.find(a.flip.holder, FoilArt.Tilt.class);
        check("Dad's chip: Dad's cards, his Jupiter foil first with its tilting sheen, his name in his colour", a.hunter == 1 && a.flip.card != null
                && a.flip.card.id.equals("planet:Jupiter") && a.flip.face.isFoil && "Dad".equals(a.flip.face.hunter) && tilt != null
                && a.title.getText().toString().equals("Dad's cards") && com.brandon.nightsky.Foil.find(a.root, Switch.class) != null,
                a.flip.card == null ? "none" : a.flip.card.id + ", " + a.flip.face.hunter + (tilt == null ? ", no tilt" : ""));
        Window.screenOf(a, "6_dads_foil");
        Moon.save(a.flip.bmp, "6b_dads_foil_card");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // the Family Album

    void album(SkyHuntActivity hs) throws Exception {
        say("== the Family Album: the week of 11 January; Make the album page");
        Shadows.shadowOf(hs).getNextStartedActivity();
        ((Button) hs.col.findViewWithTag(CardViews.ALBUM)).performClick();
        Intent in = Shadows.shadowOf(hs).getNextStartedActivity();
        if (in == null || in.getComponent() == null || !in.getComponent().getClassName().equals(AlbumActivity.class.getName())) {
            check("The Family Album opens its own screen", false, String.valueOf(in));
            return;
        }
        ActivityController<AlbumActivity> ctrl = Robolectric.buildActivity(AlbumActivity.class, in).setup();
        final AlbumActivity a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.ready;
            }
        }, 60_000);
        AlbumPages.Page p = a.page;
        int moonBoth = 0;
        if (p != null) for (AlbumPages.Column c : p.columns) for (AlbumPages.Slot s : c.all) if (s.card.id.equals("moon") && s.both) moonBoth++;
        check("this week's page: \"Week of 11 January\", Dad's row and Sam's, the Moon both saw in each, its line", p != null && "Week of 11 January".equals(p.title)
                && p.columns.size() == 2 && moonBoth == 2 && p.line.contains("catches together") && p.line.contains("both: the Moon")
                && a.shown != null && a.shown.getWidth() == CardArt.PAGE_W && a.shown.getHeight() == CardArt.PAGE_H
                && a.winter.getVisibility() == View.GONE, p == null ? "none" : p.line);
        Window.screenOf(a, "7_album_week");
        Moon.save(a.shown, "7b_album_page");
        int rows0 = FakeMediaStore.rows.size();
        a.make.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.saved != null;
            }
        }, 30_000);
        String name = a.saved == null ? null : FakeMediaStore.name(a.saved);
        File f = a.saved == null ? null : FakeMediaStore.file(a.saved);
        Bitmap back = f == null ? null : BitmapFactory.decodeFile(f.getPath());
        check("Make the album page: a new picture in Pictures/NightSky (NightSky_album_week_of_2027-01-11.jpg, 1080 × 1920)", a.saved != null
                && FakeMediaStore.rows.size() == rows0 + 1 && "NightSky_album_week_of_2027-01-11.jpg".equals(name) && back != null
                && back.getWidth() == CardArt.PAGE_W && back.getHeight() == CardArt.PAGE_H && com.brandon.nightsky.Family.toast().startsWith("Saved in your photos"),
                name + ", " + com.brandon.nightsky.Family.toast());
        ctrl.pause().stop().destroy();
    }

    /** 21 March: Our winter, the twelve best of 21 December to 20 March across the family. */
    void ourWinter() throws Exception {
        say("== 21 March 2027: Our winter");
        clock(3, 21, 10, 0);
        ActivityController<AlbumActivity> ctrl = Robolectric.buildActivity(AlbumActivity.class).setup();
        final AlbumActivity a = ctrl.get();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.ready;
            }
        }, 60_000);
        boolean offered = a.winter.getVisibility() == View.VISIBLE;
        a.winter.performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return a.ready && a.showingWinter;
            }
        }, 60_000);
        AlbumPages.Page p = a.page;
        List<String> ids = new ArrayList<String>();
        boolean moonBoth = false;
        if (p != null) {
            for (AlbumPages.Slot s : p.best) {
                ids.add(s.card.id);
                if (s.card.id.equals("moon")) moonBoth = s.both && s.hunters.size() == 2;
            }
        }
        check("Our winter offered from 20 March, its page: the family's four different cards, the Moon once, both saw it", offered && p != null && p.winter
                && ids.size() == 4 && ids.containsAll(java.util.Arrays.asList("bow:index2", "planet:Jupiter", "moon", "cloud:cu")) && moonBoth
                && "21 December 2026 – 20 March 2027".equals(p.dates), p == null ? "none" : ids + ", " + p.line);
        Window.screenOf(a, "8_our_winter");
        Moon.save(a.shown, "8b_our_winter_page");
        ctrl.pause().stop().destroy();
    }

    // ------------------------------------------------------------------------------------------------
    // helpers

    static List<String> ids(List<SkyHunt.Card> cs) {
        List<String> out = new ArrayList<String>();
        for (SkyHunt.Card c : cs) out.add(c.id);
        return out;
    }

    static CardViews.Flip flipIn(View v) {
        if (v == null) return null;
        if (v.getTag() instanceof CardViews.Flip) return (CardViews.Flip) v.getTag();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                CardViews.Flip f = flipIn(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    /** Pixels in a box within 40 levels of a colour (a name drawn in it). */
    static int near(Bitmap b, int x0, int y0, int x1, int y1, int col) {
        int n = 0;
        for (int y = Math.max(0, y0); y < Math.min(b.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(b.getWidth(), x1); x++) {
                int p = b.getPixel(x, y);
                if (Math.abs(Color.red(p) - Color.red(col)) < 40 && Math.abs(Color.green(p) - Color.green(col)) < 40
                        && Math.abs(Color.blue(p) - Color.blue(col)) < 40) n++;
            }
        }
        return n;
    }

    /** Whether a JPEG holds an Exif block (APP1, "Exif"). */
    static boolean hasExif(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 1 << 16)];
            int n = in.read(b);
            for (int i = 0; i + 9 < n; i++) {
                if ((b[i] & 0xFF) == 0xFF && (b[i + 1] & 0xFF) == 0xE1 && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i' && b[i + 7] == 'f') return true;
            }
            return false;
        } finally {
            in.close();
        }
    }

    /** The share sheet started by Share this card (saved on a worker first), its JPEG's Intent; null if none in 30 s. */
    Intent waitShare(final SkyHuntActivity hs) throws Exception {
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Shadows.shadowOf(hs).peekNextStartedActivity() != null;
            }
        }, 30_000);
        Intent started = Shadows.shadowOf(hs).getNextStartedActivity();
        check("the share sheet: Android's chooser, \"Share this card\"", started != null && Intent.ACTION_CHOOSER.equals(started.getAction())
                && "Share this card".equals(String.valueOf(started.getCharSequenceExtra(Intent.EXTRA_TITLE))), String.valueOf(started));
        return Moon.sent(started);
    }

    void idle(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        do {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            Thread.sleep(10);
        } while (System.currentTimeMillis() < end);
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the snapshots (360 × 480, as the camera's are kept)

    static Paint paint() {
        return new Paint(Paint.ANTI_ALIAS_FLAG);
    }

    static void stars(Canvas c, int n, int seed) {
        Paint p = paint();
        Random r = new Random(seed);
        for (int i = 0; i < n; i++) {
            p.setColor(Color.argb(70 + r.nextInt(170), 255, 255, 255));
            c.drawCircle(r.nextFloat() * 360, r.nextFloat() * 480, 0.6f + r.nextFloat() * 1.3f, p);
        }
    }

    /** Jupiter's bands and spot, its four moons in a line. */
    static Bitmap jupiterPic() {
        Bitmap b = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF02040A);
        stars(c, 50, 3);
        Paint p = paint();
        float cx = 180, cy = 240, r = 88;
        c.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, r, Path.Direction.CW);
        c.clipPath(clip);
        int[] bands = {0xFFE9DCC2, 0xFFC99B6C, 0xFFF2E7D0, 0xFFB57D52, 0xFFEFE2C8, 0xFFC48D5D, 0xFFE6D6B8, 0xFFD2AE84};
        for (int i = 0; i < bands.length; i++) {
            p.setColor(bands[i]);
            c.drawRect(cx - r, cy - r + i * 2 * r / bands.length, cx + r, cy - r + (i + 1) * 2 * r / bands.length + 1, p);
        }
        p.setColor(0xFFC2583C);
        c.drawOval(new RectF(cx + 14, cy + 24, cx + 50, cy + 42), p);
        p.setShader(new RadialGradient(cx, cy, r, new int[]{0x00000000, 0x00000000, 0xA0000000}, new float[]{0, 0.68f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        c.restore();
        p.setColor(0xFFF6F1E2);
        float[] xs = {cx - 160, cx - 122, cx + 128, cx + 166};
        for (float x : xs) c.drawCircle(x, cy + (x - cx) * 0.03f, 3.4f, p);
        return b;
    }

    /** A double rainbow over a hill, rain clouds behind. */
    static Bitmap rainbowPic() {
        Bitmap b = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = paint();
        p.setShader(new LinearGradient(0, 0, 0, 480, 0xFF4E5C74, 0xFFA8B7C9, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 360, 480, p);
        p.setShader(null);
        int[] bow = {0xFFFF3D3D, 0xFFFF9A2E, 0xFFFFEE3A, 0xFF4CD964, 0xFF3A8DFF, 0xFF6A4CFF, 0xFFB04CFF};
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7);
        for (int i = 0; i < bow.length; i++) {
            p.setColor((bow[i] & 0x00FFFFFF) | 0xB0000000);
            float rr = 300 - i * 7;
            c.drawArc(new RectF(180 - rr, 520 - rr, 180 + rr, 520 + rr), 180, 180, false, p);
        }
        for (int i = 0; i < bow.length; i++) {
            p.setColor((bow[bow.length - 1 - i] & 0x00FFFFFF) | 0x48000000);
            float rr = 372 - i * 7;
            c.drawArc(new RectF(180 - rr, 520 - rr, 180 + rr, 520 + rr), 180, 180, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF2F4A2B);
        c.drawOval(new RectF(-120, 410, 480, 640), p);
        p.setColor(0xFF243A21);
        c.drawOval(new RectF(150, 430, 560, 620), p);
        return b;
    }

    /** A fair-weather cumulus on a deep blue sky. */
    static Bitmap cloudPic() {
        Bitmap b = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = paint();
        p.setShader(new LinearGradient(0, 0, 0, 480, 0xFF1C5FC2, 0xFF7DB8EE, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 360, 480, p);
        p.setShader(null);
        float[][] puffs = {{120, 270, 58}, {175, 235, 72}, {235, 262, 60}, {275, 290, 42}, {80, 300, 40}, {180, 300, 60}};
        p.setColor(0xFFCFD8E3);
        for (float[] q : puffs) c.drawCircle(q[0], q[1] + 10, q[2], p);
        p.setColor(0xFFFFFFFF);
        for (float[] q : puffs) c.drawCircle(q[0], q[1], q[2] * 0.94f, p);
        p.setColor(0xFFB8C3D0);
        c.drawRect(40, 318, 320, 340, p);
        return b;
    }

    /** A bright Moon, nearly full, its seas. */
    static Bitmap moonPic() {
        Bitmap b = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF040812);
        stars(c, 25, 9);
        Paint p = paint();
        float cx = 180, cy = 240, r = 104;
        p.setShader(new RadialGradient(cx, cy, r * 1.6f, new int[]{0x40A0B4D0, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.6f, p);
        p.setShader(null);
        p.setColor(0xFFE9E7DC);
        c.drawCircle(cx, cy, r, p);
        p.setColor(0xFFB9B7AC);
        float[][] seas = {{-30, -35, 30}, {12, -48, 22}, {30, -8, 26}, {-12, 18, 34}, {-48, 10, 18}, {40, 38, 16}};
        for (float[] s : seas) c.drawCircle(cx + s[0], cy + s[1], s[2], p);
        p.setColor(0xFFF7F5EE);
        c.drawCircle(cx - 20, cy + 70, 7, p);
        p.setShader(new RadialGradient(cx, cy, r, new int[]{0x00000000, 0x00000000, 0x70000000}, new float[]{0, 0.75f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        return b;
    }
}
