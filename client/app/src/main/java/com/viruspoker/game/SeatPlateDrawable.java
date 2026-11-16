package com.viruspoker.game;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 테이블 테두리 위에 놓인 좌석 명패.
 * 테이블과 같은 나무 테두리 + 어두운 유리판 + 테이블에 드리운 그림자로, 테이블 위에 "놓인" 물건처럼 보이게 한다.
 * 차례·응답·대상 표시는 그 위에 Glow가 덧그린다.
 */
public class SeatPlateDrawable extends Drawable {
    private static final int WOOD_LIGHT = 0xFF7A5536;
    private static final int WOOD_DARK = 0xFF4A3121;

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private Shader wood, glass;
    private int lastH = -1;

    public SeatPlateDrawable(float density) {
        this.density = density;
    }

    /** 그림자가 들어갈 아래쪽 여백 (px). 뷰 아래 패딩에 더해 준다. */
    public int shadowPx() {
        return Math.round(4f * density);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float shadow = shadowPx();
        float frame = 3f * density;
        float radius = 7f * density;
        float top = b.top, bottom = b.bottom - shadow;
        if (b.height() != lastH) {
            wood = new LinearGradient(0, top, 0, bottom, WOOD_LIGHT, WOOD_DARK, Shader.TileMode.CLAMP);
            glass = new LinearGradient(0, top, 0, bottom, 0xF2142230, 0xF2091119, Shader.TileMode.CLAMP);
            lastH = b.height();
        }
        paint.setStyle(Paint.Style.FILL);

        // 1. 테이블에 드리운 그림자
        paint.setShader(null);
        paint.setColor(0x73000000);
        r.set(b.left + 2f * density, top + shadow, b.right - 2f * density, bottom + shadow);
        canvas.drawRoundRect(r, radius, radius, paint);

        // 2. 나무 틀
        paint.setShader(wood);
        r.set(b.left, top, b.right, bottom);
        canvas.drawRoundRect(r, radius, radius, paint);

        // 3. 어두운 유리판 (안쪽)
        paint.setShader(glass);
        r.inset(frame, frame);
        float inner = Math.max(2f, radius - frame);
        canvas.drawRoundRect(r, inner, inner, paint);
        paint.setShader(null);

        // 4. 테두리 선: 바깥 어두운 선, 나무 윗면 하이라이트, 유리판 안쪽 시안 선
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(0xFF140C07);
        r.set(b.left, top, b.right, bottom);
        r.inset(0.5f * density, 0.5f * density);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setColor(0x55FFDDB5);
        canvas.drawLine(b.left + radius, top + 1.3f * density, b.right - radius, top + 1.3f * density, paint);
        paint.setColor(0x4426C6DA);
        r.set(b.left, top, b.right, bottom);
        r.inset(frame + 0.5f * density, frame + 0.5f * density);
        canvas.drawRoundRect(r, inner, inner, paint);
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
        return PixelFormat.TRANSLUCENT;
    }
}
