package com.rlcdpanel.watch.protocol

/**
 * Rules of the console command `SLOT ADOPT <N>` (N 1 to 10): the panel binds the strongest rejected sensor near it to slot N.
 * The panel answers `OK SLOT ADOPT <N> <MAC> <RSSI>`, `ERR NO_CANDIDATE`, `ERR AMBIGUOUS`, `ERR DUPLICATE_MAC`, `ERR READ_ONLY`
 * on BLE with `ble_console` 1, `ERR NO_CARD`, `ERR WRITE_FAILED`, `ERR TOO_LARGE` or `ERR BAD_ARG`.
 * This file is equal in the watch app and in the phone app, except the `package` line.
 */
object SlotAdoptCommand {
    const val MIN_SLOT = 1
    const val MAX_SLOT = 10
    const val WORD = "SLOT ADOPT"
    const val BUTTON_TEXT = "Adopt nearest sensor"
    const val NO_CANDIDATE_TEXT = "No sensor near the panel"
    const val AMBIGUOUS_TEXT = "Move the other sensors away"
    const val DUPLICATE_MAC_TEXT = "Another slot has this MAC"
    const val READ_ONLY_TEXT = "Set ble_console=2 to apply"
    const val NO_CARD_TEXT = "No MicroSD card"
    const val WRITE_FAILED_TEXT = "config.ini write failed"
    const val TOO_LARGE_TEXT = "config.ini too large"
    const val BAD_ARG_TEXT = "Panel refuses the slot"
    const val UNKNOWN_TEXT = "Reply not readable"

    private val OK_LINE = Regex("^OK SLOT ADOPT (\\d{1,2}) ((?:[0-9A-F]{2}:){5}[0-9A-F]{2}) (-\\d{1,3})$")

    /** The slot, the adopted MAC and its RSSI in dBm of an `OK SLOT ADOPT` reply. */
    data class Adopted(val slot: Int, val mac: String, val rssi: Int) {
        /** `Slot 2: adopted AA:BB:CC:DD:EE:09 (-58 dBm)`. */
        val text: String get() = "Slot $slot: adopted $mac ($rssi dBm)"
    }

    /** `SLOT ADOPT <N>` for the slots 1 to 10; another number gives null. */
    fun line(slot: Int): String? = if (slot in MIN_SLOT..MAX_SLOT) "$WORD $slot" else null

    /**
     * True only when the `HELP` reply holds a `SLOT ADOPT` row. Without a `HELP` reply (not read, or an old firmware)
     * the button stays hidden, because the command is new.
     */
    fun isListed(help: HelpReply?): Boolean = help?.row(WORD) != null

    fun confirmText(slot: Int): String =
        "Adopt the strongest rejected sensor near the panel in slot $slot? " +
            "The keys slot${slot}_temp_offset_c, slot${slot}_rh_offset_pct and slot${slot}_rh_gain go back to the default."

    /** The parsed `OK` line of a reply to `SLOT ADOPT <slot>`; null for each other line and for another slot number. */
    fun parseOk(slot: Int, line: String): Adopted? {
        val m = OK_LINE.matchEntire(line) ?: return null
        val n = m.groupValues[1]
        val rssi = m.groupValues[3].toIntOrNull() ?: return null
        if (n != slot.toString() || slot !in MIN_SLOT..MAX_SLOT || rssi < -128) return null
        return Adopted(slot, m.groupValues[2], rssi)
    }

    /**
     * Text of a reply to `SLOT ADOPT <slot>`; the flag is true for an error, false only for a good `OK` line.
     * Another `ERR` line shows as `Panel reports: <line>`; each other reply gives [UNKNOWN_TEXT].
     */
    fun result(slot: Int, reply: ConsoleReply): Pair<String, Boolean> {
        val line = (reply as? ConsoleReply.Status)?.line
        val adopted = line?.let { parseOk(slot, it) }
        return when {
            adopted != null -> adopted.text to false
            line == "ERR NO_CANDIDATE" -> NO_CANDIDATE_TEXT to true
            line == "ERR AMBIGUOUS" -> AMBIGUOUS_TEXT to true
            line == "ERR DUPLICATE_MAC" -> DUPLICATE_MAC_TEXT to true
            line == "ERR READ_ONLY" -> READ_ONLY_TEXT to true
            line == "ERR NO_CARD" -> NO_CARD_TEXT to true
            line == "ERR WRITE_FAILED" -> WRITE_FAILED_TEXT to true
            line == "ERR TOO_LARGE" -> TOO_LARGE_TEXT to true
            line == "ERR BAD_ARG" -> BAD_ARG_TEXT to true
            line != null && line.startsWith("ERR ") -> "Panel reports: ${line.take(80)}" to true
            else -> UNKNOWN_TEXT to true
        }
    }
}
