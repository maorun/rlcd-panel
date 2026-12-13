package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {
    @Test
    fun overnightWindowIncludesStartAndExcludesEnd() {
        assertFalse(QuietHours.isActive(21, 22, 7))
        assertTrue(QuietHours.isActive(22, 22, 7))
        assertTrue(QuietHours.isActive(0, 22, 7))
        assertTrue(QuietHours.isActive(6, 22, 7))
        assertFalse(QuietHours.isActive(7, 22, 7))
        assertFalse(QuietHours.isActive(12, 22, 7))
    }

    @Test
    fun daytimeWindowIncludesStartAndExcludesEnd() {
        assertFalse(QuietHours.isActive(8, 9, 17))
        assertTrue(QuietHours.isActive(9, 9, 17))
        assertTrue(QuietHours.isActive(16, 9, 17))
        assertFalse(QuietHours.isActive(17, 9, 17))
    }

    @Test
    fun equalBoundsOrInvalidHoursDisableQuietHours() {
        assertFalse(QuietHours.isActive(22, 22, 22))
        assertFalse(QuietHours.isActive(0, 0, 0))
        assertFalse(QuietHours.isActive(-1, 22, 7))
        assertFalse(QuietHours.isActive(24, 22, 7))
        assertFalse(QuietHours.isActive(22, 24, 7))
        assertFalse(QuietHours.isActive(22, 22, 24))
    }

    @Test
    fun readsBoundsFromPanelConfigWithDefaults() {
        val empty = PanelConfig()
        assertEquals(22, empty.quietHoursStartHour)
        assertEquals(7, empty.quietHoursEndHour)
        assertTrue(QuietHours.isActive(empty, hour = 23))
        assertFalse(QuietHours.isActive(empty, hour = 8))

        val custom = PanelConfig(mapOf("quiet_hours_start_hour" to "21", "quiet_hours_end_hour" to "6"))
        assertEquals(21, custom.quietHoursStartHour)
        assertEquals(6, custom.quietHoursEndHour)
        assertTrue(QuietHours.isActive(custom, hour = 21))
        assertFalse(QuietHours.isActive(custom, hour = 6))

        val disabled = PanelConfig(mapOf("quiet_hours_start_hour" to "0", "quiet_hours_end_hour" to "0"))
        assertFalse(QuietHours.isActive(disabled, hour = 23))

        val invalid = PanelConfig(mapOf("quiet_hours_start_hour" to "25", "quiet_hours_end_hour" to "abc"))
        assertEquals(22, invalid.quietHoursStartHour)
        assertEquals(7, invalid.quietHoursEndHour)
        assertTrue(QuietHours.isActive(invalid, hour = 23))
    }

    @Test
    fun dndAndRingerModeSuppressionRules() {
        // INTERRUPTION_FILTER_ALL = 1, PRIORITY = 2, NONE = 3, ALARMS = 4, UNKNOWN = 0
        // RINGER_MODE_SILENT = 0, VIBRATE = 1, NORMAL = 2
        assertFalse(QuietHours.shouldSuppressNotification(1, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressNotification(2, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressNotification(3, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressNotification(4, quietHoursActive = false))
        assertFalse(QuietHours.shouldSuppressNotification(0, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressNotification(1, quietHoursActive = true))

        assertFalse(QuietHours.shouldSuppressVibration(1, ringerMode = 2, quietHoursActive = false))
        assertFalse(QuietHours.shouldSuppressVibration(1, ringerMode = 1, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressVibration(1, ringerMode = 0, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressVibration(2, ringerMode = 2, quietHoursActive = false))
        assertTrue(QuietHours.shouldSuppressVibration(1, ringerMode = 2, quietHoursActive = true))
    }
}
