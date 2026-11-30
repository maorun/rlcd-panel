package com.rlcdpanel.watch.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigRestoreCommandTest {
    private fun help(vararg rows: String) =
        HelpReply.parse(listOf("BEGIN HELP", HelpReply.HEADER) + rows)

    @Test
    fun commandTexts() {
        assertEquals("CONFIG RESTORE", ConfigRestoreCommand.COMMAND)
        assertEquals("CONFIG CHANGED", ConfigRestoreCommand.REFRESH_COMMAND)
    }

    @Test
    fun okReplyIsSuccess() {
        val r = ConfigRestoreCommand.result(ConsoleReply.Status("OK CONFIG RESTORE"))
        assertEquals("Letzte Änderung rückgängig gemacht", r.text)
        assertFalse(r.isError)
        assertTrue(r.refresh)
    }

    @Test
    fun noBackupText() {
        val r = ConfigRestoreCommand.result(ConsoleReply.Status("ERR NO_BACKUP"))
        assertEquals("No backup", r.text)
        assertTrue(r.isError)
        assertFalse(r.refresh)
    }

    @Test
    fun readOnlyText() {
        val r = ConfigRestoreCommand.result(ConsoleReply.Status("ERR READ_ONLY"))
        assertEquals("Needs ble_console=2", r.text)
        assertTrue(r.isError)
        assertFalse(r.refresh)
    }

    @Test
    fun otherErrorsAndBadFramesGiveText() {
        assertEquals("Panel meldet: ERR NO_CARD", ConfigRestoreCommand.result(ConsoleReply.Status("ERR NO_CARD")).text)
        assertEquals("Panel meldet: ERR " + "X".repeat(76), ConfigRestoreCommand.result(ConsoleReply.Status("ERR " + "X".repeat(100))).text)
        val unknown = ConfigRestoreCommand.result(ConsoleReply.Corrupt(ReplyError.Timeout))
        assertEquals(ConfigRestoreCommand.UNKNOWN_TEXT, unknown.text)
        assertTrue(unknown.isError)
        assertFalse(unknown.refresh)
        assertEquals(ConfigRestoreCommand.UNKNOWN_TEXT, ConfigRestoreCommand.result(ConsoleReply.Status("OK SET x")).text)
    }

    @Test
    fun chipNeedsExactHelpRow() {
        assertTrue(ConfigRestoreCommand.isAvailable(help("CONFIG,1,1,0,0", "CONFIG RESTORE,1,2,1,1")))
    }

    @Test
    fun chipHiddenWithoutRestoreRow() {
        // The CONFIG row must not stand in for the missing CONFIG RESTORE row.
        assertFalse(ConfigRestoreCommand.isAvailable(help("CONFIG,1,1,0,0")))
        assertFalse(ConfigRestoreCommand.isAvailable(null))
    }

    @Test
    fun chipHiddenWhenRowIsNotOverBle() {
        assertFalse(ConfigRestoreCommand.isAvailable(help("CONFIG RESTORE,1,0,1,1")))
    }
}
