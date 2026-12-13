package com.brandon.nightsky;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.SunsetForecast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

/**
 * The sunset (and sunrise) colour forecast's answers (3.9): Open-Meteo's hourly forecast for here and four points toward
 * the next sunset and the next sunrise (nine places in one request), and the haze at the same places from its
 * air-quality service ({@link SunsetForecast}). The places are worked out from the place rounded to 0.1° (about 10 km)
 * and the azimuths to the degree, so nothing more exact than the town leaves the phone; off with the forecast switch.
 * Kept in the app's files, asked for again after two hours or when the azimuths move a degree; the screens work
 * without it.
 */
final class SunsetForecasts {
    /** Asked for again after this long; used up to this old. */
    static final long FRESH_MS = 2 * 3600_000L, MAX_AGE_MS = 18 * 3600_000L;
    private static final int MAX_BYTES = 1 << 21;
    private static final Object LOCK = new Object();
    private static volatile boolean busy;

    interface Callback {
        /** On the main thread: the next sunset's and sunrise's outlooks, the sooner first (null or empty if none), and an error ("" if none). */
        void done(List<SunsetForecast.Outlook> outlooks, String error);
    }

    private SunsetForecasts() {}

    /** The next sunset and sunrise (Unix ms, 0 if none in two days) and their azimuths (degrees). */
    static final class Events {
        long sunsetMs, sunriseMs;
        double sunsetAz = 270, sunriseAz = 90;
    }

    /** The next sunset (today's until 20 minutes after it, while its colours last) and the next sunrise. */
    static Events events(double lat, double lon, long now, TimeZone tz) {
        Events e = new Events();
        for (int d = 0; d < 3 && (e.sunsetMs == 0 || e.sunriseMs == 0); d++) {
            DayGuide.Day day = DayGuide.day(lat, lon, now + d * 86_400_000L, tz);
            if (e.sunsetMs == 0 && day.sunset > now - 20 * 60_000L) {
                e.sunsetMs = day.sunset;
                e.sunsetAz = day.sunsetAz;
            }
            if (e.sunriseMs == 0 && day.sunrise > now - 20 * 60_000L) {
                e.sunriseMs = day.sunrise;
                e.sunriseAz = day.sunriseAz;
            }
        }
        return e;
    }

    private static File file(Context c, String name) {
        return new File(c.getApplicationContext().getFilesDir(), name);
    }

    /** What the cached answer was asked for: the place to 0.1° and the azimuths to the degree. */
    static String key(double lat, double lon, Events e) {
        return String.format(Locale.US, "%.1f,%.1f,%d,%d", lat, lon, Math.round(e.sunsetAz), Math.round(e.sunriseAz));
    }

    /** The cached outlooks if they're for this place and these azimuths and not too old; else null. {@code fresh[0]}: young enough not to ask again. */
    static List<SunsetForecast.Outlook> cached(Context c, double lat, double lon, long now, boolean[] fresh) {
        Events e = events(lat, lon, now, TimeZone.getDefault());
        synchronized (LOCK) {
            File k = file(c, "sunset_key.txt"), w = file(c, "sunset_weather.json"), a = file(c, "sunset_aod.json");
            if (!k.exists() || !w.exists()) return null;
            try {
                if (!Plans.readText(k).trim().equals(key(lat, lon, e))) return null;
                long age = now - w.lastModified();
                if (age > MAX_AGE_MS) return null;
                if (fresh != null && fresh.length > 0) fresh[0] = age < FRESH_MS;
                SunsetForecast.Forecast f = SunsetForecast.parse(Plans.readText(w));
                if (a.exists()) {
                    try {
                        SunsetForecast.addAerosol(f, Plans.readText(a));
                    } catch (RuntimeException ignored) {
                        // the haze is a nicety: the clouds alone still score
                    }
                }
                return outlooks(f, lat, lon, e, now);
            } catch (IOException | RuntimeException ex) {
                return null;
            }
        }
    }

    /** The two outlooks from a forecast asked for with {@link #url}: the sunset's line is the first, the sunrise's the second. */
    static List<SunsetForecast.Outlook> outlooks(SunsetForecast.Forecast f, double lat, double lon, Events e, long now) {
        TimeZone tz = TimeZone.getDefault();
        List<SunsetForecast.Outlook> out = new ArrayList<SunsetForecast.Outlook>();
        SunsetForecast.Outlook set = e.sunsetMs > 0 ? SunsetForecast.score(f.line(0), lat, lon, e.sunsetMs, false, now, tz) : null;
        SunsetForecast.Outlook rise = e.sunriseMs > 0 ? SunsetForecast.score(f.line(1), lat, lon, e.sunriseMs, true, now, tz) : null;
        if (set != null) out.add(set);
        if (rise != null) {
            if (set != null && rise.eventMs < set.eventMs) out.add(0, rise);
            else out.add(rise);
        }
        return out;
    }

    static String url(double lat, double lon, Events e) {
        return SunsetForecast.url(lat, lon, e.sunsetAz, e.sunriseAz);
    }

    /** Hands back the cached outlooks at once if they're fresh, else asks again on a background thread ({@code cb} on the main thread). */
    static void refresh(Context c, final double lat, final double lon, final boolean force, final Callback cb) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final long now = System.currentTimeMillis();
        boolean[] fresh = {false};
        final List<SunsetForecast.Outlook> have = Double.isNaN(lat) ? null : cached(app, lat, lon, now, fresh);
        if (Double.isNaN(lat) || !new Prefs(app).forecast() || (!force && have != null && fresh[0]) || busy) {
            if (cb != null) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(have, "");
                    }
                });
            }
            return;
        }
        busy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = "";
                try {
                    fetch(app, lat, lon, now);
                } catch (IOException | RuntimeException e) {
                    err = e.getMessage() != null ? e.getMessage() : e.toString();
                    android.util.Log.w("NightSky", "sunset forecast: " + err);
                } finally {
                    busy = false;
                }
                final String fe = err;
                final List<SunsetForecast.Outlook> got = cached(app, lat, lon, System.currentTimeMillis(), null);
                if (cb != null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.done(got != null ? got : have, fe);
                        }
                    });
                }
            }
        }, "sunset-forecast").start();
    }

    /** Downloads and keeps the forecast and the haze (on this thread). The haze failing leaves the forecast without it. */
    static void fetch(Context c, double lat, double lon, long now) throws IOException {
        Events e = events(lat, lon, now, TimeZone.getDefault());
        String weather = get(url(lat, lon, e));
        SunsetForecast.Forecast f = SunsetForecast.parse(weather); // throws if it isn't a forecast
        String aod = null;
        try {
            aod = get(SunsetForecast.aerosolUrl(lat, lon, e.sunsetAz, e.sunriseAz));
            SunsetForecast.addAerosol(f, aod);
        } catch (IOException | RuntimeException ex) {
            android.util.Log.w("NightSky", "sunset forecast: no haze (" + ex + ")");
            aod = null;
        }
        synchronized (LOCK) {
            Plans.writeText(file(c, "sunset_weather.json"), weather);
            File a = file(c, "sunset_aod.json");
            if (aod != null) Plans.writeText(a, aod);
            else if (a.exists() && !a.delete()) android.util.Log.w("NightSky", "sunset forecast: the old haze stays");
            Plans.writeText(file(c, "sunset_key.txt"), key(lat, lon, e));
        }
    }

    private static String get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "NightSkyCamera/" + BuildInfo.VERSION + " (personal astrophotography app)");
        h.setRequestProperty("Accept-Encoding", "gzip");
        try {
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("the forecast service answered " + code);
            InputStream in = h.getInputStream();
            if ("gzip".equalsIgnoreCase(h.getContentEncoding())) in = new GZIPInputStream(in);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > MAX_BYTES) throw new IOException("the forecast is too large");
                }
            } finally {
                in.close();
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            h.disconnect();
        }
    }
}
