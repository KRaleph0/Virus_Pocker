package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.CredentialSummary.DefaultConnection;

/** 방 연결은 서버가 소유자에게 확인해 준 복합 키만 표시한다. */
public final class RoomAiConnectionState {
    private String roomCode = "";
    private DefaultConnection confirmed;
    private boolean ready;
    private boolean pending;

    public void enter(String code) {
        if (!roomCode.equals(code)) { reset(); roomCode = code; }
    }
    public void reset() { confirmed = null; ready = false; pending = false; }
    public boolean isReady() { return ready; }
    public boolean isPending() { return pending; }
    public boolean beginChange() {
        if (!ready || pending) return false;
        pending = true;
        return true;
    }
    public void rejectChange() { pending = false; }
    public boolean receive(String code, DefaultConnection connection, boolean changeAck) {
        if (!roomCode.equals(code) || (pending && !changeAck)) return false;
        boolean completed = pending && changeAck;
        confirmed = connection;
        ready = true;
        pending = false;
        return completed;
    }
    public boolean matches(String credentialId, String modelKey) {
        return ready && confirmed != null && confirmed.matches(credentialId, modelKey);
    }
}
