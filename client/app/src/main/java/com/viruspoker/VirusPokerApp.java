package com.viruspoker;

import android.app.Application;

import com.viruspoker.game.Bgm;
import com.viruspoker.menu.ScreenCurtain;
import com.viruspoker.menu.UiScale;

public class VirusPokerApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new UiScale());  // 화면 크기 설정을 화면이 만들어지기 전에
        registerActivityLifecycleCallbacks(new ScreenCurtain());
        registerActivityLifecycleCallbacks(new Bgm.Lifecycle());  // 게임 화면은 인게임 곡, 나머지는 로비 곡
    }
}
