package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.PlaneTransits;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.TransitCatch;
import com.brandon.nightsky.processing.TransitSilhouette;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The Plane Transit Hunter (3.11) checked the slow way.
 * <p>
 * The geometry: the formulas against the research notes' worked numbers; then planes placed so their centre line
 * passes right here at a known moment (cruising across the Moon 40° up, flying straight at a Moon 20° up, coming down
 * a 3° glide slope, across the Sun, climbing, turning), each looked at from the ground the slow way: the plane carried
 * along its path every 2 ms, seen from each place in that place's own east-north-up frame, the Moon from
 * {@link MoonGeo} (the Sun from {@link SunGeo}) for that place, each bent by the air by itself (the body all of
 * Sæmundsson's refraction, the plane its share). From the line it must pass over the body's middle at that moment;
 * just inside the strip's edge it must cross, just outside it must miss; the crossing must last as long as it says; a
 * step along the line moves the moment by the step over the line's speed. Then the walk (the way and the distance, and
 * walking it puts you inside), the windows of trust, the error model against a thousand planes whose reports are off
 * by what their NACp, NACv and heights say (the chance and the line's spread), and the networks' lag learned from
 * catches.
 * <p>
 * Usage: PlaneTransitTest
 */
public final class PlaneTransitTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static void near(String what, double got, double want, double tol) {
        check(what, Math.abs(got - want) <= tol, String.format(Locale.US, "%.4g, want %.4g within %.2g", got, want, tol));
    }

    static final double LAT = 39.0, LON = -77.0, H_M = 100;
    static final int MOON = PlaneTransits.MOON, SUN = PlaneTransits.SUN;

    // ------------------------------------------------------------------------------------------------
    // planes and bodies

    static Planes.Plane plane(double lat, double lon, double hM, double v, double track, double fpm, long atMs, String type) {
        Planes.Plane p = new Planes.Plane();
        p.hex = "a1b2c3";
        p.callsign = "DAL1234";
        p.type = type;
        p.category = "A3";
        p.lat = lat;
        p.lon = lon;
        p.altGeomFt = hM / Planes.FT;
        p.altBaroFt = p.altGeomFt;
        p.gsKt = v / Planes.KT;
        p.trackDeg = MoonGeo.norm360(track);
        p.rateFpm = fpm;
        p.atMs = atMs;
        p.nacP = 9;
        p.nacV = 2;
        p.posType = "adsb_icao";
        return p;
    }

    /** The body's true {altitude, azimuth (degrees), angular radius (radians)} from a place. */
    static double[] body(int body, long t, double lat, double lon) {
        if (body == SUN) {
            SunGeo.View v = SunGeo.view(t, lat, lon);
            return new double[]{v.alt, v.az, Math.toRadians(v.radius)};
        }
        MoonGeo.View v = MoonGeo.view(t, lat, lon);
        return new double[]{v.alt, v.az, Math.toRadians(v.radius)};
    }

    /** The first moment after {@code from} the body is {@code alt} degrees up, rising or setting (to the second). */
    static long when(int body, double alt, long from, boolean rising) {
        for (long t = from; t < from + 20 * 86_400_000L; t += 60_000) {
            double a0 = body(body, t, LAT, LON)[0], a1 = body(body, t + 60_000, LAT, LON)[0];
            if ((a0 - alt) * (a1 - alt) <= 0 && (a1 > a0) == rising) {
                long lo = t, hi = t + 60_000;
                while (hi - lo > 1000) {
                    long m = (lo + hi) / 2;
                    double am = body(body, m, LAT, LON)[0];
                    if ((am > alt) == rising) hi = m;
                    else lo = m;
                }
                return lo / 1000 * 1000;
            }
        }
        throw new IllegalStateException("the body never reaches " + alt);
    }

    /**
     * A plane whose centre line passes through the point (offE, offN) metres from here at the moment T, {@code upM} over
     * here, flying {@code track} degrees (at its fix) at {@code v} m/s, climbing at {@code fpm} and turning at
     * {@code turn} degrees a second, heard {@code aheadS} seconds before T (its fix true then; with {@code lagS} the
     * network's late by that much).
     */
    static Planes.Plane onLine(PlaneTransits.Here here, int body, long T, double offE, double offN, double upM, double v, double track,
                               double fpm, double turn, double aheadS, double lagS, String type) {
        double[] b = body(body, T, here.latDeg, here.lonDeg);
        double hp = b[0] + PlaneTransits.liftDeg(b[0], upM), cot = 1 / Math.tan(Math.toRadians(hp));
        double e = offE + upM * cot * Math.sin(Math.toRadians(b[1])), n = offN + upM * cot * Math.cos(Math.toRadians(b[1]));
        double[] llh = here.place(e, n, upM);
        Planes.Plane atT = plane(llh[0], llh[1], llh[2], v, track + turn * aheadS, fpm, T, type);
        double[] f = PlaneTransits.carry(atT, -aheadS, turn);
        return plane(f[0], f[1], f[2], v, track, fpm, T - Math.round(aheadS * 1000) + Math.round(lagS * 1000), type);
    }

    // ------------------------------------------------------------------------------------------------
    // the slow way

    /** The result of looking: the least angle of the plane's middle from the body's, in its radii, and when (ms); the time with its middle on the disk and with any of it (s); the least for any of its wingtips (radii). */
    static final class Look {
        double best = 1e9, touch = 1e9, inside, any;
        long at;
    }

    static double[] apparent(double[] enuM, double obsH, double planeH) {
        double r = Math.sqrt(enuM[0] * enuM[0] + enuM[1] * enuM[1] + enuM[2] * enuM[2]);
        double alt = Math.toDegrees(Math.asin(enuM[2] / r)), az = Math.toDegrees(Math.atan2(enuM[0], enuM[1]));
        alt += PlaneTransits.share(planeH - obsH) * Refraction.saemundsson(alt) / 60;
        return new double[]{alt, az};
    }

    static double sep(double a1, double z1, double a2, double z2) {
        double x1 = Math.cos(Math.toRadians(a1)) * Math.sin(Math.toRadians(z1)), y1 = Math.cos(Math.toRadians(a1)) * Math.cos(Math.toRadians(z1)),
                h1 = Math.sin(Math.toRadians(a1));
        double x2 = Math.cos(Math.toRadians(a2)) * Math.sin(Math.toRadians(z2)), y2 = Math.cos(Math.toRadians(a2)) * Math.cos(Math.toRadians(z2)),
                h2 = Math.sin(Math.toRadians(a2));
        double dx = x1 - x2, dy = y1 - y2, dz = h1 - h2;
        return 2 * Math.asin(Math.min(1, Math.sqrt(dx * dx + dy * dy + dz * dz) / 2));
    }

    /** A point (lat, lon, height m) as east-north-up metres from a place, in that place's own frame. */
    static double[] enu(double[] obsEcef, double[] rot, double lat, double lon, double hM) {
        double[] q = Astro.observerEcef(Math.toRadians(lat), Math.toRadians(lon), hM / 1000), e = new double[3];
        Rot.apply(rot, q[0] - obsEcef[0], q[1] - obsEcef[1], q[2] - obsEcef[2], e);
        e[0] *= 1000;
        e[1] *= 1000;
        e[2] *= 1000;
        return e;
    }

    /**
     * The plane (its fix true {@code lagS} before it says) against the body seen from a place (lat, lon, height m),
     * from t0 to t1 every {@code stepMs}: its middle, its nose and tail (half its length ahead and behind along its
     * path) and its wingtips (half its span either side, level).
     */
    static Look look(Planes.Plane fix, double lagS, double turn, int body, double lat, double lon, double hM, long t0, long t1, int stepMs) {
        double[] obs = Astro.observerEcef(Math.toRadians(lat), Math.toRadians(lon), hM / 1000), rot = Astro.ecefToEnu(Math.toRadians(lat), Math.toRadians(lon));
        double[] size = PlaneTransits.size(fix);
        double v = fix.gsKt * Planes.KT, tFix = fix.atMs - lagS * 1000, half = size[1] / 2 / v;
        Look out = new Look();
        for (long t = t0; t <= t1; t += stepMs) {
            double[] b = body(body, t, lat, lon);
            double bApp = b[0] + Refraction.saemundsson(b[0]) / 60, rho = b[2];
            double sMid = 0, sAny = 1e9;
            for (int k = -1; k <= 1; k++) {
                double[] llh = PlaneTransits.carry(fix, (t - tFix) / 1000.0 + k * half, turn);
                double[] p = apparent(enu(obs, rot, llh[0], llh[1], llh[2]), hM, llh[2]);
                double s = sep(p[0], p[1], bApp, b[1]);
                if (k == 0) sMid = s;
                sAny = Math.min(sAny, s);
            }
            // the wingtips: half the span either side of the middle, across its track
            double[] llh = PlaneTransits.carry(fix, (t - tFix) / 1000.0, turn);
            double[] mid = enu(obs, rot, llh[0], llh[1], llh[2]);
            double th = Math.toRadians(fix.trackDeg + turn * (t - tFix) / 1000.0), tip = 1e9;
            for (int side = -1; side <= 1; side += 2) {
                double[] w = {mid[0] + side * size[0] / 2 * Math.cos(th), mid[1] - side * size[0] / 2 * Math.sin(th), mid[2]};
                double[] p = apparent(w, hM, llh[2]);
                tip = Math.min(tip, sep(p[0], p[1], bApp, b[1]));
            }
            if (sMid / rho < out.best) {
                out.best = sMid / rho;
                out.at = t;
            }
            out.touch = Math.min(out.touch, Math.min(tip, sMid) / rho);
            if (sMid < rho) out.inside += stepMs / 1000.0;
            if (sAny < rho) out.any += stepMs / 1000.0;
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // 1: the formulas

    static void formulas() {
        System.out.println("== the formulas against the research notes' worked numbers");
        double moonR = 15.5 / 60;
        near("share of the bending a plane 1 km up gets (Deliaz: 6%)", PlaneTransits.share(1000), 0.06, 0.01);
        near("... 3 km up (17%)", PlaneTransits.share(3000), 0.17, 0.02);
        near("... 10 km up (43%)", PlaneTransits.share(10000), 0.43, 0.02);
        near("the lift at 20° up: a tenth of the Moon's radius", PlaneTransits.liftDeg(20, 10000) / moonR, 0.10, 0.015);
        near("the lift at 10° up: a fifth", PlaneTransits.liftDeg(10, 10000) / moonR, 0.20, 0.03);
        // {height km, speed, h', psi, w1/2, touch, deg/s, T, T any (NaN: not given)}
        double[][] cases = {
                {10, 240, 40, 90, 109, 127, 0.88, 0.59, 0.75},
                {10, 240, 20, 90, 386, 404, 0.47, 1.10, Double.NaN},
                {10, 240, 20, 0, 132, 150, Double.NaN, 3.22, Double.NaN},
                {10, 240, 60, 90, 60, 78, Double.NaN, 0.43, Double.NaN},
                {1, 75, 20, 90, 39, 57, 1.47, 0.35, 0.88}};
        String[] names = {"cruise, Moon 40° up, sideways", "cruise, 20° up, sideways", "cruise, 20° up, flying at it", "cruise, 60° up", "approach 1 km up, 20° up"};
        double rho = Math.toRadians(moonR);
        for (int i = 0; i < cases.length; i++) {
            double[] c = cases[i];
            double hp = c[2], psi = c[3], D = c[0] * 1000 / Math.sin(Math.toRadians(hp));
            double w = PlaneTransits.halfWidth(D, rho, psi, hp);
            double om = PlaneTransits.rate(c[1], psi, hp, D);
            double s = PlaneTransits.across(35.8, hp, psi), len = PlaneTransits.projected(39.5, hp, psi, true);
            double touch = w * (rho + s / (2 * D)) / rho, T = 2 * rho / om, any = (2 * rho + len / D) / om;
            System.out.println(String.format(Locale.US, "  %s: D %.1f km, strip %.0f m (touch %.0f m), %.2f°/s, %.2f s (any %.2f s)", names[i], D / 1000, 2 * w, 2 * touch,
                    Math.toDegrees(om), T, any));
            near(names[i] + ": half-width (m)", w, c[4], 0.015 * c[4] + 1);
            near(names[i] + ": half-width any of it touching (m)", touch, c[5], 0.015 * c[5] + 1);
            if (!Double.isNaN(c[6])) near(names[i] + ": speed across the sky (°/s)", Math.toDegrees(om), c[6], 0.01);
            near(names[i] + ": across the middle (s)", T, c[7], 0.015 * c[7] + 0.005);
            if (!Double.isNaN(c[8])) near(names[i] + ": with any of it on the disk (s)", any, c[8], 0.015 * c[8] + 0.005);
        }
        // the approach's line: a 3° glide slope, the body square to the runway, the line leans off it by atan(tan 3° / tan h')
        for (double h : new double[]{40, 20}) {
            double[] ray = PlaneTransits.approachRay(90, h, 180, 3);
            double lean = Math.toDegrees(Math.acos(ray[0]));
            near(String.format(Locale.US, "the approach's line at %.0f° up leans %s off the runway's", h, h == 40 ? "3.6°" : "8.2°"), lean, h == 40 ? 3.6 : 8.2, 0.1);
        }
        near("the normal distribution: Φ(1)", PlaneTransits.phi(1), 0.841345, 1e-5);
        near("Φ(-1.96)", PlaneTransits.phi(-1.96), 0.0249979, 1e-5);
        near("Φ(0)", PlaneTransits.phi(0), 0.5, 1e-7);
        near("the chance from the line's middle with the error half the half-width: 95%", PlaneTransits.chance(100, 0, 50), 0.9545, 0.001);
        near("... from the edge: a half", PlaneTransits.chance(100, 100, 50), 0.49997, 0.0001);
    }

    // ------------------------------------------------------------------------------------------------
    // 2: planes placed on the line, looked at the slow way

    static final class Case {
        final String name;
        final int body;
        final double alt, upM, v, psi, fpm, turn, aheadS;
        final boolean rising;
        final String type;

        Case(String name, int body, double alt, boolean rising, double upM, double v, double psi, double fpm, double turn, double aheadS, String type) {
            this.name = name;
            this.body = body;
            this.alt = alt;
            this.rising = rising;
            this.upM = upM;
            this.v = v;
            this.psi = psi;
            this.fpm = fpm;
            this.turn = turn;
            this.aheadS = aheadS;
            this.type = type;
        }
    }

    static long from() {
        return MoonshotTest.utc(2026, 12, 1, 0, 0);
    }

    static void onTheLine() {
        System.out.println("== planes placed on the line, looked at the slow way");
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        double glide = -75 * Math.tan(Math.toRadians(3)) / Planes.FT * 60;
        Case[] cases = {
                new Case("an airliner cruising sideways across the Moon 40° up", MOON, 40, true, 10000, 240, 90, 0, 0, 60, "B738"),
                new Case("an airliner flying straight at the Moon 20° up", MOON, 20, true, 11000, 250, 0, 0, 0, 75, "B738"),
                new Case("a plane coming down a 3° glide slope, the Moon 20° up", MOON, 20, false, 1000, 75, 90, glide, 0, 25, "A320"),
                new Case("a jumbo across the Sun 25° up", SUN, 25, true, 9000, 230, -60, 0, 0, 50, "B744"),
                new Case("a plane climbing at 2000 ft a minute, the Moon 40° up", MOON, 40, false, 6000, 200, 120, 2000, 0, 45, "B738"),
                new Case("a plane in a gentle turn, the Moon 30° up", MOON, 30, true, 10500, 235, 70, 0, 0.15, 60, "B77W")};
        for (Case c : cases) {
            System.out.println("-- " + c.name);
            long T = when(c.body, c.alt, from(), c.rising);
            double[] b = body(c.body, T, LAT, LON);
            double track = b[1] + c.psi;
            Planes.Plane fix = onLine(here, c.body, T, 0, 0, c.upM, c.v, track - c.turn * c.aheadS, c.fpm, c.turn, c.aheadS, 0, c.type);
            long now = fix.atMs + 500;
            PlaneTransits.Sky sky = new PlaneTransits.Sky(c.body, here, now, PlaneTransits.AHEAD_S + 30);
            long c0 = System.nanoTime();
            PlaneTransits.Pass s = PlaneTransits.find(fix, sky, now, 0, c.turn, PlaneTransits.NEAR_KM);
            double ms = (System.nanoTime() - c0) / 1e6;
            check("found it", s != null, String.format(Locale.US, "%.1f ms", ms));
            if (s == null) continue;
            System.out.println("  " + s + String.format(Locale.US, "; %.2f s across (any %.2f s), %.2f°/s, span %.0f\", strip runs %.0f°, lift %.1f'",
                    s.durationS, s.anyS, s.omegaDegS, s.t.sizeArcsec, s.t.pathDeg, (s.hPrimeDeg - s.hDeg) * 60));
            check("the line passes here at the moment", Math.abs(s.t.timeMs - T) <= 30, (s.t.timeMs - T) + " ms");
            check("... right here", s.t.distKm * 1000 <= 3, String.format(Locale.US, "%.1f m", s.t.distKm * 1000));
            check("seen from here it's on the body's middle then", s.t.missRadii <= 0.03 && Math.abs(s.t.hereMs - T) <= 30,
                    String.format(Locale.US, "%.3f radii at %+d ms", s.t.missRadii, s.t.hereMs - T));
            long w = Math.round((s.anyS + 1.5) * 1000);
            Look here0 = look(fix, 0, c.turn, c.body, LAT, LON, H_M, T - w, T + w, 2);
            check("the slow way: on its middle at the moment", here0.best <= 0.03 && Math.abs(here0.at - T) <= 30,
                    String.format(Locale.US, "%.3f radii at %+d ms", here0.best, here0.at - T));
            near("the slow way: across the middle as long as it says (s)", here0.inside, s.durationS, 0.03 * s.durationS + 0.004);
            near("... from here too", s.t.hereS, here0.inside, 0.03 * here0.inside + 0.004);
            near("the slow way: any of it on the disk as long as it says (s)", here0.any, s.anyS, 0.05 * s.anyS + 0.004);
            // across the line: just inside the strip's edge it crosses, just outside it misses
            double ae = s.lineN, an = -s.lineE;
            for (double k : new double[]{-1.05, -0.95, 0.95, 1.05}) {
                double[] p = here.place(k * s.halfWidthM * ae, k * s.halfWidthM * an, 0);
                Look o = look(fix, 0, c.turn, c.body, p[0], p[1], p[2], T - w, T + w, 2);
                boolean in = Math.abs(k) < 1;
                check(String.format(Locale.US, "%+.2f of the half-width across the line: %s", k, in ? "crosses" : "misses"), in ? o.best < 1 : o.best > 1,
                        String.format(Locale.US, "%.3f radii", o.best));
                double[] t = here.place(k * s.touchM * ae, k * s.touchM * an, 0);
                Look o2 = look(fix, 0, c.turn, c.body, t[0], t[1], t[2], T - w, T + w, 2);
                check(String.format(Locale.US, "%+.2f of the touching half-width: a wingtip %s", k, in ? "touches" : "misses"), in ? o2.touch < 1 : o2.touch > 1,
                        String.format(Locale.US, "%.3f radii", o2.touch));
            }
            // along the line: the same crossing, later by the step over the line's speed
            double along = 400;
            double[] p = here.place(along * s.lineE, along * s.lineN, 0);
            long due = T + Math.round(along / s.lineSpeed * 1000);
            Look o = look(fix, 0, c.turn, c.body, p[0], p[1], p[2], due - w, due + w, 2);
            check("400 m along the line: on the middle, later by 400 m over the line's speed", o.best <= 0.05 && Math.abs(o.at - due) <= 40,
                    String.format(Locale.US, "%.3f radii at %+d ms of %+.2f s", o.best, o.at - due, (due - T) / 1000.0));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // 3: the line's way for climbing and descending planes, the walk, the windows of trust

    /** cot h′ times the body's azimuth (a horizontal vector, east and north) at {@code t}, for a plane {@code upM} up. */
    static double[] foot(int body, long t, double upM) {
        double[] b = body(body, t, LAT, LON);
        double hp = b[0] + PlaneTransits.liftDeg(b[0], upM), cot = 1 / Math.tan(Math.toRadians(hp));
        return new double[]{cot * Math.sin(Math.toRadians(b[1])), cot * Math.cos(Math.toRadians(b[1]))};
    }

    /** The angle between two horizontal vectors (degrees). */
    static double angle(double ax, double ay, double bx, double by) {
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ax * bx + ay * by) / (Math.hypot(ax, ay) * Math.hypot(bx, by))))));
    }

    static void lines() {
        System.out.println("== the line's way: a climbing plane's turns, a descending one's runs on the approach's line");
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        // G = P − u·cot h′·Â, so the line's velocity is the plane's over the ground, less its climb's w·cot h′·Â, less
        // u·d(cot h′·Â)/dt for the body's own motion over the sky (a few tenths of a degree for a slow, low plane)
        for (int k = 0; k < 2; k++) {
            boolean climb = k == 0;
            long T = climb ? when(MOON, 40, from(), false) : when(MOON, 20, from(), false);
            double[] b = body(MOON, T, LAT, LON);
            double v = climb ? 200 : 75, up = climb ? 6000 : 1000, track = b[1] + (climb ? 120 : 90);
            double fpm = climb ? 2000 : -75 * Math.tan(Math.toRadians(3)) / Planes.FT * 60, w = fpm * Planes.FT / 60;
            Planes.Plane fix = onLine(here, MOON, T, 0, 0, up, v, track, fpm, 0, climb ? 45 : 25, 0, climb ? "B738" : "A320");
            PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, fix.atMs, PlaneTransits.AHEAD_S + 30);
            PlaneTransits.Pass s = PlaneTransits.find(fix, sky, fix.atMs, 0, 0, PlaneTransits.NEAR_KM);
            if (s == null) {
                check((climb ? "climbing" : "descending") + ": found", false, "");
                continue;
            }
            double[] f = foot(MOON, T, up), f0 = foot(MOON, T - 1000, up), f1 = foot(MOON, T + 1000, up);
            double sx = v * Math.sin(Math.toRadians(track)) - w * f[0], sy = v * Math.cos(Math.toRadians(track)) - w * f[1];
            double mx = -up * (f1[0] - f0[0]) / 2, my = -up * (f1[1] - f0[1]) / 2;
            double off = angle(s.lineE, s.lineN, sx + mx, sy + my), turned = angle(sx, sy, sx + mx, sy + my);
            if (climb) {
                check("climbing: the line runs along v − w·cot h′·Â (and the Moon's motion)", off < 0.1,
                        String.format(Locale.US, "%.3f° off; %.1f° off the track; the Moon's motion turns it %.2f°", off, angle(s.lineE, s.lineN,
                                Math.sin(Math.toRadians(track)), Math.cos(Math.toRadians(track))), turned));
            } else {
                double[] ray = PlaneTransits.approachRay(track + 180, s.hPrimeDeg, s.azDeg, 3);
                check("descending 3°: the approach's line is where a still Moon would put the line", angle(-ray[0], -ray[1], sx, sy) < 0.05,
                        String.format(Locale.US, "%.3f° off", angle(-ray[0], -ray[1], sx, sy)));
                check("... and the line found is it, turned by the Moon's own motion", off < 0.1,
                        String.format(Locale.US, "%.3f° off; the Moon's motion turns it %.2f°", off, turned));
                check("... it's low: trusted 30 s", s.trustS == PlaneTransits.TRUST_LOW_S, s.trustS + " s");
            }
        }
    }

    static void walk() {
        System.out.println("== the walk");
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        long T = when(MOON, 40, from(), true);
        double[] b = body(MOON, T, LAT, LON);
        double track = b[1] + 80;
        // the line 700 m off to the right of the plane's way (level: the line runs along its track)
        double side = Math.toRadians(track + 90), d = 700;
        Planes.Plane fix = onLine(here, MOON, T, d * Math.sin(side), d * Math.cos(side), 10000, 240, track, 0, 0, 60, 0, "B738");
        PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, fix.atMs, PlaneTransits.AHEAD_S + 30);
        PlaneTransits.Pass s = PlaneTransits.find(fix, sky, fix.atMs, 0, 0, PlaneTransits.NEAR_KM);
        if (s == null) {
            check("found the walk's pass", false, "");
            return;
        }
        long now = fix.atMs;
        near("the line is 700 m away (m)", s.t.distKm * 1000, 700, 3);
        near("... that way (degrees)", Math.abs(MoonGeo.norm180(s.walkDeg - Math.toDegrees(side))), 0, 0.5);
        near("the walk: to halfway into the strip (m)", s.walkM, 700 - 0.5 * s.halfWidthM, 3);
        check("not inside the strip here", !s.inside() && s.t.missRadii > 1, String.format(Locale.US, "%.2f radii", s.t.missRadii));
        double[] p = here.place(s.walkM * Math.sin(Math.toRadians(s.walkDeg)), s.walkM * Math.cos(Math.toRadians(s.walkDeg)), 0);
        long w = Math.round((s.anyS + 1.5) * 1000);
        Look o = look(fix, 0, 0, MOON, p[0], p[1], p[2], T - w, T + w, 2);
        near("walking it: the plane crosses halfway out from the middle (radii)", o.best, 0.5, 0.06);
        check("700 m with a minute to go: too far for this one", s.tooFar(now), String.format(Locale.US, "%.0f s to walk", s.walkS));
        System.out.println("  \"" + PlaneTransits.walkWords(s, now) + "\"");
        check("... and it says so", PlaneTransits.walkWords(s, now).startsWith("Too far"), "");
        // just outside the strip with three minutes to go: walk
        double d2 = s.halfWidthM + 50;
        Planes.Plane fix2 = onLine(here, MOON, T, d2 * Math.sin(side), d2 * Math.cos(side), 10000, 240, track, 0, 0, 180, 0, "B738");
        PlaneTransits.Pass s2 = PlaneTransits.find(fix2, new PlaneTransits.Sky(MOON, here, fix2.atMs, 330), fix2.atMs, 0, 0, PlaneTransits.NEAR_KM);
        if (s2 != null) {
            String words = PlaneTransits.walkWords(s2, fix2.atMs);
            System.out.println("  \"" + words + "\"");
            check("just outside with three minutes to go: walk", !s2.tooFar(fix2.atMs) && words.startsWith("Walk"), String.format(Locale.US, "%.0f s to walk", s2.walkS));
            check("... not yet trusted (a cruise is trusted 90 s ahead)", !s2.sure(fix2.atMs) && s2.sure(s2.t.timeMs - 80_000), s2.trustS + " s");
        } else check("found the second walk", false, "");
        // inside the strip
        double d3 = 0.5 * s.halfWidthM;
        Planes.Plane fix3 = onLine(here, MOON, T, d3 * Math.sin(side), d3 * Math.cos(side), 10000, 240, track, 0, 0, 60, 0, "B738");
        PlaneTransits.Pass s3 = PlaneTransits.find(fix3, new PlaneTransits.Sky(MOON, here, fix3.atMs, 330), fix3.atMs, 0, 0, PlaneTransits.NEAR_KM);
        if (s3 != null) {
            String words = PlaneTransits.walkWords(s3, fix3.atMs);
            System.out.println("  \"" + words + "\"");
            check("halfway into the strip: inside, and it says so", s3.inside() && words.startsWith("You're inside") && s3.t.missRadii < 0.6,
                    String.format(Locale.US, "%.2f radii", s3.t.missRadii));
        } else check("found the third walk", false, "");
    }

    static void trust() {
        System.out.println("== the windows of trust");
        Planes.Plane p = plane(LAT, LON, 10000, 240, 90, 0, 0, "B738");
        near("cruising level: 90 s", PlaneTransits.trustS(p, 10000, 0), 90, 0);
        p.rateFpm = 2000;
        near("climbing: 60 s", PlaneTransits.trustS(p, 6000, 0), 60, 0);
        p.rateFpm = 0;
        near("low down: 30 s", PlaneTransits.trustS(p, 2000, 0), 30, 0);
        near("turning half a degree a second: 30 s", PlaneTransits.trustS(p, 10000, 0.5), 30, 0);
        // why: a turn nobody saw coming puts the plane off its line, more and more
        double[] straight = PlaneTransits.carry(p, 10, 0), turned = PlaneTransits.carry(p, 10, 1.0);
        double off = Math.hypot((straight[0] - turned[0]) * 111_000, (straight[1] - turned[1]) * 111_000 * Math.cos(Math.toRadians(LAT)));
        near("a turn of 1°/s nobody saw: off its line in 10 s (m, notes: 220)", off, 210, 25);
        Planes.Plane before = plane(LAT, LON, 10000, 240, 359, 0, 0, "B738"), after = plane(LAT, LON, 10000, 240, 1, 0, 5000, "B738");
        near("its turn from two fixes 5 s apart (°/s)", PlaneTransits.turnRate(before, after), 0.4, 1e-9);
        after.trackRate = -0.3;
        near("... the one it sends, when it does", PlaneTransits.turnRate(before, after), -0.3, 1e-9);
        after.trackRate = Double.NaN;
        after.atMs = 1000;
        near("... none from fixes a second apart", PlaneTransits.turnRate(before, after), 0, 0);
    }

    // ------------------------------------------------------------------------------------------------
    // 4: how sure: the error model against planes whose reports are off

    static void errors() {
        System.out.println("== the error model");
        Planes.Plane p = plane(LAT, LON, 10000, 240, 90, 0, 0, "B738");
        near("NACp 9: 15 m", PlaneTransits.sigmaPos(p), 15, 0);
        p.nacP = 8;
        near("NACp 8: 50 m", PlaneTransits.sigmaPos(p), 50, 0);
        p.nacP = 7;
        near("NACp 7: 250 m", PlaneTransits.sigmaPos(p), 250, 0);
        p.nacP = 10;
        p.posType = "mlat";
        near("heard by multilateration: 250 m", PlaneTransits.sigmaPos(p), 250, 0);
        near("NACv 2: 1.5 m/s", PlaneTransits.sigmaVel(p), 1.5, 0);
        p.nacV = 1;
        near("NACv 1: 5 m/s", PlaneTransits.sigmaVel(p), 5, 0);
        near("a GPS height, level, a minute on: √(15² + 60²) m", PlaneTransits.sigmaHeight(p, 60), Math.sqrt(15 * 15 + 60 * 60), 1e-9);
        p.altGeomFt = Double.NaN;
        near("a barometric one only: √(150² + 60²) m", PlaneTransits.sigmaHeight(p, 60), Math.sqrt(150 * 150 + 60 * 60), 1e-9);
        near("the time a minute on with NACv 2 at 240 m/s: √(0.7² + 0.375²) s", PlaneTransits.sigmaTime(1.5, 60, 240), 0.794, 0.001);

        // a thousand planes whose reports are off by their errors: how often they cross here against the chance
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        long T = when(MOON, 40, from(), true);
        double[] b = body(MOON, T, LAT, LON);
        double track = b[1] + 90, side = Math.toRadians(track + 90), d = 60, ahead = 60;
        Planes.Plane fix = onLine(here, MOON, T, d * Math.sin(side), d * Math.cos(side), 10000, 240, track, 0, 0, ahead, 0, "B738");
        fix.nacP = 8;
        fix.nacV = 2;
        fix.altGeomFt = Double.NaN;
        PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, fix.atMs, PlaneTransits.AHEAD_S + 30);
        PlaneTransits.Pass s = PlaneTransits.find(fix, sky, fix.atMs, 0, 0, PlaneTransits.NEAR_KM);
        if (s == null) {
            check("found the error model's pass", false, "");
            return;
        }
        System.out.println(String.format(Locale.US, "  predicted: %s; height error %.0f m", s, PlaneTransits.sigmaHeight(fix, s.aheadS)));
        Random r = new Random(310);
        int n = 1000, hits = 0, got = 0;
        double sx = 0, sxx = 0, st = 0, stt = 0;
        double ae = s.lineN, an = -s.lineE, sp = PlaneTransits.sigmaPos(fix), sv = PlaneTransits.sigmaVel(fix);
        long c0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            Planes.Plane q = plane(fix.lat, fix.lon, fix.altBaroFt * Planes.FT, 240, track, 0, fix.atMs, "B738");
            q.altGeomFt = Double.NaN;
            q.lat += r.nextGaussian() * sp / 111_000;
            q.lon += r.nextGaussian() * sp / (111_000 * Math.cos(Math.toRadians(LAT)));
            double ve = 240 * Math.sin(Math.toRadians(track)) + r.nextGaussian() * sv, vn = 240 * Math.cos(Math.toRadians(track)) + r.nextGaussian() * sv;
            q.gsKt = Math.hypot(ve, vn) / Planes.KT;
            q.trackDeg = MoonGeo.norm360(Math.toDegrees(Math.atan2(ve, vn)));
            q.altBaroFt += r.nextGaussian() * 150 / Planes.FT;
            q.rateFpm = r.nextGaussian() * 1 / Planes.FT * 60;
            PlaneTransits.Pass t = PlaneTransits.find(q, sky, fix.atMs, 0, 0, PlaneTransits.NEAR_KM);
            if (t == null) continue;
            got++;
            if (t.t.missRadii < 1) hits++;
            double x = (t.qE - s.qE) * ae + (t.qN - s.qN) * an, dt = (t.t.hereMs - s.t.hereMs) / 1000.0;
            sx += x;
            sxx += x * x;
            st += dt;
            stt += dt * dt;
        }
        double secs = (System.nanoTime() - c0) / 1e9;
        double frac = hits / (double) Math.max(1, got), sdx = Math.sqrt(sxx / got - (sx / got) * (sx / got)), sdt = Math.sqrt(stt / got - (st / got) * (st / got));
        System.out.println(String.format(Locale.US, "  %d of %d crossed here (%.1f%%); the line's spread %.0f m (said %.0f m); the time's %.2f s (said %.2f s, the speed's part %.2f s) [%.1f s]",
                hits, got, 100 * frac, sdx, s.sigmaLineM, sdt, s.sigmaT, sv * s.aheadS / 240, secs));
        check("every one found", got == n, got + "");
        near("the chance as often as it says", frac, s.chance, 0.05);
        near("the line's spread as the error model says (m)", sdx, s.sigmaLineM, 0.12 * s.sigmaLineM);
        check("the time's spread inside what it says, more than the speed's part", sdt < s.sigmaT && sdt > 0.6 * sv * s.aheadS / 240,
                String.format(Locale.US, "%.2f s", sdt));
    }

    // ------------------------------------------------------------------------------------------------
    // 5: the networks' lag, learned from catches

    static void lag() {
        System.out.println("== the networks' lag, learned");
        near("nothing caught yet: 0.7 s", PlaneTransits.lag(new ArrayList<Double>()), 0.7, 0);
        List<Double> l = new ArrayList<Double>();
        for (double x : new double[]{0.5, 0.9, 0.6, 5, 0.7, 0.8}) l.add(x);
        near("the middle of the last five", PlaneTransits.lag(l), 0.8, 1e-9);
        l.clear();
        l.add(-2.0);
        near("never less than none", PlaneTransits.lag(l), 0, 0);
        // a network 1.2 s late: catches tell how much earlier the planes came than the raw prediction
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        double late = 1.2;
        List<Double> early = new ArrayList<Double>();
        long t = from();
        double err07 = 0;
        for (int i = 0; i < 6; i++) {
            long T = when(MOON, 25 + 4 * i, t, true);
            double[] b = body(MOON, T, LAT, LON);
            Planes.Plane fix = onLine(here, MOON, T, 0, 0, 9000 + 300 * i, 230 + 5 * i, b[1] + 60 + 20 * i, 0, 0, 50, late, "B738");
            PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, fix.atMs, PlaneTransits.AHEAD_S + 30);
            double lagNow = PlaneTransits.lag(early);
            PlaneTransits.Pass s = PlaneTransits.find(fix, sky, fix.atMs, lagNow, 0, PlaneTransits.NEAR_KM);
            if (s == null) {
                check("found catch " + i, false, "");
                continue;
            }
            Look o = look(fix, late, 0, MOON, LAT, LON, H_M, T - 3000, T + 3000, 2);
            double off = (s.t.hereMs - o.at) / 1000.0;
            if (i == 0) err07 = off;
            if (i == 5) {
                System.out.println(String.format(Locale.US, "  learned %.2f s; the prediction now %+.3f s off (with 0.7 s it was %+.2f s)", lagNow, off, err07));
                near("learned the lag (s)", lagNow, late, 0.02);
                check("now on time to a few hundredths", Math.abs(off) < 0.03, String.format(Locale.US, "%+.3f s", off));
                near("... where 0.7 s was half a second late (s)", err07, late - 0.7, 0.05);
            }
            early.add((s.hereRawMs - o.at) / 1000.0);
            t = T + 3_600_000L;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // 6: naming, and how fast

    static void naming() {
        System.out.println("== naming a catch, and how fast the look-ahead is");
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        long T = when(MOON, 40, from(), true);
        double[] b = body(MOON, T, LAT, LON);
        Planes.Plane a = onLine(here, MOON, T, 0, 0, 10000, 240, b[1] + 90, 0, 0, 60, 0, "B738");
        Planes.Plane c = onLine(here, MOON, T + 1500, 30, 0, 11000, 250, b[1] - 40, 0, 0, 61.5, 0, "B77W");
        a.hex = "aaaaaa";
        a.callsign = "DAL1234";
        c.hex = "cccccc";
        c.callsign = "UAL88";
        List<Planes.Plane> both = new ArrayList<Planes.Plane>();
        both.add(a);
        both.add(c);
        long now = Math.max(a.atMs, c.atMs);
        PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, now, PlaneTransits.AHEAD_S + 30);
        List<PlaneTransits.Pass> due = PlaneTransits.all(both, null, sky, now, 0, PlaneTransits.NEAR_KM);
        check("both due", due.size() == 2, due.size() + "");
        if (due.size() == 2) {
            PlaneTransits.Pass pa = due.get(0).plane == a ? due.get(0) : due.get(1), pc = due.get(0).plane == c ? due.get(0) : due.get(1);
            System.out.println(String.format(Locale.US, "  %s: due %+.2f s, moving at %.0f° %.2f radii/s; %s: due %+.2f s, %.0f° %.2f radii/s",
                    pa.t.name, (pa.t.hereMs - T) / 1000.0, pa.paDeg, pa.speedRadii, pc.t.name, (pc.t.hereMs - T) / 1000.0, pc.paDeg, pc.speedRadii));
            check("a silhouette moving its way at its moment is it", PlaneTransits.identify(due, pa.t.hereMs + 200, pa.paDeg + 5, pa.speedRadii * 1.1) == pa, "");
            check("the other's way at the other's moment is the other", PlaneTransits.identify(due, pc.t.hereMs - 300, pc.paDeg - 8, pc.speedRadii) == pc, "");
            check("the first's moment but square to its way: not it", PlaneTransits.identify(due, pa.t.hereMs, pa.paDeg + 90, pa.speedRadii) != pa, "");
            check("half as fast: nobody", PlaneTransits.identify(due, pa.t.hereMs, pa.paDeg, pa.speedRadii * 0.5) == null, "");
            check("its size fits; a third bigger doesn't", PlaneTransits.sizeFits(pa, pa.spanRad / pa.rhoRad) && !PlaneTransits.sizeFits(pa, 1.33 * pa.spanRad / pa.rhoRad), "");
            near("its distance from its size (km)", PlaneTransits.rangeFromSize(pa, pa.spanRad) / 1000, pa.rangeM / 1000, 0.05);
            check("the plane near the Moon at its moment: it", PlaneTransits.near(both, sky, pa.t.hereMs, 0, 2) == a, "");
        }
        // three hundred planes within 150 km: how long a look ahead takes
        Random r = new Random(7);
        List<Planes.Plane> many = new ArrayList<Planes.Plane>();
        Map<String, Double> turns = new HashMap<String, Double>();
        for (int i = 0; i < 300; i++) {
            double dist = 150_000 * Math.sqrt(r.nextDouble()), dir = r.nextDouble() * 2 * Math.PI;
            double[] llh = here.place(dist * Math.sin(dir), dist * Math.cos(dir), 2000 + r.nextDouble() * 10000);
            Planes.Plane p = plane(llh[0], llh[1], llh[2], 120 + r.nextDouble() * 140, r.nextDouble() * 360, (r.nextDouble() - 0.5) * 3000, now - r.nextInt(8000), "B738");
            p.hex = String.format(Locale.US, "%06x", i);
            many.add(p);
            turns.put(p.hex, r.nextDouble() < 0.1 ? 0.5 : 0.0);
        }
        long c0 = System.nanoTime();
        List<PlaneTransits.Pass> l = PlaneTransits.all(many, turns, sky, now, 0.7, PlaneTransits.NEAR_KM);
        double secs = (System.nanoTime() - c0) / 1e9;
        System.out.println(String.format(Locale.US, "  300 planes within 150 km: %d passes within 5 km in the next 5 minutes [%.2f s]", l.size(), secs));
        check("300 planes looked ahead in under a second here", secs < 1.0, String.format(Locale.US, "%.2f s", secs));

        // a busy sky close by (climbing, descending, some turning, all a few seconds old): every pass's "from here" the slow way
        many.clear();
        turns.clear();
        for (int i = 0; i < 1500; i++) {
            double dist = 30_000 * Math.sqrt(r.nextDouble()), dir = r.nextDouble() * 2 * Math.PI;
            double[] llh = here.place(dist * Math.sin(dir), dist * Math.cos(dir), 1500 + r.nextDouble() * 10500);
            Planes.Plane p = plane(llh[0], llh[1], llh[2], 90 + r.nextDouble() * 170, r.nextDouble() * 360, (r.nextDouble() - 0.5) * 4000, now - r.nextInt(8000), "B738");
            p.hex = String.format(Locale.US, "%06x", i);
            many.add(p);
            turns.put(p.hex, r.nextDouble() < 0.15 ? (r.nextDouble() - 0.5) : 0.0);
        }
        l = PlaneTransits.all(many, turns, sky, now, 0.7, PlaneTransits.NEAR_KM);
        boolean sorted = true;
        for (int i = 1; i < l.size(); i++) sorted &= l.get(i).t.timeMs >= l.get(i - 1).t.timeMs;
        check("a busy sky within 30 km: passes found, soonest first", l.size() >= 10 && sorted, l.size() + " passes");
        int looked = 0, agree = 0, crossings = 0;
        StringBuilder worst = new StringBuilder();
        for (PlaneTransits.Pass s : l) {
            // the ones that come near the Moon from here (the rest pass it by degrees, a quarter-minute away)
            if (looked >= 12 || s.t.missRadii > 4) continue;
            looked++;
            long w = Math.round((s.anyS + 2) * 1000);
            Look o = look(s.plane, 0.7, s.turnDegS, MOON, LAT, LON, H_M, s.t.hereMs - w, s.t.hereMs + w, 2);
            boolean ok = Math.abs(o.best - s.t.missRadii) <= 0.02 + 0.01 * s.t.missRadii && Math.abs(o.at - s.t.hereMs) <= 30;
            if (ok) agree++;
            else worst.append(String.format(Locale.US, " [%s: %.3f vs %.3f radii, %+d ms]", s.plane.hex, s.t.missRadii, o.best, o.at - s.t.hereMs));
            if (o.best < 1) crossings++;
        }
        check("each pass near the Moon from here as the slow way sees it (how near the middle, and when)", agree == looked && looked >= 3,
                agree + " of " + looked + ", " + crossings + " crossing here" + worst);
    }

    // ------------------------------------------------------------------------------------------------
    // 6b: what a burst's flyers were, the cards they earn, the badge

    /** A flyer as the finder would give it for a pass: its middle {@code lateS} after the pass said, {@code missRadii} off, its own size. */
    static TransitSilhouette.Flyer flyerFor(PlaneTransits.Pass s, double upPa, double rPx, long zeroMs, double lateS, double missRadii, boolean whole) {
        TransitSilhouette.Flyer f = new TransitSilhouette.Flyer();
        f.predicted = true;
        f.whole = whole;
        f.dirDeg = MoonGeo.norm360(s.paDeg - upPa);
        f.speedPx = s.speedRadii * rPx;
        double a = Math.toRadians(f.dirDeg);
        f.vx = -Math.sin(a) * f.speedPx;
        f.vy = -Math.cos(a) * f.speedPx;
        f.ux = f.vx / f.speedPx;
        f.uy = f.vy / f.speedPx;
        f.nx = -f.uy;
        f.ny = f.ux;
        f.midS = (s.t.hereMs - zeroMs) / 1000.0 + lateS;
        f.missPx = missRadii * rPx;
        f.spanPx = s.spanRad / s.rhoRad * rPx;
        f.lengthPx = s.lengthRad / s.rhoRad * rPx;
        double half = (rPx + f.lengthPx / 2) / f.speedPx;
        f.firstS = f.midS - half;
        f.lastS = f.midS + half;
        // its middle at time 0: missPx to the side of the disk's middle (100, 100) at midS
        f.x0 = 100 + f.nx * f.missPx - f.vx * f.midS;
        f.y0 = 100 + f.ny * f.missPx - f.vy * f.midS;
        return f;
    }

    static void catches() {
        System.out.println("== what a burst's flyers were, and the Sky Hunt cards they earn");
        PlaneTransits.Here here = new PlaneTransits.Here(LAT, LON, H_M);
        long T = when(MOON, 40, from(), true);
        double[] b = body(MOON, T, LAT, LON);
        Planes.Plane a = onLine(here, MOON, T, 0, 0, 10000, 240, b[1] + 90, 0, 0, 60, 0, "B738");
        Planes.Plane c = onLine(here, MOON, T + 1500, 30, 0, 11000, 250, b[1] - 40, 0, 0, 61.5, 0, "B77W");
        a.hex = "aaaaaa";
        a.callsign = "DAL1234";
        c.hex = "cccccc";
        c.callsign = "UAL88";
        List<Planes.Plane> both = new ArrayList<Planes.Plane>();
        both.add(a);
        both.add(c);
        long now = Math.max(a.atMs, c.atMs);
        PlaneTransits.Sky sky = new PlaneTransits.Sky(MOON, here, now, PlaneTransits.AHEAD_S + 30);
        List<PlaneTransits.Pass> due = PlaneTransits.all(both, null, sky, now, 0.7, PlaneTransits.NEAR_KM);
        if (due.size() != 2) {
            check("both due for the catches", false, due.size() + "");
            return;
        }
        PlaneTransits.Pass pa = due.get(0).plane == a ? due.get(0) : due.get(1), pc = due.get(0).plane == c ? due.get(0) : due.get(1);
        double upPa = 20, r = 60;
        long zero = T - 4000;
        // the plane, 0.3 s late, a tenth of the radius off the middle, all of it seen
        TransitSilhouette.Result res = new TransitSilhouette.Result();
        res.r = r;
        res.flyers.add(flyerFor(pa, upPa, r, zero, 0.3, 0.1, true));
        TransitCatch k = TransitCatch.of(res, MOON, upPa, zero, due);
        TransitCatch.Seen s = k.plane();
        check("the flyer is the plane due then, going its way at its speed", s != null && s.pass == pa, s == null ? "none" : s.pass == null ? "a mystery" : s.pass.t.name);
        if (s == null || s.pass == null) return;
        near("0.3 s late", s.earlyS, -0.3, 0.002);
        check("its size fits the plane's, and says how far it was (within 1%)", s.sizeFits && Math.abs(s.sizeRangeM / pa.rangeM - 1) < 0.01,
                String.format(Locale.US, "%.2f km, the networks %.2f km", s.sizeRangeM / 1000, pa.rangeM / 1000));
        List<String> cards = k.cards(0, true, false);
        check("the cards: across the Moon, through the middle, on the dot, measured; not walked, not a jumbo",
                cards.contains("transit:moonplane") && cards.contains("transit:bullseye") && cards.contains("transit:ontime")
                        && cards.contains("transit:measured") && !cards.contains("transit:walker") && !cards.contains("transit:giant")
                        && !cards.contains("transit:mystery") && !cards.contains("transit:double"), cards.toString());
        check("... walked 80 m into the strip: the walker's too", k.cards(80, true, false).contains("transit:walker")
                && !k.cards(80, false, false).contains("transit:walker") && !k.cards(40, true, false).contains("transit:walker"), "");
        System.out.println("  \"" + k.headline() + "\" " + k.story("from Atlanta to Boston", pa));
        check("the headline names it", k.headline().equals("Delta 1234 across the Moon!"), k.headline());
        // the other plane too, 1.5 s later, and a speck going the wrong way
        res.flyers.add(flyerFor(pc, upPa, r, zero, -0.8, 0.5, false));
        TransitSilhouette.Flyer odd = flyerFor(pa, upPa + 90, r, zero, 0.5, 0.3, true);
        odd.predicted = false;
        res.flyers.add(odd);
        TransitCatch k2 = TransitCatch.of(res, MOON, upPa, zero, due);
        cards = k2.cards(0, false, false);
        check("two planes and a mystery flyer: each named, two in one, the wide-body's giant card, the mystery's",
                k2.seen.get(0).pass == pa && k2.seen.get(1).pass == pc && k2.seen.get(2).pass == null && cards.contains("transit:double")
                        && cards.contains("transit:giant") && cards.contains("transit:mystery"), cards.toString());
        check("... the one not all seen: no size, no measured card from it", Double.isNaN(k2.seen.get(1).sizeRangeM), "");
        // the sky's up unknown: still named by the moment and the speed
        TransitCatch k3 = TransitCatch.of(res, MOON, Double.NaN, zero, due);
        check("with the sky's up unknown, named by the moment and speed", k3.seen.get(0).pass == pa, "");
        // nothing due: a mystery
        TransitCatch k4 = TransitCatch.of(res, MOON, upPa, zero, new ArrayList<PlaneTransits.Pass>());
        check("nothing due: a mystery flyer, worth only its own card", k4.plane() == null && k4.cards(100, true, true).size() == 1
                && k4.cards(100, true, true).contains("transit:mystery") && k4.headline().startsWith("A mystery flyer"), k4.cards(100, true, true).toString());
        // the Sun: its own card, and a sunspot on the track
        TransitCatch k5 = TransitCatch.of(res, SUN, upPa, zero, due);
        List<double[]> spots = new ArrayList<double[]>();
        TransitSilhouette.Flyer f0 = res.flyers.get(0);
        spots.add(new double[]{f0.x0 + f0.vx * f0.midS + 0.5 * f0.spanPx * f0.nx, f0.y0 + f0.vy * f0.midS + 0.5 * f0.spanPx * f0.ny});
        List<double[]> far = new ArrayList<double[]>();
        far.add(new double[]{f0.x0 + f0.vx * f0.midS + 3 * f0.spanPx * f0.nx, f0.y0 + f0.vy * f0.midS + 3 * f0.spanPx * f0.ny});
        boolean on = TransitCatch.passes(f0, spots), off = TransitCatch.passes(f0, far);
        cards = k5.cards(0, false, on);
        check("across the Sun: its card, and a sunspot half a span from the track meets it (three spans off doesn't)",
                cards.contains("transit:sunplane") && !cards.contains("transit:moonplane") && cards.contains("transit:sunspot") && on && !off, cards.toString());
        // a plane coming in to land, bigger than the disk
        PlaneTransits.Here h2 = new PlaneTransits.Here(LAT, LON, H_M);
        Planes.Plane low = onLine(h2, MOON, T, 0, 0, 1000, 75, b[1] + 90, 0, 0, 30, 0, "A320");
        low.hex = "dddddd";
        low.callsign = "JBU5";
        List<Planes.Plane> one = new ArrayList<Planes.Plane>();
        one.add(low);
        List<PlaneTransits.Pass> d2 = PlaneTransits.all(one, null, new PlaneTransits.Sky(MOON, here, low.atMs, PlaneTransits.AHEAD_S + 30), low.atMs, 0.7,
                PlaneTransits.NEAR_KM);
        if (d2.size() == 1) {
            TransitSilhouette.Result rl = new TransitSilhouette.Result();
            rl.r = r;
            rl.flyers.add(flyerFor(d2.get(0), upPa, r, zero, 0.1, 0.3, true));
            List<String> lc = TransitCatch.of(rl, MOON, upPa, zero, d2).cards(0, false, false);
            check("a plane 1 km up, bigger than the Moon: the lander's card", lc.contains("transit:lander"),
                    String.format(Locale.US, "%.2f of the disk; %s", rl.flyers.get(0).spanPx / (2 * r), lc));
        } else {
            check("the landing plane due", false, d2.size() + "");
        }

        // the cards in the deck, with the notes' points, and the badge
        BrightStars stars;
        try {
            stars = SimRunner.loadCatalog();
        } catch (java.io.IOException e) {
            check("the star catalogue, for the deck", false, e.toString());
            return;
        }
        SkyWindow.Sky ws = SkyWindow.sky(new SkyWindow.Catalogue(stars), T, LAT, LON, true);
        SkyHunt.Deck deck = SkyHunt.deck(ws, stars);
        String[][] want = {{"moonplane", "100"}, {"sunplane", "150"}, {"bullseye", "120"}, {"giant", "150"}, {"lander", "60"}, {"walker", "80"},
                {"ontime", "50"}, {"measured", "100"}, {"sunspot", "200"}, {"double", "300"}, {"mystery", "15"}, {"station", "300"}};
        int right = 0;
        for (String[] w : want) {
            SkyHunt.Card cd = deck.get("transit:" + w[0]);
            if (cd != null && cd.set == SkyHunt.Set.TRANSITS && cd.points == Integer.parseInt(w[1])) right++;
        }
        check("the Transits set: the notes' eleven cards and the station's, each with its points", right == want.length
                && deck.of(SkyHunt.Set.TRANSITS).size() == want.length, right + " of " + want.length + ", " + deck.of(SkyHunt.Set.TRANSITS).size() + " in the set");
        SkyHunt hunt = new SkyHunt();
        java.util.TimeZone tz = java.util.TimeZone.getTimeZone("America/New_York");
        boolean early = false;
        String[] steps = {"transit:moonplane", "transit:sunplane", "day:transit"};
        SkyHunt.Outcome last = null;
        for (int i = 0; i < steps.length; i++) {
            last = hunt.caught(deck, deck.get(steps[i]), T + i * 60_000L, false, tz, null);
            if (i < steps.length - 1) for (SkyHunt.Badge bd : last.badges) early |= "transits".equals(bd.id);
        }
        boolean got = false;
        if (last != null) for (SkyHunt.Badge bd : last.badges) got |= "transits".equals(bd.id);
        check("the Transit Hunter badge: a plane across the Moon, one across the Sun and a station across the Sun (not before)", got && !early, "");
        SkyHunt hunt2 = new SkyHunt();
        hunt2.caught(deck, deck.get("transit:moonplane"), T, false, tz, null);
        hunt2.caught(deck, deck.get("transit:sunplane"), T + 60_000, false, tz, null);
        SkyHunt.Outcome o2 = hunt2.caught(deck, deck.get("transit:station"), T + 120_000, false, tz, null);
        boolean got2 = false;
        for (SkyHunt.Badge bd : o2.badges) got2 |= "transits".equals(bd.id);
        check("... or the station across the Moon", got2, "");
    }

    // ------------------------------------------------------------------------------------------------
    // 7: the silhouette finder on simulated bursts

    /** The 5x's plate scale (arcseconds a binned pixel, as the research notes have it: the Moon 117 px across). */
    static final double SCALE = 16.0;

    /**
     * A flyer drawn in front of the disk: a plane's shape (fuselage, swept wings, tail) {@code spanPx} across its motion
     * and {@code lengthPx} along it, or a bird's round speck; its middle at (px0, py0) at time 0 against the disk's
     * middle (px, the disk's own frame) moving (vx, vy) px a second; how opaque (1 black; 0.4 grey and −0.3 lighter for
     * a plane by day); seen only between tFrom and tTo.
     */
    static final class Sil {
        double spanPx, lengthPx, opacity = 1, px0, py0, vx, vy, tFrom = -1e9, tTo = 1e9;
        boolean bird;

        double speed() {
            return Math.hypot(vx, vy);
        }

        /** When its middle is nearest the disk's middle (s). */
        double mid() {
            return -(px0 * vx + py0 * vy) / (vx * vx + vy * vy);
        }

        boolean inside(double u, double v) {
            if (bird) return u * u + v * v <= spanPx * spanPx / 4;
            double L = lengthPx, S = spanPx, av = Math.abs(v);
            if (Math.abs(u) <= L / 2 && av <= 0.053 * S) return true;
            if (av <= S / 2) {
                double f = av / (S / 2), chord = 0.2 * L * (1 - f) + 0.06 * L * f, le = 0.08 * L - 0.45 * L * av / S;
                if (u <= le && u >= le - chord) return true;
            }
            if (av <= 0.17 * S) {
                double f = av / (0.17 * S), chord = 0.1 * L * (1 - f) + 0.045 * L * f, le = -0.36 * L - 0.55 * L * av / S;
                if (u <= le && u >= le - chord) return true;
            }
            return false;
        }

        /** How much of the light it takes at (rx, ry) (px from the disk's middle, its frame) at {@code t}, blurred by {@code sigma}. */
        double at(double rx, double ry, double t, double sigma) {
            if (t < tFrom || t > tTo) return 0;
            double cx = px0 + vx * t, cy = py0 + vy * t, reach = 0.6 * Math.max(spanPx, lengthPx) + 3 * sigma + 2;
            if (Math.abs(rx - cx) > reach || Math.abs(ry - cy) > reach) return 0;
            double sp = speed(), ux = vx / sp, uy = vy / sp;
            double s = Math.sqrt(sigma * sigma + 1 / 12.0), sum = 0, wsum = 0;
            for (int j = -2; j <= 2; j++) {
                for (int i = -2; i <= 2; i++) {
                    double wt = Math.exp(-0.32 * (i * i + j * j));
                    double dx = rx + 0.8 * s * i - cx, dy = ry + 0.8 * s * j - cy;
                    if (inside(dx * ux + dy * uy, -dx * uy + dy * ux)) sum += wt;
                    wsum += wt;
                }
            }
            return sum / wsum;
        }
    }

    /** A hand-held burst through a frozen crop: the frames, and each one's {Moon's middle in the crop x, y, turn}. */
    static final class SimBurst {
        final List<MoonStack.Frame> frames = new ArrayList<MoonStack.Frame>();
        final List<double[]> where = new ArrayList<double[]>();
    }

    /**
     * A burst at 30 frames a second, as {@link MoonshotTest#shoot} has the hand (its wander, tremor and roll, each
     * frame's blur), {@code shake} times as much, the crop held still (as the plane burst has it), the flyers in front.
     */
    static SimBurst shoot(MoonSim sim, int n, int crop, long seed, List<Sil> sils, double shake, double electrons) {
        Random r = new Random(seed);
        SimBurst b = new SimBurst();
        double X = 2040.3, Y = 1530.7, rot = 0;
        int x0 = 2 * (int) Math.round((X - crop / 2.0) / 2), y0 = 2 * (int) Math.round((Y - crop / 2.0) / 2);
        int[] cfa = {0, 1, 1, 2};
        double e0 = sim.electrons;
        sim.electrons = electrons;
        for (int i = 0; i < n; i++) {
            double t = i / 30.0;
            X += 0.8 / 30 + 0.12 * shake * r.nextGaussian();
            Y += 0.3 / 30 + 0.12 * shake * r.nextGaussian();
            double mx = X + shake * (0.35 * Math.sin(2 * Math.PI * 9.1 * t + 0.4) + 0.2 * Math.sin(2 * Math.PI * 11.3 * t + 1.3));
            double my = Y + shake * (0.3 * Math.sin(2 * Math.PI * 8.7 * t + 2.1) + 0.25 * Math.sin(2 * Math.PI * 12.1 * t));
            rot += 0.012 * r.nextGaussian();
            double u = r.nextDouble();
            double blur = u < 0.6 ? 0.2 + 0.3 * r.nextDouble() : u < 0.9 ? 0.6 + 0.4 * r.nextDouble() : 1.2 + 0.6 * r.nextDouble();
            double gain = 0.9 * (1 + 0.01 * r.nextGaussian());
            double a = -rot * Math.PI / 180, cs = Math.cos(a), sn = Math.sin(a), sb = Math.sqrt(blur * blur + 0.25);
            short[] raw = new short[crop * crop];
            for (int j = 0; j < crop; j++) {
                for (int k = 0; k < crop; k++) {
                    int XX = x0 + k, YY = y0 + j, c = cfa[(YY & 1) * 2 + (XX & 1)];
                    double e = sim.light(c, XX, YY, mx, my, rot, blur) * sim.camRgb[c] * sim.electrons * gain;
                    if (sils != null) {
                        double dx = XX - mx, dy = YY - my, rx = dx * cs + dy * sn, ry = -dx * sn + dy * cs;
                        for (Sil s : sils) {
                            double occ = s.at(rx, ry, t, sb);
                            if (occ > 0) e *= 1 - s.opacity * occ;
                        }
                    }
                    e += Math.sqrt(Math.max(0, e) + sim.readE * sim.readE) * r.nextGaussian();
                    long dn = Math.round(e / sim.ePerDn + sim.black);
                    raw[j * crop + k] = (short) Math.max(0, Math.min(sim.white, dn));
                }
            }
            MoonStack.Frame f = new MoonStack.Frame(raw, crop, crop, x0, y0, (long) (t * 1e9));
            f.upPa = sim.upPa - rot;
            b.frames.add(f);
            b.where.add(new double[]{mx - x0, my - y0, rot});
        }
        sim.electrons = e0;
        return b;
    }

    /** A plane crossing: {@code dirDeg} its way (degrees counterclockwise from up), passing {@code missPx} from the middle, due at {@code dueS}. */
    static Sil plane(double spanPx, double lengthPx, double speedPx, double dirDeg, double missPx, double dueS, double opacity) {
        Sil s = new Sil();
        s.spanPx = spanPx;
        s.lengthPx = lengthPx;
        s.opacity = opacity;
        double a = Math.toRadians(dirDeg);
        s.vx = -Math.sin(a) * speedPx;
        s.vy = -Math.cos(a) * speedPx;
        // at the moment it's due, its middle is missPx to the side of the disk's
        double ux = s.vx / speedPx, uy = s.vy / speedPx;
        double mx = -uy * missPx, my = ux * missPx;
        s.px0 = mx - s.vx * dueS;
        s.py0 = my - s.vy * dueS;
        return s;
    }

    /** What the prediction would say of a plane, a little off as predictions are. */
    static TransitSilhouette.Hint hint(Sil s, double rPx, double dirErr, double speedErr, double dueErr) {
        TransitSilhouette.Hint h = new TransitSilhouette.Hint();
        h.dirDeg = Math.toDegrees(Math.atan2(-s.vx, -s.vy)) + dirErr;
        h.speedPx = s.speed() * (1 + speedErr);
        h.dueS = s.mid() + dueErr;
        h.sigmaS = 0.8;
        h.spanPx = s.spanPx;
        h.lengthPx = s.lengthPx;
        h.rPx = rPx;
        return h;
    }

    /** The truth's way in the reference frame's picture (the hand's roll then turns it). */
    static double dirIn(Sil s, double rotDeg) {
        double a = -rotDeg * Math.PI / 180, ca = Math.cos(a), sa = Math.sin(a);
        double px = s.vx * ca - s.vy * sa, py = s.vx * sa + s.vy * ca;
        return MoonGeo.norm360(Math.toDegrees(Math.atan2(-px, -py)));
    }

    /** One burst through the finder, checked against the truth (null: none should be found as the plane). */
    static TransitSilhouette.Result burst(String name, MoonSim sim, SensorSpec spec, int n, long seed, double shake, double electrons, Sil truth,
                                          List<Sil> others, TransitSilhouette.Hint hint, int[] found, int[] tried) {
        return burst(name, sim, spec, n, seed, shake, electrons, truth, others, hint, found, tried, true);
    }

    static TransitSilhouette.Result burst(String name, MoonSim sim, SensorSpec spec, int n, long seed, double shake, double electrons, Sil truth,
                                          List<Sil> others, TransitSilhouette.Hint hint, int[] found, int[] tried, boolean expectWhole) {
        int crop = 2 * (int) Math.round(2.5 * sim.rPx);
        List<Sil> all = new ArrayList<Sil>();
        if (truth != null) all.add(truth);
        if (others != null) all.addAll(others);
        long c0 = System.nanoTime();
        SimBurst b = shoot(sim, n, crop, seed, all, shake, electrons);
        double made = (System.nanoTime() - c0) / 1e9;
        c0 = System.nanoTime();
        TransitSilhouette.Source src = TransitSilhouette.source(b.frames, spec);
        TransitSilhouette.Result res = TransitSilhouette.find(src, hint, Progress.NONE);
        double secs = (System.nanoTime() - c0) / 1e9;
        TransitSilhouette.Flyer f = res.plane();
        System.out.println(String.format(Locale.US, "-- %s: %d frames %dx%d [drawn %.1f s, searched %.1f s]", name, n, crop, crop, made, secs));
        for (TransitSilhouette.Flyer x : res.flyers) System.out.println("  found " + x);
        if (truth == null) return res;
        if (tried != null) tried[0]++;
        check(name + ": found", f != null, res.flyers.size() + " flyers");
        if (f == null) {
            System.out.println("  " + res.log);
            return res;
        }
        if (found != null) found[0]++;
        double dt = 1 / 30.0, mid = truth.mid(), rot = b.where.get(res.reference)[2];
        check(name + ": nearest the middle within 2 frames", Math.abs(f.midS - mid) <= 2 * dt,
                String.format(Locale.US, "%+.0f ms of %.3f s (%.2f frames)", (f.midS - mid) * 1000, mid, (f.midS - mid) / dt));
        check(name + ": its way within 5°", Math.abs(MoonGeo.norm180(f.dirDeg - dirIn(truth, rot))) <= 5,
                String.format(Locale.US, "%.2f° off", MoonGeo.norm180(f.dirDeg - dirIn(truth, rot))));
        check(name + ": its speed within 5%", Math.abs(f.speedPx / truth.speed() - 1) <= 0.05,
                String.format(Locale.US, "%.0f px/s, truly %.0f", f.speedPx, truth.speed()));
        if (expectWhole) {
            check(name + ": all of it seen, its wings' span within 20%", f.whole && Math.abs(f.spanPx / truth.spanPx - 1) <= 0.2,
                    String.format(Locale.US, "%.1f px, truly %.1f (length %.1f, truly %.1f)%s", f.spanPx, truth.spanPx, f.lengthPx, truth.lengthPx,
                            f.whole ? "" : "; said not all seen"));
        } else {
            check(name + ": says it wasn't all seen (its size can't be trusted)", !f.whole,
                    String.format(Locale.US, "%.1f px, truly %.1f", f.spanPx, truth.spanPx));
        }
        check(name + ": " + (truth.opacity < 0 ? "lighter" : "darker") + " than the disk", f.bright == truth.opacity < 0, "");
        // the strobe: one silhouette every k frames (the frames it takes to fly its own length) while its middle is well on the disk
        int[] count = new int[1];
        TransitSilhouette.strobe(src, res, f, count);
        int k = Math.max(1, (int) Math.ceil(f.lengthPx / (f.speedPx * dt))), want = 0, from = -1;
        for (int i = 0; i < n; i++) {
            double t = i * dt, x = truth.px0 + truth.vx * t, y = truth.py0 + truth.vy * t, d = Math.hypot(x, y);
            if (d > sim.rPx + truth.lengthPx / 2) continue;
            if (from < 0) from = i;
            if ((i - from) % k == 0 && d <= sim.rPx - 0.25 * Math.min(truth.spanPx, truth.lengthPx)) want++;
        }
        check(name + ": the strobe holds as many as it should (±1)", Math.abs(count[0] - want) <= 1, count[0] + ", want " + want + " (every " + k + " frames)");
        int[] gif = TransitSilhouette.gifFrames(res, f, 105);
        double contact = 2 * Math.sqrt(Math.max(0, Math.pow(sim.rPx + truth.lengthPx / 2, 2) - Math.pow(Math.abs(cross(truth)), 2))) / truth.speed();
        int gifWant = Math.min(105, (int) Math.round((contact + 1) * 30));
        check(name + ": the GIF from half a second before it touches to half a second after it leaves", Math.abs(gif.length - gifWant) <= 3,
                gif.length + " frames, want about " + gifWant);
        return res;
    }

    /** Which side of its track (the sign of {@link #plane}'s miss) is towards the lit side ({@code litDeg}, counterclockwise from up). */
    static double litSide(double dirDeg, double litDeg) {
        return Math.sin(Math.toRadians(dirDeg - litDeg)) >= 0 ? 1 : -1;
    }

    /** The truth's shape: {its area (px²), where its area's middle is along its motion from its box's middle (px)}. */
    static double[] shapeArea(Sil s) {
        double area = 0, su = 0, step = 0.05;
        for (double u = -s.lengthPx; u <= s.lengthPx; u += step) {
            for (double v = -s.spanPx; v <= s.spanPx; v += step) {
                if (!s.inside(u, v)) continue;
                area += step * step;
                su += u * step * step;
            }
        }
        return new double[]{area, area > 0 ? su / area : 0};
    }

    /** How far the truth's track passes from the middle (px, signed). */
    static double cross(Sil s) {
        double sp = s.speed();
        return (s.px0 * s.vy - s.py0 * s.vx) / sp;
    }

    static void silhouettes() {
        System.out.println("== the silhouette finder on simulated bursts");
        SensorSpec spec = MoonshotTest.spec();
        long t = MoonshotTest.find(MoonshotTest.utc(2026, 12, 1, 0, 0), 0.75, 0.97, 25);
        MoonGeo.View v = MoonGeo.view(t, LAT, LON);
        long c0 = System.nanoTime();
        MoonSim moon = new MoonSim(t, LAT, LON, SCALE, v.q - 20, 4);
        System.out.println(String.format(Locale.US, "  the Moon %.0f%% lit, %.1f px across [%.1f s to draw]", 100 * v.illum, 2 * moon.rPx, (System.nanoTime() - c0) / 1e9));
        double r = moon.rPx;
        // the lit side's way in the picture (degrees counterclockwise from up): the planes whose size is checked pass on it
        double lit = v.chi - moon.upPa;
        int[] found = new int[1], tried = new int[1];
        // a cruising airliner at night: 23 px across, 30 along, 198 px/s (the research notes' worked case at 40° up)
        Sil a = plane(23, 30, 198, 250, 0.3 * r * litSide(250, lit), 4.0, 1);
        burst("an airliner at night", moon, spec, 240, 11, 1, 1600, a, null, hint(a, r, 4, 0.08, 0.4), found, tried);
        Sil a2 = plane(23, 30, 198, 70, 0.45 * r * litSide(70, lit), 3.6, 1);
        burst("another, the other way, by a shakier hand", moon, spec, 240, 12, 2.5, 1600, a2, null, hint(a2, r, -6, -0.12, -0.6), found, tried);
        // by day: grey, and lighter than the Moon
        Sil g = plane(30, 34, 160, 130, 0.1 * r * litSide(130, lit), 3.8, 0.4);
        burst("a grey plane by day", moon, spec, 240, 13, 1, 1600, g, null, hint(g, r, 3, 0.05, 0.3), found, tried);
        Sil li = plane(26, 31, 230, 300, 0.2 * r * litSide(300, lit), 4.2, -0.3);
        burst("a sunlit plane lighter than the Moon", moon, spec, 240, 14, 1, 1600, li, null, hint(li, r, -3, 0.1, -0.3), found, tried);
        // flying straight at the Moon: slow, short along its way, its wings seen edge-on a pixel thin
        Sil s = plane(16, 7, 36, 180, 0.15 * r * litSide(180, lit), 4.5, 1);
        burst("flying at the Moon (slow and short)", moon, spec, 330, 15, 1, 1600, s, null, hint(s, r, 5, -0.1, 0.5), found, tried);
        // a faint Moon: a quarter of the light
        Sil fa = plane(20, 26, 210, 20, 0.25 * r * litSide(20, lit), 3.5, 1);
        burst("a noisy burst (a quarter of the light)", moon, spec, 240, 16, 1.5, 400, fa, null, hint(fa, r, 2, 0.05, 0.2), found, tried);
        // coming in to land: bigger than the Moon along its way, 11 px a frame
        Sil big = plane(54, 175, 331, 95, 0.12 * r * litSide(95, lit), 4.0, 1);
        burst("a plane coming in to land, longer than the Moon", moon, spec, 240, 17, 1, 1600, big, null, hint(big, r, -4, 0.1, 0.3), found, tried);
        // grazing the edge: a wing off the disk, so its size can't be told
        Sil gr = plane(23, 30, 198, 160, 0.86 * r * litSide(160, lit), 3.9, 1);
        burst("grazing the edge (a wing off the disk)", moon, spec, 240, 19, 1, 1600, gr, null, hint(gr, r, 3, 0.05, 0.2), found, tried, false);
        // the Sun through its filter, with spots
        long ts = when(SUN, 25, from(), true);
        SunGeo.View sv = SunGeo.view(ts, LAT, LON);
        MoonSim sun = SunSim.make(sv, sv.q + 15, SCALE, 4, new double[][]{{12, -25, 1.2, 2.4}, {-8, 18, 0.7, 1.5}, {20, 40, 0.5, 1.0}});
        Sil su = plane(19, 24, 150, 200, 0.4 * sun.rPx, 4.0, 1);
        burst("a plane across the Sun", sun, spec, 240, 18, 1, 1600, su, null, hint(su, sun.rPx, 3, 0.06, 0.3), found, tried);
        check("found in every burst with a plane", found[0] == tried[0], found[0] + " of " + tried[0]);

        // nothing there: the prediction was wrong
        Sil ghost = plane(23, 30, 198, 250, 0.3 * r, 4.0, 1);
        TransitSilhouette.Result none = burst("no plane came (the Moon)", moon, spec, 210, 21, 1.5, 1600, null, null, hint(ghost, r, 0, 0, 0), null, null);
        check("no plane came: nothing found at all", none.flyers.isEmpty(), none.flyers.size() + " flyers");
        TransitSilhouette.Result noneSun = burst("no plane came (the Sun)", sun, spec, 210, 22, 1.5, 1600, null, null, hint(su, sun.rPx, 0, 0, 0), null, null);
        check("... nor on the Sun", noneSun.flyers.isEmpty(), noneSun.flyers.size() + " flyers");
        // a bird: a speck crossing fast the other way for a third of a second
        Sil bird = new Sil();
        bird.bird = true;
        bird.spanPx = 4.5;
        bird.lengthPx = 4.5;
        bird.vx = 8 * r;
        bird.vy = 1.5 * r;
        bird.px0 = -1.6 * r - bird.vx * 3.0;
        bird.py0 = -0.4 * r - bird.vy * 3.0;
        bird.tFrom = 3.0;
        bird.tTo = 3.3;
        List<Sil> birds = new ArrayList<Sil>();
        birds.add(bird);
        TransitSilhouette.Result rb = burst("a bird instead of the plane", moon, spec, 210, 23, 1, 1600, null, birds, hint(ghost, r, 0, 0, 0), null, null);
        check("the bird isn't taken for the plane", rb.plane() == null, rb.flyers.size() + " flyers");

        // the photo: the Moonshot's stack of the frames without it, the plane laid on at its middle moment
        photo(moon, spec, a, 11);
    }

    /** The stacked photo with the plane laid on: darker where the plane's shape says, the size and place it says. */
    static void photo(MoonSim moon, SensorSpec spec, Sil a, long seed) {
        int crop = 2 * (int) Math.round(2.5 * moon.rPx);
        List<Sil> l = new ArrayList<Sil>();
        l.add(a);
        SimBurst b = shoot(moon, 240, crop, seed, l, 1, 1600);
        TransitSilhouette.Source src = TransitSilhouette.source(b.frames, spec);
        TransitSilhouette.Result res = TransitSilhouette.find(src, hint(a, moon.rPx, 4, 0.08, 0.4), Progress.NONE);
        TransitSilhouette.Flyer f = res.plane();
        if (f == null) {
            check("the photo's plane found", false, "");
            return;
        }
        List<MoonStack.Frame> clear = new ArrayList<MoonStack.Frame>();
        List<Integer> index = new ArrayList<Integer>();
        for (int i = 0; i < b.frames.size(); i++) {
            double t = i / 30.0;
            if (t >= f.firstS - 0.3 && t <= f.lastS + 0.3) continue;
            if (i % 2 == 0) {
                clear.add(b.frames.get(i));
                index.add(i);
            }
        }
        MoonStack.Options opt = new MoonStack.Options();
        opt.expectedRadius = moon.rPx;
        long c0 = System.nanoTime();
        MoonStack.Result st = MoonStack.stack(clear, spec, opt, Progress.NONE);
        float[] before = MoonshotTest.lum(st.r.clone(), st.g.clone(), st.b.clone());
        TransitSilhouette.overlay(st, index.get(st.reference), res, f);
        float[] after = MoonshotTest.lum(st.r, st.g, st.b);
        double secs = (System.nanoTime() - c0) / 1e9;
        int dark = 0;
        double sx = 0, sy = 0;
        for (int k = 0; k < after.length; k++) {
            if (before[k] > 0.05f && after[k] < 0.5f * before[k]) {
                dark++;
                sx += k % st.w;
                sy += k / st.w;
            }
        }
        // where its shape's area is: its box's middle, then back along its way (the swept wings and the tail are behind it)
        double[] sa = shapeArea(a), p = f.at(f.midS);
        double wantX = st.cx + st.gridS * (p[0] + sa[1] * f.ux - res.cx), wantY = st.cy + st.gridS * (p[1] + sa[1] * f.uy - res.cy);
        double area = sa[0] * st.gridS * st.gridS;
        System.out.println(String.format(Locale.US, "  the photo: %d frames stacked, %d px darkened (the plane's shape %.0f) around %.1f,%.1f (want %.1f,%.1f) [%.1f s]",
                st.used, dark, area, dark > 0 ? sx / dark : -1, dark > 0 ? sy / dark : -1, wantX, wantY, secs));
        check("the plane laid on the stacked photo: its size", dark > 0.6 * area && dark < 1.5 * area, dark + " px");
        check("... at its place", dark > 0 && Math.hypot(sx / dark - wantX, sy / dark - wantY) < 3,
                String.format(Locale.US, "%.1f px off", dark > 0 ? Math.hypot(sx / dark - wantX, sy / dark - wantY) : -1));
    }

    // ------------------------------------------------------------------------------------------------
    // for the robots (robo/Transit: the screen itself)

    /** A burst the robots hand the screen: its frames, and the Moon's radius in them (px). */
    public static final class Shot {
        public final List<MoonStack.Frame> frames;
        public final double rPx;

        Shot(List<MoonStack.Frame> frames, double rPx) {
            this.frames = frames;
            this.rPx = rPx;
        }
    }

    /**
     * For the robots: {@code n} hand-held frames at 30 a second of a Moon three-quarters lit (as the finder's own checks
     * have it; the picture's up at position angle {@code upPa}), a plane {@code spanRadii} across and {@code lengthRadii}
     * along (the Moon's radii) flying {@code dirDeg} (counterclockwise from the picture's up) at {@code speedRadii} a
     * second over the lit side, nearest the middle {@code dueS} into the burst.
     */
    public static Shot robotShot(double upPa, int n, double spanRadii, double lengthRadii, double speedRadii, double dirDeg, double dueS, long seed) {
        long t = MoonshotTest.find(MoonshotTest.utc(2026, 12, 1, 0, 0), 0.75, 0.97, 25);
        MoonGeo.View v = MoonGeo.view(t, LAT, LON);
        MoonSim moon = new MoonSim(t, LAT, LON, SCALE, upPa, 4);
        double r = moon.rPx;
        List<Sil> sils = new ArrayList<Sil>();
        sils.add(plane(spanRadii * r, lengthRadii * r, speedRadii * r, dirDeg, 0.3 * r * litSide(dirDeg, v.chi - moon.upPa), dueS, 1));
        SimBurst b = shoot(moon, n, 2 * (int) Math.round(2.5 * r), seed, sils, 1, 1600);
        return new Shot(b.frames, r);
    }

    /**
     * For the robots: an A321 whose centre line passes (offE, offN) metres from the place (lat, lon, hM over the
     * ellipsoid) as the body's middle at {@code T}, {@code upM} over the place, flying {@code trackFromBody} degrees
     * clockwise of the body's azimuth at {@code v} m/s; its fix {@code aheadS} seconds before T.
     */
    public static Planes.Plane robotPlane(double lat, double lon, double hM, int body, long T, double offE, double offN, double upM, double v,
                                          double trackFromBody, double aheadS) {
        PlaneTransits.Here here = new PlaneTransits.Here(lat, lon, hM);
        return onLine(here, body, T, offE, offN, upM, v, body(body, T, lat, lon)[1] + trackFromBody, 0, 0, aheadS, 0, "A321");
    }

    public static void main(String[] args) {
        // "finder": only the silhouette finder's bursts (they take the longest); "catches": only the naming of catches
        String only = args.length > 0 ? args[0] : "";
        if (only.isEmpty()) {
            formulas();
            onTheLine();
            lines();
            walk();
            trust();
            errors();
            lag();
            naming();
        }
        if (only.isEmpty() || "catches".equals(only)) catches();
        if (only.isEmpty() || "finder".equals(only)) silhouettes();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
