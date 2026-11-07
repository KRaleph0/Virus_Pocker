package com.viruspoker.model;

import java.util.Collections;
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
    /** 내가 받은 카드를 넘길 수 있는 대상. */
    public final List<Integer> passTargets;
    public final Integer loser;
    public final String lossReason;
    /** 익스플로잇 관련 상태. 익스플로잇을 끈 판이면 ExploitState.NONE. */
    public final ExploitState exploits;
    /** 관전 투영은 같은 화면 모델을 쓰되 어떤 게임 조작도 허용하지 않는다. */
    public final boolean readOnly;

    public GameView(int you, Phase phase, int turn, int active, List<Card> hand, List<PlayerView> players,
                    TransferView transfer, List<Integer> passTargets, Integer loser, String lossReason) {
        this(you, phase, turn, active, hand, players, transfer, passTargets, loser, lossReason, ExploitState.NONE);
    }

    public GameView(int you, Phase phase, int turn, int active, List<Card> hand, List<PlayerView> players,
                    TransferView transfer, List<Integer> passTargets, Integer loser, String lossReason,
                    ExploitState exploits) {
        this(you, phase, turn, active, hand, players, transfer, passTargets, loser, lossReason, exploits, false);
    }

    public GameView(int you, Phase phase, int turn, int active, List<Card> hand, List<PlayerView> players,
                    TransferView transfer, List<Integer> passTargets, Integer loser, String lossReason,
                    ExploitState exploits, boolean readOnly) {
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
        this.exploits = exploits;
        this.readOnly = readOnly;
    }

    public PlayerView player(int id) {
        return players.get(id);
    }

    public PlayerView me() {
        return players.get(you);
    }

    public boolean canPlay() {
        return !readOnly && phase == Phase.PLAY && active == you;
    }

    public boolean canRespond() {
        return !readOnly && phase == Phase.RESPOND && transfer != null && transfer.receiver == you;
    }

    /** 받은 카드를 넘기려고 몰래 확인한 상태 — 이제 넘길 상대와 주장을 정해야 한다. */
    public boolean hasPeeked() {
        return canRespond() && transfer.card != null;
    }

    /** 지금 내 익스플로잇을 쓸 수 있는지 (자기 턴, 1턴 1장). */
    public boolean canUseExploit() {
        return canPlay() && exploits.mine != null && !exploits.used;
    }

    /** 익스플로잇 2장 중 남길 1장을 내가 골라야 하는 상태. */
    public boolean mustChooseExploit() {
        return !readOnly && phase == Phase.CHOOSE_EXPLOIT && exploits.pending != null;
    }

    /** 지금 행동해야 하는 플레이어. 없으면 -1 (익스플로잇 고르기는 고르는 사람만 알 수 있어 남에게는 -1). */
    public int actor() {
        if (phase == Phase.PLAY) return active;
        if (mustChooseExploit()) return you;
        if (phase == Phase.RESPOND && transfer != null) return transfer.receiver;
        return -1;
    }

    public static final class PlayerView {
        public final int id;
        public final int handCount;
        public final List<Card> quarantine;
        /** 익스플로잇을 1장 들고 있는지 (종류는 본인만 안다). */
        public final boolean hasExploit;
        /** 방화벽 설치됨. */
        public final boolean firewall;
        /** 방화벽이 앞으로 지켜 주는 턴 수. 모르면(남은 턴을 안 보내는 서버·관전 화면) -1. */
        public final int firewallTurns;

        public PlayerView(int id, int handCount, List<Card> quarantine) {
            this(id, handCount, quarantine, false, false);
        }

        public PlayerView(int id, int handCount, List<Card> quarantine, boolean hasExploit, boolean firewall) {
            this(id, handCount, quarantine, hasExploit, firewall, firewall ? -1 : 0);
        }

        public PlayerView(int id, int handCount, List<Card> quarantine, boolean hasExploit, boolean firewall,
                          int firewallTurns) {
            this.id = id;
            this.handCount = handCount;
            this.quarantine = quarantine;
            this.hasExploit = hasExploit;
            this.firewall = firewall;
            this.firewallTurns = firewallTurns;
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

    /** 익스플로잇 상태 (서버 view의 exploit / exploit_used / captcha_armed / exploit_kinds / banned_exploits / pending_exploit). */
    public static final class ExploitState {
        public static final ExploitState NONE = new ExploitState(null, false, false,
                Collections.emptyList(), Collections.emptyList(), null);

        /** 내 익스플로잇. 없으면 null. */
        public final ExploitCard mine;
        /** 이번 턴에 이미 씀. */
        public final boolean used;
        /** 턴 플레이어가 캡차를 써서 이번에 내는 카드는 넘기기 불가. */
        public final boolean captchaArmed;
        /** 이번 판에 쓰는 종류 (비면 익스플로잇을 끈 판). */
        public final List<Exploit> kinds;
        /** 로테이션으로 빠진 종류. */
        public final List<Exploit> banned;
        /** 보유 한도 초과로 고를 때 [기존, 새것]. 아니면 null. */
        public final List<ExploitCard> pending;

        public ExploitState(ExploitCard mine, boolean used, boolean captchaArmed, List<Exploit> kinds,
                            List<Exploit> banned, List<ExploitCard> pending) {
            this.mine = mine;
            this.used = used;
            this.captchaArmed = captchaArmed;
            this.kinds = kinds;
            this.banned = banned;
            this.pending = pending;
        }

        public boolean enabled() {
            return !kinds.isEmpty();
        }
    }
}
