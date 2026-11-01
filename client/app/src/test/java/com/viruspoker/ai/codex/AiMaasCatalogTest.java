package com.viruspoker.ai.codex;

import com.viruspoker.ai.model.ModelInfo;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

/** MaaS 안내 정보의 해석과 기존 카탈로그 호환성을 검증한다. */
public class AiMaasCatalogTest {
    @Test
    public void parsesNotesAndShowsStaticModelsWithoutCredentials() {
        ModelInfo.CatalogResponse catalog = ModelInfo.CatalogResponse.fromJson(
                "{\"models\":[{\"key\":\"vertex/openai/gpt-oss-120b-maas\","
                        + "\"label\":\"GPT OSS 120B\",\"provider\":\"vertex\",\"icon_key\":\"gpt\","
                        + "\"reasoning_note\":\"중간 추론\",\"availability_note\":\"호출 권한 확인 필요\"}]}");
        ModelInfo model = catalog.models.get(0);
        assertEquals("중간 추론", model.reasoningNote);
        assertEquals("호출 권한 확인 필요", model.availabilityNote);
        assertEquals("gpt", model.iconKey);
        assertEquals(AiCodexState.AccessState.NEEDS_KEY,
                AiCodexState.computeRows(catalog, Collections.emptyList(), true, true, true).get(0).state);
    }

    @Test
    public void olderServersKeepEmptyNotesAndEqualityTracksNoteChanges() {
        ModelInfo old = ModelInfo.fromJson("{\"key\":\"vertex/test\"}");
        assertEquals("", old.reasoningNote);
        assertEquals("", old.availabilityNote);
        ModelInfo changed = ModelInfo.fromJson("{\"key\":\"vertex/test\",\"availability_note\":\"프리뷰\"}");
        assertNotEquals(old, changed);
    }
}
