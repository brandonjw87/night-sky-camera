package com.brandon.nightsky;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The Halo &amp; Rainbow Hunter's camera (3.7): the back camera zoomed out as far as it goes (0.5x on the Pixel: the
 * ultrawide, through the main camera so the phone picks the lens), its lens's bend taken out so straight lines stay
 * straight and the picture is a pinhole's ({@link #fovLongDeg} across its long side), on auto exposure a stop darker
 * than usual so the bright sky round the Sun isn't burnt white. Its picture shows on the screen; twice a second a small
 * copy of it (ARGB, upright as the phone is held) goes to the listener for {@link
 * com.brandon.nightsky.processing.HaloFinder}, with when it was taken. The robots replace {@link #open} and feed
 * {@link #frame} themselves.
 */
final class HaloCamera {
    interface Listener {
        /** A small upright copy of a frame (the camera's thread: do the work there or hand it on). */
        void onFrame(Frame f);

        /** It can't go on (main thread). */
        void onProblem(String why);
    }

    /** A frame for the checker: ARGB, w x h, upright in portrait, and when it was taken (the realtime clock). */
    static final class Frame {
        int[] argb;
        int w, h;
        long realtimeNs;
        /**
         * 3.9: the tangent of the angle one of its pixels takes in the middle of the picture (so at a distance d in
         * front of the lens a pixel is about d times this across), and the lens's focus then (dioptres, 1/m: NaN unknown;
         * 0 is infinity) and its focal length (mm, NaN unknown), from the frame's capture result.
         */
        double pxTan = Double.NaN;
        float focusDiopters = Float.NaN, focalMm = Float.NaN;
    }

    /** The analysis frames' size (the long side), and the most a second. */
    static final int LONG = 320;
    static final long EVERY_MS = 450;
    /** 3.8: the zoom wanted (0: the widest), the analysis frames' long side, how often, and the exposure's offset (stops). */
    final float wantZoom;
    final int longSide;
    final long everyMs;
    final float evStops;
    /**
     * 3.9 (the Snowflake Catcher): the lens focuses as close as it goes (its macro focus where it has one), and the
     * frames are only the middle {@code cropFrac} of the picture (a square of that share of its short side) at the
     * camera's full detail: every kth pixel, k the most that keeps it {@code longSide} pixels or more (so up to twice
     * that; the Snowflake Catcher's 0.45 of 3072 is 1382). 0: the whole picture, as before.
     */
    boolean macro;
    float cropFrac;
    /** The last capture result's focus (dioptres) and focal length (mm), NaN until one comes. */
    volatile float lastFocusDiopters = Float.NaN, lastFocalMm = Float.NaN;
    /** Whether the lens's focus distance is in real dioptres: not when the camera says it's uncalibrated (any units). */
    volatile boolean focusCalibrated = true;

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    HandlerThread thread;
    Handler h;
    volatile boolean closed;
    CameraDevice device;
    CameraCaptureSession session;
    ImageReader reader;
    Surface preview;
    String cameraId;
    int sensorOrientation = 90;
    /** The zoom asked for, and the picture's angle across its long side (degrees) there. */
    float zoom = 1f;
    double fovLongDeg = 70;
    boolean straightened;
    long lastMs;

    HaloCamera(Context c, Listener l) {
        this(c, l, 0f, LONG, EVERY_MS, -1f);
    }

    /**
     * 3.8: the same camera at another zoom ({@code wantZoom}: 1 for the main camera, as the Cloud Collector uses it; 5 for
     * the telephoto, as the Plane Spotter does; 0 for the widest), its frames {@code longSide} pixels long every
     * {@code everyMs}, the exposure {@code evStops} from auto.
     */
    HaloCamera(Context c, Listener l, float wantZoom, int longSide, long everyMs, float evStops) {
        ctx = c.getApplicationContext();
        listener = l;
        this.wantZoom = wantZoom;
        this.longSide = longSide;
        this.everyMs = everyMs;
        this.evStops = evStops;
    }

    /**
     * The widest back camera: the main (logical) one, which zooms out onto the ultrawide; its zoom and angle of view. With
     * a zoom wanted, the back camera whose zoom reaches it (the logical one, which hands over to the telephoto at 5x).
     */
    void choose(CameraManager cm) throws CameraAccessException {
        if (wantZoom > 0) {
            chooseZoom(cm);
            return;
        }
        String best = null;
        float bestZoom = 99;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
            Range<Float> zr = cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            float z = zr != null ? Math.max(zr.getLower(), 0.5f) : 1f;
            if (best == null || z < bestZoom) {
                best = id;
                bestZoom = z;
            }
        }
        if (best == null) return;
        cameraId = best;
        zoom = bestZoom;
        setUp(cm.getCameraCharacteristics(best));
    }

    /** The back camera whose zoom range reaches {@link #wantZoom} (the widest range if none does: as far as it goes). */
    void chooseZoom(CameraManager cm) throws CameraAccessException {
        String best = null;
        float bestUpper = 0, bestLower = 1;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
            Range<Float> zr = cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            float lo = zr != null ? zr.getLower() : 1f, hi = zr != null ? zr.getUpper() : 1f;
            boolean reaches = lo <= wantZoom + 1e-3 && hi >= wantZoom - 1e-3;
            boolean bestReaches = best != null && bestLower <= wantZoom + 1e-3 && bestUpper >= wantZoom - 1e-3;
            if (best == null || (reaches && !bestReaches) || (reaches == bestReaches && hi > bestUpper)) {
                best = id;
                bestUpper = hi;
                bestLower = lo;
            }
        }
        if (best == null) return;
        cameraId = best;
        zoom = Math.max(bestLower, Math.min(bestUpper, wantZoom));
        setUp(cm.getCameraCharacteristics(best));
    }

    /** The angle of view at the zoom, from the lens's focal length and the sensor's size. */
    void setUp(CameraCharacteristics cc) {
        Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
        if (so != null) sensorOrientation = so;
        float[] fl = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF phys = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (fl != null && fl.length > 0 && phys != null && fl[0] > 0) {
            double longMm = Math.max(phys.getWidth(), phys.getHeight());
            // the 4:3 picture uses the sensor's whole width
            fovLongDeg = Math.toDegrees(2 * Math.atan(longMm / (2 * fl[0] * zoom)));
        }
        int[] dc = cc.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES);
        straightened = CameraRig.has(dc, CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY)
                || CameraRig.has(dc, CaptureRequest.DISTORTION_CORRECTION_MODE_FAST);
    }

    /** Opens the camera and shows its picture on {@code st}. Null if it is opening, else why it can't. */
    String open(SurfaceTexture st) {
        final CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        try {
            choose(cm);
            if (cameraId == null) return "This phone has no back camera.";
            final CameraCharacteristics cc = cm.getCameraCharacteristics(cameraId);
            Integer cal = cc.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            focusCalibrated = cal == null || cal != CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED;
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size ps = new Size(1440, 1080), ys = new Size(640, 480);
            if (map != null) {
                ps = pick(map.getOutputSizes(SurfaceTexture.class), 1920, ps);
                // a crop of the middle (3.9) at the camera's full detail: the biggest 4:3 frames there are, up to 12 MP
                ys = pick(map.getOutputSizes(ImageFormat.YUV_420_888), cropFrac > 0 ? 4096 : Math.max(800, longSide), ys);
            }
            st.setDefaultBufferSize(ps.getWidth(), ps.getHeight());
            preview = new Surface(st);
            startThread();
            reader = ImageReader.newInstance(ys.getWidth(), ys.getHeight(), ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    Image img;
                    try {
                        img = r.acquireLatestImage();
                    } catch (IllegalStateException e) {
                        return;
                    }
                    if (img == null) return;
                    try {
                        long now = SystemClock.elapsedRealtime();
                        if (!closed && now - lastMs >= everyMs) {
                            lastMs = now;
                            Image.Plane[] p = img.getPlanes();
                            frame(p[0].getBuffer(), p[0].getRowStride(), p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride(),
                                    img.getWidth(), img.getHeight(), img.getTimestamp());
                        }
                    } catch (RuntimeException e) {
                        android.util.Log.w("NightSky", "halo frame", e);
                    } finally {
                        img.close();
                    }
                }
            }, h);
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (closed) {
                        d.close();
                        return;
                    }
                    device = d;
                    session(cc);
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (device == d) device = null;
                    problem("The camera was taken by another app.");
                }

                @Override
                public void onError(CameraDevice d, int e) {
                    d.close();
                    if (device == d) device = null;
                    problem("The camera stopped (error " + e + ").");
                }
            }, h);
            return null;
        } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
            close();
            return "Could not open the camera: " + e.getMessage();
        }
    }

    /** The largest 4:3 size no wider than {@code maxW}. */
    static Size pick(Size[] sizes, int maxW, Size def) {
        if (sizes == null) return def;
        Size b = null;
        for (Size s : sizes) {
            if (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > s.getHeight() / 20 || s.getWidth() > maxW) continue;
            if (b == null || s.getWidth() > b.getWidth()) b = s;
        }
        return b != null ? b : def;
    }

    void startThread() {
        if (thread != null) return;
        thread = new HandlerThread("halo-camera");
        thread.start();
        h = new Handler(thread.getLooper());
    }

    private void session(final CameraCharacteristics cc) {
        if (closed || device == null) return;
        try {
            List<OutputConfiguration> outs = Arrays.asList(new OutputConfiguration(preview), new OutputConfiguration(reader.getSurface()));
            Executor ex = new Executor() {
                @Override
                public void execute(Runnable r) {
                    h.post(r);
                }
            };
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, ex, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (closed) {
                        s.close();
                        return;
                    }
                    session = s;
                    try {
                        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        b.addTarget(preview);
                        b.addTarget(reader.getSurface());
                        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                        int[] afs = cc.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                        b.set(CaptureRequest.CONTROL_AF_MODE, macro && CameraRig.has(afs, CaptureRequest.CONTROL_AF_MODE_MACRO)
                                ? CaptureRequest.CONTROL_AF_MODE_MACRO : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT);
                        b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom);
                        if (straightened) b.set(CaptureRequest.DISTORTION_CORRECTION_MODE, CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY);
                        // a stop darker than auto for the halos: the sky round the Sun stays below white, where they are
                        Range<Integer> cr = cc.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                        Rational step = cc.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
                        if (evStops != 0 && cr != null && step != null && step.floatValue() > 0) {
                            int k = Math.round(evStops / step.floatValue());
                            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, Math.max(cr.getLower(), Math.min(cr.getUpper(), k)));
                        }
                        s.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
                            @Override
                            public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest req, android.hardware.camera2.TotalCaptureResult r) {
                                Float fd = r.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE);
                                Float fl = r.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH);
                                if (fd != null) lastFocusDiopters = fd;
                                if (fl != null) lastFocalMm = fl;
                            }
                        }, h);
                    } catch (CameraAccessException | RuntimeException e) {
                        problem("Could not start the camera's picture: " + e.getMessage());
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    problem("The camera refused the picture streams.");
                }
            }));
        } catch (CameraAccessException | RuntimeException e) {
            problem("Could not start the camera: " + e.getMessage());
        }
    }

    /**
     * A YUV frame made into the small upright ARGB copy: every {@code k}th pixel, turned as the sensor sits in the phone
     * (camera thread).
     */
    void frame(ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v, int uvRow, int uvPix, int w, int hh, long tNs) {
        // the window of the picture taken (3.9: the middle square only, when cropping), every kth pixel of it
        int wx0 = 0, wy0 = 0, ww = w, wh = hh;
        if (cropFrac > 0) {
            int side = Math.max(16, Math.round(Math.min(w, hh) * Math.min(1f, cropFrac))) & ~1;
            wx0 = ((w - side) / 2) & ~1;
            wy0 = ((hh - side) / 2) & ~1;
            ww = side;
            wh = side;
        }
        int k = Math.max(1, Math.max(ww, wh) / longSide);
        int sw = ww / k, sh = wh / k;
        boolean side = sensorOrientation == 90 || sensorOrientation == 270;
        int ow = side ? sh : sw, oh = side ? sw : sh;
        int[] out = new int[ow * oh];
        for (int j = 0; j < sh; j++) {
            int sy = wy0 + j * k;
            for (int i = 0; i < sw; i++) {
                int sx = wx0 + i * k;
                int Y = y.get(sy * yRow + sx) & 0xff;
                int ci = (sy / 2) * uvRow + (sx / 2) * uvPix;
                int U = (u.get(ci) & 0xff) - 128, V = (v.get(ci) & 0xff) - 128;
                int r = clamp(Y + (int) (1.402f * V)), g = clamp(Y - (int) (0.344f * U + 0.714f * V)), b = clamp(Y + (int) (1.772f * U));
                int ox, oy;
                switch (sensorOrientation) {
                    case 90: ox = sh - 1 - j; oy = i; break;
                    case 180: ox = sw - 1 - i; oy = sh - 1 - j; break;
                    case 270: ox = j; oy = sw - 1 - i; break;
                    default: ox = i; oy = j; break;
                }
                out[oy * ow + ox] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        Frame f = new Frame();
        f.argb = out;
        f.w = ow;
        f.h = oh;
        f.realtimeNs = tNs;
        // a frame pixel's angle: the picture's long side spans fovLongDeg over max(w, h) camera pixels, k of them a pixel
        f.pxTan = 2 * Math.tan(Math.toRadians(fovLongDeg / 2)) * k / Math.max(w, hh);
        // a focus in made-up units can't size anything: unknown then
        f.focusDiopters = focusCalibrated ? lastFocusDiopters : Float.NaN;
        f.focalMm = lastFocalMm;
        listener.onFrame(f);
    }

    static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    void close() {
        closed = true;
        final HandlerThread t = thread;
        Runnable shut = new Runnable() {
            @Override
            public void run() {
                try {
                    if (session != null) session.close();
                } catch (RuntimeException ignored) {
                    // closing anyway
                }
                session = null;
                if (device != null) device.close();
                device = null;
                if (reader != null) reader.close();
                reader = null;
                if (preview != null) preview.release();
                preview = null;
                if (t != null) t.quitSafely();
            }
        };
        if (h != null) h.post(shut);
        else shut.run();
    }

    private void problem(final String why) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) listener.onProblem(why);
            }
        });
    }
}
