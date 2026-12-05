package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The sunset (and sunrise) colour forecast (3.9, the Day tab): how likely tonight's sunset is to light the sky red and
 * gold, from the weather forecast here and along the line toward the Sun.
 * <p>
 * What makes colour, as the sunset forecasters put it (SunsetWx; Alpenglow; Kuhns's patent US10459119B2, behind
 * Skyfire; Stephen Corfidi of NOAA's Storm Prediction Center): <b>a canvas</b>, cloud overhead to catch the light, best
 * high and middle cloud (cirrus, altocumulus) over about 30 to 70% of the sky, since reds "most often grace cirrus and
 * altocumulus" and seldom the low grey layers; <b>a slot</b>, clear air under the canvas toward the Sun, so the
 * sunlight, already reddened by its long path through the air, can get under the clouds and light them from below;
 * and <b>clean air</b>: haze, smoke and damp air scatter all colours alike and wash the sky out ("clean air is, in fact,
 * the main ingredient common to brightly colored sunrises and sunsets": Corfidi), which is why the air behind a cold
 * front, rained clean, gives the best shows. A cloudless sky gives a clean glow with little drama; low overcast or rain
 * hides it all.
 * <p>
 * Why the slot reaches so far (R = 6371 km): with the Sun δ below the horizon, the ray that lights a cloud over you
 * passes lowest R·δ toward the Sun (111 km for each degree), R(sec δ − 1) below the cloud, so a cloud h up stays lit
 * until δ = acos(R/(R + h)): 1.4° for 2 km, 2.3° for 5 km, 3.0° for 9 km, its light skimming the Earth 160, 252 and
 * 339 km away. Low cloud 50 to 300 km toward the Sun decides the show (Lee and Hernández-Andrés 2003: clouds "hundreds
 * of kilometres away" can stop it). So Open-Meteo's forecast is read here and 50, 100, 200 and 300 km along the Sun's
 * azimuth in one request, with the haze from its air-quality service (CAMS's aerosol optical depth at 550 nm). The line
 * is worked out from the place already rounded to 0.1° (about 10 km) and the azimuth to the degree, and each point is
 * rounded to 0.1°, so nothing more exact than the town leaves the phone.
 * <p>
 * The score (0 to 100) multiplies five factors, each 0 to 1: the canvas (how much cloud, and how high: overhead, low
 * cloud goes dark about 5 to 8 minutes after sunset, middle cloud 10 to 15, cirrus 15 to 20, so the higher the canvas
 * the longer the show), the slot, low cloud overhead, the air and rain; then adds 10 for air rained clean. Poor below
 * 25, Fair to 50, Good to 75, Great above (Alpenglow: 50 is worth going out for, 75 is great). The rules and their
 * numbers are the 3.9 research's synthesis of the forecasters' rules of thumb, not physics: to be checked against real
 * sunsets. Before sunrise it all works the same way toward the sunrise.
 */
public final class SunsetForecast {
    private SunsetForecast() {}

    /** The Earth's mean radius (km). */
    public static final double R_KM = 6371;
    /** Where the forecast is read, in km toward the Sun: here, then out along the line. */
    public static final double[] DISTANCES_KM = {0, 50, 100, 200, 300};
    /** The hourly variables asked for, by Open-Meteo's names. */
    public static final String HOURLY = "cloud_cover,cloud_cover_low,cloud_cover_mid,cloud_cover_high,visibility,relative_humidity_2m,precipitation";
    /** The air-quality variable asked for: the aerosol optical depth at 550 nm (haze, smoke and dust through the whole air). */
    public static final String AEROSOL = "aerosol_optical_depth";
    /** The words' thresholds: Fair from 25, Good from 50, Great from 75 (Alpenglow's 50 and 75). */
    public static final int FAIR = 25, GOOD = 50, GREAT = 75;
    /** How long cloud overhead stays lit after sunset (minutes): low, middle and high (the research's 5-8, 10-15 and 15-20). */
    public static final double[] SHOW_MIN = {6.5, 12.5, 17.5};
    /** The best colour lasts until the Sun is this far down (degrees), for a low, middle and high canvas. */
    public static final double[] UNTIL_DEG = {1.5, 2.5, 3.5};
    /** A clear sky's canvas: a clean glow but little drama (Fair, with clean air). */
    public static final double CLEAR_CANVAS = 0.4;
    /** How much low cloud counts in the canvas: it catches little colour. */
    public static final double LOW_CANVAS = 0.4;
    /** The slot's weights at 50, 100, 200 and 300 km for a middle canvas, and for a high one, whose light comes from further. */
    public static final double[] SLOT_MID = {0.30, 0.35, 0.25, 0.10}, SLOT_HIGH = {0.15, 0.25, 0.30, 0.30};
    /** A point toward the Sun counts as clear with less blocking cloud than this (0 to 1). */
    public static final double CLEAR_BELOW = 0.3;
    /** Rain in the hour (mm) from which the colour is muted. */
    public static final double RAIN_MM = 0.2;
    /** Air rained clean: this much rain in the 12 hours before (mm) earns {@link #BONUS} points. */
    public static final double WASHED_MM = 1;
    /** The rained-clean bonus (points). */
    public static final int BONUS = 10;
    /** A forecast further ahead than this (ms) is less certain, and says so. */
    public static final long AHEAD_MS = 18 * 3600_000L;

    // ------------------------------------------------------------------------------------------------
    // the line toward the Sun

    /** The point {@code km} from a place along {@code azimuthDeg} (a great circle): {latitude, longitude} in degrees. */
    public static double[] destination(double latDeg, double lonDeg, double azimuthDeg, double km) {
        double d = km / R_KM, th = Math.toRadians(azimuthDeg), la = Math.toRadians(latDeg);
        double s = Math.sin(la) * Math.cos(d) + Math.cos(la) * Math.sin(d) * Math.cos(th);
        double la2 = Math.asin(Math.max(-1, Math.min(1, s)));
        double dLon = Math.atan2(Math.sin(th) * Math.sin(d) * Math.cos(la), Math.cos(d) - Math.sin(la) * s);
        return new double[]{Math.toDegrees(la2), MoonGeo.norm180(lonDeg + Math.toDegrees(dLon))};
    }

    /** How far toward the Sun (km) the ray lighting a cloud over you passes lowest, with the Sun {@code depDeg} down: R·δ. */
    public static double grazeKm(double depDeg) {
        return R_KM * Math.toRadians(depDeg);
    }

    /** How far down the Sun is (degrees) when a cloud {@code hKm} over you goes dark: acos(R/(R + h)). */
    public static double litUntilDeg(double hKm) {
        return Math.toDegrees(Math.acos(R_KM / (R_KM + hKm)));
    }

    /**
     * The places asked for, rounded to 0.1°: here first, then for each azimuth its points at 50, 100, 200 and 300 km.
     * The line starts from the place already rounded, along the azimuth rounded to the degree.
     */
    public static double[][] points(double latDeg, double lonDeg, double... azimuthsDeg) {
        int per = DISTANCES_KM.length - 1;
        double lat0 = tenth(latDeg), lon0 = tenth(MoonGeo.norm180(lonDeg));
        double[][] out = new double[1 + per * azimuthsDeg.length][];
        out[0] = new double[]{lat0, lon0};
        for (int a = 0; a < azimuthsDeg.length; a++) {
            double az = Math.round(MoonGeo.norm360(azimuthsDeg[a]));
            for (int k = 1; k <= per; k++) {
                double[] p = destination(lat0, lon0, az, DISTANCES_KM[k]);
                out[1 + a * per + k - 1] = new double[]{tenth(p[0]), tenth(p[1])};
            }
        }
        return out;
    }

    /**
     * Open-Meteo's address for here and the line toward the Sun along each azimuth (the sunset's, or the sunset's and
     * then the sunrise's: nine points in one request). The hours come in GMT unix time, as {@link Contrails}'s do;
     * {@code past_days=1} gives the rain of the 12 hours before a morning, and {@code cell_selection=nearest} keeps a
     * point out at sea at sea (a sunset over the ocean) instead of moving it to the coast.
     */
    public static String url(double latDeg, double lonDeg, double... azimuthsDeg) {
        double[][] p = points(latDeg, lonDeg, azimuthsDeg);
        return "https://api.open-meteo.com/v1/forecast?latitude=" + list(p, 0) + "&longitude=" + list(p, 1) + "&hourly=" + HOURLY
                + "&forecast_days=2&past_days=1&cell_selection=nearest&timezone=GMT&timeformat=unixtime";
    }

    /** The air-quality service's address for the same points: the haze, smoke and dust (CAMS, credited with the forecast). */
    public static String aerosolUrl(double latDeg, double lonDeg, double... azimuthsDeg) {
        double[][] p = points(latDeg, lonDeg, azimuthsDeg);
        return "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + list(p, 0) + "&longitude=" + list(p, 1) + "&hourly=" + AEROSOL
                + "&forecast_days=2&past_days=1&timezone=GMT&timeformat=unixtime";
    }

    private static double tenth(double v) {
        double r = Math.round(v * 10) / 10.0;
        return r == 0 ? 0 : r;
    }

    private static String list(double[][] p, int k) {
        StringBuilder sb = new StringBuilder();
        for (double[] q : p) {
            if (sb.length() > 0) sb.append(',');
            sb.append(String.format(Locale.US, "%.1f", q[k]));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // the answer

    /** One point's hourly forecast: times (Unix ms) and the values (%, m, mm), NaN where missing. */
    public static final class Series {
        /** The forecast's own grid point (degrees): within a few km of the one asked for. */
        public double latDeg = Double.NaN, lonDeg = Double.NaN;
        public long[] ms = new long[0];
        public double[] cloud = new double[0], low = new double[0], mid = new double[0], high = new double[0], vis = new double[0],
                rh = new double[0], rain = new double[0];
        /** The aerosol optical depth from the air-quality service, on its own hours (empty without it). */
        public long[] aodMs = new long[0];
        public double[] aod = new double[0];
    }

    /** The answer: every point, in the order asked for. */
    public static final class Forecast {
        public final List<Series> points = new ArrayList<Series>();

        /** The {@code k}th azimuth's line as asked for in {@link #url} (0 the first): here and its four points, or null if the answer hasn't them. */
        public List<Series> line(int k) {
            int per = DISTANCES_KM.length - 1;
            if (k < 0 || points.size() < 1 + per * (k + 1)) return null;
            List<Series> out = new ArrayList<Series>();
            out.add(points.get(0));
            for (int i = 0; i < per; i++) out.add(points.get(1 + per * k + i));
            return out;
        }
    }

    /**
     * Reads Open-Meteo's answer: one object for one place, or a list of them for several ("the JSON output changes to a
     * list of structures"), put in the order asked for by their {@code location_id} (written for all but the first).
     * Throws IllegalArgumentException if it isn't a forecast (broken text, the service's error, no hours).
     */
    public static Forecast parse(String json) {
        Forecast f = new Forecast();
        boolean any = false;
        for (JsonTree.Obj o : objects(json)) {
            Series s = new Series();
            s.latDeg = o.num("latitude", Double.NaN);
            s.lonDeg = o.num("longitude", Double.NaN);
            JsonTree.Obj h = o.obj("hourly");
            if (h != null) {
                long[] ms = times(h.nums("time"));
                int n = ms.length;
                s.ms = ms;
                s.cloud = field(h, "cloud_cover", n);
                s.low = field(h, "cloud_cover_low", n);
                s.mid = field(h, "cloud_cover_mid", n);
                s.high = field(h, "cloud_cover_high", n);
                s.vis = field(h, "visibility", n);
                s.rh = field(h, "relative_humidity_2m", n);
                s.rain = field(h, "precipitation", n);
                any |= n > 0;
            }
            f.points.add(s);
        }
        if (!any) throw new IllegalArgumentException("no hourly forecast in the answer");
        return f;
    }

    /**
     * Adds the air-quality service's answer (for the same points, in the same order) to a forecast: how many points got
     * an aerosol optical depth. Throws IllegalArgumentException if it isn't an answer.
     */
    public static int addAerosol(Forecast f, String json) {
        List<JsonTree.Obj> objs = objects(json);
        int got = 0;
        for (int i = 0; i < objs.size() && i < f.points.size(); i++) {
            JsonTree.Obj h = objs.get(i).obj("hourly");
            if (h == null) continue;
            long[] ms = times(h.nums("time"));
            double[] a = field(h, AEROSOL, ms.length);
            Series s = f.points.get(i);
            s.aodMs = ms;
            s.aod = a;
            for (double v : a) {
                if (!Double.isNaN(v)) {
                    got++;
                    break;
                }
            }
        }
        return got;
    }

    @SuppressWarnings("unchecked")
    private static List<JsonTree.Obj> objects(String json) {
        if (json == null) throw new IllegalArgumentException("no answer");
        Object v = JsonTree.parse(json);
        List<JsonTree.Obj> out = new ArrayList<JsonTree.Obj>();
        if (v instanceof Map) out.add(new JsonTree.Obj((Map<String, Object>) v));
        else if (v instanceof List) {
            for (Object o : (List<Object>) v) if (o instanceof Map) out.add(new JsonTree.Obj((Map<String, Object>) o));
        }
        if (out.isEmpty()) throw new IllegalArgumentException("not a forecast");
        if (out.get(0).bool("error", false)) throw new IllegalArgumentException("the forecast service said: " + out.get(0).str("reason", "no"));
        // Open-Meteo leaves out location_id 0; a stable sort keeps the list's own order where none are given
        Collections.sort(out, new Comparator<JsonTree.Obj>() {
            @Override
            public int compare(JsonTree.Obj a, JsonTree.Obj b) {
                return Integer.compare(a.integer("location_id", 0), b.integer("location_id", 0));
            }
        });
        return out;
    }

    /** The hours in Unix ms (none if any isn't a number: an answer asked for in the wrong time format). */
    private static long[] times(double[] t) {
        long[] ms = new long[t.length];
        for (int i = 0; i < t.length; i++) {
            if (Double.isNaN(t[i])) return new long[0];
            ms[i] = Math.round(t[i] * 1000);
        }
        return ms;
    }

    private static double[] field(JsonTree.Obj h, String k, int n) {
        double[] v = h.nums(k);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = i < v.length ? v[i] : Double.NaN;
        return out;
    }

    /** A value at {@code t}, straight-line between the hours either side (NaN if nothing within 90 minutes). */
    static double at(long[] ms, double[] v, long t) {
        if (ms == null || v == null || ms.length == 0) return Double.NaN;
        int i = -1;
        for (int k = 0; k < ms.length && ms[k] <= t; k++) i = k;
        long reach = 90 * 60_000L;
        boolean a = i >= 0 && i < v.length && !Double.isNaN(v[i]) && t - ms[i] <= reach;
        boolean b = i + 1 < ms.length && i + 1 < v.length && !Double.isNaN(v[i + 1]) && ms[i + 1] - t <= reach;
        if (a && b) return v[i] + (v[i + 1] - v[i]) * (t - ms[i]) / (double) (ms[i + 1] - ms[i]);
        if (a) return v[i];
        if (b) return v[i + 1];
        return Double.NaN;
    }

    /** The most rain (mm) in the hours round {@code t}: Open-Meteo's precipitation is the hour before each time. */
    static double rainAround(Series s, long t) {
        if (s == null) return Double.NaN;
        double most = Double.NaN;
        for (int i = 0; i < s.ms.length && i < s.rain.length; i++) {
            if (s.ms[i] > t - 30 * 60_000L && s.ms[i] <= t + 90 * 60_000L && !Double.isNaN(s.rain[i])) {
                most = Double.isNaN(most) ? s.rain[i] : Math.max(most, s.rain[i]);
            }
        }
        return most;
    }

    /** The rain (mm) in the 12 hours before {@code t}, NaN if the forecast doesn't reach back. */
    static double rainBefore(Series s, long t) {
        double sum = Double.NaN;
        for (int i = 0; i < s.ms.length && i < s.rain.length; i++) {
            if (s.ms[i] > t - 12 * 3600_000L && s.ms[i] <= t && !Double.isNaN(s.rain[i])) sum = (Double.isNaN(sum) ? 0 : sum) + s.rain[i];
        }
        return sum;
    }

    // ------------------------------------------------------------------------------------------------
    // the score

    /** One sunset's (or sunrise's) chance of colour, the factors behind it, and the words. */
    public static final class Outlook {
        public long eventMs;
        public boolean sunrise;
        /** 0 to 100, and its word: Poor, Fair, Good or Great. */
        public int score;
        public String word = "";
        /** The main reason, a sentence. */
        public String reason = "";
        /** The Day tab's line: "Tonight's sunset at 4:35 PM: a good chance of colour." and the reason. */
        public String sentence = "";
        /** When it's best, a sentence ("" when it's poor), and that stretch (Unix ms). */
        public String best = "";
        public long bestFromMs, bestToMs;
        /** The factors (0 to 1): the canvas, the slot toward the Sun, low cloud overhead, the air, rain; and the bonus points. */
        public double canvas, slot, lowOverhead, air, rain;
        public int bonus;
        /** Cloud overhead at the time (%), and the canvas over you and 50 km out (0 to 1). */
        public double lowPct, midPct, highPct, cover;
        /** How far toward the Sun the sky is clear (km: 0 not even 50, NaN not known), and the slot's blocking (0 to 1). */
        public double clearKm = Double.NaN, blocking = Double.NaN;
        /** The air: aerosol optical depth (NaN without it), visibility (km), humidity (%), rain round the time and in the 12 hours before (mm). */
        public double aod = Double.NaN, visKm = Double.NaN, rhPct = Double.NaN, rainMm = Double.NaN, rainBeforeMm = Double.NaN;
        /** More than {@link #AHEAD_MS} away: less certain. */
        public boolean ahead;
    }

    /**
     * The chance of colour at a sunset ({@code sunrise} false) or sunrise at {@code eventMs}, from the line toward it
     * ({@link Forecast#line}): here first, then 50, 100, 200 and 300 km out. {@code now} and {@code tz} are for the words
     * ("Tonight's sunset at 4:35 PM"). Null if the forecast doesn't reach the time here.
     */
    public static Outlook score(List<Series> line, double latDeg, double lonDeg, long eventMs, boolean sunrise, long nowMs, TimeZone tz) {
        if (line == null || line.isEmpty()) return null;
        long t = eventMs;
        Series p0 = line.get(0);
        double lo0 = frac(at(p0.ms, p0.low, t)), mi0 = frac(at(p0.ms, p0.mid, t)), hi0 = frac(at(p0.ms, p0.high, t));
        if (Double.isNaN(lo0) || Double.isNaN(mi0) || Double.isNaN(hi0)) return null;
        Outlook o = new Outlook();
        o.eventMs = eventMs;
        o.sunrise = sunrise;
        o.lowPct = lo0 * 100;
        o.midPct = mi0 * 100;
        o.highPct = hi0 * 100;
        String ev = sunrise ? "sunrise" : "sunset";

        // the canvas: how much cloud overhead and just toward the Sun can catch the light, and how high it is
        Series p50 = line.size() > 1 ? line.get(1) : null;
        double lo50 = p50 == null ? Double.NaN : frac(at(p50.ms, p50.low, t)), mi50 = p50 == null ? Double.NaN : frac(at(p50.ms, p50.mid, t)),
                hi50 = p50 == null ? Double.NaN : frac(at(p50.ms, p50.high, t));
        boolean has50 = !Double.isNaN(lo50) && !Double.isNaN(mi50) && !Double.isNaN(hi50);
        double c0 = canvas(lo0, mi0, hi0);
        o.cover = has50 ? 0.6 * c0 + 0.4 * canvas(lo50, mi50, hi50) : c0;
        // each level counts by how long it stays lit after sunset: the higher, the longer the show (low cloud toward the
        // Sun is the slot's business, so only the low cloud overhead counts here)
        double wl = LOW_CANVAS * (has50 ? 0.6 : 1) * lo0, wm = has50 ? 0.6 * mi0 + 0.4 * mi50 : mi0, wh = has50 ? 0.6 * hi0 + 0.4 * hi50 : hi0;
        double ws = wl + wm + wh;
        double q = ws <= 0 ? 1 : (wh + wm * SHOW_MIN[1] / SHOW_MIN[2] + wl * SHOW_MIN[0] / SHOW_MIN[2]) / ws;
        o.canvas = o.cover < 0.05 ? CLEAR_CANVAS : Math.max(CLEAR_CANVAS, amount(o.cover) * q);
        int level = o.cover < 0.05 || (wh >= wm && wh >= wl) ? 2 : wm >= wl ? 1 : 0;

        // the slot: low cloud 50 to 300 km toward the Sun stops the light before it reaches the canvas
        boolean highCanvas = hi0 >= mi0;
        double[] w = highCanvas ? SLOT_HIGH : SLOT_MID;
        double bs = 0, wsum = 0, low50 = Double.NaN, worst = -1, worstKm = 0;
        boolean run = true;
        for (int k = 1; k < DISTANCES_KM.length && k < line.size(); k++) {
            Series p = line.get(k);
            double lo = frac(at(p.ms, p.low, t)), mi = frac(at(p.ms, p.mid, t));
            if (Double.isNaN(lo)) {
                run = false;
                continue;
            }
            // a high canvas's light comes from further: middle cloud far out half blocks it too
            double b = highCanvas && k >= 3 && !Double.isNaN(mi) ? 1 - (1 - lo) * (1 - 0.5 * mi) : lo;
            bs += w[k - 1] * b;
            wsum += w[k - 1];
            if (k == 1) low50 = lo;
            if (run && b < CLEAR_BELOW) o.clearKm = DISTANCES_KM[k];
            else run = false;
            if (b > worst) {
                worst = b;
                worstKm = DISTANCES_KM[k];
            }
        }
        if (wsum > 0) {
            o.blocking = bs / wsum;
            if (Double.isNaN(o.clearKm)) o.clearKm = 0;
            o.slot = ramp(o.blocking, 0.2, 1.0, 0.8, 0.15);
            // a wall of low cloud on the horizon
            if (!Double.isNaN(low50) && low50 >= 0.8) o.slot = Math.min(o.slot, 0.2);
        } else {
            o.slot = 1;
        }

        // low cloud overhead hides it all
        o.lowOverhead = ramp(lo0, 0.3, 1.0, 0.9, 0.2);

        // the air: the haze along the line if the air-quality service answered, else the visibility here; then the damp
        double aodSum = 0;
        int aodN = 0;
        for (Series p : line) {
            double a = at(p.aodMs, p.aod, t);
            if (!Double.isNaN(a)) {
                aodSum += a;
                aodN++;
            }
        }
        o.aod = aodN > 0 ? aodSum / aodN : Double.NaN;
        o.visKm = at(p0.ms, p0.vis, t) / 1000;
        o.rhPct = at(p0.ms, p0.rh, t);
        o.air = !Double.isNaN(o.aod) ? airFromAod(o.aod) : !Double.isNaN(o.visKm) ? airFromVisibility(o.visKm) : 1;
        if (!Double.isNaN(o.rhPct)) o.air *= airFromHumidity(o.rhPct);

        // rain here or just toward the Sun
        o.rainMm = max(rainAround(p0, t), rainAround(p50, t));
        o.rain = Double.isNaN(o.rainMm) || o.rainMm < RAIN_MM ? 1 : ramp(o.rainMm, RAIN_MM, 0.6, 1.0, 0.3);

        // air rained clean
        o.rainBeforeMm = rainBefore(p0, t);
        o.bonus = !Double.isNaN(o.rainBeforeMm) && o.rainBeforeMm >= WASHED_MM && !Double.isNaN(o.blocking) && o.blocking <= 0.3 && o.air >= 0.95
                && o.rain >= 1 ? BONUS : 0;

        double s = 100 * o.canvas * o.slot * o.lowOverhead * o.air * o.rain + o.bonus;
        o.score = (int) Math.max(0, Math.min(100, Math.round(s)));
        o.word = word(o.score);
        o.ahead = eventMs - nowMs > AHEAD_MS;
        o.reason = reason(o, ev, lo0, low50, worst, worstKm, wl, wm, wh);
        o.sentence = label(eventMs, sunrise, nowMs, tz) + " at " + Tonight.clock(eventMs, tz) + ": " + phrase(o.score) + ". " + o.reason
                + (o.ahead ? " That's a day away, so the forecast may change: look again nearer the time." : "");
        best(o, latDeg * Astro.DEG, lonDeg * Astro.DEG, UNTIL_DEG[level], tz);
        return o;
    }

    /** The share of the sky with cloud that can catch the colour: low cloud counts {@link #LOW_CANVAS} (fractions). */
    static double canvas(double low, double mid, double high) {
        return 1 - (1 - mid) * (1 - high) * (1 - LOW_CANVAS * low);
    }

    /** The canvas's amount: best from 30 to 70% of the sky, a clear sky's glow below 5%, duller as it closes over. */
    static double amount(double c) {
        if (c < 0.05) return CLEAR_CANVAS;
        if (c < 0.30) return Math.max(CLEAR_CANVAS, ramp(c, 0.05, 0.15, 0.30, 1.0));
        if (c <= 0.70) return 1.0;
        if (c <= 0.90) return ramp(c, 0.70, 1.0, 0.90, 0.75);
        return ramp(c, 0.90, 0.75, 1.0, 0.6);
    }

    /** The air from the aerosol optical depth: a touch less colour in perfectly clean air, best a little hazy, muted by haze, smoke and dust. */
    static double airFromAod(double t) {
        if (t <= 0.05) return 0.95;
        if (t <= 0.10) return ramp(t, 0.05, 0.95, 0.10, 1.0);
        if (t <= 0.25) return 1.0;
        if (t <= 0.50) return ramp(t, 0.25, 1.0, 0.5, 0.8);
        if (t <= 1.0) return ramp(t, 0.5, 0.8, 1.0, 0.5);
        return ramp(t, 1.0, 0.5, 1.2, 0.4);
    }

    /** The air from the visibility (km): 1 at 30 km or more, 0.95 at 20, 0.85 at 10, 0.65 at 5, 0.4 at 3 or less. */
    /** Damp air mutes the colours too (mist forming on the haze): 0.75 at 95% humidity and over, 0.9 from 85%. */
    static double airFromHumidity(double rhPct) {
        return rhPct >= 95 ? 0.75 : rhPct >= 85 ? 0.9 : 1;
    }

    static double airFromVisibility(double km) {
        if (km >= 30) return 1.0;
        if (km >= 20) return ramp(km, 20, 0.95, 30, 1.0);
        if (km >= 10) return ramp(km, 10, 0.85, 20, 0.95);
        if (km >= 5) return ramp(km, 5, 0.65, 10, 0.85);
        return ramp(km, 3, 0.4, 5, 0.65);
    }

    /** Poor, Fair, Good or Great. */
    public static String word(int score) {
        return score >= GREAT ? "Great" : score >= GOOD ? "Good" : score >= FAIR ? "Fair" : "Poor";
    }

    static String phrase(int score) {
        return score >= GREAT ? "a great chance of colour" : score >= GOOD ? "a good chance of colour" : score >= FAIR ? "a fair chance of colour"
                : "little chance of colour";
    }

    /** "Tonight's sunset", "Tomorrow's sunrise", "This morning's sunrise", "Sunday's sunset". */
    static String label(long eventMs, boolean sunrise, long nowMs, TimeZone tz) {
        long days = Math.round((DayGuide.midnight(eventMs, tz) - DayGuide.midnight(nowMs, tz)) / 86_400_000.0);
        if (days == 0) return sunrise ? "This morning's sunrise" : "Tonight's sunset";
        String ev = sunrise ? "sunrise" : "sunset";
        if (days == 1) return "Tomorrow's " + ev;
        SimpleDateFormat f = new SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(eventMs)) + "'s " + ev;
    }

    /** The main reason: the weakest factor if it's below 0.7, else what makes it good. */
    private static String reason(Outlook o, String ev, double lo0, double low50, double worst, double worstKm, double wl, double wm, double wh) {
        double[] f = {o.rain, o.lowOverhead, o.slot, o.air, o.canvas};
        int k = 0;
        for (int i = 1; i < f.length; i++) if (f[i] < f[k]) k = i;
        if (f[k] < 0.7) {
            switch (k) {
                case 0:
                    return "Rain is forecast around " + ev + ": it washes the colour out.";
                case 1:
                    if (lo0 >= 0.9 && !Double.isNaN(o.visKm) && o.visKm < 1) return "Fog is forecast: you won't see much of the sky.";
                    return pct("Low cloud overhead (%d%%) will hide the colour.", lo0);
                case 2:
                    if (lo0 >= 0.6) return pct("Low cloud overhead (%d%%) and toward the " + ev + " will hide the colour.", lo0);
                    if (!Double.isNaN(low50) && low50 >= 0.8) {
                        return pct("A wall of low cloud toward the " + ev + " (%d%% about 50 km away) will block the sunlight before it can light up the clouds.", low50);
                    }
                    return String.format(Locale.US, "Cloud toward the %s (%d%% about %d km away) may block the sunlight before it reaches the clouds above you.",
                            ev, Math.round(worst * 100), Math.round(worstKm));
                case 3:
                    if (!Double.isNaN(o.aod) && o.aod >= 0.5) return "Smoky or dusty air: the Sun may look deep red, but the clouds will be muted.";
                    double fromHaze = !Double.isNaN(o.aod) ? airFromAod(o.aod) : !Double.isNaN(o.visKm) ? airFromVisibility(o.visKm) : 1;
                    // whichever mutes it more: the haze, or damp air
                    if (!Double.isNaN(o.rhPct) && airFromHumidity(o.rhPct) < fromHaze) {
                        return String.format(Locale.US, "Damp, misty air (humidity %.0f%%) will mute the colours.", o.rhPct);
                    }
                    if (Double.isNaN(o.aod) && !Double.isNaN(o.visKm)) {
                        return String.format(Locale.US, "Hazy air will mute the colours: you can only see about %d km.", Math.max(1, Math.round(o.visKm)));
                    }
                    return "Hazy air will mute the colours.";
                default:
                    if (o.cover < 0.05) {
                        return "A clear sky: a clean glow of orange and yellow, but no clouds to catch the colour. Turn round to see the Earth's "
                                + "shadow and the pink Belt of Venus.";
                    }
                    if (o.cover >= 0.9) return pct("Thick cloud over the whole sky (%d%%): the light may only catch it low down toward the " + ev + ".", o.cover);
                    if (wl >= wm + wh) return "Only low cloud overhead: it catches the colour for just a few minutes.";
                    return pct("Only a little high or middle cloud overhead (%d%%) to catch the colour.", o.cover);
            }
        }
        String what = wh >= 2 * wm ? "High cloud" : wm >= 2 * wh ? "Middle-level cloud" : "High and middle-level cloud";
        String r = pct(what + " overhead (%d%%) to catch the light", canvas(lo0, o.midPct / 100, o.highPct / 100));
        if (!Double.isNaN(o.blocking)) {
            r += o.clearKm >= 50 ? String.format(Locale.US, ", and the sky toward the %s is clear for %d km, so the sunlight can get under it", ev,
                    Math.round(o.clearKm)) : ", and the sky toward the " + ev + " is mostly clear, so the sunlight can get under it";
        }
        r += ".";
        if (o.bonus > 0) r += " The rain earlier has washed the air clean.";
        return r;
    }

    /** When the colour's best: from about 10 minutes after sunset until the Sun is {@code untilDeg} down (mirrored before sunrise). */
    private static void best(Outlook o, double lat, double lon, double untilDeg, TimeZone tz) {
        long t = o.eventMs, h3 = 3 * 3600_000L, ten = 10 * 60_000L;
        if (!o.sunrise) {
            long until = Tonight.crossing(t, h3, -untilDeg, lat, lon, false, true);
            if (until == 0) until = t + 20 * 60_000L;
            boolean lasts = until - t >= 14 * 60_000L;
            o.bestFromMs = lasts ? t + ten : t;
            o.bestToMs = until;
            o.best = lasts ? "Best from about 10 minutes after sunset until about " + Tonight.clock(until, tz) + "."
                    : "Best right after sunset, until about " + Tonight.clock(until, tz) + ".";
        } else {
            long from = Tonight.crossing(t - h3, h3, -untilDeg, lat, lon, true, true);
            if (from == 0) from = t - 20 * 60_000L;
            boolean lasts = t - from >= 14 * 60_000L;
            o.bestFromMs = from;
            o.bestToMs = lasts ? t - ten : t;
            o.best = lasts ? "Best from about " + Tonight.clock(from, tz) + " until 10 minutes before sunrise."
                    : "Best from about " + Tonight.clock(from, tz) + " until sunrise.";
        }
        if (o.score < FAIR) o.best = "";
    }

    private static String pct(String format, double frac) {
        return String.format(Locale.US, format, Math.round(frac * 100));
    }

    private static double frac(double pct) {
        return Double.isNaN(pct) ? Double.NaN : Math.max(0, Math.min(1, pct / 100));
    }

    private static double max(double a, double b) {
        if (Double.isNaN(a)) return b;
        if (Double.isNaN(b)) return a;
        return Math.max(a, b);
    }

    /** Straight from {@code y0} at {@code x0} to {@code y1} at {@code x1}, held beyond the ends. */
    static double ramp(double x, double x0, double y0, double x1, double y1) {
        if (x <= x0) return y0;
        if (x >= x1) return y1;
        return y0 + (y1 - y0) * (x - x0) / (x1 - x0);
    }
}
