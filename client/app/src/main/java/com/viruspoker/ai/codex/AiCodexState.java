package com.viruspoker.ai.codex;

import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Android 프레임워크 의존성이 없는 순수 Java 도감 표시 상태 계산 모듈 (4-8a).
 */
public final class AiCodexState {

    public enum RetryAction {
        NONE,
        LIST_MODELS,
        SYNC_WALLET,
        BOTH
    }

    public enum AccessState {
        CONNECTION_REQUIRED("연결 확인 필요"),
        LOGIN_REQUIRED("로그인 필요"),
        WALLET_PENDING("등록 정보 확인 중"),
        AVAILABLE("사용 가능"),
        NEEDS_MODEL("모델 확인 필요"),
        PAID_PLAN_REQUIRED("유료 플랜 필요"),
        PRESET_RESTRICTED("무료 프리셋 제한"),
        CREDENTIAL_ERROR("연결 확인 필요"),
        NEEDS_KEY("키 등록 필요");

        public final String defaultLabel;

        AccessState(String defaultLabel) {
            this.defaultLabel = defaultLabel;
        }
    }

    public static final class ModelRow {
        public final ModelInfo model;
        public final AccessState state;

        public ModelRow(ModelInfo model, AccessState state) {
            this.model = Objects.requireNonNull(model, "model은 null일 수 없습니다.");
            this.state = Objects.requireNonNull(state, "state는 null일 수 없습니다.");
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ModelRow)) return false;
            ModelRow modelRow = (ModelRow) o;
            return Objects.equals(model.key, modelRow.model.key) && state == modelRow.state;
        }

        @Override
        public int hashCode() {
            return Objects.hash(model.key, state);
        }

        @Override
        public String toString() {
            return "ModelRow{" + model.key + ", " + state + "}";
        }
    }

    private AiCodexState() {
    }

    /**
     * 카탈로그와 인증 정보, 연결/지갑 상태를 받아 도감에 표시할 모델 Row 목록을 순수 계산한다.
     *
     * @param catalog       서버 모델 카탈로그 응답 (null 가능)
     * @param credentials   현재 지갑의 인증 요약 목록 (null 가능)
     * @param connected     서버 연결 여부
     * @param walletAllowed 지갑 사용 허용 여부 (계정 로그인 필요 여부)
     * @param walletReady   지갑 세션 준비 완료 여부
     * @return 순서가 보존되고 중복이 제거된 표시용 ModelRow 불변 목록
     */
    public static List<ModelRow> computeRows(
            ModelInfo.CatalogResponse catalog,
            List<CredentialSummary> credentials,
            boolean connected,
            boolean walletAllowed,
            boolean walletReady
    ) {
        if (catalog == null || catalog.models == null || catalog.models.isEmpty()) {
            return Collections.emptyList();
        }

        List<CredentialSummary> safeCreds = credentials != null ? credentials : Collections.emptyList();
        List<ModelRow> rows = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        for (ModelInfo model : catalog.models) {
            if (model == null || model.key == null || model.key.trim().isEmpty()) {
                continue;
            }
            // 도감에는 지원 목록의 모델만 전시하고 키 등록 중 탐색된 추가 모델은 제외한다.
            if (model.isDynamic) {
                continue;
            }
            if (!seenKeys.add(model.key)) {
                continue;
            }

            AccessState state = determineState(model, safeCreds, connected, walletAllowed, walletReady);
            rows.add(new ModelRow(model, state));
        }

        return Collections.unmodifiableList(rows);
    }

    /**
     * AI 연결 현황 화면에 표시할 고정 지원 모델(6종) Row 목록을 반환한다.
     * 지정된 모델이 없으면 빈 목록을 반환한다.
     */
    public static List<ModelRow> computeExposedRows(
            ModelInfo.CatalogResponse catalog,
            List<CredentialSummary> credentials,
            boolean connected,
            boolean walletAllowed,
            boolean walletReady
    ) {
        List<ModelRow> all = computeRows(catalog, credentials, connected, walletAllowed, walletReady);
        List<ModelRow> exposed = new ArrayList<>();
        for (String key : ModelInfo.exposedModelKeys()) {
            for (ModelRow row : all) {
                if (key.equals(row.model.key)) { exposed.add(row); break; }
            }
        }
        return Collections.unmodifiableList(exposed);
    }

    /**
     * 현재 연결/지갑/카탈로그 상태와 지갑 재시도 가능 여부를 종합하여 동작 가능한 재시도 액션을 결정한다.
     *
     * @param connected              서버 연결 여부
     * @param canRetryWallet         지갑 세션이 재시도 가능한 상태인지 여부 (session.canRetryWalletOpen())
     * @param catalogMissingOrFailed 카탈로그가 없거나 조회 실패했는지 여부
     * @return 실행할 재시도 동작 (연결 끊김 중에는 NONE 반환)
     */
    public static RetryAction evaluateRetryAction(
            boolean connected,
            boolean canRetryWallet,
            boolean catalogMissingOrFailed
    ) {
        if (!connected) {
            // 자동 재접속 진행 중이므로 수동 재시도 버튼을 활성화하지 않는다.
            return RetryAction.NONE;
        }

        boolean needCatalog = catalogMissingOrFailed;
        boolean needWallet = canRetryWallet;

        if (needCatalog && needWallet) {
            return RetryAction.BOTH;
        } else if (needCatalog) {
            return RetryAction.LIST_MODELS;
        } else if (needWallet) {
            return RetryAction.SYNC_WALLET;
        }
        return RetryAction.NONE;
    }

    /**
     * 기존 호환용 재시도 판별 함수.
     */
    public static RetryAction evaluateRetryAction(
            boolean connected,
            boolean walletAllowed,
            boolean walletReady,
            boolean catalogMissingOrFailed,
            boolean walletOpenFailed
    ) {
        boolean canRetryWallet = walletAllowed && (!walletReady && walletOpenFailed);
        return evaluateRetryAction(connected, canRetryWallet, catalogMissingOrFailed);
    }

    /**
     * 현재 갱신된 Row 목록에서 이전에 선택된 모델 식별자에 해당하는 최신 ModelRow를 찾는다.
     * 연결이 끊겼거나 카탈로그에서 모델이 제거된 경우 null을 반환하여 팝업을 닫도록 유도한다.
     *
     * @param currentRows 최신 계산된 표시용 ModelRow 목록
     * @param selectedKey 사용자가 선택하여 열어둔 모델 식별자
     * @param connected   서버 연결 여부
     * @return 최신 ModelRow, 혹은 무효화되어 닫아야 하는 경우 null
     */
    public static ModelRow findUpdatedModelRow(List<ModelRow> currentRows, String selectedKey, boolean connected) {
        if (!connected || selectedKey == null || currentRows == null || currentRows.isEmpty()) {
            return null;
        }
        for (ModelRow row : currentRows) {
            if (row != null && row.model != null && selectedKey.equals(row.model.key)) {
                return row;
            }
        }
        return null;
    }

    private static AccessState determineState(
            ModelInfo model,
            List<CredentialSummary> credentials,
            boolean connected,
            boolean walletAllowed,
            boolean walletReady
    ) {
        // 1. 연결 확인 필요
        if (!connected) {
            return AccessState.CONNECTION_REQUIRED;
        }
        // 2. 로그인 필요
        if (!walletAllowed) {
            return AccessState.LOGIN_REQUIRED;
        }
        // 3. 등록 정보 확인 중
        if (!walletReady) {
            return AccessState.WALLET_PENDING;
        }

        // 해당 모델의 공급자와 일치하는 인증 정보만 필터링
        List<CredentialSummary> sameProvider = new ArrayList<>();
        for (CredentialSummary c : credentials) {
            if (c != null && model.provider.equals(c.provider)) {
                sameProvider.add(c);
            }
        }

        // 4. 정상 인증 조건을 만족하는 항목이 하나라도 있으면 사용 가능
        boolean hasMatchingKey = false;
        boolean hasOkMatchingKey = false;
        boolean hasAnyOk = false;

        for (CredentialSummary c : sameProvider) {
            boolean restricted = isFreePresetRestricted(model, c);
            boolean containsKey = !restricted && c.modelKeys != null && c.modelKeys.contains(model.key);
            if (containsKey) {
                hasMatchingKey = true;
                if (c.isOk()) {
                    hasOkMatchingKey = true;
                    break;
                }
            }
            if (c.isOk()) {
                hasAnyOk = true;
            }
        }

        if (hasOkMatchingKey) {
            return AccessState.AVAILABLE;
        }

        // 5. 같은 provider이고 modelKeys에 정확한 key가 있으나 모두 isOk=false인 경우
        if (hasMatchingKey) {
            return AccessState.CREDENTIAL_ERROR;
        }

        // 6. 같은 provider의 정상 인증은 있지만 해당 key가 없으면
        if (hasAnyOk) {
            boolean allRestricted = true;
            for (CredentialSummary c : sameProvider) {
                if (c.isOk() && !isFreePresetRestricted(model, c)) allRestricted = false;
            }
            if (allRestricted) {
                return "gemini/gemini-4-argon".equals(model.key)
                        ? AccessState.PAID_PLAN_REQUIRED : AccessState.PRESET_RESTRICTED;
            }
            return AccessState.NEEDS_MODEL;
        }

        // 7. 같은 provider의 인증이 있으나 모두 비정상이면
        if (!sameProvider.isEmpty()) {
            return AccessState.CREDENTIAL_ERROR;
        }

        // 8. 나머지
        return AccessState.NEEDS_KEY;
    }

    private static boolean isFreePresetRestricted(ModelInfo model, CredentialSummary credential) {
        return "gemini".equals(model.provider) && "gemini_free".equals(credential.limits.preset)
                && !"gemini/gemini-3.8-flash".equals(model.key);
    }
}
