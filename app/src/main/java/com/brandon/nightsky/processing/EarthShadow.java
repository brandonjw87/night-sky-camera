package com.brandon.nightsky.processing;

import java.util.Locale;
import java.util.TimeZone;

/**
 * The Earth's shadow and the Belt of Venus (3.9: the Day tab, the Sky tab and the camera). After sunset the air above
 * the horizon opposite the Sun is in the shadow of the whole Earth: a dark blue-grey band along that horizon (the
 * "dark segment"). Above it is a pink band, the Belt of Venus (the antitwilight arch): air still in sunlight, lit by
 * light that has skimmed the Earth through so much air that only its red is left, scattered back toward you and mixed
 * with the blue sky. Before sunrise it all happens the other way round in the west, the shadow sinking to the horizon
 * as the Sun comes up.
 * <p>
 * The geometry (the 3.9 research's, R = 6371 km): with the Sun δ below the horizon the shadow's top over you is
 * R(sec δ − 1) up: 1.0 km at 1°, 3.9 km at 2°, 8.7 km at 3°, 35 km at 6°. Sunlight skimming the lowest few kilometres
 * of air is used up on the way, so the working shadow is Hs = 3 km higher. Opposite the Sun the shadow's top climbs at
 * the angle δ, so far away its edge heads for the point opposite the Sun, δ above the horizon; nearer air lifts it, and
 * the edge you see is where your line of sight comes out of the shadow Z = 20 km up: t = tan δ,
 * h = (R + Hs)/cos δ − R, x = R(−t + √(t² + 2(Z − h)/R)), edge = atan(t + h/x). That puts it 0.4° up at the moment
 * the Sun's centre touches the horizon, 1.6° with the Sun 1° down, 3.6° at 2°, 5.3° at 2.5° and 8° at 3°; then it
 * races up and dissolves into the darkening sky by about 4°. The American Meteorological Society's glossary has the
 * dark segment showing with the Sun between about 0.5° and 7° down, its edge sharpest at about 2° down, and the Belt
 * 3° to 6° thick over the point opposite the Sun; it's pink until about 3° down and then loses its red (EPOD, 2024).
 * Both stretch along half the horizon, highest opposite the Sun and coming down to the horizon 90° to either side.
 */
public final class EarthShadow {
    private EarthShadow() {}

    /** The Earth's mean radius (km). */
    public static final double R_KM = 6371;
    /** Sunlight skimming the lowest few kilometres of air is used up: the working shadow is this much higher (km, the research's Hs). */
    public static final double SCREEN_KM = 3;
    /** The edge you see is where your line of sight comes out of the shadow this high (km, the research's Z). */
    public static final double EDGE_KM = 20;
    /** It's there from sunset (the Sun's centre 0.833° down) until the Sun is 6° down (degrees below the horizon). */
    public static final double FROM_DEG = -DayGuide.RISE_DEG, TO_DEG = 6;
    /** Sharpest with the Sun about 2° down (the AMS glossary): the best moment. */
    public static final double BEST_DEG = 2;
    /** Its best stretch: from the Sun 1° down until 3° down, when the Belt loses its pink (degrees). */
    public static final double LOW_DEG = 1, PINK_DEG = 3;
    /** The Belt's thickness over the point opposite the Sun (degrees): 3° as it appears, 6° as it rises (the AMS's 3° to 6°). */
    public static final double BELT_MIN_DEG = 3, BELT_MAX_DEG = 6;
    /** Above this the edge has raced up and dissolved into the darkening sky (degrees): no band to draw. */
    public static final double MAX_EDGE_DEG = 15;
    /** The bands stretch this far either side of the point opposite the Sun (degrees): half the horizon. */
    public static final double HALF_SPAN_DEG = 90;

    /** The shadow's top over you (km) with the Sun {@code depDeg} below the horizon: R(sec δ − 1). */
    public static double heightKm(double depDeg) {
        double d = Math.toRadians(Math.max(0, depDeg));
        return R_KM * (1 / Math.cos(d) - 1);
    }

    /**
     * The shadow's edge over the point opposite the Sun (degrees above the horizon) with the Sun {@code depDeg} below the
     * horizon; NaN once it has dissolved (the working shadow over you higher than {@link #EDGE_KM}, about 4.2° down).
     */
    public static double edgeDeg(double depDeg) {
        double d = Math.toRadians(Math.max(0, depDeg)), t = Math.tan(d);
        double h = (R_KM + SCREEN_KM) / Math.cos(d) - R_KM;
        if (h >= EDGE_KM) return Double.NaN;
        double x = R_KM * (-t + Math.sqrt(t * t + 2 * (EDGE_KM - h) / R_KM));
        return Math.toDegrees(Math.atan(t + h / x));
    }

    /** The Belt of Venus's thickness over the point opposite the Sun (degrees) with the Sun {@code depDeg} down. */
    public static double beltDeg(double depDeg) {
        return Math.max(BELT_MIN_DEG, Math.min(BELT_MAX_DEG, BELT_MIN_DEG + Math.max(0, depDeg)));
    }

    /**
     * How high (degrees) an edge {@code topDeg} up opposite the Sun is {@code offsetDeg} round the horizon from there:
     * an arch (like a tilted plane's horizon line), down to the horizon 90° either side.
     */
    public static double archDeg(double topDeg, double offsetDeg) {
        double c = Math.cos(Math.toRadians(offsetDeg));
        if (c <= 0) return 0;
        return Math.toDegrees(Math.atan(Math.tan(Math.toRadians(topDeg)) * c));
    }

    /** How it looks: not there; a thin band just after sunset (or just before sunrise); at its best; fading, high and dim. */
    public enum Stage { NONE, LOW, BEST, FADING }

    /** The shadow and the Belt at one moment, and the window to see them (now, or the next one). Angles in degrees. */
    public static final class View {
        public long ms;
        /** The Sun now: height, azimuth, and how far it is below the horizon (positive when down). */
        public double sunAlt, sunAz, depression;
        /** In the window now: from sunset until the Sun is 6° down, or from 6° down until sunrise. */
        public boolean visible;
        /** The window (now, or the next one) is after sunset; false: before sunrise. */
        public boolean evening;
        public Stage stage = Stage.NONE;
        /** The point opposite the Sun now (azimuth, height); the bands reach round from {@code azFrom} to {@code azTo}, clockwise. */
        public double az, alt, azFrom, azTo;
        /** Over the point opposite the Sun: the shadow from the horizon up to {@code shadowTop}, the Belt from {@code beltLow} to {@code beltHigh}; NaN with no band. */
        public double shadowTop = Double.NaN, beltLow = Double.NaN, beltHigh = Double.NaN;
        /** The window, now or next (Unix ms; 0 where it doesn't happen), and its best moment (the Sun 2° down). */
        public long fromMs, bestMs, toMs;
        /** Where to face at the best moment (azimuth): opposite the Sun then. */
        public double faceAz;

        /** At azimuth {@code azDeg}: {the shadow's top, the Belt's top} in degrees above the horizon, or null where there's no band. */
        public double[] bandAt(double azDeg) {
            if (Double.isNaN(shadowTop)) return null;
            double off = MoonGeo.norm180(azDeg - az);
            if (Math.abs(off) >= HALF_SPAN_DEG) return null;
            return new double[]{archDeg(shadowTop, off), archDeg(beltHigh, off)};
        }
    }

    /** The shadow and the Belt at {@code ms} from a place, and the window to look for them. */
    public static View at(double latDeg, double lonDeg, long ms) {
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        View v = new View();
        v.ms = ms;
        double[] s = Astro.sunEnu(ms, lat, lon);
        v.sunAlt = Astro.altitude(s) / Astro.DEG;
        v.sunAz = Astro.azimuth(s) / Astro.DEG;
        v.depression = -v.sunAlt;
        v.az = MoonGeo.norm360(v.sunAz + 180);
        v.alt = v.depression;
        v.azFrom = MoonGeo.norm360(v.az - HALF_SPAN_DEG);
        v.azTo = MoonGeo.norm360(v.az + HALF_SPAN_DEG);
        v.visible = v.depression >= FROM_DEG && v.depression <= TO_DEG;
        long h = 3600_000L;
        if (v.visible) {
            v.evening = Tonight.sunAlt(ms + 60_000L, lat, lon) < v.sunAlt;
            v.stage = v.depression < LOW_DEG ? Stage.LOW : v.depression <= PINK_DEG ? Stage.BEST : Stage.FADING;
            double top = edgeDeg(v.depression);
            if (!Double.isNaN(top) && top <= MAX_EDGE_DEG) {
                v.shadowTop = top;
                v.beltLow = top;
                v.beltHigh = top + beltDeg(v.depression);
            }
            boolean up = !v.evening;
            // the window's ends: sunset and the Sun 6° down (the other way round in the morning)
            v.fromMs = Tonight.crossing(ms, -3 * h, v.evening ? -FROM_DEG : -TO_DEG, lat, lon, up, true);
            v.toMs = Tonight.crossing(ms, 3 * h, v.evening ? -TO_DEG : -FROM_DEG, lat, lon, up, true);
            v.bestMs = Tonight.crossing(v.fromMs > 0 ? v.fromMs : ms - 3 * h, 4 * h, -BEST_DEG, lat, lon, up, true);
            v.faceAz = v.az;
            return v;
        }
        // the next window: this evening's, or the next morning's if that comes first
        long set = Tonight.crossing(ms, 26 * h, -FROM_DEG, lat, lon, false, true);
        long dawn = Tonight.crossing(ms, 26 * h, -TO_DEG, lat, lon, true, true);
        v.evening = set > 0 && (dawn == 0 || set < dawn);
        if (v.evening) {
            v.fromMs = set;
            v.bestMs = Tonight.crossing(set, 3 * h, -BEST_DEG, lat, lon, false, true);
            v.toMs = Tonight.crossing(set, 4 * h, -TO_DEG, lat, lon, false, true);
        } else if (dawn > 0) {
            v.fromMs = dawn;
            v.bestMs = Tonight.crossing(dawn, 3 * h, -BEST_DEG, lat, lon, true, true);
            v.toMs = Tonight.crossing(dawn, 3 * h, -FROM_DEG, lat, lon, true, true);
        }
        long then = v.bestMs > 0 ? v.bestMs : v.fromMs;
        v.faceAz = then > 0 ? MoonGeo.norm360(Astro.azimuth(Astro.sunEnu(then, lat, lon)) / Astro.DEG + 180) : v.az;
        return v;
    }

    /** The shadow in words for the Day tab: where to look and what you'll see, or when to look. */
    public static String words(View v, TimeZone tz) {
        if (v.visible && !Double.isNaN(v.shadowTop)) {
            String way = DayGuide.way(v.az);
            String high = String.format(Locale.US, "%d°", Math.max(1, Math.round(v.shadowTop)));
            if (v.evening) {
                String s = "Turn round and face " + way + ": the dark band along the horizon, " + high + " high, is the shadow of the whole Earth. "
                        + "The pink above it is the Belt of Venus.";
                if (v.stage == Stage.FADING) return s + " It's fading now as the sky darkens.";
                return s + (v.toMs > 0 ? " Watch it climb as the Sun sinks, until it fades at about " + Tonight.clock(v.toMs, tz) + "." : "");
            }
            return "Face " + way + ", away from where the Sun will rise: the dark band along the horizon, " + high + " high, is the shadow of the "
                    + "whole Earth, sinking as sunrise comes. The pink above it is the Belt of Venus."
                    + (v.toMs > 0 ? " It reaches the horizon at sunrise, " + Tonight.clock(v.toMs, tz) + "." : "");
        }
        if (v.visible) {
            String way = DayGuide.way(v.az);
            if (v.evening) return "Look " + way + ": the Earth's shadow has risen high and is fading into the night sky.";
            return "Look " + way + ": the Earth's shadow fills that side of the sky. As dawn comes it sinks into a dark band along the horizon, "
                    + "with the pink Belt of Venus above it" + (v.bestMs > 0 ? ": best at about " + Tonight.clock(v.bestMs, tz) : "") + ".";
        }
        if (v.fromMs == 0) return "No Earth's shadow to look for today: the Sun doesn't set and rise here just now.";
        String way = DayGuide.way(v.faceAz);
        String when = v.bestMs > 0 ? " Best at about " + Tonight.clock(v.bestMs, tz) + "." : "";
        if (v.evening) {
            return "After sunset, turn round and face " + way + ": the shadow of the whole Earth rises as a dark band along the horizon, "
                    + "with the pink Belt of Venus above it." + when;
        }
        return "Before sunrise, face " + way + ": the shadow of the whole Earth is a dark band along the horizon, sinking as the Sun comes up, "
                + "with the pink Belt of Venus above it." + when;
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    /** The shadow shows when the sky below its edge is this much darker (luminance) and bluer (blue over red) than the Belt's. */
    public static final double SHADOW_DARKER = 0.10, SHADOW_BLUER = 0.10;
    /** The Belt shows when its red over blue is this much more than the sky's higher up. */
    public static final double BELT_PINKER = 0.25;
    /** The bands are looked for within this many degrees round the horizon of the point opposite the Sun, where they're tallest. */
    public static final double LOOK_HALF_DEG = 60;
    /** The sky higher up: from 1° over the Belt's top, this many degrees of it. */
    public static final double ABOVE_DEG = 8;
    /** The fewest pixels each band needs. */
    public static final int MIN_PIXELS = 40;

    /** What a picture of the sky opposite the Sun shows of the two bands. */
    public static final class Look {
        /** The dark band: darker and bluer below the predicted edge than in the Belt just above. */
        public boolean shadow;
        /** The Belt: pinker (red over blue) than the sky higher up. */
        public boolean belt;
        /** How much: the shadow's luminance under the Belt's (0.3: 30% darker), its blue over red against the Belt's, the Belt's red over blue against the sky above. */
        public double darker = Double.NaN, bluer = Double.NaN, pinker = Double.NaN;
        /** Pixels measured in the shadow, the Belt and the sky above. */
        public int nShadow, nBelt, nAbove;
        /** The Sun's depression and the predicted edge and Belt top over the point opposite the Sun (degrees). */
        public double depression = Double.NaN, edgeDeg = Double.NaN, beltDeg = Double.NaN;
        /** Why a band couldn't be looked for ("" when both were). */
        public String why = "";
    }

    /**
     * Looks for the two bands in a camera picture ({@code argb}, sRGB, {@code w} by {@code h}) whose pixels {@code sky}
     * maps to east-north-up directions, with the Sun at {@code sunEnu}: below the predicted edge the sky should be darker
     * and bluer than in the Belt just above it, and the Belt pinker than the sky higher up. {@code groundDeg}: the
     * horizon's height in that direction (trees, roofs; NaN for a flat one), below which nothing is measured.
     */
    public static Look look(int[] argb, int w, int h, HaloFinder.Sky sky, double[] sunEnu, double groundDeg) {
        Look k = new Look();
        double dep = -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, sunEnu[2]))));
        k.depression = dep;
        if (dep < 0.5) {
            k.why = "The Sun is up: the Earth's shadow shows only after sunset or before sunrise.";
            return k;
        }
        double top = edgeDeg(dep);
        if (dep > TO_DEG || Double.isNaN(top) || top > MAX_EDGE_DEG) {
            k.why = "The shadow has risen high and faded into the night sky.";
            return k;
        }
        double beltTop = top + beltDeg(dep);
        k.edgeDeg = top;
        k.beltDeg = beltTop;
        double az0 = Math.toDegrees(Math.atan2(-sunEnu[0], -sunEnu[1]));
        double g = Double.isNaN(groundDeg) ? 0.5 : Math.max(0.5, groundDeg);
        double[] sum = new double[9];
        int[] n = new int[3];
        int step = Math.max(1, Math.min(w, h) / 240);
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                double[] d = sky.dir(x + 0.5, y + 0.5);
                if (d == null) continue;
                double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, d[2]))));
                if (alt < g) continue;
                double off = MoonGeo.norm180(Math.toDegrees(Math.atan2(d[0], d[1])) - az0);
                if (Math.abs(off) > LOOK_HALF_DEG) continue;
                double e = archDeg(top, off), b = archDeg(beltTop, off);
                // keep clear of the edges, which are soft
                int zone;
                if (alt <= g + 0.7 * (e - g)) zone = 0;
                else if (alt >= e + 0.15 * (b - e) && alt <= b - 0.15 * (b - e)) zone = 1;
                else if (alt >= b + 1 && alt <= b + 1 + ABOVE_DEG) zone = 2;
                else continue;
                int p = argb[y * w + x];
                sum[zone * 3] += CloudLook.LIN[(p >> 16) & 255];
                sum[zone * 3 + 1] += CloudLook.LIN[(p >> 8) & 255];
                sum[zone * 3 + 2] += CloudLook.LIN[p & 255];
                n[zone]++;
            }
        }
        k.nShadow = n[0];
        k.nBelt = n[1];
        k.nAbove = n[2];
        if (n[1] < MIN_PIXELS) {
            k.why = String.format(Locale.US, "Point the camera opposite the Sun, at the sky %.0f° to %.0f° up.", top, beltTop);
            return k;
        }
        double br = sum[3] / n[1] + 1e-6, bg = sum[4] / n[1], bb = sum[5] / n[1] + 1e-6;
        if (n[0] >= MIN_PIXELS) {
            double sr = sum[0] / n[0] + 1e-6, sg = sum[1] / n[0], sb = sum[2] / n[0];
            k.darker = 1 - luminance(sr, sg, sb) / (luminance(br, bg, bb) + 1e-6);
            k.bluer = (sb / sr) / (bb / br) - 1;
            k.shadow = k.darker >= SHADOW_DARKER && k.bluer >= SHADOW_BLUER;
        } else {
            k.why = "The shadow is too low to see over your horizon.";
        }
        if (n[2] >= MIN_PIXELS) {
            double ar = sum[6] / n[2], ab = sum[8] / n[2] + 1e-6;
            k.pinker = (br / bb) / (ar / ab + 1e-6) - 1;
            k.belt = k.pinker >= BELT_PINKER;
        } else if (k.why.isEmpty()) {
            k.why = "The picture doesn't reach high enough above the Belt to compare its colour.";
        }
        return k;
    }

    /** What the camera found, in words. */
    public static String lookWords(Look k) {
        if (k.shadow && k.belt) {
            return String.format(Locale.US, "Caught: the Earth's shadow (%d%% darker than the band above it) and the Belt of Venus (pinker than the "
                    + "sky higher up).", Math.round(k.darker * 100));
        }
        if (k.shadow) return String.format(Locale.US, "Caught: the Earth's shadow, %d%% darker and bluer than the sky just above it.", Math.round(k.darker * 100));
        if (k.belt) return "Caught: the pink Belt of Venus, pinker than the sky higher up.";
        if (!k.why.isEmpty()) return k.why;
        return "No bands in this picture: haze, cloud or the ground may be hiding them.";
    }

    private static double luminance(double r, double g, double b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }
}
