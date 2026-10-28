package com.viruspoker.ai.spectator;

import com.viruspoker.ai.model.SpectatorStateView;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.Phase;
import com.viruspoker.net.Protocol;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

/** 관전 공개 경계와 서버 진행을 막지 않는 장면 재생을 검증한다. */
public class SpectatorPlaybackTest {
    private SpectatorStateView state(int seq, boolean reveal) {
        return SpectatorStateView.fromJson("{\"seq\":"+seq+",\"reveal\":"+reveal+",\"seats\":[{\"nickname\":\"A\"},{\"nickname\":\"B\"}],"
                +"\"view\":{\"turn\":3,\"phase\":\"RESPOND\",\"active\":0,\"players\":["
                +"{\"id\":0,\"hand_count\":2,\"has_exploit\":true,\"firewall\":true,\"quarantine\":[{\"id\":9,\"virus\":\"MEMZ\"}],\"hand\":[{\"id\":1,\"virus\":\"ILOVEYOU\"}]},"
                +"{\"id\":1,\"hand_count\":1}],\"transfer\":{\"sender\":0,\"receiver\":1,\"claim\":\"MEMZ\","
                +"\"card\":{\"id\":4,\"virus\":\"ILOVEYOU\"},\"is_bluff\":true,\"verdict_badge\":\"BLUFF\",\"verdict_label\":\"블러핑!\"}},"
                +"\"ai_reasons\":{\"0\":\"검증용 판단 근거\"}}");
    }
    private GameEvent event(String kind,String data) throws Exception {
        return Protocol.event(new JSONObject("{\"kind\":\""+kind+"\",\"data\":"+data+"}"));
    }
    @Test public void privateSnapshotDiscardsUnexpectedSecretsButKeepsPublicBoard() {
        SpectatorStateView s=state(1,false);
        assertTrue(s.players.get(0).hand.isEmpty()); assertTrue(s.aiReasons.isEmpty());
        assertNull(s.transfer.card); assertNull(s.transfer.isBluff); assertNull(s.transfer.formattedVerdictBadge());
        assertEquals(1,s.players.get(0).quarantine.size()); assertEquals(2,s.players.get(0).handCount);
        assertTrue(s.players.get(0).hasExploit); assertTrue(s.players.get(0).firewall);
    }
    @Test public void revealedSnapshotKeepsServerVerdictAndTurn() {
        SpectatorStateView s=state(1,true);
        assertEquals(3,s.turn); assertEquals(1,s.players.get(0).hand.size());
        assertEquals("검증용 판단 근거",s.reasonForSeat(0)); assertEquals("🔴 블러핑!",s.transfer.formattedVerdictBadge());
    }
    @Test public void firstSnapshotImmediateAndNextActionWaitsReadingTime() {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0); p.offer(state(2,true),100);
        assertEquals(1,p.current().state.seq); assertEquals(1,p.pendingCount());
        p.tick(2499); assertEquals(1,p.current().state.seq);
        p.tick(2500); assertEquals(2,p.current().state.seq); assertEquals(0,p.pendingCount());
    }
    @Test public void duplicateSequenceUpdatesWithoutExtraDelayAndOldSnapshotsIgnored() {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(2,true),0); p.offer(state(2,true),100);
        assertEquals(0,p.pendingCount()); p.offer(state(1,true),200); assertEquals(2,p.current().state.seq);
        p.offer(state(3,true),300); p.offer(state(3,true),400); assertEquals(1,p.pendingCount());
        p.tick(2500); assertEquals(3,p.current().state.seq);
    }
    @Test public void revokingRevealPurgesOldFramesImmediately() {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0); p.offer(state(2,true),10);
        p.offer(state(3,false),20); assertEquals(3,p.current().state.seq); assertEquals(0,p.pendingCount());
        assertFalse(p.current().state.reveal); assertNull(p.current().state.reasonForSeat(0));
    }
    @Test public void queuedSpeechDoesNotAppearOnAnEarlierScene() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0); p.offer(state(2,true),10);
        p.event(event("TALK","{\"player\":0,\"text\":\"다음 장면 대사\"}"),20);
        assertEquals("",p.speech(0,20)); p.tick(2500); assertEquals("다음 장면 대사",p.speech(0,2500));
        assertEquals("",p.speech(0,7000));
    }
    @Test public void standaloneTalkAppearsWithoutSnapshotEvenAfterIdle() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0);
        p.event(event("TALK","{\"player\":1,\"text\":\"안녕하세요\"}"),10000);
        assertEquals("안녕하세요",p.speech(1,10001)); assertEquals("",p.speech(1,14500));
    }
    @Test public void actionSpeechWaitsForItsOwnSnapshot() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0);
        p.event(event("CARD_GIVEN","{\"sender\":0,\"receiver\":1}"),10);
        p.event(event("TALK","{\"player\":0,\"text\":\"전달한 카드 대사\"}"),11);
        assertEquals("",p.speech(0,12)); p.offer(state(2,true),13);
        assertEquals("",p.speech(0,14)); p.tick(2500); assertEquals("전달한 카드 대사",p.speech(0,2500));
    }
    @Test public void privateEventsAreNotReplayed() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0);
        p.event(event("CARD_PEEKED","{\"player\":0}"),1);
        p.event(new GameEvent("PRIVATE",Collections.emptyMap(),Collections.singleton(0)),2);
        p.offer(state(2,true),3); p.tick(2500); assertTrue(p.current().events().isEmpty());
    }
    @Test public void backlogIsBoundedAndCanJumpToLatestWithoutReplayingSpeech() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0);
        for(int n=2;n<=15;n++)p.offer(state(n,true),n);
        assertTrue(p.pendingCount()<=SpectatorPlayback.MAX_PENDING); assertTrue(p.resynced());
        p.event(event("TALK","{\"player\":0,\"text\":\"이전 대사\"}"),16);
        p.jumpToLive(17); assertEquals(15,p.current().state.seq); assertEquals(0,p.pendingCount()); assertEquals("",p.speech(0,17));
    }
    @Test public void reconnectResetAllowsLowerSequenceAndPreservesValidFollow() {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(80,true),0); p.follow(1); p.follow(8);
        assertEquals(1,p.followed()); p.reset(); assertNull(p.current()); p.offer(state(1,false),100);
        assertEquals(1,p.current().state.seq); assertEquals(1,p.followed());
    }
    @Test public void snapshotOverridesEarlierStatusAndRejectsWrongAiIdentity() throws Exception {
        SpectatorStateView s=SpectatorStateView.fromJson("{\"seq\":1,\"seats\":[{\"ai\":{\"ai_id\":\"one\",\"status\":\"READY\"}}],\"view\":{\"players\":[{\"id\":0}]}}");
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(s,0);
        p.event(event("AI_STATUS","{\"player\":0,\"ai_id\":\"wrong\",\"status\":\"THINKING\"}"),1);
        assertEquals("",p.hint(0));
        p.event(event("AI_STATUS","{\"player\":0,\"ai_id\":\"one\",\"status\":\"THINKING\",\"hint_text\":\"판단 중\"}"),2);
        assertEquals("판단 중",p.hint(0)); p.offer(s,3); assertEquals("",p.hint(0));
    }
    @Test public void standaloneSpeechIsNotCopiedIntoNextAction() throws Exception {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0);
        p.event(event("TALK","{\"player\":0,\"text\":\"현재 장면 대사\"}"),10);
        p.offer(state(2,true),20); p.tick(2510); assertEquals("",p.speech(0,2510));
    }
    @Test public void finalFrameIsReplayedAfterPendingAction() {
        SpectatorPlayback p=new SpectatorPlayback(); p.offer(state(1,true),0); p.offer(state(2,true),1);
        SpectatorStateView end=SpectatorStateView.fromJson("{\"seq\":3,\"view\":{\"phase\":\"GAME_OVER\",\"players\":[{\"id\":0},{\"id\":1}],\"loser\":1}}");
        // 공개 모드가 같은 판의 마지막 상태.
        SpectatorStateView first=state(1,false); p.reset(); p.offer(first,0); p.offer(state(2,false),1); p.offer(end,2);
        p.tick(2500); assertEquals(2,p.current().state.seq); p.tick(5000); assertEquals(Phase.GAME_OVER,p.current().state.phase);
    }
}
