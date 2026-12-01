package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RtcTrimReplyTest {
    @Test
    fun okLineGivesOldAndNewValue() {
        assertEquals(RtcTrimReply.Result(2, -1), RtcTrimReply.parse("OK RTC TRIM 2 -1"))
        assertEquals(RtcTrimReply.Result(-64, 63), RtcTrimReply.parse("OK RTC TRIM -64 63"))
    }

    @Test
    fun badLineGivesNoValue() {
        assertNull(RtcTrimReply.parse("OK RTC TRIM 2"))
        assertNull(RtcTrimReply.parse("OK RTC TRIM 2 x"))
        assertNull(RtcTrimReply.parse("OK RTC TRIM 2 -1 5"))
        assertNull(RtcTrimReply.parse("OK RTC TRIM 64 0"))
        assertNull(RtcTrimReply.parse("OK RTC TRIM 0 -65"))
        assertNull(RtcTrimReply.parse("OK MUTE 1"))
        assertNull(RtcTrimReply.parse("ERR NO_DRIFT"))
        assertNull(RtcTrimReply.parse(""))
    }

    @Test
    fun errorTexts() {
        assertEquals("Kein Drift-Wert von 24 h oder mehr", RtcTrimReply.text("ERR NO_DRIFT"))
        assertEquals("Set ble_console=2 to apply", RtcTrimReply.text("ERR READ_ONLY"))
        assertEquals("Panel meldet: ERR WRITE_FAILED", RtcTrimReply.text("ERR WRITE_FAILED"))
        assertEquals("RTC getrimmt: 2 → -1", RtcTrimReply.text("OK RTC TRIM 2 -1"))
    }

    @Test
    fun textIgnoresSurroundingSpaces() {
        assertEquals("Kein Drift-Wert von 24 h oder mehr", RtcTrimReply.text(" ERR NO_DRIFT "))
    }
}
