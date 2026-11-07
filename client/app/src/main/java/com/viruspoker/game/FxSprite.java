package com.viruspoker.game;

import com.viruspoker.R;

/**
 * 인게임 이펙트 스프라이트시트 (유료 이펙트 팩 — 빌드할 때 복사, client/effects-assets.txt).
 * 팩이 없으면 1x1 빈 이미지가 들어오므로 TableFx.sprite가 아무것도 그리지 않는다.
 */
public enum FxSprite {
    FIREWALL(R.drawable.fx_firewall, 64, 64, 18, 66),
    HIT(R.drawable.fx_hit, 32, 32, 14, 66),
    MISS(R.drawable.fx_miss, 32, 32, 9, 66),
    INFECT(R.drawable.fx_infect, 64, 64, 12, 66),
    DANGER(R.drawable.fx_danger, 40, 40, 60, 33),  // 60프레임이라 2배속
    EXPLOIT(R.drawable.fx_exploit, 64, 64, 10, 66),
    LOSE(R.drawable.fx_lose, 96, 96, 10, 80);

    final int res;
    final int frameWidth;
    final int frameHeight;
    final int frames;
    final long frameMs;

    FxSprite(int res, int frameWidth, int frameHeight, int frames, long frameMs) {
        this.res = res;
        this.frameWidth = frameWidth;
        this.frameHeight = frameHeight;
        this.frames = frames;
        this.frameMs = frameMs;
    }
}
