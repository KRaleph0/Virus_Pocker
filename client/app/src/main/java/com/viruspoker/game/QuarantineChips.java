package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;

import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.List;

/**
 * 격리소 카드를 5:7 비율의 미니 바이러스 카드 스택으로 표시한다.
 * 같은 종류 여러 장은 스택 두께와 ×배수로, 카드 수가 많을 때는 최대 폭 안에서 균일 겹침으로 줄여 보여 준다.
 */
public final class QuarantineChips {
    public static final int DANGER_COLOR = 0xFFFF1744;

    private QuarantineChips() {
    }

    /** 기존 3인자 호출 호환용 오버로드 (세로 5:7, 최대 폭 자동). */
    public static void bind(LinearLayout row, GameView.PlayerView p, int chipWidthDp) {
        bind(row, p, chipWidthDp, Math.round(chipWidthDp * 1.4f), 0);
    }

    /** 가로 크기와 한 줄 최대 폭으로 5:7 미니 카드 스택을 바인딩한다. */
    public static void bind(LinearLayout row, GameView.PlayerView p, int chipWidthDp, int maxRowWidthDp) {
        bind(row, p, chipWidthDp, Math.round(chipWidthDp * 1.4f), maxRowWidthDp);
    }

    /** 가로·세로 크기와 한 줄 최대 폭(dp, 0 이하이면 무제한)으로 격리소 미니 카드 스택을 바인딩한다. */
    public static void bind(LinearLayout row, GameView.PlayerView p,
            int chipWidthDp, int chipHeightDp, int maxRowWidthDp) {
        Context context = row.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.removeAllViews();

        int reservePx = Math.max(2, Math.round(2f * density));
        int cardW = Math.round(chipWidthDp * density);
        int cardH = Math.round(chipHeightDp * density);
        int slotW = cardW + reservePx;
        int slotH = cardH + reservePx;
        row.setMinimumHeight(slotH);

        List<Virus> viruses = new ArrayList<>();
        for (Virus v : Virus.values()) {
            if (p.countOf(v) > 0) viruses.add(v);
        }

        if (viruses.isEmpty()) {
            row.addView(new EmptySlotView(context, slotW, slotH, cardW, cardH, reservePx));
            return;
        }

        int gapPx = Math.round(2.5f * density);
        int minVisiblePx = Math.round(6f * density);
        int marginPx = maxRowWidthDp > 0
                ? SeatLayout.quarantineOverlapMarginPx(viruses.size(), slotW, gapPx,
                        Math.round(maxRowWidthDp * density), minVisiblePx)
                : gapPx;

        for (int i = 0; i < viruses.size(); i++) {
            Virus v = viruses.get(i);
            int count = p.countOf(v);
            MiniQuarantineCardView card = new MiniQuarantineCardView(
                    context, v, count, slotW, slotH, cardW, cardH, reservePx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(slotW, slotH);
            if (i > 0) lp.setMargins(marginPx, 0, 0, 0);
            row.addView(card, lp);
        }
    }

    /** 격리 카드가 0장일 때 자리를 유지하는 빈 슬롯 표시. */
    private static final class EmptySlotView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final DashPathEffect dash;
        private final int slotW;
        private final int slotH;
        private final int cardW;
        private final int cardH;
        private final int reservePx;

        EmptySlotView(Context context, int slotW, int slotH, int cardW, int cardH, int reservePx) {
            super(context);
            this.slotW = slotW;
            this.slotH = slotH;
            this.cardW = cardW;
            this.cardH = cardH;
            this.reservePx = reservePx;
            float d = context.getResources().getDisplayMetrics().density;
            this.dash = new DashPathEffect(new float[]{2.5f * d, 2f * d}, 0);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(0xFF78909C);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(slotW, slotH);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            rect.set(0, reservePx, cardW, reservePx + cardH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x280D1B2E);
            canvas.drawRoundRect(rect, 2f * d, 2f * d, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, d));
            paint.setPathEffect(dash);
            paint.setColor(0x66546E7A);
            canvas.drawRoundRect(rect, 2f * d, 2f * d, paint);
            paint.setPathEffect(null);

            textPaint.setTextSize(Math.max(8f * d, cardW * 0.42f));
            canvas.drawText("0", rect.centerX(),
                    rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint);
        }
    }

    /** 5:7 미니 격리 카드 1종(1~3+장 스택 포함). 앞장 y 기준선을 1장일 때와 동일하게 고정한다. */
    private static final class MiniQuarantineCardView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Virus virus;
        private final int count;
        private final int slotW;
        private final int slotH;
        private final int cardW;
        private final int cardH;
        private final int reservePx;

        MiniQuarantineCardView(Context context, Virus virus, int count,
                int slotW, int slotH, int cardW, int cardH, int reservePx) {
            super(context);
            this.virus = virus;
            this.count = count;
            this.slotW = slotW;
            this.slotH = slotH;
            this.cardW = cardW;
            this.cardH = cardH;
            this.reservePx = reservePx;
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(slotW, slotH);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            int layers = Math.min(Math.max(count - 1, 0), 2);
            float step = reservePx / 2f;

            // 스택 뒷장은 오른쪽 위로 겹쳐 그려 장수 두께감을 보여 준다
            for (int k = layers; k >= 1; k--) {
                float ox = k * step;
                float oy = reservePx - k * step;
                rect.set(ox, oy, ox + cardW, oy + cardH);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(darker(virus.color, 0.45f + 0.14f * (layers - k)));
                canvas.drawRoundRect(rect, 2f * d, 2f * d, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 0.9f * d));
                paint.setColor(0xCC060C16);
                canvas.drawRoundRect(rect, 2f * d, 2f * d, paint);
            }

            rect.set(0, reservePx, cardW, reservePx + cardH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(virus.color);
            canvas.drawRoundRect(rect, 2f * d, 2f * d, paint);

            boolean danger = count >= 3;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(danger ? Math.max(1.5f, 1.5f * d) : Math.max(1f, 1f * d));
            paint.setColor(danger ? DANGER_COLOR : 0xD90A101A);
            float half = paint.getStrokeWidth() / 2f;
            canvas.drawRoundRect(rect.left + half, rect.top + half,
                    rect.right - half, rect.bottom - half, 2f * d, 2f * d, paint);

            if (danger) {
                float dotR = Math.max(2f, 1.7f * d);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(DANGER_COLOR);
                canvas.drawCircle(rect.right - dotR - d, rect.top + dotR + d, dotR, paint);
            }

            int fg = virus.textColor();
            textPaint.setColor(fg);
            if (fg == Color.WHITE) {
                textPaint.setShadowLayer(1.5f * d, 0f, 0.6f * d, 0xAA000000);
            } else {
                textPaint.clearShadowLayer();
            }

            float leftPad = Math.max(1.5f, 1.4f * d);
            float codeSize = Math.max(6.2f * d, cardW * 0.37f);
            textPaint.setTextSize(codeSize);
            textPaint.setTextScaleX(1f);
            float availTextW = Math.max(4f, cardW - leftPad * 2f);
            float measuredCode = textPaint.measureText(virus.code);
            if (measuredCode > availTextW) {
                textPaint.setTextScaleX(Math.max(0.74f, availTextW / measuredCode));
            }
            float codeBaseline = rect.top + 2.2f * d - textPaint.ascent();
            canvas.drawText(virus.code, rect.left + leftPad, codeBaseline, textPaint);

            if (count >= 2) {
                textPaint.setTextScaleX(1f);
                textPaint.setTextSize(Math.max(6.2f * d, cardW * 0.37f));
                String mul = "×" + count;
                float mulBase = rect.bottom - 2.0f * d - textPaint.descent();
                canvas.drawText(mul, rect.left + leftPad, mulBase, textPaint);
            }
        }

        private static int darker(int color, float factor) {
            int r = Math.round(Color.red(color) * factor);
            int g = Math.round(Color.green(color) * factor);
            int b = Math.round(Color.blue(color) * factor);
            return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
        }
    }
}
