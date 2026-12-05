package com.brandon.nightsky.processing;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Tonight's guide (3.6), for the home screen's cards: the planets up in the dark and where to look, the next big meteor
 * shower and how good its night will be (the Moon, the hours, how many), the Moon's places where the Sun is low and the
 * shadows long, and what Jupiter's moons do while Jupiter is up. Each in plain words.
 */
public final class NightGuide {
    private NightGuide() {}

    /** A planet counts as up this high (degrees) in a sky this dark (the Sun this far down, degrees). */
    public static final double PLANET_ALT = 8, SKY_SUN = -8;
    /** The night is looked at in steps this long. */
    static final long STEP_MS = 5 * 60_000L;
    /** The naked-eye planets ({@link Planets#NAMES}' first five). */
    static final int NAKED_EYE = 5;

    // ------------------------------------------------------------------------------------------------
    // the planets

    /** A planet tonight. */
    public static final class PlanetNight {
        /** Its index in {@link Planets#NAMES}, its name and brightness (V magnitude). */
        public int k;
        public String name = "";
        public double mag;
        /** The first and last moments it's up in a dark enough sky, and its highest then (Unix ms). */
        public long fromMs, toMs, highMs;
        /** How high it gets then, and where it is at those three moments (degrees, azimuth from north). */
        public double highAlt, highAz, fromAz, toAz;
        /** Up when the sky gets dark enough, and still up when it gets light. */
        public boolean atDusk, atDawn;
        /** "Jupiter: up all night, highest at 1:05 AM in the south. Brighter than any star." */
        public String line = "";
    }

    /**
     * The naked-eye planets up tonight (from now when the night is under way) at least 20 minutes in a dark enough sky
     * ({@link #SKY_SUN}) and at least {@link #PLANET_ALT} up, the brightest first.
     */
    public static List<PlanetNight> planets(Tonight t) {
        List<PlanetNight> out = new ArrayList<PlanetNight>();
        if (t == null || t.toMs <= t.fromMs) return out;
        double lat = t.latDeg * Astro.DEG, lon = t.lonDeg * Astro.DEG;
        long a = t.fromMs, b = t.toMs;
        double jdMid = Astro.jdTt(Astro.jdUtc((a + b) / 2));
        Planets.Seen[] seen = new Planets.Seen[NAKED_EYE];
        PlanetNight[] pn = new PlanetNight[NAKED_EYE];
        for (int k = 0; k < NAKED_EYE; k++) {
            seen[k] = Planets.seen(k, jdMid);
            pn[k] = new PlanetNight();
            pn[k].k = k;
            pn[k].name = Planets.NAMES[k];
            pn[k].mag = seen[k].mag;
            pn[k].highAlt = -90;
        }
        long firstDark = 0, lastDark = 0;
        double[] e = new double[3];
        for (long m = a; m <= b; m += STEP_MS) {
            double sun = Astro.altitude(Astro.sunEnu(m, lat, lon)) / Astro.DEG;
            if (sun > SKY_SUN) continue;
            if (firstDark == 0) firstDark = m;
            lastDark = m;
            double[] rot = Astro.j2000ToEnu(Astro.jdUtc(m), lat, lon);
            for (int k = 0; k < NAKED_EYE; k++) {
                double[] d = seen[k].dir;
                Rot.apply(rot, d[0], d[1], d[2], e);
                double alt = Astro.altitude(e) / Astro.DEG, az = Astro.azimuth(e) / Astro.DEG;
                if (alt < PLANET_ALT) continue;
                PlanetNight p = pn[k];
                if (p.fromMs == 0) {
                    p.fromMs = m;
                    p.fromAz = az;
                }
                p.toMs = m;
                p.toAz = az;
                if (alt > p.highAlt) {
                    p.highAlt = alt;
                    p.highAz = az;
                    p.highMs = m;
                }
            }
        }
        if (firstDark == 0) return out;
        for (PlanetNight p : pn) {
            if (p.fromMs == 0 || p.toMs - p.fromMs < 20 * 60_000L) continue;
            p.atDusk = p.fromMs <= firstDark + STEP_MS;
            p.atDawn = p.toMs >= lastDark - STEP_MS;
            p.line = planetLine(p, t.zone, t.darkNow && a <= firstDark + STEP_MS);
            out.add(p);
        }
        Collections.sort(out, new Comparator<PlanetNight>() {
            @Override
            public int compare(PlanetNight x, PlanetNight y) {
                return Double.compare(x.mag, y.mag);
            }
        });
        return out;
    }

    /** A planet's line; {@code now}: the night is under way (its first moment is now, not nightfall). */
    static String planetLine(PlanetNight p, TimeZone z, boolean now) {
        String when;
        boolean highInside = p.highMs > p.fromMs + STEP_MS && p.highMs < p.toMs - STEP_MS;
        String high = highInside ? String.format(Locale.US, ", highest at %s in the %s", clock(p.highMs, z), Probes.compass(p.highAz)) : "";
        if (p.atDusk && p.atDawn) {
            when = (now ? "up the rest of the night" : "up all night") + (highInside ? high : ", in the " + Probes.compass(p.highAz));
        } else if (p.atDusk) {
            when = String.format(Locale.US, "%s in the %s, until about %s when it gets low in the %s", now ? "up now" : "out after dark",
                    Probes.compass(p.fromAz), clock(p.toMs, z), Probes.compass(p.toAz));
        } else if (p.atDawn) {
            when = String.format(Locale.US, "up from about %s in the %s%s", clock(p.fromMs, z), Probes.compass(p.fromAz),
                    highInside ? high : ", climbing until dawn");
        } else {
            when = String.format(Locale.US, "up from about %s to %s, in the %s", clock(p.fromMs, z), clock(p.toMs, z), Probes.compass(p.highAz));
        }
        return p.name + ": " + when + ". " + looks(p.k, p.mag);
    }

    /** What a planet looks like to the eye tonight. */
    static String looks(int k, double mag) {
        switch (k) {
            case 0:
                return "Low in the twilight and hard to catch: the planet nearest the Sun.";
            case 1:
                return "The brightest thing in the sky after the Moon.";
            case 2:
                return mag <= -1 ? "Bright and orange-red." : mag <= 1 ? "An orange-red dot." : "A faint orange-red dot.";
            case 3:
                return "Brighter than any star; its four big moons show in the Jupiter camera.";
            default:
                return "A steady golden dot; its rings need a small telescope.";
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the next meteor shower

    /** A shower's best night ahead. */
    public static final class ShowerAhead {
        public MeteorShowers.Shower shower;
        /** When it peaks (Unix ms). */
        public long peakMs;
        /** The best night: its evening's date (yyyy-MM-dd), how many nights from tonight (0: tonight), its sky. */
        public String night = "";
        public int nights;
        public Tonight sky;
        /** The shower that night (when it's best, how many an hour). */
        public Tonight.ShowerNight best;
        /** "The Geminids: in 9 nights", "The Geminids: tonight!" */
        public String title = "";
        /** When, how many, the Moon, the camera. */
        public String line = "";
    }

    /** Showers this rich (a quiet year's ZHR) are looked ahead to. */
    static final double AHEAD_ZHR = 15;

    /**
     * The next rich meteor shower ({@link #AHEAD_ZHR}, not the fireball ones) whose best night here is within {@code days}
     * nights (tonight included), worked out for each night around its peak; null if none. {@code skyMag}: the site's sky
     * (NaN for a suburban one).
     */
    public static ShowerAhead nextShower(long nowMs, double latDeg, double lonDeg, TimeZone z, int days, double skyMag) {
        if (z == null) z = TimeZone.getDefault();
        double sol = MeteorShowers.solarLongitude(Astro.jdUtc(nowMs));
        String tonight = eveningOf(nowMs, z);
        ShowerAhead best = null;
        for (MeteorShowers.Shower sh : MeteorShowers.ALL) {
            if (sh.fireballs || sh.zhr < AHEAD_ZHR) continue;
            double dDays = MeteorShowers.wrap(sh.peak - sol) / 0.9856;
            if (dDays < -2 || dDays > days + 1) continue;
            long peak = Tonight.peakTime(sh, nowMs + Math.round(dDays * 86_400_000L));
            // the evenings either side of the peak, the one with the most to see wins
            String peakEvening = eveningOf(peak, z);
            ShowerAhead pick = null;
            for (String ev : new String[]{previousDay(peakEvening), peakEvening}) {
                int n = nightsBetween(tonight, ev);
                if (n < 0 || n > days) continue;
                long at = n == 0 ? nowMs : noonOf(ev, z);
                Tonight sky = Tonight.compute(latDeg, lonDeg, at, z, null, skyMag);
                Tonight.ShowerNight sn = null;
                for (Tonight.ShowerNight s : sky.showers) if (s.shower == sh) sn = s;
                if (sn == null) continue;
                if (pick == null || sn.eyeRate > pick.best.eyeRate) {
                    pick = new ShowerAhead();
                    pick.shower = sh;
                    pick.peakMs = peak;
                    pick.night = ev;
                    pick.nights = n;
                    pick.sky = sky;
                    pick.best = sn;
                }
            }
            if (pick == null) continue;
            if (best == null || pick.nights < best.nights || pick.nights == best.nights && sh.zhr > best.shower.zhr) best = pick;
        }
        if (best != null) words(best, z);
        return best;
    }

    static void words(ShowerAhead a, TimeZone z) {
        MeteorShowers.Shower sh = a.shower;
        a.title = "The " + sh.name + ": " + (a.nights == 0 ? "tonight!" : a.nights == 1 ? "tomorrow night" : "in " + a.nights + " nights");
        StringBuilder sb = new StringBuilder();
        sb.append(a.nights == 0 ? "Tonight is their best night" : "Their best night is " + nightWords(a.night, z));
        sb.append(": about ").append(Tonight.rate(a.best.eyeRate)).append(" an hour to the eye from here at best, around ")
                .append(clock(a.best.bestMs, z)).append(" (more from a dark place). ");
        sb.append(moonWords(a.sky, z));
        long every = Math.round(1 / Math.max(1e-6, a.best.cameraRate));
        if (a.best.cameraRate >= 1.5) sb.append(" The camera catches the brightest, roughly ").append(Tonight.rate(a.best.cameraRate)).append(" an hour.");
        else if (a.best.cameraRate >= 0.1) sb.append(" The camera catches the brightest, roughly ")
                .append(every <= 1 ? "one an hour." : "one every " + every + " hours.");
        if ("GEM".equals(sh.code)) sb.append(" The richest shower of the year, and its meteors are slow and bright.");
        else if ("PER".equals(sh.code)) sb.append(" The summer's favourite: fast, bright, often with glowing trails.");
        else if ("QUA".equals(sh.code)) sb.append(" Short and sharp: it's only strong for a few hours.");
        a.line = sb.toString();
    }

    /** The Moon on a night, for a meteor shower: when it's out of the way. */
    static String moonWords(Tonight t, TimeZone z) {
        int pct = (int) Math.round(t.moonIllum * 100);
        if (t.moonIllum < 0.05) return "No Moon: the sky is dark all night.";
        if (t.moonUpAtDusk && t.moonSetMs > 0) {
            return String.format(Locale.US, "The Moon (%d%% lit) sets at %s, and then the sky is dark.", pct, clock(t.moonSetMs, z));
        }
        if (!t.moonUpAtDusk && t.moonRiseMs > 0) {
            return String.format(Locale.US, "The Moon (%d%% lit) rises at %s%s.", pct, clock(t.moonRiseMs, z),
                    t.moonIllum >= 0.4 ? " and hides the fainter ones after that: watch before it" : "");
        }
        if (!t.moonUpAtDusk) return "No Moon in the dark hours: the sky is dark all night.";
        return String.format(Locale.US, "The Moon (%d%% lit) is up all night%s.", pct, t.moonIllum >= 0.4 ? " and hides the fainter ones" : "");
    }

    // ------------------------------------------------------------------------------------------------
    // a meteor night's plan

    /** Between a meteor night's sessions: time for the one before to be developed. */
    static final long METEOR_GAP_MS = 15 * 60_000L;

    /**
     * A whole meteor night (3.6), for the night plan: sessions with the Meteors preset, one after another from full
     * darkness (or moonset, when a Moon more than a third lit is up then and sets in the night) until the sky starts to
     * brighten, each at most {@link NightPlan#MAX_SESSION_SEC} long and stopping at its end time, so a late one doesn't run
     * into the next; each only if clear, trying until its end. Starts no sooner than 5 minutes from {@code nowMs}, on a
     * ten-minute mark. Empty when there's no darkness left tonight.
     */
    public static List<NightPlan.Item> meteorNight(Tonight t, long nowMs) {
        List<NightPlan.Item> out = new ArrayList<NightPlan.Item>();
        if (t == null) return out;
        long dusk = t.duskMs > 0 ? t.duskMs : t.darkNow ? t.fromMs : t.nauticalDuskMs;
        long dawn = t.dawnMs > 0 ? t.dawnMs : t.nauticalDawnMs;
        if (dusk <= 0 || dawn <= dusk) return out;
        long start = dusk;
        if (t.moonUpAtDusk && t.moonIllum > 1 / 3.0 && t.moonSetMs > dusk && t.moonSetMs < dawn - 3600_000L) start = t.moonSetMs;
        start = Math.max(start, nowMs + 5 * 60_000L);
        start = (start + 599_999L) / 600_000L * 600_000L;
        long end = dawn - 10 * 60_000L;
        long s = start;
        while (end - s >= 30 * 60_000L && out.size() < 8) {
            long len = Math.min(NightPlan.MAX_SESSION_SEC * 1000L, end - s);
            // the last one takes what's left when the rest would be a short one
            if (end - s - len < 45 * 60_000L + METEOR_GAP_MS && end - s <= NightPlan.MAX_SESSION_SEC * 1000L) len = end - s;
            NightPlan.Item it = new NightPlan.Item();
            it.trails = false;
            it.rule = NightPlan.Rule.CLOCK;
            it.clockMs = s;
            it.durationSec = (int) (len / 60_000L) * 60;
            it.endMs = s + it.durationSec * 1000L;
            it.onlyIfClear = true;
            it.giveUpMs = it.endMs - 20 * 60_000L;
            it.preset = Preset.METEORS;
            out.add(it);
            s = it.endMs + METEOR_GAP_MS;
            s = (s + 599_999L) / 600_000L * 600_000L;
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // the Moon's best places tonight

    /** The Moon tonight: when it's up in a dark enough sky, and its places along the shadow line. */
    public static final class MoonNight {
        /** The moment looked at (Unix ms): the Moon at its highest in a dark enough sky tonight; 0 if it isn't up then. */
        public long atMs;
        public MoonGeo.View view;
        /** The craters, mountains and valleys facing us with the Sun low there (long shadows), the most famous first. */
        public final List<MoonFeatures.Feature> best = new ArrayList<MoonFeatures.Feature>();
        /** "Best on the Moon tonight: ..." ("" when the Moon isn't up in the dark tonight). */
        public String line = "";
    }

    /** The Moon tonight ({@code t}'s night): its places at their best when it's highest in a dark enough sky. */
    public static MoonNight moon(Tonight t) {
        MoonNight mn = new MoonNight();
        if (t == null) return mn;
        double lat = t.latDeg * Astro.DEG, lon = t.lonDeg * Astro.DEG;
        double bestAlt = 10;
        for (long m = t.fromMs; m <= t.toMs; m += STEP_MS) {
            double sun = Astro.altitude(Astro.sunEnu(m, lat, lon)) / Astro.DEG;
            if (sun > SKY_SUN + 2) continue;
            double alt = Astro.altitude(Astro.moonEnu(m, lat, lon)) / Astro.DEG;
            if (alt > bestAlt) {
                bestAlt = alt;
                mn.atMs = m;
            }
        }
        if (mn.atMs == 0) return mn;
        MoonGeo.View v = MoonGeo.view(mn.atMs, t.latDeg, t.lonDeg);
        mn.view = v;
        for (MoonFeatures.Feature f : MoonFeatures.ALL) {
            if (f.kind == MoonFeatures.Kind.SEA || f.rank > 2) continue;
            double[] q = v.inPicture(f.lat, f.lon, 0, 0, 1, 0);
            double sun = v.sunAltAt(f.lat, f.lon);
            if (q[2] > 0.3 && sun > 0.5 && sun < MoonLook.LOW_SUN) mn.best.add(f);
        }
        Collections.sort(mn.best, new Comparator<MoonFeatures.Feature>() {
            @Override
            public int compare(MoonFeatures.Feature a, MoonFeatures.Feature b) {
                int c = Integer.compare(a.rank, b.rank);
                return c != 0 ? c : Double.compare(b.km, a.km);
            }
        });
        String when = clock(mn.atMs, t.zone);
        if (!mn.best.isEmpty()) {
            StringBuilder sb = new StringBuilder("Best tonight (the Moon highest around ").append(when)
                    .append("), where the Sun is low and the shadows long: ");
            int n = Math.min(4, mn.best.size());
            for (int k = 0; k < n; k++) sb.append(k == 0 ? "" : k == n - 1 ? " and " : ", ").append(MoonLook.named(mn.best.get(k)));
            mn.line = sb.append(".").toString();
        } else if (v.illum > 0.9) {
            mn.line = "Full Moon tonight (highest around " + when + "): no shadows, but the bright rays round Tycho, Copernicus and Kepler shine out.";
        } else {
            mn.line = "The Moon is highest around " + when + " tonight.";
        }
        return mn;
    }

    // ------------------------------------------------------------------------------------------------
    // Jupiter's moons tonight

    /**
     * What Jupiter's moons do tonight while Jupiter is up in a dark enough sky ({@link JupiterGeo#goodSky}): each
     * happening in words with its times, at most {@code max}; empty when Jupiter isn't up in the dark or nothing happens.
     */
    public static List<String> jupiter(Tonight t, int max) {
        List<String> out = new ArrayList<String>();
        if (t == null) return out;
        long from = 0, to = 0;
        for (long m = t.fromMs; m <= t.toMs; m += STEP_MS) {
            if (!JupiterGeo.goodSky(m, t.latDeg, t.lonDeg)) continue;
            if (from == 0) from = m;
            to = m;
        }
        if (from == 0 || to - from < 30 * 60_000L) return out;
        for (JupiterGeo.Event e : JupiterGeo.events(from, to)) {
            if (out.size() >= max) break;
            out.add(e.words(t.zone) + ".");
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // days and clocks

    static String clock(long ms, TimeZone z) {
        return Tonight.clock(ms, z);
    }

    /** The date (yyyy-MM-dd) of the evening a moment's night began: before 6 AM, the day before. */
    public static String eveningOf(long ms, TimeZone z) {
        Calendar c = Calendar.getInstance(z, Locale.US);
        c.setTimeInMillis(ms);
        if (c.get(Calendar.HOUR_OF_DAY) < 6) c.add(Calendar.DAY_OF_MONTH, -1);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Noon on a date (yyyy-MM-dd) in a zone (Unix ms). */
    public static long noonOf(String day, TimeZone z) {
        Calendar c = calendar(day, z);
        c.set(Calendar.HOUR_OF_DAY, 12);
        return c.getTimeInMillis();
    }

    /** A moment of the clock on a date (yyyy-MM-dd) in a zone (Unix ms). */
    public static long at(String day, int hour, int minute, TimeZone z) {
        Calendar c = calendar(day, z);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        return c.getTimeInMillis();
    }

    static Calendar calendar(String day, TimeZone z) {
        Calendar c = Calendar.getInstance(z, Locale.US);
        c.clear();
        String[] p = day.split("-");
        c.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]), 0, 0, 0);
        return c;
    }

    static String previousDay(String day) {
        Calendar c = calendar(day, TimeZone.getTimeZone("UTC"));
        c.add(Calendar.DAY_OF_MONTH, -1);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Whole days from one date (yyyy-MM-dd) to another (negative when it's before). */
    public static int nightsBetween(String a, String b) {
        TimeZone u = TimeZone.getTimeZone("UTC");
        return (int) Math.round((calendar(b, u).getTimeInMillis() - calendar(a, u).getTimeInMillis()) / 86_400_000.0);
    }

    /** "Sunday night, December 13 to 14". */
    public static String nightWords(String day, TimeZone z) {
        Calendar c = calendar(day, TimeZone.getTimeZone("UTC"));
        SimpleDateFormat f = new SimpleDateFormat("EEEE 'night', MMMM d", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String s = f.format(new Date(c.getTimeInMillis()));
        c.add(Calendar.DAY_OF_MONTH, 1);
        SimpleDateFormat d = new SimpleDateFormat(c.get(Calendar.DAY_OF_MONTH) == 1 ? "MMMM d" : "d", Locale.US);
        d.setTimeZone(TimeZone.getTimeZone("UTC"));
        return s + " to " + d.format(new Date(c.getTimeInMillis()));
    }
}
