package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiPersona;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.ai.model.ReasoningLevel;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * 블록 4-3 통합 6인 NPC 캐러셀 선택 상태({@link AiSeatSelection}) 단위 테스트.
 */
public final class AiSeatSelectionTest {

    private AiSeatInfo seat(String aiId, NpcProfile npc, String owner) {
        return new AiSeatInfo(
                aiId,
                1,
                npc.name,
                npc.npcId,
                npc.trait,
                "gemini/gemini-3.8-flash",
                "Gemini 3.8 Flash",
                "gemini",
                ReasoningLevel.MEDIUM,
                false,
                AiPersona.BALANCED,
                npc.trait,
                owner,
                "테스트",
                "READY",
                npc.trait,
                null
        );
    }

    @Test public void emptySeatFocusesFirstAvailableNpcAndLoopsInfinitely() {
        AiSeatInfo cipher = seat("ai_1", NpcProfile.CIPHER, "me");
        AiSeatInfo raven = seat("ai_2", NpcProfile.RAVEN, "other");
        AiSeatSelection selection = new AiSeatSelection(null, Arrays.asList(cipher, raven), true, null);

        assertEquals(NpcProfile.LUKE, selection.focused());
        assertEquals(3, selection.focusedNumber());
        assertEquals(6, selection.totalCount());
        assertEquals(NpcProfile.RAVEN, selection.prevNpc());
        assertEquals(NpcProfile.BYTE, selection.nextNpc());
        assertTrue(selection.canAddFocused());

        selection.moveNext(); // byte
        selection.moveNext(); // jet
        selection.moveNext(); // mocha
        selection.moveNext(); // cipher (wrapped 6 -> 1)
        assertEquals(NpcProfile.CIPHER, selection.focused());
        assertTrue(selection.isFocusedTakenByOther());
        assertFalse(selection.canAddFocused());

        selection.movePrev(); // mocha (wrapped 1 -> 6)
        assertEquals(NpcProfile.MOCHA, selection.focused());
        assertTrue(selection.canAddFocused());
    }

    @Test public void ownSeatEditSupportsRemoveOnCurrentAndSwapOnAvailable() {
        AiSeatInfo myRaven = seat("ai_2", NpcProfile.RAVEN, "me");
        AiSeatInfo otherLuke = seat("ai_3", NpcProfile.LUKE, "other");
        AiSeatSelection selection = new AiSeatSelection(
                myRaven, Arrays.asList(myRaven, otherLuke), true, null);

        assertTrue(selection.isEditMode());
        assertFalse(selection.isHostViewOnly());
        assertEquals(NpcProfile.RAVEN, selection.focused());
        assertTrue(selection.isShowingCurrentSeat());
        assertFalse(selection.isFocusedTakenByOther());
        assertTrue(selection.canRemoveCurrent());
        assertFalse(selection.canSwapToFocused());

        // 다음 칸 루크는 타인이 참가 중이라 교체 불가
        selection.moveNext();
        assertEquals(NpcProfile.LUKE, selection.focused());
        assertTrue(selection.isFocusedTakenByOther());
        assertFalse(selection.canSwapToFocused());
        assertFalse(selection.canRemoveCurrent());

        // 다음 칸 바이트는 미배치 상태라 교체 가능
        selection.moveNext();
        assertEquals(NpcProfile.BYTE, selection.focused());
        assertFalse(selection.isFocusedTakenByOther());
        assertTrue(selection.canSwapToFocused());

        Map<String, Object> swap = AiJson.parseObject(selection.swapMessage());
        assertEquals("update_ai_seat", swap.get("type"));
        assertEquals("ai_2", swap.get("ai_id"));
        assertEquals("byte", swap.get("npc_id"));
        assertFalse(swap.containsKey("credential_id"));

        Map<String, Object> remove = AiJson.parseObject(selection.removeMessage());
        assertEquals("remove_ai_seat", remove.get("type"));
        assertEquals("ai_2", remove.get("ai_id"));
    }

    @Test public void hostManagingOtherPlayerSeatIsLockedToRemoveOnly() {
        AiSeatInfo otherByte = seat("ai_4", NpcProfile.BYTE, "other");
        AiSeatSelection selection = new AiSeatSelection(
                otherByte, Collections.singletonList(otherByte), false, null);

        assertTrue(selection.isHostViewOnly());
        assertFalse(selection.canBrowse());
        assertTrue(selection.canRemoveCurrent());
        assertFalse(selection.canSwapToFocused());

        selection.moveNext();
        selection.select(NpcProfile.MOCHA);
        assertEquals(NpcProfile.BYTE, selection.focused());
    }

    @Test public void liveRoomUpdateRefreshesTakenStateWithoutMovingFocus() {
        AiSeatSelection selection = new AiSeatSelection(null, Collections.emptyList(), true, null);
        assertEquals(NpcProfile.CIPHER, selection.focused());
        assertTrue(selection.canAddFocused());

        selection.updateRoomSeats(Collections.singletonList(seat("ai_1", NpcProfile.CIPHER, "other")));
        assertEquals(NpcProfile.CIPHER, selection.focused());
        assertTrue(selection.isFocusedTakenByOther());
        assertFalse(selection.canAddFocused());
    }

    @Test public void addMessageOmitsConnectionWhenConfirmedMissingAndIncludesWhenPresent() {
        AiSeatSelection noConn = new AiSeatSelection(null);
        Map<String, Object> basic = AiJson.parseObject(noConn.addMessage());
        assertEquals("add_ai_seat", basic.get("type"));
        assertEquals("cipher", basic.get("npc_id"));
        assertFalse(basic.containsKey("credential_id"));
        assertFalse(basic.containsKey("model_key"));

        CredentialSummary.ConnectionOption opt = new CredentialSummary.ConnectionOption(
                "cred_2", "별칭", "openai", "openai/gpt-6-luna", "GPT-6 Luna", "openai", true);
        noConn.setConfirmedConnection(opt);
        Map<String, Object> withConn = AiJson.parseObject(noConn.addMessage());
        assertEquals("cred_2", withConn.get("credential_id"));
        assertEquals("openai/gpt-6-luna", withConn.get("model_key"));
    }
}
