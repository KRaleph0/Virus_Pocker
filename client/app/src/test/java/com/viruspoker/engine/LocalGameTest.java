package com.viruspoker.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import org.junit.Test;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class LocalGameTest {

    private static int totalCards(LocalGame g) {
        GameView v = g.view(0);
        int total = v.transfer == null ? 0 : 1;
        for (GameView.PlayerView p : v.players) {
            total += p.handCount + p.quarantine.size();
        }
        return total;
    }

    private static Virus other(Virus v) {
        return Virus.values()[(v.ordinal() + 1) % Virus.values().length];
    }

    @Test
    public void dealsAllCards() {
        for (int n = 2; n <= 6; n++) {
            LocalGame g = new LocalGame(n, new Random(n));
            assertEquals(64, totalCards(g));
            assertEquals(Phase.PLAY, g.phase());
        }
    }

    @Test
    public void correctTrustSendsCardToSender() {
        LocalGame g = new LocalGame(3, new Random(1));
        int sender = g.currentActor();
        int receiver = (sender + 1) % 3;
        Card card = g.view(sender).hand.get(0);
        g.play(sender, card.id, receiver, card.virus);
        g.declare(receiver, true);
        assertTrue(g.view(0).player(sender).quarantine.contains(card));
        assertEquals(sender, g.view(0).active);
    }

    @Test
    public void wrongDoubtSendsCardToReceiver() {
        LocalGame g = new LocalGame(3, new Random(2));
        int sender = g.currentActor();
        int receiver = (sender + 1) % 3;
        Card card = g.view(sender).hand.get(0);
        g.play(sender, card.id, receiver, card.virus);
        g.declare(receiver, false);
        assertTrue(g.view(0).player(receiver).quarantine.contains(card));
        assertEquals(receiver, g.view(0).active);
    }

    @Test
    public void caughtLieSendsCardToSender() {
        LocalGame g = new LocalGame(3, new Random(3));
        int sender = g.currentActor();
        int receiver = (sender + 1) % 3;
        Card card = g.view(sender).hand.get(0);
        g.play(sender, card.id, receiver, other(card.virus));
        g.declare(receiver, false);
        assertTrue(g.view(0).player(sender).quarantine.contains(card));
    }

    @Test
    public void peekRevealsOnlyToPeekerAndForbidsDeclare() {
        LocalGame g = new LocalGame(3, new Random(4));
        int a = g.currentActor();
        int b = (a + 1) % 3;
        int c = (a + 2) % 3;
        Card card = g.view(a).hand.get(0);
        g.play(a, card.id, b, card.virus);
        assertNull(g.view(b).transfer.card);

        g.peek(b);
        assertEquals(card, g.view(b).transfer.card);
        assertNull(g.view(c).transfer.card);
        assertEquals(Collections.singletonList(c), g.view(b).passTargets);
        assertThrows(IllegalActionException.class, () -> g.declare(b, true));

        g.pass(b, c, card.virus);
        assertEquals(b, g.view(0).transfer.sender);
        // 모두 카드를 봤으므로 더 이상 넘기기 불가 — 진짜/가짜 선언만 가능
        assertTrue(g.view(c).passTargets.isEmpty());
        assertThrows(IllegalActionException.class, () -> g.peek(c));
        g.declare(c, true);
        assertTrue(g.view(0).player(b).quarantine.contains(card));
    }

    @Test
    public void passRequiresPeekFirst() {
        LocalGame g = new LocalGame(3, new Random(5));
        int a = g.currentActor();
        int b = (a + 1) % 3;
        Card card = g.view(a).hand.get(0);
        g.play(a, card.id, b, card.virus);
        assertThrows(IllegalActionException.class, () -> g.pass(b, (a + 2) % 3, card.virus));
    }

    @Test
    public void twoPlayersCannotPass() {
        LocalGame g = new LocalGame(2, new Random(6));
        int a = g.currentActor();
        int b = 1 - a;
        Card card = g.view(a).hand.get(0);
        g.play(a, card.id, b, card.virus);
        assertThrows(IllegalActionException.class, () -> g.peek(b));
    }

    @Test
    public void rejectedActionDoesNotChangeState() {
        LocalGame g = new LocalGame(4, new Random(7));
        int a = g.currentActor();
        int notActive = (a + 1) % 4;
        Card card = g.view(notActive).hand.get(0);
        int before = g.view(notActive).hand.size();
        assertThrows(IllegalActionException.class, () -> g.play(notActive, card.id, a, card.virus));
        assertThrows(IllegalActionException.class, () -> g.play(a, -1, notActive, card.virus));
        assertThrows(IllegalActionException.class, () -> g.play(a, g.view(a).hand.get(0).id, a, card.virus));
        assertEquals(before, g.view(notActive).hand.size());
        assertEquals(Phase.PLAY, g.phase());
        assertNull(g.view(0).transfer);
    }

    @Test
    public void botGamesConserveCardsAndEnd() {
        Set<Exploit> used = EnumSet.noneOf(Exploit.class);
        for (int seed = 0; seed < 300; seed++) {
            int n = 2 + seed % 5;
            Random rng = new Random(seed);
            LocalGame g = new LocalGame(n, seed % 2 == 0 ? new LocalGame.Rules() : LocalGame.Rules.noExploits(), rng);
            int steps = 0;
            while (g.phase() != Phase.GAME_OVER) {
                int actor = g.currentActor();
                Action a = BotBrain.decide(g.view(actor), rng);
                switch (a.type) {
                    case PLAY: g.play(actor, a.cardId, a.target, a.claim); break;
                    case DECLARE: g.declare(actor, a.saysTrue); break;
                    case PEEK: g.peek(actor); break;
                    case PASS: g.pass(actor, a.target, a.claim); break;
                    case USE_EXPLOIT:
                        used.add(g.view(actor).exploits.mine.kind);
                        g.useExploit(actor, a.target, a.cardId);
                        break;
                    case CHOOSE_EXPLOIT: g.chooseExploit(actor, a.cardId); break;
                }
                assertEquals(64, totalCards(g));
                assertTrue("게임이 끝나지 않음 seed=" + seed, ++steps < 2000);
            }
            GameView end = g.view(0);
            assertNotNull(end.loser);
            assertNotNull(end.lossReason);
        }
        assertEquals("봇이 모든 익스플로잇을 한 번 이상 써야 함", EnumSet.allOf(Exploit.class), used);
    }

    // ---- 익스플로잇 ----

    /** a가 거짓 주장으로 b에게 주고 b가 "가짜" 적중 → a 격리소에 1장, a의 턴. */
    private static Card feedSender(LocalGame g, int a, int b) {
        Card card = g.view(a).hand.get(0);
        g.play(a, card.id, b, other(card.virus));
        g.declare(b, false);
        return card;
    }

    @Test
    public void rotationBansOneOrTwoKinds() {
        for (int seed = 0; seed < 50; seed++) {
            int n = 2 + seed % 5;
            LocalGame g = new LocalGame(n, new Random(seed));
            GameView.ExploitState ex = g.view(0).exploits;
            assertTrue(ex.banned.size() == 1 || ex.banned.size() == 2);
            assertEquals(Exploit.values().length - (n == 2 ? 1 : 0), ex.kinds.size() + ex.banned.size());
            if (n == 2) {
                assertFalse(ex.kinds.contains(Exploit.FIREWALL));
                assertFalse(ex.banned.contains(Exploit.FIREWALL));
            }
            GameEvent first = g.initialEvents().get(0);
            assertEquals("EXPLOIT_ROTATION", first.kind);
            assertEquals(ex.kinds, first.data.get("kinds"));
        }
        GameView off = new LocalGame(4, LocalGame.Rules.noExploits(), new Random(1)).view(0);
        assertFalse(off.exploits.enabled());
    }

    @Test
    public void forceQuitHandsTurnWithoutPlaying() {
        LocalGame g = new LocalGame(3, new Random(10));
        int a = g.currentActor();
        int c = (a + 2) % 3;
        g.giveExploit(a, Exploit.FORCE_QUIT);
        int hand = g.view(a).hand.size();
        g.useExploit(a, c, -1);
        assertEquals(c, g.currentActor());
        assertEquals(hand, g.view(a).hand.size());
        assertNull(g.view(a).exploits.mine);
    }

    @Test
    public void captchaBlocksPassAndOncePerTurn() {
        LocalGame g = new LocalGame(3, new Random(11));
        int a = g.currentActor();
        int b = (a + 1) % 3;
        g.giveExploit(a, Exploit.CAPTCHA);
        g.useExploit(a, -1, -1);
        assertTrue(g.view(a).exploits.captchaArmed);
        g.giveExploit(a, Exploit.P2P_SHARE);
        assertThrows(IllegalActionException.class, () -> g.useExploit(a, -1, -1));
        Card card = g.view(a).hand.get(0);
        g.play(a, card.id, b, card.virus);
        assertFalse(g.view(b).transfer.canPass);
        assertThrows(IllegalActionException.class, () -> g.peek(b));
    }

    @Test
    public void firewallReturnsCardToSender() {
        LocalGame g = new LocalGame(3, new Random(12));
        int a = g.currentActor();
        int b = (a + 1) % 3;
        g.giveExploit(a, Exploit.FIREWALL);
        g.useExploit(a, -1, -1);
        assertTrue(g.view(b).player(a).firewall);
        assertEquals(3, g.view(b).player(a).firewallTurns);  // 설치한 턴에는 전체 턴 수
        // a가 거짓 주장 → b가 "진짜"(빗나감) → b가 먹고 b의 턴
        Card first = g.view(a).hand.get(0);
        g.play(a, first.id, b, other(first.virus));
        g.declare(b, true);
        assertEquals(b, g.currentActor());
        Card card = g.view(b).hand.get(0);
        int hand = g.view(b).hand.size();
        g.play(b, card.id, a, card.virus);
        assertEquals(Phase.PLAY, g.phase());
        assertEquals(b, g.currentActor());
        assertEquals(hand, g.view(b).hand.size());
        assertFalse(g.view(b).player(a).firewall);
    }

    @Test
    public void hotfixMovesQuarantineCard() {
        LocalGame g = new LocalGame(3, new Random(13));
        int a = g.currentActor();
        int b = (a + 1) % 3;
        Card card = feedSender(g, a, b);
        assertEquals(a, g.currentActor());
        g.giveExploit(a, Exploit.HOTFIX);
        g.useExploit(a, b, card.id);
        assertFalse(g.view(0).player(a).quarantine.contains(card));
        assertTrue(g.view(0).player(b).quarantine.contains(card));
        assertEquals(Phase.PLAY, g.phase());
        assertEquals(64, totalCards(g));
    }

    @Test
    public void systemRestoreNeedsQuarantineAndReturnsCard() {
        LocalGame g = new LocalGame(3, new Random(14));
        int a = g.currentActor();
        g.giveExploit(a, Exploit.SYSTEM_RESTORE);
        assertThrows(IllegalActionException.class, () -> g.useExploit(a, -1, -1));
        assertNotNull("검증 실패 시 카드는 남아야 함", g.view(a).exploits.mine);
        Card card = feedSender(g, a, (a + 1) % 3);
        g.giveExploit(a, Exploit.SYSTEM_RESTORE);
        g.useExploit(a, -1, -1);
        assertTrue(g.view(a).hand.contains(card));
        assertTrue(g.view(a).player(a).quarantine.isEmpty());
    }

    @Test
    public void overLimitDrawAsksWhichToKeep() {
        LocalGame.Rules rules = new LocalGame.Rules();
        rules.exploitDrawEvery = 1;
        LocalGame g = new LocalGame(3, rules, new Random(15));
        int a = g.currentActor();
        g.giveExploit(a, Exploit.CAPTCHA);
        int keep = g.view(a).exploits.mine.id;
        feedSender(g, a, (a + 1) % 3);
        assertEquals(Phase.CHOOSE_EXPLOIT, g.phase());
        assertEquals(a, g.currentActor());
        List<?> pending = g.view(a).exploits.pending;
        assertEquals(2, pending.size());
        assertNull(g.view((a + 1) % 3).exploits.pending);
        g.chooseExploit(a, keep);
        assertEquals(Phase.PLAY, g.phase());
        assertEquals(Exploit.CAPTCHA, g.view(a).exploits.mine.kind);
    }

    @Test
    public void surrenderEndsGameImmediatelyEvenOffTurn() {
        LocalGame g = new LocalGame(3, new Random(16));
        int offTurn = (g.currentActor() + 1) % 3;
        List<GameEvent> ev = g.surrender(offTurn);
        assertEquals(Phase.GAME_OVER, g.phase());
        assertEquals(Integer.valueOf(offTurn), g.view(0).loser);
        assertEquals("SURRENDER", g.view(0).lossReason);
        assertEquals(1, ev.size());
        assertEquals("GAME_OVER", ev.get(0).kind);
        assertEquals("항복", com.viruspoker.game.EventText.lossReason("SURRENDER"));
        assertThrows(IllegalActionException.class, () -> g.surrender(0));
    }
}
