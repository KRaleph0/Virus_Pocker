package com.viruspoker.ai.game;

import com.viruspoker.ai.model.*;
import com.viruspoker.model.*;
import com.viruspoker.net.Protocol;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 상태 스냅샷 없이 오는 대사·힌트, 소유권, 공개 정보만 사용하는 발신을 검증한다. */
public class InGamePresentationTest {
    private List<SeatInfo> seats(String status) throws Exception {
        return Protocol.seats(new JSONArray("[{\"id\":\"human\",\"nickname\":\"플레이어\",\"connected\":true},"
                + "{\"id\":\"ai:one\",\"nickname\":\"파이터\",\"ai\":{\"ai_id\":\"one\",\"model_key\":\"gemini/test\","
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
        assertTrue(p.thinking(1)); assertEquals("호출 간격 조절 중…", p.hint(1));
        p.onEvent(event("AI_STATUS", "{\"player\":1,\"ai_id\":\"one\",\"status\":\"FALLBACK\"}"), 1);
        assertFalse(p.thinking(1)); assertEquals("규칙 봇이 대신 진행 중", p.hint(1));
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
        assertEquals("새 대사", p.speech(1, 4600));
        assertEquals("새 대사", p.speech(1, 8199));
        assertEquals("", p.speech(1, 8200));
    }

    @Test public void longSpeechGetsReadingTimeButExpiresWithinTwelveSeconds() throws Exception {
        InGamePresentation p = presentation();
        String text = String.join("", Collections.nCopies(80, "가"));
        p.onEvent(event("TALK", "{\"player\":1,\"text\":\"" + text + "\"}"), 0);
        assertEquals(text, p.speech(1, 11999));
        assertEquals("", p.speech(1, 12000));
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

    @Test public void onlyOwnerCanChangePersonaDuringGameAndRequestPreservesModelAndReasoning() throws Exception {
        AiSeatInfo ai = seats("READY").get(1).ai;
        Map<String, Object> room = AiJson.parseObject("{\"host\":\"host\",\"state\":\"PLAYING\","
                + "\"ai_seats\":[{\"ai_id\":\"one\",\"owner\":\"owner\"}]}");
        assertTrue(InGamePresentation.canEditPersona("owner", ai, room));
        assertFalse(InGamePresentation.canEditPersona("host", ai, room));
        room.put("state", "WAITING");
        assertFalse(InGamePresentation.canEditPersona("owner", ai, room));
        Map<String, Object> message = AiJson.parseObject(InGamePresentation.personaMessage(ai, AiPersona.DETECTIVE));
        assertEquals("detective", message.get("persona"));
        assertFalse(message.containsKey("model_key")); assertFalse(message.containsKey("credential_id"));
        assertFalse(message.containsKey("reasoning"));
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
}
