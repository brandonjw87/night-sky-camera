package com.brandon.nightsky;

import android.content.Context;

import com.brandon.nightsky.processing.Comets;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

/** 3.12 Comet: reads assets/comets.json into {@link Comets} once, when the app starts (no comets if it can't be read). */
final class CometData {
    private CometData() {
    }

    static void install(Context c) {
        try (InputStream in = c.getApplicationContext().getAssets().open("comets.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            Comets.install(Comets.parse(new String(out.toByteArray(), "UTF-8")));
        } catch (IOException | RuntimeException e) {
            Comets.install(new ArrayList<Comets.Comet>());
        }
    }
}
