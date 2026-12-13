package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;

import com.brandon.nightsky.processing.AlbumPages;
import com.brandon.nightsky.processing.Family;
import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.TradingCards;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 3.12 trading cards: a card to show a friend, drawn {@link #W} × {@link #H} (5:7, a trading card's shape). Its face: a
 * name bar with its set's emblem and its points, its snapshot 1000 px square with its rarity's gem (3.11) and ★ if the
 * stars checked it, a foil's rainbow edge, its set and what it is, the day it was first caught, and the hunter's first
 * name in their colour. Its back: a fact, your own measurement, the days it's been seen on and its three ribbons. And the
 * Family Album's pages, {@link #PAGE_W} × {@link #PAGE_H}: a family week's, and Our winter.
 * <p>
 * One card's bitmap at a time (ARGB_8888, about 6.5 MB), drawn again in place for its other side or the next card.
 */
final class CardArt {
    static final int W = 1080, H = 1512, PAGE_W = 1080, PAGE_H = 1920;
    static final int GOLD = HuntArt.GOLD, DARK = HuntArt.DARK, LOCK = 0xFF69F0AE, NOTE = 0xFF80DEEA, SOFT = 0xFFB0BEC5, FAINT = 0xFF78909C;
    /** A foil's rainbow, round its edge. */
    static final int[] RAINBOW = {0xFFFF5252, 0xFFFFD740, 0xFF69F0AE, 0xFF40C4FF, 0xFFB388FF, 0xFFFF4081, 0xFFFF5252};
    /** The same, paler, behind dark words. */
    static final int[] PALE = {0xFFFF8A80, 0xFFFFE57F, 0xFFB9F6CA, 0xFF80D8FF, 0xFFD1C4E9, 0xFFFF80AB};

    private CardArt() {}

    /** A card's bitmap: {@code reuse} when it's still there and the right size (cleared), else a new one. */
    static Bitmap card(Bitmap reuse) {
        if (reuse != null && !reuse.isRecycled() && reuse.isMutable() && reuse.getWidth() == W && reuse.getHeight() == H) return reuse;
        return Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    }

    /** A trading card's face {@code px} wide (and 7/5 of that high), for the Hunt tab: the whole card, drawn small. */
    static Bitmap small(SkyHunt.Card c, TradingCards.Face f, Bitmap snap, boolean south, int px) {
        Bitmap b = Bitmap.createBitmap(px, Math.round(px * (float) H / W), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.scale(px / (float) W, px / (float) W);
        front(cv, c, f, snap, south);
        return b;
    }

    static Paint paint() {
        return new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    }

    // ------------------------------------------------------------------------------------------------
    // a card's face

    /**
     * Card {@code c}'s face ({@code f} says what's on it) onto {@code cv}, {@link #W} × {@link #H} (scale the canvas for
     * smaller): {@code snap} its snapshot (null: its set's emblem, big), a Moon phase as {@code south}ern skies show it.
     */
    static void front(Canvas cv, SkyHunt.Card c, TradingCards.Face f, Bitmap snap, boolean south) {
        cv.drawColor(0, PorterDuff.Mode.CLEAR);
        Paint p = paint();
        frame(cv, f.tierColour, f.isFoil, c.id.hashCode(), p);
        // the name bar: its set's emblem, its name, its points
        RectF bar = new RectF(46, 44, W - 46, 162);
        float br = bar.height() / 2;
        p.setShader(new LinearGradient(bar.left, 0, bar.right, 0, FoilArt.mix(f.tierColour, 0xFF000000, 0.5f), FoilArt.mix(f.tierColour, 0xFF000000, 0.82f),
                Shader.TileMode.CLAMP));
        cv.drawRoundRect(bar, br, br, p);
        stroke(p, 4, f.tierColour);
        cv.drawRoundRect(bar, br, br, p);
        float ex = bar.left + br, ey = bar.centerY(), er = br - 9;
        fill(p, DARK);
        cv.drawCircle(ex, ey, er, p);
        stroke(p, 4, f.tierColour);
        cv.drawCircle(ex, ey, er, p);
        HuntArt.emblem(cv, HuntArt.shape(c.set), ex, ey, er * 0.6f, GOLD, DARK, p);
        String pts = String.valueOf(f.points);
        words(p, 58, true, Color.WHITE);
        float pw = p.measureText(pts);
        words(p, 28, true, f.tierColour);
        float lw = p.measureText(" pts");
        RectF pill = new RectF(bar.right - 14 - pw - lw - 52, bar.top + 15, bar.right - 14, bar.bottom - 15);
        fill(p, 0xC8000000);
        cv.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, p);
        words(p, 58, true, Color.WHITE);
        cv.drawText(pts, pill.left + 26, ey + 21, p);
        words(p, 28, true, f.tierColour);
        cv.drawText(" pts", pill.left + 26 + pw, ey + 21, p);
        float nx = ex + er + 26;
        words(p, 64, true, Color.WHITE);
        CanvasPainter.fit(p, f.name, pill.left - 22 - nx);
        cv.drawText(f.name, nx, ey + p.getTextSize() * 0.36f, p);
        // the picture
        RectF pic = new RectF(40, 182, W - 40, 1182);
        picture(cv, pic, 30, c, f.tierColour, f.isFoil, snap, south, p);
        // its rarity, top left
        String tw = f.tier.toUpperCase(Locale.US);
        boolean two = f.rarity == Foils.Tier.RARE;
        words(p, 34, true, f.tierColour);
        p.setLetterSpacing(0.08f);
        float gw = 86 + (two ? 26 : 0) + p.measureText(tw);
        RectF gp = new RectF(pic.left + 22, pic.top + 22, pic.left + 22 + gw, pic.top + 94);
        fill(p, 0xC0000000);
        cv.drawRoundRect(gp, 36, 36, p);
        gem(cv, f.rarity, gp.left + 38, gp.centerY(), 22, f.tierColour, p);
        words(p, 34, true, f.tierColour);
        p.setLetterSpacing(0.08f);
        cv.drawText(tw, gp.left + 68 + (two ? 26 : 0), gp.centerY() + 12, p);
        p.setLetterSpacing(0);
        // the stars checked it, top right
        if (f.star) {
            float sx = pic.right - 72, sy = pic.top + 72;
            fill(p, 0xC0000000);
            cv.drawCircle(sx, sy, 48, p);
            stroke(p, 4, LOCK);
            cv.drawCircle(sx, sy, 48, p);
            fill(p, LOCK);
            cv.drawPath(HuntArt.star(sx, sy, 31, 5), p);
        }
        // a foil, bottom right
        if (f.isFoil) {
            words(p, 34, true, 0xFF1A1A1A);
            String fw = "✦ FOIL";
            float fwW = p.measureText(fw) + 52;
            RectF fp = new RectF(pic.right - 22 - fwW, pic.bottom - 22 - 68, pic.right - 22, pic.bottom - 22);
            p.setShader(new LinearGradient(fp.left, fp.top, fp.right, fp.bottom, PALE, null, Shader.TileMode.CLAMP));
            cv.drawRoundRect(fp, 34, 34, p);
            words(p, 34, true, 0xFF1A1A1A);
            cv.drawText(fw, fp.left + 26, fp.centerY() + 12, p);
        }
        // its set and number, what it is, its foil or its star
        float y = 1250;
        words(p, 31, true, GOLD);
        p.setLetterSpacing(0.1f);
        String set = f.set.toUpperCase(Locale.US);
        float numW = 0;
        if (!f.number.isEmpty()) {
            Paint q = paint();
            words(q, 30, false, FAINT);
            numW = q.measureText("No. " + f.number) + 30;
            q.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("No. " + f.number, W - 72, y, q);
        }
        CanvasPainter.fit(p, set, W - 144 - numW);
        cv.drawText(set, 72, y, p);
        p.setLetterSpacing(0);
        y += 58;
        words(p, 46, false, Color.WHITE);
        CanvasPainter.fit(p, f.about, W - 144);
        cv.drawText(f.about, 72, y, p);
        y += 50;
        if (f.isFoil) {
            words(p, 32, true, Color.WHITE);
            CanvasPainter.fit(p, f.foil, W - 144);
            p.setShader(new LinearGradient(72, 0, 72 + Math.min(W - 144, p.measureText(f.foil)), 0, PALE, null, Shader.TileMode.CLAMP));
            cv.drawText(f.foil, 72, y, p);
            p.setShader(null);
        } else if (f.star) {
            words(p, 32, false, LOCK);
            cv.drawText("★ Checked by the stars", 72, y, p);
        }
        // the hunter's first name in their colour, and the day it was caught
        stroke(p, 2, 0x40FFFFFF);
        cv.drawLine(72, 1380, W - 72, 1380, p);
        y = 1442;
        words(p, 30, false, SOFT);
        p.setTextAlign(Paint.Align.RIGHT);
        String when = f.date.isEmpty() ? "" : "Caught " + f.date;
        cv.drawText(when, W - 72, y, p);
        float whenW = p.measureText(when);
        p.setTextAlign(Paint.Align.LEFT);
        if (!f.hunter.isEmpty()) {
            fill(p, f.hunterColour);
            cv.drawCircle(88, y - 15, 15, p);
            words(p, 46, true, f.hunterColour);
            CanvasPainter.fit(p, f.hunter, W - 144 - 44 - whenW - 30);
            cv.drawText(f.hunter, 118, y, p);
        } else {
            words(p, 34, true, FAINT);
            p.setLetterSpacing(0.12f);
            cv.drawText("NIGHT SKY", 72, y, p);
            p.setLetterSpacing(0);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // its back

    /** Card {@code c}'s back onto {@code cv} ({@link #W} × {@link #H}): a fact, your measurement, the days it's been seen on, its ribbons. */
    static void back(Canvas cv, SkyHunt.Card c, TradingCards.Face f) {
        cv.drawColor(0, PorterDuff.Mode.CLEAR);
        Paint p = paint();
        frame(cv, f.tierColour, f.isFoil, c.id.hashCode() * 7, p);
        // its set's emblem, big and faint, behind it all
        HuntArt.emblem(cv, HuntArt.shape(c.set), W / 2f, H * 0.52f, 340, (f.tierColour & 0x00FFFFFF) | 0x16000000, 0x00000000, p);
        // its name, its rarity and set and number
        words(p, 68, true, Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        CanvasPainter.fit(p, f.name, W - 160);
        cv.drawText(f.name, W / 2f, 140, p);
        String sub = f.tier.toUpperCase(Locale.US) + " · " + f.set.toUpperCase(Locale.US) + (f.number.isEmpty() ? "" : " · No. " + f.number);
        words(p, 29, true, f.tierColour);
        p.setTextAlign(Paint.Align.CENTER);
        p.setLetterSpacing(0.08f);
        CanvasPainter.fit(p, sub, W - 160);
        cv.drawText(sub, W / 2f, 194, p);
        p.setLetterSpacing(0);
        p.setTextAlign(Paint.Align.LEFT);
        stroke(p, 2, 0x40FFFFFF);
        cv.drawLine(80, 228, W - 80, 228, p);
        float y = 296;
        boolean note = !f.note.isEmpty();
        // a fact
        if (!f.fact.isEmpty()) {
            kicker(cv, "A FACT", 80, y, p);
            y += 58;
            words(p, 40, false, Color.WHITE);
            for (String s : lines(p, f.fact, W - 160, note ? 6 : 8)) {
                cv.drawText(s, 80, y, p);
                y += 54;
            }
            y += 30;
        }
        // your measurement
        if (note) {
            kicker(cv, "YOUR MEASUREMENT", 80, y, p);
            y += 24;
            RectF plate = new RectF(80, y, W - 80, y + 120);
            fill(p, 0x1A80DEEA);
            cv.drawRoundRect(plate, 26, 26, p);
            stroke(p, 3, 0x9980DEEA);
            cv.drawRoundRect(plate, 26, 26, p);
            words(p, 50, true, NOTE);
            p.setTextAlign(Paint.Align.CENTER);
            CanvasPainter.fit(p, f.note, plate.width() - 56);
            cv.drawText(f.note, plate.centerX(), plate.centerY() + p.getTextSize() * 0.36f, p);
            p.setTextAlign(Paint.Align.LEFT);
            y += 120 + 70;
        }
        // the days it's been seen on, and its ribbons
        y = Math.max(y, note ? 900 : 860);
        kicker(cv, "RIBBONS", 80, y, p);
        y += 54;
        words(p, 36, false, SOFT);
        CanvasPainter.fit(p, f.days, W - 160);
        cv.drawText(f.days, 80, y, p);
        float ry = y + 136;
        for (int i = 0; i < 3; i++) {
            float rx = W / 2f + (i - 1) * 300;
            rosette(cv, rx, ry, 76, TradingCards.RIBBON_COLOURS[i], i < f.ribbons, String.valueOf(TradingCards.RIBBON_DAYS[i]), p);
            words(p, 30, i < f.ribbons, i < f.ribbons ? Color.WHITE : FAINT);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(TradingCards.RIBBON_DAYS[i] + " days", rx, ry + 182, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        words(p, 36, true, f.ribbons >= 3 ? TradingCards.RIBBON_COLOURS[2] : GOLD);
        p.setTextAlign(Paint.Align.CENTER);
        CanvasPainter.fit(p, f.next, W - 160);
        cv.drawText(f.next, W / 2f, ry + 240, p);
        p.setTextAlign(Paint.Align.LEFT);
        // whose, and where it's from
        stroke(p, 2, 0x40FFFFFF);
        cv.drawLine(80, 1380, W - 80, 1380, p);
        float fy = 1442;
        words(p, 30, false, FAINT);
        p.setTextAlign(Paint.Align.RIGHT);
        cv.drawText("Night Sky · Sky Hunt", W - 80, fy, p);
        p.setTextAlign(Paint.Align.LEFT);
        if (!f.hunter.isEmpty()) {
            fill(p, f.hunterColour);
            cv.drawCircle(96, fy - 15, 15, p);
            words(p, 42, true, f.hunterColour);
            CanvasPainter.fit(p, f.hunter + "'s card", 520);
            cv.drawText(f.hunter + "'s card", 126, fy, p);
        }
    }

    /** A ribbon: a rosette in its colour with its tails, its number of days in the middle; grey until it's earned. */
    static void rosette(Canvas cv, float cx, float cy, float r, int col, boolean earned, String label, Paint p) {
        int c = earned ? col : 0xFF2E3B44, dark = earned ? FoilArt.mix(col, 0xFF000000, 0.35f) : 0xFF232D34;
        // the tails
        Path t = new Path();
        t.moveTo(cx - r * 0.55f, cy + r * 0.2f);
        t.lineTo(cx - r * 0.95f, cy + r * 1.75f);
        t.lineTo(cx - r * 0.55f, cy + r * 1.5f);
        t.lineTo(cx - r * 0.25f, cy + r * 1.8f);
        t.lineTo(cx, cy + r * 0.3f);
        t.close();
        Path t2 = new Path();
        t2.moveTo(cx + r * 0.55f, cy + r * 0.2f);
        t2.lineTo(cx + r * 0.95f, cy + r * 1.75f);
        t2.lineTo(cx + r * 0.55f, cy + r * 1.5f);
        t2.lineTo(cx + r * 0.25f, cy + r * 1.8f);
        t2.lineTo(cx, cy + r * 0.3f);
        t2.close();
        fill(p, dark);
        cv.drawPath(t, p);
        cv.drawPath(t2, p);
        // the frilled edge
        Path frill = new Path();
        int n = 28;
        for (int i = 0; i <= n * 2; i++) {
            double a = Math.PI * i / n;
            float rr = i % 2 == 0 ? r : r * 0.9f;
            float x = cx + (float) (rr * Math.cos(a)), y = cy + (float) (rr * Math.sin(a));
            if (i == 0) frill.moveTo(x, y);
            else frill.lineTo(x, y);
        }
        frill.close();
        fill(p, c);
        cv.drawPath(frill, p);
        fill(p, dark);
        cv.drawCircle(cx, cy, r * 0.72f, p);
        fill(p, earned ? FoilArt.mix(col, 0xFFFFFFFF, 0.25f) : 0xFF37474F);
        cv.drawCircle(cx, cy, r * 0.62f, p);
        words(p, r * 0.62f, true, earned ? 0xFF1A1A1A : 0xFF607D8B);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(label, cx, cy + r * 0.22f, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    // ------------------------------------------------------------------------------------------------
    // the parts

    /**
     * A card's frame: its rarity's colour (a foil's rainbow) round the edge, the night inside with a few faint stars
     * ({@code seed} places them, the same every time).
     */
    static void frame(Canvas cv, int colour, boolean foil, int seed, Paint p) {
        RectF all = new RectF(0, 0, W, H);
        if (foil) {
            p.setShader(new SweepGradient(W / 2f, H / 2f, RAINBOW, null));
        } else {
            p.setShader(new LinearGradient(0, 0, W, H, FoilArt.mix(colour, 0xFFFFFFFF, 0.25f), FoilArt.mix(colour, 0xFF000000, 0.3f), Shader.TileMode.CLAMP));
        }
        p.setStyle(Paint.Style.FILL);
        cv.drawRoundRect(all, 58, 58, p);
        RectF in = new RectF(20, 20, W - 20, H - 20);
        p.setShader(new LinearGradient(0, in.top, 0, in.bottom, 0xFF13223A, 0xFF05080F, Shader.TileMode.CLAMP));
        cv.drawRoundRect(in, 42, 42, p);
        p.setShader(null);
        specks(cv, in, seed, 90, p);
        stroke(p, 3, (colour & 0x00FFFFFF) | 0x70000000);
        cv.drawRoundRect(new RectF(30, 30, W - 30, H - 30), 34, 34, p);
    }

    /** {@code n} faint stars in a box, placed by {@code seed}. */
    static void specks(Canvas cv, RectF box, int seed, int n, Paint p) {
        Random r = new Random(seed);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            float x = box.left + r.nextFloat() * box.width(), y = box.top + r.nextFloat() * box.height();
            float s = 1.2f + r.nextFloat() * r.nextFloat() * 3.2f;
            p.setColor(Color.argb(40 + r.nextInt(110), 255, 255, 255));
            cv.drawCircle(x, y, s, p);
        }
    }

    /**
     * A card's picture in {@code box}: its snapshot, the middle square of it (none: its set's emblem big in gold on the
     * night, or the Moon in its phase), with its rarity's edge (a foil's rainbow).
     */
    static void picture(Canvas cv, RectF box, float r, SkyHunt.Card c, int tierColour, boolean foil, Bitmap snap, boolean south, Paint p) {
        Path clip = new Path();
        clip.addRoundRect(box, r, r, Path.Direction.CW);
        cv.save();
        cv.clipPath(clip);
        if (snap != null && !snap.isRecycled()) {
            int s = Math.min(snap.getWidth(), snap.getHeight());
            Rect src = new Rect((snap.getWidth() - s) / 2, (snap.getHeight() - s) / 2, (snap.getWidth() + s) / 2, (snap.getHeight() + s) / 2);
            p.setShader(null);
            p.setColor(Color.WHITE);
            cv.drawBitmap(snap, src, box, p);
        } else {
            p.setShader(new LinearGradient(0, box.top, 0, box.bottom, 0xFF1A2D4A, 0xFF05080F, Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);
            cv.drawRect(box, p);
            p.setShader(null);
            specks(cv, box, c.id.hashCode() * 31, (int) (box.width() * box.height() / 9000), p);
            float cx = box.centerX(), cy = box.centerY(), rr = box.width() * 0.3f;
            if (c.set == SkyHunt.Set.PHASES) HuntArt.phase(cv, c.id, cx, cy, rr, GOLD, 0xFF2A2716, south, p);
            else HuntArt.emblem(cv, HuntArt.shape(c.set), cx, cy, rr, GOLD, 0xFF0F1B2D, p);
        }
        cv.restore();
        float sw = Math.max(3, box.width() * 0.01f);
        RectF e = new RectF(box.left + sw / 2, box.top + sw / 2, box.right - sw / 2, box.bottom - sw / 2);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sw);
        if (foil) p.setShader(new SweepGradient(box.centerX(), box.centerY(), RAINBOW, null));
        else {
            p.setShader(null);
            p.setColor(tierColour);
        }
        cv.drawRoundRect(e, r, r, p);
        p.setShader(null);
    }

    /** A rarity's gem round (cx, cy), about {@code r} high: a dot, a diamond, two, a star, a crown. */
    static void gem(Canvas cv, Foils.Tier t, float cx, float cy, float r, int col, Paint p) {
        fill(p, col);
        switch (t) {
            case COMMON:
                cv.drawCircle(cx, cy, r * 0.55f, p);
                break;
            case UNCOMMON:
                cv.drawPath(FoilArt.diamond(cx, cy, r), p);
                break;
            case RARE:
                cv.drawPath(FoilArt.diamond(cx, cy, r), p);
                cv.drawPath(FoilArt.diamond(cx + r * 1.15f, cy, r), p);
                break;
            case EPIC:
                cv.drawPath(HuntArt.star(cx, cy, r * 1.05f, 5), p);
                break;
            default:
                cv.drawPath(FoilArt.crown(cx, cy, r), p);
                break;
        }
    }

    /** A heading's small gold capitals. */
    static void kicker(Canvas cv, String s, float x, float y, Paint p) {
        words(p, 30, true, GOLD);
        p.setLetterSpacing(0.16f);
        cv.drawText(s, x, y, p);
        p.setLetterSpacing(0);
    }

    static void words(Paint p, float size, boolean bold, int colour) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.LEFT);
        p.setLetterSpacing(0);
        p.setTextSize(size);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        p.setColor(colour);
    }

    static void fill(Paint p, int colour) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
    }

    static void stroke(Paint p, float w, int colour) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setColor(colour);
    }

    /** {@code s} in lines no wider than {@code width}, at most {@code max} (the last cut short with "…"). */
    static List<String> lines(Paint p, String s, float width, int max) {
        List<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String w : s.trim().split("\\s+")) {
            String t = line.length() == 0 ? w : line + " " + w;
            if (line.length() == 0 || p.measureText(t) <= width) {
                line.setLength(0);
                line.append(t);
            } else {
                out.add(line.toString());
                line.setLength(0);
                line.append(w);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        if (out.size() <= max) return out;
        List<String> cut = new ArrayList<String>(out.subList(0, max));
        String last = cut.get(max - 1);
        while (last.length() > 1 && p.measureText(last + "…") > width) {
            int sp = last.lastIndexOf(' ');
            last = sp > 0 ? last.substring(0, sp) : last.substring(0, last.length() - 1);
        }
        cut.set(max - 1, last + "…");
        return cut;
    }

    // ------------------------------------------------------------------------------------------------
    // the Family Album's pages

    /** A slot's snapshot from its hunter's album, or null (the caller recycles it). */
    static Bitmap snapOf(Context ctx, List<SkyHunt> albums, int hunter, String id) {
        for (SkyHunt h : albums) {
            if (h.hunter != hunter) continue;
            SkyHunt.Caught k = h.caught.get(id);
            return k == null ? null : Hunt.snap(ctx, k, Hunt.SNAP);
        }
        return null;
    }

    /** A family week's page, {@link #PAGE_W} × {@link #PAGE_H}: the week's best card, then each hunter's row. */
    static Bitmap week(Context ctx, AlbumPages.Page pg, Family f, List<SkyHunt> albums, boolean south) {
        Bitmap b = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = paint();
        page(cv, pg.week.hashCode(), p);
        head(cv, pg.title, pg.dates, p);
        float y = 360;
        String count = pg.together + (pg.together == 1 ? " catch" : " catches") + (pg.family ? " together" : "");
        words(p, 46, true, Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(count, PAGE_W / 2f, y, p);
        p.setTextAlign(Paint.Align.LEFT);
        y += 20;
        if (pg.goalKnown) {
            String g = pg.met ? "Family goal met!" : "Family goal: " + pg.together + " of " + pg.goal;
            words(p, 38, pg.met, pg.met ? LOCK : SOFT);
            float gw = p.measureText(g), bs = pg.met && pg.patch != null ? 92 : 0;
            float gx = (PAGE_W - gw - bs - (bs > 0 ? 20 : 0)) / 2f;
            if (bs > 0) {
                Bitmap pb = HuntArt.badge(pg.patch, true, (int) bs);
                cv.drawBitmap(pb, gx, y + 4, p);
                pb.recycle();
            }
            words(p, 38, pg.met, pg.met ? LOCK : SOFT);
            cv.drawText(g, gx + bs + (bs > 0 ? 20 : 0), y + 64, p);
            y += 110;
        } else {
            y += 30;
        }
        // the week's best card, big, while there's room (one hunter or two)
        AlbumPages.Slot top = null;
        AlbumPages.Column topCol = null;
        for (AlbumPages.Column c : pg.columns) {
            for (AlbumPages.Slot s : c.all) {
                if (top == null || AlbumPages.ORDER.compare(s, top) < 0) {
                    top = s;
                    topCol = c;
                }
            }
        }
        if (top != null && pg.columns.size() <= 2) {
            kickerCentred(cv, "CARD OF THE WEEK", y + 34, p);
            float side = 420;
            RectF hero = new RectF((PAGE_W - side) / 2f, y + 60, (PAGE_W + side) / 2f, y + 60 + side);
            Bitmap s = snapOf(ctx, albums, top.hunter, top.card.id);
            tile(cv, hero, top, s, south, p);
            if (s != null) s.recycle();
            String who = top.both ? "Both saw " + AlbumPages.lower(top.card.name)
                    : (pg.family || !topCol.name.startsWith("Hunter ") ? topCol.name + "'s " : "Your ") + AlbumPages.bare(top.card.name);
            words(p, 40, true, Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            CanvasPainter.fit(p, who, PAGE_W - 160);
            cv.drawText(who, PAGE_W / 2f, hero.bottom + 56, p);
            words(p, 30, false, SOFT);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(Foils.tier(top.card).word + " · " + top.card.points + " points", PAGE_W / 2f, hero.bottom + 100, p);
            p.setTextAlign(Paint.Align.LEFT);
            y = hero.bottom + 140;
        }
        // each hunter's row
        float bottom = PAGE_H - 150;
        int n = Math.max(1, pg.columns.size());
        float blockH = Math.min(440, (bottom - y) / n);
        float tileS = Math.min(222, blockH - 140);
        float gap = (PAGE_W - 120 - 4 * tileS) / 3f;
        for (AlbumPages.Column c : pg.columns) {
            int col = c.colour | 0xFF000000;
            fill(p, col);
            cv.drawCircle(78, y + 38, 16, p);
            String right = c.score + " points · " + c.all.size() + (c.all.size() == 1 ? " catch" : " catches") + (c.more > 0 ? " · +" + c.more + " more" : "");
            words(p, 30, false, SOFT);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(right, PAGE_W - 60, y + 50, p);
            float rw = p.measureText(right);
            words(p, 46, true, col);
            String name = (!pg.family && c.name.startsWith("Hunter ") ? "Your catches" : c.name) + (c.star ? " ★" : "");
            CanvasPainter.fit(p, name, PAGE_W - 120 - 40 - rw - 30);
            cv.drawText(name, 106, y + 54, p);
            float ty = y + 80;
            if (c.shown.isEmpty()) {
                words(p, 34, false, FAINT);
                cv.drawText("Nothing caught this week yet", 60, ty + 60, p);
            }
            for (int i = 0; i < c.shown.size() && i < 4; i++) {
                AlbumPages.Slot s = c.shown.get(i);
                RectF box = new RectF(60 + i * (tileS + gap), ty, 60 + i * (tileS + gap) + tileS, ty + tileS);
                Bitmap sn = snapOf(ctx, albums, s.hunter, s.card.id);
                tile(cv, box, s, sn, south, p);
                if (sn != null) sn.recycle();
                words(p, 28, true, Color.WHITE);
                p.setTextAlign(Paint.Align.CENTER);
                String nm = SkyWindowActivity.cap(AlbumPages.bare(s.card.name));
                CanvasPainter.fit(p, nm, tileS);
                cv.drawText(nm, box.centerX(), box.bottom + 40, p);
                p.setTextAlign(Paint.Align.LEFT);
            }
            y += blockH;
        }
        foot(cv, pg.summary, p);
        return b;
    }

    /** Our winter's page, {@link #PAGE_W} × {@link #PAGE_H}: its twelve best catches across the family, and whose. */
    static Bitmap winter(Context ctx, AlbumPages.Page pg, Family f, List<SkyHunt> albums, boolean south) {
        Bitmap b = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = paint();
        page(cv, pg.dates.hashCode(), p);
        head(cv, pg.title, pg.dates, p);
        String line = pg.together + (pg.together == 1 ? " card" : " different cards") + (pg.family ? " between you" : "")
                + (pg.together > AlbumPages.WINTER ? " · the best twelve" : "");
        words(p, 40, true, Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        CanvasPainter.fit(p, line, PAGE_W - 120);
        cv.drawText(line, PAGE_W / 2f, 360, p);
        p.setTextAlign(Paint.Align.LEFT);
        if (pg.best.isEmpty()) {
            words(p, 38, false, FAINT);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("No catches between 21 December and 20 March", PAGE_W / 2f, 700, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        float tileS = 270, gapX = (PAGE_W - 120 - 3 * tileS) / 2f, rowH = 362;
        // fewer than four rows: in the middle of the room for four
        int rows = (Math.min(pg.best.size(), AlbumPages.WINTER) + 2) / 3;
        float top = 420 + (4 - Math.max(1, rows)) * rowH / 2f;
        for (int i = 0; i < pg.best.size() && i < AlbumPages.WINTER; i++) {
            AlbumPages.Slot s = pg.best.get(i);
            float x = 60 + (i % 3) * (tileS + gapX), ty = top + (i / 3) * rowH;
            RectF box = new RectF(x, ty, x + tileS, ty + tileS);
            Bitmap sn = snapOf(ctx, albums, s.hunter, s.card.id);
            tile(cv, box, s, sn, south, false, p);
            if (sn != null) sn.recycle();
            words(p, 30, true, Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            String nm = SkyWindowActivity.cap(AlbumPages.bare(s.card.name));
            CanvasPainter.fit(p, nm, tileS);
            cv.drawText(nm, box.centerX(), box.bottom + 40, p);
            // whose: each name in its colour
            List<String> names = new ArrayList<String>();
            List<Integer> cols = new ArrayList<Integer>();
            for (int id : s.hunters.isEmpty() ? java.util.Collections.singletonList(s.hunter) : s.hunters) {
                Family.Hunter h = f == null ? null : f.hunter(id);
                if (h == null || (!pg.family && h.name.isEmpty())) continue;
                names.add(TradingCards.firstName(h.label()));
                cols.add(h.colour | 0xFF000000);
            }
            words(p, 26, true, SOFT);
            float total = 0;
            for (int k = 0; k < names.size(); k++) total += p.measureText(names.get(k)) + (k > 0 ? p.measureText(" & ") : 0);
            float sc = total > tileS ? tileS / total : 1f;
            p.setTextSize(26 * sc);
            float nx = box.centerX() - Math.min(total, tileS) / 2f;
            for (int k = 0; k < names.size(); k++) {
                if (k > 0) {
                    p.setColor(SOFT);
                    cv.drawText(" & ", nx, box.bottom + 76, p);
                    nx += p.measureText(" & ");
                }
                p.setColor(cols.get(k));
                cv.drawText(names.get(k), nx, box.bottom + 76, p);
                nx += p.measureText(names.get(k));
            }
        }
        foot(cv, "", p);
        return b;
    }

    /** One catch on a page: its picture, its gem, "NEW" the week it was first caught, "BOTH SAW IT" across its foot. */
    static void tile(Canvas cv, RectF box, AlbumPages.Slot s, Bitmap snap, boolean south, Paint p) {
        tile(cv, box, s, snap, south, true, p);
    }

    /** {@link #tile}, "NEW" left off when {@code marked} is false (Our winter: every card's new to it). */
    static void tile(Canvas cv, RectF box, AlbumPages.Slot s, Bitmap snap, boolean south, boolean marked, Paint p) {
        Foils.Tier t = Foils.tier(s.card);
        float r = box.width() * 0.08f;
        picture(cv, box, r, s.card, t.colour, s.foil, snap, south, p);
        float g = box.width() * 0.075f;
        fill(p, 0xB8000000);
        boolean two = t == Foils.Tier.RARE;
        cv.drawRoundRect(new RectF(box.left + g * 0.6f, box.top + g * 0.6f, box.left + g * (two ? 3.9f : 2.8f), box.top + g * 2.8f), g * 1.1f, g * 1.1f, p);
        gem(cv, t, box.left + g * 1.7f, box.top + g * 1.7f, g * 0.75f, t.colour, p);
        if (s.fresh && marked) {
            words(p, box.width() * 0.085f, true, 0xFF1A1A1A);
            float nw = p.measureText("NEW") + g * 1.2f;
            RectF nb = new RectF(box.right - g * 0.6f - nw, box.top + g * 0.6f, box.right - g * 0.6f, box.top + g * 2.4f);
            fill(p, GOLD);
            cv.drawRoundRect(nb, nb.height() / 2, nb.height() / 2, p);
            words(p, box.width() * 0.085f, true, 0xFF1A1A1A);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("NEW", nb.centerX(), nb.centerY() + p.getTextSize() * 0.36f, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        if (s.foil) {
            // the foil's shine, still, across the picture
            Path clip = new Path();
            clip.addRoundRect(box, r, r, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom, new int[]{0x00FF4081, 0x30FF4081, 0x30FFEB3B, 0x3069F0AE,
                    0x3040C4FF, 0x30B388FF, 0x00B388FF}, null, Shader.TileMode.CLAMP));
            cv.drawRect(box, p);
            p.setShader(null);
            cv.restore();
        }
        if (s.both) {
            float h = box.height() * 0.18f;
            RectF band = new RectF(box.left + g * 0.5f, box.bottom - g * 0.5f - h, box.right - g * 0.5f, box.bottom - g * 0.5f);
            fill(p, 0xD0000000);
            cv.drawRoundRect(band, h / 2, h / 2, p);
            words(p, h * 0.5f, true, Color.WHITE);
            p.setLetterSpacing(0.08f);
            p.setTextAlign(Paint.Align.CENTER);
            CanvasPainter.fit(p, "BOTH SAW IT", band.width() - h);
            cv.drawText("BOTH SAW IT", band.centerX(), band.centerY() + p.getTextSize() * 0.36f, p);
            p.setTextAlign(Paint.Align.LEFT);
            p.setLetterSpacing(0);
        }
    }

    /** A page's night: deep blue at the top to black, faint stars. */
    static void page(Canvas cv, int seed, Paint p) {
        p.setShader(new LinearGradient(0, 0, 0, PAGE_H, 0xFF0F1D36, 0xFF03060C, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        cv.drawRect(0, 0, PAGE_W, PAGE_H, p);
        p.setShader(null);
        specks(cv, new RectF(0, 0, PAGE_W, PAGE_H), seed, 160, p);
    }

    /** A page's heading: THE FAMILY ALBUM, its title, its dates. */
    static void head(Canvas cv, String title, String dates, Paint p) {
        kickerCentred(cv, "THE FAMILY ALBUM", 112, p);
        words(p, 90, true, Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        CanvasPainter.fit(p, title, PAGE_W - 120);
        cv.drawText(title, PAGE_W / 2f, 218, p);
        words(p, 40, false, SOFT);
        p.setTextAlign(Paint.Align.CENTER);
        CanvasPainter.fit(p, dates, PAGE_W - 120);
        cv.drawText(dates, PAGE_W / 2f, 278, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    /** Small gold capitals across the middle, a sparkle each side. */
    static void kickerCentred(Canvas cv, String s, float y, Paint p) {
        words(p, 34, true, GOLD);
        p.setLetterSpacing(0.22f);
        p.setTextAlign(Paint.Align.CENTER);
        float w = p.measureText(s);
        cv.drawText(s, PAGE_W / 2f, y, p);
        p.setTextAlign(Paint.Align.LEFT);
        p.setLetterSpacing(0);
        fill(p, GOLD);
        cv.drawPath(HuntArt.star(PAGE_W / 2f - w / 2 - 40, y - 12, 15, 4), p);
        cv.drawPath(HuntArt.star(PAGE_W / 2f + w / 2 + 40, y - 12, 15, 4), p);
    }

    /** A page's foot: its summary, and where it's from. */
    static void foot(Canvas cv, String summary, Paint p) {
        if (!summary.isEmpty()) {
            words(p, 36, false, Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            CanvasPainter.fit(p, summary, PAGE_W - 120);
            cv.drawText(summary, PAGE_W / 2f, PAGE_H - 96, p);
        }
        words(p, 28, false, FAINT);
        p.setTextAlign(Paint.Align.CENTER);
        p.setLetterSpacing(0.1f);
        cv.drawText("NIGHT SKY · SKY HUNT", PAGE_W / 2f, PAGE_H - 44, p);
        p.setLetterSpacing(0);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
