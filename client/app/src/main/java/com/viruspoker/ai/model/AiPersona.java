package com.viruspoker.ai.model;

/**
 * AI 참가자의 플레이스타일 페르소나 (서버 {@code AiPersona} 대응).
 */
public enum AiPersona {
    BALANCED("balanced", "정석파", "데이터 기반 정석 판단"),
    BLUFFER("bluffer", "승부사", "과감한 블러핑과 심리전"),
    DETECTIVE("detective", "탐정", "상대 모순 추적·의심 특화"),
    TRICKSTER("trickster", "교란꾼", "넘기기·연막으로 판 흔들기");

    public final String wire;
    public final String label;
    public final String summary;

    AiPersona(String wire, String label, String summary) {
        this.wire = wire;
        this.label = label;
        this.summary = summary;
    }

    /** 서버 전송 문자열로부터 {@link AiPersona}를 찾는다. 알 수 없으면 {@link #BALANCED}를 반환한다. */
    public static AiPersona fromWire(String wire) {
        if (wire == null) return BALANCED;
        String normalized = wire.trim().toLowerCase();
        for (AiPersona p : values()) {
            if (p.wire.equals(normalized)) {
                return p;
            }
        }
        return BALANCED;
    }

    /** 다음 페르소나로 순환한다 (정석파 → 승부사 → 탐정 → 교란꾼 → 정석파). */
    public AiPersona next() {
        AiPersona[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}
