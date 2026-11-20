package com.viruspoker.ai.spectator;

import com.viruspoker.model.Action;
import com.viruspoker.model.GameEvent;
import com.viruspoker.net.GameClient;
import com.viruspoker.net.GameListener;
import com.viruspoker.net.Protocol;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** 공통 인게임 화면에 관전 이벤트를 공급한다. 게임 행동을 발신하는 경로는 없다. */
public final class SpectatorGameClient implements GameClient {
    public interface Source {
        void start(SpectatorGameClient receiver);
        void close();
    }
    private final Source source;
    private final Runnable resetScreen;
    private final Runnable onPerspectiveSwitch;
    private final List<GameEvent> pending = new ArrayList<>();
    private GameListener listener;
    private SpectatorSnapshot latest;
    private int followed;
    private boolean started;
    private String room = "", roomState = "";

    public SpectatorGameClient(Source source, Runnable resetScreen) {
        this(source, resetScreen, resetScreen);
    }

    public SpectatorGameClient(Source source, Runnable resetScreen, Runnable onPerspectiveSwitch) {
        this.source = source;
        this.resetScreen = resetScreen;
        this.onPerspectiveSwitch = onPerspectiveSwitch != null ? onPerspectiveSwitch : resetScreen;
    }
    public SpectatorSnapshot snapshot() { return latest; }
    public int followed() { return followed; }
    void restoreRoom(JSONObject current) {
        if (current != null) { room = current.optString("code"); roomState = current.optString("state"); }
    }
    @Override public void setListener(GameListener listener) { this.listener = listener; }
    @Override public void start() { if (!started) { started = true; source.start(this); } }
    @Override public void close() { started = false; source.close(); clear(); }
    @Override public void send(Action action) { /* 관전은 게임 행동을 전송하지 않는다. */ }

    public void clear() { latest = null; pending.clear(); resetScreen.run(); }
    public void presetFollow(int seat) { if (seat >= 0) followed = seat; }
    public void follow(int seat) {
        if (latest == null || seat < 0 || seat >= latest.state.players.size()) return;
        if (seat == followed) return;
        followed = seat;
        pending.clear();
        onPerspectiveSwitch.run();
        deliver();
    }
    public void jumpToLive() {
        if (latest == null) return;
        pending.clear(); resetScreen.run(); deliver();
    }

    public void receive(String type, JSONObject message) {
        if (!started || listener == null) return;
        try {
            if ("welcome".equals(type) || "left_room".equals(type)) {
                clear();
                if ("left_room".equals(type)) listener.onBackToRoom();
            } else if ("room".equals(type)) {
                String code = message.optString("code"), next = message.optString("state");
                if (!room.equals(code) || (!"PLAYING".equals(roomState) && "PLAYING".equals(next))) clear();
                room = code; roomState = next;
                if (!"PLAYING".equals(next)) listener.onBackToRoom();
            } else if ("spectator_state".equals(type)) {
                SpectatorSnapshot next = new SpectatorSnapshot(message);
                if (latest != null && next.state.seq < latest.state.seq) { pending.clear(); return; }
                latest = next;
                if (followed >= latest.state.players.size()) followed = 0;
                deliver();
            } else if ("game_event".equals(type)) {
                GameEvent event = Protocol.event(message);
                if ("CARD_PEEKED".equals(event.kind) || "EXPLOIT_RECEIVED".equals(event.kind)) return;
                boolean transientEvent = "TALK".equals(event.kind) || "AI_STATUS".equals(event.kind)
                        || "AI_REASONING_CHANGED".equals(event.kind);
                if (transientEvent && pending.isEmpty() && latest != null) listener.onEvent(event);
                else if (pending.size() < 64) pending.add(event);
            } else if ("error".equals(type)) listener.onError(message.optString("message"));
        } catch (JSONException | IllegalArgumentException e) {
            clear(); listener.onError("관전 상태를 다시 기다리는 중입니다.");
        }
    }
    private void deliver() {
        listener.onSeats(latest.seats);
        listener.onTimer(latest.timer);
        for (GameEvent event : pending) listener.onEvent(event);
        pending.clear();
        listener.onState(latest.perspective(followed));
    }
}
