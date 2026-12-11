package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What's in the Sky tab's view right now (3.5), for its In view now list: everything the window would name on the
 * screen, sorted into kinds. The Moon and the planets; the satellites; the planes (3.8); the constellations, the one with
 * the most bright stars on the screen first; the stars, brightest first; the galaxies, clusters and nebulae; and the
 * hidden things: black holes, X-ray stars, spacecraft and meteor showers' radiants. What's below the horizon (the window
 * shows it through the Earth) is kept, and {@link #below} says so.
 */
public final class InView {
    /** Stars this bright or brighter count toward a constellation being in view. */
    public static final double CON_MAG = 4.5;

    /** The Moon, the Sun and the planets; satellites; galaxies, clusters and nebulae; the hidden things. Brightest first. */
    public final List<SkyWindow.Item> worlds = new ArrayList<SkyWindow.Item>(), sats = new ArrayList<SkyWindow.Item>(),
            deep = new ArrayList<SkyWindow.Item>(), hidden = new ArrayList<SkyWindow.Item>();
    /** The planes flying over (3.8), nearest first. */
    public final List<SkyWindow.Item> planes = new ArrayList<SkyWindow.Item>();
    /** Where each listed item is (east-north-up). */
    public final Map<SkyWindow.Item, double[]> enu = new IdentityHashMap<SkyWindow.Item, double[]>();
    /** The constellations on the screen (IAU abbreviations), most bright stars there first, and how many each has there. */
    public final List<String> constellations = new ArrayList<String>();
    public final List<Integer> conStars = new ArrayList<Integer>();
    /** The catalogue's stars on the screen, brightest first, and how many of them have names of their own. */
    public int[] stars = new int[0];
    public int named;
    /** The constellation the screen's middle is in (abbreviation; "" if unknown). */
    public String middle = "";
    /** How much of the screen is below the horizon (0 to 1, from a grid of points). */
    public double belowShare;

    /** Whether an item listed is below the horizon now. */
    public boolean below(SkyWindow.Item it) {
        double[] e = enu.get(it);
        return e != null && e[2] < 0;
    }

    /**
     * What's on the screen {@code v} shows: the {@code items} (the sky's and the satellites'), the catalogue's stars to
     * magnitude {@code starLim}, at the window's moment {@code utcMs} (J2000 to east-north-up then: {@code toEnu}), the
     * satellites where they are at {@code nowMs} from their placing at {@code placedMs}, for a place at
     * {@code latDeg}, {@code lonDeg}. X-ray things only if {@code xray}.
     */
    public static InView of(SkyWindow.View v, List<SkyWindow.Item> items, SkyWindow.Catalogue cat, double starLim, double[] toEnu, long utcMs,
                            long placedMs, long nowMs, double latDeg, double lonDeg, boolean xray) {
        InView o = new InView();
        double lat = latDeg * Astro.DEG, lon = lonDeg * Astro.DEG;
        double[] p = new double[2];
        if (items != null) {
            for (SkyWindow.Item it : items) {
                if (it.kind == SkyWindow.Kind.XRAY && !xray) continue;
                if (it.kind == SkyWindow.Kind.STAR) continue; // the catalogue's stars below cover them
                double[] e = SkyWindow.enuAt(it, utcMs, placedMs, nowMs, toEnu, lat, lon);
                if (e == null || !v.project(e, p) || !v.onScreen(p[0], p[1], 0)) continue;
                o.enu.put(it, e);
                switch (it.kind) {
                    case MOON:
                    case SUN:
                    case PLANET:
                    case DWARF:
                    case COMET: // 3.12 Comet
                        o.worlds.add(it);
                        break;
                    case SAT:
                        o.sats.add(it);
                        break;
                    case PLANE:
                        o.planes.add(it);
                        break;
                    case DEEP:
                        o.deep.add(it);
                        break;
                    default:
                        o.hidden.add(it);
                        break;
                }
            }
        }
        Comparator<SkyWindow.Item> bright = new Comparator<SkyWindow.Item>() {
            @Override
            public int compare(SkyWindow.Item a, SkyWindow.Item b) {
                double ma = Double.isNaN(a.mag) ? 99 : a.mag, mb = Double.isNaN(b.mag) ? 99 : b.mag;
                return Double.compare(ma, mb);
            }
        };
        Collections.sort(o.worlds, bright);
        Collections.sort(o.sats, bright);
        Collections.sort(o.deep, bright);
        Collections.sort(o.hidden, bright);
        Collections.sort(o.planes, new Comparator<SkyWindow.Item>() {
            @Override
            public int compare(SkyWindow.Item a, SkyWindow.Item b) {
                return Double.compare(a.km, b.km);
            }
        });
        // the stars, and the constellations their bright ones say are in view
        Map<String, Integer> count = new HashMap<String, Integer>();
        if (cat != null && cat.stars != null) {
            BrightStars st = cat.stars;
            int[] on = new int[cat.dots.length];
            int k = 0;
            double[] e = new double[3];
            for (int i : cat.dots) {
                if (st.vmag[i] > starLim) break;
                Rot.apply(toEnu, st.dir[3 * i], st.dir[3 * i + 1], st.dir[3 * i + 2], e);
                if (!v.project(e, p) || !v.onScreen(p[0], p[1], 0)) continue;
                on[k++] = i;
                if (!st.name[i].isEmpty()) o.named++;
                if (st.vmag[i] <= CON_MAG) {
                    String c = SkyWindow.constellationOf(st, i);
                    if (c != null && !c.isEmpty()) count.put(c, count.containsKey(c) ? count.get(c) + 1 : 1);
                }
            }
            o.stars = java.util.Arrays.copyOf(on, k);
        }
        List<Map.Entry<String, Integer>> cons = new ArrayList<Map.Entry<String, Integer>>(count.entrySet());
        Collections.sort(cons, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                int c = b.getValue().compareTo(a.getValue());
                return c != 0 ? c : a.getKey().compareTo(b.getKey());
            }
        });
        for (Map.Entry<String, Integer> c : cons) {
            o.constellations.add(c.getKey());
            o.conStars.add(c.getValue());
        }
        // the middle's constellation (its J2000 direction), and how much of the screen is under the ground
        double[] mid = v.enuAt(v.cx, v.cy), j = new double[3];
        Rot.apply(Rot.transpose(toEnu), mid[0], mid[1], mid[2], j);
        o.middle = Constellations.at(j);
        int below = 0, all = 0;
        for (int gy = 0; gy < 9; gy++) {
            for (int gx = 0; gx < 7; gx++) {
                double[] d = v.enuAt(v.width * (gx + 0.5) / 7, v.height * (gy + 0.5) / 9);
                all++;
                if (d[2] < 0) below++;
            }
        }
        o.belowShare = (double) below / all;
        return o;
    }

    /** "2 planets · 1 satellite · 3 constellations · 41 stars (7 named) · 2 galaxies and clusters". */
    public String summary() {
        List<String> parts = new ArrayList<String>();
        int planets = 0, moon = 0, comets = comets();
        for (SkyWindow.Item it : worlds) {
            if (it.kind == SkyWindow.Kind.MOON) moon++;
            else if (it.kind == SkyWindow.Kind.PLANET || it.kind == SkyWindow.Kind.DWARF) planets++;
        }
        if (moon > 0) parts.add("the Moon");
        if (planets > 0) parts.add(count(planets, "planet"));
        if (comets > 0) parts.add(count(comets, "comet")); // 3.12 Comet
        if (!sats.isEmpty()) parts.add(count(sats.size(), "satellite"));
        if (!planes.isEmpty()) parts.add(count(planes.size(), "plane"));
        if (!constellations.isEmpty()) parts.add(count(constellations.size(), "constellation"));
        if (stars.length > 0) parts.add(count(stars.length, "star") + (named > 0 ? " (" + named + " named)" : ""));
        if (!deep.isEmpty()) parts.add(count(deep.size(), "galaxy or cluster").replace("galaxy or clusters", "galaxies and clusters"));
        if (!hidden.isEmpty()) parts.add(count(hidden.size(), "hidden thing"));
        if (parts.isEmpty()) return "Nothing named here: try a darker patch of sky, or zoom out";
        StringBuilder b = new StringBuilder();
        for (String s : parts) b.append(b.length() == 0 ? "" : " · ").append(s);
        return b.toString();
    }

    /** 3.12 Comet: how many comets are listed (with the Moon and the planets). */
    public int comets() {
        int n = 0;
        for (SkyWindow.Item it : worlds) if (it.kind == SkyWindow.Kind.COMET) n++;
        return n;
    }

    static String count(int n, String what) {
        return String.format(Locale.US, "%d %s%s", n, what, n == 1 ? "" : "s");
    }
}
