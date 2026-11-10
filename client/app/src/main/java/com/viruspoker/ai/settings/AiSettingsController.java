package com.viruspoker.ai.settings;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import com.viruspoker.ai.wallet.AiWalletManager;

import java.util.List;
import java.util.Map;

/**
 * 설정 &gt; AI 연결 화면({@link AiSettingsActivity})의 비즈니스 로직과 프로토콜 송수신을 담당하는 컨트롤러 (4-3 단계).
 *
 * <p>안드로이드 UI 뷰 의존성을 {@link View} 인터페이스로 분리하여,
 * 원탭 빠른 등록·수정·삭제·연결 확인·단건 모델 직접 검증(Probe) 및 입력란 비밀 값 즉시 소거 규칙을
 * 로컬 JVM JUnit 테스트에서도 100% 검증할 수 있게 한다.</p>
 */
public final class AiSettingsController implements AiWalletManager.Listener {

    /** AI 연결 설정 화면 뷰 콜백 인터페이스. */
    public interface View {
        /** 입력 중인 비밀 값에서 로컬 패턴 감지가 완료되었을 때 호출된다 (감지 불가 시 null). */
        void onSecretPatternDetected(SecretPatternDetector.DetectionResult detection);

        /** 보안 규칙(명세 6.6)에 따라 전송 직후 비밀번호 입력 칸을 즉시 비운다. */
        void clearSecretInputImmediately();

        /** 지갑 인증 정보 목록이 갱신되었을 때 화면을 다시 그린다. */
        void renderWallet(CredentialSummary.WalletResponse wallet);

        /** 모델 카탈로그 및 한도 프리셋 목록이 갱신되었을 때 호출된다. */
        void renderCatalog(ModelInfo.CatalogResponse catalog);

        /** 새 인증 정보 등록 직후 서버의 원탭 빠른 설정 추천 정보가 도착했을 때 호출된다. */
        void onQuickSetupReady(String addedCredentialId, CredentialSummary.QuickSetup quickSetup);

        /** 서버의 {@code ai_provider_detected} 응답이 도착했을 때 호출된다. */
        default void onServerProviderDetected(CredentialSummary.QuickSetup quickSetup) {
        }

        /** 단건 모델 직접 검증({@code probe_ai_model})이 성공했을 때 호출된다. */
        void onModelProbed(String credentialId, ModelInfo probedModel);

        /** Keystore 마스터 키 유실로 인해 새 지갑이 초기화된 경우 안내 배너를 표시한다. */
        void showKeyLossRecoveryNotice();

        /** 진행 상태 또는 완료 안내 토스트/배너를 표시한다. */
        void showStatusMessage(String message);

        /** 오류 메시지를 표시한다 (비밀 값은 포함되지 않음). */
        void showError(String errorMessage);
    }

    private final AiWalletManager walletManager;
    private AiWalletManager.MessageSender sender;
    private View view;
    private boolean externalSession;

    /** 앱 전역 세션이 지갑 동기화를 담당하는 실제 화면에서 사용한다. */
    public void useExternalSession() { externalSession = true; }

    public AiSettingsController(
            AiWalletManager walletManager,
            AiWalletManager.MessageSender sender,
            View view
    ) {
        if (walletManager == null) {
            throw new IllegalArgumentException("walletManager가 null입니다.");
        }
        this.walletManager = walletManager;
        this.sender = sender;
        this.view = view;
    }

    public void attachView(View view) {
        this.view = view;
        walletManager.addListener(this);
        if (walletManager.wasRecoveredFromKeyLoss() && this.view != null) {
            this.view.showKeyLossRecoveryNotice();
        }
        CredentialSummary.WalletResponse cachedWallet = walletManager.getLastWalletResponse();
        if (cachedWallet != null && this.view != null) {
            this.view.renderWallet(cachedWallet);
        }
        ModelInfo.CatalogResponse cachedCatalog = walletManager.getLastCatalogResponse();
        if (cachedCatalog != null && this.view != null) {
            this.view.renderCatalog(cachedCatalog);
        }
    }

    public void detachView() {
        walletManager.removeListener(this);
        this.view = null;
    }

    public void setSender(AiWalletManager.MessageSender sender) {
        this.sender = sender;
    }

    /** 화면 진입 시 지갑 해금 및 최신 모델 카탈로그를 서버에 요청한다. */
    public void requestInitialSync() {
        if (sender == null) return;
        if (externalSession) return;
        walletManager.onWelcomeReceived(sender);
        sender.sendJson(AiProtocolMessages.listAiModels());
    }

    /**
     * 사용자가 키 입력란에 텍스트를 붙여넣거나 수정할 때 호출된다.
     * 로컬 패턴 감지를 즉시 수행해 뷰에 알린다.
     */
    public SecretPatternDetector.DetectionResult onSecretInputChanged(String rawSecret) {
        SecretPatternDetector.DetectionResult detected = SecretPatternDetector.detect(rawSecret);
        if (view != null) {
            view.onSecretPatternDetected(detected);
        }
        return detected;
    }

    /** 서버에 {@code detect_ai_provider} 요청을 보낸다. */
    public boolean requestServerProviderDetection(String rawSecret) {
        if (rawSecret == null || rawSecret.trim().isEmpty()) {
            notifyError("감지할 API 키 또는 서비스 계정 JSON을 입력해 주세요.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        return sendRequest(AiProtocolMessages.detectAiProvider(rawSecret.trim()));
    }

    /**
     * 원탭 빠른 연결 또는 상세 설정으로 새 AI 인증 정보를 등록한다.
     * 전송 즉시 뷰의 비밀번호 입력란을 비워 메모리에 평문이 남지 않게 한다 (명세 6.6).
     */
    public boolean registerCredential(
            String rawSecret,
            String customAlias,
            String selectedProvider,
            String vertexLocation,
            CredentialSummary.LimitsConfig customLimits
    ) {
        if (rawSecret == null || rawSecret.trim().isEmpty()) {
            notifyError("API 키 또는 서비스 계정 JSON을 입력해 주세요.");
            return false;
        }
        String trimmedSecret = rawSecret.trim();
        SecretPatternDetector.DetectionResult detected = SecretPatternDetector.detect(trimmedSecret);

        String provider = (selectedProvider != null) ? selectedProvider.trim().toLowerCase() : "";
        if (provider.isEmpty() || "auto".equals(provider)) {
            provider = (detected != null) ? detected.provider : "auto";
        }

        if ("vertex".equals(provider) && detected == null && !trimmedSecret.startsWith("{")) {
            notifyError("Vertex AI는 서비스 계정 JSON 파일 내용이 필요합니다.");
            return false;
        }

        String defaultAlias = (detected != null) ? detected.suggestedAlias : defaultAliasForProvider(provider);
        String finalAlias = SecretPatternDetector.normalizeAlias(customAlias, defaultAlias);

        CredentialSummary.LimitsConfig finalLimits = customLimits != null
                ? customLimits
                : (detected != null ? detected.recommendedLimits : null);

        String cleanLocation = (vertexLocation != null && !vertexLocation.trim().isEmpty())
                ? vertexLocation.trim()
                : ("vertex".equals(provider) ? "global" : null);

        // 전송 직전 입력 칸을 즉시 비운다 (명세 6.6)
        if (view != null) {
            view.clearSecretInputImmediately();
            view.onSecretPatternDetected(null);
        }

        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }

        String msg = AiProtocolMessages.addCredential(
                provider,
                finalAlias,
                trimmedSecret,
                cleanLocation,
                finalLimits
        );
        if (!sendRequest(msg)) return false;
        notifyStatus("인증 정보 확인 및 사용 가능 모델 탐색 중…");
        return true;
    }

    /** 키 문자열만 붙여넣고 원탭으로 등록하는 단축 메서드. */
    public boolean quickRegister(String rawSecret) {
        return registerCredential(rawSecret, null, "auto", null, null);
    }

    /** 등록된 인증 정보의 별칭을 수정한다 ({@code update_credential}). */
    public boolean updateCredential(String credentialId, String newAlias) {
        return updateCredential(credentialId, newAlias, null);
    }

    /** 등록된 인증 정보의 별칭과 사용 한도를 수정한다 ({@code update_credential}). */
    public boolean updateCredential(
            String credentialId,
            String newAlias,
            CredentialSummary.LimitsConfig newLimits
    ) {
        if (credentialId == null || credentialId.trim().isEmpty()) {
            notifyError("수정할 인증 정보를 찾을 수 없습니다.");
            return false;
        }
        if (newLimits != null && (newLimits.rpm <= 0 || newLimits.rpd <= 0 || newLimits.perGame <= 0)) {
            notifyError("호출 한도는 1 이상이어야 합니다.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        String cleanAlias = (newAlias != null && !newAlias.trim().isEmpty())
                ? SecretPatternDetector.normalizeAlias(newAlias, null)
                : null;
        if (!sendRequest(AiProtocolMessages.updateCredential(credentialId.trim(), cleanAlias, newLimits))) return false;
        notifyStatus("인증 정보 설정 변경을 요청했습니다…");
        return true;
    }

    /** 등록된 인증 정보를 삭제한다 ({@code remove_credential}). */
    public boolean removeCredential(String credentialId) {
        if (credentialId == null || credentialId.trim().isEmpty()) {
            notifyError("삭제할 인증 정보를 찾을 수 없습니다.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        if (!sendRequest(AiProtocolMessages.removeCredential(credentialId.trim()))) return false;
        notifyStatus("인증 정보 삭제를 요청했습니다…");
        return true;
    }

    /** 등록된 인증 정보의 연결 상태 및 모델 목록을 다시 확인한다 ({@code check_credential}). */
    public boolean checkCredential(String credentialId) {
        if (credentialId == null || credentialId.trim().isEmpty()) {
            notifyError("확인할 인증 정보를 찾을 수 없습니다.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        if (!sendRequest(AiProtocolMessages.checkCredential(credentialId.trim()))) return false;
        notifyStatus("연결 상태 및 모델 목록을 다시 확인하는 중…");
        return true;
    }

    /** 지갑의 기본 실행 연결({@code credential_id + model_key})을 원탭으로 지정한다 ({@code set_default_connection}). */
    public boolean setDefaultConnection(String credentialId, String modelKey) {
        if (credentialId == null || credentialId.trim().isEmpty()
                || modelKey == null || modelKey.trim().isEmpty()) {
            notifyError("기본 연결로 지정할 인증 정보와 모델을 선택해 주세요.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        if (!sendRequest(AiProtocolMessages.setDefaultConnection(credentialId.trim(), modelKey.trim()))) {
            return false;
        }
        notifyStatus("기본 실행 연결 변경을 요청했습니다…");
        return true;
    }

    /**
     * 카탈로그/목록 외 모델이나 Vertex AI 파트너 모델 ID를 단건 호출로 검증·등록한다 ({@code probe_ai_model}).
     */
    public boolean probeModel(String credentialId, String modelId, String location) {
        if (credentialId == null || credentialId.trim().isEmpty()) {
            notifyError("먼저 사용할 인증 정보를 선택해 주세요.");
            return false;
        }
        if (modelId == null || modelId.trim().isEmpty()) {
            notifyError("검증할 모델 ID(예: claude-opus-5-5, xai/grok-4.7)를 입력해 주세요.");
            return false;
        }
        if (sender == null) {
            notifyError("서버와 연결되어 있지 않습니다.");
            return false;
        }
        String cleanLocation = (location != null && !location.trim().isEmpty()) ? location.trim() : null;
        if (!sendRequest(AiProtocolMessages.probeAiModel(credentialId.trim(), modelId.trim(), cleanLocation))) return false;
        notifyStatus("모델 '" + modelId.trim() + "' 단건 검증 호출 중…");
        return true;
    }

    /** 서버로부터 수신한 JSON 메시지를 해석하여 지갑·카탈로그·뷰 상태를 갱신한다. */
    public void handleServerMessage(String json) {
        handleServerMessage(AiJson.parseObject(json));
    }

    public void handleServerMessage(Map<String, Object> msg) {
        if (msg == null) return;
        String type = AiJson.str(msg, "type", "");
        switch (type) {
            case "welcome":
                if (sender != null && !externalSession) {
                    walletManager.onWelcomeReceived(sender);
                    sender.sendJson(AiProtocolMessages.listAiModels());
                }
                break;

            case "ai_wallet":
                CredentialSummary.WalletResponse wallet = externalSession
                        ? CredentialSummary.WalletResponse.fromMap(msg) : walletManager.onWalletMessageReceived(msg);
                notifyStatus("AI 지갑 정보를 갱신했습니다.");
                if (wallet.addedCredentialId != null && wallet.quickSetup != null && view != null) {
                    view.onQuickSetupReady(wallet.addedCredentialId, wallet.quickSetup);
                }
                break;

            case "ai_models":
                if (!externalSession) walletManager.onModelsMessageReceived(msg);
                break;

            case "ai_provider_detected":
                CredentialSummary.QuickSetup detected = CredentialSummary.QuickSetup.fromMap(msg);
                if (detected != null && view != null) {
                    view.onServerProviderDetected(detected);
                }
                break;

            case "ai_model_probed":
                String credId = AiJson.str(msg, "credential_id", "");
                Map<String, Object> modelObj = AiJson.obj(msg, "model");
                if (modelObj != null) {
                    ModelInfo probed = ModelInfo.fromMap(modelObj);
                    if (view != null) {
                        view.onModelProbed(credId, probed);
                        view.showStatusMessage("모델 검증 완료: " + probed.label);
                    }
                }
                break;

            case "ai_notice":
                AiProtocolMessages.AiNotice notice = AiProtocolMessages.AiNotice.fromMap(msg);
                notifyError(notice.message);
                break;

            case "error":
                notifyError(AiJson.str(msg, "message", "요청을 처리하지 못했습니다."));
                break;

            default:
                break;
        }
    }

    public List<CredentialSummary> getCredentials() {
        return walletManager.getCredentials();
    }

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        if (view != null) {
            view.renderWallet(wallet);
        }
    }

    @Override
    public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) {
        if (view != null) {
            view.renderCatalog(catalog);
        }
    }

    @Override
    public void onKeyLossRecovered() {
        if (view != null) {
            view.showKeyLossRecoveryNotice();
        }
    }

    private void notifyStatus(String message) {
        if (view != null && message != null && !message.isEmpty()) {
            view.showStatusMessage(message);
        }
    }

    private boolean sendRequest(String json) {
        try {
            sender.sendJson(json);
            return true;
        } catch (RuntimeException ignored) {
            // 전송 예외에 비밀 값이 포함되어도 화면이나 로그로 전달하지 않는다.
            notifyError("요청을 보내지 못했습니다. AI 지갑 연결을 확인한 뒤 다시 시도해 주세요.");
            return false;
        }
    }

    private void notifyError(String error) {
        if (view != null && error != null && !error.isEmpty()) {
            view.showError(error);
        }
    }

    private static String defaultAliasForProvider(String provider) {
        switch (provider) {
            case "gemini": return "Gemini 키";
            case "vertex": return "GCP Vertex 키";
            case "openai": return "OpenAI 키";
            case "anthropic": return "Anthropic 키";
            default: return "내 AI 키";
        }
    }
}
