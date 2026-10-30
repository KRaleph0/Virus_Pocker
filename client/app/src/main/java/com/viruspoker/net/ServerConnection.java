package com.viruspoker.net;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * 앱 전체가 함께 쓰는 서버 WebSocket 연결 하나 (메인 → 대기실 → 인게임이 같은 연결을 쓴다).
 *
 * - 접속하면 hello(닉네임, 저장된 토큰)를 보내고, welcome의 토큰을 기기에 저장해 재접속에 쓴다.
 * - 계정: 구글 로그인을 하면 서버가 준 로그인 유지 토큰(account_token)을 저장해 두고 다음 접속부터 보낸다.
 *   저장된 토큰이 없으면 게스트. 현재 계정 정보(프로필·전적)는 account()로 본다.
 * - 끊기면 1 → 2 → 4 → 8 → 10초 간격으로 자동 재접속한다 (PROTOCOL.md 5장).
 *   같은 토큰으로 다른 곳에서 접속해 끊긴 경우(닫힘 코드 4000)는 서로 밀어내지 않도록 재접속하지 않는다.
 * - 마지막 room / game_state를 보관해, 화면이 새로 열려도 바로 그릴 수 있게 한다.
 * - 모든 콜백은 메인 스레드에서 부른다.
 */
public final class ServerConnection {
    private static final String TAG = "ServerConnection";
    private static final int REPLACED_CLOSE_CODE = 4000;
    private static final long MAX_RETRY_MS = 10_000;

    public enum State { DISCONNECTED, CONNECTING, CONNECTED }

    public interface Listener {
        default void onIdentityReset() { }
        default void onConnectionState(State state) {
        }

        /** 서버 메시지 1건. type = 메시지의 "type" 값. */
        default void onMessage(String type, JSONObject msg) {
        }
    }

    private static ServerConnection instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final SessionCredentials credentials;
    private final OkHttpClient http;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private WebSocket socket;
    private int generation;  // 예전 소켓의 늦은 콜백을 무시하기 위한 번호
    private State state = State.DISCONNECTED;
    private boolean wanted;  // 연결을 유지해야 하는지 (false면 자동 재접속 안 함)
    private boolean replaced;
    private int attempt;
    private String myId;
    private JSONObject lastRoom;
    private JSONObject lastGameState;
    private JSONObject lastSpectatorState;
    private JSONObject account;           // 서버가 알려 준 내 프로필 (welcome.account / profile)
    private String pendingGoogleIdToken;  // 다음 hello에 한 번 실어 보낼 구글 ID 토큰

    public static synchronized ServerConnection get(Context context) {
        if (instance == null) instance = new ServerConnection(context.getApplicationContext());
        return instance;
    }

    private ServerConnection(Context app) {
        prefs = app.getSharedPreferences("server", Context.MODE_PRIVATE);
        credentials = new SessionCredentials(new SessionCredentialStorage(app),
                new com.viruspoker.ai.wallet.AndroidKeystoreKeyWrapper("vp_session_master_key_v1"));
        // 구형 평문 인증 정보는 재사용하지 않고 한 번 다시 로그인하도록 한다.
        prefs.edit().remove("token").remove("account_token").commit();
        // 서버는 20초마다 ping을 보내지만, 이쪽에서도 보내 죽은 연결을 빨리 알아챈다
        http = new OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build();
        com.viruspoker.ai.session.AiConnection.attach(app, this);
    }

    // ---- 상태 조회 ----

    public State state() {
        return state;
    }

    /** 다른 기기에서 같은 계정으로 접속해 이쪽 연결이 밀려났는지. */
    public boolean wasReplaced() {
        return replaced;
    }

    public String myId() {
        return myId;
    }

    public String nickname() {
        return prefs.getString("nickname", "");
    }

    /** 내 프로필 {guest, nickname, games?, losses?, loss_reasons?}. 아직 모르면 null. */
    public JSONObject account() {
        return account;
    }

    /** 구글 계정으로 로그인한 상태 (서버 확인 전이라도 로그인 유지 토큰이 있으면 true). */
    public boolean isLoggedIn() {
        return account != null ? !account.optBoolean("guest", true) : credentials.accountToken() != null;
    }

    /** 마지막으로 받은 방 정보 (방에 없으면 null). */
    public JSONObject lastRoom() {
        return lastRoom;
    }

    /** 마지막으로 받은 게임 상태 (게임 중이 아니면 null). */
    public JSONObject lastGameState() {
        return lastGameState;
    }

    /** 화면 진입 직전에 수신한 관전 상태. 재접속·방 이동 시 폐기한다. */
    public JSONObject lastSpectatorState() { return lastSpectatorState; }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ---- 연결 ----

    /** 저장된 닉네임으로 접속 (이미 연결 중이면 아무것도 안 함). */
    public void connect() {
        if (nickname().isEmpty()) return;
        wanted = true;
        replaced = false;
        if (socket == null) open();
    }

    public void disconnect() {
        wanted = false;
        main.removeCallbacksAndMessages(null);
        if (socket != null) socket.close(1000, null);
        socket = null;
        generation++;
        setState(State.DISCONNECTED);
    }

    /** 닉네임을 저장하고, 접속 중이면 서버에도 바꾼다. */
    public void setNickname(String nickname) {
        prefs.edit().putString("nickname", nickname).apply();
        if (state == State.CONNECTED) {
            try {
                send(Protocol.simple("set_nickname").put("nickname", nickname));
            } catch (JSONException e) {
                Log.w(TAG, "닉네임 메시지 생성 실패", e);
            }
        }
    }

    /**
     * 방 나가기. 서버 응답(left_room)을 기다리지 않고 보관 중인 방·게임 상태를 바로 지운다 —
     * 그 사이 다른 화면이 예전 방 상태를 보고 게임 화면을 다시 여는 일을 막는다.
     */
    public boolean leaveRoom() {
        boolean sent = false;
        try {
            sent = send(Protocol.simple("leave_room"));
        } catch (JSONException e) {
            Log.w(TAG, "leave_room 생성 실패", e);
        }
        lastRoom = null;
        lastGameState = null;
        lastSpectatorState = null;
        return sent;
    }

    /**
     * 구글 ID 토큰으로 로그인. 새 세션으로 다시 접속해 hello에 실어 보낸다 (게스트 세션은 서버가 유예 후 정리).
     * 처음 로그인하는 계정이면 지금 닉네임으로 계정이 만들어진다.
     */
    public void loginWithGoogle(String idToken, String fallbackNickname) {
        if (nickname().isEmpty()) prefs.edit().putString("nickname", fallbackNickname).apply();
        credentials.beginLogin();
        resetIdentity();
        pendingGoogleIdToken = idToken;
        connect();
    }

    /** 로그아웃: 서버에 이 기기의 로그인 유지 토큰을 지우게 하고 게스트로 계속한다. */
    public void logout() {
        credentials.logout();
        resetIdentity();
        connect();
    }

    private void resetIdentity() {
        pendingGoogleIdToken = null;
        myId = null;
        account = null;
        lastRoom = null;
        lastGameState = null;
        lastSpectatorState = null;
        disconnect();
        for (Listener l : new ArrayList<>(listeners)) l.onIdentityReset();
    }

    /** 메시지 전송. 접속 중이 아니면 보내지 않고 false (끊긴 동안의 행동은 다시 보내지 않는 원칙). */
    public boolean send(JSONObject msg) {
        return sendJson(msg.toString());
    }

    /** JSON 문자열 그대로 전송 — AI 지갑 등 다른 모듈의 MessageSender로 쓸 수 있다. */
    public boolean sendJson(String json) {
        if (socket == null || state != State.CONNECTED) return false;
        return socket.send(json);
    }

    private void open() {
        int gen = ++generation;
        setState(State.CONNECTING);
        Request req = new Request.Builder().url(ServerConfig.URL).build();
        socket = http.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                main.post(() -> {
                    if (gen != generation) return;
                    try {
                        // 구글 로그인 직후면 새 세션으로 (세션 토큰 없이) ID 토큰을, 아니면 저장된 로그인 유지 토큰을 보낸다
                        JSONObject hello = Protocol.hello(nickname(), credentials.sessionToken(), pendingGoogleIdToken,
                                pendingGoogleIdToken == null ? credentials.accountToken() : null);
                        if (credentials.pendingLogout() != null) hello.put("logout_token", credentials.pendingLogout());
                        ws.send(hello.toString());
                    } catch (JSONException e) {
                        Log.w(TAG, "hello 생성 실패", e);
                    }
                });
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                main.post(() -> {
                    if (gen == generation) handle(text);
                });
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(code, null);
                main.post(() -> {
                    if (gen == generation) dropped(code);
                });
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                main.post(() -> {
                    if (gen == generation) dropped(-1);
                });
            }
        });
    }

    private void handle(String text) {
        JSONObject m;
        try {
            m = new JSONObject(text);
        } catch (JSONException e) {
            Log.w(TAG, "JSON이 아닌 메시지 무시");
            return;
        }
        String type = m.optString("type");
        switch (type) {
            case "welcome":
                if (m.optBoolean("identity_reset") || m.optBoolean("account_expired")
                        || (myId != null && !myId.equals(m.optString("id")))) {
                    lastRoom = lastGameState = lastSpectatorState = null;
                    for (Listener l : new ArrayList<>(listeners)) l.onIdentityReset();
                }
                lastSpectatorState = null;
                myId = m.optString("id");
                pendingGoogleIdToken = null;
                account = m.optJSONObject("account");
                credentials.welcome(m.optString("token"), m.has("account_token") ? m.optString("account_token") : null,
                        account == null || account.optBoolean("guest", true), m.optBoolean("logout_ack"));
                prefs.edit().putString("nickname", m.optString("nickname")).apply();
                attempt = 0;
                setState(State.CONNECTED);
                break;
            case "room":
                if (lastRoom == null || !lastRoom.optString("code").equals(m.optString("code"))
                        || (!"PLAYING".equals(lastRoom.optString("state")) && "PLAYING".equals(m.optString("state")))) {
                    lastSpectatorState = null;
                }
                lastRoom = m;
                if (!"PLAYING".equals(m.optString("state"))) lastGameState = null;
                break;
            case "left_room":
                lastRoom = null;
                lastGameState = null;
                lastSpectatorState = null;
                break;
            case "profile":
                account = m;
                break;
            case "error":
                // 구글 로그인 검증 실패면 서버가 연결을 닫는다 — 같은 토큰으로 계속 재시도하지 않게 버린다
                if ("hello".equals(m.optString("request"))) pendingGoogleIdToken = null;
                break;
            case "spectator_state":
                lastSpectatorState = m;
                break;
            case "game_state":
                lastGameState = m;
                break;
            default:
                break;
        }
        for (Listener l : new ArrayList<>(listeners)) l.onMessage(type, m);
    }

    private void dropped(int code) {
        if (socket == null) return;  // 같은 끊김이 onClosing·onFailure로 두 번 올 수 있다
        socket = null;
        if (code == REPLACED_CLOSE_CODE) {
            replaced = true;
            wanted = false;
        }
        if (!wanted) {
            setState(State.DISCONNECTED);
            return;
        }
        long delay = Math.min(MAX_RETRY_MS, 1000L << Math.min(attempt, 4));
        attempt++;
        setState(State.CONNECTING);
        main.postDelayed(() -> {
            if (wanted && socket == null) open();
        }, delay);
    }

    private void setState(State s) {
        if (state == s) return;
        state = s;
        for (Listener l : new ArrayList<>(listeners)) l.onConnectionState(s);
    }
}
