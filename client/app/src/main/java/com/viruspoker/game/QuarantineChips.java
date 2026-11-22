package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;

import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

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
        bind(row, p, chipWidthDp, chipHeightDp, maxRowWidthDp, false);
    }

    /**
     * @param twoRows 종류가 5개 이상이면 두 줄로 나눠, 겹쳐서 그림이 가려지지 않게 한다 (상대 좌석 명패용).
     *                두 줄일 때는 한 줄 최대 폭에 맞춰 카드를 조금 줄인다.
     */
    public static void bind(LinearLayout row, GameView.PlayerView p,
            int chipWidthDp, int chipHeightDp, int maxRowWidthDp, boolean twoRows) {
        Map<Virus, Integer> counts = new EnumMap<>(Virus.class);
        for (Virus v : Virus.values()) {
            int c = p.countOf(v);
            if (c > 0) counts.put(v, c);
        }
        bindCounts(row, counts, chipWidthDp, chipHeightDp, maxRowWidthDp, twoRows);
    }

    /** 바이러스 종류별 매수 맵으로 5:7 미니 바이러스 카드 스택을 바인딩한다 (인게임·전적 상세 공용). */
    public static void bindCounts(LinearLayout row, Map<Virus, Integer> counts,
            int chipWidthDp, int chipHeightDp, int maxRowWidthDp, boolean twoRows) {
        Context context = row.getContext();
        row.setOrientation(LinearLayout.HORIZONTAL);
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
        if (counts != null) {
            for (Virus v : Virus.values()) {
                Integer c = counts.get(v);
                if (c != null && c > 0) viruses.add(v);
            }
        }

        if (viruses.isEmpty()) {
            row.addView(new EmptySlotView(context, slotW, slotH, cardW, cardH, reservePx));
            return;
        }

        int gapPx = Math.round(3f * density);  // 칩마다 겹친 카드용 여유 칸(2dp)이 따로 있어 보이는 간격은 이보다 넓다
        if (twoRows && maxRowWidthDp > 0 && viruses.size() > 4) {
            bindTwoRows(row, counts, viruses, chipWidthDp, chipHeightDp, maxRowWidthDp, density, gapPx);
            return;
        }
        int minVisiblePx = Math.round(6f * density);
        int marginPx = maxRowWidthDp > 0
                ? SeatLayout.quarantineOverlapMarginPx(viruses.size(), slotW, gapPx,
                        Math.round(maxRowWidthDp * density), minVisiblePx)
                : gapPx;

        for (int i = 0; i < viruses.size(); i++) {
            Virus v = viruses.get(i);
            Integer c = counts.get(v);
            int count = c == null ? 0 : c;
            MiniQuarantineCardView card = new MiniQuarantineCardView(
                    context, v, count, slotW, slotH, cardW, cardH, reservePx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(slotW, slotH);
            if (i > 0) lp.setMargins(marginPx, 0, 0, 0);
            row.addView(card, lp);
        }
    }

    /** 5종 이상: 위 줄에 절반(올림), 아래 줄에 나머지. 한 줄 폭에 겹침 없이 들어가게 카드 크기를 맞춘다. */
    private static void bindTwoRows(LinearLayout row, Map<Virus, Integer> counts, List<Virus> viruses,
            int chipWidthDp, int chipHeightDp, int maxRowWidthDp, float density, int gapPx) {
        Context context = row.getContext();
        row.setOrientation(LinearLayout.VERTICAL);
        int cols = (viruses.size() + 1) / 2;
        int reservePx = Math.max(2, Math.round(2f * density));
        int maxRowPx = Math.round(maxRowWidthDp * density);
        int cardW = Math.min(Math.round(chipWidthDp * density),
                (maxRowPx - gapPx * (cols - 1)) / cols - reservePx);
        int cardH = Math.round(cardW * (chipHeightDp / (float) chipWidthDp));
        int slotW = cardW + reservePx;
        int slotH = cardH + reservePx;
        for (int r = 0; r < 2; r++) {
            LinearLayout line = new LinearLayout(context);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setClipChildren(false);
            line.setClipToPadding(false);
            for (int i = r * cols; i < Math.min(viruses.size(), (r + 1) * cols); i++) {
                Virus v = viruses.get(i);
                Integer c = counts.get(v);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(slotW, slotH);
                if (i > r * cols) lp.setMargins(gapPx, 0, 0, 0);
                line.addView(new MiniQuarantineCardView(context, v, c == null ? 0 : c,
                        slotW, slotH, cardW, cardH, reservePx), lp);
            }
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (r > 0) llp.topMargin = Math.round(1f * density);
            row.addView(line, llp);
        }
    }

    /** 이 종류의 미니 카드 뷰 (없으면 null). 핫픽스·시스템복원 카드가 출발할 자리. */
    public static View cardFor(android.view.ViewGroup row, Virus virus) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            if (c instanceof MiniQuarantineCardView && ((MiniQuarantineCardView) c).virus == virus) return c;
            if (c instanceof android.view.ViewGroup) {
                View found = cardFor((android.view.ViewGroup) c, virus);
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * 핫픽스로 이 종류 1장을 집어 드는 순간, 줄에서 먼저 뺀다 (마지막 1장이면 자리는 두고 숨긴다).
     * 실제 상태는 다음 bind에서 다시 맞춰진다.
     */
    public static void peel(android.view.ViewGroup row, Virus virus) {
        View c = cardFor(row, virus);
        if (!(c instanceof MiniQuarantineCardView)) return;
        MiniQuarantineCardView card = (MiniQuarantineCardView) c;
        if (card.count <= 1) {
            card.setVisibility(View.INVISIBLE);
        } else {
            card.count--;
            card.invalidate();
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

    /** 5:7 미니 격리 카드 1종(1~3+장 스택 포함). 본 카드와 패밀리 룩을 맞추고 3장 적색 경고를 유지한다. */
    private static final class MiniQuarantineCardView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF art = new RectF();
        private final RectF badge = new RectF();
        private final android.graphics.Rect src = new android.graphics.Rect();
        private final Virus virus;
        private int count;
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
            float cornerR = 2f * d;
            int headerFace = GameColors.cardFaceColor(virus);
            int layers = Math.min(Math.max(count - 1, 0), 2);
            float step = reservePx / 2f;

            // 스택 뒷장은 오른쪽 위로 겹쳐 그려 장수 두께감을 보여 준다
            for (int k = layers; k >= 1; k--) {
                float ox = k * step;
                float oy = reservePx - k * step;
                rect.set(ox, oy, ox + cardW, oy + cardH);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(GameColors.darker(headerFace, 0.45f + 0.14f * (layers - k)));
                canvas.drawRoundRect(rect, cornerR, cornerR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 0.9f * d));
                paint.setColor(0xCC060C16);
                canvas.drawRoundRect(rect, cornerR, cornerR, paint);
            }

            rect.set(0, reservePx, cardW, reservePx + cardH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(headerFace);
            canvas.drawRoundRect(rect, cornerR, cornerR, paint);

            boolean danger = count >= 3;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(danger ? Math.max(1.5f, 1.5f * d) : Math.max(1f, d));
            paint.setColor(danger ? DANGER_COLOR : 0xD90A101A);
            float half = paint.getStrokeWidth() / 2f;
            canvas.drawRoundRect(rect.left + half, rect.top + half,
                    rect.right - half, rect.bottom - half, cornerR, cornerR, paint);

            if (danger && count < 2) {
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
            float codeSize = Math.max(5.6f * d, cardW * 0.32f);
            textPaint.setTextSize(codeSize);
            textPaint.setTextScaleX(1f);
            float availTextW = Math.max(4f, cardW - leftPad * 2f);
            float measuredCode = textPaint.measureText(virus.code);
            if (measuredCode > availTextW) {
                textPaint.setTextScaleX(Math.max(0.74f, availTextW / measuredCode));
            }
            float codeBaseline = rect.top + 1.6f * d - textPaint.ascent();
            canvas.drawText(virus.code, rect.left + leftPad, codeBaseline, textPaint);

            // 코드 아래 남은 자리에 카드 그림 (그림 PNG가 없으면 도트 엠블럼)
            float artTop = codeBaseline + textPaint.descent() + 0.5f * d;
            float artPad = Math.max(1f, 0.8f * d);
            art.set(rect.left + artPad, artTop, rect.right - artPad, rect.bottom - artPad);
            float side = Math.min(art.width(), art.height());
            if (side > 3f * d) {
                art.set(art.centerX() - side / 2f, art.centerY() - side / 2f,
                        art.centerX() + side / 2f, art.centerY() + side / 2f);
                android.graphics.Bitmap bmp = CardView.artFor(getResources(), virus);
                if (bmp != null) {
                    src.set(0, 0, bmp.getWidth(), bmp.getHeight());
                    paint.setStyle(Paint.Style.FILL);
                    paint.setFilterBitmap(true);
                    canvas.drawBitmap(bmp, src, art, paint);
                } else {
                    CardPixelArt.drawVirusEmblem(canvas, paint, art, virus);
                }
            }

            if (count >= 2) {
                // 배수는 칩 안쪽 오른쪽 아래 모서리에 붙인다 (줄 밖으로 튀어나오지 않게)
                textPaint.setTextScaleX(1f);
                textPaint.clearShadowLayer();
                textPaint.setTextSize(Math.max(6f * d, cardW * 0.34f));
                String mul = "×" + count;
                float tw = textPaint.measureText(mul);
                float bh = textPaint.descent() - textPaint.ascent();
                badge.set(rect.right - tw - 2.4f * d, rect.bottom - bh,
                        rect.right, rect.bottom);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(count >= 3 ? DANGER_COLOR : 0xE60A101A);
                canvas.drawRoundRect(badge, cornerR, cornerR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 0.8f * d));
                paint.setColor(0xCC000000);
                canvas.drawRoundRect(badge, cornerR, cornerR, paint);
                textPaint.setColor(Color.WHITE);
                canvas.drawText(mul, badge.left + 1.2f * d, badge.bottom - 0.3f * d - textPaint.descent(), textPaint);
            }
        }
    }
}
