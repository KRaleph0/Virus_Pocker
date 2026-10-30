package com.viruspoker.net;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.wallet.AiBase64;
import com.viruspoker.ai.wallet.KeyWrapper;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 로그인·자리 복귀·폐기 대기 토큰을 하나의 인증된 암호문으로 저장한다. */
public final class SessionCredentials {
    public interface Storage {
        String read();
        void write(String ciphertext);
    }

    private final Storage storage;
    private final KeyWrapper wrapper;
    private String sessionToken;
    private String accountToken;
    private String pendingLogout;

    public SessionCredentials(Storage storage, KeyWrapper wrapper) {
        this.storage = storage;
        this.wrapper = wrapper;
        try {
            String encoded = storage.read();
            if (encoded == null) return;
            String[] parts = encoded.split(":", -1);
            if (parts.length != 3 || !"1".equals(parts[0])) throw new IllegalArgumentException();
            byte[] bytes = wrapper.unwrap(new KeyWrapper.WrappedKey(
                    AiBase64.decode(parts[1]), AiBase64.decode(parts[2])));
            Map<String, Object> data = AiJson.parseObject(new String(bytes, StandardCharsets.UTF_8));
            java.util.Arrays.fill(bytes, (byte) 0);
            sessionToken = AiJson.nullableStr(data, "session");
            accountToken = AiJson.nullableStr(data, "account");
            pendingLogout = AiJson.nullableStr(data, "logout");
        } catch (Exception ignored) {
            sessionToken = accountToken = pendingLogout = null;
            discardStored();
        }
    }

    public String sessionToken() { return sessionToken; }
    public String accountToken() { return accountToken; }
    public String pendingLogout() { return pendingLogout; }

    /** 오프라인에서도 로컬 권한을 즉시 폐기하고 서버 확인까지 폐기 요청을 보관한다. */
    public void logout() {
        if (accountToken != null) pendingLogout = accountToken;
        sessionToken = accountToken = null;
        save();
    }

    /** 다른 계정 로그인 전 기존 계정 폐기도 함께 예약한다. */
    public void beginLogin() { logout(); }

    public void welcome(String session, String issuedAccount, boolean guest, boolean logoutAck) {
        sessionToken = session;
        if (guest) accountToken = null;
        else if (issuedAccount != null) accountToken = issuedAccount;
        if (logoutAck) pendingLogout = null;
        save();
    }

    private void save() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("session", sessionToken);
        data.put("account", accountToken);
        data.put("logout", pendingLogout);
        byte[] plain = AiJson.toJson(data).getBytes(StandardCharsets.UTF_8);
        try {
            KeyWrapper.WrappedKey encrypted = wrapper.wrap(plain);
            storage.write("1:" + AiBase64.encode(encrypted.iv) + ":" + AiBase64.encode(encrypted.ciphertext));
        } catch (Exception ignored) {
            // 저장 실패 시 평문으로 대체하지 않는다. 다음 실행은 재로그인이 필요하다.
            wrapper.resetKey();
            discardStored();
        } finally {
            java.util.Arrays.fill(plain, (byte) 0);
        }
    }

    private void discardStored() {
        try { storage.write(null); } catch (RuntimeException ignored) { /* 다음 접근에서 다시 확인한다. */ }
    }
}
