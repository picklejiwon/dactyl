package com.danmuji.dactyl.store;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.danmuji.dactyl.agent.RunResult;
import com.danmuji.dactyl.util.Redactor;

import java.util.ArrayList;
import java.util.List;

/**
 * 최근 실행 로그 — SQLite({@link SQLiteOpenHelper}).
 *
 * <p>저장 항목: 명령 · 상태 · 단계 수 · 소요 시간 · 결과 요약 · 모델 · 시각.
 * <b>스크린샷 원본은 저장하지 않는다.</b> 결과 요약은 {@link Redactor}로 긴 숫자(계좌·카드·전화번호)를 가린 뒤
 * 저장하고, 최근 {@link #MAX_ROWS}건만 남긴다.</p>
 */
public final class RunStore extends SQLiteOpenHelper {

    public static final String DB_NAME = "dactyl_runs.db";
    private static final int DB_VERSION = 1;
    public static final int MAX_ROWS = 100;

    private static final String TABLE = "runs";

    /** 로그 한 줄 */
    public static final class RunRecord {
        public long id;
        public String command;
        public String statusKey;
        public int steps;
        public long durationMs;
        public String detail;
        public String model;
        public long createdAt;
    }

    public RunStore(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "command TEXT NOT NULL, "
                + "status TEXT NOT NULL, "
                + "steps INTEGER NOT NULL, "
                + "duration_ms INTEGER NOT NULL, "
                + "detail TEXT NOT NULL, "
                + "model TEXT NOT NULL, "
                + "created_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1이 첫 버전 — 이후 버전은 여기서 마이그레이션한다.
    }

    /** 실행 결과 한 건을 저장한다. 스크린샷은 들어오지 않는다. */
    public synchronized long insert(RunResult result) {
        if (result == null) return -1L;
        ContentValues values = new ContentValues();
        values.put("command", Redactor.truncate(result.command, 300));
        values.put("status", result.statusKey());
        values.put("steps", Math.max(0, result.steps));
        values.put("duration_ms", Math.max(0L, result.durationMs));
        values.put("detail", Redactor.truncate(Redactor.mask(result.detail), 500));
        values.put("model", Redactor.truncate(result.modelLabel, 120));
        values.put("created_at", System.currentTimeMillis());
        long id = getWritableDatabase().insert(TABLE, null, values);
        prune();
        return id;
    }

    /** 최근 limit건(최신 순)을 돌려준다. */
    public synchronized List<RunRecord> recent(int limit) {
        List<RunRecord> list = new ArrayList<>();
        int safeLimit = Math.max(1, Math.min(limit, MAX_ROWS));
        Cursor c = null;
        try {
            c = getReadableDatabase().query(TABLE,
                    new String[]{"id", "command", "status", "steps", "duration_ms", "detail", "model", "created_at"},
                    null, null, null, null, "id DESC", String.valueOf(safeLimit));
            while (c != null && c.moveToNext()) {
                RunRecord r = new RunRecord();
                r.id = c.getLong(0);
                r.command = c.getString(1);
                r.statusKey = c.getString(2);
                r.steps = c.getInt(3);
                r.durationMs = c.getLong(4);
                r.detail = c.getString(5);
                r.model = c.getString(6);
                r.createdAt = c.getLong(7);
                list.add(r);
            }
        } finally {
            if (c != null) c.close();
        }
        return list;
    }

    /** 모든 로그를 지운다. */
    public synchronized void clear() {
        getWritableDatabase().delete(TABLE, null, null);
    }

    /** 최근 MAX_ROWS건만 남긴다. */
    private void prune() {
        try {
            getWritableDatabase().execSQL("DELETE FROM " + TABLE + " WHERE id NOT IN "
                    + "(SELECT id FROM " + TABLE + " ORDER BY id DESC LIMIT " + MAX_ROWS + ")");
        } catch (RuntimeException ignored) {
            // 정리 실패는 기록 저장을 막지 않는다.
        }
    }
}
