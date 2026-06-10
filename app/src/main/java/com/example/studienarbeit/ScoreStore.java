package com.example.studienarbeit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persists the best score and star rating per song title across sessions.
 * Backed by a single {@link SharedPreferences} file; keys are derived from
 * the song title.
 */
public class ScoreStore {

    private static final String PREFS = "piano_scores";

    private final SharedPreferences prefs;

    public ScoreStore(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public int bestScore(String title) {
        return prefs.getInt(key(title, "score"), 0);
    }

    public int bestStars(String title) {
        return prefs.getInt(key(title, "stars"), 0);
    }

    /**
     * Records a finished run, keeping the better score and the better star
     * rating seen so far for this song.
     */
    public void record(String title, int score, int stars) {
        SharedPreferences.Editor editor = prefs.edit();
        if (score > bestScore(title)) {
            editor.putInt(key(title, "score"), score);
        }
        if (stars > bestStars(title)) {
            editor.putInt(key(title, "stars"), stars);
        }
        editor.apply();
    }

    private static String key(String title, String field) {
        return title + "::" + field;
    }
}
