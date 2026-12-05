package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.CloudLook;
import com.brandon.nightsky.processing.Clouds;
import com.brandon.nightsky.processing.HaloFinder;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The Cloud Collector's measuring and naming (3.8), on simulated skies through the main camera (600 x 800, 68° across
 * the long side, as the app's analysis frames are): a clear sky's blue on the cyanometer; each of the ten kinds of
 * cloud drawn as the WMO's Atlas describes it (cumulus's separate heaps with sharp edges and darker bases, cirrus's
 * fibres, the grains of cirrocumulus under 1° across, altocumulus's masses of 1° to 5°, stratocumulus's lumps over 5°,
 * the even grey layers, the dark rain layer, a storm tower), measured and named with the forecast for the hour (and
 * the three heap-and-layer kinds by their elements' size alone, with no forecast, the Atlas's own rule); how the Sun
 * shows through (clear, a thin veil, ground glass, hidden); the forecast read from Open-Meteo's answer; the cards.
 * <p>
 * Usage: java com.brandon.nightsky.sim.CloudTest [outDir] (writes the skies as PNGs)
 */
public final class CloudTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  PASS: " : "  FAIL: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static final int W = 600, H = 800;
    static final double FOV = 68;
    public static final double F = (H / 2.0) / Math.tan(Math.toRadians(FOV / 2)), PX_PER_DEG = F * Math.tan(Math.toRadians(1));
    /** The Sun this morning: 35° up in the south-east. */
    static final double SUN_ALT = 35, SUN_AZ = 130;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/cloudtest");
        out.mkdirs();
        blue(out);
        kinds(out);
        sizes(out);
        sun(out);
        forecast();
        cards();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------
    // the camera

    /** The camera held up at {@code az}, {@code alt} (degrees), level: right, down and forward in east-north-up, as the window's view. */
    public static SkyWindow.View view(double az, double alt) {
        double a = Math.toRadians(az), e = Math.toRadians(alt);
        double[] f = {Math.sin(a) * Math.cos(e), Math.cos(a) * Math.cos(e), Math.sin(e)};
        double[] r = {Math.cos(a), -Math.sin(a), 0};
        double[] d = {f[1] * r[2] - f[2] * r[1], f[2] * r[0] - f[0] * r[2], f[0] * r[1] - f[1] * r[0]};
        return new SkyWindow.View(W, H, F, new double[]{r[0], d[0], f[0], r[1], d[1], f[1], r[2], d[2], f[2]});
    }

    static double[] enu(double alt, double az) {
        double a = Math.toRadians(az), e = Math.toRadians(alt);
        return new double[]{Math.sin(a) * Math.cos(e), Math.cos(a) * Math.cos(e), Math.sin(e)};
    }

    static HaloFinder.Sky sky(final SkyWindow.View v) {
        return new HaloFinder.Sky() {
            @Override
            public double[] dir(double x, double y) {
                return v.enuAt(x, y);
            }
        };
    }

    /** The picture measured as the app measures it (the Sun where the view puts it). */
    static CloudLook.Look measure(int[] px, SkyWindow.View v) {
        double[] sun = enu(SUN_ALT, SUN_AZ), p = new double[2];
        double sx = Double.NaN, sy = Double.NaN;
        if (v.project(sun, p)) {
            sx = p[0];
            sy = p[1];
        }
        return CloudLook.measure(px, W, H, sky(v), sun, sx, sy, PX_PER_DEG, 3);
    }

    // ------------------------------------------------------------------------------------------------
    // drawing skies

    /** What a pixel of a simulated sky holds: the cloud's cover there (0-1) and its brightness (linear). */
    public interface Layer {
        /** {@code u, v}: degrees right of and below the picture's middle; {@code e} the direction. */
        void at(double u, double v, double[] e, double[] coverAndLum);
    }

    /** The clear sky's colour (linear RGB) at a direction: {@code deep} 0 milky to 1 deep blue, paler low down. */
    static void clearSky(double[] e, double deep, double[] rgb) {
        double low = Math.exp(-Math.max(0, Math.toDegrees(Math.asin(e[2]))) / 25);
        double r = 0.12 + (0.48 - 0.12) * (1 - deep), g = 0.30 + (0.56 - 0.30) * (1 - deep), b = 0.80 - 0.05 * (1 - deep);
        rgb[0] = r + (0.55 - r) * low * 0.6;
        rgb[1] = g + (0.62 - g) * low * 0.6;
        rgb[2] = b + (0.78 - b) * low * 0.6;
    }

    /** A sky through view {@code v}: the clear sky ({@code deep}), the cloud layer over it, the Sun (a burnt disk where {@code sunDisk}), a little noise. */
    public static int[] draw(SkyWindow.View v, double deep, Layer cloud, boolean sunDisk, double sunGlow, long seed) {
        Random rnd = new Random(seed);
        int[] px = new int[W * H];
        double[] rgb = new double[3], cl = new double[2], sun = enu(SUN_ALT, SUN_AZ);
        for (int y = 0; y < H; y++) {
            double vv = Math.toDegrees(Math.atan((y + 0.5 - H / 2.0) / F));
            for (int x = 0; x < W; x++) {
                double uu = Math.toDegrees(Math.atan((x + 0.5 - W / 2.0) / F));
                double[] e = v.enuAt(x + 0.5, y + 0.5);
                clearSky(e, deep, rgb);
                double th = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, e[0] * sun[0] + e[1] * sun[1] + e[2] * sun[2]))));
                // the sky brightens toward the Sun
                double aureole = 0.35 * Math.exp(-th / 12);
                rgb[0] += aureole;
                rgb[1] += aureole;
                rgb[2] += aureole * 0.8;
                double r = rgb[0], g = rgb[1], b = rgb[2];
                if (cloud != null) {
                    cl[0] = 0;
                    cl[1] = 0;
                    cloud.at(uu, vv, e, cl);
                    double a = Math.max(0, Math.min(1, cl[0])), l = cl[1];
                    // white or grey cloud, a touch bluish; lit more toward the Sun, as a thin veil is
                    double lit = l * (1 + sunGlow * Math.exp(-th / 6));
                    r = r * (1 - a) + lit * 0.97 * a;
                    g = g * (1 - a) + lit * 0.985 * a;
                    b = b * (1 - a) + lit * 1.02 * a;
                }
                if (sunDisk && th < 0.6) r = g = b = 40;
                int rr = clamp(DayTest.srgb(r) + noise(rnd)), gg = clamp(DayTest.srgb(g) + noise(rnd)), bb = clamp(DayTest.srgb(b) + noise(rnd));
                px[y * W + x] = 0xFF000000 | rr << 16 | gg << 8 | bb;
            }
        }
        return px;
    }

    /** The sensor's noise after the phone's own noise reduction: under a level. */
    static int noise(Random rnd) {
        return (int) Math.round(rnd.nextGaussian() * 0.8);
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    // value noise, its fractal sum, and cells (the distance to the nearest of a jittered grid of points)

    static double hash(int x, int y, int seed) {
        long h = x * 374761393L + y * 668265263L + seed * 982451653L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    static double value(double x, double y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double tx = x - x0, ty = y - y0;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        double a = hash(x0, y0, seed), b = hash(x0 + 1, y0, seed), c = hash(x0, y0 + 1, seed), d = hash(x0 + 1, y0 + 1, seed);
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
    }

    static double fbm(double x, double y, int seed, int octaves) {
        double s = 0, amp = 1, norm = 0, f = 1;
        for (int k = 0; k < octaves; k++) {
            s += amp * value(x * f, y * f, seed + k * 101);
            norm += amp;
            amp *= 0.5;
            f *= 2;
        }
        return s / norm;
    }

    /** The distance (in cells) to the nearest point of a grid of points each jittered within its cell. */
    static double cells(double x, double y, int seed) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double best = 9;
        for (int dj = -1; dj <= 1; dj++) {
            for (int di = -1; di <= 1; di++) {
                int cx = xi + di, cy = yi + dj;
                double px = cx + 0.2 + 0.6 * hash(cx, cy, seed), py = cy + 0.2 + 0.6 * hash(cx, cy, seed + 7);
                best = Math.min(best, Math.hypot(x - px, y - py));
            }
        }
        return best;
    }

    static double smooth(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** A layer of rounded elements {@code spacingDeg} apart (cirrocumulus, altocumulus, stratocumulus): brightness from {@code dark} at their edges to {@code bright} in their middles; gaps of thinner cloud ({@code gap} cover) between. */
    public static Layer elements(final double spacingDeg, final double dark, final double bright, final double gap, final int seed) {
        return new Layer() {
            @Override
            public void at(double u, double v, double[] e, double[] o) {
                double c = cells(u / spacingDeg, v / spacingDeg, seed);
                double in = 1 - smooth(0.25, 0.62, c);
                o[0] = gap + (1 - gap) * in;
                o[1] = dark + (bright - dark) * in + 0.03 * (fbm(u / (spacingDeg * 0.4), v / (spacingDeg * 0.4), seed + 3, 2) - 0.5);
            }
        };
    }

    /** Cumulus: separate heaps on blue, sharp-edged, bright tops and darker flat bases. {@code base}: the bases' brightness. */
    static Layer heaps(final double base, final double top, final int seed) {
        final double[][] h = {{-14, -16, 7}, {12, -2, 9}, {-8, 15, 6}, {16, 22, 5}, {-20, 4, 4}};
        return new Layer() {
            @Override
            public void at(double u, double v, double[] e, double[] o) {
                for (double[] q : h) {
                    // a heap: a flat-bottomed mound with a lumpy outline
                    double du = (u - q[0]) / q[2], dv = (v - q[1]) / q[2];
                    if (dv > 0.55) continue;
                    double rough = 0.18 * (fbm(u / 2.2, v / 2.2, seed, 3) - 0.5);
                    double d = Math.hypot(du, dv * 1.15) + rough;
                    if (d > 1.02) continue;
                    double edge = 1 - smooth(0.97, 1.01, d);
                    o[0] = Math.max(o[0], edge);
                    // darker toward the base (lower in the sky: further down the picture)
                    double t = smooth(-1, 0.55, dv);
                    o[1] = top + (base - top) * t + 0.05 * (fbm(u / 1.5, v / 1.5, seed + 9, 3) - 0.5);
                }
            }
        };
    }

    /** Cirrus: hair-like streaks along {@code angleDeg}, soft-edged, thin and white, in patches over the blue. */
    static Layer fibres(final double angleDeg, final int seed) {
        final double c = Math.cos(Math.toRadians(angleDeg)), s = Math.sin(Math.toRadians(angleDeg));
        return new Layer() {
            @Override
            public void at(double u, double v, double[] e, double[] o) {
                double along = u * c + v * s, across = -u * s + v * c;
                double streaks = fbm(along / 14, across / 0.9, seed, 3);
                double patch = fbm(u / 22, v / 22, seed + 5, 2);
                double a = smooth(0.48, 0.75, streaks) * smooth(0.40, 0.62, patch);
                o[0] = 0.95 * a;
                o[1] = 0.72;
            }
        };
    }

    /** An even layer: cover {@code cover}, brightness {@code lum} with a gentle unevenness {@code spread} over {@code scaleDeg}. */
    static Layer sheet(final double cover, final double lum, final double spread, final double scaleDeg, final int seed) {
        return new Layer() {
            @Override
            public void at(double u, double v, double[] e, double[] o) {
                o[0] = cover;
                o[1] = lum * (1 + spread * (fbm(u / scaleDeg, v / scaleDeg, seed, 3) - 0.5) * 2);
            }
        };
    }

    // ------------------------------------------------------------------------------------------------

    static void blue(File out) throws Exception {
        System.out.println("== how blue: the cyanometer");
        SkyWindow.View v = view(250, 60);
        int[] deep = draw(v, 1.0, null, false, 0, 1);
        CloudLook.Look l = measure(deep, v);
        DayTest.writePng(new File(out, "blue-deep.png"), deep, W, H);
        check("a clear sky: no cloud", l.cover < 0.02, String.format(Locale.US, "%.3f", l.cover));
        check("a deep blue sky: 25 or more on the cyanometer", l.cyan >= 25, String.format(Locale.US, "%.1f", l.cyan));
        int[] milky = draw(v, 0.15, null, false, 0, 2);
        CloudLook.Look m = measure(milky, v);
        DayTest.writePng(new File(out, "blue-milky.png"), milky, W, H);
        check("a pale, milky sky: under 16, and still no cloud", m.cyan < 16 && m.cover < 0.02, String.format(Locale.US, "%.1f, cover %.3f", m.cyan, m.cover));
        check("de Saussure's words", Clouds.cyanWords(l.cyan).contains("cyanometer") && Clouds.cyanWords(l.cyan).contains("Humboldt"), Clouds.cyanWords(l.cyan));
        check("its middle's height read (60°)", Math.abs(l.centreAltDeg - 60) < 0.5, String.format(Locale.US, "%.1f", l.centreAltDeg));
    }

    static Clouds.Weather weather(double low, double mid, double high, double rain, double cape) {
        Clouds.Weather w = new Clouds.Weather();
        w.low = low;
        w.mid = mid;
        w.high = high;
        w.rain = rain;
        w.cape = cape;
        w.tempC = 18;
        w.dewC = 10;
        return w;
    }

    static String top3(List<Clouds.Guess> g) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < Math.min(3, g.size()); k++) sb.append(k > 0 ? ", " : "").append(g.get(k).genus.abbr).append(String.format(Locale.US, " %.1f", g.get(k).points));
        return sb.toString();
    }

    static String looks(CloudLook.Look l) {
        return String.format(Locale.US, "cover %.2f, el %.2f° (peak %.1f), fib %.2f, shade %.2f, even %.2f, edges %.2f, sun %s", l.cover, l.elementDeg,
                l.elementPeak, l.fibrous, l.shading, l.evenness, l.edges, l.sun);
    }

    /** Each kind drawn, measured and named with the forecast for the hour. */
    static void kinds(File out) throws Exception {
        System.out.println("== the ten kinds, with the forecast");
        SkyWindow.View v = view(250, 60);
        Object[][] cases = {
                {"cu", heaps(0.33, 0.86, 11), weather(30, 0, 0, 0, 200), false, "cumulus: separate heaps, sharp edges, darker bases"},
                {"sc", elements(14, 0.20, 0.55, 0.85, 12), weather(90, 10, 0, 0, 50), false, "stratocumulus: grey lumps over 5°"},
                {"st", sheet(1, 0.27, 0.02, 30, 13), weather(100, 0, 0, 0, 0), false, "stratus: an even grey layer"},
                {"ns", sheet(1, 0.11, 0.12, 12, 14), weather(90, 95, 0, 2.5, 0), false, "nimbostratus: dark grey, rain falling"},
                {"ac", elements(4.6, 0.38, 0.78, 0.8, 15), weather(0, 70, 10, 0, 0), false, "altocumulus: masses 1° to 5° across"},
                {"as", sheet(1, 0.36, 0.03, 20, 16), weather(0, 95, 30, 0, 0), false, "altostratus: an even grey sheet"},
                {"ci", fibres(30, 17), weather(0, 0, 45, 0, 0), false, "cirrus: fibres, soft edges"},
                {"cc", elements(0.9, 0.58, 0.72, 0.85, 18), weather(0, 0, 60, 0, 0), false, "cirrocumulus: grains under 1°"},
                {"cs", sheet(0.86, 0.66, 0.03, 25, 19), weather(0, 0, 100, 0, 0), true, "cirrostratus: a milky veil, a halo"},
                {"cb", heaps(0.07, 0.86, 20), weather(60, 30, 20, 3, 2500), false, "cumulonimbus: very dark bases, storm weather"},
        };
        for (Object[] c : cases) {
            String id = (String) c[0];
            int[] px = draw(v, 0.9, (Layer) c[1], false, 0, id.hashCode());
            DayTest.writePng(new File(out, "kind-" + id + ".png"), px, W, H);
            CloudLook.Look l = measure(px, v);
            List<Clouds.Guess> g = Clouds.guess(l, (Clouds.Weather) c[2], (Boolean) c[3]);
            boolean first = g.get(0).genus.id.equals(id);
            check(c[4] + ": named first", first, top3(g) + " · " + looks(l));
        }
    }

    /** Cirrocumulus, altocumulus and stratocumulus by the size of their elements alone (the Atlas's 1° and 5°), with no forecast. */
    static void sizes(File out) throws Exception {
        System.out.println("== the elements' size, with no forecast (the Atlas's 1° and 5°)");
        SkyWindow.View v = view(250, 60);
        double[][] want = {{0.9, 0.58, 0.72}, {4.6, 0.38, 0.78}, {14, 0.20, 0.55}};
        String[] ids = {"cc", "ac", "sc"};
        for (int k = 0; k < 3; k++) {
            double spacing = want[k][0];
            int[] px = draw(v, 0.9, elements(spacing, want[k][1], want[k][2], 0.85, 30 + k), false, 0, 40 + k);
            DayTest.writePng(new File(out, "size-" + ids[k] + ".png"), px, W, H);
            CloudLook.Look l = measure(px, v);
            double el = l.elementDeg, truth = spacing / 2;
            check(String.format(Locale.US, "elements %.1f° apart: about %.2f° across", spacing, truth), !Double.isNaN(el) && el > truth / 1.6 && el < truth * 1.6,
                    String.format(Locale.US, "%.2f° (peak %.1f)", el, l.elementPeak));
            List<Clouds.Guess> g = Clouds.guess(l, null, false);
            check("  named " + ids[k] + " first from the picture alone", g.get(0).genus.id.equals(ids[k]), top3(g));
        }
        // a cloud seen low (the Atlas's sizes hold only above 30°): the size rule isn't used
        SkyWindow.View low = view(250, 18);
        int[] px = draw(low, 0.9, elements(0.9, 0.58, 0.72, 0.85, 35), false, 0, 45);
        CloudLook.Look l = measure(px, low);
        List<Clouds.Guess> g = Clouds.guess(l, null, false);
        double cc = 0;
        for (Clouds.Guess q : g) if (q.genus.id.equals("cc")) cc = q.points;
        check("grains seen only 18° up: no size points (the rule is for clouds over 30° up)", cc < 1.5, String.format(Locale.US, "cirrocumulus %.1f", cc));
    }

    /** How the Sun shows through. */
    static void sun(File out) throws Exception {
        System.out.println("== the Sun through the cloud");
        // the camera turned to the Sun, 10° above it
        SkyWindow.View v = view(SUN_AZ, SUN_ALT + 10);
        int[] clear = draw(v, 0.9, null, true, 0, 50);
        CloudLook.Look a = measure(clear, v);
        DayTest.writePng(new File(out, "sun-clear.png"), clear, W, H);
        check("a clear sky: the Sun burnt white, clear", a.sun == CloudLook.Sun.CLEAR, String.valueOf(a.sun));
        int[] veil = draw(v, 0.9, sheet(0.86, 0.66, 0.03, 25, 51), true, 0.6, 51);
        CloudLook.Look b = measure(veil, v);
        DayTest.writePng(new File(out, "sun-veil.png"), veil, W, H);
        check("a thin veil: burnt white with cloud all round it (thin)", b.sun == CloudLook.Sun.THIN, String.valueOf(b.sun));
        List<Clouds.Guess> gb = Clouds.guess(b, null, true);
        check("  a veil, the Sun through it and a halo: cirrostratus", gb.get(0).genus.id.equals("cs"), top3(gb));
        int[] glass = draw(v, 0.9, sheet(1, 0.34, 0.02, 20, 52), false, 0.9, 52);
        CloudLook.Look c = measure(glass, v);
        DayTest.writePng(new File(out, "sun-ground-glass.png"), glass, W, H);
        check("altostratus: the Sun a dim glow with no edge (ground glass)", c.sun == CloudLook.Sun.GROUND_GLASS, String.valueOf(c.sun));
        List<Clouds.Guess> gc = Clouds.guess(c, weather(0, 90, 40, 0, 0), false);
        check("  named altostratus", gc.get(0).genus.id.equals("as"), top3(gc));
        int[] thick = draw(v, 0.9, sheet(1, 0.12, 0.1, 12, 53), false, 0, 53);
        CloudLook.Look d = measure(thick, v);
        check("thick, dark cloud: the Sun hidden", d.sun == CloudLook.Sun.HIDDEN, String.valueOf(d.sun));
        SkyWindow.View away = view(250, 60);
        CloudLook.Look e = measure(draw(away, 0.9, null, false, 0, 54), away);
        check("the camera turned away: the Sun not in view", e.sun == CloudLook.Sun.NOT_IN_VIEW, String.valueOf(e.sun));
    }

    static final String OPEN_METEO = "{\"latitude\":39.0,\"longitude\":-77.1,\"hourly\":{\"time\":[1764939600,1764943200,1764946800],"
            + "\"cloud_cover_low\":[10,20,30],\"cloud_cover_mid\":[0,5,70],\"cloud_cover_high\":[80,60,40],\"precipitation\":[0,0,0.4],"
            + "\"cape\":[0,120,900],\"temperature_2m\":[12.5,14.0,15.5],\"dew_point_2m\":[2.5,4.0,9.5]}}";

    static void forecast() {
        System.out.println("== the forecast for the hour");
        // 1764943200 is 14:00 UTC on 5 December 2025: a quarter past is in that hour
        Clouds.Weather w = Clouds.weatherFromOpenMeteo(OPEN_METEO, 1764943200_000L + 15 * 60_000L);
        check("the hour's cloud by height, rain, CAPE, temperature and dew point", w != null && w.low == 20 && w.mid == 5 && w.high == 60 && w.cape == 120
                && w.tempC == 14.0 && w.dewC == 4.0, w == null ? "null" : String.format(Locale.US, "%.0f/%.0f/%.0f", w.low, w.mid, w.high));
        check("cumulus would start 125 m up for each degree: 1,250 m", w != null && Math.abs(w.cumulusBaseM() - 1250) < 1e-6,
                w == null ? "" : String.format(Locale.US, "%.0f m", w.cumulusBaseM()));
        check("in words", w != null && Clouds.weatherWords(w).contains("high cloud 60%") && Clouds.weatherWords(w).contains("1,250 m"),
                w == null ? "" : Clouds.weatherWords(w));
        check("an hour more than 3 hours away: none", Clouds.weatherFromOpenMeteo(OPEN_METEO, 1764946800_000L + 5 * 3600_000L) == null, "");
        check("a forecast without the cloud by height (an older one): none", Clouds.weatherFromOpenMeteo("{\"hourly\":{\"time\":[1764943200]}}",
                1764943200_000L) == null || Clouds.weatherWords(Clouds.weatherFromOpenMeteo("{\"hourly\":{\"time\":[1764943200]}}", 1764943200_000L)).isEmpty(), "");
        check("broken text: none", Clouds.weatherFromOpenMeteo("{not json", 0) == null, "");
    }

    static void cards() throws Exception {
        System.out.println("== the cards");
        com.brandon.nightsky.processing.BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Sky sky = SkyWindow.sky(new SkyWindow.Catalogue(stars), MoonshotTest.utc(2026, 12, 5, 15, 0), 39.0, -77.1, true);
        SkyHunt.Deck d = SkyHunt.deck(sky, stars);
        boolean all = true;
        StringBuilder missing = new StringBuilder();
        for (Clouds.Genus g : Clouds.ALL) {
            if (d.get(g.card()) == null) {
                all = false;
                missing.append(g.card()).append(' ');
            }
        }
        check("each of the ten kinds has its card in the deck", all, missing.toString());
        check("and a deep blue sky's", d.get("sky:blue") != null, "");
        SkyHunt h = new SkyHunt();
        long t = MoonshotTest.utc(2026, 12, 5, 15, 0);
        for (Clouds.Genus g : Clouds.ALL) h.caught(d, d.get(g.card()), t, false, java.util.TimeZone.getTimeZone("America/New_York"), null);
        check("all ten: the Cloud Atlas badge, and Three Layers", h.badges.containsKey("atlas") && h.badges.containsKey("layers"), h.badges.keySet().toString());
    }
}
