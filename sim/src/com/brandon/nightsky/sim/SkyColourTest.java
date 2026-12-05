package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.EarthShadow;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunsetForecast;
import com.brandon.nightsky.processing.Tonight;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * The sky's colours at sunset (3.9) checked: the colour forecast's line toward the Sun (points at 50, 100, 200 and 300
 * km along the azimuth, rounded to 0.1°, the research's example for 40.0, -75.0 on 5 December) and its address; a
 * multi-place answer in Open-Meteo's documented shape read back, with the air-quality service's haze; the score on the
 * forecasters' cases (high cloud with a clear slot, middle cloud, low overcast, a wall of cloud toward the Sun, a clear
 * sky, rain, haze, smoke, air rained clean, and the research's worked numbers); the sunrise the same way toward the
 * east; the words. Then the Earth's shadow: its height and edge against the research's numbers, tonight's and tomorrow
 * morning's for the eastern US, and the camera finding the dark band and the Belt of Venus in a simulated twilight sky
 * (and not in a plain one).
 * <p>
 * Usage: java com.brandon.nightsky.sim.SkyColourTest [outDir] (writes the simulated twilight skies as PNGs)
 */
public final class SkyColourTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    /** The research's example place, and its time zone. */
    static final double LAT = 40.0, LON = -75.0;
    static final TimeZone TZ = TimeZone.getTimeZone("America/New_York");
    /** 3 PM on Saturday 5 December 2026 there: tonight's sunset is about 4:36 PM. */
    static final long NOW = MoonshotTest.utc(2026, 12, 5, 20, 0);
    /** Every sentence written, to check the house style. */
    static final List<String> SENTENCES = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/skycolourtest");
        out.mkdirs();
        line();
        answer();
        scores();
        research();
        sunrise();
        words();
        geometry();
        tonight();
        camera(out);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static String f1(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    // ------------------------------------------------------------------------------------------------
    // the line toward the Sun

    /** The great-circle distance (km) between two places. */
    static double km(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * SunsetForecast.R_KM * Math.asin(Math.sqrt(a));
    }

    /** The direction (degrees from north) from one place toward another. */
    static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        return MoonGeo.norm360(Math.toDegrees(Math.atan2(Math.sin(dl) * Math.cos(p2), Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl))));
    }

    static String query(String url, String key) {
        int i = url.indexOf("?" + key + "=");
        if (i < 0) i = url.indexOf("&" + key + "=");
        if (i < 0) return null;
        int a = i + key.length() + 2, b = url.indexOf('&', a);
        return url.substring(a, b < 0 ? url.length() : b);
    }

    static void line() {
        System.out.println("== the line toward the Sun: the points and the address");
        // the research's example: 40.0, -75.0 on 5 December, the sunset 241° and the sunrise 119°
        double[][] p = SunsetForecast.points(LAT, LON, 241, 119);
        String[] lat = {"40.0", "39.8", "39.6", "39.1", "38.7", "39.8", "39.6", "39.1", "38.7"};
        String[] lon = {"-75.0", "-75.5", "-76.0", "-77.0", "-78.0", "-74.5", "-74.0", "-73.0", "-72.0"};
        boolean same = p.length == 9;
        StringBuilder got = new StringBuilder();
        for (int i = 0; i < p.length; i++) {
            String a = String.format(Locale.US, "%.1f", p[i][0]), b = String.format(Locale.US, "%.1f", p[i][1]);
            got.append(a).append('/').append(b).append(' ');
            same &= i < lat.length && a.equals(lat[i]) && b.equals(lon[i]);
        }
        check("here, then 50, 100, 200 and 300 km toward the sunset (241°) and the sunrise (119°): the research's points", same, got.toString().trim());
        boolean far = true;
        StringBuilder sb = new StringBuilder();
        for (int k = 1; k < SunsetForecast.DISTANCES_KM.length; k++) {
            double d = SunsetForecast.DISTANCES_KM[k];
            double[] q = SunsetForecast.destination(LAT, LON, 241, d);
            double back = km(LAT, LON, q[0], q[1]), az = bearing(LAT, LON, q[0], q[1]);
            far &= Math.abs(back - d) < 0.01 && Math.abs(az - 241) < 0.01;
            sb.append(String.format(Locale.US, "%.0f km at %.2f° ", back, az));
        }
        check("each point is its distance away along the azimuth (before rounding)", far, sb.toString().trim());
        String u = SunsetForecast.url(LAT, LON, 241);
        check("the forecast's address", u.startsWith("https://api.open-meteo.com/v1/forecast?"), u);
        check("  the five places in one request", "40.0,39.8,39.6,39.1,38.7".equals(query(u, "latitude")) && "-75.0,-75.5,-76.0,-77.0,-78.0".equals(query(u, "longitude")),
                query(u, "latitude") + " / " + query(u, "longitude"));
        String[] names = {"cloud_cover", "cloud_cover_low", "cloud_cover_mid", "cloud_cover_high", "visibility", "relative_humidity_2m", "precipitation"};
        String hourly = query(u, "hourly");
        boolean all = hourly != null;
        List<String> asked = new ArrayList<String>();
        if (hourly != null) for (String s : hourly.split(",")) asked.add(s);
        for (String n : names) all &= asked.contains(n);
        check("  the hourly cloud by height, cloud cover, visibility, humidity and rain, by Open-Meteo's names", all && asked.size() == names.length, hourly);
        check("  GMT unix times, two days and the day before, the nearest grid cell (sunsets over the sea)",
                "GMT".equals(query(u, "timezone")) && "unixtime".equals(query(u, "timeformat")) && "2".equals(query(u, "forecast_days"))
                        && "1".equals(query(u, "past_days")) && "nearest".equals(query(u, "cell_selection")), "");
        boolean tenth = query(u, "latitude").matches("(-?\\d+\\.\\d)(,-?\\d+\\.\\d)*") && query(u, "longitude").matches("(-?\\d+\\.\\d)(,-?\\d+\\.\\d)*");
        check("  nothing finer than 0.1° in it", tenth, "");
        String exact = SunsetForecast.url(40.0437, -74.9788, 241.37);
        check("  an exact place and azimuth give the same address as the town's (the line starts from the rounded place)", exact.equals(u), exact);
        String both = SunsetForecast.url(LAT, LON, 241, 119);
        check("  both lines in one request: here, the sunset's four, the sunrise's four", query(both, "latitude").split(",").length == 9
                && query(both, "longitude").startsWith("-75.0,-75.5,-76.0,-77.0,-78.0,-74.5,"), query(both, "longitude"));
        String air = SunsetForecast.aerosolUrl(LAT, LON, 241);
        check("the air-quality address: the haze at the same places", air.startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?")
                && "aerosol_optical_depth".equals(query(air, "hourly")) && query(u, "latitude").equals(query(air, "latitude"))
                && "unixtime".equals(query(air, "timeformat")), air);
        // the slot's geometry: the research's numbers
        double a2 = SunsetForecast.litUntilDeg(2), a5 = SunsetForecast.litUntilDeg(5), a9 = SunsetForecast.litUntilDeg(9);
        check("a cloud 2, 5 or 9 km up goes dark with the Sun 1.4°, 2.3° or 3.0° down",
                Math.abs(a2 - 1.4) < 0.05 && Math.abs(a5 - 2.3) < 0.05 && Math.abs(a9 - 3.0) < 0.05, f1(a2) + "°, " + f1(a5) + "°, " + f1(a9) + "°");
        double g2 = SunsetForecast.grazeKm(a2), g5 = SunsetForecast.grazeKm(a5), g9 = SunsetForecast.grazeKm(a9);
        check("  its last light skims the Earth 160, 252 and 339 km toward the Sun; 111 km for each degree",
                Math.abs(g2 - 160) < 1.5 && Math.abs(g5 - 252) < 1.5 && Math.abs(g9 - 339) < 1.5 && Math.abs(SunsetForecast.grazeKm(1) - 111.2) < 0.1,
                String.format(Locale.US, "%.0f, %.0f, %.0f km; %.1f km", g2, g5, g9, SunsetForecast.grazeKm(1)));
    }

    // ------------------------------------------------------------------------------------------------
    // the answer

    /** 18:00 GMT on 5 December 2026 (unix seconds), and the next six hours: tonight's sunset (21:36 GMT) is among them. */
    static final long T18 = 1796493600L;

    static String hours() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) sb.append(i > 0 ? "," : "").append(T18 + i * 3600L);
        return sb.toString();
    }

    /** One place's answer, as Open-Meteo writes it (the grid cell's own position, its height, the units, the hours). */
    static String place(int id, String lat, String lon, String elevation, String low, String mid, String high, String vis, String rh, String rain) {
        return "{\"latitude\":" + lat + ",\"longitude\":" + lon + ",\"generationtime_ms\":0.71,\"utc_offset_seconds\":0,\"timezone\":\"GMT\","
                + "\"timezone_abbreviation\":\"GMT\",\"elevation\":" + elevation + (id > 0 ? ",\"location_id\":" + id : "")
                + ",\"hourly_units\":{\"time\":\"unixtime\",\"cloud_cover\":\"%\",\"cloud_cover_low\":\"%\",\"cloud_cover_mid\":\"%\",\"cloud_cover_high\":\"%\","
                + "\"visibility\":\"m\",\"relative_humidity_2m\":\"%\",\"precipitation\":\"mm\"},\"hourly\":{\"time\":[" + hours() + "],"
                + "\"cloud_cover\":[" + high + "],\"cloud_cover_low\":[" + low + "],\"cloud_cover_mid\":[" + mid + "],\"cloud_cover_high\":[" + high + "],"
                + "\"visibility\":[" + vis + "],\"relative_humidity_2m\":[" + rh + "],\"precipitation\":[" + rain + "]}}";
    }

    static final String[] PLACES = {
            place(0, "39.98", "-74.98", "12.0", "0,0,0,0,0,0,0", "5,5,5,5,0,0,0", "40,45,50,50,50,45,40", "24140,24140,24140,24140,24140,24140,24140",
                    "48,50,55,58,62,66,70", "0.00,0.00,0.00,0.00,0.00,0.00,0.00"),
            place(1, "39.80", "-75.52", "31.0", "0,5,5,5,0,0,0", "0,0,0,0,0,0,0", "35,40,40,40,35,30,30", "24140,24140,24140,24140,24140,24140,24140",
                    "50,52,56,60,64,68,71", "0.00,0.00,0.00,0.00,0.00,0.00,0.00"),
            place(2, "39.59", "-75.98", "96.0", "10,10,10,10,10,15,20", "0,0,0,0,0,0,0", "20,20,15,15,10,10,10", "24140,24140,24140,24140,24140,24140,24140",
                    "52,54,57,61,65,69,72", "0.00,0.00,0.00,0.00,0.00,0.00,0.00"),
            place(3, "39.11", "-77.02", "121.0", "0,0,0,0,0,0,5", "0,0,0,0,0,0,0", "0,0,0,0,5,5,10", "24140,24140,null,24140,24140,24140,24140",
                    "55,57,60,63,67,70,74", "0.00,0.00,0.00,0.00,0.00,0.00,0.00"),
            place(4, "38.70", "-78.00", "352.0", "0,0,0,0,0,0,0", "0,0,0,0,0,0,0", "0,0,0,0,0,0,0", "24140,24140,24140,24140,24140,24140,24140",
                    "45,47,50,53,57,60,63", "0.00,0.00,0.00,0.00,0.00,0.00,0.00"),
    };

    static String array(String... parts) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < parts.length; i++) sb.append(i > 0 ? "," : "").append(parts[i]);
        return sb.append(']').toString();
    }

    static boolean throwsBad(String json) {
        try {
            SunsetForecast.parse(json);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    static void answer() {
        System.out.println("== Open-Meteo's answer for five places");
        check("the fixture's first hour is 18:00 GMT on 5 December 2026", T18 * 1000 == MoonshotTest.utc(2026, 12, 5, 18, 0), "");
        String json = array(PLACES);
        SunsetForecast.Forecast f = SunsetForecast.parse(json);
        check("a list of five places read as five", f.points.size() == 5, String.valueOf(f.points.size()));
        boolean order = f.points.size() == 5 && f.points.get(0).latDeg == 39.98 && f.points.get(4).lonDeg == -78.0;
        check("  in the order asked for, each with its grid cell's position", order, f.points.isEmpty() ? "" : f.points.get(0).latDeg + ", " + f.points.get(0).lonDeg);
        SunsetForecast.Series p0 = f.points.get(0);
        check("  the hours (GMT, ms) and the cloud by height", p0.ms.length == 7 && p0.ms[3] == (T18 + 3 * 3600) * 1000 && p0.high[3] == 50 && p0.mid[0] == 5
                && p0.low[2] == 0, p0.ms.length + " hours, high " + (p0.high.length > 3 ? p0.high[3] : -1) + "%");
        check("  visibility (m), humidity (%) and rain (mm)", p0.vis[0] == 24140 && p0.rh[6] == 70 && p0.rain[0] == 0, "");
        check("  a null in the answer is a gap (NaN), not zero", Double.isNaN(f.points.get(3).vis[2]) && f.points.get(3).vis[1] == 24140, "");
        SunsetForecast.Forecast r = SunsetForecast.parse(array(PLACES[4], PLACES[3], PLACES[2], PLACES[1], PLACES[0]));
        check("  the same list in another order is put back by location_id", r.points.size() == 5 && r.points.get(0).latDeg == 39.98
                && r.points.get(2).latDeg == 39.59 && r.points.get(4).latDeg == 38.70, "");
        List<SunsetForecast.Series> line = f.line(0);
        check("  the line: here and its four points; no second line in a one-line answer", line != null && line.size() == 5 && line.get(0) == p0
                && line.get(4) == f.points.get(4) && f.line(1) == null, "");
        SunsetForecast.Forecast one = SunsetForecast.parse(PLACES[0]);
        check("one place: a plain object, read as one", one.points.size() == 1 && one.points.get(0).high[3] == 50, "");
        boolean said = false;
        try {
            SunsetForecast.parse("{\"error\":true,\"reason\":\"Cannot initialize WeatherVariable from invalid String value cloud_cover_hig\"}");
        } catch (IllegalArgumentException e) {
            said = e.getMessage().contains("cloud_cover_hig");
        }
        check("the service's error: refused, with its reason", said, "");
        check("broken text, an empty list, an answer with no hours: refused", throwsBad("[{\"latitude\":40") && throwsBad("[]")
                && throwsBad("{\"latitude\":40.0,\"longitude\":-75.0}") && throwsBad(null), "");

        // the haze from the air-quality service, for the same places
        StringBuilder aq = new StringBuilder("[");
        double[] aod = {0.08, 0.09, 0.10, 0.12, 0.11};
        for (int i = 0; i < 5; i++) {
            aq.append(i > 0 ? "," : "").append("{\"latitude\":40.0,\"longitude\":-75.0,\"generationtime_ms\":1.2,\"utc_offset_seconds\":0,\"timezone\":\"GMT\",")
                    .append("\"timezone_abbreviation\":\"GMT\",\"elevation\":12.0").append(i > 0 ? ",\"location_id\":" + i : "")
                    .append(",\"hourly_units\":{\"time\":\"unixtime\",\"aerosol_optical_depth\":\"\"},\"hourly\":{\"time\":[").append(hours())
                    .append("],\"aerosol_optical_depth\":[");
            for (int h = 0; h < 7; h++) aq.append(h > 0 ? "," : "").append(String.format(Locale.US, "%.2f", aod[i]));
            aq.append("]}}");
        }
        aq.append(']');
        int got = SunsetForecast.addAerosol(f, aq.toString());
        check("the haze added to all five places", got == 5 && f.points.get(2).aod.length == 7 && f.points.get(2).aod[0] == 0.10, got + " places");

        // tonight's sunset from it
        DayGuide.Day d = DayGuide.day(LAT, LON, NOW, TZ);
        SunsetForecast.Outlook o = SunsetForecast.score(f.line(0), LAT, LON, d.sunset, false, NOW, TZ);
        check("scored from the answer: high cloud overhead, clear toward the sunset, clean air: Great", o != null && o.score >= 75 && "Great".equals(o.word),
                o == null ? "null" : o.score + " " + o.word + " · " + o.sentence);
        check("  the line's mean haze used (0.10, a clean sky)", o != null && Math.abs(o.aod - 0.10) < 0.005, o == null ? "" : f1(o.aod));
        if (o != null) SENTENCES.add(o.sentence);
        check("a time the forecast doesn't reach: no score", SunsetForecast.score(f.line(0), LAT, LON, d.sunset + 2 * 86_400_000L, false, NOW, TZ) == null, "");
    }

    // ------------------------------------------------------------------------------------------------
    // the score

    /**
     * A line of five places with the cloud {low, mid, high} (%) at each, the same every hour from 14 hours before
     * {@code event} to 6 after; the visibility (km), humidity (%) and rain round the time (mm in the hour) here, and the
     * rain each hour from 12 to 4 hours before.
     */
    static List<SunsetForecast.Series> line(long event, double[][] cloud, double visKm, double rh, double rainNow, double rainEarlier) {
        long t0 = (event / 3600_000L) * 3600_000L - 14 * 3600_000L;
        int n = 21;
        List<SunsetForecast.Series> out = new ArrayList<SunsetForecast.Series>();
        for (int k = 0; k < 5; k++) {
            SunsetForecast.Series s = new SunsetForecast.Series();
            s.ms = new long[n];
            s.cloud = new double[n];
            s.low = new double[n];
            s.mid = new double[n];
            s.high = new double[n];
            s.vis = new double[n];
            s.rh = new double[n];
            s.rain = new double[n];
            for (int i = 0; i < n; i++) {
                long t = t0 + i * 3600_000L;
                s.ms[i] = t;
                s.low[i] = cloud[k][0];
                s.mid[i] = cloud[k][1];
                s.high[i] = cloud[k][2];
                s.cloud[i] = 100 * (1 - (1 - cloud[k][0] / 100) * (1 - cloud[k][1] / 100) * (1 - cloud[k][2] / 100));
                s.vis[i] = visKm * 1000;
                s.rh[i] = rh;
                boolean now = t > event - 30 * 60_000L && t <= event + 90 * 60_000L, earlier = t > event - 12 * 3600_000L && t <= event - 4 * 3600_000L;
                s.rain[i] = k == 0 ? (now ? rainNow : earlier ? rainEarlier : 0) : 0;
            }
            out.add(s);
        }
        return out;
    }

    /** The same cloud at all five places. */
    static double[][] everywhere(double low, double mid, double high) {
        double[] c = {low, mid, high};
        return new double[][]{c, c, c, c, c};
    }

    /** Cloud overhead and 50 km out, another cloud at 50 to 300 km... as five {low, mid, high}. */
    static double[][] places(double[]... c) {
        return c;
    }

    static final double[] CLEAR = {0, 0, 0};

    static long sunset() {
        return DayGuide.day(LAT, LON, NOW, TZ).sunset;
    }

    static SunsetForecast.Outlook sunsetScore(double[][] cloud, double visKm, double rh, double rainNow, double rainEarlier) {
        SunsetForecast.Outlook o = SunsetForecast.score(line(sunset(), cloud, visKm, rh, rainNow, rainEarlier), LAT, LON, sunset(), false, NOW, TZ);
        if (o != null) SENTENCES.add(o.sentence + " " + o.best);
        return o;
    }

    static String show(SunsetForecast.Outlook o) {
        if (o == null) return "null";
        return String.format(Locale.US, "%d %s: canvas %.2f slot %.2f low %.2f air %.2f rain %.2f +%d · %s", o.score, o.word, o.canvas, o.slot, o.lowOverhead,
                o.air, o.rain, o.bonus, o.reason);
    }

    static SunsetForecast.Outlook great, good, overcast, wall, cloudless, rain, haze;

    static void scores() {
        System.out.println("== scoring tonight's sunset (40.0, -75.0, 5 December 2026)");
        double[] high50 = {0, 0, 50};
        great = sunsetScore(places(high50, high50, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0);
        check("high cloud overhead (50%), clear toward the Sun, clean air: Great", great != null && great.score >= 75 && "Great".equals(great.word), show(great));
        double[] mid40 = {0, 40, 0};
        good = sunsetScore(places(mid40, mid40, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0);
        check("middle cloud (40%) and clear toward the Sun: Good (middle cloud goes dark sooner than cirrus)", good != null && good.score >= 50
                && good.score < 75, show(good));
        overcast = sunsetScore(everywhere(100, 0, 0), 8, 92, 0, 0);
        check("low overcast: Poor", overcast != null && overcast.score < 25 && "Poor".equals(overcast.word), show(overcast));
        double[] wallCloud = {90, 0, 30};
        wall = sunsetScore(places(high50, wallCloud, wallCloud, wallCloud, wallCloud), 30, 60, 0, 0);
        check("high cloud overhead but a wall of low cloud toward the Sun: Poor", wall != null && wall.score < 25, show(wall));
        cloudless = sunsetScore(everywhere(0, 0, 0), 30, 60, 0, 0);
        check("a cloudless sky: a clean glow, Fair", cloudless != null && cloudless.score >= 25 && cloudless.score < 50 && "Fair".equals(cloudless.word), show(cloudless));
        rain = sunsetScore(everywhere(60, 90, 40), 10, 96, 1.5, 0);
        check("rain at sunset under thick cloud: Poor", rain != null && rain.score < 25 && rain.reason.startsWith("Rain"), show(rain));
        SunsetForecast.Outlook shower = sunsetScore(places(high50, high50, CLEAR, CLEAR, CLEAR), 30, 60, 1.0, 0);
        check("  rain (1 mm) even under a perfect canvas: no better than Fair", shower != null && shower.score < 50, show(shower));
        haze = sunsetScore(places(high50, high50, CLEAR, CLEAR, CLEAR), 6, 90, 0, 0);
        check("haze (6 km visibility) and damp air (90%) lower it below the clean sky's, and below Great", haze != null && great != null
                && haze.score < great.score - 20 && haze.score < 75 && haze.reason.startsWith("Hazy"), show(haze));
        SunsetForecast.Outlook damp = sunsetScore(places(high50, high50, CLEAR, CLEAR, CLEAR), 15, 97, 0, 0);
        check("  damp, misty air (97%, 15 km): muted, and said so", damp != null && damp.score < 75 && damp.reason.contains("humidity 97%"), show(damp));
        // the haze from the air-quality service wins over the visibility
        List<SunsetForecast.Series> smoky = line(sunset(), places(high50, high50, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0);
        for (SunsetForecast.Series s : smoky) {
            s.aodMs = s.ms;
            s.aod = new double[s.ms.length];
            java.util.Arrays.fill(s.aod, 1.2);
        }
        SunsetForecast.Outlook smoke = SunsetForecast.score(smoky, LAT, LON, sunset(), false, NOW, TZ);
        check("smoke (aerosol optical depth 1.2): 40, smoky or dusty air", smoke != null && smoke.score == 40 && smoke.reason.startsWith("Smoky"), show(smoke));
        if (smoke != null) SENTENCES.add(smoke.sentence);
        SunsetForecast.Outlook washed = sunsetScore(places(mid40, mid40, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0.5);
        check("rain this morning (4 mm), clear now: air rained clean, 10 more", washed != null && good != null && washed.bonus == 10
                && washed.score == good.score + 10 && washed.reason.contains("washed the air clean"), show(washed));
    }

    static void research() {
        System.out.println("== the research's worked cases");
        double[] high50 = {0, 0, 50}, low90 = {90, 0, 0}, low40 = {40, 0, 0};
        SunsetForecast.Outlook cirrus = sunsetScore(places(high50, high50, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0);
        check("50% cirrus with a clear slot: 100", cirrus != null && cirrus.score == 100, show(cirrus));
        check("a clear sky: 40, Fair (the research had 15; the brief asks Fair for a clean glow)", cloudless != null && cloudless.score == 40, show(cloudless));
        SunsetForecast.Outlook stratus = sunsetScore(everywhere(100, 0, 0), 30, 60, 0, 0);
        check("stratus everywhere: about 2", stratus != null && stratus.score <= 5, show(stratus));
        SunsetForecast.Outlook veil = sunsetScore(everywhere(0, 0, 100), 30, 60, 0, 0);
        check("high overcast with a clear slot: 60", veil != null && veil.score == 60, show(veil));
        SunsetForecast.Outlook nearWall = sunsetScore(places(high50, low90, low90, CLEAR, CLEAR), 30, 60, 0, 0);
        check("a wall of low cloud 50 to 100 km toward the sunset: 20", nearWall != null && nearWall.score == 20, show(nearWall));
        SunsetForecast.Outlook part = sunsetScore(places(high50, low40, low40, low40, low40), 30, 60, 0, 0);
        check("the slot 40% blocked: 72", part != null && part.score == 72, show(part));
    }

    // ------------------------------------------------------------------------------------------------
    // the sunrise

    static void sunrise() {
        System.out.println("== the sunrise: the same toward the east");
        long evening = MoonshotTest.utc(2026, 12, 6, 2, 0);
        DayGuide.Day tomorrow = DayGuide.day(LAT, LON, MoonshotTest.utc(2026, 12, 6, 15, 0), TZ);
        check("tomorrow's sunrise is in the south-east (about 119°)", Math.abs(tomorrow.sunriseAz - 119) < 1.5 && "south-east".equals(DayGuide.way(tomorrow.sunriseAz)),
                f1(tomorrow.sunriseAz) + "° " + DayGuide.way(tomorrow.sunriseAz));
        double[][] p = SunsetForecast.points(LAT, LON, tomorrow.sunriseAz);
        boolean east = true;
        for (int k = 1; k < p.length; k++) east &= p[k][1] > p[k - 1][1] && p[k][0] < LAT;
        check("  its points run east and a little south", east, p[4][0] + ", " + p[4][1]);
        // here, a clear west line, and an east line with a wall of low cloud: one request, two lines
        double[][] west = places(new double[]{0, 0, 50}, new double[]{0, 0, 50}, CLEAR, CLEAR, CLEAR), eastWall = everywhere(90, 0, 0);
        List<SunsetForecast.Series> w = line(tomorrow.sunrise, west, 30, 60, 0, 0), e = line(tomorrow.sunrise, eastWall, 30, 60, 0, 0);
        SunsetForecast.Forecast f = new SunsetForecast.Forecast();
        f.points.addAll(w);
        f.points.addAll(e.subList(1, 5));
        SunsetForecast.Outlook dawn = SunsetForecast.score(f.line(1), LAT, LON, tomorrow.sunrise, true, evening, TZ);
        check("the sunrise reads the east line: a wall of cloud toward the sunrise, Poor", dawn != null && dawn.score < 25
                && dawn.reason.contains("toward the sunrise"), show(dawn));
        long sunsetBefore = DayGuide.day(LAT, LON, MoonshotTest.utc(2026, 12, 6, 15, 0), TZ).sunset;
        List<SunsetForecast.Series> w2 = line(sunsetBefore, west, 30, 60, 0, 0);
        SunsetForecast.Outlook dusk = SunsetForecast.score(w2, LAT, LON, sunsetBefore, false, evening, TZ);
        check("  while the west line, clear, gives the sunset a great chance", dusk != null && dusk.score >= 75, show(dusk));
        List<SunsetForecast.Series> clearEast = line(tomorrow.sunrise, places(new double[]{0, 0, 50}, new double[]{0, 0, 50}, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0);
        SunsetForecast.Outlook morning = SunsetForecast.score(clearEast, LAT, LON, tomorrow.sunrise, true, evening, TZ);
        check("a clear east under high cloud: Great, in the sunrise's words", morning != null && morning.score >= 75
                && morning.sentence.startsWith("Tomorrow's sunrise at 7:") && morning.sentence.contains("toward the sunrise is clear for 300 km"),
                morning == null ? "" : morning.sentence);
        check("  best before sunrise: from the Sun 3.5° down until 10 minutes before it rises", morning != null && morning.bestToMs == tomorrow.sunrise - 10 * 60_000L
                && morning.bestFromMs < morning.bestToMs && morning.best.contains("before sunrise")
                && Math.abs(Tonight.sunAlt(morning.bestFromMs, LAT * Math.PI / 180, LON * Math.PI / 180) + 3.5) < 0.1, morning == null ? "" : morning.best);
        SunsetForecast.Outlook early = SunsetForecast.score(clearEast, LAT, LON, tomorrow.sunrise, true, MoonshotTest.utc(2026, 12, 6, 10, 0), TZ);
        check("  seen at 5 AM it's this morning's sunrise", early != null && early.sentence.startsWith("This morning's sunrise at 7:"),
                early == null ? "" : early.sentence);
        if (morning != null) SENTENCES.add(morning.sentence + " " + morning.best);
        if (dawn != null) SENTENCES.add(dawn.sentence);
    }

    // ------------------------------------------------------------------------------------------------
    // the words

    static void words() {
        System.out.println("== the words");
        String s = great == null ? "" : great.sentence;
        check("the Day tab's line, as the brief has it", s.matches("Tonight's sunset at 4:3\\d PM: a great chance of colour\\. High cloud overhead \\(50%\\) to "
                + "catch the light, and the sky toward the sunset is clear for 300 km, so the sunlight can get under it\\."), s);
        check("  Good, Fair and Poor in their words", good != null && good.sentence.contains(": a good chance of colour. Middle-level cloud overhead (40%)")
                && cloudless != null && cloudless.sentence.contains(": a fair chance of colour.") && overcast != null
                && overcast.sentence.contains(": little chance of colour."), "");
        check("  the reasons: the wall, the low cloud, the clear sky (and where to look instead)", wall != null && wall.reason.startsWith("A wall of low cloud toward "
                + "the sunset (90% about 50 km away)") && overcast != null && overcast.reason.startsWith("Low cloud overhead (100%)") && cloudless != null
                && cloudless.reason.contains("no clouds to catch the colour") && cloudless.reason.contains("Belt of Venus"),
                (wall == null ? "" : wall.reason) + " | " + (overcast == null ? "" : overcast.reason));
        boolean bestOk = great != null && great.best.startsWith("Best from about 10 minutes after sunset until about 4:5") && great.bestFromMs == great.eventMs + 10 * 60_000L
                && Math.abs(Tonight.sunAlt(great.bestToMs, LAT * Math.PI / 180, LON * Math.PI / 180) + 3.5) < 0.1;
        check("  when: from 10 minutes after sunset until the Sun is 3.5° down (a high canvas)", bestOk, great == null ? "" : great.best);
        check("  middle cloud's show ends sooner (the Sun 2.5° down); none for a poor one", good != null && great != null && good.bestToMs < great.bestToMs
                && overcast != null && overcast.best.isEmpty(), good == null ? "" : good.best);
        long next = DayGuide.day(LAT, LON, NOW + 86_400_000L, TZ).sunset;
        SunsetForecast.Outlook later = SunsetForecast.score(line(next, places(new double[]{0, 0, 50}, new double[]{0, 0, 50}, CLEAR, CLEAR, CLEAR), 30, 60, 0, 0),
                LAT, LON, next, false, NOW - 3 * 3600_000L, TZ);
        check("a sunset more than 18 hours away: tomorrow's, and less certain", later != null && later.ahead && later.sentence.startsWith("Tomorrow's sunset")
                && later.sentence.contains("may change"), later == null ? "" : later.sentence);
        if (later != null) SENTENCES.add(later.sentence);
        boolean plain = true;
        String bad = "";
        for (String t : SENTENCES) {
            if (t.contains("—") || t.contains("–") || t.contains("  ") || t.contains("NaN")) {
                plain = false;
                bad = t;
            }
        }
        check("no dashes, double spaces or NaNs in any of the " + SENTENCES.size() + " sentences", plain, bad);
    }

    // ------------------------------------------------------------------------------------------------
    // the Earth's shadow

    static void geometry() {
        System.out.println("== the Earth's shadow: the research's geometry");
        double[] dep = {1, 2, 3, 4, 6}, km = {1.0, 3.9, 8.7, 15.6, 35};
        boolean ok = true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dep.length; i++) {
            double h = EarthShadow.heightKm(dep[i]);
            ok &= Math.abs(h - km[i]) < 0.06 * Math.max(1, km[i] / 10);
            sb.append(String.format(Locale.US, "%.1f ", h));
        }
        check("the shadow's top over you: 1.0, 3.9, 8.7, 15.6 and 35 km with the Sun 1°, 2°, 3°, 4° and 6° down", ok, sb.toString().trim() + " km");
        double[] d2 = {0, 1, 2, 2.5, 3}, edge = {0.4, 1.6, 3.6, 5.3, 8.0};
        ok = true;
        sb = new StringBuilder();
        for (int i = 0; i < d2.length; i++) {
            double e = EarthShadow.edgeDeg(d2[i]);
            ok &= Math.abs(e - edge[i]) < 0.1;
            sb.append(String.format(Locale.US, "%.2f° ", e));
        }
        check("its edge opposite the Sun: 0.4°, 1.6°, 3.6°, 5.3° and 8° with the Sun 0°, 1°, 2°, 2.5° and 3° down", ok, sb.toString().trim());
        boolean rising = true;
        double last = -1;
        for (double d = 0; d <= 4.1; d += 0.1) {
            double e = EarthShadow.edgeDeg(d);
            rising &= e > last;
            last = e;
        }
        check("  it climbs all the way, racing up after 3°, and has dissolved by 4.5°", rising && EarthShadow.edgeDeg(3.5) > 12 && Double.isNaN(EarthShadow.edgeDeg(4.5)),
                f1(EarthShadow.edgeDeg(3.5)) + "° at 3.5°");
        check("  above the point opposite the Sun (δ up) all along", EarthShadow.edgeDeg(1) > 1 && EarthShadow.edgeDeg(2) > 2 && EarthShadow.edgeDeg(3) > 3, "");
        check("the Belt: 3° to 6° thick (the AMS glossary)", EarthShadow.beltDeg(0.83) >= 3 && EarthShadow.beltDeg(2) == 5 && EarthShadow.beltDeg(5) == 6, "");
        double top25 = EarthShadow.edgeDeg(2.5) + EarthShadow.beltDeg(2.5), top3 = EarthShadow.edgeDeg(3) + EarthShadow.beltDeg(3);
        check("  reaching 10° to 20° up as it rises (Sky at Night, Wikipedia)", top25 >= 10 && top3 <= 20, f1(top25) + "° and " + f1(top3) + "°");
        double t = EarthShadow.edgeDeg(2);
        check("an arch: highest opposite the Sun, lower 60° round, down to the horizon 90° round", Math.abs(EarthShadow.archDeg(t, 0) - t) < 1e-9
                && EarthShadow.archDeg(t, 60) < t * 0.6 && EarthShadow.archDeg(t, 60) > t * 0.4 && EarthShadow.archDeg(t, 90) < 1e-9 && EarthShadow.archDeg(t, 120) == 0,
                f1(EarthShadow.archDeg(t, 60)) + "° at 60°");
    }

    static void tonight() {
        System.out.println("== the Earth's shadow tonight and tomorrow morning");
        DayGuide.Day d = DayGuide.day(LAT, LON, NOW, TZ);
        double lat = LAT * Math.PI / 180, lon = LON * Math.PI / 180;
        long two = d.sunset;
        while (Tonight.sunAlt(two, lat, lon) > -2) two += 30_000L;
        EarthShadow.View v = EarthShadow.at(LAT, LON, two);
        check("the Sun 2° down after sunset: visible, at its best", v.visible && v.evening && v.stage == EarthShadow.Stage.BEST,
                String.format(Locale.US, "%.2f° down, %s", v.depression, v.stage));
        check("  opposite the Sun", Math.abs(Math.abs(MoonGeo.norm180(v.az - v.sunAz)) - 180) < 1e-6,
                f1(v.az) + "° (Sun " + f1(v.sunAz) + "°)");
        check("  facing " + DayGuide.way(v.az), "north-east".equals(DayGuide.way(v.az)) && Math.abs(v.alt - v.depression) < 1e-9, "");
        check("  the band: the shadow up to the edge, the Belt 3° to 6° above it", Math.abs(v.shadowTop - EarthShadow.edgeDeg(v.depression)) < 1e-9
                && v.beltLow == v.shadowTop && v.beltHigh - v.beltLow >= 3 && v.beltHigh - v.beltLow <= 6,
                String.format(Locale.US, "shadow 0-%.1f°, Belt %.1f-%.1f°", v.shadowTop, v.beltLow, v.beltHigh));
        double[] here = v.bandAt(v.az), side = v.bandAt(v.az + 80), behind = v.bandAt(v.sunAz);
        check("  across half the horizon, lower to the sides, none toward the Sun", here != null && Math.abs(here[0] - v.shadowTop) < 1e-9 && side != null
                && side[0] < here[0] / 4 && behind == null && Math.abs(Math.abs(MoonGeo.norm180(v.azTo - v.azFrom)) - 180) < 1e-6,
                String.format(Locale.US, "%.0f° to %.0f°", v.azFrom, v.azTo));
        check("  the window: sunset to the Sun 6° down, best at 2° down", Math.abs(v.fromMs - d.sunset) < 60_000L && Math.abs(v.toMs - d.bluePmEnd) < 60_000L
                && Math.abs(Tonight.sunAlt(v.bestMs, lat, lon) + 2) < 0.06,
                Tonight.clock(v.fromMs, TZ) + " to " + Tonight.clock(v.toMs, TZ) + ", best " + Tonight.clock(v.bestMs, TZ));
        String w = EarthShadow.words(v, TZ);
        SENTENCES.add(w);
        check("  in words", w.startsWith("Turn round and face north-east: the dark band along the horizon, 4° high, is the shadow of the whole Earth. "
                + "The pink above it is the Belt of Venus.") && w.contains("until it fades at about 5:"), w);
        EarthShadow.View soon = EarthShadow.at(LAT, LON, d.sunset + 30_000L);
        check("just after sunset: a thin band, 1° or 2° high", soon.visible && soon.stage == EarthShadow.Stage.LOW && soon.shadowTop > 1 && soon.shadowTop < 2,
                f1(soon.shadowTop) + "°");
        EarthShadow.View late = EarthShadow.at(LAT, LON, d.sunset + 28 * 60_000L);
        String lw = EarthShadow.words(late, TZ);
        SENTENCES.add(lw);
        check("the Sun about 5° down: still in the window, but risen high and fading", late.visible && late.stage == EarthShadow.Stage.FADING
                && Double.isNaN(late.shadowTop) && lw.contains("fading into the night sky"), String.format(Locale.US, "%.1f° down: %s", late.depression, lw));
        EarthShadow.View dark = EarthShadow.at(LAT, LON, d.bluePmEnd + 10 * 60_000L);
        check("the Sun past 6° down: not visible", !dark.visible && Double.isNaN(dark.shadowTop) && dark.bandAt(dark.az) == null, f1(dark.depression) + "° down");
        EarthShadow.View noon = EarthShadow.at(LAT, LON, d.noon);
        String nw = EarthShadow.words(noon, TZ);
        SENTENCES.add(nw);
        check("at noon: not now, but tonight, facing north-east, with the best time", !noon.visible && noon.evening && "north-east".equals(DayGuide.way(noon.faceAz))
                && Math.abs(noon.fromMs - d.sunset) < 60_000L && nw.startsWith("After sunset, turn round and face north-east") && nw.contains("Best at about 4:"), nw);
        // tomorrow morning: the Sun 2° down before sunrise
        DayGuide.Day t = DayGuide.day(LAT, LON, MoonshotTest.utc(2026, 12, 6, 15, 0), TZ);
        long m = t.sunrise;
        while (Tonight.sunAlt(m, lat, lon) > -2) m -= 30_000L;
        EarthShadow.View dawn = EarthShadow.at(LAT, LON, m);
        String dw = EarthShadow.words(dawn, TZ);
        SENTENCES.add(dw);
        check("before sunrise: visible in the north-west, sinking as sunrise comes", dawn.visible && !dawn.evening && "north-west".equals(DayGuide.way(dawn.az))
                && dw.startsWith("Face north-west, away from where the Sun will rise") && dw.contains("sinking") && Math.abs(dawn.toMs - t.sunrise) < 60_000L, dw);
        EarthShadow.View night = EarthShadow.at(LAT, LON, MoonshotTest.utc(2026, 12, 6, 7, 0));
        String gw = EarthShadow.words(night, TZ);
        SENTENCES.add(gw);
        // the best moment is the Sun 2° down, about 7:00 AM here (sunrise 7:12): the same moment as dawn's above
        check("at 2 AM: next before sunrise, facing north-west", !night.visible && !night.evening && Math.abs(night.fromMs - t.blueAm) < 60_000L
                && Math.abs(night.bestMs - m) < 90_000L && gw.startsWith("Before sunrise, face north-west")
                && gw.contains("Best at about " + Tonight.clock(night.bestMs, TZ)), gw);
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    /**
     * A twilight sky through view {@code v}, the Sun at {@code sun}: clear and blue, paler low down, the ground dark below
     * the horizon; with {@code bands}, the dark blue-grey shadow and the pink Belt above it drawn {@code shift} degrees
     * higher than predicted, with soft edges.
     */
    static int[] twilight(SkyWindow.View v, double[] sun, boolean bands, double shift, long seed) {
        int w = CloudTest.W, h = CloudTest.H;
        double dep = -Math.toDegrees(Math.asin(sun[2]));
        double top = EarthShadow.edgeDeg(dep) + shift, beltTop = top + EarthShadow.beltDeg(dep);
        double az0 = Math.toDegrees(Math.atan2(-sun[0], -sun[1]));
        Random rnd = new Random(seed);
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double[] e = v.enuAt(x + 0.5, y + 0.5);
                double alt = Math.toDegrees(Math.asin(e[2]));
                double r, g, b;
                if (alt < 0) {
                    r = 0.010;
                    g = 0.010;
                    b = 0.012;
                } else {
                    double hz = Math.exp(-alt / 12);
                    r = 0.035 + 0.045 * hz;
                    g = 0.060 + 0.045 * hz;
                    b = 0.140 + 0.030 * hz;
                    if (bands) {
                        double off = MoonGeo.norm180(Math.toDegrees(Math.atan2(e[0], e[1])) - az0);
                        double ea = EarthShadow.archDeg(top, off), ba = EarthShadow.archDeg(beltTop, off);
                        double in = CloudTest.smooth(ea + 0.4, ea - 0.4, alt), pink = (1 - in) * CloudTest.smooth(ba + 0.8, ba - 0.8, alt);
                        r += pink * 0.10;
                        g += pink * 0.035;
                        b += pink * 0.02;
                        r *= 1 - 0.55 * in;
                        g *= 1 - 0.45 * in;
                        b *= 1 - 0.25 * in;
                    }
                }
                px[y * w + x] = 0xFF000000 | CloudTest.clamp(DayTest.srgb(r) + CloudTest.noise(rnd)) << 16
                        | CloudTest.clamp(DayTest.srgb(g) + CloudTest.noise(rnd)) << 8 | CloudTest.clamp(DayTest.srgb(b) + CloudTest.noise(rnd));
            }
        }
        return px;
    }

    static String show(EarthShadow.Look k) {
        return String.format(Locale.US, "darker %.2f, bluer %.2f, pinker %.2f; %d/%d/%d px; edge %.1f°, Belt to %.1f°%s", k.darker, k.bluer, k.pinker, k.nShadow,
                k.nBelt, k.nAbove, k.edgeDeg, k.beltDeg, k.why.isEmpty() ? "" : " · " + k.why);
    }

    static void camera(File out) throws Exception {
        System.out.println("== the camera: the Earth's shadow and the Belt of Venus in a picture");
        // the Sun 2° down in the west-south-west; the camera turned round, 8° up
        double[] sun = CloudTest.enu(-2, 241);
        SkyWindow.View v = CloudTest.view(61, 8);
        int[] bands = twilight(v, sun, true, 0, 61);
        DayTest.writePng(new File(out, "shadow-bands.png"), bands, CloudTest.W, CloudTest.H);
        EarthShadow.Look k = EarthShadow.look(bands, CloudTest.W, CloudTest.H, CloudTest.sky(v), sun, Double.NaN);
        check("a twilight sky with both bands: the shadow found (darker and bluer below the edge)", k.shadow && k.darker >= 0.3 && k.bluer >= 0.3, show(k));
        check("  and the Belt (pinker than the sky above it)", k.belt && k.pinker >= 0.5, show(k));
        check("  in words", EarthShadow.lookWords(k).startsWith("Caught: the Earth's shadow"), EarthShadow.lookWords(k));
        SENTENCES.add(EarthShadow.lookWords(k));
        int[] off = twilight(v, sun, true, 1.0, 62);
        EarthShadow.Look k2 = EarthShadow.look(off, CloudTest.W, CloudTest.H, CloudTest.sky(v), sun, Double.NaN);
        check("the bands 1° higher than predicted: still both found", k2.shadow && k2.belt, show(k2));
        int[] plain = twilight(v, sun, false, 0, 63);
        DayTest.writePng(new File(out, "shadow-plain.png"), plain, CloudTest.W, CloudTest.H);
        EarthShadow.Look k3 = EarthShadow.look(plain, CloudTest.W, CloudTest.H, CloudTest.sky(v), sun, Double.NaN);
        check("a plain twilight sky, paler low down: neither", !k3.shadow && !k3.belt, show(k3));
        EarthShadow.Look k4 = EarthShadow.look(bands, CloudTest.W, CloudTest.H, CloudTest.sky(v), sun, 6);
        check("trees 6° high hide the shadow: the Belt still found, and why the shadow isn't", !k4.shadow && k4.belt && !k4.why.isEmpty(), show(k4));
        EarthShadow.Look k5 = EarthShadow.look(bands, CloudTest.W, CloudTest.H, CloudTest.sky(v), CloudTest.enu(10, 241), Double.NaN);
        check("the Sun up: not looked for, and why", !k5.shadow && !k5.belt && k5.why.startsWith("The Sun is up"), k5.why);
        SkyWindow.View wrong = CloudTest.view(241, 8);
        EarthShadow.Look k6 = EarthShadow.look(bands, CloudTest.W, CloudTest.H, CloudTest.sky(wrong), sun, Double.NaN);
        check("the camera turned toward the Sun: asked to turn round", !k6.shadow && !k6.belt && k6.why.startsWith("Point the camera opposite the Sun"), k6.why);
    }
}
