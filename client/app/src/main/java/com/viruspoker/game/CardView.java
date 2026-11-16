package com.viruspoker.game;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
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
 * 카드 1장 (기본 카드 또는 익스플로잇).
 * 앞면은 선명한 원색 바탕 위에 좌상단 코드·묶음 장수, 중앙 픽셀 일러스트(48×48 PNG 또는 16×16 아웃라인 도트 스티커),
 * 하단 굵은 카드 이름으로 그리며, 뒷면은 사이버 회로 픽셀 카드 뒷면으로 그린다.
 */
public class CardView extends View {
    private static final int SELECT_COLOR = 0xFFFFEB3B;
    private static final int PLAYABLE_COLOR = 0xFF69F0AE;
    private static final int DARK_SHADOW_COLOR = 0xCC060C12;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint();
    private final RectF rect = new RectF();
    private final RectF inner = new RectF();
    private final RectF artRect = new RectF();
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

    /** 카드 그림 (48x48 / 137x100). 없는 종류는 null. 모든 카드가 같은 그림을 쓰므로 한 번만 읽는다. */
    private static final Map<Virus, Bitmap> ART = new EnumMap<>(Virus.class);
    /** 깜빡임 둘째 장면 (You Are An Idiot의 얼굴 흑백이 뒤바뀐 그림). 없는 종류는 null. */
    private static final Map<Virus, Bitmap> BLINK = new EnumMap<>(Virus.class);
    /** 깜빡임 간격 — 눈이 피로하지 않게 느리게. */
    private static final long BLINK_MS = 1500;
    private static final String PREFS = "ui";
    private static final String KEY_ANIMATED = "card_anim";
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
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(PixelUi.bold(context));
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

    /** 카드 그림(PNG)이 있는 바이러스면 그 그림, 없으면 null. 격리소 미니카드도 같은 그림을 쓴다. */
    static Bitmap artFor(android.content.res.Resources res, Virus virus) {
        if (!ART.containsKey(virus)) {
            int id = artRes(virus);
            Bitmap b = null;
            if (id != 0) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inScaled = false;
                b = BitmapFactory.decodeResource(res, id, opts);
            }
            ART.put(virus, b);
        }
        return ART.get(virus);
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

    /** 낼 수 있는 카드 표시 (내 턴의 손패 — 초록 테두리). */
    public void setPlayable(boolean playable) {
        if (this.playable == playable) return;
        this.playable = playable;
        invalidate();
    }

    /** 같은 종류 n장을 한 묶음으로 보여 준다 — 뒤에 카드 두께가 비치고 장수 배지가 붙는다. */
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
            int stackFace = GameColors.cardFaceColor(card.virus);
            int back = GameColors.darker(stackFace, 0.55f + 0.13f * (layers - k));
            drawCardSurface(canvas, frameNormal, back, pixel, 0x55FFFFFF, 1f, radius);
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

        drawVirusFront(canvas, pixel, radius);
    }

    private void drawVirusFront(Canvas canvas, boolean pixel, float radius) {
        boolean isIdiot = card.virus == Virus.YOU_ARE_AN_IDIOT;
        int faceColor = isIdiot ? GameColors.darker(card.virus.color, 0.94f)
                : GameColors.cardFaceColor(card.virus);
        int fg = card.virus.textColor();
        boolean useShadow = !isIdiot;
        int borderColor = selected ? SELECT_COLOR : playable ? PLAYABLE_COLOR : 0x66FFFFFF;
        float strokeDp = selected ? 3f : playable ? 2f : 1f;
        PixelFrame stateFrame = selected ? frameSelected : playable ? framePlayable : frameNormal;

        drawCardSurface(canvas, stateFrame, faceColor, pixel, borderColor, strokeDp, radius);
        drawTopCodeAndCount(canvas, card.virus.code, fg, useShadow, null);

        Bitmap art = art(card.virus);
        Bitmap second = blink(card.virus);
        if (second != null && isAnimated(getContext())) {
            long now = SystemClock.uptimeMillis();
            if ((now / BLINK_MS) % 2 == 1) art = second;
            postInvalidateDelayed(BLINK_MS - now % BLINK_MS);
        }

        if (isIdiot) {
            drawIdiotFront(canvas, art);
            return;
        }

        updateArtRect();
        if (art != null && art.getWidth() <= ART_SIZE) {
            int size = Math.round(Math.min(inner.width() * 0.60f, inner.height() * 0.41f));
            drawBitmapCentered(canvas, art, artRect.centerX(), artRect.centerY(), size, size, false);
        } else {
            CardPixelArt.drawVirusEmblem(canvas, dotPaint, artRect, card.virus);
        }
        drawBottomTitle(canvas, card.virus.shortName, fg, 0.20f);
    }

    /** You Are An Idiot는 밝은 노랑 바탕에 검은 잉크 코드·장수와 깜빡이는 얼굴 아트를 유지한다. */
    private void drawIdiotFront(Canvas canvas, Bitmap art) {
        if (art != null) {
            int sizeW = Math.round(inner.width() * 0.90f);
            int sizeH = Math.round(sizeW * (float) art.getHeight() / Math.max(1, art.getWidth()));
            float centerY = inner.top + inner.height() * 0.65f;
            drawBitmapCentered(canvas, art, rect.centerX(), centerY, sizeW, sizeH, true);
        }
    }

    /** 익스플로잇 앞면: 보라/파랑 원색 바탕 + EX 태그 + 다크 아웃라인 도트 엠블럼 + 굵은 타이틀. */
    private void drawExploit(Canvas canvas, boolean pixel, float radius) {
        int faceColor = GameColors.darker(exploit.color, 0.82f);
        PixelFrame stateFrame = playable ? framePlayable : frameExploit;
        int borderColor = playable ? PLAYABLE_COLOR : 0xFFB388FF;

        drawCardSurface(canvas, stateFrame.isAvailable() ? stateFrame : frameNormal,
                faceColor, pixel, borderColor, playable ? 2f : 1.5f, radius);
        drawTopCodeAndCount(canvas, exploit.code, 0xFFFFFFFF, true, "EX");

        updateArtRect();
        CardPixelArt.drawExploitEmblem(canvas, dotPaint, artRect, exploit);
        drawBottomTitle(canvas, exploit.displayName, 0xFFFFFFFF, 0.195f);
    }

    /** 픽셀 프레임 또는 폴백 라운드 박스를 그리고 inner 사각형을 일관되게 초기화한다. */
    private void drawCardSurface(Canvas canvas, PixelFrame frame, int baseColor,
            boolean pixel, int fallbackBorder, float fallbackStrokeDp, float radius) {
        fill.setStyle(Paint.Style.FILL);
        if (pixel && frame != null && frame.isAvailable()) {
            frame.draw(canvas, rect, pixelScale);
            inner.set(rect.left + PixelFrame.px(3, pixelScale), rect.top + PixelFrame.px(4, pixelScale),
                    rect.right - PixelFrame.px(3, pixelScale), rect.bottom - PixelFrame.px(3, pixelScale));
            fill.setColor(baseColor);
            canvas.drawRect(inner, fill);
        } else {
            fill.setColor(baseColor);
            canvas.drawRoundRect(rect, radius, radius, fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(fallbackStrokeDp));
            stroke.setColor(fallbackBorder);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            float pad = dp(1.5f);
            inner.set(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad);
        }
    }

    /** 좌상단에 큰 코드와 바로 아래 묶음 장수(×N)를 배치해 부채꼴 겹침에서도 읽히게 한다. */
    private void drawTopCodeAndCount(Canvas canvas, String code, int fg, boolean useShadow, String rightTag) {
        if (useShadow) {
            text.setShadowLayer(dp(1.5f), 0f, dp(1f), DARK_SHADOW_COLOR);
        } else {
            text.clearShadowLayer();
        }
        text.setTextScaleX(1f);
        text.setColor(fg);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(rect.width() * 0.255f);
        float leftX = inner.left + dp(2f);
        float codeBaseline = inner.top + dp(1f) - text.ascent();
        canvas.drawText(code, leftX, codeBaseline, text);

        if (count > 1) {
            text.setTextSize(rect.width() * 0.19f);
            float countBaseline = codeBaseline + dp(0.5f) - text.ascent();
            canvas.drawText("×" + count, leftX, countBaseline, text);
        }

        if (rightTag != null) {
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(0xE6FFFFFF);
            text.setTextSize(rect.width() * 0.155f);
            canvas.drawText(rightTag, inner.right - dp(2f), codeBaseline, text);
        }
    }

    /** 카드 중앙 도트 일러스트가 좌상단 코드/×N과 겹치지 않도록 균형 영역을 계산한다. */
    private void updateArtRect() {
        float artBox = Math.min(inner.width() * 0.68f, inner.height() * 0.45f);
        float cx = rect.centerX();
        float cy = inner.top + inner.height() * 0.545f;
        artRect.set(cx - artBox / 2f, cy - artBox / 2f, cx + artBox / 2f, cy + artBox / 2f);
    }

    /** 하단 전체 폭을 활용해 큰 타이틀을 그림자 레이어와 함께 그린다. */
    private void drawBottomTitle(Canvas canvas, String title, int fg, float widthRatio) {
        text.setShadowLayer(dp(1.5f), 0f, dp(1f), DARK_SHADOW_COLOR);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextScaleX(1f);
        text.setColor(fg);
        float size = rect.width() * widthRatio;
        text.setTextSize(size);
        float maxWidth = inner.width() - dp(3f);
        float measured = text.measureText(title);
        if (measured > maxWidth && measured > 0f) {
            text.setTextSize(size * maxWidth / measured);
        }
        float baseline = inner.bottom - dp(2.5f) - text.descent();
        canvas.drawText(title, rect.centerX(), baseline, text);
    }

    private void drawBitmapCentered(Canvas canvas, Bitmap art, float cx, float cy, int sizeW, int sizeH, boolean smooth) {
        artSrc.set(0, 0, art.getWidth(), art.getHeight());
        artPaint.setFilterBitmap(smooth);
        artPaint.setAntiAlias(smooth);
        int left = Math.round(cx - sizeW / 2f);
        int top = Math.round(cy - sizeH / 2f);
        artDst.set(left, top, left + sizeW, top + sizeH);
        canvas.drawBitmap(art, artSrc, artDst, artPaint);
    }

    /** 뒷면 묶음 카드(관전 손패 등) 우하단에 장수 배지를 그린다. */
    private void drawBackCountBadge(Canvas canvas) {
        String label = "×" + count;
        text.clearShadowLayer();
        text.setTextScaleX(1f);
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
    public static void drawCyberBack(Canvas canvas, Paint paint, RectF rect,
            float dp, PixelFrame frame, int pixelScale, int bgColor, int accentColor, int borderColor) {
        boolean usePixelFrame = frame != null && frame.isAvailable() && rect.width() >= 28f * dp;
        if (usePixelFrame) {
            frame.draw(canvas, rect, pixelScale);
            float l = rect.left + PixelFrame.px(3, pixelScale);
            float t = rect.top + PixelFrame.px(4, pixelScale);
            float r = rect.right - PixelFrame.px(3, pixelScale);
            float b = rect.bottom - PixelFrame.px(3, pixelScale);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRect(l, t, r, b, paint);
            drawCyberBackDetail(canvas, paint, l, t, r, b, dp, accentColor, true);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRect(rect, paint);
            paint.setStyle(Paint.Style.STROKE);
            float sw = Math.max(1f, dp * 1.1f);
            paint.setStrokeWidth(sw);
            paint.setColor(borderColor);
            float half = sw / 2f;
            canvas.drawRect(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half, paint);
            drawCyberBackDetail(canvas, paint, rect.left + dp * 1.5f, rect.top + dp * 1.5f,
                    rect.right - dp * 1.5f, rect.bottom - dp * 1.5f, dp, accentColor, false);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private static void drawCyberBackDetail(Canvas canvas, Paint paint,
            float l, float t, float r, float b, float dp, int accentColor, boolean detailed) {
        float w = r - l;
        float h = b - t;
        if (w <= 2f || h <= 2f) return;
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        int rgb = accentColor & 0x00FFFFFF;

        if (detailed) {
            paint.setStyle(Paint.Style.STROKE);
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

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(accentColor);
            float dot = Math.max(1.5f, dp * 1.5f);
            float dotPad = outPad + dp * 1.5f;
            canvas.drawRect(l + dotPad, t + dotPad, l + dotPad + dot, t + dotPad + dot, paint);
            canvas.drawRect(r - dotPad - dot, t + dotPad, r - dotPad, t + dotPad + dot, paint);
            canvas.drawRect(l + dotPad, b - dotPad - dot, l + dotPad + dot, b - dotPad, paint);
            canvas.drawRect(r - dotPad - dot, b - dotPad - dot, r - dotPad, b - dotPad, paint);
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp * 0.7f));
            paint.setColor(0x44000000 | rgb);
            canvas.drawRect(l + dp * 0.8f, t + dp * 0.8f, r - dp * 0.8f, b - dp * 0.8f, paint);
        }

        float core = Math.min(w, h) * (detailed ? 0.16f : 0.22f);
        paint.setStyle(Paint.Style.FILL);
        canvas.save();
        canvas.rotate(45f, cx, cy);
        paint.setColor(accentColor);
        canvas.drawRect(cx - core, cy - core, cx + core, cy + core, paint);
        float innerCore = core * 0.45f;
        paint.setColor(0xFFD6FBFF);
        canvas.drawRect(cx - innerCore, cy - innerCore, cx + innerCore, cy + innerCore, paint);
        canvas.restore();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
