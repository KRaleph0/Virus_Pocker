package com.viruspoker.model;

/** 클라이언트가 서버로 보내는 행동 의도. 판정은 서버가 한다. */
public final class Action {
    public enum Type {
        PLAY,     // 손패 1장을 주장과 함께 상대에게 줌
        DECLARE,  // "진짜"(saysTrue) / "가짜"(!saysTrue) 선언
        PEEK,     // 넘기기 1단계: 받은 카드를 몰래 확인 (이후 진짜/가짜 선언 불가, 반드시 넘겨야 함)
        PASS,     // 넘기기 2단계: 새 주장을 붙여 다른 사람에게 넘김
        USE_EXPLOIT,     // 내 익스플로잇 사용 (종류에 따라 target / cardId(내 격리소 카드))
        CHOOSE_EXPLOIT,  // 보유 한도 초과 시 남길 익스플로잇 (cardId = 익스플로잇 id)
        SURRENDER        // 항복 — 차례와 무관하게 즉시 패배로 게임 종료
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

    /** target·cardId가 필요 없는 종류는 -1. */
    public static Action useExploit(int target, int quarantineCardId) {
        return new Action(Type.USE_EXPLOIT, quarantineCardId, target, null, false);
    }

    public static Action chooseExploit(int keepId) {
        return new Action(Type.CHOOSE_EXPLOIT, keepId, -1, null, false);
    }

    public static Action surrender() {
        return new Action(Type.SURRENDER, -1, -1, null, false);
    }

    @Override
    public String toString() {
        return type + "(card=" + cardId + ", target=" + target + ", claim=" + claim + ", saysTrue=" + saysTrue + ")";
    }
}
