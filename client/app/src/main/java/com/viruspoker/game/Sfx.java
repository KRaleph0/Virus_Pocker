package com.viruspoker.game;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import com.viruspoker.R;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 인게임 효과음. 짧은 소리 여러 개를 겹쳐 내므로 SoundPool로 미리 읽어 둔다.
 * 설정의 "효과음" 토글로 끌 수 있고, 아직 다 읽지 못한 소리는 조용히 건너뛴다.
 */
public final class Sfx {
    /**
     * 소리마다 기본 음량을 따로 둔다. 원본 평균 음량이 -13~-27dB로 제각각이라
     * 자주 울리는 큰 소리(넘기기·격리)는 줄이고 작은 소리는 그대로 둔다.
     */
    public enum Sound {
        /** 패배 폭발. */
        DEFEAT(R.raw.sfx_explosion_medium, 0.9f),
        /** 카드가 격리소에 들어감 (카드를 먹음). */
        QUARANTINE(R.raw.sfx_power_down, 0.55f),
        /** 내 격리소 위험 경고 (같은 종류 3장 / 하이랜더 직전). */
        DANGER(R.raw.sfx_ghost, 1f),
        /** 카드를 넘김. */
        GIVE(R.raw.sfx_jump_short, 0.5f),
        /** 방화벽 설치 (발동 때는 울리지 않는다). */
        FIREWALL(R.raw.sfx_power_up, 0.65f),
        /** P2P공유: 모은 카드를 섞음. */
        SHUFFLE(R.raw.sfx_card_fan, 1f),
        /** P2P공유: 모든 손패를 가운데로 모음. */
        GATHER(R.raw.sfx_paper_move, 1f),
        /** 익스플로잇을 받음. */
        DRAW(R.raw.sfx_card_draw, 0.8f),
        /** 검역 판정: 선언 적중 (적중 이펙트와 함께). */
        HIT(R.raw.sfx_coin, 0.55f),
        /** 검역 판정: 선언 빗나감 (빗나감 이펙트와 함께). */
        MISS(R.raw.sfx_hurt, 0.55f),
        /** 익스플로잇 사용 (원본이 -23dB로 작아 그대로). */
        EXPLOIT(R.raw.sfx_chime_positive, 1f);

        final int res;
        final float volume;

        Sound(int res, float volume) {
            this.res = res;
            this.volume = volume;
        }
    }

    private static final String PREFS = "ui";
    private static final String KEY_LEVEL = "sfx_level";
    private static final float DEFAULT_LEVEL = 0.8f;

    private static SoundPool pool;
    private static final Map<Sound, Integer> ids = new EnumMap<>(Sound.class);
    private static final Set<Integer> loaded = new HashSet<>();
    /** 설정 음량 0~1 (0이면 끔). */
    private static Float level;

    private Sfx() {
    }

    /** 게임 화면을 열 때 한 번 불러 소리를 미리 읽어 둔다 (이미 읽었으면 아무것도 안 함). */
    public static synchronized void preload(Context context) {
        if (pool != null) return;
        pool = new SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .build();
        pool.setOnLoadCompleteListener((p, sampleId, status) -> {
            if (status == 0) {
                synchronized (Sfx.class) {
                    loaded.add(sampleId);
                }
            }
        });
        Context app = context.getApplicationContext();
        for (Sound s : Sound.values()) ids.put(s, pool.load(app, s.res, 1));
    }

    public static void play(Context context, Sound sound) {
        play(context, sound, 1f);
    }

    /** scale: 기본 음량에 곱하는 값 (예: 상대 격리는 작게). */
    public static synchronized void play(Context context, Sound sound, float scale) {
        if (!isOn(context)) return;
        if (pool == null) preload(context);
        Integer id = ids.get(sound);
        if (id == null || !loaded.contains(id)) return;
        float v = Math.max(0f, Math.min(1f, sound.volume * scale * level(context)));
        pool.play(id, v, v, 1, 0, 1f);
    }

    /** 연출 단계와 같은 순간에 소리를 내는 즉시 단계. */
    public static TableFx.Step step(Context context, Sound sound, float scale) {
        return TableFx.instant(() -> play(context, sound, scale));
    }

    public static TableFx.Step step(Context context, Sound sound) {
        return step(context, sound, 1f);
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

    /** 설정 슬라이더. */
    public static void setLevel(Context context, float value) {
        level = value;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_LEVEL, value).apply();
    }

    /** 슬라이더에서 손을 뗐을 때 바뀐 크기를 짧게 들려준다. */
    public static void preview(Context context) {
        play(context, Sound.GIVE);
    }
}
