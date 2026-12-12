package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * Sky Quests (3.12) and the weather: the ☀ day quest from what today's forecast allows (the hours from an hour after
 * sunrise to sunset; Open-Meteo's, as the Day tab keeps it), and what a day's sky did (cloudy all evening; too cloudy or
 * wet to count against the clear-sky streak). Every rule is a pure function of the forecast and the Sun and Moon.
 */
public final class QuestSky {
    private QuestSky() {}

    /** The forecast's hours: when each starts (UTC ms), cloud (%), total and by height, rain (mm), snow (cm), °C at 300 and 250 hPa. */
    public static final class Weather {
        public long[] ms = new long[0];
        public double[] cloud, low, mid, high, precip, snow, t300, t250;

        public int size() {
            return ms.length;
        }

        /** The contrail level's temperature in an hour (300 hPa, else 250; NaN when the forecast hasn't the levels). */
        double cold(int i) {
            return !Double.isNaN(t300[i]) ? t300[i] : t250[i];
        }
    }

    /** Open-Meteo's answer ({@code Forecasts}' JSON) as the hours; null if it can't be read. */
    public static Weather parse(String json) {
        if (json == null) return null;
        try {
            JsonTree.Obj o = JsonTree.object(json);
            JsonTree.Obj h = o == null ? null : o.obj("hourly");
            if (h == null) return null;
            double[] t = h.nums("time");
            if (t.length == 0) return null;
            Weather w = new Weather();
            w.ms = new long[t.length];
            for (int i = 0; i < t.length; i++) w.ms[i] = Math.round(t[i] * 1000);
            w.cloud = field(h, "cloud_cover", t.length);
            w.low = field(h, "cloud_cover_low", t.length);
            w.mid = field(h, "cloud_cover_mid", t.length);
            w.high = field(h, "cloud_cover_high", t.length);
            w.precip = field(h, "precipitation", t.length);
            w.snow = field(h, "snowfall", t.length);
            w.t300 = field(h, "temperature_300hPa", t.length);
            w.t250 = field(h, "temperature_250hPa", t.length);
            return w;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double[] field(JsonTree.Obj h, String k, int n) {
        double[] v = h.nums(k);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = i < v.length ? v[i] : Double.NaN;
        return out;
    }

    static final long HOUR = 3600_000L, HALF = 30 * 60_000L;

    /** The hours whose middle is in [from, to]. */
    static List<Integer> hours(Weather w, long from, long to) {
        List<Integer> out = new ArrayList<Integer>();
        if (w == null) return out;
        for (int i = 0; i < w.ms.length; i++) {
            long mid = w.ms[i] + HALF;
            if (mid >= from && mid <= to) out.add(i);
        }
        return out;
    }

    /** No rain (or snow) to speak of in the hour. */
    static boolean dry(Weather w, int i) {
        return !(w.precip[i] >= 0.1);
    }

    static double v(double x) {
        return Double.isNaN(x) ? 0 : x;
    }

    // ------------------------------------------------------------------------------------------------
    // the day quest

    /** The cloud cards the day quest can ask for: {id, name, a few words}. */
    static final String[][] GENERA = {
            {"cloud:ci", "cirrus", "thin high cloud"}, {"cloud:cs", "cirrostratus", "a milky high veil"},
            {"cloud:cc", "cirrocumulus", "tiny high ripples (a mackerel sky)"}, {"cloud:ac", "altocumulus", "rows of middle-height puffs"},
            {"cloud:as", "altostratus", "a grey middle sheet (the Sun a blur)"}, {"cloud:cu", "cumulus", "puffy heaps"},
            {"cloud:sc", "stratocumulus", "grey lumps and rolls"}, {"cloud:st", "stratus", "a flat grey layer"}};

    /** Whether hour {@code i} has the cloud ({@link #GENERA}' k-th). */
    static boolean genus(Weather w, int i, int k) {
        double low = v(w.low[i]), mid = v(w.mid[i]), high = v(w.high[i]), all = v(w.cloud[i]);
        switch (k) {
            case 0:
            case 1:
            case 2:
                return high >= 30;
            case 3:
            case 4:
                return mid >= 30;
            case 5:
                return low >= 20 && low < 60 && all < 70;
            default:
                return low >= 60;
        }
    }

    /** What a day can offer, as its quests: the best tier wins (snow, a halo, a cloud, the clear sky's, a plane). */
    static final class Offer {
        final List<SkyHunt.Mission> snow = new ArrayList<SkyHunt.Mission>(), halo = new ArrayList<SkyHunt.Mission>(),
                cloud = new ArrayList<SkyHunt.Mission>(), clear = new ArrayList<SkyHunt.Mission>(), plane = new ArrayList<SkyHunt.Mission>();
    }

    /**
     * The ☀ quest for a day (+50): a snowflake when it snows in daylight; a halo when there's high ice cloud (30% or more,
     * low and middle cloud under 50%, the contrail level below -30°C, the Sun above 5°) for 2 hours; a kind of cloud the
     * forecast has for 2 hours (the rarer high ones only when somebody hasn't them, {@code everyoneHas}); Venus by day
     * (25° from the Sun, cloud under 30%, 2 hours), Measure the Earth (the Sun 15-35° up, cloud under 30%), the Moon by day
     * (15° up for an hour, after 3 PM on a weekday, cloud under 80%) or a sunset (cloud under 40% round it); else any plane
     * (2 dry hours). With no forecast ({@code w} null), a plane. Null on a day covered all day.
     */
    public static SkyHunt.Mission dayQuest(Weather w, String day, double lat, double lon, TimeZone tz, Set<String> everyoneHas, Random r) {
        Offer o = offer(w, day, lat, lon, tz, everyoneHas);
        List<SkyHunt.Mission> tier = !o.snow.isEmpty() ? o.snow : !o.halo.isEmpty() ? o.halo : !o.cloud.isEmpty() ? o.cloud
                : !o.clear.isEmpty() ? o.clear : o.plane;
        if (tier.isEmpty()) return null;
        return tier.get(r.nextInt(tier.size()));
    }

    /** Every ☀ quest a day's forecast offers, best tier or not (their ids): what {@link #dayQuest} picks from. */
    public static List<String> offered(Weather w, String day, double lat, double lon, TimeZone tz, Set<String> everyoneHas) {
        Offer o = offer(w, day, lat, lon, tz, everyoneHas);
        List<String> out = new ArrayList<String>();
        for (List<SkyHunt.Mission> l : new List[]{o.snow, o.halo, o.cloud, o.clear, o.plane}) for (SkyHunt.Mission m : l) out.add(m.id);
        return out;
    }

    static Offer offer(Weather w, String day, double lat, double lon, TimeZone tz, Set<String> everyoneHas) {
        Offer o = new Offer();
        long from = Quests.startOf(day, tz), until = Quests.endOf(day, tz);
        DayGuide.Day dd = DayGuide.day(lat, lon, Quests.at(day, 12, 0, tz), tz);
        if (dd.sunrise <= 0 || dd.sunset <= dd.sunrise) return o;
        if (w == null) {
            o.plane.add(planes(from, until, ""));
            return o;
        }
        List<Integer> light = hours(w, dd.sunrise + HOUR, dd.sunset), all = hours(w, dd.sunrise, dd.sunset);
        if (all.isEmpty()) {
            // the forecast doesn't reach the day: as with none
            o.plane.add(planes(from, until, ""));
            return o;
        }
        // snow, any time in daylight
        for (int i : all) {
            if (v(w.snow[i]) > 0) {
                SkyHunt.Mission m = set("q:snow", "Catch a snowflake: snow's due " + after(w.ms[i], dd.sunrise, tz), snowPool(), 1, "snow", from, until);
                o.snow.add(m);
                break;
            }
        }
        // a halo: high ice cloud, not much under it, cold enough up there, the Sun up a little
        int haloN = 0;
        long haloAt = 0;
        for (int i : light) {
            double t = w.cold(i), sun = Tonight.sunAlt(w.ms[i] + HALF, lat * Astro.DEG, lon * Astro.DEG);
            if (dry(w, i) && v(w.high[i]) >= 30 && v(w.low[i]) + v(w.mid[i]) < 50 && t < -30 && sun > 5) {
                if (haloN++ == 0) haloAt = w.ms[i];
            }
        }
        if (haloN >= 2) o.halo.add(set("q:halo", "Look for a halo or a sundog round the Sun " + after(haloAt, dd.sunrise, tz), "day:halo22,day:sundog", 1,
                "halo", from, until));
        // a kind of cloud
        for (int k = 0; k < GENERA.length; k++) {
            if ((k == 1 || k == 2) && everyoneHas != null && everyoneHas.contains(GENERA[k][0])) continue;
            int n = 0;
            long first = 0;
            for (int i : light) {
                if (!dry(w, i) || !genus(w, i, k)) continue;
                if (n++ == 0) first = w.ms[i];
            }
            if (n < 2) continue;
            SkyHunt.Mission m = new SkyHunt.Mission();
            m.id = GENERA[k][0];
            m.slot = Quests.DAY;
            m.kind = Quests.CARD;
            m.points = Quests.DAY_POINTS;
            m.tool = "clouds";
            String nm = GENERA[k][1];
            m.words = "Catch " + ("aeiou".indexOf(nm.charAt(0)) >= 0 ? "an " : "a ") + nm + ": " + GENERA[k][2] + " " + after(first, dd.sunrise, tz);
            m.from = from;
            m.until = until;
            o.cloud.add(m);
        }
        // the clear sky's: Venus by day, Measure the Earth, the Moon by day, a sunset
        int venusN = 0;
        long venusAt = 0;
        double venusAz = 0;
        long earthFrom = 0, earthTo = 0;
        for (int i : light) {
            if (!dry(w, i) || !(v(w.cloud[i]) < 30)) continue;
            long t = w.ms[i] + HALF;
            DayGuide.Venus vs = DayGuide.at(lat, lon, t);
            if (vs.sunAlt > 0 && vs.alt >= DayGuide.VENUS_ALT && vs.elong >= 25) {
                if (venusN++ == 0) {
                    venusAt = w.ms[i];
                    venusAz = vs.az;
                }
            }
            double sun = vs.sunAlt;
            if (sun >= 15 && sun <= 35) {
                if (earthFrom == 0) earthFrom = w.ms[i];
                earthTo = w.ms[i] + HOUR;
            }
        }
        if (venusN >= 2) {
            SkyHunt.Mission m = card("day:venus", "Spot Venus in the daylight: in the " + DayGuide.way(venusAz) + " " + after(venusAt, dd.sunrise, tz),
                    "venus", from, until);
            o.clear.add(m);
        }
        if (earthFrom > 0) o.clear.add(set("q:earth", "Measure the Earth with a shadow, between " + Quests.clock(earthFrom, tz) + " and "
                + Quests.clock(earthTo, tz), "day:earth,day:earth2", 1, "earth", from, until));
        SkyHunt.Mission moon = moonByDay(w, day, lat, lon, tz, dd);
        if (moon != null) o.clear.add(moon);
        boolean sunsetClear = true;
        List<Integer> round = hours(w, dd.sunset - HOUR, dd.sunset + HOUR);
        for (int i : round) sunsetClear &= dry(w, i) && v(w.cloud[i]) < 40 && !Double.isNaN(w.cloud[i]);
        if (sunsetClear && !round.isEmpty()) {
            o.clear.add(set("q:sunset", "Catch the sunset at " + Quests.clock(dd.sunset, tz) + " in the Sunset Lab",
                    "sunset:flat,sunset:greenrim,sunset:greenflash,sunset:last,sunset:shadow,sunset:belt", 1, "sunset", from, until));
        }
        // a plane: any kind, with two dry hours
        int dryN = 0;
        for (int i : light) if (dry(w, i)) dryN++;
        if (dryN >= 2) o.plane.add(planes(from, until, ""));
        return o;
    }

    /** "after 1 PM" (the hour), or "today" when it's there from the start of the day's light. */
    static String after(long ms, long sunrise, TimeZone tz) {
        if (ms <= sunrise + HOUR + HALF) return "today";
        return "after " + Quests.clock(ms, tz);
    }

    static String snowPool() {
        StringBuilder b = new StringBuilder();
        for (String[] s : SkyHunt.SNOW_CARDS) b.append(b.length() > 0 ? "," : "").append(s[0]);
        return b.toString();
    }

    static SkyHunt.Mission planes(long from, long until, String words) {
        StringBuilder b = new StringBuilder();
        for (String[] p : SkyHunt.PLANE_CARDS) b.append(b.length() > 0 ? "," : "").append(p[0]);
        return set("q:planes", words.isEmpty() ? "Spot a plane overhead, any kind" : words, b.toString(), 1, "planes", from, until);
    }

    static SkyHunt.Mission set(String id, String words, String pool, int need, String tool, long from, long until) {
        SkyHunt.Mission m = new SkyHunt.Mission();
        m.id = id;
        m.slot = Quests.DAY;
        m.kind = Quests.SET;
        m.pool = pool;
        m.need = need;
        m.tool = tool;
        m.points = Quests.DAY_POINTS;
        m.words = words;
        m.from = from;
        m.until = until;
        return m;
    }

    static SkyHunt.Mission card(String id, String words, String tool, long from, long until) {
        SkyHunt.Mission m = set(id, words, "", 1, tool, from, until);
        m.kind = Quests.CARD;
        return m;
    }

    /**
     * The Moon by day: 15° up and findable ({@link DayGuide#MOON_ELONG} from the Sun) for an hour, from 3 PM on a weekday
     * (any time at the weekend), cloud under 80% then. Its hours are the quest's.
     */
    static SkyHunt.Mission moonByDay(Weather w, String day, double lat, double lon, TimeZone tz, DayGuide.Day dd) {
        int wd = Quests.weekday(day);
        boolean weekend = wd == java.util.Calendar.SATURDAY || wd == java.util.Calendar.SUNDAY;
        long start = weekend ? dd.sunrise : Math.max(dd.sunrise, Quests.at(day, 15, 0, tz));
        long first = 0, last = 0;
        int n = 0;
        double az = 0;
        for (long t = start; t <= dd.sunset; t += 10 * 60_000L) {
            DayGuide.MoonDay m = DayGuide.moonAt(lat, lon, t);
            int i = index(w, t);
            boolean ok = m.findable && m.alt >= 15 && (i < 0 || !(v(w.cloud[i]) >= 80) && dry(w, i));
            if (!ok) continue;
            if (n++ == 0) {
                first = t;
                az = m.az;
            }
            last = t;
        }
        if (n < 6) return null;
        SkyHunt.Mission m = card("moon", "Catch the Moon by day: in the " + DayGuide.way(az) + " " + (first <= dd.sunrise + HOUR ? "this morning"
                : "from " + Quests.clock(first, tz)), "find", first - HALF, last + HALF);
        return m;
    }

    /** The hour holding {@code t}, or -1. */
    static int index(Weather w, long t) {
        if (w == null) return -1;
        for (int i = 0; i < w.ms.length; i++) if (t >= w.ms[i] && t < w.ms[i] + HOUR) return i;
        return -1;
    }

    /** The forecast has a high, a middle and a low cloud in the day's light (the ✦ can ask for all three). */
    public static boolean layers(Weather w, String day, double lat, double lon, TimeZone tz) {
        if (w == null) return false;
        DayGuide.Day dd = DayGuide.day(lat, lon, Quests.at(day, 12, 0, tz), tz);
        boolean hi = false, mi = false, lo = false;
        for (int i : hours(w, dd.sunrise + HOUR, dd.sunset)) {
            if (!dry(w, i)) continue;
            hi |= v(w.high[i]) >= 30;
            mi |= v(w.mid[i]) >= 30;
            lo |= v(w.low[i]) >= 20;
        }
        return hi && mi && lo;
    }

    // ------------------------------------------------------------------------------------------------
    // what a day's sky did

    /**
     * What day {@code day}'s sky did by {@code nowMs}: {@link Quests#CLOUDY} when every hour from the end of civil twilight
     * to 9 PM had 75% cloud or more (once that's begun); {@link Quests#FROZEN} (too cloudy or wet to count against the
     * streak) when it was cloudy all evening and 85% on average from 10 AM to 3 PM, or rained or snowed 0.5 mm or more
     * from 10 AM to 9 PM (once 9 PM's come). -1 when the forecast doesn't say.
     */
    public static int verdict(Weather w, String day, double lat, double lon, TimeZone tz, long nowMs) {
        if (w == null) return -1;
        long dusk = Tonight.crossing(Quests.at(day, 12, 0, tz), 12 * HOUR, Tonight.CIVIL_DEG, lat * Astro.DEG, lon * Astro.DEG, false, false);
        long nine = Quests.at(day, 21, 0, tz), ten = Quests.at(day, 10, 0, tz), three = Quests.at(day, 15, 0, tz);
        if (dusk <= 0 || dusk >= nine) dusk = Quests.at(day, 18, 0, tz);
        if (nowMs < dusk) return -1;
        int f = 0;
        boolean cloudy = true;
        int n = 0;
        for (int i = 0; i < w.ms.length; i++) {
            if (w.ms[i] + HOUR <= dusk || w.ms[i] >= nine) continue;
            if (Double.isNaN(w.cloud[i])) return -1;
            n++;
            cloudy &= w.cloud[i] >= 75;
        }
        if (n == 0) return -1;
        if (cloudy) f |= Quests.CLOUDY;
        if (nowMs < nine) return f;
        double sum = 0, rain = 0;
        int m = 0;
        for (int i = 0; i < w.ms.length; i++) {
            if (w.ms[i] >= ten && w.ms[i] < three && !Double.isNaN(w.cloud[i])) {
                sum += w.cloud[i];
                m++;
            }
            if (w.ms[i] >= ten && w.ms[i] < nine) rain += v(w.precip[i]);
        }
        if (cloudy && m > 0 && sum / m >= 85 || rain >= 0.5) f |= Quests.FROZEN;
        return f;
    }

    // ------------------------------------------------------------------------------------------------
    // right now

    /**
     * What to spot in the daylight right now: "Venus, 40° from the Sun, in the south-west" (when it's findable) or the Moon
     * the same way; "" when neither is (or after dark).
     */
    public static String rightNow(double lat, double lon, long nowMs, Weather w) {
        int i = index(w, nowMs);
        if (i >= 0 && v(w.cloud[i]) >= 80) return "";
        DayGuide.Venus vs = DayGuide.at(lat, lon, nowMs);
        if (vs.findable) return String.format(Locale.US, "Venus, %.0f° from the Sun, in the %s", vs.elong, DayGuide.way(vs.az));
        DayGuide.MoonDay m = DayGuide.moonAt(lat, lon, nowMs);
        if (m.findable) return String.format(Locale.US, "the Moon, %.0f° from the Sun, in the %s", m.elong, DayGuide.way(m.az));
        return "";
    }
}
