package com.viruspoker.ai.stats;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 기기 AI 경기 전적 순수 집계기 단위 테스트 (4-8b).
 */
public class AiStatsAggregatorTest {

    @Test
    public void emptyList_returnsEmptySummary() {
        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.emptyList());
        assertNotNull(summary);
        assertTrue(summary.isEmpty());
        assertEquals(0, summary.totalMatches);
        assertEquals("아직 기록이 없습니다", summary.topBluffer);
        assertEquals("아직 기록이 없습니다", summary.topChallenger);
        assertTrue(summary.rows.isEmpty());
    }

    @Test
    public void duplicateResultId_deduplicatedPermanently() {
        AiStatsPayload.SeatRecord seat1 = new AiStatsPayload.SeatRecord(
                "vertex/gemini-4-argon", "Gemini 4 Argon", "gemini", 1,
                3, 2, 4, 3
        );
        AiStatsPayload payload1 = new AiStatsPayload("r-100", Collections.singletonList(seat1), Collections.emptyList());
        AiStatsPayload payload2 = new AiStatsPayload("r-100", Collections.singletonList(seat1), Collections.emptyList());

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Arrays.asList(payload1, payload2));
        assertEquals(1, summary.totalMatches);
        assertEquals(1, summary.rows.size());
        AiStatsAggregator.ModelStatRow row = summary.rows.get(0);
        assertEquals(1, row.matchCount);
        assertEquals(3, row.bluffAttempts);
        assertEquals(2, row.bluffSuccesses);
        assertEquals("67%", row.bluffSuccessRate());
        assertEquals("75%", row.challengeHitRate());
    }

    @Test
    public void multipleSeatsSameModel_matchCountIncrementedOnceButAttemptsAggregated() {
        // 동일 판(r-200)에 동일 모델 좌석 2개 (seat 1, seat 2)
        AiStatsPayload.SeatRecord seat1 = new AiStatsPayload.SeatRecord(
                "vertex/gemini-4-argon", "Gemini 4 Argon", "gemini", 1,
                2, 1, 1, 1
        );
        AiStatsPayload.SeatRecord seat2 = new AiStatsPayload.SeatRecord(
                "vertex/gemini-4-argon", "Gemini 4 Argon", "gemini", 2,
                3, 2, 2, 1
        );
        AiStatsPayload payload = new AiStatsPayload("r-200", Arrays.asList(seat1, seat2), Collections.emptyList());

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.singletonList(payload));
        assertEquals(1, summary.totalMatches);
        assertEquals(1, summary.rows.size());

        AiStatsAggregator.ModelStatRow row = summary.rows.get(0);
        assertEquals(1, row.matchCount); // 참가 판수는 1회만 카운트
        assertEquals(5, row.bluffAttempts); // 2 + 3
        assertEquals(3, row.bluffSuccesses); // 1 + 2
        assertEquals(3, row.challengeAttempts); // 1 + 2
        assertEquals(2, row.challengeHits); // 1 + 1
        assertEquals("60%", row.bluffSuccessRate());
        assertEquals("67%", row.challengeHitRate());
    }

    @Test
    public void differentProvidersSameModelLabel_treatedAsDistinctModels() {
        AiStatsPayload.SeatRecord m1 = new AiStatsPayload.SeatRecord(
                "gemini/gemini-4-argon", "Gemini 4 Argon", "gemini", 1,
                2, 2, 2, 2
        );
        AiStatsPayload.SeatRecord m2 = new AiStatsPayload.SeatRecord(
                "vertex/gemini-4-argon", "Gemini 4 Argon", "gemini", 2,
                2, 1, 2, 1
        );
        AiStatsPayload payload = new AiStatsPayload("r-300", Arrays.asList(m1, m2), Collections.emptyList());

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.singletonList(payload));
        assertEquals(1, summary.totalMatches);
        assertEquals(2, summary.rows.size()); // key가 다르므로 2개 모델로 분리

        assertEquals("gemini/gemini-4-argon", summary.rows.get(0).modelKey);
        assertEquals("vertex/gemini-4-argon", summary.rows.get(1).modelKey);
    }

    @Test
    public void clampsInvalidAttemptsAndSuccesses() {
        // 음수 및 시도 초과 성공 수 입력
        AiStatsPayload.SeatRecord invalidSeat = new AiStatsPayload.SeatRecord(
                "test/model", "Test Model", "generic", 1,
                -5, -2, 2, 10
        );
        AiStatsPayload payload = new AiStatsPayload("r-400", Collections.singletonList(invalidSeat), Collections.emptyList());

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.singletonList(payload));
        AiStatsAggregator.ModelStatRow row = summary.rows.get(0);

        assertEquals(0, row.bluffAttempts);
        assertEquals(0, row.bluffSuccesses);
        assertEquals("—", row.bluffSuccessRate());

        assertEquals(2, row.challengeAttempts);
        assertEquals(2, row.challengeHits); // 10에서 2로 제한
        assertEquals("100%", row.challengeHitRate());
    }

    @Test
    public void topBlufferAndTopChallenger_singleAndTies() {
        // Model A: 블러핑 3회 성공, 간파 1회 적중
        AiStatsPayload.SeatRecord sA = new AiStatsPayload.SeatRecord(
                "modelA", "Model A", "generic", 1, 5, 3, 2, 1);
        // Model B: 블러핑 3회 성공 (동점), 간파 2회 적중 (단독 1위)
        AiStatsPayload.SeatRecord sB = new AiStatsPayload.SeatRecord(
                "modelB", "Model B", "generic", 2, 5, 3, 3, 2);

        AiStatsPayload payload = new AiStatsPayload("r-500", Arrays.asList(sA, sB), Collections.emptyList());
        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Collections.singletonList(payload));

        // 블러핑 성공은 A와 B가 3회로 공동 1위
        assertTrue(summary.topBluffer.contains("공동 1위 2종 (3회)"));
        assertTrue(summary.topBluffer.contains("Model A"));
        assertTrue(summary.topBluffer.contains("Model B"));

        // 간파는 Model B가 2회로 단독 1위
        assertEquals("Model B (2회)", summary.topChallenger);
    }

    @Test
    public void awardMappingAndDeduplication() {
        AiStatsPayload.SeatRecord s1 = new AiStatsPayload.SeatRecord(
                "vertex/gemini-4-argon", "Gemini 4 Argon", "gemini", 1,
                1, 1, 1, 1);
        AiStatsPayload.AwardRecord a1 = new AiStatsPayload.AwardRecord(
                "vertex/gemini-4-argon", "bluff_master", "블러핑의 마술사");
        AiStatsPayload.AwardRecord a2 = new AiStatsPayload.AwardRecord(
                "vertex/gemini-4-argon", "bluff_master", "블러핑의 마술사"); // 중복 칭호

        AiStatsPayload payload1 = new AiStatsPayload("r-601", Collections.singletonList(s1), Collections.singletonList(a1));
        AiStatsPayload payload2 = new AiStatsPayload("r-602", Collections.singletonList(s1), Collections.singletonList(a2));

        AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(Arrays.asList(payload1, payload2));
        assertEquals(2, summary.totalMatches);
        AiStatsAggregator.ModelStatRow row = summary.rows.get(0);

        // 다른 판에서 각각 1회씩 획득했으므로 누적 2회
        assertEquals(Integer.valueOf(2), row.awards.get("블러핑의 마술사"));
    }
}
