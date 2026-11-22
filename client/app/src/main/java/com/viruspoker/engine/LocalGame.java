package com.viruspoker.engine;

import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.ExploitCard;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * 서버 game.py 일반 모드 규칙(익스플로잇 포함)의 Java 포팅.
 * 서버 없이 인게임 화면을 개발·테스트하고 튜토리얼에 재사용하기 위한 로컬 전용 엔진이다.
 * 실제 대전의 판정은 항상 서버가 하므로, 규칙을 바꿀 때는 game.py와 함께 맞출 것.
 *
 * 무작위 결과(분배, 로테이션 등)는 서버와 같은 시드라도 다르게 나온다 — 규칙만 같으면 된다.
 */
public final class LocalGame {
    public static final int COPIES_PER_VIRUS = 8;
    public static final int SAME_VIRUS_LIMIT = 4;

    /** game.py의 Rules와 같은 값. */
    public static final class Rules {
        public boolean exploitsEnabled = true;
        /** 격리소에 카드가 N장 쌓일 때마다 익스플로잇 1장 드로우. */
        public int exploitDrawEvery = com.viruspoker.model.Exploit.DRAW_EVERY;
        public int exploitCopies = 3;
        /** 로테이션: 판 시작 시 빼는 종류 수 (최소~최대). */
        public int exploitBansMin = 1;
        public int exploitBansMax = 2;
        public int firewallTurns = 3;

        public static Rules noExploits() {
            Rules r = new Rules();
            r.exploitsEnabled = false;
            return r;
        }
    }

    private static final class Player {
        final int id;
        final List<Card> hand = new ArrayList<>();
        final List<Card> quarantine = new ArrayList<>();
        ExploitCard exploit;
        Integer firewallUntil;  // 이 턴 번호까지 방화벽 유지
        int quarantineCount;    // 드로우 주기 계산용 누적 격리 횟수

        Player(int id) {
            this.id = id;
        }
    }

    private static final class Transfer {
        Card card;
        int sender;    // 마지막으로 주장한 사람 — 판정이 맞으면 이 사람이 먹는다
        int receiver;
        Virus claim;
        final Set<Integer> seenBy = new TreeSet<>();  // 카드를 본 사람 — 넘길 대상에서 제외
        boolean canPass = true;
        boolean peeked;  // 받은 사람이 몰래 확인함 — 이제 넘겨야만 한다
    }

    private final Random rng;
    private final Rules rules;
    private final List<Player> players = new ArrayList<>();
    private final List<GameEvent> initialEvents;
    private Phase phase = Phase.PLAY;
    private int active;
    private int turn;
    private Transfer transfer;
    private Integer loser;
    private String lossReason;
    private List<GameEvent> events = new ArrayList<>();

    private final List<ExploitCard> exploitDeck = new ArrayList<>();
    private final List<ExploitCard> exploitDiscard = new ArrayList<>();
    private final List<Exploit> exploitKinds = new ArrayList<>();
    private final List<Exploit> bannedExploits = new ArrayList<>();
    private boolean exploitUsed;
    private boolean captchaArmed;
    private int pendingPlayer = -1;
    private ExploitCard pendingExploit;
    private Runnable resume;

    public LocalGame(int numPlayers, Random rng) {
        this(numPlayers, new Rules(), rng);
    }

    public LocalGame(int numPlayers, Rules rules, Random rng) {
        if (numPlayers < 2 || numPlayers > 6) {
            throw new IllegalArgumentException("플레이어 수는 2~6명");
        }
        this.rng = rng;
        this.rules = rules;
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

        if (rules.exploitsEnabled) {
            // 방화벽은 피해 갈 대상이 있어야 의미가 있어 2인 판에서 제외
            List<Exploit> pool = new ArrayList<>(Arrays.asList(Exploit.values()));
            if (numPlayers == 2) pool.remove(Exploit.FIREWALL);
            int bans = rules.exploitBansMin + rng.nextInt(rules.exploitBansMax - rules.exploitBansMin + 1);
            List<Exploit> shuffled = new ArrayList<>(pool);
            Collections.shuffle(shuffled, rng);
            Set<Exploit> banned = EnumSet.noneOf(Exploit.class);
            banned.addAll(shuffled.subList(0, Math.min(bans, pool.size() - 1)));
            for (Exploit k : pool) {
                (banned.contains(k) ? bannedExploits : exploitKinds).add(k);
            }
            int id = 0;
            for (Exploit k : exploitKinds) {
                for (int i = 0; i < rules.exploitCopies; i++) exploitDeck.add(new ExploitCard(id++, k));
            }
            Collections.shuffle(exploitDeck, rng);
            emit("EXPLOIT_ROTATION", null, "kinds", Collections.unmodifiableList(new ArrayList<>(exploitKinds)),
                    "banned", Collections.unmodifiableList(new ArrayList<>(bannedExploits)));
        }

        startTurn(rng.nextInt(numPlayers));
        initialEvents = events;
    }

    /**
     * 손패·격리소·첫 차례를 정해 둔 판 (튜토리얼용, 익스플로잇 없음).
     * 카드 번호는 플레이어 순서대로 손패 → 격리소 차례로 0부터 붙인다.
     */
    public LocalGame(List<List<Virus>> hands, List<List<Virus>> quarantines, int first) {
        if (hands.size() < 2 || hands.size() > 6 || quarantines.size() != hands.size()) {
            throw new IllegalArgumentException("플레이어 수는 2~6명");
        }
        this.rng = new Random(0);
        this.rules = Rules.noExploits();
        int id = 0;
        for (int i = 0; i < hands.size(); i++) {
            Player p = new Player(i);
            for (Virus v : hands.get(i)) p.hand.add(new Card(id++, v));
            for (Virus v : quarantines.get(i)) {
                p.quarantine.add(new Card(id++, v));
                p.quarantineCount++;
            }
            players.add(p);
        }
        startTurn(first);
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
        t.canPass = !captchaArmed;
        captchaArmed = false;
        emit("CARD_GIVEN", null, "sender", pid, "receiver", target, "claim", claim, "can_pass", t.canPass);
        deliver(t);
        return events;
    }

    /** "진짜"(saysTrue) / "가짜"(!saysTrue) 선언. 카드를 열어 판정한다. */
    public List<GameEvent> declare(int pid, boolean saysTrue) {
        begin();
        Transfer t = requireReceiver(pid);
        if (t.peeked) {
            throw new IllegalActionException("확인한 카드는 넘겨야 합니다");
        }
        boolean correct = saysTrue == (t.card.virus == t.claim);
        int eater = correct ? t.sender : t.receiver;
        transfer = null;
        emit("CARD_REVEALED", null, "player", pid, "card", t.card, "claim", t.claim,
                "says_true", saysTrue, "correct", correct);
        quarantine(eater, t.card, () -> startTurn(eater));
        return events;
    }

    /** 넘기기 1단계: 받은 카드를 몰래 확인한다. 이후에는 반드시 넘겨야 한다. */
    public List<GameEvent> peek(int pid) {
        begin();
        Transfer t = requireReceiver(pid);
        if (t.peeked) {
            throw new IllegalActionException("이미 확인한 카드입니다");
        }
        if (!t.canPass) {
            throw new IllegalActionException("캡차: 이 카드는 넘길 수 없습니다");
        }
        if (passTargets().isEmpty()) {
            throw new IllegalActionException("넘길 수 있는 상대가 없습니다");
        }
        t.peeked = true;
        t.seenBy.add(pid);
        emit("CARD_PEEKED", Collections.singleton(pid), "card", t.card);
        return events;
    }

    /** 넘기기 2단계: 새 주장을 붙여 아직 보지 않은 사람에게 넘긴다. */
    public List<GameEvent> pass(int pid, int target, Virus claim) {
        begin();
        Transfer t = requireReceiver(pid);
        if (!t.peeked) {
            throw new IllegalActionException("먼저 카드를 확인해야 합니다");
        }
        if (!passTargets().contains(target)) {
            throw new IllegalActionException("넘길 수 없는 대상입니다");
        }
        requireClaim(claim);
        t.sender = pid;
        t.receiver = target;
        t.claim = claim;
        t.peeked = false;
        emit("CARD_PASSED", null, "sender", pid, "receiver", target, "claim", claim);
        deliver(t);
        return events;
    }

    /** 자기 턴에 본인만, 1턴에 1장. target / cardId(내 격리소 카드)는 종류에 따라 필요 (없으면 -1). */
    public List<GameEvent> useExploit(int pid, int target, int cardId) {
        begin();
        requireActive(pid);
        Player me = players.get(pid);
        if (exploitUsed) {
            throw new IllegalActionException("이번 턴에 이미 익스플로잇을 사용했습니다");
        }
        if (me.exploit == null) {
            throw new IllegalActionException("보유한 익스플로잇이 없습니다");
        }
        Runnable apply = prepareExploit(me, me.exploit.kind, target, cardId);
        emit("EXPLOIT_USED", null, "player", pid, "exploit", me.exploit);
        exploitDiscard.add(me.exploit);
        me.exploit = null;
        exploitUsed = true;
        apply.run();
        return events;
    }

    /** 보유 한도(1장) 초과 시 남길 카드를 고르고 나머지는 폐기. */
    public List<GameEvent> chooseExploit(int pid, int keepId) {
        begin();
        if (phase != Phase.CHOOSE_EXPLOIT || pendingPlayer != pid) {
            throw new IllegalActionException("지금은 익스플로잇을 고를 수 없습니다");
        }
        Player me = players.get(pid);
        ExploitCard keep;
        ExploitCard drop;
        if (me.exploit.id == keepId) {
            keep = me.exploit;
            drop = pendingExploit;
        } else if (pendingExploit.id == keepId) {
            keep = pendingExploit;
            drop = me.exploit;
        } else {
            throw new IllegalActionException("고를 수 없는 카드입니다");
        }
        me.exploit = keep;
        exploitDiscard.add(drop);
        pendingPlayer = -1;
        pendingExploit = null;
        Runnable r = resume;
        resume = null;
        r.run();
        return events;
    }

    /** 참가자가 항복한다. 차례와 무관하게 즉시 해당 좌석 패배로 게임을 종료한다. */
    public List<GameEvent> surrender(int pid) {
        begin();
        if (pid < 0 || pid >= players.size()) {
            throw new IllegalActionException("잘못된 좌석입니다");
        }
        lose(pid, "SURRENDER");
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
        if (phase == Phase.CHOOSE_EXPLOIT) return pendingPlayer;
        return -1;
    }

    public Phase phase() {
        return phase;
    }

    /** 방화벽이 앞으로 지켜 주는 턴 수 (설치한 턴에는 전체 턴 수, 없으면 0). 서버 game.py와 같은 계산. */
    private int firewallTurnsLeft(Player p) {
        if (p.firewallUntil == null) return 0;
        return Math.min(p.firewallUntil - turn + 1, rules.firewallTurns);
    }

    /** pid에게 보여도 되는 정보만 담은 상태. */
    public GameView view(int pid) {
        Player me = players.get(pid);
        List<GameView.PlayerView> pv = new ArrayList<>();
        for (Player p : players) {
            pv.add(new GameView.PlayerView(p.id, p.hand.size(),
                    Collections.unmodifiableList(new ArrayList<>(p.quarantine)),
                    p.exploit != null, p.firewallUntil != null, firewallTurnsLeft(p)));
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
        GameView.ExploitState ex = GameView.ExploitState.NONE;
        if (rules.exploitsEnabled) {
            List<ExploitCard> pending = pendingPlayer == pid
                    ? Collections.unmodifiableList(Arrays.asList(me.exploit, pendingExploit)) : null;
            ex = new GameView.ExploitState(me.exploit, exploitUsed, captchaArmed,
                    Collections.unmodifiableList(new ArrayList<>(exploitKinds)),
                    Collections.unmodifiableList(new ArrayList<>(bannedExploits)), pending);
        }
        return new GameView(pid, phase, turn, active,
                Collections.unmodifiableList(new ArrayList<>(me.hand)),
                Collections.unmodifiableList(pv), tv, Collections.unmodifiableList(targets),
                loser, lossReason, ex);
    }

    /** 테스트용: 익스플로잇을 쥐여 준다 (기존 카드는 덮어씀). */
    /** 익스플로잇 1장을 쥐여 준다 (테스트·튜토리얼용). */
    public void giveExploit(int pid, Exploit kind) {
        players.get(pid).exploit = new ExploitCard(1000 + turn * 10 + pid, kind);
    }

    /**
     * 판 도중에 익스플로잇을 켠다 (튜토리얼의 "익스플로잇 킷 추가").
     * 이번 판에 쓰는 종류만 정하고 덱은 두지 않는다 — 카드는 giveExploit으로 직접 쥐여 준다.
     */
    public void enableExploits(List<Exploit> kinds) {
        rules.exploitsEnabled = true;
        rules.exploitDrawEvery = Integer.MAX_VALUE;  // 격리소가 쌓여도 덱에서 뽑지 않는다
        exploitKinds.clear();
        exploitKinds.addAll(kinds);
    }

    // ---- 진행 ----

    private void startTurn(int pid) {
        turn++;
        active = pid;
        exploitUsed = false;
        captchaArmed = false;
        for (Player p : players) {
            if (p.firewallUntil != null && turn > p.firewallUntil) {
                p.firewallUntil = null;
                emit("FIREWALL_EXPIRED", null, "player", p.id);
            }
        }
        emit("TURN_STARTED", null, "player", pid, "turn", turn);
        if (players.get(pid).hand.isEmpty()) {
            lose(pid, "NO_CARDS");
            return;
        }
        phase = Phase.PLAY;
    }

    private void deliver(Transfer t) {
        Player receiver = players.get(t.receiver);
        if (receiver.firewallUntil == null) {
            transfer = t;
            phase = Phase.RESPOND;
            return;
        }
        // 방화벽: 공개 후 진위와 상관없이 낸 사람 손패로 반송, 1회 발동 시 소멸
        receiver.firewallUntil = null;
        transfer = null;
        players.get(t.sender).hand.add(t.card);
        emit("FIREWALL_TRIGGERED", null, "player", receiver.id, "sender", t.sender,
                "card", t.card, "claim", t.claim);
        if (t.sender == active) {
            phase = Phase.PLAY;
        } else {
            startTurn(t.sender);
        }
    }

    private void quarantine(int pid, Card card, Runnable then) {
        Player p = players.get(pid);
        p.quarantine.add(card);
        emit("CARD_QUARANTINED", null, "player", pid, "card", card);
        Map<Virus, Integer> counts = new EnumMap<>(Virus.class);
        for (Card c : p.quarantine) {
            counts.merge(c.virus, 1, Integer::sum);
        }
        if (Collections.max(counts.values()) >= SAME_VIRUS_LIMIT) {
            lose(pid, "SAME_VIRUS");
            return;
        }
        if (counts.size() == Virus.values().length) {
            lose(pid, "HIGHLANDER");
            return;
        }
        p.quarantineCount++;
        if (rules.exploitsEnabled && p.quarantineCount % rules.exploitDrawEvery == 0) {
            drawExploit(p, then);
        } else {
            then.run();
        }
    }

    private void drawExploit(Player p, Runnable then) {
        if (exploitDeck.isEmpty() && !exploitDiscard.isEmpty()) {
            exploitDeck.addAll(exploitDiscard);
            exploitDiscard.clear();
            Collections.shuffle(exploitDeck, rng);
        }
        if (exploitDeck.isEmpty()) {
            then.run();
            return;
        }
        ExploitCard card = exploitDeck.remove(exploitDeck.size() - 1);
        emit("EXPLOIT_DRAWN", null, "player", p.id);
        emit("EXPLOIT_RECEIVED", Collections.singleton(p.id), "exploit", card);
        if (p.exploit == null) {
            p.exploit = card;
            then.run();
            return;
        }
        pendingPlayer = p.id;
        pendingExploit = card;
        resume = then;
        phase = Phase.CHOOSE_EXPLOIT;
    }

    private void lose(int pid, String reason) {
        phase = Phase.GAME_OVER;
        transfer = null;
        pendingPlayer = -1;
        pendingExploit = null;
        resume = null;
        loser = pid;
        lossReason = reason;
        emit("GAME_OVER", null, "loser", pid, "reason", reason);
    }

    // ---- 익스플로잇 ----

    /** 검증만 하고 실제 효과는 돌려준 Runnable에서 적용 (검증 실패 시 카드 소모 없음). */
    private Runnable prepareExploit(Player me, Exploit kind, int target, int cardId) {
        switch (kind) {
            case FORCE_QUIT:
                // 카드를 내지 않고 내 턴을 즉시 종료, 원하는 상대에게 턴을 넘김
                checkOther(me.id, target);
                return () -> startTurn(target);
            case CAPTCHA:
                // 이번에 내는 카드는 받는 사람이 넘기기 불가
                return () -> captchaArmed = true;
            case FIREWALL:
                return () -> {
                    me.firewallUntil = turn + rules.firewallTurns;
                    emit("FIREWALL_INSTALLED", null, "player", me.id);
                };
            case HOTFIX: {
                // 내 격리소 카드 1장을 다른 사람 격리소로
                Card card = find(me.quarantine, cardId);
                checkOther(me.id, target);
                return () -> {
                    me.quarantine.remove(card);
                    emit("HOTFIX_MOVED", null, "sender", me.id, "receiver", target, "card", card);
                    quarantine(target, card, () -> phase = Phase.PLAY);
                };
            }
            case SYSTEM_RESTORE:
                // 내 격리소 카드 1장을 랜덤으로 손패로 회수
                if (me.quarantine.isEmpty()) {
                    throw new IllegalActionException("격리소가 비어 있습니다");
                }
                return () -> {
                    Card card = me.quarantine.remove(rng.nextInt(me.quarantine.size()));
                    me.hand.add(card);
                    emit("SYSTEM_RESTORED", null, "player", me.id, "card", card);
                };
            case P2P_SHARE:
                // 모든 손패를 모아 섞은 뒤 각자 원래 매수만큼 재분배
                return () -> {
                    List<Card> pool = new ArrayList<>();
                    for (Player p : players) pool.addAll(p.hand);
                    Collections.shuffle(pool, rng);
                    int at = 0;
                    for (Player p : players) {
                        int n = p.hand.size();
                        p.hand.clear();
                        p.hand.addAll(pool.subList(at, at + n));
                        at += n;
                    }
                    emit("P2P_SHARED", null, "player", me.id);
                };
            default:
                throw new IllegalActionException("구현되지 않은 익스플로잇: " + kind);
        }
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
