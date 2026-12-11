package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Mars goes backwards (3.12): a planet's loop against the stars, worked out day by day, and measured in the family's own
 * photos and in the Sky Window.
 * <p>
 * Most of the year Mars drifts east among the stars, a little each night. But round opposition, when the Earth passes
 * it on the inside lane, it stops, slides back west for a couple of months, stops again and carries on: a loop (the
 * puzzle that sank the Earth-centred universe; Copernicus 1543). The track comes from {@link Planets} (where it is,
 * light time included), day by day. A <b>station</b> is where it stops: where its right ascension stops changing (its
 * day-to-day step changes sign), found by halving the gap to an hour. That's where the path turns round on a chart
 * drawn north up, which is what the family sees; its ecliptic longitude stops within a day of it. The
 * <b>opposition</b> is where the planet is opposite the Sun in ecliptic longitude {@code λ} ({@code λ - λ☉ = 180°}), to
 * a minute; the <b>closest</b> is where its distance stops falling.
 * <p>
 * The stations and opposition use apparent places, as the almanacs do: the Sun's ({@link Foils#sunJ2000}) carries the
 * aberration of the Earth's motion, so the planet's gets it too ({@link #apparent}), on the J2000 ecliptic. Its place
 * among the stars (on the chart, in a photo, which the plate solution ties to the star catalogue) is the catalogue's
 * kind, without it.
 */
public final class PlanetLoop {
    private PlanetLoop() {}

    static final double DEG = Astro.DEG;
    /** Planets of {@link Planets#NAMES} that loop here: Mars and Jupiter. */
    public static final int MARS = 2, JUPITER = 3;
    /** The Earth-Moon barycentre's row in {@link Planets}' table (a few thousand km from the Earth: under 10" here). */
    static final int EARTH_ROW = 2;
    /** The speed of light in AU a day. */
    static final double C_AU_DAY = 173.1446327;
    /** A station is found to this (days: an hour), an opposition and the closest to this (a minute). */
    static final double STATION_TOL = 1 / 24.0, OPPOSITION_TOL = 1 / 1440.0;

    // ------------------------------------------------------------------------------------------------
    // The track

    /** One day of a planet's track. */
    public static final class Day {
        /** When (TT Julian date). */
        public double jdTt;
        /**
         * Its place among the catalogue's stars (J2000 unit vector, light time included), its right ascension and
         * declination, ecliptic longitude and latitude (degrees).
         */
        public double[] dir;
        public double raDeg, decDeg, lonDeg, latDeg;
        /** How far from the Earth and from the Sun (AU), and how bright (magnitude). */
        public double distAu, sunAu, mag;
    }

    /** Planet {@code k} at a TT Julian date, as seen from the Earth among the stars. */
    public static Day at(int k, double jdTt) {
        Planets.Seen s = Planets.seen(k, jdTt);
        Day d = new Day();
        d.jdTt = jdTt;
        d.dir = s.dir;
        double[] rd = Astro.raDec(d.dir);
        d.raDeg = rd[0] / DEG;
        d.decDeg = rd[1] / DEG;
        double[] el = ecliptic(d.dir);
        d.lonDeg = el[0];
        d.latDeg = el[1];
        d.distAu = s.distAu;
        d.sunAu = s.sunAu;
        d.mag = s.mag;
        return d;
    }

    /** Planet {@code k} once a day from {@code jd0} to {@code jd1} (TT Julian dates, both included). */
    public static List<Day> track(int k, double jd0, double jd1) {
        List<Day> out = new ArrayList<Day>();
        int n = (int) Math.floor(jd1 - jd0 + 1e-9);
        for (int i = 0; i <= n; i++) out.add(at(k, jd0 + i));
        return out;
    }

    /** Ecliptic longitude (0..360) and latitude of a J2000 equatorial direction (degrees), on the J2000 ecliptic. */
    public static double[] ecliptic(double[] v) {
        double ce = Math.cos(Planets.EPS), se = Math.sin(Planets.EPS);
        double x = v[0], y = ce * v[1] + se * v[2], z = -se * v[1] + ce * v[2];
        double lon = Math.atan2(y, x) / DEG;
        if (lon < 0) lon += 360;
        return new double[]{lon, Math.asin(Math.max(-1, Math.min(1, z / Math.sqrt(x * x + y * y + z * z)))) / DEG};
    }

    /** A J2000 equatorial direction from ecliptic longitude and latitude (degrees, J2000 ecliptic). */
    public static double[] fromEcliptic(double lonDeg, double latDeg) {
        double cl = Math.cos(latDeg * DEG), x = cl * Math.cos(lonDeg * DEG), y = cl * Math.sin(lonDeg * DEG), z = Math.sin(latDeg * DEG);
        double ce = Math.cos(Planets.EPS), se = Math.sin(Planets.EPS);
        return new double[]{x, ce * y - se * z, se * y + ce * z};
    }

    /** The Sun's apparent ecliptic longitude (degrees, J2000 ecliptic). */
    public static double sunLon(double jdTt) {
        return ecliptic(Foils.sunJ2000(jdTt))[0];
    }

    /**
     * A direction as it looks from the moving Earth: tipped towards where the Earth is heading by its speed over the
     * light's (up to 20.5", the aberration; Bradley 1729), the Earth's velocity from the planets' table.
     */
    static double[] apparent(double[] dir, double jdTt) {
        double[] a = Planets.helio(EARTH_ROW, jdTt - 0.5), b = Planets.helio(EARTH_ROW, jdTt + 0.5);
        double ce = Math.cos(Planets.EPS), se = Math.sin(Planets.EPS);
        // the Earth's velocity on the ecliptic (AU a day), turned to the equator, over the speed of light
        double vx = b[0] - a[0], vy = b[1] - a[1], vz = b[2] - a[2];
        double[] v = {vx / C_AU_DAY, (ce * vy - se * vz) / C_AU_DAY, (se * vy + ce * vz) / C_AU_DAY};
        double[] o = {dir[0] + v[0], dir[1] + v[1], dir[2] + v[2]};
        double n = Math.sqrt(o[0] * o[0] + o[1] * o[1] + o[2] * o[2]);
        return new double[]{o[0] / n, o[1] / n, o[2] / n};
    }

    /** A planet's ecliptic longitude (degrees). */
    public static double lon(int k, double jdTt) {
        return ecliptic(apparent(Planets.seen(k, jdTt).dir, jdTt))[0];
    }

    /** {@code a - b} folded into -180..180 (degrees). */
    static double wrap(double d) {
        d %= 360;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }

    /** How fast the longitude changes (degrees a day; negative: going backwards, west). */
    public static double rate(int k, double jdTt) {
        double h = 0.25;
        return wrap(lon(k, jdTt + h) - lon(k, jdTt - h)) / (2 * h);
    }

    /** The planet's apparent right ascension (degrees, J2000). */
    public static double ra(int k, double jdTt) {
        return Astro.raDec(apparent(Planets.seen(k, jdTt).dir, jdTt))[0] / DEG;
    }

    /** How fast its right ascension changes (degrees a day; negative: going backwards, west). */
    public static double raRate(int k, double jdTt) {
        double h = 0.25;
        return wrap(ra(k, jdTt + h) - ra(k, jdTt - h)) / (2 * h);
    }

    // ------------------------------------------------------------------------------------------------
    // Stations, the opposition, the closest

    /** What a loop's season holds. */
    public static final class Loop {
        public int planet;
        /** Its stations (TT Julian dates; the first turns it back, the second forward again), NaN if not in the window. */
        public double backJd = Double.NaN, forwardJd = Double.NaN;
        /** Opposite the Sun, and closest to the Earth (TT Julian dates; NaN: not in the window), and how close (AU). */
        public double oppositionJd = Double.NaN, closestJd = Double.NaN, closestAu = Double.NaN;
        /** Its longitude at the two stations (degrees). */
        public double backLonDeg = Double.NaN, forwardLonDeg = Double.NaN;
        /** Every day of the window. */
        public List<Day> days = new ArrayList<Day>();

        /** How far it backs up between the stations (degrees, along the sky). */
        public double widthDeg() {
            if (Double.isNaN(backJd) || Double.isNaN(forwardJd)) return Double.NaN;
            return Astro.sep(at(planet, backJd).dir, at(planet, forwardJd).dir) / DEG;
        }
    }

    /** Planet {@code k}'s loop between two TT Julian dates: every day, its stations, opposition and closest approach. */
    public static Loop loop(int k, double jd0, double jd1) {
        Loop L = new Loop();
        L.planet = k;
        L.days = track(k, jd0, jd1);
        List<Day> d = L.days;
        double[] ra = new double[d.size()];
        for (int i = 0; i < ra.length; i++) ra[i] = ra(k, d.get(i).jdTt);
        for (int i = 1; i + 1 < d.size(); i++) {
            double before = wrap(ra[i] - ra[i - 1]), after = wrap(ra[i + 1] - ra[i]);
            if (before > 0 && after <= 0 && Double.isNaN(L.backJd)) {
                L.backJd = station(k, d.get(i - 1).jdTt, d.get(i + 1).jdTt);
                L.backLonDeg = lon(k, L.backJd);
            } else if (before < 0 && after >= 0 && Double.isNaN(L.forwardJd)) {
                L.forwardJd = station(k, d.get(i - 1).jdTt, d.get(i + 1).jdTt);
                L.forwardLonDeg = lon(k, L.forwardJd);
            }
            double f0 = fromOpposition(k, d.get(i - 1).jdTt), f1 = fromOpposition(k, d.get(i).jdTt);
            if (Double.isNaN(L.oppositionJd) && Math.abs(f0) < 90 && f0 * f1 <= 0) L.oppositionJd = opposition(k, d.get(i - 1).jdTt, d.get(i).jdTt);
            if (Double.isNaN(L.closestJd) && d.get(i).distAu <= d.get(i - 1).distAu && d.get(i).distAu <= d.get(i + 1).distAu) {
                L.closestJd = closest(k, d.get(i - 1).jdTt, d.get(i + 1).jdTt);
                L.closestAu = Planets.seen(k, L.closestJd).distAu;
            }
        }
        return L;
    }

    /**
     * A station between a and b (TT Julian dates) where the right ascension's rate changes sign, to {@link #STATION_TOL}:
     * the gap halved, keeping the half whose ends' rates differ in sign.
     */
    public static double station(int k, double a, double b) {
        double ra = raRate(k, a);
        while (b - a > STATION_TOL) {
            double m = (a + b) / 2, rm = raRate(k, m);
            if ((ra > 0) == (rm > 0)) {
                a = m;
                ra = rm;
            } else {
                b = m;
            }
        }
        return (a + b) / 2;
    }

    /** How far the planet is from opposite the Sun in longitude (degrees, -180..180; 0 at opposition). */
    public static double fromOpposition(int k, double jdTt) {
        return wrap(lon(k, jdTt) - sunLon(jdTt) - 180);
    }

    /** The opposition between a and b (TT Julian dates), to {@link #OPPOSITION_TOL}. */
    public static double opposition(int k, double a, double b) {
        double fa = fromOpposition(k, a);
        while (b - a > OPPOSITION_TOL) {
            double m = (a + b) / 2, fm = fromOpposition(k, m);
            if ((fa > 0) == (fm > 0)) {
                a = m;
                fa = fm;
            } else {
                b = m;
            }
        }
        return (a + b) / 2;
    }

    /** When the planet is nearest the Earth between a and b (TT Julian dates), to {@link #OPPOSITION_TOL}: where its distance stops falling. */
    public static double closest(int k, double a, double b) {
        while (b - a > OPPOSITION_TOL) {
            double m = (a + b) / 2, h = OPPOSITION_TOL / 4;
            if (Planets.seen(k, m + h).distAu < Planets.seen(k, m - h).distAu) a = m;
            else b = m;
        }
        return (a + b) / 2;
    }

    /** Unix ms (UTC) of a TT Julian date. */
    public static long utcMs(double jdTt) {
        return Math.round((jdTt - Astro.TT_MINUS_UTC / 86400.0 - 2440587.5) * 86400000.0);
    }

    /** TT Julian date of Unix ms (UTC). */
    public static double jdTt(long utcMs) {
        return Astro.jdTt(Astro.jdUtc(utcMs));
    }
    /**
     * The season of planet {@code k}'s loop round a moment (TT Julian date): its opposition nearest then (within 420 days),
     * and {@link #SEASON_DAYS} either side of it. NaN-filled if there's none.
     */
    public static Loop season(int k, double jdTt) {
        double best = Double.NaN;
        double prev = fromOpposition(k, jdTt - 420);
        for (int i = -419; i <= 420; i++) {
            double f = fromOpposition(k, jdTt + i);
            if (Math.abs(prev) < 90 && prev * f <= 0) {
                double t = opposition(k, jdTt + i - 1, jdTt + i);
                if (Double.isNaN(best) || Math.abs(t - jdTt) < Math.abs(best - jdTt)) best = t;
            }
            prev = f;
        }
        if (Double.isNaN(best)) {
            Loop none = new Loop();
            none.planet = k;
            return none;
        }
        double mid = Math.floor(best - 0.5) + 0.5;
        return loop(k, mid - SEASON_DAYS, mid + SEASON_DAYS);
    }

    /** A loop's season: this many days either side of its opposition. */
    public static final int SEASON_DAYS = 125;

    // ------------------------------------------------------------------------------------------------
    // Mars measured in a photo, or in the Sky Window

    /**
     * A photo is searched this far round where Mars should be (degrees); the stars this far round it (degrees) say how
     * bright Mars should look and how well the picture's map fits there.
     */
    public static final double SEARCH_DEG = 0.3, FIELD_DEG = 4;
    /** The Sky Window's frames are searched this far round it (degrees): its lock is good to about 0.02°, its frames are small. */
    public static final double WINDOW_DEG = 1;
    /** A light this near a catalogue star (pixels) is that star, unless it's far brighter than the star is. */
    static final double STAR_PX = 2;
    /** Far brighter: this many times the star's light (2.5 magnitudes). */
    static final double OUTSHINES = 10;
    /**
     * Mars counts only if it's at least as bright as a star of this magnitude looks in the same picture. Its middle is
     * so bright that it fills up (clips), so Mars can look a few magnitudes fainter than it is; but the catalogue
     * names every star down to magnitude 7, so a light that isn't one of them is fainter than that, and never passes.
     */
    static final double FAINTEST_MAG = 5.5;
    /** Fewest catalogue stars round it that say how bright Mars should look: without them a faint star could pass for it. */
    static final int MIN_STARS = 3;
    /** The words when there aren't. */
    public static final String FEW_STARS = "too few stars round Mars to be sure";
    /** A light stands out of the sky by this many times its noise. */
    static final double PEAK_SIGMA = 5;
    /** The words when a photo or a frame has no Mars in it. */
    public static final String NO_MARS = "no Mars in this photo";

    /** What a photo (or a Sky Window frame) says about where the planet is. */
    public static final class Found {
        /** Where it should be is in the picture; it was found there. */
        public boolean inView, found;
        /** Where it was found (degrees, J2000), how well that's known (degrees), and how far from where it should be (degrees). */
        public double raDeg = Double.NaN, decDeg = Double.NaN, sigmaDeg = Double.NaN, offDeg = Double.NaN;
        /** Where it was found and where it should be in the picture's pixels. */
        public double x = Double.NaN, y = Double.NaN, predX = Double.NaN, predY = Double.NaN;
        /** The picture's scale there (degrees a pixel); how many catalogue stars round it were measured, and how well they fit (pixels). */
        public double scaleDeg = Double.NaN, rmsPx = Double.NaN;
        public int stars;
        /** Its light, the light it should have from the stars round it, and the least light that counts as it (NaN: no stars to say). */
        public double flux, expectedFlux = Double.NaN, leastFlux = Double.NaN;
        /** When (UTC ms). */
        public long utcMs;
        /** Why it wasn't found ("" when it was). */
        public String why = "";
    }

    /** A light in a picture: where (the picture's pixels), how much light, its peak over the sky and how well its middle is known (pixels). */
    static final class Blob {
        double x, y, flux, peak, sigmaPx;
    }

    /**
     * Mars in a square of a plate-solved picture ({@code lum}: its light, w x h, its top left pixel at (ox, oy) of the
     * picture; {@code good}: the picture's good part, x0, y0, x1, y1). It should be at {@code predicted} (J2000) and about
     * {@code mag} bright. The brightest light within {@link #SEARCH_DEG} of there is taken, unless it's a catalogue
     * star: a light within {@link #STAR_PX} of one is that star (so Regulus is never taken for Mars), unless it's far
     * brighter than that star should be, which only Mars passing right by it is. The stars round it say how bright
     * Mars should look (a light much fainter isn't Mars: without at least {@link #MIN_STARS} of them it isn't named) and
     * how well the picture's map fits there.
     */
    public static Found measure(float[] lum, int w, int h, int ox, int oy, int[] good, SkySolver.Solution sol, double[] predicted, double mag,
                                BrightStars cat) {
        Found f = new Found();
        double[] p = sol.pixel(predicted);
        if (p == null) {
            f.why = "Mars was behind the camera";
            return f;
        }
        f.predX = p[0];
        f.predY = p[1];
        double scale = scaleAt(sol, p[0], p[1]);
        f.scaleDeg = scale;
        double rs = SEARCH_DEG / scale;
        f.inView = p[0] >= good[0] + 3 && p[1] >= good[1] + 3 && p[0] <= good[2] - 3 && p[1] <= good[3] - 3;
        if (!f.inView) {
            f.why = "Mars is outside this photo";
            return f;
        }
        double[] bn = level(lum);
        double bg = bn[0], noise = bn[1];
        // the catalogue's stars in the square
        List<double[]> stars = new ArrayList<double[]>();
        if (cat != null) {
            double reach = Math.hypot(w, h) * scale * DEG;
            for (int i : cat.within(predicted, reach, 7)) {
                double[] q = sol.pixel(cat.vec(i));
                if (q == null) continue;
                double lx = q[0] - ox, ly = q[1] - oy;
                if (lx < -4 || ly < -4 || lx > w + 4 || ly > h + 4) continue;
                stars.add(new double[]{lx, ly, cat.vmag[i]});
            }
        }
        // the stars round it: how bright a magnitude-0 star is here, and how well they sit where the map puts them
        List<Double> zps = new ArrayList<Double>();
        double sum2 = 0;
        int n2 = 0;
        double keepOff = (SEARCH_DEG + 0.05) / scale;
        for (double[] s : stars) {
            if (s[2] > 6.5 || Math.hypot(s[0] + ox - p[0], s[1] + oy - p[1]) < keepOff) continue;
            if (crowded(stars, s, 6)) continue;
            Blob b = blobNear(lum, w, h, s[0], s[1], 3, bg, noise);
            if (b == null) continue;
            zps.add(b.flux * Math.pow(10, 0.4 * s[2]));
            sum2 += (b.x - s[0]) * (b.x - s[0]) + (b.y - s[1]) * (b.y - s[1]);
            n2++;
        }
        f.stars = n2;
        double zp = Double.NaN;
        if (zps.size() >= MIN_STARS) {
            Collections.sort(zps);
            zp = zps.get(zps.size() / 2);
        }
        if (n2 >= MIN_STARS) f.rmsPx = Math.sqrt(sum2 / n2);
        if (Double.isNaN(zp)) {
            f.why = FEW_STARS;
            return f;
        }
        f.expectedFlux = zp * Math.pow(10, -0.4 * mag);
        f.leastFlux = zp * Math.pow(10, -0.4 * FAINTEST_MAG);
        // the lights within the search's reach, brightest first
        List<Blob> lights = blobs(lum, w, h, p[0] - ox, p[1] - oy, rs, bg, noise, good, ox, oy);
        Blob best = null;
        for (Blob b : lights) {
            if (isStar(b, stars, zp)) continue;
            if (best == null || b.flux > best.flux) best = b;
        }
        if (best != null && best.flux < f.leastFlux) best = null;
        if (best == null) {
            f.why = NO_MARS;
            return f;
        }
        place(f, sol, best.x + ox, best.y + oy, scale, best.sigmaPx, best.flux, predicted);
        return f;
    }

    /** {@link #measure} on a square cut from a master ({@link Master#readCrop}). */
    public static Found measure(Master.Crop c, SkySolver.Solution sol, double[] predicted, double mag, BrightStars cat) {
        RgbImage im = c.image;
        float[] lum = new float[im.width * im.height];
        for (int i = 0; i < lum.length; i++) lum[i] = im.r[i] + im.g[i] + im.b[i];
        return measure(lum, im.width, im.height, c.ox, c.oy, new int[]{c.goodX0, c.goodY0, c.goodX1, c.goodY1}, sol, predicted, mag, cat);
    }

    /** The photo's numbers once it's found at (x, y) of the picture. */
    private static void place(Found f, SkySolver.Solution sol, double x, double y, double scale, double sigmaPx, double flux, double[] predicted) {
        double[] d = sol.direction(x, y);
        double[] rd = Astro.raDec(d);
        f.found = true;
        f.x = x;
        f.y = y;
        f.raDeg = rd[0] / DEG;
        f.decDeg = rd[1] / DEG;
        f.offDeg = Astro.sep(d, predicted) / DEG;
        f.flux = flux;
        double fit = !Double.isNaN(f.rmsPx) ? f.rmsPx : 0.5;
        f.sigmaDeg = Math.max(fit, sigmaPx) * scale;
    }

    /** Degrees a pixel at (x, y) of a solved picture. */
    static double scaleAt(SkySolver.Solution sol, double x, double y) {
        double[] a = sol.direction(x, y), b = sol.direction(x + 1, y), c = sol.direction(x, y + 1);
        return (Astro.sep(a, b) + Astro.sep(a, c)) / 2 / DEG;
    }

    /** A star with another star brighter than it, or less than two magnitudes fainter, within {@code px}. */
    private static boolean crowded(List<double[]> stars, double[] s, double px) {
        for (double[] o : stars) {
            if (o == s || o[2] > s[2] + 2) continue;
            if (Math.hypot(o[0] - s[0], o[1] - s[1]) < px) return true;
        }
        return false;
    }

    /**
     * Whether a light is a catalogue star: within {@link #STAR_PX} (or twice its own blur) of one, and not
     * {@link #OUTSHINES} times brighter than that star should be ({@code zp}: a magnitude-0 star's light; NaN: unknown).
     */
    static boolean isStar(Blob b, List<double[]> stars, double zp) {
        for (double[] s : stars) {
            double d = Math.hypot(b.x - s[0], b.y - s[1]);
            if (d > Math.max(STAR_PX, 2 * b.sigmaPx)) continue;
            if (!Double.isNaN(zp) && b.flux > OUTSHINES * zp * Math.pow(10, -0.4 * s[2])) continue;
            return true;
        }
        return false;
    }

    /** The sky's level and noise in a square: its median, and the spread of its lower half (which the stars don't reach). */
    static double[] level(float[] v) {
        float[] s = new float[v.length];
        int n = 0;
        for (float a : v) if (a == a) s[n++] = a;
        if (n < 16) return new double[]{0, 1};
        Arrays.sort(s, 0, n);
        double med = s[n / 2], q = s[n / 4];
        return new double[]{med, Math.max(1e-9, (med - q) / 0.6745)};
    }

    /**
     * The lights within {@code r} pixels of (cx, cy) in a square (its own pixels), each once: every peak above the sky by
     * {@link #PEAK_SIGMA} of its noise, measured, and peaks that come out at the same light (a clipped core is flat) kept
     * once, the one with the most light. A faint star's measuring can run off onto a bright light beside it (Mars, Regulus)
     * and stop halfway; it's dropped when the pixel under where it stopped is brighter than the peak it started from,
     * since the bright light is measured from its own peak.
     */
    static List<Blob> blobs(float[] v, int w, int h, double cx, double cy, double r, double bg, double noise, int[] good, int ox, int oy) {
        List<Blob> out = new ArrayList<Blob>();
        int x0 = Math.max(1, (int) Math.floor(cx - r)), x1 = Math.min(w - 2, (int) Math.ceil(cx + r));
        int y0 = Math.max(1, (int) Math.floor(cy - r)), y1 = Math.min(h - 2, (int) Math.ceil(cy + r));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (Math.hypot(x + 0.5 - cx, y + 0.5 - cy) > r) continue;
                if (good != null && (x + ox < good[0] || y + oy < good[1] || x + ox >= good[2] || y + oy >= good[3])) continue;
                float c = v[y * w + x];
                if (!(c - bg >= PEAK_SIGMA * noise) || !peak(v, w, x, y)) continue;
                Blob b = measureAt(v, w, h, x + 0.5, y + 0.5, bg, noise);
                if (b == null) continue;
                int bx = (int) Math.floor(b.x), by = (int) Math.floor(b.y);
                if (bx >= 0 && by >= 0 && bx < w && by < h && v[by * w + bx] > c) continue;
                boolean same = false;
                for (int k = 0; k < out.size(); k++) {
                    Blob o = out.get(k);
                    if (Math.hypot(o.x - b.x, o.y - b.y) < 1.5) {
                        same = true;
                        if (b.flux > o.flux) out.set(k, b);
                        break;
                    }
                }
                if (!same) out.add(b);
            }
        }
        return out;
    }

    /** A peak: no neighbour brighter (on a flat top, the top-left pixel of it). */
    private static boolean peak(float[] v, int w, int x, int y) {
        float c = v[y * w + x];
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) continue;
                float o = v[(y + dy) * w + x + dx];
                if (o > c || (o == c && (dy < 0 || (dy == 0 && dx < 0)))) return false;
            }
        }
        return true;
    }

    /** The light whose peak is within {@code r} pixels of (x, y) of a square, the brightest such, or null. */
    static Blob blobNear(float[] v, int w, int h, double x, double y, double r, double bg, double noise) {
        List<Blob> l = blobs(v, w, h, x, y, r, bg, noise, null, 0, 0);
        Blob best = null;
        for (Blob b : l) if (best == null || b.flux > best.flux) best = b;
        return best;
    }

    /**
     * A light's middle and its light, from (x, y): the sky's level taken from a ring round it, the light weighted to its
     * middle in a window that grows with the light (a clipped Mars is wide), three times over from the new middle. Its
     * middle's sigma from the sky's noise in the window (pixels).
     */
    static Blob measureAt(float[] v, int w, int h, double x, double y, double bg, double noise) {
        double mx = x, my = y;
        Blob b = new Blob();
        for (int it = 0; it < 4; it++) {
            int r = window(v, w, h, mx, my, bg, noise);
            double local = ring(v, w, h, mx, my, r + 2, r + 5, bg);
            double sw = 0, sx = 0, sy = 0, peak = 0;
            int cx = (int) Math.floor(mx), cy = (int) Math.floor(my);
            for (int yy = cy - r; yy <= cy + r; yy++) {
                for (int xx = cx - r; xx <= cx + r; xx++) {
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    if (Math.hypot(xx + 0.5 - mx, yy + 0.5 - my) > r + 0.5) continue;
                    double a = v[yy * w + xx] - local;
                    if (!(a > 0)) continue;
                    sw += a;
                    sx += a * (xx + 0.5);
                    sy += a * (yy + 0.5);
                    peak = Math.max(peak, a);
                }
            }
            if (!(sw > 0)) return null;
            double nx = sx / sw, ny = sy / sw;
            // how well the middle is known: the noise of each pixel, weighted by how far it is from the middle
            double var = 0;
            for (int yy = cy - r; yy <= cy + r; yy++) {
                for (int xx = cx - r; xx <= cx + r; xx++) {
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    if (Math.hypot(xx + 0.5 - mx, yy + 0.5 - my) > r + 0.5) continue;
                    double dx = xx + 0.5 - nx, dy = yy + 0.5 - ny;
                    var += (dx * dx + dy * dy) * noise * noise;
                }
            }
            b.x = nx;
            b.y = ny;
            b.flux = sw;
            b.peak = peak;
            b.sigmaPx = Math.sqrt(var) / sw;
            if (Math.hypot(nx - mx, ny - my) < 0.01) break;
            mx = nx;
            my = ny;
        }
        return b;
    }

    /** How far a light reaches from (x, y) (pixels, 3 to 16): out to where its ring has fallen to the sky. */
    private static int window(float[] v, int w, int h, double x, double y, double bg, double noise) {
        for (int r = 3; r < 16; r++) {
            if (ring(v, w, h, x, y, r, r + 1, bg) - bg < 2 * noise) return r;
        }
        return 16;
    }

    /** The median of a ring round (x, y), from {@code r0} to {@code r1} pixels out ({@code def} if it's off the square). */
    private static double ring(float[] v, int w, int h, double x, double y, double r0, double r1, double def) {
        int n = 0;
        int R = (int) Math.ceil(r1) + 1, cx = (int) Math.floor(x), cy = (int) Math.floor(y);
        float[] s = new float[(2 * R + 1) * (2 * R + 1)];
        for (int yy = cy - R; yy <= cy + R; yy++) {
            for (int xx = cx - R; xx <= cx + R; xx++) {
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                double d = Math.hypot(xx + 0.5 - x, yy + 0.5 - y);
                if (d < r0 || d > r1) continue;
                float a = v[yy * w + xx];
                if (a == a) s[n++] = a;
            }
        }
        if (n < 5) return def;
        Arrays.sort(s, 0, n);
        return s[n / 2];
    }

    /**
     * Mars in a developed session: its plate-solved picture (the develop step's master), Mars where it was at the
     * session's middle. Null for a session that can't say (not developed, star trails, a rehearsal's drawn sky, several
     * nights merged, not plate-solved, no picture kept).
     */
    public static Found measure(SessionLibrary.Entry e, BrightStars cat) {
        if (e == null || !e.developed() || e.trails || e.rehearsal) return null;
        Master.Meta m = e.developMaster();
        if (m == null || m.trails || m.sessions.size() > 1 || (m.merge != null && !m.merge.isEmpty())) return null;
        SkySolver.Solution sol = m.solution();
        long start = e.startMs > 0 ? e.startMs : m.startMs;
        if (sol == null || start <= 0) return null;
        long mid = start + Math.max(0, e.durationSec) * 500L;
        Day mars = at(MARS, jdTt(mid));
        double[] p = sol.pixel(mars.dir);
        Found f;
        if (p == null || p[0] < 0 || p[1] < 0 || p[0] > sol.model.width || p[1] > sol.model.height) {
            f = new Found();
            f.why = "Mars is outside this photo";
        } else {
            double scale = scaleAt(sol, p[0], p[1]);
            int half = (int) Math.ceil(FIELD_DEG / scale);
            Master.Crop c = Master.readCrop(m.image(e.store.dir), (int) Math.floor(p[0]), (int) Math.floor(p[1]), half);
            if (c == null) return null;
            f = measure(c, sol, mars.dir, mars.mag, cat);
        }
        f.utcMs = mid;
        return f;
    }

    /**
     * Mars among one Sky Window frame's stars ({@link StarDetector}'s list, the frame's star-lock solution): the
     * brightest within {@link #WINDOW_DEG} of where it should be that isn't a catalogue star (the solution's zero point
     * says how bright each star should be).
     */
    public static Found measure(StarList stars, SkySolver.Solution sol, double[] predicted, double mag, BrightStars cat, long utcMs) {
        Found f = new Found();
        f.utcMs = utcMs;
        double[] p = sol != null ? sol.pixel(predicted) : null;
        if (p == null || stars == null) {
            f.why = "Mars isn't in view";
            return f;
        }
        f.predX = p[0];
        f.predY = p[1];
        double scale = scaleAt(sol, p[0], p[1]);
        f.scaleDeg = scale;
        f.inView = p[0] >= 0 && p[1] >= 0 && p[0] <= sol.model.width && p[1] <= sol.model.height;
        if (!f.inView) {
            f.why = "Mars isn't in view";
            return f;
        }
        List<double[]> near = new ArrayList<double[]>();
        if (cat != null) {
            for (int i : cat.within(predicted, (WINDOW_DEG + 0.3) * DEG, 7)) {
                double[] q = sol.pixel(cat.vec(i));
                if (q != null) near.add(new double[]{q[0], q[1], cat.vmag[i]});
            }
        }
        // the lock's stars say how bright a magnitude-0 star is (its zero point is a magnitude: 2.5 log10(light) + V)
        if (Double.isNaN(sol.zeroPoint)) {
            f.why = FEW_STARS;
            return f;
        }
        double zp = Math.pow(10, 0.4 * sol.zeroPoint);
        f.expectedFlux = zp * Math.pow(10, -0.4 * mag);
        f.leastFlux = zp * Math.pow(10, -0.4 * FAINTEST_MAG);
        double rs = WINDOW_DEG / scale, fit = sol.rmsPx > 0 ? sol.rmsPx : 1;
        Blob best = null;
        for (int i = 0; i < stars.count; i++) {
            if (Math.hypot(stars.x[i] - p[0], stars.y[i] - p[1]) > rs) continue;
            Blob b = new Blob();
            b.x = stars.x[i];
            b.y = stars.y[i];
            b.flux = stars.flux[i];
            b.sigmaPx = Math.max(fit, stars.hfr != null ? stars.hfr[i] / 4 : 0);
            if (isStar(b, near, zp)) continue;
            if (best == null || b.flux > best.flux) best = b;
        }
        if (best != null && best.flux < f.leastFlux) best = null;
        if (best == null) {
            f.why = NO_MARS;
            return f;
        }
        f.rmsPx = sol.rmsPx;
        place(f, sol, best.x, best.y, scale, best.sigmaPx, best.flux, predicted);
        return f;
    }

    /**
     * The Sky Window's point from several frames' finds (at least {@link #WINDOW_FRAMES} of them found): the middle one of
     * their places (median right ascension and declination), its sigma their spread over the root of how many; null if
     * too few found it.
     */
    public static Found median(List<Found> frames) {
        List<Found> got = new ArrayList<Found>();
        for (Found f : frames) if (f != null && f.found) got.add(f);
        if (got.size() < WINDOW_FRAMES) return null;
        int n = got.size();
        double[] ra = new double[n], dec = new double[n];
        double ref = got.get(0).raDeg;
        long t = 0;
        for (int i = 0; i < n; i++) {
            ra[i] = ref + wrap(got.get(i).raDeg - ref);
            dec[i] = got.get(i).decDeg;
            t += (got.get(i).utcMs - got.get(0).utcMs) / n;
        }
        Found m = new Found();
        m.found = m.inView = true;
        double cd = Math.cos(got.get(0).decDeg * DEG);
        m.raDeg = (middle(ra) % 360 + 360) % 360;
        m.decDeg = middle(dec);
        double[] dr = new double[n], dd = new double[n];
        for (int i = 0; i < n; i++) {
            dr[i] = Math.abs(ra[i] - middle(ra)) * cd;
            dd[i] = Math.abs(dec[i] - m.decDeg);
        }
        double spread = 1.4826 * Math.hypot(middle(dr), middle(dd));
        double one = 0;
        for (Found f : got) one += f.sigmaDeg / n;
        m.sigmaDeg = Math.max(spread, one) / Math.sqrt(n);
        m.utcMs = got.get(0).utcMs + t;
        m.scaleDeg = got.get(0).scaleDeg;
        return m;
    }

    /** The Sky Window measures over this many frames, and needs at least half of them to find it. */
    public static final int WINDOW_FRAMES = 5, WINDOW_TRIES = 10;

    private static double middle(double[] a) {
        double[] s = a.clone();
        Arrays.sort(s);
        int n = s.length;
        return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2;
    }
    // ------------------------------------------------------------------------------------------------
    // The family's loop: one point a night, kept in Documents/NightSky

    /** The diary's files in Documents/NightSky. */
    public static final String JSON = "mars_loop.json", CSV = "mars_loop.csv";
    /** Where a point came from. */
    public static final String PHOTO = "photo", WINDOW = "window";

    /** One point of the family's loop. */
    public static final class Point {
        /** When (UTC ms), where Mars was (degrees, J2000) and how well that's known (degrees). */
        public long utcMs;
        public double raDeg, decDeg, sigmaDeg;
        /** {@link #PHOTO} or {@link #WINDOW}, the photo's session folder ("" for the window), and the night's date ("2027-02-19"). */
        public String source = PHOTO, session = "", night = "";

        public double[] dir() {
            return Astro.vec(raDeg * DEG, decDeg * DEG);
        }
    }

    /** The family's Mars loop: its points, a night each, in time order, and the photos already looked at. */
    public static final class Diary {
        public final List<Point> points = new ArrayList<Point>();
        /** Session folders looked at, and what each gave ("point", {@link #NO_MARS}, "Mars is outside this photo"...). */
        public final Map<String, String> tried = new LinkedHashMap<String, String>();

        /**
         * Adds a point: one a night (noon to noon in {@code z}), so a second one that night takes the place of the first
         * only if it's a photo's over the window's, or better known from the same kind. Returns its number in the loop
         * (from 1, in time order), or minus the number of the night's point that stays.
         */
        public int add(Point p, TimeZone z) {
            p.night = ShowerPicture.nightOf(p.utcMs, z);
            for (int i = 0; i < points.size(); i++) {
                Point o = points.get(i);
                if (!o.night.equals(p.night)) continue;
                boolean better = PHOTO.equals(p.source) && WINDOW.equals(o.source)
                        || p.source.equals(o.source) && p.sigmaDeg < o.sigmaDeg;
                if (!better) return -(i + 1);
                points.remove(i);
                break;
            }
            points.add(p);
            sort();
            return points.indexOf(p) + 1;
        }

        /** The night's point, or null. */
        public Point on(String night) {
            for (Point p : points) if (p.night.equals(night)) return p;
            return null;
        }

        void sort() {
            Collections.sort(points, new Comparator<Point>() {
                @Override
                public int compare(Point a, Point b) {
                    return Long.compare(a.utcMs, b.utcMs);
                }
            });
        }

        /** As JSON. */
        public String toJson() {
            Json j = new Json().obj();
            j.put("file", "mars_loop").put("v", 1).put("planet", "Mars");
            j.arr("points");
            for (Point p : points) {
                j.obj().put("utc", p.utcMs).put("ra", p.raDeg, 10).put("dec", p.decDeg, 10).put("sigma", p.sigmaDeg, 5)
                        .put("source", p.source).put("session", p.session).put("night", p.night).end();
            }
            j.end();
            j.obj("tried");
            for (Map.Entry<String, String> e : tried.entrySet()) j.put(e.getKey(), e.getValue());
            j.end();
            return j.end().toString();
        }

        /** As a table: one row a point. */
        public String toCsv(TimeZone z) {
            StringBuilder sb = new StringBuilder("point,night,utc,local_time,ra_deg,dec_deg,sigma_deg,source,session\n");
            java.text.SimpleDateFormat u = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            u.setTimeZone(TimeZone.getTimeZone("UTC"));
            java.text.SimpleDateFormat l = new java.text.SimpleDateFormat("yyyy-MM-dd h:mm a", Locale.US);
            l.setTimeZone(z);
            for (int i = 0; i < points.size(); i++) {
                Point p = points.get(i);
                sb.append(i + 1).append(',').append(p.night).append(',').append(u.format(new java.util.Date(p.utcMs))).append(',')
                        .append(l.format(new java.util.Date(p.utcMs))).append(',')
                        .append(String.format(Locale.US, "%.5f,%.5f,%.4f", p.raDeg, p.decDeg, p.sigmaDeg)).append(',').append(p.source)
                        .append(',').append(p.session).append('\n');
            }
            return sb.toString();
        }

        /** Read from its JSON (a missing or damaged file is an empty diary; fields it doesn't know are passed over). */
        public static Diary fromJson(String text) {
            Diary d = new Diary();
            if (text == null || text.trim().isEmpty()) return d;
            try {
                JsonTree.Obj o = JsonTree.object(text);
                for (JsonTree.Obj q : o.objs("points")) {
                    Point p = new Point();
                    p.utcMs = q.lng("utc", 0);
                    p.raDeg = q.num("ra", Double.NaN);
                    p.decDeg = q.num("dec", Double.NaN);
                    p.sigmaDeg = q.num("sigma", 0.05);
                    p.source = q.str("source", PHOTO);
                    p.session = q.str("session", "");
                    p.night = q.str("night", "");
                    if (p.utcMs > 0 && !Double.isNaN(p.raDeg) && !Double.isNaN(p.decDeg)) d.points.add(p);
                }
                JsonTree.Obj t = o.obj("tried");
                if (t != null) for (Map.Entry<String, Object> e : t.map.entrySet()) d.tried.put(e.getKey(), String.valueOf(e.getValue()));
            } catch (RuntimeException e) {
                return new Diary();
            }
            d.sort();
            return d;
        }

        /** Read from Documents/NightSky ({@code dir}); empty if there's none yet. */
        public static Diary read(File dir) {
            return fromJson(readText(new File(dir, JSON)));
        }

        /** Written to Documents/NightSky ({@code dir}): the JSON and the table, each whole or not at all. */
        public void write(File dir, TimeZone z) throws IOException {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            writeText(new File(dir, JSON), toJson());
            writeText(new File(dir, CSV), toCsv(z));
        }
    }

    /**
     * Looks for Mars in every developed session under {@code root} not looked at before, and adds a point for each
     * night it's found (only the sessions of {@code loop}'s season). Returns the points added, in time order.
     */
    public static List<Point> scan(Diary d, File root, BrightStars cat, Loop loop, TimeZone z) {
        List<Point> added = new ArrayList<Point>();
        if (Double.isNaN(loop.oppositionJd)) return added;
        long from = utcMs(loop.oppositionJd - SEASON_DAYS), to = utcMs(loop.oppositionJd + SEASON_DAYS);
        List<SessionLibrary.Entry> all = SessionLibrary.list(root);
        Collections.reverse(all);
        for (SessionLibrary.Entry e : all) {
            String folder = e.folder();
            if (d.tried.containsKey(folder) || e.startMs < from || e.startMs > to || !e.developed()) continue;
            Found f;
            try {
                f = measure(e, cat);
            } catch (RuntimeException ex) {
                f = null;
            }
            if (f == null) {
                d.tried.put(folder, "can't say");
                continue;
            }
            if (!f.found) {
                d.tried.put(folder, f.why);
                continue;
            }
            Point p = new Point();
            p.utcMs = f.utcMs;
            p.raDeg = f.raDeg;
            p.decDeg = f.decDeg;
            p.sigmaDeg = f.sigmaDeg;
            p.source = PHOTO;
            p.session = folder;
            int n = d.add(p, z);
            d.tried.put(folder, n > 0 ? "point" : "a better point that night");
            if (n > 0) added.add(p);
        }
        return added;
    }

    // ------------------------------------------------------------------------------------------------
    // How far away: from how fast it slides back

    /** Dots this near the opposition (days) say how fast it slides back, and it takes this many. */
    public static final double DISTANCE_DAYS = 12;
    public static final int DISTANCE_DOTS = 4;
    /** The Earth's speed in a circle 1 AU round the Sun (km/s): the square root of the Sun's pull over the AU. */
    static final double V_AU = 29.78;

    /** How far away the family's dots say Mars was at opposition. */
    public static final class Distance {
        /** The dots used (within {@link #DISTANCE_DAYS} of opposition), and whether there were enough. */
        public int dots;
        public boolean ok;
        /** How fast it slid back (degrees a day, along the sky), the Earth's and Mars's speeds and the gap (km/s). */
        public double rateDegDay = Double.NaN, earthKmS, marsKmS, passKmS;
        /** How far that makes it (km), and the true distance then (km). */
        public double km = Double.NaN, trueKm = Double.NaN;
    }

    /**
     * The distance from the family's dots: their ecliptic longitudes fitted against time near opposition, which gives
     * how fast Mars slides back (ω); the Earth and Mars each go round the Sun at a speed set by how far out they are
     * (vis-viva: v = 29.78 √(2/r − 1/a) km/s, r and a in AU), and at opposition the Earth passes Mars at the difference,
     * square to the line between them, so it's ω × distance: distance = (v⊕ − v♂) / ω.
     * <p>
     * Mars slides back fastest at opposition, so a straight line through dots either side of it gives the average over
     * their days, a few percent slower (and the distance a few percent too far). The app's own path at the same moments,
     * put through the same line, says by how much, and the dots' rate is put back to the opposition's by that much.
     */
    public static Distance distance(List<Point> pts, Loop loop) {
        Distance r = new Distance();
        if (Double.isNaN(loop.oppositionJd)) return r;
        double t0 = loop.oppositionJd;
        List<double[]> use = new ArrayList<double[]>();
        double cb = 0;
        for (Point p : pts) {
            double t = jdTt(p.utcMs) - t0;
            if (Math.abs(t) > DISTANCE_DAYS) continue;
            double[] el = ecliptic(p.dir());
            use.add(new double[]{t, el[0], Math.max(1e-4, p.sigmaDeg)});
            cb += Math.cos(el[1] * DEG);
        }
        r.dots = use.size();
        if (r.dots < DISTANCE_DOTS) return r;
        cb /= r.dots;
        // a straight line through the longitudes against time, each weighted by how well it's known
        double ref = use.get(0)[1], sw = 0, st = 0, sl = 0, stt = 0, stl = 0;
        for (double[] u : use) {
            double wgt = 1 / (u[2] * u[2]), l = ref + wrap(u[1] - ref);
            sw += wgt;
            st += wgt * u[0];
            sl += wgt * l;
            stt += wgt * u[0] * u[0];
            stl += wgt * u[0] * l;
        }
        double den = sw * stt - st * st;
        if (!(Math.abs(den) > 1e-12)) return r;
        double slope = (sw * stl - st * sl) / den;
        // the same line through the app's own path at the same moments, against its speed at opposition itself
        double pl = 0, ptl = 0, pref = Double.NaN;
        for (double[] u : use) {
            double lon = lon(MARS, t0 + u[0]);
            if (Double.isNaN(pref)) pref = lon;
            double wgt = 1 / (u[2] * u[2]), l = pref + wrap(lon - pref);
            pl += wgt * l;
            ptl += wgt * u[0] * l;
        }
        double pathSlope = (sw * ptl - st * pl) / den, atOpposition = rate(MARS, t0);
        double k = Math.abs(pathSlope) > 1e-6 ? atOpposition / pathSlope : 1;
        r.rateDegDay = Math.abs(slope * k) * cb;
        Planets.Seen m = Planets.seen(MARS, t0);
        double rEarth = Astro.sunOfDate(t0)[3] / Astro.AU_KM;
        r.earthKmS = V_AU * Math.sqrt(2 / rEarth - 1 / EARTH_A);
        r.marsKmS = V_AU * Math.sqrt(2 / m.sunAu - 1 / MARS_A);
        r.passKmS = r.earthKmS - r.marsKmS;
        double radPerSec = r.rateDegDay * DEG / 86400;
        r.km = radPerSec > 0 ? r.passKmS / radPerSec : Double.NaN;
        r.trueKm = m.distAu * Astro.AU_KM;
        r.ok = r.rateDegDay > 0.05 && !Double.isNaN(r.km);
        return r;
    }

    /** How far out the Earth's and Mars's orbits are on average (AU). */
    static final double EARTH_A = 1.00000261, MARS_A = 1.52371034;

    // ------------------------------------------------------------------------------------------------
    // Words

    /** "Mars measured: point 7 of your loop". */
    public static String measuredWords(int n) {
        return "Mars measured: point " + n + " of your loop";
    }

    /** Why Mars goes backwards, for a kid. */
    public static final String WHY = "Why backwards? The Earth is overtaking Mars on the inside lane, like passing a slower car on the "
            + "highway: for a few weeks Mars seems to slide back against the far-off stars.";

    /** "11 January" (in a time zone). */
    public static String date(double jdTt, TimeZone z) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMMM", Locale.US);
        f.setTimeZone(z);
        return f.format(new java.util.Date(utcMs(jdTt)));
    }

    /**
     * Where the loop is at a moment, for a kid: before Mars stops, while it backs up (how far since it stopped), or once it
     * goes forward again. {@code at}: where it was then (J2000; null for where it's predicted).
     */
    public static String whereWords(Loop L, long utcMs, double[] at, TimeZone z) {
        double t = jdTt(utcMs);
        if (Double.isNaN(L.backJd) || Double.isNaN(L.forwardJd)) return "";
        String name = Planets.NAMES[L.planet];
        if (t < L.backJd) return name + " is still heading east. It stops on " + date(L.backJd, z) + ", then goes backwards.";
        if (t <= L.forwardJd) {
            double[] here = at != null ? at : at(L.planet, t).dir;
            double back = Astro.sep(at(L.planet, L.backJd).dir, here) / DEG;
            return String.format(Locale.US, "%s has backed up %.1f° since %s.", name, back, date(L.backJd, z));
        }
        return name + " has been going forward again since " + date(L.forwardJd, z) + ".";
    }

    /** "Your Mars loop · point 9 · Mars has backed up 6.1° since 11 January." */
    public static String headline(Diary d, Loop L, TimeZone z) {
        if (d.points.isEmpty()) return "Your Mars loop · no points yet";
        Point last = d.points.get(d.points.size() - 1);
        String w = whereWords(L, last.utcMs, last.dir(), z);
        return "Your Mars loop · point " + d.points.size() + (w.isEmpty() ? "" : " · " + w);
    }

    /**
     * "Your Mars backed up 0.39° a day. The Earth was passing it at 8 km/s, so Mars was about 101 million km away (the
     * real answer: 101.4 million km)."; or how many more dots it takes.
     */
    public static String distanceWords(Distance r, Loop L, TimeZone z) {
        if (Double.isNaN(L.oppositionJd)) return "";
        if (!r.ok) {
            int more = Math.max(1, DISTANCE_DOTS - r.dots);
            return String.format(Locale.US, "How far away is Mars? %d more %s within %d days of %s (%s to %s) will tell you, from how fast it slides back.",
                    more, more == 1 ? "point" : "points", (int) DISTANCE_DAYS, date(L.oppositionJd, z), date(L.oppositionJd - DISTANCE_DAYS, z),
                    date(L.oppositionJd + DISTANCE_DAYS, z));
        }
        return String.format(Locale.US, "Your Mars backed up %.2f° a day. The Earth was passing it at %.0f km/s, so Mars was about %.0f million km "
                + "away (the real answer: %.1f million km).", r.rateDegDay, r.passKmS, r.km / 1e6, r.trueKm / 1e6);
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt: the "Planets going backwards" set

    /** The loop's Sky Hunt cards: {id, name, about, points}. */
    public static final String[][] CARDS = {
            {"loop:first", "Mars measured", "your first point on Mars's loop, from a photo or the Sky Window", "60"},
            {"loop:back", "Mars going backwards", "points on two nights while Mars slid backwards against the stars", "120"},
            {"loop:loop", "Your Mars loop", "points on six nights or more, three weeks or more apart from first to last", "250"},
            {"loop:distance", "How far is Mars?", "Mars's distance worked out from how fast your points slid back", "200"},
    };

    /** The cards the family's loop has earned so far ({@code r}: what its points say about the distance, or null). */
    public static List<String> cardsEarned(Diary d, Loop L, Distance r) {
        List<String> out = new ArrayList<String>();
        int n = d.points.size();
        if (n >= 1) out.add("loop:first");
        int back = 0;
        if (!Double.isNaN(L.backJd) && !Double.isNaN(L.forwardJd)) {
            for (Point p : d.points) {
                double t = jdTt(p.utcMs);
                if (t > L.backJd && t < L.forwardJd) back++;
            }
        }
        if (back >= 2) out.add("loop:back");
        if (n >= 6 && d.points.get(n - 1).utcMs - d.points.get(0).utcMs >= 21 * 86_400_000L) out.add("loop:loop");
        if (r != null && r.ok) out.add("loop:distance");
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // Tonight

    /** Mars this high (degrees) in the dark makes a night for a point; this high, a phone laid flat sees it. */
    public static final double TONIGHT_ALT = 30, FLAT_ALT = 58;

    /** The planet's height above the horizon (degrees) at a moment, from a place (radians). */
    static double altitude(int k, long ms, double lat, double lon) {
        double[] d = at(k, jdTt(ms)).dir, e = new double[3];
        Rot.apply(Astro.j2000ToEnu(Astro.jdUtc(ms), lat, lon), d[0], d[1], d[2], e);
        return Astro.altitude(e) / DEG;
    }

    /**
     * The home screen's line on a clear night with Mars well up in the dark, in its loop's season: "Mars point tonight:
     * Leo is highest at 11:34 PM. Lay the phone down with its long side pointing north-south, or hold the Sky Window on
     * Leo." Null when it isn't (cloud, Mars low, outside the season), or when tonight's point is in already ({@code done}).
     */
    public static String tonight(Tonight t, Loop L, long nowMs, boolean done) {
        if (t == null || done || L == null || Double.isNaN(L.oppositionJd)) return null;
        if (Math.abs(jdTt(nowMs) - L.oppositionJd) > SEASON_DAYS) return null;
        double lat = t.latDeg * DEG, lon = t.lonDeg * DEG;
        long from = Math.max(t.fromMs, nowMs), to = t.toMs, step = 10 * 60_000L;
        long best = 0;
        double bestAlt = -90;
        for (long ms = from; ms <= to; ms += step) {
            if (Tonight.sunAlt(ms, lat, lon) > -12) continue;
            double alt = altitude(L.planet, ms, lat, lon);
            if (alt > bestAlt) {
                bestAlt = alt;
                best = ms;
            }
        }
        if (best == 0 || bestAlt < TONIGHT_ALT) return null;
        // to the minute
        long coarse = best;
        for (long ms = coarse - step + 60_000L; ms < coarse + step; ms += 60_000L) {
            if (ms < from || ms > to || Tonight.sunAlt(ms, lat, lon) > -12) continue;
            double alt = altitude(L.planet, ms, lat, lon);
            if (alt > bestAlt) {
                bestAlt = alt;
                best = ms;
            }
        }
        // highest in the dark at its highest, or still climbing when it gets light, or past it when it gets dark (or now)
        boolean rising = altitude(L.planet, best + step, lat, lon) > bestAlt, setting = altitude(L.planet, best - step, lat, lon) > bestAlt;
        // clear then (a forecast's cloud under half), or no forecast to say
        if (t.hasForecast) {
            Tonight.Slot near = null;
            for (Tonight.Slot sl : t.slots) if (near == null || Math.abs(sl.ms - best) < Math.abs(near.ms - best)) near = sl;
            if (near != null && near.cloud == near.cloud && near.cloud >= 50) return null;
        }
        String where = BrightStars.constellation(Constellations.at(at(L.planet, jdTt(best)).dir));
        if (where == null || where.isEmpty()) where = Planets.NAMES[L.planet];
        String when = Tonight.clock(best, t.zone);
        String line;
        if (rising) line = String.format(Locale.US, "%s is %.0f° up at %s, before it gets light.", where, bestAlt, when);
        else if (setting && best > from) line = String.format(Locale.US, "%s is %.0f° up at %s, as it gets dark.", where, bestAlt, when);
        else if (setting) line = String.format(Locale.US, "%s is %.0f° up now.", where, bestAlt);
        else line = where + " is highest at " + when + ".";
        String how = bestAlt >= FLAT_ALT ? " Lay the phone down with its long side pointing north-south, or hold the Sky Window on " + where + "."
                : " Hold the Sky Window on " + where + ", or point the camera at it.";
        return "Mars point tonight: " + line + how;
    }

    // ------------------------------------------------------------------------------------------------

    static String readText(File f) {
        if (!f.isFile()) return null;
        try {
            Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
            try {
                StringBuilder sb = new StringBuilder();
                char[] b = new char[8192];
                int n;
                while ((n = r.read(b)) > 0) sb.append(b, 0, n);
                return sb.toString();
            } finally {
                r.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    static void writeText(File f, String text) throws IOException {
        File tmp = new File(f.getParentFile(), f.getName() + ".part");
        Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
        try {
            w.write(text);
        } finally {
            w.close();
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (!tmp.renameTo(f)) throw new IOException("rename failed");
        }
    }
}
