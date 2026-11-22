package com.viruspoker.ai.result;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.ai.model.UsageSummary;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 종료된 판의 공개 결과. 소유자 전용 토큰은 이 모델에 합치지 않는다. */
public final class AiMatchResult {
    public final String id;
    public final String loser;
    public final String lossReason;
    public final UsageSummary summary;
    private final Map<String, Detail> details = new LinkedHashMap<>();

    public AiMatchResult(Map<String, Object> data) {
        id = AiJson.str(data, "result_id", "");
        loser = AiJson.str(data, "nickname", "참가자");
        lossReason = AiJson.str(data, "reason", "");
        summary = UsageSummary.fromLastResultMap(data);
        for (Map<String, Object> seat : AiJson.objList(data, "ai_stats")) {
            details.put(AiJson.str(seat, "ai_id", ""), new Detail(seat));
        }
        for (Map<String, Object> seat : AiJson.objList(data, "player_stats")) {
            String aiId = AiJson.str(seat, "ai_id", "");
            if (!aiId.isEmpty() && !details.containsKey(aiId)) {
                details.put(aiId, new Detail(seat));
            }
        }
    }

    public Detail detail(String aiId) {
        Detail value = details.get(aiId);
        return value == null ? new Detail(Collections.emptyMap()) : value;
    }

    public static final class Detail {
        public final String npcId;
        public final String npcTrait;
        public final String iconKey;
        public final String modelKey;
        public final String reason;
        public final String label;

        private Detail(Map<String, Object> data) {
            String rawNpcId = AiJson.str(data, "npc_id", "");
            String nickname = AiJson.str(data, "nickname", "");
            npcId = NpcProfile.resolveId(rawNpcId, nickname);
            npcTrait = NpcProfile.resolveTrait(
                    rawNpcId,
                    nickname,
                    AiJson.str(data, "npc_trait", ""),
                    AiJson.str(data, "persona_label", "")
            );
            iconKey = AiJson.str(data, "icon_key", "generic");
            modelKey = AiJson.str(data, "model_key", "");
            reason = AiJson.str(data, "highlight_reason", "");
            String rawLabel = AiJson.str(data, "highlight_label", "");
            label = rawLabel.trim().isEmpty() ? "결정적 속마음" : rawLabel;
        }
    }
}
