package com.viruspoker.ai.codex;

import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.assertEquals;

/** 무료·유료 안내가 AI Studio의 이용 프리셋에만 적용되는지 확인한다. */
public class AiCodexPlanTest {
    @Test public void codexOnlyShowsCuratedModelsRegardlessOfWalletPlan() {
        ModelInfo flash = new ModelInfo("gemini/gemini-3.8-flash", "Flash", "gemini", "gemini", true, false, "standard");
        ModelInfo argon = new ModelInfo("gemini/gemini-4-argon", "Argon", "gemini", "gemini", true, false, "flagship");
        ModelInfo extra = new ModelInfo("gemini/gemini-2.5-pro", "추가 모델", "gemini", "gemini", true, true, "dynamic");
        ModelInfo.CatalogResponse catalog = new ModelInfo.CatalogResponse(Arrays.asList(extra, flash, argon), Collections.emptyList());
        for (String preset : Arrays.asList("gemini_free", "gemini_paid")) {
            java.util.List<AiCodexState.ModelRow> rows = AiCodexState.computeRows(catalog,
                    Collections.singletonList(credential("gemini", preset, flash.key, extra.key)), true, true, true);
            assertEquals(2, rows.size());
            assertEquals(flash.key, rows.get(0).model.key);
            assertEquals(argon.key, rows.get(1).model.key);
            assertEquals(null, AiCodexState.findUpdatedModelRow(rows, extra.key, true));
        }
        assertEquals(2, AiCodexState.computeRows(catalog, Collections.emptyList(), true, false, false).size());
    }

    private CredentialSummary credential(String provider, String preset, String... keys) {
        return new CredentialSummary("test", "테스트", provider, "…test", Collections.emptyMap(),
                Arrays.asList(keys), new CredentialSummary.LimitsConfig(preset, 10, 250, 40, 8),
                CredentialSummary.DailyUsage.empty(), "ok");
    }

    private AiCodexState.AccessState state(String key, String provider, CredentialSummary... credentials) {
        ModelInfo model = new ModelInfo(key, "테스트 모델", provider, "generic", true, false, "standard");
        ModelInfo.CatalogResponse catalog = new ModelInfo.CatalogResponse(Collections.singletonList(model), Collections.emptyList());
        return AiCodexState.computeRows(catalog, Arrays.asList(credentials), true, true, true).get(0).state;
    }

    @Test public void freeStudioAllowsFlashAndLabelsArgon() {
        CredentialSummary free = credential("gemini", "gemini_free", "gemini/gemini-3.8-flash");
        assertEquals(AiCodexState.AccessState.AVAILABLE, state("gemini/gemini-3.8-flash", "gemini", free));
        assertEquals(AiCodexState.AccessState.PAID_PLAN_REQUIRED, state("gemini/gemini-4-argon", "gemini", free));
        assertEquals(AiCodexState.AccessState.PRESET_RESTRICTED, state("gemini/extra", "gemini", free));
    }

    @Test public void staleFreeModelListDoesNotUnlockArgon() {
        assertEquals(AiCodexState.AccessState.PAID_PLAN_REQUIRED, state("gemini/gemini-4-argon", "gemini",
                credential("gemini", "gemini_free", "gemini/gemini-4-argon")));
    }

    @Test public void paidCredentialTakesPrecedenceOverFreeOne() {
        assertEquals(AiCodexState.AccessState.AVAILABLE, state("gemini/gemini-4-argon", "gemini",
                credential("gemini", "gemini_free"), credential("gemini", "gemini_paid", "gemini/gemini-4-argon")));
        assertEquals(AiCodexState.AccessState.NEEDS_MODEL, state("gemini/gemini-4-argon", "gemini",
                credential("gemini", "gemini_free"), credential("gemini", "gemini_paid")));
    }

    @Test public void vertexAndOtherProvidersNeverUseStudioPaidNotice() {
        for (String provider : Arrays.asList("vertex", "openai", "anthropic")) {
            assertEquals(AiCodexState.AccessState.NEEDS_KEY, state(provider + "/test", provider));
            assertEquals(AiCodexState.AccessState.NEEDS_MODEL, state(provider + "/test", provider,
                    credential(provider, "gemini_free", provider + "/other")));
            assertEquals(AiCodexState.AccessState.AVAILABLE, state(provider + "/test", provider,
                    credential(provider, "custom", provider + "/test")));
        }
    }
}
