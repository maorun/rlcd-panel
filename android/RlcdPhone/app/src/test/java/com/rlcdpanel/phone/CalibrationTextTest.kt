package com.rlcdpanel.phone

import com.rlcdpanel.phone.protocol.CalibrationAgeReply
import com.rlcdpanel.phone.protocol.CalibrationAgeRow
import com.rlcdpanel.phone.protocol.CalibrationReply
import com.rlcdpanel.phone.protocol.ConsoleReply
import com.rlcdpanel.phone.protocol.Fixtures
import com.rlcdpanel.phone.protocol.ReplyAssembler
import org.junit.Assert.assertEquals
import org.junit.Test

class CalibrationTextTest {
    @Test
    fun excludedRowsNameTheReason() {
        val stale = CalibrationReply.Excluded("slot2", CalibrationReply.Reason.STALE)
        val outdoor = CalibrationReply.Excluded("slot3", CalibrationReply.Reason.OUTDOOR)
        assertEquals("SKIP slot2: veraltet", CalibrationText.excluded(stale))
        assertEquals("SKIP slot3: Außensensor", CalibrationText.excluded(outdoor))
    }

    private fun fixtureRows(): List<CalibrationAgeRow> {
        val reply = ReplyAssembler().append(Fixtures.file("calib_age_reply_sample.txt").readBytes())
        return CalibrationAgeReply.parse((reply as ConsoleReply.Frame).lines)
    }

    @Test
    fun ageLineOfAKnownDate() {
        val rows = fixtureRows()
        assertEquals("Hall: Calibrated 8 days ago", CalibrationText.ageLine(rows[0]))
        assertEquals("Cellar: Calibrated today", CalibrationText.ageLine(rows[1]))
    }

    @Test
    fun ageLineOfAnEmptyDate() {
        assertEquals("Slot 3: Not calibrated", CalibrationText.ageLine(fixtureRows()[3]))
        assertEquals("Onboard: Not calibrated", CalibrationText.ageLine(CalibrationAgeRow(0, "", null, null)))
    }

    @Test
    fun ageLineOfEmptyDays() {
        assertEquals("Hall: Clock not set", CalibrationText.ageLine(CalibrationAgeRow(0, "Hall", "2026-11-20", null)))
    }

    @Test
    fun ageLineWarnsOnlyAbove365Days() {
        assertEquals("Slot 1: Calibrated 365 days ago", CalibrationText.ageLine(CalibrationAgeRow(1, "", "2025-11-28", 365)))
        assertEquals("Slot 2: Calibrated 366 days ago \u26A0", CalibrationText.ageLine(fixtureRows()[2]))
    }
}
