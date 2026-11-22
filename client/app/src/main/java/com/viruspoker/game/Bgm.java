package com.viruspoker.game;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;

/**
 * 배경음 (한 번에 한 곡, 반복 재생). 곡 파일은 res/raw에 이름으로 찾는다.
 * 파일이 아직 없으면 조용히 아무것도 하지 않으므로, 음악은 나중에 파일만 넣으면 된다.
 *
 * 쓰는 곳: 화면의 onStart에서 start(이름), onStop에서 stop().
 */
public final class Bgm {
    /** 인게임 루프. res/raw/bgm_ingame.ogg (또는 .mp3/.wav)를 넣으면 재생된다. */
    public static final String INGAME = "bgm_ingame";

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

    /** name 곡을 반복 재생한다. 이미 그 곡이 나오고 있으면 그대로 둔다. */
    public static synchronized void start(Context context, String name) {
        if (!isOn(context)) return;
        if (player != null && name.equals(current)) {
            if (!player.isPlaying()) player.start();
            return;
        }
        release();
        Context app = context.getApplicationContext();
        int res = app.getResources().getIdentifier(name, "raw", app.getPackageName());
        if (res == 0) return;  // 아직 파일이 없다
        MediaPlayer mp = MediaPlayer.create(app, res, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(), 0);
        if (mp == null) return;
        mp.setLooping(true);
        float v = level(context) * MAX_VOLUME;
        mp.setVolume(v, v);
        mp.start();
        player = mp;
        current = name;
    }

    /** 화면을 벗어날 때 멈추고 자원을 놓는다. */
    public static synchronized void stop() {
        release();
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

    /** 설정 슬라이더: 0이면 바로 멈추고, 올리면 지금 곡 음량을 바로 바꾼다. name이 있으면 꺼져 있던 곡도 다시 튼다. */
    public static synchronized void setLevel(Context context, float value, String name) {
        level = value;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_LEVEL, value).apply();
        if (value <= 0f) {
            stop();
        } else if (player != null) {
            float v = value * MAX_VOLUME;
            player.setVolume(v, v);
        } else if (name != null) {
            start(context, name);
        }
    }
}
