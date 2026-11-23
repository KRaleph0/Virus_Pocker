package com.viruspoker.menu;

import com.viruspoker.model.Virus;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MatchHistoryTest {
    @Test
    public void missingRecentMatchesReturnsEmptyListSafely() throws Exception {
        JSONObject oldServerAccount = new JSONObject("{\"guest\":false,\"nickname\":\"A\",\"games\":3,\"losses\":1}");
        assertTrue(MatchHistory.parseAccount(oldServerAccount).isEmpty());
        assertTrue(MatchHistory.parseAccount(null).isEmpty());
    }

    @Test
    public void parsesMatchRecordLethalVirusAndBadges() throws Exception {
        String raw = "{"
                + "\"guest\":false,"
                + "\"recent_matches\":[{"
                + "  \"match_id\":\"m1\","
                + "  \"played_at\":1795353600,"
                + "  \"duration_s\":200,"
                + "  \"room_name\":\"테스트방\","
                + "  \"num_players\":4,"
                + "  \"turns\":14,"
                + "  \"exploits\":true,"
                + "  \"my_seat\":0,"
                + "  \"won\":true,"
                + "  \"loser_seat\":1,"
                + "  \"loss_reason\":\"SAME_VIRUS\","
                + "  \"participants\":["
                + "    {\"seat\":0,\"nickname\":\"나\",\"kind\":\"human\",\"npc_id\":null,\"npc_trait\":null,\"left_bot\":false,\"hand_count\":4,\"quarantine\":{},\"awards\":[]},"
                + "    {\"seat\":1,\"nickname\":\"바이트\",\"kind\":\"npc\",\"npc_id\":\"byte\",\"npc_trait\":\"허풍쟁이\",\"left_bot\":false,\"hand_count\":2,\"quarantine\":{\"ILOVEYOU\":4,\"UNKNOWN\":2},\"awards\":[\"오늘의 사기꾼\"]}"
                + "  ]"
                + "}]}";
        List<MatchHistory.Record> list = MatchHistory.parseAccount(new JSONObject(raw));
        assertEquals(1, list.size());
        MatchHistory.Record r = list.get(0);
        assertTrue(r.won);
        assertEquals("NPC 대전 · 4인", r.modeLabel());
        assertEquals("3분 20초", r.durationLabel());
        assertEquals(Virus.ILOVEYOU, r.lethalVirus());
        assertEquals("같은 바이러스 4장 (ILOVEYOU)", r.detailedLossReason());
        assertEquals("4장", r.shortLossReason());

        MatchHistory.Participant npc = r.loser();
        assertNotNull(npc);
        assertTrue(npc.npc);
        assertEquals("byte", npc.npcId);
        assertEquals(1, npc.awards.size());
        assertEquals(Integer.valueOf(4), npc.quarantine.get(Virus.ILOVEYOU));
        assertEquals(1, npc.quarantine.size());  // UNKNOWN 바이러스는 무시

        List<MatchHistory.Badge> badges = r.casualBadges();
        assertEquals(2, badges.size());
        assertEquals("EX", badges.get(0).label);
        assertEquals("무감염", badges.get(1).label);
    }

    @Test
    public void closeCallBadgeAndOnlineModeLabel() throws Exception {
        String raw = "{"
                + "\"recent_matches\":[{"
                + "  \"match_id\":\"m2\","
                + "  \"played_at\":1795353600,"
                + "  \"duration_s\":45,"
                + "  \"num_players\":2,"
                + "  \"turns\":9,"
                + "  \"exploits\":false,"
                + "  \"my_seat\":0,"
                + "  \"won\":true,"
                + "  \"loser_seat\":1,"
                + "  \"loss_reason\":\"SURRENDER\","
                + "  \"participants\":["
                + "    {\"seat\":0,\"nickname\":\"A\",\"kind\":\"human\",\"hand_count\":3,\"quarantine\":{\"MEMZ\":3}},"
                + "    {\"seat\":1,\"nickname\":\"B\",\"kind\":\"human\",\"hand_count\":5,\"quarantine\":{}}"
                + "  ]"
                + "}]}";
        MatchHistory.Record r = MatchHistory.parseAccount(new JSONObject(raw)).get(0);
        assertEquals("온라인 · 2인", r.modeLabel());
        assertEquals("45초", r.durationLabel());
        assertNull(r.lethalVirus());
        assertFalse(r.exploits);
        assertEquals("항복", r.shortLossReason());
        List<MatchHistory.Badge> badges = r.casualBadges();
        assertEquals(1, badges.size());
        assertEquals("아슬아슬", badges.get(0).label);
    }

    @Test
    public void relativeTimeFormatsKoreanRanges() {
        long base = 1_800_000_000L;
        assertEquals("방금 전", MatchHistory.relativeTime(base - 30, base));
        assertEquals("15분 전", MatchHistory.relativeTime(base - 15 * 60, base));
        assertEquals("4시간 전", MatchHistory.relativeTime(base - 4 * 3600, base));
        assertEquals("어제", MatchHistory.relativeTime(base - 25 * 3600, base));
        assertEquals("3일 전", MatchHistory.relativeTime(base - 3 * 86400, base));
    }

    @Test
    public void parsesCollectedAwardsAndPrependsEarnedAwardOnMatchCard() throws Exception {
        String raw = "{"
                + "\"awards\":["
                + "  {\"code\":\"BEST_BLUFFER\",\"title\":\"오늘의 사기꾼\",\"count\":3},"
                + "  {\"code\":\"IRON_DEFENSE\",\"title\":\"철벽 방어\",\"count\":1},"
                + "  {\"code\":\"FINISHER\",\"title\":\"결정타\",\"count\":2}"
                + "],"
                + "\"recent_matches\":[{"
                + "  \"match_id\":\"m3\","
                + "  \"played_at\":1795353600,"
                + "  \"duration_s\":120,"
                + "  \"num_players\":4,"
                + "  \"turns\":10,"
                + "  \"exploits\":true,"
                + "  \"my_seat\":0,"
                + "  \"won\":true,"
                + "  \"loser_seat\":1,"
                + "  \"loss_reason\":\"SAME_VIRUS\","
                + "  \"participants\":["
                + "    {\"seat\":0,\"nickname\":\"semplice\",\"kind\":\"human\",\"hand_count\":5,\"quarantine\":{},\"awards\":[\"오늘의 사기꾼\",\"결정타\"],\"bluff_attempts\":2,\"bluff_successes\":2,\"challenge_attempts\":1,\"challenge_hits\":1,\"mindgame_attempts\":4,\"mindgame_successes\":3,\"declare_attempts\":2,\"declare_hits\":2},"
                + "    {\"seat\":1,\"nickname\":\"루크\",\"kind\":\"npc\",\"npc_id\":\"luke\",\"hand_count\":1,\"quarantine\":{\"CIH\":4},\"awards\":[],\"bluff_attempts\":1,\"bluff_successes\":1,\"challenge_attempts\":2,\"challenge_hits\":1}"
                + "  ]"
                + "}]}";
        JSONObject acc = new JSONObject(raw);
        List<MatchHistory.AwardCount> awards = MatchHistory.parseAwards(acc);
        assertEquals(5, awards.size());
        assertEquals("BEST_BLUFFER", awards.get(0).code);
        assertEquals(3, awards.get(0).count);
        assertEquals("SHARP_DETECTIVE", awards.get(1).code);
        assertEquals(0, awards.get(1).count);
        assertEquals("POKER_FACE", awards.get(2).code);
        assertEquals(0, awards.get(2).count);
        assertEquals("IRON_DEFENSE", awards.get(3).code);
        assertEquals(1, awards.get(3).count);
        assertEquals("FINISHER", awards.get(4).code);
        assertEquals("결정타", awards.get(4).title);
        assertEquals(2, awards.get(4).count);
        assertEquals(0xFFFF7043, awards.get(4).color);

        MatchHistory.Record r = MatchHistory.parseAccount(acc).get(0);
        assertEquals(2, r.me().bluffAttempts);
        assertEquals(2, r.me().bluffSuccesses);
        assertEquals(1, r.me().challengeHits);
        assertEquals(4, r.me().mindgameAttempts);
        assertEquals(3, r.me().mindgameSuccesses);
        assertEquals(2, r.me().declareAttempts);
        assertEquals(2, r.me().declareHits);
        // 구 포맷 참가자는 bluff_*/challenge_*로 폴백
        assertEquals(1, r.loser().mindgameAttempts);
        assertEquals(1, r.loser().mindgameSuccesses);
        assertEquals(2, r.loser().declareAttempts);
        assertEquals(1, r.loser().declareHits);

        List<MatchHistory.Badge> badges = r.casualBadges();
        assertEquals(2, badges.size());
        assertEquals("★ 오늘의 사기꾼", badges.get(0).label);
        assertEquals("★ 결정타", badges.get(1).label);
    }
}
