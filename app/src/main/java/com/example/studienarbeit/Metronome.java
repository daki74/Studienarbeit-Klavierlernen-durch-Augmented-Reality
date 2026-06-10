package com.example.studienarbeit;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.SystemClock;

/**
 * Steady metronome that drives the rhythm practice mode.
 *
 * A background thread emits an audible click on every beat at a fixed tempo
 * and keeps the beat timeline anchored to a start time. Callers use
 * {@link #beatPhase(long)} to animate a beat-synced pulse on the target key
 * and {@link #msToNearestBeat(long)} to judge how close a key press lands to
 * a beat (Perfect / Good / Miss).
 */
public class Metronome {

    private final ToneGenerator tone;

    private Thread thread;
    private volatile boolean running;
    private volatile int bpm;
    private volatile long anchorTime; // uptimeMillis of beat 0 (last (re)start)

    public Metronome(int bpm) {
        this.bpm = clampBpm(bpm);
        ToneGenerator generator;
        try {
            generator = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
        } catch (RuntimeException e) {
            // Some devices throw if the audio path is momentarily unavailable.
            generator = null;
        }
        tone = generator;
    }

    public void setBpm(int bpm) {
        this.bpm = clampBpm(bpm);
    }

    public int getBpm() {
        return bpm;
    }

    public long beatIntervalMs() {
        return 60000L / bpm;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        anchorTime = SystemClock.uptimeMillis();
        thread = new Thread(this::loop, "Metronome");
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * Phase within the current beat in [0,1): 0 right on a beat, approaching 1
     * just before the next beat. Used to animate the anticipation pulse.
     */
    public float beatPhase(long now) {
        long interval = beatIntervalMs();
        long elapsed = now - anchorTime;
        if (elapsed < 0) {
            return 0f;
        }
        return (elapsed % interval) / (float) interval;
    }

    /**
     * Signed distance in milliseconds from {@code now} to the nearest beat.
     * Positive means the press was late (after the beat), negative means early.
     */
    public long msToNearestBeat(long now) {
        long interval = beatIntervalMs();
        long elapsed = now - anchorTime;
        long phaseMs = ((elapsed % interval) + interval) % interval;
        long toNext = interval - phaseMs;
        return (phaseMs <= toNext) ? phaseMs : -toNext;
    }

    private void loop() {
        long next = anchorTime;
        while (running) {
            if (tone != null) {
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 40);
            }
            next += beatIntervalMs();
            long sleep = next - SystemClock.uptimeMillis();
            if (sleep > 0) {
                try {
                    Thread.sleep(sleep);
                } catch (InterruptedException e) {
                    break;
                }
            } else {
                // Fell behind (e.g. tempo raised) — resync to avoid a click burst.
                next = SystemClock.uptimeMillis();
            }
        }
    }

    public void close() {
        stop();
        if (tone != null) {
            tone.release();
        }
    }

    private static int clampBpm(int bpm) {
        return Math.max(30, Math.min(240, bpm));
    }
}
