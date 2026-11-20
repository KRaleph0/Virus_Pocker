package com.viruspoker.ai.game;

import com.viruspoker.ai.model.*;
import com.viruspoker.model.*;
import com.viruspoker.net.Protocol;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 상태 스냅샷 없이 오는 대사·힌트, 공개 정보만 사용하는 발신을 검증한다. */
public class InGamePresentationTest {
    private List<SeatInfo> seats(String status) throws Exception {
        return Protocol.seats(new JSONArray("[{\"id\":\"human\",\"nickname\":\"플레이어\",\"connected\":true},"
                + "{\"id\":\"ai:one\",\"nickname\":\"사이퍼\",\"ai\":{\"ai_id\":\"one\",\"npc_id\":\"cipher\",\"npc_trait\":\"정보 브로커\",\"model_key\":\"gemini/test\","
                + "\"model_label\":\"검증 모델\",\"persona\":\"bluffer\",\"status\":\"" + status + "\","
                + "\"thinking_hint\":{\"hint_code\":\"SCANNING_HAND\",\"hint_text\":\"패를 살피는 중\"}}}]"));
    }
    private GameEvent event(String kind, String data) throws Exception {
        return Protocol.event(new JSONObject("{\"kind\":\"" + kind + "\",\"data\":" + data + "}"));
    }
    private InGamePresentation presentation() throws Exception {
        InGamePresentation p = new InGamePresentation(); p.setSeats(seats("READY")); return p;
    }

    @Test public void commonParserKeepsAiProfileAndLegacyHumanConstructor() throws Exception {
        List<SeatInfo> s = seats("THINKING");
        assertNull(s.get(0).ai);
        assertEquals("one", s.get(1).ai.aiId);
        assertEquals(1, s.get(1).ai.seat);
        assertEquals(AiPersona.BLUFFER, s.get(1).ai.persona);
        assertNull(new SeatInfo("human", "플레이어", true, false).ai);
    }

    @Test public void thinkingSnapshotRestoresHintAndReadyClearsOldHint() throws Exception {
        InGamePresentation p = presentation();
        p.setSeats(seats("THINKING"));
        assertTrue(p.thinking(1)); assertEquals("패를 살피는 중", p.hint(1));
        p.setSeats(seats("READY"));
        assertFalse(p.thinking(1)); assertEquals("", p.hint(1));
    }

    @Test public void statusEventWorksWithoutFollowingGameState() throws Exception {
        InGamePresentation p = presentation();
        assertTrue(p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"one\",\"status\":\"WAITING_LIMIT\"}"), 0));
        assertTrue(p.thinking(1)); assertEquals("수를 읽는 중…", p.hint(1));
        assertTrue(p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"one\",\"status\":\"THINKING\",\"hint_text\":\"\"}"), 1));
        assertTrue(p.thinking(1)); assertEquals("수를 읽는 중…", p.hint(1));
        p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"one\",\"status\":\"FALLBACK\"}"), 2);
        assertFalse(p.thinking(1)); assertEquals("", p.hint(1));
    }

    @Test public void wrongAiIdentityCannotOverwriteCurrentSeat() throws Exception {
        InGamePresentation p = presentation();
        p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"old\",\"status\":\"THINKING\"}"), 0);
        assertFalse(p.thinking(1));
        p.onEvent(event("AI_STATUS", "{\"player\":0,\"ai_id\":\"one\",\"status\":\"THINKING\"}"), 0);
        assertFalse(p.thinking(0));
    }

    @Test public void talkIsImmediateExpiresAndNewerTalkReplacesOldOne() throws Exception {
        InGamePresentation p = presentation();
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"첫 대사\"}"), 100);
        assertEquals("첫 대사", p.speech(1, 101));
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"새 대사\"}"), 200);
        p.setSeats(seats("READY"));
        assertEquals("새 대사", p.speech(1, 2000));
        assertEquals("새 대사", p.speech(1, 3699));
        assertEquals("", p.speech(1, 3700));
    }

    @Test public void longSpeechGetsReadingTimeWithinSingleFocusBudget() throws Exception {
        InGamePresentation p = presentation();
        String text = String.join("", Collections.nCopies(80, "가"));
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"" + text + "\"}"), 0);
        assertEquals(text, p.speech(1, InGamePresentation.TALK_MAX_DURATION_MS - 1));
        assertEquals("", p.speech(1, InGamePresentation.TALK_MAX_DURATION_MS));
    }

    @Test public void singleFocusClearsPreviousNpcSpeechWhileProtectingRecentHumanSpeech() throws Exception {
        InGamePresentation p = new InGamePresentation();
        p.setSeats(Protocol.seats(new JSONArray("[{\"id\":\"human\",\"nickname\":\"나\",\"connected\":true},"
                + "{\"id\":\"ai:one\",\"nickname\":\"사이퍼\",\"ai\":{\"ai_id\":\"one\",\"npc_id\":\"cipher\",\"status\":\"READY\"}},"
                + "{\"id\":\"ai:two\",\"nickname\":\"레이븐\",\"ai\":{\"ai_id\":\"two\",\"npc_id\":\"raven\",\"status\":\"READY\"}}]")));
        // NPC1 대사 후 NPC2가 말하면 NPC1 대사는 즉시 정리된다 (단일 포커스)
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"표적 고정.\"}"), 1000);
        assertEquals("표적 고정.", p.speech(1, 1500));
        p.onEvent(event("TALK", "{\"player\":2,\"text\":\"두고 보자.\"}"), 1600);
        assertEquals("", p.speech(1, 1601));
        assertEquals("두고 보자.", p.speech(2, 1601));

        // 사람 대사는 2.5초 보호 시간 이내에 AI가 말해도 유지되고, 2.5초 후에는 정리된다
        p.onEvent(event("TALK", "{\"player\":0,\"text\":\"진짜예요\"}"), 2000);
        assertEquals("", p.speech(2, 2001));
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"글쎄?\"}"), 3000);
        assertEquals("진짜예요", p.speech(0, 3001));
        assertEquals("글쎄?", p.speech(1, 3001));
        p.onEvent(event("TALK", "{\"player\":2,\"text\":\"확인해 보지.\"}"), 4600);
        assertEquals("", p.speech(0, 4601));
        assertEquals("", p.speech(1, 4601));
        assertEquals("확인해 보지.", p.speech(2, 4601));
    }

    @Test public void disconnectAndNewSeatIdentityDoNotReplayOldSpeech() throws Exception {
        InGamePresentation p = presentation();
        p.onEvent(event("TALK", "{\"player\":0,\"text\":\"인사\"}"), 0);
        p.setSeats(Arrays.asList(new SeatInfo("replacement", "다른 참가자", true, false)));
        assertEquals("", p.speech(0, 1));
        p.onEvent(event("TALK", "{\"player\":0,\"text\":\"인사\"}"), 2);
        p.clearTransient();
        assertEquals("", p.speech(0, 3));
        assertFalse(p.thinking(0));
    }

    @Test public void invalidPlayerCannotCreateBubbleAndGameEventsRemainSeparate() throws Exception {
        InGamePresentation p = presentation();
        p.onEvent(event("TALK", "{\"player\":-1,\"text\":\"무효\"}"), 0);
        p.onEvent(event("TALK", "{\"player\":6,\"text\":\"무효\"}"), 0);
        assertEquals("", p.speech(-1, 1)); assertEquals("", p.speech(6, 1));
        assertFalse(p.onEvent(event("CARD_GIVEN", "{}"), 0));
    }

    private GameView view(Phase phase, boolean transfer) {
        return new GameView(0, phase, 1, 0, Collections.singletonList(new Card(7, Virus.MEMZ)),
                Arrays.asList(new GameView.PlayerView(0, 1, Collections.emptyList()),
                        new GameView.PlayerView(1, 2, Collections.emptyList())),
                transfer ? new GameView.TransferView(1, 0, Virus.ILOVEYOU, true, Collections.emptyList(), null) : null,
                Collections.emptyList(), null, null);
    }

    @Test public void talkUsesPublicClaimAndNeverSelectedPrivateHand() {
        Map<String, Object> message = AiJson.parseObject(TableTalk.CLAIM_TRUTH.message(view(Phase.RESPOND, true)));
        assertEquals("ILOVEYOU", message.get("claim"));
        assertEquals(1, ((Number) message.get("target")).intValue());
        assertEquals("talk", message.get("type"));
        assertFalse(message.containsKey("card_id"));
        assertFalse(TableTalk.CLAIM_TRUTH.available(view(Phase.PLAY, false)));
        assertTrue(TableTalk.GREETING.available(view(Phase.PLAY, false)));
        assertFalse(TableTalk.GREETING.available(view(Phase.GAME_OVER, true)));
        assertEquals(8, TableTalk.values().length);
    }

    @Test public void greetingOnOwnTurnNeedsNoTargetOrClaim() {
        Map<String, Object> message = AiJson.parseObject(TableTalk.GREETING.message(view(Phase.PLAY, false)));
        assertEquals("GREETING", message.get("preset_id"));
        assertFalse(message.containsKey("target"));
        assertFalse(message.containsKey("claim"));
    }

    @Test public void liveThinkingEventSurvivesStaleReadySnapshotUntilActorChanges() throws Exception {
        InGamePresentation p = presentation();
        // 1) 실시간 AI_STATUS(THINKING) 수신
        p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"one\",\"status\":\"THINKING\",\"hint_code\":\"EVALUATING_CLAIM\",\"hint_text\":\"주장을 의심할지 고민하는 중…\"}"), 10);
        assertTrue(p.thinking(1));
        assertEquals("주장을 의심할지 고민하는 중…", p.hint(1));

        // 2) 큐에 밀려 있던 구 READY 스냅샷이 뒤따라 적용되어도 진행 중인 THINKING을 유지한다.
        p.setSeats(seats("READY"));
        assertTrue(p.thinking(1));
        assertEquals("주장을 의심할지 고민하는 중…", p.hint(1));

        // 3) 같은 행동자(1)에 대해서는 clearThinkingExcept(1)가 유지하고, 턴이 0으로 넘어가면 정리한다.
        p.clearThinkingExcept(1);
        assertTrue(p.thinking(1));
        p.clearThinkingExcept(0);
        assertFalse(p.thinking(1));
        assertEquals("", p.hint(1));
    }
}
