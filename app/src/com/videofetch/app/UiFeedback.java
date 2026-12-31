package com.videofetch.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Custom Haptics & Subtle UI Acoustic Clicks (#50).
 * Synthesizes 3 whisper-soft PCM ticks in RAM (0 KB assets, muted in silent/vibrate mode)
 * and crisp VibrationEffect micro-pulses, both independently toggleable in Settings.
 */
public class UiFeedback {
    private static final int SAMPLE_RATE = 44100;
    private static volatile boolean initDone = false;
    private static AudioTrack sfxTap;
    private static AudioTrack sfxSnap;
    private static AudioTrack sfxSuccess;

    private static void ensureSounds() {
        if (initDone) return;
        synchronized (UiFeedback.class) {
            if (initDone) return;
            try {
                sfxTap = buildStaticTrack(synthTap());
                sfxSnap = buildStaticTrack(synthSnap());
                sfxSuccess = buildStaticTrack(synthSuccess());
            } catch (Throwable ignored) {
            }
            initDone = true;
        }
    }

    private static AudioTrack buildStaticTrack(short[] pcm) {
        int byteLen = pcm.length * 2;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        AudioFormat fmt = new AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build();
        AudioTrack at = new AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(byteLen)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        at.write(pcm, 0, pcm.length);
        return at;
    }

    // Ultra-soft 10 ms frosted-glass tap
    private static short[] synthTap() {
        int n = (int) (SAMPLE_RATE * 0.012);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) SAMPLE_RATE;
            double env = Math.exp(-t * 420.0) * Math.min(1.0, i / 18.0);
            double wave = Math.sin(2.0 * Math.PI * (1450.0 - t * 18000.0) * t);
            out[i] = (short) (wave * env * 0.16 * Short.MAX_VALUE);
        }
        return out;
    }

    // Crisp magnetic detent snap (18 ms)
    private static short[] synthSnap() {
        int n = (int) (SAMPLE_RATE * 0.022);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) SAMPLE_RATE;
            double env = Math.exp(-t * 280.0) * Math.min(1.0, i / 14.0);
            double w1 = Math.sin(2.0 * Math.PI * (920.0 + 480.0 * Math.exp(-t * 220.0)) * t);
            double w2 = Math.sin(2.0 * Math.PI * 2100.0 * t) * 0.25 * Math.exp(-t * 600.0);
            out[i] = (short) ((w1 + w2) * env * 0.20 * Short.MAX_VALUE);
        }
        return out;
    }

    // Subtle rising two-note chime (150 ms)
    private static short[] synthSuccess() {
        int n = (int) (SAMPLE_RATE * 0.16);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) SAMPLE_RATE;
            double s = 0.0;
            if (t < 0.095) {
                double e1 = Math.exp(-t * 36.0) * Math.min(1.0, i / 80.0);
                s += Math.sin(2.0 * Math.PI * 880.0 * t) * e1 * 0.13;
            }
            if (t >= 0.052) {
                double t2 = t - 0.052;
                double e2 = Math.exp(-t2 * 26.0) * Math.min(1.0, t2 / 0.002);
                s += Math.sin(2.0 * Math.PI * 1318.5 * t2) * e2 * 0.15;
            }
            out[i] = (short) (Math.tanh(s * 1.4) * Short.MAX_VALUE);
        }
        return out;
    }

    private static void playTrack(Context ctx, AudioTrack track) {
        if (ctx == null || !AppSettings.isUiSoundsEnabled(ctx)) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            ensureSounds();
            if (track == null) return;
            synchronized (track) {
                try {
                    track.stop();
                    track.reloadStaticData();
                    track.play();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void vibrate(Context ctx, long ms, int amplitude) {
        if (ctx == null || !AppSettings.isHapticsEnabled(ctx)) return;
        try {
            Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, amplitude));
            } else {
                vib.vibrate(ms);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void vibratePattern(Context ctx) {
        if (ctx == null || !AppSettings.isHapticsEnabled(ctx)) return;
        try {
            Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(
                        new long[]{0, 12, 48, 20},
                        new int[]{0, 95, 0, 155},
                        -1
                ));
            } else {
                vib.vibrate(new long[]{0, 14, 48, 22}, -1);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void tap(View v) {
        if (v == null) return;
        Context ctx = v.getContext();
        if (AppSettings.isHapticsEnabled(ctx)) {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        }
        ensureSounds();
        playTrack(ctx, sfxTap);
    }

    public static void snap(View v) {
        if (v == null) return;
        Context ctx = v.getContext();
        vibrate(ctx, 16L, 145);
        ensureSounds();
        playTrack(ctx, sfxSnap);
    }

    public static void success(Context ctx) {
        if (ctx == null) return;
        vibratePattern(ctx);
        ensureSounds();
        playTrack(ctx, sfxSuccess);
    }
}
