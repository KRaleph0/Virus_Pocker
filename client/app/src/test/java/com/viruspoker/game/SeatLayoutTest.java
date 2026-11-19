package com.viruspoker.game;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SeatLayoutTest {

    @Test
    public void opponentCountMatchesPlayers() {
        for (int n = 2; n <= 6; n++) {
            assertEquals(n - 1, SeatLayout.anglesFor(n).length);
        }
    }

    @Test
    public void seatSpecsFitInnerBudgetForAllCounts() {
        for (int n = 2; n <= 6; n++) {
            SeatLayout.SeatSpec spec = SeatLayout.specFor(n);
            assertEquals(n, spec.numPlayers);
            assertEquals(spec.outerWidthDp - 16, spec.innerWidthDp);
            assertTrue(spec.fanViewWidthDp + 4 + spec.chipsMaxRowWidthDp <= spec.innerWidthDp);
            assertTrue(spec.nameMaxWidthDp < spec.innerWidthDp);
            assertTrue(spec.bubbleWidthDivisor > 0);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void specRejectsTooFewPlayers() {
        SeatLayout.specFor(1);
    }

    @Test(expected = IllegalArgumentException.class)
    public void specRejectsTooManyPlayers() {
        SeatLayout.specFor(7);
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

    @Test
    public void diagonalSeatsKeepSameTopLineAsNorth() {
        for (int n = 2; n <= 6; n++) {
            float[] radii = SeatLayout.ellipseRadii(315, 280, 90, n);
            float[] pos = SeatLayout.toCircle(315, radii[0], radii[1]);
            double y = -pos[0] * Math.cos(Math.toRadians(pos[1]));
            assertEquals(-90.0, y, 0.05);
        }
    }

    @Test
    public void profileTopAndWingStayClearOnNormalAndCompactDisplays() {
        float[] densities = {2.625f, 3.01875f};
        float[] safeHeightsDp = {411.4f, 357.7f};
        for (int i = 0; i < densities.length; i++) {
            float d = densities[i];
            float safeH = safeHeightsDp[i] * d;
            float myAreaTop = safeH - 150f * d;
            float panelH = 82f * d;
            float seatH = 85f * d;
            float minTop = 24f * d;
            float centerPanelTop = SeatLayout.centerPanelTopPx(
                    safeH, 0.44f, panelH, minTop + seatH, myAreaTop - 3f * d);
            float centerTop = safeH * 0.44f;

            assertTrue("중앙 패널 하단이 myArea 상단과 겹치면 안 된다",
                    centerPanelTop + panelH <= myAreaTop - 3f * d + 0.5f);

            float top = SeatLayout.profileTopPx(centerTop, centerPanelTop, true, seatH,
                    46f * d, minTop, 4f * d);
            assertTrue("상단 좌석 바닥이 중앙 패널과 겹치면 안 된다", top + seatH <= centerPanelTop - 4f * d + 0.5f);

            for (int n = 4; n <= 6; n++) {
                float wingY = SeatLayout.wingCenterY(n, top, seatH, myAreaTop, d);
                float maxWingBottom = i == 0 ? myAreaTop : myAreaTop + 12f * d + 0.5f;
                assertTrue("측면 좌석이 하단 모서리 구역과 겹치면 안 된다", wingY + seatH / 2f <= maxWingBottom);
                if (n >= 5) {
                    assertTrue("측면 좌석이 상단 대각선 좌석 바닥과 겹치면 안 된다", wingY - seatH / 2f >= top + seatH);
                }
            }
        }
    }

    @Test
    public void centerPanelCentersOnArenaAndClampsAboveMyAreaInWorstCase() {
        float d = 2.75f;
        float normalSafeH = 411.4f * d;
        float panelH = 82f * d;
        float normalTop = SeatLayout.centerPanelTopPx(normalSafeH, 0.44f, panelH, 114f * d, 252f * d);
        assertEquals(normalSafeH * 0.44f, normalTop + panelH * 0.5f, 1.0f);

        float compactSafeH = 357.7f * d;
        float worstMaxBottom = 184f * d;
        float clampedTop = SeatLayout.centerPanelTopPx(compactSafeH, 0.44f, panelH, 108f * d, worstMaxBottom);
        assertEquals(worstMaxBottom - panelH, clampedTop, 1.0f);
    }

    @Test
    public void balancedCenterPanelKeepsTopBubbleSkyWhenBottomHasRoom() {
        float d = 2.625f * 1.09f; // LARGE 인게임 배율 (377dp 높이 기준)
        float safeH = 1080f;
        float seatH = 78f * d;
        float panelH = 83f * d;
        float maxPanelBottom = 225f * d;
        float panelMinTop = SeatLayout.balancedCenterPanelMinTopPx(
                24f * d + seatH + 3f * d, 48f * d, seatH, 7f * d, panelH, maxPanelBottom);
        float panelTop = SeatLayout.centerPanelTopPx(safeH, 0.44f, panelH, panelMinTop, maxPanelBottom);
        float profileTop = SeatLayout.profileTopPx(safeH * 0.44f, panelTop, true, seatH, 48f * d, 24f * d, 4f * d);
        assertEquals(48f * d, profileTop, 1.0f);
        assertTrue(panelTop >= profileTop + seatH + 6.5f * d);
        assertTrue(panelTop + panelH <= maxPanelBottom + 0.5f);
    }

    @Test
    public void fanAndDeckShadowScaleWithHandCount() {
        assertEquals(0, SeatLayout.fanVisibleCards(0, 7));
        assertEquals(5, SeatLayout.fanVisibleCards(5, 7));
        assertEquals(7, SeatLayout.fanVisibleCards(12, 7));

        assertEquals(0, SeatLayout.deckShadowLayers(0));
        assertEquals(0, SeatLayout.deckShadowLayers(14));
        assertEquals(1, SeatLayout.deckShadowLayers(15));
        assertEquals(1, SeatLayout.deckShadowLayers(23));
        assertEquals(2, SeatLayout.deckShadowLayers(24));
    }

    @Test
    public void quarantineOverlapKeepsTotalWidthWithinMaxRow() {
        int slotW = 46;
        int gap = 5;
        int maxRow = 162;
        int minVisible = 14;
        assertEquals(gap, SeatLayout.quarantineOverlapMarginPx(3, slotW, gap, maxRow, minVisible));

        int margin8 = SeatLayout.quarantineOverlapMarginPx(8, slotW, gap, maxRow, minVisible);
        assertTrue(margin8 < 0);
        int totalWidth = slotW + 7 * (slotW + margin8);
        assertTrue(totalWidth <= maxRow);
    }

    @Test
    public void bubbleWidthRespectsMinimumAndMaximum() {
        assertEquals(294, SeatLayout.bubbleWidthPx(200f, 6, 2.625f));
        assertEquals(462, SeatLayout.bubbleWidthPx(3000f, 6, 2.625f));
        assertEquals(536, SeatLayout.bubbleWidthPx(3000f, 2, 2.625f));
    }

    @Test
    public void bubbleMaxWidthPreventsTopRowAndWingCollisionsForAllPlayerCounts() {
        float safeW = 1920f;
        float[] densities = {2.625f, 3.01875f}; // 1.0x, 1.15x on 16:9 1080p
        for (float d : densities) {
            float centerPanelW = 304f * d;
            for (int n = 2; n <= 6; n++) {
                SeatLayout.SeatSpec spec = SeatLayout.specFor(n);
                float seatW = spec.outerWidthDp * d;
                float a = Math.max(0f, safeW * 0.5f - Math.max(74f * d, seatW * 0.5f) - 12f * d);
                int myMax = SeatLayout.bubbleMaxWidthPx(safeW, n, -1, centerPanelW, seatW, d);
                assertTrue(myMax <= safeW - 12f * d + 0.5f);

                for (int angle : SeatLayout.anglesFor(n)) {
                    int w = SeatLayout.bubbleMaxWidthPx(safeW, n, angle, centerPanelW, seatW, d);
                    assertTrue(w >= Math.round(112f * d) && w <= safeW - 12f * d + 0.5f);
                    if (n == 6 && (angle == 0 || angle == 315 || angle == 45)) {
                        float dx = a * spec.diagXScale * (float) Math.sqrt(0.5);
                        assertTrue("6인 상단 말풍선은 인접 좌석 말풍선과 겹치면 안 된다", w <= dx - 5f * d);
                    }
                    if (n >= 5 && (angle == 90 || angle == 270)) {
                        float centerLeft = (safeW - centerPanelW) * 0.5f;
                        assertTrue("5~6인 측면 말풍선은 중앙 패널을 침범하면 안 된다", 6f * d + w <= centerLeft - 4f * d);
                    }
                }
            }
        }
    }
}
