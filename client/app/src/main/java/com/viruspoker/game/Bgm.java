package com.viruspoker.game;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;

/**
 * 배경음 (한 번에 한 곡, 반복 재생). 곡은 res/raw에 두고 resOf()에 등록한다.
 *
 * 어느 곡을 틀지는 앱 전체에서 한 곳(Lifecycle)이 정한다: 게임 화면이면 인게임 곡, 그 밖의 화면은 로비 곡.
 * 메뉴 화면끼리 오가도 로비 곡은 끊기지 않고, 앱이 화면에서 사라지면 멈췄다가 돌아오면 다시 튼다.
 */
public final class Bgm {
    /** 인게임 루프 (res/raw/bgm_ingame). */
    public static final String INGAME = "bgm_ingame";
    /** 로비·메뉴 루프 (res/raw/bgm_lobby). */
    public static final String LOBBY = "bgm_lobby";

    /** 설정 100%일 때의 실제 음량: 효과음보다 한참 작게 깔아 둔다. */
    private static final float MAX_VOLUME = 0.55f;
    private static final float DEFAULT_LEVEL = 0.6f;
    private static final String PREFS = "ui";
    private static final String KEY_LEVEL = "bgm_level";

    private static MediaPlayer player;
    private static String current;
    /** 설정 음량 0~1 (0이면 끔). */
    private static Float level;

    private Bgm() {
    }

    /**
     * 곡마다 원본 음량이 달라 맞춰 주는 값. 원본 평균 음량: 인게임 -22dB, 로비 -15dB
     * → 로비 곡을 약 7dB 줄여 두 곡이 비슷하게 들리게 한다.
     */
    private static float gain(String name) {
        return LOBBY.equals(name) ? 0.42f : 1f;
    }

    /** name 곡을 반복 재생한다. 이미 그 곡이 나오고 있으면 그대로 둔다. */
    public static synchronized void start(Context context, String name) {
        if (!isOn(context)) return;
        if (player != null && name.equals(current)) {
            if (!player.isPlaying()) player.start();
            return;
        }
        release();
        Context app = context.getApplicationContext();
        int res = resOf(name);
        if (res == 0) return;  // 모르는 곡
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int sessionId = am != null ? am.generateAudioSessionId() : AudioManager.ERROR;
        MediaPlayer mp = null;
        if (sessionId != AudioManager.ERROR && sessionId > 0) {
            try {
                mp = MediaPlayer.create(app, res, attrs, sessionId);
            } catch (RuntimeException ignored) {
                mp = null;
            }
        }
        if (mp == null) {
            mp = MediaPlayer.create(app, res);
            if (mp != null) mp.setAudioAttributes(attrs);
        }
        if (mp == null) return;
        mp.setLooping(true);
        current = name;
        player = mp;
        applyVolume(context);
        mp.start();
    }

    /**
     * 곡 이름 → 리소스. 이름으로 찾는(getIdentifier) 대신 직접 가리켜야
     * 나중에 릴리스 빌드에서 리소스 줄이기(R8)를 켜도 곡이 지워지지 않는다. 곡을 추가하면 여기도 한 줄.
     */
    private static int resOf(String name) {
        if (INGAME.equals(name)) return com.viruspoker.R.raw.bgm_ingame;
        if (LOBBY.equals(name)) return com.viruspoker.R.raw.bgm_lobby;
        return 0;
    }

    /** 멈추고 자원을 놓는다. */
    public static synchronized void stop() {
        release();
    }

    private static void applyVolume(Context context) {
        if (player == null) return;
        float v = level(context) * MAX_VOLUME * gain(current);
        player.setVolume(v, v);
    }

    private static void release() {
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) {
                // 이미 멈춘 상태
            }
            player.release();
            player = null;
        }
        current = null;
    }

    public static boolean isOn(Context context) {
        return level(context) > 0f;
    }

    public static float level(Context context) {
        if (level == null) {
            level = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_LEVEL, DEFAULT_LEVEL);
        }
        return level;
    }

    /** 설정 슬라이더: 0이면 바로 멈추고, 올리면 지금 곡 음량을 바로 바꾼다. 꺼져 있었으면 name 곡을 다시 튼다. */
    public static synchronized void setLevel(Context context, float value, String name) {
        level = value;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_LEVEL, value).apply();
        if (value <= 0f) {
            stop();
        } else if (player != null) {
            applyVolume(context);
        } else if (name != null) {
            start(context, name);
        }
    }

    /**
     * 앱 전체 화면 전환에 맞춰 곡을 고른다. VirusPokerApp에서 한 번 등록한다.
     * 화면이 하나라도 보이면 그 화면에 맞는 곡, 모두 사라지면(홈 버튼 등) 멈춤.
     */
    public static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        private int started;

        @Override
        public void onActivityStarted(Activity a) {
            started++;
            start(a, a instanceof GameActivity ? INGAME : LOBBY);
        }

        @Override
        public void onActivityStopped(Activity a) {
            started = Math.max(0, started - 1);
            if (started == 0) stop();
        }

        @Override public void onActivityCreated(Activity a, Bundle b) { }
        @Override public void onActivityResumed(Activity a) { }
        @Override public void onActivityPaused(Activity a) { }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
        @Override public void onActivityDestroyed(Activity a) { }
    }
}
