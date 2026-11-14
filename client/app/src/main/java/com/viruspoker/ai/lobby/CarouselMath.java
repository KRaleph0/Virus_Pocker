package com.viruspoker.ai.lobby;

/**
 * 대기실 5슬롯 NPC 캐러셀({@code k ∈ {-2, -1, 0, +1, +2}})의 연속 2D 보간,
 * 드래그 진행도 정규화, 스냅/커밋 임계 판정 및 스테이지 치수 계산을 담당하는 순수 수학 헬퍼.
 * Android 프레임워크 의존성이 없어 JVM 단위 테스트에서 직접 검증한다.
 */
final class CarouselMath {
    static final int[] SLOT_OFFSETS = {-2, -1, 0, 1, 2};
    static final float PEEK_SCALE = 0.64f;
    static final float OUTER_SCALE = 0.52f;
    static final float COMMIT_PROGRESS_THRESHOLD = 0.30f;
    static final float FLING_VELOCITY_DP_PER_SEC = 500f;

    private CarouselMath() {
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 슬롯의 연속 상대 좌표 {@code pos = k + progress}에 대한 가로 이동 거리(px).
     * {@code |pos| ≤ 1}은 선형 이동, 바깥 구간은 감속 이동한다.
     */
    static float translationX(float pos, float stepX) {
        float abs = Math.abs(pos);
        if (abs <= 1f) {
            return pos * stepX;
        }
        float extra = Math.min(1f, abs - 1f) * (stepX * 0.68f);
        return Math.signum(pos) * (stepX + extra);
    }

    /** 연속 상대 좌표 {@code pos}에 대한 슬롯 배율(1.0 → 0.64 → 0.52). */
    static float scale(float pos) {
        float abs = Math.abs(pos);
        if (abs <= 1f) {
            return lerp(1.0f, PEEK_SCALE, abs);
        }
        if (abs < 2f) {
            return lerp(PEEK_SCALE, OUTER_SCALE, abs - 1f);
        }
        return OUTER_SCALE;
    }

    /** 연속 상대 좌표 {@code pos} 및 참가 여부에 따른 슬롯 전체 투명도. */
    static float alpha(float pos, boolean takenByOther) {
        float abs = Math.abs(pos);
        float centerAlpha = takenByOther ? 0.72f : 1.0f;
        float peekAlpha = takenByOther ? 0.36f : 0.56f;
        if (abs <= 1f) {
            return lerp(centerAlpha, peekAlpha, abs);
        }
        if (abs < 1.85f) {
            return lerp(peekAlpha, 0f, (abs - 1f) / 0.85f);
        }
        return 0f;
    }

    /** 중앙 포커스에서만 보이는 상세 요소(배지·성향·한 줄 소개)의 투명도. */
    static float detailAlpha(float pos) {
        return clamp(1f - Math.abs(pos) * 1.6f, 0f, 1f);
    }

    /** 중앙에 가까울수록 높은 Z-우선순위를 부여한다. */
    static float translationZ(float pos, float dpScale) {
        return (2f - Math.min(2f, Math.abs(pos))) * 6f * dpScale;
    }

    /** 중앙 포커스 테두리 톤을 적용할 우세 구간({@code |pos| < 0.5}) 여부. */
    static boolean isCenterTone(float pos) {
        return Math.abs(pos) < 0.5f;
    }

    /**
     * 드래그 중 {@code |progress| ≥ 0.5}일 때 인디케이터·주 버튼 프리뷰에 쓸 카탈로그 오프셋.
     * 오른쪽 드래그({@code progress ≥ +0.5})는 왼쪽 카드(-1, prev), 왼쪽 드래그({@code progress ≤ -0.5})는 오른쪽 카드(+1, next).
     */
    static int previewCatalogOffset(float progress) {
        if (progress >= 0.5f) return -1;
        if (progress <= -0.5f) return 1;
        return 0;
    }

    /**
     * 손을 뗐을 때의 목표 진행 방향(+1: 이전 카드로 안착, -1: 다음 카드로 안착, 0: 제자리 탄성 복귀).
     */
    static int commitDirection(float progress, float velocityX, float minFlingVelocityPx) {
        if (Math.abs(progress) >= COMMIT_PROGRESS_THRESHOLD) {
            return progress > 0f ? 1 : -1;
        }
        if (Math.abs(velocityX) >= minFlingVelocityPx) {
            if (Math.abs(progress) < 0.04f || progress * velocityX >= 0f) {
                return velocityX > 0f ? 1 : -1;
            }
        }
        return 0;
    }

    /** 남은 거리에 비례한 애니메이션 지속 시간(ms). */
    static long remainingDurationMs(float fromProgress, float toProgress, long fullMs, long minMs) {
        float dist = Math.min(1f, Math.abs(toProgress - fromProgress));
        return Math.max(minMs, Math.round(fullMs * dist));
    }

    /** 스테이지 가용 폭(px)과 화면 밀도에 따른 카드 폭(px)과 좌우 간격(px). */
    static StageMetrics measureStage(int stageWidthPx, float density) {
        if (stageWidthPx <= 0 || density <= 0f) {
            return new StageMetrics(0, 0f);
        }
        float minCard = 224f * density;
        float maxCard = 276f * density;
        float ceiling = Math.max(120f * density, stageWidthPx - 16f * density);
        int cardWidth = Math.round(Math.min(ceiling, clamp(stageWidthPx * 0.50f, minCard, maxCard)));
        float stepX = Math.max(
                cardWidth * 0.52f,
                (stageWidthPx - cardWidth * PEEK_SCALE) * 0.5f - 4f * density
        );
        return new StageMetrics(cardWidth, stepX);
    }

    static final class StageMetrics {
        final int cardWidthPx;
        final float stepXPx;

        StageMetrics(int cardWidthPx, float stepXPx) {
            this.cardWidthPx = cardWidthPx;
            this.stepXPx = stepXPx;
        }
    }
}
