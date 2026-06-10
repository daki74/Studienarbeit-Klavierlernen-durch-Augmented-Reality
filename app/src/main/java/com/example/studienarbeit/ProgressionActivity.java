package com.example.studienarbeit;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Demonstrative progression ("Piano-Road"): songs are shown as a path of
 * level nodes. The first node is unlocked and launches the real AR practice;
 * the following nodes are locked and unlock — conceptually — once the previous
 * song is cleared with three stars. The lock state here is a static demo and
 * is not wired to real play data.
 */
public class ProgressionActivity extends AppCompatActivity {

    // Demo levels. stars are mock values; only the first node is unlocked.
    private static final String[] LEVEL_TITLES = {
            "Twinkle Twinkle", "Alle meine Entchen", "Hänschen klein",
            "Ode an die Freude", "Für Elise"
    };
    private static final int[] LEVEL_STARS = {1, 0, 0, 0, 0};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_progression);

        findViewById(R.id.backButton).setOnClickListener(v -> finish());

        LinearLayout container = findViewById(R.id.nodeContainer);
        for (int i = 0; i < LEVEL_TITLES.length; i++) {
            boolean unlocked = (i == 0); // demo: only the first level is open
            if (i > 0) {
                container.addView(buildConnector());
            }
            container.addView(buildNode(i, LEVEL_TITLES[i], LEVEL_STARS[i], unlocked));
        }
    }

    private View buildConnector() {
        View line = new View(this);
        line.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(4), dp(18));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.leftMargin = dp(8);
        line.setLayoutParams(lp);
        return line;
    }

    private View buildNode(int index, String title, int stars, boolean unlocked) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(unlocked ? R.drawable.bg_card : R.drawable.bg_card_locked);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(6);
        cardLp.bottomMargin = dp(6);
        card.setLayoutParams(cardLp);

        // Circular badge with the level number, or a lock when not yet open.
        TextView badge = new TextView(this);
        badge.setGravity(Gravity.CENTER);
        badge.setText(unlocked ? String.valueOf(index + 1) : "🔒");
        badge.setTextColor(unlocked ? 0xFF06231A : 0xFFFFFFFF);
        badge.setTextSize(unlocked ? 20 : 16);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setBackgroundResource(unlocked ? R.drawable.node_badge : R.drawable.node_badge_locked);
        card.addView(badge, new LinearLayout.LayoutParams(dp(48), dp(48)));

        // Title + stars / locked label.
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnLp =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        columnLp.leftMargin = dp(16);
        columnLp.rightMargin = dp(12);
        column.setLayoutParams(columnLp);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(unlocked ? 0xFFFFFFFF : 0xFF9A93B8);
        titleView.setTextSize(17);
        titleView.setTypeface(null, Typeface.BOLD);

        TextView subView = new TextView(this);
        subView.setText(unlocked ? starString(stars) : "Gesperrt");
        subView.setTextColor(unlocked ? 0xFFFFC83D : 0xFF564F72);
        subView.setTextSize(15);

        column.addView(titleView);
        column.addView(subView);
        card.addView(column);

        if (unlocked) {
            TextView action = new TextView(this);
            action.setText(R.string.play_node);
            action.setGravity(Gravity.CENTER);
            action.setBackgroundResource(R.drawable.btn_primary);
            action.setTextColor(0xFF06231A);
            action.setTypeface(null, Typeface.BOLD);
            action.setPadding(dp(20), dp(9), dp(20), dp(9));
            card.addView(action);

            View.OnClickListener play = v -> startActivity(new Intent(this, MainActivity.class));
            card.setOnClickListener(play);
            action.setOnClickListener(play);
        } else {
            card.setOnClickListener(v ->
                    Toast.makeText(this, R.string.locked_hint, Toast.LENGTH_SHORT).show());
        }
        return card;
    }

    private static String starString(int stars) {
        int s = Math.max(0, Math.min(3, stars));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            sb.append(i < s ? "★" : "☆");
        }
        return sb.toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
