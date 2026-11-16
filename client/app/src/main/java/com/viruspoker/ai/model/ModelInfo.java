package com.viruspoker.ai.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 카탈로그 또는 동적 탐색(Discovery/Probe)으로 확인된 AI 모델 정보
 * (서버 {@code ModelSpec.to_dict()} 및 {@code ai_models.models[]} 대응).
 */
public final class ModelInfo {
    /**
     * 지갑·연결 현황·대기실 인라인 칩에 기본 노출하는 고정 지원 모델(6종) 식별자 집합.
     */
    private static final Set<String> EXPOSED_MODEL_KEYS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "gemini/gemini-3.8-flash",
                    "vertex/gemini-3.8-flash",
                    "vertex/deepseek-v4.1-flash-1017",
                    "vertex/meta/llama-4-scout-17b-16e-instruct-maas",
                    "openai/gpt-6-luna",
                    "anthropic/claude-haiku-5-5"
            ))
    );

    public static Set<String> exposedModelKeys() { return EXPOSED_MODEL_KEYS; }

    public static boolean isExposedModelKey(String key) {
        return key != null && EXPOSED_MODEL_KEYS.contains(key.trim());
    }
    public final String key;
    public final String label;
    public final String provider;
    public final String iconKey;
    public final boolean supportsReasoning;
    public final boolean isDynamic;
    public final String tier;
    public final String reasoningNote;
    public final String availabilityNote;

    public ModelInfo(
            String key,
            String label,
            String provider,
            String iconKey,
            boolean supportsReasoning,
            boolean isDynamic,
            String tier
    ) {
        this(key, label, provider, iconKey, supportsReasoning, isDynamic, tier, "", "");
    }

    public ModelInfo(String key, String label, String provider, String iconKey,
                     boolean supportsReasoning, boolean isDynamic, String tier,
                     String reasoningNote, String availabilityNote) {
        this.key = key != null ? key : "";
        this.label = label != null && !label.isEmpty() ? label : this.key;
        this.provider = provider != null ? provider : "";
        this.iconKey = iconKey != null && !iconKey.isEmpty() ? iconKey : "generic";
        this.supportsReasoning = supportsReasoning;
        this.isDynamic = isDynamic;
        this.tier = tier != null && !tier.isEmpty() ? tier : "flagship";
        this.reasoningNote = reasoningNote != null ? reasoningNote : "";
        this.availabilityNote = availabilityNote != null ? availabilityNote : "";
    }

    /** JSON 객체 맵으로부터 {@link ModelInfo}를 생성한다. */
    public static ModelInfo fromMap(Map<String, Object> map) {
        if (map == null) {
            throw new IllegalArgumentException("ModelInfo 맵이 null입니다.");
        }
        String key = AiJson.str(map, "key", "");
        String label = AiJson.str(map, "label", key);
        String provider = AiJson.str(map, "provider", inferProviderFromKey(key));
        String iconKey = AiJson.str(map, "icon_key", "generic");
        boolean supportsReasoning = AiJson.bool(map, "supports_reasoning", false);
        boolean isDynamic = AiJson.bool(map, "is_dynamic", false);
        String tier = AiJson.str(map, "tier", "flagship");
        return new ModelInfo(key, label, provider, iconKey, supportsReasoning, isDynamic, tier,
                AiJson.str(map, "reasoning_note", ""), AiJson.str(map, "availability_note", ""));
    }

    /** 단일 모델 JSON 문자열을 파싱한다. */
    public static ModelInfo fromJson(String json) {
        return fromMap(AiJson.parseObject(json));
    }

    /** 모델 키 문자열만 있을 때 기본 표시용 {@link ModelInfo}를 합성한다. */
    public static ModelInfo fromModelKey(String modelKey) {
        String key = modelKey != null ? modelKey.trim() : "";
        String provider = inferProviderFromKey(key);
        int slash = key.indexOf('/');
        String shortId = slash >= 0 ? key.substring(slash + 1) : key;
        String iconKey = inferIconKey(provider, shortId);
        return new ModelInfo(key, shortId, provider, iconKey, true, false, "flagship");
    }

    private static String inferProviderFromKey(String key) {
        if (key == null) return "";
        int slash = key.indexOf('/');
        return slash > 0 ? key.substring(0, slash) : "";
    }

    private static String inferIconKey(String provider, String shortId) {
        String lower = (shortId != null ? shortId : "").toLowerCase();
        if (lower.contains("claude")) return "claude";
        if (lower.contains("grok")) return "grok";
        if (lower.contains("deepseek")) return "deepseek";
        if (lower.contains("llama")) return "llama";
        if (lower.contains("glm")) return "glm";
        if (lower.contains("gemini")) return "gemini";
        if (lower.contains("gpt") || lower.contains("o1") || lower.contains("o3") || lower.contains("o4")) {
            return "gpt";
        }
        if ("gemini".equals(provider)) return "gemini";
        if ("anthropic".equals(provider)) return "claude";
        if ("openai".equals(provider)) return "gpt";
        return "generic";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ModelInfo)) return false;
        ModelInfo that = (ModelInfo) o;
        return supportsReasoning == that.supportsReasoning
                && isDynamic == that.isDynamic
                && Objects.equals(key, that.key)
                && Objects.equals(label, that.label)
                && Objects.equals(provider, that.provider)
                && Objects.equals(iconKey, that.iconKey)
                && Objects.equals(tier, that.tier)
                && Objects.equals(reasoningNote, that.reasoningNote)
                && Objects.equals(availabilityNote, that.availabilityNote);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, label, provider, iconKey, supportsReasoning, isDynamic, tier,
                reasoningNote, availabilityNote);
    }

    /**
     * 공급자별 기본 사용 한도 프리셋 (서버 {@code LimitPreset.to_dict()} 및 {@code ai_models.presets[]} 대응).
     */
    public static final class LimitPreset {
        public final String key;
        public final String provider;
        public final String label;
        public final int rpm;
        public final int rpd;
        public final int perGame;
        public final int resetUtcHour;
        public final String description;

        public LimitPreset(
                String key,
                String provider,
                String label,
                int rpm,
                int rpd,
                int perGame,
                int resetUtcHour,
                String description
        ) {
            this.key = key != null ? key : "custom";
            this.provider = provider != null ? provider : "all";
            this.label = label != null ? label : this.key;
            this.rpm = rpm;
            this.rpd = rpd;
            this.perGame = perGame;
            this.resetUtcHour = resetUtcHour;
            this.description = description != null ? description : "";
        }

        public static LimitPreset fromMap(Map<String, Object> map) {
            return new LimitPreset(
                    AiJson.str(map, "key", "custom"),
                    AiJson.str(map, "provider", "all"),
                    AiJson.str(map, "label", "직접 설정"),
                    AiJson.intVal(map, "rpm", 10),
                    AiJson.intVal(map, "rpd", 250),
                    AiJson.intVal(map, "per_game", 40),
                    AiJson.intVal(map, "reset_utc_hour", 0),
                    AiJson.str(map, "description", "")
            );
        }
    }

    /**
     * 서버의 {@code ai_models} 메시지 응답 전체 ({@code models} + {@code presets}).
     */
    public static final class CatalogResponse {
        public final List<ModelInfo> models;
        public final List<LimitPreset> presets;

        public CatalogResponse(List<ModelInfo> models, List<LimitPreset> presets) {
            this.models = Collections.unmodifiableList(new ArrayList<>(models));
            this.presets = Collections.unmodifiableList(new ArrayList<>(presets));
        }

        public static CatalogResponse fromMap(Map<String, Object> map) {
            List<ModelInfo> models = new ArrayList<>();
            for (Map<String, Object> m : AiJson.objList(map, "models")) {
                models.add(ModelInfo.fromMap(m));
            }
            List<LimitPreset> presets = new ArrayList<>();
            for (Map<String, Object> p : AiJson.objList(map, "presets")) {
                presets.add(LimitPreset.fromMap(p));
            }
            return new CatalogResponse(models, presets);
        }

        public static CatalogResponse fromJson(String json) {
            return fromMap(AiJson.parseObject(json));
        }

        /** 카탈로그 키로 {@link ModelInfo}를 조회한다. 없으면 null. */
        public ModelInfo findByKey(String modelKey) {
            if (modelKey == null) return null;
            for (ModelInfo m : models) {
                if (modelKey.equals(m.key)) {
                    return m;
                }
            }
            return null;
        }
    }
}
