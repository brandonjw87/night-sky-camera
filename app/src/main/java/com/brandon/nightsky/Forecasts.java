package com.brandon.nightsky;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.brandon.nightsky.processing.Tonight;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * The cloud forecast for tonight's score (D1): Open-Meteo's free hourly forecast (no account, no key), asked
 * for the place rounded to 0.1 degrees (about 10 km), so nothing more exact than the town leaves the phone.
 * Kept in the app's files and asked for again after an hour; the screen works without it.
 */
final class Forecasts {
    /** The pressure levels asked for (hPa): the snow's ({@link com.brandon.nightsky.processing.Snowflakes#LEVELS}) and the contrails'. */
    static final int[] LEVELS = levels();

    private static int[] levels() {
        int[] a = com.brandon.nightsky.processing.Snowflakes.LEVELS, b = com.brandon.nightsky.processing.Contrails.LEVELS;
        int[] out = new int[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Asked for again after this long. */
    static final long FRESH_MS = 3600_000L;
    /** Used for tonight's score up to this old. */
    static final long MAX_AGE_MS = 18 * 3600_000L;
    private static final int MAX_BYTES = 1 << 20;
    private static final Object LOCK = new Object();
    private static volatile boolean busy;

    interface Callback {
        /** On the main thread: the forecast now cached (null if there is none), and an error ("" if none). */
        void done(Tonight.Forecast f, String error);
    }

    private Forecasts() {}

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "forecast.json");
    }

    /** The cached forecast if it is for about this place and not too old; else null. */
    static Tonight.Forecast cached(Context c, double latDeg, double lonDeg) {
        synchronized (LOCK) {
            File f = file(c);
            if (!f.exists()) return null;
            try {
                Tonight.Forecast fc = Tonight.Forecast.fromOpenMeteo(Plans.readText(f), f.lastModified());
                if (System.currentTimeMillis() - fc.fetchedMs > MAX_AGE_MS) return null;
                if (!near(fc, latDeg, lonDeg)) return null;
                return fc;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
    }

    private static boolean near(Tonight.Forecast fc, double lat, double lon) {
        if (Double.isNaN(fc.latDeg) || Double.isNaN(lat)) return false;
        double dLon = Math.abs(fc.lonDeg - lon);
        if (dLon > 180) dLon = 360 - dLon;
        return Math.abs(fc.latDeg - lat) < 0.2 && dLon * Math.cos(Math.toRadians(lat)) < 0.2;
    }

    /**
     * Whether it is time to ask again (nothing cached for here, or older than an hour, or kept by a version from before
     * 3.8 and so without the levels the contrails and the clouds need, or from before 3.9 and so without the snow's).
     */
    static boolean due(Context c, double latDeg, double lonDeg) {
        Tonight.Forecast f = cached(c, latDeg, lonDeg);
        if (f == null || System.currentTimeMillis() - f.fetchedMs > FRESH_MS) return true;
        if (levelsRefused) return false;
        String j = json(c, latDeg, lonDeg);
        return j == null || !j.contains("temperature_250hPa") || !j.contains("temperature_850hPa");
    }

    /** The forecast service refused the 3.8 address (its new variables) once: the older one is used from then on. */
    static volatile boolean levelsRefused;

    /** The cached forecast's own text (Open-Meteo's JSON), if it is for about this place and not too old; else null. */
    static String json(Context c, double latDeg, double lonDeg) {
        synchronized (LOCK) {
            File f = file(c);
            if (!f.exists()) return null;
            try {
                String j = Plans.readText(f);
                Tonight.Forecast fc = Tonight.Forecast.fromOpenMeteo(j, f.lastModified());
                if (System.currentTimeMillis() - fc.fetchedMs > MAX_AGE_MS || !near(fc, latDeg, lonDeg)) return null;
                return j;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
    }

    /**
     * The forecast's address: the cloud cover by height, humidity, temperature, wind and visibility for tonight's score;
     * since 3.8 also the rain and the air's instability (for naming clouds), and the temperature, humidity and height of
     * the 300, 250 and 200 hPa levels, where the airliners fly (for contrails); since 3.9 the snowfall, the weather's code,
     * the freezing level, the pressure at the ground (the Sunset Lab's refraction) and the levels from 1000 to 500 hPa
     * (where a snowflake grew: the Snowflake Catcher).
     */
    static String url(double latDeg, double lonDeg) {
        return url(latDeg, lonDeg, !levelsRefused);
    }

    static String url(double latDeg, double lonDeg, boolean withLevels) {
        if (!withLevels) {
            return String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
                    + "&hourly=cloud_cover,cloud_cover_low,cloud_cover_mid,cloud_cover_high,relative_humidity_2m,dew_point_2m,"
                    + "temperature_2m,wind_speed_10m,visibility&forecast_days=3&past_days=1&timezone=GMT&timeformat=unixtime",
                    latDeg, lonDeg);
        }
        StringBuilder levels = new StringBuilder();
        // 3.9: the snow's levels (where a snowflake grew) under the airliners' (where contrails form)
        for (int hp : LEVELS) {
            levels.append(",temperature_").append(hp).append("hPa,relative_humidity_").append(hp).append("hPa,geopotential_height_").append(hp).append("hPa");
        }
        return String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
                + "&hourly=cloud_cover,cloud_cover_low,cloud_cover_mid,cloud_cover_high,relative_humidity_2m,dew_point_2m,"
                + "temperature_2m,wind_speed_10m,visibility,precipitation,cape,snowfall,weather_code,freezing_level_height,surface_pressure%s"
                + "&forecast_days=3&past_days=1&timezone=GMT&timeformat=unixtime", latDeg, lonDeg, levels);
    }

    /** Asks for a new forecast on a background thread if one is due (or {@code force}); {@code cb} may be null. */
    static void refresh(Context c, final double latDeg, final double lonDeg, boolean force, final Callback cb) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        if (Double.isNaN(latDeg) || !new Prefs(app).forecast() || (!force && !due(app, latDeg, lonDeg)) || busy) {
            if (cb != null) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(Double.isNaN(latDeg) ? null : cached(app, latDeg, lonDeg), "");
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
                    fetch(app, latDeg, lonDeg);
                } catch (IOException | RuntimeException e) {
                    err = e.getMessage() != null ? e.getMessage() : e.toString();
                    android.util.Log.w("NightSky", "forecast: " + err);
                } finally {
                    busy = false;
                }
                final String fe = err;
                if (cb != null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.done(cached(app, latDeg, lonDeg), fe);
                        }
                    });
                }
            }
        }, "forecast").start();
    }

    /**
     * Downloads and saves the forecast (on this thread, not the main one). If the service turns the 3.8 address down (a
     * 400: something it no longer offers), the older one is asked instead, so tonight's score never goes without.
     */
    static void fetch(Context c, double latDeg, double lonDeg) throws IOException {
        try {
            fetch(c, url(latDeg, lonDeg));
        } catch (Refused e) {
            if (levelsRefused) throw e;
            levelsRefused = true;
            android.util.Log.w("NightSky", "forecast: the levels were refused (" + e.getMessage() + "); asking without them");
            fetch(c, url(latDeg, lonDeg, false));
        }
    }

    /** The service said no to the address itself (4xx). */
    static final class Refused extends IOException {
        Refused(String m) {
            super(m);
        }
    }

    private static void fetch(Context c, String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "NightSkyCamera/" + BuildInfo.VERSION + " (personal astrophotography app)");
        h.setRequestProperty("Accept-Encoding", "gzip");
        try {
            int code = h.getResponseCode();
            if (code >= 400 && code < 500 && code != 429) throw new Refused("the forecast service answered " + code);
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
            String json = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            Tonight.Forecast.fromOpenMeteo(json, System.currentTimeMillis()); // throws if it isn't a forecast
            synchronized (LOCK) {
                Plans.writeText(file(c), json);
            }
        } finally {
            h.disconnect();
        }
    }
}
