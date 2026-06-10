package com.example.studienarbeit;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parses standard MIDI files (.mid) from assets/songs/ into Song objects.
 * Only note-on events are used; simultaneous notes at the same tick are
 * deduplicated by keeping the highest pitch (melody extraction).
 */
public class MidiSongLoader {

    private static final String ASSET_DIR = "songs";
    private static final String[] NOTE_NAMES = {
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    };

    public static List<Song> loadAll(Context context) {
        List<Song> songs = new ArrayList<>();
        try {
            String[] files = context.getAssets().list(ASSET_DIR);
            if (files == null) return songs;
            for (String file : files) {
                String lower = file.toLowerCase();
                if (!lower.endsWith(".mid") && !lower.endsWith(".midi")) continue;
                try {
                    songs.add(load(context, ASSET_DIR + "/" + file));
                } catch (Exception ignored) {
                    // Skip malformed or unreadable files silently.
                }
            }
        } catch (IOException ignored) {
        }
        return songs;
    }

    private static Song load(Context context, String path) throws IOException {
        byte[] data;
        try (InputStream in = context.getAssets().open(path)) {
            data = readAllBytes(in);
        }
        return parse(data, titleFromPath(path));
    }

    // -------------------------------------------------------------------------
    // MIDI parser
    // -------------------------------------------------------------------------

    private static Song parse(byte[] d, String title) throws IOException {
        if (d.length < 14 || !matchTag(d, 0, "MThd")) {
            throw new IOException("Not a valid MIDI file: " + title);
        }

        int format    = u16(d, 8);
        int numTracks = u16(d, 10);

        // Collect (absoluteTick, midiPitch) for every note-on across all tracks.
        List<long[]> events = new ArrayList<>();
        int pos = 14;

        for (int t = 0; t < numTracks && pos + 8 <= d.length; t++) {
            if (!matchTag(d, pos, "MTrk")) break;
            int trackLen = (int) u32(d, pos + 4);
            int trackStart = pos + 8;
            int trackEnd   = trackStart + trackLen;
            pos = trackEnd;

            // In format-1 MIDI, track 0 is the tempo/time-signature track — no notes.
            if (format == 1 && t == 0) continue;

            parseTrack(d, trackStart, trackEnd, events);
        }

        if (events.isEmpty()) {
            throw new IOException("No notes found in: " + title);
        }

        // Sort by tick, group same-tick notes, keep highest pitch (melody).
        Collections.sort(events, (a, b) -> Long.compare(a[0], b[0]));

        List<String[]> steps = new ArrayList<>();
        int i = 0;
        while (i < events.size()) {
            long tick = events.get(i)[0];
            int maxPitch = (int) events.get(i)[1];
            int j = i + 1;
            while (j < events.size() && events.get(j)[0] == tick) {
                if (events.get(j)[1] > maxPitch) maxPitch = (int) events.get(j)[1];
                j++;
            }
            // Single highest note per tick — melody extraction for beginner readability.
            steps.add(new String[]{NOTE_NAMES[maxPitch % 12]});
            i = j;
        }

        return new Song(title, steps.toArray(new String[0][]));
    }

    private static void parseTrack(byte[] d, int start, int end, List<long[]> out) {
        long tick = 0;
        int runningStatus = 0;
        int p = start;
        int[] pos = {p};

        while (pos[0] < end) {
            // Delta time
            tick += varLen(d, pos);
            if (pos[0] >= end) break;

            int b = d[pos[0]] & 0xFF;
            int status;

            if (b >= 0x80) {
                status = b;
                pos[0]++;
                if (b < 0xF0) runningStatus = b; // channel messages update running status
            } else {
                status = runningStatus; // data byte — reuse previous status
            }

            int type = status & 0xF0;

            if (status == 0xFF) {               // Meta event
                if (pos[0] >= end) break;
                pos[0]++;                        // meta type byte
                int len = (int) varLen(d, pos);
                pos[0] = Math.min(pos[0] + len, end);

            } else if (status == 0xF0 || status == 0xF7) { // SysEx
                int len = (int) varLen(d, pos);
                pos[0] = Math.min(pos[0] + len, end);

            } else if (type == 0x90) {          // Note On
                if (pos[0] + 2 > end) break;
                int note = d[pos[0]++] & 0xFF;
                int vel  = d[pos[0]++] & 0xFF;
                if (vel > 0) out.add(new long[]{tick, note});

            } else if (type == 0x80            // Note Off
                    || type == 0xA0            // Aftertouch
                    || type == 0xB0            // Control Change
                    || type == 0xE0) {         // Pitch Bend
                pos[0] = Math.min(pos[0] + 2, end);

            } else if (type == 0xC0            // Program Change
                    || type == 0xD0) {         // Channel Pressure
                pos[0] = Math.min(pos[0] + 1, end);

            } else {
                break; // unknown status — abort this track
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static boolean matchTag(byte[] d, int pos, String tag) {
        if (pos + 4 > d.length) return false;
        for (int i = 0; i < 4; i++) {
            if ((d[pos + i] & 0xFF) != tag.charAt(i)) return false;
        }
        return true;
    }

    private static int u16(byte[] d, int pos) {
        return ((d[pos] & 0xFF) << 8) | (d[pos + 1] & 0xFF);
    }

    private static long u32(byte[] d, int pos) {
        return ((long) (d[pos]   & 0xFF) << 24)
             | ((long) (d[pos+1] & 0xFF) << 16)
             | ((long) (d[pos+2] & 0xFF) <<  8)
             |  (long) (d[pos+3] & 0xFF);
    }

    private static long varLen(byte[] d, int[] pos) {
        long value = 0;
        int b;
        do {
            if (pos[0] >= d.length) break;
            b = d[pos[0]++] & 0xFF;
            value = (value << 7) | (b & 0x7F);
        } while ((b & 0x80) != 0);
        return value;
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
        return buf.toByteArray();
    }

    private static String titleFromPath(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.contains(".")) name = name.substring(0, name.lastIndexOf('.'));
        return name.replace('_', ' ').replace('-', ' ');
    }
}
