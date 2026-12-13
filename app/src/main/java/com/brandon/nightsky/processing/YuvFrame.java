package com.brandon.nightsky.processing;

import java.nio.ByteBuffer;

/**
 * A camera frame in YUV 4:2:0 (Camera2's YUV_420_888: full-range BT.601, the colours at half size) turned into an
 * upright picture (3.12, out of the Day tab's camera, {@code HaloCamera}). Pure Java, so the simulator tests decode
 * their camera-like frames exactly as the phone does.
 */
public final class YuvFrame {
    private YuvFrame() {}

    /** One pixel: its brightness {@code y} and colours {@code u} and {@code v} (0..255, 128 for none) as ARGB, each colour rounded to the nearest level. */
    public static int argb(int y, int u, int v) {
        int U = u - 128, V = v - 128;
        // 3.12: rounded, not cut toward zero. Cut, -0.4 and +0.4 both came out 0, so a nearly grey sky's green stuck at
        // its brightness while red and blue were a level off on one side of grey and not the other: a faint false
        // stripe in a pale sky's colours, enough to move the second rainbow a quarter of a degree in
        int r = clamp(y + Math.round(1.402f * V));
        int g = clamp(y - Math.round(0.344136f * U + 0.714136f * V));
        int b = clamp(y + Math.round(1.772f * U));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * The window {@code x0, y0} ({@code ww} x {@code wh}) of a frame, every {@code k}th pixel, turned upright for a sensor
     * mounted at {@code orientation} degrees, into {@code out}: {@code ww / k} wide and {@code wh / k} tall, or the
     * other way round when the sensor is turned a quarter. {@code yRow}: the brightness rows' stride; {@code uvRow} and
     * {@code uvPix}: the colours' row and pixel strides.
     */
    public static void upright(ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v, int uvRow, int uvPix, int x0, int y0, int ww, int wh, int k,
                               int orientation, int[] out) {
        int sw = ww / k, sh = wh / k;
        boolean side = orientation == 90 || orientation == 270;
        int ow = side ? sh : sw;
        for (int j = 0; j < sh; j++) {
            int sy = y0 + j * k;
            for (int i = 0; i < sw; i++) {
                int sx = x0 + i * k;
                int ci = (sy / 2) * uvRow + (sx / 2) * uvPix;
                int px = argb(y.get(sy * yRow + sx) & 0xff, u.get(ci) & 0xff, v.get(ci) & 0xff);
                int ox, oy;
                switch (orientation) {
                    case 90: ox = sh - 1 - j; oy = i; break;
                    case 180: ox = sw - 1 - i; oy = sh - 1 - j; break;
                    case 270: ox = j; oy = sw - 1 - i; break;
                    default: ox = i; oy = j; break;
                }
                out[oy * ow + ox] = px;
            }
        }
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }
}
