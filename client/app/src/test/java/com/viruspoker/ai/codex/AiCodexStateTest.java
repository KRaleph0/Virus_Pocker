package com.viruspoker.ai.codex;

import static org.junit.Assert.*;

import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AiCodexStateTest {

    private ModelInfo makeModel(String key, String provider, String label) {
        return new ModelInfo(key, label, provider, "generic", true, false, "flagship");
    }

    private CredentialSummary makeCred(String id, String provider, String status, List<String> modelKeys) {
        return new CredentialSummary(
                id, "alias", provider, "…1234",
                Collections.emptyMap(), modelKeys,
                CredentialSummary.LimitsConfig.defaultConfig(),
                CredentialSummary.DailyUsage.empty(),
                status
        );
    }

    @Test
    public void testEmptyOrNullCatalogReturnsEmptyList() {
        assertTrue(AiCodexState.computeRows(null, Collections.emptyList(), true, true, true).isEmpty());
        ModelInfo.CatalogResponse empty = new ModelInfo.CatalogResponse(Collections.emptyList(), Collections.emptyList());
        assertTrue(AiCodexState.computeRows(empty, Collections.emptyList(), true, true, true).isEmpty());
    }

    @Test
    public void testGlobalConnectionAndSessionStates() {
        ModelInfo m = makeModel("gemini/flash", "gemini", "Gemini Flash");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(Collections.singletonList(m), Collections.emptyList());
        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "gemini", "ok", Collections.singletonList("gemini/flash"))
        );

        // 1. disconnected
        List<AiCodexState.ModelRow> r1 = AiCodexState.computeRows(cat, creds, false, true, true);
        assertEquals(AiCodexState.AccessState.CONNECTION_REQUIRED, r1.get(0).state);

        // 2. walletAllowed=false
        List<AiCodexState.ModelRow> r2 = AiCodexState.computeRows(cat, creds, true, false, true);
        assertEquals(AiCodexState.AccessState.LOGIN_REQUIRED, r2.get(0).state);

        // 3. walletReady=false
        List<AiCodexState.ModelRow> r3 = AiCodexState.computeRows(cat, creds, true, true, false);
        assertEquals(AiCodexState.AccessState.WALLET_PENDING, r3.get(0).state);
    }

    @Test
    public void testDuplicateAndBlankKeysIgnored() {
        ModelInfo m1 = makeModel("m1", "p1", "Model 1");
        ModelInfo m1Dup = makeModel("m1", "p1", "Model 1 Duplicate");
        ModelInfo blank = makeModel("  ", "p1", "Blank");
        ModelInfo m2 = makeModel("m2", "p1", "Model 2");

        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Arrays.asList(m1, m1Dup, blank, m2),
                Collections.emptyList()
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, Collections.emptyList(), true, true, true);
        assertEquals(2, rows.size());
        assertEquals("m1", rows.get(0).model.key);
        assertEquals("Model 1", rows.get(0).model.label);
        assertEquals("m2", rows.get(1).model.key);
    }

    @Test
    public void testFullKeyMatchAndProviderIsolation() {
        // 같은 모델명 접미사를 가져도 provider나 전체 key가 다르면 별개
        ModelInfo mGemini = makeModel("gemini/model-x", "gemini", "Gemini X");
        ModelInfo mVertex = makeModel("vertex/model-x", "vertex", "Vertex X");

        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Arrays.asList(mGemini, mVertex),
                Collections.emptyList()
        );

        // gemini 키만 등록된 경우
        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "gemini", "ok", Collections.singletonList("gemini/model-x"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.AVAILABLE, rows.get(0).state);
        assertEquals(AiCodexState.AccessState.NEEDS_KEY, rows.get(1).state);
    }

    @Test
    public void testExactKeyMatchDoesNotMatchPrefix() {
        ModelInfo mExact = makeModel("openai/gpt-4o", "openai", "GPT-4o");
        ModelInfo mMini = makeModel("openai/gpt-4o-mini", "openai", "GPT-4o Mini");

        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Arrays.asList(mExact, mMini),
                Collections.emptyList()
        );

        // gpt-4o 키만 허용된 인증 정보
        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "openai", "ok", Collections.singletonList("openai/gpt-4o"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.AVAILABLE, rows.get(0).state);
        // openai의 정상 인증은 있지만 gpt-4o-mini는 없으므로 NEEDS_MODEL
        assertEquals(AiCodexState.AccessState.NEEDS_MODEL, rows.get(1).state);
    }

    @Test
    public void testNormalAndFailedCredentialsMix() {
        ModelInfo m = makeModel("anthropic/claude-3-5", "anthropic", "Claude 3.5");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Collections.singletonList(m),
                Collections.emptyList()
        );

        // 동일 키를 가진 실패한 키와 정상 키가 공존할 때 -> 하나라도 정상이면 AVAILABLE
        List<CredentialSummary> creds = Arrays.asList(
                makeCred("c1", "anthropic", "error", Collections.singletonList("anthropic/claude-3-5")),
                makeCred("c2", "anthropic", "ok", Collections.singletonList("anthropic/claude-3-5"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.AVAILABLE, rows.get(0).state);
    }

    @Test
    public void testCredentialErrorWhenAllMatchingAreFailed() {
        ModelInfo m = makeModel("anthropic/claude-3-5", "anthropic", "Claude 3.5");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Collections.singletonList(m),
                Collections.emptyList()
        );

        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "anthropic", "error", Collections.singletonList("anthropic/claude-3-5"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.CREDENTIAL_ERROR, rows.get(0).state);
    }

    @Test
    public void testCredentialErrorWhenProviderCredentialsAreAllFailed() {
        ModelInfo m = makeModel("anthropic/claude-3-5", "anthropic", "Claude 3.5");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Collections.singletonList(m),
                Collections.emptyList()
        );

        // anthropic 키가 있지만 키 자체가 error 상태이고 모델 목록에 claude-3-5가 없음
        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "anthropic", "error", Collections.singletonList("anthropic/claude-instant"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.CREDENTIAL_ERROR, rows.get(0).state);
    }

    @Test
    public void testNeedsKeyWhenNoProviderCredentials() {
        ModelInfo m = makeModel("deepseek/deepseek-chat", "deepseek", "DeepSeek Chat");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(
                Collections.singletonList(m),
                Collections.emptyList()
        );

        // 다른 공급자 키만 존재
        List<CredentialSummary> creds = Collections.singletonList(
                makeCred("c1", "openai", "ok", Collections.singletonList("openai/gpt-4o"))
        );

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, creds, true, true, true);
        assertEquals(AiCodexState.AccessState.NEEDS_KEY, rows.get(0).state);
    }

    @Test
    public void testInputImmutability() {
        ModelInfo m = makeModel("m1", "p1", "M1");
        List<ModelInfo> modelList = new ArrayList<>(Collections.singletonList(m));
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(modelList, Collections.emptyList());

        CredentialSummary c = makeCred("c1", "p1", "ok", Collections.singletonList("m1"));
        List<CredentialSummary> credList = new ArrayList<>(Collections.singletonList(c));

        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, credList, true, true, true);
        assertEquals(1, rows.size());

        // 반환 리스트 불변성 검증
        try {
            rows.add(new AiCodexState.ModelRow(m, AiCodexState.AccessState.AVAILABLE));
            fail("반환 리스트는 수정 불가능해야 합니다.");
        } catch (UnsupportedOperationException expected) {
            // OK
        }

        // 입력 리스트 변경 없음 확인
        assertEquals(1, modelList.size());
        assertEquals(1, credList.size());
    }

    @Test
    public void testEvaluateRetryAction_disconnectedReturnsNone() {
        // 연결이 끊긴 상태에서는 자동 재접속이 진행되므로 의미 없는 수동 재시도 액션을 만들지 않는다 (R1).
        assertEquals(AiCodexState.RetryAction.NONE,
                AiCodexState.evaluateRetryAction(false, true, true, true, true));
        assertEquals(AiCodexState.RetryAction.NONE,
                AiCodexState.evaluateRetryAction(false, false, false, true, false));
    }

    @Test
    public void testEvaluateRetryAction_catalogMissingOrFailedTriggersListModels() {
        // 카탈로그가 없거나 조회 실패 시 게스트 계정이라도 카탈로그 조회를 재시도할 수 있어야 한다 (R1).
        assertEquals(AiCodexState.RetryAction.LIST_MODELS,
                AiCodexState.evaluateRetryAction(true, false, false, true, false));
        assertEquals(AiCodexState.RetryAction.LIST_MODELS,
                AiCodexState.evaluateRetryAction(true, true, true, true, false));
    }

    @Test
    public void testEvaluateRetryAction_walletFailedTriggersSyncWallet() {
        // 카탈로그는 정상이나 지갑 열기 실패 시 지갑 세션 동기화를 재시도한다 (R1).
        assertEquals(AiCodexState.RetryAction.SYNC_WALLET,
                AiCodexState.evaluateRetryAction(true, true, false, false, true));

        // 지갑 열기 오류가 아닌 일반 로딩 중(transient)일 때는 불필요한 재시도를 활성화하지 않는다.
        assertEquals(AiCodexState.RetryAction.NONE,
                AiCodexState.evaluateRetryAction(true, true, false, false, false));
    }

    @Test
    public void testEvaluateRetryAction_bothFailedTriggersBoth() {
        // 카탈로그와 지갑 열기 모두 실패한 경우 두 재시도 모두 발동한다.
        assertEquals(AiCodexState.RetryAction.BOTH,
                AiCodexState.evaluateRetryAction(true, true, false, true, true));
    }

    @Test
    public void testFindUpdatedModelRow_disconnectedOrMissingReturnsNull() {
        ModelInfo m = makeModel("gemini/flash", "gemini", "Flash");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(Collections.singletonList(m), Collections.emptyList());
        List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(cat, Collections.emptyList(), true, true, true);

        // 1. 정상 연결 시 존재하는 모델은 정상 조회
        AiCodexState.ModelRow row = AiCodexState.findUpdatedModelRow(rows, "gemini/flash", true);
        assertNotNull(row);
        assertEquals("gemini/flash", row.model.key);

        // 2. 연결 끊김 시 null 반환 (상세창 즉시 닫기 유도 - R2)
        assertNull(AiCodexState.findUpdatedModelRow(rows, "gemini/flash", false));

        // 3. 카탈로그에서 모델이 제거된 경우 null 반환 (상세창 즉시 닫기 유도 - R2)
        assertNull(AiCodexState.findUpdatedModelRow(rows, "non_existent_key", true));

        // 4. 빈 목록이거나 key가 null일 때도 null 반환
        assertNull(AiCodexState.findUpdatedModelRow(Collections.emptyList(), "gemini/flash", true));
        assertNull(AiCodexState.findUpdatedModelRow(rows, null, true));
    }

    @Test
    public void testFindUpdatedModelRow_reflectsStateChanges() {
        ModelInfo m = makeModel("gemini/flash", "gemini", "Flash");
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(Collections.singletonList(m), Collections.emptyList());

        // A. 처음에는 정상 키가 등록되어 AVAILABLE 상태
        CredentialSummary credOk = makeCred("c1", "gemini", "ok", Collections.singletonList("gemini/flash"));
        List<AiCodexState.ModelRow> rowsA = AiCodexState.computeRows(cat, Collections.singletonList(credOk), true, true, true);
        AiCodexState.ModelRow rowA = AiCodexState.findUpdatedModelRow(rowsA, "gemini/flash", true);
        assertNotNull(rowA);
        assertEquals(AiCodexState.AccessState.AVAILABLE, rowA.state);

        // B. 같은 계정의 다른 기기나 지갑에서 키가 삭제됨 -> 최신 Row 조회 시 NEEDS_KEY로 상태가 변경되어 반환됨
        List<AiCodexState.ModelRow> rowsB = AiCodexState.computeRows(cat, Collections.emptyList(), true, true, true);
        AiCodexState.ModelRow rowB = AiCodexState.findUpdatedModelRow(rowsB, "gemini/flash", true);
        assertNotNull(rowB);
        assertEquals(AiCodexState.AccessState.NEEDS_KEY, rowB.state);

        // C. 키가 에러 상태로 변경됨 -> CREDENTIAL_ERROR로 최신화되어 반환됨
        CredentialSummary credErr = makeCred("c1", "gemini", "error", Collections.singletonList("gemini/flash"));
        List<AiCodexState.ModelRow> rowsC = AiCodexState.computeRows(cat, Collections.singletonList(credErr), true, true, true);
        AiCodexState.ModelRow rowC = AiCodexState.findUpdatedModelRow(rowsC, "gemini/flash", true);
        assertNotNull(rowC);
        assertEquals(AiCodexState.AccessState.CREDENTIAL_ERROR, rowC.state);
    }

    @Test
    public void testComputeExposedRowsFiltersToSixFixedModels() {
        List<ModelInfo> models = Arrays.asList(
                makeModel("gemini/gemini-3.8-flash", "gemini", "Gemini 3.8 Flash"),
                makeModel("gemini/gemini-3.8-pro", "gemini", "Gemini 3.8 Pro (Hidden)"),
                makeModel("vertex/gemini-3.8-flash", "vertex", "Vertex Gemini 3.8 Flash"),
                makeModel("vertex/deepseek-v4.1-flash-1017", "vertex", "DeepSeek V4.1 Flash"),
                makeModel("vertex/meta/llama-4-scout-17b-16e-instruct-maas", "vertex", "Llama 4 Scout"),
                makeModel("vertex/gemini-4-argon", "vertex", "Gemini 4 Argon (Hidden)"),
                makeModel("openai/gpt-6-luna", "openai", "GPT-6 Luna"),
                makeModel("anthropic/claude-haiku-5-5", "anthropic", "Claude Haiku 5.5")
        );
        ModelInfo.CatalogResponse cat = new ModelInfo.CatalogResponse(models, Collections.emptyList());
        List<AiCodexState.ModelRow> exposed = AiCodexState.computeExposedRows(cat, Collections.emptyList(), true, true, true);
        assertEquals(6, exposed.size());
        assertEquals("gemini/gemini-3.8-flash", exposed.get(0).model.key);
        assertEquals("vertex/gemini-3.8-flash", exposed.get(1).model.key);
        assertEquals("vertex/deepseek-v4.1-flash-1017", exposed.get(2).model.key);
        assertEquals("vertex/meta/llama-4-scout-17b-16e-instruct-maas", exposed.get(3).model.key);
        assertEquals("openai/gpt-6-luna", exposed.get(4).model.key);
        assertEquals("anthropic/claude-haiku-5-5", exposed.get(5).model.key);
    }
    @Test public void unsupportedCatalogStaysEmptyAndSupportedRowsUseProductOrder() {
        ModelInfo hidden = makeModel("vertex/gemini-4-argon", "vertex", "Hidden");
        ModelInfo flash = makeModel("gemini/gemini-3.8-flash", "gemini", "Flash");
        ModelInfo luna = makeModel("openai/gpt-6-luna", "openai", "Luna");
        ModelInfo.CatalogResponse old = new ModelInfo.CatalogResponse(Collections.singletonList(hidden), Collections.emptyList());
        assertTrue(AiCodexState.computeExposedRows(old, Collections.emptyList(), true, true, true).isEmpty());
        ModelInfo.CatalogResponse shuffled = new ModelInfo.CatalogResponse(Arrays.asList(luna, hidden, flash), Collections.emptyList());
        List<AiCodexState.ModelRow> rows = AiCodexState.computeExposedRows(shuffled, Collections.emptyList(), true, true, true);
        assertEquals(flash.key, rows.get(0).model.key);
        assertEquals(luna.key, rows.get(1).model.key);
    }

}
