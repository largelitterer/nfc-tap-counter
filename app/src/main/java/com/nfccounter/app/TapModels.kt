package com.nfccounter.app

data class CounterState(
    val savedTagId: String? = null,
    val currentCount: Int = 0,
    val currentRound: Int = 1,
    val isWaitingForNewTag: Boolean = false,
    val lastTapTagId: String? = null,
    val lastTapElapsedMs: Long = 0L,
    val lastTapWallMs: Long = 0L
)

data class TapHistoryEntry(
    val id: Long = 0L,
    val timestampMillis: Long,
    val round: Int,
    val count: Int,
    val isRoundComplete: Boolean
)

data class HistorySummary(
    val totalTaps: Int,
    val completedRounds: Int
)

sealed class TapResult {
    data class FirstTagSavedAndCounted(
        val state: CounterState,
        val entry: TapHistoryEntry
    ) : TapResult()

    data class Counted(
        val state: CounterState,
        val entry: TapHistoryEntry
    ) : TapResult()

    data class NewTagPaired(
        val state: CounterState
    ) : TapResult()

    data class IgnoredDifferentTag(
        val state: CounterState
    ) : TapResult()

    data class IgnoredDuplicateTap(
        val state: CounterState
    ) : TapResult()

    data class InvalidTag(
        val state: CounterState
    ) : TapResult()
}
