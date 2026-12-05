package com.brandon.nightsky;

import android.content.Context;
import android.content.SharedPreferences;

import com.brandon.nightsky.processing.SolarRegions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;

/**
 * NOAA's Solar Region Summary for the phone (3.7): the day's numbered sunspot regions and where they are
 * ({@link SolarRegions}), fetched from NOAA's Space Weather Prediction Center when the Day tab or the Sunshot wants it
 * (it's issued once a day, just after midnight UTC) and kept: a copy younger than three hours is used as it is, an
 * older one is fetched again, and if the phone is offline the last one is used while it's young enough to label a
 * photo ({@link SolarRegions#MAX_AGE_DAYS}).
 */
final class SolarReport {
    static final String PREFS = "solar_report";
    static final long KEEP_MS = 3 * 3600_000L;
    static final int MAX_BYTES = 256 * 1024;
    private static final Object LOCK = new Object();

    private SolarReport() {}

    /** The latest report (fetched if the kept one is old; not on the main thread), or null if there's none young enough. */
    static SolarRegions.Report get(Context c) {
        synchronized (LOCK) {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            long at = p.getLong("at", 0), now = System.currentTimeMillis();
            String text = p.getString("text", "");
            if (text.isEmpty() || now - at > KEEP_MS) {
                try {
                    String fresh = fetch();
                    SolarRegions.Report r = SolarRegions.parse(fresh);
                    if (r.ok) {
                        p.edit().putString("text", fresh).putLong("at", now).apply();
                        text = fresh;
                    }
                } catch (IOException | RuntimeException e) {
                    android.util.Log.i("NightSky", "solar region summary: " + e);
                }
            }
            if (text.isEmpty()) return null;
            SolarRegions.Report r = SolarRegions.parse(text);
            return r.ok && r.ageDays(now) <= SolarRegions.MAX_AGE_DAYS ? r : null;
        }
    }

    /** The kept report without fetching (null if none, or too old). */
    static SolarRegions.Report kept(Context c) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String text = p.getString("text", "");
        if (text.isEmpty()) return null;
        SolarRegions.Report r = SolarRegions.parse(text);
        return r.ok && r.ageDays(System.currentTimeMillis()) <= SolarRegions.MAX_AGE_DAYS ? r : null;
    }

    static String fetch() throws IOException {
        HttpURLConnection h = (HttpURLConnection) java.net.URI.create(SolarRegions.URL).toURL().openConnection();
        h.setConnectTimeout(12000);
        h.setReadTimeout(15000);
        h.setRequestProperty("User-Agent", "NightSkyCamera/" + BuildInfo.VERSION + " (personal astrophotography app)");
        try {
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("NOAA answered " + code);
            InputStream in = h.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16 * 1024);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > MAX_BYTES) throw new IOException("the summary is too large");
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
