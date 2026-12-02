package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Reads `tests/fixtures/battery_cal_reply_sample.txt`, the file of the macOS tests. */
class BatteryCalReplyTest {

    private fun fixtureReply(): ConsoleReply? =
        ReplyAssembler().append(Fixtures.file("battery_cal_reply_sample.txt").readBytes())

    private fun assertBad(line: String, lines: List<String>) {
        try {
            BatteryCalReply.parse(lines)
            fail("no error for $line")
        } catch (e: ParseException) {
            assertEquals(line, e.line)
        }
    }

    @Test
    fun fixtureGivesPanelMeasuredAndProposal() {
        val r = BatteryCalReply.parse((fixtureReply() as ConsoleReply.Frame).lines)
        assertEquals(3700, r.measured)
        assertEquals(3650, r.panel)
        assertEquals(10, r.offset)
        assertEquals(CalibrationProposal("battery_offset_mv", "60"), r.proposal)
    }

    @Test
    fun badNumberThrows() {
        val head = "BATTERY CAL measured=37x0 panel=3650 offset=10"
        assertBad(head, listOf(head, "battery_offset_mv=60"))
        val noPanel = "BATTERY CAL measured=3700 panel=--- offset=10"
        assertBad(noPanel, listOf(noPanel, "battery_offset_mv=60"))
        val range = "BATTERY CAL measured=9999 panel=3650 offset=10"
        assertBad(range, listOf(range, "battery_offset_mv=60"))
    }

    @Test
    fun proposalOutsideTheKeyRangeThrows() {
        assertBad(
            "battery_offset_mv=301",
            listOf("BATTERY CAL measured=3700 panel=3650 offset=10", "battery_offset_mv=301")
        )
    }

    @Test
    fun nonNumericProposalThrows() {
        for (bad in listOf("battery_offset_mv=abc", "battery_offset_mv=", "battery_offset_mv=1.5")) {
            assertBad(bad, listOf("BATTERY CAL measured=3700 panel=3650 offset=10", bad))
        }
    }

    @Test
    fun leadingZeroOrRepeatedProposalThrows() {
        val head = "BATTERY CAL measured=3700 panel=3650 offset=10"
        assertBad("battery_offset_mv=060", listOf(head, "battery_offset_mv=060"))
        assertBad("battery_offset_mv=70", listOf(head, "battery_offset_mv=60", "battery_offset_mv=70"))
    }

    @Test
    fun repeatedKeyInReplyLineThrows() {
        val dup = "BATTERY CAL measured=3700 measured=3701 offset=10"
        assertBad(dup, listOf(dup, "battery_offset_mv=60"))
    }

    @Test
    fun missingProposalLineThrows() {
        assertBad("battery_offset_mv", listOf("BATTERY CAL measured=3700 panel=3650 offset=10"))
        assertBad("BATTERY CAL", listOf("battery_offset_mv=60"))
    }

    @Test
    fun wrongCrcLineIsCorrupt() {
        val text = Fixtures.file("battery_cal_reply_sample.txt").readText().replace("CRC32 6d7c0853", "CRC32 6d7c0854")
        assertTrue(ReplyAssembler().append(text.toByteArray()) is ConsoleReply.Corrupt)
    }

    @Test
    fun errBadArgIsAStatusReplyAndNoFrame() {
        val reply = ReplyAssembler().append("ERR BAD_ARG\n".toByteArray())
        assertEquals(ConsoleReply.Status("ERR BAD_ARG"), reply)
        assertBad("BATTERY CAL", listOf("ERR BAD_ARG"))
        assertEquals("Spannung außerhalb 2500 bis 4400 mV", BatteryCalText.status("ERR BAD_ARG"))
        assertEquals("Keine Batteriezelle erkannt", BatteryCalText.status("ERR NO_BATTERY"))
    }

    @Test
    fun errNoBatteryIsAStatusReplyAndNoFrame() {
        val reply = ReplyAssembler().append("ERR NO_BATTERY\n".toByteArray())
        assertEquals(ConsoleReply.Status("ERR NO_BATTERY"), reply)
        assertBad("BATTERY CAL", listOf("ERR NO_BATTERY"))
    }

    @Test
    fun commandAcceptsOnlyTheFirmwareRange() {
        assertEquals("BATTERY CAL 3700", BatteryCalCommand.line(3700))
        assertEquals(3700, BatteryCalCommand.parseMillivolts(" 3700 "))
        assertNull(BatteryCalCommand.parseMillivolts("3.7"))
        assertNull(BatteryCalCommand.parseMillivolts("2499"))
        assertNull(BatteryCalCommand.parseMillivolts("4401"))
        assertNull(BatteryCalCommand.parseMillivolts(""))
        try {
            BatteryCalCommand.line(2499)
            fail("no error for 2499")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun changesFollowTheActiveOffset() {
        val r = BatteryCalReply.parse(listOf("BATTERY CAL measured=3700 panel=3650 offset=10", "battery_offset_mv=60"))
        assertEquals(listOf(r.proposal), r.changes(emptyMap()))
        assertEquals(listOf(r.proposal), r.changes(mapOf("battery_offset_mv" to "10")))
        assertTrue(r.changes(mapOf("battery_offset_mv" to "60")).isEmpty())
    }
}
