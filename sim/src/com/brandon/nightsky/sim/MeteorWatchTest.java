package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.EyeCount;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.MeteorWatch;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyReading;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * Meteor Watch (3.10), off the phone. The rates against numbers worked by hand from the IMO's formulas (ZHR 150 with the
 * radiant 70° up: about 87 an hour under stars to 6.0, 34 to 5.0, 13 to 4.0); Orion's box counted again from stars.csv
 * a different way from the code's (a flat map where its sides are straight lines) and the darkness from a count; meteors
 * drawn from known radiants at known times and places (the Geminids from 40°N on their peak night, the Quadrantids, the
 * Perseids from London, the eta-Aquariids from Sydney), each put on a phone's screen held up at it, swiped with the kind
 * of error a remembered path has, and named again: the right shower, the backwards swipes asked about, random swipes
 * rarely taken for Geminids; the quarter hours of a watch with a pause and a darker sky counted in by hand; a whole
 * night's Poisson count giving back its ZHR within two sigma; the sky readings' log; and the watch kept, listed and
 * carded.
 * <p>
 * Usage: MeteorWatchTest
 */
public final class MeteorWatchTest {
    static int failed;
    static final double LAT = 40.0, LON = -75.0, DEG = Astro.DEG;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");
    /** The phone's window: the Pixel's screen in pixels, its focal length, and pixels to a dp. */
    static final int W = 1344, H = 2992;
    static final double F = 1400, PX_PER_DP = 3.0;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        rates();
        orion(stars);
        swipes();
        blocks();
        poisson();
        readings();
        keeping();
        eyeCount();
        hunt(stars);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------

    static void rates() {
        System.out.println("== the rates: the IMO's HR = ZHR sin h / (F r^(6.5 - LM)), worked by hand");
        // by hand: 150 sin 70° = 140.9539; 2.6^0.5 = 1.612452, 2.6^1.5 = 4.192374, 2.6^2.5 = 10.900172
        double hr6 = MeteorWatch.hourlyRate(150, 70, 2.6, 6.0, 0), hr5 = MeteorWatch.hourlyRate(150, 70, 2.6, 5.0, 0),
                hr4 = MeteorWatch.hourlyRate(150, 70, 2.6, 4.0, 0);
        check("ZHR 150, radiant 70° up, stars to 6.0: 87.4 an hour", Math.abs(hr6 - 87.416) < 0.01, f(hr6));
        check("stars to 5.0: 33.6 an hour", Math.abs(hr5 - 33.622) < 0.01, f(hr5));
        check("stars to 4.0: 12.9 an hour", Math.abs(hr4 - 12.931) < 0.01, f(hr4));
        check("each magnitude darker: 2.6 times the Geminids (\"a darker sky triples your meteors\")",
                Math.abs(hr6 / hr5 - 2.6) < 1e-9 && Math.abs(hr5 / hr4 - 2.6) < 1e-9, f(hr6 / hr5));
        double hrK = MeteorWatch.hourlyRate(150, 70, 2.6, 6.0, 0.2);
        check("a fifth of the sky behind cloud: F = 1.25, 69.9 an hour", Math.abs(hrK - 69.933) < 0.01, f(hrK));
        check("no meteors from a radiant below the horizon", MeteorWatch.hourlyRate(150, -3, 2.6, 6.0, 0) == 0, "");
        double spo65 = MeteorWatch.sporadicRate(6.5, 0), spo5 = MeteorWatch.sporadicRate(5.0, 0);
        check("lone meteors: 10 an hour under a perfect sky, 1.92 under stars to 5.0 (10 / 3^1.5)",
                Math.abs(spo65 - 10) < 1e-9 && Math.abs(spo5 - 1.9245) < 0.0005, f(spo65) + ", " + f(spo5));
        // by hand: 34 x 4.192374 / 0.9396926 = 151.69, give or take 151.69 / √34 = 26.0
        double z = MeteorWatch.zhr(34, 1.0, 70, 2.6, 5.0, 0);
        check("34 Geminids in an hour, radiant 70° up, stars to 5.0: your ZHR 152", Math.abs(z - 151.69) < 0.01, f(z));
        check("100 meteors at the rate HR gives back ZHR 150", Math.abs(MeteorWatch.zhr(100, 100 / hr5, 70, 2.6, 5.0, 0) - 150) < 1e-9, "");
        check("the IMO's radiant sizes: 7° to 15° out, 8.5° at 30°, 10° at 50°, 11.5° from 70°, even between",
                MeteorWatch.radiantSize(5) == 7 && MeteorWatch.radiantSize(15) == 7 && Math.abs(MeteorWatch.radiantSize(22.5) - 7.75) < 1e-12
                        && MeteorWatch.radiantSize(30) == 8.5 && Math.abs(MeteorWatch.radiantSize(40) - 9.25) < 1e-12
                        && MeteorWatch.radiantSize(50) == 10 && MeteorWatch.radiantSize(70) == 11.5 && MeteorWatch.radiantSize(95) == 11.5, "");

        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        long nine = MoonshotTest.utc(2026, 12, 14, 2, 0), two = MoonshotTest.utc(2026, 12, 14, 7, 0);
        double h9 = MeteorWatch.radiantAltDeg(gem, nine, LAT, LON), h2 = MeteorWatch.radiantAltDeg(gem, two, LAT, LON);
        check("Geminid radiant from 40°N 75°W: about 31° up at 9 PM, 83° at 2 AM (the note; a degree or two more as seen)",
                h9 > 29 && h9 < 35 && h2 > 80 && h2 < 87, f(h9) + "°, " + f(h2) + "°");
        List<MeteorShowers.Shower> now = MeteorWatch.watchable(nine, LAT);
        check("the Geminids worth a watch on their night from 40°N, first", !now.isEmpty() && now.get(0) == gem, now.toString());
        MeteorShowers.Shower pup = MeteorShowers.byCode("PUP");
        List<MeteorShowers.Shower> sydney = MeteorWatch.watchable(nine, -33.9);
        check("not the Puppid-Velids from 40°N (their radiant never 5° up); from Sydney both", !now.contains(pup) && sydney.contains(pup)
                && sydney.contains(gem), sydney.toString());
        check("and from today, 6 December (they began on the 4th)", MeteorWatch.watchable(MoonshotTest.utc(2026, 12, 6, 23, 0), LAT).contains(gem), "");
        check("no chip in mid-June: no big shower on", MeteorWatch.watchable(MoonshotTest.utc(2027, 6, 15, 4, 0), LAT).isEmpty(),
                MeteorWatch.watchable(MoonshotTest.utc(2027, 6, 15, 4, 0), LAT).toString());
        check("no Perseids from Sydney: their radiant never rises there", !MeteorWatch.watchable(MoonshotTest.utc(2027, 8, 12, 15, 0), -33.9)
                .contains(MeteorShowers.byCode("PER")) && MeteorWatch.watchable(MoonshotTest.utc(2027, 8, 12, 15, 0), LAT).contains(MeteorShowers.byCode("PER")), "");
        List<MeteorWatch.Expect> ex = MeteorWatch.expect(two, LAT, LON, 5.0, 0);
        double want = MeteorWatch.hourlyRate(gem.zhr(MeteorShowers.solarLongitude(Astro.jdUtc(two))), h2, 2.6, 5.0, 0);
        check("at 2 AM under stars to 5.0: the Geminids' rate, as HR has it", !ex.isEmpty() && ex.get(0).shower == gem
                && Math.abs(ex.get(0).perHour - want) < 1e-9 && ex.get(0).perHour > 20 && ex.get(0).perHour < 35, ex.isEmpty() ? "" : f(ex.get(0).perHour) + " an hour");
        double gs = MeteorWatch.typicalSpeed(gem), ls = MeteorWatch.typicalSpeed(MeteorShowers.byCode("LEO"));
        check("Geminids cross about 10° a second: slow; Leonids fast", gs > 9 && gs < 12 && MeteorWatch.speedWords(gem).contains("slow")
                && MeteorWatch.speedWords(MeteorShowers.byCode("LEO")).contains("fast"), f(gs) + "°/s, " + f(ls) + "°/s: " + MeteorWatch.speedWords(gem));
        long six = MoonshotTest.utc(2026, 12, 13, 23, 0);
        long up = MeteorWatch.climbs(gem, six, LAT, LON, 30);
        check("the radiant 30° up after dark: the first ten minutes it is", up > six && MeteorWatch.radiantAltDeg(gem, up, LAT, LON) >= 30
                        && MeteorWatch.radiantAltDeg(gem, up - 600_000L, LAT, LON) < 30, SkyWindow.clock(up, ET));
    }

    // ------------------------------------------------------------------------------------------------

    static void orion(BrightStars st) {
        System.out.println("== Orion's box, counted again from stars.csv");
        int[] corner = new int[4];
        for (int c = 0; c < 4; c++) {
            corner[c] = -1;
            for (int i = 0; i < st.n; i++) if (MeteorWatch.ORION_NAMES[c].equals(st.name[i]) && "Ori".equals(st.con[i])) corner[c] = i;
        }
        boolean found = corner[0] >= 0 && corner[1] >= 0 && corner[2] >= 0 && corner[3] >= 0;
        check("Betelgeuse, Bellatrix, Rigel and Saiph in the catalogue", found, "");
        if (!found) return;
        double worst = 0;
        double[][] cv = new double[4][];
        for (int c = 0; c < 4; c++) {
            cv[c] = star(st, corner[c]);
            double[] code = Astro.vec(MeteorWatch.ORION_BOX[c][0] * DEG, MeteorWatch.ORION_BOX[c][1] * DEG);
            worst = Math.max(worst, Astro.sep(cv[c], code) / DEG * 3600);
        }
        check("the code's corners are the catalogue's stars", worst < 1, f(worst) + "\"");
        // a flat map round the box's middle (a gnomonic one: the box's sides, great circles, are straight lines on it),
        // inside by counting the sides a ray crosses
        double[] mid = new double[3];
        for (double[] v : cv) for (int k = 0; k < 3; k++) mid[k] += v[k];
        unit(mid);
        double[] e = unit(cross(new double[]{0, 0, 1}, mid)), nn = cross(mid, e);
        double[][] poly = new double[4][];
        for (int c = 0; c < 4; c++) poly[c] = flat(cv[c], mid, e, nn);
        int[] count = new int[MeteorWatch.ORION_MAG.length];
        int disagree = 0;
        for (int i = 0; i < st.n; i++) {
            boolean isCorner = i == corner[0] || i == corner[1] || i == corner[2] || i == corner[3];
            double[] v = star(st, i);
            if (dot(v, mid) < Math.cos(40 * DEG)) continue;
            boolean in = !isCorner && inside(flat(v, mid, e, nn), poly);
            if (!isCorner && in != MeteorWatch.inOrionBox(v)) disagree++;
            if (!in) continue;
            for (int m = 0; m < count.length; m++) if (st.vmag[i] <= MeteorWatch.ORION_MAG[m] + 1e-4) count[m]++;
        }
        StringBuilder got = new StringBuilder();
        boolean same = true;
        for (int m = 0; m < count.length; m++) {
            got.append(String.format(Locale.US, "%.1f:%d ", MeteorWatch.ORION_MAG[m], count[m]));
            same &= count[m] == MeteorWatch.ORION_COUNT[m];
        }
        check("the table is the catalogue's: 4.0: 7, 4.5: 10, 5.0: 22, 5.5: 31, 6.0: 46, 6.5: 70", same, got.toString().trim());
        check("the code's inside-the-box agrees star by star", disagree == 0, disagree + " differ");
        check("22 stars counted: stars to 5.0; 7: 4.0; 46: 6.0; 70 or more: 6.5", MeteorWatch.lmFromOrion(22) == 5.0 && MeteorWatch.lmFromOrion(7) == 4.0
                && MeteorWatch.lmFromOrion(46) == 6.0 && MeteorWatch.lmFromOrion(70) == 6.5 && MeteorWatch.lmFromOrion(120) == 6.5, "");
        check("between the steps: 16 stars, 4.75; 26, 5.22", Math.abs(MeteorWatch.lmFromOrion(16) - 4.75) < 1e-9
                && Math.abs(MeteorWatch.lmFromOrion(26) - (5.0 + 0.5 * 4 / 9.0)) < 1e-9, f(MeteorWatch.lmFromOrion(26)));
        boolean mono = true, back = true;
        for (int n = 1; n <= 90; n++) mono &= MeteorWatch.lmFromOrion(n) >= MeteorWatch.lmFromOrion(n - 1);
        for (int n = 1; n <= 70; n++) back &= Math.abs(MeteorWatch.orionCount(MeteorWatch.lmFromOrion(n)) - n) < 1e-9;
        check("more stars, a darker sky; and the count back from the darkness", mono && back, "");
        double hi = MeteorWatch.lmOverhead(5.0, 90), at30 = MeteorWatch.lmOverhead(5.0, 30);
        // by hand: the air 30° up is 1.995 times as thick (Kasten and Young): a quarter magnitude more for the extra
        check("counted with Orion 30° up: 5.25 overhead; straight up, no change", Math.abs(hi - 5.0) < 0.001 && Math.abs(at30 - 5.249) < 0.003,
                f(at30));
        double alt = MeteorWatch.orionAltDeg(MoonshotTest.utc(2026, 12, 14, 3, 0), LAT, LON);
        check("Orion's box at 10 PM on the 13th from 40°N: about 41° up, two hours east of south (by hand)", alt > 37 && alt < 46, f(alt) + "°");
    }

    static double[] star(BrightStars st, int i) {
        return new double[]{st.dir[3 * i], st.dir[3 * i + 1], st.dir[3 * i + 2]};
    }

    static double[] flat(double[] v, double[] mid, double[] e, double[] n) {
        double z = dot(v, mid);
        return new double[]{dot(v, e) / z, dot(v, n) / z};
    }

    /** A point inside a polygon: an odd number of its sides crossed by a ray to the right. */
    static boolean inside(double[] p, double[][] poly) {
        boolean in = false;
        for (int i = 0, j = poly.length - 1; i < poly.length; j = i++) {
            if ((poly[i][1] > p[1]) != (poly[j][1] > p[1])
                    && p[0] < (poly[j][0] - poly[i][0]) * (p[1] - poly[i][1]) / (poly[j][1] - poly[i][1]) + poly[i][0]) in = !in;
        }
        return in;
    }

    // ------------------------------------------------------------------------------------------------

    static void swipes() {
        System.out.println("== swipes of meteors drawn from known radiants, put on a phone's screen and named again");
        double[] g = showerSwipes("GEM", MoonshotTest.utc(2026, 12, 14, 2, 0), MoonshotTest.utc(2026, 12, 14, 8, 0), LAT, LON, 500, 11);
        check("500 Geminids (10-60° out, flying away, 6° of error in the way): 80% or more named Geminids", g[0] >= 0.80, pct(g[0]));
        check("the same swiped backwards: 80% or more asked \"Did it fly the other way?\" (and none counted)", g[1] >= 0.80 && g[2] == 0,
                pct(g[1]) + ", " + (int) g[2] + " counted");
        check("the screen's points back on the sky where they were drawn (under 0.1°)", g[3] < 0.1, f(g[3]) + "°");
        double r = randomSwipes(MoonshotTest.utc(2026, 12, 14, 2, 0), MoonshotTest.utc(2026, 12, 14, 8, 0), LAT, LON, 500, 12);
        check("500 random swipes the same night: 15% or fewer taken for Geminids", r <= 0.15, pct(r));
        double[] q = showerSwipes("QUA", MoonshotTest.utc(2027, 1, 4, 8, 0), MoonshotTest.utc(2027, 1, 4, 11, 0), LAT, LON, 200, 13);
        check("200 Quadrantids before dawn on 4 January 2027 from 40°N: 80% named", q[0] >= 0.80 && q[1] >= 0.80, pct(q[0]) + ", backwards asked " + pct(q[1]));
        double[] p = showerSwipes("PER", MoonshotTest.utc(2027, 8, 12, 22, 0), MoonshotTest.utc(2027, 8, 13, 2, 0), 51.5, -0.1, 200, 14);
        check("200 Perseids from London on 12-13 August 2027: 80% named", p[0] >= 0.80 && p[1] >= 0.80, pct(p[0]) + ", backwards asked " + pct(p[1]));
        double[] a = showerSwipes("ETA", MoonshotTest.utc(2027, 5, 6, 16, 0), MoonshotTest.utc(2027, 5, 6, 19, 30), -33.9, 151.2, 200, 15);
        check("200 eta-Aquariids from Sydney before dawn on 7 May 2027: 80% named", a[0] >= 0.80 && a[1] >= 0.80, pct(a[0]) + ", backwards asked " + pct(a[1]));
    }

    /**
     * {named right, backwards asked, backwards counted (should be none), the worst end off the sky (degrees)} for
     * {@code n} of a shower's meteors at random moments (radiant 20° up or more, the Sun 12° down) between t0 and t1.
     */
    static double[] showerSwipes(String code, long t0, long t1, double lat, double lon, int n, long seed) {
        MeteorShowers.Shower s = MeteorShowers.byCode(code);
        Random rnd = new Random(seed);
        int made = 0, right = 0, asked = 0, backCounted = 0;
        double worst = 0;
        Map<String, Integer> called = new TreeMap<String, Integer>();
        for (int tries = 0; made < n && tries < 100 * n; tries++) {
            long t = t0 + (long) (rnd.nextDouble() * (t1 - t0));
            double jd = Astro.jdUtc(t);
            double[] toEnu = Astro.j2000ToEnu(jd, lat * DEG, lon * DEG), zen = mul(Rot.transpose(toEnu), new double[]{0, 0, 1});
            if (Astro.altitude(Astro.sunEnu(t, lat * DEG, lon * DEG)) / DEG > -12) continue;
            double[] rad = MeteorShowers.apparentRadiant(s.radiant(MeteorShowers.solarLongitude(jd)), zen, s.speed);
            if (alt(toEnu, rad) < 20) continue;
            // where it began, 10-60° from the radiant any way round; flying straight away from it
            double d = (10 + 50 * rnd.nextDouble()) * DEG, len = (5 + 15 * rnd.nextDouble()) * DEG;
            double[] p0 = offset(rad, d, 2 * Math.PI * rnd.nextDouble());
            double[] way = unit(sub(scale(p0, dot(rad, p0)), rad));
            // the kid's swipe: the way turned by a remembered path's error about its middle
            double[] m = go(p0, way, len / 2), wm = go(way, scale(p0, -1), len / 2);
            double delta = 6 * DEG * rnd.nextGaussian();
            double[] w2 = add(scale(wm, Math.cos(delta)), scale(cross(m, wm), Math.sin(delta)));
            double[] a = go(m, w2, -len / 2), b = go(m, w2, len / 2);
            if (alt(toEnu, a) < 12 || alt(toEnu, b) < 8) continue;
            float[] sp = onScreen(toEnu, m, a, b, rnd);
            if (sp == null) continue;
            made++;
            MeteorWatch.Swipe sw = MeteorWatch.swipe(view(mul(toEnu, m), lastRoll), sp[0], sp[1], sp[2], sp[3], t, lat, lon);
            worst = Math.max(worst, Math.max(Astro.sep(sw.a, a), Astro.sep(sw.b, b)) / DEG);
            MeteorWatch.Verdict v = MeteorWatch.attribute(sw, 5.5);
            if (v.shower == s) right++;
            String k = v.shower != null ? v.shower.code : v.other != null ? "ask " + v.other.code : "lone";
            called.put(k, called.containsKey(k) ? called.get(k) + 1 : 1);
            MeteorWatch.Swipe bs = MeteorWatch.swipe(view(mul(toEnu, m), lastRoll), sp[2], sp[3], sp[0], sp[1], t, lat, lon);
            MeteorWatch.Verdict bv = MeteorWatch.attribute(bs, 5.5);
            if (bv.shower == null && bv.other == s) asked++;
            if (bv.shower == s) backCounted++;
        }
        System.out.println(String.format(Locale.US, "  %s: %d drawn, named %s", code, made, called));
        return new double[]{right / (double) Math.max(1, made), asked / (double) Math.max(1, made), backCounted, worst};
    }

    /** The share of random swipes (anywhere 15° up or more, any way, 5-20° long) taken for Geminids. */
    static double randomSwipes(long t0, long t1, double lat, double lon, int n, long seed) {
        Random rnd = new Random(seed);
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        int made = 0, gems = 0;
        Map<String, Integer> called = new TreeMap<String, Integer>();
        for (int tries = 0; made < n && tries < 100 * n; tries++) {
            long t = t0 + (long) (rnd.nextDouble() * (t1 - t0));
            double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), lat * DEG, lon * DEG), toJ = Rot.transpose(toEnu);
            double[] e = unit(new double[]{rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()});
            if (e[2] < Math.sin(15 * DEG)) continue;
            double[] p0 = mul(toJ, e);
            double[] u = unit(cross(p0, new double[]{0, 0, 1})), v = cross(p0, u);
            double pa = 2 * Math.PI * rnd.nextDouble(), len = (5 + 15 * rnd.nextDouble()) * DEG;
            double[] way = add(scale(u, Math.cos(pa)), scale(v, Math.sin(pa)));
            double[] b = go(p0, way, len), m = go(p0, way, len / 2);
            if (alt(toEnu, b) < 8) continue;
            float[] sp = onScreen(toEnu, m, p0, b, rnd);
            if (sp == null) continue;
            made++;
            MeteorWatch.Verdict vd = MeteorWatch.attribute(MeteorWatch.swipe(view(mul(toEnu, m), lastRoll), sp[0], sp[1], sp[2], sp[3], t, lat, lon), 5.5);
            if (vd.shower == gem) gems++;
            String k = vd.shower != null ? vd.shower.code : vd.other != null ? "ask " + vd.other.code : "lone";
            called.put(k, called.containsKey(k) ? called.get(k) + 1 : 1);
        }
        System.out.println(String.format(Locale.US, "  random: %d drawn, named %s", made, called));
        return gems / (double) Math.max(1, made);
    }

    static double lastRoll;

    /**
     * The phone held up at the meteor's middle (a random turn of the screen), its ends on the screen to the nearest pixel:
     * {x0, y0, x1, y1}; null if one is off the screen or the swipe is under 40 dp.
     */
    static float[] onScreen(double[] toEnu, double[] mid, double[] a, double[] b, Random rnd) {
        lastRoll = (rnd.nextDouble() - 0.5) * 80 * DEG;
        SkyWindow.View v = view(mul(toEnu, mid), lastRoll);
        double[] pa = new double[2], pb = new double[2];
        if (!v.project(mul(toEnu, a), pa) || !v.project(mul(toEnu, b), pb)) return null;
        float x0 = Math.round(pa[0]), y0 = Math.round(pa[1]), x1 = Math.round(pb[0]), y1 = Math.round(pb[1]);
        if (!v.onScreen(x0, y0, 0) || !v.onScreen(x1, y1, 0)) return null;
        if (Math.hypot(x1 - x0, y1 - y0) < MeteorWatch.MIN_SWIPE_DP * PX_PER_DP) return null;
        return new float[]{x0, y0, x1, y1};
    }

    /** The window looking along {@code axisEnu}, the screen's top toward the sky's top (north when overhead), turned by {@code roll}. */
    static SkyWindow.View view(double[] axisEnu, double roll) {
        double[] z = unit(axisEnu.clone());
        double[] up = Math.abs(z[2]) > 0.98 ? new double[]{0, 1, 0} : new double[]{0, 0, 1};
        double[] y = unit(scale(sub(up, scale(z, dot(up, z))), -1)), x = cross(y, z);
        double c = Math.cos(roll), s = Math.sin(roll);
        double[] xr = add(scale(x, c), scale(y, s)), yr = add(scale(y, c), scale(x, -s));
        return new SkyWindow.View(W, H, F, new double[]{xr[0], yr[0], z[0], xr[1], yr[1], z[1], xr[2], yr[2], z[2]});
    }

    // ------------------------------------------------------------------------------------------------

    static void blocks() {
        System.out.println("== the quarter hours of a watch, counted in by hand");
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        // 9:07 to 10:49 PM EST on the 13th, a pause 9:40-9:50, clouds a quarter from 10:00, Orion's box counted at 10:20
        MeteorWatch.Watch w = MeteorWatch.Watch.begin(est(21, 7, 0), LAT, LON, 5.0, "a suburb", 0);
        w.pause(est(21, 40, 0));
        w.resume(est(21, 50, 0));
        w.setClouds(est(22, 0, 0), 0.25);
        w.setLm(est(22, 20, 0), 5.5, "31 stars in Orion's box");
        int[][] at = {{21, 10, 0}, {21, 14, 59}, {21, 15, 0}, {21, 31, 0}, {21, 52, 0}, {21, 59, 0}, {22, 5, 0}, {22, 5, 30}, {22, 6, 0}, {22, 44, 0}};
        for (int[] t : at) w.meteors.add(meteor(est(t[0], t[1], t[2]), "GEM"));
        w.meteors.add(meteor(est(21, 20, 0), ""));
        w.end(est(22, 49, 0));
        long now = est(23, 30, 0);
        List<MeteorWatch.Block> bs = MeteorWatch.blocks(w, gem, now);
        int[] look = {8, 15, 10, 10, 15, 15, 15, 4}, n = {2, 1, 1, 2, 3, 0, 1, 0};
        boolean shape = bs.size() == 8, quarters = true, looks = true, counts = true;
        StringBuilder got = new StringBuilder();
        for (int i = 0; i < bs.size(); i++) {
            MeteorWatch.Block b = bs.get(i);
            quarters &= b.fromMs == est(21, 0, 0) + i * 900_000L && b.toMs - b.fromMs == 900_000L;
            if (i < 8) {
                looks &= b.lookMs == look[i] * 60_000L;
                counts &= b.n == n[i];
            }
            got.append(b.lookMs / 60_000).append("min:").append(b.n).append(' ');
        }
        check("eight quarter hours of the clock, 9:00 to 11:00 PM", shape && quarters, bs.size() + "");
        check("the looking in each (8, 15, 10, 10, 15, 15, 15, 4 min: the pause and the ends cut out)", looks, got.toString().trim());
        check("the Geminids in each (one at 9:15:00 in the second; the lone one in none)", counts, "");
        check("92 minutes looking in all", w.lookingMs(now) == 92 * 60_000L, MeteorWatch.duration(w.lookingMs(now)));
        // by hand: the fifth, 10:00-10:15, 3 Geminids, 15 minutes, F = 4/3, stars to 5.0
        MeteorWatch.Block b5 = bs.get(4);
        double h5 = trueRadiantAlt(gem, (b5.fromMs + b5.toMs) / 2);
        double z5 = MeteorWatch.zhr(3, 0.25, h5, 2.6, 5.0, 0.25), byHand = 3 * (4 / 3.0) * Math.pow(2.6, 1.5) / (0.25 * Math.sin(h5 * DEG));
        check("10:00-10:15: ZHR = 3 F 2.6^1.5 / (0.25 h sin h), give or take ZHR/√3", Math.abs(b5.radiantAltDeg - h5) < 1e-6
                && Math.abs(b5.zhr - byHand) < 1e-6 * byHand && Math.abs(z5 - byHand) < 1e-6 * byHand && Math.abs(b5.err - byHand / Math.sqrt(3)) < 1e-6 * byHand,
                String.format(Locale.US, "%.1f ± %.1f, radiant %.1f° up", b5.zhr, b5.err, h5));
        MeteorWatch.Block b6 = bs.get(5);
        double h6 = trueRadiantAlt(gem, (b6.fromMs + b6.toMs) / 2);
        double ph6 = (5 / 60.0) * Math.sin(h6 * DEG) / ((4 / 3.0) * Math.pow(2.6, 1.5)) + (10 / 60.0) * Math.sin(h6 * DEG) / ((4 / 3.0) * Math.pow(2.6, 1.0));
        check("10:15-10:30: the darker sky from 10:20 counted for its 10 minutes (stars to 5.33 on average)",
                Math.abs(b6.perfectHours - ph6) < 1e-9 && Math.abs(b6.lm - (5 * 5.0 + 10 * 5.5) / 15) < 1e-9 && b6.n == 0 && b6.zhr == 0, f(b6.lm));
        check("the last, 4 minutes, too short to count; the rest count", !bs.get(7).counts() && bs.get(0).counts() && bs.get(6).counts(), "");
        MeteorWatch.Night nt = MeteorWatch.night(w, gem, now);
        double ph = 0, pred = 0;
        for (int i = 0; i < 7; i++) {
            ph += bs.get(i).perfectHours;
            pred += bs.get(i).perfectHours * gem.zhr(MeteorShowers.solarLongitude(Astro.jdUtc((Math.max(bs.get(i).fromMs, w.startMs)
                    + Math.min(bs.get(i).toMs, w.endMs)) / 2)));
        }
        check("the night: 10 Geminids over the perfect sky's hours of the seven that count, give or take ZHR/√10",
                nt.n == 10 && nt.counted == 10 && Math.abs(nt.zhr - 10 / ph) < 1e-9 * nt.zhr && Math.abs(nt.err - nt.zhr / Math.sqrt(10)) < 1e-9 * nt.zhr
                        && Math.abs(nt.predicted - pred / ph) < 1e-9 * nt.predicted,
                String.format(Locale.US, "your ZHR %.0f ± %.0f, the IMO's %.0f", nt.zhr, nt.err, nt.predicted));
        check("the best 15 minutes: 10:00 to 10:15 PM, 3 Geminids", nt.best != null && nt.best.fromMs == est(22, 0, 0) && nt.best.n == 3, "");
        List<String> card = MeteorWatch.card(w, now, ET);
        StringBuilder all = new StringBuilder();
        for (String l : card) all.append(l).append(" | ");
        System.out.println("  card: " + all);
        check("the card says so", all.indexOf("Best 15 minutes: 10:00 PM to 10:15 PM, 3 Geminids.") >= 0 && all.indexOf("Geminids: 10 seen. Your ZHR") >= 0
                && all.indexOf("1 lone meteor") >= 0 && all.indexOf("1 h 32 min looking") >= 0, "");
    }

    /** A Geminid's (or lone one's) meteor at a moment, as a watch keeps it. */
    static MeteorWatch.Meteor meteor(long t, String code) {
        MeteorWatch.Meteor m = new MeteorWatch.Meteor();
        m.utcMs = t;
        m.shower = code;
        m.a = Astro.vec(100 * DEG, 20 * DEG);
        m.b = Astro.vec(95 * DEG, 15 * DEG);
        return m;
    }

    /** EST on the evening of 13 December 2026 (hours past 24 run into the 14th). */
    static long est(int h, int m, int s) {
        return MoonshotTest.utc(2026, 12, 13, 0, 0) + ((h + 5) * 3600L + m * 60L + s) * 1000L;
    }

    /** The radiant's height worked out here, from the IMO's list, the place and the clock. */
    static double trueRadiantAlt(MeteorShowers.Shower s, long t) {
        double jd = Astro.jdUtc(t);
        double[] toEnu = Astro.j2000ToEnu(jd, LAT * DEG, LON * DEG), zen = mul(Rot.transpose(toEnu), new double[]{0, 0, 1});
        return alt(toEnu, MeteorShowers.apparentRadiant(s.radiant(MeteorShowers.solarLongitude(jd)), zen, s.speed));
    }

    // ------------------------------------------------------------------------------------------------

    static void poisson() {
        System.out.println("== a night's Poisson count gives back its ZHR");
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        long t0 = est(21, 0, 0), t1 = est(27, 0, 0);
        long[][] pauses = {{est(23, 0, 0), est(23, 12, 0)}, {est(25, 30, 0), est(25, 40, 0)}};
        double lm = 5.5, k = 0.1;
        // each minute's expected Geminids: the IMO's ZHR then, the radiant's height then, the darkness and the clouds
        int minutes = (int) ((t1 - t0) / 60_000L);
        double[] lambda = new double[minutes];
        double expected = 0;
        for (int i = 0; i < minutes; i++) {
            long t = t0 + i * 60_000L + 30_000L;
            boolean paused = false;
            for (long[] p : pauses) paused |= t >= p[0] && t < p[1];
            if (paused) continue;
            double z = gem.zhr(MeteorShowers.solarLongitude(Astro.jdUtc(t)));
            lambda[i] = MeteorWatch.hourlyRate(z, trueRadiantAlt(gem, t), gem.r, lm, k) / 60;
            expected += lambda[i];
        }
        int within = 0, runs = 200;
        String first = "";
        for (int run = 0; run < runs; run++) {
            Random rnd = new Random(1000 + run);
            MeteorWatch.Watch w = MeteorWatch.Watch.begin(t0, LAT, LON, lm, "", k);
            for (long[] p : pauses) {
                w.pause(p[0]);
                w.resume(p[1]);
            }
            for (int i = 0; i < minutes; i++) {
                int c = poisson(lambda[i], rnd);
                for (int j = 0; j < c; j++) w.meteors.add(meteor(t0 + i * 60_000L + (long) (rnd.nextDouble() * 60_000L), "GEM"));
            }
            w.end(t1);
            MeteorWatch.Night nt = MeteorWatch.night(w, gem, t1 + 60_000L);
            if (Math.abs(nt.zhr - nt.predicted) <= 2 * nt.err) within++;
            if (run == 0) first = String.format(Locale.US, "%d Geminids (%.0f expected): your ZHR %.0f ± %.0f, the IMO's %.0f", nt.n, expected, nt.zhr, nt.err, nt.predicted);
        }
        System.out.println("  " + first);
        check("6 hours, two pauses, stars to 5.5, a tenth clouded: the ZHR back within 2 sigma in 90% or more of 200 nights",
                within >= 0.90 * runs, within + " of " + runs);
    }

    static int poisson(double lambda, Random r) {
        double l = Math.exp(-lambda), p = 1;
        int k = 0;
        do {
            k++;
            p *= r.nextDouble();
        } while (p > l);
        return k - 1;
    }

    // ------------------------------------------------------------------------------------------------

    static void readings() {
        System.out.println("== the darkness from the sky readings' log");
        long now = est(22, 0, 0);
        StringBuilder csv = new StringBuilder(SkyReading.csvHeader()).append("\r\n");
        csv.append(reading(now - 4 * 3600_000L, LAT, LON, 6.1, true)).append("\r\n");
        csv.append(reading(now - 2 * 3600_000L, LAT + 0.0004, LON - 0.0007, 5.4, true)).append("\r\n");
        csv.append(reading(now - 3600_000L, LAT + 0.45, LON, 6.3, true)).append("\r\n");
        csv.append(reading(now - 1800_000L, LAT, LON, 5.9, false)).append("\r\n");
        double[] r = MeteorWatch.lmFromReadings(csv.toString(), now, LAT, LON, ET);
        check("the newest here in the last three hours that counts: 5.4 (not the old one, the far one, nor the one that doesn't count)",
                r != null && Math.abs(r[0] - 5.4) < 1e-9 && Math.abs(r[1] - (now - 2 * 3600_000L)) < 1000, r == null ? "none" : f(r[0]));
        csv.append(reading(now - 600_000L, LAT, LON, 5.7, true)).append("\r\n");
        r = MeteorWatch.lmFromReadings(csv.toString(), now, LAT, LON, ET);
        check("a newer one ten minutes ago: 5.7", r != null && Math.abs(r[0] - 5.7) < 1e-9, r == null ? "none" : f(r[0]));
        check("none at all five hours later", MeteorWatch.lmFromReadings(csv.toString(), now + 5 * 3600_000L, LAT, LON, ET) == null, "");
    }

    static String reading(long t, double lat, double lon, double nelm, boolean valid) {
        SkyReading s = new SkyReading();
        s.timeMs = t;
        s.latDeg = lat;
        s.lonDeg = lon;
        s.nelm = nelm;
        s.meterMag = 20;
        s.valid = valid;
        s.why = valid ? "" : "the Moon was up, with clouds, \"bright\"";
        return s.csvRow(ET);
    }

    // ------------------------------------------------------------------------------------------------

    static void keeping() {
        System.out.println("== a swiped watch: asked, turned, a fireball, kept, listed");
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        long t = est(23, 30, 0);
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), LAT * DEG, LON * DEG), zen = mul(Rot.transpose(toEnu), new double[]{0, 0, 1});
        double[] rad = MeteorShowers.apparentRadiant(gem.radiant(MeteorShowers.solarLongitude(Astro.jdUtc(t))), zen, gem.speed);
        String said = MeteorWatch.words(gem, rad);
        check("\"Geminid! It flew out of Gemini at 35 km/s: a crumb of asteroid 3200 Phaethon.\"",
                said.equals("Geminid! It flew out of Gemini at 35 km/s: a crumb of asteroid 3200 Phaethon."), said);
        // a Geminid 30° from the radiant, swiped backwards, on a phone held up at it
        double[] p0 = offset(rad, 30 * DEG, 2.0), way = unit(sub(scale(p0, dot(rad, p0)), rad));
        double[] b = go(p0, way, 12 * DEG), m = go(p0, way, 6 * DEG);
        SkyWindow.View v = view(mul(toEnu, m), 0.3);
        double[] pa = new double[2], pb = new double[2];
        v.project(mul(toEnu, p0), pa);
        v.project(mul(toEnu, b), pb);
        MeteorWatch.Watch w = MeteorWatch.Watch.begin(est(23, 0, 0), LAT, LON, 5.0, "a suburb", 0);
        MeteorWatch.Swipe sw = MeteorWatch.swipe(v, (float) pb[0], (float) pb[1], (float) pa[0], (float) pa[1], t, LAT, LON);
        MeteorWatch.Verdict vd = MeteorWatch.attribute(sw, w.lm());
        MeteorWatch.Meteor mm = w.add(sw, vd);
        check("swiped backwards: not counted, asked about the Geminids", vd.shower == null && vd.other == gem && mm.asking() && w.count("GEM") == 0,
                vd.other == null ? "" : vd.other.code);
        w.answer(mm, true);
        check("\"Yes, the other way\": a Geminid, its ends turned round, 30° from the radiant", "GEM".equals(mm.shower) && mm.turned && w.count("GEM") == 1
                && Astro.sep(mm.a, p0) < 0.05 * DEG && Math.abs(mm.distance - 30) < 0.5, f(mm.distance) + "°");
        MeteorWatch.Swipe sw2 = MeteorWatch.swipe(v, (float) pb[0], (float) pb[1], (float) pa[0], (float) pa[1], t + 60_000L, LAT, LON);
        MeteorWatch.Meteor m2 = w.add(sw2, MeteorWatch.attribute(sw2, w.lm()));
        w.answer(m2, false);
        check("\"No\": a lone one", m2.lone() && !m2.asking() && w.count("") == 1, "");
        boolean late = w.fireball(t + 60_000L + MeteorWatch.FIREBALL_MS + 1000) == null && !m2.fireball;
        check("a long press within the minute after a swipe: a fireball; not later, nor twice", late && w.fireball(t + 61_000L) == m2 && m2.fireball
                && w.fireball(t + 62_000L) == null && w.fireballs() == 1, "");
        w.pause(est(23, 40, 0));
        w.resume(est(23, 45, 0));
        w.setLm(est(23, 50, 0), 5.8, "40 stars in Orion's box");
        w.setClouds(est(23, 50, 0), 0.1);
        MeteorWatch.Watch back = MeteorWatch.Watch.fromJson(w.toJson());
        boolean same = back != null && back.startMs == w.startMs && back.endMs == 0 && back.pauses.size() == 1 && back.meteors.size() == 2
                && back.lm() == 5.8 && Math.abs(back.clouds() - 0.1) < 1e-12 && "40 stars in Orion's box".equals(back.lmHow)
                && back.lookingMs(est(24, 0, 0)) == w.lookingMs(est(24, 0, 0));
        if (same) {
            for (int i = 0; i < 2; i++) {
                MeteorWatch.Meteor x = w.meteors.get(i), y = back.meteors.get(i);
                same &= x.utcMs == y.utcMs && x.shower.equals(y.shower) && x.turned == y.turned && x.fireball == y.fireball
                        && Astro.sep(x.a, y.a) < 1e-9 && Astro.sep(x.b, y.b) < 1e-9 && Math.abs(x.x0 - y.x0) < 1e-3;
            }
            MeteorWatch.Night n1 = MeteorWatch.night(w, gem, est(24, 0, 0)), n2 = MeteorWatch.night(back, gem, est(24, 0, 0));
            same &= n1.n == n2.n && Math.abs(n1.perfectHours - n2.perfectHours) < 1e-12;
        }
        check("kept as JSON and read back the same", same, "");
        check("not a watch: nothing", MeteorWatch.Watch.fromJson("{\"v\":1}") == null && MeteorWatch.Watch.fromJson("rubbish") == null, "");
        w.end(est(24, 0, 0));
        String csv = MeteorWatch.csv(w);
        String[] lines = csv.split("\n");
        check("the meteor log's CSV: its header and a line each, GEM and SPO, the fireball brighter than Venus", lines.length == 3
                && lines[0].startsWith("unit,utc_start") && lines[1].contains(",GEM,1,") && lines[2].contains(",SPO,1,") && lines[2].contains(",-4.5,"),
                lines.length > 1 ? lines[1] : "");
        String[] c1 = lines[1].split(",");
        double[] rd = Astro.raDec(p0);
        check("its first end where the Geminid began (turned round)", Math.abs(Double.parseDouble(c1[5]) - rd[0] / DEG) < 0.05
                && Math.abs(Double.parseDouble(c1[6]) - rd[1] / DEG) < 0.05, c1[5] + ", " + c1[6]);
    }

    // ------------------------------------------------------------------------------------------------
    // 3.12 Watch count: the eye's taps on the watch, matched to the camera's meteors

    /** The camera's frames on the eye-count nights: 10 s long, one every 10.4 s from 9:00 PM. */
    static final long FRAME_MS = 10_000, CADENCE_MS = 10_400;

    /** A made-up night of the eye and the camera: what each tap really was (a camera meteor, or -1: one the camera missed). */
    static final class EyeNight {
        final List<MeteorLog.Meteor> cams = new ArrayList<MeteorLog.Meteor>();
        final EyeCount.Count count = new EyeCount.Count();
        int[] truth;
        /** Each tap's real shower ("GEM" or "" for a lone one), as swipes would have said. */
        String[] code;
        int fireball = -1;
    }

    /**
     * 25 camera meteors in 25 of the frames from 9:00 to 11:30 PM (4 in 5 Geminids, the first a fireball), 20 of them seen
     * and tapped (give or take 1.5 s: a reaction, and the two clocks), and 40 more tapped that the camera's patch of sky
     * missed; the crown wrong one time in {@code wrongIn} (0: never). A pause from 10:00 to 10:10 PM.
     */
    static EyeNight eyeNight(long seed, int wrongIn) {
        Random r = new Random(seed);
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        long t0 = est(21, 0, 0), t1 = est(23, 30, 0), p0 = est(22, 0, 0), p1 = est(22, 10, 0);
        EyeNight e = new EyeNight();
        int frames = (int) ((t1 - t0 - FRAME_MS) / CADENCE_MS);
        List<Integer> pick = new ArrayList<Integer>();
        while (pick.size() < 25) {
            int k = r.nextInt(frames);
            if (!pick.contains(k)) pick.add(k);
        }
        long[] moment = new long[25];
        for (int j = 0; j < 25; j++) {
            long f0 = t0 + pick.get(j) * CADENCE_MS;
            MeteorLog.Meteor m = new MeteorLog.Meteor();
            m.fromMs = f0;
            m.toMs = f0 + FRAME_MS;
            m.attributed = true;
            m.shower = r.nextDouble() < 0.8 ? gem : null;
            m.mag = j == 0 ? -5 : 0.5 + 2.5 * r.nextDouble();
            m.ra0 = 90 + 40 * r.nextDouble();
            m.dec0 = 5 + 30 * r.nextDouble();
            m.ra1 = m.ra0 - 4;
            m.dec1 = m.dec0 - 3;
            moment[j] = f0 + (long) (r.nextDouble() * FRAME_MS);
            e.cams.add(m);
        }
        List<long[]> taps = new ArrayList<long[]>(); // {ms, camera meteor or -1, really lone, fireball}
        for (int j = 0; j < 25 && taps.size() < 20; j++) {
            if (moment[j] >= p0 && moment[j] <= p1) continue; // not looking then
            taps.add(new long[]{moment[j] + Math.round((2 * r.nextDouble() - 1) * 1500), j, e.cams.get(j).shower == null ? 1 : 0, j == 0 ? 1 : 0});
        }
        while (taps.size() < 60) {
            long t = t0 + 60_000L + (long) (r.nextDouble() * (t1 - t0 - 120_000L));
            if (t >= p0 - 5000 && t <= p1 + 5000) continue;
            taps.add(new long[]{t, -1, r.nextDouble() < 0.25 ? 1 : 0, 0});
        }
        Collections.sort(taps, new java.util.Comparator<long[]>() {
            @Override
            public int compare(long[] a, long[] b) {
                return Long.compare(a[0], b[0]);
            }
        });
        e.truth = new int[taps.size()];
        e.code = new String[taps.size()];
        e.count.id = "w" + seed;
        e.count.startMs = t0;
        e.count.night = EyeCount.nightOf(t0, ET);
        e.count.open.add(new long[]{t0, p0});
        e.count.open.add(new long[]{p1, t1});
        for (int i = 0; i < taps.size(); i++) {
            long[] t = taps.get(i);
            boolean lone = t[2] == 1;
            e.truth[i] = (int) t[1];
            e.code[i] = lone ? "" : "GEM";
            if (t[1] == 0) e.fireball = i;
            boolean said = wrongIn > 0 && r.nextInt(wrongIn) == 0 ? !lone : lone;
            e.count.taps.add(new EyeCount.Tap(t[0], said, t[3] == 1));
        }
        return e;
    }

    static void eyeCount() {
        System.out.println("== the eye's taps on the watch, matched to the camera's meteors (3.12)");
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        // two meteors in frames one after the other, each tapped about 0.2 s after its frame: the first tap is as near the
        // second frame as the first, so taking each tap's nearest could give both taps one meteor; the matching mustn't
        List<MeteorLog.Meteor> two = new ArrayList<MeteorLog.Meteor>();
        long f = est(22, 30, 0);
        for (int j = 0; j < 2; j++) {
            MeteorLog.Meteor m = new MeteorLog.Meteor();
            m.fromMs = f + j * CADENCE_MS;
            m.toMs = m.fromMs + FRAME_MS;
            two.add(m);
        }
        List<EyeCount.Tap> both = new ArrayList<EyeCount.Tap>();
        both.add(new EyeCount.Tap(f + 10_200, false, false));
        both.add(new EyeCount.Tap(f + 10_900, false, false));
        EyeCount.Match m2 = EyeCount.match(both, two);
        check("two meteors a frame apart, two taps: each its own", m2.pairs == 2 && m2.tapToCam[0] == 0 && m2.tapToCam[1] == 1, m2.tapToCam[0] + ", " + m2.tapToCam[1]);
        both.add(new EyeCount.Tap(f + 40_000, false, false));
        EyeCount.Match m3 = EyeCount.match(both, two);
        check("a third tap 20 s after the frames: no meteor of the camera's", m3.pairs == 2 && m3.tapToCam[2] == -1, "");

        // 20 nights of 60 taps and 25 camera meteors, the crown wrong one time in ten
        int nights = 20, pairsAll = 0, pairsRight = 0, tapsRight = 0, tapsAll = 0, twice = 0, fires = 0, firesRight = 0, worst = 100;
        for (int s = 0; s < nights; s++) {
            EyeNight e = eyeNight(3120 + s, 10);
            EyeCount.Match mt = EyeCount.match(e.count.taps, e.cams);
            int[] used = new int[e.cams.size()];
            int matched = 0, pr = 0, pn = 0;
            boolean once = true;
            for (int i = 0; i < e.truth.length; i++) {
                int j = mt.tapToCam[i];
                if (j >= 0) {
                    matched++;
                    if (++used[j] > 1 || mt.camToTap[j] != i) once = false;
                }
                if (e.truth[i] >= 0) {
                    pn++;
                    if (j == e.truth[i]) pr++;
                }
                if (j == e.truth[i]) tapsRight++;
                tapsAll++;
            }
            for (int j = 0; j < e.cams.size(); j++) if (mt.camToTap[j] >= 0 && mt.tapToCam[mt.camToTap[j]] != j) once = false;
            if (!once || matched != mt.pairs) twice++;
            pairsAll += pn;
            pairsRight += pr;
            worst = Math.min(worst, 100 * pr / Math.max(1, pn));
            if (e.fireball >= 0) {
                fires++;
                if (mt.tapToCam[e.fireball] == 0) firesRight++;
            }
        }
        check("no tap and no camera meteor matched twice, on any of the 20 nights", twice == 0, twice + " nights");
        check("at least 90% of the taps of camera meteors matched to the right one (60 taps, 25 meteors, ± 1.5 s)", pairsRight >= 0.9 * pairsAll,
                pairsRight + " of " + pairsAll + ", the worst night " + worst + "%");
        check("at least 90% of all the taps right (the eye's own left unmatched)", tapsRight >= 0.9 * tapsAll, tapsRight + " of " + tapsAll);
        check("the fireball's tap on the camera's fireball", fires > 0 && firesRight == fires, firesRight + " of " + fires);

        // the rate from the taps, and from swipes at the same moments of the same meteors (the crown never wrong)
        EyeNight e = eyeNight(3120, 0);
        double sky = 20.3; // the photo's own sky reading (mag/arcsec²): a suburb
        long now = est(23, 45, 0);
        EyeCount.Together tg = EyeCount.together(e.count, e.cams, gem, LAT, LON, sky, now, ET);
        double lm = SkyReading.nelm(sky);
        MeteorWatch.Watch w = MeteorWatch.Watch.begin(est(21, 0, 0), LAT, LON, lm, "the photo's own sky reading", 0);
        w.pause(est(22, 0, 0));
        w.resume(est(22, 10, 0));
        for (int i = 0; i < e.count.taps.size(); i++) w.meteors.add(meteor(e.count.taps.get(i).utcMs, e.code[i]));
        w.end(est(23, 30, 0));
        MeteorWatch.Night sw = MeteorWatch.night(w, gem, now), tn = tg.night;
        int gems = 0;
        for (String c : e.code) if (c.equals("GEM")) gems++;
        check("the rate from the taps is the swipes' for the same counts (same Geminids, looking, darkness and sums)",
                tn != null && tn.n == sw.n && tn.n == gems && tn.counted == sw.counted && Math.abs(tn.zhr - sw.zhr) < 1e-9 * sw.zhr
                        && Math.abs(tn.err - sw.err) < 1e-9 * sw.err && Math.abs(tn.predicted - sw.predicted) < 1e-9 * sw.predicted
                        && Math.abs(tn.perfectHours - sw.perfectHours) < 1e-12 && tn.blocks.size() == sw.blocks.size(),
                tn == null ? "none" : String.format(Locale.US, "taps: %d Geminids, ZHR %.1f ± %.1f; swipes: %d, %.1f ± %.1f; the IMO's %.0f",
                        tn.n, tn.zhr, tn.err, sw.n, sw.zhr, sw.err, sw.predicted));
        check("the faintest stars from the photo's sky reading (20.3 a square arcsecond: stars to " + f(lm) + ")",
                Math.abs(tg.lm - lm) < 1e-12 && tg.lmHow.contains("sky reading") && lm > 5 && lm < 6, tg.lmHow);
        StringBuilder all = new StringBuilder();
        for (String l : tg.lines) all.append(l).append(" | ");
        System.out.println("  card: " + all);
        check("the card: 60 tapped, the ones in the photos too, the ones only the eyes caught, the rate",
                all.indexOf("Your eyes: 60 meteors tapped on the watch") >= 0 && all.indexOf(tg.pairs + " of them are in the photos too") >= 0
                        && all.indexOf((60 - tg.pairs) + " only your eyes caught") >= 0 && all.indexOf("ZHR") >= 0 && tg.pairs >= 18, tg.pairs + " matched");

        // the tally on the link, and the phone's file
        String text = EyeCount.tapsText(e.count.startMs, e.count.taps);
        List<EyeCount.Tap> back = EyeCount.parseTaps(e.count.startMs, text + ";junk;12x;;");
        boolean same = back.size() == 60;
        for (int i = 0; same && i < 60; i++) {
            EyeCount.Tap a = e.count.taps.get(i), b = back.get(i);
            same = Math.abs(a.utcMs - b.utcMs) <= 50 && a.lone == b.lone && a.fireball == b.fireball;
        }
        check("the tally as the link carries it: 60 taps to a tenth of a second, radiant and fireball kept, junk left out", same, text.length() + " characters");
        EyeCount.Book book = new EyeCount.Book();
        long heard = est(23, 31, 0);
        String open = EyeCount.openText(e.count.startMs, e.count.open);
        // a long night's tally a piece at a time: 0-39, then 35-59 (the last few sent again, one of them changed)
        List<EyeCount.Tap> first = e.count.taps.subList(0, 40), rest = new ArrayList<EyeCount.Tap>(e.count.taps.subList(35, 60));
        book.heard(e.count.id, e.count.startMs, 0, EyeCount.tapsText(e.count.startMs, first), open, heard, ET);
        EyeCount.Tap changed = rest.get(4); // tap 39, turned "not from the radiant" on the crown after it was sent
        rest.set(4, new EyeCount.Tap(changed.utcMs, !changed.lone, changed.fireball));
        EyeCount.Count kept = book.heard(e.count.id, e.count.startMs, 35, EyeCount.tapsText(e.count.startMs, rest), open, heard, ET);
        check("a tally in two pieces: 60 taps, the changed one as it was last sent", kept != null && kept.taps.size() == 60 && book.counts.size() == 1
                && kept.taps.get(39).lone != e.count.taps.get(39).lone && kept.taps.get(59).utcMs / 100 == e.count.taps.get(59).utcMs / 100, kept == null ? "" : kept.taps.size() + "");
        EyeCount.Book again = EyeCount.Book.fromJson(book.toJson());
        EyeCount.Count k2 = again.byId(e.count.id);
        check("the phone's file read back: the same count, taps and looking", k2 != null && k2.taps.size() == 60 && k2.night.equals("2026-12-13")
                && k2.looking().size() == 2 && k2.looking().get(1)[1] == est(23, 30, 0), k2 == null ? "" : k2.night);
        check("a file it can't read is an empty book (no crash)", EyeCount.Book.fromJson("{\"v\":9,\"counts\":[{\"id\":\"x\"},3]}").counts.isEmpty()
                && EyeCount.Book.fromJson("not json").counts.isEmpty(), "");
        // the watch started again in the night: two counts of one night, put together
        EyeCount.Count a = new EyeCount.Count(), b = new EyeCount.Count();
        a.id = "a"; b.id = "b";
        a.night = b.night = "2026-12-13";
        a.startMs = est(21, 0, 0);
        b.startMs = est(22, 10, 0);
        a.open.add(new long[]{a.startMs, est(22, 0, 0)});
        b.open.add(new long[]{b.startMs, est(23, 30, 0)});
        for (EyeCount.Tap t : e.count.taps) (t.utcMs < b.startMs ? a : b).taps.add(t);
        b.taps.add(a.taps.get(a.taps.size() - 1)); // one heard by both
        EyeCount.Book two2 = new EyeCount.Book();
        two2.put(a);
        two2.put(b);
        EyeCount.Count nt = two2.night("2026-12-13");
        check("a night's two counts as one: 60 taps (the one in both kept once), looking 9:00-10:00 and 10:10-11:30 PM",
                nt != null && nt.taps.size() == 60 && nt.looking().size() == 2 && two2.night("2026-12-14") == null, nt == null ? "" : nt.taps.size() + "");
        // a shower's dark night, from the place in degrees as the phone keeps it (the watch's count opens with its name):
        // Sunday 13 December at 40 N 75 W, the Sun worked out here from its height at noon (90 - 40 - 23.2 degrees)
        double sunNoon = Astro.altitude(Astro.sunEnu(est(12, 0, 0), LAT * DEG, LON * DEG)) / DEG;
        MeteorShowers.Shower atNoon = EyeCount.darkShower(est(12, 0, 0), LAT, LON), atDusk = EyeCount.darkShower(est(17, 15, 0), LAT, LON),
                atNine = EyeCount.darkShower(est(21, 0, 0), LAT, LON), inMarch = EyeCount.darkShower(MoonshotTest.utc(2027, 3, 2, 4, 0), LAT, LON);
        // and through the day, hour by hour: the Geminids exactly when the Sun is 12 degrees down
        int agree = 0, darkHours = 0;
        for (int hr = 0; hr < 24; hr++) {
            long t = est(hr, 30, 0);
            boolean dark = Astro.altitude(Astro.sunEnu(t, LAT * DEG, LON * DEG)) / DEG <= EyeCount.DARK_DEG;
            if (dark) darkHours++;
            if ((EyeCount.darkShower(t, LAT, LON) == gem) == dark) agree++;
        }
        check("a shower's dark night: the Geminids at 9 PM; none at noon (the Sun " + Math.round(sunNoon) + " degrees up), in the dusk at 5:15 PM, or on a March night (no shower worth a watch); hour by hour, the Geminids just when the Sun is 12 degrees down",
                Math.abs(sunNoon - (90 - LAT - 23.2)) < 1.5 && atNoon == null && atDusk == null && atNine == gem && inMarch == null && agree == 24
                        && darkHours >= 11 && darkHours <= 13,
                (atNine == null ? "none" : atNine.name) + " at 9 PM" + (inMarch != null ? ", " + inMarch.name + " in March" : "") + "; " + agree
                        + " of 24 hours agree, " + darkHours + " dark");
    }

    // ------------------------------------------------------------------------------------------------

    static void hunt(BrightStars stars) {
        System.out.println("== the Sky Hunt's meteor cards");
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        long t = est(22, 0, 0);
        SkyHunt.Deck d = SkyHunt.deck(SkyWindow.sky(cat, t, LAT, LON, false), stars);
        List<SkyHunt.Card> ms = d.of(SkyHunt.Set.METEORS);
        int major = 0;
        for (MeteorShowers.Shower s : MeteorShowers.ALL) if (s.major()) major++;
        StringBuilder names = new StringBuilder();
        for (SkyHunt.Card c : ms) names.append(c.name).append(", ");
        check("a lone one, one for each big shower, a little shower's, a fireball", ms.size() == major + 3 && d.get("meteor:SPO") != null
                && d.get("meteor:minor") != null && d.get(MeteorWatch.FIREBALL_CARD) != null, ms.size() + ": " + names);
        SkyHunt.Card g = d.get("meteor:GEM"), e = d.get("meteor:ETA");
        check("\"A Geminid\", a crumb of asteroid 3200 Phaethon; \"An eta-Aquariid\"", g != null && "A Geminid".equals(g.name)
                && g.about.contains("3200 Phaethon") && e != null && "An eta-Aquariid".equals(e.name), g == null ? "" : g.about);
        MeteorWatch.Meteor m = meteor(t, "GEM"), lone = meteor(t, ""), little = meteor(t, "HYD");
        check("each meteor's card is in the deck", d.get(MeteorWatch.cardId(m)) == g && d.get(MeteorWatch.cardId(lone)) == d.get("meteor:SPO")
                && d.get(MeteorWatch.cardId(little)) == d.get("meteor:minor"), MeteorWatch.cardId(little));
        SkyHunt h = new SkyHunt();
        SkyHunt.Outcome o = h.caught(d, g, t, false, ET, null), o2 = h.caught(d, g, t + 60_000L, false, ET, null);
        check("the first Geminid a new card (30 points), the next nothing new", o.fresh && o.points == 30 && !o2.fresh && o2.points == 0
                && h.caught.get("meteor:GEM").times == 2, o.points + " points");
        List<SkyWindow.Sky> hours = new java.util.ArrayList<SkyWindow.Sky>();
        for (int k = 0; k < 8; k++) hours.add(SkyWindow.sky(cat, est(19 + k, 0, 0), LAT, LON, false));
        boolean noMission = true;
        for (SkyHunt.Mission mi : SkyHunt.missions(d, hours, null, "2026-12-13", LAT, LON)) noMission &= !mi.id.startsWith("meteor:");
        check("never one of tonight's missions", noMission, "");
    }

    // ------------------------------------------------------------------------------------------------
    // vectors

    static double alt(double[] toEnu, double[] j2000) {
        return Astro.altitude(mul(toEnu, j2000)) / DEG;
    }

    static double[] mul(double[] m, double[] v) {
        double[] o = new double[3];
        Rot.apply(m, v[0], v[1], v[2], o);
        return o;
    }

    /** {@code d} from {@code c} at position angle {@code pa} round it. */
    static double[] offset(double[] c, double d, double pa) {
        double[] u = unit(cross(c, Math.abs(c[2]) > 0.9 ? new double[]{1, 0, 0} : new double[]{0, 0, 1})), v = cross(c, u);
        double[] t = add(scale(u, Math.cos(pa)), scale(v, Math.sin(pa)));
        return add(scale(c, Math.cos(d)), scale(t, Math.sin(d)));
    }

    /** Along the great circle from {@code p} the way {@code t} (at right angles to it) for {@code a} radians. */
    static double[] go(double[] p, double[] t, double a) {
        return add(scale(p, Math.cos(a)), scale(t, Math.sin(a)));
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] scale(double[] a, double k) {
        return new double[]{a[0] * k, a[1] * k, a[2] * k};
    }

    static double[] unit(double[] a) {
        double l = Math.sqrt(dot(a, a));
        a[0] /= l;
        a[1] /= l;
        a[2] /= l;
        return a;
    }

    static String f(double v) {
        return String.format(Locale.US, "%.3f", v);
    }

    static String pct(double v) {
        return String.format(Locale.US, "%.1f%%", 100 * v);
    }
}
