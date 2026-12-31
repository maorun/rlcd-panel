package com.rlcdpanel.watch.protocol

import com.rlcdpanel.watch.tile.ClimateTileModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellVisibilityTest {
    private val now = 1_800_000_000_000L

    private class MapStore : TelemetryCacheStore {
        val strings = HashMap<String, String>()
        val longs = HashMap<String, Long>()
        override fun getString(key: String): String? = strings[key]
        override fun getLong(key: String, default: Long): Long = longs[key] ?: default
        override fun getInt(key: String, default: Int): Int = default
        override fun put(strings: Map<String, String>, longs: Map<String, Long>, ints: Map<String, Int>) {
            this.strings.putAll(strings)
            this.longs.putAll(longs)
        }
    }

    private fun frame(cell: Int?) = TelemetryFrame(
        sequence = 1,
        cellPercent = cell,
        alerts = AlertMask(0),
        tiles = List(TelemetryFrame.TILES_PER_PAGE) { TelemetryTile(21.0, 50.0) }
    )

    @Test
    fun unknownOnlyFramesHideTheField() {
        val store = TelemetryHistoryStore(MapStore())
        store.record(frame(null), now - 7_200_000L)
        store.record(frame(null), now)
        assertNull(store.lastKnownCellMillis())
        assertFalse(CellVisibility.isVisible(null, store.lastKnownCellMillis(), now))
        val tile = ClimateTileModel.build(CachedTelemetry(frame(null), now), 0, PanelConfig(), now + 1_000L, cellKnownAtMillis = null)
        assertEquals("", tile.cell)
    }

    @Test
    fun mixedSeriesKeepsTheFieldForTwentyFourHours() {
        val store = TelemetryHistoryStore(MapStore())
        val known = now - 3_600_000L
        store.record(frame(70), known)
        store.record(frame(null), now)
        assertEquals(known, store.lastKnownCellMillis())
        assertTrue(CellVisibility.isVisible(null, known, now))
        assertFalse(CellVisibility.isVisible(null, known, now + CellVisibility.WINDOW_MILLIS))
        val tile = ClimateTileModel.build(CachedTelemetry(frame(null), now), 0, PanelConfig(), now + 1_000L, cellKnownAtMillis = known)
        assertEquals("Panel --", tile.cell)
    }

    @Test
    fun knownValueShowsTheFieldAgain() {
        assertTrue(CellVisibility.isVisible(55, null, now))
        val tile = ClimateTileModel.build(CachedTelemetry(frame(55), now), 0, PanelConfig(), now + 1_000L)
        assertEquals("Panel 55 %", tile.cell)
    }

    @Test
    fun windowBoundaryIsInclusive() {
        val known = now - CellVisibility.WINDOW_MILLIS
        assertTrue(CellVisibility.isVisible(null, known, now))
        assertFalse(CellVisibility.isVisible(null, known, now + 1L))
    }

    @Test
    fun recordIgnoresAnUnsetClockAndAnOlderTime() {
        val store = TelemetryHistoryStore(MapStore())
        store.record(frame(70), TelemetryHistory.MIN_VALID_MILLIS - 1L)
        assertNull(store.lastKnownCellMillis())
        store.record(frame(70), now)
        store.record(frame(60), now - 1_000L)
        assertEquals(now, store.lastKnownCellMillis())
    }
}
