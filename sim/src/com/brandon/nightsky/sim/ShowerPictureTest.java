package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.Painter;
import com.brandon.nightsky.processing.PostProcessor;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SatMatch;
import com.brandon.nightsky.processing.SatSky;
import com.brandon.nightsky.processing.SessionStore;
import com.brandon.nightsky.processing.ShowerPicture;
import com.brandon.nightsky.processing.SkySolver;
import com.brandon.nightsky.processing.Tonight;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Random;
import java.util.TimeZone;

/**
 * The shower picture (3.10) on the Geminids' peak night of 2026, at 40 N 75 W: three sessions with the phone lying
 * screen-down (10 PM, 1 AM and 4 AM, New York time), 30 Geminids from the shower's radiant as seen from there (each a
 * little off it, as a shower's own meteors are) and 6 sporadic meteors. The 1 AM session's meteors are drawn into its
 * frames and go through the whole pipeline (capture, the stack, the streak finding, {@link MeteorLog}, meteors.csv);
 * the 10 PM and 4 AM sessions' are written as the pipeline writes them ({@link MeteorLog#measure} on each trail's true
 * ends, {@link MeteorLog#csv}). Beside them on the phone: the next night's session, a rehearsal the same night, a list
 * holding three of the 10 PM meteors again, and a meteor its session couldn't place on the sky.
 * <p>
 * Scored against what was drawn: the night read back from the session folders (its sessions, each meteor once, the
 * unplaced one left out); the picture's projection checked on its own stars (each bright star's light where the
 * gnomonic projection about the picture's centre puts it); every meteor on its true line in the picture (both drawn
 * ends within 1.5 px of the line its true ends make, and where it crossed along it), none twice, none extra; the
 * radiant measured from the lines alone within 1.5 degrees of the true one (the shower's radiant as seen at each
 * meteor's time); the caption's counts and times; "Trace them back" reaching the radiant; the replay's meteors
 * appearing one by one in the order they flew; and a night of sporadic meteors only saying there's no clear radiant.
 * <p>
 * Usage: ShowerPictureTest [outDir] [scale=2] [frames=25] [seed=7]
 */
public final class ShowerPictureTest {
    static final double DEG = Astro.DEG;
    static final double LAT = SatSessionTest.LAT, LON = SatSessionTest.LON;
    static final TimeZone NY = TimeZone.getTimeZone("America/New_York");
    /** Meteors drawn this far from the radiant at most (degrees): inside the picture's reach. */
    static final double FAR_DEG = 63;

    /** A meteor drawn, and what became of it. */
    static final class Truth {
        String name;
        /** Its shower (null: sporadic), its session (0, 1, 2) and frame. */
        MeteorShowers.Shower shower;
        int session, frame;
        SkySim.Meteor m;
        /** Where it began and ended (J2000), and the shower's radiant as seen when it flew (members). */
        double[] a, b, radiant;
        /** Its record's time (Unix ms): its frame's start, by the phone's clock. */
        double recordMs;
        boolean pipeline;
        /** Its record, as written (null: the pipeline didn't find it). */
        MeteorLog.Meteor record;
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "shower-out");
        int scale = args.length > 1 ? Integer.parseInt(args[1]) : 2;
        int frames = args.length > 2 ? Integer.parseInt(args[2]) : 25;
        long seed = args.length > 3 ? Long.parseLong(args[3]) : 7;
        out.mkdirs();
        BrightStars catalog = SimRunner.loadCatalog();
        MeteorShowers.Shower gem = MeteorShowers.byCode("GEM");
        Random rnd = new Random(seed);
        boolean ok = true;
        ok &= unitChecks();

        // ---- the night: 10 PM, 1 AM, 4 AM in New York (UTC-5) on the night of 13 December 2026
        long[] starts = {utc(2026, 12, 14, 3, 0), utc(2026, 12, 14, 6, 0), utc(2026, 12, 14, 9, 0)};
        String[] ids = {"20261213_220000", "20261214_010000", "20261214_040000"};
        int[] members = {12, 8, 10}, sporadic = {2, 2, 2};
        File root = new File(out, "sessions");
        deleteTree(root);
        root.mkdirs();
        List<Truth> truth = new ArrayList<Truth>();
        List<List<MeteorLog.Meteor>> lists = new ArrayList<List<MeteorLog.Meteor>>();
        for (int k = 0; k < 3; k++) {
            boolean pipe = k == 1;
            SkySim sim = SatSessionTest.newSim(scale, starts[k], catalog);
            sim.planeFrame = -1;
            int nf = pipe ? frames : 120;
            List<Truth> ts = plan(sim, k, nf, members[k], sporadic[k], gem, rnd, pipe);
            truth.addAll(ts);
            List<MeteorLog.Meteor> recs;
            if (pipe) {
                for (Truth t : ts) sim.meteors.add(t.m);
                SatSessionTest.Result r = SatSessionTest.run(new File(out, "pipeline"), sim, nf, seed, starts[k], catalog, null, true, 0, 30, true);
                if (r.out.solution == null) {
                    System.out.println("the 1 AM session's frames weren't placed on the sky  FAIL");
                    System.out.println("FAILED");
                    System.exit(1);
                }
                recs = r.out.meteors;
                ok &= found(r, ts);
                write(root, ids[k], starts[k], (int) Math.round(nf * (sim.frameExp + sim.gap)), r.meteorsCsv == null ? "" : r.meteorsCsv, false);
            } else {
                recs = new ArrayList<MeteorLog.Meteor>();
                SatSky.Site site = new SatSky.Site(LAT * DEG, LON * DEG, 0);
                for (Truth t : ts) {
                    t.record = record(sim, t, site, rnd);
                    recs.add(t.record);
                }
                if (k == 2) {
                    // a meteor in a frame the stars didn't place (cloud): its list has it, but not on the sky
                    MeteorLog.Meteor lost = record(sim, ts.get(0), site, rnd);
                    lost.unit = ts.get(0).frame + 1;
                    lost.fromMs += 1000 * (sim.frameExp + sim.gap);
                    lost.toMs += 1000 * (sim.frameExp + sim.gap);
                    lost.ra0 = lost.dec0 = lost.ra1 = lost.dec1 = Double.NaN;
                    recs.add(lost);
                }
                write(root, ids[k], starts[k], (int) Math.round(nf * (sim.frameExp + sim.gap)), MeteorLog.csv(recs), false);
            }
            lists.add(recs);
        }
        // beside them: the next night, a rehearsal tonight, and three of the 10 PM meteors listed again
        List<MeteorLog.Meteor> again = new ArrayList<MeteorLog.Meteor>(lists.get(0).subList(0, 3));
        write(root, "20261214_230000", utc(2026, 12, 15, 4, 0), 1800, MeteorLog.csv(again), false);
        write(root, "20261213_233000", utc(2026, 12, 14, 4, 30), 600, MeteorLog.csv(again), true);
        write(root, "20261214_020000", utc(2026, 12, 14, 7, 0), 600, MeteorLog.csv(again), false);

        // ---- read back as the app reads it
        System.out.println("-- the night read back");
        ShowerPicture.Night night = ShowerPicture.night(root, "session_" + ids[1], NY);
        int recorded = 0;
        for (Truth t : truth) if (t.record != null) recorded++;
        boolean nightOk = night.date.equals("2026-12-13") && night.sessions.size() == 4 && night.twice == 3 && night.unplaced == 1
                && night.meteors.size() == recorded;
        for (ShowerPicture.Session s : night.sessions) {
            System.out.printf(Locale.US, "  %s: %d meteors in its list, %d not on the sky%n", s.folder, s.meteors, s.unplaced);
            nightOk &= !s.folder.equals("session_20261214_230000") && !s.folder.equals("session_20261213_233000");
        }
        double lastT = -1;
        for (MeteorLog.Meteor m : night.meteors) {
            nightOk &= m.fromMs >= lastT;
            lastT = m.fromMs;
        }
        System.out.printf(Locale.US, "  night of %s: %d sessions, %d meteors (%d drawn and recorded), %d listed twice, %d not on the sky%n",
                night.date, night.sessions.size(), night.meteors.size(), recorded, night.twice, night.unplaced);
        System.out.println("== night: " + (nightOk ? "PASS" : "FAIL"));
        ok &= nightOk;

        // ---- where the lines meet
        System.out.println("-- the radiant from the meteors alone");
        ShowerPicture.Fit fit = ShowerPicture.fit(night.meteors);
        double[] trueRad = new double[3];
        int nm = 0;
        for (Truth t : truth) {
            if (t.shower == null || t.record == null) continue;
            for (int i = 0; i < 3; i++) trueRad[i] += t.radiant[i];
            nm++;
        }
        trueRad = SatSessionTest.norm(trueRad);
        double[] listedPeak = gem.radiant(MeteorShowers.solarLongitude(Astro.jdUtc(starts[1] / 1000.0)));
        boolean fitOk = fit.radiant != null && fit.clear;
        double err = fit.radiant != null ? Astro.sep(fit.radiant, trueRad) / DEG : Double.NaN;
        int sporIn = 0, gemIn = 0;
        for (int i = 0; i < night.meteors.size(); i++) {
            if (!fit.inLine[i]) continue;
            if (night.meteors.get(i).shower == gem) gemIn++;
            else sporIn++;
        }
        fitOk &= err <= 1.5 && gemIn >= nm - 2;
        System.out.printf(Locale.US, "  measured RA %.2f Dec %+.2f, %.2f deg from the true radiant (RA %.2f Dec %+.2f, the shower's as seen, "
                        + "over %d Geminids), %.2f deg from the list's for 1 AM; +-%.2f deg; %d lines meet there (%d Geminids, %d others) of %d; "
                        + "%.1f would by chance, odds %.1e%n", deg(Astro.raDec(fit.radiant)[0]), deg(Astro.raDec(fit.radiant)[1]), err,
                deg(Astro.raDec(trueRad)[0]), deg(Astro.raDec(trueRad)[1]), nm, Astro.sep(fit.radiant, listedPeak) / DEG, fit.sigmaDeg,
                fit.lines, gemIn, sporIn, fit.usable, fit.chance, fit.odds);
        System.out.println("== radiant: " + (fitOk ? "PASS" : "FAIL"));
        ok &= fitOk;

        // ---- the picture
        ShowerPicture.Picture pic = ShowerPicture.plan(night, fit, catalog, 2000, NY);
        int[] sky = ShowerPicture.sky(pic, catalog);
        ok &= stars(pic, sky, catalog);
        ok &= lines(pic, truth, scale);
        ok &= words(pic, truth, fit, gem);
        AwtPainter ap = new AwtPainter(sky, pic.w, pic.h);
        ShowerPicture.Drawn d = ShowerPicture.paint(ap, pic, pic.lines.size(), -1, false, null);
        PhotoVideoTest.writePng(ap.pixels(), pic.w, pic.h, new File(out, "shower.png"));
        AwtPainter tp = new AwtPainter(sky, pic.w, pic.h);
        ShowerPicture.Drawn dt = ShowerPicture.paint(tp, pic, pic.lines.size(), -1, true, null);
        PhotoVideoTest.writePng(tp.pixels(), pic.w, pic.h, new File(out, "shower_traced.png"));
        ok &= traced(pic, d, dt);
        ok &= replay(night, fit, catalog, out);

        // ---- a night of sporadic meteors only
        ok &= sporadicNight(catalog, starts, ids, scale, rnd, out);
        System.out.println(ok ? "ALL PASS" : "FAILED");
        if (!ok) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------------
    // The meteors drawn

    /** A session's meteors: Geminids then sporadic ones, each in a frame of its own, shuffled through the session. */
    static List<Truth> plan(SkySim sim, int session, int frames, int members, int sporadic, MeteorShowers.Shower gem, Random rnd, boolean pipe) {
        List<Integer> free = new ArrayList<Integer>();
        for (int f = 2; f < frames - 2; f += 2) free.add(f);
        java.util.Collections.shuffle(free, rnd);
        List<Truth> out = new ArrayList<Truth>();
        double[] centre = radiantSeen(sim, gem, sim.frameStart(frames / 2));
        for (int k = 0; k < members + sporadic; k++) {
            int f = free.get(k);
            Truth t = k < members ? member(sim, f, gem, rnd, frames, pipe) : sporadic(sim, f, rnd, frames, centre);
            if (t == null) throw new IllegalStateException("no meteor placed in frame " + f);
            t.session = session;
            t.pipeline = pipe;
            t.name = (t.shower != null ? t.shower.member : "sporadic") + " " + (session + 1) + "." + (k + 1);
            // the phone's clock: 0.3 s ahead in the pipeline's session
            t.recordMs = sim.startUnixMs + sim.frameStart(f) * 1000 + (pipe ? SatSessionTest.CLOCK_ERR_S * 1000 : 0);
            out.add(t);
        }
        return out;
    }

    /**
     * A Geminid in frame f: from the shower's radiant as seen then, give or take its spread (its own radiant within 2
     * degrees of the shower's, as the shower's members' are), somewhere in the picture, wholly within {@link #FAR_DEG}
     * of the radiant; long and bright enough in the pipeline's session for the streak finder.
     */
    static Truth member(SkySim sim, int f, MeteorShowers.Shower sh, Random rnd, int frames, boolean pipe) {
        for (int tries = 0; tries < 4000; tries++) {
            double dur = 0.45 + 0.45 * rnd.nextDouble();
            double t0 = sim.frameStart(f) + 0.3 + (sim.frameExp - 0.6 - dur) * rnd.nextDouble(), tm = t0 + dur / 2;
            double[] shower = radiantSeen(sim, sh, tm);
            double spread = sh.spread * DEG * Math.sqrt(-2 * Math.log(1 - rnd.nextDouble()));
            if (spread > 2 * DEG) continue;
            double[] rad = SatSessionTest.offset(shower, spread, 2 * Math.PI * rnd.nextDouble());
            double[] mid = MeteorSessionTest.inPicture(sim, f, rnd);
            double d = Astro.sep(mid, rad);
            if (d < (pipe ? 18 : 10) * DEG || d > FAR_DEG * DEG - 6 * DEG) continue;
            double w = MeteorShowers.angularSpeed(sh.speed, d / DEG, MeteorSessionTest.altitude(sim, tm, mid));
            double len = w * dur * DEG, a = d - len / 2;
            if (a < 3 * DEG || d + len / 2 > FAR_DEG * DEG) continue;
            double dot = MeteorSessionTest.dot(mid, rad);
            double[] T = SatSessionTest.norm(new double[]{mid[0] - dot * rad[0], mid[1] - dot * rad[1], mid[2] - dot * rad[2]});
            double c = Math.cos(a), s = Math.sin(a);
            double[] from = {rad[0] * c + T[0] * s, rad[1] * c + T[1] * s, rad[2] * c + T[2] * s};
            double[] dir = {T[0] * c - rad[0] * s, T[1] * c - rad[1] * s, T[2] * c - rad[2] * s};
            Truth t = new Truth();
            t.shower = sh;
            t.frame = f;
            t.radiant = shower;
            double mag = pipe ? -1.5 + 2 * rnd.nextDouble() : -1.5 + 3 * rnd.nextDouble();
            t.m = new SkySim.Meteor(t0, dur, from, dir, w, mag, frames);
            t.a = from;
            t.b = t.m.at(t0 + dur);
            return t;
        }
        return null;
    }

    /** A sporadic meteor in frame f ({@link MeteorSessionTest#sporadic}: lined up with no active shower), within reach of the night's radiant. */
    static Truth sporadic(SkySim sim, int f, Random rnd, int frames, double[] centre) {
        for (int tries = 0; tries < 400; tries++) {
            MeteorSessionTest.Truth s = MeteorSessionTest.sporadic(sim, f, rnd, frames);
            if (s == null) continue;
            double[] a = s.m.from, b = s.m.at(s.m.startSec + s.m.durationSec);
            if (Astro.sep(a, centre) > FAR_DEG * DEG || Astro.sep(b, centre) > FAR_DEG * DEG) continue;
            Truth t = new Truth();
            t.frame = f;
            t.m = s.m;
            t.a = a;
            t.b = b;
            return t;
        }
        return null;
    }

    /** A shower's radiant as seen t seconds into the session (J2000): moved by its drift, and towards the sim's zenith. */
    static double[] radiantSeen(SkySim sim, MeteorShowers.Shower sh, double t) {
        double jd = Astro.jdUtc(sim.startUnixMs / 1000.0 + t);
        return MeteorShowers.apparentRadiant(sh.radiant(MeteorShowers.solarLongitude(jd)), MeteorSessionTest.zenith(sim, t), sh.speed);
    }

    /**
     * A drawn meteor's record as the pipeline writes it: its trail's true ends in the stack's pixels (its first frame's
     * camera; either way round, as the streak finder gives them) through {@link MeteorLog#measure}, its frame's times.
     */
    static MeteorLog.Meteor record(SkySim sim, Truth t, SatSky.Site site, Random rnd) {
        double[] R = sim.cameraToJ2000(0), Rt = Rot.transpose(R);
        double[] pa = pixel(sim, Rt, t.a), pb = pixel(sim, Rt, t.b);
        boolean swap = rnd.nextBoolean();
        SatMatch.Streak s = new SatMatch.Streak();
        s.unit = t.frame;
        s.plan = t.frame;
        s.kind = "meteor";
        s.x0 = (float) (swap ? pb : pa)[0];
        s.y0 = (float) (swap ? pb : pa)[1];
        s.x1 = (float) (swap ? pa : pb)[0];
        s.y1 = (float) (swap ? pa : pb)[1];
        SkySolver.Solution sol = new SkySolver.Solution();
        sol.R = R;
        sol.model = sim.truth;
        double jd = Astro.jdUtc(sim.startUnixMs / 1000.0 + sim.frameStart(t.frame) + sim.frameExp / 2);
        MeteorLog.Meteor m = MeteorLog.measure(s, sol, site, jd, Math.toDegrees(1 / sim.truth.fx), sim.frameExp);
        m.fromMs = t.recordMs;
        m.toMs = t.recordMs + sim.frameExp * 1000;
        m.kept = true;
        m.mag = t.m.peakMag;
        return m;
    }

    static double[] pixel(SkySim sim, double[] Rt, double[] j) {
        double[] b = new double[3], p = new double[2];
        Rot.apply(Rt, j[0], j[1], j[2], b);
        if (!sim.truth.project(b[0], b[1], b[2], p)) throw new IllegalStateException("behind the camera");
        return p;
    }

    /** The pipeline's meteors matched to those drawn: each drawn one found once, in its frame, on its path; nothing else. */
    static boolean found(SatSessionTest.Result r, List<Truth> ts) {
        System.out.println("-- the 1 AM session through the pipeline");
        boolean ok = true;
        List<MeteorLog.Meteor> used = new ArrayList<MeteorLog.Meteor>();
        for (Truth t : ts) {
            MeteorLog.Meteor best = null;
            double bestOff = 0.3 * DEG;
            for (MeteorLog.Meteor m : r.out.meteors) {
                if (m.unit != t.frame || Double.isNaN(m.ra0)) continue;
                double off = Math.max(across(t, m.ra0, m.dec0), across(t, m.ra1, m.dec1));
                if (off < bestOff) {
                    bestOff = off;
                    best = m;
                }
            }
            t.record = best;
            if (best != null) used.add(best);
            boolean right = best != null && (t.shower == null ? best.shower == null : best.shower == t.shower);
            ok &= right;
            System.out.printf(Locale.US, "  %-16s frame %2d, %4.1f deg, mag %+.1f: %s%n", t.name, t.frame, t.m.speedDegS * t.m.durationSec, t.m.peakMag,
                    best == null ? "NOT FOUND" : String.format(Locale.US, "%s, ends %.3f deg off its path%s", best.what(), bestOff / DEG, right ? "" : "  WRONG SHOWER"));
        }
        for (MeteorLog.Meteor m : r.out.meteors) {
            if (used.contains(m)) continue;
            ok = false;
            System.out.printf(Locale.US, "  unit %d: %s at RA %.2f Dec %+.2f is no meteor drawn  FALSE METEOR%n", m.unit, m.what(), m.ra0, m.dec0);
        }
        System.out.println("== pipeline: " + (ok ? "PASS" : "FAIL"));
        return ok;
    }

    /** How far a point (degrees RA, Dec) is from meteor t's great circle (radians). */
    static double across(Truth t, double ra, double dec) {
        double[] n = SatSessionTest.norm(SatSessionTest.cross(t.a, t.b));
        return Math.abs(Math.asin(MeteorSessionTest.dot(Astro.vec(ra * DEG, dec * DEG), n)));
    }

    /** A session's folder as the app leaves it: its settings and its meteor list. */
    static void write(File root, String id, long startMs, int durationSec, String csv, boolean rehearsal) throws IOException {
        File d = new File(root, "session_" + id);
        if (!d.mkdirs() && !d.isDirectory()) throw new IOException("can't make " + d);
        SessionStore s = new SessionStore(d);
        Properties p = new Properties();
        p.setProperty("state", "developed");
        p.setProperty("mode", "deep");
        p.setProperty("keepMeteors", "true");
        p.setProperty("capture.startWallMs", Long.toString(startMs));
        p.setProperty("capture.durationSec", Integer.toString(durationSec));
        p.setProperty("lat", Double.toString(LAT));
        p.setProperty("lon", Double.toString(LON));
        if (rehearsal) p.setProperty("rehearsal", "true");
        s.writeSettings(p);
        s.writeText(PostProcessor.METEORS_CSV, csv);
    }

    // ------------------------------------------------------------------------------------------------
    // The picture

    /** The test's own gnomonic projection: where a J2000 direction falls, from the picture's centre (its RA and Dec), scale and origin. */
    static double[] project(ShowerPicture.Picture p, double[] v) {
        double[] c = p.centre;
        double ra = Math.atan2(c[1], c[0]), dec = Math.asin(c[2]);
        double[] e = {-Math.sin(ra), Math.cos(ra), 0};
        double[] n = {-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
        double z = MeteorSessionTest.dot(v, c);
        if (z <= 0) return null;
        // looking up with north up, east is on the left
        return new double[]{p.cx - p.scale * MeteorSessionTest.dot(v, e) / z, p.cy - p.scale * MeteorSessionTest.dot(v, n) / z};
    }

    /** The projection checked on the picture's own stars: the brightest ones' light centred where the gnomonic projection puts them. */
    static boolean stars(ShowerPicture.Picture p, int[] sky, BrightStars cat) {
        System.out.println("-- the stars on the picture");
        int tried = 0, good = 0;
        double worst = 0;
        boolean twins = false;
        for (int i = 0; i < cat.n && tried < 14; i++) {
            if (cat.vmag[i] > 2.2) continue;
            double[] q = project(p, cat.vec(i));
            if (q == null || q[0] < 30 || q[1] < 200 || q[0] > p.w - 30 || q[1] > p.skyH - 30) continue;
            // another star whose light reaches into the box round this one would pull the centroid (a faint one's dot
            // reaches 5 px, a bright one's glow 28; one more than 4 magnitudes fainter pulls it too little to matter, and
            // two a hair apart, as Castor's two stars are, add up in one place)
            boolean crowded = false;
            for (int j = 0; j < cat.n && !crowded; j++) {
                if (j == i || cat.vmag[j] > 6.5 || cat.vmag[j] - cat.vmag[i] >= 4) continue;
                double[] o = project(p, cat.vec(j));
                if (o == null) continue;
                double d = Math.hypot(o[0] - q[0], o[1] - q[1]), reach = (cat.vmag[j] < 2.5 ? 28 : 5) * p.w / 2000.0;
                crowded = d >= 0.5 && d < 6 + reach;
            }
            if (crowded) continue;
            tried++;
            double sx = 0, sy = 0, sw = 0, floor = Double.MAX_VALUE;
            int cx = (int) Math.floor(q[0]), cy = (int) Math.floor(q[1]);
            for (int y = cy - 5; y <= cy + 5; y++) for (int x = cx - 5; x <= cx + 5; x++) floor = Math.min(floor, luma(sky[y * p.w + x]));
            for (int y = cy - 5; y <= cy + 5; y++) {
                for (int x = cx - 5; x <= cx + 5; x++) {
                    double v = luma(sky[y * p.w + x]) - floor;
                    sx += v * (x + 0.5);
                    sy += v * (y + 0.5);
                    sw += v;
                }
            }
            double e = sw > 0 ? Math.hypot(sx / sw - q[0], sy / sw - q[1]) : 99;
            worst = Math.max(worst, e);
            if (e <= 0.5) good++;
            if ("Castor".equals(cat.name[i]) || "Pollux".equals(cat.name[i])) twins = true;
            System.out.printf(Locale.US, "  %-12s mag %+.1f at (%6.1f, %6.1f): its light %.2f px from there%s%n", cat.label(i), cat.vmag[i], q[0], q[1], e,
                    e <= 0.5 ? "" : "  OFF");
        }
        boolean ok = tried >= 8 && good == tried && twins;
        System.out.printf(Locale.US, "== stars: %s (%d of %d bright stars within 0.5 px, worst %.2f px%s)%n", ok ? "PASS" : "FAIL", good, tried, worst,
                twins ? ", Castor or Pollux among them" : ", NEITHER CASTOR NOR POLLUX");
        return ok;
    }

    /**
     * Every meteor on its true line: its drawn ends within 1.5 px of the line its true ends make in the picture, and
     * where it crossed along it (a written record's ends within 1.5 px of its true ends; the pipeline's within the
     * streak finder's reach along it), each once, and no other lines.
     */
    static boolean lines(ShowerPicture.Picture p, List<Truth> truth, int scale) {
        System.out.println("-- the meteors on the picture");
        boolean ok = true;
        int landed = 0, should = 0, twice = 0;
        double worstAcross = 0, worstAlong = 0;
        for (Truth t : truth) {
            if (t.record == null) continue;
            should++;
            List<ShowerPicture.Line> mine = new ArrayList<ShowerPicture.Line>();
            for (ShowerPicture.Line l : p.lines) if (Math.abs(l.m.fromMs - t.recordMs) < 2 && l.m.unit == t.frame) mine.add(l);
            if (mine.size() != 1) {
                ok = false;
                if (mine.size() > 1) twice++;
                System.out.printf(Locale.US, "  %-16s drawn %d times  WRONG%n", t.name, mine.size());
                continue;
            }
            ShowerPicture.Line l = mine.get(0);
            double[] A = project(p, t.a), B = project(p, t.b);
            double across = Math.max(distance(A, B, l.x0, l.y0), distance(A, B, l.x1, l.y1));
            double along;
            if (!t.pipeline) {
                // where it began first when that's known, else either way round
                double fw = Math.max(Math.hypot(l.x0 - A[0], l.y0 - A[1]), Math.hypot(l.x1 - B[0], l.y1 - B[1]));
                double bw = Math.max(Math.hypot(l.x0 - B[0], l.y0 - B[1]), Math.hypot(l.x1 - A[0], l.y1 - A[1]));
                along = l.m.flew ? fw : Math.min(fw, bw);
            } else {
                // the streak finder's ends are good to about two of its cells along the trail (8 px at the stack's scale)
                double slack = stretch(p, t, 8.0 * scale / 2875.0);
                double len = Math.hypot(B[0] - A[0], B[1] - A[1]), u0 = along(A, B, l.x0, l.y0), u1 = along(A, B, l.x1, l.y1);
                along = Math.max(0, Math.max(Math.max(-Math.min(u0, u1), Math.max(u0, u1) - len) - slack, 0));
            }
            boolean on = across <= 1.5 && along <= 1.5;
            worstAcross = Math.max(worstAcross, across);
            worstAlong = Math.max(worstAlong, along);
            if (on) landed++;
            else ok = false;
            boolean gold = t.shower != null;
            if (l.member != gold) ok = false;
            System.out.printf(Locale.US, "  %-16s #%2d %s, %5.0f px long: %.2f px off its line, %.2f px off its ends%s%s%n", t.name, l.number,
                    l.member ? "gold" : "grey", Math.hypot(l.x1 - l.x0, l.y1 - l.y0), across, along, on ? "" : "  OFF ITS LINE",
                    l.member != gold ? "  WRONG COLOUR" : "");
        }
        int extra = p.lines.size() - landed;
        ok &= extra == 0 && twice == 0 && p.offPicture == 0 && landed == should;
        System.out.printf(Locale.US, "== meteors: %s (%d of %d on their true lines, worst %.2f px across and %.2f px along; %d drawn twice, %d lines "
                + "drawn in all, %d off the picture)%n", ok ? "PASS" : "FAIL", landed, should, worstAcross, worstAlong, twice, p.lines.size(), p.offPicture);
        return ok;
    }

    /** Picture pixels per radian along meteor t's line, at its middle, times {@code ang}. */
    static double stretch(ShowerPicture.Picture p, Truth t, double ang) {
        double[] mid = SatSessionTest.norm(new double[]{t.a[0] + t.b[0], t.a[1] + t.b[1], t.a[2] + t.b[2]});
        double[] u = SatSessionTest.norm(new double[]{t.b[0] - t.a[0], t.b[1] - t.a[1], t.b[2] - t.a[2]});
        double h = 1e-4;
        double[] q0 = project(p, mid), q1 = project(p, SatSessionTest.norm(new double[]{mid[0] + h * u[0], mid[1] + h * u[1], mid[2] + h * u[2]}));
        return Math.hypot(q1[0] - q0[0], q1[1] - q0[1]) / h * ang;
    }

    /** Distance (px) of (x, y) from the line through A and B. */
    static double distance(double[] A, double[] B, double x, double y) {
        double dx = B[0] - A[0], dy = B[1] - A[1], len = Math.hypot(dx, dy);
        return Math.abs((x - A[0]) * dy - (y - A[1]) * dx) / len;
    }

    /** How far along the line from A towards B (x, y) is (px). */
    static double along(double[] A, double[] B, double x, double y) {
        double dx = B[0] - A[0], dy = B[1] - A[1], len = Math.hypot(dx, dy);
        return ((x - A[0]) * dx + (y - A[1]) * dy) / len;
    }

    /** The caption's counts and times, and what it says of the radiant. */
    static boolean words(ShowerPicture.Picture p, List<Truth> truth, ShowerPicture.Fit fit, MeteorShowers.Shower gem) {
        System.out.println("-- the words");
        int n = 0, members = 0;
        double first = Double.MAX_VALUE, last = -1;
        for (Truth t : truth) {
            if (t.record == null) continue;
            n++;
            if (t.shower == gem) members++;
            first = Math.min(first, t.recordMs);
            last = Math.max(last, t.recordMs);
        }
        String want = n + " meteors, " + Tonight.clock((long) first, NY) + " to " + Tonight.clock((long) last, NY) + ", " + members + " Geminids";
        String says = "Your meteors point back to a spot " + String.format(Locale.US, "%.1f°", Astro.sep(fit.radiant, p.listed) / DEG)
                + " from the Geminid radiant.";
        boolean ok = p.caption.equals(want) && p.verdict.startsWith(says) && p.shower == gem && "The Geminids".equals(p.title)
                && p.subtitle.equals("Night of December 13, 2026") && "shower:GEM".equals(p.huntCard) && p.legend.contains("couldn't be placed");
        System.out.println("  title:   " + p.title + " / " + p.subtitle);
        System.out.println("  caption: " + p.caption + (p.caption.equals(want) ? "" : "  WANTED " + want));
        System.out.println("  verdict: " + p.verdict);
        System.out.println("  legend:  " + p.legend);
        System.out.println("  Sky Hunt card: " + p.huntCard);
        System.out.println("== words: " + (ok ? "PASS" : "FAIL"));
        return ok;
    }

    /** "Trace them back": each line that points back drawn on backwards to beside the radiant; the radiant marked. */
    static boolean traced(ShowerPicture.Picture p, ShowerPicture.Drawn plain, ShowerPicture.Drawn tr) {
        System.out.println("-- trace them back");
        int n = 0, near = 0, gold = 0;
        double worst = 0;
        for (ShowerPicture.Line l : p.lines) {
            if (Double.isNaN(l.tx)) continue;
            n++;
            if (l.member) gold++;
            // its far end: where its line passes nearest the measured radiant, as near as the line's own offset says
            double off = Math.abs(distance(new double[]{l.x0, l.y0}, new double[]{l.x1, l.y1}, p.fitX, p.fitY));
            double miss = Math.hypot(l.tx - p.fitX, l.ty - p.fitY);
            double straight = distance(new double[]{l.x0, l.y0}, new double[]{l.x1, l.y1}, l.tx, l.ty);
            worst = Math.max(worst, Math.abs(miss - off));
            if (Math.abs(miss - off) < 0.5 && straight < 0.5 && off < 60) near++;
        }
        boolean ok = n >= 26 && near == n && gold >= 26 && tr.traced == n && plain.traced == 0 && tr.fitMark && tr.listedMark
                && plain.meteors == p.lines.size();
        System.out.printf(Locale.US, "== traced: %s (%d lines traced back, %d of them gold, %d end beside the radiant as their offsets say "
                + "(worst %.2f px); radiant marks: the shower's %s, yours %s)%n", ok ? "PASS" : "FAIL", n, gold, near, worst, tr.listedMark ? "yes" : "NO",
                tr.fitMark ? "yes" : "NO");
        return ok;
    }

    /** The replay: the meteors appear one by one in the order they flew, and the GIF reads back with every frame. */
    static boolean replay(ShowerPicture.Night night, ShowerPicture.Fit fit, BrightStars cat, File out) throws IOException {
        System.out.println("-- the replay");
        final ShowerPicture.Picture p = ShowerPicture.plan(night, fit, cat, 1000, NY);
        int[] sky = ShowerPicture.sky(p, cat);
        final List<int[]> frames = new ArrayList<int[]>();
        ShowerPicture.Frames f = new ShowerPicture.Frames() {
            AwtPainter now;

            @Override
            public Painter begin(int[] argb, int w, int h) {
                now = new AwtPainter(argb, w, h);
                return now;
            }

            @Override
            public int[] end() {
                int[] px = now.pixels();
                frames.add(px);
                return px;
            }
        };
        File gif = new File(out, "shower_replay.gif");
        OutputStream os = new FileOutputStream(gif);
        int written;
        try {
            written = ShowerPicture.replay(p, sky, f, os);
        } finally {
            os.close();
        }
        int n = p.lines.size();
        // frames painted: the last picture (for the palette), the sky, one per meteor
        boolean ok = frames.size() == n + 2 && written == n + 2;
        int inOrder = 0;
        for (int i = 0; i < n && frames.size() == n + 2; i++) {
            ShowerPicture.Line l = p.lines.get(i);
            int[] before = frames.get(1 + i), after = frames.get(2 + i);
            // its line: missing before it flew, there once it has
            double gain = 0;
            int pts = 0;
            for (int k = 2; k <= 8; k++) {
                double u = k / 10.0;
                int x = (int) Math.round(l.x0 + (l.x1 - l.x0) * u), y = (int) Math.round(l.y0 + (l.y1 - l.y0) * u);
                gain += luma(after[y * p.w + x]) - luma(before[y * p.w + x]);
                pts++;
            }
            boolean order = i == 0 || l.m.fromMs >= p.lines.get(i - 1).m.fromMs;
            if (gain / pts > 40 && order) inOrder++;
        }
        ok &= inOrder == n;
        int read = -1;
        javax.imageio.ImageReader r = javax.imageio.ImageIO.getImageReadersByFormatName("gif").next();
        javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(gif);
        try {
            r.setInput(in);
            read = r.getNumImages(true);
        } finally {
            in.close();
        }
        ok &= read == written;
        System.out.printf(Locale.US, "== replay: %s (%d frames, %d meteors each appearing in its own frame in the order they flew, %d read back "
                + "from the GIF, %d KB, %dx%d)%n", ok ? "PASS" : "FAIL", written, inOrder, read, gif.length() >> 10, p.w, p.h);
        return ok;
    }

    /** A night of sporadic meteors only: no clear radiant, said so. */
    static boolean sporadicNight(BrightStars catalog, long[] starts, String[] ids, int scale, Random rnd, File out) throws IOException {
        System.out.println("-- a night of sporadic meteors only");
        File root = new File(out, "sessions-sporadic");
        deleteTree(root);
        root.mkdirs();
        SatSky.Site site = new SatSky.Site(LAT * DEG, LON * DEG, 0);
        int n = 0;
        for (int k = 0; k < 3; k++) {
            SkySim sim = SatSessionTest.newSim(scale, starts[k], catalog);
            List<Integer> free = new ArrayList<Integer>();
            for (int f = 2; f < 118; f += 2) free.add(f);
            java.util.Collections.shuffle(free, rnd);
            List<MeteorLog.Meteor> recs = new ArrayList<MeteorLog.Meteor>();
            double[] zen = MeteorSessionTest.zenith(sim, 0);
            for (int i = 0; i < 12; i++) {
                Truth t = sporadic(sim, free.get(i), rnd, 120, zen);
                if (t == null) continue;
                t.recordMs = sim.startUnixMs + sim.frameStart(t.frame) * 1000;
                MeteorLog.Meteor m = record(sim, t, site, rnd);
                if (m.shower != null) continue;
                recs.add(m);
                n++;
            }
            write(root, ids[k], starts[k], 1800, MeteorLog.csv(recs), false);
        }
        ShowerPicture.Night night = ShowerPicture.night(root, "session_" + ids[0], NY);
        ShowerPicture.Fit fit = ShowerPicture.fit(night.meteors);
        ShowerPicture.Picture p = ShowerPicture.plan(night, fit, catalog, 1400, NY);
        int[] sky = ShowerPicture.sky(p, catalog);
        AwtPainter ap = new AwtPainter(sky, p.w, p.h);
        ShowerPicture.paint(ap, p, p.lines.size(), -1, true, null);
        PhotoVideoTest.writePng(ap.pixels(), p.w, p.h, new File(out, "sporadic.png"));
        boolean ok = night.meteors.size() == n && n >= 30 && !fit.clear && p.verdict.startsWith("No clear radiant") && p.shower == null
                && p.huntCard == null && p.lines.size() == n && p.caption.startsWith(n + " meteors, ") && !p.caption.contains("Geminid");
        System.out.printf(Locale.US, "  %d sporadic meteors; the best spot has %d of %d lines, %.1f would by chance, odds %.2g%n", n, fit.lines,
                fit.usable, fit.chance, fit.odds);
        System.out.println("  caption: " + p.caption);
        System.out.println("  verdict: " + p.verdict);
        System.out.println("== no clear radiant: " + (ok ? "PASS" : "FAIL"));
        return ok;
    }

    // ------------------------------------------------------------------------------------------------
    // Parts on their own

    /** The list read back as written, the night's noon-to-noon, and a line cut at the picture's reach. */
    static boolean unitChecks() {
        System.out.println("-- parts");
        boolean ok = true;
        // a list written and read back
        MeteorLog.Meteor a = new MeteorLog.Meteor();
        a.unit = 17;
        a.fromMs = utc(2026, 12, 14, 6, 1) + 5;
        a.toMs = a.fromMs + 8000.3;
        a.ra0 = 101.2345;
        a.dec0 = 30.5;
        a.ra1 = 99.0;
        a.dec1 = 25.25;
        a.attributed = true;
        a.shower = MeteorShowers.byCode("GEM");
        a.flew = true;
        a.kept = true;
        a.x0 = 100.5f;
        a.y0 = 200.25f;
        a.x1 = 300f;
        a.y1 = 400f;
        a.lengthDeg = 5.8;
        MeteorLog.Meteor b = new MeteorLog.Meteor();
        b.unit = 3;
        b.fromMs = utc(2026, 12, 14, 6, 2) + 300;
        b.toMs = b.fromMs + 8000;
        b.ra0 = 10;
        b.dec0 = -5;
        b.ra1 = 12;
        b.dec1 = -4;
        b.attributed = true;
        b.faint = true;
        List<MeteorLog.Meteor> two = new ArrayList<MeteorLog.Meteor>();
        two.add(a);
        two.add(b);
        List<MeteorLog.Meteor> back = ShowerPicture.parse(MeteorLog.csv(two));
        boolean list = back.size() == 2;
        for (int i = 0; list && i < 2; i++) {
            MeteorLog.Meteor w = two.get(i), r = back.get(i);
            list = r.unit == w.unit && Math.abs(r.fromMs - Math.floor(w.fromMs)) < 1 && Math.abs(r.toMs - Math.floor(w.toMs)) < 1
                    && Math.abs(r.ra0 - w.ra0) < 6e-4 && Math.abs(r.dec1 - w.dec1) < 6e-4 && r.shower == w.shower && r.attributed == w.attributed
                    && r.flew == w.flew && r.kept == w.kept && r.faint == w.faint && Math.abs(r.x0 - w.x0) < 0.06;
        }
        System.out.println("  the list read back as written: " + (list ? "yes" : "NO"));
        ok &= list;
        // noon to noon
        boolean nights = ShowerPicture.nightOf(utc(2026, 12, 14, 10, 30), NY).equals("2026-12-13")
                && ShowerPicture.nightOf(utc(2026, 12, 14, 3, 0), NY).equals("2026-12-13")
                && ShowerPicture.nightOf(utc(2026, 12, 14, 18, 0), NY).equals("2026-12-14");
        System.out.println("  5:30 AM and 10 PM in the night of the 13th, 1 PM the next day not: " + (nights ? "yes" : "NO"));
        ok &= nights;
        // an arc from 60 to 80 degrees from the centre: cut where it's 70 away, on the arc
        double[] c = {0, 0, 1};
        double[] from = Astro.vec(0, 30 * DEG), to = Astro.vec(0, 10 * DEG);
        double[][] cut = ShowerPicture.clip(from, to, c, ShowerPicture.REACH_DEG * DEG);
        boolean clip = cut != null && Math.abs(Astro.sep(cut[0], from)) < 1e-9 && Math.abs(Astro.sep(cut[1], c) / DEG - ShowerPicture.REACH_DEG) < 1e-6
                && Math.abs(Math.asin(cut[1][1])) < 1e-9 && ShowerPicture.clip(Astro.vec(0, 5 * DEG), Astro.vec(0, 15 * DEG), c, 70 * DEG) == null;
        System.out.println("  a line cut at the picture's reach, on itself; one wholly beyond it left out: " + (clip ? "yes" : "NO"));
        ok &= clip;
        System.out.println("== parts: " + (ok ? "PASS" : "FAIL"));
        return ok;
    }

    // ------------------------------------------------------------------------------------------------

    static long utc(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static double deg(double rad) {
        return rad / DEG;
    }

    static double luma(int c) {
        return 0.3 * (c >> 16 & 255) + 0.59 * (c >> 8 & 255) + 0.11 * (c & 255);
    }

    static void deleteTree(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File c : l) deleteTree(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
