package com.viruspoker.net;

import com.viruspoker.engine.BotBrain;
import com.viruspoker.engine.IllegalActionException;
import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.Action;
import com.viruspoker.model.GameEvent;

import java.util.List;
import java.util.Random;

/**
 * 서버 없이 도는 가짜 서버. 나(플레이어 0) + 봇들로 한 판을 진행한다.
 * 인게임 화면 개발·테스트와 오프라인 데모용. 실제 서버 클라이언트로 바꿔도 화면 코드는 그대로다.
 */
public final class LocalGameClient implements GameClient {
    public static final int ME = 0;
    private static final long BOT_DELAY_MS = 1200;

    private final LocalGame game;
    private final Random rng;
    private final Scheduler scheduler;
    private GameListener listener;
    private boolean closed;

    public LocalGameClient(int numPlayers, Random rng, Scheduler scheduler) {
        this(numPlayers, new LocalGame.Rules(), rng, scheduler);
    }

    public LocalGameClient(int numPlayers, LocalGame.Rules rules, Random rng, Scheduler scheduler) {
        this.rng = rng;
        this.scheduler = scheduler;
        this.game = new LocalGame(numPlayers, rules, rng);
    }

    @Override
    public void setListener(GameListener listener) {
        this.listener = listener;
    }

    @Override
    public void start() {
        publish(game.initialEvents());
    }

    @Override
    public void send(Action action) {
        if (closed) return;
        List<GameEvent> events;
        try {
            events = apply(ME, action);
        } catch (IllegalActionException e) {
            listener.onError(e.getMessage());
            return;
        }
        publish(events);
    }

    @Override
    public void close() {
        closed = true;
        scheduler.cancelAll();
    }

    private List<GameEvent> apply(int pid, Action a) {
        switch (a.type) {
            case PLAY:
                return game.play(pid, a.cardId, a.target, a.claim);
            case DECLARE:
                return game.declare(pid, a.saysTrue);
            case PEEK:
                return game.peek(pid);
            case PASS:
                return game.pass(pid, a.target, a.claim);
            case USE_EXPLOIT:
                return game.useExploit(pid, a.target, a.cardId);
            case CHOOSE_EXPLOIT:
                return game.chooseExploit(pid, a.cardId);
            default:
                throw new IllegalActionException("알 수 없는 행동: " + a.type);
        }
    }

    private void publish(List<GameEvent> events) {
        if (closed) return;
        for (GameEvent e : events) {
            if (e.visible(ME)) listener.onEvent(e);
        }
        listener.onState(game.view(ME));
        scheduleBot();
    }

    private void scheduleBot() {
        int actor = game.currentActor();
        if (actor < 0 || actor == ME) return;
        scheduler.postDelayed(() -> {
            if (closed) return;
            publish(apply(actor, BotBrain.decide(game.view(actor), rng)));
        }, BOT_DELAY_MS);
    }
}
