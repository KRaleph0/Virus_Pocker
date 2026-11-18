package com.viruspoker.ai.codex;

import android.content.Intent;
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
 * 공급자별 고정 지원 모델(6종)과 내 지갑 인증 정보의 연결 상태를 확인하는 AI 연결 현황 화면.
 */
public final class AiCodexActivity extends AppCompatActivity
        implements AiWalletManager.Listener, ServerConnection.Listener {

    private FrameLayout rootLayout;
    private LinearLayout modelsContainer;
    private TextView defaultConnSummaryView;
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

        // 1. 상단 바 (뒤로가기, 타이틀, AI 설정) - 56dp 높이 및 48dp 터치 타겟 보장
        contentRoot.addView(createTopBar());

        // 2. 스크롤 본문
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        scrollView.setLayoutParams(scrollLp);

        LinearLayout scrollBody = new LinearLayout(this);
        scrollBody.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(14);
        int padV = dp(8);
        scrollBody.setPadding(padH, padV, padH, dp(12));

        // 안내 배너
        TextView noticeView = new TextView(this);
        noticeView.setText(R.string.ai_codex_notice);
        noticeView.setTextColor(0xFF8AA4BE);
        noticeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        PixelUi.boldText(noticeView);
        noticeView.setPadding(0, 0, 0, dp(3));
        scrollBody.addView(noticeView);

        defaultConnSummaryView = new TextView(this);
        defaultConnSummaryView.setTextColor(0xFFFFD54F);
        defaultConnSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        PixelUi.boldText(defaultConnSummaryView);
        defaultConnSummaryView.setPadding(0, 0, 0, dp(4));
        scrollBody.addView(defaultConnSummaryView);

        bannerView = new TextView(this);
        bannerView.setVisibility(View.GONE);
        bannerView.setTextColor(0xFFFFCC80);
        bannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        bannerView.setPadding(0, 0, 0, dp(4));
        scrollBody.addView(bannerView);

        // 재시도 버튼
        retryButton = createButton(getString(R.string.ai_codex_retry), PixelUi.Tone.WHITE, v -> handleRetry());
        retryButton.setVisibility(View.GONE);
        scrollBody.addView(retryButton);

        // 섹션: 공급자별 지원 모델 및 연결 상태
        TextView sectionModels = new TextView(this);
        sectionModels.setText(R.string.ai_codex_section_models);
        sectionModels.setTextColor(0xFFECEFF1);
        sectionModels.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        PixelUi.boldText(sectionModels);
        sectionModels.setPadding(0, dp(3), 0, dp(5));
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
        render();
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

        // 뒤로가기 버튼 (48dp 터치 영역 및 접근성 설명)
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
        ServerConnection.get(this).addListener(this);

        if (!requestedCatalogOnStart) {
            requestedCatalogOnStart = true;
            ServerConnection.get(this).sendJson(AiProtocolMessages.listAiModels());
        }
    }

    @Override
    protected void onStop() {
        ServerConnection.get(this).removeListener(this);
        AiConnection conn = AiConnection.get(this);
        if (conn != null) {
            conn.wallet.removeListener(this);
        }
        super.onStop();
    }

    private void handleRetry() {
        AiConnection ac = AiConnection.get(this);
        ServerConnection sc = ServerConnection.get(this);
        if (sc.state() != ServerConnection.State.CONNECTED) return;

        ModelInfo.CatalogResponse cat = ac != null ? ac.wallet.getLastCatalogResponse() : null;
        boolean catMissing = (cat == null || cat.models == null || cat.models.isEmpty()) || catalogFailed;
        boolean canRetryWal = ac != null && ac.session.canRetryWalletOpen();

        AiCodexState.RetryAction action = AiCodexState.evaluateRetryAction(
                true, canRetryWal, catMissing);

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

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        runOnUiThread(this::render);
    }

    private void render() {
        if (isFinishing() || isDestroyed()) return;

        AiConnection conn = AiConnection.get(this);
        ServerConnection sConn = ServerConnection.get(this);

        boolean connected = sConn.state() == ServerConnection.State.CONNECTED;
        boolean walletAllowed = conn != null && conn.session.isWalletAllowed();
        boolean walletReady = conn != null && conn.session.isReady();
        boolean canRetryWallet = conn != null && conn.session.canRetryWalletOpen();

        ModelInfo.CatalogResponse catalog = conn != null ? conn.wallet.getLastCatalogResponse() : null;
        List<CredentialSummary> credentials = conn != null ? conn.wallet.getCredentials() : null;

        boolean catalogMissingOrFailed = (catalog == null || catalog.models == null || catalog.models.isEmpty()) || catalogFailed;

        AiCodexState.RetryAction retryAction = AiCodexState.evaluateRetryAction(
                connected, canRetryWallet, catalogMissingOrFailed);

        // 1. 상태 배너 및 재시도 버튼 설정
        if (!connected) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(R.string.ai_codex_status_connection_required);
            retryButton.setVisibility(View.GONE);
        } else if (catalogFailed) {
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setText(R.string.ai_codex_error_catalog);
            retryButton.setVisibility(View.VISIBLE);
        } else if (canRetryWallet) {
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

        // 2. 기본 연결 요약 및 모델 카드 목록 계산·렌더링
        CredentialSummary.WalletResponse walletResp = conn != null ? conn.wallet.getLastWalletResponse() : null;
        int credCount = credentials != null ? credentials.size() : 0;
        CredentialSummary.ConnectionOption activeDefault =
                (walletResp != null && walletResp.defaultConnection != null)
                        ? walletResp.resolveDefaultConnection(catalog)
                        : null;
        String defaultSummary;
        if (walletResp != null && walletResp.defaultConnection != null) {
            defaultSummary = activeDefault != null ? activeDefault.chipLabel() : "다시 선택 필요";
        } else {
            defaultSummary = "미지정";
        }
        String defaultModelKey = activeDefault != null ? activeDefault.modelKey : null;
        defaultConnSummaryView.setText("등록된 키: " + credCount + "개  |  기본 AI 모델: " + defaultSummary);

        List<AiCodexState.ModelRow> rows = AiCodexState.computeExposedRows(
                catalog, credentials, connected, walletAllowed, walletReady);

        modelsContainer.removeAllViews();
        if (rows.isEmpty()) {
            emptyModelsView.setVisibility(View.VISIBLE);
            if (catalogMissingOrFailed) {
                emptyModelsView.setText(R.string.ai_codex_error_catalog);
            } else {
                emptyModelsView.setText(R.string.ai_codex_empty_models);
            }
        } else {
            emptyModelsView.setVisibility(View.GONE);
            renderModelRows(rows, defaultModelKey);
        }

        // 3. 열린 상세 팝업 실시간 동기화
        if (selectedModelKey != null && overlayContainer.getVisibility() == View.VISIBLE) {
            AiCodexState.ModelRow updatedRow = AiCodexState.findUpdatedModelRow(rows, selectedModelKey, connected);
            if (updatedRow != null) {
                showDetailOverlay(updatedRow);
            } else {
                hideDetailOverlay();
            }
        }
    }

    private void renderModelRows(List<AiCodexState.ModelRow> rows, String defaultModelKey) {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        int columns = widthDp >= 580 ? 3 : widthDp >= 440 ? 2 : 1;
        int count = rows.size();

        for (int i = 0; i < count; i += columns) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(0, 0, 0, dp(6));
            rowLayout.setLayoutParams(rowLp);

            for (int c = 0; c < columns; c++) {
                int idx = i + c;
                if (idx < count) {
                    AiCodexState.ModelRow item = rows.get(idx);
                    boolean isDefault = defaultModelKey != null && defaultModelKey.equals(item.model.key);
                    rowLayout.addView(createModelCard(item, isDefault));
                } else {
                    View placeholder = new View(this);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, 1, 1.0f);
                    plp.setMargins(dp(4), 0, dp(4), 0);
                    placeholder.setLayoutParams(plp);
                    rowLayout.addView(placeholder);
                }
            }

            modelsContainer.addView(rowLayout);
        }
    }

    private View createModelCard(AiCodexState.ModelRow row, boolean isDefault) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        card.setLayoutParams(lp);

        Drawable bg = PixelUi.panel(getResources(),
                row.state == AiCodexState.AccessState.AVAILABLE ? PixelUi.PanelTone.GOLD : PixelUi.PanelTone.BLACK);
        if (bg != null) {
            card.setBackground(bg);
        } else {
            card.setBackgroundColor(0xFF14202A);
        }
        int pad = dp(9);
        card.setPadding(pad, dp(8), pad, dp(8));
        card.setClickable(true);
        card.setFocusable(true);

        // 상단 행: 브랜드 아이콘 + 모델 라벨
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(AiBrandIcon.view(this, row.model.iconKey), new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView labelView = new TextView(this);
        labelView.setText(row.model.label);
        labelView.setTextColor(0xFFFFFFFF);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        PixelUi.boldText(labelView);
        labelView.setPadding(dp(7), 0, 0, 0);
        labelView.setMaxLines(2);
        labelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(labelView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        card.addView(top);

        // 공급자 표시명 (Google AI Studio vs Vertex AI 구분 명확화)
        TextView keyView = new TextView(this);
        keyView.setText(formatProviderDisplayName(row.model.provider));
        keyView.setTextColor(0xFF8AA4BE);
        keyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        keyView.setPadding(0, dp(4), 0, dp(4));
        keyView.setSingleLine(true);
        keyView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(keyView);

        // 하단 행: 상태 배지 + 기본 모델 태그
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);
        bottomRow.setPadding(0, dp(1), 0, 0);

        TextView badge = new TextView(this);
        badge.setText(formatModelBadgeText(row));
        badge.setTextColor(formatBadgeColor(row.state));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        PixelUi.boldText(badge);
        bottomRow.addView(badge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        if (isDefault) {
            TextView defaultTag = new TextView(this);
            defaultTag.setText(R.string.ai_codex_badge_default);
            defaultTag.setTextColor(0xFFFFD54F);
            defaultTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            PixelUi.boldText(defaultTag);
            defaultTag.setPadding(dp(6), 0, 0, 0);
            bottomRow.addView(defaultTag);
        }

        card.addView(bottomRow);

        card.setOnClickListener(v -> showDetailOverlay(row));
        return card;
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
        boolean needsModelNotice = row.state == AiCodexState.AccessState.NEEDS_MODEL;
        details.setPadding(0, dp(12), 0, needsModelNotice ? dp(6) : dp(12));
        details.setLineSpacing(dp(3), 1.0f);

        String sb = "• 공급자: " + formatProviderDisplayName(row.model.provider) + "\n" +
                "• 모델 식별자: " + row.model.key + "\n" +
                "• 연결 상태: " + formatModelBadgeText(row);
        if (!row.model.availabilityNote.isEmpty()) {
            sb += "\n\n" + row.model.availabilityNote;
        }
        details.setText(sb);
        box.addView(details);

        if (needsModelNotice) {
            TextView noticeView = new TextView(this);
            noticeView.setTextColor(0xFFF1C40F);
            noticeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            noticeView.setLineSpacing(dp(2), 1.0f);
            noticeView.setPadding(0, 0, 0, dp(12));
            PixelUi.boldText(noticeView);
            String noticeText = getString(R.string.ai_codex_detail_model_notice);
            noticeView.setText(getString(R.string.ai_codex_detail_notice_format, noticeText));
            box.addView(noticeView);
        }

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

        ScrollView detailScroll = new ScrollView(this);
        detailScroll.setFillViewport(false);
        detailScroll.addView(box);
        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                dp(420), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        boxLp.setMargins(dp(16), dp(16), dp(16), dp(16));
        overlayContainer.addView(detailScroll, boxLp);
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
            case "gemini": return "Google AI Studio · API 키";
            case "vertex": return "Vertex AI · 서비스 계정";
            case "openai": return "OpenAI · API 키";
            case "anthropic": return "Anthropic · API 키";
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

    private String formatModelBadgeText(AiCodexState.ModelRow row) {
        return formatBadgeText(row.state);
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
