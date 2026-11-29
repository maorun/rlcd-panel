package com.rlcdpanel.phone.protocol

/** One `RECEPTION` row. [mask] holds [scans] characters, oldest scan first, `1` for a scan with a packet. */
data class ReceptionRow(
    val slot: Int,
    val mac: String,
    val name: String,
    val scans: Int,
    val received: Int,
    val mask: String,
    /** Weakest, mean and strongest RSSI in dBm of the received scans; `null` for an empty field and for the old header. */
    val rssiMin: Int? = null,
    val rssiMean: Int? = null,
    val rssiMax: Int? = null
) {
    /** The scans as flags, oldest first, `true` for a scan with a packet. */
    val cells: List<Boolean> get() = mask.map { it == '1' }

    /** Rate in whole percent, `null` without a counted scan. */
    val percent: Int? get() = if (scans > 0) received * 100 / scans else null

    /** The newest [count] scans, oldest first. A shorter mask gives all its cells. */
    fun newestCells(count: Int = STRIP_CELLS): String = mask.takeLast(count)

    /** True below 50 % of the counted scans; a slot without a counted scan is not low. */
    val isLow: Boolean get() = scans > 0 && received * 100 < 50 * scans

    companion object {
        /** Cells of the strip on the round screen. */
        const val STRIP_CELLS = 12
    }
}

/** Parser of the `RECEPTION` reply (`SerialConsoleRunner::showReception` of the firmware). */
object ReceptionReply {
    const val COMMAND = "RECEPTION"
    const val HEADER = "slot,mac,name,scans,received,mask"
    const val HEADER_RSSI = "slot,mac,name,scans,received,mask,rssi_min,rssi_mean,rssi_max"
    const val MAX_SCANS = 24

    private val MAC = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
    private val UINT = Regex("^(0|[1-9][0-9]{0,2})$")
    private val MASK = Regex("^[01]*$")
    private val RSSI = Regex("^(0|-[1-9][0-9]{0,2})$")

    /** [lines] hold `BEGIN RECEPTION`, the header and the rows, without the `CRC32` line. A bad line or a repeated slot throws [ParseException]. */
    fun parse(lines: List<String>): List<ReceptionRow> {
        if (lines.firstOrNull() != "BEGIN RECEPTION") throw ParseException("BEGIN RECEPTION")
        val withRssi = lines.getOrNull(1) == HEADER_RSSI
        if (lines.size < 2 || (lines[1] != HEADER && !withRssi)) throw ParseException(HEADER)
        val rows = ArrayList<ReceptionRow>()
        val slots = HashSet<Int>()
        for (line in lines.drop(2)) {
            val c = line.split(",")
            if (c.size != (if (withRssi) 9 else 6)) throw ParseException(line)
            val slot = c[0].takeIf { UINT.matches(it) }?.toIntOrNull()
            val scans = c[3].takeIf { UINT.matches(it) }?.toIntOrNull()
            val received = c[4].takeIf { UINT.matches(it) }?.toIntOrNull()
            val mask = c[5]
            if (slot == null || slot !in 1..10 || !MAC.matches(c[1]) ||
                scans == null || scans > MAX_SCANS || received == null || received > scans ||
                mask.length != scans || !MASK.matches(mask) || mask.count { it == '1' } != received ||
                !slots.add(slot)
            ) throw ParseException(line)
            val rssi = if (withRssi) c.subList(6, 9).map { parseRssi(it, line) } else listOf(null, null, null)
            val known = rssi.filterNotNull()
            if (known.isNotEmpty() && (known.size != 3 || rssi[0]!! > rssi[1]!! || rssi[1]!! > rssi[2]!! || received == 0)) {
                throw ParseException(line)
            }
            rows.add(ReceptionRow(slot, c[1], c[2], scans, received, mask, rssi[0], rssi[1], rssi[2]))
        }
        return rows
    }

    private fun parseRssi(field: String, line: String): Int? {
        if (field.isEmpty()) return null
        if (!RSSI.matches(field)) throw ParseException(line)
        return field.toInt().takeIf { it in -128..0 } ?: throw ParseException(line)
    }
}
