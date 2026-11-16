package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.NpcProfile;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 대기실 통합 NPC 캐러셀 선택 상태.
 * 고정 6인 카탈로그 순환, 방 내 중복 배치 여부, 추가·교체·제외 전이 규칙과 요청 메시지 생성을 캡슐화한다.
 */
public final class AiSeatSelection {
    public final AiSeatInfo original;
    public final boolean editable;

    private final NpcProfile currentSeatNpc;
    private final Set<String> takenNpcIds = new LinkedHashSet<>();
    private NpcProfile focused;
    private CredentialSummary.ConnectionOption confirmedConnection;

    public AiSeatSelection(AiSeatInfo original) {
        this(original, Collections.emptyList(), true, null);
    }

    public AiSeatSelection(
            AiSeatInfo original,
            List<AiSeatInfo> roomSeats,
            boolean editable,
            CredentialSummary.ConnectionOption confirmedConnection
    ) {
        this.original = original;
        this.editable = original == null || editable;
        this.currentSeatNpc = original == null ? null : original.npcProfile();
        this.confirmedConnection = confirmedConnection;
        updateRoomSeats(roomSeats);
        if (original != null) {
            this.focused = currentSeatNpc != null ? currentSeatNpc : NpcProfile.CIPHER;
        } else {
            this.focused = NpcProfile.firstAvailable(takenNpcIds);
        }
    }

    /** 방 내 배치된 NPC 목록을 갱신한다. 사용자가 탐색 중인 포커스 위치는 유지한다. */
    public void updateRoomSeats(List<AiSeatInfo> roomSeats) {
        takenNpcIds.clear();
        if (roomSeats != null) {
            for (AiSeatInfo seat : roomSeats) {
                if (seat == null) continue;
                takenNpcIds.add(seat.npcProfile().npcId);
            }
        }
        if (original != null && currentSeatNpc != null) {
            takenNpcIds.add(currentSeatNpc.npcId);
        }
    }

    /** 현재 캐러셀 중앙에 포커스된 NPC를 반환한다. */
    public NpcProfile focused() {
        return focused;
    }

    /** 이전 순환 NPC(왼쪽 노출 카드)를 반환한다. */
    public NpcProfile prevNpc() {
        return focused.prev();
    }

    /** 다음 순환 NPC(오른쪽 노출 카드)를 반환한다. */
    public NpcProfile nextNpc() {
        return focused.next();
    }

    /** 현재 포커스 기준 카탈로그 상대 오프셋({@code -2..+2})의 NPC를 반환한다. */
    public NpcProfile npcAtOffset(int offset) {
        int size = NpcProfile.CATALOG.size();
        int index = ((focused.ordinal() + offset) % size + size) % size;
        return NpcProfile.CATALOG.get(index);
    }

    /** 드래그 진행도({@code progress}) 기준 중앙에 가장 가까운 프리뷰 NPC를 반환한다. */
    public NpcProfile previewFocused(float progress) {
        return npcAtOffset(CarouselMath.previewCatalogOffset(progress));
    }

    /** 현재 포커스 번호(1~6)를 반환한다. */
    public int focusedNumber() {
        return focused.ordinal() + 1;
    }

    /** 지정 NPC의 카탈로그 순번(1~6)을 반환한다. */
    public int numberOf(NpcProfile npc) {
        return (npc != null ? npc : focused).ordinal() + 1;
    }

    /** 전체 NPC 카탈로그 수(6)를 반환한다. */
    public int totalCount() {
        return NpcProfile.CATALOG.size();
    }

    /** 좌우 캐러셀 이동이 허용되는지 여부를 반환한다 (타인 좌석 관리 모드에서는 고정). */
    public boolean canBrowse() {
        return original == null || editable;
    }

    /** 이전 NPC로 무한 순환 이동한다. */
    public void movePrev() {
        if (canBrowse()) focused = focused.prev();
    }

    /** 다음 NPC로 무한 순환 이동한다. */
    public void moveNext() {
        if (canBrowse()) focused = focused.next();
    }

    /** 지정한 NPC로 직접 포커스를 이동한다. */
    public void select(NpcProfile npc) {
        if (canBrowse() && npc != null) focused = npc;
    }

    /** 기존 NPC 좌석을 열어 둔 편집/관리 모드인지 여부를 반환한다. */
    public boolean isEditMode() {
        return original != null;
    }

    /** 방장이 타인 소유 NPC 좌석을 연 관리 전용 모드인지 여부를 반환한다. */
    public boolean isHostViewOnly() {
        return original != null && !editable;
    }

    /** 현재 포커스가 이 좌석에 원래 배치되어 있던 NPC와 같은지 여부를 반환한다. */
    public boolean isShowingCurrentSeat() {
        return isShowingCurrentSeat(focused);
    }

    /** 지정한 NPC가 이 좌석에 원래 배치되어 있던 NPC와 같은지 여부를 반환한다. */
    public boolean isShowingCurrentSeat(NpcProfile npc) {
        return original != null && currentSeatNpc == npc;
    }

    /** 지정한 NPC가 현재 방에 참가 중인지 여부를 반환한다. */
    public boolean isTaken(NpcProfile npc) {
        return npc != null && takenNpcIds.contains(npc.npcId);
    }

    /** 지정한 NPC가 다른 좌석에 의해 이미 참가 중인지 여부를 반환한다. */
    public boolean isTakenByOther(NpcProfile npc) {
        if (npc == null) return false;
        if (original != null && npc == currentSeatNpc) return false;
        return takenNpcIds.contains(npc.npcId);
    }

    /** 현재 포커스된 NPC가 다른 좌석에 이미 참가 중인지 여부를 반환한다. */
    public boolean isFocusedTakenByOther() {
        return isTakenByOther(focused);
    }

    /** 빈 좌석 모드에서 현재 포커스 NPC를 추가할 수 있는지 여부를 반환한다. */
    public boolean canAddFocused() {
        return canAdd(focused);
    }

    /** 빈 좌석 모드에서 지정한 NPC를 추가할 수 있는지 여부를 반환한다. */
    public boolean canAdd(NpcProfile npc) {
        return original == null && npc != null && !isTakenByOther(npc);
    }

    /** 편집 모드에서 현재 포커스된 가용 NPC로 교체할 수 있는지 여부를 반환한다. */
    public boolean canSwapToFocused() {
        return canSwapTo(focused);
    }

    /** 편집 모드에서 지정한 NPC로 교체할 수 있는지 여부를 반환한다. */
    public boolean canSwapTo(NpcProfile npc) {
        return original != null && editable && npc != null
                && !isShowingCurrentSeat(npc) && !isTakenByOther(npc);
    }

    /** 기존 좌석 모드에서 현재 좌석 NPC를 제외할 수 있는지 여부를 반환한다. */
    public boolean canRemoveCurrent() {
        return canRemove(focused);
    }

    /** 기존 좌석 모드에서 지정한 NPC(현재 배치 좌석)를 제외할 수 있는지 여부를 반환한다. */
    public boolean canRemove(NpcProfile npc) {
        return original != null && isShowingCurrentSeat(npc);
    }

    public Set<String> takenNpcIds() {
        return Collections.unmodifiableSet(takenNpcIds);
    }

    public CredentialSummary.ConnectionOption confirmedConnection() {
        return confirmedConnection;
    }

    public void setConfirmedConnection(CredentialSummary.ConnectionOption confirmedConnection) {
        this.confirmedConnection = confirmedConnection;
    }

    /** 사용 가능한 정상 인증 정보가 1개 이상 있는지 확인한다. */
    public static boolean hasUsableCredential(List<CredentialSummary> credentials) {
        if (credentials == null) return false;
        for (CredentialSummary credential : credentials) {
            if (credential != null && credential.isOk() && !credential.modelKeys.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** 빈 좌석에 현재 포커스 NPC를 추가하는 요청 JSON을 생성한다. */
    public String addMessage() {
        if (confirmedConnection != null
                && !confirmedConnection.modelKey.isEmpty()
                && !confirmedConnection.credentialId.isEmpty()) {
            return AiProtocolMessages.addAiSeat(
                    focused.npcId,
                    confirmedConnection.modelKey,
                    confirmedConnection.credentialId
            );
        }
        return AiProtocolMessages.addAiSeat(focused.npcId);
    }

    /** 기존 좌석을 현재 포커스 NPC로 교체하는 요청 JSON을 생성한다. */
    public String swapMessage() {
        if (original == null) return addMessage();
        return AiProtocolMessages.updateAiSeatNpc(original.aiId, focused.npcId, null, null);
    }

    /** 현재 좌석 NPC를 방에서 제외하는 요청 JSON을 생성한다. */
    public String removeMessage() {
        return original == null ? null : AiProtocolMessages.removeAiSeat(original.aiId);
    }
}
