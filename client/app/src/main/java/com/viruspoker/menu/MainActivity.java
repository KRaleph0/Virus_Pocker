package com.viruspoker.menu;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.ai.codex.AiCodexActivity;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.game.CardView;
import com.viruspoker.game.GameActivity;
import com.viruspoker.game.GameOverlay;
import com.viruspoker.game.SettingSlider;
import com.viruspoker.game.SettingToggle;
import com.viruspoker.game.Bgm;
import com.viruspoker.game.Sfx;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;

import org.json.JSONObject;

/**
 * 모드 선택(시작 화면).
 * - 위: 게임 이름·연결 상태, 프로필 칩(닉네임·계정·전적 — 누르면 프로필 화면), 설정(톱니).
 * - 본문: 왼쪽 게임하기 / 튜토리얼 / 카드 · NPC 도감 / AI 등록 · 연결 현황.
 * 계정 선택(구글 로그인 / 게스트)은 타이틀 화면에서 하고, 뒤로 가면 타이틀로 돌아간다.
 */
public class MainActivity extends AppCompatActivity implements ServerConnection.Listener {
    private ServerConnection conn;
    private TextView connStatus;
    private TextView avatar;
    private TextView profileName;
    private TextView profileSub;
    private TextView message;
    private NoticeBanner notice;
    private boolean keepNoticeOnNextStart;
    private GameOverlay overlay;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        MenuUi.fullscreen(this);
        Sfx.preload(this);  // 게임 진입 전 설정에서 효과음 슬라이더를 처음 조절해도 즉시 미리듣기가 재생되도록 선로딩
        conn = ServerConnection.get(this);

        connStatus = findViewById(R.id.connStatus);
        avatar = findViewById(R.id.avatar);
        profileName = findViewById(R.id.profileName);
        profileSub = findViewById(R.id.profileSub);
        message = findViewById(R.id.message);
        notice = new NoticeBanner(message);
        overlay = findViewById(R.id.overlay);

        PixelUi.boldText(findViewById(R.id.title));
        PixelUi.boldText(profileName);
        PixelUi.boldText(avatar);
        PixelUi.apply(findViewById(R.id.profileChip), PixelUi.seat(getResources(), PixelUi.SeatTone.NORMAL));

        menuItem(R.id.modePlay, v -> showPlayMenu());
        menuItem(R.id.modeTutorial, v -> startActivity(new Intent(this, GameActivity.class)
                .putExtra(GameActivity.EXTRA_TUTORIAL, true)));
        menuItem(R.id.modeCodex, v -> startActivity(new Intent(this, CardCodexActivity.class)));
        menuItem(R.id.modeAi, v -> showAiMenu());

        findViewById(R.id.profileChip).setOnClickListener(v -> startActivity(new Intent(this, ProfileActivity.class)));
        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettings());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (overlay.isShowing()) overlay.hide();
                else finish();  // 타이틀로
            }
        });

        if (getIntent().getBooleanExtra(TitleActivity.EXTRA_NEW_ACCOUNT, false)) {
            getIntent().removeExtra(TitleActivity.EXTRA_NEW_ACCOUNT);  // 화면 재생성(화면 크기 변경 등) 시 재등장 방지
            keepNoticeOnNextStart = true;
            say("구글 계정을 만들었습니다. 오른쪽 위 프로필에서 닉네임을 변경할 수 있습니다");
        }
        conn.connect();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (keepNoticeOnNextStart) keepNoticeOnNextStart = false;
        else notice.clear();  // 프로필·다른 화면을 다녀온 뒤 남은 일시 알림 정리
        conn.addListener(this);
        MenuUi.showConnection(connStatus, conn);
        renderProfile();
        if (conn.lastRoom() != null) openOnline();  // 재접속했더니 이미 방에 있는 경우
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        notice.destroy();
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
                break;
            case "profile":
                renderProfile();
                break;
            case "room":
                openOnline();
                break;
            case "error":
                say(msg.optString("message"));
                break;
            default:
                break;
        }
    }

    /** 방 안에 있으면 온라인 화면을 거쳐 대기실로 간다 (나오면 온라인 화면으로 돌아오도록). */
    private void openOnline() {
        startActivity(new Intent(this, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    /** 왼쪽 글자 메뉴 한 줄. */
    private void menuItem(int id, View.OnClickListener onClick) {
        TextView item = findViewById(id);
        PixelUi.boldText(item);
        item.setOnClickListener(onClick);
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

    /** 온라인과 혼자 하기의 공통 진입. 기존 화면별 흐름은 유지한다. */
    private void showPlayMenu() {
        overlay.show(GameOverlay.Theme.PLAY, GameOverlay.Banner.NONE, null, getString(R.string.main_menu_play),
                getString(R.string.main_menu_play_description), true,
                new GameOverlay.Choice(getString(R.string.main_menu_solo), PixelUi.Tone.PURPLE,
                        () -> startActivity(new Intent(this, SoloRoomActivity.class))),
                new GameOverlay.Choice(getString(R.string.main_menu_online), PixelUi.Tone.BLUE,
                        () -> startActivity(new Intent(this, OnlineActivity.class))),
                new GameOverlay.Choice(getString(R.string.ai_menu_close), PixelUi.Tone.WHITE, null));
    }

    /** 메인 AI 메뉴: 내 AI 지갑과 AI 연결 현황은 기존 연결·계정 상태를 공유한다. */
    private void showAiMenu() {
        overlay.show(GameOverlay.Theme.AI, GameOverlay.Banner.NONE, null, getString(R.string.ai_menu_title),
                getString(R.string.ai_menu_description), true,
                new GameOverlay.Choice(getString(R.string.ai_menu_wallet), PixelUi.Tone.GOLD,
                        () -> startActivity(new Intent(this, AiSettingsActivity.class))),
                new GameOverlay.Choice(getString(R.string.ai_menu_codex), PixelUi.Tone.TEAL,
                        () -> startActivity(new Intent(this, AiCodexActivity.class))),
                new GameOverlay.Choice(getString(R.string.ai_menu_close), PixelUi.Tone.WHITE, null));
    }

    /** 설정(톱니): 소리·진동 등 게임 환경 설정. */
    private void showSettings() {
        overlay.show(GameOverlay.Banner.NONE, null, "설정", "진동 설정은 준비 중입니다", true,
                new GameOverlay.Choice("화면 크기", PixelUi.Tone.BLUE, this::showUiScale),
                new GameOverlay.Choice("크레딧", PixelUi.Tone.BLUE,
                        () -> startActivity(new Intent(this, CreditsActivity.class))),
                new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        overlay.addRow(new SettingSlider(this, "배경음", Bgm.level(this), v -> Bgm.setLevel(this, v, Bgm.LOBBY)));
        SettingSlider sfxRow = new SettingSlider(this, "효과음", Sfx.level(this), v -> Sfx.setLevel(this, v));
        sfxRow.setOnRelease(() -> Sfx.preview(this));
        overlay.addRow(sfxRow);
        overlay.addRow(new SettingToggle(this, "카드 애니메이션", CardView.isAnimated(this),
                on -> CardView.setAnimated(this, on)));
    }

    /** 화면 크기 (작게 / 보통 / 크게): 고르면 바로 다시 그려 보여 준다. 지금 값은 ● 표시. */
    private void showUiScale() {
        UiScale.showOverlay(this, overlay, this::showSettings, null);
    }

    private void say(String text) {
        notice.show(text, NoticeBanner.LONG_MS);
    }
}
