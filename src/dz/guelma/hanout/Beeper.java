package dz.guelma.hanout;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Loud supermarket «طيط»: generated 2400 Hz tone with a short envelope,
 *  played at full gain on the media stream. Silent/vibrate ringer modes
 *  suppress the tone; vibration always fires. */
public final class Beeper {
    private Beeper() {}

    private static AudioTrack track;
    private static byte[] pcm;

    private static synchronized byte[] tonePcm() {
        if (pcm != null) return pcm;
        int rate = 44100, ms = 140;
        int n = rate * ms / 1000;
        pcm = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            double t = (double) i / rate;
            double env = Math.min(1.0, i / (rate * 0.008));           // attack
            env *= Math.min(1.0, (n - i) / (rate * 0.030));           // release
            double s = Math.sin(2 * Math.PI * 2400 * t) * env;
            short v = (short) (s * Short.MAX_VALUE * 0.95);
            pcm[i * 2] = (byte) (v & 0xFF);
            pcm[i * 2 + 1] = (byte) ((v >> 8) & 0xFF);
        }
        return pcm;
    }

    public static void beep(Context c) {
        vibrate(c);
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL)
                return; // silent / vibrate: no tone
            synchronized (Beeper.class) {
                byte[] data = tonePcm();
                if (track == null) {
                    track = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build())
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setSampleRate(44100)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build())
                            .setBufferSizeInBytes(data.length)
                            .setTransferMode(AudioTrack.MODE_STATIC)
                            .build();
                    track.write(data, 0, data.length);
                }
                track.stop();
                track.reloadStaticData();
                track.setVolume(1.0f);
                track.play();
            }
        } catch (Exception e) { /* tone is best-effort */ }
    }

    private static void vibrate(Context c) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(60,
                            VibrationEffect.DEFAULT_AMPLITUDE));
                } else v.vibrate(60);
            }
        } catch (Exception e) {}
    }
}
