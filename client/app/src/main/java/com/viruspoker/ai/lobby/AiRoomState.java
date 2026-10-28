package com.viruspoker.ai.lobby;

import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiSeatInfo;
import java.util.List;
import java.util.Map;

/** 기존 방 정보와 함께 사용하는 AI 대기실 스냅샷. 최종 권한 판정은 서버가 한다. */
public final class AiRoomState {
    public final List<AiSeatInfo> seats;
    public final String host;
    public final boolean playing;
    public final boolean reveal;
    public final double estimatedWait;
    public final int maxPlayers;
    private final List<Map<String, Object>> members;

    public AiRoomState(Map<String, Object> room) {
        seats = AiSeatInfo.parseRoomAiSeats(room);
        members = AiJson.objList(room, "members");
        host = AiJson.str(room, "host", "");
        playing = "PLAYING".equals(AiJson.str(room, "state", ""));
        reveal = AiJson.bool(room, "reveal_to_spectators", false);
        estimatedWait = Math.max(0, AiJson.doubleVal(room, "estimated_wait_s", 0));
        maxPlayers = AiJson.intVal(room, "max_players", 6);
    }

    public boolean isSpectator(String sid) {
        for (Map<String, Object> m : members) {
            if (AiJson.str(m, "id", "").equals(sid)) return "spectator".equals(AiJson.str(m, "role", "player"));
        }
        return false;
    }

    public int playerCount() {
        int count = seats.size();
        for (Map<String, Object> m : members) {
            if (!"spectator".equals(AiJson.str(m, "role", "player"))) count++;
        }
        return count;
    }

    public int spectatorCount() { return members.size() + seats.size() - playerCount(); }
    public boolean canAdd() { return !playing && playerCount() < maxPlayers; }
    public boolean canStart(String sid) { return !playing && host.equals(sid) && playerCount() >= 2; }
    public boolean canEdit(String sid, AiSeatInfo seat) { return !playing && seat.owner.equals(sid); }
    public boolean canRemove(String sid, AiSeatInfo seat) {
        return !playing && (seat.owner.equals(sid) || host.equals(sid));
    }
}
