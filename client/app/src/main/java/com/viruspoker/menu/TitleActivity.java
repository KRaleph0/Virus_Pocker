package com.viruspoker.menu;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.viruspoker.BuildConfig;
import com.viruspoker.R;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelFrame;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.Card;
import com.viruspoker.model.Virus;
import com.viruspoker.net.ServerConnection;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 타이틀(앱 첫 화면). 계정을 고르고 시작 화면(MainActivity)으로 넘어간다.
 * - 로그인 전: [Google 로그인] / [게스트로 시작](닉네임 입력)
 * - 로그인 후(로그인 유지 토큰이 있음): 자동으로 접속해 프로필을 보여 주고 "TOUCH TO START" — 화면 아무 곳이나 누르면 시작.
 *   로그아웃은 왼쪽 아래 작은 글자
 * 시작 화면에서 뒤로 가면 이 화면으로 돌아온다.
 */
public class TitleActivity extends AppCompatActivity implements ServerConnection.Listener {
    /** 시작 화면에 넘기는 값: 방금 구글 계정을 새로 만듦 (닉네임 확인 안내). */
    public static final String EXTRA_NEW_ACCOUNT = "new_account";

    private ServerConnection conn;
    private TextView accountStatus;
    private TextView message;
    private NoticeBanner notice;
    private View buttonRow;
    private View guestRow;
    private View btnGoogle;
    private Button btnGuest;
    private TextView tapToStart;
    private View btnLogout;
    private ObjectAnimator blink;
    /** 화면이 보이는 중 (onStart~onStop) — 깜빡임 애니메이션은 이때만 돈다. */
    private boolean visible;
    private EditText nickname;
    private final List<ObjectAnimator> floating = new ArrayList<>();
    /** 구글 로그인 결과(welcome)를 기다리는 중 — 오면 시작 화면으로 넘어간다. */
    private boolean waitingLogin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_title);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        accountStatus = findViewById(R.id.accountStatus);
        message = findViewById(R.id.message);
        notice = new NoticeBanner(message);
        buttonRow = findViewById(R.id.buttonRow);
        guestRow = findViewById(R.id.guestRow);
        btnGoogle = findViewById(R.id.btnGoogle);
        btnGuest = findViewById(R.id.btnGuest);
        tapToStart = findViewById(R.id.tapToStart);
        btnLogout = findViewById(R.id.btnLogout);
        nickname = findViewById(R.id.nickname);
        ((TextView) findViewById(R.id.version)).setText("v" + BuildConfig.VERSION_NAME);

        MenuUi.banner(findViewById(R.id.logo));
        PixelUi.boldText(findViewById(R.id.logo));
        MenuUi.button(btnGuest, PixelUi.Tone.WHITE);
        PixelUi.boldText(tapToStart);
        MenuUi.button(findViewById(R.id.btnGuestStart), PixelUi.Tone.BLUE);
        MenuUi.button(findViewById(R.id.btnGuestBack), PixelUi.Tone.WHITE);

        PixelUi.boldText(findViewById(R.id.btnGoogleText));
        usePixelGoogleIcon();
        btnGoogle.setOnClickListener(v -> googleLogin());
        btnGuest.setOnClickListener(v -> showGuest(true));
        btnLogout.setOnClickListener(v -> logout());
        // 로그인돼 있으면 화면 아무 곳이나 눌러 시작 (버튼·입력칸은 각자 터치를 먼저 받는다)
        findViewById(R.id.safeArea).setOnClickListener(v -> {
            if (conn.isLoggedIn() && !waitingLogin) start(false);
        });
        blink = ObjectAnimator.ofFloat(tapToStart, View.ALPHA, 1f, 0.15f);
        blink.setDuration(700);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.setEvaluator(steps(3));  // 레트로 깜빡임: 3단계로 끊어 그 순간에만 다시 그린다
        findViewById(R.id.btnGuestStart).setOnClickListener(v -> startAsGuest());
        findViewById(R.id.btnGuestBack).setOnClickListener(v -> showGuest(false));
        nickname.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) startAsGuest();
            return false;
        });
        buildCardFan();
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        notice.clearTransient();
        conn.addListener(this);
        if (conn.isLoggedIn()) conn.connect();  // 자동 로그인 — 프로필(전적)을 받아 보여 준다
        for (ObjectAnimator a : floating) a.start();
        render();
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        visible = false;
        notice.destroy();
        for (ObjectAnimator a : floating) a.cancel();
        blink.cancel();
        super.onStop();
    }

    // ---- 서버 메시지 ----

    @Override
    public void onConnectionState(ServerConnection.State state) {
        render();
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        switch (type) {
            case "welcome":
                render();
                if (waitingLogin) {
                    waitingLogin = false;
                    start(msg.optBoolean("new_account"));
                } else if (msg.optBoolean("account_expired")) {
                    say("로그인이 만료되었습니다. 다시 로그인하세요");
                }
                break;
            case "profile":
                render();
                break;
            case "error":
                if ("hello".equals(msg.optString("request"))) {
                    waitingLogin = false;
                    say(msg.optString("message"));
                    render();
                }
                break;
            default:
                break;
        }
    }

    // ---- 그리기 ----

    private void render() {
        boolean loggedIn = conn.isLoggedIn();
        JSONObject a = conn.account();
        if (loggedIn) {
            String name = a != null ? a.optString("nickname", conn.nickname()) : conn.nickname();
            String stats = a != null && !a.optBoolean("guest", true)
                    ? " · " + a.optInt("games") + "판 " + a.optInt("losses") + "패" : "";
            accountStatus.setText(name + " · Google 계정" + stats);
            accountStatus.setTextColor(0xFF69F0AE);
            buttonRow.setVisibility(View.GONE);
            guestRow.setVisibility(View.GONE);
            tapToStart.setVisibility(View.VISIBLE);
            btnLogout.setVisibility(View.VISIBLE);
            if (!blink.isStarted() && visible) blink.start();
        } else {
            accountStatus.setText("Google 계정으로 로그인하면 닉네임과 전적이 저장됩니다");
            accountStatus.setTextColor(0xFFB0BEC5);
            if (guestRow.getVisibility() != View.VISIBLE) buttonRow.setVisibility(View.VISIBLE);
            tapToStart.setVisibility(View.GONE);
            btnLogout.setVisibility(View.GONE);
            blink.cancel();
        }
        btnGoogle.setEnabled(!waitingLogin);
        btnGoogle.setAlpha(waitingLogin ? 0.6f : 1f);
        btnGuest.setEnabled(!waitingLogin);
    }

    private void showGuest(boolean show) {
        buttonRow.setVisibility(show ? View.GONE : View.VISIBLE);
        guestRow.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            nickname.setText(conn.nickname());
            nickname.requestFocus();
            notice.showPersistent("게스트는 전적이 저장되지 않습니다");
        } else {
            notice.clear();
        }
    }

    /**
     * 앱 아이콘 팩(git 제외, appicon-assets.txt)의 24x24 픽셀 G 로고가 있으면 버튼 아이콘으로 쓴다.
     * 정수 배율·보간 없이 키워 픽셀이 뭉개지지 않게 한다. 팩이 없는 빌드는 1x1 빈 그림이라 벡터 G를 그대로 둔다.
     */
    private void usePixelGoogleIcon() {
        Drawable d = ContextCompat.getDrawable(this, R.drawable.appicon_google);
        if (!(d instanceof BitmapDrawable) || d.getIntrinsicWidth() <= 1) return;
        ((BitmapDrawable) d).setFilterBitmap(false);
        ImageView icon = findViewById(R.id.googleIcon);
        icon.setImageDrawable(d);
        int size = 24 * Math.max(1, PixelFrame.scaleFor(getResources()) - 1);  // 24px × 정수배 (버튼 높이에 맞게 한 단계 작게)
        icon.getLayoutParams().width = size;
        icon.getLayoutParams().height = size;
        icon.requestLayout();
    }

    /** 바이러스 카드 다섯 장을 부채꼴로 펼치고 천천히 흔들리게 한다. */
    private void buildCardFan() {
        FrameLayout fan = findViewById(R.id.cardFan);
        Virus[] picks = {Virus.ILOVEYOU, Virus.MEMZ, Virus.WANNACRY, Virus.BONZI_BUDDY, Virus.NO_ESCAPE};
        int w = dp(58);
        int h = dp(82);
        for (int i = 0; i < picks.length; i++) {
            float k = i - (picks.length - 1) / 2f;
            CardView card = new CardView(this);
            card.showFront(new Card(-1, picks[i]));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
            lp.gravity = android.view.Gravity.CENTER_HORIZONTAL | android.view.Gravity.BOTTOM;
            fan.addView(card, lp);
            card.setPivotX(w / 2f);
            card.setPivotY(h * 1.6f);  // 아래쪽 한 점을 축으로 부채꼴
            card.setRotation(k * 12f);
            card.setTranslationX(k * dp(36));
            card.setTranslationY(Math.abs(k) * dp(6));
            ObjectAnimator bob = ObjectAnimator.ofFloat(card, View.TRANSLATION_Y,
                    Math.abs(k) * dp(6), Math.abs(k) * dp(6) - dp(5));
            bob.setDuration(1400 + i * 170L);
            bob.setRepeatMode(ValueAnimator.REVERSE);
            bob.setRepeatCount(ValueAnimator.INFINITE);
            bob.setInterpolator(new AccelerateDecelerateInterpolator());
            bob.setEvaluator(steps(3));  // 도트처럼 3칸씩 끊어 움직여, 타이틀에 머무는 동안 60fps로 그리지 않게
            bob.setStartDelay(i * 120L);
            floating.add(bob);
        }
    }

    /**
     * 애니메이션 값을 n단계로 끊는다. View 속성은 같은 값이면 다시 그리지 않으므로,
     * 단계가 바뀔 때만 화면을 그리게 된다 (가만히 있는 타이틀에서 계속 그리던 것을 줄임).
     */
    private static android.animation.TypeEvaluator<Float> steps(int n) {
        return (t, from, to) -> from + (to - from) * (Math.round(t * (n - 1)) / (float) (n - 1));
    }

    // ---- 동작 ----

    private void googleLogin() {
        GoogleLogin.signIn(this, idToken -> {
            String nick = conn.nickname();
            waitingLogin = true;
            conn.loginWithGoogle(idToken, nick.isEmpty() ? "플레이어" : nick);
            notice.showPersistent("구글 계정을 확인하는 중…");
            render();
        }, error -> {
            if (error != null) say(error);
        });
    }

    private void logout() {
        conn.logout();
        GoogleLogin.clear(this);
        say("로그아웃했습니다");
        render();
    }

    private void startAsGuest() {
        String nick = nickname.getText().toString().trim();
        if (nick.isEmpty()) {
            say("닉네임을 입력하세요");
            return;
        }
        conn.setNickname(nick);
        start(false);
    }

    /** 시작 화면으로. 연결은 시작 화면에서도 유지된다 (같은 ServerConnection). */
    private void start(boolean newAccount) {
        conn.connect();
        notice.clear();
        showGuest(false);
        startActivity(new Intent(this, MainActivity.class).putExtra(EXTRA_NEW_ACCOUNT, newAccount));
    }

    private void say(String text) {
        if (text == null || text.isEmpty()) {
            notice.clear();
            return;
        }
        notice.show(text, NoticeBanner.DEFAULT_MS, () -> {
            if (guestRow.getVisibility() == View.VISIBLE) {
                notice.showPersistent("게스트는 전적이 저장되지 않습니다");
            }
        });
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
