package com.viruspoker.model;

/** 서버 game.py의 Phase와 같은 값. */
public enum Phase {
    PLAY,            // 턴 플레이어가 카드를 내거나 익스플로잇 사용
    RESPOND,         // 카드를 받은 사람이 진짜/가짜/넘기기 중 선택
    CHOOSE_EXPLOIT,  // 익스플로잇 보유 한도 초과 — 남길 1장 선택
    GAME_OVER
}
