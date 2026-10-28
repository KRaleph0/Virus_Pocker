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

    @Test public void addingRequiresModelOwnedBySelectedCredential() {
        CredentialSummary key = credential("key1", "gemini/test");
        AiSeatSelection draft = new AiSeatSelection(null);
        assertFalse(draft.isValid(Collections.singletonList(key)));
        draft.chooseCredential(key);
        assertTrue(draft.isValid(Collections.singletonList(key)));
        draft.modelKey = "anthropic/other";
        assertFalse(draft.isValid(Collections.singletonList(key)));
        assertFalse(draft.isValid(Collections.emptyList()));
    }

    @Test public void addingUsesMediumAndChosenPersona() {
        AiSeatSelection draft = new AiSeatSelection(null);
        draft.chooseCredential(credential("key1", "gemini/test"));
        draft.persona = AiPersona.TRICKSTER;
        Map<String, Object> message = AiJson.parseObject(draft.message());
        assertEquals("medium", message.get("reasoning"));
        assertEquals("trickster", message.get("persona"));
        assertEquals("key1", message.get("credential_id"));
    }

    @Test public void editingPersonaDoesNotSilentlyReplaceCredential() {
        AiSeatSelection draft = new AiSeatSelection(room("WAITING").seats.get(0));
        draft.persona = AiPersona.DETECTIVE;
        Map<String, Object> message = AiJson.parseObject(draft.message());
        assertEquals("update_ai_seat", message.get("type"));
        assertFalse(message.containsKey("credential_id"));
        assertFalse(message.containsKey("model_key"));
        assertEquals("detective", message.get("persona"));
    }

    @Test public void switchingCredentialResetsModelAndCanRestoreOriginal() {
        AiSeatSelection draft = new AiSeatSelection(room("WAITING").seats.get(0));
        draft.chooseCredential(credential("new", "anthropic/new"));
        assertEquals("anthropic/new", draft.modelKey);
        assertEquals("new", AiJson.parseObject(draft.message()).get("credential_id"));
        draft.chooseCredential(null);
        assertEquals("gemini/test", draft.modelKey);
        assertFalse(AiJson.parseObject(draft.message()).containsKey("credential_id"));
    }
}
