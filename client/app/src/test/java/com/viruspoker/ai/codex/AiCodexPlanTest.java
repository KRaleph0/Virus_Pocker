package com.viruspoker.ai.codex;

import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.assertEquals;

/** 블록 11 정리: AI 연결 현황은 고정 지원 모델(6종)만 노출하고 공급자/키/모델 상태만 판별한다. */
public class AiCodexPlanTest {
    @Test public void codexOnlyShowsCuratedModelsRegardlessOfWalletPlan() {
        ModelInfo flash = new ModelInfo("gemini/gemini-3.8-flash", "Flash", "gemini", "gemini", true, false, "standard");
        ModelInfo extra = new ModelInfo("gemini/gemini-2.5-pro", "추가 모델", "gemini", "gemini", true, true, "dynamic");
        ModelInfo.CatalogResponse catalog = new ModelInfo.CatalogResponse(Arrays.asList(extra, flash));
        java.util.List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(catalog,
                Collections.singletonList(credential("gemini", flash.key, extra.key)), true, true, true);
        assertEquals(1, rows.size());
        assertEquals(flash.key, rows.get(0).model.key);
        assertEquals(AiCodexState.AccessState.AVAILABLE, rows.get(0).state);
        assertEquals(null, AiCodexState.findUpdatedModelRow(rows, extra.key, true));
        assertEquals(1, AiCodexState.computeRows(catalog, Collections.emptyList(), true, false, false).size());
    }

    private CredentialSummary credential(String provider, String... keys) {
        return new CredentialSummary("test", "테스트", provider, "…test", Collections.emptyMap(),
                Arrays.asList(keys), CredentialSummary.LimitsConfig.defaultConfig(),
                CredentialSummary.DailyUsage.empty(), "ok");
    }

    private AiCodexState.AccessState state(String key, String provider, CredentialSummary... credentials) {
        ModelInfo model = new ModelInfo(key, "테스트 모델", provider, "generic", true, false, "standard");
        ModelInfo.CatalogResponse catalog = new ModelInfo.CatalogResponse(Collections.singletonList(model));
        return AiCodexState.computeRows(catalog, Arrays.asList(credentials), true, true, true).get(0).state;
    }

    @Test public void registeredProviderChecksExactModelKey() {
        CredentialSummary flashOnly = credential("gemini", "gemini/gemini-3.8-flash");
        assertEquals(AiCodexState.AccessState.AVAILABLE, state("gemini/gemini-3.8-flash", "gemini", flashOnly));
        assertEquals(AiCodexState.AccessState.NEEDS_MODEL, state("gemini/other", "gemini", flashOnly));
    }

    @Test public void allProvidersRequireMatchingKeyAndModel() {
        for (String provider : Arrays.asList("gemini", "vertex", "openai", "anthropic")) {
            assertEquals(AiCodexState.AccessState.NEEDS_KEY, state(provider + "/test", provider));
            assertEquals(AiCodexState.AccessState.NEEDS_MODEL, state(provider + "/test", provider,
                    credential(provider, provider + "/other")));
            assertEquals(AiCodexState.AccessState.AVAILABLE, state(provider + "/test", provider,
                    credential(provider, provider + "/test")));
        }
    }
}
