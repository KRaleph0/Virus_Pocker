package com.viruspoker.ai.game;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.viruspoker.game.SeatLayout;

import org.junit.Test;

/**
 * 인게임 말풍선 배치(SpeechBubblePlacement) 기하 검증 테스트.
 * 2~6인 테이블·모든 좌석 각도·1.0x/1.15x 화면·관전 HUD 유무에서
 * 명패 침범과 화면 이탈이 없음을 검증한다.
 */
public class SpeechBubblePlacementTest {

    @Test
    public void topCenterSeatsIn2pAnd4pPlaceToRightWithLeftTail() {
        float d = 2.625f;
        float safeW = 731f * d;
        float safeH = 411f * d;
        float plateW = 138f * d;
        float plateH = 76f * d;
        float plateLeft = (safeW - plateW) * 0.5f;
        float plateTop = 30f * d;

        SpeechBubblePlacement.SlotSpec slot = SpeechBubblePlacement.chooseSlot(
                safeW, safeH, plateLeft, plateTop, plateLeft + plateW, plateTop + plateH,
                4, 0, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubblePlacement.Side.RIGHT, slot.side);
        assertTrue(slot.maxWidthPx >= Math.round(132f * d));

        SpeechBubblePlacement.Result res = SpeechBubblePlacement.placeBubble(
                slot, 160f * d, 38f * d,
                safeW, safeH, plateLeft, plateTop, plateLeft + plateW, plateTop + plateH,
                0, 0f, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubbleDrawable.Tail.LEFT, res.tail);
        assertTrue("오른쪽 말풍선은 명패 오른쪽에 놓여야 한다", res.x >= plateLeft + plateW);
        assertTrue("오른쪽 말풍선은 안전영역을 벗어나지 않아야 한다", res.x + 160f * d <= safeW);
        assertTrue(res.tailFraction >= 0.22f && res.tailFraction <= 0.78f);
    }

    @Test
    public void topDiagonalSeatsNeverOverlapSiblingSeat() {
        float d = 2.625f;
        float safeW = 731f * d;
        float safeH = 411f * d;

        for (int n : new int[]{3, 5}) {
            SeatLayout.SeatSpec spec = SeatLayout.specFor(n);
            float plateW = spec.outerWidthDp * d;
            float plateH = 76f * d;
            float a = safeW * 0.5f - Math.max(74f * d, plateW * 0.5f) - 12f * d;
            float dx = a * spec.diagXScale * (float) Math.sin(Math.toRadians(45));
            float plateTop = 36f * d;

            float leftSeatL = safeW * 0.5f - dx - plateW * 0.5f;
            float leftSeatR = leftSeatL + plateW;
            float rightSeatL = safeW * 0.5f + dx - plateW * 0.5f;
            float rightSeatR = rightSeatL + plateW;

            SpeechBubblePlacement.SlotSpec slot315 = SpeechBubblePlacement.chooseSlot(
                    safeW, safeH, leftSeatL, plateTop, leftSeatR, plateTop + plateH,
                    n, 315, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
            float bw315 = Math.min(slot315.maxWidthPx, 160f * d);
            SpeechBubblePlacement.Result res315 = SpeechBubblePlacement.placeBubble(
                    slot315, bw315, 38f * d,
                    safeW, safeH, leftSeatL, plateTop, leftSeatR, plateTop + plateH,
                    315, 0f, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
            assertTrue("315° 말풍선은 45° 형제 명패를 덮지 않아야 한다 (n=" + n + ")",
                    res315.x + bw315 <= rightSeatL || res315.x >= rightSeatR || res315.y + 38f * d <= plateTop);

            SpeechBubblePlacement.SlotSpec slot45 = SpeechBubblePlacement.chooseSlot(
                    safeW, safeH, rightSeatL, plateTop, rightSeatR, plateTop + plateH,
                    n, 45, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
            float bw45 = Math.min(slot45.maxWidthPx, 160f * d);
            SpeechBubblePlacement.Result res45 = SpeechBubblePlacement.placeBubble(
                    slot45, bw45, 38f * d,
                    safeW, safeH, rightSeatL, plateTop, rightSeatR, plateTop + plateH,
                    45, 0f, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
            assertTrue("45° 말풍선은 315° 형제 명패를 덮지 않아야 한다 (n=" + n + ")",
                    res45.x >= leftSeatR || res45.x + bw45 <= leftSeatL || res45.y + 38f * d <= plateTop);
        }
    }

    @Test
    public void wingSeatsAndMyProfilePlaceAboveWithBottomTailAndClearance() {
        float d = 2.625f;
        float safeW = 731f * d;
        float safeH = 411f * d;

        // 4인 서쪽(270°)
        float plateW = 138f * d;
        float plateH = 76f * d;
        float wingLeft = 18f * d;
        float wingTop = 140f * d;
        SpeechBubblePlacement.SlotSpec wingSlot = SpeechBubblePlacement.chooseSlot(
                safeW, safeH, wingLeft, wingTop, wingLeft + plateW, wingTop + plateH,
                4, 270, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubblePlacement.Side.ABOVE, wingSlot.side);
        SpeechBubblePlacement.Result wingRes = SpeechBubblePlacement.placeBubble(
                wingSlot, 168f * d, 38f * d,
                safeW, safeH, wingLeft, wingTop, wingLeft + plateW, wingTop + plateH,
                270, 0f, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubbleDrawable.Tail.BOTTOM, wingRes.tail);
        assertTrue("측면 말풍선은 명패 위쪽에 놓여야 한다", wingRes.y + 38f * d <= wingTop);

        // 내 명패(-1) + 내 차례 배지 32dp 여유
        float myLeft = 8f * d;
        float myTop = safeH - 42f * d;
        float myRight = myLeft + 134f * d;
        float myBottom = safeH - 8f * d;
        SpeechBubblePlacement.SlotSpec mySlot = SpeechBubblePlacement.chooseSlot(
                safeW, safeH, myLeft, myTop, myRight, myBottom,
                4, -1, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubblePlacement.Side.ABOVE, mySlot.side);
        SpeechBubblePlacement.Result myRes = SpeechBubblePlacement.placeBubble(
                mySlot, 150f * d, 34f * d,
                safeW, safeH, myLeft, myTop, myRight, myBottom,
                -1, 32f * d, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertEquals(SpeechBubbleDrawable.Tail.BOTTOM, myRes.tail);
        assertTrue("내 말풍선은 내 차례 배지(32dp) 위를 침범하지 않아야 한다",
                myRes.y + 34f * d <= myTop - 32f * d + 0.5f);
    }

    @Test
    public void ceilingCollisionAutomaticallyDodgesToSide() {
        float d = 2.625f;
        float safeW = 731f * d;
        float safeH = 411f * d;
        float plateW = 138f * d;
        float plateH = 76f * d;
        // 천장 여유가 18dp뿐인데 44dp 말풍선을 ABOVE에 놓으려 하면 측면으로 회피
        float plateLeft = 290f * d;
        float plateTop = 18f * d;
        SpeechBubblePlacement.SlotSpec aboveSlot = new SpeechBubblePlacement.SlotSpec(
                SpeechBubblePlacement.Side.ABOVE, Math.round(180f * d));
        SpeechBubblePlacement.Result res = SpeechBubblePlacement.placeBubble(
                aboveSlot, 150f * d, 44f * d,
                safeW, safeH, plateLeft, plateTop, plateLeft + plateW, plateTop + plateH,
                0, 0f, 220f * d, 30f * d, safeW - 44f * d, 40f * d, d);
        assertTrue("천장 침범 시 좌/우 꼬리로 자동 전환돼야 한다",
                res.tail == SpeechBubbleDrawable.Tail.LEFT || res.tail == SpeechBubbleDrawable.Tail.RIGHT);
    }

    @Test
    public void allSeatCountsStayInsideSafeAreaInNormalAndSpectatorModes() {
        float[] densities = {2.625f, 2.86125f};
        float[] safeWs = {731f, 670f};
        float[] safeHs = {411f, 377f};
        boolean[] spectators = {false, true};

        for (int idx = 0; idx < densities.length; idx++) {
            float d = densities[idx];
            float safeW = safeWs[idx] * d;
            float safeH = safeHs[idx] * d;
            for (boolean specMode : spectators) {
                float trLeft = specMode ? safeW - 128f * d : safeW - 44f * d;
                float trBottom = 40f * d;
                float tlRight = 220f * d;
                float tlBottom = 30f * d;

                for (int n = 2; n <= 6; n++) {
                    SeatLayout.SeatSpec spec = SeatLayout.specFor(n);
                    float plateW = spec.outerWidthDp * d;
                    float plateH = 76f * d;
                    float a = safeW * 0.5f - Math.max(74f * d, plateW * 0.5f) - 12f * d;
                    float topY = (n == 6 ? 44f : (n == 3 || n == 5 ? 36f : 30f)) * d;

                    for (int angle : SeatLayout.anglesFor(n)) {
                        float cx;
                        float py;
                        if (angle == 0) {
                            cx = safeW * 0.5f;
                            py = topY;
                        } else if (angle == 315) {
                            cx = safeW * 0.5f - a * spec.diagXScale * 0.7071f;
                            py = topY;
                        } else if (angle == 45) {
                            cx = safeW * 0.5f + a * spec.diagXScale * 0.7071f;
                            py = topY;
                        } else if (angle == 270) {
                            cx = safeW * 0.5f - a;
                            py = safeH * 0.42f;
                        } else {
                            cx = safeW * 0.5f + a;
                            py = safeH * 0.42f;
                        }
                        float pl = cx - plateW * 0.5f;
                        float pr = cx + plateW * 0.5f;
                        float pb = py + plateH;

                        SpeechBubblePlacement.SlotSpec slot = SpeechBubblePlacement.chooseSlot(
                                safeW, safeH, pl, py, pr, pb,
                                n, angle, tlRight, tlBottom, trLeft, trBottom, d);
                        float bw = Math.min(slot.maxWidthPx, 152f * d);
                        float bh = 36f * d;
                        SpeechBubblePlacement.Result res = SpeechBubblePlacement.placeBubble(
                                slot, bw, bh, safeW, safeH, pl, py, pr, pb,
                                angle, 0f, tlRight, tlBottom, trLeft, trBottom, d);

                        String tag = "n=" + n + ",angle=" + angle + ",d=" + d + ",spec=" + specMode;
                        assertTrue("left in bounds: " + tag, res.x >= 0f);
                        assertTrue("right in bounds: " + tag, res.x + bw <= safeW + 0.5f);
                        assertTrue("top in bounds: " + tag, res.y >= 0f);
                        assertTrue("bottom in bounds: " + tag, res.y + bh <= safeH + 0.5f);
                        assertTrue("tailFraction valid: " + tag,
                                res.tailFraction >= 0.16f && res.tailFraction <= 0.84f);

                        // 화자 본인의 초상화 상단(명패 상단 3dp 이상)을 침범하지 않아야 한다
                        boolean separatedHorizontally = (res.x + bw <= pl + 0.5f) || (res.x >= pr - 0.5f);
                        boolean abovePortrait = (res.y + bh <= py + 3.5f * d);
                        assertTrue("speaker portrait clear: " + tag, separatedHorizontally || abovePortrait);
                    }
                }
            }
        }
    }
}
