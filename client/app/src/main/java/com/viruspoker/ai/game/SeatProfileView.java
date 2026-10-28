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

/**
 * 사람·AI가 함께 쓰는 프로필. 말풍선은 프로필 위쪽 바깥에 겹쳐 띄워(차지하는 높이 0) 대사가 떠도
 * 좌석 크기가 변하지 않고, 좌석 박스도 작게 유지한다. 부제는 AI·대리·재접속 대기일 때만 한 줄로 보인다.
 */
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
        setMinimumWidth(dp(112));
        // 말풍선이 프로필 위로 삐져나와 그려지도록 자르지 않는다.
        setClipChildren(false);
        setClipToPadding(false);
        // 최대 두 줄의 대사/상태 말풍선. 위 여백을 음수로 줘 프로필 위쪽 바깥에 겹치고 높이는 차지하지 않는다.
        bubble = text(11, 0xFFECEFF1, false);
        bubble.setGravity(Gravity.CENTER);
        bubble.setMaxLines(2);
        bubble.setEllipsize(TextUtils.TruncateAt.END);
        bubble.setIncludeFontPadding(false);
        bubble.setPadding(dp(6), dp(6), dp(6), dp(6));
        PixelUi.apply(bubble, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE));
        bubble.setVisibility(INVISIBLE);
        bubble.setElevation(dp(16));
        LayoutParams bubbleLp = new LayoutParams(-1, dp(40));
        bubbleLp.topMargin = -dp(42);
        bubbleLp.bottomMargin = dp(2);
        addView(bubble, bubbleLp);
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
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setIncludeFontPadding(false);
        subtitle.setVisibility(GONE);
        addView(subtitle, new LayoutParams(-1, dp(14)));
    }

    public void bind(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        AiSeatInfo ai = seat == null ? null : seat.ai;
        avatar.setText(ai == null ? "●" : "AI");
        if (ai == null) avatar.setCompoundDrawablesRelative(null, null, null, null);
        else {
            avatar.setText("");
            com.viruspoker.ai.brand.AiBrandIcon.leading(avatar, ai.iconKey, 20);
        }
        avatar.setContentDescription(ai == null ? "플레이어 아바타" : "AI 참가자");
        name.setText(displayName);
        String sub = ai == null ? (seat != null && seat.bot ? "규칙 봇 대리"
                : seat != null && !seat.connected ? "재접속 대기" : "")
                : ai.modelLabel + " · " + ai.personaLabel;
        subtitle.setText(sub);
        // 일반 사람 좌석은 부제 없이 이름만 — 좌석 박스를 작게
        subtitle.setVisibility(sub.isEmpty() ? GONE : VISIBLE);
        if (sub.isEmpty()) sub = "플레이어";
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
