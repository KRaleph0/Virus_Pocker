package com.viruspoker.ai.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 대기실 {@code room.ai_seats[]} 항목 및 인게임 {@code game_state.seats[i].ai} 데이터를 표현하는 모델.
 */
public final class AiSeatInfo {
    public final String aiId;
    public final int seat;
    public final String nickname;
    public final String npcId;
    public final String npcTrait;
    public final String modelKey;
    public final String modelLabel;
    public final String iconKey;
    public final ReasoningLevel reasoning;
    public final boolean supportsReasoning;
    public final AiPersona persona;
    public final String personaLabel;
    public final String owner;
    public final String ownerNickname;
    public final String status;
    public final String subtitle;
    public final ThinkingHint thinkingHint;

    public AiSeatInfo(
            String aiId,
            int seat,
            String nickname,
            String modelKey,
            String modelLabel,
            String iconKey,
            ReasoningLevel reasoning,
            boolean supportsReasoning,
            AiPersona persona,
            String personaLabel,
            String owner,
            String ownerNickname,
            String status,
            String subtitle,
            ThinkingHint thinkingHint
    ) {
        this(
                aiId,
                seat,
                nickname,
                NpcProfile.resolveId("", nickname),
                NpcProfile.resolveTrait("", nickname, "", personaLabel != null && !personaLabel.isEmpty()
                        ? personaLabel
                        : (persona != null ? persona.label : AiPersona.BALANCED.label)),
                modelKey,
                modelLabel,
                iconKey,
                reasoning,
                supportsReasoning,
                persona,
                personaLabel,
                owner,
                ownerNickname,
                status,
                subtitle,
                thinkingHint
        );
    }

    public AiSeatInfo(
            String aiId,
            int seat,
            String nickname,
            String npcId,
            String npcTrait,
            String modelKey,
            String modelLabel,
            String iconKey,
            ReasoningLevel reasoning,
            boolean supportsReasoning,
            AiPersona persona,
            String personaLabel,
            String owner,
            String ownerNickname,
            String status,
            String subtitle,
            ThinkingHint thinkingHint
    ) {
        this.aiId = aiId != null ? aiId : "";
        this.seat = seat;
        this.nickname = nickname != null ? nickname : "";
        this.npcId = npcId != null ? npcId : "";
        this.modelKey = modelKey != null ? modelKey : "";
        this.modelLabel = modelLabel != null && !modelLabel.isEmpty() ? modelLabel : this.modelKey;
        this.iconKey = iconKey != null && !iconKey.isEmpty() ? iconKey : "generic";
        this.supportsReasoning = supportsReasoning;
        this.reasoning = !supportsReasoning
                ? ReasoningLevel.DEFAULT
                : (reasoning != null ? reasoning : ReasoningLevel.MEDIUM);
        this.persona = persona != null ? persona : AiPersona.BALANCED;
        this.personaLabel = personaLabel != null && !personaLabel.isEmpty()
                ? personaLabel
                : this.persona.label;
        this.npcTrait = npcTrait != null && !npcTrait.isEmpty() ? npcTrait : this.personaLabel;
        this.owner = owner != null ? owner : "";
        this.ownerNickname = ownerNickname != null ? ownerNickname : "";
        this.status = status != null && !status.isEmpty() ? status : "READY";
        this.subtitle = subtitle != null && !subtitle.isEmpty() ? subtitle : buildDefaultSubtitle();
        this.thinkingHint = thinkingHint;
    }

    /** 좌석에 대응하는 고정 NPC 프로필을 반환한다 (미매칭 시 기본 {@link NpcProfile#CIPHER}). */
    public NpcProfile npcProfile() {
        return NpcProfile.fromIdOrDefault(!npcId.isEmpty() ? npcId : nickname);
    }

    /** 대기실 좌석 카드용 간결한 NPC 성향 부제를 반환한다 (모델명 비노출). */
    public String waitingRoomSubtitle() {
        if (!npcTrait.isEmpty()) return npcTrait;
        if (!personaLabel.isEmpty()) return personaLabel;
        return modelLabel;
    }

    private String buildDefaultSubtitle() {
        String base = modelLabel;
        if (personaLabel != null && !personaLabel.isEmpty()) {
            base = base + " · " + personaLabel;
        }
        return base;
    }

    /** 대기실 좌석 카드용 표시 문자열을 반환한다 (예: "Claude Opus 5.5 · 승부사 — 방장 추가"). */
    public String displayWaitingRoomSubtitle() {
        String sub = buildDefaultSubtitle();
        String ownerTrimmed = ownerNickname != null ? ownerNickname.trim() : "";
        if (!ownerTrimmed.isEmpty()) {
            return sub + " — " + ownerTrimmed + " 추가";
        }
        return sub;
    }

    /** 현재 AI가 생각 중이거나 호출 간격 조절 대기 중인지 여부를 반환한다. */
    public boolean isThinking() {
        return "THINKING".equalsIgnoreCase(status) || "WAITING_LIMIT".equalsIgnoreCase(status);
    }

    /** 규칙 봇 대리(FALLBACK) 상태로 전환되었는지 여부를 반환한다. */
    public boolean isFallback() {
        return "FALLBACK".equalsIgnoreCase(status);
    }

    /** 화면에 표시할 생각 중 안내 문구를 반환한다. */
    public String activeThinkingText() {
        if (thinkingHint != null && !thinkingHint.hintText.isEmpty()) {
            return thinkingHint.hintText;
        }
        if ("WAITING_LIMIT".equalsIgnoreCase(status)) {
            return "호출 간격 조절 중…";
        }
        if ("THINKING".equalsIgnoreCase(status)) {
            return "AI 생각 중…";
        }
        return "";
    }

    /** 대기실 {@code room.ai_seats[]} 또는 인게임 {@code seat.ai} 맵으로부터 파싱한다. */
    public static AiSeatInfo fromMap(Map<String, Object> map, int defaultSeatIndex) {
        if (map == null) return null;
        String aiId = AiJson.str(map, "ai_id", "");
        int seat = AiJson.intVal(map, "seat", defaultSeatIndex);
        String nickname = AiJson.str(map, "nickname", "");
        String rawNpcId = AiJson.str(map, "npc_id", "");
        String rawNpcTrait = AiJson.str(map, "npc_trait", "");
        String modelKey = AiJson.str(map, "model_key", "");
        String modelLabel = AiJson.str(map, "model_label", modelKey);
        String iconKey = AiJson.str(map, "icon_key", "generic");
        boolean supportsReasoning = AiJson.bool(map, "supports_reasoning", true);
        ReasoningLevel reasoning = ReasoningLevel.fromWire(AiJson.str(map, "reasoning", "medium"));
        AiPersona persona = AiPersona.fromWire(AiJson.str(map, "persona", "balanced"));
        String personaLabel = AiJson.str(map, "persona_label", persona.label);
        String npcId = NpcProfile.resolveId(rawNpcId, nickname);
        String npcTrait = NpcProfile.resolveTrait(rawNpcId, nickname, rawNpcTrait, personaLabel);
        String owner = AiJson.str(map, "owner", "");
        String ownerNickname = AiJson.str(map, "owner_nickname", "");
        String status = AiJson.str(map, "status", "READY");
        String subtitle = AiJson.str(map, "subtitle", "");
        ThinkingHint hint = ThinkingHint.fromMap(AiJson.obj(map, "thinking_hint"));

        return new AiSeatInfo(
                aiId,
                seat,
                nickname,
                npcId,
                npcTrait,
                modelKey,
                modelLabel,
                iconKey,
                reasoning,
                supportsReasoning,
                persona,
                personaLabel,
                owner,
                ownerNickname,
                status,
                subtitle,
                hint
        );
    }

    public static AiSeatInfo fromMap(Map<String, Object> map) {
        return fromMap(map, -1);
    }

    public static AiSeatInfo fromJson(String json) {
        return fromMap(AiJson.parseObject(json), -1);
    }

    /** 대기실 {@code room} 메시지에서 {@code ai_seats} 목록을 파싱한다. */
    public static List<AiSeatInfo> parseRoomAiSeats(Map<String, Object> roomMap) {
        List<Map<String, Object>> list = AiJson.objList(roomMap, "ai_seats");
        if (list.isEmpty()) return Collections.emptyList();
        List<AiSeatInfo> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            AiSeatInfo info = fromMap(list.get(i), i);
            if (info != null) out.add(info);
        }
        return Collections.unmodifiableList(out);
    }

    /** 인게임 {@code game_state.seats[]} 배열에서 각 좌석의 {@link AiSeatInfo}를 파싱한다 (인간 좌석은 null). */
    public static List<AiSeatInfo> parseGameSeats(Map<String, Object> gameStateMap) {
        List<Map<String, Object>> seats = AiJson.objList(gameStateMap, "seats");
        if (seats.isEmpty()) return Collections.emptyList();
        List<AiSeatInfo> out = new ArrayList<>(seats.size());
        for (int i = 0; i < seats.size(); i++) {
            Map<String, Object> seatObj = seats.get(i);
            Map<String, Object> aiObj = AiJson.obj(seatObj, "ai");
            if (aiObj == null) {
                out.add(null);
            } else {
                out.add(fromMap(aiObj, i));
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * AI 차례 진행 중 단계별 마이크로 행동 연출 힌트 (서버 {@code compute_thinking_hint} 및 {@code AI_STATUS} 대응).
     */
    public static final class ThinkingHint {
        public final String status;
        public final String hintCode;
        public final String hintText;

        public ThinkingHint(String status, String hintCode, String hintText) {
            this.status = status != null ? status : "THINKING";
            this.hintCode = hintCode != null ? hintCode : "";
            this.hintText = hintText != null ? hintText : "";
        }

        public static ThinkingHint fromMap(Map<String, Object> map) {
            if (map == null) return null;
            return new ThinkingHint(
                    AiJson.str(map, "status", "THINKING"),
                    AiJson.str(map, "hint_code", ""),
                    AiJson.str(map, "hint_text", "")
            );
        }
    }
}
