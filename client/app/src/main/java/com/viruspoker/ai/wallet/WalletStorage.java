package com.viruspoker.ai.wallet;

/**
 * 기기 로컬에 래핑된 {@code device_key}(IV + 암호문)와 {@code wallet_id}를 영속화하는 저장소 인터페이스.
 */
public interface WalletStorage {

    /** 저장된 지갑 ID를 반환한다. 아직 서버에서 발급받지 않았으면 null. */
    String getWalletId();

    /** 서버의 {@code ai_wallet} 응답으로 확인된 지갑 ID를 저장한다. */
    void setWalletId(String walletId);

    /** 저장된 래핑 키(IV + 암호문)를 읽어 반환한다. 저장된 값이 없으면 null. */
    KeyWrapper.WrappedKey loadWrappedKey();

    /** 래핑된 키(IV + 암호문)를 저장한다. */
    void saveWrappedKey(KeyWrapper.WrappedKey wrappedKey);

    /** Keystore 유실 복구 또는 지갑 초기화 시 저장된 지갑 메타데이터와 래핑 키를 모두 삭제한다. */
    void clear();
}
