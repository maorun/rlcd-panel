package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CalibrationAgeReplyTest {

    private fun fixtureLines(): List<String> {
        val reply = ReplyAssembler().append(Fixtures.file("calib_age_reply_sample.txt").readBytes())
        return (reply as ConsoleReply.Frame).lines
    }

    private val head = listOf("BEGIN CALIB AGE", CalibrationAgeReply.HEADER)

    private fun rows(vararg first: String): List<String> = first.toList() + (first.size until 11).map { "$it,,," }

    private fun assertBad(vararg first: String) {
        try {
            CalibrationAgeReply.parse(head + rows(*first))
            fail("no error for ${first.toList()}")
        } catch (e: ParseException) {
            assertEquals(first.first(), e.line)
        }
    }

    @Test
    fun parsesTheSharedFixture() {
        val rows = CalibrationAgeReply.parse(fixtureLines())
        assertEquals(11, rows.size)
        assertEquals(CalibrationAgeRow(0, "Hall", "2026-11-20", 8), rows[0])
        assertEquals(CalibrationAgeRow(1, "Cellar", "2026-11-28", 0), rows[1])
        assertEquals(CalibrationAgeRow(2, "", "2025-11-27", 366), rows[2])
        assertEquals(CalibrationAgeRow(3, "", null, null), rows[3])
    }

    @Test
    fun textAndWarning() {
        val rows = CalibrationAgeReply.parse(fixtureLines())
        assertEquals("Calibrated 8 days ago", rows[0].text)
        assertFalse(rows[0].isOld)
        assertEquals("Calibrated today", rows[1].text)
        assertEquals("Calibrated 366 days ago", rows[2].text)
        assertTrue(rows[2].isOld)
        assertEquals("Calibration date unknown", rows[3].text)
        assertFalse(rows[3].isOld)
        assertEquals("Calibrated 1 day ago", CalibrationAgeRow(1, "", "2026-11-27", 1).text)
        assertFalse(CalibrationAgeRow(1, "", "2025-11-28", 365).isOld) // 365 days is no warning
        val noDays = CalibrationAgeRow(1, "", "2026-11-27", null) // untrusted panel clock
        assertEquals("Calibrated on 2026-11-27", noDays.text)
        assertFalse(noDays.isOld)
        assertNull(rows[3].days)
    }

    @Test
    fun rejectsBadRows() {
        assertBad("0,Hall,2026-11-20")
        assertBad("0,Hall,2026-11-20,8,1")
        assertBad("1,Hall,2026-11-20,8")
        assertBad("0,Hall,2026-13-20,8")
        assertBad("0,Hall,2026-02-30,8")
        assertBad("0,Hall,2026-1-20,8")
        assertBad("0,Hall,,8")
        assertBad("0,Hall,2026-11-20,-1")
        assertBad("0,Hall,2026-11-20,08")
        assertBad("0,Hall,2026-11-20,x")
        assertBad("00,Hall,2026-11-20,8")
        assertBad("0,Hall,2026-11-20,1234567")
    }

    @Test
    fun acceptsALeapDay() {
        assertEquals("2028-02-29", CalibrationAgeReply.parse(head + rows("0,,2028-02-29,1"))[0].date)
    }

    @Test
    fun rejectsAMissingHeadAndMissingRows() {
        try {
            CalibrationAgeReply.parse(rows("0,Hall,2026-11-20,8"))
            fail("no error without a head")
        } catch (e: ParseException) {
            assertEquals("BEGIN CALIB AGE", e.line)
        }
        try {
            CalibrationAgeReply.parse(listOf("BEGIN CALIB AGE", "sensor,date"))
            fail("no error for a wrong header")
        } catch (e: ParseException) {
            assertEquals(CalibrationAgeReply.HEADER, e.line)
        }
        try {
            CalibrationAgeReply.parse(head + rows("0,Hall,2026-11-20,8").dropLast(1))
            fail("no error for ten rows")
        } catch (e: ParseException) {
            // expected
        }
    }
}

class CalibrationAgeLineTest {
    private fun rows(): List<CalibrationAgeRow> {
        val reply = ReplyAssembler().append(Fixtures.file("calib_age_reply_sample.txt").readBytes())
        return CalibrationAgeReply.parse((reply as ConsoleReply.Frame).lines)
    }

    @Test
    fun sharedFixtureGivesShortRows() {
        val rows = rows()
        assertEquals("Hall 8 d", CalibrationText.ageLine(rows[0], "Onboard"))
        assertEquals("Cellar 0 d", CalibrationText.ageLine(rows[1], "Slot 1"))
        assertEquals("Slot 2 366 d ⚠", CalibrationText.ageLine(rows[2], "Slot 2"))
        assertEquals("Slot 3 --", CalibrationText.ageLine(rows[3], "Slot 3"))
    }

    @Test
    fun warnsOnlyAbove365Days() {
        assertEquals("Hall 365 d", CalibrationText.ageLine(CalibrationAgeRow(0, "Hall", "2025-11-28", 365), "x"))
        assertEquals("Hall 366 d ⚠", CalibrationText.ageLine(CalibrationAgeRow(0, "Hall", "2025-11-27", 366), "x"))
    }

    @Test
    fun dateWithoutDayCountShowsQuestionMark() {
        assertEquals("Hall ?", CalibrationText.ageLine(CalibrationAgeRow(0, "Hall", "2026-11-27", null), "x"))
    }
}
