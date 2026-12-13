package com.brandon.nightsky;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import com.brandon.nightsky.processing.Chimes;

/**
 * Sky Hunt's sounds (3.6): a chime for each catch, brighter for a new card, a "ta-da" for a mission, a sparkle for a
 * badge, a fanfare for a new rank ({@link Chimes}). They play on the media volume, like a game's, and not at all while
 * the phone is on silent or vibrate (someone may be asleep) or with Sky Hunt's sounds turned off.
 */
final class HuntSounds {
    private static final short[][] MADE = new short[Chimes.FOIL + 1][]; // foils (3.11): a sixth, the shimmer
    private static AudioTrack playing;

    private HuntSounds() {}

    /** Plays a sound off the main thread (nothing if sounds are off or the phone is silenced). */
    static void play(Context c, final int which) {
        if (!new Prefs(c).huntSounds()) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    playNow(which);
                } catch (RuntimeException e) {
                    android.util.Log.w("NightSky", "hunt sound", e);
                }
            }
        }, "hunt-sound").start();
    }

    private static synchronized void playNow(int which) {
        short[] pcm = MADE[which];
        if (pcm == null) pcm = MADE[which] = Chimes.sound(which);
        if (playing != null) {
            try {
                playing.stop();
            } catch (IllegalStateException ignored) {
            }
            playing.release();
            playing = null;
        }
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Chimes.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        t.write(pcm, 0, pcm.length);
        t.play();
        playing = t;
    }
}
