package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Sun's spin (3.11): Galileo's sunspot experiment of 1612-13, done with the phone. Galileo traced the Sun's image
 * on paper every clear day for five weeks and saw the spots ride across it, slow down and squeeze thin near the edge,
 * and come back: the Sun turns, "in about one lunar month", and the spots are on its face, not little moons going round
 * it. The sunspot diary ({@link SunDiary}) keeps each day's groups where they are on the Sun's own map (latitude and
 * Carrington longitude), so the same sums can be done on the phone's photos:
 * <ul>
 * <li><b>Tracks.</b> A group seen on several days is followed by NOAA's number for it when both days have one (the same
 * number is the same group, different numbers never are), else by where it should be: carried on by the Sun's turn at
 * its latitude, within 4° of latitude and 4° + 0.4° a day of longitude (and half the group's length more, as its middle
 * shifts when spots are born or die; or its leading spot's place, which keeps going), nearest pairs first, each once.
 * Near the edge the latitude may be further out (3.12), as a picture turned a little by the gravity sensor's error
 * moves a group there in latitude by nearly the whole turn: up to three sigma of the two pictures' turns (1.5° each);
 * and of the candidates the nearest is the one off by the fewest times what it should be, so near the edge a degree of
 * latitude counts for less than a degree of longitude. A group comes back round the far side 20 to 34 days later within 5° and 12°
 * of where the turn puts it (its own and the law's, each counted by how sure it is).</li>
 * <li><b>The turn.</b> On Carrington's map, which turns once in 25.38 days, a group drifts slowly: the line fitted to its
 * longitude day by day (weighted, as a group's own changes give about 0.7° of scatter and a place near the edge is less
 * sure, 0.25°/mu; two passes of 3-sigma clipping) gives its turn against the stars, 360/25.38 plus the drift a day, and
 * that less the Earth's own motion round the Sun ({@link SunGeo#earthRate}) the turn we see. Only sightings within 70°
 * of the disk's middle with the Sun 20° up count.</li>
 * <li><b>The law.</b> The Sun isn't solid: its equator turns in under 25 days, its 30° latitudes in 26. Howard, Gilman
 * and Gilman's law from 62 years of Mount Wilson's spot groups (1984), {@code 14.522 - 2.84 sin² latitude} degrees a day
 * against the stars, is what a group's turn is checked against (the Doppler law of Snodgrass and Ulrich, 1990, is the
 * surface's own and 2% faster: a perfect measurement of spots would fail against it).</li>
 * <li><b>Groups that change.</b> A group whose trailing spots die jumps west (NOAA's AR 4581 jumped 6.8° in a day in
 * November 2026): a sighting whose area is 2.5 times or less than a third of the group's usual, whose length changes by
 * 4°, or which sits 3 sigma off the line, is flagged, and with over 30% flagged the turn is fitted on the leading spot
 * instead, which keeps going steadily; if that fails too the group doesn't count for the 2% card. A group born on the
 * disk runs fast for a day or two, so its first days are left out. And a group reaching the edge where spots are looked
 * for ({@link SunSpots#MAX_RHO}, 70° out) loses the spots past it, so its middle and its leading spot jump back (or on)
 * by up to half its length: a sighting 60° or more out whose area or length fell against its nearest sighting nearer
 * the middle is left out as cut by the edge, not counted as the group changing (a group that had already shrunk, as
 * AR 4581 had, still reads as changing).</li>
 * <li><b>Galileo's proof.</b> A spot on the face of a turning ball moves across the picture as {@code sin} of its turn,
 * slowing towards the edge; one floating a height h above it would move as {@code (1 + h) sin}. Fitted to sightings
 * from the middle to 60° or more out, h comes out 0 within a few hundredths: Galileo argued that even "a twentieth part
 * of the diameter" (h = 0.1) would show.</li>
 * <li><b>The race.</b> Two well-measured groups 12° or more apart in latitude: the one nearer the equator wins, as
 * Carrington found at Redhill in 1863. Eight or more groups give the whole curve, {@code A + B sin²}, B below 0.</li>
 * </ul>
 * Pure sums: the diary in, the tracks, periods, the race, the proof, the words a kid reads and the Sky Hunt cards out.
 */
public final class SunSpin {
    private SunSpin() {}

    static final double DEG = Math.PI / 180;
    static final double DAY_MS = 86_400_000.0;

    /** The reference law (sidereal degrees a day): Howard, Gilman and Gilman 1984, Mount Wilson's spot groups. */
    public static final double LAW_A = 14.522, LAW_B = -2.84;
    /** Snodgrass and Ulrich 1990: the surface's Doppler features (for the tests: a law the sums must give back). */
    public static final double SU_A = 14.713, SU_B = -2.396, SU_C = -1.787;
    /** Carrington's own law from his 1853-61 catalogue, refitted (Casas and Vaquero 2014): his curve, to draw. */
    public static final double CARRINGTON_A = 14.344, CARRINGTON_B = -2.555;

    /** A sighting counts this near the disk's middle (mu, the cosine of the angle out: 70°) and with the Sun this high (degrees). */
    public static final double MIN_MU = 0.34, MIN_ALT = 20;
    /** A sighting's weight: a group's own changes (degrees), and the geometry's (degrees, over mu). */
    static final double S_GROUP = 0.7, S_GEOMETRY = 0.25;
    /** Clipped this many sigma off the line, in this many passes. */
    static final double CLIP = 3;
    static final int CLIP_PASSES = 2;
    /** Matching without NOAA's numbers: latitude, longitude (degrees, and more a day), the longest gap (days). */
    static final double MATCH_LAT = 4, MATCH_LON = 4, MATCH_GROW = 0.4, MATCH_DAYS = 14;
    /**
     * 3.12: the picture's turn (degrees, about one sigma). The gravity sensor tells the Sunshot which way is up only so
     * well, and a picture turned by d moves each group about d sin(cmd) in latitude, nothing in the middle and the whole
     * turn at the edge. So near the edge two sightings of one group may differ in latitude by up to three of these
     * together (the Spin robot's fortnight from 2 January 2027: the 5° group's last sighting, 67° out on a day turned
     * 3.6°, read 1.5°, 4.3° from the day before, and was left as a group of its own).
     */
    static final double TURN = 1.5, TURN_MATCH = 3;
    /**
     * 3.12: how much a group's middle wanders on its own (degrees a day, in longitude and in latitude, as a random walk:
     * the note's model) and how well a picture places it in latitude (degrees): with {@link #S_GROUP}, {@link #S_GEOMETRY}
     * and {@link #TURN}, what two sightings of one group should differ by, for ranking the candidates.
     */
    static final double WANDER_LON = 0.45, WANDER_LAT = 0.2, S_LAT = 0.35;
    /** The same NOAA number is the same group within this many days. */
    static final double NOAA_DAYS = 16;
    /** Come back round: this many days after (from, to), this near (latitude, longitude). */
    static final double BACK_FROM = 20, BACK_TO = 34, BACK_LAT = 5, BACK_LON = 12;
    /** A sighting is flagged when its area is this many times the group's usual (either way) or its length changes this much (degrees). */
    static final double AREA_JUMP = 2.5, EXTENT_JUMP = 4;
    /** Over this share flagged, the group is changing: fitted on its leading spot. */
    static final double FLAGGED_SHARE = 0.3;
    /**
     * A sighting whose far end (its middle and half its length, towards the nearer edge) is this near the disk's middle
     * or nearer the edge (mu: 60° out) can have lost a spot past the 70° where spots are looked for, a group's spots
     * being up to {@link SunSpots#GROUP_DEG} (10°) apart.
     */
    static final double EDGE_MU = 0.5;
    /** A group born on the disk: its first days (this long) are left out. */
    static final double YOUNG_DAYS = 1.6;
    /** The cards' bars: the turn's spread, 5% and 2% (a share), with the formal error (a share). */
    public static final double CARD5 = 0.05, CARD5_FORMAL = 0.025, CARD2 = 0.02, CARD2_FORMAL = 0.01;
    /** The 2% card wants this many sightings over this many days. */
    public static final int CARD2_SIGHTINGS = 4;
    public static final double CARD2_DAYS = 6;
    /** The race: each turn known to this share, the groups this far apart in latitude (degrees). */
    public static final double RACE_FORMAL = 0.015, RACE_LAT = 12;
    /** Carrington's curve: this many groups. */
    public static final int CURVE_TRACKS = 8;
    /** Galileo's height: the "twentieth part of the diameter" (a tenth of the radius), ruled out at this many sigma. */
    public static final double GALILEO_H = 0.1, GALILEO_SIGMA = 3;
    /** The height test wants a sighting this far out, and two this near the middle (degrees from the middle meridian). */
    static final double HEIGHT_OUT = 60, HEIGHT_IN = 35;
    /** A crossing: seen this far east and this far west (degrees). */
    static final double CROSS_DEG = 50;
    /** The weights' scatter of a group's turn round the law (degrees a day), for the whole curve. */
    static final double LAW_SCATTER = 0.2;

    /** The law's turn at a latitude, against the stars (degrees a day). */
    public static double law(double latDeg) {
        double s = Math.sin(latDeg * DEG);
        return LAW_A + LAW_B * s * s;
    }

    /** Snodgrass and Ulrich's (degrees a day). */
    public static double lawSU(double latDeg) {
        double s = Math.sin(latDeg * DEG), s2 = s * s;
        return SU_A + SU_B * s2 + SU_C * s2 * s2;
    }

    /** Carrington's (degrees a day). */
    public static double lawCarrington(double latDeg) {
        double s = Math.sin(latDeg * DEG);
        return CARRINGTON_A + CARRINGTON_B * s * s;
    }

    /** The Earth's motion as the Sun's turn sees it at a moment (degrees a day). */
    public static double earth(long ms) {
        return SunGeo.earthRate(Astro.jdTt(Astro.jdUtc(ms)));
    }

    // ------------------------------------------------------------------------------------------------
    // what comes out

    /** One group on one day. */
    public static final class Sighting {
        public long ms;
        /** Days since the track's first sighting. */
        public double t;
        public int noaa;
        /** Its middle on the Sun's map (degrees; the longitude unwrapped along its track), and how far west of the disk's middle. */
        public double lat, lon, cmd;
        /** How near the disk's middle (1) or the edge (0); its area (millionths), spots, length (degrees), leading spot (degrees). */
        public double mu, msh = Double.NaN, extent = Double.NaN, leadLat = Double.NaN, leadLon = Double.NaN;
        public int spots;
        /** The Sun's height, B0 and L0 then (degrees). */
        public double alt = Double.NaN, b0, l0;
        /** Near enough the middle, the Sun high enough: it counts. */
        public boolean usable;
        /** Left out as 3 sigma off the line; flagged as changing; left out as a newborn group's first days; left out as cut short by the edge. */
        public boolean clipped, flagged, young, cut;
        /** The diary's day it is from, and which group of it. */
        public int day, group;
    }

    /** A straight line fitted to a group's longitude day by day, and the turn it gives. */
    public static final class Fit {
        /** Sightings used (clipped ones not), and the days between the first and last used. */
        public int n;
        public double span;
        /** Its middle moment (days, the track's clock), the longitude then and the drift (degrees, a day), its formal error. */
        public double tMid, a, b, sb;
        /** The scatter about the line against the weights' (1: as expected). */
        public double chi2 = 1;
        /** The turn against the stars and as seen (degrees a day), the Earth's share then, the periods (days). */
        public double omega, synodic, earth, tSid, tSyn;
        /** The formal error of the periods (a share), the mean latitude, the law's turn there and its periods. */
        public double formal, lat, ref, refSid, refSyn;
        /** How far off the law the period is (a share, + slower). */
        public double off;
        /** Fitted on the leading spot (the group changing). */
        public boolean leader;
    }

    /** Galileo's height test on one group. */
    public static final class Height {
        /** The height (a share of the Sun's radius) and its formal error; sightings; the farthest out (degrees). */
        public double h, sh;
        public int n;
        public double farthest;
        /** The fitted turn (degrees a day as seen) and the moment it crossed the middle (days, the track's clock). */
        public double synodic, t0;
        /** The speed across the picture at each pair of sightings, against where (x, a share of the radius; speed, a share of the middle's). */
        public final List<double[]> speeds = new ArrayList<double[]>();

        /** It rules out Galileo's "twentieth part of the diameter" at 3 sigma. */
        public boolean proves() {
            return n > 0 && h + GALILEO_SIGMA * sh < GALILEO_H;
        }
    }

    /** One group followed across the disk. */
    public static final class Track {
        public final List<Sighting> seen = new ArrayList<Sighting>();
        /** NOAA's number for it (0: none). */
        public int noaa;
        /** Its fit (null: not enough), the group's middle's and the leading spot's. */
        public Fit fit, middle, lead;
        /** Over 30% of its sightings flagged; its fit good enough for the 2% card; born on the disk. */
        public boolean changing, trusted = true, newborn;
        /** The track it is come back round from the far side (null: none). */
        public Track back;
        /** Galileo's test on it (null: not enough sightings far out and near the middle). */
        public Height height;
        /** Its letter among the groups without a NOAA number. */
        char letter;

        public Sighting first() {
            return seen.get(0);
        }

        public Sighting last() {
            return seen.get(seen.size() - 1);
        }

        /** Its mean latitude (degrees). */
        public double lat() {
            double s = 0;
            for (Sighting x : seen) s += x.lat;
            return s / seen.size();
        }

        /** "AR 4579", or "Group A" when NOAA hasn't numbered it. */
        public String name() {
            return noaa > 0 ? String.format(Locale.US, "AR %04d", noaa) : "Group " + letter;
        }

        /** Days from its first sighting to its last. */
        public double days() {
            return (last().ms - first().ms) / DAY_MS;
        }

        /** How far it went across the disk between its first and last sighting (degrees). */
        public double crossed() {
            return last().cmd - first().cmd;
        }

        /** Seen beyond 50° east and beyond 50° west. */
        public boolean crossing() {
            boolean e = false, w = false;
            for (Sighting x : seen) {
                e |= x.cmd <= -CROSS_DEG;
                w |= x.cmd >= CROSS_DEG;
            }
            return e && w;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(String.format(Locale.US, "%s lat %+.1f, %d seen over %.1f d", name(), lat(), seen.size(), days()));
            if (fit != null) {
                sb.append(String.format(Locale.US, ": %s%d used, drift %+.3f ± %.3f°/d, T_sid %.2f, T_syn %.2f (law %.2f, %+.1f%%), formal %.1f%%",
                        fit.leader ? "leader, " : "", fit.n, fit.b, fit.sb, fit.tSid, fit.tSyn, fit.refSyn, 100 * fit.off, 100 * fit.formal));
            }
            if (changing) sb.append(", changing");
            if (!trusted) sb.append(", not trusted");
            if (newborn) sb.append(", newborn");
            if (back != null) sb.append(", back from ").append(back.name());
            if (height != null) sb.append(String.format(Locale.US, ", height %.3f ± %.3f", height.h, height.sh));
            return sb.toString();
        }
    }

    /** The whole curve: {@code A + B sin² latitude} over the tracks. */
    public static final class Curve {
        public double a, b, sa, sb;
        public int n;

        /** The turn falls off away from the equator, sure at 2 sigma. */
        public boolean falls() {
            return n >= CURVE_TRACKS && b + 2 * sb < 0;
        }
    }

    /** The race between a group near the equator and one far from it. */
    public static final class Race {
        public Track low, high;

        /** The one nearer the equator turned faster. */
        public boolean equatorWins() {
            return low.fit.omega > high.fit.omega;
        }
    }

    /** All of it, from a diary. */
    public static final class Report {
        public final List<Track> tracks = new ArrayList<Track>();
        /** The best-measured track (null: none fitted), the best height test, the curve (null: too few), the race (null: none). */
        public Track best;
        public Track galileo;
        public Curve curve;
        public Race race;
        /** Sky Hunt cards the diary earns (not the movie's, which the app makes). */
        public final List<String> cards = new ArrayList<String>();
        /** Days in the diary with groups on the Sun's map. */
        public int days;

        public boolean has(String card) {
            return cards.contains(card);
        }

        /** The track named so ("AR 4579"), or null. */
        public Track track(String name) {
            for (Track k : tracks) if (k.name().equals(name)) return k;
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the sums

    /** Everything from a diary (newest first or not: it's sorted here). */
    public static Report report(List<SunDiary.Entry> diary) {
        Report r = new Report();
        List<SunDiary.Entry> days = new ArrayList<SunDiary.Entry>(diary);
        Collections.sort(days, new Comparator<SunDiary.Entry>() {
            @Override
            public int compare(SunDiary.Entry a, SunDiary.Entry b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        r.tracks.addAll(tracks(days));
        for (SunDiary.Entry e : days) {
            for (double[] g : e.regions) {
                if (!Double.isNaN(SunDiary.get(g, SunDiary.LON))) {
                    r.days++;
                    break;
                }
            }
        }
        for (Track k : r.tracks) {
            young(k, days);
            measure(k);
        }
        backRound(r.tracks);
        r.best = best(r.tracks);
        Track gal = null;
        for (Track k : r.tracks) {
            if (k.height == null) continue;
            if (gal == null || k.height.sh < gal.height.sh) gal = k;
        }
        r.galileo = gal;
        r.curve = curve(r.tracks);
        r.race = race(r.tracks);
        cards(r);
        return r;
    }

    /** The diary's groups, day after day (oldest first), joined into tracks. */
    static List<Track> tracks(List<SunDiary.Entry> days) {
        List<Track> all = new ArrayList<Track>();
        for (int di = 0; di < days.size(); di++) {
            SunDiary.Entry e = days.get(di);
            double[] sun = sunOf(e);
            List<Sighting> today = new ArrayList<Sighting>();
            for (int gi = 0; gi < e.regions.size(); gi++) {
                double[] g = e.regions.get(gi);
                double lat = SunDiary.get(g, SunDiary.LAT), lon = SunDiary.get(g, SunDiary.LON);
                if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                Sighting s = new Sighting();
                s.ms = e.ms;
                s.noaa = (int) g[SunDiary.NUM];
                s.lat = lat;
                s.lon = MoonGeo.norm360(lon);
                s.b0 = sun[1];
                s.l0 = sun[2];
                s.cmd = MoonGeo.norm180(s.lon - s.l0);
                double mu = SunDiary.get(g, SunDiary.MU);
                s.mu = Double.isNaN(mu) ? muOf(s.lat, s.cmd, s.b0) : mu;
                s.msh = SunDiary.get(g, SunDiary.MSH);
                double sp = SunDiary.get(g, SunDiary.SPOTS);
                s.spots = Double.isNaN(sp) ? 0 : (int) Math.round(sp);
                s.extent = SunDiary.get(g, SunDiary.EXTENT);
                s.leadLat = SunDiary.get(g, SunDiary.LEAD_LAT);
                s.leadLon = SunDiary.get(g, SunDiary.LEAD_LON);
                s.alt = e.alt;
                s.usable = s.mu >= MIN_MU && (Double.isNaN(s.alt) || s.alt >= MIN_ALT);
                s.day = di;
                s.group = gi;
                today.add(s);
            }
            // each of today's groups to the open track it best continues: NOAA's numbers first, then the nearest
            List<double[]> pairs = new ArrayList<double[]>();
            for (int i = 0; i < today.size(); i++) {
                Sighting s = today.get(i);
                for (int k = 0; k < all.size(); k++) {
                    double d = distance(all.get(k), s);
                    if (!Double.isNaN(d)) pairs.add(new double[]{d, i, k});
                }
            }
            Collections.sort(pairs, new Comparator<double[]>() {
                @Override
                public int compare(double[] a, double[] b) {
                    return Double.compare(a[0], b[0]);
                }
            });
            boolean[] sUsed = new boolean[today.size()], kUsed = new boolean[all.size()];
            for (double[] p : pairs) {
                int i = (int) p[1], k = (int) p[2];
                if (sUsed[i] || kUsed[k]) continue;
                sUsed[i] = kUsed[k] = true;
                add(all.get(k), today.get(i));
            }
            for (int i = 0; i < today.size(); i++) {
                if (sUsed[i]) continue;
                Track k = new Track();
                add(k, today.get(i));
                all.add(k);
            }
        }
        // the groups NOAA hasn't numbered get letters, in the order they were first seen
        char next = 'A';
        for (Track k : all) {
            if (k.noaa > 0) continue;
            k.letter = next;
            if (next < 'Z') next++;
        }
        return all;
    }

    /** {P, B0, L0} of a day: as kept (3.11's diary) or worked out from its moment (an older one). */
    static double[] sunOf(SunDiary.Entry e) {
        if (!Double.isNaN(e.l0) && !Double.isNaN(e.b0)) return new double[]{e.p, e.b0, e.l0};
        return SunGeo.physical(Astro.jdTt(Astro.jdUtc(e.ms)));
    }

    /** How near the disk's middle a place on the Sun is (mu: 1 in the middle, 0 at the edge). */
    static double muOf(double lat, double cmd, double b0) {
        return Math.sin(b0 * DEG) * Math.sin(lat * DEG) + Math.cos(b0 * DEG) * Math.cos(lat * DEG) * Math.cos(cmd * DEG);
    }

    /**
     * How well a sighting continues a track (smaller nearer; NaN: it can't): the same NOAA number within 16 days first
     * (-1), different numbers never; else the angle on the Sun from where the track's last sighting is carried by the law,
     * for the group's middle (which may shift by up to half the group's length as its spots are born or die) or for its
     * leading spot (which keeps going), whichever is nearer. 3.12: within those limits (the latitude's wider near the
     * edge, {@link #latLimit}) the nearest is the one whose differences are fewest times what they should be
     * ({@link #rank}): near the edge a degree of latitude counts for less than a degree of longitude.
     */
    static double distance(Track k, Sighting s) {
        Sighting last = k.last();
        double dt = (s.ms - last.ms) / DAY_MS;
        if (dt <= 0.02) return Double.NaN;
        if (s.noaa > 0 && k.noaa > 0) return s.noaa == k.noaa && dt <= NOAA_DAYS ? -1 + dt / 100 : Double.NaN;
        if (dt > MATCH_DAYS) return Double.NaN;
        double lim = MATCH_LON + MATCH_GROW * dt, half = 0, latLim = latLimit(s, last);
        if (!Double.isNaN(last.extent)) half = Math.max(half, last.extent / 2);
        if (!Double.isNaN(s.extent)) half = Math.max(half, s.extent / 2);
        double d = Double.NaN;
        double pred = last.lon + (law(last.lat) - SunGeo.CARRINGTON_RATE) * dt, dLat = Math.abs(s.lat - last.lat);
        double dLon = MoonGeo.norm180(s.lon - pred);
        if (dLat <= latLim && Math.abs(dLon) <= lim + half) d = rank(s, last, dt, dLat, dLon);
        if (!Double.isNaN(s.leadLon) && !Double.isNaN(s.leadLat) && !Double.isNaN(last.leadLon) && !Double.isNaN(last.leadLat)) {
            double lead = last.leadLon + (law(last.leadLat) - SunGeo.CARRINGTON_RATE) * dt, dLead = Math.abs(s.leadLat - last.leadLat);
            double dLeadLon = MoonGeo.norm180(s.leadLon - lead);
            if (dLead <= latLim && Math.abs(dLeadLon) <= lim) {
                double dl = rank(s, last, dt, dLead, dLeadLon);
                if (Double.isNaN(d) || dl < d) d = dl;
            }
        }
        return d;
    }

    /**
     * 3.12: how many times what they should be two sightings {@code dt} days apart differ by, in latitude {@code dLat} and
     * in longitude {@code dLon} (degrees, from where the turn carries the earlier one): the group's own wandering and
     * changes, the place in the picture (worse towards the edge) and, in latitude, the two pictures' turns.
     */
    static double rank(Sighting s, Sighting last, double dt, double dLat, double dLon) {
        double ea = Math.sin(Math.min(90, Math.abs(s.cmd)) * DEG), eb = Math.sin(Math.min(90, Math.abs(last.cmd)) * DEG);
        double ga = S_GEOMETRY / Math.max(0.2, s.mu), gb = S_GEOMETRY / Math.max(0.2, last.mu);
        double sLat = Math.sqrt(S_LAT * S_LAT + WANDER_LAT * WANDER_LAT * dt + TURN * TURN * (ea * ea + eb * eb));
        double sLon = Math.sqrt(S_GROUP * S_GROUP + WANDER_LON * WANDER_LON * dt + ga * ga + gb * gb);
        return Math.hypot(dLat / sLat, dLon * Math.cos(s.lat * DEG) / sLon);
    }

    /**
     * 3.12: how far apart in latitude two sightings of one group may be (degrees): {@link #MATCH_LAT}, or near the edge
     * three sigma of what their two pictures' turns ({@link #TURN}) can do there together, if that's more.
     */
    static double latLimit(Sighting a, Sighting b) {
        double ea = Math.sin(Math.min(90, Math.abs(a.cmd)) * DEG), eb = Math.sin(Math.min(90, Math.abs(b.cmd)) * DEG);
        return Math.max(MATCH_LAT, TURN_MATCH * TURN * Math.hypot(ea, eb));
    }

    /** A sighting onto a track: its longitude unwrapped along it, its clock the track's. */
    static void add(Track k, Sighting s) {
        if (!k.seen.isEmpty()) {
            Sighting f = k.first();
            s.lon = f.lon + MoonGeo.norm180(s.lon - f.lon);
            if (!Double.isNaN(s.leadLon)) s.leadLon = f.lon + MoonGeo.norm180(s.leadLon - f.lon);
            s.t = (s.ms - f.ms) / DAY_MS;
        } else {
            s.t = 0;
            if (!Double.isNaN(s.leadLon)) s.leadLon = s.lon + MoonGeo.norm180(s.leadLon - s.lon);
        }
        k.seen.add(s);
        if (s.noaa > 0) k.noaa = s.noaa;
    }

    /**
     * A group born on the disk: first seen well inside it, where a day of the diary up to three days before would have
     * shown it had it been there. Its first day or two run fast (young groups' spots spread apart), so they're left out
     * when enough is left.
     */
    static void young(Track k, List<SunDiary.Entry> days) {
        Sighting f = k.first();
        if (f.cmd < -55) return;
        boolean empty = false;
        for (SunDiary.Entry e : days) {
            double dt = (f.ms - e.ms) / DAY_MS;
            if (dt < 0.5 || dt > 3) continue;
            double[] sun = sunOf(e);
            double cmd = MoonGeo.norm180(f.lon - (law(f.lat) - SunGeo.CARRINGTON_RATE) * dt - sun[2]);
            if (cmd > -60 && cmd < 60) empty = true;
        }
        if (!empty) return;
        int left = 0;
        double t0 = Double.NaN, t1 = Double.NaN;
        for (Sighting s : k.seen) {
            if (s.t < YOUNG_DAYS || !s.usable) continue;
            left++;
            if (Double.isNaN(t0)) t0 = s.t;
            t1 = s.t;
        }
        k.newborn = true;
        if (left < 2 || t1 - t0 < 3) return;
        for (Sighting s : k.seen) if (s.t < YOUNG_DAYS) s.young = true;
    }

    /** The track's turn: the middle's line, its flags, the leading spot's line if it's changing; Galileo's test. */
    static void measure(Track k) {
        edges(k);
        k.middle = fit(k, false);
        k.fit = k.middle;
        if (k.middle == null) return;
        // flags: the area or the length jumping, or 3 sigma off the line
        List<Double> areas = new ArrayList<Double>(), lengths = new ArrayList<Double>();
        int usable = 0;
        for (Sighting s : k.seen) {
            if (!counts(s)) continue;
            usable++;
            if (!Double.isNaN(s.msh) && s.msh > 0) areas.add(s.msh);
            if (!Double.isNaN(s.extent)) lengths.add(s.extent);
        }
        double area = median(areas), length = median(lengths);
        int flagged = 0;
        for (Sighting s : k.seen) {
            if (!counts(s)) continue;
            boolean f = s.clipped;
            if (!Double.isNaN(area) && !Double.isNaN(s.msh) && s.msh > 0 && (s.msh > AREA_JUMP * area || s.msh < area / AREA_JUMP)) f = true;
            if (!Double.isNaN(length) && !Double.isNaN(s.extent) && Math.abs(s.extent - length) > EXTENT_JUMP) f = true;
            s.flagged = f;
            if (f) flagged++;
        }
        k.changing = usable >= 3 && flagged > FLAGGED_SHARE * usable;
        if (k.changing) {
            // the leading spot keeps going when the trailing ones die
            k.trusted = false;
            Fit lf = fit(k, true);
            k.lead = lf;
            if (lf != null) {
                int off = 0, n = 0;
                for (Sighting s : k.seen) {
                    if (!counts(s) || Double.isNaN(s.leadLon)) continue;
                    n++;
                    double res = s.leadLon - (lf.a + lf.b * (s.t - lf.tMid));
                    if (Math.abs(res) > CLIP * Math.max(sigma(s), Math.sqrt(lf.chi2) * sigma(s))) off++;
                }
                if (lf.n >= 2 && off <= FLAGGED_SHARE * n) {
                    k.fit = lf;
                    k.trusted = true;
                }
            }
        }
        k.height = height(k, k.fit);
    }

    /**
     * The sightings cut short by the edge: 60° or more out, and its area 2.5 times smaller or its length 4° shorter than
     * at its nearest sighting (in time) nearer the middle. The spots past the 70° where spots are looked for are lost
     * there, so what's left is the part inside: its middle and leading spot are a trailing part's, and taken as the group
     * they read as a group that changed shape (the robots' fortnight on 11 December 2026: the -12° group, its leader
     * lost 68° out, timed 10% slow on a "leading spot" that was its follower). A group already small on the day before
     * (AR 4581, its trailing spots dead) isn't cut: it changed, and its flags say so.
     */
    static void edges(Track k) {
        for (Sighting s : k.seen) s.cut = false;
        for (Sighting s : k.seen) {
            if (!counts(s) || !nearEdge(s)) continue;
            Sighting ref = null;
            for (Sighting o : k.seen) {
                if (o == s || !counts(o) || nearEdge(o)) continue;
                if (ref == null || Math.abs(o.t - s.t) < Math.abs(ref.t - s.t)) ref = o;
            }
            if (ref == null) continue;
            boolean fell = !Double.isNaN(ref.msh) && ref.msh > 0 && !Double.isNaN(s.msh) && s.msh > 0 && s.msh < ref.msh / AREA_JUMP
                    || !Double.isNaN(ref.extent) && !Double.isNaN(s.extent) && s.extent < ref.extent - EXTENT_JUMP;
            if (fell) s.cut = true;
        }
    }

    /** Its far end (half its length on from its middle, towards the nearer edge) 60° or more out. */
    static boolean nearEdge(Sighting s) {
        double half = Double.isNaN(s.extent) ? 0 : s.extent / 2;
        return muOf(s.lat, s.cmd + (s.cmd < 0 ? -half : half), s.b0) < EDGE_MU;
    }

    /** A sighting counts for the turn: near enough the middle, the Sun high enough, not a newborn's first day, not cut by the edge. */
    static boolean counts(Sighting s) {
        return s.usable && !s.young && !s.cut;
    }

    /** A sighting's longitude error (degrees): the group's own changes and the geometry's, worse towards the edge. */
    static double sigma(Sighting s) {
        double g = S_GEOMETRY / Math.max(0.2, s.mu);
        return Math.sqrt(S_GROUP * S_GROUP + g * g);
    }

    /** The weighted line through the track's longitudes (the leading spot's if {@code leader}), clipped; null if under two days' worth. */
    static Fit fit(Track k, boolean leader) {
        List<Sighting> use = new ArrayList<Sighting>();
        for (Sighting s : k.seen) {
            if (!counts(s)) continue;
            if (leader && (Double.isNaN(s.leadLon) || Double.isNaN(s.leadLat))) continue;
            use.add(s);
        }
        if (use.size() < 2) return null;
        int n = use.size();
        double[] t = new double[n], y = new double[n], w = new double[n], lat = new double[n];
        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) {
            Sighting s = use.get(i);
            t[i] = s.t;
            y[i] = leader ? s.leadLon : s.lon;
            lat[i] = leader ? s.leadLat : s.lat;
            double sg = sigma(s);
            w[i] = 1 / (sg * sg);
            keep[i] = true;
            if (!leader) s.clipped = false;
        }
        double[] L = line(t, y, w, keep);
        if (L == null) return null;
        // two passes of 3-sigma clipping: each off by more than three times its own error (or the typical scatter, if
        // bigger) left out, the worst first, never below three sightings or more than a third of them
        for (int pass = 0; pass < CLIP_PASSES; pass++) {
            int used = 0;
            for (boolean b : keep) if (b) used++;
            if (used < 4) break;
            List<Double> r2 = new ArrayList<Double>();
            for (int i = 0; i < n; i++) {
                if (!keep[i]) continue;
                double r = y[i] - (L[0] + L[1] * (t[i] - L[2]));
                r2.add(r * r);
            }
            double typical = Math.sqrt(median(r2));
            List<double[]> off = new ArrayList<double[]>();
            for (int i = 0; i < n; i++) {
                if (!keep[i]) continue;
                double r = Math.abs(y[i] - (L[0] + L[1] * (t[i] - L[2]))), lim = CLIP * Math.max(1 / Math.sqrt(w[i]), typical);
                if (r > lim) off.add(new double[]{r / lim, i});
            }
            if (off.isEmpty()) break;
            Collections.sort(off, new Comparator<double[]>() {
                @Override
                public int compare(double[] a, double[] b) {
                    return Double.compare(b[0], a[0]);
                }
            });
            int floor = Math.max(3, n - n / 3);
            for (double[] o : off) {
                if (used <= floor) break;
                keep[(int) o[1]] = false;
                used--;
            }
            double[] L2 = line(t, y, w, keep);
            if (L2 == null) break;
            L = L2;
        }
        Fit f = new Fit();
        f.leader = leader;
        f.a = L[0];
        f.b = L[1];
        f.tMid = L[2];
        f.chi2 = L[4];
        f.sb = Math.sqrt(L[3] * Math.max(1, f.chi2));
        double t0 = Double.MAX_VALUE, t1 = -Double.MAX_VALUE, sl = 0;
        for (int i = 0; i < n; i++) {
            if (!keep[i]) {
                if (!leader) use.get(i).clipped = true;
                continue;
            }
            f.n++;
            t0 = Math.min(t0, t[i]);
            t1 = Math.max(t1, t[i]);
            sl += lat[i];
        }
        f.span = t1 - t0;
        f.lat = sl / f.n;
        f.omega = SunGeo.CARRINGTON_RATE + f.b;
        f.earth = earth(k.first().ms + Math.round(f.tMid * DAY_MS));
        f.synodic = f.omega - f.earth;
        f.tSid = 360 / f.omega;
        f.tSyn = 360 / f.synodic;
        f.formal = f.sb / f.synodic;
        f.ref = law(f.lat);
        f.refSid = 360 / f.ref;
        f.refSyn = 360 / (f.ref - f.earth);
        f.off = f.tSyn / f.refSyn - 1;
        if (f.span < 0.5) return null;
        return f;
    }

    /**
     * Weighted least squares for {@code y = a + b (t - tMid)}: {a, b, tMid, the variance of b, the reduced chi-square
     * (1 with only two points)}; null if fewer than two points or all at one time.
     */
    static double[] line(double[] t, double[] y, double[] w, boolean[] keep) {
        double sw = 0, st = 0, sy = 0;
        int n = 0;
        for (int i = 0; i < t.length; i++) {
            if (!keep[i]) continue;
            sw += w[i];
            st += w[i] * t[i];
            sy += w[i] * y[i];
            n++;
        }
        if (n < 2 || !(sw > 0)) return null;
        double tm = st / sw, ym = sy / sw, stt = 0, sty = 0;
        for (int i = 0; i < t.length; i++) {
            if (!keep[i]) continue;
            double dt = t[i] - tm;
            stt += w[i] * dt * dt;
            sty += w[i] * dt * (y[i] - ym);
        }
        if (!(stt > 1e-12)) return null;
        double b = sty / stt, chi = 0;
        for (int i = 0; i < t.length; i++) {
            if (!keep[i]) continue;
            double r = y[i] - ym - b * (t[i] - tm);
            chi += w[i] * r * r;
        }
        return new double[]{ym, b, tm, 1 / stt, n > 2 ? chi / (n - 2) : 1};
    }

    /**
     * Galileo's test (his second letter to Welser, 1612): the spot's place across the picture, {@code x = cos(lat)
     * sin(cmd)} in the Sun's radii, fitted with {@code (1 + h) cos(lat) sin(w (t - t0))} for the turn w, the moment t0
     * it crossed the middle and the height h (Gauss-Newton). Wants a sighting 60° or more out and two within 35° of the
     * middle: the middle alone can't tell a bigger ball from a faster turn.
     */
    static Height height(Track k, Fit f) {
        if (f == null) return null;
        List<Sighting> use = new ArrayList<Sighting>();
        int out = 0, in = 0;
        double far = 0;
        for (Sighting s : k.seen) {
            if (!counts(s) || s.clipped && !f.leader) continue;
            if (f.leader && (Double.isNaN(s.leadLon) || Double.isNaN(s.leadLat))) continue;
            use.add(s);
            double c = Math.abs(cmdOf(s, f.leader));
            if (c >= HEIGHT_OUT) out++;
            if (c <= HEIGHT_IN) in++;
            far = Math.max(far, c);
        }
        if (use.size() < 4 || out < 1 || in < 2) return null;
        int n = use.size();
        double cl = Math.cos(f.lat * DEG);
        double[] t = new double[n], x = new double[n], w = new double[n];
        double w0 = f.synodic * DEG, t0s = 0, t0w = 0;
        for (int i = 0; i < n; i++) {
            Sighting s = use.get(i);
            double lat = f.leader ? s.leadLat : s.lat, cmd = cmdOf(s, f.leader);
            t[i] = s.t;
            x[i] = Math.cos(lat * DEG) * Math.sin(cmd * DEG);
            // the error across the picture: the place's (a third of a degree's worth) and the group's own changes
            double sl = cl * Math.cos(cmd * DEG) * S_GROUP * DEG, sp = 0.004 / Math.max(0.3, s.mu);
            w[i] = 1 / (sl * sl + sp * sp);
            t0s += w[i] * (s.t - cmd / f.synodic);
            t0w += w[i];
        }
        double om = w0, t0 = t0s / t0w, h = 0;
        double[][] cov = null;
        double chi = 0;
        for (int it = 0; it < 40; it++) {
            double[][] m = new double[3][4];
            chi = 0;
            for (int i = 0; i < n; i++) {
                double th = om * (t[i] - t0), sn = Math.sin(th), cs = Math.cos(th);
                double model = (1 + h) * cl * sn, r = x[i] - model;
                double[] j = {(1 + h) * cl * cs * (t[i] - t0), -(1 + h) * cl * cs * om, cl * sn};
                for (int a = 0; a < 3; a++) {
                    for (int b = 0; b < 3; b++) m[a][b] += w[i] * j[a] * j[b];
                    m[a][3] += w[i] * j[a] * r;
                }
                chi += w[i] * r * r;
            }
            cov = invert3(m);
            if (cov == null) return null;
            double dom = 0, dt0 = 0, dh = 0;
            for (int b = 0; b < 3; b++) {
                dom += cov[0][b] * m[b][3];
                dt0 += cov[1][b] * m[b][3];
                dh += cov[2][b] * m[b][3];
            }
            // small steps: the fit starts near (the line's turn, no height)
            dh = Math.max(-0.2, Math.min(0.2, dh));
            dom = Math.max(-0.3 * om, Math.min(0.3 * om, dom));
            dt0 = Math.max(-2, Math.min(2, dt0));
            om += dom;
            t0 += dt0;
            h += dh;
            if (Math.abs(dh) < 1e-7 && Math.abs(dom) < 1e-9 && Math.abs(dt0) < 1e-7) break;
        }
        if (cov == null || !(om > 0)) return null;
        Height ht = new Height();
        ht.n = n;
        ht.h = h;
        double scale = n > 3 ? Math.max(1, chi / (n - 3)) : 1;
        ht.sh = Math.sqrt(Math.max(0, cov[2][2]) * scale);
        ht.farthest = far;
        ht.synodic = om / DEG;
        ht.t0 = t0;
        // the speed across the picture between sightings up to three days apart, against the middle's
        for (int i = 0; i + 1 < n; i++) {
            double dt = t[i + 1] - t[i];
            if (dt <= 0 || dt > 3.2) continue;
            double v = (x[i + 1] - x[i]) / dt / (cl * om);
            ht.speeds.add(new double[]{(x[i] + x[i + 1]) / 2 / cl, v});
        }
        return ht;
    }

    /** A sighting's distance from the middle meridian (degrees), of its middle or its leading spot. */
    static double cmdOf(Sighting s, boolean leader) {
        return leader ? MoonGeo.norm180(s.leadLon - s.l0) : s.cmd;
    }

    /** Inverts the 3 x 3 left part of {@code m} (rows of four); null if singular. */
    static double[][] invert3(double[][] m) {
        double[][] a = new double[3][6];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) a[i][j] = m[i][j];
            a[i][3 + i] = 1;
        }
        for (int c = 0; c < 3; c++) {
            int p = c;
            for (int r = c + 1; r < 3; r++) if (Math.abs(a[r][c]) > Math.abs(a[p][c])) p = r;
            if (Math.abs(a[p][c]) < 1e-300) return null;
            double[] tmp = a[c];
            a[c] = a[p];
            a[p] = tmp;
            double d = a[c][c];
            for (int k = 0; k < 6; k++) a[c][k] /= d;
            for (int r = 0; r < 3; r++) {
                if (r == c) continue;
                double f = a[r][c];
                for (int k = 0; k < 6; k++) a[r][k] -= f * a[c][k];
            }
        }
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) System.arraycopy(a[i], 3, out[i], 0, 3);
        return out;
    }

    /**
     * Groups come back round the far side: a track starting 20 to 34 days after another ended, within 5° of its latitude
     * and 12° of where its turn carries its longitude (on Carrington's map, which turns with the Sun), nearest first.
     */
    static void backRound(List<Track> tracks) {
        List<double[]> pairs = new ArrayList<double[]>();
        for (int i = 0; i < tracks.size(); i++) {
            Track old = tracks.get(i);
            Sighting a = old.last();
            for (int j = 0; j < tracks.size(); j++) {
                if (i == j) continue;
                Sighting b = tracks.get(j).first();
                double dt = (b.ms - a.ms) / DAY_MS;
                if (dt < BACK_FROM || dt > BACK_TO) continue;
                double lat = old.lat();
                double rate = backRate(old, lat);
                double pred = a.lon + (rate - SunGeo.CARRINGTON_RATE) * dt;
                double dLat = Math.abs(b.lat - lat), dLon = Math.abs(MoonGeo.norm180(b.lon - pred));
                if (dLat <= BACK_LAT && dLon <= BACK_LON) pairs.add(new double[]{Math.hypot(dLat, dLon), i, j});
            }
        }
        Collections.sort(pairs, new Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                return Double.compare(a[0], b[0]);
            }
        });
        boolean[] from = new boolean[tracks.size()], to = new boolean[tracks.size()];
        for (double[] p : pairs) {
            int i = (int) p[1], j = (int) p[2];
            if (from[i] || to[j]) continue;
            from[i] = to[j] = true;
            tracks.get(j).back = tracks.get(i);
        }
    }

    /**
     * The turn that carries a group round the far side (degrees a day): its own and the law's, each counted by how sure
     * it is (its fit's error; the law's {@link #LAW_SCATTER}, how far real groups stray from it). 3.12: a group seen on
     * three days only can be measured 0.6° a day fast, and 25 days of that put it 13° from where it came back (the robot's
     * fortnight of 12 December 2026); a group followed for a week or more still goes by its own turn.
     */
    static double backRate(Track k, double lat) {
        double law = law(lat);
        if (k.fit == null || !k.trusted || !(k.fit.sb > 0)) return law;
        double wFit = 1 / (k.fit.sb * k.fit.sb), wLaw = 1 / (LAW_SCATTER * LAW_SCATTER);
        return (wFit * k.fit.omega + wLaw * law) / (wFit + wLaw);
    }

    /** The best-measured track: trusted before not, then the smallest formal error. */
    static Track best(List<Track> tracks) {
        Track b = null;
        for (Track k : tracks) {
            if (k.fit == null || k.fit.span < 1) continue;
            if (b == null || (k.trusted && !b.trusted) || (k.trusted == b.trusted && k.fit.formal < b.fit.formal)) b = k;
        }
        return b;
    }

    /** {@code A + B sin² latitude} over the measured tracks, each weighted by its error and the groups' own scatter. */
    static Curve curve(List<Track> tracks) {
        double s00 = 0, s01 = 0, s11 = 0, r0 = 0, r1 = 0;
        int n = 0;
        List<double[]> pts = new ArrayList<double[]>();
        for (Track k : tracks) {
            if (k.fit == null || !k.trusted || k.fit.span < 3) continue;
            double s = Math.sin(k.fit.lat * DEG), x = s * s, w = 1 / (k.fit.sb * k.fit.sb + LAW_SCATTER * LAW_SCATTER);
            s00 += w;
            s01 += w * x;
            s11 += w * x * x;
            r0 += w * k.fit.omega;
            r1 += w * x * k.fit.omega;
            pts.add(new double[]{x, k.fit.omega, w});
            n++;
        }
        double det = s00 * s11 - s01 * s01;
        if (n < 2 || !(det > 1e-12)) return null;
        Curve c = new Curve();
        c.n = n;
        c.a = (s11 * r0 - s01 * r1) / det;
        c.b = (s00 * r1 - s01 * r0) / det;
        double chi = 0;
        for (double[] p : pts) {
            double r = p[1] - c.a - c.b * p[0];
            chi += p[2] * r * r;
        }
        double scale = n > 2 ? Math.max(1, chi / (n - 2)) : 1;
        c.sa = Math.sqrt(s11 / det * scale);
        c.sb = Math.sqrt(s00 / det * scale);
        return c;
    }

    /** The race: of the well-measured tracks, the two farthest apart in latitude (12° or more). */
    static Race race(List<Track> tracks) {
        Race best = null;
        double gap = 0;
        for (Track a : tracks) {
            if (!sure(a)) continue;
            for (Track b : tracks) {
                if (a == b || !sure(b)) continue;
                double la = Math.abs(a.fit.lat), lb = Math.abs(b.fit.lat);
                if (la >= lb) continue;
                double g = lb - la;
                if (g < RACE_LAT || g <= gap) continue;
                gap = g;
                best = new Race();
                best.low = a;
                best.high = b;
            }
        }
        return best;
    }

    /** Measured well enough for the race: trusted, its turn known to 1.5%. */
    static boolean sure(Track k) {
        return k.fit != null && k.trusted && k.fit.formal <= RACE_FORMAL && k.fit.span >= 3;
    }

    /** The Sky Hunt cards the diary earns. */
    static void cards(Report r) {
        boolean spin = false, five = false, two = false, cross = false, gal = false, back = false;
        for (Track k : r.tracks) {
            Fit f = k.fit;
            if (f != null && f.span >= 3 && f.tSyn >= 20 && f.tSyn <= 35) spin = true;
            if (f != null && f.span >= 3 && Math.abs(f.off) <= CARD5 && f.formal <= CARD5_FORMAL) five = true;
            if (f != null && k.trusted && Math.abs(f.off) <= CARD2 && f.formal <= CARD2_FORMAL && f.n >= CARD2_SIGHTINGS && f.span >= CARD2_DAYS) two = true;
            if (k.crossing()) cross = true;
            if (k.height != null && k.height.proves()) gal = true;
            if (k.back != null) back = true;
        }
        if (spin) r.cards.add("day:spin");
        if (five) r.cards.add("day:spin5");
        if (two) r.cards.add("day:spin2");
        if (cross) r.cards.add("day:crossing");
        if (gal) r.cards.add("day:galileo");
        if (back) r.cards.add("day:return");
        if (r.race != null && r.race.equatorWins()) r.cards.add("day:race");
        if (r.curve != null && r.curve.falls()) r.cards.add("day:carrington");
    }

    static double median(List<Double> v) {
        if (v.isEmpty()) return Double.NaN;
        double[] a = new double[v.size()];
        for (int i = 0; i < a.length; i++) a[i] = v.get(i);
        Arrays.sort(a);
        int n = a.length;
        return n % 2 == 1 ? a[n / 2] : (a[n / 2 - 1] + a[n / 2]) / 2;
    }

    // ------------------------------------------------------------------------------------------------
    // the words

    /**
     * What a track says, Galileo's way first (across so far in so many days), then measured day by day: "AR 4579 crossed
     * 160° of the Sun in 12 days, so the Sun turns once in about 27 days as we see it. Measured day by day: 26.7 days (24.9
     * days really: ...). The textbook says 27.02. You're 1.0% off! Galileo got about a month."
     */
    public static String words(Track k) {
        Fit f = k.fit;
        if (f == null) {
            return String.format(Locale.US, "%s: seen on %s. Catch it again three or more days later and you'll see how far the Sun has carried it.",
                    k.name(), k.seen.size() == 1 ? "one day" : k.seen.size() + " days too close together");
        }
        double days = k.days(), deg = Math.abs(k.crossed());
        String really = String.format(Locale.US, "%.1f days really: the Earth moves on round the Sun meanwhile, so the Sun turns a bit further to face "
                + "us again", f.tSid);
        StringBuilder sb = new StringBuilder();
        if (days >= 2 && deg >= 20) {
            sb.append(String.format(Locale.US, "%s crossed %.0f° of the Sun in %s, so the Sun turns once in about %.0f days as we see it. Measured day "
                    + "by day: %.1f days (%s).", k.name(), deg, daysWords(days), 360 * days / deg, f.tSyn, really));
        } else {
            sb.append(String.format(Locale.US, "%s: the Sun turns once in %.1f days as we see it (%s).", k.name(), f.tSyn, really));
        }
        sb.append(String.format(Locale.US, " The textbook says %.2f.", f.refSyn));
        double off = Math.abs(f.off) * 100;
        if (off <= 2) sb.append(String.format(Locale.US, " You're %s off!", pct(off)));
        else if (off <= 5) sb.append(String.format(Locale.US, " You're %s off: close!", pct(off)));
        else sb.append(String.format(Locale.US, " You're %s off: %s", pct(off), k.changing
                ? "this group changed shape as it went, which fools the measurement." : "more days will pin it down."));
        sb.append(" Galileo got about a month.");
        return sb.toString();
    }

    /** "0.1%", "3%". */
    static String pct(double p) {
        return p < 9.95 ? String.format(Locale.US, "%.1f%%", p) : String.format(Locale.US, "%.0f%%", p);
    }

    /** "12 days", "3.5 days", "1 day". */
    static String daysWords(double d) {
        if (Math.abs(d - Math.rint(d)) < 0.15) {
            long n = Math.round(d);
            return n == 1 ? "1 day" : n + " days";
        }
        return String.format(Locale.US, "%.1f days", d);
    }

    /** How sure: "give or take 0.2 days (the turn known to 0.8%), from 5 days' sightings over 8 days". */
    public static String sureWords(Track k) {
        Fit f = k.fit;
        if (f == null) return "";
        return String.format(Locale.US, "Give or take %.1f %s: %d %s over %s%s%s.", f.tSyn * f.formal, f.tSyn * f.formal < 0.95 ? "of a day" : "days", f.n,
                f.n == 1 ? "sighting" : "sightings", daysWords(f.span), f.leader ? ", measured on its leading spot (its trailing spots changed)" : "",
                k.changing && !k.trusted ? ", but it changed shape too much to count for the 2% card" : "");
    }

    /** The race in words, or "" if there's none. */
    public static String raceWords(Race r) {
        if (r == null) return "";
        Fit a = r.low.fit, b = r.high.fit;
        String la = latWords(a.lat), lb = latWords(b.lat);
        if (r.equatorWins()) {
            double gain = (a.omega - b.omega) * a.tSid;
            return String.format(Locale.US, "The equator wins! %s at %s turns once in %.1f days; %s at %s takes %.1f. The Sun isn't solid: near "
                            + "its equator it turns faster, gaining about %.0f° on %s every turn. Christoph Scheiner timed spots at 25 to 28 days in 1630 "
                            + "and never knew why they didn't agree; Richard Carrington found out in 1863.", r.low.name(), la, a.tSid, r.high.name(), lb,
                    b.tSid, gain, lb);
        }
        return String.format(Locale.US, "This time %s at %s turned faster (%.1f days) than %s at %s (%.1f days): groups drift a little on their own. "
                + "Near the equator the Sun should win: measure more groups and it will.", r.high.name(), lb, b.tSid, r.low.name(), la, a.tSid);
    }

    /** "15° north". */
    static String latWords(double lat) {
        return Math.abs(lat) < 0.5 ? "the equator" : String.format(Locale.US, "%.0f° %s", Math.abs(lat), lat >= 0 ? "north" : "south");
    }

    /** Galileo's proof in words, or "" if no group has been caught far enough out yet. */
    public static String galileoWords(Track k) {
        if (k == null || k.height == null) return "";
        Height h = k.height;
        if (h.proves()) {
            return String.format(Locale.US, "Galileo's proof: %s slowed and squeezed as it neared the edge, exactly as a spot painted on a turning "
                    + "ball does. Its height above the Sun came out %.0f%% of the radius, give or take %.0f%%: if it floated even a twentieth of the "
                    + "Sun's width up (10%%), you'd see it. So it's on the Sun.", k.name(), 100 * h.h, 100 * h.sh);
        }
        return String.format(Locale.US, "%s's height above the Sun: %.0f%% of the radius, give or take %.0f%%: not sure enough yet to rule out "
                + "Galileo's twentieth of the width. Catch it again near the edge.", k.name(), 100 * h.h, 100 * h.sh);
    }

    /** The whole curve in words, or "" if too few groups. */
    public static String curveWords(Curve c) {
        if (c == null || c.n < 3) return "";
        return String.format(Locale.US, "Your %d groups: %.2f %+.2f sin² latitude degrees a day (give or take %.2f). Mount Wilson's 62 years of spots "
                + "say 14.52 - 2.84 sin²%s", c.n, c.a, c.b, c.sb, c.falls() ? ": the Sun's turn falls off away from its equator, as Carrington found." : ".");
    }

    // ------------------------------------------------------------------------------------------------
    // what's needed next

    /**
     * What to shoot next, for the cards still to come: "One more clear day after Tuesday gets you within 2%: AR 4579 is
     * on the Sun's face until about Saturday."
     */
    public static String next(Report r, long nowMs, TimeZone tz) {
        if (r.tracks.isEmpty()) {
            return "Shoot the Sun on two clear days three or more days apart, and your diary will measure how fast it turns, as Galileo did in 1612.";
        }
        boolean two = r.has("day:spin2");
        // the open tracks: their group still on the Sun's face from tomorrow
        Track pick = null;
        double pickEnd = 0;
        for (Track k : r.tracks) {
            Sighting last = k.last();
            if (nowMs - last.ms > 6 * DAY_MS) continue;
            double end = onFaceUntil(k, nowMs);
            if (end <= nowMs + 0.6 * DAY_MS) continue;
            if (pick == null || score(k) > score(pick)) {
                pick = k;
                pickEnd = end;
            }
        }
        if (pick == null) {
            Track gone = null;
            for (Track k : r.tracks) if (k.fit != null && (gone == null || k.last().ms > gone.last().ms)) gone = k;
            String back = "";
            if (gone != null && !r.has("day:return")) {
                long due = returnsAt(gone);
                if (due > nowMs) back = String.format(Locale.US, " %s should come back round the left-hand (east) edge about %s: catch it to show the Sun goes "
                        + "all the way round.", gone.name(), date(due, tz));
            }
            return "Your groups have gone round the far side. Shoot today's: new ones come round the left-hand edge every few days." + back;
        }
        Fit f = pick.fit;
        String until = String.format(Locale.US, "%s is on the Sun's face until about %s.", pick.name(), weekday((long) pickEnd, tz));
        if (f == null) {
            long from = pick.last().ms + Math.round(3 * DAY_MS);
            if (from > pickEnd) return String.format(Locale.US, "Shoot %s again before it goes round the right-hand edge about %s: the more days apart, the better.",
                    pick.name(), weekday((long) pickEnd, tz));
            return String.format(Locale.US, "Shoot %s again from %s on (three days or more after the first): the Sun will have carried it about %.0f° across. %s",
                    pick.name(), weekday(from, tz), 3 * (law(pick.lat()) - earth(nowMs)), until);
        }
        if (!two && pick.trusted) {
            for (int extra = 1; extra <= 3; extra++) {
                long day = firstDay(pick, extra, nowMs, (long) pickEnd);
                if (day < 0) continue;
                String what = extra == 1 ? "One more clear day" : extra == 2 ? "Two more clear days" : "Three more clear days";
                long tomorrow = nowMs + Math.round(DAY_MS);
                String after = day - tomorrow < DAY_MS / 2 ? "" : " after " + weekday(day - Math.round(DAY_MS), tz);
                if (extra > 1) after = after.isEmpty() ? "" : ", the last" + after + ",";
                return String.format(Locale.US, "%s%s %s you within 2%%: %s", what, after, extra == 1 ? "gets" : "get", until);
            }
        }
        if (!r.has("day:galileo")) {
            return String.format(Locale.US, "For Galileo's proof, catch %s far out, 60° or more from the middle (a day or two before it goes round the "
                    + "right-hand edge), as well as twice near the middle. %s", pick.name(), until);
        }
        return String.format(Locale.US, "Keep going: every clear day adds a group to your curve of the Sun's turn. %s", until);
    }

    /** How promising a track is for the cards: measured, near the middle, many sightings. */
    static double score(Track k) {
        return (k.fit != null ? 10 + k.fit.n - 100 * k.fit.formal : k.seen.size()) + (k.trusted ? 5 : 0);
    }

    /** When the track's group will be 70° from the middle on its way to the right-hand edge (Unix ms). */
    static double onFaceUntil(Track k, long nowMs) {
        Sighting last = k.last();
        double rate = (k.fit != null ? k.fit.omega : law(last.lat)) - earth(nowMs);
        // carried on until mu falls to MIN_MU
        for (double dt = 0; dt < 16; dt += 0.05) {
            double cmd = last.cmd + rate * dt;
            if (cmd > 0 && muOf(last.lat, cmd, last.b0) < MIN_MU) return last.ms + dt * DAY_MS;
        }
        return last.ms;
    }

    /** When the group comes back round the left-hand edge (Unix ms): its place on the Sun carried on by its turn (or the law's). */
    public static long returnsAt(Track k) {
        Sighting last = k.last();
        double rate = (k.fit != null && k.trusted ? k.fit.omega : law(last.lat)) - earth(last.ms);
        double toGo = MoonGeo.norm360(-80 - last.cmd);
        return last.ms + Math.round(toGo / rate * DAY_MS);
    }

    /**
     * The first whole day from tomorrow on that {@code extra} more clear days (the others before the group leaves) would
     * bring the track to the 2% card's bar: four or more sightings over six days, the turn known to 1%. -1 if none.
     */
    static long firstDay(Track k, int extra, long nowMs, long endMs) {
        Fit f = k.fit;
        if (f == null) return -1;
        long base = k.last().ms;
        int startK = (int) Math.max(1, Math.ceil((nowMs - base) / DAY_MS));
        int lastK = (int) Math.floor((endMs - base) / DAY_MS);
        for (int d = startK; d <= lastK; d++) {
            // the first extra day on day d, the rest as late as the group allows
            double[] ts = new double[extra];
            for (int e = 0; e < extra; e++) ts[e] = k.last().t + (e == 0 ? d : Math.max(d + e, lastK - (extra - 1 - e)));
            if (ts[extra - 1] > k.last().t + lastK) continue;
            if (meets(k, ts)) return base + Math.round(d * DAY_MS);
        }
        return -1;
    }

    /** Whether the track with sightings added at {@code ts} (days, its clock) would meet the 2% card's bar on its error. */
    static boolean meets(Track k, double[] ts) {
        Fit f = k.fit;
        double rateSyn = f.synodic;
        List<double[]> pts = new ArrayList<double[]>();
        for (Sighting s : k.seen) {
            if (!counts(s) || s.clipped) continue;
            double sg = sigma(s);
            pts.add(new double[]{s.t, 1 / (sg * sg)});
        }
        Sighting last = k.last();
        for (double t : ts) {
            double cmd = last.cmd + rateSyn * (t - last.t);
            double mu = muOf(last.lat, cmd, last.b0);
            if (mu < MIN_MU) return false;
            double g = S_GEOMETRY / mu;
            pts.add(new double[]{t, 1 / (S_GROUP * S_GROUP + g * g)});
        }
        double sw = 0, st = 0, t0 = Double.MAX_VALUE, t1 = -Double.MAX_VALUE;
        for (double[] p : pts) {
            sw += p[1];
            st += p[1] * p[0];
            t0 = Math.min(t0, p[0]);
            t1 = Math.max(t1, p[0]);
        }
        double tm = st / sw, stt = 0;
        for (double[] p : pts) stt += p[1] * (p[0] - tm) * (p[0] - tm);
        double sb = Math.sqrt(Math.max(1, f.chi2) / stt);
        return pts.size() >= CARD2_SIGHTINGS && t1 - t0 >= CARD2_DAYS && sb / rateSyn <= CARD2_FORMAL;
    }

    /** "Saturday". */
    static String weekday(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }

    /** "December 10". */
    static String date(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MMMM d", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }
}
