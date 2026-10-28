package com.viruspoker.ai.spectator;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.SpectatorStateView;
import com.viruspoker.model.GameEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** 서버 진행과 분리된 관전 재생. 큐가 길어지거나 공개가 해제되면 최신 상태로 복구한다. */
public final class SpectatorPlayback {
    public static final long READING_MS = 2500;
    public static final int MAX_PENDING = 12;
    public static final class Frame {
        public final SpectatorStateView state;
        private final List<GameEvent> events;
        public long shownAt;
        private Frame(SpectatorStateView state, List<GameEvent> events) {
            this.state = state;
            this.events = new ArrayList<>(events);
        }
        public List<GameEvent> events() { return new ArrayList<>(events); }
    }
    private final ArrayDeque<Frame> queue = new ArrayDeque<>();
    private final List<GameEvent> pendingEvents = new ArrayList<>();
    private Frame current;
    private Frame latest;
    private int revision;
    private int followed;
    private boolean resynced;

    public Frame current() { return current; }
    public int revision() { return revision; }
    public int pendingCount() { return queue.size(); }
    public int followed() { return followed; }
    public boolean resynced() { return resynced; }
    public void follow(int seat) {
        if (current != null && seat >= 0 && seat < current.state.players.size()) { followed = seat; revision++; }
    }
    public void event(GameEvent event, long now) {
        // 관전 화면에서는 비공개 개별 이벤트를 사용하지 않는다. 공개 스냅샷만 참조한다.
        if (event.visibleTo != null || "CARD_PEEKED".equals(event.kind) || "EXPLOIT_RECEIVED".equals(event.kind)) return;
        boolean actionPending = false;
        for (GameEvent pending : pendingEvents) {
            if (!"TALK".equals(pending.kind) && !"AI_STATUS".equals(pending.kind)
                    && !"AI_REASONING_CHANGED".equals(pending.kind)) actionPending = true;
        }
        if (!actionPending && latest != null && ("TALK".equals(event.kind) || "AI_STATUS".equals(event.kind))) {
            if (latest.events.size() == 32) latest.events.remove(0);
            latest.events.add(event);
            if (latest == current) {
                if ("TALK".equals(event.kind)) current.shownAt = now;
                revision++;
            }
            return;
        }
        // 상태 이벤트는 다음 스냅샷보다 우선하지 않는다. 행동에 딸린 대사만 다음 장면으로 넘긴다.
        if ("AI_STATUS".equals(event.kind)) return;
        if (pendingEvents.size() == 32) pendingEvents.remove(0);
        pendingEvents.add(event);
    }
    public void offer(SpectatorStateView state, long now) {
        if (latest != null && state.seq < latest.state.seq) return;
        Frame next = new Frame(state, pendingEvents);
        pendingEvents.clear();
        if (current == null || (latest != null && latest.state.reveal != state.reveal)) {
            queue.clear(); latest = next; show(next, now); return;
        }
        if (state.seq == latest.state.seq) {
            List<GameEvent> merged = latest.events();
            merged.removeIf(event -> "AI_STATUS".equals(event.kind));
            merged.addAll(next.events);
            if (merged.size() > 32) merged = merged.subList(merged.size() - 32, merged.size());
            next = new Frame(state, merged);
            if (queue.isEmpty()) { next.shownAt = current.shownAt; current = next; revision++; }
            else { queue.removeLast(); queue.addLast(next); }
            latest = next;
            return;
        }
        latest = next;
        queue.addLast(next);
        if (queue.size() > MAX_PENDING) { jumpToLive(now); resynced = true; }
        else tick(now);
    }
    public void tick(long now) {
        if (current != null && !queue.isEmpty() && now - current.shownAt >= READING_MS) show(queue.removeFirst(), now);
    }
    public void jumpToLive(long now) {
        queue.clear(); pendingEvents.clear();
        if (latest != null) { latest = new Frame(latest.state, new ArrayList<>()); show(latest, now); }
    }
    public void reset() {
        queue.clear(); pendingEvents.clear(); current = latest = null; resynced = false; revision++;
    }
    private void show(Frame frame, long now) {
        current = frame; current.shownAt = now;
        if (followed >= frame.state.players.size()) followed = 0;
        revision++;
    }
    public String speech(int seat, long now) {
        if (current == null || now - current.shownAt >= 4500) return "";
        String speech = "";
        for (GameEvent event : current.events) if ("TALK".equals(event.kind)
                && AiJson.intVal(event.data, "player", -1) == seat) speech = AiJson.str(event.data, "text", "");
        return speech;
    }

    public String hint(int seat) {
        if (current == null || current.state.phase == com.viruspoker.model.Phase.GAME_OVER
                || seat < 0 || seat >= current.state.aiSeats.size()) return "";
        AiSeatInfo ai = current.state.aiSeats.get(seat);
        if (ai == null) return "";
        String hint = ai.isFallback() ? "규칙 봇이 대신 진행 중" : ai.isThinking() ? ai.activeThinkingText() : "";
        for (GameEvent event : current.events) {
            if (!"AI_STATUS".equals(event.kind) || AiJson.intVal(event.data, "player", -1) != seat
                    || !ai.aiId.equals(AiJson.str(event.data, "ai_id", ""))) continue;
            String status = AiJson.str(event.data, "status", "READY");
            switch (status) {
                case "THINKING": hint = AiJson.str(event.data, "hint_text", "AI 생각 중…"); break;
                case "WAITING_LIMIT": hint = AiJson.str(event.data, "hint_text", "호출 간격 조절 중…"); break;
                case "FALLBACK": hint = "규칙 봇이 대신 진행 중"; break;
                default: hint = ""; break;
            }
        }
        return hint;
    }
}
