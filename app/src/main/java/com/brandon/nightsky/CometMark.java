package com.brandon.nightsky;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import com.brandon.nightsky.processing.Comets;
import com.brandon.nightsky.processing.SkyWindow;

/**
 * 3.12 Comet: how the Sky Window draws a comet. A head (a dot by its brightness in a soft glow) and its tail, a fan
 * {@link SkyWindow.Item#tailDeg} long pointing straight away from the Sun: seen from here, along the great circle from the
 * Sun through the comet. Drawn in the window's own colours, so red mode's layer turns it red like everything else.
 */
final class CometMark {
    private static final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
            tail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final double[] p = new double[2];
    private static final Path fan = new Path();

    private CometMark() {
    }

    /** Draws it at x, y ({@code e}: where it is, {@code sunEnu}: the Sun's direction, both east-north-up); its radius. */
    static float draw(Canvas c, SkyWindow.Item it, float x, float y, SkyWindow.View v, double[] e, double[] sunEnu, int col, float dp) {
        int alpha = col >>> 24, rgb = col & 0x00FFFFFF;
        float r = dp * (float) Math.max(2.5, Math.min(5, 6.5 - 0.5 * (Double.isNaN(it.mag) ? 6 : it.mag)));
        // the tail: away from the Sun, across the sky
        double[] u = away(e, sunEnu);
        if (u != null) {
            double len = Math.toRadians(it.tailDeg > 0 ? it.tailDeg : 1.5);
            double[] t = {Math.cos(len) * e[0] + Math.sin(len) * u[0], Math.cos(len) * e[1] + Math.sin(len) * u[1],
                    Math.cos(len) * e[2] + Math.sin(len) * u[2]};
            if (v.project(t, p)) {
                float dx = (float) p[0] - x, dy = (float) p[1] - y, l = (float) Math.hypot(dx, dy);
                if (l > 0.5f) {
                    // a tail too short to see (zoomed out) is drawn at least 28 dp long
                    float k = Math.max(l, 28 * dp) / l;
                    float tx = x + dx * k, ty = y + dy * k, nx = -dy / l, ny = dx / l, w = 0.3f * l * k;
                    fan.reset();
                    fan.moveTo(x + nx * r * 0.9f, y + ny * r * 0.9f);
                    fan.lineTo(tx + nx * w, ty + ny * w);
                    fan.quadTo(tx + dx / l * w * 0.4f, ty + dy / l * w * 0.4f, tx - nx * w, ty - ny * w);
                    fan.lineTo(x - nx * r * 0.9f, y - ny * r * 0.9f);
                    fan.close();
                    // bright by the head, fading along it (but not to nothing: the whole tail shows)
                    tail.setShader(new LinearGradient(x, y, tx, ty, (alpha * 4 / 5) << 24 | rgb, (alpha / 6) << 24 | rgb, Shader.TileMode.CLAMP));
                    c.drawPath(fan, tail);
                }
            }
        }
        // the head: a fuzzy glow (the coma) round a dot
        glow.setColor((alpha / 3) << 24 | rgb);
        c.drawCircle(x, y, 2.2f * r, glow);
        head.setColor(col);
        c.drawCircle(x, y, r, head);
        return 2.2f * r;
    }

    /** The way across the sky from {@code e} straight away from the Sun (a unit vector square to {@code e}); null at the Sun or opposite it. */
    static double[] away(double[] e, double[] sun) {
        double ne = Math.sqrt(e[0] * e[0] + e[1] * e[1] + e[2] * e[2]), ns = Math.sqrt(sun[0] * sun[0] + sun[1] * sun[1] + sun[2] * sun[2]);
        if (ne == 0 || ns == 0) return null;
        double d = (sun[0] * e[0] + sun[1] * e[1] + sun[2] * e[2]) / (ne * ns);
        double[] w = {-(sun[0] / ns - d * e[0] / ne), -(sun[1] / ns - d * e[1] / ne), -(sun[2] / ns - d * e[2] / ne)};
        double n = Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
        if (n < 1e-6) return null;
        return new double[]{w[0] / n, w[1] / n, w[2] / n};
    }

    /** "14° up in the west-south-west" from where it is (east-north-up), as the window's other words. */
    static String whereWords(double[] e) {
        double alt = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, e[2])))), az = (Math.toDegrees(Math.atan2(e[0], e[1])) + 360) % 360;
        return (alt < -2 ? "through the Earth: " : "") + Comets.where(alt, az);
    }
}
