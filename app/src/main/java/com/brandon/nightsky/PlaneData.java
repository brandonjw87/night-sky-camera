package com.brandon.nightsky;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.brandon.nightsky.processing.Planes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/**
 * The planes overhead (3.8, the Plane Spotter). Airliners, and most other planes, broadcast who they are, where, how
 * high and how fast twice a second (ADS-B); thousands of volunteers' receivers pick it up and share it openly. The
 * planes near here are asked of adsb.fi's open data (no account, no key), or airplanes.live and then adsb.lol if it
 * doesn't answer, for the place rounded to 0.1° (about 10 km), so nothing more exact than the town leaves the phone;
 * where each flight is going comes from adsb.lol's open route list, asked by the flights' callsigns and their own
 * positions. Kept in memory only: a plane's place is old after a minute. Off when the forecast is turned off in
 * Settings (the same switch: the app asks nothing of the internet then).
 */
final class PlaneData {
    /** How far round (nautical miles) and how often (ms) to ask while a screen shows planes. */
    static final int RADIUS_NM = 50;
    static final long EVERY_MS = 10_000L;
    private static final int MAX_BYTES = 4 << 20;
    // (3.11, the Plane Transit Hunter: adsb.fi's v2 is retired, v3 answers the same way)
    static final String[] SOURCES = {"https://opendata.adsb.fi/api/v3/lat/%.1f/lon/%.1f/dist/%d",
            "https://api.airplanes.live/v2/point/%.1f/%.1f/%d", "https://api.adsb.lol/v2/point/%.1f/%.1f/%d"};
    static final String[] SOURCE_NAMES = {"adsb.fi", "airplanes.live", "adsb.lol"};
    static final String ROUTES = "https://api.adsb.lol/api/0/routeset";

    /** The last answer: the planes, when, and from which network ("" none yet). */
    static volatile List<Planes.Plane> planes = Collections.emptyList();
    static volatile long fetchedMs;
    /** When the networks were last asked (answered or not), so a failing network isn't asked again every second. */
    private static volatile long triedMs;
    static volatile String source = "", error = "";
    /** Routes by callsign; a callsign asked about with no answer is kept as null-route, so it isn't asked again. */
    static final Map<String, Planes.Route> ROUTES_KNOWN = new ConcurrentHashMap<String, Planes.Route>();
    static final Map<String, Boolean> ROUTES_ASKED = new ConcurrentHashMap<String, Boolean>();
    private static volatile boolean busy;
    /** The network that answered last (asked first next time). */
    private static volatile int first;
    /** For the robots: answers to use instead of the internet (planes' JSON; routes' JSON), or null. */
    static volatile String fakePlanes, fakeRoutes;

    interface Callback {
        /** On the main thread: the planes now known (maybe none) and an error ("" if none). */
        void done(List<Planes.Plane> planes, String error);
    }

    private PlaneData() {}

    /** Whether the planes may be asked for (the forecast's switch: nothing is asked of the internet when it's off). */
    static boolean allowed(Context c) {
        return new Prefs(c.getApplicationContext()).forecast();
    }

    /** The routes known, by callsign. */
    static Map<String, Planes.Route> routes() {
        return new HashMap<String, Planes.Route>(ROUTES_KNOWN);
    }

    /**
     * Asks for the planes round a place on a background thread, if the last answer is older than {@link #EVERY_MS}, or
     * (with {@code force}) the last asking was more than a third of that ago.
     */
    static void refresh(Context c, final double latDeg, final double lonDeg, boolean force, final Callback cb) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        long now = System.currentTimeMillis();
        boolean soon = force ? now - triedMs < EVERY_MS / 3 : now - Math.max(fetchedMs, triedMs) < EVERY_MS;
        if (Double.isNaN(latDeg) || !allowed(app) || busy || soon) {
            if (cb != null) {
                final List<Planes.Plane> p = planes;
                final String e = allowed(app) ? error : "Planes are off: the forecast switch in Settings turns them on.";
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(p, e);
                    }
                });
            }
            return;
        }
        busy = true;
        triedMs = now;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = "";
                try {
                    fetch(latDeg, lonDeg);
                    fetchRoutes();
                } catch (IOException | RuntimeException e) {
                    err = e.getMessage() != null ? e.getMessage() : e.toString();
                    android.util.Log.w("NightSky", "planes: " + err);
                } finally {
                    busy = false;
                }
                error = err;
                final String fe = err;
                final List<Planes.Plane> p = planes;
                if (cb != null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.done(p, fe);
                        }
                    });
                }
            }
        }, "planes").start();
    }

    /** The planes round a place, from the first network that answers (this thread, not the main one). */
    static void fetch(double latDeg, double lonDeg) throws IOException {
        String fake = fakePlanes;
        if (fake != null) {
            long t = System.currentTimeMillis();
            planes = Planes.parse(fake, t);
            fetchedMs = t;
            source = "test";
            return;
        }
        IOException last = null;
        int n = SOURCES.length, start = first;
        for (int k = 0; k < n; k++) {
            int i = (start + k) % n;
            try {
                String json = get(String.format(Locale.US, SOURCES[i], latDeg, lonDeg, RADIUS_NM));
                long t = System.currentTimeMillis();
                List<Planes.Plane> ps = Planes.parse(json, t);
                planes = ps;
                fetchedMs = t;
                source = SOURCE_NAMES[i];
                first = i;
                return;
            } catch (IOException | RuntimeException e) {
                last = e instanceof IOException ? (IOException) e : new IOException(SOURCE_NAMES[i] + ": " + e.getMessage());
            }
        }
        throw last != null ? last : new IOException("no plane network answered");
    }

    /** Where the flights heard are going, for those not asked about yet (one request for all of them). */
    static void fetchRoutes() {
        List<Planes.Plane> want = new ArrayList<Planes.Plane>();
        for (Planes.Plane p : planes) {
            if (Planes.flightNumber(p.callsign) == null || p.onGround) continue;
            String cs = p.callsign.toUpperCase(Locale.US);
            if (ROUTES_ASKED.containsKey(cs)) continue;
            want.add(p);
            if (want.size() >= 40) break;
        }
        if (want.isEmpty()) return;
        String json;
        try {
            json = fakeRoutes != null ? fakeRoutes : post(ROUTES, Planes.routeRequest(want));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("NightSky", "routes: " + e.getMessage());
            return;
        }
        Map<String, Planes.Route> got = Planes.parseRoutes(json);
        for (Planes.Plane p : want) {
            String cs = p.callsign.toUpperCase(Locale.US);
            ROUTES_ASKED.put(cs, true);
            Planes.Route r = got.get(cs);
            if (r != null && r.ok()) ROUTES_KNOWN.put(cs, r);
        }
    }

    static String get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(10000);
        h.setRequestProperty("User-Agent", "NightSkyCamera/" + BuildInfo.VERSION + " (personal astronomy app)");
        h.setRequestProperty("Accept-Encoding", "gzip");
        try {
            return read(h);
        } finally {
            h.disconnect();
        }
    }

    static String post(String url, String body) throws IOException {
        HttpURLConnection h = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(10000);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("User-Agent", "NightSkyCamera/" + BuildInfo.VERSION + " (personal astronomy app)");
        h.setRequestProperty("Accept-Encoding", "gzip");
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            OutputStream o = h.getOutputStream();
            try {
                o.write(b);
            } finally {
                o.close();
            }
            return read(h);
        } finally {
            h.disconnect();
        }
    }

    private static String read(HttpURLConnection h) throws IOException {
        int code = h.getResponseCode();
        if (code != 200) throw new IOException(h.getURL().getHost() + " answered " + code);
        InputStream in = h.getInputStream();
        if ("gzip".equalsIgnoreCase(h.getContentEncoding())) in = new GZIPInputStream(in);
        ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > MAX_BYTES) throw new IOException("the answer is too large");
            }
        } finally {
            in.close();
        }
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    /** The plane with this address in the last answer, or null. */
    static Planes.Plane byHex(String hex) {
        if (hex == null) return null;
        for (Planes.Plane p : planes) if (hex.equalsIgnoreCase(p.hex)) return p;
        return null;
    }
}
