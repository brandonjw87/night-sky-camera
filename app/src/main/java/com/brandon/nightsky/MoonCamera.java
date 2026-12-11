package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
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
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;

import com.brandon.nightsky.processing.FocusModel;
import com.brandon.nightsky.processing.FocusSweep;
import com.brandon.nightsky.processing.JupiterGeo;
import com.brandon.nightsky.processing.JupiterMeter;
import com.brandon.nightsky.processing.MoonFinder;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.MoonLook;
import com.brandon.nightsky.processing.MoonMeter;
import com.brandon.nightsky.processing.MoonStack;
import com.brandon.nightsky.processing.PointFinder;
import com.brandon.nightsky.processing.SensorSpec;
import com.brandon.nightsky.processing.SunGeo;
import com.brandon.nightsky.processing.SunSafety;

import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * The Moonshot's camera (3.0): the Pixel's 5x telephoto, its RAW frames at up to 30 a second, and what each frame
 * does on the way in. It finds the Moon in the whole frame, then follows it; sets the exposure on the Moon's bright
 * parts ({@link MoonMeter}); focuses by stepping the lens and keeping the sharpest ({@link FocusSweep} scoring
 * {@link MoonStack#sharpness}); and, for a burst, copies the few hundred pixels around the Moon out of every frame
 * with the phone's tilt (from the gravity sensor) at that moment, for {@link MoonStack}.
 * <p>
 * The telephoto: a camera of its own if Android lists one, else the longest lens inside the main (logical) camera
 * opened as a physical camera, else the main camera zoomed to 5x. Camera callbacks and every frame's work run on a
 * thread of their own; the listener hears on the main thread. The robots replace {@link #open} and {@link #close}
 * and feed {@link #frame} themselves.
 * <p>
 * Jupiter's moons (3.2) on the same lens: Jupiter found as the brightest small light ({@link PointFinder}), its
 * exposure from the brightest of a few frames ({@link JupiterMeter}: a shaken frame reads low), focused on how
 * gathered its light is, then two bursts: Jupiter's own ({@link #JUPITER_BURST} frames) and the moons', 16 times the
 * light ({@link #MOONS} frames), taken as the Moon's glow frames are, in the {@link Stage#GLOW} stage.
 * <p>
 * By day (3.7): the Sun through a solar filter ({@link #SUN}: found, metered and focused as the Moon is, from the
 * shortest exposure up), and Venus in a blue sky ({@link #VENUS}: found as Jupiter is, once the sky's own exposure puts
 * it at a fifth of the range). In every mode a frame at the shortest exposure with a Sun's disk burnt white in it
 * ({@link SunSafety}) stops the camera at once: no filter, or the Sun where the Moon was meant to be.
 */
final class MoonCamera {
    interface Listener {
        /** About ten times a second while the picture shows (main thread). */
        void onLive(Live live);

        /** A burst is in (main thread). */
        void onBurst(Burst b);

        /** It can't go on (main thread). */
        void onProblem(String why);
    }

    enum Stage { OPENING, SEARCHING, METERING, FOCUSING, READY, SHOOTING, GLOW }

    /**
     * What the 5x is pointed at: the Moon, Jupiter, the Sun through a filter (3.7), Venus by day (3.7), or the low Sun at
     * sunset or sunrise (3.9, the Sunset Lab: no bare-Sun stop, since low down the air itself dims it; its screen keeps
     * the camera shut while the Sun is high, and a Sun still burnt white at the shortest exposure isn't measured).
     */
    static final int MOON = 0, JUPITER = 1, SUN = 2, VENUS = 3, SUNSET = 4;
    /**
     * Planets and stars by day (3.11): a point too faint for one frame, found by adding frames up ({@link DayPointer},
     * {@link com.brandon.nightsky.processing.DayStack}): the sky metered to {@link #DAY_SKY}, the stabiliser off (the
     * gyro says where each frame went), the bare-Sun stop as Venus's.
     */
    static final int DAYPOINT = 5;
    /** Planets and stars by day (3.11): the sky's level (share of the range: its grain shows least against a point there), and its band. */
    static final double DAY_SKY = 0.40, DAY_SKY_LO = 0.25, DAY_SKY_HI = 0.55;
    /** Planets and stars by day (3.11): the 5x's focus kept under this and the camera's id, each time it's found on the Moon, Jupiter, Venus or the Sun. */
    static final String DAY_FOCUS = "5x|";
    /**
     * The Sunset Lab's watch for the last of the Sun (3.9): the frames kept (the last five seconds), and how long the Sun
     * is followed after it's lost from view (a second and a half: the green flash is in the last sliver's last moments).
     */
    static final int WATCH_KEEP = 150, WATCH_LOST = 45;
    /** The start of the problem said when the Sun came through unfiltered: the camera has stopped. */
    static final String TOO_BRIGHT = "TOO_BRIGHT: ";
    /** Frames in a row at the shortest exposure with the bare Sun in them before the camera stops (a tenth of a second). */
    static final int BARE_FRAMES = 3;
    /**
     * Searching for the Sun (3.7): frames shot as asked at each exposure before the next, 4 times longer, is tried. At the
     * shortest a filtered Sun is too dim to find (a hundredth of the range) but a bare one is burnt white, so the search
     * starts there, climbs to the full Moon's exposure (the filtered Sun is brighter than that) and starts again.
     */
    static final int SUN_SEARCH_FRAMES = 6;
    /** A Sun this much burnt white above the shortest exposure may have lost its filter: straight back to the shortest. */
    static final double SUN_BURNT = 0.5;
    /**
     * Venus by day: the sky's level the exposure looks for before Venus is found (share of the range), and its band.
     * (3.11: was 0.22 in 0.08 to 0.5, which left the first exposure's sky at about an eighth of the range, where a dot
     * a few pixels' worth of sky bright stands only 6 to 8 times the noise over its patch, and one landing between the
     * green pixels was never found: 4% of looks found it there against 85% at two-fifths, the Day robot's sky drawn
     * the same way; the sky's brightest corner is then about half the range, Venus's peak on it under two-thirds.)
     */
    static final double VENUS_SKY = 0.4, VENUS_SKY_LO = 0.28, VENUS_SKY_HI = 0.6;

    /** What the camera sees now. */
    static final class Live {
        Stage stage = Stage.OPENING;
        /** The Moon in the frame (frame px), and the frame's size. */
        MoonFinder.Spot spot;
        int frameW, frameH;
        /** The close-up of the Moon (ARGB, w x h) for the screen. */
        int[] closeUp;
        int closeW, closeH;
        String exposure = "", focus = "", lens = "", words = "";
        double fps;
        int got, want;
        /** The Sunset Lab (3.9): the Sun burnt white at the shortest exposure; the watch on, and frames since it was lost. */
        boolean burnt, watching;
        int lostFrames;
        /** Planets and stars by day (3.11): what the stack knows (null in the other modes). */
        DayPointer.Look day;
    }

    /** A burst: the frames' crops and what the stack needs to know. */
    static final class Burst {
        final List<MoonStack.Frame> frames = new ArrayList<MoonStack.Frame>();
        SensorSpec spec;
        double arcsecPerPx, rExp;
        long startMs;
        String lens = "", exposure = "";
        double fps;
        float focus;
        long exposureNs;
        int iso;
        /**
         * The Earth's glow (3.1): frames taken right after the burst, {@link #glowGain} times brighter (the crescent burnt
         * white, the dark part showing), each one's own gain against the burst's (from its capture result), and their
         * exposure. Empty if none were taken.
         */
        final List<MoonStack.Frame> glow = new ArrayList<MoonStack.Frame>();
        final List<Double> glowGains = new ArrayList<Double>();
        double glowGain;
        String glowExposure = "";
        /**
         * The Sunset Lab's watch (3.9): the frames are the last {@link #WATCH_KEEP} before the Sun was lost from view (or
         * the watch was stopped), the last {@code lostFrames} of them taken where it was last seen; and when it was lost.
         */
        boolean watch;
        int lostFrames;
        long lostMs;
        /**
         * A plane's crossing (3.11, the Plane Transit Hunter): the crop held still round (planeX, planeY), planeSide
         * square, and a lost disk doesn't end it before holdMs (wall clock). A frame's wall clock is
         * (tNs + clockNs) / 1e6 when clockKnown (the sensor stamps the phone's uptime, which clockNs turns into the time).
         */
        boolean plane, clockKnown;
        int planeX, planeY, planeSide;
        long holdMs, clockNs;
    }

    /** A lens fit for the Moon, and how to open it. */
    static final class Lens {
        String openId, physicalId;
        CameraCharacteristics cc;
        Size raw;
        double focalMm, eqMm;
        /** The main camera zoomed (no telephoto of its own could be opened). */
        boolean zoomed;

        String describe() {
            return String.format(Locale.US, "%s (%.0f mm, like a %.0f mm lens)", eqMm >= 80 ? "the telephoto" : "the main camera", focalMm, eqMm);
        }
    }

    /** Frames in a burst, and the stage's frame rate. */
    static final int BURST = 150, FPS = 30;
    /**
     * A plane's crossing (3.11): its crop's side over the disk's width (the approach shows), how far the disk may drift
     * in it before it's moved (a share of the side), and the frames lost after the hold that end it (a second).
     */
    static final double PLANE_CROP = 2.5, PLANE_DRIFT = 0.25;
    static final int PLANE_LOST = 30;
    /**
     * The Earth's glow (3.1): frames after the burst (four seconds), the most they are brightened against it (the glow
     * is a thousandth to a ten-thousandth of the sunlit crescent), and the least worth taking.
     */
    static final int GLOW = 120;
    static final double GLOW_GAIN = 400, GLOW_MIN = 12;
    /** Frames to wait for the brighter exposure to come through before giving up on its capture results. */
    static final int GLOW_WAIT = 20;
    /**
     * Jupiter (3.2): its burst (three seconds), the moons' brighter one after it (eight seconds: they are a thousand
     * times fainter), and the frames the meter takes the brightest of. (The focus frames scored at each setting, the
     * Moon's and Jupiter's: {@link FocusSweep#HAND_FRAMES}.)
     */
    static final int JUPITER_BURST = 90, MOONS = 240, METER_FRAMES = 4;
    /** How far Jupiter is followed from frame to frame (px), and its radius when unknown (px at 17 arcseconds). */
    static final int POINT_REACH = 60;
    static final double JUPITER_R = 1.15;

    private final Context ctx;
    private final Listener listener;
    /** What it is pointed at ({@link #MOON}, {@link #JUPITER}, {@link #SUN}, {@link #VENUS}). */
    final int target;
    /** A point of light (Jupiter, 3.2; Venus, 3.7) rather than a disk: found, metered and focused as Jupiter is. */
    final boolean jupiter;
    private final Handler main = new Handler(Looper.getMainLooper());
    HandlerThread thread;
    Handler h;
    volatile boolean closed;

    // the camera (camera thread)
    Lens lens;
    SensorSpec spec;
    SensorSpecFactory.Geometry geo;
    CameraDevice device;
    CameraCaptureSession session;
    ImageReader reader;
    Surface preview;
    CaptureRequest.Builder builder;
    MoonMeter.Limits limits = new MoonMeter.Limits();
    FocusSweep.Lens focusLens;
    long minFrameNs;
    /** Each frame's settings, by its timestamp, from the capture results. */
    final Map<Long, long[]> results = Collections.synchronizedMap(new LinkedHashMap<Long, long[]>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, long[]> e) {
            return size() > 64;
        }
    });

    // the frames (camera thread)
    Stage stage = Stage.OPENING;
    MoonFinder.Spot spot;
    MoonMeter.Exposure exposure;
    float focus = 0f;
    FocusSweep sweep;
    final List<Double> focusScores = new ArrayList<Double>();
    long focusAskedNs;
    int lost, frameNo;
    double rExp = Double.NaN, arcsecPerPx = Double.NaN;
    Burst burst;
    int burstWant;
    /** Frames of the Earth's glow to take after each burst (0: none), set from the screen (any thread). */
    volatile int glowWant;
    /** The burst's exposure, kept while the glow's is on; frames since the glow's was asked for. */
    MoonMeter.Exposure mainExposure;
    int glowWaited;
    long lastLiveMs, fpsT0;
    int fpsN;
    double fps;
    /** The Moon tonight, here: for the first exposure, the expected size and the sky's up. */
    MoonGeo.View moon;
    /** Jupiter tonight, here (3.2; null: unknown): its brightness and height for the first exposure, its size, the sky's up. */
    JupiterGeo.View planet;
    /** Jupiter's meter (3.2): {level, clipped} of the frames taken as asked since the exposure last changed. */
    final List<double[]> levels = new ArrayList<double[]>();
    /** The Sun as seen from here now (3.7; null: unknown): its size and the sky's up. */
    SunGeo.View sun;
    /** Venus's radius on the sensor (3.7, px; NaN: unknown). */
    double venusR = Double.NaN;
    /** Frames in a row with the bare Sun in them at the shortest exposure (3.7). */
    int bareFrames;
    /** The sensor stamps its frames with the phone's uptime (3.11: so a frame's wall-clock moment can be told). */
    boolean realtimeClock;
    /** Frames shot as asked at this step of the Sun's search (3.7). */
    int searchFrames;
    /** The camera stopped itself: the Sun came through unfiltered (3.7). */
    volatile boolean tooBright;
    /** The Sunset Lab (3.9): the Sun burnt white even at the shortest exposure, so it can't be measured yet. */
    volatile boolean burnt;
    /**
     * The Sunset Lab (3.9): the Sun is low enough (3° or less, from its screen) for the 5x to look at it bare. Above
     * that the bare Sun stops the camera, as the Sunshot's does: up there the lens gathers a hundred suns or more onto
     * the sensor, so the solar filter goes on.
     */
    volatile boolean bareOk;
    /** Planets and stars by day (3.11): the stack and what the screen tells it (set before {@link #open}); the frames' times on the sensors' clock. */
    volatile DayPointer day;
    boolean realtimeStamps = true;

    // the phone's tilt
    private SensorManager sensors;
    final float[] gravity = {0, 9.8f, 0};
    private final SensorEventListener tilt = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            synchronized (gravity) {
                gravity[0] = e.values[0];
                gravity[1] = e.values[1];
                gravity[2] = e.values[2];
            }
        }

        @Override
        public void onAccuracyChanged(Sensor s, int a) {}
    };

    MoonCamera(Context c, Listener l) {
        this(c, l, false);
    }

    MoonCamera(Context c, Listener l, boolean jupiter) {
        this(c, l, jupiter ? JUPITER : MOON);
    }

    MoonCamera(Context c, Listener l, int target) {
        ctx = c.getApplicationContext();
        listener = l;
        this.target = target;
        jupiter = target == JUPITER || target == VENUS;
    }

    /** The Sun as seen from here now (3.7; null: nowhere known), for its size and the picture's up. */
    void setSun(SunGeo.View v) {
        sun = v;
    }

    /** Venus's size (3.7: arcseconds across), for finding and focusing on it. */
    void setVenus(double sizeArcsec) {
        venusR = sizeArcsec / 2;
    }

    /** Jupiter as seen from here now (3.2; null: nowhere known), for the exposure's first guess, its size and the picture's up. */
    void setJupiter(JupiterGeo.View v) {
        planet = v;
    }

    /** Jupiter's equatorial radius (sensor px); Venus's by day (3.7). */
    double jupiterR() {
        return Double.isNaN(rExp) || rExp <= 0 ? JUPITER_R : Math.max(rExp, JUPITER_R);
    }

    /** The Moon as seen from here now (null: nowhere known), for the exposure's first guess and the picture's up. */
    void setMoon(MoonGeo.View v) {
        moon = v;
    }

    // ------------------------------------------------------------------------------------------------
    // choosing the lens

    /** The longest back lens that gives RAW frames, as a camera of its own or inside the main one; else the main camera zoomed. */
    static Lens choose(CameraManager cm) throws CameraAccessException {
        Lens best = null, zoomable = null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
            int[] caps = cc.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            boolean logical = CameraRig.has(caps, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA);
            if (logical) {
                for (String pid : cc.getPhysicalCameraIds()) {
                    try {
                        Lens l = consider(id, pid, cm.getCameraCharacteristics(pid));
                        if (l != null && (best == null || l.eqMm > best.eqMm + 1)) best = l;
                    } catch (IllegalArgumentException | CameraAccessException e) {
                        // a hidden camera that won't describe itself
                    }
                }
                Range<Float> zr = cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (zr != null && zr.getUpper() >= 4.5f && CameraRig.has(caps, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)) {
                    Lens z = consider(id, null, cc);
                    if (z != null) {
                        z.zoomed = true;
                        if (zoomable == null) zoomable = z;
                    }
                }
            } else {
                Lens l = consider(id, null, cc);
                if (l != null && (best == null || l.eqMm > best.eqMm + 1 || (l.eqMm > best.eqMm - 1 && best.physicalId != null))) best = l;
            }
        }
        if (best != null && best.eqMm >= 80) return best;
        if (zoomable != null) return zoomable;
        return best;
    }

    /** A camera with RAW frames and its lens's reach, or null. */
    static Lens consider(String openId, String physicalId, CameraCharacteristics cc) {
        int[] caps = cc.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (!CameraRig.has(caps, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)) return null;
        if (!CameraRig.has(caps, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)) return null;
        Size raw = CameraRig.rawSize(cc);
        if (raw == null) return null;
        float[] fl = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF phys = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (fl == null || fl.length == 0 || phys == null) return null;
        double f = 0;
        for (float x : fl) f = Math.max(f, x);
        double diag = Math.hypot(phys.getWidth(), phys.getHeight());
        Lens l = new Lens();
        l.openId = openId;
        l.physicalId = physicalId;
        l.cc = cc;
        l.raw = raw;
        l.focalMm = f;
        l.eqMm = diag > 0 ? f * 43.27 / diag : f;
        return l;
    }

    // ------------------------------------------------------------------------------------------------
    // opening (replaced by the robots)

    /** Opens the telephoto and shows its picture on {@code st}. Null if it is opening, else why it can't. */
    String open(SurfaceTexture st) {
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        try {
            lens = choose(cm);
            if (lens == null) return "This phone has no back camera that gives RAW pictures.";
            setUp(lens.cc, lens.raw, lens.openId + (lens.physicalId != null ? "/" + lens.physicalId : ""));
            StreamConfigurationMap map = lens.cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size ps = new Size(1440, 1080);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
                if (sizes != null) {
                    Size b = null;
                    for (Size s : sizes) {
                        if (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > s.getHeight() / 20 || s.getWidth() > 1920) continue;
                        if (b == null || s.getWidth() > b.getWidth()) b = s;
                    }
                    if (b != null) ps = b;
                }
                minFrameNs = map.getOutputMinFrameDuration(ImageFormat.RAW_SENSOR, lens.raw);
            }
            st.setDefaultBufferSize(ps.getWidth(), ps.getHeight());
            preview = new Surface(st);
            startThread();
            reader = ImageReader.newInstance(lens.raw.getWidth(), lens.raw.getHeight(), ImageFormat.RAW_SENSOR, 8);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    while (!closed) {
                        Image img;
                        try {
                            img = r.acquireNextImage();
                        } catch (IllegalStateException e) {
                            return;
                        }
                        if (img == null) return;
                        try {
                            Image.Plane pl = img.getPlanes()[0];
                            ShortBuffer sb = pl.getBuffer().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                            frame(sb, pl.getRowStride() / 2, img.getWidth(), img.getHeight(), img.getTimestamp());
                        } catch (RuntimeException e) {
                            android.util.Log.w("NightSky", "moonshot frame", e);
                        } finally {
                            img.close();
                        }
                    }
                }
            }, h);
            startTilt();
            cm.openCamera(lens.openId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (closed) {
                        d.close();
                        return;
                    }
                    device = d;
                    createSession(true);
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

    void startThread() {
        if (thread != null) return;
        thread = new HandlerThread("moonshot-camera");
        thread.start();
        h = new Handler(thread.getLooper());
    }

    void startTilt() {
        sensors = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        if (sensors == null) return;
        Sensor g = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (g == null) g = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (g != null) sensors.registerListener(tilt, g, SensorManager.SENSOR_DELAY_GAME, h);
    }

    /** What the camera is, for the frames: the sensor's description, its limits, the pixel scale and the focus range. */
    void setUp(CameraCharacteristics cc, Size raw, String id) {
        geo = SensorSpecFactory.geometry(cc, raw);
        spec = SensorSpecFactory.build(cc, id, raw, geo);
        Range<Long> er = cc.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        Range<Integer> ir = cc.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        if (er != null) {
            limits.minNs = er.getLower();
            limits.maxNs = er.getUpper();
        }
        if (ir != null) {
            limits.minIso = ir.getLower();
            limits.maxIso = ir.getUpper();
        }
        Integer maxAnalog = cc.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY);
        if (maxAnalog != null && maxAnalog > limits.minIso) limits.maxIso = Math.min(limits.maxIso, Math.max(maxAnalog, 1600));
        focusLens = SessionController.focusLens(cc, spec);
        if (focusLens != null) {
            // the Moon is at infinity: a short sweep from the lens's infinity end, in steps fine enough for its craters
            focusLens.fine = focusLens.calibrated ? 0.02 : Math.max(focusLens.fine / 2, 1e-3);
            focusLens.max = Math.min(focusLens.max, focusLens.calibrated ? 0.4 : 20 * focusLens.fine);
        }
        if (spec.pixelPitchUm > 0 && spec.focalLengthMm > 0) arcsecPerPx = 206264.8 * spec.pixelPitchUm * 1e-3 / spec.focalLengthMm;
        // (3.11, the Plane Transit Hunter) the frames' clock
        Integer ts = cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        realtimeClock = ts != null && ts == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
        if (target == SUN || target == SUNSET) {
            // through the filter the Sun is about the full Moon's brightness: from the shortest exposure up, so a
            // missing filter shows at once (and the sensor gets the least of it); the low Sun (3.9) the same way, since
            // the air dims it anywhere from a few times to a million
            if (sun != null && !Double.isNaN(arcsecPerPx)) rExp = sun.radius * 3600 / arcsecPerPx;
            exposure = new MoonMeter.Exposure(limits.minNs, limits.minIso);
        } else if (target == VENUS) {
            if (!Double.isNaN(venusR) && !Double.isNaN(arcsecPerPx)) rExp = venusR / arcsecPerPx;
            // a blue sky at ISO 50: a few thousandths of a second; the sky's level sets it from there
            exposure = new MoonMeter.Exposure(Math.max(limits.minNs, Math.min(limits.maxNs, 400_000L)), limits.minIso);
        } else if (target == DAYPOINT) {
            // planets and stars by day (3.11): as Venus, a blue sky at ISO 50, the sky's level sets it from there
            exposure = new MoonMeter.Exposure(Math.max(limits.minNs, Math.min(limits.maxNs, 400_000L)), limits.minIso);
            Integer src = cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            realtimeStamps = src != null && src == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
        } else if (jupiter) {
            if (planet != null && !Double.isNaN(arcsecPerPx)) rExp = planet.radiusArcsec / arcsecPerPx;
            exposure = JupiterMeter.start(planet != null ? planet.mag : -2.5, planet != null ? planet.alt : 45, spec.fNumber, arcsecPerPx, limits);
        } else {
            if (moon != null && !Double.isNaN(arcsecPerPx)) rExp = moon.radius * 3600 / arcsecPerPx;
            exposure = MoonMeter.start(moon != null ? moon.phase : 60, moon != null ? moon.alt : 45, spec.fNumber, limits);
        }
        focus = 0f;
        if (target == DAYPOINT) focus = dayFocus();
    }

    /**
     * Planets and stars by day (3.11): a blank blue sky gives the focus nothing to work on, so it starts where the 5x
     * last found the Moon, Jupiter, Venus or the Sun sharpest (nearest in the phone's temperature: the lens moves a
     * little as it warms), else at the lens's own infinity.
     */
    private float dayFocus() {
        try {
            FocusModel.Cal c = FocusModel.parse(new Prefs(ctx).focusModel(DAY_FOCUS + spec.cameraId)).closestDay(BatteryInfo.read(ctx).tempC);
            if (c != null && !Double.isNaN(c.focus)) return (float) Math.max(0, c.focus);
        } catch (RuntimeException e) {
            // none kept
        }
        return 0f;
    }

    /** A focus the 5x found by its sweep (3.11): kept with the phone's temperature, for planets and stars by day to start from. */
    private void keepFocus(double f) {
        try {
            Prefs p = new Prefs(ctx);
            FocusModel m = FocusModel.parse(p.focusModel(DAY_FOCUS + spec.cameraId));
            FocusModel.Cal c = new FocusModel.Cal();
            c.focus = f;
            c.tempC = BatteryInfo.read(ctx).tempC;
            c.timeMs = wallMs();
            m.addDay(c);
            p.setFocusModel(DAY_FOCUS + spec.cameraId, m.encode());
        } catch (RuntimeException e) {
            // not kept: the next look starts at infinity
        }
    }

    private void createSession(final boolean physical) {
        if (closed || device == null) return;
        try {
            OutputConfiguration pv = new OutputConfiguration(preview), rw = new OutputConfiguration(reader.getSurface());
            if (physical && lens.physicalId != null) {
                pv.setPhysicalCameraId(lens.physicalId);
                rw.setPhysicalCameraId(lens.physicalId);
            }
            List<OutputConfiguration> outs = Arrays.asList(pv, rw);
            Executor ex = new Executor() {
                @Override
                public void execute(Runnable r) {
                    h.post(r);
                }
            };
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, ex,
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (closed) {
                                s.close();
                                return;
                            }
                            session = s;
                            try {
                                buildRequest(physical && lens.physicalId != null);
                                stage = Stage.SEARCHING;
                                apply();
                            } catch (CameraAccessException | RuntimeException e) {
                                problem("Could not start the camera's picture: " + e.getMessage());
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            if (physical && lens.physicalId != null) {
                                // the telephoto inside the main camera wouldn't stream on its own: the main camera, zoomed
                                android.util.Log.i("NightSky", "moonshot: physical camera " + lens.physicalId + " refused; zooming instead");
                                lens.zoomed = true;
                                createSession(false);
                                return;
                            }
                            problem("The camera refused the picture streams.");
                        }
                    }));
        } catch (CameraAccessException | RuntimeException e) {
            problem("Could not start the camera: " + e.getMessage());
        }
    }

    private boolean physicalKeys;

    private void buildRequest(boolean physical) throws CameraAccessException {
        CaptureRequest.Builder b = physical ? device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW, Collections.singleton(lens.physicalId))
                : device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        physicalKeys = physical;
        b.addTarget(preview);
        b.addTarget(reader.getSurface());
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT);
        CameraCharacteristics cc = lens.cc;
        // hand-held: the lens's own stabiliser on (it steadies each frame; the stack lines the frames up); for planets and
        // stars by day (3.11) off, as the gyro's turns must say where each frame went
        if (target == DAYPOINT) {
            b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
        } else if (CameraRig.has(cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION), CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
            b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
        }
        b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        if (lens.zoomed) {
            Range<Float> zr = cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (zr != null) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, Math.min(zr.getUpper(), 5f));
        }
        builder = b;
    }

    /** The frame count when the request last changed. */
    int appliedFrame;

    /** Puts the current exposure and focus on the repeating request (camera thread). */
    void apply() {
        appliedFrame = frameNo;
        if (session == null || builder == null) return;
        try {
            long frameNs = Math.max(minFrameNs, 1_000_000_000L / FPS);
            set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure.ns);
            set(CaptureRequest.SENSOR_SENSITIVITY, exposure.iso);
            set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(frameNs, exposure.ns));
            if (focusLens != null) set(CaptureRequest.LENS_FOCUS_DISTANCE, focus);
            session.setRepeatingRequest(builder.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest req, TotalCaptureResult r) {
                    CaptureResult pr = r;
                    if (lens.physicalId != null && physicalKeys && android.os.Build.VERSION.SDK_INT >= 31) {
                        Map<String, TotalCaptureResult> m = r.getPhysicalCameraTotalResults();
                        if (m != null && m.get(lens.physicalId) != null) pr = m.get(lens.physicalId);
                    }
                    Long ts = pr.get(CaptureResult.SENSOR_TIMESTAMP);
                    Long e = pr.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    Integer iso = pr.get(CaptureResult.SENSOR_SENSITIVITY);
                    Float fd = pr.get(CaptureResult.LENS_FOCUS_DISTANCE);
                    Integer ls = pr.get(CaptureResult.LENS_STATE);
                    if (ts != null) {
                        results.put(ts, new long[]{e != null ? e : -1, iso != null ? iso : -1, fd != null ? Float.floatToIntBits(fd) : -1,
                                ls != null ? ls : -1});
                    }
                    if (spec != null) SensorSpecFactory.applyResult(spec, pr, geo);
                }
            }, h);
        } catch (CameraAccessException | RuntimeException e) {
            problem("The camera stopped: " + e.getMessage());
        }
    }

    private <T> void set(CaptureRequest.Key<T> k, T v) {
        builder.set(k, v);
        if (physicalKeys) {
            try {
                builder.setPhysicalCameraKey(k, v, lens.physicalId);
            } catch (IllegalArgumentException ignored) {
                // a key the physical camera doesn't take on its own: the logical one's applies
            }
        }
    }

    /** Stops the camera and its thread. */
    void close() {
        closed = true;
        if (sensors != null) sensors.unregisterListener(tilt);
        final HandlerThread t = thread;
        Runnable shut = new Runnable() {
            @Override
            public void run() {
                try {
                    if (session != null) session.close();
                } catch (RuntimeException ignored) {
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

    // ------------------------------------------------------------------------------------------------
    // the controls (any thread)

    /** Starts a burst of {@code n} frames (if the Moon is in view and focused). */
    void shoot(final int n) {
        if (h == null) return;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (closed || stage != Stage.READY || spot == null) return;
                burst = new Burst();
                burst.spec = spec.copy();
                burst.arcsecPerPx = arcsecPerPx;
                burst.rExp = rExp;
                burst.startMs = System.currentTimeMillis();
                burst.lens = lens != null ? lens.describe() : "";
                burst.exposure = exposure.toString();
                burst.exposureNs = exposure.ns;
                burst.iso = exposure.iso;
                burst.focus = focus;
                burstWant = n;
                stage = Stage.SHOOTING;
            }
        });
    }

    /**
     * A plane's crossing (3.11, the Plane Transit Hunter): {@code n} frames through a crop {@link #PLANE_CROP} times the
     * disk's width, held still where the disk is now (a plane in front splits or dims the patch the disk is found by;
     * the finder lines the frames up afterwards), moved only if the disk drifts a quarter of it away; a lost disk ends
     * it only after {@code holdMs} (wall clock: the last moment the plane may come).
     */
    void shootPlane(final int n, final long holdMs) {
        if (h == null) return;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (closed || stage != Stage.READY || spot == null) return;
                burst = new Burst();
                burst.spec = spec.copy();
                burst.arcsecPerPx = arcsecPerPx;
                burst.rExp = rExp;
                burst.startMs = wallMs();
                burst.lens = lens != null ? lens.describe() : "";
                burst.exposure = exposure.toString();
                burst.exposureNs = exposure.ns;
                burst.iso = exposure.iso;
                burst.focus = focus;
                burst.plane = true;
                burst.holdMs = holdMs;
                burst.clockKnown = realtimeClock;
                burst.clockNs = wallMs() * 1_000_000L - SystemClock.elapsedRealtimeNanos();
                double r = Double.isNaN(rExp) ? spot.r : rExp;
                burst.planeSide = 2 * (int) Math.ceil(PLANE_CROP * r);
                burst.planeX = (int) Math.round(spot.x);
                burst.planeY = (int) Math.round(spot.y);
                burstWant = n;
                stage = Stage.SHOOTING;
            }
        });
    }

    /** A plane's crossing's frame (3.11): through the held crop, the disk found in it or not. */
    private void planeFrame(ShortBuffer raw, int rowStride, int w, int h, long tNs, long now) {
        Burst b = burst;
        if (spot != null && lost == 0 && Math.hypot(spot.x - b.planeX, spot.y - b.planeY) > PLANE_DRIFT * b.planeSide) {
            b.planeX = (int) Math.round(spot.x);
            b.planeY = (int) Math.round(spot.y);
        }
        int side = b.planeSide;
        int[] c = MoonFinder.corner(b.planeX, b.planeY, side, w, h);
        short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
        MoonStack.Frame f = new MoonStack.Frame(crop, side, side, c[0], c[1], tNs);
        f.upPa = upPa();
        b.frames.add(f);
        if (b.frames.size() >= burstWant || lost > PLANE_LOST && wallMs() > b.holdMs) {
            finishBurst();
            return;
        }
        if (now - lastLiveMs >= 100) {
            int[] cu = MoonLook.closeUp(crop, side, side, c[0], c[1], spec, Math.max(0.05, spot != null ? spot.level : 0.05));
            live(now, cu, side / 2, side / 2, w, h, words());
        }
    }

    /**
     * The Sunset Lab's watch for the last of the Sun (3.9): every frame from now on is kept, the last {@link #WATCH_KEEP}
     * of them, until the Sun has been lost from view for {@link #WATCH_LOST} frames (it has set) or {@link #stopWatch}.
     */
    void watch() {
        if (h == null) return;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (closed || stage != Stage.READY || spot == null || target != SUNSET) return;
                burst = new Burst();
                burst.spec = spec.copy();
                burst.arcsecPerPx = arcsecPerPx;
                burst.rExp = rExp;
                burst.startMs = System.currentTimeMillis();
                burst.lens = lens != null ? lens.describe() : "";
                burst.exposure = exposure.toString();
                burst.exposureNs = exposure.ns;
                burst.iso = exposure.iso;
                burst.focus = focus;
                burst.watch = true;
                burstWant = WATCH_KEEP;
                stage = Stage.SHOOTING;
            }
        });
    }

    /** Ends the watch now: what was kept is the burst (3.9). */
    void stopWatch() {
        if (h == null) return;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (closed || burst == null || !burst.watch) return;
                finishBurst();
            }
        });
    }

    /** Focuses again (the sweep from the start). */
    void refocus() {
        if (h == null) return;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (closed || focusLens == null || stage == Stage.SHOOTING || stage == Stage.GLOW || target == DAYPOINT) return;
                startFocus();
            }
        });
    }

    // ------------------------------------------------------------------------------------------------
    // every frame (camera thread)

    /** A RAW frame: {@code rowStride} in samples. */
    void frame(ShortBuffer raw, int rowStride, int w, int h, long tNs) {
        if (closed || tooBright) return;
        frameNo++;
        long now = SystemClock.elapsedRealtime();
        if (fpsT0 == 0) fpsT0 = now;
        fpsN++;
        if (now - fpsT0 >= 1000) {
            fps = fpsN * 1000.0 / (now - fpsT0);
            fpsT0 = now;
            fpsN = 0;
        }
        // the bare Sun (3.7): a frame at the shortest exposure with a Sun's disk burnt white stops the camera
        long[] res0 = results.get(tNs);
        if (!(target == SUNSET && bareOk) && exposure != null && atShortest() && shotAsAsked(res0) && (target == SUN || target == SUNSET || frameNo % 2 == 0)) {
            double clip = SunSafety.clipped(raw, rowStride, w, h, spec, SunSafety.CLIP_SAMPLES);
            double sunR = sun != null && !Double.isNaN(arcsecPerPx) ? sun.radius * 3600 / arcsecPerPx : Double.NaN;
            if (SunSafety.bareSun(clip, w, h, sunR)) {
                if (++bareFrames >= BARE_FRAMES) {
                    stopForSun();
                    return;
                }
            } else {
                bareFrames = 0;
            }
        }
        if (target == DAYPOINT) {
            // planets and stars by day (3.11): every frame into the stack
            dayFrame(raw, rowStride, w, h, tNs, res0, now);
            return;
        }
        // Venus by day (3.7): until it is found, the exposure puts the sky at two-fifths of the range so it can show
        if (target == VENUS && (spot == null || lost >= 5) && frameNo % 2 == 0 && shotAsAsked(res0)) {
            double sky = SunSafety.look(raw, rowStride, w, h, spec)[0];
            if (sky > VENUS_SKY_HI || sky < VENUS_SKY_LO) {
                double k = Math.max(0.125, Math.min(8, VENUS_SKY / Math.max(0.005, sky)));
                double light = exposure.light() * k;
                long ns = Math.max(limits.minNs, Math.min(Math.min(limits.maxNs, 33_000_000L), Math.round(light / limits.minIso * 1e9)));
                int iso = (int) Math.max(limits.minIso, Math.min(limits.maxIso, Math.round(light / (ns * 1e-9))));
                if (ns != exposure.ns || iso != exposure.iso) {
                    exposure = new MoonMeter.Exposure(ns, iso);
                    apply();
                }
            }
        }
        // where the Moon (or Jupiter) is: the whole frame while it is lost, else around where it was
        boolean look = frameNo % 3 == 0 || stage == Stage.SEARCHING && frameNo < 3;
        MoonFinder.Spot s;
        if (jupiter) {
            // Venus by day (3.7): measured over its own patch of a bright, uneven sky
            boolean day = target == VENUS;
            s = spot != null && lost < 5 ? PointFinder.find(raw, rowStride, w, h, spec, spot, POINT_REACH, day)
                    : look ? PointFinder.find(raw, rowStride, w, h, spec, null, 0, day) : null;
        } else {
            s = spot != null && lost < 5
                    ? MoonFinder.find(raw, rowStride, w, h, spec, rExp, spot, (int) Math.max(60, 3 * (Double.isNaN(rExp) ? spot.r : rExp)))
                    : look ? MoonFinder.find(raw, rowStride, w, h, spec, rExp, null, 0) : null;
        }
        if (s != null && s.ok && target == SUNSET) {
            // the low Sun (3.9): its red burns white long before its green, so it's metered on whichever is brighter
            double[] red = MoonFinder.level(raw, rowStride, w, h, spec, s, 0);
            s.level = Math.max(s.level, red[0]);
            s.clipped = Math.max(s.clipped, red[1]);
        }
        if (s != null && s.ok) {
            spot = s;
            lost = 0;
            if (!jupiter && Double.isNaN(rExp) && s.r > 4) rExp = s.r;
        } else if (s != null || spot == null) {
            lost++;
        }
        long[] res = results.get(tNs);
        boolean asked = shotAsAsked(res);
        if (spot != null && stage == Stage.SHOOTING && burst != null && burst.watch) {
            // the Sunset Lab's watch (3.9): every frame is kept, the last five seconds of them, where the Sun was last
            // seen once it's lost (the last sliver is too thin to find); a second and a half lost, and it has set
            if (lost >= 5) {
                if (burst.lostFrames == 0) burst.lostMs = wallMs();
                burst.lostFrames++;
            } else {
                burst.lostFrames = 0;
            }
            int side = MoonFinder.side(Double.isNaN(rExp) ? spot.r : rExp);
            int[] c = MoonFinder.corner(spot.x, spot.y, side, w, h);
            short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
            MoonStack.Frame f = new MoonStack.Frame(crop, side, side, c[0], c[1], tNs);
            f.upPa = upPa();
            burst.frames.add(f);
            while (burst.frames.size() > WATCH_KEEP) burst.frames.remove(0);
            if (burst.lostFrames > WATCH_LOST) {
                finishBurst();
                return;
            }
            if (now - lastLiveMs >= 100) {
                int[] cu = MoonLook.closeUp(crop, side, side, c[0], c[1], spec, Math.max(0.05, spot.level));
                live(now, cu, side / 2, side / 2, w, h, burst.lostFrames > 0 ? "It's gone… watching the last of it" : words());
            }
            return;
        }
        // a plane's crossing (3.11): every frame through the held crop, whether the disk is found or not
        if (stage == Stage.SHOOTING && burst != null && burst.plane) {
            planeFrame(raw, rowStride, w, h, tNs, now);
            return;
        }
        if (spot == null || lost >= 5) {
            if (stage != Stage.SHOOTING && stage != Stage.GLOW) stage = Stage.SEARCHING;
            levels.clear();
            if ((stage == Stage.SHOOTING || stage == Stage.GLOW) && lost > 15) {
                // the Moon left the picture: what was caught so far is the burst (and its glow)
                endGlow();
                finishBurst();
            }
            if ((target == SUN || target == SUNSET) && asked && stage == Stage.SEARCHING) sunSearch();
            live(now, null, 0, 0, w, h, target == SUN ? "Point the phone at the Sun (filter on!)" : target == SUNSET ? "Point the phone at the low Sun"
                    : target == VENUS ? "Looking for Venus: hold the phone where the arrow said" : jupiter ? "Point the phone at Jupiter" : "Point the phone at the Moon");
            return;
        }
        searchFrames = 0;
        // the low Sun (3.9): burnt white even at the shortest exposure means it can't be measured yet (said, not stopped)
        if (target == SUNSET && asked) burnt = atShortest() && spot.clipped > SUN_BURNT * 0.2;
        if (target == SUN && asked && spot.clipped > SUN_BURNT && !atShortest() && stage != Stage.SHOOTING && stage != Stage.GLOW) {
            // burnt white above the shortest exposure: the filter may have come off, and it's at the shortest that a bare
            // Sun is told (a filtered one is too dim to see there, so the search climbs again)
            exposure = new MoonMeter.Exposure(limits.minNs, limits.minIso);
            apply();
            spot = null;
            stage = Stage.SEARCHING;
            levels.clear();
            return;
        }
        int side = jupiter ? PointFinder.side(jupiterR()) : MoonFinder.side(Double.isNaN(rExp) ? spot.r : rExp);
        int[] c = MoonFinder.corner(spot.x, spot.y, side, w, h);
        switch (stage) {
            case OPENING:
            case SEARCHING:
                stage = Stage.METERING;
                levels.clear();
                break;
            case METERING:
                if (asked && jupiter) {
                    // (after the focus, only frames with the lens there: one still moving reads Jupiter low)
                    if (focusScores.isEmpty() || lensThere(res) || SystemClock.elapsedRealtimeNanos() - focusAskedNs > 600_000_000L) meterJupiter(false);
                } else if (asked && target == SUNSET && burnt) {
                    // the low Sun still burnt white at the shortest exposure: nothing to set yet (the screen says why)
                } else if (asked) {
                    if (MoonMeter.settled(spot.level, spot.clipped)) {
                        if (focusLens != null && sweep == null && focusScores.isEmpty()) startFocus();
                        else stage = Stage.READY;
                    } else {
                        exposure = MoonMeter.adjust(exposure, spot.level, spot.clipped, limits);
                        apply();
                    }
                }
                break;
            case FOCUSING:
                focusFrame(raw, rowStride, w, h, c, side, res);
                break;
            case READY:
                // keep the exposure right as the Moon climbs or a haze passes
                if (asked && jupiter) meterJupiter(true);
                else if (asked && target == SUNSET && burnt) stage = Stage.METERING;
                else if (asked && !MoonMeter.settled(spot.level, spot.clipped) && (spot.clipped > 0.003 || Math.abs(spot.level / MoonMeter.TARGET - 1) > 0.25)) {
                    exposure = MoonMeter.adjust(exposure, spot.level, spot.clipped, limits);
                    apply();
                }
                break;
            case SHOOTING:
                short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
                MoonStack.Frame f = new MoonStack.Frame(crop, side, side, c[0], c[1], tNs);
                f.upPa = upPa();
                burst.frames.add(f);
                if (burst.frames.size() >= burstWant && !startGlow()) finishBurst();
                break;
            case GLOW:
                glowFrame(raw, rowStride, w, h, tNs, res, asked);
                break;
        }
        if (now - lastLiveMs >= 100) {
            short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
            // Jupiter's moons' frames (3.2): stretched so the moons show (Jupiter burnt white)
            double lv = jupiter && stage == Stage.GLOW ? MOONS_LIVE_LEVEL : Math.max(jupiter ? 0.02 : 0.05, spot.level);
            int[] cu = MoonLook.closeUp(crop, side, side, c[0], c[1], spec, lv);
            live(now, cu, side / 2, side / 2, w, h, words());
        }
    }

    /**
     * Planets and stars by day (3.11), a frame: the sky's level kept at {@link #DAY_SKY} of the range (as Venus's is kept at
     * a fifth), the frame into the stack at the middle of its exposure, and the screen told.
     */
    private void dayFrame(ShortBuffer raw, int rowStride, int w, int h, long tNs, long[] res0, long now) {
        if (frameNo % 2 == 0 && shotAsAsked(res0)) {
            double sky = SunSafety.look(raw, rowStride, w, h, spec)[0];
            if (sky > DAY_SKY_HI || sky < DAY_SKY_LO) {
                double k = Math.max(0.125, Math.min(8, DAY_SKY / Math.max(0.005, sky)));
                double light = exposure.light() * k;
                long ns = Math.max(limits.minNs, Math.min(Math.min(limits.maxNs, 33_000_000L), Math.round(light / limits.minIso * 1e9)));
                int iso = (int) Math.max(limits.minIso, Math.min(limits.maxIso, Math.round(light / (ns * 1e-9))));
                if (ns != exposure.ns || iso != exposure.iso) {
                    exposure = new MoonMeter.Exposure(ns, iso);
                    apply();
                }
            }
        }
        DayPointer d = day;
        if (d == null) return;
        // the frame's time on the gyro's clock: the sensor's own, or (a camera on another clock) about when it came
        long mid = (realtimeStamps ? tNs : SystemClock.elapsedRealtimeNanos() - 60_000_000L) + exposure.ns / 2;
        boolean used = d.frame(raw, rowStride, w, h, mid, spec, arcsecPerPx);
        stage = d.found() ? Stage.READY : used ? Stage.SEARCHING : Stage.OPENING;
        if (now - lastLiveMs >= 100) live(now, null, 0, 0, w, h, d.found() ? "There it is, in the daytime sky!" : used ? "Looking: hold the phone still"
                : "Waiting for the phone's turn sensor");
    }

    /** The close-up's white during the moons' burst (share of the range): a moon at a twentieth of it shows grey. */
    static final double MOONS_LIVE_LEVEL = 0.03;

    /**
     * Jupiter's meter (3.2), a frame taken as asked: once {@link #METER_FRAMES} are in, their brightest (a shaken
     * frame reads low) is right (then the focus, or ready), or the exposure is moved towards it; once ready, only if it
     * has drifted (Jupiter climbing, a haze passing).
     */
    private void meterJupiter(boolean ready) {
        levels.add(new double[]{spot.level, spot.clipped});
        if (levels.size() < METER_FRAMES) return;
        double lv = 0, cl = 0;
        for (double[] x : levels) {
            lv = Math.max(lv, x[0]);
            cl = Math.max(cl, x[1]);
        }
        levels.clear();
        if (ready ? !JupiterMeter.drifted(lv, cl) : JupiterMeter.settled(lv, cl)) {
            if (ready) return;
            if (focusLens != null && sweep == null && focusScores.isEmpty()) startFocus();
            else stage = Stage.READY;
            return;
        }
        exposure = JupiterMeter.adjust(exposure, lv, cl, limits);
        apply();
    }

    /**
     * One more frame of the Sun's search with nothing found (3.7): after {@link #SUN_SEARCH_FRAMES} of them, an exposure 4
     * times longer, and past the full Moon's, the shortest again (where a bare Sun shows).
     */
    private void sunSearch() {
        if (++searchFrames < SUN_SEARCH_FRAMES) return;
        searchFrames = 0;
        double light = exposure.light(), most = MoonMeter.start(0, 90, spec.fNumber, limits).light();
        exposure = light >= most * 0.99 ? new MoonMeter.Exposure(limits.minNs, limits.minIso) : MoonMeter.split(Math.min(most, light * 4), limits);
        apply();
    }

    /** The exposure is the camera's shortest at its lowest ISO (3.7: where the bare Sun is told from a filtered one). */
    boolean atShortest() {
        return exposure.ns <= limits.minNs * 1.1 + 1000 && exposure.iso <= limits.minIso * 1.1 + 1;
    }

    /** The bare Sun in the picture (3.7): the camera's stream stopped at once, then the screen told (it closes the camera). */
    private void stopForSun() {
        tooBright = true;
        stage = Stage.OPENING;
        try {
            if (session != null) session.stopRepeating();
        } catch (CameraAccessException | RuntimeException ignored) {
            // closing anyway
        }
        burst = null;
        String why = target == SUN ? "The Sun came through without a filter, so the camera stopped to keep it safe. Put the solar filter over the "
                + "whole camera bar and try again." : target == SUNSET ? "The Sun is still too high to point the 5x at it bare, so the camera stopped "
                + "to keep it safe. Put the solar filter over the camera bar, or come back when it's under 3° up (the screen says when)." : "That's the Sun! The camera stopped to keep it safe: never point the 5x at the Sun without a "
                + "solar filter. The Day tab's Sunshot shows how.";
        problem(TOO_BRIGHT + why);
    }

    /**
     * Whether this frame was taken with the exposure last asked for: its capture result says so (to the camera's own
     * rounding: a few percent), or, with no result for it, enough frames have passed since (the camera's pipeline is a
     * few frames deep, so a frame just after the change still has the old exposure and must not be measured again).
     */
    boolean shotAsAsked(long[] res) {
        if (res != null && res[0] > 0 && res[1] > 0) {
            return Math.abs(res[0] - exposure.ns) <= Math.max(20_000L, exposure.ns * 0.03)
                    && Math.abs(res[1] - exposure.iso) <= Math.max(2, exposure.iso * 0.03);
        }
        return frameNo - appliedFrame > 6;
    }

    /** The picture's up as a position angle, from the phone's tilt now (NaN looking straight up, or the Moon or Jupiter unknown). */
    double upPa() {
        boolean sunlit = target == SUN || target == SUNSET;
        if (sunlit ? sun == null : target == VENUS ? true : jupiter ? planet == null : moon == null) return Double.NaN;
        double[] g;
        synchronized (gravity) {
            g = new double[]{gravity[0], gravity[1], gravity[2]};
        }
        return MoonGeo.upAngle(sunlit ? sun.q : jupiter ? planet.q : moon.q, g, MoonGeo.sensorUp(spec.sensorOrientation));
    }

    /**
     * The exposure for the Earth's glow: as long as the frame rate allows (the hand still holds a thirtieth of a
     * second), then the ISO, up to {@link #GLOW_GAIN} times the burst's light.
     */
    static MoonMeter.Exposure glowExposure(MoonMeter.Exposure main, MoonMeter.Limits l, long frameNs) {
        long ns = Math.max(l.minNs, Math.min(l.maxNs, frameNs));
        double want = main.light() * GLOW_GAIN;
        double iso = Math.min(l.maxIso, Math.max(l.minIso, want / (ns * 1e-9)));
        if (iso <= l.minIso && ns * 1e-9 * l.minIso > want) ns = Math.max(main.ns, Math.round(want / l.minIso * 1e9));
        return new MoonMeter.Exposure(ns, (int) Math.round(iso));
    }

    /**
     * At the burst's end: the glow's frames next (or Jupiter's moons', 3.2), if wanted and worth it (false: the burst
     * is done).
     */
    private boolean startGlow() {
        if (glowWant <= 0 || burst == null || exposure == null) return false;
        long frameNs = Math.max(minFrameNs, 1_000_000_000L / FPS);
        MoonMeter.Exposure g = jupiter ? JupiterMeter.moons(exposure, limits, frameNs) : glowExposure(exposure, limits, frameNs);
        double gain = g.light() / exposure.light();
        if (gain < (jupiter ? JupiterMeter.MOONS_MIN : GLOW_MIN)) return false;
        mainExposure = exposure;
        exposure = g;
        burst.glowGain = gain;
        burst.glowExposure = g.toString();
        glowWaited = 0;
        stage = Stage.GLOW;
        apply();
        return true;
    }

    /**
     * A frame while the glow's exposure is on: kept once it comes through (its capture result says so, or after
     * {@link #GLOW_WAIT} frames whatever it says), cropped wider than the burst's so the whole disk and the sky around
     * it are in, whichever way the lit crescent's middle is. Jupiter's moons' frames (3.2) are cropped as its burst's.
     */
    private void glowFrame(ShortBuffer raw, int rowStride, int w, int h, long tNs, long[] res, boolean asked) {
        glowWaited++;
        if (!asked && glowWaited < GLOW_WAIT) return;
        double r = Double.isNaN(rExp) ? spot.r : rExp;
        int side = jupiter ? PointFinder.side(jupiterR()) : MoonFinder.side(r * 1.5);
        int[] c = MoonFinder.corner(spot.x, spot.y, side, w, h);
        short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
        MoonStack.Frame f = new MoonStack.Frame(crop, side, side, c[0], c[1], tNs);
        f.upPa = upPa();
        burst.glow.add(f);
        // this frame's own light against the burst's (what the camera really gave), else the light asked for
        double light = res != null && res[0] > 0 && res[1] > 0 ? res[0] * 1e-9 * res[1] : exposure.light();
        burst.glowGains.add(light / mainExposure.light());
        if (burst.glow.size() >= glowWant) {
            endGlow();
            finishBurst();
        }
    }

    /** The burst's own exposure back. */
    private void endGlow() {
        if (mainExposure == null) return;
        exposure = mainExposure;
        mainExposure = null;
        apply();
    }

    private void finishBurst() {
        final Burst b = burst;
        burst = null;
        stage = Stage.READY;
        if (b == null) return;
        b.fps = fps;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) listener.onBurst(b);
            }
        });
    }

    private void startFocus() {
        sweep = FocusSweep.full(focusLens, FocusSweep.Kind.DAYLIGHT, target == SUN || target == SUNSET ? "the Sun" : target == VENUS ? "Venus" : jupiter ? "Jupiter" : "the Moon");
        focusScores.clear();
        stage = Stage.FOCUSING;
        double f = sweep.next();
        if (Double.isNaN(f)) {
            stage = Stage.READY;
            return;
        }
        focus = (float) f;
        focusAskedNs = SystemClock.elapsedRealtimeNanos();
        apply();
    }

    /** Whether this frame's lens was at the focus asked for, and still (its capture result says so). */
    private boolean lensThere(long[] res) {
        return focusLens != null && res != null && res[2] != -1 && Math.abs(Float.intBitsToFloat((int) res[2]) - focus) < 0.004 + 0.05 * focusLens.fine
                && (res[3] == -1 || res[3] == CaptureResult.LENS_STATE_STATIONARY);
    }

    /** A frame while focusing: once the lens is at the setting, a few frames scored, then the next setting. */
    private void focusFrame(ShortBuffer raw, int rowStride, int w, int h, int[] c, int side, long[] res) {
        boolean there = lensThere(res);
        boolean waited = SystemClock.elapsedRealtimeNanos() - focusAskedNs > 600_000_000L;
        if (!there && !waited) return;
        short[] crop = MoonFinder.crop(raw, rowStride, w, h, c[0], c[1], side, side);
        focusScores.add(jupiter ? PointFinder.sharpness(crop, side, side, c[0], c[1], spec)
                : MoonStack.sharpness(new MoonStack.Frame(crop, side, side, c[0], c[1], 0), spec));
        if (focusScores.size() < FocusSweep.HAND_FRAMES) return;
        // the sharpest of them (the hand's shake only ever blurs a frame)
        double best = FocusSweep.handHeld(focusScores);
        focusScores.clear();
        sweep.add(focus, best, 0, 0, best > 0);
        double next = sweep.next();
        if (sweep.done() || Double.isNaN(next)) {
            FocusSweep.Result r = sweep.result();
            if (r != null && r.ok && !Double.isNaN(r.focus)) {
                focus = (float) Math.max(0, r.focus);
                keepFocus(focus); // 3.11: for planets and stars by day to start from
            } else {
                focus = 0f;
            }
            sweep = null;
            focusScores.add(-1.0); // focused once: not again unless asked
            // Jupiter is a dot: in focus its brightest pixel is up to twice what it was blurred, so it's metered
            // again once the lens is there (then ready)
            stage = jupiter ? Stage.METERING : Stage.READY;
            levels.clear();
            focusAskedNs = SystemClock.elapsedRealtimeNanos();
            apply();
            return;
        }
        focus = (float) next;
        focusAskedNs = SystemClock.elapsedRealtimeNanos();
        apply();
    }

    private String words() {
        if (target == SUNSET) {
            switch (stage) {
                case METERING:
                    return burnt ? "Too bright to measure yet: wait till it's lower and redder (or put the solar filter on)" : "Found the Sun: setting the exposure";
                case FOCUSING:
                    return "Focusing on the Sun's edge (hold steady)";
                case READY:
                    return "Ready: measure its shape, or watch for the green flash";
                case SHOOTING:
                    return burst != null && burst.watch ? "Watching the last of the Sun: hold steady" : "Measuring the Sun: hold steady";
                default:
                    return "Looking for the Sun";
            }
        }
        if (target == SUN) {
            switch (stage) {
                case METERING:
                    return "Found the Sun: setting the exposure";
                case FOCUSING:
                    return "Focusing on the Sun's edge (hold steady)";
                case READY:
                    return "Ready: hold steady and shoot";
                case SHOOTING:
                    return "Shooting the Sun: hold steady";
                default:
                    return "Looking for the Sun";
            }
        }
        if (target == VENUS) {
            switch (stage) {
                case METERING:
                    return "Found it: setting the exposure";
                case FOCUSING:
                    return "Focusing on Venus (hold steady)";
                case READY:
                    return "There it is: Venus, in the daytime sky!";
                default:
                    return "Looking for Venus";
            }
        }
        if (jupiter) {
            switch (stage) {
                case METERING:
                    return "Found Jupiter: setting the exposure";
                case FOCUSING:
                    return "Focusing on Jupiter (hold steady)";
                case READY:
                    return "Ready: hold steady and shoot";
                case SHOOTING:
                    return "Shooting Jupiter: hold steady";
                case GLOW:
                    return "Now its moons: keep holding steady";
                default:
                    return "Looking for Jupiter";
            }
        }
        switch (stage) {
            case METERING:
                return "Found the Moon: setting the exposure";
            case FOCUSING:
                return "Focusing on the Moon's craters (hold steady)";
            case READY:
                return "Ready: hold steady and shoot";
            case SHOOTING:
                return "Shooting: hold steady";
            case GLOW:
                return "Now the Earth's glow on the dark part: hold steady";
            default:
                return "Looking for the Moon";
        }
    }

    private void live(long now, int[] closeUp, int cw, int chh, int fw, int fh, String words) {
        lastLiveMs = now;
        final Live l = new Live();
        l.stage = stage;
        l.spot = spot;
        l.frameW = fw;
        l.frameH = fh;
        l.closeUp = closeUp;
        l.closeW = cw;
        l.closeH = chh;
        l.exposure = exposure != null ? exposure.toString() : "";
        l.focus = focusLens == null ? "fixed focus" : stage == Stage.FOCUSING ? String.format(Locale.US, "focusing (%.2f)", focus)
                : String.format(Locale.US, "focus %.2f", focus);
        l.lens = lens != null ? lens.describe() : "";
        l.words = words;
        l.fps = fps;
        l.got = burst != null ? (stage == Stage.GLOW ? burst.glow.size() : burst.frames.size()) : 0;
        l.want = burst != null ? (stage == Stage.GLOW ? glowWant : burstWant) : 0;
        l.burnt = burnt && target == SUNSET;
        l.watching = burst != null && burst.watch;
        l.lostFrames = burst != null ? burst.lostFrames : 0;
        DayPointer d = day;
        if (target == DAYPOINT && d != null) l.day = d.look(true); // planets and stars by day (3.11)
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) listener.onLive(l);
            }
        });
    }

    /**
     * The wall clock (Unix ms), read here only: the robots' stand-in camera gives the real one, as Robolectric's own
     * clock in the class it stands in for starts in 1970 and moves only when the test moves it.
     */
    long wallMs() {
        return System.currentTimeMillis();
    }

    private void problem(final String why) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) listener.onProblem(why);
            }
        });
    }

    /** The live close-up as a bitmap (main thread). */
    static Bitmap bitmap(Live l) {
        if (l.closeUp == null || l.closeW <= 0) return null;
        return Bitmap.createBitmap(l.closeUp, l.closeW, l.closeH, Bitmap.Config.ARGB_8888);
    }
}
