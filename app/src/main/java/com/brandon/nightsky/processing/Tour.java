package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Star-hop tours (3.11) for the Sky Window: a voice takes you from one star to the next, the way people find their way
 * round the sky without a phone. "Find Orion's belt... Now follow the belt down and to the left, about two fists, to the
 * brightest star in the whole night sky." Each hop is measured in hands held out at arm's length (a fist is about 10°,
 * three fingers held together 5°, a little finger 1°: NASA's Night Sky Network), and told the way it runs across the
 * screen as you hold the phone.
 * <p>
 * The tours are written in {@code assets/tours.json}: each is a list of steps, a step being what to find (named as the
 * window names it), the star its hop starts from, what to say to find it, what to say when it's found, and whether the
 * hop is drawn. Tonight's planets are made from the night itself ({@link NightGuide#planets}). A step is skipped, and
 * why is said, when its target is lower than {@link #MIN_ALT} (behind the trees and houses) or the Sun is higher than
 * {@link #MAX_SUN} (the sky's too bright). A step is found when the window's middle stays on its target for
 * {@link #HOLD_MS}, as Find's guide tells it; a tour finished earns its Sky Hunt card.
 */
public final class Tour {
    /** Hands at arm's length (degrees): a fist, three fingers held together, a little finger. */
    public static final double FIST = 10, THREE_FINGERS = 5, LITTLE_FINGER = 1;
    /** A step is skipped when its target is lower than this (degrees)... */
    public static final double MIN_ALT = 5;
    /** ...or when the Sun is higher than this (degrees), unless the target is this bright (the Moon, Venus). */
    public static final double MAX_SUN = -6, TWILIGHT_MAG = -3.5;
    /** The middle on the target this long and it's found (ms). */
    public static final long HOLD_MS = 1000;
    /** On the target: within this of the middle (degrees), or within this share of a big target's size. */
    public static final double GOT_MIN = 2, GOT_SHARE = 0.6;
    /** A hop longer than this (degrees) is told by the compass (a step's far words) rather than along the sky. */
    public static final double FAR_DEG = 50;
    /** The drawn hop: this many points along it. */
    public static final int ARC_POINTS = 32;

    /** One step: what to find, the hop to it, what to say. */
    public static final class Step {
        /** What to find, as the window names it ("Sirius", "Pleiades"), and the star its hop starts from ("" for none). */
        public String target = "", from = "";
        /**
         * What to say to find it, the words for a hop longer than {@link #FAR_DEG} ("" for the same), and what to say when
         * it's found; the blanks ({where}, {dir}, {hands}...) filled by {@link #words}.
         */
        public String say = "", far = "", got = "";
        /** Whether the hop is drawn, a dashed line from {@link #from} to the target. */
        public boolean line;
        /** How big the target is (degrees): a big one counts as found farther from its middle. */
        public double sizeDeg;
    }

    public final String id, title, intro;
    /** The months it's best in (1 to 12; empty: any). */
    public final int[] months;
    public final List<Step> steps;
    /** Made from tonight's planets ({@link #tonight}) rather than written out. */
    public final boolean planets;
    /** Tonight's planets: the words for the first, for a hop, for a long hop; each planet's look and what's said when it's found. */
    public final String first, hop, far;
    public final Map<String, String> looks, gots;

    Tour(String id, String title, String intro, int[] months, List<Step> steps, boolean planets, String first, String hop, String far,
         Map<String, String> looks, Map<String, String> gots) {
        this.id = id;
        this.title = title;
        this.intro = intro;
        this.months = months;
        this.steps = steps;
        this.planets = planets;
        this.first = first;
        this.hop = hop;
        this.far = far;
        this.looks = looks;
        this.gots = gots;
    }

    /** Whether it's a tour for this month (1 to 12). */
    public boolean inSeason(int month) {
        if (months.length == 0) return true;
        for (int m : months) if (m == month) return true;
        return false;
    }

    /** The Sky Hunt card it earns. */
    public String cardId() {
        return "tour:" + id;
    }

    // ------------------------------------------------------------------------------------------------
    // the tours' file

    /** The tours in tours.json's text (none if it can't be read). */
    public static List<Tour> parse(String json) {
        List<Tour> out = new ArrayList<Tour>();
        if (json == null) return out;
        JsonTree.Obj o;
        try {
            o = JsonTree.object(json);
        } catch (RuntimeException e) {
            return out;
        }
        for (JsonTree.Obj t : o.objs("tours")) {
            String id = t.str("id", "");
            if (id.isEmpty()) continue;
            double[] m = t.nums("months");
            int[] months = new int[m.length];
            for (int i = 0; i < m.length; i++) months[i] = Double.isNaN(m[i]) ? 0 : (int) Math.round(m[i]);
            List<Step> steps = new ArrayList<Step>();
            for (JsonTree.Obj s : t.objs("steps")) {
                Step st = new Step();
                st.target = s.str("target", "");
                st.from = s.str("from", "");
                st.say = s.str("say", "");
                st.far = s.str("far", "");
                st.got = s.str("got", "");
                st.line = s.bool("line", !st.from.isEmpty());
                st.sizeDeg = Math.max(0, s.num("size", 0));
                if (!st.target.isEmpty()) steps.add(st);
            }
            Map<String, String> looks = new HashMap<String, String>(), gots = new HashMap<String, String>();
            JsonTree.Obj pl = t.obj("planet");
            if (pl != null) {
                for (String name : pl.map.keySet()) {
                    JsonTree.Obj w = pl.obj(name);
                    if (w == null) continue;
                    looks.put(name, w.str("looks", ""));
                    gots.put(name, w.str("got", ""));
                }
            }
            out.add(new Tour(id, t.str("title", id), t.str("intro", ""), months, steps, t.bool("tonight", false), t.str("first", ""),
                    t.str("hop", ""), t.str("far", ""), looks, gots));
        }
        return out;
    }

    /** Tonight's planets as a tour of its own, or the tour itself if it's written out. */
    public Tour tonight(SkyWindow.Sky s, TimeZone tz) {
        if (!planets || s == null) return this;
        Tonight night = Tonight.compute(s.latDeg, s.lonDeg, s.utcMs, tz, null, Double.NaN);
        List<NightGuide.PlanetNight> all = NightGuide.planets(night);
        // those up now first, the one that sets soonest leading (catch it before it goes); then those still to rise
        List<NightGuide.PlanetNight> up = new ArrayList<NightGuide.PlanetNight>(), later = new ArrayList<NightGuide.PlanetNight>();
        for (NightGuide.PlanetNight p : all) {
            SkyWindow.Item it = s.find(p.name);
            (it != null && it.altDeg >= MIN_ALT ? up : later).add(p);
        }
        Collections.sort(up, new Comparator<NightGuide.PlanetNight>() {
            @Override
            public int compare(NightGuide.PlanetNight a, NightGuide.PlanetNight b) {
                return a.toMs != b.toMs ? Long.compare(a.toMs, b.toMs) : Double.compare(a.mag, b.mag);
            }
        });
        Collections.sort(later, new Comparator<NightGuide.PlanetNight>() {
            @Override
            public int compare(NightGuide.PlanetNight a, NightGuide.PlanetNight b) {
                return Long.compare(a.fromMs, b.fromMs);
            }
        });
        up.addAll(later);
        List<Step> steps = new ArrayList<Step>();
        String prev = "";
        for (NightGuide.PlanetNight p : up) {
            Step st = new Step();
            st.target = p.name;
            st.from = prev;
            st.say = prev.isEmpty() ? first : hop;
            st.far = far;
            String g = gots.get(p.name);
            st.got = g != null && !g.isEmpty() ? g : "{name}!";
            st.line = !prev.isEmpty();
            steps.add(st);
            prev = p.name;
        }
        return new Tour(id, title, intro, months, steps, true, first, hop, far, looks, gots);
    }

    // ------------------------------------------------------------------------------------------------
    // the Sky Hunt cards

    /** The tours' cards: {id, name, about, points}; tours.json's tour "orion" earns "tour:orion". */
    public static final String[][] CARDS = {
            {"tour:orion", "Orion's signposts", "the belt to Sirius, Aldebaran and the Pleiades, then Betelgeuse, Rigel and the nebula", "60"},
            {"tour:hexagon", "The Winter Hexagon", "six of winter's brightest stars, hopped all the way round", "80"},
            {"tour:andromeda", "Cassiopeia to Andromeda", "from the Queen's W to a galaxy 2.5 million light years away", "80"},
            {"tour:northstar", "The North Star", "from the Big Dipper's pointers to Polaris", "40"},
            {"tour:planets", "Tonight's planets", "the planets out tonight, found one after another", "50"},
    };

    /** The tours' cards into Sky Hunt's deck. */
    public static void addCards(SkyHunt.Deck d) {
        for (String[] c : CARDS) {
            SkyHunt.Card k = new SkyHunt.Card(c[0], c[1], SkyHunt.Set.TOURS, Integer.parseInt(c[3]));
            k.about = c[2];
            d.add(k);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // finding the targets

    /**
     * A target by the window's name for it, in the window's sky {@code s} ("the " left off either way); else a named star
     * of the catalogue {@code c}, placed in that sky. Null if there's none.
     */
    public static SkyWindow.Item item(SkyWindow.Sky s, SkyWindow.Catalogue c, String name) {
        if (s == null || name == null || name.isEmpty()) return null;
        for (SkyWindow.Item t : s.items) if (t.name.equalsIgnoreCase(name)) return t;
        String n = bare(name);
        for (SkyWindow.Item t : s.items) if (bare(t.name).equals(n)) return t;
        if (c != null && c.stars != null) {
            Integer i = c.byLabel.get(name);
            if (i != null) {
                SkyWindow.Item it = new SkyWindow.Item(name, SkyWindow.Kind.STAR);
                it.dir = c.stars.vec(i);
                it.mag = c.stars.vmag[i];
                it.colour = c.colours[i];
                it.lightYears = c.stars.ly[i] > 0 ? c.stars.ly[i] : Double.NaN;
                SkyWindow.place(s, it);
                return it;
            }
        }
        return null;
    }

    static String bare(String n) {
        return n.toLowerCase(Locale.US).replace("the ", "").trim();
    }

    /** Within this of the middle (degrees) a target counts as found: {@link #GOT_MIN}, more for a big one. */
    public static double gotDeg(double sizeDeg) {
        return Math.max(GOT_MIN, GOT_SHARE * sizeDeg);
    }

    /**
     * Why a step's target can't be found now, from the window's sky {@code s} ("" if it can): "Sirius: it's below the
     * horizon until about 8:10 PM", "the Pleiades: the sky's still too bright to see it until about 5:21 PM".
     */
    public static String skipWhy(SkyWindow.Item it, SkyWindow.Sky s, TimeZone tz) {
        if (it == null || s == null) return "";
        String name = spoken(it);
        if (s.sunAltDeg > MAX_SUN && !(it.mag <= TWILIGHT_MAG)) {
            long dark = whenDark(s.utcMs, s.latDeg, s.lonDeg);
            return name + ": the sky's still too bright to see it" + (dark > 0 ? " until about " + SkyWindow.clock(dark, tz) : "");
        }
        if (!(it.altDeg >= MIN_ALT)) {
            String low = it.altDeg < 0 ? "below the horizon" : "too low, behind the trees and houses";
            long up = whenUp(it, s.utcMs, s.latDeg, s.lonDeg);
            return name + ": it's " + low + (up > 0 ? " until about " + SkyWindow.clock(up, tz) : " tonight");
        }
        return "";
    }

    /** When {@code it} is next {@link #MIN_ALT} up, within 14 hours (UTC ms, to 5 minutes; -1: not by then). */
    public static long whenUp(SkyWindow.Item it, long fromMs, double latDeg, double lonDeg) {
        for (int k = 1; k <= 14 * 12; k++) {
            long t = fromMs + k * 300_000L;
            if (SkyWindow.alt(it, t, latDeg, lonDeg) >= MIN_ALT) return t;
        }
        return -1;
    }

    /** When the Sun is next {@link #MAX_SUN} down, within 18 hours (UTC ms, to 5 minutes; -1: not by then). */
    public static long whenDark(long fromMs, double latDeg, double lonDeg) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        for (int k = 1; k <= 18 * 12; k++) {
            long t = fromMs + k * 300_000L;
            if (Astro.altitude(Astro.sunEnu(t, lat, lon)) / Astro.DEG <= MAX_SUN) return t;
        }
        return -1;
    }

    /** Whether a tour can be done now, or from when. */
    public static final class Status {
        /** Its targets are up in a dark enough sky now. */
        public boolean now;
        /** When they will be (UTC ms; 0: not in the next 16 hours). */
        public long fromMs;
        /** How many of its targets are up now, of how many. */
        public int up, of;
        /** "Up now", "From 9:15 PM", "Not up tonight". */
        public String words = "";
    }

    /**
     * Which tours are up: a tour can be done when the sky is dark enough ({@link #MAX_SUN}) and nearly all its targets
     * (four in five; for tonight's planets two, or the one) are {@link #MIN_ALT} up. From the window's sky {@code s}, or
     * the first quarter hour in the next 16 when they will be.
     */
    public static Status status(Tour t, SkyWindow.Sky s, SkyWindow.Catalogue c, TimeZone tz) {
        Status st = new Status();
        if (t == null || s == null) return st;
        List<SkyWindow.Item> its = new ArrayList<SkyWindow.Item>();
        for (Step p : t.steps) {
            SkyWindow.Item it = item(s, c, p.target);
            if (it != null && !its.contains(it)) its.add(it);
        }
        st.of = its.size();
        if (its.isEmpty()) {
            st.words = t.planets ? "No planets out tonight" : "Not from here";
            return st;
        }
        for (SkyWindow.Item it : its) if (it.altDeg >= MIN_ALT) st.up++;
        if (s.sunAltDeg <= MAX_SUN && enough(t, st.up, st.of)) {
            st.now = true;
            st.fromMs = s.utcMs;
            st.words = "Up now";
            return st;
        }
        double lat = s.latDeg * Astro.DEG, lon = s.lonDeg * Astro.DEG;
        for (int k = 1; k <= 64 && st.fromMs == 0; k++) {
            long u = s.utcMs + k * 900_000L;
            if (Astro.altitude(Astro.sunEnu(u, lat, lon)) / Astro.DEG > MAX_SUN) continue;
            int n = 0;
            for (SkyWindow.Item it : its) if (SkyWindow.alt(it, u, s.latDeg, s.lonDeg) >= MIN_ALT) n++;
            if (enough(t, n, its.size())) st.fromMs = u;
        }
        st.words = st.fromMs > 0 ? "From " + SkyWindow.clock(st.fromMs, tz) : "Not up tonight";
        return st;
    }

    static boolean enough(Tour t, int up, int of) {
        if (of <= 0) return false;
        return t.planets ? up >= Math.min(2, of) : up * 5 >= of * 4;
    }

    // ------------------------------------------------------------------------------------------------
    // the hops

    /** A hop as it is now: where it starts and ends (east-north-up), how long it is (degrees), which way it runs. */
    public static final class Hop {
        public double[] a, b;
        public double deg = Double.NaN;
        /** Which way it runs on the screen as the phone is held (x to the right, y down), NaN when it can't be told. */
        public double dx = Double.NaN, dy = Double.NaN;
    }

    /**
     * The hop from {@code from} to {@code to} (placed in the same sky) as the window {@code v} shows it now; with no window
     * (the phone's way not known yet), the way it runs for a phone held upright, by the horizon.
     */
    public static Hop hop(SkyWindow.Item from, SkyWindow.Item to, SkyWindow.View v) {
        Hop h = new Hop();
        if (from == null || to == null || from.enu == null || to.enu == null) return h;
        h.a = from.enu;
        h.b = to.enu;
        h.deg = Astro.sep(h.a, h.b) / Astro.DEG;
        double[] w = v != null ? screenWay(v, h.a, h.b) : upright(h.a, h.b);
        if (w != null) {
            h.dx = w[0];
            h.dy = w[1];
        }
        return h;
    }

    /**
     * Which way the hop from {@code a} to {@code b} (east-north-up) runs on the screen where it starts: {dx, dy}, x to
     * the right and y down, as the dashed line shows it. When its start is behind the phone, the way to its end from the
     * middle of the screen (as Find's arrow points). Null if neither can be told.
     */
    public static double[] screenWay(SkyWindow.View v, double[] a, double[] b) {
        double sep = Astro.sep(a, b);
        if (v == null || !(sep > 1e-7)) return null;
        double[] m = slerp(a, b, Math.min(1, Astro.DEG / sep));
        double[] pa = new double[2], pm = new double[2];
        if (v.project(a, pa) && v.project(m, pm)) {
            double dx = pm[0] - pa[0], dy = pm[1] - pa[1];
            if (dx * dx + dy * dy > 1e-9) return new double[]{dx, dy};
        }
        double[] tv = v.inView(b);
        return tv[0] * tv[0] + tv[1] * tv[1] > 1e-12 ? new double[]{tv[0], tv[1]} : null;
    }

    /** The way from {@code a} to {@code b} (east-north-up) for a phone held upright facing {@code a}: {right, down}. */
    static double[] upright(double[] a, double[] b) {
        double[] up = {-a[2] * a[0], -a[2] * a[1], 1 - a[2] * a[2]};
        double n = Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]);
        if (n < 1e-9) return null;
        for (int k = 0; k < 3; k++) up[k] /= n;
        // facing a, the right hand is a x up (the way the compass bearings grow)
        double[] right = {a[1] * up[2] - a[2] * up[1], a[2] * up[0] - a[0] * up[2], a[0] * up[1] - a[1] * up[0]};
        double d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        double[] t = {b[0] - d * a[0], b[1] - d * a[1], b[2] - d * a[2]};
        double tr = t[0] * right[0] + t[1] * right[1] + t[2] * right[2], tu = t[0] * up[0] + t[1] * up[1] + t[2] * up[2];
        return tr * tr + tu * tu > 1e-18 ? new double[]{tr, -tu} : null;
    }

    /** The point a share {@code t} of the way along the great circle from {@code a} to {@code b} (unit vectors). */
    public static double[] slerp(double[] a, double[] b, double t) {
        double d = Math.max(-1, Math.min(1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2]));
        double w = Math.acos(d), s = Math.sin(w);
        if (s < 1e-9) return a.clone();
        double ka = Math.sin((1 - t) * w) / s, kb = Math.sin(t * w) / s;
        return new double[]{ka * a[0] + kb * b[0], ka * a[1] + kb * b[1], ka * a[2] + kb * b[2]};
    }

    /** {@code n} points along the great circle from {@code a} to {@code b}, both ends among them: the hop to draw. */
    public static double[][] arc(double[] a, double[] b, int n) {
        int m = Math.max(2, n);
        double[][] out = new double[m][];
        for (int k = 0; k < m; k++) out[k] = slerp(a, b, k / (double) (m - 1));
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** The way the screen's eight directions are said, from the right going round anticlockwise. */
    static final String[] WAYS = {"to the right", "up and to the right", "up", "up and to the left", "to the left", "down and to the left",
            "down", "down and to the right"};

    /** Which way a vector on the screen runs (x to the right, y down): "down and to the left" ("" for none). */
    public static String direction(double dx, double dy) {
        if (Double.isNaN(dx) || Double.isNaN(dy) || dx * dx + dy * dy < 1e-18) return "";
        double a = Math.toDegrees(Math.atan2(-dy, dx));
        int k = (int) Math.floor((((a % 360) + 360 + 22.5) % 360) / 45) % 8;
        return WAYS[k];
    }

    /**
     * The hand measure an angle is said as (degrees): half, one, two or three little fingers below 4°, three fingers
     * below 7.5°, then fists and half fists (a fist and three fingers is 15°).
     */
    public static double measure(double deg) {
        if (deg < 0.75) return 0.5;
        if (deg < 1.5) return LITTLE_FINGER;
        if (deg < 2.5) return 2;
        if (deg < 4) return 3;
        if (deg < 7.5) return THREE_FINGERS;
        return THREE_FINGERS * Math.round(deg / THREE_FINGERS);
    }

    static final String[] NUMBERS = {"no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve"};

    /** An angle (degrees) in hands at arm's length: "two fists", "a fist and three fingers", "three little fingers". */
    public static String hands(double deg) {
        if (Double.isNaN(deg) || deg < 0) return "";
        double m = measure(deg);
        if (m < 1) return "half a little finger";
        if (m < 2) return "a little finger";
        if (m < 3) return "two little fingers";
        if (m < 5) return "three little fingers";
        if (m < 10) return "three fingers";
        int halves = (int) Math.round(m / THREE_FINGERS), fists = halves / 2;
        String f = fists == 1 ? "a fist" : (fists < NUMBERS.length ? NUMBERS[fists] : String.valueOf(fists)) + " fists";
        return halves % 2 == 1 ? f + " and three fingers" : f;
    }

    /** Where something is, for someone looking for it: "in the south-east, about three fists up", "nearly straight overhead". */
    public static String whereWords(double altDeg, double azDeg) {
        String way = Probes.compass(azDeg);
        if (altDeg >= 80) return "nearly straight overhead";
        if (altDeg < 0) return "below the horizon in the " + way;
        return "in the " + way + ", about " + hands(altDeg) + " up";
    }

    /** A target as it's said: "the Pleiades", "the Andromeda Galaxy", "Sirius". */
    public static String spoken(SkyWindow.Item it) {
        return it.kind == SkyWindow.Kind.DEEP ? SkyHunt.the(it.name) : it.name;
    }

    /** The blanks a tour's words may have ({heat:Star} too). */
    public static final String[] BLANKS = {"where", "dir", "hands", "alt", "fists", "compass", "name", "heat", "looks"};

    /**
     * A tour's words with their blanks filled for target {@code to}, the hop {@code h} to it (null: none) and the star
     * catalogue {@code c} (for a star's heat): {where} where it is now, {dir} which way the hop runs on the screen,
     * {hands} how long the hop is, {alt} and {fists} how high it is (degrees, hands), {compass} its direction, {name},
     * {heat} its surface's heat as its card says it ({heat:Betelgeuse} another star's), {looks} a planet's look.
     */
    public static String words(String text, Tour t, SkyWindow.Item to, Hop h, SkyWindow.Catalogue c) {
        if (text == null) return "";
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int o = text.indexOf('{', i), e = o < 0 ? -1 : text.indexOf('}', o);
            if (o < 0 || e < 0) {
                b.append(text, i, text.length());
                break;
            }
            b.append(text, i, o).append(blank(text.substring(o + 1, e), t, to, h, c));
            i = e + 1;
        }
        // a blank left empty leaves no gap behind it
        return b.toString().replaceAll(" {2,}", " ").replace(" ,", ",").replace(" .", ".").trim();
    }

    static String blank(String key, Tour t, SkyWindow.Item to, Hop h, SkyWindow.Catalogue c) {
        if (key.startsWith("heat:")) return heat(c, key.substring(5));
        if (to == null) return "";
        if ("where".equals(key)) return whereWords(to.altDeg, to.azDeg);
        if ("dir".equals(key)) {
            String d = h != null ? direction(h.dx, h.dy) : "";
            return d.isEmpty() ? "toward the " + Probes.compass(to.azDeg) : d;
        }
        if ("hands".equals(key)) return h != null ? hands(h.deg) : "";
        if ("alt".equals(key)) return String.valueOf(Math.round(to.altDeg));
        if ("fists".equals(key)) return hands(Math.max(0, to.altDeg));
        if ("compass".equals(key)) return Probes.compass(to.azDeg);
        if ("name".equals(key)) return spoken(to);
        if ("heat".equals(key)) return heat(c, to.name);
        if ("looks".equals(key)) {
            String l = t != null ? t.looks.get(to.name) : null;
            return l != null ? l : "";
        }
        return "";
    }

    /** A named star's surface heat as its card says it ("6,000 °F"), "" if unknown. */
    static String heat(SkyWindow.Catalogue c, String star) {
        if (c == null || c.stars == null) return "";
        Integer i = c.byLabel.get(star);
        if (i == null) return "";
        double k = StarFacts.of(c.stars, i).kelvin;
        return Double.isNaN(k) ? "" : StarFacts.round2(StarFacts.fahrenheit(k)) + " °F";
    }

    /** What to say to find a step's target: its words, or its far words for a long hop. */
    public static String sayFor(Step st, Tour t, SkyWindow.Item to, Hop h, SkyWindow.Catalogue c) {
        boolean far = h != null && h.deg > FAR_DEG && !st.far.isEmpty();
        return words(far ? st.far : st.say, t, to, h, c);
    }

    // ------------------------------------------------------------------------------------------------
    // a tour going on

    /** A tour being done: which step, how many found, which skipped and why, and the hold on the target. */
    public static final class Run {
        public final Tour tour;
        /** The step being found: -1 before the first, the number of steps once it's over. */
        public int at = -1;
        public int found;
        /** Why each skipped step was skipped. */
        public final List<String> skipped = new ArrayList<String>();
        private long holdFrom = Long.MIN_VALUE;

        public Run(Tour t) {
            tour = t;
        }

        /** The step being found (null before the first and once it's over). */
        public Step step() {
            return at >= 0 && at < tour.steps.size() ? tour.steps.get(at) : null;
        }

        public boolean over() {
            return at >= tour.steps.size();
        }

        /**
         * On to the next step whose target can be seen in the window's sky {@code s}: those that can't be are skipped,
         * each with why. The words for them ("Skipping Sirius: it's below the horizon until about 8:10 PM."; "" for none).
         */
        public String next(SkyWindow.Sky s, SkyWindow.Catalogue c, TimeZone tz) {
            holdFrom = Long.MIN_VALUE;
            StringBuilder b = new StringBuilder();
            while (++at < tour.steps.size()) {
                Step st = tour.steps.get(at);
                SkyWindow.Item it = item(s, c, st.target);
                String why = it == null ? st.target + ": it isn't in the sky's list" : skipWhy(it, s, tz);
                if (why.isEmpty()) break;
                skipped.add(why);
                b.append(b.length() > 0 ? " " : "").append("Skipping ").append(why).append('.');
            }
            return b.toString();
        }

        /** The step being found, skipped by you: why it was, kept. */
        public void skipThis(String why) {
            if (step() != null) skipped.add(why);
        }

        /** The target in the window's middle ({@code got}) at {@code ms}: true once it's stayed there {@link #HOLD_MS}. */
        public boolean hold(boolean got, long ms) {
            if (!got) {
                holdFrom = Long.MIN_VALUE;
                return false;
            }
            if (holdFrom == Long.MIN_VALUE) holdFrom = ms;
            return ms - holdFrom >= HOLD_MS;
        }

        /** How far along the hold is, 0 to 1. */
        public double held(long ms) {
            return holdFrom == Long.MIN_VALUE ? 0 : Math.max(0, Math.min(1, (ms - holdFrom) / (double) HOLD_MS));
        }

        /** The step's target found. */
        public void foundIt() {
            found++;
            holdFrom = Long.MIN_VALUE;
        }

        /** Enough found for the tour's Sky Hunt card: at least half its steps, and two or more (or its only one). */
        public boolean earned() {
            return found >= Math.min(2, tour.steps.size()) && found > 0 && 2 * found >= tour.steps.size();
        }
    }
}
