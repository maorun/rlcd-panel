package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigRestoreTest {
    @Test
    fun commandIsConfigRestore() {
        assertEquals("CONFIG RESTORE", ConfigRestore.COMMAND)
    }

    @Test
    fun okReplySucceeds() {
        assertTrue(ConfigRestore.succeeded("OK CONFIG RESTORE"))
        assertFalse(ConfigRestore.succeeded("ERR NO_BACKUP"))
        assertFalse(ConfigRestore.succeeded("OK SET x"))
    }

    @Test
    fun resultTextMapsEachReply() {
        assertEquals("Letzte Änderung rückgängig gemacht", ConfigRestore.resultText("OK CONFIG RESTORE"))
        assertEquals("Kein Backup vorhanden", ConfigRestore.resultText("ERR NO_BACKUP"))
        assertEquals("Das Panel findet keine MicroSD-Karte", ConfigRestore.resultText("ERR NO_CARD"))
        assertEquals("Das Panel konnte config.ini nicht schreiben", ConfigRestore.resultText("ERR WRITE_FAILED"))
        assertEquals("config.ini würde zu groß", ConfigRestore.resultText("ERR TOO_LARGE"))
        assertEquals("ERR OTHER", ConfigRestore.resultText("ERR OTHER"))
    }

    @Test
    fun readOnlyUsesSharedText() {
        assertEquals(
            com.rlcdpanel.phone.finder.SlotAssignment.READ_ONLY_TEXT,
            ConfigRestore.resultText("ERR READ_ONLY")
        )
    }

    @Test
    fun resultTextMatchesWholeErrorCode() {
        assertEquals("ERR NO_BACKUPX", ConfigRestore.resultText("ERR NO_BACKUPX"))
        assertEquals("ERR READ_ONLYX", ConfigRestore.resultText("ERR READ_ONLYX"))
    }
}
