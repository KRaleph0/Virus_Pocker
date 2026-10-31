package com.viruspoker.ai.stats;

import com.viruspoker.ai.model.AiJson;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * AI 경기 전적 페이로드 변환 및 방 종료 결과 적격성 판별 단위 테스트 (4-8b).
 */
public class AiStatsPayloadTest {

    @Test
    public void isEligibleRoomResult_handlesNullAndMissingGracefully() {
        // null 메시지
        assertFalse(AiStatsStore.isEligibleRoomResult(null));

        // WAITING이지만 last_result가 null (빈 결과 처리)
        Map<String, Object> roomNullResult = new HashMap<>();
        roomNullResult.put("state", "WAITING");
        roomNullResult.put("last_result", null);
        assertFalse(AiStatsStore.isEligibleRoomResult(roomNullResult));

        // WAITING이지만 last_result 필드가 없음 (빈 결과 처리)
        Map<String, Object> roomMissingResult = Collections.singletonMap("state", "WAITING");
        assertFalse(AiStatsStore.isEligibleRoomResult(roomMissingResult));

        // WAITING이지만 last_result가 빈 맵
        Map<String, Object> roomEmptyResult = new HashMap<>();
        roomEmptyResult.put("state", "WAITING");
        roomEmptyResult.put("last_result", Collections.emptyMap());
        assertFalse(AiStatsStore.isEligibleRoomResult(roomEmptyResult));

        // WAITING이지만 ai_stats가 없음
        Map<String, Object> lastResultNoStats = new HashMap<>();
        lastResultNoStats.put("result_id", "r-empty");
        lastResultNoStats.put("ai_stats", Collections.emptyList());
        Map<String, Object> roomNoStats = new HashMap<>();
        roomNoStats.put("state", "WAITING");
        roomNoStats.put("last_result", lastResultNoStats);
        assertFalse(AiStatsStore.isEligibleRoomResult(roomNoStats));

        // IN_GAME 상태는 last_result가 있어도 전적 저장 대상이 아님
        Map<String, Object> roomInGame = new HashMap<>();
        roomInGame.put("state", "IN_GAME");
        roomInGame.put("last_result", lastResultNoStats);
        assertFalse(AiStatsStore.isEligibleRoomResult(roomInGame));

        // 정상 WAITING 및 AI 통계 포함 결과
        Map<String, Object> validStat = new HashMap<>();
        validStat.put("model_key", "vertex/gemini-2.5-flash");
        validStat.put("seat", 1);
        Map<String, Object> validLastResult = new HashMap<>();
        validLastResult.put("result_id", "r-valid");
        validLastResult.put("ai_stats", Collections.singletonList(validStat));
        Map<String, Object> validRoom = new HashMap<>();
        validRoom.put("state", "WAITING");
        validRoom.put("last_result", validLastResult);
        assertTrue(AiStatsStore.isEligibleRoomResult(validRoom));
    }

    @Test
    public void fromLastResultMap_sameModelMultipleSeatsEarnSameAward_bothPersisted() {
        // 동일 모델을 사용하는 서로 다른 좌석 2개가 각각 동일한 POKER_FACE 칭호를 받은 경우
        String json = "{\n" +
                "  \"result_id\": \"r-multi-seat\",\n" +
                "  \"ai_stats\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"model_key\": \"vertex/gemini-2.5-flash\", \"model_label\": \"Gemini 2.5 Flash\"},\n" +
                "    {\"ai_id\": \"ai-2\", \"seat\": 1, \"model_key\": \"vertex/gemini-2.5-flash\", \"model_label\": \"Gemini 2.5 Flash\"}\n" +
                "  ],\n" +
                "  \"ai_awards\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"},\n" +
                "    {\"ai_id\": \"ai-2\", \"seat\": 1, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"}\n" +
                "  ]\n" +
                "}";

        Map<String, Object> map = AiJson.parseObject(json);
        AiStatsPayload payload = AiStatsPayload.fromLastResultMap(map);

        assertNotNull(payload);
        assertEquals("r-multi-seat", payload.resultId);
        assertEquals(2, payload.seatRecords.size());
        // 서로 다른 좌석이므로 2개의 칭호가 모두 보존되어야 한다.
        assertEquals(2, payload.awardRecords.size());

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.singletonList(payload));
        assertEquals(1, summary.totalMatches);
        assertEquals(1, summary.rows.size());
        AiStatsAggregator.ModelStatRow row = summary.rows.get(0);
        // 누적 횟수가 2회로 집계되어야 함
        assertEquals(Integer.valueOf(2), row.awards.get("무결점 포커페이스"));
    }

    @Test
    public void fromLastResultMap_sameSeatDuplicateAward_deduplicatedOnce() {
        // 동일 좌석에서 네트워크 재전송 또는 중복 브로드캐스트로 동일 칭호가 2번 들어온 경우
        String json = "{\n" +
                "  \"result_id\": \"r-dup-award\",\n" +
                "  \"ai_stats\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"model_key\": \"vertex/gemini-2.5-flash\"}\n" +
                "  ],\n" +
                "  \"ai_awards\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"},\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"}\n" +
                "  ]\n" +
                "}";

        Map<String, Object> map = AiJson.parseObject(json);
        AiStatsPayload payload = AiStatsPayload.fromLastResultMap(map);

        assertNotNull(payload);
        // 동일 좌석 재전송이므로 1개만 보존
        assertEquals(1, payload.awardRecords.size());
    }

    @Test
    public void fromLastResultMap_retransmissionMissingSeatResolvesViaAiId() {
        // 첫 번째 칭호는 seat=0, 재전송 칭호는 seat가 누락되고(-1) ai_id만 일치하는 경우
        String json = "{\n" +
                "  \"result_id\": \"r-retransmit-aiid\",\n" +
                "  \"ai_stats\": [\n" +
                "    {\"ai_id\": \"ai-seat-0\", \"seat\": 0, \"model_key\": \"vertex/gemini-2.5-flash\"}\n" +
                "  ],\n" +
                "  \"ai_awards\": [\n" +
                "    {\"ai_id\": \"ai-seat-0\", \"seat\": 0, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"},\n" +
                "    {\"ai_id\": \"ai-seat-0\", \"seat\": -1, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"}\n" +
                "  ]\n" +
                "}";

        Map<String, Object> map = AiJson.parseObject(json);
        AiStatsPayload payload = AiStatsPayload.fromLastResultMap(map);

        assertNotNull(payload);
        // aiIdToSeat 정규화를 거쳐 동일 좌석으로 판정되어 1개로 중복 제거됨
        assertEquals(1, payload.awardRecords.size());
    }

    @Test
    public void fromLastResultMap_conflictingSeatAndAiId_skippedSafely() {
        // ai-1은 seat 0(model A)에 매핑되어 있는데, 칭호에서 ai_id=ai-1, seat=1(model B)로 모순되는 경우
        String json = "{\n" +
                "  \"result_id\": \"r-conflict\",\n" +
                "  \"ai_stats\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"model_key\": \"modelA\"},\n" +
                "    {\"ai_id\": \"ai-2\", \"seat\": 1, \"model_key\": \"modelB\"}\n" +
                "  ],\n" +
                "  \"ai_awards\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 1, \"code\": \"POKER_FACE\", \"title\": \"무결점 포커페이스\"}\n" +
                "  ]\n" +
                "}";

        Map<String, Object> map = AiJson.parseObject(json);
        AiStatsPayload payload = AiStatsPayload.fromLastResultMap(map);

        assertNotNull(payload);
        // 모순/충돌이므로 임의 모델에 할당하지 않고 스킵
        assertTrue(payload.awardRecords.isEmpty());
    }

    @Test
    public void jsonSerializationRoundtrip_maintainsIntegrity() {
        String json = "{\n" +
                "  \"result_id\": \"r-roundtrip\",\n" +
                "  \"ai_stats\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"model_key\": \"vertex/gemini-2.5-flash\", \"model_label\": \"Gemini\", \"bluff_attempts\": 5, \"bluff_successes\": 4}\n" +
                "  ],\n" +
                "  \"ai_awards\": [\n" +
                "    {\"ai_id\": \"ai-1\", \"seat\": 0, \"code\": \"POKER_FACE\", \"title\": \"포커페이스\"}\n" +
                "  ]\n" +
                "}";

        AiStatsPayload original = AiStatsPayload.fromLastResultMap(AiJson.parseObject(json));
        assertNotNull(original);

        String serialized = original.toJsonString();
        AiStatsPayload restored = AiStatsPayload.fromJsonString(serialized);

        assertNotNull(restored);
        assertEquals(original.resultId, restored.resultId);
        assertEquals(original.seatRecords.size(), restored.seatRecords.size());
        assertEquals(original.seatRecords.get(0).modelKey, restored.seatRecords.get(0).modelKey);
        assertEquals(original.seatRecords.get(0).bluffAttempts, restored.seatRecords.get(0).bluffAttempts);
        assertEquals(original.seatRecords.get(0).bluffSuccesses, restored.seatRecords.get(0).bluffSuccesses);
        assertEquals(original.awardRecords.size(), restored.awardRecords.size());
        assertEquals(original.awardRecords.get(0).code, restored.awardRecords.get(0).code);
        assertEquals(original.awardRecords.get(0).title, restored.awardRecords.get(0).title);
    }
}
