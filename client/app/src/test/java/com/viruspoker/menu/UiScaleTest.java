package com.viruspoker.menu;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UiScaleTest {
    @Test
    public void gameLargeFactorFitsWithoutDroppingBelowNormalOrBumpingFrameScaleOn2625() {
        assertEquals(0.85f, UiScale.gameFactorFor(UiScale.Size.SMALL), 0.0001f);
        assertEquals(1.0f, UiScale.gameFactorFor(UiScale.Size.NORMAL), 0.0001f);
        float large = UiScale.gameFactorFor(UiScale.Size.LARGE);
        assertTrue(large > 1.05f && large < 1.15f);
        // 일반 2.625 밀도 기기에서 픽셀 프레임 정수 배율(3)이 4로 급증하지 않아야 테두리가 과도하게 두꺼워지지 않는다.
        assertEquals(3, Math.round(2.625f * large * 1.2f));
    }
}
