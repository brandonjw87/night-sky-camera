package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The ten kinds of cloud (3.8, the Cloud Collector), as the World Meteorological Organization's International Cloud
 * Atlas names them: the ten genera, from Luke Howard's Latin of 1803 (cirrus, a curl of hair; cumulus, a heap;
 * stratus, a layer; nimbus, a rain cloud), grouped by height (in the middle latitudes, high clouds from about 5 to 13
 * km, middle ones from 2 to 7 km, low ones from the ground to 2 km).
 * <p>
 * Which is in the picture is weighed from what the picture shows ({@link CloudLook}: the elements' size against the
 * Atlas's one and five degrees, fibres, shading, evenness, sharp or soft edges, how the Sun shows through, a halo) and
 * from the weather forecast for here and now (how much low, middle and high cloud the model has, rain, how unstable
 * the air is): each kind gets points for what fits and loses them for what doesn't, and the best three are offered,
 * each with why. The person holding the phone says which is right: that's the catch.
 */
public final class Clouds {
    private Clouds() {}

    /** One of the ten. */
    public static final class Genus {
        public final String id, name, abbr, latin, level, looks, fact;
        /** Height of its base in the middle latitudes (km). */
        public final double baseLoKm, baseHiKm;

        Genus(String id, String name, String abbr, String latin, String level, double lo, double hi, String looks, String fact) {
            this.id = id;
            this.name = name;
            this.abbr = abbr;
            this.latin = latin;
            this.level = level;
            this.baseLoKm = lo;
            this.baseHiKm = hi;
            this.looks = looks;
            this.fact = fact;
        }

        /** Its Sky Hunt card. */
        public String card() {
            return "cloud:" + id;
        }
    }

    public static final Genus CIRRUS = new Genus("ci", "Cirrus", "Ci", "cirrus: a curl of hair", "high", 5, 13,
            "White, delicate threads, hooks or narrow bands with a silky look: no shading.",
            "Made of ice crystals falling and being stretched by the wind: \"mares' tails\". They often come a day ahead of rain.");
    public static final Genus CIRROCUMULUS = new Genus("cc", "Cirrocumulus", "Cc", "cirrus + cumulus: curl and heap", "high", 5, 13,
            "A thin white sheet of tiny grains or ripples, each narrower than your little finger at arm's length (1°), no shading.",
            "The \"mackerel sky\" (it looks like fish scales). Sailors said: mackerel sky and mares' tails make lofty ships carry low sails.");
    public static final Genus CIRROSTRATUS = new Genus("cs", "Cirrostratus", "Cs", "cirrus + stratus: curl and layer", "high", 5, 13,
            "A thin, milky veil over much of the sky, smooth or a little fibrous; the Sun shines through with sharp shadows.",
            "The cloud that makes halos: its ice crystals bend sunlight into the 22° ring. The Halo Hunter looks for them.");
    public static final Genus ALTOCUMULUS = new Genus("ac", "Altocumulus", "Ac", "altus + cumulus: high heap", "middle", 2, 7,
            "White or grey patches, rolls or rounded masses with shading, each 1° to 5° across (one to three fingers at arm's length).",
            "On a warm, humid summer morning, altocumulus with little towers (castellanus) can mean thunderstorms by afternoon.");
    public static final Genus ALTOSTRATUS = new Genus("as", "Altostratus", "As", "altus + stratus: high layer", "middle", 2, 7,
            "A grey or bluish sheet over the sky; the Sun shows dimly, as through ground glass, with no halo and no shadows.",
            "It often thickens into rain clouds: when the Sun fades to a blur behind it, rain or snow may be a few hours away.");
    public static final Genus NIMBOSTRATUS = new Genus("ns", "Nimbostratus", "Ns", "nimbus + stratus: rain layer", "middle", 0.5, 3,
            "A dark grey layer that hides the Sun completely, blurred by rain or snow falling steadily from it.",
            "The steady-rain cloud: it can be several kilometres thick and rain for hours.");
    public static final Genus STRATOCUMULUS = new Genus("sc", "Stratocumulus", "Sc", "stratus + cumulus: layer and heap", "low", 0.3, 2,
            "Grey or whitish lumps, rolls or patches with dark parts, each wider than 5° (three fingers at arm's length), often with gaps.",
            "The commonest cloud on Earth: great sheets of it lie over the oceans and cool the planet.");
    public static final Genus STRATUS = new Genus("st", "Stratus", "St", "stratus: a layer", "low", 0, 2,
            "A grey, even, featureless layer, low over the land: drizzle, or the Sun's outline seen clearly through it.",
            "Fog that has lifted off the ground is stratus; stratus that comes down to the ground is fog.");
    public static final Genus CUMULUS = new Genus("cu", "Cumulus", "Cu", "cumulus: a heap", "low", 0.5, 2,
            "Separate, puffy clouds with sharp outlines and cauliflower tops, bright white in the Sun, flat and darker underneath.",
            "A fair-weather cumulus a kilometre across holds about 500 tonnes of water: as much as a hundred elephants, floating.");
    public static final Genus CUMULONIMBUS = new Genus("cb", "Cumulonimbus", "Cb", "cumulus + nimbus: heaped rain cloud", "low", 0.5, 2,
            "A huge tower of cloud, dark underneath, its top spread out flat like an anvil: the thunderstorm cloud.",
            "Its top can reach 15 km, higher than the airliners fly. If you hear thunder, go indoors: you're close enough to be struck.");

    public static final List<Genus> ALL = Collections.unmodifiableList(java.util.Arrays.asList(CIRRUS, CIRROCUMULUS, CIRROSTRATUS, ALTOCUMULUS,
            ALTOSTRATUS, NIMBOSTRATUS, STRATOCUMULUS, STRATUS, CUMULUS, CUMULONIMBUS));

    /** The genus for an id ("ci"), or null. */
    public static Genus byId(String id) {
        for (Genus g : ALL) if (g.id.equals(id)) return g;
        return null;
    }

    /** The forecast for here and now: cloud cover by level (%), rain (mm in the hour), instability (CAPE, J/kg), and the 2 m temperature and dew point (°C). */
    public static final class Weather {
        public double low = Double.NaN, mid = Double.NaN, high = Double.NaN, rain = Double.NaN, cape = Double.NaN, tempC = Double.NaN, dewC = Double.NaN;

        /** Where cumulus would start (m above the ground): 125 m for each degree between temperature and dew point (Espy's rule). */
        public double cumulusBaseM() {
            return Double.isNaN(tempC) || Double.isNaN(dewC) ? Double.NaN : 125 * Math.max(0, tempC - dewC);
        }

        boolean known() {
            return !Double.isNaN(low) && !Double.isNaN(mid) && !Double.isNaN(high);
        }
    }

    /** The forecast's hour nearest {@code ms} (within 3 hours) from Open-Meteo's hourly answer, or null. */
    public static Weather weatherFromOpenMeteo(String json, long ms) {
        if (json == null) return null;
        com.brandon.nightsky.remote.JsonTree.Obj h;
        try {
            h = com.brandon.nightsky.remote.JsonTree.object(json).obj("hourly");
        } catch (RuntimeException e) {
            return null;
        }
        if (h == null) return null;
        double[] t = h.nums("time");
        int best = -1;
        long bd = Long.MAX_VALUE;
        for (int i = 0; i < t.length; i++) {
            long d = Math.abs(Math.round(t[i] * 1000) + 30 * 60_000L - ms);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        if (best < 0 || bd > 3 * 3600_000L) return null;
        Weather w = new Weather();
        w.low = at(h.nums("cloud_cover_low"), best);
        w.mid = at(h.nums("cloud_cover_mid"), best);
        w.high = at(h.nums("cloud_cover_high"), best);
        w.rain = at(h.nums("precipitation"), best);
        w.cape = at(h.nums("cape"), best);
        w.tempC = at(h.nums("temperature_2m"), best);
        w.dewC = at(h.nums("dew_point_2m"), best);
        return w;
    }

    private static double at(double[] v, int i) {
        return v != null && i < v.length ? v[i] : Double.NaN;
    }

    /** What the forecast says is overhead, in a line: "The forecast for here now: high cloud 80%, middle 10%, low 0%. Cumulus would start about 1,500 m up." */
    public static String weatherWords(Weather w) {
        if (w == null || !w.known()) return "";
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "The forecast for here now: high cloud %.0f%%, middle %.0f%%, low %.0f%%.", w.high, w.mid, w.low));
        double b = w.cumulusBaseM();
        if (!Double.isNaN(b) && b > 100) sb.append(String.format(Locale.US, " Cumulus would start about %,d m (%,d ft) up.", Math.round(b / 50) * 50, Math.round(b / 0.3048 / 100) * 100));
        if (!Double.isNaN(w.rain) && w.rain >= 0.1) sb.append(String.format(Locale.US, " Rain: %.1f mm this hour.", w.rain));
        return sb.toString();
    }

    /** A kind offered, its points and why. */
    public static final class Guess {
        public final Genus genus;
        public double points;
        public final List<String> why = new ArrayList<String>();

        Guess(Genus g) {
            genus = g;
        }

        void add(double p, String reason) {
            points += p;
            if (reason != null && p > 0.6) why.add(reason);
        }
    }

    /**
     * The kinds in order, best first. {@code halo}: the Halo Hunter's check saw the 22° halo in the same picture.
     * {@code weather} may be null.
     */
    public static List<Guess> guess(CloudLook.Look l, Weather weather, boolean halo) {
        List<Guess> out = new ArrayList<Guess>();
        boolean known = weather != null && weather.known();
        double lo = known ? weather.low / 100 : 0, mi = known ? weather.mid / 100 : 0, hi = known ? weather.high / 100 : 0;
        double rain = weather == null || Double.isNaN(weather.rain) ? 0 : weather.rain;
        double cape = weather == null || Double.isNaN(weather.cape) ? 0 : weather.cape;
        double cover = Double.isNaN(l.cover) ? 0 : l.cover;
        double el = l.elementDeg, peak = l.elementPeak;
        boolean high30 = Double.isNaN(l.centreAltDeg) || l.centreAltDeg >= 30;
        double edges = Double.isNaN(l.edges) ? 0.5 : l.edges;
        boolean sunThin = l.sun == CloudLook.Sun.THIN || l.sun == CloudLook.Sun.CLEAR, sunGlass = l.sun == CloudLook.Sun.GROUND_GLASS,
                sunHidden = l.sun == CloudLook.Sun.HIDDEN;
        String fc = known ? String.format(Locale.US, " (the forecast here: %.0f%% low, %.0f%% middle, %.0f%% high cloud)", weather.low, weather.mid, weather.high) : "";
        for (Genus g : ALL) {
            Guess q = new Guess(g);
            // the forecast's levels: a low cloud hides what's above it
            if (known) {
                if ("high".equals(g.level)) q.add(2.2 * hi - 1.2 * lo - 0.4 * mi, "The forecast has high cloud over you" + fc + ".");
                else if (g == NIMBOSTRATUS) q.add(1.2 * (mi + lo) / 2 + Math.min(2, rain * 2) - 1.5 * (1 - Math.max(mi, lo)), rain > 0.2
                        ? "The forecast has rain falling here now." : "The forecast has thick middle and low cloud" + fc + ".");
                else if ("middle".equals(g.level)) q.add(2.2 * mi - 1.0 * lo, "The forecast has middle-level cloud over you" + fc + ".");
                else q.add(2.2 * lo, "The forecast has low cloud over you" + fc + ".");
            }
            switch (g.id) {
                case "ci":
                    q.add(3.0 * l.fibrous, "Fine streaks running one way: hair-like fibres.");
                    q.add(cover < 0.6 ? 0.8 : -0.5, cover < 0.6 ? "Thin, with blue sky between." : null);
                    q.add(-2.5 * l.shading, null);
                    q.add(-1.2 * (edges - 0.4), edges < 0.35 ? "Soft, smeared edges." : null);
                    q.add(sunThin ? 0.5 : sunHidden ? -2 : 0, null);
                    if (!Double.isNaN(el) && peak > 3) q.add(-0.8, null);
                    break;
                case "cc":
                    if (!Double.isNaN(el) && high30) {
                        if (el < 1.0) q.add(3.0 + Math.min(1, (peak - 2) / 3), String.format(Locale.US, "Tiny grains, about %.1f° across: narrower than 1°.", el));
                        else if (el < 1.5) q.add(1.0, null);
                        else q.add(-1.5, null);
                    } else q.add(-1.0, null);
                    q.add(-2.5 * l.shading, l.shading < 0.25 ? "No shading: thin and white." : null);
                    q.add(-1.0 * l.fibrous, null);
                    q.add(sunHidden ? -2 : 0, null);
                    break;
                case "cs":
                    q.add(halo ? 4.0 : 0, "A halo round the Sun: only ice-crystal veils make them.");
                    q.add(cover > 0.7 ? 1.6 * l.evenness : -0.5, cover > 0.7 && l.evenness > 0.5 ? "A milky veil over most of the sky." : null);
                    q.add(l.sun == CloudLook.Sun.THIN ? 1.5 : sunHidden ? -2.5 : 0, l.sun == CloudLook.Sun.THIN ? "The Sun shines through it, still burnt white." : null);
                    q.add(-2.5 * l.shading, null);
                    q.add(0.6 * l.fibrous, null);
                    break;
                case "ac":
                    if (!Double.isNaN(el) && high30) {
                        if (el >= 1.0 && el <= 5.0) q.add(3.0 + Math.min(1, (peak - 2) / 3), String.format(Locale.US, "Rounded masses about %.0f° across: between 1° and 5°.", el));
                        else q.add(-1.2, null);
                    } else q.add(-0.5, null);
                    q.add(l.shading > 0.15 && l.shading < 0.6 ? 1.0 : -0.5, l.shading > 0.15 && l.shading < 0.6 ? "Shading on the elements." : null);
                    q.add(-1.5 * l.fibrous, null);
                    break;
                case "as":
                    q.add(cover > 0.8 ? 1.8 * l.evenness : -1.5, cover > 0.8 && l.evenness > 0.5 ? "An even grey sheet over the sky." : null);
                    q.add(sunGlass ? 2.5 : l.sun == CloudLook.Sun.THIN ? -0.5 : 0, sunGlass ? "The Sun only a dim blur, as through ground glass." : null);
                    q.add(halo ? -3 : 0, null);
                    q.add(!Double.isNaN(el) && peak > 3 ? -1.0 : 0, null);
                    q.add(l.shading > 0.5 ? -1.0 : 0, null);
                    break;
                case "ns":
                    q.add(cover > 0.92 ? 1.2 * l.evenness + 1.5 * Math.min(1, l.shading * 2) : -2.5,
                            cover > 0.92 ? "Dark grey from edge to edge." : null);
                    q.add(sunHidden ? 1.2 : l.sun == CloudLook.Sun.NOT_IN_VIEW ? 0 : -2, sunHidden ? "The Sun completely hidden." : null);
                    q.add(!Double.isNaN(l.cloudOverSky) ? -1.5 : 0, null);
                    q.add(l.cloudLum > 0.5 ? -1.5 : 0, null);
                    break;
                case "sc":
                    if (!Double.isNaN(el) && high30) {
                        if (el > 5.0) q.add(3.0, String.format(Locale.US, "Big lumps about %.0f° across: wider than 5°.", el));
                        else if (el > 3.5) q.add(1.0, null);
                        else q.add(-1.5, null);
                    }
                    q.add(cover > 0.5 ? 0.8 : -0.5, null);
                    q.add(2.0 * Math.min(1, l.shading * 1.5) - 0.6, l.shading > 0.35 ? "Dark parts among the lighter ones." : null);
                    q.add(-1.5 * l.fibrous, null);
                    break;
                case "st":
                    q.add(cover > 0.92 ? 2.0 * l.evenness : -2.0, cover > 0.92 && l.evenness > 0.6 ? "Even and featureless, edge to edge." : null);
                    q.add(l.shading < 0.3 ? 0.5 : -1.0, null);
                    q.add(!Double.isNaN(el) && peak > 3 ? -1.5 : 0, null);
                    q.add(l.sun == CloudLook.Sun.THIN ? -1 : 0, null);
                    break;
                case "cu":
                    q.add(cover > 0.03 && cover < 0.7 ? 1.2 : -1.2, cover > 0.03 && cover < 0.7 ? "Separate clouds with blue sky between." : null);
                    q.add(3.0 * (edges - 0.45), edges > 0.6 ? "Sharp outlines against the blue." : null);
                    q.add(l.shading > 0.3 ? 1.0 : 0, l.shading > 0.3 ? "Bright tops and darker bases." : null);
                    q.add(!Double.isNaN(l.cloudOverSky) && l.cloudOverSky > 1.5 ? 0.8 : 0, null);
                    q.add(-2.0 * l.fibrous, null);
                    q.add(-1.0 * Math.max(0, l.evenness - 0.6), null);
                    break;
                case "cb":
                    q.add(cape > 1000 ? Math.min(2.5, cape / 1000) : -1.5, cape > 1000 ? String.format(Locale.US, "The air is unstable today (CAPE %.0f J/kg): storm weather.", cape) : null);
                    q.add(rain > 1 ? 1.0 : 0, null);
                    q.add(l.shading > 0.5 ? 1.0 : -0.5, l.shading > 0.5 ? "Very dark parts." : null);
                    q.add(-2.0 * l.fibrous, null);
                    q.add(-0.5, null);
                    break;
                default:
                    break;
            }
            out.add(q);
        }
        Collections.sort(out, new Comparator<Guess>() {
            @Override
            public int compare(Guess a, Guess b) {
                return Double.compare(b.points, a.points);
            }
        });
        return out;
    }

    /** "No clouds", or the picture's sky in a few words: how much cloud. */
    public static String coverWords(CloudLook.Look l) {
        if (Double.isNaN(l.cover)) return "Point the camera at the sky.";
        int okta = (int) Math.round(l.cover * 8);
        if (l.cover < 0.02) return "No clouds in the picture: a clear sky.";
        String[] w = {"a few wisps", "one eighth cloud", "a quarter cloud", "three eighths cloud", "half cloud", "five eighths cloud",
                "three quarters cloud", "seven eighths cloud", "cloud from edge to edge"};
        return String.format(Locale.US, "In the picture: %s (%d oktas, as weather observers count it).", w[Math.max(0, Math.min(8, okta))], okta);
    }

    /** The cyanometer's reading in words, with de Saussure's and Humboldt's for comparison. */
    public static String cyanWords(double degree) {
        if (Double.isNaN(degree)) return "";
        String how = degree < 8 ? "a pale, milky sky" : degree < 16 ? "a soft blue" : degree < 25 ? "a good clear blue" : degree < 35 ? "a deep blue"
                : "a very deep blue, like a mountain sky";
        return String.format(Locale.US, "How blue: about %.0f on de Saussure's cyanometer (0 white to 52): %s. He found about 20 over Geneva in 1789; "
                + "Humboldt found 46 high on Chimborazo in 1802.", degree, how);
    }
}
