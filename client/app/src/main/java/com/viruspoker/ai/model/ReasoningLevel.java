package com.viruspoker.ai.model;

/**
 * AI 참가자의 추론 수준 (서버 {@code ReasoningLevel} 대응).
 */
public enum ReasoningLevel {
    LOW("low", "낮음"),
    MEDIUM("medium", "중간"),
    HIGH("high", "높음"),
    DEFAULT("default", "기본");

    public final String wire;
    public final String label;

    ReasoningLevel(String wire, String label) {
        this.wire = wire;
        this.label = label;
    }

    /** 서버 전송 문자열로부터 {@link ReasoningLevel}을 찾는다. 알 수 없으면 {@link #MEDIUM}을 반환한다. */
    public static ReasoningLevel fromWire(String wire) {
        if (wire == null) return MEDIUM;
        String normalized = wire.trim().toLowerCase();
        for (ReasoningLevel level : values()) {
            if (level.wire.equals(normalized)) {
                return level;
            }
        }
        return MEDIUM;
    }

    /** 사용자가 선택 가능한 3단계(낮음/중간/높음) 목록을 반환한다. */
    public static ReasoningLevel[] selectableValues() {
        return new ReasoningLevel[]{LOW, MEDIUM, HIGH};
    }

    /** 다음 추론 단계(낮음 → 중간 → 높음 → 낮음)로 순환한다. */
    public ReasoningLevel nextSelectable() {
        switch (this) {
            case LOW: return MEDIUM;
            case MEDIUM: return HIGH;
            case HIGH:
            default: return LOW;
        }
    }
}
