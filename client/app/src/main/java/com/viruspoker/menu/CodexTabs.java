package com.viruspoker.menu;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.game.PixelUi;

import java.util.function.IntConsumer;

/**
 * "카드 · NPC 도감" 머리줄의 [바이러스][익스플로잇][NPC] 탭.
 * 카드 도감(CardCodexActivity)과 NPC 도감(NpcCodexActivity)이 같은 탭을 달아 한 도감처럼 보이게 한다.
 * NPC 탭은 NPC 도감 화면을 전환 애니메이션 없이 열고, 거기서 카드 탭이나 로비를 고르면 결과로 알려 준다.
 */
public final class CodexTabs extends LinearLayout {
    public static final int VIRUS = 0;
    public static final int EXPLOIT = 1;
    public static final int NPC = 2;

    /** NPC 도감 → 카드 도감 결과: 고른 카드 탭 번호. */
    public static final String EXTRA_TAB = "codex_tab";
    /** NPC 도감 → 카드 도감 결과: 로비로 나가기 (카드 도감도 함께 닫는다). */
    public static final int RESULT_LOBBY = Activity.RESULT_FIRST_USER + 1;

    private static final String[] LABELS = {"바이러스", "익스플로잇", "NPC"};
    private static final PixelUi.Tone[] TONES = {PixelUi.Tone.GOLD, PixelUi.Tone.PURPLE, PixelUi.Tone.TEAL};

    private final TextView[] tabs = new TextView[LABELS.length];

    public CodexTabs(Context context, int selected, IntConsumer onPick) {
        super(context);
        setOrientation(HORIZONTAL);
        for (int i = 0; i < LABELS.length; i++) {
            TextView t = new TextView(context);
            t.setText(LABELS[i]);
            t.setTextColor(0xFFFFFFFF);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(10), dp(5), dp(10), dp(6));
            t.setMinWidth(dp(64));
            PixelUi.boldText(t);
            final int index = i;
            t.setOnClickListener(v -> onPick.accept(index));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(4);
            addView(t, lp);
            tabs[i] = t;
        }
        select(selected);
    }

    /** 고른 탭은 제 색으로 또렷하게, 나머지는 흰 버튼을 한 톤 죽여서. */
    public void select(int selected) {
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == selected;
            PixelUi.apply(tabs[i], PixelUi.button(getResources(), on ? TONES[i] : PixelUi.Tone.WHITE));
            tabs[i].setAlpha(on ? 1f : 0.55f);
        }
    }

    /** NPC 도감에서 카드 탭을 눌렀을 때: 카드 도감으로 돌아가며 그 탭을 연다. */
    public static void returnToCards(Activity npcScreen, int tab) {
        npcScreen.setResult(Activity.RESULT_OK, new Intent().putExtra(EXTRA_TAB, tab));
        npcScreen.finish();
        npcScreen.overridePendingTransition(0, 0);
    }

    /** NPC 도감에서 로비로: 카드 도감까지 한 번에 닫는다. */
    public static void returnToLobby(Activity npcScreen) {
        npcScreen.setResult(RESULT_LOBBY);
        npcScreen.finish();
        npcScreen.overridePendingTransition(0, 0);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
