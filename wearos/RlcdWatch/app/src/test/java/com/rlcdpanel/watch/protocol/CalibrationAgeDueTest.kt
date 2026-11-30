package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationAgeDueTest {
    private class MemoryPrefs : AgeDuePrefs {
        val map = HashMap<String, Long>()
        override fun getLong(key: String): Long? = map[key]
        override fun putLong(key: String, value: Long) { map[key] = value }
    }

    private val day = 24L * 60 * 60 * 1000
    private var now = 1_000_000_000_000L
    private val prefs = MemoryPrefs()
    private val due = CalibrationAgeDue(prefs) { now }
    private val names: (CalibrationAgeRow) -> String? = { row -> row.name.ifEmpty { if (row.sensor == 0) "Onboard" else null } }
    private val ok = mapOf(0 to "OK", 1 to "OK", 2 to "OK")

    private fun row(sensor: Int, name: String, days: Int?, date: String? = if (days == null) null else "2025-01-01") =
        CalibrationAgeRow(sensor, name, date, days)

    private fun planAndShow(rows: List<CalibrationAgeRow>, states: Map<Int, String?> = ok): List<CalibrationAgeDueAlert> =
        due.plan(rows, states, names).also { list -> list.forEach { due.markShown(it) } }

    @Test
    fun firstNoticeForOldSensor() {
        val plan = planAndShow(listOf(row(1, "Kitchen", 366)))
        assertEquals(1, plan.size)
        assertEquals("Calibrate Kitchen", plan[0].message)
        assertEquals(CalibrationAgeDue.NOTIFICATION_ID_BASE + 1, plan[0].notificationId)
    }

    @Test
    fun exactly365DaysIsNotDue() {
        assertTrue(due.plan(listOf(row(1, "Kitchen", 365)), ok, names).isEmpty())
    }

    @Test
    fun quietTimeBlocksUntilThirtyDays() {
        planAndShow(listOf(row(1, "Kitchen", 400)))
        now += 30 * day - 1
        assertTrue(due.plan(listOf(row(1, "Kitchen", 400)), ok, names).isEmpty())
        now += 1
        assertEquals(1, due.plan(listOf(row(1, "Kitchen", 430)), ok, names).size)
    }

    @Test
    fun planAloneStartsNoQuietTime() {
        due.plan(listOf(row(1, "Kitchen", 400)), ok, names)
        assertEquals(1, due.plan(listOf(row(1, "Kitchen", 400)), ok, names).size)
    }

    @Test
    fun quietTimeIsPerSensor() {
        planAndShow(listOf(row(1, "Kitchen", 400)))
        now += day
        val plan = due.plan(listOf(row(1, "Kitchen", 401), row(2, "Bath", 500)), ok, names)
        assertEquals(listOf(2), plan.map { it.sensor })
    }

    @Test
    fun futureStampCountsAsExpired() {
        prefs.map["shown_ms_1"] = now + day
        assertEquals(1, due.plan(listOf(row(1, "Kitchen", 400)), ok, names).size)
    }

    @Test
    fun emptySlotIsNotDue() {
        assertTrue(due.plan(listOf(row(3, "", 500)), ok + (3 to "OK"), names).isEmpty())
    }

    @Test
    fun rowWithoutDaysOrDateIsNotDue() {
        assertTrue(due.plan(listOf(row(1, "Kitchen", null), row(2, "Bath", null, date = "2025-01-01")), ok, names).isEmpty())
    }

    @Test
    fun onlyOkStaleAndBatlowStatesAreDue() {
        val rows = (0..4).map { row(it, "S$it", 400) }
        val states = mapOf(0 to "OK", 1 to "STALE", 2 to "BATLOW", 3 to "EMPTY", 4 to null)
        assertEquals(listOf(0, 1, 2), due.plan(rows, states, { it.name }).map { it.sensor })
    }

    @Test
    fun sensorWithoutStatusIsNotDue() {
        assertTrue(due.plan(listOf(row(1, "Kitchen", 400)), emptyMap(), names).isEmpty())
    }

    @Test
    fun emptySlotWithRealResolverIsNotDue() {
        val config = PanelConfig(mapOf("slot2_mac" to "AA:BB:CC:DD:EE:02"))
        val real: (CalibrationAgeRow) -> String? = { CalibrationAgeDue.sensorName(it, config) }
        assertTrue(due.plan(listOf(row(3, "", 900)), mapOf(3 to "OK"), real).isEmpty())
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun sensorNameUsesRowNameThenOnboardThenFixedMacSlot() {
        val config = PanelConfig(mapOf("slot2_mac" to "AA:BB:CC:DD:EE:02"))
        assertEquals("Kitchen", CalibrationAgeDue.sensorName(row(1, "Kitchen", 400), config))
        assertEquals(config.tileName(0), CalibrationAgeDue.sensorName(row(0, "", 400), config))
        assertEquals(config.tileName(2), CalibrationAgeDue.sensorName(row(2, "", 400), config))
        assertNull(CalibrationAgeDue.sensorName(row(3, "", 400), config))
    }

    @Test
    fun twoDueSensorsKeepRowOrderAndOwnIds() {
        val plan = due.plan(listOf(row(2, "Bath", 500), row(1, "Kitchen", 400)), ok, names)
        assertEquals(listOf("Calibrate Bath", "Calibrate Kitchen"), plan.map { it.message })
        assertEquals(listOf(2602, 2601), plan.map { it.notificationId })
    }

    @Test
    fun deliverStartsGateOnlyForPostedAlerts() {
        val plan = due.plan(listOf(row(1, "Kitchen", 400), row(2, "Bath", 500)), ok, names)
        val shown = due.deliver(plan) { it.sensor == 2 }
        assertTrue(shown)
        val again = due.plan(listOf(row(1, "Kitchen", 400), row(2, "Bath", 500)), ok, names)
        assertEquals(listOf(1), again.map { it.sensor })
        assertEquals(setOf("shown_ms_2"), prefs.map.keys)
    }

    @Test
    fun deliverWithoutPostKeepsGateOpenAndReportsFalse() {
        val plan = due.plan(listOf(row(1, "Kitchen", 400)), ok, names)
        assertEquals(false, due.deliver(plan) { false })
        assertTrue(prefs.map.isEmpty())
    }
}
