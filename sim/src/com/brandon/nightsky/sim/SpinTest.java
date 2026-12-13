package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.Progress;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SolarRegions;
import com.brandon.nightsky.processing.SunDiary;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSpin;
import com.brandon.nightsky.processing.SunSpinMovie;
import com.brandon.nightsky.processing.SunSpots;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * The Sun's spin (3.11) checked. The sums first: the Earth's share of the turn against Meeus, Howard, Gilman and
 * Gilman's law against its table; NOAA's real AR 4579 of November 2026 read from a diary written before 3.11 (its
 * period, the glitch of 21 November left out, the words, when it comes back round); the trap, AR 4581, whose middle
 * jumped west as its trailing spots died; the research note's Monte Carlo of two photos and of a whole passage, run
 * through the app's own fits; a season's diary of twelve groups for Carrington's curve.
 * <p>
 * Then a fortnight of Sunshots in March 2027 at 40°N 75°W (the Sun's pole tipped 7° away and turned 24°): five groups
 * at 5°, 15°, 25°, -12° and -7° drawn on the simulated Sun, each a leading and a following spot carried round by a
 * known law and wandering 0.5° a day on their own; the -7° group (the trap) loses its follower on day 6; the -12° group
 * was also seen on its last turn round, under another NOAA number. Each clear day (60%, at a random time from 10 to 3)
 * is drawn as the stack would give it (blurred, noisy, the gravity sensor's turn 1.5° off), its spots found, NOAA's
 * report (on half the days) matched, the day written in the diary; then the diary measured, with NOAA's numbers and
 * without, and what it found checked against what was drawn: the tracks, the turns, the race, Galileo's height, the
 * trap, the return and the cards; twice, with Howard, Gilman and Gilman's law and with Snodgrass and Ulrich's. Two of
 * the days are also shot the whole way (the hand-held burst, the stack). Then the spin movie: the frames' size and
 * spots, the flip book, the frames in between; and the Sky Hunt's cards.
 * <p>
 * Usage: SpinTest [out dir]
 */
public final class SpinTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    static final double DAY = 86_400_000.0, DEG = Math.PI / 180;
    static final TimeZone NY = TimeZone.getTimeZone("America/New_York");

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : ".");
        out.mkdirs();
        long t0 = System.currentTimeMillis();
        geometry();
        ar4579();
        ar4581();
        monteCarlo();
        season();
        Lane hg = fortnight(out, false);
        fortnight(null, true);
        movie(out, hg);
        fullLane(out, hg);
        hunt(hg);
        edge();
        nearby();
        comeBack();
        System.out.println(String.format(Locale.US, "  [%.0f s]", (System.currentTimeMillis() - t0) / 1000.0));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static double jdTt(long ms) {
        return Astro.jdTt(Astro.jdUtc(ms));
    }

    /** {P, B0, L0} at a moment. */
    static double[] sun(long ms) {
        return SunGeo.physical(jdTt(ms));
    }

    /** How near the disk's middle a place on the Sun is (1 there, 0 at the edge). */
    static double mu(double lat, double cmd, double b0) {
        return Math.sin(b0 * DEG) * Math.sin(lat * DEG) + Math.cos(b0 * DEG) * Math.cos(lat * DEG) * Math.cos(cmd * DEG);
    }

    // ------------------------------------------------------------------------------------------------

    static void geometry() {
        System.out.println("== the Earth's share of the turn, and the textbook's law");
        double july = SunGeo.earthRate(jdTt(MoonshotTest.utc(2026, 7, 4, 0, 0))), feb = SunGeo.earthRate(jdTt(MoonshotTest.utc(2027, 2, 10, 0, 0)));
        check("the Earth's motion as the Sun's turn sees it: 0.948° a day in early July, 1.018 in February", Math.abs(july - 0.948) < 0.003
                && Math.abs(feb - 1.018) < 0.003, String.format(Locale.US, "%.4f, %.4f", july, feb));
        double sum = 0;
        long jan = MoonshotTest.utc(2026, 1, 1, 0, 0);
        for (int d = 0; d < 365; d++) sum += SunGeo.earthRate(jdTt(jan + d * 86_400_000L));
        double mean = sum / 365, tSyn = 360 / (SunGeo.CARRINGTON_RATE - mean);
        check("over a year, Carrington's 25.38 days against the stars come round in 27.2753 as we see them (1/25.38 - 1/27.2753 = 1/365.25)",
                Math.abs(tSyn - 27.2753) < 0.01, String.format(Locale.US, "the Earth's mean %.5f° a day: %.4f days", mean, tSyn));
        double[][] want = {{0, 24.79, 26.59}, {15, 25.12, 26.97}, {30, 26.06, 28.07}};
        boolean ok = true;
        StringBuilder sb = new StringBuilder();
        for (double[] w : want) {
            double sid = 360 / SunSpin.law(w[0]), syn = 360 / (SunSpin.law(w[0]) - SunGeo.EARTH_DEG_PER_DAY);
            ok &= Math.abs(sid - w[1]) < 0.006 && Math.abs(syn - w[2]) < 0.006;
            sb.append(String.format(Locale.US, "%.0f°: %.3f and %.3f; ", w[0], sid, syn));
        }
        check("Howard, Gilman and Gilman's law: 24.79 and 26.59 days at the equator, 25.12 and 26.97 at 15°, 26.06 and 28.07 at 30°", ok, sb.toString());
        double su = 360 / SunSpin.lawSU(15.2), hgg = 360 / SunSpin.law(15.2);
        check("Snodgrass and Ulrich's Doppler law turns faster than the spots: 24.76 days at 15.2° against 25.13", Math.abs(su - 24.76) < 0.02
                && Math.abs(hgg - 25.13) < 0.02, String.format(Locale.US, "%.3f, %.3f", su, hgg));
    }

    // ------------------------------------------------------------------------------------------------
    // NOAA's AR 4579 (N15), 14 to 26 November 2026, each day's place valid at its 24:00 UTC

    static final int[] AR4579_LAT = {15, 15, 15, 15, 16, 15, 16, 15, 15, 16, 15, 15, 15};
    static final int[] AR4579_CMD = {-72, -58, -46, -32, -18, -4, 9, 18, 36, 49, 62, 75, 88};
    static final double[] AR4579_L = {348.9, 349.7, 348.5, 349.4, 350.2, 351.0, 350.8, 346.6, 351.4, 351.3, 351.1, 350.9, 350.7};
    static final int[] AR4579_AREA = {20, 170, 180, 250, 240, 180, 160, 160, 130, 130, 130, 60, 60};

    /** AR 4579's 13 days as the diary wrote them before 3.11 (version 1: three numbers a group); the robots read it too. */
    public static String ar4579Diary() {
        StringBuilder js = new StringBuilder("{\"v\":1,\"days\":[");
        for (int k = 0; k < 13; k++) {
            long ms = MoonshotTest.utc(2026, 11, 15 + k, 0, 0);
            double L = MoonGeo.norm360(sun(ms)[2] + AR4579_CMD[k]);
            if (k > 0) js.append(',');
            js.append(String.format(Locale.US, "{\"day\":\"%s\",\"ms\":%d,\"count\":12,\"groups\":1,\"spots\":2,\"noaa\":%d,\"big\":%.1f,"
                    + "\"regions\":\"4579:%.1f:%.1f\",\"photo\":\"\"}", SunDiary.day(ms, NY), ms, 60 + k, SunGeo.earths(AR4579_AREA[k]), (double) AR4579_LAT[k], L));
        }
        return js.append("]}").toString();
    }

    static void ar4579() {
        System.out.println("== AR 4579, November 2026 (NOAA's places), in a diary written before 3.11");
        double worst = 0;
        for (int k = 0; k < 13; k++) {
            double L = MoonGeo.norm360(sun(MoonshotTest.utc(2026, 11, 15 + k, 0, 0))[2] + AR4579_CMD[k]);
            worst = Math.max(worst, Math.abs(MoonGeo.norm180(L - AR4579_L[k])));
        }
        check("the Sun's map as the research note's: each day's Carrington longitude within 0.15°", worst < 0.15, String.format(Locale.US, "%.2f° at most", worst));
        List<SunDiary.Entry> d = SunDiary.fromJson(ar4579Diary());
        check("the old diary read: 13 days, three numbers a group, 3.11's numbers unknown", d.size() == 13 && d.get(0).regions.get(0).length == 3
                && Double.isNaN(d.get(0).l0) && Double.isNaN(SunDiary.get(d.get(0).regions.get(0), SunDiary.MU)), d.size() + " days");
        SunSpin.Report r = SunSpin.report(d);
        SunSpin.Track k = r.track("AR 4579");
        System.out.println("   " + k);
        check("one track, all 13 days", r.tracks.size() == 1 && k != null && k.seen.size() == 13, r.tracks.size() + " tracks");
        if (k == null || k.fit == null) {
            check("AR 4579 measured", false, "");
            return;
        }
        boolean far = !k.seen.get(0).usable && !k.seen.get(11).usable && !k.seen.get(12).usable && k.seen.get(1).usable;
        check("the days over 70° out left out (E72, W75, W88), the 21 November glitch (4° off) clipped: 9 used", far && k.seen.get(7).clipped && k.fit.n == 9,
                k.fit.n + " used");
        check("as seen, 26.7 days: within 1.5% of the textbook's 27.02 at 15°, known to 1%", Math.abs(k.fit.tSyn - 26.75) < 0.15 && Math.abs(k.fit.refSyn - 27.02) < 0.03
                && Math.abs(k.fit.off) < 0.015 && k.fit.formal < 0.01, String.format(Locale.US, "%.2f days, the law's %.2f, %.1f%% off, give or take %.1f%%", k.fit.tSyn,
                k.fit.refSyn, 100 * k.fit.off, 100 * k.fit.formal));
        check("against the stars, 24.9 days (the research note: 24.86 ± 0.11)", Math.abs(k.fit.tSid - 24.89) < 0.12, String.format(Locale.US, "%.2f", k.fit.tSid));
        String w = SunSpin.words(k);
        System.out.println("   " + w);
        System.out.println("   " + SunSpin.sureWords(k));
        check("in a kid's words, Galileo's way first", w.contains("AR 4579 crossed 160° of the Sun in 12 days, so the Sun turns once in about 27 days")
                && w.contains("The textbook says 27.0") && w.endsWith("Galileo got about a month."), "");
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MMMM d", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String back = f.format(new java.util.Date(SunSpin.returnsAt(k)));
        String next = SunSpin.next(r, MoonshotTest.utc(2026, 11, 28, 17, 0), NY);
        System.out.println("   " + next);
        check("back round the east edge about 10-11 December", ("December 10".equals(back) || "December 11".equals(back)) && next.contains("December 1"), back);
        check("its cards: the Sun's turn, to 5%, to 2%, across the whole Sun", r.has("day:spin") && r.has("day:spin5") && r.has("day:spin2") && r.has("day:crossing"),
                r.cards.toString());
        if (k.height != null) {
            System.out.println(String.format(Locale.US, "   Galileo's height: %.3f ± %.3f of the radius (%d sightings, out to %.0f°)", k.height.h, k.height.sh, k.height.n,
                    k.height.farthest));
            check("on the Sun: its height 0 within 5% of the radius", Math.abs(k.height.h) < 0.05, "");
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the trap: AR 4581 (S07), 18 to 27 November 2026; its trailing spots died after the sixth day

    static final double[] AR4581_L = {314.4, 315.2, 317.0, 316.8, 316.6, 316.4, 323.3, 323.1, 323.9, 324.7};

    static void ar4581() {
        System.out.println("== the trap: AR 4581, whose trailing spots died (Dro to Hsx), its middle jumping 6.8° west");
        List<SunDiary.Entry> d = new ArrayList<SunDiary.Entry>();
        for (int k = 0; k < 10; k++) {
            long ms = MoonshotTest.utc(2026, 11, 19 + k, 0, 0);
            double[] ph = sun(ms);
            SunDiary.Entry e = new SunDiary.Entry();
            e.ms = ms;
            e.day = SunDiary.day(ms, NY);
            e.p = ph[0];
            e.b0 = ph[1];
            e.l0 = ph[2];
            boolean dro = k < 6;
            double cmd = MoonGeo.norm180(AR4581_L[k] - e.l0);
            // 3.11's diary: mu, the area, the spots, the length; no leading spot known
            e.regions.add(new double[]{4581, -7, AR4581_L[k], mu(-7, cmd, e.b0), dro ? 90 : 50, dro ? 6 : 1, dro ? 7 : 1.5, Double.NaN, Double.NaN});
            e.count = dro ? 16 : 11;
            e.groups = 1;
            e.spots = dro ? 6 : 1;
            e.spin = "2026-11-" + (18 + k) + ".webp";
            SunDiary.add(d, e);
        }
        List<SunDiary.Entry> back = SunDiary.fromJson(SunDiary.toJson(d));
        boolean same = back.size() == d.size();
        for (int i = 0; same && i < d.size(); i++) {
            SunDiary.Entry a = d.get(i), b = back.get(i);
            double[] ga = a.regions.get(0), gb = b.regions.get(0);
            same = gb.length == SunDiary.FIELDS && Math.abs(a.b0 - b.b0) < 1e-4 && Math.abs(a.l0 - b.l0) < 1e-4 && Math.abs(a.p - b.p) < 1e-4 && a.spin.equals(b.spin)
                    && Math.abs(ga[SunDiary.MU] - gb[SunDiary.MU]) < 6e-4 && ga[SunDiary.MSH] == gb[SunDiary.MSH] && ga[SunDiary.SPOTS] == gb[SunDiary.SPOTS]
                    && Math.abs(ga[SunDiary.EXTENT] - gb[SunDiary.EXTENT]) < 0.06 && Double.isNaN(gb[SunDiary.LEAD_LON]) && Double.isNaN(b.alt);
        }
        check("the diary's version 2 kept and read back: P, B0, L0, the spin frame, each group's mu, area, spots and length", same, back.size() + " days");
        SunSpin.Report r = SunSpin.report(back);
        SunSpin.Track k = r.track("AR 4581");
        System.out.println("   " + k);
        if (k == null || k.middle == null) {
            check("AR 4581 measured", false, "");
            return;
        }
        // the naive line: every day, unweighted
        double st = 0, sl = 0, stt = 0, stl = 0;
        for (int i = 0; i < 10; i++) {
            st += i;
            sl += AR4581_L[i];
            stt += i * i;
            stl += i * AR4581_L[i];
        }
        double naive = 360 / (SunGeo.CARRINGTON_RATE + (10 * stl - st * sl) / (10 * stt - st * st));
        check("fooled, a straight line says the Sun turns in 23.3 days (the law: 24.9)", Math.abs(naive - 23.3) < 0.1 && k.middle.off < -0.05,
                String.format(Locale.US, "every day: %.2f days; the weighted, clipped line %.2f, %.1f%% off", naive, k.middle.tSid, 100 * k.middle.off));
        check("so it's flagged as changing, and with no leading spot to fall back on, kept out of the 2% and 5% cards", k.changing && !k.trusted && k.lead == null
                && !r.has("day:spin2") && !r.has("day:spin5"), r.cards.toString());
        String w = SunSpin.words(k) + " " + SunSpin.sureWords(k);
        System.out.println("   " + w);
        check("and the words say why", w.contains("changed shape"), "");
    }

    // ------------------------------------------------------------------------------------------------
    // the research note's Monte Carlo (§4), through the app's own fits

    static final double MC_DETA = 1.0, MC_B0 = 2.0;
    static final long MC_BASE = MoonshotTest.utc(2027, 3, 1, 17, 0);

    static double[] toDisk(double lat, double cmd, double b0) {
        double la = lat * DEG, dl = cmd * DEG, bb = b0 * DEG;
        return new double[]{Math.cos(la) * Math.sin(dl), Math.cos(bb) * Math.sin(la) - Math.sin(bb) * Math.cos(la) * Math.cos(dl),
                Math.sin(bb) * Math.sin(la) + Math.cos(bb) * Math.cos(la) * Math.cos(dl)};
    }

    static double[] fromDisk(double x, double y, double b0) {
        double bb = b0 * DEG, z = Math.sqrt(Math.max(0, 1 - x * x - y * y));
        double lat = Math.asin(Math.max(-1, Math.min(1, y * Math.cos(bb) + z * Math.sin(bb)))) / DEG;
        return new double[]{lat, Math.atan2(x, -y * Math.sin(bb) + z * Math.cos(bb)) / DEG, z};
    }

    /**
     * A group seen on {@code days} (days, fractional), as the note's model has it: its own changes ({@code sEvo} degrees
     * in longitude, half that in latitude), the photo's turn (0.5°) and the place in it (0.0033 radii); B0 2°, the
     * Earth's share 1° a day. A diary of those days.
     */
    static List<SunDiary.Entry> mcSightings(Random rnd, double lat, double wSid, double[] days, double sEvo, double cmd0) {
        List<SunDiary.Entry> d = new ArrayList<SunDiary.Entry>();
        for (double t : days) {
            double cmd = cmd0 + (wSid - MC_DETA) * t;
            double[] p = toDisk(lat + rnd.nextGaussian() * sEvo / 2, cmd + rnd.nextGaussian() * sEvo, MC_B0);
            double turn = rnd.nextGaussian() * 0.5 * DEG;
            double x = p[0] * Math.cos(turn) - p[1] * Math.sin(turn) + rnd.nextGaussian() * 0.0033;
            double y = p[0] * Math.sin(turn) + p[1] * Math.cos(turn) + rnd.nextGaussian() * 0.0033;
            double[] q = fromDisk(x, y, MC_B0);
            SunDiary.Entry e = new SunDiary.Entry();
            e.ms = MC_BASE + Math.round(t * DAY);
            e.day = "t" + e.ms;
            e.p = 0;
            e.b0 = MC_B0;
            e.l0 = MoonGeo.norm360(-(SunGeo.CARRINGTON_RATE - MC_DETA) * t);
            e.regions.add(new double[]{0, q[0], MoonGeo.norm360(e.l0 + q[1]), q[2], Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN});
            d.add(e);
        }
        return d;
    }

    /** The turn against the stars the diary's one group gives (NaN: not measured). */
    static double measured(List<SunDiary.Entry> d) {
        SunSpin.Report r = SunSpin.report(d);
        if (r.tracks.size() != 1 || r.tracks.get(0).fit == null) return Double.NaN;
        return r.tracks.get(0).fit.omega;
    }

    static boolean near(double got, double want, double share) {
        return Math.abs(got - want) <= share * want;
    }

    static void monteCarlo() {
        System.out.println("== the research note's Monte Carlo (§4), 2000 groups each, through SunSpin's own fits");
        Random rnd = new Random(1612);
        int n = 2000;
        double[] dts = {2, 4, 6, 8};
        double[] rmsNote = {5.1, 2.5, 1.7, 1.3}, in5Note = {Double.NaN, 95, 100, Double.NaN}, in2Note = {Double.NaN, 57, 75, 88};
        boolean ok = true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dts.length; i++) {
            double dt = dts[i], s2 = 0;
            int in5 = 0, in2 = 0, got = 0, lost = 0;
            for (int k = 0; k < n; k++) {
                double w = SunSpin.law(15);
                double m = measured(mcSightings(rnd, 15, w, new double[]{0, dt}, 1.0, -(w - MC_DETA) * dt / 2));
                if (Double.isNaN(m)) {
                    lost++;
                    continue;
                }
                double e = (m - w) / w;
                s2 += e * e;
                got++;
                if (Math.abs(e) < 0.05) in5++;
                if (Math.abs(e) < 0.02) in2++;
            }
            double rms = 100 * Math.sqrt(s2 / Math.max(1, got)), p5 = 100.0 * in5 / Math.max(1, got), p2 = 100.0 * in2 / Math.max(1, got);
            ok &= lost <= n / 100 && near(rms, rmsNote[i], 0.2) && (Double.isNaN(in5Note[i]) || near(p5, in5Note[i], 0.2)) && (Double.isNaN(in2Note[i]) || near(p2, in2Note[i], 0.2));
            sb.append(String.format(Locale.US, "%.0f days: %.2f%% rms, %.0f%% within 5%%, %.0f%% within 2%% (%d not followed); ", dt, rms, p5, p2, lost));
        }
        System.out.println("   two photos (the note: 5.1, 2.5, 1.7, 1.3% rms; 95 and 100% within 5% at 4 and 6 days; 57, 75, 88% within 2% at 4, 6, 8):");
        System.out.println("   " + sb);
        check("two photos a few days apart, each group changing 1° a day: as the note's Monte Carlo, within 20%", ok, "");
        // a whole passage at 15°, each day clear half the time, the group's own turn 0.2° a day off the law
        double s2 = 0;
        int in5 = 0, in2 = 0, law5 = 0, law2 = 0, got = 0, seen = 0, lost = 0;
        for (int k = 0; k < n; k++) {
            double wl = SunSpin.law(15), w = wl + 0.2 * rnd.nextGaussian();
            List<Double> days = new ArrayList<Double>();
            for (int j = 0; j < 15; j++) {
                double t = j + (rnd.nextDouble() - 0.5) * 0.24;
                double z = toDisk(15, -75 + (w - MC_DETA) * t, MC_B0)[2];
                if (z > Math.cos(70 * DEG) && rnd.nextDouble() < 0.5) days.add(t);
            }
            if (days.size() < 2) continue;
            double[] ds = new double[days.size()];
            for (int j = 0; j < ds.length; j++) ds[j] = days.get(j);
            double m = measured(mcSightings(rnd, 15, w, ds, 0.7, -75));
            if (Double.isNaN(m)) {
                lost++;
                continue;
            }
            double e = (m - w) / w, el = (m - wl) / wl;
            s2 += e * e;
            got++;
            seen += ds.length;
            if (Math.abs(e) < 0.05) in5++;
            if (Math.abs(e) < 0.02) in2++;
            if (Math.abs(el) < 0.05) law5++;
            if (Math.abs(el) < 0.02) law2++;
        }
        double rms = 100 * Math.sqrt(s2 / got), p5 = 100.0 * in5 / got, p2 = 100.0 * in2 / got, l5 = 100.0 * law5 / got, l2 = 100.0 * law2 / got;
        System.out.println(String.format(Locale.US, "   a whole passage (%d measured, %d not; %.1f days seen each): %.2f%% rms, %.0f%% within 5%% and %.0f%% within 2%% of "
                + "its own turn, %.0f%% and %.0f%% of the law's (the note: 1.4%%; 99, 86; 98, 70)", got, lost, seen / (double) got, rms, p5, p2, l5, l2));
        check("a whole passage, clear half the days: as the note's Monte Carlo, within 20%", lost < n / 100 && near(rms, 1.4, 0.2) && near(p5, 99, 0.2)
                && near(p2, 86, 0.2) && near(l5, 98, 0.2) && near(l2, 70, 0.2), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void season() {
        System.out.println("== a season's diary: twelve groups from the equator to 31°, for Carrington's curve");
        Random rnd = new Random(1863);
        double[] lats = {4, 7, 10, 13, 16, 19, 22, 25, 28, 31, -9, -17};
        int n = lats.length;
        double[] rate = new double[n];
        for (int g = 0; g < n; g++) rate[g] = SunSpin.law(lats[g]) + 0.2 * rnd.nextGaussian();
        long base = MoonshotTest.utc(2027, 4, 1, 17, 0);
        List<SunDiary.Entry> d = new ArrayList<SunDiary.Entry>();
        for (int day = 0; day < 4 * n + 12; day++) {
            if (rnd.nextDouble() >= 0.6) continue;
            double t = day + (rnd.nextDouble() - 0.4) * 0.2;
            SunDiary.Entry e = new SunDiary.Entry();
            e.ms = base + Math.round(t * DAY);
            e.day = SunDiary.day(e.ms, NY);
            e.p = 0;
            e.b0 = -5;
            e.l0 = MoonGeo.norm360(-(SunGeo.CARRINGTON_RATE - MC_DETA) * t);
            for (int g = 0; g < n; g++) {
                double tg = t - 4 * g, cmd = -70 + (rate[g] - MC_DETA) * tg;
                if (tg < 0 || cmd > 75) continue;
                double[] p = toDisk(lats[g] + 0.35 * rnd.nextGaussian(), cmd + 0.7 * rnd.nextGaussian(), e.b0);
                double[] q = fromDisk(p[0] + 0.0033 * rnd.nextGaussian(), p[1] + 0.0033 * rnd.nextGaussian(), e.b0);
                if (q[2] < 0.25) continue;
                e.regions.add(new double[]{0, q[0], MoonGeo.norm360(e.l0 + q[1]), q[2], Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN});
            }
            if (!e.regions.isEmpty()) d.add(e);
        }
        SunSpin.Report r = SunSpin.report(d);
        Set<Integer> found = new HashSet<Integer>();
        boolean pure = true;
        for (SunSpin.Track k : r.tracks) {
            int g = -1;
            for (SunSpin.Sighting s : k.seen) {
                int best = 0;
                for (int j = 1; j < n; j++) if (Math.abs(s.lat - lats[j]) < Math.abs(s.lat - lats[best])) best = j;
                if (g < 0) g = best;
                pure &= best == g;
            }
            found.add(g);
        }
        check("twelve tracks, one for each group, none mixed", r.tracks.size() == n && found.size() == n && pure, r.tracks.size() + " tracks");
        SunSpin.Curve c = r.curve;
        if (c != null) {
            System.out.println(String.format(Locale.US, "   %d groups: %.2f ± %.2f %+.2f ± %.2f sin² latitude (Mount Wilson: 14.52 - 2.84)", c.n, c.a, c.sa, c.b, c.sb));
            System.out.println("   " + SunSpin.curveWords(c));
        }
        check("Carrington's curve: the turn falls off away from the equator, sure at 2 sigma; its card", c != null && c.n >= 8 && c.falls() && r.has("day:carrington")
                && Math.abs(c.b - SunSpin.LAW_B) < 3 * c.sb, c == null ? "none" : String.format(Locale.US, "B %.2f ± %.2f", c.b, c.sb));
    }

    // ------------------------------------------------------------------------------------------------
    // a fortnight of Sunshots, March 2027

    static final double LAT = 40, LON = -75;
    /** The stack's grid: half the 5x's binned pixel (arcseconds a pixel). */
    static final double GRID = 8.5;
    /** Day 0: 1 March 2027, noon in New York (the robots' fortnight moves it: {@link #robotFortnight}). */
    static long T0 = MoonshotTest.utc(2027, 3, 1, 17, 0);
    /** The wanderings are kept a day apart from day {@link #FIRST}. */
    static final int FIRST = -32, NODES = 52;

    /** A group drawn on the simulated Sun: its spots {latitude, longitude off the leader, umbra, penumbra (degrees), dies (day)}. */
    static final class Group {
        final String name;
        final int noaa, oldNoaa;
        final double lat, cmd0, born;
        final double[][] spots;
        double lref;
        final double[] walkL = new double[NODES], walkLat = new double[NODES];
        final double[][] ownL, ownLat;

        Group(String name, int noaa, int oldNoaa, double lat, double cmd0, double born, double[][] spots) {
            this.name = name;
            this.noaa = noaa;
            this.oldNoaa = oldNoaa;
            this.lat = lat;
            this.cmd0 = cmd0;
            this.born = born;
            this.spots = spots;
            ownL = new double[spots.length][NODES];
            ownLat = new double[spots.length][NODES];
        }
    }

    static final double NEVER = 1e9;

    static List<Group> groups(Random rnd) {
        List<Group> gs = new ArrayList<Group>();
        gs.add(new Group("5°", 4631, 0, 5, -50, -1, new double[][]{{0, 0, 0.55, 1.35, NEVER}, {0.6, -5.5, 0.40, 1.00, NEVER}}));
        gs.add(new Group("15°", 4632, 0, 15, -66, -1, new double[][]{{0, 0, 0.62, 1.55, NEVER}, {0.8, -5.5, 0.42, 1.05, NEVER}}));
        gs.add(new Group("25°", 4633, 0, 25, -40, -1, new double[][]{{0, 0, 0.48, 1.15, NEVER}, {0.8, -5.0, 0.38, 0.90, NEVER}}));
        // seen a turn before under another number
        gs.add(new Group("-12°", 4634, 4611, -12, 20, -40, new double[][]{{0, 0, 0.50, 1.20, NEVER}, {-0.6, -5.0, 0.36, 0.85, NEVER}}));
        // the trap: its follower dies on day 6
        gs.add(new Group("-7° (the trap)", 4635, 0, -7, -75, -1, new double[][]{{0, 0, 0.50, 1.25, NEVER}, {-0.4, -5.5, 0.52, 1.30, 6.0}}));
        double l0 = sun(T0)[2];
        for (Group g : gs) {
            g.lref = l0 + g.cmd0;
            // each group wanders 0.45° a day, each spot 0.2° more on its own (0.5° in all), half that in latitude
            for (int i = 1; i < NODES; i++) {
                g.walkL[i] = g.walkL[i - 1] + 0.45 * rnd.nextGaussian();
                g.walkLat[i] = g.walkLat[i - 1] + 0.2 * rnd.nextGaussian();
                for (int s = 0; s < g.spots.length; s++) {
                    g.ownL[s][i] = g.ownL[s][i - 1] + 0.2 * rnd.nextGaussian();
                    g.ownLat[s][i] = g.ownLat[s][i - 1] + 0.1 * rnd.nextGaussian();
                }
            }
            // each where it was put at day 0, wandering from there both ways
            zero(g.walkL);
            zero(g.walkLat);
            for (int s = 0; s < g.spots.length; s++) {
                zero(g.ownL[s]);
                zero(g.ownLat[s]);
            }
        }
        return gs;
    }

    static void zero(double[] w) {
        double at0 = w[-FIRST];
        for (int i = 0; i < w.length; i++) w[i] -= at0;
    }

    static double walk(double[] w, double t) {
        double x = t - FIRST;
        int i = (int) Math.floor(x);
        if (i < 0) return w[0];
        if (i >= NODES - 1) return w[NODES - 1];
        double f = x - i;
        return w[i] * (1 - f) + w[i + 1] * f;
    }

    /** Where a group's spot is at day {@code t}: {latitude, Carrington longitude (unwrapped)}. */
    static double[] spot(Group g, int s, double t, boolean su) {
        double rate = su ? SunSpin.lawSU(g.lat) : SunSpin.law(g.lat);
        return new double[]{g.lat + g.spots[s][0] + walk(g.walkLat, t) + walk(g.ownLat[s], t),
                g.lref + g.spots[s][1] + (rate - SunGeo.CARRINGTON_RATE) * t + walk(g.walkL, t) + walk(g.ownL[s], t)};
    }

    static boolean alive(Group g, int s, double t) {
        return t >= g.born && t < g.spots[s][4];
    }

    static boolean exists(Group g, double t) {
        return alive(g, 0, t);
    }

    /** A group's middle as the spots' light shows it (each by the light it takes away): {latitude, longitude}. */
    static double[] middle(Group g, double t, boolean su) {
        double x = 0, y = 0, z = 0, lead = Double.NaN;
        for (int s = 0; s < g.spots.length; s++) {
            if (!alive(g, s, t)) continue;
            double[] p = spot(g, s, t, su);
            if (Double.isNaN(lead)) lead = p[1];
            double w = 0.28 * g.spots[s][3] * g.spots[s][3] + 0.5 * g.spots[s][2] * g.spots[s][2];
            x += w * Math.cos(p[0] * DEG) * Math.cos(p[1] * DEG);
            y += w * Math.cos(p[0] * DEG) * Math.sin(p[1] * DEG);
            z += w * Math.sin(p[0] * DEG);
        }
        double L = Math.atan2(y, x) / DEG;
        return new double[]{Math.atan2(z, Math.hypot(x, y)) / DEG, lead + MoonGeo.norm180(L - lead)};
    }

    /** NOAA's area for a group (millionths of the hemisphere): its spots' penumbrae. */
    static int area(Group g, double t) {
        double a = 0;
        for (int s = 0; s < g.spots.length; s++) if (alive(g, s, t)) a += Math.pow(g.spots[s][3] * DEG, 2) / 2 * 1e6;
        return (int) Math.round(a);
    }

    /** A Solar Region Summary for the groups at {@code validMs} (a midnight UTC), as NOAA writes it. */
    static String srs(long validMs, List<Group> gs, boolean su) {
        java.text.SimpleDateFormat ymd = new java.text.SimpleDateFormat("yyyy MMM dd", Locale.US), dmy = new java.text.SimpleDateFormat("dd MMM yyyy", Locale.US),
                dm = new java.text.SimpleDateFormat("dd MMM", Locale.US), dd = new java.text.SimpleDateFormat("dd", Locale.US);
        for (java.text.SimpleDateFormat f : new java.text.SimpleDateFormat[]{ymd, dmy, dm, dd}) f.setTimeZone(TimeZone.getTimeZone("UTC"));
        java.util.Date day = new java.util.Date(validMs), before = new java.util.Date(validMs - 86_400_000L);
        StringBuilder sb = new StringBuilder();
        sb.append(":Product: Solar Region Summary\n:Issued: ").append(ymd.format(day)).append(" 0030 UTC\n# Prepared jointly by the U.S. Dept. of Commerce, NOAA,\n")
                .append("# Space Weather Prediction Center and the U.S. Air Force.\n#\nJoint USAF/NOAA Solar Region Summary\nSRS Number 60 Issued at 0030Z on ")
                .append(dmy.format(day)).append("\nReport compiled from data received at SWO on ").append(dm.format(before))
                .append("\nI.  Regions with Sunspots.  Locations Valid at ").append(dd.format(before)).append("/2400Z\nNmbr Location  Lo  Area  Z   LL   NN Mag Type\n");
        double t = (validMs - T0) / DAY, l0 = sun(validMs)[2];
        for (Group g : gs) {
            if (!exists(g, t)) continue;
            double[] m = middle(g, t, su);
            double cmd = MoonGeo.norm180(m[1] - l0);
            if (Math.abs(cmd) > 85) continue;
            boolean lone = !alive(g, 1, t);
            long la = Math.round(m[0]), cm = Math.round(cmd);
            String loc = String.format(Locale.US, "%s%02d%s%02d", la < 0 ? "S" : "N", Math.abs(la), cm < 0 ? "E" : "W", Math.abs(cm));
            sb.append(String.format(Locale.US, "%04d %s   %03d  %04d %s  %02d   %02d %s\n", t < -10 ? g.oldNoaa : g.noaa, loc, Math.round(MoonGeo.norm360(m[1])) % 360,
                    area(g, t), lone ? "Hsx" : "Dao", lone ? 2 : 7, lone ? 1 : 4, lone ? "Alpha" : "Beta"));
        }
        sb.append("IA. H-alpha Plages without Spots.  Locations Valid at ").append(dd.format(before)).append("/2400Z\nNmbr  Location  Lo\nNone\n")
                .append("II. Regions Due to Return ").append(dm.format(day)).append(" to ").append(dm.format(new java.util.Date(validMs + 2 * 86_400_000L)))
                .append("\nNmbr Lat    Lo\nNone\n");
        return sb.toString();
    }

    /** A fortnight's diary and what was drawn. */
    static final class Lane {
        boolean su;
        List<Group> groups;
        final List<SunDiary.Entry> diary = new ArrayList<SunDiary.Entry>();
        /** For each diary day: which drawn group each found group is (-1: none). */
        final List<int[]> ids = new ArrayList<int[]>();
        final List<SunSpots.Result> found = new ArrayList<SunSpots.Result>();
        final List<SunGeo.View> views = new ArrayList<SunGeo.View>();
        final List<SolarRegions.Report> reports = new ArrayList<SolarRegions.Report>();
        /** Each day's spin frame (light), null on the turn before. */
        final List<float[]> light = new ArrayList<float[]>();
        final Map<String, int[]> frames = new HashMap<String, int[]>();
        SunSpin.Report report;
        /** Each day's photo (the stack's light) and its size, for the full lane's comparison. */
        final List<float[]> photos = new ArrayList<float[]>();
        final List<Integer> sizes = new ArrayList<Integer>();
        /** Each day's gravity sensor's error (degrees), for the full lane to share. */
        final List<Double> upErr = new ArrayList<Double>();
        int misses;
        String missed = "";
    }

    /** The drawn spots at a moment: {latitude, central meridian distance, umbra, penumbra}. */
    static double[][] drawn(Lane lane, double t, double l0) {
        List<double[]> sp = new ArrayList<double[]>();
        for (Group g : lane.groups) {
            for (int s = 0; s < g.spots.length; s++) {
                if (!alive(g, s, t)) continue;
                double[] p = spot(g, s, t, lane.su);
                double cmd = MoonGeo.norm180(p[1] - l0);
                if (Math.abs(cmd) < 100) sp.add(new double[]{p[0], cmd, g.spots[s][2], g.spots[s][3]});
            }
        }
        return sp.toArray(new double[0][]);
    }

    /** Which drawn group a found one is: the nearest middle within 6° (-1: none). */
    static int who(Lane lane, SunSpots.Group g, double t, double l0) {
        int best = -1;
        double bd = 6;
        for (int j = 0; j < lane.groups.size(); j++) {
            Group G = lane.groups.get(j);
            if (!exists(G, t)) continue;
            double[] m = middle(G, t, lane.su);
            double d = SunSpots.sep(g.lat, g.cmd, m[0], MoonGeo.norm180(m[1] - l0));
            if (d < bd) {
                bd = d;
                best = j;
            }
        }
        return best;
    }

    /** One day's Sunshot as the stack would give it, its spots found and written in the diary. */
    static void shoot(Lane lane, long ms, boolean report, boolean frame) {
        SunGeo.View v = SunGeo.view(ms, LAT, LON);
        double t = (ms - T0) / DAY;
        double rPx = v.radius * 3600 / GRID;
        int W = 2 * (int) Math.ceil(rPx + 14);
        double cx = W / 2.0 + 0.37, cy = W / 2.0 - 0.21;
        float[][] rgb = SunSim.draw(v, v.q, drawn(lane, t, v.l0), W, W, cx, cy, rPx, 3);
        float[] L = MoonshotTest.blur(MoonshotTest.lum(rgb[0], rgb[1], rgb[2]), W, 1.1);
        Random nz = new Random(ms);
        for (int k = 0; k < L.length; k++) L[k] += (float) (0.004 * nz.nextGaussian());
        SolarRegions.Report rep = null;
        if (report) {
            long valid = ms - Math.floorMod(ms, 86_400_000L);
            rep = SolarRegions.parse(srs(valid, lane.groups, lane.su));
        }
        // the gravity sensor's turn 1.5° off; the disk known to 0.05 px
        double upErr = 1.5 * nz.nextGaussian(), up = v.q + upErr;
        SunSpots.Result sp = SunSpots.find(L, W, W, cx + 0.05 * nz.nextGaussian(), cy + 0.05 * nz.nextGaussian(), rPx + 0.05 * nz.nextGaussian(), v, up, rep, ms);
        SunDiary.Entry e = SunDiary.of(sp, v, ms, NY);
        int[] id = new int[sp.groups.size()];
        for (int gi = 0; gi < id.length; gi++) id[gi] = who(lane, sp.groups.get(gi), t, v.l0);
        // every group well on the disk found
        for (int j = 0; j < lane.groups.size(); j++) {
            Group G = lane.groups.get(j);
            if (!exists(G, t)) continue;
            double[] m = middle(G, t, lane.su);
            if (mu(m[0], MoonGeo.norm180(m[1] - v.l0), v.b0) < 0.45) continue;
            boolean seen = false;
            for (int x : id) seen |= x == j;
            if (!seen) {
                lane.misses++;
                lane.missed += String.format(Locale.US, "%s on day %.1f; ", G.name, t);
            }
        }
        if (frame) {
            float[] y = SunSpinMovie.light(L, W, W, sp, v);
            e.spin = "spin-" + e.day + ".webp";
            lane.frames.put(e.spin, SunSpinMovie.gold(y));
            lane.light.add(y);
        } else {
            lane.light.add(null);
        }
        lane.diary.add(e);
        lane.ids.add(id);
        lane.found.add(sp);
        lane.views.add(v);
        lane.reports.add(rep);
        lane.photos.add(L);
        lane.sizes.add(W);
        lane.upErr.add(upErr);
    }

    /** The truth's turn for a track: the same weighted line through where the drawn group (or its leading spot) really was. */
    static double truthRate(SunSpin.Track k, Group G, boolean leader, boolean su) {
        double sw = 0, st = 0, sy = 0;
        List<double[]> pts = new ArrayList<double[]>();
        for (SunSpin.Sighting s : k.seen) {
            if (!s.usable || s.young || s.cut || (!leader && s.clipped) || (leader && Double.isNaN(s.leadLon))) continue;
            double t = (s.ms - T0) / DAY;
            double L = leader ? spot(G, 0, t, su)[1] : middle(G, t, su)[1];
            double g = 0.25 / Math.max(0.2, s.mu), w = 1 / (0.49 + g * g);
            pts.add(new double[]{s.t, L, w});
            sw += w;
            st += w * s.t;
            sy += w * L;
        }
        double tm = st / sw, ym = sy / sw, stt = 0, sty = 0;
        for (double[] p : pts) {
            stt += p[2] * (p[0] - tm) * (p[0] - tm);
            sty += p[2] * (p[0] - tm) * (p[1] - ym);
        }
        return SunGeo.CARRINGTON_RATE + sty / stt;
    }

    /** A track's sightings against the truth, for when it goes wrong. */
    static String sightings(SunSpin.Track k, Group G, boolean su) {
        StringBuilder sb = new StringBuilder("\n");
        for (SunSpin.Sighting s : k.seen) {
            double t = (s.ms - T0) / DAY;
            double[] m = middle(G, t, su), lead = spot(G, 0, t, su);
            sb.append(String.format(Locale.US, "     day %.2f cmd %+.1f mu %.2f %s%s%s: lat %+.2f, L %+.2f off the drawn middle; the leader %+.2f; %d spots, %.0f msh, %.1f° long%n", t,
                    s.cmd, s.mu, s.usable ? "" : "(not used)", s.clipped ? "(clipped)" : "", s.flagged ? "(flagged)" : "", s.lat - m[0],
                    MoonGeo.norm180(s.lon - m[1]), MoonGeo.norm180(s.leadLon - lead[1]), s.spots, s.msh, s.extent));
        }
        return sb.toString();
    }

    /** Each track's sightings as "day:group" keys, sorted, one line a track. */
    static List<String> partition(SunSpin.Report r) {
        List<String> out = new ArrayList<String>();
        for (SunSpin.Track k : r.tracks) {
            List<String> keys = new ArrayList<String>();
            for (SunSpin.Sighting s : k.seen) keys.add(s.day + ":" + s.group);
            Collections.sort(keys);
            out.add(keys.toString());
        }
        Collections.sort(out);
        return out;
    }

    static Lane fortnight(File out, boolean su) throws Exception {
        String law = su ? "Snodgrass and Ulrich's law" : "Howard, Gilman and Gilman's law";
        System.out.println("== a fortnight of Sunshots, March 2027 at 40°N 75°W, the groups carried round by " + law);
        Lane lane = new Lane();
        lane.su = su;
        lane.groups = groups(new Random(1853));
        // the weather: each day clear six times in ten, at a random time from 10 to 3; the first such fortnight whose
        // clear days include the first and the tenth (the days the far-out sightings need)
        boolean[] clear = new boolean[14];
        double[] hour = new double[14];
        int seed = 0, nClear;
        do {
            Random wx = new Random(++seed);
            nClear = 0;
            for (int d = 0; d < 14; d++) {
                clear[d] = wx.nextDouble() < 0.6;
                hour[d] = 5 * wx.nextDouble();
                if (clear[d]) nClear++;
            }
        } while (!clear[0] || !clear[9] || nClear < 8 || nClear > 10);
        StringBuilder wd = new StringBuilder();
        for (int d = 0; d < 14; d++) wd.append(clear[d] ? (char) ('0' + d % 10) : '.');
        System.out.println("   the weather (seed " + seed + "): " + wd + ", " + nClear + " clear days; the -12° group's last turn on days -28, -27 and -25");
        long started = System.currentTimeMillis();
        long morning = MoonshotTest.utc(2027, 3, 1, 15, 0);
        Random old = new Random(4611);
        int[] before = {-28, -27, -25};
        for (int b : before) shoot(lane, morning + Math.round((b + 5 * old.nextDouble() / 24) * DAY), b != -27, false);
        for (int d = 0; d < 14; d++) {
            if (!clear[d]) continue;
            shoot(lane, morning + Math.round((d + hour[d] / 24) * DAY), d % 2 == 0, true);
        }
        System.out.println(String.format(Locale.US, "   %d days shot and measured [%d ms]", lane.diary.size(), System.currentTimeMillis() - started));
        check("every group found on every day it was well on the disk (mu 0.45 or more)", lane.misses == 0, lane.misses == 0 ? "" : lane.missed);
        if (out != null) {
            int i = before.length;
            MoonshotTest.png(new File(out, "spin_day0_stack.png"), lane.sizes.get(i), lane.photos.get(i));
        }
        SunSpin.Report r = SunSpin.report(lane.diary);
        lane.report = r;
        for (SunSpin.Track k : r.tracks) System.out.println("   " + k);
        // which drawn group each track is; the turn before (days -28 to -25) counted apart
        Map<SunSpin.Track, Integer> whose = new IdentityHashMap<SunSpin.Track, Integer>();
        boolean pure = true;
        for (SunSpin.Track k : r.tracks) {
            Set<Integer> s = new HashSet<Integer>();
            for (SunSpin.Sighting x : k.seen) s.add(lane.ids.get(x.day)[x.group]);
            if (s.size() != 1 || s.contains(-1)) pure = false;
            else whose.put(k, s.iterator().next());
        }
        check("every track is one group's (no group's sightings mixed with another's, nothing that isn't a group)", pure && whose.size() == r.tracks.size(),
                r.tracks.size() + " tracks");
        if (System.getenv("SPIN_DEBUG") != null) {
            for (SunSpin.Track k : r.tracks) if (whose.get(k) != null) System.out.print("   " + k.name() + sightings(k, lane.groups.get(whose.get(k)), su));
        }
        boolean whole = true;
        for (int j = 0; j < lane.groups.size(); j++) {
            for (int pass = 0; pass < 2; pass++) {
                SunSpin.Track was = null;
                long lastMs = 0;
                for (SunSpin.Track k : r.tracks) {
                    if (!Integer.valueOf(j).equals(whose.get(k))) continue;
                    for (SunSpin.Sighting x : k.seen) {
                        if ((x.ms < T0 - 10 * DAY) != (pass == 0)) continue;
                        if (was != null && was != k && Math.abs(x.ms - lastMs) <= 3 * DAY) whole = false;
                        was = k;
                        lastMs = x.ms;
                    }
                }
            }
        }
        check("no group split in two over a gap of three days or less", whole, "");
        SunSpin.Track[] now = new SunSpin.Track[lane.groups.size()];
        SunSpin.Track oldD = null;
        for (SunSpin.Track k : r.tracks) {
            Integer j = whose.get(k);
            if (j == null) continue;
            if (k.first().ms < T0 - 10 * DAY) oldD = k;
            else now[j] = k;
        }
        // the turns, against the truth's own (its wandering included: the sums, not the Sun, are being checked)
        boolean rates = true;
        int measured = 0;
        StringBuilder sb = new StringBuilder();
        for (SunSpin.Track k : r.tracks) {
            Integer j = whose.get(k);
            if (j == null || k.fit == null || k.fit.n < 4 || k.fit.span < 6) continue;
            Group G = lane.groups.get(j);
            double wt = truthRate(k, G, k.fit.leader, su), tSyn = 360 / (wt - k.fit.earth);
            boolean ok = Math.abs(k.fit.omega - wt) <= 0.2 && Math.abs(k.fit.tSyn / tSyn - 1) <= 0.02;
            rates &= ok;
            measured++;
            sb.append(String.format(Locale.US, "%s %s: %.3f°/d (drawn %.3f), T_syn %.2f (drawn %.2f), %+.1f%% off the HGG84 law%s; ", G.name, k.name(), k.fit.omega, wt,
                    k.fit.tSyn, tSyn, 100 * k.fit.off, ok ? "" : " WRONG"));
            if (!ok) sb.append(sightings(k, G, su));
        }
        System.out.println("   " + sb);
        check("each group seen 4 times or more over 6 days or more: its turn within 0.2° a day and T_syn within 2% of what was drawn", rates && measured >= 3,
                measured + " groups");
        SunSpin.Track a = now[0], c = now[2], trap = now[4], dNow = now[3];
        check("the 5° group turns faster than the 25° one", a != null && c != null && a.fit != null && c.fit != null && a.fit.omega > c.fit.omega,
                a == null || c == null || a.fit == null || c.fit == null ? "" : String.format(Locale.US, "%.3f against %.3f° a day", a.fit.omega, c.fit.omega));
        boolean heights = true;
        int nh = 0;
        for (SunSpin.Track k : r.tracks) {
            if (k.height == null) continue;
            nh++;
            heights &= Math.abs(k.height.h) < 0.05;
        }
        check("Galileo's height: 0 within 5% of the radius for every group seen 60° or more out", heights && nh >= 1, nh + " groups");
        if (trap != null) {
            String tw = trap.fit == null ? "" : String.format(Locale.US, "%s, T_syn %.2f", trap.fit.leader ? "on its leading spot" : "on its middle", trap.fit.tSyn);
            boolean ok = trap.changing && (!trap.trusted || trap.fit != null && trap.fit.leader
                    && Math.abs(trap.fit.tSyn / (360 / (truthRate(trap, lane.groups.get(4), true, su) - trap.fit.earth)) - 1) <= 0.02);
            check("the trap, its follower dead from day 6: flagged as changing, and measured on its leading spot to 2% (or kept out of the card)", ok, tw);
        } else {
            check("the trap tracked", false, "");
        }
        check("the -12° group come back round from its last turn (a new NOAA number)", dNow != null && oldD != null && dNow.back == oldD,
                dNow == null || dNow.back == null ? "" : dNow.name() + " from " + dNow.back.name());
        System.out.println("   the cards: " + r.cards);
        if (r.race != null) System.out.println("   " + SunSpin.raceWords(r.race));
        if (r.galileo != null) System.out.println("   " + SunSpin.galileoWords(r.galileo));
        if (r.best != null) System.out.println("   " + SunSpin.words(r.best));
        if (!su) {
            check("the cards: the Sun's turn, to 5% and to 2%, across the whole Sun, Galileo's proof, back from the far side, the equator wins",
                    r.has("day:spin") && r.has("day:spin5") && r.has("day:spin2") && r.has("day:crossing") && r.has("day:galileo") && r.has("day:return")
                            && r.has("day:race"), r.cards.toString());
        }
        // without NOAA's numbers, followed by place alone: the same tracks
        List<SunDiary.Entry> bare = SunDiary.fromJson(SunDiary.toJson(lane.diary));
        for (SunDiary.Entry e : bare) for (double[] g : e.regions) g[SunDiary.NUM] = 0;
        SunSpin.Report rb = SunSpin.report(bare);
        if (!partition(rb).equals(partition(r))) for (SunSpin.Track k : rb.tracks) System.out.println("    without numbers: " + k);
        check("without NOAA's numbers, followed by place alone: the same tracks and the same cards", partition(rb).equals(partition(r)) && rb.cards.equals(r.cards),
                rb.tracks.size() + " tracks, " + rb.cards);
        // the diary kept and read back
        List<SunDiary.Entry> back = SunDiary.fromJson(SunDiary.toJson(lane.diary));
        SunSpin.Report rr = SunSpin.report(back);
        if (!partition(rr).equals(partition(r))) for (SunSpin.Track k : rr.tracks) System.out.println("    read back: " + k);
        boolean same = partition(rr).equals(partition(r)) && rr.cards.equals(r.cards);
        for (int i = 0; same && i < r.tracks.size(); i++) {
            SunSpin.Fit f1 = r.tracks.get(i).fit, f2 = rr.tracks.get(i).fit;
            same = (f1 == null) == (f2 == null) && (f1 == null || Math.abs(f1.omega - f2.omega) < 0.03);
            if (!same) System.out.println("    read back: " + rr.tracks.get(i) + " against " + r.tracks.get(i));
        }
        check("the diary written and read back (version 2): the same tracks, turns (within 0.03° a day: places kept to 0.1°) and cards", same,
                rr.cards.toString());
        return lane;
    }

    // ------------------------------------------------------------------------------------------------

    /** A frame's light back from its gold (the red is the light itself below the shoulder). */
    static float[] red(int[] argb) {
        float[] y = new float[argb.length];
        for (int k = 0; k < y.length; k++) {
            double e = ((argb[k] >> 16) & 255) / 255.0;
            y[k] = (float) (e <= 0.04045 ? e / 12.92 : Math.pow((e + 0.055) / 1.055, 2.4));
        }
        return y;
    }

    static float bilinear(float[] f, double x, double y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy;
        int S = SunSpinMovie.SIDE;
        if (ix < 0 || iy < 0 || ix >= S - 1 || iy >= S - 1) return 0;
        int k = iy * S + ix;
        return (float) ((f[k] * (1 - fx) + f[k + 1] * fx) * (1 - fy) + (f[k + S] * (1 - fx) + f[k + S + 1] * fx) * fy);
    }

    /** A view of a spin frame: the Sun's north up, its B0 and L0. */
    static SunGeo.View frameView(double b0, double l0) {
        SunGeo.View v = new SunGeo.View();
        v.p = 0;
        v.b0 = b0;
        v.l0 = l0;
        return v;
    }

    static void movie(File out, final Lane lane) throws Exception {
        System.out.println("== the spin movie: north up, the same size every day; the flip book and the frames in between");
        double worstR = 0, worstRing = 0, worstSpot = 0;
        int spots = 0, frames = 0;
        for (int i = 0; i < lane.diary.size(); i++) {
            float[] y = lane.light.get(i);
            if (y == null) continue;
            frames++;
            // the half-light edge on 72 rays
            double sr = 0;
            for (int a = 0; a < 72; a++) {
                double th = a * 5 * DEG, ref = bilinear(y, SunSpinMovie.CX + 238.5 * Math.cos(th), SunSpinMovie.CY + 238.5 * Math.sin(th)), r = Double.NaN;
                for (double d = 238.5; d < 242; d += 0.02) {
                    if (bilinear(y, SunSpinMovie.CX + d * Math.cos(th), SunSpinMovie.CY + d * Math.sin(th)) < ref / 2) {
                        r = d;
                        break;
                    }
                }
                sr += r;
            }
            worstR = Math.max(worstR, Math.abs(sr / 72 - SunSpinMovie.R));
            // the ring just inside the edge as bright as the one law (no dark ring of the photo's own limb, no sky)
            List<Double> ratio = new ArrayList<Double>();
            for (int j = 0; j < SunSpinMovie.SIDE; j++) {
                for (int k = 0; k < SunSpinMovie.SIDE; k++) {
                    double d = Math.hypot(k - SunSpinMovie.CX, j - SunSpinMovie.CY) / SunSpinMovie.R;
                    if (d < 0.9 || d > 0.96) continue;
                    ratio.add(y[j * SunSpinMovie.SIDE + k] / (1 - SunSpinMovie.LIMB * (1 - Math.sqrt(1 - d * d))));
                }
            }
            Collections.sort(ratio);
            worstRing = Math.max(worstRing, Math.abs(ratio.get(ratio.size() / 2) - 1));
            // the spots where the photo's places put them
            SunGeo.View v = lane.views.get(i);
            SunSpots.Result fr = SunSpots.find(y, SunSpinMovie.SIDE, SunSpinMovie.SIDE, SunSpinMovie.CX, SunSpinMovie.CY, SunSpinMovie.R, frameView(v.b0, v.l0), 0, null,
                    lane.diary.get(i).ms);
            for (SunSpots.Spot s : lane.found.get(i).spots) {
                // (a patch with two dark cores the photo couldn't split may come out as two spots on the bigger frame)
                if (s.mu < 0.4 || s.cores > 1) continue;
                double[] p = SunSpinMovie.pixel(s.lat, s.cmd, v.b0);
                double best = 99;
                SunSpots.Spot near = null;
                for (SunSpots.Spot q : fr.spots) {
                    double dq = Math.hypot(q.x - p[0], q.y - p[1]);
                    if (dq < best) {
                        best = dq;
                        near = q;
                    }
                }
                if (best > 1) {
                    System.out.println(String.format(Locale.US, "    day %.1f: the photo's spot at %.1f, %.1f (lat %.1f, cmd %.1f, mu %.2f, %d px, %d cores) should be at %.1f, %.1f; "
                            + "the frame's nearest at %s", (lane.diary.get(i).ms - T0) / DAY, s.x, s.y, s.lat, s.cmd, s.mu, s.pixels, s.cores, p[0], p[1], near == null ? "none"
                            : String.format(Locale.US, "%.1f, %.1f (%d px, %d cores)", near.x, near.y, near.pixels, near.cores)));
                }
                worstSpot = Math.max(worstSpot, best);
                spots++;
            }
        }
        check("each spin frame 240 px in radius, ± 0.5 px (the half-light edge)", worstR <= 0.5, String.format(Locale.US, "%d frames, %.2f px off at most", frames, worstR));
        check("evened out to one law: just inside the edge within 3% of it (the photo's disk laid on the frame's)", worstRing < 0.03,
                String.format(Locale.US, "%.1f%% at most", 100 * worstRing));
        check("the spots land within 1 px of where the photo's places put them, the Sun's north up", worstSpot <= 1 && spots >= 2 * frames,
                String.format(Locale.US, "%d spots, %.2f px at most", spots, worstSpot));
        List<SunSpinMovie.Day> days = SunSpinMovie.days(lane.diary);
        check("the movie's days: the fortnight's clear days (the turn before is over 30 days back)", days.size() == frames, days.size() + " days");
        check("enough for the movie's card: five days or more over a week", SunSpinMovie.card(days), "");
        SunSpinMovie.Frames in = new SunSpinMovie.Frames() {
            @Override
            public int[] load(SunSpinMovie.Day d) {
                return lane.frames.get(d.file);
            }
        };
        final List<String> caps = new ArrayList<String>();
        final int[] total = new int[1];
        int n = SunSpinMovie.flipBook(days, in, new SunSpinMovie.Out() {
            @Override
            public void frame(int[] argb, int ms, String caption) {
                caps.add(caption);
                total[0] += ms;
            }
        });
        SunSpinMovie.Day first = days.get(0), last = days.get(days.size() - 1);
        double span = (last.ms - first.ms) / DAY, turned = span * (SunGeo.CARRINGTON_RATE - SunSpin.earth(first.ms));
        String lastCap = String.format(Locale.US, "Day %d · the Sun has turned %.0f°", Math.round(Math.floor(span + 0.5)) + 1, turned);
        System.out.println("   flip book: " + n + " frames, " + total[0] + " ms; \"" + caps.get(0) + "\" ... \"" + caps.get(caps.size() - 1) + "\"");
        check("the flip book: each day half a second with a fade into it, from \"Day 1 · the Sun has turned 0°\" to the last day's turn", n == days.size()
                + SunSpinMovie.FADE_STEPS * (days.size() - 1) && total[0] == SunSpinMovie.DAY_MS * days.size() && caps.get(0).equals("Day 1 · the Sun has turned 0°")
                && caps.get(caps.size() - 1).equals(lastCap) && turned > 150, lastCap);
        // a frame in between two days a day or so apart, against where the spots really were then
        int ia = -1;
        for (int i = 0; i + 1 < days.size(); i++) {
            if ((days.get(i + 1).ms - days.get(i).ms) / DAY < 1.5) {
                ia = i;
                break;
            }
        }
        SunSpinMovie.Day da = days.get(ia), db = days.get(ia + 1);
        long mid = (da.ms + db.ms) / 2;
        int[] fm = SunSpinMovie.between(da, lane.frames.get(da.file), db, lane.frames.get(db.file), mid);
        double[] ph = sun(mid);
        SunSpots.Result fr = SunSpots.find(red(fm), SunSpinMovie.SIDE, SunSpinMovie.SIDE, SunSpinMovie.CX, SunSpinMovie.CY, SunSpinMovie.R, frameView(ph[1], ph[2]), 0, null, mid);
        double ta = (da.ms - T0) / DAY, tb = (db.ms - T0) / DAY, tm = (mid - T0) / DAY, worst = 0;
        int checked = 0;
        for (Group g : lane.groups) {
            for (int s = 0; s < g.spots.length; s++) {
                if (!alive(g, s, ta) || !alive(g, s, tb)) continue;
                double[] pa = spot(g, s, ta, lane.su), pb = spot(g, s, tb, lane.su), pm = spot(g, s, tm, lane.su);
                double cmd = MoonGeo.norm180(pm[1] - ph[2]);
                if (mu(pa[0], MoonGeo.norm180(pa[1] - da.l0), da.b0) < 0.4 || mu(pb[0], MoonGeo.norm180(pb[1] - db.l0), db.b0) < 0.4) continue;
                double[] p = SunSpinMovie.pixel(pm[0], cmd, ph[1]);
                double best = 99;
                for (SunSpots.Spot q : fr.spots) best = Math.min(best, Math.hypot(q.x - p[0], q.y - p[1]));
                worst = Math.max(worst, best);
                checked++;
            }
        }
        check("in between two days, each spot within 2 px of where it really was then (carried by the Sun's own turn at its latitude)", checked >= 4 && worst <= 2,
                String.format(Locale.US, "%d spots, %.2f px at most, %.1f days apart", checked, worst, (db.ms - da.ms) / DAY));
        final int[] count = new int[1];
        int made = SunSpinMovie.smooth(days, in, new SunSpinMovie.Out() {
            @Override
            public void frame(int[] argb, int ms, String caption) {
                count[0]++;
            }
        }, null);
        int want = 1;
        for (int i = 0; i + 1 < days.size(); i++) want += Math.max(1, (int) Math.round((days.get(i + 1).ms - days.get(i).ms) / DAY * SunSpinMovie.PER_DAY));
        check("the smooth movie: six frames a day between the photos, the last held", made == want && count[0] == want, made + " frames");
        if (out != null) {
            DayTest.writePng(new File(out, "spin_first.png"), lane.frames.get(first.file), SunSpinMovie.SIDE, SunSpinMovie.SIDE);
            DayTest.writePng(new File(out, "spin_last.png"), lane.frames.get(last.file), SunSpinMovie.SIDE, SunSpinMovie.SIDE);
            DayTest.writePng(new File(out, "spin_between.png"), fm, SunSpinMovie.SIDE, SunSpinMovie.SIDE);
        }
    }

    // ------------------------------------------------------------------------------------------------

    /** Two of the days shot the whole way: the hand-held burst through the filter, stacked, its spots found; as the fast lane's. */
    static void fullLane(File out, Lane lane) throws Exception {
        System.out.println("== two days shot the whole way (a hand-held burst, stacked), against the drawn days");
        int done = 0;
        double worst = 0;
        boolean same = true;
        for (int i = 0; i < lane.diary.size() && done < 2; i++) {
            if (lane.light.get(i) == null || lane.reports.get(i) == null) continue;
            if (done == 1 && (lane.diary.get(i).ms - T0) / DAY < 4) continue;
            long ms = lane.diary.get(i).ms;
            SunGeo.View v = lane.views.get(i);
            double t = (ms - T0) / DAY;
            long t0 = System.currentTimeMillis();
            MoonSim sim = SunSim.make(v, v.q + 20, DayTest.SCALE, 6, drawn(lane, t, v.l0));
            MoonshotTest.Burst b = MoonshotTest.shoot(sim, 40, 160, 31 + i, 0);
            // the gravity sensor as wrong as on the drawn day
            double off = lane.upErr.get(i);
            for (MoonStack.Frame f : b.frames) f.upPa += off;
            MoonStack.Options opt = new MoonStack.Options();
            opt.expectedRadius = sim.rPx;
            opt.outUpPa = v.q;
            MoonStack.Result st = MoonStack.stack(b.frames, MoonshotTest.spec(), opt, Progress.NONE);
            SunSpots.Result sp = SunSpots.find(MoonshotTest.lum(st.r, st.g, st.b), st.w, st.h, st.cx, st.cy, st.radius, v, st.upPa, lane.reports.get(i), ms);
            SunSpots.Result fast = lane.found.get(i);
            StringBuilder sb = new StringBuilder();
            int matched = 0;
            for (SunSpots.Group gr : sp.groups) {
                int j = who(lane, gr, t, v.l0);
                for (int k = 0; k < fast.groups.size(); k++) {
                    if (lane.ids.get(i)[k] != j || j < 0) continue;
                    SunSpots.Group fg = fast.groups.get(k);
                    double d = Math.max(Math.abs(gr.lat - fg.lat), Math.abs(MoonGeo.norm180(gr.cmd - fg.cmd)));
                    worst = Math.max(worst, d);
                    matched++;
                    sb.append(String.format(Locale.US, "%s %.1f, %.1f against %.1f, %.1f; ", lane.groups.get(j).name, gr.lat, gr.cmd, fg.lat, fg.cmd));
                }
            }
            same &= matched == fast.groups.size() && sp.groups.size() == fast.groups.size();
            System.out.println(String.format(Locale.US, "   day %.1f: %d groups stacked, %d drawn [%d ms]: %s", t, sp.groups.size(), fast.groups.size(),
                    System.currentTimeMillis() - t0, sb));
            if (out != null && done == 0) MoonshotTest.png(new File(out, "spin_stacked.png"), st.w, MoonshotTest.lum(st.r, st.g, st.b));
            done++;
        }
        check("the same groups, in the same places within 1° (the fast lane is the stack's)", done == 2 && same && worst < 1, String.format(Locale.US, "%.2f° at most", worst));
    }

    // ------------------------------------------------------------------------------------------------

    static void hunt(Lane lane) throws Exception {
        System.out.println("== the Sun's spin's Sky Hunt cards");
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        long when = MoonshotTest.utc(2027, 3, 15, 17, 0);
        SkyHunt.Deck deck = SkyHunt.deck(SkyWindow.sky(cat, when, LAT, LON, true), stars);
        List<SkyHunt.Card> spin = deck.of(SkyHunt.Set.SPIN);
        String[][] want = {{"day:spin", "100"}, {"day:spin5", "120"}, {"day:spin2", "200"}, {"day:crossing", "120"}, {"day:galileo", "150"}, {"day:return", "200"},
                {"day:race", "200"}, {"day:carrington", "300"}, {"day:spinmovie", "40"}};
        boolean ok = spin.size() == want.length;
        for (String[] w : want) {
            SkyHunt.Card c = deck.get(w[0]);
            ok &= c != null && c.set == SkyHunt.Set.SPIN && c.points == Integer.parseInt(w[1]);
        }
        check("nine cards of the Sun's spin, with the research note's points", ok, spin.size() + " cards");
        // 3.12 Sunbeams: the Day set also holds the Sunbeam Finder's five
        check("the daytime sky's own fourteen cards as they were, and the Sunbeam Finder's five", deck.of(SkyHunt.Set.DAY).size() == 19,
                deck.of(SkyHunt.Set.DAY).size() + "");
        SkyHunt h = new SkyHunt();
        long t = when;
        for (String id : lane.report.cards) h.caught(deck, deck.get(id), t += 60_000, false, NY, null);
        check("the fortnight's cards caught: Galileo's Apprentice", h.badges.containsKey("galileo"), h.badges.keySet().toString());
    }

    // ------------------------------------------------------------------------------------------------
    // for the robots (robo/Spin: the screen itself)

    /** The robots' fortnight: the diary as the Sunshot keeps it, each day's spin frame, and what was drawn. */
    // ------------------------------------------------------------------------------------------------
    // 3.12: near the edge, a turned picture

    /**
     * The Spin robot's fortnight from 2 January 2027, where 3.11 left the 5° group's last sighting as a group of its own:
     * 67° out on a day the picture was turned 3.6° (the gravity sensor's error), it read 1.5°, 4.3° from the day before.
     * Each track one drawn group and each drawn group one track (the -12° group's two turns apart), that sighting on the
     * 5° group's track, and its turn still within 2% of the truth.
     */
    static void edge() {
        System.out.println("== near the edge: the robot's fortnight from 2 January 2027 (a picture turned 3.6°)");
        long keep = T0;
        Robot rb = robotFortnight(MoonshotTest.utc(2027, 1, 2, 15, 0));
        Map<String, Integer> tracksOf = new HashMap<String, Integer>();
        boolean each = true;
        String names = "";
        for (SunSpin.Track k : rb.report.tracks) {
            String g = rb.groupName(k.name());
            names += k.name() + " (" + (g.isEmpty() ? "?" : g) + ", " + k.seen.size() + " seen) ";
            if (g.isEmpty()) each = false;
            else tracksOf.put(g, (tracksOf.containsKey(g) ? tracksOf.get(g) : 0) + 1);
        }
        for (Map.Entry<String, Integer> e : tracksOf.entrySet()) each &= e.getValue() == (e.getKey().equals("-12°") ? 2 : 1);
        check("each track one drawn group, each group one track (the -12° group's two turns)", each && tracksOf.size() == 5, names);
        SunSpin.Track five = null;
        for (SunSpin.Track k : rb.report.tracks) if (rb.groupName(k.name()).equals("5°")) five = k;
        SunSpin.Sighting far = five == null ? null : five.last();
        double[] truth = far == null ? null : rb.where(five.name(), far.ms);
        double turn = far == null ? Double.NaN : rb.lane.upErr.get(far.day);
        check("  the 5° group's last sighting, 60° or more out and read 2.5° or more off by a turned picture, on its own track", far != null
                        && far.cmd > 60 && Math.abs(far.lat - truth[0]) > 2.5,
                far == null ? "no 5° track" : String.format(Locale.US, "%.1f° out, read %.2f° (truly %.2f°) on a day turned %.1f°", far.cmd, far.lat, truth[0], turn));
        double want = five == null || five.fit == null ? Double.NaN : rb.trueSyn(five.name());
        check("  its turn within 2% of the truth", five != null && five.fit != null && Math.abs(five.fit.tSyn / want - 1) <= 0.02,
                five == null || five.fit == null ? "no fit" : String.format(Locale.US, "%.2f days against %.2f", five.fit.tSyn, want));
        // the truth's sums read the fortnight's day 0: put back the rest of the test's
        T0 = keep;
    }

    /**
     * The Spin robot's fortnight on 12 December 2026, where the -12° group's turn before (seen on three days only) was
     * measured 0.6° a day fast and carried 13° past where it came back round, so it wasn't "back from the far side": its
     * own turn and the law's, each counted by how sure it is, bring it within the 12°.
     */
    static void comeBack() {
        System.out.println("== back round the far side: the robot's fortnight on 12 December 2026 (a turn measured over three days)");
        long keep = T0;
        Robot rb = robotFortnight(MoonshotTest.utc(2026, 12, 12, 17, 11));
        SunSpin.Track before = null, now = null;
        for (SunSpin.Track k : rb.report.tracks) {
            if (!rb.groupName(k.name()).equals("-12°")) continue;
            if (rb.last(k.name()) < rb.t0 - 10 * DAY) before = k;
            else now = k;
        }
        double fast = before == null || before.fit == null ? Double.NaN : before.fit.omega - SunSpin.law(before.lat());
        check("the -12° group's turn before: seen over three days, measured 0.4° a day or more off the law", before != null && before.fit != null
                && before.fit.span < 4 && Math.abs(fast) >= 0.4, String.format(Locale.US, "%+.2f° a day", fast));
        check("  its track now back from it, and the card", before != null && now != null && now.back == before && rb.report.has("day:return"),
                now == null ? "no track" : now.back == null ? "not linked" : "from " + now.back.name());
        T0 = keep;
    }

    /**
     * Two real groups at nearby latitudes (5° apart, 6-10° apart in longitude) crossing the disk side by side with no
     * NOAA numbers, each day's picture turned by the gravity sensor's error (1.5°), 400 fortnights both living and 400
     * with the leading one dying on the way: a track must not mix them (a sighting turned toward its neighbour's
     * latitude near the edge went to the neighbour's track 14 times in 400 in 3.11, which ranked by the angle alone), nor
     * a group be split.
     */
    static void nearby() {
        System.out.println("== two groups at nearby latitudes, pictures turned");
        for (boolean dies : new boolean[]{false, true}) {
            int merged = 0, split = 0, n = 400;
            for (int tr = 0; tr < n; tr++) {
                int[] r = pair(new Random(7000 + tr), dies, 5);
                if (r[0] > 0) merged++;
                if (r[1] > 0) split++;
            }
            check(dies ? "  the leading one dying on the way: kept apart, and the other one track" : "two groups 5° apart, side by side: kept apart, each one track",
                    merged <= n / 100 && split <= n / 40, String.format(Locale.US, "mixed in %d of %d fortnights, one split in %d", merged, n, split));
        }
    }

    /** One fortnight of the two groups: {tracks mixing them, groups split into more than one track}. */
    static int[] pair(Random rnd, boolean dies, double sep) {
        double latP = 4 + 16 * rnd.nextDouble(), dLon = 6 + 4 * rnd.nextDouble();
        double[] lat = {latP, latP + sep}, cmd0 = {-72, -72 - dLon};
        double rate = SunSpin.law(latP + sep / 2), dieAt = dies ? 5 + 3 * rnd.nextDouble() : 1e9;
        double[] wl = new double[2], wb = new double[2];
        List<SunDiary.Entry> d = new ArrayList<SunDiary.Entry>();
        List<int[]> who = new ArrayList<int[]>();
        for (int day = 0; day < 15; day++) {
            for (int g = 0; g < 2; g++) {
                wl[g] += 0.45 * rnd.nextGaussian();
                wb[g] += 0.2 * rnd.nextGaussian();
            }
            if (rnd.nextDouble() > 0.7) continue;
            double t = day + 0.1 * rnd.nextGaussian(), turn = 1.5 * rnd.nextGaussian() * DEG;
            SunDiary.Entry e = new SunDiary.Entry();
            e.ms = MC_BASE + Math.round(t * DAY);
            e.day = "t" + e.ms;
            e.p = 0;
            e.b0 = MC_B0;
            e.l0 = MoonGeo.norm360(-(SunGeo.CARRINGTON_RATE - MC_DETA) * t);
            List<Integer> ids = new ArrayList<Integer>();
            for (int g = 0; g < 2; g++) {
                if (g == 0 && t >= dieAt) continue;
                double cmd = cmd0[g] + (rate - MC_DETA) * t + wl[g], la = lat[g] + wb[g];
                double[] mid = turned(la, cmd, turn, rnd), lead = turned(la - 0.3, cmd + 2.6, turn, rnd);
                // SunSpots looks out to 0.94 of the radius (70°)
                if (mid == null || mid[2] < 0.342) continue;
                e.regions.add(new double[]{0, mid[0], MoonGeo.norm360(e.l0 + mid[1]), mid[2], 480 + 20 * rnd.nextGaussian(), 2, 8 + 0.5 * rnd.nextGaussian(),
                        lead == null ? Double.NaN : lead[0], lead == null ? Double.NaN : MoonGeo.norm360(e.l0 + lead[1])});
                ids.add(g);
            }
            if (e.regions.isEmpty()) continue;
            d.add(e);
            int[] a = new int[ids.size()];
            for (int i = 0; i < a.length; i++) a[i] = ids.get(i);
            who.add(a);
        }
        SunSpin.Report rep = SunSpin.report(d);
        int mixed = 0;
        int[] tracks = new int[2];
        for (SunSpin.Track k : rep.tracks) {
            Set<Integer> s = new HashSet<Integer>();
            for (SunSpin.Sighting x : k.seen) s.add(who.get(x.day)[x.group]);
            if (s.size() > 1) mixed++;
            for (int g : s) tracks[g]++;
        }
        return new int[]{mixed, (tracks[0] > 1 ? 1 : 0) + (tracks[1] > 1 ? 1 : 0)};
    }

    /** A place on the Sun as a picture turned by {@code turn} (radians) sees it, placed to 0.0033 radii: {lat, cmd, mu}; null if behind. */
    static double[] turned(double lat, double cmd, double turn, Random rnd) {
        double[] p = toDisk(lat, cmd, MC_B0);
        if (p[2] <= 0) return null;
        double x = p[0] * Math.cos(turn) - p[1] * Math.sin(turn) + rnd.nextGaussian() * 0.0033;
        double y = p[0] * Math.sin(turn) + p[1] * Math.cos(turn) + rnd.nextGaussian() * 0.0033;
        return fromDisk(x, y, MC_B0);
    }

    public static final class Robot {
        /** The diary as the Sunshot's preferences keep it (version 2, newest first). */
        public final String diary;
        /** Each day's spin frame (ARGB, {@link SunSpinMovie#SIDE} square), by the file name the diary gives it (the day, as the Sunshot names it). */
        public final Map<String, int[]> frames = new HashMap<String, int[]>();
        /** Day 0 (Unix ms), and the moments of the days with a spin frame (oldest first). */
        public final long t0;
        public final List<Long> spinDays = new ArrayList<Long>();
        final Lane lane;
        /** The diary's tracks, for their sightings: the truth's line goes through where the drawn groups really were then. */
        public final SunSpin.Report report; // 3.12: the robot checks its Galileo and race cards against it
        final Map<SunSpin.Track, Integer> whose = new IdentityHashMap<SunSpin.Track, Integer>();

        Robot(Lane lane) {
            this.lane = lane;
            t0 = T0;
            for (SunDiary.Entry e : lane.diary) {
                if (e.spin.isEmpty()) continue;
                int[] px = lane.frames.get(e.spin);
                e.spin = e.day + ".webp";
                frames.put(e.spin, px);
                spinDays.add(e.ms);
            }
            List<SunDiary.Entry> newest = new ArrayList<SunDiary.Entry>(lane.diary);
            Collections.reverse(newest);
            diary = SunDiary.toJson(newest);
            report = SunSpin.report(lane.diary);
            for (SunSpin.Track k : report.tracks) {
                Set<Integer> s = new HashSet<Integer>();
                for (SunSpin.Sighting x : k.seen) s.add(lane.ids.get(x.day)[x.group]);
                if (s.size() == 1 && !s.contains(-1)) whose.put(k, s.iterator().next());
            }
        }

        /** The drawn group the diary's track {@code name} ("AR 4632") followed, or null. */
        Group group(String name) {
            SunSpin.Track k = report.track(name);
            Integer j = k == null ? null : whose.get(k);
            return j == null ? null : lane.groups.get(j);
        }

        /** Its drawn group's name ("15°", "-7° (the trap)"; "" if none) and latitude (degrees; NaN if none). */
        public String groupName(String name) {
            Group g = group(name);
            return g == null ? "" : g.name;
        }

        public double lat(String name) {
            Group g = group(name);
            return g == null ? Double.NaN : g.lat;
        }

        /** The truth's turn against the stars for track {@code name} (degrees a day; NaN if the diary hasn't measured it). */
        public double trueOmega(String name) {
            SunSpin.Track k = report.track(name);
            Group g = group(name);
            return g == null || k.fit == null ? Double.NaN : truthRate(k, g, k.fit.leader, false);
        }

        /** The truth's turn as we see it (days): against the Earth's share the diary's fit used. */
        public double trueSyn(String name) {
            SunSpin.Track k = report.track(name);
            double w = trueOmega(name);
            return Double.isNaN(w) ? Double.NaN : 360 / (w - k.fit.earth);
        }

        /** ... and against the stars (days). */
        public double trueSid(String name) {
            return 360 / trueOmega(name);
        }

        /** When track {@code name}'s drawn group is next so near the right-hand edge that it doesn't count (mu under {@link SunSpin#MIN_MU}), after {@code fromMs}; 0 if not within 16 days. */
        public long leaves(String name, long fromMs) {
            Group g = group(name);
            if (g == null) return 0;
            for (double dt = 0; dt < 16; dt += 0.02) {
                long ms = fromMs + Math.round(dt * DAY);
                double[] m = middle(g, (ms - t0) / DAY, false), ph = sun(ms);
                double cmd = MoonGeo.norm180(m[1] - ph[2]);
                if (cmd > 0 && mu(m[0], cmd, ph[1]) < SunSpin.MIN_MU) return ms;
            }
            return 0;
        }

        /** The diary's tracks by name, in its report's order. */
        public List<String> names() {
            List<String> l = new ArrayList<String>();
            for (SunSpin.Track k : report.tracks) l.add(k.name());
            return l;
        }

        /** Whether track {@code name} was measured on 4 days or more over 6 or more (the sim's bar for its 2%). */
        public boolean wellSeen(String name) {
            SunSpin.Track k = report.track(name);
            return k != null && k.fit != null && k.fit.n >= 4 && k.fit.span >= 6;
        }

        /** Track {@code name}'s first and last sightings, and its sightings' mean moment (Unix ms). */
        public long first(String name) {
            return report.track(name).first().ms;
        }

        public long last(String name) {
            return report.track(name).last().ms;
        }

        public long meanMs(String name) {
            SunSpin.Track k = report.track(name);
            double s = 0;
            for (SunSpin.Sighting x : k.seen) s += x.ms;
            return Math.round(s / k.seen.size());
        }

        /** Its drawn group's middle's mean latitude over its sightings (degrees; NaN if none). */
        public double meanLat(String name) {
            Group g = group(name);
            if (g == null) return Double.NaN;
            SunSpin.Track k = report.track(name);
            double s = 0;
            for (SunSpin.Sighting x : k.seen) s += middle(g, (x.ms - t0) / DAY, false)[0];
            return s / k.seen.size();
        }

        /** Where track {@code name}'s drawn group's middle truly was at {@code ms}: {latitude, degrees west of the disk's middle, the Sun's B0}. */
        public double[] where(String name, long ms) {
            Group g = group(name);
            if (g == null) return null;
            double[] m = middle(g, (ms - t0) / DAY, false), ph = sun(ms);
            return new double[]{m[0], MoonGeo.norm180(m[1] - ph[2]), ph[1]};
        }

        /** Whether a drawn group's middle was 50° or more east of the disk's middle on one day shot and 50° or more west on another. */
        public boolean crossed() {
            for (Group g : lane.groups) {
                boolean e = false, w = false;
                for (SunDiary.Entry d : lane.diary) {
                    double t = (d.ms - t0) / DAY;
                    if (!exists(g, t)) continue;
                    double cmd = MoonGeo.norm180(middle(g, t, false)[1] - sun(d.ms)[2]);
                    e |= cmd <= -50;
                    w |= cmd >= 50;
                }
                if (e && w) return true;
            }
            return false;
        }
    }

    /**
     * For the robots: the fortnight's five groups (their wandering, the trap, the -12° group's last turn) shot as the
     * Sunshot would at 40°N 75°W up to yesterday: day 0 is ten days before today's noon in New York ({@link #T0} moves
     * with it), the weather as in March (days 0 and 9 clear), each clear day shot at a moment from 11 to 1:30 New York
     * time, when the Sun is 20° up or more even in December; the -12° group's last turn on days -28, -27 and -25.
     */
    public static Robot robotFortnight(long nowMs) {
        T0 = nowMs - Math.floorMod(nowMs, 86_400_000L) + 17 * 3600_000L - 10 * 86_400_000L;
        Lane lane = new Lane();
        lane.groups = groups(new Random(1853));
        boolean[] clear = new boolean[14];
        double[] hour = new double[14];
        int seed = 0, nClear;
        do {
            Random wx = new Random(++seed);
            nClear = 0;
            for (int d = 0; d < 14; d++) {
                clear[d] = wx.nextDouble() < 0.6;
                hour[d] = 5 * wx.nextDouble();
                if (clear[d]) nClear++;
            }
        } while (!clear[0] || !clear[9] || nClear < 8 || nClear > 10);
        long eleven = T0 - 3600_000L;
        Random old = new Random(4611);
        for (int b : new int[]{-28, -27, -25}) shoot(lane, eleven + Math.round((b + 2.5 * old.nextDouble() / 24) * DAY), b != -27, false);
        for (int d = 0; d < 10; d++) if (clear[d]) shoot(lane, eleven + Math.round((d + hour[d] / 2 / 24) * DAY), d % 2 == 0, true);
        return new Robot(lane);
    }
}
