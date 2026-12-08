package com.brandon.nightsky;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.brandon.nightsky.processing.Planes;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * One plane followed closely (3.11, the Plane Transit Hunter). A plane due across the Moon or the Sun in the next three
 * minutes is asked for by itself every two seconds, by its radio address (so nothing about where you are is sent at
 * all), of adsb.fi, else airplanes.live, else adsb.lol (each allows a request a second), so the crossing is worked out
 * from a fix a second or two old rather than ten. Off with the forecast switch, as all the planes are.
 */
final class PlaneWatch {
    /** How often the plane is asked for (ms). */
    static final long EVERY_MS = 2000;
    static final String[] SOURCES = {"https://opendata.adsb.fi/api/v2/hex/%s", "https://api.airplanes.live/v2/hex/%s", "https://api.adsb.lol/v2/hex/%s"};

    interface Callback {
        /** On the main thread: the plane's newest fix, and the network it came from. */
        void fix(Planes.Plane p, String network);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context app;
    private final Callback cb;
    private volatile String hex;
    private volatile boolean busy, stopped = true;
    /** The network that answered last (asked first next time). */
    private volatile int first;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            ask();
        }
    };

    PlaneWatch(Context c, Callback cb) {
        this.app = c.getApplicationContext();
        this.cb = cb;
    }

    /** Follows this plane (null: none), starting now. */
    void follow(String address) {
        String was = hex;
        hex = address == null || address.isEmpty() ? null : address.toLowerCase(Locale.US);
        if (hex == null) {
            stop();
            return;
        }
        if (stopped || was == null || !was.equals(hex)) {
            stopped = false;
            main.removeCallbacks(tick);
            main.post(tick);
        }
    }

    /** The plane followed (null: none). */
    String following() {
        return stopped ? null : hex;
    }

    void stop() {
        stopped = true;
        main.removeCallbacks(tick);
    }

    private void ask() {
        main.removeCallbacks(tick);
        if (stopped) return;
        main.postDelayed(tick, EVERY_MS);
        final String h = hex;
        // the forecast's switch off: nothing asked of the internet
        if (h == null || busy || !PlaneData.allowed(app)) return;
        busy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Planes.Plane got = null;
                String from = "";
                try {
                    String fake = PlaneData.fakePlanes;
                    if (fake != null) {
                        got = find(Planes.parse(fake, System.currentTimeMillis()), h);
                        from = "test";
                    } else {
                        int n = SOURCES.length, start = first;
                        for (int k = 0; k < n && got == null; k++) {
                            int i = (start + k) % n;
                            try {
                                String json = PlaneData.get(String.format(Locale.US, SOURCES[i], h));
                                got = find(Planes.parse(json, System.currentTimeMillis()), h);
                                if (got != null) {
                                    first = i;
                                    from = PlaneData.SOURCE_NAMES[i];
                                }
                            } catch (IOException | RuntimeException e) {
                                android.util.Log.w("NightSky", "plane " + h + ": " + e.getMessage());
                            }
                        }
                    }
                } finally {
                    busy = false;
                }
                final Planes.Plane p = got;
                final String f = from;
                if (p == null) return;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!stopped && h.equals(hex)) cb.fix(p, f);
                    }
                });
            }
        }, "plane-watch").start();
    }

    static Planes.Plane find(List<Planes.Plane> l, String hex) {
        for (Planes.Plane p : l) if (hex.equalsIgnoreCase(p.hex)) return p;
        return null;
    }
}
