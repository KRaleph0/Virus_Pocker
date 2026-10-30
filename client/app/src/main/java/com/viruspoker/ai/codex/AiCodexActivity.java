package com.viruspoker.ai.codex;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.R;
import com.viruspoker.ai.brand.AiBrandIcon;
import com.viruspoker.ai.model.AiPersona;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * AI 모델 도감 및 플레이스타일 페르소나 안내 화면 (4-8a).
 */
public final class AiCodexActivity extends AppCompatActivity
        implements AiWalletManager.Listener, ServerConnection.Listener {

    private FrameLayout rootLayout;
    private LinearLayout modelsContainer;
    private LinearLayout personasContainer;
    private TextView bannerView;
    private TextView emptyModelsView;
    private View retryButton;
    private FrameLayout overlayContainer;

    private boolean requestedCatalogOnStart = false;
    private String selectedModelKey = null;
    private boolean catalogFailed = false;
    private boolean walletOpenFailed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(0xFF080D12);

        LinearLayout contentRoot = new LinearLayout(this);
        contentRoot.setOrientation(LinearLayout.VERTICAL);
        contentRoot.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. 상단 바 (뒤로가기, 타이틀, AI 설정)
        contentRoot.addView(createTopBar());

        // 2. 스크롤 본문
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        scrollView.setLayoutParams(scrollLp);

        LinearLayout scrollBody = new LinearLayout(this);
        scrollBody.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(16);
        int padV = dp(12);
        scrollBody.setPadding(padH, padV, padH, dp(24));

        // 안내 배너
        TextView noticeView = new TextView(this);
        noticeView.setText(R.string.ai_codex_notice);
        noticeView.setTextColor(0xFF8AA4BE);
        noticeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        PixelUi.boldText(noticeView);
        noticeView.setPadding(0, 0, 0, dp(8));
        scrollBody.addView(noticeView);

        bannerView = new TextView(this);
        bannerView.setVisibility(View.GONE);
        bannerView.setTextColor(0xFFFFCC80);
        bannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        bannerView.setPadding(0, 0, 0, dp(8));
        scrollBody.addView(bannerView);

        // 재시도 버튼 (R1)
        retryButton = createButton(getString(R.string.ai_codex_retry), PixelUi.Tone.WHITE, v -> handleRetry());
        retryButton.setVisibility(View.GONE);
        scrollBody.addView(retryButton);

        // 섹션 1: 지원 AI 모델
        TextView sectionModels = new TextView(this);
        sectionModels.setText(R.string.ai_codex_section_models);
        sectionModels.setTextColor(0xFFECEFF1);
        sectionModels.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        PixelUi.boldText(sectionModels);
        sectionModels.setPadding(0, dp(12), 0, dp(8));
        scrollBody.addView(sectionModels);

        emptyModelsView = new TextView(this);
        emptyModelsView.setText(R.string.ai_codex_loading);
        emptyModelsView.setTextColor(0xFF607D8B);
        emptyModelsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        emptyModelsView.setPadding(dp(4), dp(8), dp(4), dp(16));
        scrollBody.addView(emptyModelsView);

        modelsContainer = new LinearLayout(this);
        modelsContainer.setOrientation(LinearLayout.VERTICAL);
        scrollBody.addView(modelsContainer);

        // 섹션 2: 페르소나 안내
        TextView sectionPersonas = new TextView(this);
        sectionPersonas.setText(R.string.ai_codex_section_personas);
        sectionPersonas.setTextColor(0xFFECEFF1);
        sectionPersonas.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        PixelUi.boldText(sectionPersonas);
        sectionPersonas.setPadding(0, dp(16), 0, dp(8));
        scrollBody.addView(sectionPersonas);

        personasContainer = new LinearLayout(this);
        personasContainer.setOrientation(LinearLayout.VERTICAL);
        scrollBody.addView(personasContainer);

        scrollView.addView(scrollBody);
        contentRoot.addView(scrollView);
        rootLayout.addView(contentRoot);

        // 3. 상세 팝업 오버레이 (초기 GONE)
        overlayContainer = new FrameLayout(this);
        overlayContainer.setBackgroundColor(0xCC000000);
        overlayContainer.setVisibility(View.GONE);
        overlayContainer.setClickable(true);
        overlayContainer.setOnClickListener(v -> hideDetailOverlay());
        rootLayout.addView(overlayContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (overlayContainer != null && overlayContainer.getVisibility() == View.VISIBLE) {
                    hideDetailOverlay();
                } else {
                    finish();
                }
            }
        });

        setContentView(rootLayout);
        applyFullscreen();
    }

    private void applyFullscreen() {
        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        insetsController.hide(WindowInsetsCompat.Type.systemBars());
        insetsController.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(cut.left, cut.top, cut.right, cut.bottom);
            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyFullscreen();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyFullscreen();
        }
    }

    private View createTopBar() {
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(PixelUi.PANEL_FILL);
        int padH = dp(12);
        topBar.setPadding(padH, dp(4), padH, dp(4));
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // 뒤로가기 버튼 (R3: 48dp 터치 영역 및 접근성 설명 추가)
        View btnBack = createButton("◀", PixelUi.Tone.WHITE, v -> finish());
        btnBack.setMinimumWidth(dp(48));
        btnBack.setMinimumHeight(dp(48));
        btnBack.setContentDescription(getString(R.string.ai_codex_btn_back));
        topBar.addView(btnBack);

        // 타이틀
        TextView title = new TextView(this);
        title.setText(R.string.ai_codex_title);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        PixelUi.boldText(title);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        title.setLayoutParams(titleLp);
        topBar.addView(title);

        // AI 설정 바로가기 버튼
        View btnSettings = createButton(getString(R.string.ai_codex_btn_settings), PixelUi.Tone.BLUE,
                v -> startActivity(new Intent(this, AiSettingsActivity.class)));
        btnSettings.setMinimumHeight(dp(48));
        topBar.addView(btnSettings);

        return topBar;
    }

    private View createButton(String text, PixelUi.Tone tone, View.OnClickListener onClick) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(0xFFFFFFFF);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        PixelUi.boldText(btn);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(14), dp(8), dp(14), dp(8));
        btn.setMinimumHeight(dp(48));
        btn.setMinimumWidth(dp(48));
        Drawable bg = PixelUi.button(getResources(), tone);
        if (bg != null) {
            btn.setBackground(bg);
        } else {
            btn.setBackgroundColor(0xFF263238);
        }
        btn.setOnClickListener(onClick);
        return btn;
    }

    @Override
    protected void onStart() {
        super.onStart();
        AiConnection conn = AiConnection.get(this);
        if (conn != null) {
            conn.wallet.addListener(this);
        }
        ServerConnection sConn = ServerConnection.get(this);
        sConn.addListener(this);

        requestedCatalogOnStart = false;
        render();

        if (conn != null && conn.wallet.getLastCatalogResponse() == null
                && sConn.state() == ServerConnection.State.CONNECTED
                && !requestedCatalogOnStart) {
            requestedCatalogOnStart = true;
            sConn.sendJson(AiProtocolMessages.listAiModels());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        AiConnection conn = AiConnection.get(this);
        if (conn != null) {
            conn.wallet.removeListener(this);
        }
        ServerConnection.get(this).removeListener(this);
    }

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        runOnUiThread(this::render);
    }

    @Override
    public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) {
        runOnUiThread(this::render);
    }

    private void handleRetry() {
        ServerConnection sc = ServerConnection.get(this);
        AiConnection ac = AiConnection.get(this);
        if (sc == null || sc.state() != ServerConnection.State.CONNECTED) return;

        ModelInfo.CatalogResponse cat = ac != null ? ac.wallet.getLastCatalogResponse() : null;
        boolean catMissing = (cat == null || cat.models == null || cat.models.isEmpty()) || catalogFailed;
        boolean walAllowed = ac != null && ac.session.isWalletAllowed();
        boolean walReady = ac != null && ac.session.isReady();

        AiCodexState.RetryAction action = AiCodexState.evaluateRetryAction(
                true, walAllowed, walReady, catMissing, walletOpenFailed);

        if (action == AiCodexState.RetryAction.LIST_MODELS || action == AiCodexState.RetryAction.BOTH) {
            catalogFailed = false;
            sc.sendJson(AiProtocolMessages.listAiModels());
        }
        if ((action == AiCodexState.RetryAction.SYNC_WALLET || action == AiCodexState.RetryAction.BOTH) && ac != null) {
            walletOpenFailed = false;
            ac.session.synchronize();
        }
        render();
    }

    @Override
    public void onConnectionState(ServerConnection.State state) {
        if (state == ServerConnection.State.CONNECTED) {
            catalogFailed = false;
            walletOpenFailed = false;
        } else {
            hideDetailOverlay();
        }
        runOnUiThread(this::render);
    }

    @Override
    public void onIdentityReset() {
        catalogFailed = false;
        walletOpenFailed = false;
        hideDetailOverlay();
        runOnUiThread(this::render);
    }

    @Override
    public void onMessage(String type, JSONObject message) {
        if ("welcome".equals(type)) {
            catalogFailed = false;
            walletOpenFailed = false;
            runOnUiThread(this::render);
        } else if ("ai_models".equals(type)) {
            catalogFailed = false;
            runOnUiThread(this::render);
        } else if ("ai_wallet".equals(type)) {
            walletOpenFailed = false;
            runOnUiThread(this::render);
        } else if ("error".equals(type)) {
            String request = message != null ? message.optString("request") : "";
            if ("ai_wallet_open".equals(request)) {
                walletOpenFailed = true;
                runOnUiThread(this::render);
            } else if ("list_ai_models".equals(request)) {
                catalogFailed = true;
                runOnUiThread(this::render);
            }
        }
    }

    private void render() {
        if (isFinishing() || isDestroyed()) return;

        AiConnection conn = AiConnection.get(this);
        ServerConnection sConn = ServerConnection.get(this);

        boolean connected = sConn.state() == ServerConnection.State.CONNECTED;
        boolean walletAllowed = conn != null && conn.session.isWalletAllowed();
        boolean walletReady = conn != null && conn.session.isReady();

        ModelInfo.CatalogResponse catalog = conn != null ? conn.wallet.getLastCatalogResponse() : null;
        List<CredentialSummary> credentials = conn != null ? conn.wallet.getCredentials() : null;

        boolean catalogMissingOrFailed = (catalog == null || catalog.models == null || catalog.models.isEmpty()) || catalogFailed;

        AiCodexState.RetryAction retryAction = AiCodexState.evaluateRetryAction(
                connected, walletAllowed, walletReady, catalogMissingOrFailed, walletOpenFailed);

        // 1. 상태 배너 및 재시도 버튼 설정 (R1)
        if (!connected) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(R.string.ai_codex_status_connection_required);
            retryButton.setVisibility(View.GONE);
        } else if (catalogFailed) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(R.string.ai_codex_error_catalog);
            retryButton.setVisibility(View.VISIBLE);
        } else if (walletOpenFailed) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(conn != null ? conn.session.statusText() : getString(R.string.ai_codex_status_wallet_pending));
            retryButton.setVisibility(View.VISIBLE);
        } else if (!walletAllowed) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(conn != null ? conn.session.statusText() : getString(R.string.ai_codex_status_login_required));
            retryButton.setVisibility(View.GONE);
        } else if (!walletReady) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(conn != null ? conn.session.statusText() : getString(R.string.ai_codex_status_wallet_pending));
            retryButton.setVisibility(View.GONE);
        } else {
            bannerView.setVisibility(View.GONE);
            retryButton.setVisibility(View.GONE);
        }

        // 2. 모델 카드 렌더링
        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(
                catalog, credentials, connected, walletAllowed, walletReady);

        modelsContainer.removeAllViews();
        if (rows.isEmpty()) {
            emptyModelsView.setVisibility(View.VISIBLE);
            if (catalogFailed) {
                emptyModelsView.setText(R.string.ai_codex_error_catalog);
            } else if (catalog == null) {
                emptyModelsView.setText(connected ? R.string.ai_codex_loading : R.string.ai_codex_status_connection_required);
            } else {
                emptyModelsView.setText(R.string.ai_codex_empty_models);
            }
        } else {
            emptyModelsView.setVisibility(View.GONE);
            renderModelCards(rows);
        }

        // 3. 열려있는 상세 팝업 오버레이 동기화 및 무효화 (R2)
        if (overlayContainer.getVisibility() == View.VISIBLE && selectedModelKey != null) {
            AiCodexState.ModelRow updatedRow = AiCodexState.findUpdatedModelRow(rows, selectedModelKey, connected);
            if (updatedRow != null) {
                showDetailOverlay(updatedRow);
            } else {
                hideDetailOverlay();
            }
        }

        // 4. 페르소나 안내 렌더링
        renderPersonas();
    }

    private void renderModelCards(List<AiCodexState.ModelRow> rows) {
        boolean isWide = getResources().getConfiguration().screenWidthDp >= 720;

        if (isWide) {
            // 2열 그리드 배치
            for (int i = 0; i < rows.size(); i += 2) {
                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                View card1 = createModelCardView(rows.get(i));
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
                lp1.setMargins(0, 0, dp(6), dp(8));
                rowLayout.addView(card1, lp1);

                if (i + 1 < rows.size()) {
                    View card2 = createModelCardView(rows.get(i + 1));
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
                    lp2.setMargins(dp(6), 0, 0, dp(8));
                    rowLayout.addView(card2, lp2);
                } else {
                    View placeholder = new View(this);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
                    lp2.setMargins(dp(6), 0, 0, dp(8));
                    rowLayout.addView(placeholder, lp2);
                }
                modelsContainer.addView(rowLayout);
            }
        } else {
            // 1열 배치
            for (AiCodexState.ModelRow row : rows) {
                View card = createModelCardView(row);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, dp(8));
                modelsContainer.addView(card, lp);
            }
        }
    }

    private View createModelCardView(AiCodexState.ModelRow row) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(54));
        int pad = dp(10);
        card.setPadding(pad, pad, pad, pad);

        Drawable bg = PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE);
        if (bg != null) {
            card.setBackground(bg);
        } else {
            card.setBackgroundColor(0xFF14202A);
        }

        // 브랜드 아이콘
        ImageView iconView = AiBrandIcon.view(this, row.model.iconKey);
        int iconSize = dp(36);
        card.addView(iconView, new LinearLayout.LayoutParams(iconSize, iconSize));

        // 텍스트 정보 (이름, 공급자)
        LinearLayout infoLayout = new LinearLayout(this);
        infoLayout.setOrientation(LinearLayout.VERTICAL);
        infoLayout.setPadding(dp(10), 0, dp(6), 0);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        infoLayout.setLayoutParams(infoLp);

        TextView nameView = new TextView(this);
        nameView.setText(row.model.label);
        nameView.setTextColor(0xFFECEFF1);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nameView.setMaxLines(2);
        PixelUi.boldText(nameView);
        infoLayout.addView(nameView);

        TextView providerView = new TextView(this);
        providerView.setText(formatProviderDisplayName(row.model.provider));
        providerView.setTextColor(0xFF8AA4BE);
        providerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        infoLayout.addView(providerView);

        card.addView(infoLayout);

        // 상태 배지
        TextView badgeView = new TextView(this);
        badgeView.setText(formatBadgeText(row.state));
        badgeView.setTextColor(formatBadgeColor(row.state));
        badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        PixelUi.boldText(badgeView);
        badgeView.setGravity(Gravity.CENTER);
        badgeView.setPadding(dp(8), dp(4), dp(8), dp(4));
        card.addView(badgeView);

        // 터치 시 상세 팝업 표시
        card.setClickable(true);
        card.setOnClickListener(v -> showDetailOverlay(row));

        return card;
    }

    private void renderPersonas() {
        personasContainer.removeAllViews();
        AiPersona[] personas = AiPersona.values();
        boolean isWide = getResources().getConfiguration().screenWidthDp >= 720;

        if (isWide) {
            for (int i = 0; i < personas.length; i += 2) {
                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                View card1 = createPersonaCardView(personas[i]);
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
                lp1.setMargins(0, 0, dp(6), dp(8));
                rowLayout.addView(card1, lp1);

                if (i + 1 < personas.length) {
                    View card2 = createPersonaCardView(personas[i + 1]);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
                    lp2.setMargins(dp(6), 0, 0, dp(8));
                    rowLayout.addView(card2, lp2);
                }
                personasContainer.addView(rowLayout);
            }
        } else {
            for (AiPersona p : personas) {
                View card = createPersonaCardView(p);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, dp(8));
                personasContainer.addView(card, lp);
            }
        }
    }

    private View createPersonaCardView(AiPersona persona) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumHeight(dp(54));

        Drawable bg = PixelUi.panel(getResources(), PixelUi.PanelTone.BLACK);
        if (bg != null) {
            card.setBackground(bg);
        } else {
            card.setBackgroundColor(0xFF14202A);
        }

        // 페르소나 이름
        TextView nameView = new TextView(this);
        nameView.setText(persona.label);
        nameView.setTextColor(0xFFECEFF1);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        PixelUi.boldText(nameView);
        card.addView(nameView);

        // 성향 요약
        TextView summaryView = new TextView(this);
        summaryView.setText(persona.summary);
        summaryView.setTextColor(0xFF8AA4BE);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        summaryView.setPadding(0, dp(2), 0, dp(4));
        card.addView(summaryView);

        // 대표 대사 예시
        TextView greetingView = new TextView(this);
        greetingView.setText(getString(R.string.ai_codex_persona_quote_format, getPersonaGreeting(persona)));
        greetingView.setTextColor(0xFF64B5F6);
        greetingView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        card.addView(greetingView);

        return card;
    }

    private String getPersonaGreeting(AiPersona persona) {
        switch (persona) {
            case BLUFFER: return getString(R.string.ai_codex_greeting_bluffer);
            case DETECTIVE: return getString(R.string.ai_codex_greeting_detective);
            case TRICKSTER: return getString(R.string.ai_codex_greeting_trickster);
            case BALANCED:
            default: return getString(R.string.ai_codex_greeting_balanced);
        }
    }

    private void showDetailOverlay(AiCodexState.ModelRow row) {
        selectedModelKey = row != null && row.model != null ? row.model.key : null;
        overlayContainer.removeAllViews();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        int pad = dp(18);
        box.setPadding(pad, pad, pad, pad);

        Drawable bg = PixelUi.panel(getResources(), PixelUi.PanelTone.GOLD);
        if (bg != null) {
            box.setBackground(bg);
        } else {
            box.setBackgroundColor(0xFF14202A);
        }

        // 헤더: 로고 + 모델명
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(AiBrandIcon.view(this, row.model.iconKey), new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView title = new TextView(this);
        title.setText(row.model.label);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setPadding(dp(10), 0, 0, 0);
        PixelUi.boldText(title);
        head.addView(title);
        box.addView(head);

        // 내용
        TextView details = new TextView(this);
        details.setTextColor(0xFFB0BEC5);
        details.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        details.setPadding(0, dp(12), 0, dp(12));
        details.setLineSpacing(dp(3), 1.0f);

        String sb = "• 접속 방식: " + formatProviderDisplayName(row.model.provider) + "\n" +
                "• 모델 식별자: " + row.model.key + "\n" +
                "• 현재 상태: " + formatBadgeText(row.state) + "\n" +
                "• 추론(Reasoning): " + (row.model.supportsReasoning ? "지원" : "기본") + "\n" +
                "• 분류 티어: " + row.model.tier;
        details.setText(sb);
        box.addView(details);

        // 하단 버튼들
        LinearLayout btnBar = new LinearLayout(this);
        btnBar.setOrientation(LinearLayout.HORIZONTAL);
        btnBar.setGravity(Gravity.END);

        View btnSettings = createButton(getString(R.string.ai_codex_detail_to_settings), PixelUi.Tone.BLUE, v -> {
            hideDetailOverlay();
            startActivity(new Intent(this, AiSettingsActivity.class));
        });
        btnSettings.setMinimumHeight(dp(48));
        btnBar.addView(btnSettings);

        View btnClose = createButton(getString(R.string.ai_codex_detail_close), PixelUi.Tone.WHITE, v -> hideDetailOverlay());
        btnClose.setMinimumHeight(dp(48));
        btnClose.setMinimumWidth(dp(72));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.setMargins(dp(8), 0, 0, 0);
        btnBar.addView(btnClose, closeLp);

        box.addView(btnBar);

        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                dp(420), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlayContainer.addView(box, boxLp);
        overlayContainer.setVisibility(View.VISIBLE);
    }

    private void hideDetailOverlay() {
        selectedModelKey = null;
        overlayContainer.setVisibility(View.GONE);
        overlayContainer.removeAllViews();
    }



    private String formatProviderDisplayName(String provider) {
        if (provider == null) return "";
        switch (provider.toLowerCase(Locale.ROOT)) {
            case "gemini": return "Google AI Studio (Gemini)";
            case "vertex": return "Google Cloud Vertex AI";
            case "openai": return "OpenAI";
            case "anthropic": return "Anthropic";
            default: return provider;
        }
    }

    private String formatBadgeText(AiCodexState.AccessState state) {
        switch (state) {
            case AVAILABLE: return getString(R.string.ai_codex_status_available);
            case CONNECTION_REQUIRED: return getString(R.string.ai_codex_status_connection_required);
            case LOGIN_REQUIRED: return getString(R.string.ai_codex_status_login_required);
            case WALLET_PENDING: return getString(R.string.ai_codex_status_wallet_pending);
            case NEEDS_MODEL: return getString(R.string.ai_codex_status_needs_model);
            case CREDENTIAL_ERROR: return getString(R.string.ai_codex_status_credential_error);
            case NEEDS_KEY:
            default: return getString(R.string.ai_codex_status_needs_key);
        }
    }

    private int formatBadgeColor(AiCodexState.AccessState state) {
        switch (state) {
            case AVAILABLE: return 0xFF2ECC71; // 초록
            case CONNECTION_REQUIRED:
            case CREDENTIAL_ERROR: return 0xFFE74C3C; // 빨강
            case LOGIN_REQUIRED: return 0xFF3498DB; // 파랑
            case WALLET_PENDING: return 0xFFF39C12; // 주황
            case NEEDS_MODEL: return 0xFFF1C40F; // 노랑
            case NEEDS_KEY:
            default: return 0xFF90A4AE; // 회색
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
