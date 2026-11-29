package com.rlcdpanel.phone.service

import com.rlcdpanel.phone.protocol.CalibrationAgeRow
import com.rlcdpanel.phone.protocol.PanelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationAgeNoticeTest {
    private class MemoryPrefs : AgeNoticePrefs {
        val map = HashMap<String, Long>()
        override fun getLong(key: String): Long? = map[key]
        override fun putLong(key: String, value: Long) { map[key] = value }
    }

    private val day = 24L * 60 * 60 * 1000
    private var now = 1_000_000_000_000L
    private val prefs = MemoryPrefs()
    private val notice = CalibrationAgeNotice(prefs) { now }
    private val names: (CalibrationAgeRow) -> String? = { row -> row.name.ifEmpty { if (row.sensor == 0) "Onboard" else null } }

    private fun row(sensor: Int, name: String, days: Int?, date: String? = if (days == null) null else "2025-01-01") =
        CalibrationAgeRow(sensor, name, date, days)

    private fun planAndPost(rows: List<CalibrationAgeRow>): List<CalibrationAgeAlert> =
        notice.plan(rows, names).also { list -> list.forEach { notice.markPosted(it) } }

    @Test
    fun oldSensorGivesOneNotice() {
        val plan = planAndPost(listOf(row(1, "Kitchen", 366)))
        assertEquals(1, plan.size)
        assertEquals("Calibrate Kitchen", plan[0].message)
        assertEquals(CalibrationAgeNotice.NOTIFICATION_ID_BASE + 1, plan[0].notificationId)
    }

    @Test
    fun exactly365DaysGivesNoNotice() {
        assertTrue(notice.plan(listOf(row(1, "Kitchen", 365)), names).isEmpty())
    }

    @Test
    fun secondCallInsideThirtyDaysGivesNoNotice() {
        planAndPost(listOf(row(1, "Kitchen", 400)))
        now += 29 * day + day - 1
        assertTrue(notice.plan(listOf(row(1, "Kitchen", 400)), names).isEmpty())
    }

    @Test
    fun noticeReturnsAfterThirtyDays() {
        planAndPost(listOf(row(1, "Kitchen", 400)))
        now += 30 * day
        assertEquals(1, notice.plan(listOf(row(1, "Kitchen", 430)), names).size)
    }

    @Test
    fun gateIsPerSensor() {
        planAndPost(listOf(row(1, "Kitchen", 400)))
        now += day
        val plan = notice.plan(listOf(row(1, "Kitchen", 401), row(2, "Bath", 500)), names)
        assertEquals(listOf("Calibrate Bath"), plan.map { it.message })
    }

    @Test
    fun emptyDateGivesNoNotice() {
        assertTrue(notice.plan(listOf(row(1, "Kitchen", null)), names).isEmpty())
    }

    @Test
    fun emptyDateWithDayCountGivesNoNotice() {
        assertTrue(notice.plan(listOf(CalibrationAgeRow(1, "Kitchen", null, 400)), names).isEmpty())
    }

    @Test
    fun dateWithoutDayCountGivesNoNotice() {
        assertTrue(notice.plan(listOf(row(1, "Kitchen", null, "2025-01-01")), names).isEmpty())
    }

    @Test
    fun emptySlotGivesNoNoticeAndKeepsGateFree() {
        val config = PanelConfig(mapOf("slot2_mac" to "AA:BB:CC:DD:EE:02"))
        val real: (CalibrationAgeRow) -> String? = { CalibrationAgeNotice.sensorName(it, config) }
        assertTrue(notice.plan(listOf(row(3, "", 900)), real).isEmpty())
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun failedPostKeepsGateOpen() {
        assertEquals(1, notice.plan(listOf(row(1, "Kitchen", 400)), names).size)
        assertEquals(1, notice.plan(listOf(row(1, "Kitchen", 400)), names).size)
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun storedStampInTheFutureCountsAsExpired() {
        planAndPost(listOf(row(1, "Kitchen", 400)))
        now -= 5 * day
        assertEquals(1, notice.plan(listOf(row(1, "Kitchen", 400)), names).size)
    }

    @Test
    fun sensorNameUsesRowNameThenOnboardThenFixedMacSlot() {
        val config = PanelConfig(mapOf("slot2_mac" to "AA:BB:CC:DD:EE:02"))
        assertEquals("Kitchen", CalibrationAgeNotice.sensorName(row(1, "Kitchen", 400), config))
        assertEquals(config.tileName(0), CalibrationAgeNotice.sensorName(row(0, "", 400), config))
        assertEquals(config.tileName(2), CalibrationAgeNotice.sensorName(row(2, "", 400), config))
        assertNull(CalibrationAgeNotice.sensorName(row(3, "", 400), config))
    }
}
