package com.viruspoker.model;

import java.util.List;

/**
 * 한 플레이어 시점의 게임 상태. 서버 game.py의 view(pid)와 같은 구조이며,
 * 그 플레이어가 봐도 되는 정보만 담는다 (남의 손패 내용, 안 본 카드의 정체는 없음).
 */
public final class GameView {
    public final int you;
    public final Phase phase;
    public final int turn;
    /** 지금 턴을 가진 플레이어. */
    public final int active;
    public final List<Card> hand;
    public final List<PlayerView> players;
    /** 전달 중인 카드. 없으면 null. */
    public final TransferView transfer;
    /** 내가 받은 카드를 우회할 수 있는 대상. */
    public final List<Integer> passTargets;
    public final Integer loser;
    public final String lossReason;

    public GameView(int you, Phase phase, int turn, int active, List<Card> hand, List<PlayerView> players,
                    TransferView transfer, List<Integer> passTargets, Integer loser, String lossReason) {
        this.you = you;
        this.phase = phase;
        this.turn = turn;
        this.active = active;
        this.hand = hand;
        this.players = players;
        this.transfer = transfer;
        this.passTargets = passTargets;
        this.loser = loser;
        this.lossReason = lossReason;
    }

    public PlayerView player(int id) {
        return players.get(id);
    }

    public PlayerView me() {
        return players.get(you);
    }

    public boolean canPlay() {
        return phase == Phase.PLAY && active == you;
    }

    public boolean canRespond() {
        return phase == Phase.RESPOND && transfer != null && transfer.receiver == you;
    }

    /** 받은 카드를 우회하려고 몰래 확인한 상태 — 이제 넘길 상대와 주장을 정해야 한다. */
    public boolean hasPeeked() {
        return canRespond() && transfer.card != null;
    }

    /** 지금 행동해야 하는 플레이어. 없으면 -1. */
    public int actor() {
        if (phase == Phase.PLAY) return active;
        if (phase == Phase.RESPOND && transfer != null) return transfer.receiver;
        return -1;
    }

    public static final class PlayerView {
        public final int id;
        public final int handCount;
        public final List<Card> quarantine;

        public PlayerView(int id, int handCount, List<Card> quarantine) {
            this.id = id;
            this.handCount = handCount;
            this.quarantine = quarantine;
        }

        public int countOf(Virus virus) {
            int n = 0;
            for (Card c : quarantine) {
                if (c.virus == virus) n++;
            }
            return n;
        }

        public int distinctKinds() {
            int n = 0;
            for (Virus v : Virus.values()) {
                if (countOf(v) > 0) n++;
            }
            return n;
        }
    }

    public static final class TransferView {
        /** 마지막으로 주장한 사람. */
        public final int sender;
        public final int receiver;
        public final Virus claim;
        public final boolean canPass;
        public final List<Integer> seenBy;
        /** 내가 이 카드를 봤을 때만 채워진다. */
        public final Card card;

        public TransferView(int sender, int receiver, Virus claim, boolean canPass, List<Integer> seenBy, Card card) {
            this.sender = sender;
            this.receiver = receiver;
            this.claim = claim;
            this.canPass = canPass;
            this.seenBy = seenBy;
            this.card = card;
        }
    }
}
