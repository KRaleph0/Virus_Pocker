package com.viruspoker.ai.game;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 테이블 명패({@code SeatPlateDrawable})와 톤을 맞춘 전용 대사 말풍선 Drawable.
 * 반투명 다크 슬레이트 유리 바탕 + 화자 고유 컬러 액센트(얇은 테두리·좌측 포인트 바) +
 * 화자 초상화 방향을 가리키는 방향성 꼬리(Tail)를 하나의 연속 Path로 그린다.
 */
public final class SpeechBubbleDrawable extends Drawable {
    public enum Tail { BOTTOM, LEFT, RIGHT, NONE }

    private static final int GLASS_TOP = 0xF5182838;
    private static final int GLASS_BOTTOM = 0xF50C151F;
    private static final int SHADOW_COLOR = 0x6E000000;
    private static final int INNER_HIGHLIGHT = 0x26FFFFFF;
    private static final int DEFAULT_ACCENT = 0xFF4FC3F7;

    private final float d;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bubblePath = new Path();
    private final Path shadowPath = new Path();
    private final RectF body = new RectF();
    private final RectF barRect = new RectF();

    private Tail tail = Tail.BOTTOM;
    private float tailFraction = 0.5f;
    private int accentColor = DEFAULT_ACCENT;
    private Shader glassShader;
    private float lastTop = Float.NaN;
    private float lastBottom = Float.NaN;

    public SpeechBubbleDrawable(float density) {
        this.d = Math.max(1f, density);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeWidth(Math.max(1.2f, 1.25f * this.d));
        accentPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(SHADOW_COLOR);
        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeWidth(Math.max(1f, 0.9f * this.d));
        highlightPaint.setColor(INNER_HIGHLIGHT);
    }

    public int tailLengthPx() {
        return Math.round(6f * d);
    }

    public int shadowBottomPx() {
        return Math.round(2.5f * d);
    }

    /** 현재 꼬리 방향에 맞춰 텍스트가 들어가야 할 내부 패딩(px)을 채워 준다. */
    public void getTextPadding(Rect out) {
        int tailPx = tail == Tail.NONE ? 0 : tailLengthPx();
        int left = Math.round(12f * d) + (tail == Tail.LEFT ? tailPx : 0);
        int right = Math.round(10f * d) + (tail == Tail.RIGHT ? tailPx : 0);
        int top = Math.round(6f * d);
        int bottom = Math.round(6f * d) + shadowBottomPx() + (tail == Tail.BOTTOM ? tailPx : 0);
        out.set(left, top, right, bottom);
    }

    public Tail tail() {
        return tail;
    }

    public void setTail(Tail nextTail, float fraction) {
        Tail resolved = nextTail == null ? Tail.NONE : nextTail;
        float clamped = Math.max(0.14f, Math.min(0.86f, fraction));
        if (this.tail != resolved || Math.abs(this.tailFraction - clamped) > 0.01f) {
            this.tail = resolved;
            this.tailFraction = clamped;
            invalidateSelf();
        }
    }

    public void setAccentColor(int color) {
        int next = color == 0 ? DEFAULT_ACCENT : color;
        if (this.accentColor != next) {
            this.accentColor = next;
            invalidateSelf();
        }
    }

    /** 꼬리 꼭짓점의 뷰 내부 좌표(px) — 팝인 애니메이션 피벗 기준점으로 쓴다. */
    public void getTailTip(int width, int height, float[] outXY) {
        RectF b = computeBodyRect(width, height, new RectF());
        float r = cornerRadiusPx(b);
        if (tail == Tail.BOTTOM) {
            float tx = clampTailCenter(b.left + b.width() * tailFraction, b.left + r, b.right - r);
            outXY[0] = tx;
            outXY[1] = b.bottom + tailLengthPx();
        } else if (tail == Tail.LEFT) {
            float ty = clampTailCenter(b.top + b.height() * tailFraction, b.top + r, b.bottom - r);
            outXY[0] = b.left - tailLengthPx();
            outXY[1] = ty;
        } else if (tail == Tail.RIGHT) {
            float ty = clampTailCenter(b.top + b.height() * tailFraction, b.top + r, b.bottom - r);
            outXY[0] = b.right + tailLengthPx();
            outXY[1] = ty;
        } else {
            outXY[0] = width * 0.5f;
            outXY[1] = height * 0.5f;
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) return;

        computeBodyRect(bounds.width(), bounds.height(), body);
        body.offset(bounds.left, bounds.top);
        if (body.width() <= 2f || body.height() <= 2f) return;

        float r = cornerRadiusPx(body);
        buildBubblePath(bubblePath, body, r);

        // 1. 테이블에 떨어지는 은은한 그림자
        shadowPath.set(bubblePath);
        shadowPath.offset(1f * d, 2f * d);
        canvas.drawPath(shadowPath, shadowPaint);

        // 2. 반투명 다크 슬레이트 유리 바탕
        if (glassShader == null || Math.abs(body.top - lastTop) > 0.5f || Math.abs(body.bottom - lastBottom) > 0.5f) {
            glassShader = new LinearGradient(0f, body.top, 0f, body.bottom,
                    GLASS_TOP, GLASS_BOTTOM, Shader.TileMode.CLAMP);
            lastTop = body.top;
            lastBottom = body.bottom;
        }
        fillPaint.setShader(glassShader);
        canvas.drawPath(bubblePath, fillPaint);

        // 3. 상단 유리 광택선
        canvas.drawLine(body.left + r, body.top + 1.2f * d, body.right - r, body.top + 1.2f * d, highlightPaint);

        // 4. 화자 고유 컬러 좌측 포인트 바
        float barW = Math.max(2f, 2.5f * d);
        float barInsetX = 5f * d;
        float barInsetY = Math.min(body.height() * 0.25f, 5.5f * d);
        barRect.set(body.left + barInsetX, body.top + barInsetY,
                body.left + barInsetX + barW, body.bottom - barInsetY);
        accentPaint.setColor(withAlpha(accentColor, 0xEE));
        canvas.drawRoundRect(barRect, barW * 0.5f, barW * 0.5f, accentPaint);

        // 5. 절제된 화자 컬러 톤 외곽선
        strokePaint.setColor(blendBorder(accentColor));
        canvas.drawPath(bubblePath, strokePaint);
    }

    private RectF computeBodyRect(int w, int h, RectF out) {
        float inset = Math.max(1f, 0.8f * d);
        float tailPx = tail == Tail.NONE ? 0f : tailLengthPx();
        float shadowY = shadowBottomPx();
        float left = inset + (tail == Tail.LEFT ? tailPx : 0f);
        float top = inset;
        float right = w - inset - (tail == Tail.RIGHT ? tailPx : 0f);
        float bottom = h - inset - shadowY - (tail == Tail.BOTTOM ? tailPx : 0f);
        out.set(left, top, Math.max(left + 4f, right), Math.max(top + 4f, bottom));
        return out;
    }

    private float cornerRadiusPx(RectF b) {
        return Math.min(7f * d, Math.min(b.width(), b.height()) * 0.42f);
    }

    private float clampTailCenter(float desired, float minEdge, float maxEdge) {
        float half = Math.min(4.5f * d, Math.max(2f * d, (maxEdge - minEdge) * 0.25f));
        if (maxEdge - minEdge <= half * 2f) {
            return (minEdge + maxEdge) * 0.5f;
        }
        return Math.max(minEdge + half, Math.min(maxEdge - half, desired));
    }

    /** 둥근 사각형 본체와 삼각형 꼬리를 시계방향 단일 경로로 연결해 테두리가 끊기지 않게 한다. */
    private void buildBubblePath(Path path, RectF b, float r) {
        path.reset();
        float tailLen = tailLengthPx();
        float tailHalf = 4.5f * d;

        // 상단 좌 → 상단 우
        path.moveTo(b.left + r, b.top);
        path.lineTo(b.right - r, b.top);
        path.quadTo(b.right, b.top, b.right, b.top + r);

        // 우측 변 (+ RIGHT 꼬리)
        if (tail == Tail.RIGHT && b.height() > r * 2f + 4f * d) {
            float ty = clampTailCenter(b.top + b.height() * tailFraction, b.top + r, b.bottom - r);
            float half = Math.min(tailHalf, Math.min(ty - (b.top + r), (b.bottom - r) - ty));
            path.lineTo(b.right, ty - half);
            path.lineTo(b.right + tailLen, ty);
            path.lineTo(b.right, ty + half);
        }
        path.lineTo(b.right, b.bottom - r);
        path.quadTo(b.right, b.bottom, b.right - r, b.bottom);

        // 하단 변 (+ BOTTOM 꼬리)
        if (tail == Tail.BOTTOM && b.width() > r * 2f + 4f * d) {
            float tx = clampTailCenter(b.left + b.width() * tailFraction, b.left + r, b.right - r);
            float half = Math.min(tailHalf, Math.min(tx - (b.left + r), (b.right - r) - tx));
            path.lineTo(tx + half, b.bottom);
            path.lineTo(tx, b.bottom + tailLen);
            path.lineTo(tx - half, b.bottom);
        }
        path.lineTo(b.left + r, b.bottom);
        path.quadTo(b.left, b.bottom, b.left, b.bottom - r);

        // 좌측 변 (+ LEFT 꼬리)
        if (tail == Tail.LEFT && b.height() > r * 2f + 4f * d) {
            float ty = clampTailCenter(b.top + b.height() * tailFraction, b.top + r, b.bottom - r);
            float half = Math.min(tailHalf, Math.min(ty - (b.top + r), (b.bottom - r) - ty));
            path.lineTo(b.left, ty + half);
            path.lineTo(b.left - tailLen, ty);
            path.lineTo(b.left, ty - half);
        }
        path.lineTo(b.left, b.top + r);
        path.quadTo(b.left, b.top, b.left + r, b.top);
        path.close();
    }

    private static int blendBorder(int accent) {
        // 원색 네온 대신 슬레이트 톤으로 한 단계 눌러 테이블과 조화를 이룬다.
        int r = (Color.red(accent) * 7 + 0x54 * 3) / 10;
        int g = (Color.green(accent) * 7 + 0x6E * 3) / 10;
        int b = (Color.blue(accent) * 7 + 0x7A * 3) / 10;
        return Color.argb(0xB8, r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        strokePaint.setAlpha(alpha);
        accentPaint.setAlpha(alpha);
        shadowPaint.setAlpha(Math.round(alpha * (0x6E / 255f)));
        highlightPaint.setAlpha(Math.round(alpha * (0x26 / 255f)));
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        strokePaint.setColorFilter(colorFilter);
        accentPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
