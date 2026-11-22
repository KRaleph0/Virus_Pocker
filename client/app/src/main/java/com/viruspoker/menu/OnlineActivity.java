package com.viruspoker.menu;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * 온라인 모드: 방 생성 / 방 코드로 입장, 공개방 목록 (화면이 보이는 동안 5초마다 자동 갱신).
 * 방에 들어가면(서버의 room 메시지) 대기실 화면으로 넘어가고, 뒤로 가면 모드 선택 화면으로 돌아간다.
 */
public class OnlineActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final long REFRESH_MS = 5000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ServerConnection conn;
    private EditText roomCode;
    private View codeRow;
    private TextView connStatus;
    private TextView message;
    private NoticeBanner notice;
    private LinearLayout roomList;
    private GameOverlay overlay;
    private boolean openingRoom;  // room 메시지가 연달아 와도 대기실은 한 번만 연다

    /** 공개방 목록 자동 갱신 (화면이 보이는 동안만). */
    private final Runnable autoRefresh = new Runnable() {
        @Override
        public void run() {
            if (conn.state() == ServerConnection.State.CONNECTED) conn.send(simple("list_rooms"));
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_online);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        roomCode = findViewById(R.id.roomCode);
        codeRow = findViewById(R.id.codeRow);
        connStatus = findViewById(R.id.connStatus);
        message = findViewById(R.id.message);
        notice = new NoticeBanner(message);
        roomList = findViewById(R.id.roomList);
        overlay = findViewById(R.id.overlay);

        PixelUi.boldText(findViewById(R.id.title));
        PixelUi.boldText(findViewById(R.id.windowTitle));
        applyWindowSprites();
        MenuUi.button(findViewById(R.id.btnBack), PixelUi.Tone.WHITE);
        MenuUi.button(findViewById(R.id.btnCreate), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnCode), PixelUi.Tone.WHITE);
        MenuUi.button(findViewById(R.id.btnJoin), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnCodeCancel), PixelUi.Tone.WHITE);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnCreate).setOnClickListener(v -> sendIfOnline(simple("create_room")));
        findViewById(R.id.btnCode).setOnClickListener(v -> showCodeRow(codeRow.getVisibility() != View.VISIBLE));
        findViewById(R.id.btnCodeCancel).setOnClickListener(v -> showCodeRow(false));
        findViewById(R.id.btnJoin).setOnClickListener(v -> join(roomCode.getText().toString()));
        roomCode.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) join(roomCode.getText().toString());
            return false;
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (overlay.isShowing()) overlay.hide();
                else if (codeRow.getVisibility() == View.VISIBLE) showCodeRow(false);
                else finish();  // 모드 선택으로
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        openingRoom = false;
        notice.clear();
        conn.addListener(this);
        MenuUi.showConnection(connStatus, conn);
        if (conn.lastRoom() != null) {
            openRoom();  // 재접속했더니 이미 방에 있는 경우
            return;
        }
        handler.removeCallbacks(autoRefresh);
        handler.post(autoRefresh);
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        handler.removeCallbacks(autoRefresh);
        notice.destroy();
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
            case "welcome":
                conn.send(simple("list_rooms"));
                break;
            case "room":
                openRoom();
                break;
            case "room_list":
                try {
                    renderRooms(Protocol.roomList(msg));
                } catch (JSONException e) {
                    say("방 목록을 읽지 못했습니다");
                }
                break;
            case "error":
                say(msg.optString("message"));
                break;
            default:
                break;
        }
    }

    /** 공개방 창을 픽셀 팩 스프라이트로 (본문 PanelLarge + 제목 표시줄 GridPanel). 팩이 없으면 기본 청회색 그림 그대로. */
    private void applyWindowSprites() {
        View panel = findViewById(R.id.mainPanel);
        if (!PixelUi.apply(panel, PixelUi.window(getResources()))) return;
        int border = PixelUi.windowBorder(getResources());
        panel.setPadding(border, border, border, border);
        PixelUi.apply(findViewById(R.id.titleBar), PixelUi.windowTitle(getResources()));
        findViewById(R.id.titleDivider).setVisibility(View.GONE);
    }

    // ---- 동작 ----

    private void showCodeRow(boolean show) {
        codeRow.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            roomCode.setText("");
            roomCode.requestFocus();
        }
    }

    /** 코드 입장 (공개방 목록의 [입장]도 같은 경로). 플레이어 / 관전자 중 고른다. */
    private void join(String code) {
        code = code.trim().toUpperCase();
        if (code.length() != 6) {
            say("방 코드는 6자리입니다");
            return;
        }
        final String room = code;
        overlay.show(GameOverlay.Banner.NONE, null, "입장 방식", "방 " + room, true,
                new GameOverlay.Choice("플레이어로 입장", PixelUi.Tone.BLUE, () -> sendJoin(room, "player")),
                new GameOverlay.Choice("관전자로 입장", PixelUi.Tone.WHITE, () -> sendJoin(room, "spectator")),
                new GameOverlay.Choice("취소", PixelUi.Tone.WHITE, null));
    }

    private void sendJoin(String code, String role) {
        try {
            sendIfOnline(simple("join_room").put("code", code).put("role", role));
        } catch (JSONException ignored) {
            // 문자열 값만 넣으므로 실패하지 않는다.
        }
    }

    private void openRoom() {
        if (openingRoom) return;
        openingRoom = true;
        showCodeRow(false);
        startActivity(new Intent(this, RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void sendIfOnline(JSONObject msg) {
        if (msg == null) return;
        if (!conn.send(msg)) say("서버에 접속되어 있지 않습니다");
    }

    private JSONObject simple(String type) {
        try {
            return Protocol.simple(type);
        } catch (JSONException e) {
            return null;
        }
    }

    private void say(String text) {
        notice.show(text, NoticeBanner.SHORT_MS);
    }

    // ---- 공개방 목록 ----

    /** 공개방을 넓은 줄로: 방 이름 / 방장 · 인원, 오른쪽 [입장]. 줄 아무 곳이나 눌러도 입장. */
    private void renderRooms(List<RoomInfo.Summary> rooms) {
        roomList.removeAllViews();
        if (rooms.isEmpty()) {
            roomList.setGravity(Gravity.CENTER);
            TextView empty = text("열려 있는 공개방이 없습니다. [방 생성]으로 새 방을 만드세요", 13, 0xFFB0BEC5);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(16), dp(16), dp(16));
            roomList.addView(empty);
            return;
        }
        roomList.setGravity(Gravity.TOP);
        for (RoomInfo.Summary r : rooms) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(8), dp(10), dp(8));
            if (!PixelUi.apply(row, PixelUi.seat(getResources(), PixelUi.SeatTone.NORMAL))) row.setBackgroundColor(0xE61E2A33);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(r.name, 15, 0xFFECEFF1);
            PixelUi.boldText(name);
            info.addView(name);
            info.addView(text("방장 " + r.hostNickname, 12, 0xFFB0BEC5));
            row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView count = text(r.players + " / " + r.maxPlayers, 15, r.players >= r.maxPlayers ? 0xFFFF5252 : 0xFF69F0AE);
            PixelUi.boldText(count);
            count.setPadding(0, 0, dp(14), 0);
            row.addView(count);

            Button enter = new Button(this);
            enter.setText("입장");
            enter.setAllCaps(false);
            enter.setTextColor(0xFFFFFFFF);
            enter.setStateListAnimator(null);
            PixelUi.boldText(enter);
            MenuUi.button(enter, PixelUi.Tone.BLUE);
            String code = r.code;
            enter.setOnClickListener(v -> join(code));
            row.setOnClickListener(v -> join(code));
            row.addView(enter);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            roomList.addView(row, lp);
        }
    }

    private TextView text(String s, float sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        return tv;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
