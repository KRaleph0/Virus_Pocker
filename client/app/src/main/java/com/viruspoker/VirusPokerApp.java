package com.viruspoker;

import android.app.Application;

import com.viruspoker.menu.ScreenCurtain;

public class VirusPokerApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new ScreenCurtain());
    }
}
