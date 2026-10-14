package com.viruspoker.model;

import java.util.Map;
import java.util.Set;

/**
 * 게임 중 일어난 일 1건 (연출·로그용). kind와 data 키는 서버 game.py의 Event와 같다.
 * 예: CARD_GIVEN {sender, receiver, claim, can_pass}
 */
public final class GameEvent {
    public final String kind;
    public final Map<String, Object> data;
    /** null이면 전원 공개. */
    public final Set<Integer> visibleTo;

    public GameEvent(String kind, Map<String, Object> data, Set<Integer> visibleTo) {
        this.kind = kind;
        this.data = data;
        this.visibleTo = visibleTo;
    }

    public boolean visible(int pid) {
        return visibleTo == null || visibleTo.contains(pid);
    }

    public int i(String key) {
        return (Integer) data.get(key);
    }

    public boolean b(String key) {
        return (Boolean) data.get(key);
    }

    public String s(String key) {
        return (String) data.get(key);
    }

    public Virus virus(String key) {
        return (Virus) data.get(key);
    }

    public Card card(String key) {
        return (Card) data.get(key);
    }

    @Override
    public String toString() {
        return kind + data;
    }
}
