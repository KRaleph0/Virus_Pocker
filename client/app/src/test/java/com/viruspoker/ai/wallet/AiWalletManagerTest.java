package com.viruspoker.ai.wallet;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.CredentialSummary;

import org.junit.Test;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 4-2 단계: 기기 키 생성·AES-GCM Envelope Wrapping·앱 재시작 복원·Keystore 유실 복구 및
 * 비밀 값 비노출 JUnit 단위 테스트.
 */
public class AiWalletManagerTest {

    /**
     * 로컬 JVM 테스트에서 AndroidKeyStore와 동일한 AES-256-GCM(12B IV, 128-bit Tag) 래핑을 수행하고
     * Keystore 마스터 키 유실 상황을 시뮬레이션하는 테스트용 구현체.
     */
    private static final class JvmAesGcmKeyWrapper implements KeyWrapper {
        private static final String TRANSFORMATION = "AES/GCM/NoPadding";
        private static final int GCM_TAG_BITS = 128;

        private final SecureRandom rng = new SecureRandom();
        private SecretKey masterKey;

        JvmAesGcmKeyWrapper() {
            rotateMasterKey();
        }

        void rotateMasterKey() {
            byte[] keyBytes = new byte[32];
            rng.nextBytes(keyBytes);
            this.masterKey = new SecretKeySpec(keyBytes, "AES");
        }

        void wipeMasterKey() {
            this.masterKey = null;
        }

        @Override
        public WrappedKey wrap(byte[] plainKey) throws GeneralSecurityException {
            if (masterKey == null) {
                rotateMasterKey();
            }
            byte[] iv = new byte[12];
            rng.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plainKey);
            return new WrappedKey(iv, ct);
        }

        @Override
        public byte[] unwrap(WrappedKey wrapped) throws GeneralSecurityException {
            if (masterKey == null) {
                throw new GeneralSecurityException("Keystore 마스터 키 유실");
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(GCM_TAG_BITS, wrapped.iv));
            return cipher.doFinal(wrapped.ciphertext);
        }

        @Override
        public void resetKey() {
            rotateMasterKey();
        }
    }

    /**
     * 앱 재시작 전후에도 데이터가 유지되는 로컬 저장소 대역.
     */
    private static final class InMemoryWalletStorage implements WalletStorage {
        private String walletId;
        private KeyWrapper.WrappedKey wrappedKey;

        @Override
        public String getWalletId() {
            return walletId;
        }

        @Override
        public void setWalletId(String walletId) {
            this.walletId = walletId;
        }

        @Override
        public KeyWrapper.WrappedKey loadWrappedKey() {
            return wrappedKey;
        }

        @Override
        public void saveWrappedKey(KeyWrapper.WrappedKey wrappedKey) {
            this.wrappedKey = wrappedKey;
        }

        @Override
        public void clear() {
            this.walletId = null;
            this.wrappedKey = null;
        }
    }

    @Test
    public void restoresSameWalletAndDeviceKeyAcrossAppRestarts() {
        InMemoryWalletStorage storage = new InMemoryWalletStorage();
        JvmAesGcmKeyWrapper keyWrapper = new JvmAesGcmKeyWrapper();

        // 1. 최초 실행: 아직 wallet_id가 없고 32바이트 device_key가 새로 생성·래핑됨
        AiWalletManager firstRun = new AiWalletManager(storage, keyWrapper);
        List<String> sentMessages = new ArrayList<>();
        firstRun.onWelcomeReceived(sentMessages::add);

        assertEquals(1, sentMessages.size());
        Map<String, Object> firstOpen = AiJson.parseObject(sentMessages.get(0));
        assertEquals("ai_wallet_open", firstOpen.get("type"));
        assertNull(firstOpen.get("wallet_id"));

        String firstDeviceKeyB64 = AiJson.str(firstOpen, "device_key", "");
        byte[] firstKeyBytes = AiBase64.decode(firstDeviceKeyB64);
        assertEquals(AiWalletManager.DEVICE_KEY_BYTES, firstKeyBytes.length);
        assertNotNull(storage.loadWrappedKey());

        // 서버로부터 ai_wallet 응답 수신 -> wallet_id 영속화
        firstRun.onWalletMessageReceived("{\"type\":\"ai_wallet\",\"wallet_id\":\"w_persisted_01\",\"credentials\":[]}");
        assertEquals("w_persisted_01", firstRun.getWalletId());

        // 2. 앱 재시작 시뮬레이션: 동일한 storage + keyWrapper로 새 매니저 생성
        AiWalletManager secondRun = new AiWalletManager(storage, keyWrapper);
        List<String> reconnectSent = new ArrayList<>();
        secondRun.onWelcomeReceived(reconnectSent::add);

        assertEquals(1, reconnectSent.size());
        Map<String, Object> secondOpen = AiJson.parseObject(reconnectSent.get(0));
        assertEquals("ai_wallet_open", secondOpen.get("type"));
        assertEquals("w_persisted_01", secondOpen.get("wallet_id"));
        assertEquals(firstDeviceKeyB64, secondOpen.get("device_key"));
        assertFalse(secondRun.wasRecoveredFromKeyLoss());
    }

    @Test
    public void recoversSafelyWhenKeystoreKeyIsLostOrTagFails() {
        InMemoryWalletStorage storage = new InMemoryWalletStorage();
        JvmAesGcmKeyWrapper keyWrapper = new JvmAesGcmKeyWrapper();

        AiWalletManager initial = new AiWalletManager(storage, keyWrapper);
        String msg1 = initial.buildWalletOpenMessage();
        String oldKeyB64 = AiJson.str(AiJson.parseObject(msg1), "device_key", "");
        initial.onWalletMessageReceived("{\"type\":\"ai_wallet\",\"wallet_id\":\"w_old_99\",\"credentials\":[]}");
        assertEquals("w_old_99", storage.getWalletId());

        // 기기 변경·잠금화면 초기화 등으로 Keystore 마스터 키가 바뀐 상황(AEADBadTagException) 시뮬레이션
        keyWrapper.rotateMasterKey();

        AiWalletManager afterKeyLoss = new AiWalletManager(storage, keyWrapper);
        AtomicInteger recoveryCallbacks = new AtomicInteger(0);
        afterKeyLoss.addListener(new AiWalletManager.Listener() {
            @Override
            public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
            }

            @Override
            public void onKeyLossRecovered() {
                recoveryCallbacks.incrementAndGet();
            }
        });

        String msg2 = afterKeyLoss.buildWalletOpenMessage();
        Map<String, Object> parsed2 = AiJson.parseObject(msg2);

        // 복호화 실패 시 크래시 없이 기존 wallet_id가 초기화되고 새 32바이트 device_key가 발급되어야 함
        assertTrue(afterKeyLoss.wasRecoveredFromKeyLoss());
        assertEquals(1, recoveryCallbacks.get());
        assertNull(parsed2.get("wallet_id"));
        assertNull(afterKeyLoss.getWalletId());

        String newKeyB64 = AiJson.str(parsed2, "device_key", "");
        assertNotEquals(oldKeyB64, newKeyB64);
        assertEquals(AiWalletManager.DEVICE_KEY_BYTES, AiBase64.decode(newKeyB64).length);

        afterKeyLoss.acknowledgeKeyLossRecovery();
        assertFalse(afterKeyLoss.wasRecoveredFromKeyLoss());
    }

    @Test
    public void neverExposesSecretsInToString() {
        InMemoryWalletStorage storage = new InMemoryWalletStorage();
        JvmAesGcmKeyWrapper keyWrapper = new JvmAesGcmKeyWrapper();
        AiWalletManager mgr = new AiWalletManager(storage, keyWrapper);

        String openJson = mgr.buildWalletOpenMessage();
        String deviceKeyB64 = AiJson.str(AiJson.parseObject(openJson), "device_key", "");
        String ctB64 = AiBase64.encode(storage.loadWrappedKey().ciphertext);

        String managerStr = mgr.toString();
        String wrappedStr = storage.loadWrappedKey().toString();

        assertFalse("toString()에 device_key가 노출되면 안 됨", managerStr.contains(deviceKeyB64));
        assertFalse("toString()에 암호문이 노출되면 안 됨", managerStr.contains(ctB64));
        assertFalse("WrappedKey.toString()에 암호문이 노출되면 안 됨", wrappedStr.contains(ctB64));
    }

    @Test
    public void base64CodecRoundTripsAllLengths() {
        SecureRandom rng = new SecureRandom();
        for (int len : new int[]{0, 1, 2, 3, 4, 12, 16, 31, 32, 33, 48, 64}) {
            byte[] raw = new byte[len];
            rng.nextBytes(raw);
            String encoded = AiBase64.encode(raw);
            byte[] decoded = AiBase64.decode(encoded);
            assertArrayEquals("길이 " + len + " 왕복 실패", raw, decoded);
        }
    }
}
