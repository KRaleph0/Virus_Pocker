package com.viruspoker.game;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** 설정 한 줄: 왼쪽 글자 + 오른쪽 ON/OFF 토글. 누르면 손잡이가 미끄러지며 바로 바뀐다. */
public class SettingToggle extends LinearLayout {
    private static final int ON_COLOR = 0xFF4FC3F7;
    private static final int OFF_COLOR = 0xFF455A64;

    private final Switch toggle;

    public SettingToggle(Context context, String label, boolean on, Consumer<Boolean> onChange) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4), dp(6), dp(4), dp(6));

        TextView text = new TextView(context);
        text.setText(label);
        text.setTextColor(0xFFECEFF1);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        PixelUi.boldText(text);
        text.setSingleLine(true);  // 글자는 한 줄로 다 보이게, 남는 폭은 가운데 빈칸이 차지
        addView(text, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        View gap = new View(context);
        LayoutParams glp = new LayoutParams(0, 1, 1f);
        glp.setMarginStart(dp(24));
        addView(gap, glp);

        toggle = new Switch(context, on);
        addView(toggle, new LayoutParams(dp(64), dp(28)));

        // 글자를 눌러도 토글된다
        setOnClickListener(v -> {
            toggle.set(!toggle.on);
            onChange.accept(toggle.on);
        });
        toggle.setOnClickListener(v -> performClick());
    }

    /** 사각에 가까운 픽셀풍 스위치: 켜면 청록 바탕에 손잡이 오른쪽 + "ON", 끄면 회색 바탕에 왼쪽 + "OFF". */
    private static final class Switch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        boolean on;
        private float pos;  // 0 = 꺼짐(왼쪽), 1 = 켜짐(오른쪽)
        private ValueAnimator slide;

        Switch(Context context, boolean on) {
            super(context);
            this.on = on;
            pos = on ? 1f : 0f;
            paint.setTypeface(PixelUi.bold(context));
            paint.setTextAlign(Paint.Align.CENTER);
        }

        void set(boolean value) {
            on = value;
            if (slide != null) slide.cancel();
            slide = ValueAnimator.ofFloat(pos, value ? 1f : 0f).setDuration(140);
            slide.addUpdateListener(a -> {
                pos = (float) a.getAnimatedValue();
                invalidate();
            });
            slide.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float r = h * 0.18f;
            float border = h * 0.09f;
            // 바깥 검은 테두리
            paint.setColor(0xFF0B1014);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, paint);
            // 바탕: 꺼짐 → 켜짐 색으로
            paint.setColor(blend(OFF_COLOR, ON_COLOR, pos));
            rect.set(border, border, w - border, h - border);
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, paint);
            // 글자: 손잡이 반대편
            paint.setTextSize(h * 0.42f);
            float textY = h / 2f - (paint.descent() + paint.ascent()) / 2f;
            float knob = h - border * 2;
            if (pos > 0.5f) {
                paint.setColor(0xFF0B1014);
                canvas.drawText("ON", border + (w - knob - border * 2) / 2f, textY, paint);
            } else {
                paint.setColor(0xFFECEFF1);
                canvas.drawText("OFF", w - border - (w - knob - border * 2) / 2f, textY, paint);
            }
            // 손잡이
            float left = border + (w - border * 2 - knob) * pos;
            paint.setColor(0xFFFFFFFF);
            rect.set(left + border * 0.5f, border * 1.5f, left + knob - border * 0.5f, h - border * 1.5f);
            canvas.drawRoundRect(rect, r * 0.5f, r * 0.5f, paint);
        }

        private static int blend(int a, int b, float t) {
            int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
            int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
            int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
