package com.viruspoker.ai.game;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiPersona;
import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.SeatInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 공개 좌석 프로필과 일시적 대사만 관리한다. 손패·관전자 속마음은 저장하지 않는다. */
public final class InGamePresentation {
    public static final long TALK_DURATION_MS = 8000;
    private List<SeatInfo> seats = Collections.emptyList();
    private final Map<Integer, AiSeatInfo.ThinkingHint> hints = new HashMap<>();
    private final Map<Integer, Speech> speeches = new HashMap<>();

    private static final class Speech {
        final String text;
        final long expiresAt;
        Speech(String text, long now) {
            this.text = text;
            // 긴 대사에는 읽기 시간을 더 주되, 이전 턴 대사가 오래 남지는 않게 한다.
            expiresAt = now + Math.min(12000, Math.max(TALK_DURATION_MS,
                    3000L + text.codePointCount(0, text.length()) * 120L));
        }
    }

    public void setSeats(List<SeatInfo> incoming) {
        for (int i = 0; i < seats.size(); i++) {
            if (i >= incoming.size() || !seats.get(i).id.equals(incoming.get(i).id)) speeches.remove(i);
        }
        seats = new ArrayList<>(incoming);
        hints.clear();
        for (int i = 0; i < seats.size(); i++) {
            AiSeatInfo ai = seats.get(i).ai;
            if (ai != null) hints.put(i, new AiSeatInfo.ThinkingHint(ai.status,
                    ai.thinkingHint == null ? "" : ai.thinkingHint.hintCode,
                    ai.isThinking() ? ai.activeThinkingText() : ""));
        }
    }

    /** TALK/AI_STATUS는 game_state가 뒤따르지 않아도 즉시 반영한다. */
    public boolean onEvent(GameEvent event, long now) {
        if (!"TALK".equals(event.kind) && !"AI_STATUS".equals(event.kind)
                && !"AI_REASONING_CHANGED".equals(event.kind)) return false;
        int player = AiJson.intVal(event.data, "player", -1);
        if (player < 0 || player >= 6 || (!seats.isEmpty() && player >= seats.size())) return true;
        if ("TALK".equals(event.kind)) {
            String text = AiJson.str(event.data, "text", "").trim();
            if (!text.isEmpty()) speeches.put(player, new Speech(text, now));
        } else if ("AI_STATUS".equals(event.kind)) {
            AiSeatInfo ai = ai(player);
            if (ai != null && ai.aiId.equals(AiJson.str(event.data, "ai_id", ""))) {
                hints.put(player, AiSeatInfo.ThinkingHint.fromMap(event.data));
            }
        }
        // 페르소나 변경은 뒤따르는 서버 seats 스냅샷을 정답으로 삼는다.
        return true;
    }

    public AiSeatInfo ai(int player) {
        return player >= 0 && player < seats.size() ? seats.get(player).ai : null;
    }

    public String speech(int player, long now) {
        Speech speech = speeches.get(player);
        if (speech == null) return "";
        if (now >= speech.expiresAt) { speeches.remove(player); return ""; }
        return speech.text;
    }

    public String status(int player) {
        AiSeatInfo.ThinkingHint hint = hints.get(player);
        return hint == null ? "READY" : hint.status;
    }

    public boolean thinking(int player) {
        return "THINKING".equals(status(player)) || "WAITING_LIMIT".equals(status(player));
    }

    public String hint(int player) {
        AiSeatInfo.ThinkingHint hint = hints.get(player);
        if ("FALLBACK".equals(status(player))) return "규칙 봇이 대신 진행 중";
        if (!thinking(player)) return "";
        if (hint != null && !hint.hintText.isEmpty()) return hint.hintText;
        return "WAITING_LIMIT".equals(status(player)) ? "호출 간격 조절 중…" : "AI 생각 중…";
    }

    public void clearTransient() { speeches.clear(); hints.clear(); }

    /** 공개 방 스냅샷의 소유자 ID로 확인한다. 방장이어도 다른 사람의 AI는 수정하지 않는다. */
    public static boolean canEditPersona(String sessionId, AiSeatInfo ai, Map<String, Object> room) {
        if (sessionId == null || ai == null || room == null || !"PLAYING".equals(AiJson.str(room, "state", ""))) return false;
        for (AiSeatInfo seat : AiSeatInfo.parseRoomAiSeats(room)) {
            if (seat.aiId.equals(ai.aiId)) return sessionId.equals(seat.owner);
        }
        return false;
    }

    public static String personaMessage(AiSeatInfo ai, AiPersona persona) {
        return AiProtocolMessages.updateAiSeat(ai.aiId, null, persona, null, null);
    }
}
