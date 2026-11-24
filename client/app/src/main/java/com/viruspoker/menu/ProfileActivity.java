package com.viruspoker.menu;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.PixelUi;
import com.viruspoker.game.QuarantineChips;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * 프로필: 좌측(아바타·닉네임·계정·누적 전적) + 우측(OP.GG 다크모드 모티브 최근 5판 전적 카드).
 * 각 전적 카드를 탭하면 별도 픽셀 모달 상세 창({@link MatchDetailDialog})에서 참가자 전원 기록과
 * 최종 격리소 미니 바이러스 카드를 확인할 수 있다.
 */
public class ProfileActivity extends AppCompatActivity implements ServerConnection.Listener {
    private static final int WIN_STRIPE = 0xFF4FC3F7;
    private static final int WIN_BG = 0xEB132733;
    private static final int WIN_BG_PRESSED = 0xEB1A3646;
    private static final int WIN_BORDER = 0x664FC3F7;
    private static final int WIN_ACTION_BG = 0xD919384A;

    private static final int LOSS_STRIPE = 0xFFFF5252;
    private static final int LOSS_BG = 0xEB2E151B;
    private static final int LOSS_BG_PRESSED = 0xEB3F1C25;
    private static final int LOSS_BORDER = 0x66FF5252;
    private static final int LOSS_ACTION_BG = 0xD9461E27;

    private ServerConnection conn;
    private TextView avatar;
    private TextView name;
    private TextView accountType;
    private Button btnAccount;
    private EditText nickname;
    private LinearLayout statsRow;
    private TextView statsDetail;
    private TextView awardsSummary;
    private LinearLayout awardsGrid;
    private TextView historySummary;
    private LinearLayout historyList;
    private NoticeBanner notice;
    private MatchDetailDialog detailDialog;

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
        awardsSummary = findViewById(R.id.awardsSummary);
        awardsGrid = findViewById(R.id.awardsGrid);
        historySummary = findViewById(R.id.historySummary);
        historyList = findViewById(R.id.historyList);
        notice = new NoticeBanner(findViewById(R.id.message));
        detailDialog = new MatchDetailDialog(this, findViewById(R.id.detailOverlay));

        PixelUi.boldText(findViewById(R.id.title));
        PixelUi.boldText(findViewById(R.id.historyTitle));
        PixelUi.boldText(historySummary);
        PixelUi.boldText(awardsSummary);
        PixelUi.boldText(name);
        PixelUi.boldText(avatar);
        MenuUi.panel(findViewById(R.id.panel), PixelUi.PanelTone.BLUE);
        MenuUi.panel(findViewById(R.id.historyPanel), PixelUi.PanelTone.BLACK);
        MenuUi.button(findViewById(R.id.btnNickname), PixelUi.Tone.BLUE);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnNickname).setOnClickListener(v -> saveNickname());
        nickname.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) saveNickname();
            return false;
        });
        btnAccount.setOnClickListener(v -> onAccountButton());
        nickname.setText(conn.nickname());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (detailDialog.isShowing()) detailDialog.dismiss();
                else finish();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        conn.addListener(this);
        render();
        try {
            conn.send(Protocol.simple("get_profile"));  // 최신 누적 전적 + 최근 5판
        } catch (JSONException ignored) {
            // 고정된 type만 넣으므로 실패하지 않는다
        }
    }

    @Override
    protected void onStop() {
        conn.removeListener(this);
        notice.destroy();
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
                say(msg.optString("message"));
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
            accountType.setText("Google 계정 · 전적 저장됨");
            accountType.setTextColor(0xFF69F0AE);
            btnAccount.setText("로그아웃");
            MenuUi.button(btnAccount, PixelUi.Tone.RED);
        } else {
            accountType.setText("게스트 · 전적 미저장");
            accountType.setTextColor(0xFFB0BEC5);
            btnAccount.setText("로그인");
            MenuUi.button(btnAccount, PixelUi.Tone.BLUE);
        }
        JSONObject loggedAccount = (google && a != null && !a.optBoolean("guest", true)) ? a : null;
        renderStats(loggedAccount, google);
        renderAwards(loggedAccount, google);
        renderHistory(loggedAccount, google);
    }

    /** 좌측 누적 전적: 판 수 / 승률 / 패배 + 패배 사유 요약. */
    private void renderStats(JSONObject a, boolean google) {
        statsRow.removeAllViews();
        if (a == null) {
            statsDetail.setText(google ? "전적을 불러오는 중…" : "Google 계정으로 로그인하면 판 수와 최근 5판 전적이 쌓입니다");
            return;
        }
        int games = a.optInt("games");
        int losses = a.optInt("losses");
        int wins = Math.max(0, games - losses);
        String winRate = games == 0 ? "-" : Math.round(wins * 100f / games) + "%";
        statsRow.addView(statBox("판 수", String.valueOf(games), 0xFFFFD54F));
        statsRow.addView(statBox("승률", winRate, games == 0 ? 0xFFB0BEC5 : WIN_STRIPE));
        statsRow.addView(statBox("패배", String.valueOf(losses), losses > 0 ? 0xFFFF8A80 : 0xFFFFD54F));

        JSONObject reasons = a.optJSONObject("loss_reasons");
        int same4 = reasons == null ? 0 : reasons.optInt("SAME_VIRUS");
        int highlander = reasons == null ? 0 : reasons.optInt("HIGHLANDER");
        int noCards = reasons == null ? 0 : reasons.optInt("NO_CARDS");
        StringBuilder sb = new StringBuilder();
        if (games > 0) sb.append(wins).append("승 ").append(losses).append("패 · ");
        sb.append("4장 ").append(same4)
                .append(" · 8종 ").append(highlander)
                .append(" · 없음 ").append(noCards);
        statsDetail.setText(sb);
    }

    /** 좌측 하단 "수집한 칭호": 4종 대표 칭호의 획득 여부와 누적 횟수를 2×2 배지 카드로 표시한다. */
    private void renderAwards(JSONObject a, boolean google) {
        awardsGrid.removeAllViews();
        if (a == null) {
            awardsSummary.setText("");
            TextView empty = text(
                    google ? "칭호 기록을 불러오는 중…" : "로그인하면 대국에서 획득한 칭호가 누적됩니다",
                    10f, 0xFF78909C, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(8), dp(10), dp(8), dp(10));
            empty.setBackground(roundedBox(0x660D161E, 0x334FC3F7, dp(5), dp(1)));
            awardsGrid.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        List<MatchHistory.AwardCount> list = MatchHistory.parseAwards(a);
        int totalEarned = 0;
        int unlockedKinds = 0;
        for (MatchHistory.AwardCount aw : list) {
            totalEarned += aw.count;
            if (aw.count > 0) unlockedKinds++;
        }
        if (totalEarned > 0) {
            awardsSummary.setText(unlockedKinds + "/" + list.size() + "종 · 총 " + totalEarned + "회");
            awardsSummary.setTextColor(0xFFFFD54F);
        } else {
            awardsSummary.setText("0/" + list.size() + "종");
            awardsSummary.setTextColor(0xFF90A4AE);
        }

        for (int i = 0; i < list.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = dp(3);

            if (i + 1 < list.size()) {
                LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                leftLp.rightMargin = dp(4);
                row.addView(awardBadgeCell(list.get(i), false), leftLp);

                LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                row.addView(awardBadgeCell(list.get(i + 1), false), rightLp);
            } else {
                // 홀수 마지막 칭호(결정타)는 가로 전체 폭 대표 배지로 균형 있게 배치한다.
                row.addView(awardBadgeCell(list.get(i), true), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            awardsGrid.addView(row, rowLp);
        }
    }

    private LinearLayout awardBadgeCell(MatchHistory.AwardCount aw, boolean wide) {
        boolean earned = aw.count > 0;
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(5), dp(4), dp(5), dp(4));
        int bg = earned ? withAlpha(aw.color, 0x24) : 0x77101A22;
        int border = earned ? withAlpha(aw.color, 0xAA) : 0x33546E7A;
        cell.setBackground(roundedBox(bg, border, dp(5), dp(1)));

        String label = (earned ? "★ " : "☆ ") + aw.title;
        if (wide && "FINISHER".equals(aw.code)) {
            label += " · 마무리 일격";
        }
        TextView titleTv = text(label, 8.9f,
                earned ? 0xFFF5F8FA : 0xFF78909C, earned);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView countTv = text(earned ? "×" + aw.count : "0", 8.8f,
                earned ? aw.color : 0xFF546E7A, true);
        countTv.setPadding(dp(4), dp(1), dp(4), dp(1));
        if (earned) {
            countTv.setBackground(roundedBox(withAlpha(aw.color, 0x2E), withAlpha(aw.color, 0x99), dp(3), dp(1)));
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(3);
        cell.addView(countTv, clp);
        return cell;
    }

    private LinearLayout statBox(String label, String value, int valueColor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(2), dp(5), dp(2), dp(5));
        if (!PixelUi.apply(box, PixelUi.seat(getResources(), PixelUi.SeatTone.NORMAL))) {
            box.setBackgroundColor(0xE61E2A33);
        }
        TextView v = text(value, 16, valueColor, true);
        v.setGravity(Gravity.CENTER);
        box.addView(v);
        TextView l = text(label, 9.8f, 0xFFB0BEC5, false);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(1);
        box.addView(l, llp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        box.setLayoutParams(lp);
        return box;
    }

    // ---- 우측 최근 5판 전적 카드 ----

    private void renderHistory(JSONObject a, boolean google) {
        historyList.removeAllViews();
        if (a == null) {
            historySummary.setText("");
            String emptyText = google
                    ? "최근 전적을 불러오는 중…"
                    : "Google 계정으로 로그인하면\n최근 5판의 전적과 상세 기록이 저장됩니다";
            addEmptyHistoryNotice(emptyText);
            return;
        }
        List<MatchHistory.Record> records = MatchHistory.parseAccount(a);
        if (records.isEmpty()) {
            historySummary.setText("0전");
            historySummary.setTextColor(0xFF90A4AE);
            addEmptyHistoryNotice("아직 기록된 최근 경기가 없습니다.\n온라인 대국 또는 NPC 대전을 마치면\n최근 5판이 여기에 쌓입니다.");
            return;
        }

        int[] wl = MatchHistory.countWinLoss(records);
        SpannableStringBuilder sum = new SpannableStringBuilder();
        sum.append(records.size() + "전 ");
        int wStart = sum.length();
        sum.append(wl[0] + "승 ");
        sum.setSpan(new ForegroundColorSpan(WIN_STRIPE), wStart, sum.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int lStart = sum.length();
        sum.append(wl[1] + "패");
        sum.setSpan(new ForegroundColorSpan(0xFFFF6E6E), lStart, sum.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        historySummary.setTextColor(0xFFCFD8DC);
        historySummary.setText(sum);

        long nowSec = System.currentTimeMillis() / 1000L;
        for (int i = 0; i < records.size(); i++) {
            View card = buildMatchCard(records.get(i), nowSec);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(6);
            historyList.addView(card, lp);
        }
    }

    private void addEmptyHistoryNotice(String messageText) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(dp(14), dp(24), dp(14), dp(24));
        wrap.setBackground(roundedBox(0x660D161E, 0x334FC3F7, dp(6), dp(1)));
        TextView tv = text(messageText, 12, 0xFF90A4AE, false);
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(dp(3), 1f);
        wrap.addView(tv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        historyList.addView(wrap, lp);
    }

    /** OP.GG 다크모드 모티브 4구역 전적 요약 카드. 탭하면 경기 상세 창을 연다. */
    private View buildMatchCard(MatchHistory.Record record, long nowSec) {
        boolean won = record.won;
        int stripeColor = won ? WIN_STRIPE : LOSS_STRIPE;
        int accentText = won ? WIN_STRIPE : 0xFFFF6E6E;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(70));
        card.setClickable(true);
        card.setFocusable(true);
        card.setBackground(matchCardBg(won));
        card.setOnClickListener(v -> detailDialog.show(record));

        // 1. 좌측 승/패 액센트 스트라이프 (4dp)
        View stripe = new View(this);
        GradientDrawable stripeBg = new GradientDrawable();
        stripeBg.setColor(stripeColor);
        float r = dp(4);
        stripeBg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        stripe.setBackground(stripeBg);
        card.addView(stripe, new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. 좌측 메타 구역: 모드 · 경과시각 · 구분선 · 승리/패배 · 턴/소요시간
        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        metaCol.setGravity(Gravity.CENTER_VERTICAL);
        metaCol.setPadding(dp(7), dp(5), dp(5), dp(5));

        TextView modeTv = text(record.modeLabel(), 9.5f, accentText, true);
        modeTv.setMaxLines(1);
        modeTv.setEllipsize(TextUtils.TruncateAt.END);
        metaCol.addView(modeTv);

        String rel = MatchHistory.relativeTime(record.playedAtSec, nowSec);
        if (!rel.isEmpty()) {
            TextView relTv = text(rel, 9f, 0xFF90A4AE, false);
            relTv.setMaxLines(1);
            LinearLayout.LayoutParams relLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            relLp.topMargin = dp(1);
            metaCol.addView(relTv, relLp);
        }

        View div = new View(this);
        div.setBackgroundColor(won ? 0x444FC3F7 : 0x44FF5252);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(36), dp(1));
        divLp.topMargin = dp(3);
        divLp.bottomMargin = dp(3);
        metaCol.addView(div, divLp);

        TextView resultTv = text(won ? "승리" : "패배", 12f, accentText, true);
        metaCol.addView(resultTv);

        TextView turnTv = text(record.turns + "턴 · " + record.durationLabel(), 8.8f, 0xFFB0BEC5, false);
        turnTv.setMaxLines(1);
        turnTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(1);
        metaCol.addView(turnTv, tlp);

        card.addView(metaCol, new LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3. 중앙 하이라이트 구역: 결판 요약 + 내 최종 격리소 미니 카드 + 캐주얼 배지
        LinearLayout centerCol = new LinearLayout(this);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setGravity(Gravity.CENTER_VERTICAL);
        centerCol.setPadding(dp(4), dp(5), dp(4), dp(5));
        centerCol.setClipChildren(false);
        centerCol.setClipToPadding(false);

        LinearLayout headline = new LinearLayout(this);
        headline.setOrientation(LinearLayout.HORIZONTAL);
        headline.setGravity(Gravity.CENTER_VERTICAL);

        MatchHistory.Participant loser = record.loser();
        String headlineText = won
                ? ("패배: " + (loser != null ? loser.nickname : "?"))
                : "내 패배";
        TextView headTv = text(headlineText, 11f, 0xFFFFFFFF, true);
        headTv.setMaxLines(1);
        headTv.setEllipsize(TextUtils.TruncateAt.END);
        headline.addView(headTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String shortReason = record.shortLossReason();
        if (!shortReason.isEmpty()) {
            TextView reasonChip = pill(shortReason, won ? 0xFFFFB74D : 0xFFFF8A80);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(4);
            headline.addView(reasonChip, rlp);
        }
        centerCol.addView(headline, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 내 최종 격리소 (OP.GG 아이템 행 모티브)
        MatchHistory.Participant me = record.me();
        LinearLayout boardRow = new LinearLayout(this);
        boardRow.setOrientation(LinearLayout.HORIZONTAL);
        boardRow.setGravity(Gravity.CENTER_VERTICAL);
        boardRow.setClipChildren(false);
        boardRow.setClipToPadding(false);
        if (me == null || me.totalQuarantineCards() == 0) {
            TextView clean = text("격리소 클린", 9.5f, 0xFF69F0AE, false);
            boardRow.addView(clean);
        } else {
            LinearLayout qChips = new LinearLayout(this);
            QuarantineChips.bindCounts(qChips, me.quarantine, 14, 19, 126, false);
            boardRow.addView(qChips);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(3);
        centerCol.addView(boardRow, blp);

        // 캐주얼 훈장 필 배지
        List<MatchHistory.Badge> badges = record.casualBadges();
        if (!badges.isEmpty()) {
            LinearLayout badgeRow = new LinearLayout(this);
            badgeRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < badges.size(); i++) {
                MatchHistory.Badge b = badges.get(i);
                TextView pView = pill(b.label, b.color);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) plp.leftMargin = dp(3);
                badgeRow.addView(pView, plp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(3);
            centerCol.addView(badgeRow, rowLp);
        }

        card.addView(centerCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 4. 우측 참가자 로스터 구역 (2열 최대 3행, NPC 초상화 + 사람 이니셜)
        View roster = buildRosterGrid(record);
        boolean twoCols = record.participants.size() >= 4;
        card.addView(roster, new LinearLayout.LayoutParams(
                dp(twoCols ? 144 : 84), ViewGroup.LayoutParams.WRAP_CONTENT));

        // 5. 맨 우측 상세 액션 스트립
        TextView arrow = new TextView(this);
        arrow.setText("▸");
        arrow.setTextColor(won ? 0xFF81D4FA : 0xFFFF8A80);
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        arrow.setGravity(Gravity.CENTER);
        GradientDrawable actBg = new GradientDrawable();
        actBg.setColor(won ? WIN_ACTION_BG : LOSS_ACTION_BG);
        actBg.setCornerRadii(new float[]{0, 0, r, r, r, r, 0, 0});
        arrow.setBackground(actBg);
        card.addView(arrow, new LinearLayout.LayoutParams(dp(16), ViewGroup.LayoutParams.MATCH_PARENT));

        return card;
    }

    private View buildRosterGrid(MatchHistory.Record record) {
        List<MatchHistory.Participant> list = record.participants;
        boolean twoCols = list.size() >= 4;
        int rowsPerCol = twoCols ? (list.size() + 1) / 2 : list.size();

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setGravity(Gravity.CENTER_VERTICAL);
        outer.setPadding(dp(3), dp(4), dp(3), dp(4));

        int cols = twoCols ? 2 : 1;
        for (int col = 0; col < cols; col++) {
            LinearLayout colBox = new LinearLayout(this);
            colBox.setOrientation(LinearLayout.VERTICAL);
            int start = col * rowsPerCol;
            int end = Math.min(list.size(), start + rowsPerCol);
            for (int i = start; i < end; i++) {
                View entry = buildRosterEntry(record, list.get(i));
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > start) elp.topMargin = dp(2);
                colBox.addView(entry, elp);
            }
            float colWeight = twoCols ? (col == 0 ? 1.15f : 0.85f) : 1f;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, colWeight);
            if (col > 0) clp.leftMargin = dp(3);
            outer.addView(colBox, clp);
        }
        return outer;
    }

    private View buildRosterEntry(MatchHistory.Record record, MatchHistory.Participant p) {
        boolean isMe = p.seat == record.mySeat;
        boolean isLoser = p.seat == record.loserSeat;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        NpcProfile npc = p.npc ? NpcProfile.fromId(p.npcId) : null;
        if (npc != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Drawable crisp = PixelUi.pixelDrawable(getResources(), npc.portraitRes);
            if (crisp != null) iv.setImageDrawable(crisp);
            else iv.setImageResource(npc.portraitRes);
            if (isLoser) {
                iv.setPadding(dp(1), dp(1), dp(1), dp(1));
                iv.setBackground(roundedBox(0x44FF5252, LOSS_STRIPE, dp(2), dp(1)));
            }
            row.addView(iv, new LinearLayout.LayoutParams(dp(13), dp(13)));
        } else {
            TextView av = new TextView(this);
            av.setGravity(Gravity.CENTER);
            av.setTextColor(0xFF0B1014);
            av.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f);
            av.setIncludeFontPadding(false);
            PixelUi.boldText(av);
            MenuUi.avatar(av, p.nickname, false, 2.5f);
            if (isLoser && av.getBackground() instanceof GradientDrawable) {
                ((GradientDrawable) av.getBackground()).setStroke(dp(1), LOSS_STRIPE);
            }
            row.addView(av, new LinearLayout.LayoutParams(dp(13), dp(13)));
        }

        int color = isLoser ? 0xFFFF8A80 : (isMe ? 0xFFFFFFFF : 0xFFCFD8DC);
        TextView tv = text(p.nickname, 8.5f, color, isMe || isLoser);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(2.5f);
        row.addView(tv, tlp);

        if (isLoser) {
            // 긴 닉네임이 말줄임되어도 패배자 표식(✕)은 잘리지 않게 별도 뷰로 붙인다.
            TextView mark = text("✕", 8.5f, LOSS_STRIPE, true);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.leftMargin = dp(1.5f);
            row.addView(mark, mlp);
        }
        return row;
    }

    private TextView pill(String label, int color) {
        TextView tv = text(label, 8.2f, color, true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(3.5f), dp(1), dp(3.5f), dp(1));
        tv.setBackground(roundedBox((color & 0x00FFFFFF) | 0x26000000,
                (color & 0x00FFFFFF) | 0x88000000, dp(3), dp(1)));
        return tv;
    }

    private StateListDrawable matchCardBg(boolean won) {
        int r = dp(4);
        int border = won ? WIN_BORDER : LOSS_BORDER;
        GradientDrawable normal = roundedBox(won ? WIN_BG : LOSS_BG, border, r, dp(1));
        GradientDrawable pressed = roundedBox(won ? WIN_BG_PRESSED : LOSS_BG_PRESSED,
                won ? WIN_STRIPE : LOSS_STRIPE, r, dp(1));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    // ---- 동작 ----

    private void saveNickname() {
        String nick = nickname.getText().toString().trim();
        if (nick.isEmpty()) {
            say("닉네임을 입력하세요");
            return;
        }
        if (conn.state() != ServerConnection.State.CONNECTED) {
            say("서버에 접속되어 있지 않습니다");
            return;
        }
        conn.setNickname(nick);  // 서버가 welcome으로 확정 → render
        say("닉네임을 변경했습니다");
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

    private void say(String text) {
        notice.show(text, NoticeBanner.SHORT_MS);
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        if (bold) PixelUi.boldText(tv);
        return tv;
    }

    private static GradientDrawable roundedBox(int fill, int stroke, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0 && stroke != Color.TRANSPARENT) d.setStroke(strokePx, stroke);
        return d;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
