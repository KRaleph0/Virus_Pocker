package com.viruspoker.net;

import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.model.SeatInfo;
import com.viruspoker.model.TurnTimer;
import com.viruspoker.model.Virus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 서버 메시지(JSON, server/PROTOCOL.md) ↔ 클라이언트 모델 변환.
 * 서버가 필드를 더해도 깨지지 않게, 모르는 필드는 무시하고 없는 선택 필드는 기본값으로 읽는다.
 */
public final class Protocol {
    private Protocol() {
    }

    // ---- 클라이언트 → 서버 ----

    public static JSONObject hello(String nickname, String token) throws JSONException {
        JSONObject o = new JSONObject().put("type", "hello").put("nickname", nickname);
        if (token != null) o.put("token", token);
        return o;
    }

    public static JSONObject simple(String type) throws JSONException {
        return new JSONObject().put("type", type);
    }

    public static JSONObject action(Action a) throws JSONException {
        switch (a.type) {
            case PLAY:
                return simple("play").put("card_id", a.cardId).put("target", a.target).put("claim", a.claim.name());
            case DECLARE:
                return simple("declare").put("says_true", a.saysTrue);
            case PEEK:
                return simple("peek");
            case PASS:
                return simple("pass").put("target", a.target).put("claim", a.claim.name());
            default:
                throw new IllegalArgumentException("알 수 없는 행동: " + a.type);
        }
    }

    // ---- 서버 → 클라이언트 ----

    public static GameView gameView(JSONObject v) throws JSONException {
        List<GameView.PlayerView> players = new ArrayList<>();
        JSONArray ps = v.getJSONArray("players");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.getJSONObject(i);
            players.add(new GameView.PlayerView(p.getInt("id"), p.getInt("hand_count"), cards(p.optJSONArray("quarantine"))));
        }
        GameView.TransferView transfer = null;
        JSONObject t = v.optJSONObject("transfer");
        if (t != null) {
            transfer = new GameView.TransferView(t.getInt("sender"), t.getInt("receiver"), Virus.valueOf(t.getString("claim")),
                    t.optBoolean("can_pass", true), ints(t.optJSONArray("seen_by")), card(t.optJSONObject("card")));
        }
        return new GameView(v.getInt("you"), Phase.valueOf(v.getString("phase")), v.getInt("turn"), v.getInt("active"),
                cards(v.optJSONArray("hand")), Collections.unmodifiableList(players), transfer,
                ints(v.optJSONArray("pass_targets")), v.isNull("loser") ? null : v.getInt("loser"),
                v.isNull("loss_reason") ? null : v.getString("loss_reason"));
    }

    public static List<SeatInfo> seats(JSONArray arr) throws JSONException {
        List<SeatInfo> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.getJSONObject(i);
            out.add(new SeatInfo(s.optString("id"), s.optString("nickname"), s.optBoolean("connected"), s.optBoolean("bot")));
        }
        return out;
    }

    public static TurnTimer timer(JSONObject t) {
        if (t == null) return null;
        return new TurnTimer(t.optInt("seat", -1), t.optInt("seconds_left"), t.optString("reason"),
                t.isNull("base_left") ? -1 : t.optInt("base_left", -1),
                t.isNull("reserve_left") ? -1 : t.optInt("reserve_left", -1));
    }

    /**
     * 게임 이벤트. data의 값은 화면 코드가 로컬 엔진과 같은 방식으로 읽도록 바꾼다:
     * 주장(claim) → Virus, 카드 객체 → Card, 숫자 → Integer.
     */
    public static GameEvent event(JSONObject m) throws JSONException {
        JSONObject d = m.optJSONObject("data");
        Map<String, Object> data = new LinkedHashMap<>();
        if (d != null) {
            Iterator<String> keys = d.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object val = d.get(k);
                if ("claim".equals(k) && val instanceof String) {
                    data.put(k, Virus.valueOf((String) val));
                } else if (val instanceof JSONObject && ((JSONObject) val).has("virus")) {
                    data.put(k, card((JSONObject) val));
                } else if (val instanceof Number) {
                    data.put(k, ((Number) val).intValue());
                } else if (val == JSONObject.NULL) {
                    data.put(k, null);
                } else {
                    data.put(k, val);
                }
            }
        }
        // 서버는 받을 사람에게만 보내므로 받은 이벤트는 모두 볼 수 있는 것
        return new GameEvent(m.getString("kind"), Collections.unmodifiableMap(data), null);
    }

    public static RoomInfo room(JSONObject r) throws JSONException {
        List<RoomInfo.Member> members = new ArrayList<>();
        JSONArray ms = r.optJSONArray("members");
        if (ms != null) {
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                members.add(new RoomInfo.Member(m.optString("id"), m.optString("nickname"), m.optBoolean("connected", true),
                        m.isNull("reconnect_seconds") ? -1 : m.optInt("reconnect_seconds", -1)));
            }
        }
        RoomInfo.Result result = null;
        JSONObject lr = r.optJSONObject("last_result");
        if (lr != null) result = new RoomInfo.Result(lr.optString("nickname", ""), lr.optString("reason", ""));
        return new RoomInfo(r.getString("code"), r.optString("name"), r.optBoolean("public"), r.optString("host"),
                r.optInt("max_players", 6), "PLAYING".equals(r.optString("state")),
                Collections.unmodifiableList(members), result);
    }

    public static List<RoomInfo.Summary> roomList(JSONObject m) throws JSONException {
        List<RoomInfo.Summary> out = new ArrayList<>();
        JSONArray rs = m.optJSONArray("rooms");
        if (rs == null) return out;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.getJSONObject(i);
            out.add(new RoomInfo.Summary(r.getString("code"), r.optString("name"), r.optInt("players"),
                    r.optInt("max_players", 6), r.optString("host")));
        }
        return out;
    }

    // ---- 보조 ----

    private static Card card(JSONObject c) throws JSONException {
        if (c == null) return null;
        return new Card(c.getInt("id"), Virus.valueOf(c.getString("virus")));
    }

    private static List<Card> cards(JSONArray arr) throws JSONException {
        List<Card> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) out.add(card(arr.getJSONObject(i)));
        }
        return Collections.unmodifiableList(out);
    }

    private static List<Integer> ints(JSONArray arr) throws JSONException {
        List<Integer> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) out.add(arr.getInt(i));
        }
        return Collections.unmodifiableList(out);
    }
}
