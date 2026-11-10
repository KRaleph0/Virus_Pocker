package com.viruspoker.ai.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.ai.wallet.KeyWrapper;
import com.viruspoker.ai.wallet.WalletStorage;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 4-3 단계: AI 연결 설정 화면 컨트롤러 및 키 패턴 자동 감지·원탭 등록·수정·삭제·연결 확인·단건 모델 검증 JUnit 단위 테스트.
 */
public class AiSettingsControllerTest {

    private static AiWalletManager createTestWalletManager() {
        WalletStorage storage = new WalletStorage() {
            private String walletId;
            private KeyWrapper.WrappedKey wrapped;

            @Override
            public String getWalletId() {
                return walletId;
            }

            @Override
            public void setWalletId(String walletId) {
                this.walletId = walletId;
            }

            @Override
            public KeyWrapper.WrappedKey loadWrappedKey() {
                return wrapped;
            }

            @Override
            public void saveWrappedKey(KeyWrapper.WrappedKey wrappedKey) {
                this.wrapped = wrappedKey;
            }

            @Override
            public void clear() {
                this.walletId = null;
                this.wrapped = null;
            }
        };
        KeyWrapper passthroughWrapper = new KeyWrapper() {
            @Override
            public WrappedKey wrap(byte[] plainKey) {
                return new WrappedKey(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}, plainKey.clone());
            }

            @Override
            public byte[] unwrap(WrappedKey wrapped) {
                return wrapped.ciphertext.clone();
            }

            @Override
            public void resetKey() {
            }
        };
        return new AiWalletManager(storage, passthroughWrapper);
    }

    private static final class RecordingView implements AiSettingsController.View {
        SecretPatternDetector.DetectionResult lastDetection;
        int secretClearedCount = 0;
        CredentialSummary.WalletResponse lastWallet;
        ModelInfo.CatalogResponse lastCatalog;
        String lastQuickSetupCredId;
        CredentialSummary.QuickSetup lastQuickSetup;
        ModelInfo lastProbedModel;
        String lastError;
        String lastStatus;

        @Override
        public void onSecretPatternDetected(SecretPatternDetector.DetectionResult detection) {
            this.lastDetection = detection;
        }

        @Override
        public void clearSecretInputImmediately() {
            this.secretClearedCount++;
        }

        @Override
        public void renderWallet(CredentialSummary.WalletResponse wallet) {
            this.lastWallet = wallet;
        }

        @Override
        public void renderCatalog(ModelInfo.CatalogResponse catalog) {
            this.lastCatalog = catalog;
        }

        @Override
        public void onQuickSetupReady(String addedCredentialId, CredentialSummary.QuickSetup quickSetup) {
            this.lastQuickSetupCredId = addedCredentialId;
            this.lastQuickSetup = quickSetup;
        }

        @Override
        public void onModelProbed(String credentialId, ModelInfo probedModel) {
            this.lastProbedModel = probedModel;
        }

        @Override
        public void showKeyLossRecoveryNotice() {
        }

        @Override
        public void showStatusMessage(String message) {
            this.lastStatus = message;
        }

        @Override
        public void showError(String errorMessage) {
            this.lastError = errorMessage;
        }
    }

    @Test
    public void detectsGeminiVertexAnthropicAndOpenAiKeyPatterns() {
        SecretPatternDetector.DetectionResult gemini =
                SecretPatternDetector.detect("AIzaSyFakeGeminiKeyForUnitTesting12345");
        assertNotNull(gemini);
        assertEquals("gemini", gemini.provider);
        assertEquals("gemini/gemini-3.8-flash", gemini.recommendedModelKey);
        assertEquals(10, gemini.recommendedLimits.rpm);

        SecretPatternDetector.DetectionResult geminiAq =
                SecretPatternDetector.detect("AQ.FakeGeminiKeyForUnitTesting12345678");
        assertNotNull(geminiAq);
        assertEquals("gemini", geminiAq.provider);
        assertEquals("gemini/gemini-3.8-flash", geminiAq.recommendedModelKey);
        assertEquals(10, geminiAq.recommendedLimits.rpm);

        String vertexJson = "{"
                + "\"type\":\"service_account\","
                + "\"project_id\":\"vp-demo-project\","
                + "\"private_key\":\"-----BEGIN PRIVATE KEY-----\\nMIIEv...\\n-----END PRIVATE KEY-----\\n\","
                + "\"client_email\":\"bot@vp-demo-project.iam.gserviceaccount.com\""
                + "}";
        SecretPatternDetector.DetectionResult vertex = SecretPatternDetector.detect(vertexJson);
        assertNotNull(vertex);
        assertEquals("vertex", vertex.provider);
        assertEquals("vp-demo-project", vertex.vertexProjectId);
        assertEquals("vertex/gemini-3.8-flash", vertex.recommendedModelKey);
        assertEquals("medium", vertex.recommendedReasoning.wire);

        SecretPatternDetector.DetectionResult anthropic =
                SecretPatternDetector.detect("sk-ant-api03-FakeAnthropicSecretKey123456");
        assertNotNull(anthropic);
        assertEquals("anthropic", anthropic.provider);
        assertEquals("anthropic/claude-haiku-5-5", anthropic.recommendedModelKey);
        assertEquals("Claude Haiku 5.5", anthropic.recommendedModelLabel);

        SecretPatternDetector.DetectionResult openai =
                SecretPatternDetector.detect("sk-proj-FakeOpenAiSecretKey1234567890");
        assertNotNull(openai);
        assertEquals("openai", openai.provider);
        assertEquals("openai/gpt-6-luna", openai.recommendedModelKey);
        assertEquals("GPT-6 Luna", openai.recommendedModelLabel);
    }

    @Test
    public void oneTapQuickRegisterClearsSecretInputAndSendsAddCredential() {
        AiWalletManager walletMgr = createTestWalletManager();
        List<String> outbox = new ArrayList<>();
        RecordingView view = new RecordingView();
        AiSettingsController controller = new AiSettingsController(walletMgr, outbox::add, view);
        controller.attachView(view);

        // 1. 키 입력 시 즉시 감지 배지 콜백 확인
        controller.onSecretInputChanged("AIzaSyFakeGeminiKeyForUnitTesting12345");
        assertNotNull(view.lastDetection);
        assertEquals("gemini", view.lastDetection.provider);

        // 2. 원탭 빠른 등록 실행 -> 즉시 비밀번호 입력란 비움(clearSecretInputImmediately) 확인
        boolean ok = controller.quickRegister("AIzaSyFakeGeminiKeyForUnitTesting12345");
        assertTrue(ok);
        assertEquals(1, view.secretClearedCount);
        assertNull(view.lastDetection);

        assertEquals(1, outbox.size());
        Map<String, Object> sent = AiJson.parseObject(outbox.get(0));
        assertEquals("add_credential", sent.get("type"));
        assertEquals("gemini", sent.get("provider"));
        assertEquals("Gemini 무료 키", sent.get("alias"));

        // 3. 서버 ai_wallet 응답 수신 -> 목록 렌더링 및 원탭 완료 안내 확인
        String serverReply = "{"
                + "\"type\":\"ai_wallet\","
                + "\"wallet_id\":\"w_01\","
                + "\"added_credential_id\":\"cred_gem\","
                + "\"quick_setup\":{"
                + "  \"provider\":\"gemini\","
                + "  \"recommended_model_key\":\"gemini/gemini-3.8-flash\","
                + "  \"recommended_model_label\":\"Gemini 3.8 Flash\","
                + "  \"recommended_reasoning\":\"medium\","
                + "  \"recommended_persona\":\"balanced\","
                + "  \"recommended_limits\":{\"preset\":\"gemini_free\",\"rpm\":10,\"rpd\":250,\"per_game\":40,\"reset_utc_hour\":8}"
                + "},"
                + "\"credentials\":["
                + "  {\"id\":\"cred_gem\",\"alias\":\"Gemini 무료 키\",\"provider\":\"gemini\",\"hint\":\"…2345\",\"models\":[\"gemini/gemini-3.8-flash\"],\"status\":\"ok\"}"
                + "]"
                + "}";
        controller.handleServerMessage(serverReply);

        assertNotNull(view.lastWallet);
        assertEquals(1, view.lastWallet.credentials.size());
        assertEquals("cred_gem", view.lastQuickSetupCredId);
        assertNotNull(view.lastQuickSetup);
        assertEquals("Gemini 3.8 Flash", view.lastQuickSetup.recommendedModelLabel);
    }

    @Test
    public void supportsUpdateCheckDeleteAndDirectModelProbe() {
        AiWalletManager walletMgr = createTestWalletManager();
        List<String> outbox = new ArrayList<>();
        RecordingView view = new RecordingView();
        AiSettingsController controller = new AiSettingsController(walletMgr, outbox::add, view);
        controller.attachView(view);

        // 1. 별칭(20자 초과 시 자동 절삭) 및 한도 수정
        CredentialSummary.LimitsConfig newLimits =
                new CredentialSummary.LimitsConfig("custom", 20, 400, 60, 0);
        assertTrue(controller.updateCredential(
                "cred_vertex",
                "12345678901234567890_초과부분절삭",
                newLimits
        ));
        Map<String, Object> updateMsg = AiJson.parseObject(outbox.remove(0));
        assertEquals("update_credential", updateMsg.get("type"));
        assertEquals("cred_vertex", updateMsg.get("id"));
        assertEquals(20, AiJson.str(updateMsg, "alias", "").length());

        // 2. 연결 다시 확인 (check_credential)
        assertTrue(controller.checkCredential("cred_vertex"));
        Map<String, Object> checkMsg = AiJson.parseObject(outbox.remove(0));
        assertEquals("check_credential", checkMsg.get("type"));
        assertEquals("cred_vertex", checkMsg.get("id"));

        // 3. 단건 모델 직접 검증 (probe_ai_model) 및 ai_model_probed 응답 처리
        assertTrue(controller.probeModel("cred_vertex", "xai/grok-4.7", "global"));
        Map<String, Object> probeMsg = AiJson.parseObject(outbox.remove(0));
        assertEquals("probe_ai_model", probeMsg.get("type"));
        assertEquals("cred_vertex", probeMsg.get("credential_id"));
        assertEquals("xai/grok-4.7", probeMsg.get("model_id"));
        assertEquals("global", probeMsg.get("location"));

        controller.handleServerMessage("{"
                + "\"type\":\"ai_model_probed\","
                + "\"credential_id\":\"cred_vertex\","
                + "\"model\":{\"key\":\"vertex/grok-4.7\",\"label\":\"Grok 4.7\",\"provider\":\"vertex\",\"icon_key\":\"grok\",\"supports_reasoning\":true,\"is_dynamic\":true,\"tier\":\"flagship\"}"
                + "}");
        assertNotNull(view.lastProbedModel);
        assertEquals("vertex/grok-4.7", view.lastProbedModel.key);
        assertEquals("Grok 4.7", view.lastProbedModel.label);

        // 4. 인증 정보 삭제 (remove_credential)
        assertTrue(controller.removeCredential("cred_vertex"));
        Map<String, Object> removeMsg = AiJson.parseObject(outbox.remove(0));
        assertEquals("remove_credential", removeMsg.get("type"));
        assertEquals("cred_vertex", removeMsg.get("id"));

        // 5. 기본 연결 지정 (set_default_connection)
        assertTrue(controller.setDefaultConnection("cred_gem", "gemini/gemini-3.8-flash"));
        Map<String, Object> defaultConnMsg = AiJson.parseObject(outbox.remove(0));
        assertEquals("set_default_connection", defaultConnMsg.get("type"));
        assertEquals("cred_gem", defaultConnMsg.get("credential_id"));
        assertEquals("gemini/gemini-3.8-flash", defaultConnMsg.get("model_key"));
        assertFalse(outbox.size() > 0);
    }
}
