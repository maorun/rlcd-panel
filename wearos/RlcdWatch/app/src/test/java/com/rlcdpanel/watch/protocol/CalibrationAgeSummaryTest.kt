package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalibrationAgeSummaryTest {
    private fun row(sensor: Int, name: String, days: Int?, date: String? = if (days == null) null else "2025-01-01") =
        CalibrationAgeRow(sensor, name, date, days)

    private val names: (CalibrationAgeRow) -> String? = { r -> r.name.ifEmpty { if (r.sensor == 0) "Onboard" else null } }

    @Test
    fun oldestRowWins() {
        val line = CalibrationAgeSummary.oldestLine(listOf(row(0, "", 10), row(1, "Kitchen", 400), row(2, "Bath", 20)), names)
        assertEquals("Oldest calibration: Kitchen 400 d ⚠", line)
    }

    @Test
    fun youngSensorHasNoWarning() {
        assertEquals("Oldest calibration: Bath 20 d", CalibrationAgeSummary.oldestLine(listOf(row(2, "Bath", 20)), names))
    }

    @Test
    fun emptyDateAndEmptySlotAreSkipped() {
        val rows = listOf(row(1, "Kitchen", null), row(3, "", 900), row(2, "Bath", 5))
        assertEquals("Oldest calibration: Bath 5 d", CalibrationAgeSummary.oldestLine(rows, names))
    }

    @Test
    fun noUsableRowGivesNull() {
        assertNull(CalibrationAgeSummary.oldestLine(listOf(row(1, "Kitchen", null)), names))
        assertNull(CalibrationAgeSummary.oldestLine(null, names))
    }

    @Test
    fun tieKeepsTheFirstRow() {
        val rows = listOf(row(1, "Kitchen", 400), row(2, "Bath", 400))
        assertEquals("Oldest calibration: Kitchen 400 d \u26A0", CalibrationAgeSummary.oldestLine(rows, names))
    }

    @Test
    fun sensorNameUsesRowNameThenOnboardThenFixedMacSlot() {
        val config = PanelConfig(mapOf("slot2_mac" to "AA:BB:CC:DD:EE:02"))
        assertEquals("Kitchen", CalibrationAgeSummary.sensorName(row(1, "Kitchen", 400), config))
        assertEquals(config.tileName(0), CalibrationAgeSummary.sensorName(row(0, "", 400), config))
        assertEquals(config.tileName(2), CalibrationAgeSummary.sensorName(row(2, "", 400), config))
        assertNull(CalibrationAgeSummary.sensorName(row(3, "", 400), config))
    }
}
