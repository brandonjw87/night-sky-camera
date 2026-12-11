package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.CameraModel;
import com.brandon.nightsky.processing.ColorCalibration;
import com.brandon.nightsky.processing.ColorMath;
import com.brandon.nightsky.processing.LoopChart;
import com.brandon.nightsky.processing.Master;
import com.brandon.nightsky.processing.PlanetLoop;
import com.brandon.nightsky.processing.Planets;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SessionLibrary;
import com.brandon.nightsky.processing.SessionSky;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.SkySolver;

import java.io.File;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Random;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12), off the phone. The loop's dates against the research note's, which came from another
 * ephemeris (PyEphem's VSOP87, not the app's table): Mars stops on 11 January 2027 and goes forward again on 2 April,
 * Jupiter on 14 December and 14 April (a day either way); the oppositions on 19 February at 15:51 UT and 11 February
 * at 00:29 UT; Mars closest, 0.6779 AU, on 20 February. Then the distance from how fast Mars slides back: dots on the
 * true track with 0.02° of noise must give it within 10% of the true 101.4 million km. Then Mars in a simulated
 * night's photo ({@link SkySim}'s frames, developed as the app does): found within 0.02° of where it was put; put 1°
 * from Regulus, Regulus is never taken for it; left out, "no Mars in this photo". Then the chart, drawn.
 * <p>
 * Usage: PlanetLoopTest [work dir]
 */
public final class PlanetLoopTest {
    static int failed;
    static final TimeZone NY = TimeZone.getTimeZone("America/New_York"), UTC = TimeZone.getTimeZone("UTC");

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        File work = new File(args.length > 0 ? args[0] : ".");
        work.mkdirs();
        BrightStars cat = SimRunner.loadCatalog();
        dates();
        distance();
        photos(cat, work);
        chart(cat, work);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(UTC, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static String when(double jdTt) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM yyyy HH:mm 'UT'", Locale.US);
        f.setTimeZone(UTC);
        return f.format(new java.util.Date(PlanetLoop.utcMs(jdTt)));
    }

    /** Within a day of a date the research gives (the whole of that UT day counts as the date). */
    static boolean nearDay(double jdTt, int y, int mo, int d) {
        long t = PlanetLoop.utcMs(jdTt), day0 = utc(y, mo, d, 0, 0);
        return t >= day0 - 86400_000L && t < day0 + 2 * 86400_000L;
    }

    // ------------------------------------------------------------------------------------------------
    // The dates, against the research note's (PyEphem)

    static void dates() {
        System.out.println("-- the loops' dates against the research note's (PyEphem, VSOP87)");
        PlanetLoop.Loop mars = PlanetLoop.season(PlanetLoop.MARS, PlanetLoop.jdTt(utc(2026, 12, 11, 12, 0)));
        PlanetLoop.Loop jup = PlanetLoop.season(PlanetLoop.JUPITER, PlanetLoop.jdTt(utc(2026, 12, 11, 12, 0)));
        check("Mars stops on 11 January 2027, a day either way", nearDay(mars.backJd, 2027, 1, 11), when(mars.backJd));
        check("Mars goes forward again on 2 April 2027, a day either way", nearDay(mars.forwardJd, 2027, 4, 2), when(mars.forwardJd));
        check("Jupiter stops on 14 December 2026, a day either way", nearDay(jup.backJd, 2026, 12, 14), when(jup.backJd));
        check("Jupiter goes forward again on 14 April 2027, a day either way", nearDay(jup.forwardJd, 2027, 4, 14), when(jup.forwardJd));
        double mo = (PlanetLoop.utcMs(mars.oppositionJd) - utc(2027, 2, 19, 15, 51)) / 60000.0;
        check("Mars at opposition on 19 February at 15:51 UT, 30 minutes either way", Math.abs(mo) <= 30,
                String.format(Locale.US, "%s, %+.0f min", when(mars.oppositionJd), mo));
        // the app's planet table (Standish's approximate elements) is good to about 400" in Jupiter's longitude round the
        // Sun, a couple of arcminutes as seen from here at opposition, where the two longitudes part at 2.9' an hour: the
        // research's half hour is tighter than that, so Jupiter's is held to the hour (3.11's foils allow it 0.7 h)
        double jo = (PlanetLoop.utcMs(jup.oppositionJd) - utc(2027, 2, 11, 0, 29)) / 60000.0;
        check("Jupiter at opposition on 11 February at 00:29 UT, an hour either way (the app's table for Jupiter)", Math.abs(jo) <= 60,
                String.format(Locale.US, "%s, %+.0f min", when(jup.oppositionJd), jo));
        double cd = (PlanetLoop.utcMs(mars.closestJd) - utc(2027, 2, 20, 0, 0)) / 86400_000.0;
        check("Mars closest on 20 February, a day either way, 0.6779 AU (0.0005 either way)", Math.abs(cd) <= 1
                && Math.abs(mars.closestAu - 0.6779) <= 0.0005, String.format(Locale.US, "%s, %.5f AU", when(mars.closestJd), mars.closestAu));
        // the stations from the app's own sums, by another road: the track sampled each hour, its RA's step changing sign
        double[] st = stationsByHours(PlanetLoop.MARS, mars.oppositionJd - 70, mars.oppositionJd + 70);
        check("the stations as the track sampled hourly has them (within an hour)", Math.abs(st[0] - mars.backJd) * 24 <= 1.01
                && Math.abs(st[1] - mars.forwardJd) * 24 <= 1.01, when(st[0]) + ", " + when(st[1]));
        double w = mars.widthDeg();
        check("Mars backs up about 18° between its stations (the research: 18° wide)", w > 17 && w < 21, String.format(Locale.US, "%.1f°", w));
    }

    /** The stations from the track sampled each hour: where its right ascension's step changes sign. */
    static double[] stationsByHours(int k, double t0, double t1) {
        double[] out = {Double.NaN, Double.NaN};
        double prev = Double.NaN, last = Astro.raDec(PlanetLoop.at(k, t0).dir)[0];
        for (double t = t0 + 1 / 24.0; t < t1; t += 1 / 24.0) {
            double ra = Astro.raDec(PlanetLoop.at(k, t).dir)[0], step = Math.IEEEremainder(ra - last, 2 * Math.PI);
            if (!Double.isNaN(prev) && prev > 0 && step <= 0 && Double.isNaN(out[0])) out[0] = t - 0.5 / 24;
            if (!Double.isNaN(prev) && prev < 0 && step >= 0 && Double.isNaN(out[1])) out[1] = t - 0.5 / 24;
            prev = step;
            last = ra;
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // The distance

    static void distance() {
        System.out.println("-- how far away, from how fast Mars slides back");
        PlanetLoop.Loop mars = PlanetLoop.season(PlanetLoop.MARS, PlanetLoop.jdTt(utc(2027, 1, 15, 12, 0)));
        Random r = new Random(7);
        double worst = 0;
        double[] got = new double[20];
        for (int trial = 0; trial < got.length; trial++) {
            PlanetLoop.Diary d = new PlanetLoop.Diary();
            // six clear nights round opposition, at about 11 PM in New York, 0.02° of noise each way
            int[] days = {-11, -7, -3, 2, 6, 10};
            for (int dd : days) {
                long t = PlanetLoop.utcMs(mars.oppositionJd) + dd * 86400_000L + (long) (r.nextGaussian() * 3 * 3600_000L);
                double[] v = PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(t)).dir;
                double[] rd = Astro.raDec(v);
                PlanetLoop.Point p = new PlanetLoop.Point();
                p.utcMs = t;
                p.raDeg = rd[0] / Astro.DEG + r.nextGaussian() * 0.02 / Math.cos(rd[1]);
                p.decDeg = rd[1] / Astro.DEG + r.nextGaussian() * 0.02;
                p.sigmaDeg = 0.02;
                d.add(p, NY);
            }
            PlanetLoop.Distance dist = PlanetLoop.distance(d.points, mars);
            got[trial] = dist.km;
            worst = Math.max(worst, Math.abs(dist.km / 101.4e6 - 1));
            if (trial == 0) {
                System.out.println("  " + PlanetLoop.distanceWords(dist, mars, NY));
                check("the true distance at opposition is the research's 101.4 million km", Math.abs(dist.trueKm / 1e6 - 101.4) < 0.2,
                        String.format(Locale.US, "%.2f million km", dist.trueKm / 1e6));
                // the speeds from how far each is from the Sun: at opposition the three are nearly in a line, so Mars is
                // the Earth's distance from the Sun plus Mars's from the Earth (0.989 + 0.678 AU: the research's 1.656 AU
                // is a slip for 1.666, which makes its 22.11 km/s 21.98)
                double rMars = Planets.seen(PlanetLoop.MARS, mars.oppositionJd).sunAu;
                double rEarth = Astro.sunOfDate(mars.oppositionJd)[3] / Astro.AU_KM, line = rEarth + mars.closestAu;
                double vE = 29.78 * Math.sqrt(2 / rEarth - 1), vM = 29.78 * Math.sqrt(2 / line - 1 / 1.5237);
                check("the Earth passes Mars at about 8 km/s: the speeds from the Earth's and Mars's distances from the Sun, in a line",
                        Math.abs(dist.earthKmS - vE) < 0.02 && Math.abs(dist.marsKmS - vM) < 0.05 && Math.abs(rMars - line) < 0.003
                                && dist.passKmS > 7.9 && dist.passKmS < 8.3,
                        String.format(Locale.US, "%.2f - %.2f = %.2f km/s; Mars %.4f AU from the Sun, %.4f + %.4f in a line", dist.earthKmS, dist.marsKmS,
                                dist.passKmS, rMars, rEarth, mars.closestAu));
            }
        }
        check("six dots with 0.02° of noise give the distance within 10% of 101.4 million km, in all of 20 tries", worst <= 0.10,
                String.format(Locale.US, "worst %.1f%% off; first tries %.1f, %.1f, %.1f million km", 100 * worst, got[0] / 1e6, got[1] / 1e6, got[2] / 1e6));
        PlanetLoop.Diary few = new PlanetLoop.Diary();
        for (int dd : new int[]{-5, 0, 5}) {
            PlanetLoop.Point p = new PlanetLoop.Point();
            p.utcMs = PlanetLoop.utcMs(mars.oppositionJd) + dd * 86400_000L;
            double[] rd = Astro.raDec(PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(p.utcMs)).dir);
            p.raDeg = rd[0] / Astro.DEG;
            p.decDeg = rd[1] / Astro.DEG;
            p.sigmaDeg = 0.02;
            few.add(p, NY);
        }
        PlanetLoop.Distance none = PlanetLoop.distance(few.points, mars);
        String w = PlanetLoop.distanceWords(none, mars, NY);
        check("three dots aren't enough, and the words say one more will do", !none.ok && w.startsWith("How far away is Mars? 1 more point within 12 days of 19 February"), w);
    }

    // ------------------------------------------------------------------------------------------------
    // Mars in a photo

    /** The simulated night: 04:30 UT on 20 February 2027 (11:30 PM in New York, the night after opposition), 40 N 75 W. */
    static final int FRAMES = 8, SCALE = 2;

    static void photos(BrightStars cat, File work) throws Exception {
        System.out.println("-- Mars in a simulated night's photo (SkySim's frames, developed as the app does)");
        long start = utc(2027, 2, 20, 4, 30);
        int W = 4080 / SCALE, H = 3072 / SCALE;
        CameraModel truth = CameraModel.nominal(W, H, 2875.0 / SCALE);
        truth.cx = W / 2.0 + 14.0 / SCALE;
        truth.cy = H / 2.0 - 9.0 / SCALE;
        truth.k1 = -0.045;
        truth.k2 = 0.018;
        truth.source = "truth";
        double lon = -75;
        File root = new File(work, "sessions");
        deleteAll(root);
        root.mkdirs();
        int regulus = -1;
        for (int i = 0; i < cat.n && regulus < 0; i++) if ("Regulus".equals(cat.name[i])) regulus = i;
        double[] reg = cat.vec(regulus);
        // Mars where the app's table has it in the session's middle, as bright as it is then (-1.1) and as red
        SkySim probe = MergeTest.night(W, H, truth, cat, start, lon, SCALE);
        double secs = FRAMES * (probe.frameExp + probe.gap);
        long mid = start + Math.round(secs * 500);
        double[] mars = PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(mid)).dir;
        double mag = Planets.seen(PlanetLoop.MARS, PlanetLoop.jdTt(mid)).mag;
        double kelvin = ColorCalibration.kelvin(1.36f);
        // its twin, 1° west of Regulus (towards smaller right ascension), as bright
        double[] rd = Astro.raDec(reg);
        double[] twin = Astro.vec(rd[0] - 1.0 * Astro.DEG / Math.cos(rd[1]), rd[1]);
        System.out.printf(Locale.US, "  Mars at RA %.4f°, Dec %+.4f°, magnitude %.2f, %.2f° from Regulus; its twin %.2f° from Regulus%n",
                Astro.raDec(mars)[0] / Astro.DEG, Astro.raDec(mars)[1] / Astro.DEG, mag, Astro.sep(mars, reg) / Astro.DEG,
                Astro.sep(twin, reg) / Astro.DEG);
        SessionStore withMars = night(cat, truth, start, lon, root, 7, new double[][]{mars, twin}, mag, kelvin, secs);
        SessionStore without = night(cat, truth, start, lon, root, 8, new double[][]{}, mag, kelvin, secs);

        SessionLibrary.Entry e = SessionLibrary.entry(withMars);
        long t0 = System.currentTimeMillis();
        PlanetLoop.Found f = PlanetLoop.measure(e, cat);
        long took = System.currentTimeMillis() - t0;
        double off = f != null && f.found ? Astro.sep(Astro.vec(f.raDeg * Astro.DEG, f.decDeg * Astro.DEG), mars) / Astro.DEG : Double.NaN;
        check("Mars found in the developed photo within 0.02° of where it was put", f != null && f.found && off <= 0.02,
                f == null ? "nothing" : f.found ? String.format(Locale.US, "%.4f° off (%.1f\" ); sigma %.4f°; %d stars round it fit to %.2f px; %d ms",
                        off, off * 3600, f.sigmaDeg, f.stars, f.rmsPx, took) : f.why);
        check("  and its sigma says how well: under 0.02°, and the error within three of it", f != null && f.found && f.sigmaDeg < 0.02
                && off <= 3 * f.sigmaDeg + 0.002, f == null || !f.found ? "" : String.format(Locale.US, "%.4f° off, sigma %.4f°", off, f.sigmaDeg));
        check("  its light far over the least that counts (a magnitude-5.5 star's), and no more than Mars should have (its middle clips)",
                f != null && f.found && f.flux > 10 * f.leastFlux && f.flux < f.expectedFlux * 4,
                f == null || !f.found ? "" : String.format(Locale.US, "%.2f magnitudes fainter than it should be, %.2f magnitudes over the least that counts",
                        -2.5 * Math.log10(f.flux / f.expectedFlux), 2.5 * Math.log10(f.flux / f.leastFlux)));
        // the twin, 1° from Regulus: measured where it is, Regulus never taken
        Master.Meta m = e.developMaster();
        SkySolver.Solution sol = m.solution();
        PlanetLoop.Found tw = measureAt(m, withMars, sol, twin, mag, cat);
        double twOff = tw.found ? Astro.sep(Astro.vec(tw.raDeg * Astro.DEG, tw.decDeg * Astro.DEG), twin) / Astro.DEG : Double.NaN;
        double twReg = tw.found ? Astro.sep(Astro.vec(tw.raDeg * Astro.DEG, tw.decDeg * Astro.DEG), reg) / Astro.DEG : Double.NaN;
        check("Mars put 1° from Regulus: found where it was put (within 0.02°), not on Regulus", tw.found && twOff <= 0.02 && twReg > 0.9,
                tw.found ? String.format(Locale.US, "%.4f° off, %.3f° from Regulus", twOff, twReg) : tw.why);
        // Mars thought to be right beside Regulus with nothing there: Regulus is within the search's reach and must not be taken
        double[] beside = Astro.vec(rd[0] + 0.2 * Astro.DEG / Math.cos(rd[1]), rd[1]);
        PlanetLoop.Found br = measureAt(m, withMars, sol, beside, mag, cat);
        check("Mars looked for 0.2° from Regulus with nothing there: Regulus isn't taken for it (\"" + PlanetLoop.NO_MARS + "\")",
                !br.found && br.inView && PlanetLoop.NO_MARS.equals(br.why), br.found ? String.format(Locale.US, "took a light at RA %.4f Dec %.4f",
                        br.raDeg, br.decDeg) : br.why);
        // the same night with no Mars
        PlanetLoop.Found none = PlanetLoop.measure(SessionLibrary.entry(without), cat);
        check("the same sky with no Mars in it: \"" + PlanetLoop.NO_MARS + "\"", none != null && none.inView && !none.found
                && PlanetLoop.NO_MARS.equals(none.why), none == null ? "can't say" : none.found ? "found something" : none.why);
        // the scan: one point a night, the photo with no Mars remembered as looked at
        PlanetLoop.Diary d = new PlanetLoop.Diary();
        PlanetLoop.Loop loop = PlanetLoop.season(PlanetLoop.MARS, PlanetLoop.jdTt(start));
        List<PlanetLoop.Point> added = PlanetLoop.scan(d, root, cat, loop, NY);
        check("the photos scanned: one point (the night's), the other photo looked at and remembered", added.size() == 1 && d.points.size() == 1
                && d.tried.size() == 2 && "point".equals(d.tried.get(withMars.dir.getName())) && PlanetLoop.NO_MARS.equals(d.tried.get(without.dir.getName())),
                added.size() + " added, tried " + d.tried);
        List<PlanetLoop.Point> again = PlanetLoop.scan(d, root, cat, loop, NY);
        check("  scanned again: nothing new", again.isEmpty() && d.points.size() == 1, again.size() + " added");
        // written and read back, as JSON and as a table
        File docs = new File(work, "Documents_NightSky");
        d.write(docs, NY);
        PlanetLoop.Diary back = PlanetLoop.Diary.read(docs);
        String csv = new String(java.nio.file.Files.readAllBytes(new File(docs, PlanetLoop.CSV).toPath()), "UTF-8");
        check("the diary written to Documents/NightSky and read back the same, with its table", back.points.size() == 1
                && Math.abs(back.points.get(0).raDeg - d.points.get(0).raDeg) < 1e-6 && back.points.get(0).night.equals("2027-02-19")
                && back.tried.equals(d.tried) && csv.startsWith("point,night,utc,local_time,ra_deg,dec_deg,sigma_deg,source,session\n1,2027-02-19,2027-02-20T04:3"),
                csv.split("\n").length > 1 ? csv.split("\n")[1] : csv);
        // a window point the same night doesn't take the photo's place
        if (d.points.isEmpty()) {
            check("one point a night: the Sky Window's doesn't replace the night's photo", false, "no photo point to try it on");
            return;
        }
        PlanetLoop.Point w = new PlanetLoop.Point();
        w.utcMs = start + 3600_000L;
        w.raDeg = d.points.get(0).raDeg;
        w.decDeg = d.points.get(0).decDeg;
        w.sigmaDeg = 0.001;
        w.source = PlanetLoop.WINDOW;
        int n = d.add(w, NY);
        check("one point a night: the Sky Window's doesn't replace the night's photo", n == -1 && d.points.size() == 1
                && PlanetLoop.PHOTO.equals(d.points.get(0).source), "add gave " + n);
    }

    /** Mars looked for at {@code dir} in a session's master, as the app's own measure does from a square of it. */
    static PlanetLoop.Found measureAt(Master.Meta m, SessionStore s, SkySolver.Solution sol, double[] dir, double mag, BrightStars cat) {
        double[] p = sol.pixel(dir);
        double scale = Math.toDegrees(Astro.sep(sol.direction(p[0], p[1]), sol.direction(p[0] + 1, p[1])));
        Master.Crop c = Master.readCrop(m.image(s.dir), (int) Math.floor(p[0]), (int) Math.floor(p[1]), (int) Math.ceil(PlanetLoop.FIELD_DEG / scale));
        return PlanetLoop.measure(c, sol, dir, mag, cat);
    }

    /** A night's session over Leo, screen down with its long side north-south, with lights put in at {@code extra}, developed. */
    static SessionStore night(BrightStars cat, CameraModel truth, long start, double lon, File root, long seed, double[][] extra, double mag,
                              double kelvin, double secs) throws Exception {
        SkySim sim = MergeTest.night(truth.width, truth.height, truth, cat, start, lon, SCALE);
        // the top edge north, leaning 8° towards the south: Leo, 26° from the top of the sky, in the frame
        sim.setAttitude(0, 8, 180);
        for (double[] x : extra) sim.addStar(x, mag, kelvin);
        SensorSpec spec = sim.spec(true);
        ColorMath.compute(spec, ColorMath.DEFAULT_CCT);
        SessionStore st = MergeTest.capture(sim, spec, root, FRAMES, seed);
        SessionSky sky = MergeTest.sky(sim, cat, start, lon);
        Properties p = spec.toProperties();
        p.setProperty("mode", "deep");
        p.setProperty("durationSec", Long.toString(Math.round(secs)));
        p.setProperty("state", "captured");
        p.setProperty("capture.startWallMs", Long.toString(start));
        sky.toProperties(p);
        st.writeSettings(p);
        LibraryTest.develop(st, spec, sky, start, sim);
        return st;
    }

    static void deleteAll(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File c : l) deleteAll(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ------------------------------------------------------------------------------------------------
    // The chart

    static void chart(BrightStars cat, File out) throws Exception {
        System.out.println("-- the chart");
        PlanetLoop.Loop mars = PlanetLoop.season(PlanetLoop.MARS, PlanetLoop.jdTt(utc(2027, 1, 15, 12, 0)));
        PlanetLoop.Loop jup = PlanetLoop.season(PlanetLoop.JUPITER, PlanetLoop.jdTt(utc(2027, 1, 15, 12, 0)));
        PlanetLoop.Diary d = new PlanetLoop.Diary();
        Random r = new Random(3);
        int[][] nights = {{2026, 12, 18}, {2027, 1, 2}, {2027, 1, 16}, {2027, 1, 29}, {2027, 2, 9}, {2027, 2, 14}, {2027, 2, 17}, {2027, 2, 22},
                {2027, 2, 26}, {2027, 3, 12}, {2027, 3, 27}, {2027, 4, 15}};
        for (int[] n : nights) {
            long t = utc(n[0], n[1], n[2], 4, 30);
            double[] rd = Astro.raDec(PlanetLoop.at(PlanetLoop.MARS, PlanetLoop.jdTt(t)).dir);
            PlanetLoop.Point p = new PlanetLoop.Point();
            p.utcMs = t;
            p.raDeg = rd[0] / Astro.DEG + r.nextGaussian() * 0.02;
            p.decDeg = rd[1] / Astro.DEG + r.nextGaussian() * 0.02;
            p.sigmaDeg = 0.02;
            d.add(p, NY);
        }
        PlanetLoop.Distance dist = PlanetLoop.distance(d.points, mars);
        LoopChart.Chart c = LoopChart.plan(mars, jup, d, dist, cat, 2000, NY);
        int[] sky = LoopChart.sky(c, cat);
        AwtPainter ap = new AwtPainter(sky, c.w, c.h);
        LoopChart.Drawn dr = LoopChart.paint(ap, c);
        PhotoVideoTest.writePng(ap.pixels(), c.w, c.h, new File(out, "mars_loop.png"));
        System.out.println("  wrote " + new File(out, "mars_loop.png").getAbsolutePath() + " (" + c.w + " x " + c.h + ")");
        check("the chart: Mars's path, its month ticks, the three marks, Jupiter's loop, 12 dots, Leo and Cancer, Regulus named",
                dr.pathSegments > 100 && dr.ticks >= 5 && dr.stations == 3 && dr.jupiterSegments > 50 && dr.dots == 12 && dr.figures == 2 && dr.regulus,
                String.format(Locale.US, "%d path segments, %d ticks, %d marks, %d of Jupiter's, %d dots, %d figures, Regulus %s", dr.pathSegments, dr.ticks,
                        dr.stations, dr.jupiterSegments, dr.dots, dr.figures, dr.regulus));
        System.out.println("  " + c.caption);
        System.out.println("  " + c.distance);
    }
}
