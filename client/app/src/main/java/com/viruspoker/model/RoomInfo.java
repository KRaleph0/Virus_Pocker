package com.viruspoker.model;

import java.util.List;

/** 대기실 정보 (서버 room 메시지). */
public final class RoomInfo {
    public final String code;
    public final String name;
    public final boolean isPublic;
    /** 방장의 세션 id. */
    public final String host;
    public final int maxPlayers;
    public final boolean playing;
    /** 익스플로잇(특수카드) 사용 여부. */
    public final boolean exploits;
    public final List<Member> members;
    /** 직전 판 결과. 없으면 null. */
    public final Result lastResult;

    public RoomInfo(String code, String name, boolean isPublic, String host, int maxPlayers, boolean playing,
                    List<Member> members, Result lastResult) {
        this(code, name, isPublic, host, maxPlayers, playing, false, members, lastResult);
    }

    public RoomInfo(String code, String name, boolean isPublic, String host, int maxPlayers, boolean playing,
                    boolean exploits, List<Member> members, Result lastResult) {
        this.code = code;
        this.name = name;
        this.isPublic = isPublic;
        this.host = host;
        this.maxPlayers = maxPlayers;
        this.playing = playing;
        this.exploits = exploits;
        this.members = members;
        this.lastResult = lastResult;
    }

    public static final class Member {
        public final String id;
        public final String nickname;
        public final boolean connected;
        /** 끊긴 사람이 방에서 빠지기까지 남은 초. 기한이 없으면 -1. */
        public final int reconnectSeconds;

        public Member(String id, String nickname, boolean connected, int reconnectSeconds) {
            this.id = id;
            this.nickname = nickname;
            this.connected = connected;
            this.reconnectSeconds = reconnectSeconds;
        }
    }

    public static final class Result {
        public final String nickname;
        public final String reason;
        public final boolean hasAi;

        public Result(String nickname, String reason) {
            this(nickname, reason, false);
        }

        public Result(String nickname, String reason, boolean hasAi) {
            this.nickname = nickname;
            this.reason = reason;
            this.hasAi = hasAi;
        }
    }

    /** 로비 목록의 공개방 1개 (서버 room_list.rooms[i]). */
    public static final class Summary {
        public final String code;
        public final String name;
        public final int players;
        public final int maxPlayers;
        public final String hostNickname;

        public Summary(String code, String name, int players, int maxPlayers, String hostNickname) {
            this.code = code;
            this.name = name;
            this.players = players;
            this.maxPlayers = maxPlayers;
            this.hostNickname = hostNickname;
        }
    }
}
