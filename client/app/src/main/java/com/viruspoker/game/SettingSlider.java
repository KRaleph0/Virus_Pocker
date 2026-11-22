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
 * 설정 한 줄: 왼쪽 글자 + 가운데 10칸 픽셀 막대 + 오른쪽 퍼센트.
 * 막대를 누르거나 끌면 바로 바뀐다. 0%면 "끔"으로 보인다 (소리 크기처럼 0이 꺼짐인 값용).
 */
public class SettingSlider extends LinearLayout {
    private static final int STEPS = 10;
    private static final int ON_COLOR = 0xFF4FC3F7;
    private static final int OFF_COLOR = 0xFF263238;

    private final Bar bar;
    private final TextView valueText;
    private final Consumer<Float> onChange;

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

    private void showValue() {
        int step = bar.step;
        valueText.setText(step == 0 ? "끔" : (step * 100 / STEPS) + "%");
        valueText.setTextColor(step == 0 ? 0xFF78909C : 0xFFECEFF1);
    }

    private void changed() {
        showValue();
        onChange.accept(bar.step / (float) STEPS);
    }

    /** 칸 막대: 채워진 칸은 청록, 빈 칸은 어두운 회색. 오른쪽으로 갈수록 칸이 조금씩 높아진다. */
    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        int step;

        Bar(Context context, int step) {
            super(context);
            this.step = step;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                float w = getWidth();
                // 왼쪽 끝 첫 칸의 앞쪽 절반을 누르면 0 (끔)
                int s = (int) Math.ceil(Math.max(0f, Math.min(1f, e.getX() / w)) * STEPS - 0.5f);
                s = Math.max(0, Math.min(STEPS, s));
                if (s != step) {
                    step = s;
                    invalidate();
                    changed();
                }
                if (action == MotionEvent.ACTION_UP) performClick();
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
            float gap = dp(3);
            float cell = (w - gap * (STEPS - 1)) / STEPS;
            for (int i = 0; i < STEPS; i++) {
                float x = i * (cell + gap);
                float ch = h * (0.45f + 0.55f * (i + 1) / STEPS);
                float top = h - ch;
                paint.setColor(0xFF0B1014);
                rect.set(x, top, x + cell, h);
                canvas.drawRoundRect(rect, dp(2), dp(2), paint);
                paint.setColor(i < step ? ON_COLOR : OFF_COLOR);
                float b = dp(2);
                rect.set(x + b, top + b, x + cell - b, h - b);
                canvas.drawRect(rect, paint);
            }
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
