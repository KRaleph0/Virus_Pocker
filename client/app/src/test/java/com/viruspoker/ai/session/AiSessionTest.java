package com.viruspoker.ai.session;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.wallet.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 접속·재접속·지갑 손상 때 요청이 잘못된 지갑에 전송되지 않는지 검사한다. */
public class AiSessionTest {
    private static final class MemoryStorage implements WalletStorage {
        String id;
        KeyWrapper.WrappedKey wrapped;
        public String getWalletId() { return id; }
        public void setWalletId(String id) { this.id = id; }
        public KeyWrapper.WrappedKey loadWrappedKey() { return wrapped; }
        public void saveWrappedKey(KeyWrapper.WrappedKey value) { wrapped = value; }
        public void clear() { id = null; wrapped = null; }
    }
    private final MemoryStorage storage = new MemoryStorage();
    private final AiWalletManager wallet = new AiWalletManager(storage, new KeyWrapper() {
        public WrappedKey wrap(byte[] key) { return new WrappedKey(new byte[12], key); }
        public byte[] unwrap(WrappedKey key) { return key.ciphertext.clone(); }
        public void resetKey() { }
    });
    private final List<String> sent = new ArrayList<>();
    private final AiSession session = new AiSession(wallet, json -> { sent.add(json); return true; });

    @Test public void duplicateScreenSyncDoesNotCreateDuplicateWallet() {
        session.welcome();
        session.synchronize();
        session.synchronize();
        assertEquals(2, sent.size());
        assertFalse(session.isReady());
        assertEquals("ai_wallet_open", AiJson.parseObject(sent.get(0)).get("type"));
    }

    @Test public void onlyServerAcknowledgementUnlocksRequests() {
        session.welcome();
        try { session.sendJson("{}"); fail(); } catch (IllegalStateException expected) { }
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"wallet1\",\"credentials\":[]}"));
        assertTrue(session.isReady());
        session.sendJson("{\"type\":\"list_ai_models\"}");
        assertEquals(3, sent.size());
    }

    @Test public void reconnectReopensSameWalletButBlocksStaleSession() {
        session.welcome();
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"wallet1\"}"));
        String firstKey = (String) AiJson.parseObject(sent.get(0)).get("device_key");
        session.disconnected();
        assertFalse(session.isReady());
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"stale\"}"));
        assertEquals("wallet1", wallet.getWalletId());
        session.welcome();
        Map<String, Object> open = AiJson.parseObject(sent.get(2));
        assertEquals("wallet1", open.get("wallet_id"));
        assertEquals(firstKey, open.get("device_key"));
    }

    @Test public void rejectedOpenCanBeRetriedWithoutPretendingSuccess() {
        session.welcome();
        session.receive(AiJson.parseObject("{\"type\":\"error\",\"request\":\"ai_wallet_open\"}"));
        assertFalse(session.isReady());
        session.synchronize();
        assertEquals(4, sent.size());
    }

    @Test public void missingWrappedKeyClearsOldWalletIdentity() {
        storage.id = "orphaned-wallet";
        Map<String, Object> message = AiJson.parseObject(wallet.buildWalletOpenMessage());
        assertFalse(message.containsKey("wallet_id"));
        assertTrue(wallet.wasRecoveredFromKeyLoss());
        assertNotNull(storage.wrapped);
    }

    @Test public void failedTransportDoesNotUnlockOrExposeException() {
        AiSession failed = new AiSession(wallet, json -> { throw new IllegalStateException("FAKE_SECRET"); });
        failed.welcome();
        assertFalse(failed.isReady());
        assertFalse(failed.statusText().contains("FAKE_SECRET"));
    }
}
