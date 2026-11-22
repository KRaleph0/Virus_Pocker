package com.viruspoker.menu;

import android.content.Intent;
import android.os.Bundle;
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
import com.viruspoker.ai.codex.NpcCodexActivity;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;

/**
 * 카드 · NPC 도감의 카드 쪽. 바이러스 8종과 익스플로잇 6종을 카드 모양으로 늘어놓고,
 * 고른 카드의 원래 이야기(테마 배경)와 게임 속 쓰임을 오른쪽에 보여 준다.
 * NPC 탭은 기존 NPC 도감 화면을 연다.
 */
public final class CardCodexActivity extends AppCompatActivity {

    private boolean exploitTab;
    private int selected;

    private TextView tabVirus;
    private TextView tabExploit;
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
        LinearLayout safeArea = findViewById(R.id.safeArea);
        safeArea.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(8);
        safeArea.addView(body, bodyLp);

        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER);
        body.addView(grid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.46f));

        View detail = buildDetail();
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.54f);
        detailLp.leftMargin = dp(8);
        body.addView(detail, detailLp);

        showTab(false);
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

    // ---- 머리줄: ◀ 로비 · 제목 · [바이러스][익스플로잇][NPC] ----

    private View buildHeader() {
        FrameLayout header = new FrameLayout(this);
        header.setMinimumHeight(dp(34));

        TextView back = new TextView(this);
        back.setText("◀ 로비");
        back.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        back.setPadding(dp(6), dp(4), dp(8), dp(4));
        back.setOnClickListener(v -> finish());
        header.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));

        TextView title = new TextView(this);
        title.setText(R.string.main_menu_card_codex);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setIncludeFontPadding(false);
        PixelUi.boldText(title);
        header.addView(title, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabVirus = tab("바이러스", v -> showTab(false));
        tabExploit = tab("익스플로잇", v -> showTab(true));
        TextView tabNpc = tab("NPC ▶", v -> startActivity(new Intent(this, NpcCodexActivity.class)));
        PixelUi.apply(tabNpc, PixelUi.button(getResources(), PixelUi.Tone.TEAL));
        tabs.addView(tabVirus);
        tabs.addView(tabExploit);
        tabs.addView(tabNpc);
        header.addView(tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL));
        return header;
    }

    private TextView tab(String label, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(5), dp(10), dp(6));
        t.setMinWidth(dp(64));
        PixelUi.boldText(t);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    private void showTab(boolean exploits) {
        exploitTab = exploits;
        selected = 0;
        PixelUi.apply(tabVirus, PixelUi.button(getResources(), exploits ? PixelUi.Tone.WHITE : PixelUi.Tone.GOLD));
        PixelUi.apply(tabExploit, PixelUi.button(getResources(), exploits ? PixelUi.Tone.PURPLE : PixelUi.Tone.WHITE));
        // 고른 탭은 또렷하게, 나머지는 한 톤 죽인다
        tabVirus.setAlpha(exploits ? 0.55f : 1f);
        tabExploit.setAlpha(exploits ? 1f : 0.55f);
        buildGrid();
        render(true);
    }

    // ---- 왼쪽: 카드 목록 ----

    private void buildGrid() {
        grid.removeAllViews();
        int n = exploitTab ? Exploit.values().length : Virus.values().length;
        gridCards = new CardView[n];
        int columns = exploitTab ? 3 : 4;  // 익스플로잇 6장은 3장씩 두 줄로 고르게
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = dp(10);
                grid.addView(row, rowLp);
            }
            CardView c = new CardView(this);
            if (exploitTab) c.showExploit(Exploit.values()[i]);
            else c.showFront(new Card(-1 - i, Virus.values()[i]));
            final int index = i;
            c.setOnClickListener(v -> select(index));
            c.setContentDescription(exploitTab ? Exploit.values()[i].displayName : Virus.values()[i].displayName);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(60), dp(84));
            lp.leftMargin = dp(5);
            lp.rightMargin = dp(5);
            row.addView(c, lp);
            gridCards[i] = c;
        }
    }

    private void select(int index) {
        if (index == selected) return;
        selected = index;
        render(true);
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
        lp.topMargin = dp(10);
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

    private void render(boolean animate) {
        for (int i = 0; i < gridCards.length; i++) {
            boolean on = i == selected;
            gridCards[i].setCardSelected(on);
            // 익스플로잇 카드는 선택 테두리가 잘 안 보여서, 고른 카드를 살짝 띄운다
            gridCards[i].animate().translationY(on ? -dp(8) : 0f).scaleX(on ? 1.06f : 1f).scaleY(on ? 1.06f : 1f)
                    .setDuration(160).start();
        }
        if (exploitTab) {
            Exploit e = Exploit.values()[selected];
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
            Virus v = Virus.values()[selected];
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
        if (animate) {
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
