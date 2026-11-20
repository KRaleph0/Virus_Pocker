package com.viruspoker.ai.spectator;

import com.viruspoker.model.*;
import com.viruspoker.net.GameListener;
import org.json.JSONObject;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** 공통 화면으로 바꾸어도 공개 경계·장면 순서·입력 차단이 유지되는지 검증한다. */
public class SharedSpectatorTest {
    private static JSONObject snapshot(int seq, boolean reveal) throws Exception {
        return new JSONObject("{\"seq\":" + seq + ",\"reveal\":" + reveal + ","
                + "\"seats\":[{\"id\":\"a\",\"nickname\":\"Alpha\"},{\"id\":\"b\",\"nickname\":\"Beta\"}],"
                + "\"view\":{\"phase\":\"RESPOND\",\"turn\":2,\"active\":0,"
                + "\"players\":[{\"id\":0,\"hand_count\":3,\"hand\":[{\"id\":1,\"virus\":\"MEMZ\"}],"
                + "\"quarantine\":[],\"has_exploit\":true,\"exploit\":{\"id\":1,\"kind\":\"CAPTCHA\"}},"
                + "{\"id\":1,\"hand_count\":5,\"hand\":[{\"id\":2,\"virus\":\"CIH\"}],"
                + "\"quarantine\":[{\"id\":3,\"virus\":\"MEMZ\"}]}],"
                + "\"transfer\":{\"sender\":0,\"receiver\":1,\"claim\":\"CIH\",\"can_pass\":true,"
                + "\"seen_by\":[0],\"card\":{\"id\":7,\"virus\":\"MEMZ\"},\"is_bluff\":true},"
                + "\"ai_reasons\":{\"0\":\"검증용 판단\"},\"exploit_kinds\":[\"CAPTCHA\"]}}");
    }

    @Test public void fullRevealUsesFollowedHandAndSharedPublicBoard() throws Exception {
        SpectatorSnapshot s = new SpectatorSnapshot(snapshot(1, true));
        GameView v = s.perspective(1);
        assertEquals(1, v.you); assertEquals(Virus.CIH, v.hand.get(0).virus);
        assertEquals(5, v.me().handCount); assertEquals(1, v.me().quarantine.size());
        assertEquals(Virus.MEMZ, v.transfer.card.virus);
        assertEquals(Exploit.CAPTCHA, s.perspective(0).exploits.mine.kind);
    }

    @Test public void alwaysRevealKeepsHandTransferAndExploitEvenWhenLegacyRevealFalse() throws Exception {
        SpectatorSnapshot s = new SpectatorSnapshot(snapshot(1, false));
        GameView v = s.perspective(0);
        assertEquals(1, v.hand.size());
        assertEquals(Virus.MEMZ, v.transfer.card.virus);
        assertEquals(Exploit.CAPTCHA, v.exploits.mine.kind);
        assertTrue(v.transfer.card != null && Boolean.TRUE.equals(s.state.transfer.isBluff));
        assertEquals(3, v.me().handCount); assertTrue(v.me().hasExploit);
        assertEquals(1, v.player(1).quarantine.size());
    }

    @Test public void observerNeverGetsPlayableOrRespondableState() throws Exception {
        JSONObject raw = snapshot(1, true);
        GameView responding = new SpectatorSnapshot(raw).perspective(1);
        assertTrue(responding.readOnly); assertFalse(responding.canRespond()); assertFalse(responding.hasPeeked());
        raw.getJSONObject("view").put("phase", "PLAY");
        GameView acting = new SpectatorSnapshot(raw).perspective(0);
        assertFalse(acting.canPlay()); assertFalse(acting.canUseExploit());
        raw.getJSONObject("view").put("phase", "CHOOSE_EXPLOIT");
        assertFalse(new SpectatorSnapshot(raw).perspective(0).mustChooseExploit());
    }

    private static final class Harness implements GameListener, SpectatorGameClient.Source {
        int resets, starts, closes;
        GameView last;
        final List<String> received = new ArrayList<>();
        final SpectatorGameClient client = new SpectatorGameClient(this, () -> resets++);
        Harness() { client.setListener(this); client.start(); }
        @Override public void start(SpectatorGameClient receiver) { starts++; }
        @Override public void close() { closes++; }
        @Override public void onEvent(GameEvent event) { received.add(event.kind); }
        @Override public void onState(GameView view) { last = view; received.add("state"); }
        @Override public void onError(String error) { received.add("error"); }
        @Override public void onBackToRoom() { received.add("room"); }
        void state(int seq, boolean reveal) throws Exception { client.receive("spectator_state", snapshot(seq, reveal)); }
        void event(String kind) throws Exception {
            client.receive("game_event", new JSONObject().put("kind", kind).put("data", new JSONObject()));
        }
    }

    @Test public void actionsAndPrivateEventsCannotReachSharedScreen() throws Exception {
        Harness h = new Harness(); h.state(1, true); h.received.clear();
        h.client.send(Action.declare(true)); h.client.send(Action.peek());
        h.event("CARD_PEEKED"); h.event("EXPLOIT_RECEIVED"); h.state(2, true);
        assertEquals(java.util.Collections.singletonList("state"), h.received);
        assertEquals(1, h.starts);
    }

    @Test public void actionEventsAndSpeechStayBeforeTheirSnapshot() throws Exception {
        Harness h = new Harness(); h.state(1, true); h.received.clear();
        h.event("CARD_GIVEN"); h.event("TALK"); assertTrue(h.received.isEmpty());
        h.state(2, true);
        assertEquals(java.util.Arrays.asList("CARD_GIVEN", "TALK", "state"), h.received);
        h.received.clear(); h.event("AI_STATUS");
        assertEquals(java.util.Collections.singletonList("AI_STATUS"), h.received);
    }

    @Test public void followAndLiveJumpDiscardPendingEventsWithoutInventingActions() throws Exception {
        Harness h = new Harness(); h.state(1, true); h.event("CARD_GIVEN"); h.received.clear();
        h.client.follow(1); assertEquals(1, h.last.you); assertEquals(1, h.resets);
        assertEquals(java.util.Collections.singletonList("state"), h.received);
        h.client.follow(9); assertEquals(1, h.resets);
        h.client.jumpToLive(); assertEquals(2, h.resets);
    }

    @Test public void snapshotKeepsFollowedPerspectiveOnUpdate() throws Exception {
        Harness h = new Harness(); h.state(1, true); h.event("CARD_GIVEN"); h.received.clear();
        h.state(2, false);
        assertEquals(0, h.resets); assertFalse(h.last.hand.isEmpty()); assertNotNull(h.last.transfer.card);
        assertEquals(java.util.Arrays.asList("CARD_GIVEN", "state"), h.received);
    }

    @Test public void oldSnapshotsIgnoredAndNewGameAllowsSequenceReset() throws Exception {
        Harness h = new Harness();
        h.client.receive("room", new JSONObject("{\"code\":\"A\",\"state\":\"PLAYING\"}"));
        h.state(5, true); h.state(4, true); assertEquals(5, h.client.snapshot().state.seq);
        h.client.receive("room", new JSONObject("{\"code\":\"A\",\"state\":\"WAITING\"}"));
        assertNotNull(h.client.snapshot());
        h.client.receive("room", new JSONObject("{\"code\":\"A\",\"state\":\"PLAYING\"}"));
        assertNull(h.client.snapshot()); h.state(1, false); assertEquals(1, h.client.snapshot().state.seq);
    }

    @Test public void pauseAndReconnectClearSnapshotAndKeepFollowChoice() throws Exception {
        Harness h = new Harness(); h.state(1, true); h.client.follow(1); h.client.close();
        assertNull(h.client.snapshot()); assertEquals(1, h.closes);
        h.state(2, true); assertNull(h.client.snapshot());
        h.client.start(); h.state(3, false); assertEquals(1, h.last.you); assertFalse(h.last.hand.isEmpty());
        h.client.receive("welcome", new JSONObject()); assertNull(h.client.snapshot());
    }

    @Test public void followUsesPerspectiveCallbackAndIgnoresSameSeatWhileJumpResets() throws Exception {
        final int[] resets = {0};
        final int[] switches = {0};
        final List<String> received = new ArrayList<>();
        final GameView[] last = {null};
        SpectatorGameClient.Source src = new SpectatorGameClient.Source() {
            @Override public void start(SpectatorGameClient receiver) { }
            @Override public void close() { }
        };
        SpectatorGameClient client = new SpectatorGameClient(src, () -> resets[0]++, () -> switches[0]++);
        client.setListener(new GameListener() {
            @Override public void onEvent(GameEvent event) { received.add(event.kind); }
            @Override public void onState(GameView view) { last[0] = view; received.add("state"); }
            @Override public void onError(String error) { received.add("error"); }
            @Override public void onBackToRoom() { received.add("room"); }
        });
        client.start();
        client.receive("spectator_state", snapshot(1, true));
        client.receive("game_event", new JSONObject().put("kind", "CARD_GIVEN").put("data", new JSONObject()));
        received.clear();

        // 다른 좌석 전환은 전체 초기화가 아닌 경량 시점 전환 콜백만 호출하고 미적용 이벤트는 폐기한다.
        client.follow(1);
        assertEquals(1, last[0].you);
        assertEquals(0, resets[0]);
        assertEquals(1, switches[0]);
        assertEquals(java.util.Collections.singletonList("state"), received);

        // 이미 보고 있는 좌석을 다시 탭하면 무동작으로 처리한다.
        received.clear();
        client.follow(1);
        assertEquals(0, resets[0]);
        assertEquals(1, switches[0]);
        assertTrue(received.isEmpty());

        // jumpToLive는 전체 초기화(resetScreen)를 사용한다.
        client.jumpToLive();
        assertEquals(1, resets[0]);
        assertEquals(1, switches[0]);
    }
}
