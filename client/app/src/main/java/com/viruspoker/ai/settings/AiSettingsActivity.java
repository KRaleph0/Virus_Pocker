package com.viruspoker.ai.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.R;
import com.viruspoker.ai.model.ModelInfo;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.game.PixelUi;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.net.ServerConnection;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ArrayList;

/**
 * 설정 &gt; AI 연결 화면 액티비티 (4-3 단계).
 *
 * <h3>주요 기능 (명세 6.1~6.6, 11장)</h3>
 * <ul>
 *   <li>{@code FLAG_SECURE}를 적용하여 API 키 입력 중 화면 캡처 및 녹화를 차단한다.</li>
 *   <li>키 붙여넣기 시 공급자·추천 대표 모델·무료/기본 한도를 즉시 감지해 안내하고,
 *       <b>[원탭 연결 및 모델 탐색]</b> 버튼 한 번으로 등록할 수 있다.</li>
 *   <li>전송 즉시 비밀 값 입력 칸을 비워 평문이 화면이나 메모리에 남지 않게 한다.</li>
 *   <li>Storage Access Framework 파일 선택기로 Vertex AI 서비스 계정 {@code .json} 파일을 불러올 수 있다.</li>
 *   <li>등록된 인증 정보별로 <b>[모델 직접 검증(Probe)]</b>, <b>[연결 확인]</b>,
 *       <b>[별칭·한도 수정]</b>, <b>[삭제]</b> 기능을 제공한다.</li>
 * </ul>
 */
public final class AiSettingsActivity extends AppCompatActivity implements AiSettingsController.View, ServerConnection.Listener {

    private static final int REQ_OPEN_VERTEX_JSON = 4301;
    private static final int MAX_JSON_FILE_BYTES = 64 * 1024;

    private static final int COLOR_BG_OUTER = 0xFF0B1014;
    private static final int COLOR_BG_PANEL = 0xFF14202A;
    private static final int COLOR_BG_CARD = 0xFF1B2B38;
    private static final int COLOR_TEXT = 0xFFECEFF1;
    private static final int COLOR_TEXT_DIM = 0xFFB0BEC5;
    private static final int COLOR_HINT = 0xFFFFD54F;
    private static final int COLOR_GOOD = 0xFF69F0AE;
    private static final int COLOR_DANGER = 0xFFFF5252;
    private static final int COLOR_ACCENT_BLUE = 0xFF1565C0;

    private ServerConnection connection;
    private AiConnection aiConnection;

    private AiWalletManager walletManager;
    private AiSettingsController controller;

    private TextView statusBannerView;
    private TextView keyLossNoticeView;
    private TextView accountNoticeView;
    private Button migrationButton;
    private EditText secretInput;
    private TextView detectionBadgeView;
    private EditText aliasInput;
    private EditText locationInput;
    private LinearLayout providerChipGroup;
    private LinearLayout presetChipGroup;
    private LinearLayout credentialsContainer;

    private String selectedProvider = "auto";
    private CredentialSummary.LimitsConfig selectedCustomLimits = null;
    private ModelInfo.CatalogResponse currentCatalog = null;

    private static final String[][] PROVIDER_OPTIONS = {
            {"auto", "자동 감지"},
            {"gemini", "Gemini (AI Studio)"},
            {"vertex", "Vertex AI (GCP)"},
            {"openai", "OpenAI"},
            {"anthropic", "Anthropic"}
    };

    private static final Object[][] DEFAULT_PRESETS = {
            {"gemini_free", "AI Studio 무료 (10/250/40)", 10, 250, 40, 8},
            {"gemini_paid", "AI Studio 유료 (60/2000/100)", 60, 2000, 100, 8},
            {"vertex_default", "Vertex AI 기본 (15/300/50)", 15, 300, 50, 0},
            {"openai_default", "OpenAI 기본 (30/500/60)", 30, 500, 60, 0},
            {"anthropic_default", "Anthropic 기본 (20/500/60)", 20, 500, 60, 0}
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 명세 6.6: API 키·인증 정보 화면 캡처 및 화면 녹화 방지
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
        );

        connection = ServerConnection.get(this);
        aiConnection = AiConnection.get(this);
        walletManager = aiConnection.wallet;
        controller = new AiSettingsController(walletManager, aiConnection.session, this);
        controller.useExternalSession();

        setContentView(buildRootLayout());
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

    @Override protected void onStart() {
        super.onStart();
        controller.attachView(this);
        connection.addListener(this);
        aiConnection.session.synchronize();
        showStatusMessage(aiConnection.session.statusText());
    }

    @Override protected void onStop() {
        connection.removeListener(this);
        controller.detachView();
        clearSecretInputImmediately();
        super.onStop();
    }

    @Override public void onConnectionState(ServerConnection.State state) {
        showStatusMessage(aiConnection.session.statusText());
    }

    @Override public void onMessage(String type, JSONObject message) {
        if (type.startsWith("ai_") || "error".equals(type)) controller.handleServerMessage(message.toString());
    }

    @Override
    protected void onDestroy() {
        if (controller != null) {
            controller.detachView();
        }
        if (secretInput != null) {
            secretInput.setText("");
        }
        super.onDestroy();
    }

    // ---- 레이아웃 구성 (PixelUi 스타일 연동) ----

    private View buildRootLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG_OUTER);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        // 1. 상단 헤더 바
        root.addView(buildHeaderBar());

        // 2. 상태/오류 배너 및 키 유실 복구 배너
        statusBannerView = makeText("", 12, COLOR_HINT, false);
        statusBannerView.setVisibility(View.GONE);
        statusBannerView.setPadding(dp(10), dp(6), dp(10), dp(6));
        statusBannerView.setBackground(roundedBox(0xFF1E2D38, COLOR_HINT, dp(6)));
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bannerLp.bottomMargin = dp(8);
        root.addView(statusBannerView, bannerLp);

        keyLossNoticeView = makeText(
                "기기 보안 키가 유실되어 이 기기의 이전 키를 복원할 수 없습니다. 계정에 이미 저장한 AI 키는 로그인 후 그대로 사용할 수 있습니다.",
                12, COLOR_DANGER, false
        );
        keyLossNoticeView.setVisibility(View.GONE);
        keyLossNoticeView.setPadding(dp(10), dp(8), dp(10), dp(8));
        keyLossNoticeView.setBackground(roundedBox(0xFF2C1518, COLOR_DANGER, dp(6)));
        root.addView(keyLossNoticeView, bannerLp);

        // 3. 스크롤 영역 (원탭 빠른 연결 패널 + 등록된 인증 정보 목록)
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        accountNoticeView = makeText("Google 계정에 저장됩니다. 같은 서버에서 로그인하면 다른 기기에서도 사용할 수 있습니다.", 12, COLOR_TEXT_DIM, false);
        accountNoticeView.setPadding(dp(4), dp(8), dp(4), dp(8));
        accountNoticeView.setVisibility(View.GONE);
        content.addView(accountNoticeView);
        migrationButton = new Button(this);
        migrationButton.setText(com.viruspoker.R.string.ai_import_legacy_credentials);
        migrationButton.setVisibility(View.GONE);
        migrationButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("기존 AI 키 가져오기")
                .setMessage("이 기기에 등록했던 AI 키를 현재 로그인한 Google 계정에 저장합니다. 가져온 뒤에는 다른 계정으로 다시 가져올 수 없습니다.")
                .setNegativeButton("취소", null)
                .setPositiveButton("가져오기", (dialog, which) -> {
                    try {
                        aiConnection.session.sendJson(walletManager.buildLegacyMigrationMessage());
                        showStatusMessage("기존 AI 키를 가져오는 중…");
                    } catch (RuntimeException ignored) {
                        showError("기존 AI 키를 가져오지 못했습니다. 연결 상태와 기기 키를 확인해 주세요.");
                    }
                }).show());
        content.addView(migrationButton);

        content.addView(buildQuickSetupCard());

        TextView listHeader = makeText("등록된 AI 인증 정보 (지갑)", 15, COLOR_TEXT, true);
        LinearLayout.LayoutParams lhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lhLp.topMargin = dp(14);
        lhLp.bottomMargin = dp(6);
        content.addView(listHeader, lhLp);

        credentialsContainer = new LinearLayout(this);
        credentialsContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(credentialsContainer);

        renderEmptyCredentialsPlaceholder();

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));
        return root;
    }

    private View buildHeaderBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(10);
        bar.setLayoutParams(lp);

        Button backBtn = makePixelButton("← 닫기", PixelUi.Tone.WHITE);
        backBtn.setOnClickListener(v -> finish());
        bar.addView(backBtn);
        Button retry = makePixelButton("지갑 다시 연결", PixelUi.Tone.WHITE);
        retry.setOnClickListener(v -> {
            aiConnection.session.synchronize();
            showStatusMessage(aiConnection.session.statusText());
        });
        bar.addView(retry);

        TextView title = makeText("AI 연결 · 지갑 설정", 18, COLOR_TEXT, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        titleLp.leftMargin = dp(12);
        bar.addView(title, titleLp);

        TextView secBadge = makeText("🔒 암호화 저장 · 캡처 차단됨", 11, COLOR_GOOD, false);
        bar.addView(secBadge);
        return bar;
    }

    private View buildQuickSetupCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        card.setPadding(pad, pad, pad, pad);
        if (!PixelUi.apply(card, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE))) {
            card.setBackground(roundedBox(COLOR_BG_PANEL, COLOR_ACCENT_BLUE, dp(8)));
        }

        TextView title = makeText("⚡ 원탭 빠른 AI 연결 추가", 15, COLOR_HINT, true);
        card.addView(title);

        TextView desc = makeText(
                "API 키를 붙여넣거나 Vertex AI 서비스 계정 JSON 파일을 불러오면 공급자와 추천 모델을 자동으로 감지합니다. "
                        + "전송 즉시 입력 칸은 비워지며 서버에는 암호화된 키만 저장됩니다.",
                11, COLOR_TEXT_DIM, false
        );
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        descLp.topMargin = dp(4);
        descLp.bottomMargin = dp(8);
        card.addView(desc, descLp);

        // 비밀번호 형식 입력란 + JSON 파일 선택기 버튼
        LinearLayout secretRow = new LinearLayout(this);
        secretRow.setOrientation(LinearLayout.HORIZONTAL);
        secretRow.setGravity(Gravity.CENTER_VERTICAL);

        secretInput = new EditText(this);
        secretInput.setHint("API 키 붙여넣기 (AQ.…, AIza…, sk-…) 또는 JSON 파일 선택");
        secretInput.setHintTextColor(COLOR_TEXT_DIM);
        secretInput.setTextColor(COLOR_TEXT);
        secretInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        secretInput.setTypeface(PixelUi.regular(this));
        secretInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secretInput.setBackground(roundedBox(0xFF0B1014, 0xFF37474F, dp(6)));
        secretInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        secretInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                controller.onSecretInputChanged(s != null ? s.toString() : "");
            }
        });

        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        inputLp.rightMargin = dp(8);
        secretRow.addView(secretInput, inputLp);

        Button fileBtn = makePixelButton("📂 JSON 파일", PixelUi.Tone.PURPLE);
        fileBtn.setOnClickListener(v -> openVertexJsonFilePicker());
        secretRow.addView(fileBtn);
        card.addView(secretRow);

        // 실시간 자동 감지 배지
        detectionBadgeView = makeText("", 12, COLOR_GOOD, true);
        detectionBadgeView.setVisibility(View.GONE);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        badgeLp.topMargin = dp(6);
        card.addView(detectionBadgeView, badgeLp);

        // 별칭 및 Vertex 리전 입력 행
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        metaLp.topMargin = dp(8);
        metaRow.setLayoutParams(metaLp);

        aliasInput = new EditText(this);
        aliasInput.setHint("별칭 (선택, 최대 20자 — 예: 내 무료 키, GCP 크레딧)");
        aliasInput.setHintTextColor(COLOR_TEXT_DIM);
        aliasInput.setTextColor(COLOR_TEXT);
        aliasInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aliasInput.setTypeface(PixelUi.regular(this));
        aliasInput.setSingleLine(true);
        aliasInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SecretPatternDetector.MAX_ALIAS_LENGTH)});
        aliasInput.setBackground(roundedBox(0xFF0B1014, 0xFF37474F, dp(6)));
        aliasInput.setPadding(dp(10), dp(6), dp(10), dp(6));

        LinearLayout.LayoutParams aliasLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f
        );
        aliasLp.rightMargin = dp(8);
        metaRow.addView(aliasInput, aliasLp);

        locationInput = new EditText(this);
        locationInput.setHint("Vertex 리전 (기본 global)");
        locationInput.setHintTextColor(COLOR_TEXT_DIM);
        locationInput.setTextColor(COLOR_TEXT);
        locationInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        locationInput.setTypeface(PixelUi.regular(this));
        locationInput.setSingleLine(true);
        locationInput.setBackground(roundedBox(0xFF0B1014, 0xFF37474F, dp(6)));
        locationInput.setPadding(dp(10), dp(6), dp(10), dp(6));

        LinearLayout.LayoutParams locLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        metaRow.addView(locationInput, locLp);
        card.addView(metaRow);

        // 공급자 선택 칩 행
        HorizontalScrollView provScroll = new HorizontalScrollView(this);
        provScroll.setHorizontalScrollBarEnabled(false);
        providerChipGroup = new LinearLayout(this);
        providerChipGroup.setOrientation(LinearLayout.HORIZONTAL);
        rebuildProviderChips();
        provScroll.addView(providerChipGroup);
        LinearLayout.LayoutParams chipRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        chipRowLp.topMargin = dp(8);
        card.addView(provScroll, chipRowLp);

        // 한도 프리셋 선택 칩 행
        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        presetChipGroup = new LinearLayout(this);
        presetChipGroup.setOrientation(LinearLayout.HORIZONTAL);
        rebuildPresetChips();
        presetScroll.addView(presetChipGroup);
        card.addView(presetScroll, chipRowLp);
        TextView presetNotice = makeText(getString(R.string.ai_settings_preset_notice), 12, COLOR_TEXT_DIM, false);
        presetNotice.setPadding(0, dp(8), 0, 0);
        card.addView(presetNotice);

        // 원탭 등록 버튼 행
        LinearLayout submitRow = new LinearLayout(this);
        submitRow.setOrientation(LinearLayout.HORIZONTAL);
        submitRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        subLp.topMargin = dp(10);
        submitRow.setLayoutParams(subLp);

        Button registerBtn = makePixelButton("🚀 원탭 연결 및 모델 불러오기", PixelUi.Tone.BLUE);
        registerBtn.setOnClickListener(v -> {
            String rawSecret = secretInput.getText() != null ? secretInput.getText().toString() : "";
            String alias = aliasInput.getText() != null ? aliasInput.getText().toString() : "";
            String loc = locationInput.getText() != null ? locationInput.getText().toString() : "";
            boolean sent = controller.registerCredential(
                    rawSecret, alias, selectedProvider, loc, selectedCustomLimits
            );
            if (sent) {
                aliasInput.setText("");
            }
        });
        submitRow.addView(registerBtn);
        card.addView(submitRow);

        return card;
    }

    private void rebuildProviderChips() {
        providerChipGroup.removeAllViews();
        for (String[] opt : PROVIDER_OPTIONS) {
            final String code = opt[0];
            String label = opt[1];
            boolean active = code.equals(selectedProvider);
            TextView chip = makeChip(label, active);
            chip.setOnClickListener(v -> {
                selectedProvider = code;
                rebuildProviderChips();
            });
            providerChipGroup.addView(chip);
        }
    }

    private void rebuildPresetChips() {
        presetChipGroup.removeAllViews();
        TextView autoChip = makeChip("자동 추천 한도", selectedCustomLimits == null);
        autoChip.setOnClickListener(v -> {
            selectedCustomLimits = null;
            rebuildPresetChips();
        });
        presetChipGroup.addView(autoChip);

        for (Object[] p : DEFAULT_PRESETS) {
            final String key = (String) p[0];
            String label = (String) p[1];
            final int rpm = (Integer) p[2];
            final int rpd = (Integer) p[3];
            final int perGame = (Integer) p[4];
            final int resetHour = (Integer) p[5];
            boolean active = selectedCustomLimits != null && key.equals(selectedCustomLimits.preset);
            TextView chip = makeChip(label, active);
            chip.setOnClickListener(v -> {
                selectedCustomLimits = new CredentialSummary.LimitsConfig(key, rpm, rpd, perGame, resetHour);
                rebuildPresetChips();
            });
            presetChipGroup.addView(chip);
        }
    }

    // ---- 파일 선택기 (Vertex AI 서비스 계정 JSON) ----

    private void openVertexJsonFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        String[] mimeTypes = {"application/json", "text/plain", "application/octet-stream"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        try {
            startActivityForResult(intent, REQ_OPEN_VERTEX_JSON);
        } catch (Exception e) {
            showError("파일 선택기를 열 수 없습니다.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_VERTEX_JSON && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                loadVertexJsonFromUri(uri);
            }
        }
    }

    private void loadVertexJsonFromUri(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                showError("선택한 파일을 읽을 수 없습니다.");
                return;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > MAX_JSON_FILE_BYTES) {
                    showError("서비스 계정 JSON 파일 크기가 너무 큽니다 (최대 64KB).");
                    return;
                }
                out.write(buf, 0, read);
            }
            String jsonContent = new String(out.toByteArray(), StandardCharsets.UTF_8);
            secretInput.setText(jsonContent);
            selectedProvider = "vertex";
            rebuildProviderChips();
            showStatusMessage("서비스 계정 JSON을 불러왔습니다. [원탭 연결]을 눌러 등록하세요.");
        } catch (IOException e) {
            showError("파일을 읽는 중 오류가 발생했습니다.");
        }
    }

    // ---- 등록된 인증 정보 카드 렌더링 ----

    private void renderEmptyCredentialsPlaceholder() {
        credentialsContainer.removeAllViews();
        TextView empty = makeText(
                "아직 등록된 AI 인증 정보가 없습니다. 위에서 API 키를 붙여넣거나 Vertex JSON 파일을 선택해 원탭으로 등록해 보세요.",
                12, COLOR_TEXT_DIM, false
        );
        empty.setPadding(dp(12), dp(14), dp(12), dp(14));
        empty.setBackground(roundedBox(COLOR_BG_PANEL, 0xFF263238, dp(8)));
        credentialsContainer.addView(empty);
    }

    private View buildCredentialCard(CredentialSummary cred) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        card.setPadding(pad, pad, pad, pad);
        if (!PixelUi.apply(card, PixelUi.panel(getResources(), PixelUi.PanelTone.BLACK))) {
            card.setBackground(roundedBox(COLOR_BG_CARD, 0xFF37474F, dp(8)));
        }
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cardLp.bottomMargin = dp(10);
        card.setLayoutParams(cardLp);

        // 1행: 별칭 + 공급자 + 힌트 + 상태 배지
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = makeText(
                cred.alias + "  [" + cred.providerDisplayName() + " · " + cred.hint + "]",
                14, COLOR_TEXT, true
        );
        topRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ));

        boolean ok = cred.isOk();
        TextView statusBadge = makeText(
                ok ? "● 정상" : "▲ 확인 필요 (" + cred.status + ")",
                11, ok ? COLOR_GOOD : COLOR_DANGER, true
        );
        topRow.addView(statusBadge);
        card.addView(topRow);

        // 2행: 사용 가능 모델 목록
        List<ModelInfo> models = cred.resolveModels(currentCatalog);
        StringBuilder modelSb = new StringBuilder(("vertex".equals(cred.provider) ? "연결된 모델 (" : "사용 가능 모델 (")
                + models.size() + "개): ");
        if (models.isEmpty()) {
            modelSb.append("없음 ([모델 직접 검증]으로 추가 가능)");
        } else {
            for (int i = 0; i < models.size(); i++) {
                if (i > 0) modelSb.append(", ");
                ModelInfo m = models.get(i);
                modelSb.append(m.label);
            }
        }
        TextView modelsTv = makeText(modelSb.toString(), 12, COLOR_HINT, false);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        mLp.topMargin = dp(6);
        card.addView(modelsTv, mLp);
        if ("vertex".equals(cred.provider)) {
            card.addView(makeText("인증 연결과 모델 호출 권한은 별개입니다. 사용할 모델을 직접 검증해 주세요.",
                    12, COLOR_HINT, false));
        }

        // 3행: 오늘 사용량 및 한도 설정
        String usageLine = "오늘 호출: " + cred.usageToday.dailyCalls
                + " / " + cred.usageToday.dailyLimit + "회"
                + " (남음 " + cred.usageToday.remainingDailyCalls + "회)"
                + " · 오늘 토큰: " + cred.usageToday.totalDailyTokens()
                + "  |  한도: 분당 " + cred.limits.rpm
                + " · 일 " + cred.limits.rpd
                + " · 판당 " + cred.limits.perGame;
        TextView usageTv = makeText(usageLine, 11, COLOR_TEXT_DIM, false);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        uLp.topMargin = dp(4);
        uLp.bottomMargin = dp(8);
        card.addView(usageTv, uLp);

        // 4행: 액션 버튼 4종 (모델 직접 검증 / 연결 확인 / 별칭·한도 수정 / 삭제)
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        Button probeBtn = makePixelButton("🔍 모델 직접 검증", PixelUi.Tone.PURPLE);
        probeBtn.setOnClickListener(v -> showProbeModelDialog(cred));
        actions.addView(probeBtn);

        Button checkBtn = makePixelButton("🔄 연결 확인", PixelUi.Tone.BLUE);
        checkBtn.setOnClickListener(v -> controller.checkCredential(cred.id));
        actions.addView(checkBtn);

        Button editBtn = makePixelButton("⚙ 한도·별칭 수정", PixelUi.Tone.WHITE);
        editBtn.setOnClickListener(v -> showEditCredentialDialog(cred));
        actions.addView(editBtn);

        Button delBtn = makePixelButton("🗑 삭제", PixelUi.Tone.RED);
        delBtn.setOnClickListener(v -> showDeleteConfirmDialog(cred));
        actions.addView(delBtn);

        card.addView(actions);
        return card;
    }

    // ---- 다이얼로그: 단건 모델 직접 검증(Probe) / 수정 / 삭제 ----

    private void showProbeModelDialog(CredentialSummary cred) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);

        TextView guide = makeText(
                "모델을 선택하거나 ID를 입력해 실제 응답을 확인합니다. 호출 요금이 발생할 수 있으며, 추론 옵션이 호환되지 않으면 한 번 더 호출할 수 있습니다.\n"
                        + "Vertex 지원 모델은 모델에 맞는 리전이 자동 적용됩니다.",
                12, COLOR_TEXT_DIM, false
        );
        box.addView(guide);

        final EditText modelIdInput = new EditText(this);
        modelIdInput.setHint("모델 ID 입력 (예: openai/gpt-oss-120b-maas)");
        modelIdInput.setSingleLine(true);
        box.addView(modelIdInput);

        // 정적 지원 모델을 골라 검증할 수 있게 하되 직접 입력도 유지한다.
        if (currentCatalog != null) {
            final List<ModelInfo> probeModels = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            labels.add("지원 모델 선택 (또는 직접 입력)");
            for (ModelInfo model : currentCatalog.models) {
                if (!model.isDynamic && cred.provider.equals(model.provider)) {
                    probeModels.add(model);
                    labels.add(model.label);
                }
            }
            Spinner picker = new Spinner(this);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            picker.setAdapter(adapter);
            picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    if (position > 0) modelIdInput.setText(probeModels.get(position - 1).key);
                }

                @Override
                public void onNothingSelected(android.widget.AdapterView<?> parent) { }
            });
            box.addView(picker);
        }

        final EditText locInput = new EditText(this);
        locInput.setHint("지원 목록 외 모델의 리전 (기본 global)");
        locInput.setSingleLine(true);
        String currentLoc = cred.publicMeta.get("location");
        if (currentLoc != null) {
            locInput.setText(currentLoc);
        }
        if ("vertex".equals(cred.provider)) {
            box.addView(locInput);
        }

        ScrollView probeScroll = new ScrollView(this);
        probeScroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("단건 모델 직접 검증 (" + cred.alias + ")")
                .setView(probeScroll)
                .setPositiveButton("검증 및 추가", (d, w) -> {
                    String mid = modelIdInput.getText() != null ? modelIdInput.getText().toString() : "";
                    String loc = locInput.getText() != null ? locInput.getText().toString() : "";
                    controller.probeModel(cred.id, mid, loc);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showEditCredentialDialog(CredentialSummary cred) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);

        final EditText aliasEdit = new EditText(this);
        aliasEdit.setHint("별칭 (최대 20자)");
        aliasEdit.setText(cred.alias);
        aliasEdit.setSingleLine(true);
        box.addView(aliasEdit);

        final EditText rpmEdit = new EditText(this);
        rpmEdit.setHint("분당 최대 호출 (RPM)");
        rpmEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        rpmEdit.setText(String.valueOf(cred.limits.rpm));
        box.addView(rpmEdit);

        final EditText rpdEdit = new EditText(this);
        rpdEdit.setHint("하루 최대 호출 (RPD)");
        rpdEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        rpdEdit.setText(String.valueOf(cred.limits.rpd));
        box.addView(rpdEdit);

        final EditText perGameEdit = new EditText(this);
        perGameEdit.setHint("한 판당 최대 호출");
        perGameEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        perGameEdit.setText(String.valueOf(cred.limits.perGame));
        box.addView(perGameEdit);

        final RadioGroup studioPlan = new RadioGroup(this);
        final RadioButton freePlan = new RadioButton(this);
        final RadioButton paidPlan = new RadioButton(this);
        freePlan.setId(View.generateViewId());
        paidPlan.setId(View.generateViewId());
        if ("gemini".equals(cred.provider)) {
            TextView planTitle = new TextView(this);
            planTitle.setText(R.string.ai_settings_studio_plan);
            planTitle.setPadding(0, dp(12), 0, dp(4));
            box.addView(planTitle);
            freePlan.setText(R.string.ai_settings_studio_free);
            paidPlan.setText(R.string.ai_settings_studio_paid);
            studioPlan.addView(freePlan);
            studioPlan.addView(paidPlan);
            studioPlan.check("gemini_paid".equals(cred.limits.preset) ? paidPlan.getId() : freePlan.getId());
            studioPlan.setOnCheckedChangeListener((group, checkedId) -> {
                boolean paid = checkedId == paidPlan.getId();
                rpmEdit.setText(paid ? "60" : "10");
                rpdEdit.setText(paid ? "2000" : "250");
                perGameEdit.setText(paid ? "100" : "40");
            });
            box.addView(studioPlan);
            TextView notice = new TextView(this);
            notice.setText(R.string.ai_settings_preset_notice);
            notice.setTextSize(12);
            box.addView(notice);
        }
        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("별칭 및 호출 한도 수정")
                .setView(dialogScroll)
                .setPositiveButton("저장", (d, w) -> {
                    int rpm = parseIntSafe(rpmEdit.getText().toString(), cred.limits.rpm);
                    int rpd = parseIntSafe(rpdEdit.getText().toString(), cred.limits.rpd);
                    int perGame = parseIntSafe(perGameEdit.getText().toString(), cred.limits.perGame);
                    CredentialSummary.LimitsConfig newLimits = new CredentialSummary.LimitsConfig(
                            "gemini".equals(cred.provider)
                                    ? (studioPlan.getCheckedRadioButtonId() == paidPlan.getId() ? "gemini_paid" : "gemini_free")
                                    : "custom", rpm, rpd, perGame, cred.limits.resetUtcHour
                    );
                    controller.updateCredential(cred.id, aliasEdit.getText().toString(), newLimits);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showDeleteConfirmDialog(CredentialSummary cred) {
        new AlertDialog.Builder(this)
                .setTitle("인증 정보 삭제")
                .setMessage("'" + cred.alias + "' (" + cred.hint + ") 인증 정보를 지갑에서 삭제할까요?")
                .setPositiveButton("삭제", (d, w) -> controller.removeCredential(cred.id))
                .setNegativeButton("취소", null)
                .show();
    }

    // ---- AiSettingsController.View 구현 ----

    @Override
    public void onSecretPatternDetected(SecretPatternDetector.DetectionResult detection) {
        if (detection == null) {
            detectionBadgeView.setVisibility(View.GONE);
            detectionBadgeView.setText("");
            return;
        }
        detectionBadgeView.setText("✨ " + detection.summaryBadgeText());
        detectionBadgeView.setVisibility(View.VISIBLE);
    }

    @Override
    public void clearSecretInputImmediately() {
        if (secretInput != null) {
            secretInput.setText("");
        }
    }

    @Override
    public void renderWallet(CredentialSummary.WalletResponse wallet) {
        runOnUiThread(() -> {
            boolean account = wallet != null && "account".equals(wallet.scope);
            accountNoticeView.setVisibility(account ? View.VISIBLE : View.GONE);
            migrationButton.setVisibility(account && walletManager.hasLegacyWallet() ? View.VISIBLE : View.GONE);
            credentialsContainer.removeAllViews();
            if (wallet == null || wallet.credentials.isEmpty()) {
                renderEmptyCredentialsPlaceholder();
                return;
            }
            for (CredentialSummary cred : wallet.credentials) {
                credentialsContainer.addView(buildCredentialCard(cred));
            }
        });
    }

    @Override
    public void renderCatalog(ModelInfo.CatalogResponse catalog) {
        runOnUiThread(() -> {
            this.currentCatalog = catalog;
            CredentialSummary.WalletResponse w = walletManager.getLastWalletResponse();
            if (w != null) {
                renderWallet(w);
            }
        });
    }

    @Override
    public void onQuickSetupReady(String addedCredentialId, CredentialSummary.QuickSetup quickSetup) {
        runOnUiThread(() -> {
            String msg = "연결 완료! 추천 모델: " + quickSetup.recommendedModelLabel
                    + " (기본 페르소나: " + quickSetup.recommendedPersona.label + ")";
            showStatusMessage(msg);
        });
    }

    @Override
    public void onModelProbed(String credentialId, ModelInfo probedModel) {
        runOnUiThread(() -> Toast.makeText(
                this,
                "모델 검증 성공: " + probedModel.label,
                Toast.LENGTH_SHORT
        ).show());
    }

    @Override
    public void showKeyLossRecoveryNotice() {
        runOnUiThread(() -> {
            keyLossNoticeView.setVisibility(View.VISIBLE);
            walletManager.acknowledgeKeyLossRecovery();
        });
    }

    @Override
    public void showStatusMessage(String message) {
        runOnUiThread(() -> {
            statusBannerView.setText(message);
            statusBannerView.setTextColor(COLOR_GOOD);
            statusBannerView.setBackground(roundedBox(0xFF142820, COLOR_GOOD, dp(6)));
            statusBannerView.setVisibility(View.VISIBLE);
        });
    }

    @Override
    public void showError(String errorMessage) {
        runOnUiThread(() -> {
            statusBannerView.setText("오류: " + errorMessage);
            statusBannerView.setTextColor(COLOR_DANGER);
            statusBannerView.setBackground(roundedBox(0xFF2C1518, COLOR_DANGER, dp(6)));
            statusBannerView.setVisibility(View.VISIBLE);
        });
    }

    // ---- UI 유틸리티 ----

    private TextView makeText(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? PixelUi.bold(this) : PixelUi.regular(this));
        return tv;
    }

    private TextView makeChip(String text, boolean active) {
        TextView chip = makeText(text, 11, active ? Color.BLACK : COLOR_TEXT, active);
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setBackground(roundedBox(
                active ? COLOR_HINT : 0xFF0B1014,
                active ? COLOR_HINT : 0xFF37474F,
                dp(14)
        ));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = dp(6);
        chip.setLayoutParams(lp);
        return chip;
    }

    private Button makePixelButton(String text, PixelUi.Tone tone) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTextColor(COLOR_TEXT);
        b.setTypeface(PixelUi.bold(this));
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        if (!PixelUi.apply(b, PixelUi.button(getResources(), tone))) {
            int bg = tone == PixelUi.Tone.RED ? 0xFFC62828
                    : tone == PixelUi.Tone.PURPLE ? 0xFF6A1B9A
                    : tone == PixelUi.Tone.WHITE ? 0xFF37474F
                    : COLOR_ACCENT_BLUE;
            b.setBackground(roundedBox(bg, 0xFF90A4AE, dp(6)));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private static GradientDrawable roundedBox(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        gd.setStroke(2, strokeColor);
        return gd;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int parseIntSafe(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
