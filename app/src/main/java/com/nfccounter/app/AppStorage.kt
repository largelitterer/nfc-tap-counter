package com.nfccounter.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class AppStorage private constructor(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dbHelper = HistoryDbHelper(context.applicationContext)

    fun loadState(): CounterState {
        return CounterState(
            savedTagId = prefs.getString(KEY_SAVED_TAG_ID, null),
            currentCount = prefs.getInt(KEY_CURRENT_COUNT, 0).coerceIn(0, TapCounterEngine.TAPS_PER_ROUND),
            currentRound = prefs.getInt(KEY_CURRENT_ROUND, 1).coerceAtLeast(0),
            isWaitingForNewTag = prefs.getBoolean(KEY_WAITING_FOR_NEW_TAG, false),
            lastTapTagId = prefs.getString(KEY_LAST_TAP_TAG_ID, null),
            lastTapElapsedMs = prefs.getLong(KEY_LAST_TAP_ELAPSED_MS, 0L),
            lastTapWallMs = prefs.getLong(KEY_LAST_TAP_WALL_MS, 0L)
        )
    }

    fun saveState(state: CounterState) {
        prefs.edit()
            .putString(KEY_SAVED_TAG_ID, state.savedTagId)
            .putInt(KEY_CURRENT_COUNT, state.currentCount)
            .putInt(KEY_CURRENT_ROUND, state.currentRound)
            .putBoolean(KEY_WAITING_FOR_NEW_TAG, state.isWaitingForNewTag)
            .putString(KEY_LAST_TAP_TAG_ID, state.lastTapTagId)
            .putLong(KEY_LAST_TAP_ELAPSED_MS, state.lastTapElapsedMs)
            .putLong(KEY_LAST_TAP_WALL_MS, state.lastTapWallMs)
            .commit()
    }

    fun insertHistory(entry: TapHistoryEntry): Long {
        val values = ContentValues().apply {
            put(COL_TIMESTAMP, entry.timestampMillis)
            put(COL_ROUND, entry.round)
            put(COL_COUNT, entry.count)
            put(COL_ROUND_COMPLETE, if (entry.isRoundComplete) 1 else 0)
        }
        return dbHelper.writableDatabase.insert(TABLE_HISTORY, null, values)
    }

    fun getHistoryNewestFirst(): List<TapHistoryEntry> {
        val list = ArrayList<TapHistoryEntry>()
        val db = dbHelper.readableDatabase
        db.query(
            TABLE_HISTORY,
            arrayOf(COL_ID, COL_TIMESTAMP, COL_ROUND, COL_COUNT, COL_ROUND_COMPLETE),
            null,
            null,
            null,
            null,
            "$COL_ID DESC"
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(COL_ID)
            val tsIdx = cursor.getColumnIndexOrThrow(COL_TIMESTAMP)
            val roundIdx = cursor.getColumnIndexOrThrow(COL_ROUND)
            val countIdx = cursor.getColumnIndexOrThrow(COL_COUNT)
            val completeIdx = cursor.getColumnIndexOrThrow(COL_ROUND_COMPLETE)
            while (cursor.moveToNext()) {
                list.add(
                    TapHistoryEntry(
                        id = cursor.getLong(idIdx),
                        timestampMillis = cursor.getLong(tsIdx),
                        round = cursor.getInt(roundIdx),
                        count = cursor.getInt(countIdx),
                        isRoundComplete = cursor.getInt(completeIdx) == 1
                    )
                )
            }
        }
        return list
    }

    fun getHistorySummary(): HistorySummary {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM($COL_ROUND_COMPLETE), 0) FROM $TABLE_HISTORY",
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) {
                HistorySummary(
                    totalTaps = cursor.getInt(0),
                    completedRounds = cursor.getInt(1)
                )
            } else {
                HistorySummary(0, 0)
            }
        }
    }

    fun hasHistory(): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT EXISTS(SELECT 1 FROM $TABLE_HISTORY LIMIT 1)", null).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    fun deleteLastTapAndRecalculate(): Pair<Boolean, List<TapHistoryEntry>> {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            val latestId = db.rawQuery(
                "SELECT $COL_ID FROM $TABLE_HISTORY ORDER BY $COL_ID DESC LIMIT 1",
                null
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
            if (latestId == null) {
                db.setTransactionSuccessful()
                return false to emptyList()
            }
            db.delete(TABLE_HISTORY, "$COL_ID = ?", arrayOf(latestId.toString()))
            val recalculated = recalculateInTransaction(db)
            db.setTransactionSuccessful()
            return true to recalculated
        } finally {
            db.endTransaction()
        }
    }

    fun deleteTapByIdAndRecalculate(entryId: Long): Pair<Boolean, List<TapHistoryEntry>> {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            val deleted = db.delete(TABLE_HISTORY, "$COL_ID = ?", arrayOf(entryId.toString()))
            val recalculated = recalculateInTransaction(db)
            db.setTransactionSuccessful()
            return (deleted > 0) to recalculated
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAllHistory() {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_HISTORY, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun recalculateInTransaction(db: SQLiteDatabase): List<TapHistoryEntry> {
        val chronological = ArrayList<TapHistoryEntry>()
        db.query(
            TABLE_HISTORY,
            arrayOf(COL_ID, COL_TIMESTAMP, COL_ROUND, COL_COUNT, COL_ROUND_COMPLETE),
            null,
            null,
            null,
            null,
            "$COL_ID ASC"
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(COL_ID)
            val tsIdx = cursor.getColumnIndexOrThrow(COL_TIMESTAMP)
            val roundIdx = cursor.getColumnIndexOrThrow(COL_ROUND)
            val countIdx = cursor.getColumnIndexOrThrow(COL_COUNT)
            val completeIdx = cursor.getColumnIndexOrThrow(COL_ROUND_COMPLETE)
            while (cursor.moveToNext()) {
                chronological.add(
                    TapHistoryEntry(
                        id = cursor.getLong(idIdx),
                        timestampMillis = cursor.getLong(tsIdx),
                        round = cursor.getInt(roundIdx),
                        count = cursor.getInt(countIdx),
                        isRoundComplete = cursor.getInt(completeIdx) == 1
                    )
                )
            }
        }

        val recalculated = TapCounterEngine.recalculateHistory(chronological)
        val values = ContentValues()
        for (i in chronological.indices) {
            val oldEntry = chronological[i]
            val newEntry = recalculated[i]
            if (oldEntry.round != newEntry.round ||
                oldEntry.count != newEntry.count ||
                oldEntry.isRoundComplete != newEntry.isRoundComplete
            ) {
                values.clear()
                values.put(COL_ROUND, newEntry.round)
                values.put(COL_COUNT, newEntry.count)
                values.put(COL_ROUND_COMPLETE, if (newEntry.isRoundComplete) 1 else 0)
                db.update(TABLE_HISTORY, values, "$COL_ID = ?", arrayOf(newEntry.id.toString()))
            }
        }
        return recalculated
    }

    private class HistoryDbHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_HISTORY (
                    $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    $COL_TIMESTAMP INTEGER NOT NULL,
                    $COL_ROUND INTEGER NOT NULL,
                    $COL_COUNT INTEGER NOT NULL,
                    $COL_ROUND_COMPLETE INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Schema version 1; add migrations here if future versions change columns.
        }
    }

    companion object {
        private const val PREFS_NAME = "nfc_tap_counter_prefs"
        private const val KEY_SAVED_TAG_ID = "saved_tag_id"
        private const val KEY_CURRENT_COUNT = "current_count"
        private const val KEY_CURRENT_ROUND = "current_round"
        private const val KEY_WAITING_FOR_NEW_TAG = "waiting_for_new_tag"
        private const val KEY_LAST_TAP_TAG_ID = "last_tap_tag_id"
        private const val KEY_LAST_TAP_ELAPSED_MS = "last_tap_elapsed_ms"
        private const val KEY_LAST_TAP_WALL_MS = "last_tap_wall_ms"

        private const val DB_NAME = "tap_counter.db"
        private const val DB_VERSION = 1
        private const val TABLE_HISTORY = "tap_history"
        private const val COL_ID = "id"
        private const val COL_TIMESTAMP = "timestamp_ms"
        private const val COL_ROUND = "round_number"
        private const val COL_COUNT = "tap_count"
        private const val COL_ROUND_COMPLETE = "round_complete"

        @Volatile
        private var instance: AppStorage? = null

        fun get(context: Context): AppStorage {
            return instance ?: synchronized(this) {
                instance ?: AppStorage(context.applicationContext).also { instance = it }
            }
        }
    }
}
