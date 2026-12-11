package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.GpsClock;
import com.brandon.nightsky.processing.InView;
import com.brandon.nightsky.processing.LineUp;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SatCatalog;
import com.brandon.nightsky.processing.SatSky;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.StarFacts;
import com.brandon.nightsky.processing.WorldFacts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sky tab's sums (3.5), off the phone: each star's own facts from the catalogue (what kind of star, how hot, how wide
 * and how bright next to the Sun, how far it would reach in the Sun's place) checked against famous stars; the planets',
 * the Moon's and a satellite's facts; the phone's clock checked against GPS time; a satellite's height, speed and the
 * moment it flies into the Earth's shadow; and what's in view: the planets, constellations and stars on a screen pointed
 * at them. Then (3.12) lining up on one bright light: a phone whose compass is 6° off and whose tilt is 2° off, one tap
 * on where Jupiter truly is, and every label must land within 0.3° of its thing; a tap far from anything bright changes
 * nothing.
 * <p>
 * Usage: SkyTabTest [work dir]
 */
public final class SkyTabTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        starFacts(stars);
        worldFacts();
        gpsClock();
        satellite();
        inView(stars);
        lineUp(stars);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    static int star(BrightStars st, String name) {
        for (int i = 0; i < st.n; i++) if (name.equals(st.name[i])) return i;
        return -1;
    }

    /** A famous star's facts within the ranges astronomers give (wide: the catalogue's distances and dust left out). */
    static void famous(BrightStars st, String name, String kind, double rLo, double rHi, double lLo, double lHi) {
        int i = star(st, name);
        if (i < 0) {
            check(name + " in the catalogue", false, "");
            return;
        }
        StarFacts f = StarFacts.of(st, i);
        check(String.format(Locale.US, "%s: %s, %s wide, %s bright", name, kind, rLo + "-" + rHi, lLo + "-" + lHi),
                f.kind.startsWith(kind) && f.radiusSun >= rLo && f.radiusSun <= rHi && f.lumSun >= lLo && f.lumSun <= lHi,
                String.format(Locale.US, "%s (%s): %.0f K, R %.2f, L %.3g; \"%s\"", f.kind, st.spect[i], f.kelvin, f.radiusSun, f.lumSun, f.line()));
    }

    static void starFacts(BrightStars st) {
        System.out.println("== a star's own facts");
        double bcSun = StarFacts.bolometric(StarFacts.SUN_K);
        check("the Sun's bolometric correction is -0.07 (Torres 2010)", Math.abs(bcSun + 0.07) < 0.03, String.format(Locale.US, "%.3f", bcSun));
        check("a hot star's is far larger (most of its light is ultraviolet)", StarFacts.bolometric(30000) < -2.5,
                String.format(Locale.US, "30,000 K: %.2f; 3,500 K: %.2f", StarFacts.bolometric(30000), StarFacts.bolometric(3500)));
        // the spectral types read
        String[][] types = {{"M1-2Ia", "M", "1.0", "1"}, {"K1.5III", "K", "1.5", "3"}, {"G2V", "G", "2.0", "5"}, {"B8Ia", "B", "8.0", "1"},
                {"F7Ib", "F", "7.0", "1"}, {"kA2hA5mA7V", "A", "2.0", "5"}, {"gK0", "K", "0.0", "3"}, {"M1.5Iab", "M", "1.5", "1"},
                {"A0IV", "A", "0.0", "4"}, {"K0III-IV", "K", "0.0", "3"}, {"B2IV-V", "B", "2.0", "4"}, {"F5II", "F", "5.0", "2"}};
        int read = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] t : types) {
            StarFacts f = StarFacts.of(1, 10, 0, t[0]);
            boolean ok = String.valueOf(f.letter).equals(t[1]) && Math.abs(f.subclass - Double.parseDouble(t[2])) < 1e-9
                    && f.lumClass == Integer.parseInt(t[3]);
            if (ok) read++;
            else bad.append(t[0]).append(" -> ").append(f.letter).append(f.subclass).append(" class ").append(f.lumClass).append("; ");
        }
        check("spectral types read: class, subclass, giant or dwarf", read == types.length, read + " of " + types.length + " " + bad);
        check("a white dwarf known as one", StarFacts.of(8, 25, 0, "DA2").lumClass == StarFacts.WHITE_DWARF, "");
        // famous stars against what astronomers measure (radius and luminosity in Suns)
        famous(st, "Betelgeuse", "a red supergiant", 400, 1100, 30000, 200000);
        famous(st, "Antares", "a red supergiant", 350, 1000, 20000, 150000);
        famous(st, "Rigel", "a blue-white supergiant", 45, 110, 50000, 250000);
        famous(st, "Sirius", "a white star", 1.4, 2.2, 18, 35);
        famous(st, "Vega", "a white star", 1.9, 3.2, 30, 75);
        famous(st, "Rigil Kentaurus", "a yellow star like the Sun", 0.9, 1.6, 0.9, 2.5);
        famous(st, "Arcturus", "an orange giant", 17, 32, 110, 260);
        famous(st, "Aldebaran", "an orange giant", 32, 60, 250, 650);
        famous(st, "Polaris", "a yellow-white supergiant", 25, 60, 900, 3500);
        famous(st, "Procyon", "a yellow-white star", 1.6, 2.6, 5, 10);
        int i = star(st, "Betelgeuse");
        StarFacts b = StarFacts.of(st, i);
        String line = b.line();
        check("Betelgeuse's card: how wide and bright, how far it would reach, how hot", line.contains("times as wide as the Sun")
                && (line.contains("swallow Mars") || line.contains("asteroid belt") || line.contains("swallow Jupiter")) && line.contains("°F"), line);
        check("without its kind, for a card that says it first", b.details().startsWith("About ") && b.details().endsWith(line.substring(line.indexOf(", about ") + 8))
                && b.kindShort().equals("a red supergiant"), b.details());
        StarFacts dwarf = StarFacts.of(11.13, 4.24, 3000, "M5.5Ve");
        check("a kind's own words kept: a red dwarf", dwarf.kindShort().equals("a red dwarf") && dwarf.details().startsWith("The most common kind of star there is. "),
                dwarf.details());
        StarFacts sun = StarFacts.of(-0.01, 4.37, 5800, "G2V");
        check("a Sun-like star says so", sun.line().startsWith("A yellow star like the Sun, about the Sun's size")
                && sun.reachWords().isEmpty(), sun.line());
        // every star in the catalogue: sane facts, or none
        int withFacts = 0, absurd = 0, kinds = 0;
        String worst = "";
        for (int k = 0; k < st.n; k++) {
            StarFacts f = StarFacts.of(st, k);
            if (!f.kind.isEmpty()) kinds++;
            if (Double.isNaN(f.radiusSun)) continue;
            withFacts++;
            if (Double.isInfinite(f.radiusSun) || f.radiusSun <= 0.005 || f.radiusSun > 3000 || f.lumSun > 3e6 || f.lumSun <= 0) {
                absurd++;
                worst = st.label(k) + " " + st.spect[k] + String.format(Locale.US, " R %.3g L %.3g", f.radiusSun, f.lumSun);
            }
            String l = f.line();
            if (l.contains("NaN") || l.contains("Infinity")) {
                absurd++;
                worst = l;
            }
        }
        check("every star with a distance gets sane facts (none wider than 3,000 Suns or brighter than 3 million)", absurd == 0 && withFacts > 8000,
                withFacts + " of " + st.n + " stars, " + kinds + " with a kind" + (absurd > 0 ? "; " + absurd + " absurd, e.g. " + worst : ""));
        check("2 significant figures, thousands separated", StarFacts.round2(534.4).equals("530") && StarFacts.round2(51234).equals("51,000")
                && StarFacts.round2(1.83).equals("1.8") && StarFacts.round2(2.0).equals("2"), StarFacts.round2(534.4) + " " + StarFacts.round2(51234)
                + " " + StarFacts.round2(1.83) + " " + StarFacts.round2(2.0));
    }

    static void worldFacts() {
        System.out.println("== the worlds' facts");
        String jup = WorldFacts.planet(3), mars = WorldFacts.planet(2), venus = WorldFacts.planet(1);
        check("Jupiter: 11 Earths wide, its moons, its day and year", jup.contains("11 times as wide as the Earth") && jup.contains("90 moons")
                && jup.contains("9 hours 56 minutes") && jup.contains("12 of our years"), jup);
        check("Mars: half as wide, a day like ours", mars.contains("53% as wide") && mars.contains("24 hours 40 minutes") && mars.contains("687 of our days"), mars);
        check("Venus: a day longer than its year", venus.contains("117 of our days") && venus.contains("225 of our days"), venus);
        String moon = WorldFacts.moon(363_500);
        check("the Moon's distance tonight, in km and miles", moon.startsWith("Tonight it's 364,000 km (226,000 miles) away, near its closest"), moon);
        String iss = WorldFacts.satellite(420, 7.66);
        check("a space station's height, speed and time round the Earth", iss.equals(
                "420 km (260 miles) up, flying 7.7 km (4.8 miles) every second: once round the Earth every 93 minutes."), iss);
    }

    static void gpsClock() {
        System.out.println("== the phone's clock against GPS time");
        GpsClock g = new GpsClock();
        long wall = 1_796_000_000_000L, el = 5_000_000_000_000L;
        // the phone's clock 0.4 s behind: each fix's GPS time 400 ms ahead of the phone's clock at its moment, handed
        // over 0.1 to 0.9 s after it was taken
        for (int k = 0; k < 2; k++) {
            long fixEl = el + k * 1_000_000_000L, wallAtFix = wall + k * 1000L;
            g.add(wallAtFix + 400, fixEl, wallAtFix + 300, fixEl + 300_000_000L);
        }
        check("not used before three fixes", !g.known() && g.offsetMs() == 0, g.readings() + " readings");
        long[] delays = {100, 900, 450, 700, 250};
        for (int k = 0; k < delays.length; k++) {
            long fixEl = el + (k + 2) * 1_000_000_000L, nowEl = fixEl + delays[k] * 1_000_000L;
            long wallAtFix = wall + (k + 2) * 1000L;
            g.add(wallAtFix + 400, fixEl, wallAtFix + delays[k], nowEl);
        }
        check("0.4 s behind, whatever the delivery delays", g.known() && Math.abs(g.offsetMs() - 400) <= 1, g.offsetMs() + " ms: " + g.words());
        check("in words: slow, and the window keeps GPS time", g.words().equals("the phone's clock is 0.4 s slow: the window keeps GPS time"), g.words());
        check("a fix ten minutes off isn't believed", !g.add(wall + 600_000, el, wall, el), "");
        g.add(wall + 5400, el + 9_000_000_000L, wall + 400, el + 9_000_000_000L); // one wild reading, 5 s off
        check("one wild reading doesn't move the median", Math.abs(g.offsetMs() - 400) <= 1, g.offsetMs() + " ms");
        GpsClock right = new GpsClock();
        for (int k = 0; k < 4; k++) right.add(wall + k * 1000 + 12, el + k * 1_000_000_000L, wall + k * 1000, el + k * 1_000_000_000L);
        check("a phone whose clock is right says so", right.words().startsWith("the phone's clock matches GPS time"), right.words());
        GpsClock fast = new GpsClock();
        for (int k = 0; k < 3; k++) fast.add(wall + k * 1000 - 2300, el + k * 1_000_000_000L, wall + k * 1000, el + k * 1_000_000_000L);
        check("and one that's fast", fast.words().equals("the phone's clock is 2.3 s fast: the window keeps GPS time"), fast.words());
        check("its short words for the top", fast.shortWords().equals("clock 2.3 s fast, fixed") && right.shortWords().equals("clock right to 0.05 s"),
                fast.shortWords() + " / " + right.shortWords());
        // fixes stamped when they were handed over: late by the handing over, so only a gross error is put right
        GpsClock late = new GpsClock(true);
        for (int k = 0; k < 3; k++) late.add(wall + k * 1000 + 100, el + k * 1_000_000_000L + 300_000_000L, wall + k * 1000 + 300, el + k * 1_000_000_000L + 300_000_000L);
        check("a rough clock a fraction of a second off is left alone", late.known() && late.offsetMs() == 0 && late.measuredMs() == -200
                && late.words().equals("the phone's clock is within a second of GPS time"), late.measuredMs() + " ms measured: " + late.words());
        GpsClock lateSlow = new GpsClock(true);
        for (int k = 0; k < 3; k++) lateSlow.add(wall + k * 1000 + 3000, el + k * 1_000_000_000L, wall + k * 1000, el + k * 1_000_000_000L);
        check("but put right when it's seconds off", lateSlow.offsetMs() == 3000 && lateSlow.shortWords().equals("clock 3 s slow, fixed"),
                lateSlow.offsetMs() + " ms: " + lateSlow.shortWords());
    }

    static void satellite() {
        System.out.println("== a satellite's height, speed and the Earth's shadow");
        double lat = 38.8951, lon = -77.0364;
        long from = 1795669200000L; // 26 November 2026, midnight in Washington
        SatCatalog cat = new SatCatalog();
        cat.add(WindowTest.ISS_TLE, "stations", Astro.jdUtc(from));
        List<SkyWindow.Pass> ps = SkyWindow.stationPasses(cat.all(), lat, lon, from, 24 * 40);
        check("a pass to try", !ps.isEmpty(), ps.size() + " passes");
        if (ps.isEmpty()) return;
        SkyWindow.Pass p = ps.get(0);
        long mid = (p.startMs + p.endMs) / 2;
        List<SkyWindow.Item> up = SkyWindow.satellites(cat.all(), lat, lon, 0.05, mid);
        SkyWindow.Item iss = up.isEmpty() ? null : up.get(0);
        check("the station listed mid-pass with its height and speed", iss != null && iss.heightKm > 370 && iss.heightKm < 450
                && iss.speedKmS > 7.55 && iss.speedKmS < 7.75, iss == null ? "not up" : String.format(Locale.US, "%.0f km up, %.2f km/s, %.0f km away: %s",
                iss.heightKm, iss.speedKmS, iss.km, WorldFacts.satellite(iss.heightKm, iss.speedKmS)));
        // find the moment it flies into the shadow along the pass (or after), a second at a time
        SatCatalog.Sat s = cat.all().get(0);
        SatSky.Site site = new SatSky.Site(lat * Astro.DEG, lon * Astro.DEG, 0.05);
        SatSky.Look a = new SatSky.Look();
        long t = p.startMs;
        int k = SkyWindow.shadowIn(s, lat, lon, 0.05, t, 3600);
        boolean before = SatSky.look(s.orbit, s.stdMag, site.moment(Astro.jdUtc(t + (k - 1) * 1000L)), a) && a.sunlit;
        boolean after = SatSky.look(s.orbit, s.stdMag, site.moment(Astro.jdUtc(t + k * 1000L)), a) && !a.sunlit;
        check("the moment it flies into the Earth's shadow, to the second", k > 0 && before && after, k + " s after the pass starts ("
                + SkyWindow.clock(t + k * 1000L, TimeZone.getTimeZone("America/New_York")) + ")");
        check("in the shadow already: 0", SkyWindow.shadowIn(s, lat, lon, 0.05, t + k * 1000L, 60) == 0, "");
    }

    /** A screen of 1080 x 2400 pixels with a 60° tall view, its middle on an east-north-up direction, the sky's up up. */
    static SkyWindow.View view(double[] e) {
        double[] z = norm(e), up = {0, 0, 1}, x = norm(cross(z, up)), y = cross(z, x);
        double[] m = {x[0], y[0], z[0], x[1], y[1], z[1], x[2], y[2], z[2]};
        return new SkyWindow.View(1080, 2400, 1200 / Math.tan(Math.toRadians(30)), m);
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] norm(double[] v) {
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }

    static void inView(BrightStars stars) {
        System.out.println("== what's in view");
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        double lat = 39.0, lon = -77.0;
        // early December 2026, an hour on when Jupiter is well up after dark
        long t = MoonshotTest.utc(2026, 12, 3, 3, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, t, lat, lon, false);
        for (int k = 0; k < 48 && !(s.dark() && s.find("Jupiter").altDeg > 25); k++) {
            t += 3600_000L;
            s = SkyWindow.sky(cat, t, lat, lon, false);
        }
        SkyWindow.Item jup = s.find("Jupiter");
        double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(t), lat * Astro.DEG, lon * Astro.DEG);
        InView v = InView.of(view(SkyWindow.enuAt(jup, t, t, t, toEnu, lat * Astro.DEG, lon * Astro.DEG)), s.items, cat, 5.0, toEnu, t, t, t, lat, lon, false);
        System.out.println("    pointed at Jupiter: " + v.summary() + "; constellations " + v.constellations + " " + v.conStars + "; the middle in " + v.middle);
        check("pointed at Jupiter: Jupiter listed first among the worlds", !v.worlds.isEmpty() && v.worlds.get(0) == jup, v.worlds.size() + " worlds");
        check("the middle's constellation listed first, with the most bright stars on the screen", !v.middle.isEmpty() && !v.constellations.isEmpty()
                && v.constellations.get(0).equals(v.middle), v.middle + " / " + v.constellations);
        check("dozens of stars, brightest first", v.stars.length > 20 && stars.vmag[v.stars[0]] <= stars.vmag[v.stars[v.stars.length - 1]], v.stars.length + " stars");
        check("the summary says what's there", v.summary().contains(v.worlds.size() == 1 ? "1 planet" : v.worlds.size() + " planets")
                && v.summary().contains("constellation") && v.summary().contains("stars"), v.summary());
        // Orion, if it's up then; else the brightest named star that is
        SkyWindow.Item ori = null;
        for (SkyWindow.Item it : s.items) if (it.kind == SkyWindow.Kind.STAR && "Betelgeuse".equals(it.name) && it.altDeg > 15) ori = it;
        if (ori != null) {
            InView o = InView.of(view(SkyWindow.enuAt(ori, t, t, t, toEnu, lat * Astro.DEG, lon * Astro.DEG)), s.items, cat, 5.0, toEnu, t, t, t, lat, lon, false);
            int rigel = star(stars, "Rigel"), betel = star(stars, "Betelgeuse");
            boolean both = false, b2 = false;
            for (int i : o.stars) {
                if (i == rigel) both = true;
                if (i == betel) b2 = true;
            }
            System.out.println("    pointed at Betelgeuse: " + o.summary() + "; " + o.constellations + " " + o.conStars);
            check("pointed at Betelgeuse: Orion the constellation with most bright stars on the screen", !o.constellations.isEmpty()
                    && o.constellations.get(0).equals("Ori"), o.constellations.isEmpty() ? "none" : o.constellations.get(0));
            check("Betelgeuse and Rigel both among the stars", both && b2, o.named + " named stars");
        } else {
            System.out.println("    (Orion isn't up then: not tried)");
        }
        // pointed at the ground: the sky under it, marked below the horizon
        double[] down = {0.3, 0.2, -0.93};
        InView g = InView.of(view(down), s.items, cat, 5.0, toEnu, t, t, t, lat, lon, false);
        boolean allBelow = true;
        for (SkyWindow.Item it : g.worlds) allBelow &= g.below(it);
        for (SkyWindow.Item it : g.deep) allBelow &= g.below(it);
        check("pointed at the ground: what's there is below the horizon, and most of the screen is", g.belowShare > 0.8 && allBelow,
                String.format(Locale.US, "%.0f%% below; %s", 100 * g.belowShare, g.summary()));
    }

    /**
     * Line up on one bright light (3.12). The true frame: a 1080 x 2400 screen pointed near Jupiter on the night of its
     * opposition (11 PM on 10 Feb 2027 at 40°N 75°W), held straight and then rolled 8°. The phone's idea of it: 6° off in
     * the compass and 2° off in tilt. One tap on Jupiter's true pixel must bring every label (the Moon, planets, bright
     * named stars on the screen) within 0.3° of where its thing truly is.
     */
    static void lineUp(BrightStars stars) {
        System.out.println("== lining up on one bright light (3.12)");
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        double lat = 40, lon = -75;
        long t = MoonshotTest.utc(2027, 2, 11, 4, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, t, lat, lon, false);
        SkyWindow.Item jup = s.find("Jupiter");
        check("Jupiter is a bright light to line up on, high in the dark", jup != null && LineUp.bright(jup) && jup.altDeg > 40 && s.dark(),
                jup == null ? "none" : String.format(Locale.US, "%.0f° up", jup.altDeg));
        if (jup == null) return;
        // the screen's middle 8° below and 5° west of Jupiter, so it's off the middle
        double alt = Math.toRadians(jup.altDeg - 8), az = Math.toRadians(jup.azDeg - 5);
        double[] aim = {Math.cos(alt) * Math.sin(az), Math.cos(alt) * Math.cos(az), Math.sin(alt)};
        for (double roll : new double[]{0, 8}) {
            double[] truth = Rot.mul(view(aim).viewToEnu, turnZ(roll));
            // the compass 6° off (about the vertical), the tilt 2° off (about the screen's sideways axis)
            double[] wrong = Rot.mul(Rot.mul(turnZ(6), truth), turnX(2));
            SkyWindow.View tv = new SkyWindow.View(1080, 2400, view(aim).f, truth), wv = new SkyWindow.View(1080, 2400, view(aim).f, wrong);
            double before = worst(s, tv, wv);
            double[] px = new double[2];
            boolean on = tv.project(jup.enu, px);
            double[] tap = wv.enuAt(px[0], px[1]);
            SkyWindow.Item got = LineUp.nearest(s.items, tap);
            LineUp.Turn turn = got == null ? null : LineUp.correction(wrong, tap, got.enu);
            double after = Double.NaN;
            if (turn != null) after = worst(s, tv, new SkyWindow.View(1080, 2400, tv.f, Rot.mul(turn.R, wrong)));
            check(String.format(Locale.US, "rolled %.0f°: a tap on Jupiter's true pixel takes Jupiter, and every label lands within 0.3°", roll),
                    on && got == jup && turn != null && after <= 0.3, String.format(Locale.US, "labels %.1f° off before, %.4f° after; the compass %.1f° off, "
                            + "the tilt %.1f°", before, after, turn == null ? Double.NaN : turn.headingDeg, turn == null ? Double.NaN : turn.tiltDeg));
            // the shortest turn from the tap to Jupiter would fix Jupiter but roll the rest round it
            double[] ax = cross(tap, jup.enu);
            double ang = Astro.sep(tap, jup.enu);
            double[] k = norm(ax);
            double c = Math.cos(ang), sn = Math.sin(ang), v = 1 - c;
            double[] shortest = {c + k[0] * k[0] * v, k[0] * k[1] * v - k[2] * sn, k[0] * k[2] * v + k[1] * sn,
                    k[1] * k[0] * v + k[2] * sn, c + k[1] * k[1] * v, k[1] * k[2] * v - k[0] * sn,
                    k[2] * k[0] * v - k[1] * sn, k[2] * k[1] * v + k[0] * sn, c + k[2] * k[2] * v};
            System.out.println(String.format(Locale.US, "    (the shortest turn instead would leave labels %.2f° off)",
                    worst(s, tv, new SkyWindow.View(1080, 2400, tv.f, Rot.mul(shortest, wrong)))));
        }
        // a tap where nothing bright is within 15°: nothing taken, nothing changed
        double[] empty = null;
        for (int i = 0; i < 2000 && empty == null; i++) {
            double a2 = Math.toRadians(10 + (i * 37) % 70), z2 = Math.toRadians((i * 53) % 360);
            double[] d = {Math.cos(a2) * Math.sin(z2), Math.cos(a2) * Math.cos(z2), Math.sin(a2)};
            double near = 180;
            for (SkyWindow.Item it : s.items) if (LineUp.bright(it)) near = Math.min(near, Astro.sep(d, it.enu) / Astro.DEG);
            if (near > 15.5) empty = d;
        }
        check("a tap more than 15° from anything bright takes nothing (so nothing changes)", empty != null && LineUp.nearest(s.items, empty) == null,
                empty == null ? "no empty patch found" : "");
        // held still, a fix lasts 5 minutes by the gyro's assumed drift; turning the phone uses it up faster
        check("held still, it holds 4 minutes, not 6; 4 minutes and three turns round, not", LineUp.holds(4 * 60_000L, 0) && !LineUp.holds(6 * 60_000L, 0)
                && !LineUp.holds(4 * 60_000L, 3 * 360), "");
    }

    /** The farthest any bright label on the screen is from its thing (degrees): the phone's frame against the true one. */
    static double worst(SkyWindow.Sky s, SkyWindow.View truth, SkyWindow.View phone) {
        double w = 0;
        double[] p = new double[2];
        for (SkyWindow.Item it : s.items) {
            if (!LineUp.bright(it) && it.kind != SkyWindow.Kind.STAR) continue;
            if (it.enu == null || !truth.project(it.enu, p) || p[0] < 0 || p[0] > truth.width || p[1] < 0 || p[1] > truth.height) continue;
            // where the phone draws its label, and the true sky behind that pixel
            if (!phone.project(it.enu, p)) {
                w = 180;
                continue;
            }
            w = Math.max(w, Astro.sep(truth.enuAt(p[0], p[1]), it.enu) / Astro.DEG);
        }
        return w;
    }

    /** A turn of {@code deg} about the z axis (anticlockwise), row-major: on the left, about the vertical; on the right, the screen's roll. */
    static double[] turnZ(double deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
    }

    /** A turn of {@code deg} about the screen's sideways (x) axis, on the right of a frame: a tilt. */
    static double[] turnX(double deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        return new double[]{1, 0, 0, 0, c, -s, 0, s, c};
    }

    @SuppressWarnings("unused")
    static List<String> names(List<SkyWindow.Item> l) {
        List<String> o = new ArrayList<String>();
        for (SkyWindow.Item it : l) o.add(it.name);
        return o;
    }
}
