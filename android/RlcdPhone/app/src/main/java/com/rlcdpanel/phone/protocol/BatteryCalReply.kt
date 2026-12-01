package com.rlcdpanel.phone.protocol

/** Console command `BATTERY CAL <mV>`; mV is 2500 to 4400 (the firmware answers `ERR BAD_ARG` outside it). */
object BatteryCalCommand {
    val RANGE = 2500..4400

    /** The mV of a typed text, or null for text that is no whole number in [RANGE]. */
    fun parseMillivolts(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 4 || !t.all { it in '0'..'9' }) return null
        return t.toInt().takeIf { it in RANGE }
    }

    /** Throws [IllegalArgumentException] for a value outside [RANGE]. */
    fun line(millivolts: Int): String {
        require(millivolts in RANGE) { "voltage $millivolts outside ${RANGE.first} to ${RANGE.last}" }
        return "BATTERY CAL $millivolts"
    }
}

/**
 * Reply of `BATTERY CAL <mV>`: the voltage that the user measured, the voltage that the panel reads, the active
 * `battery_offset_mv` and the proposed `battery_offset_mv`.
 */
data class BatteryCalReply(
    val measured: Int,
    val panel: Int,
    val offset: Int,
    val proposal: CalibrationProposal
) {
    /** Config change of the proposal against the active values; empty when the value is already active. */
    fun changes(current: Map<String, String>): List<CalibrationProposal> =
        if (current[proposal.key] == proposal.value) emptyList() else listOf(proposal)

    companion object {
        const val KEY = "battery_offset_mv"

        /**
         * Parses the lines of a `BATTERY CAL` frame (a `BEGIN` line is allowed; [ReplyAssembler] checks the `CRC32` line).
         * A bad number or a proposal outside the key range throws [ParseException] with that line; a missing reply or
         * proposal line throws it with `BATTERY CAL` or the key.
         */
        fun parse(lines: List<String>): BatteryCalReply {
            val body = lines.filter { !it.startsWith("BEGIN ") }
            val first = body.firstOrNull()?.takeIf { it.startsWith("BATTERY CAL ") } ?: throw ParseException("BATTERY CAL")
            val words = first.split(' ').filter { it.isNotEmpty() }
            val f = CalibrationReply.fields(first)
            val measured = CalibrationReply.hours(f["measured"])?.toInt()
            val panel = CalibrationReply.hours(f["panel"])?.toInt()
            val offset = signed(f["offset"])
            if (words.size != 5 || f.keys != setOf("measured", "panel", "offset") || measured == null || panel == null || offset == null || measured !in BatteryCalCommand.RANGE) {
                throw ParseException(first)
            }
            var proposal: CalibrationProposal? = null
            for (line in body.drop(1)) {
                if (!line.contains('=') || line.contains(' ')) continue
                val key = line.substringBefore('=')
                val value = line.substringAfter('=')
                if (key != KEY) continue
                val n = signed(value)
                // A leading zero or a repeated line is no proposal that the firmware wrote.
                if (proposal != null || n == null || n !in -300..300 || n.toString() != value) throw ParseException(line)
                proposal = CalibrationProposal(key, value)
            }
            return BatteryCalReply(measured, panel, offset, proposal ?: throw ParseException(KEY))
        }

        /** Whole number with an optional minus sign. */
        private fun signed(s: String?): Int? {
            if (s.isNullOrEmpty()) return null
            val digits = if (s.startsWith("-")) s.substring(1) else s
            if (digits.isEmpty() || digits.length > 4 || !digits.all { it in '0'..'9' }) return null
            return s.toInt()
        }
    }
}

/** One-line texts of the battery calibration. */
object BatteryCalText {
    fun values(r: BatteryCalReply): String =
        "Panel ${r.panel} mV, gemessen ${r.measured} mV, aktueller Offset ${r.offset} mV"

    fun proposal(r: BatteryCalReply): String = "${r.proposal.key}=${r.proposal.value}"

    fun status(line: String): String = when {
        line.startsWith("ERR NO_BATTERY") -> "Keine Batteriezelle erkannt"
        line.startsWith("ERR BAD_ARG") -> "Spannung außerhalb 2500 bis 4400 mV"
        line.startsWith("ERR READ_ONLY") -> CalibrationBatch.failureText(line)
        else -> line.take(80)
    }
}
