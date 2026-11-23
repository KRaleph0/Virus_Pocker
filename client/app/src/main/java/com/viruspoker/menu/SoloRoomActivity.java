package com.viruspoker.menu;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 혼자 하기 대기실: 봇 자리를 더하고 빼고, 익스플로잇을 정한 뒤 시작한다.
 * 봇은 서버 없이 기기 안에서 도는 규칙 봇이다. [NPC와 대전]은 온라인이 필요하다고 알린 뒤 비공개 방을 만들어
 * 같은 모양의 대기실(RoomActivity 혼자 하기 표시)로 넘어가며, 거기서 NPC 참가자를 넣는다.
 */
public class SoloRoomActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final int MAX_PLAYERS = 6;
    private static final long CONNECT_TIMEOUT_MS = 8000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable connectTimeout = this::onConnectTimeout;
    private ServerConnection conn;
    private TextView loading;
    private boolean openingRoom;  // room 메시지가 연달아 와도 대기실은 한 번만 연다
    private LinearLayout seatRow;
    private Button btnExploits;
    private Button btnStart;
    private GameOverlay overlay;
    private TextView note;
    private TextView message;
    private NoticeBanner notice;
    private TextView connStatus;
    private int bots = 1;
    private boolean exploits = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_room);
        MenuUi.fullscreen(this);

        conn = ServerConnection.get(this);
        seatRow = findViewById(R.id.seatGrid);
        btnExploits = findViewById(R.id.btnExploits);
        btnStart = findViewById(R.id.btnStart);
        overlay = findViewById(R.id.overlay);
        note = findViewById(R.id.publicNote);
        ((LinearLayout) findViewById(R.id.infoRow)).setGravity(Gravity.CENTER);
        note.setGravity(Gravity.CENTER);
        message = findViewById(R.id.message);
        notice = new NoticeBanner(message);
        connStatus = findViewById(R.id.connStatus);

        // 화면은 온라인 대기실과 같은 레이아웃을 쓴다. 기기 안에서 도는 판이라 방 코드·공개 설정은 숨긴다.
        TextView roomName = findViewById(R.id.roomName);
        roomName.setText("혼자 하기");
        PixelUi.boldText(roomName);
        findViewById(R.id.roomCode).setVisibility(View.GONE);
        findViewById(R.id.btnPublic).setVisibility(View.GONE);
        off(R.id.btnRole, "관전자로 전환", PixelUi.Tone.WHITE);
        findViewById(R.id.spectatorButton).setVisibility(View.GONE);
        ((Button) findViewById(R.id.btnNpcSettings)).setText("NPC와 대전");
        Button btnCodex = findViewById(R.id.btnCodex);
        MenuUi.button(btnExploits, PixelUi.Tone.PURPLE);
        MenuUi.button(btnCodex, PixelUi.Tone.TEAL);
        MenuUi.button(btnStart, PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnNpcSettings), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnLeave), PixelUi.Tone.RED);

        findViewById(R.id.btnLeave).setOnClickListener(v -> finish());
        findViewById(R.id.btnNpcSettings).setOnClickListener(v -> confirmAiRoom());
        btnCodex.setOnClickListener(v -> startActivity(new Intent(this, CardCodexActivity.class)
                .putExtra(CardCodexActivity.EXTRA_FROM_ROOM, true)));
        btnExploits.setOnClickListener(v -> {
            exploits = !exploits;
            render();
        });
        btnStart.setOnClickListener(v -> startActivity(new Intent(this, GameActivity.class)
                .putExtra(GameActivity.EXTRA_SOLO_PLAYERS, bots + 1)
                .putExtra(GameActivity.EXTRA_SOLO_EXPLOITS, exploits)));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (loading != null && loading.getVisibility() == View.VISIBLE) return;  // 연결 중에는 기다린다
                if (overlay.isShowing()) overlay.hide();
                else finish();
            }
        });
        render();
    }

    @Override
    protected void onStart() {
        super.onStart();
        openingRoom = false;
        hideLoading();
        conn.addListener(this);
        MenuUi.showConnection(connStatus, conn);
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(connectTimeout);
        notice.destroy();
        conn.removeListener(this);
        super.onStop();
    }

    @Override
    public void onConnectionState(ServerConnection.State state) {
        MenuUi.showConnection(connStatus, conn);
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        if ("room".equals(type)) openRoom();
        else if ("error".equals(type)) {
            hideLoading();
            say(msg.optString("message"));
        }
    }

    /** NPC 참가자는 서버에서 돌아가므로 온라인이 필요하다고 먼저 알린다. */
    private void confirmAiRoom() {
        overlay.show(GameOverlay.Banner.NONE, null, "이 모드는 온라인이 필요합니다",
                "NPC 대전은 온라인 서버에서 진행합니다. 다른 사람은 들어올 수 없으며, 추가한 규칙 봇은 제외됩니다.", true,
                new GameOverlay.Choice("계속", PixelUi.Tone.BLUE, this::createAiRoom),
                new GameOverlay.Choice("취소", PixelUi.Tone.WHITE, null));
    }

    /** 비공개 방을 만든다 (서버 기본값이 비공개). */
    private void createAiRoom() {
        try {
            if (conn.send(Protocol.simple("create_room"))) showLoading();
            else say("NPC 대전은 서버 연결이 필요합니다");
        } catch (JSONException ignored) {
            // 문자열 값만 넣으므로 실패하지 않는다.
        }
    }

    /** 방이 만들어질 때까지 검은 연결 화면을 띄운다. 이어지는 화면 전환도 검은 화면을 거쳐 끊김 없이 넘어간다. */
    private void showLoading() {
        if (loading == null) {
            loading = text("서버에 연결하는 중…", 18, 0xFFFFFFFF);
            loading.setBackgroundColor(0xFF000000);
            loading.setClickable(true);
            addContentView(loading, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        loading.setVisibility(View.VISIBLE);
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
    }

    private void onConnectTimeout() {
        hideLoading();
        say("서버 응답이 없습니다. 잠시 후 다시 시도하세요");
    }

    private void hideLoading() {
        handler.removeCallbacks(connectTimeout);
        if (loading == null) return;
        loading.setVisibility(View.GONE);
    }

    private void openRoom() {
        if (openingRoom) return;
        openingRoom = true;
        startActivity(new Intent(this, RoomActivity.class).putExtra(RoomActivity.EXTRA_SOLO, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void off(int id, String label, PixelUi.Tone tone) {
        Button b = findViewById(id);
        b.setText(label);
        MenuUi.button(b, tone);
        b.setEnabled(false);
    }

    private void render() {
        btnExploits.setText(exploits ? "익스플로잇 켬" : "익스플로잇 끔");
        btnStart.setEnabled(bots > 0);
        note.setText("좌석 " + (bots + 1) + "/" + MAX_PLAYERS + " · 기기 내 규칙 봇 대전 · 봇을 누르면 제외됩니다");
        renderHint();

        seatRow.removeAllViews();
        seatRow.addView(MenuUi.seatCard(this, conn.nickname(), "나", "준비됨", 0xFF69F0AE, PixelUi.SeatTone.ACTIVE, 1f));
        for (int i = 1; i <= bots; i++) {
            LinearLayout card = MenuUi.seatCard(this, "봇 " + i, "규칙 봇", "눌러서 제외", 0xFF69F0AE, PixelUi.SeatTone.TARGET, 1f);
            card.setOnClickListener(v -> {
                bots--;
                render();
            });
            seatRow.addView(card);
        }
        for (int i = bots + 1; i < MAX_PLAYERS; i++) {
            LinearLayout card = MenuUi.seatCard(this, "+ 봇 추가", "빈 자리", "", 0xFF69F0AE, PixelUi.SeatTone.NORMAL, 0.7f);
            card.setOnClickListener(v -> {
                bots++;
                render();
            });
            seatRow.addView(card);
        }
        MenuUi.fitSeatRow(findViewById(R.id.seatScroll), seatRow);  // 6칸이 잘리지 않게
    }

    private void say(String text) {
        notice.show(text, NoticeBanner.SHORT_MS, this::renderHint);
    }

    private void renderHint() {
        if (notice.isTransientActive()) return;
        if (bots <= 0) notice.showPersistent("봇을 1명 이상 추가하면 시작할 수 있습니다");
        else notice.clear();
    }

    private TextView text(String s, float sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }
}
