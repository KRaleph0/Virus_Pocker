package com.viruspoker.ai.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 판 종료 시 제공되는 AI 사용량 요약({@code ai_usage}) 및
 * 전체 결과창 AI 통계·하이라이트 칭호({@code room.last_result.ai_stats}, {@code ai_awards}) 모델.
 */
public final class UsageSummary {
    public final List<SeatUsage> items;
    public final List<Award> awards;
    public final boolean loserIsAi;

    public UsageSummary(List<SeatUsage> items, List<Award> awards, boolean loserIsAi) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.awards = Collections.unmodifiableList(new ArrayList<>(awards));
        this.loserIsAi = loserIsAi;
    }

    /** 전체 AI 좌석의 총 호출 수를 반환한다. */
    public int totalCalls() {
        int sum = 0;
        for (SeatUsage item : items) {
            sum += item.calls;
        }
        return sum;
    }

    /** 전체 AI 좌석의 총 사용 토큰 수를 반환한다. */
    public int totalTokens() {
        int sum = 0;
        for (SeatUsage item : items) {
            sum += item.totalTokens;
        }
        return sum;
    }

    /** 소유자에게 전송되는 {@code ai_usage} 메시지를 파싱한다. */
    public static UsageSummary fromAiUsageMap(Map<String, Object> map) {
        if (map == null) {
            return new UsageSummary(Collections.emptyList(), Collections.emptyList(), false);
        }
        List<SeatUsage> items = new ArrayList<>();
        for (Map<String, Object> itemMap : AiJson.objList(map, "items")) {
            items.add(SeatUsage.fromMap(itemMap));
        }
        List<Award> awards = new ArrayList<>();
        for (Map<String, Object> awardMap : AiJson.objList(map, "awards")) {
            awards.add(Award.fromMap(awardMap));
        }
        return new UsageSummary(items, awards, false);
    }

    public static UsageSummary fromAiUsageJson(String json) {
        return fromAiUsageMap(AiJson.parseObject(json));
    }

    /** 방 전체에 브로드캐스트되는 {@code room.last_result} 맵에서 전 참가자(사람·NPC) 통계와 칭호를 파싱한다. */
    public static UsageSummary fromLastResultMap(Map<String, Object> lastResultMap) {
        if (lastResultMap == null) {
            return new UsageSummary(Collections.emptyList(), Collections.emptyList(), false);
        }
        boolean loserIsAi = AiJson.bool(lastResultMap, "ai", false);
        List<Map<String, Object>> rawStats = AiJson.objList(lastResultMap, "player_stats");
        if (rawStats.isEmpty()) {
            rawStats = AiJson.objList(lastResultMap, "ai_stats");
        }
        List<SeatUsage> items = new ArrayList<>();
        for (Map<String, Object> statMap : rawStats) {
            items.add(SeatUsage.fromMap(statMap));
        }
        List<Map<String, Object>> rawAwards = AiJson.objList(lastResultMap, "awards");
        if (rawAwards.isEmpty()) {
            rawAwards = AiJson.objList(lastResultMap, "ai_awards");
        }
        List<Award> awards = new ArrayList<>();
        for (Map<String, Object> awardMap : rawAwards) {
            awards.add(Award.fromMap(awardMap));
        }
        return new UsageSummary(items, awards, loserIsAi);
    }

    /**
     * 좌석 1개(사람 또는 NPC)의 판 종료 통계 및 (소유자 전용) 토큰 사용량 항목.
     */
    public static final class SeatUsage {
        public final String aiId;
        public final int seat;
        public final String nickname;
        public final boolean human;
        public final boolean leftBot;
        public final boolean loser;
        public final int handCount;
        public final int quarantineCount;
        public final String npcId;
        public final String npcTrait;
        public final String modelLabel;
        public final ReasoningLevel reasoning;
        public final AiPersona persona;
        public final String personaLabel;
        public final int calls;
        public final int inputTokens;
        public final int outputTokens;
        public final int totalTokens;
        public final int avgLatencyMs;
        public final int bluffAttempts;
        public final int bluffSuccesses;
        public final int challengeAttempts;
        public final int challengeHits;
        public final int mindgameAttempts;
        public final int mindgameSuccesses;
        public final int declareAttempts;
        public final int declareHits;
        public final boolean finisher;
        public final List<Award> awards;

        public SeatUsage(
                String aiId,
                int seat,
                String nickname,
                String modelLabel,
                ReasoningLevel reasoning,
                AiPersona persona,
                String personaLabel,
                int calls,
                int inputTokens,
                int outputTokens,
                int totalTokens,
                int avgLatencyMs,
                int bluffAttempts,
                int bluffSuccesses,
                int challengeAttempts,
                int challengeHits,
                List<Award> awards
        ) {
            this(
                    aiId, seat, nickname, false, false, false, -1, -1,
                    NpcProfile.resolveId("", nickname),
                    NpcProfile.resolveTrait("", nickname, "", personaLabel != null && !personaLabel.isEmpty()
                            ? personaLabel
                            : (persona != null ? persona.label : AiPersona.BALANCED.label)),
                    modelLabel, reasoning, persona, personaLabel,
                    calls, inputTokens, outputTokens, totalTokens, avgLatencyMs,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits, false, awards
            );
        }

        public SeatUsage(
                String aiId,
                int seat,
                String nickname,
                String npcId,
                String npcTrait,
                String modelLabel,
                ReasoningLevel reasoning,
                AiPersona persona,
                String personaLabel,
                int calls,
                int inputTokens,
                int outputTokens,
                int totalTokens,
                int avgLatencyMs,
                int bluffAttempts,
                int bluffSuccesses,
                int challengeAttempts,
                int challengeHits,
                List<Award> awards
        ) {
            this(
                    aiId, seat, nickname, false, false, false, -1, -1,
                    npcId, npcTrait, modelLabel, reasoning, persona, personaLabel,
                    calls, inputTokens, outputTokens, totalTokens, avgLatencyMs,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits, false, awards
            );
        }

        public SeatUsage(
                String aiId,
                int seat,
                String nickname,
                boolean human,
                boolean leftBot,
                boolean loser,
                int handCount,
                int quarantineCount,
                String npcId,
                String npcTrait,
                String modelLabel,
                ReasoningLevel reasoning,
                AiPersona persona,
                String personaLabel,
                int calls,
                int inputTokens,
                int outputTokens,
                int totalTokens,
                int avgLatencyMs,
                int bluffAttempts,
                int bluffSuccesses,
                int challengeAttempts,
                int challengeHits,
                List<Award> awards
        ) {
            this(
                    aiId, seat, nickname, human, leftBot, loser, handCount, quarantineCount,
                    npcId, npcTrait, modelLabel, reasoning, persona, personaLabel,
                    calls, inputTokens, outputTokens, totalTokens, avgLatencyMs,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits, false, awards
            );
        }

        public SeatUsage(
                String aiId,
                int seat,
                String nickname,
                boolean human,
                boolean leftBot,
                boolean loser,
                int handCount,
                int quarantineCount,
                String npcId,
                String npcTrait,
                String modelLabel,
                ReasoningLevel reasoning,
                AiPersona persona,
                String personaLabel,
                int calls,
                int inputTokens,
                int outputTokens,
                int totalTokens,
                int avgLatencyMs,
                int bluffAttempts,
                int bluffSuccesses,
                int challengeAttempts,
                int challengeHits,
                int mindgameAttempts,
                int mindgameSuccesses,
                int declareAttempts,
                int declareHits,
                boolean finisher,
                List<Award> awards
        ) {
            this.aiId = aiId != null ? aiId : "";
            this.seat = seat;
            this.nickname = nickname != null ? nickname : "";
            this.human = human;
            this.leftBot = leftBot;
            this.loser = loser;
            this.handCount = handCount;
            this.quarantineCount = quarantineCount;
            this.npcId = human ? "" : (npcId != null ? npcId : "");
            this.modelLabel = modelLabel != null ? modelLabel : "";
            this.reasoning = reasoning != null ? reasoning : ReasoningLevel.LOW;
            this.persona = persona != null ? persona : AiPersona.BALANCED;
            this.personaLabel = personaLabel != null && !personaLabel.isEmpty()
                    ? personaLabel
                    : this.persona.label;
            this.npcTrait = human ? "" : (npcTrait != null && !npcTrait.isEmpty() ? npcTrait : this.personaLabel);
            this.calls = calls;
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.totalTokens = totalTokens > 0 ? totalTokens : (inputTokens + outputTokens);
            this.avgLatencyMs = avgLatencyMs;
            this.bluffAttempts = bluffAttempts;
            this.bluffSuccesses = bluffSuccesses;
            this.challengeAttempts = challengeAttempts;
            this.challengeHits = challengeHits;
            this.mindgameAttempts = mindgameAttempts;
            this.mindgameSuccesses = mindgameSuccesses;
            this.declareAttempts = declareAttempts;
            this.declareHits = declareHits;
            this.finisher = finisher;
            this.awards = awards != null
                    ? Collections.unmodifiableList(new ArrayList<>(awards))
                    : Collections.emptyList();
        }

        /** 좌석에 대응하는 고정 NPC 프로필을 반환한다 (미매칭 시 기본 {@link NpcProfile#CIPHER}). */
        public NpcProfile npcProfile() {
            return NpcProfile.fromIdOrDefault(!npcId.isEmpty() ? npcId : nickname);
        }

        /** 블러핑 성공률(0~100%)을 반환한다. 시도가 없으면 0. */
        public int bluffSuccessRatePercent() {
            if (bluffAttempts <= 0) return 0;
            return Math.round((bluffSuccesses * 100.0f) / bluffAttempts);
        }

        /** 거짓말 간파(의심 적중)율(0~100%)을 반환한다. 시도가 없으면 0. */
        public int challengeHitRatePercent() {
            if (challengeAttempts <= 0) return 0;
            return Math.round((challengeHits * 100.0f) / challengeAttempts);
        }

        /** 심리전(블러핑+진실 역심리전) 성공률(0~100%)을 반환한다. */
        public int mindgameSuccessRatePercent() {
            if (mindgameAttempts <= 0) return 0;
            return Math.round((mindgameSuccesses * 100.0f) / mindgameAttempts);
        }

        /** 판정(진짜+가짜 통합) 적중률(0~100%)을 반환한다. */
        public int declareHitRatePercent() {
            if (declareAttempts <= 0) return 0;
            return Math.round((declareHits * 100.0f) / declareAttempts);
        }

        public static SeatUsage fromMap(Map<String, Object> map) {
            String aiId = AiJson.str(map, "ai_id", "");
            int seat = AiJson.intVal(map, "seat", -1);
            String nickname = AiJson.str(map, "nickname", "");
            String kind = AiJson.str(map, "kind", "");
            String rawNpcId = AiJson.str(map, "npc_id", "");
            String rawNpcTrait = AiJson.str(map, "npc_trait", "");
            boolean human = "human".equalsIgnoreCase(kind)
                    || (kind.isEmpty() && aiId.isEmpty() && rawNpcId.isEmpty()
                    && AiJson.str(map, "model_label", "").isEmpty()
                    && AiJson.str(map, "persona", "").isEmpty());
            boolean leftBot = AiJson.bool(map, "left_bot", false);
            boolean loser = AiJson.bool(map, "loser", false);
            boolean finisher = AiJson.bool(map, "finisher", false);
            int handCount = AiJson.intVal(map, "hand_count", -1);
            int quarantineCount = AiJson.intVal(map, "quarantine_count", -1);
            String modelLabel = AiJson.str(map, "model_label", "");
            ReasoningLevel reasoning = ReasoningLevel.fromWire(AiJson.str(map, "reasoning", "low"));
            AiPersona persona = AiPersona.fromWire(AiJson.str(map, "persona", "balanced"));
            String personaLabel = AiJson.str(map, "persona_label", persona.label);
            String npcId = human ? "" : NpcProfile.resolveId(rawNpcId, nickname);
            String npcTrait = human ? "" : NpcProfile.resolveTrait(rawNpcId, nickname, rawNpcTrait, personaLabel);
            int calls = AiJson.intVal(map, "calls", 0);
            int inTok = AiJson.intVal(map, "input_tokens", 0);
            int outTok = AiJson.intVal(map, "output_tokens", 0);
            int totalTok = AiJson.intVal(map, "total_tokens", inTok + outTok);
            int avgLatency = AiJson.intVal(map, "avg_latency_ms", 0);
            int bluffAtt = AiJson.intVal(map, "bluff_attempts", 0);
            int bluffSucc = AiJson.intVal(map, "bluff_successes", 0);
            int chalAtt = AiJson.intVal(map, "challenge_attempts", 0);
            int chalHits = AiJson.intVal(map, "challenge_hits", 0);
            int mgAtt = map != null && map.containsKey("mindgame_attempts")
                    ? AiJson.intVal(map, "mindgame_attempts", 0) : bluffAtt;
            int mgSucc = map != null && map.containsKey("mindgame_successes")
                    ? AiJson.intVal(map, "mindgame_successes", 0) : bluffSucc;
            int decAtt = map != null && map.containsKey("declare_attempts")
                    ? AiJson.intVal(map, "declare_attempts", 0) : chalAtt;
            int decHits = map != null && map.containsKey("declare_hits")
                    ? AiJson.intVal(map, "declare_hits", 0) : chalHits;

            List<Award> awards = new ArrayList<>();
            for (Map<String, Object> awMap : AiJson.objList(map, "awards")) {
                awards.add(Award.fromMap(awMap, seat, aiId, nickname));
            }
            return new SeatUsage(
                    aiId, seat, nickname, human, leftBot, loser, handCount, quarantineCount,
                    npcId, npcTrait, modelLabel, reasoning, persona, personaLabel,
                    calls, inTok, outTok, totalTok, avgLatency,
                    bluffAtt, bluffSucc, chalAtt, chalHits,
                    mgAtt, mgSucc, decAtt, decHits, finisher, awards
            );
        }
    }

    /**
     * 판 종료 하이라이트 칭호 배지 (예: {@code BEST_BLUFFER} "오늘의 사기꾼", {@code SHARP_DETECTIVE} "거짓말 탐지기" 등).
     */
    public static final class Award {
        public final String code;
        public final String title;
        public final String detail;
        public final int seat;
        public final String aiId;
        public final String nickname;

        public Award(String code, String title, String detail, int seat, String aiId, String nickname) {
            this.code = code != null ? code : "";
            this.title = title != null ? title : "";
            this.detail = detail != null ? detail : "";
            this.seat = seat;
            this.aiId = aiId != null ? aiId : "";
            this.nickname = nickname != null ? nickname : "";
        }

        public static Award fromMap(Map<String, Object> map, int fallbackSeat, String fallbackAiId, String fallbackNickname) {
            if (map == null) {
                return new Award("", "", "", fallbackSeat, fallbackAiId, fallbackNickname);
            }
            return new Award(
                    AiJson.str(map, "code", ""),
                    AiJson.str(map, "title", ""),
                    AiJson.str(map, "detail", ""),
                    AiJson.intVal(map, "seat", fallbackSeat),
                    AiJson.str(map, "ai_id", fallbackAiId),
                    AiJson.str(map, "nickname", fallbackNickname)
            );
        }

        public static Award fromMap(Map<String, Object> map) {
            return fromMap(map, -1, "", "");
        }
    }
}
