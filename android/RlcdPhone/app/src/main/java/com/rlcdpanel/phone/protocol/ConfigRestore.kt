package com.rlcdpanel.phone.protocol

import com.rlcdpanel.phone.finder.SlotAssignment

/**
 * Console command `CONFIG RESTORE` of the firmware: swaps `config.bak` back to `config.ini` (undo of the last write;
 * a second restore undoes the first). USB and BLE with `ble_console` 2; `ERR READ_ONLY` at level 1.
 */
object ConfigRestore {
    const val COMMAND = "CONFIG RESTORE"

    fun succeeded(line: String): Boolean = line == "OK CONFIG RESTORE"

    /** Short text for one reply line; other text stays as it is (first 80 characters). */
    fun resultText(line: String): String = when {
        succeeded(line) -> "Letzte Änderung rückgängig gemacht"
        line == "ERR NO_BACKUP" -> "Kein Backup vorhanden"
        line == "ERR READ_ONLY" -> SlotAssignment.READ_ONLY_TEXT
        line == "ERR NO_CARD" -> "Das Panel findet keine MicroSD-Karte"
        line == "ERR WRITE_FAILED" -> "Das Panel konnte config.ini nicht schreiben"
        line == "ERR TOO_LARGE" -> "config.ini würde zu groß"
        else -> line.take(80)
    }
}
