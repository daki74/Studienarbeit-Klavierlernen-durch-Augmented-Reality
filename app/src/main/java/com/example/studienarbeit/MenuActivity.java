package com.example.studienarbeit;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Game-style main menu. Entry point of the app; leads into the progression
 * (level map) screen, from which the actual AR practice is launched.
 */
public class MenuActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_menu);

        View.OnClickListener toProgression =
                v -> startActivity(new Intent(this, ProgressionActivity.class));
        findViewById(R.id.playButton).setOnClickListener(toProgression);
    }
}
