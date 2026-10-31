package com.viruspoker.ai.stats;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 프레임워크 의존성이 없는 순수 Java 기기 AI 전적 집계 모듈 (4-8b).
 */
public final class AiStatsAggregator {

    public static final class ModelStatRow {
        public final String modelKey;
        public final String modelLabel;
        public final String iconKey;
        public final int matchCount;
        public final long bluffAttempts;
        public final long bluffSuccesses;
        public final long challengeAttempts;
        public final long challengeHits;
        public final Map<String, Integer> awards; // title -> count

        public ModelStatRow(
                String modelKey,
                String modelLabel,
                String iconKey,
                int matchCount,
                long bluffAttempts,
                long bluffSuccesses,
                long challengeAttempts,
                long challengeHits,
                Map<String, Integer> awards
        ) {
            this.modelKey = modelKey != null ? modelKey : "";
            this.modelLabel = modelLabel != null && !modelLabel.isEmpty() ? modelLabel : this.modelKey;
            this.iconKey = iconKey != null ? iconKey : "generic";
            this.matchCount = matchCount;
            this.bluffAttempts = bluffAttempts;
            this.bluffSuccesses = bluffSuccesses;
            this.challengeAttempts = challengeAttempts;
            this.challengeHits = challengeHits;
            this.awards = awards != null
                    ? Collections.unmodifiableMap(new LinkedHashMap<>(awards))
                    : Collections.emptyMap();
        }

        public String bluffSuccessRate() {
            if (bluffAttempts <= 0) return "—";
            long pct = Math.round((bluffSuccesses * 100.0) / bluffAttempts);
            return pct + "%";
        }

        public String challengeHitRate() {
            if (challengeAttempts <= 0) return "—";
            long pct = Math.round((challengeHits * 100.0) / challengeAttempts);
            return pct + "%";
        }
    }

    public static final class AiStatsSummary {
        public final int totalMatches;
        public final String topBluffer;
        public final String topChallenger;
        public final List<ModelStatRow> rows;

        public AiStatsSummary(
                int totalMatches,
                String topBluffer,
                String topChallenger,
                List<ModelStatRow> rows
        ) {
            this.totalMatches = totalMatches;
            this.topBluffer = topBluffer != null ? topBluffer : "아직 기록이 없습니다";
            this.topChallenger = topChallenger != null ? topChallenger : "아직 기록이 없습니다";
            this.rows = rows != null
                    ? Collections.unmodifiableList(new ArrayList<>(rows))
                    : Collections.emptyList();
        }

        public boolean isEmpty() {
            return totalMatches <= 0 || rows.isEmpty();
        }
    }

    private static final class MutableModelAccumulator {
        final String modelKey;
        String modelLabel;
        String iconKey;
        int matchCount = 0;
        long bluffAttempts = 0;
        long bluffSuccesses = 0;
        long challengeAttempts = 0;
        long challengeHits = 0;
        final Map<String, Integer> awards = new LinkedHashMap<>();

        MutableModelAccumulator(String modelKey, String modelLabel, String iconKey) {
            this.modelKey = modelKey;
            this.modelLabel = modelLabel;
            this.iconKey = iconKey;
        }

        void addMatchStats(long bluffAtt, long bluffSucc, long chalAtt, long chalHits) {
            this.bluffAttempts += Math.max(0, bluffAtt);
            this.bluffSuccesses += Math.min(Math.max(0, bluffSucc), Math.max(0, bluffAtt));
            this.challengeAttempts += Math.max(0, chalAtt);
            this.challengeHits += Math.min(Math.max(0, chalHits), Math.max(0, chalAtt));
        }

        void addAward(String title) {
            if (title == null || title.trim().isEmpty()) return;
            awards.put(title, awards.getOrDefault(title, 0) + 1);
        }

        ModelStatRow toRow() {
            return new ModelStatRow(
                    modelKey, modelLabel, iconKey, matchCount,
                    bluffAttempts, bluffSuccesses, challengeAttempts, challengeHits, awards
            );
        }
    }

    private AiStatsAggregator() {
    }

    /**
     * 저장된 정규화 경기 결과 목록을 받아 누적 요약 전적을 계산한다.
     *
     * @param payloads 저장된 경기 결과 목록 (중복 result_id는 최초 1회만 반영)
     * @return 누적 전적 요약 불변 객체
     */
    public static AiStatsSummary aggregate(List<AiStatsPayload> payloads) {
        if (payloads == null || payloads.isEmpty()) {
            return new AiStatsSummary(0, "아직 기록이 없습니다", "아직 기록이 없습니다", Collections.emptyList());
        }

        Set<String> seenResultIds = new HashSet<>();
        Map<String, MutableModelAccumulator> modelMap = new HashMap<>();

        for (AiStatsPayload payload : payloads) {
            if (payload == null || payload.resultId == null || payload.resultId.trim().isEmpty()) {
                continue;
            }
            if (!seenResultIds.add(payload.resultId)) {
                // 이미 반영된 경기 ID는 건너뛴다
                continue;
            }

            // 한 판 내에서 등장한 모델 집합 추적 (matchCount 1회 증가용)
            Set<String> modelsInThisMatch = new HashSet<>();

            for (AiStatsPayload.SeatRecord sr : payload.seatRecords) {
                if (sr == null || sr.modelKey == null || sr.modelKey.trim().isEmpty()) {
                    continue;
                }
                MutableModelAccumulator acc = modelMap.get(sr.modelKey);
                if (acc == null) {
                    acc = new MutableModelAccumulator(sr.modelKey, sr.modelLabel, sr.iconKey);
                    modelMap.put(sr.modelKey, acc);
                } else {
                    // 최신 라벨 및 아이콘이 있으면 갱신
                    if (sr.modelLabel != null && !sr.modelLabel.isEmpty()) acc.modelLabel = sr.modelLabel;
                    if (sr.iconKey != null && !sr.iconKey.isEmpty() && !"generic".equals(sr.iconKey)) acc.iconKey = sr.iconKey;
                }

                if (modelsInThisMatch.add(sr.modelKey)) {
                    acc.matchCount++;
                }

                acc.addMatchStats(sr.bluffAttempts, sr.bluffSuccesses, sr.challengeAttempts, sr.challengeHits);
            }

            // 칭호 반영
            for (AiStatsPayload.AwardRecord ar : payload.awardRecords) {
                if (ar == null || ar.modelKey == null || ar.modelKey.trim().isEmpty()) {
                    continue;
                }
                MutableModelAccumulator acc = modelMap.get(ar.modelKey);
                if (acc != null) {
                    acc.addAward(ar.title);
                }
            }
        }

        int totalMatches = seenResultIds.size();
        if (totalMatches <= 0 || modelMap.isEmpty()) {
            return new AiStatsSummary(0, "아직 기록이 없습니다", "아직 기록이 없습니다", Collections.emptyList());
        }

        List<ModelStatRow> rows = new ArrayList<>();
        for (MutableModelAccumulator acc : modelMap.values()) {
            rows.add(acc.toRow());
        }

        // 정렬: 참가 경기 수 내림차순 -> 모델 키 오름차순
        rows.sort(Comparator.comparingInt((ModelStatRow r) -> r.matchCount).reversed()
                .thenComparing(r -> r.modelKey));

        String topBluffer = calculateTopRanker(rows, r -> r.bluffSuccesses, "회");
        String topChallenger = calculateTopRanker(rows, r -> r.challengeHits, "회");

        return new AiStatsSummary(totalMatches, topBluffer, topChallenger, rows);
    }

    private interface ValueExtractor {
        long extract(ModelStatRow row);
    }

    private static String calculateTopRanker(List<ModelStatRow> rows, ValueExtractor extractor, String unit) {
        long maxVal = 0;
        for (ModelStatRow r : rows) {
            long val = extractor.extract(r);
            if (val > maxVal) {
                maxVal = val;
            }
        }

        if (maxVal <= 0) {
            return "아직 기록이 없습니다";
        }

        List<String> topLabels = new ArrayList<>();
        for (ModelStatRow r : rows) {
            if (extractor.extract(r) == maxVal) {
                topLabels.add(r.modelLabel);
            }
        }

        if (topLabels.size() == 1) {
            return String.format(Locale.ROOT, "%s (%d%s)", topLabels.get(0), maxVal, unit);
        } else {
            return String.format(Locale.ROOT, "공동 1위 %d종 (%d%s): %s",
                    topLabels.size(), maxVal, unit, String.join(", ", topLabels));
        }
    }
}
