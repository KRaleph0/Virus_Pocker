package com.viruspoker.ai.stats;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;

import com.viruspoker.ai.model.AiJson;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SQLite 기반 기기 전용 AI 경기 결과 영속 저장소 (4-8b).
 * PRIMARY KEY를 통한 영구 중복 방지 및 단일 스레드 비동기 I/O를 제공한다.
 */
public final class AiStatsStore extends SQLiteOpenHelper {

    public interface Callback<T> {
        void onResult(T result);
        void onError(Throwable error);
    }

    public interface Listener {
        void onStatsUpdated();
    }

    private static final String DB_NAME = "vp_ai_stats.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE_HISTORY = "ai_match_history";

    private static final String COL_RESULT_ID = "result_id";
    private static final String COL_RECORDED_AT = "recorded_at";
    private static final String COL_PAYLOAD = "payload";

    private static volatile AiStatsStore sInstance;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile Throwable lastSaveError;
    private volatile AiStatsPayload lastFailedPayload;

    public static AiStatsStore getInstance(Context context) {
        if (sInstance == null) {
            synchronized (AiStatsStore.class) {
                if (sInstance == null) {
                    sInstance = new AiStatsStore(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    private AiStatsStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyUpdated() {
        mainHandler.post(() -> {
            for (Listener listener : listeners) {
                listener.onStatsUpdated();
            }
        });
    }

    public Throwable getLastSaveError() {
        return lastSaveError;
    }

    public boolean hasSaveError() {
        return lastSaveError != null;
    }

    public void clearSaveError() {
        lastSaveError = null;
        lastFailedPayload = null;
    }

    public void retryLastFailedSave() {
        AiStatsPayload failed = lastFailedPayload;
        if (failed != null) {
            savePayloadInternal(failed);
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String sql = "CREATE TABLE IF NOT EXISTS " + TABLE_HISTORY + " ("
                + COL_RESULT_ID + " TEXT PRIMARY KEY, "
                + COL_RECORDED_AT + " INTEGER NOT NULL, "
                + COL_PAYLOAD + " TEXT NOT NULL"
                + ");";
        db.execSQL(sql);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 최초 생성
    }

    /**
     * room 메시지가 전적 저장 대상인지 순수 판별한다 (WAITING 상태 및 유효한 last_result 존재).
     */
    public static boolean isEligibleRoomResult(Map<String, Object> roomMessage) {
        if (roomMessage == null) return false;
        String state = AiJson.str(roomMessage, "state", "");
        if (!"WAITING".equals(state)) return false;

        Map<String, Object> lastResult = AiJson.obj(roomMessage, "last_result");
        if (lastResult == null || lastResult.isEmpty()) return false;

        String rId = AiJson.str(lastResult, "result_id", "");
        if (rId.isEmpty()) return false;

        List<Map<String, Object>> aiStats = AiJson.objList(lastResult, "ai_stats");
        return !aiStats.isEmpty();
    }

    /**
     * room 메시지가 종료 결과(state=WAITING, last_result 유효)를 포함하는 경우
     * 정규화된 공개 AI 경기 결과를 SQLite에 INSERT OR IGNORE한다.
     */
    public void recordResultIfEligible(Map<String, Object> roomMessage) {
        if (!isEligibleRoomResult(roomMessage)) return;

        Map<String, Object> lastResult = AiJson.obj(roomMessage, "last_result");
        AiStatsPayload payload = AiStatsPayload.fromLastResultMap(lastResult);
        if (payload == null || payload.resultId.isEmpty() || payload.seatRecords.isEmpty()) {
            return;
        }

        savePayloadInternal(payload);
    }

    private void savePayloadInternal(AiStatsPayload payload) {
        long now = System.currentTimeMillis();
        String jsonPayload = payload.toJsonString();

        ioExecutor.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                ContentValues cv = new ContentValues();
                cv.put(COL_RESULT_ID, payload.resultId);
                cv.put(COL_RECORDED_AT, now);
                cv.put(COL_PAYLOAD, jsonPayload);

                // UNIQUE PRIMARY KEY 중복 방지 (기존 결과는 덮어쓰지 않고 무시)
                long rowId = db.insertWithOnConflict(TABLE_HISTORY, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (rowId == -1) {
                    // rowId == -1인 경우 기존 동일 result_id 존재에 의한 정상 무시인지 실제 저장 실패인지 확인
                    boolean exists = false;
                    try (Cursor cursor = db.rawQuery("SELECT 1 FROM " + TABLE_HISTORY + " WHERE " + COL_RESULT_ID + " = ? LIMIT 1", new String[]{payload.resultId})) {
                        if (cursor != null && cursor.moveToFirst()) {
                            exists = true;
                        }
                    }
                    if (exists) {
                        lastSaveError = null;
                        lastFailedPayload = null;
                    } else {
                        lastSaveError = new SQLException("Failed to save match result: " + payload.resultId);
                        lastFailedPayload = payload;
                        notifyUpdated();
                    }
                } else {
                    lastSaveError = null;
                    lastFailedPayload = null;
                    notifyUpdated();
                }
            } catch (Throwable t) {
                lastSaveError = t;
                lastFailedPayload = payload;
                notifyUpdated();
                // 저장 실패로 게임 흐름을 중단하지 않는다.
            }
        });
    }

    /**
     * SQLite에 저장된 모든 경기 결과를 비동기로 로드하여 AiStatsSummary를 계산한 뒤
     * 메인 스레드 콜백으로 전달한다.
     */
    public void loadSummary(Callback<AiStatsAggregator.AiStatsSummary> callback) {
        ioExecutor.execute(() -> {
            List<AiStatsPayload> payloads = new ArrayList<>();
            Throwable loadError = null;

            try {
                SQLiteDatabase db = getReadableDatabase();
                String[] cols = new String[]{COL_PAYLOAD};
                try (Cursor cursor = db.query(TABLE_HISTORY, cols, null, null, null, null, COL_RECORDED_AT + " ASC")) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int payloadIdx = cursor.getColumnIndexOrThrow(COL_PAYLOAD);
                        do {
                            String pJson = cursor.getString(payloadIdx);
                            AiStatsPayload p = AiStatsPayload.fromJsonString(pJson);
                            if (p != null) {
                                payloads.add(p);
                            }
                        } while (cursor.moveToNext());
                    }
                }
            } catch (Throwable t) {
                loadError = t;
            }

            final Throwable finalError = loadError;
            if (finalError != null) {
                mainHandler.post(() -> {
                    if (callback != null) callback.onError(finalError);
                });
            } else {
                AiStatsAggregator.AiStatsSummary summary = AiStatsAggregator.aggregate(payloads);
                mainHandler.post(() -> {
                    if (callback != null) callback.onResult(summary);
                });
            }
        });
    }
}
