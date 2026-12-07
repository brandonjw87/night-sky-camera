package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Meteor Watch (3.10): on a meteor shower's night you lie back and watch, and each time a meteor flies you swipe the
 * Sky Window along it, the way it went. The window names its shower ("Geminid! It flew out of Gemini at 35 km/s: a
 * crumb of asteroid 3200 Phaethon"), keeps the tally, and at the end works out how many a perfect sky would have shown
 * you, the way the International Meteor Organization's (IMO's) observers do.
 * <p>
 * This is the sums, in plain Java. A swipe's ends become two directions on the sky ({@link #swipe}). It belongs to a
 * shower ({@link #attribute}) when its line, run backwards from where it began, passes within the radiant's size: the
 * IMO's 14° across for a meteor 15° from the radiant, growing to 23° for one 70° away or more (a remembered path is
 * rough, the more so far out); and when that shower's meteors would outnumber the lone (sporadic) ones that line up as
 * well by chance. Only the way it flew counts: a swipe that fits only backwards asks "Did it fly the other way?".
 * <p>
 * The rates (Koschack and Rendtel 1990): a shower of zenithal hourly rate ZHR with its radiant h up shows you
 * HR = ZHR sin h / (F r^(6.5 - LM)) an hour ({@link #hourlyRate}), where LM is the faintest star you can see, r how
 * fast the shower's numbers grow toward fainter meteors, and F = 1/(1 - k) for a share k of the sky behind cloud.
 * Turned round, your own count N in T hours of looking gives your ZHR = N F r^(6.5 - LM) / (T sin h), give or take
 * ZHR/√N: for each quarter hour as the IMO counts ({@link #blocks}) and for the whole night ({@link #night}). The
 * darkness LM comes from a sky reading made here in the last three hours ({@link #lmFromReadings}), or from the stars
 * you count inside Orion's box ({@link #lmFromOrion}), or a guess: a city, a suburb, the country.
 */
public final class MeteorWatch {
    private MeteorWatch() {}

    // ------------------------------------------------------------------------------------------------
    // numbers

    /** A swipe shorter than this (dp) is a tap, not a meteor. */
    public static final float MIN_SWIPE_DP = 40;
    /** The IMO's counting periods: quarter hours of the clock (ms). */
    public static final long BLOCK_MS = 15 * 60_000L;
    /** A quarter hour's ZHR needs at least this long looking (ms) ... */
    public static final long MIN_LOOK_MS = 5 * 60_000L;
    /** ... and its radiant at least this high (degrees): lower down the correction is too big to trust. */
    public static final double MIN_RADIANT_DEG = 20;
    /** How fast the lone meteors' numbers grow toward fainter ones (the IMO's population index for sporadics). */
    public static final double SPORADIC_R = 3.0;
    /** The IMO's radiant sizes: for a meteor this far from the radiant (degrees), how far its line may pass from it. */
    static final double[] SIZE_AT = {15, 30, 50, 70}, SIZE = {7, 8.5, 10, 11.5};
    /** The darkness guessed without a count (the faintest stars you'd see): a city, a suburb, the country. */
    public static final double CITY = 4.0, SUBURB = 5.0, COUNTRY = 6.2;
    /** The darkness taken while nothing better is known: a suburb's. */
    public static final double DEFAULT_LM = SUBURB;
    /** A sky reading counts for a watch this long after it was made (ms), made this near (degrees). */
    public static final long READING_MS = 3 * 3600_000L;
    static final double READING_DEG = 0.1;
    /** A long press this soon after a swipe makes that meteor a fireball (ms). */
    public static final long FIREBALL_MS = 60_000L;
    /** A fireball is brighter than Venus: put in the meteor log as this magnitude. */
    public static final double FIREBALL_MAG = -4.5;
    /** Starlight dimmed by the air (magnitudes for each thickness of air above you; a typical clear suburban night). */
    static final double EXTINCTION = 0.25;
    /** Orion's box is counted from this high (degrees): lower, the air dims it too much. */
    public static final double ORION_MIN_ALT = 20;

    /** What each shower's meteors are crumbs of (the IMO's parent bodies), by code. */
    static final String[][] PARENTS = {
            {"QUA", "asteroid 2003 EH1, maybe a worn-out comet"}, {"LYR", "Comet Thatcher"}, {"ETA", "Halley's Comet"},
            {"ELY", "Comet IRAS-Araki-Alcock"}, {"JBO", "Comet Pons-Winnecke"}, {"PPU", "Comet Grigg-Skjellerup"},
            {"CAP", "Comet 169P/NEAT"}, {"SDA", "Comet Machholz"}, {"PER", "Comet Swift-Tuttle"}, {"AUR", "Comet Kiess"},
            {"DRA", "Comet Giacobini-Zinner"}, {"STA", "Comet Encke"}, {"NTA", "Comet Encke"}, {"ORI", "Halley's Comet"},
            {"LEO", "Comet Tempel-Tuttle"}, {"PHO", "Comet Blanpain"}, {"GEM", "asteroid 3200 Phaethon"}, {"URS", "Comet Tuttle"},
    };

    /** What a shower's meteors are crumbs of ("" if nobody knows yet). */
    public static String parent(String code) {
        for (String[] p : PARENTS) if (p[0].equals(code)) return p[1];
        return "";
    }

    // ------------------------------------------------------------------------------------------------
    // the rates

    /** The clouds' factor F = 1/(1 - k) for a share k of the sky hidden (k held to 0 .. 0.9). */
    public static double cloudFactor(double k) {
        double c = Double.isNaN(k) ? 0 : Math.max(0, Math.min(0.9, k));
        return 1 / (1 - c);
    }

    /**
     * How many of a shower's meteors you'd see an hour (the IMO's HR): ZHR sin h / (F r^(6.5 - LM)); none while its
     * radiant is below the horizon.
     *
     * @param zhr           its zenithal hourly rate then
     * @param radiantAltDeg its radiant's height (degrees)
     * @param r             its population index
     * @param lm            the faintest stars you can see (magnitude)
     * @param k             the share of the sky behind cloud (0 to 1)
     */
    public static double hourlyRate(double zhr, double radiantAltDeg, double r, double lm, double k) {
        if (!(zhr > 0) || !(radiantAltDeg > 0)) return 0;
        return zhr * Math.sin(radiantAltDeg * Astro.DEG) / (cloudFactor(k) * Math.pow(r, 6.5 - lm));
    }

    /** How many lone (sporadic) meteors you'd see an hour: ten under a perfect sky, fewer under yours. */
    public static double sporadicRate(double lm, double k) {
        return MeteorShowers.SPORADIC_RATE / (cloudFactor(k) * Math.pow(SPORADIC_R, 6.5 - lm));
    }

    /** Your ZHR from {@code n} meteors in {@code hours} of looking (NaN without the looking, or with the radiant down). */
    public static double zhr(int n, double hours, double radiantAltDeg, double r, double lm, double k) {
        if (!(hours > 0) || !(radiantAltDeg > 0)) return Double.NaN;
        return n * cloudFactor(k) * Math.pow(r, 6.5 - lm) / (hours * Math.sin(radiantAltDeg * Astro.DEG));
    }

    /** Straight up at a moment and place (J2000 unit vector). */
    public static double[] zenith(long utcMs, double latDeg, double lonDeg) {
        double[] jt = Rot.transpose(Astro.j2000ToEnu(Astro.jdUtc(utcMs), latDeg * Astro.DEG, lonDeg * Astro.DEG));
        double[] z = new double[3];
        Rot.apply(jt, 0, 0, 1, z);
        return z;
    }

    /** A shower's radiant as seen from the place at a moment (J2000, a little nearer the zenith than listed). */
    public static double[] radiant(MeteorShowers.Shower s, long utcMs, double latDeg, double lonDeg) {
        double jd = Astro.jdUtc(utcMs);
        return MeteorShowers.apparentRadiant(s.radiant(MeteorShowers.solarLongitude(jd)), zenith(utcMs, latDeg, lonDeg), s.speed);
    }

    /** How high a shower's radiant is (degrees). */
    public static double radiantAltDeg(MeteorShowers.Shower s, long utcMs, double latDeg, double lonDeg) {
        double[] z = zenith(utcMs, latDeg, lonDeg);
        double jd = Astro.jdUtc(utcMs);
        double[] rad = MeteorShowers.apparentRadiant(s.radiant(MeteorShowers.solarLongitude(jd)), z, s.speed);
        return 90 - Astro.sep(rad, z) / Astro.DEG;
    }

    /** A shower's radiant must climb at least this high (degrees) at some hour for a watch from the place. */
    static final double MIN_HIGHEST_DEG = 15;

    /**
     * The showers worth a watch now from latitude {@code latDeg}: the active ones big enough to tell about on their own,
     * whose radiant climbs at least 15° up there, busiest first (from the first day of a shower: a few come days before
     * its peak).
     */
    public static List<MeteorShowers.Shower> watchable(long utcMs, double latDeg) {
        double jd = Astro.jdUtc(utcMs), lon = MeteorShowers.solarLongitude(jd);
        List<MeteorShowers.Shower> out = new ArrayList<MeteorShowers.Shower>();
        for (MeteorShowers.Shower s : MeteorShowers.active(jd)) {
            double dec = Astro.raDec(s.radiant(lon))[1] / Astro.DEG;
            if (s.major() && 90 - Math.abs(latDeg - dec) >= MIN_HIGHEST_DEG) out.add(s);
        }
        return out;
    }

    /** What to expect from a shower now. */
    public static final class Expect {
        public MeteorShowers.Shower shower;
        /** Its ZHR now, its radiant's height (degrees), the meteors an hour from your sky, how fast they cross (degrees a second). */
        public double zhr, radiantAltDeg, perHour, degPerSec;
    }

    /** What the showers worth a watch would show you now from a sky this dark and this cloudy. */
    public static List<Expect> expect(long utcMs, double latDeg, double lonDeg, double lm, double k) {
        double lon = MeteorShowers.solarLongitude(Astro.jdUtc(utcMs));
        List<Expect> out = new ArrayList<Expect>();
        for (MeteorShowers.Shower s : watchable(utcMs, latDeg)) {
            Expect e = new Expect();
            e.shower = s;
            e.zhr = s.zhr(lon);
            e.radiantAltDeg = radiantAltDeg(s, utcMs, latDeg, lonDeg);
            e.perHour = hourlyRate(e.zhr, e.radiantAltDeg, s.r, lm, k);
            e.degPerSec = typicalSpeed(s);
            out.add(e);
        }
        return out;
    }

    /** How fast a shower's meteors cross the sky (degrees a second): a typical one, 45° from the radiant and 45° up. */
    public static double typicalSpeed(MeteorShowers.Shower s) {
        return MeteorShowers.angularSpeed(s.speed, 45, 45);
    }

    /** "Geminids cross about 10° a second here: slow ones, easy to follow." */
    public static String speedWords(MeteorShowers.Shower s) {
        double w = typicalSpeed(s);
        String kind = w < 12.5 ? "slow ones, easy to follow" : w < 16.5 ? "middling fast" : "fast ones: quick, look!";
        return String.format(Locale.US, "%s cross about %d° a second: %s.", plural(s.member), Math.round(w), kind);
    }

    /**
     * When a shower's radiant, low now, has climbed to {@code altDeg} with the sky dark (the Sun 12° down): the first
     * ten minutes of the next twelve hours it is; 0 if it's that high already, or never in that time.
     */
    public static long climbs(MeteorShowers.Shower s, long fromMs, double latDeg, double lonDeg, double altDeg) {
        if (radiantAltDeg(s, fromMs, latDeg, lonDeg) >= altDeg) return 0;
        for (long t = fromMs + 600_000L; t <= fromMs + 12 * 3600_000L; t += 600_000L) {
            if (radiantAltDeg(s, t, latDeg, lonDeg) < altDeg) continue;
            double sun = Astro.altitude(Astro.sunEnu(t, latDeg * Astro.DEG, lonDeg * Astro.DEG)) / Astro.DEG;
            if (sun < -12) return t;
        }
        return 0;
    }

    // ------------------------------------------------------------------------------------------------
    // a swipe, and which shower it came from

    /** A swipe on the window, put on the sky. */
    public static final class Swipe {
        /** When (UTC ms), and its ends on the screen (px): where it began, where it ended. */
        public final long utcMs;
        public final float x0, y0, x1, y1;
        /** Its ends on the sky (J2000 unit vectors), and straight up there and then. */
        public final double[] a, b, zenith;

        Swipe(long utcMs, float x0, float y0, float x1, float y1, double[] a, double[] b, double[] zenith) {
            this.utcMs = utcMs;
            this.x0 = x0;
            this.y0 = y0;
            this.x1 = x1;
            this.y1 = y1;
            this.a = a;
            this.b = b;
            this.zenith = zenith;
        }

        /** Its length on the sky (degrees). */
        public double lengthDeg() {
            return Astro.sep(a, b) / Astro.DEG;
        }
    }

    /**
     * A swipe from (x0, y0) to (x1, y1) on the window as drawn ({@code v}), at {@code utcMs} from the place: each end's
     * east-north-up direction ({@link SkyWindow.View#enuAt}) turned back into the stars' J2000 frame for that moment.
     */
    public static Swipe swipe(SkyWindow.View v, float x0, float y0, float x1, float y1, long utcMs, double latDeg, double lonDeg) {
        double[] jt = Rot.transpose(Astro.j2000ToEnu(Astro.jdUtc(utcMs), latDeg * Astro.DEG, lonDeg * Astro.DEG));
        double[] a = new double[3], b = new double[3], z = new double[3];
        double[] ea = v.enuAt(x0, y0), eb = v.enuAt(x1, y1);
        Rot.apply(jt, ea[0], ea[1], ea[2], a);
        Rot.apply(jt, eb[0], eb[1], eb[2], b);
        Rot.apply(jt, 0, 0, 1, z);
        return new Swipe(utcMs, x0, y0, x1, y1, a, b, z);
    }

    /**
     * How far a meteor's line may pass from its radiant and still be counted (degrees): half the IMO's radiant size for
     * a meteor that far from the radiant (14° across at 15° or nearer, 17° at 30°, 20° at 50°, 23° at 70° or more).
     */
    public static double radiantSize(double distanceDeg) {
        if (!(distanceDeg > SIZE_AT[0])) return SIZE[0];
        for (int i = 1; i < SIZE_AT.length; i++) {
            if (distanceDeg <= SIZE_AT[i]) {
                double t = (distanceDeg - SIZE_AT[i - 1]) / (SIZE_AT[i] - SIZE_AT[i - 1]);
                return SIZE[i - 1] + t * (SIZE[i] - SIZE[i - 1]);
            }
        }
        return SIZE[SIZE.length - 1];
    }

    /** What a swipe was: one of a shower's meteors, a lone one, or one that fits a shower only flying the other way. */
    public static final class Verdict {
        /** The shower it's counted for (null: a lone, sporadic meteor). */
        public MeteorShowers.Shower shower;
        /** With no shower: the one it would belong to had it flown the other way (null: none), to ask about. */
        public MeteorShowers.Shower other;
        /** How far from the radiant it began and how far its line passes from it (degrees), and the shower's odds. */
        public double distance = Double.NaN, offset = Double.NaN, odds;
        /** The radiant as seen (J2000), with a shower. */
        public double[] radiant;
        /** Flying the other way: how far from that radiant it would have begun (degrees), and the radiant. */
        public double otherDistance = Double.NaN;
        public double[] otherRadiant;
    }

    /**
     * Which shower a swipe's meteor came from, flying from {@code a} to {@code b}. Of the showers active then whose
     * radiant (as seen from the place) lies behind where it began, within the IMO's radiant size for that distance, the
     * one whose meteors most outnumber the lone ones lining up as well by chance: a shower's meteors you'd see an hour
     * (its ZHR, its radiant's height, the darkness) against the sporadics' times the chance that one flies out of the
     * radiant's circle (the swipe's way is known, so half what it is for a camera's streak). The same for the other way,
     * kept apart: that one is only asked about.
     *
     * @param zenith straight up (J2000), or null to take the radiants as listed and all as high as can be
     * @param lm     the faintest stars seen (NaN: a suburb's)
     */
    public static Verdict attribute(double[] a, double[] b, double jdUtc, double[] zenith, double lm) {
        Verdict out = new Verdict();
        if (Double.isNaN(lm)) lm = DEFAULT_LM;
        double lon = MeteorShowers.solarLongitude(jdUtc);
        double len = Astro.sep(a, b);
        double[] n = cross(a, b);
        if (len < 1e-6 || !normalize(n)) return out;
        double lone = sporadicRate(lm, 0);
        double bestOn = 0, bestBack = 0;
        for (MeteorShowers.Shower s : MeteorShowers.ALL) {
            if (!s.active(lon)) continue;
            double[] rad = s.radiant(lon);
            double h = Math.PI / 2;
            if (zenith != null) {
                rad = MeteorShowers.apparentRadiant(rad, zenith, s.speed);
                h = Math.PI / 2 - Astro.sep(rad, zenith);
            }
            // the shower's meteors you'd see an hour: none from a radiant below the horizon (but for a few grazing ones)
            double rate = s.zhr(lon) * Math.sin(Math.max(0, h + 2 * Astro.DEG)) / Math.pow(s.r, 6.5 - lm);
            if (rate <= 0) continue;
            double rn = dot(rad, n);
            double off = Math.asin(Math.min(1, Math.abs(rn)));
            // where the radiant falls along the swipe's great circle: behind where it began (< 0), or past where it ended
            double[] p = {rad[0] - rn * n[0], rad[1] - rn * n[1], rad[2] - rn * n[2]};
            if (!normalize(p)) continue;
            double along = Math.atan2(dot(cross(a, p), n), dot(a, p));
            if (along >= 0 && along <= len) continue; // across its own radiant: no meteor does that
            boolean back = along > len;
            double dist = Astro.sep(rad, back ? b : a);
            if (dist > MeteorShowers.MAX_DISTANCE * Astro.DEG) continue;
            double tol = radiantSize(dist / Astro.DEG) * Astro.DEG;
            if (off > tol) continue;
            // the chance a lone meteor starting here flies out of the radiant's circle too: its way within that either side
            double chance = Math.asin(Math.min(1, Math.sin(tol) / Math.max(1e-9, Math.sin(dist)))) / Math.PI;
            double odds = rate * MeteorShowers.MEMBER_SHARE / (lone * Math.max(1e-3, chance));
            if (!back && odds > bestOn) {
                bestOn = odds;
                out.odds = odds;
                out.offset = off / Astro.DEG;
                out.distance = dist / Astro.DEG;
                out.radiant = rad;
                out.shower = odds > 1 ? s : null;
            } else if (back && odds > bestBack) {
                bestBack = odds;
                out.otherDistance = dist / Astro.DEG;
                out.otherRadiant = rad;
                out.other = odds > 1 ? s : null;
            }
        }
        if (out.shower != null) {
            out.other = null;
            out.otherRadiant = null;
            out.otherDistance = Double.NaN;
        } else {
            out.radiant = null;
            if (out.other == null) {
                out.otherRadiant = null;
                out.otherDistance = Double.NaN;
            }
        }
        return out;
    }

    /** {@link #attribute(double[], double[], double, double[], double)} for a swipe. */
    public static Verdict attribute(Swipe s, double lm) {
        return attribute(s.a, s.b, Astro.jdUtc(s.utcMs), s.zenith, lm);
    }

    // ------------------------------------------------------------------------------------------------
    // what to say

    /** "Geminid! It flew out of Gemini at 35 km/s: a crumb of asteroid 3200 Phaethon." */
    public static String words(MeteorShowers.Shower s, double[] radiant) {
        String con = radiant != null ? BrightStars.constellation(Constellations.at(radiant)) : "";
        String from = parent(s.code);
        return s.member + "! It flew out of " + (con.isEmpty() ? "its radiant" : con) + " at " + Math.round(s.speed) + " km/s"
                + (from.isEmpty() ? ": nobody knows yet which comet dropped it." : ": a crumb of " + from + ".");
    }

    /** A meteor from no shower. */
    public static final String LONE = "A lone one: sporadic. It came from no shower, a speck of dust on its own path round the Sun.";
    /** The question when only the other way fits a shower. */
    public static final String OTHER_WAY = "Did it fly the other way?";
    /** A long press after a swipe. */
    public static final String FIREBALL = "Fireball! Brighter than Venus: the brightest kind of meteor.";

    /** "a city sky", "a suburban sky", "a dark country sky" for the faintest stars seen. */
    public static String skyWords(double lm) {
        return lm < 4.5 ? "a city sky" : lm < 5.6 ? "a suburban sky" : "a dark country sky";
    }

    static String plural(String member) {
        return member.endsWith("s") ? member : member + "s";
    }

    // ------------------------------------------------------------------------------------------------
    // how dark: a sky reading, Orion's box, or a guess

    /** Orion's box: Betelgeuse, Bellatrix, Rigel and Saiph, going round (J2000 right ascension and declination, degrees). */
    public static final String[] ORION_NAMES = {"Betelgeuse", "Bellatrix", "Rigel", "Saiph"};
    public static final double[][] ORION_BOX = {{88.79292, 7.40694}, {81.28292, 6.34972}, {78.63458, -8.20167}, {86.93917, -9.66972}};
    /**
     * How many stars the app's catalogue (stars.csv, the Yale Bright Star Catalogue) has inside Orion's box, its four
     * corners not counted, down to each magnitude. (Close pairs the eye sees as one, like Alnitak's, change it by two at
     * most: under a tenth of a magnitude.)
     */
    public static final double[] ORION_MAG = {2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0, 5.5, 6.0, 6.5};
    public static final int[] ORION_COUNT = {1, 3, 4, 5, 7, 10, 22, 31, 46, 70};

    /**
     * The faintest stars you can see, from how many you counted inside Orion's box (its corners not counted): the
     * magnitude where the catalogue's count reaches yours, between its steps. 70 or more: 6.5, the catalogue's end.
     */
    public static double lmFromOrion(int n) {
        if (n <= 0) return ORION_MAG[0] - 0.5;
        if (n <= ORION_COUNT[0]) return ORION_MAG[0];
        for (int i = 1; i < ORION_COUNT.length; i++) {
            if (n <= ORION_COUNT[i]) {
                double t = (n - ORION_COUNT[i - 1]) / (double) (ORION_COUNT[i] - ORION_COUNT[i - 1]);
                return ORION_MAG[i - 1] + t * (ORION_MAG[i] - ORION_MAG[i - 1]);
            }
        }
        return ORION_MAG[ORION_MAG.length - 1];
    }

    /** How many stars inside the box a sky showing stars to {@code lm} has (the table, between its steps). */
    public static double orionCount(double lm) {
        if (!(lm > ORION_MAG[0])) return ORION_COUNT[0];
        for (int i = 1; i < ORION_MAG.length; i++) {
            if (lm <= ORION_MAG[i]) {
                double t = (lm - ORION_MAG[i - 1]) / (ORION_MAG[i] - ORION_MAG[i - 1]);
                return ORION_COUNT[i - 1] + t * (ORION_COUNT[i] - ORION_COUNT[i - 1]);
            }
        }
        return ORION_COUNT[ORION_COUNT.length - 1];
    }

    /** The box's corners (J2000 unit vectors), going round. */
    public static double[][] orionCorners() {
        double[][] out = new double[4][];
        for (int i = 0; i < 4; i++) out[i] = Astro.vec(ORION_BOX[i][0] * Astro.DEG, ORION_BOX[i][1] * Astro.DEG);
        return out;
    }

    /** The middle of Orion's box (J2000 unit vector): by the belt. */
    public static double[] orionMiddle() {
        double[] m = new double[3];
        for (double[] c : orionCorners()) for (int k = 0; k < 3; k++) m[k] += c[k];
        normalize(m);
        return m;
    }

    /** How high the middle of Orion's box is (degrees). */
    public static double orionAltDeg(long utcMs, double latDeg, double lonDeg) {
        double[] e = new double[3], m = orionMiddle();
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(utcMs), latDeg * Astro.DEG, lonDeg * Astro.DEG), m[0], m[1], m[2], e);
        return Astro.altitude(e) / Astro.DEG;
    }

    /** Whether a direction (J2000) is inside Orion's box: on the inner side of each of its four sides (great circles). */
    public static boolean inOrionBox(double[] v) {
        double[][] c = orionCorners();
        double[] mid = orionMiddle();
        for (int i = 0; i < 4; i++) {
            double[] side = cross(c[i], c[(i + 1) % 4]);
            if (dot(side, v) * dot(side, mid) <= 0) return false;
        }
        return dot(v, mid) > 0;
    }

    /** How many thicknesses of air the light comes through from {@code altDeg} up (Kasten and Young 1989). */
    public static double airmass(double altDeg) {
        double h = Math.max(0, altDeg);
        return 1 / (Math.sin(h * Astro.DEG) + 0.50572 * Math.pow(h + 6.07995, -1.6364));
    }

    /**
     * The faintest stars you'd see straight up, from Orion's box counted with its middle {@code orionAltDeg} up: the
     * box's stars come through more air, so straight up you'd see a little fainter ones (about a quarter of a magnitude
     * more for each extra thickness of air).
     */
    public static double lmOverhead(double lmInBox, double orionAltDeg) {
        return lmInBox + EXTINCTION * (airmass(Math.max(ORION_MIN_ALT, orionAltDeg)) - 1);
    }

    /**
     * The darkness from the sky readings' log (SkyReading's CSV, as {@code SkyReadings} keeps it): the faintest stars of
     * the newest reading that counts, made here (within 0.1°) in the last three hours. {lm, its time (UTC ms)}, or
     * null if there isn't one. The log's times are the phone's local clock ({@code tz}).
     */
    public static double[] lmFromReadings(String csv, long nowMs, double latDeg, double lonDeg, TimeZone tz) {
        if (csv == null) return null;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        f.setTimeZone(tz);
        double[] best = null;
        for (String line : csv.split("\r?\n")) {
            if (line.startsWith("time,") || line.trim().isEmpty()) continue;
            // time, latitude, longitude, two sky brightnesses, the naked-eye limit, valid (the quoted reasons come after)
            String[] p = line.split(",", 8);
            if (p.length < 7 || !"yes".equals(p[6].trim())) continue;
            long t;
            double lat, lon, lm;
            try {
                Date d = f.parse(p[0].trim());
                t = d.getTime();
                lat = Double.parseDouble(p[1]);
                lon = Double.parseDouble(p[2]);
                lm = Double.parseDouble(p[5]);
            } catch (ParseException | NumberFormatException e) {
                continue;
            }
            if (t > nowMs + 60_000L || nowMs - t > READING_MS || Double.isNaN(lm)) continue;
            double dLon = Math.abs(MeteorShowers.wrap(lon - lonDeg)) * Math.cos(latDeg * Astro.DEG);
            if (Math.abs(lat - latDeg) > READING_DEG || dLon > READING_DEG) continue;
            if (best == null || t >= best[1]) best = new double[]{lm, t};
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------
    // the watch

    /** One meteor of a watch. */
    public static final class Meteor {
        /** When it was swiped (UTC ms). */
        public long utcMs;
        /** On the screen (px) and on the sky (J2000 unit vectors): where it began, where it ended. */
        public float x0, y0, x1, y1;
        public double[] a, b;
        /** Straight up then (J2000). */
        public double[] zenith;
        /** Its shower's code ("" for a lone one), and the shower it would be had it flown the other way ("" none), asked about. */
        public String shower = "", other = "";
        /** How far from the radiant it began (degrees), and would have flying the other way. */
        public double distance = Double.NaN, otherDistance = Double.NaN;
        /** Turned round (you said it flew the other way); brighter than Venus. */
        public boolean turned, fireball;

        public boolean lone() {
            return shower.isEmpty();
        }

        /** Waiting for "Did it fly the other way?". */
        public boolean asking() {
            return shower.isEmpty() && !other.isEmpty();
        }
    }

    /**
     * A night's watch: when it began and ended, its pauses, the meteors, the darkness and the clouds as they were set, and
     * where (kept only in the app's own files, for the radiants' heights).
     */
    public static final class Watch {
        public long startMs, endMs;
        public double latDeg = Double.NaN, lonDeg = Double.NaN;
        /** Its pauses: when each began and ended (0: still paused). */
        public final List<long[]> pauses = new ArrayList<long[]>();
        public final List<Meteor> meteors = new ArrayList<Meteor>();
        /** The darkness through the watch: {from (ms), the faintest stars seen}, and how the latest was found. */
        final List<double[]> lms = new ArrayList<double[]>();
        public String lmHow = "";
        /** The clouds through the watch: {from (ms), the share of the sky hidden}. */
        final List<double[]> clouds = new ArrayList<double[]>();

        /** A watch begun now from the place. */
        public static Watch begin(long nowMs, double latDeg, double lonDeg, double lm, String how, double k) {
            Watch w = new Watch();
            w.startMs = nowMs;
            w.latDeg = latDeg;
            w.lonDeg = lonDeg;
            w.setLm(nowMs, lm, how);
            w.setClouds(nowMs, k);
            return w;
        }

        /** Going (begun, not ended). */
        public boolean on() {
            return startMs > 0 && endMs == 0;
        }

        public boolean paused() {
            return !pauses.isEmpty() && pauses.get(pauses.size() - 1)[1] == 0;
        }

        /** When the open pause began (0: none). */
        public long pausedAt() {
            return paused() ? pauses.get(pauses.size() - 1)[0] : 0;
        }

        public void pause(long ms) {
            if (on() && !paused()) pauses.add(new long[]{Math.max(ms, startMs), 0});
        }

        public void resume(long ms) {
            if (!paused()) return;
            long[] p = pauses.get(pauses.size() - 1);
            p[1] = Math.max(ms, p[0]);
        }

        /** Ended at {@code ms} (a pause still open ends there too). */
        public void end(long ms) {
            if (!on()) return;
            endMs = Math.max(ms, startMs);
            if (paused()) pauses.get(pauses.size() - 1)[1] = Math.max(endMs, pausedAt());
        }

        public void setLm(long ms, double lm, String how) {
            if (Double.isNaN(lm)) return;
            lms.add(new double[]{ms, lm});
            lmHow = how != null ? how : "";
        }

        public void setClouds(long ms, double k) {
            clouds.add(new double[]{ms, Double.isNaN(k) ? 0 : Math.max(0, Math.min(0.9, k))});
        }

        /** The darkness now (the latest set; a suburb's if none). */
        public double lm() {
            return lms.isEmpty() ? DEFAULT_LM : lms.get(lms.size() - 1)[1];
        }

        /** The clouds now (the latest set). */
        public double clouds() {
            return clouds.isEmpty() ? 0 : clouds.get(clouds.size() - 1)[1];
        }

        /** The darkness in force at {@code ms}. */
        public double lmAt(long ms) {
            return at(lms, ms, DEFAULT_LM);
        }

        public double cloudsAt(long ms) {
            return at(clouds, ms, 0);
        }

        private static double at(List<double[]> steps, long ms, double none) {
            if (steps.isEmpty()) return none;
            double v = steps.get(0)[1];
            for (double[] s : steps) {
                if (s[0] <= ms) v = s[1];
                else break;
            }
            return v;
        }

        /** The stretches spent looking between {@code from} and {@code to} (ms): inside the watch, out of its pauses. */
        public List<long[]> looking(long from, long to, long nowMs) {
            List<long[]> out = new ArrayList<long[]>();
            long end = endMs > 0 ? endMs : nowMs;
            long a = Math.max(from, startMs), b = Math.min(to, end);
            if (startMs <= 0 || b <= a) return out;
            long t = a;
            for (long[] p : pauses) {
                long pe = p[1] == 0 ? Long.MAX_VALUE : p[1];
                if (pe <= t) continue;
                if (p[0] >= b) break;
                if (p[0] > t) out.add(new long[]{t, p[0]});
                t = Math.max(t, pe);
                if (t >= b) break;
            }
            if (t < b) out.add(new long[]{t, b});
            return out;
        }

        /** Time spent looking between {@code from} and {@code to} (ms). */
        public long lookingMs(long from, long to, long nowMs) {
            long sum = 0;
            for (long[] s : looking(from, to, nowMs)) sum += s[1] - s[0];
            return sum;
        }

        /** Time spent looking the whole watch so far (ms). */
        public long lookingMs(long nowMs) {
            return lookingMs(Long.MIN_VALUE, Long.MAX_VALUE, nowMs);
        }

        /** A swipe's meteor, as the verdict has it. */
        public Meteor add(Swipe s, Verdict v) {
            Meteor m = new Meteor();
            m.utcMs = s.utcMs;
            m.x0 = s.x0;
            m.y0 = s.y0;
            m.x1 = s.x1;
            m.y1 = s.y1;
            m.a = s.a;
            m.b = s.b;
            m.zenith = s.zenith;
            if (v != null && v.shower != null) {
                m.shower = v.shower.code;
                m.distance = v.distance;
            } else if (v != null && v.other != null) {
                m.other = v.other.code;
                m.otherDistance = v.otherDistance;
            }
            meteors.add(m);
            return m;
        }

        /** "Did it fly the other way?" Yes: turned round and counted for that shower. No: a lone one. */
        public void answer(Meteor m, boolean otherWay) {
            if (m == null || !m.asking()) return;
            if (otherWay) {
                float tx = m.x0, ty = m.y0;
                m.x0 = m.x1;
                m.y0 = m.y1;
                m.x1 = tx;
                m.y1 = ty;
                double[] t = m.a;
                m.a = m.b;
                m.b = t;
                m.shower = m.other;
                m.distance = m.otherDistance;
                m.turned = true;
            }
            m.other = "";
            m.otherDistance = Double.NaN;
        }

        /** The latest meteor (null: none). */
        public Meteor last() {
            return meteors.isEmpty() ? null : meteors.get(meteors.size() - 1);
        }

        /** A long press: the latest meteor, swiped in the last minute, was a fireball. It, or null if there's none to mark. */
        public Meteor fireball(long nowMs) {
            Meteor m = last();
            if (m == null || nowMs - m.utcMs > FIREBALL_MS || m.fireball) return null;
            m.fireball = true;
            return m;
        }

        /** The meteors counted for a shower (its code); "" counts the lone ones (those still asked about among them). */
        public int count(String code) {
            int n = 0;
            for (Meteor m : meteors) if (m.shower.equals(code)) n++;
            return n;
        }

        public int fireballs() {
            int n = 0;
            for (Meteor m : meteors) if (m.fireball) n++;
            return n;
        }

        /** The showers the watch is about: those worth a watch when it began, and any it caught meteors of. */
        public List<MeteorShowers.Shower> showers() {
            List<MeteorShowers.Shower> out = new ArrayList<MeteorShowers.Shower>(watchable(startMs, latDeg));
            for (Meteor m : meteors) {
                MeteorShowers.Shower s = m.shower.isEmpty() ? null : MeteorShowers.byCode(m.shower);
                if (s != null && !out.contains(s)) out.add(s);
            }
            return out;
        }

        /** The watch for the app's own files. */
        public String toJson() {
            Json j = new Json().obj();
            j.put("v", 1).put("start", startMs).put("end", endMs).put("lat", latDeg, 9).put("lon", lonDeg, 9).put("how", lmHow);
            j.arr("pauses");
            for (long[] p : pauses) j.arr().val(p[0]).val(p[1]).end();
            j.end();
            j.arr("lms");
            for (double[] l : lms) j.arr().val((long) l[0]).val(l[1], 6).end();
            j.end();
            j.arr("clouds");
            for (double[] c : clouds) j.arr().val((long) c[0]).val(c[1], 6).end();
            j.end();
            j.arr("meteors");
            for (Meteor m : meteors) {
                j.obj().put("t", m.utcMs).put("x0", m.x0, 7).put("y0", m.y0, 7).put("x1", m.x1, 7).put("y1", m.y1, 7);
                vec(j, "a", m.a);
                vec(j, "b", m.b);
                vec(j, "z", m.zenith);
                j.put("shower", m.shower).put("other", m.other).put("d", m.distance, 6).put("od", m.otherDistance, 6)
                        .put("turned", m.turned).put("fireball", m.fireball).end();
            }
            j.end();
            return j.end().toString();
        }

        private static void vec(Json j, String name, double[] v) {
            if (v == null) return;
            j.arr(name).val(v[0], 12).val(v[1], 12).val(v[2], 12).end();
        }

        /** What {@link #toJson} wrote (null if the text isn't a watch). */
        public static Watch fromJson(String text) {
            if (text == null || text.trim().isEmpty()) return null;
            try {
                JsonTree.Obj o = JsonTree.object(text);
                if (o == null) return null;
                Watch w = new Watch();
                w.startMs = o.lng("start", 0);
                w.endMs = o.lng("end", 0);
                w.latDeg = o.num("lat", Double.NaN);
                w.lonDeg = o.num("lon", Double.NaN);
                w.lmHow = o.str("how", "");
                if (w.startMs <= 0 || Double.isNaN(w.latDeg) || Double.isNaN(w.lonDeg)) return null;
                for (Object p : o.list("pauses")) {
                    double[] v = nums(p);
                    if (v.length == 2) w.pauses.add(new long[]{Math.round(v[0]), Math.round(v[1])});
                }
                for (Object p : o.list("lms")) {
                    double[] v = nums(p);
                    if (v.length == 2 && !Double.isNaN(v[1])) w.lms.add(v);
                }
                for (Object p : o.list("clouds")) {
                    double[] v = nums(p);
                    if (v.length == 2 && !Double.isNaN(v[1])) w.clouds.add(v);
                }
                for (JsonTree.Obj e : o.objs("meteors")) {
                    Meteor m = new Meteor();
                    m.utcMs = e.lng("t", 0);
                    m.x0 = (float) e.num("x0", 0);
                    m.y0 = (float) e.num("y0", 0);
                    m.x1 = (float) e.num("x1", 0);
                    m.y1 = (float) e.num("y1", 0);
                    m.a = unit(e.nums("a"));
                    m.b = unit(e.nums("b"));
                    m.zenith = unit(e.nums("z"));
                    m.shower = e.str("shower", "");
                    m.other = e.str("other", "");
                    m.distance = e.num("d", Double.NaN);
                    m.otherDistance = e.num("od", Double.NaN);
                    m.turned = e.bool("turned", false);
                    m.fireball = e.bool("fireball", false);
                    if (m.utcMs > 0 && m.a != null && m.b != null) w.meteors.add(m);
                }
                return w;
            } catch (RuntimeException e) {
                return null;
            }
        }

        private static double[] nums(Object list) {
            if (!(list instanceof List)) return new double[0];
            List<?> l = (List<?>) list;
            double[] out = new double[l.size()];
            for (int i = 0; i < out.length; i++) out[i] = l.get(i) instanceof Double ? (Double) l.get(i) : Double.NaN;
            return out;
        }

        private static double[] unit(double[] v) {
            if (v == null || v.length != 3) return null;
            double[] u = v.clone();
            return normalize(u) ? u : null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // quarter hours, and the night

    /** One quarter hour of a watch, for one shower. */
    public static final class Block {
        /** The quarter hour of the clock (UTC ms). */
        public long fromMs, toMs;
        /** Time spent looking in it (ms), and the shower's meteors counted in it. */
        public long lookMs;
        public int n;
        /** Its radiant's height in the middle of it (degrees), and the darkness and the clouds (over the looking). */
        public double radiantAltDeg = Double.NaN, lm = Double.NaN, k = Double.NaN;
        /** The hours of a perfect sky with the radiant overhead that its looking was worth: the sum of dt sin h / (F r^(6.5 - LM)). */
        public double perfectHours;
        /** Your ZHR in it, give or take (NaN: not enough to tell), and the IMO's for then. */
        public double zhr = Double.NaN, err = Double.NaN, predicted = Double.NaN;

        /** Long enough looking, and the radiant high enough, for its ZHR. */
        public boolean counts() {
            return lookMs >= MIN_LOOK_MS && radiantAltDeg >= MIN_RADIANT_DEG && perfectHours > 0;
        }
    }

    /**
     * The watch's quarter hours for a shower, as the IMO counts (each of the clock's quarter hours the watch looked in):
     * the looking in each, the meteors, the darkness and the clouds (as they were, cut where they changed), the
     * radiant's height, and from them its ZHR: n / (the perfect sky's hours it was worth).
     */
    public static List<Block> blocks(Watch w, MeteorShowers.Shower s, long nowMs) {
        List<Block> out = new ArrayList<Block>();
        long end = w.endMs > 0 ? w.endMs : nowMs;
        if (w.startMs <= 0 || end <= w.startMs) return out;
        // where the darkness or the clouds changed
        List<Long> cuts = new ArrayList<Long>();
        for (double[] l : w.lms) cuts.add((long) l[0]);
        for (double[] c : w.clouds) cuts.add((long) c[0]);
        Collections.sort(cuts);
        for (long q = Math.floorDiv(w.startMs, BLOCK_MS) * BLOCK_MS; q < end; q += BLOCK_MS) {
            Block b = new Block();
            b.fromMs = q;
            b.toMs = q + BLOCK_MS;
            long from = Math.max(q, w.startMs), to = Math.min(q + BLOCK_MS, end), mid = (from + to) / 2;
            b.radiantAltDeg = radiantAltDeg(s, mid, w.latDeg, w.lonDeg);
            b.predicted = s.zhr(MeteorShowers.solarLongitude(Astro.jdUtc(mid)));
            double sinH = Math.sin(Math.max(0, b.radiantAltDeg) * Astro.DEG), lmSum = 0, kSum = 0;
            for (long[] piece : w.looking(from, to, nowMs)) {
                long t = piece[0];
                while (t < piece[1]) {
                    long next = piece[1];
                    for (long c : cuts) {
                        if (c > t && c < next) {
                            next = c;
                            break;
                        }
                    }
                    double lm = w.lmAt(t), k = w.cloudsAt(t), dt = next - t;
                    b.lookMs += next - t;
                    lmSum += lm * dt;
                    kSum += k * dt;
                    b.perfectHours += dt / 3600_000.0 * sinH / (cloudFactor(k) * Math.pow(s.r, 6.5 - lm));
                    t = next;
                }
            }
            if (b.lookMs > 0) {
                b.lm = lmSum / b.lookMs;
                b.k = kSum / b.lookMs;
            }
            for (Meteor m : w.meteors) if (m.shower.equals(s.code) && m.utcMs >= b.fromMs && m.utcMs < b.toMs) b.n++;
            if (b.counts()) {
                b.zhr = b.n / b.perfectHours;
                if (b.n > 0) b.err = b.zhr / Math.sqrt(b.n);
            }
            out.add(b);
        }
        return out;
    }

    /** A shower's night: your count, your ZHR from the quarter hours that count, the IMO's for the same time, your best quarter hour. */
    public static final class Night {
        public MeteorShowers.Shower shower;
        /** Its meteors you counted, and those in the quarter hours that count. */
        public int n, counted;
        /** Your ZHR, give or take (NaN: no quarter hour counts), the IMO's ZHR over the same quarter hours. */
        public double zhr = Double.NaN, err = Double.NaN, predicted = Double.NaN;
        /** The perfect sky's hours your looking was worth. */
        public double perfectHours;
        /** Your best quarter hour: the most of its meteors (null: none seen). */
        public Block best;
        public final List<Block> blocks = new ArrayList<Block>();
    }

    /**
     * A shower's night: your ZHR from every quarter hour that counts together (all their meteors over all the perfect
     * sky's hours they were worth, as the IMO puts periods together), give or take ZHR/√N; the IMO's ZHR weighted the
     * same way, to set beside it; and your best quarter hour.
     */
    public static Night night(Watch w, MeteorShowers.Shower s, long nowMs) {
        Night nt = new Night();
        nt.shower = s;
        nt.blocks.addAll(blocks(w, s, nowMs));
        double pred = 0;
        for (Block b : nt.blocks) {
            nt.n += b.n;
            if (b.counts()) {
                nt.counted += b.n;
                nt.perfectHours += b.perfectHours;
                pred += b.predicted * b.perfectHours;
            }
            if (b.n > 0 && (nt.best == null || b.n > nt.best.n)) nt.best = b;
        }
        if (nt.perfectHours > 0) {
            nt.zhr = nt.counted / nt.perfectHours;
            nt.predicted = pred / nt.perfectHours;
            if (nt.counted > 0) nt.err = nt.zhr / Math.sqrt(nt.counted);
        }
        return nt;
    }

    /** The watch's nights: one for each shower it's about, the most counted first. */
    public static List<Night> nights(Watch w, long nowMs) {
        List<Night> out = new ArrayList<Night>();
        for (MeteorShowers.Shower s : w.showers()) out.add(night(w, s, nowMs));
        Collections.sort(out, new Comparator<Night>() {
            @Override
            public int compare(Night a, Night b) {
                return b.n != a.n ? b.n - a.n : Double.compare(b.shower.zhr, a.shower.zhr);
            }
        });
        return out;
    }

    /**
     * The night's card, line by line: when and how long you looked, your sky, then each shower (your count, your ZHR
     * against the IMO's, your best quarter hour), the lone ones and the fireballs.
     */
    public static List<String> card(Watch w, long nowMs, TimeZone tz) {
        List<String> l = new ArrayList<String>();
        long end = w.endMs > 0 ? w.endMs : nowMs;
        l.add("Meteor Watch, " + day(w.startMs, tz) + ", " + SkyWindow.clock(w.startMs, tz) + " to " + SkyWindow.clock(end, tz)
                + " (" + duration(w.lookingMs(nowMs)) + " looking)");
        double lm = w.lm();
        l.add(String.format(Locale.US, "Your sky: stars to magnitude %.1f, %s%s%s.", lm, skyWords(lm), w.lmHow.isEmpty() ? "" : " (" + w.lmHow + ")",
                w.clouds() > 0.02 ? String.format(Locale.US, ", %d%% cloud", Math.round(100 * w.clouds())) : ""));
        for (Night nt : nights(w, nowMs)) {
            MeteorShowers.Shower s = nt.shower;
            StringBuilder b = new StringBuilder();
            b.append(s.name).append(": ").append(nt.n).append(" seen");
            if (!Double.isNaN(nt.zhr) && nt.counted > 0) {
                b.append(String.format(Locale.US, ". Your ZHR %d ± %d, the IMO's %d", Math.round(nt.zhr), Math.round(nt.err), Math.round(nt.predicted)));
            } else if (!Double.isNaN(nt.predicted)) {
                b.append(String.format(Locale.US, ". The IMO's ZHR %d", Math.round(nt.predicted)));
            } else {
                b.append(". Its radiant was too low for a ZHR");
            }
            b.append('.');
            l.add(b.toString());
            if (nt.best != null) {
                l.add(String.format(Locale.US, "Best 15 minutes: %s to %s, %d %s.", SkyWindow.clock(nt.best.fromMs, tz), SkyWindow.clock(nt.best.toMs, tz),
                        nt.best.n, nt.best.n == 1 ? s.member : plural(s.member)));
            }
        }
        int lone = w.count("");
        l.add(lone == 1 ? "1 lone meteor (sporadic)." : lone + " lone meteors (sporadics).");
        int fb = w.fireballs();
        if (fb > 0) l.add(fb == 1 ? "A fireball!" : fb + " fireballs!");
        return l;
    }

    static String day(long ms, TimeZone tz) {
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM", Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(ms));
    }

    /** "2 h 10 min", "45 min". */
    public static String duration(long ms) {
        long min = Math.round(ms / 60_000.0);
        return min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : min + " min";
    }

    /** The night a watch belongs to (its evening's date, noon to noon): "2026-12-13". */
    public static String nightOf(long ms, TimeZone tz) {
        return SkyHunt.nightOf(ms, tz);
    }

    // ------------------------------------------------------------------------------------------------
    // the meteor log

    /**
     * The watch's meteors as the app's meteor log (MeteorLog's CSV, the camera's meteors' columns): each one's time,
     * shower ("SPO" a lone one), ends where it began first, heights and directions, length, distance from its radiant,
     * how fast its kind crosses the sky there, and a fireball's magnitude; the screen's points in place of the frame's.
     */
    public static String csv(Watch w) {
        List<MeteorLog.Meteor> list = new ArrayList<MeteorLog.Meteor>();
        int i = 0;
        for (Meteor m : w.meteors) {
            MeteorLog.Meteor x = new MeteorLog.Meteor();
            x.unit = ++i;
            x.fromMs = m.utcMs;
            x.toMs = m.utcMs;
            x.x0 = m.x0;
            x.y0 = m.y0;
            x.x1 = m.x1;
            x.y1 = m.y1;
            double[] rd = Astro.raDec(m.a);
            x.ra0 = rd[0] / Astro.DEG;
            x.dec0 = rd[1] / Astro.DEG;
            rd = Astro.raDec(m.b);
            x.ra1 = rd[0] / Astro.DEG;
            x.dec1 = rd[1] / Astro.DEG;
            x.con0 = Constellations.at(m.a);
            x.con1 = Constellations.at(m.b);
            x.lengthDeg = Astro.sep(m.a, m.b) / Astro.DEG;
            double[] toEnu = Astro.j2000ToEnu(Astro.jdUtc(m.utcMs), w.latDeg * Astro.DEG, w.lonDeg * Astro.DEG);
            double[] e = new double[3], mid = {m.a[0] + m.b[0], m.a[1] + m.b[1], m.a[2] + m.b[2]};
            normalize(mid);
            Rot.apply(toEnu, m.a[0], m.a[1], m.a[2], e);
            x.alt0 = Astro.altitude(e) / Astro.DEG;
            x.az0 = Astro.azimuth(e) / Astro.DEG;
            Rot.apply(toEnu, m.b[0], m.b[1], m.b[2], e);
            x.alt1 = Astro.altitude(e) / Astro.DEG;
            x.az1 = Astro.azimuth(e) / Astro.DEG;
            Rot.apply(toEnu, mid[0], mid[1], mid[2], e);
            x.altMid = Astro.altitude(e) / Astro.DEG;
            x.azMid = Astro.azimuth(e) / Astro.DEG;
            x.attributed = true;
            x.shower = m.shower.isEmpty() ? null : MeteorShowers.byCode(m.shower);
            x.flew = true;
            x.fromRadiant = m.distance;
            if (x.shower != null) {
                double[] rad = radiant(x.shower, m.utcMs, w.latDeg, w.lonDeg);
                x.speedDegS = MeteorShowers.angularSpeed(x.shower.speed, Astro.sep(rad, mid) / Astro.DEG, x.altMid);
            } else {
                x.speedDegS = MeteorShowers.angularSpeed(MeteorLog.SPORADIC_SPEED, MeteorLog.SPORADIC_DISTANCE, x.altMid);
            }
            x.mag = m.fireball ? FIREBALL_MAG : Double.NaN;
            x.kept = true;
            list.add(x);
        }
        return MeteorLog.csv(list);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky Hunt's meteor cards

    /** The card a meteor earns: its shower's ("meteor:GEM"; a little shower's "meteor:minor"), or a lone one's. */
    public static String cardId(Meteor m) {
        if (m.lone()) return "meteor:SPO";
        MeteorShowers.Shower s = MeteorShowers.byCode(m.shower);
        return s != null && s.major() ? "meteor:" + s.code : "meteor:minor";
    }

    /** The fireball's card. */
    public static final String FIREBALL_CARD = "meteor:fireball";

    /**
     * The Sky Hunt's meteor cards (the set {@link SkyHunt.Set#METEORS}): a lone meteor, one of each big shower's (the
     * busier the shower, the fewer points), one of a little shower's, and a fireball. Caught by swiping in a watch.
     */
    static void addCards(SkyHunt.Deck d) {
        SkyHunt.Card lone = new SkyHunt.Card("meteor:SPO", "A lone meteor", SkyHunt.Set.METEORS, 20);
        lone.about = "a sporadic one, from no shower";
        d.add(lone);
        for (MeteorShowers.Shower s : MeteorShowers.ALL) {
            if (!s.major()) continue;
            SkyHunt.Card c = new SkyHunt.Card("meteor:" + s.code, MeteorLog.article(s.member).substring(0, 1).toUpperCase(Locale.US)
                    + MeteorLog.article(s.member).substring(1) + " " + s.member, SkyHunt.Set.METEORS, s.zhr >= 50 ? 30 : s.zhr >= 15 ? 50 : 80);
            String from = parent(s.code);
            c.about = from.isEmpty() ? "one of the " + s.name : "a crumb of " + from;
            d.add(c);
        }
        SkyHunt.Card minor = new SkyHunt.Card("meteor:minor", "A meteor from a little shower", SkyHunt.Set.METEORS, 60);
        minor.about = "one of a small shower's few meteors";
        d.add(minor);
        SkyHunt.Card fire = new SkyHunt.Card(FIREBALL_CARD, "A fireball", SkyHunt.Set.METEORS, 100);
        fire.about = "a meteor brighter than Venus";
        d.add(fire);
    }

    // ------------------------------------------------------------------------------------------------

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static boolean normalize(double[] v) {
        double l = Math.sqrt(dot(v, v));
        if (!(l > 1e-12)) return false;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
        return true;
    }
}
