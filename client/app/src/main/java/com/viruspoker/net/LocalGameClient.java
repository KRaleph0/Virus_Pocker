package com.viruspoker.net;

import com.viruspoker.engine.BotBrain;
import com.viruspoker.engine.IllegalActionException;
import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.Action;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;

import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * 서버 없이 도는 가짜 서버. 나(플레이어 0) + 봇들로 한 판을 진행한다.
 * 인게임 화면 개발·테스트와 오프라인 데모용. 실제 서버 클라이언트로 바꿔도 화면 코드는 그대로다.
 */
public final class LocalGameClient implements GameClient {
    public static final int ME = 0;
    private static final long BOT_DELAY_MS = 1200;

    /** 봇 한 수를 정한다. null이면 아직 두지 않고 기다린다 (resumeBots로 다시 묻는다). */
    public interface BotPolicy {
        Action decide(int pid, GameView view);
    }

    private final LocalGame game;
    private BotPolicy policy;
    private Scheduler scheduler;
    private GameListener listener;
    private boolean closed;
    private boolean botScheduled;  // 봇 한 수가 이미 예약됨 — 같은 차례에 두 번 두지 않게

    public LocalGameClient(int numPlayers, Random rng, Scheduler scheduler) {
        this(numPlayers, new LocalGame.Rules(), rng, scheduler);
    }

    public LocalGameClient(int numPlayers, LocalGame.Rules rules, Random rng, Scheduler scheduler) {
        this(new LocalGame(numPlayers, rules, rng), (pid, v) -> BotBrain.decide(v, rng), scheduler);
    }

    /** 정해 둔 판과 봇 대본으로 진행 (튜토리얼). */
    public LocalGameClient(LocalGame game, BotPolicy policy, Scheduler scheduler) {
        this.game = game;
        this.policy = policy;
        this.scheduler = scheduler;
    }

    /** 판을 직접 바꾸고(튜토리얼의 익스플로잇 킷 추가 등) 바뀐 상태를 화면에 보낸다. */
    public void change(Consumer<LocalGame> change) {
        if (closed) return;
        change.accept(game);
        publish(Collections.emptyList());
    }

    /** 봇이 기다리던 중이면 다시 두게 한다. */
    public void resumeBots() {
        if (!closed) scheduleBot();
    }

    /** 화면 재생성 시 새 화면의 리스너·스케줄러·봇 정책으로 다시 연결한다. */
    public void rebind(GameListener listener, Scheduler scheduler, BotPolicy policy) {
        if (this.scheduler != null) this.scheduler.cancelAll();
        this.listener = listener;
        this.scheduler = scheduler;
        this.policy = policy;
        this.botScheduled = false;
    }

    /** 현재 진행 중인 판의 최신 플레이어 시점 상태를 돌려준다. */
    public GameView currentView() {
        return game.view(ME);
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
            case SURRENDER:
                return game.surrender(pid);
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
        if (actor < 0 || actor == ME || botScheduled) return;
        botScheduled = true;
        scheduler.postDelayed(() -> {
            botScheduled = false;
            if (closed) return;
            Action a = policy.decide(actor, game.view(actor));
            if (a != null) publish(apply(actor, a));
        }, BOT_DELAY_MS);
    }
}
