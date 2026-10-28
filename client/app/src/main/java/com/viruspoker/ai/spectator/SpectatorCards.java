package com.viruspoker.ai.spectator;

import com.viruspoker.model.Card;
import com.viruspoker.model.Virus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 이미 공개 범위가 적용된 카드 목록을 표시 순서대로 묶는다. */
public final class SpectatorCards {
    private SpectatorCards() { }

    public static Map<Virus, List<Card>> grouped(List<Card> cards) {
        Map<Virus, List<Card>> result = new LinkedHashMap<>();
        for (Virus virus : Virus.values()) {
            for (Card card : cards) {
                if (card.virus == virus) result.computeIfAbsent(virus, key -> new ArrayList<>()).add(card);
            }
        }
        return result;
    }
}
