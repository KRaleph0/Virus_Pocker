package com.viruspoker.ai.stats;

import com.viruspoker.ai.model.AiJson;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 판 종료 시 기기 전적 저장용으로 정규화된 공개 데이터 모델 (4-8b).
 * 민감정보(토큰, 사용자 닉네임, AI 속마음, 계정 ID, 소유자 사용량 등)는 일절 포함하지 않는다.
 */
public final class AiStatsPayload {

    public static final class SeatRecord {
        public final String modelKey;
        public final String modelLabel;
        public final String iconKey;
        public final int seat;
        public final int bluffAttempts;
        public final int bluffSuccesses;
        public final int challengeAttempts;
        public final int challengeHits;

        public SeatRecord(
                String modelKey,
                String modelLabel,
                String iconKey,
                int seat,
                int bluffAttempts,
                int bluffSuccesses,
                int challengeAttempts,
                int challengeHits
        ) {
            this.modelKey = modelKey != null ? modelKey : "";
            this.modelLabel = modelLabel != null ? modelLabel : "";
            this.iconKey = iconKey != null ? iconKey : "generic";
            this.seat = seat;
            this.bluffAttempts = Math.max(0, bluffAttempts);
            this.bluffSuccesses = Math.min(Math.max(0, bluffSuccesses), this.bluffAttempts);
            this.challengeAttempts = Math.max(0, challengeAttempts);
            this.challengeHits = Math.min(Math.max(0, challengeHits), this.challengeAttempts);
        }

        public JSONObject toJson() {
            try {
                JSONObject obj = new JSONObject();
                obj.put("model_key", modelKey);
                obj.put("model_label", modelLabel);
                obj.put("icon_key", iconKey);
                obj.put("seat", seat);
                obj.put("bluff_attempts", bluffAttempts);
                obj.put("bluff_successes", bluffSuccesses);
                obj.put("challenge_attempts", challengeAttempts);
                obj.put("challenge_hits", challengeHits);
                return obj;
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        public static SeatRecord fromJson(JSONObject obj) {
            if (obj == null) return null;
            return new SeatRecord(
                    obj.optString("model_key", ""),
                    obj.optString("model_label", ""),
                    obj.optString("icon_key", "generic"),
                    obj.optInt("seat", -1),
                    obj.optInt("bluff_attempts", 0),
                    obj.optInt("bluff_successes", 0),
                    obj.optInt("challenge_attempts", 0),
                    obj.optInt("challenge_hits", 0)
            );
        }
    }

    public static final class AwardRecord {
        public final String modelKey;
        public final String code;
        public final String title;

        public AwardRecord(String modelKey, String code, String title) {
            this.modelKey = modelKey != null ? modelKey : "";
            this.code = code != null ? code : "";
            this.title = title != null ? title : "";
        }

        public JSONObject toJson() {
            try {
                JSONObject obj = new JSONObject();
                obj.put("model_key", modelKey);
                obj.put("code", code);
                obj.put("title", title);
                return obj;
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        public static AwardRecord fromJson(JSONObject obj) {
            if (obj == null) return null;
            return new AwardRecord(
                    obj.optString("model_key", ""),
                    obj.optString("code", ""),
                    obj.optString("title", "")
            );
        }
    }

    public final String resultId;
    public final List<SeatRecord> seatRecords;
    public final List<AwardRecord> awardRecords;

    public AiStatsPayload(String resultId, List<SeatRecord> seatRecords, List<AwardRecord> awardRecords) {
        this.resultId = resultId != null ? resultId : "";
        this.seatRecords = seatRecords != null
                ? Collections.unmodifiableList(new ArrayList<>(seatRecords))
                : Collections.emptyList();
        this.awardRecords = awardRecords != null
                ? Collections.unmodifiableList(new ArrayList<>(awardRecords))
                : Collections.emptyList();
    }

    public String toJsonString() {
        try {
            JSONObject root = new JSONObject();
            root.put("result_id", resultId);

            JSONArray seatsArr = new JSONArray();
            for (SeatRecord sr : seatRecords) {
                if (sr != null) seatsArr.put(sr.toJson());
            }
            root.put("seats", seatsArr);

            JSONArray awardsArr = new JSONArray();
            for (AwardRecord ar : awardRecords) {
                if (ar != null) awardsArr.put(ar.toJson());
            }
            root.put("awards", awardsArr);

            return root.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static AiStatsPayload fromJsonString(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(jsonStr);
            String rId = root.optString("result_id", "");
            List<SeatRecord> seats = new ArrayList<>();
            JSONArray seatsArr = root.optJSONArray("seats");
            if (seatsArr != null) {
                for (int i = 0; i < seatsArr.length(); i++) {
                    SeatRecord sr = SeatRecord.fromJson(seatsArr.optJSONObject(i));
                    if (sr != null && !sr.modelKey.isEmpty()) {
                        seats.add(sr);
                    }
                }
            }

            List<AwardRecord> awards = new ArrayList<>();
            JSONArray awardsArr = root.optJSONArray("awards");
            if (awardsArr != null) {
                for (int i = 0; i < awardsArr.length(); i++) {
                    AwardRecord ar = AwardRecord.fromJson(awardsArr.optJSONObject(i));
                    if (ar != null && !ar.modelKey.isEmpty()) {
                        awards.add(ar);
                    }
                }
            }

            return new AiStatsPayload(rId, seats, awards);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * room 메시지의 last_result 맵에서 정규화된 AiStatsPayload를 추출한다.
     * 유효한 AI 모델 기록이 없거나 result_id가 없으면 null을 반환한다.
     */
    public static AiStatsPayload fromLastResultMap(Map<String, Object> lastResultMap) {
        if (lastResultMap == null) return null;
        String rId = AiJson.str(lastResultMap, "result_id", "");
        if (rId.isEmpty()) return null;

        List<Map<String, Object>> aiStats = AiJson.objList(lastResultMap, "ai_stats");
        if (aiStats.isEmpty()) return null;

        Map<String, String> aiIdToModelKey = new HashMap<>();
        Map<Integer, String> seatToModelKey = new HashMap<>();
        Map<String, Integer> aiIdToSeat = new HashMap<>();
        List<SeatRecord> seats = new ArrayList<>();

        for (Map<String, Object> stat : aiStats) {
            String mKey = AiJson.str(stat, "model_key", "");
            if (mKey.isEmpty()) continue;

            String aiId = AiJson.str(stat, "ai_id", "");
            int seat = AiJson.intVal(stat, "seat", -1);
            String mLabel = AiJson.str(stat, "model_label", mKey);
            String iconKey = AiJson.str(stat, "icon_key", "generic");

            int bluffAtt = AiJson.intVal(stat, "bluff_attempts", 0);
            int bluffSucc = AiJson.intVal(stat, "bluff_successes", 0);
            int chalAtt = AiJson.intVal(stat, "challenge_attempts", 0);
            int chalHits = AiJson.intVal(stat, "challenge_hits", 0);

            if (!aiId.isEmpty()) aiIdToModelKey.put(aiId, mKey);
            if (seat >= 0) seatToModelKey.put(seat, mKey);
            if (!aiId.isEmpty() && seat >= 0) aiIdToSeat.put(aiId, seat);

            seats.add(new SeatRecord(
                    mKey, mLabel, iconKey, seat,
                    bluffAtt, bluffSucc, chalAtt, chalHits
            ));
        }

        if (seats.isEmpty()) return null;

        // 칭호 귀속 (ai_id -> modelKey, seat -> modelKey)
        List<AwardRecord> awards = new ArrayList<>();
        Set<String> seenAwardKeys = new HashSet<>();

        for (Map<String, Object> aw : AiJson.objList(lastResultMap, "ai_awards")) {
            String code = AiJson.str(aw, "code", "");
            String title = AiJson.str(aw, "title", "");
            String aiId = AiJson.str(aw, "ai_id", "");
            int seat = AiJson.intVal(aw, "seat", -1);

            if (code.isEmpty()) continue;

            String mKeyByAi = !aiId.isEmpty() ? aiIdToModelKey.get(aiId) : null;
            String mKeyBySeat = seat >= 0 ? seatToModelKey.get(seat) : null;

            // ai_id와 seat가 충돌하면 임의 모델에 붙이지 않고 무시
            if (mKeyByAi != null && mKeyBySeat != null && !mKeyByAi.equals(mKeyBySeat)) {
                continue;
            }
            String mKey = mKeyByAi != null ? mKeyByAi : mKeyBySeat;
            if (mKey == null) continue;

            // 동일 AI 항목의 ai_id 유무가 달라도 같은 seat면 같은 수상으로 처리
            int normalizedSeat = seat;
            if (normalizedSeat < 0 && !aiId.isEmpty() && aiIdToSeat.containsKey(aiId)) {
                normalizedSeat = aiIdToSeat.get(aiId);
            }

            String seatKey;
            if (normalizedSeat >= 0) {
                seatKey = "seat_" + normalizedSeat;
            } else if (!aiId.isEmpty()) {
                seatKey = "ai_" + aiId;
            } else {
                continue;
            }

            // 한 판 내 동일 좌석 식별자 + 동일 code의 재전송만 1회로 방지하고,
            // 서로 다른 좌석이 동일 모델로 같은 칭호를 받은 경우는 각각 정상 기록한다.
            String dedupKey = seatKey + "::" + code;
            if (seenAwardKeys.add(dedupKey)) {
                awards.add(new AwardRecord(mKey, code, title.isEmpty() ? code : title));
            }
        }

        return new AiStatsPayload(rId, seats, awards);
    }
}
