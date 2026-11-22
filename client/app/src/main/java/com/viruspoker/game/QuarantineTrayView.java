package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

/**
 * 상대 명패 아래에 놓인 격리소 판.
 * 격리된 종류만 바이러스 고정 순서대로 칸을 만들고(빈 종류는 건너뜀), 종류가 늘 때마다
 * 판이 가운데 기준으로 양옆으로 늘어난다. 아직 하나도 없으면 판을 그리지 않고(투명), 첫 장이 오면 나타난다.
 * 5종 이상 모이면 판 오른쪽 끝에 하이랜더 진행도(5/8)를 적는다.
 * 칸에는 코드만 적힌 미니 카드가 놓인다 (그림은 작아서 빼고 색·코드로 구분).
 * 같은 종류 여러 장은 새 카드가 오른쪽 아래로 비켜 올라가는 계단식으로 3장까지 겹쳐 쌓고,
 * 장수 숫자는 카드 밑에 적는다. 카드가 새로 들어오면 앞 카드 자리에서 미끄러져 내려앉는다.
 * 카드 크기는 장수·종류 수와 상관없이 고정이라 많이 쌓여도 작아지지 않는다.
 * 뷰 폭은 판이 가장 길 때(8칸)로 고정하고 판은 그 안 가운데에 그려, 판이 늘어나도 좌석 자리가 흔들리지 않는다.
 */
public class QuarantineTrayView extends View {
    private static final Virus[] KINDS = Virus.values();
    /** 겹쳐 보여 주는 최대 장수. */
    private static final int MAX_STACK = 3;
    /** 하이랜더 진행도를 적기 시작하는 종류 수. */
    private static final int HIGHLANDER_SHOW_FROM = 5;
    private static final long DROP_MS = 260;
    private static final long GROW_MS = 220;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float d;
    private final int[] counts = new int[KINDS.length];
    /** 칸별로 새 카드가 내려앉기 시작한 시각 (uptime ms, 0이면 연출 없음). */
    private final long[] dropStart = new long[KINDS.length];
    private boolean bound;

    /** 판이 늘어나는/줄어드는 연출: 시작 시각과 그때 보이던 판 좌우·칸 위치 (뷰 기준 px, 칸이 없던 종류는 NaN). */
    private long growStart;
    private float fromL, fromR;
    private final float[] fromX = new float[KINDS.length];
    /** 마지막으로 그린 판 좌우·칸 위치. */
    private float lastL, lastR;
    /** 판 불투명도 (0장이면 0): 마지막으로 그린 값과 연출 시작값. */
    private float lastAlpha, fromAlpha;
    private final float[] lastX = new float[KINDS.length];
    private boolean drawnOnce;

    private float cardW, cardH, stepX, stepY, gap, pad, numH;
    private Shader trayShader;
    private int shaderH = -1;

    public QuarantineTrayView(Context context) {
        super(context);
        d = context.getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        java.util.Arrays.fill(lastX, Float.NaN);
        java.util.Arrays.fill(fromX, Float.NaN);
        setCardWidthDp(16);
    }

    /** 인원수별 카드 폭(dp). 위쪽 좌석끼리 판이 부딪히지 않는 크기로 고른다. */
    public static int cardWidthDpFor(int numPlayers) {
        switch (numPlayers) {
            case 2: return 17;
            case 3: return 15;
            case 4: return 15;
            case 5: return 14;
            default: return 13;
        }
    }

    public void setCardWidthDp(int widthDp) {
        cardW = widthDp * d;
        cardH = Math.round(cardW * 1.4f);
        stepX = Math.max(2f * d, cardW * 0.2f);
        stepY = Math.max(1.5f * d, cardH * 0.11f);
        gap = 1.5f * d;
        pad = 2.5f * d;
        numH = Math.max(7.5f * d, cardW * 0.55f);
        requestLayout();
        invalidate();
    }

    /** 판이 가장 길 때(8칸)의 폭(px) = 이 뷰의 폭. */
    public int trayWidthPx() {
        return Math.round(pad * 2 + KINDS.length * slotW() + (KINDS.length - 1) * gap);
    }

    private float slotW() {
        return cardW + stepX * (MAX_STACK - 1);
    }

    private float labelW() {
        return slotW();
    }

    /** 하이랜더 진행도 표시: 5~7종 (8종이면 이미 패배). */
    private static boolean showsHighlander(int kinds) {
        return kinds >= HIGHLANDER_SHOW_FROM && kinds < KINDS.length;
    }

    /** 칸 수와 진행도 표시 여부에 따른 판 폭. */
    private float boardW(int kinds) {
        int n = Math.max(1, kinds);
        return pad * 2 + n * slotW() + (n - 1) * gap + (showsHighlander(kinds) ? gap + labelW() : 0f);
    }

    private float boardLeft(int kinds) {
        int w = getWidth() > 0 ? getWidth() : trayWidthPx();
        return (w - boardW(kinds)) / 2f;
    }

    /** 격리된 종류 수 (extra는 아직 없지만 곧 들어올 종류로 친다, -1이면 없음). */
    private int kindsWith(int extra) {
        int n = 0;
        for (int i = 0; i < KINDS.length; i++) {
            if (counts[i] > 0 || i == extra) n++;
        }
        return n;
    }

    /** 고정 순서에서 빈 종류를 건너뛴 칸 번호. */
    private int slotIndex(int kind, int extra) {
        int k = 0;
        for (int i = 0; i < kind; i++) {
            if (counts[i] > 0 || i == extra) k++;
        }
        return k;
    }

    private float slotX(int kind, int extra) {
        return boardLeft(kindsWith(extra)) + pad + slotIndex(kind, extra) * (slotW() + gap);
    }

    public void bind(GameView.PlayerView p) {
        boolean changed = false;
        boolean layoutChanged = false;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < KINDS.length; i++) {
            int c = p.countOf(KINDS[i]);
            if ((c > 0) != (counts[i] > 0)) layoutChanged = true;
            if (c != counts[i]) {
                // 처음 그릴 때(판 시작·화면 복귀)는 연출 없이 바로 놓는다
                dropStart[i] = bound && c > counts[i] ? now : 0L;
                counts[i] = c;
                changed = true;
            }
        }
        if (layoutChanged && bound && drawnOnce) startGrow(now);
        bound = true;
        if (changed) invalidate();
    }

    /** 관전 시점 전환으로 슬롯을 재매핑할 때 이전 격리소 배치·애니메이션 상태를 초기화해 즉시 스냅한다. */
    public void snapReset() {
        bound = false;
        drawnOnce = false;
        growStart = 0L;
        java.util.Arrays.fill(counts, 0);
        java.util.Arrays.fill(dropStart, 0L);
        java.util.Arrays.fill(lastX, Float.NaN);
        java.util.Arrays.fill(fromX, Float.NaN);
        lastL = lastR = fromL = fromR = 0f;
        lastAlpha = fromAlpha = 0f;
        invalidate();
    }

    /** 지금 보이는 판·칸 위치에서 새 배치로 미끄러지게 한다. */
    private void startGrow(long now) {
        fromL = lastL;
        fromR = lastR;
        fromAlpha = lastAlpha;
        System.arraycopy(lastX, 0, fromX, 0, KINDS.length);
        growStart = now;
    }

    /** 맨 위 카드 1장을 미리 들어낸다 (핫픽스로 집어 드는 순간). 실제 상태는 다음 bind에서 맞춰진다. */
    public void peel(Virus v) {
        int i = v.ordinal();
        if (counts[i] > 0) {
            if (counts[i] == 1 && drawnOnce) startGrow(SystemClock.uptimeMillis());
            counts[i]--;
            dropStart[i] = 0L;
            invalidate();
        }
    }

    /**
     * 이 종류의 맨 위 카드 자리 (뷰 기준 px). 카드가 날아갈 목표·이펙트 위치.
     * 아직 없는 종류면 들어온 뒤 판이 늘어났을 때의 칸 자리를 돌려준다.
     */
    public void topCardRect(Virus v, RectF out) {
        topCardRect(v, out, true);
    }

    /** @param incoming true면 카드 1장이 더 들어온 뒤의 맨 위 자리, false면 지금 맨 위 자리 (카드가 떠나는 곳). */
    public void topCardRect(Virus v, RectF out, boolean incoming) {
        int i = v.ordinal();
        // 칸 가운데에 모인 묶음의 맨 위 자리 (들어오는 중이면 1장 더 쌓인 뒤 기준)
        int after = Math.max(1, Math.min(counts[i] + (incoming ? 1 : 0), MAX_STACK));
        float slack = (MAX_STACK - after) / 2f;
        int j = after - 1;
        float x = slotX(i, counts[i] > 0 ? -1 : i) + (slack + j) * stepX;
        float y = pad + (slack + j) * stepY;
        out.set(x, y, x + cardW, y + cardH);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        float slotH = cardH + stepY * (MAX_STACK - 1) + numH;
        setMeasuredDimension(trayWidthPx(), Math.round(pad * 2 + slotH));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int h = getHeight();
        float radius = 5f * d;
        long now = SystemClock.uptimeMillis();
        boolean animating = false;

        int kinds = kindsWith(-1);
        float L = boardLeft(kinds), R = L + boardW(kinds);
        float g = 1f;
        if (growStart > 0) {
            g = Math.min(1f, (now - growStart) / (float) GROW_MS);
            if (g >= 1f) growStart = 0L;
            else animating = true;
        }
        float ge = 1f - (1f - g) * (1f - g);
        if (g < 1f) {
            L = fromL + (L - fromL) * ge;
            R = fromR + (R - fromR) * ge;
        }
        float alpha = kinds > 0 ? 1f : 0f;
        if (g < 1f) alpha = fromAlpha + (alpha - fromAlpha) * ge;
        lastL = L;
        lastR = R;
        lastAlpha = alpha;
        if (alpha <= 0f) {
            // 0장: 판을 그리지 않는다 (명패만 보이게)
            drawnOnce = true;
            if (animating) postInvalidateOnAnimation();
            return;
        }
        int layer = alpha < 1f ? canvas.saveLayerAlpha(L - d, 0, R + d, h, Math.round(255 * alpha)) : -1;

        // 판: 명패와 같은 나무 테두리 + 어두운 바닥
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x66000000);
        r.set(L + 1.5f * d, 2.5f * d, R - 1.5f * d, h);
        canvas.drawRoundRect(r, radius, radius, paint);
        if (shaderH != h) {
            trayShader = new LinearGradient(0, 0, 0, h, 0xFF6A4830, 0xFF3F2A1C, Shader.TileMode.CLAMP);
            shaderH = h;
        }
        paint.setShader(trayShader);
        r.set(L, 0, R, h - 2f * d);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setShader(null);
        paint.setColor(0xF00B141C);
        r.inset(2f * d, 2f * d);
        canvas.drawRoundRect(r, radius - 2f * d, radius - 2f * d, paint);


        for (int i = 0; i < KINDS.length; i++) {
            if (counts[i] <= 0) {
                lastX[i] = Float.NaN;
                continue;
            }
            float x = slotX(i, -1);
            // 원래 있던 칸은 이전 자리에서 미끄러지고, 새로 생긴 칸은 제자리에서 내려앉는다
            if (g < 1f && !Float.isNaN(fromX[i])) x = fromX[i] + (x - fromX[i]) * ge;
            lastX[i] = x;
            float t = 1f;
            if (dropStart[i] > 0) {
                t = Math.min(1f, (now - dropStart[i]) / (float) DROP_MS);
                if (t >= 1f) dropStart[i] = 0L;
                else animating = true;
            }
            drawSlot(canvas, KINDS[i], counts[i], x, pad, t);
        }

        if (showsHighlander(kinds)) drawHighlander(canvas, kinds, R, ge);
        if (layer >= 0) canvas.restoreToCount(layer);

        drawnOnce = true;
        if (animating) postInvalidateOnAnimation();
    }

    /** 하이랜더 진행도 (판 오른쪽 끝): "5/8" + 작은 "종류". 7종이면 빨간색 (한 종류 더 오면 탈락). */
    private void drawHighlander(Canvas canvas, int kinds, float right, float fade) {
        boolean last = kinds == KINDS.length - 1;
        int alpha = Math.round(255 * fade);
        String s = kinds + "/" + KINDS.length;
        float cx = right - pad - labelW() / 2f;
        float cy = pad + (cardH + stepY * (MAX_STACK - 1)) / 2f;
        text.clearShadowLayer();
        fitText(s, numH * 1.05f, labelW() - d);
        text.setColor(last ? QuarantineChips.DANGER_COLOR : 0xFFFFC857);
        text.setAlpha(alpha);
        canvas.drawText(s, cx, cy - (text.descent() + text.ascent()) / 2f, text);
        text.setTextScaleX(1f);
        text.setTextSize(numH * 0.7f);
        text.setColor(last ? QuarantineChips.DANGER_COLOR : 0xB3FFC857);
        text.setAlpha(alpha);
        canvas.drawText("종류", cx, cy + numH * 1.15f, text);
        text.setAlpha(255);
    }

    /** @param t 새 카드 내려앉기 진행도 (0~1, 1이면 제자리). */
    private void drawSlot(Canvas canvas, Virus v, int count, float x, float y, float t) {
        float corner = 2f * d;
        int face = GameColors.cardFaceColor(v);
        boolean danger = count >= 3;
        int shown = Math.min(count, MAX_STACK);
        // 감속 곡선: 빠르게 와서 살짝 늦춰 내려앉는다
        float e = 1f - (1f - t) * (1f - t);
        // 쌓인 카드 묶음을 칸 가운데에 둔다 (1장이면 칸 정중앙). 새 장이 오면 묶음이 반 칸씩 비켜 간다
        float slack = (MAX_STACK - shown) / 2f;
        if (t < 1f && shown > 1 && count <= MAX_STACK) {
            slack = (MAX_STACK - (shown - 1)) / 2f + (slack - (MAX_STACK - (shown - 1)) / 2f) * e;
        }
        x += slack * stepX;
        y += slack * stepY;

        for (int j = 0; j < shown; j++) {
            boolean top = j == shown - 1;
            float cx = x + j * stepX, cy = y + j * stepY;
            int alpha = 255;
            if (top && t < 1f) {
                // 앞 카드 자리(첫 장이면 위쪽)에서 미끄러져 온다
                float sx = j > 0 ? x + (j - 1) * stepX : cx;
                float sy = j > 0 ? y + (j - 1) * stepY - cardH * 0.25f : cy - cardH * 0.45f;
                cx = sx + (cx - sx) * e;
                cy = sy + (cy - sy) * e;
                alpha = Math.round(255 * Math.min(1f, t * 2.2f));
            }
            r.set(cx, cy, cx + cardW, cy + cardH);

            // 밑장은 조금 어둡게, 맨 위 장은 원색
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(top ? face : GameColors.darker(face, 0.78f - 0.12f * (shown - 2 - j)));
            paint.setAlpha(alpha);
            canvas.drawRoundRect(r, corner, corner, paint);

            if (top) {
                int fg = v.textColor();
                text.setColor(fg);
                text.setAlpha(alpha);
                if (fg == Color.WHITE) text.setShadowLayer(1.2f * d, 0f, 0.5f * d, 0xAA000000);
                else text.clearShadowLayer();
                fitText(v.code, cardW * 0.46f, cardW - 2.4f * d);
                canvas.drawText(v.code, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text);
                text.setTextScaleX(1f);
            }

            paint.setStyle(Paint.Style.STROKE);
            boolean red = top && danger;
            paint.setStrokeWidth(red ? Math.max(1.5f, 1.4f * d) : Math.max(1f, 0.9f * d));
            paint.setColor(red ? QuarantineChips.DANGER_COLOR : 0xE6060C16);
            paint.setAlpha(alpha);
            float half = paint.getStrokeWidth() / 2f;
            canvas.drawRoundRect(r.left + half, r.top + half, r.right - half, r.bottom - half, corner, corner, paint);
        }

        // 장수: 칸 맨 밑, 맨 위 카드 자리 아래 (3장 이상은 빨간색 — 한 장 더 오면 탈락)
        text.clearShadowLayer();
        text.setColor(danger ? QuarantineChips.DANGER_COLOR : 0xFFE0E6EA);
        text.setTextSize(numH * 0.9f);
        float numX = x - slack * stepX + slotW() / 2f;  // 칸 가운데
        float numTop = y - slack * stepY + stepY * (MAX_STACK - 1) + cardH;
        canvas.drawText("×" + count, numX, numTop + numH * 0.5f - (text.descent() + text.ascent()) / 2f, text);
    }

    /** 글자 크기를 정하고, 폭을 넘으면 가로로 눌러 맞춘다. */
    private void fitText(String s, float size, float maxW) {
        text.setTextSize(Math.max(5.5f * d, size));
        text.setTextScaleX(1f);
        float tw = text.measureText(s);
        if (tw > maxW) text.setTextScaleX(Math.max(0.7f, maxW / tw));
    }
}
