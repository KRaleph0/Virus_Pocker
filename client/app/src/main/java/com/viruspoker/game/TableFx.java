package com.viruspoker.game;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.model.Card;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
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
    /** 이펙트 시트 (팩 없이 빌드해 빈 이미지면 null). 처음 쓸 때 끊기지 않게 preload()로 미리 읽는다. */
    private final Map<FxSprite, Bitmap> spriteSheets = new EnumMap<>(FxSprite.class);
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
     * 핫픽스: 격리소 카드를 집어 들어 상대 격리소로 던진다.
     * 1) 출발 칸에서 카드가 튀어 올라 커지며 흔들린다 (집어 듦)
     * 2) 높은 포물선을 그리며 한 바퀴 돌아 날아가, 3) 도착 칸 크기로 줄어들며 내려앉는다.
     * 비행 중에는 지나간 자리에 옅은 잔상을 남긴다.
     * @param startScale 출발 칸에 놓여 있던 카드 크기 (유령 카드 대비)
     * @param endScale   도착할 때 크기
     */
    public Step tossCard(View from, View to, Card face, float startScale, float endScale, int trailColor) {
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
            float pickY = a[1] - dp(26);
            card.setX(a[0] - w / 2f);
            card.setY(a[1] - h / 2f);
            card.setScaleX(startScale);
            card.setScaleY(startScale);

            // 1) 집어 들기: 위로 튀어 오르며 커지고, 좌우로 살짝 흔들린다
            ValueAnimator pick = ValueAnimator.ofFloat(0f, 1f).setDuration(320);
            pick.setInterpolator(new OvershootInterpolator(1.6f));
            pick.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                card.setY(a[1] + (pickY - a[1]) * t - h / 2f);
                float sc = startScale + (0.8f - startScale) * t;
                card.setScaleX(sc);
                card.setScaleY(sc);
                card.setRotation((float) Math.sin(t * Math.PI * 3) * 9f * (1 - t * 0.6f));
            });

            // 2) 던지기: 높은 포물선 + 한 바퀴 회전, 잔상
            float lift = dp(70) + Math.abs(b[0] - a[0]) * 0.12f;
            ValueAnimator path = ValueAnimator.ofFloat(0f, 1f).setDuration(620);
            path.setInterpolator(new AccelerateDecelerateInterpolator());
            final float[] lastTrail = {-1f};
            path.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                float x = a[0] + (b[0] - a[0]) * t;
                float y = pickY + (b[1] - pickY) * t - lift * 4 * t * (1 - t);
                card.setX(x - w / 2f);
                card.setY(y - h / 2f);
                float sc = 0.8f + (endScale - 0.8f) * t;
                card.setScaleX(sc);
                card.setScaleY(sc);
                card.setRotation(360f * t);
                if (t - lastTrail[0] >= 0.09f && t < 0.92f) {
                    lastTrail[0] = t;
                    trailDot(x, y, sc, trailColor);
                }
            });

            AnimatorSet seq = new AnimatorSet();
            seq.playSequentially(pick, path);
            play(seq, () -> {
                layer.removeView(card);
                done.run();
            });
        };
    }

    /** 던진 카드가 지나간 자리에 남는 옅은 잔상 하나. */
    private void trailDot(float cx, float cy, float scale, int color) {
        View dot = new View(layer.getContext());
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((color & 0x00FFFFFF) | 0x66000000);
        bg.setCornerRadius(dp(4));
        dot.setBackground(bg);
        int w = Math.max(4, Math.round(dp(52) * scale * 0.7f));
        int h = Math.max(6, Math.round(dp(74) * scale * 0.7f));
        layer.addView(dot, new FrameLayout.LayoutParams(w, h));
        dot.setX(cx - w / 2f);
        dot.setY(cy - h / 2f);
        dot.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f).setDuration(380)
                .withEndAction(() -> layer.removeView(dot)).start();
    }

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
            // 살짝 휘는 궤적 — 직선보다 "던지는" 느낌. 위쪽 자리로 갈 때는 아래로 휘게 해서,
            // 내려앉기 직전에 좌석 윗선을 넘어 좌석 위 대사 말풍선을 덮지 않게 한다
            float lift = b[1] < a[1] ? -dp(30) : dp(40);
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
        return floatText(anchor, text, color, 0);
    }

    /**
     * @param clearDp 뷰 가운데에서 이만큼 위는 비워 두고 그 위에 띄운다 (그 자리에 이펙트가 터질 때).
     *                음수면 뷰 위쪽 바깥이 아니라 뷰 가운데에서 떠오른다 (좌석 위 말풍선을 가리지 않게)
     */
    public Step floatText(View anchor, String text, int color, float clearDp) {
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
            float y = clearDp < 0 ? c[1] - tv.getMeasuredHeight() / 2f
                    : Math.max(0, c[1] - Math.max(anchor.getHeight() / 2f, dp(clearDp)) - tv.getMeasuredHeight());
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

    // ---- 익스플로잇 ----

    /**
     * P2P공유: 모든 손패(뒷면 카드)가 가운데로 모였다가, 가운데에서 섞인 뒤 다시 각자에게 나뉘어 날아간다.
     * 내 손패(myHand)는 모이는 동안 사라졌다가 다 나눠진 뒤 다시 보인다 (새 손패는 그다음 화면 갱신에서 그려진다).
     */
    public Step shuffleHands(List<View> holders, View myHand) {
        return done -> {
            List<View> from = new ArrayList<>();
            for (View v : holders) if (v != null && laidOut(v)) from.add(v);
            if (from.isEmpty()) {
                done.run();
                return;
            }
            float cx = layer.getWidth() / 2f;
            float cy = layer.getHeight() * 0.42f;
            int perHolder = 3;
            List<CardView> pile = new ArrayList<>();
            List<Animator> gather = new ArrayList<>();
            int k = 0;
            for (View v : from) {
                float[] a = centerOf(v);
                for (int j = 0; j < perHolder; j++, k++) {
                    CardView card = ghost(null);
                    pile.add(card);
                    gather.add(move(card, a[0], a[1], cx + (k % 3 - 1) * dp(2), cy - k * dp(0.6f), 0.7f, 1f,
                            420, k * 35L));
                }
            }
            if (myHand != null && laidOut(myHand)) {
                gather.add(ObjectAnimator.ofFloat(myHand, View.ALPHA, myHand.getAlpha(), 0f).setDuration(250));
            }
            AnimatorSet in = new AnimatorSet();
            in.playTogether(gather);

            // 가운데에서 두 더미로 갈라졌다 엇갈려 합치기를 3번 (리플 셔플)
            List<Animator> riffle = new ArrayList<>();
            float spread = dp(34);
            for (int i = 0; i < pile.size(); i++) {
                CardView card = pile.get(i);
                float side = i % 2 == 0 ? -1 : 1;
                ObjectAnimator x = ObjectAnimator.ofFloat(card, View.TRANSLATION_X, 0f, side * spread, 0f,
                        -side * spread * 0.6f, 0f, side * spread * 0.8f, 0f);
                ObjectAnimator r = ObjectAnimator.ofFloat(card, View.ROTATION, 0f, side * 10f, 0f,
                        -side * 8f, 0f, side * 6f, 0f);
                x.setStartDelay(i * 8L);
                r.setStartDelay(i * 8L);
                riffle.add(x);
                riffle.add(r);
            }
            AnimatorSet mix = new AnimatorSet();
            mix.playTogether(riffle);
            mix.setDuration(900);

            // 다시 나눠 주기: 한 장씩 돌아가며
            List<Animator> deal = new ArrayList<>();
            for (int i = 0; i < pile.size(); i++) {
                CardView card = pile.get(i);
                float[] b = centerOf(from.get(i % from.size()));
                deal.add(move(card, cx, cy, b[0], b[1], 1f, 0.7f, 360, i * 45L));
            }
            if (myHand != null) {
                ObjectAnimator back = ObjectAnimator.ofFloat(myHand, View.ALPHA, 0f, 1f).setDuration(250);
                back.setStartDelay(pile.size() * 45L + 200);
                deal.add(back);
            }
            AnimatorSet out = new AnimatorSet();
            out.playTogether(deal);

            // 효과음: 모을 때 종이 스치는 소리, 섞을 때 카드 촤라락
            in.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationStart(Animator a) {
                    Sfx.play(layer.getContext(), Sfx.Sound.GATHER);
                }
            });
            mix.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationStart(Animator a) {
                    Sfx.play(layer.getContext(), Sfx.Sound.SHUFFLE);
                }
            });

            AnimatorSet all = new AnimatorSet();
            all.playSequentially(in, mix, out);
            play(all, () -> {
                for (CardView c : pile) layer.removeView(c);
                if (myHand != null) myHand.setAlpha(1f);
                done.run();
            });
        };
    }

    /** 강제종료: 쓴 사람 자리에서 "턴" 표시가 떨어져 나와 고른 상대 자리로 날아간다. */
    public Step passTurn(View from, View to, int color) {
        return done -> {
            if (from == null || to == null || !laidOut(from) || !laidOut(to)) {
                done.run();
                return;
            }
            TextView token = label("▶ 턴", 16, 0xFF0B1014);
            token.setPadding((int) dp(10), (int) dp(4), (int) dp(10), (int) dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(color);
            bg.setCornerRadius(dp(6));
            token.setBackground(bg);
            token.setElevation(dp(12));
            layer.addView(token, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
            token.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            float hw = token.getMeasuredWidth() / 2f;
            float hh = token.getMeasuredHeight() / 2f;
            float[] a = centerOf(from);
            float[] b = centerOf(to);
            float lift = dp(50);
            ValueAnimator path = ValueAnimator.ofFloat(0f, 1f).setDuration(650);
            path.setInterpolator(new AccelerateDecelerateInterpolator());
            path.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                token.setX(a[0] + (b[0] - a[0]) * t - hw);
                token.setY(a[1] + (b[1] - a[1]) * t - hh - lift * 4 * t * (1 - t));
            });
            ObjectAnimator pop = ObjectAnimator.ofFloat(token, View.ALPHA, 0f, 1f).setDuration(150);
            ObjectAnimator fade = ObjectAnimator.ofFloat(token, View.ALPHA, 1f, 0f).setDuration(200);
            fade.setStartDelay(150);
            AnimatorSet all = new AnimatorSet();
            all.playSequentially(pop, path, fade);
            play(all, () -> {
                layer.removeView(token);
                done.run();
            });
        };
    }

    /** 카드 뷰를 (x0,y0)→(x1,y1)로 옮기는 애니메이터 (가운데 좌표 기준). */
    private Animator move(CardView card, float x0, float y0, float x1, float y1, float s0, float s1,
                          long ms, long delay) {
        float w = card.getLayoutParams().width;
        float h = card.getLayoutParams().height;
        card.setX(x0 - w / 2f);
        card.setY(y0 - h / 2f);
        card.setScaleX(s0);
        card.setScaleY(s0);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f).setDuration(ms);
        a.setStartDelay(delay);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        a.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            card.setX(x0 + (x1 - x0) * t - w / 2f);
            card.setY(y0 + (y1 - y0) * t - h / 2f);
            float s = s0 + (s1 - s0) * t;
            card.setScaleX(s);
            card.setScaleY(s);
        });
        return a;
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

    // ---- 이펙트 스프라이트 ----

    /**
     * 뷰 가운데에서 스프라이트 애니메이션을 한 번 재생한다 (픽셀이 뭉개지지 않게 확대).
     * @param wait true면 다 재생한 뒤 다음 단계로, false면 바로 다음 단계로 넘어가고 이펙트는 위에서 계속 돈다
     */
    public Step sprite(View at, FxSprite fx, float sizeDp, boolean wait) {
        return sprite(at, fx, sizeDp, wait, false);
    }

    /**
     * @param behind true면 이펙트를 뷰 뒤에 깐다: 재생하는 동안 뷰의 모습을 이펙트 위에 한 장 더 올려
     *               카드가 가려지지 않게 한다 (그동안 카드는 움직이지 않는다고 본다)
     */
    public Step sprite(View at, FxSprite fx, float sizeDp, boolean wait, boolean behind) {
        return done -> {
            Bitmap sheet = sheetOf(fx);
            if (at == null || !laidOut(at) || sheet == null) {
                done.run();
                return;
            }
            SpriteView sv = new SpriteView(layer, sheet, fx);
            int size = (int) dp(sizeDp);
            float[] c = centerOf(at);
            layer.addView(sv, new FrameLayout.LayoutParams(size, size));
            sv.setX(c[0] - size / 2f);
            sv.setY(c[1] - size / 2f);
            ImageView cover = behind ? snapshot(at, c) : null;
            ValueAnimator a = ValueAnimator.ofInt(0, sv.frames - 1);
            a.setDuration(fx.frameMs * sv.frames);
            a.setInterpolator(new LinearInterpolator());
            a.addUpdateListener(v -> sv.setFrame((int) v.getAnimatedValue()));
            play(a, () -> {
                layer.removeView(sv);
                if (cover != null) layer.removeView(cover);
                if (wait) done.run();
            });
            if (!wait) done.run();
        };
    }

    /** 스프라이트시트에서 지금 프레임만 잘라 뷰 크기에 맞춰 그린다 (픽셀 그대로 확대, 레이아웃 갱신 없음). */
    private static final class SpriteView extends View {
        private final Bitmap sheet;
        private final FxSprite fx;
        private final int cols;
        final int frames;
        private final Paint paint = new Paint();
        private final Rect src = new Rect();
        private final Rect dst = new Rect();
        private int frame;

        SpriteView(View parent, Bitmap sheet, FxSprite fx) {
            super(parent.getContext());
            this.sheet = sheet;
            this.fx = fx;
            cols = sheet.getWidth() / fx.frameWidth;
            frames = Math.min(fx.frames, cols * (sheet.getHeight() / fx.frameHeight));
            paint.setFilterBitmap(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setFrame(int f) {
            if (f == frame) return;
            frame = f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int x = (frame % cols) * fx.frameWidth;
            int y = (frame / cols) * fx.frameHeight;
            src.set(x, y, x + fx.frameWidth, y + fx.frameHeight);
            // 가로세로 비율을 지켜 가운데에
            float scale = Math.min(getWidth() / (float) fx.frameWidth, getHeight() / (float) fx.frameHeight);
            int w = Math.round(fx.frameWidth * scale);
            int h = Math.round(fx.frameHeight * scale);
            int left = (getWidth() - w) / 2;
            int top = (getHeight() - h) / 2;
            dst.set(left, top, left + w, top + h);
            canvas.drawBitmap(sheet, src, dst, paint);
        }
    }

    /** 뷰의 지금 모습을 같은 자리·크기·기울기로 레이어 맨 위에 올린다. */
    private ImageView snapshot(View v, float[] center) {
        Bitmap bmp = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bmp));
        ImageView cover = new ImageView(layer.getContext());
        cover.setImageBitmap(bmp);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        layer.addView(cover, new FrameLayout.LayoutParams(v.getWidth(), v.getHeight()));
        cover.setX(center[0] - v.getWidth() / 2f);
        cover.setY(center[1] - v.getHeight() / 2f);
        cover.setScaleX(v.getScaleX());
        cover.setScaleY(v.getScaleY());
        cover.setRotation(v.getRotation());
        return cover;
    }

    /** 게임 화면을 열 때 이펙트 시트를 백그라운드에서 미리 읽어 둔다 (처음 터질 때 끊김 방지). */
    public void preload() {
        new Thread(() -> {
            for (FxSprite fx : FxSprite.values()) sheetOf(fx);
        }, "fx-preload").start();
    }

    private synchronized Bitmap sheetOf(FxSprite fx) {
        if (spriteSheets.containsKey(fx)) return spriteSheets.get(fx);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inScaled = false;
        Bitmap sheet = BitmapFactory.decodeResource(layer.getResources(), fx.res, opts);
        if (sheet != null && (sheet.getWidth() < fx.frameWidth || sheet.getHeight() < fx.frameHeight)) {
            sheet = null;  // 팩 없이 빌드해 1x1 빈 이미지
        }
        spriteSheets.put(fx, sheet);
        return sheet;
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
