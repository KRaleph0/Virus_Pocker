package com.viruspoker.game;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 튜토리얼 하이라이트: 화면을 어둡게 덮고 지금 볼 곳(target)만 뚫어 밝게 보여 준다.
 * 말하는 NPC(초상 + 이름 + 대사)의 말풍선을 그 근처에 띄운다. 여러 NPC가 번갈아 말할 수 있다.
 * - 행동 단계(onNext == null): 뚫린 곳을 누른 터치만 아래 화면으로 통과시키고 나머지는 막는다.
 * - 설명 단계(onNext != null): 화면은 모두 막고, 말풍선을 누르면 넘어간다. 글이 다 나오면 ▼가 까딱인다.
 * 말풍선 글은 한 글자씩 타자 치듯 나온다. 나오는 중에 말풍선을 누르면 먼저 전체를 보여 준다.
 */
public class CoachMarkView extends FrameLayout {
    private static final int DIM = 0xD9000000;  // 집중할 곳 밖은 거의 암전
    private static final int HOLE_STROKE = GameColors.TARGET;
    private static final long TYPE_MS_PER_CHAR = 18;
    private static final float PORTRAIT_DP = 72;
    /** 글이 다 나온 뒤 이 시간 동안은 눌러도 넘어가지 않는다 (실수로 연달아 눌러 대사를 건너뛰지 않게). */
    private static final long NEXT_GUARD_MS = 400;

    private final Paint dim = new Paint();
    private final Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF hole = new RectF();
    private final int[] loc = new int[2];
    private final int[] myLoc = new int[2];
    private final LinearLayout bubble;
    private final GradientDrawable bubbleBg = new GradientDrawable();
    private final FrameLayout portrait;
    private final GradientDrawable portraitBg = new GradientDrawable();
    private final TextView portraitInitial;
    private final ImageView portraitImage;
    private final TextView name;
    private final TextView text;
    /** 설명 단계에서 글이 다 나오면 오른쪽 아래에 까딱이는 ▼ (누르면 넘어간다는 표시). */
    private final TextView next;
    private android.animation.ObjectAnimator bob;
    /** 설명 단계의 넘기기 동작. 행동 단계면 null. */
    private Runnable onNext;
    /** 이 시각(uptime) 이후에만 눌러서 넘어갈 수 있다. */
    private long nextAllowedAt;
    private View target;
    private boolean hasHole;
    private boolean passThrough;
    /** 말풍선에 다 나와야 할 글과, 지금까지 보인 글자 수. */
    private String message = "";
    private ValueAnimator typing;

    /** 그리기 직전마다 대상 위치를 다시 잰다 (좌석이 자리를 잡거나 손패가 바뀌어도 따라가게). */
    private final ViewTreeObserver.OnPreDrawListener follow = () -> {
        if (updateHole()) invalidate();
        return true;
    };

    /** 말하는 NPC. portraitRes가 0이면 초상 자리에 이름 첫 글자를 그린다. */
    public static final class Speaker {
        final String name;
        final int color;
        final int portraitRes;

        public Speaker(String name, int color, int portraitRes) {
            this.name = name;
            this.color = color;
            this.portraitRes = portraitRes;
        }
    }

    public CoachMarkView(Context context) {
        super(context);
        setWillNotDraw(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);  // 구멍을 투명하게 지우려면 별도 레이어가 필요
        setElevation(dp(34));  // 연출 층(fxLayer 30dp)보다 위 — 날아가거나 뒤집히는 카드가 말풍선을 가리지 않게
        dim.setColor(DIM);
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(3));
        ring.setColor(HOLE_STROKE);

        // 말풍선: 왼쪽 초상 칸 + 오른쪽(이름, 대사, [다음])
        bubble = new LinearLayout(context);
        bubble.setOrientation(LinearLayout.HORIZONTAL);
        bubble.setPadding(dp(12), dp(12), dp(14), dp(10));
        bubbleBg.setColor(0xF20B1014);
        bubbleBg.setCornerRadius(dp(6));
        bubble.setBackground(bubbleBg);

        portrait = new FrameLayout(context);
        portraitBg.setColor(0xFF14202A);
        portraitBg.setCornerRadius(dp(4));
        portrait.setBackground(portraitBg);
        portraitInitial = new TextView(context);
        portraitInitial.setGravity(Gravity.CENTER);
        portraitInitial.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        PixelUi.boldText(portraitInitial);
        portrait.addView(portraitInitial, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        portraitImage = new ImageView(context);
        portraitImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int imgPad = dp(3);
        portraitImage.setPadding(imgPad, imgPad, imgPad, imgPad);
        portrait.addView(portraitImage, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(PORTRAIT_DP), dp(PORTRAIT_DP));
        plp.gravity = Gravity.TOP;
        bubble.addView(portrait, plp);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMarginStart(dp(12));
        bubble.addView(column, clp);

        name = new TextView(context);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        PixelUi.boldText(name);
        column.addView(name);

        text = new TextView(context);
        text.setTextColor(0xFFECEFF1);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        text.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(4);
        column.addView(text, tlp);

        next = new TextView(context);
        next.setText("▼");
        next.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        next.setVisibility(INVISIBLE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.END;
        blp.topMargin = dp(2);
        column.addView(next, blp);

        addView(bubble, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        // 말풍선이나 어두운 곳 어디를 눌러도: 글이 나오는 중이면 전체 보이기, 다 나왔으면 넘어가기 (설명 단계만)
        bubble.setOnClickListener(v -> tapped());
        setOnClickListener(v -> tapped());
        setVisibility(GONE);
    }

    /**
     * @param target 밝게 보여 줄 곳 (null이면 구멍 없이 화면 가운데에 말풍선만)
     * @param onNext 설명 단계의 [다음] 동작. null이면 행동 단계 — 뚫린 곳만 누를 수 있다
     */
    public void show(View target, Speaker speaker, String message, Runnable onNext) {
        this.target = target;
        setSpeaker(speaker);
        passThrough = onNext == null;
        this.onNext = onNext;
        next.setTextColor(speaker.color);
        type(message);
        showNextMark();
        if (getVisibility() != VISIBLE) {
            setVisibility(VISIBLE);
            getViewTreeObserver().addOnPreDrawListener(follow);
        }
        updateHole();
        requestLayout();
        invalidate();
    }

    /** 말하는 사람에 맞춰 초상·이름·테두리 색을 바꾼다. */
    private void setSpeaker(Speaker s) {
        name.setText(s.name);
        name.setTextColor(s.color);
        bubbleBg.setStroke(dp(2), s.color);
        portraitBg.setStroke(dp(2), s.color);
        if (s.portraitRes != 0) {
            Drawable crisp = PixelUi.pixelDrawable(getResources(), s.portraitRes);
            if (crisp != null) {
                portraitImage.setImageDrawable(crisp);
            } else {
                portraitImage.setImageResource(s.portraitRes);
            }
            portraitImage.setVisibility(VISIBLE);
            portraitInitial.setVisibility(GONE);
        } else {
            portraitImage.setVisibility(GONE);
            portraitInitial.setVisibility(VISIBLE);
            portraitInitial.setText(s.name.substring(0, 1));
            portraitInitial.setTextColor(s.color);
        }
    }

    /** 글을 한 글자씩 보여 준다. 같은 글을 다시 주면(화면 갱신마다 불림) 처음부터 다시 치지 않는다. */
    private void type(String newMessage) {
        if (newMessage.equals(message)) return;
        message = newMessage;
        if (typing != null) typing.cancel();
        showChars(0);
        typing = ValueAnimator.ofInt(0, message.length());
        typing.setDuration(TYPE_MS_PER_CHAR * message.length());
        typing.setInterpolator(new LinearInterpolator());
        typing.addUpdateListener(a -> showChars((int) a.getAnimatedValue()));
        typing.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                showNextMark();
            }
        });
        typing.start();
        showNextMark();
    }

    /** 앞의 n글자만 보이게 한다. 나머지는 투명하게 두어 말풍선 크기는 처음부터 전체 글에 맞는다. */
    private void showChars(int n) {
        SpannableString span = new SpannableString(message);
        if (n < message.length()) {
            span.setSpan(new ForegroundColorSpan(0x00000000), n, message.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text.setText(span);
    }

    private boolean isTyping() {
        return typing != null && typing.isRunning();
    }

    private void tapped() {
        if (isTyping()) {
            finishTyping();
        } else if (onNext != null && android.os.SystemClock.uptimeMillis() >= nextAllowedAt) {
            nextAllowedAt = Long.MAX_VALUE;  // 다음 대사의 글이 다 나올 때까지 잠근다
            onNext.run();
        }
    }

    /** ▼는 설명 단계에서 글이 다 나왔을 때만 보이며 위아래로 까딱인다. */
    private void showNextMark() {
        boolean show = onNext != null && !isTyping();
        if (show && next.getVisibility() != VISIBLE) {
            nextAllowedAt = android.os.SystemClock.uptimeMillis() + NEXT_GUARD_MS;
            next.setVisibility(VISIBLE);
            if (bob == null) {
                bob = android.animation.ObjectAnimator.ofFloat(next, TRANSLATION_Y, 0f, dp(4));
                bob.setDuration(450);
                bob.setRepeatMode(android.animation.ObjectAnimator.REVERSE);
                bob.setRepeatCount(android.animation.ObjectAnimator.INFINITE);
            }
            bob.start();
        } else if (!show && next.getVisibility() == VISIBLE) {
            next.setVisibility(INVISIBLE);
            if (bob != null) bob.cancel();
        }
    }

    private void finishTyping() {
        if (typing != null) typing.cancel();
        typing = null;
        showChars(message.length());
        showNextMark();
    }

    public void hide() {
        if (getVisibility() == GONE) return;
        if (bob != null) bob.cancel();
        next.setVisibility(INVISIBLE);
        if (typing != null) typing.cancel();
        typing = null;
        message = "";
        setVisibility(GONE);
        getViewTreeObserver().removeOnPreDrawListener(follow);
        target = null;
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    /** 대상 위치를 이 뷰 기준으로 다시 잰다. 바뀌었으면 true. */
    private boolean updateHole() {
        boolean had = hasHole;
        float l = hole.left, t = hole.top, r = hole.right, b = hole.bottom;
        hasHole = target != null && target.isShown() && target.getWidth() > 0;
        if (hasHole) {
            target.getLocationInWindow(loc);
            getLocationInWindow(myLoc);
            float pad = dp(6);
            float x = loc[0] - myLoc[0];
            float y = loc[1] - myLoc[1];
            hole.set(x - pad, y - pad, x + target.getWidth() * target.getScaleX() + pad,
                    y + target.getHeight() * target.getScaleY() + pad);
        }
        boolean changed = had != hasHole || l != hole.left || t != hole.top || r != hole.right || b != hole.bottom;
        if (changed) requestLayout();
        return changed;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // 말풍선: 구멍이 화면 위쪽이면 그 아래, 아래쪽이면 그 위. 구멍이 없으면 가운데
        int w = bubble.getMeasuredWidth(), h = bubble.getMeasuredHeight();
        int width = right - left, height = bottom - top;
        int margin = dp(10);
        int x, y;
        if (!hasHole) {
            x = (width - w) / 2;
            y = (height - h) / 2;
        } else {
            x = (int) (hole.centerX() - w / 2f);
            boolean below = hole.centerY() < height / 2f;
            y = below ? (int) hole.bottom + margin : (int) hole.top - margin - h;
            if (y < margin || y + h > height - margin) {
                // 위아래 어디에도 안 들어가면 구멍 옆으로
                y = Math.max(margin, Math.min(height - margin - h, (int) (hole.centerY() - h / 2f)));
                x = hole.centerX() < width / 2f ? (int) hole.right + margin : (int) hole.left - margin - w;
            }
        }
        x = Math.max(margin, Math.min(width - margin - w, x));
        y = Math.max(margin, Math.min(height - margin - h, y));
        bubble.layout(x, y, x + w, y + h);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int maxW = Math.min(dp(460), MeasureSpec.getSize(widthMeasureSpec) - dp(20));
        bubble.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), getHeight(), dim);
        if (hasHole) {
            float r = dp(8);
            canvas.drawRoundRect(hole, r, r, clear);
            canvas.drawRoundRect(hole, r, r, ring);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (getVisibility() != VISIBLE) return false;
        // 행동 단계: 뚫린 곳 안의 터치는 아래 화면으로 넘긴다 (false를 돌려주면 부모가 아래 뷰에 준다)
        if (passThrough && hasHole && hole.contains(ev.getX(), ev.getY())) return false;
        super.dispatchTouchEvent(ev);  // 말풍선 버튼
        return true;  // 나머지는 막는다
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
