package com.viruspoker.ai.codex;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.viruspoker.R;
import com.viruspoker.game.PixelUi;
import com.viruspoker.menu.CodexTabs;
import com.viruspoker.menu.MenuUi;

/**
 * 고정 6인 NPC 도감 단독 진입 래퍼.
 * 본문은 {@link NpcCodexPanel}을 공유해 {@link com.viruspoker.menu.CardCodexActivity}의 [NPC] 탭과
 * 완전히 동일한 화면과 동작을 유지한다.
 */
public final class NpcCodexActivity extends AppCompatActivity {
    public static final String EXTRA_NPC_ID = "npc_id";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_npc_codex);
        MenuUi.fullscreen(this);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                CodexTabs.returnToLobby(NpcCodexActivity.this);
            }
        });

        LinearLayout safeArea = findViewById(R.id.safeArea);
        safeArea.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        NpcCodexPanel panel = new NpcCodexPanel(this);
        String initialId = getIntent() != null ? getIntent().getStringExtra(EXTRA_NPC_ID) : null;
        if (initialId != null) panel.selectNpc(initialId);
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        panelLp.topMargin = dp(6);
        safeArea.addView(panel, panelLp);
    }

    @Override
    protected void onResume() {
        super.onResume();
        MenuUi.fullscreen(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MenuUi.fullscreen(this);
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(32));

        TextView backBtn = new TextView(this);
        backBtn.setText("◀ 로비");
        backBtn.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        backBtn.setPadding(dp(6), dp(4), dp(8), dp(4));
        TypedValue ripple = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            backBtn.setBackgroundResource(ripple.resourceId);
        }
        backBtn.setClickable(true);
        backBtn.setFocusable(true);
        backBtn.setOnClickListener(v -> CodexTabs.returnToLobby(this));
        header.addView(backBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titleView = new TextView(this);
        titleView.setText(R.string.main_menu_card_codex);
        titleView.setTextColor(ContextCompat.getColor(this, R.color.text));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setGravity(Gravity.CENTER);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setIncludeFontPadding(false);
        PixelUi.boldText(titleView);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(6);
        titleLp.rightMargin = dp(6);
        header.addView(titleView, titleLp);

        header.addView(new CodexTabs(this, CodexTabs.NPC, tab -> {
            if (tab != CodexTabs.NPC) CodexTabs.returnToCards(this, tab);
        }), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return header;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
