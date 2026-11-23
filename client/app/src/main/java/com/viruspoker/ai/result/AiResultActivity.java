package com.viruspoker.ai.result;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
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
import com.viruspoker.menu.MenuUi;
import com.viruspoker.menu.RoomActivity;
import com.viruspoker.net.ServerConnection;
import java.util.List;
import org.json.JSONObject;

/** 판 종료 게임 결산. 사람과 NPC를 동등한 참가자로 표시하며, 소유자 전용 AI 사용량은 별도로 접어 제공한다. */
public final class AiResultActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final int WIN_ACCENT = 0xFF4FC3F7;
    private static final int LOSS_ACCENT = 0xFFFF5252;
    private static final int GOLD = 0xFFFFD54F;
    private static final int MINT = 0xFF69F0AE;
    private static final int VIOLET = 0xFFCE93D8;
    private static final int CORAL = 0xFFFF7043;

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
        title = text(getString(R.string.ai_result_title), 20, GOLD);
        title.setTypeface(PixelUi.bold(this));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setMinHeight(dp(42));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1);
        titleLp.rightMargin = dp(12);
        toolbar.addView(title, titleLp);
        Button back = new Button(this);
        back.setAllCaps(false);
        back.setText(R.string.ai_result_return);
        back.setTextColor(0xFFFFFFFF);
        back.setTypeface(PixelUi.bold(this));
        back.setMinWidth(dp(124));
        back.setMinHeight(dp(42));
        back.setPadding(dp(16), dp(6), dp(16), dp(6));
        PixelUi.apply(back, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        back.setOnClickListener(v -> returnToRoom());
        toolbar.addView(back, new LinearLayout.LayoutParams(-2, -2));
        root.addView(toolbar);

        scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(6), 0, dp(12));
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
            content.addView(text(getString(R.string.ai_result_waiting), 14, 0xFFB0BEC5));
            return;
        }
        if (!result.id.equals(expectedId)) {
            usageExpanded = false;
            expectedId = result.id;
        }
        title.setText(getString(R.string.ai_result_loss, result.loser));
        content.addView(text(EventText.lossReason(result.lossReason), 13, 0xFFB0BEC5));
        if (result.summary.items.isEmpty()) {
            content.addView(text(getString(R.string.ai_result_no_ai), 14, 0xFFECEFF1));
            return;
        }
        String myNick = connection.nickname();

        TextView awardsHeader = text(getString(R.string.ai_result_awards), 15, GOLD);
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
                badge.setMinimumWidth(dp(196));
                int accent = awardAccent(award.code);
                TextView awardTitle = text("★ " + award.title, 14, accent);
                awardTitle.setTypeface(PixelUi.bold(this));
                badge.addView(awardTitle);
                boolean isMeAward = myNick != null && !myNick.isEmpty() && myNick.equals(award.nickname);
                String winnerName = isMeAward ? award.nickname + " (나)" : award.nickname;
                TextView winnerTv = text(winnerName, 13, isMeAward ? WIN_ACCENT : 0xFFFFFFFF);
                winnerTv.setTypeface(PixelUi.bold(this));
                badge.addView(winnerTv);
                badge.addView(text(award.detail, 11, 0xFFB0BEC5));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
                size.rightMargin = dp(8);
                awards.addView(badge, size);
            }
            awardScroll.addView(awards);
            content.addView(awardScroll);
        }

        TextView recordsHeader = text(getString(R.string.ai_result_records), 15, 0xFFFFFFFF);
        recordsHeader.setTypeface(PixelUi.bold(this));
        recordsHeader.setPadding(0, dp(10), 0, dp(4));
        content.addView(recordsHeader);
        renderSeatCards(result, myNick);
        renderOwnerUsageSection(store.usage());
    }

    private void renderSeatCards(AiMatchResult result, String myNick) {
        List<UsageSummary.SeatUsage> items = result.summary.items;
        boolean hasExplicitLoser = false;
        for (UsageSummary.SeatUsage item : items) {
            if (item.loser) { hasExplicitLoser = true; break; }
        }
        boolean twoColumns = getResources().getConfiguration().screenWidthDp >= 560 && items.size() >= 2;
        if (!twoColumns) {
            for (UsageSummary.SeatUsage seat : items) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
                size.bottomMargin = dp(8);
                content.addView(createSeatCard(result, seat, myNick, hasExplicitLoser), size);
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
            row.addView(createSeatCard(result, items.get(i), myNick, hasExplicitLoser), leftLp);

            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i + 1 < items.size()) {
                row.addView(createSeatCard(result, items.get(i + 1), myNick, hasExplicitLoser), rightLp);
            } else {
                View spacer = new View(this);
                row.addView(spacer, rightLp);
            }
            content.addView(row, rowLp);
        }
    }

    private LinearLayout createSeatCard(
            AiMatchResult result,
            UsageSummary.SeatUsage seat,
            String myNick,
            boolean hasExplicitLoser
    ) {
        boolean isLoser = seat.loser || (!hasExplicitLoser && result.loser.equals(seat.nickname));
        boolean isMe = seat.human && myNick != null && !myNick.isEmpty() && myNick.equals(seat.nickname);

        LinearLayout card = panel(PixelUi.PanelTone.BLACK);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);

        if (seat.human) {
            TextView av = new TextView(this);
            av.setGravity(Gravity.CENTER);
            av.setTextColor(0xFF0B1014);
            av.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            PixelUi.boldText(av);
            MenuUi.avatar(av, seat.nickname, isMe, 6f);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
            iconLp.rightMargin = dp(10);
            heading.addView(av, iconLp);
        } else {
            NpcProfile profile = seat.npcProfile();
            FrameLayout frame = new FrameLayout(this);
            frame.setBackground(pillBg(withAlpha(profile.accentColor, 0x26), withAlpha(profile.accentColor, 0x99), dp(6)));
            ImageView portrait = new ImageView(this);
            portrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
            portrait.setContentDescription("NPC " + seat.nickname);
            Drawable avatar = PixelUi.pixelDrawable(getResources(), profile.portraitRes);
            if (avatar != null) portrait.setImageDrawable(avatar);
            else portrait.setImageResource(profile.portraitRes);
            frame.addView(portrait, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
            iconLp.rightMargin = dp(10);
            heading.addView(frame, iconLp);
        }

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameTv = text(seat.nickname, 15, isLoser ? 0xFFFFCDD2 : 0xFFFFFFFF);
        nameTv.setTypeface(PixelUi.bold(this));
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setPadding(0, 0, 0, 0);
        nameCol.addView(nameTv);

        String roleText;
        int roleColor;
        if (seat.human) {
            if (isMe) {
                roleText = seat.leftBot
                        ? getString(R.string.ai_result_identity, getString(R.string.ai_result_role_me), getString(R.string.ai_result_role_left_bot))
                        : getString(R.string.ai_result_role_me);
                roleColor = GOLD;
            } else if (seat.leftBot) {
                roleText = getString(R.string.ai_result_role_left_bot);
                roleColor = 0xFFFFB74D;
            } else {
                roleText = getString(R.string.ai_result_role_human);
                roleColor = WIN_ACCENT;
            }
        } else {
            NpcProfile profile = seat.npcProfile();
            String trait = seat.npcTrait == null || seat.npcTrait.trim().isEmpty() ? profile.trait : seat.npcTrait;
            roleText = "NPC · " + trait;
            roleColor = profile.accentColor;
        }
        TextView roleTv = text(roleText, 11, roleColor);
        roleTv.setMaxLines(1);
        roleTv.setEllipsize(TextUtils.TruncateAt.END);
        roleTv.setPadding(0, dp(1), 0, 0);
        nameCol.addView(roleTv);

        LinearLayout.LayoutParams nameColLp = new LinearLayout.LayoutParams(0, -2, 1f);
        nameColLp.rightMargin = dp(6);
        heading.addView(nameCol, nameColLp);

        // 승리 / 패배 배지
        TextView outcome = text(isLoser ? "패배" : "승리", 11, isLoser ? 0xFFFF8A80 : WIN_ACCENT);
        outcome.setTypeface(PixelUi.bold(this));
        outcome.setPadding(dp(8), dp(2), dp(8), dp(2));
        outcome.setBackground(pillBg(
                isLoser ? 0x44FF5252 : 0x334FC3F7,
                isLoser ? 0xAAFF5252 : 0xAA4FC3F7,
                dp(4)));
        heading.addView(outcome, new LinearLayout.LayoutParams(-2, -2));
        card.addView(heading);

        // 획득한 칭호 배지 줄 (사람·NPC 동일하게 표시, 2개씩 줄바꿈해 다관왕도 잘리지 않음)
        if (!seat.awards.isEmpty()) {
            for (int i = 0; i < seat.awards.size(); i += 2) {
                LinearLayout awardRow = new LinearLayout(this);
                awardRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams awRowLp = new LinearLayout.LayoutParams(-1, -2);
                awRowLp.topMargin = i == 0 ? dp(6) : dp(4);
                for (int j = i; j < Math.min(i + 2, seat.awards.size()); j++) {
                    UsageSummary.Award aw = seat.awards.get(j);
                    int accent = awardAccent(aw.code);
                    TextView chip = text("★ " + aw.title, 10, accent);
                    chip.setTypeface(PixelUi.bold(this));
                    chip.setPadding(dp(6), dp(2), dp(6), dp(2));
                    chip.setBackground(pillBg(withAlpha(accent, 0x26), withAlpha(accent, 0x99), dp(4)));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                    if (j > i) clp.leftMargin = dp(5);
                    awardRow.addView(chip, clp);
                }
                card.addView(awardRow, awRowLp);
            }
        }

        // 핵심 심리전·판정 통계 (사람·NPC 동일)
        String mindgame = rate(seat.mindgameSuccesses, seat.mindgameAttempts, seat.mindgameSuccessRatePercent());
        String declare = rate(seat.declareHits, seat.declareAttempts, seat.declareHitRatePercent());
        TextView perf = text(getString(R.string.ai_result_performance, mindgame, declare), 12, MINT);
        perf.setPadding(0, dp(6), 0, dp(2));
        card.addView(perf);

        // 최종 격리소·남은 손패 요약 (사람·NPC 동일)
        if (seat.quarantineCount >= 0 && seat.handCount >= 0) {
            TextView board = text(
                    getString(R.string.ai_result_board_summary, seat.quarantineCount, seat.handCount),
                    11, 0xFFB0BEC5);
            board.setPadding(0, dp(1), 0, 0);
            card.addView(board);
        }
        return card;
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
        toggle.setMinHeight(dp(44));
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

    private static int awardAccent(String code) {
        if ("SHARP_DETECTIVE".equals(code)) return WIN_ACCENT;
        if ("POKER_FACE".equals(code)) return VIOLET;
        if ("IRON_DEFENSE".equals(code)) return MINT;
        if ("FINISHER".equals(code)) return CORAL;
        return GOLD;
    }

    private static GradientDrawable pillBg(int fill, int stroke, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, radiusPx / 4), stroke);
        return d;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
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
        view.setIncludeFontPadding(false);
        view.setPadding(0, dp(3), 0, dp(3));
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
