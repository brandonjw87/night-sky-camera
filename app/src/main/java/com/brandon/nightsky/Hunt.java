package com.brandon.nightsky;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Sky Hunt on the phone (3.4): the collection kept in the app's preferences (the Sky Window and the Sky Hunt screen
 * share it), the deck made once from the star catalogue, tonight's missions for where you are, and the snapshots of
 * the window taken at each catch.
 */
final class Hunt {
    static final String PREFS = "sky_hunt", KEY = "hunt";
    /** The snapshots' side (px). */
    static final int SNAP = 360;
    private static SkyHunt.Deck deck;
    private static SkyWindow.Catalogue catalogue;

    private Hunt() {}

    static SkyHunt load(Context c) {
        return load(c, Hunters.active(c)); // Family Hunt (3.10): the album of whoever's hunting
    }

    /** Family Hunt (3.10): a hunter's album (hunter 1's is the one kept under "hunt" since 3.4). */
    static SkyHunt load(Context c, int hunter) {
        SkyHunt h = SkyHunt.fromJson(prefs(c).getString(com.brandon.nightsky.processing.Family.albumKey(hunter), ""));
        h.hunter = hunter;
        return h;
    }

    static void save(Context c, SkyHunt h) {
        // Family Hunt (3.10): under its own hunter's key, whoever's hunting now
        prefs(c).edit().putString(com.brandon.nightsky.processing.Family.albumKey(h.hunter), h.toJson()).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The window's catalogue of the stars (made once; slow the first time: off the main thread). Null if unreadable. */
    static synchronized SkyWindow.Catalogue catalogue(Context c) {
        if (catalogue != null) return catalogue;
        BrightStars stars = SkyCatalog.get(c);
        if (stars == null) return null;
        catalogue = new SkyWindow.Catalogue(stars);
        return catalogue;
    }

    /** The Sky Window uses its own catalogue: the same one, kept. */
    static synchronized void adopt(SkyWindow.Catalogue c) {
        if (catalogue == null && c != null) catalogue = c;
    }

    /** Every card (made once: off the main thread). Null if the stars can't be read. */
    static synchronized SkyHunt.Deck deck(Context c) {
        if (deck != null) return deck;
        SkyWindow.Catalogue cat = catalogue(c);
        if (cat == null) return null;
        SkyWindow.Sky any = SkyWindow.sky(cat, System.currentTimeMillis(), 0, 0, true);
        deck = SkyHunt.deck(any, cat.stars);
        return deck;
    }

    /** Tonight's missions for a place, made if tonight's aren't yet (off the main thread). True if they changed. */
    static boolean tonight(Context c, SkyHunt h, Locator.Place p, List<SkyWindow.Pass> passes, long nowMs) {
        String night = SkyHunt.nightOf(nowMs, TimeZone.getDefault());
        if (night.equals(h.night) && !h.missions.isEmpty()) return false;
        List<SkyHunt.Mission> ms = missionsFor(c, night, p, passes);
        if (ms == null) return false;
        h.setNight(night, ms);
        return true;
    }

    /** A night's missions for a place (off the main thread: the night's skies are placed); null if they can't be made. */
    static List<SkyHunt.Mission> missionsFor(Context c, String night, Locator.Place p, List<SkyWindow.Pass> passes) {
        if (p == null) return null;
        SkyHunt.Deck d = deck(c);
        SkyWindow.Catalogue cat = catalogue(c);
        if (d == null || cat == null) return null;
        long[] hrs = SkyHunt.hoursOf(night, TimeZone.getDefault());
        List<SkyWindow.Sky> hours = new ArrayList<SkyWindow.Sky>();
        for (long t : hrs) hours.add(SkyWindow.sky(cat, t, p.latDeg, p.lonDeg, true));
        // only the night's passes count for a station mission
        List<SkyWindow.Pass> tonight = new ArrayList<SkyWindow.Pass>();
        if (passes != null) {
            for (SkyWindow.Pass ps : passes) if (ps.peakMs >= hrs[0] && ps.peakMs <= hrs[hrs.length - 1]) tonight.add(ps);
        }
        return SkyHunt.missions(d, hours, tonight, night, p.latDeg, p.lonDeg);
    }

    /**
     * A daytime catch (3.7: the Sunshot, the Halo & Rainbow Hunter, Venus by day): card {@code id} caught now, kept with
     * its snapshot (a new card's, or one caught before without one). Off the main thread: the deck is made once, slowly.
     * Null if there's no such card or the stars can't be read.
     */
    static SkyHunt.Outcome catchDay(Context c, String id, Bitmap snap) {
        SkyHunt.Deck d = deck(c);
        if (d == null) return null;
        SkyHunt.Card card = d.get(id);
        if (card == null) return null;
        synchronized (Hunt.class) {
            SkyHunt h = load(c);
            SkyHunt.Outcome o = h.caught(d, card, System.currentTimeMillis(), false, TimeZone.getDefault(), null);
            if (snap != null) {
                SkyHunt.Caught k = h.caught.get(card.id);
                if (k != null && (o.fresh || k.snap.isEmpty())) {
                    String name = keepSnap(c, k.id, snap);
                    if (!name.isEmpty()) k.snap = name;
                }
            }
            save(c, h);
            Hunters.afterCatch(c, h, o); // Family Hunt (3.10): the family's goal, met maybe
            return o;
        }
    }

    /** Where a card's snapshot is kept. */
    static File snapFile(Context c, String name) {
        return new File(new File(c.getFilesDir(), "hunt"), name);
    }

    /** A card's snapshot's file name. */
    static String snapName(String id) {
        return id.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "_") + ".jpg";
    }

    /** Keeps a snapshot for a card; its file name, or "" if it couldn't be written. */
    static String keepSnap(Context c, String id, Bitmap b) {
        return keepSnap(c, Hunters.active(c), id, b); // Family Hunt (3.10): in the hunter's own folder
    }

    /** Family Hunt (3.10): a snapshot kept in a hunter's folder ("2/con_ori.jpg"; hunter 1's in the hunt folder itself, as always). */
    static String keepSnap(Context c, int hunter, String id, Bitmap b) {
        if (b == null) return "";
        String name = com.brandon.nightsky.processing.Family.snapFolder(hunter) + snapName(id);
        File f = snapFile(c, name);
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.JPEG, 88, out);
            return name;
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("NightSky", "sky hunt snapshot", e);
            return "";
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // written or not: nothing more to do
                }
            }
        }
    }

    /** A card's snapshot, {@code side} px or so, or null. */
    static Bitmap snap(Context c, SkyHunt.Caught k, int side) {
        if (k == null || k.snap.isEmpty()) return null;
        File f = snapFile(c, k.snap);
        if (!f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = side <= SNAP / 3 ? 2 : 1;
        try {
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }
}
