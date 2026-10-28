package com.viruspoker.game;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

/**
 * 격리소 위험도 막대. 패배 조건(같은 종류 4장 / 8종 수집) 중 더 가까운 쪽을 0~1로 보여 준다.
 * 값이 바뀌면 부드럽게 차오르고, 오르면 잠깐 밝게 깜빡인다 (결과가 누구에게 귀속됐는지 보이게).
 */
public class DangerMeter extends View {
    private static final int SEGMENTS = 8;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float shown;      // 지금 그리는 값 (애니메이션 중간값)
    private float target = -1;
    private float flash;      // 0~1, 오를 때 밝게
    private ValueAnimator anim;

    public DangerMeter(Context context) {
        this(context, null);
    }

    public DangerMeter(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 0(안전) ~ 1(패배). 같은 종류 n장 → n/4, 서로 다른 종류 k개 → k/8 중 큰 값. */
    public static float levelOf(GameView.PlayerView p) {
        int maxSame = 0;
        for (Virus v : Virus.values()) maxSame = Math.max(maxSame, p.countOf(v));
        return Math.max(maxSame / (float) LocalGame.SAME_VIRUS_LIMIT, p.distinctKinds() / (float) Virus.values().length);
    }

    /** 위험 단계 색: 초록 → 노랑 → 빨강. */
    public static int colorOf(float level) {
        return level >= 0.75f ? 0xFFFF5252 : level >= 0.5f ? 0xFFFFD54F : 0xFF69F0AE;
    }

    public void setLevel(float level) {
        if (target < 0) {  // 처음 그릴 때는 바로
            target = shown = level;
            invalidate();
            return;
        }
        if (level == target) return;
        boolean rising = level > target;
        target = level;
        if (anim != null) anim.cancel();
        float from = shown;
        anim = ValueAnimator.ofFloat(0f, 1f).setDuration(rising ? 650 : 300);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            shown = from + (level - from) * t;
            flash = rising ? 1f - t : 0f;
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize((int) dp(64), widthSpec), resolveSize((int) dp(6), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float gap = dp(1);
        float w = (getWidth() - gap * (SEGMENTS - 1)) / SEGMENTS;
        int color = colorOf(shown);
        for (int i = 0; i < SEGMENTS; i++) {
            float left = i * (w + gap);
            rect.set(left, 0, left + w, getHeight());
            paint.setColor(0xFF263238);
            canvas.drawRect(rect, paint);
            // 칸 단위로 채우되 마지막 칸은 비율만큼 (차오르는 느낌)
            float fill = Math.min(1f, Math.max(0f, shown * SEGMENTS - i));
            if (fill <= 0f) continue;
            rect.right = left + w * fill;
            paint.setColor(flash > 0f ? blend(color, 0xFFFFFFFF, flash * 0.6f) : color);
            canvas.drawRect(rect, paint);
        }
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
