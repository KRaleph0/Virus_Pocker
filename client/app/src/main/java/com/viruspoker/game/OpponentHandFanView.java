package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * 상대 좌석에 표시되는 미니 손패 부채꼴 뷰.
 * 카드 뒷면을 2~6인 규격에 맞춰 부채꼴로 펼치고, 15/24장 이상일 때 덱 두께 그림자와 장수 배지를 함께 그린다.
 */
public class OpponentHandFanView extends View {
    private static final int BG_CARD = 0xFF0D1B2E;
    private static final int BG_SHADOW = 0xFF08111E;
    private static final int PILL_FILL = 0xEC07111F;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect emptyDash;
    private final RectF cardRect = new RectF();
    private final RectF pillRect = new RectF();

    private SeatLayout.SeatSpec spec = SeatLayout.specFor(4);
    private int handCount;
    private boolean active;
    private boolean holding;

    public OpponentHandFanView(Context context) {
        super(context);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextAlign(Paint.Align.CENTER);
        emptyDash = new DashPathEffect(new float[]{dp(3), dp(2)}, 0);
    }

    /** 인원수별 규격을 적용한다. */
    public void setSpec(SeatLayout.SeatSpec spec) {
        if (spec == null || this.spec == spec) return;
        this.spec = spec;
        requestLayout();
        invalidate();
    }

    /** 손패 장수와 활성/보유 상태를 반영한다. */
    public void bind(int handCount, boolean active, boolean holding) {
        int clamped = Math.max(0, handCount);
        if (this.handCount == clamped && this.active == active && this.holding == holding) return;
        this.handCount = clamped;
        this.active = active;
        this.holding = holding;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = resolveSize(Math.round(dp(spec.fanViewWidthDp)), widthSpec);
        int h = resolveSize(Math.round(dp(spec.fanViewHeightDp)), heightSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cw = dp(spec.fanCardWidthDp);
        float ch = dp(spec.fanCardHeightDp);
        float cxCenter = getWidth() / 2f;
        float topBase = Math.max(0f, (getHeight() - ch) / 2f);

        if (handCount <= 0) {
            cardRect.set(cxCenter - cw / 2f, topBase, cxCenter + cw / 2f, topBase + ch);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x280D1B2E);
            canvas.drawRoundRect(cardRect, dp(2), dp(2), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1)));
            paint.setPathEffect(emptyDash);
            paint.setColor(0x66607D8B);
            canvas.drawRoundRect(cardRect, dp(2), dp(2), paint);
            paint.setPathEffect(null);
            drawCountPill(canvas, 0xFF78909C);
            return;
        }

        int visible = SeatLayout.fanVisibleCards(handCount, spec.maxFanCards);
        int shadows = SeatLayout.deckShadowLayers(handCount);
        boolean lit = active || holding;
        float lift = lit ? -dp(1.5f) : 0f;
        float maxAngle = lit ? 21f : 18f;
        int borderColor = holding ? 0xFFFFCA28 : active ? 0xFF00E5FF : 0xFF2B6F91;
        int accentColor = holding ? 0xFFFFD54F : active ? 0xFF40F0FF : 0xFF26C6DA;

        // 15/24장 이상일 때는 팬 뒤쪽에 덱 두께 그림자 겹을 깐다
        for (int k = shadows; k >= 1; k--) {
            float sx = cxCenter - cw / 2f + k * dp(1.4f);
            float sy = topBase + lift - k * dp(1.0f);
            cardRect.set(sx, sy, sx + cw, sy + ch);
            CardView.drawCyberBack(canvas, paint, cardRect, dp(1), null, 1,
                    BG_SHADOW, 0x4400E5FF, 0x771E4B63);
        }

        float maxSpan = Math.max(0f, getWidth() - cw - dp(2));
        float spreadScale = Math.min(1f, Math.max(0f, visible - 1) / 3f);
        float angleScale = visible <= 2 ? 0.55f : 1f;

        for (int i = 0; i < visible; i++) {
            float t = visible == 1 ? 0f : (i / (float) (visible - 1)) - 0.5f;
            float deg = t * 2f * maxAngle * angleScale;
            float dx = t * maxSpan * spreadScale;
            float arcDrop = Math.abs(t) * dp(2.2f);
            float cardCx = cxCenter + dx;
            float cardTop = topBase + arcDrop + lift;

            canvas.save();
            canvas.translate(cardCx, cardTop + ch / 2f);
            canvas.rotate(deg);
            cardRect.set(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f);
            boolean topMost = i == visible - 1;
            int cardBorder = topMost ? borderColor : (active || holding ? 0xAA29B6F6 : 0xFF21526B);
            CardView.drawCyberBack(canvas, paint, cardRect, dp(1), null, 1,
                    BG_CARD, accentColor, cardBorder);
            canvas.restore();
        }

        int pillAccent = holding ? 0xFFFFD54F : active ? 0xFF40F0FF : 0xFFB8D4E8;
        drawCountPill(canvas, pillAccent);
    }

    private void drawCountPill(Canvas canvas, int accentColor) {
        String label = String.valueOf(handCount);
        textPaint.setTextSize(dp(9.5f));
        float textW = textPaint.measureText(label);
        float pw = Math.max(dp(13), textW + dp(5));
        float ph = dp(12);
        pillRect.set(getWidth() - pw, getHeight() - ph, getWidth(), getHeight());

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PILL_FILL);
        canvas.drawRoundRect(pillRect, dp(3), dp(3), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(1)));
        paint.setColor((accentColor & 0x00FFFFFF) | 0xCC000000);
        canvas.drawRoundRect(pillRect, dp(3), dp(3), paint);

        textPaint.setColor(accentColor);
        canvas.drawText(label, pillRect.centerX(),
                pillRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
