package com.brandon.nightsky.processing;

import java.util.Locale;

/**
 * The Sky tab's facts about the worlds near us (3.5): each planet's size, moons, day and year; the Moon's distance
 * tonight; a satellite's height, speed and time round the Earth. Distances in km and in miles.
 */
public final class WorldFacts {
    private WorldFacts() {}

    /** Earth's equatorial radius (km), its gravity's GM (km^3/s^2), and km in a mile. */
    public static final double EARTH_KM = 6378.137, GM_KM3_S2 = 398600.4418, MILE_KM = 1.609344;

    // per planet (Planets.NAMES order: Mercury, Venus, Mars, Jupiter, Saturn, Uranus, Neptune):
    // width next to the Earth's, its moons, a day (sunrise to sunrise, hours), a year (Earth days)
    static final double[] WIDTH = {0.383, 0.949, 0.532, 11.21, 9.45, 4.01, 3.88};
    static final String[] MOONS = {"no moons", "no moons", "two little moons, Phobos and Deimos", "more than 90 moons",
            "more than 270 moons", "more than 25 moons", "16 moons"};
    static final double[] DAY_H = {4223, 2802, 24.66, 9.93, 10.66, 17.24, 16.11};
    static final double[] YEAR_D = {88, 224.7, 687, 4333, 10759, 30687, 60190};

    /** "11 times as wide as the Earth, with more than 90 moons. A day there lasts 10 hours, and a year 12 of ours." */
    public static String planet(int p) {
        if (p < 0 || p >= WIDTH.length) return "";
        String w = WIDTH[p] >= 1.5 ? StarFacts.round2(WIDTH[p]) + " times as wide as the Earth"
                : WIDTH[p] >= 0.9 ? "almost exactly as wide as the Earth" : Math.round(WIDTH[p] * 100) + "% as wide as the Earth";
        return cap(w) + ", with " + MOONS[p] + ". A day there lasts " + hours(DAY_H[p]) + ", and a year " + years(YEAR_D[p]) + ".";
    }

    static String hours(double h) {
        if (h < 48) {
            long m = Math.round(h * 60);
            return m % 60 == 0 ? m / 60 + " hours" : m / 60 + " hours " + m % 60 + " minutes";
        }
        return Math.round(h / 24) + " of our days";
    }

    static String years(double d) {
        if (d < 700) return Math.round(d) + " of our days";
        double y = d / 365.25;
        return (y < 10 ? String.format(Locale.US, "%.1f", y).replace(".0", "") : String.valueOf(Math.round(y))) + " of our years";
    }

    /** "Tonight it's 371,000 km (231,000 miles) away, near its closest." */
    public static String moon(double distKm) {
        if (Double.isNaN(distKm) || distKm <= 0) return "";
        String near = distKm < 365_000 ? ", near its closest" : distKm > 402_000 ? ", near its farthest" : "";
        return "Tonight it's " + km(distKm) + " away" + near + ". It's 3,474 km (2,159 miles) across, about a quarter as wide as the Earth.";
    }

    /** "420 km (260 miles) up, flying 7.7 km (4.8 miles) every second: once round the Earth every 93 minutes." */
    public static String satellite(double heightKm, double speedKmS) {
        if (Double.isNaN(heightKm) || Double.isNaN(speedKmS) || heightKm <= 0) return "";
        double a = EARTH_KM + heightKm, periodMin = 2 * Math.PI * Math.sqrt(a * a * a / GM_KM3_S2) / 60;
        String round = periodMin < 180 ? "once round the Earth every " + Math.round(periodMin) + " minutes"
                : String.format(Locale.US, "once round the Earth every %.1f hours", periodMin / 60);
        return String.format(Locale.US, "%s up, flying %.1f km (%.1f miles) every second: %s.", km(heightKm), speedKmS, speedKmS / MILE_KM, round);
    }

    /** "980 km (610 miles)": two significant figures under 10,000 km, three above. */
    public static String km(double km) {
        return roundKm(km) + " km (" + roundKm(km / MILE_KM) + " miles)";
    }

    static String roundKm(double v) {
        if (v < 10_000) return StarFacts.round2(v);
        double mag = Math.pow(10, Math.floor(Math.log10(v)) - 2);
        return String.format(Locale.US, "%,d", Math.round(Math.round(v / mag) * mag));
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
