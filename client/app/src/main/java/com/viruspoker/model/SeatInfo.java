package com.viruspoker.model;

/** 온라인 게임의 좌석 정보 (game_state.seats[i]). 좌석 번호 = GameView의 플레이어 번호. */
public final class SeatInfo {
    public final String id;
    public final String nickname;
    /** 사람이 접속해 직접 조작 중. */
    public final boolean connected;
    /** 방을 나가 판 끝까지 AI가 맡는 자리. */
    public final boolean bot;

    public SeatInfo(String id, String nickname, boolean connected, boolean bot) {
        this.id = id;
        this.nickname = nickname;
        this.connected = connected;
        this.bot = bot;
    }
}
