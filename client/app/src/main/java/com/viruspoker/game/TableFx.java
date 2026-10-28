package com.viruspoker.game;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.model.Card;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 테이블 연출 — 카드가 좌석 사이를 날아가고, 뒤집히고, 결과 문구가 크게 뜨는 것.
 * 게임 화면 위 투명 레이어(터치는 통과)에 임시 뷰를 띄워 그린다. 상태는 바꾸지 않는다.
 *
 * 연출은 Step(끝나면 done을 부르는 동작) 목록으로 만들어 차례로 실행한다.
 */
public final class TableFx {
    /** 연출 한 단계. 끝나면 반드시 done.run()을 부른다. */
    public interface Step {
        void run(Runnable done);
    }

    private final FrameLayout layer;
    private final List<Animator> running = new ArrayList<>();
    private int generation;  // cancel() 뒤에 늦게 끝난 애니메이션의 콜백을 무시하기 위한 번호

    public TableFx(FrameLayout layer) {
        this.layer = layer;
    }

    // ---- 순서 실행 ----

    public void run(List<Step> steps, Runnable end) {
        int gen = generation;
        next(steps, 0, gen, end);
    }

    private void next(List<Step> steps, int i, int gen, Runnable end) {
        if (gen != generation) return;
        if (i >= steps.size()) {
            end.run();
            return;
        }
        steps.get(i).run(() -> layer.post(() -> next(steps, i + 1, gen, end)));
    }

    /** 진행 중인 연출을 모두 지운다 (화면을 떠날 때, 판을 새로 시작할 때). 끝 콜백은 부르지 않는다. */
    public void cancel() {
        generation++;
        for (Animator a : new ArrayList<>(running)) a.cancel();
        running.clear();
        layer.removeAllViews();
    }

    /** 여러 단계를 동시에 시작하고 모두 끝나면 다음으로. */
    public static Step together(Step... steps) {
        return done -> {
            int[] left = {steps.length};
            if (left[0] == 0) {
                done.run();
                return;
            }
            for (Step s : steps) {
                s.run(() -> {
                    if (--left[0] == 0) done.run();
                });
            }
        };
    }

    public static Step instant(Runnable r) {
        return done -> {
            r.run();
            done.run();
        };
    }

    public Step pause(long ms) {
        return done -> layer.postDelayed(done, ms);
    }

    // ---- 카드 ----

    /**
     * 카드 1장이 from 뷰 가운데에서 to 뷰 가운데로 날아간다. face가 null이면 뒷면.
     * @param endScale 도착할 때 크기 (격리소로 빨려 들어가면 작게)
     */
    public Step flyCard(View from, View to, Card face, float endScale, long ms) {
        return done -> {
            if (from == null || to == null || !laidOut(from) || !laidOut(to)) {
                done.run();
                return;
            }
            CardView card = ghost(face);
            float[] a = centerOf(from);
            float[] b = centerOf(to);
            int w = card.getLayoutParams().width;
            int h = card.getLayoutParams().height;
            card.setX(a[0] - w / 2f);
            card.setY(a[1] - h / 2f);
            card.setScaleX(0.7f);
            card.setScaleY(0.7f);
            // 살짝 위로 휘는 궤적 — 직선보다 "던지는" 느낌
            float lift = dp(40);
            ValueAnimator path = ValueAnimator.ofFloat(0f, 1f).setDuration(ms);
            path.setInterpolator(new AccelerateDecelerateInterpolator());
            path.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                card.setX(a[0] + (b[0] - a[0]) * t - w / 2f);
                card.setY(a[1] + (b[1] - a[1]) * t - h / 2f - lift * 4 * t * (1 - t));
                float s = t < 0.3f ? 0.7f + t : 1f + (endScale - 1f) * (t - 0.3f) / 0.7f;
                card.setScaleX(s);
                card.setScaleY(s);
                card.setRotation(-8f * (1 - t) + 8f * t * (1 - t));
            });
            play(path, () -> {
                layer.removeView(card);
                done.run();
            });
        };
    }

    /** 뷰 자리에 카드를 띄워 뒷면 → 앞면으로 뒤집고, 잠깐 들고 있다가 그 카드를 넘겨준다(다음 단계에서 날림). */
    public Step flipAt(View at, Card face, long holdMs, Consumer<CardView> keep) {
        return done -> {
            if (at == null || !laidOut(at)) {
                done.run();
                return;
            }
            CardView card = ghost(null);
            float[] c = centerOf(at);
            card.setX(c[0] - card.getLayoutParams().width / 2f);
            card.setY(c[1] - card.getLayoutParams().height / 2f);
            flipView(card, face, () -> layer.postDelayed(() -> {
                if (keep != null) keep.accept(card);
                else layer.removeView(card);
                done.run();
            }, holdMs)).run(() -> {
            });
        };
    }

    /** 이미 화면에 있는 카드 뷰(가운데 전달 카드)를 제자리에서 뒤집는다. */
    public Step flip(CardView card, Card face) {
        return done -> flipView(card, face, done).run(() -> {
        });
    }

    private Step flipView(CardView card, Card face, Runnable end) {
        return ignored -> {
            ObjectAnimator close = ObjectAnimator.ofFloat(card, View.SCALE_X, 1f, 0f).setDuration(170);
            ObjectAnimator open = ObjectAnimator.ofFloat(card, View.SCALE_X, 0f, 1.15f, 1f).setDuration(260);
            close.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    card.showFront(face);
                }
            });
            AnimatorSet set = new AnimatorSet();
            set.playSequentially(close, open);
            play(set, end);
        };
    }

    // ---- 강조 ----

    /** 좌석 등을 잠깐 키웠다 되돌리며 색 테두리를 씌운다 (누가 보내고 받는지 / 누가 먹었는지). */
    public Step pulse(View v, int color) {
        return done -> {
            if (v == null || !laidOut(v)) {
                done.run();
                return;
            }
            View ring = new View(layer.getContext());
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x00000000);
            bg.setStroke((int) dp(3), color);
            bg.setCornerRadius(dp(8));
            ring.setBackground(bg);
            float[] c = centerOf(v);
            int w = v.getWidth() + (int) dp(8);
            int h = v.getHeight() + (int) dp(8);
            layer.addView(ring, new FrameLayout.LayoutParams(w, h));
            ring.setX(c[0] - w / 2f);
            ring.setY(c[1] - h / 2f);
            ObjectAnimator sx = ObjectAnimator.ofFloat(v, View.SCALE_X, 1f, 1.08f, 1f);
            ObjectAnimator sy = ObjectAnimator.ofFloat(v, View.SCALE_Y, 1f, 1.08f, 1f);
            ObjectAnimator rx = ObjectAnimator.ofFloat(ring, View.SCALE_X, 1f, 1.08f, 1f);
            ObjectAnimator ry = ObjectAnimator.ofFloat(ring, View.SCALE_Y, 1f, 1.08f, 1f);
            ObjectAnimator ra = ObjectAnimator.ofFloat(ring, View.ALPHA, 0f, 1f, 1f, 0f);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(sx, sy, rx, ry, ra);
            set.setDuration(520);
            play(set, () -> {
                v.setScaleX(1f);
                v.setScaleY(1f);
                layer.removeView(ring);
                done.run();
            });
        };
    }

    /** 위험할 때 좌우로 흔든다. */
    public Step shake(View v) {
        return done -> {
            if (v == null) {
                done.run();
                return;
            }
            float d = dp(6);
            ObjectAnimator a = ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0, -d, d, -d, d, -d / 2, 0).setDuration(420);
            float base = v.getTranslationX();
            play(a, () -> {
                v.setTranslationX(base);
                done.run();
            });
        };
    }

    /** 뷰 위로 짧은 문구가 떠오르며 사라진다 ("+1 WannaCry (2/4)"). */
    public Step floatText(View anchor, String text, int color) {
        return done -> {
            if (anchor == null || !laidOut(anchor)) {
                done.run();
                return;
            }
            TextView tv = label(text, 15, color);
            tv.setShadowLayer(dp(3), 0, 0, 0xFF000000);
            layer.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
            tv.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            float[] c = centerOf(anchor);
            float x = Math.max(0, Math.min(layer.getWidth() - tv.getMeasuredWidth(), c[0] - tv.getMeasuredWidth() / 2f));
            tv.setX(x);
            float y = Math.max(0, c[1] - anchor.getHeight() / 2f - tv.getMeasuredHeight());
            tv.setY(y);
            ObjectAnimator up = ObjectAnimator.ofFloat(tv, View.TRANSLATION_Y, y, y - dp(22));
            ObjectAnimator fade = ObjectAnimator.ofFloat(tv, View.ALPHA, 0f, 1f, 1f, 1f, 0f);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(up, fade);
            set.setDuration(1100);
            set.setInterpolator(new DecelerateInterpolator());
            play(set, () -> {
                layer.removeView(tv);
                done.run();
            });
        };
    }

    /** 화면 가운데 큰 결과 문구 (제목 + 설명). holdMs 동안 보였다가 사라진다. */
    public Step banner(String title, String sub, int color, long holdMs) {
        return done -> {
            LinearLayout box = new LinearLayout(layer.getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding((int) dp(28), (int) dp(10), (int) dp(28), (int) dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE60B1014);
            bg.setCornerRadius(dp(12));
            bg.setStroke((int) dp(3), color);
            box.setBackground(bg);
            TextView t = label(title, 30, color);
            t.setShadowLayer(dp(4), 0, 0, 0xFF000000);
            box.addView(t);
            if (sub != null && !sub.isEmpty()) {
                TextView s = label(sub, 14, 0xFFECEFF1);
                s.setGravity(Gravity.CENTER);
                s.setLineSpacing(dp(2), 1f);
                box.addView(s);
            }
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            lp.bottomMargin = (int) dp(40);
            layer.addView(box, lp);
            box.setScaleX(0.4f);
            box.setScaleY(0.4f);
            box.setAlpha(0f);
            ObjectAnimator in = ObjectAnimator.ofFloat(box, View.SCALE_X, 0.4f, 1f);
            ObjectAnimator inY = ObjectAnimator.ofFloat(box, View.SCALE_Y, 0.4f, 1f);
            ObjectAnimator fadeIn = ObjectAnimator.ofFloat(box, View.ALPHA, 0f, 1f);
            AnimatorSet show = new AnimatorSet();
            show.playTogether(in, inY, fadeIn);
            show.setDuration(260);
            show.setInterpolator(new OvershootInterpolator(2f));
            ObjectAnimator out = ObjectAnimator.ofFloat(box, View.ALPHA, 1f, 0f).setDuration(220);
            out.setStartDelay(holdMs);
            AnimatorSet all = new AnimatorSet();
            all.playSequentially(show, out);
            play(all, () -> {
                layer.removeView(box);
                done.run();
            });
        };
    }

    // ---- 보조 ----

    private CardView ghost(Card face) {
        CardView card = new CardView(layer.getContext());
        if (face != null) card.showFront(face);
        else card.showBack();
        card.setElevation(dp(12));
        layer.addView(card, new FrameLayout.LayoutParams((int) dp(52), (int) dp(74)));
        return card;
    }

    /** 이 레이어에 띄운 카드 뷰를 다른 곳으로 날린다 (flipAt에서 넘겨받은 카드). */
    public Step flyGhost(CardView[] holder, View to, float endScale, long ms) {
        return done -> {
            CardView card = holder[0];
            if (card == null || to == null || !laidOut(to)) {
                if (card != null) layer.removeView(card);
                done.run();
                return;
            }
            float[] b = centerOf(to);
            float w = card.getLayoutParams().width;
            float h = card.getLayoutParams().height;
            ObjectAnimator x = ObjectAnimator.ofFloat(card, View.X, card.getX(), b[0] - w / 2f);
            ObjectAnimator y = ObjectAnimator.ofFloat(card, View.Y, card.getY(), b[1] - h / 2f);
            ObjectAnimator sx = ObjectAnimator.ofFloat(card, View.SCALE_X, 1f, endScale);
            ObjectAnimator sy = ObjectAnimator.ofFloat(card, View.SCALE_Y, 1f, endScale);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(x, y, sx, sy);
            set.setDuration(ms);
            set.setInterpolator(new AccelerateDecelerateInterpolator());
            play(set, () -> {
                layer.removeView(card);
                done.run();
            });
        };
    }

    private TextView label(String text, float sp, int color) {
        TextView tv = new TextView(layer.getContext());
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(PixelUi.bold(layer.getContext()));
        return tv;
    }

    private void play(Animator a, Runnable end) {
        int gen = generation;
        running.add(a);
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                running.remove(a);
                if (!cancelled && gen == generation) end.run();
            }
        });
        a.start();
    }

    /** 레이어 기준 뷰 가운데 좌표. */
    private float[] centerOf(View v) {
        int[] a = new int[2];
        int[] b = new int[2];
        v.getLocationInWindow(a);
        layer.getLocationInWindow(b);
        // 크기 연출 중이어도 원래 크기 기준 가운데
        return new float[]{a[0] - b[0] + v.getWidth() * v.getScaleX() / 2f, a[1] - b[1] + v.getHeight() * v.getScaleY() / 2f};
    }

    private static boolean laidOut(View v) {
        return v.isAttachedToWindow() && v.getWidth() > 0 && v.getVisibility() == View.VISIBLE;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, layer.getResources().getDisplayMetrics());
    }
}
