package com.viruspoker.menu;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.viruspoker.R;
import com.viruspoker.ai.codex.NpcCodexPanel;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;
import com.viruspoker.net.ServerConnection;

import org.json.JSONObject;

/**
 * 카드 · NPC 통합 도감.
 * [바이러스] · [익스플로잇] · [NPC] 세 탭을 단일 화면 안에서 0ms로 즉시 전환하며,
 * 대기실에서 열었을 때({@link #EXTRA_FROM_ROOM})는 "◀ 대기실"로 복귀하고 게임 시작 시 자동으로 닫힌다.
 */
public final class CardCodexActivity extends AppCompatActivity implements ServerConnection.Listener {
    /** 대기실(온라인·혼자 하기)에서 도감을 열었을 때 true. */
    public static final String EXTRA_FROM_ROOM = "from_room";

    private boolean fromRoom;
    private ServerConnection conn;

    private int currentTab = -1;
    private int virusSelected;
    private int exploitSelected;
    private int lastGridWidthPx;

    private CodexTabs tabs;
    private LinearLayout cardBody;
    private NpcCodexPanel npcPanel;
    private LinearLayout grid;
    private CardView[] gridCards = new CardView[0];

    private CardView bigCard;
    private TextView nameView;
    private TextView codeView;
    private TextView storyTitle;
    private TextView storyView;
    private TextView ruleTitle;
    private TextView ruleView;
    /** 셋째 칸: 익스플로잇은 사용 조건, 바이러스는 게임 속 쓰임. */
    private TextView extraTitle;
    private TextView extraView;
    private ScrollView detailScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_npc_codex);  // 같은 16:9 안전 영역 틀을 쓴다
        MenuUi.fullscreen(this);

        fromRoom = getIntent() != null && getIntent().getBooleanExtra(EXTRA_FROM_ROOM, false);
        if (fromRoom) conn = ServerConnection.get(this);

        LinearLayout safeArea = findViewById(R.id.safeArea);
        safeArea.setClipChildren(false);
        safeArea.setClipToPadding(false);

        safeArea.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout bodyHost = new FrameLayout(this);
        bodyHost.setClipChildren(false);
        bodyHost.setClipToPadding(false);
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        hostLp.topMargin = dp(6);
        safeArea.addView(bodyHost, hostLp);

        cardBody = new LinearLayout(this);
        cardBody.setOrientation(LinearLayout.HORIZONTAL);
        cardBody.setClipChildren(false);
        cardBody.setClipToPadding(false);

        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(4), dp(12), dp(4), dp(8));
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l;
            if (w > 0 && w != lastGridWidthPx && currentTab != CodexTabs.NPC) {
                lastGridWidthPx = w;
                buildGrid();
                renderCards(false);
            }
        });
        // 카드 목록(4열)은 40%면 충분하다. 설명 칸을 넓혀야 줄바꿈이 줄어 패널 안에 다 들어간다 (요청서 025)
        cardBody.addView(grid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.40f));

        View detail = buildDetail();
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.60f);
        detailLp.leftMargin = dp(8);
        cardBody.addView(detail, detailLp);

        bodyHost.addView(cardBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        npcPanel = new NpcCodexPanel(this);
        npcPanel.setVisibility(View.GONE);
        bodyHost.addView(npcPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        showTab(CodexTabs.VIRUS);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (fromRoom && conn != null) {
            conn.addListener(this);
            JSONObject last = conn.lastRoom();
            if (last != null && "PLAYING".equals(last.optString("state"))) {
                finish();
            }
        }
    }

    @Override
    protected void onStop() {
        if (fromRoom && conn != null) conn.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MenuUi.fullscreen(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MenuUi.fullscreen(this);
    }

    @Override
    public void onMessage(String type, JSONObject msg) {
        if (!fromRoom) return;
        if ("left_room".equals(type) || ("room".equals(type) && "PLAYING".equals(msg.optString("state")))) {
            finish();
        }
    }

    // ---- 머리줄: ◀ 로비(또는 ◀ 대기실) · 제목 · [바이러스][익스플로잇][NPC] ----

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(34));

        TextView back = new TextView(this);
        back.setText(fromRoom ? "◀ 대기실" : "◀ 로비");
        back.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        back.setPadding(dp(6), dp(4), dp(8), dp(4));
        TypedValue ripple = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            back.setBackgroundResource(ripple.resourceId);
        }
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText(R.string.main_menu_card_codex);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);
        PixelUi.boldText(title);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(6);
        titleLp.rightMargin = dp(6);
        header.addView(title, titleLp);

        tabs = new CodexTabs(this, CodexTabs.VIRUS, this::showTab);
        header.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return header;
    }

    private void showTab(int tab) {
        if (tab == currentTab) return;  // 이미 고른 탭을 다시 눌러도 선택 카드가 초기화되지 않게 한다
        currentTab = tab;
        tabs.select(tab);
        if (tab == CodexTabs.NPC) {
            cardBody.setVisibility(View.GONE);
            npcPanel.setVisibility(View.VISIBLE);
            return;
        }
        npcPanel.setVisibility(View.GONE);
        cardBody.setVisibility(View.VISIBLE);
        buildGrid();
        renderCards(true);
    }

    private boolean isExploitTab() {
        return currentTab == CodexTabs.EXPLOIT;
    }

    private int currentSelected() {
        return isExploitTab() ? exploitSelected : virusSelected;
    }

    // ---- 왼쪽: 카드 목록 ----

    private void buildGrid() {
        grid.removeAllViews();
        boolean exploits = isExploitTab();
        int n = exploits ? Exploit.values().length : Virus.values().length;
        gridCards = new CardView[n];
        int columns = exploits ? 3 : 4;  // 익스플로잇 6장은 3장씩 두 줄로 고르게

        int marginH = dp(4);
        int cardW = dp(60);
        int availW = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        if (availW > 0) {
            int maxCardW = (availW - dp(6) - columns * marginH * 2) / columns;
            if (maxCardW > dp(36)) cardW = Math.min(cardW, maxCardW);
        }
        int cardH = Math.round(cardW * 1.4f);

        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = dp(14);
                grid.addView(row, rowLp);
            }
            CardView c = new CardView(this);
            if (exploits) c.showExploit(Exploit.values()[i]);
            else c.showFront(new Card(-1 - i, Virus.values()[i]));
            final int index = i;
            c.setOnClickListener(v -> selectCard(index));
            c.setContentDescription(exploits ? Exploit.values()[i].displayName : Virus.values()[i].displayName);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
            lp.leftMargin = marginH;
            lp.rightMargin = marginH;
            row.addView(c, lp);
            gridCards[i] = c;
        }
    }

    private void selectCard(int index) {
        if (index == currentSelected()) return;
        if (isExploitTab()) exploitSelected = index;
        else virusSelected = index;
        renderCards(true);
    }

    // ---- 오른쪽: 고른 카드 설명 ----

    private View buildDetail() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (!PixelUi.apply(panel, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE))) {
            panel.setBackgroundColor(PixelUi.PANEL_FILL);
        }

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        bigCard = new CardView(this);
        left.addView(bigCard, new LinearLayout.LayoutParams(dp(92), dp(129)));
        codeView = new TextView(this);
        codeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        codeView.setGravity(Gravity.CENTER);
        codeView.setTextColor(0xFF90A4AE);
        LinearLayout.LayoutParams codeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        codeLp.topMargin = dp(6);
        left.addView(codeView, codeLp);
        panel.addView(left, new LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT));

        detailScroll = new ScrollView(this);
        detailScroll.setVerticalScrollBarEnabled(false);
        // 그래도 넘치는 긴 설명은 아래 끝을 흐리게: 글자 줄이 테두리에 잘린 것처럼 보이지 않고 "더 있다"로 읽힌다
        detailScroll.setVerticalFadingEdgeEnabled(true);
        detailScroll.setFadingEdgeLength(dp(18));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10), 0, dp(2), 0);

        nameView = new TextView(this);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        nameView.setIncludeFontPadding(false);
        PixelUi.boldText(nameView);
        col.addView(nameView);

        storyTitle = sectionTitle(col, 0xFF4FC3F7);
        storyView = body(col, 0xFFDCE4EC);
        ruleTitle = sectionTitle(col, 0xFFFFD54F);
        ruleView = body(col, 0xFFFFFFFF);
        extraTitle = sectionTitle(col, 0xFFB388FF);
        extraView = body(col, 0xFFCFD8DC);

        detailScroll.addView(col);
        panel.addView(detailScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return panel;
    }

    private TextView sectionTitle(LinearLayout col, int color) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setIncludeFontPadding(false);
        PixelUi.boldText(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        col.addView(t, lp);
        return t;
    }

    private TextView body(LinearLayout col, int color) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        col.addView(t, lp);
        return t;
    }

    private void renderCards(boolean animate) {
        int sel = currentSelected();
        boolean exploits = isExploitTab();
        for (int i = 0; i < gridCards.length; i++) {
            boolean on = i == sel;
            gridCards[i].setCardSelected(on);
            // 익스플로잇 카드는 선택 테두리가 잘 안 보여서, 고른 카드를 살짝 띄운다
            if (animate && CardView.isAnimated(this)) {
                gridCards[i].animate().translationY(on ? -dp(8) : 0f).scaleX(on ? 1.06f : 1f).scaleY(on ? 1.06f : 1f)
                        .setDuration(160).start();
            } else {
                gridCards[i].animate().cancel();
                gridCards[i].setTranslationY(on ? -dp(8) : 0f);
                gridCards[i].setScaleX(on ? 1.06f : 1f);
                gridCards[i].setScaleY(on ? 1.06f : 1f);
            }
        }
        if (exploits) {
            Exploit e = Exploit.values()[sel];
            bigCard.showExploit(e);
            nameView.setText(e.displayName);
            nameView.setTextColor(e.color);
            codeView.setText("익스플로잇 · " + e.code);
            storyTitle.setText("◆ 배경");
            storyView.setText(CardLore.story(e));
            ruleTitle.setText("◆ 효과");
            ruleView.setText(e.description.replace("\n", " "));
            extraTitle.setText("◆ 사용 조건");
            extraView.setText(CardLore.exploitNote(e));
        } else {
            Virus v = Virus.values()[sel];
            bigCard.showFront(new Card(-100, v));
            nameView.setText(v.displayName);
            nameView.setTextColor(v == Virus.NO_ESCAPE ? 0xFFB0BEC5 : v.color);
            codeView.setText("바이러스 · " + v.code);
            storyTitle.setText("◆ 원래 이야기");
            storyView.setText(CardLore.story(v));
            ruleTitle.setText("◆ 특징");
            ruleView.setText(CardLore.trait(v));
            extraTitle.setText("◆ 게임에서");
            extraView.setText(CardLore.virusRule());
        }
        detailScroll.scrollTo(0, 0);
        if (animate && CardView.isAnimated(this)) {
            bigCard.animate().cancel();
            bigCard.setScaleX(0.85f);
            bigCard.setScaleY(0.85f);
            bigCard.setRotation(-6f);
            bigCard.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(240)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
        }
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
