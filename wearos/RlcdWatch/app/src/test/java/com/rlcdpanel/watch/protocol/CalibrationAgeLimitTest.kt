package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `calib_max_age_d` drives the warning sign, the summary line and the notice instead of the fixed 365 days. */
class CalibrationAgeLimitTest {
    private class MemoryPrefs : AgeDuePrefs {
        val map = HashMap<String, Long>()
        override fun getLong(key: String): Long? = map[key]
        override fun putLong(key: String, value: Long) { map[key] = value }
    }

    private val names: (CalibrationAgeRow) -> String? = { it.name.ifEmpty { null } }
    private val ok = mapOf(1 to "OK")

    private fun row(days: Int?) = CalibrationAgeRow(1, "Kitchen", "2025-01-01", days)

    private fun config(limit: String?) = PanelConfig(limit?.let { mapOf("calib_max_age_d" to it) } ?: emptyMap())

    private fun planned(days: Int, cfg: PanelConfig) =
        CalibrationAgeDue(MemoryPrefs()) { 1_000_000_000_000L }.plan(listOf(row(days)), ok, names, cfg.calibMaxAgeDays).size

    private fun warns(days: Int, cfg: PanelConfig): Boolean {
        val text = CalibrationText.ageLine(row(days), "x", cfg.calibMaxAgeDays)
        val summary = CalibrationAgeSummary.oldestLine(listOf(row(days)), names, cfg.calibMaxAgeDays)!!
        assertEquals(text.endsWith("⚠"), summary.endsWith("⚠"))
        return text.endsWith("⚠")
    }

    @Test
    fun limit90WarnsOnlyAbove90() {
        val cfg = config("90")
        assertEquals(90, cfg.calibMaxAgeDays)
        assertFalse(row(90).isOld(cfg.calibMaxAgeDays))
        assertTrue(row(91).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(90, cfg))
        assertEquals(1, planned(91, cfg))
        assertFalse(warns(90, cfg))
        assertTrue(warns(91, cfg))
    }

    @Test
    fun limit0GivesNoWarning() {
        val cfg = config("0")
        assertEquals(0, cfg.calibMaxAgeDays)
        assertFalse(row(9999).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(9999, cfg))
        assertFalse(warns(9999, cfg))
    }

    @Test
    fun missingKeyKeeps365Days() {
        val cfg = config(null)
        assertEquals(365, cfg.calibMaxAgeDays)
        assertFalse(row(365).isOld(cfg.calibMaxAgeDays))
        assertTrue(row(366).isOld(cfg.calibMaxAgeDays))
        assertEquals(0, planned(365, cfg))
        assertEquals(1, planned(366, cfg))
        assertFalse(warns(365, cfg))
        assertTrue(warns(366, cfg))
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
