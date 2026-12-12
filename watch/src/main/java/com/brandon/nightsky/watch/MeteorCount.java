package com.brandon.nightsky.watch;

import android.content.Context;
import android.content.SharedPreferences;

import com.brandon.nightsky.link.LinkKeys;
import com.brandon.nightsky.remote.JsonTree;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 3.12 Watch count: counting meteors on the wrist while the phone, lying screen-down, photographs the sky. The face is
 * dark red and the eyes stay up: a tap anywhere for each meteor, a press held for a fireball, the crown (or a swipe up or
 * down, when the crown is out of reach) for whether the last one came from the shower's radiant or was a lone one. The
 * count is kept on the watch (a night's count, noon to noon) and its tally goes to the phone over the watch link as it
 * grows, as a message the phone keeps without answering, so the session it's taking is left alone. The phone puts it
 * beside the camera's meteors in the shower picture afterwards.
 * <p>
 * The tally is plain text, as the phone reads it: each tap as seconds after the count began with a letter (r: from the
 * radiant, l: a lone one; R and L: a fireball), and the stretches the count was open, in seconds.
 */
final class MeteorCount {
    /** A hold this soon after a tap makes that tap the fireball (else the fireball is a meteor of its own). */
    static final long JOIN_MS = 5000;
    /** The tally goes a second after a change over Bluetooth, at most every 10 s over the internet, and every 2 minutes while counting. */
    static final long BT_GAP_MS = 1000, NET_GAP_MS = 10_000, BEAT_MS = 120_000;
    /** The most taps in one message (the phone's EyeCount.CHUNK): a long night's tally goes a piece at a time. */
    static final int CHUNK = 150;

    private final Context ctx;
    private final SharedPreferences sp;
    /** The face is showing (counting). */
    boolean on;
    String id = "", night = "";
    long t0;
    /** Each tap: {when (ms), 1 if a lone one, 1 if a fireball}. */
    final List<long[]> taps = new ArrayList<long[]>();
    /** The stretches the count was open, and the one open now (0: none). */
    final List<long[]> open = new ArrayList<long[]>();
    long openFrom;
    private boolean dirty;
    private long sentMs;
    /** A word for the face after the crown or a hold ("" none), and until when. */
    private String said = "";
    private long saidUntil;

    MeteorCount(Context c) {
        ctx = c;
        sp = c.getSharedPreferences("count", Context.MODE_PRIVATE);
        load();
    }

    /** The night a moment belongs to: its evening's date, noon to noon ("2026-12-13"). */
    static String nightOf(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms - 12 * 3600_000L);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    // ------------------------------------------------------------------------------------------------
    // Counting

    /** The face opens: tonight's count goes on (a new night, a new count), looking from now. */
    void open(long now) {
        if (id.isEmpty() || !nightOf(now).equals(night)) {
            byte[] b = new byte[5];
            new SecureRandom().nextBytes(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(String.format(Locale.US, "%02x", x & 0xff));
            id = s.toString();
            night = nightOf(now);
            t0 = now;
            taps.clear();
            open.clear();
        }
        on = true;
        if (openFrom == 0) openFrom = now;
        dirty = true;
        save(now);
    }

    /** The face closes (Back, or the screen went off): the looking stops here, and the tally goes now. */
    void close(long now, WatchClient client) {
        if (openFrom > 0) {
            open.add(new long[]{openFrom, Math.max(openFrom, now)});
            openFrom = 0;
        }
        on = false;
        save(now);
        send(client, now);
    }

    /** A tap, a hold, a swipe, or the hold on Done (true: taken). */
    boolean action(String what, long now, WatchClient client) {
        if ("tap".equals(what)) {
            taps.add(new long[]{now, 0, 0});
            // what it said was about the one before
            saidUntil = 0;
            Buzz.count(ctx, "meteor");
        } else if ("hold".equals(what)) {
            long[] last = taps.isEmpty() ? null : taps.get(taps.size() - 1);
            if (last != null && now - last[0] <= JOIN_MS && last[2] == 0) last[2] = 1;
            else taps.add(new long[]{now, 0, 1});
            say("A fireball!", now);
            Buzz.count(ctx, "fireball");
        } else if ("swipe-up".equals(what)) {
            radiant(false, now);
        } else if ("swipe-down".equals(what)) {
            radiant(true, now);
        } else if ("count-done".equals(what)) {
            close(now, client);
            Buzz.tick(ctx);
            return true;
        } else {
            return false;
        }
        dirty = true;
        save(now);
        return true;
    }

    /** The crown: clockwise "from the radiant", the other way "a lone one", for the last meteor. */
    void rotate(int steps, long now) {
        if (steps == 0) return;
        radiant(steps < 0, now);
        dirty = true;
        save(now);
    }

    private void radiant(boolean lone, long now) {
        if (taps.isEmpty()) {
            say("Tap for a meteor first", now);
            Buzz.count(ctx, "no");
            return;
        }
        long[] last = taps.get(taps.size() - 1);
        boolean was = last[1] == 1;
        last[1] = lone ? 1 : 0;
        say(lone ? "That one: a lone one" : "That one: from the radiant", now);
        if (was != lone) Buzz.count(ctx, lone ? "lone" : "radiant");
    }

    private void say(String s, long now) {
        said = s;
        saidUntil = now + 2500;
    }

    // ------------------------------------------------------------------------------------------------
    // The tally to the phone

    /** Once a second while the app runs: the tally goes when it changed (not too often), and now and then while counting. */
    void tick(WatchClient client, long now) {
        if (id.isEmpty() || !client.paired()) return;
        long gap = client.btUp() ? BT_GAP_MS : NET_GAP_MS;
        if (dirty && now - sentMs >= gap || on && now - sentMs >= BEAT_MS) send(client, now);
    }

    /** How many taps the phone has of this count (it says so in its status), or -1: not heard. */
    int phoneHas(WatchClient client) {
        JsonTree.Obj s = client.status();
        JsonTree.Obj e = s != null ? s.obj("eye") : null;
        if (e == null || !id.equals(e.str("id", ""))) return -1;
        return e.integer("n", -1);
    }

    private void send(WatchClient client, long now) {
        if (id.isEmpty() || !client.paired()) return;
        int has = phoneHas(client), n = taps.size();
        // the whole tally while it's short; then from a few before what the phone has (the last few may have changed)
        int from = n <= CHUNK || has < 0 ? 0 : Math.max(0, Math.min(has, n) - 5);
        int to = Math.min(n, from + CHUNK);
        String js = LinkKeys.message("tally").put("id", id).put("t0", t0).put("from", from)
                .put("taps", tapsText(from, to)).put("open", openText(now)).put("n", n).end().toString();
        client.sendQuiet(js);
        sentMs = now;
        dirty = to < n;
    }

    /** "12.3r;45.0l;60.2R": taps {@code from} to {@code to}, seconds after the count began. */
    String tapsText(int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) {
            long[] t = taps.get(i);
            if (b.length() > 0) b.append(';');
            b.append(String.format(Locale.US, "%.1f", (t[0] - t0) / 1000.0));
            b.append(t[2] == 1 ? (t[1] == 1 ? 'L' : 'R') : (t[1] == 1 ? 'l' : 'r'));
        }
        return b.toString();
    }

    /** "0-3600;3720-7200": the stretches the count was open, the open one up to now, seconds after it began. */
    String openText(long now) {
        StringBuilder b = new StringBuilder();
        List<long[]> all = new ArrayList<long[]>(open);
        if (openFrom > 0) all.add(new long[]{openFrom, Math.max(openFrom, now)});
        for (long[] o : all) {
            if (b.length() > 0) b.append(';');
            b.append((o[0] - t0) / 1000).append('-').append((o[1] - t0) / 1000);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // The face

    void face(DialView.Face f, WatchClient client, long now) {
        JsonTree.Obj s = client.status();
        JsonTree.Obj c = s != null ? s.obj("count") : null;
        f.dim = true;
        f.holds = true;
        f.counting = true;
        f.swipes = true;
        int n = taps.size(), has = phoneHas(client);
        f.linked = client.fresh();
        if (!client.paired()) f.top = "Kept on the watch";
        else if (has >= n && n > 0) f.top = "Phone has all " + n;
        else if (has > 0) f.top = "Phone has " + has + " of " + n;
        else f.top = client.via().isEmpty() ? "Phone not in reach: kept here" : "Phone: " + client.via();
        // the camera's session round the edge, as on the capturing screen
        String state = s != null ? s.str("state", "") : "";
        if (("capturing".equals(state) || "paused".equals(state)) && !client.via().isEmpty()) {
            f.progress = Math.max(0f, Math.min(1f, (float) s.num("progress", 0)));
        }
        f.title = c != null ? c.str("shower", "Meteors") : "Meteors";
        f.big = Integer.toString(n);
        long[] last = n > 0 ? taps.get(n - 1) : null;
        if (now < saidUntil && !said.isEmpty()) f.line1 = said;
        else if (last == null) f.line1 = "Tap for each meteor";
        else f.line1 = last[2] == 1 ? "Last: a fireball!" : last[1] == 1 ? "Last: a lone one" : "Last: from the radiant";
        f.line2 = n == 0 ? "Hold for a fireball" : "Crown: radiant or lone";
        f.buttons.add(new DialView.Button("count-done", "Hold: done", false));
    }

    // ------------------------------------------------------------------------------------------------
    // Kept on the watch

    /** Kept as it is at {@code now} (the open stretch up to now: if the app is closed while counting, it ends there). */
    private void save(long now) {
        sp.edit().putString("id", id).putString("night", night).putLong("t0", t0).putString("taps", tapsText(0, taps.size()))
                .putString("open", openText(now)).putLong("from", openFrom).apply();
    }

    private void load() {
        id = sp.getString("id", "");
        night = sp.getString("night", "");
        t0 = sp.getLong("t0", 0);
        openFrom = sp.getLong("from", 0);
        taps.clear();
        open.clear();
        if (id.isEmpty() || t0 <= 0) {
            id = "";
            return;
        }
        for (String p : sp.getString("taps", "").split(";")) {
            if (p.length() < 2) continue;
            char k = p.charAt(p.length() - 1);
            try {
                long ms = t0 + Math.round(Double.parseDouble(p.substring(0, p.length() - 1)) * 1000);
                taps.add(new long[]{ms, k == 'l' || k == 'L' ? 1 : 0, k == 'R' || k == 'L' ? 1 : 0});
            } catch (NumberFormatException ignored) {
            }
        }
        for (String p : sp.getString("open", "").split(";")) {
            int k = p.indexOf('-', 1);
            if (k < 0) continue;
            try {
                long a = Long.parseLong(p.substring(0, k)), b = Long.parseLong(p.substring(k + 1));
                if (b > a) open.add(new long[]{t0 + a * 1000, t0 + b * 1000});
            } catch (NumberFormatException ignored) {
            }
        }
        // the app was closed while counting: that stretch ended when it was last kept (it's in the open ones)
        openFrom = 0;
    }
}
