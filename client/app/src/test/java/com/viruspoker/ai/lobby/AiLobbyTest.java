package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 대기실 정원·소유권·초안 전송의 회귀 검사. */
public class AiLobbyTest {
    private AiRoomState room(String state) {
        return new AiRoomState(AiJson.parseObject("{\"host\":\"host\",\"state\":\"" + state + "\",\"max_players\":2,"
                + "\"members\":[{\"id\":\"host\",\"role\":\"spectator\"},{\"id\":\"guest\",\"role\":\"player\"}],"
                + "\"ai_seats\":[{\"ai_id\":\"ai1\",\"owner\":\"guest\",\"model_key\":\"gemini/test\",\"persona\":\"bluffer\"}]}"));
    }

    @Test public void spectatorsDoNotOccupySeatsAndAiCountsForStart() {
        AiRoomState room = room("WAITING");
        assertEquals(2, room.playerCount());
        assertEquals(1, room.spectatorCount());
        assertTrue(room.isSpectator("host"));
        assertTrue(room.canStart("host"));
        assertFalse(room.canAdd());
        assertFalse(room.canStart("guest"));
    }

    @Test public void hostCanRemoveOthersAiButCannotEditIt() {
        AiRoomState room = room("WAITING");
        AiSeatInfo seat = room.seats.get(0);
        assertTrue(room.canRemove("host", seat));
        assertFalse(room.canEdit("host", seat));
        assertTrue(room.canEdit("guest", seat));
        assertFalse(room.canRemove("stranger", seat));
    }

    @Test public void playingLocksLobbyMutations() {
        AiRoomState room = room("PLAYING");
        assertFalse(room.canStart("host"));
        assertFalse(room.canAdd());
        assertFalse(room.canRemove("host", room.seats.get(0)));
        assertFalse(room.canEdit("guest", room.seats.get(0)));
    }

    @Test public void legacyMembersDefaultToPlayer() {
        AiRoomState room = new AiRoomState(AiJson.parseObject("{\"members\":[{\"id\":\"one\"},{\"id\":\"two\"}]}"));
        assertEquals(2, room.playerCount());
        assertEquals(0, room.spectatorCount());
        assertFalse(room.isSpectator("one"));
    }

    private CredentialSummary credential(String id, String model) {
        return CredentialSummary.fromJson("{\"id\":\"" + id + "\",\"status\":\"ok\",\"models\":[\"" + model + "\"]}");
    }

    @Test public void usableCredentialDetectionRequiresOkStatusAndModels() {
        CredentialSummary broken = CredentialSummary.fromJson("{\"id\":\"bad\",\"status\":\"error\",\"models\":[\"gemini/test\"]}");
        assertFalse(AiSeatSelection.hasUsableCredential(Collections.emptyList()));
        assertFalse(AiSeatSelection.hasUsableCredential(Collections.singletonList(broken)));
        assertTrue(AiSeatSelection.hasUsableCredential(Collections.singletonList(credential("ok1", "gemini/test"))));
    }

    @Test public void addingFromRoomUsesFirstAvailableNpcAndConfirmedConnection() {
        AiRoomState waiting = room("WAITING");
        CredentialSummary.ConnectionOption confirmed = new CredentialSummary.ConnectionOption(
                "cred_1", "내 키", "gemini", "gemini/gemini-3.8-flash", "Gemini 3.8 Flash", "gemini", true);
        AiSeatSelection draft = new AiSeatSelection(null, waiting.seats, true, confirmed);
        assertEquals(NpcProfile.RAVEN, draft.focused());
        Map<String, Object> message = AiJson.parseObject(draft.addMessage());
        assertEquals("add_ai_seat", message.get("type"));
        assertEquals("raven", message.get("npc_id"));
        assertEquals("cred_1", message.get("credential_id"));
        assertEquals("gemini/gemini-3.8-flash", message.get("model_key"));
    }

    @Test public void editingExistingSeatPreservesConnectionWhenSwappingNpc() {
        AiSeatInfo existing = room("WAITING").seats.get(0);
        AiSeatSelection draft = new AiSeatSelection(existing, Collections.singletonList(existing), true, null);
        draft.moveNext();
        Map<String, Object> message = AiJson.parseObject(draft.swapMessage());
        assertEquals("update_ai_seat", message.get("type"));
        assertEquals(existing.aiId, message.get("ai_id"));
        assertEquals(draft.focused().npcId, message.get("npc_id"));
        assertFalse(message.containsKey("credential_id"));
        assertFalse(message.containsKey("model_key"));
    }
}
