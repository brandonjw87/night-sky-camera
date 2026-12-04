package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Chimes;
import com.brandon.nightsky.processing.MeteorLog;
import com.brandon.nightsky.processing.MeteorReel;
import com.brandon.nightsky.processing.MoonFeatures;
import com.brandon.nightsky.processing.NightGuide;
import com.brandon.nightsky.processing.NightPlan;
import com.brandon.nightsky.processing.PassAlert;
import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.Tonight;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Night Sky 3.6's guide, off the phone: the space station alerts (which passes are worth a buzz, the next one, when its
 * alert comes and what it says); tonight's planets, where and when; the next big meteor shower's best night (the
 * Geminids of 2026 from early December, and on their night), with the Moon that night; a whole meteor night's plan
 * (back to back, inside the dark, the Meteors preset); the Moon's places where the Sun is low tonight (along the
 * shadow line); Jupiter's moons' happenings while Jupiter is up; and the meteor highlights' layout.
 * <p>
 * Usage: GuideTest [work dir]
 */
public final class GuideTest {
    static int failed;
    static final double LAT = 40, LON = SimRunner.DEFAULT_LON;
    static final TimeZone ZONE = TimeZone.getTimeZone("America/New_York");

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) {
        alerts();
        planets();
        showers();
        meteorNight();
        moon();
        jupiter();
        reel();
        chimes(args.length > 0 ? new java.io.File(args[0]) : null);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    /** A moment by the New York clock. */
    static long ny(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(ZONE, Locale.US);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static SkyWindow.Pass pass(int norad, long start, double alt, double mag) {
        SkyWindow.Pass p = new SkyWindow.Pass();
        p.norad = norad;
        p.name = norad == 25544 ? "ISS" : norad == 48274 ? "Tiangong" : "HST";
        p.startMs = start;
        p.peakMs = start + 3 * 60_000L;
        p.endMs = start + 6 * 60_000L;
        p.startAzDeg = 265;
        p.peakAzDeg = 200;
        p.endAzDeg = 60;
        p.maxAltDeg = alt;
        p.mag = mag;
        return p;
    }

    // ------------------------------------------------------------------------------------------------

    static void alerts() {
        System.out.println("-- space station alerts");
        long now = ny(2026, 12, 4, 16, 0);
        SkyWindow.Pass iss = pass(25544, ny(2026, 12, 4, 18, 12), 54, -3.2);
        SkyWindow.Pass css = pass(48274, ny(2026, 12, 4, 17, 30), 31, -0.6);
        SkyWindow.Pass hubble = pass(20580, ny(2026, 12, 4, 17, 0), 70, 1.0);
        SkyWindow.Pass low = pass(25544, ny(2026, 12, 4, 16, 40), 15, -1.5);
        SkyWindow.Pass dim = pass(25544, ny(2026, 12, 5, 5, 10), 40, 0.6);
        List<SkyWindow.Pass> ps = new ArrayList<SkyWindow.Pass>();
        ps.add(low);
        ps.add(hubble);
        ps.add(css);
        ps.add(iss);
        ps.add(dim);
        check("only the crewed stations' high, bright passes are worth a buzz",
                PassAlert.worth(iss) && PassAlert.worth(css) && !PassAlert.worth(hubble) && !PassAlert.worth(low) && !PassAlert.worth(dim), "");
        SkyWindow.Pass n1 = PassAlert.next(ps, now, null), n2 = PassAlert.next(ps, now, PassAlert.key(css));
        check("the next alert: China's station first, then the ISS once that one's alerted", n1 == css && n2 == iss, "");
        check("its alert comes 5 minutes before", PassAlert.alertAt(iss, now) == iss.startMs - 5 * 60_000L, "");
        SkyWindow.Pass soon = pass(25544, now + 3 * 60_000L, 60, -3), gone = pass(25544, now + 20_000L, 60, -3);
        List<SkyWindow.Pass> s2 = new ArrayList<SkyWindow.Pass>();
        s2.add(gone);
        s2.add(soon);
        check("a pass 3 minutes away is alerted at once, one 20 s away is too late",
                PassAlert.next(s2, now, null) == soon && PassAlert.alertAt(soon, now) == now, "");
        String t5 = PassAlert.title(iss, iss.startMs - 5 * 60_000L), t0 = PassAlert.title(css, css.startMs);
        check("titles", t5.equals("The space station in 5 minutes!") && t0.equals("China's space station now!"), t5 + " / " + t0);
        String text = PassAlert.text(iss, ZONE);
        check("where to look", text.equals("Look west at 6:12 PM. It climbs to 54° (high) in the south and leaves in the north-east at 6:18 PM. "
                + "Brighter than any star."), text);
        SkyWindow.Pass now2 = pass(25544, now - 60_000L, 54, -3);
        List<SkyWindow.Pass> s3 = new ArrayList<SkyWindow.Pass>();
        s3.add(now2);
        s3.add(iss);
        check("the card's pass: the one up now first", PassAlert.upcoming(s3, now) == now2 && PassAlert.upcoming(ps, now) == css, "");
        String d1 = PassAlert.day(iss.startMs, now, ZONE), d2 = PassAlert.day(dim.startMs, now, ZONE),
                d3 = PassAlert.day(ny(2026, 12, 7, 18, 30), now, ZONE), d4 = PassAlert.day(ny(2026, 12, 5, 18, 30), ny(2026, 12, 4, 23, 50), ZONE);
        check("its day", d1.equals("tonight") && d2.equals("tomorrow morning") && d3.equals("Monday evening") && d4.equals("tomorrow evening"),
                d1 + " / " + d2 + " / " + d3 + " / " + d4);
        String card = PassAlert.card(iss, now, ZONE), up = PassAlert.card(now2, now, ZONE);
        check("the Tonight card's words", card.startsWith("The space station, tonight: look west at 6:12 PM. It climbs to 54°")
                && up.startsWith("The space station is up now! It climbs to 54° in the south"), card + " / " + up);
    }

    // ------------------------------------------------------------------------------------------------

    static void planets() {
        System.out.println("-- planets tonight");
        Tonight t = Tonight.compute(LAT, LON, ny(2026, 12, 4, 12, 0), ZONE, null, Double.NaN);
        List<NightGuide.PlanetNight> ps = NightGuide.planets(t);
        for (NightGuide.PlanetNight p : ps) System.out.println("    " + p.line);
        NightGuide.PlanetNight ven = find(ps, "Venus"), jup = find(ps, "Jupiter"), sat = find(ps, "Saturn"), mars = find(ps, "Mars");
        check("Venus, Jupiter, Mars and Saturn up, the brightest first", ven != null && jup != null && sat != null && mars != null
                && ps.get(0) == ven && ps.indexOf(jup) < ps.indexOf(mars), names(ps));
        // December 2026: Saturn in the evening (opposition was in October), Jupiter and Mars rising late (oppositions early
        // 2027), Venus a morning star (inferior conjunction in October)
        check("Saturn: out at dusk, gone by about 1 AM", sat != null && sat.atDusk && !sat.atDawn && (hour(sat.toMs) >= 23 || hour(sat.toMs) <= 2),
                sat != null ? sat.line : "");
        check("Jupiter: rises in the late evening in the east, highest before dawn in the south", jup != null && !jup.atDusk && jup.atDawn
                && hour(jup.fromMs) >= 21 && jup.fromAz > 40 && jup.fromAz < 120 && jup.highAz > 150 && jup.highAz < 210, jup != null ? jup.line : "");
        check("Venus: before dawn in the east", ven != null && ven.atDawn && !ven.atDusk && hour(ven.fromMs) >= 3 && hour(ven.fromMs) <= 6
                && ven.fromAz > 90 && ven.fromAz < 135, ven != null ? ven.line : "");
        check("the words", jup != null && jup.line.startsWith("Jupiter: up from about ") && jup.line.contains(" in the east, highest at ")
                && sat != null && sat.line.startsWith("Saturn: out after dark in the "), "");
        // the night under way: from now, the planets set already left out
        Tonight late = Tonight.compute(LAT, LON, ny(2026, 12, 5, 3, 0), ZONE, null, Double.NaN);
        List<NightGuide.PlanetNight> pl = NightGuide.planets(late);
        check("at 3 AM: Saturn gone, Jupiter up the rest of the night", find(pl, "Saturn") == null && find(pl, "Jupiter") != null
                && find(pl, "Jupiter").line.startsWith("Jupiter: up the rest of the night"), names(pl));
    }

    static NightGuide.PlanetNight find(List<NightGuide.PlanetNight> ps, String name) {
        for (NightGuide.PlanetNight p : ps) if (p.name.equals(name)) return p;
        return null;
    }

    static String names(List<NightGuide.PlanetNight> ps) {
        StringBuilder sb = new StringBuilder();
        for (NightGuide.PlanetNight p : ps) sb.append(sb.length() == 0 ? "" : ", ").append(p.name);
        return sb.toString();
    }

    static int hour(long ms) {
        Calendar c = Calendar.getInstance(ZONE, Locale.US);
        c.setTimeInMillis(ms);
        return c.get(Calendar.HOUR_OF_DAY);
    }

    // ------------------------------------------------------------------------------------------------

    static void showers() {
        System.out.println("-- the next meteor shower");
        NightGuide.ShowerAhead a = NightGuide.nextShower(ny(2026, 12, 4, 11, 26), LAT, LON, ZONE, 21, Double.NaN);
        if (a == null) {
            check("a shower ahead on December 4", false, "none");
            return;
        }
        System.out.println("    " + a.title + ": " + a.line);
        check("December 4: the Geminids, their best night December 13 to 14, 9 nights away", "GEM".equals(a.shower.code)
                && a.night.equals("2026-12-13") && a.nights == 9 && a.title.equals("The Geminids: in 9 nights"), a.night + ", " + a.nights);
        check("best in the small hours, dozens an hour, a thin Moon setting in the evening", hour(a.best.bestMs) >= 0 && hour(a.best.bestMs) <= 4
                && a.best.eyeRate > 30 && a.sky.moonIllum < 0.35 && a.sky.moonSetMs > 0 && hour(a.sky.moonSetMs) >= 19 && hour(a.sky.moonSetMs) <= 23,
                String.format(Locale.US, "best %s, %.0f an hour, Moon %.0f%%", Tonight.clock(a.best.bestMs, ZONE), a.best.eyeRate, a.sky.moonIllum * 100));
        check("the words", a.line.startsWith("Their best night is Sunday night, December 13 to 14: about ") && a.line.contains(" sets at ")
                && a.line.contains("The richest shower of the year"), "");
        NightGuide.ShowerAhead on = NightGuide.nextShower(ny(2026, 12, 13, 16, 0), LAT, LON, ZONE, 21, Double.NaN);
        check("on the night: tonight!", on != null && on.nights == 0 && on.title.equals("The Geminids: tonight!")
                && on.line.startsWith("Tonight is their best night: "), on != null ? on.title : "none");
        NightGuide.ShowerAhead aug = NightGuide.nextShower(ny(2026, 8, 3, 12, 0), LAT, LON, ZONE, 21, Double.NaN);
        check("early August: the Perseids next", aug != null && "PER".equals(aug.shower.code) && aug.night.startsWith("2026-08-1"),
                aug != null ? aug.title + " " + aug.night : "none");
        NightGuide.ShowerAhead none = NightGuide.nextShower(ny(2026, 3, 1, 12, 0), LAT, LON, ZONE, 21, Double.NaN);
        check("early March: no big shower in three weeks", none == null, none != null ? none.title : "");
        check("night words", NightGuide.nightWords("2026-12-31", ZONE).equals("Thursday night, December 31 to January 1")
                && NightGuide.nightsBetween("2026-12-04", "2026-12-13") == 9 && NightGuide.eveningOf(ny(2026, 12, 14, 2, 0), ZONE).equals("2026-12-13"), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void meteorNight() {
        System.out.println("-- a meteor night's plan");
        long now = ny(2026, 12, 13, 16, 0);
        Tonight t = Tonight.compute(LAT, LON, now, ZONE, null, Double.NaN);
        List<NightPlan.Item> items = NightGuide.meteorNight(t, now);
        long prevEnd = 0, total = 0;
        boolean ok = !items.isEmpty();
        for (NightPlan.Item it : items) {
            System.out.printf(Locale.US, "    %s to %s, %d min, gives up %s%n", Tonight.clock(it.clockMs, ZONE), Tonight.clock(it.endMs, ZONE),
                    it.durationSec / 60, Tonight.clock(it.giveUpMs, ZONE));
            ok &= it.rule == NightPlan.Rule.CLOCK && Preset.METEORS.equals(it.preset) && !it.trails && it.onlyIfClear
                    && it.durationSec <= NightPlan.MAX_SESSION_SEC && it.durationSec >= 30 * 60 && it.endMs == it.clockMs + it.durationSec * 1000L
                    && it.giveUpMs < it.endMs && it.clockMs >= prevEnd + 10 * 60_000L && it.clockMs % 600_000L == 0;
            prevEnd = it.endMs;
            total += it.durationSec;
        }
        check("back to back with time to develop between, the Meteors preset, each at most 2 hours", ok, items.size() + " sessions");
        check("each one called a meteor watch", !items.isEmpty() && items.get(0).what().equals("2-hour meteor watch"),
                items.isEmpty() ? "" : items.get(0).what());
        check("from full darkness (the thin Moon doesn't wait) until just before dawn", !items.isEmpty()
                && items.get(0).clockMs >= t.duskMs && items.get(0).clockMs - t.duskMs < 10 * 60_000L
                && prevEnd <= t.dawnMs && t.dawnMs - prevEnd < 90 * 60_000L && total > 9 * 3600,
                String.format(Locale.US, "dark %s to %s, %.1f h of sessions", Tonight.clock(t.duskMs, ZONE), Tonight.clock(t.dawnMs, ZONE), total / 3600.0));
        // planned at 2 AM: from 5 minutes on, until dawn
        long late = ny(2026, 12, 14, 2, 3);
        List<NightPlan.Item> l2 = NightGuide.meteorNight(Tonight.compute(LAT, LON, late, ZONE, null, Double.NaN), late);
        check("planned at 2:03 AM: the first at 2:10 AM", !l2.isEmpty() && l2.get(0).clockMs == ny(2026, 12, 14, 2, 10), l2.isEmpty() ? "none"
                : Tonight.clock(l2.get(0).clockMs, ZONE));
        // a bright Moon up at dusk: the first waits for moonset (a waxing gibbous Moon, three days after first quarter:
        // December 20, 2026, setting after midnight)
        long gib = ny(2026, 12, 20, 15, 0);
        Tonight tg = Tonight.compute(LAT, LON, gib, ZONE, null, Double.NaN);
        List<NightPlan.Item> l3 = NightGuide.meteorNight(tg, gib);
        boolean waits = tg.moonUpAtDusk && tg.moonIllum > 1 / 3.0 && tg.moonSetMs > 0 && !l3.isEmpty() && l3.get(0).clockMs >= tg.moonSetMs;
        check("a bright Moon up at dusk: it starts after moonset", waits, String.format(Locale.US, "Moon %.0f%%, sets %s, first %s",
                tg.moonIllum * 100, tg.moonSetMs > 0 ? Tonight.clock(tg.moonSetMs, ZONE) : "-", l3.isEmpty() ? "-" : Tonight.clock(l3.get(0).clockMs, ZONE)));
        // after dawn: nothing
        long day = ny(2026, 12, 14, 6, 50);
        check("planned after dawn: nothing tonight", NightGuide.meteorNight(Tonight.compute(LAT, LON, day, ZONE, null, Double.NaN), day).isEmpty()
                || NightGuide.meteorNight(Tonight.compute(LAT, LON, day, ZONE, null, Double.NaN), day).get(0).clockMs > ny(2026, 12, 14, 12, 0), "");
    }

    // ------------------------------------------------------------------------------------------------

    static void moon() {
        System.out.println("-- the Moon's best places tonight");
        // first quarter on December 17, 2026: the morning shadow line near the middle of the disk
        Tonight t = Tonight.compute(LAT, LON, ny(2026, 12, 17, 12, 0), ZONE, null, Double.NaN);
        NightGuide.MoonNight m = NightGuide.moon(t);
        System.out.println("    " + m.line);
        boolean near = !m.best.isEmpty();
        double term = m.view != null ? -m.view.colong : 0;
        for (MoonFeatures.Feature f : m.best) {
            double d = Math.abs(wrap(f.lon - term));
            near &= d < 25;
        }
        check("first quarter: its places close to the shadow line", near && m.atMs > 0, String.format(Locale.US, "colongitude %.1f, %d places",
                m.view != null ? m.view.colong : Double.NaN, m.best.size()));
        check("the words", m.line.startsWith("Best tonight (the Moon highest around ") && m.line.contains("shadows long: "), "");
        // full Moon (December 23/24, 2026): no shadows
        NightGuide.MoonNight full = NightGuide.moon(Tonight.compute(LAT, LON, ny(2026, 12, 23, 12, 0), ZONE, null, Double.NaN));
        System.out.println("    " + full.line);
        check("full Moon: the rays", full.line.startsWith("Full Moon tonight") || full.best.size() <= 3, full.line);
    }

    static double wrap(double d) {
        d = ((d + 180) % 360 + 360) % 360 - 180;
        return d;
    }

    // ------------------------------------------------------------------------------------------------

    static void jupiter() {
        System.out.println("-- Jupiter's moons tonight");
        int nights = 0, events = 0;
        boolean inside = true;
        for (int d = 1; d <= 14; d++) {
            Tonight t = Tonight.compute(LAT, LON, ny(2026, 12, d, 12, 0), ZONE, null, Double.NaN);
            List<String> ev = NightGuide.jupiter(t, 4);
            if (!ev.isEmpty()) nights++;
            events += ev.size();
            for (String e : ev) inside &= e.endsWith(".") && (e.contains(" Io") || e.startsWith("Io") || e.contains("Europa") || e.contains("Ganymede")
                    || e.contains("Callisto"));
            if (d == 7) for (String e : ev) System.out.println("    Dec 7: " + e);
        }
        check("in two weeks of December 2026 most nights have something", nights >= 7 && events >= 10 && inside, nights + " nights, " + events + " happenings");
        // a night Jupiter isn't up in the dark (June 2026: near the Sun): nothing
        List<String> june = NightGuide.jupiter(Tonight.compute(LAT, LON, ny(2026, 6, 25, 12, 0), ZONE, null, Double.NaN), 4);
        check("late June 2026 (Jupiter behind the Sun): nothing", june.isEmpty(), june.toString());
    }

    // ------------------------------------------------------------------------------------------------

    /** Sky Hunt's sounds: short, never clipped, each the notes it should be, the biggest thing earned choosing it. */
    static void chimes(java.io.File out) {
        System.out.println("-- Sky Hunt's sounds");
        String[] names = {"catch", "new card", "mission", "badge", "rank"};
        boolean ok = true;
        for (int k = 0; k < 5; k++) {
            short[] s = Chimes.sound(k);
            int peak = 0;
            for (short v : s) peak = Math.max(peak, Math.abs(v));
            double sec = s.length / (double) Chimes.RATE;
            boolean good = sec > 0.2 && sec < 2.0 && peak > 12000 && peak < 32000 && Math.abs(s[s.length - 1]) < 50;
            ok &= good;
            System.out.printf(Locale.US, "    %-8s %.2f s, peak %d%s%n", names[k], sec, peak, good ? "" : "  WRONG");
            if (out != null) {
                try {
                    out.mkdirs();
                    wav(s, new java.io.File(out, "hunt-" + names[k].replace(' ', '-') + ".wav"));
                } catch (java.io.IOException e) {
                    System.out.println("    (not written: " + e + ")");
                }
            }
        }
        check("five sounds, each under 2 seconds, loud and never clipped, no click at the end", ok, "");
        // the catch's first note is E6 (1318.5 Hz): its strength there against a semitone either side
        short[] c = Chimes.sound(Chimes.CATCH);
        int n = (int) (0.08 * Chimes.RATE);
        double e6 = goertzel(c, n, Chimes.hz(19)), lo = goertzel(c, n, Chimes.hz(18)), hi = goertzel(c, n, Chimes.hz(20));
        check("the catch starts on E6", e6 > 3 * lo && e6 > 3 * hi, String.format(Locale.US, "%.0f against %.0f and %.0f", e6, lo, hi));
        SkyHunt.Outcome o = new SkyHunt.Outcome();
        int again = Chimes.forCatch(o);
        o.fresh = true;
        int fresh = Chimes.forCatch(o);
        o.rankUp = "Star Spotter";
        int rank = Chimes.forCatch(o);
        check("a catch again chimes, a new card plays its chord, a new rank the fanfare", again == Chimes.CATCH && fresh == Chimes.NEW_CARD
                && rank == Chimes.RANK, "");
    }

    /** The strength of one frequency in the first n samples. */
    static double goertzel(short[] s, int n, double f) {
        double w = 2 * Math.PI * f / Chimes.RATE, k = 2 * Math.cos(w), a = 0, b = 0;
        for (int i = 0; i < n && i < s.length; i++) {
            double v = s[i] + k * a - b;
            b = a;
            a = v;
        }
        return Math.sqrt(a * a + b * b - k * a * b);
    }

    static void wav(short[] s, java.io.File f) throws java.io.IOException {
        java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(f)));
        try {
            int data = s.length * 2;
            o.writeBytes("RIFF");
            o.writeInt(Integer.reverseBytes(36 + data));
            o.writeBytes("WAVEfmt ");
            o.writeInt(Integer.reverseBytes(16));
            o.writeShort(Short.reverseBytes((short) 1));
            o.writeShort(Short.reverseBytes((short) 1));
            o.writeInt(Integer.reverseBytes(Chimes.RATE));
            o.writeInt(Integer.reverseBytes(Chimes.RATE * 2));
            o.writeShort(Short.reverseBytes((short) 2));
            o.writeShort(Short.reverseBytes((short) 16));
            o.writeBytes("data");
            o.writeInt(Integer.reverseBytes(data));
            for (short v : s) o.writeShort(Short.reverseBytes(v));
        } finally {
            o.close();
        }
    }

    static MeteorLog.Meteor meteor(int unit, double x0, double y0, double x1, double y1, double mag, long ms, boolean kept) {
        MeteorLog.Meteor m = new MeteorLog.Meteor();
        m.unit = unit;
        m.x0 = (float) x0;
        m.y0 = (float) y0;
        m.x1 = (float) x1;
        m.y1 = (float) y1;
        m.mag = mag;
        m.fromMs = ms;
        m.toMs = ms + 10_000;
        m.kept = kept;
        return m;
    }

    static void reel() {
        System.out.println("-- meteor highlights' layout");
        long t0 = ny(2026, 12, 14, 1, 0);
        List<MeteorLog.Meteor> ms = new ArrayList<MeteorLog.Meteor>();
        java.util.Random r = new java.util.Random(3);
        for (int k = 0; k < 15; k++) {
            double x = 200 + r.nextInt(3600), y = 200 + r.nextInt(2600), len = 60 + r.nextInt(500), a = r.nextDouble() * Math.PI;
            ms.add(meteor(k, x, y, x + len * Math.cos(a), y + len * Math.sin(a), -3 + 0.4 * k, t0 + (15 - k) * 60_000L, true));
        }
        ms.add(meteor(20, 100, 100, 300, 300, -5, t0, false));
        MeteorLog.Meteor faint = meteor(21, 500, 500, 700, 600, 2, t0, true);
        faint.faint = true;
        ms.add(faint);
        // the photo: the stack's crop from (40, 30), binned 2
        MeteorReel.Place place = new MeteorReel.Place() {
            @Override
            public double[] at(double x, double y) {
                return new double[]{(x - 40) / 2, (y - 30) / 2};
            }
        };
        MeteorReel.Layout l = MeteorReel.layout(ms, place, 2020, 1520);
        boolean ok = l != null && l.tiles.size() == MeteorReel.MAX && l.cols == 4 && l.rows == 3;
        double last = 0;
        boolean bright = true, inside = true;
        if (l != null) {
            for (MeteorReel.Tile t : l.tiles) {
                ok &= t.m.fromMs >= last && t.m.kept && !t.m.faint;
                last = t.m.fromMs;
                // the 12 brightest of the 15 kept: magnitudes -3 to +1.4
                bright &= t.m.mag <= -3 + 0.4 * 11 + 1e-9;
                inside &= t.cx - t.side / 2 >= -1e-9 && t.cy - t.side / 2 >= -1e-9 && t.cx + t.side / 2 <= 2020 + 1e-9 && t.cy + t.side / 2 <= 1520 + 1e-9
                        && t.side >= 128 && t.side >= Math.hypot(t.x1 - t.x0, t.y1 - t.y0);
            }
        }
        check("the 12 brightest kept meteors, in time order, 4 across", ok && bright, l == null ? "none" : l.tiles.size() + " tiles, " + l.cols + " columns");
        check("each tile's square on the photo, the whole trail in it", inside, "");
        List<MeteorLog.Meteor> two = new ArrayList<MeteorLog.Meteor>(ms.subList(0, 2));
        MeteorReel.Layout l2 = MeteorReel.layout(two, place, 2020, 1520);
        check("two meteors: 2 across, one row", l2 != null && l2.cols == 2 && l2.rows == 1 && l2.tiles.get(0).px > 0, "");
        MeteorReel.Layout l5 = MeteorReel.layout(new ArrayList<MeteorLog.Meteor>(ms.subList(0, 5)), place, 2020, 1520);
        check("five: the second row of 3 across centred", l5 != null && l5.cols == 3 && l5.tiles.get(3).px > l5.tiles.get(0).px,
                l5 != null ? l5.tiles.get(3).px + " vs " + l5.tiles.get(0).px : "");
        List<MeteorLog.Meteor> none = new ArrayList<MeteorLog.Meteor>();
        none.add(ms.get(15));
        none.add(faint);
        check("only meteors taken out of the photo or seen faint: no picture", MeteorReel.layout(none, place, 2020, 1520) == null, "");
        check("brightness words", MeteorReel.brightness(-7).startsWith("a fireball") && MeteorReel.brightness(-2).equals("as bright as Jupiter")
                && MeteorReel.brightness(1.5).equals("as bright as a bright star"), "");
        // the summary: mixed, all of one shower, all sporadic
        com.brandon.nightsky.processing.MeteorShowers.Shower gem = com.brandon.nightsky.processing.MeteorShowers.byCode("GEM");
        List<MeteorReel.Tile> mixed = new ArrayList<MeteorReel.Tile>(l5 != null ? l5.tiles : new ArrayList<MeteorReel.Tile>());
        for (int k = 0; k < mixed.size(); k++) {
            mixed.get(k).m.shower = k < 3 ? gem : null;
            mixed.get(k).m.attributed = true;
        }
        String wMixed = MeteorReel.summary(mixed, ZONE);
        for (MeteorReel.Tile t : mixed) t.m.shower = gem;
        String wGem = MeteorReel.summary(mixed, ZONE);
        List<MeteorReel.Tile> pair = new ArrayList<MeteorReel.Tile>(mixed.subList(0, 2));
        for (MeteorReel.Tile t : pair) t.m.shower = null;
        String wSpo = MeteorReel.summary(pair, ZONE);
        System.out.println("    " + wMixed + " / " + wGem + " / " + wSpo);
        check("the summary: mixed, all Geminids, both sporadic", wMixed.startsWith("5 meteors: 3 Geminids and 2 sporadic ones. The brightest at ")
                && wGem.startsWith("5 meteors, all Geminids. ") && wSpo.startsWith("2 meteors, both sporadic. "), "");
        check("its title", MeteorReel.title(ny(2026, 12, 14, 1, 30), ZONE).equals("Meteors of the night of December 13")
                && MeteorReel.title(ny(2026, 12, 13, 21, 0), ZONE).equals("Meteors of the night of December 13"), "");
        Astro.jdUtc(0L);
    }
}
