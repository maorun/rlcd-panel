package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpReplyTest {
    private fun fixtureLines(): List<String> =
        Fixtures.file("help_reply_sample.txt").readLines().filter { !it.startsWith("CRC32") }

    private fun help(): HelpReply = HelpReply.parse(fixtureLines())

    @Test
    fun parsesFixture() {
        val h = help()
        assertEquals(47, h.rows.size)
        assertEquals(HelpRow("CONFIG BACKUP", usb = true, ble = 1, write = false, card = true), h.row("CONFIG BACKUP"))
        assertEquals(HelpRow("LIST", usb = true, ble = 1, write = false, card = true), h.rows.first())
        assertEquals(2, h.row("SET BEGIN")?.ble)
        assertEquals(true, h.row("SET")?.card)
    }

    @Test
    fun rejectsBadInput() {
        val head = listOf("BEGIN HELP", HelpReply.HEADER)
        assertThrows(ParseException::class.java) { HelpReply.parse(head + "X,1,3,0,0") }
        assertThrows(ParseException::class.java) { HelpReply.parse(head + "X,1,1,0") }
        assertThrows(ParseException::class.java) { HelpReply.parse(head + listOf("X,1,1,0,0", "X,1,1,0,0")) }
        assertThrows(ParseException::class.java) { HelpReply.parse(listOf("BEGIN HELP", "bad")) }
        assertThrows(ParseException::class.java) { HelpReply.parse(listOf("BEGIN X")) }
    }

    @Test
    fun bleZeroIsHiddenAtEachLevel() {
        val h = help()
        for (level in 0..2) for (cmd in listOf("SCAN", "SCREEN", "DUMP x", "VERIFY x", "REBOOT", "NTP SYNC")) {
            assertEquals("$cmd $level", CommandAvailability.Hidden, h.availability(cmd, level))
            assertFalse(h.availability(cmd, level).isAvailable)
        }
    }

    @Test
    fun everyFixtureRowFollowsItsBleValue() {
        val h = help()
        for (row in h.rows) for (level in 0..2) {
            val expected = when {
                row.ble == 0 -> CommandAvailability.Hidden
                row.ble == 2 && level < 2 -> CommandAvailability.Disabled("Needs ble_console=2")
                else -> CommandAvailability.Available
            }
            assertEquals("${row.word} $level", expected, h.availability(row.word, level))
        }
    }

    @Test
    fun bleOneWorksAtEachLevel() {
        val h = help()
        for (level in 0..2) for (cmd in listOf("STATUS", "CONFIG CHANGED", "TAIL 5", "SPREAD 12", "HELP", "SELFTEST")) {
            assertTrue("$cmd $level", h.availability(cmd, level).isAvailable)
        }
    }

    @Test
    fun bleTwoNeedsLevelTwo() {
        val h = help()
        val commands = listOf("SET a=1", "SET BEGIN", "SET COMMIT", "MUTE 1", "TIME SET 2026-01-01T00:00:00", "RTC TRIM", "SLOT CLEAR 1", "ACK ALL", "SNOOZE 5")
        for (cmd in commands) {
            val locked = CommandAvailability.Disabled("Needs ble_console=2")
            assertEquals(cmd, locked, h.availability(cmd, 1))
            assertEquals(cmd, locked, h.availability(cmd, 0))
            assertEquals(cmd, "Needs ble_console=2", h.availability(cmd, 0).reason)
            assertTrue(cmd, h.availability(cmd, 2).isAvailable)
        }
    }

    @Test
    fun unknownWordStaysAvailable() {
        val h = help()
        assertNull(h.row("FUTURE 1"))
        assertTrue(h.availability("FUTURE 1", 1).isAvailable)
        assertNull(h.row("SETX"))
    }

    @Test
    fun missingReplyKeepsEveryCommandAvailable() {
        for (cmd in listOf("SCAN", "SET a=1", "REBOOT")) {
            assertTrue(HelpReply.availability(null, cmd, 0).isAvailable)
        }
    }

    @Test
    fun levelFromConfigReply() {
        val config = listOf("BEGIN CONFIG", "wake_interval_s=60", "ble_console=2", "END CONFIG")
        assertEquals(2, HelpReply.bleConsoleLevel(config))
        assertNull(HelpReply.bleConsoleLevel(listOf("BEGIN CONFIG", "wake_interval_s=60")))
        assertNull(HelpReply.bleConsoleLevel(listOf("ble_console=9")))
        assertNull(HelpReply.bleConsoleLevel(listOf("ble_console=")))
        assertEquals(0, HelpReply.bleConsoleLevel(listOf("ble_console=0")))
        assertEquals(1, HelpReply.bleConsoleLevel(listOf("ble_console=1")))
    }

    @Test
    fun liveLevelOverridesCachedConfig() {
        val cached = PanelConfig(mapOf("ble_console" to "2", "slot1_name" to "Bad"))
        assertFalse(HelpReply.applyLevel(cached, 1).canWrite)
        assertTrue(HelpReply.applyLevel(PanelConfig(mapOf("ble_console" to "1")), 2).canWrite)
        assertEquals("Bad", HelpReply.applyLevel(cached, 0).slotName(1))
        assertTrue(HelpReply.applyLevel(cached, null).canWrite)
        assertEquals(cached, HelpReply.applyLevel(cached, null))
    }

    @Test
    fun linkFailureStopsTheSessionStart() {
        assertTrue(HelpReply.isLinkFailure(ConsoleReply.Corrupt(ReplyError.Timeout)))
        assertTrue(HelpReply.isLinkFailure(ConsoleReply.Status("ERR NO_CONSOLE")))
        assertTrue(HelpReply.isLinkFailure(ConsoleReply.Status("ERR BLUETOOTH_OFF")))
        assertFalse(HelpReply.isLinkFailure(ConsoleReply.Status("ERR UNKNOWN")))
        assertFalse(HelpReply.isLinkFailure(ConsoleReply.Frame(listOf("BEGIN HELP"))))
    }
}
