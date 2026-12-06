package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.PlaneTransits;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.Refraction;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SunGeo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The Plane Transit Hunter (3.10) checked the slow way.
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

    public static void main(String[] args) {
        formulas();
        onTheLine();
        lines();
        walk();
        trust();
        errors();
        lag();
        naming();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
