package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import com.viruspoker.model.Card;

/** 카드 1장. 카드 아트가 나오기 전까지 바이러스 색 + 이름으로 그린다. */
public class CardView extends View {
    private static final int BACK_COLOR = 0xFF263238;
    private static final int SELECT_COLOR = 0xFFFFEB3B;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Card card;  // null이면 뒷면
    private boolean selected;

    public CardView(Context context) {
        this(context, null);
    }

    public CardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    public void showFront(Card card) {
        this.card = card;
        invalidate();
    }

    public void showBack() {
        this.card = null;
        invalidate();
    }

    public Card card() {
        return card;
    }

    public void setCardSelected(boolean selected) {
        this.selected = selected;
        setTranslationY(selected ? -dp(14) : 0);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize((int) dp(60), widthSpec), resolveSize((int) dp(84), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = dp(2);
        float radius = dp(8);
        rect.set(inset, inset, getWidth() - inset, getHeight() - inset);

        fill.setColor(card == null ? BACK_COLOR : card.virus.color);
        canvas.drawRoundRect(rect, radius, radius, fill);

        stroke.setStrokeWidth(selected ? dp(3) : dp(1));
        stroke.setColor(selected ? SELECT_COLOR : 0x66FFFFFF);
        canvas.drawRoundRect(rect, radius, radius, stroke);

        String label = card == null ? "?" : card.virus.shortName;
        text.setColor(card == null ? 0xFF90A4AE : card.virus.textColor());
        float size = card == null ? dp(32) : dp(14);
        text.setTextSize(size);
        float maxWidth = rect.width() - dp(8);
        float measured = text.measureText(label);
        if (measured > maxWidth) text.setTextSize(size * maxWidth / measured);
        float baseline = rect.centerY() - (text.descent() + text.ascent()) / 2;
        canvas.drawText(label, rect.centerX(), baseline, text);
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
