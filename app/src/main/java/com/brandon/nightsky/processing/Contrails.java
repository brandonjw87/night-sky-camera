package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Contrails today (3.8, the Plane Spotter): whether the planes overhead leave white trails, and whether the trails stay.
 * <p>
 * A jet engine's exhaust is hot and wet (burning a kilogram of kerosene makes 1.25 kg of water). Behind the plane it
 * mixes with the cold air round it, and the mixture's state runs along a straight line from the exhaust's to the
 * air's, a line of slope {@code G = EI_H2O * c_p * p / (epsilon * Q * (1 - eta))} on a chart of vapour pressure against
 * temperature (Schmidt 1941, Appleman 1953; in this form Schumann 1996): EI_H2O 1.25 kg of water per kg of fuel, c_p
 * 1004 J/(kg K), epsilon 0.622 (water's molar mass over air's), Q 43.2 MJ/kg (the fuel's heat) and eta, the share of
 * that heat that pushes the plane (about 0.35 for today's engines). If the line crosses water saturation, droplets
 * form and freeze at once: a contrail. That happens when the air is colder than a threshold, about -40 °C at airliner
 * heights (colder for dry air, warmer for moist): the Schmidt-Appleman criterion.
 * <p>
 * Whether the trail stays is another question: in air saturated with respect to ice (relative humidity over ice of
 * 100% or more) the ice crystals keep growing and the trail lasts and spreads, sometimes for hours, into cirrus; in drier
 * air it vanishes in seconds. The forecast's humidity up there is the least certain part of a weather model, and
 * models differ in whether it's given over water or over ice at those temperatures, so a "stays" is said only when
 * either reading makes it so, and "may stay" when only one does.
 * <p>
 * Vapour pressures from Murphy and Koop (2005), over water (their eq. 10) and ice (eq. 7).
 */
public final class Contrails {
    private Contrails() {}

    /** Water from a kilogram of fuel (kg), air's heat capacity (J/(kg K)), water's molar mass over air's, the fuel's heat (J/kg). */
    public static final double EI_H2O = 1.25, CP = 1004, EPS = 0.622, Q = 43.2e6;
    /** The share of the fuel's heat that pushes the plane: today's airliners. */
    public static final double ETA = 0.35;
    /** The pressure levels read (hPa): about 30,000, 34,000 and 39,000 feet. */
    public static final int[] LEVELS = {300, 250, 200};

    /** Saturation vapour pressure over liquid water (Pa) at {@code tK}: Murphy and Koop (2005), eq. 10. */
    public static double eWater(double tK) {
        double lt = Math.log(tK);
        return Math.exp(54.842763 - 6763.22 / tK - 4.210 * lt + 0.000367 * tK
                + Math.tanh(0.0415 * (tK - 218.8)) * (53.878 - 1331.22 / tK - 9.44523 * lt + 0.014025 * tK));
    }

    /** Saturation vapour pressure over ice (Pa) at {@code tK}: Murphy and Koop (2005), eq. 7. */
    public static double eIce(double tK) {
        return Math.exp(9.550426 - 5723.265 / tK + 3.53068 * Math.log(tK) - 0.00728332 * tK);
    }

    /** The mixing line's slope (Pa/K) at pressure {@code pPa}. */
    public static double slope(double pPa, double eta) {
        return EI_H2O * CP * pPa / (EPS * Q * (1 - eta));
    }

    /**
     * The warmest air (K) in which a contrail forms at pressure {@code pPa}, with relative humidity {@code rhWater}
     * (0 to 1, over water): where the mixing line from the air just touches water saturation.
     */
    public static double thresholdK(double pPa, double rhWater, double eta) {
        double g = slope(pPa, eta);
        // the tangent point: where saturation's own slope equals the line's
        double lo = 170, hi = 280;
        for (int i = 0; i < 60; i++) {
            double m = (lo + hi) / 2;
            double d = (eWater(m + 0.01) - eWater(m - 0.01)) / 0.02;
            if (d > g) hi = m;
            else lo = m;
        }
        double tm = (lo + hi) / 2, em = eWater(tm);
        double rh = Math.max(0, Math.min(1, rhWater));
        if (rh >= 0.9999) return tm;
        // the air's temperature whose line through (T, rh e(T)) reaches (tm, e(tm))
        lo = tm - 60;
        hi = tm;
        for (int i = 0; i < 60; i++) {
            double m = (lo + hi) / 2;
            double f = em - g * (tm - m) - rh * eWater(m);
            if (f > 0) hi = m;
            else lo = m;
        }
        return (lo + hi) / 2;
    }

    /** One level of the forecast at one hour. */
    public static final class Level {
        public int hPa;
        public double tempC = Double.NaN, rh = Double.NaN, heightM = Double.NaN;

        /** Feet over sea level (from the geopotential height, or the standard atmosphere's for the level). */
        public double feet() {
            if (!Double.isNaN(heightM)) return heightM / Planes.FT;
            return standardFeet(hPa);
        }
    }

    /** The standard atmosphere's height of a pressure level (feet): 300 hPa about 30,000, 250 about 34,000, 200 about 39,000. */
    public static double standardFeet(double hPa) {
        double p = hPa * 100;
        double m;
        if (p >= 22632) m = 44330.8 * (1 - Math.pow(p / 101325, 0.190263));
        else m = 11000 + 6341.6 * Math.log(22632.1 / p);
        return m / Planes.FT;
    }

    /** What the trails do. */
    public enum Kind { NONE, SHORT, MAY_STAY, STAY }

    /** The day's contrails: what they do at each level, and the lowest level where they form. */
    public static final class Outlook {
        public Kind kind = Kind.NONE;
        public final List<Level> levels = new ArrayList<Level>();
        public final List<Kind> kinds = new ArrayList<Kind>();
        /** The lowest height (feet) where they form, NaN if none. */
        public double fromFeet = Double.NaN;
        /** The coldest temperature (°C) among the levels where they form, for the words. */
        public double tempC = Double.NaN;
        public long ms;
    }

    /** What the trails do at one level. */
    public static Kind judge(Level l) {
        if (Double.isNaN(l.tempC) || Double.isNaN(l.rh)) return Kind.NONE;
        double tK = l.tempC + 273.15, p = l.hPa * 100.0, r = Math.max(0, Math.min(1.2, l.rh / 100));
        double ratio = eWater(tK) / eIce(tK);
        // the humidity over water: as given, or (if given over ice) less by the ratio; the lower makes the threshold colder
        double rwLow = Math.min(1, r / ratio);
        boolean forms = tK <= thresholdK(p, rwLow, ETA);
        if (!forms) return Kind.NONE;
        // over ice: as given (if over ice), or more by the ratio (if over water)
        double riLow = r, riHigh = r * ratio;
        if (riLow >= 0.95) return Kind.STAY;
        if (riHigh >= 1.0) return Kind.MAY_STAY;
        return Kind.SHORT;
    }

    /** The outlook from the levels at one hour. */
    public static Outlook outlook(List<Level> levels, long ms) {
        Outlook o = new Outlook();
        o.ms = ms;
        for (Level l : levels) {
            Kind k = judge(l);
            o.levels.add(l);
            o.kinds.add(k);
            if (k != Kind.NONE) {
                double f = l.feet();
                if (Double.isNaN(o.fromFeet) || f < o.fromFeet) o.fromFeet = f;
                if (Double.isNaN(o.tempC) || l.tempC < o.tempC) o.tempC = l.tempC;
                if (k.ordinal() > o.kind.ordinal()) o.kind = k;
            }
        }
        return o;
    }

    /** Open-Meteo's hourly answer for the levels: the outlook at the hour nearest {@code ms}, or null. */
    public static Outlook fromOpenMeteo(String json, long ms) {
        // no forecast (offline, nothing saved yet)
        if (json == null) return null;
        JsonTree.Obj o = JsonTree.object(json);
        JsonTree.Obj h = o.obj("hourly");
        if (h == null) return null;
        double[] t = h.nums("time");
        int best = -1;
        long bd = Long.MAX_VALUE;
        for (int i = 0; i < t.length; i++) {
            long d = Math.abs(Math.round(t[i] * 1000) + 30 * 60_000L - ms);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        if (best < 0 || bd > 3 * 3600_000L) return null;
        List<Level> levels = new ArrayList<Level>();
        boolean any = false;
        for (int hp : LEVELS) {
            Level l = new Level();
            l.hPa = hp;
            l.tempC = at(h.nums("temperature_" + hp + "hPa"), best);
            l.rh = at(h.nums("relative_humidity_" + hp + "hPa"), best);
            l.heightM = at(h.nums("geopotential_height_" + hp + "hPa"), best);
            levels.add(l);
            any |= !Double.isNaN(l.tempC) && !Double.isNaN(l.rh);
        }
        // a forecast without the levels (an older one kept) says nothing about contrails
        return any ? outlook(levels, Math.round(t[best] * 1000)) : null;
    }

    /**
     * What a plane at {@code feet} leaves behind, from the level nearest its height: a sentence, or "" when the outlook
     * doesn't reach it (a plane well below the lowest level read is in warmer air: no trail).
     */
    public static String forPlane(Outlook o, double feet) {
        if (o == null || Double.isNaN(feet) || o.levels.isEmpty()) return "";
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < o.levels.size(); i++) {
            double d = Math.abs(o.levels.get(i).feet() - feet);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        Level l = o.levels.get(best);
        Kind k = o.kinds.get(best);
        if (Double.isNaN(l.tempC)) return "";
        if (feet < l.feet() - 6000) {
            return feet < 20000 ? "Too low for a contrail: the air down there is too warm." : "";
        }
        String t = String.format(Locale.US, "%.0f °C", l.tempC);
        switch (k) {
            case STAY:
                return "At its height the air is " + t + " and moist: it leaves a white trail that stays and spreads.";
            case MAY_STAY:
                return "At its height the air is " + t + ": it leaves a white trail, which may stay a while.";
            case SHORT:
                return "At its height the air is " + t + " and dry: a short white trail that vanishes in seconds.";
            default:
                return "At its height the air is " + t + ": too warm for a contrail.";
        }
    }

    private static double at(double[] v, int i) {
        return i < v.length ? v[i] : Double.NaN;
    }

    /** The forecast's address for the levels (the place rounded to 0.1°, as the cloud forecast's is). */
    public static String url(double latDeg, double lonDeg) {
        StringBuilder v = new StringBuilder();
        for (int hp : LEVELS) {
            if (v.length() > 0) v.append(',');
            v.append("temperature_").append(hp).append("hPa,relative_humidity_").append(hp).append("hPa,geopotential_height_").append(hp).append("hPa");
        }
        return String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&hourly=%s"
                + "&forecast_days=2&timezone=GMT&timeformat=unixtime", latDeg, lonDeg, v);
    }

    /** The outlook in words. */
    public static String words(Outlook o) {
        if (o == null) return "";
        String from = Double.isNaN(o.fromFeet) ? "" : String.format(Locale.US, "%,d", Math.round(o.fromFeet / 1000.0) * 1000);
        String t = Double.isNaN(o.tempC) ? "" : String.format(Locale.US, "%.0f °C", o.tempC);
        switch (o.kind) {
            case STAY:
                return "Contrails today: planes above about " + from + " ft leave white trails that stay and spread, sometimes for hours, into "
                        + "thin cirrus (" + t + " and moist up there). Look for long white lines across the blue.";
            case MAY_STAY:
                return "Contrails today: planes above about " + from + " ft leave white trails (" + t + " up there), and they may stay "
                        + "and spread: the air up there is close to saturated with ice.";
            case SHORT:
                return "Contrails today: planes above about " + from + " ft leave short white trails that vanish in seconds (" + t
                        + " but dry up there).";
            default:
                return "No contrails today: too warm up there, even for the highest planes.";
        }
    }
}
