package com.viruspoker.ai.game;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.SeatInfo;

/**
 * 사람·NPC가 함께 쓰는 프로필. 말풍선은 프로필 위쪽 바깥에 겹쳐 띄워(차지하는 높이 0) 대사가 떠도
 * 좌석 크기가 변하지 않고, 좌석 박스도 작게 유지한다. 부제는 NPC 성향·대리·재접속 대기일 때만 한 줄로 보인다.
 */
public final class SeatProfileView extends LinearLayout {
    private static final int HUMAN_SYMBOL = 0xFF4FC3F7;

    private final LinearLayout identity;
    private final ImageView portrait;
    private final TextView avatar;
    private final TextView name;
    private final TextView subtitle;
    private final TextView bubble;
    private ObjectAnimator pulse;
    private boolean thinking;
    private boolean centerIdentity;
    private int numPlayers = 6;
    private int identityMaxWidthDp = 84;

    public SeatProfileView(Context context) { this(context, null); }
    public SeatProfileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setMinimumWidth(dp(112));
        // 말풍선이 프로필 위로 삐져나와 그려지도록 자르지 않는다.
        setClipChildren(false);
        setClipToPadding(false);
        // 좌석 폭보다 넓게 줄바꿈한다. 별도 측정·배치로 본문 전체를 표시하고 좌석 크기는 유지한다.
        bubble = text(11, 0xFFECEFF1, false);
        bubble.setGravity(Gravity.CENTER);
        bubble.setIncludeFontPadding(false);
        bubble.setPadding(dp(6), dp(6), dp(6), dp(6));
        PixelUi.apply(bubble, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE));
        bubble.setVisibility(INVISIBLE);
        bubble.setElevation(dp(16));
        FrameLayout bubbleLayer = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // 좌석 높이에 포함하지 않는 독립 레이어로 측정 결과가 본문 배치에 섞이지 않게 한다.
                setMeasuredDimension(MeasureSpec.getSize(widthSpec), 0);
                android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
                float tableWidth = Math.min(metrics.widthPixels, metrics.heightPixels * 16f / 9f);
                // 인원수별 상단 좌석 간격을 고려해 말풍선 최대 폭을 맞춘다.
                int width = com.viruspoker.game.SeatLayout.bubbleWidthPx(tableWidth, numPlayers, metrics.density);
                // 좁은 테이블에서도 상단 세 말풍선 사이 간격과 본문 읽기 크기를 함께 확보한다.
                float textSize = width < dp(168) ? 10f : 11f;
                if (Math.abs(bubble.getTextSize() - textSize * metrics.scaledDensity) > 0.5f) {
                    bubble.setTextSize(textSize);
                }
                bubble.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                int bw = bubble.getMeasuredWidth();
                int x = (getWidth() - bw) / 2;
                if (getParent() instanceof View && ((View) getParent()).getParent() instanceof View) {
                    View seat = (View) getParent();
                    View safe = (View) seat.getParent();
                    int pad = dp(6);
                    if (safe.getWidth() > bw + pad * 2) {
                        int seatLeft = seat.getLeft() + getLeft();
                        int minX = pad - seatLeft;
                        int maxX = safe.getWidth() - pad - seatLeft - bw;
                        x = Math.max(minX, Math.min(maxX, x));
                    }
                }
                bubble.layout(x, -bubble.getMeasuredHeight() - dp(2),
                        x + bw, -dp(2));
            }
        };
        bubbleLayer.setClipChildren(false);
        bubbleLayer.setClipToPadding(false);
        bubbleLayer.addView(bubble, new FrameLayout.LayoutParams(-2, -2));
        addView(bubbleLayer, new LayoutParams(-1, 0));

        identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setMinimumHeight(dp(24));

        portrait = new ImageView(context);
        portrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
        portrait.setVisibility(GONE);
        LayoutParams portraitLp = new LayoutParams(dp(24), dp(24));
        portraitLp.rightMargin = dp(4);
        identity.addView(portrait, portraitLp);

        avatar = text(14, HUMAN_SYMBOL, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        LayoutParams avatarLp = new LayoutParams(dp(24), dp(24));
        avatarLp.rightMargin = dp(4);
        identity.addView(avatar, avatarLp);

        name = text(13, 0xFFFFFFFF, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setMinimumHeight(dp(24));
        identity.addView(name, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        addView(identity, new LayoutParams(-1, LayoutParams.WRAP_CONTENT));
        subtitle = text(11, 0xFFB0BEC5, false);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setIncludeFontPadding(false);
        subtitle.setMinimumHeight(dp(12));
        subtitle.setVisibility(GONE);
        addView(subtitle, new LayoutParams(-1, LayoutParams.WRAP_CONTENT));
        setClipChildren(false);
        setClipToPadding(false);
    }

    /** 인원수별 말풍선 최대 폭과 이름 최대 폭을 한 번에 설정한다. */
    public void setPlayerCount(int numPlayers) {
        this.numPlayers = Math.max(2, Math.min(6, numPlayers));
        setIdentityMaxWidthDp(com.viruspoker.game.SeatLayout.specFor(this.numPlayers).nameMaxWidthDp);
        requestLayout();
    }

    /** 상단 행 좌석 수(1~3)에 맞춰 말풍선 폭 규격을 맞춘다. */
    public void setTopRowSeats(int topRowSeats) {
        this.numPlayers = topRowSeats <= 1 ? 2 : (topRowSeats == 2 ? 5 : 6);
        requestLayout();
    }

    /** 상대 좌석 카드의 이름 최대 폭(dp)을 설정한다. */
    public void setIdentityMaxWidthDp(int maxWidthDp) {
        if (this.identityMaxWidthDp == maxWidthDp) return;
        this.identityMaxWidthDp = maxWidthDp;
        if (centerIdentity) {
            name.setMaxWidth(dp(identityMaxWidthDp));
            identity.requestLayout();
        }
    }

    /** 상대 좌석 카드처럼 부제와 함께 초상화+이름 행을 가로 가운데로 맞춘다. */
    public void setCenterIdentity(boolean center) {
        if (centerIdentity == center) return;
        centerIdentity = center;
        if (center) {
            identity.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            name.setMaxWidth(dp(identityMaxWidthDp));
            name.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        } else {
            identity.setLayoutParams(new LayoutParams(-1, LayoutParams.WRAP_CONTENT));
            name.setMaxWidth(Integer.MAX_VALUE);
            name.setLayoutParams(new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
    }

    public void bind(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        AiSeatInfo ai = seat == null ? null : seat.ai;
        String sub;
        if (ai == null) {
            portrait.setVisibility(GONE);
            portrait.setImageDrawable(null);
            avatar.setVisibility(VISIBLE);
            avatar.setText("◈");
            avatar.setTextColor(HUMAN_SYMBOL);
            avatar.setCompoundDrawablesRelative(null, null, null, null);
            avatar.setContentDescription("플레이어 아바타");
            subtitle.setTextColor(0xFFB0BEC5);
            sub = seat != null && seat.bot ? "규칙 봇 대리"
                    : seat != null && !seat.connected ? "재접속 대기" : "";
        } else {
            NpcProfile npc = ai.npcProfile();
            avatar.setVisibility(GONE);
            portrait.setVisibility(VISIBLE);
            if (npc.portraitRes != 0) {
                Drawable crisp = PixelUi.pixelDrawable(getResources(), npc.portraitRes);
                if (crisp != null) portrait.setImageDrawable(crisp);
                else portrait.setImageResource(npc.portraitRes);
            } else {
                portrait.setImageDrawable(null);
            }
            portrait.setContentDescription("NPC " + npc.name);
            subtitle.setTextColor(0xFFB0BEC5);
            String trait = !ai.npcTrait.isEmpty() ? ai.npcTrait : npc.trait;
            sub = (ai.isFallback() || (seat != null && seat.bot)) ? (trait + " · 자동 대리") : trait;
        }
        name.setText(displayName);
        subtitle.setText(sub);
        subtitle.setVisibility(sub.isEmpty() ? GONE : VISIBLE);
        if (sub.isEmpty()) sub = "플레이어";
        String line = speech.isEmpty() ? hint : speech;
        if (!line.contentEquals(bubble.getText())) {
            bubble.setText(line);
            requestLayout();
        }
        bubble.setVisibility(line.isEmpty() ? INVISIBLE : VISIBLE);
        bubble.setTextColor(speech.isEmpty() ? 0xFFFFD54F : 0xFFECEFF1);
        setContentDescription(displayName + ", " + sub + (hint.isEmpty() ? "" : ", " + hint)
                + (speech.isEmpty() ? "" : ", " + speech));
        this.thinking = thinking;
        updateAnimation();
    }

    private View activeAvatarView() {
        return portrait.getVisibility() == VISIBLE ? portrait : avatar;
    }

    private void updateAnimation() {
        View target = activeAvatarView();
        if (pulse != null && pulse.getTarget() != target) stopAnimation();
        boolean run = thinking && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        if (run && pulse == null) {
            pulse = ObjectAnimator.ofFloat(target, View.ALPHA, 1f, 0.35f, 1f);
            pulse.setDuration(1100);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
        } else if (!run) stopAnimation();
    }

    public void stopAnimation() {
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (avatar != null) avatar.setAlpha(1f);
        if (portrait != null) portrait.setAlpha(1f);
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
    private int dpF(float size) { return Math.max(1, Math.round(size * getResources().getDisplayMetrics().density)); }
}
