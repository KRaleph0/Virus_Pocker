package com.viruspoker.ai.model;

import com.viruspoker.model.Card;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * 관전자에게 전달되는 {@code spectator_state} 메시지 해석 모델.
 *
 * <p>사람 플레이어가 0명인 AI 전용 판에서 방장이 전체 공개를 켠 경우({@code reveal == true})에만
 * 각 좌석의 손패 앞면({@link PlayerSpectatorView#hand}), 전달 중인 카드의 실제 정체와
 * 진실/블러핑 판정 배지({@link TransferSpectatorView#verdictBadge}, {@link TransferSpectatorView#verdictLabel}),
 * AI 속마음({@link #aiReasons})이 채워진다.</p>
 */
public final class SpectatorStateView {
    public final int seq;
    public final boolean reveal;
    public final Phase phase;
    public final int turn;
    public final int active;
    public final List<AiSeatInfo> aiSeats;
    public final List<String> seatNicknames;
    public final List<PlayerSpectatorView> players;
    public final TransferSpectatorView transfer;
    public final Map<Integer, String> aiReasons;
    public final Integer loser;
    public final String lossReason;

    public SpectatorStateView(
            int seq,
            boolean reveal,
            Phase phase,
            int turn,
            int active,
            List<AiSeatInfo> aiSeats,
            List<String> seatNicknames,
            List<PlayerSpectatorView> players,
            TransferSpectatorView transfer,
            Map<Integer, String> aiReasons,
            Integer loser,
            String lossReason
    ) {
        this.seq = seq;
        this.reveal = reveal;
        this.phase = phase != null ? phase : Phase.PLAY;
        this.turn = turn;
        this.active = active;
        this.aiSeats = Collections.unmodifiableList(new ArrayList<>(aiSeats));
        this.seatNicknames = Collections.unmodifiableList(new ArrayList<>(seatNicknames));
        List<PlayerSpectatorView> visiblePlayers = new ArrayList<>();
        for (PlayerSpectatorView p : players) visiblePlayers.add(new PlayerSpectatorView(p.id, p.handCount,
                p.quarantine, reveal ? p.hand : Collections.emptyList(), p.hasExploit, p.firewall, p.firewallTurns));
        this.players = Collections.unmodifiableList(visiblePlayers);
        this.transfer = transfer == null || reveal ? transfer : new TransferSpectatorView(transfer.sender,
                transfer.receiver, transfer.claim, transfer.canPass, transfer.seenBy, null, null, null, null);
        this.aiReasons = Collections.unmodifiableMap(reveal ? new LinkedHashMap<>(aiReasons) : new LinkedHashMap<>());
        this.loser = loser;
        this.lossReason = lossReason;
    }

    /** 특정 좌석의 최근 AI 판단 근거(속마음)를 반환한다. 비공개거나 없으면 null. */
    public String reasonForSeat(int seatIndex) {
        return aiReasons.get(seatIndex);
    }

    public static SpectatorStateView fromMap(Map<String, Object> msgMap) {
        int seq = AiJson.intVal(msgMap, "seq", 0);
        boolean reveal = AiJson.bool(msgMap, "reveal", false);

        List<AiSeatInfo> aiSeats = new ArrayList<>();
        List<String> seatNicknames = new ArrayList<>();
        List<Map<String, Object>> seatsList = AiJson.objList(msgMap, "seats");
        for (int i = 0; i < seatsList.size(); i++) {
            Map<String, Object> sMap = seatsList.get(i);
            seatNicknames.add(AiJson.str(sMap, "nickname", "Player " + (i + 1)));
            Map<String, Object> aiMap = AiJson.obj(sMap, "ai");
            aiSeats.add(aiMap != null ? AiSeatInfo.fromMap(aiMap, i) : null);
        }

        Map<String, Object> viewMap = AiJson.obj(msgMap, "view");
        if (viewMap == null) {
            viewMap = msgMap;
        }

        Phase phase = parsePhase(AiJson.str(viewMap, "phase", "PLAY"));
        int turn = AiJson.intVal(viewMap, "turn", 1);
        int active = AiJson.intVal(viewMap, "active", 0);

        List<PlayerSpectatorView> players = new ArrayList<>();
        for (Map<String, Object> pMap : AiJson.objList(viewMap, "players")) {
            players.add(PlayerSpectatorView.fromMap(pMap));
        }

        TransferSpectatorView transfer = TransferSpectatorView.fromMap(AiJson.obj(viewMap, "transfer"));

        Map<Integer, String> reasons = new LinkedHashMap<>();
        Map<String, Object> reasonsRaw = AiJson.obj(msgMap, "ai_reasons");
        if (reasonsRaw == null) {
            reasonsRaw = AiJson.obj(viewMap, "ai_reasons");
        }
        if (reasonsRaw != null) {
            for (Map.Entry<String, Object> e : reasonsRaw.entrySet()) {
                if (e.getValue() == null) continue;
                try {
                    int seatIdx = Integer.parseInt(e.getKey().trim());
                    String text = String.valueOf(e.getValue()).trim();
                    if (!text.isEmpty()) {
                        reasons.put(seatIdx, text);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        Integer loser = AiJson.nullableInt(viewMap, "loser");
        String lossReason = AiJson.nullableStr(viewMap, "loss_reason");

        return new SpectatorStateView(
                seq, reveal, phase, turn, active,
                aiSeats, seatNicknames, players, transfer, reasons, loser, lossReason
        );
    }

    public static SpectatorStateView fromJson(String json) {
        return fromMap(AiJson.parseObject(json));
    }

    private static Phase parsePhase(String raw) {
        if (raw == null) return Phase.PLAY;
        try {
            return Phase.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return Phase.PLAY;
        }
    }

    private static Card parseCard(Map<String, Object> map) {
        if (map == null) return null;
        int id = AiJson.intVal(map, "id", -1);
        String virusRaw = AiJson.str(map, "virus", "");
        if (virusRaw.isEmpty()) return null;
        try {
            Virus v = Virus.valueOf(virusRaw.trim().toUpperCase(Locale.ROOT));
            return new Card(id, v);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static List<Card> parseCardList(Map<String, Object> parent, String key) {
        List<Map<String, Object>> raw = AiJson.objList(parent, key);
        if (raw.isEmpty()) return Collections.emptyList();
        List<Card> out = new ArrayList<>(raw.size());
        for (Map<String, Object> cMap : raw) {
            Card c = parseCard(cMap);
            if (c != null) out.add(c);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * 관전자 뷰의 개별 플레이어 상태.
     */
    public static final class PlayerSpectatorView {
        public final int id;
        public final int handCount;
        public final List<Card> quarantine;
        /** 전체 공개 관전({@code reveal == true})일 때만 앞면 카드 목록이 채워지고, 일반 관전에서는 빈 리스트. */
        public final List<Card> hand;
        public final boolean hasExploit;
        public final boolean firewall;
        /** 방화벽이 앞으로 지켜 주는 턴 수. 서버가 안 보내면 -1. */
        public final int firewallTurns;

        public PlayerSpectatorView(int id, int handCount, List<Card> quarantine, List<Card> hand) {
            this(id, handCount, quarantine, hand, false, false);
        }

        public PlayerSpectatorView(int id, int handCount, List<Card> quarantine, List<Card> hand,
                boolean hasExploit, boolean firewall) {
            this(id, handCount, quarantine, hand, hasExploit, firewall, firewall ? -1 : 0);
        }

        public PlayerSpectatorView(int id, int handCount, List<Card> quarantine, List<Card> hand,
                boolean hasExploit, boolean firewall, int firewallTurns) {
            this.id = id;
            this.handCount = handCount;
            this.quarantine = quarantine != null ? Collections.unmodifiableList(new ArrayList<>(quarantine)) : Collections.emptyList();
            this.hand = hand != null ? Collections.unmodifiableList(new ArrayList<>(hand)) : Collections.emptyList();
            this.hasExploit = hasExploit;
            this.firewall = firewall;
            this.firewallTurns = firewallTurns;
        }

        public static PlayerSpectatorView fromMap(Map<String, Object> map) {
            int id = AiJson.intVal(map, "id", 0);
            int handCount = AiJson.intVal(map, "hand_count", 0);
            List<Card> quarantine = parseCardList(map, "quarantine");
            List<Card> hand = parseCardList(map, "hand");
            boolean firewall = AiJson.bool(map, "firewall", false);
            return new PlayerSpectatorView(id, handCount, quarantine, hand,
                    AiJson.bool(map, "has_exploit", false), firewall,
                    firewall ? AiJson.intVal(map, "firewall_turns", -1) : 0);
        }
    }

    /**
     * 관전자 뷰의 전달 중 카드 상태 (전체 공개 시 실제 카드와 진실/블러핑 판정 배지 포함).
     */
    public static final class TransferSpectatorView {
        public final int sender;
        public final int receiver;
        public final Virus claim;
        public final boolean canPass;
        public final List<Integer> seenBy;
        public final Card card;
        public final Boolean isBluff;
        public final String verdictBadge;
        public final String verdictLabel;

        public TransferSpectatorView(
                int sender,
                int receiver,
                Virus claim,
                boolean canPass,
                List<Integer> seenBy,
                Card card,
                Boolean isBluff,
                String verdictBadge,
                String verdictLabel
        ) {
            this.sender = sender;
            this.receiver = receiver;
            this.claim = claim;
            this.canPass = canPass;
            this.seenBy = seenBy != null ? Collections.unmodifiableList(new ArrayList<>(seenBy)) : Collections.emptyList();
            this.card = card;
            this.isBluff = isBluff;
            this.verdictBadge = verdictBadge;
            this.verdictLabel = verdictLabel;
        }

        /** 전체 공개 관전 화면에 표시할 판정 배지 문자열(예: {@code "🟢 진실"} 또는 {@code "🔴 블러핑!"})을 반환한다. */
        public String formattedVerdictBadge() {
            if (isBluff == null && verdictBadge == null) return null;
            boolean bluff = Boolean.TRUE.equals(isBluff) || "BLUFF".equalsIgnoreCase(verdictBadge);
            String label = (verdictLabel != null && !verdictLabel.isEmpty())
                    ? verdictLabel
                    : (bluff ? "블러핑!" : "진실");
            return (bluff ? "🔴 " : "🟢 ") + label;
        }

        public static TransferSpectatorView fromMap(Map<String, Object> map) {
            if (map == null) return null;
            int sender = AiJson.intVal(map, "sender", 0);
            int receiver = AiJson.intVal(map, "receiver", 0);
            Virus claim = null;
            String claimStr = AiJson.str(map, "claim", "");
            if (!claimStr.isEmpty()) {
                try {
                    claim = Virus.valueOf(claimStr.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                }
            }
            boolean canPass = AiJson.bool(map, "can_pass", false);
            List<Integer> seenBy = new ArrayList<>();
            for (Object item : AiJson.arr(map, "seen_by")) {
                if (item instanceof Number) {
                    seenBy.add(((Number) item).intValue());
                }
            }
            Card card = parseCard(AiJson.obj(map, "card"));
            Boolean isBluff = map.get("is_bluff") instanceof Boolean ? (Boolean) map.get("is_bluff") : null;
            String verdictBadge = AiJson.nullableStr(map, "verdict_badge");
            String verdictLabel = AiJson.nullableStr(map, "verdict_label");

            return new TransferSpectatorView(
                    sender, receiver, claim, canPass, seenBy, card, isBluff, verdictBadge, verdictLabel
            );
        }
    }
}
