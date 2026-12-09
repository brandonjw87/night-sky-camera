package com.brandon.nightsky;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.DayStack;
import com.brandon.nightsky.processing.MoonFinder;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SkyWindow;
import com.brandon.nightsky.processing.SunLock;

import java.nio.ShortBuffer;

/**
 * Planets and stars by day (3.11): the 5x's frames into {@link DayStack}, for {@link MoonCamera#DAYPOINT}. Each frame is
 * put back where the sky is by the phone's turns from its gyro (smooth from frame to frame, but with no idea where north
 * is) and the sky's own turn, so a planet stays at one place in the stack; where the target should be in it comes from
 * the compass (put right if something showed how far out it was: {@link CompassFix}). The stack works on the middle of
 * the picture, {@link #CROP_W} x {@link #CROP_H} pixels (9° by 7°), so a phone keeps up with 30 frames a second; half
 * that each way if it can't.
 * <p>
 * The Moon, when it should be in the picture, is looked for every {@link #MOON_EVERY} frames: found, it shows how far out
 * the compass is (its place is known to a fraction of a degree), and nothing where it is in the stack is taken for the
 * target. The screen sets what it knows from any thread; the frames come on the camera's.
 */
final class DayPointer {
    /** The middle of the frame the stack works on (RAW px: a quarter of the 5x's picture). */
    static final int CROP_W = 2048, CROP_H = 1536;
    /** The stack's time a frame (ms, the first 30 frames' average) past which the crop is halved each way. */
    static final double SLOW_MS = 40;
    /** The phone turned this far from where the stack started (degrees): it's pointed somewhere else, so the stack starts again. */
    static final double RESTART_DEG = 3;
    /** Every this many frames the Moon is looked for, when it could be in the picture. */
    static final int MOON_EVERY = 15;
    /** The close-up's side (superpixels: 48 is half a degree). */
    static final int CLOSE_SIDE = 48;

    // what the screen says (any thread)

    /** The phone's turns by time (the game rotation vector: smooth, its north anywhere), and its bearings by the compass (true north, not put right). Times on the sensors' clock (ns). */
    final SkyWindow.Readings turns = new SkyWindow.Readings(), bearings = new SkyWindow.Readings();
    /** The target's direction now (east-north-up; null: unknown), its contrast and the frames perfect sums would need ({@link com.brandon.nightsky.processing.DayGuide}). */
    volatile double[] target;
    volatile double contrast = Double.NaN, frames = Double.NaN;
    /** How far from where it should be a find may be (degrees), and the compass's error to put right (degrees; NaN: none known). */
    volatile double nearDeg = VenusActivity.NEAR_DEG, compassFix = Double.NaN;
    volatile double latDeg;
    /** The Moon's direction now (null: down, or too near the Sun) and its radius (degrees). */
    volatile double[] moon;
    volatile double moonRadiusDeg = 0.26;
    /** Start again from nothing at the next frame (a new target, the compass put right). */
    volatile boolean restart;

    /** What it knows now: a copy for the screen. */
    static final class Look {
        /** Waiting for the phone's turn sensor (no frames used yet). */
        boolean waiting;
        boolean found, still;
        /** Looks (chunks) done, frames into this one and its length; frames in all. */
        int looks, inLook, lookLen, frames;
        /** How sure (times the sky's grain), its light against a pixel of sky, the strongest light near where it should be. */
        double snr, c, bestNear;
        /** The light found: its direction now (east-north-up, by the compass as it was put right then), and the compass's error it shows (degrees). */
        double[] dir;
        double compassErr = Double.NaN;
        /** The Moon found in the picture this time: the compass's error it shows (degrees; NaN: not this time). */
        double moonErr = Double.NaN;
        String why = "";
        /** The close-up round the light found (or where it should be): ARGB, side x side. */
        int[] closeUp;
        int side;
    }

    // the stack (camera thread)

    private DayStack stack;
    private int cropX, cropY, cropW, cropH, cropMaxW = CROP_W, cropMaxH = CROP_H;
    private double fPx, arcsecPerPx = Double.NaN;
    private long t0Ns, lastNs;
    /** The camera's bearings at the stack's first frame: by the gyro, by the compass, by the compass put right; the gyro's world into east-north-up. */
    private double[] game0, comp0, true0, g2e;
    private double[] target0;
    private double predX, predY;
    private long addNs;
    private int addN, frameNo;
    private boolean waiting = true;
    private double[] dir;
    private double compassErr = Double.NaN, moonErr = Double.NaN;

    /** A frame (camera thread): {@code midNs} the middle of its exposure on the sensors' clock. False: not used (no turn readings yet). */
    boolean frame(ShortBuffer raw, int rowStride, int w, int h, long midNs, SensorSpec spec, double arcsec) {
        frameNo++;
        double[] game = turns.at(midNs), comp = bearings.at(midNs);
        if (game == null || comp == null || Double.isNaN(arcsec) || arcsec <= 0) {
            waiting = true;
            return false;
        }
        waiting = false;
        lastNs = midNs;
        int so = spec.sensorOrientation;
        double[] camGame = SkyWindow.cameraToEnu(game, so), camComp = SkyWindow.cameraToEnu(comp, so);
        if (stack == null || restart || Rot.angle(Rot.mul(Rot.transpose(game0), camGame)) / Astro.DEG > RESTART_DEG) {
            start(w, h, midNs, camGame, camComp, spec, arcsec);
        }
        double cx = (w - 1) / 2.0 - cropX, cy = (h - 1) / 2.0 - cropY;
        double[] sky = Rot.mul(Rot.transpose(g2e), Rot.mul(DayStack.skyTurn(latDeg, (midNs - t0Ns) * 1e-9), g2e));
        double[] map = DayStack.turnMap(game0, camGame, sky, fPx, cx, cy);
        ShortBuffer view = raw.duplicate();
        view.position(cropY * rowStride + cropX);
        long t = System.nanoTime();
        DayStack.Result r = stack.add(view.slice(), rowStride, map);
        addNs += System.nanoTime() - t;
        if (++addN == 30) {
            if (addNs / 30e6 > SLOW_MS && cropMaxW > 512) {
                // too slow for 30 frames a second: half the crop each way from the next frame
                cropMaxW /= 2;
                cropMaxH /= 2;
                restart = true;
            }
            addN = 0;
            addNs = 0;
        }
        if (r.found) found(r, w, h);
        double[] m = moon;
        if (m != null && frameNo % MOON_EVERY == 0) moonLock(raw, rowStride, w, h, camComp, spec, map, m);
        return true;
    }

    boolean found() {
        return stack != null && stack.result().found;
    }

    /** A fresh stack from this frame: the crop, the bearings it starts from, and where the target should be in it. */
    private void start(int w, int h, long tNs, double[] camGame, double[] camComp, SensorSpec spec, double arcsec) {
        restart = false;
        int cw = Math.min(w, cropMaxW) & ~1, ch = Math.min(h, cropMaxH) & ~1;
        if (stack == null || cw != cropW || ch != cropH) {
            cropW = cw;
            cropH = ch;
            stack = new DayStack(cropW, cropH, spec);
        } else {
            stack.reset();
        }
        // even, so the colour pattern stays as the sensor's
        cropX = ((w - cropW) / 2) & ~1;
        cropY = ((h - cropH) / 2) & ~1;
        arcsecPerPx = arcsec;
        fPx = 206264.8 / arcsec;
        t0Ns = tNs;
        game0 = camGame;
        comp0 = camComp;
        double fx = compassFix;
        true0 = Double.isNaN(fx) ? camComp : Rot.mul(SunLock.turn(fx), camComp);
        g2e = Rot.mul(camComp, Rot.transpose(camGame));
        double[] tg = target;
        target0 = tg == null ? null : tg.clone();
        dir = null;
        compassErr = Double.NaN;
        stack.clearMasks();
        stack.setChunk(DayStack.chunkFor(frames));
        double ppd = 3600 / (2 * arcsec);
        double[] px = target0 == null ? null : DayStack.pixel(Rot.mulVec(Rot.transpose(true0), target0), fPx, (w - 1) / 2.0, (h - 1) / 2.0);
        if (px == null) {
            // nowhere known (or behind): anything small and steady, anywhere in the crop
            predX = stack.width() / 2.0;
            predY = stack.height() / 2.0;
            stack.setPrediction(predX, predY, ppd, 90, Double.NaN);
        } else {
            predX = DayStack.superOf(px[0] - cropX);
            predY = DayStack.superOf(px[1] - cropY);
            stack.setPrediction(predX, predY, ppd, nearDeg, contrast);
        }
    }

    /** The light the stack is sure of: its direction now, and the compass's error it shows. */
    private void found(DayStack.Result r, int w, int h) {
        double px = DayStack.rawOf(r.x) + cropX, py = DayStack.rawOf(r.y) + cropY;
        double[] cam = DayStack.ray(px, py, fPx, (w - 1) / 2.0, (h - 1) / 2.0);
        double[] byCompass = Rot.mulVec(comp0, cam), put = Rot.mulVec(true0, cam);
        // where it was when the stack started, and the sky has turned since
        dir = Rot.mulVec(DayStack.skyTurn(latDeg, (lastNs - t0Ns) * 1e-9), put);
        if (target0 != null) compassErr = MoonGeo.norm180((Astro.azimuth(target0) - Astro.azimuth(byCompass)) / Astro.DEG);
    }

    /** The Moon in the picture: the compass's error it shows, and a mask where it is in the stack. */
    private void moonLock(ShortBuffer raw, int rowStride, int w, int h, double[] camComp, SensorSpec spec, double[] map, double[] m) {
        double fx = compassFix;
        double[] cam = Double.isNaN(fx) ? camComp : Rot.mul(SunLock.turn(fx), camComp);
        double[] px = DayStack.pixel(Rot.mulVec(Rot.transpose(cam), m), fPx, (w - 1) / 2.0, (h - 1) / 2.0);
        // the compass may be some degrees out: look if it could be in the picture
        double margin = (Double.isNaN(fx) ? VenusActivity.NEAR_DEG : 3) * 3600 / arcsecPerPx;
        if (px == null || px[0] < -margin || px[1] < -margin || px[0] > w + margin || px[1] > h + margin) return;
        double rPx = moonRadiusDeg * 3600 / arcsecPerPx;
        MoonFinder.Spot s = MoonFinder.find(raw, rowStride, w, h, spec, rPx, null, 0);
        if (s == null || !s.ok || Math.abs(s.r / rPx - 1) > 0.3) return;
        double[] byCompass = Rot.mulVec(camComp, DayStack.ray(s.x, s.y, fPx, (w - 1) / 2.0, (h - 1) / 2.0));
        moonErr = MoonGeo.norm180((Astro.azimuth(m) - Astro.azimuth(byCompass)) / Astro.DEG);
        double[] inv = Rot.inverse(map);
        if (inv == null) return;
        double[] at = DayStack.map(inv, DayStack.superOf(s.x - cropX), DayStack.superOf(s.y - cropY));
        stack.addMask(at[0], at[1], 0.75 * rPx + 8);
    }

    /** A copy of what it knows, for the screen (camera thread); the Moon's error is told once. */
    Look look(boolean closeUp) {
        Look l = new Look();
        l.waiting = waiting;
        if (stack != null) {
            DayStack.Result r = stack.result();
            l.found = r.found;
            l.still = r.still;
            l.looks = r.chunks;
            l.inLook = r.inChunk;
            l.lookLen = r.chunk;
            l.frames = r.frames;
            l.snr = r.snr;
            l.c = r.c;
            l.bestNear = r.bestNear;
            l.why = r.why;
            if (closeUp && r.chunks > 0) {
                double x = r.found ? r.x : predX, y = r.found ? r.y : predY;
                float[] z = stack.closeUp(x, y, CLOSE_SIDE);
                if (z != null) {
                    l.closeUp = grey(z, CLOSE_SIDE);
                    l.side = CLOSE_SIDE;
                }
            }
        }
        l.dir = dir;
        l.compassErr = compassErr;
        l.moonErr = moonErr;
        moonErr = Double.NaN;
        return l;
    }

    /** The stack's patch as a picture: the sky grey, a light standing out of it white (each place's light in grain units). */
    static int[] grey(float[] z, int side) {
        float top = 6;
        for (float v : z) if (v == v && v > top) top = v;
        int[] out = new int[side * side];
        for (int i = 0; i < out.length; i++) {
            float v = z[i];
            int g = v != v ? 0 : (int) Math.max(0, Math.min(255, 60 + 195 * (v + 2) / (top + 2)));
            out[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
        return out;
    }
}
