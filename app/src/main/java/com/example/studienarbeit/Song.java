package com.example.studienarbeit;

public class Song {
    public final String title;
    /** Each entry is a set of notes to press simultaneously. Single notes are arrays of length 1. */
    public final String[][] notes;

    public Song(String title, String[][] notes) {
        this.title = title;
        this.notes = notes;
    }
}
