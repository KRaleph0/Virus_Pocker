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
import com.viruspoker.game.EventText;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 프로필: 아바타·닉네임·계정 종류, 닉네임 변경, 전적(판 수·패배·패배율·사유별).
 * 구글 계정이면 [로그아웃], 게스트면 [Google 로그인](타이틀로 돌아가 로그인). 둘 다 타이틀 화면으로 간다.
 */
public class ProfileActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final String[] LOSS_REASONS = {"SAME_VIRUS", "HIGHLANDER", "NO_CARDS"};

    private ServerConnection conn;
    private TextView avatar;
    private TextView name;
    private TextView accountType;
    private Button btnAccount;
    private EditText nickname;
    private LinearLayout statsRow;
    private TextView statsDetail;
    private TextView message;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);
        MenuUi.fullscreen(this);
        conn = ServerConnection.get(this);

        avatar = findViewById(R.id.avatar);
        name = findViewById(R.id.name);
        accountType = findViewById(R.id.accountType);
        btnAccount = findViewById(R.id.btnAccount);
        nickname = findViewById(R.id.nickname);
        statsRow = findViewById(R.id.statsRow);
        statsDetail = findViewById(R.id.statsDetail);
        message = findViewById(R.id.message);

        PixelUi.boldText(findViewById(R.id.title));
        PixelUi.boldText(name);
        PixelUi.boldText(avatar);
        MenuUi.panel(findViewById(R.id.panel), PixelUi.PanelTone.BLUE);
        MenuUi.button(findViewById(R.id.btnNickname), PixelUi.Tone.BLUE);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnNickname).setOnClickListener(v -> saveNickname());
        nickname.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) saveNickname();
            return false;
        });
        btnAccount.setOnClickListener(v -> onAccountButton());
        nickname.setText(conn.nickname());
    }

    @Override
    protected void onStart() {
        super.onStart();
        conn.addListener(this);
        render();
        try {
            conn.send(Protocol.simple("get_profile"));  // 최신 전적
        } catch (JSONException ignored) {
            // 고정된 type만 넣으므로 실패하지 않는다
        }
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        super.onStop();
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        switch (type) {
            case "welcome":
            case "profile":
                render();
                break;
            case "error":
                message.setText(msg.optString("message"));
                break;
            default:
                break;
        }
    }

    // ---- 그리기 ----

    private void render() {
        boolean google = conn.isLoggedIn();
        JSONObject a = conn.account();
        String nick = a != null ? a.optString("nickname", conn.nickname()) : conn.nickname();
        name.setText(nick);
        MenuUi.avatar(avatar, nick, google);
        if (google) {
            accountType.setText("Google 계정 · 닉네임과 전적이 저장됩니다");
            accountType.setTextColor(0xFF69F0AE);
            btnAccount.setText("로그아웃");
            MenuUi.button(btnAccount, PixelUi.Tone.RED);
        } else {
            accountType.setText("게스트 · 전적이 저장되지 않습니다");
            accountType.setTextColor(0xFFB0BEC5);
            btnAccount.setText("Google 로그인");
            MenuUi.button(btnAccount, PixelUi.Tone.BLUE);
        }
        renderStats(google && a != null && !a.optBoolean("guest", true) ? a : null, google);
    }

    /** 판 수 / 패배 / 패배율 칸과 사유별 패배. 게스트·아직 모름이면 안내만. */
    private void renderStats(JSONObject a, boolean google) {
        statsRow.removeAllViews();
        if (a == null) {
            statsDetail.setText(google ? "전적을 불러오는 중…" : "Google 계정으로 로그인하면 판 수와 패배 기록이 쌓입니다");
            return;
        }
        int games = a.optInt("games");
        int losses = a.optInt("losses");
        statsRow.addView(statBox("판 수", String.valueOf(games)));
        statsRow.addView(statBox("패배", String.valueOf(losses)));
        statsRow.addView(statBox("패배율", games == 0 ? "-" : Math.round(losses * 100f / games) + "%"));
        JSONObject reasons = a.optJSONObject("loss_reasons");
        StringBuilder sb = new StringBuilder("패배 사유  ");
        for (int i = 0; i < LOSS_REASONS.length; i++) {
            if (i > 0) sb.append("   ·   ");
            sb.append(EventText.lossReason(LOSS_REASONS[i])).append(' ')
                    .append(reasons == null ? 0 : reasons.optInt(LOSS_REASONS[i]));
        }
        statsDetail.setText(sb);
    }

    private LinearLayout statBox(String label, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, dp(8), 0, dp(8));
        if (!PixelUi.apply(box, PixelUi.seat(getResources(), PixelUi.SeatTone.NORMAL))) box.setBackgroundColor(0xE61E2A33);
        TextView v = text(value, 22, 0xFFFFD54F);
        PixelUi.boldText(v);
        box.addView(v);
        box.addView(text(label, 12, 0xFFB0BEC5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        box.setLayoutParams(lp);
        return box;
    }

    // ---- 동작 ----

    private void saveNickname() {
        String nick = nickname.getText().toString().trim();
        if (nick.isEmpty()) {
            message.setText("닉네임을 입력해 주세요");
            return;
        }
        if (conn.state() != ServerConnection.State.CONNECTED) {
            message.setText("서버에 접속되어 있지 않습니다");
            return;
        }
        conn.setNickname(nick);  // 서버가 welcome으로 확정 → render
        message.setText("닉네임을 바꿨습니다");
    }

    /** 로그아웃(구글) / 로그인하러 가기(게스트) — 둘 다 타이틀 화면으로. */
    private void onAccountButton() {
        if (conn.isLoggedIn()) {
            conn.logout();
            GoogleLogin.clear(this);
        }
        startActivity(new Intent(this, TitleActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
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
