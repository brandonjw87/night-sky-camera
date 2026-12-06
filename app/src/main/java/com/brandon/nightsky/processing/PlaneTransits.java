package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Planes across the Moon and the Sun (3.10, the Plane Transit Hunter): when an airliner is due in front of the disk,
 * and where to stand to see it. It is the eclipse method the Transit Hunter uses for the space stations
 * ({@link TransitFinder}), worked in the observer's own east-north-up frame, where a plane a few kilometres up and a few
 * tens of kilometres away is placed to a metre (the WGS84 ellipsoid's Earth-fixed coordinates, as {@link Planes#look}).
 * <p>
 * The line from the body's centre through the plane, carried on to the ground at the observer's height, marks the one
 * place from which the plane is in front of the body's middle at that moment: for a plane at (e, n, u) metres from here
 * and the body at azimuth A and height h′, G = (e − u·cot h′·sin A, n − u·cot h′·cos A), the plane D = u / sin h′ away.
 * As the plane flies, G draws the strip's centre line: in level flight it runs parallel to the plane's track, H·cot h′
 * from it on the side away from the body (27 km for a plane 10 km up with the Moon 20° high, 6 km at 60°), at the
 * plane's ground speed; a climbing or descending plane's line turns, its vertical speed w adding −w·cot h′ along A.
 * <p>
 * The air bends the body's light up by R(h) (Sæmundsson's formula), but the plane's by only the share of it made by the
 * air between the plane and us. In an air whose density falls by e every 8.4 km, that share is
 * f(H) = 1 − (8.4 km / H)(1 − e^(−H / 8.4 km)): 6% for a plane 1 km up, 42% at 10 km (as Deliaz found, 6/17/43%). So the
 * plane must sit (1 − f)·R higher than the body's true height to be on its middle: h′ = h + (1 − f(H))·R(h). At 20° up
 * that is a tenth of the Moon's radius, at 10° a fifth.
 * <p>
 * Seen from the plane the disk is a cone of the body's angular radius ρ, which meets the ground in an ellipse round G:
 * D·tan ρ across the azimuth and D·tan ρ / sin h′ along it. The strip is that ellipse swept along the line, so its
 * half-width is how far the ellipse reaches across the line: D·tan ρ·√(sin²ψ / sin²h′ + cos²ψ), ψ the angle between the
 * line and the azimuth. A plane 10 km up crossing a Moon 40° high sideways draws a strip 220 m wide and crosses the
 * disk's middle in 0.6 s, its silhouette 30 pixels across on the 5x.
 * <p>
 * How sure: each plane sends how good its position and speed are (NACp and NACv, the navigation accuracy categories),
 * the networks' positions come about 0.7 s late (learned from the catches), and a velocity error grows with time, so
 * the prediction has an error in time (σ_t), an error across the line (σ_line), a chance of a transit where you stand,
 * and a window to trust: 90 s ahead for a plane cruising level, 60 s for one climbing or descending, 30 s for one low
 * down or turning (a turn nobody foresaw puts a plane 220 m off its line in 10 s).
 */
public final class PlaneTransits {
    private PlaneTransits() {}

    /** What is crossed (as {@link TransitFinder}'s). */
    public static final int MOON = TransitFinder.MOON, SUN = TransitFinder.SUN;
    /** The air's scale height (km), for the plane's share of the refraction. */
    public static final double SCALE_KM = 8.4;
    /** How far ahead planes are followed (s), the first look's step (s), the refinement's tolerance (ms). */
    public static final double AHEAD_S = 300, STEP_S = 1, TOL_MS = 10;
    /** Planes heard longer ago than this are left out (s): a fix a minute old is kilometres off. */
    public static final double MAX_FIX_S = 20;
    /** How late the networks' positions are, to start from (s), the most a learned lag may be, and the catches it's learned from. */
    public static final double LAG_S = 0.7, MAX_LAG_S = 3;
    public static final int LAG_KEEP = 5;
    /** The body at least this high (degrees): lower, the strips are tens of km off and the air smears the plane. */
    public static final double MIN_ALT = 8;
    /** Centre lines kept when they pass within this of here (km): further, it's a drive, not a walk. */
    public static final double NEAR_KM = 5;
    /** A walk's pace (m/s), and the time to spare at its end (s). */
    public static final double WALK_MS = 1.2, SPARE_S = 30;
    /** How far ahead a prediction is trusted (s): cruising level, climbing or descending, low down or turning. */
    public static final double TRUST_LEVEL_S = 90, TRUST_CLIMB_S = 60, TRUST_LOW_S = 30;
    /** Level: a vertical speed under this (feet a minute); steady: turning slower than this (degrees a second); low: under this (m). */
    public static final double LEVEL_FPM = 300, STEADY_DEG_S = 0.2, LOW_M = 3000;
    /** The timing's own error (s, 1σ): what's left of the networks' lag once it's learned, and the clocks. */
    public static final double SIGMA_T0 = 0.7;
    /** The burst: at least this long either side of the moment (s), its frame rate, and the most frames it may take. */
    public static final double BURST_LEAD_S = 4;
    public static final int BURST_FPS = 30, BURST_MAX = 450;

    // ------------------------------------------------------------------------------------------------
    // the geometry (TL;DR 1 and 2 of the research notes), each piece on its own for the tests

    /**
     * The share of the body's refraction a plane {@code heightM} above us gets: the air below it over all the air, in an
     * exponential air {@link #SCALE_KM} high. 0 on the ground, 0.42 at 10 km, 1 far above.
     */
    public static double share(double heightM) {
        double x = Math.max(1, heightM) / (SCALE_KM * 1000);
        return x < 1e-4 ? x / 2 : 1 - (1 - Math.exp(-x)) / x;
    }

    /**
     * How much higher than the body's true height {@code hDeg} a plane {@code heightM} up must be to sit on its middle
     * (degrees): the refraction the body gets and the plane doesn't, (1 − f(H))·R(h).
     */
    public static double liftDeg(double hDeg, double heightM) {
        return (1 - share(heightM)) * Refraction.saemundsson(hDeg) / 60;
    }

    /**
     * The centre-line point at the observer's height for a plane at (e, n, u) metres and the body at height
     * {@code hPrimeDeg} (with the lift) and azimuth {@code azDeg}: {east, north (m), the plane's distance from there (m)}.
     */
    public static double[] ground(double e, double n, double u, double hPrimeDeg, double azDeg) {
        double h = Math.toRadians(hPrimeDeg), a = Math.toRadians(azDeg);
        double cot = Math.cos(h) / Math.sin(h);
        return new double[]{e - u * cot * Math.sin(a), n - u * cot * Math.cos(a), u / Math.sin(h)};
    }

    /** The strip's half-width (m): the ellipse's reach across a line at {@code psiDeg} to the azimuth, the plane {@code rangeM} away. */
    public static double halfWidth(double rangeM, double rhoRad, double psiDeg, double hPrimeDeg) {
        double s = Math.sin(Math.toRadians(psiDeg)), c = Math.cos(Math.toRadians(psiDeg)), sh = Math.sin(Math.toRadians(hPrimeDeg));
        return rangeM * Math.tan(rhoRad) * Math.sqrt(s * s / (sh * sh) + c * c);
    }

    /** A level plane's speed across the sky (radians a second): flying at {@code speedMs}, its track at {@code psiDeg} to the azimuth. */
    public static double rate(double speedMs, double psiDeg, double hPrimeDeg, double rangeM) {
        double c = Math.cos(Math.toRadians(psiDeg)) * Math.cos(Math.toRadians(hPrimeDeg));
        return speedMs * Math.sqrt(Math.max(0, 1 - c * c)) / rangeM;
    }

    /**
     * A plane's size seen side-on to the line of sight (m): a span lies across the track, so it is foreshortened by
     * √(1 − cos²h·sin²ψ); a length lies along it, √(1 − cos²h·cos²ψ) ({@code alongTrack}).
     */
    public static double projected(double sizeM, double hPrimeDeg, double psiTrackDeg, boolean alongTrack) {
        double ch = Math.cos(Math.toRadians(hPrimeDeg)), t = alongTrack ? Math.cos(Math.toRadians(psiTrackDeg)) : Math.sin(Math.toRadians(psiTrackDeg));
        return sizeM * Math.sqrt(Math.max(0, 1 - ch * ch * t * t));
    }

    /**
     * How wide a plane's wings look across its motion on the sky (m, side-on): s·sin h / √(1 − cos²h·cos²ψ). The span
     * projected on the sky leans along the motion when the plane flies at a slant to the line of sight; across the
     * motion is what sets the strip's touching edge and what the silhouette finder measures. Square-on (ψ 90°) it's
     * s·sin h, flying straight at the body (ψ 0°) all of s.
     */
    public static double across(double spanM, double hPrimeDeg, double psiTrackDeg) {
        double ch = Math.cos(Math.toRadians(hPrimeDeg)), cp = Math.cos(Math.toRadians(psiTrackDeg));
        return spanM * Math.sin(Math.toRadians(hPrimeDeg)) / Math.sqrt(Math.max(1e-12, 1 - ch * ch * cp * cp));
    }

    /**
     * The approach's line (the research notes' "approach line"): a plane on a steady glide slope of {@code slopeDeg}
     * comes down to the runway's threshold, so its centre-line points run on a straight ray from the threshold, the way
     * c − tan(slope)·cot h′·Â (c pointing out along the approach, Â the body's azimuth): {east, north}, a unit vector.
     * Every arrival on that runway uses it: a park on it sees a transit with each one.
     */
    public static double[] approachRay(double outAzDeg, double hPrimeDeg, double azDeg, double slopeDeg) {
        double k = Math.tan(Math.toRadians(slopeDeg)) / Math.tan(Math.toRadians(hPrimeDeg));
        double x = Math.sin(Math.toRadians(outAzDeg)) - k * Math.sin(Math.toRadians(azDeg));
        double y = Math.cos(Math.toRadians(outAzDeg)) - k * Math.cos(Math.toRadians(azDeg));
        double n = Math.hypot(x, y);
        return new double[]{x / n, y / n};
    }

    /** A plane's wingspan and length (m): its type's, else what its category usually is, else an airliner's (a Boeing 737's). */
    public static double[] size(Planes.Plane p) {
        Planes.Type k = p.kind();
        if (k != null && k.spanM > 0) return new double[]{k.spanM, k.lengthM > 0 ? k.lengthM : k.spanM};
        String c = p.category;
        if ("A1".equals(c)) return new double[]{11, 8.5};
        if ("A2".equals(c)) return new double[]{17, 17};
        if ("A4".equals(c)) return new double[]{38, 47};
        if ("A5".equals(c)) return new double[]{60, 64};
        if ("A7".equals(c)) return new double[]{12, 14};
        return new double[]{35.8, 39.5};
    }

    // ------------------------------------------------------------------------------------------------
    // how sure (TL;DR 4)

    /** How far off a plane's position may be (m, 1σ): 15 m with NACp 9 or better, 50 m with 8, 250 m from MLAT or with no NACp. */
    public static double sigmaPos(Planes.Plane p) {
        if (p.mlat() || p.nacP < 0) return 250;
        return p.nacP >= 9 ? 15 : p.nacP == 8 ? 50 : 250;
    }

    /** How far off its speed may be (m/s, 1σ): 1.5 with NACv 2 or better, else 5. */
    public static double sigmaVel(Planes.Plane p) {
        return p.nacV >= 2 ? 1.5 : 5;
    }

    /**
     * How far off its height may be {@code aheadS} seconds on (m, 1σ): 15 m for a GPS height, 150 m for a barometric
     * one only, and the vertical speed's error growing with time, 1 m/s level, 4 m/s climbing or descending (added in
     * quadrature: they are separate errors).
     */
    public static double sigmaHeight(Planes.Plane p, double aheadS) {
        double base = Double.isNaN(p.altGeomFt) ? 150 : 15, grow = level(p) ? 1 : 4;
        return Math.sqrt(base * base + grow * aheadS * grow * aheadS);
    }

    /** The time's error (s, 1σ): √(0.7² + (σ_v·τ / V)²). */
    public static double sigmaTime(double sigmaV, double aheadS, double speedMs) {
        double a = sigmaV * aheadS / Math.max(1, speedMs);
        return Math.sqrt(SIGMA_T0 * SIGMA_T0 + a * a);
    }

    /**
     * The line's error across it (m, 1σ): √(σ_p² + (σ_v·τ)² + (σ_z·cot h′·sin ψ)²): the position's, the speed's grown over
     * τ seconds, and the height's, which moves the line along the azimuth (by cot h′ for each metre), across it by sin ψ.
     */
    public static double sigmaLine(double sigmaP, double sigmaV, double sigmaZ, double aheadS, double hPrimeDeg, double psiLineDeg) {
        double z = sigmaZ / Math.tan(Math.toRadians(hPrimeDeg)) * Math.sin(Math.toRadians(psiLineDeg)), v = sigmaV * aheadS;
        return Math.sqrt(sigmaP * sigmaP + v * v + z * z);
    }

    /** The chance the plane's middle crosses the disk from {@code dM} off the line: Φ((w½ − d)/σ) − Φ((−w½ − d)/σ). */
    public static double chance(double halfWidthM, double dM, double sigmaM) {
        double s = Math.max(1e-6, sigmaM);
        return Math.max(0, Math.min(1, phi((halfWidthM - dM) / s) - phi((-halfWidthM - dM) / s)));
    }

    /** The normal distribution's cumulative share (to 1e-7: Numerical Recipes' erfc). */
    public static double phi(double x) {
        double z = Math.abs(x) / Math.sqrt(2), t = 1 / (1 + 0.5 * z);
        double erfc = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806 + t * (0.27886807
                + t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))));
        return x >= 0 ? 1 - erfc / 2 : erfc / 2;
    }

    /** Flying level: climbing or descending slower than {@link #LEVEL_FPM}. */
    static boolean level(Planes.Plane p) {
        return Math.abs(p.rateFpm) < LEVEL_FPM;
    }

    /**
     * How far ahead a plane's prediction is trusted (s): {@link #TRUST_LOW_S} low down or turning (a turn's error grows
     * with the square of the time), {@link #TRUST_CLIMB_S} climbing or descending (where it levels off isn't sent by all),
     * else {@link #TRUST_LEVEL_S}.
     */
    public static double trustS(Planes.Plane p, double heightM, double turnDegS) {
        if (heightM < LOW_M || Math.abs(turnDegS) >= STEADY_DEG_S) return TRUST_LOW_S;
        if (!level(p)) return TRUST_CLIMB_S;
        return TRUST_LEVEL_S;
    }

    /**
     * The networks' lag learned from the catches (s): the median of the last {@link #LAG_KEEP} (each how much earlier
     * the plane crossed than its raw prediction said), {@link #LAG_S} before there are any.
     */
    public static double lag(List<Double> early) {
        if (early == null || early.isEmpty()) return LAG_S;
        int n = Math.min(LAG_KEEP, early.size());
        double[] v = new double[n];
        for (int i = 0; i < n; i++) v[i] = early.get(early.size() - n + i);
        Arrays.sort(v);
        double m = n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2;
        return Math.max(0, Math.min(MAX_LAG_S, m));
    }

    /**
     * A plane's turn (degrees a second): the rate it sends, else from two fixes of it, {@code before} and {@code now},
     * 2 to 30 s apart (the networks seldom pass the turn rate on); 0 if neither says.
     */
    public static double turnRate(Planes.Plane before, Planes.Plane now) {
        if (now != null && !Double.isNaN(now.trackRate)) return now.trackRate;
        if (before == null || now == null || Double.isNaN(before.trackDeg) || Double.isNaN(now.trackDeg)) return 0;
        double dt = (now.atMs - before.atMs) / 1000.0;
        if (dt < 2 || dt > 30) return 0;
        return MoonGeo.norm180(now.trackDeg - before.trackDeg) / dt;
    }

    // ------------------------------------------------------------------------------------------------
    // carrying a plane on (TL;DR 3.2)

    /**
     * Where a plane is {@code tS} seconds after its fix was true (negative: before it): {latitude, longitude (degrees),
     * height (m over the ellipsoid)}, carried along its track at its ground speed, turning at {@code turnDegS} (on an
     * arc), climbing at its rate. The ellipsoid's own radii there turn metres into degrees, so a plane carried five
     * minutes on is where a navigator would put it, to a few metres.
     */
    public static double[] carry(Planes.Plane p, double tS, double turnDegS) {
        double h0 = p.altM(), v = p.gsKt * Planes.KT, th0 = Math.toRadians(p.trackDeg), w = Math.toRadians(turnDegS);
        double east, north;
        if (Math.abs(w * tS) < 1e-7) {
            east = v * tS * Math.sin(th0);
            north = v * tS * Math.cos(th0);
        } else {
            double th = th0 + w * tS;
            east = v / w * (Math.cos(th0) - Math.cos(th));
            north = v / w * (Math.sin(th) - Math.sin(th0));
        }
        double h = h0 + p.rateFpm * Planes.FT / 60 * tS, hm = (h0 + h) / 2;
        double a = Astro.EARTH_RADIUS_KM * 1000, f = Astro.EARTH_FLATTENING, e2 = f * (2 - f);
        double lat0 = Math.toRadians(p.lat), latMid = lat0 + 0.5 * north / (a + hm);
        double s = Math.sin(latMid), q = 1 - e2 * s * s;
        double M = a * (1 - e2) / (q * Math.sqrt(q)), N = a / Math.sqrt(q);
        double lat = lat0 + north / (M + hm);
        double lon = Math.toRadians(p.lon) + east / ((N + hm) * Math.cos((lat0 + lat) / 2));
        return new double[]{Math.toDegrees(lat), Math.toDegrees(lon), h};
    }

    /** A place's Earth-fixed coordinates (km) as {latitude, longitude (degrees), height (m over the ellipsoid)}. */
    public static double[] geodetic(double[] ecefKm) {
        double[] ll = TransitFinder.geodetic(ecefKm[0], ecefKm[1], ecefKm[2]);
        double lat = Math.toRadians(ll[0]), f = Astro.EARTH_FLATTENING, e2 = f * (2 - f);
        double s = Math.sin(lat), N = Astro.EARTH_RADIUS_KM / Math.sqrt(1 - e2 * s * s);
        double p = Math.hypot(ecefKm[0], ecefKm[1]);
        double hKm = Math.abs(Math.cos(lat)) > 1e-6 ? p / Math.cos(lat) - N : Math.abs(ecefKm[2]) / Math.abs(s) - N * (1 - e2);
        return new double[]{ll[0], ll[1], hKm * 1000};
    }

    /** The observer's frame: their Earth-fixed place (km) and the turn to east-north-up. */
    public static final class Here {
        public final double latDeg, lonDeg, hM;
        final double[] obs, toEnu;

        public Here(double latDeg, double lonDeg, double hM) {
            this.latDeg = latDeg;
            this.lonDeg = lonDeg;
            this.hM = Double.isNaN(hM) ? 0 : hM;
            double la = Math.toRadians(latDeg), lo = Math.toRadians(lonDeg);
            obs = Astro.observerEcef(la, lo, this.hM / 1000);
            toEnu = Astro.ecefToEnu(la, lo);
        }

        /** A place {latitude, longitude, height (m)} as {east, north, up} metres from here. */
        public double[] enu(double[] llh) {
            double[] q = Astro.observerEcef(Math.toRadians(llh[0]), Math.toRadians(llh[1]), llh[2] / 1000), out = new double[3];
            Rot.apply(toEnu, q[0] - obs[0], q[1] - obs[1], q[2] - obs[2], out);
            out[0] *= 1000;
            out[1] *= 1000;
            out[2] *= 1000;
            return out;
        }

        /** A point {east, north, up} metres from here as {latitude, longitude, height (m)}. */
        public double[] place(double e, double n, double u) {
            double[] back = Rot.transpose(toEnu), d = new double[3];
            Rot.apply(back, e / 1000, n / 1000, u / 1000, d);
            return geodetic(new double[]{obs[0] + d[0], obs[1] + d[1], obs[2] + d[2]});
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the body over the next minutes

    /**
     * The body from here over the next minutes, shared by every plane: its true direction (no refraction: {@link MoonGeo}'s
     * or {@link SunGeo}'s topocentric place) and radius at knots ten seconds apart, in between on the straight line (a
     * thousandth of an arcsecond off over ten seconds).
     */
    public static final class Sky {
        public final int body;
        public final Here here;
        final long from;
        final double[][] dir;
        final double[] rho, q;
        /** How much of the Moon is lit (1 for the Sun), and the Sun's height here (degrees), at the start. */
        public final double illum, sunAlt;
        static final long KNOT_MS = 10_000L;

        public Sky(int body, Here here, long fromMs, double spanS) {
            this.body = body;
            this.here = here;
            from = fromMs - KNOT_MS;
            int n = (int) Math.ceil(spanS * 1000 / KNOT_MS) + 4;
            dir = new double[n][];
            rho = new double[n];
            q = new double[n];
            double il = 1;
            for (int k = 0; k < n; k++) {
                long t = from + k * KNOT_MS;
                double alt, az;
                if (body == SUN) {
                    SunGeo.View v = SunGeo.view(t, here.latDeg, here.lonDeg);
                    alt = v.alt;
                    az = v.az;
                    rho[k] = Math.toRadians(v.radius);
                    q[k] = v.q;
                } else {
                    MoonGeo.View v = MoonGeo.view(t, here.latDeg, here.lonDeg);
                    alt = v.alt;
                    az = v.az;
                    rho[k] = Math.toRadians(v.radius);
                    q[k] = v.q;
                    if (k == 1) il = v.illum;
                }
                double ca = Math.cos(Math.toRadians(alt));
                dir[k] = new double[]{ca * Math.sin(Math.toRadians(az)), ca * Math.cos(Math.toRadians(az)), Math.sin(Math.toRadians(alt))};
            }
            illum = il;
            sunAlt = SunGeo.view(fromMs, here.latDeg, here.lonDeg).alt;
        }

        /** The body's true direction at {@code tMs} into {@code out} (a unit vector east, north, up); its angular radius (radians). */
        public double at(double tMs, double[] out) {
            int k = Math.max(0, Math.min(dir.length - 2, (int) Math.floor((tMs - from) / KNOT_MS)));
            double f = (tMs - (from + k * (double) KNOT_MS)) / KNOT_MS;
            double[] a = dir[k], b = dir[k + 1];
            double x = a[0] + f * (b[0] - a[0]), y = a[1] + f * (b[1] - a[1]), z = a[2] + f * (b[2] - a[2]), n = Math.sqrt(x * x + y * y + z * z);
            out[0] = x / n;
            out[1] = y / n;
            out[2] = z / n;
            return rho[k] + f * (rho[k + 1] - rho[k]);
        }

        /** The parallactic angle at {@code tMs} (degrees): the zenith's position angle there, the sky's up. */
        public double q(double tMs) {
            int k = Math.max(0, Math.min(dir.length - 2, (int) Math.floor((tMs - from) / KNOT_MS)));
            double f = (tMs - (from + k * (double) KNOT_MS)) / KNOT_MS;
            return q[k] + f * MoonGeo.norm180(q[k + 1] - q[k]);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // one plane's pass

    /** A plane's crossing: the stations' fields, and what a plane's has besides. */
    public static final class Pass {
        /**
         * The fields the stations' crossings have (norad 0, the plane's address as hex, its name): timeMs is when the
         * centre line passes nearest here, hereMs when the plane is nearest the body's middle seen from right here (both
         * with the networks' lag taken off), lat/lon the line's nearest point.
         */
        public final TransitFinder.Transit t = new TransitFinder.Transit();
        public Planes.Plane plane;
        /** The turn it was carried on with (degrees a second), and the lag taken off its fix (s). */
        public double turnDegS, lagS;
        /** How far ahead of its fix the centre line passes nearest here (s). */
        public double aheadS;
        /** The line's nearest point (m east and north of here), the way the line runs (a unit vector), and how fast the centre point moves along it (m/s). */
        public double qE, qN, lineE, lineN, lineSpeed;
        /** The strip's half-width (m): the plane's middle over the disk; any of it touching. */
        public double halfWidthM, touchM;
        /** The body's true height and the plane's needed one (degrees); the angles of the plane's track and of the line to the azimuth (degrees). */
        public double hDeg, hPrimeDeg, azDeg, psiTrackDeg, psiLineDeg;
        /** The plane's height over here and distance (m), its speed across the sky seen from the line (degrees a second). */
        public double heightM, rangeM, omegaDegS;
        /** Its span across its motion and its length along it (radians), and the span over the disk's width; its wingspan and length (m) as used. */
        public double spanRad, lengthRad, spanFrac, spanM, lengthM;
        /** The body's angular radius (radians). */
        public double rhoRad;
        /** Across the disk's middle on the line, and with any of it on the disk (s). */
        public double durationS, anyS;
        /** Seen from here: which way it moves across the body (position angle, degrees) and how fast (the body's radii a second), and the sky's up (degrees). */
        public double paDeg, speedRadii, qDeg;
        /** The errors (1σ): the time (s), the line (m); the chance of a transit right here (0..1). */
        public double sigmaT, sigmaLineM, chance;
        /** How far ahead it's trusted (s). */
        public double trustS;
        /** The walk: how far to be well inside the strip (m), which way (degrees from north), how long at a walk (s). */
        public double walkM, walkDeg, walkS;
        /** The plane now, over the ground: where (m east and north of here) and which way it flies (degrees). */
        public double nowE, nowN, nowTrackDeg;
        /** Seen from here with the networks' positions as they came (no lag taken off: for learning the lag). */
        public long hereRawMs;

        /** Whether it's near enough in time to trust ({@code nowMs}). */
        public boolean sure(long nowMs) {
            return (t.timeMs - nowMs) / 1000.0 <= trustS;
        }

        /** Too far to walk into the strip in time, with {@link #SPARE_S} to spare. */
        public boolean tooFar(long nowMs) {
            return walkS > (t.timeMs - nowMs) / 1000.0 - SPARE_S;
        }

        /** Inside the strip where you stand. */
        public boolean inside() {
            return t.distKm * 1000 <= halfWidthM;
        }

        /** How long before the moment the burst starts (s): four seconds, or three of the time's errors. */
        public double leadS() {
            return Math.max(BURST_LEAD_S, 3 * sigmaT);
        }

        /** When the burst starts (Unix ms). */
        public long burstStartMs() {
            return t.hereMs - Math.round(leadS() * 1000);
        }

        /** The burst's frames at {@link #BURST_FPS}: from the lead before the moment to the lead after it and the crossing's own length. */
        public int burstFrames() {
            return Math.min(BURST_MAX, (int) Math.ceil((2 * leadS() + anyS) * BURST_FPS));
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s: line %.0f m away at %+.1f s, strip %.0f m wide, miss %.2f radii, sigma %.2f s / %.0f m, chance %.0f%%",
                    t.name, t.distKm * 1000, (t.timeMs - plane.atMs) / 1000.0, 2 * halfWidthM, t.missRadii, sigmaT, sigmaLineM, chance * 100);
        }
    }

    /** One moment's sums: the plane from here, the body, the centre-line point. */
    static final class At {
        final double[] p = new double[3], b = new double[3];
        double h, az, hp, rho;
        double gE, gN, range;
        boolean ok;
    }

    /** The plane and the body at {@code tMs}, the plane carried on from its fix (true at {@code t0}); false if it's below here or the body is low. */
    static boolean at(Planes.Plane pl, Sky sky, double t0, double turn, double tMs, At a) {
        a.ok = false;
        double[] llh = carry(pl, (tMs - t0) / 1000, turn);
        double[] e = sky.here.enu(llh);
        a.p[0] = e[0];
        a.p[1] = e[1];
        a.p[2] = e[2];
        if (e[2] < 30) return false;
        a.rho = sky.at(tMs, a.b);
        a.h = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, a.b[2]))));
        if (a.h < MIN_ALT) return false;
        a.az = MoonGeo.norm360(Math.toDegrees(Math.atan2(a.b[0], a.b[1])));
        a.hp = a.h + liftDeg(a.h, e[2]);
        double[] g = ground(e[0], e[1], e[2], a.hp, a.az);
        a.gE = g[0];
        a.gN = g[1];
        a.range = g[2];
        a.ok = true;
        return true;
    }

    /**
     * The angle (radians) between the plane seen from a point {@code (pE, pN)} metres from here (at here's height) and
     * the body's middle, refraction allowed for (the body's direction taken at h′, which is the same thing).
     */
    static double sep(At a, double pE, double pN) {
        double x = a.p[0] - pE, y = a.p[1] - pN, z = a.p[2], n = Math.sqrt(x * x + y * y + z * z);
        double ch = Math.cos(Math.toRadians(a.hp)), bx = ch * Math.sin(Math.toRadians(a.az)), by = ch * Math.cos(Math.toRadians(a.az)),
                bz = Math.sin(Math.toRadians(a.hp));
        double dx = x / n - bx, dy = y / n - by, dz = z / n - bz;
        return 2 * Math.asin(Math.min(1, Math.sqrt(dx * dx + dy * dy + dz * dz) / 2));
    }

    /**
     * A plane's pass near here in the next {@link #AHEAD_S} seconds (null if none comes within {@code maxKm}, or it's
     * on the ground, too old, or the body is too low): the centre line sampled every second, its nearest point to here
     * refined to 10 ms (golden section), then everything about it.
     *
     * @param lagS     how late the networks' positions are (s): its fix was true that much before it says
     * @param turnDegS its turn (degrees a second, {@link #turnRate})
     */
    public static Pass find(final Planes.Plane pl, final Sky sky, long nowMs, double lagS, final double turnDegS, double maxKm) {
        if (pl == null || pl.onGround || Double.isNaN(pl.lat) || Double.isNaN(pl.lon) || Double.isNaN(pl.altM()) || Double.isNaN(pl.gsKt)
                || Double.isNaN(pl.trackDeg) || pl.gsKt < 20) return null;
        if ((nowMs - pl.atMs) / 1000.0 > MAX_FIX_S) return null;
        final double t0 = pl.atMs - lagS * 1000;
        final At a = new At();
        int n = (int) Math.round(AHEAD_S / STEP_S);
        double[] d = new double[n + 1];
        for (int k = 0; k <= n; k++) d[k] = at(pl, sky, t0, turnDegS, nowMs + k * STEP_S * 1000, a) ? Math.hypot(a.gE, a.gN) : Double.POSITIVE_INFINITY;
        double bestT = Double.NaN, bestD = Double.POSITIVE_INFINITY;
        for (int k = 1; k < n; k++) {
            if (!(d[k] < d[k - 1] && d[k] <= d[k + 1]) || Double.isInfinite(d[k]) || d[k] > maxKm * 1000 + 400 * STEP_S) continue;
            double tc = TransitFinder.argmin(new TransitFinder.Fn() {
                @Override
                public double at(double t) {
                    return PlaneTransits.at(pl, sky, t0, turnDegS, t, a) ? Math.hypot(a.gE, a.gN) : Double.POSITIVE_INFINITY;
                }
            }, nowMs + (k - 1) * STEP_S * 1000, nowMs + (k + 1) * STEP_S * 1000, TOL_MS);
            if (!at(pl, sky, t0, turnDegS, tc, a)) continue;
            double dd = Math.hypot(a.gE, a.gN);
            if (dd < bestD) {
                bestD = dd;
                bestT = tc;
            }
        }
        if (Double.isNaN(bestT) || bestD > maxKm * 1000) return null;
        return describe(pl, sky, t0, turnDegS, bestT, nowMs, lagS);
    }

    /** Everything about the pass whose centre line is nearest here at {@code tc}. */
    static Pass describe(final Planes.Plane pl, final Sky sky, final double t0, final double turn, double tc, long nowMs, double lagS) {
        final At a = new At();
        if (!at(pl, sky, t0, turn, tc, a)) return null;
        Pass s = new Pass();
        s.plane = pl;
        s.turnDegS = turn;
        s.lagS = lagS;
        s.qE = a.gE;
        s.qN = a.gN;
        s.hDeg = a.h;
        s.hPrimeDeg = a.hp;
        s.azDeg = a.az;
        s.rhoRad = a.rho;
        s.heightM = a.p[2];
        s.rangeM = a.range;
        s.aheadS = (tc - t0) / 1000;
        // the line: the centre point a fifth of a second either side
        At a1 = new At(), a2 = new At();
        at(pl, sky, t0, turn, tc - 100, a1);
        at(pl, sky, t0, turn, tc + 100, a2);
        double le = (a2.gE - a1.gE) / 0.2, ln = (a2.gN - a1.gN) / 0.2;
        s.lineSpeed = Math.hypot(le, ln);
        s.lineE = s.lineSpeed > 1e-9 ? le / s.lineSpeed : 0;
        s.lineN = s.lineSpeed > 1e-9 ? ln / s.lineSpeed : 1;
        double lineDeg = MoonGeo.norm360(Math.toDegrees(Math.atan2(s.lineE, s.lineN)));
        double heading = pl.trackDeg + turn * s.aheadS;
        s.psiLineDeg = MoonGeo.norm180(lineDeg - a.az);
        s.psiTrackDeg = MoonGeo.norm180(heading - a.az);
        // the strip, and its edge for any of the plane
        s.halfWidthM = halfWidth(a.range, a.rho, s.psiLineDeg, a.hp);
        double[] sz = size(pl);
        s.spanM = sz[0];
        s.lengthM = sz[1];
        double span = across(sz[0], a.hp, s.psiTrackDeg), len = projected(sz[1], a.hp, s.psiTrackDeg, true);
        s.spanRad = span / a.range;
        s.lengthRad = len / a.range;
        s.spanFrac = s.spanRad / (2 * a.rho);
        s.touchM = s.halfWidthM * (a.rho + s.spanRad / 2) / a.rho;
        // its speed across the sky, against the body, seen from the line (the body moves a little too)
        double w = relRate(a1, a2, s.qE, s.qN, 0.2);
        s.omegaDegS = Math.toDegrees(w);
        s.durationS = w > 0 ? 2 * a.rho / w : Double.NaN;
        s.anyS = w > 0 ? (2 * a.rho + s.lengthRad) / w : Double.NaN;
        // from right here: nearest the body's middle (a look every quarter second, then the golden section)
        double th = tc, best = Double.POSITIVE_INFINITY;
        At b = new At();
        for (double t = tc - 15_000; t <= tc + 15_000; t += 250) {
            if (!at(pl, sky, t0, turn, t, b)) continue;
            double v = sep(b, 0, 0);
            if (v < best) {
                best = v;
                th = t;
            }
        }
        final At c = new At();
        th = TransitFinder.argmin(new TransitFinder.Fn() {
            @Override
            public double at(double t) {
                return PlaneTransits.at(pl, sky, t0, turn, t, c) ? sep(c, 0, 0) : Math.PI;
            }
        }, th - 250, th + 250, 1);
        at(pl, sky, t0, turn, th, c);
        double sepHere = sep(c, 0, 0);
        s.t.missRadii = sepHere / c.rho;
        // which way and how fast it moves across the body seen from here, at that moment
        At c1 = new At(), c2 = new At();
        at(pl, sky, t0, turn, th - 100, c1);
        at(pl, sky, t0, turn, th + 100, c2);
        double[] mv = skyMotion(c1, c2, 0.2);
        s.qDeg = sky.q(th);
        s.paDeg = MoonGeo.norm360(s.qDeg + mv[1]);
        s.speedRadii = mv[0] / c.rho;
        if (s.t.missRadii < 1) {
            double s1 = sep(c1, 0, 0), s3 = sep(c2, 0, 0);
            double r = (Math.sqrt(Math.max(0, s1 * s1 - sepHere * sepHere)) + Math.sqrt(Math.max(0, s3 * s3 - sepHere * sepHere))) / 0.2;
            s.t.hereS = r > 0 ? 2 * c.rho * Math.sqrt(1 - s.t.missRadii * s.t.missRadii) / r : Double.NaN;
        }
        // how sure
        double v = pl.gsKt * Planes.KT;
        double sp = sigmaPos(pl), sv = sigmaVel(pl), sz2 = sigmaHeight(pl, s.aheadS);
        s.sigmaT = sigmaTime(sv, s.aheadS, v);
        s.sigmaLineM = sigmaLine(sp, sv, sz2, s.aheadS, a.hp, s.psiLineDeg);
        double dHere = Math.hypot(s.qE, s.qN);
        s.chance = chance(s.halfWidthM, dHere, s.sigmaLineM);
        s.trustS = trustS(pl, a.p[2], turn);
        // the walk: to halfway into the strip, where the plane still crosses most of the disk
        s.walkM = Math.max(0, dHere - 0.5 * s.halfWidthM);
        s.walkDeg = MoonGeo.norm360(Math.toDegrees(Math.atan2(s.qE, s.qN)));
        s.walkS = s.walkM / WALK_MS;
        // the plane now, over the ground
        double[] now = sky.here.enu(carry(pl, (nowMs - t0) / 1000, turn));
        s.nowE = now[0];
        s.nowN = now[1];
        s.nowTrackDeg = MoonGeo.norm360(pl.trackDeg + turn * (nowMs - t0) / 1000);
        // the stations' fields
        TransitFinder.Transit t = s.t;
        t.body = sky.body;
        t.norad = 0;
        t.hex = pl.hex;
        t.name = pl.name();
        t.timeMs = Math.round(tc);
        t.hereMs = Math.round(th);
        s.hereRawMs = Math.round(th + lagS * 1000);
        double[] ll = sky.here.place(s.qE, s.qN, 0);
        t.lat = ll[0];
        t.lon = ll[1];
        t.distKm = dHere / 1000;
        t.bearingDeg = s.walkDeg;
        t.halfWidthKm = s.halfWidthM / 1000;
        t.pathDeg = lineDeg;
        t.rangeKm = a.range / 1000;
        t.durationS = s.durationS;
        t.moonAlt = a.h;
        t.moonAz = a.az;
        t.moonAltLine = a.h;
        t.moonRadiusDeg = Math.toDegrees(a.rho);
        t.illum = sky.illum;
        t.sunAlt = sky.sunAlt;
        t.sizeArcsec = Math.toDegrees(s.spanRad) * 3600;
        t.ageDays = 0;
        return s;
    }

    /** The plane's speed against the body seen from {@code (pE, pN)} (radians a second), from two moments {@code dt} seconds apart. */
    static double relRate(At a1, At a2, double pE, double pN, double dt) {
        double[] u1 = rel(a1, pE, pN), u2 = rel(a2, pE, pN);
        return Math.sqrt((u2[0] - u1[0]) * (u2[0] - u1[0]) + (u2[1] - u1[1]) * (u2[1] - u1[1]) + (u2[2] - u1[2]) * (u2[2] - u1[2])) / dt;
    }

    /** The plane's direction from a point less the body's (at h′): its place against the body, a small vector. */
    static double[] rel(At a, double pE, double pN) {
        double x = a.p[0] - pE, y = a.p[1] - pN, z = a.p[2], n = Math.sqrt(x * x + y * y + z * z);
        double ch = Math.cos(Math.toRadians(a.hp));
        return new double[]{x / n - ch * Math.sin(Math.toRadians(a.az)), y / n - ch * Math.cos(Math.toRadians(a.az)), z / n - Math.sin(Math.toRadians(a.hp))};
    }

    /**
     * How the plane moves against the body seen from here between two moments {@code dt} apart: {its speed (radians a
     * second), the way it goes (degrees from the sky's up towards the left, counterclockwise as seen: add the parallactic
     * angle for a position angle)}.
     */
    static double[] skyMotion(At a1, At a2, double dt) {
        double[] u1 = rel(a1, 0, 0), u2 = rel(a2, 0, 0);
        double vx = (u2[0] - u1[0]) / dt, vy = (u2[1] - u1[1]) / dt, vz = (u2[2] - u1[2]) / dt;
        double ch = Math.cos(Math.toRadians(a2.hp)), sh = Math.sin(Math.toRadians(a2.hp));
        double sa = Math.sin(Math.toRadians(a2.az)), ca = Math.cos(Math.toRadians(a2.az));
        // the sky's up at the body (towards the zenith) and its left (as seen facing it): b × left = up
        double ux = -sh * sa, uy = -sh * ca, uz = ch;
        double lx = -ca, ly = sa, lz = 0;
        double up = vx * ux + vy * uy + vz * uz, left = vx * lx + vy * ly + vz * lz;
        return new double[]{Math.sqrt(vx * vx + vy * vy + vz * vz), Math.toDegrees(Math.atan2(left, up))};
    }

    /**
     * Every plane's pass near here, soonest first ({@code turns}: each plane's turn by its address, degrees a second;
     * may be null). Planes on the ground, too old, or with no pass within {@code maxKm} are left out.
     */
    public static List<Pass> all(List<Planes.Plane> planes, Map<String, Double> turns, Sky sky, long nowMs, double lagS, double maxKm) {
        List<Pass> out = new ArrayList<Pass>();
        if (planes == null) return out;
        for (Planes.Plane p : planes) {
            Double turn = turns != null ? turns.get(p.hex) : null;
            Pass s = find(p, sky, nowMs, lagS, turn != null ? turn : 0, maxKm);
            if (s != null) out.add(s);
        }
        Collections.sort(out, new Comparator<Pass>() {
            @Override
            public int compare(Pass a, Pass b) {
                return Long.compare(a.t.timeMs, b.t.timeMs);
            }
        });
        return out;
    }

    /**
     * The best to go for now: of the passes not yet over that aren't too far to walk to, the likeliest (its chance once
     * there, if a walk is needed: then it's the strip's, nearly sure) and soonest. Null if none.
     */
    public static Pass best(List<Pass> l, long nowMs) {
        Pass best = null;
        double bestScore = -1;
        for (Pass s : l) {
            double left = (s.t.hereMs - nowMs) / 1000.0;
            if (left < 3 || s.tooFar(nowMs)) continue;
            // a pass you must walk to counts at the chance it'll have there, a little less for the walk
            double c = s.walkM > 0 ? 0.8 * chance(s.halfWidthM, 0.5 * s.halfWidthM, s.sigmaLineM) : s.chance;
            double score = c / (1 + left / 600);
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------
    // what a catch tells (TL;DR 10)

    /**
     * Which pass a silhouette found in a burst is: one due within 3σ_t + 1 s of its middle ({@code midMs}), moving the
     * same way within 15° ({@code paDeg}, position angle; NaN: not known) at the same speed within 25%
     * ({@code speedRadii}). The nearest in time; null if none.
     */
    public static Pass identify(List<Pass> due, long midMs, double paDeg, double speedRadii) {
        Pass best = null;
        double bestDt = Double.POSITIVE_INFINITY;
        if (due == null) return null;
        for (Pass s : due) {
            double dt = Math.abs(midMs - s.t.hereMs) / 1000.0;
            if (dt > 3 * s.sigmaT + 1) continue;
            if (!Double.isNaN(paDeg) && Math.abs(MoonGeo.norm180(paDeg - s.paDeg)) > 15) continue;
            if (!Double.isNaN(speedRadii) && (speedRadii < 0.75 * s.speedRadii || speedRadii > 1.25 * s.speedRadii)) continue;
            if (dt < bestDt) {
                bestDt = dt;
                best = s;
            }
        }
        return best;
    }

    /** Whether a silhouette's span across its motion ({@code spanRadii}, the body's radii) is the pass's plane's, within 20%. */
    public static boolean sizeFits(Pass s, double spanRadii) {
        double want = s.spanRad / s.rhoRad;
        return spanRadii > 0.8 * want && spanRadii < 1.2 * want;
    }

    /** The plane's distance from its size (m): its wingspan seen side-on over the angle the silhouette spans ({@code spanRad}). */
    public static double rangeFromSize(Pass s, double spanRad) {
        return spanRad > 0 ? across(s.spanM, s.hPrimeDeg, s.psiTrackDeg) / spanRad : Double.NaN;
    }

    /**
     * The plane near the body at {@code ms} seen from here (any of {@code planes}, carried on or back from its fix, the
     * lag allowed for): the nearest within {@code radii} of the body's radius of its middle, or null. For a "mystery
     * flyer" the Moonshot caught by chance: a plane that was there gets its name.
     */
    public static Planes.Plane near(List<Planes.Plane> planes, Sky sky, long ms, double lagS, double radii) {
        if (planes == null) return null;
        Planes.Plane best = null;
        double bestR = radii;
        At a = new At();
        for (Planes.Plane p : planes) {
            if (p.onGround || Double.isNaN(p.lat) || Double.isNaN(p.altM()) || Double.isNaN(p.gsKt) || Double.isNaN(p.trackDeg)) continue;
            if (Math.abs(ms - p.atMs) > 120_000L) continue;
            if (!at(p, sky, p.atMs - lagS * 1000, 0, ms, a)) continue;
            double r = sep(a, 0, 0) / a.rho;
            if (r < bestR) {
                bestR = r;
                best = p;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "80 m", "1.4 km". */
    public static String metres(double m) {
        if (m < 995) return String.format(Locale.US, "%d m", Math.round(m / (m < 100 ? 5 : 10)) * (m < 100 ? 5 : 10));
        return String.format(Locale.US, "%.1f km", m / 1000);
    }

    /** "2 min 10 s", "45 s". */
    public static String seconds(double s) {
        long k = Math.max(0, Math.round(s));
        return k >= 60 ? String.format(Locale.US, "%d min %02d s", k / 60, k % 60) : k + " s";
    }

    /**
     * Where to stand, in words: "Walk 80 m north-east to get into the strip (200 m to its middle); the plane crosses
     * there in 2 min 10 s." Inside the strip already, or too far for this one, it says so.
     */
    public static String walkWords(Pass s, long nowMs) {
        double d = s.t.distKm * 1000, left = (s.t.timeMs - nowMs) / 1000.0;
        String way = DayGuide.way(s.walkDeg);
        if (s.tooFar(nowMs)) {
            return String.format(Locale.US, "Too far for this one: the strip's middle is %s %s, and the plane is over it in %s.", metres(d), way, seconds(left));
        }
        if (d <= 0.3 * s.halfWidthM || d < 8) return "You're in the middle of the strip: stay right where you are.";
        if (d <= s.halfWidthM) {
            return String.format(Locale.US, "You're inside the strip. Walk %s %s to its middle and the plane crosses closer to the middle.",
                    metres(d), way);
        }
        return String.format(Locale.US, "Walk %s %s to get into the strip (%s to its middle); the plane crosses there in %s.",
                metres(d - s.halfWidthM), way, metres(d), seconds(left));
    }
}
