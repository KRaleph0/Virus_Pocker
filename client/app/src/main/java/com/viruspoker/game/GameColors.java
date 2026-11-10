package com.viruspoker.game;

/** 차례·대상 표시에 쓰는 강조색 (자리 테두리, 내 차례 표시, 상태 줄). */
final class GameColors {
    /** 차례인 사람. */
    static final int TURN = 0xFFFFD54F;
    /** 카드를 받아 응답할 차례. */
    static final int HOLDING = 0xFFFF9800;
    /** 지금 고를 수 있는 대상 — 어두운 테이블과 금색 차례 표시 사이에서도 튀는 형광 연두. */
    static final int TARGET = 0xFFC6FF00;

    private GameColors() {
    }
}
