package com.viruspoker.ai.result;

import com.viruspoker.ai.brand.AiBrand;
import com.viruspoker.ai.model.AiJson;
import org.junit.Test;
import static org.junit.Assert.*;

/** 판·소유자 경계와 수신 순서가 화면에 잘못된 사용량을 붙이지 않는지 검증한다. */
public class AiResultStoreTest {
    private final AiResultStore store = new AiResultStore();

    private void receive(String json) {
        java.util.Map<String, Object> message = AiJson.parseObject(json);
        store.receive(AiJson.str(message, "type", ""), message);
    }

    private void result(String room, String id) {
        receive("{\"type\":\"room\",\"code\":\"" + room + "\",\"state\":\"WAITING\",\"last_result\":{"
                + "\"result_id\":\"" + id + "\",\"nickname\":\"Ada\",\"ai_stats\":[{\"ai_id\":\"one\",\"calls\":3,"
                + "\"icon_key\":\"claude\",\"highlight_label\":\"마지막 속마음\",\"highlight_reason\":\"검증용 근거\"},"
                + "{\"ai_id\":\"two\",\"calls\":2}]}}");
    }

    private void usage(String room, String id) {
        receive("{\"type\":\"ai_usage\",\"room_code\":\"" + room + "\",\"result_id\":\"" + id
                + "\",\"items\":[{\"ai_id\":\"one\",\"input_tokens\":40,\"output_tokens\":20}]}");
    }

    @Test public void publicResultDoesNotInventTokensForOtherOwners() {
        result("A", "1"); usage("A", "1");
        assertEquals(60, store.ownedUsage("one").totalTokens);
        assertNull(store.ownedUsage("two"));
        assertEquals(5, store.result().summary.totalCalls());
        assertEquals("검증용 근거", store.result().detail("one").reason);
        assertEquals("마지막 속마음", store.result().detail("one").label);
        assertEquals("결정적 속마음", store.result().detail("two").label);
    }

    @Test public void mismatchedResultOrRoomIsIgnored() {
        result("A", "1"); usage("A", "old"); usage("B", "1");
        assertNull(store.usage());
    }

    @Test public void repeatedRoomKeepsMatchingUsageButNewResultClearsIt() {
        result("A", "1"); usage("A", "1"); result("A", "1");
        assertNotNull(store.ownedUsage("one"));
        result("A", "2"); assertNull(store.usage());
    }

    @Test public void newGameClearsPreviousResultAndRejectsDelayedUsage() {
        result("A", "1"); usage("A", "1");
        receive("{\"type\":\"room\",\"code\":\"A\",\"state\":\"PLAYING\"}");
        usage("A", "1"); assertNull(store.result()); assertNull(store.usage());
    }

    @Test public void leavingOrSwitchingRoomClearsData() {
        result("A", "1"); usage("A", "1");
        receive("{\"type\":\"left_room\"}"); assertNull(store.result()); assertNull(store.usage());
        result("A", "1"); usage("A", "1"); result("B", "1"); assertNull(store.usage());
    }

    @Test public void reconnectDoesNotRestorePrivateUsageFromPublicResult() {
        result("A", "1"); usage("A", "1"); store.disconnected();
        assertNotNull(store.result()); assertNull(store.usage());
        receive("{\"type\":\"welcome\"}"); assertNull(store.result());
        result("A", "1"); assertNull(store.ownedUsage("one"));
    }

    @Test public void oldServerWithoutResultIdShowsPublicStatsOnly() {
        result("A", ""); usage("A", "");
        assertEquals(2, store.result().summary.items.size()); assertNull(store.usage());
        assertEquals("", store.result().detail("missing").reason);
    }

    @Test public void usageBeforeResultIsDiscardedRatherThanAttachedToNextGame() {
        usage("A", "1"); result("A", "1"); assertNull(store.usage());
    }

    @Test public void brandKeysAreExplicitAndUnknownKeysUseGeneric() {
        for (AiBrand brand : AiBrand.values()) assertSame(brand, AiBrand.fromKey(brand.key));
        assertSame(AiBrand.GENERIC, AiBrand.fromKey("future-provider"));
        assertSame(AiBrand.GENERIC, AiBrand.fromKey(null));
    }

    @Test public void detailParsesNpcIdAndNpcTraitWithNicknameFallback() {
        receive("{\"type\":\"room\",\"code\":\"R1\",\"state\":\"WAITING\",\"last_result\":{"
                + "\"result_id\":\"r_npc\",\"nickname\":\"Ada\",\"ai_stats\":["
                + "{\"ai_id\":\"s1\",\"npc_id\":\"cipher\",\"npc_trait\":\"집착형\",\"calls\":2},"
                + "{\"ai_id\":\"s2\",\"nickname\":\"바이트\",\"calls\":1}"
                + "]}}");
        assertEquals("cipher", store.result().detail("s1").npcId);
        assertEquals("집착형", store.result().detail("s1").npcTrait);
        assertEquals("byte", store.result().detail("s2").npcId);
        assertEquals("허풍쟁이", store.result().detail("s2").npcTrait);
    }
}
