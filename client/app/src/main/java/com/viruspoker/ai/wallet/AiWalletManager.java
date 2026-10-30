package com.viruspoker.ai.wallet;

import android.content.Context;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.ModelInfo;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 기기 키({@code device_key}, 32B) 생성·래핑·복구 및 서버 AI 지갑 세션을 관리하는 매니저 (4-2 단계).
 *
 * <h3>핵심 보안 및 복구 규칙 (명세 6.4 ~ 6.6)</h3>
 * <ul>
 *   <li>최초 실행 시 {@link SecureRandom}으로 32바이트 무작위 {@code device_key}를 생성하고,
 *       {@link KeyWrapper}(Android Keystore {@code AES/GCM/NoPadding})로 래핑하여
 *       {@link WalletStorage}에 저장한다.</li>
 *   <li>앱 재시작 시 저장된 래핑 키를 복호화해 동일한 {@code device_key}와 {@code wallet_id}를 복원한다.</li>
 *   <li>기기 변경·잠금화면 초기화 등으로 Keystore 마스터 키가 유실되어 복호화({@code AEADBadTagException} 등)에
 *       실패하면 기존 지갑 정보를 안전하게 초기화하고 새 32바이트 {@code device_key}를 생성하며,
 *       {@link #wasRecoveredFromKeyLoss()} 플래그로 UI가 재등록 안내를 띄울 수 있게 한다.</li>
 *   <li>WebSocket {@code welcome} 메시지를 수신할 때마다 {@link #onWelcomeReceived(MessageSender)}를 통해
 *       {@code ai_wallet_open}을 자동 전송하여 재접속 후에도 지갑 해금 상태를 유지한다.</li>
 *   <li>어떠한 경우에도 {@code device_key} 원문이나 래핑 암호문이 {@link #toString()} 또는 예외 메시지에
 *       노출되지 않도록 차단하고, 일시 사용한 평문 바이트 배열은 즉시 0으로 덮어쓴다.</li>
 * </ul>
 */
public final class AiWalletManager {

    public static final int DEVICE_KEY_BYTES = 32;

    /** WebSocket 등으로 JSON 문자열 메시지를 전송하는 콜백 인터페이스. */
    public interface MessageSender {
        void sendJson(String jsonMessage);
    }

    /** 지갑 상태·모델 카탈로그 변경 알림을 받는 리스너. */
    public interface Listener {
        void onWalletUpdated(CredentialSummary.WalletResponse wallet);

        default void onCatalogUpdated(ModelInfo.CatalogResponse catalog) {
        }

        default void onKeyLossRecovered() {
        }
    }

    private static volatile AiWalletManager instance;

    private final WalletStorage storage;
    private final KeyWrapper keyWrapper;
    private final SecureRandom secureRandom;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile boolean recoveredFromKeyLoss = false;
    private volatile CredentialSummary.WalletResponse lastWalletResponse;
    private volatile ModelInfo.CatalogResponse lastCatalogResponse;

    public AiWalletManager(WalletStorage storage, KeyWrapper keyWrapper) {
        this(storage, keyWrapper, new SecureRandom());
    }

    public AiWalletManager(WalletStorage storage, KeyWrapper keyWrapper, SecureRandom secureRandom) {
        if (storage == null) throw new IllegalArgumentException("storage가 null입니다.");
        if (keyWrapper == null) throw new IllegalArgumentException("keyWrapper가 null입니다.");
        if (secureRandom == null) throw new IllegalArgumentException("secureRandom이 null입니다.");
        this.storage = storage;
        this.keyWrapper = keyWrapper;
        this.secureRandom = secureRandom;
    }

    /** 안드로이드 앱 전역에서 공유하는 기본 {@link AiWalletManager} 인스턴스를 반환한다. */
    public static AiWalletManager getInstance(Context context) {
        if (instance == null) {
            synchronized (AiWalletManager.class) {
                if (instance == null) {
                    instance = new AiWalletManager(
                            new SharedPrefsWalletStorage(context),
                            new AndroidKeystoreKeyWrapper()
                    );
                }
            }
        }
        return instance;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** 현재 로컬에 저장된 지갑 ID를 반환한다. 아직 서버에서 발급받지 않았으면 null. */
    public synchronized String getWalletId() {
        return storage.getWalletId();
    }

    /** 마지막으로 수신한 지갑 응답 스냅샷을 반환한다. 아직 수신 전이면 null. */
    public CredentialSummary.WalletResponse getLastWalletResponse() {
        return lastWalletResponse;
    }

    /** 인증 경계가 바뀌면 이전 계정의 목록을 화면에 남기지 않는다. 기기 키는 유지한다. */
    public void clearSession() {
        lastWalletResponse = null;
        CredentialSummary.WalletResponse empty = CredentialSummary.WalletResponse.fromMap(Collections.emptyMap());
        for (Listener listener : listeners) listener.onWalletUpdated(empty);
    }

    /** 현재 등록된 인증 정보 목록을 반환한다. */
    public List<CredentialSummary> getCredentials() {
        CredentialSummary.WalletResponse resp = lastWalletResponse;
        return resp != null ? resp.credentials : Collections.emptyList();
    }

    /** 마지막으로 수신한 카탈로그·프리셋 응답 스냅샷을 반환한다. */
    public ModelInfo.CatalogResponse getLastCatalogResponse() {
        return lastCatalogResponse;
    }

    /** Keystore 유실/복호화 실패로 인해 지갑이 새로 초기화되었는지 여부를 반환한다. */
    public boolean wasRecoveredFromKeyLoss() {
        return recoveredFromKeyLoss;
    }

    /** UI에서 키 유실 복구 안내를 사용자에게 표시한 뒤 플래그를 확인 처리한다. */
    public void acknowledgeKeyLossRecovery() {
        this.recoveredFromKeyLoss = false;
    }

    /**
     * 서버의 {@code welcome} 메시지를 수신했을 때 호출한다.
     * 기기 키를 언래핑(또는 최초 생성/복구)하여 {@code ai_wallet_open} 메시지를 즉시 전송한다.
     *
     * @return 전송된 {@code ai_wallet_open} JSON 문자열
     */
    public synchronized String onWelcomeReceived(MessageSender sender) {
        String openMsg = buildWalletOpenMessage();
        if (sender != null) {
            sender.sendJson(openMsg);
        }
        return openMsg;
    }

    /**
     * {@code ai_wallet_open} 요청 JSON 메시지를 생성한다.
     * 저장된 래핑 키의 복호화에 실패하면 안전하게 초기화 후 새 32B 기기 키로 메시지를 구성한다.
     */
    public synchronized String buildWalletOpenMessage() {
        String deviceKeyB64 = loadOrCreateDeviceKeyBase64();
        String walletId = storage.getWalletId();
        return AiProtocolMessages.aiWalletOpen(walletId, deviceKeyB64);
    }

    /** 계정 지갑은 서버 로그인으로 열며 기기 키와 구형 지갑 ID를 전송하지 않는다. */
    public String buildAccountWalletOpenMessage() {
        return "{\"type\":\"ai_wallet_open\"}";
    }

    public synchronized boolean hasLegacyWallet() {
        String id = storage.getWalletId();
        return id != null && !id.isEmpty();
    }

    /** 사용자가 확인한 경우에만 기존 기기 키로 이전 요청을 만든다. */
    public synchronized String buildLegacyMigrationMessage() {
        if (!hasLegacyWallet()) throw new IllegalStateException("가져올 기존 AI 키가 없습니다.");
        String key = loadOrCreateDeviceKeyBase64();
        if (!hasLegacyWallet()) throw new IllegalStateException("기기 보안 키가 유실되어 기존 AI 키를 가져올 수 없습니다.");
        Map<String, Object> request = new java.util.LinkedHashMap<>();
        request.put("type", "ai_wallet_migrate");
        request.put("wallet_id", storage.getWalletId());
        request.put("device_key", key);
        return AiJson.toJson(request);
    }

    /**
     * 서버로부터 수신한 {@code ai_wallet} 메시지를 반영하고 {@code wallet_id}를 영속화한다.
     */
    public CredentialSummary.WalletResponse onWalletMessageReceived(Map<String, Object> msgMap) {
        CredentialSummary.WalletResponse parsed = CredentialSummary.WalletResponse.fromMap(msgMap);
        synchronized (this) {
            if ("account".equals(parsed.scope)) {
                if (Boolean.TRUE.equals(msgMap.get("migration_complete"))) storage.clear();
            } else if (!parsed.walletId.isEmpty()) {
                storage.setWalletId(parsed.walletId);
            }
            this.lastWalletResponse = parsed;
        }
        for (Listener l : listeners) {
            l.onWalletUpdated(parsed);
        }
        return parsed;
    }

    public CredentialSummary.WalletResponse onWalletMessageReceived(String json) {
        return onWalletMessageReceived(AiJson.parseObject(json));
    }

    /**
     * 서버로부터 수신한 {@code ai_models} 카탈로그 메시지를 캐싱하고 리스너에게 알린다.
     */
    public ModelInfo.CatalogResponse onModelsMessageReceived(Map<String, Object> msgMap) {
        ModelInfo.CatalogResponse parsed = ModelInfo.CatalogResponse.fromMap(msgMap);
        this.lastCatalogResponse = parsed;
        for (Listener l : listeners) {
            l.onCatalogUpdated(parsed);
        }
        return parsed;
    }

    public ModelInfo.CatalogResponse onModelsMessageReceived(String json) {
        return onModelsMessageReceived(AiJson.parseObject(json));
    }

    /**
     * 저장된 래핑 키를 복호화하거나 새로 생성하여 Base64 인코딩 문자열로 반환한다.
     * 메모리 내 평문 바이트 배열은 인코딩 직후 {@code 0}으로 소거한다.
     */
    synchronized String loadOrCreateDeviceKeyBase64() {
        KeyWrapper.WrappedKey stored = storage.loadWrappedKey();
        if (stored == null && storage.getWalletId() != null) {
            // 키 일부가 유실·손상된 경우 이전 지갑 ID에 새 키를 연결하지 않는다.
            recoverFromKeyLossInternal();
        }
        if (stored != null) {
            byte[] unwrapped = null;
            try {
                unwrapped = keyWrapper.unwrap(stored);
                if (unwrapped != null && unwrapped.length == DEVICE_KEY_BYTES) {
                    return AiBase64.encode(unwrapped);
                }
            } catch (GeneralSecurityException | RuntimeException ignored) {
                // 아래 복구 경로로 진입 (예외 메시지에 키 데이터가 섞여 나가지 않도록 로깅하지 않음)
            } finally {
                if (unwrapped != null) {
                    Arrays.fill(unwrapped, (byte) 0);
                }
            }
            // 저장된 래핑 키가 손상되었거나 Keystore 마스터 키가 유실된 경우:
            // 기존 지갑 메타데이터와 마스터 키를 초기화하고 새 지갑으로 복구한다.
            recoverFromKeyLossInternal();
        }
        return generateAndWrapNewDeviceKeyBase64();
    }

    private void recoverFromKeyLossInternal() {
        this.recoveredFromKeyLoss = true;
        if (lastWalletResponse == null || !"account".equals(lastWalletResponse.scope)) {
            this.lastWalletResponse = null;
        }
        try {
            keyWrapper.resetKey();
        } catch (RuntimeException ignored) {
        }
        storage.clear();
        for (Listener l : listeners) {
            l.onKeyLossRecovered();
        }
    }

    private String generateAndWrapNewDeviceKeyBase64() {
        byte[] rawKey = new byte[DEVICE_KEY_BYTES];
        try {
            secureRandom.nextBytes(rawKey);
            KeyWrapper.WrappedKey wrapped;
            try {
                wrapped = keyWrapper.wrap(rawKey);
            } catch (GeneralSecurityException firstFailure) {
                // 마스터 키 상태가 꼬여 첫 래핑이 실패하면 마스터 키 리셋 후 1회 재시도
                keyWrapper.resetKey();
                try {
                    wrapped = keyWrapper.wrap(rawKey);
                } catch (GeneralSecurityException secondFailure) {
                    throw new IllegalStateException("기기 보안 키 래핑에 실패했습니다.");
                }
            }
            storage.saveWrappedKey(wrapped);
            return AiBase64.encode(rawKey);
        } finally {
            Arrays.fill(rawKey, (byte) 0);
        }
    }

    @Override
    public String toString() {
        String wid = getWalletId();
        int count = getCredentials().size();
        return "AiWalletManager{walletId=" + (wid != null ? wid : "none")
                + ", credentials=" + count
                + ", recoveredFromKeyLoss=" + recoveredFromKeyLoss + "}";
    }
}
