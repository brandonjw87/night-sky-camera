package com.brandon.nightsky;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;

import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;

/**
 * The wide camera of the Day tab's screens (3.7 to 3.9) with no Camera2 under it: {@link HaloCamera#open} picks the
 * camera and its zoom from those the test gave Android ({@link HaloCamera#choose}, for real, so the picture's angle is
 * worked out from the lens as on the phone) and starts its thread; then the test hands the screen its frames. Everything
 * after the frame (the measuring, the readings, closing) is the app's own code.
 */
@Implements(HaloCamera.class)
public class FakeHaloCamera {
    @RealObject
    HaloCamera real;
    /** The camera a screen opened last, and how many times one was opened. */
    static volatile HaloCamera opened;
    static volatile int opens;

    @Implementation
    protected String open(SurfaceTexture st) {
        CameraManager cm = (CameraManager) RuntimeEnvironment.getApplication().getSystemService(Context.CAMERA_SERVICE);
        try {
            real.choose(cm);
        } catch (CameraAccessException e) {
            return "Could not open the camera: " + e.getMessage();
        }
        if (real.cameraId == null) return "This phone has no back camera.";
        real.startThread();
        opens++;
        opened = real;
        return null;
    }
}
