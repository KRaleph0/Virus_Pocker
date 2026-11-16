package com.viruspoker.game;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.res.ResourcesCompat;

import com.viruspoker.R;

/**
 * 픽셀 UI 팩 스프라이트를 뷰 배경으로 쓰기 위한 모음 — 패널·좌석·버튼·배너와 갈무리 폰트.
 * 팩이 없는 빌드(빈 이미지)에서는 null을 돌려주므로, 부르는 쪽은 기존 단색 배경을 그대로 쓰면 된다.
 */
public final class PixelUi {
    /** 버튼 색. */
    public enum Tone { BLUE, RED, PURPLE, WHITE, GOLD, TEAL }

    /** 디지털 패널 색. */
    public enum PanelTone { BLACK, BLUE, GOLD, MUTED_BLUE }

    /** 좌석 상태. */
    public enum SeatTone { NORMAL, ACTIVE, TARGET, HOLDING }

    /** 패널 안쪽에 깔 바탕색 (스프라이트 안쪽이 투명한 디지털 패널용). */
    public static final int PANEL_FILL = 0xFF0B1014;

    private static Typeface regular;
    private static Typeface bold;

    private PixelUi() {
    }

    // ---- 폰트 ----

    public static Typeface regular(Context c) {
        if (regular == null) regular = ResourcesCompat.getFont(c, R.font.galmuri11);
        return regular;
    }

    public static Typeface bold(Context c) {
        if (bold == null) bold = ResourcesCompat.getFont(c, R.font.galmuri11_bold);
        return bold;
    }

    public static void boldText(TextView tv) {
        tv.setTypeface(bold(tv.getContext()));
    }

    // ---- 배경 ----

    /** 디지털 패널 (48x48, 모서리 장식 12픽셀). 안쪽은 바탕색으로 채운다. */
    public static Drawable panel(Resources res, PanelTone tone) {
        int id = tone == PanelTone.BLUE || tone == PanelTone.MUTED_BLUE ? R.drawable.pixel_panel_digital_blue
                : tone == PanelTone.GOLD ? R.drawable.pixel_panel_digital_gold : R.drawable.pixel_panel_digital;
        Drawable bg = drawable(res, PixelFrame.of(res, id, 12, 12, 12, 12), 3, PANEL_FILL);
        if (bg != null && tone == PanelTone.MUTED_BLUE) {
            ColorMatrix colors = new ColorMatrix();
            colors.setSaturation(0.7f);
            ColorMatrix brightness = new ColorMatrix();
            brightness.setScale(0.85f, 0.85f, 0.85f, 1f);
            colors.postConcat(brightness);
            bg.setColorFilter(new ColorMatrixColorFilter(colors));
        }
        return bg;
    }

    /** 상대 좌석 테두리 (48x48 PanelOutlined, 둥근 모서리 6픽셀). */
    public static Drawable seat(Resources res, SeatTone tone) {
        int id;
        switch (tone) {
            case ACTIVE: id = R.drawable.pixel_seat_frame_active; break;
            case TARGET: id = R.drawable.pixel_seat_frame_target; break;
            case HOLDING: id = R.drawable.pixel_seat_frame_holding; break;
            default: id = R.drawable.pixel_seat_frame; break;
        }
        return drawable(res, PixelFrame.of(res, id, 6, 6, 6, 6), 0, 0);
    }

    /** Stone 버튼 (34x18, 팔각 모서리 6픽셀): 평소 / 누름 / 비활성 상태를 한 배경으로. */
    public static Drawable button(Resources res, Tone tone) {
        int normal, pressed;
        switch (tone) {
            case RED: normal = R.drawable.pixel_btn_red; pressed = R.drawable.pixel_btn_red_pressed; break;
            case PURPLE: normal = R.drawable.pixel_btn_purple; pressed = R.drawable.pixel_btn_purple_pressed; break;
            case GOLD:
            case TEAL:
            case WHITE: normal = R.drawable.pixel_btn_white; pressed = R.drawable.pixel_btn_white_pressed; break;
            default: normal = R.drawable.pixel_btn_blue; pressed = R.drawable.pixel_btn_blue_pressed; break;
        }
        Drawable up = drawable(res, PixelFrame.of(res, normal, 6, 6, 6, 6), 0, 0);
        Drawable down = drawable(res, PixelFrame.of(res, pressed, 6, 6, 6, 6), 0, 0);
        Drawable off = drawable(res, PixelFrame.of(res, R.drawable.pixel_btn_disabled, 6, 6, 6, 6), 0, 0);
        if (up == null || down == null || off == null) return null;
        if (tone == Tone.GOLD || tone == Tone.TEAL) {
            ColorFilter palette = borderPalette(tone == Tone.GOLD ? 0xFFB9955B : 0xFF30B5A5);
            up.setColorFilter(palette);
            down.setColorFilter(palette);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, off);
        states.addState(new int[]{android.R.attr.state_pressed}, down);
        states.addState(new int[]{}, up);
        return states;
    }

    /** 검정은 0으로 보존하고 밝은 테두리만 지정 색으로 변환한다. 투명도와 명암은 유지한다. */
    private static ColorFilter borderPalette(int color) {
        float r = ((color >> 16) & 255) / 255f;
        float g = ((color >> 8) & 255) / 255f;
        float b = (color & 255) / 255f;
        return new ColorMatrixColorFilter(new float[]{
                .213f * r, .715f * r, .072f * r, 0, 0,
                .213f * g, .715f * g, .072f * g, 0, 0,
                .213f * b, .715f * b, .072f * b, 0, 0,
                0, 0, 0, 1, 0
        });
    }

    /** 창 본문 (PanelLarge 48x48: 둥근 회색 테두리 2픽셀, 안쪽 검정). */
    public static Drawable window(Resources res) {
        return drawable(res, PixelFrame.of(res, R.drawable.pixel_window_body, 3, 3, 3, 3), 0, 0);
    }

    /** 창 제목 표시줄 (GridPanel 16x16: 회색 바탕 + 밝은 회색 1픽셀 테두리 — 아래 테두리가 본문과의 경계). */
    public static Drawable windowTitle(Resources res) {
        return drawable(res, PixelFrame.of(res, R.drawable.pixel_window_titlebar, 2, 2, 2, 2), 0, 0);
    }

    /** 창 테두리 두께 (픽셀 팩 기준 2픽셀을 화면 배율로). 제목 표시줄을 테두리 안쪽에 붙일 때 쓴다. */
    public static int windowBorder(Resources res) {
        return (int) PixelFrame.px(2, PixelFrame.scaleFor(res));
    }

    /** 결과 배너 (64x15, 양 끝 화살 모양 8픽셀). */
    public static Drawable banner(Resources res, boolean red) {
        int id = red ? R.drawable.pixel_banner_red : R.drawable.pixel_banner_green;
        return drawable(res, PixelFrame.of(res, id, 8, 4, 8, 4), 0, 0);
    }

    /** 도트 리소스를 보간(블러) 없이 선명한 Nearest-Neighbor 픽셀로 그리는 Drawable. */
    public static Drawable pixelDrawable(Resources res, int drawableRes) {
        if (res == null || drawableRes == 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inScaled = false;
        Bitmap bmp = BitmapFactory.decodeResource(res, drawableRes, opts);
        if (bmp == null) return null;
        BitmapDrawable d = new BitmapDrawable(res, bmp);
        d.setFilterBitmap(false);
        d.setAntiAlias(false);
        return d;
    }

    /** 픽셀 배경을 씌운다. 팩이 없으면 아무것도 바꾸지 않고 false. */
    public static boolean apply(View v, Drawable bg) {
        if (bg == null) return false;
        v.setBackground(bg);
        v.setBackgroundTintList(null);  // 기존 스타일의 색 덧칠이 스프라이트를 물들이지 않게
        return true;
    }

    private static Drawable drawable(Resources res, PixelFrame frame, int fillInset, int fillColor) {
        if (!frame.isAvailable()) return null;
        return new FrameDrawable(frame, PixelFrame.scaleFor(res), fillInset, fillColor);
    }

    /** 9분할 스프라이트를 뷰 크기에 맞춰 그리는 배경. fillColor가 있으면 안쪽을 먼저 칠한다. */
    private static final class FrameDrawable extends Drawable {
        private final PixelFrame frame;
        private final int scale;
        private final int fillInset;
        private final Paint fill = new Paint();
        private final Paint sprite = new Paint();
        private final RectF rect = new RectF();

        FrameDrawable(PixelFrame frame, int scale, int fillInset, int fillColor) {
            this.frame = frame;
            this.scale = scale;
            this.fillInset = fillInset;
            fill.setColor(fillColor);
            sprite.setFilterBitmap(false);
            sprite.setAntiAlias(false);
            sprite.setDither(false);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (fill.getColor() != 0) {
                float in = PixelFrame.px(fillInset, scale);
                rect.set(b.left + in, b.top + in, b.right - in, b.bottom - in);
                canvas.drawRect(rect, fill);
            }
            rect.set(b);
            frame.draw(canvas, rect, scale, sprite);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            sprite.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
