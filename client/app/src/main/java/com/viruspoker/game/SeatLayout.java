package com.viruspoker.game;

/**
 * 상대 좌석 배치 계산 (결정사항 문서의 컴퍼스 방식) 및 인원수별 테이블 밀도 규격.
 * 나는 항상 남(S, 180°), SE/SW는 내 손패 UI 자리라 비운다. 각도는 나침반 기준 (N=0°, 시계방향).
 */
public final class SeatLayout {
    private SeatLayout() {
    }

    /** 인원수별 상대 좌석, 미니 손패 팬, 격리소 카드, 말풍선 규격(dp 단위). */
    public static final class SeatSpec {
        public final int numPlayers;
        public final int outerWidthDp;
        public final int innerWidthDp;
        public final int topRowSeats;
        public final int maxFanCards;
        public final int fanCardWidthDp;
        public final int fanCardHeightDp;
        public final int fanViewWidthDp;
        public final int fanViewHeightDp;
        public final int chipCardWidthDp;
        public final int chipCardHeightDp;
        public final int chipsMaxRowWidthDp;
        public final int bubbleMaxWidthDp;
        public final float bubbleWidthDivisor;
        public final int nameMaxWidthDp;
        public final float diagXScale;

        private SeatSpec(int numPlayers, int outerWidthDp, int innerWidthDp, int topRowSeats,
                int maxFanCards, int fanCardWidthDp, int fanCardHeightDp,
                int fanViewWidthDp, int fanViewHeightDp,
                int chipCardWidthDp, int chipCardHeightDp, int chipsMaxRowWidthDp,
                int bubbleMaxWidthDp, float bubbleWidthDivisor, int nameMaxWidthDp,
                float diagXScale) {
            this.numPlayers = numPlayers;
            this.outerWidthDp = outerWidthDp;
            this.innerWidthDp = innerWidthDp;
            this.topRowSeats = topRowSeats;
            this.maxFanCards = maxFanCards;
            this.fanCardWidthDp = fanCardWidthDp;
            this.fanCardHeightDp = fanCardHeightDp;
            this.fanViewWidthDp = fanViewWidthDp;
            this.fanViewHeightDp = fanViewHeightDp;
            this.chipCardWidthDp = chipCardWidthDp;
            this.chipCardHeightDp = chipCardHeightDp;
            this.chipsMaxRowWidthDp = chipsMaxRowWidthDp;
            this.bubbleMaxWidthDp = bubbleMaxWidthDp;
            this.bubbleWidthDivisor = bubbleWidthDivisor;
            this.nameMaxWidthDp = nameMaxWidthDp;
            this.diagXScale = diagXScale;
        }
    }

    private static final SeatSpec[] SPECS = {
            new SeatSpec(2, 172, 156, 1, 7, 16, 22, 48, 27, 18, 25, 96, 204, 2.8f, 128, 1.0f),
            new SeatSpec(3, 148, 132, 2, 6, 15, 21, 44, 26, 17, 24, 78, 186, 3.3f, 104, 0.78f),
            new SeatSpec(4, 138, 122, 1, 5, 15, 21, 42, 25, 16, 22, 72, 204, 2.8f, 94, 1.0f),
            new SeatSpec(5, 130, 114, 2, 5, 14, 20, 40, 25, 16, 22, 66, 184, 3.4f, 86, 0.85f),
            new SeatSpec(6, 126, 110, 3, 5, 14, 20, 40, 25, 15, 21, 62, 176, 4.0f, 82, 0.90f),
    };

    /** 인원수별 좌석 규격을 돌려준다. */
    public static SeatSpec specFor(int numPlayers) {
        if (numPlayers < 2 || numPlayers > 6) {
            throw new IllegalArgumentException("플레이어 수는 2~6명: " + numPlayers);
        }
        return SPECS[numPlayers - 2];
    }

    /** 인원수별 상대 좌석 각도. 서쪽부터 시계방향 순서 — 내 다음 번호 플레이어가 왼쪽부터 앉는다. */
    public static int[] anglesFor(int numPlayers) {
        switch (numPlayers) {
            case 2: return new int[]{0};
            case 3: return new int[]{315, 45};
            case 4: return new int[]{270, 0, 90};
            case 5: return new int[]{270, 315, 45, 90};
            case 6: return new int[]{270, 315, 0, 45, 90};
            default: throw new IllegalArgumentException("플레이어 수는 2~6명: " + numPlayers);
        }
    }

    /**
     * 가로로 넓은 화면을 쓰기 위해 원 대신 타원(가로 반경 a, 세로 반경 b) 위에 앉힌다.
     * 타원 위 지점을 ConstraintSet.constrainCircle에 넣을 {반경, 각도}로 바꿔 돌려준다.
     */
    public static float[] toCircle(int compassDeg, float a, float b) {
        double rad = Math.toRadians(compassDeg);
        double x = a * Math.sin(rad);
        double y = -b * Math.cos(rad);  // 화면 좌표는 아래가 +y
        double angle = Math.toDegrees(Math.atan2(x, -y));
        if (angle < 0) angle += 360;
        return new float[]{(float) Math.hypot(x, y), (float) angle};
    }

    /** 대각선 좌석(315/45도)의 윗선을 북쪽 좌석과 맞추고 인원별 가로 비율을 보정한다. */
    public static float[] ellipseRadii(int angle, float a, float b, int numPlayers) {
        SeatSpec spec = specFor(numPlayers);
        boolean diag = angle == 315 || angle == 45;
        float horizontal = diag ? a * spec.diagXScale : a;
        float vertical = diag ? b * (float) Math.sqrt(2.0) : b;
        return new float[]{horizontal, vertical};
    }

    /**
     * 상단 좌석이 말풍선 공간(preferredSeatTopPx)을 잃지 않도록, 하단 여유가 있을 때만
     * 중앙 패널의 최소 윗선을 높여 상단 좌석과 중앙 패널 사이 간격을 확보한다.
     */
    public static float balancedCenterPanelMinTopPx(float fallbackMinTopPx, float preferredSeatTopPx,
            float seatHeightPx, float gapPx, float panelHeightPx, float maxBottomPx) {
        float desiredMinTop = preferredSeatTopPx + seatHeightPx + gapPx;
        float upperTop = maxBottomPx - panelHeightPx;
        return Math.max(fallbackMinTopPx, Math.min(desiredMinTop, upperTop));
    }

    /**
     * 중앙 대결 패널(centerPanel)의 목표 윗선 y(px)를 계산한다.
     * 화면 비율(0.44h) 중심에 맞추되, 상단 좌석 하한(minTopPx)과 하단 내 영역 상한(maxBottomPx)을 넘지 않게 보정한다.
     */
    public static float centerPanelTopPx(float safeHeightPx, float targetCenterRatio,
            float panelHeightPx, float minTopPx, float maxBottomPx) {
        float targetTop = safeHeightPx * targetCenterRatio - panelHeightPx * 0.5f;
        float upperTop = maxBottomPx - panelHeightPx;
        if (upperTop <= minTopPx) {
            return Math.max(0f, upperTop);
        }
        return Math.max(minTopPx, Math.min(targetTop, upperTop));
    }

    /**
     * 상단 좌석의 윗선 y(px)를 계산한다.
     * 기본 여유를 두되, 1.15x 등 짧은 화면에서 centerPanel 위쪽이 좁으면 minTopPx까지 당겨 겹침을 막는다.
     */
    public static float profileTopPx(float centerTopPx, float centerPanelTopPx, boolean centerPanelVisible,
            float seatHeightPx, float defaultTopPx, float minTopPx, float clearancePx) {
        float ceiling = centerPanelVisible && centerPanelTopPx > 0
                ? Math.min(centerTopPx, centerPanelTopPx - clearancePx)
                : centerTopPx;
        float maxTop = ceiling - seatHeightPx;
        return Math.max(minTopPx, Math.min(defaultTopPx, maxTop));
    }

    /**
     * 좌우 좌석(270/90도)의 목표 중심 y(px)를 계산한다.
     * 5~6인 테이블은 상단 대각선 좌석 아래로 내리고, 넓은 화면에서는 내 영역 위, 짧은 1.15x 화면에서는 모서리 HUD 위 여백까지 허용한다.
     */
    public static float wingCenterY(int numPlayers, float profileTopPx, float seatHeightPx,
            float myAreaTopPx, float density) {
        float ideal = numPlayers <= 4
                ? profileTopPx + seatHeightPx * 0.85f + 18f * density
                : profileTopPx + seatHeightPx * 1.45f + 38f * density;
        if (myAreaTopPx <= 0) return ideal;
        float preferredMaxCenterY = myAreaTopPx - seatHeightPx / 2f - 4f * density;
        if (numPlayers <= 4) {
            float minCenterY = profileTopPx + seatHeightPx / 2f;
            return minCenterY <= preferredMaxCenterY
                    ? Math.max(minCenterY, Math.min(ideal, preferredMaxCenterY))
                    : Math.max(minCenterY, myAreaTopPx + 12f * density - seatHeightPx / 2f);
        }
        float topBottom = profileTopPx + seatHeightPx;
        float minCenterY = topBottom + seatHeightPx / 2f + 2f * density;
        if (minCenterY <= preferredMaxCenterY) {
            return Math.max(minCenterY, Math.min(ideal, preferredMaxCenterY));
        }
        // 측면 좌석은 myProfile/logText 위쪽 바깥 레인에만 놓이므로 1.15x에서는 +12dp까지 내려 상단 대각선 겹침을 피한다.
        float compactMaxCenterY = Math.max(minCenterY, myAreaTopPx + 12f * density - seatHeightPx / 2f);
        return Math.max(minCenterY, Math.min(ideal, compactMaxCenterY));
    }

    /** 테이블 가로폭과 인원 규격에 맞춘 말풍선 폭(px)을 계산한다. */
    public static int bubbleWidthPx(float tableWidthPx, int numPlayers, float density) {
        SeatSpec spec = specFor(numPlayers);
        int minPx = Math.round(112f * density);
        int maxPx = Math.round(spec.bubbleMaxWidthDp * density);
        return Math.max(minPx, Math.min(maxPx, (int) (tableWidthPx / spec.bubbleWidthDivisor)));
    }

    /**
     * 좌석 각도와 가용 안전영역 폭(safeWidthPx)·중앙 패널 폭에 맞춰
     * 인접 좌석, 중앙 패널, 화면 좌우 경계와 겹치지 않는 말풍선 최대 폭(px)을 계산한다.
     *
     * @param seatAngle          나침반 각도(0/45/90/270/315), 음수면 내 프로필(#myProfile)
     * @param centerPanelWidthPx 현재 측정된 중앙 대결 패널 폭(미측정 시 0)
     * @param seatOuterWidthPx   현재 좌석 외곽 폭(미측정 시 0)
     */
    public static int bubbleMaxWidthPx(float safeWidthPx, int numPlayers, int seatAngle,
            float centerPanelWidthPx, float seatOuterWidthPx, float density) {
        int maxW = bubbleWidthPx(safeWidthPx, numPlayers, density);
        int minBudgetPx = Math.round(80f * density);
        int minBubblePx = Math.round(112f * density);
        int screenBudget = Math.max(minBudgetPx, Math.round(safeWidthPx - 12f * density));
        SeatSpec spec = specFor(numPlayers);
        float seatW = seatOuterWidthPx > 0 ? seatOuterWidthPx : spec.outerWidthDp * density;

        if (seatAngle < 0) {
            maxW = Math.min(maxW, Math.round(188f * density));
        } else if (numPlayers == 6 && (seatAngle == 0 || seatAngle == 315 || seatAngle == 45)) {
            float a = Math.max(0f, safeWidthPx * 0.5f - Math.max(74f * density, seatW * 0.5f) - 12f * density);
            float dx = a * spec.diagXScale * (float) Math.sqrt(0.5);
            int topRowBudget = Math.round(dx - 6f * density);
            maxW = Math.min(maxW, Math.max(minBubblePx, topRowBudget));
        } else if (seatAngle == 90 || seatAngle == 270) {
            if (numPlayers >= 5) {
                float panelW = Math.max(centerPanelWidthPx, 304f * density);
                int wingBudget = Math.round((safeWidthPx - panelW) * 0.5f - 12f * density);
                maxW = Math.min(maxW, Math.max(minBubblePx, wingBudget));
            } else {
                int wingBudget4 = Math.round(safeWidthPx * 0.5f - seatW * 0.5f - 16f * density);
                maxW = Math.min(maxW, Math.max(minBubblePx, wingBudget4));
            }
        }
        return Math.min(maxW, screenBudget);
    }

    /** 손패 수에 맞춰 미니 팬에 그릴 실제 카드 장수를 제한한다. */
    public static int fanVisibleCards(int handCount, int maxFanCards) {
        return Math.max(0, Math.min(handCount, maxFanCards));
    }

    /** 손패가 많을 때 덱 두께 그림자 겹 수(0~2)를 계산한다. */
    public static int deckShadowLayers(int handCount) {
        if (handCount >= 24) return 2;
        if (handCount >= 15) return 1;
        return 0;
    }

    /**
     * 격리소 미니 카드들이 한 줄 최대 폭(maxRowWidthPx)을 넘지 않도록 왼쪽 마진(px)을 계산한다.
     * 여유가 있으면 gapPx를 유지하고, 초과하면 최소 가시 폭을 지키며 균등 겹침 음수 마진을 돌려준다.
     */
    public static int quarantineOverlapMarginPx(int chipCount, int slotWidthPx, int gapPx,
            int maxRowWidthPx, int minVisiblePx) {
        if (chipCount <= 1) return 0;
        int fullWidth = chipCount * slotWidthPx + (chipCount - 1) * gapPx;
        if (fullWidth <= maxRowWidthPx) return gapPx;
        int step = (int) Math.floor((double) (maxRowWidthPx - slotWidthPx) / (chipCount - 1));
        int clampedStep = Math.max(minVisiblePx, step);
        return Math.min(gapPx, clampedStep - slotWidthPx);
    }
}
