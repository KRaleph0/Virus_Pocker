package com.viruspoker.ai.session;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.ai.wallet.WalletStorage;
import com.viruspoker.ai.wallet.KeyWrapper;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** 계정 필요 서버에서는 게스트의 지갑 재개와 늦은 응답을 차단한다. */
public class AiAccountSessionTest {
    private static final class MemoryStorage implements WalletStorage {
        String id;
        KeyWrapper.WrappedKey wrapped;
        public String getWalletId() { return id; }
        public void setWalletId(String value) { id = value; }
        public KeyWrapper.WrappedKey loadWrappedKey() { return wrapped; }
        public void saveWrappedKey(KeyWrapper.WrappedKey value) { wrapped = value; }
        public void clear() { id = null; wrapped = null; }
    }
    @Test public void guestCannotReopenWalletOrReceiveStaleCredentials() {
        KeyWrapper wrapper = new KeyWrapper() {
            public WrappedKey wrap(byte[] value) { return new WrappedKey(new byte[]{1}, value); }
            public byte[] unwrap(WrappedKey value) { return value.ciphertext; }
            public void resetKey() { }
        };
        AiWalletManager wallet = new AiWalletManager(new MemoryStorage(), wrapper);
        List<String> sent = new ArrayList<>();
        AiSession session = new AiSession(wallet, json -> { sent.add(json); return true; });
        session.welcome();
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"test-wallet\",\"credentials\":[]}"));
        assertTrue(session.isReady());
        assertNotNull(wallet.getLastWalletResponse());
        sent.clear();
        session.welcome(false);
        session.synchronize();
        session.receive(AiJson.parseObject("{\"type\":\"ai_wallet\",\"wallet_id\":\"stale-wallet\"}"));
        assertFalse(session.isReady());
        assertNull(wallet.getLastWalletResponse());
        assertEquals(1, sent.size());
        assertFalse(sent.get(0).contains("device_key"));
        assertTrue(session.statusText().contains("로그인"));
    }
}
