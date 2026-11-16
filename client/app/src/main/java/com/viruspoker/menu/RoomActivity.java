package com.viruspoker.menu;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.text.TextUtils;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.EventText;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;
import com.viruspoker.ai.lobby.AiRoomState;
import com.viruspoker.ai.lobby.AiSeatSheet;
import com.viruspoker.ai.lobby.RoomAiConnectionState;
import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.ai.spectator.SpectatorActivity;
import com.viruspoker.ai.wallet.AiWalletManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * 대기실: 방 코드(누르면 복사), 공개/비공개·익스플로잇 켬/끔 전환(방장), 참가자 자리, 게임 시작(방장), 나가기.
 * 방이 게임 중(PLAYING)이 되면 인게임 화면(온라인 모드)을 연다. 판이 끝나면 서버가 방을 대기실로 돌려놓는다.
 *
 * AI 좌석은 서버의 소유자·방장 권한에 따라 편집하며 관전자는 정원에서 제외한다.
 */
public class RoomActivity extends AppCompatActivity implements ServerConnection.Listener, AiWalletManager.Listener {
    /** 혼자 하기에서 AI와 하려고 만든 비공개 방: 방 코드·공개 설정을 숨기고 제목을 "혼자 하기"로 표시한다. */
    public static final String EXTRA_SOLO = "solo";
    private static final long FEEDBACK_DURATION_MS = 4500L;
    private static final String STATE_REOPEN_NPC = "reopen_npc_after_wallet";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ServerConnection conn;
    private AiConnection aiConn;
    private TextView roomName;
    private Button roomCode;
    private TextView publicNote;
    private TextView connStatus;
    private View lastResult;
    private TextView lastResultSummary;
    private TextView lastResultAction;
    private TextView message;
    private Button btnPublic;
    private Button btnExploits;
    private Button btnStart;
    private Button btnRole;
    private Button btnReveal;
    private View spectatorButton;
    private TextView spectators;
    private AiRoomState aiRoom;
    private AiSeatSheet aiSheet;
    private LinearLayout seatGrid;
    private GameOverlay overlay;
    private RoomNpcDialog npcDialog;
    private boolean showingSpectators;
    private boolean reopenNpcAfterWallet;
    private RoomInfo room;
    private String activeFeedback = "";
    private long feedbackUntilMs;
    private final RoomAiConnectionState roomConnection = new RoomAiConnectionState();
    private final Runnable clearFeedback = () -> {
        activeFeedback = "";
        feedbackUntilMs = 0L;
        if (room != null) renderHint();
    };
    private final Runnable connectionTimeout = () -> {
        roomConnection.reset();
        reportConnectionError(getString(R.string.room_npc_check_error));
        requestRoomConnection();
    };

    private long roomReceivedAt;
    private boolean gameLaunched;
    private boolean solo;

    /** 끊긴 사람의 남은 대기 시간을 1초마다 다시 그린다. */
    private final Runnable countdown = new Runnable() {
        @Override
        public void run() {
            if (room != null) {
                for (RoomInfo.Member member : room.members) {
                    if (!member.connected && member.reconnectSeconds >= 0) {
                        renderSeats();
                        break;
                    }
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_room);
        MenuUi.fullscreen(this);
        reopenNpcAfterWallet = savedInstanceState != null && savedInstanceState.getBoolean(STATE_REOPEN_NPC);
        conn = ServerConnection.get(this);
        aiConn = AiConnection.get(this);

        roomName = findViewById(R.id.roomName);
        roomCode = findViewById(R.id.roomCode);
        publicNote = findViewById(R.id.publicNote);
        connStatus = findViewById(R.id.connStatus);
        lastResult = findViewById(R.id.lastResult);
        lastResultSummary = findViewById(R.id.lastResultSummary);
        lastResultAction = findViewById(R.id.lastResultAction);
        lastResult.setOnClickListener(v -> {
            if (room != null && !room.playing && room.lastResult != null && hasLastAiResult())
                com.viruspoker.ai.result.AiResultActivity.open(this);
        });
        message = findViewById(R.id.message);
        btnPublic = findViewById(R.id.btnPublic);
        btnExploits = findViewById(R.id.btnExploits);
        btnStart = findViewById(R.id.btnStart);
        btnRole = findViewById(R.id.btnRole);
        btnReveal = findViewById(R.id.btnReveal);
        spectatorButton = findViewById(R.id.spectatorButton);
        spectators = findViewById(R.id.spectators);
        seatGrid = findViewById(R.id.seatGrid);
        overlay = findViewById(R.id.overlay);
        overlay.setOnHidden(() -> showingSpectators = false);
        spectatorButton.setOnClickListener(v -> showSpectators());
        PixelUi.boldText(roomName);
        PixelUi.boldText(roomCode);
        PixelUi.boldText(lastResultAction);

        MenuUi.button(roomCode, PixelUi.Tone.GOLD);
        MenuUi.button(btnPublic, PixelUi.Tone.WHITE);
        MenuUi.button(btnExploits, PixelUi.Tone.PURPLE);
        MenuUi.button(btnStart, PixelUi.Tone.BLUE);
        MenuUi.button(btnRole, PixelUi.Tone.WHITE);
        MenuUi.button(btnReveal, PixelUi.Tone.PURPLE);
        MenuUi.button(findViewById(R.id.btnNpcSettings), PixelUi.Tone.WHITE);
        MenuUi.button(findViewById(R.id.btnLeave), PixelUi.Tone.RED);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (overlay.isShowing()) {
                    overlay.hide();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        solo = getIntent().getBooleanExtra(EXTRA_SOLO, false);
        if (solo) {
            roomCode.setVisibility(android.view.View.GONE);
            btnPublic.setVisibility(android.view.View.GONE);
            btnReveal.setVisibility(android.view.View.GONE);
        }
        roomCode.setOnClickListener(v -> copyCode());
        btnPublic.setOnClickListener(v -> togglePublic());
        btnExploits.setOnClickListener(v -> toggleExploits());
        btnStart.setOnClickListener(v -> send(simple("start_game")));
        findViewById(R.id.btnLeave).setOnClickListener(v -> leave());
        findViewById(R.id.btnNpcSettings).setOnClickListener(v -> openNpcSettings());
        btnRole.setOnClickListener(v -> {
            if (aiRoom != null && !conn.sendJson(AiProtocolMessages.setRole(!aiRoom.isSpectator(conn.myId())))) say("서버에 연결되어 있지 않습니다");
        });
        btnReveal.setOnClickListener(v -> {
            try { send(simple("update_room").put("reveal_to_spectators", !aiRoom.reveal)); }
            catch (JSONException ignored) { }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        gameLaunched = false;
        conn.addListener(this);
        if (aiConn != null) {
            aiConn.wallet.addListener(this);
            aiConn.session.synchronize();
        }
        MenuUi.showConnection(connStatus, conn);
        JSONObject last = conn.lastRoom();
        if (last == null) {
            reopenNpcAfterWallet = false;
            finish();  // 게임 중에 나갔거나 방이 사라짐
            return;
        }
        onRoom(last);
        handler.post(countdown);
        if (reopenNpcAfterWallet) {
            reopenNpcAfterWallet = false;
            if (room != null && !room.playing && !gameLaunched) handler.post(this::openNpcSettings);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(STATE_REOPEN_NPC, reopenNpcAfterWallet);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onStop() {
        if (aiSheet != null) aiSheet.dismiss();
        if (npcDialog != null) npcDialog.dismiss();
        if (overlay != null && overlay.isShowing()) overlay.hide();
        showingSpectators = false;
        if (aiConn != null) aiConn.wallet.removeListener(this);
        conn.removeListener(this);
        handler.removeCallbacks(connectionTimeout);
        handler.removeCallbacks(clearFeedback);
        roomConnection.reset();
        handler.removeCallbacks(countdown);
        super.onStop();
    }

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        if (room != null) { requestRoomConnection(); renderNpcDialog(); }
    }

    @Override
    public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) {
        if (room != null) renderNpcDialog();
    }

    // ---- 서버 메시지 ----

    @Override
    public void onConnectionState(ServerConnection.State state) {
        MenuUi.showConnection(connStatus, conn);
        if (state != ServerConnection.State.CONNECTED) {
            roomConnection.reset();
            handler.removeCallbacks(connectionTimeout);
        }
        if (aiConn != null && state == ServerConnection.State.CONNECTED) {
            aiConn.session.synchronize();
        }
        if (room != null) render();
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        switch (type) {
            case "room":
                onRoom(msg);
                break;
            case "left_room":
                finish();
                break;
            case "ai_room_connection":
                boolean changed = roomConnection.receive(msg.optString("room_code"),
                        CredentialSummary.DefaultConnection.fromMap(
                                AiJson.obj(AiJson.parseObject(msg.toString()), "connection")),
                        "set_room_ai_connection".equals(msg.optString("request")));
                if (!roomConnection.isPending()) handler.removeCallbacks(connectionTimeout);
                renderNpcDialog();
                if (changed) {
                    if (npcDialog != null) npcDialog.dismiss();
                    say(getString(R.string.room_npc_saved));
                }
                break;
            case "error":
                if ("set_room_ai_connection".equals(msg.optString("request"))) {
                    roomConnection.rejectChange();
                    handler.removeCallbacks(connectionTimeout);
                    requestRoomConnection();
                    reportConnectionError(msg.optString("message"));
                    break;
                }
                if ("get_room_ai_connection".equals(msg.optString("request"))) {
                    reportConnectionError(msg.optString("message"));
                    break;
                }
                say(msg.optString("message"));
                break;
            case "spectator_state":
                if (room != null && room.playing) openGame();
                break;
            default:
                break;
        }
    }

    private void onRoom(JSONObject msg) {
        try {
            room = Protocol.room(msg);
            aiRoom = new AiRoomState(AiJson.parseObject(msg.toString()));
        } catch (JSONException e) {
            say("방 정보를 읽지 못했습니다");
            return;
        }
        roomConnection.enter(room.code);
        roomReceivedAt = SystemClock.elapsedRealtime();
        requestRoomConnection();
        render();
        if (room.playing) openGame();
    }

    private void openGame() {
        if (!gameLaunched) {
            gameLaunched = true;
            if (aiRoom.isSpectator(conn.myId())) startActivity(new Intent(this, SpectatorActivity.class));
            else startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_ONLINE, true));
        }
    }

    // ---- 그리기 ----

    private void render() {
        boolean host = room.host.equals(conn.myId());
        boolean online = conn.state() == ServerConnection.State.CONNECTED;
        boolean waiting = !room.playing && online;
        roomName.setText(solo ? "혼자 하기" : room.name);
        roomCode.setText("코드 " + room.code + " · 복사");
        roomCode.setContentDescription("방 코드 " + room.code + ", 누르면 복사");
        btnPublic.setText(room.isPublic ? "공개방" : "비공개방");
        btnPublic.setEnabled(host && waiting);
        btnExploits.setText(room.exploits ? "익스플로잇 켬" : "익스플로잇 끔");
        btnExploits.setEnabled(host && waiting);
        btnReveal.setText(aiRoom.reveal ? "NPC전 전체 공개 켬" : "NPC전 전체 공개 끔");
        btnReveal.setEnabled(host && waiting);
        btnRole.setText(aiRoom.isSpectator(conn.myId()) ? "플레이어로 전환" : "관전자로 전환");
        btnRole.setEnabled(waiting && (!aiRoom.isSpectator(conn.myId()) || aiRoom.canAdd()));
        publicNote.setText(getString(R.string.room_seats, aiRoom.playerCount(), room.maxPlayers));
        int spectatorCount = aiRoom.spectatorCount();
        String spectatorText = getString(R.string.room_spectators, spectatorCount);
        spectators.setText(spectatorText);
        spectatorButton.setEnabled(spectatorCount > 0);
        spectatorButton.setClickable(spectatorCount > 0);
        spectatorButton.setContentDescription(spectatorCount > 0 ? spectatorText + ", 누르면 관전자 명단 보기" : null);
        if (showingSpectators && overlay.isShowing()) {
            if (spectatorCount == 0) overlay.hide();
            else overlay.updateText(getString(R.string.room_spectators_title, spectatorCount), spectatorNames());
        }
        btnStart.setVisibility(host ? View.VISIBLE : View.GONE);
        btnStart.setEnabled(online && aiRoom.canStart(conn.myId()));
        if (room.lastResult != null && !room.lastResult.nickname.isEmpty()) {
            boolean hasAi = hasLastAiResult();
            lastResult.setVisibility(View.VISIBLE);
            lastResultSummary.setText("지난 판: " + room.lastResult.nickname + " 패배 — " + EventText.lossReason(room.lastResult.reason));
            lastResultSummary.setTextColor(hasAi ? 0xFFECEFF1 : 0xFFB0BEC5);
            lastResultAction.setVisibility(hasAi ? View.VISIBLE : View.GONE);
            lastResult.setEnabled(hasAi && waiting);
            lastResult.setClickable(hasAi && waiting);
        } else {
            lastResult.setVisibility(View.GONE);
        }
        renderHint();
        renderNpcDialog();
        renderSeats();
    }

    private boolean hasLastAiResult() {
        return (room != null && room.lastResult != null && room.lastResult.hasAi)
                || (aiConn != null && aiConn.results.result() != null && !aiConn.results.result().summary.items.isEmpty());
    }

    private void renderHint() {
        if (room == null) return;
        boolean online = conn.state() == ServerConnection.State.CONNECTED;
        boolean host = room.host.equals(conn.myId());
        if (room.playing) {
            message.setText("게임 진행 중 · 관전자는 좌석을 차지하지 않습니다");
            return;
        }
        if (!online) {
            message.setText("연결을 복구하면 대기실을 다시 사용할 수 있습니다");
            return;
        }
        if (!TextUtils.isEmpty(activeFeedback) && SystemClock.elapsedRealtime() < feedbackUntilMs) {
            message.setText(activeFeedback);
            return;
        }
        activeFeedback = "";
        if (!host) message.setText("방장이 게임을 시작하기를 기다리는 중…");
        else if (aiRoom.playerCount() < 2) message.setText("플레이어와 NPC를 합쳐 2명부터 시작할 수 있습니다");
        else message.setText("");
    }

    private void openNpcSettings() {
        if (room == null || room.playing || (npcDialog != null && npcDialog.isShowing())) return;
        npcDialog = new RoomNpcDialog(this, roomConnection, this::applyRoomConnection, () -> {
            reopenNpcAfterWallet = true;
            startActivity(new Intent(this, AiSettingsActivity.class));
        });
        npcDialog.setOnDismissListener(d -> npcDialog = null);
        npcDialog.show();
        renderNpcDialog();
        requestRoomConnection();
    }

    private List<CredentialSummary.ConnectionOption> availableConnections() {
        CredentialSummary.WalletResponse wallet = aiConn.wallet.getLastWalletResponse();
        if (wallet == null) return java.util.Collections.emptyList();
        return wallet.activeConnections(aiConn.wallet.getLastCatalogResponse());
    }

    private void applyRoomConnection(CredentialSummary.ConnectionOption option) {
        if (room == null || room.playing || !roomConnection.beginChange()) return;
        if (!conn.sendJson(AiProtocolMessages.setRoomAiConnection(option.credentialId, option.modelKey))) {
            roomConnection.rejectChange();
            reportConnectionError(getString(R.string.room_npc_offline));
            return;
        }
        handler.postDelayed(connectionTimeout, 10000);
        renderNpcDialog();
    }

    private void reportConnectionError(String text) {
        if (npcDialog != null) npcDialog.showError(text);
        renderNpcDialog();
        say(text);
    }

    private void renderNpcDialog() {
        if (npcDialog == null || !npcDialog.isShowing()) return;
        List<CredentialSummary.ConnectionOption> options = availableConnections();
        boolean online = conn.state() == ServerConnection.State.CONNECTED;
        boolean walletReady = aiConn.session.isReady() && aiConn.wallet.getLastWalletResponse() != null;
        boolean ready = online && walletReady && roomConnection.isReady() && room != null && !room.playing;
        boolean hasCredentials = !aiConn.wallet.getCredentials().isEmpty();
        String notice = "";
        if (!online) notice = getString(R.string.room_npc_offline);
        else if (!aiConn.session.isReady()) notice = aiConn.session.statusText();
        else if (!ready) notice = getString(R.string.room_npc_loading);
        else if (options.isEmpty()) notice = getString(hasCredentials ? R.string.room_npc_unusable : R.string.room_npc_missing);
        else if (confirmedOption(options) == null) notice = getString(R.string.room_npc_choose);
        npcDialog.render(options, ready, hasCredentials, notice);
    }

    private CredentialSummary.ConnectionOption confirmedOption(List<CredentialSummary.ConnectionOption> options) {
        for (CredentialSummary.ConnectionOption opt : options) {
            if (roomConnection.matches(opt.credentialId, opt.modelKey)) return opt;
        }
        return null;
    }

    private void requestRoomConnection() {
        if (room != null && aiConn != null && aiConn.session.isReady()
                && conn.state() == ServerConnection.State.CONNECTED && !roomConnection.isPending()) {
            conn.sendJson("{\"type\":\"get_room_ai_connection\"}");
        }
    }

    /** 플레이어·AI만 좌석으로 표시하고 관전자는 별도 목록으로 표시한다. */
    private void renderSeats() {
        seatGrid.removeAllViews();
        int elapsed = (int) ((SystemClock.elapsedRealtime() - roomReceivedAt) / 1000);
        for (RoomInfo.Member m : room.members) {
            if (aiRoom.isSpectator(m.id)) continue;
            String tag = m.id.equals(room.host) ? "방장" : "";
            if (m.id.equals(conn.myId())) tag = tag.isEmpty() ? "나" : tag + " · 나";
            String status;
            if (m.connected) {
                status = "준비됨";
            } else if (m.reconnectSeconds >= 0) {
                status = "끊김 · " + Math.max(0, m.reconnectSeconds - elapsed) + "초";
            } else {
                status = "끊김";
            }
            seatGrid.addView(MenuUi.seatCard(this, m.nickname, tag, status,
                    status.startsWith("끊김") ? 0xFFFF5252 : 0xFF69F0AE,
                    m.connected ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.HOLDING, 1f));
        }
        for (AiSeatInfo seat : aiRoom.seats) {
            boolean editable = aiRoom.canEdit(conn.myId(), seat);
            boolean removable = aiRoom.canRemove(conn.myId(), seat);
            com.viruspoker.ai.model.NpcProfile npc = seat.npcProfile();
            String displayName = !seat.nickname.isEmpty() ? seat.nickname : npc.name;
            String trait = !seat.npcTrait.isEmpty() ? seat.npcTrait : npc.trait;
            String actionLabel = editable ? "눌러서 변경" : removable ? "눌러서 제외" : "참가 중";
            LinearLayout card = MenuUi.seatCard(this, displayName, trait, npc.accentColor,
                    actionLabel, 0xFF69F0AE, PixelUi.SeatTone.TARGET, 1f, npc.portraitRes);
            card.setContentDescription(displayName + " " + trait + " " + seat.ownerNickname + " 추가");
            if ((editable || removable) && conn.state() == ServerConnection.State.CONNECTED) card.setOnClickListener(v -> openAiSheet(seat));
            seatGrid.addView(card);
        }
        for (int i = aiRoom.playerCount(); i < room.maxPlayers; i++) {
            LinearLayout empty = MenuUi.seatCard(this, "+ NPC 추가", "빈 자리", "", 0xFF69F0AE, PixelUi.SeatTone.NORMAL, 0.7f);
            if (aiRoom.canAdd() && conn.state() == ServerConnection.State.CONNECTED) empty.setOnClickListener(v -> openAiSheet(null));
            seatGrid.addView(empty);
        }
    }

    private String spectatorNames() {
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        for (RoomInfo.Member m : room.members) {
            if (aiRoom.isSpectator(m.id)) names.add(m.nickname);
        }
        return TextUtils.join("\n", names);
    }

    private void showSpectators() {
        if (aiRoom == null || aiRoom.spectatorCount() == 0) return;
        showingSpectators = true;
        overlay.show(GameOverlay.Banner.NONE, null,
                getString(R.string.room_spectators_title, aiRoom.spectatorCount()),
                spectatorNames(), true,
                new GameOverlay.Choice(getString(R.string.room_npc_close), PixelUi.Tone.WHITE, null));
    }

    private void openAiSheet(AiSeatInfo seat) {
        CredentialSummary.ConnectionOption confirmed = confirmedOption(availableConnections());
        if (seat == null && (roomConnection.isPending() || confirmed == null)) {
            openNpcSettings();
            return;
        }
        if (aiSheet != null && aiSheet.isShowing()) return;
        boolean canEditSeat = seat == null || (aiRoom != null && aiRoom.canEdit(conn.myId(), seat));
        aiSheet = new AiSeatSheet(this, seat,
                aiRoom != null ? aiRoom.seats : java.util.Collections.emptyList(),
                canEditSeat, confirmed);
        aiSheet.show();
    }

    // ---- 동작 ----

    private void copyCode() {
        if (room == null) return;
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("방 코드", room.code));
        say("방 코드 " + room.code + "를 복사했습니다");
    }

    private void togglePublic() {
        if (room == null) return;
        try {
            send(simple("update_room").put("public", !room.isPublic));
        } catch (JSONException ignored) {
            // 불리언 값만 넣으므로 실패하지 않는다
        }
    }

    private void toggleExploits() {
        if (room == null) return;
        try {
            send(simple("update_room").put("exploits", !room.exploits));
        } catch (JSONException ignored) {
            // 불리언 값만 넣으므로 실패하지 않는다
        }
    }

    private void leave() {
        conn.leaveRoom();  // 오프라인이어도 화면은 닫는다 (서버가 유예 후 정리)
        finish();
    }

    private boolean send(JSONObject msg) {
        if (msg != null && conn.send(msg)) return true;
        say("서버에 접속되어 있지 않습니다");
        return false;
    }

    private JSONObject simple(String type) {
        try {
            return Protocol.simple(type);
        } catch (JSONException e) {
            return null;
        }
    }

    private void say(String text) {
        handler.removeCallbacks(clearFeedback);
        if (TextUtils.isEmpty(text)) {
            activeFeedback = "";
            feedbackUntilMs = 0L;
            renderHint();
            return;
        }
        activeFeedback = text;
        feedbackUntilMs = SystemClock.elapsedRealtime() + FEEDBACK_DURATION_MS;
        message.setText(text);
        handler.postDelayed(clearFeedback, FEEDBACK_DURATION_MS);
    }
}
