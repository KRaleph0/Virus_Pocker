package com.viruspoker.ai.game;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.viruspoker.R;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.PixelFrame;
import com.viruspoker.game.PixelUi;
import com.viruspoker.game.SeatLayout;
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
    private final FrameLayout bubbleLayer;
    private final TextView bubble;
    private final boolean hasPixelBubbleBg;
    private ObjectAnimator pulse;
    private boolean thinking;
    private boolean centerIdentity;
    private int numPlayers = 6;
    private int seatAngle = -1;
    private int identityMaxWidthDp = 84;
    private int bubbleBottomClearancePx = -1;
    private int lastFrameScale = -1;
    private String rawBubbleText = "";
    private View watchedSeatRoot;
    private View watchedSafeArea;
    private final OnLayoutChangeListener moveRelayoutListener;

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
        hasPixelBubbleBg = PixelUi.apply(bubble, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE));
        syncBubbleFrameStyle();
        bubble.setVisibility(INVISIBLE);
        bubble.setElevation(dp(16));
        bubbleLayer = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // 좌석 높이에 포함하지 않는 독립 레이어로 측정 결과가 본문 배치에 섞이지 않게 한다.
                setMeasuredDimension(MeasureSpec.getSize(widthSpec), 0);
                syncBubbleFrameStyle();
                android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
                View safe = resolveSafeArea();
                float tableWidth = safe != null && safe.getWidth() > 0
                        ? safe.getWidth()
                        : Math.min(metrics.widthPixels, metrics.heightPixels * 16f / 9f);
                View centerPanel = safe != null ? safe.findViewById(R.id.centerPanel) : null;
                float centerPanelW = centerPanel != null && centerPanel.getVisibility() == VISIBLE
                        ? centerPanel.getWidth() : 0f;
                View seatRoot = resolveSeatRoot(safe);
                float seatOuterW = seatRoot != null && seatRoot != SeatProfileView.this && seatRoot.getWidth() > 0
                        ? seatRoot.getWidth() : getWidth();
                // 인원수·좌석 각도·중앙 패널 폭에 맞춰 좌우 잘림과 인접 말풍선 겹침을 함께 막는 최대 폭을 구한다.
                int maxWidth = SeatLayout.bubbleMaxWidthPx(
                        tableWidth, numPlayers, seatAngle, centerPanelW, seatOuterW, metrics.density);
                int minCornerSpan = hasPixelBubbleBg ? Math.max(1, lastFrameScale) * 26 : 0;
                bubble.setMinimumWidth(Math.min(maxWidth, Math.max(dp(80), minCornerSpan)));
                float textSize = maxWidth < dp(156) ? 9.5f : (maxWidth < dp(168) ? 10f : 11f);
                if (Math.abs(bubble.getTextSize() - textSize * metrics.scaledDensity) > 0.5f) {
                    bubble.setTextSize(textSize);
                }
                int contentMaxPx = Math.max(dp(40), maxWidth - bubble.getPaddingLeft() - bubble.getPaddingRight());
                String displayText = balanceTwoLineText(rawBubbleText, bubble.getPaint(), contentMaxPx);
                if (!displayText.contentEquals(bubble.getText())) {
                    bubble.setText(displayText);
                }
                bubble.measure(MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                int bw = bubble.getMeasuredWidth();
                int bh = bubble.getMeasuredHeight();
                int x = (getWidth() - bw) / 2;
                int clearance = bubbleBottomClearancePx >= 0 ? bubbleBottomClearancePx : dp(2);
                // bubbleLayer는 그리기 순서를 위해 마지막 자식이므로, 프로필 윗선 기준으로 y를 보정한다.
                int anchorTop = SeatProfileView.this.getPaddingTop() - getTop();
                int y = anchorTop - bh - clearance;
                View safe = resolveSafeArea();
                if (safe != null && safe.getWidth() > 0) {
                    int offsetLeft = 0;
                    int offsetTop = 0;
                    View cur = this;
                    int guard = 0;
                    while (cur != safe && cur.getParent() instanceof View && guard++ < 8) {
                        offsetLeft += cur.getLeft() + Math.round(cur.getTranslationX());
                        offsetTop += cur.getTop() + Math.round(cur.getTranslationY());
                        cur = (View) cur.getParent();
                    }
                    int pad = dp(6);
                    int minSafeX = pad - offsetLeft;
                    int maxSafeX = safe.getWidth() - pad - offsetLeft - bw;
                    if (safe.getWidth() > bw + pad * 2) {
                        x = Math.max(minSafeX, Math.min(maxSafeX, x));
                    } else {
                        x = (safe.getWidth() - bw) / 2 - offsetLeft;
                    }
                    int minY = dp(2) - offsetTop;
                    int maxY = safe.getHeight() - dp(2) - offsetTop - bh;
                    if (safe.getHeight() > bh + dp(4)) {
                        y = Math.max(minY, Math.min(maxY, y));
                    }
                    // 상단 우측 좌석(45°) 말풍선이 대사 버튼 영역까지 닿으면 중앙 말풍선을 침범하지 않는 범위에서 왼쪽으로 피한다.
                    if (y + offsetTop < dp(44) && seatAngle == 45) {
                        View btnTalk = safe.findViewById(R.id.btnTalk);
                        if (btnTalk != null && btnTalk.getVisibility() == VISIBLE && btnTalk.getLeft() > 0) {
                            int centerReserve = numPlayers == 6
                                    ? SeatLayout.bubbleMaxWidthPx(safe.getWidth(), numPlayers, 0,
                                            0f, 0f, getResources().getDisplayMetrics().density) / 2 + dp(4)
                                    : dp(4);
                            int minKeepX = Math.max(minSafeX, safe.getWidth() / 2 + centerReserve - offsetLeft);
                            int maxTalkX = btnTalk.getLeft() - dp(4) - offsetLeft - bw;
                            if (maxTalkX >= minKeepX) {
                                x = Math.min(x, maxTalkX);
                            }
                        }
                    }
                    // 위 공간 부족으로 말풍선이 자신의 초상화·이름 위까지 내려왔다면, 양옆이 빈 좌석(2·4인 0°)은 옆으로 피한다.
                    int intrudePx = (y + bh) - SeatProfileView.this.getPaddingTop();
                    if (intrudePx > dp(4) && seatAngle == 0 && (numPlayers == 2 || numPlayers == 4)) {
                        View seatRoot = resolveSeatRoot(safe);
                        int seatLeftInSafe = seatRoot != null
                                ? seatRoot.getLeft() + Math.round(seatRoot.getTranslationX()) : offsetLeft;
                        int seatRightInSafe = seatRoot != null
                                ? seatLeftInSafe + seatRoot.getWidth() : offsetLeft + getWidth();
                        int rightInSafe = seatRightInSafe + dp(6);
                        int leftInSafe = seatLeftInSafe - dp(6) - bw;
                        View btnTalk = safe.findViewById(R.id.btnTalk);
                        int rightLimit = (btnTalk != null && btnTalk.getVisibility() == VISIBLE && btnTalk.getLeft() > 0)
                                ? btnTalk.getLeft() - dp(4) : safe.getWidth() - pad;
                        int sideY = Math.max(minY, Math.min(maxY, anchorTop + dp(2)));
                        if (rightInSafe + bw <= rightLimit) {
                            x = rightInSafe - offsetLeft;
                            y = sideY;
                        } else if (leftInSafe >= pad) {
                            x = leftInSafe - offsetLeft;
                            y = sideY;
                        }
                    }
                }
                bubble.layout(x, y, x + bw, y + bh);
            }
        };
        bubbleLayer.setClipChildren(false);
        bubbleLayer.setClipToPadding(false);
        bubbleLayer.setElevation(dp(16));
        bubbleLayer.addView(bubble, new FrameLayout.LayoutParams(-2, -2));
        moveRelayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            if ((l != ol || t != ot || r != or || b != ob) && bubble.getVisibility() == VISIBLE) {
                postBubbleRelayout();
            }
        };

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
        // 말풍선 레이어를 가장 나중에 추가해 y 보정으로 좁혀져도 초상·이름에 가리지 않게 한다.
        addView(bubbleLayer, new LayoutParams(-1, 0));
        setClipChildren(false);
        setClipToPadding(false);
    }

    private final Runnable relayoutBubbleTask = new Runnable() {
        @Override public void run() {
            if (isAttachedToWindow()) {
                bubbleLayer.requestLayout();
            }
        }
    };

    private void postBubbleRelayout() {
        bubbleLayer.removeCallbacks(relayoutBubbleTask);
        bubbleLayer.post(relayoutBubbleTask);
    }

    private void syncBubbleFrameStyle() {
        if (hasPixelBubbleBg) {
            int scale = PixelFrame.scaleFor(getResources());
            if (scale != lastFrameScale) {
                lastFrameScale = scale;
                // pixel_panel_digital_blue.png 테두리(상하 브래킷 6px, 좌우 5px)와 글자가 겹쳐 잘리지 않게 여백 확보
                int hPad = Math.max(dp(11), scale * 9 + dp(4));
                int vPad = Math.max(dp(8), scale * 8 + dp(3));
                bubble.setPadding(hPad, vPad, hPad, vPad);
                bubble.setLineSpacing(dp(1), 1f);
            }
        } else if (lastFrameScale != 0) {
            lastFrameScale = 0;
            bubble.setPadding(dp(8), dp(6), dp(8), dp(6));
            bubble.setLineSpacing(dp(1), 1f);
        }
    }

    private View resolveSafeArea() {
        View cur = this;
        for (int i = 0; i < 8 && cur.getParent() instanceof View; i++) {
            View parent = (View) cur.getParent();
            if (parent.getId() == R.id.safeArea) return parent;
            if (parent.getId() == android.R.id.content) return cur;
            cur = parent;
        }
        return cur != this ? cur : null;
    }

    private View resolveSeatRoot(View safe) {
        if (safe == null) return null;
        View cur = this;
        for (int i = 0; i < 8 && cur.getParent() instanceof View; i++) {
            View parent = (View) cur.getParent();
            if (parent == safe) return cur;
            cur = parent;
        }
        return null;
    }

    private void attachMoveListeners() {
        detachMoveListeners();
        View safe = resolveSafeArea();
        View seatRoot = resolveSeatRoot(safe);
        if (seatRoot != null) {
            watchedSeatRoot = seatRoot;
            seatRoot.addOnLayoutChangeListener(moveRelayoutListener);
        }
        if (safe != null && safe != seatRoot) {
            watchedSafeArea = safe;
            safe.addOnLayoutChangeListener(moveRelayoutListener);
        }
    }

    private void detachMoveListeners() {
        bubbleLayer.removeCallbacks(relayoutBubbleTask);
        if (watchedSeatRoot != null) {
            watchedSeatRoot.removeOnLayoutChangeListener(moveRelayoutListener);
            watchedSeatRoot = null;
        }
        if (watchedSafeArea != null) {
            watchedSafeArea.removeOnLayoutChangeListener(moveRelayoutListener);
            watchedSafeArea = null;
        }
    }

    /** 인원수별 말풍선 최대 폭과 이름 최대 폭을 한 번에 설정한다. */
    public void setPlayerCount(int numPlayers) {
        this.numPlayers = Math.max(2, Math.min(6, numPlayers));
        setIdentityMaxWidthDp(SeatLayout.specFor(this.numPlayers).nameMaxWidthDp);
        bubbleLayer.requestLayout();
        requestLayout();
    }

    /** 좌석의 테이블 배치 각도(0/45/90/270/315, 내 프로필 -1)를 설정한다. */
    public void setSeatAngle(int seatAngle) {
        if (this.seatAngle == seatAngle) return;
        this.seatAngle = seatAngle;
        bubbleLayer.requestLayout();
        requestLayout();
    }

    /** 프로필 윗선으로부터 말풍선 하단까지 비워 둘 간격(px)을 설정한다. */
    public void setBubbleBottomClearancePx(int clearancePx) {
        int normalized = Math.max(dp(2), clearancePx);
        if (this.bubbleBottomClearancePx == normalized) return;
        this.bubbleBottomClearancePx = normalized;
        if (bubble.getVisibility() == VISIBLE) {
            bubbleLayer.requestLayout();
        }
    }

    /** 상단 행 좌석 수(1~3)에 맞춰 말풍선 폭 규격을 맞춘다. */
    public void setTopRowSeats(int topRowSeats) {
        this.numPlayers = topRowSeats <= 1 ? 2 : (topRowSeats == 2 ? 5 : 6);
        bubbleLayer.requestLayout();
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
        int nextVis = line.isEmpty() ? INVISIBLE : VISIBLE;
        boolean visChanged = bubble.getVisibility() != nextVis;
        if (!line.equals(rawBubbleText) || visChanged) {
            rawBubbleText = line;
            bubble.setText(line);
            bubble.setVisibility(nextVis);
            bubbleLayer.requestLayout();
            requestLayout();
        } else {
            bubble.setVisibility(nextVis);
        }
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
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attachMoveListeners(); updateAnimation(); }
    @Override protected void onDetachedFromWindow() { detachMoveListeners(); stopAnimation(); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (avatar != null) updateAnimation();
    }
    /** 1줄을 초과하는 말풍선은 한국어 어절(공백) 기준으로 균형 잡힌 2줄로 나눠 단어 중간 끊김을 막는다. */
    private static String balanceTwoLineText(String text, Paint paint, float maxContentWidthPx) {
        if (text == null || text.isEmpty() || text.indexOf('\n') >= 0) return text == null ? "" : text;
        if (paint.measureText(text) <= maxContentWidthPx) return text;
        int bestIdx = -1;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 1; i < text.length() - 1; i++) {
            if (text.charAt(i) != ' ') continue;
            float leftW = paint.measureText(text, 0, i);
            float rightW = paint.measureText(text, i + 1, text.length());
            if (leftW <= maxContentWidthPx && rightW <= maxContentWidthPx) {
                float diff = Math.abs(leftW - rightW);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
        }
        if (bestIdx > 0) {
            return text.substring(0, bestIdx) + "\n" + text.substring(bestIdx + 1);
        }
        return text;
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
