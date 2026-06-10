package com.example.studienarbeit;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.SoundPool;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Plays piano notes via SoundPool when .ogg asset files are present in
 * assets/notes/, and falls back to a synthesized tone for any missing file.
 *
 * Expected filenames (place in app/src/main/assets/notes/):
 *   C.ogg  Cs.ogg  D.ogg  Ds.ogg  E.ogg  F.ogg
 *   Fs.ogg G.ogg   Gs.ogg A.ogg   As.ogg B.ogg
 */
public class NotePlayer {

    private static final String ASSET_DIR = "notes";
    private static final int MAX_STREAMS = 4;

    private static final Map<String, String> NOTE_FILES = new HashMap<>();
    static {
        NOTE_FILES.put("C",  "C.ogg");
        NOTE_FILES.put("C#", "Cs.ogg");
        NOTE_FILES.put("D",  "D.ogg");
        NOTE_FILES.put("D#", "Ds.ogg");
        NOTE_FILES.put("E",  "E.ogg");
        NOTE_FILES.put("F",  "F.ogg");
        NOTE_FILES.put("F#", "Fs.ogg");
        NOTE_FILES.put("G",  "G.ogg");
        NOTE_FILES.put("G#", "Gs.ogg");
        NOTE_FILES.put("A",  "A.ogg");
        NOTE_FILES.put("A#", "As.ogg");
        NOTE_FILES.put("B",  "B.ogg");
    }

    private static final Map<String, Double> FREQUENCIES = new HashMap<>();
    static {
        FREQUENCIES.put("C",  261.63);
        FREQUENCIES.put("C#", 277.18);
        FREQUENCIES.put("D",  293.66);
        FREQUENCIES.put("D#", 311.13);
        FREQUENCIES.put("E",  329.63);
        FREQUENCIES.put("F",  349.23);
        FREQUENCIES.put("F#", 369.99);
        FREQUENCIES.put("G",  392.00);
        FREQUENCIES.put("G#", 415.30);
        FREQUENCIES.put("A",  440.00);
        FREQUENCIES.put("A#", 466.16);
        FREQUENCIES.put("B",  493.88);
    }

    private static final int SAMPLE_RATE = 44100;
    private static final double DURATION_SEC = 1.0;
    private static final double DECAY = 4.0;

    private final SoundPool soundPool;
    private final Map<String, Integer> soundIds = new HashMap<>();
    private final Set<Integer> loadedIds = new HashSet<>();

    public NotePlayer(Context context) {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();

        soundPool = new SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(attrs)
                .build();

        soundPool.setOnLoadCompleteListener((sp, sampleId, status) -> {
            if (status == 0) {
                synchronized (loadedIds) {
                    loadedIds.add(sampleId);
                }
            }
        });

        for (Map.Entry<String, String> entry : NOTE_FILES.entrySet()) {
            String path = ASSET_DIR + "/" + entry.getValue();
            try {
                AssetFileDescriptor afd = context.getAssets().openFd(path);
                int id = soundPool.load(afd, 1);
                soundIds.put(entry.getKey(), id);
                afd.close();
            } catch (IOException ignored) {
                // File not present — this note will use the synthesizer fallback.
            }
        }
    }

    public void play(String noteName) {
        Integer soundId = soundIds.get(noteName);
        if (soundId != null) {
            boolean ready;
            synchronized (loadedIds) {
                ready = loadedIds.contains(soundId);
            }
            if (ready) {
                soundPool.play(soundId, 1f, 1f, 0, 0, 1f);
                return;
            }
        }
        synthesize(noteName);
    }

    public void close() {
        soundPool.release();
    }

    private void synthesize(String noteName) {
        Double freq = FREQUENCIES.get(noteName);
        if (freq == null) return;

        final double frequency = freq;
        new Thread(() -> {
            int numSamples = (int) (SAMPLE_RATE * DURATION_SEC);
            short[] samples = new short[numSamples];

            for (int i = 0; i < numSamples; i++) {
                double t = (double) i / SAMPLE_RATE;
                double envelope = Math.exp(-DECAY * t);
                double value = 0.50 * Math.sin(2 * Math.PI * frequency * t)
                             + 0.25 * Math.sin(2 * Math.PI * frequency * 2 * t)
                             + 0.13 * Math.sin(2 * Math.PI * frequency * 3 * t)
                             + 0.07 * Math.sin(2 * Math.PI * frequency * 4 * t)
                             + 0.03 * Math.sin(2 * Math.PI * frequency * 5 * t);
                samples[i] = (short) (Short.MAX_VALUE * 0.9 * envelope * value);
            }

            AudioTrack track = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    numSamples * 2,
                    AudioTrack.MODE_STATIC,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
            );

            track.write(samples, 0, numSamples);
            track.play();

            try {
                Thread.sleep((long) (DURATION_SEC * 1000));
            } catch (InterruptedException ignored) {
            }

            track.stop();
            track.release();
        }).start();
    }
}
