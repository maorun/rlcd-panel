package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotAdoptCommandTest {
    private fun helpLines(): List<String> =
        Fixtures.file("help_reply_sample.txt").readLines().filter { !it.startsWith("CRC32") }

    private fun fixtureLine(): String = Fixtures.file("slot_adopt_reply_sample.txt").readLines().first()

    @Test
    fun commandText() {
        assertEquals("SLOT ADOPT 2", SlotAdoptCommand.line(2))
        assertEquals("SLOT ADOPT 10", SlotAdoptCommand.line(10))
        assertNull(SlotAdoptCommand.line(0))
        assertNull(SlotAdoptCommand.line(11))
    }

    @Test
    fun fixtureReplyGivesMacAndRssi() {
        val adopted = SlotAdoptCommand.parseOk(2, fixtureLine())
        assertEquals(SlotAdoptCommand.Adopted(2, "AA:BB:CC:DD:EE:09", -58), adopted)
        assertEquals(
            "Slot 2: adopted AA:BB:CC:DD:EE:09 (-58 dBm)" to false,
            SlotAdoptCommand.result(2, ConsoleReply.Status(fixtureLine()))
        )
    }

    @Test
    fun badOkLinesGiveNull() {
        assertNull(SlotAdoptCommand.parseOk(3, fixtureLine())) // another slot
        assertNull(SlotAdoptCommand.parseOk(0, "OK SLOT ADOPT 0 AA:BB:CC:DD:EE:09 -58"))
        assertNull(SlotAdoptCommand.parseOk(2, "OK SLOT ADOPT 2 AA:BB -58"))
        assertNull(SlotAdoptCommand.parseOk(2, "OK SLOT ADOPT 2 AA:BB:CC:DD:EE:09 58"))
        assertNull(SlotAdoptCommand.parseOk(2, "OK SLOT ADOPT 2 AA:BB:CC:DD:EE:09"))
        assertNull(SlotAdoptCommand.parseOk(2, "OK SLOT REPLACE 2"))
    }

    @Test
    fun errorTexts() {
        fun text(line: String) = SlotAdoptCommand.result(2, ConsoleReply.Status(line))
        assertEquals("No sensor near the panel" to true, text("ERR NO_CANDIDATE"))
        assertEquals("Move the other sensors away" to true, text("ERR AMBIGUOUS"))
        assertEquals(SlotAdoptCommand.DUPLICATE_MAC_TEXT to true, text("ERR DUPLICATE_MAC"))
        assertEquals(SlotAdoptCommand.READ_ONLY_TEXT to true, text("ERR READ_ONLY"))
        assertEquals(SlotAdoptCommand.NO_CARD_TEXT to true, text("ERR NO_CARD"))
        assertEquals(SlotAdoptCommand.WRITE_FAILED_TEXT to true, text("ERR WRITE_FAILED"))
        assertEquals(SlotAdoptCommand.TOO_LARGE_TEXT to true, text("ERR TOO_LARGE"))
        assertEquals(SlotAdoptCommand.BAD_ARG_TEXT to true, text("ERR BAD_ARG"))
        assertEquals("Panel reports: ERR PERMISSION" to true, text("ERR PERMISSION"))
    }

    @Test
    fun unknownReplyGivesErrorText() {
        assertEquals(SlotAdoptCommand.UNKNOWN_TEXT to true, SlotAdoptCommand.result(2, ConsoleReply.Status("OK SLOT ADOPT 3 AA:BB:CC:DD:EE:09 -58")))
        assertEquals(SlotAdoptCommand.UNKNOWN_TEXT to true, SlotAdoptCommand.result(2, ConsoleReply.Frame(listOf("x"))))
        assertEquals(SlotAdoptCommand.UNKNOWN_TEXT to true, SlotAdoptCommand.result(2, ConsoleReply.Corrupt(ReplyError.Timeout)))
    }

    @Test
    fun longErrLineIsCutAt80Characters() {
        val line = "ERR " + "X".repeat(100)
        assertEquals("Panel reports: ${line.take(80)}" to true, SlotAdoptCommand.result(2, ConsoleReply.Status(line)))
    }

    @Test
    fun buttonShowsWhenHelpListsTheRow() {
        assertTrue(SlotAdoptCommand.isListed(HelpReply.parse(helpLines())))
    }

    @Test
    fun buttonHidesWhenHelpHasNoRow() {
        val all = helpLines()
        val without = all.filter { !it.startsWith("SLOT ADOPT,") }
        assertEquals(all.size - 1, without.size)
        assertFalse(SlotAdoptCommand.isListed(HelpReply.parse(without)))
        assertFalse(SlotAdoptCommand.isListed(null))
    }

    @Test
    fun confirmationNamesTheKeysThatGoBack() {
        val text = SlotAdoptCommand.confirmText(3)
        assertTrue(text.contains("slot 3"))
        assertTrue(text.contains("slot3_temp_offset_c"))
        assertTrue(text.contains("slot3_rh_offset_pct"))
        assertTrue(text.contains("slot3_rh_gain"))
    }
}
