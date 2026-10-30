package com.viruspoker.net;

import com.viruspoker.ai.wallet.KeyWrapper;
import org.junit.Test;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import static org.junit.Assert.*;

/** 실제 AES-GCM으로 재실행·오프라인 로그아웃·변조·키 유실을 검증한다. */
public class SessionCredentialsTest {
    private static final class Storage implements SessionCredentials.Storage {
        String value;
        @Override public String read() { return value; }
        @Override public void write(String encrypted) { value = encrypted; }
    }

    private static final class Wrapper implements KeyWrapper {
        SecretKey key;
        boolean fail;
        @Override public WrappedKey wrap(byte[] plain) throws GeneralSecurityException {
            if (fail) throw new GeneralSecurityException("fake failure");
            if (key == null) {
                KeyGenerator generator = KeyGenerator.getInstance("AES");
                generator.init(256);
                key = generator.generateKey();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return new WrappedKey(cipher.getIV(), cipher.doFinal(plain));
        }
        @Override public byte[] unwrap(WrappedKey wrapped) throws GeneralSecurityException {
            if (key == null) throw new GeneralSecurityException("fake missing key");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, wrapped.iv));
            return cipher.doFinal(wrapped.ciphertext);
        }
        @Override public void resetKey() { key = null; }
    }

    @Test public void persistedTokensAreEncryptedAndRestoreTogether() {
        Storage storage = new Storage();
        Wrapper wrapper = new Wrapper();
        SessionCredentials tokens = new SessionCredentials(storage, wrapper);
        tokens.welcome("fake-session", "fake-account", false, false);
        assertFalse(storage.value.contains("fake-session"));
        assertFalse(storage.value.contains("fake-account"));
        SessionCredentials restored = new SessionCredentials(storage, wrapper);
        assertEquals("fake-session", restored.sessionToken());
        assertEquals("fake-account", restored.accountToken());
    }

    @Test public void offlineLogoutSurvivesRestartWithoutRestoringAccount() {
        Storage storage = new Storage();
        Wrapper wrapper = new Wrapper();
        SessionCredentials tokens = new SessionCredentials(storage, wrapper);
        tokens.welcome("fake-session", "fake-account", false, false);
        tokens.logout();
        tokens = new SessionCredentials(storage, wrapper);
        assertNull(tokens.accountToken());
        assertNull(tokens.sessionToken());
        assertEquals("fake-account", tokens.pendingLogout());
        tokens.welcome("guest-session", null, true, false);
        assertEquals("fake-account", tokens.pendingLogout());
        tokens.welcome("guest-session", null, true, true);
        assertNull(new SessionCredentials(storage, wrapper).pendingLogout());
    }

    @Test public void switchingAccountsCannotReusePreviousSessionOrCredential() {
        Storage storage = new Storage();
        Wrapper wrapper = new Wrapper();
        SessionCredentials tokens = new SessionCredentials(storage, wrapper);
        tokens.welcome("session-a", "account-a", false, false);
        tokens.beginLogin();
        assertNull(tokens.sessionToken());
        assertNull(tokens.accountToken());
        tokens.welcome("session-b", "account-b", false, true);
        tokens = new SessionCredentials(storage, wrapper);
        assertEquals("account-b", tokens.accountToken());
        assertEquals("session-b", tokens.sessionToken());
        assertNull(tokens.pendingLogout());
    }

    @Test public void keyLossAndTamperingDiscardCredentials() {
        for (boolean keyLoss : new boolean[]{true, false}) {
            Storage storage = new Storage();
            Wrapper wrapper = new Wrapper();
            SessionCredentials tokens = new SessionCredentials(storage, wrapper);
            tokens.welcome("fake-session", "fake-account", false, false);
            if (keyLoss) wrapper.resetKey();
            else {
                int index = storage.value.lastIndexOf(':') + 1;
                char replacement = storage.value.charAt(index) == 'A' ? 'B' : 'A';
                storage.value = storage.value.substring(0, index) + replacement + storage.value.substring(index + 1);
            }
            SessionCredentials restored = new SessionCredentials(storage, wrapper);
            assertNull(restored.sessionToken());
            assertNull(restored.accountToken());
            assertNull(storage.value);
        }
    }

    @Test public void encryptionFailureNeverFallsBackToPlaintext() {
        Storage storage = new Storage();
        Wrapper wrapper = new Wrapper();
        SessionCredentials tokens = new SessionCredentials(storage, wrapper);
        tokens.welcome("fake-session", "fake-account", false, false);
        wrapper.fail = true;
        tokens.logout();
        assertNull(storage.value);
        assertNull(tokens.accountToken());
        assertNull(new SessionCredentials(storage, wrapper).sessionToken());
    }

    @Test public void expiryWelcomeClearsOnlyAccountAndKeepsGuestReconnect() {
        Storage storage = new Storage();
        Wrapper wrapper = new Wrapper();
        SessionCredentials tokens = new SessionCredentials(storage, wrapper);
        tokens.welcome("fake-session", "fake-account", false, false);
        tokens.welcome("guest-session", null, true, false);
        SessionCredentials restored = new SessionCredentials(storage, wrapper);
        assertEquals("guest-session", restored.sessionToken());
        assertNull(restored.accountToken());
    }
}
