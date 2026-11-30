package com.rlcdpanel.phone.service

import com.rlcdpanel.phone.CalibrationText
import com.rlcdpanel.phone.protocol.CalibrationAgeRow
import com.rlcdpanel.phone.protocol.PanelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `calib_max_age_d` drives the warning symbol and the notice instead of the fixed 365 days. */
class CalibrationAgeLimitTest {
    private class MemoryPrefs : AgeNoticePrefs {
        val map = HashMap<String, Long>()
        override fun getLong(key: String): Long? = map[key]
        override fun putLong(key: String, value: Long) { map[key] = value }
    }

    private val names: (CalibrationAgeRow) -> String? = { it.name.ifEmpty { null } }

    private fun row(days: Int?) = CalibrationAgeRow(1, "Kitchen", "2025-01-01", days)

    private fun config(limit: String?) = PanelConfig(limit?.let { mapOf("calib_max_age_d" to it) } ?: emptyMap())

    private fun planned(days: Int, cfg: PanelConfig) =
        CalibrationAgeNotice(MemoryPrefs()) { 1_000_000_000_000L }.plan(listOf(row(days)), names, cfg.calibMaxAgeDays).size

    @Test
    fun limit90WarnsOnlyAbove90() {
        val cfg = config("90")
        assertEquals(90, cfg.calibMaxAgeDays)
        assertFalse(row(90).isOld(cfg.calibMaxAgeDays))
        assertTrue(row(91).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(90, cfg))
        assertEquals(1, planned(91, cfg))
        assertTrue(CalibrationText.ageLine(row(91), cfg.calibMaxAgeDays).endsWith("⚠"))
        assertFalse(CalibrationText.ageLine(row(90), cfg.calibMaxAgeDays).endsWith("⚠"))
    }

    @Test
    fun limit0GivesNoWarning() {
        val cfg = config("0")
        assertEquals(0, cfg.calibMaxAgeDays)
        assertFalse(row(9999).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(9999, cfg))
        assertFalse(CalibrationText.ageLine(row(9999), cfg.calibMaxAgeDays).endsWith("⚠"))
    }

    @Test
    fun missingKeyKeeps365Days() {
        val cfg = config(null)
        assertEquals(365, cfg.calibMaxAgeDays)
        assertFalse(row(365).isOld(cfg.calibMaxAgeDays))
        assertTrue(row(366).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(365, cfg))
        assertEquals(1, planned(366, cfg))
    }

    @Test
    fun badValueKeeps365Days() {
        assertEquals(365, config("abc").calibMaxAgeDays)
        assertEquals(365, config("731").calibMaxAgeDays)
        assertEquals(365, config("89").calibMaxAgeDays)
        assertEquals(365, config("-1").calibMaxAgeDays)
    }

    @Test
    fun limitPlusOneDayWarns() {
        for (limit in listOf(90, 200, 730)) {
            val cfg = config(limit.toString())
            assertFalse(row(limit).isOld(cfg.calibMaxAgeDays))
            assertTrue(row(limit + 1).isOld(cfg.calibMaxAgeDays))
        }
    }
}
