package com.viruspoker.model;

import com.viruspoker.ai.model.AiSeatInfo;

/** 온라인 게임의 좌석 정보 (game_state.seats[i]). 좌석 번호 = GameView의 플레이어 번호. */
public final class SeatInfo {
    public final String id;
    public final String nickname;
    /** 사람이 접속해 직접 조작 중. */
    public final boolean connected;
    /** 방을 나가 판 끝까지 AI가 맡는 자리. */
    public final boolean bot;
    /** LLM 참가자 프로필. 사람·규칙 봇이면 null. */
    public final AiSeatInfo ai;

    public SeatInfo(String id, String nickname, boolean connected, boolean bot) {
        this(id, nickname, connected, bot, null);
    }

    public SeatInfo(String id, String nickname, boolean connected, boolean bot, AiSeatInfo ai) {
        this.id = id;
        this.nickname = nickname;
        this.connected = connected;
        this.bot = bot;
        this.ai = ai;
    }
}
