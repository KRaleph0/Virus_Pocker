package com.viruspoker.ai.result;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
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
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.ai.model.UsageSummary;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.game.EventText;
import com.viruspoker.game.PixelUi;
import com.viruspoker.menu.RoomActivity;
import com.viruspoker.net.ServerConnection;
import java.util.List;
import org.json.JSONObject;

/** 판 종료 NPC 대국 결산. 공개 NPC 기록과 소유자 전용 AI 사용량을 구분해 표시한다. */
public final class AiResultActivity extends AppCompatActivity implements ServerConnection.Listener {
    private ServerConnection connection;
    private AiResultStore store;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView title;
    private String expectedId;
    private boolean usageExpanded;
    private int renderedRevision = -1;

    public static void open(Context context) {
        context.startActivity(new Intent(context, AiResultActivity.class));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        connection = ServerConnection.get(this);
        store = AiConnection.get(this).results;
        expectedId = savedInstanceState == null ? null : savedInstanceState.getString("result_id");
        usageExpanded = savedInstanceState != null && savedInstanceState.getBoolean("usage_expanded", false);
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
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setMinHeight(dp(46));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1);
        titleLp.rightMargin = dp(12);
        toolbar.addView(title, titleLp);
        Button back = new Button(this);
        back.setAllCaps(false);
        back.setText(R.string.ai_result_return);
        back.setTextColor(0xFFFFFFFF);
        back.setTypeface(PixelUi.bold(this));
        back.setMinWidth(dp(132));
        back.setMinHeight(dp(46));
        back.setPadding(dp(16), dp(8), dp(16), dp(8));
        PixelUi.apply(back, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        back.setOnClickListener(v -> returnToRoom());
        toolbar.addView(back, new LinearLayout.LayoutParams(-2, -2));
        root.addView(toolbar);

        scroll = new ScrollView(this);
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
        state.putBoolean("usage_expanded", usageExpanded);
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
        if (!result.id.equals(expectedId)) {
            usageExpanded = false;
            expectedId = result.id;
        }
        title.setText(getString(R.string.ai_result_loss, result.loser));
        content.addView(text(EventText.lossReason(result.lossReason), 14, 0xFFB0BEC5));
        if (result.summary.items.isEmpty()) {
            content.addView(text(getString(R.string.ai_result_no_ai), 15, 0xFFECEFF1));
            return;
        }
        TextView awardsHeader = text(getString(R.string.ai_result_awards), 16, 0xFFFFD54F);
        awardsHeader.setTypeface(PixelUi.bold(this));
        awardsHeader.setPadding(0, dp(8), 0, dp(4));
        content.addView(awardsHeader);
        if (result.summary.awards.isEmpty()) {
            content.addView(text(getString(R.string.ai_result_no_awards), 13, 0xFFB0BEC5));
        } else {
            HorizontalScrollView awardScroll = new HorizontalScrollView(this);
            awardScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout awards = new LinearLayout(this);
            for (UsageSummary.Award award : result.summary.awards) {
                LinearLayout badge = panel(PixelUi.PanelTone.GOLD);
                badge.setMinimumWidth(dp(205));
                TextView awardTitle = text(award.title, 15, 0xFFFFD54F);
                awardTitle.setTypeface(PixelUi.bold(this));
                badge.addView(awardTitle);
                badge.addView(text(award.nickname, 14, 0xFFFFFFFF));
                badge.addView(text(award.detail, 12, 0xFFB0BEC5));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
                size.rightMargin = dp(8);
                awards.addView(badge, size);
            }
            awardScroll.addView(awards);
            content.addView(awardScroll);
        }
        TextView recordsHeader = text(getString(R.string.ai_result_records), 16, 0xFFFFFFFF);
        recordsHeader.setTypeface(PixelUi.bold(this));
        recordsHeader.setPadding(0, dp(8), 0, dp(4));
        content.addView(recordsHeader);
        renderSeatCards(result);
        renderOwnerUsageSection(store.usage());
    }

    private void renderSeatCards(AiMatchResult result) {
        List<UsageSummary.SeatUsage> items = result.summary.items;
        boolean twoColumns = getResources().getConfiguration().screenWidthDp >= 560 && items.size() >= 2;
        if (!twoColumns) {
            for (UsageSummary.SeatUsage seat : items) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
                size.bottomMargin = dp(8);
                content.addView(createSeatCard(result, seat), size);
            }
            return;
        }
        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(8);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -1, 1f);
            leftLp.rightMargin = dp(8);
            row.addView(createSeatCard(result, items.get(i)), leftLp);

            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i + 1 < items.size()) {
                row.addView(createSeatCard(result, items.get(i + 1)), rightLp);
            } else {
                View spacer = new View(this);
                row.addView(spacer, rightLp);
            }
            content.addView(row, rowLp);
        }
    }

    private LinearLayout createSeatCard(AiMatchResult result, UsageSummary.SeatUsage seat) {
        AiMatchResult.Detail detail = result.detail(seat.aiId);
        NpcProfile profile = seat.npcProfile();
        String trait = seat.npcTrait == null || seat.npcTrait.trim().isEmpty() ? profile.trait : seat.npcTrait;

        LinearLayout panel = panel(PixelUi.PanelTone.BLACK);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        ImageView portrait = new ImageView(this);
        portrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
        portrait.setContentDescription("NPC " + seat.nickname);
        Drawable avatar = PixelUi.pixelDrawable(getResources(), profile.portraitRes);
        if (avatar != null) {
            portrait.setImageDrawable(avatar);
        } else {
            portrait.setImageResource(profile.portraitRes);
        }
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        iconLp.rightMargin = dp(10);
        heading.addView(portrait, iconLp);

        TextView name = text(getString(R.string.ai_result_identity, seat.nickname, trait), 15, 0xFFFFFFFF);
        name.setTypeface(PixelUi.bold(this));
        heading.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(heading);

        String bluff = rate(seat.bluffSuccesses, seat.bluffAttempts, seat.bluffSuccessRatePercent());
        String challenge = rate(seat.challengeHits, seat.challengeAttempts, seat.challengeHitRatePercent());
        panel.addView(text(getString(R.string.ai_result_performance, bluff, challenge), 13, 0xFF69F0AE));
        if (!detail.reason.isEmpty()) {
            panel.addView(text(getString(R.string.ai_result_thought, detail.label, detail.reason), 13, 0xFFFFD54F));
        } else {
            panel.addView(text(getString(R.string.ai_result_no_thought), 12, 0xFFB0BEC5));
        }
        return panel;
    }

    private void renderOwnerUsageSection(UsageSummary usage) {
        if (usage == null || usage.items.isEmpty()) return;

        Button toggle = new Button(this);
        toggle.setAllCaps(false);
        toggle.setText(usageExpanded ? R.string.ai_result_owner_usage_hide : R.string.ai_result_owner_usage_show);
        toggle.setTextSize(13);
        toggle.setTextColor(0xFFCFD8DC);
        toggle.setTypeface(PixelUi.regular(this));
        toggle.setGravity(Gravity.CENTER);
        toggle.setMinHeight(dp(46));
        toggle.setPadding(dp(14), dp(8), dp(14), dp(8));
        PixelUi.apply(toggle, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(-1, -2);
        toggleLp.topMargin = dp(6);
        content.addView(toggle, toggleLp);

        LinearLayout details = panel(PixelUi.PanelTone.BLACK);
        details.setVisibility(usageExpanded ? View.VISIBLE : View.GONE);
        for (UsageSummary.SeatUsage owned : usage.items) {
            String latency = owned.calls > 0 && owned.avgLatencyMs > 0
                    ? getString(R.string.ai_result_latency, owned.avgLatencyMs / 1000.0)
                    : getString(R.string.ai_result_no_measurement);
            String model = owned.modelLabel == null || owned.modelLabel.trim().isEmpty() ? "-" : owned.modelLabel;
            details.addView(text(getString(
                    R.string.ai_result_owner_usage_item,
                    owned.nickname,
                    model,
                    owned.calls,
                    latency,
                    owned.inputTokens,
                    owned.outputTokens,
                    owned.totalTokens
            ), 12, 0xFFCFD8DC));
        }
        details.addView(text(getString(R.string.ai_result_usage_note), 11, 0xFF90A4AE));
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-1, -2);
        detailLp.topMargin = dp(6);
        content.addView(details, detailLp);

        toggle.setOnClickListener(v -> {
            usageExpanded = !usageExpanded;
            details.setVisibility(usageExpanded ? View.VISIBLE : View.GONE);
            toggle.setText(usageExpanded ? R.string.ai_result_owner_usage_hide : R.string.ai_result_owner_usage_show);
            if (usageExpanded && scroll != null) {
                scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
            }
        });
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
