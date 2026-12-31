package com.videofetch.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-bloat, pre-synthesized cinema SFX bank (0 KB APK assets, instant RAM playback).
 * Pre-generates 7 crisp, speaker-tuned effects once on initialization so playback
 * has zero synthesis stutter even on low-end devices.
 */
public class ShowcaseAudio {
    public static final int SFX_WHOOSH = 1;
    public static final int SFX_LOCK = 2;
    public static final int SFX_SNAP = 3;
    public static final int SFX_VERIFY = 4;
    public static final int SFX_TICK = 5;
    public static final int SFX_SCAN = 6;
    public static final int SFX_RIPPLE = 7;

    private static final int SAMPLE_RATE = 22050;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private volatile boolean enabled = true;
    private volatile boolean released = false;
    private volatile long lastRippleMs = 0L;

    // Pre-synthesized PCM buffers (ready immediately with 0 ms CPU stutter!)
    private short[] pcmWhoosh, pcmLock, pcmSnap, pcmVerify, pcmTick, pcmScan, pcmRipple;
    private volatile boolean ready = false;

    public ShowcaseAudio() {
        pool.execute(() -> {
            pcmWhoosh = synthWhoosh();
            pcmLock = synthLockChord();
            pcmSnap = synthChime(740.0, 1108.73, 0.22, 0.30);
            pcmVerify = synthChord(new double[]{392.0, 493.88, 587.33, 783.99}, 0.72, 0.34);
            pcmTick = synthTick();
            pcmScan = synthScanPing();
            pcmRipple = synthChime(523.25, 1046.5, 0.20, 0.19);
            ready = true;
        });
    }

    public void setEnabled(boolean on) {
        this.enabled = on;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void play(int kind) {
        if (!enabled || released || !ready) return;
        if (kind == SFX_RIPPLE) {
            long now = System.currentTimeMillis();
            if (now - lastRippleMs < 260L) return;
            lastRippleMs = now;
        }
        final short[] buf;
        switch (kind) {
            case SFX_WHOOSH: buf = pcmWhoosh; break;
            case SFX_LOCK:   buf = pcmLock; break;
            case SFX_SNAP:   buf = pcmSnap; break;
            case SFX_VERIFY: buf = pcmVerify; break;
            case SFX_TICK:   buf = pcmTick; break;
            case SFX_SCAN:   buf = pcmScan; break;
            case SFX_RIPPLE: buf = pcmRipple; break;
            default: return;
        }
        if (buf == null) return;
        pool.execute(() -> {
            if (!enabled || released) return;
            try {
                playPcm(buf);
            } catch (Throwable ignored) {
            }
        });
    }

    private short[] synthWhoosh() {
        int n = (int) (SAMPLE_RATE * 0.26);
        short[] out = new short[n];
        double seed = 0.37, lp = 0.0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) n;
            double env = Math.sin(t * Math.PI);
            seed = (seed * 16807.0) % 2147483647.0;
            double white = (seed / 1073741823.5) - 1.0;
            lp += (white - lp) * (0.05 + 0.20 * env);
            double sweep = Math.sin(2.0 * Math.PI * (120.0 + 340.0 * t * t) * (i / (double) SAMPLE_RATE));
            double s = (lp * 0.65 + sweep * 0.35) * env * 0.28;
            out[i] = softClip(s);
        }
        return out;
    }

    private short[] synthLockChord() {
        int n = (int) (SAMPLE_RATE * 0.62);
        short[] out = new short[n];
        double[] fs = {110.0, 220.0, 329.63, 440.0};
        for (int i = 0; i < n; i++) {
            double ts = i / (double) SAMPLE_RATE;
            double u = i / (double) n;
            double env = Math.min(1.0, u / 0.03) * Math.exp(-u * 3.4);
            // Soft sub-bass thump at start
            double sub = Math.sin(2.0 * Math.PI * (95.0 - 40.0 * Math.min(1.0, u * 4.0)) * ts) * Math.exp(-u * 7.5) * 0.45;
            double chord = 0.0;
            for (double f : fs) chord += Math.sin(2.0 * Math.PI * f * ts) * 0.16;
            out[i] = softClip((sub + chord * env) * 0.42);
        }
        return out;
    }

    private short[] synthTick() {
        int n = (int) (SAMPLE_RATE * 0.045);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double ts = i / (double) SAMPLE_RATE;
            double u = i / (double) n;
            double env = Math.exp(-u * 12.0);
            double s = Math.sin(2.0 * Math.PI * (980.0 - 420.0 * u) * ts) * env * 0.26;
            out[i] = softClip(s);
        }
        return out;
    }

    private short[] synthScanPing() {
        int n = (int) (SAMPLE_RATE * 0.24);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double ts = i / (double) SAMPLE_RATE;
            double u = i / (double) n;
            double env = Math.min(1.0, u / 0.03) * Math.exp(-u * 5.0);
            double f = (u < 0.45) ? 660.0 : 990.0;
            double s = Math.sin(2.0 * Math.PI * f * ts) * env * 0.24;
            out[i] = softClip(s);
        }
        return out;
    }

    private short[] synthChime(double f0, double f1, double durSec, double gain) {
        int n = (int) (SAMPLE_RATE * durSec);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double ts = i / (double) SAMPLE_RATE;
            double u = i / (double) n;
            double env = Math.min(1.0, u / 0.03) * Math.exp(-u * 4.5) * gain;
            double s = Math.sin(2.0 * Math.PI * f0 * ts) * 0.58 + Math.sin(2.0 * Math.PI * f1 * ts) * 0.42;
            out[i] = softClip(s * env);
        }
        return out;
    }

    private short[] synthChord(double[] freqs, double durSec, double gain) {
        int n = (int) (SAMPLE_RATE * durSec);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double ts = i / (double) SAMPLE_RATE;
            double u = i / (double) n;
            double env = Math.min(1.0, u / 0.04) * Math.exp(-u * 3.5) * gain;
            double sum = 0.0;
            for (int k = 0; k < freqs.length; k++) {
                // Slight harmonic stagger for rich glass feel
                double delay = k * 0.035;
                if (ts >= delay) {
                    sum += Math.sin(2.0 * Math.PI * freqs[k] * (ts - delay)) / freqs.length;
                }
            }
            out[i] = softClip(sum * env);
        }
        return out;
    }

    private short softClip(double x) {
        double y = Math.tanh(x * 1.45);
        return (short) Math.max(-32767, Math.min(32767, y * 32767.0));
    }

    private void playPcm(short[] pcm) {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        AudioFormat fmt = new AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build();
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        try {
            track.write(pcm, 0, pcm.length);
            track.play();
            Thread.sleep(Math.round((pcm.length * 1000.0) / SAMPLE_RATE) + 30L);
        } catch (InterruptedException ignored) {
        } finally {
            try {
                track.stop();
            } catch (Throwable ignored) {
            }
            track.release();
        }
    }

    public void release() {
        released = true;
        enabled = false;
        pool.shutdownNow();
    }
}
