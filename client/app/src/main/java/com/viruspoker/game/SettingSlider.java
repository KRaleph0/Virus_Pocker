package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * 설정 한 줄: 왼쪽 글자 + 가운데 슬라이드 바 + 오른쪽 퍼센트.
 * 바를 누르거나 손잡이를 끌면 1% 단위로 바로 바뀐다. 0%면 "끔"으로 보인다 (소리 크기처럼 0이 꺼짐인 값용).
 */
public class SettingSlider extends LinearLayout {
    private static final int STEPS = 100;
    private static final int ON_COLOR = 0xFF4FC3F7;
    private static final int OFF_COLOR = 0xFF263238;

    private final Bar bar;
    private final TextView valueText;
    private final Consumer<Float> onChange;
    private Runnable onRelease;

    /** value: 0~1. onChange는 끄는 동안 칸이 바뀔 때마다 불린다. */
    public SettingSlider(Context context, String label, float value, Consumer<Float> onChange) {
        super(context);
        this.onChange = onChange;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4), dp(6), dp(4), dp(6));

        TextView text = new TextView(context);
        text.setText(label);
        text.setTextColor(0xFFECEFF1);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setSingleLine(true);
        PixelUi.boldText(text);
        addView(text, new LayoutParams(dp(96), LayoutParams.WRAP_CONTENT));

        bar = new Bar(context, Math.round(Math.max(0f, Math.min(1f, value)) * STEPS));
        LayoutParams blp = new LayoutParams(0, dp(24), 1f);
        blp.setMarginStart(dp(8));
        blp.setMarginEnd(dp(10));
        addView(bar, blp);

        valueText = new TextView(context);
        valueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        valueText.setGravity(Gravity.END);
        PixelUi.boldText(valueText);
        addView(valueText, new LayoutParams(dp(44), LayoutParams.WRAP_CONTENT));
        showValue();
    }

    /** 손을 뗄 때 한 번 (예: 바뀐 효과음 크기를 들려주기). */
    public void setOnRelease(Runnable r) {
        onRelease = r;
    }

    private void showValue() {
        int step = bar.step;
        valueText.setText(step == 0 ? "끔" : (step * 100 / STEPS) + "%");
        valueText.setTextColor(step == 0 ? 0xFF78909C : 0xFFECEFF1);
    }

    private void changed() {
        showValue();
        onChange.accept(bar.step / (float) STEPS);
    }

    /** 슬라이드 바: 어두운 홈 위로 채워진 부분은 청록, 흰 사각 손잡이. */
    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        int step;

        Bar(Context context, int step) {
            super(context);
            this.step = step;
        }

        private float knobW() {
            return dp(14);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                // 손잡이 가운데가 지나다니는 폭 기준으로 0~100
                float half = knobW() / 2f;
                float t = (e.getX() - half) / Math.max(1f, getWidth() - knobW());
                int s = Math.round(Math.max(0f, Math.min(1f, t)) * STEPS);
                if (s != step) {
                    step = s;
                    invalidate();
                    changed();
                }
                if (action == MotionEvent.ACTION_UP) {
                    performClick();
                    if (onRelease != null) onRelease.run();
                }
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float kw = knobW();
            float half = kw / 2f;
            float cy = h / 2f;
            float trackH = dp(8);
            float r = dp(2);
            float x = half + (w - kw) * step / (float) STEPS;
            // 홈: 검은 테두리 + 어두운 안쪽
            paint.setColor(0xFF0B1014);
            rect.set(half - dp(2), cy - trackH / 2f - dp(2), w - half + dp(2), cy + trackH / 2f + dp(2));
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setColor(OFF_COLOR);
            rect.set(half, cy - trackH / 2f, w - half, cy + trackH / 2f);
            canvas.drawRect(rect, paint);
            // 채워진 부분
            if (step > 0) {
                paint.setColor(ON_COLOR);
                rect.set(half, cy - trackH / 2f, x, cy + trackH / 2f);
                canvas.drawRect(rect, paint);
            }
            // 손잡이: 검은 테두리 흰 사각
            paint.setColor(0xFF0B1014);
            rect.set(x - half, cy - h * 0.42f, x + half, cy + h * 0.42f);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setColor(step == 0 ? 0xFF90A4AE : 0xFFFFFFFF);
            rect.set(x - half + dp(2), cy - h * 0.42f + dp(2), x + half - dp(2), cy + h * 0.42f - dp(2));
            canvas.drawRect(rect, paint);
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
