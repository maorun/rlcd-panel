package com.rlcdpanel.phone.protocol

/** Reply of `SPREAD`: the co-location check of all sensors. */
data class SpreadReply(val outcome: Outcome) {
    /** One `SENSOR` line: deviations from the median and the outlier flag. */
    data class SensorSpread(
        val name: String,
        val tempDev: Double,
        val rhDev: Double,
        val isOutlier: Boolean
    )

    /** One proposal line: the temperature and humidity offset key of an OUTLIER sensor with the proposed values. */
    data class Proposal(val tempKey: String, val tempOffset: Double, val rhKey: String, val rhOffset: Double) {
        /** The `SET` commands that apply the proposal, temperature first. */
        val setCommands: List<String>
            get() = listOf("SET $tempKey=$tempOffset", "SET $rhKey=$rhOffset")
    }

    sealed class Outcome {
        data class Measured(
            val sensors: Long,
            val tempMedian: Double,
            val rhMedian: Double,
            val rows: List<SensorSpread>,
            val proposals: List<Proposal> = emptyList()
        ) : Outcome()

        /** `SKIP sensors=<n>`: fewer than 3 sensors have 6 hours of samples. */
        data class Skipped(val sensors: Long) : Outcome()

        /** `SKIP samples=<n>` of `SPREAD QUICK`: [samples] is the largest count of any sensor, below 12. */
        data class SkippedSamples(val samples: Long) : Outcome()
    }

    companion object {
        /** Sensor name rule of `device_config.h`: 1 to 12 characters of A-Z, 0-9, space and minus. */
        private val NAME = Regex("[A-Za-z0-9 -]{1,12}")

        /** Offset proposal line after an OUTLIER sensor: two `key=value` pairs. */
        private val PROPOSAL = Regex("[a-z0-9_]+=-?[0-9.]+ [a-z0-9_]+=-?[0-9.]+")

        /** Parses the lines of a `SPREAD` frame (a `BEGIN` line is allowed). The first line decides the outcome. */
        fun parse(lines: List<String>): SpreadReply {
            val body = lines.filter { !it.startsWith("BEGIN ") }
            val first = body.firstOrNull() ?: throw ParseException("SPREAD")
            val words = first.split(' ').filter { it.isNotEmpty() }
            val f = CalibrationReply.fields(first)
            if (first.startsWith("SKIP samples=")) {
                val n = if (words.size == 2 && body.size == 1) CalibrationReply.hours(f["samples"]) else null
                return SpreadReply(Outcome.SkippedSamples(n ?: throw ParseException(first)))
            }
            if (first.startsWith("SKIP ")) {
                val n = if (words.size == 2 && body.size == 1) CalibrationReply.hours(f["sensors"]) else null
                return SpreadReply(Outcome.Skipped(n ?: throw ParseException(first)))
            }
            if (!first.startsWith("SPREAD ")) throw ParseException("SPREAD")
            val n = CalibrationReply.hours(f["sensors"])
            val tempMedian = CalibrationReply.decimal(f["temp_median"])
            val rhMedian = CalibrationReply.decimal(f["rh_median"])
            if (words.size != 4 || n == null || tempMedian == null || rhMedian == null) throw ParseException(first)
            // A proposal line (`<key>=<x> <key>=<x>`) follows each OUTLIER line.
            val rest = body.drop(1)
            val rows = rest.filter { !PROPOSAL.matches(it) }
                .map { if (it.startsWith("SENSOR ")) row(it) else throw ParseException(it) }
            if (rows.size.toLong() != n) throw ParseException(first)
            val proposals = rest.filter { PROPOSAL.matches(it) }.map { proposal(it) }
            return SpreadReply(Outcome.Measured(n, tempMedian, rhMedian, rows, proposals))
        }

        private fun proposal(line: String): Proposal {
            val parts = line.split(' ').map { it.split('=') }
            val temp = CalibrationReply.decimal(parts[0][1])
            val rh = CalibrationReply.decimal(parts[1][1])
            if (temp == null || rh == null) throw ParseException(line)
            return Proposal(parts[0][0], temp, parts[1][0], rh)
        }

        /** The name may hold spaces: it is the text between `SENSOR ` and ` temp_dev=`. */
        private fun row(line: String): SensorSpread {
            val marker = " temp_dev="
            val at = line.indexOf(marker)
            if (at < "SENSOR ".length + 1) throw ParseException(line)
            val name = line.substring("SENSOR ".length, at)
            if (!NAME.matches(name)) throw ParseException(line)
            val tail = line.substring(at + 1).split(' ').filter { it.isNotEmpty() }
            val f = CalibrationReply.fields("SENSOR ${tail.joinToString(" ")}")
            val temp = CalibrationReply.decimal(f["temp_dev"])
            val rh = CalibrationReply.decimal(f["rh_dev"])
            val flag = tail.getOrNull(2)
            if (tail.size != 3 || temp == null || rh == null || (flag != "OK" && flag != "OUTLIER")) {
                throw ParseException(line)
            }
            return SensorSpread(name, temp, rh, flag == "OUTLIER")
        }
    }
}

/** Readable texts of a `SPREAD` result. */
object SpreadText {
    const val SKIP_TEXT = "Put 3 or more sensors at one place for 6 hours"

    /** Text of `SKIP samples=<n>`: the largest sample count of any sensor against the 12 that Quick needs. */
    fun samples(n: Long): String = "No samples yet: $n of ${SpreadCommand.QUICK_SAMPLES} samples"

    fun summary(m: SpreadReply.Outcome.Measured): String =
        "${m.sensors} sensors, median ${m.tempMedian} °C / ${m.rhMedian} %RH"

    fun row(r: SpreadReply.SensorSpread): String =
        "${if (r.isOutlier) "⚠ " else ""}${r.name}: ${r.tempDev} °C, ${r.rhDev} %RH" +
            if (r.isOutlier) " OUTLIER" else ""

    fun outcome(reply: SpreadReply): String = when (val o = reply.outcome) {
        is SpreadReply.Outcome.Measured -> summary(o)
        is SpreadReply.Outcome.Skipped -> SKIP_TEXT
        is SpreadReply.Outcome.SkippedSamples -> samples(o.samples)
    }
}
