package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellVisibilityTest {
    private val now = 1_800_000_000_000L

    private fun row(at: Long, cell: Int?) = HistoryRow(at, 1, cell, 0, emptyList())

    @Test
    fun unknownOnlyFramesHideTheField() {
        val history = TelemetryHistory(listOf(row(now - 7_200_000L, null), row(now, null)))
        assertNull(history.lastKnownCellMillis())
        assertFalse(CellVisibility.isVisible(null, history.lastKnownCellMillis(), now))
    }

    @Test
    fun mixedSeriesKeepsTheFieldForTwentyFourHours() {
        val known = now - 3_600_000L
        val history = TelemetryHistory(listOf(row(known, 70), row(now, null)))
        assertEquals(known, history.lastKnownCellMillis())
        assertTrue(CellVisibility.isVisible(null, history.lastKnownCellMillis(), now))
        assertFalse(CellVisibility.isVisible(null, history.lastKnownCellMillis(), now + CellVisibility.WINDOW_MILLIS))
    }

    @Test
    fun knownValueShowsTheFieldAgain() {
        assertTrue(CellVisibility.isVisible(55, null, now))
    }

    @Test
    fun windowBoundaryIsInclusive() {
        val known = now - CellVisibility.WINDOW_MILLIS
        assertTrue(CellVisibility.isVisible(null, known, now))
        assertFalse(CellVisibility.isVisible(null, known, now + 1L))
    }
}
