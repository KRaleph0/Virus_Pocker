package com.viruspoker.game;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.util.HashMap;
import java.util.Map;

/**
 * 픽셀 UI 스프라이트를 흐려지지 않게 9분할(모서리 고정, 가장자리·가운데만 늘림)로 그린다.
 * 모서리는 정수배(scale)로만 키워 픽셀이 뭉개지지 않게 하고, 확대는 최근접 보간(필터 끔)으로 한다.
 *
 * 팩이 없는 환경에서는 1x1 빈 이미지가 들어오므로 {@link #isAvailable()}이 false — 그때는 그리지 않는다.
 */
public final class PixelFrame {
    private static final Map<Integer, PixelFrame> CACHE = new HashMap<>();
    private static final Paint PAINT = new Paint();

    static {
        PAINT.setFilterBitmap(false);  // 최근접 보간 — 픽셀이 선명하게
        PAINT.setAntiAlias(false);
        PAINT.setDither(false);
    }

    private final Bitmap bitmap;
    /** 원본 픽셀 기준 9분할 경계 (왼·위·오른·아래). */
    private final int left, top, right, bottom;
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    private PixelFrame(Bitmap bitmap, int left, int top, int right, int bottom) {
        this.bitmap = bitmap;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    /** drawable 리소스를 원본 크기 그대로(밀도 보정 없이) 읽어 캐시한다. */
    public static PixelFrame of(Resources res, int drawableId, int left, int top, int right, int bottom) {
        PixelFrame f = CACHE.get(drawableId);
        if (f == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            f = new PixelFrame(BitmapFactory.decodeResource(res, drawableId, o), left, top, right, bottom);
            CACHE.put(drawableId, f);
        }
        return f;
    }

    /** 화면 밀도에 맞는 픽셀 확대 배수 (원본 1픽셀 → 화면 몇 픽셀). 정수라야 선명하다. */
    public static int scaleFor(Resources res) {
        return Math.max(1, Math.round(res.getDisplayMetrics().density * 1.2f));
    }

    public boolean isAvailable() {
        return bitmap != null && bitmap.getWidth() > left + right && bitmap.getHeight() > top + bottom;
    }

    /** 원본 기준 길이를 화면 픽셀로 (테두리 안쪽 여백 계산용). */
    public static float px(int sourcePixels, int scale) {
        return sourcePixels * scale;
    }

    public void draw(Canvas canvas, RectF bounds, int scale) {
        draw(canvas, bounds, scale, PAINT);
    }

    /** 캐시된 원본은 공유하되 색상은 호출한 Drawable의 Paint에만 적용한다. */
    void draw(Canvas canvas, RectF bounds, int scale, Paint paint) {
        if (!isAvailable()) return;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        float l = left * scale, t = top * scale, r = right * scale, b = bottom * scale;
        int[] sx = {0, left, w - right, w};
        int[] sy = {0, top, h - bottom, h};
        float[] dx = {bounds.left, bounds.left + l, bounds.right - r, bounds.right};
        float[] dy = {bounds.top, bounds.top + t, bounds.bottom - b, bounds.bottom};
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                src.set(sx[j], sy[i], sx[j + 1], sy[i + 1]);
                dst.set(dx[j], dy[i], dx[j + 1], dy[i + 1]);
                if (src.width() > 0 && src.height() > 0 && dst.width() > 0 && dst.height() > 0) {
                    canvas.drawBitmap(bitmap, src, dst, paint);
                }
            }
        }
    }
}
