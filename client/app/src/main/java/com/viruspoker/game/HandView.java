package com.viruspoker.game;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import com.viruspoker.model.Card;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 손에 쥔 것처럼 부채꼴로 펼친 손패 (하스스톤·유희왕 모바일 방식).
 * 같은 바이러스는 서로 구별이 없으므로 종류별로 한 묶음(두께 + 장수 뱃지)으로 쌓는다 — 최대 8묶음이라
 * 2인 판처럼 손패가 30장이 넘어도 읽을 수 있다. 평소에는 작은 카드가 화면 아래쪽 호를 따라 겹쳐 놓이고,
 * 고른 묶음만 똑바로 서서 크게 떠오른다. 묶음 뷰는 종류별로 재사용하므로 손패가 바뀌면 남은 묶음이
 * 새 자리로 부드럽게 움직인다.
 *
 * 카드는 (0,0)에 고정 크기로 두고 translation·rotation으로만 배치한다.
 * 회전한 카드의 모서리까지 이 뷰의 가로 폭 안에 들어오도록 간격을 계산한다 (옆 UI와 겹침 방지).
 */
public class HandView extends FrameLayout {
    private static final float CARD_W_DP = 54;
    private static final float CARD_H_DP = 76;
    private static final float MAX_STEP_DEG = 6f;      // 이웃 카드 사이 최대 기울기 차이
    private static final float MAX_SPREAD_DEG = 36f;   // 양 끝 카드 사이 최대 기울기 차이
    private static final float MAX_GAP_RATIO = 0.8f;   // 묶음이 적을 때 최대 간격 (카드 폭 대비)
    private static final float ARC_DROP_DP = 7;        // 양 끝 카드가 가운데보다 내려가는 정도
    private static final float SELECT_LIFT_DP = 40;
    private static final float SELECT_SCALE = 1.45f;
    private static final float BOTTOM_PAD_DP = 2;
    private static final long MOVE_MS = 180;

    /** 같은 종류 카드 묶음. 탭하면 그중 첫 장을 고른 것으로 본다 (같은 종류는 어느 장이든 같다). */
    private static final class Stack {
        final Virus virus;
        final List<Card> cards = new ArrayList<>();

        Stack(Virus virus) {
            this.virus = virus;
        }
    }

    private final Map<Virus, CardView> views = new EnumMap<>(Virus.class);
    private List<Stack> stacks = new ArrayList<>();
    private Integer selectedId;
    private boolean playable;
    private Consumer<Card> onTap;
    private CardView hiddenHand;

    public HandView(Context context) {
        this(context, null);
    }

    public HandView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 고른 카드는 위로 떠올라 이 뷰 밖(힌트 줄 위)까지 그려진다 — 가로는 배치 계산으로 폭 안에 둔다
        setClipChildren(false);
        setClipToPadding(false);
    }

    public void setOnCardTap(Consumer<Card> onTap) {
        this.onTap = onTap;
    }

    /** 손패를 갱신한다. cards는 보여 줄 순서대로 (왼쪽부터) — 종류별로 묶어 처음 나온 순서대로 놓는다. */
    public void setHand(List<Card> cards, Integer selectedId, boolean playable) {
        if (hiddenHand != null) { removeView(hiddenHand); hiddenHand = null; }
        Map<Virus, Stack> grouped = new LinkedHashMap<>();
        for (Card c : cards) {
            Stack st = grouped.get(c.virus);
            if (st == null) grouped.put(c.virus, st = new Stack(c.virus));
            st.cards.add(c);
        }
        this.stacks = new ArrayList<>(grouped.values());
        this.selectedId = selectedId;
        this.playable = playable;

        for (Virus v : new ArrayList<>(views.keySet())) {
            if (!grouped.containsKey(v)) removeView(views.remove(v));
        }
        for (Stack st : stacks) {
            CardView cv = views.get(st.virus);
            if (cv == null) {
                cv = new CardView(getContext());
                cv.setAlpha(0f);  // 새로 생긴 묶음은 제자리에서 나타난다
                addView(cv, new LayoutParams((int) dp(CARD_W_DP), (int) dp(CARD_H_DP)));
                views.put(st.virus, cv);
            }
            Card first = st.cards.get(0);
            cv.showFront(first);
            cv.setCount(st.cards.size());
            cv.setOnClickListener(v -> {
                if (onTap != null) onTap.accept(first);
            });
        }
        arrange(true);
    }

    /** 그 종류의 카드 묶음 뷰 (튜토리얼이 고를 카드 하나만 밝힐 때 쓴다). 없으면 null. */
    public View cardViewFor(Virus virus) {
        return views.get(virus);
    }

    /** 일반 관전은 같은 손패 영역에 내용 없는 뒷면 묶음과 공개 장수만 표시한다. */
    public void setHiddenHand(int count) {
        for (CardView card : views.values()) { card.animate().cancel(); removeView(card); }
        views.clear(); stacks.clear(); selectedId = null; playable = false;
        if (count <= 0) { if (hiddenHand != null) removeView(hiddenHand); hiddenHand = null; return; }
        if (hiddenHand == null) {
            hiddenHand = new CardView(getContext());
            LayoutParams size = new LayoutParams((int) dp(CARD_W_DP), (int) dp(CARD_H_DP),
                    android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
            size.bottomMargin = (int) dp(BOTTOM_PAD_DP);
            addView(hiddenHand, size);
        }
        hiddenHand.showBack(); hiddenHand.setCount(count); hiddenHand.setPlayable(false);
        hiddenHand.setContentDescription("비공개 손패 " + count + "장");
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = (int) (dp(CARD_H_DP) + dp(ARC_DROP_DP) + dp(BOTTOM_PAD_DP) + dp(1));
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(resolveSize(h, heightSpec), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        post(() -> arrange(false));
    }

    private boolean isSelected(Stack st) {
        if (selectedId == null) return false;
        for (Card c : st.cards) {
            if (c.id == selectedId) return true;
        }
        return false;
    }

    private void arrange(boolean animate) {
        int n = stacks.size();
        float width = getWidth();
        if (n == 0 || width == 0) return;
        float cw = dp(CARD_W_DP);
        float ch = dp(CARD_H_DP);

        float step = n > 1 ? Math.min(MAX_STEP_DEG, MAX_SPREAD_DEG / (n - 1)) : 0;
        float maxAngle = step * (n - 1) / 2f;
        // 바닥 중앙을 축으로 기울어진 카드가 가로로 차지하는 반폭 — 이만큼은 양 끝에 여유를 둔다
        double rad = Math.toRadians(maxAngle);
        float halfExtent = (float) (cw / 2 * Math.cos(rad) + ch * Math.sin(rad));
        float usable = Math.max(0, width - 2 * halfExtent);
        float gap = n > 1 ? Math.min(cw * MAX_GAP_RATIO, usable / (n - 1)) : 0;

        float baseLeft = width / 2f - cw / 2f;
        float baseTop = getHeight() - ch - dp(BOTTOM_PAD_DP) - dp(ARC_DROP_DP);
        float half = (n - 1) / 2f;

        for (int i = 0; i < n; i++) {
            Stack st = stacks.get(i);
            CardView cv = views.get(st.virus);
            float t = i - half;
            boolean selected = isSelected(st);
            float norm = half == 0 ? 0 : t / half;

            float x = baseLeft + t * gap;
            float y = baseTop + dp(ARC_DROP_DP) * norm * norm;
            float rotation = t * step;
            float scale = 1f;
            // 오른쪽 묶음이 왼쪽 묶음 위에 겹친다 (그림자 높이 = 그리는 순서)
            float z = dp(2) + i * dp(0.5f);
            if (selected) {
                y -= dp(SELECT_LIFT_DP);
                rotation = 0;
                scale = SELECT_SCALE;
                z = dp(16);
            }

            cv.setPivotX(cw / 2f);
            cv.setPivotY(ch);
            cv.setTranslationZ(z);
            cv.setCardSelected(selected);
            cv.setPlayable(playable);
            boolean fresh = cv.getAlpha() == 0f;
            if (animate && !fresh) {
                cv.animate().translationX(x).translationY(y).rotation(rotation).scaleX(scale).scaleY(scale)
                        .setDuration(MOVE_MS).setInterpolator(new DecelerateInterpolator()).start();
            } else {
                cv.setTranslationX(x);
                cv.setTranslationY(fresh && animate ? y + dp(12) : y);
                cv.setRotation(rotation);
                cv.setScaleX(scale);
                cv.setScaleY(scale);
                if (fresh && animate) {
                    cv.animate().alpha(1f).translationY(y).setDuration(MOVE_MS)
                            .setInterpolator(new DecelerateInterpolator()).start();
                } else {
                    cv.setAlpha(1f);
                }
            }
        }
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
