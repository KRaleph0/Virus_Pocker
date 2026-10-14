package com.viruspoker.model;

/** 기본 카드 1장. id는 서버가 부여하며 판 안에서 고유하다. */
public final class Card {
    public final int id;
    public final Virus virus;

    public Card(int id, Virus virus) {
        this.id = id;
        this.virus = virus;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Card && ((Card) o).id == id;
    }

    @Override
    public int hashCode() {
        return id;
    }

    @Override
    public String toString() {
        return virus + "#" + id;
    }
}
