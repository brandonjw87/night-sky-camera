package com.brandon.nightsky;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.PostProcessor;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.Tonight;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * The shower picture (3.10) end to end, on the same simulated Pixel 10 Pro XL as the other robots: the real screens and
 * code over sessions put in the app's sessions folder as a Geminid night leaves them.
 * <p>
 * The night of December 13, 2026 at 40° N: three sessions (10 PM, 1 AM, 4 AM), each its settings and its meteor list
 * in MeteorLog's own format, Geminids leading away from the shower's radiant and a few sporadic meteors, one meteor not
 * placed among the stars; beside them the next night's session and one with no meteors. The Photos tab's session cards
 * offer "Shower picture" where there are meteors, and each opens the screen on its own session; the result's meteor
 * card offers "Make the shower picture". The screen: the progress line, then the picture (the plan's size; gold lines
 * where the plan put the Geminids, grey ones where it put the others), its words (the caption's counts and times as
 * written, the verdict, each session's meteors), "Trace them back" and back, Save (a JPEG in Pictures/NightSky named for
 * the shower and the night, once) and Share (the picture shown, sent), the Geminids' Sky Hunt card caught with its
 * snapshot, the replay made (a frame for each meteor, the sky's first and the traced last), saved, played here and
 * shared; opened again from another of the night's sessions, the same night, the card not new again. A night of
 * sporadic meteors: no clear radiant, no card. A night whose meteors weren't placed: why there's no picture. The
 * screens and the pictures are drawn to PNG.
 * <p>
 * Usage: robo/run.sh Shower
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37, qualifiers = "w412dp-h915dp-port-xhdpi")
public class Shower {
    static final double LAT = 40, LON = -75, DEG = Math.PI / 180;
    /** The night's sessions (folder names' times), when they began (UTC) and what's in them. */
    static final String[] IDS = {"20261213_220000", "20261214_010000", "20261214_040000"};
    static final int[] GEMINIDS = {9, 8, 10}, SPORADIC = {2, 2, 1};
    static int failed;
    static File out;
    static Application app;
    Activity a;

    interface Until {
        boolean done() throws Exception;
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail));
        if (!ok) failed++;
    }

    static void say(String s) {
        System.out.println(s);
    }

    @Test
    public void shower() throws Exception {
        long started = System.currentTimeMillis();
        // the place's own time: the night of the 13th runs from its evening to the next noon
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        TimeZone z = TimeZone.getDefault();
        out = new File(System.getProperty("shots.out", "build/robo"), "shower");
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        Moon.out = out;
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).declareComponentUnbindable(new ComponentName(app, CaptureService.class));
        FakeMediaStore.install(new File(out, "media"));
        File root = SessionController.sessionsRoot(app);

        // the night of December 13
        Random rnd = new Random(1213);
        long[] starts = {utc(2026, 12, 14, 3, 0), utc(2026, 12, 14, 6, 0), utc(2026, 12, 14, 9, 0)};
        int placed = 0, members = 0;
        long first = Long.MAX_VALUE, last = 0;
        int[] listed = new int[3];
        for (int k = 0; k < 3; k++) {
            List<MeteorLog.Meteor> ms = new ArrayList<MeteorLog.Meteor>();
            for (int i = 0; i < GEMINIDS[k] + SPORADIC[k]; i++) {
                long t = starts[k] + 30_000L + rnd.nextInt(1_740_000);
                MeteorLog.Meteor m = i < GEMINIDS[k] ? geminid(t, rnd) : sporadic(t, rnd);
                ms.add(m);
                first = Math.min(first, t);
                last = Math.max(last, t);
            }
            placed += ms.size();
            members += GEMINIDS[k];
            if (k == 2) ms.add(unplaced(starts[k] + 900_000L));
            listed[k] = ms.size();
            write(root, "session_" + IDS[k], starts[k], 1800, ms);
        }
        // the next night's session, and one with no meteors
        List<MeteorLog.Meteor> next = new ArrayList<MeteorLog.Meteor>();
        for (int i = 0; i < 3; i++) next.add(geminid(utc(2026, 12, 15, 4, 0) + 60_000L * (i + 1), rnd));
        write(root, "session_20261214_230000", utc(2026, 12, 15, 4, 0), 1800, next);
        write(root, "session_20261212_220000", utc(2026, 12, 13, 3, 0), 1800, new ArrayList<MeteorLog.Meteor>());
        say(String.format(Locale.US, "the night: %d meteors placed (%d Geminids), 1 not, %s to %s", placed, members, Tonight.clock(first, z),
                Tonight.clock(last, z)));

        offered(root);
        String folder = "session_" + IDS[1];
        ShowerPicture.Picture pic = picture(folder, placed, members, first, last, listed);
        if (pic != null) {
            traceAndSave(pic);
            hunt(true);
            replay(pic);
            // opened again from the night's 4 AM session: the same night, the card caught but not new
            open("session_" + IDS[2]);
            ShowerPicture.Picture again = (ShowerPicture.Picture) Moon.field(a, "pic");
            check("the 4 AM session's night is the same night", again != null && again.lines.size() == pic.lines.size()
                    && again.caption.equals(pic.caption), again == null ? "no picture" : again.caption);
            hunt(false);
        }
        sporadicNight(root);
        unplacedNight(root);

        say(String.format(Locale.US, "==== %d problems (%.0f s)", failed, (System.currentTimeMillis() - started) / 1000.0));
        say(failed == 0 ? "ALL PASS" : "FAILED");
        if (failed > 0) throw new AssertionError(failed + " problems");
    }

    // ------------------------------------------------------------------------------------------------
    // the Photos tab offers it

    /** The sessions page's cards and the result's meteor card: "Shower picture" where there are meteors, opening the screen on that session. */
    void offered(File root) throws Exception {
        say("-- the Photos tab");
        MainActivity main = Robolectric.buildActivity(MainActivity.class).setup().get();
        Moon.setField(main, "page", 6);
        Moon.call(main, "showHome", new Class<?>[0]);
        waitIdle(2500);
        a = main;
        whole("sessions");
        List<Button> bs = new ArrayList<Button>();
        buttons((ViewGroup) main.findViewById(android.R.id.content), "Shower picture", bs);
        Set<String> opened = new HashSet<String>();
        for (Button b : bs) {
            b.performClick();
            Intent i = Shadows.shadowOf(main).getNextStartedActivity();
            boolean ours = i != null && i.getComponent() != null && i.getComponent().getClassName().equals(ShowerActivity.class.getName());
            if (ours) opened.add(i.getStringExtra(ShowerActivity.EXTRA_FOLDER));
        }
        Set<String> want = new HashSet<String>();
        for (String id : IDS) want.add("session_" + id);
        want.add("session_20261214_230000");
        check("the sessions with meteors offer \"Shower picture\", each opening the screen on its own session", bs.size() == 4 && opened.equals(want),
                bs.size() + " offered, opening " + opened);
        // the result's meteor card
        for (int k = 0; k < 2; k++) {
            LinearLayout col = new LinearLayout(main);
            SessionController.Result r = new SessionController.Result();
            r.session = k == 0 ? "session_" + IDS[1] : "session_20261212_220000";
            r.meteorsWords = "2 meteors.";
            Moon.call(main, "addMeteors", new Class<?>[]{LinearLayout.class, SessionController.Result.class}, col, r);
            Button b = Moon.button(col, "Make the shower picture");
            if (k == 1) {
                check("a result with no meteors in its list doesn't offer it", b == null, "");
                continue;
            }
            if (b != null) b.performClick();
            Intent i = b != null ? Shadows.shadowOf(main).getNextStartedActivity() : null;
            check("the result's meteor card offers \"Make the shower picture\", opening the screen on its session", i != null
                    && i.getComponent() != null && i.getComponent().getClassName().equals(ShowerActivity.class.getName())
                    && r.session.equals(i.getStringExtra(ShowerActivity.EXTRA_FOLDER)), b == null ? "no button" : String.valueOf(i));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the screen

    /** The screen opened on a session's night, and its picture waited for. */
    void open(String folder) throws Exception {
        Intent i = new Intent(app, ShowerActivity.class).putExtra(ShowerActivity.EXTRA_FOLDER, folder);
        a = Robolectric.buildActivity(ShowerActivity.class, i).setup().get();
        final Activity me = a;
        waitFor(new Until() {
            @Override
            public boolean done() {
                TextView st = (TextView) Moon.field(me, "status");
                return Moon.field(me, "pic") != null || st.getVisibility() == View.VISIBLE && !st.getText().toString().endsWith("…");
            }
        }, 120_000);
    }

    /** The night's picture: made, shown, the plan's lines where it put them in their colours, and its words. */
    ShowerPicture.Picture picture(String folder, int placed, int members, long first, long last, int[] listed) throws Exception {
        say("-- the picture");
        Intent i = new Intent(app, ShowerActivity.class).putExtra(ShowerActivity.EXTRA_FOLDER, folder);
        a = Robolectric.buildActivity(ShowerActivity.class, i).setup().get();
        TextView status = (TextView) Moon.field(a, "status");
        String said = status.getText().toString();
        screen("making");
        check("it says what it's doing while it makes the picture", said.endsWith("…"), said);
        final Activity me = a;
        long t0 = System.currentTimeMillis();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(me, "pic") != null;
            }
        }, 120_000);
        ShowerPicture.Picture p = (ShowerPicture.Picture) Moon.field(a, "pic");
        check("the picture is made", p != null, String.format(Locale.US, "%.1f s", (System.currentTimeMillis() - t0) / 1000.0));
        if (p == null) {
            say("status: " + status.getText());
            return null;
        }
        Bitmap plain = (Bitmap) Moon.field(a, "plain"), traced = (Bitmap) Moon.field(a, "traced");
        check("the picture's size is the plan's", plain != null && traced != null && plain.getWidth() == p.w && plain.getHeight() == p.h
                && p.w == ShowerActivity.WIDTH, plain == null ? "none" : plain.getWidth() + " x " + plain.getHeight());
        check("the progress line is gone and the picture is shown", status.getVisibility() == View.GONE && shown() == plain, "");
        Moon.save(plain, "picture");
        Moon.save(traced, "picture_traced");
        // each meteor where the plan put it, in its colour
        int gold = 0, grey = 0, wrong = 0;
        for (ShowerPicture.Line l : p.lines) {
            int right = 0;
            for (double f : new double[]{0.35, 0.5, 0.65}) {
                int c = plain.getPixel((int) Math.round(l.x0 + f * (l.x1 - l.x0) - 0.5), (int) Math.round(l.y0 + f * (l.y1 - l.y0) - 0.5));
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                boolean isGold = r - b > 70 && g > 110, isGrey = b >= r - 25 && b > 95 && Math.abs(g - b) < 50;
                if (l.member ? isGold : isGrey) right++;
            }
            if (right >= 2) {
                if (l.member) gold++;
                else grey++;
            } else {
                wrong++;
            }
        }
        check("every meteor drawn where the plan put it, the Geminids gold and the others grey", wrong == 0 && gold == members && gold + grey == placed,
                gold + " gold, " + grey + " grey, " + wrong + " not where they should be");
        String cap = placed + " meteors, " + Tonight.clock(first, TimeZone.getDefault()) + " to " + Tonight.clock(last, TimeZone.getDefault()) + ", "
                + members + " Geminids";
        check("the caption counts the night's meteors and its Geminids, first to last", cap.equals(p.caption), p.caption);
        check("the verdict: they point back to the Geminid radiant", p.fit.clear && p.verdict.startsWith("Your meteors point back to a spot")
                && p.verdict.contains("from the Geminid radiant") && p.offsetDeg <= ShowerPicture.MATCH_DEG, p.verdict);
        check("the title and the night", "The Geminids".equals(p.title) && "Night of December 13, 2026".equals(p.subtitle), p.title + " / " + p.subtitle);
        String sess = "From 3 sessions: 10:00 PM, " + listed[0] + " meteors · 1:00 AM, " + listed[1] + " meteors · 4:00 AM, " + listed[2]
                + " meteors (1 not placed among the stars).";
        boolean hasSess = hasText(a, sess), hasCap = hasText(a, p.caption), hasVerdict = hasText(a, p.verdict);
        check("the screen says the caption, the verdict and where the meteors came from", hasSess && hasCap && hasVerdict,
                (hasSess ? "" : "no \"" + sess + "\" ") + (hasCap ? "" : "no caption ") + (hasVerdict ? "" : "no verdict"));
        check("the key says one meteor couldn't be placed", p.legend.contains("1 more meteor couldn't be placed among the stars"), p.legend);
        whole("picture");
        return p;
    }

    /** "Trace them back" and back; Save (once); Share the one shown. */
    void traceAndSave(ShowerPicture.Picture p) throws Exception {
        say("-- trace them back, save, share");
        ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
        Bitmap plain = (Bitmap) Moon.field(a, "plain"), traced = (Bitmap) Moon.field(a, "traced");
        Button trace = Moon.button(content, "Trace them back"), flew = Moon.button(content, "As they flew");
        trace.performClick();
        ShadowLooper.idleMainLooper();
        boolean on = shown() == traced && (Boolean) Moon.field(a, "trace");
        screen("traced");
        flew.performClick();
        ShadowLooper.idleMainLooper();
        check("\"Trace them back\" shows the lines traced back, \"As they flew\" the meteors alone", on && shown() == plain, "");
        // along each traced line (dashed: about 60% of it drawn), the traced picture differs from the plain one
        int changed = 0;
        for (ShowerPicture.Line l : p.lines) {
            if (Double.isNaN(l.tx)) continue;
            double len = Math.hypot(l.tx - l.sx, l.ty - l.sy);
            int looked = 0, differ = 0;
            for (double t = 4; t < len - 4; t += 1) {
                int x = (int) Math.floor(l.sx + (l.tx - l.sx) * t / len), y = (int) Math.floor(l.sy + (l.ty - l.sy) * t / len);
                if (x < 0 || y < 0 || x >= p.w || y >= p.skyH) continue;
                looked++;
                if (traced.getPixel(x, y) != plain.getPixel(x, y)) differ++;
            }
            if (looked == 0 || differ >= 0.3 * looked) changed++;
        }
        int should = 0;
        for (ShowerPicture.Line l : p.lines) if (!Double.isNaN(l.tx)) should++;
        check("the traced picture has the lines drawn on back towards the radiant", should >= p.members - 2 && changed == should,
                changed + " of " + should + " traced lines seen");

        // Save: the picture as shown, in Pictures/NightSky
        Button save = Moon.button(content, "Save");
        save.performClick();
        final Activity me = a;
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(me, "savedPlain") != null;
            }
        }, 30_000);
        Uri u = (Uri) Moon.field(a, "savedPlain");
        File f = u != null ? FakeMediaStore.file(u) : null;
        String name = u != null ? FakeMediaStore.name(u) : null;
        Bitmap back = f != null ? BitmapFactory.decodeFile(f.getPath()) : null;
        check("Save puts the picture in Pictures/NightSky, named for the shower and the night", "Shower_Geminids_20261213.jpg".equals(name)
                && back != null && back.getWidth() == p.w && back.getHeight() == p.h, name + (back == null ? ", not a picture" : ", " + back.getWidth() + " x " + back.getHeight()));
        int rows = FakeMediaStore.rows.size();
        save.performClick();
        waitIdle(500);
        check("Save again saves nothing more", FakeMediaStore.rows.size() == rows, FakeMediaStore.rows.size() + " saved");

        // Share: the traced one, saved first and sent
        trace.performClick();
        ShadowLooper.idleMainLooper();
        Shadows.shadowOf(a).getNextStartedActivity();
        Moon.button(content, "Share").performClick();
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(me, "savedTraced") != null;
            }
        }, 30_000);
        ShadowLooper.idleMainLooper();
        Uri ut = (Uri) Moon.field(a, "savedTraced");
        Intent sent = Moon.sent(Shadows.shadowOf(a).getNextStartedActivity());
        String tn = ut != null ? FakeMediaStore.name(ut) : null;
        check("Share sends the picture shown (traced back), saved as _traced", sent != null && Intent.ACTION_SEND.equals(sent.getAction())
                && "image/jpeg".equals(sent.getType()) && ut != null && ut.equals(sent.getParcelableExtra(Intent.EXTRA_STREAM))
                && "Shower_Geminids_20261213_traced.jpg".equals(tn), tn + ", " + sent);
        flew.performClick();
        ShadowLooper.idleMainLooper();
    }

    /** The Geminids' Sky Hunt card: caught (new the first time), with its snapshot, and said under the picture. */
    void hunt(boolean fresh) throws Exception {
        say("-- Sky Hunt");
        final TextView line = (TextView) Moon.field(a, "huntLine");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return line.getVisibility() == View.VISIBLE;
            }
        }, 30_000);
        String said = line.getText().toString();
        SkyHunt h = Hunt.load(app);
        SkyHunt.Caught k = h.caught.get("shower:GEM");
        boolean snap = k != null && !k.snap.isEmpty() && Hunt.snapFile(app, k.snap).length() > 2000;
        if (fresh) {
            check("the Geminids' card caught: the night's own lines meet at its radiant", line.getVisibility() == View.VISIBLE
                    && said.startsWith("Sky Hunt: New card: the Geminids") && k != null && k.times == 1, said);
            check("kept with a snapshot of the picture", snap, k == null ? "not caught" : k.snap);
        } else {
            check("caught again, not new", said.startsWith("Sky Hunt: the Geminids") && k != null && k.times == 2, said);
        }
    }

    /** The replay: made, a frame for each meteor and the first and last, saved, played here, shared. */
    void replay(ShowerPicture.Picture p) throws Exception {
        say("-- the replay");
        ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
        Moon.button(content, "Make the replay").performClick();
        final Activity me = a;
        long t0 = System.currentTimeMillis();
        final TextView words = (TextView) Moon.field(a, "replayWords");
        waitFor(new Until() {
            @Override
            public boolean done() {
                return Moon.field(me, "replayUri") != null || words.getText().toString().startsWith("Couldn't");
            }
        }, 300_000);
        Uri u = (Uri) Moon.field(a, "replayUri");
        File f = u != null ? FakeMediaStore.file(u) : null;
        String name = u != null ? FakeMediaStore.name(u) : null;
        check("the replay is made and saved, named for the night", f != null && "Shower_Geminids_20261213_replay.gif".equals(name),
                name + ", " + String.format(Locale.US, "%.1f s", (System.currentTimeMillis() - t0) / 1000.0) + ", " + words.getText());
        if (f == null) return;
        byte[] head = new byte[6];
        InputStream in = new FileInputStream(f);
        try {
            if (in.read(head) != 6) head = new byte[6];
        } finally {
            in.close();
        }
        int frames = gifFrames(f);
        check("a GIF with the sky first, a frame for each meteor and the traced picture last", new String(head, "US-ASCII").equals("GIF89a")
                && frames == p.lines.size() + 2, frames + " frames for " + p.lines.size() + " meteors, " + f.length() / 1024 + " KB");
        ImageView view = (ImageView) Moon.field(a, "replayView");
        Drawable d = view.getDrawable();
        say("  played here: " + (view.getVisibility() == View.VISIBLE ? d != null ? d.getClass().getSimpleName() : "no drawable" : "not shown (this phone can't play it here)"));
        check("it says where it's saved", words.getText().toString().startsWith("Saved in Pictures/NightSky"), words.getText().toString());
        whole("replay");
        Shadows.shadowOf(a).getNextStartedActivity();
        Moon.button(content, "Share the replay").performClick();
        Intent sent = Moon.sent(Shadows.shadowOf(a).getNextStartedActivity());
        check("Share the replay sends the GIF", sent != null && "image/gif".equals(sent.getType()) && u.equals(sent.getParcelableExtra(Intent.EXTRA_STREAM)),
                String.valueOf(sent));
    }

    /** A night of sporadic meteors: a picture, but no clear radiant and no card. */
    void sporadicNight(File root) throws Exception {
        say("-- a night of sporadic meteors");
        Random rnd = new Random(1101);
        long start = utc(2026, 11, 2, 3, 0);
        List<MeteorLog.Meteor> ms = new ArrayList<MeteorLog.Meteor>();
        double[] middle = Astro.vec(60 * DEG, 40 * DEG);
        for (int i = 0; i < 24; i++) {
            double[] at = tilt(middle, Math.sqrt(rnd.nextDouble()) * 45 * DEG, rnd.nextDouble() * 2 * Math.PI);
            ms.add(sporadicAt(start + 60_000L * (i + 1), at, rnd));
        }
        write(root, "session_20261101_220000", start, 1800, ms);
        int before = Hunt.load(app).caught.size();
        open("session_20261101_220000");
        ShowerPicture.Picture p = (ShowerPicture.Picture) Moon.field(a, "pic");
        TextView line = (TextView) Moon.field(a, "huntLine");
        waitIdle(800);
        check("no clear radiant, said so", p != null && !p.fit.clear && p.verdict.startsWith("No clear radiant") && hasText(a, p.verdict),
                p == null ? "no picture" : p.verdict);
        check("no shower and no card", p != null && p.shower == null && p.huntCard == null && "The night's meteors".equals(p.title)
                && line.getVisibility() == View.GONE && Hunt.load(app).caught.size() == before, p == null ? "" : p.title);
        whole("sporadic");
    }

    /** A night whose meteors weren't placed among the stars: no picture, and why. */
    void unplacedNight(File root) throws Exception {
        say("-- a cloudy night");
        long start = utc(2026, 11, 9, 3, 0);
        List<MeteorLog.Meteor> ms = new ArrayList<MeteorLog.Meteor>();
        for (int i = 0; i < 3; i++) ms.add(unplaced(start + 120_000L * (i + 1)));
        write(root, "session_20261108_220000", start, 1800, ms);
        open("session_20261108_220000");
        TextView status = (TextView) Moon.field(a, "status");
        String said = status.getText().toString();
        check("no picture, and why", Moon.field(a, "pic") == null && said.startsWith("None of this night's 3 meteors could be placed among the stars"), said);
        screen("cloudy");
    }

    // ------------------------------------------------------------------------------------------------
    // the night's meteors, as the app lists them

    /**
     * A Geminid at moment t: a stretch of a great circle leading away from the shower's radiant then (each meteor's own
     * radiant within a degree or so of it), starting 15° to 50° from it.
     */
    static MeteorLog.Meteor geminid(long t, Random rnd) {
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        double[] r = gem.radiant(MeteorShowers.solarLongitude(Astro.jdUtc(t)));
        r = tilt(r, Math.abs(rnd.nextGaussian()) * 0.6 * DEG, rnd.nextDouble() * 2 * Math.PI);
        double from = (15 + 35 * rnd.nextDouble()) * DEG, len = (3 + 9 * rnd.nextDouble()) * DEG, pa = rnd.nextDouble() * 2 * Math.PI;
        MeteorLog.Meteor m = meteor(t, tilt(r, from, pa), tilt(r, from + len, pa), rnd);
        m.shower = gem;
        m.fromRadiant = from / DEG;
        return m;
    }

    /** A sporadic meteor at moment t somewhere round the Geminids' part of the sky, flying any way. */
    static MeteorLog.Meteor sporadic(long t, Random rnd) {
        double[] r = MeteorShowers.byCode("GEM").radiant(MeteorShowers.solarLongitude(Astro.jdUtc(t)));
        return sporadicAt(t, tilt(r, (12 + 35 * rnd.nextDouble()) * DEG, rnd.nextDouble() * 2 * Math.PI), rnd);
    }

    static MeteorLog.Meteor sporadicAt(long t, double[] a, Random rnd) {
        double len = (4 + 8 * rnd.nextDouble()) * DEG;
        return meteor(t, a, tilt(a, len, rnd.nextDouble() * 2 * Math.PI), rnd);
    }

    static MeteorLog.Meteor meteor(long t, double[] a, double[] b, Random rnd) {
        MeteorLog.Meteor m = new MeteorLog.Meteor();
        m.fromMs = t;
        m.toMs = t + 8000;
        m.ra0 = ra(a);
        m.dec0 = dec(a);
        m.ra1 = ra(b);
        m.dec1 = dec(b);
        m.lengthDeg = Astro.sep(a, b) / DEG;
        m.attributed = true;
        m.flew = true;
        m.mag = -1 + 3 * rnd.nextDouble();
        m.kept = true;
        return m;
    }

    /** A meteor in a frame whose stars weren't found: not on the sky. */
    static MeteorLog.Meteor unplaced(long t) {
        MeteorLog.Meteor m = new MeteorLog.Meteor();
        m.fromMs = t;
        m.toMs = t + 8000;
        m.lengthDeg = Double.NaN;
        return m;
    }

    /** A session's folder as the app leaves it: its settings and its meteor list (frames of 8 s). */
    static void write(File root, String folder, long startMs, int durationSec, List<MeteorLog.Meteor> ms) throws IOException {
        File d = new File(root, folder);
        if (!d.mkdirs() && !d.isDirectory()) throw new IOException("can't make " + d);
        Collections.sort(ms, new Comparator<MeteorLog.Meteor>() {
            @Override
            public int compare(MeteorLog.Meteor x, MeteorLog.Meteor y) {
                return Double.compare(x.fromMs, y.fromMs);
            }
        });
        for (MeteorLog.Meteor m : ms) m.unit = (int) ((m.fromMs - startMs) / 8000);
        SessionStore s = new SessionStore(d);
        Properties p = new Properties();
        p.setProperty("state", "developed");
        p.setProperty("mode", "deep");
        p.setProperty("keepMeteors", "true");
        p.setProperty("capture.startWallMs", Long.toString(startMs));
        p.setProperty("capture.durationSec", Integer.toString(durationSec));
        p.setProperty("lat", Double.toString(LAT));
        p.setProperty("lon", Double.toString(LON));
        s.writeSettings(p);
        s.writeText(PostProcessor.METEORS_CSV, MeteorLog.csv(ms));
    }

    /** The direction {@code ang} from v towards position angle {@code pa} (from north, through east). */
    static double[] tilt(double[] v, double ang, double pa) {
        double ra = Math.atan2(v[1], v[0]), dec = Math.asin(Math.max(-1, Math.min(1, v[2])));
        double[] e = {-Math.sin(ra), Math.cos(ra), 0}, n = {-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
        double c = Math.cos(ang), s = Math.sin(ang), cp = Math.cos(pa), sp = Math.sin(pa);
        double[] out = new double[3];
        for (int k = 0; k < 3; k++) out[k] = v[k] * c + (n[k] * cp + e[k] * sp) * s;
        return out;
    }

    static double ra(double[] v) {
        double r = Math.toDegrees(Math.atan2(v[1], v[0]));
        return r < 0 ? r + 360 : r;
    }

    static double dec(double[] v) {
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, v[2]))));
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    /** The frames in a GIF: its image descriptors, walked block by block. */
    static int gifFrames(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        InputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
        } finally {
            in.close();
        }
        int i = 13, frames = 0;
        int packed = b[10] & 255;
        if ((packed & 0x80) != 0) i += 3 * (1 << ((packed & 7) + 1));
        while (i < b.length) {
            int c = b[i] & 255;
            if (c == 0x3B) break;
            if (c == 0x21) {
                i += 2;
                while (i < b.length && (b[i] & 255) != 0) i += (b[i] & 255) + 1;
                i++;
            } else if (c == 0x2C) {
                frames++;
                int p = b[i + 9] & 255;
                i += 10;
                if ((p & 0x80) != 0) i += 3 * (1 << ((p & 7) + 1));
                i++;
                while (i < b.length && (b[i] & 255) != 0) i += (b[i] & 255) + 1;
                i++;
            } else {
                return -1;
            }
        }
        return frames;
    }

    // ------------------------------------------------------------------------------------------------
    // the screens

    /** The bitmap the screen's picture shows. */
    Bitmap shown() {
        ImageView iv = (ImageView) Moon.field(a, "photo");
        Drawable d = iv != null ? iv.getDrawable() : null;
        return d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : null;
    }

    static void buttons(ViewGroup g, String label, List<Button> into) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Button && ((Button) v).getText().toString().equals(label)) into.add((Button) v);
            else if (v instanceof ViewGroup) buttons((ViewGroup) v, label, into);
        }
    }

    static boolean hasText(Activity a, String s) {
        return hasText((ViewGroup) a.findViewById(android.R.id.content), s);
    }

    static boolean hasText(ViewGroup g, String s) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof TextView && !(v instanceof Button) && ((TextView) v).getText().toString().equals(s) && v.getVisibility() == View.VISIBLE) return true;
            if (v instanceof ViewGroup && hasText((ViewGroup) v, s)) return true;
        }
        return false;
    }

    static void waitIdle(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(50);
            ShadowLooper.idleMainLooper();
        }
    }

    void waitFor(Until until, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            if (until.done()) return;
            Thread.sleep(20);
        }
    }

    void screen(String name) throws Exception {
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        View v = a.findViewById(android.R.id.content);
        for (int k = 0; k < 2; k++) {
            v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, dm.widthPixels, dm.heightPixels);
            ShadowLooper.idleMainLooper();
        }
        Bitmap b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        v.draw(new Canvas(b));
        Moon.save(b, name);
    }

    /** The whole scrolling page. */
    void whole(String name) throws Exception {
        ScrollView sv = Moon.findScroll(a.findViewById(android.R.id.content));
        if (sv == null) {
            screen(name);
            return;
        }
        View child = sv.getChildAt(0);
        int w = a.getResources().getDisplayMetrics().widthPixels;
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = Math.max(1, child.getMeasuredHeight());
        child.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        child.draw(new Canvas(b));
        Moon.save(b, name);
        screen("_" + name + "_screen");
    }
}
