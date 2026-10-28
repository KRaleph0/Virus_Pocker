package com.viruspoker.ai.spectator;

import com.viruspoker.net.ServerConnection;
import org.json.JSONObject;

/** 기존 소켓을 구독만 한다. 화면 중단 중에는 관전 데이터를 보관하지 않는다. */
public final class SpectatorSocket implements SpectatorGameClient.Source, ServerConnection.Listener {
    private final ServerConnection connection;
    private SpectatorGameClient receiver;
    public SpectatorSocket(ServerConnection connection) { this.connection = connection; }
    @Override public void start(SpectatorGameClient receiver) {
        this.receiver = receiver;
        connection.addListener(this);
        receiver.restoreRoom(connection.lastRoom());
        // 첫 구독에서는 종료 캐시도 복원한다. room(WAITING) 콜백이 화면을 먼저 닫지 않게 한다.
        if (connection.state() == ServerConnection.State.CONNECTED && connection.lastSpectatorState() != null)
            receiver.receive("spectator_state", connection.lastSpectatorState());
    }
    @Override public void close() { connection.removeListener(this); receiver = null; }
    @Override public void onMessage(String type, JSONObject message) {
        if (receiver != null) receiver.receive(type, message);
    }
    @Override public void onConnectionState(ServerConnection.State state) {
        if (receiver != null && state != ServerConnection.State.CONNECTED) receiver.clear();
    }
}
