package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.Json;
import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

/**
 * Sky Hunt (3.4): a collecting game played in the Sky Window. Hold the window's middle on something real in the sky
 * for a moment (up, now, not through the Earth: time travel doesn't count) and it's caught: a card in the
 * collection, with a snapshot of the window at that moment. The cards come in sets: the Moon and the planets, the
 * Moon's phases, the bright stars, all 88 constellations, the galaxies, clusters and nebulae, the black holes, the
 * hidden wonders X-ray shows, the spacecraft, the space stations and the meteor showers. Harder things are worth more;
 * a catch made while the camera has locked the labels onto the stars (the stars themselves checking where the phone
 * points) is worth double. Points make ranks, from Stargazer to Galactic Legend; sets make badges. Every night there
 * are three missions, picked from what is up that night (the same all night, different the next), and a streak for
 * nights in a row with all three done. All of it is kept as JSON in the app's preferences.
 */
public final class SkyHunt {
    /** The sets the cards come in. */
    public enum Set {
        SOLAR("The Moon and the planets"), PHASES("The Moon's phases"), STARS("Bright stars"), CONSTELLATIONS("Constellations"),
        TOURS("Star-hop tours") /* 3.11 star-hop tours */,
        DEEP("Galaxies, clusters and nebulae"), HOLES("Black holes"), HIDDEN("Hidden wonders (with X-ray)"), CRAFT("Spacecraft"),
        SATS("Space stations and satellites"), SHOWERS("Meteor shower radiants"),
        METEORS("Meteors you saw") /* 3.10 Meteor Watch */, DAY("The daytime sky"), PLANES("Planes overhead"),
        CLOUDS("Clouds"), SUNSET("Sunsets and sunrises"), SNOW("Snowflakes"),
        // the Rainbow Lab (3.10)
        RAINBOW("The Rainbow Lab"),
        // the Sun's spin (3.11)
        SPIN("The Sun's spin"),
        // (3.11, the Plane Transit Hunter)
        TRANSITS("Planes across the Moon and Sun"),
        // planets and stars by day (3.11)
        DAYSTARS("Planets and stars by day"),
        // the Demon Star (3.11)
        VARIABLES("Variable stars"),
        // 3.12 Comet: found in the Sky Window while one's here, and photographed with the Comet preset
        COMETS("Comets"),
        // 3.12 Mars goes backwards: points on Mars's loop, measured in photos and the Sky Window
        LOOPS("Planets going backwards");

        public final String title;

        Set(String title) {
            this.title = title;
        }
    }

    /** One card: what it is, its set, what it's worth, and how to find it. */
    public static final class Card {
        public final String id, name;
        public final Set set;
        public final int points;
        /** A few words: "the biggest planet", "the Hunter". */
        public String about = "";
        /** The Sky Window's thing to Find it by ("" for none). */
        public String find = "";
        /** Its J2000 direction (null for what moves among the stars: the Moon, the planets, the satellites). */
        public double[] dir;
        /** How bright it is (NaN: unknown or unseen). */
        public double mag = Double.NaN;

        Card(String id, String name, Set set, int points) {
            this.id = id;
            this.name = name;
            this.set = set;
            this.points = points;
        }

        /** "Orion, the Hunter"; "Jupiter, the biggest planet"; "Vega". */
        public String title() {
            return set == Set.CONSTELLATIONS || set == Set.SOLAR ? name + (about.isEmpty() ? "" : ", " + about) : name;
        }

        @Override
        public String toString() {
            return id;
        }
    }

    /** Every card there is. */
    public static final class Deck {
        public final List<Card> cards = new ArrayList<Card>();
        final Map<String, Card> byId = new HashMap<String, Card>();

        void add(Card c) {
            if (byId.containsKey(c.id)) return;
            cards.add(c);
            byId.put(c.id, c);
        }

        public Card get(String id) {
            return id == null ? null : byId.get(id);
        }

        public List<Card> of(Set s) {
            List<Card> out = new ArrayList<Card>();
            for (Card c : cards) if (c.set == s) out.add(c);
            return out;
        }
    }

    /** On it: the middle within this of a thing (degrees); a satellite, moving fast, a little more. */
    public static final double REACH_DEG = 2.5, SAT_REACH_DEG = 4;
    /** How long the middle must stay on a thing to catch it (ms). */
    public static final long HOLD_MS = 1200;
    /** Never caught, and warned of: the middle this near the Sun while it's up (degrees). */
    public static final double SUN_DEG = 20;
    /** By day (the Sun higher than this, degrees) only the Moon is caught: the stars and the planets can't be seen. */
    public static final double DAY_SUN_DEG = -4;

    public static final String[] RANKS = {"Stargazer", "Sky Scout", "Star Navigator", "Space Cadet", "Astronomer", "Mission Specialist",
            "Flight Commander", "Mission Commander", "Galactic Legend"};
    public static final int[] RANK_POINTS = {0, 100, 300, 600, 1000, 1600, 2500, 4000, 6000};

    /** The space stations and the telescope, by NORAD number; any other satellite is the one card "sat:other". */
    static final int ISS = 25544, TIANGONG = 48274, HUBBLE = 20580;

    // ------------------------------------------------------------------------------------------------
    // the deck

    static final String[][] PLANETS = {
            {"Mercury", "the closest planet to the Sun", "60"}, {"Venus", "the brightest planet", "25"}, {"Mars", "the red planet", "25"},
            {"Jupiter", "the biggest planet", "25"}, {"Saturn", "the ringed planet", "30"}, {"Uranus", "the planet tipped on its side", "40"},
            {"Neptune", "the farthest planet", "50"}};
    static final String[][] PHASES = {
            {"phase:waxing-crescent", "Waxing crescent"}, {"phase:first-quarter", "First quarter"}, {"phase:waxing-gibbous", "Waxing gibbous"},
            {"phase:full", "Full Moon"}, {"phase:waning-gibbous", "Waning gibbous"}, {"phase:last-quarter", "Last quarter"},
            {"phase:waning-crescent", "Waning crescent"}};
    /** Stars in the set besides the brightest (magnitude 1.6 and brighter): the famous ones. */
    static final String[] FAMOUS = {"Polaris", "Castor", "Algol", "Mizar", "Alnitak", "Alnilam", "Mintaka", "Dubhe", "Alkaid", "Bellatrix"};
    static final double STAR_MAG = 1.6;

    /** What each constellation's name means. */
    static final String[] MEANS = {
            "And", "the Chained Princess", "Ant", "the Air Pump", "Aps", "the Bird of Paradise", "Aqr", "the Water Carrier", "Aql", "the Eagle",
            "Ara", "the Altar", "Ari", "the Ram", "Aur", "the Charioteer", "Boo", "the Herdsman", "Cae", "the Chisel", "Cam", "the Giraffe",
            "Cnc", "the Crab", "CVn", "the Hunting Dogs", "CMa", "the Great Dog", "CMi", "the Little Dog", "Cap", "the Sea Goat",
            "Car", "the Keel", "Cas", "the Queen", "Cen", "the Centaur", "Cep", "the King", "Cet", "the Sea Monster", "Cha", "the Chameleon",
            "Cir", "the Compass", "Col", "the Dove", "Com", "Berenice's Hair", "CrA", "the Southern Crown", "CrB", "the Northern Crown",
            "Crv", "the Crow", "Crt", "the Cup", "Cru", "the Southern Cross", "Cyg", "the Swan", "Del", "the Dolphin", "Dor", "the Swordfish",
            "Dra", "the Dragon", "Equ", "the Little Horse", "Eri", "the River", "For", "the Furnace", "Gem", "the Twins", "Gru", "the Crane",
            "Her", "the Hero", "Hor", "the Clock", "Hya", "the Water Snake", "Hyi", "the Little Water Snake", "Ind", "the Indian",
            "Lac", "the Lizard", "Leo", "the Lion", "LMi", "the Little Lion", "Lep", "the Hare", "Lib", "the Scales", "Lup", "the Wolf",
            "Lyn", "the Lynx", "Lyr", "the Harp", "Men", "the Table Mountain", "Mic", "the Microscope", "Mon", "the Unicorn", "Mus", "the Fly",
            "Nor", "the Carpenter's Square", "Oct", "the Octant", "Oph", "the Serpent Bearer", "Ori", "the Hunter", "Pav", "the Peacock",
            "Peg", "the Winged Horse", "Per", "the Hero who beat Medusa", "Phe", "the Phoenix", "Pic", "the Painter's Easel", "Psc", "the Fishes",
            "PsA", "the Southern Fish", "Pup", "the Stern", "Pyx", "the Mariner's Compass", "Ret", "the Net", "Sge", "the Arrow",
            "Sgr", "the Archer", "Sco", "the Scorpion", "Scl", "the Sculptor", "Sct", "the Shield", "Ser", "the Serpent", "Sex", "the Sextant",
            "Tau", "the Bull", "Tel", "the Telescope", "Tri", "the Triangle", "TrA", "the Southern Triangle", "Tuc", "the Toucan",
            "UMa", "the Great Bear", "UMi", "the Little Bear", "Vel", "the Sails", "Vir", "the Maiden", "Vol", "the Flying Fish",
            "Vul", "the Little Fox"};
    /** The big, easy constellations (tonight's easy mission), and the Sun's path (the Zodiac badge). */
    static final String[] BIG = {"Ori", "UMa", "Cas", "Cyg", "Lyr", "Leo", "Sco", "Tau", "Gem", "CMa", "Boo", "Peg", "Aql", "Aur", "Per",
            "UMi", "Cru", "Cen", "Sgr", "Vir", "Her", "And"};
    static final String[] ZODIAC = {"Ari", "Tau", "Gem", "Cnc", "Leo", "Vir", "Lib", "Sco", "Oph", "Sgr", "Cap", "Aqr", "Psc"};
    static final String[] POLE = {"UMa", "UMi", "Cas", "Cep", "Dra"};

    static String means(String abbr) {
        for (int i = 0; i < MEANS.length; i += 2) if (MEANS[i].equals(abbr)) return MEANS[i + 1];
        return "";
    }

    /** The card id a thing in the window's sky is caught as (null: not a card, as the Sun). */
    public static String idOf(SkyWindow.Item it) {
        switch (it.kind) {
            case MOON:
                return "moon";
            case PLANET:
                return "planet:" + it.name;
            case DWARF:
                return "dwarf:" + it.name;
            case STAR:
                return "star:" + it.name;
            case DEEP:
                return "deep:" + it.name;
            case BLACK_HOLE:
                return "hole:" + it.name;
            case XRAY:
                return "hidden:" + it.name;
            case PROBE:
            case POINT:
                return "craft:" + it.name;
            case SAT:
                return it.norad == ISS || it.norad == TIANGONG || it.norad == HUBBLE ? "sat:" + it.norad : "sat:other";
            case SHOWER:
                for (MeteorShowers.Shower s : MeteorShowers.ALL) if (s.name.equals(it.name)) return "shower:" + s.code;
                return null;
            case PLANE:
                return it.cards != null && it.cards.length > 0 ? it.cards[0] : null;
            case COMET:
                return Comets.cardIdOf(it.name); // 3.12 Comet
            default:
                return null;
        }
    }

    /**
     * Every card, from a sky made with X-ray on (any moment: what's fixed among the stars doesn't change) and the star
     * catalogue (for the constellations: where each is, from its stars, and its brightest named star to find it by).
     */
    public static Deck deck(SkyWindow.Sky any, BrightStars stars) {
        Deck d = new Deck();
        Card moon = new Card("moon", "the Moon", Set.SOLAR, 20);
        moon.about = "our own Moon";
        moon.find = "the Moon";
        d.add(moon);
        for (String[] p : PLANETS) {
            Card c = new Card("planet:" + p[0], p[0], Set.SOLAR, Integer.parseInt(p[2]));
            c.about = p[1];
            c.find = p[0];
            d.add(c);
        }
        Card pluto = new Card("dwarf:Pluto", "Pluto", Set.SOLAR, 60);
        pluto.about = "the dwarf planet, far too faint to see";
        pluto.find = "Pluto";
        d.add(pluto);
        for (String[] p : PHASES) {
            Card c = new Card(p[0], p[1], Set.PHASES, 20);
            c.about = "the Moon caught as a " + p[1].toLowerCase(Locale.US).replace("full moon", "full Moon");
            c.find = "the Moon";
            d.add(c);
        }
        // the stars: the brightest, then the famous, brightest first
        List<SkyWindow.Item> st = new ArrayList<SkyWindow.Item>();
        for (SkyWindow.Item it : any.items) {
            if (it.kind != SkyWindow.Kind.STAR) continue;
            boolean famous = false;
            for (String f : FAMOUS) famous |= f.equals(it.name);
            if (it.mag <= STAR_MAG || famous) st.add(it);
        }
        Collections.sort(st, new Comparator<SkyWindow.Item>() {
            @Override
            public int compare(SkyWindow.Item a, SkyWindow.Item b) {
                return Double.compare(a.mag, b.mag);
            }
        });
        for (SkyWindow.Item it : st) d.add(fromItem(it, Set.STARS, 10));
        // the constellations, by name: where each is (the middle of its stars to magnitude 4.5) and its brightest named star
        String[] abbr = BrightStars.abbreviations();
        Map<String, double[]> mid = new HashMap<String, double[]>();
        Map<String, Integer> brightest = new HashMap<String, Integer>();
        if (stars != null) {
            for (int i = 0; i < stars.n; i++) {
                if (!(stars.vmag[i] <= 4.5f)) continue;
                double[] v = {stars.dir[3 * i], stars.dir[3 * i + 1], stars.dir[3 * i + 2]};
                String a = Constellations.at(v);
                double[] m = mid.get(a);
                if (m == null) mid.put(a, m = new double[3]);
                for (int k = 0; k < 3; k++) m[k] += v[k];
                Integer b = brightest.get(a);
                if (!stars.label(i).isEmpty() && (b == null || stars.vmag[i] < stars.vmag[b])) brightest.put(a, i);
            }
        }
        List<Card> cons = new ArrayList<Card>();
        for (String a : abbr) {
            Card c = new Card("con:" + a, BrightStars.constellation(a), Set.CONSTELLATIONS, 10);
            c.about = means(a);
            double[] m = mid.get(a);
            if (m != null) {
                double n = Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
                if (n > 1e-9) c.dir = new double[]{m[0] / n, m[1] / n, m[2] / n};
            }
            Integer b = brightest.get(a);
            if (b != null) {
                String l = stars.label(b);
                if (any.find(l) != null) c.find = l;
            }
            cons.add(c);
        }
        Collections.sort(cons, new Comparator<Card>() {
            @Override
            public int compare(Card a, Card b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        for (Card c : cons) d.add(c);
        Tour.addCards(d); // 3.11 star-hop tours: a card for each tour finished
        for (SkyWindow.Item it : any.items) if (it.kind == SkyWindow.Kind.DEEP && DeepSky.card(it)) d.add(fromItem(it, Set.DEEP, 30)); // 3.12 Deep sky: not the ones it adds
        for (SkyWindow.Item it : any.items) if (it.kind == SkyWindow.Kind.BLACK_HOLE) d.add(fromItem(it, Set.HOLES, 40));
        for (SkyWindow.Item it : any.items) if (it.kind == SkyWindow.Kind.XRAY) d.add(fromItem(it, Set.HIDDEN, 25));
        for (SkyWindow.Item it : any.items) {
            if ((it.kind == SkyWindow.Kind.PROBE || it.kind == SkyWindow.Kind.POINT) && DeepSky.card(it)) // 3.12 Deep sky: not our galaxy's middle and edge
                d.add(fromItem(it, Set.CRAFT, it.kind == SkyWindow.Kind.POINT ? 40 : 50));
        }
        Card iss = new Card("sat:" + ISS, "the ISS", Set.SATS, 100);
        iss.about = "the International Space Station, with people on board";
        Card css = new Card("sat:" + TIANGONG, "Tiangong", Set.SATS, 100);
        css.about = "China's space station, with people on board";
        Card hst = new Card("sat:" + HUBBLE, "the Hubble Space Telescope", Set.SATS, 80);
        hst.about = "the telescope that photographed the deep universe";
        Card any1 = new Card("sat:other", "A satellite", Set.SATS, 30);
        any1.about = "any other satellite crossing the sky";
        d.add(iss);
        d.add(css);
        d.add(hst);
        d.add(any1);
        for (MeteorShowers.Shower s : MeteorShowers.ALL) {
            if (!s.major()) continue;
            Card c = new Card("shower:" + s.code, "the " + s.name, Set.SHOWERS, 40);
            c.about = "where the " + s.name + " fly from, while they're on";
            c.find = s.name;
            d.add(c);
        }
        MeteorWatch.addCards(d); // 3.10 Meteor Watch: the meteors you swiped
        for (String[] dc : dayCards(Set.DAY)) { // 3.12 Sunbeams: the Sunbeam Finder's cards too
            Card c = new Card(dc[0], dc[1], Set.DAY, Integer.parseInt(dc[3]));
            c.about = dc[2];
            d.add(c);
        }
        for (String[] pc : PLANE_CARDS) {
            Card c = new Card(pc[0], pc[1], Set.PLANES, Integer.parseInt(pc[3]));
            c.about = pc[2];
            d.add(c);
        }
        for (String[] cc : CLOUD_CARDS) {
            Card c = new Card(cc[0], cc[1], Set.CLOUDS, Integer.parseInt(cc[3]));
            c.about = cc[2];
            d.add(c);
        }
        for (String[] sc : SUNSET_CARDS) {
            Card c = new Card(sc[0], sc[1], Set.SUNSET, Integer.parseInt(sc[3]));
            c.about = sc[2];
            d.add(c);
        }
        for (String[] sc : SNOW_CARDS) {
            Card c = new Card(sc[0], sc[1], Set.SNOW, Integer.parseInt(sc[3]));
            c.about = sc[2];
            d.add(c);
        }
        // the Rainbow Lab's (3.10)
        for (String[] rc : RAINBOW_CARDS) {
            Card c = new Card(rc[0], rc[1], Set.RAINBOW, Integer.parseInt(rc[3]));
            c.about = rc[2];
            d.add(c);
        }
        // the Sun's spin (3.11)
        for (String[] sc : SPIN_CARDS) {
            Card c = new Card(sc[0], sc[1], Set.SPIN, Integer.parseInt(sc[3]));
            c.about = sc[2];
            d.add(c);
        }
        // (3.11, the Plane Transit Hunter)
        for (String[] tc : TRANSIT_CARDS) {
            Card c = new Card(tc[0], tc[1], Set.TRANSITS, Integer.parseInt(tc[3]));
            c.about = tc[2];
            d.add(c);
        }
        // planets and stars by day (3.11)
        for (String[] pc : DAYSTAR_CARDS) {
            Card c = new Card(pc[0], pc[1], Set.DAYSTARS, Integer.parseInt(pc[3]));
            c.about = pc[2];
            d.add(c);
        }
        // the Demon Star (3.11): measured in a session's own frames
        for (String[] vc : VariableStars.CARDS) {
            Card c = new Card(vc[0], vc[1], Set.VARIABLES, Integer.parseInt(vc[3]));
            c.about = vc[2];
            d.add(c);
        }
        Comets.addCards(d); // 3.12 Comet: each comet the app knows, seen and photographed
        // 3.12 Mars goes backwards: the family's loop
        for (String[] lc : PlanetLoop.CARDS) {
            Card c = new Card(lc[0], lc[1], Set.LOOPS, Integer.parseInt(lc[3]));
            c.about = lc[2];
            d.add(c);
        }
        return d;
    }

    /**
     * The Sun's spin's cards (3.11): Galileo's sunspot experiment of 1612 with the Sunshot's diary, measured by
     * {@link SunSpin} (the movie's by {@link SunSpinMovie}). {id, name, about, points}.
     */
    public static final String[][] SPIN_CARDS = {
            {"day:spin", "The Sun's turn", "one group on two days, three or more apart: Galileo's experiment", "100"},
            {"day:spin5", "The Sun's turn to 5%", "the Sun's turn measured within 5% of the textbook's", "120"},
            {"day:spin2", "The Sun's turn to 2%", "within 2%, from four or more days over six", "200"},
            {"day:crossing", "Across the whole Sun", "one group seen far over on the left and far over on the right", "120"},
            {"day:galileo", "Galileo's proof", "it slowed and squeezed at the edge, so it's on the Sun", "150"},
            {"day:return", "Back from the far side", "the same group caught again a turn later", "200"},
            {"day:race", "The equator wins", "a group near the equator outrunning one far from it", "200"},
            {"day:carrington", "Carrington's curve", "eight or more groups: the Sun turns slower away from its equator", "300"},
            {"day:spinmovie", "The Sun spinning", "a movie of your own Sunshots, five days or more over a week", "40"},
    };

    /**
     * The Plane Transit Hunter's cards (3.11): caught by its own screen (a plane predicted, shot and found in front of the
     * Moon or the Sun), but for the station's, which the Moonshot catches. {id, name, about, points}.
     */
    public static final String[][] TRANSIT_CARDS = {
            {"transit:moonplane", "A plane across the Moon", "a plane's silhouette in front of the Moon, caught when it was due", "100"},
            {"transit:sunplane", "A plane across the Sun", "the same in front of the Sun, through the solar filter", "150"},
            {"transit:bullseye", "Right through the middle", "a plane crossing within a fifth of the radius of the middle", "120"},
            {"transit:giant", "A jumbo across the Moon or Sun", "a wide-body jet or a jumbo in front of the disk", "150"},
            {"transit:lander", "Bigger than the Moon", "a low plane, coming in to land, bigger than the disk", "60"},
            {"transit:walker", "Walked to the line", "walked 50 m or more into the strip, and it crossed", "80"},
            {"transit:ontime", "On the dot", "crossing within half a second of when it was said", "50"},
            {"transit:measured", "Plane measured", "how far away it was, from its size, within 10%", "100"},
            {"transit:sunspot", "Plane meets a sunspot", "a plane's silhouette passing a sunspot", "200"},
            {"transit:double", "Two in one", "two planes in front of the disk in one burst", "300"},
            {"transit:mystery", "A mystery flyer", "something crossing that no plane was due for: a bird, a bat?", "15"},
            {"transit:station", "A space station across the Moon", "the station's shape in front of the Moon, on the Moonshot", "300"},
    };

    /**
     * Planets and stars by day (3.11): found by the 5x in the blue sky, the Sun up unless said. {id, name, about,
     * points}. Which a find earns is {@link #dayStarCards}. (Venus in daylight is the Day set's own, 3.7.)
     */
    public static final String[][] DAYSTAR_CARDS = {
            {"day:jupiter", "Jupiter in daylight", "the biggest planet, found by the 5x with the Sun up", "120"},
            {"day:jupiter-high", "Jupiter in full daylight", "Jupiter with the Sun 20° or more up", "180"},
            {"day:jupiter-moon", "Jupiter beside the Moon", "both in one 5x picture by day", "150"},
            {"day:mars", "Mars in daylight", "the red planet, found by the 5x with the Sun up", "150"},
            {"day:mars-high", "Mars in full daylight", "Mars with the Sun 15° or more up", "250"},
            {"day:two-planets", "Two planets in one picture", "Jupiter and Mars together by day", "200"},
            {"day:trio", "The Moon, Jupiter and Mars", "all three in one 5x picture, the Sun up", "300"},
            {"day:sirius", "Sirius in daylight", "the brightest star, in a blue sky", "150"},
            {"day:star-noon", "A star at noon", "Vega, Arcturus or Capella with the Sun 15° or more up", "250"},
            {"day:saturn", "Saturn before sunset", "the ringed planet, the Sun 0° to 5° up", "150"},
            {"day:jupiter-eye", "Jupiter with your own eyes", "after the 5x found it, you saw it too", "100"},
    };

    /** How near the target something else must be to share a 5x picture with it (degrees: the picture is 18 by 14). */
    public static final double SAME_PICTURE_DEG = 6.5;

    /**
     * The cards a find by day on the 5x earns (3.11): {@code targetId} ({@link DayGuide.Target#id}) found with the Sun
     * {@code sunAltDeg} up, and {@code with} the ids of the others in the same picture ("moon", "mars", "jupiter").
     */
    public static List<String> dayStarCards(String targetId, double sunAltDeg, java.util.Collection<String> with) {
        List<String> out = new ArrayList<String>();
        if (targetId == null || sunAltDeg < 0) return out;
        boolean moon = with != null && with.contains("moon");
        if ("jupiter".equals(targetId)) {
            out.add("day:jupiter");
            if (sunAltDeg >= 20) out.add("day:jupiter-high");
            if (moon) out.add("day:jupiter-moon");
        } else if ("mars".equals(targetId)) {
            out.add("day:mars");
            if (sunAltDeg >= 15) out.add("day:mars-high");
        } else if ("sirius".equals(targetId)) {
            out.add("day:sirius");
        } else if ("vega".equals(targetId) || "arcturus".equals(targetId) || "capella".equals(targetId)) {
            if (sunAltDeg >= 15) out.add("day:star-noon");
        } else if ("saturn".equals(targetId)) {
            if (sunAltDeg <= 5) out.add("day:saturn");
        }
        boolean jm = ("jupiter".equals(targetId) && with != null && with.contains("mars")) || ("mars".equals(targetId) && with != null && with.contains("jupiter"));
        if (jm) out.add("day:two-planets");
        if (jm && moon) out.add("day:trio");
        return out;
    }

    /**
     * The Sunset Lab's cards (3.9): the low Sun measured on the 5x, its last and first moments, and the twilight's bands
     * opposite it. {id, name, about, points}.
     */
    public static final String[][] SUNSET_CARDS = {
            {"sunset:flat", "The flattened Sun", "the low Sun squashed by the air bending its light", "40"},
            {"sunset:greenrim", "The green rim", "a thin green edge on top of the low Sun, measured on the 5x", "80"},
            {"sunset:greenflash", "The green flash", "a green spark as the last of the Sun goes", "300"},
            {"sunset:last", "The last of the Sun", "a sunset watched to its very last sliver", "30"},
            {"sunset:sunrise", "The first of the Sun", "a sunrise, caught on the 5x as it clears the horizon", "50"},
            {"sunset:shadow", "The Earth's shadow", "the dark blue band on the horizon opposite the sunset", "40"},
            {"sunset:belt", "The Belt of Venus", "the pink band above the Earth's shadow", "40"},
    };

    /**
     * The Snowflake Catcher's cards (3.9): the kinds of snow crystal, as Libbrecht's field guide and Magono and Lee's
     * classification name them, from the commonest to the rarest. {id, name, about, points}; the id after "snow:" is
     * {@link Snowflakes}' kind.
     */
    public static final String[][] SNOW_CARDS = {
            {"snow:dendrite", "A stellar dendrite", "the six-armed star with tree-like branches", "30"},
            {"snow:fern", "A fernlike star", "a big star with leafy, crowded side branches", "50"},
            {"snow:stellarplate", "A stellar plate", "six broad, flat arms with ridges", "30"},
            {"snow:sectored", "A sectored plate", "a hexagon cut into six slices by ridges", "30"},
            {"snow:plate", "A hexagonal plate", "a flat, clear, six-sided tile", "40"},
            {"snow:column", "A column", "a tiny six-sided pencil of ice", "50"},
            {"snow:needle", "Needles", "thin white whiskers of ice", "40"},
            {"snow:capped", "A capped column", "a column with a plate on each end, like a spool", "100"},
            {"snow:rosette", "A bullet rosette", "pencil-shaped bullets pointing out from one middle", "120"},
            {"snow:graupel", "Graupel", "soft hail: a crystal frosted all over with frozen droplets", "20"},
            {"snow:aggregate", "A snowflake clump", "many crystals stuck together: the big flakes", "15"},
            {"snow:twelve", "A twelve-branched star", "two six-armed stars stuck together", "150"},
            {"snow:triangle", "A triangular crystal", "a plate with three long and three short sides", "200"},
    };

    /**
     * The Rainbow Lab's cards (3.10): a rainbow measured on the 0.5x, found or made with a hose, and what it shows. Which
     * a measured bow earns is {@link RainbowLook#measure}'s. {id, name, about, points}.
     */
    public static final String[][] RAINBOW_CARDS = {
            {"bow:own", "Your own rainbow", "any rainbow measured in the Rainbow Lab", "30"},
            {"bow:measured", "A rainbow measured", "its size measured to half a degree", "40"},
            {"bow:colours", "Newton's colours", "red outside, then green, then blue, spread half a degree or more", "40"},
            {"bow:index", "Water measured", "how much water bends light, from your rainbow, to 0.5%", "80"},
            {"bow:index2", "Water to 0.1%", "water's bending measured to 0.1%, usually from a double rainbow", "200"},
            {"bow:second", "The second bow measured", "the outer bow, its colours the other way round", "80"},
            {"bow:dark", "Alexander's dark band", "the darker sky between the two bows", "100"},
            {"bow:super", "Supernumeraries", "faint extra stripes inside the bow, and your drops' size from them", "150"},
            {"bow:fog", "A fogbow", "a wide white bow made by tiny fog drops", "200"},
            {"bow:circle", "The full circle", "nearly all the way round the ring", "150"},
            {"bow:salt", "A salt-water rainbow", "a smaller bow from salty water, which bends light more", "120"},
            {"bow:sunset", "A sunset rainbow", "a whole half-circle with the Sun nearly down", "80"},
            {"bow:moon", "A moonbow", "a rainbow made by moonlight", "300"},
            {"bow:reflect", "A reflection rainbow", "a bow from sunlight bounced off water, centred above the horizon", "300"},
    };

    /**
     * The Plane Spotter's cards (3.8): caught by holding the Sky tab's middle on a plane, or snapping it with the 5x:
     * {id, name, about, points}. Which a plane earns is {@link Planes#cards}.
     */
    public static final String[][] PLANE_CARDS = {
            {"plane:airliner", "An airliner", "a passenger jet on its way somewhere", "20"},
            {"plane:widebody", "A wide-body jet", "two aisles inside: the big long-haul planes", "40"},
            {"plane:dreamliner", "A Dreamliner", "Boeing's 787, made mostly of carbon fibre", "60"},
            {"plane:jumbo", "A jumbo jet", "a Boeing 747 or an Airbus A380, the giants", "120"},
            {"plane:cargo", "A cargo plane", "parcels, not people", "50"},
            {"plane:bizjet", "A business jet", "a small private jet", "40"},
            {"plane:small", "A small plane", "a light plane with a propeller", "40"},
            {"plane:heli", "A helicopter", "rotor blades, not wings", "60"},
            {"plane:military", "A military plane", "an air force's, navy's or coast guard's", "100"},
            {"plane:high", "Above 40,000 feet", "a plane flying higher than 12 km", "80"},
            {"plane:far", "From another continent", "a flight from or to somewhere more than 4,000 km away", "80"},
    };

    /** The Cloud Collector's cards (3.8): the ten kinds of cloud, and a deep blue sky on the cyanometer. {id, name, about, points}. */
    public static final String[][] CLOUD_CARDS = {
            {"cloud:cu", "Cumulus", "the puffy fair-weather heaps", "20"},
            {"cloud:sc", "Stratocumulus", "grey lumps and rolls, the commonest cloud on Earth", "20"},
            {"cloud:st", "Stratus", "a grey layer, like fog that lifted", "30"},
            {"cloud:ns", "Nimbostratus", "the dark rain layer", "40"},
            {"cloud:ac", "Altocumulus", "rows of middle-height puffs", "30"},
            {"cloud:as", "Altostratus", "a grey sheet with the Sun a blur", "30"},
            {"cloud:ci", "Cirrus", "mares' tails of ice, 8 km up", "30"},
            {"cloud:cc", "Cirrocumulus", "the mackerel sky's tiny ripples", "60"},
            {"cloud:cs", "Cirrostratus", "the milky veil that makes halos", "50"},
            {"cloud:cb", "Cumulonimbus", "the thunderstorm tower", "100"},
            {"sky:blue", "A deep blue sky", "25 or more on de Saussure's cyanometer", "40"},
    };

    /** The plane card a plane is caught as now: the first of its cards that's one of tonight's missions or not caught yet, else its first. */
    Card planeCard(Deck d, SkyWindow.Item it) {
        if (it.cards == null || it.cards.length == 0) return null;
        for (String id : it.cards) if (missionOpen(id) || !has(id)) return d.get(id);
        return d.get(it.cards[0]);
    }

    /**
     * The daytime sky's cards (3.7, the Day tab): caught by the Sunshot, the Halo & Rainbow Hunter and Venus in daylight,
     * not in the Sky Window: {id, name, about, points}.
     */
    public static final String[][] DAYTIME = {
            {"day:sun", "the Sun", "our star, through a solar filter", "20"},
            {"day:sunspots", "Sunspots", "dark spots bigger than the Earth, on the Sun", "40"},
            {"day:giant", "A giant sunspot group", "spots that would hold ten Earths", "80"},
            {"day:halo22", "The 22° halo", "a ring of ice-crystal light round the Sun", "50"},
            {"day:sundog", "A sundog", "a bright spot beside the Sun, from falling ice plates", "50"},
            {"day:cza", "The circumzenithal arc", "an upside-down rainbow at the top of the sky", "80"},
            {"day:halo46", "The 46° halo", "the rare big ring", "120"},
            {"day:cha", "The circumhorizontal arc", "a band of colour under a high summer Sun", "120"},
            {"day:rainbow", "A rainbow", "sunlight bent in raindrops, 42° round your shadow", "40"},
            {"day:rainbow2", "A double rainbow", "the second bow, its colours turned round", "80"},
            {"day:venus", "Venus in daylight", "a planet in the blue sky at noon", "100"},
            {"day:transit", "A space station across the Sun", "the station's shadow shape in front of the Sun", "300"},
            {"day:earth", "The Earth measured", "its size from the Sun's height and the map, as Eratosthenes did", "100"},
            {"day:earth2", "The Earth to 2%", "measured within 2% of its real size, 40,000 km round", "150"},
    };

    /** 3.12 Sunbeams: the Sunbeam Finder's cards ({@link Sunbeams#CARDS}), in the Day set after the daytime sky's. */
    public static final String[][] SUNBEAM_CARDS = Sunbeams.CARDS;
    private static final String[][] DAY_ALL = join(DAYTIME, SUNBEAM_CARDS);

    private static String[][] join(String[][] a, String[][] b) {
        String[][] out = new String[a.length + b.length][];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** The daytime card for a halo or rainbow feature of {@link HaloOptics} ("halo22", "sundog-left", ...), or null. */
    public static String dayCard(String featureId) {
        if (featureId == null) return null;
        if (featureId.startsWith("sundog")) return "day:sundog";
        if ("halo22".equals(featureId) || "halo46".equals(featureId) || "cza".equals(featureId) || "cha".equals(featureId)
                || "rainbow".equals(featureId) || "rainbow2".equals(featureId)) return "day:" + featureId;
        return null;
    }

    /**
     * The day sets (3.11, the two tabs agree): the cards the Day tab's tools catch, not the Sky Window. The Day tab's Sky
     * Hunt card and the Hunt tab's How to play both count from this one list ({@link DayHunt}), so a new day set goes
     * here and both count it.
     */
    public static final Set[] DAY_SETS = {Set.DAY, Set.PLANES, Set.CLOUDS, Set.SUNSET, Set.SNOW, Set.RAINBOW, Set.SPIN, Set.TRANSITS, Set.DAYSTARS};

    /** A day set's cards as listed here, {id, name, about, points} (counted without the deck, which takes the stars); null for any other set. */
    public static String[][] dayCards(Set s) {
        switch (s) {
            case DAY:
                return DAY_ALL; // 3.12 Sunbeams: the daytime sky's cards, then the Sunbeam Finder's
            case PLANES:
                return PLANE_CARDS;
            case CLOUDS:
                return CLOUD_CARDS;
            case SUNSET:
                return SUNSET_CARDS;
            case SNOW:
                return SNOW_CARDS;
            case RAINBOW:
                return RAINBOW_CARDS;
            case SPIN:
                return SPIN_CARDS;
            case TRANSITS:
                return TRANSIT_CARDS;
            case DAYSTARS:
                return DAYSTAR_CARDS;
            default:
                return null;
        }
    }

    private static Card fromItem(SkyWindow.Item it, Set set, int points) {
        Card c = new Card(idOf(it), it.name, set, points);
        c.about = it.about;
        c.find = it.name;
        c.dir = it.dir;
        c.mag = it.mag;
        return c;
    }

    /** The phase card for the Moon as it is (null: too new to see). */
    public static String phaseId(double illum, boolean waxing) {
        if (illum < 0.03) return null;
        if (illum >= 0.97) return "phase:full";
        if (illum >= 0.6) return waxing ? "phase:waxing-gibbous" : "phase:waning-gibbous";
        if (illum >= 0.4) return waxing ? "phase:first-quarter" : "phase:last-quarter";
        return waxing ? "phase:waxing-crescent" : "phase:waning-crescent";
    }

    // ------------------------------------------------------------------------------------------------
    // aiming and holding

    /** What the middle of the window is on, to be caught. */
    public static final class Aim {
        public Card card;
        /** How far the middle is from it (degrees; 0 for a constellation it is inside). */
        public double offDeg;
        /**
         * Not in the collection yet (or, for the Moon, not in this phase); one of tonight's missions not done yet; caught
         * before without the stars checking it, and now they would.
         */
        public boolean fresh, mission, upgrade;
        /** The Moon's phase card, when it's the Moon (null otherwise, or too new to see). */
        public String phase;
        /** foils (3.11): the foil a catch would make (the sky doing something rare), or null. */
        public Foils.Foil foil;
    }

    /** {@link #aim(Deck, SkyWindow.Sky, List, double[], double[], boolean)} without the stars' lock. */
    public Aim aim(Deck d, SkyWindow.Sky s, List<SkyWindow.Item> sats, double[] axisEnu, double[] axisJ2000) {
        return aim(d, s, sats, axisEnu, axisJ2000, false);
    }

    /**
     * What the middle of the window is on: of the things in the sky (and the satellites) that are cards, up, and within
     * their reach of the middle ({@code axisEnu}), the one of tonight's missions first, then one not caught yet, then one
     * the stars would now check ({@code locked}: the window is locked onto them) that they didn't before, the nearest;
     * else the constellation the middle is in ({@code axisJ2000}), on the same terms, when the middle is up (and before
     * the thing, when the constellation is one of tonight's missions and the thing isn't). Null when
     * there's nothing new there: what's caught already isn't caught again (but a mission's is, and the Moon in a phase
     * not caught yet), nothing is caught below the horizon, nothing near the Sun, and by day only the Moon (the stars and
     * the planets can't be seen).
     */
    public Aim aim(Deck d, SkyWindow.Sky s, List<SkyWindow.Item> sats, double[] axisEnu, double[] axisJ2000, boolean locked) {
        if (d == null || s == null || axisEnu == null) return null;
        if (sunNear(s, axisEnu)) return null;
        boolean day = daylight(s);
        Aim best = null;
        double bestScore = Double.MAX_VALUE;
        List<SkyWindow.Item> all = new ArrayList<SkyWindow.Item>(s.items);
        if (sats != null) all.addAll(sats);
        for (SkyWindow.Item it : all) {
            if (it.enu == null || !(it.altDeg > 0)) continue;
            // by day only the Moon, and the planes (3.8)
            if (day && it.kind != SkyWindow.Kind.MOON && it.kind != SkyWindow.Kind.PLANE) continue;
            Card c = it.kind == SkyWindow.Kind.PLANE ? planeCard(d, it) : d.get(idOf(it));
            if (c == null) continue;
            double off = Astro.sep(axisEnu, it.enu) / Astro.DEG;
            if (off > (it.moving() ? SAT_REACH_DEG : REACH_DEG)) continue;
            boolean mission = missionOpen(c.id, s.utcMs), fresh = !has(c.id), upgrade = locked && !fresh && !caught.get(c.id).locked; // 3.12: open now
            String phase = it.kind == SkyWindow.Kind.MOON ? moonPhase(s) : null;
            if (phase != null && d.get(phase) != null) {
                mission |= missionOpen(phase, s.utcMs);
                fresh |= !has(phase);
                upgrade |= locked && has(phase) && !caught.get(phase).locked;
            }
            Foils.Foil foil = Foils.offer(this, d, c.id, phase != null && d.get(phase) != null ? phase : null, s.utcMs); // foils (3.11)
            if (!mission && !fresh && !upgrade && foil == null) continue;
            double score = off + (mission ? 0 : fresh || foil != null ? 100 : 200); // foils (3.11): a foil as good as a new card
            if (score < bestScore) {
                bestScore = score;
                best = new Aim();
                best.card = c;
                best.offDeg = off;
                best.fresh = fresh;
                best.mission = mission;
                best.upgrade = upgrade && !fresh;
                best.phase = phase;
                best.foil = foil; // foils (3.11)
            }
        }
        // the constellation the middle is in: when nothing else is there, or when it's a mission and the thing isn't
        if (best != null && best.mission || day || axisJ2000 == null || axisEnu[2] <= 0) return best;
        Card c = d.get("con:" + Constellations.at(axisJ2000));
        if (c == null) return best;
        boolean mission = missionOpen(c.id, s.utcMs), fresh = !has(c.id), upgrade = locked && !fresh && !caught.get(c.id).locked;
        if (best != null ? !mission : !mission && !fresh && !upgrade) return best;
        Aim a = new Aim();
        a.card = c;
        a.fresh = fresh;
        a.mission = mission;
        a.upgrade = upgrade && !fresh;
        return a;
    }

    /** The Sun up, or not yet far enough down for the stars and planets to show (by day only the Moon is caught). */
    public static boolean daylight(SkyWindow.Sky s) {
        return s != null && s.sunAltDeg > DAY_SUN_DEG;
    }

    /** The Moon's phase card in a sky (null: too new to see). */
    public static String moonPhase(SkyWindow.Sky s) {
        MoonGeo.View v = MoonGeo.view(s.utcMs, s.latDeg, s.lonDeg);
        return phaseId(v.illum, v.waxing);
    }

    /** What catching it would earn now (before the bonus for all three of tonight's missions). */
    public int worth(Deck d, Aim a, boolean locked) {
        if (a == null) return 0;
        int n = gain(a.card, locked);
        Card ph = a.phase != null ? d.get(a.phase) : null;
        if (ph != null) n += gain(ph, locked);
        n += Quests.worth(this, a, ph); // 3.12 Sky Quests: the quests (and missions) it would finish
        n += Foils.worth(a); // foils (3.11): half the card's points again for its first foil
        return n;
    }

    private int gain(Card c, boolean locked) {
        Caught k = caught.get(c.id);
        if (k == null) return c.points * (locked ? 2 : 1);
        return locked && !k.locked ? c.points : 0;
    }

    /** The middle near the Sun while it's up: never caught, and warned of. */
    public static boolean sunNear(SkyWindow.Sky s, double[] axisEnu) {
        if (s == null || axisEnu == null) return false;
        for (SkyWindow.Item it : s.items) {
            if (it.kind == SkyWindow.Kind.SUN && it.enu != null) return it.altDeg > -2 && Astro.sep(axisEnu, it.enu) / Astro.DEG < SUN_DEG;
        }
        return false;
    }

    /** The middle held on the same card: how far along its catch is. */
    public static final class Hold {
        String id = "";
        long since;

        /**
         * With the middle on card {@code id} now (null: on nothing), how far along the catch is, 0 to 1 (1: caught). It
         * starts again when the middle moves to something else or off.
         */
        public double update(String id, long nowMs) {
            if (id == null) {
                this.id = "";
                return 0;
            }
            if (!id.equals(this.id)) {
                this.id = id;
                since = nowMs;
            }
            return Math.max(0, Math.min(1, (nowMs - since) / (double) HOLD_MS));
        }

        public void reset() {
            id = "";
        }
    }

    // ------------------------------------------------------------------------------------------------
    // the collection

    /** A card caught: when first and last, how often, whether the stars checked it, what it earned, its snapshot. */
    public static final class Caught {
        public String id = "", snap = "";
        public long firstMs, lastMs;
        public int times, points;
        public boolean locked;
        /** foils (3.11): why it's a foil ({@link Foils#KINDS}; "" none) and when it turned foil. */
        public String foil = "";
        public long foilMs;
        /**
         * 3.12 trading cards ({@link TradingCards}): your own measurement for its back ("" none), and the different days
         * it's been seen on, with the last one counted (0 and "": an album from before 3.12, counted from its first day).
         */
        public String note = "", lastDay = "";
        public int days;
    }

    /** One of a night's missions. */
    public static final class Mission {
        public String id = "", words = "";
        /** 0 easy, 1 middling, 2 hard. */
        public int level, points;
        public boolean done;
        public long doneMs;
        /**
         * 3.12 Sky Quests ({@link Quests}): the quest's slot (-1: a night's mission from before 3.12), kind, cards (sets of
         * them split by "|"), how many it needs, the tool that catches them, and its hours (0: any time).
         */
        public int slot = -1, need = 1;
        public String kind = "", pool = "", tool = "";
        public long from, until;
    }

    /** A badge: its id, name, what earns it, its colour and its emblem. */
    public static final class Badge {
        public final String id, name, what, shape;
        public final int colour;

        Badge(String id, String name, String what, int colour, String shape) {
            this.id = id;
            this.name = name;
            this.what = what;
            this.colour = colour;
            this.shape = shape;
        }
    }

    public static final Badge[] BADGES = {
            new Badge("first", "First Catch", "Catch anything in the sky.", 0xFFFFD54F, "star"),
            new Badge("planets", "Planet Parade", "Catch the five planets you can see: Mercury, Venus, Mars, Jupiter and Saturn.", 0xFFFFA726, "planet"),
            new Badge("ice", "Ice Giants", "Catch Uranus and Neptune.", 0xFF4DD0E1, "rings"),
            new Badge("phases", "Moon Phases", "Catch the Moon in all seven of its phases.", 0xFFE0E0E0, "moon"),
            new Badge("stars", "Shining Stars", "Catch 20 bright stars.", 0xFFFFF176, "sparkle"),
            new Badge("zodiac", "Zodiac", "Catch the 13 constellations the Sun passes through.", 0xFF9575CD, "zodiac"),
            new Badge("pole", "Round the Pole", "Catch the five constellations round the North Star.", 0xFF64B5F6, "pole"),
            new Badge("map", "Star Map", "Catch 25 constellations.", 0xFF81C784, "lines"),
            new Badge("hopper", "Star Hopper", "Finish three star-hop tours (Sky tab, Tours).", 0xFF9FA8DA, "lines"), // 3.11 star-hop tours
            new Badge("deep", "Deep Space Explorer", "Catch 10 galaxies, clusters or nebulae.", 0xFFBA68C8, "galaxy"),
            new Badge("holes", "Black Hole Detective", "Catch three black holes.", 0xFFE040FB, "hole"),
            new Badge("voyager", "Voyager", "Catch both Voyagers, the farthest spacecraft.", 0xFF26C6DA, "dish"),
            new Badge("station", "Station Spotter", "Catch a space station with people on board.", 0xFFEF5350, "station"),
            // foils (3.11): cards caught while the sky does something rare
            new Badge(Foils.BADGE_SHINY, "Shiny Hunter", "Catch 5 foils: cards caught while the sky does something rare.", 0xFFFF80AB, "sparkle"),
            new Badge(Foils.BADGE_KINDS, "Rare Sky", "Catch foils in 4 kinds of rare sky: a supermoon, a planet at opposition, Algol at its faintest...",
                    0xFFB388FF, "hexagon"),
            new Badge(Foils.BADGE_ECLIPSE, "Eclipse Chaser", "Catch the Moon while it's in the Earth's shadow: an eclipse of the Moon.", 0xFFFF7043, "moon"),
            new Badge("locked", "Locked On", "Make 10 catches the stars checked (the labels locked onto them).", 0xFF69F0AE, "lock"),
            new Badge("owl", "Night Owl", "Catch something after midnight.", 0xFF7E57C2, "owl"),
            // 3.12 Sky Quests: on the clear-sky streak (cloudy days don't count); Night Owl stays with those who have it
            new Badge("streak3", "Three in a Row", "A clear-sky streak of 3: catch something on three clear days in a row (cloudy days don't count).",
                    0xFFFF7043, "flame"),
            new Badge("streak7", "Week of Wonders", "A clear-sky streak of 7: catch something on seven clear days in a row (cloudy days don't count).",
                    0xFFFF5722, "flame"),
            new Badge(Quests.BIRD, "Early Bird", "Catch something between 5 AM and sunrise: on the way to school.", 0xFFFFB74D, "sunset"),
            // Family Hunt (3.10): given by Family when the family goal is met a fourth week, never by a catch itself
            new Badge("team", "Sky Team", "Meet your family's goal four weeks (two hunters or more on the Hunt tab).", 0xFF7986CB, "team"),
            new Badge("daytime", "Daytime Astronomer", "Catch five cards of the daytime sky.", 0xFFFFB300, "sun"),
            new Badge("optics", "Sky Optics", "Catch a halo, a sundog and a rainbow.", 0xFF4FC3F7, "bow"),
            new Badge("planes", "Plane Spotter", "Catch five kinds of plane.", 0xFFFFCA28, "plane"),
            new Badge("giants", "Giants of the Sky", "Catch a jumbo jet and a plane flying above 40,000 feet.", 0xFFFF8F00, "plane"),
            new Badge("atlas", "Cloud Atlas", "Collect all ten kinds of cloud.", 0xFFB0BEC5, "cloud"),
            new Badge("layers", "Three Layers", "Collect a high, a middle and a low cloud.", 0xFF90A4AE, "cloud"),
            new Badge("sunsets", "Sunset Scientist", "Catch the flattened Sun, the green rim and the last of the Sun.", 0xFFFF7043, "sunset"),
            new Badge("twilight", "Twilight Watcher", "Catch the Earth's shadow and the Belt of Venus.", 0xFFF48FB1, "bands"),
            new Badge("eratosthenes", "Eratosthenes", "Measure the Earth to within 2%, as Eratosthenes did with a stick in 240 BC.", 0xFF4DB6AC, "globe"),
            new Badge("bentley", "Snowflake Bentley", "Collect five kinds of snowflake (Wilson Bentley photographed 5,000).", 0xFFB3E5FC, "snowflake"),
            new Badge("nakaya", "Nakaya's Diagram", "Collect a plate, a column and a star: the three shapes the cold makes.", 0xFF81D4FA, "hexagon"),
            // the Rainbow Lab's (3.10)
            new Badge("descartes", "Descartes", "Measure water from a rainbow, and the second bow, as Descartes worked them out in 1637.", 0xFF4FC3F7, "drop"),
            new Badge("young", "Young's Waves", "Catch supernumeraries and a fogbow: light behaving as a wave (Thomas Young, 1803).", 0xFFB39DDB, "waves"),
            // the Sun's spin (3.11)
            new Badge("galileo", "Galileo's Apprentice", "Measure the Sun's turn, prove its spots are on it, and follow one across it, as Galileo did in 1612.",
                    0xFFFFA000, "spin"),
            // (3.11, the Plane Transit Hunter)
            new Badge("transits", "Transit Hunter", "Catch a plane across the Moon, a plane across the Sun, and a space station across either.", 0xFF4FC3F7,
                    "transit"),
            // planets and stars by day (3.11)
            new Badge("daylight", "Daylight Planets", "Catch Venus, Jupiter and Mars in the daytime sky.", 0xFF4FC3F7, "planet"),
            // 3.12 Sunbeams
            new Badge("parallel", "Parallel Light", "Trace sunbeams to the Sun and to the point opposite it, and find the hidden Sun to 1°.",
                    0xFFFFCC80, "rays"),
    };

    public final Map<String, Caught> caught = new LinkedHashMap<String, Caught>();
    /** Badges earned, with when. */
    public final Map<String, Long> badges = new LinkedHashMap<String, Long>();
    public int points, streak, bestStreak, lockedCatches;
    /** The last night all three missions were done; the night the missions are for. */
    public String streakNight = "", night = "";
    public final List<Mission> missions = new ArrayList<Mission>();
    /** 3.12 Sky Quests: the Sky Stamps, the clear-sky streak and what the sky did. */
    public final Quests.State quests = new Quests.State();
    /**
     * Family Hunt (3.10): whose album this is (the key it's kept under says, not its JSON), and each night's points and
     * catches, {night: {points, catches}}, the last 70 nights: the week's scores and the family goal ({@link Family}).
     */
    public int hunter = 1;
    public final java.util.TreeMap<String, int[]> nights = new java.util.TreeMap<String, int[]>();

    public boolean has(String id) {
        return caught.containsKey(id);
    }

    /** One of tonight's missions (or today's quests), not done yet. */
    public boolean missionOpen(String id) {
        return missionOpen(id, 0);
    }

    /** 3.12 Sky Quests: one of today's quests (or tonight's missions) wants it, not done yet, open at {@code ms} (0: any time). */
    public boolean missionOpen(String id, long ms) {
        for (Mission m : missions) if (Quests.wants(this, m, id) && Quests.live(m, ms)) return true;
        return false;
    }

    public int missionsDone() {
        int n = 0;
        for (Mission m : missions) if (m.done) n++;
        return n;
    }

    /** How many of a set's cards are caught. */
    public int count(Deck d, Set s) {
        int n = 0;
        for (Card c : d.of(s)) if (has(c.id)) n++;
        return n;
    }

    public static int rank(int points) {
        int r = 0;
        for (int i = 0; i < RANK_POINTS.length; i++) if (points >= RANK_POINTS[i]) r = i;
        return r;
    }

    /** How far from the rank to the next (0 to 1; 1 at the top). */
    public static double rankProgress(int points) {
        int r = rank(points);
        if (r == RANKS.length - 1) return 1;
        return (points - RANK_POINTS[r]) / (double) (RANK_POINTS[r + 1] - RANK_POINTS[r]);
    }

    /** The night a moment belongs to (its evening's date, noon to noon in the zone): "2026-11-28". */
    public static String nightOf(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(ms - 12 * 3600_000L);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** The night before ("2026-11-27" for "2026-11-28"). */
    public static String nightBefore(String night) {
        try {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            c.clear();
            c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 12, 0);
            c.add(Calendar.DAY_OF_MONTH, -1);
            return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** Tonight's missions (a new night's replace the last; the same night's keep what's done). */
    public void setNight(String night, List<Mission> ms) {
        if (night.equals(this.night) && !missions.isEmpty()) return;
        Quests.set(this, night, ms); // 3.12 Sky Quests: a day's quests, this week's kept with what's done of them
    }

    /** What a catch did. */
    public static final class Outcome {
        public Card card, phase;
        public boolean fresh, locked, lockUpgrade, phaseFresh;
        /** foils (3.11): the foil the catch made, or null. */
        public Foils.Foil foil;
        public int points;
        public final List<Mission> missions = new ArrayList<Mission>();
        public boolean allMissions;
        public int streak;
        /** 3.12 Sky Quests: more lines (all of today's quests, the week's, the day's Sky Stamp, a Breakthrough). */
        public final List<String> quests = new ArrayList<String>();
        /** The new rank ("" if the same), and badges earned. */
        public String rankUp = "";
        public final List<Badge> badges = new ArrayList<Badge>();

        /** Its lines for the screen: "Caught Jupiter! +50", "Checked by the stars: points doubled", ... */
        public List<String> lines() {
            List<String> l = new ArrayList<String>();
            boolean newPhase = phase != null && phaseFresh;
            if (fresh) l.add("New card: " + card.title());
            else if (newPhase) l.add("New card: " + phaseWords(phase));
            else if (lockUpgrade) l.add(card.title() + ", checked by the stars this time");
            else l.add(card.title());
            if (foil != null) l.add(Foils.line(foil)); // foils (3.11)
            if ((fresh || newPhase) && locked) l.add("Checked by the stars: points doubled");
            if (newPhase && fresh) l.add("And a phase card: " + phaseWords(phase));
            for (Mission m : missions) l.add((m.slot >= 0 ? "Quest done: " : "Mission done: ") + m.words);
            l.addAll(quests); // 3.12 Sky Quests: all of today's, the week's, the Sky Stamp, a Breakthrough
            if (!rankUp.isEmpty()) l.add("New rank: " + rankUp);
            for (Badge b : badges) l.add("Badge: " + b.name);
            return l;
        }
    }

    /** "Full Moon", "Waxing gibbous Moon". */
    static String phaseWords(Card phase) {
        return phase.name.endsWith("Moon") ? phase.name : phase.name + " Moon";
    }

    /**
     * {@code c} caught at {@code nowMs}, the stars checking it ({@code locked}) or not; with the Moon, its phase card
     * ({@code phaseId}) too. Points: the card's (twice if the stars checked it) when it's new, the difference when one
     * caught before is now checked by the stars; a mission's; all three missions' bonus, more for a streak.
     */
    public Outcome caught(Deck d, Card c, long nowMs, boolean locked, TimeZone tz, String phaseId) {
        Outcome o = new Outcome();
        o.card = c;
        o.locked = locked;
        int rankBefore = rank(points);
        int gain = take(c, nowMs, locked, o);
        Card ph = "moon".equals(c.id) && phaseId != null ? d.get(phaseId) : null;
        if (ph != null) {
            o.phase = ph;
            o.phaseFresh = !has(ph.id);
            Outcome po = new Outcome();
            gain += take(ph, nowMs, locked, po);
        }
        gain += Foils.take(this, c, ph, nowMs, o); // foils (3.11): a card caught in a rare sky turns foil
        TradingCards.seen(this, c, ph, nowMs, tz); // 3.12 trading cards: one more day it's been seen on, for its ribbons
        if (locked) lockedCatches++;
        String today = nightOf(nowMs, tz);
        gain += Quests.onCatch(this, c, ph, nowMs, tz, o); // 3.12 Sky Quests: the quests done, the day's stamp, the clear-sky streak
        o.streak = quests.clear;
        points += gain;
        o.points = gain;
        Family.tally(this, today, gain, gain > 0 ? 1 : 0); // Family Hunt (3.10): the night's points, and a catch if it earned any
        if (rank(points) > rankBefore) o.rankUp = RANKS[rank(points)];
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(nowMs);
        boolean owl = cal.get(Calendar.HOUR_OF_DAY) < 5;
        for (Badge b : BADGES) {
            if (badges.containsKey(b.id) || !earned(d, b.id, owl)) continue;
            badges.put(b.id, nowMs);
            o.badges.add(b);
        }
        return o;
    }

    /** Into the collection (or caught again): the points it adds. */
    private int take(Card c, long nowMs, boolean locked, Outcome o) {
        Caught k = caught.get(c.id);
        int gain = 0;
        if (k == null) {
            k = new Caught();
            k.id = c.id;
            k.firstMs = nowMs;
            k.locked = locked;
            k.points = c.points * (locked ? 2 : 1);
            gain = k.points;
            caught.put(c.id, k);
            o.fresh = true;
        } else if (locked && !k.locked) {
            k.locked = true;
            k.points += c.points;
            gain = c.points;
            o.lockUpgrade = true;
        }
        k.lastMs = nowMs;
        k.times++;
        return gain;
    }

    private boolean earned(Deck d, String id, boolean owl) {
        if ("first".equals(id)) return !caught.isEmpty();
        if ("planets".equals(id)) return all("planet:Mercury", "planet:Venus", "planet:Mars", "planet:Jupiter", "planet:Saturn");
        if ("ice".equals(id)) return all("planet:Uranus", "planet:Neptune");
        if ("phases".equals(id)) return count(d, Set.PHASES) >= PHASES.length;
        if ("stars".equals(id)) return count(d, Set.STARS) >= 20;
        if ("zodiac".equals(id)) return allCons(ZODIAC);
        if ("pole".equals(id)) return allCons(POLE);
        if ("map".equals(id)) return count(d, Set.CONSTELLATIONS) >= 25;
        if ("hopper".equals(id)) return count(d, Set.TOURS) >= 3; // 3.11 star-hop tours
        if ("deep".equals(id)) return count(d, Set.DEEP) >= 10;
        if ("holes".equals(id)) return count(d, Set.HOLES) >= 3;
        if ("voyager".equals(id)) return all("craft:Voyager 1", "craft:Voyager 2");
        if ("station".equals(id)) return has("sat:" + ISS) || has("sat:" + TIANGONG);
        if (Foils.isBadge(id)) return Foils.earned(this, id); // foils (3.11)
        if ("locked".equals(id)) return lockedCatches >= 10;
        if ("owl".equals(id)) return false; // 3.12 Sky Quests: Night Owl stays with those who have it, and isn't earned any more
        if ("streak3".equals(id)) return quests.best >= 3; // 3.12: the clear-sky streak's
        if ("streak7".equals(id)) return quests.best >= 7;
        if (Quests.BIRD.equals(id)) return Quests.earlyBird(this); // 3.12: a catch between 5 AM and sunrise
        if ("daytime".equals(id)) return count(d, Set.DAY) >= 5;
        if ("optics".equals(id)) return has("day:sundog") && has("day:rainbow") && (has("day:halo22") || has("day:halo46"));
        if ("planes".equals(id)) return count(d, Set.PLANES) >= 5;
        if ("giants".equals(id)) return has("plane:jumbo") && has("plane:high");
        if ("atlas".equals(id)) {
            for (String[] c : CLOUD_CARDS) if (c[0].startsWith("cloud:") && !has(c[0])) return false;
            return true;
        }
        if ("layers".equals(id)) return (has("cloud:ci") || has("cloud:cc") || has("cloud:cs")) && (has("cloud:ac") || has("cloud:as") || has("cloud:ns"))
                && (has("cloud:cu") || has("cloud:sc") || has("cloud:st") || has("cloud:cb"));
        if ("sunsets".equals(id)) return all("sunset:flat", "sunset:greenrim", "sunset:last");
        if ("twilight".equals(id)) return all("sunset:shadow", "sunset:belt");
        if ("eratosthenes".equals(id)) return has("day:earth2");
        if ("bentley".equals(id)) return count(d, Set.SNOW) >= 5;
        if ("descartes".equals(id)) return all("bow:index", "bow:second"); // the Rainbow Lab (3.10)
        if ("young".equals(id)) return all("bow:super", "bow:fog"); // the Rainbow Lab (3.10)
        if ("daylight".equals(id)) return all("day:venus", "day:jupiter", "day:mars"); // planets and stars by day (3.11)
        if ("parallel".equals(id)) return all("ray:crep", "ray:anti", "ray:found"); // 3.12 Sunbeams
        if ("nakaya".equals(id)) return (has("snow:plate") || has("snow:sectored") || has("snow:stellarplate"))
                && (has("snow:column") || has("snow:needle") || has("snow:capped")) && (has("snow:dendrite") || has("snow:fern") || has("snow:twelve"));
        // the Sun's spin (3.11)
        if ("galileo".equals(id)) return all("day:spin", "day:galileo", "day:crossing");
        // (3.11, the Plane Transit Hunter) the station across the Sun is the Sunshot's card
        if ("transits".equals(id)) return all("transit:moonplane", "transit:sunplane") && (has("transit:station") || has("day:transit"));
        return false;
    }

    private boolean all(String... ids) {
        for (String i : ids) if (!has(i)) return false;
        return true;
    }

    private boolean allCons(String[] abbr) {
        for (String a : abbr) if (!has("con:" + a)) return false;
        return true;
    }

    /** A rank's badge, to draw: bronze, silver, blue and green, then gold, flame and violet at the top. */
    public static Badge rankBadge(int r) {
        int[] cols = {0xFF8D6E63, 0xFFB0BEC5, 0xFF4FC3F7, 0xFF81C784, 0xFF26A69A, 0xFFFFB74D, 0xFFFFD54F, 0xFFFF7043, 0xFFE040FB};
        int k = Math.max(0, Math.min(cols.length - 1, r));
        return new Badge("rank" + k, RANKS[Math.min(k, RANKS.length - 1)], "", cols[k], k >= 7 ? "pole" : "star");
    }

    public static Badge badge(String id) {
        for (Badge b : BADGES) if (b.id.equals(id)) return b;
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // tonight's missions

    /** Missions are things at least this high (degrees) at one of the night's dark hours. */
    static final double MISSION_ALT = 20;

    /**
     * Tonight's three missions: an easy one (the Moon, a first-magnitude star or a big constellation), a middling one (a
     * bright planet, a fainter bright star, a constellation of the Zodiac or a cluster you can see with your eyes), a
     * hard one (a fainter galaxy, cluster or nebula, a black hole, a spacecraft, Uranus or Neptune, or a space station
     * when one flies over tonight), each at least 20° up at one of the night's dark hours ({@code hours}: skies placed
     * through the night). Picked by the night and the place, so they're the same all night and new tomorrow.
     */
    public static List<Mission> missions(Deck d, List<SkyWindow.Sky> hours, List<SkyWindow.Pass> passes, String night, double latDeg, double lonDeg) {
        List<Card> easy = new ArrayList<Card>(), mid = new ArrayList<Card>(), hard = new ArrayList<Card>();
        for (Card c : d.cards) {
            int level = level(c);
            if (level < 0 || !upTonight(c, hours)) continue;
            (level == 0 ? easy : level == 1 ? mid : hard).add(c);
        }
        Card station = null;
        if (passes != null) {
            for (SkyWindow.Pass p : passes) {
                Card c = d.get("sat:" + p.norad);
                if (c != null) {
                    station = c;
                    break;
                }
            }
        }
        Random r = new Random(night.hashCode() * 1_000_003L + Math.round(latDeg) * 1000L + Math.round(lonDeg));
        List<Mission> out = new ArrayList<Mission>();
        List<String> used = new ArrayList<String>();
        pick(out, used, easy, 0, r);
        pick(out, used, mid.isEmpty() ? easy : mid, 1, r);
        if (station != null && r.nextDouble() < 0.5) add(out, used, station, 2);
        else pick(out, used, hard.isEmpty() ? (mid.isEmpty() ? easy : mid) : hard, 2, r);
        return out;
    }

    /** A card's mission level: 0 easy, 1 middling, 2 hard, -1 never a mission (a phase, Pluto, the X-ray things, a shower). */
    static int level(Card c) {
        switch (c.set) {
            case SOLAR:
                if ("moon".equals(c.id)) return 0;
                if (c.id.equals("planet:Uranus") || c.id.equals("planet:Neptune")) return 2;
                if (c.id.startsWith("planet:") && !c.id.equals("planet:Mercury")) return 1;
                return -1;
            case STARS:
                return c.mag <= 1.0 ? 0 : 1;
            case CONSTELLATIONS:
                for (String a : BIG) if (c.id.equals("con:" + a)) return 0;
                for (String a : ZODIAC) if (c.id.equals("con:" + a)) return 1;
                return -1;
            case DEEP:
                return c.mag <= 4.0 ? 1 : 2;
            case HOLES:
            case CRAFT:
                return 2;
            default:
                return -1;
        }
    }

    /** At least {@link #MISSION_ALT} up at one of the night's dark hours. */
    static boolean upTonight(Card c, List<SkyWindow.Sky> hours) {
        for (SkyWindow.Sky s : hours) {
            if (!s.dark()) continue;
            double alt;
            if (c.dir != null) {
                alt = Astro.altitude(s.enu(c.dir)) / Astro.DEG;
            } else {
                SkyWindow.Item it = c.find.isEmpty() ? null : s.find(c.find);
                if (it == null) continue;
                alt = it.altDeg;
            }
            if (alt >= MISSION_ALT) return true;
        }
        return false;
    }

    private static void pick(List<Mission> out, List<String> used, List<Card> pool, int level, Random r) {
        List<Card> left = new ArrayList<Card>();
        for (Card c : pool) if (!used.contains(c.id)) left.add(c);
        if (left.isEmpty()) return;
        add(out, used, left.get(r.nextInt(left.size())), level);
    }

    private static void add(List<Mission> out, List<String> used, Card c, int level) {
        Mission m = new Mission();
        m.id = c.id;
        m.level = level;
        m.points = level == 0 ? 50 : level == 1 ? 75 : 100;
        m.words = (c.set == Set.CONSTELLATIONS || c.set == Set.DEEP || c.set == Set.HOLES || c.set == Set.CRAFT ? "Find " : "Catch ")
                + (c.set == Set.DEEP ? the(c.name) : c.title()) + (c.set == Set.HOLES ? ", a black hole" : "");
        used.add(c.id);
        out.add(m);
    }

    /** "the Pleiades", "the Andromeda Galaxy", but "M35", "Omega Centauri", "Bode's Galaxy (M81)". */
    public static String the(String name) {
        if (name.isEmpty() || Character.isDigit(name.charAt(0)) || name.matches("M\\d.*") || name.contains("'s ") || name.startsWith("Omega ")
                || name.startsWith("the ")) return name;
        return "the " + name;
    }

    /** The night's hours to look at for missions: from 6 PM to 1 AM where you are, the night's evening (local). */
    public static long[] hoursOf(String night, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.clear();
        c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 18, 0);
        long[] out = new long[8];
        for (int i = 0; i < out.length; i++) out[i] = c.getTimeInMillis() + i * 3600_000L;
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // kept as JSON

    public String toJson() {
        Json j = new Json().obj();
        j.put("v", 2).put("points", points).put("streak", streak).put("best", bestStreak).put("streakNight", streakNight)
                .put("locked", lockedCatches).put("night", night);
        j.arr("cards");
        for (Caught k : caught.values()) {
            j.obj().put("id", k.id).put("first", k.firstMs).put("last", k.lastMs).put("times", k.times).put("pts", k.points)
                    .put("lock", k.locked).put("snap", k.snap);
            if (Foils.isFoil(k)) j.put("foil", k.foil).put("foilAt", k.foilMs); // foils (3.11)
            TradingCards.toJson(j, k); // 3.12 trading cards: its measurement and days (left out while none)
            j.end();
        }
        j.end();
        j.arr("missions");
        for (Mission m : missions) {
            j.obj().put("id", m.id).put("words", m.words).put("level", m.level).put("pts", m.points).put("done", m.done).put("at", m.doneMs);
            Quests.toJson(j, m); // 3.12 Sky Quests: a quest's slot, kind, cards and hours (none for a night's mission)
            j.end();
        }
        j.end();
        j.arr("badges");
        for (Map.Entry<String, Long> e : badges.entrySet()) j.obj().put("id", e.getKey()).put("at", e.getValue()).end();
        j.end();
        Family.nightsToJson(j, nights); // Family Hunt (3.10): version 2, each night's points and catches
        Quests.toJson(j, this); // 3.12 Sky Quests: the stamps, the clear-sky streak, the sky (left out while there are none)
        return j.end().toString();
    }

    /** What {@link #toJson} wrote (a fresh collection, and no error, if the text isn't that). */
    @SuppressWarnings("unchecked")
    public static SkyHunt fromJson(String text) {
        SkyHunt h = new SkyHunt();
        if (text == null || text.trim().isEmpty()) return h;
        try {
            JsonTree.Obj o = JsonTree.object(text);
            if (o == null) return h;
            h.points = Math.max(0, o.integer("points", 0));
            h.streak = Math.max(0, o.integer("streak", 0));
            h.bestStreak = Math.max(h.streak, o.integer("best", 0));
            h.streakNight = o.str("streakNight", "");
            h.lockedCatches = Math.max(0, o.integer("locked", 0));
            h.night = o.str("night", "");
            for (JsonTree.Obj e : o.objs("cards")) {
                Caught k = new Caught();
                k.id = e.str("id", "");
                if (k.id.isEmpty()) continue;
                k.firstMs = e.lng("first", 0);
                k.lastMs = e.lng("last", k.firstMs);
                k.times = Math.max(1, e.integer("times", 1));
                k.points = Math.max(0, e.integer("pts", 0));
                k.locked = e.bool("lock", false);
                k.snap = e.str("snap", "");
                k.foil = e.str("foil", ""); // foils (3.11): none in older albums
                k.foilMs = e.lng("foilAt", 0);
                TradingCards.fromJson(e, k); // 3.12 trading cards: none in older albums
                h.caught.put(k.id, k);
            }
            for (JsonTree.Obj e : o.objs("missions")) {
                Mission m = new Mission();
                m.id = e.str("id", "");
                m.words = e.str("words", "");
                m.level = e.integer("level", 0);
                m.points = e.integer("pts", 50);
                m.done = e.bool("done", false);
                m.doneMs = e.lng("at", 0);
                Quests.fromJson(e, m); // 3.12 Sky Quests: none in older albums
                if (!m.id.isEmpty()) h.missions.add(m);
            }
            for (JsonTree.Obj e : o.objs("badges")) {
                String id = e.str("id", "");
                if (badge(id) != null) h.badges.put(id, e.lng("at", 0));
            }
            Family.nightsFromJson(o, h.nights); // Family Hunt (3.10): each night's points and catches (none in version 1)
            Quests.fromJson(o, h); // 3.12 Sky Quests: the stamps and the clear-sky streak (none before 3.12)
        } catch (RuntimeException ignored) {
            // a damaged record starts again
        }
        return h;
    }
}
