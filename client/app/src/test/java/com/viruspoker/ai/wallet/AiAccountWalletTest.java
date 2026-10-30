package com.viruspoker.ai.wallet;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.session.AiSession;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** 계정 복원은 기기 키에 의존하지 않고 기존 지갑 이전은 확인 응답 뒤에만 정리한다. */
public class AiAccountWalletTest {
    private static final class Storage implements WalletStorage {
        String id;
        KeyWrapper.WrappedKey wrapped;
        public String getWalletId() { return id; }
        public void setWalletId(String value) { id = value; }
        public KeyWrapper.WrappedKey loadWrappedKey() { return wrapped; }
        public void saveWrappedKey(KeyWrapper.WrappedKey value) { wrapped = value; }
        public void clear() { id = null; wrapped = null; }
    }
    private static final class Wrapper implements KeyWrapper {
        boolean lost;
        int reads;
        public WrappedKey wrap(byte[] value) { return new WrappedKey(new byte[]{1}, value.clone()); }
        public byte[] unwrap(WrappedKey value) throws GeneralSecurityException {
            reads++;
            if (lost) throw new GeneralSecurityException("가짜 키 유실");
            return value.ciphertext.clone();
        }
        public void resetKey() { }
    }
    private final Storage storage = new Storage();
    private final Wrapper wrapper = new Wrapper();
    private final AiWalletManager wallet = new AiWalletManager(storage, wrapper);

    private void seedLegacy() {
        wallet.buildWalletOpenMessage();
        wallet.onWalletMessageReceived("{\"type\":\"ai_wallet\",\"wallet_id\":\"old-device-wallet\"}");
    }

    @Test public void accountOpenDoesNotReadOrSendDeviceKeyEvenAfterKeyLoss() {
        seedLegacy();
        wrapper.lost = true;
        List<String> sent = new ArrayList<>();
        AiSession session = new AiSession(wallet, json -> { sent.add(json); return true; });
        session.welcome(true, true);
        Map<String, Object> open = AiJson.parseObject(sent.get(0));
        assertEquals(1, open.size());
        assertEquals("ai_wallet_open", open.get("type"));
        assertEquals(0, wrapper.reads);
        assertEquals("old-device-wallet", storage.id);
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"scope\":\"account\",\"wallet_id\":\"account-a\"}"));
        assertTrue(session.isReady());
        assertEquals("old-device-wallet", storage.id);
    }

    @Test public void migrationRetainsLegacyOnRequestAndErrorClearsOnlyOnAck() {
        seedLegacy();
        Map<String, Object> request = AiJson.parseObject(wallet.buildLegacyMigrationMessage());
        assertEquals("ai_wallet_migrate", request.get("type"));
        assertEquals("old-device-wallet", request.get("wallet_id"));
        assertNotNull(request.get("device_key"));
        wallet.onWalletMessageReceived("{\"scope\":\"account\",\"wallet_id\":\"account-a\"}");
        assertTrue(wallet.hasLegacyWallet());
        wallet.onWalletMessageReceived("{\"scope\":\"account\",\"wallet_id\":\"account-a\",\"migration_complete\":true}");
        assertFalse(wallet.hasLegacyWallet());
        assertNull(storage.wrapped);
        assertEquals("account-a", wallet.getLastWalletResponse().walletId);
    }

    @Test public void keyLossCannotSendNewKeyAsLegacyProof() {
        seedLegacy();
        wrapper.lost = true;
        try {
            wallet.buildLegacyMigrationMessage();
            fail("키가 유실된 기존 지갑은 이전할 수 없어야 한다");
        } catch (IllegalStateException expected) {
            assertFalse(wallet.hasLegacyWallet());
        }
    }

    @Test public void logoutAndAccountSwitchDropPreviousSnapshot() {
        AiSession session = new AiSession(wallet, json -> true);
        session.welcome(true, true);
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"scope\":\"account\",\"wallet_id\":\"account-a\",\"credentials\":[{\"id\":\"fake-credential\"}]}"));
        assertEquals(1, wallet.getCredentials().size());
        session.welcome(false, true);
        assertTrue(wallet.getCredentials().isEmpty());
        assertNull(wallet.getLastWalletResponse());
        session.welcome(true, true);
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"scope\":\"account\",\"wallet_id\":\"account-b\"}"));
        assertEquals("account-b", wallet.getLastWalletResponse().walletId);
        assertNull(storage.id);
    }

    @Test public void accountSessionRejectsLegacyResponse() {
        AiSession session = new AiSession(wallet, json -> true);
        session.welcome(true, true);
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"old-wallet\"}"));
        assertFalse(session.isReady());
        assertNull(storage.id);
    }
}
