package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Rare Sky foils and rarity gems (3.11). Every Sky Hunt card has a rarity from its points, Common to Legendary, shown
 * as a gem and an edge colour on its face. And a card caught while the sky does something rare (a supermoon, an eclipse
 * of the Moon, the Moon next to a planet, two planets side by side, a planet at opposition, Mercury or Venus at their
 * farthest from the Sun, Algol at its faintest, a meteor shower's peak, a space station fading into the Earth's
 * shadow, earthshine on a thin Moon) is a foil: the same card, flagged, shimmering in the album. A card caught before
 * goes foil when caught again in such a sky. Its first foil earns half its points again (rounded up to 5), once; a card
 * is a foil for one reason only, the first.
 * <p>
 * Everything is worked out from the app's own sky: {@link MoonGeo} and {@link Astro} for the Moon and the Sun,
 * {@link Planets}, {@link MeteorShowers}, and the satellites' orbits the Sky Window has ({@link SkyWindow#shadowIn}).
 * The Sky Window works out what the sky does now ({@link #watch}, every time it places the sky, and
 * {@link #watchStations}, every second) and the catches ask it ({@link #offer}, {@link #take}), whoever's album they go
 * into (Family Hunt: "Both saw it" gets the foil too, as it's the same sky).
 */
public final class Foils {
    private Foils() {}

    // ------------------------------------------------------------------------------------------------
    // rarity

    /** A card's rarity, from its points: its name, its gem, the colour of its edge. */
    public enum Tier {
        COMMON("Common", "●", 0xFFB0BEC5), UNCOMMON("Uncommon", "◆", 0xFF66BB6A), RARE("Rare", "◆◆", 0xFF42A5F5),
        EPIC("Epic", "★", 0xFFBA68C8), LEGENDARY("Legendary", "♛", 0xFFFFC107);

        public final String word, gem;
        public final int colour;

        Tier(String word, String gem, int colour) {
            this.word = word;
            this.gem = gem;
            this.colour = colour;
        }
    }

    /** The rarity of a card worth {@code points}: Common to 20, Uncommon 25 to 45, Rare 50 to 95, Epic 100 to 195, Legendary 200 and up. */
    public static Tier tier(int points) {
        if (points >= 200) return Tier.LEGENDARY;
        if (points >= 100) return Tier.EPIC;
        if (points >= 50) return Tier.RARE;
        if (points >= 25) return Tier.UNCOMMON;
        return Tier.COMMON;
    }

    public static Tier tier(SkyHunt.Card c) {
        return tier(c.points);
    }

    /** "◆◆ Rare". */
    public static String tierWords(SkyHunt.Card c) {
        Tier t = tier(c);
        return t.gem + " " + t.word;
    }

    // ------------------------------------------------------------------------------------------------
    // the rare skies

    public static final String SUPERMOON = "supermoon", ECLIPSE = "eclipse", MEETUP = "meetup", CONJUNCTION = "conjunction",
            OPPOSITION = "opposition", ELONGATION = "elongation", ALGOL = "algol", PEAK = "peak", FADING = "fading", EARTHSHINE = "earthshine";
    /** Every kind, the rarest first: when the sky does two rare things for one card at once, the first named is its foil. */
    public static final String[] KINDS = {ECLIPSE, SUPERMOON, FADING, OPPOSITION, ELONGATION, CONJUNCTION, PEAK, ALGOL, MEETUP, EARTHSHINE};

    /** The supermoon: lit this much or more (full) and nearer than this (km, the Earth's middle to the Moon's). */
    static final double SUPER_LIT = 0.97, SUPER_KM = 360000;
    /** Earthshine: lit this much or less, the Sun this far down (degrees) or more. */
    static final double EARTHSHINE_LIT = 0.15, EARTHSHINE_SUN = -6;
    /** The Moon this near a planet or a first-magnitude star (degrees); two planets this near each other. */
    static final double MEETUP_DEG = 4, CONJUNCTION_DEG = 2;
    /** A planet beyond the Earth this far from the Sun (degrees) or more: at opposition. */
    static final double OPPOSITION_DEG = 170;
    /** Mercury or Venus within this many days of its greatest elongation. */
    static final double ELONGATION_DAYS = 3;
    /** A first-magnitude star: this bright or brighter. */
    static final double FIRST_MAG = 1.5;
    /** A shower's radiant within this many hours of its peak. */
    static final double PEAK_HOURS = 24;
    /** A space station flying into the Earth's shadow within this many seconds. */
    public static final int FADE_S = 60;
    /**
     * Algol within this many hours of a minimum: "at minimum light for a couple of hours centred on" the time, as Sky &
     * Telescope puts it (a wider window would make Algol's foil a nightly thing: its eclipses come every 2.87 days).
     */
    static final double ALGOL_HOURS = 1;
    /**
     * Algol's eclipses: a minimum seen at heliocentric Julian date {@link #ALGOL_T0} (one measured on 18 December 2025,
     * JAAVSO's "Recent Minima of 141 Eclipsing Binary Stars", HJD 2461027.6455 ± 0.0009), one every {@link #ALGOL_P} days
     * (the period Sky & Telescope's and astropical's predictions use; its drift is minutes a year).
     */
    static final double ALGOL_T0 = 2461027.6455, ALGOL_P = 2.867328;
    /** Algol's direction (J2000). */
    static final double[] ALGOL_DIR = Astro.vec(47.042209 * Astro.DEG, 40.955647 * Astro.DEG);
    /** Light's time across one AU (days). */
    static final double AU_DAYS = 499.004784 / 86400;

    /** Why a card caught now shimmers. */
    public static final class Foil {
        /** One of the kinds ({@link #KINDS}) and why, in words a kid gets. */
        public final String code, words;
        /**
         * In an offer ({@link #offer}): what the catch would add for foils (half the card's points, and its phase card's),
         * and whether it's only the eclipse coming round again for the Eclipse Chaser badge (the cards foils already).
         */
        public int bonus;
        public boolean chase;

        Foil(String code, String words) {
            this.code = code;
            this.words = words;
        }

        Foil copy() {
            Foil f = new Foil(code, words);
            f.bonus = bonus;
            f.chase = chase;
            return f;
        }

        @Override
        public String toString() {
            return code + ": " + words;
        }
    }

    /** What the sky does at one moment from one place: the foil each card caught then would be (by card id). */
    public static final class Rare {
        public final long utcMs;
        public final double latDeg, lonDeg;
        final Map<String, Foil> byId = new LinkedHashMap<String, Foil>();

        Rare(long utcMs, double latDeg, double lonDeg) {
            this.utcMs = utcMs;
            this.latDeg = latDeg;
            this.lonDeg = lonDeg;
        }

        public Foil get(String id) {
            return id == null ? null : byId.get(id);
        }

        /** The cards it makes foils of. */
        public Collection<String> ids() {
            return byId.keySet();
        }

        /** The first reason kept: a rarer kind is put first ({@link #KINDS}). */
        void put(String id, String code, String words) {
            if (!byId.containsKey(id)) byId.put(id, new Foil(code, words));
        }
    }

    /**
     * The foil card {@code c} caught at {@code utcMs} in sky {@code s} would be, or null: the sky at that moment from
     * that place (the stations' fading from the orbits the Sky Window last gave {@link #watchStations}).
     */
    public static Foil check(SkyHunt.Card c, SkyWindow.Sky s, long utcMs) {
        if (c == null || s == null) return null;
        if (isStation(c.id)) return fading(c.id, utcMs);
        return rare(s, utcMs).get(c.id);
    }

    /**
     * Everything the sky {@code s} does at {@code utcMs} that makes a catch a foil, for the things up there then (by day
     * only the Moon, as Sky Hunt catches it). The Moon and the planets' places are the sky's; the times (Algol, a
     * shower's peak, an elongation) are {@code utcMs}'s.
     */
    public static Rare rare(SkyWindow.Sky s, long utcMs) {
        Rare r = new Rare(utcMs, s.latDeg, s.lonDeg);
        double jd = Astro.jdUtc(utcMs), tt = Astro.jdTt(jd);
        boolean day = SkyHunt.daylight(s);
        SkyWindow.Item moon = null;
        List<SkyWindow.Item> planets = new ArrayList<SkyWindow.Item>(), stars = new ArrayList<SkyWindow.Item>(), showers = new ArrayList<SkyWindow.Item>();
        SkyWindow.Item algol = null;
        for (SkyWindow.Item it : s.items) {
            if (it.enu == null) continue;
            if (it.kind == SkyWindow.Kind.MOON) moon = it;
            else if (it.kind == SkyWindow.Kind.PLANET && it.planet >= 0) planets.add(it);
            else if (it.kind == SkyWindow.Kind.STAR && it.mag <= FIRST_MAG) stars.add(it);
            else if (it.kind == SkyWindow.Kind.SHOWER) showers.add(it);
            if (it.kind == SkyWindow.Kind.STAR && "Algol".equals(it.name)) algol = it;
        }
        // the Moon, by day too
        double[] m = Astro.moonOfDate(tt), sn = Astro.sunOfDate(tt);
        double lit = Astro.moonIllumination(tt);
        String phase = SkyHunt.phaseId(lit, Astro.moonWaxing(tt));
        boolean moonUp = moon != null && moon.altDeg > 0;
        if (moonUp) {
            if (inUmbra(m, sn)) {
                r.put("moon", ECLIPSE, "An eclipse: the Moon in the Earth's shadow");
                r.put("phase:full", ECLIPSE, "An eclipse: the Moon in the Earth's shadow");
            }
            if (lit >= SUPER_LIT && m[3] < SUPER_KM) {
                String w = String.format(Locale.US, "A supermoon: the full Moon at its closest, %,d km away", Math.round(m[3] / 1000) * 1000);
                r.put("moon", SUPERMOON, w);
                r.put("phase:full", SUPERMOON, w);
            }
        }
        if (day) {
            if (moonUp) earthshine(r, s, lit, phase);
            return r;
        }
        // the planets, from the Earth's middle (to an arcminute: plenty for these)
        Planets.Seen[] ps = Planets.all(tt);
        double[] sun = sunJ2000(tt);
        for (SkyWindow.Item it : planets) {
            if (!(it.altDeg > 0)) continue;
            int k = it.planet;
            String id = "planet:" + Planets.NAMES[k], name = Planets.NAMES[k];
            double fromSun = Astro.sep(ps[k].dir, sun) / Astro.DEG;
            if (k >= 2 && fromSun >= OPPOSITION_DEG) {
                r.put(id, OPPOSITION, name + " at opposition: the closest and brightest it gets " + (k == 2 ? "for two years" : "this year"));
            }
            if (k <= 1 && nearGreatestElongation(k, tt)) {
                r.put(id, ELONGATION, name + " at its farthest from the Sun: the best time to see it");
            }
        }
        for (SkyWindow.Item it : planets) {
            if (!(it.altDeg > 0)) continue;
            for (SkyWindow.Item o : planets) {
                if (o == it) continue;
                double d = Astro.sep(ps[it.planet].dir, ps[o.planet].dir) / Astro.DEG;
                if (d < CONJUNCTION_DEG) {
                    r.put("planet:" + Planets.NAMES[it.planet], CONJUNCTION, String.format(Locale.US, "%s meets %s: just %s apart",
                            Planets.NAMES[it.planet], Planets.NAMES[o.planet], degrees(d)));
                }
            }
        }
        // the showers' peaks (their radiants are in the sky only while they're on)
        double lon = MeteorShowers.solarLongitude(jd);
        for (SkyWindow.Item it : showers) {
            if (!(it.altDeg > 0)) continue;
            MeteorShowers.Shower sh = null;
            for (MeteorShowers.Shower x : MeteorShowers.ALL) if (x.name.equals(it.name)) sh = x;
            if (sh == null || !sh.major()) continue;
            if (Math.abs(hoursFromPeak(sh, lon)) <= PEAK_HOURS) {
                r.put("shower:" + sh.code, PEAK, "The " + sh.name + " at their peak: the most meteors they make all year");
            }
        }
        // Algol
        if (algol != null && algol.altDeg > 0 && Math.abs(algolHours(utcMs)) <= ALGOL_HOURS) {
            r.put("star:Algol", ALGOL, "Algol at its faintest: its dim partner star is passing in front of it");
        }
        // the Moon meeting a planet or a first-magnitude star, as seen from here
        if (moon != null && moon.altDeg > -2) {
            List<SkyWindow.Item> near = new ArrayList<SkyWindow.Item>(planets);
            near.addAll(stars);
            for (SkyWindow.Item it : near) {
                if (!(it.altDeg > 0)) continue;
                double d = Astro.sep(moon.enu, it.enu) / Astro.DEG;
                if (d < MEETUP_DEG) {
                    String id = it.kind == SkyWindow.Kind.PLANET ? "planet:" + it.name : "star:" + it.name;
                    r.put(id, MEETUP, String.format(Locale.US, "%s meets the Moon: %s apart", it.name, degrees(d)));
                }
            }
        }
        if (moonUp) earthshine(r, s, lit, phase);
        return r;
    }

    private static void earthshine(Rare r, SkyWindow.Sky s, double lit, String phase) {
        if (lit > EARTHSHINE_LIT || s.sunAltDeg > EARTHSHINE_SUN) return;
        String w = "Earthshine: the Moon's dark part lit by sunlight bouncing off the Earth";
        r.put("moon", EARTHSHINE, w);
        if (phase != null && phase.endsWith("crescent")) r.put(phase, EARTHSHINE, w);
    }

    /** "2°", "1.2°", "0.4°". */
    static String degrees(double d) {
        return d >= 2 ? Math.round(d) + "°" : String.format(Locale.US, "%.1f°", d);
    }

    /**
     * The Moon (geocentric, {@code m}: {@link Astro#moonOfDate}) at least partly in the Earth's umbra: its middle nearer
     * the shadow's than the umbra's radius (Danjon's rule: the Earth's parallax made 2% bigger for the air) and the Moon's.
     */
    static boolean inUmbra(double[] m, double[] sun) {
        double off = Astro.sep(new double[]{m[0], m[1], m[2]}, new double[]{-sun[0], -sun[1], -sun[2]});
        double umbra = 1.02 * (0.998340 * Math.asin(Astro.EARTH_RADIUS_KM / m[3]) + Math.asin(Astro.EARTH_RADIUS_KM / sun[3])
                - Math.asin(696000 / sun[3]));
        return off < umbra + Math.asin(MoonGeo.RADIUS_KM / m[3]);
    }

    /** The Sun's direction from the Earth (J2000 unit vector) at a TT Julian date. */
    public static double[] sunJ2000(double jdTt) {
        double[] s = Astro.sunOfDate(jdTt), v = new double[3];
        Rot.apply(Rot.transpose(Astro.j2000ToDate(jdTt)), s[0], s[1], s[2], v);
        return v;
    }

    /** How far planet {@code k} is from the Sun, seen from the Earth (degrees). */
    public static double elongation(int k, double jdTt) {
        return Astro.sep(Planets.seen(k, jdTt).dir, sunJ2000(jdTt)) / Astro.DEG;
    }

    /** Mercury or Venus within {@link #ELONGATION_DAYS} of its greatest elongation (a peak of its distance from the Sun). */
    static boolean nearGreatestElongation(int k, double jdTt) {
        double t = greatestElongation(k, jdTt);
        return !Double.isNaN(t) && Math.abs(t - jdTt) <= ELONGATION_DAYS;
    }

    /**
     * The greatest elongation of planet {@code k} nearest {@code jdTt} within half a day more than {@link #ELONGATION_DAYS}
     * either side (TT Julian date), or NaN: its distance from the Sun every half day, a peak among them, then a parabola.
     */
    public static double greatestElongation(int k, double jdTt) {
        int half = (int) Math.ceil(ELONGATION_DAYS * 2) + 1, n = 2 * half + 1;
        double[] e = new double[n];
        for (int i = 0; i < n; i++) e[i] = elongation(k, jdTt + (i - half) * 0.5);
        double best = Double.NaN;
        for (int i = 1; i < n - 1; i++) {
            if (!(e[i] >= e[i - 1] && e[i] >= e[i + 1])) continue;
            double den = e[i - 1] - 2 * e[i] + e[i + 1];
            double dx = den < 0 ? 0.5 * (e[i - 1] - e[i + 1]) / den : 0;
            double t = jdTt + (i - half + dx) * 0.5;
            if (Double.isNaN(best) || Math.abs(t - jdTt) < Math.abs(best - jdTt)) best = t;
        }
        return best;
    }

    /** Hours from a shower's peak (negative before it) at a solar longitude. */
    static double hoursFromPeak(MeteorShowers.Shower sh, double solarLonDeg) {
        return sh.fromPeak(solarLonDeg) / (360 / 365.2422) * 24;
    }

    /** Hours from Algol's nearest minimum (negative before it), as seen from the Earth at {@code utcMs}. */
    public static double algolHours(long utcMs) {
        double jd = Astro.jdUtc(utcMs);
        double hjd = jd + helio(jd);
        double n = Math.rint((hjd - ALGOL_T0) / ALGOL_P);
        return (hjd - (ALGOL_T0 + n * ALGOL_P)) * 24;
    }

    /** Algol's next minimum seen from the Earth after {@code fromMs} (UTC ms). */
    public static long nextAlgolMinimum(long fromMs) {
        double jd = Astro.jdUtc(fromMs);
        double n = Math.ceil((jd + helio(jd) - ALGOL_T0) / ALGOL_P);
        double hjd = ALGOL_T0 + n * ALGOL_P;
        double t = hjd - helio(hjd);
        t = hjd - helio(t);
        long ms = Math.round((t - 2440587.5) * 86400_000.0);
        return ms < fromMs ? nextAlgolMinimum(fromMs + 3600_000L) : ms;
    }

    /** Heliocentric less geocentric time of Algol's light at a Julian date (days): the Earth's place along its line. */
    static double helio(double jd) {
        double[] s = Astro.sunOfDate(Astro.jdTt(jd));
        double au = s[3] / Astro.AU_KM;
        // the Earth is opposite the Sun: its light from Algol arrives here first when the Earth is on Algol's side
        return -(s[0] * ALGOL_DIR[0] + s[1] * ALGOL_DIR[1] + s[2] * ALGOL_DIR[2]) * au * AU_DAYS;
    }

    // ------------------------------------------------------------------------------------------------
    // the space stations

    /** The ISS and Tiangong, by card. */
    static boolean isStation(String id) {
        return ("sat:" + SkyHunt.ISS).equals(id) || ("sat:" + SkyHunt.TIANGONG).equals(id);
    }

    /** Each station's way into the Earth's shadow as last worked out: {norad, when it flies in (UTC ms), when worked out}. */
    private static volatile long[][] fades = new long[0][];

    /**
     * The Sky Window, every second: for each space station up and lit from the place ({@code hKm} up), when it flies
     * into the Earth's shadow, if within {@link #FADE_S} seconds ({@link SkyWindow#shadowIn}).
     */
    public static void watchStations(List<SatCatalog.Sat> sats, double latDeg, double lonDeg, double hKm, long utcMs) {
        List<long[]> out = new ArrayList<long[]>();
        if (sats != null) try {
            SatSky.Site site = null;
            SatSky.Look a = new SatSky.Look();
            for (SatCatalog.Sat s : sats) {
                if (s.norad != SkyHunt.ISS && s.norad != SkyHunt.TIANGONG) continue;
                if (site == null) site = new SatSky.Site(latDeg * Astro.DEG, lonDeg * Astro.DEG, Double.isNaN(hKm) ? 0.1 : hKm);
                if (!SatSky.look(s.orbit, s.stdMag, site.moment(Astro.jdUtc(utcMs)), a) || !(a.altDeg > 0) || !a.sunlit) continue;
                int k = SkyWindow.shadowIn(s, latDeg, lonDeg, hKm, utcMs, FADE_S);
                if (k > 0) out.add(new long[]{s.norad, utcMs + k * 1000L, utcMs});
            }
        } catch (RuntimeException e) {
            // an orbit it can't work out: no fading foil, and the window carries on
            out.clear();
        }
        fades = out.toArray(new long[0][]);
    }

    /** A station's fading foil at {@code utcMs}: flying into the Earth's shadow within {@link #FADE_S} seconds. */
    static Foil fading(String id, long utcMs) {
        for (long[] f : fades) {
            if (!("sat:" + f[0]).equals(id)) continue;
            // the latest word: worked out within the last few seconds, the shadow still ahead
            long now = Math.max(utcMs, f[2]);
            if (now - f[2] > 5000 || f[1] - now <= 0 || f[1] - now > FADE_S * 1000L) return null;
            String who = f[0] == SkyHunt.ISS ? "The ISS" : "Tiangong";
            return new Foil(FADING, who + " fading into the Earth's shadow: sunset for the astronauts on board");
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // the sky now, for the catches

    /** The rare sky the Sky Window worked out last (null: none yet). */
    private static volatile Rare current;
    /** How long it's good for (ms): the window places its sky again every 20 s. */
    static final long STALE_MS = 120_000L;

    /** The Sky Window, each time it places the sky (now, not in time travel): what makes a catch a foil now. Null: nothing. */
    public static void watch(SkyWindow.Sky s) {
        try {
            current = s == null ? null : rare(s, s.utcMs);
        } catch (RuntimeException e) {
            // a sky it can't read: no foils, and the window carries on
            current = null;
        }
    }

    /** The foil the sky makes of card {@code id} at {@code utcMs}, whoever has it (null: none, or the sky isn't known then). */
    public static Foil now(String id, long utcMs) {
        if (isStation(id)) return fading(id, utcMs);
        Rare r = current;
        if (r == null || Math.abs(utcMs - r.utcMs) > STALE_MS) return null;
        return r.get(id);
    }

    // ------------------------------------------------------------------------------------------------
    // the rules

    /** What a card's first foil earns: half its points, rounded up to 5. */
    public static int bonus(SkyHunt.Card c) {
        return (int) Math.ceil(c.points / 10.0) * 5;
    }

    public static boolean isFoil(SkyHunt.Caught k) {
        return k != null && k.foil != null && !k.foil.isEmpty();
    }

    /**
     * For the window's middle on card {@code cardId} (and with the Moon its phase card {@code phaseId}) at {@code utcMs}:
     * the foil a catch would make in album {@code h}, with what it would add; a card already a foil isn't one again
     * (but the Moon in an eclipse is offered for the Eclipse Chaser badge until it's earned). Null: nothing rare.
     */
    public static Foil offer(SkyHunt h, SkyHunt.Deck d, String cardId, String phaseId, long utcMs) {
        if (h == null || d == null) return null;
        Foil fresh = null, chased = null;
        int bonus = 0;
        for (String id : new String[]{cardId, phaseId}) {
            if (id == null) continue;
            Foil f = now(id, utcMs);
            SkyHunt.Card c = d.get(id);
            if (f == null || c == null) continue;
            if (isFoil(h.caught.get(id))) {
                // a foil already: only an eclipse brings it round again, for the Eclipse Chaser badge
                if (ECLIPSE.equals(f.code) && !h.badges.containsKey(BADGE_ECLIPSE) && chased == null) chased = f;
                continue;
            }
            bonus += bonus(c);
            if (fresh == null) fresh = f;
        }
        if (fresh != null) {
            Foil o = fresh.copy();
            o.bonus = bonus;
            return o;
        }
        if (chased == null) return null;
        Foil o = chased.copy();
        o.chase = true;
        return o;
    }

    /** What the window's ring adds over the card's points for a foil (0: none). */
    public static int worth(SkyHunt.Aim a) {
        return a == null || a.foil == null ? 0 : a.foil.bonus;
    }

    /** The ring's word over a foil: "✦ Foil! " ("✦ Eclipse! " for one only the badge is left for), else "". */
    public static String ring(SkyHunt.Aim a) {
        if (a == null || a.foil == null) return "";
        return a.foil.chase ? "✦ Eclipse! " : "✦ Foil! ";
    }

    /**
     * A catch ({@code c}, and with the Moon its phase card {@code ph}) at {@code nowMs}, already in album {@code h}: each
     * that the sky makes a foil now and isn't one yet becomes one (the reason and the moment kept, half its points added
     * to it, once); the first on the outcome. What it adds.
     */
    public static int take(SkyHunt h, SkyHunt.Card c, SkyHunt.Card ph, long nowMs, SkyHunt.Outcome o) {
        int gain = 0;
        for (SkyHunt.Card card : new SkyHunt.Card[]{c, ph}) {
            if (card == null) continue;
            Foil f = now(card.id, nowMs);
            SkyHunt.Caught k = h.caught.get(card.id);
            if (f == null || k == null || isFoil(k)) continue;
            k.foil = f.code;
            k.foilMs = nowMs;
            int b = bonus(card);
            k.points += b;
            gain += b;
            if (o != null && o.foil == null) o.foil = f;
        }
        return gain;
    }

    /** "✦ Foil! Jupiter at opposition: ...", for a catch's lines. */
    public static String line(Foil f) {
        return "✦ Foil! " + f.words;
    }

    // ------------------------------------------------------------------------------------------------
    // the album

    public static final String BADGE_SHINY = "shiny", BADGE_KINDS = "raresky", BADGE_ECLIPSE = "eclipsechaser";

    /** Whether a badge is one of the foils'. */
    public static boolean isBadge(String id) {
        return BADGE_SHINY.equals(id) || BADGE_KINDS.equals(id) || BADGE_ECLIPSE.equals(id);
    }

    /**
     * The foils' badges: Shiny Hunter (5 foils), Rare Sky (foils of 4 kinds), Eclipse Chaser (the Moon caught in the
     * Earth's shadow: an eclipse foil, or the Moon caught again while the sky says eclipse).
     */
    public static boolean earned(SkyHunt h, String id) {
        if (BADGE_SHINY.equals(id)) return count(h) >= 5;
        if (BADGE_KINDS.equals(id)) return kinds(h) >= 4;
        if (BADGE_ECLIPSE.equals(id)) {
            for (SkyHunt.Caught k : h.caught.values()) if (ECLIPSE.equals(k.foil)) return true;
            SkyHunt.Caught m = h.caught.get("moon");
            Foil f = m != null ? now("moon", m.lastMs) : null;
            return f != null && ECLIPSE.equals(f.code);
        }
        return false;
    }

    /** How many foils. */
    public static int count(SkyHunt h) {
        int n = 0;
        for (SkyHunt.Caught k : h.caught.values()) if (isFoil(k)) n++;
        return n;
    }

    /** How many kinds of rare sky the foils were caught in. */
    public static int kinds(SkyHunt h) {
        Set<String> s = new HashSet<String>();
        for (SkyHunt.Caught k : h.caught.values()) if (isFoil(k)) s.add(k.foil);
        return s.size();
    }

    /** How many of a set's cards are foils. */
    public static int count(SkyHunt h, SkyHunt.Deck d, SkyHunt.Set set) {
        int n = 0;
        for (SkyHunt.Card c : d.of(set)) if (isFoil(h.caught.get(c.id))) n++;
        return n;
    }

    /** A set's header's foils: " · ✦ 2", or "" with none. */
    public static String setWords(SkyHunt h, SkyHunt.Deck d, SkyHunt.Set set) {
        int n = count(h, d, set);
        return n > 0 ? " · ✦ " + n : "";
    }

    /** Why a foil kept in the album shimmers, from its kind (the words at the catch had the numbers). */
    public static String reason(String code, SkyHunt.Card c) {
        String name = c.name.isEmpty() ? "" : Character.toUpperCase(c.name.charAt(0)) + c.name.substring(1);
        if (SUPERMOON.equals(code)) return "a supermoon: the full Moon at its closest";
        if (ECLIPSE.equals(code)) return "an eclipse: the Moon in the Earth's shadow";
        if (MEETUP.equals(code)) return name + " with the Moon close by";
        if (CONJUNCTION.equals(code)) return name + " side by side with another planet";
        if (OPPOSITION.equals(code)) return name + " at opposition, its closest and brightest";
        if (ELONGATION.equals(code)) return name + " at its farthest from the Sun";
        if (ALGOL.equals(code)) return "Algol at its faintest, its partner star in front";
        if (PEAK.equals(code)) return name + " at their peak";
        if (FADING.equals(code)) return name + " fading into the Earth's shadow";
        if (EARTHSHINE.equals(code)) return "earthshine on a thin Moon";
        return "a rare sky";
    }

    /** A caught card's rarity and foil, for its story: "◆◆ Rare · ✦ Foil: Jupiter at opposition, ..." */
    public static String cardWords(SkyHunt.Card c, SkyHunt.Caught k) {
        String s = tierWords(c) + " card";
        if (isFoil(k)) return s + "\n✦ Foil: " + reason(k.foil, c);
        return s + " · caught again in a rare sky, it turns foil";
    }
}
