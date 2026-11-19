package com.viruspoker.ai.game;

import com.viruspoker.ai.model.AiJson;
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
    public static final long TALK_DURATION_MS = 3500;
    public static final long TALK_MAX_DURATION_MS = 5200;
    public static final long HUMAN_TALK_PROTECT_MS = 2500;
    private List<SeatInfo> seats = Collections.emptyList();
    private final Map<Integer, AiSeatInfo.ThinkingHint> hints = new HashMap<>();
    private final Map<Integer, Speech> speeches = new HashMap<>();

    private static final class Speech {
        final String text;
        final long shownAt;
        final long expiresAt;
        final boolean human;
        Speech(String text, long now, boolean human) {
            this.text = text;
            this.shownAt = now;
            this.human = human;
            // 글자 수에 맞춰 읽기 시간을 주되, 3.5~5.2초 내로 정리해 이전 턴 대사가 쌓이지 않게 한다.
            expiresAt = now + Math.min(TALK_MAX_DURATION_MS, Math.max(TALK_DURATION_MS,
                    2000L + text.codePointCount(0, text.length()) * 95L));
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
            if (!text.isEmpty()) {
                boolean isHuman = player < seats.size() && seats.get(player).ai == null;
                // 단일 포커스: 새 화자가 말하면 다른 좌석의 이전 대사는 정리한다.
                // 단, 사람 플레이어가 방금 보낸 대사는 최소 보호 시간(2.5초) 동안 유지한다.
                java.util.Iterator<Map.Entry<Integer, Speech>> it = speeches.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Integer, Speech> entry = it.next();
                    if (entry.getKey() == player) continue;
                    Speech existing = entry.getValue();
                    boolean keepHuman = existing.human
                            && now < existing.expiresAt
                            && (now - existing.shownAt) < HUMAN_TALK_PROTECT_MS;
                    if (!keepHuman) it.remove();
                }
                speeches.put(player, new Speech(text, now, isHuman));
            }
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
        if (!thinking(player)) return "";
        if (hint != null && !hint.hintText.isEmpty()) return hint.hintText;
        return "수를 읽는 중…";
    }

    public void clearTransient() { speeches.clear(); hints.clear(); }
}
