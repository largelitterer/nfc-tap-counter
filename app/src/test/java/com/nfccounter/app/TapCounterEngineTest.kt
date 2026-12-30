package com.nfccounter.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapCounterEngineTest {

    @Test
    fun firstTagIsSavedAndCountedAsRoundOneTapOne() {
        val result = TapCounterEngine.processTagTap(
            current = CounterState(),
            rawTagId = "04a1b2c3",
            nowElapsedMs = 10_000L,
            nowWallMs = 1_700_000_000_000L
        )
        assertTrue(result is TapResult.FirstTagSavedAndCounted)
        result as TapResult.FirstTagSavedAndCounted
        assertEquals("04A1B2C3", result.state.savedTagId)
        assertEquals(1, result.state.currentCount)
        assertEquals(1, result.state.currentRound)
        assertEquals(1, result.entry.round)
        assertEquals(1, result.entry.count)
        assertFalse(result.entry.isRoundComplete)
    }

    @Test
    fun differentTagsAreIgnored() {
        val initial = CounterState(
            savedTagId = "04A1B2C3",
            currentCount = 3,
            currentRound = 1,
            lastTapTagId = "04A1B2C3",
            lastTapElapsedMs = 10_000L,
            lastTapWallMs = 1_700_000_000_000L
        )
        val result = TapCounterEngine.processTagTap(
            current = initial,
            rawTagId = "DEADBEEF",
            nowElapsedMs = 20_000L,
            nowWallMs = 1_700_000_010_000L
        )
        assertTrue(result is TapResult.IgnoredDifferentTag)
        assertEquals(initial, (result as TapResult.IgnoredDifferentTag).state)
    }

    @Test
    fun twelveTapsCompleteRoundAndThirteenthStartsNextRoundAtOne() {
        var state = CounterState()
        var elapsed = 5_000L
        var wall = 1_700_000_000_000L
        val entries = mutableListOf<TapHistoryEntry>()

        for (tap in 1..12) {
            val result = TapCounterEngine.processTagTap(state, "04A1B2C3", elapsed, wall)
            when (result) {
                is TapResult.FirstTagSavedAndCounted -> {
                    state = result.state
                    entries += result.entry
                }
                is TapResult.Counted -> {
                    state = result.state
                    entries += result.entry
                }
                else -> throw AssertionError("Unexpected result on tap $tap: $result")
            }
            elapsed += 3_000L
            wall += 3_000L
        }

        // Counter stays at 12 after the 12th tap.
        assertEquals(12, state.currentCount)
        assertEquals(1, state.currentRound)
        assertEquals(12, entries.size)
        for (i in 0..10) {
            assertEquals(1, entries[i].round)
            assertEquals(i + 1, entries[i].count)
            assertFalse(entries[i].isRoundComplete)
        }
        assertEquals(1, entries[11].round)
        assertEquals(12, entries[11].count)
        assertTrue(entries[11].isRoundComplete)

        // 13th tap wraps to 1 and increments round to 2.
        val tap13 = TapCounterEngine.processTagTap(state, "04A1B2C3", elapsed, wall)
        assertTrue(tap13 is TapResult.Counted)
        tap13 as TapResult.Counted
        assertEquals(1, tap13.state.currentCount)
        assertEquals(2, tap13.state.currentRound)
        assertEquals(2, tap13.entry.round)
        assertEquals(1, tap13.entry.count)
        assertFalse(tap13.entry.isRoundComplete)
    }

    @Test
    fun duplicatePhysicalTapWithinDebounceWindowIsIgnored() {
        val first = TapCounterEngine.processTagTap(
            current = CounterState(),
            rawTagId = "04A1B2C3",
            nowElapsedMs = 10_000L,
            nowWallMs = 1_700_000_000_000L
        ) as TapResult.FirstTagSavedAndCounted

        val bounce = TapCounterEngine.processTagTap(
            current = first.state,
            rawTagId = "04a1b2c3",
            nowElapsedMs = 10_000L + TapCounterEngine.DEBOUNCE_MS - 1L,
            nowWallMs = 1_700_000_000_000L + TapCounterEngine.DEBOUNCE_MS - 1L
        )
        assertTrue(bounce is TapResult.IgnoredDuplicateTap)
        assertEquals(1, (bounce as TapResult.IgnoredDuplicateTap).state.currentCount)

        val validNext = TapCounterEngine.processTagTap(
            current = first.state,
            rawTagId = "04A1B2C3",
            nowElapsedMs = 10_000L + TapCounterEngine.DEBOUNCE_MS,
            nowWallMs = 1_700_000_000_000L + TapCounterEngine.DEBOUNCE_MS
        )
        assertTrue(validNext is TapResult.Counted)
        assertEquals(2, (validNext as TapResult.Counted).state.currentCount)
    }

    @Test
    fun rebootFallbackDebounceChecksWallClock() {
        val afterTap = CounterState(
            savedTagId = "AABBCCDD",
            currentCount = 2,
            currentRound = 1,
            lastTapTagId = "AABBCCDD",
            lastTapElapsedMs = 999_999L,
            lastTapWallMs = 1_700_000_000_000L
        )

        val bounceAfterReboot = TapCounterEngine.processTagTap(
            current = afterTap,
            rawTagId = "AABBCCDD",
            nowElapsedMs = 500L,
            nowWallMs = 1_700_000_000_400L
        )
        assertTrue(bounceAfterReboot is TapResult.IgnoredDuplicateTap)

        val laterTapAfterReboot = TapCounterEngine.processTagTap(
            current = afterTap,
            rawTagId = "AABBCCDD",
            nowElapsedMs = 5_000L,
            nowWallMs = 1_700_000_005_000L
        )
        assertTrue(laterTapAfterReboot is TapResult.Counted)
        assertEquals(3, (laterTapAfterReboot as TapResult.Counted).state.currentCount)
    }

    @Test
    fun changeTagReplacesTagWithoutCountingAndKeepsCount() {
        val initial = CounterState(
            savedTagId = "OLDTAG01",
            currentCount = 7,
            currentRound = 3,
            lastTapTagId = "OLDTAG01",
            lastTapElapsedMs = 10_000L,
            lastTapWallMs = 1_700_000_000_000L
        )
        val waiting = TapCounterEngine.startChangeTag(initial)
        assertTrue(waiting.isWaitingForNewTag)

        // Pairing tap immediately after previous tap must still succeed without incrementing.
        val paired = TapCounterEngine.processTagTap(
            current = waiting,
            rawTagId = "newtag99",
            nowElapsedMs = 10_200L,
            nowWallMs = 1_700_000_000_200L
        )
        assertTrue(paired is TapResult.NewTagPaired)
        paired as TapResult.NewTagPaired
        assertEquals("NEWTAG99", paired.state.savedTagId)
        assertEquals(7, paired.state.currentCount)
        assertEquals(3, paired.state.currentRound)
        assertFalse(paired.state.isWaitingForNewTag)

        // Holding the newly paired tag right after pairing must not count as a tap.
        val immediateBounce = TapCounterEngine.processTagTap(
            current = paired.state,
            rawTagId = "NEWTAG99",
            nowElapsedMs = 10_600L,
            nowWallMs = 1_700_000_000_600L
        )
        assertTrue(immediateBounce is TapResult.IgnoredDuplicateTap)

        // Old tag is now ignored.
        val oldIgnored = TapCounterEngine.processTagTap(
            current = paired.state,
            rawTagId = "OLDTAG01",
            nowElapsedMs = 15_000L,
            nowWallMs = 1_700_000_005_000L
        )
        assertTrue(oldIgnored is TapResult.IgnoredDifferentTag)

        // New tag counts cleanly starting from 8.
        val counted = TapCounterEngine.processTagTap(
            current = paired.state,
            rawTagId = "NEWTAG99",
            nowElapsedMs = 15_000L,
            nowWallMs = 1_700_000_005_000L
        )
        assertTrue(counted is TapResult.Counted)
        counted as TapResult.Counted
        assertEquals(8, counted.state.currentCount)
        assertEquals(3, counted.state.currentRound)
    }

    @Test
    fun changeTagCanPairWhenNoPreviousTagExistsWithoutCounting() {
        val waiting = TapCounterEngine.startChangeTag(CounterState())
        val paired = TapCounterEngine.processTagTap(
            current = waiting,
            rawTagId = "11223344",
            nowElapsedMs = 1_000L,
            nowWallMs = 1_700_000_000_000L
        )
        assertTrue(paired is TapResult.NewTagPaired)
        paired as TapResult.NewTagPaired
        assertEquals("11223344", paired.state.savedTagId)
        assertEquals(0, paired.state.currentCount)
        assertEquals(1, paired.state.currentRound)
    }

    @Test
    fun cancelChangeTagRestoresNormalMode() {
        val initial = CounterState(savedTagId = "11223344", currentCount = 4, currentRound = 2)
        val cancelled = TapCounterEngine.cancelChangeTag(TapCounterEngine.startChangeTag(initial))
        assertFalse(cancelled.isWaitingForNewTag)
        assertEquals("11223344", cancelled.savedTagId)
        assertEquals(4, cancelled.currentCount)
        assertEquals(2, cancelled.currentRound)
    }

    @Test
    fun resetCountMidRoundKeepsRoundAndSavedTag() {
        val state = CounterState(savedTagId = "11223344", currentCount = 5, currentRound = 2)
        val reset = TapCounterEngine.resetCount(state)
        assertEquals(0, reset.currentCount)
        assertEquals(2, reset.currentRound)
        assertEquals("11223344", reset.savedTagId)
    }

    @Test
    fun resetCountAtTwelveAdvancesRound() {
        val state = CounterState(savedTagId = "11223344", currentCount = 12, currentRound = 1)
        val reset = TapCounterEngine.resetCount(state)
        assertEquals(0, reset.currentCount)
        assertEquals(2, reset.currentRound)
        assertEquals("11223344", reset.savedTagId)
    }

    @Test
    fun formatTagIdAndInvalidInputHandling() {
        assertNull(TapCounterEngine.formatTagId(null))
        assertNull(TapCounterEngine.formatTagId(byteArrayOf()))
        assertEquals("040F1A", TapCounterEngine.formatTagId(byteArrayOf(0x04, 0x0F, 0x1A)))

        val invalid = TapCounterEngine.processTagTap(CounterState(), "   ", 1000L, 1000L)
        assertTrue(invalid is TapResult.InvalidTag)
    }

    @Test
    fun recalculateHistoryReassignsRoundsAndCompleteFlagsAcrossRoundBoundary() {
        // Simulate 13 taps where tap #5 was deleted (12 remain).
        val remaining = (1L..12L).map { idx ->
            TapHistoryEntry(
                id = if (idx >= 5L) idx + 1L else idx,
                timestampMillis = 1_700_000_000_000L + idx * 5_000L,
                round = if (idx == 12L) 2 else 1,
                count = if (idx == 12L) 1 else idx.toInt(),
                isRoundComplete = idx == 11L
            )
        }
        val recalculated = TapCounterEngine.recalculateHistory(remaining)
        assertEquals(12, recalculated.size)
        for (i in 0..10) {
            assertEquals(1, recalculated[i].round)
            assertEquals(i + 1, recalculated[i].count)
            assertFalse(recalculated[i].isRoundComplete)
            assertEquals(remaining[i].timestampMillis, recalculated[i].timestampMillis)
        }
        assertEquals(1, recalculated[11].round)
        assertEquals(12, recalculated[11].count)
        assertTrue(recalculated[11].isRoundComplete)

        val current = CounterState(
            savedTagId = "04A1B2C3",
            currentCount = 1,
            currentRound = 2,
            lastTapTagId = "04A1B2C3",
            lastTapElapsedMs = 50_000L,
            lastTapWallMs = 1_700_000_050_000L
        )
        val updatedState = TapCounterEngine.stateFromRecalculatedHistory(current, recalculated)
        assertEquals("04A1B2C3", updatedState.savedTagId)
        assertEquals(12, updatedState.currentCount)
        assertEquals(1, updatedState.currentRound)
        assertEquals(0L, updatedState.lastTapElapsedMs)
        assertEquals(0L, updatedState.lastTapWallMs)
    }

    @Test
    fun recalculateHistoryHandlesTwentyFiveTapsAndEmptyList() {
        val entries = (1L..25L).map { idx ->
            TapHistoryEntry(id = idx, timestampMillis = idx * 1000L, round = 99, count = 99, isRoundComplete = false)
        }
        val recalculated = TapCounterEngine.recalculateHistory(entries)
        assertEquals(1, recalculated[0].round)
        assertEquals(1, recalculated[0].count)
        assertTrue(recalculated[11].isRoundComplete)
        assertEquals(2, recalculated[12].round)
        assertEquals(1, recalculated[12].count)
        assertTrue(recalculated[23].isRoundComplete)
        assertEquals(3, recalculated[24].round)
        assertEquals(1, recalculated[24].count)
        assertFalse(recalculated[24].isRoundComplete)

        val emptyState = TapCounterEngine.stateFromRecalculatedHistory(
            CounterState(savedTagId = "TAG123", currentCount = 1, currentRound = 1),
            emptyList()
        )
        assertEquals("TAG123", emptyState.savedTagId)
        assertEquals(0, emptyState.currentCount)
        assertEquals(0, emptyState.currentRound)
        assertNull(emptyState.lastTapTagId)
    }

    @Test
    fun deleteAllHistoryResetsCountAndRoundToZeroWhileKeepingTag() {
        val initial = CounterState(
            savedTagId = "MYTAG01",
            currentCount = 9,
            currentRound = 4,
            isWaitingForNewTag = false,
            lastTapTagId = "MYTAG01",
            lastTapElapsedMs = 10_000L,
            lastTapWallMs = 1_700_000_010_000L
        )
        val afterDeleteAll = TapCounterEngine.stateAfterDeleteAllHistory(initial)
        assertEquals("MYTAG01", afterDeleteAll.savedTagId)
        assertEquals(0, afterDeleteAll.currentCount)
        assertEquals(0, afterDeleteAll.currentRound)
        assertNull(afterDeleteAll.lastTapTagId)
        assertEquals(0L, afterDeleteAll.lastTapElapsedMs)
        assertEquals(0L, afterDeleteAll.lastTapWallMs)

        // Next tap right after Delete all history becomes Round 1, Tap 1.
        val nextTap = TapCounterEngine.processTagTap(
            current = afterDeleteAll,
            rawTagId = "MYTAG01",
            nowElapsedMs = 10_100L,
            nowWallMs = 1_700_000_010_100L
        )
        assertTrue(nextTap is TapResult.Counted)
        nextTap as TapResult.Counted
        assertEquals(1, nextTap.state.currentRound)
        assertEquals(1, nextTap.state.currentCount)
        assertEquals(1, nextTap.entry.round)
        assertEquals(1, nextTap.entry.count)
        assertFalse(nextTap.entry.isRoundComplete)
    }

    @Test
    fun resetCountAtRoundZeroStaysRoundZero() {
        val state = CounterState(savedTagId = "MYTAG01", currentCount = 0, currentRound = 0)
        val reset = TapCounterEngine.resetCount(state)
        assertEquals(0, reset.currentCount)
        assertEquals(0, reset.currentRound)
        assertEquals("MYTAG01", reset.savedTagId)
    }
}
