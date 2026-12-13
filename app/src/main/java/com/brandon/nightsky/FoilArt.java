package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.brandon.nightsky.processing.Foils;
import com.brandon.nightsky.processing.SkyHunt;

/**
 * Rare Sky foils and rarity gems (3.11), drawn: every card's face gets its rarity's gem in the corner and an edge in its
 * colour ({@link Foils.Tier}); a foil gets a rainbow sheen over its face. The faces are RGB_565 bitmaps (half the memory,
 * a whole album on one page), so the sheen is a see-through layer over the picture, not in it: still in the album and on
 * the catch's banner, moving as the phone tilts in the card's own view (the game rotation vector, listened to only while
 * that view is open and on screen).
 */
final class FoilArt {
    private FoilArt() {}

    /** A card's edge: its rarity's colour, dimmed while it's still out there. */
    static int edge(SkyHunt.Card c, boolean caught) {
        int col = Foils.tier(c).colour;
        return caught ? col : mix(col, 0xFF263238, 0.55f);
    }

    /** {@code a} with {@code f} of {@code b} in it. */
    static int mix(int a, int b, float f) {
        int r = Math.round(Color.red(a) * (1 - f) + Color.red(b) * f), g = Math.round(Color.green(a) * (1 - f) + Color.green(b) * f);
        int bl = Math.round(Color.blue(a) * (1 - f) + Color.blue(b) * f);
        return Color.rgb(r, g, bl);
    }

    /** The rarity's gem in the top left corner of a face {@code px} across: a dot, a diamond, two, a star, a crown. */
    static void gem(Canvas cv, SkyHunt.Card c, boolean caught, int px, Paint p) {
        Foils.Tier t = Foils.tier(c);
        float r = Math.max(3f, px * 0.07f), cx = px * 0.15f, cy = px * 0.15f;
        boolean two = t == Foils.Tier.RARE;
        // a dark patch under it, so it shows on a bright snapshot
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setColor(0xB0000000);
        float w = two ? r * 2.6f : r * 1.5f;
        cv.drawRoundRect(new RectF(cx - r * 1.5f, cy - r * 1.5f, cx - r * 1.5f + 2 * w, cy + r * 1.5f), r * 1.5f, r * 1.5f, p);
        p.setColor(caught ? t.colour : mix(t.colour, 0xFF263238, 0.4f));
        switch (t) {
            case COMMON:
                cv.drawCircle(cx, cy, r * 0.55f, p);
                break;
            case UNCOMMON:
                cv.drawPath(diamond(cx, cy, r), p);
                break;
            case RARE:
                cv.drawPath(diamond(cx, cy, r), p);
                cv.drawPath(diamond(cx + r * 1.15f, cy, r), p);
                break;
            case EPIC:
                cv.drawPath(HuntArt.star(cx, cy, r * 1.05f, 5), p);
                break;
            default:
                cv.drawPath(crown(cx, cy, r), p);
                break;
        }
    }

    /** A diamond about {@code r} high. */
    static Path diamond(float cx, float cy, float r) {
        Path d = new Path();
        d.moveTo(cx, cy - r);
        d.lineTo(cx + r * 0.62f, cy);
        d.lineTo(cx, cy + r);
        d.lineTo(cx - r * 0.62f, cy);
        d.close();
        return d;
    }

    /** A crown: a band and three points. */
    static Path crown(float cx, float cy, float r) {
        Path d = new Path();
        float w = r * 1.05f, h = r * 0.9f;
        d.moveTo(cx - w, cy + h * 0.7f);
        d.lineTo(cx - w, cy - h * 0.55f);
        d.lineTo(cx - w * 0.45f, cy);
        d.lineTo(cx, cy - h);
        d.lineTo(cx + w * 0.45f, cy);
        d.lineTo(cx + w, cy - h * 0.55f);
        d.lineTo(cx + w, cy + h * 0.7f);
        d.close();
        return d;
    }

    /** A foil's sheen over a face shown in {@code iv} (an album's cell, the catch's banner), or none for a card that isn't one. */
    static void sheen(ImageView iv, SkyHunt.Caught k) {
        iv.setForeground(Foils.isFoil(k) ? new Sheen() : null);
    }

    /** A card's face in its own view: a foil's with the sheen that moves as the phone tilts; anything else as it is. */
    static View inCard(Context ctx, ImageView iv, SkyHunt.Caught k) {
        if (!Foils.isFoil(k)) return iv;
        FrameLayout f = new FrameLayout(ctx);
        f.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.addView(new Tilt(ctx), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return f;
    }

    /** The window's ring over a foil: its colour going round the rainbow every few seconds. */
    static int ring(long nowMs) {
        return Color.HSVToColor(new float[]{(nowMs % 3000) / 3000f * 360, 0.45f, 1f});
    }

    /** The words over the window's ring: "+40", "✦ Foil! +55", or "✦ Eclipse!" (for the badge only, no points). */
    static String ringWords(SkyHunt.Aim a, int worth) {
        if (a == null || a.foil == null) return "+" + worth;
        return (Foils.ring(a) + (worth > 0 ? "+" + worth : "")).trim();
    }

    /**
     * Bands of the rainbow across a face, see-through, at a slant, and three small sparkles; {@link #shift} (0 to 1)
     * slides the bands and twinkles the sparkles.
     */
    static final class Sheen extends Drawable {
        float shift = 0.5f;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int[] BANDS = {0x00FF4081, 0x50FF4081, 0x50FFEB3B, 0x5069F0AE, 0x5040C4FF, 0x50B388FF, 0x00B388FF};
        private static final float[][] SPARKS = {{0.78f, 0.24f, 0.07f}, {0.28f, 0.7f, 0.05f}, {0.7f, 0.8f, 0.04f}};
        private int alpha = 255;
        private Shader bands;
        private final Rect bandsFor = new Rect();
        private float bandsShift = Float.NaN;
        private final RectF box = new RectF();

        @Override
        public void draw(Canvas cv) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            if (bands == null || !b.equals(bandsFor) || shift != bandsShift) {
                float off = (shift - 0.5f) * w * 1.6f;
                bands = new LinearGradient(b.left + off, b.top, b.left + off + w * 0.9f, b.top + h * 0.9f, BANDS, null, Shader.TileMode.MIRROR);
                bandsFor.set(b);
                bandsShift = shift;
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(bands);
            p.setAlpha(alpha);
            float rr = w * 0.08f;
            box.set(b);
            cv.drawRoundRect(box, rr, rr, p);
            p.setShader(null);
            for (int i = 0; i < SPARKS.length; i++) {
                float[] s = SPARKS[i];
                double tw = 0.5 + 0.5 * Math.sin(shift * 9 + i * 2.1);
                p.setColor(Color.argb((int) Math.round(alpha * (0.35 + 0.6 * tw)), 255, 255, 255));
                cv.drawPath(HuntArt.star(b.left + s[0] * w, b.top + s[1] * h, s[2] * w * (float) (0.6 + 0.4 * tw), 4), p);
            }
        }

        @Override
        public void setAlpha(int a) {
            alpha = a;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            p.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * The sheen over a foil in its own view, sliding as the phone tilts: the game rotation vector (no compass, so no
     * jumps), listened to only while this view is on screen. Without that sensor it stays still.
     */
    static final class Tilt extends View implements SensorEventListener {
        private final Sheen sheen = new Sheen();
        private final SensorManager sm;
        private final Sensor sensor;
        private boolean listening;
        private final float[] rot = new float[9], ori = new float[3];
        private float pitch0 = Float.NaN, roll0, shown = 0.5f;

        Tilt(Context ctx) {
            super(ctx);
            sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            sensor = sm != null ? sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) : null;
            setForeground(sheen);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            listen(getWindowVisibility() == VISIBLE);
        }

        @Override
        protected void onDetachedFromWindow() {
            listen(false);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onWindowVisibilityChanged(int v) {
            super.onWindowVisibilityChanged(v);
            listen(v == VISIBLE && isAttachedToWindow());
        }

        private void listen(boolean on) {
            if (sm == null || sensor == null || on == listening) return;
            listening = on;
            if (on) {
                pitch0 = Float.NaN;
                sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
            } else {
                sm.unregisterListener(this);
            }
        }

        @Override
        public void onSensorChanged(SensorEvent e) {
            SensorManager.getRotationMatrixFromVector(rot, e.values);
            SensorManager.getOrientation(rot, ori);
            if (Float.isNaN(pitch0)) {
                // the way it's held when the card opens: the sheen in the middle
                pitch0 = ori[1];
                roll0 = ori[2];
            }
            float want = 0.5f + 0.9f * (ori[2] - roll0) / (float) (Math.PI / 2) + 0.5f * (ori[1] - pitch0) / (float) (Math.PI / 2);
            want = Math.max(-1f, Math.min(2f, want));
            // a little smoothing, so it glides rather than shakes
            shown += (want - shown) * 0.3f;
            if (Math.abs(sheen.shift - shown) > 0.002f) {
                sheen.shift = shown;
                sheen.invalidateSelf();
                invalidate();
            }
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {
        }
    }
}
