package com.viruspoker.game;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.model.GameView;

/** 상대 플레이어 압축 표시: 이름, 손패 수 뱃지, 격리소 칩. 탭하면 상세 보기 또는 대상 선택. */
public class OpponentView extends LinearLayout {
    private static final int BG_COLOR = 0xE61E2A33;
    private static final int IDLE_STROKE = 0xFF455A64;
    private static final int ACTIVE_STROKE = 0xFFFFD54F;
    private static final int HOLDING_STROKE = 0xFFFF9800;
    private static final int SELECTABLE_STROKE = 0xFF66BB6A;

    private final TextView name;
    private final TextView info;
    private final LinearLayout chips;
    private final GradientDrawable bg = new GradientDrawable();
    /** 픽셀 UI 좌석 테두리 (팩이 없으면 null → 단색 테두리) — 상태별로 미리 만들어 둔다. */
    private final Drawable[] pixelBg = new Drawable[4];
    private final boolean pixel;

    public OpponentView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(6);
        setPadding(pad, pad, pad, pad);
        setMinimumWidth(dp(110));
        bg.setColor(BG_COLOR);
        bg.setCornerRadius(dp(10));
        for (PixelUi.SeatTone tone : PixelUi.SeatTone.values()) {
            pixelBg[tone.ordinal()] = PixelUi.seat(getResources(), tone);
        }
        pixel = pixelBg[0] != null;
        if (pixel) {
            int p = dp(10);
            setPadding(p, dp(8), p, dp(8));
            setBackground(pixelBg[0]);
        } else {
            setBackground(bg);
        }

        name = new TextView(context);
        name.setTextColor(0xFFFFFFFF);
        name.setTypeface(PixelUi.bold(context));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        addView(name);

        info = new TextView(context);
        info.setTextColor(0xFFB0BEC5);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        addView(info);

        chips = new LinearLayout(context);
        chips.setOrientation(HORIZONTAL);
        chips.setMinimumHeight(dp(16));
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        addView(chips, lp);
    }

    /**
     * @param active     이 사람의 턴 (카드를 낼 차례)
     * @param holding    지금 이 사람이 카드를 받아 응답할 차례
     * @param selectable 내가 카드를 줄/넘길 대상으로 고를 수 있음
     */
    public void bind(String displayName, GameView.PlayerView p, boolean active, boolean holding, boolean selectable) {
        name.setText(displayName);
        String status = holding ? " · 고민 중" : active ? " · 차례" : "";
        info.setText("손패 " + p.handCount + status);
        QuarantineChips.bind(chips, p, 16);

        if (pixel) {
            PixelUi.SeatTone tone = selectable ? PixelUi.SeatTone.TARGET : holding ? PixelUi.SeatTone.HOLDING
                    : active ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.NORMAL;
            setBackground(pixelBg[tone.ordinal()]);
        } else if (selectable) {
            bg.setStroke(dp(3), SELECTABLE_STROKE);
        } else if (holding) {
            bg.setStroke(dp(2), HOLDING_STROKE);
        } else if (active) {
            bg.setStroke(dp(2), ACTIVE_STROKE);
        } else {
            bg.setStroke(dp(1), IDLE_STROKE);
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
