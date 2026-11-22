package com.viruspoker.menu;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.DisplayMetrics;

import com.viruspoker.ai.codex.AiCodexActivity;
import com.viruspoker.ai.codex.NpcCodexActivity;
import com.viruspoker.ai.result.AiResultActivity;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.PixelUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 화면 크기 설정 (작게 / 보통 / 크게): 앱 전체의 dp 배율을 바꿔 글자·버튼·카드·좌석을 한꺼번에 키우거나 줄인다.
 * 화면이 만들어지기 전(onCreate 안, setContentView 전)에 배율을 적용하므로, 바꾼 값은 다음에 열리는 화면부터 보인다.
 */
public final class UiScale implements Application.ActivityLifecycleCallbacks {
    private static final float GAME_LARGE_FACTOR = 1.09f;

    public enum Size {
        SMALL("작게", 0.85f), NORMAL("보통", 1f), LARGE("크게", 1.15f);

        public final String label;
        final float factor;

        Size(String label, float factor) {
            this.label = label;
            this.factor = factor;
        }
    }

    private static final String PREFS = "ui";
    private static final String KEY = "size";

    public static Size get(Context context) {
        String name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, Size.NORMAL.name());
        try {
            return Size.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Size.NORMAL;
        }
    }

    public static void set(Context context, Size size) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, size.name()).apply();
        applyFactor(context.getApplicationContext().getResources(), size.factor);
    }

    /** 고정 16:9 인게임 테이블 화면에 적용할 실효 배율. */
    public static float gameFactorFor(Size size) {
        return size == Size.LARGE ? GAME_LARGE_FACTOR : size.factor;
    }

    /** Activity 성격에 맞는 실효 배율을 돌려준다. */
    public static float factorForClass(Class<?> activityClass, Size size) {
        Size resolved = size == null ? Size.NORMAL : size;
        if (activityClass == null) return resolved.factor;
        // 도감 화면은 가독성을 위해 항상 크게(1.15x) 고정
        if (CardCodexActivity.class.isAssignableFrom(activityClass)
                || NpcCodexActivity.class.isAssignableFrom(activityClass)) {
            return Size.LARGE.factor;
        }
        // 톱니바퀴 설정이 없는 고밀도 보조 화면은 비율 유지·잘림 방지를 위해 항상 보통(1.0x) 고정
        if (ProfileActivity.class.isAssignableFrom(activityClass)
                || AiSettingsActivity.class.isAssignableFrom(activityClass)
                || AiCodexActivity.class.isAssignableFrom(activityClass)
                || AiResultActivity.class.isAssignableFrom(activityClass)
                || CreditsActivity.class.isAssignableFrom(activityClass)) {
            return Size.NORMAL.factor;
        }
        if (GameActivity.class.isAssignableFrom(activityClass)) {
            return gameFactorFor(resolved);
        }
        return resolved.factor;
    }

    /** Activity 성격(도감·보조 화면 고정, 고정 16:9 인게임 테이블 여부)에 맞는 실효 배율을 돌려준다. */
    static float effectiveFactor(Activity activity, Size size) {
        return factorForClass(activity == null ? null : activity.getClass(), size);
    }

    /** 메인·인게임 설정 톱니바퀴에서 공용으로 띄우는 화면 크기 선택 창. */
    public static void showOverlay(Activity activity, GameOverlay overlay,
            Runnable onBack, Runnable beforeRecreate) {
        Size now = get(activity);
        List<GameOverlay.Choice> options = new ArrayList<>();
        for (Size size : Size.values()) {
            options.add(new GameOverlay.Choice((size == now ? "● " : "") + size.label,
                    size == now ? PixelUi.Tone.BLUE : PixelUi.Tone.WHITE, () -> {
                        if (size == get(activity)) return;
                        set(activity, size);
                        if (beforeRecreate != null) beforeRecreate.run();
                        activity.recreate();
                    }));
        }
        options.add(new GameOverlay.Choice("뒤로", PixelUi.Tone.WHITE, onBack));
        overlay.show(GameOverlay.Banner.NONE, null, "화면 크기", "글자·버튼·카드 크기를 한꺼번에 조절합니다", true,
                options.toArray(new GameOverlay.Choice[0]));
    }

    /** 기기 원래 배율에 설정 배율을 곱해 넣는다. */
    static void apply(Resources res, Size size) {
        applyFactor(res, size.factor);
    }

    static void applyFactor(Resources res, float factor) {
        DisplayMetrics sys = Resources.getSystem().getDisplayMetrics();
        DisplayMetrics dm = res.getDisplayMetrics();
        dm.density = sys.density * factor;
        dm.scaledDensity = sys.scaledDensity * factor;
        dm.densityDpi = Math.round(sys.densityDpi * factor);
    }

    @Override
    public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
        applyFactor(activity.getResources(), effectiveFactor(activity, get(activity)));  // API 29+: super.onCreate보다 먼저
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        applyFactor(activity.getResources(), effectiveFactor(activity, get(activity)));  // 그보다 낮은 버전 (setContentView 전에 불림)
    }

    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityResumed(Activity activity) { }
    @Override public void onActivityPaused(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
