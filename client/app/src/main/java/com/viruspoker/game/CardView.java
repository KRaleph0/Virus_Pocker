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

import com.viruspoker.R;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;

/** 카드 1장 (기본 카드 또는 익스플로잇). 카드 아트가 나오기 전까지 색 + 이름으로 그린다. */
public class CardView extends View {
    private static final int BACK_COLOR = 0xFF263238;
    private static final int SELECT_COLOR = 0xFFFFEB3B;
    private static final int PLAYABLE_COLOR = 0xFF69F0AE;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Card card;  // null이면 뒷면 (exploit도 null일 때)
    private Exploit exploit;  // 익스플로잇 앞면
    private boolean selected;
    private boolean playable;
    private int count = 1;  // 같은 종류를 겹쳐 쌓은 장수 (손패 묶음 표시)

    // 픽셀 UI 카드 테두리 (Card.png 32x49: 모서리 9분할 경계 5/6/5/5, 안쪽 테두리 두께 왼2·위3·오른2·아래2)
    private final PixelFrame frameNormal;
    private final PixelFrame framePlayable;
    private final PixelFrame frameSelected;
    private final PixelFrame frameExploit;
    private final int pixelScale;
    private final RectF inner = new RectF();

    public CardView(Context context) {
        this(context, null);
    }

    public CardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(PixelUi.bold(context));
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

        frameNormal = PixelFrame.of(getResources(), R.drawable.pixel_card_frame, 5, 6, 5, 5);
        framePlayable = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_playable, 5, 6, 5, 5);
        frameSelected = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_selected, 5, 6, 5, 5);
        frameExploit = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_exploit, 5, 6, 5, 5);
        pixelScale = PixelFrame.scaleFor(getResources());
    }

    public void showFront(Card card) {
        this.card = card;
        this.exploit = null;
        invalidate();
    }

    public void showBack() {
        this.card = null;
        this.exploit = null;
        invalidate();
    }

    /** 익스플로잇 앞면 (보라 테두리). null이면 뒷면. */
    public void showExploit(Exploit kind) {
        this.card = null;
        this.exploit = kind;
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
        boolean pixel = frameNormal.isAvailable();
        for (int k = layers; k >= 1; k--) {
            rect.set(inset + k * off, inset, getWidth() - inset - (layers - k) * off, getHeight() - inset - k * off);
            int back = darker(card.virus.color, 0.55f + 0.15f * (layers - k));
            if (pixel) {
                drawPixelFace(canvas, frameNormal, back);
            } else {
                fill.setColor(back);
                canvas.drawRoundRect(rect, radius, radius, fill);
                stroke.setStrokeWidth(dp(1));
                stroke.setColor(0x55FFFFFF);
                canvas.drawRoundRect(rect, radius, radius, stroke);
            }
        }
        rect.set(inset, inset + layers * off, getWidth() - inset - layers * off, getHeight() - inset);
        if (exploit != null) {
            drawExploit(canvas, pixel, radius);
            return;
        }

        int face = card == null ? BACK_COLOR : card.virus.color;
        if (pixel) {
            // 상태는 테두리 색으로: 선택 = 금색, 낼 수 있음 = 파랑, 평소 = 검정
            drawPixelFace(canvas, selected ? frameSelected : playable ? framePlayable : frameNormal, face);
        } else {
            fill.setColor(face);
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStrokeWidth(selected ? dp(3) : playable ? dp(2) : dp(1));
            stroke.setColor(selected ? SELECT_COLOR : playable ? PLAYABLE_COLOR : 0x66FFFFFF);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }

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

    /** 익스플로잇 앞면: 보라 테두리(지금 쓸 수 있으면 파랑), 모서리 코드, 가운데 EX, 아래 이름. */
    private void drawExploit(Canvas canvas, boolean pixel, float radius) {
        int face = darker(exploit.color, 0.7f);
        if (pixel && frameExploit.isAvailable()) {
            drawPixelFace(canvas, playable ? framePlayable : frameExploit, face);
        } else {
            fill.setColor(face);
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStrokeWidth(playable ? dp(2) : dp(1.5f));
            stroke.setColor(playable ? PLAYABLE_COLOR : 0xFFB388FF);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(rect.width() * 0.3f);
        canvas.drawText(exploit.code, rect.left + rect.width() * 0.1f,
                rect.top - text.ascent() + rect.height() * 0.05f, text);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0x99FFFFFF);
        text.setTextSize(rect.height() * 0.2f);
        canvas.drawText("EX", rect.centerX(), rect.top + rect.height() * 0.56f, text);
        text.setColor(0xFFFFFFFF);
        float size = rect.width() * 0.2f;
        text.setTextSize(size);
        float maxWidth = rect.width() - dp(6);
        float measured = text.measureText(exploit.displayName);
        if (measured > maxWidth) text.setTextSize(size * maxWidth / measured);
        canvas.drawText(exploit.displayName, rect.centerX(), rect.top + rect.height() * 0.82f, text);
    }

    /** rect 자리에 픽셀 테두리를 그리고, 테두리 안쪽을 카드 색으로 채운다 (안쪽 검은 선 1픽셀은 남긴다). */
    private void drawPixelFace(Canvas canvas, PixelFrame frame, int fillColor) {
        frame.draw(canvas, rect, pixelScale);
        inner.set(rect.left + PixelFrame.px(3, pixelScale), rect.top + PixelFrame.px(4, pixelScale),
                rect.right - PixelFrame.px(3, pixelScale), rect.bottom - PixelFrame.px(3, pixelScale));
        fill.setColor(fillColor);
        canvas.drawRect(inner, fill);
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
