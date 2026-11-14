package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * 사이버 포커 테이블 바닥 매트.
 * 테이블 기본 배경 위에 미세 픽셀 격자, 팔각 이중 트랙(center 0.42 기준), 4모서리 텔레메트리 눈금, 중앙 조준선을 그린다.
 */
public class TableMatDrawable extends Drawable {
    private final float density;
    private final int baseColor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outerOct = new Path();
    private final Path innerOct = new Path();

    public TableMatDrawable(Context context, int baseColor) {
        this.density = context.getResources().getDisplayMetrics().density;
        this.baseColor = baseColor;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) return;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(baseColor);
        canvas.drawRect(bounds, paint);

        drawSubtleGrid(canvas, w, h);

        float cx = w / 2f;
        float cy = h * 0.42f;
        float rx = w * 0.43f;
        float ry = h * 0.35f;
        float chamfer = Math.min(rx, ry) * 0.25f;

        buildOctagon(outerOct, cx, cy, rx, ry, chamfer);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x18040B14);
        canvas.drawPath(outerOct, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 1.3f * density));
        paint.setColor(0x3026C6DA);
        canvas.drawPath(outerOct, paint);

        float inset = 5f * density;
        buildOctagon(innerOct, cx, cy, Math.max(8f, rx - inset), Math.max(8f, ry - inset),
                Math.max(4f, chamfer - inset * 0.6f));
        paint.setStrokeWidth(Math.max(1f, 0.9f * density));
        paint.setColor(0x1C40E0FF);
        canvas.drawPath(innerOct, paint);

        drawTelemetryTicks(canvas, cx, cy, rx, ry, chamfer);
        drawCenterReticle(canvas, cx, cy);
    }

    private void drawSubtleGrid(Canvas canvas, int w, int h) {
        float step = 24f * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(0x0B26C6DA);
        for (float x = step * 0.5f; x < w; x += step) {
            canvas.drawLine(x, 0, x, h, paint);
        }
        for (float y = step * 0.5f; y < h; y += step) {
            canvas.drawLine(0, y, w, y, paint);
        }
    }

    private static void buildOctagon(Path path, float cx, float cy, float rx, float ry, float c) {
        path.reset();
        path.moveTo(cx - rx + c, cy - ry);
        path.lineTo(cx + rx - c, cy - ry);
        path.lineTo(cx + rx, cy - ry + c);
        path.lineTo(cx + rx, cy + ry - c);
        path.lineTo(cx + rx - c, cy + ry);
        path.lineTo(cx - rx + c, cy + ry);
        path.lineTo(cx - rx, cy + ry - c);
        path.lineTo(cx - rx, cy - ry + c);
        path.close();
    }

    private void drawTelemetryTicks(Canvas canvas, float cx, float cy, float rx, float ry, float c) {
        float tick = 7f * density;
        float pad = 4f * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, 1.4f * density));
        paint.setColor(0x5240E0FF);

        float[] sx = {-1f, 1f, 1f, -1f};
        float[] sy = {-1f, -1f, 1f, 1f};
        for (int i = 0; i < 4; i++) {
            float x = cx + sx[i] * (rx + pad);
            float y = cy + sy[i] * (ry + pad);
            canvas.drawLine(x, y, x - sx[i] * tick, y, paint);
            canvas.drawLine(x, y, x, y - sy[i] * tick, paint);
        }

        // 좌우/상하 기준선 짧은 틱
        float centerTick = 5f * density;
        paint.setColor(0x3640E0FF);
        canvas.drawLine(cx - c * 0.35f, cy - ry - pad, cx + c * 0.35f, cy - ry - pad, paint);
        canvas.drawLine(cx - rx - pad, cy - centerTick, cx - rx - pad, cy + centerTick, paint);
        canvas.drawLine(cx + rx + pad, cy - centerTick, cx + rx + pad, cy + centerTick, paint);
    }

    private void drawCenterReticle(Canvas canvas, float cx, float cy) {
        float r = 14f * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(0x1840E0FF);
        canvas.drawCircle(cx, cy, r, paint);
        canvas.drawLine(cx - r * 1.4f, cy, cx - r * 0.45f, cy, paint);
        canvas.drawLine(cx + r * 0.45f, cy, cx + r * 1.4f, cy, paint);
        canvas.drawLine(cx, cy - r * 1.4f, cx, cy - r * 0.45f, paint);
        canvas.drawLine(cx, cy + r * 0.45f, cx, cy + r * 1.4f, paint);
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
