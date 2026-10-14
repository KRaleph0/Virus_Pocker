package com.viruspoker.engine;

import com.viruspoker.model.Card;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * 서버 game.py 일반 모드 규칙의 Java 포팅 (익스플로잇 제외).
 * 서버 없이 인게임 화면을 개발·테스트하고 튜토리얼에 재사용하기 위한 로컬 전용 엔진이다.
 * 실제 대전의 판정은 항상 서버가 하므로, 규칙을 바꿀 때는 game.py와 함께 맞출 것.
 *
 * game.py와 다른 점: 우회를 PEEK(몰래 확인) → PASS(새 주장으로 넘김) 두 단계로 나눴다.
 * 넘길 때 붙일 주장은 카드를 본 뒤에 정해야 하기 때문.
 */
public final class LocalGame {
    public static final int COPIES_PER_VIRUS = 8;
    public static final int SAME_VIRUS_LIMIT = 4;

    private static final class Player {
        final int id;
        final List<Card> hand = new ArrayList<>();
        final List<Card> quarantine = new ArrayList<>();

        Player(int id) {
            this.id = id;
        }
    }

    private static final class Transfer {
        Card card;
        int sender;    // 마지막으로 주장한 사람 — 판정이 맞으면 이 사람이 먹는다
        int receiver;
        Virus claim;
        final Set<Integer> seenBy = new TreeSet<>();  // 카드를 본 사람 — 우회 대상에서 제외
        boolean canPass = true;
        boolean peeked;  // 받은 사람이 몰래 확인함 — 이제 넘겨야만 한다
    }

    private final Random rng;
    private final List<Player> players = new ArrayList<>();
    private final List<GameEvent> initialEvents;
    private Phase phase = Phase.PLAY;
    private int active;
    private int turn;
    private Transfer transfer;
    private Integer loser;
    private String lossReason;
    private List<GameEvent> events = new ArrayList<>();

    public LocalGame(int numPlayers, Random rng) {
        if (numPlayers < 2 || numPlayers > 6) {
            throw new IllegalArgumentException("플레이어 수는 2~6명");
        }
        this.rng = rng;
        for (int i = 0; i < numPlayers; i++) {
            players.add(new Player(i));
        }
        // 남는 카드도 버리지 않고 전부 분배 (기본 카드 보존 원칙) — 일부는 1장 더 받는다
        List<Card> deck = buildDeck();
        Collections.shuffle(deck, rng);
        int offset = rng.nextInt(numPlayers);
        for (int i = 0; i < deck.size(); i++) {
            players.get((i + offset) % numPlayers).hand.add(deck.get(i));
        }
        startTurn(rng.nextInt(numPlayers));
        initialEvents = events;
    }

    public static List<Card> buildDeck() {
        List<Card> deck = new ArrayList<>();
        Virus[] kinds = Virus.values();
        for (int i = 0; i < kinds.length; i++) {
            for (int j = 0; j < COPIES_PER_VIRUS; j++) {
                deck.add(new Card(i * COPIES_PER_VIRUS + j, kinds[i]));
            }
        }
        return deck;
    }

    public List<GameEvent> initialEvents() {
        return initialEvents;
    }

    public int numPlayers() {
        return players.size();
    }

    // ---- 행동 ----

    /** 턴 플레이어가 손패 1장을 주장과 함께 target에게 준다. */
    public List<GameEvent> play(int pid, int cardId, int target, Virus claim) {
        begin();
        requireActive(pid);
        Player me = players.get(pid);
        Card card = find(me.hand, cardId);
        checkOther(pid, target);
        requireClaim(claim);
        me.hand.remove(card);
        Transfer t = new Transfer();
        t.card = card;
        t.sender = pid;
        t.receiver = target;
        t.claim = claim;
        t.seenBy.add(pid);
        emit("CARD_GIVEN", null, "sender", pid, "receiver", target, "claim", claim, "can_pass", t.canPass);
        transfer = t;
        phase = Phase.RESPOND;
        return events;
    }

    /** 신뢰(saysTrue) / 의심(!saysTrue). 카드를 열어 판정한다. */
    public List<GameEvent> declare(int pid, boolean saysTrue) {
        begin();
        Transfer t = requireReceiver(pid);
        if (t.peeked) {
            throw new IllegalActionException("확인한 카드는 우회해야 합니다");
        }
        boolean correct = saysTrue == (t.card.virus == t.claim);
        int eater = correct ? t.sender : t.receiver;
        transfer = null;
        emit("CARD_REVEALED", null, "player", pid, "card", t.card, "claim", t.claim,
                "says_true", saysTrue, "correct", correct);
        quarantine(eater, t.card);
        if (phase != Phase.GAME_OVER) {
            startTurn(eater);
        }
        return events;
    }

    /** 우회 1단계: 받은 카드를 몰래 확인한다. 이후에는 반드시 넘겨야 한다. */
    public List<GameEvent> peek(int pid) {
        begin();
        Transfer t = requireReceiver(pid);
        if (t.peeked) {
            throw new IllegalActionException("이미 확인한 카드입니다");
        }
        if (!t.canPass) {
            throw new IllegalActionException("캡차: 이 카드는 우회할 수 없습니다");
        }
        if (passTargets().isEmpty()) {
            throw new IllegalActionException("우회할 수 있는 상대가 없습니다");
        }
        t.peeked = true;
        t.seenBy.add(pid);
        emit("CARD_PEEKED", Collections.singleton(pid), "card", t.card);
        return events;
    }

    /** 우회 2단계: 새 주장을 붙여 아직 보지 않은 사람에게 넘긴다. */
    public List<GameEvent> pass(int pid, int target, Virus claim) {
        begin();
        Transfer t = requireReceiver(pid);
        if (!t.peeked) {
            throw new IllegalActionException("먼저 카드를 확인해야 합니다");
        }
        if (!passTargets().contains(target)) {
            throw new IllegalActionException("우회할 수 없는 대상입니다");
        }
        requireClaim(claim);
        t.sender = pid;
        t.receiver = target;
        t.claim = claim;
        t.peeked = false;
        emit("CARD_PASSED", null, "sender", pid, "receiver", target, "claim", claim);
        return events;
    }

    // ---- 조회 ----

    public List<Integer> passTargets() {
        List<Integer> result = new ArrayList<>();
        Transfer t = transfer;
        if (phase != Phase.RESPOND || !t.canPass) return result;
        for (Player p : players) {
            if (p.id != t.receiver && !t.seenBy.contains(p.id)) result.add(p.id);
        }
        return result;
    }

    /** 지금 행동해야 하는 플레이어. 없으면 -1. */
    public int currentActor() {
        if (phase == Phase.PLAY) return active;
        if (phase == Phase.RESPOND) return transfer.receiver;
        return -1;
    }

    public Phase phase() {
        return phase;
    }

    /** pid에게 보여도 되는 정보만 담은 상태. */
    public GameView view(int pid) {
        Player me = players.get(pid);
        List<GameView.PlayerView> pv = new ArrayList<>();
        for (Player p : players) {
            pv.add(new GameView.PlayerView(p.id, p.hand.size(),
                    Collections.unmodifiableList(new ArrayList<>(p.quarantine))));
        }
        Transfer t = transfer;
        GameView.TransferView tv = null;
        List<Integer> targets = Collections.emptyList();
        if (t != null) {
            tv = new GameView.TransferView(t.sender, t.receiver, t.claim, t.canPass,
                    Collections.unmodifiableList(new ArrayList<>(t.seenBy)),
                    t.seenBy.contains(pid) ? t.card : null);
            if (t.receiver == pid) targets = passTargets();
        }
        return new GameView(pid, phase, turn, active,
                Collections.unmodifiableList(new ArrayList<>(me.hand)),
                Collections.unmodifiableList(pv), tv, Collections.unmodifiableList(targets),
                loser, lossReason);
    }

    // ---- 진행 ----

    private void startTurn(int pid) {
        turn++;
        active = pid;
        emit("TURN_STARTED", null, "player", pid, "turn", turn);
        if (players.get(pid).hand.isEmpty()) {
            lose(pid, "NO_CARDS");
            return;
        }
        phase = Phase.PLAY;
    }

    private void quarantine(int pid, Card card) {
        Player p = players.get(pid);
        p.quarantine.add(card);
        emit("CARD_QUARANTINED", null, "player", pid, "card", card);
        Map<Virus, Integer> counts = new EnumMap<>(Virus.class);
        for (Card c : p.quarantine) {
            counts.merge(c.virus, 1, Integer::sum);
        }
        if (Collections.max(counts.values()) >= SAME_VIRUS_LIMIT) {
            lose(pid, "SAME_VIRUS");
        } else if (counts.size() == Virus.values().length) {
            lose(pid, "HIGHLANDER");
        }
    }

    private void lose(int pid, String reason) {
        phase = Phase.GAME_OVER;
        transfer = null;
        loser = pid;
        lossReason = reason;
        emit("GAME_OVER", null, "loser", pid, "reason", reason);
    }

    // ---- 검증 헬퍼 ----

    private void begin() {
        if (phase == Phase.GAME_OVER) {
            throw new IllegalActionException("게임이 끝났습니다");
        }
        events = new ArrayList<>();
    }

    private void requireActive(int pid) {
        if (phase != Phase.PLAY || pid != active) {
            throw new IllegalActionException("지금은 당신의 턴이 아닙니다");
        }
    }

    private Transfer requireReceiver(int pid) {
        if (phase != Phase.RESPOND || pid != transfer.receiver) {
            throw new IllegalActionException("지금은 응답할 수 없습니다");
        }
        return transfer;
    }

    private void checkOther(int pid, int target) {
        if (target < 0 || target >= players.size() || target == pid) {
            throw new IllegalActionException("잘못된 대상입니다");
        }
    }

    private static void requireClaim(Virus claim) {
        if (claim == null) {
            throw new IllegalActionException("주장할 바이러스를 골라야 합니다");
        }
    }

    private static Card find(List<Card> cards, int cardId) {
        for (Card c : cards) {
            if (c.id == cardId) return c;
        }
        throw new IllegalActionException("해당 카드가 없습니다");
    }

    private void emit(String kind, Set<Integer> to, Object... kv) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            data.put((String) kv[i], kv[i + 1]);
        }
        events.add(new GameEvent(kind, Collections.unmodifiableMap(data), to));
    }
}
