package com.viruspoker.ai.spectator;

import com.viruspoker.ai.model.SpectatorStateView;
import com.viruspoker.model.*;
import com.viruspoker.net.Protocol;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 관전 공개 경계를 먼저 적용한 뒤 공통 인게임 화면의 읽기 전용 시점으로 투영한다. */
public final class SpectatorSnapshot {
    public final SpectatorStateView state;
    public final List<SeatInfo> seats;
    public final TurnTimer timer;
    private final List<ExploitCard> exploits;
    private final List<Exploit> kinds, banned;
    private final boolean captcha;

    public SpectatorSnapshot(JSONObject message) throws JSONException {
        state = SpectatorStateView.fromJson(message.toString());
        if (state.players.size() < 2 || state.players.size() > 6
                || state.seatNicknames.size() != state.players.size()) throw new IllegalArgumentException("관전 좌석 수 오류");
        for (int i = 0; i < state.players.size(); i++) {
            if (state.players.get(i).id != i) throw new IllegalArgumentException("관전 좌석 순서 오류");
        }
        seats = Collections.unmodifiableList(Protocol.seats(message.optJSONArray("seats")));
        timer = Protocol.timer(message.optJSONObject("timer"));
        JSONObject view = message.getJSONObject("view");
        JSONArray players = view.getJSONArray("players");
        exploits = new ArrayList<>();
        for (int i = 0; i < players.length(); i++) {
            JSONObject raw = state.reveal ? players.getJSONObject(i).optJSONObject("exploit") : null;
            Exploit kind = raw == null ? null : Exploit.parse(raw.optString("kind"));
            exploits.add(kind == null ? null : new ExploitCard(raw.getInt("id"), kind));
        }
        kinds = parseKinds(view.optJSONArray("exploit_kinds"));
        banned = parseKinds(view.optJSONArray("banned_exploits"));
        captcha = view.optBoolean("captcha_armed");
    }

    public GameView perspective(int followed) {
        int focus = followed >= 0 && followed < state.players.size() ? followed : 0;
        List<GameView.PlayerView> players = new ArrayList<>();
        for (SpectatorStateView.PlayerSpectatorView p : state.players) {
            players.add(new GameView.PlayerView(p.id, p.handCount, p.quarantine, p.hasExploit, p.firewall,
                    p.firewallTurns));
        }
        SpectatorStateView.TransferSpectatorView t = state.transfer;
        GameView.TransferView transfer = t == null ? null : new GameView.TransferView(t.sender, t.receiver,
                t.claim, t.canPass, t.seenBy, state.reveal ? t.card : null);
        return new GameView(focus, state.phase, state.turn, state.active,
                state.reveal ? state.players.get(focus).hand : Collections.emptyList(),
                Collections.unmodifiableList(players), transfer, Collections.emptyList(), state.loser, state.lossReason,
                new GameView.ExploitState(state.reveal ? exploits.get(focus) : null, false, captcha,
                        kinds, banned, null), true);
    }

    private static List<Exploit> parseKinds(JSONArray raw) {
        List<Exploit> result = new ArrayList<>();
        if (raw != null) for (int i = 0; i < raw.length(); i++) {
            Exploit kind = Exploit.parse(raw.optString(i));
            if (kind != null) result.add(kind);
        }
        return Collections.unmodifiableList(result);
    }
}
