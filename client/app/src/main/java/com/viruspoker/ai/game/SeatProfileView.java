package com.viruspoker.ai.game;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.viruspoker.R;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.game.SeatLayout;
import com.viruspoker.model.SeatInfo;

/**
 * 사람·NPC가 함께 쓰는 프로필.
 * 말풍선은 캐릭터의 실제 대사({@code TALK}) 전용으로만 띄우며,
 * 테이블 명패와 통일된 {@link SpeechBubbleDrawable}과 좌석 각도별 스마트 배치({@link SpeechBubblePlacement})를
 * 적용해 초상화·이름·HUD 침범 없이 부드럽게 등장/퇴장한다.
 */
public final class SeatProfileView extends LinearLayout {
    private static final int HUMAN_SYMBOL = 0xFF4FC3F7;
    private static final int SPEECH_TEXT_COLOR = 0xFFF3F7FA;

    private final LinearLayout identity;
    private final ImageView portrait;
    private final TextView avatar;
    private final TextView name;
    private final TextView subtitle;
    private final FrameLayout bubbleLayer;
    private final TextView bubble;
    private final SpeechBubbleDrawable bubbleBg;
    private final Rect bubblePad = new Rect();
    private final float[] tailTip = new float[2];
    private final DecelerateInterpolator popInterpolator = new DecelerateInterpolator(1.6f);

    private ObjectAnimator pulse;
    private boolean thinking;
    private boolean centerIdentity;
    private int numPlayers = 6;
    private int seatAngle = -1;
    private int identityMaxWidthDp = 84;
    private int bubbleBottomClearancePx = -1;
    private static final int[] TOP_RIGHT_HUD_IDS = {R.id.btnGameSettings};
    private final Rect scratchPlate = new Rect();
    private final Rect scratchLayer = new Rect();
    private final Rect scratchTlHud = new Rect();
    private final Rect scratchTrHud = new Rect();
    private String rawBubbleText = "";
    private boolean bubbleShowing;
    private SpeechBubblePlacement.SlotSpec lastSlot =
            new SpeechBubblePlacement.SlotSpec(SpeechBubblePlacement.Side.ABOVE, 0);
    private View watchedSeatRoot;
    private View watchedSafeArea;
    private final OnLayoutChangeListener moveRelayoutListener;

    public SeatProfileView(Context context) { this(context, null); }
    public SeatProfileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setMinimumWidth(dp(112));
        setClipChildren(false);
        setClipToPadding(false);

        bubble = text(11, SPEECH_TEXT_COLOR, false);
        bubble.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        bubble.setIncludeFontPadding(false);
        bubble.setLineSpacing(dp(1.5f), 1f);
        bubbleBg = new SpeechBubbleDrawable(getResources().getDisplayMetrics().density);
        bubble.setBackground(bubbleBg);
        bubbleBg.getTextPadding(bubblePad);
        bubble.setPadding(bubblePad.left, bubblePad.top, bubblePad.right, bubblePad.bottom);
        bubble.setVisibility(INVISIBLE);
        bubble.setElevation(dp(16));

        bubbleLayer = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                setMeasuredDimension(MeasureSpec.getSize(widthSpec), 0);
                if (rawBubbleText.isEmpty()) {
                    bubble.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY));
                    return;
                }
                android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
                View safe = resolveSafeArea();
                float safeW = safe != null && safe.getWidth() > 0
                        ? safe.getWidth()
                        : Math.min(metrics.widthPixels, metrics.heightPixels * 16f / 9f);
                float safeH = safe != null && safe.getHeight() > 0
                        ? safe.getHeight()
                        : metrics.heightPixels;
                resolvePlateInSafe(safe, scratchPlate);
                resolveTopLeftHud(safe, scratchTlHud);
                resolveTopRightHud(safe, scratchTrHud);

                SpeechBubblePlacement.SlotSpec slot = SpeechBubblePlacement.chooseSlot(
                        safeW, safeH,
                        scratchPlate.left, scratchPlate.top, scratchPlate.right, scratchPlate.bottom,
                        numPlayers, seatAngle,
                        scratchTlHud.right, scratchTlHud.bottom,
                        scratchTrHud.left, scratchTrHud.bottom,
                        metrics.density);
                measureBubbleForSlot(slot, metrics);

                // ABOVE 배치 시 천장에 밀려 초상화 위를 3dp 넘게 덮는다면 여유 있는 측면으로 재측정한다.
                if (slot.side == SpeechBubblePlacement.Side.ABOVE && seatAngle >= 0 && safe != null && safe.getHeight() > 0) {
                    int bh = bubble.getMeasuredHeight();
                    float padPx = 6f * metrics.density;
                    float gapPx = 3f * metrics.density;
                    if (scratchPlate.top - gapPx - bh < padPx && (padPx + bh) > scratchPlate.top + 3f * metrics.density) {
                        float rightAvail = slot.allowDodgeRight ? ((safeW - padPx) - (scratchPlate.right + gapPx)) : 0f;
                        float leftAvail = slot.allowDodgeLeft ? ((scratchPlate.left - gapPx) - padPx) : 0f;
                        if (Math.max(rightAvail, leftAvail) >= 104f * metrics.density) {
                            SpeechBubblePlacement.Side altSide = rightAvail >= leftAvail
                                    ? SpeechBubblePlacement.Side.RIGHT : SpeechBubblePlacement.Side.LEFT;
                            int altMax = Math.round(Math.min(208f * metrics.density, Math.max(rightAvail, leftAvail)));
                            slot = new SpeechBubblePlacement.SlotSpec(
                                    altSide, Math.max(dp(104), altMax), slot.allowDodgeRight, slot.allowDodgeLeft);
                            measureBubbleForSlot(slot, metrics);
                        }
                    }
                }
                lastSlot = slot;
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                int bw = bubble.getMeasuredWidth();
                int bh = bubble.getMeasuredHeight();
                if (bw <= 0 || bh <= 0) {
                    bubble.layout(0, 0, 0, 0);
                    return;
                }
                android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
                View safe = resolveSafeArea();
                if (safe == null || safe.getWidth() <= 0 || safe.getHeight() <= 0) {
                    int x = (getWidth() - bw) / 2;
                    int anchorTop = SeatProfileView.this.getPaddingTop() - getTop();
                    int y = anchorTop - bh - dp(3);
                    bubbleBg.setTail(SpeechBubbleDrawable.Tail.BOTTOM, 0.5f);
                    bubble.layout(x, y, x + bw, y + bh);
                    return;
                }
                offsetToSafe(this, safe, scratchLayer);
                resolvePlateInSafe(safe, scratchPlate);
                resolveTopLeftHud(safe, scratchTlHud);
                resolveTopRightHud(safe, scratchTrHud);
                float myClearance = bubbleBottomClearancePx >= 0 ? bubbleBottomClearancePx : dp(4);

                SpeechBubblePlacement.Result placed = SpeechBubblePlacement.placeBubble(
                        lastSlot, bw, bh,
                        safe.getWidth(), safe.getHeight(),
                        scratchPlate.left, scratchPlate.top, scratchPlate.right, scratchPlate.bottom,
                        seatAngle, myClearance,
                        scratchTlHud.right, scratchTlHud.bottom,
                        scratchTrHud.left, scratchTrHud.bottom,
                        metrics.density);
                bubbleBg.setTail(placed.tail, placed.tailFraction);
                int lx = Math.round(placed.x) - scratchLayer.left;
                int ly = Math.round(placed.y) - scratchLayer.top;
                bubble.layout(lx, ly, lx + bw, ly + bh);

                bubbleBg.getTailTip(bw, bh, tailTip);
                bubble.setPivotX(tailTip[0]);
                bubble.setPivotY(tailTip[1]);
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

        addView(bubbleLayer, new LayoutParams(-1, 0));
        setClipChildren(false);
        setClipToPadding(false);
    }

    private void measureBubbleForSlot(SpeechBubblePlacement.SlotSpec slot, android.util.DisplayMetrics metrics) {
        bubbleBg.setTail(SpeechBubblePlacement.tailFor(slot.side), 0.5f);
        bubbleBg.getTextPadding(bubblePad);
        if (bubble.getPaddingLeft() != bubblePad.left || bubble.getPaddingTop() != bubblePad.top
                || bubble.getPaddingRight() != bubblePad.right || bubble.getPaddingBottom() != bubblePad.bottom) {
            bubble.setPadding(bubblePad.left, bubblePad.top, bubblePad.right, bubblePad.bottom);
        }
        int maxWidth = Math.max(dp(96), slot.maxWidthPx);
        float textSize = maxWidth < dp(140) ? 10f : (maxWidth < dp(164) ? 10.5f : 11f);
        if (Math.abs(bubble.getTextSize() - textSize * metrics.scaledDensity) > 0.5f) {
            bubble.setTextSize(textSize);
        }
        int contentMaxPx = Math.max(dp(44), maxWidth - bubblePad.left - bubblePad.right);
        String displayText = balanceTwoLineText(rawBubbleText, bubble.getPaint(), contentMaxPx);
        if (!displayText.contentEquals(bubble.getText())) {
            bubble.setText(displayText);
        }
        bubble.setMinimumWidth(Math.min(maxWidth, dp(64)));
        bubble.measure(MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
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

    /** 상대 좌석이면 나무 명패(plate), 내 자리이면 myProfile 자체의 safeArea 기준 사각형을 돌려준다. */
    private void resolvePlateInSafe(View safe, Rect out) {
        View plateView = (seatAngle >= 0 && getParent() instanceof View && getParent() != safe)
                ? (View) getParent() : this;
        offsetToSafe(plateView, safe, out);
        int w = plateView.getWidth() > 0 ? plateView.getWidth() : getMeasuredWidth();
        int h = plateView.getHeight() > 0 ? plateView.getHeight() : getMeasuredHeight();
        out.right = out.left + w;
        out.bottom = out.top + h;
    }

    private void offsetToSafe(View target, View safe, Rect out) {
        int left = 0, top = 0;
        if (target == null || safe == null) {
            out.set(0, 0, 0, 0);
            return;
        }
        View cur = target;
        int guard = 0;
        while (cur != safe && cur.getParent() instanceof View && guard++ < 8) {
            left += cur.getLeft() + Math.round(cur.getTranslationX());
            top += cur.getTop() + Math.round(cur.getTranslationY());
            cur = (View) cur.getParent();
        }
        out.set(left, top, left + target.getWidth(), top + target.getHeight());
    }

    private void resolveTopLeftHud(View safe, Rect out) {
        if (safe == null) {
            out.set(0, 0, 0, 0);
            return;
        }
        View status = safe.findViewById(R.id.statusText);
        if (status != null && status.getVisibility() == VISIBLE && status.getWidth() > 0) {
            out.set(status.getLeft(), status.getTop(), status.getRight(), status.getBottom());
            return;
        }
        out.set(0, 0, 0, 0);
    }

    private void resolveTopRightHud(View safe, Rect out) {
        if (safe == null) {
            out.set(0, 0, 0, 0);
            return;
        }
        int minLeft = safe.getWidth();
        int maxBottom = 0;
        boolean found = false;
        for (int id : TOP_RIGHT_HUD_IDS) {
            View v = safe.findViewById(id);
            if (v != null && v.getVisibility() == VISIBLE && v.getWidth() > 0) {
                minLeft = Math.min(minLeft, v.getLeft());
                maxBottom = Math.max(maxBottom, v.getBottom());
                found = true;
            }
        }
        if (found) out.set(minLeft, 0, safe.getWidth(), maxBottom);
        else out.set(0, 0, 0, 0);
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
        int normalized = Math.max(dp(3), clearancePx);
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

    /**
     * 좌석 프로필과 캐릭터 대사 말풍선을 갱신한다.
     * AI 생각 힌트({@code hint})는 말풍선에 섞지 않고 접근성 설명에만 반영하며,
     * 시각적 힌트 표시는 중앙 {@code hintText}와 명패 상태로 분리한다.
     */
    public void bind(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        AiSeatInfo ai = seat == null ? null : seat.ai;
        String sub;
        int accent = HUMAN_SYMBOL;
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
            accent = npc.accentColor;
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
        bubbleBg.setAccentColor(accent);
        name.setText(displayName);
        subtitle.setText(sub);
        subtitle.setVisibility(sub.isEmpty() ? GONE : VISIBLE);
        if (sub.isEmpty()) sub = "플레이어";

        String spoken = speech == null ? "" : speech.trim();
        updateSpeechBubble(spoken);

        String safeHint = hint == null ? "" : hint;
        setContentDescription(displayName + ", " + sub + (safeHint.isEmpty() ? "" : ", " + safeHint)
                + (spoken.isEmpty() ? "" : ", " + spoken));
        this.thinking = thinking;
        updateAnimation();
    }

    private void updateSpeechBubble(String spoken) {
        boolean animate = CardView.isAnimated(getContext()) && isAttachedToWindow();
        if (!spoken.isEmpty()) {
            boolean newlyShown = !bubbleShowing || !spoken.equals(rawBubbleText);
            bubbleShowing = true;
            if (newlyShown) {
                bubble.animate().cancel();
                rawBubbleText = spoken;
                bubble.setText(spoken);
                bubble.setVisibility(VISIBLE);
                bubble.setTranslationY(0f);
                bubbleLayer.requestLayout();
                requestLayout();
                if (animate) {
                    bubble.setAlpha(0f);
                    bubble.setScaleX(0.88f);
                    bubble.setScaleY(0.88f);
                    bubble.animate()
                            .alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(popInterpolator)
                            .withEndAction(null)
                            .start();
                } else {
                    bubble.setAlpha(1f);
                    bubble.setScaleX(1f);
                    bubble.setScaleY(1f);
                }
            } else if (bubble.getVisibility() != VISIBLE) {
                bubble.setVisibility(VISIBLE);
                bubble.setAlpha(1f);
                bubble.setScaleX(1f);
                bubble.setScaleY(1f);
                bubble.setTranslationY(0f);
            }
            return;
        }

        if (!bubbleShowing) {
            if (bubble.getVisibility() == VISIBLE && !animate) {
                clearBubbleImmediate();
            }
            return;
        }
        bubbleShowing = false;
        if (animate && bubble.getVisibility() == VISIBLE) {
            bubble.animate().cancel();
            bubble.animate()
                    .alpha(0f)
                    .translationY(-dp(4))
                    .setDuration(200)
                    .withEndAction(() -> {
                        if (!bubbleShowing) {
                            clearBubbleImmediate();
                        }
                    })
                    .start();
        } else {
            clearBubbleImmediate();
        }
    }

    private void clearBubbleImmediate() {
        bubble.animate().cancel();
        rawBubbleText = "";
        bubble.setText("");
        bubble.setVisibility(INVISIBLE);
        bubble.setAlpha(1f);
        bubble.setScaleX(1f);
        bubble.setScaleY(1f);
        bubble.setTranslationY(0f);
    }

    private View activeAvatarView() {
        return portrait.getVisibility() == VISIBLE ? portrait : avatar;
    }

    private void updateAnimation() {
        View target = activeAvatarView();
        if (pulse != null && pulse.getTarget() != target) stopAnimation();
        boolean run = thinking && CardView.isAnimated(getContext())
                && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        if (run && pulse == null) {
            pulse = ObjectAnimator.ofFloat(target, View.ALPHA, 1f, 0.45f, 1f);
            pulse.setDuration(1100);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
        } else if (!run) stopAnimation();
    }

    /** 관전 시점 전환으로 슬롯을 다른 참가자에게 재할당할 때 이전 대사·애니메이션 잔상을 즉시 정리한다. */
    public void resetForPerspective() {
        thinking = false;
        bubbleShowing = false;
        stopAnimation();
        clearBubbleImmediate();
    }

    public void stopAnimation() {
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (avatar != null) avatar.setAlpha(1f);
        if (portrait != null) portrait.setAlpha(1f);
        if (bubble != null && !bubbleShowing) {
            clearBubbleImmediate();
        }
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
    private int dp(float size) { return Math.max(1, Math.round(size * getResources().getDisplayMetrics().density)); }
}
