package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatWatchTest {
    private val watch = HeatWatch()

    @Test
    fun firstReadGivesNoTile() {
        assertTrue(watch.update(0b101).isEmpty())
    }

    @Test
    fun risingBitGivesTile() {
        watch.update(0)
        assertEquals(listOf(0, 3), watch.update(0b1001))
    }

    @Test
    fun equalMaskGivesNoTile() {
        watch.update(0b10)
        assertTrue(watch.update(0b10).isEmpty())
    }

    @Test
    fun fallingBitGivesNoTileAndRisesAgain() {
        watch.update(0b10)
        assertTrue(watch.update(0).isEmpty())
        assertEquals(listOf(1), watch.update(0b10))
    }

    @Test
    fun missingFieldGivesNoTileAndKeepsMask() {
        watch.update(0b10)
        assertTrue(watch.update(null).isEmpty())
        assertTrue(watch.update(0b10).isEmpty())
        assertEquals(listOf(2), watch.update(0b110))
    }

    @Test
    fun missingFieldBeforeFirstReadStaysFirstRead() {
        assertTrue(watch.update(null).isEmpty())
        assertTrue(watch.update(0b1).isEmpty())
    }

    @Test
    fun bitsAboveTileTenGiveNoTile() {
        watch.update(0)
        assertTrue(watch.update(1 shl 11).isEmpty())
    }

    @Test
    fun buildsMessageAndDistinctNotificationIds() {
        assertEquals("Heat: Kitchen", HeatWatch.message("Kitchen"))
        val ids = (0 until HeatWatch.TILE_COUNT).map { HeatWatch.notificationId(it) }
        assertEquals(HeatWatch.TILE_COUNT, ids.toSet().size)
        assertEquals(2700, ids.first())
        assertEquals(2710, ids.last())
    }

    @Test
    fun idsDifferFromOtherWatches() {
        val heat = (0 until HeatWatch.TILE_COUNT).map { HeatWatch.notificationId(it) }.toSet()
        val window = (0 until WindowWatch.TILE_COUNT).map { WindowWatch.notificationId(it) }.toSet()
        val reception = (1..10).map { ReceptionWatch.notificationId(it) }.toSet()
        val drift = (0 until DriftWatch.TILE_COUNT).map { DriftWatch.notificationId(it) }.toSet()
        assertTrue(heat.intersect(window).isEmpty())
        assertTrue(heat.intersect(reception).isEmpty())
        assertTrue(heat.intersect(drift).isEmpty())
    }
}
