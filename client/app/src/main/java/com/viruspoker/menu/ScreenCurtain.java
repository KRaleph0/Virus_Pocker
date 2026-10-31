package com.viruspoker.menu;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

/**
 * 모든 화면에 검은 막을 씌워 화면 전환을 "어두워졌다 밝아지게" 만든다.
 * 창 자체를 투명하게 만들면 두 창 사이로 기기 배경화면이 비치므로, 아래 창은 불투명하게 유지하고 막만 움직인다.
 * 열릴 때: 막을 덮은 새 창이 페이드 인(res/anim) → 막이 걷힌다. 닫힐 때: 닫히는 화면에 막이 덮인 뒤 → 아래 화면의 막이 걷힌다.
 */
public class ScreenCurtain implements Application.ActivityLifecycleCallbacks {
    private static final long DARKEN_MS = 160;  // res/anim/screen_cover.xml, screen_hold_short.xml과 같은 값
    private static final long REVEAL_MS = 200;
    private static final Object TAG = new Object();

    @Override
    public void onActivityStarted(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        View curtain = curtain(decor);
        curtain.animate().cancel();
        curtain.setAlpha(1f);
        decor.post(() -> curtain.animate().alpha(0f).setStartDelay(DARKEN_MS).setDuration(REVEAL_MS)
                .withEndAction(() -> decor.removeView(curtain)).start());
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (!activity.isFinishing()) return;
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        View curtain = curtain(decor);
        curtain.animate().cancel();
        curtain.animate().alpha(1f).setStartDelay(0).setDuration(DARKEN_MS).withEndAction(null).start();
    }

    private View curtain(ViewGroup decor) {
        View curtain = decor.findViewWithTag(TAG);
        if (curtain != null) return curtain;
        curtain = new View(decor.getContext());
        curtain.setTag(TAG);
        curtain.setBackgroundColor(0xFF000000);
        curtain.setClickable(true);  // 전환 중 터치를 막는다
        curtain.setAlpha(0f);
        curtain.setTranslationZ(10000f);  // 안내창 등 어떤 화면 요소보다 위
        decor.addView(curtain, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return curtain;
    }

    @Override public void onActivityCreated(Activity activity, Bundle savedInstanceState) { }
    @Override public void onActivityResumed(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
