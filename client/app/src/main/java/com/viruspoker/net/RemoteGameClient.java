package com.viruspoker.net;

import android.util.Log;

import com.viruspoker.model.Action;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 실제 서버와 하는 게임. 인게임 화면은 LocalGameClient와 똑같이 이 클래스를 쓴다.
 * 서버가 보낸 game_event / game_state를 화면 모델로 바꿔 전달하고, 화면의 행동을 서버 메시지로 보낸다.
 * 판정은 모두 서버가 한다.
 */
public final class RemoteGameClient implements GameClient, ServerConnection.Listener {
    private static final String TAG = "RemoteGameClient";

    private final ServerConnection conn;
    private GameListener listener;

    public RemoteGameClient(ServerConnection conn) {
        this.conn = conn;
    }

    @Override
    public void setListener(GameListener listener) {
        this.listener = listener;
    }

    @Override
    public void start() {
        conn.addListener(this);
        // 화면이 열리기 전에 이미 받은 상태로 바로 그린다 (재접속·화면 전환 직후)
        JSONObject last = conn.lastGameState();
        if (last != null) deliverState(last);
    }

    @Override
    public void send(Action action) {
        boolean sent;
        try {
            sent = conn.send(Protocol.action(action));
        } catch (JSONException e) {
            sent = false;
        }
        // 끊긴 동안의 행동은 다시 보내지 않는다 — 재접속 후 새 상태를 보고 다시 고르게 한다
        if (!sent && listener != null) listener.onError("연결이 끊겨 보내지 못했습니다. 재연결되면 다시 골라 주세요");
    }

    @Override
    public void close() {
        conn.removeListener(this);
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        if (listener == null) return;
        try {
            switch (type) {
                case "game_event":
                    listener.onEvent(Protocol.event(msg));
                    break;
                case "game_state":
                    deliverState(msg);
                    break;
                case "error":
                case "ai_notice":
                    listener.onError(msg.optString("message"));
                    break;
                case "room":
                    if (!"PLAYING".equals(msg.optString("state"))) listener.onBackToRoom();
                    break;
                default:
                    break;
            }
        } catch (JSONException | IllegalArgumentException e) {
            Log.w(TAG, "서버 메시지 해석 실패: " + type, e);
        }
    }

    private void deliverState(JSONObject m) {
        try {
            listener.onSeats(Protocol.seats(m.optJSONArray("seats")));
            listener.onTimer(Protocol.timer(m.optJSONObject("timer")));
            listener.onState(Protocol.gameView(m.getJSONObject("view")));
        } catch (JSONException | IllegalArgumentException e) {
            Log.w(TAG, "게임 상태 해석 실패", e);
        }
    }
}
