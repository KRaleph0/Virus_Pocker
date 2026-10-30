package com.viruspoker.ai.wallet;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Android Keystore의 하드웨어/시스템 보안 영역 내에 256비트 AES-GCM 마스터 키를 생성하고,
 * 앱의 32바이트 {@code device_key}를 Envelope Encryption으로 래핑·언래핑하는 구현체 (명세 6.4).
 */
public final class AndroidKeystoreKeyWrapper implements KeyWrapper {

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private final String alias;

    public AndroidKeystoreKeyWrapper() { this("vp_ai_wallet_master_key_v1"); }

    /** 용도마다 별도 키를 사용하여 로그인 정보와 AI 지갑의 초기화를 분리한다. */
    public AndroidKeystoreKeyWrapper(String alias) { this.alias = alias; }
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    @Override
    public WrappedKey wrap(byte[] plainKey) throws GeneralSecurityException {
        if (plainKey == null || plainKey.length == 0) {
            throw new IllegalArgumentException("래핑할 키 바이트가 비어 있습니다.");
        }
        SecretKey masterKey = getOrCreateMasterKey();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, masterKey);
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plainKey);
        return new WrappedKey(iv, ciphertext);
    }

    @Override
    public byte[] unwrap(WrappedKey wrapped) throws GeneralSecurityException {
        if (wrapped == null) {
            throw new IllegalArgumentException("언래핑할 데이터가 null입니다.");
        }
        SecretKey masterKey = getExistingMasterKey();
        if (masterKey == null) {
            throw new GeneralSecurityException("Android Keystore 마스터 키가 존재하지 않습니다.");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, wrapped.iv);
        cipher.init(Cipher.DECRYPT_MODE, masterKey, spec);
        return cipher.doFinal(wrapped.ciphertext);
    }

    @Override
    public void resetKey() {
        try {
            KeyStore ks = loadKeyStore();
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias);
            }
        } catch (Exception ignored) {
            // Keystore 초기화 실패 시 다음 getOrCreateMasterKey에서 덮어쓴다.
        }
    }

    private SecretKey getExistingMasterKey() throws GeneralSecurityException {
        KeyStore ks = loadKeyStore();
        if (!ks.containsAlias(alias)) {
            return null;
        }
        KeyStore.Entry entry = ks.getEntry(alias, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        return null;
    }

    private SecretKey getOrCreateMasterKey() throws GeneralSecurityException {
        SecretKey existing = getExistingMasterKey();
        if (existing != null) {
            return existing;
        }
        KeyGenerator keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
        );
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        keyGenerator.init(spec);
        return keyGenerator.generateKey();
    }

    private static KeyStore loadKeyStore() throws GeneralSecurityException {
        try {
            KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            return ks;
        } catch (IOException e) {
            throw new GeneralSecurityException("AndroidKeyStore 로드 실패", e);
        }
    }

    @Override
    public String toString() {
        return "AndroidKeystoreKeyWrapper{alias=" + alias + "}";
    }
}
