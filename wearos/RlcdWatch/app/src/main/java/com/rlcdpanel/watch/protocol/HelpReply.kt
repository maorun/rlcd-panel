package com.rlcdpanel.watch.protocol

/** One row of the `HELP` reply: the transport rules of one command word. [ble] is 0 not over BLE, 1 at each `ble_console` level, 2 only with `ble_console` 2. */
data class HelpRow(val word: String, val usb: Boolean, val ble: Int, val write: Boolean, val card: Boolean)

/** Verdict of [HelpReply.availability] for one command on the BLE link (the apps use the BLE console only). */
sealed class CommandAvailability {
    /** The command works. */
    object Available : CommandAvailability()

    /** The command needs a higher `ble_console` level: show the action disabled with [reason]. */
    data class Disabled(val text: String) : CommandAvailability()

    /** The command never runs over BLE (`ble` 0): hide the action. */
    object Hidden : CommandAvailability()

    val isAvailable: Boolean get() = this === Available
    val isHidden: Boolean get() = this === Hidden
    val reason: String? get() = (this as? Disabled)?.text
}

/** Parser of the `HELP` reply (`SerialConsoleRunner::showHelp` of the firmware) with the same rules as the macOS `HelpReply`. */
class HelpReply private constructor(val rows: List<HelpRow>) {
    /**
     * The row of a command line: the longest command word that the line starts with, on a word boundary
     * (`SET BEGIN` beats `SET`, `CONFIG CHANGED` falls back to `CONFIG`). `null` for an unknown word.
     */
    fun row(line: String): HelpRow? {
        val upper = line.uppercase()
        return rows.filter { upper == it.word || upper.startsWith(it.word + " ") }.maxByOrNull { it.word.length }
    }

    /**
     * Whether the BLE link accepts the command at [bleConsoleLevel] (the `ble_console` value of the last `CONFIG` reply).
     * An unknown word stays available, so a newer or older firmware never locks a button.
     */
    fun availability(line: String, bleConsoleLevel: Int): CommandAvailability {
        val row = row(line) ?: return CommandAvailability.Available
        return when {
            row.ble == 0 -> CommandAvailability.Hidden
            row.ble == 2 && bleConsoleLevel < 2 -> CommandAvailability.Disabled(NEEDS_LEVEL_2)
            else -> CommandAvailability.Available
        }
    }

    companion object {
        const val COMMAND = "HELP"
        const val HEADER = "command,usb,ble,write,card"
        const val NEEDS_LEVEL_2 = "Needs ble_console=2"

        /** [lines] hold `BEGIN HELP`, the header and the rows, without the `CRC32` line. A bad line or a repeated word throws [ParseException]. */
        fun parse(lines: List<String>): HelpReply {
            if (lines.firstOrNull() != "BEGIN HELP") throw ParseException("BEGIN HELP")
            if (lines.size < 2 || lines[1] != HEADER) throw ParseException(HEADER)
            val rows = ArrayList<HelpRow>()
            val seen = HashSet<String>()
            for (line in lines.drop(2)) {
                val c = line.split(",")
                val usb = flag(c.getOrNull(1))
                val write = flag(c.getOrNull(3))
                val card = flag(c.getOrNull(4))
                val ble = c.getOrNull(2)?.let { if (it == "0" || it == "1" || it == "2") it.toInt() else null }
                if (c.size != 5 || c[0].isEmpty() || usb == null || ble == null || write == null || card == null || !seen.add(c[0])) {
                    throw ParseException(line)
                }
                rows.add(HelpRow(c[0], usb, ble, write, card))
            }
            return HelpReply(rows)
        }

        private fun flag(s: String?): Boolean? = when (s) { "1" -> true; "0" -> false; else -> null }

        /** The same check without a `HELP` reply: each command stays available. */
        fun availability(help: HelpReply?, line: String, bleConsoleLevel: Int): CommandAvailability =
            help?.availability(line, bleConsoleLevel) ?: CommandAvailability.Available

        /**
         * [config] with the live `ble_console` [level] of the last `CONFIG ble_console` reply, so `PanelConfig.canWrite`
         * follows the level the panel reports now and not the cached `CONFIG`. `null` keeps [config].
         */
        fun applyLevel(config: PanelConfig, level: Int?): PanelConfig =
            if (level == null) config else config.copy(values = config.values + ("ble_console" to level.toString()))

        /** `CONFIG ble_console` line that the apps send after `HELP`. */
        const val LEVEL_COMMAND = "CONFIG ble_console"

        /**
         * True for a reply that shows a dead link (timeout, bad frame, no console, Bluetooth off). The session start then
         * stops at once instead of a second timeout. `ERR UNKNOWN` of an old firmware is no link failure.
         */
        fun isLinkFailure(reply: ConsoleReply): Boolean = when (reply) {
            is ConsoleReply.Frame -> false
            is ConsoleReply.Corrupt -> true
            is ConsoleReply.Status -> LINK_ERRORS.any { reply.line.startsWith(it) }
        }

        private val LINK_ERRORS = listOf("ERR BLUETOOTH_OFF", "ERR NO_CONSOLE", "ERR PERMISSION", "ERR SCAN_FAILED", "ERR WRITE_FAILED")

        /** The `ble_console` value (0 to 2) of a `CONFIG` or `CONFIG ble_console` reply; `null` for a missing or bad line. */
        fun bleConsoleLevel(lines: List<String>): Int? {
            val value = lines.firstOrNull { it.startsWith("ble_console=") }?.substringAfter('=') ?: return null
            return if (value == "0" || value == "1" || value == "2") value.toInt() else null
        }
    }
}
