package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a plane's burst showed (3.10, the Plane Transit Hunter): each flyer the silhouette finder found
 * ({@link TransitSilhouette}), named from the planes that were due ({@link PlaneTransits#identify}: the moment, the way
 * across the disk and the speed), how much earlier or later it came than said, how far away it was from its size, and
 * the Sky Hunt cards the burst earns ({@link SkyHunt#TRANSIT_CARDS}).
 */
public final class TransitCatch {
    /** One flyer, and what it was. */
    public static final class Seen {
        public final TransitSilhouette.Flyer flyer;
        /** The plane due it was, or null: nothing due fits (a mystery flyer: a bird, a bat, a plane that sends nothing). */
        public PlaneTransits.Pass pass;
        /** When it was nearest the middle (Unix ms), how near (the disk's radii), which way (position angle, degrees; NaN: not known), how fast (radii a second). */
        public long midMs;
        public double missRadii, paDeg = Double.NaN, speedRadii;
        /** Its bigger size, along or across its way, over the disk's width. */
        public double overDisk;
        /** How much earlier than said it came (s; + early, − late), and earlier than the networks' positions as they came said (their lag). */
        public double earlyS = Double.NaN, rawEarlyS = Double.NaN;
        /** Its span is the plane's (within 20%), and its distance from its size (m; NaN: not all of it seen, or no plane). */
        public boolean sizeFits;
        public double sizeRangeM = Double.NaN;

        Seen(TransitSilhouette.Flyer f) {
            flyer = f;
        }
    }

    /** What it was in front of ({@link PlaneTransits#MOON} or {@link PlaneTransits#SUN}). */
    public final int body;
    public final List<Seen> seen = new ArrayList<Seen>();

    private TransitCatch(int body) {
        this.body = body;
    }

    /**
     * The burst's flyers named: {@code res} the finder's, {@code upPaDeg} the sky's up on its reference frame (position
     * angle, degrees; NaN: not known), {@code zeroMs} the wall clock at the burst's time 0, {@code due} the passes due
     * then (each plane is one flyer at most).
     */
    public static TransitCatch of(TransitSilhouette.Result res, int body, double upPaDeg, long zeroMs, List<PlaneTransits.Pass> due) {
        TransitCatch c = new TransitCatch(body);
        List<PlaneTransits.Pass> left = due == null ? new ArrayList<PlaneTransits.Pass>() : new ArrayList<PlaneTransits.Pass>(due);
        for (TransitSilhouette.Flyer f : res.flyers) {
            Seen s = new Seen(f);
            s.midMs = zeroMs + Math.round(f.midS * 1000);
            s.missRadii = f.missPx / res.r;
            s.speedRadii = f.speedPx / res.r;
            if (!Double.isNaN(upPaDeg)) s.paDeg = MoonGeo.norm360(f.dirDeg + upPaDeg);
            s.overDisk = Math.max(f.spanPx, f.lengthPx) / (2 * res.r);
            // the predicted one was found along the predicted way already (within the finder's 25°): named by its moment and speed
            s.pass = PlaneTransits.identify(left, s.midMs, f.predicted ? Double.NaN : s.paDeg, s.speedRadii);
            if (s.pass != null) {
                left.remove(s.pass);
                PlaneTransits.Pass p = s.pass;
                s.earlyS = (p.t.hereMs - s.midMs) / 1000.0;
                s.rawEarlyS = (p.hereRawMs - s.midMs) / 1000.0;
                if (f.whole) {
                    s.sizeFits = PlaneTransits.sizeFits(p, f.spanPx / res.r);
                    s.sizeRangeM = PlaneTransits.rangeFromSize(p, f.spanPx / res.r * p.rhoRad);
                }
            }
            c.seen.add(s);
        }
        return c;
    }

    /** The plane caught: the first flyer that was a plane due (null: none). */
    public Seen plane() {
        for (Seen s : seen) if (s.pass != null) return s;
        return null;
    }

    /** How many of the flyers were planes due. */
    public int planes() {
        int n = 0;
        for (Seen s : seen) if (s.pass != null) n++;
        return n;
    }

    /** A flyer no plane was due for (null: none). */
    public Seen mystery() {
        for (Seen s : seen) if (s.pass == null) return s;
        return null;
    }

    /** Whether a flyer's track passes within its own span of one of these places (reference px: sunspots on the clean disk). */
    public static boolean passes(TransitSilhouette.Flyer f, List<double[]> places) {
        if (f == null || places == null) return false;
        for (double[] q : places) {
            double dx = q[0] - f.x0, dy = q[1] - f.y0;
            if (Math.abs(dx * f.nx + dy * f.ny) <= Math.max(f.spanPx, 3)) return true;
        }
        return false;
    }

    /**
     * The Sky Hunt cards it earns: {@code walkedM} how far the phone was carried after the crossing was chosen (m),
     * {@code inside} whether it was inside the strip when the burst began, {@code sunspot} whether the plane passed within
     * its span of a sunspot.
     */
    public List<String> cards(double walkedM, boolean inside, boolean sunspot) {
        List<String> out = new ArrayList<String>();
        if (plane() != null) {
            out.add(body == PlaneTransits.SUN ? "transit:sunplane" : "transit:moonplane");
            if (walkedM >= 50 && inside) out.add("transit:walker");
            if (body == PlaneTransits.SUN && sunspot) out.add("transit:sunspot");
            if (planes() >= 2) out.add("transit:double");
        }
        // each plane's own: any of them
        for (Seen p : seen) {
            PlaneTransits.Pass s = p.pass;
            if (s == null) continue;
            Planes.Type k = s.plane != null ? s.plane.kind() : null;
            if (p.missRadii <= 0.2) add(out, "transit:bullseye");
            if (k != null && k.wide()) add(out, "transit:giant");
            if (s.heightM < PlaneTransits.LOW_M && p.overDisk > 1) add(out, "transit:lander");
            if (!Double.isNaN(p.earlyS) && Math.abs(p.earlyS) <= 0.5) add(out, "transit:ontime");
            if (!Double.isNaN(p.sizeRangeM) && s.rangeM > 0 && Math.abs(p.sizeRangeM / s.rangeM - 1) <= 0.1) add(out, "transit:measured");
        }
        if (mystery() != null) out.add("transit:mystery");
        return out;
    }

    private static void add(List<String> l, String id) {
        if (!l.contains(id)) l.add(id);
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "Delta 1234 across the Moon!", "A mystery flyer across the Sun!", "Nothing crossed the Moon". */
    public String headline() {
        String what = body == PlaneTransits.SUN ? "the Sun" : "the Moon";
        Seen p = plane();
        if (p != null) return p.pass.t.name + " across " + what + "!";
        if (mystery() != null) return "A mystery flyer across " + what + "!";
        return "Nothing crossed " + what;
    }

    /**
     * What it tells, a few short paragraphs: who it was and where it was going ({@code route}: "Atlanta to Boston", ""
     * not known), when it came against when it was said, how it crossed, how far away its size says it was; or what a
     * mystery flyer may be; or, with nothing found, why ({@code due}: the plane that was due, null none).
     */
    public List<String> story(String route, PlaneTransits.Pass due) {
        List<String> out = new ArrayList<String>();
        String what = body == PlaneTransits.SUN ? "the Sun" : "the Moon";
        Seen p = plane();
        if (p != null) {
            PlaneTransits.Pass s = p.pass;
            Planes.Plane pl = s.plane;
            StringBuilder who = new StringBuilder(s.t.name);
            String kind = pl != null ? pl.what() : "";
            if (!kind.isEmpty() && !"a plane".equals(kind)) who.append(", ").append(article(kind));
            if (route != null && !route.isEmpty()) who.append(", flying ").append(route);
            who.append(String.format(Locale.US, ". It was %s up (%,d feet) and %.1f km from you.", PlaneTransits.metres(s.heightM),
                    Math.round(s.heightM / 0.3048 / 100) * 100, s.rangeM / 1000));
            out.add(who.toString());
            out.add(timing(p));
            TransitSilhouette.Flyer f = p.flyer;
            out.add(String.format(Locale.US, "It took %.2f s to cross %s, %s.", Math.max(0, f.lastS - f.firstS), what, path(p.missRadii)));
            if (!Double.isNaN(p.sizeRangeM)) {
                out.add(String.format(Locale.US, "Measured from its size on the picture, it was %.1f km away; the networks said %.1f km%s.",
                        p.sizeRangeM / 1000, s.rangeM / 1000, Math.abs(p.sizeRangeM / s.rangeM - 1) <= 0.1 ? ": spot on" : ""));
            } else if (!f.whole) {
                out.add("Part of it was off the bright part of the disk, so its size couldn't be measured this time.");
            }
            if (planes() >= 2) out.add("And another plane crossed in the same burst: two in one!");
        } else if (mystery() != null) {
            Seen m = mystery();
            out.add(String.format(Locale.US, "Something flew across %s in %.2f s, but no plane was due just then: a bird, a bat, or a plane that "
                    + "doesn't send where it is. A mystery!", what, Math.max(0, m.flyer.lastS - m.flyer.firstS)));
        } else if (due != null) {
            out.add(String.format(Locale.US, "%s didn't show in front of %s: it passed just off the disk from where you stood. The strip is narrow, "
                    + "only %s wide, so a few steps can make the difference.", due.t.name, what, PlaneTransits.metres(2 * due.halfWidthM)));
        } else {
            out.add("Nothing crossed while the phone was shooting.");
        }
        return out;
    }

    /** "On the dot: within 0.2 s of when it was said." and what the networks' lag was. */
    static String timing(Seen p) {
        StringBuilder sb = new StringBuilder();
        double e = p.earlyS;
        if (Double.isNaN(e)) return "";
        if (Math.abs(e) <= 0.5) sb.append(String.format(Locale.US, "On the dot: it crossed within %.1f s of when the app said.", Math.max(0.1, Math.abs(e))));
        else sb.append(String.format(Locale.US, "It crossed %.1f s %s than the app said.", Math.abs(e), e > 0 ? "earlier" : "later"));
        if (!Double.isNaN(p.rawEarlyS) && p.rawEarlyS > 0.15) {
            sb.append(String.format(Locale.US, " The planes' positions reached the networks about %.1f s late, so the app learns to allow for that.",
                    p.rawEarlyS));
        }
        return sb.toString();
    }

    /** "right through the middle", "halfway out from the middle", "across its edge". */
    static String path(double missRadii) {
        if (missRadii <= 0.2) return "right through the middle";
        if (missRadii <= 0.4) return "near the middle";
        if (missRadii <= 0.7) return "halfway out from the middle";
        if (missRadii <= 1) return "near its edge";
        return "across its edge";
    }

    /** "a Boeing 737-800", "an Airbus A320". */
    static String article(String kind) {
        String k = kind.trim();
        if (k.isEmpty()) return k;
        char c = Character.toLowerCase(k.charAt(0));
        if (k.startsWith("a ") || k.startsWith("an ")) return k;
        return ("aeiou".indexOf(c) >= 0 ? "an " : "a ") + k;
    }
}
