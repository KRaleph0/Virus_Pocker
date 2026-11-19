package com.viruspoker.ai.game;

/**
 * 인게임 말풍선 방향·최대 폭·정확한 배치 좌표(safeArea 기준 px)를 계산하는 순수 레이아웃 헬퍼.
 *
 * <p>핵심 원칙:
 * <ul>
 *   <li>상단 중앙(2·4인 0°) 및 3·5인 대각(315°/45°)은 좁은 천장 대신 좌/우 넓은 빈 공간에 배치해
 *       초상화·이름 침범을 구조적으로 차단한다.</li>
 *   <li>측면 좌석(270°/90°)과 6인 상단 중앙(0°), 내 명패(-1)는 슬림한 말풍선을 명패 위에 배치하되,
 *       천장에 밀려 얼굴을 침범할 경우 자동으로 여유 있는 측면으로 전환한다.</li>
 *   <li>화면 경계·HUD(상단 상태 줄·설정/관전 버튼) 회피로 가로/세로 시프트가 일어나더라도
 *       꼬리 위치 비율({@code tailFraction})은 항상 화자 명패 중심을 향하도록 보정한다.</li>
 * </ul>
 */
public final class SpeechBubblePlacement {
    public enum Side { ABOVE, RIGHT, LEFT }

    public static final class SlotSpec {
        public final Side side;
        public final int maxWidthPx;
        public final boolean allowDodgeRight;
        public final boolean allowDodgeLeft;

        public SlotSpec(Side side, int maxWidthPx) {
            this(side, maxWidthPx, true, true);
        }

        public SlotSpec(Side side, int maxWidthPx, boolean allowDodgeRight, boolean allowDodgeLeft) {
            this.side = side;
            this.maxWidthPx = maxWidthPx;
            this.allowDodgeRight = allowDodgeRight;
            this.allowDodgeLeft = allowDodgeLeft;
        }
    }

    public static final class Result {
        public final float x;
        public final float y;
        public final SpeechBubbleDrawable.Tail tail;
        public final float tailFraction;

        public Result(float x, float y, SpeechBubbleDrawable.Tail tail, float tailFraction) {
            this.x = x;
            this.y = y;
            this.tail = tail;
            this.tailFraction = tailFraction;
        }
    }

    private SpeechBubblePlacement() {
    }

    public static SpeechBubbleDrawable.Tail tailFor(Side side) {
        if (side == Side.RIGHT) return SpeechBubbleDrawable.Tail.LEFT;
        if (side == Side.LEFT) return SpeechBubbleDrawable.Tail.RIGHT;
        return SpeechBubbleDrawable.Tail.BOTTOM;
    }

    /** 측정 전 단계: 좌석 각도·인원수·주변 빈 공간을 기준으로 우선 방향과 최대 폭(px)을 정한다. */
    public static SlotSpec chooseSlot(
            float safeW, float safeH,
            float plateLeft, float plateTop, float plateRight, float plateBottom,
            int numPlayers, int seatAngle,
            float topLeftHudRight, float topLeftHudBottom,
            float topRightHudLeft, float topRightHudBottom,
            float density) {
        float d = Math.max(1f, density);
        float pad = 6f * d;
        float gap = 4f * d;
        float minW = 112f * d;
        float maxCap = Math.min(216f * d, Math.max(minW, safeW - pad * 2f));

        if (seatAngle < 0) {
            return new SlotSpec(Side.ABOVE, Math.round(Math.min(204f * d, maxCap)));
        }

        float rightFull = (safeW - pad) - (plateRight + gap);
        float rightBeforeHud = (topRightHudLeft > 0f ? topRightHudLeft - 6f * d : safeW - pad) - (plateRight + gap);
        float leftFull = (plateLeft - gap) - pad;
        float leftAfterHud = (plateLeft - gap) - (topLeftHudRight > 0f ? topLeftHudRight + 6f * d : pad);

        // 2·4인 상단 중앙(0°): 명패 오른쪽 넓은 하늘 우선 (우측이 좁으면 왼쪽)
        if (seatAngle == 0 && (numPlayers == 2 || numPlayers == 4)) {
            float preferMin = 132f * d;
            if (rightBeforeHud >= preferMin) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(rightBeforeHud, minW, maxCap)));
            }
            if (rightFull >= preferMin) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(rightFull, minW, maxCap)));
            }
            if (leftFull >= preferMin) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(leftFull, minW, maxCap)));
            }
            if (rightFull >= leftFull && rightFull >= minW) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(rightFull, minW, maxCap)));
            }
            if (leftFull >= minW) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(leftFull, minW, maxCap)));
            }
            return new SlotSpec(Side.ABOVE, Math.round(maxCap));
        }

        // 3·5인 상단 대각(315°/45°): 중앙 빈 하늘이 충분하면 안쪽, 좁으면 바깥쪽(형제 좌석 침범 금지)
        if (seatAngle == 315 && (numPlayers == 3 || numPlayers == 5)) {
            float siblingLeft = safeW - plateRight;
            float centerGap = siblingLeft - (plateRight + gap) - gap;
            float preferMin = 132f * d;
            if (centerGap >= preferMin) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(centerGap, minW, maxCap)), true, true);
            }
            if (leftFull >= 120f * d && leftFull >= centerGap) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(leftFull, minW, maxCap)), false, true);
            }
            if (centerGap >= minW) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(centerGap, minW, maxCap)), true, true);
            }
            if (leftFull >= 104f * d) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(leftFull, 104f * d, maxCap)), false, true);
            }
            return new SlotSpec(Side.ABOVE, Math.round(Math.min(196f * d, maxCap)), false, true);
        }
        if (seatAngle == 45 && (numPlayers == 3 || numPlayers == 5)) {
            float siblingRight = safeW - plateLeft;
            float centerGap = (plateLeft - gap) - siblingRight - gap;
            float preferMin = 132f * d;
            if (centerGap >= preferMin) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(centerGap, minW, maxCap)), true, true);
            }
            if (rightFull >= 120f * d && rightFull >= centerGap) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(rightFull, minW, maxCap)), true, false);
            }
            if (centerGap >= minW) {
                return new SlotSpec(Side.LEFT, Math.round(clamp(centerGap, minW, maxCap)), true, true);
            }
            if (rightFull >= 104f * d) {
                return new SlotSpec(Side.RIGHT, Math.round(clamp(rightFull, 104f * d, maxCap)), true, false);
            }
            return new SlotSpec(Side.ABOVE, Math.round(Math.min(196f * d, maxCap)), true, false);
        }

        // 6인 상단 3좌석: 315°는 바깥 왼쪽, 45°는 바깥 오른쪽, 0°는 슬림 상단 (단일 포커스로 넉넉한 폭 사용)
        if (numPlayers == 6) {
            if (seatAngle == 315) {
                if (leftFull >= 108f * d) {
                    return new SlotSpec(Side.LEFT, Math.round(clamp(leftFull, 108f * d, Math.min(196f * d, maxCap))),
                            false, true);
                }
                return new SlotSpec(Side.ABOVE, Math.round(Math.min(184f * d, maxCap)), false, true);
            }
            if (seatAngle == 45) {
                if (rightFull >= 108f * d) {
                    return new SlotSpec(Side.RIGHT, Math.round(clamp(rightFull, 108f * d, Math.min(196f * d, maxCap))),
                            true, false);
                }
                return new SlotSpec(Side.ABOVE, Math.round(Math.min(184f * d, maxCap)), true, false);
            }
            if (seatAngle == 0) {
                return new SlotSpec(Side.ABOVE, Math.round(Math.min(206f * d, maxCap)), false, false);
            }
        }

        // 좌우 측면(270°/90°) 및 기타: 명패 위 슬림 배치
        float wingCap = numPlayers >= 5 ? Math.min(192f * d, maxCap) : Math.min(208f * d, maxCap);
        return new SlotSpec(Side.ABOVE, Math.round(wingCap));
    }

    /** 측정 완료 후: 실제 말풍선 크기(bw, bh)로 safeArea 내 최종 위치와 꼬리 비율을 계산한다. */
    public static Result placeBubble(
            SlotSpec slot, float bw, float bh,
            float safeW, float safeH,
            float plateLeft, float plateTop, float plateRight, float plateBottom,
            int seatAngle, float myTurnClearancePx,
            float topLeftHudRight, float topLeftHudBottom,
            float topRightHudLeft, float topRightHudBottom,
            float density) {
        float d = Math.max(1f, density);
        float pad = 6f * d;
        float gap = 3f * d;
        float portraitY = plateTop + Math.min((plateBottom - plateTop) * 0.4f, 16f * d);
        float plateCenterX = (plateLeft + plateRight) * 0.5f;

        Side side = slot.side;

        // ABOVE로 배치할 때 천장에 막혀 자신의 초상화 위를 3dp 넘게 덮는다면 여유 있는 옆으로 자동 전환한다.
        if (side == Side.ABOVE && seatAngle >= 0) {
            float desiredY = plateTop - gap - bh;
            if (desiredY < pad && (pad + bh) > plateTop + 3f * d) {
                float rightAvail = slot.allowDodgeRight ? ((safeW - pad) - (plateRight + gap)) : 0f;
                float leftAvail = slot.allowDodgeLeft ? ((plateLeft - gap) - pad) : 0f;
                if (rightAvail >= bw || leftAvail >= bw) {
                    side = rightAvail >= leftAvail ? Side.RIGHT : Side.LEFT;
                } else if (Math.max(rightAvail, leftAvail) >= 104f * d) {
                    side = rightAvail >= leftAvail ? Side.RIGHT : Side.LEFT;
                }
            }
        }

        if (side == Side.RIGHT) {
            float x = plateRight + gap;
            if (x + bw > safeW - pad) {
                x = Math.max(pad, safeW - pad - bw);
            }
            float minY = pad;
            if (topRightHudLeft > 0f && x + bw > topRightHudLeft - 4f * d) {
                minY = Math.max(pad, topRightHudBottom + 4f * d);
            }
            float maxY = Math.max(minY, safeH - pad - bh);
            float y = clamp(portraitY - bh * 0.45f, minY, maxY);
            float frac = bh > 0f ? clamp((portraitY - y) / bh, 0.22f, 0.78f) : 0.5f;
            return new Result(x, y, SpeechBubbleDrawable.Tail.LEFT, frac);
        }

        if (side == Side.LEFT) {
            float x = plateLeft - gap - bw;
            if (x < pad) {
                x = pad;
            }
            float minY = pad;
            if (topLeftHudRight > 0f && x < topLeftHudRight + 4f * d) {
                minY = Math.max(pad, topLeftHudBottom + 4f * d);
            }
            float maxY = Math.max(minY, safeH - pad - bh);
            float y = clamp(portraitY - bh * 0.45f, minY, maxY);
            float frac = bh > 0f ? clamp((portraitY - y) / bh, 0.22f, 0.78f) : 0.5f;
            return new Result(x, y, SpeechBubbleDrawable.Tail.RIGHT, frac);
        }

        // ABOVE (Tail.BOTTOM)
        float bottomGap = seatAngle < 0 ? Math.max(4f * d, myTurnClearancePx) : gap;
        float maxY = Math.max(pad, safeH - pad - bh);
        float y = clamp(plateTop - bottomGap - bh, pad, maxY);

        float desiredX = seatAngle < 0 ? plateLeft : (plateCenterX - bw * 0.5f);
        float minX = pad;
        float maxX = Math.max(minX, safeW - pad - bw);
        // 상단 HUD(상태 캡슐·우측 톱니/관전 메뉴)와 세로가 겹치면 가로 회피
        if (y < topLeftHudBottom + 3f * d && topLeftHudRight > 0f) {
            float shiftedMin = topLeftHudRight + 4f * d;
            if (shiftedMin <= maxX && shiftedMin <= plateRight - 16f * d) {
                minX = Math.max(minX, shiftedMin);
            }
        }
        if (y < topRightHudBottom + 3f * d && topRightHudLeft > 0f) {
            float shiftedMax = topRightHudLeft - 4f * d - bw;
            if (shiftedMax >= minX && shiftedMax + bw >= plateLeft + 16f * d) {
                maxX = Math.min(maxX, shiftedMax);
            }
        }
        float x = clamp(desiredX, minX, maxX);
        float targetX = seatAngle < 0 ? (plateLeft + Math.min(bw * 0.35f, 36f * d)) : plateCenterX;
        float frac = bw > 0f ? clamp((targetX - x) / bw, 0.16f, 0.84f) : 0.5f;
        return new Result(x, y, SpeechBubbleDrawable.Tail.BOTTOM, frac);
    }

    private static float clamp(float v, float lo, float hi) {
        if (hi < lo) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
