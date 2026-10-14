package com.viruspoker.model;

/** 서버 game.py의 Phase와 같은 값. */
public enum Phase {
    PLAY,            // 턴 플레이어가 카드를 냄
    RESPOND,         // 카드를 받은 사람이 신뢰/의심/우회 중 선택
    CHOOSE_EXPLOIT,  // 익스플로잇 보유 한도 초과 — 남길 1장 선택 (클라이언트 미구현)
    GAME_OVER
}
