package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The kinds of snow crystal (3.9, the Snowflake Catcher), where they grow, and which one is in the camera's picture.
 * <p>
 * Ukichiro Nakaya grew snow crystals on a rabbit hair in a cold room in Sapporo and found that the temperature picks
 * their shape (Nakaya 1954): plates from 0 to -4 °C, needles and columns from -4 to -10, plates again from -10 to -22
 * (the six-armed stars and their branches near -15 °C), columns and polycrystals colder still (Kobayashi 1961; Bailey
 * and Hallett 2009, whose rosettes and plate-like polycrystals fill in the cold end). The air's dampness picks how
 * fancy they grow: just over ice saturation they stay simple prisms, thick plates and short columns; in cloud, where
 * the air is saturated with respect to liquid water and so 10 to 20% supersaturated with respect to ice, the corners
 * of a plate outgrow its sides and sprout arms, and the arms branch (Libbrecht 2005; Hueholt, Yuter and Miller 2022:
 * branched growth needs liquid cloud, about -12 to -18 °C). That supersaturation comes from the vapour pressures over
 * water and over ice (Murphy and Koop 2005, as {@link Contrails} computes them): at -15 °C ice-saturated air is only 86%
 * humid as weather forecasts count it, over water. A crystal that falls through cloud full of supercooled droplets
 * collects them as rime, and a fully rimed one is graupel (Praz and others 2017); near 0 °C crystals turn sticky and
 * fall as clumps.
 * <p>
 * So the forecast's profile (temperature and humidity at six pressure levels from 1000 to 500 hPa) says where the
 * crystals are growing tonight and what they're likely to be, and the picture ({@link SnowLook}: size, six-fold
 * symmetry, arms, side branches, solidity, ridges, spool shape, rime) says what this one is: each kind gets points for
 * what fits and loses them for what doesn't, as the 3.8 Cloud Collector weighs clouds ({@link Clouds}), and the best
 * three are offered with why. The person holding the phone says which is right: that's the catch.
 * <p>
 * The kinds follow Magono and Lee's classification (1966) as Libbrecht's field guide (2006) shows it to snowflake
 * watchers: the shapes a child can tell apart on a glove and a camera can measure.
 */
public final class Snowflakes {
    private Snowflakes() {}

    /** One of the kinds. */
    public static final class Kind {
        /** The id (its Sky Hunt card is "snow:" + id), name, how it looks, where it grows (words), a true fact, the card's line. */
        public final String id, name, looks, grows, fact, about;
        /** Where it grows best (°C, warm and cold ends). */
        public final double warmC, coldC;
        /** Its usual size tip to tip (mm). */
        public final double sizeLo, sizeHi;
        /** Sky Hunt points: 20 to 40 for the common kinds, 80 to 150 for the rare ones. */
        public final int points;

        Kind(String id, String name, String about, int points, double sizeLo, double sizeHi, double warmC, double coldC, String looks, String grows, String fact) {
            this.id = id;
            this.name = name;
            this.about = about;
            this.points = points;
            this.sizeLo = sizeLo;
            this.sizeHi = sizeHi;
            this.warmC = warmC;
            this.coldC = coldC;
            this.looks = looks;
            this.grows = grows;
            this.fact = fact;
        }

        /** Its Sky Hunt card. */
        public String card() {
            return "snow:" + id;
        }
    }

    public static final Kind DENDRITE = new Kind("dendrite", "Stellar dendrite", "the classic six-armed star with side branches", 30, 2, 4, -13, -17,
            "A six-armed star, each arm with little side branches like a tree's.",
            "It grows at about −15 °C in very damp cloud.",
            "Its arms grow from the corners of the tiny hexagon it started as, and branch each time the air around it gets damper: each arm is a record of its trip through the cloud.");
    public static final Kind FERN = new Kind("fern", "Fernlike stellar dendrite", "the big leafy star", 40, 3, 5, -14, -16,
            "A big, leafy star: each arm crowded with side branches running side by side, like a fern.",
            "It grows at about −15 °C in the dampest cloud, where crystals grow fastest.",
            "These are the biggest single snow crystals, often 4 or 5 mm across. Bigger flakes are usually clumps of several crystals.");
    public static final Kind STELLAR_PLATE = new Kind("stellarplate", "Stellar plate", "six broad flat arms", 30, 1, 3, -10, -13,
            "Six broad, flat arms, often with ridges down them and little plates on their ends, but no tree branches.",
            "It grows at about −11 °C or −19 °C in damp cloud.",
            "Its arms are flat ice about a hundredth of a millimetre thick: so thin that, like a soap bubble, they can shine with faint colours.");
    public static final Kind SECTORED = new Kind("sectored", "Sectored plate", "a hexagon cut into six slices", 40, 1, 3, -10, -20,
            "A flat hexagon split into six slices by ridges running from the middle to the corners.",
            "It grows at about −12 °C or −18 °C in cloud that's damp but not soaking.",
            "The ridges run to the corners because the corners stick out into the damp air and grow fastest, while the sides between them lag behind.");
    public static final Kind PLATE = new Kind("plate", "Hexagonal plate", "a clear six-sided tile", 30, 0.2, 2, -1, -4,
            "A flat, clear, six-sided tile, maybe with a smaller hexagon drawn inside it.",
            "It grows near −2 °C, or between −10 and −22 °C in drier cloud.",
            "Every snow crystal starts as a tiny six-sided plate or prism, because water molecules lock together in ice in a six-sided pattern.");
    public static final Kind COLUMN = new Kind("column", "Column", "a tiny six-sided pencil", 30, 0.1, 0.8, -6, -10,
            "A tiny six-sided pencil, often with hollow cones in its ends, like an hourglass inside.",
            "It grows at about −5 to −10 °C, and in very cold cloud below −25 °C.",
            "Columns are so small you need the camera to see them: on your glove they look like grains of salt.");
    public static final Kind NEEDLE = new Kind("needle", "Needle", "a thin spike, like a white hair", 30, 0.5, 2.5, -4, -6,
            "A long, thin spike of ice, like a bit of white hair on your glove.",
            "It grows at about −5 °C in damp cloud.",
            "Needles grow in fairly warm cloud, near −5 °C, so they often fall when it's only just below freezing on the ground.");
    public static final Kind CAPPED = new Kind("capped", "Capped column", "a spool: a column with a plate on each end", 80, 0.5, 1.5, -6, -15,
            "A short column with a flat hexagon on each end, like a spool of thread or two wheels on an axle.",
            "It starts as a column near −6 °C, then grows plates on its ends near −15 °C.",
            "It travelled between two kinds of cloud: the column grew in one and the plates in the other, so its shape tells its life story.");
    public static final Kind ROSETTE = new Kind("rosette", "Bullet rosette", "bullets pointing out from one middle", 100, 0.3, 1.2, -20, -40,
            "Three to six pencil-shaped bullets pointing out from one middle, like a little jack.",
            "It grows below about −20 °C, in very cold cloud high up.",
            "Rosettes start as a frozen droplet that turns into several crystals at once, each growing its own column; wispy cirrus clouds are full of them.");
    public static final Kind GRAUPEL = new Kind("graupel", "Graupel", "soft hail: a white frosty pellet", 20, 1, 5, -5, -15,
            "A white, frosty, round or cone-shaped pellet that bounces: soft hail. No star left to see.",
            "It forms when a crystal falls through cloud full of tiny water drops colder than freezing, about −5 to −15 °C.",
            "The drops are supercooled: still liquid below 0 °C until they touch the ice and freeze on, thousands of them, until the crystal underneath is hidden.");
    public static final Kind AGGREGATE = new Kind("aggregate", "Clump of crystals", "several crystals stuck together", 20, 2, 15, 1, -3,
            "Several crystals stuck together into one fluffy flake, with no single middle.",
            "Crystals stick together when it's near 0 °C, as their surfaces turn sticky; branchy stars also tangle at about −15 °C.",
            "The giant flakes of a wet snowfall, as big as a coin, are clumps of dozens of crystals, not single ones.");
    public static final Kind TWELVE = new Kind("twelve", "Twelve-armed star", "two stars in one: twelve arms", 150, 1, 3, -13, -17,
            "Twelve arms: two six-armed stars stuck together at their middles, one turned a twelfth of a turn.",
            "It grows at about −15 °C, like the six-armed stars.",
            "Two tiny six-armed crystals met in the cloud, stuck together turned 30° apart, and grew on as one twelve-armed star.");
    public static final Kind TRIANGLE = new Kind("triangle", "Triangular crystal", "a three-sided plate", 120, 0.2, 1.2, -1, -20,
            "A flat crystal with three long sides and three short ones: a triangle with its corners cut off.",
            "It grows at the plates' temperatures, near −2 °C or between −10 and −20 °C.",
            "Scientists are still puzzling over why a few plates grow three-sided; one idea is that the crystal falls tilted, so the air feeds three of its corners more than the others.");

    /** All the kinds, the commonest stars first. */
    public static final List<Kind> ALL = Collections.unmodifiableList(Arrays.asList(DENDRITE, FERN, STELLAR_PLATE, SECTORED, PLATE, COLUMN, NEEDLE,
            CAPPED, ROSETTE, GRAUPEL, AGGREGATE, TWELVE, TRIANGLE));

    /** The kind for an id ("dendrite"), or null. */
    public static Kind byId(String id) {
        for (Kind k : ALL) if (k.id.equals(id)) return k;
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // the morphology diagram

    /** The temperature bands of the morphology diagram (Nakaya 1954; Libbrecht 2005; Bailey and Hallett 2009). */
    public enum Band {
        PLATE_WARM(0, -4), NEEDLE(-4, -6), COLUMN(-6, -10), PLATE_MID(-10, -12), DENDRITE(-12, -17), PLATE_COLD(-17, -22), COLD(-22, -45);

        /** Its warm and cold ends (°C). */
        public final double warmC, coldC;

        Band(double warmC, double coldC) {
            this.warmC = warmC;
            this.coldC = coldC;
        }

        /** The band for a temperature below 0 °C (null at or above 0). */
        public static Band of(double tC) {
            if (!(tC < 0)) return null;
            for (Band b : values()) if (tC > b.coldC) return b;
            return COLD;
        }
    }

    /** How damp the air is for growing ice: below ice saturation (no growth), just over it, damper, at water saturation (in cloud). */
    public enum Damp { DRY, LOW, MID, HIGH }

    /** Humidity over water (%) from which the air is damp (thin plates, sectored plates, hollow columns), and soaking (water saturation: stars, needles). */
    public static final double MOIST_RH = 95, WET_RH = 98;
    /** Humidity over ice (%) from which ice grows. */
    public static final double ICE_RH = 100;

    /** Humidity over ice (%) from the forecast's over water ({@code rhWater}, %) at {@code tC}: more by the ratio of the two vapour pressures. */
    public static double rhIce(double tC, double rhWater) {
        if (!(tC < 0)) return rhWater;
        double tK = tC + 273.15;
        return rhWater * Contrails.eWater(tK) / Contrails.eIce(tK);
    }

    /** The dampness at {@code tC} and {@code rhWater} (%, over water). */
    public static Damp damp(double tC, double rhWater) {
        if (Double.isNaN(tC) || Double.isNaN(rhWater) || rhIce(tC, rhWater) < ICE_RH) return Damp.DRY;
        return rhWater >= WET_RH ? Damp.HIGH : rhWater >= MOIST_RH ? Damp.MID : Damp.LOW;
    }

    /** What grows at {@code tC} in {@code damp} air, in words for the Day tab ("perfect for the classic six-armed stars"). */
    public static String habit(double tC, Damp damp) {
        Band b = Band.of(tC);
        if (b == null || damp == Damp.DRY) return "";
        boolean wet = damp == Damp.HIGH, moist = damp == Damp.MID;
        switch (b) {
            case PLATE_WARM:
                return wet ? "good for thin six-sided plates" : "good for little six-sided plates";
            case NEEDLE:
                return wet || moist ? "good for needles, like little white hairs" : "good for tiny columns";
            case COLUMN:
                return wet || moist ? "good for hollow columns, tiny six-sided pencils" : "good for tiny solid columns";
            case DENDRITE:
                return wet ? "perfect for the classic six-armed stars" : moist ? "good for star-shaped plates" : "good for little six-sided plates";
            case PLATE_MID:
            case PLATE_COLD:
                return wet ? "good for stellar plates, stars with broad flat arms" : moist ? "good for sectored plates" : "good for little six-sided plates";
            default:
                return wet || moist ? "cold enough for bullet rosettes" : "good for tiny plates and columns";
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the forecast

    /** The forecast's pressure levels (hPa), from the ground up. */
    public static final int[] LEVELS = {1000, 925, 850, 700, 600, 500};
    /** WMO weather codes for snow: snow falling (71, 73, 75), snow grains (77), snow showers (85, 86). */
    static final int[] SNOW_CODES = {71, 73, 75, 77, 85, 86};
    /** Snowfall in an hour (cm) that counts as snow. */
    public static final double SNOW_CM = 0.1;
    /** How far ahead the forecast is searched for snow (hours). */
    public static final int AHEAD_H = 48;

    /** Open-Meteo's hourly variables the Snowflake Catcher reads (its {@code hourly=} list). */
    public static final String OPEN_METEO_HOURLY;

    static {
        StringBuilder sb = new StringBuilder("temperature_2m,snowfall,weather_code,freezing_level_height");
        for (int hp : LEVELS) sb.append(",temperature_").append(hp).append("hPa,relative_humidity_").append(hp).append("hPa,geopotential_height_").append(hp).append("hPa");
        OPEN_METEO_HOURLY = sb.toString();
    }

    /** The forecast for the snow: the air's profile at one hour, and when snow falls. */
    public static final class Weather {
        /** Each level's temperature (°C), relative humidity (%, over water as forecasts give it) and height above sea level (m; NaN: the standard atmosphere's), in {@link #LEVELS}' order. */
        public final double[] tempC = nans(), rh = nans(), heightM = nans();
        /** The temperature 2 m above the ground (°C), the ground's height above sea level (m), the freezing level (m above sea level). */
        public double surfaceC = Double.NaN, groundM = Double.NaN, freezingM = Double.NaN;
        /** The hour the profile is for, and the time it was read for (ms). */
        public long atMs, nowMs;
        /** Snow falling now; snow showers (the convective kind, with graupel). */
        public boolean snowNow, showers;
        /** The next spell of snow (now's, or the next in {@link #AHEAD_H} hours): its first hour's start and last hour's end (ms, 0 if none), and how much (cm). */
        public long snowFromMs, snowToMs;
        public double snowCm;

        /** Sets a level (for a forecast from elsewhere, and tests); {@code hM} NaN if unknown. */
        public Weather level(int hPa, double tC, double rhPct, double hM) {
            for (int i = 0; i < LEVELS.length; i++) {
                if (LEVELS[i] != hPa) continue;
                tempC[i] = tC;
                rh[i] = rhPct;
                heightM[i] = hM;
            }
            return this;
        }

        /** Snow in the forecast. */
        public boolean snow() {
            return snowNow || snowFromMs != 0;
        }

        private static double[] nans() {
            double[] a = new double[LEVELS.length];
            Arrays.fill(a, Double.NaN);
            return a;
        }
    }

    /**
     * The forecast from Open-Meteo's hourly answer (asked for {@link #OPEN_METEO_HOURLY}, with {@code timeformat=unixtime}):
     * snow now or when it next comes within {@link #AHEAD_H} hours, and the air's profile at that hour (now's if no
     * snow is coming). Missing variables are left unknown. Null if the answer has no hours near {@code nowMs}.
     * Open-Meteo's snowfall is the hour before each time's sum; its weather code is for the time itself.
     */
    public static Weather fromOpenMeteo(String json, long nowMs) {
        if (json == null) return null;
        JsonTree.Obj root, h;
        try {
            root = JsonTree.object(json);
            h = root.obj("hourly");
        } catch (RuntimeException e) {
            return null;
        }
        if (h == null) return null;
        double[] t = nums(h, "time");
        if (t == null || t.length == 0) return null;
        int cur = -1;
        long bd = Long.MAX_VALUE;
        for (int i = 0; i < t.length; i++) {
            long d = Math.abs(Math.round(t[i] * 1000) + 30 * 60_000L - nowMs);
            if (d < bd) {
                bd = d;
                cur = i;
            }
        }
        if (cur < 0 || bd > 3 * 3600_000L) return null;
        double[] fall = nums(h, "snowfall"), code = nums(h, "weather_code");
        if (code == null) code = nums(h, "weathercode");
        Weather w = new Weather();
        w.nowMs = nowMs;
        w.groundM = root.num("elevation", Double.NaN);
        // the hours with snow: each hour from its time (the snowfall of the hour after, the code at it)
        int n = t.length, first = -1, last = -1;
        double cm = 0;
        for (int i = cur; i < n && i <= cur + AHEAD_H; i++) {
            double f = at(fall, i + 1);
            int c = (int) Math.round(at(code, i));
            boolean snowy = f >= SNOW_CM || isSnowCode(c);
            if (snowy) {
                if (first < 0) first = i;
                last = i;
                if (f > 0) cm += f;
            } else if (first >= 0) {
                break;
            }
        }
        int at = first >= 0 ? first : cur;
        if (first >= 0) {
            w.snowNow = first == cur;
            w.snowFromMs = Math.round(t[first] * 1000);
            w.snowToMs = Math.round(t[last] * 1000) + 3600_000L;
            w.snowCm = cm;
            for (int i = first; i <= last; i++) {
                int c = (int) Math.round(at(code, i));
                w.showers |= c == 85 || c == 86;
            }
        }
        w.atMs = Math.round(t[at] * 1000);
        w.surfaceC = at(nums(h, "temperature_2m"), at);
        w.freezingM = at(nums(h, "freezing_level_height"), at);
        for (int i = 0; i < LEVELS.length; i++) {
            int hp = LEVELS[i];
            w.tempC[i] = at(nums(h, "temperature_" + hp + "hPa"), at);
            w.rh[i] = at(nums(h, "relative_humidity_" + hp + "hPa"), at);
            w.heightM[i] = at(nums(h, "geopotential_height_" + hp + "hPa"), at);
        }
        return w;
    }

    private static double[] nums(JsonTree.Obj h, String k) {
        try {
            return h.has(k) ? h.nums(k) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double at(double[] v, int i) {
        return v != null && i >= 0 && i < v.length ? v[i] : Double.NaN;
    }

    static boolean isSnowCode(int c) {
        for (int s : SNOW_CODES) if (s == c) return true;
        return false;
    }

    /** The standard atmosphere's height of a pressure level (m). */
    static double standardM(double hPa) {
        return 44330.8 * (1 - Math.pow(hPa / 1013.25, 0.190263));
    }

    /** Where the crystals grow in the forecast's profile. */
    public static final class Growth {
        /** A cloud where snow crystals can grow: air below 0 °C saturated over ice. */
        public boolean cloud;
        /** Its bottom and top (m above the ground) and their temperatures (°C). */
        public double baseM = Double.NaN, topM = Double.NaN, baseC = Double.NaN, topC = Double.NaN;
        /** Where they grow most: the temperature (°C), the height above the ground (m), the humidity there (%, over water), its band and dampness. */
        public double growC = Double.NaN, growM = Double.NaN, growRh = Double.NaN;
        public Band band;
        public Damp damp = Damp.DRY;
        /** The stars' growth zone (-12 to -17 °C) in the cloud, and soaking there. */
        public boolean starZone, starZoneWet;
        /** Supercooled droplets: the cloud saturated over water between -3 and -15 °C (rime and graupel). */
        public boolean supercooled;
        /** Near freezing at the ground (-3 to +2 °C): sticky crystals clump. */
        public boolean nearZero;
        /** How well each kind suits the cloud, 0 to 1, by id. */
        public final Map<String, Double> suit = new LinkedHashMap<String, Double>();
    }

    /** The profile sampled every this many metres. */
    static final double STEP_M = 50;

    /**
     * Where the crystals grow: the profile sampled every {@link #STEP_M} m between its levels, the cloud being where
     * the air is below 0 °C and saturated over ice; the crystals grow most where the excess of water vapour over ice
     * saturation is greatest (it peaks near -12 °C, which is why growth and stars peak near -15 °C), and in the stars'
     * zone, if it's soaking, at the sample nearest -15 °C. Each kind's suit is the share of the growth in the bands
     * and dampness where it grows (Libbrecht's diagram); a capped column needs both a column zone and a plate zone,
     * graupel supercooled cloud, a clump sticky air near the ground.
     */
    public static Growth growth(Weather w) {
        Growth g = new Growth();
        if (w == null) return g;
        g.nearZero = w.surfaceC >= -3 && w.surfaceC <= 2;
        int n = 0;
        double[] hs = new double[LEVELS.length], ts = new double[LEVELS.length], rs = new double[LEVELS.length];
        double ground = Double.isNaN(w.groundM) ? Double.NaN : w.groundM;
        for (int i = 0; i < LEVELS.length; i++) {
            if (Double.isNaN(w.tempC[i]) || Double.isNaN(w.rh[i])) continue;
            double hM = Double.isNaN(w.heightM[i]) ? standardM(LEVELS[i]) : w.heightM[i];
            if (!Double.isNaN(ground) && hM < ground - 30) continue;
            hs[n] = hM;
            ts[n] = w.tempC[i];
            rs[n] = w.rh[i];
            n++;
        }
        if (n == 0) return g;
        double base = Double.isNaN(ground) ? 0 : ground;
        double total = 0, bestW = -1, bestStar = Double.MAX_VALUE, colW = 0, plateW = 0, coolW = 0;
        double[] sums = new double[ALL.size()];
        double lo = hs[0], hi = hs[n - 1];
        for (double hm = lo; hm <= hi + 1e-6; hm += STEP_M) {
            int j = 0;
            while (j < n - 2 && hm > hs[j + 1]) j++;
            double f = n == 1 ? 0 : Math.max(0, Math.min(1, (hm - hs[j]) / Math.max(1, hs[j + 1] - hs[j])));
            double tc = n == 1 ? ts[0] : ts[j] + f * (ts[j + 1] - ts[j]), rh = n == 1 ? rs[0] : rs[j] + f * (rs[j + 1] - rs[j]);
            Damp d = damp(tc, rh);
            if (d == Damp.DRY) continue;
            double tK = tc + 273.15, excess = Math.max(0, (rh / 100 * Contrails.eWater(tK) - Contrails.eIce(tK)) / (461.5 * tK) * 1000);
            double wt = Math.max(1e-4, excess);
            double above = hm - base;
            if (!g.cloud) {
                g.cloud = true;
                g.baseM = above;
                g.baseC = tc;
            }
            g.topM = above;
            g.topC = tc;
            Band b = Band.of(tc);
            boolean star = b == Band.DENDRITE;
            if (star) {
                g.starZone = true;
                if (d == Damp.HIGH) g.starZoneWet = true;
            }
            if (tc <= -3 && tc >= -15 && d == Damp.HIGH) {
                g.supercooled = true;
                coolW += wt;
            }
            total += wt;
            if (b == Band.NEEDLE || b == Band.COLUMN) colW += wt;
            if (b == Band.PLATE_MID || b == Band.DENDRITE || b == Band.PLATE_COLD) plateW += wt;
            for (int k = 0; k < ALL.size(); k++) sums[k] += wt * favour(ALL.get(k), b, d, tc);
            // the growth's heart: the soaking stars' zone nearest -15 °C, else the most excess vapour
            double starDist = star && d == Damp.HIGH ? Math.abs(tc + 15) : Double.MAX_VALUE;
            if (starDist < bestStar || (bestStar == Double.MAX_VALUE && wt > bestW)) {
                if (starDist < bestStar) bestStar = starDist;
                bestW = wt;
                g.growC = tc;
                g.growM = above;
                g.growRh = rh;
                g.band = b;
                g.damp = d;
            }
        }
        for (int k = 0; k < ALL.size(); k++) g.suit.put(ALL.get(k).id, total > 0 ? Math.min(1, sums[k] / total) : 0.0);
        if (total > 0) {
            double c = colW / total, p = plateW / total;
            g.suit.put(CAPPED.id, Math.min(1, 2.2 * Math.sqrt(c * p)));
            g.suit.put(GRAUPEL.id, Math.min(1, 1.5 * coolW / total + (w.showers ? 0.3 : 0)));
        }
        g.suit.put(AGGREGATE.id, g.nearZero ? 1.0 : g.starZoneWet ? 0.5 : 0.15);
        return g;
    }

    /** How much kind {@code k} grows in band {@code b} with dampness {@code d} at {@code tc} (Libbrecht's diagram, as snowflakes.md tabulates it). */
    static double favour(Kind k, Band b, Damp d, double tc) {
        boolean wet = d == Damp.HIGH, moist = d == Damp.MID, low = d == Damp.LOW;
        switch (k.id) {
            case "dendrite":
                return b == Band.DENDRITE ? (wet ? 1 : moist ? 0.35 : 0) : (b == Band.PLATE_MID || b == Band.PLATE_COLD) && wet ? 0.3 : 0;
            case "fern":
                return b == Band.DENDRITE ? (wet ? Math.max(0.4, 1 - Math.abs(tc + 15) / 3) : moist ? 0.15 : 0) : 0;
            case "twelve":
                return b == Band.DENDRITE ? (wet ? 0.8 : moist ? 0.3 : 0) : 0;
            case "stellarplate":
                if (b == Band.PLATE_MID || b == Band.PLATE_COLD) return wet ? 1 : moist ? 0.4 : 0;
                if (b == Band.DENDRITE) return wet ? 0.5 : moist ? 0.8 : 0;
                return b == Band.PLATE_WARM && wet ? 0.3 : 0;
            case "sectored":
                if (b == Band.PLATE_MID || b == Band.PLATE_COLD) return moist ? 1 : wet ? 0.6 : 0.2;
                if (b == Band.DENDRITE) return moist ? 0.8 : low ? 0.3 : 0.2;
                return b == Band.PLATE_WARM ? (wet ? 0.7 : moist ? 0.4 : 0) : 0;
            case "plate":
            case "triangle": {
                double v;
                if (b == Band.PLATE_WARM) v = wet ? 0.6 : 1;
                else if (b == Band.PLATE_MID || b == Band.PLATE_COLD) v = low ? 1 : moist ? 0.4 : 0.1;
                else if (b == Band.DENDRITE) v = low ? 0.8 : 0.1;
                else if (b == Band.COLD) v = low ? 0.6 : 0.2;
                else v = 0;
                return "triangle".equals(k.id) ? 0.8 * v : v;
            }
            case "needle":
                if (b == Band.NEEDLE) return wet ? 1 : moist ? 0.8 : 0.2;
                return b == Band.COLUMN && wet ? 0.5 : 0;
            case "column":
                if (b == Band.NEEDLE) return low ? 1 : moist ? 0.5 : 0.2;
                if (b == Band.COLUMN) return 1;
                return b == Band.COLD ? (wet ? 0.4 : 0.6) : 0;
            case "rosette":
                if (b == Band.COLD) return wet ? 1 : moist ? 0.8 : 0.4;
                return b == Band.PLATE_COLD && wet ? 0.2 : 0;
            default:
                return 0;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "−15 °C", with a proper minus sign. */
    static String temp(double c) {
        long v = Math.round(c);
        return (v < 0 ? "−" + (-v) : String.valueOf(v)) + " °C";
    }

    /** "800 m up", "2 km up", "1.5 km up". */
    static String up(double m) {
        if (m < 950) return String.format(Locale.US, "%d m up", Math.max(100, Math.round(m / 100) * 100));
        double km = Math.round(m / 500) * 0.5;
        return (km == Math.floor(km) ? String.format(Locale.US, "%.0f", km) : String.format(Locale.US, "%.1f", km)) + " km up";
    }

    /** "11 PM", or "11:30 PM". */
    static String clock(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms);
        SimpleDateFormat f = new SimpleDateFormat(c.get(Calendar.MINUTE) == 0 ? "h a" : "h:mm a", Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(ms));
    }

    /** "this morning", "this afternoon", "this evening", "tonight", "tomorrow morning"..., "on Monday afternoon". */
    static String when(long ms, long nowMs, TimeZone tz) {
        Calendar now = Calendar.getInstance(tz, Locale.US), at = Calendar.getInstance(tz, Locale.US);
        now.setTimeInMillis(nowMs);
        at.setTimeInMillis(ms);
        int hour = at.get(Calendar.HOUR_OF_DAY);
        Calendar next = (Calendar) now.clone();
        next.add(Calendar.DAY_OF_YEAR, 1);
        boolean today = same(now, at), tomorrow = same(next, at);
        if (today) return hour < 12 ? "this morning" : hour < 17 ? "this afternoon" : hour < 21 ? "this evening" : "tonight";
        if (tomorrow) return hour < 5 ? "tonight" : hour < 12 ? "tomorrow morning" : hour < 17 ? "tomorrow afternoon" : hour < 21 ? "tomorrow evening" : "tomorrow night";
        SimpleDateFormat day = new SimpleDateFormat("EEEE", Locale.US);
        day.setTimeZone(tz);
        return "on " + day.format(new Date(ms)) + (hour < 12 ? " morning" : hour < 17 ? " afternoon" : hour < 21 ? " evening" : " night");
    }

    private static boolean same(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    /** The Day tab's line in the phone's time zone: {@link #weatherWords(Weather, TimeZone)}. */
    public static String weatherWords(Weather w) {
        return weatherWords(w, TimeZone.getDefault());
    }

    /**
     * The Day tab's line: "Snow tonight from 11 PM. In the cloud where it grows it's about −15 °C, 2 km up: perfect for
     * the classic six-armed stars." or "No snow in the forecast." ("" for no forecast).
     */
    public static String weatherWords(Weather w, TimeZone tz) {
        if (w == null) return "";
        if (!w.snow()) return "No snow in the forecast.";
        StringBuilder sb = new StringBuilder();
        if (w.snowNow) sb.append("Snow now").append(w.snowToMs > 0 ? ", until " + clock(w.snowToMs, tz) : "").append('.');
        else sb.append("Snow ").append(when(w.snowFromMs, w.nowMs, tz)).append(" from ").append(clock(w.snowFromMs, tz)).append('.');
        Growth g = growth(w);
        if (g.cloud && !Double.isNaN(g.growC)) {
            String habit = habit(g.growC, g.damp);
            sb.append(" In the cloud where it grows it's about ").append(temp(g.growC)).append(", ").append(up(g.growM)).append(habit.isEmpty() ? "." : ": " + habit + ".");
        }
        if (g.nearZero) sb.append(" Near the ground it's close to freezing, so the crystals may stick together into big clumps.");
        else if (g.supercooled && w.showers) sb.append(" The showers carry supercooled droplets, so look for rime and graupel.");
        return sb.toString();
    }

    static final String[] NUMBERS = {"no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve"};

    /**
     * What the picture shows, in a line: "2.4 mm across, six arms, branched, 91% six-fold" ("about 2.4 mm" if the
     * scale is a guess, {@code scaleKnown} false); why not, if nothing was found.
     */
    public static String lookWords(SnowLook.Look l, boolean scaleKnown) {
        if (l == null) return "";
        if (!l.found) return l.why;
        List<String> parts = new ArrayList<String>();
        if (!Double.isNaN(l.sizeMm)) parts.add(String.format(Locale.US, "%s%.1f mm across", scaleKnown ? "" : "about ", l.sizeMm));
        else parts.add(String.format(Locale.US, "%.0f pixels across", l.longestPx));
        if (l.arms > 0) parts.add((l.arms < NUMBERS.length ? NUMBERS[l.arms] : String.valueOf(l.arms)) + " arms");
        else if (l.spool >= SnowLook.SPOOL) parts.add("a spool shape");
        else if (l.aspect >= 5) parts.add("long and thin");
        else if (l.aspect >= 1.6) parts.add(String.format(Locale.US, "%.1f times as long as wide", l.aspect));
        else if (l.solidity >= 0.85) parts.add("solid");
        if (l.branching >= 1.5 && l.arms > 0) parts.add("branched");
        if (l.rime >= RIMED) parts.add("rimed");
        parts.add(String.format(Locale.US, "%.0f%% six-fold", 100 * l.sixfold));
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() > 0 ? ", " : "").append(p);
        return sb.toString();
    }

    /** Rime index from which a crystal is called rimed (Praz and others 2017's index: 0 none, 1 graupel). */
    public static final double RIMED = 0.4;

    /** Rimed: frozen cloud droplets on it (a badge on whichever kind it is). */
    public static boolean rimed(SnowLook.Look l) {
        return l != null && l.found && l.rime >= RIMED;
    }

    // ------------------------------------------------------------------------------------------------
    // the guess

    /** A kind offered, its points and why. */
    public static final class Guess {
        public final Kind kind;
        public double points;
        public final List<String> why = new ArrayList<String>();

        Guess(Kind k) {
            kind = k;
        }

        void add(double p, String reason) {
            points += p;
            if (reason != null && p > 0.6) why.add(reason);
        }
    }

    /** Forecast points: this many for a cloud that suits a kind perfectly (less a quarter of it for one that doesn't). */
    static final double FORECAST = 2.5;

    /** Between 0 and 1. */
    static double clamp01(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /** Points for the size against a kind's usual range: +0.8 inside, falling to -1.5 three times outside; 0 without a scale. */
    static double sizePoints(Kind k, double mm) {
        if (Double.isNaN(mm) || mm <= 0) return 0;
        double c = Math.max(k.sizeLo, Math.min(k.sizeHi, mm)), off = Math.abs(Math.log(mm / c)) / Math.log(3);
        return 0.8 - 2.3 * Math.min(1, off);
    }

    /**
     * The kinds in order, best first, each with why (an empty list if no crystal was found). {@code w} may be null
     * (the picture alone).
     */
    public static List<Guess> guess(SnowLook.Look l, Weather w) {
        List<Guess> out = new ArrayList<Guess>();
        if (l == null || !l.found) return out;
        Growth g = w == null ? null : growth(w);
        boolean fc = g != null && g.cloud;
        double mm = l.sizeMm, six = l.sixfold, sol = l.solidity, asp = l.aspect, br = l.branching, t30 = l.turn30, t120 = l.turn120, t180 = l.turn180;
        int tips = l.tips;
        double sixness = clamp01((six - 0.3) / 0.4);
        boolean sixArms = tips >= 5 && tips <= 7, twelveArms = tips >= 10 && tips <= 14;
        String sixWhy = String.format(Locale.US, "Six-fold: it matches itself turned a sixth of a turn (%.0f%%).", 100 * six);
        String size = Double.isNaN(mm) ? "" : String.format(Locale.US, "%.1f mm", mm);
        for (Kind k : ALL) {
            Guess q = new Guess(k);
            if (fc) {
                double s = g.suit.containsKey(k.id) ? g.suit.get(k.id) : 0;
                q.add(FORECAST * (s - 0.25), forecastWhy(k, g));
            }
            q.add(sizePoints(k, mm), size.isEmpty() ? null : size + " across: " + k.name.toLowerCase(Locale.US) + "s are usually " + range(k) + ".");
            switch (k.id) {
                case "dendrite":
                    q.add(2.5 * sixness, sixWhy);
                    q.add(sixArms ? 1.0 : twelveArms ? -1 : -1.0, sixArms ? "Six arms." : null);
                    q.add(br >= 1.5 ? 1.5 * clamp01((br - 0.5) / 2.5) + 0.3 : br < 0.6 ? -1.2 : 0,
                            String.format(Locale.US, "Side branches on its arms, about %.0f on each.", br));
                    q.add(sol < 0.55 ? 0.8 : sol > 0.7 ? -1.5 : 0, null);
                    q.add(t30 > 0.2 ? -2 : 0, null);
                    break;
                case "fern":
                    q.add(2.5 * sixness, sixWhy);
                    q.add(sixArms ? 1.0 : -1.0, sixArms ? "Six arms." : null);
                    q.add(br >= 0.5 ? 0.6 : -1.0, null);
                    q.add(sol >= 0.52 && sol <= 0.7 ? 1.2 : sol < 0.48 ? -0.8 : 0, sol >= 0.52 && sol <= 0.7 ? "Its arms are crowded with branches, leafy like ferns." : null);
                    q.add(Double.isNaN(mm) ? 0 : mm >= 3 ? 0.8 : mm < 2 ? -1.2 : 0, null);
                    q.add(t30 > 0.2 ? -2 : 0, null);
                    break;
                case "stellarplate":
                    q.add(2.5 * sixness, sixWhy);
                    q.add(sixArms ? 1.0 : -1.0, sixArms ? "Six arms." : null);
                    q.add(l.tipDepth >= 0.6 ? 0.8 : -0.5, null);
                    q.add(br < 1.0 ? 1.2 : br >= 2 ? -1.5 : 0, br < 1.0 ? "Broad, flat arms with no side branches." : null);
                    q.add(sol >= 0.4 && sol <= 0.75 ? 0.6 : -0.8, null);
                    q.add(t30 > 0.2 ? -2 : 0, null);
                    break;
                case "sectored":
                    q.add(2.5 * sixness, sixWhy);
                    q.add(sol >= 0.8 ? 1.0 : sol < 0.7 ? -1.5 : 0, null);
                    q.add(l.ridges >= 0.15 ? 2.0 * clamp01((l.ridges - 0.1) / 0.25) + 0.3 : l.ridges < 0.08 ? -1.0 : 0, "Ridges from its middle to its corners.");
                    break;
                case "plate":
                    q.add(2.5 * sixness, sixWhy);
                    q.add(sol >= 0.9 ? 1.0 : sol < 0.8 ? -1.5 : 0, sol >= 0.9 ? "A solid six-sided outline." : null);
                    q.add(l.ridges < 0.1 ? 0.6 : l.ridges >= 0.2 ? -1.2 : 0, null);
                    q.add(Double.isNaN(l.opacity) ? 0 : l.opacity < 0.45 ? 0.8 : l.opacity > 0.7 ? -1.5 : 0, "Clear inside, with bright edges.");
                    break;
                case "triangle": {
                    double tri = clamp01((t120 - six - 0.2) / 0.4);
                    q.add(3.5 * tri, String.format(Locale.US, "Three-fold: it matches itself turned a third of a turn (%.0f%%) better than a sixth.", 100 * Math.max(0, t120)));
                    q.add(sol >= 0.85 ? 0.8 : -1.5, null);
                    q.add(t180 < 0 ? 0.5 : -0.5, null);
                    break;
                }
                case "column":
                    q.add(asp >= 1.6 && asp <= 6 ? 2.0 : asp > 7 ? -0.5 : asp < 1.4 ? -2 : 0.5,
                            String.format(Locale.US, "%.1f times as long as it's wide.", asp));
                    q.add(sol >= 0.85 ? 1.0 : -0.8, null);
                    q.add(t180 >= 0.8 ? 0.5 : 0, null);
                    q.add(l.spool >= 1.8 ? -2 : l.spool < 1.4 ? 0.5 : 0, null);
                    break;
                case "needle":
                    q.add(asp >= 6 ? 3.0 * clamp01((asp - 4) / 4) : asp < 4 ? -2 : 0, String.format(Locale.US, "Long and thin: %.0f times as long as it's wide.", asp));
                    q.add(!Double.isNaN(l.acrossMm) && l.acrossMm <= 0.15 ? 0.8 : 0, null);
                    break;
                case "capped":
                    q.add(l.spool >= 1.3 ? 3.5 * clamp01((l.spool - 1.3) / 1.0) : -2, "Wider at both ends than in the middle, like a spool.");
                    q.add(t180 >= 0.8 ? 0.5 : 0, null);
                    q.add(six < 0.3 ? 0.3 : -0.5, null);
                    break;
                case "rosette": {
                    boolean few = tips >= 3 && tips <= 8 && six < 0.3;
                    q.add(few ? 1.5 : -1.0, few ? String.format(Locale.US, "%d straight arms pointing every way from one middle.", tips) : null);
                    q.add(t180 < 0.3 ? 1.0 : -0.5, null);
                    q.add(l.tipDepth >= 0.6 ? 0.8 : 0, null);
                    q.add(br < 1 ? 0.6 : br >= 2 ? -1.0 : 0, null);
                    q.add(sol >= 0.3 && sol <= 0.7 ? 0.5 : -0.8, null);
                    q.add(Double.isNaN(mm) ? 0 : mm > 2.5 ? -2 : 0, null);
                    break;
                }
                case "graupel":
                    q.add(sol >= 0.85 && asp <= 1.35 ? 1.5 : -1.0, sol >= 0.85 && asp <= 1.35 ? "Round and solid." : null);
                    q.add(l.rime >= 0.5 ? 2.5 * l.rime : Double.isNaN(l.opacity) || l.opacity < 0.5 ? -2 : 0, "White and opaque all through, frosted with frozen droplets.");
                    q.add(six < 0.4 ? 0.5 : six > 0.7 ? -1.5 : 0, null);
                    q.add(tips == 0 ? 0.3 : 0, null);
                    break;
                case "aggregate":
                    q.add(l.clump >= 0.4 ? 2.5 * l.clump : -0.5, "Several crystals tangled together, with no one middle.");
                    q.add(Double.isNaN(mm) ? 0 : mm >= 4 ? 1.5 * clamp01((mm - 3) / 3) : mm < 2.5 ? -1.5 : 0, null);
                    q.add(six < 0.3 && t180 < 0.7 ? 1.0 : -0.5, null);
                    q.add(br >= 1.5 ? 0.6 : 0, null);
                    q.add(sol < 0.7 ? 0.4 : sol > 0.85 ? -1.5 : 0, null);
                    break;
                case "twelve":
                    q.add(t30 >= 0.25 ? 3 * clamp01((t30 - 0.1) / 0.35) : t30 < 0 ? -1.5 : 0,
                            String.format(Locale.US, "It matches itself turned a twelfth of a turn (%.0f%%): twelve-fold.", 100 * Math.max(0, t30)));
                    q.add(twelveArms ? 1.5 : sixArms ? -1 : 0, twelveArms ? "Twelve arms." : null);
                    q.add(1.5 * sixness, null);
                    break;
                default:
                    break;
            }
            out.add(q);
        }
        Collections.sort(out, new Comparator<Guess>() {
            @Override
            public int compare(Guess a, Guess b) {
                return Double.compare(b.points, a.points);
            }
        });
        return out;
    }

    /** "2 to 4 mm", "0.2 to 2 mm". */
    static String range(Kind k) {
        return trim(k.sizeLo) + " to " + trim(k.sizeHi) + " mm";
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.1f", v);
    }

    /** Why the forecast's cloud suits a kind, in words. */
    static String forecastWhy(Kind k, Growth g) {
        if (Double.isNaN(g.growC)) return null;
        String where = "about " + temp(g.growC) + ", " + up(g.growM);
        switch (k.id) {
            case "aggregate":
                return g.nearZero ? "Near the ground it's close to freezing: sticky crystals clump together." : "The cloud is full of branchy stars, which tangle.";
            case "graupel":
                return "The cloud has supercooled droplets in it, which freeze onto falling crystals.";
            case "capped":
                return "The cloud spans both column weather and plate weather, as a capped column needs.";
            default:
                return "In the cloud where snow grows tonight it's " + where + ": " + k.grows.substring(0, 1).toLowerCase(Locale.US) + k.grows.substring(1);
        }
    }
}
