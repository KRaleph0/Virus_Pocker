package com.viruspoker.net;

/** 서버 접속 주소. */
public final class ServerConfig {
    /** 운영 서버 (홈서버 + Cloudflare Tunnel). 로컬 서버로 시험할 때는 에뮬레이터 기준 ws://10.0.2.2:8000/ws */
    public static final String URL = com.viruspoker.BuildConfig.SERVER_URL;

    private ServerConfig() {
    }
}
