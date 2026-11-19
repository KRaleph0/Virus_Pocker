package com.viruspoker.model;

/**
 * 지금 행동할 좌석과 AI가 대신 두기까지 남은 시간 (game_state.timer).
 * 받은 시각부터 클라이언트가 직접 카운트다운한다.
 */
public final class TurnTimer {
    public final int seat;
    public final int secondsLeft;
    /** TIMEOUT(접속 중인 사람) / DISCONNECTED / LEFT / AI_TIMEOUT 등. */
    public final String reason;
    /** 사람 차례(TIMEOUT)일 때만: 기본 시간 남은 초, 예비 시간 남은 초. 아니면 -1. */
    public final int baseLeft;
    public final int reserveLeft;

    public TurnTimer(int seat, int secondsLeft, String reason, int baseLeft, int reserveLeft) {
        this.seat = seat;
        this.secondsLeft = secondsLeft;
        this.reason = reason;
        this.baseLeft = baseLeft;
        this.reserveLeft = reserveLeft;
    }

    /** 받은 뒤 elapsedMs가 지났을 때의 남은 기본/예비 시간 표시 (예: "0:12 + 90"). */
    public String display(long elapsedMs) {
        int elapsed = (int) (elapsedMs / 1000);
        if (baseLeft < 0) return clock(Math.max(0, secondsLeft - elapsed));
        int base = baseLeft - elapsed;
        int reserve = reserveLeft;
        if (base < 0) {
            reserve = Math.max(0, reserve + base);
            base = 0;
        }
        return clock(base) + " + " + reserve;
    }

    /** 받은 뒤 elapsedMs가 지났을 때 {기본 남은 초, 예비 남은 초}. 기본/예비 구분이 없으면 {-1, 남은 초}. */
    public int[] remaining(long elapsedMs) {
        int elapsed = (int) (elapsedMs / 1000);
        if (baseLeft < 0) return new int[]{-1, Math.max(0, secondsLeft - elapsed)};
        int base = baseLeft - elapsed;
        int reserve = reserveLeft;
        if (base < 0) {
            reserve = Math.max(0, reserve + base);
            base = 0;
        }
        return new int[]{base, reserve};
    }

    private static String clock(int s) {
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }
}
