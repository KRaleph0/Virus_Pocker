package com.viruspoker.ai.wallet;

import java.security.GeneralSecurityException;

/**
 * 32바이트 기기 키({@code device_key})를 하드웨어/시스템 마스터 키로 암호화(Envelope Wrapping)하고
 * 복호화(Unwrapping)하는 인터페이스.
 *
 * <p>안드로이드 런타임에서는 {@link AndroidKeystoreKeyWrapper}가 {@code AndroidKeyStore}의
 * {@code AES/GCM/NoPadding} 대칭키를 사용하며, JUnit 단위 테스트에서는 표준 JCA AES-GCM 구현체로
 * 암복호화 및 키 유실 복구 시나리오를 검증한다.</p>
 */
public interface KeyWrapper {

    /**
     * 평문 {@code device_key}(32바이트)를 래핑하여 IV와 암호문을 반환한다.
     */
    WrappedKey wrap(byte[] plainKey) throws GeneralSecurityException;

    /**
     * 저장된 IV와 암호문을 언래핑하여 원본 32바이트 {@code device_key}를 복원한다.
     * Keystore 키 유실이나 태그 불일치 시 {@link GeneralSecurityException}을 던진다.
     */
    byte[] unwrap(WrappedKey wrapped) throws GeneralSecurityException;

    /**
     * 손상되었거나 무효화된 마스터 키를 삭제하여 새 키가 생성되도록 초기화한다.
     */
    void resetKey();

    /**
     * AES-GCM으로 래핑된 기기 키의 초기화 벡터(IV)와 암호문(Ciphertext + Auth Tag) 묶음.
     */
    final class WrappedKey {
        public final byte[] iv;
        public final byte[] ciphertext;

        public WrappedKey(byte[] iv, byte[] ciphertext) {
            if (iv == null || iv.length == 0) {
                throw new IllegalArgumentException("IV가 비어 있습니다.");
            }
            if (ciphertext == null || ciphertext.length == 0) {
                throw new IllegalArgumentException("암호문이 비어 있습니다.");
            }
            this.iv = iv.clone();
            this.ciphertext = ciphertext.clone();
        }

        @Override
        public String toString() {
            // 비밀 값이나 암호문 바이트가 로그에 노출되지 않도록 길이만 표시
            return "WrappedKey{ivLen=" + iv.length + ", ctLen=" + ciphertext.length + "}";
        }
    }
}
