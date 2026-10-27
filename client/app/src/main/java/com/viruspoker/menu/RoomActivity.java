package com.viruspoker.menu;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.EventText;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 대기실: 방 코드(누르면 복사), 공개/비공개·익스플로잇 켬/끔 전환(방장), 참가자 자리, 게임 시작(방장), 나가기.
 * 방이 게임 중(PLAYING)이 되면 인게임 화면(온라인 모드)을 연다. 판이 끝나면 서버가 방을 대기실로 돌려놓는다.
 *
 * AI 좌석·관전자 UI(요청서 진행 예정)는 빈 자리 칸과 좌석 카드에 붙일 수 있게 자리를 나눠 두었다.
 */
public class RoomActivity extends AppCompatActivity implements ServerConnection.Listener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ServerConnection conn;
    private TextView roomName;
    private TextView roomCode;
    private TextView publicNote;
    private TextView connStatus;
    private TextView lastResult;
    private TextView message;
    private Button btnPublic;
    private Button btnExploits;
    private Button btnStart;
    private LinearLayout seatGrid;

    private RoomInfo room;
    private long roomReceivedAt;
    private boolean gameLaunched;

    /** 끊긴 사람의 남은 대기 시간을 1초마다 다시 그린다. */
    private final Runnable countdown = new Runnable() {
        @Override
        public void run() {
            if (room != null) renderSeats();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_room);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        roomName = findViewById(R.id.roomName);
        roomCode = findViewById(R.id.roomCode);
        publicNote = findViewById(R.id.publicNote);
        connStatus = findViewById(R.id.connStatus);
        lastResult = findViewById(R.id.lastResult);
        message = findViewById(R.id.message);
        btnPublic = findViewById(R.id.btnPublic);
        btnExploits = findViewById(R.id.btnExploits);
        btnStart = findViewById(R.id.btnStart);
        seatGrid = findViewById(R.id.seatGrid);
        PixelUi.boldText(roomName);
        PixelUi.boldText(roomCode);

        MenuUi.panel(roomCode, PixelUi.PanelTone.GOLD);
        MenuUi.button(btnPublic, PixelUi.Tone.WHITE);
        MenuUi.button(btnExploits, PixelUi.Tone.PURPLE);
        MenuUi.button(btnStart, PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnLeave), PixelUi.Tone.RED);

        roomCode.setOnClickListener(v -> copyCode());
        btnPublic.setOnClickListener(v -> togglePublic());
        btnExploits.setOnClickListener(v -> toggleExploits());
        btnStart.setOnClickListener(v -> send(simple("start_game")));
        findViewById(R.id.btnLeave).setOnClickListener(v -> leave());
    }

    @Override
    protected void onStart() {
        super.onStart();
        gameLaunched = false;
        conn.addListener(this);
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
        conn.removeListener(this);
        handler.removeCallbacks(countdown);
        super.onStop();
    }

    // ---- 서버 메시지 ----

    @Override
    public void onConnectionState(ServerConnection.State state) {
        MenuUi.showConnection(connStatus, conn);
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
            case "error":
                say(msg.optString("message"));
                break;
            default:
                break;
        }
    }

    private void onRoom(JSONObject msg) {
        try {
            room = Protocol.room(msg);
        } catch (JSONException e) {
            say("방 정보를 읽지 못했습니다");
            return;
        }
        roomReceivedAt = SystemClock.elapsedRealtime();
        render();
        if (room.playing && !gameLaunched) {
            gameLaunched = true;
            startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_ONLINE, true));
        }
    }

    // ---- 그리기 ----

    private void render() {
        boolean host = room.host.equals(conn.myId());
        roomName.setText(room.name);
        roomCode.setText("코드 " + room.code);
        btnPublic.setText(room.isPublic ? "공개방" : "비공개방");
        btnPublic.setEnabled(host);
        btnExploits.setText(room.exploits ? "익스플로잇 켬" : "익스플로잇 끔");
        btnExploits.setEnabled(host);
        publicNote.setText(room.isPublic ? "로비 목록에 표시됩니다" : "코드로만 들어올 수 있습니다");

        btnStart.setVisibility(host ? android.view.View.VISIBLE : android.view.View.GONE);
        btnStart.setEnabled(room.members.size() >= 2);
        if (room.lastResult != null && !room.lastResult.nickname.isEmpty()) {
            lastResult.setText("지난 판: " + room.lastResult.nickname + " 패배 — " + EventText.lossReason(room.lastResult.reason));
        } else {
            lastResult.setText("");
        }
        if (!host) say("방장이 게임을 시작하기를 기다리는 중…");
        else if (room.members.size() < 2) say("2명 이상이 모이면 시작할 수 있습니다. 코드를 눌러 복사해 친구에게 보내세요");
        else say("");
        renderSeats();
    }

    /** 참가자 자리 + 빈 자리. (빈 자리 칸은 나중에 "AI 추가" 버튼 자리로 쓴다) */
    private void renderSeats() {
        seatGrid.removeAllViews();
        int elapsed = (int) ((SystemClock.elapsedRealtime() - roomReceivedAt) / 1000);
        for (RoomInfo.Member m : room.members) {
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
        for (int i = room.members.size(); i < room.maxPlayers; i++) {
            seatGrid.addView(seatCard("빈 자리", "", "", PixelUi.SeatTone.NORMAL, 0.5f));
        }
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
        n.setMaxLines(1);
        card.addView(n);
        if (!tag.isEmpty()) card.addView(text(tag, 12, 0xFFFFD54F));
        if (!status.isEmpty()) {
            card.addView(text(status, 12, status.startsWith("끊김") ? 0xFFFF5252 : 0xFF69F0AE));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(104), dp(96));  // 6자리 × (104 + 8) = 672dp — 16:9 화면 폭 안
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
