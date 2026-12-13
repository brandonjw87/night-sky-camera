package com.brandon.nightsky.processing;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Measure the Earth (3.9, the Day tab): what Eratosthenes did around 240 BC, done with the phone in a few minutes.
 * <p>
 * The Sun is so far away that its rays arrive parallel everywhere (its parallax is 8.8"). So the angle between
 * straight up here and the Sun (the zenith angle, 90° minus its height) is the angle at the Earth's centre between
 * here and the place where the Sun is straight overhead right now, the subsolar point. A map gives the ground distance
 * between the two, and the distance is to the whole way round as the angle is to 360°: {@code C = 360° d / θ}.
 * Eratosthenes had Syene (Aswan), where sundials cast no shadow at noon on midsummer's day, 5,000 stadia from
 * Alexandria, where the Sun was then a fiftieth of a circle (7.2°) from overhead: 250,000 stadia (Cleomedes,
 * Caelestia I.7). The child measures the degrees; the kilometres come from the map, as his came from the pacers.
 * <p>
 * The subsolar point is at the Sun's declination, at the longitude where the Sun's Greenwich hour angle is nought
 * ({@link Astro}'s apparent Sun of date, turned with the Earth by sidereal time; Meeus ch. 12 and 25). GPS latitudes
 * are geodetic (the direction of the local vertical), and so is the subsolar point's, so the angle between the two
 * verticals is exactly what the phone measures, even on the squashed Earth. The distance is worked on the sphere of the
 * mean radius, 6,371 km, as that angle times the radius (the haversine formula), so a perfect measurement gives exactly
 * 2π × 6,371 = 40,030 km. That's within 0.17% of every real way round the Earth (40,075 km round the equator, 40,008 km
 * through the poles, and in between for the great ellipse through here and the subsolar point), and it's what the
 * answer is compared with: the child's answer is then off only by the child's measurement.
 * <p>
 * The real ground distance on the WGS84 ellipsoid (Vincenty's inverse formula, Survey Review 1975) is kept beside it,
 * with the great ellipse's length. It differs from the sphere's by under 0.6%, but worked with it a perfect measurement
 * would give 2π times the Earth's radius of curvature averaged along the way: 39,807 km north-south at the equator,
 * where the bulge curves most steeply, up to 40,210 km near the poles. A degree of latitude is 110.57 km at the equator
 * and 111.69 km at the poles; that's how the French expeditions to Peru and Lapland in the 1730s found the Earth
 * squashed.
 * <p>
 * The phone reads the Sun's apparent height: the middle of its burnt-white disk in the main camera's picture
 * ({@link SunLock}) turned to east-north-up by the camera's tilt from gravity (the compass doesn't matter). Refraction
 * lifts the Sun 3.6' at 15° up and 1' at 45°: taken off with Bennett's formula (J. Navigation, 1982). The Sun climbs or
 * sinks up to a quarter of a degree a minute, so each reading is brought to the readings' middle moment by the
 * almanac's change in height over the gap. Readings taken with the phone upside down (turned half round the lens)
 * have the camera's small tilt in the phone the other way, so the mean of the two ways cancels it, as a surveyor's
 * face left and face right does, and half their difference is that tilt. What's left is the gravity sensor's own
 * error across the screen, about 0.2° (0.3° read one way only), which more readings don't shrink. As
 * {@code dC/C = dθ/θ}, a low Sun (a big angle) gives the best answer and a Sun near overhead the worst; below 15° up
 * the air's bending varies and the horizon gets in the way.
 */
public final class Eratosthenes {
    private Eratosthenes() {}

    /** WGS84: the equatorial radius (km) and the flattening. */
    public static final double A_KM = 6378.137, FLATTENING = 1 / 298.257223563;
    /** WGS84's polar radius (km). */
    public static final double B_KM = A_KM * (1 - FLATTENING);
    /** The Earth's mean radius (km; the IUGG's (2a + b) / 3 is 6,371.0088): the sphere the distance and the answer are worked on. */
    public static final double MEAN_KM = 6371.0;
    /** Round the mean sphere (km), about 40,030: what a perfect measurement gives, and what the answer is compared with. */
    public static final double ROUND_KM = 2 * Math.PI * MEAN_KM;
    /** Round the equator and round through the poles (km). */
    public static final double EQUATOR_KM = 40075.017, POLES_KM = 40007.863;
    /** The error left in the Sun's measured height (degrees, one standard deviation) with the phone held one way up only: the gravity sensor and the camera's tilt in the phone. */
    public static final double TILT_ERR_DEG = 0.3;
    /** The error left when readings both ways up are averaged: the camera's tilt cancels, the gravity sensor's own error doesn't. */
    public static final double REVERSED_ERR_DEG = 0.2;
    /** One reading's scatter (degrees) assumed when there are too few readings to measure it: hand shake. */
    public static final double SHAKE_DEG = 0.2;
    /** A reading further than this (degrees) from the others' median, and than five times their spread, is thrown out: a cloud or a flare taken for the Sun. */
    public static final double OUTLIER_DEG = 1.0;
    /** Below this height (degrees) the Sun is too low: the air's bending varies, and trees and houses get in the way. */
    public static final double MIN_ALT_DEG = 15;
    /** The best measurements have the Sun between {@link #MIN_ALT_DEG} and this (degrees): a big angle, so a small tilt matters little. */
    public static final double BEST_TOP_DEG = 35;
    /** Nearer than this to straight overhead (degrees) the angle is too small to measure well. */
    public static final double NEAR_ZENITH_DEG = 8;
    /** Eratosthenes's answer (stadia) and the shortest and longest stadion argued for it (m): the 157.5 m "itinerary" stade (Hultsch; Tupikova 2022) and the 185 m Attic one (Engels 1985). */
    public static final double STADIA = 250000, STADION_SHORT_M = 157.5, STADION_LONG_M = 185;
    /** Nearer a coast than this (km) is said to be on it: the coasts here are drawn to a few tens of km. */
    public static final double COAST_KM = 50;

    // ------------------------------------------------------------------------------------------------
    // the Sun overhead, and the Sun's height

    /** Where the Sun is straight overhead at a time: {latitude, east longitude} (degrees). */
    public static double[] subsolar(long utcMs) {
        double jd = Astro.jdUtc(utcMs);
        double[] s = Astro.sunOfDate(Astro.jdTt(jd)), u = new double[3];
        // the Sun's direction of date, turned with the Earth: the vertical that points at it
        Rot.apply(Astro.r3(Astro.gast(jd)), s[0], s[1], s[2], u);
        return new double[]{Math.asin(Math.max(-1, Math.min(1, u[2]))) / Astro.DEG, Math.atan2(u[1], u[0]) / Astro.DEG};
    }

    /** The Sun's true height (degrees, the air's bending left out) from the almanac. */
    public static double sunAltDeg(double latDeg, double lonDeg, long utcMs) {
        return Astro.altitude(Astro.sunEnu(utcMs, latDeg * Astro.DEG, lonDeg * Astro.DEG)) / Astro.DEG;
    }

    /** The almanac's height of the Sun as the camera sees it (degrees): the air's bending added. */
    public static double apparentAltDeg(double latDeg, double lonDeg, long utcMs) {
        double h = sunAltDeg(latDeg, lonDeg, utcMs), a = h;
        // Bennett's formula goes from apparent to true: solve a - R(a) = h
        for (int i = 0; i < 5; i++) a = h + refractionDeg(a);
        return a;
    }

    /**
     * How much the air lifts the Sun seen at {@code appDeg} (degrees): Bennett (1982), with the small correction Meeus
     * gives (within 0.015' above the horizon), at 10 °C and 1010 hPa. Kept here: {@code Refraction} is the app's own.
     */
    private static double refractionDeg(double appDeg) {
        double h = Math.max(-1, appDeg);
        double r = 1 / Math.tan(Math.toRadians(h + 7.31 / (h + 4.4)));
        r -= 0.06 * Math.sin(Math.toRadians(14.7 * r + 13));
        return Math.max(0, r) / 60;
    }

    // ------------------------------------------------------------------------------------------------
    // distances on the Earth

    /**
     * The shortest way along the ground from one place to another on the WGS84 ellipsoid, by Vincenty's inverse formula:
     * {km, the bearing to set off on, the bearing on arrival} (degrees from north). Places almost opposite each other,
     * where it doesn't settle, get the mean sphere's answer.
     */
    public static double[] geodesic(double lat1, double lon1, double lat2, double lon2) {
        double f = FLATTENING, a = A_KM, b = B_KM;
        double L = Math.toRadians(MoonGeo.norm180(lon2 - lon1));
        double u1 = Math.atan((1 - f) * Math.tan(Math.toRadians(lat1))), u2 = Math.atan((1 - f) * Math.tan(Math.toRadians(lat2)));
        double su1 = Math.sin(u1), cu1 = Math.cos(u1), su2 = Math.sin(u2), cu2 = Math.cos(u2);
        double lam = L, sinS = 0, cosS = 1, sig = 0, cos2a = 1, cos2m = 0, sinL = 0, cosL = 1;
        boolean settled = false;
        for (int i = 0; i < 200 && !settled; i++) {
            sinL = Math.sin(lam);
            cosL = Math.cos(lam);
            double p = cu2 * sinL, q = cu1 * su2 - su1 * cu2 * cosL;
            sinS = Math.sqrt(p * p + q * q);
            if (sinS == 0) return new double[]{0, 0, 0};
            cosS = su1 * su2 + cu1 * cu2 * cosL;
            sig = Math.atan2(sinS, cosS);
            double sinA = cu1 * cu2 * sinL / sinS;
            cos2a = 1 - sinA * sinA;
            // on the equator cos2a is 0 and the term drops out
            cos2m = cos2a != 0 ? cosS - 2 * su1 * su2 / cos2a : 0;
            double c = f / 16 * cos2a * (4 + f * (4 - 3 * cos2a));
            double was = lam;
            lam = L + (1 - c) * f * sinA * (sig + c * sinS * (cos2m + c * cosS * (-1 + 2 * cos2m * cos2m)));
            settled = Math.abs(lam - was) < 1e-12;
        }
        if (!settled) {
            return new double[]{sphereKm(lat1, lon1, lat2, lon2), sphereBearing(lat1, lon1, lat2, lon2),
                    MoonGeo.norm360(sphereBearing(lat2, lon2, lat1, lon1) + 180)};
        }
        double uu = cos2a * (a * a - b * b) / (b * b);
        double A = 1 + uu / 16384 * (4096 + uu * (-768 + uu * (320 - 175 * uu)));
        double B = uu / 1024 * (256 + uu * (-128 + uu * (74 - 47 * uu)));
        double ds = B * sinS * (cos2m + B / 4 * (cosS * (-1 + 2 * cos2m * cos2m)
                - B / 6 * cos2m * (-3 + 4 * sinS * sinS) * (-3 + 4 * cos2m * cos2m)));
        double s = b * A * (sig - ds);
        double a1 = Math.atan2(cu2 * sinL, cu1 * su2 - su1 * cu2 * cosL);
        double a2 = Math.atan2(cu1 * sinL, -su1 * cu2 + cu1 * su2 * cosL);
        return new double[]{s, MoonGeo.norm360(Math.toDegrees(a1)), MoonGeo.norm360(Math.toDegrees(a2))};
    }

    /** The distance (km) on the sphere of the mean radius: the haversine formula. */
    public static double sphereKm(double lat1, double lon1, double lat2, double lon2) {
        return MEAN_KM * Math.toRadians(angleDeg(lat1, lon1, lat2, lon2));
    }

    /** The angle between the verticals at two places (degrees): on the ellipsoid too, with geodetic latitudes. */
    public static double angleDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return Math.toDegrees(2 * Math.asin(Math.min(1, Math.sqrt(h))));
    }

    /** The bearing to set off on from one place to another on the sphere (degrees from north). */
    static double sphereBearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2), x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return MoonGeo.norm360(Math.toDegrees(Math.atan2(y, x)));
    }

    /**
     * The real distance round the Earth through two places (km): the ellipse the plane through them and the Earth's
     * centre cuts from WGS84. Its long half-axis is always the equator's radius; its short one shrinks toward the
     * polar radius as the plane tilts from the equator's to a meridian's.
     */
    public static double roundKm(double lat1, double lon1, double lat2, double lon2) {
        double[] p = Astro.observerEcef(lat1 * Astro.DEG, lon1 * Astro.DEG, 0), q = Astro.observerEcef(lat2 * Astro.DEG, lon2 * Astro.DEG, 0);
        double nx = p[1] * q[2] - p[2] * q[1], ny = p[2] * q[0] - p[0] * q[2], nz = p[0] * q[1] - p[1] * q[0];
        double n = Math.sqrt(nx * nx + ny * ny + nz * nz);
        // the same place or opposite ones: any plane through them; a meridian's
        double tilt2 = n < 1e-9 * A_KM * A_KM ? 1 : 1 - (nz / n) * (nz / n);
        double b = 1 / Math.sqrt((1 - tilt2) / (A_KM * A_KM) + tilt2 / (B_KM * B_KM));
        return ellipseKm(A_KM, b);
    }

    /** The perimeter of an ellipse (Ramanujan's second formula: for the Earth's, good to well under a millimetre). */
    static double ellipseKm(double a, double b) {
        double h = ((a - b) / (a + b)) * ((a - b) / (a + b));
        return Math.PI * (a + b) * (1 + 3 * h / (10 + Math.sqrt(4 - 3 * h)));
    }

    // ------------------------------------------------------------------------------------------------
    // the measurement

    /** One reading: when (Unix ms, UTC), the height of the Sun's centre as the camera saw it (degrees, the air's bending still in it), and which way up the phone was (false: upside down, turned half round the lens). */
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

    /** The fewest readings kept that make a measurement. */
    public static final int MIN_READINGS = 3;

    /** A measurement, all for {@code refMs}, the readings' middle moment. Angles in degrees. */
    public static final class Result {
        /** Whether there's an answer; if not, why, in words for the screen. */
        public boolean ok;
        public String why = "";
        /** The readings used upright and upside down, and how many were thrown out. */
        public int nUp, nDown, dropped;
        public long refMs;
        /** The Sun's height as the camera saw it (the two ways up averaged), the air's bending in that, and its true height (the bending and the camera's tilt taken off). */
        public double seenAltDeg, refractionDeg, trueAltDeg;
        /** The measured angle from straight up: 90° minus {@code trueAltDeg}. */
        public double thetaDeg;
        /** The almanac's true height of the Sun then, to check against. */
        public double almanacAltDeg;
        /** The camera's tilt in the phone: half of upright minus upside down (NaN with one way up only). */
        public double tiltDeg = Double.NaN;
        /** The readings' scatter (standard deviation, each brought to {@code refMs} and taken from its own way up's mean; NaN with too few to say). */
        public double scatterDeg = Double.NaN;
        /** The uncertainty in {@code thetaDeg} (one standard deviation): the scatter's share and the sensor's own error. */
        public double thetaErrDeg;
        /** Where the Sun is straight overhead (north and east +), and the angle at the Earth's centre between here and there, from the almanac. */
        public double subLatDeg, subLonDeg, psiDeg;
        /** What's there: "the South Atlantic", "Africa", "the coast of South America". */
        public String place = "";
        /** The distance there on the mean sphere (km, 6,371 km × psi): the map's. */
        public double distanceKm;
        /** The Earth's circumference measured (km, 360° × distanceKm / thetaDeg) and its uncertainty (one standard deviation, km and %). */
        public double circumferenceKm, uncertaintyKm, uncertaintyPct;
        /** How far off the circumference is (signed %, against {@link #ROUND_KM}). */
        public double percentOff;
        /** On the WGS84 ellipsoid: the ground distance there (km), the bearing it lies on from here (degrees: the Sun's direction), and the real distance round the Earth that way (km, the great ellipse). */
        public double geodesicKm, bearingDeg, roundKm;
        /** The Sun lower than {@link #MIN_ALT_DEG}; nearer than {@link #NEAR_ZENITH_DEG} to overhead. */
        public boolean tooLow, nearlyOverhead;
    }

    /**
     * The Earth measured from readings of the Sun's height at a place (GPS's latitude and east longitude, degrees).
     * Each reading is brought to the readings' middle moment by the almanac's change in the Sun's height over the gap
     * (so readings taken over a minute or two can be averaged), and the air's bending is taken off; a reading far from
     * the rest of its way up is dropped. With readings both ways up the two ways' means are averaged, which cancels the
     * camera's tilt in the phone; with one way only that tilt stays in and the uncertainty is bigger.
     */
    public static Result measure(List<Sample> s, double latDeg, double lonDeg) {
        Result r = new Result();
        int n = s == null ? 0 : s.size();
        if (n == 0) return fail(r, "No readings yet: hold the phone so the Sun is in the picture.");
        // the middle moment (counted from the first: Unix ms summed would be large)
        long t0 = s.get(0).utcMs;
        double dt = 0;
        for (Sample x : s) dt += x.utcMs - t0;
        r.refMs = t0 + Math.round(dt / n);
        r.almanacAltDeg = sunAltDeg(latDeg, lonDeg, r.refMs);
        // each reading brought to the middle moment by the almanac's change in the Sun's height as the camera sees it
        double ref = apparentAltDeg(latDeg, lonDeg, r.refMs);
        double[] seen = new double[n];
        for (int i = 0; i < n; i++) seen[i] = s.get(i).seenAltDeg + ref - apparentAltDeg(latDeg, lonDeg, s.get(i).utcMs);
        // each way up on its own (the camera's tilt sets them apart): its median, and readings too far from it dropped
        double[] mean = new double[2];
        int[] count = new int[2];
        boolean[] keep = new boolean[n];
        for (int g = 0; g < 2; g++) {
            double[] v = new double[n];
            int k = 0;
            for (int i = 0; i < n; i++) if (s.get(i).upright == (g == 0)) v[k++] = seen[i];
            if (k == 0) continue;
            double med = median(v, k);
            for (int i = 0; i < k; i++) v[i] = Math.abs(v[i] - med);
            double limit = Math.max(OUTLIER_DEG, 5 * 1.4826 * median(v, k));
            for (int i = 0; i < n; i++) {
                if (s.get(i).upright != (g == 0) || Math.abs(seen[i] - med) > limit) continue;
                keep[i] = true;
                mean[g] += seen[i];
                count[g]++;
            }
            mean[g] /= count[g];
        }
        r.nUp = count[0];
        r.nDown = count[1];
        r.dropped = n - r.nUp - r.nDown;
        if (r.nUp + r.nDown < MIN_READINGS) {
            return fail(r, String.format(Locale.US, "Only %d good reading%s so far: keep the Sun in the picture a little longer (best about 10 each way up).",
                    r.nUp + r.nDown, r.nUp + r.nDown == 1 ? "" : "s"));
        }
        boolean both = r.nUp > 0 && r.nDown > 0;
        r.seenAltDeg = both ? (mean[0] + mean[1]) / 2 : mean[r.nUp > 0 ? 0 : 1];
        if (both) r.tiltDeg = (mean[0] - mean[1]) / 2;
        // the air's bending taken off the height seen, with the camera's tilt already out of it
        r.refractionDeg = refractionDeg(r.seenAltDeg);
        r.trueAltDeg = r.seenAltDeg - r.refractionDeg;
        // the scatter: each kept reading from its own way up's mean
        double ss = 0;
        for (int i = 0; i < n; i++) {
            if (!keep[i]) continue;
            double d = seen[i] - mean[s.get(i).upright ? 0 : 1];
            ss += d * d;
        }
        int dof = r.nUp + r.nDown - (both ? 2 : 1);
        if (dof > 0) r.scatterDeg = Math.sqrt(ss / dof);
        double one = dof > 0 ? r.scatterDeg : SHAKE_DEG;
        double se = both ? 0.5 * one * Math.sqrt(1.0 / r.nUp + 1.0 / r.nDown) : one / Math.sqrt(r.nUp + r.nDown);
        double sys = both ? REVERSED_ERR_DEG : TILT_ERR_DEG;
        r.thetaErrDeg = Math.sqrt(sys * sys + se * se);
        r.thetaDeg = 90 - r.trueAltDeg;
        // where the Sun is overhead, and how far: the map's part
        double[] sub = subsolar(r.refMs);
        r.subLatDeg = sub[0];
        r.subLonDeg = sub[1];
        r.psiDeg = angleDeg(latDeg, lonDeg, sub[0], sub[1]);
        r.distanceKm = MEAN_KM * Math.toRadians(r.psiDeg);
        r.place = place(sub[0], sub[1]);
        double[] g = geodesic(latDeg, lonDeg, sub[0], sub[1]);
        r.geodesicKm = g[0];
        r.bearingDeg = g[1];
        r.roundKm = roundKm(latDeg, lonDeg, sub[0], sub[1]);
        r.tooLow = r.trueAltDeg < MIN_ALT_DEG;
        r.nearlyOverhead = r.thetaDeg < NEAR_ZENITH_DEG;
        if (r.trueAltDeg < 0) return fail(r, "The Sun is below the horizon: measure it in the daytime, when it's at least 15° up.");
        if (r.thetaDeg < 0.5) {
            return fail(r, "The Sun is straight overhead: you're standing where it's overhead, so there's no angle to measure. Try again in an hour.");
        }
        r.circumferenceKm = 360 * r.distanceKm / r.thetaDeg;
        r.uncertaintyPct = 100 * r.thetaErrDeg / r.thetaDeg;
        r.uncertaintyKm = r.circumferenceKm * r.thetaErrDeg / r.thetaDeg;
        r.percentOff = 100 * (r.circumferenceKm - ROUND_KM) / ROUND_KM;
        r.ok = true;
        return r;
    }

    private static Result fail(Result r, String why) {
        r.ok = false;
        r.why = why;
        return r;
    }

    private static double median(double[] v, int k) {
        double[] c = Arrays.copyOf(v, k);
        Arrays.sort(c);
        return k % 2 == 1 ? c[k / 2] : (c[k / 2 - 1] + c[k / 2]) / 2;
    }

    /** The error to expect in the answer (%, one standard deviation) from the sensor alone, with the Sun {@code altDeg} up, read one way up or both. */
    public static double expectedErrPct(double altDeg, boolean bothWays) {
        double theta = 90 - altDeg;
        return theta <= 0 ? Double.POSITIVE_INFINITY : 100 * (bothWays ? REVERSED_ERR_DEG : TILT_ERR_DEG) / theta;
    }

    // ------------------------------------------------------------------------------------------------
    // what's under the Sun

    // Land in the tropics (the subsolar point never leaves 23.44° north or south), cut off at 24°: a name, then
    // latitude and longitude pairs going round the coast. Drawn to a few tens of km; small islands are left out, and
    // "Asia" west of 88.5° E is called India.
    private static final Object[][] LAND = {
            {"Africa", new double[]{24.0, -15.6, 23.7, -16.0, 21.0, -17.1, 19.4, -16.5, 18.1, -16.0, 16.0, -16.5, 14.7, -17.5, 12.3, -16.8,
                    11.0, -15.6, 9.5, -13.7, 8.5, -13.2, 6.3, -10.8, 4.4, -7.6, 5.2, -4.0, 4.8, -2.0, 5.6, 0.0, 6.3, 2.4, 6.4, 3.4, 4.3, 6.0,
                    4.5, 8.3, 3.9, 9.6, 2.3, 9.8, 0.4, 9.4, -0.7, 8.8, -3.4, 10.6, -4.8, 11.8, -6.0, 12.3, -8.8, 13.2, -12.6, 13.4, -15.2, 12.1,
                    -17.3, 11.8, -20.0, 13.1, -22.9, 14.5, -24.0, 14.6, -24.0, 35.4, -22.0, 35.4, -19.8, 34.9, -17.9, 36.9, -16.2, 39.9,
                    -15.0, 40.7, -12.9, 40.5, -10.3, 40.2, -8.9, 39.5, -6.8, 39.3, -5.1, 39.1, -4.0, 39.7, -2.3, 40.9, -0.4, 42.5, 2.0, 45.3,
                    5.3, 48.5, 8.0, 49.8, 10.4, 51.4, 11.8, 51.3, 11.3, 49.2, 10.4, 45.0, 11.6, 43.2, 12.6, 43.3, 15.6, 39.5, 18.0, 38.6,
                    19.6, 37.2, 22.0, 36.9, 24.0, 35.6}},
            {"Madagascar", new double[]{-12.0, 49.3, -15.9, 50.3, -18.1, 49.4, -22.0, 48.0, -25.0, 47.0, -25.6, 45.2, -23.4, 43.7, -21.7, 43.4,
                    -20.3, 44.3, -18.1, 44.0, -16.2, 44.5, -15.7, 46.3, -13.3, 48.2}},
            {"Arabia", new double[]{24.0, 38.2, 22.8, 39.0, 21.5, 39.2, 20.1, 40.3, 19.1, 41.1, 16.9, 42.6, 14.8, 43.0, 12.7, 43.5, 12.8, 45.0,
                    14.5, 49.1, 15.2, 51.3, 17.0, 54.1, 19.0, 57.8, 20.5, 58.8, 22.5, 59.8, 23.6, 58.6, 24.0, 57.0}},
            {"Asia", new double[]{24.0, 67.3, 23.6, 68.2, 22.8, 69.3, 22.3, 69.0, 21.6, 69.6, 20.9, 70.4, 20.7, 71.0, 21.8, 72.2, 22.3, 72.6,
                    21.2, 72.8, 19.0, 72.8, 17.0, 73.3, 15.5, 73.8, 12.9, 74.8, 11.3, 75.8, 10.0, 76.2, 8.5, 77.0, 8.1, 77.5, 8.8, 78.2,
                    9.3, 79.2, 10.3, 79.9, 13.1, 80.3, 15.0, 80.1, 16.2, 81.2, 17.0, 82.3, 17.7, 83.3, 19.3, 84.9, 19.8, 85.8, 20.3, 86.7,
                    21.5, 87.1, 21.7, 88.1, 21.6, 89.2, 22.0, 90.5, 22.3, 91.0, 22.4, 91.8, 21.4, 92.0, 20.8, 92.3, 20.1, 92.9, 19.4, 93.6,
                    17.6, 94.6, 16.0, 94.2, 15.8, 95.0, 16.5, 96.2, 16.4, 97.6, 14.1, 98.2, 12.4, 98.6, 10.0, 98.6, 7.9, 98.3, 6.6, 100.0,
                    5.4, 100.3, 3.0, 101.4, 2.2, 102.3, 1.3, 103.8, 1.6, 104.3, 3.8, 103.4, 6.1, 102.3, 6.9, 101.3, 7.2, 100.6, 8.4, 100.0,
                    10.5, 99.2, 12.6, 100.0, 13.5, 100.4, 13.4, 101.0, 12.7, 101.3, 12.2, 102.5, 11.6, 103.0, 10.6, 103.5, 10.4, 104.5,
                    8.6, 104.7, 10.4, 107.1, 10.9, 108.1, 11.9, 109.2, 13.8, 109.2, 16.1, 108.2, 17.5, 106.6, 18.7, 105.8, 19.8, 105.9,
                    20.9, 106.7, 21.5, 108.0, 21.5, 109.1, 20.3, 110.2, 21.5, 111.0, 21.8, 112.0, 22.2, 113.5, 22.3, 114.2, 22.8, 115.4,
                    23.4, 116.7, 24.0, 117.6}},
            {"Sri Lanka", new double[]{9.8, 80.2, 8.5, 81.3, 6.9, 81.9, 5.9, 80.6, 6.5, 79.9, 8.0, 79.8}},
            {"Hainan", new double[]{20.1, 110.2, 19.6, 111.0, 18.2, 109.6, 18.6, 108.7, 19.8, 109.2}},
            {"Taiwan", new double[]{24.0, 120.4, 23.0, 120.1, 22.0, 120.7, 22.7, 121.2, 23.5, 121.5, 24.0, 121.6}},
            {"Sumatra", new double[]{5.6, 95.3, 5.2, 97.5, 3.8, 98.7, 1.7, 101.4, 0.5, 103.4, -1.0, 104.4, -3.0, 106.0, -5.9, 105.8, -5.6, 104.5,
                    -3.8, 102.3, -1.0, 100.4, 1.7, 98.8, 4.1, 96.1}},
            {"Java", new double[]{-6.0, 106.0, -6.1, 106.8, -6.7, 108.6, -6.9, 110.4, -6.9, 112.6, -7.7, 114.4, -8.3, 114.4, -8.7, 113.5, -8.2, 110.5,
                    -7.7, 108.5, -7.4, 106.5, -6.8, 105.2}},
            {"Bali", new double[]{-8.1, 114.5, -8.1, 115.3, -8.4, 115.7, -8.85, 115.2, -8.4, 114.6}},
            {"Borneo", new double[]{7.0, 116.9, 5.9, 118.1, 4.3, 118.6, 1.0, 118.9, -1.3, 116.8, -4.0, 116.0, -3.4, 114.6, -2.9, 111.0, -1.8, 110.0,
                    0.0, 109.2, 2.0, 109.6, 2.8, 111.3, 3.2, 113.0, 4.4, 114.0, 5.0, 115.0, 6.0, 116.1}},
            {"Sulawesi", new double[]{1.5, 125.1, 0.5, 120.2, -3.5, 118.9, -5.6, 119.5, -5.5, 122.8, -1.0, 123.3, 0.5, 121.5}},
            {"New Guinea", new double[]{-0.9, 131.2, -0.8, 134.1, -1.6, 137.0, -2.5, 140.7, -3.6, 143.5, -5.2, 145.8, -6.7, 147.8, -8.9, 148.4,
                    -10.7, 150.5, -10.2, 148.0, -9.5, 147.2, -7.9, 145.7, -7.6, 144.2, -9.0, 143.2, -8.5, 140.4, -7.6, 138.3, -4.8, 136.5,
                    -3.7, 133.7, -2.9, 132.3, -2.2, 131.9, -1.3, 131.0}},
            {"Timor", new double[]{-8.4, 127.3, -8.5, 125.6, -9.4, 124.0, -10.3, 123.4, -10.0, 124.3, -9.0, 126.0}},
            {"the Philippines", new double[]{18.6, 120.9, 18.4, 122.2, 16.0, 121.8, 14.1, 122.8, 12.6, 124.1, 13.3, 123.0, 13.7, 121.0, 14.5, 120.6,
                    16.2, 119.8, 18.2, 120.5}},
            {"the Philippines", new double[]{12.6, 124.3, 11.8, 125.6, 10.0, 125.2, 9.6, 124.3, 9.0, 123.1, 10.4, 121.9, 11.8, 122.0, 11.5, 123.2,
                    12.2, 123.7}},
            {"the Philippines", new double[]{9.8, 125.5, 6.3, 126.5, 5.6, 125.3, 6.6, 124.0, 6.9, 122.0, 8.6, 123.3, 8.5, 124.6, 9.0, 125.4}},
            {"Australia", new double[]{-24.0, 113.4, -21.8, 114.2, -20.6, 116.7, -19.9, 120.0, -18.0, 122.2, -16.4, 123.0, -14.3, 126.6, -15.0, 128.2,
                    -13.3, 130.2, -12.4, 130.8, -11.3, 132.6, -12.0, 134.2, -12.3, 136.8, -14.5, 135.8, -16.0, 136.8, -17.6, 140.8, -14.0, 141.5,
                    -12.6, 141.6, -10.7, 142.5, -12.8, 143.4, -14.2, 144.0, -15.5, 145.3, -16.9, 145.8, -19.3, 146.8, -20.0, 148.3, -21.1, 149.2,
                    -22.3, 150.0, -23.4, 150.8, -24.0, 151.8}},
            {"Mexico", new double[]{24.0, -107.0, 23.2, -106.4, 21.5, -105.2, 20.6, -105.3, 19.1, -104.3, 18.0, -102.2, 16.8, -99.9, 15.8, -96.5,
                    16.2, -94.8, 14.5, -92.2, 16.0, -91.5, 17.8, -91.0, 17.8, -89.15, 18.5, -88.3, 21.2, -86.8, 21.5, -87.1, 21.3, -89.6,
                    21.0, -90.3, 19.8, -90.5, 18.6, -91.8, 18.2, -94.5, 19.2, -96.1, 21.0, -97.4, 22.3, -97.8, 24.0, -97.7}},
            {"Mexico", new double[]{24.0, -111.7, 24.0, -110.1, 23.4, -109.4, 22.9, -109.9, 23.5, -110.3}},
            {"Central America", new double[]{14.5, -92.2, 13.9, -91.4, 13.2, -87.6, 12.5, -87.2, 11.2, -85.9, 9.9, -85.8, 9.6, -84.6, 8.4, -83.0,
                    7.3, -80.4, 8.9, -79.5, 8.3, -78.3, 7.2, -77.9, 8.7, -77.4, 9.4, -79.9, 9.3, -82.2, 10.0, -83.0, 12.0, -83.5, 15.0, -83.2,
                    15.9, -86.0, 15.8, -87.9, 16.1, -88.8, 17.5, -88.2, 18.5, -88.3, 17.8, -89.15, 17.8, -91.0, 16.0, -91.5}},
            {"South America", new double[]{8.7, -77.4, 10.4, -75.5, 11.2, -74.2, 12.4, -71.9, 11.5, -71.0, 12.1, -70.0, 11.4, -69.6, 10.5, -68.0,
                    10.6, -66.0, 10.1, -64.7, 10.7, -62.0, 8.5, -60.8, 6.8, -58.2, 5.9, -55.2, 4.9, -52.3, 1.8, -50.0, 0.0, -49.8, -0.6, -47.5,
                    -2.5, -44.3, -2.9, -41.8, -3.7, -38.5, -5.0, -36.9, -5.8, -35.2, -7.15, -34.8, -9.7, -35.7, -10.9, -37.0, -13.0, -38.5,
                    -15.0, -39.0, -17.7, -39.2, -20.3, -40.3, -22.0, -41.0, -22.9, -43.2, -23.1, -44.5, -24.0, -46.5, -24.0, -70.5, -18.5, -70.3,
                    -17.6, -71.3, -15.4, -75.2, -13.7, -76.2, -12.0, -77.1, -9.1, -78.6, -5.1, -81.1, -4.7, -81.3, -3.6, -80.4, -2.2, -80.9,
                    0.0, -80.1, 1.0, -79.7, 1.8, -78.8, 3.9, -77.1, 7.2, -77.9}},
            {"Cuba", new double[]{23.2, -82.4, 23.0, -80.5, 22.5, -78.5, 21.1, -76.1, 20.2, -74.1, 19.9, -75.2, 19.85, -77.7, 21.6, -78.85, 22.1, -80.45,
                    22.2, -81.4, 22.0, -83.0, 21.9, -84.9, 22.7, -83.5}},
            {"Hispaniola", new double[]{19.8, -73.4, 19.8, -72.2, 19.8, -70.7, 19.2, -69.3, 18.6, -68.3, 18.4, -69.9, 17.6, -71.4, 18.2, -72.5,
                    18.3, -74.45, 18.65, -74.1, 18.5, -72.4}},
            {"Jamaica", new double[]{18.5, -78.3, 18.5, -76.3, 17.9, -76.2, 17.75, -77.2, 18.2, -78.4}},
            {"Puerto Rico", new double[]{18.5, -67.2, 18.5, -65.6, 18.0, -65.6, 18.0, -67.2}},
            {"Hawaii", new double[]{20.27, -155.85, 19.7, -154.8, 18.9, -155.68, 19.6, -156.0, 20.0, -155.9}},
            {"Hawaii", new double[]{21.0, -156.65, 20.9, -156.0, 20.6, -156.0, 20.6, -156.45}},
            {"Hawaii", new double[]{21.7, -158.0, 21.55, -157.65, 21.25, -157.7, 21.3, -158.2}},
            {"Hawaii", new double[]{22.2, -159.6, 22.05, -159.3, 21.9, -159.6, 22.1, -159.8}},
    };

    /** The land borders drawn above (Mexico and Central America, Panama and Colombia): an edge between two of these isn't a coast. */
    private static final double[] BORDERS = {14.5, -92.2, 16.0, -91.5, 17.8, -91.0, 17.8, -89.15, 18.5, -88.3, 7.2, -77.9, 8.7, -77.4};

    // Seas, tried in turn before the oceans (their edges may run over land: land is tried first).
    private static final Object[][] SEAS = {
            {"the Gulf of California", new double[]{24.0, -110.6, 24.0, -106.5, 22.5, -105.6, 22.9, -109.9}},
            {"the Gulf of Mexico", new double[]{24.0, -98.5, 24.0, -80.5, 22.9, -80.5, 21.9, -84.9, 21.6, -87.1, 21.0, -88.0, 18.5, -89.0, 17.5, -92.0,
                    18.0, -98.5}},
            {"the Caribbean Sea", new double[]{21.6, -87.1, 21.9, -84.9, 21.0, -80.0, 20.2, -74.1, 19.8, -73.4, 19.0, -70.0, 18.6, -68.3, 18.3, -64.6,
                    17.0, -61.8, 14.0, -60.9, 12.0, -61.5, 10.7, -61.5, 10.0, -62.0, 8.0, -77.0, 9.0, -80.0, 11.0, -84.5, 15.5, -89.0, 18.5, -89.0,
                    21.0, -88.0}},
            {"the Red Sea", new double[]{24.0, 35.0, 24.0, 38.5, 20.0, 40.6, 16.0, 42.9, 12.6, 43.6, 12.5, 43.1, 15.5, 39.2, 18.0, 38.0, 22.0, 36.5}},
            {"the Gulf of Aden", new double[]{11.5, 43.0, 12.8, 43.6, 13.0, 46.0, 14.5, 49.2, 15.7, 52.2, 11.8, 51.3, 10.4, 45.0}},
            {"the Arabian Sea", new double[]{24.0, 57.0, 24.0, 68.0, 21.0, 72.6, 8.0, 77.0, 0.0, 73.0, 11.8, 51.3, 15.7, 52.2, 22.5, 59.8}},
            {"the Andaman Sea", new double[]{16.5, 94.8, 17.0, 98.0, 8.0, 98.5, 5.5, 100.0, 5.6, 95.3, 10.0, 92.9, 16.0, 94.6}},
            {"the Bay of Bengal", new double[]{23.0, 86.0, 23.0, 92.5, 16.0, 94.6, 10.0, 92.9, 5.6, 95.3, 5.9, 80.6, 10.0, 79.9, 16.0, 82.0}},
            {"the Gulf of Thailand", new double[]{13.6, 100.5, 12.0, 102.6, 10.4, 104.6, 8.6, 104.8, 6.1, 102.3, 8.4, 99.9, 12.6, 99.9}},
            {"the Java Sea", new double[]{-3.0, 106.2, -2.9, 111.0, -4.0, 116.0, -7.7, 114.4, -6.0, 106.0}},
            {"the South China Sea", new double[]{24.0, 117.6, 22.5, 120.3, 18.6, 120.6, 14.0, 119.8, 10.0, 118.5, 7.0, 116.8, 2.0, 109.6, -3.0, 106.2,
                    1.3, 104.3, 8.6, 104.8, 19.0, 105.5, 21.5, 106.5, 21.5, 108.0, 22.0, 114.0}},
            {"the Philippine Sea", new double[]{24.0, 121.6, 24.0, 135.0, 15.0, 135.0, 7.0, 128.0, 6.3, 126.5, 9.8, 126.2, 12.6, 125.0, 14.1, 123.0,
                    16.0, 122.3, 18.4, 122.5, 22.0, 121.5}},
            {"the Gulf of Carpentaria", new double[]{-12.3, 136.8, -11.0, 141.6, -17.6, 141.0, -16.0, 136.6}},
            {"the Timor Sea", new double[]{-8.5, 123.5, -9.0, 127.3, -10.5, 130.0, -12.4, 130.8, -15.0, 128.2, -14.3, 126.6, -13.0, 124.0, -11.0, 122.5}},
            {"the Arafura Sea", new double[]{-7.0, 131.0, -7.6, 138.3, -9.0, 141.0, -10.7, 142.5, -11.0, 141.6, -12.3, 136.8, -11.3, 132.6, -10.5, 130.0,
                    -9.0, 127.3}},
            {"the Coral Sea", new double[]{-10.7, 142.6, -7.9, 145.7, -9.5, 147.2, -10.7, 150.5, -11.5, 155.0, -15.0, 162.0, -24.0, 163.0, -24.0, 151.8,
                    -19.3, 146.8, -14.2, 144.0}},
            {"the Mozambique Channel", new double[]{-10.5, 40.3, -11.9, 49.3, -25.6, 45.2, -25.0, 33.0}},
            {"the Gulf of Guinea", new double[]{4.4, -7.6, 7.0, -7.0, 7.0, 3.0, 6.0, 10.0, -0.7, 8.8}},
    };

    // The Atlantic in the tropics: east of a line down the Americas' middle and west of 25° E (in Africa). The Indian
    // Ocean: from 25° E to a line through the Malay Peninsula, Sumatra, Java, the islands to Timor, and Australia.
    // Everything else in the tropics is the Pacific.
    private static final double[] ATLANTIC = {24, -104, 20, -101, 17, -94.8, 15, -91, 13.5, -88, 12, -86, 10.5, -84.5, 9.1, -79.7, 8.0, -77.3,
            5, -75, 0, -76, -5, -77, -10, -75, -15, -72, -20, -68, -24, -67, -24, 25, 24, 25};
    private static final double[] INDIAN = {24, 25, 24, 100, 16.5, 99, 10.5, 99, 7, 100.2, 4, 102, 1.5, 103.8, 0, 102, -3, 104.5, -5.9, 105.8,
            -6.0, 106.0, -7.0, 107.0, -7.3, 110.0, -7.6, 112.5, -7.8, 114.4, -8.4, 115.2, -8.6, 117.5, -8.7, 121.0, -9.2, 124.5, -8.5, 127.0,
            -14, 128, -24, 128, -24, 25};

    /**
     * What's under a place in the tropics: "the South Atlantic", "the Caribbean Sea", "Africa", "the coast of South
     * America". Continents, big islands and seas, drawn to a few tens of km.
     */
    public static String place(double latDeg, double lonDeg) {
        double lon = MoonGeo.norm180(lonDeg);
        String in = null, coast = null;
        double near = COAST_KM;
        for (Object[] l : LAND) {
            double[] p = (double[]) l[1];
            String name = "Asia".equals(l[0]) && lon < 88.5 ? "India" : (String) l[0];
            if (inside(p, latDeg, lon)) in = name;
            double d = coastKm(p, latDeg, lon);
            if (d < near) {
                near = d;
                coast = name;
            }
        }
        if (coast != null) return "the coast of " + coast;
        if (in != null) return in;
        for (Object[] w : SEAS) if (inside((double[]) w[1], latDeg, lon)) return (String) w[0];
        String half = latDeg >= 0 ? "North" : "South";
        if (inside(ATLANTIC, latDeg, lon)) return "the " + half + " Atlantic";
        if (inside(INDIAN, latDeg, lon)) return "the Indian Ocean";
        return "the " + half + " Pacific";
    }

    /** Whether a place is inside an outline of latitude and longitude pairs (counting crossings eastward). */
    static boolean inside(double[] p, double lat, double lon) {
        boolean in = false;
        int n = p.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double yi = p[2 * i], xi = p[2 * i + 1], yj = p[2 * j], xj = p[2 * j + 1];
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    /** How far (km) a place is from the nearest coast of an outline: its edges along the 24° cut and the land borders aren't coasts. */
    static double coastKm(double[] p, double lat, double lon) {
        double best = Double.MAX_VALUE, km = MEAN_KM * Astro.DEG, c = Math.cos(Math.toRadians(lat));
        int n = p.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double ya = p[2 * j], xa = p[2 * j + 1], yb = p[2 * i], xb = p[2 * i + 1];
            if (ya == yb && Math.abs(ya) == 24) continue;
            if (border(ya, xa) && border(yb, xb)) continue;
            // an edge round the far side of the Earth would wrap across the flat map
            if (Math.abs(MoonGeo.norm180(xa - lon)) > 90 || Math.abs(MoonGeo.norm180(xb - lon)) > 90) continue;
            // on a flat map round the place (km)
            double ax = MoonGeo.norm180(xa - lon) * c * km, ay = (ya - lat) * km, bx = MoonGeo.norm180(xb - lon) * c * km, by = (yb - lat) * km;
            double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / l2));
            best = Math.min(best, Math.hypot(ax + t * dx, ay + t * dy));
        }
        return best;
    }

    private static boolean border(double lat, double lon) {
        for (int i = 0; i < BORDERS.length; i += 2) if (BORDERS[i] == lat && BORDERS[i + 1] == lon) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /**
     * The measurement in a few short sentences for the screen (or {@code why} if there's none): "The Sun is 27.4° up
     * (the almanac says 27.2°). Right now it's straight overhead at 22.4°S 12.3°W, in the South Atlantic, 6,950 km
     * from you: that's 62.6° round the Earth. So the Earth is 39,970 km round, give or take 310 km. The real answer:
     * about 40,000 km. You're 0.2% off!"
     */
    public static String words(Result r) {
        if (r == null) return "";
        if (!r.ok) return r.why;
        StringBuilder sb = new StringBuilder();
        if (r.tooLow) {
            sb.append(String.format(Locale.US, "The Sun is low, under %.0f°: the air bends its light and the horizon gets in the way, so this one's rough. ",
                    MIN_ALT_DEG));
        }
        if (r.nearlyOverhead) sb.append("The Sun is nearly overhead, so the angle is small and the answer rough: try again when it's lower. ");
        sb.append(String.format(Locale.US, "The Sun is %.1f° up (the almanac says %.1f°). ", r.trueAltDeg, r.almanacAltDeg));
        sb.append(String.format(Locale.US, "Right now it's straight overhead at %s, %s, %s km from you: that's %.1f° round the Earth. ",
                latLon(r.subLatDeg, r.subLonDeg), (r.place.startsWith("the coast") ? "on " : "in ") + r.place, tens(r.distanceKm), r.thetaDeg));
        sb.append(String.format(Locale.US, "So the Earth is %s km round, give or take %s km. The real answer: about 40,000 km. ", tens(r.circumferenceKm),
                StarFacts.round2(r.uncertaintyKm)));
        double off = Math.abs(r.percentOff);
        if (off < 0.05) sb.append("You're spot on!");
        else sb.append(String.format(Locale.US, "You're %.1f%% off%s", off, off <= 2 ? "!" : "."));
        if (off > 2 && off > 2 * r.uncertaintyPct) sb.append(" Something moved: hold the phone still with the Sun in the middle of the picture, and try again.");
        return sb.toString();
    }

    /** How it went, for the curious: the camera's tilt the two ways up showed, and how far the reading was from the almanac's. */
    public static String checkWords(Result r) {
        if (r == null || !r.ok) return "";
        StringBuilder sb = new StringBuilder();
        if (Double.isNaN(r.tiltDeg)) sb.append("Next time read it upside down too: averaging the two ways takes out the camera's tilt in the phone. ");
        else {
            sb.append(String.format(Locale.US, "Upright and upside down differed by %.1f°: the camera sits %.1f° tilted in the phone, and averaging the two ways "
                    + "took that out. ", 2 * Math.abs(r.tiltDeg), Math.abs(r.tiltDeg)));
        }
        double d = r.trueAltDeg - r.almanacAltDeg;
        if (Math.abs(d) < 0.05) sb.append("Your height of the Sun matched the almanac's to under 0.05°.");
        else {
            sb.append(String.format(Locale.US, "Your height of the Sun was %.2f° %s than the almanac's: that's what made the answer %s.", Math.abs(d),
                    d > 0 ? "higher" : "lower", d > 0 ? "too big" : "too small"));
        }
        return sb.toString();
    }

    /** Eratosthenes's answer beside the child's: "Eratosthenes got 250,000 stadia: between about 39,000 and 46,000 km, ..." */
    public static String eratosthenesWords() {
        return String.format(Locale.US, "Eratosthenes got %,d stadia: between about %,d and %,d km, depending on how long his stadion was. Either way he "
                        + "proved the Earth is huge, and his idea works anywhere.", Math.round(STADIA), Math.round(STADIA * STADION_SHORT_M / 1e6) * 1000,
                Math.round(STADIA * STADION_LONG_M / 1e6) * 1000);
    }

    /** The story, in a few sentences: what's known and what's less sure. */
    public static final List<String> HISTORY = Collections.unmodifiableList(Arrays.asList(
            "Around 240 BC Eratosthenes, who ran the great Library of Alexandria in Egypt, worked out the size of the whole Earth with shadows and a "
                    + "little geometry.",
            "At Syene (today's Aswan), sundials cast no shadow at noon on midsummer's day: the Sun was straight overhead. At the same moment in "
                    + "Alexandria, a sundial's shadow showed the Sun a fiftieth of a circle (7.2°) from straight up.",
            "Syene was 5,000 stadia to the south, so the whole Earth had to be 50 times as far round: 250,000 stadia. Most later writers give 252,000, "
                    + "probably rounded to make 700 stadia a degree.",
            "His own book is lost. We know his method from Cleomedes, who wrote it down simply, centuries later.",
            "Some parts are less sure: the story that pacers called bematists walked the distance, and how long his stadion was. With a 157.5 m "
                    + "stadion he was within 2% of the truth; with the 185 m Greek one, about 16% too big.",
            "His numbers were round and a little off (Syene is 3° east of Alexandria, not due south, and 40 km north of where the Sun is overhead on "
                    + "midsummer's day), but the errors partly cancelled. Historians praise his idea more than his number."));

    static String latLon(double lat, double lon) {
        double o = MoonGeo.norm180(lon);
        return String.format(Locale.US, "%.1f°%s %.1f°%s", Math.abs(lat), lat >= 0 ? "N" : "S", Math.abs(o), o >= 0 ? "E" : "W");
    }

    /** "6,950": to the nearest 10. */
    static String tens(double v) {
        return String.format(Locale.US, "%,d", Math.round(v / 10) * 10);
    }

    // ------------------------------------------------------------------------------------------------
    // when to try

    /** Today's best times to measure at a place. Times Unix ms (0: none), heights degrees, errors % (one standard deviation, the sensor alone, one way up). */
    public static final class Advice {
        /** The Sun between {@link #MIN_ALT_DEG} and {@link #BEST_TOP_DEG} up this morning and this afternoon. When it never gets higher than BEST_TOP_DEG, the whole day above MIN_ALT_DEG is best ({@code allDay}): amFrom to pmTo. */
        public long amFrom, amTo, pmFrom, pmTo;
        public boolean allDay;
        /** The Sun's highest today, and when. */
        public double noonAlt;
        public long noonMs;
        /** The error to expect with the Sun {@link #MIN_ALT_DEG} up (the best), at its highest, and now. */
        public double bestPct, noonPct, nowPct;
        /** The Sun's height now. */
        public double altNow;
    }

    /** When to measure today: a low Sun makes a big angle, so the same small tilt matters less; not below {@link #MIN_ALT_DEG}. */
    public static Advice advice(double latDeg, double lonDeg, long nowMs, TimeZone tz) {
        DayGuide.Day d = DayGuide.day(latDeg, lonDeg, nowMs, tz);
        Advice a = new Advice();
        a.noonAlt = d.noonAlt;
        a.noonMs = d.noon;
        a.altNow = d.altNow;
        a.bestPct = expectedErrPct(MIN_ALT_DEG, false);
        a.noonPct = expectedErrPct(d.noonAlt, false);
        a.nowPct = expectedErrPct(d.altNow, false);
        if (d.noonAlt < MIN_ALT_DEG) return a;
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        long span = 25 * 3600_000L;
        a.amFrom = Tonight.crossing(d.start, span, MIN_ALT_DEG, lat, lon, true, true);
        a.pmTo = Tonight.crossing(d.start, span, MIN_ALT_DEG, lat, lon, false, true);
        if (d.noonAlt <= BEST_TOP_DEG) a.allDay = true;
        else {
            a.amTo = Tonight.crossing(d.start, span, BEST_TOP_DEG, lat, lon, true, true);
            a.pmFrom = Tonight.crossing(d.start, span, BEST_TOP_DEG, lat, lon, false, true);
        }
        return a;
    }

    /** The advice in words for the screen. */
    public static String adviceWords(Advice a, TimeZone tz) {
        if (a == null) return "";
        String safe = " Look only at the screen, never at the Sun.";
        if (a.noonAlt < MIN_ALT_DEG) {
            return String.format(Locale.US, "The Sun only gets %.0f° up today (at %s): too low to measure well. Try on a day when it climbs past %.0f°.",
                    a.noonAlt, Tonight.clock(a.noonMs, tz), MIN_ALT_DEG);
        }
        if (a.amFrom == 0 || a.pmTo == 0) return String.format(Locale.US, "The Sun stays over %.0f° up all day today: any time is good.%s", MIN_ALT_DEG, safe);
        String low = String.format(Locale.US, " Not when it's lower than %.0f°: there the air bends the light, and trees and houses get in the way.", MIN_ALT_DEG);
        if (a.allDay) {
            return String.format(Locale.US, "Any time from %s to %s is good today: the Sun is never more than %.0f° up, so its angle from straight up is big "
                            + "and a small tilt matters little (under %.1f%%).%s%s", Tonight.clock(a.amFrom, tz), Tonight.clock(a.pmTo, tz), a.noonAlt,
                    a.noonPct, low, safe);
        }
        return String.format(Locale.US, "Best from %s to %s or from %s to %s, while the Sun is %.0f° to %.0f° up: the lower the Sun, the bigger its angle "
                        + "from straight up, and the less a small tilt matters (%.1f%% to %.1f%%, against %.1f%% at %s, when it's %.0f° up).%s%s",
                Tonight.clock(a.amFrom, tz), Tonight.clock(a.amTo, tz), Tonight.clock(a.pmFrom, tz), Tonight.clock(a.pmTo, tz), MIN_ALT_DEG, BEST_TOP_DEG,
                a.bestPct, expectedErrPct(BEST_TOP_DEG, false), a.noonPct, Tonight.clock(a.noonMs, tz), a.noonAlt, low, safe);
    }
}
