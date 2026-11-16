package com.viruspoker.ai.lobby;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CarouselMathTest {
    private static final float EPS = 0.001f;

    @Test public void slotOffsetsCoverFiveSlotsAroundCenter() {
        assertArrayEquals(new int[]{-2, -1, 0, 1, 2}, CarouselMath.SLOT_OFFSETS);
    }

    @Test public void scaleAndAlphaInterpolateSmoothlyFromCenterThroughPeekToOuterFade() {
        assertEquals(1.0f, CarouselMath.scale(0f), EPS);
        assertEquals(0.82f, CarouselMath.scale(0.5f), EPS);
        assertEquals(0.64f, CarouselMath.scale(-1f), EPS);
        assertEquals(0.52f, CarouselMath.scale(2f), EPS);

        assertEquals(1.0f, CarouselMath.alpha(0f, false), EPS);
        assertEquals(0.72f, CarouselMath.alpha(0f, true), EPS);
        assertEquals(0.56f, CarouselMath.alpha(1f, false), EPS);
        assertEquals(0.36f, CarouselMath.alpha(-1f, true), EPS);
        assertEquals(0f, CarouselMath.alpha(1.85f, false), EPS);
        assertEquals(0f, CarouselMath.alpha(-2.0f, true), EPS);
    }

    @Test public void translationXScalesLinearlyNearCenterAndDampsOutside() {
        assertEquals(0f, CarouselMath.translationX(0f, 200f), EPS);
        assertEquals(100f, CarouselMath.translationX(0.5f, 200f), EPS);
        assertEquals(-200f, CarouselMath.translationX(-1f, 200f), EPS);
        assertEquals(336f, CarouselMath.translationX(2f, 200f), EPS);
    }

    @Test public void detailAlphaTonePriorityAndPreviewOffsetFollowSpec() {
        assertEquals(1f, CarouselMath.detailAlpha(0f), EPS);
        assertEquals(0f, CarouselMath.detailAlpha(0.7f), EPS);

        assertTrue(CarouselMath.translationZ(0f, 3f) > CarouselMath.translationZ(0.6f, 3f));
        assertTrue(CarouselMath.translationZ(0.6f, 3f) > CarouselMath.translationZ(-1.2f, 3f));

        assertTrue(CarouselMath.isCenterTone(0.49f));
        assertFalse(CarouselMath.isCenterTone(0.50f));
        assertFalse(CarouselMath.isCenterTone(-0.51f));

        assertEquals(0, CarouselMath.previewCatalogOffset(0.49f));
        assertEquals(-1, CarouselMath.previewCatalogOffset(0.50f));
        assertEquals(0, CarouselMath.previewCatalogOffset(-0.49f));
        assertEquals(1, CarouselMath.previewCatalogOffset(-0.50f));
    }

    @Test public void commitDirectionHonorsThresholdAndAlignedVelocityFling() {
        // 진행도 0.30 이상이면 속도 없이도 해당 방향으로 확정
        assertEquals(1, CarouselMath.commitDirection(0.30f, 0f, 1500f));
        assertEquals(-1, CarouselMath.commitDirection(-0.35f, 0f, 1500f));
        // 임계값 미만이고 속도 부족 시 복귀(0)
        assertEquals(0, CarouselMath.commitDirection(0.25f, 500f, 1500f));
        // 진행도와 같은 방향의 빠른 플링은 확정
        assertEquals(1, CarouselMath.commitDirection(0.15f, 1600f, 1500f));
        assertEquals(-1, CarouselMath.commitDirection(-0.15f, -1600f, 1500f));
        // 반대 방향 플링으로 끌려가는 경우 제자리 복귀(0)
        assertEquals(0, CarouselMath.commitDirection(0.20f, -1800f, 1500f));
    }

    @Test public void remainingDurationAndStageMeasureStayWithinBounds() {
        assertEquals(220L, CarouselMath.remainingDurationMs(0f, 1f, 220L, 140L));
        assertEquals(140L, CarouselMath.remainingDurationMs(0.7f, 1f, 220L, 140L));
        assertEquals(150L, CarouselMath.remainingDurationMs(0.2f, 0f, 200L, 150L));

        CarouselMath.StageMetrics tablet = CarouselMath.measureStage(1600, 2.0f);
        assertEquals(552, tablet.cardWidthPx);
        assertTrue(tablet.stepXPx >= tablet.cardWidthPx * 0.52f);

        CarouselMath.StageMetrics narrow = CarouselMath.measureStage(900, 3.0f);
        assertTrue(narrow.cardWidthPx <= 900);
        assertTrue(narrow.stepXPx > 0f);
    }
}
