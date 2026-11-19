package com.viruspoker.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.ExploitCard;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.RoomInfo;
import com.viruspoker.model.SeatInfo;
import com.viruspoker.model.TurnTimer;
import com.viruspoker.model.Virus;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

/** 서버 메시지(server/PROTOCOL.md 예시 형태) ↔ 클라이언트 모델 변환 확인. */
public class ProtocolTest {

    private static final String GAME_STATE = "{\"type\":\"game_state\",\"seq\":7,"
            + "\"seats\":[{\"id\":\"a1\",\"nickname\":\"철수\",\"connected\":true,\"bot\":false},"
            + "{\"id\":\"b2\",\"nickname\":\"영희\",\"connected\":false,\"bot\":false},"
            + "{\"id\":\"c3\",\"nickname\":\"민수\",\"connected\":false,\"bot\":true}],"
            + "\"view\":{\"you\":0,\"phase\":\"RESPOND\",\"turn\":3,\"active\":1,"
            + "\"hand\":[{\"id\":5,\"virus\":\"MEMZ\"}],\"exploit\":null,"
            + "\"players\":[{\"id\":0,\"hand_count\":1,\"quarantine\":[],\"has_exploit\":false,\"firewall\":false},"
            + "{\"id\":1,\"hand_count\":20,\"quarantine\":[{\"id\":9,\"virus\":\"CIH\"}],\"has_exploit\":false,\"firewall\":false},"
            + "{\"id\":2,\"hand_count\":21,\"quarantine\":[],\"has_exploit\":false,\"firewall\":false}],"
            + "\"transfer\":{\"sender\":1,\"receiver\":0,\"claim\":\"WANNACRY\",\"can_pass\":true,\"seen_by\":[1],\"card\":null},"
            + "\"pass_targets\":[2],\"pending_exploit\":null,\"loser\":null,\"loss_reason\":null},"
            + "\"timer\":{\"seat\":0,\"seconds_left\":110,\"reason\":\"TIMEOUT\",\"base_left\":20,\"reserve_left\":90}}";

    @Test
    public void parsesGameStateView() throws Exception {
        JSONObject m = new JSONObject(GAME_STATE);
        GameView v = Protocol.gameView(m.getJSONObject("view"));
        assertEquals(0, v.you);
        assertEquals(Phase.RESPOND, v.phase);
        assertEquals(1, v.hand.size());
        assertEquals(new Card(5, Virus.MEMZ), v.hand.get(0));
        assertEquals(1, v.player(1).quarantine.size());
        assertEquals(Virus.CIH, v.player(1).quarantine.get(0).virus);
        assertTrue(v.canRespond());
        assertFalse(v.hasPeeked());  // 받은 카드를 아직 안 봤으면 card는 null
        assertNull(v.transfer.card);
        assertEquals(Virus.WANNACRY, v.transfer.claim);
        assertEquals(List.of(2), v.passTargets);
        assertNull(v.loser);
    }

    @Test
    public void parsesSeatsAndTimer() throws Exception {
        JSONObject m = new JSONObject(GAME_STATE);
        List<SeatInfo> seats = Protocol.seats(m.getJSONArray("seats"));
        assertEquals("영희", seats.get(1).nickname);
        assertFalse(seats.get(1).connected);
        assertTrue(seats.get(2).bot);

        TurnTimer t = Protocol.timer(m.getJSONObject("timer"));
        assertEquals(0, t.seat);
        assertEquals("0:20 + 90", t.display(0));
        assertEquals("0:00 + 85", t.display(25_000));  // 기본을 다 쓰면 예비가 줄어든다
    }

    @Test
    public void timerWithoutBaseShowsSecondsLeft() throws Exception {
        TurnTimer t = Protocol.timer(new JSONObject(
                "{\"seat\":2,\"seconds_left\":8,\"reason\":\"DISCONNECTED\",\"base_left\":null,\"reserve_left\":null}"));
        assertEquals(-1, t.baseLeft);
        assertEquals("0:05", t.display(3_000));
    }

    @Test
    public void parsesEventsIntoLocalShapes() throws Exception {
        GameEvent given = Protocol.event(new JSONObject(
                "{\"type\":\"game_event\",\"kind\":\"CARD_GIVEN\",\"data\":{\"sender\":1,\"receiver\":0,\"claim\":\"CIH\",\"can_pass\":true}}"));
        assertEquals("CARD_GIVEN", given.kind);
        assertEquals(1, given.i("sender"));
        assertEquals(Virus.CIH, given.virus("claim"));
        assertTrue(given.b("can_pass"));

        GameEvent revealed = Protocol.event(new JSONObject(
                "{\"type\":\"game_event\",\"kind\":\"CARD_REVEALED\",\"data\":{\"player\":0,"
                        + "\"card\":{\"id\":12,\"virus\":\"MEMZ\"},\"claim\":\"CIH\",\"says_true\":false,\"correct\":true}}"));
        assertEquals(new Card(12, Virus.MEMZ), revealed.card("card"));
        assertTrue(revealed.b("correct"));
    }

    @Test
    public void buildsActionMessages() throws Exception {
        JSONObject play = Protocol.action(Action.play(5, 2, Virus.NO_ESCAPE));
        assertEquals("play", play.getString("type"));
        assertEquals(5, play.getInt("card_id"));
        assertEquals(2, play.getInt("target"));
        assertEquals("NO_ESCAPE", play.getString("claim"));

        assertTrue(Protocol.action(Action.declare(true)).getBoolean("says_true"));
        assertEquals("peek", Protocol.action(Action.peek()).getString("type"));
        assertEquals("pass", Protocol.action(Action.pass(1, Virus.CIH)).getString("type"));
        assertEquals("surrender", Protocol.action(Action.surrender()).getString("type"));
    }

    @Test
    public void parsesRoomAndRoomList() throws Exception {
        RoomInfo r = Protocol.room(new JSONObject("{\"type\":\"room\",\"code\":\"K7M2QX\",\"name\":\"철수의 방\","
                + "\"public\":false,\"host\":\"a1\",\"max_players\":6,\"exploits\":false,\"state\":\"WAITING\","
                + "\"members\":[{\"id\":\"a1\",\"nickname\":\"철수\",\"connected\":true,\"reconnect_seconds\":null},"
                + "{\"id\":\"b2\",\"nickname\":\"영희\",\"connected\":false,\"reconnect_seconds\":27}],"
                + "\"last_result\":{\"loser\":\"b2\",\"nickname\":\"영희\",\"bot\":false,\"reason\":\"SAME_VIRUS\"}}"));
        assertEquals("K7M2QX", r.code);
        assertFalse(r.playing);
        assertEquals(-1, r.members.get(0).reconnectSeconds);
        assertEquals(27, r.members.get(1).reconnectSeconds);
        assertEquals("영희", r.lastResult.nickname);
        assertFalse(r.lastResult.hasAi);

        RoomInfo aiRoom = Protocol.room(new JSONObject("{\"code\":\"K7M2QX\",\"last_result\":{"
                + "\"loser\":\"ai1\",\"nickname\":\"사이퍼\",\"reason\":\"SAME_VIRUS\","
                + "\"ai_stats\":[{\"ai_id\":\"ai1\",\"nickname\":\"사이퍼\"}]}}"));
        assertTrue(aiRoom.lastResult.hasAi);

        List<RoomInfo.Summary> list = Protocol.roomList(new JSONObject(
                "{\"type\":\"room_list\",\"rooms\":[{\"code\":\"ABCDEF\",\"name\":\"방\",\"players\":2,\"max_players\":4,\"host\":\"철수\"}]}"));
        assertEquals(1, list.size());
        assertEquals("철수", list.get(0).hostNickname);
    }

    @Test
    public void ignoresUnknownExtraFields() throws Exception {
        // 서버가 AI·관전 기능으로 필드를 더해도(예: seats[].ai, room.ai_seats) 깨지지 않는다
        RoomInfo r = Protocol.room(new JSONObject("{\"code\":\"ABCDEF\",\"state\":\"PLAYING\",\"ai_seats\":[],"
                + "\"reveal_to_spectators\":false,\"members\":[{\"id\":\"x\",\"nickname\":\"n\",\"role\":\"spectator\"}]}"));
        assertTrue(r.playing);
        assertEquals(1, r.members.size());
    }

    @Test
    public void oldServerWithoutExploitFieldsMeansOff() throws Exception {
        GameView v = Protocol.gameView(new JSONObject(GAME_STATE).getJSONObject("view"));
        assertFalse(v.exploits.enabled());
        assertFalse(v.canUseExploit());
    }

    @Test
    public void parsesExploitState() throws Exception {
        JSONObject view = new JSONObject(GAME_STATE).getJSONObject("view");
        view.put("phase", "PLAY").put("active", 0).put("transfer", JSONObject.NULL)
                .put("exploit", new JSONObject("{\"id\":3,\"kind\":\"HOTFIX\"}"))
                .put("exploit_used", false).put("captcha_armed", true)
                .put("exploit_kinds", new org.json.JSONArray("[\"HOTFIX\",\"CAPTCHA\",\"NEW_UNKNOWN\"]"))
                .put("banned_exploits", new org.json.JSONArray("[\"FIREWALL\"]"));
        view.getJSONArray("players").getJSONObject(1).put("has_exploit", true).put("firewall", true);
        GameView v = Protocol.gameView(view);
        assertEquals(Exploit.HOTFIX, v.exploits.mine.kind);
        assertTrue(v.canUseExploit());
        assertTrue(v.exploits.captchaArmed);
        assertEquals(List.of(Exploit.HOTFIX, Exploit.CAPTCHA), v.exploits.kinds);  // 모르는 종류는 건너뜀
        assertEquals(List.of(Exploit.FIREWALL), v.exploits.banned);
        assertTrue(v.player(1).hasExploit);
        assertTrue(v.player(1).firewall);
        assertEquals(-1, v.player(1).firewallTurns);  // 남은 턴을 안 보내는 서버
        assertEquals(0, v.player(0).firewallTurns);
        assertNull(v.exploits.pending);
        view.getJSONArray("players").getJSONObject(1).put("firewall_turns", 2);
        assertEquals(2, Protocol.gameView(view).player(1).firewallTurns);

        view.put("phase", "CHOOSE_EXPLOIT").put("pending_exploit",
                new org.json.JSONArray("[{\"id\":3,\"kind\":\"HOTFIX\"},{\"id\":8,\"kind\":\"P2P_SHARE\"}]"));
        v = Protocol.gameView(view);
        assertTrue(v.mustChooseExploit());
        assertEquals(0, v.actor());
        assertEquals(8, v.exploits.pending.get(1).id);
    }

    @Test
    public void serializesExploitActions() throws Exception {
        assertEquals("{\"type\":\"use_exploit\"}", Protocol.action(Action.useExploit(-1, -1)).toString());
        JSONObject hotfix = Protocol.action(Action.useExploit(2, 17));
        assertEquals(2, hotfix.getInt("target"));
        assertEquals(17, hotfix.getInt("card_id"));
        JSONObject choose = Protocol.action(Action.chooseExploit(8));
        assertEquals("choose_exploit", choose.getString("type"));
        assertEquals(8, choose.getInt("keep_id"));
    }

    @Test
    public void parsesExploitEvents() throws Exception {
        GameEvent used = Protocol.event(new JSONObject(
                "{\"type\":\"game_event\",\"kind\":\"EXPLOIT_USED\",\"data\":{\"player\":1,\"exploit\":{\"id\":4,\"kind\":\"FIREWALL\"}}}"));
        ExploitCard ex = (ExploitCard) used.data.get("exploit");
        assertNotNull(ex);
        assertEquals(Exploit.FIREWALL, ex.kind);
        GameEvent rot = Protocol.event(new JSONObject(
                "{\"type\":\"game_event\",\"kind\":\"EXPLOIT_ROTATION\",\"data\":{\"kinds\":[\"CAPTCHA\"],\"banned\":[\"HOTFIX\",\"P2P_SHARE\"]}}"));
        assertEquals(List.of(Exploit.CAPTCHA), rot.data.get("kinds"));
        assertEquals(List.of(Exploit.HOTFIX, Exploit.P2P_SHARE), rot.data.get("banned"));
        GameEvent hotfix = Protocol.event(new JSONObject(
                "{\"type\":\"game_event\",\"kind\":\"HOTFIX_MOVED\",\"data\":{\"sender\":0,\"receiver\":2,\"card\":{\"id\":9,\"virus\":\"CIH\"}}}"));
        assertEquals(Virus.CIH, hotfix.card("card").virus);
    }

    @Test
    public void helloCarriesLoginTokensOnlyWhenGiven() throws Exception {
        JSONObject guest = Protocol.hello("철수", null);
        assertFalse(guest.has("google_id_token"));
        assertFalse(guest.has("account_token"));
        JSONObject google = Protocol.hello("철수", null, "id.token.sig", null);
        assertEquals("id.token.sig", google.getString("google_id_token"));
        assertFalse(google.has("token"));
        JSONObject auto = Protocol.hello("철수", "sess", null, "acct");
        assertEquals("acct", auto.getString("account_token"));
        assertEquals("sess", auto.getString("token"));
    }
}
