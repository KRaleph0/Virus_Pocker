package com.viruspoker.game;

/**
 * 상대 좌석 배치 계산 (결정사항 문서의 컴퍼스 방식).
 * 나는 항상 남(S, 180°), SE/SW는 내 손패 UI 자리라 비운다. 각도는 나침반 기준 (N=0°, 시계방향).
 */
public final class SeatLayout {
    private SeatLayout() {
    }

    /** 인원수별 상대 좌석 각도. 서쪽부터 시계방향 순서 — 내 다음 번호 플레이어가 왼쪽부터 앉는다. */
    public static int[] anglesFor(int numPlayers) {
        switch (numPlayers) {
            case 2: return new int[]{0};
            case 3: return new int[]{315, 45};
            case 4: return new int[]{270, 0, 90};
            case 5: return new int[]{270, 315, 45, 90};
            case 6: return new int[]{270, 315, 0, 45, 90};
            default: throw new IllegalArgumentException("플레이어 수는 2~6명: " + numPlayers);
        }
    }

    /**
     * 가로로 넓은 화면을 쓰기 위해 원 대신 타원(가로 반경 a, 세로 반경 b) 위에 앉힌다.
     * 타원 위 지점을 ConstraintSet.constrainCircle에 넣을 {반경, 각도}로 바꿔 돌려준다.
     */
    public static float[] toCircle(int compassDeg, float a, float b) {
        double rad = Math.toRadians(compassDeg);
        double x = a * Math.sin(rad);
        double y = -b * Math.cos(rad);  // 화면 좌표는 아래가 +y
        double angle = Math.toDegrees(Math.atan2(x, -y));
        if (angle < 0) angle += 360;
        return new float[]{(float) Math.hypot(x, y), (float) angle};
    }
}
