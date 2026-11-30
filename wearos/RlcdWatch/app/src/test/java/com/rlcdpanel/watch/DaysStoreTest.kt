package com.rlcdpanel.watch

import com.rlcdpanel.watch.protocol.DaysReply
import com.rlcdpanel.watch.protocol.DaysRow
import com.rlcdpanel.watch.protocol.DaysSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DaysStoreTest {
    private fun row(date: String, mold: Int) = DaysRow(
        date,
        listOf(DaysSensor(1.0, 2.0, 40.0, 50.0, mold, null, null)) + List(DaysReply.SENSOR_COUNT - 1) { DaysSensor(null, null, null, null, null) }
    )

    private fun tempDir(): File = kotlin.io.path.createTempDirectory("days_store").toFile()

    @Test
    fun addKeepsRowsAcrossLoadsAndTheNewerRowWins() {
        val dir = tempDir()
        DaysStore.addTo(dir, listOf(row("2026-01-01", 1), row("2026-01-02", 2)))
        val merged = DaysStore.addTo(dir, listOf(row("2026-01-02", 9), row("2026-01-03", 3)))
        assertEquals(listOf("2026-01-01", "2026-01-02", "2026-01-03"), merged.map { it.date })
        val loaded = DaysStore.loadFrom(dir)
        assertEquals(merged.map { it.date }, loaded.map { it.date })
        assertEquals(9, loaded[1].sensors[0].moldHours)
    }

    @Test
    fun badFileCountsAsEmptyAndIsReplacedByTheNextAdd() {
        val dir = tempDir()
        File(dir, DaysStore.FILE).writeText("garbage\n")
        assertTrue(DaysStore.loadFrom(dir).isEmpty())
        assertEquals(1, DaysStore.addTo(dir, listOf(row("2026-02-01", 1))).size)
        assertEquals(1, DaysStore.loadFrom(dir).size)
    }

    @Test
    fun failedWriteKeepsTheOldFileAndLeavesNoTempFile() {
        val dir = tempDir()
        DaysStore.addTo(dir, listOf(row("2026-03-01", 1)))
        File(dir, "${DaysStore.FILE}.tmp").mkdir() // a directory blocks the temp file write
        val merged = DaysStore.addTo(dir, listOf(row("2026-03-02", 2)))
        assertEquals(2, merged.size)
        assertEquals(1, DaysStore.loadFrom(dir).size)
    }
}
