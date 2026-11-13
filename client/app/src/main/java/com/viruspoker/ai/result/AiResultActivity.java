package com.viruspoker.ai.result;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.viruspoker.R;
import com.viruspoker.ai.brand.AiBrandIcon;
import com.viruspoker.ai.model.UsageSummary;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.game.EventText;
import com.viruspoker.game.PixelUi;
import com.viruspoker.menu.RoomActivity;
import com.viruspoker.net.ServerConnection;
import org.json.JSONObject;

/** 판 종료 결산. 공개 성적과 본인에게 수신된 사용량을 구분한다. */
public final class AiResultActivity extends AppCompatActivity implements ServerConnection.Listener {
    private ServerConnection connection;
    private AiResultStore store;
    private LinearLayout content;
    private TextView title;
    private String expectedId;
    private int renderedRevision = -1;

    public static void open(Context context) {
        context.startActivity(new Intent(context, AiResultActivity.class));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        connection = ServerConnection.get(this);
        store = AiConnection.get(this).results;
        expectedId = savedInstanceState == null ? null : savedInstanceState.getString("result_id");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF14272D);
        root.setPadding(dp(16), dp(8), dp(16), dp(8));
        setContentView(root);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.hide(WindowInsetsCompat.Type.systemBars());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(dp(16) + cut.left, dp(8) + cut.top, dp(16) + cut.right, dp(8) + cut.bottom);
            return insets;
        });

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        title = text(getString(R.string.ai_result_title), 21, 0xFFFFD54F);
        title.setTypeface(PixelUi.bold(this));
        toolbar.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));
        Button back = new Button(this);
        back.setText(R.string.ai_result_return);
        back.setTextColor(0xFFFFFFFF);
        back.setTypeface(PixelUi.bold(this));
        PixelUi.apply(back, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        back.setOnClickListener(v -> returnToRoom());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(140), dp(46)));
        root.addView(toolbar);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    @Override protected void onStart() {
        super.onStart();
        connection.addListener(this);
        render();
    }

    @Override protected void onStop() {
        connection.removeListener(this);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("result_id", expectedId);
        super.onSaveInstanceState(state);
    }

    @Override public void onConnectionState(ServerConnection.State state) { render(); }

    @Override public void onMessage(String type, JSONObject message) {
        if ("left_room".equals(type)) { finish(); return; }
        if ("room".equals(type) && "PLAYING".equals(message.optString("state"))) {
            returnToRoom();
            return;
        }
        if ("room".equals(type) || "ai_usage".equals(type) || "welcome".equals(type)) render();
    }

    private void render() {
        if (renderedRevision == store.revision()) return;
        renderedRevision = store.revision();
        content.removeAllViews();
        AiMatchResult result = store.result();
        if (result == null || (expectedId != null && !expectedId.equals(result.id))) {
            title.setText(R.string.ai_result_title);
            content.addView(text(getString(R.string.ai_result_waiting), 15, 0xFFB0BEC5));
            return;
        }
        expectedId = result.id;
        title.setText(getString(R.string.ai_result_loss, result.loser));
        content.addView(text(EventText.lossReason(result.lossReason), 14, 0xFFB0BEC5));
        if (result.summary.items.isEmpty()) {
            content.addView(text(getString(R.string.ai_result_no_ai), 15, 0xFFECEFF1));
            return;
        }
        content.addView(text(getString(R.string.ai_result_awards), 16, 0xFFFFD54F));
        if (result.summary.awards.isEmpty()) {
            content.addView(text(getString(R.string.ai_result_no_awards), 13, 0xFFB0BEC5));
        } else {
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            LinearLayout awards = new LinearLayout(this);
            for (UsageSummary.Award award : result.summary.awards) {
                LinearLayout badge = panel(PixelUi.PanelTone.GOLD);
                badge.addView(text(award.title, 15, 0xFFFFD54F));
                badge.addView(text(award.nickname, 14, 0xFFFFFFFF));
                badge.addView(text(award.detail, 12, 0xFFB0BEC5));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(205), -2);
                size.rightMargin = dp(8);
                awards.addView(badge, size);
            }
            scroll.addView(awards);
            content.addView(scroll);
        }
        content.addView(text(getString(R.string.ai_result_records), 16, 0xFFFFFFFF));
        for (UsageSummary.SeatUsage seat : result.summary.items) addSeat(result, seat);
        String usageNote = store.usage() == null ? getString(R.string.ai_result_usage_unavailable)
                : getString(R.string.ai_result_usage_note);
        content.addView(text(usageNote, 12, 0xFFB0BEC5));
    }

    private void addSeat(AiMatchResult result, UsageSummary.SeatUsage seat) {
        AiMatchResult.Detail detail = result.detail(seat.aiId);
        LinearLayout panel = panel(PixelUi.PanelTone.BLACK);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        iconLp.rightMargin = dp(8);
        heading.addView(AiBrandIcon.view(this, detail.iconKey), iconLp);
        String identity = (seat.modelLabel == null || seat.modelLabel.trim().isEmpty())
                ? seat.nickname + " · " + seat.personaLabel
                : getString(R.string.ai_result_identity, seat.nickname, seat.modelLabel, seat.personaLabel);
        TextView name = text(identity, 15, 0xFFFFFFFF);
        heading.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(heading);
        String bluff = rate(seat.bluffSuccesses, seat.bluffAttempts, seat.bluffSuccessRatePercent());
        String challenge = rate(seat.challengeHits, seat.challengeAttempts, seat.challengeHitRatePercent());
        panel.addView(text(getString(R.string.ai_result_performance, bluff, challenge), 13, 0xFF69F0AE));
        String latency = seat.calls > 0 && seat.avgLatencyMs > 0
                ? getString(R.string.ai_result_latency, seat.avgLatencyMs / 1000.0) : getString(R.string.ai_result_no_measurement);
        panel.addView(text(getString(R.string.ai_result_calls, seat.calls, latency), 12, 0xFFB0BEC5));
        if (!detail.reason.isEmpty()) {
            panel.addView(text(getString(R.string.ai_result_thought, detail.label, detail.reason), 14, 0xFFFFD54F));
        } else {
            panel.addView(text(getString(R.string.ai_result_no_thought), 12, 0xFFB0BEC5));
        }
        UsageSummary.SeatUsage owned = store.ownedUsage(seat.aiId);
        if (owned != null) panel.addView(text(getString(R.string.ai_result_tokens,
                owned.inputTokens, owned.outputTokens, owned.totalTokens), 12, 0xFFB0BEC5));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(8);
        content.addView(panel, size);
    }

    private String rate(int hits, int attempts, int percent) {
        return attempts == 0 ? getString(R.string.ai_result_no_attempt)
                : getString(R.string.ai_result_rate, hits, attempts, percent);
    }

    private void returnToRoom() {
        startActivity(new Intent(this, RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private LinearLayout panel(PixelUi.PanelTone tone) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.setBackgroundColor(PixelUi.PANEL_FILL);
        PixelUi.apply(panel, PixelUi.panel(getResources(), tone));
        return panel;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(PixelUi.regular(this));
        view.setPadding(0, dp(3), 0, dp(3));
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
