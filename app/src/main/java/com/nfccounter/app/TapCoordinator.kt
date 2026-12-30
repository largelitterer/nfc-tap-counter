package com.nfccounter.app

import android.content.Context
import android.os.SystemClock

/**
 * Thread-safe coordinator coupling TapCounterEngine with persistent local storage.
 */
object TapCoordinator {

    private val lock = Any()

    fun getState(context: Context): CounterState = synchronized(lock) {
        AppStorage.get(context).loadState()
    }

    fun handleTagBytes(context: Context, tagIdBytes: ByteArray?): TapResult = synchronized(lock) {
        val storage = AppStorage.get(context)
        val current = storage.loadState()
        val tagIdHex = TapCounterEngine.formatTagId(tagIdBytes)
        val result = TapCounterEngine.processTagTap(
            current = current,
            rawTagId = tagIdHex,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            nowWallMs = System.currentTimeMillis()
        )
        when (result) {
            is TapResult.FirstTagSavedAndCounted -> {
                storage.insertHistory(result.entry)
                storage.saveState(result.state)
            }
            is TapResult.Counted -> {
                storage.insertHistory(result.entry)
                storage.saveState(result.state)
            }
            is TapResult.NewTagPaired -> {
                storage.saveState(result.state)
            }
            is TapResult.IgnoredDifferentTag,
            is TapResult.IgnoredDuplicateTap,
            is TapResult.InvalidTag -> Unit
        }
        result
    }

    fun startChangeTag(context: Context): CounterState = synchronized(lock) {
        val storage = AppStorage.get(context)
        val updated = TapCounterEngine.startChangeTag(storage.loadState())
        storage.saveState(updated)
        updated
    }

    fun cancelChangeTag(context: Context): CounterState = synchronized(lock) {
        val storage = AppStorage.get(context)
        val updated = TapCounterEngine.cancelChangeTag(storage.loadState())
        storage.saveState(updated)
        updated
    }

    fun resetCount(context: Context): CounterState = synchronized(lock) {
        val storage = AppStorage.get(context)
        val updated = TapCounterEngine.resetCount(storage.loadState())
        storage.saveState(updated)
        updated
    }

    fun hasHistory(context: Context): Boolean = synchronized(lock) {
        AppStorage.get(context).hasHistory()
    }

    fun undoLastTap(context: Context): Pair<Boolean, CounterState> = synchronized(lock) {
        val storage = AppStorage.get(context)
        val current = storage.loadState()
        val (deleted, recalculated) = storage.deleteLastTapAndRecalculate()
        if (!deleted) {
            return@synchronized false to current
        }
        val updated = TapCounterEngine.stateFromRecalculatedHistory(current, recalculated)
        storage.saveState(updated)
        true to updated
    }

    fun deleteTap(context: Context, entryId: Long): Pair<Boolean, CounterState> = synchronized(lock) {
        val storage = AppStorage.get(context)
        val current = storage.loadState()
        val (deleted, recalculated) = storage.deleteTapByIdAndRecalculate(entryId)
        if (!deleted) {
            return@synchronized false to current
        }
        val updated = TapCounterEngine.stateFromRecalculatedHistory(current, recalculated)
        storage.saveState(updated)
        true to updated
    }

    fun deleteAllHistory(context: Context): CounterState = synchronized(lock) {
        val storage = AppStorage.get(context)
        val current = storage.loadState()
        storage.deleteAllHistory()
        val updated = TapCounterEngine.stateAfterDeleteAllHistory(current)
        storage.saveState(updated)
        updated
    }
}
