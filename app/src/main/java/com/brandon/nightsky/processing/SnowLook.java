package com.brandon.nightsky.processing;

import java.util.Arrays;

/**
 * What the camera's close-up of a snow crystal shows (3.9, the Snowflake Catcher), measured so {@link Snowflakes} can
 * name its kind. The picture is the ultrawide camera's at its closest focus, 2 to 3 cm above a crystal caught on a dark
 * glove or cloth: one or two hundredths of a millimetre per pixel, so a 2 mm star is 100 to 150 pixels across.
 * <ul>
 * <li><b>Finding it.</b> The cloth is the dark majority of the picture. Its level is measured block by block (the 30th
 * percentile of each 32-pixel block, so a crystal over part of a block doesn't count), and a smooth surface is fitted
 * through the blocks, again without those well above it (the crystal's own), so uneven light is taken out; the
 * cloth's noise and the spread of its wool fibres are measured the same way. Ice is clearly brighter: the pixels far
 * above the cloth start a crystal (the brightest patch near the middle, specks and thin curly fibres left out), which
 * is grown into the fainter pixels next to it, its outline drawn at a fifth of its own brightness. A clear plate shows
 * only its bright edges and ridges, so the holes its outline closes are filled.</li>
 * <li><b>Its size</b>: the longest extent across it and the narrowest (the calipers' widths of its convex hull), in
 * pixels and, with the lens's scale, millimetres; its area; its solidity (area over the convex hull's: about 1 for a
 * plate or a pellet, a fifth for a lacy star); its length over width from the second moments.</li>
 * <li><b>Its symmetry.</b> Ice is hexagonal, so a single crystal grows six-fold (Nakaya 1954). The shape is resampled
 * in rings round its centre (a plate lying tilted is first made round again from its second moments, as a tilted
 * circle looks an ellipse), each ring's angular Fourier spectrum is taken, and from the powers come the shape's
 * correlation with itself turned by 60° (1 for six-fold), 30° (twelve arms: a twin), 120° (three-fold: a triangle) and
 * 180° (any single crystal), and the share of the power in the multiples of six.</li>
 * <li><b>Arms and branches</b>: the arm tips are the peaks of the outline's radius by angle that stand out by a fifth
 * of the radius; the side branches are the end points of the shape's skeleton (Zhang and Suen 1984), less the spurs
 * that reach no further than the thickness where they join (Blum's medial axis, 1967), counted per arm.</li>
 * <li><b>Rime</b>, the frozen cloud droplets on a crystal that fell through supercooled cloud (a riming index from 0
 * for none to 1 for graupel, as Praz and others 2017 grade it): a bumpy outline, a white, opaque, speckled inside
 * where clear ice shows the dark cloth through it with bright edges.</li>
 * <li>Ridges from the middle to the corners (a sectored plate); ends wider than the middle (a capped column, seen side
 * on like a spool); several thick middles and no symmetry (several crystals stuck together).</li>
 * <li><b>Focus</b>: the Tenengrad score over the crystal, and its edges' blur: for an edge blurred by a Gaussian of σ
 * pixels the steepest slope is the step over σ√(2π), so σ is about 0.4 times the crystal's brightness over its
 * steepest slopes.</li>
 * </ul>
 * The picture is an upright camera frame (sRGB, ARGB ints), the crystal anywhere in it, best near the middle.
 */
public final class SnowLook {
    private SnowLook() {}

    /** The cloth's blocks (px). */
    static final int BLOCK = 32;
    /** A crystal starts where it stands this far above the cloth (0-255 levels), and this many times the cloth's noise and its fibres' spread. */
    public static final double SEED_LEVEL = 30, SEED_NOISE = 8, SEED_FIBRES = 2.5;
    /** It grows into pixels this far above the cloth, and this many times its noise and its fibres' spread. */
    public static final double EDGE_LEVEL = 12, EDGE_NOISE = 4, EDGE_FIBRES = 1.2;
    /** Its outline: where it's this share of its own brightness over the cloth. */
    public static final double OUTLINE = 0.2;
    /** Pieces this close (px) are one crystal. */
    static final int GAP = 2;
    /** Patches smaller than this (px) are specks. */
    public static final int SPECK = 16;
    /** Edges blurred more than this (px, about a Gaussian's sigma): out of focus. */
    public static final double BLUR_PX = 3.0;
    /** Shorter than this across its longest way (px): too small to see a shape. */
    public static final double MIN_PX = 14;
    /** A cloth brighter than this (0-255) isn't dark enough to see ice on. */
    public static final double BRIGHT_CLOTH = 120;
    /** Length over width up to this is a plate seen tilted, made round again before its symmetry is measured. */
    public static final double TILT_ASPECT = 1.6;
    /** An arm tip stands out of the outline by this share of the radius. */
    public static final double TIP = 0.2;
    /** The angular harmonics measured. */
    static final int MMAX = 48;
    /** The skeleton's patch (px across at most). */
    static final int PATCH = 200;

    /** What was found, and if nothing, why (the words for the screen). */
    public enum Status {
        FOUND(""),
        NOTHING("No snowflake in the picture yet: catch one on a dark glove and hold the phone 2-3 cm above it."),
        BLURRED("Nothing sharp in the picture: hold the phone 2-3 cm above the flake."),
        CUT("Part of the flake is off the picture: move it to the middle."),
        SMALL("Too small to see its shape: hold the phone a little closer."),
        BRIGHT("Put the flake on something dark, like a dark glove or a black cloth.");

        public final String words;

        Status(String words) {
            this.words = words;
        }
    }

    /** What was measured. Sizes in px, and in mm when the scale is known (NaN if not). */
    public static final class Look {
        public Status status = Status.NOTHING;
        /** A crystal measured (in focus, whole, big enough); if not, {@link #why} says what to do. */
        public boolean found;
        public String why = Status.NOTHING.words;
        /** The scale (mm per px), NaN if unknown. */
        public double mmPerPx = Double.NaN;
        /** The crystal's box (px; x1, y1 exclusive) and its centre (px in the picture). */
        public int x0, y0, x1, y1;
        public double cx = Double.NaN, cy = Double.NaN;
        /** Its size tip to tip (mm; NaN without a scale), and how far its farthest part reaches from the centre (px), for drawing. */
        public double sizeMm = Double.NaN, radiusPx;
        /** Its arms (0 if it has none: a plate, a column, a pellet), and the longest arm's angle (degrees, x right and y down; NaN if none). */
        public int arms;
        public double armAngleDeg = Double.NaN;
        /** Its longest extent and its narrowest width across. */
        public double longestPx, acrossPx, longestMm = Double.NaN, acrossMm = Double.NaN;
        public int areaPx;
        public double areaMm2 = Double.NaN;
        /** Area over its convex hull's: 1 for a plate or a pellet, a fifth for a lacy star. */
        public double solidity;
        /** Length over width from the second moments: 1 round, 2 to 5 a column, more a needle. */
        public double aspect = 1;
        /** How tilted a plate seems to lie (degrees, from its length over width; 0 if it's too long for a tilted plate). */
        public double tiltDeg;
        /** Six-fold symmetry, 0 to 1: the shape's correlation with itself turned 60°, not below 0. */
        public double sixfold;
        /** The share of the shape's angular power in the multiples of six. */
        public double harmonic6;
        /** The shape's correlation with itself turned 30° (twelve arms), 60°, 120° (three-fold) and 180° (point symmetry), -1 to 1. */
        public double turn30, turn60, turn120, turn180;
        /** Arm tips (peaks of the outline's radius by angle), and how deep the notches between them are (share of the radius). */
        public int tips;
        public double tipDepth;
        /** The skeleton's end points that reach out (arm tips and side branches), and the side branches per arm. */
        public int ends;
        public double branching;
        /** The outline's bumpiness: its radius's ups and downs that aren't six-fold, over the mean radius. */
        public double roughness;
        /** How opaque the inside is: its brightness over the crystal's (0 clear to 1 white; NaN if it's too thin to have an inside). */
        public double opacity = Double.NaN;
        /** How speckled the inside is (rime's droplets), over the crystal's brightness. */
        public double speckle;
        /** Rime, 0 (clear ice) to 1 (graupel), from the outline's bumps and the inside's whiteness and speckle. */
        public double rime;
        /** Ridges from the middle to the corners (a sectored plate), over the crystal's brightness. */
        public double ridges;
        /** The ends' width over the middle's, along the length or across (a capped column's spool shape: 1.5 and more). */
        public double spool = 1;
        /** Thick middles (one for a single crystal). */
        public int cores;
        /** Several crystals stuck together, 0 to 1. */
        public double clump;
        /** Focus: the Tenengrad score over the crystal's box, and its edges' blur (px, about a Gaussian's sigma). */
        public double sharpness, blurPx = Double.NaN;
        /** The cloth's level, noise and fibres' spread (0-255), and the crystal's brightness over the cloth. */
        public double cloth, noise, fibres, brightness;
        /** The outline's radius by degree round the centre (px, 360 values, in the de-tilted frame), for drawing. */
        public double[] radius;
        /** The crystal's pixels within its box (row-major, (x1 - x0) x (y1 - y0)), for drawing. */
        public boolean[] mask;
    }

    static final double[] COS = new double[360], SIN = new double[360];

    static {
        for (int j = 0; j < 360; j++) {
            COS[j] = Math.cos(Math.toRadians(j));
            SIN[j] = Math.sin(Math.toRadians(j));
        }
    }

    /**
     * Measures the crystal in {@code argb} ({@code w} x {@code h}, upright), {@code mmPerPx} the scale (NaN or 0 if
     * unknown): about 0.013 mm at 2 cm and 0.02 mm at 3 cm through the ultrawide's full-resolution middle.
     */
    public static Look measure(int[] argb, int w, int h, double mmPerPx) {
        Look o = new Look();
        if (mmPerPx > 0) o.mmPerPx = mmPerPx;
        if (argb == null || w < 4 * BLOCK || h < 4 * BLOCK || argb.length < w * h) return status(o, Status.NOTHING);
        int n = w * h;
        int[] lum = new int[n];
        for (int k = 0; k < n; k++) {
            int c = argb[k];
            lum[k] = (77 * ((c >> 16) & 255) + 150 * ((c >> 8) & 255) + 29 * (c & 255)) >> 8;
        }
        float[] res = new float[n];
        double[] cl = cloth(lum, w, h, res);
        o.cloth = cl[0];
        o.noise = cl[1];
        o.fibres = cl[2];
        if (o.cloth > BRIGHT_CLOTH) return status(o, Status.BRIGHT);
        double seed = Math.max(SEED_LEVEL, Math.max(SEED_NOISE * o.noise, SEED_FIBRES * o.fibres));
        double edge = Math.max(EDGE_LEVEL, Math.max(EDGE_NOISE * o.noise, EDGE_FIBRES * o.fibres));
        // the strong pixels, gathered with those within a gap of them; the brightest patch near the middle
        byte[] strong = new byte[n];
        for (int k = 0; k < n; k++) if (res[k] >= seed) strong[k] = 1;
        byte[] near = dilate(strong, w, h, GAP);
        int[] label = new int[n];
        Ints st = new Ints();
        int lab = 0, best = -1, bx0 = 0, by0 = 0, bx1 = 0, by1 = 0;
        double bestScore = 0;
        for (int s = 0; s < n; s++) {
            if (near[s] == 0 || label[s] != 0) continue;
            label[s] = ++lab;
            st.push(s);
            int area = 0, minX = w, maxX = -1, minY = h, maxY = -1;
            double flux = 0, sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0;
            while (st.n > 0) {
                int k = st.pop(), x = k % w, y = k / w;
                if (strong[k] != 0) {
                    area++;
                    flux += res[k];
                    sx += x;
                    sy += y;
                    sxx += (double) x * x;
                    syy += (double) y * y;
                    sxy += (double) x * y;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx < 0 || xx >= w) continue;
                        int q = yy * w + xx;
                        if (near[q] != 0 && label[q] == 0) {
                            label[q] = lab;
                            st.push(q);
                        }
                    }
                }
            }
            if (area < SPECK) continue;
            double mx = sx / area, my = sy / area;
            double[] ev = eig(sxx / area - mx * mx, syy / area - my * my, sxy / area - mx * my);
            double len = Math.sqrt(12 * ev[0]) + 1, wid = Math.sqrt(12 * ev[1]) + 1, meanWidth = area / len;
            // a thin curly fibre: much wider by its moments than it is thick
            if (meanWidth < 2.5 && wid > 2 * meanWidth + 3) continue;
            double d = Math.hypot(mx - w / 2.0, my - h / 2.0) / (0.35 * Math.min(w, h));
            double score = flux / (1 + d * d);
            if (score > bestScore) {
                bestScore = score;
                best = lab;
                bx0 = minX;
                by0 = minY;
                bx1 = maxX;
                by1 = maxY;
            }
        }
        if (best < 0) return status(o, Status.NOTHING);
        // the box round it, with room for its fainter edges
        int span = Math.max(bx1 - bx0, by1 - by0) + 1, margin = (int) Math.round(0.3 * span) + 16;
        int ox = Math.max(0, bx0 - margin), oy = Math.max(0, by0 - margin);
        int bw = Math.min(w, bx1 + margin + 1) - ox, bh = Math.min(h, by1 + margin + 1) - oy, bn = bw * bh;
        float[] r = new float[bn];
        int[] hist = new int[512];
        int hm = 0;
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                int k = (oy + j) * w + ox + i;
                r[j * bw + i] = res[k];
                if (label[k] == best && strong[k] != 0) {
                    hist[Math.max(0, Math.min(511, (int) res[k]))]++;
                    hm++;
                }
            }
        }
        double level = pct(hist, hm, 0.9);
        double thr = Math.max(edge, OUTLINE * level);
        byte[] m = new byte[bn];
        for (int k = 0; k < bn; k++) if (r[k] >= thr) m[k] = 1;
        byte[] mn = dilate(m, bw, bh, GAP);
        boolean[] seen = new boolean[bn];
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                int k = (oy + j) * w + ox + i, q = j * bw + i;
                if (label[k] == best && strong[k] != 0 && mn[q] != 0 && !seen[q]) {
                    seen[q] = true;
                    st.push(q);
                }
            }
        }
        while (st.n > 0) {
            int q = st.pop(), x = q % bw, y = q / bw;
            for (int dy = -1; dy <= 1; dy++) {
                int yy = y + dy;
                if (yy < 0 || yy >= bh) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx;
                    if (xx < 0 || xx >= bw) continue;
                    int p = yy * bw + xx;
                    if (mn[p] != 0 && !seen[p]) {
                        seen[p] = true;
                        st.push(p);
                    }
                }
            }
        }
        boolean[] mask = new boolean[bn];
        for (int k = 0; k < bn; k++) mask[k] = seen[k] && m[k] != 0;
        double[] hull0 = hull(mask, bw, bh);
        fillHoles(mask, bw, bh, Math.max(1, Math.min(4, (int) Math.round(0.03 * span))), Math.max(20, 0.02 * area(hull0)));
        // the tight box, the area, the moments
        int tx0 = bw, ty0 = bh, tx1 = -1, ty1 = -1, a = 0;
        double sx = 0, sy = 0;
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                if (!mask[j * bw + i]) continue;
                a++;
                sx += i + 0.5;
                sy += j + 0.5;
                if (i < tx0) tx0 = i;
                if (i > tx1) tx1 = i;
                if (j < ty0) ty0 = j;
                if (j > ty1) ty1 = j;
            }
        }
        if (a < SPECK) return status(o, Status.NOTHING);
        double mx = sx / a, my = sy / a, vxx = 0, vyy = 0, vxy = 0;
        hist = new int[512];
        int[] rim = new int[512];
        int rn = 0;
        for (int j = ty0; j <= ty1; j++) {
            for (int i = tx0; i <= tx1; i++) {
                int q = j * bw + i;
                if (!mask[q]) continue;
                double dx = i + 0.5 - mx, dy = j + 0.5 - my;
                vxx += dx * dx;
                vyy += dy * dy;
                vxy += dx * dy;
                int v = Math.max(0, Math.min(511, (int) r[q]));
                hist[v]++;
                if (i == 0 || j == 0 || i == bw - 1 || j == bh - 1 || !mask[q - 1] || !mask[q + 1] || !mask[q - bw] || !mask[q + bw]) {
                    rim[v]++;
                    rn++;
                }
            }
        }
        // the crystal's brightness: its brightest tenth, or its edges' (a clear plate is mostly faint inside)
        level = Math.max(1, Math.max(pct(hist, a, 0.9), pct(rim, rn, 0.75)));
        o.brightness = level;
        double[] ev = eig(vxx / a, vyy / a, vxy / a);
        o.aspect = Math.sqrt(ev[0] / Math.max(1e-9, ev[1]));
        double phi = 0.5 * Math.atan2(2 * vxy / a, (vxx - vyy) / a);
        o.areaPx = a;
        o.x0 = ox + tx0;
        o.y0 = oy + ty0;
        o.x1 = ox + tx1 + 1;
        o.y1 = oy + ty1 + 1;
        double[] hv = hull(mask, bw, bh);
        double hullArea = area(hv);
        o.solidity = hullArea > 0 ? Math.min(1, a / hullArea) : 1;
        double[] fe = feret(hv);
        o.longestPx = fe[0];
        o.acrossPx = fe[1];
        if (!Double.isNaN(o.mmPerPx)) {
            o.longestMm = o.longestPx * o.mmPerPx;
            o.sizeMm = o.longestMm;
            o.acrossMm = o.acrossPx * o.mmPerPx;
            o.areaMm2 = a * o.mmPerPx * o.mmPerPx;
        }
        o.cx = ox + mx;
        o.cy = oy + my;
        o.radiusPx = reach(mask, bw, bh, mx, my);
        // the crystal's own pixels, in its tight box, for drawing
        int tw = tx1 - tx0 + 1, th = ty1 - ty0 + 1;
        o.mask = new boolean[tw * th];
        for (int j = 0; j < th; j++) for (int i = 0; i < tw; i++) o.mask[j * tw + i] = mask[(ty0 + j) * bw + tx0 + i];
        focus(o, lum, w, ox, oy, mask, r, bw, bh, level);
        boolean cut = o.x0 == 0 || o.y0 == 0 || o.x1 == w || o.y1 == h;
        if (cut) return status(o, Status.CUT);
        if (o.blurPx > BLUR_PX) return status(o, Status.BLURRED);
        if (o.longestPx < MIN_PX) return status(o, Status.SMALL);
        shape(o, mask, r, bw, bh, ox, oy, mx, my, phi, level);
        return status(o, Status.FOUND);
    }

    static Look status(Look o, Status s) {
        o.status = s;
        o.found = s == Status.FOUND;
        o.why = s.words;
        return o;
    }

    // ------------------------------------------------------------------------------------------------
    // the cloth

    /**
     * The cloth under the crystal: each pixel's brightness over it into {@code res}; returns {its level (the median of
     * the blocks'), its noise, its fibres' spread} (0-255 levels).
     */
    static double[] cloth(int[] lum, int w, int h, float[] res) {
        int bw = (w + BLOCK - 1) / BLOCK, bh = (h + BLOCK - 1) / BLOCK, nb = bw * bh;
        double[] lev = new double[nb], nz = new double[nb], fb = new double[nb], bx = new double[nb], by = new double[nb];
        int[] hist = new int[256];
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                Arrays.fill(hist, 0);
                int m = 0, ya = j * BLOCK, yb = Math.min(h, ya + BLOCK), xa = i * BLOCK, xb = Math.min(w, xa + BLOCK);
                for (int y = ya; y < yb; y += 2) {
                    for (int x = xa; x < xb; x += 2) {
                        hist[lum[y * w + x]]++;
                        m++;
                    }
                }
                int b = j * bw + i;
                double q10 = pct(hist, m, 0.1), q30 = pct(hist, m, 0.3), q50 = pct(hist, m, 0.5), q90 = pct(hist, m, 0.9);
                lev[b] = q30;
                nz[b] = (q50 - q10) / 1.28;
                fb[b] = q90 - q50;
                bx[b] = 2 * (xa + xb) / 2.0 / w - 1;
                by[b] = 2 * (ya + yb) / 2.0 / h - 1;
            }
        }
        // a smooth surface through the blocks (a quadratic), fitted again without those well above it
        boolean[] use = new boolean[nb];
        Arrays.fill(use, true);
        double[] fit = new double[nb], dev = new double[nb];
        double scale = 1;
        for (int it = 0; it < 4; it++) {
            double[] c = quadratic(lev, bx, by, use);
            int u = 0;
            for (int b = 0; b < nb; b++) {
                fit[b] = c[0] + c[1] * bx[b] + c[2] * by[b] + c[3] * bx[b] * bx[b] + c[4] * bx[b] * by[b] + c[5] * by[b] * by[b];
                if (use[b]) dev[u++] = Math.abs(lev[b] - fit[b]);
            }
            Arrays.sort(dev, 0, u);
            scale = Math.max(1, 1.4826 * (u > 0 ? dev[u / 2] : 1));
            for (int b = 0; b < nb; b++) use[b] = lev[b] - fit[b] < 2.5 * scale + 2;
        }
        // the blocks well above it hold the crystal: they take the surface and their clean neighbours' differences from it
        double[] lv = new double[nb];
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                int b = j * bw + i;
                if (use[b]) {
                    lv[b] = lev[b];
                    continue;
                }
                double s = 0;
                int c = 0;
                for (int jj = Math.max(0, j - 2); jj <= Math.min(bh - 1, j + 2); jj++) {
                    for (int ii = Math.max(0, i - 2); ii <= Math.min(bw - 1, i + 2); ii++) {
                        int q = jj * bw + ii;
                        if (!use[q]) continue;
                        s += lev[q] - fit[q];
                        c++;
                    }
                }
                lv[b] = fit[b] + (c > 0 ? s / c : 0);
            }
        }
        // each pixel's cloth, blended between the blocks' middles
        for (int y = 0; y < h; y++) {
            double fy = (y + 0.5) / BLOCK - 0.5;
            int j0 = (int) Math.floor(fy);
            double ty = fy - j0;
            int ja = Math.max(0, Math.min(bh - 1, j0)), jb = Math.max(0, Math.min(bh - 1, j0 + 1));
            for (int x = 0; x < w; x++) {
                double fx = (x + 0.5) / BLOCK - 0.5;
                int i0 = (int) Math.floor(fx);
                double tx = fx - i0;
                int ia = Math.max(0, Math.min(bw - 1, i0)), ib = Math.max(0, Math.min(bw - 1, i0 + 1));
                double v = (1 - ty) * ((1 - tx) * lv[ja * bw + ia] + tx * lv[ja * bw + ib]) + ty * ((1 - tx) * lv[jb * bw + ia] + tx * lv[jb * bw + ib]);
                res[y * w + x] = (float) (lum[y * w + x] - v);
            }
        }
        double[] a = new double[nb], b2 = new double[nb], c2 = new double[nb];
        int u = 0;
        for (int b = 0; b < nb; b++) {
            if (!use[b]) continue;
            a[u] = lv[b];
            b2[u] = nz[b];
            c2[u] = fb[b];
            u++;
        }
        if (u == 0) return new double[]{255, 1, 1};
        Arrays.sort(a, 0, u);
        Arrays.sort(b2, 0, u);
        Arrays.sort(c2, 0, u);
        return new double[]{a[u / 2], Math.max(0.7, b2[u / 2]), c2[u / 2]};
    }

    /** The least-squares quadratic in x and y through {@code v} at the points used: {1, x, y, x², xy, y²}. */
    static double[] quadratic(double[] v, double[] x, double[] y, boolean[] use) {
        double[][] m = new double[6][7];
        double[] f = new double[6];
        for (int b = 0; b < v.length; b++) {
            if (!use[b]) continue;
            f[0] = 1;
            f[1] = x[b];
            f[2] = y[b];
            f[3] = x[b] * x[b];
            f[4] = x[b] * y[b];
            f[5] = y[b] * y[b];
            for (int i = 0; i < 6; i++) {
                for (int j = 0; j < 6; j++) m[i][j] += f[i] * f[j];
                m[i][6] += f[i] * v[b];
            }
        }
        for (int i = 0; i < 6; i++) m[i][i] += 1e-6;
        for (int c = 0; c < 6; c++) {
            int p = c;
            for (int r = c + 1; r < 6; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            double[] t = m[c];
            m[c] = m[p];
            m[p] = t;
            if (Math.abs(m[c][c]) < 1e-12) continue;
            for (int r = 0; r < 6; r++) {
                if (r == c) continue;
                double k = m[r][c] / m[c][c];
                for (int j = c; j < 7; j++) m[r][j] -= k * m[c][j];
            }
        }
        double[] out = new double[6];
        for (int i = 0; i < 6; i++) out[i] = Math.abs(m[i][i]) < 1e-12 ? 0 : m[i][6] / m[i][i];
        return out;
    }

    /** The {@code q} quantile of a histogram of {@code m} values (each bin spread evenly over its width). */
    static double pct(int[] hist, int m, double q) {
        if (m <= 0) return 0;
        double want = q * (m - 1);
        int c = 0;
        for (int i = 0; i < hist.length; i++) {
            if (hist[i] > 0 && c + hist[i] > want) return i - 0.5 + (want - c + 0.5) / hist[i];
            c += hist[i];
        }
        return hist.length - 1;
    }

    /** The eigenvalues of a 2x2 covariance, largest first. */
    static double[] eig(double vxx, double vyy, double vxy) {
        double tr = vxx + vyy, det = vxx * vyy - vxy * vxy, disc = Math.sqrt(Math.max(0, tr * tr / 4 - det));
        return new double[]{Math.max(0, tr / 2 + disc), Math.max(0, tr / 2 - disc)};
    }

    // ------------------------------------------------------------------------------------------------
    // masks

    /** A growable stack of ints. */
    static final class Ints {
        int[] a = new int[4096];
        int n;

        void push(int v) {
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = v;
        }

        int pop() {
            return a[--n];
        }
    }

    /** The mask grown by {@code r} px each way (a square). */
    static byte[] dilate(byte[] m, int w, int h, int r) {
        return grow(m, w, h, r, false);
    }

    /** The mask shrunk by {@code r} px each way (a square). */
    static byte[] erode(byte[] m, int w, int h, int r) {
        return grow(m, w, h, r, true);
    }

    /** Running counts along rows, then columns: any set in the window (or, to shrink, all set; outside the picture counts as set). */
    static byte[] grow(byte[] m, int w, int h, int r, boolean all) {
        byte[] a = new byte[m.length], b = new byte[m.length];
        int win = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, cnt = 0;
            for (int x = -r; x < r; x++) cnt += x < 0 || x >= w ? (all ? 1 : 0) : m[row + x];
            for (int x = 0; x < w; x++) {
                int in = x + r;
                cnt += in >= w ? (all ? 1 : 0) : m[row + in];
                a[row + x] = (byte) ((all ? cnt == win : cnt > 0) ? 1 : 0);
                int outx = x - r;
                cnt -= outx < 0 ? (all ? 1 : 0) : m[row + outx];
            }
        }
        for (int x = 0; x < w; x++) {
            int cnt = 0;
            for (int y = -r; y < r; y++) cnt += y < 0 || y >= h ? (all ? 1 : 0) : a[y * w + x];
            for (int y = 0; y < h; y++) {
                int in = y + r;
                cnt += in >= h ? (all ? 1 : 0) : a[in * w + x];
                b[y * w + x] = (byte) ((all ? cnt == win : cnt > 0) ? 1 : 0);
                int outy = y - r;
                cnt -= outy < 0 ? (all ? 1 : 0) : a[outy * w + x];
            }
        }
        return b;
    }

    /**
     * Fills the holes the crystal's outline closes (a clear plate's inside, between its bright edges): every hole it
     * closes itself, and the big ones it closes once closed by {@code rc} px, so a dim stretch of edge doesn't let a
     * plate's inside out (smaller gaps than {@code minHole} px between branches stay open).
     */
    static void fillHoles(boolean[] mask, int w, int h, int rc, double minHole) {
        int n = w * h;
        byte[] b = new byte[n];
        for (int k = 0; k < n; k++) b[k] = (byte) (mask[k] ? 1 : 0);
        fillEnclosed(mask, b, w, h);
        byte[] closed = erode(dilate(b, w, h, rc), w, h, rc);
        boolean[] out = new boolean[n];
        Ints st = new Ints();
        for (int x = 0; x < w; x++) {
            seedOut(closed, out, st, x);
            seedOut(closed, out, st, (h - 1) * w + x);
        }
        for (int y = 0; y < h; y++) {
            seedOut(closed, out, st, y * w);
            seedOut(closed, out, st, y * w + w - 1);
        }
        flood(closed, out, st, w, h);
        byte[] holes = new byte[n];
        boolean[] done = new boolean[n];
        Ints region = new Ints();
        boolean any = false;
        for (int s = 0; s < n; s++) {
            if (closed[s] != 0 || out[s] || done[s]) continue;
            region.n = 0;
            done[s] = true;
            st.push(s);
            while (st.n > 0) {
                int k = st.pop(), x = k % w, y = k / w;
                region.push(k);
                if (x > 0) visitHole(closed, out, done, st, k - 1);
                if (x < w - 1) visitHole(closed, out, done, st, k + 1);
                if (y > 0) visitHole(closed, out, done, st, k - w);
                if (y < h - 1) visitHole(closed, out, done, st, k + w);
            }
            if (region.n < minHole) continue;
            any = true;
            for (int i = 0; i < region.n; i++) holes[region.a[i]] = 1;
        }
        if (!any) return;
        // the holes, and the closed outline's pixels just round them (its bridges over dim edges)
        byte[] round = dilate(holes, w, h, rc + 1);
        for (int k = 0; k < n; k++) if (holes[k] != 0 || (round[k] != 0 && closed[k] != 0)) mask[k] = true;
    }

    /** Sets every pixel the mask encloses (not reachable from the border without crossing it), in {@code mask} and {@code b}. */
    private static void fillEnclosed(boolean[] mask, byte[] b, int w, int h) {
        boolean[] out = new boolean[w * h];
        Ints st = new Ints();
        for (int x = 0; x < w; x++) {
            seedOut(b, out, st, x);
            seedOut(b, out, st, (h - 1) * w + x);
        }
        for (int y = 0; y < h; y++) {
            seedOut(b, out, st, y * w);
            seedOut(b, out, st, y * w + w - 1);
        }
        flood(b, out, st, w, h);
        for (int k = 0; k < w * h; k++) {
            if (b[k] == 0 && !out[k]) {
                b[k] = 1;
                mask[k] = true;
            }
        }
    }

    private static void seedOut(byte[] closed, boolean[] out, Ints st, int k) {
        if (closed[k] == 0 && !out[k]) {
            out[k] = true;
            st.push(k);
        }
    }

    private static void flood(byte[] closed, boolean[] out, Ints st, int w, int h) {
        while (st.n > 0) {
            int k = st.pop(), x = k % w, y = k / w;
            if (x > 0) seedOut(closed, out, st, k - 1);
            if (x < w - 1) seedOut(closed, out, st, k + 1);
            if (y > 0) seedOut(closed, out, st, k - w);
            if (y < h - 1) seedOut(closed, out, st, k + w);
        }
    }

    private static void visitHole(byte[] closed, boolean[] out, boolean[] done, Ints st, int k) {
        if (closed[k] == 0 && !out[k] && !done[k]) {
            done[k] = true;
            st.push(k);
        }
    }

    /** The convex hull of the mask's pixels (their corners), counter-clockwise, as {x0, y0, x1, y1, ...}: Andrew's monotone chain on each row's ends. */
    static double[] hull(boolean[] mask, int w, int h) {
        long[] pts = new long[8 * h];
        int np = 0;
        for (int y = 0; y < h; y++) {
            int lo = -1, hi = -1;
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                if (lo < 0) lo = x;
                hi = x;
            }
            if (lo < 0) continue;
            pts[np++] = key(lo, y);
            pts[np++] = key(lo, y + 1);
            pts[np++] = key(hi + 1, y);
            pts[np++] = key(hi + 1, y + 1);
        }
        if (np == 0) return new double[0];
        Arrays.sort(pts, 0, np);
        int[] hx = new int[2 * np + 2], hy = new int[2 * np + 2];
        int k = 0;
        for (int i = 0; i < np; i++) {
            int x = (int) (pts[i] >> 32), y = (int) pts[i];
            while (k >= 2 && cross(hx[k - 2], hy[k - 2], hx[k - 1], hy[k - 1], x, y) <= 0) k--;
            hx[k] = x;
            hy[k++] = y;
        }
        for (int i = np - 2, t = k + 1; i >= 0; i--) {
            int x = (int) (pts[i] >> 32), y = (int) pts[i];
            while (k >= t && cross(hx[k - 2], hy[k - 2], hx[k - 1], hy[k - 1], x, y) <= 0) k--;
            hx[k] = x;
            hy[k++] = y;
        }
        k = Math.max(1, k - 1);
        double[] out = new double[2 * k];
        for (int i = 0; i < k; i++) {
            out[2 * i] = hx[i];
            out[2 * i + 1] = hy[i];
        }
        return out;
    }

    private static long key(int x, int y) {
        return ((long) x << 32) | (y & 0xFFFFFFFFL);
    }

    private static long cross(int ox, int oy, int ax, int ay, int bx, int by) {
        return (long) (ax - ox) * (by - oy) - (long) (ay - oy) * (bx - ox);
    }

    /** A polygon's area (shoelace). */
    static double area(double[] p) {
        double s = 0;
        int k = p.length / 2;
        for (int i = 0; i < k; i++) {
            int j = (i + 1) % k;
            s += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1];
        }
        return Math.abs(s) / 2;
    }

    /** The calipers' widths of a convex polygon, each degree round: {the longest, the narrowest}. */
    public static double[] feret(double[] p) {
        int k = p.length / 2;
        if (k == 0) return new double[]{0, 0};
        double longest = 0, narrowest = Double.MAX_VALUE;
        for (int a = 0; a < 180; a++) {
            double c = COS[a], s = SIN[a], lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < k; i++) {
                double v = p[2 * i] * c + p[2 * i + 1] * s;
                if (v < lo) lo = v;
                if (v > hi) hi = v;
            }
            longest = Math.max(longest, hi - lo);
            narrowest = Math.min(narrowest, hi - lo);
        }
        // the longest exactly: the farthest two corners
        for (int i = 0; i < k; i++) {
            for (int j = i + 1; j < k; j++) longest = Math.max(longest, Math.hypot(p[2 * i] - p[2 * j], p[2 * i + 1] - p[2 * j + 1]));
        }
        return new double[]{longest, narrowest};
    }

    // ------------------------------------------------------------------------------------------------
    // focus

    /** The Tenengrad score over the crystal's box, and its edges' blur from their steepest slopes. */
    static void focus(Look o, int[] lum, int w, int ox, int oy, boolean[] mask, float[] r, int bw, int bh, double level) {
        float[] lb = new float[bw * bh];
        for (int j = 0; j < bh; j++) for (int i = 0; i < bw; i++) lb[j * bw + i] = lum[(oy + j) * w + ox + i];
        o.sharpness = Tenengrad.score(lb, bw, bh, 1.0);
        int[] hist = new int[1024];
        int m = 0;
        for (int j = 1; j < bh - 1; j++) {
            for (int i = 1; i < bw - 1; i++) {
                int k = j * bw + i;
                boolean in = mask[k];
                // along the outline, either side of it
                if (mask[k - 1] == in && mask[k + 1] == in && mask[k - bw] == in && mask[k + bw] == in) continue;
                double gx = (r[k - bw + 1] + 2 * r[k + 1] + r[k + bw + 1]) - (r[k - bw - 1] + 2 * r[k - 1] + r[k + bw - 1]);
                double gy = (r[k + bw - 1] + 2 * r[k + bw] + r[k + bw + 1]) - (r[k - bw - 1] + 2 * r[k - bw] + r[k - bw + 1]);
                hist[Math.min(1023, (int) (Math.hypot(gx, gy) / 8 * 4))]++;
                m++;
            }
        }
        double g90 = pct(hist, m, 0.9) / 4;
        o.blurPx = g90 > 0 ? 0.4 * level / g90 : Double.POSITIVE_INFINITY;
    }

    // ------------------------------------------------------------------------------------------------
    // shape

    /** The shape's measures, round the centre found near ({@code mx}, {@code my}) (box px), {@code phi} its long axis. */
    static void shape(Look o, boolean[] mask, float[] r, int bw, int bh, int ox, int oy, double mx, double my, double phi, double level) {
        double rough = o.longestPx / 2;
        double[] c = centre(mask, bw, bh, mx, my, Math.max(1, 0.05 * rough), o.areaPx);
        double cx = c[0], cy = c[1];
        o.cx = ox + cx;
        o.cy = oy + cy;
        o.radiusPx = reach(mask, bw, bh, cx, cy);
        double c1 = Math.cos(phi), s1 = Math.sin(phi);
        double k = o.aspect <= TILT_ASPECT ? o.aspect : 1;
        o.tiltDeg = o.aspect <= TILT_ASPECT ? Math.toDegrees(Math.acos(1 / o.aspect)) : 0;
        // the outline's radius by degree, de-tilted
        double[] rad = new double[360];
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                if (!mask[j * bw + i]) continue;
                double dx = i + 0.5 - cx, dy = j + 0.5 - cy;
                double u = dx * c1 + dy * s1, v = (-dx * s1 + dy * c1) * k;
                double rr = Math.hypot(u, v) + 0.5;
                int bin = ((int) Math.floor(Math.toDegrees(Math.atan2(v, u))) + 360) % 360;
                if (rr > rad[bin]) rad[bin] = rr;
            }
        }
        double rmax = 0;
        for (double v : rad) rmax = Math.max(rmax, v);
        int sw = Math.max(1, (int) Math.round(86 / Math.max(1, rmax)));
        double[] rs = new double[360];
        for (int j = 0; j < 360; j++) {
            double s = 0;
            for (int t = -sw; t <= sw; t++) s += rad[(j + t + 360) % 360];
            rs[j] = s / (2 * sw + 1);
        }
        o.radius = rs;
        // the angular spectrum of the shape in rings
        float[] mf = new float[bw * bh];
        for (int q = 0; q < mf.length; q++) mf[q] = mask[q] ? 1 : 0;
        int nr = Math.max(16, Math.min(64, (int) (rmax / 1.5)));
        double[] pw = new double[MMAX + 1], f = new double[360];
        double dc = 0;
        for (int i = 0; i < nr; i++) {
            double rr = rmax * (0.08 + 0.92 * (i + 0.5) / nr), mean = 0;
            for (int j = 0; j < 360; j++) {
                double u = rr * COS[j], v = rr * SIN[j] / k;
                f[j] = sample(mf, bw, bh, cx + u * c1 - v * s1 - 0.5, cy + u * s1 + v * c1 - 0.5);
                mean += f[j];
            }
            mean /= 360;
            dc += rr * mean * mean;
            for (int m = 1; m <= MMAX; m++) {
                double re = 0, im = 0;
                for (int j = 0, a = 0; j < 360; j++, a = (a + m) % 360) {
                    re += f[j] * COS[a];
                    im += f[j] * SIN[a];
                }
                pw[m] += rr * (re * re + im * im) / (360.0 * 360.0);
            }
        }
        double tot = 0, six = 0;
        for (int m = 1; m <= MMAX; m++) {
            tot += pw[m];
            if (m % 6 == 0) six += pw[m];
        }
        if (tot > 1e-4 * dc && tot > 0) {
            o.harmonic6 = six / tot;
            o.turn30 = turn(pw, tot, 30);
            o.turn60 = turn(pw, tot, 60);
            o.turn120 = turn(pw, tot, 120);
            o.turn180 = turn(pw, tot, 180);
        }
        o.sixfold = Math.max(0, o.turn60);
        // arm tips: the outline's peaks that stand out
        int tips = 0, longest = -1;
        double depth = 0;
        for (int j = 0; j < 360; j++) {
            double p = rs[j];
            if (!(p > rs[(j + 359) % 360] && p >= rs[(j + 1) % 360]) || p < 0.35 * rmax) continue;
            double lmin = p, rmin = p;
            for (int t = 1; t < 360; t++) {
                double v = rs[(j - t + 360) % 360];
                if (v > p) break;
                lmin = Math.min(lmin, v);
            }
            for (int t = 1; t < 360; t++) {
                double v = rs[(j + t) % 360];
                if (v > p) break;
                rmin = Math.min(rmin, v);
            }
            double prom = p - Math.max(lmin, rmin);
            if (prom < TIP * rmax) continue;
            tips++;
            depth += prom / rmax;
            if (longest < 0 || p > rs[longest]) longest = j;
        }
        o.tips = tips;
        o.tipDepth = tips > 0 ? depth / tips : 0;
        // the outline's bumps: its radius's harmonics that aren't six-fold
        double r0 = 0, bumps = 0;
        for (int j = 0; j < 360; j++) r0 += rad[j] > 0 ? rad[j] : rs[j];
        r0 /= 360;
        for (int m = 2; m <= 90; m++) {
            if (m % 6 == 0) continue;
            double re = 0, im = 0;
            for (int j = 0, a = 0; j < 360; j++, a = (a + m) % 360) {
                double v = rad[j] > 0 ? rad[j] : rs[j];
                re += v * COS[a];
                im += v * SIN[a];
            }
            bumps += 2 * (re * re + im * im) / (360.0 * 360.0);
        }
        o.roughness = r0 > 0 ? Math.sqrt(bumps) / r0 : 0;
        // ridges inside a plate: its brightness folded into one 60° sector, the brightest line over the median
        double ri = Double.MAX_VALUE;
        for (double v : rs) ri = Math.min(ri, v);
        if (ri >= 8) {
            double[] g = new double[60];
            for (int i = 0; i < 10; i++) {
                double rr = ri * (0.25 + 0.55 * (i + 0.5) / 10);
                for (int j = 0; j < 360; j++) {
                    double u = rr * COS[j], v = rr * SIN[j] / k;
                    g[j % 60] += Math.max(0, Math.min(1.5, sample(r, bw, bh, cx + u * c1 - v * s1 - 0.5, cy + u * s1 + v * c1 - 0.5) / level));
                }
            }
            double[] gs = g.clone();
            Arrays.sort(gs);
            o.ridges = (gs[59] - gs[30]) / 60.0;
        }
        o.spool = Math.max(spool(mask, bw, bh, cx, cy, c1, s1), spool(mask, bw, bh, cx, cy, -s1, c1));
        skeleton(o, mask, bw, bh);
        inside(o, mask, r, bw, bh, level);
        o.rime = rime(o);
        o.clump = clump(o);
        // arms: a star's (a spool's ends and a clump's odd corners aren't arms)
        o.arms = tips >= 3 && o.solidity < 0.8 && o.spool < SPOOL && o.clump < 0.5 ? tips : 0;
        if (o.arms > 0) {
            // the longest arm's way in the picture (undoing the de-tilt)
            double u = COS[longest], v = SIN[longest] / k;
            o.armAngleDeg = (Math.toDegrees(Math.atan2(u * s1 + v * c1, u * c1 - v * s1)) + 360) % 360;
        }
    }

    /** Ends this much wider than the middle: a spool (a capped column side on). */
    public static final double SPOOL = 1.6;

    /** The farthest the shape reaches from ({@code cx}, {@code cy}) (box px). */
    static double reach(boolean[] mask, int w, int h, double cx, double cy) {
        double best = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) if (mask[y * w + x]) best = Math.max(best, Math.hypot(x + 0.5 - cx, y + 0.5 - cy));
        }
        return best + 0.5;
    }

    /** The correlation of the shape with itself turned {@code deg} degrees, from its angular powers. */
    static double turn(double[] pw, double tot, int deg) {
        double s = 0;
        for (int m = 1; m < pw.length; m++) s += pw[m] * COS[(m * deg) % 360];
        return s / tot;
    }

    /** Bilinear sampling (0 outside). */
    static float sample(float[] img, int w, int h, double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double tx = x - x0, ty = y - y0;
        return (float) ((1 - ty) * ((1 - tx) * at(img, w, h, x0, y0) + tx * at(img, w, h, x0 + 1, y0))
                + ty * ((1 - tx) * at(img, w, h, x0, y0 + 1) + tx * at(img, w, h, x0 + 1, y0 + 1)));
    }

    private static float at(float[] img, int w, int h, int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h ? 0 : img[y * w + x];
    }

    /**
     * The centre: near the centroid ({@code mx}, {@code my}), within {@code reach} px, where the shape matches itself
     * turned half round best (a crystal with one arm longer than the rest has its centroid off its middle).
     */
    static double[] centre(boolean[] mask, int w, int h, double mx, double my, double reach, int area) {
        int stride = Math.max(1, (int) Math.sqrt(area / 15000.0));
        double bx = mx, by = my, best = -1;
        for (int j = -5; j <= 5; j++) {
            for (int i = -5; i <= 5; i++) {
                double cx = mx + i * reach / 5, cy = my + j * reach / 5;
                int hit = 0, tot = 0;
                for (int y = 0; y < h; y += stride) {
                    for (int x = 0; x < w; x += stride) {
                        if (!mask[y * w + x]) continue;
                        tot++;
                        int qx = (int) Math.floor(2 * cx - x - 0.5), qy = (int) Math.floor(2 * cy - y - 0.5);
                        if (qx >= 0 && qy >= 0 && qx < w && qy < h && mask[qy * w + qx]) hit++;
                    }
                }
                double s = tot > 0 ? hit / (double) tot - 0.002 * (i * i + j * j) : 0;
                if (s > best) {
                    best = s;
                    bx = cx;
                    by = cy;
                }
            }
        }
        return new double[]{bx, by};
    }

    /** The ends' cross-section over the middle's along the axis ({@code ax}, {@code ay}): a spool's ends are wider. */
    static double spool(boolean[] mask, int w, int h, double cx, double cy, double ax, double ay) {
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                double t = (x + 0.5 - cx) * ax + (y + 0.5 - cy) * ay;
                lo = Math.min(lo, t);
                hi = Math.max(hi, t);
            }
        }
        if (hi - lo < 6) return 1;
        int nb = 20;
        double[] cnt = new double[nb];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                double t = (x + 0.5 - cx) * ax + (y + 0.5 - cy) * ay;
                cnt[Math.min(nb - 1, (int) ((t - lo) / (hi - lo) * nb))]++;
            }
        }
        double l = 0, r = 0, mid = 0;
        for (int i = 0; i < 4; i++) {
            l = Math.max(l, cnt[i]);
            r = Math.max(r, cnt[nb - 1 - i]);
        }
        for (int i = 7; i <= 12; i++) mid += cnt[i];
        mid /= 6;
        return Math.min(l, r) / Math.max(1, mid);
    }

    /**
     * The skeleton (Zhang and Suen 1984) of the shape, shrunk to at most {@link #PATCH} px across: its end points that
     * reach out further than the thickness where they join (side branches and arm tips; a plate's corners and a
     * pellet's bumps don't), and the shape's thick middles.
     */
    static void skeleton(Look o, boolean[] mask, int bw, int bh) {
        int x0 = bw, y0 = bh, x1 = -1, y1 = -1;
        for (int j = 0; j < bh; j++) {
            for (int i = 0; i < bw; i++) {
                if (!mask[j * bw + i]) continue;
                x0 = Math.min(x0, i);
                x1 = Math.max(x1, i);
                y0 = Math.min(y0, j);
                y1 = Math.max(y1, j);
            }
        }
        if (x1 < 0) return;
        int f = Math.max(1, (int) Math.ceil(Math.max(x1 - x0 + 1, y1 - y0 + 1) / (double) PATCH));
        int pw = (x1 - x0) / f + 3, ph = (y1 - y0) / f + 3, n = pw * ph;
        byte[] p = new byte[n];
        for (int j = y0; j <= y1; j++) for (int i = x0; i <= x1; i++) if (mask[j * bw + i]) p[((j - y0) / f + 1) * pw + (i - x0) / f + 1] = 1;
        int[] dt = chamfer(p, pw, ph);
        double maxDt = 0;
        for (int v : dt) maxDt = Math.max(maxDt, v / 3.0);
        byte[] s = p.clone();
        thin(s, pw, ph);
        int ends = 0;
        int[] nb = new int[n];
        for (int k = 0; k < n; k++) if (s[k] != 0) nb[k] = neighbours(s, pw, k);
        int[] trace = new int[n];
        int tid = 0;
        for (int k = 0; k < n; k++) {
            if (s[k] == 0 || nb[k] != 1) continue;
            tid++;
            int cur = k;
            double len = 0;
            int junction = -1;
            boolean ok = true;
            while (true) {
                trace[cur] = tid;
                if (cur != k && nb[cur] >= 3) {
                    junction = cur;
                    break;
                }
                if (cur != k && nb[cur] == 1) break;
                int next = -1;
                double step = 0;
                for (int dy = -1; dy <= 1 && next < 0; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int q = cur + dy * pw + dx;
                        if (q < 0 || q >= n || s[q] == 0 || trace[q] == tid) continue;
                        next = q;
                        step = dx != 0 && dy != 0 ? Math.sqrt(2) : 1;
                        break;
                    }
                }
                if (next < 0) {
                    ok = false;
                    break;
                }
                len += step;
                cur = next;
            }
            if (!ok && len < 2) continue;
            if (junction < 0) {
                ends++;
                continue;
            }
            double dj = dt[junction] / 3.0, reach = len + dt[k] / 3.0 - dj;
            if (reach >= Math.max(2.0, 0.6 * dj)) ends++;
        }
        o.ends = ends;
        int arms = Math.max(1, o.tips);
        o.branching = Math.max(0, ends - o.tips) / (double) arms;
        // thick middles: the distance map's peaks near its highest, a fifth of the patch apart
        int cores = 0;
        int[] px = new int[64], py = new int[64];
        double sep = 0.2 * Math.max(pw, ph);
        for (int j = 1; j < ph - 1; j++) {
            for (int i = 1; i < pw - 1; i++) {
                int q = j * pw + i, v = dt[q];
                if (v / 3.0 < Math.max(1.5, 0.8 * maxDt)) continue;
                boolean peak = true;
                for (int dy = -1; dy <= 1 && peak; dy++) for (int dx = -1; dx <= 1; dx++) if (dt[q + dy * pw + dx] > v) peak = false;
                if (!peak) continue;
                boolean fresh = true;
                for (int t = 0; t < cores; t++) if (Math.hypot(px[t] - i, py[t] - j) < sep) fresh = false;
                if (fresh && cores < 64) {
                    px[cores] = i;
                    py[cores] = j;
                    cores++;
                }
            }
        }
        o.cores = Math.max(1, cores);
    }

    /** Set neighbours of a skeleton pixel (of 8). */
    static int neighbours(byte[] s, int w, int k) {
        return s[k - w - 1] + s[k - w] + s[k - w + 1] + s[k - 1] + s[k + 1] + s[k + w - 1] + s[k + w] + s[k + w + 1];
    }

    /** The chamfer distance (3 along, 4 diagonally: three times px) from each set pixel to the nearest unset one. */
    static int[] chamfer(byte[] m, int w, int h) {
        int n = w * h, big = 1 << 28;
        int[] d = new int[n];
        for (int k = 0; k < n; k++) d[k] = m[k] != 0 ? big : 0;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int k = y * w + x;
                if (d[k] == 0) continue;
                d[k] = Math.min(d[k], Math.min(Math.min(d[k - 1] + 3, d[k - w] + 3), Math.min(d[k - w - 1] + 4, d[k - w + 1] + 4)));
            }
        }
        for (int y = h - 2; y >= 1; y--) {
            for (int x = w - 2; x >= 1; x--) {
                int k = y * w + x;
                if (d[k] == 0) continue;
                d[k] = Math.min(d[k], Math.min(Math.min(d[k + 1] + 3, d[k + w] + 3), Math.min(d[k + w + 1] + 4, d[k + w - 1] + 4)));
            }
        }
        for (int k = 0; k < n; k++) if (d[k] >= big) d[k] = 0;
        return d;
    }

    /** Zhang and Suen's thinning (1984), in place; the picture's border must be clear. */
    static void thin(byte[] s, int w, int h) {
        Ints del = new Ints();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int pass = 0; pass < 2; pass++) {
                del.n = 0;
                for (int y = 1; y < h - 1; y++) {
                    for (int x = 1; x < w - 1; x++) {
                        int k = y * w + x;
                        if (s[k] == 0) continue;
                        int p2 = s[k - w], p3 = s[k - w + 1], p4 = s[k + 1], p5 = s[k + w + 1], p6 = s[k + w], p7 = s[k + w - 1], p8 = s[k - 1], p9 = s[k - w - 1];
                        int b = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9;
                        if (b < 2 || b > 6) continue;
                        int a = (p2 == 0 && p3 == 1 ? 1 : 0) + (p3 == 0 && p4 == 1 ? 1 : 0) + (p4 == 0 && p5 == 1 ? 1 : 0) + (p5 == 0 && p6 == 1 ? 1 : 0)
                                + (p6 == 0 && p7 == 1 ? 1 : 0) + (p7 == 0 && p8 == 1 ? 1 : 0) + (p8 == 0 && p9 == 1 ? 1 : 0) + (p9 == 0 && p2 == 1 ? 1 : 0);
                        if (a != 1) continue;
                        if (pass == 0 ? (p2 * p4 * p6 != 0 || p4 * p6 * p8 != 0) : (p2 * p4 * p8 != 0 || p2 * p6 * p8 != 0)) continue;
                        del.push(k);
                    }
                }
                for (int i = 0; i < del.n; i++) s[del.a[i]] = 0;
                changed |= del.n > 0;
            }
        }
    }

    /** How opaque and how speckled the inside is: the pixels deep in the crystal, against its brightness. */
    static void inside(Look o, boolean[] mask, float[] r, int bw, int bh, double level) {
        byte[] b = new byte[bw * bh];
        for (int k = 0; k < b.length; k++) b[k] = (byte) (mask[k] ? 1 : 0);
        int[] dt = chamfer(b, bw, bh);
        double maxDt = 0;
        for (int v : dt) maxDt = Math.max(maxDt, v / 3.0);
        // deeper than an edge's bright band reaches: thin arms have no inside to see through
        double deep = Math.max(4, 0.35 * maxDt);
        int[] hist = new int[512], band = new int[512];
        int m = 0, bn = 0;
        double sp = 0;
        for (int j = 1; j < bh - 1; j++) {
            for (int i = 1; i < bw - 1; i++) {
                int k = j * bw + i;
                double d = dt[k] / 3.0;
                if (d >= 1 && d <= 3) {
                    band[Math.max(0, Math.min(511, (int) r[k]))]++;
                    bn++;
                }
                if (d < deep) continue;
                hist[Math.max(0, Math.min(511, (int) r[k]))]++;
                double mean = (r[k - bw - 1] + r[k - bw] + r[k - bw + 1] + r[k - 1] + r[k + 1] + r[k + bw - 1] + r[k + bw] + r[k + bw + 1]) / 8.0;
                sp += Math.abs(r[k] - mean);
                m++;
            }
        }
        if (m < 30) return;
        // against the bright band just inside the outline (the edges' own glow)
        double edges = Math.max(1, Math.max(pct(band, bn, 0.9), 0.5 * level));
        o.opacity = Math.max(0, Math.min(1.2, pct(hist, m, 0.5) / edges));
        o.speckle = sp / m / edges;
    }

    /**
     * Rime, 0 to 1: a white, opaque inside where clear ice would show the cloth through it, speckled with droplets,
     * on a solid crystal broad enough to have an inside and not a column (whose inside the light runs along). A lacy
     * star's thin arms are all edge at this scale, so its rime isn't read.
     */
    static double rime(Look o) {
        if (Double.isNaN(o.opacity) || o.aspect > TILT_ASPECT || o.solidity < 0.7) return 0;
        double op = Math.max(0, Math.min(1, (o.opacity - 0.45) / 0.35));
        double sp = Math.max(0, Math.min(1, (o.speckle - 0.04) / 0.08));
        return Math.max(0, Math.min(1, 0.8 * op + 0.2 * sp));
    }

    /** Several crystals stuck together, 0 to 1: no symmetry round any one middle, lacy, more than one thick middle. */
    static double clump(Look o) {
        double asym = (1 - Math.max(0, o.turn60)) * (1 - Math.max(0, o.turn180));
        double lacy = o.solidity < 0.6 ? 1 : Math.max(0, (0.85 - o.solidity) / 0.25);
        double many = o.cores >= 2 ? 1 : 0.6;
        return Math.max(0, Math.min(1, asym * lacy * many * 1.3));
    }
}
