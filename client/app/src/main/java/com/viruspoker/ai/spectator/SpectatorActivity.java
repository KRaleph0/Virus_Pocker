package com.viruspoker.ai.spectator;

import com.viruspoker.game.GameActivity;

/** 플레이어와 동일한 테이블·연출을 사용하는 읽기 전용 관전 진입점. */
public final class SpectatorActivity extends GameActivity {
    @Override protected boolean isSpectator() { return true; }
}
