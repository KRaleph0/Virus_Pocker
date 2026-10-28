package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.*;
import java.util.List;

/** 좌석 편집 초안. 기존 인증 정보는 명시적으로 다른 항목을 고른 경우에만 교체한다. */
public final class AiSeatSelection {
    public final AiSeatInfo original;
    public AiPersona persona;
    public String credentialId;
    public String modelKey;

    public AiSeatSelection(AiSeatInfo original) {
        this.original = original;
        persona = original == null ? AiPersona.BALANCED : original.persona;
        modelKey = original == null ? null : original.modelKey;
    }

    public void chooseCredential(CredentialSummary credential) {
        credentialId = credential == null ? null : credential.id;
        modelKey = credential == null ? (original == null ? null : original.modelKey)
                : (credential.modelKeys.isEmpty() ? null : credential.modelKeys.get(0));
    }

    public boolean isValid(List<CredentialSummary> credentials) {
        if (original != null && credentialId == null) return true;
        for (CredentialSummary credential : credentials) {
            if (credential.id.equals(credentialId)) {
                return credential.isOk() && credential.modelKeys.contains(modelKey);
            }
        }
        return false;
    }

    public String message() {
        if (original == null) return AiProtocolMessages.addAiSeat(modelKey, credentialId, persona);
        return AiProtocolMessages.updateAiSeat(original.aiId, ReasoningLevel.MEDIUM, persona,
                credentialId == null ? null : modelKey, credentialId);
    }
}
