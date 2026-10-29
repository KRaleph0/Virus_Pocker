package com.viruspoker.menu;

import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * 시작 화면: 계정 표시, 닉네임 변경, 방 만들기, 코드로 입장, 공개방 목록, 혼자 연습(봇).
 * 계정 선택(구글 로그인 / 게스트)은 타이틀 화면(TitleActivity)에서 하고, 뒤로 가면 타이틀로 돌아간다.
 * 방에 들어가면(서버의 room 메시지) 대기실 화면으로 넘어간다.
 */
public class MainActivity extends AppCompatActivity implements ServerConnection.Listener {
    private ServerConnection conn;
    private EditText nickname;
    private EditText roomCode;
    private TextView connStatus;
    private TextView accountInfo;
    private Button btnNickname;
    private TextView message;
    private LinearLayout roomList;
    private boolean openingRoom;  // room 메시지가 연달아 와도 대기실은 한 번만 연다

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        nickname = findViewById(R.id.nickname);
        roomCode = findViewById(R.id.roomCode);
        connStatus = findViewById(R.id.connStatus);
        message = findViewById(R.id.message);
        roomList = findViewById(R.id.roomList);
        accountInfo = findViewById(R.id.accountInfo);
        btnNickname = findViewById(R.id.btnNickname);

        MenuUi.banner(findViewById(R.id.title));
        MenuUi.panel(findViewById(R.id.leftPanel), PixelUi.PanelTone.BLUE);
        MenuUi.panel(findViewById(R.id.rightPanel), PixelUi.PanelTone.BLACK);
        MenuUi.button(btnNickname, PixelUi.Tone.WHITE);
        MenuUi.button(findViewById(R.id.btnJoin), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnCreate), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnPractice), PixelUi.Tone.PURPLE);
        MenuUi.button(findViewById(R.id.btnRefresh), PixelUi.Tone.WHITE);

        nickname.setText(conn.nickname());
        findViewById(R.id.btnNickname).setOnClickListener(v -> saveNicknameAndConnect());
        nickname.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) saveNicknameAndConnect();
            return false;
        });
        findViewById(R.id.btnJoin).setOnClickListener(v -> join(roomCode.getText().toString()));
        roomCode.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) join(roomCode.getText().toString());
            return false;
        });
        findViewById(R.id.btnCreate).setOnClickListener(v -> sendIfOnline(simple("create_room")));
        findViewById(R.id.btnRefresh).setOnClickListener(v -> refresh());
        findViewById(R.id.btnPractice).setOnClickListener(v ->
                startActivity(new Intent(this, GameActivity.class)));

        if (getIntent().getBooleanExtra(TitleActivity.EXTRA_NEW_ACCOUNT, false)) {
            say("구글 계정을 만들었습니다. 닉네임을 바꾸려면 입력하고 '변경'을 누르세요");
            conn.connect();
        } else if (conn.nickname().isEmpty()) {
            say("닉네임을 정하고 접속을 눌러 주세요");
        } else {
            conn.connect();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        openingRoom = false;
        conn.addListener(this);
        MenuUi.showConnection(connStatus, conn);
        renderAccount();
        if (conn.lastRoom() != null) {
            openRoom();  // 재접속했더니 이미 방에 있는 경우
        } else if (conn.state() == ServerConnection.State.CONNECTED) {
            refresh();
        }
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        super.onStop();
    }

    // ---- 서버 메시지 ----

    @Override
    public void onConnectionState(ServerConnection.State state) {
        MenuUi.showConnection(connStatus, conn);
        renderAccount();
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        switch (type) {
            case "welcome":
                nickname.setText(msg.optString("nickname"));
                renderAccount();
                if (msg.optBoolean("account_expired")) {
                    say("로그인이 만료되어 게스트로 접속했습니다");
                } else {
                    say(msg.optString("nickname") + "님, 환영합니다");
                }
                refresh();
                break;
            case "profile":
                renderAccount();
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

    // ---- 계정 ----

    /** 계정 줄: 게스트 / 구글 계정 + 전적. 닉네임 버튼은 접속 전 "접속", 후 "변경". */
    private void renderAccount() {
        boolean connected = conn.state() == ServerConnection.State.CONNECTED;
        btnNickname.setText(connected ? "변경" : "접속");
        JSONObject a = conn.account();
        if (conn.isLoggedIn()) {
            String stats = a == null || a.optBoolean("guest", true) ? ""
                    : " · " + a.optInt("games") + "판 " + a.optInt("losses") + "패";
            accountInfo.setText("Google 계정" + stats);
            accountInfo.setTextColor(0xFF69F0AE);
        } else {
            accountInfo.setText("게스트 (전적 저장 안 됨) · 로그인은 타이틀 화면에서");
            accountInfo.setTextColor(0xFFB0BEC5);
        }
    }

    // ---- 동작 ----

    private void saveNicknameAndConnect() {
        String nick = nickname.getText().toString().trim();
        if (nick.isEmpty()) {
            say("닉네임을 입력해 주세요");
            return;
        }
        conn.setNickname(nick);
        if (conn.state() == ServerConnection.State.DISCONNECTED) {
            conn.connect();
            say("접속하는 중…");
        } else {
            say("닉네임을 바꿨습니다");
        }
    }

    private void join(String code) {
        code = code.trim().toUpperCase();
        if (code.length() != 6) {
            say("방 코드는 6자리입니다");
            return;
        }
        final String room = code;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("입장 방식")
                .setItems(new String[]{"플레이어로 입장", "관전자로 입장"}, (dialog, which) -> {
                    try {
                        sendIfOnline(simple("join_room").put("code", room)
                                .put("role", which == 1 ? "spectator" : "player"));
                    } catch (JSONException ignored) {
                        // 문자열 값만 넣으므로 실패하지 않는다.
                    }
                }).setNegativeButton("취소", null).show();
    }

    private void refresh() {
        sendIfOnline(simple("list_rooms"));
    }

    private void openRoom() {
        if (openingRoom) return;
        openingRoom = true;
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
        message.setText(text);
    }

    // ---- 공개방 목록 ----

    private void renderRooms(List<RoomInfo.Summary> rooms) {
        roomList.removeAllViews();
        if (rooms.isEmpty()) {
            TextView empty = text("열려 있는 공개방이 없습니다", 13, 0xFFB0BEC5);
            empty.setPadding(0, dp(12), 0, 0);
            roomList.addView(empty);
            return;
        }
        for (RoomInfo.Summary r : rooms) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(6), dp(4), dp(6));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(r.name, 15, 0xFFECEFF1);
            PixelUi.boldText(name);
            info.addView(name);
            info.addView(text("방장 " + r.hostNickname + " · " + r.players + "/" + r.maxPlayers + "명", 12, 0xFFB0BEC5));
            row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Button enter = new Button(this);
            enter.setText("입장");
            enter.setAllCaps(false);
            enter.setTextColor(0xFFFFFFFF);
            enter.setStateListAnimator(null);
            PixelUi.boldText(enter);
            MenuUi.button(enter, PixelUi.Tone.BLUE);
            String code = r.code;
            enter.setOnClickListener(v -> join(code));
            row.addView(enter);
            roomList.addView(row);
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
