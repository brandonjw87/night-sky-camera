package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Sunbeam Finder's sums (3.12). Sunbeams are parallel (the Sun is 150 million km away), but they look as if they
 * fan out from the Sun, as a long straight road seems to meet itself at the horizon; and across the sky they seem to
 * meet again, exactly opposite the Sun (anticrepuscular rays). So rays traced on the sky are pieces of great circles
 * that all go through the Sun and through the point opposite it.
 * <p>
 * Each traced ray (two points on the sky, east-north-up) gives its great circle's plane, n = a x b / |a x b|, weighted
 * by the ray's length (longer rays count more). The point all the circles go through is the one nearest every plane:
 * the eigenvector of M = sum w n n^T with the smallest eigenvalue, on the side of the sky where the rays were drawn.
 * Each ray misses it by asin|n . r|; their weighted spread, shared among the rays beyond the two any point needs, is the
 * meeting point's give or take. Then the meeting point against the Sun: on its whole place when the compass has just
 * been put right (by the Sun in the picture), else on its height alone, which the phone's tilt gives to about half a
 * degree whichever way the compass is wrong.
 */
public final class Sunbeams {
    private Sunbeams() {}

    static final double DEG = Math.PI / 180;
    /** A ray must be this long on the sky (degrees), and the finger's swipe at least MeteorWatch's (dp). */
    public static final double MIN_RAY_DEG = 3;
    /** Rays needed for a verdict. */
    public static final int MIN_RAYS = 3;
    /** More give or take than this (degrees) and the lines don't meet in one place. */
    public static final double MAX_SIGMA_DEG = 5;
    /** Farther than this from both the Sun and the point opposite it (degrees) and they aren't sunbeams. */
    public static final double FAR_DEG = 25;
    /** The found tolerance's floor (degrees): on the whole angle, and on the height alone. */
    public static final double FOUND_ANGLE_DEG = 2, FOUND_HEIGHT_DEG = 1;
    /** The Sun has set (its centre's height, degrees, as seen): "Rays from a set Sun". */
    public static final double SET_DEG = -0.8;
    /** "The hidden Sun found to 1°" (degrees, on the whole angle). */
    public static final double TO_1_DEG = 1;
    /** Both ends within this long (ms): rays to the Sun and to its opposite. */
    public static final long BOTH_MS = 30 * 60_000L;
    /** The rays' planes must turn this much (degrees) between them, or they all lie along one line. */
    static final double FAN_DEG = 2;

    /** The Sunbeam Finder's Sky Hunt cards: {id, name, about, points} (in the Day set). */
    public static final String[][] CARDS = {
            {"ray:crep", "Crepuscular rays", "sunbeams traced back to the Sun hiding behind a cloud", "30"},
            {"ray:set", "Rays from a set Sun", "beams fanning up from a Sun already below the horizon", "60"},
            {"ray:anti", "Anticrepuscular rays", "the same beams meeting again, exactly opposite the Sun", "100"},
            {"ray:found", "The hidden Sun found to 1°", "the rays' meeting point within 1° of the hidden Sun, the compass put right", "80"},
            {"ray:both", "Both ends", "rays to the Sun and rays to its opposite within 30 minutes", "150"},
    };

    /** One traced ray: where the finger went down and came up, on the sky (unit east-north-up vectors). */
    public static final class Ray {
        public final double[] a, b;

        public Ray(double[] a, double[] b) {
            this.a = unit(a);
            this.b = unit(b);
        }

        /** Its length on the sky (degrees). */
        public double lengthDeg() {
            return angle(a, b);
        }

        /** Its great circle's plane (unit), or null if its ends are the same point (or opposite). */
        public double[] normal() {
            double[] n = cross(a, b);
            double l = len(n);
            return l < 1e-12 ? null : new double[]{n[0] / l, n[1] / l, n[2] / l};
        }
    }

    /** Whether a swipe from {@code a} to {@code b} on the sky is long enough to be a ray. */
    public static boolean longEnough(double[] a, double[] b) {
        return a != null && b != null && angle(unit(a), unit(b)) >= MIN_RAY_DEG;
    }

    /** Where rays meet. */
    public static final class Meet {
        /** The meeting point (unit, east-north-up), on the side of the sky the rays were drawn on. */
        public double[] r;
        /** Its give or take (degrees), and each ray's miss (degrees). */
        public double sigmaDeg;
        public double[] missDeg;
        /** How many rays, and how much their planes turn between them (degrees: tiny when they all lie along one line). */
        public int n;
        public double fanDeg;

        public double heightDeg() {
            return Math.asin(Math.max(-1, Math.min(1, r[2]))) / DEG;
        }

        public double azDeg() {
            return MoonGeo.norm360(Math.atan2(r[0], r[1]) / DEG);
        }
    }

    /** Where the rays meet (null for fewer than two rays with a plane). */
    public static Meet meet(List<Ray> rays) {
        double[][] M = new double[3][3];
        double[] side = new double[3];
        double wSum = 0;
        int n = 0;
        List<double[]> normals = new ArrayList<double[]>();
        List<Double> weights = new ArrayList<Double>();
        for (Ray ray : rays) {
            double[] nn = ray.normal();
            if (nn == null) continue;
            double w = ray.lengthDeg() * DEG;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) M[i][j] += w * nn[i] * nn[j];
                side[i] += ray.a[i] + ray.b[i];
            }
            normals.add(nn);
            weights.add(w);
            wSum += w;
            n++;
        }
        if (n < 2) return null;
        double[] d = new double[3];
        double[][] V = new double[3][3];
        Rot.jacobi(M, d, V);
        int lo = 0, hi = 0;
        for (int i = 1; i < 3; i++) {
            if (d[i] < d[lo]) lo = i;
            if (d[i] > d[hi]) hi = i;
        }
        int mid = 3 - lo - hi;
        if (lo == hi) mid = (lo + 1) % 3;
        double[] r = unit(new double[]{V[0][lo], V[1][lo], V[2][lo]});
        if (dot(r, side) < 0) r = new double[]{-r[0], -r[1], -r[2]};
        Meet m = new Meet();
        m.r = r;
        m.n = n;
        m.missDeg = new double[n];
        double s2 = 0;
        for (int k = 0; k < n; k++) {
            double miss = Math.asin(Math.min(1, Math.abs(dot(normals.get(k), r))));
            m.missDeg[k] = miss / DEG;
            s2 += weights.get(k) * miss * miss;
        }
        m.sigmaDeg = Math.sqrt(s2 / wSum) / Math.sqrt(Math.max(1, n - 2)) / DEG;
        // the planes' turn: the middle eigenvalue against the largest is tan²(half the angle between two equal rays' planes)
        double ratio = d[hi] <= 0 ? 0 : Math.max(0, d[mid]) / d[hi];
        m.fanDeg = 2 * Math.atan(Math.sqrt(ratio)) / DEG;
        return m;
    }

    /** What the rays say, against the Sun. */
    public static final class Verdict {
        /** Why there's no verdict (the words, teaching), or null when there is one. */
        public String refusal;
        public Meet meet;
        /** The meeting point as compared (the compass put right when {@link #locked}). */
        public double[] r;
        /** The Sun as seen (refraction added above -1°), its height and direction (degrees). */
        public double[] sun;
        public double sunAltDeg, sunAzDeg;
        /** The rays meet nearer the point opposite the Sun (anticrepuscular rays). */
        public boolean anti;
        /** The Sun (or its opposite): r, its height and direction (degrees). */
        public double[] target;
        public double targetAltDeg, targetAzDeg;
        /** Judged on the whole angle (the compass was put right in the last 10 minutes), else on the height alone. */
        public boolean locked;
        /** The whole angle from the meeting point to the target, and the height's difference (meeting point less target). */
        public double offDeg, heightOffDeg;
        /** What counts as found here (degrees), and whether it was. */
        public double tolDeg;
        public boolean found;
        public String words = "";

        public boolean ok() {
            return refusal == null;
        }
    }

    /**
     * The verdict on {@code rays} with the Sun at {@code sunTrue} (its true direction: refraction is added here above -1°)
     * and the compass put right just now ({@code locked}) or not.
     */
    public static Verdict judge(List<Ray> rays, double[] sunTrue, boolean locked) {
        Verdict v = new Verdict();
        v.locked = locked;
        v.sun = seen(sunTrue);
        v.sunAltDeg = Math.asin(Math.max(-1, Math.min(1, v.sun[2]))) / DEG;
        v.sunAzDeg = MoonGeo.norm360(Math.atan2(v.sun[0], v.sun[1]) / DEG);
        int usable = 0;
        for (Ray r : rays) if (r.normal() != null) usable++;
        if (usable < MIN_RAYS) {
            v.refusal = "Trace at least three rays.";
            v.meet = meet(rays);
            return v;
        }
        Meet m = meet(rays);
        v.meet = m;
        v.r = m.r;
        if (m.fanDeg < FAN_DEG) {
            v.refusal = "These rays all run along one line, so they can't show where they meet. Trace rays that fan out.";
            return v;
        }
        if (m.sigmaDeg > MAX_SIGMA_DEG) {
            v.refusal = "These lines don't meet in one place, and sunbeams always do. Contrails or cloud streets?";
            return v;
        }
        double toSun = angle(m.r, v.sun);
        v.anti = toSun > 90;
        v.target = v.anti ? new double[]{-v.sun[0], -v.sun[1], -v.sun[2]} : v.sun;
        v.targetAltDeg = Math.asin(Math.max(-1, Math.min(1, v.target[2]))) / DEG;
        v.targetAzDeg = MoonGeo.norm360(Math.atan2(v.target[0], v.target[1]) / DEG);
        v.offDeg = v.anti ? 180 - toSun : toSun;
        v.heightOffDeg = m.heightDeg() - v.targetAltDeg;
        if (v.offDeg > FAR_DEG) {
            v.refusal = "They meet far from the Sun: not sunbeams.";
            return v;
        }
        if (locked) {
            v.tolDeg = Math.max(FOUND_ANGLE_DEG, 2 * m.sigmaDeg);
            v.found = v.offDeg < v.tolDeg;
        } else {
            v.tolDeg = Math.max(FOUND_HEIGHT_DEG, 2 * m.sigmaDeg);
            v.found = Math.abs(v.heightOffDeg) < v.tolDeg;
        }
        v.words = words(v);
        return v;
    }

    /** The Sun as seen: its true direction raised by the air's bending (Sæmundsson) when it's above -1°. */
    public static double[] seen(double[] sunTrue) {
        double[] s = unit(sunTrue);
        double alt = Math.asin(Math.max(-1, Math.min(1, s[2]))) / DEG;
        if (alt <= -1) return s;
        double az = Math.atan2(s[0], s[1]);
        double a = (alt + Refraction.saemundsson(alt) / 60) * DEG;
        return new double[]{Math.cos(a) * Math.sin(az), Math.cos(a) * Math.cos(az), Math.sin(a)};
    }

    /** "3.4° below the horizon", "12.0° above the horizon", "on the horizon". */
    static String height(double deg) {
        if (Math.abs(deg) < 0.05) return "right on the horizon";
        return String.format(Locale.US, "%.1f° %s the horizon", Math.abs(deg), deg < 0 ? "below" : "above");
    }

    /** "3.1° below it", "12.0° up" for the Sun after "The Sun is". */
    static String sunHeight(double deg) {
        if (Math.abs(deg) < 0.05) return "right on the horizon";
        return deg < 0 ? String.format(Locale.US, "%.1f° below the horizon", -deg) : String.format(Locale.US, "%.1f° up", deg);
    }

    /** The verdict in words, as the research's examples have them. */
    static String words(Verdict v) {
        Meet m = v.meet;
        double h = m.heightDeg();
        String compass = v.locked ? "" : " (The compass may be a few degrees out, so only the heights were compared.)";
        if (!v.anti) {
            if (v.found) {
                if (v.locked) {
                    return String.format(Locale.US, "Your rays meet %s, %.1f° from where the Sun is right now (%s in the %s): you found it!",
                            height(h), v.offDeg, sunHeight(v.sunAltDeg), DayGuide.way(v.sunAzDeg));
                }
                String there = v.sunAltDeg < 0 ? String.format(Locale.US, "%.1f° below it there", -v.sunAltDeg) : sunHeight(v.sunAltDeg);
                return String.format(Locale.US, "Your rays meet %s. The Sun is %s right now: you found it!", height(h), there) + compass;
            }
            if (v.locked) {
                return String.format(Locale.US, "Your rays meet %s, %.1f° from the Sun (it's %s in the %s). Close! Trace them again, "
                        + "as far along each ray as you can see.", height(h), v.offDeg, sunHeight(v.sunAltDeg), DayGuide.way(v.sunAzDeg));
            }
            return String.format(Locale.US, "Your rays meet %s, but the Sun is %s: %.1f° apart. Trace them again, as far along each ray as "
                    + "you can see.", height(h), sunHeight(v.sunAltDeg), Math.abs(v.heightOffDeg)) + compass;
        }
        String sunWay = DayGuide.way(v.sunAzDeg);
        String sunWhere = v.sunAltDeg < 0 ? String.format(Locale.US, "%.1f° down in the %s", -v.sunAltDeg, sunWay)
                : String.format(Locale.US, "%.1f° up in the %s", v.sunAltDeg, sunWay);
        if (v.found) {
            return String.format(Locale.US, "They meet %s in the %s: exactly opposite the Sun, which is %s. The beams are parallel; they only "
                    + "look as if they fan out, like a long straight road.", height(h), DayGuide.way(m.azDeg()), sunWhere)
                    + (v.locked ? "" : compass);
        }
        return String.format(Locale.US, "They meet %s in the %s, %.1f° from the point exactly opposite the Sun (the Sun is %s). Close! Trace "
                + "them again, as far along each ray as you can see.", height(h), DayGuide.way(m.azDeg()), v.locked ? v.offDeg
                : Math.abs(v.heightOffDeg), sunWhere) + compass;
    }

    /**
     * The Sky Hunt cards a verdict earns: "ray:crep" and "ray:set" (the Sun below -0.8°) and "ray:found" (to 1°, the
     * compass put right) for rays to the Sun, "ray:anti" for rays to its opposite, and "ray:both" when the other end was
     * found in the last 30 minutes ({@code otherMs}: when, 0 for never).
     */
    public static List<String> cards(Verdict v, long nowMs, long otherMs) {
        List<String> out = new ArrayList<String>();
        if (v == null || !v.ok() || !v.found) return out;
        if (!v.anti) {
            out.add("ray:crep");
            if (v.sunAltDeg < SET_DEG) out.add("ray:set");
            if (v.locked && v.offDeg < TO_1_DEG) out.add("ray:found");
        } else {
            out.add("ray:anti");
        }
        if (otherMs > 0 && nowMs - otherMs >= 0 && nowMs - otherMs <= BOTH_MS) out.add("ray:both");
        return out;
    }

    /** The card a verdict's other end would be ("ray:anti" for rays to the Sun, else "ray:crep"). */
    public static String otherEnd(Verdict v) {
        return v != null && v.anti ? "ray:crep" : "ray:anti";
    }

    /** A note for the album's card: "Sun found 0.4° off" (or, judged on the height alone, "0.4° off in height"). */
    public static String note(Verdict v) {
        if (v == null || !v.ok()) return "";
        String what = v.anti ? "Opposite point" : "Sun";
        return v.locked ? String.format(Locale.US, "%s found %.1f° off", what, v.offDeg)
                : String.format(Locale.US, "%s found %.1f° off in height", what, Math.abs(v.heightOffDeg));
    }

    /**
     * Points along a ray's great circle from {@code fromDeg} to {@code toDeg} past its first end (0 is {@code a}, its
     * length is {@code b}), every {@code stepDeg}: the line drawn, and its dashes on beyond each end.
     */
    public static List<double[]> along(Ray ray, double fromDeg, double toDeg, double stepDeg) {
        List<double[]> out = new ArrayList<double[]>();
        double[] n = ray.normal();
        if (n == null || stepDeg <= 0) return out;
        double[] t = cross(n, ray.a); // from a toward b, a right angle along the circle
        int steps = (int) Math.ceil((toDeg - fromDeg) / stepDeg);
        for (int k = 0; k <= steps; k++) {
            double p = Math.min(toDeg, fromDeg + k * stepDeg) * DEG;
            double c = Math.cos(p), s = Math.sin(p);
            out.add(new double[]{c * ray.a[0] + s * t[0], c * ray.a[1] + s * t[1], c * ray.a[2] + s * t[2]});
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------
    // vectors

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double len(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    static double[] unit(double[] a) {
        double l = len(a);
        return l == 0 ? new double[]{0, 0, 1} : new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    /** The angle between two unit vectors (degrees). */
    public static double angle(double[] a, double[] b) {
        return Astro.sep(a, b) / DEG;
    }
}
