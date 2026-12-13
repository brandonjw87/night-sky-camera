package com.brandon.nightsky;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import com.brandon.nightsky.processing.SkyHunt;

/**
 * Sky Hunt's pictures (3.4), drawn: each set's emblem, a card's face (its snapshot when caught, the emblem as a
 * silhouette with a question mark when not; a Moon phase's card shows the Moon in that phase), and the badges as round
 * patches.
 */
final class HuntArt {
    static final int GOLD = 0xFFFFD54F, DARK = 0xFF0B1016, EDGE = 0xFF37474F, UNLIT = 0xFF19222A;

    private HuntArt() {}

    /** The emblem of a card's set. */
    static String shape(SkyHunt.Set s) {
        switch (s) {
            case SOLAR:
                return "planet";
            case PHASES:
                return "moon";
            case STARS:
                return "sparkle";
            case CONSTELLATIONS:
            case TOURS: // 3.11 star-hop tours: lines between stars too
                return "lines";
            case DEEP:
                return "galaxy";
            case HOLES:
                return "hole";
            case HIDDEN:
                return "xray";
            case CRAFT:
                return "dish";
            case SATS:
                return "station";
            case DAY:
                return "sun";
            case PLANES:
                return "plane";
            case CLOUDS:
                return "cloud";
            case SUNSET:
                return "sunset";
            case SNOW:
                return "snowflake";
            case RAINBOW:
                return "bow"; // the Rainbow Lab (3.10)
            // the Sun's spin (3.11)
            case SPIN:
                return "spin";
            case TRANSITS:
                // (3.11, the Plane Transit Hunter)
                return "transit";
            case DAYSTARS:
                return "planet"; // planets and stars by day (3.11)
            case VARIABLES:
                return "sparkle"; // the Demon Star (3.11): stars that change
            case LOOPS:
                return "planet"; // 3.12 Mars goes backwards
            case COMETS:
                return "comet"; // 3.12 Comet Encke: a head and its tail, not a meteor's streak
            default:
                return "meteor";
        }
    }

    /** A card's face, {@code px} square, a Moon phase as northern skies show it. */
    static Bitmap card(SkyHunt.Card c, boolean caught, boolean locked, Bitmap snap, int px) {
        return card(c, caught, locked, snap, px, false);
    }

    /**
     * A card's face, {@code px} square: its snapshot (caught), or its set's emblem dimmed with a question mark (a Moon
     * phase's card: the Moon in that phase, lit on the left while waxing if {@code south}ern skies).
     */
    static Bitmap card(SkyHunt.Card c, boolean caught, boolean locked, Bitmap snap, int px, boolean south) {
        // (no alpha: half the memory, a whole collection of them on one page; the corners are the page's black)
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.RGB_565);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFF000000);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float rr = px * 0.08f;
        RectF all = new RectF(0, 0, px, px);
        p.setColor(DARK);
        cv.drawRoundRect(all, rr, rr, p);
        if (caught && snap != null) {
            int s = Math.min(snap.getWidth(), snap.getHeight());
            Rect src = new Rect((snap.getWidth() - s) / 2, (snap.getHeight() - s) / 2, (snap.getWidth() + s) / 2, (snap.getHeight() + s) / 2);
            Path clip = new Path();
            clip.addRoundRect(all, rr, rr, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawBitmap(snap, src, all, p);
            cv.restore();
        } else {
            if (c.set == SkyHunt.Set.PHASES) {
                phase(cv, c.id, px / 2f, px * 0.44f, px * 0.28f, caught ? GOLD : 0xFF455A64, caught ? 0xFF2A2716 : UNLIT, south, p);
            } else {
                emblem(cv, shape(c.set), px / 2f, px * 0.44f, px * 0.3f, caught ? GOLD : 0xFF455A64, DARK, p);
            }
            if (!caught) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF90A4AE);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(px * 0.2f);
                cv.drawText("?", px / 2f, px * 0.92f, p);
            }
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, px * 0.025f));
        p.setColor(FoilArt.edge(c, caught)); // foils (3.11): the edge in the card's rarity colour (the lock keeps its star)
        RectF in = new RectF(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2, px - p.getStrokeWidth() / 2, px - p.getStrokeWidth() / 2);
        cv.drawRoundRect(in, rr, rr, p);
        if (caught && locked) {
            // the stars checked it: a small star in the corner
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF69F0AE);
            cv.drawPath(star(px * 0.86f, px * 0.14f, px * 0.09f, 5), p);
        }
        FoilArt.gem(cv, c, caught, px, p); // foils (3.11): the rarity gem
        return b;
    }

    /**
     * 3.12 trading cards: card {@code c}'s trading card, its face ({@code snap} its snapshot) or its back, {@code f} saying
     * what's on it, drawn 1080 × 1512 into {@code reuse} when that's still the right size (else a new bitmap): {@link CardArt}.
     */
    static Bitmap tradingCard(SkyHunt.Card c, com.brandon.nightsky.processing.TradingCards.Face f, Bitmap snap, boolean back, boolean south,
                              Bitmap reuse) {
        Bitmap b = CardArt.card(reuse);
        if (back) CardArt.back(new Canvas(b), c, f);
        else CardArt.front(new Canvas(b), c, f, snap, south);
        return b;
    }

    /** A badge: a round patch in its colour (grey until earned), the emblem in the middle. */
    static Bitmap badge(SkyHunt.Badge g, boolean earned, int px) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float c = px / 2f, r = px * 0.47f;
        int col = earned ? g.colour : 0xFF37474F;
        p.setColor(earned ? 0xFF1B1B1B : 0xFF151A1F);
        cv.drawCircle(c, c, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(px * 0.07f);
        p.setColor(col);
        cv.drawCircle(c, c, r - px * 0.04f, p);
        p.setStrokeWidth(px * 0.015f);
        p.setColor(earned ? 0xFFFFFFFF : 0xFF455A64);
        cv.drawCircle(c, c, r - px * 0.1f, p);
        emblem(cv, g.shape, c, c, px * 0.24f, earned ? col : 0xFF546E7A, earned ? 0xFF1B1B1B : 0xFF151A1F, p);
        return b;
    }

    /** How much of the Moon a phase card shows lit: 1/4 a crescent, 1/2 a quarter, 3/4 gibbous, all of it full. */
    static double litShare(String phaseId) {
        if (phaseId.endsWith("crescent")) return 0.25;
        if (phaseId.endsWith("quarter")) return 0.5;
        if (phaseId.endsWith("gibbous")) return 0.75;
        return 1;
    }

    /** Whether a phase card's Moon is waxing (growing: lit on the right in northern skies). */
    static boolean waxing(String phaseId) {
        return phaseId.startsWith("phase:waxing") || phaseId.equals("phase:first-quarter");
    }

    /**
     * The Moon in a phase card's phase, {@code r} across from (cx, cy): the dark disk in {@code unlit}, the lit part in
     * {@code col}, bounded by the limb and the terminator (a half-ellipse |1 - 2k| r across, for a share k lit).
     */
    static void phase(Canvas cv, String phaseId, float cx, float cy, float r, int col, int unlit, boolean south, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(unlit);
        cv.drawCircle(cx, cy, r, p);
        double k = litShare(phaseId);
        Path lit = new Path();
        lit.addCircle(cx, cy, r, Path.Direction.CW);
        if (k < 1) {
            boolean right = waxing(phaseId) != south;
            Path half = new Path();
            half.addRect(right ? cx : cx - r - 1, cy - r - 1, right ? cx + r + 1 : cx, cy + r + 1, Path.Direction.CW);
            lit.op(half, Path.Op.INTERSECT);
            float a = (float) Math.abs(1 - 2 * k) * r;
            if (a > 0.5f) {
                Path term = new Path();
                term.addOval(new RectF(cx - a, cy - r, cx + a, cy + r), Path.Direction.CW);
                lit.op(term, k < 0.5 ? Path.Op.DIFFERENCE : Path.Op.UNION);
            }
        }
        p.setColor(col);
        cv.drawPath(lit, p);
    }

    /** A 5-pointed (or n-pointed) star round (cx, cy). */
    static Path star(float cx, float cy, float r, int points) {
        Path s = new Path();
        for (int k = 0; k < 2 * points; k++) {
            double a = Math.PI * k / points - Math.PI / 2;
            float rr = k % 2 == 0 ? r : r * 0.42f;
            float x = cx + (float) Math.cos(a) * rr, y = cy + (float) Math.sin(a) * rr;
            if (k == 0) s.moveTo(x, y);
            else s.lineTo(x, y);
        }
        s.close();
        return s;
    }

    /** A plane seen from below, nose up, about {@code r} from its middle to its nose and wingtips (3.8: Sky Hunt, the Sky tab). */
    static Path plane(float cx, float cy, float r) {
        Path pl = new Path();
        float bw = r * 0.11f;
        // the fuselage, nose to tail
        pl.addRoundRect(new RectF(cx - bw, cy - r, cx + bw, cy + r * 0.85f), bw, bw, Path.Direction.CW);
        // the wings, swept back
        Path wing = new Path();
        wing.moveTo(cx - bw, cy - r * 0.18f);
        wing.lineTo(cx - r * 0.95f, cy + r * 0.22f);
        wing.lineTo(cx - r * 0.95f, cy + r * 0.36f);
        wing.lineTo(cx - bw, cy + r * 0.12f);
        wing.lineTo(cx + bw, cy + r * 0.12f);
        wing.lineTo(cx + r * 0.95f, cy + r * 0.36f);
        wing.lineTo(cx + r * 0.95f, cy + r * 0.22f);
        wing.lineTo(cx + bw, cy - r * 0.18f);
        wing.close();
        pl.op(wing, Path.Op.UNION);
        // the tail
        Path tail = new Path();
        tail.moveTo(cx - bw, cy + r * 0.62f);
        tail.lineTo(cx - r * 0.38f, cy + r * 0.85f);
        tail.lineTo(cx - r * 0.38f, cy + r * 0.95f);
        tail.lineTo(cx + r * 0.38f, cy + r * 0.95f);
        tail.lineTo(cx + r * 0.38f, cy + r * 0.85f);
        tail.lineTo(cx + bw, cy + r * 0.62f);
        tail.close();
        pl.op(tail, Path.Op.UNION);
        return pl;
    }

    /** An emblem round (cx, cy), about {@code r} out, in {@code col} ({@code bg} behind it, for the cut-outs). */
    static void emblem(Canvas cv, String shape, float cx, float cy, float r, int col, int bg, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(col);
        float sw = Math.max(1.5f, r * 0.12f);
        if ("star".equals(shape)) {
            cv.drawPath(star(cx, cy, r, 5), p);
        } else if ("sparkle".equals(shape)) {
            Path s = new Path();
            s.moveTo(cx, cy - r);
            s.lineTo(cx + r * 0.18f, cy - r * 0.18f);
            s.lineTo(cx + r, cy);
            s.lineTo(cx + r * 0.18f, cy + r * 0.18f);
            s.lineTo(cx, cy + r);
            s.lineTo(cx - r * 0.18f, cy + r * 0.18f);
            s.lineTo(cx - r, cy);
            s.lineTo(cx - r * 0.18f, cy - r * 0.18f);
            s.close();
            cv.drawPath(s, p);
        } else if ("planet".equals(shape) || "rings".equals(shape)) {
            float pr = "rings".equals(shape) ? r * 0.45f : r * 0.55f;
            cv.drawCircle(cx, cy, pr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            cv.save();
            cv.rotate(-20, cx, cy);
            cv.drawOval(new RectF(cx - r, cy - r * 0.32f, cx + r, cy + r * 0.32f), p);
            if ("rings".equals(shape)) cv.drawOval(new RectF(cx - r * 0.8f, cy - r * 0.22f, cx + r * 0.8f, cy + r * 0.22f), p);
            cv.restore();
        } else if ("moon".equals(shape)) {
            Path m = new Path();
            m.addCircle(cx, cy, r * 0.85f, Path.Direction.CW);
            Path cut = new Path();
            cut.addCircle(cx + r * 0.45f, cy - r * 0.15f, r * 0.75f, Path.Direction.CW);
            m.op(cut, Path.Op.DIFFERENCE);
            cv.drawPath(m, p);
        } else if ("zodiac".equals(shape)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            cv.drawCircle(cx, cy, r * 0.8f, p);
            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 12; k++) {
                double a = Math.PI * 2 * k / 12;
                cv.drawCircle(cx + (float) Math.cos(a) * r * 0.8f, cy + (float) Math.sin(a) * r * 0.8f, sw * 1.1f, p);
            }
            cv.drawCircle(cx, cy, r * 0.25f, p);
        } else if ("pole".equals(shape)) {
            cv.drawPath(star(cx, cy, r * 0.42f, 5), p);
            for (int k = 0; k < 5; k++) {
                double a = Math.PI * 2 * k / 5 - Math.PI / 2;
                cv.drawCircle(cx + (float) Math.cos(a) * r * 0.85f, cy + (float) Math.sin(a) * r * 0.85f, sw * 1.2f, p);
            }
        } else if ("lines".equals(shape)) {
            float[] xs = {-0.9f, -0.35f, 0.1f, 0.55f, 0.85f}, ys = {0.4f, -0.1f, 0.25f, -0.55f, 0.05f};
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.8f);
            for (int k = 0; k + 1 < xs.length; k++) cv.drawLine(cx + xs[k] * r, cy + ys[k] * r, cx + xs[k + 1] * r, cy + ys[k + 1] * r, p);
            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < xs.length; k++) cv.drawCircle(cx + xs[k] * r, cy + ys[k] * r, sw * 1.4f, p);
        } else if ("galaxy".equals(shape)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            RectF o1 = new RectF(cx - r, cy - r * 0.7f, cx + r * 0.6f, cy + r * 0.7f), o2 = new RectF(cx - r * 0.6f, cy - r * 0.7f, cx + r, cy + r * 0.7f);
            cv.drawArc(o1, 200, 150, false, p);
            cv.drawArc(o2, 20, 150, false, p);
            p.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx, cy, r * 0.25f, p);
        } else if ("hole".equals(shape)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 1.6f);
            cv.drawOval(new RectF(cx - r, cy - r * 0.35f, cx + r, cy + r * 0.35f), p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF000000);
            cv.drawCircle(cx, cy, r * 0.5f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.8f);
            p.setColor(col);
            cv.drawCircle(cx, cy, r * 0.55f, p);
        } else if ("xray".equals(shape)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            for (int k = 0; k < 8; k++) {
                double a = Math.PI * 2 * k / 8;
                float c0 = r * 0.35f, c1 = k % 2 == 0 ? r : r * 0.7f;
                cv.drawLine(cx + (float) Math.cos(a) * c0, cy + (float) Math.sin(a) * c0, cx + (float) Math.cos(a) * c1, cy + (float) Math.sin(a) * c1, p);
            }
            p.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx, cy, r * 0.2f, p);
        } else if ("dish".equals(shape)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 1.3f);
            cv.drawArc(new RectF(cx - r, cy - r * 1.1f, cx + r * 0.6f, cy + r * 0.5f), 30, 180, false, p);
            cv.drawLine(cx - r * 0.2f, cy - r * 0.3f, cx + r * 0.55f, cy - r * 0.9f, p);
            cv.drawLine(cx - r * 0.1f, cy + r * 0.45f, cx - r * 0.1f, cy + r, p);
            cv.drawLine(cx - r * 0.5f, cy + r, cx + r * 0.3f, cy + r, p);
        } else if ("station".equals(shape)) {
            cv.drawRect(cx - r * 0.22f, cy - r * 0.22f, cx + r * 0.22f, cy + r * 0.22f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.8f);
            cv.drawLine(cx - r, cy, cx + r, cy, p);
            p.setStyle(Paint.Style.FILL);
            for (int sd = -1; sd <= 1; sd += 2) {
                cv.drawRect(cx + sd * r * 0.5f - r * 0.18f, cy - r * 0.65f, cx + sd * r * 0.5f + r * 0.18f, cy - r * 0.08f, p);
                cv.drawRect(cx + sd * r * 0.5f - r * 0.18f, cy + r * 0.08f, cx + sd * r * 0.5f + r * 0.18f, cy + r * 0.65f, p);
            }
        } else if ("lock".equals(shape)) {
            cv.drawRoundRect(new RectF(cx - r * 0.65f, cy - r * 0.1f, cx + r * 0.65f, cy + r * 0.85f), r * 0.12f, r * 0.12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 1.4f);
            cv.drawArc(new RectF(cx - r * 0.42f, cy - r * 0.8f, cx + r * 0.42f, cy + r * 0.1f), 180, 180, false, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(bg);
            cv.drawCircle(cx, cy + r * 0.35f, r * 0.14f, p);
        } else if ("owl".equals(shape)) {
            cv.drawCircle(cx - r * 0.42f, cy - r * 0.1f, r * 0.38f, p);
            cv.drawCircle(cx + r * 0.42f, cy - r * 0.1f, r * 0.38f, p);
            p.setColor(bg);
            cv.drawCircle(cx - r * 0.42f, cy - r * 0.1f, r * 0.16f, p);
            cv.drawCircle(cx + r * 0.42f, cy - r * 0.1f, r * 0.16f, p);
            p.setColor(col);
            Path beak = new Path();
            beak.moveTo(cx - r * 0.15f, cy + r * 0.3f);
            beak.lineTo(cx + r * 0.15f, cy + r * 0.3f);
            beak.lineTo(cx, cy + r * 0.65f);
            beak.close();
            cv.drawPath(beak, p);
        } else if ("team".equals(shape)) {
            // Family Hunt (3.10), the Sky Team and the family's patches: a big star and a small one, side by side
            cv.drawPath(star(cx - r * 0.28f, cy + r * 0.12f, r * 0.68f, 5), p);
            cv.drawPath(star(cx + r * 0.55f, cy - r * 0.3f, r * 0.42f, 5), p);
        } else if ("sun".equals(shape)) {
            // the Sun (3.7): a disk and eight rays
            cv.drawCircle(cx, cy, r * 0.46f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            for (int k = 0; k < 8; k++) {
                double a = Math.PI * k / 4;
                float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                cv.drawLine(cx + c * r * 0.66f, cy + sn * r * 0.66f, cx + c * r, cy + sn * r, p);
            }
        } else if ("bow".equals(shape)) {
            // a rainbow (3.7): three arcs
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 1.1f);
            for (int k = 0; k < 3; k++) {
                float rr = r * (1f - k * 0.26f);
                cv.drawArc(new RectF(cx - rr, cy - rr * 0.8f, cx + rr, cy + rr * 1.2f), 180, 180, false, p);
            }
        } else if ("plane".equals(shape)) {
            // a plane seen from below (3.8), flying up the card
            cv.drawPath(plane(cx, cy, r), p);
        } else if ("transit".equals(shape)) {
            // a plane across the Moon (3.11, the Plane Transit Hunter): the disk, the plane's silhouette dark on it
            cv.drawCircle(cx, cy, r * 0.92f, p);
            cv.save();
            cv.rotate(-62, cx, cy);
            p.setColor(bg);
            cv.drawPath(plane(cx, cy, r * 0.62f), p);
            p.setColor(col);
            cv.restore();
        } else if ("cloud".equals(shape)) {
            // a cumulus (3.8): three heaps on a flat base
            Path cl = new Path();
            cl.addCircle(cx - r * 0.45f, cy + r * 0.12f, r * 0.38f, Path.Direction.CW);
            cl.addCircle(cx + r * 0.05f, cy - r * 0.18f, r * 0.52f, Path.Direction.CW);
            cl.addCircle(cx + r * 0.55f, cy + r * 0.15f, r * 0.35f, Path.Direction.CW);
            cl.addRect(cx - r * 0.82f, cy + r * 0.12f, cx + r * 0.9f, cy + r * 0.5f, Path.Direction.CW);
            cv.drawPath(cl, p);
        } else if ("sunset".equals(shape)) {
            // the setting Sun (3.9): half a disk, flattened, on the horizon, its rays above
            float hy = cy + r * 0.3f;
            cv.drawArc(new RectF(cx - r * 0.55f, hy - r * 0.46f, cx + r * 0.55f, hy + r * 0.46f), 180, 180, true, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            cv.drawLine(cx - r, hy + sw * 0.6f, cx + r, hy + sw * 0.6f, p);
            for (int k = 1; k < 6; k++) {
                double a = Math.PI + Math.PI * k / 6;
                float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                cv.drawLine(cx + c * r * 0.72f, hy + sn * r * 0.72f, cx + c * r * 0.98f, hy + sn * r * 0.98f, p);
            }
            cv.drawLine(cx - r * 0.7f, hy + r * 0.45f, cx + r * 0.7f, hy + r * 0.45f, p);
        } else if ("bands".equals(shape)) {
            // the Earth's shadow and the Belt of Venus (3.9): a dark band on the horizon, a lighter one over it
            cv.drawRect(cx - r, cy + r * 0.1f, cx + r, cy + r * 0.75f, p);
            int a = p.getAlpha();
            p.setAlpha(Math.max(40, a / 2));
            cv.drawRect(cx - r, cy - r * 0.55f, cx + r, cy + r * 0.1f, p);
            p.setAlpha(a);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.6f);
            cv.drawLine(cx - r, cy + r * 0.75f, cx + r, cy + r * 0.75f, p);
        } else if ("globe".equals(shape)) {
            // the Earth (3.9): a globe, its meridians and equator, and a Sun's ray to it
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            float gr = r * 0.78f;
            cv.drawCircle(cx, cy, gr, p);
            cv.drawOval(new RectF(cx - gr * 0.45f, cy - gr, cx + gr * 0.45f, cy + gr), p);
            cv.drawLine(cx - gr, cy, cx + gr, cy, p);
            cv.drawLine(cx, cy - gr, cx, cy + gr, p);
        } else if ("snowflake".equals(shape)) {
            // a stellar dendrite (3.9): six arms, each with two pairs of side branches
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            for (int k = 0; k < 6; k++) {
                double a = Math.PI / 2 + Math.PI * k / 3;
                float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                cv.drawLine(cx, cy, cx + c * r, cy - sn * r, p);
                for (float at : new float[]{0.45f, 0.72f}) {
                    float bx = cx + c * r * at, by = cy - sn * r * at, bl = r * (0.95f - at) * 0.75f;
                    for (int side = -1; side <= 1; side += 2) {
                        double b = a + side * Math.PI / 3;
                        cv.drawLine(bx, by, bx + (float) Math.cos(b) * bl, by - (float) Math.sin(b) * bl, p);
                    }
                }
            }
        } else if ("hexagon".equals(shape)) {
            // a hexagonal plate (3.9), a smaller hexagon drawn inside
            Path hx = new Path();
            for (int k = 0; k < 6; k++) {
                double a = Math.PI / 6 + Math.PI * k / 3;
                float x = cx + (float) Math.cos(a) * r * 0.9f, y = cy + (float) Math.sin(a) * r * 0.9f;
                if (k == 0) hx.moveTo(x, y);
                else hx.lineTo(x, y);
            }
            hx.close();
            cv.drawPath(hx, p);
            p.setColor(bg);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.7f);
            Path in = new Path();
            for (int k = 0; k < 6; k++) {
                double a = Math.PI / 6 + Math.PI * k / 3;
                float x = cx + (float) Math.cos(a) * r * 0.5f, y = cy + (float) Math.sin(a) * r * 0.5f;
                if (k == 0) in.moveTo(x, y);
                else in.lineTo(x, y);
            }
            in.close();
            cv.drawPath(in, p);
            p.setColor(col);
        } else if ("spin".equals(shape)) {
            // the Sun's spin (3.11): the disk with two spots, and an arrow round it the way it turns
            float dr = r * 0.62f;
            cv.drawCircle(cx, cy, dr, p);
            p.setColor(bg);
            cv.drawCircle(cx - dr * 0.3f, cy - dr * 0.18f, dr * 0.13f, p);
            cv.drawCircle(cx + dr * 0.25f, cy + dr * 0.22f, dr * 0.1f, p);
            p.setColor(col);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.8f);
            float ar = r * 0.88f;
            cv.drawArc(new RectF(cx - ar, cy - ar, cx + ar, cy + ar), 200, 250, false, p);
            // the arrow's head at the arc's end (90°, below the disk), pointing on round the way the arc goes
            p.setStyle(Paint.Style.FILL);
            Path head = new Path();
            double end = Math.toRadians(90);
            float hx = cx + (float) Math.cos(end) * ar, hy = cy + (float) Math.sin(end) * ar, hs = r * 0.2f;
            head.moveTo(hx - hs * 0.9f, hy);
            head.lineTo(hx + hs * 0.5f, hy - hs * 0.75f);
            head.lineTo(hx + hs * 0.5f, hy + hs * 0.75f);
            head.close();
            cv.drawPath(head, p);
        } else if ("flame".equals(shape)) {
            Path f = new Path();
            f.moveTo(cx, cy - r);
            f.cubicTo(cx + r * 0.9f, cy - r * 0.2f, cx + r * 0.75f, cy + r * 0.9f, cx, cy + r * 0.9f);
            f.cubicTo(cx - r * 0.75f, cy + r * 0.9f, cx - r * 0.9f, cy - r * 0.1f, cx - r * 0.2f, cy - r * 0.35f);
            f.cubicTo(cx - r * 0.15f, cy - r * 0.05f, cx, cy + r * 0.05f, cx + r * 0.05f, cy - r * 0.1f);
            f.cubicTo(cx + r * 0.2f, cy - r * 0.5f, cx, cy - r * 0.8f, cx, cy - r);
            f.close();
            cv.drawPath(f, p);
        } else if ("drop".equals(shape)) {
            // a raindrop and Descartes's ray through it (the Rainbow Lab, 3.10): in, bounced once inside, out
            float dr = r * 0.62f, dy = cy + r * 0.2f;
            Path dp = new Path();
            dp.addCircle(cx, dy, dr, Path.Direction.CW);
            dp.moveTo(cx - dr * 0.72f, dy - dr * 0.69f);
            dp.lineTo(cx, cy - r);
            dp.lineTo(cx + dr * 0.72f, dy - dr * 0.69f);
            dp.close();
            cv.drawPath(dp, p);
            p.setColor(bg);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.6f);
            cv.drawLine(cx - r, dy - dr * 0.35f, cx - dr * 0.85f, dy - dr * 0.35f, p);
            cv.drawLine(cx - dr * 0.85f, dy - dr * 0.35f, cx + dr * 0.55f, dy + dr * 0.75f, p);
            cv.drawLine(cx + dr * 0.55f, dy + dr * 0.75f, cx - dr * 0.6f, dy + dr * 0.5f, p);
            p.setColor(col);
        } else if ("waves".equals(shape)) {
            // light's waves adding up (the Rainbow Lab, 3.10): three wavy lines
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw * 0.9f);
            for (int k = -1; k <= 1; k++) {
                Path wv = new Path();
                float y0 = cy + k * r * 0.5f;
                wv.moveTo(cx - r, y0);
                for (int q = 1; q <= 24; q++) {
                    float x = cx - r + 2 * r * q / 24f;
                    wv.lineTo(x, y0 - (float) Math.sin(q * Math.PI / 6) * r * 0.18f);
                }
                cv.drawPath(wv, p);
            }
        } else if ("comet".equals(shape)) {
            // a comet (3.12): a round head low on the left and its tail fanning out up to the right, away from the
            // Sun, bright by the head and fading into the dark, so it doesn't read as a meteor's streak
            float hx = cx - r * 0.5f, hy = cy + r * 0.5f, hr = r * 0.27f, len = 1.6f;
            float dx = 0.7071f, dy = -0.7071f, nx = 0.7071f, ny = 0.7071f;
            float fx = hx + dx * r * len, fy = hy + dy * r * len, fw = r * 0.55f;
            Path t = new Path();
            t.moveTo(hx + nx * hr, hy + ny * hr);
            t.quadTo(hx + dx * r * 0.8f + nx * r * 0.32f, hy + dy * r * 0.8f + ny * r * 0.32f, fx + nx * fw, fy + ny * fw);
            t.quadTo(hx + dx * r * (len + 0.3f), hy + dy * r * (len + 0.3f), fx - nx * fw, fy - ny * fw);
            t.quadTo(hx + dx * r * 0.8f - nx * r * 0.32f, hy + dy * r * 0.8f - ny * r * 0.32f, hx - nx * hr, hy - ny * hr);
            t.close();
            p.setShader(new LinearGradient(hx, hy, hx + dx * r * (len + 0.2f), hy + dy * r * (len + 0.2f), col, bg,
                    Shader.TileMode.CLAMP));
            cv.drawPath(t, p);
            p.setShader(null);
            p.setColor(col);
            cv.drawCircle(hx, hy, hr, p);
        } else if ("rays".equals(shape)) {
            // 3.12 Sunbeams: beams fanning down from a Sun hidden behind a cloud (parallel light, seen in perspective)
            float sy = cy - r * 0.45f;
            int a = p.getAlpha();
            p.setAlpha(Math.max(60, a * 2 / 3));
            for (int k = -2; k <= 2; k++) {
                double t0 = Math.PI / 2 + k * 0.36 - 0.07, t1 = Math.PI / 2 + k * 0.36 + 0.07;
                Path b = new Path();
                b.moveTo(cx, sy);
                b.lineTo(cx + (float) Math.cos(t0) * r * 1.45f, sy + (float) Math.sin(t0) * r * 1.45f);
                b.lineTo(cx + (float) Math.cos(t1) * r * 1.45f, sy + (float) Math.sin(t1) * r * 1.45f);
                b.close();
                cv.drawPath(b, p);
            }
            p.setAlpha(a);
            Path cl = new Path();
            cl.addCircle(cx - r * 0.42f, sy + r * 0.05f, r * 0.3f, Path.Direction.CW);
            cl.addCircle(cx + r * 0.02f, sy - r * 0.2f, r * 0.4f, Path.Direction.CW);
            cl.addCircle(cx + r * 0.45f, sy + r * 0.05f, r * 0.28f, Path.Direction.CW);
            cl.addRect(cx - r * 0.72f, sy + r * 0.02f, cx + r * 0.73f, sy + r * 0.33f, Path.Direction.CW);
            cv.drawPath(cl, p);
        } else {
            // a meteor: a streak and its head
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            cv.drawLine(cx - r * 0.9f, cy - r * 0.9f, cx + r * 0.35f, cy + r * 0.35f, p);
            cv.drawLine(cx - r * 0.3f, cy - r * 0.95f, cx + r * 0.55f, cy - r * 0.1f, p);
            p.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx + r * 0.5f, cy + r * 0.5f, r * 0.25f, p);
        }
        p.setStyle(Paint.Style.FILL);
    }
}
