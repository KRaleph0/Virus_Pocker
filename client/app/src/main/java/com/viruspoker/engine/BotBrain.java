package com.viruspoker.engine;

import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.ExploitCard;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 로컬 테스트용 단순 봇. 자기 시점의 GameView만 보고 결정한다 (남의 손패를 훔쳐보지 않음).
 */
public final class BotBrain {
    private BotBrain() {
    }

    public static Action decide(GameView v, Random rng) {
        if (v.mustChooseExploit()) {
            List<ExploitCard> options = v.exploits.pending;
            return Action.chooseExploit(options.get(rng.nextInt(options.size())).id);
        }
        if (v.phase == Phase.PLAY) {
            Action ex = exploit(v, rng);
            return ex != null ? ex : play(v, rng);
        }
        if (v.hasPeeked()) return pass(v, rng);
        return respond(v, rng);
    }

    private static Action play(GameView v, Random rng) {
        Card card = v.hand.get(rng.nextInt(v.hand.size()));
        List<Integer> others = new ArrayList<>();
        for (GameView.PlayerView p : v.players) {
            if (p.id != v.you) others.add(p.id);
        }
        int target = others.get(rng.nextInt(others.size()));
        return Action.play(card.id, target, maybeLie(card.virus, rng));
    }

    /** 쓸 만할 때만 익스플로잇 사용, 아니면 null (서버 bot.py의 _exploit과 같은 기준). */
    private static Action exploit(GameView v, Random rng) {
        if (!v.canUseExploit()) return null;
        GameView.PlayerView me = v.me();
        List<Integer> others = new ArrayList<>();
        for (GameView.PlayerView p : v.players) {
            if (p.id != v.you) others.add(p.id);
        }
        Virus most = null;
        for (Virus virus : Virus.values()) {
            if (me.countOf(virus) > 0 && (most == null || me.countOf(virus) > me.countOf(most))) most = virus;
        }
        boolean danger = most != null
                && (me.countOf(most) >= 3 || me.distinctKinds() >= Virus.values().length - 1);
        switch (v.exploits.mine.kind) {
            case FIREWALL:
                return Action.useExploit(-1, -1);
            case CAPTCHA:
                return rng.nextBoolean() ? Action.useExploit(-1, -1) : null;
            case FORCE_QUIT:
                return v.hand.size() <= 3 ? Action.useExploit(others.get(rng.nextInt(others.size())), -1) : null;
            case SYSTEM_RESTORE:
                return danger ? Action.useExploit(-1, -1) : null;
            case HOTFIX: {
                if (most == null || !(danger || rng.nextDouble() < 0.3)) return null;
                // 가장 많이 쌓인 종류 1장을, 그 종류가 가장 많이 쌓인 상대에게 (패배를 노린다)
                int cardId = -1;
                for (Card c : me.quarantine) {
                    if (c.virus == most) {
                        cardId = c.id;
                        break;
                    }
                }
                int target = others.get(rng.nextInt(others.size()));
                for (int id : others) {
                    if (v.player(id).countOf(most) > v.player(target).countOf(most)) target = id;
                }
                return Action.useExploit(target, cardId);
            }
            case P2P_SHARE:
                return rng.nextDouble() < 0.3 ? Action.useExploit(-1, -1) : null;
            default:
                return null;
        }
    }

    private static Action respond(GameView v, Random rng) {
        Virus claim = v.transfer.claim;
        // 내 손패와 공개된 격리소에서 확인되는 장수 — 다 보이면 주장은 거짓일 수밖에 없다
        int known = 0;
        for (Card c : v.hand) {
            if (c.virus == claim) known++;
        }
        for (GameView.PlayerView p : v.players) {
            known += p.countOf(claim);
        }
        int unseen = LocalGame.COPIES_PER_VIRUS - known;
        if (unseen <= 0) return Action.declare(false);
        if (v.transfer.canPass && !v.passTargets.isEmpty() && rng.nextDouble() < 0.3) {
            return Action.peek();
        }
        double pTrue = unseen <= 2 ? 0.3 : 0.5;
        return Action.declare(rng.nextDouble() < pTrue);
    }

    private static Action pass(GameView v, Random rng) {
        int target = v.passTargets.get(rng.nextInt(v.passTargets.size()));
        return Action.pass(target, maybeLie(v.transfer.card.virus, rng));
    }

    private static Virus maybeLie(Virus truth, Random rng) {
        if (rng.nextBoolean()) return truth;
        Virus[] all = Virus.values();
        return all[rng.nextInt(all.length)];
    }
}
