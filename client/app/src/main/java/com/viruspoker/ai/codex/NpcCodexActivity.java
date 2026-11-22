package com.viruspoker.ai.codex;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.viruspoker.R;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.menu.CodexTabs;
import com.viruspoker.menu.MenuUi;

import java.util.List;
import java.util.Locale;

/**
 * 고정 6인 NPC 캐릭터 도감 화면.
 * 서버 연결·로그인·AI 지갑 유무와 무관하게 오프라인에서도 각 NPC의 초상, 성향,
 * 핵심 키워드, 전술 프로파일 및 대표 대사를 열람할 수 있다.
 */
public final class NpcCodexActivity extends AppCompatActivity {
    public static final String EXTRA_NPC_ID = "npc_id";

    private int currentIndex;
    private int quoteIndex;

    private TextView headerBadgeView;
    private SwipeDossierLayout dossierPanel;
    private LinearLayout dossierContent;
    private FrameLayout showcaseBox;
    private FrameLayout portraitGlow;
    private ImageView portraitView;
    private TextView npcNameView;
    private TextView traitBadgeView;
    private TextView introView;

    private ScrollView rightScrollView;
    private WrapLayout keywordsRow;
    private TextView tacticalProfileView;
    private TextView quoteCounterView;
    private LinearLayout quoteBox;
    private View quoteAccentBar;
    private TextView quoteTextView;

    private DockSlot[] dockSlots;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_npc_codex);
        MenuUi.fullscreen(this);

        String initialId = getIntent() != null ? getIntent().getStringExtra(EXTRA_NPC_ID) : null;
        NpcProfile initialNpc = NpcProfile.fromId(initialId);
        currentIndex = initialNpc != null ? initialNpc.ordinal() : 0;
        quoteIndex = 0;

        // 시스템 뒤로 가기도 "◀ 로비"와 같이 도감 전체를 닫는다 (요청서 020)
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                CodexTabs.returnToLobby(NpcCodexActivity.this);
            }
        });

        LinearLayout safeArea = findViewById(R.id.safeArea);
        buildUi(safeArea);
        render(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        MenuUi.fullscreen(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            MenuUi.fullscreen(this);
        }
    }

    private void buildUi(LinearLayout safeArea) {
        safeArea.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 중앙 쇼케이스 영역: ◀ [가로 2단 Dossier 패널] ▶
        LinearLayout centerRow = new LinearLayout(this);
        centerRow.setOrientation(LinearLayout.HORIZONTAL);
        centerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        centerLp.topMargin = dp(6);
        centerLp.bottomMargin = dp(6);

        Button prevBtn = navButton("◀", "이전 NPC", v -> stepNpc(-1));
        centerRow.addView(prevBtn, navButtonParams(true));

        dossierPanel = buildDossierPanel();
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        centerRow.addView(dossierPanel, panelLp);

        Button nextBtn = navButton("▶", "다음 NPC", v -> stepNpc(1));
        centerRow.addView(nextBtn, navButtonParams(false));

        safeArea.addView(centerRow, centerLp);

        // 하단 6인 콤팩트 로스터 독
        safeArea.addView(buildRosterDock(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View buildHeader() {
        FrameLayout header = new FrameLayout(this);
        header.setMinimumHeight(dp(32));

        TextView backBtn = new TextView(this);
        backBtn.setText("◀ 로비");
        backBtn.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        backBtn.setPadding(dp(6), dp(4), dp(8), dp(4));
        TypedValue ripple = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            backBtn.setBackgroundResource(ripple.resourceId);
        }
        backBtn.setClickable(true);
        backBtn.setFocusable(true);
        // 카드 · NPC 도감은 한 도감: 로비로 나가면 아래에 깔린 카드 도감도 함께 닫는다 (요청서 020)
        backBtn.setOnClickListener(v -> CodexTabs.returnToLobby(this));
        header.addView(backBtn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL));

        TextView titleView = new TextView(this);
        titleView.setText(R.string.main_menu_card_codex);
        titleView.setTextColor(ContextCompat.getColor(this, R.color.text));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setIncludeFontPadding(false);
        PixelUi.boldText(titleView);
        header.addView(titleView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        headerBadgeView = new TextView(this);
        headerBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        headerBadgeView.setIncludeFontPadding(false);
        headerBadgeView.setPadding(dp(4), dp(4), dp(4), dp(4));
        PixelUi.boldText(headerBadgeView);
        // 오른쪽 자리는 도감 탭이 쓴다. 순번·이름은 아래 로스터 독과 쇼케이스에 이미 있어 배지는 숨긴다 (요청서 020)
        headerBadgeView.setVisibility(View.GONE);
        header.addView(headerBadgeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL));
        header.addView(new CodexTabs(this, CodexTabs.NPC, tab -> {
            if (tab != CodexTabs.NPC) CodexTabs.returnToCards(this, tab);
        }), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL));

        return header;
    }

    private Button navButton(String label, String contentDesc, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setContentDescription(contentDesc);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(dp(40));
        b.setMinimumWidth(dp(40));
        if (PixelUi.apply(b, PixelUi.button(getResources(), PixelUi.Tone.WHITE))) {
            b.setTextColor(0xFFFFFFFF);
        } else {
            b.setBackgroundColor(0xFF2E3B46);
            b.setTextColor(0xFFFFFFFF);
        }
        PixelUi.boldText(b);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout.LayoutParams navButtonParams(boolean isStart) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(72));
        if (isStart) lp.rightMargin = dp(6);
        else lp.leftMargin = dp(6);
        return lp;
    }

    private SwipeDossierLayout buildDossierPanel() {
        SwipeDossierLayout outer = new SwipeDossierLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        // PixelUi FrameDrawable은 getPadding을 오버라이드하지 않으므로 패딩을 직접 지정
        outer.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (!PixelUi.apply(outer, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE))) {
            outer.setBackgroundColor(PixelUi.PANEL_FILL);
        }

        dossierContent = new LinearLayout(this);
        dossierContent.setOrientation(LinearLayout.HORIZONTAL);
        dossierContent.setGravity(Gravity.CENTER_VERTICAL);

        // 좌측 (36%): 대형 도트 초상 쇼케이스 카드
        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setFillViewport(true);
        leftScroll.setVerticalScrollBarEnabled(false);

        showcaseBox = new FrameLayout(this);
        LinearLayout showcaseCard = new LinearLayout(this);
        showcaseCard.setOrientation(LinearLayout.VERTICAL);
        showcaseCard.setGravity(Gravity.CENTER);
        showcaseCard.setPadding(dp(10), dp(8), dp(10), dp(8));

        portraitGlow = new FrameLayout(this);
        portraitView = new ImageView(this);
        portraitView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams portraitLp = new FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER);
        portraitGlow.addView(portraitView, portraitLp);
        showcaseCard.addView(portraitGlow, new LinearLayout.LayoutParams(dp(78), dp(78)));

        npcNameView = new TextView(this);
        npcNameView.setTextColor(0xFFFFFFFF);
        npcNameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        npcNameView.setMaxLines(1);
        npcNameView.setEllipsize(TextUtils.TruncateAt.END);
        npcNameView.setIncludeFontPadding(false);
        PixelUi.boldText(npcNameView);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(5);
        showcaseCard.addView(npcNameView, nameLp);

        traitBadgeView = new TextView(this);
        traitBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        traitBadgeView.setMaxLines(1);
        traitBadgeView.setIncludeFontPadding(false);
        traitBadgeView.setPadding(dp(8), dp(2), dp(8), dp(2));
        PixelUi.boldText(traitBadgeView);
        LinearLayout.LayoutParams traitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        traitLp.topMargin = dp(4);
        showcaseCard.addView(traitBadgeView, traitLp);

        introView = new TextView(this);
        introView.setTextColor(0xFFDCE4EC);
        introView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        introView.setGravity(Gravity.CENTER);
        introView.setMaxLines(3);
        introView.setEllipsize(TextUtils.TruncateAt.END);
        introView.setLineSpacing(dp(2), 1f);
        introView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) applyBalancedIntroText(introView, (String) introView.getTag());
        });
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        introLp.topMargin = dp(6);
        showcaseCard.addView(introView, introLp);

        showcaseBox.addView(showcaseCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        leftScroll.addView(showcaseBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f);
        dossierContent.addView(leftScroll, leftLp);

        // 우측 (64%): 키워드 + 전술 프로파일 + 인터랙티브 대표 대사
        rightScrollView = new ScrollView(this);
        rightScrollView.setFillViewport(true);

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(2), dp(2), dp(2), dp(2));

        keywordsRow = new WrapLayout(this, dp(6), dp(5));
        rightCol.addView(keywordsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tacticalTitle = new TextView(this);
        tacticalTitle.setText("◆ 전술 프로파일");
        tacticalTitle.setTextColor(0xFF4FC3F7);
        tacticalTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tacticalTitle.setIncludeFontPadding(false);
        PixelUi.boldText(tacticalTitle);
        LinearLayout.LayoutParams tacticalTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tacticalTitleLp.topMargin = dp(8);
        rightCol.addView(tacticalTitle, tacticalTitleLp);

        tacticalProfileView = new TextView(this);
        tacticalProfileView.setTextColor(0xFFECEFF1);
        tacticalProfileView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tacticalProfileView.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams tacticalBodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tacticalBodyLp.topMargin = dp(4);
        rightCol.addView(tacticalProfileView, tacticalBodyLp);

        LinearLayout quoteHeader = new LinearLayout(this);
        quoteHeader.setOrientation(LinearLayout.HORIZONTAL);
        quoteHeader.setGravity(Gravity.CENTER_VERTICAL);

        TextView quoteTitle = new TextView(this);
        quoteTitle.setText("◆ 대표 대사");
        quoteTitle.setTextColor(0xFFFFD54F);
        quoteTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        quoteTitle.setIncludeFontPadding(false);
        PixelUi.boldText(quoteTitle);
        quoteHeader.addView(quoteTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        quoteCounterView = new TextView(this);
        quoteCounterView.setTextColor(0xFF90A4AE);
        quoteCounterView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        quoteCounterView.setIncludeFontPadding(false);
        quoteHeader.addView(quoteCounterView);

        LinearLayout.LayoutParams quoteHeaderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quoteHeaderLp.topMargin = dp(8);
        rightCol.addView(quoteHeader, quoteHeaderLp);

        quoteBox = new LinearLayout(this);
        quoteBox.setOrientation(LinearLayout.HORIZONTAL);
        quoteBox.setGravity(Gravity.CENTER_VERTICAL);
        quoteBox.setMinimumHeight(dp(44));
        quoteBox.setPadding(dp(10), dp(7), dp(10), dp(7));
        if (!PixelUi.apply(quoteBox, PixelUi.panel(getResources(), PixelUi.PanelTone.BLACK))) {
            quoteBox.setBackgroundColor(0xCC0C1318);
        }
        quoteBox.setClickable(true);
        quoteBox.setFocusable(true);
        quoteBox.setContentDescription("대표 대사, 탭하여 다음 대사 보기");
        quoteBox.setOnClickListener(v -> cycleQuote());

        quoteAccentBar = new View(this);
        quoteBox.addView(quoteAccentBar, new LinearLayout.LayoutParams(
                dp(3), ViewGroup.LayoutParams.MATCH_PARENT));

        quoteTextView = new TextView(this);
        quoteTextView.setTextColor(0xFFFFF8E1);
        quoteTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        quoteTextView.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams quoteTextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        quoteTextLp.leftMargin = dp(8);
        quoteBox.addView(quoteTextView, quoteTextLp);

        LinearLayout.LayoutParams quoteBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quoteBoxLp.topMargin = dp(4);
        rightCol.addView(quoteBox, quoteBoxLp);

        rightScrollView.addView(rightCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f);
        rightLp.leftMargin = dp(12);
        dossierContent.addView(rightScrollView, rightLp);

        outer.addView(dossierContent, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return outer;
    }

    private View buildRosterDock() {
        List<NpcProfile> catalog = NpcProfile.CATALOG;
        dockSlots = new DockSlot[catalog.size()];

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);

        for (int i = 0; i < catalog.size(); i++) {
            final int index = i;
            NpcProfile npc = catalog.get(i);
            DockSlot slot = new DockSlot(this, npc, v -> selectIndex(index));
            dockSlots[i] = slot;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(5);
            dock.addView(slot.root, lp);
        }
        return dock;
    }

    private void stepNpc(int delta) {
        int size = NpcProfile.CATALOG.size();
        int next = (currentIndex + delta + size) % size;
        selectIndex(next, delta);
    }

    private void selectIndex(int targetIndex) {
        if (targetIndex == currentIndex) return;
        int delta = targetIndex > currentIndex ? 1 : -1;
        selectIndex(targetIndex, delta);
    }

    private void selectIndex(int targetIndex, int animDir) {
        int size = NpcProfile.CATALOG.size();
        int wrapped = ((targetIndex % size) + size) % size;
        if (wrapped == currentIndex) return;
        currentIndex = wrapped;
        quoteIndex = 0;
        render(animDir);
    }

    private void cycleQuote() {
        NpcProfile npc = NpcProfile.CATALOG.get(currentIndex);
        int total = npc.signatureQuotes.size();
        if (total <= 1) return;
        quoteIndex = (quoteIndex + 1) % total;
        renderQuote(npc, true);
    }

    private void render(int animDir) {
        Resources res = getResources();
        NpcProfile npc = NpcProfile.CATALOG.get(currentIndex);

        headerBadgeView.setText(String.format(
                Locale.US, "NO. %02d / %02d · %s",
                currentIndex + 1, NpcProfile.CATALOG.size(), npc.codeName));
        headerBadgeView.setTextColor(npc.accentColor);

        if (!PixelUi.apply(showcaseBox, PixelUi.seat(res, PixelUi.SeatTone.ACTIVE))) {
            showcaseBox.setBackgroundColor(0xE616212A);
        }

        GradientDrawable glow = new GradientDrawable();
        glow.setColor(withAlpha(npc.accentColor, 0x28));
        glow.setStroke(dp(1), withAlpha(npc.accentColor, 0x70));
        glow.setCornerRadius(dp(4));
        portraitGlow.setBackground(glow);

        Drawable crisp = PixelUi.pixelDrawable(res, npc.portraitRes);
        if (crisp != null) {
            portraitView.setImageDrawable(crisp);
        } else {
            portraitView.setImageResource(npc.portraitRes);
        }

        npcNameView.setText(npc.name);

        GradientDrawable traitPill = new GradientDrawable();
        traitPill.setColor(withAlpha(npc.accentColor, 0x2A));
        traitPill.setStroke(dp(1), withAlpha(npc.accentColor, 0xB8));
        traitPill.setCornerRadius(dp(4));
        traitBadgeView.setBackground(traitPill);
        traitBadgeView.setText(npc.trait);
        traitBadgeView.setTextColor(npc.accentColor);

        introView.setTag(npc.intro);
        applyBalancedIntroText(introView, npc.intro);

        // 우측 키워드 칩
        keywordsRow.removeAllViews();
        for (String kw : npc.keywords) {
            TextView chip = new TextView(this);
            chip.setText(kw);
            chip.setTextColor(npc.accentColor);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            chip.setMaxLines(1);
            chip.setIncludeFontPadding(false);
            chip.setPadding(dp(7), dp(3), dp(7), dp(3));
            PixelUi.boldText(chip);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF13202A);
            bg.setStroke(dp(1), withAlpha(npc.accentColor, 0x99));
            bg.setCornerRadius(dp(3));
            chip.setBackground(bg);

            keywordsRow.addView(chip, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        tacticalProfileView.setText(npc.tacticalProfile);
        rightScrollView.scrollTo(0, 0);
        renderQuote(npc, false);

        // 하단 6인 로스터 독 갱신
        for (int i = 0; i < dockSlots.length; i++) {
            dockSlots[i].setSelected(i == currentIndex, res);
        }

        if (animDir != 0 && CardView.isAnimated(this)) {
            dossierContent.animate().cancel();
            dossierContent.setAlpha(0.25f);
            dossierContent.setTranslationX(animDir * dp(22));
            dossierContent.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(150L)
                    .start();
        } else {
            dossierContent.animate().cancel();
            dossierContent.setAlpha(1f);
            dossierContent.setTranslationX(0f);
        }
    }

    private void renderQuote(NpcProfile npc, boolean animateChange) {
        int total = npc.signatureQuotes.size();
        int idx = Math.max(0, Math.min(quoteIndex, total - 1));
        quoteCounterView.setText((idx + 1) + " / " + total + " · 탭하여 다음 대사 ↻");
        quoteAccentBar.setBackgroundColor(npc.accentColor);
        quoteTextView.setText("“" + npc.signatureQuotes.get(idx) + "”");
        if (animateChange && CardView.isAnimated(this)) {
            quoteTextView.animate().cancel();
            quoteTextView.setAlpha(0.3f);
            quoteTextView.animate().alpha(1f).setDuration(130L).start();
        } else {
            quoteTextView.animate().cancel();
            quoteTextView.setAlpha(1f);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** 하단 6인 미니 로스터 카드. */
    private final class DockSlot {
        final NpcProfile npc;
        final LinearLayout root;
        final TextView nameView;
        final View accentBar;
        Boolean selectedState;

        DockSlot(Context c, NpcProfile npc, View.OnClickListener listener) {
            this.npc = npc;
            root = new LinearLayout(c);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setPadding(dp(4), dp(4), dp(4), dp(3));
            root.setClickable(true);
            root.setFocusable(true);
            root.setContentDescription(npc.name + ", " + npc.trait);
            root.setOnClickListener(listener);

            ImageView miniPortrait = new ImageView(c);
            miniPortrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Drawable crisp = PixelUi.pixelDrawable(c.getResources(), npc.portraitRes);
            if (crisp != null) {
                miniPortrait.setImageDrawable(crisp);
            } else {
                miniPortrait.setImageResource(npc.portraitRes);
            }
            root.addView(miniPortrait, new LinearLayout.LayoutParams(dp(24), dp(24)));

            nameView = new TextView(c);
            nameView.setText(npc.name);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            nameView.setMaxLines(1);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setGravity(Gravity.CENTER);
            nameView.setIncludeFontPadding(false);
            PixelUi.boldText(nameView);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nameLp.topMargin = dp(2);
            root.addView(nameView, nameLp);

            accentBar = new View(c);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            barLp.topMargin = dp(2);
            root.addView(accentBar, barLp);
        }

        void setSelected(boolean selected, Resources res) {
            if (selectedState != null && selectedState == selected) return;
            selectedState = selected;
            PixelUi.SeatTone tone = selected ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.NORMAL;
            if (!PixelUi.apply(root, PixelUi.seat(res, tone))) {
                root.setBackgroundColor(selected ? 0xE61F2D3A : 0xB0141B22);
            }
            root.setAlpha(selected ? 1.0f : 0.65f);
            root.setTranslationY(selected ? -dp(2) : 0f);
            nameView.setTextColor(selected ? 0xFFFFFFFF : 0xFFB0BEC5);
            accentBar.setBackgroundColor(selected ? npc.accentColor : Color.TRANSPARENT);
        }
    }

    /** 수직 스크롤·대사 클릭과 충돌 없이 가로 스와이프만 가로채 캐릭터를 전환하는 도감 패널. */
    private final class SwipeDossierLayout extends LinearLayout {
        private final int touchSlop;
        private final float minSwipeDistance;
        private float downX;
        private float downY;
        private boolean swiping;

        SwipeDossierLayout(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            minSwipeDistance = dp(36);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    swiping = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(ev.getX() - downX);
                    float dy = Math.abs(ev.getY() - downY);
                    if (dx > touchSlop && dx > dy * 1.15f) {
                        swiping = true;
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                swiping = true;
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (swiping && action == MotionEvent.ACTION_UP) {
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > minSwipeDistance) {
                        stepNpc(dx < 0 ? 1 : -1);
                    }
                }
                swiping = false;
                return true;
            }
            return true;
        }
    }

    /** 1.15x 등 큰 배율에서 키워드 칩이 잘리지 않고 다음 줄로 자연스럽게 내려가는 간단한 흐름 배치 컨테이너. */
    private static final class WrapLayout extends ViewGroup {
        private final int hGap;
        private final int vGap;

        WrapLayout(Context context, int hGapPx, int vGapPx) {
            super(context);
            this.hGap = hGapPx;
            this.vGap = vGapPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxWidth = MeasureSpec.getSize(widthMeasureSpec);
            boolean hasWidthCap = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && maxWidth > 0;
            int lineWidth = 0;
            int lineHeight = 0;
            int totalWidth = 0;
            int totalHeight = 0;

            int childCount = getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                measureChild(child,
                        hasWidthCap ? MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST) : widthMeasureSpec,
                        heightMeasureSpec);
                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();
                int nextWidth = lineWidth == 0 ? cw : lineWidth + hGap + cw;
                if (hasWidthCap && lineWidth > 0 && nextWidth > maxWidth) {
                    totalWidth = Math.max(totalWidth, lineWidth);
                    totalHeight += lineHeight + vGap;
                    lineWidth = cw;
                    lineHeight = ch;
                } else {
                    lineWidth = nextWidth;
                    lineHeight = Math.max(lineHeight, ch);
                }
            }
            totalWidth = Math.max(totalWidth, lineWidth);
            totalHeight += lineHeight;

            int resolvedWidth = resolveSize(totalWidth, widthMeasureSpec);
            int resolvedHeight = resolveSize(totalHeight, heightMeasureSpec);
            setMeasuredDimension(resolvedWidth, resolvedHeight);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxWidth = r - l;
            int x = 0;
            int y = 0;
            int lineHeight = 0;
            int childCount = getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();
                if (x > 0 && x + cw > maxWidth) {
                    x = 0;
                    y += lineHeight + vGap;
                    lineHeight = 0;
                }
                child.layout(x, y, x + cw, y + ch);
                x += cw + hGap;
                lineHeight = Math.max(lineHeight, ch);
            }
        }
    }

    /** 어절 단위로 균형 있게 줄을 나누어 한글 단어 중간 끊김을 방지한다. */
    private static void applyBalancedIntroText(TextView tv, String raw) {
        if (tv == null || raw == null) return;
        int avail = tv.getWidth() - tv.getPaddingLeft() - tv.getPaddingRight();
        if (avail <= 0) {
            if (!raw.contentEquals(tv.getText())) tv.setText(raw);
            return;
        }
        android.text.TextPaint paint = tv.getPaint();
        if (paint.measureText(raw) <= avail) {
            if (!raw.contentEquals(tv.getText())) tv.setText(raw);
            return;
        }
        String[] words = raw.trim().split("\\s+");
        if (words.length <= 1) {
            if (!raw.contentEquals(tv.getText())) tv.setText(raw);
            return;
        }
        int bestSplit = -1;
        float bestMaxWidth = Float.MAX_VALUE;
        for (int i = 1; i < words.length; i++) {
            String line1 = joinWords(words, 0, i);
            String line2 = joinWords(words, i, words.length);
            float w1 = paint.measureText(line1);
            float w2 = paint.measureText(line2);
            if (w1 <= avail && w2 <= avail) {
                float widest = Math.max(w1, w2);
                if (widest < bestMaxWidth) {
                    bestMaxWidth = widest;
                    bestSplit = i;
                }
            }
        }
        String wrapped;
        if (bestSplit != -1) {
            wrapped = joinWords(words, 0, bestSplit) + "\n" + joinWords(words, bestSplit, words.length);
        } else {
            StringBuilder out = new StringBuilder();
            StringBuilder cur = new StringBuilder();
            for (String w : words) {
                String cand = cur.length() == 0 ? w : cur + " " + w;
                if (cur.length() > 0 && paint.measureText(cand) > avail) {
                    if (out.length() > 0) out.append('\n');
                    out.append(cur);
                    cur.setLength(0);
                    cur.append(w);
                } else {
                    if (cur.length() > 0) cur.append(' ');
                    cur.append(w);
                }
            }
            if (cur.length() > 0) {
                if (out.length() > 0) out.append('\n');
                out.append(cur);
            }
            wrapped = out.toString();
        }
        if (!wrapped.contentEquals(tv.getText())) {
            tv.setText(wrapped);
        }
    }

    private static String joinWords(String[] words, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString();
    }
}
