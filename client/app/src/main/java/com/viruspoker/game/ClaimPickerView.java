package com.viruspoker.game;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.model.Card;
import com.viruspoker.model.Virus;

import java.util.Set;
import java.util.function.Consumer;

/**
 * 주장 고르기 패널 — 팝업 대신 테이블 가운데에 바이러스 8종을 카드 모양으로 한 줄 펼친다.
 * 실제로 내는(넘길 때는 확인한) 카드 종류에는 "진짜" 표시를 붙여 진실/거짓을 한눈에 고르게 한다.
 */
public class ClaimPickerView extends LinearLayout {
    private static final float CARD_W_DP = 52;
    private static final float CARD_H_DP = 72;

    private final TextView title;
    private final LinearLayout row;
    private Consumer<Virus> onChosen;
    /** 지금 펼친 종류별 칸 (튜토리얼이 고를 칸 하나만 밝힐 때 쓴다). */
    private final java.util.Map<Virus, View> options = new java.util.EnumMap<>(Virus.class);

    public ClaimPickerView(Context context) {
        this(context, null);
    }

    public ClaimPickerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(10);
        setPadding(pad, dp(8), pad, dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0B1014);  // 불투명 — 뒤의 가운데 카드·글자가 비치지 않게
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0xFF37474F);
        setBackground(bg);
        if (PixelUi.apply(this, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE))) {
            setPadding(dp(16), dp(12), dp(16), dp(14));
        }
        setElevation(dp(24));
        setClickable(true);  // 패널 뒤(좌석 등)로 터치가 새지 않게

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(context);
        title.setTextColor(0xFFFFD54F);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(PixelUi.bold(context));
        header.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView cancel = new TextView(context);
        cancel.setText("취소");
        cancel.setTextColor(0xFFB0BEC5);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cancel.setPadding(dp(14), dp(6), dp(6), dp(6));
        cancel.setOnClickListener(v -> hide());
        header.addView(cancel);
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setClipChildren(false);
        LayoutParams rowLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(6);
        addView(row, rowLp);

        setVisibility(GONE);
    }

    /**
     * @param truth 실제 카드 종류 ("진짜" 표시). 모르면 null
     */
    public void show(String titleText, Virus truth, Consumer<Virus> onChosen) {
        show(titleText, truth, null, onChosen);
    }

    /**
     * @param allowed 고를 수 있는 종류만 펼친다 (핫픽스: 내 격리소에 있는 종류). null이면 8종 전부
     */
    public void show(String titleText, Virus truth, Set<Virus> allowed, Consumer<Virus> onChosen) {
        this.onChosen = onChosen;
        title.setText(titleText);
        row.removeAllViews();
        options.clear();
        for (Virus v : Virus.values()) {
            if (allowed == null || allowed.contains(v)) {
                View slot = option(v, v == truth);
                options.put(v, slot);
                row.addView(slot);
            }
        }
        setVisibility(VISIBLE);
        setAlpha(0f);
        setScaleX(0.92f);
        setScaleY(0.92f);
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    public void hide() {
        onChosen = null;
        setVisibility(GONE);
    }

    /** 펼쳐 둔 종류의 칸. 없으면 null. */
    public View optionFor(Virus virus) {
        return options.get(virus);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    private View option(Virus virus, boolean truth) {
        FrameLayout slot = new FrameLayout(getContext());
        slot.setClipChildren(false);
        CardView card = new CardView(getContext());
        card.showFront(new Card(-1, virus));
        slot.addView(card, new FrameLayout.LayoutParams(dp(CARD_W_DP), dp(CARD_H_DP)));
        if (truth) {
            card.setPlayable(true);  // 초록 테두리
            TextView tag = new TextView(getContext());
            tag.setText("진짜");
            tag.setTextColor(0xFF0B1014);
            tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            tag.setTypeface(PixelUi.bold(getContext()));
            tag.setPadding(dp(5), dp(1), dp(5), dp(1));
            GradientDrawable tagBg = new GradientDrawable();
            tagBg.setColor(0xFF69F0AE);
            tagBg.setCornerRadius(dp(6));
            tag.setBackground(tagBg);
            tag.setElevation(dp(8));
            // 카드 아래 테두리에 걸쳐 붙인다 (칸 안에 들어오게)
            slot.addView(tag, new FrameLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        }
        card.setOnClickListener(v -> {
            Consumer<Virus> cb = onChosen;
            // 누른 카드가 살짝 튀어 오른 뒤 닫힌다 — 고른 느낌
            card.animate().translationY(-dp(8)).scaleX(1.08f).scaleY(1.08f).setDuration(90)
                    .withEndAction(() -> {
                        hide();
                        if (cb != null) cb.accept(virus);
                    }).start();
        });
        LayoutParams lp = new LayoutParams(dp(CARD_W_DP), dp(CARD_H_DP) + dp(10));
        lp.setMargins(dp(3), 0, dp(3), 0);
        slot.setLayoutParams(lp);
        return slot;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
