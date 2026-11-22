package com.viruspoker.menu;

import com.viruspoker.ai.codex.AiCodexActivity;
import com.viruspoker.ai.codex.NpcCodexActivity;
import com.viruspoker.ai.result.AiResultActivity;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.ai.spectator.SpectatorActivity;
import com.viruspoker.game.GameActivity;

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

    @Test
    public void codexScreensAlwaysUseLargeScale() {
        for (UiScale.Size size : UiScale.Size.values()) {
            assertEquals(1.15f, UiScale.factorForClass(CardCodexActivity.class, size), 0.0001f);
            assertEquals(1.15f, UiScale.factorForClass(NpcCodexActivity.class, size), 0.0001f);
        }
    }

    @Test
    public void denseAuxiliaryScreensAlwaysUseNormalScale() {
        Class<?>[] pinnedNormal = {
                ProfileActivity.class,
                AiSettingsActivity.class,
                AiCodexActivity.class,
                AiResultActivity.class,
                CreditsActivity.class,
        };
        for (Class<?> cls : pinnedNormal) {
            for (UiScale.Size size : UiScale.Size.values()) {
                assertEquals(cls.getSimpleName() + " should stay 1.0x for " + size,
                        1.0f, UiScale.factorForClass(cls, size), 0.0001f);
            }
        }
    }

    @Test
    public void corePlayFlowFollowsUserScale() {
        Class<?>[] coreMenus = {
                TitleActivity.class,
                MainActivity.class,
                OnlineActivity.class,
                RoomActivity.class,
                SoloRoomActivity.class,
        };
        for (Class<?> cls : coreMenus) {
            assertEquals(0.85f, UiScale.factorForClass(cls, UiScale.Size.SMALL), 0.0001f);
            assertEquals(1.0f, UiScale.factorForClass(cls, UiScale.Size.NORMAL), 0.0001f);
            assertEquals(1.15f, UiScale.factorForClass(cls, UiScale.Size.LARGE), 0.0001f);
        }
        assertEquals(1.09f, UiScale.factorForClass(GameActivity.class, UiScale.Size.LARGE), 0.0001f);
        assertEquals(1.09f, UiScale.factorForClass(SpectatorActivity.class, UiScale.Size.LARGE), 0.0001f);
    }
}
