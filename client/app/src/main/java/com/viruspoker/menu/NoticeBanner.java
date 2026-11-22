package com.viruspoker.menu;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import com.viruspoker.game.CardView;

/**
 * 일시 안내·오류 문구를 일정 시간 뒤 부드럽게 페이드아웃해 자동 소멸시키는 공통 헬퍼.
 *
 * - 새 문구가 들어오면 이전 타이머와 페이드 애니메이션을 즉시 취소하고 선명하게 표시한다.
 * - 상시 조건 안내(예: 방장 대기, 봇 0명 안내)는 {@link #showPersistent(String)}로 유지하고,
 *   일시 안내 만료 후 콜백({@code onExpire})으로 상시 안내를 자연스럽게 복원할 수 있다.
 * - {@code hideOnClear == true}이면 소멸 시 {@link View#GONE}으로 접는다(배너형 뷰용).
 */
public final class NoticeBanner {
    public static final long SHORT_MS = 3500L;
    public static final long DEFAULT_MS = 4000L;
    public static final long LONG_MS = 4500L;
    public static final long ERROR_MS = 5500L;
    private static final long FADE_MS = 280L;

    private final TextView view;
    private final boolean hideOnClear;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Runnable pendingFade;
    private Runnable expireAction;
    private boolean transientActive;

    public NoticeBanner(TextView view) {
        this(view, false);
    }

    public NoticeBanner(TextView view, boolean hideOnClear) {
        this.view = view;
        this.hideOnClear = hideOnClear;
    }

    /** 일정 시간(durationMs) 뒤 자동으로 사라지는 일시 문구를 표시한다. */
    public void show(String text, long durationMs) {
        show(text, durationMs, null);
    }

    /** 일정 시간 뒤 자동 소멸하며, 사라진 직후 {@code onExpire}를 호출한다. */
    public void show(String text, long durationMs, Runnable onExpire) {
        cancelPending();
        if (TextUtils.isEmpty(text)) {
            transientActive = false;
            clearVisual();
            if (onExpire != null) onExpire.run();
            return;
        }
        transientActive = true;
        expireAction = onExpire;
        view.setAlpha(1f);
        view.setText(text);
        if (hideOnClear) view.setVisibility(View.VISIBLE);

        pendingFade = this::beginFadeOut;
        handler.postDelayed(pendingFade, Math.max(400L, durationMs));
    }

    /** 타이머 없이 유지되는 상시 안내를 표시한다. 비어 있으면 즉시 지운다. */
    public void showPersistent(String text) {
        cancelPending();
        transientActive = false;
        if (TextUtils.isEmpty(text)) {
            clearVisual();
            return;
        }
        view.setAlpha(1f);
        view.setText(text);
        if (hideOnClear) view.setVisibility(View.VISIBLE);
    }

    /** 지금 일시 안내가 화면에 떠 있는지 여부 (상시 안내가 일시 피드백을 덮어쓰지 않도록 판별용). */
    public boolean isTransientActive() {
        return transientActive;
    }

    /** 표시 중인 문구와 예약된 타이머를 즉시 정리한다. */
    public void clear() {
        cancelPending();
        transientActive = false;
        clearVisual();
    }

    /** 일시 안내만 정리한다 (상시 안내는 건드리지 않는다). */
    public void clearTransient() {
        if (!transientActive) return;
        clear();
    }

    /** 화면 종료/중단 시 핸들러 콜백·애니메이션 누수를 정리한다. */
    public void destroy() {
        cancelPending();
        transientActive = false;
    }

    private void beginFadeOut() {
        pendingFade = null;
        if (!transientActive) return;
        Runnable after = expireAction;
        expireAction = null;
        if (CardView.isAnimated(view.getContext()) && view.getVisibility() == View.VISIBLE) {
            view.animate().cancel();
            view.animate()
                    .alpha(0f)
                    .setDuration(FADE_MS)
                    .withEndAction(() -> finishExpire(after))
                    .start();
        } else {
            finishExpire(after);
        }
    }

    private void finishExpire(Runnable after) {
        transientActive = false;
        clearVisual();
        if (after != null) after.run();
    }

    private void clearVisual() {
        view.animate().cancel();
        view.setText("");
        view.setAlpha(1f);
        if (hideOnClear) view.setVisibility(View.GONE);
    }

    private void cancelPending() {
        if (pendingFade != null) {
            handler.removeCallbacks(pendingFade);
            pendingFade = null;
        }
        expireAction = null;
        view.animate().cancel();
    }
}
