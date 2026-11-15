package com.viruspoker.game;

import com.viruspoker.model.Virus;

/** 차례·대상 표시에 쓰는 강조색 및 카드/좌석 공용 컬러 보간 유틸. */
public final class GameColors {
    /** 차례인 사람. */
    public static final int TURN = 0xFFFFD54F;
    /** 카드를 받아 응답할 차례. */
    public static final int HOLDING = 0xFFFF9800;
    /** 지금 고를 수 있는 대상 — 어두운 테이블과 금색 차례 표시 사이에서도 튀는 형광 연두. */
    public static final int TARGET = 0xFFC6FF00;

    private GameColors() {
    }

    /** RGB 채널을 factor 비율만큼 어둡게 만든 불투명 색상을 반환한다. */
    public static int darker(int color, float factor) {
        int r = clampChannel(Math.round(((color >> 16) & 0xFF) * factor));
        int g = clampChannel(Math.round(((color >> 8) & 0xFF) * factor));
        int b = clampChannel(Math.round((color & 0xFF) * factor));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** from 색에서 to 색 방향으로 ratio(0..1)만큼 ARGB 선형 보간한다. */
    public static int blend(int from, int to, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int a = clampChannel(Math.round(((from >>> 24) & 0xFF) * (1f - t) + ((to >>> 24) & 0xFF) * t));
        int r = clampChannel(Math.round(((from >> 16) & 0xFF) * (1f - t) + ((to >> 16) & 0xFF) * t));
        int g = clampChannel(Math.round(((from >> 8) & 0xFF) * (1f - t) + ((to >> 8) & 0xFF) * t));
        int b = clampChannel(Math.round((from & 0xFF) * (1f - t) + (to & 0xFF) * t));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** 흰색 방향으로 ratio만큼 밝게 보간한 색상을 반환한다. */
    public static int lighter(int color, float ratio) {
        return blend(color, 0xFFFFFFFF, ratio);
    }

    /** 카드·배지 표면에 쓰는 보정 원색 (저명도 NO_ESCAPE는 가독성 있는 슬레이트로 보정). */
    public static int cardFaceColor(Virus virus) {
        return virus == Virus.NO_ESCAPE ? 0xFF4B606B : virus.color;
    }

    /** 주장 배지 테두리 색 (NO_ESCAPE는 밝은 실버 슬레이트). */
    public static int cardAccentBorderColor(Virus virus) {
        return virus == Virus.NO_ESCAPE ? 0xFF90A4AE : lighter(virus.color, 0.35f);
    }

    private static int clampChannel(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
