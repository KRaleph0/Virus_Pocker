package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.viruspoker.model.Card;

/** 카드 1장. 카드 아트가 나오기 전까지 바이러스 색 + 이름으로 그린다. */
public class CardView extends View {
    private static final int BACK_COLOR = 0xFF263238;
    private static final int SELECT_COLOR = 0xFFFFEB3B;
    private static final int PLAYABLE_COLOR = 0xFF69F0AE;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Card card;  // null이면 뒷면
    private boolean selected;
    private boolean playable;
    private int count = 1;  // 같은 종류를 겹쳐 쌓은 장수 (손패 묶음 표시)

    public CardView(Context context) {
        this(context, null);
    }

    public CardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        // 카드 모양 그대로 그림자가 지도록 (손에 쥔 카드의 입체감)
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                float inset = dp(2);
                outline.setRoundRect((int) inset, (int) inset, (int) (view.getWidth() - inset),
                        (int) (view.getHeight() - inset), dp(8));
            }
        });
        setElevation(dp(3));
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

    /** 낼 수 있는 카드 표시 (내 턴의 손패 — 하스스톤의 초록 테두리처럼). */
    public void setPlayable(boolean playable) {
        if (this.playable == playable) return;
        this.playable = playable;
        invalidate();
    }

    /** 같은 종류 n장을 한 묶음으로 보여 준다 — 뒤에 카드 두께가 비치고 장수 뱃지가 붙는다. */
    public void setCount(int count) {
        if (this.count == count) return;
        this.count = count;
        invalidate();
    }

    /** 선택 테두리만 그린다. 위치·크기 변화는 담는 쪽(HandView)이 맡는다. */
    public void setCardSelected(boolean selected) {
        if (this.selected == selected) return;
        this.selected = selected;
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
        // 묶음이면 뒤 카드들을 오른쪽 위로 살짝 비켜 그려 두께를 보여 준다 (최대 2장분)
        int layers = card == null ? 0 : Math.min(count - 1, 2);
        float off = dp(3);
        for (int k = layers; k >= 1; k--) {
            rect.set(inset + k * off, inset, getWidth() - inset - (layers - k) * off, getHeight() - inset - k * off);
            fill.setColor(darker(card.virus.color, 0.55f + 0.15f * (layers - k)));
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStrokeWidth(dp(1));
            stroke.setColor(0x55FFFFFF);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
        rect.set(inset, inset + layers * off, getWidth() - inset - layers * off, getHeight() - inset);

        fill.setColor(card == null ? BACK_COLOR : card.virus.color);
        canvas.drawRoundRect(rect, radius, radius, fill);

        stroke.setStrokeWidth(selected ? dp(3) : playable ? dp(2) : dp(1));
        stroke.setColor(selected ? SELECT_COLOR : playable ? PLAYABLE_COLOR : 0x66FFFFFF);
        canvas.drawRoundRect(rect, radius, radius, stroke);

        if (card == null) {
            text.setColor(0xFF90A4AE);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(rect.height() * 0.38f);
            canvas.drawText("?", rect.centerX(), rect.centerY() - (text.descent() + text.ascent()) / 2, text);
            return;
        }
        text.setColor(card.virus.textColor());
        // 왼쪽 위 모서리 코드 — 손패에서 카드가 겹쳐도 이 부분은 보인다 (실물 카드의 모서리 표시처럼)
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(rect.width() * 0.3f);
        float codeBaseline = rect.top - text.ascent() + rect.height() * 0.05f;
        canvas.drawText(card.virus.code, rect.left + rect.width() * 0.1f, codeBaseline, text);
        if (count > 1) {
            // 장수 — 코드 바로 아래 (겹쳐도 보이는 왼쪽 영역)
            text.setTextSize(rect.width() * 0.22f);
            canvas.drawText("×" + count, rect.left + rect.width() * 0.1f, codeBaseline - text.ascent() + dp(2), text);
        }
        // 전체 이름 — 아래쪽 가운데, 폭에 맞게 줄임
        text.setTextAlign(Paint.Align.CENTER);
        String name = card.virus.shortName;
        float size = rect.width() * 0.22f;
        text.setTextSize(size);
        float maxWidth = rect.width() - dp(6);
        float measured = text.measureText(name);
        if (measured > maxWidth) text.setTextSize(size * maxWidth / measured);
        canvas.drawText(name, rect.centerX(), rect.top + rect.height() * 0.78f, text);
    }

    private static int darker(int color, float factor) {
        int r = (int) (((color >> 16) & 0xFF) * factor);
        int g = (int) (((color >> 8) & 0xFF) * factor);
        int b = (int) ((color & 0xFF) * factor);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
