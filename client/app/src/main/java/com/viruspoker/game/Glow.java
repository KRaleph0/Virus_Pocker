package com.viruspoker.game;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.util.TypedValue;
import android.view.View;

/**
 * 뷰 둘레에 얇은 빛 테두리를 덧그린다 (상대 자리의 차례·대상 선택처럼 눈에 띄어야 하는 상태).
 * 깜빡임은 뷰가 화면에서 떨어지면 멈춘다.
 */
final class Glow {
    private final View target;
    private final GradientDrawable ring = new GradientDrawable();
    private final int stroke;
    private ValueAnimator blink;
    private int color;
    private boolean blinking;

    Glow(View target, float strokeDp, float cornerDp) {
        this(target, strokeDp, cornerDp, 0);
    }

    /**
     * @param bottomInsetPx 아래쪽 그림자 여백(px). 명패처럼 바닥에 그림자를 깔고 있는 뷰는
     *                      그림자 위 본체 테두리에만 빛이 딱 맞도록 안쪽으로 들여 그린다.
     */
    Glow(View target, float strokeDp, float cornerDp, int bottomInsetPx) {
        this.target = target;
        stroke = dp(strokeDp);
        ring.setColor(0x00000000);
        ring.setCornerRadius(dp(cornerDp));
        ring.setStroke(stroke, 0x00000000);
        target.setForeground(bottomInsetPx > 0
                ? new InsetDrawable(ring, 0, 0, 0, bottomInsetPx)
                : ring);
        target.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (blinking) startBlink();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                stopBlink();
            }
        });
    }

    /** color가 0이면 끈다. blink면 밝아졌다 어두워지기를 반복한다. */
    void show(int color, boolean blink) {
        if (color == this.color && blink == blinking) return;
        this.color = color;
        blinking = blink && color != 0;
        ring.setStroke(stroke, color);
        stopBlink();
        ring.setAlpha(255);
        if (blinking && target.isAttachedToWindow()) startBlink();
        target.invalidate();
    }

    /** 외부 숨쉬기 애니메이션과 빛 테두리의 밝기를 맞춘다 (자체 깜빡임 중에는 무시). */
    void setPulseAlpha(int alpha) {
        if (color == 0 || blinking) return;
        int clamped = Math.max(0, Math.min(255, alpha));
        if (clamped == ring.getAlpha()) return;
        ring.setAlpha(clamped);
        target.invalidate();
    }

    void hide() {
        show(0, false);
    }

    private void startBlink() {
        stopBlink();
        blink = ValueAnimator.ofInt(255, 70);
        blink.setDuration(550);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.addUpdateListener(a -> {
            // 6단계로 끊어서, 단계가 바뀔 때만 다시 그린다 (대상 고르는 동안 60fps로 계속 그리지 않게)
            int v = (int) a.getAnimatedValue();
            int stepped = 70 + Math.round((v - 70) / 37f) * 37;
            if (stepped == ring.getAlpha()) return;
            ring.setAlpha(stepped);
            target.invalidate();
        });
        blink.start();
    }

    private void stopBlink() {
        if (blink != null) {
            blink.cancel();
            blink = null;
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, target.getResources().getDisplayMetrics());
    }
}
