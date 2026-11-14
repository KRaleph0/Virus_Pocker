package com.viruspoker.ai.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code PROTOCOL.md} 8절에 정의된 AI 관련 클라이언트→서버 요청 메시지 생성기 및
 * 서버→클라이언트 알림/이벤트 해석 헬퍼.
 */
public final class AiProtocolMessages {

    private AiProtocolMessages() {
    }

    // ---- 클라이언트 → 서버 메시지 생성 ----

    /** {@code ai_wallet_open}: 접속 후 32B 기기 키로 지갑을 연다. */
    public static String aiWalletOpen(String walletId, String deviceKeyEncoded) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "ai_wallet_open");
        if (walletId != null && !walletId.isEmpty()) {
            m.put("wallet_id", walletId);
        }
        m.put("device_key", deviceKeyEncoded);
        return AiJson.toJson(m);
    }

    /** {@code list_ai_models}: 카탈로그 모델 목록 및 사용 한도 프리셋을 요청한다. */
    public static String listAiModels() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "list_ai_models");
        return AiJson.toJson(m);
    }

    /** {@code detect_ai_provider}: 붙여넣은 키 문자열로 공급자 자동 감지 및 원탭 추천 설정을 요청한다. */
    public static String detectAiProvider(String secret) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "detect_ai_provider");
        m.put("secret", secret);
        return AiJson.toJson(m);
    }

    /** {@code add_credential}: 인증 정보를 등록한다 ({@code provider}가 null/비어있으면 서버에서 자동 감지). */
    public static String addCredential(
            String provider,
            String alias,
            String secret,
            String location,
            CredentialSummary.LimitsConfig limits
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "add_credential");
        if (provider != null && !provider.isEmpty()) {
            m.put("provider", provider);
        }
        m.put("alias", alias);
        m.put("secret", secret);
        if (location != null && !location.isEmpty()) {
            m.put("location", location);
        }
        if (limits != null) {
            m.put("limits", limits.toMap());
        }
        return AiJson.toJson(m);
    }

    /** {@code probe_ai_model}: 카탈로그/목록 외 모델(또는 Vertex 파트너 모델)을 단건 검증 후 등록한다. */
    public static String probeAiModel(String credentialId, String modelId, String location) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "probe_ai_model");
        m.put("credential_id", credentialId);
        m.put("model_id", modelId);
        if (location != null && !location.isEmpty()) {
            m.put("location", location);
        }
        return AiJson.toJson(m);
    }

    /** {@code update_credential}: 등록된 인증 정보의 별칭·사용 한도를 수정한다. */
    public static String updateCredential(
            String credentialId,
            String alias,
            CredentialSummary.LimitsConfig limits
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "update_credential");
        m.put("id", credentialId);
        if (alias != null) {
            m.put("alias", alias);
        }
        if (limits != null) {
            m.put("limits", limits.toMap());
        }
        return AiJson.toJson(m);
    }

    /** {@code remove_credential}: 등록된 인증 정보를 삭제한다. */
    public static String removeCredential(String credentialId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "remove_credential");
        m.put("id", credentialId);
        return AiJson.toJson(m);
    }

    /** {@code check_credential}: 인증 정보의 연결 상태 및 모델 목록을 다시 확인한다. */
    public static String checkCredential(String credentialId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "check_credential");
        m.put("id", credentialId);
        return AiJson.toJson(m);
    }

    /** {@code set_default_connection}: 지갑의 기본 실행 연결({@code credential_id + model_key})을 저장한다. */
    public static String setDefaultConnection(String credentialId, String modelKey) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "set_default_connection");
        m.put("credential_id", credentialId);
        m.put("model_key", modelKey);
        return AiJson.toJson(m);
    }

    /** {@code set_room_ai_connection}: 대기실에서 본인 소유 NPC 전원의 실행 연결을 일괄 변경한다. */
    public static String setRoomAiConnection(String credentialId, String modelKey) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "set_room_ai_connection");
        m.put("credential_id", credentialId);
        m.put("model_key", modelKey);
        return AiJson.toJson(m);
    }

    /**
     * {@code add_ai_seat}: 대기실 빈자리에 AI 참가자를 추가한다
     * (단일 최적 추론 설정 {@link ReasoningLevel#MEDIUM} 자동 적용).
     */
    public static String addAiSeat(
            String modelKey,
            String credentialId,
            AiPersona persona
    ) {
        return addAiSeat(modelKey, credentialId, ReasoningLevel.MEDIUM, persona);
    }

    /** {@code add_ai_seat}: 방/지갑 기본 연결로 고정 NPC를 추가한다. */
    public static String addAiSeat(String npcId) {
        return addAiSeat(npcId, (String) null, (String) null);
    }

    /** {@code add_ai_seat}: 대기실 빈자리에 고정 NPC를 추가한다 ({@code npcId}·선택적 연결 지정). */
    public static String addAiSeat(String npcId, String modelKey, String credentialId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "add_ai_seat");
        if (npcId != null && !npcId.isEmpty()) {
            m.put("npc_id", npcId);
        }
        if (modelKey != null && !modelKey.isEmpty()) {
            m.put("model_key", modelKey);
        }
        if (credentialId != null && !credentialId.isEmpty()) {
            m.put("credential_id", credentialId);
        }
        return AiJson.toJson(m);
    }

    /** {@code add_ai_seat}: 대기실 빈자리에 AI 참가자를 추가한다. */
    public static String addAiSeat(
            String modelKey,
            String credentialId,
            ReasoningLevel reasoning,
            AiPersona persona
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "add_ai_seat");
        m.put("model_key", modelKey);
        m.put("credential_id", credentialId);
        if (reasoning != null) {
            m.put("reasoning", reasoning.wire);
        }
        if (persona != null) {
            m.put("persona", persona.wire);
        }
        return AiJson.toJson(m);
    }

    /**
     * {@code update_ai_seat}: 배치된 AI 좌석의 NPC 또는 연결 설정을 변경한다.
     * 기존 연결을 유지하고 NPC만 바꿀 때는 {@code modelKey}, {@code credentialId}에 {@code null}을 전달한다.
     */
    public static String updateAiSeatNpc(
            String aiId,
            String npcId,
            String modelKey,
            String credentialId
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "update_ai_seat");
        m.put("ai_id", aiId);
        if (npcId != null && !npcId.isEmpty()) {
            m.put("npc_id", npcId);
        }
        if (modelKey != null && !modelKey.isEmpty()) {
            m.put("model_key", modelKey);
        }
        if (credentialId != null && !credentialId.isEmpty()) {
            m.put("credential_id", credentialId);
        }
        return AiJson.toJson(m);
    }

    /**
     * {@code update_ai_seat}: AI 좌석의 페르소나·모델·인증 정보를 변경한다
     * (게임 진행 중에는 {@code modelKey}, {@code credentialId}를 null로 두어 페르소나만 변경).
     */
    public static String updateAiSeat(
            String aiId,
            AiPersona persona,
            String modelKey,
            String credentialId
    ) {
        return updateAiSeat(aiId, null, persona, modelKey, credentialId);
    }

    /** {@code update_ai_seat}: AI 좌석 설정을 변경한다 (게임 진행 중에는 추론 수준·페르소나만 변경 가능). */
    public static String updateAiSeat(
            String aiId,
            ReasoningLevel reasoning,
            AiPersona persona,
            String modelKey,
            String credentialId
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "update_ai_seat");
        m.put("ai_id", aiId);
        if (reasoning != null) {
            m.put("reasoning", reasoning.wire);
        }
        if (persona != null) {
            m.put("persona", persona.wire);
        }
        if (modelKey != null && !modelKey.isEmpty()) {
            m.put("model_key", modelKey);
        }
        if (credentialId != null && !credentialId.isEmpty()) {
            m.put("credential_id", credentialId);
        }
        return AiJson.toJson(m);
    }

    /** {@code remove_ai_seat}: 대기실에서 AI 좌석을 제거한다. */
    public static String removeAiSeat(String aiId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "remove_ai_seat");
        m.put("ai_id", aiId);
        return AiJson.toJson(m);
    }

    /** {@code set_role}: 대기실에서 내 역할을 {@code "player"} 또는 {@code "spectator"}로 전환한다. */
    public static String setRole(boolean spectator) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "set_role");
        m.put("role", spectator ? "spectator" : "player");
        return AiJson.toJson(m);
    }

    /** {@code talk}: 인게임 감정표현 대사 프리셋을 발신한다 (차례 타이머를 리셋하지 않음). */
    public static String talk(String presetId, String claim, Integer targetSeat) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "talk");
        m.put("preset_id", presetId);
        if (claim != null && !claim.isEmpty()) {
            m.put("claim", claim);
        }
        if (targetSeat != null) {
            m.put("target", targetSeat);
        }
        return AiJson.toJson(m);
    }

    // ---- 서버 → 클라이언트 이벤트/알림 해석 모델 ----

    /** {@code ai_notice} 메시지 해석 결과 (소유자에게만 전달되는 오류/한도 안내). */
    public static final class AiNotice {
        public final String aiId;
        public final String kind;
        public final String message;

        public AiNotice(String aiId, String kind, String message) {
            this.aiId = aiId != null ? aiId : "";
            this.kind = kind != null ? kind : "";
            this.message = message != null ? message : "";
        }

        public static AiNotice fromMap(Map<String, Object> map) {
            return new AiNotice(
                    AiJson.str(map, "ai_id", ""),
                    AiJson.str(map, "kind", ""),
                    AiJson.str(map, "message", "")
            );
        }
    }

    /** {@code game_event(kind="TALK")} 데이터 해석 결과. */
    public static final class TalkEvent {
        public final int player;
        public final String presetId;
        public final String text;

        public TalkEvent(int player, String presetId, String text) {
            this.player = player;
            this.presetId = presetId != null ? presetId : "";
            this.text = text != null ? text : "";
        }

        public static TalkEvent fromEventData(Map<String, Object> dataMap) {
            return new TalkEvent(
                    AiJson.intVal(dataMap, "player", -1),
                    AiJson.str(dataMap, "preset_id", ""),
                    AiJson.str(dataMap, "text", "")
            );
        }
    }
}
