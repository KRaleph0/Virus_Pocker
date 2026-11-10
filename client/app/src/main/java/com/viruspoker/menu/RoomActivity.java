package com.viruspoker.menu;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.ai.brand.AiBrandIcon;
import com.viruspoker.game.EventText;
import com.viruspoker.game.GameActivity;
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

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ServerConnection conn;
    private AiConnection aiConn;
    private TextView roomName;
    private TextView roomCode;
    private TextView publicNote;
    private TextView connStatus;
    private TextView lastResult;
    private TextView message;
    private Button btnPublic;
    private Button btnExploits;
    private Button btnStart;
    private Button btnRole;
    private Button btnReveal;
    private TextView spectators;
    private AiRoomState aiRoom;
    private AiSeatSheet aiSheet;
    private LinearLayout seatGrid;
    private LinearLayout aiConnBar;
    private LinearLayout aiConnChipGroup;
    private final RoomAiConnectionState roomConnection = new RoomAiConnectionState();
    private final Runnable connectionTimeout = () -> {
        roomConnection.reset();
        renderConnectionChips();
        say("연결 변경 결과를 확인하지 못했습니다. 연결 상태를 다시 확인해 주세요.");
        requestRoomConnection();
    };

    private RoomInfo room;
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
        conn = ServerConnection.get(this);
        aiConn = AiConnection.get(this);

        roomName = findViewById(R.id.roomName);
        roomCode = findViewById(R.id.roomCode);
        publicNote = findViewById(R.id.publicNote);
        connStatus = findViewById(R.id.connStatus);
        lastResult = findViewById(R.id.lastResult);
        lastResult.setOnClickListener(v -> {
            if (room != null && !room.playing && room.lastResult != null)
                com.viruspoker.ai.result.AiResultActivity.open(this);
        });
        message = findViewById(R.id.message);
        btnPublic = findViewById(R.id.btnPublic);
        btnExploits = findViewById(R.id.btnExploits);
        btnStart = findViewById(R.id.btnStart);
        btnRole = findViewById(R.id.btnRole);
        btnReveal = findViewById(R.id.btnReveal);
        spectators = findViewById(R.id.spectators);
        seatGrid = findViewById(R.id.seatGrid);
        aiConnBar = findViewById(R.id.aiConnBar);
        aiConnChipGroup = findViewById(R.id.aiConnChipGroup);
        TextView aiConnBarLabel = findViewById(R.id.aiConnBarLabel);
        if (aiConnBarLabel != null) PixelUi.boldText(aiConnBarLabel);
        PixelUi.boldText(roomName);
        PixelUi.boldText(roomCode);

        MenuUi.panel(roomCode, PixelUi.PanelTone.GOLD);
        MenuUi.button(btnPublic, PixelUi.Tone.WHITE);
        MenuUi.button(btnExploits, PixelUi.Tone.PURPLE);
        MenuUi.button(btnStart, PixelUi.Tone.BLUE);
        MenuUi.button(btnRole, PixelUi.Tone.WHITE);
        MenuUi.button(btnReveal, PixelUi.Tone.PURPLE);
        MenuUi.button(findViewById(R.id.btnAiSettings), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnLeave), PixelUi.Tone.RED);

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
        findViewById(R.id.btnAiSettings).setOnClickListener(v -> startActivity(new Intent(this, AiSettingsActivity.class)));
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
            finish();  // 게임 중에 나갔거나 방이 사라짐
            return;
        }
        onRoom(last);
        handler.post(countdown);
    }

    @Override
    protected void onStop() {
        if (aiSheet != null) aiSheet.dismiss();
        if (aiConn != null) aiConn.wallet.removeListener(this);
        conn.removeListener(this);
        handler.removeCallbacks(connectionTimeout);
        roomConnection.reset();
        handler.removeCallbacks(countdown);
        super.onStop();
    }

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        if (room != null) { requestRoomConnection(); renderConnectionChips(); }
    }

    @Override
    public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) {
        if (room != null) renderConnectionChips();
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
                renderConnectionChips();
                if (changed) say("내 NPC 연결을 변경했습니다");
                break;
            case "error":
                if ("set_room_ai_connection".equals(msg.optString("request"))) {
                    roomConnection.rejectChange();
                    handler.removeCallbacks(connectionTimeout);
                    requestRoomConnection();
                    renderConnectionChips();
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
        roomCode.setText("코드 " + room.code);
        btnPublic.setText(room.isPublic ? "공개방" : "비공개방");
        btnPublic.setEnabled(host && waiting);
        btnExploits.setText(room.exploits ? "익스플로잇 켬" : "익스플로잇 끔");
        btnExploits.setEnabled(host && waiting);
        btnReveal.setText(aiRoom.reveal ? "전체 공개 켬" : "전체 공개 끔");
        btnReveal.setEnabled(host && waiting);
        btnRole.setText(aiRoom.isSpectator(conn.myId()) ? "플레이어로 전환" : "관전자로 전환");
        btnRole.setEnabled(waiting && (!aiRoom.isSpectator(conn.myId()) || aiRoom.canAdd()));
        publicNote.setText("좌석 " + aiRoom.playerCount() + "/" + room.maxPlayers
                + " · 관전자 " + aiRoom.spectatorCount() + "명 · "
                + (aiRoom.reveal ? "사람 플레이어가 없는 판에서만 손패 전체 공개" : "관전자에게 공개 정보만 표시"));

        btnStart.setVisibility(host ? android.view.View.VISIBLE : android.view.View.GONE);
        btnStart.setEnabled(online && aiRoom.canStart(conn.myId()));
        if (room.lastResult != null && !room.lastResult.nickname.isEmpty()) {
            lastResult.setText("지난 판: " + room.lastResult.nickname + " 패배 — " + EventText.lossReason(room.lastResult.reason));
            lastResult.append(" · " + getString(R.string.ai_result_open));
            lastResult.setEnabled(waiting);
        } else {
            lastResult.setText("");
        }
        if (room.playing) say("게임 진행 중 · 관전자는 좌석을 차지하지 않습니다");
        else if (!online) say("연결을 복구하면 대기실을 다시 사용할 수 있습니다");
        else if (!host) say("방장이 게임을 시작하기를 기다리는 중…");
        else if (aiRoom.playerCount() < 2) say("사람 또는 AI가 2명 이상이면 시작할 수 있습니다");
        else say("");
        renderConnectionChips();
        renderSeats();
    }

    /**
     * 대기실 상단 인라인 연결 선택기 칩 바를 렌더링한다.
     * 칩 탭은 방 연결만 변경하며 서버 확인 후 선택 표시를 갱신한다.
     */
    private void renderConnectionChips() {
        if (aiConnChipGroup == null) return;
        aiConnChipGroup.removeAllViews();
        if (aiConnBar != null) {
            aiConnBar.setVisibility(View.VISIBLE);
        }

        boolean online = conn.state() == ServerConnection.State.CONNECTED;
        boolean waiting = room != null && !room.playing && online
                && roomConnection.isReady() && !roomConnection.isPending();
        CredentialSummary.WalletResponse wallet = aiConn != null ? aiConn.wallet.getLastWalletResponse() : null;
        ModelInfo.CatalogResponse catalog = aiConn != null ? aiConn.wallet.getLastCatalogResponse() : null;
        List<CredentialSummary.ConnectionOption> options = wallet != null
                ? wallet.activeConnections(catalog)
                : java.util.Collections.emptyList();

        if (options.isEmpty()) {
            TextView addKeyChip = makeConnectionChip("+ 내 AI 지갑에서 키 등록", null, false, true);
            addKeyChip.setOnClickListener(v -> startActivity(new Intent(this, AiSettingsActivity.class)));
            aiConnChipGroup.addView(addKeyChip);
            return;
        }

        for (CredentialSummary.ConnectionOption opt : options) {
            boolean selected = roomConnection.matches(opt.credentialId, opt.modelKey);
            String label = (selected ? "● " : "○ ") + opt.chipLabel();
            TextView chip = makeConnectionChip(label, opt.iconKey, selected, waiting);
            chip.setContentDescription("내 NPC 연결 " + opt.chipLabel() + (selected ? " 선택됨" : " 선택"));
            if (waiting) {
                chip.setOnClickListener(v -> {
                    if (!roomConnection.beginChange()) return;
                    if (!conn.sendJson(AiProtocolMessages.setRoomAiConnection(opt.credentialId, opt.modelKey))) {
                        roomConnection.rejectChange();
                        say("서버에 연결되어 있지 않습니다");
                    } else {
                        say("내 NPC 연결을 변경하는 중…");
                        handler.postDelayed(connectionTimeout, 10000);
                    }
                    renderConnectionChips();
                });
            }
            aiConnChipGroup.addView(chip);
        }
    }

    private void requestRoomConnection() {
        if (room != null && aiConn != null && aiConn.session.isReady()
                && conn.state() == ServerConnection.State.CONNECTED && !roomConnection.isPending()) {
            conn.sendJson("{\"type\":\"get_room_ai_connection\"}");
        }
    }

    private TextView makeConnectionChip(String label, String iconKey, boolean selected, boolean enabled) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        chip.setTextColor(selected ? 0xFFFFD54F : 0xFFEAE3D5);
        if (selected) PixelUi.boldText(chip);
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setSingleLine(true);
        chip.setMinHeight(dp(48));
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setEnabled(enabled);
        chip.setAlpha(enabled ? 1f : 0.6f);
        if (iconKey != null && !iconKey.isEmpty()) {
            AiBrandIcon.leading(chip, iconKey, 14);
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(selected ? 0xFF2B2314 : 0xFF18222C);
        bg.setStroke(dp(1), selected ? 0xFFFFD54F : 0xFF3A4A5A);
        chip.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, dp(6), 0);
        chip.setLayoutParams(lp);
        return chip;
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
            seatGrid.addView(seatCard(m.nickname, tag, status, m.connected
                    ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.HOLDING, 1f));
        }
        for (AiSeatInfo seat : aiRoom.seats) {
            boolean editable = aiRoom.canEdit(conn.myId(), seat);
            boolean removable = aiRoom.canRemove(conn.myId(), seat);
            LinearLayout card = seatCard(seat.modelLabel, seat.personaLabel,
                    seat.ownerNickname + "\n" + (editable ? "눌러서 설정" : removable ? "눌러서 관리" : "AI 참가자"),
                    PixelUi.SeatTone.TARGET, 1f);
            card.setContentDescription(seat.modelLabel + " " + seat.personaLabel + " " + seat.ownerNickname + " 추가");
            com.viruspoker.ai.brand.AiBrandIcon.leading((TextView) card.getChildAt(0), seat.iconKey, 22);
            if ((editable || removable) && conn.state() == ServerConnection.State.CONNECTED) card.setOnClickListener(v -> openAiSheet(seat));
            seatGrid.addView(card);
        }
        for (int i = aiRoom.playerCount(); i < room.maxPlayers; i++) {
            LinearLayout empty = seatCard("+ AI 추가", "빈 자리", "모델 · 성격 선택", PixelUi.SeatTone.NORMAL, 0.7f);
            if (aiRoom.canAdd() && conn.state() == ServerConnection.State.CONNECTED) empty.setOnClickListener(v -> openAiSheet(null));
            seatGrid.addView(empty);
        }
        StringBuilder names = new StringBuilder("관전자");
        for (RoomInfo.Member m : room.members) if (aiRoom.isSpectator(m.id)) names.append(" · ").append(m.nickname);
        spectators.setText(aiRoom.spectatorCount() == 0 ? "관전자가 없습니다" : names.toString());
    }

    private void openAiSheet(AiSeatInfo seat) {
        if (aiSheet != null && aiSheet.isShowing()) return;
        aiSheet = new AiSeatSheet(this, seat);
        aiSheet.show();
    }

    private LinearLayout seatCard(String name, String tag, String status, PixelUi.SeatTone tone, float alpha) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(8), dp(10), dp(8), dp(10));
        card.setAlpha(alpha);
        if (!PixelUi.apply(card, PixelUi.seat(getResources(), tone))) card.setBackgroundColor(0xE61E2A33);

        TextView n = text(name, 15, 0xFFFFFFFF);
        PixelUi.boldText(n);
        n.setGravity(Gravity.CENTER);
        n.setMaxLines(2);
        card.addView(n);
        if (!tag.isEmpty()) card.addView(text(tag, 12, 0xFFFFD54F));
        if (!status.isEmpty()) {
            card.addView(text(status, 12, status.startsWith("끊김") ? 0xFFFF5252 : 0xFF69F0AE));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(120), dp(130));
        lp.setMargins(dp(4), 0, dp(4), 0);
        card.setLayoutParams(lp);
        return card;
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
        message.setText(text);
    }

    private TextView text(String s, float sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
