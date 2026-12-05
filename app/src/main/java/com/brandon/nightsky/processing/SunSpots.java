package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Sunspots found and counted on the Sunshot's stacked photo (3.7), the way observers have counted them since Rudolf
 * Wolf in Zurich in 1848: the spots are grouped, and the sunspot number is ten for each group plus one for each spot,
 * {@code R = 10 g + s} (the AAVSO's solar observers and the world's index at the Royal Observatory of Belgium still
 * count this way, each with a factor for their telescope; a phone's is big, as it sees only the larger spots).
 * <p>
 * The Sun's disk isn't evenly bright: its edge is darker than its middle (limb darkening: near the edge we look
 * through the cooler upper layers at a slant), about half as bright near the limb in green light. So the photo's
 * brightness is first measured ring by ring out from the middle (the median, which spots hardly move) and fitted with
 * the usual law {@code I(mu) = a (1 - u (1 - mu) - v (1 - mu)^2)}, mu the cosine of the angle from the disk's middle;
 * then each pixel is divided by it, and a spot is anything clearly darker than the Sun round it. Each spot's dark
 * cores are its umbrae, counted as spots as Wolf did; its area comes from the light it takes away (a third of the Sun's
 * on average across umbra and penumbra, which the lens's blur spreads but doesn't change), corrected for the slant (a
 * spot near the limb is squeezed to mu of its width), in millionths of the Sun's visible hemisphere as NOAA gives areas.
 * <p>
 * Each spot's place on the Sun comes from {@link SunGeo}: its latitude and how far west or east of the disk's middle.
 * Spots within {@link #GROUP_DEG} of each other on the Sun are a group. With NOAA's report of the day
 * ({@link SolarRegions}), each region's place is carried on by the Sun's turn to the photo's moment and the groups
 * are matched to them, which also corrects the photo's turn (the gravity sensor knows it to a degree or two): the
 * turn that best lays the groups on the regions is kept if it is clearly better.
 */
public final class SunSpots {
    private SunSpots() {}

    /** Spots this near on the Sun (degrees) are in one group. */
    public static final double GROUP_DEG = 10;
    /** Spots are looked for out to this share of the radius (past it, the limb's slope and the ring of the stack's sharpening). */
    public static final double MAX_RHO = 0.94;
    /** A group matches a NOAA region this near on the Sun (degrees). */
    public static final double MATCH_DEG = 6;
    /** How much of the Sun's light a whole spot takes away on average, umbra and penumbra together (about a third). */
    static final double DEFICIT = 0.33;
    /** The turn looked through for the best match (degrees): the most with two groups or more, and with one. */
    static final double TURN_MANY = 24, TURN_ONE = 8;

    /** One spot (one dark patch: a penumbra and the umbrae in it, or a bare umbra). */
    public static final class Spot {
        /** Its middle in the photo (px, weighted by how dark), its pixels, the darkest (1: as bright as the Sun round it). */
        public double x, y;
        public int pixels, umbraPixels, cores = 1;
        public double darkest = 1;
        /** Its place on the Sun: latitude, central meridian distance (west +), mu (1 mid-disk, 0 at the limb). */
        public double lat, cmd, mu = 1;
        /** Its area corrected for the slant (millionths of the hemisphere). */
        public double msh;
        public int group = -1;
        /** Its pixels (indices into the photo), for drawing. */
        int[] px;
    }

    /** A group of spots. */
    public static final class Group {
        public final List<Spot> spots = new ArrayList<Spot>();
        /** Its middle (px, by area) and place on the Sun, its area (millionths of the hemisphere), its box (px). */
        public double x, y, lat, cmd, msh;
        public double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        /** NOAA's region for it (null: none matched), and how far apart they are on the Sun (degrees). */
        public SolarRegions.Region region;
        public double matchDeg = Double.NaN;

        /** Its spots as Wolf counted them: the umbrae. */
        public int count() {
            int n = 0;
            for (Spot s : spots) n += s.cores;
            return n;
        }

        /** How many Earths' disks it holds. */
        public double earths() {
            return SunGeo.earths(msh);
        }
    }

    /** What was found. */
    public static final class Result {
        public final List<Spot> spots = new ArrayList<Spot>();
        public final List<Group> groups = new ArrayList<Group>();
        /** The disk (px) and the photo's up (degrees; corrected by the match when that was clearly better). */
        public double cx, cy, r, upPa;
        /** The correction the match made to the photo's up (degrees; NaN: none made). */
        public double turnDeg = Double.NaN;
        /** The groups matched to NOAA's regions, and NOAA's regions facing us that no group matched (too small to show, mostly). */
        public int matched;
        public final List<SolarRegions.Region> unmatched = new ArrayList<SolarRegions.Region>();
        /** The fitted limb darkening: brightness at the middle, its two coefficients, the limb's share of the middle (at mu 0.1). */
        public double centre, u, v, limbShare;
        /** The photo's noise against the Sun's brightness (after dividing by the limb darkening). */
        public double noise;
        /** The NOAA report's own count and how old its places were (days), when there was one (NaN: none). */
        public int noaaCount = -1;
        public double noaaAge = Double.NaN;
        /** The photo's width (the spots' pixels are counted along its rows). */
        public int width;

        /** The spots, counted as Wolf did (umbrae). */
        public int spotCount() {
            int n = 0;
            for (Group g : groups) n += g.count();
            return n;
        }

        /** The sunspot number: {@code 10 g + s}. */
        public int count() {
            return 10 * groups.size() + spotCount();
        }

        /** "2 groups and 9 spots: a sunspot number of 29." */
        public String words() {
            int g = groups.size(), s = spotCount();
            if (g == 0) return "No sunspots big enough for the phone to see: a sunspot number of 0 from here.";
            return String.format(Locale.US, "%d %s and %d %s: a sunspot number of %d (10 × %d + %d).", g, g == 1 ? "group" : "groups", s,
                    s == 1 ? "spot" : "spots", count(), g, s);
        }

        /** The biggest group, or null. */
        public Group biggest() {
            Group b = null;
            for (Group g : groups) if (b == null || g.msh > b.msh) b = g;
            return b;
        }
    }

    /**
     * Finds the spots on a photo of the Sun: its brightness {@code L} ({@code w} x {@code h}, linear), the disk's centre and
     * radius (px), the Sun then ({@code v}, null: no places on the Sun), the photo's up (degrees), NOAA's report (null:
     * none) and the photo's moment (Unix ms).
     */
    public static Result find(float[] L, int w, int h, double cx, double cy, double r, SunGeo.View v, double upPa,
                              SolarRegions.Report rep, long ms) {
        Result res = new Result();
        res.cx = cx;
        res.cy = cy;
        res.r = r;
        res.upPa = upPa;
        res.width = w;
        if (L == null || !(r > 8)) return res;
        // the limb darkening: the median of each ring, then the law fitted to them
        int bins = 48;
        double[][] ring = new double[bins][];
        int[] n = new int[bins];
        int x0 = Math.max(0, (int) Math.floor(cx - r)), x1 = Math.min(w - 1, (int) Math.ceil(cx + r));
        int y0 = Math.max(0, (int) Math.floor(cy - r)), y1 = Math.min(h - 1, (int) Math.ceil(cy + r));
        for (int pass = 0; pass < 2; pass++) {
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    double rho = Math.hypot(x - cx, y - cy) / r;
                    if (rho >= 0.985) continue;
                    int b = Math.min(bins - 1, (int) (rho * rho * bins));
                    if (pass == 0) n[b]++;
                    else ring[b][n[b]++] = L[y * w + x];
                }
            }
            if (pass == 0) {
                for (int b = 0; b < bins; b++) {
                    ring[b] = new double[n[b]];
                    n[b] = 0;
                }
            }
        }
        // least squares for I(mu) = A + B (1 - mu) + C (1 - mu)^2 on the rings' medians (rings of equal area)
        double[][] m = new double[3][4];
        int used = 0;
        for (int b = 0; b < bins; b++) {
            if (n[b] < 12) continue;
            double rr = (b + 0.5) / bins;
            if (rr > 0.97 * 0.97) continue;
            double med = median(ring[b], n[b]), q = 1 - Math.sqrt(1 - rr);
            double[] f = {1, q, q * q};
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) m[i][j] += f[i] * f[j];
                m[i][3] += f[i] * med;
            }
            used++;
        }
        double[] abc = used >= 6 ? solve3(m) : null;
        if (abc == null || !(abc[0] > 0)) {
            // a flat disk at its median
            double[] all = new double[Math.max(1, (x1 - x0 + 1) * (y1 - y0 + 1))];
            int k = 0;
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if (Math.hypot(x - cx, y - cy) < 0.9 * r) all[k++] = L[y * w + x];
            abc = new double[]{k > 0 ? median(all, k) : 1, 0, 0};
        }
        res.centre = abc[0];
        res.u = -abc[1] / abc[0];
        res.v = -abc[2] / abc[0];
        res.limbShare = law(abc, 0.1) / abc[0];
        // each pixel against the law; the noise from the spread of the ratio over the disk
        float[] N = new float[w * h];
        Arrays.fill(N, 1f);
        double[] spread = new double[(x1 - x0 + 1) * (y1 - y0 + 1)];
        int ns = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double rho = Math.hypot(x - cx, y - cy) / r;
                if (rho >= MAX_RHO) continue;
                double mu = Math.sqrt(1 - rho * rho), ref = law(abc, mu);
                float q = (float) (ref > 0 ? L[y * w + x] / ref : 1);
                N[y * w + x] = q;
                spread[ns++] = q;
            }
        }
        double med = median(spread, ns);
        for (int k = 0; k < ns; k++) spread[k] = Math.abs(spread[k] - med);
        res.noise = 1.4826 * median(spread, ns);
        double candidate = 1 - Math.max(0.06, 4 * res.noise), seed = 1 - Math.max(0.12, 6 * res.noise);
        // spots: patches of candidates holding a seed (8-connected)
        boolean[] seen = new boolean[w * h], counted = new boolean[w * h];
        int[] stack = new int[w * h];
        // the ring round each spot for its area: about the blur's width (2 px on a Sun 57 px across)
        int reach = Math.max(2, (int) Math.round(r / 25));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int i0 = y * w + x;
                if (seen[i0] || N[i0] >= seed) continue;
                int top = 0, cnt = 0;
                stack[top++] = i0;
                seen[i0] = true;
                List<Integer> pix = new ArrayList<Integer>();
                while (top > 0) {
                    int i = stack[--top];
                    pix.add(i);
                    cnt++;
                    int ix = i % w, iy = i / w;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = ix + dx, ny = iy + dy;
                            if (nx < x0 || ny < y0 || nx > x1 || ny > y1) continue;
                            int j = ny * w + nx;
                            if (seen[j] || N[j] >= candidate) continue;
                            seen[j] = true;
                            stack[top++] = j;
                        }
                    }
                }
                if (cnt < 2) continue;
                Spot s = new Spot();
                s.px = new int[cnt];
                double sw = 0, sx = 0, sy = 0, area = 0;
                for (int k = 0; k < cnt; k++) {
                    int i = pix.get(k);
                    s.px[k] = i;
                    int ix = i % w, iy = i / w;
                    double d = 1 - N[i];
                    sw += d;
                    sx += d * ix;
                    sy += d * iy;
                    s.darkest = Math.min(s.darkest, N[i]);
                    area += d * perPx(ix, iy, cx, cy, r);
                    counted[i] = true;
                }
                // its area from the light it takes away, over it and a ring round it as wide as the blur: the lens's
                // blur spreads a spot's darkness into faint wings and the sharpening edges it with a bright fringe, but
                // neither changes the sum over both (a count of its pixels grows with the blur)
                for (int k = 0; k < cnt; k++) {
                    int i = pix.get(k), ix = i % w, iy = i / w;
                    for (int dy = -reach; dy <= reach; dy++) {
                        for (int dx = -reach; dx <= reach; dx++) {
                            if (dx * dx + dy * dy > reach * reach) continue;
                            int nx = ix + dx, ny = iy + dy;
                            if (nx < x0 || ny < y0 || nx > x1 || ny > y1) continue;
                            int j = ny * w + nx;
                            // another spot's own pixels are its to count
                            if (counted[j] || N[j] < candidate) continue;
                            counted[j] = true;
                            area += (1 - N[j]) * perPx(nx, ny, cx, cy, r);
                        }
                    }
                }
                s.pixels = cnt;
                s.x = sx / sw;
                s.y = sy / sw;
                s.msh = Math.max(0, area) / DEFICIT;
                // the umbrae: the dark cores, darker than halfway from the darkest to the Sun round it
                double core = (s.darkest + 1) / 2;
                s.cores = cores(N, w, s.px, core);
                for (int k = 0; k < cnt; k++) if (N[s.px[k]] < Math.min(core, 0.6)) s.umbraPixels++;
                double rho = Math.hypot(s.x - cx, s.y - cy) / r;
                s.mu = Math.sqrt(Math.max(0, 1 - rho * rho));
                if (v != null) {
                    double[] hp = v.fromPicture(s.x, s.y, cx, cy, r, upPa);
                    if (hp != null) {
                        s.lat = hp[0];
                        s.cmd = hp[1];
                    }
                }
                res.spots.add(s);
            }
        }
        group(res, v);
        if (v != null && rep != null && rep.ok) match(res, v, rep, ms);
        return res;
    }

    static double law(double[] abc, double mu) {
        double q = 1 - mu;
        return abc[0] + abc[1] * q + abc[2] * q * q;
    }

    /** The dark cores of one spot: connected runs of its pixels darker than {@code core}. */
    static int cores(float[] N, int w, int[] px, double core) {
        java.util.HashSet<Integer> in = new java.util.HashSet<Integer>();
        for (int i : px) if (N[i] < core) in.add(i);
        int count = 0;
        java.util.HashSet<Integer> done = new java.util.HashSet<Integer>();
        for (int i : px) {
            if (!in.contains(i) || done.contains(i)) continue;
            int size = 0;
            java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
            q.add(i);
            done.add(i);
            while (!q.isEmpty()) {
                int j = q.poll();
                size++;
                int jx = j % w, jy = j / w;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int k = (jy + dy) * w + jx + dx;
                        if (in.contains(k) && !done.contains(k)) {
                            done.add(k);
                            q.add(k);
                        }
                    }
                }
            }
            // a lone dark pixel inside a big spot is the noise, not a core
            if (size >= 1) count++;
        }
        return Math.max(1, count);
    }

    /** The spots into groups: near each other on the Sun (on the photo when there are no places). */
    static void group(Result res, SunGeo.View v) {
        int n = res.spots.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                Spot a = res.spots.get(i), b = res.spots.get(j);
                double d = v != null ? sep(a.lat, a.cmd, b.lat, b.cmd) : Math.hypot(a.x - b.x, a.y - b.y) / res.r * 57.3;
                if (d < GROUP_DEG) union(parent, i, j);
            }
        }
        List<Group> groups = new ArrayList<Group>();
        int[] gi = new int[n];
        Arrays.fill(gi, -1);
        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            if (gi[root] < 0) {
                gi[root] = groups.size();
                groups.add(new Group());
            }
            Group g = groups.get(gi[root]);
            Spot s = res.spots.get(i);
            s.group = gi[root];
            g.spots.add(s);
        }
        for (Group g : groups) {
            double sw = 0, sx = 0, sy = 0;
            for (Spot s : g.spots) {
                double wt = Math.max(1e-6, s.msh);
                sw += wt;
                sx += wt * s.x;
                sy += wt * s.y;
                g.msh += s.msh;
                for (int i : s.px) {
                    int ix = i % res.width, iy = i / res.width;
                    g.x0 = Math.min(g.x0, ix);
                    g.y0 = Math.min(g.y0, iy);
                    g.x1 = Math.max(g.x1, ix);
                    g.y1 = Math.max(g.y1, iy);
                }
            }
            g.x = sx / sw;
            g.y = sy / sw;
            if (v != null) {
                double[] hp = v.fromPicture(g.x, g.y, res.cx, res.cy, res.r, res.upPa);
                if (hp != null) {
                    g.lat = hp[0];
                    g.cmd = hp[1];
                }
            }
        }
        // the biggest first
        Collections.sort(groups, new Comparator<Group>() {
            @Override
            public int compare(Group a, Group b) {
                return Double.compare(b.msh, a.msh);
            }
        });
        for (int k = 0; k < groups.size(); k++) for (Spot s : groups.get(k).spots) s.group = k;
        res.groups.clear();
        res.groups.addAll(groups);
    }

    static int find(int[] p, int i) {
        while (p[i] != i) i = p[i] = p[p[i]];
        return i;
    }

    static void union(int[] p, int a, int b) {
        p[find(p, a)] = find(p, b);
    }

    /** The angle between two places on the Sun (degrees). */
    public static double sep(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.toRadians(lat1), b = Math.toRadians(lat2), d = Math.toRadians(lon2 - lon1);
        double c = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(d);
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, c))));
    }

    /**
     * The groups matched to NOAA's regions as they are at {@code ms}: the photo's up turned to where the groups lie best
     * on the regions (kept only if clearly better than the sensor's), then each group given the nearest region within
     * {@link #MATCH_DEG}, nearest pairs first, each region once.
     */
    static void match(Result res, SunGeo.View v, SolarRegions.Report rep, long ms) {
        res.noaaCount = rep.count();
        res.noaaAge = rep.ageDays(ms);
        List<SolarRegions.Region> facing = rep.facing(ms);
        if (res.noaaAge > SolarRegions.MAX_AGE_DAYS || res.noaaAge < -0.5) {
            res.unmatched.addAll(facing);
            return;
        }
        if (res.groups.isEmpty() || facing.isEmpty()) {
            res.unmatched.addAll(facing);
            return;
        }
        double reach = res.groups.size() >= 2 ? TURN_MANY : TURN_ONE;
        double best = score(res, v, facing, rep, ms, 0), bestTurn = 0, base = best;
        for (double t = -reach; t <= reach + 1e-9; t += 0.5) {
            double s = score(res, v, facing, rep, ms, t);
            if (s > best + 1e-9) {
                best = s;
                bestTurn = t;
            }
        }
        // kept if clearly better: a group's worth more of match, or at least two groups on their regions
        if (bestTurn != 0 && best > base + 0.5) {
            res.upPa = MoonGeo.norm360(res.upPa + bestTurn);
            res.turnDeg = bestTurn;
            for (Spot s : res.spots) {
                double[] hp = v.fromPicture(s.x, s.y, res.cx, res.cy, res.r, res.upPa);
                if (hp != null) {
                    s.lat = hp[0];
                    s.cmd = hp[1];
                }
            }
            for (Group g : res.groups) {
                double[] hp = v.fromPicture(g.x, g.y, res.cx, res.cy, res.r, res.upPa);
                if (hp != null) {
                    g.lat = hp[0];
                    g.cmd = hp[1];
                }
            }
        }
        // nearest pairs first
        List<double[]> pairs = new ArrayList<double[]>();
        for (int i = 0; i < res.groups.size(); i++) {
            Group g = res.groups.get(i);
            for (int j = 0; j < facing.size(); j++) {
                SolarRegions.Region rg = facing.get(j);
                double d = sep(g.lat, g.cmd, rg.lat, rg.cmdAt(ms, rep.validMs));
                if (d < MATCH_DEG) pairs.add(new double[]{d, i, j});
            }
        }
        Collections.sort(pairs, new Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                return Double.compare(a[0], b[0]);
            }
        });
        boolean[] gUsed = new boolean[res.groups.size()], rUsed = new boolean[facing.size()];
        for (double[] p : pairs) {
            int i = (int) p[1], j = (int) p[2];
            if (gUsed[i] || rUsed[j]) continue;
            gUsed[i] = rUsed[j] = true;
            res.groups.get(i).region = facing.get(j);
            res.groups.get(i).matchDeg = p[0];
            res.matched++;
        }
        for (int j = 0; j < facing.size(); j++) if (!rUsed[j]) res.unmatched.add(facing.get(j));
    }

    /** How well the groups lie on the regions with the photo's up turned by {@code turn}: each group's nearness, by its size. */
    static double score(Result res, SunGeo.View v, List<SolarRegions.Region> facing, SolarRegions.Report rep, long ms, double turn) {
        double s = 0;
        double up = res.upPa + turn;
        for (Group g : res.groups) {
            double[] hp = v.fromPicture(g.x, g.y, res.cx, res.cy, res.r, up);
            if (hp == null) continue;
            double bestD = Double.MAX_VALUE;
            for (SolarRegions.Region rg : facing) bestD = Math.min(bestD, sep(hp[0], hp[1], rg.lat, rg.cmdAt(ms, rep.validMs)));
            double wt = Math.min(2, 0.5 + Math.sqrt(Math.max(0, g.msh) / 100));
            s += wt * Math.exp(-(bestD / 3) * (bestD / 3));
        }
        return s;
    }

    static double median(double[] a, int n) {
        if (n <= 0) return 0;
        double[] c = Arrays.copyOf(a, n);
        Arrays.sort(c);
        return n % 2 == 1 ? c[n / 2] : (c[n / 2 - 1] + c[n / 2]) / 2;
    }

    /** Solves a 3 x 3 system given as rows {a, b, c, rhs}; null if singular. */
    /** One pixel's share of the Sun's visible hemisphere (millionths), as a spot there would cover it, the slant undone. */
    static double perPx(int x, int y, double cx, double cy, double r) {
        double rho = Math.min(0.999, Math.hypot(x - cx, y - cy) / r);
        return 1e6 / (2 * Math.PI * r * r * Math.sqrt(1 - rho * rho));
    }

    static double[] solve3(double[][] m) {
        double[][] a = new double[3][4];
        for (int i = 0; i < 3; i++) a[i] = m[i].clone();
        for (int c = 0; c < 3; c++) {
            int p = c;
            for (int r = c + 1; r < 3; r++) if (Math.abs(a[r][c]) > Math.abs(a[p][c])) p = r;
            if (Math.abs(a[p][c]) < 1e-12) return null;
            double[] t = a[c];
            a[c] = a[p];
            a[p] = t;
            for (int r = 0; r < 3; r++) {
                if (r == c) continue;
                double f = a[r][c] / a[c][c];
                for (int k = c; k < 4; k++) a[r][k] -= f * a[c][k];
            }
        }
        return new double[]{a[0][3] / a[0][0], a[1][3] / a[1][1], a[2][3] / a[2][2]};
    }
}
