package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.CredentialSummary.DefaultConnection;
import org.junit.Test;
import static org.junit.Assert.*;

public class RoomAiConnectionStateTest {
    @Test public void sameModelDifferentCredentialChangesOnlyAfterServerAck() {
        RoomAiConnectionState state = new RoomAiConnectionState();
        state.enter("ROOM1");
        state.receive("ROOM1", new DefaultConnection("a", "model"), false);
        assertTrue(state.beginChange());
        assertFalse(state.beginChange());
        state.receive("ROOM1", new DefaultConnection("b", "model"), false);
        assertTrue(state.matches("a", "model"));
        assertFalse(state.matches("b", "model"));
        assertTrue(state.receive("ROOM1", new DefaultConnection("b", "model"), true));
        assertTrue(state.matches("b", "model"));
    }
    @Test public void errorsDisconnectsAndDifferentRoomsDoNotInventSelection() {
        RoomAiConnectionState state = new RoomAiConnectionState();
        state.enter("ROOM1");
        assertFalse(state.beginChange());
        state.receive("ROOM1", new DefaultConnection("a", "model"), false);
        state.beginChange();
        state.rejectChange();
        assertTrue(state.matches("a", "model"));
        state.enter("ROOM2");
        assertFalse(state.receive("ROOM1", new DefaultConnection("a", "model"), true));
        assertFalse(state.isReady());
        state.receive("ROOM2", null, false);
        assertTrue(state.isReady());
        assertFalse(state.matches("a", "model"));
        state.reset();
        assertFalse(state.isReady());
    }
}
