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

    /** 프로필 좌측 "수집한 칭호" 항목 (칭호 코드·이름·누적 획득 횟수·대표 색상). */
    public static final class AwardCount {
        public final String code;
        public final String title;
        public final int count;
        public final int color;

        public AwardCount(String code, String title, int count, int color) {
            this.code = code;
            this.title = title;
            this.count = Math.max(0, count);
            this.color = color;
        }
    }

    private static final String[][] CANONICAL_AWARDS = {
            {"BEST_BLUFFER", "오늘의 사기꾼"},
            {"SHARP_DETECTIVE", "거짓말 탐지기"},
            {"POKER_FACE", "무결점 포커페이스"},
            {"IRON_DEFENSE", "철벽 방어"},
            {"FINISHER", "결정타"},
    };

    /** 칭호 코드 또는 한글 칭호명에 대응하는 포인트 색상을 돌려준다. */
    public static int awardColor(String codeOrTitle) {
        if ("SHARP_DETECTIVE".equals(codeOrTitle) || "거짓말 탐지기".equals(codeOrTitle)) return 0xFF4FC3F7;
        if ("POKER_FACE".equals(codeOrTitle) || "무결점 포커페이스".equals(codeOrTitle)) return 0xFFCE93D8;
        if ("IRON_DEFENSE".equals(codeOrTitle) || "철벽 방어".equals(codeOrTitle)) return 0xFF69F0AE;
        if ("FINISHER".equals(codeOrTitle) || "결정타".equals(codeOrTitle)) return 0xFFFF7043;
        return 0xFFFFD54F;
    }

    /** 계정 프로필 JSON에서 5종 대표 칭호의 누적 획득 횟수를 고정 순서로 파싱한다. */
    public static List<AwardCount> parseAwards(JSONObject account) {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> titles = new java.util.LinkedHashMap<>();
        if (account != null) {
            JSONArray arr = account.optJSONArray("awards");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    String code = obj.optString("code", "").trim();
                    String title = obj.optString("title", "").trim();
                    int cnt = obj.optInt("count", 0);
                    if (!code.isEmpty() && cnt > 0) {
                        counts.put(code, cnt);
                        if (!title.isEmpty()) titles.put(code, title);
                    }
                }
            }
        }
        List<AwardCount> out = new ArrayList<>();
        for (String[] def : CANONICAL_AWARDS) {
            String code = def[0];
            String title = titles.containsKey(code) ? titles.get(code) : def[1];
            Integer cnt = counts.remove(code);
            out.add(new AwardCount(code, title, cnt == null ? 0 : cnt, awardColor(code)));
        }
        for (Map.Entry<String, Integer> extra : counts.entrySet()) {
            String code = extra.getKey();
            String title = titles.containsKey(code) ? titles.get(code) : code;
            out.add(new AwardCount(code, title, extra.getValue(), awardColor(code)));
        }
        return out;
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
        public final int bluffAttempts;
        public final int bluffSuccesses;
        public final int challengeAttempts;
        public final int challengeHits;
        public final int mindgameAttempts;
        public final int mindgameSuccesses;
        public final int declareAttempts;
        public final int declareHits;

        public Participant(int seat, String nickname, boolean npc, String npcId, String npcTrait,
                           boolean leftBot, int handCount, Map<Virus, Integer> quarantine, List<String> awards) {
            this(seat, nickname, npc, npcId, npcTrait, leftBot, handCount, quarantine, awards,
                    0, 0, 0, 0, 0, 0, 0, 0);
        }

        public Participant(int seat, String nickname, boolean npc, String npcId, String npcTrait,
                           boolean leftBot, int handCount, Map<Virus, Integer> quarantine, List<String> awards,
                           int bluffAttempts, int bluffSuccesses, int challengeAttempts, int challengeHits) {
            this(seat, nickname, npc, npcId, npcTrait, leftBot, handCount, quarantine, awards,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits);
        }

        public Participant(int seat, String nickname, boolean npc, String npcId, String npcTrait,
                           boolean leftBot, int handCount, Map<Virus, Integer> quarantine, List<String> awards,
                           int bluffAttempts, int bluffSuccesses, int challengeAttempts, int challengeHits,
                           int mindgameAttempts, int mindgameSuccesses, int declareAttempts, int declareHits) {
            this.seat = seat;
            this.nickname = nickname;
            this.npc = npc;
            this.npcId = npcId;
            this.npcTrait = npcTrait;
            this.leftBot = leftBot;
            this.handCount = Math.max(0, handCount);
            this.quarantine = Collections.unmodifiableMap(quarantine);
            this.awards = Collections.unmodifiableList(awards);
            this.bluffAttempts = Math.max(0, bluffAttempts);
            this.bluffSuccesses = Math.max(0, bluffSuccesses);
            this.challengeAttempts = Math.max(0, challengeAttempts);
            this.challengeHits = Math.max(0, challengeHits);
            this.mindgameAttempts = Math.max(0, mindgameAttempts);
            this.mindgameSuccesses = Math.max(0, mindgameSuccesses);
            this.declareAttempts = Math.max(0, declareAttempts);
            this.declareHits = Math.max(0, declareHits);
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

        /** 카드 하단에 붙는 캐주얼 필 배지 (최대 2개, 한글 칭호 겹침·압축 방지). 본인이 획득한 칭호를 최우선으로 표시한다. */
        public List<Badge> casualBadges() {
            List<Badge> out = new ArrayList<>();
            Participant me = me();
            if (me != null && !me.awards.isEmpty()) {
                String first = me.awards.get(0);
                out.add(new Badge("★ " + first, awardColor(first)));
                if (me.awards.size() == 2) {
                    String second = me.awards.get(1);
                    // 두 칭호 모두 짧으면 둘 다, 매우 길면 +1 요약으로 잘림을 방지한다.
                    if (first.length() + second.length() <= 16) {
                        out.add(new Badge("★ " + second, awardColor(second)));
                    } else {
                        out.add(new Badge("칭호 +1", 0xFFFFD54F));
                    }
                    return out;
                } else if (me.awards.size() > 2) {
                    out.add(new Badge("칭호 +" + (me.awards.size() - 1), 0xFFFFD54F));
                    return out;
                }
                if (exploits) {
                    out.add(new Badge("EX", 0xFFB388FF));
                }
                return out;
            }
            if (exploits) {
                out.add(new Badge("EX", 0xFFB388FF));
            }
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
            int bluffAttempts = p.optInt("bluff_attempts", 0);
            int bluffSuccesses = p.optInt("bluff_successes", 0);
            int challengeAttempts = p.optInt("challenge_attempts", 0);
            int challengeHits = p.optInt("challenge_hits", 0);
            int mindgameAttempts = p.has("mindgame_attempts") ? p.optInt("mindgame_attempts", 0) : bluffAttempts;
            int mindgameSuccesses = p.has("mindgame_successes") ? p.optInt("mindgame_successes", 0) : bluffSuccesses;
            int declareAttempts = p.has("declare_attempts") ? p.optInt("declare_attempts", 0) : challengeAttempts;
            int declareHits = p.has("declare_hits") ? p.optInt("declare_hits", 0) : challengeHits;
            out.add(new Participant(
                    p.optInt("seat", i),
                    p.optString("nickname", "플레이어"),
                    npc,
                    npcId,
                    npcTrait,
                    p.optBoolean("left_bot", false),
                    p.optInt("hand_count", 0),
                    quarantine,
                    awards,
                    bluffAttempts,
                    bluffSuccesses,
                    challengeAttempts,
                    challengeHits,
                    mindgameAttempts,
                    mindgameSuccesses,
                    declareAttempts,
                    declareHits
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
