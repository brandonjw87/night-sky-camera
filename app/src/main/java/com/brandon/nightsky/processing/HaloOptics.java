package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where the sky's halos and rainbows are for where the Sun is (3.7, the Halo & Rainbow Hunter). Each is sunlight bent
 * through ice or water at an angle fixed by the shape and the refractive index, so each has its place:
 * <ul>
 * <li><b>The 22° halo:</b> light through two sides of a six-sided ice crystal at 60° to each other (a 60° prism),
 * which can't turn it by less than {@link #HALO22} degrees (the least deviation, with ice's index 1.31): so the sky
 * just inside the ring is darker and its inner edge is red. Cirrostratus clouds, thin veils of ice high up, make it,
 * on about one day in three.</li>
 * <li><b>The sundogs</b> (parhelia): the same 60° prisms, but flat plate crystals that fall face-down like leaves, so
 * only the light at the Sun's own height gets through, and two bright spots appear either side of the Sun. As the Sun
 * climbs, the light crosses the crystals at a slant, which bends it more (Bravais's index, {@code sqrt(n^2 -
 * sin^2 h) / cos h}), so the sundogs move out from the halo: 22° at sunrise, 23° at a 20° Sun, 26° at 34°, and none
 * at all above 60.75°.</li>
 * <li><b>The circumzenithal arc:</b> the same plates, light in at their flat top and out of a side (a 90° prism): an
 * upside-down rainbow round the point overhead, only when the Sun is lower than 32.2° (above that the light can't
 * get out of the side), at its brightest around 22°.</li>
 * <li><b>The circumhorizontal arc:</b> in at a side, out at the bottom: a band of colour low in the sky, only when
 * the Sun is higher than 57.8° (from the US in summer, around noon).</li>
 * <li><b>The 46° halo:</b> the 90° prisms of columns, fainter and rarer.</li>
 * <li><b>The parhelic circle:</b> light reflected off the crystals' upright faces: a white line round the whole sky
 * at the Sun's height.</li>
 * <li><b>Rainbows</b> round the antisolar point (the shadow of your head): light into raindrops, reflected once inside
 * (the main bow, 42°, red outside) or twice (the second bow, 51°, red inside, Alexander's dark band between them),
 * from Descartes's sums of 1637 with water's index. Only while the Sun is lower than 42° (or the bow is under the
 * horizon), with the Sun behind you and rain in front.</li>
 * </ul>
 * Directions are east-north-up unit vectors; heights and azimuths in degrees (azimuth from north through east).
 */
public final class HaloOptics {
    private HaloOptics() {}

    static final double DEG = Math.PI / 180;
    /** Ice's refractive index (yellow light), and at the red and blue ends; water's at the red and violet ends. */
    public static final double ICE = 1.31, ICE_RED = 1.306, ICE_BLUE = 1.317, WATER = 1.333, WATER_RED = 1.3311, WATER_VIOLET = 1.3435;
    /** The 22° and 46° halos' radii: the least deviation through ice prisms of 60° and 90°. */
    public static final double HALO22 = minDeviation(60, ICE), HALO46 = minDeviation(90, ICE);
    /** The Sun's height above which there are no sundogs, below which the circumzenithal arc forms, above which the circumhorizontal does. */
    public static final double SUNDOG_LIMIT = sundogLimit(ICE), CZA_LIMIT = Math.acos(Math.sqrt(ICE * ICE - 1)) / DEG,
            CHA_LIMIT = Math.asin(Math.sqrt(ICE * ICE - 1)) / DEG;
    /** The rainbows' radii round the antisolar point (degrees), yellow light. */
    public static final double BOW1 = rainbow(1, WATER), BOW2 = rainbow(2, WATER);

    /** The least deviation (degrees) of light through a prism of angle {@code prismDeg} with index {@code n}; NaN if none gets through. */
    public static double minDeviation(double prismDeg, double n) {
        double s = n * Math.sin(prismDeg * DEG / 2);
        if (!(s < 1)) return Double.NaN;
        return 2 * Math.asin(s) / DEG - prismDeg;
    }

    /** Bravais's index: the index a prism seems to have for light crossing it at a slant of {@code hDeg} to its base. */
    public static double bravais(double n, double hDeg) {
        double s = Math.sin(hDeg * DEG), c = Math.cos(hDeg * DEG);
        return Math.sqrt(n * n - s * s) / c;
    }

    static double sundogLimit(double n) {
        // the slant at which Bravais's index reaches 2 (sin 30° times it reaches 1)
        return Math.asin(Math.sqrt((4 - n * n) / 3)) / DEG;
    }

    /** How far round from the Sun the sundogs are, in azimuth (degrees), at a Sun height; NaN above {@link #SUNDOG_LIMIT}. */
    public static double sundogAzimuth(double sunAltDeg, double n) {
        if (sunAltDeg >= sundogLimit(n) || sunAltDeg <= -5) return Double.NaN;
        return minDeviation(60, bravais(n, Math.max(0, sunAltDeg)));
    }

    /** How far the sundogs are from the Sun (degrees, along the sky). */
    public static double sundogDistance(double sunAltDeg, double n) {
        double da = sundogAzimuth(sunAltDeg, n);
        if (Double.isNaN(da)) return Double.NaN;
        double h = Math.max(0, sunAltDeg) * DEG;
        double c = Math.sin(h) * Math.sin(h) + Math.cos(h) * Math.cos(h) * Math.cos(da * DEG);
        return Math.acos(Math.max(-1, Math.min(1, c))) / DEG;
    }

    /** The circumzenithal arc's height (degrees); NaN when the Sun is above {@link #CZA_LIMIT} or down. */
    public static double czaAltitude(double sunAltDeg, double n) {
        if (sunAltDeg <= 0) return Double.NaN;
        double c = Math.cos(sunAltDeg * DEG), k = n * n - c * c;
        if (!(k > 0 && k < 1)) return Double.NaN;
        return Math.asin(Math.sqrt(k)) / DEG;
    }

    /** The circumhorizontal arc's height (degrees); NaN when the Sun is below {@link #CHA_LIMIT}. */
    public static double chaAltitude(double sunAltDeg, double n) {
        double s = Math.sin(sunAltDeg * DEG), k = 1 - n * n + s * s;
        if (!(k > 0)) return Double.NaN;
        return Math.asin(Math.sqrt(k)) / DEG;
    }

    /**
     * A rainbow's radius round the antisolar point (degrees): {@code k} reflections inside the drop (1 the main bow, 2
     * the second), at index {@code n}. Descartes: the drop turns light least at the incidence where cos^2 i =
     * (n^2 - 1) / (k (k + 2)), and the light piles up there.
     */
    public static double rainbow(int k, double n) {
        double c2 = (n * n - 1) / (k * (k + 2));
        double i = Math.acos(Math.sqrt(c2)), r = Math.asin(Math.sin(i) / n);
        double dev = 2 * (i - r) + k * (Math.PI - 2 * r);
        double rad = Math.abs(Math.PI - (dev % (2 * Math.PI)));
        return rad / DEG;
    }

    // ------------------------------------------------------------------------------------------------
    // the features

    /** One feature for this Sun. */
    public static final class Feature {
        public final String id, name;
        /** It can form now (the Sun's height allows it, and some of it is above the horizon). */
        public boolean possible;
        /** Why not, or what to look for ("Sun too high: below 32° only"). */
        public String note = "";
        /** Its line on the sky (east-north-up), closed for a ring; or its spot for a point. */
        public final List<double[]> curve = new ArrayList<double[]>();
        public boolean ring;
        public double[] spot;
        /** Its size: a ring's radius, a point's distance from the Sun (degrees). */
        public double radius = Double.NaN;
        /** Points for the Sky Hunt card when caught. */
        public int points;

        Feature(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** Every feature for the Sun in {@code sun} (east-north-up), its lines every few degrees. */
    public static List<Feature> features(double[] sun) {
        List<Feature> out = new ArrayList<Feature>();
        double h = Math.asin(Math.max(-1, Math.min(1, sun[2]))) / DEG;
        double az = Math.atan2(sun[0], sun[1]) / DEG;
        double[] anti = {-sun[0], -sun[1], -sun[2]};

        Feature f22 = new Feature("halo22", "22° halo");
        f22.ring = true;
        f22.radius = HALO22;
        circle(sun, HALO22 + 0.4, 3, f22.curve);
        f22.possible = h > -1;
        f22.note = "A ring round the Sun in thin high cloud, red on its inside edge.";
        out.add(f22);

        double dAz = sundogAzimuth(h, ICE);
        for (int side = -1; side <= 1; side += 2) {
            Feature sd = new Feature(side < 0 ? "sundog-left" : "sundog-right", side < 0 ? "left sundog" : "right sundog");
            if (!Double.isNaN(dAz)) {
                sd.spot = enu(h, az + side * dAz);
                sd.radius = sundogDistance(h, ICE);
                sd.possible = true;
                // a short stretch of the parhelic circle through it
                for (int k = -3; k <= 3; k++) sd.curve.add(enu(h, az + side * (dAz + k * 0.7)));
                sd.note = String.format(Locale.US, "A bright spot %.0f° from the Sun at its height, red towards the Sun.", sd.radius);
            } else {
                sd.note = h >= SUNDOG_LIMIT ? String.format(Locale.US, "None with the Sun above %.0f°.", SUNDOG_LIMIT) : "The Sun is down.";
            }
            out.add(sd);
        }

        Feature cza = new Feature("cza", "circumzenithal arc");
        double e = czaAltitude(h, ICE);
        if (!Double.isNaN(e)) {
            cza.possible = true;
            for (double d = -45; d <= 45.01; d += 3) cza.curve.add(enu(e, az + d));
            cza.spot = enu(e, az);
            cza.radius = e - h;
            cza.note = String.format(Locale.US, "An upside-down rainbow %.0f° up, near the top of the sky above the Sun.", e);
        } else {
            cza.note = h > 0 ? String.format(Locale.US, "Only when the Sun is lower than %.0f°.", CZA_LIMIT) : "The Sun is down.";
        }
        out.add(cza);

        Feature f46 = new Feature("halo46", "46° halo");
        f46.ring = true;
        f46.radius = HALO46;
        circle(sun, HALO46 + 0.6, 3, f46.curve);
        f46.possible = h > -1;
        f46.note = "A bigger, fainter ring, twice as far out. Rare.";
        out.add(f46);

        Feature cha = new Feature("cha", "circumhorizontal arc");
        double e2 = chaAltitude(h, ICE);
        if (!Double.isNaN(e2)) {
            cha.possible = true;
            for (double d = -60; d <= 60.01; d += 3) cha.curve.add(enu(e2, az + d));
            cha.spot = enu(e2, az);
            cha.radius = h - e2;
            cha.note = String.format(Locale.US, "A band of colour %.0f° up, under the Sun.", e2);
        } else {
            cha.note = String.format(Locale.US, "Only when the Sun is higher than %.0f° (summer, around noon).", CHA_LIMIT);
        }
        out.add(cha);

        Feature pc = new Feature("parhelic", "parhelic circle");
        for (double d = 0; d <= 360.01; d += 3) pc.curve.add(enu(h, az + d));
        pc.ring = true;
        pc.possible = h > -1;
        pc.note = "A white line round the whole sky at the Sun's height.";
        out.add(pc);

        double top1 = BOW1 - h, top2 = BOW2 - h;
        Feature b1 = new Feature("rainbow", "rainbow");
        b1.ring = true;
        b1.radius = BOW1;
        circle(anti, BOW1, 3, b1.curve);
        b1.possible = top1 > 0;
        b1.note = top1 > 0 ? String.format(Locale.US, "With rain in front of you and the Sun behind: its top %.0f° up.", top1)
                : String.format(Locale.US, "Not now: the Sun is higher than %.0f°, so the bow is under the horizon.", BOW1);
        out.add(b1);
        Feature b2 = new Feature("rainbow2", "second rainbow");
        b2.ring = true;
        b2.radius = BOW2;
        circle(anti, BOW2, 3, b2.curve);
        b2.possible = top2 > 0;
        b2.note = top2 > 0 ? "Outside the main bow, fainter, its colours the other way round." : "Not now: the Sun is too high.";
        out.add(b2);

        int[] pts = {50, 50, 50, 80, 120, 120, 60, 40, 80};
        for (int k = 0; k < out.size() && k < pts.length; k++) out.get(k).points = pts[k];
        return out;
    }

    /** A direction from a height and an azimuth (degrees). */
    public static double[] enu(double altDeg, double azDeg) {
        double a = altDeg * DEG, z = azDeg * DEG;
        return new double[]{Math.cos(a) * Math.sin(z), Math.cos(a) * Math.cos(z), Math.sin(a)};
    }

    /** Points round a circle of radius {@code radDeg} about {@code c}, every {@code stepDeg} of the way round. */
    public static void circle(double[] c, double radDeg, double stepDeg, List<double[]> out) {
        double[] u = perp(c), w = cross(c, u);
        double cr = Math.cos(radDeg * DEG), sr = Math.sin(radDeg * DEG);
        for (double a = 0; a <= 360.001; a += stepDeg) {
            double ca = Math.cos(a * DEG), sa = Math.sin(a * DEG);
            out.add(new double[]{c[0] * cr + (u[0] * ca + w[0] * sa) * sr, c[1] * cr + (u[1] * ca + w[1] * sa) * sr,
                    c[2] * cr + (u[2] * ca + w[2] * sa) * sr});
        }
    }

    /** A unit vector square to {@code c}, as near the zenith's way as it can be. */
    static double[] perp(double[] c) {
        double[] up = {0, 0, 1};
        double d = c[2];
        double[] u = {up[0] - d * c[0], up[1] - d * c[1], up[2] - d * c[2]};
        double n = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        if (n < 1e-6) {
            u = new double[]{0, 1, 0};
            d = c[1];
            u = new double[]{-d * c[0], 1 - d * c[1], -d * c[2]};
            n = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        }
        return new double[]{u[0] / n, u[1] / n, u[2] / n};
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** The angle between two directions (degrees). */
    public static double angle(double[] a, double[] b) {
        return Astro.sep(a, b) / DEG;
    }

    /** What can form with the Sun this high, in a few words, for the Day tab. */
    public static String outlook(double sunAltDeg) {
        if (sunAltDeg <= -1) return "The Sun is down: halos and rainbows need sunlight (or a bright Moon, for a Moon halo).";
        StringBuilder sb = new StringBuilder();
        double sd = sundogDistance(sunAltDeg, ICE);
        sb.append(String.format(Locale.US, "With the Sun %.0f° up: the 22° halo", Math.max(0, sunAltDeg)));
        if (!Double.isNaN(sd)) sb.append(String.format(Locale.US, ", sundogs %.0f° either side of the Sun", sd));
        double e = czaAltitude(sunAltDeg, ICE);
        if (!Double.isNaN(e)) sb.append(String.format(Locale.US, ", the circumzenithal arc %.0f° up", e));
        double e2 = chaAltitude(sunAltDeg, ICE);
        if (!Double.isNaN(e2)) sb.append(String.format(Locale.US, ", the circumhorizontal arc %.0f° up", e2));
        sb.append(" in thin high cloud");
        double top = BOW1 - sunAltDeg;
        if (top > 0) sb.append(String.format(Locale.US, "; a rainbow opposite the Sun if it rains (its top %.0f° up)", top));
        else sb.append("; no rainbows until the Sun is lower than 42°");
        sb.append('.');
        return sb.toString();
    }
}
