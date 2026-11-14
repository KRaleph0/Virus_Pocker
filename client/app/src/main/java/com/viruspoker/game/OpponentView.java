package com.viruspoker.game;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.model.GameView;
import com.viruspoker.model.SeatInfo;
import com.viruspoker.ai.game.SeatProfileView;

/** 상대 플레이어 압축 표시: 이름, 손패 수 + 익스플로잇·방화벽 표시(한 줄), 격리소 칩, 위험도. 탭하면 상세 보기 또는 대상 선택. */
public class OpponentView extends LinearLayout {
    private static final int BG_COLOR = 0xE61E2A33;
    private static final int IDLE_STROKE = 0xFF455A64;
    private static final int ACTIVE_STROKE = 0xFFFFD54F;
    private static final int HOLDING_STROKE = 0xFFFF9800;
    private static final int SELECTABLE_STROKE = 0xFF66BB6A;

    private final SeatProfileView profile;
    private final TextView info;
    private final LinearLayout chips;
    private final DangerMeter danger;
    private final GradientDrawable bg = new GradientDrawable();
    /** 픽셀 UI 좌석 테두리 (팩이 없으면 null → 단색 테두리) — 상태별로 미리 만들어 둔다. */
    private final Drawable[] pixelBg = new Drawable[4];
    private final boolean pixel;
    /** 상태 테두리 — 픽셀 패널 색만으로는 눈에 잘 안 띄어 굵게 덧그린다. */
    private final Glow glow;

    public OpponentView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(6);
        setPadding(pad, dp(4), pad, dp(4));
        setMinimumWidth(dp(112));
        // 프로필 말풍선이 좌석 위쪽 바깥으로 삐져나와 그려진다
        setClipChildren(false);
        setClipToPadding(false);
        bg.setColor(BG_COLOR);
        bg.setCornerRadius(dp(10));
        for (PixelUi.SeatTone tone : PixelUi.SeatTone.values()) {
            pixelBg[tone.ordinal()] = PixelUi.seat(getResources(), tone);
        }
        pixel = pixelBg[0] != null;
        if (pixel) {
            int p = dp(10);
            setPadding(p, dp(4), p, dp(4));
            setBackground(pixelBg[0]);
        } else {
            setBackground(bg);
        }

        glow = new Glow(this, 5, 6);

        profile = new SeatProfileView(context);
        profile.setCenterIdentity(true);
        addView(profile, new LayoutParams(dp(112), LayoutParams.WRAP_CONTENT));

        info = new TextView(context);
        info.setTextColor(0xFFB0BEC5);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        info.setIncludeFontPadding(false);
        info.setSingleLine(true);
        addView(info, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(16)));

        chips = new LinearLayout(context);
        chips.setOrientation(HORIZONTAL);
        chips.setMinimumHeight(dp(16));
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        addView(chips, lp);

        // 격리소 위험도 — 카드가 들어오면 차오른다
        danger = new DangerMeter(context);
        LayoutParams dlp = new LayoutParams(dp(96), dp(5));
        dlp.topMargin = dp(3);
        addView(danger, dlp);
    }

    /**
     * @param active     이 사람의 턴 (카드를 낼 차례)
     * @param holding    지금 이 사람이 카드를 받아 응답할 차례
     * @param selectable 내가 카드를 줄/넘길 대상으로 고를 수 있음
     */
    public void bind(String displayName, GameView.PlayerView p, boolean active, boolean holding, boolean selectable) {
        String status = holding ? " · 고민 중" : active ? " · 차례" : "";
        // 손패 수 뒤에 익스플로잇 보유(종류는 비공개)·방화벽 설치를 붙인다 — 둘 다 공개 정보
        SpannableStringBuilder sb = new SpannableStringBuilder("손패 " + p.handCount + status);
        if (p.hasExploit) tag(sb, "EX", 0xFFB388FF);
        FirewallBadge.append(getContext(), sb, p, info.getTextSize());
        info.setText(sb);
        danger.setLevel(DangerMeter.levelOf(p));
        QuarantineChips.bind(chips, p, 16);

        if (selectable) glow.show(GameColors.TARGET, true);
        else if (holding) glow.show(GameColors.HOLDING, false);
        else if (active) glow.show(GameColors.TURN, false);
        else glow.hide();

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

    public void bindProfile(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        profile.bind(displayName, seat, speech, hint, thinking);
    }

    public void stopProfileAnimation() { profile.stopAnimation(); }

    private static void tag(SpannableStringBuilder sb, String text, int color) {
        sb.append(" · ");
        int start = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
