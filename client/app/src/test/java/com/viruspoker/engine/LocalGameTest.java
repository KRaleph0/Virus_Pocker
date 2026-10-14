package com.viruspoker.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import org.junit.Test;

import java.util.Collections;
import java.util.Random;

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
        // 모두 카드를 봤으므로 더 이상 우회 불가 — 신뢰/의심만 가능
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
        for (int seed = 0; seed < 300; seed++) {
            int n = 2 + seed % 5;
            Random rng = new Random(seed);
            LocalGame g = new LocalGame(n, rng);
            int steps = 0;
            while (g.phase() != Phase.GAME_OVER) {
                int actor = g.currentActor();
                Action a = BotBrain.decide(g.view(actor), rng);
                switch (a.type) {
                    case PLAY: g.play(actor, a.cardId, a.target, a.claim); break;
                    case DECLARE: g.declare(actor, a.saysTrue); break;
                    case PEEK: g.peek(actor); break;
                    case PASS: g.pass(actor, a.target, a.claim); break;
                }
                assertEquals(64, totalCards(g));
                assertTrue("게임이 끝나지 않음 seed=" + seed, ++steps < 2000);
            }
            GameView end = g.view(0);
            assertNotNull(end.loser);
            assertNotNull(end.lossReason);
        }
    }
}
