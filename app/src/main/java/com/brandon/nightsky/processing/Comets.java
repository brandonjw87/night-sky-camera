package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Comets (3.12): where a comet is from its orbit, how bright it is, and when it's worth going out for it.
 * <p>
 * An orbit is six numbers, referred to the J2000 ecliptic as JPL gives them: when the comet is nearest the Sun (T), how
 * near (q), how stretched the orbit is (e), and how it's tilted and turned (i, the node Ω, the perihelion's angle ω).
 * From them, as in Meeus's Astronomical Algorithms (1998, chapters 30, 33, 34 and 35): Kepler's equation for an ellipse,
 * solved by Newton's method; Landgraf's near-parabolic method for the nearly parabolic orbits most new comets have (and
 * Barker's equation for a true parabola); a hyperbola's own Kepler equation past that. The Earth comes from the planets'
 * own elements ({@link Planets}), one pass allows for the light's travel time, and the direction is J2000, as the
 * planets' are. The brightness is the comet's own law, m = H + 5 log Δ + K log r (Δ from the Earth, r from the Sun).
 * <p>
 * The comets are in assets/comets.json ({@link #parse}); the app puts them in place once ({@link #install}). What other
 * parts of the app can ask: {@link #all}, {@link #seen} (where and how bright at a moment), {@link #altAz},
 * {@link #shown} (inside the dates it's drawn), {@link #tonight} (the Tonight card's line), {@link #windows} (the
 * evenings each comet is worth looking for, for a list of what's coming up) and {@link #items} (the Sky Window's).
 */
public final class Comets {
    private Comets() {}

    /** Gauss's gravitational constant (radians a day), and the mean motion of an orbit 1 AU across (degrees a day). */
    static final double K_GAUSS = 0.01720209895, N1 = 0.9856076686;
    /** Light's speed (AU a day). */
    static final double C_AU_DAY = 173.1446327;
    /** Orbits this nearly parabolic (eccentricity) are worked out by Landgraf's method; below it the ellipse's way. */
    static final double NEAR_MIN = 0.98, NEAR_MAX = 1.1;
    /** The Tonight card names a comet at least this bright (magnitude) and this high (degrees) at nautical dusk or dawn. */
    public static final double WORTH_MAG = 8, WORTH_ALT = 8;
    /** The Sun's height (degrees) at nautical dusk and dawn. */
    public static final double NAUTICAL = -12;
    /** A Moon at least this lit (0 to 1), up while the comet is, hides a faint comet in its light. */
    public static final double MOON_LIT = 0.5;
    /** A comet's colour on the window (the blue-green of its glowing gas). */
    public static final int COLOUR = 0xFF8CF5D2;

    // ------------------------------------------------------------------------------------------------
    // the comets

    /** One comet: its orbit, its brightness law, the dates it's shown, its words. */
    public static final class Comet {
        /** "encke"; "Comet Encke"; "2P/Encke". */
        public String id = "", name = "", designation = "";
        /** Perihelion (TT Julian date), its distance (AU), the eccentricity, and the tilt, node and perihelion's angle (degrees, J2000 ecliptic). */
        public double tJd, q, e, iDeg, nodeDeg, periDeg;
        /** The brightness law: m = h + 5 log Δ + k log r. */
        public double h, k;
        /** The evenings it's drawn and named (yyyy-MM-dd, both included), and the day it's lost in the twilight ("" if not said). */
        public String from = "", to = "", gone = "";
        /** Its nucleus (km across; NaN unknown). */
        public double sizeKm = Double.NaN;
        /** A few words, and its story for the window's card. */
        public String about = "", story = "";

        /** Its period (years), NaN for an orbit that never comes back. */
        public double periodYears() {
            if (e >= 1) return Double.NaN;
            double a = q / (1 - e);
            return 360 / (N1 / Math.pow(a, 1.5)) / 365.25;
        }

        /** The Sky Hunt card for seeing it, and for photographing it. */
        public String cardId() {
            return "comet:" + id;
        }

        public String photoCardId() {
            return "comet:" + id + ":photo";
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static volatile List<Comet> installed = new ArrayList<Comet>();

    /** Puts the comets in place (the app does it once, from assets/comets.json). */
    public static void install(List<Comet> comets) {
        installed = comets == null ? new ArrayList<Comet>() : new ArrayList<Comet>(comets);
    }

    /** The comets in place (none until {@link #install}). */
    public static List<Comet> all() {
        return installed;
    }

    /** The comet with this id or name ("encke", "Comet Encke"), or null. */
    public static Comet find(String idOrName) {
        if (idOrName == null) return null;
        for (Comet c : installed) if (c.id.equalsIgnoreCase(idOrName) || c.name.equalsIgnoreCase(idOrName)) return c;
        return null;
    }

    /** The comets in comets.json's text (none if it can't be read; a comet without an orbit is left out). */
    public static List<Comet> parse(String json) {
        List<Comet> out = new ArrayList<Comet>();
        if (json == null) return out;
        JsonTree.Obj o;
        try {
            o = JsonTree.object(json);
        } catch (RuntimeException e) {
            return out;
        }
        for (JsonTree.Obj x : o.objs("comets")) {
            Comet c = new Comet();
            c.id = x.str("id", "");
            c.name = x.str("name", "");
            c.designation = x.str("designation", "");
            c.tJd = x.num("T", Double.NaN);
            c.q = x.num("q", Double.NaN);
            c.e = x.num("e", Double.NaN);
            c.iDeg = x.num("i", Double.NaN);
            c.nodeDeg = x.num("node", Double.NaN);
            c.periDeg = x.num("peri", Double.NaN);
            c.h = x.num("H", Double.NaN);
            c.k = x.num("K", 10);
            c.from = x.str("from", "");
            c.to = x.str("to", "");
            c.gone = x.str("gone", "");
            c.sizeKm = x.num("sizeKm", Double.NaN);
            c.about = x.str("about", "");
            c.story = x.str("story", "");
            boolean ok = !c.id.isEmpty() && !c.name.isEmpty() && c.q > 0 && c.e >= 0 && !Double.isNaN(c.tJd) && !Double.isNaN(c.iDeg)
                    && !Double.isNaN(c.nodeDeg) && !Double.isNaN(c.periDeg) && !Double.isNaN(c.h);
            if (ok) out.add(c);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt cards

    /** Points: found in the Sky Window (a few weeks every few years), and photographed (a fuzzy blob where it should be). */
    public static final int SEEN_POINTS = 100, PHOTO_POINTS = 200;

    /** The Sky Hunt card a comet in the window is caught as ("comet:encke"), or null. */
    public static String cardIdOf(String name) {
        Comet c = find(name);
        return c == null ? null : c.cardId();
    }

    /** Each comet's two cards: seen (aimed at in the Sky Window) and photographed (measured in a Comet preset session). */
    static void addCards(SkyHunt.Deck d) {
        for (Comet c : installed) {
            String until = c.gone.isEmpty() ? "" : " (until " + dayWords(c.gone) + " " + c.gone.substring(0, 4) + ")";
            SkyHunt.Card seen = new SkyHunt.Card(c.cardId(), c.name, SkyHunt.Set.COMETS, SEEN_POINTS);
            seen.about = "a comet, found in the Sky Window while it's here" + until;
            seen.find = c.name;
            d.add(seen);
            SkyHunt.Card photo = new SkyHunt.Card(c.photoCardId(), c.name + ", photographed", SkyHunt.Set.COMETS, PHOTO_POINTS);
            photo.about = "your own photo of it: its fuzzy head found where it should be, with the Comet preset";
            photo.find = c.name;
            d.add(photo);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the orbit

    /** Kepler's equation for an ellipse, E - e sin E = M, by Newton's method (from E = π for a long ellipse) to 1e-12. */
    public static double keplerE(double M, double e) {
        double m = M % (2 * Math.PI);
        if (m < 0) m += 2 * Math.PI;
        double E = e > 0.8 ? Math.PI : m;
        for (int i = 0; i < 100; i++) {
            double d = (E - e * Math.sin(E) - m) / (1 - e * Math.cos(E));
            E -= d;
            if (Math.abs(d) < 1e-12) break;
        }
        return E + (M - m);
    }

    /** A hyperbola's Kepler equation, e sinh H - H = M, by Newton's method. */
    static double keplerH(double M, double e) {
        double H = Math.signum(M) * Math.log(2 * Math.abs(M) / e + 1.8);
        for (int i = 0; i < 100; i++) {
            double d = (e * Math.sinh(H) - H - M) / (e * Math.cosh(H) - 1);
            H -= d;
            if (Math.abs(d) < 1e-12) break;
        }
        return H;
    }

    /** A true parabola (Barker's equation, Meeus ch. 34): {true anomaly (radians), distance from the Sun (AU)} {@code dt} days from perihelion. */
    public static double[] parabolic(double q, double dt) {
        double w = 3 * K_GAUSS / Math.sqrt(2) / Math.pow(q, 1.5) * dt;
        double y = Math.cbrt(w / 2 + Math.sqrt(w * w / 4 + 1));
        double s = y - 1 / y;
        return new double[]{2 * Math.atan(s), q * (1 + s * s)};
    }

    /**
     * A nearly parabolic orbit by Landgraf's method (Meeus ch. 35): {true anomaly (radians), distance from the Sun (AU)}
     * {@code dt} days from perihelion, or null when the series doesn't settle (too far from a parabola for that moment).
     */
    public static double[] nearParabolic(double q, double e, double dt) {
        if (dt == 0) return new double[]{0, q};
        final double d1 = 10000, d = 1e-9;
        double q1 = K_GAUSS * Math.sqrt((1 + e) / q) / (2 * q);
        double g = (1 - e) / (1 + e);
        double q2 = q1 * dt;
        double s = 2 / (3 * Math.abs(q2));
        s = 2 / Math.tan(2 * Math.atan(Math.cbrt(Math.tan(Math.atan(s) / 2))));
        if (dt < 0) s = -s;
        if (e != 1) {
            int l = 0;
            while (true) {
                double s0 = s, z = 1, y = s * s, g1 = -y * s;
                double q3 = q2 + 2 * g * s * y / 3;
                while (true) {
                    z += 1;
                    g1 = -g1 * g * y;
                    double z1 = (z - (z + 1) * g) / (2 * z + 1);
                    double f = z1 * g1;
                    q3 += f;
                    if (z > 50 || Math.abs(f) > d1) return null;
                    if (Math.abs(f) <= d) break;
                }
                if (++l > 50) return null;
                while (true) {
                    double s1 = s;
                    s = (2 * s * s * s / 3 + q3) / (s * s + 1);
                    if (Math.abs(s - s1) <= d) break;
                }
                if (Math.abs(s - s0) <= d) break;
            }
        }
        double v = 2 * Math.atan(s);
        double r = q * (1 + e) / (1 + e * Math.cos(v));
        return new double[]{v, r};
    }

    /** Where the comet is on its orbit at a TT Julian date: {true anomaly (radians), distance from the Sun (AU)}. */
    public static double[] onOrbit(Comet c, double jdTt) {
        double dt = jdTt - c.tJd, e = c.e, q = c.q;
        if (e >= NEAR_MIN && e <= NEAR_MAX) {
            double[] vr = e == 1 ? parabolic(q, dt) : nearParabolic(q, e, dt);
            if (vr != null) return vr;
        }
        if (e < 1) return elliptic(q, e, dt);
        if (e == 1) return parabolic(q, dt);
        return hyperbolic(q, e, dt);
    }

    /** An ellipse by Kepler's equation (Meeus ch. 30): {true anomaly (radians), distance from the Sun (AU)} {@code dt} days from perihelion. */
    public static double[] elliptic(double q, double e, double dt) {
        double a = q / (1 - e);
        double M = N1 * Astro.DEG / Math.pow(a, 1.5) * dt;
        double E = keplerE(M, e);
        double v = 2 * Math.atan2(Math.sqrt(1 + e) * Math.sin(E / 2), Math.sqrt(1 - e) * Math.cos(E / 2));
        return new double[]{v, a * (1 - e * Math.cos(E))};
    }

    /** A hyperbola: {true anomaly (radians), distance from the Sun (AU)} {@code dt} days from perihelion. */
    public static double[] hyperbolic(double q, double e, double dt) {
        double a = q / (e - 1);
        double M = K_GAUSS / Math.pow(a, 1.5) * dt;
        double H = keplerH(M, e);
        double v = 2 * Math.atan(Math.sqrt((e + 1) / (e - 1)) * Math.tanh(H / 2));
        return new double[]{v, q * (1 + e) / (1 + e * Math.cos(v))};
    }

    /** The comet's place from the Sun (AU, J2000 ecliptic) at a TT Julian date. */
    public static double[] helioEcliptic(Comet c, double jdTt) {
        double[] vr = onOrbit(c, jdTt);
        double u = c.periDeg * Astro.DEG + vr[0], node = c.nodeDeg * Astro.DEG, inc = c.iDeg * Astro.DEG, r = vr[1];
        double cu = Math.cos(u), su = Math.sin(u), co = Math.cos(node), so = Math.sin(node), ci = Math.cos(inc), si = Math.sin(inc);
        return new double[]{r * (co * cu - so * su * ci), r * (so * cu + co * su * ci), r * su * si};
    }

    /** Ecliptic to equatorial, both J2000. */
    static double[] equatorial(double[] v) {
        double ce = Math.cos(Planets.EPS), se = Math.sin(Planets.EPS);
        return new double[]{v[0], ce * v[1] - se * v[2], se * v[1] + ce * v[2]};
    }

    /** A comet as seen from the Earth at a moment. */
    public static final class Seen {
        /** Geocentric J2000 direction (unit vector), and a point along its tail seen from here (J2000 unit vector). */
        public double[] dir, tailDir;
        /** From the Sun, J2000 equatorial (AU), where the light left it. */
        public double[] helio;
        /** Distance from the Earth and from the Sun (AU), how far it looks from the Sun (degrees), its magnitude, its tail's length on the sky (degrees). */
        public double distAu, sunAu, elongDeg, mag, tailDeg;
    }

    /** The comet seen from the Earth's middle at a TT Julian date: one pass for the light's travel time. */
    public static Seen seen(Comet c, double jdTt) {
        double[] earth = equatorial(Planets.helio(2, jdTt));
        double[] p = equatorial(helioEcliptic(c, jdTt));
        double d = dist(p, earth);
        p = equatorial(helioEcliptic(c, jdTt - d / C_AU_DAY));
        double[] g = {p[0] - earth[0], p[1] - earth[1], p[2] - earth[2]};
        Seen s = new Seen();
        s.distAu = norm(g);
        s.sunAu = norm(p);
        s.helio = p;
        s.dir = new double[]{g[0] / s.distAu, g[1] / s.distAu, g[2] / s.distAu};
        double[] sun = {-earth[0], -earth[1], -earth[2]};
        s.elongDeg = Astro.sep(s.dir, sun) / Astro.DEG;
        s.mag = c.h + 5 * Math.log10(s.distAu) + c.k * Math.log10(s.sunAu);
        // the tail streams straight away from the Sun: a point a little way along it, as seen from here
        double l = 0.02 * s.distAu;
        double[] t = {g[0] + l * p[0] / s.sunAu, g[1] + l * p[1] / s.sunAu, g[2] + l * p[2] / s.sunAu};
        double tn = norm(t);
        s.tailDir = new double[]{t[0] / tn, t[1] / tn, t[2] / tn};
        s.tailDeg = Math.max(1, Math.min(3, 1 / s.sunAu));
        return s;
    }

    /** The comet's height and compass direction (degrees) from a place at a moment (Unix ms). */
    public static double[] altAz(Comet c, long utcMs, double latDeg, double lonDeg) {
        double jd = Astro.jdUtc(utcMs);
        double[] e = enu(seen(c, Astro.jdTt(jd)).dir, jd, latDeg, lonDeg);
        return new double[]{Astro.altitude(e) / Astro.DEG, Astro.azimuth(e) / Astro.DEG};
    }

    static double[] enu(double[] j2000, double jdUtc, double latDeg, double lonDeg) {
        double[] e = new double[3];
        Rot.apply(Astro.j2000ToEnu(jdUtc, latDeg * Astro.DEG, lonDeg * Astro.DEG), j2000[0], j2000[1], j2000[2], e);
        return e;
    }

    /** The comet's closest approach to the Earth between two TT Julian dates: {TT Julian date, distance (AU)}. */
    public static double[] closest(Comet c, double jd0, double jd1) {
        double best = Double.MAX_VALUE, bestJd = jd0;
        for (double j = jd0; j <= jd1; j += 0.25) {
            double d = seen(c, j).distAu;
            if (d < best) {
                best = d;
                bestJd = j;
            }
        }
        double lo = Math.max(jd0, bestJd - 0.25), hi = Math.min(jd1, bestJd + 0.25);
        for (int i = 0; i < 60; i++) {
            double m1 = lo + (hi - lo) / 3, m2 = hi - (hi - lo) / 3;
            if (seen(c, m1).distAu < seen(c, m2).distAu) hi = m2;
            else lo = m1;
        }
        double j = (lo + hi) / 2;
        return new double[]{j, seen(c, j).distAu};
    }

    // ------------------------------------------------------------------------------------------------
    // the dates it's shown

    /**
     * Whether a moment falls in the evenings the comet is drawn ({@link Comet#from} to {@link Comet#to}), the evening
     * taken by the place's own clock of the Sun (its longitude): until noon there, the evening before.
     */
    public static boolean shown(Comet c, long utcMs, double lonDeg) {
        if (c.from.isEmpty() || c.to.isEmpty()) return true;
        String ev = date(utcMs + Math.round(lonDeg / 15 * 3600_000L) - 12 * 3600_000L, TimeZone.getTimeZone("UTC"));
        return ev.compareTo(c.from) >= 0 && ev.compareTo(c.to) <= 0;
    }

    static String date(long ms, TimeZone z) {
        Calendar cal = Calendar.getInstance(z, Locale.US);
        cal.setTimeInMillis(ms);
        return String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky Window's

    /**
     * The comets drawn in the Sky Window at a moment from a place: those inside their dates, placed, with their words
     * (its brightness and where it is: the window's card), coloured {@link #COLOUR}.
     */
    public static List<SkyWindow.Item> items(long utcMs, double latDeg, double lonDeg) {
        List<SkyWindow.Item> out = new ArrayList<SkyWindow.Item>();
        for (Comet c : installed) {
            if (!shown(c, utcMs, lonDeg)) continue;
            Seen s = seen(c, Astro.jdTt(Astro.jdUtc(utcMs)));
            SkyWindow.Item it = new SkyWindow.Item(c.name, SkyWindow.Kind.COMET);
            it.dir = s.dir;
            it.mag = s.mag;
            it.km = s.distAu * Astro.AU_KM;
            it.colour = COLOUR;
            it.shoot = "comet";
            it.tailDeg = s.tailDeg;
            it.constellation = Constellations.at(s.dir);
            it.about = String.format(Locale.US, "a comet, about magnitude %.1f: %s", s.mag, eyes(s.mag));
            it.story = (c.story.isEmpty() ? "" : c.story + " ") + String.format(Locale.US,
                    "Tonight it's %s km from us and %s km from the Sun, and its tail points away from the Sun.",
                    Probes.bigNumber(s.distAu * Astro.AU_KM), Probes.bigNumber(s.sunAu * Astro.AU_KM));
            out.add(it);
        }
        return out;
    }

    /** What to see it with, at a magnitude. */
    public static String eyes(double mag) {
        return mag <= 4.5 ? "binoculars, or your own eyes from a dark place" : "binoculars";
    }

    /** The tail's sky direction and length (degrees) for a comet in the window's sky at a moment, or null. */
    public static Seen seenNow(String name, long utcMs) {
        Comet c = find(name);
        return c == null ? null : seen(c, Astro.jdTt(Astro.jdUtc(utcMs)));
    }

    /** A comet's J2000 direction at a moment (it moves night to night), or {@code fallback} if it isn't one. */
    public static double[] dirOf(String name, long utcMs, double[] fallback) {
        Seen s = seenNow(name, utcMs);
        return s == null ? fallback : s.dir;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    static final String[] COMPASS16 = {"north", "north-north-east", "north-east", "east-north-east", "east", "east-south-east", "south-east",
            "south-south-east", "south", "south-south-west", "south-west", "west-south-west", "west", "west-north-west", "north-west",
            "north-north-west"};

    /** "west-south-west": the 16 points of the compass, for a comet low in the twilight, where it pays to be exact. */
    public static String compass16(double azDeg) {
        int k = (int) Math.floor(((azDeg % 360 + 360) % 360 + 11.25) / 22.5) % 16;
        return COMPASS16[k];
    }

    /** "14° up in the west-south-west" (the Sky Pointer's words, on 16 points). */
    public static String where(double altDeg, double azDeg) {
        if (altDeg >= 85) return "straight overhead";
        if (altDeg >= 4) return String.format(Locale.US, "%d° up in the %s", Math.round(altDeg), compass16(azDeg));
        if (altDeg >= -2) return "on the horizon in the " + compass16(azDeg);
        if (altDeg <= -85) return "straight under your feet";
        return String.format(Locale.US, "%d° below the horizon, %s", Math.round(-altDeg), compass16(azDeg));
    }

    /** "1 February". */
    static String dayWords(String day) {
        Calendar c = NightGuide.calendar(day, TimeZone.getTimeZone("UTC"));
        SimpleDateFormat f = new SimpleDateFormat("d MMMM", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(c.getTimeInMillis()));
    }

    /** "Sunday 24 January". */
    static String eveningWords(String day) {
        Calendar c = NightGuide.calendar(day, TimeZone.getTimeZone("UTC"));
        SimpleDateFormat f = new SimpleDateFormat("EEEE d MMMM", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(c.getTimeInMillis()));
    }

    static String nextDay(String day, int n) {
        Calendar c = NightGuide.calendar(day, TimeZone.getTimeZone("UTC"));
        c.add(Calendar.DAY_OF_MONTH, n);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    // ------------------------------------------------------------------------------------------------
    // tonight

    /** A comet on one evening from one place. */
    public static final class Night {
        public Comet comet;
        /** The evening (yyyy-MM-dd). */
        public String evening = "";
        /** The moment looked at: nautical dusk (or, for a morning comet, the next nautical dawn), Unix ms; 0 if the Sun never gets that low. */
        public long atMs;
        /** Its height, compass direction (degrees) and magnitude then, and whether that's the morning's. */
        public double altDeg = Double.NaN, azDeg = Double.NaN, mag = Double.NaN;
        public boolean morning;
        /** Inside its dates, bright and high enough ({@link #WORTH_MAG}, {@link #WORTH_ALT}): worth going out for. */
        public boolean worth;
        /** A Moon at least {@link #MOON_LIT} lit is up while the comet is: its light hides the comet. */
        public boolean moonHides;
        /** With the Moon in the way: the next evening it's worth it without (yyyy-MM-dd; "" if none before it's gone). */
        public String clearAgain = "";
        /** "Comet Encke tonight: 19° up in the west-south-west at 6:15 PM, about magnitude 6.5: binoculars. Gone by 1 February." ("" when not worth it). */
        public String line = "";
    }

    /** Every comet worth going out for tonight (the night {@code nowMs} falls in), from a place; brightest first. */
    public static List<Night> tonight(long nowMs, double latDeg, double lonDeg, TimeZone z) {
        List<Night> out = new ArrayList<Night>();
        for (Comet c : installed) {
            Night n = tonight(c, nowMs, latDeg, lonDeg, z);
            if (n.worth) out.add(n);
        }
        Collections.sort(out, new java.util.Comparator<Night>() {
            @Override
            public int compare(Night a, Night b) {
                return Double.compare(a.mag, b.mag);
            }
        });
        return out;
    }

    /** A comet on the night {@code nowMs} falls in (its evening: before 6 AM, the day before), from a place. */
    public static Night tonight(Comet c, long nowMs, double latDeg, double lonDeg, TimeZone z) {
        Night n = evening(c, NightGuide.eveningOf(nowMs, z), latDeg, lonDeg, z);
        if (n.worth && n.moonHides) {
            String end = c.gone.isEmpty() ? c.to : c.gone;
            for (int k = 1; k <= 14; k++) {
                String ev = nextDay(n.evening, k);
                if (!end.isEmpty() && ev.compareTo(end) >= 0) break;
                Night m = evening(c, ev, latDeg, lonDeg, z);
                if (m.worth && !m.moonHides) {
                    n.clearAgain = ev;
                    break;
                }
            }
        }
        if (n.worth) n.line = line(n, z);
        return n;
    }

    /** A comet on the evening of {@code day} (yyyy-MM-dd) from a place: at nautical dusk, else at the next nautical dawn. */
    public static Night evening(Comet c, String day, double latDeg, double lonDeg, TimeZone z) {
        Night n = new Night();
        n.comet = c;
        n.evening = day;
        boolean inDates = (c.from.isEmpty() || day.compareTo(c.from) >= 0) && (c.to.isEmpty() || day.compareTo(c.to) <= 0);
        long noon = NightGuide.noonOf(day, z);
        long dusk = sunCrossing(noon, noon + 14 * 3600_000L, latDeg, lonDeg, false);
        long dawn = sunCrossing(noon + 12 * 3600_000L, noon + 24 * 3600_000L, latDeg, lonDeg, true);
        if (dusk > 0) look(n, c, dusk, latDeg, lonDeg, false);
        boolean good = n.atMs > 0 && n.altDeg >= WORTH_ALT && n.mag <= WORTH_MAG;
        if (!good && dawn > 0) {
            Night m = new Night();
            look(m, c, dawn, latDeg, lonDeg, true);
            if (m.altDeg >= WORTH_ALT && m.mag <= WORTH_MAG) {
                look(n, c, dawn, latDeg, lonDeg, true);
                good = true;
            }
        }
        n.worth = inDates && good;
        if (n.worth) n.moonHides = moonUp(c, n, latDeg, lonDeg);
        return n;
    }

    private static void look(Night n, Comet c, long at, double latDeg, double lonDeg, boolean morning) {
        double jd = Astro.jdUtc(at);
        Seen s = seen(c, Astro.jdTt(jd));
        double[] e = enu(s.dir, jd, latDeg, lonDeg);
        n.atMs = at;
        n.altDeg = Astro.altitude(e) / Astro.DEG;
        n.azDeg = Astro.azimuth(e) / Astro.DEG;
        n.mag = s.mag;
        n.morning = morning;
    }

    /**
     * Whether a Moon at least {@link #MOON_LIT} lit is up (above the horizon) at any moment the comet is worth looking
     * at: from nautical dusk until it sinks under {@link #WORTH_ALT} (at most three hours), or for a morning comet from when
     * it's that high (at most three hours before) until nautical dawn. Every ten minutes.
     */
    static boolean moonUp(Comet c, Night n, double latDeg, double lonDeg) {
        if (MoonGeo.view(n.atMs, latDeg, lonDeg).illum < MOON_LIT) return false;
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        long step = 10 * 60_000L;
        for (int k = 0; k <= 18; k++) {
            long t = n.morning ? n.atMs - k * step : n.atMs + k * step;
            if (k > 0 && altAz(c, t, latDeg, lonDeg)[0] < WORTH_ALT) break;
            if (Astro.altitude(Astro.moonEnu(t, lat, lon)) > 0) return true;
        }
        return false;
    }

    /** When the Sun crosses {@link #NAUTICAL} between two moments, going down (or up, {@code rising}); 0 if it doesn't. */
    static long sunCrossing(long from, long to, double latDeg, double lonDeg, boolean rising) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        long step = 10 * 60_000L;
        double prev = Astro.altitude(Astro.sunEnu(from, lat, lon)) / Astro.DEG - NAUTICAL;
        for (long t = from + step; t <= to; t += step) {
            double a = Astro.altitude(Astro.sunEnu(t, lat, lon)) / Astro.DEG - NAUTICAL;
            if (rising ? prev < 0 && a >= 0 : prev >= 0 && a < 0) {
                long lo = t - step, hi = t;
                while (hi - lo > 5_000L) {
                    long m = (lo + hi) / 2;
                    double am = Astro.altitude(Astro.sunEnu(m, lat, lon)) / Astro.DEG - NAUTICAL;
                    if (rising ? am < 0 : am >= 0) lo = m;
                    else hi = m;
                }
                return (lo + hi) / 2;
            }
            prev = a;
        }
        return 0;
    }

    /** The Tonight card's line for a comet worth it. */
    static String line(Night n, TimeZone z) {
        Comet c = n.comet;
        StringBuilder sb = new StringBuilder();
        sb.append(c.name).append(n.morning ? " before dawn: " : " tonight: ").append(where(n.altDeg, n.azDeg)).append(" at ")
                .append(Tonight.clock(n.atMs, z)).append(String.format(Locale.US, ", about magnitude %.1f", n.mag));
        if (n.moonHides) {
            sb.append(", but the Moon's light hides it tonight");
            if (!n.clearAgain.isEmpty()) sb.append(" (it's out of the way again on ").append(eveningWords(n.clearAgain)).append(")");
            sb.append('.');
        } else {
            sb.append(": ").append(eyes(n.mag)).append('.');
        }
        if (!c.gone.isEmpty()) sb.append(" Gone by ").append(dayWords(c.gone)).append('.');
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------
    // the evenings ahead (for a list of what's coming up)

    /** The evenings a comet is worth going out for, from a place. */
    public static final class Window {
        public Comet comet;
        /** The first and last evenings it's worth it (yyyy-MM-dd), and those of them without the Moon in the way ("" if none). */
        public String first = "", last = "", clearFirst = "", clearLast = "";
        /** Nautical dusk (or dawn) on the first and the last of those evenings (Unix ms). */
        public long firstMs, lastMs;
        /** The best evening (brightest without the Moon in the way, else brightest), and its night. */
        public Night best;
        /** Every evening looked at, worth it or not, in order. */
        public final List<Night> nights = new ArrayList<Night>();
        /** "Comet Encke: evenings from 16 to 29 January, best 24 to 29 January, in the west-south-west after dusk (binoculars)." */
        public String line = "";
    }

    /**
     * Each comet's evenings worth going out for between two moments (the evenings they fall in), from a place: the
     * comets with at least one, soonest first. For a list of what's coming up: each one's dates, and its best evening to
     * show.
     */
    public static List<Window> windows(double latDeg, double lonDeg, TimeZone z, long fromMs, long toMs) {
        List<Window> out = new ArrayList<Window>();
        String a = NightGuide.eveningOf(fromMs, z), b = NightGuide.eveningOf(toMs, z);
        for (Comet c : installed) {
            String s = a.compareTo(c.from) >= 0 || c.from.isEmpty() ? a : c.from;
            String e = c.to.isEmpty() || b.compareTo(c.to) <= 0 ? b : c.to;
            Window w = new Window();
            w.comet = c;
            for (String ev = s; ev.compareTo(e) <= 0; ev = nextDay(ev, 1)) {
                Night n = evening(c, ev, latDeg, lonDeg, z);
                w.nights.add(n);
                if (!n.worth) continue;
                if (w.first.isEmpty()) {
                    w.first = ev;
                    w.firstMs = n.atMs;
                }
                w.last = ev;
                w.lastMs = n.atMs;
                if (!n.moonHides) {
                    if (w.clearFirst.isEmpty()) w.clearFirst = ev;
                    w.clearLast = ev;
                }
                boolean better = w.best == null || (w.best.moonHides && !n.moonHides) || (w.best.moonHides == n.moonHides && n.mag < w.best.mag);
                if (better) w.best = n;
            }
            if (w.first.isEmpty()) continue;
            Night bn = w.best;
            w.line = String.format(Locale.US, "%s: %s from %s to %s%s, %s the %s (%s).", c.name, bn.morning ? "mornings" : "evenings",
                    dayWords(w.first), dayWords(w.last), w.clearFirst.isEmpty() || w.clearFirst.equals(w.first) && w.clearLast.equals(w.last) ? ""
                            : ", best " + dayWords(w.clearFirst) + " to " + dayWords(w.clearLast) + " with the Moon out of the way",
                    bn.morning ? "before dawn, low in" : "after dusk, low in", compass16(bn.azDeg), eyes(bn.mag));
            out.add(w);
        }
        Collections.sort(out, new java.util.Comparator<Window>() {
            @Override
            public int compare(Window x, Window y) {
                return Long.compare(x.firstMs, y.firstMs);
            }
        });
        return out;
    }

    // ------------------------------------------------------------------------------------------------

    private static double norm(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private static double dist(double[] a, double[] b) {
        double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
        return Math.sqrt(x * x + y * y + z * z);
    }
}
