package com.viruspoker.game;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SeatLayoutTest {

    @Test
    public void opponentCountMatchesPlayers() {
        for (int n = 2; n <= 6; n++) {
            assertEquals(n - 1, SeatLayout.anglesFor(n).length);
        }
    }

    @Test
    public void ellipseKeepsCompassPointsOnAxes() {
        float[] north = SeatLayout.toCircle(0, 300, 100);
        assertEquals(100, north[0], 0.01);
        assertEquals(0, north[1], 0.01);

        float[] east = SeatLayout.toCircle(90, 300, 100);
        assertEquals(300, east[0], 0.01);
        assertEquals(90, east[1], 0.01);

        float[] west = SeatLayout.toCircle(270, 300, 100);
        assertEquals(300, west[0], 0.01);
        assertEquals(270, west[1], 0.01);
    }

    @Test
    public void diagonalLeansTowardWideAxis() {
        // 가로 반경이 더 크면 NE 좌석은 45°보다 동쪽으로 눕는다
        float[] ne = SeatLayout.toCircle(45, 300, 100);
        assertEquals(Math.hypot(300 * Math.sqrt(0.5), 100 * Math.sqrt(0.5)), ne[0], 0.01);
        assertEquals(Math.toDegrees(Math.atan2(300, 100)), ne[1], 0.01);
    }
}
