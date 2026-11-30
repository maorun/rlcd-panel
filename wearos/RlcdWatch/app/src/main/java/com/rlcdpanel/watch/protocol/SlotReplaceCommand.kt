package com.rlcdpanel.watch.protocol

/**
 * Watch-only rules of the console command `SLOT REPLACE <N> <MAC>`: it binds a new sensor (MAC) to slot N (1 to 10)
 * and keeps the room data. `SCAN` gives `ERR NOT_OVER_BLE`, so the MAC comes from the rows of the last `REJECTS` read
 * (`UNASSIGNED`, `FULL` or `WEAK`). The panel answers `OK SLOT REPLACE <N>`, `ERR DUPLICATE_MAC`, `ERR READ_ONLY` on BLE
 * with `ble_console` 1, `ERR NO_CARD`, `ERR WRITE_FAILED`, `ERR TOO_LARGE` or `ERR BAD_ARG`.
 */
object SlotReplaceCommand {
    const val MIN_SLOT = 1
    const val MAX_SLOT = 10
    const val READ_ONLY_TEXT = "Set ble_console=2 to apply"
    const val DUPLICATE_MAC_TEXT = "Another slot has this MAC"
    const val NO_CARD_TEXT = "No MicroSD card"
    const val WRITE_FAILED_TEXT = "config.ini write failed"
    const val TOO_LARGE_TEXT = "config.ini too large"
    const val BAD_ARG_TEXT = "Panel refuses slot or MAC"
    const val UNKNOWN_TEXT = "Antwort nicht lesbar"
    const val NO_CANDIDATE_TEXT = "Read REJECTS first"

    private val MAC = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
    private val REASONS = setOf(RejectReason.UNASSIGNED, RejectReason.FULL, RejectReason.WEAK)

    /** True for `AA:BB:CC:DD:EE:FF` (any case) that is not all zero. */
    fun isValidMac(mac: String): Boolean = MAC.matches(mac) && mac.any { it != '0' && it != ':' }

    /** `SLOT REPLACE <N> <MAC>` with the MAC in uppercase; a slot outside 1 to 10, a bad MAC or an all-zero MAC give null. */
    fun line(slot: Int, mac: String): String? =
        if (slot in MIN_SLOT..MAX_SLOT && isValidMac(mac)) "SLOT REPLACE $slot ${mac.uppercase()}" else null

    /**
     * True when the sensor row gets the `Sensor ersetzen` chip: a slot (1 to 10) that is not disabled. An empty [config]
     * (no `CONFIG` read yet) gives false, because the slot state is then unknown.
     */
    fun canReplace(sensor: StatusSensor, config: PanelConfig): Boolean =
        sensor.index in MIN_SLOT..MAX_SLOT && config.values.isNotEmpty() && config.slotEnabled(sensor.index)

    /**
     * MACs of the last `REJECTS` read that a replace can take (`UNASSIGNED`, `FULL`, `WEAK`), uppercase, each once.
     * The strongest RSSI comes first, a row without an RSSI comes last, equal RSSI keeps the row order.
     */
    fun candidates(log: RejectsLog?): List<String> =
        log?.rows.orEmpty().filter { it.reason in REASONS && isValidMac(it.mac) }
            .sortedWith(compareBy<RejectRow> { it.rssi == null }.thenByDescending { it.rssi })
            .map { it.mac.uppercase() }.distinct()

    fun confirmText(slot: Int, mac: String): String = "Platz $slot: Sensor ${mac.uppercase()} übernehmen?"

    /**
     * Text of a reply to `SLOT REPLACE <slot> <mac>`; the flag is true for an error, false only for `OK SLOT REPLACE <slot>`.
     * Another `ERR` line shows as `Panel meldet: <line>`; each other reply gives [UNKNOWN_TEXT].
     */
    fun result(slot: Int, reply: ConsoleReply): Pair<String, Boolean> {
        val line = (reply as? ConsoleReply.Status)?.line
        return when {
            line == "OK SLOT REPLACE $slot" -> "Platz $slot: Sensor ersetzt" to false
            line == "ERR DUPLICATE_MAC" -> DUPLICATE_MAC_TEXT to true
            line == "ERR READ_ONLY" -> READ_ONLY_TEXT to true
            line == "ERR NO_CARD" -> NO_CARD_TEXT to true
            line == "ERR WRITE_FAILED" -> WRITE_FAILED_TEXT to true
            line == "ERR TOO_LARGE" -> TOO_LARGE_TEXT to true
            line == "ERR BAD_ARG" -> BAD_ARG_TEXT to true
            line != null && line.startsWith("ERR ") -> "Panel meldet: ${line.take(80)}" to true
            else -> UNKNOWN_TEXT to true
        }
    }
}
