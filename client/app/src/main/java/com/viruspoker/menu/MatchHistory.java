package com.viruspoker.menu;

import com.viruspoker.game.EventText;
import com.viruspoker.model.Virus;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 프로필 최근 5판 전적 모델·파서·표시 포맷터.
 * 서버 {@code welcome.account.recent_matches} / {@code profile.recent_matches}를 파싱하며,
 * 구버전 서버에서 필드가 생략되어도 안전하게 빈 목록을 반환한다.
 */
public final class MatchHistory {
    private MatchHistory() {
    }

    /** 카드·상세 창에 표시하는 캐주얼 배지(OP.GG 훈장 필 모티브). */
    public static final class Badge {
        public final String label;
        public final int color;

        public Badge(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    /** 경기 참가자 1명의 종료 시점 스냅샷. */
    public static final class Participant {
        public final int seat;
        public final String nickname;
        public final boolean npc;
        public final String npcId;
        public final String npcTrait;
        public final boolean leftBot;
        public final int handCount;
        public final Map<Virus, Integer> quarantine;
        public final List<String> awards;

        public Participant(int seat, String nickname, boolean npc, String npcId, String npcTrait,
                           boolean leftBot, int handCount, Map<Virus, Integer> quarantine, List<String> awards) {
            this.seat = seat;
            this.nickname = nickname;
            this.npc = npc;
            this.npcId = npcId;
            this.npcTrait = npcTrait;
            this.leftBot = leftBot;
            this.handCount = Math.max(0, handCount);
            this.quarantine = Collections.unmodifiableMap(quarantine);
            this.awards = Collections.unmodifiableList(awards);
        }

        public int totalQuarantineCards() {
            int sum = 0;
            for (Integer c : quarantine.values()) {
                if (c != null && c > 0) sum += c;
            }
            return sum;
        }

        public int maxSameVirusCount() {
            int max = 0;
            for (Integer c : quarantine.values()) {
                if (c != null && c > max) max = c;
            }
            return max;
        }

        public int distinctVirusCount() {
            int count = 0;
            for (Integer c : quarantine.values()) {
                if (c != null && c > 0) count++;
            }
            return count;
        }
    }

    /** 최근 경기 1판 기록. */
    public static final class Record {
        public final String matchId;
        public final long playedAtSec;
        public final int durationSec;
        public final String roomName;
        public final int numPlayers;
        public final int turns;
        public final boolean exploits;
        public final int mySeat;
        public final boolean won;
        public final int loserSeat;
        public final String lossReason;
        public final List<Participant> participants;

        public Record(String matchId, long playedAtSec, int durationSec, String roomName,
                      int numPlayers, int turns, boolean exploits, int mySeat, boolean won,
                      int loserSeat, String lossReason, List<Participant> participants) {
            this.matchId = matchId;
            this.playedAtSec = playedAtSec;
            this.durationSec = Math.max(0, durationSec);
            this.roomName = roomName == null ? "" : roomName;
            this.numPlayers = numPlayers > 0 ? numPlayers : participants.size();
            this.turns = Math.max(0, turns);
            this.exploits = exploits;
            this.mySeat = mySeat;
            this.won = won;
            this.loserSeat = loserSeat;
            this.lossReason = lossReason == null ? "" : lossReason;
            this.participants = Collections.unmodifiableList(participants);
        }

        public Participant participantAt(int seat) {
            for (Participant p : participants) {
                if (p.seat == seat) return p;
            }
            return null;
        }

        public Participant me() {
            return participantAt(mySeat);
        }

        public Participant loser() {
            return participantAt(loserSeat);
        }

        /** 사람 1명 + NPC만 참가한 판이면 "NPC 대전 · N인", 사람 2명 이상이면 "온라인 · N인". */
        public String modeLabel() {
            int humans = 0;
            int npcs = 0;
            for (Participant p : participants) {
                if (p.npc) npcs++;
                else humans++;
            }
            String prefix = (humans <= 1 && npcs > 0) ? "NPC 대전" : "온라인";
            return prefix + " · " + numPlayers + "인";
        }

        /** 같은 바이러스 4장 패배 시 4장 이상 쌓인 치명 바이러스를 추론한다. */
        public Virus lethalVirus() {
            if (!"SAME_VIRUS".equals(lossReason)) return null;
            Participant loser = loser();
            if (loser == null) return null;
            Virus best = null;
            int bestCount = 0;
            for (Virus v : Virus.values()) {
                Integer c = loser.quarantine.get(v);
                if (c != null && c >= 4 && c > bestCount) {
                    bestCount = c;
                    best = v;
                }
            }
            return best;
        }

        /** 패배 사유 한 줄(치명 바이러스가 확인되면 괄호로 병기). */
        public String detailedLossReason() {
            String base = EventText.lossReason(lossReason);
            Virus lethal = lethalVirus();
            if (lethal != null) return base + " (" + lethal.displayName + ")";
            return base;
        }

        /** 전적 카드에 표시할 짧은 패배 사유 라벨. */
        public String shortLossReason() {
            switch (lossReason) {
                case "SAME_VIRUS": return "4장";
                case "HIGHLANDER": return "하이랜더";
                case "NO_CARDS": return "카드없음";
                case "SURRENDER": return "항복";
                default: return EventText.lossReason(lossReason);
            }
        }

        /** 카드 하단에 붙는 캐주얼 필 배지 (최대 3개). 패배 사유는 우상단 칩에 이미 표시하므로 중복하지 않는다. */
        public List<Badge> casualBadges() {
            List<Badge> out = new ArrayList<>();
            if (exploits) {
                out.add(new Badge("EX", 0xFFB388FF));
            }
            Participant me = me();
            if (won && me != null) {
                if (me.totalQuarantineCards() == 0) {
                    out.add(new Badge("무감염", 0xFF69F0AE));
                } else if (me.maxSameVirusCount() >= 3 || me.distinctVirusCount() >= 6) {
                    out.add(new Badge("아슬아슬", 0xFFFFD54F));
                }
            }
            return out;
        }

        /** 소요 시간 포맷 (예: "3분 20초", "45초", "1분"). */
        public String durationLabel() {
            return formatDuration(durationSec);
        }
    }

    /** 계정 프로필 JSON에서 최근 전적 목록을 안전하게 파싱한다. */
    public static List<Record> parseAccount(JSONObject account) {
        if (account == null) return Collections.emptyList();
        return parseArray(account.optJSONArray("recent_matches"));
    }

    public static List<Record> parseArray(JSONArray arr) {
        if (arr == null || arr.length() == 0) return Collections.emptyList();
        List<Record> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            List<Participant> participants = parseParticipants(obj.optJSONArray("participants"));
            out.add(new Record(
                    obj.optString("match_id", ""),
                    obj.optLong("played_at", 0L),
                    obj.optInt("duration_s", 0),
                    obj.optString("room_name", ""),
                    obj.optInt("num_players", participants.size()),
                    obj.optInt("turns", 0),
                    obj.optBoolean("exploits", true),
                    obj.optInt("my_seat", -1),
                    obj.optBoolean("won", false),
                    obj.optInt("loser_seat", -1),
                    obj.optString("loss_reason", ""),
                    participants
            ));
        }
        return out;
    }

    private static List<Participant> parseParticipants(JSONArray arr) {
        if (arr == null || arr.length() == 0) return Collections.emptyList();
        List<Participant> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            Map<Virus, Integer> quarantine = new EnumMap<>(Virus.class);
            JSONObject qObj = p.optJSONObject("quarantine");
            if (qObj != null) {
                Iterator<String> keys = qObj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    int cnt = qObj.optInt(k, 0);
                    if (cnt <= 0) continue;
                    try {
                        quarantine.put(Virus.valueOf(k), cnt);
                    } catch (IllegalArgumentException ignored) {
                        // 알 수 없는 바이러스 키는 무시
                    }
                }
            }
            List<String> awards = new ArrayList<>();
            JSONArray aArr = p.optJSONArray("awards");
            if (aArr != null) {
                for (int j = 0; j < aArr.length(); j++) {
                    String title = aArr.optString(j, "").trim();
                    if (!title.isEmpty()) awards.add(title);
                }
            }
            String kind = p.optString("kind", "human");
            String npcId = optNullableString(p, "npc_id");
            String npcTrait = optNullableString(p, "npc_trait");
            boolean npc = "npc".equals(kind) || (npcId != null && !npcId.isEmpty());
            out.add(new Participant(
                    p.optInt("seat", i),
                    p.optString("nickname", "플레이어"),
                    npc,
                    npcId,
                    npcTrait,
                    p.optBoolean("left_bot", false),
                    p.optInt("hand_count", 0),
                    quarantine,
                    awards
            ));
        }
        return out;
    }

    private static String optNullableString(JSONObject obj, String key) {
        if (obj.isNull(key)) return null;
        String val = obj.optString(key, "");
        return val.isEmpty() ? null : val;
    }

    /** 경과 시각을 한국어 상대 시간으로 바꾼다 (예: "방금 전", "12분 전", "3시간 전", "어제", "11/22"). */
    public static String relativeTime(long playedAtSec, long nowEpochSec) {
        if (playedAtSec <= 0L) return "";
        long diff = Math.max(0L, nowEpochSec - playedAtSec);
        if (diff < 60L) return "방금 전";
        long mins = diff / 60L;
        if (mins < 60L) return mins + "분 전";
        long hours = mins / 60L;
        if (hours < 24L) return hours + "시간 전";
        long days = hours / 24L;
        if (days == 1L) return "어제";
        if (days < 7L) return days + "일 전";
        SimpleDateFormat fmt = new SimpleDateFormat("M/d", Locale.KOREA);
        return fmt.format(new Date(playedAtSec * 1000L));
    }

    /** 상세 창용 절대 시각 포맷 ("yyyy.MM.dd HH:mm"). */
    public static String formatDateTime(long playedAtSec) {
        if (playedAtSec <= 0L) return "";
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA);
        return fmt.format(new Date(playedAtSec * 1000L));
    }

    /** 플레이 시간 포맷. */
    public static String formatDuration(int durationSec) {
        int s = Math.max(0, durationSec);
        int m = s / 60;
        int rem = s % 60;
        if (m <= 0) return rem + "초";
        if (rem == 0) return m + "분";
        return m + "분 " + rem + "초";
    }

    /** 최근 목록의 승수·패수 합계 [wins, losses]. */
    public static int[] countWinLoss(List<Record> records) {
        int wins = 0;
        int losses = 0;
        if (records != null) {
            for (Record r : records) {
                if (r.won) wins++;
                else losses++;
            }
        }
        return new int[]{wins, losses};
    }
}
