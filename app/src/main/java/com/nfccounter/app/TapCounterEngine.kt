package com.nfccounter.app

import java.util.Locale

/**
 * Pure Kotlin state machine for NFC tap counting.
 * Kept free of Android dependencies so all rules can be unit-tested on the JVM.
 */
object TapCounterEngine {

    const val TAPS_PER_ROUND = 12
    const val DEBOUNCE_MS = 1500L

    fun normalizeTagId(rawTagId: String?): String? {
        val cleaned = rawTagId?.trim()?.uppercase(Locale.US)
        return if (cleaned.isNullOrEmpty()) null else cleaned
    }

    fun formatTagId(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val value = b.toInt() and 0xFF
            sb.append(HEX_CHARS[value ushr 4])
            sb.append(HEX_CHARS[value and 0x0F])
        }
        return sb.toString()
    }

    fun processTagTap(
        current: CounterState,
        rawTagId: String?,
        nowElapsedMs: Long,
        nowWallMs: Long
    ): TapResult {
        val tagId = normalizeTagId(rawTagId) ?: return TapResult.InvalidTag(current)

        // Change Tag pairing mode has highest priority and must never be counted or blocked
        // by the normal tap debounce so users can immediately confirm or replace with any tag.
        if (current.isWaitingForNewTag) {
            val pairedState = current.copy(
                savedTagId = tagId,
                isWaitingForNewTag = false,
                lastTapTagId = tagId,
                lastTapElapsedMs = nowElapsedMs,
                lastTapWallMs = nowWallMs
            )
            return TapResult.NewTagPaired(pairedState)
        }

        // First tag ever tapped: save it as the user's tag AND count this tap as 1.
        if (current.savedTagId == null) {
            val (nextRound, nextCount) = computeNextRoundAndCount(current)
            val entry = TapHistoryEntry(
                timestampMillis = nowWallMs,
                round = nextRound,
                count = nextCount,
                isRoundComplete = nextCount == TAPS_PER_ROUND
            )
            val updated = current.copy(
                savedTagId = tagId,
                currentCount = nextCount,
                currentRound = nextRound,
                lastTapTagId = tagId,
                lastTapElapsedMs = nowElapsedMs,
                lastTapWallMs = nowWallMs
            )
            return TapResult.FirstTagSavedAndCounted(updated, entry)
        }

        // Ignore all tags that do not match the saved tag.
        if (!current.savedTagId.equals(tagId, ignoreCase = true)) {
            return TapResult.IgnoredDifferentTag(current)
        }

        // Debounce duplicate detections of the same physical tap.
        if (isDuplicateTap(current, tagId, nowElapsedMs, nowWallMs)) {
            return TapResult.IgnoredDuplicateTap(current)
        }

        val (nextRound, nextCount) = computeNextRoundAndCount(current)
        val entry = TapHistoryEntry(
            timestampMillis = nowWallMs,
            round = nextRound,
            count = nextCount,
            isRoundComplete = nextCount == TAPS_PER_ROUND
        )
        val updated = current.copy(
            currentCount = nextCount,
            currentRound = nextRound,
            lastTapTagId = tagId,
            lastTapElapsedMs = nowElapsedMs,
            lastTapWallMs = nowWallMs
        )
        return TapResult.Counted(updated, entry)
    }

    fun startChangeTag(current: CounterState): CounterState {
        return current.copy(isWaitingForNewTag = true)
    }

    fun cancelChangeTag(current: CounterState): CounterState {
        return current.copy(isWaitingForNewTag = false)
    }

    fun resetCount(current: CounterState): CounterState {
        val nextRound = if (current.currentCount >= TAPS_PER_ROUND) {
            current.currentRound + 1
        } else {
            current.currentRound.coerceAtLeast(0)
        }
        return current.copy(
            currentCount = 0,
            currentRound = nextRound
        )
    }

    /**
     * Reassigns round numbers, per-round counts (1..12), and round-complete flags
     * from a chronologically ordered list of remaining taps.
     */
    fun recalculateHistory(chronologicalEntries: List<TapHistoryEntry>): List<TapHistoryEntry> {
        return chronologicalEntries.mapIndexed { index, entry ->
            val round = (index / TAPS_PER_ROUND) + 1
            val count = (index % TAPS_PER_ROUND) + 1
            entry.copy(
                round = round,
                count = count,
                isRoundComplete = count == TAPS_PER_ROUND
            )
        }
    }

    /**
     * Updates counter state from recalculated history while keeping the saved NFC tag
     * and pairing mode untouched. Clears debounce timestamps so an intentional re-tap
     * after undo/delete is accepted immediately.
     */
    fun stateFromRecalculatedHistory(
        current: CounterState,
        recalculatedChronological: List<TapHistoryEntry>
    ): CounterState {
        val last = recalculatedChronological.lastOrNull()
        return if (last == null) {
            current.copy(
                currentCount = 0,
                currentRound = 0,
                lastTapTagId = null,
                lastTapElapsedMs = 0L,
                lastTapWallMs = 0L
            )
        } else {
            current.copy(
                currentCount = last.count,
                currentRound = last.round,
                lastTapElapsedMs = 0L,
                lastTapWallMs = 0L
            )
        }
    }

    fun stateAfterDeleteAllHistory(current: CounterState): CounterState {
        return current.copy(
            currentCount = 0,
            currentRound = 0,
            lastTapTagId = null,
            lastTapElapsedMs = 0L,
            lastTapWallMs = 0L
        )
    }

    private fun computeNextRoundAndCount(current: CounterState): Pair<Int, Int> {
        val safeCount = current.currentCount.coerceIn(0, TAPS_PER_ROUND)
        if (current.currentRound <= 0 && safeCount == 0) {
            return 1 to 1
        }
        val safeRound = current.currentRound.coerceAtLeast(1)
        return if (safeCount >= TAPS_PER_ROUND) {
            (safeRound + 1) to 1
        } else {
            safeRound to (safeCount + 1)
        }
    }

    private fun isDuplicateTap(
        state: CounterState,
        tagId: String,
        nowElapsedMs: Long,
        nowWallMs: Long
    ): Boolean {
        val lastTag = state.lastTapTagId ?: return false
        if (!lastTag.equals(tagId, ignoreCase = true)) return false

        val elapsedValid = state.lastTapElapsedMs > 0L && nowElapsedMs >= state.lastTapElapsedMs
        if (elapsedValid) {
            return (nowElapsedMs - state.lastTapElapsedMs) < DEBOUNCE_MS
        }

        // Device likely rebooted since last tap (elapsedRealtime reset): fall back to wall clock.
        val wallValid = state.lastTapWallMs > 0L && nowWallMs >= state.lastTapWallMs
        return wallValid && (nowWallMs - state.lastTapWallMs) < DEBOUNCE_MS
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}
