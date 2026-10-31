package com.viruspoker.ai.session;

import android.content.Context;
import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.stats.AiStatsStore;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.net.ServerConnection;
import org.json.JSONObject;

import java.util.Map;

/** 앱의 기존 WebSocket을 공유한다. Activity나 비밀 입력값은 보관하지 않는다. */
public final class AiConnection implements ServerConnection.Listener {
    private static AiConnection instance;
    public final AiWalletManager wallet;
    public final AiSession session;
    public final com.viruspoker.ai.result.AiResultStore results = new com.viruspoker.ai.result.AiResultStore();
    public final AiStatsStore statsStore;

    private AiConnection(Context context, ServerConnection connection) {
        Context appCtx = context.getApplicationContext();
        wallet = AiWalletManager.getInstance(appCtx);
        session = new AiSession(wallet, connection::sendJson);
        statsStore = AiStatsStore.getInstance(appCtx);
        connection.addListener(this);
    }

    public static void attach(Context context, ServerConnection connection) {
        if (instance == null) instance = new AiConnection(context, connection);
    }

    public static AiConnection get(Context context) {
        ServerConnection.get(context);
        return instance;
    }

    @Override public void onConnectionState(ServerConnection.State state) {
        if (state != ServerConnection.State.CONNECTED) {
            session.disconnected();
            results.disconnected();
        }
    }

    @Override public void onIdentityReset() {
        session.disconnected();
        wallet.clearSession();
        results.disconnected();
    }

    @Override public void onMessage(String type, JSONObject message) {
        if ("room".equals(type) || "ai_usage".equals(type) || "welcome".equals(type) || "left_room".equals(type)) {
            Map<String, Object> map = AiJson.parseObject(message.toString());
            results.receive(type, map);
            if ("room".equals(type)) {
                statsStore.recordResultIfEligible(map);
            }
        }
        if ("welcome".equals(type)) {
            JSONObject account = message.optJSONObject("account");
            session.welcome(!message.optBoolean("ai_requires_account")
                    || (account != null && !account.optBoolean("guest", true)),
                    "account".equals(message.optString("ai_wallet_scope")));
        }
        else if ("ai_wallet".equals(type) || "ai_models".equals(type) || "error".equals(type)) {
            session.receive(AiJson.parseObject(message.toString()));
        }
    }
}
