package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotReplaceCommandTest {
    private fun sensor(index: Int) =
        StatusReply.parse(listOf("SENSOR $index S$index temp=-- rh=-- bat=-- rssi=-- age=-- state=OK")).sensors.single()

    private val config = PanelConfig(mapOf("slot1_mac" to "AA:BB:CC:DD:EE:01", "slot4_enabled" to "0"))

    @Test
    fun slots1And10GiveUppercaseLine() {
        assertEquals("SLOT REPLACE 1 AA:BB:CC:DD:EE:FF", SlotReplaceCommand.line(1, "aa:bb:cc:dd:ee:ff"))
        assertEquals("SLOT REPLACE 10 00:13:A2:00:41:B7", SlotReplaceCommand.line(10, "00:13:a2:00:41:b7"))
    }

    @Test
    fun allZeroMacIsRefused() {
        assertNull(SlotReplaceCommand.line(1, "00:00:00:00:00:00"))
        assertFalse(SlotReplaceCommand.isValidMac("00:00:00:00:00:00"))
    }

    @Test
    fun badSlotOrMacGiveNoLine() {
        assertNull(SlotReplaceCommand.line(0, "AA:BB:CC:DD:EE:FF"))
        assertNull(SlotReplaceCommand.line(11, "AA:BB:CC:DD:EE:FF"))
        assertNull(SlotReplaceCommand.line(1, "AA:BB:CC:DD:EE"))
        assertNull(SlotReplaceCommand.line(1, "AABBCCDDEEFF"))
        assertNull(SlotReplaceCommand.line(1, "GG:BB:CC:DD:EE:FF"))
    }

    @Test
    fun candidatesTakeUnassignedFullAndWeakOnly() {
        val log = RejectsLog(
            listOf(
                RejectRow("aa:bb:cc:dd:ee:01", "WOIO", RejectReason.UNASSIGNED, 3),
                RejectRow("AA:BB:CC:DD:EE:02", "WOIO", RejectReason.FULL, 1),
                RejectRow("AA:BB:CC:DD:EE:03", "WOIO", RejectReason.WEAK, 2),
                RejectRow("AA:BB:CC:DD:EE:04", "WOIO", RejectReason.DISABLED, 2),
                RejectRow("AA:BB:CC:DD:EE:05", "WOIO", RejectReason.JUMP, 2)
            ),
            0
        )
        assertEquals(
            listOf("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02", "AA:BB:CC:DD:EE:03"),
            SlotReplaceCommand.candidates(log)
        )
        assertTrue(SlotReplaceCommand.candidates(null).isEmpty())
    }

    @Test
    fun candidatesSortStrongestFirstAndNoRssiLast() {
        val log = RejectsLog(
            listOf(
                RejectRow("AA:BB:CC:DD:EE:01", "WOIO", RejectReason.UNASSIGNED, 1, null),
                RejectRow("AA:BB:CC:DD:EE:02", "WOIO", RejectReason.FULL, 1, -80),
                RejectRow("AA:BB:CC:DD:EE:03", "WOIO", RejectReason.WEAK, 1, -45),
                RejectRow("AA:BB:CC:DD:EE:04", "WOIO", RejectReason.UNASSIGNED, 1, -80),
                RejectRow("AA:BB:CC:DD:EE:05", "WOIO", RejectReason.JUMP, 1, -30)
            ),
            0
        )
        assertEquals(
            listOf("AA:BB:CC:DD:EE:03", "AA:BB:CC:DD:EE:02", "AA:BB:CC:DD:EE:04", "AA:BB:CC:DD:EE:01"),
            SlotReplaceCommand.candidates(log)
        )
    }

    @Test
    fun chipRules() {
        assertTrue(SlotReplaceCommand.canReplace(sensor(1), config))
        assertTrue(SlotReplaceCommand.canReplace(sensor(10), config))
        assertFalse(SlotReplaceCommand.canReplace(sensor(4), config))
        assertFalse(SlotReplaceCommand.canReplace(sensor(0), config))
        assertFalse(SlotReplaceCommand.canReplace(sensor(2), PanelConfig()))
    }

    @Test
    fun confirmTextNamesSlotAndMac() {
        assertEquals("Platz 3: Sensor AA:BB:CC:DD:EE:FF übernehmen?", SlotReplaceCommand.confirmText(3, "aa:bb:cc:dd:ee:ff"))
    }

    @Test
    fun replyTexts() {
        assertEquals("Platz 3: Sensor ersetzt" to false, SlotReplaceCommand.result(3, ConsoleReply.Status("OK SLOT REPLACE 3")))
        assertEquals("Set ble_console=2 to apply" to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR READ_ONLY")))
        assertEquals(SlotReplaceCommand.DUPLICATE_MAC_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR DUPLICATE_MAC")))
        assertEquals(SlotReplaceCommand.NO_CARD_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR NO_CARD")))
        assertEquals(SlotReplaceCommand.WRITE_FAILED_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR WRITE_FAILED")))
        assertEquals(SlotReplaceCommand.TOO_LARGE_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR TOO_LARGE")))
        assertEquals(SlotReplaceCommand.BAD_ARG_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR BAD_ARG")))
    }

    @Test
    fun otherRepliesGiveErrorText() {
        assertEquals("Panel meldet: ERR NOPE" to true, SlotReplaceCommand.result(3, ConsoleReply.Status("ERR NOPE")))
        assertEquals(SlotReplaceCommand.UNKNOWN_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Status("OK SLOT REPLACE 4")))
        assertEquals(SlotReplaceCommand.UNKNOWN_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Frame(listOf("x"))))
        assertEquals(SlotReplaceCommand.UNKNOWN_TEXT to true, SlotReplaceCommand.result(3, ConsoleReply.Corrupt(ReplyError.Timeout)))
    }
}
