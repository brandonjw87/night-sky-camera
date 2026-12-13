package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayGuide;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.HaloOptics;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonFinder;
import com.brandon.nightsky.processing.PointFinder;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SatSky;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.Sgp4;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SolarRegions;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSpots;
import com.brandon.nightsky.processing.SunLook;
import com.brandon.nightsky.processing.SunLock;
import com.brandon.nightsky.processing.SunSafety;
import com.brandon.nightsky.processing.StarLock;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SunDiary;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.TransitFinder;

import java.io.File;
import java.nio.ShortBuffer;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * The Day tab's sums (3.7) checked: the Sun's tilt and turn against Meeus's worked example; NOAA's Solar Region Summary
 * read; a simulated hand-held Sunshot (three sunspot groups on a limb-darkened Sun through an orange filter, the
 * gravity sensor 5° off) stacked, its spots found, grouped, counted and matched to the report, which puts the photo's
 * turn right; the halos' and rainbows' angles against the textbooks'; the halo checker on simulated skies (a halo
 * with sundogs and the circumzenithal arc; the same sky without them; a sky of fair-weather clouds; a double rainbow);
 * today's Sun, Venus in daylight and the Moon by day (3.8) for the eastern US; the space station's crossings of the
 * Sun checked the slow way; and the daytime Sky Hunt cards.
 * <p>
 * Usage: DayTest [out dir]
 */
public final class DayTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static final double LAT = 39.0, LON = -77.0, SCALE = 17.0;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/daytest");
        out.mkdirs();
        sunGeo();
        regions();
        sunshot(out);
        optics();
        halos(out);
        today();
        moonDay();
        sunLock();
        bareSun();
        venusDay();
        transits();
        hunt();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------

    static void sunGeo() {
        System.out.println("== the Sun's tilt and turn (Meeus, example 29.a: 1992 October 13.0 TD)");
        double[] ph = SunGeo.physical(2448908.5);
        System.out.println(String.format(Locale.US, "  P %.2f, B0 %.2f, L0 %.2f", ph[0], ph[1], ph[2]));
        check("P, B0 and L0 as Meeus works them out (26.27, 5.99, 238.63)",
                Math.abs(ph[0] - 26.27) < 0.03 && Math.abs(ph[1] - 5.99) < 0.02 && Math.abs(ph[2] - 238.63) < 0.03, "");
        long t = MoonshotTest.utc(2026, 12, 4, 17, 0);
        SunGeo.View v = SunGeo.view(t, LAT, LON);
        System.out.println(String.format(Locale.US, "  2026 December 4, noon in the east: P %.2f, B0 %.2f, L0 %.2f, rotation %.2f, %.1f° up, radius %.1f\"",
                v.p, v.b0, v.l0, v.rotation, v.alt, v.radius * 3600));
        check("early December: the pole leaning east 13.5° to 16°, the Earth just above the Sun's equator", v.p > 13.5 && v.p < 16 && v.b0 > 0 && v.b0 < 1.5,
                String.format(Locale.US, "P %.2f, B0 %.2f", v.p, v.b0));
        check("the Sun's radius in December (near perihelion): 16.2'", Math.abs(v.radius * 60 - 16.23) < 0.05, String.format(Locale.US, "%.2f'", v.radius * 60));
        double worst = 0;
        Random r = new Random(5);
        for (int k = 0; k < 200; k++) {
            double la = -60 + 120 * r.nextDouble(), cm = -80 + 160 * r.nextDouble(), up = 360 * r.nextDouble();
            double[] p = v.inPicture(la, cm, 500, 400, 230, up);
            double[] back = v.fromPicture(p[0], p[1], 500, 400, 230, up);
            worst = Math.max(worst, back == null ? 99 : Math.max(Math.abs(back[0] - la), Math.abs(back[1] - cm)));
        }
        check("a place on the Sun to the picture and back", worst < 1e-6, String.format(Locale.US, "worst %.2g°", worst));
        check("a spot at 15° comes round in about 27 days, crossing the disk in 13.6", Math.abs(SunGeo.synodicDays(15) - 27.2) < 0.4,
                String.format(Locale.US, "%.2f days", SunGeo.synodicDays(15)));
        check("the Earth's disk is 42 millionths of the Sun's hemisphere", Math.abs(SunGeo.EARTH_MSH - 41.9) < 0.3, String.format(Locale.US, "%.1f", SunGeo.EARTH_MSH));
        // north up, west right: a spot at W30 on the equator is right of the middle with P and the picture's up both 0
        SunGeo.View flat = new SunGeo.View();
        double[] w30 = flat.inPicture(0, 30, 0, 0, 100, 0);
        check("west is to the right, north up", w30[0] > 49 && Math.abs(w30[1]) < 1e-9 && flat.inPicture(30, 0, 0, 0, 100, 0)[1] < -49, "");
    }

    // ------------------------------------------------------------------------------------------------

    /** The spots drawn on the simulated Sun at the photo's moment: {lat, cmd, umbra, penumbra}, and the groups' regions. */
    public static final double[][] SPOTS = {
            {-14, -20, 0.62, 1.55}, {-13, -14.5, 0.42, 1.05}, {-15.5, -17, 0.26, 0.62},
            {18, 35, 0.48, 1.15}, {17, 39.5, 0.32, 0.75},
            {8, -55, 0.38, 0.85},
    };
    /** NOAA's regions: number, lat, cmd at the photo, area, spots, McIntosh, magnetic class. */
    static final Object[][] NOAA = {
            {4302, -14, -17.5, 590, 14, "Dkc", "Beta-Gamma"},
            {4305, 17.5, 37, 290, 6, "Dao", "Beta"},
            {4306, 8, -55, 110, 2, "Hsx", "Alpha"},
            {4307, 5, 10, 10, 2, "Bxo", "Beta"},
    };
    static final long PHOTO = MoonshotTest.utc(2026, 12, 4, 17, 0), VALID = MoonshotTest.utc(2026, 12, 4, 0, 0);

    /** A Solar Region Summary in NOAA's format, the regions where they were at its 24:00 UTC. */
    static String srs() {
        return srsFor(PHOTO, VALID);
    }

    /**
     * The same report for another day (the robot's, 3.7): issued half an hour after {@code validMs} (a midnight UTC), the
     * regions placed so that at {@code photoMs} they sit where {@link #SPOTS} draws the spots.
     */
    public static String srsFor(long photoMs, long validMs) {
        java.text.SimpleDateFormat ymd = new java.text.SimpleDateFormat("yyyy MMM dd", Locale.US), dmy = new java.text.SimpleDateFormat("dd MMM yyyy", Locale.US),
                dm = new java.text.SimpleDateFormat("dd MMM", Locale.US), d = new java.text.SimpleDateFormat("dd", Locale.US);
        for (java.text.SimpleDateFormat f : new java.text.SimpleDateFormat[]{ymd, dmy, dm, d}) f.setTimeZone(TimeZone.getTimeZone("UTC"));
        java.util.Date day = new java.util.Date(validMs), before = new java.util.Date(validMs - 86_400_000L), later = new java.util.Date(validMs + 2 * 86_400_000L);
        StringBuilder sb = new StringBuilder();
        sb.append(":Product: Solar Region Summary\n:Issued: ").append(ymd.format(day)).append(" 0030 UTC\n# Prepared jointly by the U.S. Dept. of Commerce, NOAA,\n")
                .append("# Space Weather Prediction Center and the U.S. Air Force.\n#\nJoint USAF/NOAA Solar Region Summary\n")
                .append("SRS Number 338 Issued at 0030Z on ").append(dmy.format(day)).append("\nReport compiled from data received at SWO on ").append(dm.format(before))
                .append("\nI.  Regions with Sunspots.  Locations Valid at ").append(d.format(before)).append("/2400Z\nNmbr Location  Lo  Area  Z   LL   NN Mag Type\n");
        SunGeo.View v = SunGeo.view(photoMs, LAT, LON);
        for (Object[] rg : NOAA) {
            double lat = ((Number) rg[1]).doubleValue(), cmd = ((Number) rg[2]).doubleValue();
            double cmd0 = cmd - SunGeo.synodicRate(lat) * (photoMs - validMs) / 86_400_000.0;
            long la = Math.round(lat), cm = Math.round(cmd0);
            String loc = String.format(Locale.US, "%s%02d%s%02d", la < 0 ? "S" : "N", Math.abs(la), cm < 0 ? "E" : "W", Math.abs(cm));
            long lo = Math.round(MoonGeo.norm360(v.l0 + cmd));
            sb.append(String.format(Locale.US, "%04d %s   %03d  %04d %s  %02d   %02d %s\n", (Integer) rg[0], loc, lo, (Integer) rg[3], rg[5], 6, (Integer) rg[4], rg[6]));
        }
        sb.append("IA. H-alpha Plages without Spots.  Locations Valid at ").append(d.format(before)).append("/2400Z\nNmbr  Location  Lo\n4299  N12W71   290\n")
                .append("II. Regions Due to Return ").append(dm.format(day)).append(" to ").append(dm.format(later)).append("\nNmbr Lat    Lo\n4280 S15    120\n");
        return sb.toString();
    }

    static void regions() {
        System.out.println("== NOAA's Solar Region Summary");
        String text = srs();
        SolarRegions.Report rep = SolarRegions.parse(text);
        System.out.print("  " + text.split("\n")[9] + "\n  " + text.split("\n")[10] + "\n");
        check("read: four regions with spots, the plages and returns left out", rep.ok && rep.regions.size() == 4, rep.regions.size() + "");
        check("issued 00:30 UTC December 4, the places for 24:00 UTC December 3", rep.issuedMs == MoonshotTest.utc(2026, 12, 4, 0, 30) && rep.validMs == VALID, "");
        SolarRegions.Region a = rep.regions.get(0);
        check("a region's number, place, area, spots and classes", a.number == 4302 && a.full == 14302 && a.lat == -14 && a.cmd < -20 && a.area == 590
                && a.spots == 14 && "Dkc".equals(a.mcIntosh) && "Beta-Gamma".equals(a.mag), a.toString());
        check("NOAA's sunspot number: 10 x 4 regions + 24 spots = 64", rep.count() == 64, rep.count() + "");
        double c = a.cmdAt(PHOTO, rep.validMs);
        check("carried on by the Sun's turn to the photo's moment (17 hours: 9°)", Math.abs(c - (-17.5)) < 0.6, String.format(Locale.US, "%.1f", c));
        SolarRegions.Report none = SolarRegions.parse(":Issued: 2026 Dec 05 0030 UTC\nI.  Regions with Sunspots.  Locations Valid at 04/2400Z\n"
                + "Nmbr Location  Lo  Area  Z   LL   NN Mag Type\nNone\nIA. H-alpha Plages without Spots.\n");
        check("a spotless day reads as none (count 0)", none.ok && none.regions.isEmpty() && none.count() == 0, "");
        check("anything else isn't one", !SolarRegions.parse("<html>Service unavailable</html>").ok, "");
        SolarRegions.Report jan = SolarRegions.parse(":Issued: 2027 Jan 01 0030 UTC\nI.  Regions with Sunspots.  Locations Valid at 31/2400Z\nNone\n");
        check("the year's turn: valid at 24:00 UTC December 31", jan.validMs == MoonshotTest.utc(2027, 1, 1, 0, 0), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void sunshot(File out) throws Exception {
        System.out.println("== a hand-held Sunshot: 90 frames through a solar filter, three spot groups, the gravity sensor 5° off");
        SensorSpec spec = MoonshotTest.spec();
        SunGeo.View v = SunGeo.view(PHOTO, LAT, LON);
        double upPa = v.q + 20;
        long t0 = System.currentTimeMillis();
        MoonSim sim = SunSim.make(v, upPa, SCALE, 6, SPOTS);
        System.out.println(String.format(Locale.US, "  the Sun %.0f° up, %.1f px across; drawn in %d ms", v.alt, 2 * sim.rPx, System.currentTimeMillis() - t0));
        MoonshotTest.Burst b = MoonshotTest.shoot(sim, 90, 160, 21, 0);
        // the sensor's turn 5° off
        for (MoonStack.Frame f : b.frames) f.upPa += 5;
        MoonStack.Options opt = new MoonStack.Options();
        opt.expectedRadius = sim.rPx;
        opt.outUpPa = v.q;
        t0 = System.currentTimeMillis();
        MoonStack.Result st = MoonStack.stack(b.frames, spec, opt, Progress.NONE);
        System.out.println("  " + st.log + " [" + (System.currentTimeMillis() - t0) + " ms]");
        check("stacked, the disk found", st.disk != null && st.disk.ok, st.disk == null ? "" : st.disk.toString());
        float[] L = MoonshotTest.lum(st.r, st.g, st.b);
        SolarRegions.Report rep = SolarRegions.parse(srs());
        t0 = System.currentTimeMillis();
        SunSpots.Result sp = SunSpots.find(L, st.w, st.h, st.cx, st.cy, st.radius, v, st.upPa, rep, PHOTO);
        System.out.println(String.format(Locale.US, "  %d spots in %d groups [%d ms]: %s Limb darkening u %.2f v %.2f (the edge %.0f%% of the middle), noise %.3f",
                sp.spots.size(), sp.groups.size(), System.currentTimeMillis() - t0, sp.words(), sp.u, sp.v, sp.limbShare * 100, sp.noise));
        for (SunSpots.Group g : sp.groups) {
            System.out.println(String.format(Locale.US, "   group at %.1f, %.1f (lat %.1f, cmd %.1f): %d spots, %.0f millionths (%.1f Earths)%s", g.x, g.y, g.lat, g.cmd,
                    g.count(), g.msh, g.earths(), g.region == null ? "" : String.format(Locale.US, " = %s %.1f° off", g.region.label(), g.matchDeg)));
        }
        check("three groups found", sp.groups.size() == 3, sp.groups.size() + "");
        int spots = sp.spotCount();
        check("the spots counted as Wolf did: 5 or 6 of the 6 drawn", spots >= 5 && spots <= 7, spots + "");
        check("the sunspot number 35 or 36", sp.count() >= 35 && sp.count() <= 37, sp.count() + "");
        check("limb darkening measured as drawn (green 0.60, the filter's mix 0.55 to 0.62)", sp.u + sp.v > 0.45 && sp.u + sp.v < 0.7,
                String.format(Locale.US, "u + v %.2f", sp.u + sp.v));
        check("the photo's turn put right by NOAA's regions (5° back)", !Double.isNaN(sp.turnDeg) && Math.abs(sp.turnDeg + 5) < 1.5,
                String.format(Locale.US, "%.1f°", sp.turnDeg));
        check("each group matched to its region, the tiny one left over", sp.matched == 3 && sp.unmatched.size() == 1 && sp.unmatched.get(0).number == 4307,
                sp.matched + " matched, " + sp.unmatched.size() + " over");
        boolean placed = true;
        for (SunSpots.Group g : sp.groups) {
            if (g.region == null) continue;
            placed &= Math.abs(g.lat - g.region.lat) < 2.5 && Math.abs(g.cmd - g.region.cmdAt(PHOTO, rep.validMs)) < 3;
        }
        check("the groups' places on the Sun right to a couple of degrees", placed, "");
        SunSpots.Group big = sp.biggest();
        double ratio = big == null || big.region == null ? 0 : big.msh / big.region.area;
        check("the biggest group is AR 4302, its area within 0.7 to 1.4 times NOAA's (as drawn)", big != null && big.region != null && big.region.number == 4302
                && ratio > 0.7 && ratio < 1.4, big == null ? "" : String.format(Locale.US, "%.0f millionths (%.1f Earths), NOAA %d: %.2fx", big.msh, big.earths(),
                big.region == null ? 0 : big.region.area, ratio));
        check("NOAA's count from the report", sp.noaaCount == 64, sp.noaaCount + "");
        MoonshotTest.png(new File(out, "sunshot.png"), st.w, L);
        // the photo: gold, then labelled
        MoonLook.Picture pic = SunLook.enlarge(st);
        int[] gold = pic.argb.clone();
        AwtPainter pa = new AwtPainter(pic.argb, pic.w, pic.h);
        float size = 34;
        java.util.List<SunLook.Label> labels = SunLook.layout(pic, st, sp, true, pa, size);
        MoonLook.captions(pa, pic, SunLook.title(PHOTO, java.util.TimeZone.getTimeZone("America/New_York")),
                SunLook.caption(st, "12:00 PM", "Washington"), size);
        SunLook.paint(pa, pic, v, sp.upPa, labels, SunLook.headline(sp), SunLook.lines(sp), size);
        int[] lab = pa.pixels();
        writePng(new File(out, "sunshot_photo.png"), gold, pic.w, pic.h);
        writePng(new File(out, "sunshot_labelled.png"), lab, pic.w, pic.h);
        boolean apart = true;
        for (int i = 0; i < labels.size(); i++) {
            for (int j = 0; j < i; j++) {
                SunLook.Label a = labels.get(i), c = labels.get(j);
                apart &= Math.abs(a.tx - c.tx) > 40 || Math.abs(a.ty - c.ty) > size * 1.6;
            }
        }
        check("the labelled photo: a label for each group, AR numbers, the Earth by the biggest, none on another", labels.size() == 3
                && "AR 4302".equals(labels.get(0).title) && labels.get(0).earth && apart, labels.size() + " labels");
        // the middle of the photo gold: red over green over blue
        int mid = gold[(int) pic.cy * pic.w + (int) pic.cx];
        int mr = (mid >> 16) & 255, mg = (mid >> 8) & 255, mb = mid & 255;
        check("the Sun in gold, bright in the middle", mr > 200 && mr >= mg && mg > mb, mr + "," + mg + "," + mb);
        for (String line : SunLook.story(sp, PHOTO, java.util.TimeZone.getTimeZone("America/New_York"))) System.out.println("   " + line);
        // the diary: a day before with AR 4302, one a turn before with a group where AR 4305 is now
        java.util.TimeZone ny = java.util.TimeZone.getTimeZone("America/New_York");
        java.util.List<SunDiary.Entry> diary = new java.util.ArrayList<SunDiary.Entry>();
        SunDiary.Entry before = new SunDiary.Entry();
        before.ms = PHOTO - 3 * 86_400_000L;
        before.day = SunDiary.day(before.ms, ny);
        before.count = 41;
        before.regions.add(new double[]{4302, -14, 999});
        SunDiary.add(diary, before);
        SunDiary.Entry turn = new SunDiary.Entry();
        turn.ms = PHOTO - 27 * 86_400_000L;
        turn.day = SunDiary.day(turn.ms, ny);
        turn.count = 22;
        SunSpots.Group g4305 = null;
        for (SunSpots.Group g : sp.groups) if (g.region != null && g.region.number == 4305) g4305 = g;
        turn.regions.add(new double[]{4280, 17, g4305 == null ? 0 : v.carrington(g4305.cmd) + 3});
        SunDiary.add(diary, turn);
        SunDiary.Entry today = SunDiary.of(sp, v, PHOTO, ny);
        SunDiary.add(diary, today);
        diary = SunDiary.fromJson(SunDiary.toJson(diary));
        java.util.List<String> dl = SunDiary.lines(diary, diary.get(0), ny);
        for (String line : dl) System.out.println("   " + line);
        String all = String.join(" ", dl);
        check("the diary: AR 4302 seen 3 days before and carried ~40° across; AR 4305 where AR 4280 was a turn ago; three days kept",
                diary.size() == 3 && all.contains("AR 4302 is in your diary from December 1") && all.contains("AR 4305 is where AR 4280 was"), dl.size() + " lines");
        // no spots: a plain Sun
        MoonSim plain = SunSim.make(v, upPa, SCALE, 6, null);
        MoonshotTest.Burst pb = MoonshotTest.shoot(plain, 40, 160, 23, 0);
        MoonStack.Result ps = MoonStack.stack(pb.frames, spec, opt, Progress.NONE);
        SunSpots.Result pr = SunSpots.find(MoonshotTest.lum(ps.r, ps.g, ps.b), ps.w, ps.h, ps.cx, ps.cy, ps.radius, v, ps.upPa, null, PHOTO);
        check("a spotless Sun: none found (the limb's dark edge isn't a spot)", pr.groups.isEmpty(), pr.words());
    }

    // ------------------------------------------------------------------------------------------------

    static void optics() {
        System.out.println("== the halos' and rainbows' angles");
        System.out.println(String.format(Locale.US, "  22° halo %.2f, 46° halo %.2f, sundogs vanish above %.2f, circumzenithal below %.1f, circumhorizontal above %.1f",
                HaloOptics.HALO22, HaloOptics.HALO46, HaloOptics.SUNDOG_LIMIT, HaloOptics.CZA_LIMIT, HaloOptics.CHA_LIMIT));
        check("the 22° halo at 21.8° and the 46° at 45.7° (least deviation through 60° and 90° ice prisms)",
                Math.abs(HaloOptics.HALO22 - 21.84) < 0.05 && Math.abs(HaloOptics.HALO46 - 45.7) < 0.15, "");
        check("the arcs' limits: 32.2° and 57.8°; no sundogs above 60.75°", Math.abs(HaloOptics.CZA_LIMIT - 32.2) < 0.1 && Math.abs(HaloOptics.CHA_LIMIT - 57.8) < 0.1
                && Math.abs(HaloOptics.SUNDOG_LIMIT - 60.75) < 0.1, "");
        double d0 = HaloOptics.sundogDistance(0, HaloOptics.ICE), d11 = HaloOptics.sundogDistance(11, HaloOptics.ICE),
                d20 = HaloOptics.sundogDistance(20, HaloOptics.ICE), d34 = HaloOptics.sundogDistance(34, HaloOptics.ICE);
        System.out.println(String.format(Locale.US, "  sundogs from the Sun: %.2f at sunrise, %.2f at 11°, %.2f at 20°, %.2f at 34°", d0, d11, d20, d34));
        check("sundogs at the halo at sunrise, just outside by 11°, well outside by 34° (atoptics)", Math.abs(d0 - HaloOptics.HALO22) < 0.01 && d11 > 22 && d11 < 22.6
                && d20 > 22.8 && d20 < 23.5 && d34 > 25 && d34 < 26.5, "");
        check("none above 60.75°", Double.isNaN(HaloOptics.sundogAzimuth(62, HaloOptics.ICE)), "");
        double e22 = HaloOptics.czaAltitude(22, HaloOptics.ICE);
        check("the circumzenithal arc 46° above a 22° Sun, none with the Sun at 35°", Math.abs(e22 - 22 - 45.7) < 0.6 && Double.isNaN(HaloOptics.czaAltitude(35, HaloOptics.ICE)),
                String.format(Locale.US, "%.1f° up", e22));
        double e70 = HaloOptics.chaAltitude(70, HaloOptics.ICE);
        check("the circumhorizontal arc 46° under a 70° Sun", Math.abs(70 - e70 - 45.9) < 0.6, String.format(Locale.US, "%.1f° up", e70));
        double r1 = HaloOptics.rainbow(1, HaloOptics.WATER_RED), v1 = HaloOptics.rainbow(1, HaloOptics.WATER_VIOLET), r2 = HaloOptics.rainbow(2, HaloOptics.WATER_RED),
                v2 = HaloOptics.rainbow(2, HaloOptics.WATER_VIOLET);
        System.out.println(String.format(Locale.US, "  rainbows: main %.2f (red) to %.2f (violet), second %.2f (red) to %.2f (violet)", r1, v1, r2, v2));
        check("the main bow 42.3° red outside 40.6° violet; the second 50.4° red inside 53.4° violet (Descartes)", Math.abs(r1 - 42.3) < 0.15 && Math.abs(v1 - 40.6) < 0.2
                && Math.abs(r2 - 50.4) < 0.25 && Math.abs(v2 - 53.4) < 0.3, "");
        List<HaloOptics.Feature> fs = HaloOptics.features(HaloOptics.enu(25, 180));
        int possible = 0;
        for (HaloOptics.Feature f : fs) if (f.possible) possible++;
        HaloOptics.Feature cza = null, cha = null, bow = null;
        for (HaloOptics.Feature f : fs) {
            if (f.id.equals("cza")) cza = f;
            if (f.id.equals("cha")) cha = f;
            if (f.id.equals("rainbow")) bow = f;
        }
        check("a 25° Sun: the halos, sundogs, circumzenithal arc and rainbows possible, not the circumhorizontal arc",
                cza != null && cza.possible && cha != null && !cha.possible && bow != null && bow.possible && possible == 8, possible + " possible");
        System.out.println("  " + HaloOptics.outlook(25));
        System.out.println("  " + HaloOptics.outlook(48));
    }

    // ------------------------------------------------------------------------------------------------
    // simulated skies

    /** A pinhole camera: {@code w} x {@code h}, {@code hfov} degrees across, pointing at (alt, az). */
    static final class Cam implements HaloFinder.Sky {
        final int w, h;
        final double F;
        final double[] f, r, u;

        Cam(int w, int h, double hfov, double alt, double az) {
            this.w = w;
            this.h = h;
            F = (w / 2.0) / Math.tan(Math.toRadians(hfov / 2));
            f = HaloOptics.enu(alt, az);
            double a = Math.toRadians(az);
            r = new double[]{Math.cos(a), -Math.sin(a), 0};
            u = new double[]{r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
        }

        @Override
        public double[] dir(double x, double y) {
            double a = (x - w / 2.0) / F, b = -(y - h / 2.0) / F;
            double[] d = {f[0] + a * r[0] + b * u[0], f[1] + a * r[1] + b * u[1], f[2] + a * r[2] + b * u[2]};
            double n = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
            return new double[]{d[0] / n, d[1] / n, d[2] / n};
        }
    }

    static int srgb(double lin) {
        lin = Math.max(0, lin);
        double c = lin <= 0.0031308 ? 12.92 * lin : 1.055 * Math.pow(lin, 1 / 2.4) - 0.055;
        return (int) Math.max(0, Math.min(255, Math.round(c * 255)));
    }

    /** What to put in a simulated sky. */
    public static final class Scene {
        public boolean halo, dogs, cza, clouds, bow, bow2;
        public double sunAlt = 25, sunAz = 180;
    }

    static int[] sky(Cam cam, Scene sc, long seed) {
        return sky(cam, cam.w, cam.h, sc, seed);
    }

    /** A simulated sky ({@code w} x {@code h}, ARGB) as seen through {@code cam} (any camera: the robot's is the app's own view). */
    public static int[] sky(final HaloFinder.Sky cam, int camW, int camH, Scene sc, long seed) {
        Random rnd = new Random(seed);
        double[] sun = HaloOptics.enu(sc.sunAlt, sc.sunAz);
        double dogAz = HaloOptics.sundogAzimuth(sc.sunAlt, HaloOptics.ICE), czaAlt = HaloOptics.czaAltitude(sc.sunAlt, HaloOptics.ICE);
        double[][] dogs = {HaloOptics.enu(sc.sunAlt, sc.sunAz - dogAz), HaloOptics.enu(sc.sunAlt, sc.sunAz + dogAz)};
        double[][] puffs = new double[sc.clouds ? 14 : 0][];
        for (int k = 0; k < puffs.length; k++) {
            double[] c = cam.dir(rnd.nextInt(camW), rnd.nextInt(camH));
            puffs[k] = new double[]{c[0], c[1], c[2], 2.5 + 5 * rnd.nextDouble(), 0.5 + 0.7 * rnd.nextDouble()};
        }
        int[] px = new int[camW * camH];
        for (int y = 0; y < camH; y++) {
            for (int x = 0; x < camW; x++) {
                double[] d = cam.dir(x + 0.5, y + 0.5);
                double th = HaloOptics.angle(d, sun), alt = Math.toDegrees(Math.asin(d[2]));
                double ta = 180 - th;
                // the veiled sky: the Sun's glow falling away, brighter low down; bluish white
                double base = (0.16 + 0.9 * Math.pow(Math.max(th, 3) / 8, -1.3)) * (1 + 0.35 * Math.exp(-Math.max(0, alt) / 10));
                if (sc.bow) base = 0.22 * (1 + 0.25 * Math.exp(-Math.max(0, alt) / 10));
                double R = 0.80 * base, G = 0.88 * base, B = 1.0 * base;
                if (sc.halo) {
                    double hb = th < 21.84 ? 0 : 0.14 * Math.exp(-Math.pow((th - 22.3) / 0.55, 2) / 2) + (th > 22.3 ? 0.05 * Math.exp(-(th - 22.3) / 3) : 0.05);
                    hb *= th < 21.84 ? 0 : 1;
                    double red = th >= 21.84 && th < 22.6 ? 1 : 0;
                    R += base * hb * (1 + 0.6 * red);
                    G += base * hb;
                    B += base * hb * (1 - 0.4 * red);
                }
                if (sc.dogs) {
                    for (int s = 0; s < 2; s++) {
                        double dd = HaloOptics.angle(d, dogs[s]);
                        double a = 0.55 * Math.exp(-dd * dd / (2 * 0.8 * 0.8));
                        // red on the Sun's side
                        double side = HaloOptics.angle(d, sun) - HaloOptics.angle(dogs[s], sun);
                        double red = side < 0 ? 0.5 : -0.2;
                        R += base * a * (1 + red);
                        G += base * a;
                        B += base * a * (1 - red);
                    }
                }
                if (sc.cza && !Double.isNaN(czaAlt)) {
                    double daz = Math.abs(MoonGeo.norm180(Math.toDegrees(Math.atan2(d[0], d[1])) - sc.sunAz));
                    if (daz < 40) {
                        double off = alt - czaAlt, a = 0.3 * Math.exp(-off * off / (2 * 0.6 * 0.6)) * (1 - daz / 40);
                        R += base * a * (1 + (off < 0 ? 0.8 : -0.5));
                        G += base * a;
                        B += base * a * (1 + (off < 0 ? -0.5 : 0.8));
                    }
                }
                if (sc.bow) {
                    // inside the bow brighter, Alexander's band darker, the colours in order (red outside)
                    double in = ta < 40.5 ? 0.12 : ta < 50.3 ? -0.08 : 0;
                    R += base * in;
                    G += base * in;
                    B += base * in;
                    double[] col = spectrum(ta, 40.6, 42.4, false);
                    R += base * 0.45 * col[0];
                    G += base * 0.45 * col[1];
                    B += base * 0.45 * col[2];
                    if (sc.bow2) {
                        double[] c2 = spectrum(ta, 50.4, 53.4, true);
                        R += base * 0.18 * c2[0];
                        G += base * 0.18 * c2[1];
                        B += base * 0.18 * c2[2];
                    }
                }
                for (double[] p : puffs) {
                    double dd = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, d[0] * p[0] + d[1] * p[1] + d[2] * p[2]))));
                    if (dd > p[3] * 1.6) continue;
                    double cov = Math.exp(-Math.pow(dd / p[3], 4)) * p[4];
                    double wht = base * 1.7;
                    R = R * (1 - cov) + wht * cov;
                    G = G * (1 - cov) + wht * cov;
                    B = B * (1 - cov) + wht * cov * 0.97;
                }
                if (th < 0.4) R = G = B = 50;
                if (alt < 0) R = G = B = 0.03;
                double k = 0.32;
                int r = srgb(R * k) + (int) Math.round(rnd.nextGaussian()), g = srgb(G * k) + (int) Math.round(rnd.nextGaussian()), bb = srgb(B * k) + (int) Math.round(rnd.nextGaussian());
                px[y * camW + x] = 0xFF000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(bb);
            }
        }
        return px;
    }

    static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** A bow's colours at {@code ta} degrees from the antisolar point, violet at {@code lo}, red at {@code hi} (or the other way round). */
    static double[] spectrum(double ta, double lo, double hi, boolean reversed) {
        double t = (ta - lo) / (hi - lo);
        if (reversed) t = 1 - t;
        if (t < -0.15 || t > 1.15) return new double[]{0, 0, 0};
        double w = Math.max(0, 1 - Math.abs(t - 0.5) / 0.65);
        // violet, blue, green, yellow, red along the band
        double r = smoothstep(0.45, 0.95, t), g = Math.exp(-Math.pow((t - 0.5) / 0.25, 2)), b = 1 - smoothstep(0.05, 0.5, t);
        return new double[]{w * (0.2 + r), w * g, w * (0.15 + b)};
    }

    static double smoothstep(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    static void halos(File out) throws Exception {
        System.out.println("== the halo checker on simulated skies (a 25° Sun, a wide camera 100° across)");
        Scene full = new Scene();
        full.halo = full.dogs = full.cza = true;
        Cam cam = new Cam(640, 480, 100, 40, 180);
        int[] a = sky(cam, full, 1);
        HaloFinder.Report ra = HaloFinder.check(a, cam.w, cam.h, cam, HaloOptics.enu(25, 180));
        for (HaloFinder.Seen s : ra.all) if (s.inFrame) System.out.println("   " + s.words());
        check("the 22° halo seen, round most of its ring", ra.get("halo22").seen && ra.get("halo22").share >= 0.6, ra.get("halo22").words());
        check("both sundogs seen", ra.get("sundog-left").seen && ra.get("sundog-right").seen, "");
        check("the circumzenithal arc seen", ra.get("cza").seen, ra.get("cza").words());
        check("no rainbow (it's the other way)", !ra.get("rainbow").seen, "");
        writePng(new File(out, "halo_sky.png"), a, cam.w, cam.h);

        Scene plain = new Scene();
        int[] p = sky(cam, plain, 2);
        HaloFinder.Report rp = HaloFinder.check(p, cam.w, cam.h, cam, HaloOptics.enu(25, 180));
        check("the same sky without them: nothing seen", rp.seenIds().isEmpty(), rp.seenIds().toString() + "; halo " + rp.get("halo22").words());

        int falsePos = 0;
        for (int k = 0; k < 6; k++) {
            Scene cl = new Scene();
            cl.clouds = true;
            int[] c = sky(cam, cl, 10 + k);
            HaloFinder.Report rc = HaloFinder.check(c, cam.w, cam.h, cam, HaloOptics.enu(25, 180));
            if (!rc.seenIds().isEmpty()) {
                falsePos++;
                System.out.println("   clouds " + k + ": " + rc.seenIds());
            }
            if (k == 0) writePng(new File(out, "cloud_sky.png"), c, cam.w, cam.h);
        }
        check("six skies of fair-weather clouds: at most one false catch", falsePos <= 1, falsePos + " of 6");

        Scene halfOff = new Scene();
        halfOff.halo = true;
        Cam aside = new Cam(640, 480, 100, 35, 215);
        int[] hs = sky(aside, halfOff, 4);
        HaloFinder.Report rh = HaloFinder.check(hs, aside.w, aside.h, aside, HaloOptics.enu(25, 180));
        check("the Sun near the edge of the picture: the halo still seen", rh.get("halo22").seen, rh.get("halo22").words());

        System.out.println("== a double rainbow (the Sun 20° up behind you)");
        Scene bow = new Scene();
        bow.bow = bow.bow2 = true;
        bow.sunAlt = 20;
        bow.sunAz = 250;
        Cam back = new Cam(640, 480, 100, 15, 70);
        int[] rb = sky(back, bow, 5);
        HaloFinder.Report rr = HaloFinder.check(rb, back.w, back.h, back, HaloOptics.enu(20, 250));
        System.out.println("   " + rr.get("rainbow").words() + String.format(Locale.US, ", colour %.4f", rr.get("rainbow").colour));
        System.out.println("   " + rr.get("rainbow2").words() + String.format(Locale.US, ", colour %.4f", rr.get("rainbow2").colour));
        check("the main bow seen, red outside", rr.get("rainbow").seen && rr.get("rainbow").colour > 0, "");
        check("the second bow seen, its colours the other way", rr.get("rainbow2").seen, "");
        check("no halo seen facing away from the Sun", !rr.get("halo22").seen, "");
        writePng(new File(out, "rainbow_sky.png"), rb, back.w, back.h);
        Scene wet = new Scene();
        wet.bow = true;
        wet.sunAlt = 20;
        wet.sunAz = 250;
        int[] noBow = sky(back, wet, 6);
        // the same rainy sky with no bow: its colours taken away
        for (int i = 0; i < noBow.length; i++) {
            int q = noBow[i], g = (q >> 8) & 255;
            noBow[i] = 0xFF000000 | g << 16 | g << 8 | g;
        }
        HaloFinder.Report rn = HaloFinder.check(noBow, back.w, back.h, back, HaloOptics.enu(20, 250));
        check("a grey rainy sky: no rainbow", !rn.get("rainbow").seen, rn.get("rainbow").words());
    }

    // ------------------------------------------------------------------------------------------------

    /** The Sky tab's Sun lock (3.7): the Sun found in a daytime RAW frame, a white cloud not taken for it, the compass's error read off. */
    static void sunLock() {
        System.out.println("The Sun lock");
        SensorSpec spec = new SensorSpec();
        int w = 2040, h = 1536;
        spec.width = w;
        spec.height = h;
        Random rnd = new Random(7);
        double sx = 1312.4, sy = 501.7;
        double[] got = SunLock.find(ShortBuffer.wrap(daySky(w, h, spec, rnd, sx, sy, true, false)), w, w, h, spec);
        check("the Sun found in a daytime frame (its glare and a lens flare's streak burnt white), its middle within 3 px",
                got != null && Math.hypot(got[0] - sx, got[1] - sy) < 3, got == null ? "none" : String.format(Locale.US, "(%.1f, %.1f) r %.0f", got[0], got[1], got[2]));
        got = SunLock.find(ShortBuffer.wrap(daySky(w, h, spec, rnd, sx, sy, true, true)), w, w, h, spec);
        check("the Sun found with a sunlit cloud burnt white across the frame", got != null && Math.hypot(got[0] - sx, got[1] - sy) < 3,
                got == null ? "none" : String.format(Locale.US, "(%.1f, %.1f)", got[0], got[1]));
        got = SunLock.find(ShortBuffer.wrap(daySky(w, h, spec, rnd, sx, sy, false, true)), w, w, h, spec);
        check("the white cloud alone isn't taken for the Sun", got == null, got == null ? "" : String.format(Locale.US, "took (%.0f, %.0f)", got[0], got[1]));
        got = SunLock.find(ShortBuffer.wrap(daySky(w, h, spec, rnd, 30, 700, true, false)), w, w, h, spec);
        check("a Sun cut by the frame's edge isn't used", got == null, "");
        got = SunLock.find(ShortBuffer.wrap(daySky(w, h, spec, rnd, sx, sy, false, false)), w, w, h, spec);
        check("a clear sky with no Sun: nothing", got == null, "");

        long t = MoonshotTest.utc(2026, 12, 5, 17, 0);
        double[] truth = Astro.sunEnu(t, LAT * Astro.DEG, LON * Astro.DEG);
        double alt = Astro.altitude(truth), az = Astro.azimuth(truth);
        double[] seen = enu(az - 7.5 * Astro.DEG, alt + 0.3 * Astro.DEG);
        StarLock.Fix f = SunLock.fix(seen, truth, t);
        boolean ok = f != null && Math.abs(f.headingDeg - 7.5) < 0.05 && Math.abs(StarLock.headingOf(f.C) - 7.5) < 0.01;
        double[] put = f != null ? Rot.mulVec(f.C, seen) : null;
        ok &= put != null && Math.abs(MoonGeo.norm180((Astro.azimuth(put) - az) / Astro.DEG)) < 0.01;
        check("the compass 7.5° off: read off from the Sun, and the correction puts the Sun's azimuth right", ok,
                f == null ? "no fix" : String.format(Locale.US, "heading %+.2f°, tilt %.2f°", f.headingDeg, f.tiltDeg));
        check("a 'Sun' 40° from where the compass says is refused", SunLock.fix(enu(az - 40 * Astro.DEG, alt), truth, t) == null, "");
        check("a 'Sun' 6° higher than the Sun (gravity is never that wrong) is refused", SunLock.fix(enu(az, alt + 6 * Astro.DEG), truth, t) == null, "");
    }

    /** The bare-Sun stop (3.7): the 5x's whole frame at its shortest exposure, the Sun's disk (57 px across a radius) burnt white or not. */
    static void bareSun() {
        System.out.println("The bare Sun on the 5x");
        int w = 4080, h = 3072;
        SensorSpec spec = MoonshotTest.spec();
        double r = 57;
        int caught = 0, wrong = 0;
        Random rnd = new Random(3);
        for (int k = 0; k < 12; k++) {
            double cx = 600 + rnd.nextDouble() * 2800, cy = 400 + rnd.nextDouble() * 2200;
            short[] bare = disk(w, h, cx, cy, r, 1023), filtered = disk(w, h, cx, cy, r, 64 + 0.55 * 959);
            if (SunSafety.bareSun(SunSafety.clipped(ShortBuffer.wrap(bare), w, w, h, spec, SunSafety.CLIP_SAMPLES), w, h, r)) caught++;
            if (SunSafety.bareSun(SunSafety.clipped(ShortBuffer.wrap(filtered), w, w, h, spec, SunSafety.CLIP_SAMPLES), w, h, r)) wrong++;
        }
        check("the bare Sun stopped wherever it is in the frame (12 places)", caught == 12, caught + " of 12");
        check("the Sun through a filter never", wrong == 0, wrong + " of 12");
    }

    static short[] disk(int w, int h, double cx, double cy, double r, double level) {
        short[] a = new short[w * h];
        java.util.Arrays.fill(a, (short) 64);
        for (int y = (int) (cy - r - 1); y <= cy + r + 1; y++) {
            for (int x = (int) (cx - r - 1); x <= cx + r + 1; x++) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) a[y * w + x] = (short) Math.min(1023, Math.round(level));
            }
        }
        return a;
    }

    /**
     * Venus by day on the 5x (3.7): a point a little brighter than a bright blue sky that darkens toward the corners (the
     * lens's vignetting) and brightens toward the Sun, found where it is; and nothing found in the same sky without it.
     */
    static void venusDay() {
        System.out.println("Venus in a daytime sky, on the 5x");
        SensorSpec spec = new SensorSpec();
        int w = 1360, h = 1024;
        spec.width = w;
        spec.height = h;
        Random rnd = new Random(11);
        // the Pixel's 5x: about 18" a pixel; the sky 4 or 3 magnitudes a square arcsecond; Venus -4.5, its light in a 2.5-pixel blur
        double[][] cases = {{4.0, 812.3, 377.8}, {3.0, 402.6, 690.2}};
        for (double[] cs : cases) {
            double skyMag = cs[0], vx = cs[1], vy = cs[2];
            double perPx = Math.pow(10, -0.4 * (-4.5 - skyMag)) / (18.4 * 18.4);
            short[] a = daySky5x(w, h, rnd, vx, vy, perPx);
            MoonFinder.Spot day = PointFinder.find(ShortBuffer.wrap(a), w, w, h, spec, null, 0, true);
            MoonFinder.Spot old = PointFinder.find(ShortBuffer.wrap(a), w, w, h, spec, null, 0, false);
            check(String.format(Locale.US, "Venus found in a sky of %.0f mag/arcsec² (its light %.1f pixels' worth of sky), within half a pixel", skyMag, perPx),
                    day != null && day.ok && Math.hypot(day.x - vx, day.y - vy) < 0.5,
                    (day != null && day.ok ? String.format(Locale.US, "(%.2f, %.2f)", day.x, day.y) : "none")
                            + "; the night's whole-frame sky " + (old != null && old.ok ? String.format(Locale.US, "finds (%.0f, %.0f)", old.x, old.y) : "misses it"));
        }
        MoonFinder.Spot none = PointFinder.find(ShortBuffer.wrap(daySky5x(w, h, rnd, -100, -100, 0)), w, w, h, spec, null, 0, true);
        check("the same sky without Venus: nothing found", none == null || !none.ok, none != null && none.ok ? String.format(Locale.US, "took (%.0f, %.0f)", none.x, none.y) : "");
    }

    /**
     * The 5x's RAW frame by day (RGGB, 10 bits): the sky at a fifth of the range in the middle, a third darker in the
     * corners and brighter toward one side; shot noise as a sensor's at its lowest gain; Venus ({@code flux} pixels' worth of sky) as a blur.
     */
    static short[] daySky5x(int w, int h, Random rnd, double vx, double vy, double flux) {
        short[] a = new short[w * h];
        double black = 64, range = 1023 - 64, sig = 2.5 / 2.355;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double rx = (x - w / 2.0) / (w / 2.0), ry = (y - h / 2.0) / (w / 2.0);
                double vig = 1 - 0.35 * (rx * rx + ry * ry) / 1.56;
                double sky = 0.2 * range * vig * (1 + 0.25 * x / w);
                double v = sky;
                if (flux > 0) {
                    double d2 = (x - vx) * (x - vx) + (y - vy) * (y - vy);
                    v += flux * sky * Math.exp(-d2 / (2 * sig * sig)) / (2 * Math.PI * sig * sig);
                }
                // shot noise: about 3 electrons a level
                v += rnd.nextGaussian() * Math.sqrt(Math.max(1, v) / 3);
                a[y * w + x] = (short) Math.max(0, Math.min(1023, Math.round(black + v)));
            }
        }
        return a;
    }

    static double[] enu(double az, double alt) {
        return new double[]{Math.sin(az) * Math.cos(alt), Math.cos(az) * Math.cos(alt), Math.sin(alt)};
    }

    /**
     * A daytime RAW frame at a photo's exposure (RGGB, 10 bits): the sky a fifth of the range with a gradient and noise;
     * the Sun ({@code sun}) at (sx, sy), burnt white to its glare's edge with a lens flare's streak; and a sunlit cloud
     * burnt white in a long lumpy band ({@code cloud}).
     */
    static short[] daySky(int w, int h, SensorSpec spec, Random rnd, double sx, double sy, boolean sun, boolean cloud) {
        short[] a = new short[w * h];
        double black = 64, white = 1023, range = white - black;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = 0.2 * range * (1 + 0.3 * (y / (double) h) + 0.1 * x / w);
                if (sun) {
                    double r = Math.hypot(x - sx, y - sy);
                    v += r < 13 ? 1e6 : 30000 * Math.exp(-(r - 13) / 18);
                    // the flare's streak: two pixels wide, 120 long, down and right
                    double u = ((x - sx) + (y - sy)) / Math.sqrt(2), q = ((x - sx) - (y - sy)) / Math.sqrt(2);
                    if (u > 0 && u < 120 && Math.abs(q) < 1) v += 2000;
                }
                if (cloud) {
                    double cx = 420 + 30 * Math.sin(y / 23.0), cy = 1150;
                    double dx = (x - cx) / 230, dy = (y - cy) / (60 + 15 * Math.sin(x / 31.0));
                    if (dx * dx + dy * dy < 1) v += range;
                }
                v += rnd.nextGaussian() * 3;
                a[y * w + x] = (short) Math.max(0, Math.min(white, Math.round(black + v)));
            }
        }
        return a;
    }

    static void writePng(File f, int[] argb, int w, int h) throws Exception {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        im.setRGB(0, 0, w, h, argb, 0, w);
        javax.imageio.ImageIO.write(im, "png", f);
    }

    // ------------------------------------------------------------------------------------------------

    static void today() {
        System.out.println("== today's Sun, Philadelphia, Friday December 4, 2026");
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        double lat = 39.95, lon = -75.17;
        long now = MoonshotTest.utc(2026, 12, 4, 15, 0);
        DayGuide.Day d = DayGuide.day(lat, lon, now, ny);
        for (String s : DayGuide.lines(d, ny)) System.out.println("  " + s);
        // the US Naval Observatory's: sunrise 7:05 AM, sunset 4:36 PM, transit 11:51 AM, 26.7° (Philadelphia, December 4)
        check("sunrise about 7:05 AM, sunset about 4:36 PM", near(d.sunrise, MoonshotTest.utc(2026, 12, 4, 12, 5), 3) && near(d.sunset, MoonshotTest.utc(2026, 12, 4, 21, 36), 3),
                com.brandon.nightsky.processing.Tonight.clock(d.sunrise, ny) + ", " + com.brandon.nightsky.processing.Tonight.clock(d.sunset, ny));
        check("highest about 11:51 AM, 27° up", near(d.noon, MoonshotTest.utc(2026, 12, 4, 16, 51), 2) && Math.abs(d.noonAlt - 27.6) < 1,
                String.format(Locale.US, "%s, %.1f°", com.brandon.nightsky.processing.Tonight.clock(d.noon, ny), d.noonAlt));
        check("9 h 31 min of daylight, about a minute shorter than yesterday", Math.abs(d.dayMin - 571) < 4 && d.changeMin < -0.5 && d.changeMin > -2,
                String.format(Locale.US, "%.0f min, %+.1f", d.dayMin, d.changeMin));
        check("sunrise in the south-east, sunset in the south-west", "south-east".equals(DayGuide.way(d.sunriseAz)) && "south-west".equals(DayGuide.way(d.sunsetAz)),
                String.format(Locale.US, "%.0f°, %.0f°", d.sunriseAz, d.sunsetAz));
        check("golden hour before sunset, blue hour after", d.goldenPm < d.sunset && d.bluePm > d.sunset && d.bluePmEnd > d.bluePm
                && d.bluePmEnd - d.bluePm < 20 * 60_000L, "");
        List<double[]> path = DayGuide.sunPath(d, lat, lon, 10);
        List<double[]> hours = DayGuide.hourMarks(d, lat, lon, ny);
        check("the Sun's path from sunrise to sunset, 9 hour marks", path.size() > 50 && Math.abs(path.get(0)[3]) < 0.02 && hours.size() == 9,
                path.size() + " points, " + hours.size() + " marks");
        DayGuide.Venus v = DayGuide.venus(lat, lon, MoonshotTest.utc(2026, 12, 4, 15, 0), ny);
        System.out.println("  " + DayGuide.venusWords(v, ny));
        check("Venus at -4.8 or so, 27-31% lit, 40\" across, 44-48° west of the Sun: findable in daylight", v.mag < -4.6 && v.illum > 0.25 && v.illum < 0.36
                        && v.sizeArcsec > 36 && v.sizeArcsec < 46 && v.elong > 42 && v.elong < 48 && v.rightOfSun && v.findable,
                String.format(Locale.US, "%.2f, %.0f%%, %.0f\", %.0f°", v.mag, v.illum * 100, v.sizeArcsec, v.elong));
    }

    static boolean near(long t, long want, double minutes) {
        return Math.abs(t - want) <= minutes * 60_000L;
    }

    /**
     * The Moon by day (3.8) over the week round December 2026's new Moon: a waning crescent in the morning sky beside
     * Venus, then too near the Sun to see, then back as a waxing crescent in the afternoon; at first quarter, up all
     * afternoon. The physics, not the minutes: findable only 25° or more from the Sun and 5° or more up, the lit side
     * toward the Sun (waning in the morning west of it, waxing in the afternoon east of it).
     */
    static void moonDay() {
        System.out.println("== the Moon by day, Philadelphia, December 5 to 17, 2026");
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        double lat = 39.95, lon = -75.17;
        // Saturday December 5, 9 AM: a waning crescent, low in the south-east to south, beside Venus
        long sat = MoonshotTest.utc(2026, 12, 5, 14, 0);
        DayGuide.MoonDay m = DayGuide.moon(lat, lon, sat, ny);
        String w = DayGuide.moonWords(m, ny);
        System.out.println("  " + w);
        check("Saturday 9 AM: a waning crescent up in daylight, 5-20% lit, 30-50° from the Sun, in the southern sky", m.findable && !m.waxing
                        && m.illum > 0.05 && m.illum < 0.2 && m.elong > 30 && m.elong < 50 && m.az > 120 && m.az < 220
                        && w.startsWith("The Moon is up in the daylight now: a waning crescent"),
                String.format(Locale.US, "%.0f%% lit, %.0f° up at %.0f°, %.0f° from the Sun", m.illum * 100, m.alt, m.az, m.elong));
        DayGuide.Venus v = DayGuide.venus(lat, lon, sat, ny);
        double[] me = Astro.moonEnu(sat, Math.toRadians(lat), Math.toRadians(lon));
        double sep = Math.toDegrees(Astro.sep(me, v.enu));
        check("Saturday morning the Moon is within 15° of Venus (a fist or so)", sep < 15, String.format(Locale.US, "%.1f°", sep));
        // the window of the rest of a day: always inside it the Moon is findable, and the edges are its rule's edges
        boolean inside = m.fromMs > 0 && m.toMs >= m.fromMs;
        for (long t = m.fromMs; inside && t <= m.toMs; t += 10 * 60_000L) inside = DayGuide.moon(lat, lon, t, ny).findable;
        check("Saturday's window: findable from start to end", inside,
                com.brandon.nightsky.processing.Tonight.clock(m.fromMs, ny) + " to " + com.brandon.nightsky.processing.Tonight.clock(m.toMs, ny));
        // Tuesday December 8, noon: a day from new Moon, lost in the glare all day
        DayGuide.MoonDay tue = DayGuide.moon(lat, lon, MoonshotTest.utc(2026, 12, 8, 17, 0), ny);
        String tw = DayGuide.moonWords(tue, ny);
        System.out.println("  " + tw);
        check("Tuesday noon: under 25° from the Sun, not findable the rest of the day, \"lost in the glare\"", !tue.findable && tue.fromMs == 0
                && tue.elong < 25 && tw.contains("lost in the glare"), String.format(Locale.US, "%.0f° from the Sun, %.0f%% lit", tue.elong, tue.illum * 100));
        // Friday December 11, 7:30 AM: not up yet, but in the daytime sky later, waxing
        DayGuide.MoonDay fri = DayGuide.moon(lat, lon, MoonshotTest.utc(2026, 12, 11, 12, 30), ny);
        String fw = DayGuide.moonWords(fri, ny);
        System.out.println("  " + fw);
        check("Friday morning: a waxing crescent in the daytime sky later today, at its highest in the south", !fri.findable && fri.waxing
                        && fri.fromMs > MoonshotTest.utc(2026, 12, 11, 12, 30) && fri.toMs > fri.fromMs && fri.bestAz > 135 && fri.bestAz < 235
                        && fw.startsWith("The Moon is in today's daytime sky from"),
                com.brandon.nightsky.processing.Tonight.clock(fri.fromMs, ny) + " to " + com.brandon.nightsky.processing.Tonight.clock(fri.toMs, ny)
                        + String.format(Locale.US, ", best %.0f° up at %.0f°", fri.bestAlt, fri.bestAz));
        // Thursday December 17, 3 PM: near first quarter, high in the south-east to south, about 90° from the Sun
        DayGuide.MoonDay q = DayGuide.moon(lat, lon, MoonshotTest.utc(2026, 12, 17, 20, 0), ny);
        System.out.println("  " + DayGuide.moonWords(q, ny));
        check("Thursday 17th, 3 PM: near first quarter, findable, 70-110° east of the Sun", q.findable && q.waxing && q.illum > 0.3 && q.illum < 0.7
                && q.elong > 70 && q.elong < 110, String.format(Locale.US, "%.0f%% lit, %.0f° up at %.0f°, %.0f° from the Sun", q.illum * 100, q.alt, q.az, q.elong));
        // at night the words say it's up at night, not lost in the glare
        DayGuide.MoonDay night = DayGuide.moon(lat, lon, MoonshotTest.utc(2026, 12, 18, 4, 0), ny);
        String nw = DayGuide.moonWords(night, ny);
        check("at 11 PM: not in the daytime sky, and not \"lost in the glare\"", !night.findable && !nw.contains("glare"), nw);
    }

    // ------------------------------------------------------------------------------------------------

    /** The station's least angle from the Sun's middle seen from a place: {radians, at ms, Sun radius rad, time inside}. */
    static double[] slow(Sgp4 o, double latDeg, double lonDeg, long t0, long t1) {
        double best = 9, at = 0, rho = 0, inside = 0;
        SatSky.Look look = new SatSky.Look();
        SatSky.Site site = new SatSky.Site(Math.toRadians(latDeg), Math.toRadians(lonDeg), 0);
        for (long t = t0; t <= t1; t += 5) {
            double jd = Astro.jdUtc(t / 1000.0);
            if (!SatSky.look(o, -1.8, site.moment(jd), look)) continue;
            double[] s = Astro.sunEnu(t, Math.toRadians(latDeg), Math.toRadians(lonDeg));
            double c = look.enu[0] * s[0] + look.enu[1] * s[1] + look.enu[2] * s[2];
            double sep = Math.acos(Math.max(-1, Math.min(1, c)));
            rho = Math.toRadians(SunGeo.view(t, latDeg, lonDeg).radius);
            if (sep < rho) inside += 0.005;
            if (sep < best) {
                best = sep;
                at = t;
            }
        }
        return new double[]{best, at, rho, inside};
    }

    static void transits() {
        System.out.println("== the space station's crossings of the Sun (a synthetic ISS-like orbit, ten days)");
        Sgp4 o = TransitTest.iss();
        long from = MoonshotTest.utc(2026, 12, 1, 0, 0), to = from + 10 * 86_400_000L;
        List<TransitFinder.Transit> wide = TransitFinder.find(TransitFinder.SUN, o, 25544, "ISS", TransitFinder.ISS_SPAN_M, LAT, LON, 0, from, to, 1500);
        System.out.println("  " + wide.size() + " centre lines within 1500 km");
        check("found several", wide.size() >= 3, wide.size() + "");
        int n = 0, lineOk = 0, lengthOk = 0;
        for (TransitFinder.Transit tr : wide) {
            if (n >= 5) break;
            n++;
            double[] s = slow(o, tr.lat, tr.lon, tr.timeMs - 3000, tr.timeMs + 3000);
            boolean line = s[0] / s[2] < 0.06 && Math.abs(s[1] - tr.timeMs) < 200;
            if (line) lineOk++;
            if (Math.abs(s[3] - tr.durationS) < Math.max(0.03, 0.08 * tr.durationS)) lengthOk++;
            System.out.println(String.format(Locale.US, "  %s: %.3f radii off on the line; %.2f s (said %.2f), strip %.1f km, the Sun %.0f° up there, %s",
                    new java.util.Date(tr.timeMs), s[0] / s[2], s[3], tr.durationS, 2 * tr.halfWidthKm, tr.moonAltLine, tr.body == TransitFinder.SUN ? "the Sun" : "?"));
        }
        check("on each centre line the station covers the Sun's middle", lineOk == n, lineOk + " of " + n);
        check("each lasts as long as it says (under 2 seconds)", lengthOk == n, lengthOk + " of " + n);
        boolean sane = true;
        String odd = "";
        for (TransitFinder.Transit tr : wide) {
            // low in the sky the station is farther and the strip runs long across the ground: up to a few seconds, 100 km
            boolean ok = tr.body == TransitFinder.SUN && tr.durationS > 0.1 && tr.durationS < 4 && tr.halfWidthKm > 1 && tr.halfWidthKm < 60;
            if (!ok) odd += String.format(Locale.US, " [%.2f s, strip %.1f km, the Sun %.0f° up]", tr.durationS, 2 * tr.halfWidthKm, tr.moonAltLine);
            sane &= ok;
        }
        check("every one a crossing of the Sun, under 4 s, a few km wide", sane, odd);
    }

    // ------------------------------------------------------------------------------------------------

    static void hunt() throws Exception {
        System.out.println("== the daytime sky's Sky Hunt cards");
        com.brandon.nightsky.processing.BrightStars stars = SimRunner.loadCatalog();
        com.brandon.nightsky.processing.SkyWindow.Catalogue cat = new com.brandon.nightsky.processing.SkyWindow.Catalogue(stars);
        SkyHunt.Deck deck = SkyHunt.deck(com.brandon.nightsky.processing.SkyWindow.sky(cat, MoonshotTest.utc(2026, 12, 5, 3, 0), LAT, LON, true), stars);
        SkyHunt h = new SkyHunt();
        TimeZone tz = TimeZone.getTimeZone("America/New_York");
        int day = deck.of(SkyHunt.Set.DAY).size();
        check("nineteen daytime cards in the deck (3.9: the Earth measured, and to 2%; 3.12: the Sunbeam Finder's five)", day == 19, day + "");
        long t = MoonshotTest.utc(2026, 12, 5, 17, 0);
        String[] ids = {"day:sun", "day:sunspots", "day:halo22", "day:sundog", "day:rainbow"};
        SkyHunt.Outcome last = null;
        for (String id : ids) last = h.caught(deck, deck.get(id), t += 60_000, false, tz, null);
        check("five daytime catches: the Daytime Astronomer and Sky Optics badges", h.badges.containsKey("daytime") && h.badges.containsKey("optics"),
                h.badges.keySet().toString());
        check("a halo feature's card", "day:sundog".equals(SkyHunt.dayCard("sundog-right")) && "day:cza".equals(SkyHunt.dayCard("cza"))
                && SkyHunt.dayCard("parhelic") == null, "");
        check("the catch says so", last != null && last.lines().get(0).startsWith("New card: A rainbow"), last == null ? "" : last.lines().toString());
    }
}
