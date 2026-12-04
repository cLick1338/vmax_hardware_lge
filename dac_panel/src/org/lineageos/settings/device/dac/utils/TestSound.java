//Vmax
package org.lineageos.settings.device.dac.utils;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

// Short rising scale, same on both channels, played as media (current volume, dual speakers path)
public final class TestSound {
    private static final int RATE = 48000;
    //C6 major scale up to C7: the earpiece hardly plays below ~1 kHz in free air
    private static final double[] NOTES = {
            1046.50, 1174.66, 1318.51, 1396.91, 1567.98, 1760.00, 1975.53, 2093.00 };
    private static final int NOTE_MS = 180;
    private AudioTrack track;

    public synchronized void play() {
        stop();
        short[] pcm = scale();
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        track.write(pcm, 0, pcm.length);
        final AudioTrack t = track;
        t.setNotificationMarkerPosition(pcm.length / 2);
        t.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
            @Override
            public void onMarkerReached(AudioTrack at) {
                release(t);
            }

            @Override
            public void onPeriodicNotification(AudioTrack at) {}
        });
        t.play();
    }

    public synchronized void stop() {
        if (track != null)
            release(track);
    }

    private synchronized void release(AudioTrack t) {
        t.release();
        if (track == t)
            track = null;
    }

    private static short[] scale() {
        int n = RATE * NOTE_MS / 1000, attack = RATE / 200, total = n * NOTES.length + RATE / 10;
        short[] pcm = new short[total * 2];
        for (int k = 0; k < NOTES.length; k++) {
            double w = 2 * Math.PI * NOTES[k] / RATE;
            for (int i = 0; i < n; i++) {
                double env = Math.min(1.0, (double) i / attack) * Math.exp(-3.0 * i / n);
                double v = env * (0.55 * Math.sin(w * i) + 0.15 * Math.sin(2 * w * i)); //-3 dBFS peak
                short s = (short) Math.round(v * 32767);
                pcm[(k * n + i) * 2] = s;
                pcm[(k * n + i) * 2 + 1] = s;
            }
        }
        return pcm;
    }
}
