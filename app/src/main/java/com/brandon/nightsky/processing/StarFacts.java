package com.brandon.nightsky.processing;

import java.util.Locale;

/**
 * A star's own facts for the Sky tab's cards (3.5), worked out from what the catalogue knows of it (how bright it looks,
 * how far away it is, its colour and its spectral type): what kind of star it is, how hot it is, how wide and how bright
 * next to the Sun, and how far it would reach if it took the Sun's place.
 * <p>
 * The temperature is the catalogue's (from the star's colour), except for the cool giants and supergiants, whose colour
 * makes them look cooler than they are: theirs comes from the spectral type. How bright the star really is comes from
 * how bright it looks and how far away it is, with the light the eye doesn't see added (a bolometric correction, Torres
 * 2010); how wide it is follows from that and its temperature, since a star shines by its surface (L = 4 pi R^2 sigma
 * T^4). Dust between here and the star is left out, so a far star behind dust comes out a little smaller and dimmer than
 * it is.
 */
public final class StarFacts {
    /** The Sun: its temperature (K), its bolometric absolute magnitude on the corrections' scale, its radius in AU. */
    public static final double SUN_K = 5772, SUN_MBOL = 4.73, SUN_AU = 0.00465047;
    /** Luminosity classes, from the spectral type ({@link #lumClass}). */
    public static final int UNKNOWN = 0, SUPERGIANT = 1, BRIGHT_GIANT = 2, GIANT = 3, SUBGIANT = 4, DWARF = 5, SUBDWARF = 6,
            WHITE_DWARF = 7;
    /** No star is known brighter than a few million Suns or wider than about two thousand: past these, say nothing. */
    public static final double MAX_LUM = 3e6, MAX_RADIUS = 2500;

    /** What kind of star ("a red supergiant"), "" if the catalogue can't say. */
    public String kind = "";
    /** Its temperature (K), its brightness and width next to the Sun's, its absolute magnitude; NaN where unknown. */
    public double kelvin = Double.NaN, lumSun = Double.NaN, radiusSun = Double.NaN, absMag = Double.NaN;
    /** Its spectral class (O, B, A, F, G, K, M; 0 if unknown), the subclass (0 to 9.5) and the luminosity class. */
    public char letter;
    public double subclass = Double.NaN;
    public int lumClass = UNKNOWN;

    private StarFacts() {}

    /** The facts of the catalogue's star {@code i}. */
    public static StarFacts of(BrightStars st, int i) {
        return of(st.vmag[i], st.ly[i], st.kelvin[i], st.spect[i]);
    }

    /**
     * The facts of a star {@code vmag} bright, {@code ly} light years away (NaN if unknown), with the catalogue's
     * colour temperature {@code catKelvin} (0 if none) and spectral type {@code spect} ("" if none).
     */
    public static StarFacts of(double vmag, double ly, int catKelvin, String spect) {
        StarFacts f = new StarFacts();
        f.parse(spect == null ? "" : spect.trim());
        boolean far = !Double.isNaN(ly) && ly > 0 && !Double.isNaN(vmag) && vmag < 30;
        if (far) f.absMag = vmag - 5 * Math.log10(ly / 3.26156) + 5;
        // a cool star whose type doesn't say giant or dwarf: how bright it really is does
        if (f.lumClass == UNKNOWN && far && (f.letter == 'G' || f.letter == 'K' || f.letter == 'M')) {
            f.lumClass = f.absMag < -4 ? SUPERGIANT : f.absMag < 2 ? GIANT : DWARF;
        }
        double t = catKelvin > 0 ? catKelvin : Double.NaN;
        double typed = f.typeKelvin();
        // cool giants and supergiants: the type knows their warmth better than their colour does
        boolean coolBig = (f.letter == 'G' || f.letter == 'K' || f.letter == 'M') && f.lumClass >= SUPERGIANT && f.lumClass <= GIANT;
        if (!Double.isNaN(typed) && (coolBig || Double.isNaN(t))) t = typed;
        if (f.lumClass == WHITE_DWARF && Double.isNaN(t)) t = 10000;
        f.kelvin = t;
        if (far && !Double.isNaN(t)) {
            double mbol = f.absMag + bolometric(t);
            f.lumSun = Math.pow(10, -0.4 * (mbol - SUN_MBOL));
            f.radiusSun = Math.sqrt(f.lumSun) * (SUN_K / t) * (SUN_K / t);
            // beyond the biggest and brightest stars known: its distance (or its type) is too uncertain to say
            if (f.lumSun > MAX_LUM || f.radiusSun > MAX_RADIUS) {
                f.lumSun = Double.NaN;
                f.radiusSun = Double.NaN;
            }
        }
        f.kind = f.kindWords();
        return f;
    }

    /**
     * The bolometric correction for a star {@code kelvin} hot (magnitudes: what the eye's V band misses), Flower
     * (1996) as corrected by Torres (2010).
     */
    public static double bolometric(double kelvin) {
        // the fits hold from about 3,000 K (cooler, they run away) to 60,000 K
        double x = Math.log10(Math.max(3000, Math.min(60000, kelvin)));
        double[] c;
        if (x < 3.70) {
            c = new double[]{-0.190537291496456E+05, 0.155144866764412E+05, -0.421278819301717E+04, 0.381476328422343E+03};
        } else if (x < 3.90) {
            c = new double[]{-0.370510203809015E+05, 0.385672629965804E+05, -0.150651486316025E+05, 0.261724637119416E+04,
                    -0.170623810323864E+03};
        } else {
            c = new double[]{-0.118115450538963E+06, 0.137145973583929E+06, -0.636233812100225E+05, 0.147412923562646E+05,
                    -0.170587278406872E+04, 0.788731721804990E+02};
        }
        double s = 0, p = 1;
        for (double k : c) {
            s += k * p;
            p *= x;
        }
        return s;
    }

    // ------------------------------------------------------------------------------------------------
    // the spectral type

    /** Reads "M1-2Ia", "K1.5III", "kA2hA5mA7V", "gK0", "DA2", "sdB5" and the like. */
    void parse(String s) {
        if (s.isEmpty()) return;
        String low = s.toLowerCase(Locale.US);
        if (s.startsWith("D") && s.length() > 1 && "ABOQZCX".indexOf(s.charAt(1)) >= 0) {
            lumClass = WHITE_DWARF;
            return;
        }
        if (low.startsWith("sd")) lumClass = SUBDWARF;
        else if (s.startsWith("g")) lumClass = GIANT;
        else if (s.startsWith("c")) lumClass = SUPERGIANT;
        else if (s.startsWith("d")) lumClass = DWARF;
        // the first class letter followed by a digit (the hydrogen type of a metallic-line star's "kA2hA5mA7V" is close enough)
        int at = -1;
        for (int i = 0; i + 1 < s.length(); i++) {
            if ("OBAFGKM".indexOf(s.charAt(i)) >= 0 && Character.isDigit(s.charAt(i + 1))) {
                at = i;
                break;
            }
        }
        if (at < 0) {
            // carbon and S stars: cool giants
            if (s.startsWith("C") || s.startsWith("S") || s.startsWith("N") || s.startsWith("R")) {
                letter = 'M';
                subclass = 6;
                if (lumClass == UNKNOWN) lumClass = GIANT;
            }
            return;
        }
        letter = s.charAt(at);
        int i = at + 1, j = i;
        while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
        try {
            subclass = Double.parseDouble(s.substring(i, j));
        } catch (NumberFormatException e) {
            subclass = 5;
        }
        // a range of subclasses ("M1-2"): the first is near enough
        if (j < s.length() && (s.charAt(j) == '-' || s.charAt(j) == '/') && j + 1 < s.length() && Character.isDigit(s.charAt(j + 1))) {
            j++;
            while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
        }
        while (j < s.length() && s.charAt(j) == ' ') j++;
        String rest = s.substring(j);
        int c = romanClass(rest);
        // a peculiar star's class may come later ("kA2hA5mA7V"): the first numeral after a digit
        for (int k = 1; c == UNKNOWN && k < rest.length(); k++) {
            if (Character.isDigit(rest.charAt(k - 1))) c = romanClass(rest.substring(k));
        }
        if (c != UNKNOWN) lumClass = c;
    }

    /** The luminosity class at the start of {@code r} ("Iab", "III-IV", "V", "0-Ia"). */
    static int romanClass(String r) {
        if (r.startsWith("0") || r.startsWith("Ia0") || r.startsWith("Ia+")) return SUPERGIANT;
        if (r.startsWith("VI")) return SUBDWARF;
        if (r.startsWith("V")) return DWARF;
        if (r.startsWith("IV")) return SUBGIANT;
        if (r.startsWith("III")) return GIANT;
        if (r.startsWith("II")) return BRIGHT_GIANT;
        if (r.startsWith("I")) return SUPERGIANT;
        return UNKNOWN;
    }

    // temperatures by subclass 0..9: the main sequence (Pecaut & Mamajek 2013), the giants and the supergiants
    private static final double[] DWARF_O = {48000, 47000, 46000, 44900, 42900, 41400, 39500, 36500, 34000, 31500};
    private static final double[] DWARF_B = {31400, 26000, 20600, 17000, 16700, 15700, 14500, 14000, 12500, 10700};
    private static final double[] DWARF_A = {9700, 9300, 8800, 8600, 8250, 8100, 7910, 7760, 7590, 7400};
    private static final double[] DWARF_F = {7220, 7020, 6820, 6750, 6670, 6550, 6350, 6280, 6180, 6050};
    private static final double[] DWARF_G = {5930, 5860, 5770, 5720, 5680, 5660, 5600, 5550, 5480, 5380};
    private static final double[] DWARF_K = {5270, 5170, 5100, 4830, 4600, 4440, 4300, 4100, 3990, 3930};
    private static final double[] DWARF_M = {3850, 3660, 3560, 3430, 3210, 3060, 2810, 2680, 2570, 2380};
    private static final double[] GIANT_G = {5600, 5500, 5400, 5300, 5200, 5100, 5000, 4950, 4900, 4800};
    private static final double[] GIANT_K = {4700, 4500, 4350, 4200, 4050, 3950, 3900, 3870, 3850, 3850};
    private static final double[] GIANT_M = {3850, 3750, 3650, 3550, 3450, 3350, 3250, 3100, 2900, 2800};
    private static final double[] SUPER_G = {5500, 5400, 5300, 5200, 5100, 5000, 4900, 4800, 4700, 4650};
    private static final double[] SUPER_K = {4600, 4450, 4300, 4200, 4100, 4000, 3950, 3900, 3850, 3800};
    private static final double[] SUPER_M = {3790, 3745, 3660, 3605, 3535, 3450, 3350, 3250, 3150, 3050};

    /** The temperature its spectral type gives (K), NaN without one. */
    double typeKelvin() {
        if (letter == 0 || Double.isNaN(subclass)) return Double.NaN;
        boolean big = lumClass >= SUPERGIANT && lumClass <= GIANT;
        boolean superg = lumClass == SUPERGIANT || lumClass == BRIGHT_GIANT;
        double[] row;
        switch (letter) {
            case 'O': row = DWARF_O; break;
            case 'B': row = DWARF_B; break;
            case 'A': row = DWARF_A; break;
            case 'F': row = DWARF_F; break;
            case 'G': row = !big ? DWARF_G : superg ? SUPER_G : GIANT_G; break;
            case 'K': row = !big ? DWARF_K : superg ? SUPER_K : GIANT_K; break;
            default: row = !big ? DWARF_M : superg ? SUPER_M : GIANT_M; break;
        }
        double s = Math.max(0, Math.min(9, subclass));
        int k = (int) Math.floor(s);
        if (k >= 9) return row[9];
        return row[k] + (s - k) * (row[k + 1] - row[k]);
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "red", "orange", "yellow", "yellow-white", "white", "blue-white", "blue". */
    public static String colour(double kelvin) {
        if (Double.isNaN(kelvin)) return "";
        if (kelvin < 3900) return "red";
        if (kelvin < 5300) return "orange";
        if (kelvin < 6000) return "yellow";
        if (kelvin < 7500) return "yellow-white";
        if (kelvin < 10000) return "white";
        if (kelvin < 25000) return "blue-white";
        return "blue";
    }

    String kindWords() {
        String col = colour(kelvin);
        switch (lumClass) {
            case WHITE_DWARF:
                return "a white dwarf, the glowing leftover core of a star that has died";
            case SUPERGIANT:
                return col.isEmpty() ? "a supergiant" : article(col) + " " + col + " supergiant";
            case BRIGHT_GIANT:
                return col.isEmpty() ? "a bright giant" : article(col) + " " + col + " bright giant";
            case GIANT:
                return col.isEmpty() ? "a giant" : article(col) + " " + col + " giant";
            case SUBGIANT:
                return col.isEmpty() ? "a star starting to swell into a giant" : article(col) + " " + col + " star starting to swell into a giant";
            case SUBDWARF:
                return "an old star, smaller and dimmer than most of its colour";
            case DWARF:
                switch (letter) {
                    case 'M':
                        return "a red dwarf, the most common kind of star there is";
                    case 'K':
                        return "an orange dwarf, a little smaller and cooler than the Sun";
                    case 'G':
                        return "a yellow star like the Sun";
                    case 'F':
                        return "a yellow-white star, a bit bigger and hotter than the Sun";
                    case 'A':
                        return "a white star, bigger and hotter than the Sun";
                    case 'B':
                        return "a hot blue-white star, burning through its fuel fast";
                    case 'O':
                        return "one of the hottest, biggest kinds of star there is";
                    default:
                        return col.isEmpty() ? "" : article(col) + " " + col + " star";
                }
            default:
                return col.isEmpty() ? "" : article(col) + " " + col + " star";
        }
    }

    static String article(String word) {
        return word.isEmpty() || "aeiou".indexOf(word.charAt(0)) < 0 ? "a" : "an";
    }

    /** A number to two significant figures, with thousands separated: 534 is "530", 51,234 is "51,000", 1.83 is "1.8". */
    public static String round2(double v) {
        if (v <= 0 || Double.isNaN(v) || Double.isInfinite(v)) return "0";
        double mag = Math.pow(10, Math.floor(Math.log10(v)) - 1);
        double r = Math.round(v / mag) * mag;
        if (r >= 10) return String.format(Locale.US, "%,d", Math.round(r));
        return String.format(Locale.US, "%.1f", r).replace(".0", "");
    }

    /** "about 530 times as wide as the Sun and 51,000 times as bright"; "" without a distance. */
    public String sizeWords() {
        if (Double.isNaN(radiusSun) || Double.isNaN(lumSun)) return "";
        String w, b;
        if (radiusSun >= 1.5) w = "about " + round2(radiusSun) + " times as wide as the Sun";
        else if (radiusSun >= 0.87) w = "about the Sun's size";
        else w = String.format(Locale.US, "smaller than the Sun (about %d%% as wide)", Math.max(1, Math.round(radiusSun * 100)));
        if (lumSun >= 1.5) b = round2(lumSun) + " times as bright";
        else if (lumSun >= 0.7) b = "about as bright";
        else if (lumSun >= 0.1) b = Math.round(lumSun * 100) + "% as bright";
        else b = "less than a tenth as bright";
        return w + " and " + b;
    }

    /** If it took the Sun's place: "it would swallow Mars"; "it would look 23 times as wide as the Sun does"; "" if small. */
    public String reachWords() {
        if (Double.isNaN(radiusSun)) return "";
        double au = radiusSun * SUN_AU;
        String[][] orbits = {{"9.54", "Saturn"}, {"5.2", "Jupiter"}, {"2.2", "the asteroid belt, past Mars"}, {"1.524", "Mars"},
                {"1.0", "the Earth"}, {"0.723", "Venus"}, {"0.387", "Mercury"}};
        for (String[] o : orbits) {
            if (au < Double.parseDouble(o[0])) continue;
            if (o[1].startsWith("the asteroid")) return "If it took the Sun's place, it would reach out into " + o[1] + ".";
            return "If it took the Sun's place, it would swallow " + o[1] + ".";
        }
        if (radiusSun >= 3) {
            return "If it took the Sun's place, it would look " + round2(radiusSun) + " times as wide as the Sun does in our sky.";
        }
        return "";
    }

    /** "Its surface is about 6,300 °F (the Sun's: 9,900 °F)."; "" if its temperature is unknown. */
    public String heatWords() {
        if (Double.isNaN(kelvin)) return "";
        return "Its surface is about " + round2(fahrenheit(kelvin)) + " °F (the Sun's: " + round2(fahrenheit(SUN_K)) + " °F).";
    }

    public static double fahrenheit(double kelvin) {
        return (kelvin - 273.15) * 1.8 + 32;
    }

    /**
     * The same without what kind of star it is, for a card that says that already: "About 530 times as wide as the Sun
     * and 50,000 times as bright. If it took the Sun's place, ... Its surface is about 6,300 °F (the Sun's: 9,900 °F)."
     * (A kind's own words after its comma come first: "The most common kind of star there is.")
     */
    public String details() {
        StringBuilder b = new StringBuilder();
        int comma = kind.indexOf(", ");
        if (comma > 0) b.append(Character.toUpperCase(kind.charAt(comma + 2))).append(kind.substring(comma + 3)).append('.');
        String size = sizeWords();
        if (!size.isEmpty()) b.append(b.length() == 0 ? "" : " ").append(Character.toUpperCase(size.charAt(0))).append(size.substring(1)).append('.');
        String reach = reachWords(), heat = heatWords();
        if (!reach.isEmpty()) b.append(b.length() == 0 ? "" : " ").append(reach);
        if (!heat.isEmpty()) b.append(b.length() == 0 ? "" : " ").append(heat);
        return b.toString();
    }

    /** What kind of star, up to its comma ("a red dwarf"), "" if unknown. */
    public String kindShort() {
        int comma = kind.indexOf(", ");
        return comma > 0 ? kind.substring(0, comma) : kind;
    }

    /** All of it for a card: what it is and how big and bright, how far it would reach, how hot. */
    public String line() {
        StringBuilder b = new StringBuilder();
        String size = sizeWords();
        if (!kind.isEmpty()) b.append(Character.toUpperCase(kind.charAt(0))).append(kind.substring(1));
        if (!size.isEmpty()) b.append(b.length() == 0 ? Character.toUpperCase(size.charAt(0)) + size.substring(1) : ", " + size);
        if (b.length() > 0) b.append('.');
        String reach = reachWords(), heat = heatWords();
        if (!reach.isEmpty()) b.append(b.length() == 0 ? "" : " ").append(reach);
        if (!heat.isEmpty()) b.append(b.length() == 0 ? "" : " ").append(heat);
        return b.toString();
    }
}
