package com.viruspoker.ai.session;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.wallet.AiWalletManager;
import java.util.Map;

/** 화면 수명과 독립적으로 지갑을 열고 서버의 확인 응답을 기다리는 세션. */
public final class AiSession implements AiWalletManager.MessageSender {
    public interface Transport { boolean send(String json); }
    private final AiWalletManager wallet;
    private final Transport transport;
    private boolean connected;
    private boolean opening;
    private boolean ready;
    private boolean walletAllowed = true;
    private boolean accountWallet;
    private String problem = "서버 연결 후 AI 지갑을 사용할 수 있습니다.";

    public AiSession(AiWalletManager wallet, Transport transport) {
        this.wallet = wallet;
        this.transport = transport;
    }

    public boolean isReady() { return connected && ready; }
    public boolean isWalletAllowed() { return walletAllowed; }
    public boolean canRetryWalletOpen() { return connected && walletAllowed && !opening && !ready; }
    public String statusText() { return isReady() ? "AI 지갑 연결됨" : problem; }

    public void disconnected() {
        connected = false;
        ready = false;
        opening = false;
        problem = "서버에 다시 연결하는 중입니다. 잠시 기다려 주세요.";
    }

    public void welcome() {
        welcome(true);
    }

    public void welcome(boolean walletAllowed) {
        welcome(walletAllowed, false);
    }

    public void welcome(boolean walletAllowed, boolean accountWallet) {
        this.accountWallet = accountWallet;
        this.walletAllowed = walletAllowed;
        connected = true;
        ready = false;
        opening = false;
        if (walletAllowed) synchronize();
        else {
            wallet.clearSession();
            problem = "AI를 등록하고 사용하려면 구글 로그인이 필요합니다.";
            transport.send(AiProtocolMessages.listAiModels());
        }
    }

    /** 중복 화면 진입으로 새 지갑이 여러 번 생성되지 않도록 열린 요청은 재전송하지 않는다. */
    public void synchronize() {
        if (!connected || !walletAllowed || opening || ready) return;
        opening = true;
        problem = "AI 지갑을 연결하는 중…";
        try {
            if (!transport.send(accountWallet ? wallet.buildAccountWalletOpenMessage() : wallet.buildWalletOpenMessage())) {
                throw new IllegalStateException();
            }
            transport.send(AiProtocolMessages.listAiModels());
        } catch (RuntimeException ignored) {
            opening = false;
            problem = "AI 지갑을 열지 못했습니다. 연결 상태를 확인하고 다시 시도해 주세요.";
        }
    }

    public void receive(Map<String, Object> message) {
        String type = AiJson.str(message, "type", "");
        if ("ai_wallet".equals(type)) {
            if (!connected || !walletAllowed || AiJson.str(message, "wallet_id", "").isEmpty()) return;
            if (accountWallet != "account".equals(AiJson.str(message, "scope", "device"))) return;
            ready = true;
            opening = false;
            wallet.onWalletMessageReceived(message);
        } else if ("ai_models".equals(type)) {
            wallet.onModelsMessageReceived(message);
        } else if ("error".equals(type) && "ai_wallet_open".equals(AiJson.str(message, "request", ""))) {
            ready = false;
            opening = false;
            problem = "서버에서 AI 지갑을 열지 못했습니다. AI 기능 활성화 및 지갑 상태를 확인해 주세요.";
        }
    }

    @Override public void sendJson(String message) {
        if (!isReady() || !transport.send(message)) {
            throw new IllegalStateException("AI 지갑이 연결되지 않았습니다. 연결 후 다시 시도해 주세요.");
        }
    }
}
