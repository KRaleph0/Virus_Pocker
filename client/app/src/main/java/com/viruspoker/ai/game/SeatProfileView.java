package com.viruspoker.ai.game;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.SeatInfo;

/** 사람·AI가 함께 쓰는 프로필. 말풍선 자리를 유지하여 이벤트 때 좌석이 흔들리지 않는다. */
public final class SeatProfileView extends LinearLayout {
    private final TextView avatar;
    private final TextView name;
    private final TextView subtitle;
    private final TextView bubble;
    private ObjectAnimator pulse;
    private boolean thinking;

    public SeatProfileView(Context context) { this(context, null); }
    public SeatProfileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setMinimumWidth(dp(132));
        // 최대 두 줄의 대사/상태 말풍선은 항상 같은 높이를 차지한다.
        bubble = text(11, 0xFFECEFF1, false);
        bubble.setGravity(Gravity.CENTER);
        bubble.setMaxLines(2);
        bubble.setEllipsize(TextUtils.TruncateAt.END);
        bubble.setIncludeFontPadding(false);
        bubble.setPadding(dp(6), dp(6), dp(6), dp(6));
        PixelUi.apply(bubble, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE));
        bubble.setVisibility(INVISIBLE);
        addView(bubble, new LayoutParams(-1, dp(40)));
        LinearLayout identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        avatar = text(11, 0xFFFFD54F, true);
        avatar.setGravity(Gravity.CENTER);
        identity.addView(avatar, new LayoutParams(dp(24), dp(22)));
        name = text(13, 0xFFFFFFFF, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        identity.addView(name, new LayoutParams(0, dp(22), 1));
        addView(identity, new LayoutParams(-1, dp(22)));
        subtitle = text(11, 0xFFB0BEC5, false);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setIncludeFontPadding(false);
        addView(subtitle, new LayoutParams(-1, dp(24)));
    }

    public void bind(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        AiSeatInfo ai = seat == null ? null : seat.ai;
        avatar.setText(ai == null ? "●" : "AI");
        avatar.setContentDescription(ai == null ? "플레이어 아바타" : "AI 참가자");
        name.setText(displayName);
        String sub = ai == null ? (seat != null && seat.bot ? "플레이어 · 규칙 봇 대리"
                : seat != null && !seat.connected ? "플레이어 · 재접속 대기" : "플레이어")
                : ai.modelLabel + " · " + ai.personaLabel;
        subtitle.setText(sub);
        String line = speech.isEmpty() ? hint : speech;
        bubble.setText(line);
        bubble.setVisibility(line.isEmpty() ? INVISIBLE : VISIBLE);
        bubble.setTextColor(speech.isEmpty() ? 0xFFFFD54F : 0xFFECEFF1);
        setContentDescription(displayName + ", " + sub + (hint.isEmpty() ? "" : ", " + hint)
                + (speech.isEmpty() ? "" : ", " + speech));
        this.thinking = thinking;
        updateAnimation();
    }

    private void updateAnimation() {
        boolean run = thinking && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        if (run && pulse == null) {
            pulse = ObjectAnimator.ofFloat(avatar, View.ALPHA, 1f, 0.35f, 1f);
            pulse.setDuration(1100);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
        } else if (!run) stopAnimation();
    }

    public void stopAnimation() {
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (avatar != null) avatar.setAlpha(1f);
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); updateAnimation(); }
    @Override protected void onDetachedFromWindow() { stopAnimation(); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (avatar != null) updateAnimation();
    }
    private TextView text(int size, int color, boolean bold) {
        TextView text = new TextView(getContext());
        text.setTextSize(size); text.setTextColor(color);
        text.setTypeface(bold ? PixelUi.bold(getContext()) : PixelUi.regular(getContext()));
        return text;
    }
    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
}
