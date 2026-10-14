package com.viruspoker.game;

import com.viruspoker.model.GameEvent;

import java.util.function.IntFunction;

/** 게임 이벤트를 로그 한 줄로 바꾼다. 로그에 남길 필요 없는 이벤트는 null. */
public final class EventText {
    private EventText() {
    }

    public static String describe(GameEvent e, IntFunction<String> name) {
        switch (e.kind) {
            case "TURN_STARTED":
                return "▶ " + name.apply(e.i("player")) + " 차례";
            case "CARD_GIVEN":
                return name.apply(e.i("sender")) + " → " + name.apply(e.i("receiver"))
                        + " : \"" + e.virus("claim").displayName + "\"";
            case "CARD_PEEKED":
                return "몰래 확인 : " + e.card("card").virus.displayName;
            case "CARD_PASSED":
                return name.apply(e.i("sender")) + " 우회 → " + name.apply(e.i("receiver"))
                        + " : \"" + e.virus("claim").displayName + "\"";
            case "CARD_REVEALED":
                return name.apply(e.i("player")) + (e.b("says_true") ? " 신뢰" : " 의심")
                        + " → 실제 " + e.card("card").virus.displayName
                        + (e.b("correct") ? " (적중)" : " (빗나감)");
            case "CARD_QUARANTINED":
                return name.apply(e.i("player")) + " 격리소 +" + e.card("card").virus.displayName;
            case "AUTO_PLAYED":
                return name.apply(e.i("player")) + ("TIMEOUT".equals(e.s("reason"))
                        ? " 시간 초과 — AI가 대신 둠" : " 연결 끊김 — AI가 대신 둠");
            case "GAME_OVER":
                return name.apply(e.i("loser")) + " 패배 — " + lossReason(e.s("reason"));
            default:
                return null;
        }
    }

    public static String lossReason(String reason) {
        if (reason == null) return "";
        switch (reason) {
            case "SAME_VIRUS": return "같은 바이러스 4장";
            case "HIGHLANDER": return "하이랜더 (8종 수집)";
            case "NO_CARDS": return "낼 카드 없음";
            default: return reason;
        }
    }
}
