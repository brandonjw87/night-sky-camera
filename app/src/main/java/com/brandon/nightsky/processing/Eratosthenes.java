package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Measure the Earth (3.9), Eratosthenes' way. About 240 BC he saw the Sun 7.2° from overhead at Alexandria (1/50 of a
 * circle) while it stood straight overhead at Syene, 5,000 stadia south: so the Earth was 50 times 5,000 stadia round.
 * The Sun's rays arrive parallel (its parallax is 8.8"), so the Sun's angle from your zenith equals the angle at the
 * Earth's centre between you and the place where it's overhead right now (the subsolar point): anyone can do it, any
 * day the Sun is out, with that place worked out from the almanac instead of a well at Syene.
 * <ul>
 * <li>The person measures the Sun's apparent altitude (the camera finds the Sun, gravity says how high; {@code
 * EarthActivity}), upright and upside down: the camera never sits square in the phone, and turning the phone round its
 * lens flips that error's sign, so the two halves' average cancels it (surveyors' face left, face right).</li>
 * <li>The air's bending is taken off (Bennett 1982: 5.4' at 10°, 2' at 27°), giving the true altitude h and the zenith
 * angle θ = 90° − h.</li>
 * <li>The subsolar point from a low-precision Sun (Meeus ch. 25, about 0.01°): latitude the Sun's declination,
 * longitude its right ascension less Greenwich sidereal time.</li>
 * <li>The angle ψ from here to there (haversine) and its length d = 6371 km × ψ: the map's part, as the 5,000 stadia
 * were the pacers'. Each reading's θ less the ψ at its own moment is its error; the errors' medians, upright and upside
 * down, averaged, give θ at one moment: C = 360° × d / θ, against 2π × 6371 = 40,030 km.</li>
 * </ul>
 * dC/C = −dθ/θ: a 0.3° slip is 0.4% with the Sun 15° up but 1.8% at 73°, so the Sun is best 10° to 35° up.
 */
public final class Eratosthenes {
    private Eratosthenes() {}

    /** The Earth's mean radius (km, IUGG), and the circumference that makes (km). */
    public static final double R_KM = 6371.0, TRUE_KM = 2 * Math.PI * R_KM;
    /** The Sun at least this high (degrees, apparent): lower, the bending varies with the weather. */
    public static final double MIN_ALT = 4;
    /** The Sun at most this high: nearer overhead θ is too small a number to measure the Earth with. */
    public static final double MAX_ALT = 85;
    /** Readings needed each way (upright, upside down). */
    public static final int MIN_EACH = 4;
    /** The least uncertainty a reading set is given (degrees): the lens and the gravity sensor's own. */
    public static final double FLOOR_DEG = 0.05;

    /** One reading: when (Unix ms), the Sun's apparent altitude seen (degrees), and which way up the phone was. */
    public static final class Sample {
        public final long utcMs;
        public final double seenAltDeg;
        public final boolean upright;

        public Sample(long utcMs, double seenAltDeg, boolean upright) {
            this.utcMs = utcMs;
            this.seenAltDeg = seenAltDeg;
            this.upright = upright;
        }
    }

    /** The measurement. Angles in degrees, lengths in km; NaN where not measured. */
    public static final class Result {
        public boolean ok;
        /** Why not ("" when ok). */
        public String why = "";
        /** The angle from here to the subsolar point (the map's), and the Sun's angle from overhead (yours), both at {@link #refMs}. */
        public double psiDeg = Double.NaN, thetaDeg = Double.NaN;
        /** The distance to the subsolar point, the circumference measured, its uncertainty, and how far off the truth (%). */
        public double distanceKm = Double.NaN, circumferenceKm = Double.NaN, uncertaintyKm = Double.NaN, percentOff = Double.NaN;
        /** Where the Sun was overhead at {@link #refMs}. */
        public double subLatDeg = Double.NaN, subLonDeg = Double.NaN;
        /** At {@link #refMs}: the altitude you saw, it with the bending taken off, and the almanac's (true). */
        public double seenAltDeg = Double.NaN, trueAltDeg = Double.NaN, almanacAltDeg = Double.NaN;
        /** The camera's tilt in the phone (half the upright and upside-down readings' difference), and the readings' scatter (1 sigma). */
        public double tiltDeg = Double.NaN, scatterDeg = Double.NaN;
        public long refMs;
        public int nUp, nDown;

        public String toString() {
            return String.format(Locale.US, "ok %s, psi %.3f, theta %.3f, d %.0f km, C %.0f ± %.0f km (%+.2f%%), sub %.2f %.2f, seen %.3f true %.3f "
                            + "almanac %.3f, tilt %.3f, scatter %.3f, n %d/%d%s", ok, psiDeg, thetaDeg, distanceKm, circumferenceKm, uncertaintyKm,
                    percentOff, subLatDeg, subLonDeg, seenAltDeg, trueAltDeg, almanacAltDeg, tiltDeg, scatterDeg, nUp, nDown,
                    why.isEmpty() ? "" : ": " + why);
        }
    }

    /** Where the Sun is straight overhead at {@code utcMs}: {latitude, longitude east} (degrees). */
    public static double[] subsolar(long utcMs) {
        double jd = utcMs / 86_400_000.0 + 2440587.5;
        double n = jd - 2451545.0, t = n / 36525;
        double l0 = 280.46646 + 36000.76983 * t;
        double m = Math.toRadians(357.52911 + 35999.05029 * t);
        double c = (1.914602 - 0.004817 * t) * Math.sin(m) + 0.019993 * Math.sin(2 * m) + 0.000289 * Math.sin(3 * m);
        double om = Math.toRadians(125.04 - 1934.136 * t);
        double lam = Math.toRadians(l0 + c - 0.00569 - 0.00478 * Math.sin(om));
        double eps = Math.toRadians(23.439291 - 0.0130042 * t + 0.00256 * Math.cos(om));
        double ra = Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam));
        double dec = Math.asin(Math.sin(eps) * Math.sin(lam));
        double gmst = 280.46061837 + 360.98564736629 * n;
        return new double[]{Math.toDegrees(dec), norm180(Math.toDegrees(ra) - gmst)};
    }

    /** The angle between two places on the globe (degrees): haversine. */
    public static double angleDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return Math.toDegrees(2 * Math.asin(Math.min(1, Math.sqrt(h))));
    }

    /** The Sun's true altitude from an apparent one (degrees): Bennett's bending in standard air taken off. */
    public static double trueAlt(double appAltDeg) {
        return Refraction.apparentToTrue(appAltDeg, 1);
    }

    /** The measurement from the readings, at {@code latDeg}, {@code lonDeg}. */
    public static Result measure(List<Sample> samples, double latDeg, double lonDeg) {
        Result r = new Result();
        List<Double> up = new ArrayList<Double>(), down = new ArrayList<Double>();
        List<Long> times = new ArrayList<Long>();
        List<Double> seen = new ArrayList<Double>();
        for (Sample s : samples) {
            if (Double.isNaN(s.seenAltDeg) || s.seenAltDeg < MIN_ALT || s.seenAltDeg > MAX_ALT) continue;
            double[] sub = subsolar(s.utcMs);
            double psi = angleDeg(latDeg, lonDeg, sub[0], sub[1]);
            double theta = 90 - trueAlt(s.seenAltDeg);
            (s.upright ? up : down).add(theta - psi);
            times.add(s.utcMs);
            seen.add(s.seenAltDeg);
        }
        r.nUp = up.size();
        r.nDown = down.size();
        if (r.nUp + r.nDown == 0) {
            r.why = "No readings with the Sun between " + (int) MIN_ALT + "° and " + (int) MAX_ALT + "° up.";
            return r;
        }
        long[] t = new long[times.size()];
        for (int i = 0; i < t.length; i++) t[i] = times.get(i);
        Arrays.sort(t);
        r.refMs = t[t.length / 2];
        double[] sub = subsolar(r.refMs);
        r.subLatDeg = sub[0];
        r.subLonDeg = sub[1];
        r.psiDeg = angleDeg(latDeg, lonDeg, sub[0], sub[1]);
        r.distanceKm = R_KM * Math.toRadians(r.psiDeg);
        r.almanacAltDeg = 90 - r.psiDeg;
        if (r.nUp < MIN_EACH || r.nDown < MIN_EACH) {
            r.why = String.format(Locale.US, "Needs at least %d readings each way: %d upright and %d upside down so far.", MIN_EACH, r.nUp, r.nDown);
            return r;
        }
        double mu = median(up), md = median(down);
        // turning the phone round its lens flips the camera's tilt: the average has none
        double err = (mu + md) / 2;
        r.tiltDeg = (mu - md) / 2;
        double su = 1.4826 * mad(up, mu), sd = 1.4826 * mad(down, md);
        r.scatterDeg = Math.sqrt((su * su * r.nUp + sd * sd * r.nDown) / (r.nUp + r.nDown));
        double sigma = Math.hypot(0.5 * Math.hypot(su / Math.sqrt(r.nUp), sd / Math.sqrt(r.nDown)), FLOOR_DEG);
        r.thetaDeg = r.psiDeg + err;
        r.trueAltDeg = 90 - r.thetaDeg;
        r.seenAltDeg = Refraction.trueToApparent(r.trueAltDeg, 1);
        if (r.thetaDeg < 3) {
            r.why = "The Sun is almost straight overhead here: the angle is too small to measure the Earth with. Try when it's lower.";
            return r;
        }
        r.circumferenceKm = 360 * r.distanceKm / r.thetaDeg;
        r.uncertaintyKm = r.circumferenceKm * sigma / r.thetaDeg;
        r.percentOff = (r.circumferenceKm / TRUE_KM - 1) * 100;
        r.ok = true;
        return r;
    }

    static double median(List<Double> v) {
        double[] a = new double[v.size()];
        for (int i = 0; i < a.length; i++) a[i] = v.get(i);
        Arrays.sort(a);
        int n = a.length;
        return n == 0 ? Double.NaN : n % 2 == 1 ? a[n / 2] : (a[n / 2 - 1] + a[n / 2]) / 2;
    }

    static double mad(List<Double> v, double m) {
        List<Double> d = new ArrayList<Double>();
        for (double x : v) d.add(Math.abs(x - m));
        return median(d);
    }

    static double norm180(double d) {
        double x = ((d + 180) % 360 + 360) % 360 - 180;
        return x == -180 ? 180 : x;
    }

    /** "23.4°S, 30.5°W". */
    public static String place(double lat, double lon) {
        return String.format(Locale.US, "%.1f°%s, %.1f°%s", Math.abs(lat), lat >= 0 ? "N" : "S", Math.abs(lon), lon >= 0 ? "E" : "W");
    }

    /** The measurement in words, for an 11-year-old. */
    public static String words(Result r) {
        if (!r.ok) return r.why;
        double parts = 360 / r.thetaDeg, off = Math.abs(r.percentOff);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "You measured the Sun %.2f° from straight overhead. At that moment it was straight overhead at %s, %,.0f km "
                + "from you: that's the map's part, like Eratosthenes' 5,000 stadia.\n\n", r.thetaDeg, place(r.subLatDeg, r.subLonDeg), r.distanceKm));
        sb.append(String.format(Locale.US, "%.2f° is 1/%.2f of a full circle, so the Earth is %.2f × %,.0f km = %,.0f km round (give or take %,.0f). "
                + "The real answer: about 40,000 km. You were %.1f%% %s.", r.thetaDeg, parts, parts, r.distanceKm, r.circumferenceKm,
                r.uncertaintyKm, off, r.percentOff >= 0 ? "over" : "under"));
        if (off <= 2) sb.append(" Eratosthenes himself would be impressed!");
        else if (off <= 5) sb.append(" That's about as close as Eratosthenes got, depending on how long his stadion was.");
        else sb.append(" Try again braced against something, with the Sun between 10° and 35° up.");
        if (!Double.isNaN(r.tiltDeg) && Math.abs(r.tiltDeg) >= 0.1) {
            sb.append(String.format(Locale.US, "\n\nYour camera sits %.2f° off square in the phone: measuring upside down as well cancelled that "
                    + "out, as surveyors do.", Math.abs(r.tiltDeg)));
        }
        return sb.toString();
    }
}
