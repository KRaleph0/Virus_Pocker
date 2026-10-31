package com.viruspoker.ai.settings;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiPersona;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ReasoningLevel;

import java.util.Map;

/**
 * 사용자가 붙여넣은 API 키 또는 서비스 계정 JSON 문자열에서 공급자를 즉시 판별하고,
 * 원탭 빠른 시작을 위한 기본 별칭·추천 모델·기본 사용 한도를 제안하는 로컬 감지 유틸리티.
 *
 * <p>서버 {@code credentials.py}의 {@code detect_provider_from_secret} 및
 * {@code discovery.py}의 {@code recommend_quick_setup} 규칙과 동일하게 동작하여,
 * 네트워크 왕복 전에도 UI에서 즉각적인 피드백 배지를 표시할 수 있게 한다.</p>
 */
public final class SecretPatternDetector {

    public static final int MAX_ALIAS_LENGTH = 20;

    private SecretPatternDetector() {
    }

    /**
     * 입력된 비밀 문자열 패턴을 분석하여 감지 결과를 반환한다.
     * 판별할 수 없거나 빈 문자열이면 {@code null}을 반환한다.
     */
    public static DetectionResult detect(String rawSecret) {
        if (rawSecret == null) return null;
        String trimmed = rawSecret.trim();
        if (trimmed.isEmpty()) return null;

        // 1. Vertex AI 서비스 계정 JSON 감지
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                Map<String, Object> obj = AiJson.parseObject(trimmed);
                String type = AiJson.str(obj, "type", "");
                String projectId = AiJson.str(obj, "project_id", "");
                String privateKey = AiJson.str(obj, "private_key", "");
                String clientEmail = AiJson.str(obj, "client_email", "");
                if ("service_account".equals(type)
                        && !projectId.isEmpty()
                        && privateKey.contains("PRIVATE KEY")
                        && !clientEmail.isEmpty()) {
                    String defaultAlias = truncateAlias("GCP Vertex (" + projectId + ")");
                    CredentialSummary.LimitsConfig limits = new CredentialSummary.LimitsConfig(
                            "custom", 15, 300, 50, 0
                    );
                    return new DetectionResult(
                            "vertex",
                            "Google Cloud Vertex AI",
                            defaultAlias,
                            "vertex/gemini-4-argon",
                            "Gemini 4 Argon",
                            ReasoningLevel.MEDIUM,
                            AiPersona.BALANCED,
                            limits,
                            projectId,
                            clientEmail
                    );
                }
            } catch (IllegalArgumentException ignored) {
                return null;
            }
            return null;
        }

        // 2. Anthropic API 키 (sk-ant-...)
        if (trimmed.startsWith("sk-ant-") && trimmed.length() >= 16) {
            CredentialSummary.LimitsConfig limits = new CredentialSummary.LimitsConfig(
                    "anthropic_default", 20, 500, 60, 0
            );
            return new DetectionResult(
                    "anthropic",
                    "Anthropic (Claude)",
                    "Anthropic 키",
                    "anthropic/claude-sonnet-5-5",
                    "Claude Sonnet 5.5",
                    ReasoningLevel.MEDIUM,
                    AiPersona.BALANCED,
                    limits,
                    "",
                    ""
            );
        }

        // 3. Google AI Studio Gemini API 키 (AQ... 또는 AIza...)
        if ((trimmed.startsWith("AQ.") || trimmed.startsWith("AIza")) && trimmed.length() >= 20) {
            CredentialSummary.LimitsConfig limits = new CredentialSummary.LimitsConfig(
                    "gemini_free", 10, 250, 40, 8
            );
            return new DetectionResult(
                    "gemini",
                    "Google AI Studio (Gemini)",
                    "Gemini 무료 키",
                    "gemini/gemini-3.8-flash",
                    "Gemini 3.8 Flash",
                    ReasoningLevel.MEDIUM,
                    AiPersona.BALANCED,
                    limits,
                    "",
                    ""
            );
        }

        // 4. OpenAI API 키 (sk-proj-... 또는 sk-...)
        if (trimmed.startsWith("sk-") && !trimmed.startsWith("sk-ant-") && trimmed.length() >= 16) {
            CredentialSummary.LimitsConfig limits = new CredentialSummary.LimitsConfig(
                    "openai_default", 30, 500, 60, 0
            );
            return new DetectionResult(
                    "openai",
                    "OpenAI (GPT)",
                    "OpenAI 키",
                    "openai/gpt-6.1-sol",
                    "GPT-6.1 Sol",
                    ReasoningLevel.MEDIUM,
                    AiPersona.BALANCED,
                    limits,
                    "",
                    ""
            );
        }

        return null;
    }

    /** 별칭 문자열을 공백 제거 후 최대 20자로 정규화한다. 비어 있으면 기본 별칭을 반환한다. */
    public static String normalizeAlias(String rawAlias, String fallbackAlias) {
        String candidate = (rawAlias != null) ? rawAlias.trim() : "";
        if (candidate.isEmpty()) {
            candidate = (fallbackAlias != null && !fallbackAlias.trim().isEmpty())
                    ? fallbackAlias.trim()
                    : "내 AI 키";
        }
        return truncateAlias(candidate);
    }

    private static String truncateAlias(String s) {
        if (s == null) return "";
        return s.length() > MAX_ALIAS_LENGTH ? s.substring(0, MAX_ALIAS_LENGTH) : s;
    }

    /**
     * 비밀 값 패턴 감지 결과 및 원탭 빠른 시작 추천 설정.
     */
    public static final class DetectionResult {
        public final String provider;
        public final String providerLabel;
        public final String suggestedAlias;
        public final String recommendedModelKey;
        public final String recommendedModelLabel;
        public final ReasoningLevel recommendedReasoning;
        public final AiPersona recommendedPersona;
        public final CredentialSummary.LimitsConfig recommendedLimits;
        public final String vertexProjectId;
        public final String vertexClientEmail;

        public DetectionResult(
                String provider,
                String providerLabel,
                String suggestedAlias,
                String recommendedModelKey,
                String recommendedModelLabel,
                ReasoningLevel recommendedReasoning,
                AiPersona recommendedPersona,
                CredentialSummary.LimitsConfig recommendedLimits,
                String vertexProjectId,
                String vertexClientEmail
        ) {
            this.provider = provider;
            this.providerLabel = providerLabel;
            this.suggestedAlias = suggestedAlias;
            this.recommendedModelKey = recommendedModelKey;
            this.recommendedModelLabel = recommendedModelLabel;
            this.recommendedReasoning = recommendedReasoning;
            this.recommendedPersona = recommendedPersona;
            this.recommendedLimits = recommendedLimits;
            this.vertexProjectId = vertexProjectId != null ? vertexProjectId : "";
            this.vertexClientEmail = vertexClientEmail != null ? vertexClientEmail : "";
        }

        /** 화면 상단 원탭 안내 배지에 표시할 요약 문구를 반환한다. */
        public String summaryBadgeText() {
            if ("vertex".equals(provider) && !vertexProjectId.isEmpty()) {
                return "자동 감지: " + providerLabel + " (프로젝트: " + vertexProjectId + ")"
                        + " · 추천: " + recommendedModelLabel;
            }
            return "자동 감지: " + providerLabel
                    + " · 추천 모델: " + recommendedModelLabel
                    + " · 기본 한도: 분당 " + recommendedLimits.rpm
                    + " / 일 " + recommendedLimits.rpd
                    + " / 판당 " + recommendedLimits.perGame;
        }
    }
}
