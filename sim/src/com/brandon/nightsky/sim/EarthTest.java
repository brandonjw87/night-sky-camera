package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Eratosthenes;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * Measure the Earth (3.9), checked: the subsolar point at 2026's equinoxes and solstices against the declination
 * (0 and the obliquity, 23.44°) and the equation of time worked another way (Meeus's low-precision Sun, as the research
 * notes give it, and the almanac's November and February extremes); distances to it on the sphere and on WGS84 against
 * independent sums (tiny chords along the great ellipse, a quarter meridian, the equator, Vincenty's own test line);
 * the great ellipse's length; refraction at 20° and 60° against Comstock's formula; the circumference from perfect
 * readings (both ways up, the camera tilted in the phone) at many places and times, and from noisy ones, where the
 * stated uncertainty must cover the error about two times in three; dropped outliers; when to try; what's under the
 * Sun; and the words.
 * <p>
 * Usage: java com.brandon.nightsky.sim.EarthTest [outDir] (writes the words as words.txt)
 */
public final class EarthTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static final double A = 6378.137, F = 1 / 298.257223563, B = A * (1 - F);
    /** Places to measure from: Maryland, London, Quito, Sydney, Alexandria, Singapore, Reykjavik, Cape Town. */
    static final double[][] PLACES = {{39.0, -77.1}, {51.5, -0.1}, {-0.2, -78.5}, {-33.9, 151.2}, {31.2, 29.9}, {1.35, 103.8}, {64.1, -21.9},
            {-33.9, 18.4}};
    /** 2026's March equinox, June solstice, September equinox and December solstice (UTC). */
    static final long[] SEASONS = {MoonshotTest.utc(2026, 3, 20, 14, 46), MoonshotTest.utc(2026, 6, 21, 8, 24), MoonshotTest.utc(2026, 9, 23, 0, 5),
            MoonshotTest.utc(2026, 12, 21, 20, 50)};

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/earthtest");
        out.mkdirs();
        subsolar();
        distances();
        round();
        refraction();
        List<double[]> setups = setups();
        perfect(setups);
        noisy(setups);
        advice();
        places();
        words(out);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static String f(String fmt, Object... a) {
        return String.format(Locale.US, fmt, a);
    }

    // ------------------------------------------------------------------------------------------------

    /** The equation of time (minutes, + when sundials run ahead of clocks), the research's way: the Sun's mean longitude less its right ascension. */
    static double eot(long ms) {
        double jd = 2440587.5 + ms / 86400000.0 + 69.184 / 86400, t = (jd - 2451545.0) / 36525;
        double l0 = 280.46646 + 36000.76983 * t, m = Math.toRadians(357.52911 + 35999.05029 * t);
        double c = 1.914602 * Math.sin(m) + 0.019993 * Math.sin(2 * m) + 0.000289 * Math.sin(3 * m);
        double om = Math.toRadians(125.04 - 1934.136 * t);
        double lam = Math.toRadians(l0 + c - 0.00569 - 0.00478 * Math.sin(om));
        double eps = Math.toRadians(23.439291 - 0.0130042 * t + 0.00256 * Math.cos(om));
        double ra = Math.toDegrees(Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam)));
        double e = l0 - 0.0057183 - ra;
        e = ((e % 360) + 540) % 360 - 180;
        return 4 * e;
    }

    static double norm180(double d) {
        return ((d % 360) + 540) % 360 - 180;
    }

    static void subsolar() {
        System.out.println("== the Sun overhead at 2026's equinoxes and solstices");
        String[] names = {"March equinox", "June solstice", "September equinox", "December solstice"};
        double[] lat = {0, 23.44, 0, -23.44};
        for (int k = 0; k < 4; k++) {
            long t = SEASONS[k];
            double[] s = Eratosthenes.subsolar(t);
            check(names[k] + ": overhead at the declination " + (lat[k] == 0 ? "0°" : f("%+.2f°", lat[k])), Math.abs(s[0] - lat[k]) < 0.01, f("%.4f°", s[0]));
            double utcH = (t % 86400000L) / 3600000.0, e = eot(t), want = norm180(-15 * (utcH - 12 + e / 60));
            check("  its longitude from the equation of time (" + f("%+.2f min", e) + ")", Math.abs(norm180(s[1] - want)) < 0.02,
                    f("%.3f° against %.3f°", s[1], want));
            double alt = Eratosthenes.sunAltDeg(s[0], s[1], t);
            check("  and the almanac has the Sun straight up there", alt > 89.99, f("%.4f°", alt));
        }
        // the equation of time's extremes: about +16.4 min early in November, -14.2 min mid-February (sundial minus clock)
        double hi = -99, lo = 99;
        for (int d = 0; d < 14; d++) {
            long nov = MoonshotTest.utc(2026, 10, 28, 12, 0) + d * 86400000L, feb = MoonshotTest.utc(2026, 2, 5, 12, 0) + d * 86400000L;
            hi = Math.max(hi, -4 * Eratosthenes.subsolar(nov)[1]);
            lo = Math.min(lo, -4 * Eratosthenes.subsolar(feb)[1]);
        }
        check("the equation of time at its November most: +16.4 min", Math.abs(hi - 16.4) < 0.15, f("%+.2f min", hi));
        check("and its February least: -14.2 min", Math.abs(lo + 14.2) < 0.15, f("%+.2f min", lo));
        double[] w = Eratosthenes.subsolar(MoonshotTest.utc(2026, 12, 21, 14, 0));
        check("the research's worked example (21 Dec 2026, 14:00 UTC): 23.44°S 30.47°W", Math.abs(w[0] + 23.44) < 0.01 && Math.abs(w[1] + 30.47) < 0.02,
                f("%.3f°, %.3f°", w[0], w[1]));
    }

    // ------------------------------------------------------------------------------------------------

    static double[] ecef(double lat, double lon) {
        double e2 = F * (2 - F), p = Math.toRadians(lat), l = Math.toRadians(lon);
        double n = A / Math.sqrt(1 - e2 * Math.sin(p) * Math.sin(p));
        return new double[]{n * Math.cos(p) * Math.cos(l), n * Math.cos(p) * Math.sin(l), n * (1 - e2) * Math.sin(p)};
    }

    static double[] unit(double[] v) {
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }

    /** The great ellipse's arc from p to q, or all the way round (km): tiny chords summed. */
    static double ellipseArc(double[] p, double[] q, boolean whole) {
        double[] u = unit(p), v = unit(q);
        double c = u[0] * v[0] + u[1] * v[1] + u[2] * v[2];
        double[] w = unit(new double[]{v[0] - c * u[0], v[1] - c * u[1], v[2] - c * u[2]});
        double span = whole ? 2 * Math.PI : Math.acos(Math.max(-1, Math.min(1, c)));
        int steps = 20000;
        double sum = 0, lx = 0, ly = 0, lz = 0;
        for (int k = 0; k <= steps; k++) {
            double t = span * k / steps;
            double dx = Math.cos(t) * u[0] + Math.sin(t) * w[0], dy = Math.cos(t) * u[1] + Math.sin(t) * w[1], dz = Math.cos(t) * u[2] + Math.sin(t) * w[2];
            double r = 1 / Math.sqrt((dx * dx + dy * dy) / (A * A) + dz * dz / (B * B));
            if (k > 0) sum += Math.sqrt((r * dx - lx) * (r * dx - lx) + (r * dy - ly) * (r * dy - ly) + (r * dz - lz) * (r * dz - lz));
            lx = r * dx;
            ly = r * dy;
            lz = r * dz;
        }
        return sum;
    }

    static double dms(int d, int m, double s) {
        return Math.signum(d) * (Math.abs(d) + m / 60.0 + s / 3600);
    }

    static void distances() {
        System.out.println("== distances: the sphere and the ellipsoid");
        long t = MoonshotTest.utc(2026, 12, 21, 14, 0);
        double[] s = Eratosthenes.subsolar(t);
        double psi = Eratosthenes.angleDeg(40, -75, s[0], s[1]), sph = Eratosthenes.sphereKm(40, -75, s[0], s[1]);
        double geo = Eratosthenes.geodesic(40, -75, s[0], s[1])[0];
        check("worked example from 40°N 75°W: 75.795° round the Earth", Math.abs(psi - 75.795) < 0.01, f("%.3f°", psi));
        check("  8,428 km on the sphere", Math.abs(sph - 8428) < 2, f("%.1f km", sph));
        check("  8,405 km on WGS84", Math.abs(geo - 8405) < 3, f("%.1f km", geo));
        // Vincenty's (1975) own test line, as Geoscience Australia gives it: Flinders Peak to Buninyong
        double[] fb = Eratosthenes.geodesic(dms(-37, 57, 3.72030), dms(144, 25, 29.52440), dms(-37, 39, 10.15610), dms(143, 55, 35.38390));
        check("Flinders Peak to Buninyong: 54,972.271 m, setting off on 306°52'05.37\"", Math.abs(fb[0] * 1000 - 54972.271) < 0.01
                && Math.abs(fb[1] - (306 + 52 / 60.0 + 5.37 / 3600)) < 1 / 3600.0, f("%.3f m, %.6f°", fb[0] * 1000, fb[1]));
        double q = Eratosthenes.geodesic(0, 20, 90, 20)[0];
        check("a quarter meridian, the equator to the pole: 10,001.966 km", Math.abs(q - 10001.966) < 0.002, f("%.4f km", q));
        double eq = Eratosthenes.geodesic(0, 0, 0, 90)[0];
        check("a quarter of the equator: 10,018.754 km", Math.abs(eq - A * Math.PI / 2) < 1e-6, f("%.4f km", eq));
        // the shortest way against tiny chords along the great ellipse through the same two places (never shorter)
        double[][] pairs = {{39.0, -77.1, s[0], s[1]}, {51.5, -0.1, -20, 40}, {-33.9, 151.2, 10, 100}, {0.5, 10, -23, 80}, {64.1, -21.9, 23.4, -60}};
        double worst = 0, least = 1e9;
        for (double[] p : pairs) {
            double v = Eratosthenes.geodesic(p[0], p[1], p[2], p[3])[0], sum = ellipseArc(ecef(p[0], p[1]), ecef(p[2], p[3]), false);
            worst = Math.max(worst, sum - v);
            least = Math.min(least, sum - v);
        }
        check("Vincenty against tiny chords along the great ellipse (5 lines): within 0.3 km, never longer", worst < 0.3 && least > -0.001,
                f("chords minus Vincenty %.4f to %.4f km", least, worst));
        // the sphere's haversine against the angle between unit vectors
        Random rnd = new Random(7);
        double hw = 0, ratio = 0;
        for (int i = 0; i < 300; i++) {
            double la1 = rnd.nextDouble() * 140 - 70, lo1 = rnd.nextDouble() * 360 - 180, la2 = rnd.nextDouble() * 47 - 23.5, lo2 = rnd.nextDouble() * 360 - 180;
            double[] a = unit(new double[]{Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(lo1)), Math.cos(Math.toRadians(la1)) * Math.sin(Math.toRadians(lo1)),
                    Math.sin(Math.toRadians(la1))});
            double[] b = unit(new double[]{Math.cos(Math.toRadians(la2)) * Math.cos(Math.toRadians(lo2)), Math.cos(Math.toRadians(la2)) * Math.sin(Math.toRadians(lo2)),
                    Math.sin(Math.toRadians(la2))});
            double ang = Math.acos(Math.max(-1, Math.min(1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2])));
            double sk = Eratosthenes.sphereKm(la1, lo1, la2, lo2);
            hw = Math.max(hw, Math.abs(sk - Eratosthenes.MEAN_KM * ang));
            if (Math.toDegrees(ang) < 120 && Math.toDegrees(ang) > 1) {
                ratio = Math.max(ratio, Math.abs(Eratosthenes.geodesic(la1, lo1, la2, lo2)[0] / sk - 1));
            }
        }
        check("the sphere's haversine against the angle between the two verticals' vectors (300 pairs)", hw < 1e-6, f("worst %.2e km", hw));
        check("the ellipsoid and the sphere differ by under 0.6% (the research: at most 0.55%)", ratio < 0.006, f("worst %.3f%%", ratio * 100));
    }

    static void round() {
        System.out.println("== round the Earth: the great ellipse");
        double e = Eratosthenes.roundKm(0, 0, 0, 90), m = Eratosthenes.roundKm(10, 20, 50, 20);
        check("round the equator: 40,075.017 km", Math.abs(e - 40075.017) < 0.001, f("%.4f km", e));
        check("through the poles: 40,007.863 km", Math.abs(m - 40007.863) < 0.001, f("%.4f km", m));
        double[][] pairs = {{39.0, -77.1, -23.4, -30}, {51.5, -0.1, 10, 60}, {-33.9, 151.2, 23.4, 170}};
        for (double[] p : pairs) {
            double r = Eratosthenes.roundKm(p[0], p[1], p[2], p[3]), sum = ellipseArc(ecef(p[0], p[1]), ecef(p[2], p[3]), true);
            check(f("through %.1f, %.1f and %.1f, %.1f: tiny chords all the way round agree, and it's between the two", p[0], p[1], p[2], p[3]),
                    Math.abs(r - sum) < 0.01 && r > 40007.8 && r < 40075.1, f("%.3f against %.3f km", r, sum));
        }
    }

    // ------------------------------------------------------------------------------------------------

    /** The air's bending (arcminutes) at an apparent height, as measure() takes it off: three readings at one moment. */
    static double bent(double appDeg) {
        long t = MoonshotTest.utc(2026, 6, 21, 15, 0);
        List<Eratosthenes.Sample> s = new ArrayList<Eratosthenes.Sample>();
        for (int i = 0; i < 3; i++) s.add(new Eratosthenes.Sample(t, appDeg, true));
        return Eratosthenes.measure(s, 39.0, -77.1).refractionDeg * 60;
    }

    /** Comstock's refraction (arcminutes): 58.3" tan z - 0.067" tan^3 z, z the apparent zenith distance. */
    static double comstock(double appDeg) {
        double tz = Math.tan(Math.toRadians(90 - appDeg));
        return (58.3 * tz - 0.067 * tz * tz * tz) / 60;
    }

    static void refraction() {
        System.out.println("== refraction");
        double r20 = bent(20), r60 = bent(60);
        check("at 20° up: 2.65' (Comstock)", Math.abs(r20 - comstock(20)) < 0.05, f("%.3f' against %.3f'", r20, comstock(20)));
        check("at 60° up: 0.56'", Math.abs(r60 - comstock(60)) < 0.03, f("%.3f' against %.3f'", r60, comstock(60)));
        double r15 = bent(15), r45 = bent(45);
        check("the research's 3.6' at 15° and 1.0' at 45°", Math.abs(r15 - 3.6) < 0.1 && Math.abs(r45 - 1.0) < 0.1, f("%.2f', %.2f'", r15, r45));
        long t = MoonshotTest.utc(2026, 12, 21, 15, 0);
        double app = Eratosthenes.apparentAltDeg(39.0, -77.1, t), tru = Eratosthenes.sunAltDeg(39.0, -77.1, t);
        check("the almanac's apparent height less the bending is its true height", Math.abs(app - bent(app) / 60 - tru) < 1e-6,
                f("%.4f° seen, %.4f° true", app, tru));
    }

    // ------------------------------------------------------------------------------------------------

    /** Places and moments with the Sun 15° to 80° up: {lat, lon, utcMs}. */
    static List<double[]> setups() {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] p : PLACES) {
            for (long season : SEASONS) {
                long day = season - season % 86400000L;
                for (int h = 0; h < 24; h++) {
                    long t = day + h * 3600000L + 17 * 60000L;
                    double alt = Eratosthenes.sunAltDeg(p[0], p[1], t);
                    if (alt >= 15 && alt <= 80) out.add(new double[]{p[0], p[1], t});
                }
            }
        }
        return out;
    }

    /** Readings, {@code each} upright then {@code each} upside down (or all upright), 2 s apart: the almanac's apparent height, the camera's tilt, a bias and jitter. */
    static List<Eratosthenes.Sample> readings(double[] at, int each, boolean both, double tilt, double bias, double jitter, Random rnd) {
        List<Eratosthenes.Sample> s = new ArrayList<Eratosthenes.Sample>();
        int n = both ? 2 * each : each;
        for (int i = 0; i < n; i++) {
            boolean up = i < each;
            long t = (long) at[2] + i * 2000L;
            double seen = Eratosthenes.apparentAltDeg(at[0], at[1], t) + (up ? tilt : -tilt) + bias + (rnd == null ? 0 : jitter * rnd.nextGaussian());
            s.add(new Eratosthenes.Sample(t, seen, up));
        }
        return s;
    }

    static void perfect(List<double[]> setups) {
        System.out.println("== a perfect measurement (" + setups.size() + " places and times, the camera tilted 0.4° in the phone)");
        double worstMean = 0, worstRound = 0, worstTilt = 0, worstAngle = 0, geoLo = 1e9, geoHi = 0;
        for (double[] at : setups) {
            Eratosthenes.Result r = Eratosthenes.measure(readings(at, 10, true, 0.4, 0, 0, null), at[0], at[1]);
            if (!r.ok) {
                check(f("a measurement at %.1f, %.1f", at[0], at[1]), false, r.why);
                continue;
            }
            worstMean = Math.max(worstMean, Math.abs(r.circumferenceKm / Eratosthenes.ROUND_KM - 1));
            worstRound = Math.max(worstRound, Math.abs(r.circumferenceKm / r.roundKm - 1));
            worstTilt = Math.max(worstTilt, Math.abs(r.tiltDeg - 0.4));
            worstAngle = Math.max(worstAngle, Math.abs(r.thetaDeg - r.psiDeg));
            double g = 360 * r.geodesicKm / r.thetaDeg;
            geoLo = Math.min(geoLo, g);
            geoHi = Math.max(geoHi, g);
        }
        check("the circumference: 40,030 km, the mean sphere's, within 0.01%", worstMean < 1e-4, f("worst %.4f%%", worstMean * 100));
        check("within 0.5% of the real way round in that direction (the great ellipse)", worstRound < 0.005, f("worst %.3f%%", worstRound * 100));
        check("the measured angle from straight up is the almanac's angle round the Earth", worstAngle < 0.003, f("worst %.4f°", worstAngle));
        check("the camera's 0.4° tilt found and taken out", worstTilt < 1e-3, f("worst %.5f°", worstTilt));
        check("with the WGS84 distance instead, 2π times the curve's radius: 39,807 to 40,210 km", geoLo > 39790 && geoHi < 40220,
                f("%.0f to %.0f km", geoLo, geoHi));
        double[] alex = {31.2, 29.9, MoonshotTest.utc(2026, 6, 21, 10, 0)};
        Eratosthenes.Result a = Eratosthenes.measure(readings(alex, 10, true, 0.4, 0, 0, null), alex[0], alex[1]);
        check("Alexandria at midsummer noon, Eratosthenes's own: the Sun about 7.8° from overhead", a.ok && Math.abs(a.thetaDeg - 7.8) < 0.2,
                f("%.2f°, %s km, nearly overhead %s", a.thetaDeg, Math.round(a.circumferenceKm), a.nearlyOverhead));
    }

    static void noisy(List<double[]> setups) {
        System.out.println("== noisy measurements");
        Random rnd = new Random(39);
        int trials = 400;
        for (int way = 0; way < 2; way++) {
            boolean both = way == 0;
            int in1 = 0, in2 = 0, tiltOk = 0;
            for (int k = 0; k < trials; k++) {
                double[] at = setups.get(rnd.nextInt(setups.size()));
                double tilt = both ? rnd.nextDouble() - 0.5 : 0;
                // the sensor's own error, the same for every reading of a go: 0.2° both ways up, 0.3° one way (the camera's tilt in it)
                double bias = rnd.nextGaussian() * (both ? 0.2 : 0.3);
                Eratosthenes.Result r = Eratosthenes.measure(readings(at, both ? 10 : 20, both, tilt, bias, 0.3, rnd), at[0], at[1]);
                double err = Math.abs(r.circumferenceKm - Eratosthenes.ROUND_KM);
                if (err <= r.uncertaintyKm) in1++;
                if (err <= 2 * r.uncertaintyKm) in2++;
                if (both && Math.abs(r.tiltDeg - tilt) < 0.2) tiltOk++;
            }
            String how = both ? "10 upright and 10 upside down, the camera tilted up to 0.5°" : "20 one way up";
            check(how + ": the stated uncertainty covers the error in about 2 of 3 goes", in1 >= 0.58 * trials && in1 <= 0.8 * trials,
                    f("%d of %d", in1, trials));
            check("  and twice it in 9 of 10 or more", in2 >= 0.9 * trials, f("%d of %d", in2, trials));
            if (both) check("  the camera's tilt found within 0.2°", tiltOk >= 0.95 * trials, f("%d of %d", tiltOk, trials));
        }
        double[] at = {39.0, -77.1, MoonshotTest.utc(2026, 12, 21, 16, 0)};
        List<Eratosthenes.Sample> s = readings(at, 20, false, 0, 0, 0.2, new Random(5));
        for (int i = 3; i < 18; i += 6) s.set(i, new Eratosthenes.Sample(s.get(i).utcMs, s.get(i).seenAltDeg + 5, true));
        Eratosthenes.Result r = Eratosthenes.measure(s, at[0], at[1]);
        check("three readings 5° off (a cloud taken for the Sun) are dropped", r.ok && r.dropped == 3 && Math.abs(r.percentOff) < 1,
                f("dropped %d, %.2f%% off", r.dropped, r.percentOff));
        List<Eratosthenes.Sample> two = readings(at, 2, false, 0, 0, 0, null);
        Eratosthenes.Result few = Eratosthenes.measure(two, at[0], at[1]), none = Eratosthenes.measure(new ArrayList<Eratosthenes.Sample>(), at[0], at[1]);
        check("two readings aren't enough, and none says so", !few.ok && few.why.contains("2 good readings") && !none.ok && !none.why.isEmpty(),
                few.why);
        double[] night = {39.0, -77.1, MoonshotTest.utc(2026, 12, 21, 4, 0)};
        Eratosthenes.Result dark = Eratosthenes.measure(readings(night, 5, false, 0, 0, 0, null), night[0], night[1]);
        check("the Sun below the horizon: no answer", !dark.ok && dark.why.contains("below the horizon"), dark.why);
        Eratosthenes.Result one = Eratosthenes.measure(readings(at, 10, false, 0, 0, 0, null), at[0], at[1]);
        Eratosthenes.Result two2 = Eratosthenes.measure(readings(at, 5, true, 0, 0, 0, null), at[0], at[1]);
        check("one way up: the tilt unknown and the uncertainty bigger than both ways'", Double.isNaN(one.tiltDeg) && one.uncertaintyKm > two2.uncertaintyKm,
                f("%.0f km against %.0f km", one.uncertaintyKm, two2.uncertaintyKm));
    }

    // ------------------------------------------------------------------------------------------------

    static void advice() {
        System.out.println("== when to try");
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        Eratosthenes.Advice j = Eratosthenes.advice(39.0, -77.1, MoonshotTest.utc(2026, 6, 21, 16, 0), ny);
        boolean order = j.amFrom > 0 && j.amFrom < j.amTo && j.amTo < j.noonMs && j.noonMs < j.pmFrom && j.pmFrom < j.pmTo;
        double a0 = Eratosthenes.sunAltDeg(39.0, -77.1, j.amFrom), a1 = Eratosthenes.sunAltDeg(39.0, -77.1, j.amTo);
        check("June in Maryland: a morning and an afternoon spell, the Sun 15° to 35° up", order && !j.allDay && Math.abs(a0 - 15) < 0.3 && Math.abs(a1 - 35) < 0.3,
                Eratosthenes.adviceWords(j, ny));
        check("  0.4% at best against 1.6% or more at noon", Math.abs(j.bestPct - 0.4) < 0.01 && j.noonPct > 1.6, f("%.2f%%, %.2f%%", j.bestPct, j.noonPct));
        Eratosthenes.Advice d = Eratosthenes.advice(39.0, -77.1, MoonshotTest.utc(2026, 12, 21, 16, 0), ny);
        check("December: the Sun never over 35°, any time it's over 15° is good", d.allDay && d.amFrom > 0 && d.pmTo > d.amFrom
                && Eratosthenes.adviceWords(d, ny).startsWith("Any time"), Eratosthenes.adviceWords(d, ny));
        Eratosthenes.Advice n = Eratosthenes.advice(65.0, 25.5, MoonshotTest.utc(2026, 12, 21, 10, 0), TimeZone.getTimeZone("Europe/Helsinki"));
        check("Finland at midwinter: too low all day", n.noonAlt < 15 && n.amFrom == 0 && Eratosthenes.adviceWords(n, ny).contains("too low"),
                Eratosthenes.adviceWords(n, ny));
    }

    static void places() {
        System.out.println("== what's under the Sun");
        Object[][] cases = {{-22.0, -30.0, "the South Atlantic"}, {-23.44, -30.47, "the South Atlantic"}, {5.0, -160.0, "the North Pacific"},
                {-15.0, -120.0, "the South Pacific"}, {-10.0, 80.0, "the Indian Ocean"}, {10.0, 20.0, "Africa"}, {-10.0, -55.0, "South America"},
                {-20.0, 135.0, "Australia"}, {20.0, 78.0, "India"}, {20.0, 100.0, "Asia"}, {15.0, -75.0, "the Caribbean Sea"},
                {23.0, -90.0, "the Gulf of Mexico"}, {20.0, 38.5, "the Red Sea"}, {19.6, -155.5, "Hawaii"}, {0.5, 114.0, "Borneo"},
                {-5.0, 140.0, "New Guinea"}, {22.0, -79.5, "Cuba"}, {-20.0, 46.5, "Madagascar"}, {15.0, 115.0, "the South China Sea"},
                {-18.0, 155.0, "the Coral Sea"}, {3.0, 3.0, "the Gulf of Guinea"}, {15.0, 65.0, "the Arabian Sea"}, {15.0, 88.0, "the Bay of Bengal"},
                {-5.0, 12.0, "the coast of Africa"}, {20.0, -100.0, "Mexico"}, {12.0, -85.5, "Central America"}};
        int ok = 0;
        StringBuilder bad = new StringBuilder();
        for (Object[] c : cases) {
            String p = Eratosthenes.place((Double) c[0], (Double) c[1]);
            boolean hit = ((String) c[2]).startsWith("the ") ? p.equals(c[2]) : p.equals(c[2]) || p.equals("the coast of " + c[2]);
            if (hit) ok++;
            else bad.append(f("%.1f, %.1f: %s (want %s); ", c[0], c[1], p, c[2]));
        }
        check(f("oceans, seas, continents and islands named (%d places)", cases.length), ok == cases.length, bad.toString());
    }

    // ------------------------------------------------------------------------------------------------

    static void words(File out) throws Exception {
        System.out.println("== the words");
        StringBuilder all = new StringBuilder();
        // 9:30 in the morning in Maryland at midwinter: the Sun over the South Atlantic, as in the research's worked example
        double[] at = {39.0, -77.1, MoonshotTest.utc(2026, 12, 21, 14, 30)};
        Eratosthenes.Result r = Eratosthenes.measure(readings(at, 10, true, 0.3, 0.15, 0.1, new Random(3)), at[0], at[1]);
        String w = Eratosthenes.words(r);
        System.out.println("    " + w);
        check("the measurement in words: the Sun's height, the almanac's, where it's overhead, how far, the answer and how far off",
                w.startsWith(f("The Sun is %.1f° up (the almanac says %.1f°).", r.trueAltDeg, r.almanacAltDeg)) && w.contains("straight overhead at 23.4°S")
                        && w.contains("in the South Atlantic") && w.contains("km from you: that's") && w.contains("° round the Earth. So the Earth is")
                        && w.contains("give or take") && w.contains("The real answer: about 40,000 km.") && w.contains("% off"), "");
        all.append(w).append('\n');
        String c = Eratosthenes.checkWords(r);
        System.out.println("    " + c);
        check("how it went: the camera's tilt and the almanac", c.contains("upside down") && c.contains("tilted in the phone") && c.contains("almanac"), "");
        all.append(c).append('\n');
        String e = Eratosthenes.eratosthenesWords();
        check("Eratosthenes's answer: 250,000 stadia, 39,000 to 46,000 km", e.contains("250,000 stadia") && e.contains("39,000") && e.contains("46,000"), e);
        all.append(e).append('\n');
        boolean story = Eratosthenes.HISTORY.size() >= 5;
        String h = String.valueOf(Eratosthenes.HISTORY);
        check("the story: Syene, a fiftieth of a circle, 5,000 stadia, Cleomedes, the bematists, 252,000", story && h.contains("Syene") && h.contains("7.2°")
                && h.contains("5,000 stadia") && h.contains("Cleomedes") && h.contains("bematists") && h.contains("252,000"), Eratosthenes.HISTORY.size() + " sentences");
        for (String s : Eratosthenes.HISTORY) all.append(s).append('\n');
        double[] low = {39.0, -77.1, MoonshotTest.utc(2026, 12, 21, 13, 50)};
        Eratosthenes.Result lr = Eratosthenes.measure(readings(low, 5, true, 0, 0, 0, null), low[0], low[1]);
        check("a Sun under 15°: said to be rough", lr.ok && lr.tooLow && Eratosthenes.words(lr).startsWith("The Sun is low, under 15°"), Eratosthenes.words(lr));
        all.append(Eratosthenes.words(lr)).append('\n');
        double[] top = {1.35, 103.8, MoonshotTest.utc(2026, 3, 20, 5, 10)};
        Eratosthenes.Result tr = Eratosthenes.measure(readings(top, 5, true, 0, 0, 0, null), top[0], top[1]);
        check("Singapore at noon in March: nearly overhead, said to be rough", tr.ok && tr.nearlyOverhead && Eratosthenes.words(tr).contains("nearly overhead"),
                f("%.1f° from overhead", tr.thetaDeg));
        all.append(Eratosthenes.words(tr)).append('\n');
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        all.append(Eratosthenes.adviceWords(Eratosthenes.advice(39.0, -77.1, MoonshotTest.utc(2026, 6, 21, 16, 0), ny), ny)).append('\n');
        String text = all.toString();
        check("no long dashes in anything the screen shows", !text.contains("—") && !text.contains("–"), "");
        Writer wr = new OutputStreamWriter(new FileOutputStream(new File(out, "words.txt")), "UTF-8");
        wr.write(text);
        wr.close();
    }
}
