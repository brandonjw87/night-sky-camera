package com.brandon.nightsky.processing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The deep sky at its real size (3.12). The galaxies, star clusters and nebulae from OpenNGC (by Mattia Verga, under CC
 * BY-SA 4.0; {@code assets/deepsky.csv}, made by {@code tools/make_deepsky.py}): every Messier object, and the NGC and IC
 * ones to magnitude 7 north of 40° south. Each comes with how big it looks, how long and thin it is, and which way it's
 * turned, so the Sky Window can draw it as big as it really looks ({@link #ellipse}). The window's own 39 keep their
 * names, stories, distances and Sky Hunt cards and get their shapes from here; the rest are added, without cards. Also
 * our galaxy's frame: its middle, the edge we look out through, and where a thing is in our galaxy seen from above
 * ({@link #where}).
 */
public final class DeepSky {
    private DeepSky() {
    }

    /** What it looks like, for its drawing. */
    public enum Look {
        GALAXY, OPEN_CLUSTER, GLOBULAR, NEBULA, PLANETARY, REMNANT,
        /** A crowd of stars (a star cloud, the Double Cluster). */
        STAR_CLOUD,
        /** No size known (M40, M73): today's small oval. */
        SMALL,
        /** A point of our galaxy's frame: its middle, or the edge we look out through. */
        FRAME
    }

    /** One galaxy, cluster or nebula. */
    public static final class Obj {
        /** OpenNGC's name for it ("NGC0224"), its Messier number (0: none), its type ("G", "OCl", "PN"...), its common name. */
        public final String id, type, common;
        public final int messier;
        /** J2000 (degrees), V magnitude, the long and short axes (arcminutes), the long axis's turn from north through east (degrees), distance (light years). NaN: not known. */
        public final double raDeg, decDeg, mag, majArcmin, minArcmin, paDeg, lightYears;
        public final Look look;
        /** Its J2000 direction, and the ends of its long and short half-axes on the sky (null when its size isn't known). */
        public final double[] dir, major, minor;
        /** One that 3.12 adds to the window (not a Sky Hunt card); false for the window's own, which keep their cards. */
        public final boolean added;

        Obj(String id, int messier, double raDeg, double decDeg, String type, double mag, double majArcmin, double minArcmin, double paDeg,
            double lightYears, String common, boolean added) {
            this.id = id;
            this.messier = messier;
            this.raDeg = raDeg;
            this.decDeg = decDeg;
            this.type = type;
            this.mag = mag;
            this.majArcmin = majArcmin;
            this.minArcmin = minArcmin;
            this.paDeg = paDeg;
            this.lightYears = lightYears;
            this.common = common;
            this.added = added;
            double ra = raDeg * Astro.DEG, dec = decDeg * Astro.DEG;
            dir = Astro.vec(ra, dec);
            look = lookOf(type, majArcmin);
            if (Double.isNaN(majArcmin)) {
                major = minor = null;
            } else {
                // a circle of its long axis when it has no turn (as most clusters); else its own shape
                double a = majArcmin / 120 * Astro.DEG;
                double b = Double.isNaN(paDeg) || Double.isNaN(minArcmin) ? a : minArcmin / 120 * Astro.DEG;
                double pa = Double.isNaN(paDeg) ? 0 : paDeg * Astro.DEG;
                // north and east on the sky there
                double[] n = {-Math.sin(dec) * Math.cos(ra), -Math.sin(dec) * Math.sin(ra), Math.cos(dec)};
                double[] e = {-Math.sin(ra), Math.cos(ra), 0};
                major = new double[3];
                minor = new double[3];
                for (int k = 0; k < 3; k++) {
                    double u = Math.cos(pa) * n[k] + Math.sin(pa) * e[k], w = -Math.sin(pa) * n[k] + Math.cos(pa) * e[k];
                    major[k] = Math.cos(a) * dir[k] + Math.sin(a) * u;
                    minor[k] = Math.cos(b) * dir[k] + Math.sin(b) * w;
                }
            }
        }

        /** The name the window gives it: "Ring Nebula (M57)", "M62", "Owl Cluster", "NGC 2451". */
        public String label() {
            if (look == Look.FRAME) return common;
            if (messier > 0) return common.isEmpty() ? "M" + messier : common + " (M" + messier + ")";
            if (!common.isEmpty()) return common;
            if (id.startsWith("NGC")) return "NGC " + Integer.parseInt(id.substring(3).replaceAll("\\D.*", ""));
            if (id.startsWith("IC")) return "IC " + Integer.parseInt(id.substring(2).replaceAll("\\D.*", ""));
            return id;
        }

        /** Whether it has a size to draw. */
        public boolean sized() {
            return major != null;
        }

        @Override
        public String toString() {
            return id;
        }
    }

    static Look lookOf(String type, double majArcmin) {
        if (type.equals("frame")) return Look.FRAME;
        if (Double.isNaN(majArcmin)) return Look.SMALL;
        if (type.equals("G") || type.startsWith("GPair") || type.startsWith("GTrpl") || type.startsWith("GGroup")) return Look.GALAXY;
        if (type.equals("OCl")) return Look.OPEN_CLUSTER;
        if (type.equals("GCl")) return Look.GLOBULAR;
        if (type.equals("PN")) return Look.PLANETARY;
        if (type.equals("SNR")) return Look.REMNANT;
        if (type.equals("Neb") || type.equals("HII") || type.equals("EmN") || type.equals("RfN") || type.equals("Cl+N")) return Look.NEBULA;
        return Look.STAR_CLOUD;
    }

    // ------------------------------------------------------------------------------------------------
    // The list

    /** The window's own deep-sky things (its names for them) and which of OpenNGC's each is. The Alpha Persei Cluster isn't in OpenNGC. */
    static final String[][] OWN = {
            {"Andromeda Galaxy", "NGC0224"}, {"Pleiades", "Mel022"}, {"Orion Nebula", "NGC1976"}, {"Crab Nebula", "NGC1952"},
            {"Hercules Cluster", "NGC6205"}, {"Omega Centauri", "NGC5139"}, {"Large Magellanic Cloud", "ESO056-115"},
            {"Small Magellanic Cloud", "NGC0292"}, {"Triangulum Galaxy (M33)", "NGC0598"}, {"Hyades", "C041"}, {"Double Cluster", "C014"},
            {"Beehive Cluster (M44)", "NGC2632"}, {"M35", "NGC2168"}, {"M41", "NGC2287"}, {"M47", "NGC2422"}, {"Rosette Nebula", "NGC2237"},
            {"California Nebula", "NGC1499"}, {"Heart Nebula", "IC1805"}, {"Bode's Galaxy (M81)", "NGC3031"}, {"Whirlpool Galaxy (M51)", "NGC5194"},
            {"Pinwheel Galaxy (M101)", "NGC5457"}, {"Coma Star Cluster", "Mel111"}, {"M3", "NGC5272"}, {"M5", "NGC5904"}, {"M4", "NGC6121"},
            {"M92", "NGC6341"}, {"Butterfly Cluster (M6)", "NGC6405"}, {"Ptolemy Cluster (M7)", "NGC6475"}, {"Lagoon Nebula (M8)", "NGC6523"},
            {"Sagittarius Star Cloud (M24)", "IC4715"}, {"M22", "NGC6656"}, {"Wild Duck Cluster (M11)", "NGC6705"}, {"Coathanger", "Cl399"},
            {"Dumbbell Nebula (M27)", "NGC6853"}, {"North America Nebula", "NGC7000"}, {"M39", "NGC7092"}, {"47 Tucanae", "NGC0104"},
            {"Carina Nebula", "NGC3372"},
    };

    /** The magnitude given to one whose brightness OpenNGC hasn't (M62, M69, M70, M71, M107): shown from about 3x zoom. */
    public static final double UNKNOWN_MAG = 8.5;

    private static volatile List<Obj> all;
    private static Map<String, Obj> byId = new HashMap<String, Obj>();
    private static Map<String, Obj> byOwnName = new HashMap<String, Obj>();

    /** Whether the list is read. */
    public static boolean loaded() {
        return all != null;
    }

    /** Every one, in the file's order (Messier numbers first); empty until {@link #load}. */
    public static List<Obj> all() {
        List<Obj> a = all;
        return a != null ? a : Collections.<Obj>emptyList();
    }

    public static Obj byId(String id) {
        return byId.get(id);
    }

    /** Messier's {@code m} (M102 is M101 counted twice, as OpenNGC has it); null if none. */
    public static Obj messier(int m) {
        if (m == 102) m = 101;
        for (Obj o : all()) if (o.messier == m) return o;
        return null;
    }

    /** Reads {@code deepsky.csv} (once; later calls do nothing): false if it can't be read. */
    public static synchronized boolean load(InputStream in) throws IOException {
        if (all != null) return true;
        Map<String, String> own = new HashMap<String, String>();
        for (String[] o : OWN) own.put(o[1], o[0]);
        List<Obj> list = new ArrayList<Obj>();
        Map<String, Obj> ids = new HashMap<String, Obj>(), names = new HashMap<String, Obj>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split(",", -1);
            if (f.length != 11) continue;
            String id = f[0];
            Obj o = new Obj(id, Integer.parseInt(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), f[4], num(f[5]), num(f[6]), num(f[7]),
                    num(f[8]), num(f[9]), f[10], !own.containsKey(id));
            list.add(o);
            ids.put(id, o);
            if (own.containsKey(id)) names.put(own.get(id), o);
        }
        if (list.isEmpty()) return false;
        byId = ids;
        byOwnName = names;
        all = Collections.unmodifiableList(list);
        return true;
    }

    private static double num(String s) {
        return s.isEmpty() ? Double.NaN : Double.parseDouble(s);
    }

    // ------------------------------------------------------------------------------------------------
    // Into the window's sky

    /** Our galaxy's frame, as items: where its middle is (l 0°, b 0°) and the edge we look out through (l 180°). */
    public static final String MIDDLE = "the middle of our galaxy", EDGE = "the edge we look out through";
    /** The Milky Way's colour (the band, the frame's marks). */
    public static final int BAND_COLOUR = 0xFFB0C4FF;
    /** The Sun's distance from the middle of our galaxy: 8.178 kiloparsecs (GRAVITY Collaboration, 2019), in light years. */
    public static final double R0_LY = 26700;

    static final Obj MIDDLE_OBJ = frame(MIDDLE, 0), EDGE_OBJ = frame(EDGE, 180);

    private static Obj frame(String name, double lDeg) {
        double[] d = galactic(lDeg, 0);
        double[] rd = Astro.raDec(d);
        return new Obj(name, 0, rd[0] / Astro.DEG, rd[1] / Astro.DEG, "frame", Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                lDeg == 0 ? R0_LY : Double.NaN, name, true);
    }

    /**
     * Gives the window's sky {@code s} the deep sky's shapes: its own galaxies, clusters and nebulae get theirs (names,
     * stories, distances and cards kept), the rest of the list is added, and our galaxy's middle and edge. Does nothing
     * until the list is read.
     */
    static void addTo(SkyWindow.Sky s) {
        List<Obj> list = all;
        if (list == null) return;
        Map<String, Obj> names = byOwnName;
        for (SkyWindow.Item t : s.items) if (t.kind == SkyWindow.Kind.DEEP && t.deep == null) t.deep = names.get(t.name);
        for (Obj o : list) {
            if (!o.added) continue;
            String name = o.label();
            if (s.find(name) != null) continue;
            SkyWindow.Item it = new SkyWindow.Item(name, SkyWindow.Kind.DEEP);
            it.dir = o.dir;
            it.mag = Double.isNaN(o.mag) ? UNKNOWN_MAG : o.mag;
            it.lightYears = o.lightYears;
            it.about = about(o);
            it.story = story(o);
            it.colour = SkyWindow.DEEP_COLOUR;
            it.deep = o;
            s.items.add(it);
        }
        s.items.add(frameItem(MIDDLE_OBJ, "the middle our galaxy's stars swirl around, 26,700 light years away",
                "Our galaxy is a flat, spinning disc of stars, and this is the middle it spins around. Thick dust hides it from your "
                        + "eyes; behind the dust are billions of stars and a giant black hole, Sagittarius A*. In summer it's low in the south "
                        + "after dark. On winter evenings it's under your feet: you look at it through the Earth."));
        s.items.add(frameItem(EDGE_OBJ, "straight out from the middle of our galaxy, by Elnath in Taurus",
                "Look this way and you look straight out of our galaxy, away from its middle, through its thin outer edge. There are "
                        + "far fewer stars this way, so the winter Milky Way is faint: from a dark place it's a pale river through Cassiopeia, "
                        + "Perseus, Auriga and Gemini."));
    }

    private static SkyWindow.Item frameItem(Obj o, String about, String story) {
        SkyWindow.Item it = new SkyWindow.Item(o.common, SkyWindow.Kind.POINT);
        it.dir = o.dir;
        it.lightYears = o.lightYears;
        it.about = about;
        it.story = story;
        it.colour = BAND_COLOUR;
        it.deep = o;
        return it;
    }

    /** Whether a thing in the window's sky is a Sky Hunt card: not the ones 3.12 adds (they'd change the deck). */
    public static boolean card(SkyWindow.Item it) {
        return it.deep == null || !it.deep.added;
    }

    // ------------------------------------------------------------------------------------------------
    // Words for a kid

    /** "a ball of old stars", "a galaxy": what it is. */
    public static String kind(Obj o) {
        switch (o.look) {
            case GALAXY:
                return "a galaxy";
            case OPEN_CLUSTER:
                return "a cluster of young stars";
            case GLOBULAR:
                return "a ball of old stars";
            case NEBULA:
                return o.type.equals("Cl+N") ? "a cloud of gas with young stars in it" : o.type.equals("RfN") ? "a cloud of dust lit by stars"
                        : "a glowing cloud of gas";
            case PLANETARY:
                return "the gas a dying star puffed off";
            case REMNANT:
                return "what's left of an exploded star";
            case STAR_CLOUD:
                return "a crowd of stars";
            case FRAME:
                return "a point in our galaxy";
            default:
                return o.type.equals("**") ? "two faint stars side by side" : o.type.equals("Other") ? "a little group of stars" : "a faint patch";
        }
    }

    static String about(Obj o) {
        if (o.look == Look.GALAXY) return Double.isNaN(o.lightYears) ? "a galaxy far outside ours" : "a galaxy, " + SkyWindow.lightYearsWords(o.lightYears) + " away";
        return kind(o) + (Double.isNaN(o.lightYears) ? "" : ", " + SkyWindow.lightYearsWords(o.lightYears) + " away");
    }

    static String story(Obj o) {
        StringBuilder b = new StringBuilder();
        if (o.messier == 40) b.append("Charles Messier was looking here for a fuzzy patch someone else had seen, and found these two stars instead. ");
        else if (o.messier == 73) b.append("Just four stars that happen to line up. To Charles Messier's small telescope they looked fuzzy. ");
        else if (o.messier > 0) b.append(String.format(Locale.US, "Number %d on Charles Messier's list of fuzzy things that aren't comets. "
                + "He started it in 1758 so comet hunters wouldn't be fooled by them. ", o.messier));
        else if (o.id.startsWith("NGC")) b.append("It's in the New General Catalogue of 1888, a list of nearly 8,000 fuzzy things in the sky. ");
        else if (o.id.startsWith("IC")) b.append("It's in the Index Catalogue, which added over 5,000 fuzzy things to the New General Catalogue's list. ");
        switch (o.look) {
            case GALAXY:
                b.append("It's a whole galaxy of billions of stars, like ours but far outside it.");
                break;
            case GLOBULAR:
                b.append("Hundreds of thousands of stars packed in a ball, far older than the Sun.");
                break;
            case OPEN_CLUSTER:
                b.append("Its stars were born together from one cloud of gas, and are slowly drifting apart.");
                break;
            case NEBULA:
                b.append("A cloud of gas and dust where new stars are being born.");
                break;
            case PLANETARY:
                b.append("A star like the Sun puffed this gas off near the end of its life. The Sun will do the same in about 5 billion years.");
                break;
            case REMNANT:
                b.append("What's left of a star that blew up.");
                break;
            case STAR_CLOUD:
                b.append("So many far-off stars that they blur into a cloud.");
                break;
            default:
                break;
        }
        if (o.look != Look.GALAXY && !Double.isNaN(o.lightYears)) b.append(' ').append(SkyWindow.lightLeft(o.lightYears));
        return b.toString().trim();
    }

    /** The full Moon's width (arcminutes), to say sizes by. */
    public static final double MOON_ARCMIN = 31;

    /** How big it looks, in full Moons: "nearly 6 full Moons long", "about as wide as the full Moon", "so small the full Moon is 22 times wider". "" if not known. */
    public static String sizeWords(Obj o) {
        if (o == null || !o.sized()) return "";
        double r = o.majArcmin / MOON_ARCMIN;
        boolean longOne = !Double.isNaN(o.paDeg) && !Double.isNaN(o.minArcmin) && o.minArcmin < 0.7 * o.majArcmin;
        String way = longOne ? "long" : "across";
        if (r >= 1.5) {
            int whole = (int) Math.floor(r);
            double part = r - whole;
            String n;
            if (part >= 0.65) n = "nearly " + (whole + 1);
            else if (part >= 0.35) n = whole + " and a half";
            else n = "about " + whole;
            return n + " full Moons " + way;
        }
        if (r >= 0.75) return longOne ? "about as long as the full Moon is wide" : "about as wide as the full Moon";
        if (r >= 0.4) return "about half as " + (longOne ? "long" : "wide") + " as the full Moon";
        if (r >= 0.2) return "about a quarter of the full Moon's width";
        return String.format(Locale.US, "so small the full Moon is %d times wider", Math.round(1 / r));
    }

    /** The card's line about its size: "How big it looks: nearly 6 full Moons long." ("" if not known.) */
    public static String facts(SkyWindow.Item it) {
        if (it.deep == null || it.deep.look == Look.FRAME) return "";
        String s = sizeWords(it.deep);
        return s.isEmpty() ? "" : "How big it looks: " + s + ".";
    }

    // ------------------------------------------------------------------------------------------------
    // On the screen

    /**
     * Where its shape lands on the screen {@code v}, with {@code m} J2000 into the screen camera's axes: its middle and its
     * two half-axes as screen vectors, {x, y, ux, uy, wx, wy}, so the circle of radius 1 turned by the matrix
     * [ux wx x; uy wy y] is its outline. The half-axes come from projecting their ends, so the shape turns the right way
     * (north and east where they are on the screen) even with the view mirrored or upside down. False when it has no
     * size or isn't in front of the phone.
     */
    public static boolean ellipse(SkyWindow.View v, double[] m, Obj o, float[] out) {
        if (o == null || o.major == null) return false;
        double[] d = o.dir, u = o.major, w = o.minor;
        double z0 = m[6] * d[0] + m[7] * d[1] + m[8] * d[2];
        double zu = m[6] * u[0] + m[7] * u[1] + m[8] * u[2];
        double zw = m[6] * w[0] + m[7] * w[1] + m[8] * w[2];
        if (z0 < 0.05 || zu < 0.05 || zw < 0.05) return false;
        double x0 = v.cx + v.f * (m[0] * d[0] + m[1] * d[1] + m[2] * d[2]) / z0, y0 = v.cy + v.f * (m[3] * d[0] + m[4] * d[1] + m[5] * d[2]) / z0;
        double xu = v.cx + v.f * (m[0] * u[0] + m[1] * u[1] + m[2] * u[2]) / zu, yu = v.cy + v.f * (m[3] * u[0] + m[4] * u[1] + m[5] * u[2]) / zu;
        double xw = v.cx + v.f * (m[0] * w[0] + m[1] * w[1] + m[2] * w[2]) / zw, yw = v.cy + v.f * (m[3] * w[0] + m[4] * w[1] + m[5] * w[2]) / zw;
        out[0] = (float) x0;
        out[1] = (float) y0;
        out[2] = (float) (xu - x0);
        out[3] = (float) (yu - y0);
        out[4] = (float) (xw - x0);
        out[5] = (float) (yw - y0);
        return true;
    }

    /** Below this long half-axis (screen pixels) a shape is too small to see: today's small oval instead. */
    public static final double TINY_PX = 6;

    // ------------------------------------------------------------------------------------------------
    // Our galaxy

    /** The J2000 direction of galactic longitude and latitude (degrees), by the Hipparcos frame (ESA 1997) SkyGuide uses. */
    public static double[] galactic(double lDeg, double bDeg) {
        return SkyGuide.galactic(lDeg * Astro.DEG, bDeg * Astro.DEG);
    }

    /** Galactic longitude and latitude (degrees) of a J2000 direction. */
    public static double[] lb(double[] j2000) {
        double l = SkyGuide.galacticLongitude(j2000) / Astro.DEG;
        double b = Astro.galacticLatitude(j2000) / Astro.DEG;
        return new double[]{l, b};
    }

    /**
     * How far it is, for the map: the window's distance, else OpenNGC's, else a black hole's from X-Ray Vision, else the
     * Crab Nebula's (about 6,500 light years); NaN if none.
     */
    static double sketchDistance(SkyWindow.Item it) {
        if (!Double.isNaN(it.lightYears)) return it.lightYears;
        if (it.deep != null && !Double.isNaN(it.deep.lightYears)) return it.deep.lightYears;
        if (it.kind == SkyWindow.Kind.BLACK_HOLE) {
            for (XRayVision.Thing x : XRayVision.ALL) if (Astro.sep(x.dir, it.dir) < 0.2 * Astro.DEG) return x.lightYears;
        }
        if (it.deep != null && it.deep.id.equals("NGC1952")) return 6500;
        return Double.NaN;
    }

    /** At the very middle of our galaxy (within 0.2° of it, as Sagittarius A* is). */
    static boolean atMiddle(SkyWindow.Item it) {
        return Astro.sep(it.dir, MIDDLE_OBJ.dir) < 0.2 * Astro.DEG;
    }

    /** Where a thing is in our galaxy, seen from above: for the card's <b>Where in our galaxy?</b> */
    public static final class Where {
        public final String name;
        /** Galactic longitude and latitude (degrees), and how far it is (light years; NaN: not known). */
        public final double lDeg, bDeg, lightYears;
        /**
         * Seen from above our galaxy's north side (light years): the middle at (0, 0), the Sun at (-26,700, 0), x toward the
         * middle from the Sun's side, y toward where the Sun is heading (l 90°); its height above the disc z. NaN when how
         * far isn't known.
         */
        public final double x, y, z;
        /** Another galaxy, outside ours. */
        public final boolean outside;
        /** What to say under the sketch. */
        public final String words;

        Where(String name, double lDeg, double bDeg, double ly, boolean outside, String words) {
            this.name = name;
            this.lDeg = lDeg;
            this.bDeg = bDeg;
            this.lightYears = ly;
            this.outside = outside;
            double l = lDeg * Astro.DEG, b = bDeg * Astro.DEG;
            x = -R0_LY + ly * Math.cos(b) * Math.cos(l);
            y = ly * Math.cos(b) * Math.sin(l);
            z = ly * Math.sin(b);
            this.words = words;
        }
    }

    /** Whether a thing in the window's sky gets <b>Where in our galaxy?</b>: a galaxy, cluster or nebula, a black hole, our galaxy's middle or edge. */
    public static boolean placed(SkyWindow.Item it) {
        return it != null && it.dir != null && (it.kind == SkyWindow.Kind.DEEP || it.kind == SkyWindow.Kind.BLACK_HOLE || (it.deep != null
                && it.deep.look == Look.FRAME));
    }

    /** Where it is in our galaxy, seen from above, and the words for it; null if it isn't one {@link #placed} takes. */
    public static Where where(SkyWindow.Item it) {
        if (!placed(it)) return null;
        double[] lb = lb(it.dir);
        boolean middle = it.deep == MIDDLE_OBJ || atMiddle(it);
        double ly = middle ? R0_LY : sketchDistance(it);
        // "the Pleiades", but not "the NGC 2451" or "the Sagittarius A*"
        String name = it.kind == SkyWindow.Kind.BLACK_HOLE || it.name.startsWith("NGC ") || it.name.startsWith("IC ") ? it.name : SkyHunt.the(it.name);
        String the = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        // "the Pleiades are", "it is"
        boolean many = it.name.endsWith("Pleiades") || it.name.endsWith("Hyades");
        String is = many ? " are " : " is ";
        boolean galaxy = (it.deep != null && it.deep.look == Look.GALAXY) || it.about.startsWith("a galaxy");
        boolean outside = galaxy || ly > 120000;
        String words;
        if (it.deep == MIDDLE_OBJ) {
            words = "The middle of our galaxy is 26,700 light years from us. We live about halfway out from the middle, between two of "
                    + "its spiral arms.";
        } else if (middle) {
            words = the + " sits at the very middle of our galaxy, 26,700 light years from us. We live about halfway out from the middle.";
        } else if (it.deep == EDGE_OBJ) {
            words = "This way is straight out from the middle, past us, through the thin outer edge of our galaxy. There are far fewer "
                    + "stars this way, so the winter Milky Way is faint.";
        } else if (outside) {
            words = the + (galaxy ? " is a whole other galaxy, outside ours: " : " is in another galaxy, outside ours: ")
                    + (Double.isNaN(ly) ? "millions of light years away" : SkyWindow.lightYearsWords(ly) + " away") + ", far off this map.";
        } else if (Double.isNaN(ly)) {
            words = the + is + "in our galaxy, somewhere along this line. Nobody knows quite how far " + (many ? "they are." : "it is.");
        } else {
            double z = ly * Math.sin(lb[1] * Astro.DEG);
            words = the + is + SkyWindow.lightYearsWords(ly) + " from us, in our galaxy"
                    + (ly < 2000 ? ": close, in our own corner of it." : ". The middle is 26,700 light years away.");
            if (Math.abs(z) >= 3000) words += String.format(Locale.US, " %s %s %s our galaxy's flat disc.", many ? "They float" : "It floats",
                    SkyWindow.lightYearsWords(Math.abs(z)), z > 0 ? "above" : "below");
        }
        // the very middle drawn right at the middle of the map
        return new Where(it.name, middle ? 0 : lb[0], middle ? 0 : lb[1], outside ? Double.NaN : ly, outside, words);
    }
}
