package com.viruspoker.ai.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 지갑에 등록된 인증 정보 요약 (서버 {@code ai_wallet.credentials[]} 항목 대응).
 *
 * <p>원본 API 키나 서비스 계정 개인키 등 비밀 값은 절대 포함되지 않으며,
 * 마스킹된 힌트({@link #hint})와 공개 메타데이터({@link #publicMeta}), 사용 가능 모델 목록,
 * 사용 한도 설정({@link #limits}) 및 오늘 사용량({@link #usageToday})만 담는다.</p>
 */
public final class CredentialSummary {
    public final String id;
    public final String alias;
    public final String provider;
    public final String hint;
    public final Map<String, String> publicMeta;
    public final List<String> modelKeys;
    public final LimitsConfig limits;
    public final DailyUsage usageToday;
    public final String status;

    public CredentialSummary(
            String id,
            String alias,
            String provider,
            String hint,
            Map<String, String> publicMeta,
            List<String> modelKeys,
            LimitsConfig limits,
            DailyUsage usageToday,
            String status
    ) {
        this.id = id != null ? id : "";
        this.alias = alias != null ? alias : "";
        this.provider = provider != null ? provider : "";
        this.hint = hint != null ? hint : "…****";
        this.publicMeta = publicMeta != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(publicMeta))
                : Collections.emptyMap();
        this.modelKeys = modelKeys != null
                ? Collections.unmodifiableList(new ArrayList<>(modelKeys))
                : Collections.emptyList();
        this.limits = limits != null ? limits : LimitsConfig.defaultConfig();
        this.usageToday = usageToday != null ? usageToday : DailyUsage.empty();
        this.status = status != null ? status : "ok";
    }

    /** 연결 상태가 정상인지 여부를 반환한다. */
    public boolean isOk() {
        return "ok".equalsIgnoreCase(status);
    }

    /** 공급자 한국어/표시 이름을 반환한다. */
    public String providerDisplayName() {
        switch (provider.toLowerCase()) {
            case "gemini": return "Google AI Studio (Gemini)";
            case "vertex": return "Google Cloud Vertex AI";
            case "openai": return "OpenAI";
            case "anthropic": return "Anthropic";
            default: return provider;
        }
    }

    /** 카탈로그 정보와 결합하여 이 인증 정보로 사용할 수 있는 {@link ModelInfo} 목록을 반환한다. */
    public List<ModelInfo> resolveModels(ModelInfo.CatalogResponse catalog) {
        List<ModelInfo> resolved = new ArrayList<>(modelKeys.size());
        for (String key : modelKeys) {
            ModelInfo found = catalog != null ? catalog.findByKey(key) : null;
            resolved.add(found != null ? found : ModelInfo.fromModelKey(key));
        }
        return resolved;
    }

    /** 고정 지원 모델만 제품 표시 순서로 반환한다. 미지원 목록으로 되돌아가지 않는다. */
    public List<ModelInfo> resolveExposedModels(ModelInfo.CatalogResponse catalog) {
        List<ModelInfo> all = resolveModels(catalog);
        List<ModelInfo> filtered = new ArrayList<>();
        for (String key : ModelInfo.exposedModelKeys()) {
            for (ModelInfo model : all) {
                if (key.equals(model.key)) { filtered.add(model); break; }
            }
        }
        return Collections.unmodifiableList(filtered);
    }

    @SuppressWarnings("unchecked")
    public static CredentialSummary fromMap(Map<String, Object> map) {
        if (map == null) {
            throw new IllegalArgumentException("CredentialSummary 맵이 null입니다.");
        }
        String id = AiJson.str(map, "id", "");
        String alias = AiJson.str(map, "alias", "");
        String provider = AiJson.str(map, "provider", "");
        Map<String, String> meta = AiJson.strMap(map, "public_meta");
        String defaultHint = meta.containsKey("hint") ? meta.get("hint") : "…****";
        String hint = AiJson.str(map, "hint", defaultHint);

        List<String> modelKeys = new ArrayList<>();
        for (Object item : AiJson.arr(map, "models")) {
            if (item instanceof String) {
                modelKeys.add((String) item);
            } else if (item instanceof Map) {
                String k = AiJson.str((Map<String, Object>) item, "key", "");
                if (!k.isEmpty()) modelKeys.add(k);
            }
        }

        LimitsConfig limits = LimitsConfig.fromMap(AiJson.obj(map, "limits"));
        DailyUsage usageToday = DailyUsage.fromMap(AiJson.obj(map, "usage_today"), limits.rpd);
        String status = AiJson.str(map, "status", "ok");

        return new CredentialSummary(
                id, alias, provider, hint, meta, modelKeys, limits, usageToday, status
        );
    }

    public static CredentialSummary fromJson(String json) {
        return fromMap(AiJson.parseObject(json));
    }

    /**
     * 개별 인증 정보의 사용 한도 설정 (서버 {@code LimitConfig.to_dict()} 대응).
     */
    public static final class LimitsConfig {
        public final String preset;
        public final int rpm;
        public final int rpd;
        public final int perGame;
        public final int resetUtcHour;

        public LimitsConfig(String preset, int rpm, int rpd, int perGame, int resetUtcHour) {
            this.preset = preset != null ? preset : "custom";
            this.rpm = rpm;
            this.rpd = rpd;
            this.perGame = perGame;
            this.resetUtcHour = resetUtcHour;
        }

        public static LimitsConfig defaultConfig() {
            return new LimitsConfig("custom", 10, 250, 40, 0);
        }

        public static LimitsConfig fromMap(Map<String, Object> map) {
            if (map == null) return defaultConfig();
            return new LimitsConfig(
                    AiJson.str(map, "preset", "custom"),
                    AiJson.intVal(map, "rpm", 10),
                    AiJson.intVal(map, "rpd", 250),
                    AiJson.intVal(map, "per_game", 40),
                    AiJson.intVal(map, "reset_utc_hour", 0)
            );
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("preset", preset);
            m.put("rpm", rpm);
            m.put("rpd", rpd);
            m.put("per_game", perGame);
            m.put("reset_utc_hour", resetUtcHour);
            return m;
        }
    }

    /**
     * 인증 정보의 일일 누적 사용량 (서버 {@code RateLimiter.get_daily_usage()} 대응).
     */
    public static final class DailyUsage {
        public final int dailyCalls;
        public final int dailyLimit;
        public final int remainingDailyCalls;
        public final int dailyInputTokens;
        public final int dailyOutputTokens;
        public final double resetAt;

        public DailyUsage(
                int dailyCalls,
                int dailyLimit,
                int remainingDailyCalls,
                int dailyInputTokens,
                int dailyOutputTokens,
                double resetAt
        ) {
            this.dailyCalls = dailyCalls;
            this.dailyLimit = dailyLimit;
            this.remainingDailyCalls = remainingDailyCalls;
            this.dailyInputTokens = dailyInputTokens;
            this.dailyOutputTokens = dailyOutputTokens;
            this.resetAt = resetAt;
        }

        public int totalDailyTokens() {
            return dailyInputTokens + dailyOutputTokens;
        }

        public static DailyUsage empty() {
            return new DailyUsage(0, 250, 250, 0, 0, 0.0);
        }

        public static DailyUsage fromMap(Map<String, Object> map, int fallbackLimit) {
            if (map == null) {
                return new DailyUsage(0, fallbackLimit, fallbackLimit, 0, 0, 0.0);
            }
            int calls = AiJson.intVal(map, "daily_calls", 0);
            int limit = AiJson.intVal(map, "daily_limit", fallbackLimit);
            int remaining = AiJson.intVal(map, "remaining_daily_calls", Math.max(0, limit - calls));
            int inTok = AiJson.intVal(map, "daily_input_tokens", 0);
            int outTok = AiJson.intVal(map, "daily_output_tokens", 0);
            double resetAt = AiJson.doubleVal(map, "reset_at", 0.0);
            return new DailyUsage(calls, limit, remaining, inTok, outTok, resetAt);
        }
    }

    /**
     * 원탭 빠른 시작 추천 설정 (서버 {@code ai_provider_detected} 및 {@code quick_setup} 대응).
     */
    public static final class QuickSetup {
        public final String provider;
        public final String recommendedModelKey;
        public final String recommendedModelLabel;
        public final ReasoningLevel recommendedReasoning;
        public final AiPersona recommendedPersona;
        public final LimitsConfig recommendedLimits;

        public QuickSetup(
                String provider,
                String recommendedModelKey,
                String recommendedModelLabel,
                ReasoningLevel recommendedReasoning,
                AiPersona recommendedPersona,
                LimitsConfig recommendedLimits
        ) {
            this.provider = provider != null ? provider : "";
            this.recommendedModelKey = recommendedModelKey != null ? recommendedModelKey : "";
            this.recommendedModelLabel = recommendedModelLabel != null ? recommendedModelLabel : "";
            this.recommendedReasoning = recommendedReasoning != null ? recommendedReasoning : ReasoningLevel.MEDIUM;
            this.recommendedPersona = recommendedPersona != null ? recommendedPersona : AiPersona.BALANCED;
            this.recommendedLimits = recommendedLimits != null ? recommendedLimits : LimitsConfig.defaultConfig();
        }

        public static QuickSetup fromMap(Map<String, Object> map) {
            if (map == null) return null;
            return new QuickSetup(
                    AiJson.str(map, "provider", ""),
                    AiJson.str(map, "recommended_model_key", ""),
                    AiJson.str(map, "recommended_model_label", ""),
                    ReasoningLevel.fromWire(AiJson.str(map, "recommended_reasoning", "medium")),
                    AiPersona.fromWire(AiJson.str(map, "recommended_persona", "balanced")),
                    LimitsConfig.fromMap(AiJson.obj(map, "recommended_limits"))
            );
        }

        public static QuickSetup fromJson(String json) {
            return fromMap(AiJson.parseObject(json));
        }
    }

    /**
     * 지갑의 기본 실행 연결 복합 키 ({@code credential_id + model_key}).
     */
    public static final class DefaultConnection {
        public final String credentialId;
        public final String modelKey;

        public DefaultConnection(String credentialId, String modelKey) {
            this.credentialId = credentialId != null ? credentialId : "";
            this.modelKey = modelKey != null ? modelKey : "";
        }

        public boolean matches(String credId, String mKey) {
            return credentialId.equals(credId) && modelKey.equals(mKey);
        }

        public static DefaultConnection fromMap(Map<String, Object> map) {
            if (map == null) return null;
            String cid = AiJson.str(map, "credential_id", "");
            String mk = AiJson.str(map, "model_key", "");
            if (cid.isEmpty() || mk.isEmpty()) return null;
            return new DefaultConnection(cid, mk);
        }
    }

    /**
     * 지갑 및 대기실 인라인 선택 칩에 표시할 실행 연결 항목 ({@code Credential × 노출 모델}).
     */
    public static final class ConnectionOption {
        public final String credentialId;
        public final String credentialAlias;
        public final String provider;
        public final String modelKey;
        public final String modelLabel;
        public final String iconKey;
        public final boolean isDefault;

        public ConnectionOption(
                String credentialId,
                String credentialAlias,
                String provider,
                String modelKey,
                String modelLabel,
                String iconKey,
                boolean isDefault
        ) {
            this.credentialId = credentialId != null ? credentialId : "";
            this.credentialAlias = credentialAlias != null ? credentialAlias : "";
            this.provider = provider != null ? provider : "";
            this.modelKey = modelKey != null ? modelKey : "";
            this.modelLabel = modelLabel != null ? modelLabel : this.modelKey;
            this.iconKey = iconKey != null ? iconKey : "generic";
            this.isDefault = isDefault;
        }

        public String chipLabel() {
            if (credentialAlias.isEmpty()) return modelLabel;
            return credentialAlias + " · " + modelLabel;
        }
    }

    /**
     * 서버의 {@code ai_wallet} 메시지 응답 전체.
     */
    public static final class WalletResponse {
        public final String walletId;
        public final String scope;
        public final List<CredentialSummary> credentials;
        public final String addedCredentialId;
        public final QuickSetup quickSetup;
        public final DefaultConnection defaultConnection;

        public WalletResponse(
                String walletId,
                List<CredentialSummary> credentials,
                String addedCredentialId,
                QuickSetup quickSetup
        ) {
            this(walletId, credentials, addedCredentialId, quickSetup, "device", null);
        }

        public WalletResponse(String walletId, List<CredentialSummary> credentials,
                              String addedCredentialId, QuickSetup quickSetup, String scope) {
            this(walletId, credentials, addedCredentialId, quickSetup, scope, null);
        }

        public WalletResponse(
                String walletId,
                List<CredentialSummary> credentials,
                String addedCredentialId,
                QuickSetup quickSetup,
                String scope,
                DefaultConnection defaultConnection
        ) {
            this.scope = scope != null ? scope : "device";
            this.walletId = walletId != null ? walletId : "";
            this.credentials = Collections.unmodifiableList(new ArrayList<>(credentials));
            this.addedCredentialId = addedCredentialId;
            this.quickSetup = quickSetup;
            this.defaultConnection = defaultConnection;
        }

        public static WalletResponse fromMap(Map<String, Object> map) {
            String walletId = AiJson.str(map, "wallet_id", "");
            List<CredentialSummary> creds = new ArrayList<>();
            for (Map<String, Object> c : AiJson.objList(map, "credentials")) {
                creds.add(CredentialSummary.fromMap(c));
            }
            String addedId = AiJson.nullableStr(map, "added_credential_id");
            QuickSetup quick = QuickSetup.fromMap(AiJson.obj(map, "quick_setup"));
            DefaultConnection defConn = DefaultConnection.fromMap(AiJson.obj(map, "default_connection"));
            return new WalletResponse(
                    walletId, creds, addedId, quick, AiJson.str(map, "scope", "device"), defConn
            );
        }

        public static WalletResponse fromJson(String json) {
            return fromMap(AiJson.parseObject(json));
        }

        /** ID로 인증 정보를 조회한다. 없으면 null. */
        public CredentialSummary findById(String credentialId) {
            if (credentialId == null) return null;
            for (CredentialSummary c : credentials) {
                if (credentialId.equals(c.id)) {
                    return c;
                }
            }
            return null;
        }

        /** 지정한 (인증 정보 ID, 모델 키)가 현재 지갑의 기본 실행 연결인지 확인한다. */
        public boolean isDefaultConnection(String credentialId, String modelKey) {
            return defaultConnection != null && defaultConnection.matches(credentialId, modelKey);
        }

        /** 저장된 기본값이 현재 선택 가능한 연결일 때만 반환한다. 다른 키로 대체하지 않는다. */
        public ConnectionOption resolveDefaultConnection(ModelInfo.CatalogResponse catalog) {
            for (ConnectionOption option : activeConnections(catalog)) {
                if (option.isDefault) return option;
            }
            return null;
        }

        /** 정상 상태인 인증 정보들과 그 노출 모델들을 펼쳐 활성 실행 연결 목록을 반환한다. */
        public List<ConnectionOption> activeConnections(ModelInfo.CatalogResponse catalog) {
            List<ConnectionOption> list = new ArrayList<>();
            for (CredentialSummary cred : credentials) {
                if (!cred.isOk()) continue;
                List<ModelInfo> models = cred.resolveExposedModels(catalog);
                for (ModelInfo m : models) {
                    boolean isDef = isDefaultConnection(cred.id, m.key);
                    list.add(new ConnectionOption(
                            cred.id, cred.alias, cred.provider, m.key, m.label, m.iconKey, isDef
                    ));
                }
            }
            return list;
        }
    }
}
