package com.viruspoker.model;

/** 클라이언트가 서버로 보내는 행동 의도. 판정은 서버가 한다. */
public final class Action {
    public enum Type {
        PLAY,     // 손패 1장을 주장과 함께 상대에게 줌
        DECLARE,  // 신뢰(saysTrue) / 의심(!saysTrue)
        PEEK,     // 우회 1단계: 받은 카드를 몰래 확인 (이후 신뢰/의심 불가, 반드시 넘겨야 함)
        PASS      // 우회 2단계: 새 주장을 붙여 다른 사람에게 넘김
    }

    public final Type type;
    public final int cardId;
    public final int target;
    public final Virus claim;
    public final boolean saysTrue;

    private Action(Type type, int cardId, int target, Virus claim, boolean saysTrue) {
        this.type = type;
        this.cardId = cardId;
        this.target = target;
        this.claim = claim;
        this.saysTrue = saysTrue;
    }

    public static Action play(int cardId, int target, Virus claim) {
        return new Action(Type.PLAY, cardId, target, claim, false);
    }

    public static Action declare(boolean saysTrue) {
        return new Action(Type.DECLARE, -1, -1, null, saysTrue);
    }

    public static Action peek() {
        return new Action(Type.PEEK, -1, -1, null, false);
    }

    public static Action pass(int target, Virus claim) {
        return new Action(Type.PASS, -1, target, claim, false);
    }

    @Override
    public String toString() {
        return type + "(card=" + cardId + ", target=" + target + ", claim=" + claim + ", saysTrue=" + saysTrue + ")";
    }
}
