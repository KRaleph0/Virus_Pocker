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
import com.viruspoker.ai.codex.AiCodexActivity;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * 로비(시작 화면).
 * - 위: 게임 이름·연결 상태, 프로필 칩(닉네임·계정·전적 — 누르면 프로필 화면), 설정(톱니 — AI 연결 설정 등).
 * - 본문: 방 생성(온라인 방 / 혼자 연습) / 방 코드로 입장, 공개방 목록 (화면이 보이는 동안 5초마다 자동 갱신).
 * 계정 선택(구글 로그인 / 게스트)은 타이틀 화면에서 하고, 뒤로 가면 타이틀로 돌아간다.
 * 방에 들어가면(서버의 room 메시지) 대기실 화면으로 넘어간다.
 */
public class MainActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final long REFRESH_MS = 5000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ServerConnection conn;
    private EditText roomCode;
    private View codeRow;
    private TextView connStatus;
    private TextView avatar;
    private TextView profileName;
    private TextView profileSub;
    private TextView message;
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
        setContentView(R.layout.activity_main);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        roomCode = findViewById(R.id.roomCode);
        codeRow = findViewById(R.id.codeRow);
        connStatus = findViewById(R.id.connStatus);
        avatar = findViewById(R.id.avatar);
        profileName = findViewById(R.id.profileName);
        profileSub = findViewById(R.id.profileSub);
        message = findViewById(R.id.message);
        roomList = findViewById(R.id.roomList);
        overlay = findViewById(R.id.overlay);

        PixelUi.boldText(findViewById(R.id.title));
        PixelUi.boldText(profileName);
        PixelUi.boldText(avatar);
        PixelUi.boldText(findViewById(R.id.windowTitle));
        applyWindowSprites();
        PixelUi.apply(findViewById(R.id.profileChip), PixelUi.seat(getResources(), PixelUi.SeatTone.NORMAL));
        MenuUi.button(findViewById(R.id.btnCreate), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnCode), PixelUi.Tone.WHITE);
        MenuUi.button(findViewById(R.id.btnJoin), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnCodeCancel), PixelUi.Tone.WHITE);

        findViewById(R.id.profileChip).setOnClickListener(v -> startActivity(new Intent(this, ProfileActivity.class)));
        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettings());
        findViewById(R.id.btnCreate).setOnClickListener(v -> showCreate());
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
                else finish();  // 타이틀로
            }
        });

        if (getIntent().getBooleanExtra(TitleActivity.EXTRA_NEW_ACCOUNT, false)) {
            say("구글 계정을 만들었습니다. 오른쪽 위 프로필에서 닉네임을 바꿀 수 있습니다");
        }
        conn.connect();
    }

    @Override
    protected void onStart() {
        super.onStart();
        openingRoom = false;
        conn.addListener(this);
        MenuUi.showConnection(connStatus, conn);
        renderProfile();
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
        super.onStop();
    }

    // ---- 서버 메시지 ----

    @Override
    public void onConnectionState(ServerConnection.State state) {
        MenuUi.showConnection(connStatus, conn);
        renderProfile();
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        switch (type) {
            case "welcome":
                renderProfile();
                if (msg.optBoolean("account_expired")) say("로그인이 만료되어 게스트로 접속했습니다");
                conn.send(simple("list_rooms"));
                break;
            case "profile":
                renderProfile();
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

    // ---- 프로필 칩 ----

    /** 위 오른쪽 프로필 칩: 이니셜 아바타, 닉네임, "Google · N판 M패" / "게스트". */
    private void renderProfile() {
        String nick = conn.nickname();
        JSONObject a = conn.account();
        if (a != null) nick = a.optString("nickname", nick);
        profileName.setText(nick);
        MenuUi.avatar(avatar, nick, conn.isLoggedIn());
        if (conn.isLoggedIn()) {
            String stats = a == null || a.optBoolean("guest", true) ? ""
                    : " · " + a.optInt("games") + "판 " + a.optInt("losses") + "패";
            profileSub.setText("Google" + stats);
            profileSub.setTextColor(0xFF69F0AE);
        } else {
            profileSub.setText("게스트 · 전적 저장 안 됨");
            profileSub.setTextColor(0xFFB0BEC5);
        }
    }

    // ---- 동작 ----

    /** 설정(톱니): 지금은 AI 연결 설정. 소리·진동 등은 여기에 더한다. */
    private void showSettings() {
        overlay.show(GameOverlay.Banner.NONE, null, "설정", "소리·진동 설정은 준비 중입니다", true,
                new GameOverlay.Choice("AI 연결 설정", PixelUi.Tone.BLUE,
                        () -> startActivity(new Intent(this, AiSettingsActivity.class))),
                new GameOverlay.Choice("도감", PixelUi.Tone.PURPLE,
                        () -> startActivity(new Intent(this, AiCodexActivity.class))),
                new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
    }

    /** 방 생성: 온라인 방(대기실로) / 혼자 연습(봇과 바로 한 판). */
    private void showCreate() {
        overlay.show(GameOverlay.Banner.NONE, null, "방 생성", "친구와 할 방을 열거나, 봇과 혼자 연습합니다", true,
                new GameOverlay.Choice("온라인 방 만들기", PixelUi.Tone.BLUE, () -> sendIfOnline(simple("create_room"))),
                new GameOverlay.Choice("혼자 연습 (봇)", PixelUi.Tone.PURPLE,
                        () -> startActivity(new Intent(this, GameActivity.class))),
                new GameOverlay.Choice("취소", PixelUi.Tone.WHITE, null));
    }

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
        message.setText(text);
    }

    // ---- 공개방 목록 ----

    /** 공개방을 넓은 줄로: 방 이름 / 방장 · 인원, 오른쪽 [입장]. 줄 아무 곳이나 눌러도 입장. */
    private void renderRooms(List<RoomInfo.Summary> rooms) {
        roomList.removeAllViews();
        if (rooms.isEmpty()) {
            TextView empty = text("열려 있는 공개방이 없습니다. [방 생성]으로 새 방을 열어 보세요", 13, 0xFFB0BEC5);
            empty.setPadding(dp(4), dp(14), 0, 0);
            roomList.addView(empty);
            return;
        }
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
