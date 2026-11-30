package com.rlcdpanel.watch.protocol

/**
 * Watch-only rules of the console command `CONFIG RESTORE`: the panel swaps `config.bak` back to `config.ini`.
 * The panel answers `OK CONFIG RESTORE`, `ERR NO_BACKUP` or `ERR READ_ONLY` (BLE with `ble_console` 1).
 */
object ConfigRestoreCommand {
    const val COMMAND = "CONFIG RESTORE"
    /** Sent after a successful restore to refresh the changed settings list. */
    const val REFRESH_COMMAND = "CONFIG CHANGED"
    const val LABEL = "Undo last change"
    const val CONFIRM_TEXT = "Letzte Änderung rückgängig machen? Ein zweiter Undo stellt sie wieder her."
    const val NO_BACKUP_TEXT = "No backup"
    const val READ_ONLY_TEXT = HelpReply.NEEDS_LEVEL_2
    const val UNKNOWN_TEXT = "Keine gültige Antwort vom Panel. Zustand des Panels unbekannt, CONFIG lesen"

    /** [refresh] is true only after `OK CONFIG RESTORE`: the list must be read again. */
    data class Result(val text: String, val isError: Boolean, val refresh: Boolean)

    fun result(reply: ConsoleReply): Result {
        val line = (reply as? ConsoleReply.Status)?.line
        return when {
            line == "OK CONFIG RESTORE" -> Result("Letzte Änderung rückgängig gemacht", false, true)
            line == "ERR NO_BACKUP" -> Result(NO_BACKUP_TEXT, true, false)
            line == "ERR READ_ONLY" -> Result(READ_ONLY_TEXT, true, false)
            line != null && line.startsWith("ERR ") -> Result("Panel meldet: ${line.take(80)}", true, false)
            else -> Result(UNKNOWN_TEXT, true, false)
        }
    }

    /**
     * True when `HELP` holds an own `CONFIG RESTORE` row that runs over BLE. A missing `HELP` reply or a missing row
     * (old firmware) hides the chip; the `CONFIG` row must not stand in for it.
     */
    fun isAvailable(help: HelpReply?): Boolean =
        help?.rows?.any { it.word == COMMAND && it.ble != 0 } == true
}
