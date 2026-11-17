package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

/**
 * 상대 명패 아래에 놓인 격리소 판: 바이러스 8종마다 고정 칸 하나.
 * 빈칸은 점선 테두리에 흐린 코드만, 카드가 들어오면 코드만 적힌 미니 카드가 놓인다 (그림은 작아서 빼고 색·코드로 구분).
 * 같은 종류 여러 장은 오른쪽 위 대각선으로 겹쳐 쌓되 3장까지만 겹치고, 장수 숫자는 카드 밑에 적는다.
 * 카드 크기는 장수·종류 수와 상관없이 고정이라 많이 쌓여도 작아지지 않는다.
 */
public class QuarantineTrayView extends View {
    private static final Virus[] KINDS = Virus.values();
    /** 겹쳐 보여 주는 최대 장수. */
    private static final int MAX_STACK = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final DashPathEffect dash;
    private final float d;
    private final int[] counts = new int[KINDS.length];

    private float cardW, cardH, step, gap, pad, numH;
    private Shader trayShader;
    private int shaderH = -1;

    public QuarantineTrayView(Context context) {
        super(context);
        d = context.getResources().getDisplayMetrics().density;
        dash = new DashPathEffect(new float[]{2f * d, 1.6f * d}, 0);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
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
        step = Math.max(1.5f * d, cardW * 0.11f);
        gap = 1.5f * d;
        pad = 3f * d;
        numH = Math.max(7.5f * d, cardW * 0.55f);
        requestLayout();
        invalidate();
    }

    /** 판의 전체 폭(px). */
    public int trayWidthPx() {
        return Math.round(pad * 2 + KINDS.length * slotW() + (KINDS.length - 1) * gap);
    }

    private float slotW() {
        return cardW + step * (MAX_STACK - 1);
    }

    public void bind(GameView.PlayerView p) {
        boolean changed = false;
        for (int i = 0; i < KINDS.length; i++) {
            int c = p.countOf(KINDS[i]);
            if (c != counts[i]) { counts[i] = c; changed = true; }
        }
        if (changed) invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        float slotH = cardH + step * (MAX_STACK - 1) + numH;
        setMeasuredDimension(trayWidthPx(), Math.round(pad * 2 + slotH));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float radius = 5f * d;

        // 판: 명패와 같은 나무 테두리 + 어두운 바닥
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x66000000);
        r.set(1.5f * d, 2.5f * d, w - 1.5f * d, h);
        canvas.drawRoundRect(r, radius, radius, paint);
        if (shaderH != h) {
            trayShader = new LinearGradient(0, 0, 0, h, 0xFF6A4830, 0xFF3F2A1C, Shader.TileMode.CLAMP);
            shaderH = h;
        }
        paint.setShader(trayShader);
        r.set(0, 0, w, h - 2f * d);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setShader(null);
        paint.setColor(0xF00B141C);
        r.inset(2f * d, 2f * d);
        canvas.drawRoundRect(r, radius - 2f * d, radius - 2f * d, paint);

        for (int i = 0; i < KINDS.length; i++) {
            float x = pad + i * (slotW() + gap);
            drawSlot(canvas, KINDS[i], counts[i], x, pad);
        }
    }

    private void drawSlot(Canvas canvas, Virus v, int count, float x, float y) {
        float corner = 2f * d;
        float lift = step * (MAX_STACK - 1);
        float fx = x, fy = y + lift;  // 맨 앞 카드 자리 (뒷장은 오른쪽 위로)

        if (count <= 0) {
            r.set(fx, fy, fx + cardW, fy + cardH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x220D1B2E);
            canvas.drawRoundRect(r, corner, corner, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, 0.8f * d));
            paint.setPathEffect(dash);
            paint.setColor(0x66546E7A);
            canvas.drawRoundRect(r, corner, corner, paint);
            paint.setPathEffect(null);
            text.setColor(0x55B0BEC5);
            text.clearShadowLayer();
            fitText(v.code, cardW * 0.4f, cardW - 2f * d);
            canvas.drawText(v.code, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text);
            text.setTextScaleX(1f);
            return;
        }

        int face = GameColors.cardFaceColor(v);
        int layers = Math.min(count, MAX_STACK) - 1;
        for (int k = layers; k >= 1; k--) {
            r.set(fx + k * step, fy - k * step, fx + k * step + cardW, fy - k * step + cardH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(GameColors.darker(face, 0.35f + 0.15f * (layers - k)));
            canvas.drawRoundRect(r, corner, corner, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, 0.8f * d));
            paint.setColor(0xCC060C16);
            canvas.drawRoundRect(r, corner, corner, paint);
        }

        boolean danger = count >= 3;
        r.set(fx, fy, fx + cardW, fy + cardH);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(face);
        canvas.drawRoundRect(r, corner, corner, paint);

        // 코드 (카드 가운데)
        int fg = v.textColor();
        text.setColor(fg);
        if (fg == Color.WHITE) text.setShadowLayer(1.2f * d, 0f, 0.5f * d, 0xAA000000);
        else text.clearShadowLayer();
        fitText(v.code, cardW * 0.46f, cardW - 2.4f * d);
        canvas.drawText(v.code, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2f, text);
        text.setTextScaleX(1f);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(danger ? Math.max(1.5f, 1.4f * d) : Math.max(1f, 0.9f * d));
        paint.setColor(danger ? QuarantineChips.DANGER_COLOR : 0xD90A101A);
        float half = paint.getStrokeWidth() / 2f;
        canvas.drawRoundRect(r.left + half, r.top + half, r.right - half, r.bottom - half, corner, corner, paint);

        // 장수: 카드 밑에 (3장 이상은 빨간색 — 한 장 더 오면 탈락)
        text.clearShadowLayer();
        text.setColor(danger ? QuarantineChips.DANGER_COLOR : 0xFFE0E6EA);
        text.setTextSize(numH * 0.9f);
        float cx = r.centerX();  // 맨 앞 카드 바로 밑
        canvas.drawText("×" + count, cx, r.bottom + numH * 0.5f - (text.descent() + text.ascent()) / 2f, text);
    }

    /** 글자 크기를 정하고, 폭을 넘으면 가로로 눌러 맞춘다. */
    private void fitText(String s, float size, float maxW) {
        text.setTextSize(Math.max(5.5f * d, size));
        text.setTextScaleX(1f);
        float tw = text.measureText(s);
        if (tw > maxW) text.setTextScaleX(Math.max(0.7f, maxW / tw));
    }
}
