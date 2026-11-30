package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupReplyTest {
    private fun fixtureLines(): List<String> =
        Fixtures.file("config_backup_reply_sample.txt").readLines().filter { !it.startsWith("CRC32") }

    @Test
    fun sharedFixtureParses() {
        assertEquals(
            listOf(
                ConfigBackupRow("temp_offset_c", "-1.5", "-1.9"),
                ConfigBackupRow("mold_alert_limit_rh", "65", "70")
            ),
            ConfigBackupReply.parse(fixtureLines())
        )
    }

    @Test
    fun sharedFixtureCrcMatches() {
        val text = Fixtures.file("config_backup_reply_sample.txt").readText()
        assertEquals(ConsoleReply.Frame(fixtureLines()), ReplyAssembler().append(text.toByteArray()))
    }

    @Test
    fun zeroRowsParseAndDisableTheUndo() {
        val lines = listOf("BEGIN CONFIG BACKUP", "key,current,backup", "END CONFIG BACKUP 0")
        assertTrue(ConfigBackupReply.parse(lines).isEmpty())
        assertEquals(UndoPreview.NothingToUndo, UndoPreview.fromLines(lines))
    }

    @Test
    fun wrongColumnCountThrows() {
        val two = listOf("BEGIN CONFIG BACKUP", "key,current,backup", "temp_offset_c,-1.5", "END CONFIG BACKUP 1")
        val four = listOf("BEGIN CONFIG BACKUP", "key,current,backup", "temp_offset_c,-1.5,-1.9,x", "END CONFIG BACKUP 1")
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(two) }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(four) }
        assertEquals(UndoPreview.Unavailable, UndoPreview.fromLines(two))
    }

    @Test
    fun badFramesThrow() {
        val good = fixtureLines()
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(good.drop(1)) }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(listOf("BEGIN CONFIG BACKUP", "a,b,c", "END CONFIG BACKUP 0")) }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(good.dropLast(1)) }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(good.dropLast(1) + "END CONFIG BACKUP 3") }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(listOf(good[0], good[1], "no_such_key,1,2", "END CONFIG BACKUP 1")) }
        assertThrows(ParseException::class.java) { ConfigBackupReply.parse(listOf(good[0], good[1], good[2], good[2], "END CONFIG BACKUP 2")) }
    }

    @Test
    fun noBackupDisablesTheUndoAndOtherErrorsKeepTheOldText() {
        assertEquals(UndoPreview.NothingToUndo, UndoPreview.fromStatus("ERR NO_BACKUP"))
        assertEquals(UndoPreview.Unavailable, UndoPreview.fromStatus("ERR BAD_ARG"))
        assertEquals(UndoPreview.Unavailable, UndoPreview.fromStatus("ERR UNKNOWN"))
        assertEquals(UndoPreview.Failed("ERR NO_CARD"), UndoPreview.fromStatus("ERR NO_CARD"))
        assertEquals(UndoPreview.Failed("ERR READ_FAILED"), UndoPreview.fromStatus("ERR READ_FAILED"))
    }

    @Test
    fun onlyRowsAndUnavailableOpenTheConfirmation() {
        assertTrue(UndoPreview.Rows(listOf(ConfigBackupRow("temp_offset_c", "1", "2"))).opensConfirmation)
        assertTrue(UndoPreview.Unavailable.opensConfirmation)
        assertFalse(UndoPreview.NothingToUndo.opensConfirmation)
        assertFalse(UndoPreview.Failed("ERR NO_CARD").opensConfirmation)
    }

    private fun rows(n: Int) = UndoPreview.Rows(ConfigKeys.entries.take(n).map { ConfigBackupRow(it.key, "a", "b") })

    @Test
    fun listingShowsTheCountAndCapsAtEightRows() {
        val two = rows(2).listing().lines()
        assertEquals(3, two.size)
        assertEquals("2 Schlüssel ändern sich (aktuell -> Backup):", two[0])
        assertEquals("${ConfigKeys.entries[0].key}: a -> b", two[1])
        val nine = rows(9).listing().lines()
        assertEquals(10, nine.size) // header, 8 rows, +1 weitere
        assertEquals("+1 weitere", nine.last())
    }

    @Test
    fun rowTextShowsEmptyValues() {
        assertEquals("slot1_name: (empty) -> KITCHEN", ConfigBackupRow("slot1_name", "", "KITCHEN").text)
        assertEquals("CONFIG BACKUP", ConfigBackupReply.COMMAND)
    }

    @Test
    fun dialogTextKeepsTheOldTextWithoutRows() {
        val base = "Das Panel tauscht config.ini gegen das Backup von vor dem letzten Schreiben."
        assertEquals(base, com.rlcdpanel.phone.undoDialogText(null))
        assertEquals(base, com.rlcdpanel.phone.undoDialogText(UndoPreview.Unavailable))
        assertEquals(base + "\n" + rows(2).listing(), com.rlcdpanel.phone.undoDialogText(rows(2)))
    }
}
