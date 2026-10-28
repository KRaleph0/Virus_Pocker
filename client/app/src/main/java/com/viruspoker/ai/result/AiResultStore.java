package com.viruspoker.ai.result;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.UsageSummary;
import java.util.Map;

/** 화면 전환 중 수신하는 종료 통계를 보관한다. 다른 판·방·세션의 사용량은 섞지 않는다. */
public final class AiResultStore {
    private String roomCode = "";
    private AiMatchResult result;
    private UsageSummary usage;
    private int revision;

    public AiMatchResult result() { return result; }
    public UsageSummary usage() { return usage; }
    public int revision() { return revision; }

    public void clear() {
        roomCode = "";
        result = null;
        usage = null;
        revision++;
    }

    public void disconnected() {
        // 공개 결산은 유지하되 소유자 전용 사용량은 연결이 확인될 때까지 폐기한다.
        usage = null;
        revision++;
    }

    public void receive(String type, Map<String, Object> message) {
        if ("welcome".equals(type) || "left_room".equals(type)) {
            clear();
        } else if ("room".equals(type)) {
            String code = AiJson.str(message, "code", "");
            if (!roomCode.equals(code)) clear();
            roomCode = code;
            Map<String, Object> last = AiJson.obj(message, "last_result");
            if (!"WAITING".equals(AiJson.str(message, "state", "")) || last == null || last.isEmpty()) {
                result = null;
                usage = null;
            } else {
                AiMatchResult next = new AiMatchResult(last);
                if (result == null || !result.id.equals(next.id)) usage = null;
                result = next;
            }
            revision++;
        } else if ("ai_usage".equals(type) && result != null && !result.id.isEmpty()
                && result.id.equals(AiJson.str(message, "result_id", ""))
                && roomCode.equals(AiJson.str(message, "room_code", ""))) {
            usage = UsageSummary.fromAiUsageMap(message);
            revision++;
        }
    }

    public UsageSummary.SeatUsage ownedUsage(String aiId) {
        if (usage != null) for (UsageSummary.SeatUsage item : usage.items) {
            if (!aiId.isEmpty() && aiId.equals(item.aiId)) return item;
        }
        return null;
    }
}
