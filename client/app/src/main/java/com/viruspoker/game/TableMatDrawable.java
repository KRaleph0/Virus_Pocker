package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 1인칭 원근 사다리꼴 사이버 포커 테이블 매트.
 * 상단 여백(0~0.082h)을 바깥 어두운 공간(#070C13)으로 비워 상단 HUD와 레일 충돌을 없애고,
 * 북쪽 원근 변(0.082h)에서 남쪽 전면 플레이어 레일(0.775h~0.988h)까지 하나의 연속된 테이블로 이어
 * 상대 좌석과 내 손패/프로필/익스플로잇이 같은 테이블 위에 놓이도록 그린다.
 */
public class TableMatDrawable extends Drawable {
    private static final int OUTER_SPACE_COLOR = 0xFF070C13;
    private static final int APRON_COLOR = 0xFF0B1622;
    private static final int APRON_RIM_COLOR = 0xFF1A3146;
    private static final int[] BOARD_SPOTLIGHT = {0xFF1C354C, 0xFF112334, 0xFF0A1520};
    private static final float[] BOARD_STOPS = {0.0f, 0.58f, 1.0f};

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tablePath = new Path();
    private final Path innerPath = new Path();
    private final RectF arenaRect = new RectF();
    private RadialGradient boardShader;
    private int lastW = -1;
    private int lastH = -1;
    private float lastShaderY = -1f;
    private float arenaCenterY = -1f;

    public TableMatDrawable(Context context, int baseColor) {
        this.density = context.getResources().getDisplayMetrics().density;
    }

    /** 실제 centerPanel 정중앙 y(px)와 아레나 링·조명 중심을 1px 오차 없이 동기화한다. */
    public void setArenaCenterY(float centerY) {
        if (Math.abs(this.arenaCenterY - centerY) >= 0.5f) {
            this.arenaCenterY = centerY;
            invalidateSelf();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) return;

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(OUTER_SPACE_COLOR);
        canvas.drawRect(bounds, paint);

        float cx = w * 0.5f;
        float arenaY = arenaCenterY > 0f ? arenaCenterY : h * 0.44f;

        float farTopY = h * 0.086f;
        float farHalfW = w * 0.355f;
        float shoulderY = h * 0.205f;
        float shoulderHalfW = w * 0.468f;
        float feltBottomY = h * 0.775f;
        float joinHalfW = w * 0.491f;
        float southBotY = h * 0.990f;
        float southHalfW = w * 0.496f;

        if (boardShader == null || w != lastW || h != lastH || Math.abs(arenaY - lastShaderY) >= 0.5f) {
            float radius = Math.max(w * 0.56f, h * 0.58f);
            boardShader = new RadialGradient(cx, arenaY, Math.max(1f, radius),
                    BOARD_SPOTLIGHT, BOARD_STOPS, Shader.TileMode.CLAMP);
            lastW = w;
            lastH = h;
            lastShaderY = arenaY;
        }

        buildTrapezoid(tablePath, cx,
                farTopY, farHalfW,
                shoulderY, shoulderHalfW,
                feltBottomY, joinHalfW,
                southBotY, southHalfW);

        // 1. 연속 사다리꼴 내측 펠트 스포트라이트
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(boardShader);
        canvas.drawPath(tablePath, paint);
        paint.setShader(null);

        // 2. 사다리꼴 내부 클리핑 영역에 원근 펠트 선과 남쪽 전면 플레이어 레일(apron) 결합
        canvas.save();
        canvas.clipPath(tablePath);
        drawPerspectiveFeltLines(canvas, cx, farTopY, feltBottomY, southHalfW, w);
        drawSouthPlayerApron(canvas, w, feltBottomY, southBotY);
        canvas.restore();

        // 3. 내측 보조 트랙 · 외곽 메탈 베젤 · 네온 리벳
        float insetX = 5f * density;
        float insetY = 4f * density;
        buildTrapezoid(innerPath, cx,
                farTopY + insetY, Math.max(20f, farHalfW - insetX),
                shoulderY + insetY * 0.5f, Math.max(20f, shoulderHalfW - insetX),
                feltBottomY, Math.max(20f, joinHalfW - insetX),
                southBotY - insetY, Math.max(20f, southHalfW - insetX));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(0x2E40E0FF);
        canvas.drawPath(innerPath, paint);

        drawBezelAndRivets(canvas, cx, farTopY, farHalfW, shoulderY, shoulderHalfW, feltBottomY, joinHalfW);

        // 4. centerPanel과 정합되는 중앙 아레나 링 & 레티클
        drawArenaRing(canvas, cx, arenaY, w, h);
        drawCenterReticle(canvas, cx, arenaY);
    }

    private void drawPerspectiveFeltLines(Canvas canvas, float cx, float farTopY,
            float feltBottomY, float southHalfW, int w) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 0.8f * density));
        paint.setColor(0x1626C6DA);

        // 윗쪽으로 수렴하는 원근 종선
        float vanishY = -feltBottomY * 0.55f;
        float[] spread = {-0.88f, -0.58f, -0.29f, 0f, 0.29f, 0.58f, 0.88f};
        for (float factor : spread) {
            float endX = cx + southHalfW * factor;
            float t = (farTopY - vanishY) / (feltBottomY - vanishY);
            float startX = cx + (endX - cx) * t;
            canvas.drawLine(startX, farTopY, endX, feltBottomY, paint);
        }

        // 아래로 갈수록 간격이 넓어지는 원근 횡선
        float[] depths = {0.16f, 0.36f, 0.58f, 0.82f};
        float spanY = feltBottomY - farTopY;
        for (float d : depths) {
            float y = farTopY + spanY * d;
            canvas.drawLine(0f, y, w, y, paint);
        }
    }

    private void drawSouthPlayerApron(Canvas canvas, int w, float feltBottomY, float southBotY) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(APRON_COLOR);
        canvas.drawRect(0f, feltBottomY, w, southBotY, paint);

        // 펠트와 전면 쿠션 레일을 나누는 입체 턱과 은은한 시안 경계선
        paint.setColor(APRON_RIM_COLOR);
        canvas.drawRect(0f, feltBottomY, w, feltBottomY + 2.5f * density, paint);
        paint.setColor(0x4026C6DA);
        canvas.drawRect(0f, feltBottomY, w, feltBottomY + Math.max(1f, density), paint);
    }

    private void drawBezelAndRivets(Canvas canvas, float cx,
            float farTopY, float farHalfW,
            float shoulderY, float shoulderHalfW,
            float feltBottomY, float joinHalfW) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, 4.2f * density));
        paint.setColor(0xFF182E40);
        canvas.drawPath(tablePath, paint);

        paint.setStrokeWidth(Math.max(1.2f, 1.5f * density));
        paint.setColor(0x6426C6DA);
        canvas.drawPath(tablePath, paint);

        float halfRivet = 1.4f * density;
        float[] vx = {
                cx - farHalfW, cx + farHalfW,
                cx + shoulderHalfW, cx + joinHalfW,
                cx - joinHalfW, cx - shoulderHalfW
        };
        float[] vy = {
                farTopY, farTopY,
                shoulderY, feltBottomY,
                feltBottomY, shoulderY
        };
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x9940E0FF);
        for (int i = 0; i < vx.length; i++) {
            canvas.drawRect(vx[i] - halfRivet, vy[i] - halfRivet,
                    vx[i] + halfRivet, vy[i] + halfRivet, paint);
        }
    }

    private void drawArenaRing(Canvas canvas, float cx, float cy, int w, int h) {
        float ringRx = Math.min(w * 0.30f, 166f * density);
        float ringRy = Math.min(h * 0.135f, 48f * density);
        if (ringRx <= 12f * density || ringRy <= 12f * density) return;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.1f, 1.4f * density));
        paint.setColor(0x3240E0FF);
        arenaRect.set(cx - ringRx, cy - ringRy, cx + ringRx, cy + ringRy);
        canvas.drawRoundRect(arenaRect, ringRy * 0.55f, ringRy * 0.55f, paint);

        float pad = 4f * density;
        paint.setStrokeWidth(Math.max(1f, 0.8f * density));
        paint.setColor(0x1A40E0FF);
        arenaRect.inset(pad, pad);
        canvas.drawRoundRect(arenaRect, Math.max(4f, ringRy * 0.55f - pad),
                Math.max(4f, ringRy * 0.55f - pad), paint);

        float arm = 10f * density;
        float bxL = cx - ringRx - 6f * density;
        float bxR = cx + ringRx + 6f * density;
        float byT = cy - ringRy * 0.42f;
        float byB = cy + ringRy * 0.42f;
        paint.setStrokeWidth(Math.max(1.1f, 1.3f * density));
        paint.setColor(0x4840E0FF);
        canvas.drawLine(bxL, byT, bxL + arm, byT, paint);
        canvas.drawLine(bxL, byT, bxL, byB, paint);
        canvas.drawLine(bxL, byB, bxL + arm, byB, paint);
        canvas.drawLine(bxR, byT, bxR - arm, byT, paint);
        canvas.drawLine(bxR, byT, bxR, byB, paint);
        canvas.drawLine(bxR, byB, bxR - arm, byB, paint);
    }

    private void drawCenterReticle(Canvas canvas, float cx, float cy) {
        float r = 14f * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(0x2840E0FF);
        canvas.drawCircle(cx, cy, r, paint);
        canvas.drawLine(cx - r * 1.4f, cy, cx - r * 0.45f, cy, paint);
        canvas.drawLine(cx + r * 0.45f, cy, cx + r * 1.4f, cy, paint);
        canvas.drawLine(cx, cy - r * 1.4f, cx, cy - r * 0.45f, paint);
        canvas.drawLine(cx, cy + r * 0.45f, cx, cy + r * 1.4f, paint);
    }

    private static void buildTrapezoid(Path path, float cx,
            float y0, float hw0,
            float y1, float hw1,
            float y2, float hw2,
            float y3, float hw3) {
        path.reset();
        path.moveTo(cx - hw0, y0);
        path.lineTo(cx + hw0, y0);
        path.lineTo(cx + hw1, y1);
        path.lineTo(cx + hw2, y2);
        path.lineTo(cx + hw3, y3);
        path.lineTo(cx - hw3, y3);
        path.lineTo(cx - hw2, y2);
        path.lineTo(cx - hw1, y1);
        path.close();
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
