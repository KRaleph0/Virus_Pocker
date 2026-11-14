package com.viruspoker.game;

import android.content.Context;
import android.os.SystemClock;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.viruspoker.R;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;

import java.util.EnumMap;
import java.util.Map;

/**
 * 카드 1장 (기본 카드 또는 익스플로잇). 픽셀 UI 테두리 + 카드 색 바탕 위에 카드 그림(48x48 픽셀아트, 있는 것만)을
 * 가운데에 정수배로 키워 얹고, 그 위에 약자·장수·이름을 쓴다. 그림이 없는 카드는 색 + 이름만.
 */
public class CardView extends View {
    private static final int BACK_COLOR = 0xFF263238;
    private static final int SELECT_COLOR = 0xFFFFEB3B;
    private static final int PLAYABLE_COLOR = 0xFF69F0AE;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Card card;  // null이면 뒷면 (exploit도 null일 때)
    private Exploit exploit;  // 익스플로잇 앞면
    private boolean selected;
    private boolean playable;
    private int count = 1;  // 같은 종류를 겹쳐 쌓은 장수 (손패 묶음 표시)

    // 픽셀 UI 카드 테두리 (Card.png 32x49: 모서리 9분할 경계 5/6/5/5, 안쪽 테두리 두께 왼2·위3·오른2·아래2)
    private final PixelFrame frameNormal;
    private final PixelFrame framePlayable;
    private final PixelFrame frameSelected;
    private final PixelFrame frameExploit;
    private final int pixelScale;
    private final RectF inner = new RectF();

    /** 카드 그림 (48x48). 없는 종류는 null. 모든 카드가 같은 그림을 쓰므로 한 번만 읽는다. */
    private static final Map<Virus, Bitmap> ART = new EnumMap<>(Virus.class);
    /** 깜빡임 둘째 장면 (You Are An Idiot의 얼굴 흑백이 뒤바뀐 그림). 없는 종류는 null. */
    private static final Map<Virus, Bitmap> BLINK = new EnumMap<>(Virus.class);
    /** 깜빡임 간격 — 눈이 피로하지 않게 느리게 (원본보다 차분하게). */
    private static final long BLINK_MS = 1500;
    private static final String PREFS = "ui";
    private static final String KEY_ANIMATED = "card_anim";
    /** 카드 애니메이션 켬/끔 (설정). 처음 쓸 때 저장값을 읽는다. */
    private static Boolean animated;
    private static final int ART_SIZE = 48;
    private final Paint artPaint = new Paint();
    private final Rect artSrc = new Rect();
    private final Rect artDst = new Rect();

    public CardView(Context context) {
        this(context, null);
    }

    public CardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(PixelUi.bold(context));
        // 카드 모양 그대로 그림자가 지도록 (손에 쥔 카드의 입체감)
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                float inset = dp(2);
                outline.setRoundRect((int) inset, (int) inset, (int) (view.getWidth() - inset),
                        (int) (view.getHeight() - inset), dp(8));
            }
        });
        setElevation(dp(3));

        frameNormal = PixelFrame.of(getResources(), R.drawable.pixel_card_frame, 5, 6, 5, 5);
        framePlayable = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_playable, 5, 6, 5, 5);
        frameSelected = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_selected, 5, 6, 5, 5);
        frameExploit = PixelFrame.of(getResources(), R.drawable.pixel_card_frame_exploit, 5, 6, 5, 5);
        pixelScale = PixelFrame.scaleFor(getResources());
    }

    private static int artRes(Virus virus) {
        switch (virus) {
            case ILOVEYOU: return R.drawable.card_art_iloveyou;
            case MEMZ: return R.drawable.card_art_memz;
            case YOU_ARE_AN_IDIOT: return R.drawable.card_art_idiot;
            default: return 0;
        }
    }

    private static int blinkRes(Virus virus) {
        return virus == Virus.YOU_ARE_AN_IDIOT ? R.drawable.card_art_idiot_blink : 0;
    }

    private Bitmap art(Virus virus) {
        if (!ART.containsKey(virus)) ART.put(virus, decode(artRes(virus)));
        return ART.get(virus);
    }

    private Bitmap blink(Virus virus) {
        if (!BLINK.containsKey(virus)) BLINK.put(virus, decode(blinkRes(virus)));
        return BLINK.get(virus);
    }

    private Bitmap decode(int res) {
        if (res == 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inScaled = false;
        return BitmapFactory.decodeResource(getResources(), res, opts);
    }

    public static boolean isAnimated(Context context) {
        if (animated == null) {
            animated = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ANIMATED, true);
        }
        return animated;
    }

    /** 설정에서 카드 애니메이션(You Are An Idiot 얼굴 깜빡임 등)을 켜고 끈다. */
    public static void setAnimated(Context context, boolean on) {
        animated = on;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ANIMATED, on).apply();
    }

    public void showFront(Card card) {
        this.card = card;
        this.exploit = null;
        invalidate();
    }

    public void showBack() {
        this.card = null;
        this.exploit = null;
        invalidate();
    }

    /** 익스플로잇 앞면 (보라 테두리). null이면 뒷면. */
    public void showExploit(Exploit kind) {
        this.card = null;
        this.exploit = kind;
        invalidate();
    }

    public Card card() {
        return card;
    }

    /** 낼 수 있는 카드 표시 (내 턴의 손패 — 하스스톤의 초록 테두리처럼). */
    public void setPlayable(boolean playable) {
        if (this.playable == playable) return;
        this.playable = playable;
        invalidate();
    }

    /** 같은 종류 n장을 한 묶음으로 보여 준다 — 뒤에 카드 두께가 비치고 장수 뱃지가 붙는다. */
    public void setCount(int count) {
        if (this.count == count) return;
        this.count = count;
        invalidate();
    }

    /** 선택 테두리만 그린다. 위치·크기 변화는 담는 쪽(HandView)이 맡는다. */
    public void setCardSelected(boolean selected) {
        if (this.selected == selected) return;
        this.selected = selected;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize((int) dp(60), widthSpec), resolveSize((int) dp(84), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = dp(2);
        float radius = dp(8);
        // 묶음이면 뒤 카드들을 오른쪽 위로 살짝 비켜 그려 두께를 보여 준다 (최대 3장분)
        int layers = exploit != null ? 0 : Math.min(Math.max(count - 1, 0), 3);
        float off = layers >= 3 ? dp(2f) : dp(2.5f);
        boolean pixel = frameNormal.isAvailable();
        for (int k = layers; k >= 1; k--) {
            rect.set(inset + k * off, inset + (layers - k) * off,
                    getWidth() - inset - (layers - k) * off, getHeight() - inset - k * off);
            if (card == null) {
                int shade = 0xFF081220;
                int dimBorder = k == layers ? 0x881C6E8C : 0xAA26A6C9;
                drawCyberBack(canvas, fill, rect, dp(1), pixel ? frameNormal : null, pixelScale,
                        shade, 0x5500E5FF, dimBorder);
                continue;
            }
            int back = darker(card.virus.color, 0.55f + 0.13f * (layers - k));
            if (pixel) {
                drawPixelFace(canvas, frameNormal, back);
            } else {
                fill.setColor(back);
                canvas.drawRoundRect(rect, radius, radius, fill);
                stroke.setStrokeWidth(dp(1));
                stroke.setColor(0x55FFFFFF);
                canvas.drawRoundRect(rect, radius, radius, stroke);
            }
        }
        rect.set(inset, inset + layers * off, getWidth() - inset - layers * off, getHeight() - inset);
        if (exploit != null) {
            drawExploit(canvas, pixel, radius);
            return;
        }

        if (card == null) {
            PixelFrame frame = selected ? frameSelected : playable ? framePlayable : frameNormal;
            int borderColor = selected ? SELECT_COLOR : playable ? PLAYABLE_COLOR : 0xFF29B6F6;
            drawCyberBack(canvas, fill, rect, dp(1), pixel ? frame : null, pixelScale,
                    0xFF0D1B2E, 0xFF00E5FF, borderColor);
            if (count > 1) {
                drawBackCountBadge(canvas);
            }
            return;
        }

        int face = card.virus.color;
        if (pixel) {
            // 상태는 테두리 색으로: 선택 = 금색, 낼 수 있음 = 파랑, 평소 = 검정
            drawPixelFace(canvas, selected ? frameSelected : playable ? framePlayable : frameNormal, face);
        } else {
            fill.setColor(face);
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStrokeWidth(selected ? dp(3) : playable ? dp(2) : dp(1));
            stroke.setColor(selected ? SELECT_COLOR : playable ? PLAYABLE_COLOR : 0x66FFFFFF);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
        // 카드 그림: 약자와 이름 사이 가운데, 픽셀이 고르게 보이도록 정수배로 확대
        Bitmap art = art(card.virus);
        Bitmap second = blink(card.virus);
        if (second != null && isAnimated(getContext())) {
            // 원본 팝업처럼 얼굴만 흑백이 번갈아 깜빡인다 (글자는 두 장면이 같다). 화면에 보이는 동안만 다시 그린다.
            long now = SystemClock.uptimeMillis();
            if ((now / BLINK_MS) % 2 == 1) art = second;
            postInvalidateDelayed(BLINK_MS - now % BLINK_MS);
        }
        if (art != null) {
            // 48x48 픽셀아트는 정수배로 또렷하게, 그보다 큰 그림(글자 그림 등)은 카드 폭에 맞춰 부드럽게
            boolean pixelArt = art.getWidth() <= ART_SIZE;
            // 글자 그림(You Are An Idiot의 문구)은 그 자체가 이름이라 아래 이름 자리까지 내려 그린다
            int size = pixelArt ? ART_SIZE * Math.max(1, (int) (rect.width() * 0.86f / ART_SIZE))
                    : Math.round(rect.width() * 0.82f);
            float centerY = rect.top + rect.height() * (pixelArt ? 0.46f : 0.62f);
            artSrc.set(0, 0, art.getWidth(), art.getHeight());
            artPaint.setFilterBitmap(!pixelArt);
            int left = Math.round(rect.centerX() - size / 2f);
            int top = Math.round(centerY - size / 2f);
            artDst.set(left, top, left + size, top + size);
            canvas.drawBitmap(art, artSrc, artDst, artPaint);
            // 그림 위에서도 글자가 읽히게 — 흰 글자는 검은 그림자, 어두운 글자(노란 카드)는 밝은 그림자
            int shadow = card.virus.textColor() == 0xFFFFFFFF ? 0xE6000000 : 0xCCFFFFFF;
            text.setShadowLayer(dp(1.5f), 0, dp(0.5f), shadow);
        } else {
            text.clearShadowLayer();
        }
        text.setColor(card.virus.textColor());
        // 왼쪽 위 모서리 코드 — 손패에서 카드가 겹쳐도 이 부분은 보인다 (실물 카드의 모서리 표시처럼)
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(rect.width() * 0.3f);
        float codeBaseline = rect.top - text.ascent() + rect.height() * 0.05f;
        canvas.drawText(card.virus.code, rect.left + rect.width() * 0.1f, codeBaseline, text);
        if (count > 1) {
            // 장수 — 코드 바로 아래 (겹쳐도 보이는 왼쪽 영역)
            text.setTextSize(rect.width() * 0.22f);
            canvas.drawText("×" + count, rect.left + rect.width() * 0.1f, codeBaseline - text.ascent() + dp(2), text);
        }
        if (art != null && art.getWidth() > ART_SIZE) return;  // 글자 그림이 이름을 대신한다
        // 전체 이름 — 아래쪽 가운데, 폭에 맞게 줄임
        text.setTextAlign(Paint.Align.CENTER);
        String name = card.virus.shortName;
        float size = rect.width() * 0.22f;
        text.setTextSize(size);
        float maxWidth = rect.width() - dp(6);
        float measured = text.measureText(name);
        if (measured > maxWidth) text.setTextSize(size * maxWidth / measured);
        canvas.drawText(name, rect.centerX(), rect.top + rect.height() * 0.78f, text);
    }

    /** 익스플로잇 앞면: 보라 테두리(지금 쓸 수 있으면 파랑), 모서리 코드, 가운데 EX, 아래 이름. */
    private void drawExploit(Canvas canvas, boolean pixel, float radius) {
        text.clearShadowLayer();
        int face = darker(exploit.color, 0.7f);
        if (pixel && frameExploit.isAvailable()) {
            drawPixelFace(canvas, playable ? framePlayable : frameExploit, face);
        } else {
            fill.setColor(face);
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStrokeWidth(playable ? dp(2) : dp(1.5f));
            stroke.setColor(playable ? PLAYABLE_COLOR : 0xFFB388FF);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(rect.width() * 0.3f);
        canvas.drawText(exploit.code, rect.left + rect.width() * 0.1f,
                rect.top - text.ascent() + rect.height() * 0.05f, text);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0x99FFFFFF);
        text.setTextSize(rect.height() * 0.2f);
        canvas.drawText("EX", rect.centerX(), rect.top + rect.height() * 0.56f, text);
        text.setColor(0xFFFFFFFF);
        float size = rect.width() * 0.2f;
        text.setTextSize(size);
        float maxWidth = rect.width() - dp(6);
        float measured = text.measureText(exploit.displayName);
        if (measured > maxWidth) text.setTextSize(size * maxWidth / measured);
        canvas.drawText(exploit.displayName, rect.centerX(), rect.top + rect.height() * 0.82f, text);
    }

    /** rect 자리에 픽셀 테두리를 그리고, 테두리 안쪽을 카드 색으로 채운다 (안쪽 검은 선 1픽셀은 남긴다). */
    private void drawPixelFace(Canvas canvas, PixelFrame frame, int fillColor) {
        frame.draw(canvas, rect, pixelScale);
        inner.set(rect.left + PixelFrame.px(3, pixelScale), rect.top + PixelFrame.px(4, pixelScale),
                rect.right - PixelFrame.px(3, pixelScale), rect.bottom - PixelFrame.px(3, pixelScale));
        fill.setColor(fillColor);
        canvas.drawRect(inner, fill);
    }

    /** 뒷면 묶음 카드(관전 손패 등) 우하단에 장수 배지를 그린다. */
    private void drawBackCountBadge(Canvas canvas) {
        String label = "×" + count;
        text.clearShadowLayer();
        text.setTextSize(Math.max(dp(9), rect.height() * 0.21f));
        text.setTextAlign(Paint.Align.CENTER);
        float tw = text.measureText(label);
        float bw = tw + dp(6);
        float bh = text.getFontSpacing() + dp(1);
        float pad = dp(4);
        inner.set(rect.right - pad - bw, rect.bottom - pad - bh, rect.right - pad, rect.bottom - pad);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xD907101C);
        canvas.drawRoundRect(inner, dp(3), dp(3), fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1));
        stroke.setColor(0xAA00E5FF);
        canvas.drawRoundRect(inner, dp(3), dp(3), stroke);
        text.setColor(0xFFE0F7FA);
        canvas.drawText(label, inner.centerX(),
                inner.centerY() - (text.descent() + text.ascent()) / 2f, text);
    }

    /**
     * 사이버 픽셀 카드 뒷면을 그린다.
     * 폭이 28dp 미만인 미니 카드에서는 9-패치 테두리가 내부를 가리지 않도록 캔버스 직선으로 LOD 처리한다.
     */
    public static void drawCyberBack(Canvas canvas, android.graphics.Paint paint, android.graphics.RectF rect,
            float dp, PixelFrame frame, int pixelScale, int bgColor, int accentColor, int borderColor) {
        boolean usePixelFrame = frame != null && frame.isAvailable() && rect.width() >= 28f * dp;
        if (usePixelFrame) {
            frame.draw(canvas, rect, pixelScale);
            float l = rect.left + PixelFrame.px(3, pixelScale);
            float t = rect.top + PixelFrame.px(4, pixelScale);
            float r = rect.right - PixelFrame.px(3, pixelScale);
            float b = rect.bottom - PixelFrame.px(3, pixelScale);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRect(l, t, r, b, paint);
            drawCyberBackDetail(canvas, paint, l, t, r, b, dp, accentColor, true);
        } else {
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRect(rect, paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            float sw = Math.max(1f, dp * 1.1f);
            paint.setStrokeWidth(sw);
            paint.setColor(borderColor);
            float half = sw / 2f;
            canvas.drawRect(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half, paint);
            drawCyberBackDetail(canvas, paint, rect.left + dp * 1.5f, rect.top + dp * 1.5f,
                    rect.right - dp * 1.5f, rect.bottom - dp * 1.5f, dp, accentColor, false);
        }
        paint.setStyle(android.graphics.Paint.Style.FILL);
    }

    private static void drawCyberBackDetail(Canvas canvas, android.graphics.Paint paint,
            float l, float t, float r, float b, float dp, int accentColor, boolean detailed) {
        float w = r - l;
        float h = b - t;
        if (w <= 2f || h <= 2f) return;
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        int rgb = accentColor & 0x00FFFFFF;

        if (detailed) {
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp * 0.75f));
            paint.setColor(0x24000000 | rgb);
            canvas.drawLine(l + w * 0.33f, t, l + w * 0.33f, b, paint);
            canvas.drawLine(l + w * 0.67f, t, l + w * 0.67f, b, paint);
            canvas.drawLine(l, t + h * 0.25f, r, t + h * 0.25f, paint);
            canvas.drawLine(l, t + h * 0.50f, r, t + h * 0.50f, paint);
            canvas.drawLine(l, t + h * 0.75f, r, t + h * 0.75f, paint);

            float outPad = dp * 2.5f;
            paint.setColor(0x88000000 | rgb);
            paint.setStrokeWidth(Math.max(1f, dp));
            canvas.drawRect(l + outPad, t + outPad, r - outPad, b - outPad, paint);

            float inPad = dp * 4.5f;
            if (w > inPad * 2 && h > inPad * 2) {
                paint.setColor(0x38000000 | rgb);
                canvas.drawRect(l + inPad, t + inPad, r - inPad, b - inPad, paint);
            }

            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(accentColor);
            float dot = Math.max(1.5f, dp * 1.5f);
            float dotPad = outPad + dp * 1.5f;
            canvas.drawRect(l + dotPad, t + dotPad, l + dotPad + dot, t + dotPad + dot, paint);
            canvas.drawRect(r - dotPad - dot, t + dotPad, r - dotPad, t + dotPad + dot, paint);
            canvas.drawRect(l + dotPad, b - dotPad - dot, l + dotPad + dot, b - dotPad, paint);
            canvas.drawRect(r - dotPad - dot, b - dotPad - dot, r - dotPad, b - dotPad, paint);
        } else {
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp * 0.7f));
            paint.setColor(0x44000000 | rgb);
            canvas.drawRect(l + dp * 0.8f, t + dp * 0.8f, r - dp * 0.8f, b - dp * 0.8f, paint);
        }

        float core = Math.min(w, h) * (detailed ? 0.16f : 0.22f);
        paint.setStyle(android.graphics.Paint.Style.FILL);
        canvas.save();
        canvas.rotate(45f, cx, cy);
        paint.setColor(accentColor);
        canvas.drawRect(cx - core, cy - core, cx + core, cy + core, paint);
        float innerCore = core * 0.45f;
        paint.setColor(0xFFD6FBFF);
        canvas.drawRect(cx - innerCore, cy - innerCore, cx + innerCore, cy + innerCore, paint);
        canvas.restore();
    }

    private static int darker(int color, float factor) {
        int r = (int) (((color >> 16) & 0xFF) * factor);
        int g = (int) (((color >> 8) & 0xFF) * factor);
        int b = (int) ((color & 0xFF) * factor);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
